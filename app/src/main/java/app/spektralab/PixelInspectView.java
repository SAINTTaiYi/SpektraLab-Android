// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.util.function.Consumer;

/** Shows the actual full-size output one JPEG pixel to one physical display pixel. */
final class PixelInspectView extends View {
    private final File file;
    private final HandlerThread decoderThread = new HandlerThread("print-pixel-inspector");
    private final Handler background;
    private final Consumer<String> state;
    private final int imageW, imageH, paper;
    private BitmapRegionDecoder decoder; // worker only
    private Bitmap tile;                  // UI only
    private Rect tileRect, wanted;
    private int left, top, serial;
    private float x, y, restX, restY;
    private boolean positioned, busy, closed;

    PixelInspectView(Context context, File file, int width, int height, int paper, Consumer<String> state) {
        super(context);
        this.file = file; imageW = width; imageH = height; this.paper = paper; this.state = state;
        setContentDescription(Lang.t("原尺寸成片，拖动查看细节"));
        decoderThread.start(); background = new Handler(decoderThread.getLooper());
    }

    static Rect region(int left, int top, int vw, int vh, int w, int h) {
        final int x = Math.max(0, Math.min(left, w - vw)), y = Math.max(0, Math.min(top, h - vh));
        return new Rect(x, y, Math.min(w, x + vw), Math.min(h, y + vh));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;
        left += (positioned ? ow - w : imageW - w) / 2;
        top += (positioned ? oh - h : imageH - h) / 2;
        positioned = true;
        queue();
    }

    private void queue() {
        if (closed || getWidth() <= 0 || getHeight() <= 0) return;
        wanted = region(left, top, getWidth(), getHeight(), imageW, imageH);
        left = wanted.left; top = wanted.top;
        invalidate();
        if (busy || wanted.equals(tileRect)) return;
        busy = true;
        final Rect r = wanted;
        final int ticket = ++serial;
        background.post(() -> {
            Bitmap next = null;
            String problem = null;
            try {
                if (decoder == null) decoder = BitmapRegionDecoder.newInstance(file.getAbsolutePath(), false);
                if (decoder == null || decoder.getWidth() != imageW || decoder.getHeight() != imageH)
                    throw new java.io.IOException("invalid full-size JPEG");
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 1; opts.inScaled = false;
                next = decoder.decodeRegion(r, opts);
                if (next == null || next.getWidth() != r.width() || next.getHeight() != r.height())
                    throw new java.io.IOException("could not decode exact tile");
            } catch (Exception | OutOfMemoryError e) { problem = e.getMessage() == null ? e.toString() : e.getMessage(); }
            final Bitmap result = next; final String error = problem;
            new Handler(getContext().getMainLooper()).post(() -> {
                if (closed || ticket != serial) { if (result != null) result.recycle(); return; }
                busy = false;
                if (error != null) {
                    if (result != null) result.recycle();
                    state.accept(error);
                    return;
                }
                tile = result; tileRect = r; // hardware Canvas may still reference the old bitmap
                state.accept(null);
                invalidate();
                if (!r.equals(wanted)) queue();
            });
        });
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(paper);
        if (tile == null) return;
        final int l = tileRect.left - left + Math.max(0, (getWidth() - imageW) / 2);
        final int t = tileRect.top - top + Math.max(0, (getHeight() - imageH) / 2);
        c.drawBitmap(tile, null, new Rect(l, t, l + tile.getWidth(), t + tile.getHeight()), null);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x = e.getX(); y = e.getY(); restX = restY = 0f;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() != 1) return true;
                restX += x - e.getX(); restY += y - e.getY();
                final int dx = Math.round(restX), dy = Math.round(restY);
                left += dx; top += dy; restX -= dx; restY -= dy;
                x = e.getX(); y = e.getY(); queue();
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                final int remaining = e.getActionIndex() == 0 ? 1 : 0;
                x = e.getX(remaining); y = e.getY(remaining); restX = restY = 0f;
                return true;
            default:
                return true;
        }
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        close();
    }

    void close() {
        if (closed) return;
        closed = true; ++serial; tile = null;
        background.post(() -> {
            try { if (decoder != null) decoder.recycle(); }
            finally { file.delete(); decoderThread.quitSafely(); }
        });
    }
}
