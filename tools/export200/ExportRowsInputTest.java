// SPDX-License-Identifier: GPL-3.0-or-later
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Fill the actual JNI adapter's row buffers and compare to the editor's whole decode. */
public final class ExportRowsInputTest {
    public static void main(String[] files) {
        try { check(files); }
        catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }
    private static void check(String[] files) throws Exception {
        if (files.length != 8) throw new IllegalArgumentException("require EXIF 1..8 in order");
        Class<?> bands = Class.forName("app.spektralab.engine.SpektraLabEngine$JpegBands");
        Constructor<?> open = bands.getDeclaredConstructor(String.class); open.setAccessible(true);
        Method read = bands.getDeclaredMethod("readRows", int.class, int.class); read.setAccessible(true);
        for (int n = 1; n <= 8; ++n) {
            final Bitmap raw = BitmapFactory.decodeFile(files[n - 1]);
            final Matrix m = new Matrix();
            switch (n) {
                case 2: m.postScale(-1, 1); break;
                case 3: m.postRotate(180); break;
                case 4: m.postScale(1, -1); break;
                case 5: m.postRotate(90); m.postScale(-1, 1); break;
                case 6: m.postRotate(90); break;
                case 7: m.postRotate(-90); m.postScale(-1, 1); break;
                case 8: m.postRotate(270); break;
                default: break;
            }
            final Bitmap ref = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            final int w = ref.getWidth(), h = ref.getHeight();
            try (AutoCloseable reader = (AutoCloseable) open.newInstance(files[n - 1])) {
                final int[] want = new int[w * 41];
                for (int y = 0; y < h; y += 41) {
                    final int rows = Math.min(h - y, 41);
                    ref.getPixels(want, 0, w, 0, y, w, rows);
                    final int[] got = (int[])read.invoke(reader, y, rows);
                    for (int i = 0; i < w * rows; ++i) if (want[i] != got[i]) {
                        throw new AssertionError("EXIF " + n + " x=" + (i%w) + " y=" + (y+i/w)
                                + " expected=" + Integer.toHexString(want[i]) + " actual=" + Integer.toHexString(got[i]));
                    }
                }
                System.out.println("EXACT EXIF " + n + " " + w + "x" + h);
            } finally { if (ref != raw) ref.recycle(); raw.recycle(); }
        }
    }
}
