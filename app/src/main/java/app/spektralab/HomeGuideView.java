/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The album's three-step optical viewfinder.
 *
 * <p>One canvas draws the restrained scrim, a **razor-sharp 0 dp cut-out**, the
 * four L-brackets, the AF readout and the 1 px engineering leader line; one
 * real card carries the words and the buttons. The cut-out is four rectangles
 * instead of `clipOutRect` on purpose: the four-band fill is pixel-identical on
 * every API level from 24 up and allocates nothing per frame.
 *
 * <p>The spring is the prototype's second-order integrator -- stiffness 260,
 * damping 26 -- integrated on the Choreographer so the brackets, the leader
 * line and the card all travel on the same frame. The loop parks itself once
 * the cut-out is quiet; a step change wakes it again.
 */
final class HomeGuideView extends FrameLayout implements Choreographer.FrameCallback {

    interface Host {
        /** The view the current step points at; null while the page is empty. */
        View target(int step);

        /** Scroll the album so the target is on screen before the cut-out lands. */
        void prepare(int step);

        /** The user tapped the highlighted control itself. */
        void onTarget(int step);

        /** 跳过 / 上一步 at 01 / 开始使用 at 03. The host also marks the guide done. */
        void onDismiss();
    }

    static final int STEPS = 3;

    private static final String[] TITLES = {
            "检验单观片台 · 集中挑片",
            "按胶卷自动分卷归档",
            "创意工坊 · 上传分享配方"
    };

    private static final String[] DESCS = {
            "点「检验单」进入背光观片台对照选片；右下角 DARKROOM 可随时返回暗房精修。",
            "所有显影作品会自动按胶片模拟装卷（每 36 张一卷），方便随时回溯整卷色调。",
            "浏览并套用社区胶片配方；点击「上传」可将你的显影参数与对比样片一键发布。"
    };

    private final Archive A;
    private final Host host;
    private final float scaled;

    private final Board board;
    private final Card card;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int scrim;

    // Spring state, in this view's pixels.
    private float x, y, w, h;
    private float tx, ty, tw, th;
    private float vx, vy, vw, vh;
    private boolean primed;
    private float lineProg;
    private int step;
    private boolean running;
    private boolean pressed;

    private long lastNs;
    private long settleUntil;

    HomeGuideView(Context c, Archive A, Host host) {
        super(c);
        this.A = A;
        this.host = host;
        this.scaled = c.getResources().getDisplayMetrics().scaledDensity;
        this.scrim = A.dark ? 0xBD000000 : 0x8A0D0D0F;

        setClickable(true);
        setWillNotDraw(false);
        setContentDescription(Lang.t("新手引导"));
        setBackgroundColor(0x00000000);

        board = new Board(c);
        addView(board, new FrameLayout.LayoutParams(-1, -1));

        card = new Card(c);
        addView(card, new FrameLayout.LayoutParams(-1, -2));
    }

    // ------------------------------------------------------------------ show

    void show() {
        if (running) return;
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().cancel();
        animate().alpha(1f).setDuration(200).start();
        primed = false;
        lineProg = 0f;
        applyStep(0, true);
        wake();
    }

    void hide() {
        running = false;
        lastNs = 0;
        animate().cancel();
        setAlpha(0f);
        setVisibility(GONE);
    }

    void advance() {
        if (step >= STEPS - 1) return;
        applyStep(step + 1, false);
        wake();
    }

    boolean isShowing() {
        return running && getVisibility() == VISIBLE;
    }

    private void wake() {
        running = true;
        lastNs = 0;
        settleUntil = System.nanoTime() + 1_500_000_000L;
        Choreographer.getInstance().removeFrameCallback(this);
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void applyStep(int s, boolean snap) {
        step = s;
        card.setStep(s);
        lineProg = 0f;
        host.prepare(s);
        if (syncTarget() && snap) {
            x = tx; y = ty; w = tw; h = th;
            vx = vy = vw = vh = 0f;
            primed = true;
        }
        requestLayout();
        invalidate();
        if (!primed) {
            postDelayed(() -> {
                if (!primed && syncTarget()) {
                    x = tx; y = ty; w = tw; h = th;
                    primed = true;
                    requestLayout();
                    invalidate();
                }
            }, 140L);
        }
    }

    /**
     * Re-read the target's box every frame. A programmatic scroll moves the
     * target under the cut-out, and the spring follows it instead of leaving
     * the brackets behind on the old row.
     */
    private boolean syncTarget() {
        final View t = host.target(step);
        if (t == null || t.getWidth() <= 0 || t.getHeight() <= 0) return false;
        // **Stop at the container this overlay was added to, not at the window.**
        // The album lives inside a root that is padded by the system insets; a
        // window-relative box would put every bracket one status bar too high.
        final View base = getParent() instanceof View ? (View) getParent() : this;
        final int[] o = offsetIn(t, base);
        final float padX = A.dp(step == 1 ? 4f : 8f);
        final float padY = A.dp(step == 1 ? 4f : 6f);
        tx = o[0] - padX;
        ty = o[1] - padY;
        tw = t.getWidth() + padX * 2f;
        th = t.getHeight() + padY * 2f;
        return true;
    }

    /** Left/top of `v` in `ancestor`'s coordinates, scroll-aware, probe-safe. */
    static int[] offsetIn(View v, View ancestor) {
        int ax = 0, ay = 0;
        View cur = v;
        while (cur != null && cur != ancestor) {
            ax += cur.getLeft();
            ay += cur.getTop();
            final ViewParent par = cur.getParent();
            if (par instanceof View) {
                final View pv = (View) par;
                ax -= pv.getScrollX();
                ay -= pv.getScrollY();
                cur = pv;
            } else {
                cur = null;
            }
        }
        return new int[]{ax, ay};
    }

    // ----------------------------------------------------------------- frame

    @Override public void doFrame(long ns) {
        if (!running || getVisibility() != VISIBLE) return;
        Choreographer.getInstance().postFrameCallback(this);
        if (lastNs == 0L) { lastNs = ns; return; }
        final float dt = Math.min(0.04f, (ns - lastNs) / 1_000_000_000f);
        lastNs = ns;

        if (!primed) {
            if (!syncTarget()) return;
            x = tx; y = ty; w = tw; h = th;
            vx = vy = vw = vh = 0f;
            primed = true;
        }
        syncTarget();
        integrate(dt);
        lineProg = Math.min(1f, lineProg + dt * 4.5f);
        placeCard();
        board.invalidate();

        final boolean quiet = Math.abs(vx) + Math.abs(vy) + Math.abs(vw) + Math.abs(vh) < 0.4f
                && Math.abs(tx - x) < 0.35f && Math.abs(ty - y) < 0.35f
                && Math.abs(tw - w) < 0.35f && Math.abs(th - h) < 0.35f
                && lineProg >= 1f && ns > settleUntil;
        if (quiet) {
            running = false;
            lastNs = 0L;
        }
    }

    private void integrate(float dt) {
        final float k = 260f, d = 26f;
        vx += ((tx - x) * k - vx * d) * dt;
        vy += ((ty - y) * k - vy * d) * dt;
        vw += ((tw - w) * k - vw * d) * dt;
        vh += ((th - h) * k - vh * d) * dt;
        x += vx * dt;
        y += vy * dt;
        w += vw * dt;
        h += vh * dt;
    }

    // ---------------------------------------------------------------- layout

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        final int W = r - l, H = b - t;
        board.layout(0, 0, W, H);
        final int cw = Math.max(1, W - A.dpi(32));
        card.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(1, H), MeasureSpec.AT_MOST));
        card.layout(A.dpi(16), 0, A.dpi(16) + cw, card.getMeasuredHeight());
        placeCard();
    }

    @Override protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        super.onSizeChanged(nw, nh, ow, oh);
        if (primed) {
            syncTarget();
            requestLayout();
        }
    }

    /**
     * The card sits 32 dp below the cut-out, and **flips above** when below
     * would run off the page -- the upload row lives at the bottom of the
     * album, so "below" is the one place it can never be.
     */
    private void placeCard() {
        final int ch = card.getMeasuredHeight();
        final int H = getHeight();
        if (ch <= 0 || H <= 0) return;
        // Step 03 points at the foot of the album. Until the page has actually
        // scrolled the row on screen the card has nowhere honest to sit; it
        // arrives with the target instead of flashing at the bottom first.
        if (step == STEPS - 1 && (y + h <= 0 || y >= H)) {
            card.setVisibility(INVISIBLE);
            return;
        }
        final float gap = A.dp(32);
        final float top0 = y, bottom0 = y + h;
        final float below = bottom0 + gap;
        final float above = top0 - gap - ch;
        final boolean fitsBelow = below + ch <= H - A.dp(16);
        final boolean fitsAbove = above >= A.dp(10);
        float top;
        if (step == STEPS - 1) {
            // The upload row lives at the foot of the album; the card must never
            // try to grow downwards from it.
            top = fitsAbove ? above : fitsBelow ? below : H - ch - A.dp(16);
        } else {
            top = fitsBelow ? below : fitsAbove ? above : H - ch - A.dp(16);
        }
        if (top < A.dp(10)) top = A.dp(10);
        card.setTranslationY(Math.round(top));
        if (card.getVisibility() != VISIBLE) card.setVisibility(VISIBLE);
    }

    // ----------------------------------------------------------------- touch

    @Override public boolean onTouchEvent(MotionEvent e) {
        final float px = e.getX(), py = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = inside(px, py);
                return true;
            case MotionEvent.ACTION_UP:
                if (pressed && inside(px, py)) {
                    pressed = false;
                    host.onTarget(step);
                    return true;
                }
                pressed = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                return true;
            default:
                return true;
        }
    }

    private boolean inside(float px, float py) {
        return px >= x && px <= x + w && py >= y && py <= y + h;
    }

    // ------------------------------------------------------------------ draw

    private final class Board extends View {
        Board(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas c) {
            drawOverlay(c);
        }
    }

    private void drawOverlay(Canvas c) {
        final int W = board.getWidth(), H = board.getHeight();
        final float l = x, t = y, r = x + w, b = y + h;
        if (W <= 0 || H <= 0) return;

        // 1 — the restrained scrim, as four bands so the cut-out stays exactly
        //     as sharp as the pixels under it (no anti-aliased clip edge).
        p.setStyle(Paint.Style.FILL);
        p.setColor(scrim);
        if (t > 0) c.drawRect(0, 0, W, t, p);
        if (b < H) c.drawRect(0, b, W, H, p);
        if (l > 0) c.drawRect(0, t, l, b, p);
        if (r < W) c.drawRect(r, t, W, b, p);

        // 2 — the four L-brackets, 9 dp arms, 2 dp stroke, 3 dp outside the box.
        final float out = A.dp(3);
        final float arm = A.dp(9);
        final float x0 = l - out, y0 = t - out, x1 = r + out, y1 = b + out;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, A.dp(2)));
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(0xFFFFFFFF);
        c.drawLine(x0, y0 + arm, x0, y0, p);
        c.drawLine(x0, y0, x0 + arm, y0, p);
        c.drawLine(x1 - arm, y0, x1, y0, p);
        c.drawLine(x1, y0, x1, y0 + arm, p);
        c.drawLine(x0, y1 - arm, x0, y1, p);
        c.drawLine(x0, y1, x0 + arm, y1, p);
        c.drawLine(x1 - arm, y1, x1, y1, p);
        c.drawLine(x1, y1, x1, y1 - arm, p);

        // 3 — the AF readout, 9 sp mono, outside the top-left corner.
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(A.monoS);
        p.setTextSize(9f * scaled);
        p.setColor(0xFFFFFFFF);
        final String af = "AF-LOCK · 0" + (step + 1) + "/03";
        final float afW = p.measureText(af);
        float afX = Math.max(A.dp(12), x0);
        // A target on the right edge would print the readout off-screen; it
        // slides left just enough instead of being clipped.
        if (afX + afW > W - A.dp(12)) afX = W - A.dp(12) - afW;
        float afY = y0 - A.dp(5);
        if (afY < A.dp(14)) afY = A.dp(14);
        c.drawText(af, afX, afY, p);

        // 4 — the 1 px engineering leader, drawn from the cut-out towards the
        //     card; the accent square lands only when the line has arrived.
        final float cardTop = card.getTop() + card.getTranslationY();
        final float cardBottom = cardTop + card.getMeasuredHeight();
        final boolean below = cardTop >= (b - A.dp(2));
        final float startX = Math.round((l + r) * 0.5f) + 0.5f;
        final float startY = below ? b + out : t - out;
        final float endY = below ? cardTop : cardBottom;
        final boolean forward = below ? endY > startY : endY < startY;
        if (forward) {
            final float cur = startY + (endY - startY) * lineProg;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0xFFFFFFFF);
            c.drawLine(startX, startY, startX, cur, p);
            if (lineProg > 0.85f) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(A.accent);
                c.drawRect(startX - A.dp(2.5f), endY - A.dp(2.5f),
                        startX + A.dp(2.5f), endY + A.dp(2.5f), p);
            }
        }
    }

    // ------------------------------------------------------------------ card

    private final class Card extends LinearLayout {

        private final Label tag;
        private final Label skip;
        private final TextView title;
        private final TextView desc;
        private final Bars bars;
        private final Label prev;
        private final Label next;

        Card(Context c) {
            super(c);
            setOrientation(VERTICAL);
            setWillNotDraw(false);
            setBackgroundColor(A.bg);
            setPadding(A.dpi(16), A.dpi(14), A.dpi(16), A.dpi(14));

            final LinearLayout head = new LinearLayout(c);
            head.setOrientation(HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);

            final View sq = new View(c);
            sq.setBackgroundColor(A.accent);
            head.addView(sq, new LinearLayout.LayoutParams(A.dpi(5), A.dpi(5)));

            tag = new Label(c, A);
            tag.setSizePx(sp(10.5f));
            tag.setFace(A.monoS);
            tag.setColor(A.accent);
            tag.setTrackingEm(0.08f);
            final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = A.dpi(6);
            head.addView(tag, tlp);
            head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

            skip = new Label(c, A);
            skip.setText("跳过");
            skip.setSizePx(sp(11.5f));
            skip.setFace(A.han);
            skip.setColor(A.text3);
            skip.setPadding(A.dpi(4), A.dpi(2), A.dpi(4), A.dpi(2));
            skip.setOnClickListener(v -> host.onDismiss());
            head.addView(skip, new LinearLayout.LayoutParams(-2, -2));

            addView(head, new LinearLayout.LayoutParams(-1, -2));

            title = textView(A.sansS, 15f, A.text);
            // OPPO Sans ships one weight; the prototype's 700 has to be a paint
            // smear on the CJK runs or the title reads as body text.
            title.getPaint().setFakeBoldText(true);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            final LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(-1, -2);
            tpl.topMargin = A.dpi(8);
            addView(title, tpl);

            desc = textView(A.sans, 12.5f, A.text2);
            desc.setMaxLines(2);
            desc.setEllipsize(TextUtils.TruncateAt.END);
            desc.setLineSpacing(0f, 1.45f);
            final LinearLayout.LayoutParams dpl = new LinearLayout.LayoutParams(-1, -2);
            dpl.topMargin = A.dpi(5);
            addView(desc, dpl);

            final View rule = new View(c);
            rule.setBackgroundColor(A.hairline);
            final LinearLayout.LayoutParams rpl = new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1)));
            rpl.topMargin = A.dpi(14);
            addView(rule, rpl);

            final LinearLayout foot = new LinearLayout(c);
            foot.setOrientation(HORIZONTAL);
            foot.setGravity(Gravity.CENTER_VERTICAL);

            bars = new Bars(c);
            foot.addView(bars, new LinearLayout.LayoutParams(-2, A.dpi(10)));
            foot.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

            prev = new Label(c, A);
            prev.setText("上一步");
            prev.setSizePx(sp(12f));
            prev.setFace(A.han);
            prev.setColor(A.text2);
            prev.setAlign(1);
            prev.setBorder(A.hairline, A.dp(1));
            prev.setPadding(A.dpi(10), 0, A.dpi(10), 0);
            prev.setOnClickListener(v -> {
                if (step > 0) {
                    applyStep(step - 1, false);
                    wake();
                }
            });
            foot.addView(prev, new LinearLayout.LayoutParams(-2, A.dpi(32)));

            next = new Label(c, A);
            next.setSizePx(sp(12f));
            next.setFace(A.monoM);
            next.setColor(A.onAccent);
            next.setAlign(1);
            next.setBackground(new android.graphics.drawable.ColorDrawable(A.accent));
            next.setPadding(A.dpi(14), 0, A.dpi(14), 0);
            next.setOnClickListener(v -> {
                if (step < STEPS - 1) {
                    applyStep(step + 1, false);
                    wake();
                } else {
                    host.onDismiss();
                }
            });
            final LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, A.dpi(32));
            nlp.leftMargin = A.dpi(8);
            foot.addView(next, nlp);

            final LinearLayout.LayoutParams fpl = new LinearLayout.LayoutParams(-1, -2);
            fpl.topMargin = A.dpi(12);
            addView(foot, fpl);
        }

        private TextView textView(Typeface face, float sp, int color) {
            final TextView t = new TextView(getContext());
            t.setIncludeFontPadding(false);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setTypeface(face);
            t.setTextColor(color);
            return t;
        }

        void setStep(int s) {
            tag.setText("GUIDE 0" + (s + 1) + " / 03");
            title.setText(A.runs(Lang.t(TITLES[s]), A.sansS));
            desc.setText(A.runs(Lang.t(DESCS[s]), A.sans));
            next.setText(s == STEPS - 1 ? "开始使用" : "下一项 →");
            prev.setVisibility(s == 0 ? GONE : VISIBLE);
            bars.setStep(s);
            requestLayout();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(A.bg);
            c.drawRect(0, 0, getWidth(), getHeight(), p);
            final float sw = Math.max(1f, A.dp(1));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            p.setColor(A.hairline);
            c.drawRect(sw * 0.5f, sw * 0.5f, getWidth() - sw * 0.5f, getHeight() - sw * 0.5f, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(A.accent);
            c.drawRect(0, 0, getWidth(), Math.max(1f, A.dp(2)), p);
        }
    }

    /** The three progress dashes; the current step only. */
    private final class Bars extends View {

        private int stepNow;

        Bars(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        void setStep(int s) {
            if (s == stepNow) return;
            stepNow = s;
            invalidate();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int bw = Math.round(A.dp(14));
            final int gap = Math.round(A.dp(5));
            setMeasuredDimension(bw * 3 + gap * 2, Math.max(1, MeasureSpec.getSize(hSpec)));
        }

        @Override protected void onDraw(Canvas c) {
            final float bw = A.dp(14);
            final float gap = A.dp(5);
            final float bh = Math.max(1f, A.dp(2));
            for (int i = 0; i < 3; ++i) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(i == stepNow ? A.accent : A.hairline);
                final float l = i * (bw + gap);
                c.drawRect(l, 0, l + bw, bh, p);
            }
        }
    }

    private float sp(float v) {
        return v * scaled;
    }

    // ------------------------------------------------------------- probes

    /** Off-device only: place the guide on a step with no Choreographer. */
    void probeShow(int stepIndex) {
        final int s = Math.max(0, Math.min(STEPS - 1, stepIndex));
        setVisibility(VISIBLE);
        setAlpha(1f);
        primed = false;
        applyStep(s, true);
        if (syncTarget()) {
            x = tx; y = ty; w = tw; h = th;
            vx = vy = vw = vh = 0f;
            primed = true;
        }
        lineProg = 1f;
        requestLayout();
        invalidate();
    }

    void probeSnap() {
        if (syncTarget()) {
            x = tx; y = ty; w = tw; h = th;
        }
        lineProg = 1f;
        primed = true;
        requestLayout();
        invalidate();
    }

    int probeStep() {
        return step;
    }

    float[] probeCutout() {
        return new float[]{x, y, w, h};
    }

    int[] probeCardBox() {
        return new int[]{card.getLeft(), card.getTop() + Math.round(card.getTranslationY()),
                card.getMeasuredWidth(), card.getMeasuredHeight()};
    }

    boolean probeCardAboveCutout() {
        return card.getTranslationY() + card.getMeasuredHeight() <= y + 1f;
    }
}
