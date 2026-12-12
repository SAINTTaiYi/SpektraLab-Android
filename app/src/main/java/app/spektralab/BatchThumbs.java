package app.spektralab;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

/**
 * **A thumbnail that is the right way up, every time.**
 *
 * <p>This is the same rule the album learned the hard way (1.7.8bv): a
 * provider's thumbnail is not a promise about orientation.
 * `ContentResolver.loadThumbnail` rotates only when the provider's own
 * thumbnail did -- MediaProvider does, a SAF `DocumentsProvider` does not --
 * so a portrait picked through the file manager came back lying on its side
 * while the canvas, which the engine draws, was upright.
 *
 * <p>So: read the tag first. When it says the pixels are turned, decode them
 * here and turn them once. When it says nothing, the provider's thumbnail is
 * used, but its proportions are checked against the dimensions MediaStore
 * records for the file -- a 90-degree disagreement there is the tag that was
 * never written. The export sheet picks photographs by their pictures; a
 * sideways tile is a photograph the user cannot recognise.
 */
final class BatchThumbs {

    private BatchThumbs() { }

    static Bitmap load(Context ctx, Uri uri, int px) {
        if (ctx == null || uri == null) return null;
        final int target = Math.max(24, px);
        final int orientation = orientationOf(ctx, uri);
        final boolean turned = orientation != ExifInterface.ORIENTATION_NORMAL
                && orientation != ExifInterface.ORIENTATION_UNDEFINED;

        if (!turned && Build.VERSION.SDK_INT >= 29 && "content".equals(uri.getScheme())) {
            try {
                final Bitmap b = ctx.getContentResolver().loadThumbnail(
                        uri, new android.util.Size(target, target), null);
                if (b != null) return software(fitToFile(ctx, uri, b, orientation));
            } catch (Throwable t) {
                DebugSink.text("batch-thumbs", "provider " + uri + ": " + t.getClass().getSimpleName());
            }
        }
        try {
            final BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            java.io.InputStream in = ctx.getContentResolver().openInputStream(uri);
            if (in != null) {
                try { BitmapFactory.decodeStream(in, null, probe); } finally { in.close(); }
            }
            if (probe.outWidth > 0 && probe.outHeight > 0) {
                int sample = 1;
                final int longEdge = Math.max(probe.outWidth, probe.outHeight);
                while (longEdge / (sample * 2) >= target) sample *= 2;
                final BitmapFactory.Options opt = new BitmapFactory.Options();
                opt.inSampleSize = sample;
                opt.inPreferredConfig = Bitmap.Config.RGB_565;
                in = ctx.getContentResolver().openInputStream(uri);
                if (in != null) {
                    try {
                        final Bitmap b = BitmapFactory.decodeStream(in, null, opt);
                        if (b != null) return software(fitToFile(ctx, uri, turned(b, orientation), orientation));
                    } finally { in.close(); }
                }
            }
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "decode " + uri + ": " + t.getClass().getSimpleName());
        }
        return decodeViaImageDecoder(ctx, uri, target);
    }

    /** The tag, read once per call; -1 when the provider will not say. */
    private static int orientationOf(Context ctx, Uri uri) {
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in != null) {
                return new ExifInterface(in).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "exif stream: " + t.getClass().getSimpleName());
        }
        try (android.os.ParcelFileDescriptor fd =
                     ctx.getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd != null) {
                return new ExifInterface(fd.getFileDescriptor()).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "exif fd: " + t.getClass().getSimpleName());
        }
        return ExifInterface.ORIENTATION_NORMAL;
    }

    /**
     * Applies the tag to raw pixels and recycles the original.
     *
     * <p>All eight EXIF orientations, because a flip is one tag away and the
     * front camera of most phones writes one.
     */
    private static Bitmap turned(Bitmap b, int o) {
        if (b == null) return null;
        final Matrix m = new Matrix();
        switch (o) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180:      m.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:   m.setScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE:       m.setRotate(90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90:       m.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE:      m.setRotate(-90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270:      m.setRotate(-90); break;
            default: return b;
        }
        try {
            final Bitmap out = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (out != b) b.recycle();
            return out;
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "rotate: " + t.getClass().getSimpleName());
            return b;
        }
    }

    /**
     * **The tag that was never written.**
     *
     * <p>When the file carries no orientation and the decoded picture disagrees
     * with MediaStore's recorded width and height by exactly a quarter turn,
     * the pixels are what is wrong. Only that exact disagreement counts --
     * a different crop or a squared-off thumbnail must not be turned.
     */
    private static Bitmap fitToFile(Context ctx, Uri uri, Bitmap b, int orientation) {
        if (b == null || uri == null) return b;
        if (orientation != ExifInterface.ORIENTATION_NORMAL
                && orientation != ExifInterface.ORIENTATION_UNDEFINED) return b;
        final int[] known = mediaDims(ctx, uri);
        if (known == null || known[0] <= 0 || known[1] <= 0) return b;
        final int bw = b.getWidth(), bh = b.getHeight();
        if (bw <= 0 || bh <= 0) return b;
        final double decoded = (double) bw / bh;
        final double upright = (double) known[0] / known[1];
        if (Math.abs(decoded - upright) < 0.02) return b;
        if (Math.abs(decoded - 1.0 / upright) < 0.02) return turned(b, ExifInterface.ORIENTATION_ROTATE_90);
        return b;
    }

    private static int[] mediaDims(Context ctx, Uri uri) {
        if (!"content".equals(uri.getScheme())) return null;
        try (android.database.Cursor c = ctx.getContentResolver().query(uri,
                new String[]{MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                final int w = c.getInt(0), h = c.getInt(1);
                if (w > 0 && h > 0) return new int[]{w, h};
            }
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "dims: " + t.getClass().getSimpleName());
        }
        return null;
    }

    /**
     * A tile is drawn with a software canvas in the offscreen probe and a
     * hardware one in the sheet; a HARDWARE config bitmap only works in the
     * latter. The provider is allowed to hand one back, so make it a plain
     * bitmap before it reaches a Paint.
     */
    private static Bitmap software(Bitmap b) {
        if (b == null || b.getConfig() != Bitmap.Config.HARDWARE) return b;
        try {
            final Bitmap out = b.copy(Bitmap.Config.ARGB_8888, false);
            if (out != null) return out;
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "software: " + t.getClass().getSimpleName());
        }
        return b;
    }

    private static Bitmap decodeViaImageDecoder(Context ctx, Uri uri, int px) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            final ImageDecoder.Source src = ImageDecoder.createSource(ctx.getContentResolver(), uri);
            return ImageDecoder.decodeBitmap(src, (decoder, info, source) -> {
                final int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                int sample = 1;
                final int longEdge = Math.max(w, h);
                while (longEdge / (sample * 2) >= px) sample *= 2;
                decoder.setTargetSampleSize(sample);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        } catch (Throwable t) {
            DebugSink.text("batch-thumbs", "image-decoder: " + t.getClass().getSimpleName());
            return null;
        }
    }
}
