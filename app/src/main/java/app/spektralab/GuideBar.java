/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The light table's in-situ hint: one hairline bar above the hardware deck, a
 * 3 dp accent spine on the left, and **no scrim over the negatives**.
 *
 * <p>It is not dismissed by reading it. The moment the user actually toggles
 * the lamp or raises the loupe, the line turns accent-coloured
 * ("已掌握 · …已收起"), waits 700 ms so the eye can catch the change, then folds
 * to zero height over 300 ms and the mark is written. A hint that disappears on
 * a timer teaches nothing.
 */
final class GuideBar extends LinearLayout {

    private static final String HINT =
            "轻按左下「电源」开关灯箱 · 开启「放大镜」拖动检视颗粒与细节";
    private static final String MASTERED =
            "■ 已掌握 · 观片台操作提示已收起";

    private final Archive A;
    private final Bar bar;
    private final View sq;
    private final TextView text;
    private final Label dismiss;

    private final Runnable collapseTask = this::collapse;

    private boolean mastered;
    private boolean collapsed;

    GuideBar(Context c, Archive A) {
        super(c);
        this.A = A;
        setOrientation(VERTICAL);
        setPadding(A.dpi(18), 0, A.dpi(18), A.dpi(10));
        setBackgroundColor(A.bg);

        bar = new Bar(c);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(A.dpi(12), A.dpi(10), A.dpi(12), A.dpi(10));
        addView(bar, new LinearLayout.LayoutParams(-1, -2));

        sq = new View(c);
        sq.setBackgroundColor(A.accent);
        bar.addView(sq, new LinearLayout.LayoutParams(A.dpi(5), A.dpi(5)));

        text = new TextView(c);
        text.setIncludeFontPadding(false);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        text.setLineSpacing(0f, 1.45f);
        text.setTextColor(A.text);
        setLine(HINT);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = A.dpi(8);
        bar.addView(text, tlp);

        dismiss = new Label(c, A);
        dismiss.setText("知道了");
        dismiss.setSizePx(sp(11f));
        dismiss.setFace(A.han);
        dismiss.setColor(A.text);
        dismiss.setAlign(1);
        dismiss.setBackground(new android.graphics.drawable.ColorDrawable(A.tonal));
        dismiss.setBorder(A.hairline, A.dp(1));
        dismiss.setPadding(A.dpi(9), A.dpi(4), A.dpi(9), A.dpi(5));
        dismiss.setOnClickListener(v -> {
            if (collapsed) return;
            mastered = true;
            Guides.mark(getContext(), Guides.LIGHT_TABLE);
            collapse();
        });
        final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.leftMargin = A.dpi(10);
        bar.addView(dismiss, dlp);
    }

    private void setLine(String s) {
        text.setText(A.runs(Lang.t(s), A.sans));
    }

    /** Called by the power switch and the loupe: the user has used the bench. */
    void mastered() {
        if (mastered || collapsed) return;
        mastered = true;
        setLine(MASTERED);
        text.setTextColor(A.accent);
        // The line carries its own ■ now; the leading status square would be a
        // second one.
        sq.setVisibility(GONE);
        dismiss.setVisibility(GONE);
        Guides.mark(getContext(), Guides.LIGHT_TABLE);
        removeCallbacks(collapseTask);
        postDelayed(collapseTask, 700L);
    }

    private void collapse() {
        if (collapsed) return;
        collapsed = true;
        final ViewGroup.LayoutParams lp = getLayoutParams();
        final int from = getHeight() > 0 ? getHeight() : getMeasuredHeight();
        if (lp == null || from <= 0) {
            setVisibility(GONE);
            return;
        }
        final ValueAnimator anim = ValueAnimator.ofInt(from, 0);
        anim.setDuration(300L);
        anim.setInterpolator(Archive.EASE);
        anim.addUpdateListener(a -> {
            final int v = (Integer) a.getAnimatedValue();
            lp.height = v;
            setLayoutParams(lp);
            bar.setAlpha(Math.max(0f, v / (float) from));
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                setVisibility(GONE);
            }
        });
        anim.start();
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    /**「重置新手提示」: the mark is gone, so the bar comes back on next open. */
    void replay() {
        removeCallbacks(collapseTask);
        mastered = false;
        collapsed = false;
        final ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            setLayoutParams(lp);
        }
        setVisibility(VISIBLE);
        setAlpha(1f);
        bar.setAlpha(1f);
        sq.setVisibility(VISIBLE);
        dismiss.setVisibility(VISIBLE);
        text.setTextColor(A.text);
        setLine(HINT);
    }

    void probeMasterNow() { mastered(); }

    void probeCollapseNow() { collapse(); }

    String probeLine() { return text.getText().toString(); }

    boolean probeCollapsed() { return collapsed; }

    /** 1dp hairline box, 3dp accent spine. */
    private final class Bar extends LinearLayout {

        Bar(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas c) {
            final Paint p = A.paint;
            p.setStyle(Paint.Style.FILL);
            p.setColor(A.surface);
            c.drawRect(0, 0, getWidth(), getHeight(), p);
            final float sw = Math.max(1f, A.dp(1));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            p.setColor(A.hairline);
            c.drawRect(sw * 0.5f, sw * 0.5f, getWidth() - sw * 0.5f, getHeight() - sw * 0.5f, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(A.accent);
            c.drawRect(0, 0, Math.max(1f, A.dp(3)), getHeight(), p);
        }
    }
}
