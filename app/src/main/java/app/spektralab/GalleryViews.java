/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.animation.ValueAnimator;
import android.widget.FrameLayout;

/**
 * The small, reusable plates of the archive: a label that always finds a face
 * for every glyph, the wordmark, the 4-chip emulsion bar, a square photograph,
 * the editorial tab row, and the mono toast.
 */
final class Label extends View {

    private final Archive A;
    private String text = "";
    private float sizePx = 12f;
    private Typeface face;
    private int color;
    private float trackingEm = 0f;
    private int align = 0;                  // 0 left, 1 centre, 2 right
    private boolean singleLine = true;
    private boolean uppercase;
    private boolean bold;
    private int borderPx = 0, borderColor = 0;
    private String shown;
    private String shownSrc;
    private int shownFor = -1;
    private int textHeight = 1;
    private float baselineY;

    Label(Context c, Archive A) {
        super(c);
        this.A = A;
        this.face = A.mono;
        this.color = A.text;
        setWillNotDraw(false);
    }

    void setText(String s) {
        s = s == null ? "" : s;
        if (uppercase) s = s.toUpperCase(java.util.Locale.US);
        if (s.equals(text)) return;
        text = s;
        requestLayout();
        invalidate();
    }

    String getText() { return text; }

    void setSizePx(float px) { sizePx = px; requestLayout(); invalidate(); }

    void setFace(Typeface tf) { face = tf; requestLayout(); invalidate(); }

    void setColor(int c) { color = c; invalidate(); }

    void setTrackingEm(float em) { trackingEm = em; requestLayout(); invalidate(); }

    void setAlign(int a) { align = a; invalidate(); }

    void setSingleLine(boolean on) { singleLine = on; }

    void setUppercase(boolean on) { uppercase = on; }

    void setBold(boolean on) { bold = on; invalidate(); }

    void setBorder(int color, float widthPx) {
        borderColor = color;
        borderPx = Math.max(1, Math.round(widthPx));
        invalidate();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        final int wMode = MeasureSpec.getMode(wSpec);
        final int hMode = MeasureSpec.getMode(hSpec);
        final float tw = A.measureEm(text, sizePx, face, trackingEm);
        A.paint.setTextSize(sizePx);
        A.paint.setTypeface(face);
        final Paint.FontMetricsInt fm = A.paint.getFontMetricsInt();
        textHeight = Math.max(Math.max(1, fm.descent - fm.ascent), Math.round(sizePx * 1.34f));
        int wantW = Math.round(tw) + getPaddingLeft() + getPaddingRight();
        int wantH = textHeight + getPaddingTop() + getPaddingBottom();
        if (wMode == MeasureSpec.EXACTLY) wantW = MeasureSpec.getSize(wSpec);
        else if (wMode == MeasureSpec.AT_MOST) wantW = Math.min(wantW, MeasureSpec.getSize(wSpec));
        if (hMode == MeasureSpec.EXACTLY) wantH = MeasureSpec.getSize(hSpec);
        else if (hMode == MeasureSpec.AT_MOST) wantH = Math.min(wantH, MeasureSpec.getSize(hSpec));
        setMeasuredDimension(Math.max(1, wantW), Math.max(1, wantH));
    }

    private float textWidth(String s, float size) {
        return A.measureEm(s, size, face, trackingEm);
    }

    /**
     * Ellipsis rather than a hard cut at the cell edge.
     *
     * <p>**Translate before cutting.** `A.drawEm` translates on the way to the
     * canvas, so a Chinese label trimmed here would be trimmed in Chinese and
     * then half-translated -- visible as a mixed row in English. The cache key
     * is the translated string, so a language switch invalidates it.
     */
    private String fit(float avail) {
        final String src = Lang.t(text);
        if (shown != null && shownFor == getWidth() && src.equals(shownSrc)) return shown;
        shownSrc = src;
        shownFor = getWidth();
        if (textWidth(src, sizePx) <= avail) { shown = src; return shown; }
        String s = src;
        while (s.length() > 1 && textWidth(s + "\u2026", sizePx) > avail) {
            s = s.substring(0, s.length() - 1);
        }
        shown = s + "\u2026";
        return shown;
    }

    @Override protected void onDraw(Canvas c) {
        if (borderPx > 0) {
            final Paint p = A.paint;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(borderPx);
            p.setColor(borderColor);
            c.drawRect(borderPx * 0.5f, borderPx * 0.5f,
                    getWidth() - borderPx * 0.5f, getHeight() - borderPx * 0.5f, p);
            p.setStyle(Paint.Style.FILL);
        }
        if (text.isEmpty()) return;
        final String draw = fit(getWidth() - getPaddingLeft() - getPaddingRight());
        float x = getPaddingLeft();
        if (align == 1) x = getWidth() * 0.5f;
        else if (align == 2) x = getWidth() - getPaddingRight();
        // Baseline from the font's own metrics: the old `0.5h + 0.36em` pushed
        // a padded label's glyphs below its box (a 14 dp top inset cut the
        // recipe sheet's last row in half).
        A.paint.setTextSize(sizePx);
        A.paint.setTypeface(face);
        final Paint.FontMetricsInt fm = A.paint.getFontMetricsInt();
        final int inner = getHeight() - getPaddingTop() - getPaddingBottom();
        final int th = Math.max(1, fm.descent - fm.ascent);
        final float baseline = getPaddingTop() + (inner - th) * 0.5f - fm.ascent;
        A.paint.setFakeBoldText(bold);
        A.drawEm(c, draw, x, baseline, sizePx, face, color, trackingEm, align);
        A.paint.setFakeBoldText(false);
    }
}

/** `spektra` bold + `lab` light, tight and on one baseline. */
final class Wordmark extends View {

    private final Archive A;
    private float sizePx;

    Wordmark(Context c, Archive A) {
        super(c);
        this.A = A;
        sizePx = 21f * c.getResources().getDisplayMetrics().scaledDensity;
        setWillNotDraw(false);
    }

    private float w(String s) { return A.measureEm(s, sizePx, A.dispB, -0.04f); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        final int wantW = Math.round(w("spektra") + w("lab"));
        final int wantH = Math.round(sizePx * 1.1f);
        setMeasuredDimension(resolveSize(wantW, wSpec), resolveSize(wantH, hSpec));
    }

    @Override protected void onDraw(Canvas c) {
        final float baseline = getHeight() * 0.5f + sizePx * 0.36f;
        A.drawEm(c, "spektra", 0, baseline, sizePx, A.dispB, A.text, -0.04f, 0);
        A.drawEm(c, "lab", w("spektra"), baseline, sizePx, A.dispL, A.text3, -0.04f, 0);
    }
}

/** The one arrow of the archive, drawn with the system face so it never tofu. */
final class Arrow extends View {

    private final Archive A;
    private final int color;
    private final float sizePx;

    Arrow(Context c, Archive A, int color, float sizePx) {
        super(c);
        this.A = A;
        this.color = color;
        this.sizePx = sizePx;
        setWillNotDraw(false);
    }

    @Override protected void onDraw(Canvas c) {
        final float baseline = getHeight() * 0.5f + sizePx * 0.36f;
        A.drawText(c, "\u2197", 0, baseline, sizePx, A.mono, color);
    }
}

/** Four flat emulsion chips; colours can cross-fade on a hero change. */
final class Swatches extends View {

    private final Archive A;
    private int[] colors = new int[4];
    private int[] from = new int[4];
    private float mix;
    private ValueAnimator anim;

    Swatches(Context c, Archive A) {
        super(c);
        this.A = A;
        setWillNotDraw(false);
    }

    void setColors(int[] next, boolean animate) {
        if (next == null || next.length < 4) return;
        if (anim != null) { anim.cancel(); anim = null; }
        if (!animate) {
            System.arraycopy(next, 0, colors, 0, 4);
            mix = 1f;
            invalidate();
            return;
        }
        from = colors.clone();
        colors = next.clone();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(320);
        anim.setInterpolator(Archive.EASE);
        anim.addUpdateListener(a -> { mix = (Float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override protected void onDraw(Canvas c) {
        final Paint p = A.paint;
        p.setStyle(Paint.Style.FILL);
        final float w = getWidth() / 4f;
        for (int i = 0; i < 4; ++i) {
            p.setColor(mix >= 1f ? colors[i] : Archive.mix(from[i], colors[i], mix));
            c.drawRect(i * w, 0, (i + 1) * w, getHeight(), p);
        }
    }
}

/** A square photograph. Centre-crop by default; 1:1 plates crop, never letterbox. */
final class PhotoView extends View {

    private final Archive A;
    private Bitmap bmp;
    private boolean loading, failed;
    private float pulse;
    private ValueAnimator anim;
    private boolean fit;
    private boolean matte;
    private int inset;
    private final RectF dst = new RectF();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    PhotoView(Context c, Archive A) {
        super(c);
        this.A = A;
        setWillNotDraw(false);
    }

    void setBitmap(Bitmap b) {
        bmp = b;
        if (b != null) failed = false;
        invalidate();
    }

    Bitmap getBitmap() { return bmp; }

    void setFit(boolean on) { fit = on; invalidate(); }

    /** Fill the letterbox bands with the same photograph, dimmed. */
    void setMatte(boolean on) { matte = on; invalidate(); }

    void setInset(int px) { inset = Math.max(0, px); invalidate(); }

    void setFailed(boolean on) { failed = on; invalidate(); }

    private int[] fallback;

    /**
     * Four colours to draw when the picture will not open.
     *
     * <p>Only the recipe cards set this. Their cover is a sample photograph
     * borrowed from the frame strip, and a deleted or unreadable sample used
     * to print "ERR" across the middle of a designed page. A recipe's identity
     * is its swatches (film, paper, light, shadow), so they stand in.
     */
    void setFallbackNumbers(int[] colours) { fallback = colours; invalidate(); }

    void setLoading(boolean on) {
        if (loading == on) return;
        loading = on;
        if (on) startPulse(); else stopPulse();
        invalidate();
    }

    private void startPulse() {
        if (anim != null) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1100);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.addUpdateListener(a -> { pulse = (Float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    private void stopPulse() {
        if (anim != null) { anim.cancel(); anim = null; }
    }

    @Override protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        final int w = getWidth() - inset * 2, h = getHeight() - inset * 2;
        if (w <= 0 || h <= 0) return;
        if (bmp == null) {
            A.fill(c, A.paint, inset, inset, inset + w, inset + h, A.imgPlaceholder);
            if (loading) {
                final float bw = w * 0.26f;
                final float x = inset + (w - bw) * pulse;
                A.fill(c, A.paint, x, inset + h - A.dp(2), x + bw, inset + h, A.accent);
            } else if (failed) {
                if (fallback != null && fallback.length >= 4) {
                    final float step = w / 4f;
                    for (int i = 0; i < 4; ++i) {
                        final float x0 = inset + Math.round(i * step);
                        final float x1 = inset + Math.round((i + 1) * step);
                        A.fill(c, A.paint, x0, inset, x1, inset + h, fallback[i]);
                    }
                } else {
                    A.drawText(c, "ERR", inset + w * 0.5f, inset + h * 0.5f + A.dp(4),
                            10f * getResources().getDisplayMetrics().scaledDensity, A.mono, A.text3,
                            Paint.Align.CENTER);
                }
            }
            return;
        }
        final float bw = bmp.getWidth(), bh = bmp.getHeight();
        if (fit) {
            final float s = Math.min(w / bw, h / bh);
            final float dw = bw * s, dh = bh * s;
            dst.set(inset + (w - dw) * 0.5f, inset + (h - dh) * 0.5f,
                    inset + (w + dw) * 0.5f, inset + (h + dh) * 0.5f);
        } else {
            final float s = Math.max(w / bw, h / bh);
            final float dw = bw * s, dh = bh * s;
            dst.set(inset + (w - dw) * 0.5f, inset + (h - dh) * 0.5f,
                    inset + (w + dw) * 0.5f, inset + (h + dh) * 0.5f);
        }
        c.save();
        c.clipRect(inset, inset, inset + w, inset + h);
        if (matte && fit) {
            // **Fill the letterbox with the photograph itself.** A 3:4 frame in
            // a 3:2 cover band left two grey columns that read as "the picture
            // did not load"; the same bitmap, centre-covered and dimmed, keeps
            // the band full without cropping the frame in front.
            final float s2 = Math.max(w / bw, h / bh);
            final float dw2 = bw * s2, dh2 = bh * s2;
            bgPaint.setAlpha(120);
            c.drawBitmap(bmp, null, new RectF(
                    inset + (w - dw2) * 0.5f, inset + (h - dh2) * 0.5f,
                    inset + (w + dw2) * 0.5f, inset + (h + dh2) * 0.5f), bgPaint);
        }
        c.drawBitmap(bmp, null, dst, p);
        c.restore();
    }
}

/**
 * Borderless editorial tabs: the label carries the weight, a 2 px rule carries
 * the state, and the rule slides instead of blinking.
 */
final class TabBar extends ViewGroup {

    private final Archive A;
    private final String[] items;
    private final Label[] labels;
    private final float gapPx;
    private int selected;
    private float ruleX, ruleW;
    private float fromX, fromW;
    private float ruleT = 1f;
    private ValueAnimator ruleAnim;

    interface OnTab { void onTab(int index); }
    private OnTab onTab;
    void setOnTab(OnTab l) { onTab = l; }

    TabBar(Context c, Archive A, String[] items) {
        super(c);
        this.A = A;
        this.items = items;
        this.gapPx = A.dp(30);
        this.labels = new Label[items.length];
        for (int i = 0; i < items.length; ++i) {
            final Label l = new Label(c, A);
            l.setText(items[i]);
            l.setSizePx(13f * c.getResources().getDisplayMetrics().scaledDensity);
            l.setFace(A.han);
            l.setPadding(A.dpi(1), 0, A.dpi(1), 0);
            l.setClickable(true);
            final int idx = i;
            l.setOnClickListener(v -> setSelected(idx, true));
            labels[i] = l;
            addView(l);
        }
        setWillNotDraw(false);
        setSelected(0, false);
    }

    int getSelected() { return selected; }

    void setSelected(int index, boolean animate) {
        if (index < 0 || index >= items.length) return;
        selected = index;
        for (int i = 0; i < labels.length; ++i) {
            labels[i].setColor(i == index ? A.text : A.text3);
            labels[i].setBold(i == index);
        }
        if (getWidth() > 0) animateRule(animate);
        if (animate && onTab != null) onTab.onTab(index);
        invalidate();
    }

    private void animateRule(boolean animate) {
        if (selected >= labels.length) return;
        final Label l = labels[selected];
        final float toX = l.getLeft();
        final float toW = l.getWidth();
        if (!animate) {
            ruleX = toX;
            ruleW = toW;
            ruleT = 1f;
            if (ruleAnim != null) { ruleAnim.cancel(); ruleAnim = null; }
            invalidate();
            return;
        }
        fromX = ruleX;
        fromW = ruleW;
        ruleT = 0f;
        if (ruleAnim != null) ruleAnim.cancel();
        ruleAnim = ValueAnimator.ofFloat(0f, 1f);
        ruleAnim.setDuration(280);
        ruleAnim.setInterpolator(Archive.EASE);
        ruleAnim.addUpdateListener(a -> {
            ruleT = (Float) a.getAnimatedValue();
            ruleX = fromX + (toX - fromX) * ruleT;
            ruleW = fromW + (toW - fromW) * ruleT;
            invalidate();
        });
        ruleAnim.start();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int total = 0;
        for (int i = 0; i < labels.length; ++i) {
            labels[i].measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            total += labels[i].getMeasuredWidth();
            if (i > 0) total += Math.round(gapPx);
        }
        setMeasuredDimension(resolveSize(total, wSpec), MeasureSpec.getSize(hSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int total = 0;
        for (Label lab : labels) total += lab.getMeasuredWidth();
        total += Math.round(gapPx) * (labels.length - 1);
        final int width = r - l;
        int x = Math.max(0, (width - total) / 2);
        final int h = b - t;
        for (Label lab : labels) {
            final int w = lab.getMeasuredWidth();
            lab.layout(x, 0, x + w, h);
            x += w + Math.round(gapPx);
        }
        animateRule(false);
    }

    @Override protected void onDraw(Canvas c) {
        if (ruleW <= 0) return;
        A.fill(c, A.paint, ruleX, getHeight() - A.dp(2), ruleX + ruleW, getHeight(), A.accent);
    }
}

/** A mono toast that rises 14 px and leaves after 1.8 s. */
final class ToastBar extends FrameLayout {

    private final Archive A;
    private final Label text;
    private final Runnable hide = () -> animate().cancel();

    ToastBar(Context c, Archive A) {
        super(c);
        this.A = A;
        text = new Label(c, A);
        text.setSizePx(10.5f * c.getResources().getDisplayMetrics().scaledDensity);
        text.setFace(A.mono);
        text.setColor(A.toastInk);
        text.setPadding(A.dpi(12), A.dpi(8), A.dpi(12), A.dpi(9));
        text.setBackground(new ColorDrawable(A.toastBg));
        addView(text);
    }

    void show(String message) {
        text.setText(message);
        // **The toast is added before the page and the workshop, so without
        // this every message drew one layer under the thing it was about.**
        // 「预设已全部上传」 read as "the button did nothing".
        bringToFront();
        setVisibility(View.VISIBLE);
        animate().cancel();
        setAlpha(0f);
        setTranslationY(A.dp(14));
        animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(Archive.EASE).start();
        removeCallbacks(hide);
        postDelayed(() -> animate().alpha(0f).translationY(A.dp(14))
                .setDuration(220).setInterpolator(Archive.EASE)
                .withEndAction(() -> setVisibility(View.GONE)).start(), 1800);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(hide);
        super.onDetachedFromWindow();
    }
}

/** A field underline: one hairline at the bottom, nothing on the other sides. */
final class HairlineField extends android.graphics.drawable.Drawable {

    private final int color;
    private final int thickness;
    private final Paint p = new Paint();

    HairlineField(int color, int thickness) {
        this.color = color;
        this.thickness = Math.max(1, thickness);
        p.setColor(color);
    }

    @Override public void draw(Canvas c) {
        final android.graphics.Rect b = getBounds();
        c.drawRect(b.left, b.bottom - thickness, b.right, b.bottom, p);
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }

    @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }

    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
