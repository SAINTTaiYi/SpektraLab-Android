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
import android.graphics.PathMeasure;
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
import android.view.ViewGroup;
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
 * The optical light table, re-cut against the v11 prototype.
 *
 * <p>Unlike v7 this is not a framed strip: the negatives lie <b>bare</b> on a
 * self-luminous opal acrylic diffuser. There is no rebate, no sprocket hole, no
 * black mount — 片条, 印样 and 精检 are all the same photograph drawn straight
 * onto the glowing glass with sharp 0 dp corners. The only frame edge is a
 * 0.5 dp contact hairline, as if the emulsion were pressed against the sheet.
 *
 * <p>The housing is a slim CNC bead-blasted anodised aluminium unibody
 * (~11 dp: 1 dp outer edge + 7 dp flat face + 1 dp diamond-cut chamfer +
 * 2 dp EPDM gasket). The chamfer catches the live Kelvin colour of the glass,
 * and in the dark room an ambient desk spill wraps the outside of the body.
 *
 * <p>There is exactly one optical scene: {@link Stage#drawScene}. The loupe
 * does not crop a single frame — it re-runs that same scene under a circular
 * clip with a translate/scale of the <b>stage's own coordinate space</b>, so
 * dragging it across the gap between two contact prints is continuous; the
 * neighbouring photograph, the glowing seam and the frame number all move
 * through the barrel without a cut.
 */
final class LightTableV11 extends FrameLayout {

    interface Load { void done(Bitmap b); }

    interface Loader {
        void load(Library.Item it, int px, Load cb);

        void open(Library.Item it);

        void toast(String message);

        /** Already-decoded thumbnail of this frame, or null. */
        Bitmap quick(Library.Item it);
    }

    private static final int MODE_STRIP = 0, MODE_GRID = 1, MODE_SINGLE = 2;

    /** 3× / 5× / 8×, printed on the lower-left arc of the barrel. */
    private static final int[] ZOOMS = {3, 5, 8};

    private static final PorterDuffXfermode SCREEN =
            new PorterDuffXfermode(PorterDuff.Mode.SCREEN);

    private final Archive A;
    private final Loader loader;
    private final float density;
    private final float scaled;

    // ── chrome ────────────────────────────────────────────────────────────
    private LinearLayout column;
    private View headerSquare;
    private Label back;
    private Label title;
    private Label picked;
    private ModeTabs tabs;
    private Stage stage;
    /** The GLES light box; null until the inspect page exists. */
    private LightboxGL glBox;
    private Loupe loupe;
    private Label metaLine;
    private SwatchBar swatches;
    private Scrubber scrubber;

    private Label powerStatus;
    private PowerSwitchView powerSwitch;
    private Label kelvinValue;
    private KelvinSliderView kelvinSlider;
    private KnobView knob;
    private Label brightnessValue;
    private Label negBtn;
    private Label loupeBtn;
    private Label pickBtn;
    private Label darkBtn;
    private Label toastView;
    /** The one-time in-situ hint above the deck; null once it has been read. */
    private GuideBar guideBar;

    // ── data ──────────────────────────────────────────────────────────────
    private final List<Library.Item> frames = new ArrayList<>();
    private final List<Bitmap> bitmaps = new ArrayList<>();
    private final List<Bitmap> blooms = new ArrayList<>();
    private final List<Bitmap> bloomSrc = new ArrayList<>();
    private final List<String> frameDay = new ArrayList<>();
    private final List<String> frameCode = new ArrayList<>();
    private final List<String> frameDim = new ArrayList<>();
    private final Map<String, Set<String>> picksByRoll = new HashMap<>();

    private Bitmap activeBig;
    private int activeBigIndex = -1;
    private String rollKey = "";
    private String filmId = "";
    private String filmName = "SPEKTRA";
    private boolean open;
    /** Bumped by every open(); late decodes from the previous roll are dropped. */
    private int openGen;

    // ── optics ────────────────────────────────────────────────────────────
    private boolean powerOn = true;
    private int kelvin = 5000;
    private int brightness = 85;
    private float opticalLevel = 0.85f;
    private boolean neg;
    /** Diagnostic switches; both true on the user's path. */
    private boolean bloomEnabled = true;
    private boolean vignetteEnabled = true;
    // 光感微调: three live shader multipliers (0…2, default 1).
    private float specScale = 1f;
    private float bloomScale = 1f;
    private float curlScale = 1f;
    private View tweakWrap;
    private View tweakPanel;
    private View tweakToggle;
    private TweakSlider specSlider;
    private TweakSlider bloomSlider;
    private TweakSlider curlSlider;
    private boolean tweakOpen;
    private ValueAnimator ramp;
    private boolean loupeOn;
    private int zoomIdx = 1;
    private int loupeDiameter = 184;
    private float loupeX, loupeY;

    // ── the one filter every visible copy of a frame goes through ──────────
    private final Paint mediaPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ColorMatrix mediaMatrix = new ColorMatrix();
    private final ColorMatrix scratchMatrix = new ColorMatrix();
    private int mediaVersion;
    private int mediaBuilt = -1;

    private final int[] krgb = new int[3];

    LightTableV11(Context c, Archive A, Loader loader) {
        super(c);
        this.A = A;
        this.loader = loader;
        this.density = c.getResources().getDisplayMetrics().density;
        this.scaled = c.getResources().getDisplayMetrics().scaledDensity;

        setBackgroundColor(A.bg);
        setVisibility(GONE);

        buildChrome(c);
    }

    private void buildChrome(Context c) {
        column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, new FrameLayout.LayoutParams(-1, -1));

        // ── header ────────────────────────────────────────────────────────
        final LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(A.bg);
        top.setPadding(A.dpi(20), A.dpi(8), A.dpi(20), A.dpi(4));
        column.addView(top, new LinearLayout.LayoutParams(-1, -2));

        final RelativeLayout topRow = new RelativeLayout(c);
        top.addView(topRow, new LinearLayout.LayoutParams(-1, A.dpi(40)));

        back = label("← 返回", 13f, A.han, A.text);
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
        mlp.leftMargin = A.dpi(66);
        mlp.rightMargin = A.dpi(66);
        topRow.addView(mid, mlp);

        picked = label("已选 0 帧", 11f, A.mono, A.text2);
        picked.setAlign(2);
        picked.setOnClickListener(v -> announcePicks());
        final RelativeLayout.LayoutParams plp = new RelativeLayout.LayoutParams(-2, -1);
        plp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        plp.addRule(RelativeLayout.CENTER_VERTICAL);
        topRow.addView(picked, plp);

        tabs = new ModeTabs(c);
        top.addView(tabs, new LinearLayout.LayoutParams(-1, A.dpi(36)));

        // ── the borderless glowing panel ──────────────────────────────────
        stage = new Stage(c);
        // **The GL light box is off by default.** It has killed the process on
        // seven GPUs and six builds (SL-261212-398F / 3E4E / 021D / 0D50 / 8744 /
        // 91F8 / 3A5C / 54EE and more): the trail ends at `gl:active` before the
        // surface exists, or at `gl:first-frame` one swap later, always as a bare
        // SIGSEGV with no stack because the painter thread has no `sigaltstack`.
        // Deferring the show until the page animation ended moved the crash from
        // the first case to the second; it did not fix it. Until the driver side
        // is understood, the table opens on the canvas scene -- which is the same
        // lamp, the same emulsion and the same loupe, drawn by `Stage` -- and the
        // GL pipeline is opt-in through `ui/lightbox_gl`.
        glBox = lightboxGlDisabled(c) ? null : new LightboxGL(c, A);
        if (glBox != null) {
            glBox.setFirstFrame(() -> stage.invalidate());
            stage.addView(glBox, new FrameLayout.LayoutParams(-1, -1));
        }
        loupe = new Loupe(c);
        stage.addView(loupe, new FrameLayout.LayoutParams(-1, -1));
        stage.loupe = loupe;
        loupe.setVisibility(GONE);
        buildTweaks(c);
        column.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));

        tabs.setOnTab(i -> {
            stage.setMode(i == 0 ? MODE_STRIP : i == 1 ? MODE_GRID : MODE_SINGLE, true);
            syncChrome();
        });

        // ── metadata strip ────────────────────────────────────────────────
        final LinearLayout meta = new LinearLayout(c);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setBackgroundColor(A.bg);
        meta.setPadding(A.dpi(20), A.dpi(10), A.dpi(20), A.dpi(6));
        column.addView(meta, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout metaRow = new LinearLayout(c);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER);
        metaLine = label("FRAME --", 11f, A.mono, A.text2);
        metaLine.setTrackingEm(0.03f);
        metaRow.addView(metaLine, new LinearLayout.LayoutParams(-2, -2));
        swatches = new SwatchBar(c);
        final LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(A.dpi(40), A.dpi(5));
        swlp.leftMargin = A.dpi(12);
        metaRow.addView(swatches, swlp);
        meta.addView(metaRow, new LinearLayout.LayoutParams(-1, A.dpi(16)));

        scrubber = new Scrubber(c);
        final LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, A.dpi(26));
        sclp.topMargin = A.dpi(8);
        meta.addView(scrubber, sclp);

        // The one-time hint sits above the deck, on the page background -- it
        // never covers a negative. It is built either way and shown from the
        // mark on open(), so「重置新手提示」takes effect without a relaunch.
        guideBar = new GuideBar(c, A);
        guideBar.setVisibility(Guides.unseen(c, Guides.LIGHT_TABLE) ? VISIBLE : GONE);
        column.addView(guideBar, new LinearLayout.LayoutParams(-1, -2));

        // ── the hardware deck ─────────────────────────────────────────────
        final LinearLayout console = new LinearLayout(c);
        console.setOrientation(LinearLayout.VERTICAL);
        console.setBackgroundColor(A.bg);
        console.setPadding(A.dpi(20), A.dpi(10), A.dpi(20), A.dpi(16));
        console.setBackgroundColor(A.bg);
        final View topRule = new View(c);
        topRule.setBackgroundColor(A.hairline);
        column.addView(topRule, new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));
        column.addView(console, new LinearLayout.LayoutParams(-1, -2));

        // Row 1 — the strict three-column Braun / Leica console.
        final DividerColumns hw = new DividerColumns(c);
        hw.setOrientation(LinearLayout.HORIZONTAL);
        hw.setDividerColor(A.hairline);
        console.addView(hw, new LinearLayout.LayoutParams(-1, A.dpi(70)));

        // Left: the physical power switch.
        final LinearLayout powerCol = new LinearLayout(c);
        powerCol.setOrientation(LinearLayout.VERTICAL);
        powerCol.addView(labelRow(c, "电源", true), new LinearLayout.LayoutParams(-1, A.dpi(18)));
        final LinearLayout powerAct = new LinearLayout(c);
        powerAct.setGravity(Gravity.CENTER_VERTICAL);
        powerSwitch = new PowerSwitchView(c);
        powerAct.addView(powerSwitch,
                new LinearLayout.LayoutParams(A.dpi(58), A.dpi(28)));
        final LinearLayout.LayoutParams palp =
                new LinearLayout.LayoutParams(-1, A.dpi(44));
        palp.topMargin = A.dpi(8);
        powerCol.addView(powerAct, palp);
        hw.addView(powerCol, new LinearLayout.LayoutParams(A.dpi(74), -1));

        // Middle: the continuous blackbody strip.
        final LinearLayout kelCol = new LinearLayout(c);
        kelCol.setOrientation(LinearLayout.VERTICAL);
        kelCol.setPadding(A.dpi(14), 0, A.dpi(14), 0);
        kelCol.addView(labelRow(c, "色温", false), new LinearLayout.LayoutParams(-1, A.dpi(18)));
        final LinearLayout kelAct = new LinearLayout(c);
        kelAct.setGravity(Gravity.CENTER_VERTICAL);
        kelvinSlider = new KelvinSliderView(c);
        kelAct.addView(kelvinSlider, new LinearLayout.LayoutParams(-1, A.dpi(44)));
        final LinearLayout.LayoutParams kalp = new LinearLayout.LayoutParams(-1, A.dpi(44));
        kalp.topMargin = A.dpi(8);
        kelCol.addView(kelAct, kalp);
        hw.addView(kelCol, new LinearLayout.LayoutParams(0, -1, 1f));

        // Right: the rotary brightness knob.
        final LinearLayout brightCol = new LinearLayout(c);
        brightCol.setOrientation(LinearLayout.VERTICAL);
        brightCol.addView(labelRow(c, "亮度", true), new LinearLayout.LayoutParams(-1, A.dpi(18)));
        final LinearLayout brightAct = new LinearLayout(c);
        brightAct.setGravity(Gravity.CENTER_VERTICAL);
        knob = new KnobView(c);
        brightAct.addView(knob, new LinearLayout.LayoutParams(A.dpi(42), A.dpi(42)));
        final LinearLayout.LayoutParams balp = new LinearLayout.LayoutParams(-1, A.dpi(44));
        balp.topMargin = A.dpi(8);
        brightCol.addView(brightAct, balp);
        hw.addView(brightCol, new LinearLayout.LayoutParams(A.dpi(74), -1));

        // Row 2 — the two soft tonal keys.
        final LinearLayout tier2 = new LinearLayout(c);
        tier2.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(-1, A.dpi(44));
        t2lp.topMargin = A.dpi(10);
        console.addView(tier2, t2lp);

        negBtn = label("正片 POS", 12f, A.monoM, A.text);
        negBtn.setAlign(1);
        negBtn.setBackground(new ColorDrawable(A.tonal));
        negBtn.setOnClickListener(v -> {
            neg = !neg;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            syncChrome();
            stage.invalidate();
            if (loupeOn) loupe.invalidate();
        });
        final LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -1, 1f);
        nlp.rightMargin = A.dpi(10);
        tier2.addView(negBtn, nlp);

        loupeBtn = label("放大镜", 12f, A.monoM, A.text);
        loupeBtn.setAlign(1);
        loupeBtn.setBackground(new ColorDrawable(A.tonal));
        loupeBtn.setOnClickListener(v -> {
            if (loupeOn) hideLoupe(); else showLoupe();
        });
        tier2.addView(loupeBtn, new LinearLayout.LayoutParams(0, -1, 1f));

        // Row 3 — pick / send to darkroom.
        final LinearLayout tier3 = new LinearLayout(c);
        tier3.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams t3lp = new LinearLayout.LayoutParams(-1, A.dpi(48));
        t3lp.topMargin = A.dpi(10);
        console.addView(tier3, t3lp);

        pickBtn = label("选片", 13f, A.monoM, A.text);
        pickBtn.setAlign(1);
        pickBtn.setBorder(A.border, A.dp(1));
        pickBtn.setOnClickListener(v -> {
            final Library.Item it = stage.currentItem();
            if (it == null) return;
            togglePick(it);
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            syncChrome();
            say(isPicked(it) ? "已标记选片 · " + frameCode(stage.index)
                    : "已取消选片 · " + frameCode(stage.index));
        });
        final LinearLayout.LayoutParams pk =
                new LinearLayout.LayoutParams(0, -1, 0.34f);
        pk.rightMargin = A.dpi(10);
        tier3.addView(pickBtn, pk);

        darkBtn = label("送入暗房 ↗", 13f, A.monoM, A.onAccent);
        darkBtn.setAlign(1);
        darkBtn.setBackground(new ColorDrawable(A.accent));
        darkBtn.setOnClickListener(v -> {
            final Library.Item it = stage.currentItem();
            if (it == null) return;
            say(pickedCount(rollKey) > 1
                    ? "已送入暗房 · " + filmName + " #" + frameCode(stage.index)
                    : "已送入暗房 · " + filmName + " #" + frameCode(stage.index));
            if (it != null) loader.open(it);
        });
        tier3.addView(darkBtn, new LinearLayout.LayoutParams(0, -1, 0.66f));

        toastView = new Label(c, A);
        toastView.setText("");
        toastView.setSizePx(sp(11f));
        toastView.setFace(A.mono);
        toastView.setColor(A.toastInk);
        toastView.setAlign(1);
        toastView.setPadding(A.dpi(14), A.dpi(8), A.dpi(14), A.dpi(8));
        toastView.setBackground(new ColorDrawable(A.toastBg));
        toastView.setVisibility(GONE);
        final FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toastLp.bottomMargin = A.dpi(18);
        addView(toastView, toastLp);
    }

    private LinearLayout labelRow(Context c, String text, boolean readoutRight) {
        final LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.BOTTOM);
        final Label cap = label(text, 10f, A.han, A.text3);
        row.addView(cap, new LinearLayout.LayoutParams(0, -2, 1f));
        final Label value;
        if ("电源".equals(text)) {
            powerStatus = label("ON", 11f, A.monoS, A.accent);
            value = powerStatus;
            value.setAlign(2);
        } else if ("色温".equals(text)) {
            kelvinValue = label("5000K", 11f, A.monoS, A.text);
            value = kelvinValue;
            value.setAlign(2);
        } else {
            brightnessValue = label("85%", 11f, A.monoS, A.text);
            value = brightnessValue;
            value.setAlign(2);
        }
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    // ── contract ──────────────────────────────────────────────────────────

    void open(String key, String film, List<Library.Item> list, int index) {
        openGen++;
        if (guideBar != null) {
            if (Guides.unseen(getContext(), Guides.LIGHT_TABLE)) guideBar.replay();
        }
        rollKey = key == null ? "" : key;
        filmId = film == null ? "" : film;
        filmName = canonical(filmId);
        final String brand = Archive.brandOf(filmId);
        if (!filmName.isEmpty() && !brand.isEmpty() && !filmName.startsWith(brand)) {
            filmName = brand + " " + filmName;
        }
        if (filmName.isEmpty()) filmName = "SPEKTRA";

        frames.clear();
        if (list != null) frames.addAll(list);
        bitmaps.clear();
        blooms.clear();
        bloomSrc.clear();
        frameDay.clear();
        frameCode.clear();
        frameDim.clear();
        for (int i = 0; i < frames.size(); ++i) {
            bitmaps.add(null);
            blooms.add(null);
            bloomSrc.add(null);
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
        stage.inspectOffsetX = 0f;

        powerOn = true;
        kelvin = 5000;
        brightness = 85;
        opticalLevel = 0.85f;
        neg = false;
        zoomIdx = 1;
        loupeDiameter = 184;
        if (ramp != null) { ramp.cancel(); ramp = null; }

        tabs.setSelected(2, false);
        hideLoupe();
        hideToast();

        headerSquare.setBackground(new ColorDrawable(Archive.filmColor(filmId)));
        title.setText(filmName);

        open = true;
        setVisibility(View.VISIBLE);
        final int mark = openGen;
        animate().cancel();
        setAlpha(0f);
        setTranslationY(A.dp(14));
        animate().alpha(1f).translationY(0f).setDuration(300)
                .setInterpolator(Archive.EASE)
                // **On the animation's own end, not on a guessed 320 ms.** The
                // old `postDelayed(320)` raced a 300 ms animation: when the
                // first frame was a little late, the TextureView became VISIBLE
                // while its parent was still at alpha < 1, which forces hwui to
                // composite an opaque TextureView through an offscreen layer --
                // the shape every `gl:active` report died on (SL-261212-398F /
                // 3E4E / 021D / 0D50 / 8744). `withEndAction` cannot fire early.
                .withEndAction(() -> {
                    if (open && mark == openGen && stage.mode == MODE_SINGLE && glBox != null) {
                        glBox.setActive(true);
                    }
                })
                .start();

        syncChrome();
        applyOptical();
        if (glBox != null) {
            glBox.setPhoto(bitmapFor(stage.index));
        }
        if (tweakWrap != null) {
            tweakWrap.setVisibility(stage.mode == MODE_SINGLE ? VISIBLE : GONE);
        }
        loadAround();
        stage.post(() -> {
            stage.centerOnActive();
            // The scrubber has no width while `open` runs; scroll it to the
            // active frame once the table has been laid out.
            syncChrome();
        });
    }

    boolean isOpen() { return open; }

    /**
     * **The loupe is one level, the table is the next.** Back used to close the
     * whole table with the magnifier still up -- two levels in one press, which
     * lands the user in the album wondering where the roll went.
     */
    boolean backLoupe() {
        if (!open || !loupeOn) return false;
        hideLoupe();
        return true;
    }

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
            if (glBox != null) glBox.setActive(false);
            loupe.setVisibility(View.GONE);
            setVisibility(View.GONE);
            return;
        }
        animate().cancel();
        // **Hidden before the fade, not after it.** The stage takes the page
        // back the moment the GL view stops being live, so the fade has
        // something to fade -- and no TextureView is shown or hidden while its
        // parent is mid-animation.
        if (glBox != null) glBox.setActive(false);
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
        if (glBox != null) glBox.setPhoto(bitmapFor(stage.index));
        if (stage.mode == MODE_SINGLE) stage.pushFilmRect();
        stage.invalidate();

        for (int i = 0; i < frames.size(); ++i) {
            final int idx = i;
            final Library.Item it = frames.get(i);
            loader.load(it, 700, b -> {
                if (b == null || gen != openGen || idx >= bitmaps.size()) return;
                bitmaps.set(idx, b);
                if (glBox != null && idx == stage.index) {
                    glBox.setPhoto(b);
                    if (stage.mode == MODE_SINGLE) stage.pushFilmRect();
                }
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
            if (glBox != null) {
                glBox.setPhoto(b);
                if (stage.mode == MODE_SINGLE) stage.pushFilmRect();
            }
            stage.invalidate();
            if (loupeOn) loupe.invalidate();
        });
    }

    /**
     * The escape hatch, not the switch: the physical light box is ON.
     *
     * <p>`ui/lightbox_gl_off` exists so the pipeline can be taken out of the
     * picture without a rebuild while a driver problem is being chased (and so
     * the canvas scene can be A/B'd against it on one device). Default false.
     */
    static boolean lightboxGlDisabled(android.content.Context c) {
        if (c == null) return false;
        try {
            return c.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
                    .getBoolean("lightbox_gl_off", false);
        } catch (Throwable t) {
            return false;
        }
    }

    private Bitmap bitmapFor(int i) {
        if (i == activeBigIndex && activeBig != null) return activeBig;
        return i >= 0 && i < bitmaps.size() ? bitmaps.get(i) : null;
    }

    private Library.Item itemAt(int i) {
        return i >= 0 && i < frames.size() ? frames.get(i) : null;
    }

    private String frameCode(int i) {
        return i >= 0 && i < frameCode.size() ? frameCode.get(i) : "--";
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
            swatches.setColors(Archive.swatchesFor(
                    !it.filmId.isEmpty() ? it.filmId : filmId,
                    Archive.looksMono(it.filmId, it.film)));
        } else {
            metaLine.setText("FRAME --");
            swatches.setColors(Archive.swatchesFor(filmId, Archive.looksMono(filmId, filmId)));
        }

        tabs.setSelected(stage.mode == MODE_STRIP ? 0 : stage.mode == MODE_GRID ? 1 : 2, false);
        scrubber.invalidate();
        scrubber.ensure(stage.index);
        stage.invalidate();
        if (loupeOn) loupe.invalidate();
        if (stage.mode == MODE_SINGLE) stage.pushFilmRect();
        pushGlOptics();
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
        guideMastered();
        powerOn = !powerOn;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (powerOn) {
            if (brightness == 0) brightness = 85;
            rampTo(brightness / 100f, 240);
        } else {
            rampTo(0f, 240);
        }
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

    /** 240 ms cubic ease-out: a real LED driver, not a colour swap. */
    private void rampTo(float target, int ms) {
        if (ramp != null) ramp.cancel();
        final float from = opticalLevel;
        ramp = ValueAnimator.ofFloat(0f, 1f);
        ramp.setDuration(ms);
        ramp.setInterpolator(new DecelerateInterpolator(1.6f));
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
            powerStatus.setColor(powerOn ? A.accent : A.text3);
        }
        if (kelvinValue != null) kelvinValue.setText(kelvin + "K");
        if (brightnessValue != null) brightnessValue.setText(brightness + "%");
        if (stage != null) stage.invalidate();
        if (powerSwitch != null) powerSwitch.invalidate();
        if (kelvinSlider != null) kelvinSlider.invalidate();
        if (knob != null) knob.invalidate();
        if (loupe != null && loupeOn) loupe.invalidate();
        pushGlOptics();
    }

    /** True only when the GLES glass is actually the layer behind the chrome. */
    private boolean glGlassUp() {
        return glBox != null && glBox.isLive()
                && stage != null && stage.mode == MODE_SINGLE;
    }

    /** The single funnel that feeds the physical pipeline its optics. */
    private void pushGlOptics() {
        if (glBox == null) return;
        glBox.setOptical(opticalLevel, kelvin, neg, A.dark);
        glBox.setTweaks(specScale, bloomScale, curlScale);
        final boolean single = stage != null && stage.mode == MODE_SINGLE;
        final float glassR = Math.max(A.dp(8), A.dp(loupeDiameter) * 0.5f - A.dp(6));
        glBox.setLoupe(loupeOn && single, loupeX, loupeY, glassR, ZOOMS[zoomIdx]);
    }

    private int[] kelvinRGB() {
        final float t = (kelvin - 5000f) / 2500f;
        if (t < 0f) {
            final float w = Math.min(1f, -t / 0.88f);
            krgb[0] = 255;
            krgb[1] = Math.round(255f - w * 28f);
            krgb[2] = Math.round(255f - w * 72f);
        } else {
            final float c = Math.min(1f, t);
            krgb[0] = Math.round(255f - c * 28f);
            krgb[1] = Math.round(255f - c * 14f);
            krgb[2] = 255;
        }
        return krgb;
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
        final float b = 0.19f + (float) Math.pow(lvl, 0.78) * 0.96f;
        final float c = 0.84f + lvl * 0.28f;
        final float s = 0.42f + lvl * 0.74f;

        mediaMatrix.reset();
        if (neg) {
            final boolean mono = Archive.looksMono(filmId, filmId);
            concat(mediaMatrix, invertMatrix());
            if (!mono) {
                concat(mediaMatrix, sepiaMatrix(0.34f));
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

        // The blackbody cast is a MULTIPLY layer in the prototype; folding it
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
        scratchMatrix.setSaturation(s);
        return scratchMatrix;
    }

    private ColorMatrix brightnessMatrix(float b) {
        return new ColorMatrix(new float[]{
                b, 0, 0, 0, 0,
                0, b, 0, 0, 0,
                0, 0, b, 0, 0,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix contrastMatrix(float c) {
        final float t = (1f - c) * 127.5f;
        return new ColorMatrix(new float[]{
                c, 0, 0, 0, t,
                0, c, 0, 0, t,
                0, 0, c, 0, t,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix sepiaMatrix(float amount) {
        return new ColorMatrix(new float[]{
                0.393f + 0.607f * (1 - amount), 0.769f - 0.769f * (1 - amount), 0.189f - 0.189f * (1 - amount), 0, 0,
                0.349f - 0.349f * (1 - amount), 0.686f + 0.314f * (1 - amount), 0.168f - 0.168f * (1 - amount), 0, 0,
                0.272f - 0.272f * (1 - amount), 0.534f - 0.534f * (1 - amount), 0.131f + 0.869f * (1 - amount), 0, 0,
                0, 0, 0, 1, 0});
    }

    private ColorMatrix hueMatrix(float deg) {
        final float r = (float) Math.toRadians(deg);
        final float cos = (float) Math.cos(r);
        final float sin = (float) Math.sin(r);
        return new ColorMatrix(new float[]{
                0.213f + cos * 0.787f - sin * 0.213f, 0.715f - cos * 0.715f - sin * 0.715f, 0.072f - cos * 0.072f + sin * 0.928f, 0, 0,
                0.213f - cos * 0.213f + sin * 0.143f, 0.715f + cos * 0.285f + sin * 0.140f, 0.072f - cos * 0.072f - sin * 0.283f, 0, 0,
                0.213f - cos * 0.213f - sin * 0.787f, 0.715f - cos * 0.715f + sin * 0.715f, 0.072f + cos * 0.928f + sin * 0.072f, 0, 0,
                0, 0, 0, 1, 0});
    }

    // ── the glass stage: one scene, three layouts ─────────────────────────

    private final class Stage extends FrameLayout {

        int index;
        int mode = MODE_SINGLE;
        float stripX, gridY;
        float slideT = 1f;
        int slideDir;
        float inspectOffsetX;
        ValueAnimator slideAnim;

        Loupe loupe;

        float pressX, pressY, lastX, lastY;
        long lastT;
        boolean dragging, moved;
        float velocityX, velocityY;

        final OverScroller scroller;

        final RectF[] rects = new RectF[96];
        final float[] labelYs = new float[96];
        final boolean[] labelShown = new boolean[96];
        int rectCount;

        final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint shaderP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint blendP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint photoP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Matrix shaderMatrix = new Matrix();
        final RectF tmp = new RectF();
        final RectF tmp2 = new RectF();

        Shader glassGrain;
        Bitmap glassGrainBmp;
        Shader sheenShader;
        int shaderW = -1;
        int shaderH = -1;

        Stage(Context c) {
            super(c);
            setWillNotDraw(false);
            for (int i = 0; i < rects.length; ++i) rects[i] = new RectF();
            OverScroller s = null;
            try {
                s = new OverScroller(c);
            } catch (Throwable t) {
                DebugSink.text("lighttable", "overscroller: " + t);
            }
            scroller = s;
        }

        Library.Item currentItem() { return itemAt(index); }

        void ensureGlass() {
            if (glassGrain != null) return;
            final int n = 96;
            glassGrainBmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            final int[] px = new int[n * n];
            for (int i = 0; i < px.length; ++i) {
                final float v = 122f + (float) ((Math.sin(i * 12.9898) * 43758.5453) % 1.0) * 24f;
                final int g = Math.max(0, Math.min(255, Math.round(v)));
                px[i] = (11 << 24) | (g << 16) | (g << 8) | g;
            }
            glassGrainBmp.setPixels(px, 0, n, 0, 0, n, n);
            glassGrain = new BitmapShader(glassGrainBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }

        void centerOnActive() {
            final float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (mode == MODE_STRIP) {
                final float sw = stripItemW(w), gap = A.dp(14);
                final float max = stripMax(w);
                stripX = clamp(index * (sw + gap) + A.dp(22)
                        - (w - sw) * 0.5f, 0f, max);
            } else if (mode == MODE_GRID) {
                final float cw = gridCellW(w), ch = cw * 2f / 3f;
                final int rows = Math.max(1, (frames.size() + 2) / 3);
                final float contentH = rows * ch + (rows - 1) * A.dp(26) + A.dp(14);
                final float max = Math.max(0f, contentH - h + A.dp(8));
                final float rowY = (index / 3) * (ch + A.dp(26));
                gridY = clamp(rowY - (h - ch) * 0.5f, 0f, max);
            }
            invalidate();
        }

        void setMode(int m, boolean animate) {
            if (mode == m) return;
            mode = m;
            if (m == MODE_STRIP || m == MODE_GRID) centerOnActive();
            if (glBox != null) {
                // 精检 is the only page the physical light box renders; the
                // strip and the contact sheet keep the canvas scene.
                glBox.setActive(m == MODE_SINGLE);
                if (tweakWrap != null) {
                    tweakWrap.setVisibility(m == MODE_SINGLE ? VISIBLE : GONE);
                }
            }
            if (m == MODE_SINGLE) pushFilmRect();
            invalidate();
            if (loupeOn) { loupe.reposition(); loupe.invalidate(); }
        }

        void step(int dir) {
            if (frames.isEmpty()) return;
            index = (index + dir + frames.size()) % frames.size();
            slideDir = dir;
            if (glBox != null) glBox.setPhoto(bitmapFor(index));
            if (mode == MODE_SINGLE) slideInspect(dir);
            if (mode == MODE_STRIP) centerOnActive();
            syncChrome();
            upgradeActive();
            if (loupeOn) loupe.invalidate();
        }

        void select(int i) {
            if (i < 0 || i >= frames.size()) return;
            final int dir = i >= index ? 1 : -1;
            index = i;
            mode = MODE_SINGLE;
            if (glBox != null) glBox.setPhoto(bitmapFor(i));
            slideInspect(dir);
            syncChrome();
            upgradeActive();
            if (loupeOn) loupe.invalidate();
        }

        private void slideInspect(int dir) {
            if (slideAnim != null) slideAnim.cancel();
            inspectOffsetX = dir > 0 ? A.dp(24) : -A.dp(24);
            final float from = inspectOffsetX;
            slideAnim = ValueAnimator.ofFloat(0f, 1f);
            slideAnim.setDuration(210);
            slideAnim.setInterpolator(Archive.EASE);
            slideAnim.addUpdateListener(a -> {
                inspectOffsetX = from * (1f - (Float) a.getAnimatedValue());
                pushFilmRect();
                invalidate();
            });
            slideAnim.start();
        }

        // ── geometry ──────────────────────────────────────────────────────

        private float stripItemW(float w) { return Math.min(A.dp(220), w * 0.64f); }

        private float stripMax(float w) {
            final float sw = stripItemW(w), gap = A.dp(14);
            final float total = frames.size() * sw + Math.max(0, frames.size() - 1) * gap;
            return Math.max(0f, total - w + A.dp(44));
        }

        private float gridCellW(float w) {
            return (w - A.dp(16) * 2f - A.dp(12) * 2f) / 3f;
        }

        private float ratioOf(int i) {
            final Bitmap b = bitmapFor(i);
            if (b != null && b.getHeight() > 0) return b.getWidth() / (float) b.getHeight();
            final Library.Item it = itemAt(i);
            if (it != null && it.ratioW > 0 && it.ratioH > 0) return it.ratioW / (float) it.ratioH;
            return 1.5f;
        }

        private void ensureRects(float w, float h) {
            rectCount = 0;
            if (frames.isEmpty() || w <= 0 || h <= 0) return;
            if (mode == MODE_SINGLE) {
                final float maxW = w - A.dp(48);
                final float maxH = h - A.dp(46);
                float ar = ratioOf(index);
                if (ar < 0.08f || Float.isNaN(ar) || Float.isInfinite(ar)) ar = 1.5f;
                float iw = maxW;
                float ih = iw / ar;
                if (ih > maxH) {
                    ih = maxH;
                    iw = ih * ar;
                }
                final float cx = w * 0.5f + inspectOffsetX;
                final float cy = h * 0.5f;
                final RectF r = rects[0];
                r.set(cx - iw * 0.5f, cy - ih * 0.5f, cx + iw * 0.5f, cy + ih * 0.5f);
                labelShown[0] = false;
                rectCount = 1;
            } else if (mode == MODE_STRIP) {
                final float sw = stripItemW(w);
                final float sh = sw * 2f / 3f;
                final float gap = A.dp(14);
                final float sy = (h - sh) * 0.5f;
                stripX = clamp(stripX, 0f, stripMax(w));
                final float startX = A.dp(22) - stripX;
                final int n = Math.min(frames.size(), rects.length);
                for (int i = 0; i < n; ++i) {
                    final RectF r = rects[i];
                    r.set(startX + i * (sw + gap), sy,
                            startX + i * (sw + gap) + sw, sy + sh);
                    labelShown[i] = true;
                    labelYs[i] = sy + sh + A.dp(13);
                }
                rectCount = n;
            } else {
                final float padX = A.dp(16), gapX = A.dp(12), gapY = A.dp(26);
                final float cw = gridCellW(w);
                final float ch = cw * 2f / 3f;
                final int rows = Math.max(1, (frames.size() + 2) / 3);
                final float contentH = rows * ch + (rows - 1) * gapY + A.dp(14);
                final float max = Math.max(0f, contentH - h + A.dp(8));
                gridY = clamp(gridY, 0f, max);
                final float startY = contentH <= h
                        ? Math.max(A.dp(20), (h - contentH) * 0.5f - A.dp(4))
                        : A.dp(12) - gridY;
                final int n = Math.min(frames.size(), rects.length);
                for (int i = 0; i < n; ++i) {
                    final int col = i % 3, row = i / 3;
                    final float x = padX + col * (cw + gapX);
                    final float y = startY + row * (ch + gapY);
                    final RectF r = rects[i];
                    r.set(x, y, x + cw, y + ch);
                    labelShown[i] = true;
                    labelYs[i] = y + ch + A.dp(11);
                }
                rectCount = n;
            }
        }

        boolean activeImageRect(RectF out) {
            final float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || frames.isEmpty()) return false;
            ensureRects(w, h);
            if (rectCount <= 0) return false;
            if (mode == MODE_SINGLE) {
                out.set(rects[0]);
                return true;
            }
            for (int i = 0; i < rectCount; ++i) {
                if (i == index) { out.set(rects[i]); return true; }
            }
            out.set(rects[0]);
            return true;
        }

        private float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        // ── the unified optical scene (stage + loupe) ─────────────────────

        int diffuserColor() {
            final float lvl = clamp(opticalLevel, 0f, 1f);
            final int[] rgb = kelvinRGB();
            final int ur = A.dark ? 0x15 : 0xB5;
            final int ug = A.dark ? 0x16 : 0xB6;
            final int ub = A.dark ? 0x18 : 0xB2;
            final float p = (float) Math.pow(lvl, 0.72);
            final int r = Math.round(ur + (rgb[0] - ur) * p);
            final int g = Math.round(ug + (rgb[1] - ug) * p);
            final int b = Math.round(ub + (rgb[2] - ub) * p);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }

        void drawScene(Canvas c, float w, float h, boolean forLoupe) {
            final float lvl = clamp(opticalLevel, 0f, 1f);
            final int[] rgb = kelvinRGB();
            final int base = diffuserColor();

            fillP.setStyle(Paint.Style.FILL);
            fillP.setShader(null);
            fillP.setAlpha(255);
            fillP.setColor(base);
            c.drawRect(0, 0, w, h, fillP);

            if (!forLoupe) {
                // Gentle optical falloff only in the outer 12 dp near the gasket.
                final float fa = 0.08f + lvl * 0.05f;
                final int a0 = Math.round(fa * 255f);
                fillP.setShader(new LinearGradient(0, 0, 0, A.dp(12),
                        (a0 << 24), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, A.dp(12), fillP);
                fillP.setShader(new LinearGradient(0, h, 0, h - A.dp(12),
                        (a0 << 24), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, h - A.dp(12), w, h, fillP);
                fillP.setShader(new LinearGradient(0, 0, A.dp(12), 0,
                        (a0 << 24), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, A.dp(12), h, fillP);
                fillP.setShader(new LinearGradient(w, 0, w - A.dp(12), 0,
                        (a0 << 24), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(w - A.dp(12), 0, w, h, fillP);
                fillP.setShader(null);
            }

            ensureGlass();
            shaderP.setStyle(Paint.Style.FILL);
            shaderP.setAlpha(255);
            shaderP.setShader(glassGrain);
            c.drawRect(0, 0, w, h, shaderP);
            shaderP.setShader(null);
            shaderP.setAlpha(255);

            if (!forLoupe) {
                // The unlit frosted pane still catches a faint room reflection.
                final float unlit = Math.max(0f, 1f - lvl * 1.9f);
                if (unlit > 0.01f) {
                    fillP.setShader(new LinearGradient(0, 0, w, h,
                            new int[]{0x00FFFFFF, 0x00FFFFFF,
                                    0x29FFFFFF, 0x0AFFFFFF, 0x00FFFFFF},
                            new float[]{0.18f, 0.30f, 0.45f, 0.54f, 0.76f},
                            Shader.TileMode.CLAMP));
                    fillP.setAlpha(Math.round(unlit * 255f));
                    c.drawRect(0, 0, w, h, fillP);
                    fillP.setAlpha(255);
                    fillP.setShader(null);
                }

                // Bright 1.5 dp internal reflection right inside the gasket.
                if (lvl > 0.03f) {
                    strokeP.setStyle(Paint.Style.STROKE);
                    strokeP.setStrokeWidth(A.dp(1.5f));
                    strokeP.setColor(Archive.alpha(
                            Color.rgb(rgb[0], rgb[1], rgb[2]), lvl * 0.82f));
                    c.drawRect(A.dp(0.75f), A.dp(0.75f),
                            w - A.dp(0.75f), h - A.dp(0.75f), strokeP);
                    strokeP.setStyle(Paint.Style.FILL);
                }
            }

            ensureRects(w, h);

            final float bloomA = (float) Math.pow(lvl, 1.6f) * 0.45f;
            final float sheenA = Math.max(0f, 1f - lvl * 1.65f) * 0.30f;
            final int labelCol = lvl > 0.35f ? 0xFF2C2E32
                    : (A.dark ? 0xFFC8CAD0 : 0xFF3C3E42);
            final int dotOff = lvl > 0.35f ? 0x3D282A2E : 0x61B4B6BC;

            for (int i = 0; i < rectCount; ++i) {
                final RectF r = rects[i];
                final int idx = (mode == MODE_SINGLE) ? index : i;
                if (idx < 0 || idx >= frames.size()) continue;
                final Bitmap b = bitmapFor(idx);
                if (b == null) continue;

                // A. Kelvin diffraction bleed around the bare edge.
                if (lvl > 0.04f) {
                    for (int k = 3; k >= 1; --k) {
                        final float e = A.dp(k * 1.4f);
                        fillP.setStyle(Paint.Style.FILL);
                        fillP.setShader(null);
                        fillP.setColor(Archive.alpha(
                                Color.rgb(rgb[0], rgb[1], rgb[2]), lvl * 0.085f));
                        c.drawRect(r.left - e, r.top - e, r.right + e, r.bottom + e, fillP);
                    }
                }

                c.save();
                c.clipRect(r);
                drawPhoto(c, b, r);
                if (bloomEnabled && !neg && bloomA > 0.01f) {
                    final Bitmap bl = bloomFor(idx);
                    if (bl != null) {
                        blendP.setStyle(Paint.Style.FILL);
                        blendP.setShader(null);
                        blendP.setAlpha(Math.round(bloomA * 255f));
                        blendP.setXfermode(SCREEN);
                        blendP.setFilterBitmap(true);
                        c.drawBitmap(bl, null, r, blendP);
                        blendP.setXfermode(null);
                        blendP.setAlpha(255);
                    }
                }
                if (sheenA > 0.01f) drawSheen(c, r, sheenA);
                c.restore();

                // C. The only frame edge: a 0.5 dp contact hairline.
                strokeP.setStyle(Paint.Style.STROKE);
                strokeP.setStrokeWidth(Math.max(1f, A.dp(0.5f)));
                strokeP.setColor(lvl > 0.25f ? 0x33000000 : 0x6B000000);
                c.drawRect(r.left + 0.25f, r.top + 0.25f,
                        r.right - 0.25f, r.bottom - 0.25f, strokeP);
                strokeP.setStyle(Paint.Style.FILL);

                if (labelShown[i]) {
                    final float ly = labelYs[i];
                    A.drawText(c, frameCode(idx), r.left, ly + sp(3.4f),
                            sp(9.5f), A.monoM, labelCol);
                    final boolean on = isPicked(itemAt(idx));
                    fillP.setStyle(Paint.Style.FILL);
                    fillP.setShader(null);
                    fillP.setColor(on ? A.accent : dotOff);
                    c.drawRect(r.right - A.dp(6), ly - A.dp(3),
                            r.right, ly + A.dp(3), fillP);
                }
            }
        }

        private void drawPhoto(Canvas c, Bitmap b, RectF box) {
            final float s = Math.max(box.width() / b.getWidth(), box.height() / b.getHeight());
            final float dw = b.getWidth() * s, dh = b.getHeight() * s;
            tmp.set(box.centerX() - dw * 0.5f, box.centerY() - dh * 0.5f,
                    box.centerX() + dw * 0.5f, box.centerY() + dh * 0.5f);
            final Paint p = filteredPaint();
            p.setAlpha(255);
            p.setFilterBitmap(true);
            c.drawBitmap(b, null, tmp, p);
        }

        private void drawSheen(Canvas c, RectF r, float a) {
            if (sheenShader == null) {
                sheenShader = new LinearGradient(0f, 0f, 1f, 0.707f,
                        new int[]{0x00FFFFFF, 0x00FFFFFF, 0xA8FFFFFF,
                                0x33FFFFFF, 0x00FFFFFF},
                        new float[]{0.20f, 0.36f, 0.48f, 0.56f, 0.74f},
                        Shader.TileMode.CLAMP);
            }
            shaderMatrix.setScale(r.width(), r.height());
            shaderMatrix.postTranslate(r.left, r.top);
            sheenShader.setLocalMatrix(shaderMatrix);
            shaderP.setStyle(Paint.Style.FILL);
            shaderP.setShader(sheenShader);
            shaderP.setAlpha(Math.round(a * 255f));
            c.drawRect(r, shaderP);
            shaderP.setShader(null);
            shaderP.setAlpha(255);
        }

        // ── the highlight bloom bitmap, built once per source ─────────────

        private Bitmap bloomFor(int i) {
            final Bitmap src = bitmapFor(i);
            if (src == null) return null;
            if (i < bloomSrc.size() && bloomSrc.get(i) == src) return blooms.get(i);
            final Bitmap b = buildBloom(src);
            if (i < blooms.size()) {
                blooms.set(i, b);
                bloomSrc.set(i, src);
            }
            return b;
        }

        private Bitmap buildBloom(Bitmap src) {
            final int bw = 160, bh = 106;
            Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas bc = new Canvas(b);
            final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            final ColorMatrix cm = new ColorMatrix(new float[]{
                    2.183f, 0, 0, 0, -127.9f,
                    0, 2.183f, 0, 0, -127.9f,
                    0, 0, 2.183f, 0, -127.9f,
                    0, 0, 0, 1, 0});
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            final float s = Math.max(bw / (float) src.getWidth(), bh / (float) src.getHeight());
            final float dw = src.getWidth() * s, dh = src.getHeight() * s;
            tmp2.set((bw - dw) * 0.5f, (bh - dh) * 0.5f,
                    (bw + dw) * 0.5f, (bh + dh) * 0.5f);
            bc.drawBitmap(src, null, tmp2, p);
            p.setColorFilter(null);

            final int[] px = new int[bw * bh];
            b.getPixels(px, 0, bw, 0, 0, bw, bh);
            final int[] tmpPx = new int[bw * bh];
            blurPass(px, tmpPx, bw, bh, 5);
            blurPass(tmpPx, px, bw, bh, 4);
            b.setPixels(px, 0, bw, 0, 0, bw, bh);
            return b;
        }

        @Override protected void onDraw(Canvas c) {
            if (getWidth() <= 0 || getHeight() <= 0) return;
            // 精检 is drawn by the GLES pipeline; the canvas scene survives for
            // the strip, the contact sheet, and any device without an EGL2
            // surface (the fallback keeps the old glass, not a black hole).
            if (mode == MODE_SINGLE && glBox != null && glBox.isLive()) return;
            drawScene(c, getWidth(), getHeight(), false);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (loupe != null) loupe.reposition();
            if (mode == MODE_SINGLE) {
                pushFilmRect();
                if (glBox != null && glBox.isLive() && loupeOn) loupe.invalidate();
            }
        }

        /** Hand the sheet rectangle to the GL pipeline, in view pixels. */
        void pushFilmRect() {
            if (glBox == null) return;
            final float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || frames.isEmpty()) return;
            ensureRects(w, h);
            final RectF r = rects[0];
            glBox.setFilmRect(r.left, r.top, r.right, r.bottom);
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
                    if (mode == MODE_SINGLE && glBox != null) {
                        glBox.setTilt(clamp(e.getX() / Math.max(1f, getWidth()) * 2f - 1f, -1f, 1f),
                                clamp(1f - e.getY() / Math.max(1f, getHeight()) * 2f, -1f, 1f), true);
                    }
                    if (dragging) {
                        if (mode == MODE_STRIP) {
                            stripX = clamp(stripX - dx, 0f, stripMax(getWidth()));
                        } else if (mode == MODE_GRID) {
                            final float cw = gridCellW(getWidth());
                            final float ch = cw * 2f / 3f;
                            final int rows = Math.max(1, (frames.size() + 2) / 3);
                            final float contentH = rows * ch + (rows - 1) * A.dp(26) + A.dp(14);
                            final float max = Math.max(0f, contentH - getHeight() + A.dp(8));
                            gridY = clamp(gridY - dy, 0f, max);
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
                    if (glBox != null) glBox.setTilt(0f, 0f, false);
                    final float dxTotal = e.getX() - pressX;
                    final float dyTotal = e.getY() - pressY;
                    if (!dragging) {
                        tap(e.getX(), e.getY());
                        return true;
                    }
                    if (mode == MODE_STRIP) {
                        final int maxX = (int) stripMax(getWidth());
                        if (scroller != null) {
                            scroller.fling(Math.round(stripX), 0, Math.round(-velocityX), 0,
                                    0, Math.max(0, maxX), 0, 0);
                            postOnAnimation(this::tick);
                        }
                    } else if (mode == MODE_GRID) {
                        final float cw = gridCellW(getWidth());
                        final float ch = cw * 2f / 3f;
                        final int rows = Math.max(1, (frames.size() + 2) / 3);
                        final float contentH = rows * ch + (rows - 1) * A.dp(26) + A.dp(14);
                        final int maxY = (int) Math.max(0f, contentH - getHeight() + A.dp(8));
                        if (scroller != null) {
                            scroller.fling(0, Math.round(gridY), 0, Math.round(-velocityY),
                                    0, 0, 0, Math.max(0, maxY));
                            postOnAnimation(this::tick);
                        }
                    } else if (Math.abs(dxTotal) > A.dp(36) && Math.abs(dxTotal) > Math.abs(dyTotal)) {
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
            ensureRects(getWidth(), getHeight());
            if (mode == MODE_SINGLE) {
                if (x < getWidth() * 0.16f) step(-1);
                else if (x > getWidth() * 0.84f) step(1);
                return;
            }
            for (int i = 0; i < rectCount; ++i) {
                final RectF r = rects[i];
                if (labelShown[i]
                        && x >= r.right - A.dp(18) && x <= r.right + A.dp(6)
                        && Math.abs(y - labelYs[i]) <= A.dp(12)) {
                    final Library.Item it = itemAt(i);
                    if (it != null) {
                        togglePick(it);
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        syncChrome();
                        say(isPicked(it) ? "已选片 · " + frameCode(i)
                                : "已取消选片 · " + frameCode(i));
                    }
                    return;
                }
                if (y >= r.top && y <= r.bottom && x >= r.left && x <= r.right) {
                    select(i);
                    return;
                }
            }
        }
    }

    // ── the continuous-space optical loupe ────────────────────────────────

    private final class Loupe extends View {

        private static final int HIT_NONE = 0, HIT_DRAG = 1, HIT_RESIZE = 2,
                HIT_CLOSE = 3, HIT_ZOOM = 4, HIT_SIZE = 5;

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path clip = new Path();
        final Path band = new Path();
        final RectF oval = new RectF();
        final RectF tmp = new RectF();
        final Path arc = new Path();
        final PathMeasure measure = new PathMeasure();

        Shader barrel;
        float shaderD = -1f;

        int downKind = HIT_NONE;
        int pendingZoom = 5;
        int pendingSize = 0;
        float downX, downY, startLX, startLY;
        float zoomAtDown;

        final Map<Integer, float[]> pointers = new HashMap<>();
        float pinchD0, pinchDist0;

        Loupe(Context c) {
            super(c);
            setWillNotDraw(false);
            setClickable(true);
            setContentDescription(Lang.t("光学放大镜"));
        }

        /**
         * The loupe covers the whole panel so its centre lives in the stage's
         * own coordinates. **A moving view cannot host a drag**: when the
         * barrel jumps to the finger, every subsequent {@code getX()} is
         * measured from a new origin, the delta feeds back on itself and the
         * barrel shakes. A stationary full-panel overlay keeps finger and
         * barrel 1:1.
         */
        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(MeasureSpec.getSize(wSpec), MeasureSpec.getSize(hSpec));
        }

        void reposition() {
            if (stage == null) return;
            final int sw = stage.getWidth(), sh = stage.getHeight();
            if (sw <= 0 || sh <= 0) return;
            loupeX = clamp(loupeX, A.dp(40), sw - A.dp(40));
            loupeY = clamp(loupeY, A.dp(40), sh - A.dp(40));
            invalidate();
        }

        void anchor() {
            if (stage == null || stage.getWidth() <= 0) return;
            final RectF r = new RectF();
            if (stage.activeImageRect(r)) {
                loupeX = r.left + r.width() * 0.52f;
                loupeY = r.top + r.height() * 0.46f;
            } else {
                loupeX = stage.getWidth() * 0.5f;
                loupeY = stage.getHeight() * 0.48f;
            }
            reposition();
        }

        void appear() {
            anchor();
            animate().cancel();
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

        void setDiameter(float dp) {
            final int next = Math.round(clamp(dp, 124f, 252f));
            if (next == loupeDiameter) return;
            loupeDiameter = next;
            reposition();
            invalidate();
            syncChrome();
        }

        // ── geometry ──────────────────────────────────────────────────────

        private float cx() { return loupeX; }

        private float cy() { return loupeY; }

        private float radius() { return A.dp(loupeDiameter) * 0.5f; }

        private Path bandPath(float cx, float cy, float rIn, float rOut,
                              float a1, float a2) {
            band.reset();
            final float sweep = a2 - a1;
            oval.set(cx - rOut, cy - rOut, cx + rOut, cy + rOut);
            band.arcTo(oval, a1, sweep, true);
            final double ra2 = Math.toRadians(a2), ra1 = Math.toRadians(a1);
            band.lineTo(cx + rIn * (float) Math.cos(ra2), cy + rIn * (float) Math.sin(ra2));
            oval.set(cx - rIn, cy - rIn, cx + rIn, cy + rIn);
            band.arcTo(oval, a2, -sweep, false);
            band.close();
            return band;
        }

        private void centerText(Canvas c, String s, float x, float y, float size,
                                Typeface face, int color) {
            A.drawEm(c, s, x, y + size * 0.36f, size, face, color, 0.04f, 1);
        }

        private float closeCx() {
            return cx() + (radius() + A.dp(12.5f)) * 0.7431f;
        }

        private float closeCy() {
            return cy() + (radius() + A.dp(12.5f)) * -0.6691f;
        }

        // ── painting ──────────────────────────────────────────────────────

        @Override protected void onDraw(Canvas c) {
            final float cx = loupeX, cy = loupeY;
            final float R = radius();
            final float vr = R - A.dp(6);

            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setAlpha(255);
            for (int i = 3; i >= 1; --i) {
                p.setColor(0x0E000000);
                c.drawCircle(cx, cy + A.dp(i * 2.2f), R - A.dp(2f), p);
            }

            drawHandle(c, cx, cy, R);

            if (barrel == null || shaderD != R) {
                barrel = new LinearGradient(cx - R, cy - R, cx + R, cy + R,
                        new int[]{0xFF3E4048, 0xFF15161A, 0xFF090A0C, 0xFF2D2F36},
                        new float[]{0f, 0.44f, 0.76f, 1f}, Shader.TileMode.CLAMP);
                shaderD = R;
            }
            final boolean glGlass = glGlassUp();
            p.setAlpha(255);
            p.setShader(barrel);
            if (glGlass) {
                // An annulus: the shader composite draws the glass beneath,
                // so the barrel must not paint over the aperture.
                band.reset();
                band.addCircle(cx, cy, R, Path.Direction.CW);
                band.addCircle(cx, cy, vr, Path.Direction.CCW);
                c.drawPath(band, p);
            } else {
                c.drawCircle(cx, cy, R, p);
            }
            p.setShader(null);
            p.setAlpha(255);

            c.save();
            clip.reset();
            clip.addCircle(cx, cy, vr, Path.Direction.CW);
            c.clipPath(clip);

            if (glGlassUp()) {
                // The composite pass renders the glass in stage coordinates
                // (spherical refraction, lateral CA, rim, catch light, shadow);
                // the canvas keeps the collar and the reading on top of it.
                pushGlOptics();
            } else if (stage != null && stage.getWidth() > 0) {
                c.save();
                c.translate(cx, cy);
                c.scale(ZOOMS[zoomIdx], ZOOMS[zoomIdx]);
                c.translate(-loupeX, -loupeY);
                stage.drawScene(c, stage.getWidth(), stage.getHeight(), true);
                c.restore();
            } else {
                p.setColor(A.dark ? 0xFF151618 : 0xFFB5B6B2);
                c.drawCircle(cx, cy, vr, p);
            }

            if (vignetteEnabled) {
                // A 4 dp ring hugging the barrel wall: impossible to tint the
                // picture body, by construction.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(A.dp(4f));
                p.setShader(null);
                p.setColor(0x29000000);
                c.drawCircle(cx, cy, vr - A.dp(2f), p);
                p.setStyle(Paint.Style.FILL);
            }

            // A 1.5 dp anti-reflective shimmer, only against the inner wall.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(A.dp(1.5f));
            p.setColor(0x0FFFFFFF);
            c.drawCircle(cx, cy, vr - A.dp(0.75f), p);
            p.setStyle(Paint.Style.FILL);

            t.setStyle(Paint.Style.STROKE);
            t.setStrokeWidth(Math.max(1f, A.dp(1)));
            t.setColor(0x14FFFFFF);
            c.drawLine(cx - vr * 0.30f, cy, cx + vr * 0.30f, cy, t);
            c.drawLine(cx, cy - vr * 0.30f, cx, cy + vr * 0.30f, t);
            c.restore();

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x24FFFFFF);
            c.drawCircle(cx, cy, vr + A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            // The engraving on the barrel's top arc.
            arc.reset();
            final float er = R - A.dp(3.2f);
            oval.set(cx - er, cy - er, cx + er, cy + er);
            arc.addArc(oval, 225f, 90f);
            measure.setPath(arc, false);
            final float len = measure.getLength();
            final float tw = A.measure("Ø" + loupeDiameter, sp(6f), A.monoM);
            t.setStyle(Paint.Style.FILL);
            t.setAlpha(255);
            t.setColor(0xADDEE0E6);
            t.setTypeface(A.monoM);
            t.setTextSize(sp(6f));
            t.setLetterSpacing(0.23f);
            c.drawTextOnPath("Ø" + loupeDiameter, arc,
                    Math.max(0f, (len - tw) * 0.5f), A.dp(1.6f), t);
            t.setLetterSpacing(0f);
            t.setTypeface(null);

            drawCollar(c, cx, cy, R);
        }

        private void drawHandle(Canvas c, float cx, float cy, float R) {
            p.setAlpha(255);
            c.save();
            c.rotate(40f, cx, cy);

            // lug
            final float lugL = cx + R - A.dp(8);
            if (lugShader == null) {
                lugShader = new LinearGradient(0, cy - A.dp(8), 0, cy + A.dp(8),
                        0xFF3A3C44, 0xFF0B0C0E, Shader.TileMode.CLAMP);
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(lugShader);
            p.setAlpha(255);
            c.drawRect(lugL, cy - A.dp(8), lugL + A.dp(16), cy + A.dp(8), p);
            p.setShader(null);

            // knurled grip
            final float gl = cx + R + A.dp(2);
            final float gt = cy - A.dp(11);
            final float gr = gl + A.dp(68);
            final float gb = cy + A.dp(11);
            tmp.set(gl, gt, gr, gb);
            p.setStyle(Paint.Style.FILL);
            p.setShader(gripShader(gl, gt, gb));
            c.drawRoundRect(tmp, A.dp(8), A.dp(8), p);
            p.setShader(null);

            // the 1.5 dp / 2.5 dp repeating knurl
            p.setColor(0x1CFFFFFF);
            for (float x = gl + A.dp(5); x < gr - A.dp(3); x += A.dp(4f)) {
                c.drawRect(x, gt + A.dp(3), x + A.dp(1.4f), gb - A.dp(3), p);
            }
            p.setColor(0x5C000000);
            for (float x = gl + A.dp(6.6f); x < gr - A.dp(3); x += A.dp(4f)) {
                c.drawRect(x, gt + A.dp(3), x + A.dp(1.0f), gb - A.dp(3), p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x1FFFFFFF);
            c.drawRoundRect(tmp, A.dp(8), A.dp(8), p);
            p.setStyle(Paint.Style.FILL);
            c.restore();
        }

        Shader lugShader, gripShader;

        private Shader gripShader(float l, float t, float b) {
            if (gripShader == null) {
                gripShader = new LinearGradient(0, t, 0, b,
                        new int[]{0xFF42454E, 0xFF1F2126, 0xFF101114, 0xFF282A30},
                        new float[]{0f, 0.38f, 0.78f, 1f}, Shader.TileMode.CLAMP);
            }
            return gripShader;
        }

        private void drawCollar(Canvas c, float cx, float cy, float R) {
            final float rIn = R + A.dp(1.5f);
            final float rOut = R + A.dp(25.5f);
            final float rMid = (rIn + rOut) * 0.5f;

            // 3× / 5× / 8×
            final float[][] zooms = {{148f, 170.6f}, {170.6f, 193.3f}, {193.3f, 216f}};
            for (int i = 0; i < 3; ++i) {
                final float a1 = zooms[i][0], a2 = zooms[i][1];
                final boolean on = zoomIdx == i;
                bandPath(cx, cy, rIn, rOut, a1, a2);
                p.setStyle(Paint.Style.FILL);
                p.setShader(null);
                p.setAlpha(255);
                p.setColor(0x4D000000);
                c.save();
                c.translate(0, A.dp(2f));
                c.drawPath(band, p);
                c.restore();
                p.setColor(on ? A.accent : 0xFF18191D);
                c.drawPath(band, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, A.dp(0.9f)));
                p.setColor(0x29FFFFFF);
                c.drawPath(band, p);
                p.setStyle(Paint.Style.FILL);
                final double mid = Math.toRadians((a1 + a2) * 0.5);
                centerText(c, ZOOMS[i] + "×",
                        cx + rMid * (float) Math.cos(mid),
                        cy + rMid * (float) Math.sin(mid),
                        sp(10f), A.monoM, on ? 0xFFFFFFFF : 0xFFC8CAD2);
            }

            // − / ⤢ / +
            final float[][] sizes = {{232f, 252f}, {252f, 274f}, {274f, 294f}};
            final String[] glyphs = {"−", "⤢", "+"};
            for (int i = 0; i < 3; ++i) {
                final float a1 = sizes[i][0], a2 = sizes[i][1];
                bandPath(cx, cy, rIn, rOut, a1, a2);
                p.setStyle(Paint.Style.FILL);
                p.setShader(null);
                p.setAlpha(255);
                p.setColor(0x4D000000);
                c.save();
                c.translate(0, A.dp(2f));
                c.drawPath(band, p);
                c.restore();
                p.setColor(i == 1 ? 0xFF24262C : 0xFF18191D);
                c.drawPath(band, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, A.dp(0.9f)));
                p.setColor(i == 1 ? 0x38FFFFFF : 0x29FFFFFF);
                c.drawPath(band, p);
                p.setStyle(Paint.Style.FILL);
                final double mid = Math.toRadians((a1 + a2) * 0.5);
                centerText(c, glyphs[i],
                        cx + rMid * (float) Math.cos(mid),
                        cy + rMid * (float) Math.sin(mid),
                        sp(i == 1 ? 11f : 12f), A.han, 0xFFE6E7EC);
            }

            // Flush close key at 4:30 above the handle.
            final float kx = closeCx(), ky = closeCy();
            p.setColor(0x4D000000);
            c.drawCircle(kx, ky + A.dp(2f), A.dp(12.5f), p);
            p.setColor(0xFF18191D);
            c.drawCircle(kx, ky, A.dp(12.5f), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x38FFFFFF);
            c.drawCircle(kx, ky, A.dp(12.5f), p);
            p.setStrokeWidth(A.dp(1.5f));
            p.setStrokeCap(Paint.Cap.SQUARE);
            p.setColor(0xFFE8E9EE);
            c.drawLine(kx - A.dp(4.3f), ky - A.dp(4.3f),
                    kx + A.dp(4.3f), ky + A.dp(4.3f), p);
            c.drawLine(kx + A.dp(4.3f), ky - A.dp(4.3f),
                    kx - A.dp(4.3f), ky + A.dp(4.3f), p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
        }

        // ── touch ────────────────────────────────────────────────────────

        private int hitTest(float x, float y) {
            final float cx = cx(), cy = cy();
            final float R = radius();
            final float dx = x - cx, dy = y - cy;
            final float r = (float) Math.hypot(dx, dy);

            if (Math.hypot(x - closeCx(), y - closeCy()) <= A.dp(13.5f)) return HIT_CLOSE;

            if (r <= R + A.dp(1f)) return HIT_DRAG;

            float ang = (float) Math.toDegrees(Math.atan2(dy, dx));
            if (ang < 0f) ang += 360f;
            if (r >= R + A.dp(1f) && r <= R + A.dp(27f)) {
                if (ang >= 146f && ang <= 218f) {
                    pendingZoom = ang < 170.6f ? 3 : ang < 193.3f ? 5 : 8;
                    return HIT_ZOOM;
                }
                if (ang >= 230f && ang <= 296f) {
                    pendingSize = ang < 252f ? -24 : ang < 274f ? 0 : 24;
                    return pendingSize == 0 ? HIT_RESIZE : HIT_SIZE;
                }
            }

            // The 4:15 knurled handle, tested in its rotated frame.
            final double rad = Math.toRadians(-40f);
            final float rx = (float) (dx * Math.cos(rad) - dy * Math.sin(rad));
            final float ry = (float) (dx * Math.sin(rad) + dy * Math.cos(rad));
            if (rx >= R - A.dp(8f) && rx <= R + A.dp(70f)
                    && Math.abs(ry) <= A.dp(11f)) return HIT_DRAG;

            return HIT_NONE;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            final float x = e.getX(), y = e.getY();
            final float cx = cx(), cy = cy();

            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    final int hit = hitTest(x, y);
                    if (hit == HIT_NONE) return false;
                    downKind = hit;
                    downX = x;
                    downY = y;
                    startLX = loupeX;
                    startLY = loupeY;
                    pointers.clear();
                    pointers.put(e.getPointerId(0), new float[]{x, y});
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    pointers.put(e.getPointerId(e.getActionIndex()),
                            new float[]{e.getX(e.getActionIndex()), e.getY(e.getActionIndex())});
                    if (pointers.size() == 2) {
                        final float[] a = pointerAt(0), b = pointerAt(1);
                        pinchDist0 = (float) Math.hypot(a[0] - b[0], a[1] - b[1]);
                        pinchD0 = loupeDiameter;
                        downKind = HIT_NONE;
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (pointers.containsKey(e.getPointerId(0))) {
                        pointers.put(e.getPointerId(0), new float[]{e.getX(), e.getY()});
                    }
                    if (e.getPointerCount() >= 2) {
                        final float[] a = pointerAt(0), b = pointerAt(1);
                        if (a != null && b != null) {
                            final float dist = (float) Math.hypot(a[0] - b[0], a[1] - b[1]);
                            if (pinchDist0 > 0f) {
                                setDiameter(pinchD0 + (dist - pinchDist0) / density * 0.9f);
                            }
                        }
                        return true;
                    }
                    if (downKind == HIT_DRAG) {
                        loupeX = startLX + (x - downX);
                        loupeY = startLY + (y - downY);
                        reposition();
                        invalidate();
                    } else if (downKind == HIT_RESIZE) {
                        final float dist = (float) Math.hypot(x - cx, y - cy);
                        setDiameter((dist - A.dp(13f)) / density * 2f);
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    pointers.remove(e.getPointerId(e.getActionIndex()));
                    if (pointers.size() < 2) pinchDist0 = 0f;
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    final boolean tap = Math.hypot(x - downX, y - downY) < A.dp(9f);
                    if (tap && downKind == HIT_CLOSE) {
                        hideLoupe();
                    } else if (tap && downKind == HIT_ZOOM) {
                        for (int i = 0; i < ZOOMS.length; ++i) {
                            if (ZOOMS[i] == pendingZoom) zoomIdx = i;
                        }
                        invalidate();
                        syncChrome();
                    } else if (tap && downKind == HIT_SIZE && pendingSize != 0) {
                        setDiameter(loupeDiameter + pendingSize);
                    }
                    pointers.clear();
                    pinchDist0 = 0f;
                    downKind = HIT_NONE;
                    return true;
                }
            }
            return true;
        }

        private float[] pointerAt(int i) {
            int n = 0;
            for (float[] v : pointers.values()) {
                if (n == i) return v;
                ++n;
            }
            return null;
        }
    }

    // ── hardware: the machined power switch ───────────────────────────────

    private final class PowerSwitchView extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        PowerSwitchView(Context c) {
            super(c);
            setClickable(true);
            setFocusable(true);
            setContentDescription(Lang.t("灯箱电源开关"));
            setOnClickListener(v -> togglePower());
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setAlpha(255);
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

            final float lx = A.dp(9f), ly = h * 0.5f;
            if (powerOn) {
                p.setColor(0x3DFF9F2E);
                c.drawCircle(lx, ly, A.dp(6.5f), p);
                p.setColor(0xFFFF9F2E);
                c.drawCircle(lx, ly, A.dp(2.5f), p);
                p.setColor(0xFFFFF5D6);
                c.drawCircle(lx, ly, A.dp(1.1f), p);
            } else {
                p.setColor(0x5978787C);
                c.drawCircle(lx, ly, A.dp(2.5f), p);
            }

            final float tx = A.dp(2f) + (powerOn ? A.dp(26f) : 0f);
            final float ty = (h - A.dp(22f)) * 0.5f;
            p.setShader(new LinearGradient(0f, ty, 0f, ty + A.dp(22f),
                    switchCapTop(), switchCapBottom(), Shader.TileMode.CLAMP));
            c.drawRect(tx, ty, tx + A.dp(26f), ty + A.dp(22f), p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(0x1F000000);
            c.drawRect(tx + A.dp(0.5f), ty + A.dp(0.5f),
                    tx + A.dp(26f) - A.dp(0.5f), ty + A.dp(22f) - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(switchRidge());
            for (int i = 0; i < 3; ++i) {
                final float rx = tx + A.dp(10.2f + i * 3.2f);
                c.drawRect(rx, ty + A.dp(6.5f), rx + A.dp(1f), ty + A.dp(15.5f), p);
            }
        }
    }

    // ── hardware: continuous blackbody strip ─────────────────────────────

    private final class KelvinSliderView extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        LinearGradient track;
        int trackW = -1;
        boolean dragging;
        boolean inSnap;

        KelvinSliderView(Context c) {
            super(c);
            setContentDescription(Lang.t("灯箱色温"));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w != trackW) {
                trackW = w;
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
            p.setAlpha(255);
            p.setShader(track);
            c.drawRect(0f, cy - A.dp(3f), w, cy + A.dp(3f), p);
            p.setShader(null);

            p.setColor(A.dark ? 0x22000000 : 0x1F000000);
            c.drawRect(0f, cy + A.dp(3f), w, cy + A.dp(4f), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(A.dark ? 0x14000000 : 0x14000000);
            c.drawRect(0.5f, cy - A.dp(3f) + 0.5f, w - 0.5f, cy + A.dp(3f) - 0.5f, p);
            p.setStyle(Paint.Style.FILL);

            final float pct = (kelvin - 2800f) / 4700f;
            final float tx = pct * w;
            p.setColor(thumbBg());
            final float half = A.dp(11f) * (dragging ? 1.04f : 1f);
            c.drawRect(tx - A.dp(5f), cy - half, tx + A.dp(5f), cy + half, p);
            p.setColor(thumbLine());
            c.drawRect(tx - A.dp(0.65f), cy - A.dp(5.5f),
                    tx + A.dp(0.65f), cy + A.dp(5.5f), p);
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

    // ── hardware: the Braun / Leica rotary brightness knob ────────────────

    private final class KnobView extends View {

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF arcRect = new RectF();
        LinearGradient capGrad;
        int capKey = -1;

        boolean dragging;
        boolean moved;
        float downX, downY, startX, startY;
        int startValue;
        long lastTap;

        KnobView(Context c) {
            super(c);
            setContentDescription(Lang.t("灯箱亮度旋钮"));
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            final float cx = w * 0.5f, cy = h * 0.5f;
            final float radius = Math.min(cx, cy) - A.dp(2.5f);

            arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
            p.setStyle(Paint.Style.STROKE);
            p.setShader(null);
            p.setAlpha(255);
            p.setStrokeWidth(A.dp(2f));
            p.setColor(A.dark ? 0xFF26262A : 0xFFE1E1DA);
            c.drawArc(arcRect, 135f, 270f, false, p);

            final int[] rgb = kelvinRGB();
            final int active = A.dark && powerOn && brightness > 0
                    ? Color.rgb(rgb[0], rgb[1], rgb[2]) : A.accent;
            p.setStrokeWidth(A.dp(2.2f));
            p.setColor(active);
            p.setAlpha((int) ((powerOn && brightness > 0 ? 0.48f + clamp(opticalLevel, 0f, 1f) * 0.52f : 0.35f) * 255f));
            c.drawArc(arcRect, 135f, 270f * (brightness / 100f), false, p);
            p.setAlpha(255);

            // Knurled ring.
            p.setStyle(Paint.Style.FILL);
            p.setColor(knobRingBg());
            c.drawCircle(cx, cy, A.dp(16f), p);

            p.setColor(A.dark ? 0x47FFFFFF : 0x47808084);
            for (int i = 0; i < 36; ++i) {
                final double a = Math.toRadians(i * 10);
                final float x1 = cx + (float) Math.cos(a) * A.dp(13.6f);
                final float y1 = cy + (float) Math.sin(a) * A.dp(13.6f);
                final float x2 = cx + (float) Math.cos(a) * A.dp(15.6f);
                final float y2 = cy + (float) Math.sin(a) * A.dp(15.6f);
                p.setStrokeWidth(A.dp(1.2f));
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(x1, y1, x2, y2, p);
            }
            p.setStyle(Paint.Style.FILL);

            if (capGrad == null || capKey != (A.dark ? 1 : 0)) {
                capGrad = new LinearGradient(cx - A.dp(12f), cy - A.dp(12f),
                        cx + A.dp(12f), cy + A.dp(12f),
                        knobCapA(), knobCapB(), Shader.TileMode.CLAMP);
                capKey = A.dark ? 1 : 0;
            }
            p.setShader(capGrad);
            c.drawCircle(cx, cy, A.dp(13.5f), p);
            p.setShader(null);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(0.6f)));
            p.setColor(A.dark ? 0x26000000 : 0x1F000000);
            c.drawCircle(cx, cy, A.dp(13.5f), p);
            p.setStyle(Paint.Style.FILL);

            final float angle = -135f + (brightness / 100f) * 270f;
            c.save();
            c.rotate(angle, cx, cy);
            p.setColor(knobPointer());
            c.drawRect(cx - A.dp(0.9f), cy - A.dp(11.6f),
                    cx + A.dp(0.9f), cy - A.dp(5.2f), p);
            c.restore();
        }

        private void setBrightnessFromTouch(float value) {
            setBrightness(Math.round(value), true);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            final float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    final long now = System.currentTimeMillis();
                    if (now - lastTap < 280) {
                        lastTap = 0;
                        powerOn = true;
                        brightness = 85;
                        if (ramp != null) { ramp.cancel(); ramp = null; }
                        rampTo(0.85f, 220);
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        say("亮度已复位 · 85%");
                        invalidate();
                        return true;
                    }
                    lastTap = now;
                    dragging = true;
                    moved = false;
                    downX = startX = x;
                    downY = startY = y;
                    startValue = brightness;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!dragging) return true;
                    final float dx = x - startX, dy = y - startY;
                    if (Math.abs(dx) > A.dp(4) || Math.abs(dy) > A.dp(4)) moved = true;
                    setBrightnessFromTouch(startValue + (startY - y) * 0.72f + (x - startX) * 0.35f);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }

    // ── the frame-number scrubber ─────────────────────────────────────────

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

        private float step() { return A.dp(32f); }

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
            final float base = getHeight() * 0.5f + sp(3.8f);
            for (int i = 0; i < n; ++i) {
                final float x = startX + i * st;
                if (x + st < 0f || x > getWidth()) continue;
                final boolean on = i == stage.index;
                A.drawEm(c, Archive.pad2(i + 1), x + st * 0.5f, base,
                        sp(11.5f), on ? A.monoM : A.mono,
                        on ? A.text : A.text3, 0f, 1);
                if (on) {
                    p.setColor(A.accent);
                    c.drawRect(x + A.dp(4f), getHeight() - A.dp(2f),
                            x + st - A.dp(4f), getHeight(), p);
                }
                if (isPicked(itemAt(i))) {
                    p.setColor(A.accent);
                    c.drawRect(x + st - A.dp(8f), A.dp(2f),
                            x + st - A.dp(4.5f), A.dp(5.5f), p);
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
                        if (idx >= 0 && idx < n) select(idx);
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

    private void select(int i) {
        stage.select(i);
    }

    // ── the archival chips beside FRAME ───────────────────────────────────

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

    // ── the borderless view tabs ──────────────────────────────────────────

    private final class ModeTabs extends View {

        final String[] labels = {"片条", "印样", "精检"};
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int selected = 2;
        final RectF hit = new RectF();
        int pressX = -1;
        int pressTab = -1;
        TabSink sink;

        ModeTabs(Context c) { super(c); }

        void setOnTab(TabSink s) { sink = s; }

        void setSelected(int i, boolean animate) {
            if (selected == i && !animate) { invalidate(); return; }
            selected = i;
            invalidate();
        }

        private float gap() { return A.dp(36f); }

        private void geometry(float[] out) {
            final float size = sp(13f);
            float total = 0f;
            for (int i = 0; i < labels.length; ++i) {
                out[i] = A.measure(labels[i], size, A.han);
                total += out[i] + (i < labels.length - 1 ? gap() : 0f);
            }
            out[3] = total;
        }

        @Override protected void onDraw(Canvas c) {
            final float[] w = new float[4];
            geometry(w);
            float x = (getWidth() - w[3]) * 0.5f;
            final float base = getHeight() * 0.5f + sp(4.5f);
            for (int i = 0; i < labels.length; ++i) {
                final boolean on = i == selected;
                A.drawEm(c, labels[i], x + w[i] * 0.5f, base,
                        sp(13f), A.han, on ? A.text : A.text3, 0f, 1);
                if (on) {
                    p.setColor(A.accent);
                    c.drawRect(x, getHeight() - A.dp(2f),
                            x + w[i], getHeight(), p);
                }
                x += w[i] + gap();
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    pressX = Math.round(e.getX());
                    pressTab = tabAt(e.getX());
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (pressTab >= 0 && tabAt(e.getX()) == pressTab
                            && Math.abs(e.getX() - pressX) < A.dp(10f)) {
                        setSelected(pressTab, false);
                        if (sink != null) sink.onTab(pressTab);
                    }
                    pressTab = -1;
                    return true;
                }
            }
            return true;
        }

        private int tabAt(float x) {
            final float[] w = new float[4];
            geometry(w);
            float left = (getWidth() - w[3]) * 0.5f;
            for (int i = 0; i < labels.length; ++i) {
                if (x >= left - gap() * 0.4f && x <= left + w[i] + gap() * 0.4f) return i;
                left += w[i] + gap();
            }
            return -1;
        }
    }

    interface TabSink { void onTab(int i); }

    // ── the hairline dividers between the three hardware columns ─────────

    private final class DividerColumns extends LinearLayout {

        int dividerColor = 0;

        DividerColumns(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        void setDividerColor(int c) { dividerColor = c; }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(dividerColor != 0 ? dividerColor
                    : (A.dark ? 0xFF222227 : 0xFFE2E2DC));
            final float h = A.dp(38f);
            final float bottom = getHeight() - A.dp(3f);
            final float left = A.dp(74f);
            final float right = getWidth() - A.dp(74f);
            c.drawRect(left, bottom - h, left + Math.max(1f, A.dp(1)), bottom, p);
            c.drawRect(right - Math.max(1f, A.dp(1)), bottom - h, right, bottom, p);
        }
    }

    // ── 光感微调: three live shader multipliers over the light box ────────

    private void buildTweaks(Context c) {
        final LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.END);

        final Label toggle = label("光感微调 ▾", 10f, A.monoM, 0xE6FFFFFF);
        toggle.setAlign(1);
        toggle.setPadding(A.dpi(10), A.dpi(5), A.dpi(10), A.dpi(5));
        toggle.setBackground(new ColorDrawable(0xCC101114));
        toggle.setBorder(0x33FFFFFF, Math.max(1f, A.dp(1)));
        toggle.setContentDescription(Lang.t("光感微调"));
        toggle.setOnClickListener(v -> {
            tweakOpen = !tweakOpen;
            if (tweakPanel != null) tweakPanel.setVisibility(tweakOpen ? VISIBLE : GONE);
            toggle.setText(tweakOpen ? "光感微调 ▴" : "光感微调 ▾");
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        });
        wrap.addView(toggle, new LinearLayout.LayoutParams(-2, -2));

        final LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new ColorDrawable(0xF20C0D10));
        panel.setPadding(A.dpi(10), A.dpi(8), A.dpi(10), A.dpi(9));
        panel.setVisibility(GONE);
        final LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(A.dpi(196), -2);
        plp.topMargin = A.dpi(6);
        wrap.addView(panel, plp);

        specSlider = tweakRow(panel, "环境反光强度", 0);
        bloomSlider = tweakRow(panel, "溢光晕染", 1);
        curlSlider = tweakRow(panel, "片基微翘", 2);

        tweakWrap = wrap;
        tweakPanel = panel;
        tweakToggle = toggle;
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.rightMargin = A.dpi(10);
        lp.topMargin = A.dpi(10);
        stage.addView(wrap, lp);
        wrap.setVisibility(GONE);
    }

    private TweakSlider tweakRow(LinearLayout panel, String name, int which) {
        final Context c = getContext();
        final LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        final Label cap = label(name, 9.5f, A.han, 0x9BFFFFFF);
        head.addView(cap, new LinearLayout.LayoutParams(0, -2, 1f));
        final Label val = label("100%", 9.5f, A.mono, 0xE6FFFFFF);
        val.setAlign(2);
        head.addView(val, new LinearLayout.LayoutParams(-2, -2));
        row.addView(head, new LinearLayout.LayoutParams(-1, -2));
        final TweakSlider s = new TweakSlider(c);
        s.which = which;
        s.valueLabel = val;
        s.sink = this::setTweak;
        final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, A.dpi(20));
        slp.topMargin = A.dpi(2);
        row.addView(s, slp);
        final LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        if (which > 0) rlp.topMargin = A.dpi(6);
        panel.addView(row, rlp);
        return s;
    }

    private void setTweak(int which, int value) {
        final float v = Math.max(0, Math.min(200, value)) / 100f;
        if (which == 0) specScale = v;
        else if (which == 1) bloomScale = v;
        else curlScale = v;
        pushGlOptics();
    }

    /** A 0 dp hairline fader with a solid blade thumb, 0…200 %. */
    private final class TweakSlider extends View {

        interface Sink { void onValue(int which, int value); }

        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int which;
        int value = 100;
        boolean dragging;
        Label valueLabel;
        Sink sink;

        TweakSlider(Context c) {
            super(c);
            setContentDescription(Lang.t("光感微调滑杆"));
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight(), cy = h * 0.5f;
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setAlpha(255);
            p.setColor(0x33FFFFFF);
            c.drawRect(0f, cy - A.dp(1f), w, cy + A.dp(1f), p);
            final float x = w * (value / 200f);
            p.setColor(0xFFFF6B00);
            c.drawRect(0f, cy - A.dp(1f), x, cy + A.dp(1f), p);
            p.setColor(0xFFF2F2EE);
            final float left = Math.max(0f, Math.min(w - A.dp(8f), x - A.dp(4f)));
            c.drawRect(left, cy - A.dp(7f), left + A.dp(8f), cy + A.dp(7f), p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    updateFromX(e.getX());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) updateFromX(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
            }
            return super.onTouchEvent(e);
        }

        private void updateFromX(float x) {
            final float w = getWidth();
            if (w <= 0) return;
            final int v = Math.round(clamp(x / w, 0f, 1f) * 200f);
            if (v == value) return;
            value = v;
            if (valueLabel != null) valueLabel.setText(v + "%");
            if (sink != null) sink.onValue(which, v);
            invalidate();
        }
    }

    // ── loupe visibility ──────────────────────────────────────────────────

    private void showLoupe() {
        guideMastered();
        loupeOn = true;
        loupe.appear();
        syncChrome();
    }

    /** Using either control is the whole lesson; the bar says so and folds. */
    private void guideMastered() {
        if (guideBar != null) guideBar.mastered();
    }

    private void hideLoupe() {
        loupeOn = false;
        loupe.dismiss();
        syncChrome();
    }

    // ── the house toast ───────────────────────────────────────────────────

    private final Runnable toastHide = () -> {
        if (toastView == null) return;
        toastView.animate().cancel();
        toastView.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> toastView.setVisibility(View.GONE)).start();
    };

    private void say(String message) {
        if (toastView == null) return;
        toastView.setText(message == null ? "" : message);
        toastView.setVisibility(View.VISIBLE);
        toastView.animate().cancel();
        toastView.setAlpha(0f);
        toastView.setTranslationY(A.dp(14));
        toastView.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(Archive.EASE).start();
        removeCallbacks(toastHide);
        postDelayed(toastHide, 2000);
    }

    private void hideToast() {
        removeCallbacks(toastHide);
        if (toastView != null) {
            toastView.animate().cancel();
            toastView.setVisibility(View.GONE);
            toastView.setAlpha(1f);
        }
    }

    // ── tokens the prototype owns and Archive does not ────────────────────

    private int hwRecess() { return A.dark ? 0xFF141418 : 0xFFE2E2DC; }

    private int hwRecessBorder() { return A.dark ? 0xFF27272D : 0xFFCCCCC4; }

    private int switchCapTop() { return A.dark ? 0xFF35353C : 0xFFFFFFFF; }

    private int switchCapBottom() { return A.dark ? 0xFF1D1D22 : 0xFFE5E5DE; }

    private int switchRidge() { return A.dark ? 0x3DFFFFFF : 0x3D111112; }

    private int thumbBg() { return A.dark ? 0xFFF2F2F0 : 0xFF141416; }

    private int thumbLine() { return A.dark ? 0xFF0A0A0B : 0xFFFFFFFF; }

    private int knobRingBg() { return A.dark ? 0xFF1E1E24 : 0xFFD9D9D3; }

    private int knobCapA() { return A.dark ? 0xFF313138 : 0xFFF9F9F6; }

    private int knobCapB() { return A.dark ? 0xFF17171B : 0xFFD7D6D0; }

    private int knobPointer() { return A.dark ? 0xFFF2F2F0 : 0xFF111112; }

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

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static String canonical(String filmId) {
        if (filmId == null || filmId.isEmpty()) return "";
        return filmId.replace("fotu:", "").replace('_', ' ').replace('-', ' ')
                .trim().toUpperCase(Locale.US);
    }

    /** A separable box blur for the 160 x 106 bloom plate. */
    private static void blurPass(int[] src, int[] dst, int w, int h, int r) {
        final int n = 2 * r + 1;
        final int[] row = new int[w];
        for (int y = 0; y < h; ++y) {
            final int idx = y * w;
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; ++i) {
                final int x = Math.max(0, Math.min(w - 1, i));
                final int c = src[idx + x];
                sr += (c >> 16) & 255;
                sg += (c >> 8) & 255;
                sb += c & 255;
            }
            for (int x = 0; x < w; ++x) {
                row[x] = 0xFF000000 | ((sr / n) << 16) | ((sg / n) << 8) | (sb / n);
                final int xo = Math.max(0, Math.min(w - 1, x - r));
                final int xi = Math.max(0, Math.min(w - 1, x + r + 1));
                final int co = src[idx + xo], ci = src[idx + xi];
                sr += ((ci >> 16) & 255) - ((co >> 16) & 255);
                sg += ((ci >> 8) & 255) - ((co >> 8) & 255);
                sb += (ci & 255) - (co & 255);
            }
            System.arraycopy(row, 0, dst, idx, w);
        }
        final int[] col = new int[h];
        for (int x = 0; x < w; ++x) {
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; ++i) {
                final int y = Math.max(0, Math.min(h - 1, i));
                final int c = dst[y * w + x];
                sr += (c >> 16) & 255;
                sg += (c >> 8) & 255;
                sb += c & 255;
            }
            for (int y = 0; y < h; ++y) {
                col[y] = 0xFF000000 | ((sr / n) << 16) | ((sg / n) << 8) | (sb / n);
                final int yo = Math.max(0, Math.min(h - 1, y - r));
                final int yi = Math.max(0, Math.min(h - 1, y + r + 1));
                final int co = dst[yo * w + x], ci = dst[yi * w + x];
                sr += ((ci >> 16) & 255) - ((co >> 16) & 255);
                sg += ((ci >> 8) & 255) - ((co >> 8) & 255);
                sb += (ci & 255) - (co & 255);
            }
            for (int y = 0; y < h; ++y) dst[y * w + x] = col[y];
        }
    }

    // ── probes (offscreen verification only; never on the user's path) ────

    GuideBar probeGuideBar() { return guideBar; }

    void probeSettle() {
        if (ramp != null) {
            ramp.cancel();
            ramp.end();
            ramp = null;
        }
        opticalLevel = powerOn ? brightness / 100f : 0f;
        animate().cancel();
        setAlpha(1f);
        setTranslationY(0f);
        if (stage.slideAnim != null) {
            stage.slideAnim.cancel();
            stage.inspectOffsetX = 0f;
        }
        applyOptical();
        stage.invalidate();
    }

    void probeShowLoupe() {
        showLoupe();
        if (loupe != null) {
            loupe.animate().cancel();
            loupe.setAlpha(1f);
            loupe.setScaleX(1f);
            loupe.setScaleY(1f);
            loupe.setVisibility(View.VISIBLE);
            loupe.invalidate();
        }
    }

    void probeMode(int mode) {
        stage.setMode(mode, false);
        syncChrome();
    }

    void probeFrame(int index) {
        if (index < 0 || index >= frames.size()) return;
        stage.index = index;
        stage.inspectOffsetX = 0f;
        syncChrome();
        upgradeActive();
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
        stage.invalidate();
        if (loupeOn) loupe.invalidate();
    }

    void probePick() {
        final Library.Item it = stage.currentItem();
        if (it != null) {
            togglePick(it);
            syncChrome();
        }
    }

    void probeToast(String message) {
        say(message);
    }

    void probeLoupeZoom(int idx) {
        zoomIdx = Math.max(0, Math.min(ZOOMS.length - 1, idx));
        if (loupe != null) loupe.invalidate();
        syncChrome();
    }

    void probeLoupeAt(float x, float y) {
        loupeX = x;
        loupeY = y;
        if (loupe != null) {
            loupe.reposition();
            loupe.invalidate();
        }
    }

    void probeBloom(boolean on) {
        bloomEnabled = on;
        stage.invalidate();
        if (loupe != null) loupe.invalidate();
    }

    void probeVignette(boolean on) {
        vignetteEnabled = on;
        if (loupe != null) loupe.invalidate();
    }

    void probeLoupeTouch(int action, float x, float y) {
        if (loupe == null) return;
        final android.view.MotionEvent e = android.view.MotionEvent.obtain(
                android.os.SystemClock.uptimeMillis(),
                android.os.SystemClock.uptimeMillis(), action, x, y, 0);
        loupe.onTouchEvent(e);
        e.recycle();
    }

    float probeLoupeCenterX() { return loupeX; }

    float probeLoupeCenterY() { return loupeY; }

    void probeLoupeSize(int dp) {
        loupeDiameter = Math.max(124, Math.min(252, dp));
        if (loupe != null) {
            loupe.reposition();
            loupe.invalidate();
        }
        syncChrome();
    }

    /** Offscreen probe: the aperture of the loupe, in dp. */
    int probeLoupeDiameter() { return loupeDiameter; }

    // ── probes for the physical pipeline (never on the user's path) ───────

    boolean probeGlLive() { return glBox != null && glBox.isLive(); }

    void probeTweakDrawer(boolean open) {
        tweakOpen = open;
        if (tweakPanel != null) tweakPanel.setVisibility(open ? VISIBLE : GONE);
        if (tweakToggle instanceof Label) {
            ((Label) tweakToggle).setText(open ? "光感微调 ▴" : "光感微调 ▾");
        }
    }

    boolean probeTweakOpen() { return tweakOpen; }

    void probeTweakSet(int which, int value) {
        final TweakSlider s = which == 0 ? specSlider : which == 1 ? bloomSlider : curlSlider;
        if (s == null) return;
        s.value = Math.max(0, Math.min(200, value));
        if (s.valueLabel != null) s.valueLabel.setText(s.value + "%");
        setTweak(which, s.value);
        s.invalidate();
    }

    int probeTweakValue(int which) {
        final TweakSlider s = which == 0 ? specSlider : which == 1 ? bloomSlider : curlSlider;
        return s == null ? -1 : s.value;
    }

    float probeGlTiltX() { return glBox == null ? 0f : glBox.tiltForProbe()[0]; }
}
