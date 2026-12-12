/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.RelativeLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The optical light table, re-cut against the v7 prototype.
 *
 * <p>This is one continuous optical engine, not a themed list. A recessed
 * housing holds a live opal-acrylic diffuser; the film lies on that glass and
 * every visible frame — 精检, 片条, 印样, and the oversized loupe — is developed
 * by the same three state variables:
 *
 * <pre>
 *   powerOn        the physical toggle (220 ms ignition / afterglow ramp)
 *   kelvin         2800…7500 K, continuous, 5000 K neutral with a magnetic notch
 *   brightness     0…100 %, the Braun/Leica rotary knob
 * </pre>
 *
 * <p>The emulsion layer is a {@link ColorMatrix} built from the same physics
 * the prototype uses: {@code brightness = 0.21 + level*0.95},
 * {@code contrast = 0.85 + level*0.26}, {@code saturation = 0.52 + level*0.62},
 * plus the blackbody transmission cast folded in as a per-channel multiply.
 * Kelvin overlays are folded into the same matrix, so the strip and the contact
 * sheet cannot drift from the single frame. Highlight bloom uses SCREEN, the
 * unlit acetate sheen is a plain 126° gradient that fades as the lamp comes up,
 * and the sprocket holes are a real {@link Path.FillType#EVEN_ODD} cut-out —
 * the opal glass and its live colour shine through each perforation.
 *
 * <p>Everything is native Views and one Canvas. No Compose, no WebView, no
 * image filters that allocate per frame.
 */
final class LightTableV7 extends FrameLayout {

    interface Load { void done(Bitmap b); }

    interface Loader {
        void load(Library.Item it, int px, Load cb);

        void open(Library.Item it);

        void toast(String message);

        /** Already-decoded thumbnail of this frame, or null. */
        Bitmap quick(Library.Item it);
    }

    private static final int MODE_STRIP = 0, MODE_GRID = 1, MODE_SINGLE = 2;

    /** 3× / 5× / 8×, as the optical dock prints them. */
    private static final int[] ZOOMS = {3, 5, 8};

    private static final PorterDuffXfermode SCREEN =
            new PorterDuffXfermode(PorterDuff.Mode.SCREEN);

    private final Archive A;
    private final Loader loader;
    private final float density;
    private final float scaled;
    private final int lensDp;

    // ── chrome ────────────────────────────────────────────────────────────
    private final Label title;
    private final Label picked;
    private final View headerSquare;
    private final TabBar tabs;
    private final Stage stage;
    private final Label metaLine;
    private final SwatchBar metaSwatches;
    private final Scrubber scrubber;

    private final Label powerStatus;
    private final PowerSwitchView powerSwitch;
    private final Label kelvinTag;
    private final Label kelvinValue;
    private final KelvinSliderView kelvinSlider;
    private final KnobView knob;
    private final Label brightnessValue;
    private final Label negBtn;
    private final Label loupeBtn;
    private final Label pickBtn;
    private final Label darkBtn;
    private final Loupe loupe;
    private final Label toastView;

    // ── data ──────────────────────────────────────────────────────────────
    private final List<Library.Item> frames = new ArrayList<>();
    private final List<Bitmap> bitmaps = new ArrayList<>();
    private final List<String> frameDay = new ArrayList<>();
    private final List<String> frameCode = new ArrayList<>();
    private final List<String> frameDim = new ArrayList<>();
    private final Map<String, Set<String>> picksByRoll = new HashMap<>();

    private Bitmap activeBig;
    private int activeBigIndex = -1;
    private String rollKey = "";
    private String filmId = "";
    private String filmName = "SPEKTRA";
    private String isoText = "DX";
    private boolean open;
    /** Bumped by every open(); late decodes from the previous roll are dropped. */
    private int openGen;

    // ── optics ────────────────────────────────────────────────────────────
    private boolean powerOn = true;
    private int kelvin = 5000;
    private int brightness = 82;
    private float opticalLevel = 0.82f;
    private boolean neg;
    private ValueAnimator ramp;
    private int zoomIdx = 1;
    private boolean loupeOn;

    // ── the one filter every photograph goes through ──────────────────────
    private final Paint mediaPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ColorMatrix mediaMatrix = new ColorMatrix();
    private final ColorMatrix scratchMatrix = new ColorMatrix();
    private int mediaVersion;
    private int mediaBuilt = -1;

    private final int[] krgb = new int[3];

    LightTableV7(Context c, Archive A, Loader loader) {
        super(c);
        this.A = A;
        this.loader = loader;
        this.density = c.getResources().getDisplayMetrics().density;
        this.scaled = c.getResources().getDisplayMetrics().scaledDensity;

        setBackgroundColor(A.bg);
        setVisibility(GONE);

        final LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, new FrameLayout.LayoutParams(-1, -1));

        // ── header ────────────────────────────────────────────────────────
        final LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(A.bg);
        top.setPadding(A.dpi(20), A.dpi(6), A.dpi(20), A.dpi(2));
        column.addView(top, new LinearLayout.LayoutParams(-1, -2));

        final RelativeLayout topRow = new RelativeLayout(c);
        top.addView(topRow, new LinearLayout.LayoutParams(-1, A.dpi(42)));

        final Label back = label("← 返回", 13f, A.han, A.text);
        back.setPadding(0, 0, A.dpi(12), 0);
        back.setOnClickListener(v -> close(true));
        final RelativeLayout.LayoutParams blp = new RelativeLayout.LayoutParams(-2, -1);
        blp.addRule(RelativeLayout.ALIGN_PARENT_LEFT);
        blp.addRule(RelativeLayout.CENTER_VERTICAL);
        topRow.addView(back, blp);

        final LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER);
        headerSquare = new View(c);
        mid.addView(headerSquare, new LinearLayout.LayoutParams(A.dpi(6), A.dpi(6)));
        title = label("", 12f, A.monoS, A.text);
        title.setTrackingEm(0.04f);
        title.setSingleLine(true);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = A.dpi(8);
        mid.addView(title, tlp);
        final RelativeLayout.LayoutParams mlp = new RelativeLayout.LayoutParams(-1, -1);
        mlp.addRule(RelativeLayout.CENTER_IN_PARENT);
        mlp.leftMargin = A.dpi(62);
        mlp.rightMargin = A.dpi(62);
        topRow.addView(mid, mlp);

        picked = label("已选 0 帧", 11f, A.mono, A.text2);
        picked.setAlign(2);
        picked.setOnClickListener(v -> announcePicks());
        final RelativeLayout.LayoutParams plp = new RelativeLayout.LayoutParams(-2, -1);
        plp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        plp.addRule(RelativeLayout.CENTER_VERTICAL);
        topRow.addView(picked, plp);

        tabs = new TabBar(c, A, new String[]{"片条", "印样", "精检"});
        top.addView(tabs, new LinearLayout.LayoutParams(-1, A.dpi(36)));

        // ── the glass stage ───────────────────────────────────────────────
        stage = new Stage(c);
        column.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));
        tabs.setOnTab(i -> {
            stage.setMode(i == 0 ? MODE_STRIP : i == 1 ? MODE_GRID : MODE_SINGLE, true);
            syncChrome();
        });

        // ── metadata strip ────────────────────────────────────────────────
        final LinearLayout meta = new LinearLayout(c);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setBackgroundColor(A.bg);
        meta.setPadding(A.dpi(20), A.dpi(8), A.dpi(20), A.dpi(4));
        column.addView(meta, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout metaRow = new LinearLayout(c);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER);
        metaLine = label("FRAME --", 11f, A.mono, A.text2);
        metaLine.setTrackingEm(0.03f);
        metaRow.addView(metaLine, new LinearLayout.LayoutParams(-2, -2));
        metaSwatches = new SwatchBar(c);
        final LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(A.dpi(40), A.dpi(5));
        swlp.leftMargin = A.dpi(12);
        metaRow.addView(metaSwatches, swlp);
        meta.addView(metaRow, new LinearLayout.LayoutParams(-1, A.dpi(16)));

        scrubber = new Scrubber(c);
        final LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, A.dpi(26));
        sclp.topMargin = A.dpi(6);
        meta.addView(scrubber, sclp);

        // ── the control deck ──────────────────────────────────────────────
        final LinearLayout console = new LinearLayout(c);
        console.setOrientation(LinearLayout.VERTICAL);
        console.setBackgroundColor(A.bg);
        console.setPadding(A.dpi(20), A.dpi(8), A.dpi(20), A.dpi(16));
        column.addView(console, new LinearLayout.LayoutParams(-1, -2));

        // Tier 1 — power switch | kelvin slider | brightness knob.
        final LinearLayout tier1 = new LinearLayout(c);
        tier1.setOrientation(LinearLayout.HORIZONTAL);
        tier1.setGravity(Gravity.CENTER_VERTICAL);
        console.addView(tier1, new LinearLayout.LayoutParams(-1, A.dpi(80)));

        final LinearLayout powerCol = new LinearLayout(c);
        powerCol.setOrientation(LinearLayout.VERTICAL);
        powerCol.setGravity(Gravity.CENTER_HORIZONTAL);
        powerStatus = label("ON", 10f, A.monoM, A.text);
        powerCol.addView(powerStatus, new LinearLayout.LayoutParams(-2, -2));
        powerSwitch = new PowerSwitchView(c);
        final LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(A.dpi(56), A.dpi(30));
        pslp.topMargin = A.dpi(5);
        powerCol.addView(powerSwitch, pslp);
        final Label powerCaption = label("开关", 10.5f, A.han, A.text2);
        final LinearLayout.LayoutParams pclp = new LinearLayout.LayoutParams(-2, -2);
        pclp.topMargin = A.dpi(5);
        powerCol.addView(powerCaption, pclp);
        tier1.addView(powerCol, new LinearLayout.LayoutParams(A.dpi(56), -1));

        final LinearLayout kelCol = new LinearLayout(c);
        kelCol.setOrientation(LinearLayout.VERTICAL);
        kelCol.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout.LayoutParams kelp = new LinearLayout.LayoutParams(0, -1, 1f);
        kelp.leftMargin = A.dpi(14);
        tier1.addView(kelCol, kelp);

        final LinearLayout krow = new LinearLayout(c);
        krow.setOrientation(LinearLayout.HORIZONTAL);
        krow.setGravity(Gravity.CENTER_VERTICAL);
        final Label kcap = label("色温", 10.5f, A.han, A.text2);
        krow.addView(kcap, new LinearLayout.LayoutParams(0, -2, 1f));
        kelvinTag = label("日光", 9.5f, A.mono, A.text3);
        krow.addView(kelvinTag, new LinearLayout.LayoutParams(-2, -2));
        kelvinValue = label("5000K", 12f, A.monoM, A.text);
        final LinearLayout.LayoutParams kvlp = new LinearLayout.LayoutParams(-2, -2);
        kvlp.leftMargin = A.dpi(6);
        krow.addView(kelvinValue, kvlp);
        kelCol.addView(krow, new LinearLayout.LayoutParams(-1, -2));

        kelvinSlider = new KelvinSliderView(c);
        final LinearLayout.LayoutParams kslp = new LinearLayout.LayoutParams(-1, A.dpi(36));
        kslp.topMargin = A.dpi(2);
        kelCol.addView(kelvinSlider, kslp);

        final LinearLayout ktick = new LinearLayout(c);
        ktick.setOrientation(LinearLayout.HORIZONTAL);
        final Label kmin = label("2800K", 8.5f, A.mono, A.text3);
        final Label kmid = label("5000K", 8.5f, A.mono, A.text3);
        final Label kmax = label("7500K", 8.5f, A.mono, A.text3);
        kmid.setAlign(1);
        kmax.setAlign(2);
        ktick.addView(kmin, new LinearLayout.LayoutParams(0, -2, 1f));
        ktick.addView(kmid, new LinearLayout.LayoutParams(0, -2, 1f));
        ktick.addView(kmax, new LinearLayout.LayoutParams(0, -2, 1f));
        kelCol.addView(ktick, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout knobCol = new LinearLayout(c);
        knobCol.setOrientation(LinearLayout.VERTICAL);
        knobCol.setGravity(Gravity.CENTER_HORIZONTAL);
        knob = new KnobView(c);
        knobCol.addView(knob, new LinearLayout.LayoutParams(A.dpi(66), A.dpi(66)));
        final LinearLayout brow = new LinearLayout(c);
        brow.setOrientation(LinearLayout.HORIZONTAL);
        brow.setGravity(Gravity.CENTER);
        final Label bcap = label("亮度", 10.5f, A.han, A.text2);
        brow.addView(bcap, new LinearLayout.LayoutParams(-2, -2));
        brightnessValue = label("82%", 11f, A.monoM, A.text);
        final LinearLayout.LayoutParams bvlp = new LinearLayout.LayoutParams(-2, -2);
        bvlp.leftMargin = A.dpi(4);
        brow.addView(brightnessValue, bvlp);
        knobCol.addView(brow, new LinearLayout.LayoutParams(-2, -2));
        tier1.addView(knobCol, new LinearLayout.LayoutParams(-2, -1));

        // Tier 2 — polarity and the loupe.
        final LinearLayout tier2 = new LinearLayout(c);
        tier2.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(-1, A.dpi(42));
        t2lp.topMargin = A.dpi(10);
        console.addView(tier2, t2lp);

        negBtn = label("正片 POS", 12f, A.monoM, A.text);
        negBtn.setAlign(1);
        negBtn.setOnClickListener(v -> {
            neg = !neg;
            syncChrome();
            applyOptical();
        });
        tier2.addView(negBtn, new LinearLayout.LayoutParams(0, A.dpi(42), 1f));

        loupeBtn = label("放大镜", 12f, A.han, A.text);
        loupeBtn.setAlign(1);
        loupeBtn.setOnClickListener(v -> {
            if (loupeOn) hideLoupe();
            else showLoupe();
        });
        final LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, A.dpi(42), 1f);
        llp.leftMargin = A.dpi(10);
        tier2.addView(loupeBtn, llp);

        // Tier 3 — pick / send to the darkroom.
        final LinearLayout tier3 = new LinearLayout(c);
        tier3.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams t3lp = new LinearLayout.LayoutParams(-1, A.dpi(46));
        t3lp.topMargin = A.dpi(10);
        console.addView(tier3, t3lp);

        pickBtn = label("选片", 13f, A.han, A.text);
        pickBtn.setAlign(1);
        pickBtn.setBorder(A.border, A.dp(1));
        pickBtn.setOnClickListener(v -> {
            final Library.Item it = stage.currentItem();
            if (it == null) return;
            togglePick(it);
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            syncChrome();
        });
        tier3.addView(pickBtn, new LinearLayout.LayoutParams(0, A.dpi(46), 34f));

        darkBtn = label("送入暗房 ↗", 13f, A.han, A.onAccent);
        darkBtn.setAlign(1);
        darkBtn.setBackground(new ColorDrawable(A.accent));
        darkBtn.setOnClickListener(v -> {
            final Library.Item it = stage.currentItem();
            if (it != null) loader.open(it);
        });
        final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, A.dpi(46), 66f);
        dlp.leftMargin = A.dpi(10);
        tier3.addView(darkBtn, dlp);

        // ── optical loupe (a sibling above the stage) ─────────────────────
        lensDp = c.getResources().getConfiguration().screenWidthDp <= 380 ? 184 : 192;
        loupe = new Loupe(c);
        addView(loupe, new FrameLayout.LayoutParams(loupe.viewWidth(), loupe.viewHeight()));

        // ── the house toast (never the Library's, which sits below us) ────
        toastView = label("", 11f, A.mono, A.toastInk);
        toastView.setBackground(new ColorDrawable(A.toastBg));
        toastView.setPadding(A.dpi(14), A.dpi(8), A.dpi(14), A.dpi(9));
        final FrameLayout.LayoutParams tvlp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tvlp.bottomMargin = A.dpi(18);
        addView(toastView, tvlp);
        toastView.setVisibility(GONE);
    }

    // ── contract ──────────────────────────────────────────────────────────

    void open(String key, String film, List<Library.Item> list, int index) {
        openGen++;
        rollKey = key == null ? "" : key;
        filmId = film == null ? "" : film;
        filmName = canonical(filmId);
        final String brand = Archive.brandOf(filmId);
        if (!filmName.isEmpty() && !brand.isEmpty() && !filmName.startsWith(brand)) {
            filmName = brand + " " + filmName;
        }
        if (filmName.isEmpty()) filmName = "SPEKTRA";
        isoText = isoOf(filmId);

        frames.clear();
        if (list != null) frames.addAll(list);
        bitmaps.clear();
        frameDay.clear();
        frameCode.clear();
        frameDim.clear();
        for (int i = 0; i < frames.size(); ++i) {
            bitmaps.add(null);
            final Library.Item it = frames.get(i);
            frameDay.add(Archive.dayOf(it.added));
            frameCode.add(Archive.pad2(i + 1) + "A");
            if (it.width > 0 && it.height > 0) frameDim.add(it.width + "×" + it.height);
            else if (it.ratioW > 0 && it.ratioH > 0) frameDim.add(Archive.ratioText(it.ratioW, it.ratioH));
            else frameDim.add("--");
        }
        activeBig = null;
        activeBigIndex = -1;

        stage.index = frames.isEmpty() ? 0 : Math.max(0, Math.min(index, frames.size() - 1));
        stage.mode = MODE_SINGLE;
        stage.slideT = 1f;
        stage.stripX = 0f;
        stage.gridY = 0f;

        powerOn = true;
        kelvin = 5000;
        brightness = 82;
        opticalLevel = 0.82f;
        neg = false;
        if (ramp != null) { ramp.cancel(); ramp = null; }

        tabs.setSelected(2, false);
        hideLoupe();
        hideToast();

        headerSquare.setBackground(new ColorDrawable(Archive.filmColor(filmId)));
        title.setText(rollKey.isEmpty() ? filmName : rollKey);

        open = true;
        setVisibility(View.VISIBLE);
        animate().cancel();
        setAlpha(0f);
        setTranslationY(A.dp(14));
        animate().alpha(1f).translationY(0f).setDuration(300)
                .setInterpolator(Archive.EASE).start();

        syncChrome();
        applyOptical();
        loadAround();
        stage.post(() -> {
            stage.centerOnActive();
            // The scrubber's width is 0 while `open` runs; scroll it to the
            // active frame once the table has been laid out.
            syncChrome();
        });
    }

    boolean isOpen() { return open; }

    int pickedCount(String key) {
        final Set<String> s = picksByRoll.get(key == null ? "" : key);
        return s == null ? 0 : s.size();
    }

    void close(boolean animate) {
        if (!open) return;
        open = false;
        loupeOn = false;
        if (ramp != null) { ramp.cancel(); ramp = null; }
        hideToast();
        if (!animate) {
            loupe.setVisibility(View.GONE);
            setVisibility(View.GONE);
            return;
        }
        animate().cancel();
        animate().alpha(0f).translationY(A.dp(14)).setDuration(220)
                .setInterpolator(Archive.EASE)
                .withEndAction(() -> {
                    setVisibility(View.GONE);
                    loupe.setVisibility(View.GONE);
                }).start();
    }

    // ── loading ───────────────────────────────────────────────────────────

    private void loadAround() {
        final int gen = openGen;
        for (int i = 0; i < frames.size(); ++i) {
            if (bitmaps.get(i) != null) continue;
            final Bitmap quick = loader.quick(frames.get(i));
            if (quick != null) bitmaps.set(i, quick);
        }
        stage.invalidate();

        for (int i = 0; i < frames.size(); ++i) {
            final int idx = i;
            final Library.Item it = frames.get(i);
            loader.load(it, 700, b -> {
                if (b == null || gen != openGen || idx >= bitmaps.size()) return;
                bitmaps.set(idx, b);
                stage.invalidate();
                if (loupeOn) loupe.invalidate();
            });
        }
        upgradeActive();
    }

    private void upgradeActive() {
        if (frames.isEmpty()) return;
        final int gen = openGen;
        final int idx = stage.index;
        activeBig = null;
        activeBigIndex = -1;
        stage.invalidate();
        loader.load(frames.get(idx), 1800, b -> {
            if (b == null || gen != openGen || idx != stage.index) return;
            activeBig = b;
            activeBigIndex = idx;
            stage.invalidate();
            if (loupeOn) loupe.invalidate();
        });
    }

    private Bitmap bitmapFor(int i) {
        if (i == activeBigIndex && activeBig != null) return activeBig;
        return i >= 0 && i < bitmaps.size() ? bitmaps.get(i) : null;
    }

    private Library.Item itemAt(int i) {
        return i >= 0 && i < frames.size() ? frames.get(i) : null;
    }

    // ── state → chrome ────────────────────────────────────────────────────

    private void syncChrome() {
        final Library.Item it = stage.currentItem();
        picked.setText("已选 " + pickedCount(rollKey) + " 帧");

        if (it != null && isPicked(it)) {
            pickBtn.setText("已选片 ●");
            pickBtn.setColor(A.accent);
            pickBtn.setBorder(A.accent, A.dp(1));
        } else {
            pickBtn.setText("选片");
            pickBtn.setColor(A.text);
            pickBtn.setBorder(A.border, A.dp(1));
        }

        negBtn.setText(neg ? "负片 NEG" : "正片 POS");
        negBtn.setBackground(new ColorDrawable(neg ? A.tonalActive : A.tonal));
        negBtn.setColor(neg ? A.tonalActiveInk : A.text);

        loupeBtn.setText(loupeOn ? "放大镜 " + ZOOMS[zoomIdx] + "×" : "放大镜");
        loupeBtn.setBackground(new ColorDrawable(loupeOn ? A.accentSoft : A.tonal));
        loupeBtn.setColor(loupeOn ? A.accent : A.text);

        if (it != null) {
            metaLine.setText("FRAME " + Archive.pad2(stage.index + 1) + " · " + Archive.dayOf(it.added));
            metaSwatches.setColors(Archive.swatchesFor(
                    !it.filmId.isEmpty() ? it.filmId : filmId,
                    Archive.looksMono(it.filmId, it.film)));
        } else {
            metaLine.setText("FRAME --");
            metaSwatches.setColors(Archive.swatchesFor(filmId, Archive.looksMono(filmId, filmId)));
        }

        scrubber.invalidate();
        scrubber.ensure(stage.index);
        stage.invalidate();
        if (loupeOn) loupe.invalidate();
    }

    private void announcePicks() {
        final int n = pickedCount(rollKey);
        say(n == 0 ? "还没有选片" : "已选 " + n + " 帧 · 送入暗房只带走当前帧");
    }

    private boolean isPicked(Library.Item it) {
        if (it == null) return false;
        final Set<String> s = picksByRoll.get(rollKey);
        return s != null && s.contains(it.uri.toString());
    }

    private void togglePick(Library.Item it) {
        Set<String> s = picksByRoll.get(rollKey);
        if (s == null) {
            s = new HashSet<>();
            picksByRoll.put(rollKey, s);
        }
        final String k = it.uri.toString();
        if (!s.remove(k)) s.add(k);
    }

    // ── optics ────────────────────────────────────────────────────────────

    private void togglePower() {
        powerOn = !powerOn;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (powerOn) {
            if (brightness == 0) brightness = 80;
            rampTo(brightness / 100f, 220);
        } else {
            rampTo(0f, 200);
        }
        powerSwitch.invalidate();
        applyOptical();
    }

    private void setKelvin(int k) {
        final int v = Math.max(2800, Math.min(7500, k));
        if (v == kelvin) return;
        kelvin = v;
        applyOptical();
    }

    private void setBrightness(int v, boolean haptic) {
        final int nv = Math.max(0, Math.min(100, v));
        if (nv == brightness) return;
        final int delta = nv - brightness;
        if (!powerOn && delta > 0) {
            powerOn = true;
            powerSwitch.invalidate();
        }
        brightness = nv;
        if (powerOn) {
            if (ramp != null) { ramp.cancel(); ramp = null; }
            opticalLevel = brightness / 100f;
        }
        if (haptic && Math.abs(delta) >= 5) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        applyOptical();
    }

    /** 220 ms cubic ease-out: a real LED driver, not a color swap. */
    private void rampTo(float target, int ms) {
        if (ramp != null) ramp.cancel();
        final float from = opticalLevel;
        ramp = ValueAnimator.ofFloat(0f, 1f);
        ramp.setDuration(ms);
        ramp.setInterpolator(new DecelerateInterpolator(2.2f));
        ramp.addUpdateListener(a -> {
            opticalLevel = from + (target - from) * (Float) a.getAnimatedValue();
            applyOptical();
        });
        ramp.start();
    }

    private void applyOptical() {
        mediaVersion++;
        if (powerStatus != null) {
            powerStatus.setText(powerOn ? "ON" : "OFF");
            powerStatus.setColor(powerOn ? A.text : A.text3);
        }
        if (kelvinValue != null) {
            kelvinValue.setText(kelvin + "K");
            kelvinTag.setText(kelvinTagOf(kelvin));
        }
        if (brightnessValue != null) brightnessValue.setText(brightness + "%");
        if (stage != null) stage.invalidate();
        if (powerSwitch != null) powerSwitch.invalidate();
        if (kelvinSlider != null) kelvinSlider.invalidate();
        if (knob != null) knob.invalidate();
        if (loupe != null && loupeOn) loupe.invalidate();
    }

    private int[] kelvinRGB() {
        final float t = (kelvin - 5000f) / 2500f;
        if (t < 0f) {
            final float w = -t;
            krgb[0] = 255;
            krgb[1] = Math.round(254f - w * 54f);
            krgb[2] = Math.round(250f - w * 136f);
        } else {
            krgb[0] = Math.round(255f - t * 44f);
            krgb[1] = Math.round(254f - t * 18f);
            krgb[2] = 255;
        }
        return krgb;
    }

    private static String kelvinTagOf(int k) {
        if (k <= 3400) return "钨丝";
        if (k <= 4400) return "暖白";
        if (k <= 5600) return "日光";
        if (k <= 6500) return "晴空";
        return "冷光";
    }

    // ── the single filter every visible copy of a frame goes through ──────

    private Paint filteredPaint() {
        if (mediaBuilt != mediaVersion) {
            buildMedia();
            mediaBuilt = mediaVersion;
        }
        return mediaPaint;
    }

    private void buildMedia() {
        final float lvl = Math.max(0f, Math.min(1f, opticalLevel));
        final float b = 0.21f + lvl * 0.95f;
        final float c = 0.85f + lvl * 0.26f;
        final float s = 0.52f + lvl * 0.62f;

        mediaMatrix.reset();
        if (neg) {
            final boolean mono = Archive.looksMono(filmId, filmId);
            concat(mediaMatrix, invertMatrix());
            if (!mono) {
                concat(mediaMatrix, sepiaMatrix(0.32f));
                concat(mediaMatrix, hueMatrix(-14f));
            } else {
                concat(mediaMatrix, saturationMatrix(0f));
            }
            concat(mediaMatrix, saturationMatrix(s * 1.32f));
            concat(mediaMatrix, brightnessMatrix(b));
            concat(mediaMatrix, contrastMatrix(c * 0.96f));
        } else {
            concat(mediaMatrix, saturationMatrix(s));
            concat(mediaMatrix, brightnessMatrix(b));
            concat(mediaMatrix, contrastMatrix(c));
        }

        // The blackbody cast was a MULTIPLY layer in the prototype; folding it
        // into the matrix keeps one canvas draw per photograph and cannot drift.
        final float dist = Math.abs(kelvin - 5000f) / 2500f;
        final float ka = dist * 0.42f * (float) Math.pow(lvl, 0.7);
        if (ka > 0.0005f) {
            final int[] rgb = kelvinRGB();
            final float kr = 1f - ka * (1f - rgb[0] / 255f);
            final float kg = 1f - ka * (1f - rgb[1] / 255f);
            final float kb = 1f - ka * (1f - rgb[2] / 255f);
            scratchMatrix.set(new float[]{
                    kr, 0, 0, 0, 0,
                    0, kg, 0, 0, 0,
                    0, 0, kb, 0, 0,
                    0, 0, 0, 1, 0});
            mediaMatrix.postConcat(scratchMatrix);
        }

        mediaPaint.setColorFilter(new ColorMatrixColorFilter(mediaMatrix));
    }

    private void concat(ColorMatrix m, ColorMatrix step) {
        m.postConcat(step);
    }

    private ColorMatrix invertMatrix() {
        return new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix saturationMatrix(float s) {
        scratchMatrix.reset();
        scratchMatrix.setSaturation(s);
        return new ColorMatrix(scratchMatrix.getArray());
    }

    private ColorMatrix brightnessMatrix(float b) {
        return new ColorMatrix(new float[]{
                b, 0, 0, 0, 0,
                0, b, 0, 0, 0,
                0, 0, b, 0, 0,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix contrastMatrix(float c) {
        final float o = 255f * (0.5f - c * 0.5f);
        return new ColorMatrix(new float[]{
                c, 0, 0, 0, o,
                0, c, 0, 0, o,
                0, 0, c, 0, o,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix sepiaMatrix(float amount) {
        final float a = Math.max(0f, Math.min(1f, amount));
        final float r = 0.393f, g = 0.769f, bl = 0.189f;
        final float r2 = 0.349f, g2 = 0.686f, b2 = 0.168f;
        final float r3 = 0.272f, g3 = 0.534f, b3 = 0.131f;
        return new ColorMatrix(new float[]{
                (1 - a) + a * r, a * g, a * bl, 0, 0,
                a * r2, (1 - a) + a * g2, a * b2, 0, 0,
                a * r3, a * g3, (1 - a) + a * b3, 0, 0,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix hueMatrix(float deg) {
        final double rad = Math.toRadians(deg);
        final float cs = (float) Math.cos(rad), sn = (float) Math.sin(rad);
        return new ColorMatrix(new float[]{
                0.213f + cs * 0.787f - sn * 0.213f,
                0.715f - cs * 0.715f - sn * 0.715f,
                0.072f - cs * 0.072f + sn * 0.928f, 0, 0,
                0.213f - cs * 0.213f + sn * 0.143f,
                0.715f + cs * 0.285f + sn * 0.140f,
                0.072f - cs * 0.072f - sn * 0.283f, 0, 0,
                0.213f - cs * 0.213f - sn * 0.787f,
                0.715f - cs * 0.715f + sn * 0.715f,
                0.072f + cs * 0.928f + sn * 0.072f, 0, 0,
                0, 0, 0, 1, 0});
    }

    // ── the glass stage ───────────────────────────────────────────────────

    private static final class LensSample {
        Bitmap bitmap;
        float scale, srcX, srcY;
    }

    private final class Stage extends View {

        int index;
        int mode = MODE_SINGLE;
        float stripX, gridY;
        float slideT = 1f;
        int slideDir;
        ValueAnimator slideAnim;

        float pressX, pressY, lastX, lastY;
        long lastT;
        boolean dragging, moved;
        float velocityX, velocityY;

        final OverScroller scroller;

        final RectF plateRect = new RectF();
        final RectF singleMountRect = new RectF();
        final RectF singleImageRect = new RectF();

        final RectF r0 = new RectF();
        final RectF r1 = new RectF();
        final RectF r2 = new RectF();

        final Path path = new Path();
        final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint blendPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix shaderMatrix = new Matrix();

        Shader litShader, unlitShader, sheenShader, bloomShader, noiseShader;
        int shaderW, shaderH, shaderKelvin = -1;
        int bloomKelvin = -1;
        Bitmap noise;

        final LensSample sample = new LensSample();

        Stage(Context c) {
            super(c);
            setWillNotDraw(false);
            OverScroller s = null;
            try {
                s = new OverScroller(c);
            } catch (Throwable t) {
                DebugSink.text("lighttable", "overscroller: " + t);
            }
            scroller = s;
        }

        Library.Item currentItem() { return itemAt(index); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            litShader = null;
            unlitShader = null;
            sheenShader = null;
            bloomShader = null;
            shaderW = 0;
            shaderH = 0;
            shaderKelvin = -1;
            ensurePlate();
        }

        void ensurePlate() {
            final float pad = A.dp(12);
            plateRect.set(pad, pad, getWidth() - pad, getHeight() - pad);
        }

        void centerOnActive() {
            ensurePlate();
            if (plateRect.width() <= 0 || plateRect.height() <= 0) return;
            if (mode == MODE_STRIP) {
                stripX = clamp(index * stripItemW() + A.dp(20)
                        - (plateRect.width() - stripItemW()) * 0.5f, 0f, stripMax());
            } else if (mode == MODE_GRID) {
                final int rows = Math.max(1, (frames.size() + 2) / 3);
                final float contentH = gridPad() * 2f + rows * gridCellH()
                        + (rows - 1) * gridGap();
                final float maxY = Math.max(0f, contentH - plateRect.height());
                final float rowY = gridPad() + (index / 3) * (gridCellH() + gridGap());
                gridY = clamp(rowY - (plateRect.height() - gridCellH()) * 0.5f, 0f, maxY);
            }
            invalidate();
        }

        void setMode(int m, boolean animate) {
            if (mode == m) return;
            mode = m;
            slideT = 1f;
            if (m == MODE_STRIP || m == MODE_GRID) centerOnActive();
            if (animate) {
                slideT = 0f;
                slideDir = 0;
                startSlide();
            }
            invalidate();
            if (loupeOn) anchorLoupe();
        }

        void step(int dir) {
            if (frames.isEmpty()) return;
            index = (index + dir + frames.size()) % frames.size();
            slideDir = dir;
            slideT = 0f;
            startSlide();
            syncChrome();
            upgradeActive();
            if (mode == MODE_STRIP) centerOnActive();
            if (loupeOn) anchorLoupe();
        }

        void select(int i) {
            if (i < 0 || i >= frames.size()) return;
            final int dir = i >= index ? 1 : -1;
            index = i;
            mode = MODE_SINGLE;
            tabs.setSelected(2, false);
            slideDir = dir;
            slideT = 0f;
            startSlide();
            syncChrome();
            upgradeActive();
            if (loupeOn) anchorLoupe();
        }

        private void startSlide() {
            if (slideAnim != null) slideAnim.cancel();
            slideAnim = ValueAnimator.ofFloat(0f, 1f);
            slideAnim.setDuration(210);
            slideAnim.setInterpolator(Archive.EASE);
            slideAnim.addUpdateListener(a -> {
                slideT = (Float) a.getAnimatedValue();
                invalidate();
            });
            slideAnim.start();
        }

        private float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        // ── geometry ──────────────────────────────────────────────────────

        private void computeSingleRects() {
            singleMountRect.setEmpty();
            singleImageRect.setEmpty();
            if (plateRect.width() <= 0 || plateRect.height() <= 0) return;

            final float maxW = Math.min(plateRect.width() * 0.90f, A.dp(332));
            final float availH = plateRect.height() - A.dp(16);
            float ar = 1.5f;
            final Bitmap b = bitmapFor(index);
            final Library.Item it = itemAt(index);
            if (b != null && b.getHeight() > 0) ar = b.getWidth() / (float) b.getHeight();
            else if (it != null && it.ratioW > 0 && it.ratioH > 0) ar = it.ratioW / (float) it.ratioH;
            if (ar < 0.05f || Float.isNaN(ar) || Float.isInfinite(ar)) ar = 1.5f;

            final float padH = A.dp(6);
            final float inset = A.dp(21);
            final float fixed = inset * 2f;
            float imgW = maxW - padH * 2f;
            float imgH = imgW / ar;
            if (imgH + fixed > availH) {
                imgH = Math.max(A.dp(36), availH - fixed);
                imgW = imgH * ar;
            }
            final float mountW = imgW + padH * 2f;
            final float mountH = imgH + fixed;
            final float left = plateRect.centerX() - mountW * 0.5f;
            final float top = plateRect.centerY() - mountH * 0.5f;
            singleMountRect.set(left, top, left + mountW, top + mountH);
            singleImageRect.set(left + padH, top + inset,
                    left + padH + imgW, top + inset + imgH);
        }

        private float stripItemW() { return A.dp(216); }

        private float stripRail() { return A.dp(18); }

        private float stripRebate() { return A.dp(14); }

        private float stripImgH() { return (stripItemW() - A.dp(16)) * 2f / 3f; }

        private float stripBandH() {
            return stripRail() * 2f + stripRebate() + stripImgH() + A.dp(13);
        }

        private float stripBandTop() { return plateRect.centerY() - stripBandH() * 0.5f; }

        private float stripLeft() { return plateRect.left + A.dp(20) - stripX; }

        private float stripMax() {
            return Math.max(0f, frames.size() * stripItemW() + A.dp(40) - plateRect.width());
        }

        private RectF stripImageRect(int i) {
            final float x = stripLeft() + i * stripItemW();
            final float top = stripBandTop() + stripRail() + stripRebate();
            r0.set(x + A.dp(8), top, x + stripItemW() - A.dp(8), top + stripImgH());
            return r0;
        }

        private float gridPad() { return A.dp(14); }

        private float gridGap() { return A.dp(10); }

        private float gridCellW() {
            return (plateRect.width() - gridPad() * 2f - gridGap() * 2f) / 3f;
        }

        private float gridImgH() { return (gridCellW() - A.dp(6)) * 2f / 3f; }

        private float gridCellH() { return A.dp(6) + gridImgH() + A.dp(6) + A.dp(14); }

        private RectF gridImageRect(int i) {
            final float cw = gridCellW();
            final float x = plateRect.left + gridPad() + (i % 3) * (cw + gridGap());
            final float mountY = plateRect.top + gridPad()
                    + (i / 3) * (gridCellH() + gridGap()) - gridY;
            r0.set(x + A.dp(3), mountY + A.dp(3),
                    x + cw - A.dp(3), mountY + A.dp(3) + gridImgH());
            return r0;
        }

        boolean activeImageRect(RectF out) {
            ensurePlate();
            if (frames.isEmpty()) return false;
            if (mode == MODE_SINGLE) {
                computeSingleRects();
                if (singleImageRect.isEmpty()) return false;
                out.set(singleImageRect);
            } else if (mode == MODE_STRIP) {
                out.set(stripImageRect(index));
            } else {
                out.set(gridImageRect(index));
            }
            return true;
        }

        boolean fillSample(float sx, float sy, LensSample out) {
            ensurePlate();
            if (frames.isEmpty()) return false;
            Bitmap b;
            RectF r;
            if (mode == MODE_SINGLE) {
                computeSingleRects();
                b = bitmapFor(index);
                r = singleImageRect;
            } else {
                float best = Float.MAX_VALUE;
                int bestI = -1;
                r1.setEmpty();
                final float margin = A.dp(40);
                for (int i = 0; i < frames.size(); ++i) {
                    final RectF q = mode == MODE_STRIP ? stripImageRect(i) : gridImageRect(i);
                    if (q.right < plateRect.left - margin || q.left > plateRect.right + margin) continue;
                    if (q.bottom < plateRect.top - margin || q.top > plateRect.bottom + margin) continue;
                    final float dx = Math.max(q.left - sx, Math.max(0f, sx - q.right));
                    final float dy = Math.max(q.top - sy, Math.max(0f, sy - q.bottom));
                    final float d = (float) Math.hypot(dx, dy);
                    if (d < best) {
                        best = d;
                        bestI = i;
                        r1.set(q);
                    }
                }
                if (bestI < 0 || best > A.dp(90)) return false;
                b = bitmapFor(bestI);
                r = r1;
            }
            if (b == null || b.getWidth() <= 0 || b.getHeight() <= 0) return false;
            if (r.width() <= 0 || r.height() <= 0) return false;

            final float bw = b.getWidth(), bh = b.getHeight();
            final float scale = mode == MODE_SINGLE
                    ? r.width() / bw
                    : Math.max(r.width() / bw, r.height() / bh);
            final float dw = bw * scale, dh = bh * scale;
            final float dx = r.centerX() - dw * 0.5f;
            final float dy = r.centerY() - dh * 0.5f;
            out.bitmap = b;
            out.scale = scale;
            out.srcX = (sx - dx) / scale;
            out.srcY = (sy - dy) / scale;
            return true;
        }

        // ── draw ─────────────────────────────────────────────────────────

        @Override protected void onDraw(Canvas c) {
            ensurePlate();
            if (getWidth() <= 0 || getHeight() <= 0 || plateRect.width() <= 0) return;
            drawWell(c);
            drawPlate(c);
            c.save();
            c.clipRect(plateRect);
            if (mode == MODE_SINGLE) drawSingle(c);
            else if (mode == MODE_STRIP) drawStrip(c);
            else drawGrid(c);
            c.restore();
            drawRim(c);
        }

        private void drawWell(Canvas c) {
            final float lvl = Math.max(0f, Math.min(1f, opticalLevel));
            fillPaint.setShader(null);
            fillPaint.setAlpha(255);
            fillPaint.setColor(Archive.mix(wellOff(), wellOn(), lvl));
            c.drawRect(0, 0, getWidth(), getHeight(), fillPaint);
            if (lvl <= 0.02f) return;
            final int[] rgb = kelvinRGB();
            final int col = Color.rgb(rgb[0], rgb[1], rgb[2]);
            for (int i = 3; i >= 1; --i) {
                final float e = A.dp(i * 2.2f);
                fillPaint.setColor(Archive.alpha(col, 0.10f * lvl));
                c.drawRect(plateRect.left - e, plateRect.top - e,
                        plateRect.right + e, plateRect.bottom + e, fillPaint);
            }
        }

        private void ensurePlateShaders() {
            final int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (litShader != null && shaderW == w && shaderH == h && shaderKelvin == kelvin) return;
            final int[] rgb = kelvinRGB();
            final int cr = Math.min(255, rgb[0] + 12);
            final int cg = Math.min(255, rgb[1] + 12);
            final int cb = Math.min(255, rgb[2] + 12);
            final int er = Math.max(0, rgb[0] - 18);
            final int eg = Math.max(0, rgb[1] - 18);
            final int eb = Math.max(0, rgb[2] - 18);
            final float cx = w * 0.5f, cy = h * 0.48f;
            final float radius = Math.max(w, h) * 0.78f;
            litShader = new RadialGradient(cx, cy, radius,
                    Color.rgb(cr, cg, cb), Color.rgb(er, eg, eb), Shader.TileMode.CLAMP);
            final int ua = A.dark ? 0xFF1A1B1E : 0xFFC2C3BE;
            final int ub = A.dark ? 0xFF121316 : 0xFFB2B3AE;
            unlitShader = new RadialGradient(cx, cy, radius, ua, ub, Shader.TileMode.CLAMP);
            shaderW = w;
            shaderH = h;
            shaderKelvin = kelvin;
        }

        private void drawPlate(Canvas c) {
            ensurePlateShaders();
            final float lvl = Math.max(0f, Math.min(1f, opticalLevel));
            fillPaint.setAlpha(255);
            fillPaint.setShader(unlitShader);
            c.drawRect(plateRect, fillPaint);
            fillPaint.setShader(litShader);
            fillPaint.setAlpha((int) (255f * lvl));
            c.drawRect(plateRect, fillPaint);
            fillPaint.setShader(null);
            fillPaint.setAlpha(255);

            // Recessed top lip of the opal plate.
            fillPaint.setColor(0x12000000);
            for (int i = 0; i < 4; ++i) {
                c.drawRect(plateRect.left, plateRect.top + i * A.dp(2f),
                        plateRect.right, plateRect.top + (i + 1) * A.dp(2f), fillPaint);
            }

            ensureNoise();
            if (noiseShader != null) {
                shaderPaint.setShader(noiseShader);
                shaderPaint.setAlpha(255);
                c.drawRect(plateRect, shaderPaint);
                shaderPaint.setShader(null);
                shaderPaint.setAlpha(255);
            }
        }

        private void ensureNoise() {
            if (noiseShader != null) return;
            final int n = Math.max(48, A.dpi(56));
            if (noise == null || noise.getWidth() != n) {
                noise = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
                final Random rnd = new Random(0x5EEDC0DEL);
                final int[] px = new int[n * n];
                for (int i = 0; i < px.length; ++i) {
                    final int v = rnd.nextInt(255);
                    final int a = 7 + rnd.nextInt(15);
                    px[i] = (a << 24) | (v << 16) | (v << 8) | v;
                }
                noise.setPixels(px, 0, n, 0, 0, n, n);
            }
            noiseShader = new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }

        private void drawRim(Canvas c) {
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1f, density * 1f));
            strokePaint.setColor(A.dark ? 0x16FFFFFF : 0x22000000);
            c.drawRect(plateRect.left + 0.5f, plateRect.top + 0.5f,
                    plateRect.right - 0.5f, plateRect.bottom - 0.5f, strokePaint);
            strokePaint.setColor(Archive.alpha(0xFFFFFFFF,
                    0.05f + Math.min(1f, opticalLevel) * 0.15f));
            c.drawRect(plateRect.left + 1.5f, plateRect.top + 1.5f,
                    plateRect.right - 1.5f, plateRect.bottom - 1.5f, strokePaint);
            strokePaint.setStyle(Paint.Style.FILL);
        }

        private void drawSingle(Canvas c) {
            computeSingleRects();
            if (singleMountRect.isEmpty()) return;

            final float lvl = Math.max(0f, Math.min(1f, opticalLevel));
            final float dx = slideDir * A.dp(14) * (1f - slideT);
            c.save();
            c.translate(dx, 0f);

            if (lvl > 0.02f) {
                final int[] rgb = kelvinRGB();
                final int col = Color.rgb(rgb[0], rgb[1], rgb[2]);
                for (int i = 3; i >= 1; --i) {
                    final float e = A.dp(i * 3f);
                    fillPaint.setColor(Archive.alpha(col, 0.10f * lvl));
                    c.drawRect(singleMountRect.left - e, singleMountRect.top - e,
                            singleMountRect.right + e, singleMountRect.bottom + e, fillPaint);
                }
            }
            for (int i = 4; i >= 1; --i) {
                final float e = A.dp(i * 5f);
                fillPaint.setColor(Archive.alpha(0xFF000000, 0.035f));
                c.drawRect(singleMountRect.left - e * 0.5f, singleMountRect.top - e * 0.2f + A.dp(3),
                        singleMountRect.right + e * 0.5f, singleMountRect.bottom + e * 0.6f, fillPaint);
            }

            fillPaint.setColor(0xFF0B0B0D);
            c.drawRect(singleMountRect, fillPaint);

            final Bitmap b = bitmapFor(index);
            c.save();
            c.clipRect(singleImageRect);
            if (b != null) {
                c.drawBitmap(b, null, singleImageRect, filteredPaint());
            } else {
                fillPaint.setColor(0xFF141416);
                c.drawRect(singleImageRect, fillPaint);
                A.drawText(c, "LOADING", singleImageRect.centerX(), singleImageRect.centerY() + sp(3.5f),
                        sp(10f), A.mono, Archive.alpha(stageInk(), 0.55f), Paint.Align.CENTER);
            }
            drawSheen(c, singleImageRect);
            drawBloom(c, singleImageRect);
            c.restore();

            final int green = 0xFF78D4A5;
            final float topBase = singleMountRect.top + A.dp(9) + sp(7.4f);
            A.drawEm(c, filmName, singleMountRect.left + A.dp(7), topBase,
                    sp(8f), A.mono, Archive.alpha(green, 0.72f), 0.09f, 0);
            A.drawEm(c, "▸ " + (frameCode.isEmpty() ? "--" : frameCode.get(index)),
                    singleMountRect.right - A.dp(7), topBase,
                    sp(8f), A.mono, Archive.alpha(green, 0.72f), 0.09f, 2);

            final float botBase = singleImageRect.bottom + A.dp(12);
            final String left = (frameDim.isEmpty() ? "--" : frameDim.get(index))
                    + " · " + (frameDay.isEmpty() ? "--" : frameDay.get(index));
            A.drawEm(c, left, singleMountRect.left + A.dp(7), botBase,
                    sp(7.5f), A.mono, Archive.alpha(green, 0.56f), 0.08f, 0);
            A.drawEm(c, isoText, singleMountRect.right - A.dp(7), botBase,
                    sp(7.5f), A.mono, Archive.alpha(green, 0.56f), 0.08f, 2);

            if (slideT < 1f) {
                fillPaint.setColor(Archive.alpha(plateMidColor(), (1f - slideT) * 0.55f));
                c.drawRect(singleMountRect, fillPaint);
            }
            c.restore();
        }

        private void drawStrip(Canvas c) {
            if (frames.isEmpty()) return;
            final float itemW = stripItemW();
            final float rail = stripRail();
            final float top = stripBandTop();
            final float bottom = top + stripBandH();
            final float left = stripLeft();
            final float right = left + frames.size() * itemW;

            fillPaint.setColor(0xFF0D0D0F);
            c.drawRect(left, top + rail, right, bottom - rail, fillPaint);
            drawRail(c, left, right, top);
            drawRail(c, left, right, bottom - rail);

            final float imgH = stripImgH();
            final float imgTop = top + rail + stripRebate();
            for (int i = 0; i < frames.size(); ++i) {
                final float x = left + i * itemW;
                if (x > plateRect.right || x + itemW < plateRect.left) continue;

                r2.set(x + A.dp(8), imgTop, x + itemW - A.dp(8), imgTop + imgH);
                fillPaint.setColor(0xFF070708);
                c.drawRect(r2, fillPaint);
                final Bitmap b = bitmapFor(i);
                if (b != null) {
                    c.save();
                    c.clipRect(r2);
                    drawCover(c, b, r2);
                    drawSheen(c, r2);
                    c.restore();
                }
                if (i == index) {
                    strokePaint.setStyle(Paint.Style.STROKE);
                    strokePaint.setStrokeWidth(Math.max(1f, A.dp(1.5f)));
                    strokePaint.setColor(A.accent);
                    c.drawRect(r2.left + A.dp(0.8f), r2.top + A.dp(0.8f),
                            r2.right - A.dp(0.8f), r2.bottom - A.dp(0.8f), strokePaint);
                    strokePaint.setStyle(Paint.Style.FILL);
                }
                final Library.Item it = itemAt(i);
                if (isPicked(it)) {
                    fillPaint.setColor(A.accent);
                    c.drawRect(r2.right - A.dp(12), r2.top + A.dp(6),
                            r2.right - A.dp(6), r2.top + A.dp(12), fillPaint);
                }

                final int green = 0xFF78D4A5;
                final float topBase = top + rail + A.dp(10.5f);
                A.drawEm(c, filmName, x + A.dp(10), topBase,
                        sp(8f), A.mono, Archive.alpha(green, 0.72f), 0.09f, 0);
                A.drawEm(c, frameCode.get(i), x + itemW - A.dp(10), topBase,
                        sp(8f), A.mono, Archive.alpha(green, 0.72f), 0.09f, 2);
                final float botBase = imgTop + imgH + A.dp(9.5f);
                A.drawEm(c, frameDay.get(i), x + A.dp(10), botBase,
                        sp(7.5f), A.mono, Archive.alpha(green, 0.56f), 0.08f, 0);
                A.drawEm(c, isoText, x + itemW - A.dp(10), botBase,
                        sp(7.5f), A.mono, Archive.alpha(green, 0.56f), 0.08f, 2);
            }
        }

        private void drawRail(Canvas c, float left, float right, float top) {
            final float rail = stripRail();
            final float holeW = A.dp(11.5f);
            final float holeH = A.dp(11f);
            final float holeR = A.dp(1.8f);
            final float hy = top + A.dp(3.5f);
            final float pitch = A.dp(26.5f);
            final float clipL = Math.max(left, plateRect.left - A.dp(30));
            final float clipR = Math.min(right, plateRect.right + A.dp(30));
            if (clipR <= clipL) return;
            path.reset();
            path.setFillType(Path.FillType.EVEN_ODD);
            path.addRect(clipL, top, clipR, top + rail, Path.Direction.CW);
            float hx = left + A.dp(7);
            if (hx + holeW < clipL) {
                hx += (float) Math.ceil((clipL - (hx + holeW)) / pitch) * pitch;
            }
            while (hx + holeW <= clipR) {
                path.addRoundRect(hx, hy, hx + holeW, hy + holeH, holeR, holeR, Path.Direction.CW);
                hx += pitch;
            }
            fillPaint.setColor(0xFF0D0D0F);
            c.drawPath(path, fillPaint);
        }

        private void drawGrid(Canvas c) {
            if (frames.isEmpty()) return;
            final float cw = gridCellW();
            final float imgH = gridImgH();
            final float cellH = gridCellH();
            final float pad = gridPad();
            final float gap = gridGap();

            for (int i = 0; i < frames.size(); ++i) {
                final float x = plateRect.left + pad + (i % 3) * (cw + gap);
                final float mountY = plateRect.top + pad
                        + (i / 3) * (cellH + gap) - gridY;
                if (mountY > plateRect.bottom || mountY + cellH < plateRect.top) continue;

                r2.set(x + A.dp(3), mountY + A.dp(3),
                        x + cw - A.dp(3), mountY + A.dp(3) + imgH);
                if (opticalLevel > 0.02f) {
                    final int[] rgb = kelvinRGB();
                    fillPaint.setColor(Archive.alpha(Color.rgb(rgb[0], rgb[1], rgb[2]),
                            0.10f * opticalLevel));
                    c.drawRect(x - A.dp(1.5f), mountY - A.dp(1.5f),
                            x + cw + A.dp(1.5f), mountY + A.dp(6) + imgH + A.dp(1.5f), fillPaint);
                }
                fillPaint.setColor(0xFF0D0D0F);
                c.drawRect(x, mountY, x + cw, mountY + A.dp(6) + imgH, fillPaint);

                final Bitmap b = bitmapFor(i);
                if (b != null) {
                    c.save();
                    c.clipRect(r2);
                    drawCover(c, b, r2);
                    drawSheen(c, r2);
                    c.restore();
                }
                if (i == index) {
                    strokePaint.setStyle(Paint.Style.STROKE);
                    strokePaint.setStrokeWidth(Math.max(1f, A.dp(1.5f)));
                    strokePaint.setColor(A.accent);
                    c.drawRect(x + A.dp(0.8f), mountY + A.dp(0.8f),
                            x + cw - A.dp(0.8f), mountY + A.dp(6) + imgH - A.dp(0.8f),
                            strokePaint);
                    strokePaint.setStyle(Paint.Style.FILL);
                }

                final float codeBase = mountY + A.dp(6) + imgH + A.dp(6) + sp(8f);
                A.drawEm(c, frameCode.get(i), x, codeBase,
                        sp(9.5f), A.monoM, stageInk(), 0f, 0);
                fillPaint.setColor(isPicked(itemAt(i)) ? A.accent
                        : Archive.alpha(stageInk(), 0.32f));
                c.drawRect(x + cw - A.dp(6), codeBase - A.dp(7),
                        x + cw, codeBase - A.dp(1), fillPaint);
            }
        }

        private void drawCover(Canvas c, Bitmap b, RectF box) {
            final float s = Math.max(box.width() / b.getWidth(), box.height() / b.getHeight());
            final float dw = b.getWidth() * s, dh = b.getHeight() * s;
            r1.set(box.centerX() - dw * 0.5f, box.centerY() - dh * 0.5f,
                    box.centerX() + dw * 0.5f, box.centerY() + dh * 0.5f);
            c.drawBitmap(b, null, r1, filteredPaint());
        }

        // ── the shared optical overlays ────────────────────────────────

        private void drawSheen(Canvas c, RectF r) {
            final float a = Math.max(0f, 1f - opticalLevel * 1.45f) * 0.85f;
            if (a <= 0.003f) return;
            if (sheenShader == null) {
                sheenShader = new LinearGradient(0f, 0f, 0.82f, 0.58f,
                        new int[]{0x00FFFFFF, 0x24FFFFFF, 0x3DFFFFFF, 0x0AFFFFFF, 0x00FFFFFF},
                        new float[]{0.24f, 0.41f, 0.47f, 0.55f, 0.72f}, Shader.TileMode.CLAMP);
            }
            shaderMatrix.setScale(r.width(), r.height());
            shaderMatrix.postTranslate(r.left, r.top);
            sheenShader.setLocalMatrix(shaderMatrix);
            shaderPaint.setShader(sheenShader);
            shaderPaint.setAlpha((int) (a * 255f));
            c.drawRect(r, shaderPaint);
            shaderPaint.setShader(null);
            shaderPaint.setAlpha(255);
        }

        private void drawBloom(Canvas c, RectF r) {
            final float a = Math.max(0f, opticalLevel - 0.35f) * 0.28f;
            if (a <= 0.003f) return;
            if (bloomShader == null || bloomKelvin != kelvin) {
                final int[] rgb = kelvinRGB();
                final int col = Color.rgb(rgb[0], rgb[1], rgb[2]);
                bloomShader = new RadialGradient(0.5f, 0.46f, 0.55f,
                        new int[]{Archive.alpha(col, 0.65f), Archive.alpha(col, 0f)},
                        new float[]{0f, 0.78f}, Shader.TileMode.CLAMP);
                bloomKelvin = kelvin;
            }
            shaderMatrix.setScale(r.width(), r.height());
            shaderMatrix.postTranslate(r.left, r.top);
            bloomShader.setLocalMatrix(shaderMatrix);
            blendPaint.setShader(bloomShader);
            blendPaint.setAlpha((int) (a * 255f));
            blendPaint.setXfermode(SCREEN);
            c.drawRect(r, blendPaint);
            blendPaint.setXfermode(null);
            blendPaint.setShader(null);
            blendPaint.setAlpha(255);
        }

        // ── touch ────────────────────────────────────────────────────────

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressX = lastX = e.getX();
                    pressY = lastY = e.getY();
                    lastT = e.getEventTime();
                    dragging = false;
                    moved = false;
                    velocityX = 0f;
                    velocityY = 0f;
                    if (scroller != null) scroller.abortAnimation();
                    if (slideAnim != null) slideAnim.cancel();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final float dx = e.getX() - lastX;
                    final float dy = e.getY() - lastY;
                    if (!dragging && (Math.abs(e.getX() - pressX) > A.dp(8)
                            || Math.abs(e.getY() - pressY) > A.dp(8))) {
                        dragging = true;
                        moved = true;
                    }
                    if (dragging) {
                        if (mode == MODE_STRIP) {
                            stripX = clamp(stripX - dx, 0f, stripMax());
                        } else if (mode == MODE_GRID) {
                            final int rows = Math.max(1, (frames.size() + 2) / 3);
                            final float contentH = gridPad() * 2f + rows * gridCellH()
                                    + (rows - 1) * gridGap();
                            final float maxY = Math.max(0f, contentH - plateRect.height());
                            gridY = clamp(gridY - dy, 0f, maxY);
                        }
                        invalidate();
                    }
                    final float dt = Math.max(1f, e.getEventTime() - lastT);
                    velocityX = dx / dt * 1000f;
                    velocityY = dy / dt * 1000f;
                    lastX = e.getX();
                    lastY = e.getY();
                    lastT = e.getEventTime();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    final float dxTotal = e.getX() - pressX;
                    final float dyTotal = e.getY() - pressY;
                    if (!dragging) {
                        tap(e.getX(), e.getY());
                        return true;
                    }
                    if (mode == MODE_STRIP) {
                        final int maxX = (int) stripMax();
                        if (scroller != null) {
                            scroller.fling(Math.round(stripX), 0, Math.round(-velocityX), 0,
                                    0, Math.max(0, maxX), 0, 0);
                            postOnAnimation(this::tick);
                        }
                    } else if (mode == MODE_GRID) {
                        final int rows = Math.max(1, (frames.size() + 2) / 3);
                        final float contentH = gridPad() * 2f + rows * gridCellH()
                                + (rows - 1) * gridGap();
                        final int maxY = (int) Math.max(0f, contentH - plateRect.height());
                        if (scroller != null) {
                            scroller.fling(0, Math.round(gridY), 0, Math.round(-velocityY),
                                    0, 0, 0, Math.max(0, maxY));
                            postOnAnimation(this::tick);
                        }
                    } else if (Math.abs(dxTotal) > getWidth() * 0.18f
                            && Math.abs(dxTotal) > Math.abs(dyTotal)) {
                        step(dxTotal < 0 ? 1 : -1);
                    }
                    invalidate();
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }

        private void tick() {
            if (scroller == null || !scroller.computeScrollOffset()) return;
            if (mode == MODE_STRIP) stripX = scroller.getCurrX();
            else if (mode == MODE_GRID) gridY = scroller.getCurrY();
            invalidate();
            if (!scroller.isFinished()) postOnAnimation(this::tick);
        }

        private void tap(float x, float y) {
            if (mode == MODE_SINGLE) {
                if (x < getWidth() * 0.16f) step(-1);
                else if (x > getWidth() * 0.84f) step(1);
                return;
            }
            if (mode == MODE_STRIP) {
                final float top = stripBandTop();
                final float bottom = top + stripBandH();
                if (y < top || y > bottom) return;
                for (int i = 0; i < frames.size(); ++i) {
                    final float itemLeft = stripLeft() + i * stripItemW();
                    if (x >= itemLeft && x <= itemLeft + stripItemW()) {
                        select(i);
                        return;
                    }
                }
                return;
            }
            for (int i = 0; i < frames.size(); ++i) {
                final float cw = gridCellW();
                final float x0 = plateRect.left + gridPad() + (i % 3) * (cw + gridGap());
                final float mountY = plateRect.top + gridPad()
                        + (i / 3) * (gridCellH() + gridGap()) - gridY;
                final float bottom = mountY + gridCellH();
                if (x < x0 || x > x0 + cw || y < mountY || y > bottom) continue;
                if (x >= x0 + cw - A.dp(22) && y >= mountY + A.dp(6) + gridImgH()) {
                    final Library.Item it = itemAt(i);
                    if (it != null) {
                        togglePick(it);
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        syncChrome();
                    }
                    return;
                }
                select(i);
                return;
            }
        }
    }

    // ── the oversized optical loupe ───────────────────────────────────────

    private final class Loupe extends View {

        final int lens;
        final int dockH;
        final float dockW;

        final Path clip = new Path();
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();
        final LensSample s = new LensSample();

        Shader barrel, arShader, vignette, dockSheen;

        boolean dragging;
        boolean moved;
        float downRawX, downRawY, startX, startY;
        int downHit; // 1 = zoom, 2 = close

        Loupe(Context c) {
            super(c);
            lens = A.dpi(lensDp);
            dockH = A.dpi(34);
            dockW = A.dp(106);
            setWillNotDraw(false);
            setClickable(true);
            setVisibility(GONE);
            setContentDescription("光学放大镜");
        }

        int viewWidth() { return lens; }

        int viewHeight() { return lens + A.dpi(6) + dockH; }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(viewWidth(), viewHeight());
        }

        void appear() {
            animate().cancel();
            anchor();
            setVisibility(View.VISIBLE);
            setAlpha(0f);
            setScaleX(0.88f);
            setScaleY(0.88f);
            animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(220).setInterpolator(Archive.EASE).start();
            invalidate();
        }

        void dismiss() {
            animate().cancel();
            animate().alpha(0f).scaleX(0.9f).scaleY(0.9f)
                    .setDuration(150).setInterpolator(Archive.EASE)
                    .withEndAction(() -> setVisibility(View.GONE)).start();
        }

        /** Sits on the visual centre of the frame the user is looking at. */
        void anchor() {
            if (stage.getWidth() <= 0 || stage.getHeight() <= 0) return;
            final RectF target = r;
            if (!stage.activeImageRect(target)) {
                final float pad = A.dp(12);
                target.set(pad, pad, stage.getWidth() - pad, stage.getHeight() - pad);
            }
            final float ax = target.left + target.width() * 0.52f;
            final float ay = target.top + target.height() * 0.46f;
            final float pad = A.dp(12);
            final float minX = stage.getX() + pad - A.dp(24);
            final float maxX = stage.getX() + stage.getWidth() - pad - lens + A.dp(24);
            final float minY = stage.getY() + pad - A.dp(18);
            final float maxY = stage.getY() + stage.getHeight() - pad - viewHeight() + A.dp(22);
            setX(clamp(stage.getX() + ax - lens * 0.5f, minX, maxX));
            setY(clamp(stage.getY() + ay - lens * 0.5f, minY, maxY));
        }

        private float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        private float dockLeft() { return (lens - dockW) * 0.5f; }

        private float dockTop() { return lens + A.dp(6); }

        private boolean hitZoom(float x, float y) {
            return y >= dockTop() && y <= dockTop() + dockH
                    && x >= dockLeft() + A.dp(30) && x <= dockLeft() + A.dp(76);
        }

        private boolean hitClose(float x, float y) {
            return y >= dockTop() && y <= dockTop() + dockH
                    && x >= dockLeft() + A.dp(76) && x <= dockLeft() + dockW;
        }

        @Override protected void onDraw(Canvas c) {
            final float d = lens;
            final float cx = d * 0.5f, cy = d * 0.5f;
            final float vr = cy - A.dp(6);

            p.setStyle(Paint.Style.FILL);
            for (int i = 3; i >= 1; --i) {
                p.setColor(Archive.alpha(0xFF000000, 0.055f));
                c.drawCircle(cx, cy + A.dp(i * 1.6f), cy - A.dp(1.5f), p);
            }

            if (barrel == null) {
                barrel = new LinearGradient(0f, 0f, d, d,
                        new int[]{0xFF3C3C42, 0xFF141417, 0xFF0A0A0C, 0xFF2E2E34},
                        new float[]{0f, 0.48f, 0.78f, 1f}, Shader.TileMode.CLAMP);
            }
            p.setAlpha(255);
            p.setShader(barrel);
            c.drawCircle(cx, cy, cy, p);
            p.setShader(null);

            c.save();
            clip.reset();
            clip.addCircle(cx, cy, vr, Path.Direction.CW);
            c.clipPath(clip);

            fill(c, 0, 0, d, d, plateMidColor());

            final float sx = getX() + cx - stage.getX();
            final float sy = getY() + cy - stage.getY();
            if (stage.fillSample(sx, sy, s) && s.bitmap != null) {
                final float scale = ZOOMS[zoomIdx] * s.scale;
                c.save();
                c.translate(cx, cy);
                c.scale(scale, scale);
                c.translate(-s.srcX, -s.srcY);
                c.drawBitmap(s.bitmap, 0f, 0f, filteredPaint());
                c.restore();
                r.set(0f, 0f, d, d);
                stage.drawSheen(c, r);
                stage.drawBloom(c, r);
            }

            if (arShader == null) {
                arShader = new RadialGradient(d * 0.30f, d * 0.24f, d * 0.62f,
                        0x22FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
            }
            p.setShader(arShader);
            c.drawCircle(cx, cy, vr, p);
            p.setShader(null);

            if (vignette == null) {
                vignette = new RadialGradient(cx, cy, vr,
                        new int[]{0x00000000, 0x00000000, 0x52000000},
                        new float[]{0f, 0.66f, 1f}, Shader.TileMode.CLAMP);
            }
            p.setShader(vignette);
            c.drawCircle(cx, cy, vr, p);
            p.setShader(null);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x2EFFFFFF);
            c.drawLine(cx - vr * 0.32f, cy, cx + vr * 0.32f, cy, p);
            c.drawLine(cx, cy - vr * 0.32f, cx, cy + vr * 0.32f, p);
            c.restore();

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(A.dp(1));
            p.setColor(0x2AFFFFFF);
            c.drawCircle(cx, cy, cy - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            drawDock(c);
        }

        private void drawDock(Canvas c) {
            final float left = dockLeft();
            final float top = dockTop();
            final float bottom = top + dockH;

            fill(c, left, top, left + dockW, bottom, 0xFF141417);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x29FFFFFF);
            c.drawRect(left + 0.5f, top + 0.5f, left + dockW - 0.5f, bottom - 0.5f, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(0x66FFFFFF);
            for (int i = 0; i < 3; ++i) {
                c.drawRect(left + A.dp(10 + i * 4), top + A.dp(12),
                        left + A.dp(11 + i * 4), top + A.dp(22), p);
            }

            p.setColor(0x1FFFFFFF);
            c.drawRect(left + A.dp(30), top, left + A.dp(30.8f), bottom, p);
            c.drawRect(left + A.dp(76), top, left + A.dp(76.8f), bottom, p);

            final float base = top + dockH * 0.5f + sp(3.8f);
            A.drawEm(c, ZOOMS[zoomIdx] + "×", left + A.dp(53), base,
                    sp(10.5f), A.monoM, 0xFFFFFFFF, 0.04f, 1);
            A.drawEm(c, "×", left + A.dp(91), base,
                    sp(12f), A.han, 0xBFFFFFFF, 0f, 1);
        }

        private void fill(Canvas c, float l, float t, float r, float b, int color) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(color);
            c.drawRect(l, t, r, b, p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            final float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    moved = false;
                    dragging = false;
                    downHit = 0;
                    if (hitZoom(x, y)) { downHit = 1; return true; }
                    if (hitClose(x, y)) { downHit = 2; return true; }
                    final boolean onDock = y >= dockTop() && y <= dockTop() + dockH
                            && x >= dockLeft() && x <= dockLeft() + dockW;
                    final float dx = x - lens * 0.5f, dy = y - lens * 0.5f;
                    final boolean onLens = dx * dx + dy * dy
                            <= (lens * 0.5f) * (lens * 0.5f);
                    if (onDock || onLens) {
                        downHit = 0;
                        dragging = true;
                        moved = false;
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = getX();
                        startY = getY();
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        return true;
                    }
                    return false;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!dragging) return false;
                    final float ddx = e.getRawX() - downRawX;
                    final float ddy = e.getRawY() - downRawY;
                    if (!moved && Math.abs(ddx) + Math.abs(ddy) > A.dp(4)) moved = true;
                    if (moved) {
                        final float pad = A.dp(12);
                        final float minX = stage.getX() + pad - A.dp(24);
                        final float maxX = stage.getX() + stage.getWidth() - pad - lens + A.dp(24);
                        final float minY = stage.getY() + pad - A.dp(18);
                        final float maxY = stage.getY() + stage.getHeight() - pad - viewHeight() + A.dp(22);
                        setX(clamp(startX + ddx, minX, maxX));
                        setY(clamp(startY + ddy, minY, maxY));
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    final int hit = downHit;
                    downHit = 0;
                    dragging = false;
                    if (!moved) {
                        if (hit == 1) {
                            zoomIdx = (zoomIdx + 1) % ZOOMS.length;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            syncChrome();
                            invalidate();
                        } else if (hit == 2) {
                            hideLoupe();
                        }
                    }
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }
    }

    // ── hardware: the machined power switch ───────────────────────────────

    private final class PowerSwitchView extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        PowerSwitchView(Context c) {
            super(c);
            setClickable(true);
            setFocusable(true);
            setContentDescription("灯箱电源开关");
            setOnClickListener(v -> togglePower());
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(hwRecess());
            c.drawRect(0f, 0f, w, h, p);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(hwRecessBorder());
            c.drawRect(A.dp(0.5f), A.dp(0.5f), w - A.dp(0.5f), h - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            p.setShader(new LinearGradient(0f, 0f, 0f, A.dp(5f),
                    0x24000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0f, 0f, w, A.dp(5f), p);
            p.setShader(null);

            final float lx = A.dp(11.5f), ly = h * 0.5f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x5978787C);
            c.drawCircle(lx, ly, A.dp(2.5f), p);
            if (powerOn) {
                p.setColor(0x3DFFB340);
                c.drawCircle(lx, ly, A.dp(6.5f), p);
                p.setColor(0xFFFFB340);
                c.drawCircle(lx, ly, A.dp(2.5f), p);
            } else {
                p.setColor(0xFF5A5A5E);
                c.drawCircle(lx, ly, A.dp(2.5f), p);
            }

            final float tx = A.dp(2f) + (powerOn ? A.dp(24f) : 0f);
            final float ty = (h - A.dp(24f)) * 0.5f;
            p.setShader(new LinearGradient(0f, ty, 0f, ty + A.dp(24f),
                    switchCapTop(), switchCapBottom(), Shader.TileMode.CLAMP));
            c.drawRect(tx, ty, tx + A.dp(26f), ty + A.dp(24f), p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x1F000000);
            c.drawRect(tx + A.dp(0.5f), ty + A.dp(0.5f),
                    tx + A.dp(26f) - A.dp(0.5f), ty + A.dp(24f) - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(switchRidge());
            for (int i = 0; i < 3; ++i) {
                final float rx = tx + A.dp(10.5f + i * 3.4f);
                c.drawRect(rx, ty + A.dp(7f), rx + A.dp(1f), ty + A.dp(17f), p);
            }
        }
    }

    // ── hardware: continuous kelvin slider ────────────────────────────────

    private final class KelvinSliderView extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        LinearGradient track;
        int trackW = -1;
        boolean dragging;
        boolean inSnap;

        KelvinSliderView(Context c) {
            super(c);
            setContentDescription("灯箱色温");
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w != trackW) {
                trackW = (int) w;
                track = new LinearGradient(0f, 0f, w, 0f,
                        new int[]{0xFFFF9A3C, 0xFFFFC778, 0xFFFFFDF8, 0xFFE4F0FF, 0xFF9CC6FF},
                        new float[]{0f, 0.24f, 0.47f, 0.76f, 1f}, Shader.TileMode.CLAMP);
            }
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            final float cy = h * 0.5f;
            if (track == null && w > 0) {
                track = new LinearGradient(0f, 0f, w, 0f,
                        new int[]{0xFFFF9A3C, 0xFFFFC778, 0xFFFFFDF8, 0xFFE4F0FF, 0xFF9CC6FF},
                        new float[]{0f, 0.24f, 0.47f, 0.76f, 1f}, Shader.TileMode.CLAMP);
                trackW = (int) w;
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(track);
            c.drawRect(0f, cy - A.dp(3f), w, cy + A.dp(3f), p);
            p.setShader(null);

            p.setColor(A.dark ? 0x22000000 : 0x1F000000);
            c.drawRect(0f, cy + A.dp(3f), w, cy + A.dp(4f), p);

            drawTick(c, w, cy, 0.0851f, A.dp(4f), A.border);
            drawTick(c, w, cy, 0.4681f, A.dp(5f), A.text2);
            drawTick(c, w, cy, 0.7872f, A.dp(4f), A.border);

            final float pct = (kelvin - 2800f) / 4700f;
            final float tx = pct * w;
            p.setColor(thumbBg());
            final float half = A.dp(12f) * (dragging ? 1.08f : 1f);
            c.drawRect(tx - A.dp(6f), cy - half, tx + A.dp(6f), cy + half, p);
            p.setColor(thumbLine());
            c.drawRect(tx - A.dp(0.75f), cy - A.dp(6f), tx + A.dp(0.75f), cy + A.dp(6f), p);
        }

        private void drawTick(Canvas c, float w, float cy, float at, float height, int color) {
            p.setColor(color);
            final float x = w * at;
            c.drawRect(x - A.dp(0.5f), cy + A.dp(6f), x + A.dp(0.5f), cy + A.dp(6f) + height, p);
        }

        private void updateFromX(float x) {
            final float w = getWidth();
            if (w <= 0) return;
            final float ratio = Math.max(0f, Math.min(1f, x / w));
            float raw = 2800f + ratio * 4700f;
            final boolean snap = Math.abs(raw - 5000f) <= 80f;
            if (snap) raw = 5000f;
            else raw = Math.round(raw / 50f) * 50f;
            if (snap && !inSnap) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            inSnap = snap;
            setKelvin(Math.round(raw));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    updateFromX(e.getX());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) updateFromX(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    inSnap = false;
                    invalidate();
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }

    // ── hardware: Braun/Leica rotary brightness knob ──────────────────────

    private final class KnobView extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF arc = new RectF();
        LinearGradient capGrad;
        int capKey = -1;

        boolean dragging;
        boolean moved;
        float downX, downY, startX, startY;
        int startValue;
        long lastTap;

        KnobView(Context c) {
            super(c);
            setContentDescription("灯箱亮度旋钮");
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            final float cx = w * 0.5f, cy = h * 0.5f;
            final float radius = Math.min(cx, cy) - A.dp(4f);

            arc.set(cx - radius, cy - radius, cx + radius, cy + radius);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(A.dp(2.2f));
            p.setColor(A.dark ? 0xFF26262A : 0xFFE1E1DA);
            c.drawArc(arc, 135f, 270f, false, p);

            final int[] rgb = kelvinRGB();
            final int active = A.dark && powerOn && brightness > 0
                    ? Color.rgb(rgb[0], rgb[1], rgb[2]) : A.accent;
            p.setStrokeWidth(A.dp(2.4f));
            p.setColor(active);
            p.setAlpha((int) (255f * (powerOn ? (0.45f + 0.55f * opticalLevel) : 0.3f)));
            c.drawArc(arc, 135f, 270f * (brightness / 100f), false, p);
            p.setAlpha(255);

            final float dial = A.dp(24f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(knobRingBg());
            c.drawCircle(cx, cy, dial, p);

            c.save();
            c.clipRect(cx - dial, cy - dial, cx + dial, cy + dial);
            p.setColor(A.dark ? 0x2EFFFFFF : 0x24111118);
            for (int i = 0; i < 36; ++i) {
                final double a = Math.toRadians(i * 10.0);
                final float x0 = cx + (float) Math.cos(a) * (dial - A.dp(4f));
                final float y0 = cy + (float) Math.sin(a) * (dial - A.dp(4f));
                final float x1 = cx + (float) Math.cos(a) * dial;
                final float y1 = cy + (float) Math.sin(a) * dial;
                p.setStrokeWidth(A.dp(1.2f));
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(x0, y0, x1, y1, p);
            }
            p.setStyle(Paint.Style.FILL);
            c.restore();

            final float capR = dial - A.dp(3.5f);
            final int key = A.dark ? 1 : 0;
            if (capGrad == null || capKey != key) {
                capGrad = new LinearGradient(cx - capR, cy - capR, cx + capR, cy + capR,
                        knobCapA(), knobCapB(), Shader.TileMode.CLAMP);
                capKey = key;
            }
            p.setAlpha(255);
            p.setShader(capGrad);
            c.drawCircle(cx, cy, capR, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(A.dp(1f));
            p.setColor(0x22FFFFFF);
            c.drawCircle(cx, cy, capR - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            final float angle = -135f + 270f * (brightness / 100f);
            c.save();
            c.rotate(angle, cx, cy);
            p.setColor(knobPointer());
            c.drawRect(cx - A.dp(1f), cy - capR + A.dp(4f),
                    cx + A.dp(1f), cy - capR + A.dp(15f), p);
            c.restore();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    moved = false;
                    downX = e.getX();
                    downY = e.getY();
                    startX = downX;
                    startY = downY;
                    startValue = brightness;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (!dragging) return false;
                    final float dy = startY - e.getY();
                    final float dx = e.getX() - startX;
                    if (!moved && Math.abs(dy) + Math.abs(dx) > A.dp(4)) moved = true;
                    if (moved) {
                        setBrightness(Math.round(startValue + dy * 0.72f + dx * 0.35f), true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    dragging = false;
                    if (!moved) {
                        final long now = android.os.SystemClock.uptimeMillis();
                        if (now - lastTap <= 300) {
                            lastTap = 0;
                            powerOn = true;
                            brightness = 85;
                            rampTo(0.85f, 180);
                            powerSwitch.invalidate();
                            applyOptical();
                            say("亮度已复位 · 85%");
                        } else {
                            lastTap = now;
                        }
                    }
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }
    }

    // ── frame-number scrubber ─────────────────────────────────────────────

    private final class Scrubber extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final OverScroller scroller;

        float scrollX;
        float downX, lastX;
        boolean dragging;
        float velocity;

        Scrubber(Context c) {
            super(c);
            OverScroller s = null;
            try {
                s = new OverScroller(c);
            } catch (Throwable t) {
                DebugSink.text("lighttable", "scrubber: " + t);
            }
            scroller = s;
        }

        private float step() { return A.dp(26f); }

        private float maxScroll() {
            return Math.max(0f, frames.size() * step() + A.dp(16f) - getWidth());
        }

        void ensure(int index) {
            final float total = frames.size() * step();
            if (total <= getWidth() || getWidth() <= 0) {
                scrollX = 0f;
                return;
            }
            final float pad = A.dp(8f);
            final float itemLeft = pad + index * step();
            final float vx = itemLeft - scrollX;
            if (vx < pad) scrollX = itemLeft - pad;
            else if (vx + step() > getWidth() - pad) {
                scrollX = itemLeft + step() - getWidth() + pad;
            }
            scrollX = Math.max(0f, Math.min(maxScroll(), scrollX));
        }

        @Override protected void onDraw(Canvas c) {
            final int n = frames.size();
            if (n == 0) return;
            final float st = step();
            final float total = n * st;
            final float startX = total <= getWidth()
                    ? (getWidth() - total) * 0.5f : A.dp(8f) - scrollX;
            final float base = getHeight() * 0.5f + sp(4f);
            for (int i = 0; i < n; ++i) {
                final float x = startX + i * st;
                if (x + st < 0f || x > getWidth()) continue;
                final boolean on = i == stage.index;
                A.drawEm(c, String.valueOf(i + 1), x + st * 0.5f, base,
                        sp(11.5f), on ? A.monoM : A.mono,
                        on ? A.text : A.text3, 0f, 1);
                if (on) {
                    p.setColor(A.accent);
                    c.drawRect(x + A.dp(3f), getHeight() - A.dp(2.5f),
                            x + st - A.dp(3f), getHeight(), p);
                }
                if (isPicked(itemAt(i))) {
                    p.setColor(A.accent);
                    c.drawRect(x + st - A.dp(7f), A.dp(2f),
                            x + st - A.dp(3.5f), A.dp(5.5f), p);
                }
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = false;
                    if (scroller != null) scroller.abortAnimation();
                    downX = lastX = e.getX();
                    velocity = 0f;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final float dx = e.getX() - lastX;
                    if (!dragging && Math.abs(e.getX() - downX) > A.dp(5f)) dragging = true;
                    if (dragging) {
                        scrollX = Math.max(0f, Math.min(maxScroll(), scrollX - dx));
                        invalidate();
                    }
                    velocity = dx;
                    lastX = e.getX();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!dragging) {
                        final int n = frames.size();
                        if (n == 0) return true;
                        final float st = step();
                        final float total = n * st;
                        final float startX = total <= getWidth()
                                ? (getWidth() - total) * 0.5f : A.dp(8f) - scrollX;
                        final int idx = (int) Math.floor((e.getX() - startX) / st);
                        if (idx >= 0 && idx < n) stage.select(idx);
                    } else if (scroller != null) {
                        scroller.fling(Math.round(scrollX), 0, Math.round(-velocity * 6f), 0,
                                0, Math.round(maxScroll()), 0, 0);
                        postOnAnimation(this::tick);
                    }
                    dragging = false;
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }

        private void tick() {
            if (scroller == null || !scroller.computeScrollOffset()) return;
            scrollX = scroller.getCurrX();
            invalidate();
            if (!scroller.isFinished()) postOnAnimation(this::tick);
        }
    }

    // ── the four archival chips beside FRAME ──────────────────────────────

    private final class SwatchBar extends View {

        private int[] colors = {0xFF111111, 0xFF444444, 0xFF888888, 0xFFCCCCCC};

        SwatchBar(Context c) { super(c); }

        void setColors(int[] c) {
            if (c == null || c.length < 4) return;
            colors = c;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            for (int i = 0; i < 4; ++i) {
                A.paint.setStyle(Paint.Style.FILL);
                A.paint.setShader(null);
                A.paint.setColor(colors[i]);
                c.drawRect(i * w / 4f, 0f, (i + 1) * w / 4f, h, A.paint);
            }
        }
    }

    // ── loupe visibility ──────────────────────────────────────────────────

    private void anchorLoupe() {
        if (loupeOn && loupe.getVisibility() == View.VISIBLE) loupe.anchor();
    }

    private void showLoupe() {
        loupeOn = true;
        if (stage.getWidth() > 0) loupe.appear();
        syncChrome();
    }

    private void hideLoupe() {
        loupeOn = false;
        loupe.dismiss();
        syncChrome();
    }

    // ── the house toast ───────────────────────────────────────────────────

    private Runnable toastHide;

    private void say(String message) {
        toastView.setText(message);
        toastView.setVisibility(View.VISIBLE);
        toastView.animate().cancel();
        toastView.setAlpha(0f);
        toastView.setTranslationY(A.dp(12));
        toastView.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(Archive.EASE).start();
        if (toastHide != null) toastView.removeCallbacks(toastHide);
        toastHide = () -> toastView.animate().alpha(0f).translationY(A.dp(6))
                .setDuration(180).setInterpolator(Archive.EASE)
                .withEndAction(() -> toastView.setVisibility(View.GONE)).start();
        toastView.postDelayed(toastHide, 1800);
    }

    private void hideToast() {
        if (toastView == null) return;
        if (toastHide != null) toastView.removeCallbacks(toastHide);
        toastView.animate().cancel();
        toastView.setVisibility(View.GONE);
    }

    // ── tokens the prototype owns and Archive does not ────────────────────

    private int wellOff() { return A.dark ? 0xFF060607 : 0xFFDCDCD6; }

    private int wellOn() { return A.dark ? 0xFF030304 : 0xFFC6C6C0; }

    private int plateMidColor() {
        final int[] rgb = kelvinRGB();
        final int lit = Color.rgb(rgb[0], rgb[1], rgb[2]);
        final int unlit = A.dark ? 0xFF16171A : 0xFFBABBB6;
        return Archive.mix(unlit, lit, Math.max(0f, Math.min(1f, opticalLevel)));
    }

    private int stageInk() {
        if (!A.dark) return 0xFF3C3C3A;
        return Archive.mix(0xFFE2E2DC, 0xFF202022, Math.min(1f, opticalLevel * 1.6f));
    }

    private int stageInkMuted() {
        if (!A.dark) return 0xFF6E6E6A;
        return Archive.mix(0xFF9A9A94, 0xFF5A5A56, Math.min(1f, opticalLevel * 1.6f));
    }

    private int hwRecess() { return A.dark ? 0xFF141418 : 0xFFE5E5DF; }

    private int hwRecessBorder() { return A.dark ? 0xFF26262C : 0xFFD2D2CB; }

    private int switchCapTop() { return A.dark ? 0xFF323238 : 0xFFFFFFFF; }

    private int switchCapBottom() { return A.dark ? 0xFF1D1D22 : 0xFFE8E8E2; }

    private int switchRidge() { return A.dark ? 0x33FFFFFF : 0x2E111118; }

    private int thumbBg() { return A.dark ? 0xFFF2F2EE : 0xFF141416; }

    private int thumbLine() { return A.dark ? 0xFF0A0A0B : 0xFFFFFFFF; }

    private int knobRingBg() { return A.dark ? 0xFF1D1D22 : 0xFFDFDFD9; }

    private int knobCapA() { return A.dark ? 0xFF2E2E34 : 0xFFF7F7F4; }

    private int knobCapB() { return A.dark ? 0xFF18181C : 0xFFDCDBD5; }

    private int knobPointer() { return A.dark ? 0xFFF2F2EE : 0xFF111111; }

    // ── text & format helpers ─────────────────────────────────────────────

    private Label label(String text, float sizeSp, Typeface face, int color) {
        final Label l = new Label(getContext(), A);
        l.setText(text);
        l.setSizePx(sp(sizeSp));
        l.setFace(face);
        l.setColor(color);
        return l;
    }

    private float sp(float v) { return v * scaled; }

    private static String canonical(String filmId) {
        if (filmId == null || filmId.isEmpty()) return "";
        return filmId.replace("fotu:", "").replace('_', ' ').replace('-', ' ')
                .trim().toUpperCase(Locale.US);
    }

    /** The speed printed on the rebate; a boundary check keeps 3200 from reading as 200. */
    private static String isoOf(String filmId) {
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US);
        final String[] keys = {"3200", "1600", "800", "400", "200", "160", "125", "100", "50"};
        for (String k : keys) {
            int at = id.indexOf(k);
            while (at >= 0) {
                final boolean left = at == 0 || !Character.isDigit(id.charAt(at - 1));
                final int end = at + k.length();
                final boolean right = end >= id.length() || !Character.isDigit(id.charAt(end));
                if (left && right) return "ISO " + k + " · DX";
                at = id.indexOf(k, at + 1);
            }
        }
        return "DX";
    }

    // ── probes (offscreen verification only; never on the user's path) ────

    void probeSettle() {
        if (ramp != null) { ramp.cancel(); ramp = null; }
        opticalLevel = powerOn ? brightness / 100f : 0f;
        if (loupeOn) {
            loupe.animate().cancel();
            loupe.setAlpha(1f);
            loupe.setScaleX(1f);
            loupe.setScaleY(1f);
        }
        applyOptical();
    }

    void probeShowLoupe() {
        loupeOn = true;
        loupe.appear();
        loupe.animate().cancel();
        loupe.setAlpha(1f);
        loupe.setScaleX(1f);
        loupe.setScaleY(1f);
        syncChrome();
    }

    void probeMode(int mode) {
        stage.mode = mode;
        stage.slideT = 1f;
        stage.centerOnActive();
        tabs.setSelected(mode == MODE_STRIP ? 0 : mode == MODE_GRID ? 1 : 2, false);
        syncChrome();
    }

    void probeFrame(int index) {
        if (frames.isEmpty()) return;
        stage.index = Math.max(0, Math.min(index, frames.size() - 1));
        stage.slideT = 1f;
        stage.centerOnActive();
        syncChrome();
    }

    void probeOptics(boolean power, int k, int b) {
        powerOn = power;
        kelvin = Math.max(2800, Math.min(7500, k));
        brightness = Math.max(0, Math.min(100, b));
        if (ramp != null) { ramp.cancel(); ramp = null; }
        opticalLevel = powerOn ? brightness / 100f : 0f;
        applyOptical();
    }

    void probeNeg(boolean on) {
        neg = on;
        syncChrome();
        applyOptical();
    }

    void probePick() {
        final Library.Item it = stage.currentItem();
        if (it == null) return;
        togglePick(it);
        syncChrome();
    }

    void probeToast(String message) {
        toastView.setText(message);
        toastView.setVisibility(View.VISIBLE);
        toastView.setAlpha(1f);
        toastView.setTranslationY(0f);
    }

    void probeLoupeZoom(int idx) {
        zoomIdx = Math.max(0, Math.min(ZOOMS.length - 1, idx));
        syncChrome();
        loupe.invalidate();
    }
}
