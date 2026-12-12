package app.spektralab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;

/**
 * **The batch picker: a four-column contact sheet with a real 2-D marquee.**
 *
 * <p>The export sheet used to offer one batch and one only -- every frame in
 * the strip, in strip order. That is the right default and the wrong ceiling:
 * a roll of twelve where four frames matter meant exporting eight photographs
 * to the album and deleting them there.
 *
 * <p>So this is the strip, made choosable. A tap toggles one frame; a drag
 * draws a box and everything the box touches is taken. The direction is read
 * from where the drag *started*, the way a file manager does it: start on an
 * unselected frame and the box adds (accent, `+N`), start on a selected one
 * and the box takes away (dark red, dashed, `−N`). That single rule removes
 * the need for a mode switch to subtract, which is the one operation a batch
 * picker needs every time.
 *
 * <p>Touch: a plain drag scrolls the sheet when there is somewhere to scroll
 * to; hold still for 220 ms on a frame and the box takes over with a haptic
 * tick. With {@link #setMarqueeMode(boolean) 框选} on, a drag draws the box
 * immediately and the grid keeps the gesture for itself. A mouse (DeX, a
 * tablet with a trackpad) always drags a box -- there is no such thing as a
 * mouse scroll by dragging here.
 *
 * <p>Everything is drawn: the tiles are custom views, the selection badge is
 * text in a square, and the marquee is a rectangle painted over the children
 * in {@link #dispatchDraw}. No nested layouts per frame, because a roll can be
 * 150 frames and this view is rebuilt every time the sheet opens.
 */
final class BatchMarqueeGrid extends ViewGroup {

    /** The panel owns the model; the grid only reports gestures. */
    interface Listener {
        boolean isSelected(String key);
        void onTap(String key);
        void onMarquee(boolean select, ArrayList<String> keys);
    }

    /** One frame as the grid needs it: a key, its frame number, and a picture. */
    static final class Tile {
        final String key;
        final String code;
        final boolean current;
        Bitmap bmp;
        boolean selected;
        int order;
        Tile(String key, String code, Bitmap bmp, boolean current) {
            this.key = key;
            this.code = code;
            this.bmp = bmp;
            this.current = current;
        }
    }

    private static final int COLUMNS = 4;
    private static final int MAX_H_DP = 208;
    /** The export sheet's own ceiling (v6): 186 dp, and no inner padding. */
    private static final int FLAT_MAX_H_DP = 186;
    private static final int PAD_DP = 8;
    private static final int GAP_DP = 6;
    private static final int TAP_SLOP_DP = 6;
    private static final int PRESS_CANCEL_DP = 8;
    private static final int LONG_PRESS_MS = 220;
    private static final int EDGE_DP = 24;

    private static final int MQ_NONE = 0, MQ_SELECT = 1, MQ_DESELECT = 2;

    private final ArrayList<TileView> views = new ArrayList<>();
    private final LinkedHashMap<String, TileView> byKey = new LinkedHashMap<>();
    private final ArrayList<Tile> tiles = new ArrayList<>();
    private Listener listener;

    private float density, scaled;
    private int tileSize, gapPx, padPx, maxHeightPx, edgePx;
    private int scrollOffset;

    private boolean marqueeMode;
    /**
     * **The export sheet's look (v6).** The album's contact sheet dims an
     * unselected frame by desaturating it; the export sheet dims by opacity
     * alone and marks a selected one with a 1.5 dp accent edge and a 15 dp
     * numbered square in the corner. Both are this view, so the difference is
     * a mode rather than a second class.
     */
    private boolean flat;
    private int cAccentSoft = 0x24000000, cDeselSoft = 0x24000000;
    private boolean pressing, marqueeActive, marqueeSelect;
    /** **A scroll is not a tap.** The scroll branch re-anchors `downX/downY`
     *  on every move, so by the time the finger lifts the distance to the
     *  anchor is zero -- without this flag, every scroll ended by toggling the
     *  tile it stopped on. */
    private boolean dragged;
    private int activePointer = -1;
    private float downX, downY;          // viewport coords
    private float boxStartX, boxStartY;  // content coords
    private float lastX, lastY;          // viewport coords
    private TileView downTile;
    private final LinkedHashSet<String> touched = new LinkedHashSet<>();
    private final Runnable longPress = this::beginMarquee;
    private final Runnable edgeScroll = this::edgeScrollTick;

    private int cAccent = 0xFF162CA6;
    private int cOnAccent = 0xFFFFFFFF;
    private int cLine = 0xFFB5BAC4;
    private int cTileBg = 0xFFCFD4DC;
    private int cDeselect = 0xFFA83228;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private Typeface monoFace, monoBoldFace, hanFace;
    private final Paint textMono = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textHan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics monoFm = new Paint.FontMetrics();
    private final Paint.FontMetrics hanFm = new Paint.FontMetrics();
    private final ColorMatrixColorFilter desat =
            new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                    0.55f + 0.45f * 0.2126f, 0.45f * 0.7152f, 0.45f * 0.0722f, 0, 0,
                    0.45f * 0.2126f, 0.55f + 0.45f * 0.7152f, 0.45f * 0.0722f, 0, 0,
                    0.45f * 0.2126f, 0.45f * 0.7152f, 0.55f + 0.45f * 0.0722f, 0, 0,
                    0, 0, 0, 1, 0
            }));
    private final ColorMatrixColorFilter desatHard =
            new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                    0.35f + 0.65f * 0.2126f, 0.65f * 0.7152f, 0.65f * 0.0722f, 0, 0,
                    0.65f * 0.2126f, 0.35f + 0.65f * 0.7152f, 0.65f * 0.0722f, 0, 0,
                    0.65f * 0.2126f, 0.65f * 0.7152f, 0.35f + 0.65f * 0.0722f, 0, 0,
                    0, 0, 0, 1, 0
            }));

    BatchMarqueeGrid(Context ctx, Typeface mono, Typeface monoBold, Typeface han) {
        super(ctx);
        density = getResources().getDisplayMetrics().density;
        scaled = getResources().getDisplayMetrics().scaledDensity;
        padPx = dp(PAD_DP);
        gapPx = dp(GAP_DP);
        maxHeightPx = dp(MAX_H_DP);
        edgePx = dp(EDGE_DP);
        setWillNotDraw(false);
        monoFace = mono == null ? Typeface.MONOSPACE : mono;
        monoBoldFace = monoBold == null ? monoFace : monoBold;
        hanFace = han == null ? Typeface.DEFAULT : han;
        textMono.setTypeface(monoFace);
        textMono.setTextSize(sp(8.5f));
        textHan.setTypeface(hanFace);
        textHan.setTextSize(sp(8.5f));
        textMono.getFontMetrics(monoFm);
        textHan.getFontMetrics(hanFm);
        setClickable(true);
        setFocusable(true);
    }

    void setColors(int accent, int onAccent, int line, int tileBg, int deselect) {
        cAccent = accent;
        cOnAccent = onAccent;
        cLine = line;
        cTileBg = tileBg;
        cDeselect = deselect;
        invalidate();
    }

    void setListener(Listener l) { listener = l; }

    /**
     * The export sheet's variant: no inner padding (the drawer supplies the
     * 20 dp), a 186 dp ceiling, and the opacity/accent-edge tile language.
     */
    void setFlat(boolean on) {
        if (flat == on) return;
        flat = on;
        padPx = on ? 0 : dp(PAD_DP);
        maxHeightPx = dp(on ? FLAT_MAX_H_DP : MAX_H_DP);
        requestLayout();
        invalidate();
    }

    /** The marquee's two fills, as the sheet's tokens define them. */
    void setMarqueeFill(int add, int sub) {
        cAccentSoft = add;
        cDeselSoft = sub;
        invalidate();
    }

    void setMarqueeMode(boolean on) {
        if (marqueeMode == on) return;
        marqueeMode = on;
        if (!on) cancelMarquee();
    }

    boolean isMarqueeMode() { return marqueeMode; }

    void setTiles(java.util.List<Tile> list) {
        cancelMarquee();
        removeAllViews();
        views.clear();
        byKey.clear();
        tiles.clear();
        if (list != null) tiles.addAll(list);
        for (Tile t : tiles) {
            final TileView v = new TileView(t);
            views.add(v);
            byKey.put(t.key, v);
            addView(v, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        scrollOffset = 0;
        requestLayout();
        invalidate();
    }

    void setThumbnail(String key, Bitmap bmp) {
        final TileView v = byKey.get(key);
        if (v == null) return;
        v.tile.bmp = bmp;
        v.invalidate();
    }

    /** The ordered picks, as the export will write them. */
    void setSelection(java.util.List<String> orderedKeys) {
        for (TileView v : views) {
            final int idx = orderedKeys == null ? -1 : orderedKeys.indexOf(v.tile.key);
            final boolean sel = idx >= 0;
            if (v.tile.selected != sel || v.tile.order != idx + 1) {
                v.tile.selected = sel;
                v.tile.order = sel ? idx + 1 : 0;
                v.invalidate();
            }
        }
    }

    // ------------------------------------------------------------------ layout

    private int rowCount() { return (tiles.size() + COLUMNS - 1) / COLUMNS; }

    private int contentHeight() {
        final int rows = rowCount();
        if (rows == 0) return padPx * 2;
        return padPx * 2 + rows * tileSize + (rows - 1) * gapPx;
    }

    private int maxScroll() { return Math.max(0, contentHeight() - getHeight()); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        final int width = Math.max(1, MeasureSpec.getSize(widthSpec));
        tileSize = Math.max(dp(24), (width - padPx * 2 - gapPx * 3) / COLUMNS);
        final int want = Math.min(contentHeight(), maxHeightPx);
        final int height = resolveSize(want, heightSpec);
        setMeasuredDimension(width, height);
        final int exact = MeasureSpec.makeMeasureSpec(tileSize, MeasureSpec.EXACTLY);
        for (TileView v : views) v.measure(exact, exact);
        if (scrollOffset > maxScroll()) scrollOffset = maxScroll();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < views.size(); ++i) {
            final int row = i / COLUMNS, col = i % COLUMNS;
            final int x = padPx + col * (tileSize + gapPx);
            final int y = padPx + row * (tileSize + gapPx);
            views.get(i).layout(x, y, x + tileSize, y + tileSize);
        }
        if (scrollOffset > maxScroll()) scrollOffset = maxScroll();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        final int save = canvas.save();
        canvas.translate(0, -scrollOffset);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
        drawMarquee(canvas);
    }

    private void drawMarquee(Canvas c) {
        if (!marqueeActive) return;
        final float cx = lastX, cy = lastY;
        final float left = Math.min(boxStartX, cx);
        final float right = Math.max(boxStartX, cx);
        final float top = Math.min(boxStartY - scrollOffset, cy);
        final float bottom = Math.max(boxStartY - scrollOffset, cy);

        final int accent = marqueeSelect ? cAccent : cDeselect;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(flat ? (marqueeSelect ? cAccentSoft : cDeselSoft)
                : ((accent & 0x00FFFFFF) | (marqueeSelect ? 0x29000000 : 0x1F000000)));
        c.drawRect(left, top, right, bottom, fill);

        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(flat ? 1 : 1.5f));
        stroke.setColor(accent);
        // **Dashed in both directions (v6).** The album's add-box is solid so
        // that the deselect box is the only dashed one; the sheet dashes both,
        // because there the box is a lasso and the colour says which way it cuts.
        if (flat || !marqueeSelect) {
            stroke.setPathEffect(new DashPathEffect(new float[]{dp(3), dp(2)}, 0));
        } else {
            stroke.setPathEffect(null);
        }
        c.drawRect(left, top, right, bottom, stroke);
        stroke.setPathEffect(null);

        // The count rides on the corner of the box: above it when there is
        // room, inside it when the box is already at the top of the viewport.
        // **It is the delta, not the hit count** -- a box drawn over four
        // already-selected frames in add mode says "+0", which is the truth.
        int delta = touched.size();
        if (flat && listener != null) {
            delta = 0;
            for (String k : touched) {
                final boolean on = listener.isSelected(k);
                if (marqueeSelect ? !on : on) ++delta;
            }
        }
        final String num = (marqueeSelect ? "+" : "\u2212") + delta;
        textMono.setTextSize(sp(9.5f));
        textMono.setTypeface(monoBoldFace);
        textMono.getFontMetrics(monoFm);
        final float nw = textMono.measureText(num);
        textHan.setTextSize(sp(9.5f));
        textHan.getFontMetrics(hanFm);
        final float hw = textHan.measureText("\u5f20");
        final float bw = nw + hw + dp(10), bh = dp(16);
        float bx = right - bw, by = top - bh - dp(4);
        if (by < 0) by = top + dp(2);
        if (bx < 0) bx = 0;
        fill.setColor(accent);
        c.drawRect(bx, by, bx + bw, by + bh, fill);
        final int tagInk = flat && !marqueeSelect ? 0xFFFFFFFF : cOnAccent;
        textMono.setColor(tagInk);
        textHan.setColor(tagInk);
        final float baseline = by + (bh - (monoFm.descent - monoFm.ascent)) / 2f - monoFm.ascent;
        c.drawText(num, bx + dp(5), baseline, textMono);
        c.drawText("\u5f20", bx + dp(5) + nw, baseline, textHan);
        textMono.setTextSize(sp(8.5f));
        textMono.setTypeface(monoFace);
    }

    // ------------------------------------------------------------------- touch

    private int slopPx() { return dp(TAP_SLOP_DP); }

    private float xInContent(float viewportY) { return viewportY + scrollOffset; }

    private TileView tileAt(float x, float yContent) {
        for (TileView v : views) {
            if (x >= v.getLeft() && x < v.getRight()
                    && yContent >= v.getTop() && yContent < v.getBottom()) return v;
        }
        return null;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                pressing = true;
                marqueeActive = false;
                dragged = false;
                activePointer = e.getPointerId(0);
                downX = e.getX();
                downY = e.getY();
                lastX = downX;
                lastY = downY;
                downTile = tileAt(downX, xInContent(downY));
                removeCallbacks(longPress);
                removeCallbacks(edgeScroll);
                if (marqueeMode) {
                    lockParent();
                } else if (isMouse(e)) {
                    // The box arms on movement, but the parent must not take a
                    // mouse drag for a scroll.
                    lockParent();
                } else if (canScroll()) {
                    // A scrollable grid owns vertical drags; the sheet can be
                    // scrolled from anywhere else in it.
                    lockParent();
                }
                // **A hold still arms the box even when the grid can scroll.**
                // The timer is disarmed the moment the finger travels past
                // 8 dp, so a real scroll never waits 220 ms, and a roll of ten
                // keeps the same long-press shortcut a roll of four has.
                if (!marqueeMode && !isMouse(e) && downTile != null) {
                    postDelayed(longPress, LONG_PRESS_MS);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!pressing || e.getPointerId(0) != activePointer) return true;
                final float x = e.getX(), y = e.getY();
                final float dx = x - downX, dy = y - downY;
                final float dist = (float) Math.hypot(dx, dy);
                lastX = x;
                lastY = y;
                if (marqueeActive) {
                    updateMarquee(x, y);
                    return true;
                }
                if (dist > dp(PRESS_CANCEL_DP)) removeCallbacks(longPress);
                final boolean drag = dist > slopPx();
                if (drag) dragged = true;
                if (drag && (marqueeMode || isMouse(e))) {
                    beginMarquee();
                    updateMarquee(x, y);
                    return true;
                }
                if (drag && canScroll()) {
                    scrollByPx((int) (downY - y));
                    downY = y;
                    downX = x;
                    return true;
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (!pressing) return true;
                removeCallbacks(longPress);
                removeCallbacks(edgeScroll);
                final float x = e.getX(), y = e.getY();
                final float dist = (float) Math.hypot(x - downX, y - downY);
                if (marqueeActive) {
                    finishMarquee(true);
                    return true;
                }
                pressing = false;
                activePointer = -1;
                if (!dragged && dist <= slopPx() && downTile != null && listener != null) {
                    listener.onTap(downTile.tile.key);
                }
                downTile = null;
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                removeCallbacks(longPress);
                removeCallbacks(edgeScroll);
                if (marqueeActive) finishMarquee(false);
                pressing = false;
                activePointer = -1;
                downTile = null;
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private boolean isMouse(MotionEvent e) {
        return e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE;
    }

    private boolean canScroll() { return maxScroll() > 0; }

    private void lockParent() {
        final ViewParent p = getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(true);
    }

    private void scrollByPx(int dy) {
        final int before = scrollOffset;
        scrollOffset = Math.max(0, Math.min(maxScroll(), scrollOffset + dy));
        if (scrollOffset != before) {
            invalidate();
            if (marqueeActive) updateMarquee(lastX, lastY);
        }
    }

    // ----------------------------------------------------------------- marquee

    private void beginMarquee() {
        if (marqueeActive || !pressing) return;
        removeCallbacks(longPress);
        marqueeActive = true;
        marqueeSelect = downTile == null || listener == null || !listener.isSelected(downTile.tile.key);
        boxStartX = downX;
        boxStartY = xInContent(downY);
        lastX = downX;
        lastY = downY;
        touched.clear();
        lockParent();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        updateMarquee(downX, downY);
    }

    private void updateMarquee(float x, float y) {
        if (!marqueeActive) return;
        lastX = x;
        lastY = y;

        final float left = Math.min(boxStartX, x);
        final float right = Math.max(boxStartX, x);
        final float top = Math.min(boxStartY, xInContent(y));
        final float bottom = Math.max(boxStartY, xInContent(y));

        touched.clear();
        for (TileView v : views) {
            final boolean hit = !(v.getRight() < left || v.getLeft() > right
                    || v.getBottom() < top || v.getTop() > bottom);
            if (hit) {
                touched.add(v.tile.key);
                v.mq = marqueeSelect ? MQ_SELECT : MQ_DESELECT;
            } else {
                v.mq = MQ_NONE;
            }
            v.invalidate();
        }
        invalidate();
        autoScrollIfNeeded();
    }

    private void autoScrollIfNeeded() {
        removeCallbacks(edgeScroll);
        if (!marqueeActive) return;
        final boolean nearTop = lastY < edgePx && scrollOffset > 0;
        final boolean nearBottom = lastY > getHeight() - edgePx && scrollOffset < maxScroll();
        if (nearTop || nearBottom) {
            postOnAnimation(edgeScroll);
        }
    }

    private void edgeScrollTick() {
        if (!marqueeActive) return;
        final int step = dp(7);
        if (lastY < edgePx && scrollOffset > 0) scrollByPx(-step);
        else if (lastY > getHeight() - edgePx && scrollOffset < maxScroll()) scrollByPx(step);
        updateMarquee(lastX, lastY);
    }

    private void finishMarquee(boolean commit) {
        removeCallbacks(edgeScroll);
        final boolean select = marqueeSelect;
        final ArrayList<String> keys = new ArrayList<>(touched);
        for (TileView v : views) {
            v.mq = MQ_NONE;
            v.invalidate();
        }
        marqueeActive = false;
        pressing = false;
        activePointer = -1;
        downTile = null;
        touched.clear();
        invalidate();
        if (commit && listener != null && !keys.isEmpty()) listener.onMarquee(select, keys);
    }

    private void cancelMarquee() {
        removeCallbacks(longPress);
        removeCallbacks(edgeScroll);
        if (marqueeActive) finishMarquee(false);
        pressing = false;
        activePointer = -1;
        downTile = null;
    }

    @Override protected void onDetachedFromWindow() {
        cancelMarquee();
        super.onDetachedFromWindow();
    }

    // -------------------------------------------------------------------- tile

    private final class TileView extends View {
        final Tile tile;
        int mq = MQ_NONE;
        TileView(Tile t) {
            super(BatchMarqueeGrid.this.getContext());
            tile = t;
        }

        @Override protected void onDraw(Canvas c) {
            if (flat) { drawFlat(c); return; }
            final int w = getWidth(), h = getHeight();
            final boolean willSelect = mq == MQ_SELECT;
            final boolean willDeselect = mq == MQ_DESELECT;
            final boolean lit = tile.selected || willSelect;

            fill.setStyle(Paint.Style.FILL);
            fill.setColor(cTileBg);
            c.drawRect(0, 0, w, h, fill);

            if (tile.bmp != null && !tile.bmp.isRecycled()) {
                bitmapPaint.setAlpha(lit ? 255 : (willDeselect ? 140 : 107));
                bitmapPaint.setColorFilter(lit ? null : (willDeselect ? desatHard : desat));
                final int bw = tile.bmp.getWidth(), bh = tile.bmp.getHeight();
                if (bw > 0 && bh > 0) {
                    // Centre-cover: a contact sheet is a grid of squares, and a
                    // letterboxed 3:2 in a square reads as a broken tile.
                    final float scale = Math.max(w / (float) bw, h / (float) bh);
                    final int sw = Math.min(bw, Math.round(w / scale));
                    final int sh = Math.min(bh, Math.round(h / scale));
                    final int sx = (bw - sw) / 2, sy = (bh - sh) / 2;
                    final Rect src = new Rect(sx, sy, sx + sw, sy + sh);
                    final RectF dst = new RectF(0, 0, w, h);
                    c.drawBitmap(tile.bmp, src, dst, bitmapPaint);
                }
            }
            bitmapPaint.setAlpha(255);
            bitmapPaint.setColorFilter(null);

            // Border. Selected is 2 dp of accent inside the edge; an untouched
            // frame is a hairline, not a card with its own weight.
            fill.setStyle(Paint.Style.FILL);
            if (willDeselect) {
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(2));
                stroke.setColor(cDeselect);
                stroke.setPathEffect(new DashPathEffect(new float[]{dp(3), dp(2)}, 0));
                c.drawRect(dp(1), dp(1), w - dp(1), h - dp(1), stroke);
                stroke.setPathEffect(null);
            } else if (lit) {
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(2));
                stroke.setColor(cAccent);
                c.drawRect(dp(1), dp(1), w - dp(1), h - dp(1), stroke);
                if (willSelect && !tile.selected) {
                    stroke.setStrokeWidth(dp(1));
                    stroke.setColor(0xA6FFFFFF);
                    c.drawRect(dp(2.5f), dp(2.5f), w - dp(2.5f), h - dp(2.5f), stroke);
                }
            } else {
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(Math.max(1, dp(1)));
                stroke.setColor(cLine);
                c.drawRect(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f), stroke);
            }

            // The order badge, top-right. A selected frame carries the number
            // the batch will write it as; an unselected one carries the empty
            // square that says "tap me".
            if (tile.selected || willSelect) {
                final boolean numbered = tile.selected;
                final float s = dp(numbered ? 17 : 16);
                final float m = dp(4);
                fill.setColor(numbered ? cAccent : 0x9E000000);
                c.drawRect(w - m - s, m, w - m, m + s, fill);
                if (!numbered) {
                    stroke.setStyle(Paint.Style.STROKE);
                    stroke.setStrokeWidth(dp(1));
                    stroke.setColor(0xD9FFFFFF);
                    c.drawRect(w - m - s, m, w - m, m + s, stroke);
                } else {
                    textMono.setTextSize(sp(9.5f));
                    textMono.setColor(cOnAccent);
                    textMono.setTypeface(monoBoldFace);
                    textMono.getFontMetrics(monoFm);
                    final String n = String.valueOf(tile.order);
                    final float nx = w - m - s + (s - textMono.measureText(n)) / 2f;
                    final float ny = m + (s - (monoFm.descent - monoFm.ascent)) / 2f - monoFm.ascent;
                    c.drawText(n, nx, ny, textMono);
                    textMono.setTextSize(sp(8.5f));
                    textMono.setTypeface(monoFace);
                }
            } else {
                final float s = dp(16), m = dp(4);
                fill.setColor(0x47000000);
                c.drawRect(w - m - s, m, w - m, m + s, fill);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(1));
                stroke.setColor(0xD9FFFFFF);
                c.drawRect(w - m - s, m, w - m, m + s, stroke);
            }

            // 当前, top-left.
            if (tile.current) {
                textHan.setTextSize(sp(8.5f));
                textHan.setColor(0xFFFFFFFF);
                textHan.getFontMetrics(hanFm);
                final float pw = textHan.measureText("\u5f53\u524d") + dp(6);
                final float ph = dp(14);
                fill.setColor(0xD10E0E10);
                c.drawRect(dp(4), dp(4), dp(4) + pw, dp(4) + ph, fill);
                final float ty = dp(4) + (ph - (hanFm.descent - hanFm.ascent)) / 2f - hanFm.ascent;
                c.drawText("\u5f53\u524d", dp(7), ty, textHan);
            }

            // The frame number, bottom-left.
            textMono.setTextSize(sp(8.5f));
            textMono.setColor(0xFFF2F2EE);
            textMono.getFontMetrics(monoFm);
            final float cw = textMono.measureText(tile.code) + dp(6);
            final float ch = dp(13);
            fill.setColor(0xB80E0E10);
            c.drawRect(dp(4), h - dp(4) - ch, dp(4) + cw, h - dp(4), fill);
            final float cy = h - dp(4) - ch + (ch - (monoFm.descent - monoFm.ascent)) / 2f - monoFm.ascent;
            c.drawText(tile.code, dp(7), cy, textMono);
        }

        /**
         * **The export sheet's tile (v6).**
         *
         * <p>Opacity is the whole dimming language: a frame nobody picked is the
         * same photograph at 0.44, with a 1 dp hairline; a picked one is at 1.0
         * with a 1.5 dp accent edge and a 15 dp numbered square flush in the
         * corner. No desaturation, no empty "tap me" square -- the sheet's
         * pick set is small and the numbers are the point.
         */
        private void drawFlat(Canvas c) {
            final int w = getWidth(), h = getHeight();
            final boolean willSelect = mq == MQ_SELECT;
            final boolean willDeselect = mq == MQ_DESELECT;
            final boolean lit = tile.selected || willSelect;

            fill.setStyle(Paint.Style.FILL);
            fill.setColor(cTileBg);
            c.drawRect(0, 0, w, h, fill);

            if (tile.bmp != null && !tile.bmp.isRecycled()) {
                final int a = willDeselect ? 117 : (lit ? 255 : 112);   // 0.46 / 1.0 / 0.44
                bitmapPaint.setAlpha(a);
                bitmapPaint.setColorFilter(null);
                final int bw = tile.bmp.getWidth(), bh = tile.bmp.getHeight();
                if (bw > 0 && bh > 0) {
                    final float scale = Math.max(w / (float) bw, h / (float) bh);
                    final int sw = Math.min(bw, Math.round(w / scale));
                    final int sh = Math.min(bh, Math.round(h / scale));
                    final int sx = (bw - sw) / 2, sy = (bh - sh) / 2;
                    final Rect src = new Rect(sx, sy, sx + sw, sy + sh);
                    final RectF dst = new RectF(0, 0, w, h);
                    c.drawBitmap(tile.bmp, src, dst, bitmapPaint);
                }
                bitmapPaint.setAlpha(255);
            }

            // The edge. 1.5 dp of accent on a picked or about-to-be-picked
            // frame, 1 dp of hairline on one nobody asked for.
            if (willDeselect) {
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(1.5f));
                stroke.setColor(cDeselect);
                stroke.setPathEffect(new DashPathEffect(new float[]{dp(3), dp(2)}, 0));
                c.drawRect(dp(0.75f), dp(0.75f), w - dp(0.75f), h - dp(0.75f), stroke);
                stroke.setPathEffect(null);
            } else if (lit) {
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(1.5f));
                stroke.setColor(cAccent);
                c.drawRect(dp(0.75f), dp(0.75f), w - dp(0.75f), h - dp(0.75f), stroke);
            } else {
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(Math.max(1, dp(1)));
                stroke.setColor(cLine);
                c.drawRect(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f), stroke);
            }

            // The write order, flush in the top-right corner. Only a picked
            // frame carries one; a lasso about to add one shows the square
            // without a number, because the number is not decided yet.
            if (tile.selected || willSelect) {
                final float s = dp(15);
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(cAccent);
                c.drawRect(w - s, 0, w, s, fill);
                if (tile.selected) {
                    textMono.setTextSize(sp(9));
                    textMono.setColor(cOnAccent);
                    textMono.setTypeface(monoBoldFace);
                    textMono.getFontMetrics(monoFm);
                    final String n = String.valueOf(tile.order);
                    final float nx = w - s + (s - textMono.measureText(n)) / 2f;
                    final float ny = (s - (monoFm.descent - monoFm.ascent)) / 2f - monoFm.ascent;
                    c.drawText(n, nx, ny, textMono);
                    textMono.setTextSize(sp(8.5f));
                    textMono.setTypeface(monoFace);
                }
            }

            // 当前, top-left, on the frame the canvas is showing.
            if (tile.current) {
                textHan.setTextSize(sp(8));
                textHan.setColor(0xFFFFFFFF);
                textHan.getFontMetrics(hanFm);
                final float pw = textHan.measureText("\u5f53\u524d") + dp(8);
                final float ph = dp(14);
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(0xD1111111);
                c.drawRect(0, 0, pw, ph, fill);
                final float ty = (ph - (hanFm.descent - hanFm.ascent)) / 2f - hanFm.ascent;
                c.drawText("\u5f53\u524d", dp(4), ty, textHan);
            }

            // The frame number, bottom-left, on a shadow rather than a plate.
            textMono.setTextSize(sp(8.5f));
            textMono.setColor(0xFFF2F2EE);
            textMono.getFontMetrics(monoFm);
            final float cy = h - dp(5) - (monoFm.descent - monoFm.ascent) - monoFm.ascent;
            textMono.setShadowLayer(dp(1.5f), 0, dp(0.5f), 0xD9000000);
            c.drawText(tile.code, dp(6), cy, textMono);
            textMono.clearShadowLayer();
        }
    }

    // -------------------------------------------------------------------- units

    private int dp(float v) { return Math.round(v * density); }
    private float sp(float v) { return v * scaled; }
}
