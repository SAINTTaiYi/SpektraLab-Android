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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 * The upload sheet's three-step blueprint.
 *
 * <p>It is a header **inside** the form's scroll, never a modal: the user can
 * type through it, and the highlighted column follows what the form already
 * knows -- a sample picked moves 01 to 02, a name typed moves the accent to 03.
 * `收起 ×` folds it to zero height and writes the mark.
 */
final class UploadBlueprint extends LinearLayout {

    private static final String[] NUMS = {"01", "02", "03"};
    private static final String[] NAMES = {"选样片", "读参数", "命名发布"};
    private static final String[] SUBS = {"自动生成前后对比", "读取当前显影配方", "同步至创意工坊"};

    private final Archive A;
    private final LinearLayout[] cells = new LinearLayout[3];
    private final Label[] nums = new Label[3];
    private final Label[] names = new Label[3];
    private final Label[] subs = new Label[3];

    private int step = 0;
    private boolean collapsed;
    private Runnable onCollapse;

    UploadBlueprint(Context c, Archive A) {
        super(c);
        this.A = A;
        setOrientation(VERTICAL);
        setWillNotDraw(false);

        final LinearLayout head = new LinearLayout(c);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(A.dpi(12), A.dpi(8), A.dpi(12), A.dpi(8));

        final View sq = new View(c);
        sq.setBackgroundColor(A.accent);
        head.addView(sq, new LinearLayout.LayoutParams(A.dpi(5), A.dpi(5)));

        final Label title = new Label(c, A);
        title.setText("GUIDE · 三步发布胶片配方");
        title.setSizePx(sp(10.5f));
        title.setFace(A.monoM);
        title.setColor(A.text2);
        title.setTrackingEm(0.04f);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = A.dpi(6);
        head.addView(title, tlp);
        head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

        final Label close = new Label(c, A);
        close.setText("收起 ×");
        close.setSizePx(sp(11f));
        close.setFace(A.han);
        close.setColor(A.text3);
        close.setPadding(A.dpi(4), 0, A.dpi(2), 0);
        close.setOnClickListener(v -> collapse());
        head.addView(close, new LinearLayout.LayoutParams(-2, -2));
        addView(head, new LinearLayout.LayoutParams(-1, -2));

        final View rule = new View(c);
        rule.setBackgroundColor(A.hairline);
        addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));

        final LinearLayout cols = new LinearLayout(c);
        cols.setOrientation(HORIZONTAL);
        for (int i = 0; i < 3; ++i) {
            final LinearLayout cell = new LinearLayout(c);
            cell.setOrientation(VERTICAL);
            cell.setPadding(A.dpi(9), A.dpi(10), A.dpi(9), A.dpi(10));

            nums[i] = new Label(c, A);
            nums[i].setText(NUMS[i]);
            nums[i].setSizePx(sp(10f));
            nums[i].setFace(A.monoM);
            cell.addView(nums[i], new LinearLayout.LayoutParams(-1, -2));

            names[i] = new Label(c, A);
            names[i].setText(NAMES[i]);
            names[i].setSizePx(sp(12f));
            names[i].setFace(A.sansM);
            final LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = A.dpi(3);
            cell.addView(names[i], nlp);

            subs[i] = new Label(c, A);
            subs[i].setText(SUBS[i]);
            subs[i].setSizePx(sp(10f));
            subs[i].setFace(A.han);
            subs[i].setColor(A.text3);
            final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = A.dpi(2);
            cell.addView(subs[i], slp);

            cells[i] = cell;
            cols.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));

            if (i < 2) {
                final View div = new View(c);
                div.setBackgroundColor(A.hairline);
                cols.addView(div, new LinearLayout.LayoutParams(Math.max(1, A.dpi(1)), -1));
            }
        }
        addView(cols, new LinearLayout.LayoutParams(-1, -2));

        setStep(1);
    }

    void setOnCollapse(Runnable r) {
        onCollapse = r;
    }

    int step() {
        return step;
    }

    /** 1..3; the cell that is lit, with its number in the accent. */
    void setStep(int oneBased) {
        final int v = Math.max(1, Math.min(3, oneBased));
        if (v == step) return;
        step = v;
        for (int i = 0; i < 3; ++i) {
            final boolean on = i == step - 1;
            cells[i].setBackgroundColor(on ? A.surface : A.tonal);
            nums[i].setColor(on ? A.accent : A.text3);
            names[i].setColor(on ? A.text : A.text2);
            names[i].setFace(on ? A.sansM : A.sans);
            subs[i].setColor(on ? A.text2 : A.text3);
        }
        invalidate();
    }

    void probeCollapseNow() { collapse(); }

    boolean probeCollapsed() { return collapsed; }

    private void collapse() {
        if (collapsed) return;
        collapsed = true;
        if (onCollapse != null) onCollapse.run();
        final ViewGroup.LayoutParams lp = getLayoutParams();
        final int from = getHeight() > 0 ? getHeight() : getMeasuredHeight();
        if (lp == null || from <= 0) {
            setVisibility(GONE);
            return;
        }
        final ValueAnimator anim = ValueAnimator.ofInt(from, 0);
        anim.setDuration(280L);
        anim.setInterpolator(Archive.EASE);
        anim.addUpdateListener(a -> {
            final int v = (Integer) a.getAnimatedValue();
            lp.height = v;
            if (lp instanceof LinearLayout.LayoutParams) {
                ((LinearLayout.LayoutParams) lp).bottomMargin = 0;
            }
            setLayoutParams(lp);
            setAlpha(Math.max(0f, v / (float) from));
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                setVisibility(GONE);
            }
        });
        anim.start();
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
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }
}
