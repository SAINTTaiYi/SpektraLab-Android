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
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.animation.ValueAnimator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The museum-grade optical light table: a full-bleed luminous glass stage with
 * three borderless modes (片条 / 印样 / 精检), four真实 lamp temperatures, a
 * POS/NEG filter that inherits into the loupe, and the only circle in the
 * product — a 132 dp precision magnifier.
 *
 * <p>Everything on the stage is drawn on one canvas; the chrome above and the
 * console below are ordinary plates. No ruler, no crosshair on the glass, no
 * box around a photograph.
 */
final class LightTableV6 extends FrameLayout {

    interface Load { void done(Bitmap b); }

    interface Loader {
        void load(Library.Item it, int px, Load cb);

        void open(Library.Item it);

        void toast(String message);

        /** Already-decoded thumbnail of this frame, or null. */
        Bitmap quick(Library.Item it);
    }

    private static final int MODE_STRIP = 0, MODE_GRID = 1, MODE_SINGLE = 2;

    private final Archive A;
    private final Loader loader;
    private Stage stage;
    private final Label title, picked;
    private final RelativeLayout topRow;
    private final TabBar tabs;
    private final LampChip lampChip;
    private final Label negBtn, loupeBtn, pickBtn, darkBtn;
    private Loupe loupe;
    private View headerSquare;

    private String rollKey = "";
    private String filmId = "";
    private final List<Library.Item> frames = new ArrayList<>();
    private final List<Bitmap> bitmaps = new ArrayList<>();
    private final Map<String, Set<String>> picksByRoll = new HashMap<>();
    private boolean open;

    LightTableV6(Context c, Archive A, Loader loader) {
        super(c);
        this.A = A;
        this.loader = loader;
        setBackgroundColor(A.bg);
        setVisibility(GONE);
        setTranslationY(0f);

        final LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, new FrameLayout.LayoutParams(-1, -1));

        final LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(A.bg);
        top.setPadding(A.dpi(20), A.dpi(14), A.dpi(20), A.dpi(4));
        column.addView(top, new LinearLayout.LayoutParams(-1, -2));

        topRow = new RelativeLayout(c);
        topRow.setLayoutParams(new LinearLayout.LayoutParams(-1, A.dpi(44)));
        top.addView(topRow);

        final Label back = new Label(c, A);
        back.setText("← 返回");
        back.setSizePx(13f * c.getResources().getDisplayMetrics().scaledDensity);
        back.setFace(A.han);
        back.setColor(A.text);
        back.setPadding(0, 0, A.dpi(12), 0);
        back.setOnClickListener(v -> close(true));
        final RelativeLayout.LayoutParams blp = new RelativeLayout.LayoutParams(-2, -1);
        blp.addRule(RelativeLayout.ALIGN_PARENT_LEFT);
        blp.addRule(RelativeLayout.CENTER_VERTICAL);
        topRow.addView(back, blp);

        final LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        headerSquare = new View(c);
        mid.addView(headerSquare, new LinearLayout.LayoutParams(A.dpi(6), A.dpi(6)));
        title = new Label(c, A);
        title.setSizePx(12f * c.getResources().getDisplayMetrics().scaledDensity);
        title.setFace(A.monoS);
        title.setColor(A.text);
        title.setTrackingEm(0.04f);
        title.setSingleLine(true);
        final LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.leftMargin = A.dpi(8);
        mid.addView(title, mlp);
        final RelativeLayout.LayoutParams mlp2 = new RelativeLayout.LayoutParams(-2, -1);
        mlp2.addRule(RelativeLayout.CENTER_IN_PARENT);
        topRow.addView(mid, mlp2);

        picked = new Label(c, A);
        picked.setSizePx(11f * c.getResources().getDisplayMetrics().scaledDensity);
        picked.setFace(A.mono);
        picked.setColor(A.text2);
        picked.setAlign(2);
        picked.setOnClickListener(v -> announcePicks());
        final RelativeLayout.LayoutParams plp = new RelativeLayout.LayoutParams(-2, -1);
        plp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        plp.addRule(RelativeLayout.CENTER_VERTICAL);
        topRow.addView(picked, plp);

        tabs = new TabBar(c, A, new String[]{"片条", "印样", "精检"});
        tabs.setOnTab(i -> {
            stage.setMode(i == 0 ? MODE_STRIP : i == 1 ? MODE_GRID : MODE_SINGLE, true);
            syncChrome();
        });
        top.addView(tabs, new LinearLayout.LayoutParams(-1, A.dpi(40)));

        stage = new Stage(c);
        column.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));

        final LinearLayout console = new LinearLayout(c);
        console.setOrientation(LinearLayout.VERTICAL);
        console.setBackgroundColor(A.bg);
        console.setPadding(A.dpi(20), A.dpi(14), A.dpi(20), A.dpi(24));
        column.addView(console, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout row1 = new LinearLayout(c);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        lampChip = new LampChip(c);
        lampChip.setOnClickListener(v -> {
            stage.cycleLamp();
            syncChrome();
        });
        row1.addView(lampChip, new LinearLayout.LayoutParams(0, A.dpi(44), 1f));

        negBtn = new Label(c, A);
        negBtn.setSizePx(12f * c.getResources().getDisplayMetrics().scaledDensity);
        negBtn.setFace(A.han);
        negBtn.setAlign(1);
        negBtn.setOnClickListener(v -> {
            stage.neg = !stage.neg;
            if (loupe.getVisibility() == View.VISIBLE) loupe.invalidate();
            syncChrome();
        });
        final LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, A.dpi(44), 1f);
        nlp.leftMargin = A.dpi(10);
        row1.addView(negBtn, nlp);

        loupeBtn = new Label(c, A);
        loupeBtn.setSizePx(12f * c.getResources().getDisplayMetrics().scaledDensity);
        loupeBtn.setFace(A.han);
        loupeBtn.setAlign(1);
        loupeBtn.setOnClickListener(v -> {
            if (loupe.getVisibility() == View.VISIBLE) {
                loupe.setVisibility(View.GONE);
            } else {
                loupe.appear();
            }
            syncChrome();
        });
        final LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, A.dpi(44), 1f);
        llp.leftMargin = A.dpi(10);
        row1.addView(loupeBtn, llp);
        console.addView(row1, new LinearLayout.LayoutParams(-1, A.dpi(44)));

        final LinearLayout row2 = new LinearLayout(c);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(-1, A.dpi(48));
        r2lp.topMargin = A.dpi(12);
        console.addView(row2, r2lp);

        pickBtn = new Label(c, A);
        pickBtn.setSizePx(13f * c.getResources().getDisplayMetrics().scaledDensity);
        pickBtn.setFace(A.han);
        pickBtn.setAlign(1);
        pickBtn.setBorder(A.border, A.dp(1));
        pickBtn.setOnClickListener(v -> {
            stage.togglePick();
            syncChrome();
        });
        row2.addView(pickBtn, new LinearLayout.LayoutParams(0, A.dpi(48), 1f));

        darkBtn = new Label(c, A);
        darkBtn.setText("送入暗房 ↗");
        darkBtn.setSizePx(13f * c.getResources().getDisplayMetrics().scaledDensity);
        darkBtn.setFace(A.han);
        darkBtn.setAlign(1);
        darkBtn.setColor(A.onAccent);
        darkBtn.setBackground(new android.graphics.drawable.ColorDrawable(A.accent));
        darkBtn.setOnClickListener(v -> {
            final Library.Item it = stage.currentItem();
            if (it == null) return;
            loader.open(it);
        });
        final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, A.dpi(48), 1.5f);
        dlp.leftMargin = A.dpi(12);
        row2.addView(darkBtn, dlp);

        loupe = new Loupe(c);
        addView(loupe, new FrameLayout.LayoutParams(A.dpi(132), A.dpi(156)));
        loupe.setVisibility(View.GONE);

    }

    // ── contract ──────────────────────────────────────────────────────────

    void open(String key, String film, List<Library.Item> list, int index) {
        rollKey = key == null ? "" : key;
        filmId = film == null ? "" : film;
        frames.clear();
        frames.addAll(list);
        bitmaps.clear();
        for (int i = 0; i < frames.size(); ++i) bitmaps.add(null);
        stage.index = Math.max(0, Math.min(index, frames.size() - 1));
        stage.mode = MODE_SINGLE;
        stage.stripX = 0;
        stage.gridY = 0;
        stage.lampIdx = 0;
        stage.neg = false;
        stage.slideT = 1f;
        tabs.setSelected(2, false);
        loupe.setVisibility(View.GONE);
        stage.filmTitle = key;
        headerSquare.setBackground(new android.graphics.drawable.ColorDrawable(
                Archive.filmColor(filmId)));
        title.setText(key);
        open = true;
        setVisibility(View.VISIBLE);
        animate().cancel();
        setAlpha(0f);
        setTranslationY(A.dp(14));
        animate().alpha(1f).translationY(0f).setDuration(300)
                .setInterpolator(Archive.EASE).start();
        syncChrome();
        loadAround();
        stage.invalidate();
    }

    boolean isOpen() { return open; }

    int pickedCount(String key) {
        final Set<String> s = picksByRoll.get(key == null ? "" : key);
        return s == null ? 0 : s.size();
    }

    void close(boolean animate) {
        if (!open) return;
        open = false;
        if (!animate) { setVisibility(View.GONE); return; }
        animate().cancel();
        animate().alpha(0f).translationY(A.dp(14)).setDuration(220)
                .setInterpolator(Archive.EASE)
                .withEndAction(() -> setVisibility(View.GONE)).start();
    }

    /** Two passes: a small plate for the strip/grid, a big one for 精检. */
    private void loadAround() {
        for (int i = 0; i < frames.size(); ++i) {
            if (bitmaps.get(i) != null) continue;
            final int idx = i;
            final Bitmap quick = loader.quick(frames.get(i));
            if (quick != null) bitmaps.set(idx, quick);
        }
        stage.invalidate();
        for (int i = 0; i < frames.size(); ++i) {
            final int idx = i;
            final Library.Item it = frames.get(i);
            loader.load(it, 700, b -> {
                if (b == null) return;
                bitmaps.set(idx, b);
                if (idx == stage.index) stage.invalidate();
                stage.invalidate();
            });
        }
        final Library.Item active = frames.get(stage.index);
        loader.load(active, 1200, b -> {
            if (b == null) return;
            bitmaps.set(stage.index, b);
            stage.invalidate();
            if (loupe.getVisibility() == View.VISIBLE) loupe.invalidate();
        });
    }

    private void syncChrome() {
        final Library.Item it = stage.currentItem();
        title.setText(stage.filmTitle);
        picked.setText("已选 " + pickedCount(rollKey) + " 帧");
        final int n = pickedCount(rollKey);
        if (stage.mode == MODE_SINGLE && it != null && isPicked(it)) {
            pickBtn.setText("已选片 ●");
            pickBtn.setColor(A.accent);
            pickBtn.setBorder(A.accent, A.dp(1));
        } else {
            pickBtn.setText(stage.mode == MODE_SINGLE ? "选片" : "已选 " + n + " 帧");
            pickBtn.setColor(A.text);
            pickBtn.setBorder(A.border, A.dp(1));
        }
        negBtn.setText(stage.neg ? "负片 NEG" : "正片 POS");
        negBtn.setBackground(new android.graphics.drawable.ColorDrawable(
                stage.neg ? A.tonalActive : A.tonal));
        negBtn.setColor(stage.neg ? A.tonalActiveInk : A.text);

        if (loupe.getVisibility() == View.VISIBLE) {
            loupeBtn.setText("放大镜 " + (loupe.zoom == 4f ? "4×" : "2.5×"));
            loupeBtn.setBackground(new android.graphics.drawable.ColorDrawable(A.accentSoft));
            loupeBtn.setColor(A.accent);
        } else {
            loupeBtn.setText("放大镜");
            loupeBtn.setBackground(new android.graphics.drawable.ColorDrawable(A.tonal));
            loupeBtn.setColor(A.text);
        }
        lampChip.invalidate();
        stage.invalidate();
        if (loupe.getVisibility() == View.VISIBLE) loupe.invalidate();
    }

    private void announcePicks() {
        final int n = pickedCount(rollKey);
        loader.toast(n == 0 ? "还没有选片" : "已选 " + n + " 帧 · 送入暗房只带走当前帧");
    }

    private boolean isPicked(Library.Item it) {
        final Set<String> s = picksByRoll.get(rollKey);
        return s != null && s.contains(it.uri.toString());
    }

    private void togglePick(Library.Item it) {
        Set<String> s = picksByRoll.get(rollKey);
        if (s == null) { s = new HashSet<>(); picksByRoll.put(rollKey, s); }
        final String k = it.uri.toString();
        if (!s.remove(k)) s.add(k);
    }

    // ── lamp palette ──────────────────────────────────────────────────────

    private int[] palette(int i) {
        if (A.dark) {
            switch (i) {
                case 1: return new int[]{0xFFFFF5E2, 0xFFF2DFC0, 0xFF4D381E, 0xFF8C7352, 0xFFFFD9A0};
                case 2: return new int[]{0xFFF2F8FF, 0xFFDFEAF7, 0xFF25384C, 0xFF677B91, 0xFFCFE6FF};
                case 3: return new int[]{0xFF121214, 0xFF121214, 0xFF8A8A8F, 0xFF525258, 0xFF000000};
                default: return new int[]{0xFFF5F4EE, 0xFFE6E4DC, 0xFF2C2C2A, 0xFF767670, 0xFFFFFFFF};
            }
        }
        switch (i) {
            case 1: return new int[]{0xFFFFF6E6, 0xFFF5E4C8, 0xFF6B5335, 0xFFA38A6A, 0xFFFFD9A0};
            case 2: return new int[]{0xFFF4FAFF, 0xFFE2EEF9, 0xFF475B70, 0xFF8498AD, 0xFFCFE6FF};
            case 3: return new int[]{0xFFE3E3DE, 0xFFE3E3DE, 0xFF6E6E6A, 0xFF989892, 0xFF999999};
            default: return new int[]{0xFFFFFFFF, 0xFFF3F2EC, 0xFF5A5A56, 0xFF989892, 0xFFFFFFFF};
        }
    }

    static final String[] LAMP_LABEL = {"5000K", "3200K", "6500K", "OFF"};

    // ── the glass stage ───────────────────────────────────────────────────

    private final class Stage extends View {

        List<Library.Item> list = frames;
        int index;
        int mode = MODE_SINGLE;
        boolean neg;
        int lampIdx;
        String filmTitle = "";

        float lampT = 1f;
        int lampPrev;
        ValueAnimator lampAnim;

        float stripX, gridY;
        float slideT = 1f, slideDir;
        ValueAnimator slideAnim;
        float pressX, pressY, lastX, lastY;
        long lastT;
        boolean dragging, moved;
        float velocity, velocityY;
        /** Real inertia. Without it every release stopped the strip dead. */
        private final android.widget.OverScroller scroller =
                new android.widget.OverScroller(getContext());


        Stage(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        Library.Item currentItem() {
            return index >= 0 && index < frames.size() ? frames.get(index) : null;
        }

        void setMode(int m, boolean animate) {
            mode = m;
            if (m == MODE_STRIP) {
                stripX = Math.max(0, index * A.dp(210) - A.dp(40));
            }
            if (m == MODE_GRID) {
                gridY = Math.max(0, (index / 2) * A.dp(300) - A.dp(120));
            }
            if (animate) {
                slideT = 0f;
                slideDir = 0;
                if (slideAnim != null) slideAnim.cancel();
                slideAnim = ValueAnimator.ofFloat(0f, 1f);
                slideAnim.setDuration(220);
                slideAnim.setInterpolator(Archive.EASE);
                slideAnim.addUpdateListener(a -> { slideT = (Float) a.getAnimatedValue(); invalidate(); });
                slideAnim.start();
            }
            invalidate();
        }

        void cycleLamp() {
            lampPrev = lampIdx;
            lampIdx = (lampIdx + 1) % 4;
            lampT = 0f;
            if (lampAnim != null) lampAnim.cancel();
            lampAnim = ValueAnimator.ofFloat(0f, 1f);
            lampAnim.setDuration(360);
            lampAnim.setInterpolator(Archive.EASE);
            lampAnim.addUpdateListener(a -> { lampT = (Float) a.getAnimatedValue(); invalidate(); });
            lampAnim.start();
        }

        void togglePick() {
            if (mode != MODE_SINGLE) {
                loader.toast("已选 " + pickedCount(rollKey) + " 帧");
                return;
            }
            final Library.Item it = currentItem();
            if (it == null) return;
            LightTableV6.this.togglePick(it);
            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            LightTableV6.this.syncChrome();
        }

        private int[] colors() {
            final int[] from = palette(lampPrev);
            final int[] to = palette(lampIdx);
            final int[] out = new int[5];
            for (int i = 0; i < 5; ++i) out[i] = Archive.mix(from[i], to[i], lampT);
            return out;
        }

        private int lampColor() { return colors()[1]; }

        // geometry -------------------------------------------------------

        private RectF singleRect(Bitmap b, Library.Item it) {
            final int w = getWidth();
            final float maxW = Math.min(w * 0.84f, A.dp(330));
            float ar = 1.5f;
            if (b != null) ar = b.getWidth() / (float) b.getHeight();
            else if (it != null && it.ratioW > 0 && it.ratioH > 0) ar = it.ratioW / (float) it.ratioH;
            float pw = maxW;
            float ph = pw / ar;
            final float availH = getHeight() - A.dp(112);
            if (ph > availH) { ph = availH; pw = ph * ar; }
            final float left = (w - pw) * 0.5f;
            final float top = Math.max(A.dp(10), (getHeight() - A.dp(96) - ph) * 0.5f);
            return new RectF(left, top, left + pw, top + ph);
        }

        private float stripItemW() { return A.dp(196); }

        private RectF stripFrameRect(int i) {
            final float bandT = (getHeight() - A.dp(226)) * 0.5f;
            final float x = A.dp(14) + i * (stripItemW() + A.dp(14)) - stripX;
            return new RectF(x, bandT, x + stripItemW(), bandT + A.dp(226));
        }

        private float gridCellW() {
            return (getWidth() - A.dp(44) - A.dp(18)) / 2f;
        }

        private RectF gridFrameRect(int i) {
            final float cw = gridCellW();
            final float ch = cw * 0.75f;
            final float x = A.dp(22) + (i % 2) * (cw + A.dp(18));
            final float y = A.dp(24) + (i / 2) * (ch + A.dp(34)) - gridY;
            return new RectF(x, y, x + cw, y + ch);
        }

        // draw -----------------------------------------------------------

        @Override protected void onDraw(Canvas c) {
            final int[] col = colors();
            drawGlass(c, col);
            if (mode == MODE_SINGLE) drawSingle(c);
            else if (mode == MODE_STRIP) drawStrip(c);
            else drawGrid(c);
        }

        private void drawGlass(Canvas c, int[] col) {
            final float w = getWidth(), h = getHeight();
            final Paint p = A.paint;
            if (lampIdx == 3 && lampT >= 1f) {
                A.fill(c, p, 0, 0, w, h, col[1]);
            } else {
                p.setShader(new RadialGradient(w * 0.5f, h * 0.46f,
                        Math.max(w, h) * 0.78f, col[0], col[1], Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                p.setShader(null);
            }
            if (A.dark && lampIdx != 3) {
                // Frosted glass slab: a soft inner shadow from the workbench.
                p.setShader(new RadialGradient(w * 0.5f, h * 0.5f, Math.max(w, h) * 0.62f,
                        0x00000000, 0x38000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                p.setShader(null);
            }
        }

        private void drawSingle(Canvas c) {
            final Library.Item it = currentItem();
            final Bitmap b = bitmaps.get(index);
            final RectF r = singleRect(b, it);
            softShadow(c, r, A.dp(44), 0.16f);
            if (b != null) {
                c.save();
                c.clipRect(r);
                c.drawBitmap(b, null, r, mediaPaint(b));
                c.restore();
            } else {
                A.fill(c, A.paint, r.left, r.top, r.right, r.bottom, 0xFF141416);
                A.drawText(c, "LOADING", r.centerX(), r.centerY(), 10f *
                        getResources().getDisplayMetrics().scaledDensity, A.mono,
                        lampIdx == 3 ? A.text3 : 0x88FFFFFF, Paint.Align.CENTER);
            }
            if (slideT < 1f) {
                final float k = 1f - slideT;
                c.save();
                c.clipRect(r);
                A.fill(c, A.paint, r.left, r.top, r.right, r.bottom, Archive.alpha(0xFFFFFFFF, k * 0.35f));
                c.restore();
            }
            // Caption and index bar live on the glass, not in a box.
            final int[] col = colors();
            final float capY = getHeight() - A.dp(72);
            String cap = "FRAME " + Archive.pad2(index + 1);
            if (it != null) {
                final int[] s = sizeOf(it);
                if (s != null) cap += " · " + s[0] + "×" + s[1];
                else if (it.ratioW > 0) cap += " · " + Archive.ratioText(it.ratioW, it.ratioH);
                cap += " · " + Archive.dayOf(it.added);
            }
            final float base = capY + A.dp(4);
            final float capW = A.measureEm(cap, sp(11f), A.mono, 0.03f);
            final float swW = A.dp(36);
            final float total = capW + A.dp(12) + swW;
            final float left = (getWidth() - total) * 0.5f;
            A.drawEm(c, cap, left, base, sp(11f), A.mono, col[2], 0.03f, 0);
            final int[] sw = Archive.swatchesFor(filmId, Archive.looksMono(filmId, filmId));
            final float swX = left + capW + A.dp(12);
            for (int i = 0; i < 4; ++i) {
                A.fill(c, A.paint, swX + i * swW / 4, base - A.dp(4.5f),
                        swX + (i + 1) * swW / 4, base, sw[i]);
            }
            drawIndexBar(c, col);
        }

        private void drawIndexBar(Canvas c, int[] col) {
            final float y = getHeight() - A.dp(36);
            final int n = frames.size();
            final float step = A.dp(26);
            final float total = n * step;
            float x = (getWidth() - total) * 0.5f;
            for (int i = 0; i < n; ++i) {
                final boolean on = i == index;
                A.drawText(c, Archive.pad2(i + 1), x + step * 0.5f, y + A.dp(4),
                        sp(11f), A.mono, on ? col[2] : col[3], Paint.Align.CENTER);
                if (on) {
                    A.fill(c, A.paint, x + A.dp(3), y + A.dp(9), x + step - A.dp(3), y + A.dp(11), A.accent);
                }
                if (isPicked(frames.get(i))) {
                    A.fill(c, A.paint, x + step - A.dp(7), y - A.dp(6), x + step - A.dp(4), y - A.dp(3), A.accent);
                }
                x += step;
            }
        }

        private void drawStrip(Canvas c) {
            final int[] col = colors();
            final float bandT = (getHeight() - A.dp(226)) * 0.5f;
            final float bandH = A.dp(226);
            final float bandL = A.dp(14) - stripX;
            final float bandW = frames.size() * (stripItemW() + A.dp(14)) + A.dp(14);
            A.fill(c, A.paint, bandL, bandT, bandL + bandW, bandT + bandH, 0xFF111113);
            for (int i = 0; i < frames.size(); ++i) {
                final RectF r = stripFrameRect(i);
                if (r.right < -A.dp(20) || r.left > getWidth() + A.dp(20)) continue;
                final Library.Item it = frames.get(i);
                final Bitmap b = bitmaps.get(i);
                // sprockets: light passes through the perforation
                for (int k = 0; k < 7; ++k) {
                    final float hx = r.left + A.dp(4) + k * (r.width() - A.dp(8)) / 7f;
                    A.fill(c, A.paint, hx, r.top + A.dp(6), hx + A.dp(11), r.top + A.dp(21), col[1]);
                    A.fill(c, A.paint, hx, r.top + A.dp(198), hx + A.dp(11), r.top + A.dp(213), col[1]);
                }
                final String edge = shortFilmName();
                A.drawEm(c, Archive.pad2(i + 1) + "A", r.left + A.dp(2), r.top + A.dp(33),
                        sp(8f), A.mono, Archive.filmColor(filmId), 0.08f, 0);
                A.drawEm(c, edge, r.right - A.dp(2), r.top + A.dp(33),
                        sp(8f), A.mono, Archive.filmColor(filmId), 0.08f, 2);
                final RectF photo = new RectF(r.left, r.top + A.dp(44), r.right, r.top + A.dp(176));
                A.fill(c, A.paint, photo.left, photo.top, photo.right, photo.bottom, 0xFF1A1A1D);
                if (b != null) {
                    c.save();
                    c.clipRect(photo);
                    c.drawBitmap(b, null, cover(photo, b), mediaPaint(b));
                    c.restore();
                }
                if (isPicked(it)) {
                    A.fill(c, A.paint, photo.right - A.dp(8), photo.top + A.dp(6),
                            photo.right - A.dp(2), photo.top + A.dp(12), A.accent);
                }
                A.drawEm(c, it == null ? "" : Archive.dayOf(it.added),
                        r.left + A.dp(2), r.top + A.dp(187), sp(8f), A.mono, col[3], 0.06f, 0);
            }
        }

        private String shortFilmName() {
            final String t = canonical(filmId);
            return t.isEmpty() ? "SPEKTRA" : shortFilm(t).toUpperCase(Locale.US);
        }

        private void drawGrid(Canvas c) {
            for (int i = 0; i < frames.size(); ++i) {
                final RectF r = gridFrameRect(i);
                if (r.bottom < -A.dp(20) || r.top > getHeight() + A.dp(20)) continue;
                final Bitmap b = bitmaps.get(i);
                softShadow(c, r, A.dp(24), 0.10f);
                A.fill(c, A.paint, r.left, r.top, r.right, r.bottom, 0xFF141416);
                if (b != null) {
                    c.save();
                    c.clipRect(r);
                    c.drawBitmap(b, null, cover(r, b), mediaPaint(b));
                    c.restore();
                }
                final Library.Item it = frames.get(i);
                if (isPicked(it)) {
                    A.fill(c, A.paint, r.right - A.dp(14), r.top + A.dp(10),
                            r.right - A.dp(8), r.top + A.dp(16), A.accent);
                }
            }
        }

        /**
         * **One paint per state, not one per drawn photograph per frame.**
         *
         * The old version allocated a Paint, a ColorMatrix and a
         * ColorMatrixColorFilter for every item it drew, sixty times a second --
         * with twenty cells on screen that is most of a millisecond of pure
         * garbage per frame, which is exactly how a drag starts to stutter.
         */
        private Paint mediaPaintCached;
        private int mediaPaintKey = -1;

        private Paint mediaPaint(Bitmap b) {
            final int key = (neg ? 1 : 0) | (lampIdx == 3 ? 2 : 0);
            if (mediaPaintCached != null && mediaPaintKey == key) return mediaPaintCached;
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            final ColorMatrix m = new ColorMatrix();
            boolean any = false;
            if (neg) {
                final boolean mono = Archive.looksMono(filmId, filmId);
                m.postConcat(invert(mono));
                any = true;
            }
            if (lampIdx == 3) {
                final ColorMatrix dim = new ColorMatrix(new float[]{
                        0.72f, 0, 0, 0, 0,
                        0, 0.72f, 0, 0, 0,
                        0, 0, 0.72f, 0, 0,
                        0, 0, 0, 1, 0});
                m.postConcat(dim);
                any = true;
            }
            if (any) p.setColorFilter(new ColorMatrixColorFilter(m));
            mediaPaintCached = p;
            mediaPaintKey = key;
            return p;
        }

        private ColorMatrix invert(boolean mono) {
            final ColorMatrix m = new ColorMatrix(new float[]{
                    -1, 0, 0, 0, 255,
                    0, -1, 0, 0, 255,
                    0, 0, -1, 0, 255,
                    0, 0, 0, 1, 0});
            if (!mono) {
                m.postConcat(new ColorMatrix(new float[]{
                        1.06f, 0.03f, 0.02f, 0, 0,
                        0.02f, 1.02f, 0.01f, 0, 0,
                        0.02f, 0.01f, 0.94f, 0, 0,
                        0, 0, 0, 1, 0}));
            } else {
                final ColorMatrix g = new ColorMatrix();
                g.setSaturation(0f);
                m.postConcat(g);
            }
            return m;
        }

        /** Reused: `drawBitmap` consumes it before the next call. */
        private final RectF coverScratch = new RectF();

        private RectF cover(RectF box, Bitmap b) {
            final float s = Math.max(box.width() / b.getWidth(), box.height() / b.getHeight());
            final float dw = b.getWidth() * s, dh = b.getHeight() * s;
            coverScratch.set(box.centerX() - dw * 0.5f, box.centerY() - dh * 0.5f,
                    box.centerX() + dw * 0.5f, box.centerY() + dh * 0.5f);
            return coverScratch;
        }

        private void softShadow(Canvas c, RectF r, float spread, float alpha) {
            // **A shadow is not what a moving picture is about.** Four filled
            // rects per cell per frame while the finger is down is the other
            // half of the stutter; they come back the moment it is lifted.
            if (dragging) return;
            final Paint p = A.paint;
            for (int i = 4; i >= 1; --i) {
                final float e = spread * i / 4f;
                final float a = alpha * (1f - i / 5f) * 0.22f;
                A.fill(c, p, r.left - e * 0.4f, r.top - e * 0.2f + A.dp(4),
                        r.right + e * 0.4f, r.bottom + e * 0.6f, Archive.alpha(0xFF000000, a));
            }
        }

        // touch ----------------------------------------------------------

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressX = lastX = e.getX();
                    pressY = lastY = e.getY();
                    lastT = e.getEventTime();
                    dragging = false;
                    moved = false;
                    velocity = 0;
                    velocityY = 0;
                    scroller.abortAnimation();
                    if (slideAnim != null) slideAnim.cancel();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final float dx = e.getX() - lastX;
                    final float dy = e.getY() - lastY;
                    if (Math.abs(e.getX() - pressX) > A.dp(8) || Math.abs(e.getY() - pressY) > A.dp(8)) {
                        dragging = true;
                    }
                    if (dragging) {
                        if (mode == MODE_STRIP) {
                            stripX = clamp(stripX - dx, 0, Math.max(0, stripLen() - getWidth() + A.dp(28)));
                        } else if (mode == MODE_GRID) {
                            gridY = clamp(gridY - dy, 0, Math.max(0, gridLen() - getHeight() + A.dp(40)));
                        }
                        invalidate();
                    }
                    final float dt = Math.max(1f, e.getEventTime() - lastT);
                    velocity = dx / dt * 1000f;
                    velocityY = dy / dt * 1000f;
                    lastX = e.getX();
                    lastY = e.getY();
                    lastT = e.getEventTime();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    final float dxTotal = e.getX() - pressX;
                    if (!dragging) {
                        tap(e.getX(), e.getY());
                        return true;
                    }
                    if (mode == MODE_STRIP) {
                        // **`velocity * 0.22` was the whole of the inertia**: one
                        // jump on release, then dead. `fling` decelerates over
                        // the frames the finger's speed earned.
                        final int maxX = (int) Math.max(0, stripLen() - getWidth() + A.dp(28));
                        scroller.fling(Math.round(stripX), 0, Math.round(-velocity), 0,
                                0, maxX, 0, 0);
                        postOnAnimation(this::tick);
                        invalidate();
                    } else if (mode == MODE_GRID) {
                        // **This used to snap the grid to the top on every
                        // release** -- `clamp(gridY - 0, 0, 0)` is zero: the grid
                        // scrolled under the finger and jumped back to row one
                        // the moment it was let go.
                        final int maxY = (int) Math.max(0, gridLen() - getHeight() + A.dp(40));
                        scroller.fling(0, Math.round(gridY), 0, Math.round(-velocityY),
                                0, 0, 0, maxY);
                        postOnAnimation(this::tick);
                        invalidate();
                    } else if (Math.abs(dxTotal) > getWidth() * 0.18f) {
                        step(dxTotal < 0 ? 1 : -1);
                    }
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }

        private float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

        /** One frame of a fling: move, draw, ask for the next. */
        private void tick() {
            if (!scroller.computeScrollOffset()) return;
            if (mode == MODE_STRIP) stripX = scroller.getCurrX();
            else if (mode == MODE_GRID) gridY = scroller.getCurrY();
            invalidate();
            if (!scroller.isFinished()) postOnAnimation(this::tick);
        }

        private float stripLen() {
            return frames.size() * (stripItemW() + A.dp(14)) + A.dp(14);
        }

        private float gridLen() {
            final float cw = gridCellW();
            final int rows = (frames.size() + 1) / 2;
            return A.dp(24) + rows * (cw * 0.75f + A.dp(34));
        }

        private void tap(float x, float y) {
            if (mode == MODE_SINGLE) {
                if (y > getHeight() - A.dp(96)) {
                    final int n = frames.size();
                    final float step = A.dp(26);
                    final float total = n * step;
                    final float x0 = (getWidth() - total) * 0.5f;
                    final int idx = (int) Math.floor((x - x0) / step);
                    if (idx >= 0 && idx < n) {
                        final int dir = idx >= index ? 1 : -1;
                        index = idx;
                        animateSlide(dir);
                        syncChrome();
                        upgradeActive();
                    }
                    return;
                }
                if (x < getWidth() * 0.18f) step(-1);
                else if (x > getWidth() * 0.82f) step(1);
                else togglePick();
                return;
            }
            if (mode == MODE_STRIP) {
                for (int i = 0; i < frames.size(); ++i) {
                    if (stripFrameRect(i).contains(x, y)) {
                        index = i;
                        mode = MODE_SINGLE;
                        tabs.setSelected(2, false);
                        animateSlide(0);
                        syncChrome();
                        upgradeActive();
                        return;
                    }
                }
                return;
            }
            for (int i = 0; i < frames.size(); ++i) {
                if (gridFrameRect(i).contains(x, y)) {
                    index = i;
                    mode = MODE_SINGLE;
                    tabs.setSelected(2, false);
                    animateSlide(1);
                    syncChrome();
                    upgradeActive();
                    return;
                }
            }
        }

        void step(int dir) {
            if (frames.isEmpty()) return;
            index = (index + dir + frames.size()) % frames.size();
            animateSlide(dir);
            syncChrome();
            upgradeActive();
        }

        private void animateSlide(int dir) {
            slideDir = dir;
            slideT = 0f;
            if (slideAnim != null) slideAnim.cancel();
            slideAnim = ValueAnimator.ofFloat(0f, 1f);
            slideAnim.setDuration(220);
            slideAnim.setInterpolator(Archive.EASE);
            slideAnim.addUpdateListener(a -> { slideT = (Float) a.getAnimatedValue(); invalidate(); });
            slideAnim.start();
        }

        private void upgradeActive() {
            if (frames.isEmpty()) return;
            final int idx = index;
            loader.load(frames.get(idx), 1200, b -> {
                if (b == null || idx != index) return;
                bitmaps.set(idx, b);
                invalidate();
            });
        }

        private int[] sizeOf(Library.Item it) {
            if (it.width > 0 && it.height > 0) return new int[]{it.width, it.height};
            return null;
        }
    }

    /** Dev probe only: show the loupe without waiting for a frame. */
    void probeSettle() {
        if (loupe != null && loupe.getVisibility() == View.VISIBLE) {
            loupe.animate().cancel();
            loupe.setScaleX(1f);
            loupe.setScaleY(1f);
        }
    }

    void probeShowLoupe() {
        loupe.appear();
        loupe.animate().cancel();
        loupe.setScaleX(1f);
        loupe.setScaleY(1f);
        syncChrome();
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    private static String canonical(String filmId) {
        if (filmId == null || filmId.isEmpty()) return "";
        return filmId.replace("fotu:", "").replace('_', ' ').replace('-', ' ')
                .trim().toUpperCase(Locale.US);
    }

    private static String shortFilm(String s) {
        final String[] w = s.split("\\s+");
        if (w.length <= 1) return s;
        final StringBuilder b = new StringBuilder();
        for (int i = 1; i < w.length; ++i) {
            if (i > 1) b.append(' ');
            b.append(w[i]);
        }
        return b.toString();
    }

    // ── the loupe ─────────────────────────────────────────────────────────

    private final class Loupe extends View {

        float zoom = 4f;
        float cx, cy;
        boolean dragging;
        float downX, downY, startX, startY;
        final Paint lens = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Path clip = new Path();

        Loupe(Context c) {
            super(c);
            setWillNotDraw(false);
            setClickable(true);
        }

        void appear() {
            setVisibility(View.VISIBLE);
            final RectF r = stage.singleRect(bitmaps.get(stage.index), stage.currentItem());
            cx = r.centerX();
            cy = Math.max(A.dp(70), r.centerY() - A.dp(10));
            // The loupe is a sibling of the stage, not a child of it.
            setX(stage.getX() + cx - A.dp(66));
            setY(stage.getY() + cy - A.dp(66));
            setScaleX(0.85f);
            setScaleY(0.85f);
            animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(Archive.SPRING).start();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            final float d = A.dp(132);
            final float ring = A.dp(2.5f);
            final int[] col = stage.colors();
            // ring: a circle, never a plate behind the lens
            A.paint.setStyle(Paint.Style.FILL);
            A.paint.setColor(0xFF161618);
            c.drawCircle(d * 0.5f, d * 0.5f, d * 0.5f, A.paint);
            c.save();
            clip.reset();
            clip.addCircle(d * 0.5f, d * 0.5f, d * 0.5f - ring, Path.Direction.CW);
            c.clipPath(clip);
            final Bitmap b = bitmaps.get(stage.index);
            A.fill(c, A.paint, 0, 0, d, d, lampColorForLoupe());
            if (b != null) {
                final RectF r = stage.singleRect(b, stage.currentItem());
                final float inside = (cx - r.left) / Math.max(1f, r.width());
                final float insideY = (cy - r.top) / Math.max(1f, r.height());
                if (inside >= 0f && inside <= 1f && insideY >= 0f && insideY <= 1f) {
                    final float s = zoom * (r.width() / b.getWidth());
                    final float srcX = inside * b.getWidth();
                    final float srcY = insideY * b.getHeight();
                    c.save();
                    c.translate(d * 0.5f, d * 0.5f);
                    c.scale(s, s);
                    c.translate(-srcX, -srcY);
                    c.drawBitmap(b, 0, 0, stage.mediaPaint(b));
                    c.restore();
                }
            }
            // glint
            final Paint p = A.paint;
            p.setShader(new LinearGradient(0, 0, d * 0.9f, d * 0.9f,
                    0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(d * 0.5f, d * 0.5f, d * 0.5f, p);
            p.setShader(null);
            // centre dot
            A.fill(c, p, d * 0.5f - A.dp(2.5f), d * 0.5f - A.dp(2.5f),
                    d * 0.5f + A.dp(2.5f), d * 0.5f + A.dp(2.5f), 0xE6FFFFFF);
            c.restore();
            // chip
            final String label = zoom == 4f ? "4×" : "2.5×";
            final float tw = A.measureEm(label, sp(9.5f), A.monoM, 0.04f) + A.dpi(12);
            final float tl = d * 0.5f - tw * 0.5f;
            A.fill(c, p, tl, d - A.dp(8), tl + tw, d + A.dp(10), 0xFF111111);
            A.drawEm(c, label, d * 0.5f, d + A.dp(5), sp(9.5f), A.monoM, 0xFFFFFFFF, 0.04f, 1);
        }

        private int lampColorForLoupe() {
            final int[] col = stage.colors();
            return col[1];
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = getX();
                    startY = getY();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final float dx = e.getRawX() - downX;
                    final float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > A.dp(4) || Math.abs(dy) > A.dp(4)) dragging = true;
                    if (dragging) {
                        setX(clamp(startX + dx, stage.getX(), stage.getX() + stage.getWidth() - A.dp(132)));
                        setY(clamp(startY + dy, stage.getY(), stage.getY() + stage.getHeight() - A.dp(132)));
                        cx = getX() - stage.getX() + A.dp(66);
                        cy = getY() - stage.getY() + A.dp(66);
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (!dragging) {
                        final float localY = e.getY();
                        if (localY > A.dp(124)) {
                            zoom = zoom == 4f ? 2.5f : 4f;
                            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                            invalidate();
                            syncChrome();
                        }
                    }
                    return true;
            }
            return true;
        }

        private float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
    }

    // ── the lamp chip (dot + label + four step dots) ──────────────────────

    private final class LampChip extends View {

        LampChip(Context c) {
            super(c);
            setWillNotDraw(false);
            setClickable(true);
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            A.fill(c, A.paint, 0, 0, w, h, A.tonal);
            final int[] col = palette(stage.lampIdx);
            final String label = LAMP_LABEL[stage.lampIdx];
            final float cx = w * 0.5f;
            final float size = sp(12f);
            final float tw = A.measureEm(label, size, A.monoM, 0);
            final float groupW = A.dp(7) + A.dp(5) + tw;
            final float gx = cx - groupW * 0.5f;
            final float textX = gx + A.dp(7) + A.dp(5);
            A.fill(c, A.paint, gx, h * 0.5f - A.dp(3.5f),
                    gx + A.dp(7), h * 0.5f + A.dp(3.5f), col[4]);
            A.drawEm(c, label, textX, h * 0.5f + size * 0.36f, size, A.monoM,
                    A.text, 0, 0);
            for (int i = 0; i < 4; ++i) {
                final float dx = cx - A.dp(12) + i * A.dp(8);
                A.fill(c, A.paint, dx, h - A.dp(12), dx + A.dp(3), h - A.dp(9),
                        i == stage.lampIdx ? A.accent : A.border);
            }
        }
    }
}
