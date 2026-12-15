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
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * The settings system, rewritten against the v3 prototype.
 *
 * <p>One page, four sections, three pushed subpages and three overlays. The
 * house rules are the prototype's: no card outline anywhere, no divider
 * between rows (only one 1 dp rule between the four sections), no rounded
 * corner, no scrollbar, no drop shadow. Depth is carried by white space and
 * three steps of ink, which is why almost every number below is a padding or
 * a font size.
 *
 * <p><b>Why the type scale is in pixels, not sp.</b> The Activity already
 * carries {@code Configuration.fontScale} from the saved preference, so an sp
 * TextView would be scaled twice the moment the user previews 大 before the
 * restart. Every size here is {@code sp * density * scale} handed over as
 * {@code COMPLEX_UNIT_PX}; the same expression is evaluated before and after
 * the restart, so the preview is not a lie.
 *
 * <p>All state and every side effect lives behind {@link Host}; this file owns
 * nothing but pixels. That is also what lets the offscreen probe drive the
 * whole page -- including the push transitions and the sheets -- without an
 * Activity, a window or a device.
 */
final class SettingsV3 extends FrameLayout {

    // ── the contract with the activity ────────────────────────────────────
    interface Progress { void done(int count); }

    interface Host {
        Snapshot snap();
        /** Device telemetry is only asked for when the diagnostics page opens. */
        void fillDevice(Snapshot s);

        void setFontScale(float scale);
        void setDark(boolean dark);
        void restart();
        void setLang(String mode);
        void setOrientation(int index);
        void setSliderTrack(boolean track);
        void setToggle(String key, boolean on);
        void openPresets();
        /** Clear the three one-time guide marks; the album replays after closing. */
        default void resetGuides() { }
        /**
         * Drop the private copies of imported originals.
         *
         * @param everything also the ones the strip is still using; those frames
         *                   need the original file to reopen afterwards
         */
        default void clearImportCache(boolean everything) { }
        void setHdrKey(String key);
        void checkUpdate();
        void rescan(Progress cb);
        void openDriverSheet();
        void copyRecord();
        void sendSteps();
        void sendBundle();
        void openLiveSheet();
        void openQq();
        void copyQq();
        void openLicence();
        void openAiNotice();
        void close();
        void toast(String message);

        String[] langNames();
        String[] langModes();
        String[] liveNames();
        String qq();
        /** 0 when the drawable is not in the build. */
        int qrRes(String name);
        /**
         * The code the server last published for this slot, or null.
         *
         * <p>A group invite expires faster than this app ships, so the card asks
         * here first and falls back to the packaged drawable when nobody has
         * published one yet (or the phone has never reached the server).
         */
        android.graphics.Bitmap qrBitmap(String name);
    }

    /** Everything the page draws, already formatted by the activity. */
    static final class Snapshot {
        boolean dark;
        float fontScale = 1f;
        boolean pendingRestart;

        String appearance = "蓝白 · 标准";
        String langValue = "中文";
        String langMode = "follow";
        int orientation = 0;
        boolean sliderTrack = false;

        boolean anim = true;
        boolean histogram = false;
        boolean rawLift = true;
        boolean lens = true;
        boolean dialSound = true;
        boolean jpgGps = true;
        boolean driverReport = false;

        String presetValue = "0 组";
        String presetSub = "还没有";

        /** The imported-originals cache: how much it holds and what is unused. */
        String importCacheValue = "";
        String importCacheSub = "";
        String importCacheOrphan = "";

        String hdrKey = "off";
        String hdrSub = "关 · 画布走 SDR";
        String hdrTag = "SDR";
        boolean hdrSupported = true;
        float hdrHeadroom = 4f;

        String version = "";
        String updateValue = "";
        String rescanValue = "";
        String updateLine = "";

        String driverSub = "按设备自动";
        String debugLine = "按设备自动";
        String liveValue = "";
        String record = "";

        String gpu = "";
        String importMp = "";
        String engine = "";
        String engine2 = "";
        String compat = "";
        String selfHeal = "";
    }

    // ── type sizes, exactly the four steps the prototype offers ────────────
    static final float[] SIZES = {0.90f, 1.00f, 1.10f, 1.22f};
    static final String[] SIZE_NAMES = {"小", "标准", "大", "特大"};
    static final String[] SIZE_NOTES = {
            "同样的句子占更少地方", "", "", "行会更松，页面要滚得更多"};

    private static final int MONO = 1, MED = 2, SEMI = 4, TRACKED = 8, TNUM = 16;

    /** One literal, so the English table can key on the whole sentence. */
    static final String HDR_NOTE =
            "屏幕余量 %.1f 档。0 = 只把相纸的肩部还回去，暗部一点不动（物理上最准确）；"
            + "档位越大整幅越亮，纸白落在 SDR 白的 2^(%.1f+档位) 倍。"
            + "开启后窗口进入 HDR 模式：面板、文字这些 SDR 内容会被系统按 HDR 容器映射，"
            + "会暗一截——这是屏幕上看高光的代价。";

    private static final PathInterpolator EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final Host host;
    private final Archive A;
    private final float density;

    // ── tokens (the prototype's table, one theme at a time) ────────────────
    private boolean dark;
    private int bg, surface, tint, hairline, ink, ink2, ink3, accent, accentSoft;
    private int toggleOff, thumb, segThumb, backdrop, veilCol, rowPress;

    private float sc = 1f;

    private LinearLayout rootPage;
    private PaneScroll scroll;
    private LinearLayout body;

    private FrameLayout subLayer;
    private FrameLayout subPage;
    private String openSub;
    private android.widget.FrameLayout.LayoutParams subLp;

    private View veil;

    private FrameLayout overlayLayer;
    private View openOverlay;

    private boolean motion = true;

    SettingsV3(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        this.density = ctx.getResources().getDisplayMetrics().density;
        final Snapshot s = host.snap();
        this.dark = s.dark;
        this.sc = clampScale(s.fontScale);
        this.A = new Archive(ctx, dark);
        retint();
        setBackgroundColor(bg);
        setClickable(true);

        rootPage = new LinearLayout(ctx);
        rootPage.setOrientation(LinearLayout.VERTICAL);
        rootPage.setBackgroundColor(bg);
        addView(rootPage, new FrameLayout.LayoutParams(-1, -1));

        veil = new View(ctx);
        veil.setBackgroundColor(veilCol);
        veil.setAlpha(0f);
        veil.setVisibility(View.GONE);
        addView(veil, new FrameLayout.LayoutParams(-1, -1));

        subLayer = new FrameLayout(ctx);
        subLayer.setVisibility(View.GONE);
        addView(subLayer, new FrameLayout.LayoutParams(-1, -1));

        overlayLayer = new FrameLayout(ctx);
        overlayLayer.setVisibility(View.GONE);
        addView(overlayLayer, new FrameLayout.LayoutParams(-1, -1));
    }

    private static float clampScale(float s) {
        float best = 1f, gap = 9f;
        for (float v : SIZES) {
            final float d = Math.abs(v - s);
            if (d < gap) { gap = d; best = v; }
        }
        return best;
    }

    private void retint() {
        bg        = dark ? 0xFF0A0A0B : 0xFFFAFAF8;
        surface   = dark ? 0xFF121214 : 0xFFFFFFFF;
        tint      = dark ? 0xFF1A1A1E : 0xFFEFEFED;
        hairline  = dark ? 0xFF202024 : 0xFFE6E6E1;
        ink       = dark ? 0xFFF2F2F0 : 0xFF111112;
        ink2      = dark ? 0xFF8E8E94 : 0xFF66666B;
        ink3      = dark ? 0xFF58585E : 0xFF98989E;
        accent    = dark ? 0xFFFF6A00 : 0xFF0038A8;
        accentSoft= dark ? 0x21FF6A00 : 0x140038A8;
        toggleOff = dark ? 0xFF242429 : 0xFFE2E2DC;
        thumb     = dark ? 0xFFF2F2F0 : 0xFFFFFFFF;
        segThumb  = dark ? 0xFF28282E : 0xFFFFFFFF;
        backdrop  = dark ? 0xA6000000 : 0x66111112;
        veilCol   = dark ? 0x6B000000 : 0x24111112;
        rowPress  = dark ? 0x10FFFFFF : 0x0A000000;
    }

    // ── units ─────────────────────────────────────────────────────────────
    /** A plain dp, for things that must not follow the type scale. */
    private int D(float v) { return Math.round(v * density); }
    /** A dp that follows the type scale (row padding, gaps inside a row). */
    private int P(float v) { return Math.round(v * density * sc); }
    /** An sp as pixels at the current type scale. */
    private float S(float sp) { return sp * density * sc; }

    private static boolean hasCjk(CharSequence s) {
        for (int i = 0; s != null && i < s.length(); ++i) {
            final char c = s.charAt(i);
            if ((c >= 0x2E80 && c <= 0x9FFF) || (c >= 0x3000 && c <= 0x303F)
                    || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFF65)) return true;
        }
        return false;
    }

    private Typeface latinFor(int flags) {
        if ((flags & MONO) != 0) {
            return (flags & SEMI) != 0 ? A.monoS : (flags & MED) != 0 ? A.monoM : A.mono;
        }
        return (flags & SEMI) != 0 ? A.sansS : (flags & MED) != 0 ? A.sansM : A.sans;
    }

    /** A label in the house voice: one face per glyph, no font padding. */
    private TextView txt(String s, float sp, int color, int flags) {
        final TextView v = new TextView(getContext());
        final String t = Lang.t(s);
        v.setIncludeFontPadding(false);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, S(sp));
        v.setTextColor(color);
        final Typeface latin = latinFor(flags);
        if (hasCjk(t)) {
            v.setTypeface(A.han);
            v.setText(A.runs(t, latin));
            // OPPO Sans ships one weight; a 500 heading is a paint smear.
            if ((flags & (MED | SEMI)) != 0) v.getPaint().setFakeBoldText(true);
        } else {
            v.setTypeface(latin);
            v.setText(t);
        }
        if ((flags & TRACKED) != 0) v.setLetterSpacing(0.06f);
        if ((flags & TNUM) != 0) v.setFontFeatureSettings("tnum");
        return v;
    }

    private static void semi(TextView v) { v.getPaint().setFakeBoldText(true); }

    private static int argb(int color, float alpha) {
        return (color & 0x00FFFFFF) | (Math.round(alpha * 255f) << 24);
    }

    private android.graphics.drawable.Drawable press() {
        final android.graphics.drawable.StateListDrawable d =
                new android.graphics.drawable.StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed},
                new android.graphics.drawable.ColorDrawable(rowPress));
        d.addState(new int[0], new android.graphics.drawable.ColorDrawable(0x00000000));
        return d;
    }

    private int px(float v) { return Math.max(1, Math.round(v * density)); }

    // ── a scroll pane with no track and no OverScroller ───────────────────
    //
    // ScrollView was the obvious choice and it is the wrong one twice: it
    // insists on a visible platform scroller on some ROMs, and `OverScroller`
    // reads a Global setting at construction -- which SKIPS the whole view in
    // an app_process probe and hides every bug behind a SecurityException.
    // This is arithmetic instead, and the probe can drive it.
    //
    // **The fling is the platform's own curve, not an exponential.** AOSP's
    // Scroller computes the distance and duration of a flick with INFLEXION and
    // DECELERATION_RATE and then walks a spline; the old `v *= exp(-3.6 dt)`
    // here gave 2-3x the native travel and ran 2-3x as long -- 「滑得很飘」.
    // The spline is a Hermite through (0,0)-(1,1) whose start slope is
    // 1/INFLEXION and end slope 0; since v0*T/D works out to exactly 1/0.35 for
    // AOSP's D and T, one constant reproduces the shape.
    //
    // The other things a finger feels, each one a bug that was here:
    //  - a tap that stops a glide must NOT press the row under it (swallow the
    //    whole gesture when the DOWN lands on a moving pane);
    //  - VelocityTracker must see the REAL down time (a synthetic DOWN stamped
    //    with the crossing MOVE's time made short flicks fling wrong);
    //  - a second finger must not make the page jump (active pointer id);
    //  - overscroll is a rubber band on an unclamped position, not a factor
    //    re-applied to the position on every move (that snapped back while
    //    still dragging);
    //  - the fling's first frame must already move (t0 is taken at release,
    //    not on the animator's first callback).
    private final class PaneScroll extends FrameLayout {
        /** AOSP Scroller: the tension point of the fling curve. */
        private static final float INFLEXION = 0.35f;
        private static final double DECEL_RATE = Math.log(0.78) / Math.log(0.9);
        /** ViewConfiguration.getScrollFriction(); straight from the framework. */
        private static final double SCROLL_FRICTION = 0.015;

        private float downX, downY, lastY;
        private int activePtr = -1;
        private boolean dragging;
        /** The slop the finger crossed before the intercept, paid back over a
         *  few frames instead of as one jump. */
        private float catchUp;
        private VelocityTracker vt;
        private final float minFling, maxFling;

        /** Sub-pixel, because the finger is. `translationY` is a float and HWUI
         *  samples it bilinearly; `snap()` puts a resting page on whole pixels. */
        private float posF;
        /** Unclamped offset while dragging; `posF` is its rubber-banded view. */
        private float dragRaw;

        /** 0 idle, 1 fling, 2 spring-back. Choreographer frames, NOT ValueAnimator:
         *  the system animator-duration scale applies to ValueAnimator -- with
         *  animations switched off it ends on its first frame, which is
         *  「松手就停」. A ScrollView glides regardless of that setting. */
        private static final int IDLE = 0, FLING = 1, SETTLE = 2;
        private int anim = IDLE;
        private float flingFrom, flingDist, flingDurMs;
        private long flingT0;
        private float settleFrom, settleTo, settleDurMs;
        private long settleT0;
        private final Runnable stepper = new Runnable() {
            @Override public void run() {
                if (anim == FLING) tickFling();
                else if (anim == SETTLE) tickSettle();
                if (anim != IDLE) postOnAnimation(this);
            }
        };

        PaneScroll(Context c) {
            super(c);
            setClipChildren(true);
            final android.view.ViewConfiguration vc = android.view.ViewConfiguration.get(c);
            minFling = vc.getScaledMinimumFlingVelocity();
            maxFling = vc.getScaledMaximumFlingVelocity();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            final int hMode = MeasureSpec.getMode(hSpec);
            final int hMax = MeasureSpec.getSize(hSpec);
            int contentH = 0;
            if (getChildCount() > 0) {
                getChildAt(0).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                contentH = getChildAt(0).getMeasuredHeight();
            }
            final int h = hMode == MeasureSpec.UNSPECIFIED ? contentH
                    : hMode == MeasureSpec.AT_MOST ? Math.min(contentH, hMax) : hMax;
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            if (getChildCount() == 0) return;
            final View child = getChildAt(0);
            child.layout(0, 0, r - l, child.getMeasuredHeight());
            // **A hardware layer only when it is smaller than the GPU likes.**
            // The settings root is ~60 rows, four screen-heights: one 43 MB
            // texture that HWUI then has to sample every frame. Above three
            // screens the layer is dropped and the page scrolls on its own
            // drawing (twelve visible rows, about 3 ms) with the sub-pixel
            // position doing the smoothing. Shorter sub-pages keep the layer.
            final int contentH = child.getMeasuredHeight();
            final int viewport = Math.max(1, b - t);
            final boolean wantLayer = contentH > 0 && contentH <= viewport * 3;
            final int want = wantLayer ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE;
            if (child.getLayerType() != want) child.setLayerType(want, null);
            final String diag = "pane h=" + contentH + " vp=" + viewport
                    + " layer=" + (wantLayer ? "hw" : "none");
            if (!diag.equals(lastDiag)) {
                lastDiag = diag;
                try { app.spektralab.DebugSink.text("settings-scroll", diag); }
                catch (Throwable ignored) { }
            }
            clamp();
        }

        private String lastDiag = "";

        int maxScroll() {
            if (getChildCount() == 0) return 0;
            return Math.max(0, getChildAt(0).getMeasuredHeight() - getHeight());
        }

        int pos() { return Math.round(posF); }

        float posFloat() { return posF; }

        /** `setTranslationY` already invalidates; a second `invalidate()` here
         *  only marked the whole viewport dirty again. */
        private void applyPos() {
            if (getChildCount() > 0) getChildAt(0).setTranslationY(-posF);
        }

        /** Back to whole pixels, for a page that is standing still. */
        private void snap() {
            final float r = Math.round(posF);
            if (r == posF) return;
            posF = r;
            applyPos();
        }

        void scrollToPos(int y) {
            stopAnim();
            final int max = maxScroll();
            posF = Math.max(0, Math.min(max, y));
            applyPos();
        }

        /** Keeps a fractional position across a rebuild; a running glide goes on. */
        void restorePos(float p) {
            if (anim == IDLE) posF = Math.max(0f, p);
            applyPos();
        }

        void clamp() {
            final int max = maxScroll();
            if (posF > max || posF < 0f) {
                posF = Math.max(0f, Math.min(max, posF));
                stopAnim();
            }
            applyPos();
        }

        boolean isMoving() { return anim != IDLE; }

        private void stopAnim() {
            anim = IDLE;
            removeCallbacks(stepper);
        }

        private void recycleVt() {
            if (vt != null) { vt.recycle(); vt = null; }
        }

        /** Rubber band: 42 % of the finger at first, saturating at the viewport. */
        private float rubber(float x, float vp) {
            final float c = 0.42f;
            final float d = Math.max(1f, vp);
            return (c * d * x) / (d + c * x);
        }

        private float invRubber(float f, float vp) {
            final float c = 0.42f;
            final float d = Math.max(1f, vp);
            if (f >= d * 0.94f) return d * 4f;
            return (f * d) / (c * (d - f));
        }

        private float displayPos(float raw, float max) {
            final float vp = Math.max(1f, getHeight());
            if (raw < 0f) return -rubber(-raw, vp);
            if (raw > max) return max + rubber(raw - max, vp);
            return raw;
        }

        private float rawFromPos(float pos, float max) {
            final float vp = Math.max(1f, getHeight());
            if (pos < 0f) return -invRubber(-pos, vp);
            if (pos > max) return max + invRubber(pos - max, vp);
            return pos;
        }

        /** A real DOWN at the gesture's own time: VelocityTracker treats the
         *  move that crossed the slop as the beginning otherwise, and a short
         *  flick then comes out with a speed the finger never had. */
        private void seedVelocity(long downTime) {
            recycleVt();
            vt = VelocityTracker.obtain();
            final MotionEvent d = MotionEvent.obtain(downTime, downTime,
                    MotionEvent.ACTION_DOWN, downX, downY, 0);
            vt.addMovement(d);
            d.recycle();
        }

        private void dropPointer(MotionEvent e) {
            final int upIdx = e.getActionIndex();
            if (e.getPointerId(upIdx) != activePtr) return;
            final int newIdx = upIdx == 0 ? 1 : 0;
            if (newIdx >= e.getPointerCount()) { activePtr = -1; return; }
            activePtr = e.getPointerId(newIdx);
            final float y = e.getY(newIdx);
            downX = e.getX(newIdx);
            downY = y;
            lastY = y;
            catchUp = 0f;
            dragRaw = rawFromPos(posF, maxScroll());
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            final int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                lastY = downY;
                catchUp = 0f;
                dragging = false;
                activePtr = e.getPointerId(0);
                if (anim != IDLE) {
                    // **A finger landing on a moving pane stops it and is
                    // swallowed.** If this DOWN reached the row underneath,
                    // lifting the finger would toggle that row -- stopping a
                    // glide must never press anything.
                    stopAnim();
                    return true;
                }
                return false;
            }
            if (action == MotionEvent.ACTION_POINTER_UP) {
                dropPointer(e);
                return false;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                activePtr = -1;
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (dragging) return true;
                if (activePtr < 0) return false;
                final int idx = e.findPointerIndex(activePtr);
                if (idx < 0) return false;
                final float y = e.getY(idx);
                final float dy = y - downY;
                final float dx = e.getX(idx) - downX;
                if (Math.abs(dy) > D(6) && Math.abs(dy) > Math.abs(dx)) {
                    dragging = true;
                    // **The slop is owed, not thrown away, and not jumped
                    // either.** `lastY` was the DOWN; the crossing MOVE is not
                    // delivered to onTouchEvent (the child only gets CANCEL),
                    // so the distance it covered is carried in `catchUp` and
                    // paid back at ≤6 dp a frame.
                    catchUp = lastY - y;
                    lastY = y;
                    dragRaw = rawFromPos(posF, maxScroll());
                    seedVelocity(e.getDownTime());
                    return true;
                }
                return false;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            final int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                lastY = downY;
                catchUp = 0f;
                activePtr = e.getPointerId(0);
                dragging = true;
                stopAnim();
                recycleVt();
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                dragRaw = rawFromPos(posF, maxScroll());
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_UP) {
                dropPointer(e);
                if (vt != null) vt.addMovement(e);
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (vt != null) vt.addMovement(e);
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (vt == null) vt = VelocityTracker.obtain();
                vt.addMovement(e);
                final int idx = activePtr >= 0 ? e.findPointerIndex(activePtr) : -1;
                final float y = idx >= 0 ? e.getY(idx) : e.getY();
                final float dy = lastY - y;
                lastY = y;
                // **No rounding here.** The sub-pixel delta is the whole point;
                // `posF` carries the fraction across frames.
                float add = dy;
                if (catchUp != 0f) {
                    final float lim = D(6);
                    final float extra = Math.max(-lim, Math.min(lim, catchUp));
                    catchUp -= extra;
                    add += extra;
                }
                dragRaw += add;
                posF = displayPos(dragRaw, maxScroll());
                applyPos();
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                float upVel = 0f;
                if (action == MotionEvent.ACTION_UP && vt != null) {
                    vt.computeCurrentVelocity(1000, maxFling);
                    upVel = activePtr >= 0 ? vt.getYVelocity(activePtr) : vt.getYVelocity();
                }
                recycleVt();
                dragging = false;
                catchUp = 0f;
                activePtr = -1;
                final float max = maxScroll();
                if (posF < 0f || posF > max) settle();
                else if (action == MotionEvent.ACTION_UP && Math.abs(upVel) >= minFling) startFling(upVel);
                else snap();
                return true;
            }
            return true;
        }

        /** AOSP Scroller's physical coefficient: gravity * inch/m * ppi * 0.84. */
        private double physicalCoeff() {
            return 9.80665 * 39.37 * (density * 160.0) * 0.84;
        }

        /**
         * Android's own fling curve, driven by Choreographer frames.
         *
         * <p>Distance and duration are Scroller.getSplineFlingDistance and
         * getSplineFlingDuration; the position spline is the Hermite that starts
         * at the flick's velocity and ends at rest:
         * {@code p(t) = (k-2)t^3 + (3-2k)t^2 + k t}, {@code k = 1/INFLEXION}.
         *
         * <p>**Not gated on `motion`** (界面动画) and not a ValueAnimator: inertia
         * is the continuation of the finger's own motion, like a ScrollView's.
         * 界面动画 says "文字逐字、边框、滑竿刻度、相纸条、页面转场" -- it does not
         * list scrolling, and turning it off used to turn every release into a
         * dead stop.
         */
        private void startFling(float vy) {
            final float max = maxScroll();
            float v0 = -vy;                 // content velocity, px/s (positive scrolls down the page)
            if (Math.abs(v0) < minFling) { snap(); return; }
            if (posF < 0f || posF > max) { settle(); return; }
            v0 = Math.max(-maxFling, Math.min(maxFling, v0));
            final double coeff = SCROLL_FRICTION * physicalCoeff();
            final double l = Math.log(INFLEXION * Math.abs(v0) / coeff);
            final double dist = coeff * Math.exp(DECEL_RATE / (DECEL_RATE - 1.0) * l);
            final double dur = 1000.0 * Math.exp(l / (DECEL_RATE - 1.0));
            if (dist < 1.5) { snap(); return; }
            app.spektralab.DebugSink.text("settings-scroll",
                    "fling v=" + Math.round(v0) + " dist=" + Math.round(dist)
                            + " dur=" + Math.round(dur) + "px/s");
            stopAnim();
            anim = FLING;
            flingFrom = posF;
            flingDist = (float) (v0 > 0 ? dist : -dist);
            flingDurMs = (float) Math.max(60.0, dur);
            flingT0 = android.os.SystemClock.uptimeMillis();
            postOnAnimation(stepper);
        }

        private void tickFling() {
            final long now = android.os.SystemClock.uptimeMillis();
            final float t = Math.max(0f, Math.min(1f,
                    (float) (now - flingT0) / flingDurMs));
            final float max = maxScroll();
            float next = flingFrom + flingDist * spline(t);
            // **Strict comparisons**: a fling that starts at the very top moving
            // down has next == 0 at t == 0, which is not a wall -- the old
            // <= / >= test cancelled it on the first callback.
            boolean wall = false;
            if (next < 0f) { next = 0f; wall = true; }
            else if (next > max) { next = max; wall = true; }
            posF = next;
            applyPos();
            if (wall || t >= 1f) { stopAnim(); snap(); }
        }

        private static float spline(float t) {
            final double k = 1.0 / INFLEXION;
            final double x = t;
            return (float) (((k - 2.0) * x + (3.0 - 2.0 * k)) * x * x + k * x);
        }

        /** Out of bounds: come back before anything else. */
        private void settle() {
            final float max = maxScroll();
            final float target = Math.max(0f, Math.min(max, posF));
            final float d = target - posF;
            if (Math.abs(d) < 0.5f) { snap(); return; }
            stopAnim();
            settleFrom = posF;
            settleTo = target;
            settleDurMs = Math.max(140f, Math.min(320f, 120f + Math.abs(d) * 0.45f));
            settleT0 = android.os.SystemClock.uptimeMillis();
            anim = SETTLE;
            postOnAnimation(stepper);
        }

        private void tickSettle() {
            final long now = android.os.SystemClock.uptimeMillis();
            final float t = Math.max(0f, Math.min(1f,
                    (float) (now - settleT0) / settleDurMs));
            final float e = 1f - (float) Math.pow(1f - t, 3.2);
            posF = settleFrom + (settleTo - settleFrom) * e;
            applyPos();
            if (t >= 1f) { anim = IDLE; snap(); }
        }

    }

    // ── the block switch: 42 x 22, square, no outline ─────────────────────
    final class BlockToggle extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean on;
        private float t;      // 0 = left, 1 = right
        private float press;  // thumb stretch while held
        private android.animation.ValueAnimator anim;
        private Runnable tap;

        BlockToggle(Context c) {
            super(c);
            setClickable(true);
            // Touch is handled below (a press stretches the thumb), but a
            // TalkBack "activate" arrives as a plain click.
            setOnClickListener(v -> { if (tap != null) tap.run(); });
        }

        void set(boolean v, boolean animate) {
            on = v;
            final float to = v ? 1f : 0f;
            if (anim != null) { anim.cancel(); anim = null; }
            if (!animate || !motion) { t = to; invalidate(); return; }
            anim = android.animation.ValueAnimator.ofFloat(t, to);
            anim.setDuration(200);
            anim.setInterpolator(EASE);
            anim.addUpdateListener(a -> { t = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        boolean isOn() { return on; }

        void onTap(Runnable r) { tap = r; }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            p.setColor(on ? accent : toggleOff);
            c.drawRect(0, 0, w, h, p);
            final float tw = w * 16f / 42f + (w * 3f / 42f) * press;
            final float th = h * 16f / 22f;
            final float travel = w - tw - 2f * (w * 3f / 42f);
            p.setColor(thumb);
            final float x = w * 3f / 42f + travel * t - (on ? (w * 3f / 42f) * press : 0f);
            c.drawRect(x, (h - th) / 2f, x + tw, (h + th) / 2f, p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    setPressed(true);
                    animatePress(1f);
                    return true;
                case MotionEvent.ACTION_UP:
                    setPressed(false);
                    animatePress(0f);
                    if (tap != null) tap.run();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    setPressed(false);
                    animatePress(0f);
                    return true;
            }
            return super.onTouchEvent(e);
        }

        private void animatePress(float to) {
            if (!motion) { press = to; invalidate(); return; }
            final android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(press, to);
            a.setDuration(to > 0 ? 120 : 180);
            a.setInterpolator(EASE);
            a.addUpdateListener(v -> { press = (Float) v.getAnimatedValue(); invalidate(); });
            a.start();
        }
    }

    // ── borderless segmented bar (2 or 3 cells, sliding thumb) ────────────
    final class SegBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] opts;
        private int sel;
        private float pos;
        private android.animation.ValueAnimator anim;
        private java.util.function.IntConsumer pick;

        SegBar(Context c, String[] opts, int sel) {
            super(c);
            this.opts = opts;
            this.sel = sel;
            this.pos = sel;
            setClickable(true);
            setContentDescription(Lang.t(opts[Math.max(0, Math.min(opts.length - 1, sel))]));
        }

        void onPick(java.util.function.IntConsumer c) { pick = c; }

        void set(int index, boolean animate) {
            sel = index;
            setContentDescription(Lang.t(opts[Math.max(0, Math.min(opts.length - 1, index))]));
            if (anim != null) { anim.cancel(); anim = null; }
            if (!animate || !motion) { pos = index; invalidate(); return; }
            anim = android.animation.ValueAnimator.ofFloat(pos, index);
            anim.setDuration(240);
            anim.setInterpolator(EASE);
            anim.addUpdateListener(a -> { pos = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            p.setColor(tint);
            c.drawRect(0, 0, w, h, p);
            final int n = opts.length;
            final float pad = D(3);
            final float cell = (w - pad * 2) / n;
            final float thumbW = cell - (n == 2 ? pad : pad * 2f / 3f);
            final float tx = pad + cell * pos;
            p.setColor(segThumb);
            c.drawRect(tx, pad, tx + thumbW, h - pad, p);
            if (!dark) {
                // A hair of a shadow, as a line: the prototype's 0.08 alpha.
                p.setColor(0x12000000);
                c.drawRect(tx, h - pad - Math.max(1f, density * 0.5f), tx + thumbW, h - pad, p);
            }
            for (int i = 0; i < n; ++i) {
                A.drawText(c, opts[i], pad + cell * i + cell / 2f, h / 2f + S(12.5f) * 0.36f,
                        S(12.5f), A.sans, i == sel ? ink : ink2, Paint.Align.CENTER);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                final int n = opts.length;
                final int i = Math.max(0, Math.min(n - 1, (int) (e.getX() / (getWidth() / (float) n))));
                if (i != sel) {
                    set(i, true);
                    if (pick != null) pick.accept(i);
                }
                return true;
            }
            return true;
        }
    }

    // ── the draggable exposure preview under 「滑杆样式」 ────────────────
    //
    // **This is a copy of the real control, not an illustration of it.**
    // `DialBar` is a SeekBar subclass in MainActivity with two hand-drawn
    // styles; the preview below re-derives both from the same constants
    // (12 dp notch pitch, 3 dp track, 9 ticks, 6.5 dp labels, a 7 dp thumb
    // with a 1.5 dp paper gap) and the same colours. A settings page that
    // shows a square knob where the panel has a round one is worse than no
    // preview at all: it teaches the wrong control.
    final class ExposureStrip extends View {
        /** The real DialBar is laid out 32 dp tall; the band matches it. */
        private static final float BAND_DP = 32f;

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();
        private float ev = 0.35f;
        private boolean track;
        private float downX, downY, startEv;
        private long lastTap;
        private boolean moved;

        ExposureStrip(Context c) {
            super(c);
            setClickable(true);
        }

        void setTrack(boolean v) { track = v; invalidate(); }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(MeasureSpec.getSize(wSpec),
                    D(13 + 12 + 10 + BAND_DP + 12));
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth();
            final float padX = D(14), padY = D(13);
            A.drawText(c, "EXPOSURE", padX, padY + S(10) * 0.8f, S(10), A.mono, ink3);
            final String v = (ev > 0 ? "+" : "") + String.format(Locale.US, "%.2f", ev) + " EV";
            A.drawText(c, v, w - padX, padY + S(12) * 0.85f, S(12), A.monoM, accent,
                    Paint.Align.RIGHT);

            final float left = padX, bandW = w - padX * 2;
            final float top = padY + D(12) + D(10);
            if (track) drawTrack(c, left, top, bandW);
            else drawRuler(c, left, top, bandW);
        }

        /** `DialBar`'s ruler: notches from 3 dp, 12 dp apart, lit under the pointer. */
        private void drawRuler(Canvas c, float left, float top, float bandW) {
            final float d = density;
            final float cx = left + bandW * 0.5f;
            final float pitch = 12f * d;
            final float unit = 14f * d;
            final float pos = (ev + 2f) / 4f * 96f;
            final float tickTop = top + 3f * d;
            final int first = Math.max(0, (int) Math.floor(pos - (cx - left) / pitch) - 1);
            final int last = Math.min(96, (int) Math.ceil(pos + (left + bandW - cx) / pitch) + 1);
            for (int i = first; i <= last; ++i) {
                final float x = cx + (i - pos) * pitch;
                if (x < left - pitch || x > left + bandW + pitch) continue;
                final float n = Math.abs(x - cx) / unit;
                final float f = (float) Math.pow(Math.max(0f, 1f - Math.min(1f, n)), 1.5f);
                final float g = (float) Math.exp(-(n / 2.2f) * (n / 2.2f));
                final boolean major = i % 4 == 0;
                final float m = Math.max(major ? 1f : 0f, f);
                final float h = Math.min((6f + 3f * m + 1.5f + 4.5f * g + 10f * f) * d, 14f * d);
                final float halfW = (0.9f + 0.5f * m + 1.2f * f) * d;
                final float hot = Math.min(1f, 0.60f * f + 0.60f * g);
                final float lit = Math.max((0.82f + 0.18f * m)
                        * Math.min(1f, 0.20f + 0.50f * f + 0.30f * g), 0.30f);
                p.setColor(blend(ink3, accent, hot));
                p.setAlpha(Math.round(lit * 255f));
                r.set(x - halfW, tickTop, x + halfW, tickTop + h);
                c.drawRoundRect(r, halfW, halfW, p);
            }
            p.setAlpha(255);
        }

        /** `DialBar`'s track: 3 dp rail, 9 ticks, 5 numbers, a round thumb. */
        private void drawTrack(Canvas c, float left, float top, float bandW) {
            final float d = density;
            final float x0 = left + 9f * d, x1 = left + bandW - 9f * d;
            final float y = top + 9f * d;
            final float half = 1.5f * d;
            final float frac = Math.max(0f, Math.min(1f, (ev + 2f) / 4f));
            final float thumbX = x0 + (x1 - x0) * frac;

            p.setShader(null);
            p.setAlpha(255);
            p.setColor(argb(ink, 0.10f));
            r.set(x0, y - half, x1, y + half);
            c.drawRoundRect(r, half, half, p);
            p.setColor(accent);
            r.set(x0, y - half, Math.max(x0, thumbX), y + half);
            c.drawRoundRect(r, half, half, p);

            final float tickTop = top + 18f * d;
            for (int i = 0; i <= 8; ++i) {
                final float x = x0 + (x1 - x0) * i / 8f;
                final boolean major = (i % 2) == 0;
                p.setColor(ink3);
                p.setAlpha(major ? 0xDC : 0xA8);
                final float th = (major ? 3.5f : 2f) * d;
                r.set(x - 0.5f * d, tickTop, x + 0.5f * d, tickTop + th);
                c.drawRoundRect(r, 0.5f * d, 0.5f * d, p);
            }
            p.setAlpha(255);

            final String[] marks = {"-2.00", "-1.00", "0.00", "1.00", "2.00"};
            final float baseline = top + 29f * d;
            for (int i = 0; i < marks.length; ++i) {
                final float x = x0 + (x1 - x0) * i / (marks.length - 1f);
                A.drawText(c, marks[i], i == 0 ? x0 : i == 4 ? x1 : x, baseline,
                        6.5f * d, A.sans, ink3,
                        i == 0 ? Paint.Align.LEFT
                                : i == 4 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            }

            final float radius = 7f * d;
            p.setColor(tint);
            c.drawCircle(thumbX, y, radius + 1.5f * d, p);
            p.setColor(accent);
            c.drawCircle(thumbX, y, radius, p);
        }

        private int blend(int from, int to, float t) {
            final float k = Math.max(0f, Math.min(1f, t));
            final int rr = Math.round(((from >> 16) & 0xFF)
                    + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * k);
            final int gg = Math.round(((from >> 8) & 0xFF)
                    + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * k);
            final int bb = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
            return 0xFF000000 | (rr << 16) | (gg << 8) | bb;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    startEv = ev;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final float dx = e.getX() - downX;
                    final float dy = e.getY() - downY;
                    if (!moved && Math.abs(dx) > D(4) && Math.abs(dx) > Math.abs(dy)) {
                        // **Only a horizontal drag belongs to this view.** A
                        // vertical one is the page scrolling; claiming the
                        // gesture on DOWN made the whole strip a dead zone.
                        moved = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (!moved) return true;
                    float next;
                    if (!track) {
                        next = startEv - dx / D(72);
                    } else {
                        final float inner = getWidth() - D(28);
                        next = -2f + Math.max(0f, Math.min(1f, (e.getX() - D(14)) / inner)) * 4f;
                    }
                    next = Math.max(-2f, Math.min(2f, Math.round(next * 20f) / 20f));
                    if (Math.abs(next - ev) > 1e-4f) { ev = next; invalidate(); }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    final boolean tap = !moved;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if (tap) {
                        final long now = android.os.SystemClock.uptimeMillis();
                        if (now - lastTap < 320) {
                            ev = 0f;
                            invalidate();
                            host.toast("曝光预览已复位 · 0.00 EV");
                            lastTap = 0;
                            return true;
                        }
                        lastTap = now;
                    } else {
                        lastTap = 0;
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    lastTap = 0;
                    return true;
            }
            return true;
        }
    }

    // ── rows ──────────────────────────────────────────────────────────────
    private LinearLayout rowBase() {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(D(20), P(13), D(20), P(13));
        row.setMinimumHeight(D(52));
        return row;
    }

    private LinearLayout textBlock(String title, String sub, int titleColor) {
        return textBlock(title, sub, titleColor, false);
    }

    private LinearLayout textBlock(String title, String sub, int titleColor, boolean monoSub) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(txt(title, 15, titleColor, MED));
        if (sub != null && !sub.isEmpty()) {
            final TextView s = txt(sub, 12, ink2, monoSub ? MONO : 0);
            s.setLineSpacing(P(2), 1.5f);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = P(3);
            box.addView(s, lp);
        }
        return box;
    }

    private LinearLayout row(String title, String sub, String value, boolean monoValue,
                             boolean chevron, Runnable tap) {
        final LinearLayout row = rowBase();
        row.setBackground(press());
        row.addView(textBlock(title, sub, ink), new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null && !value.isEmpty()) {
            final TextView v = txt(value, 13, ink2, monoValue ? (MONO | TNUM) : 0);
            v.setGravity(Gravity.END);
            v.setPadding(D(12), 0, 0, 0);
            row.addView(v, new LinearLayout.LayoutParams(-2, -2));
        }
        if (chevron) {
            final TextView c = txt("›", 15, ink3, 0);
            c.setPadding(D(7), 0, 0, 0);
            row.addView(c);
        }
        if (tap != null) row.setOnClickListener(v -> tap.run());
        else row.setClickable(false);
        return row;
    }

    private LinearLayout switchRow(String title, String sub, boolean on,
                                   java.util.function.Consumer<Boolean> set) {
        final LinearLayout row = rowBase();
        row.setBackground(press());
        row.addView(textBlock(title, sub, ink), new LinearLayout.LayoutParams(0, -2, 1f));
        final BlockToggle sw = new BlockToggle(getContext());
        sw.set(on, false);
        sw.setContentDescription(Lang.t(title));
        final Runnable flip = () -> {
            final boolean next = !sw.isOn();
            sw.set(next, true);
            set.accept(next);
        };
        sw.onTap(flip);
        row.setOnClickListener(v -> flip.run());
        row.addView(sw, new LinearLayout.LayoutParams(D(42), D(22)));
        return row;
    }

    /** Title, note, then a control that lives under them (segmented, preview). */
    private LinearLayout stack(String title, String sub, View control) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(D(20), P(13), D(20), P(13));
        box.addView(textBlock(title, sub, ink), new LinearLayout.LayoutParams(-1, -2));
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = D(10);
        box.addView(control, lp);
        return box;
    }

    private void section(LinearLayout body, int index, String cn, String en, boolean first) {
        if (!first) {
            body.addView(space(D(26)));
            final View rule = new View(getContext());
            rule.setBackgroundColor(hairline);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, D(1)));
            lp.leftMargin = D(20);
            lp.rightMargin = D(20);
            body.addView(rule, lp);
            body.addView(space(D(24)));
        }
        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(D(20), 0, D(20), P(10));
        head.addView(txt(String.format(Locale.US, "%02d", index), 11.5f, accent, MONO | SEMI | TNUM));
        head.addView(hspace(D(7)));
        head.addView(txt(cn, 11.5f, ink, MED));
        head.addView(hspace(D(9)));
        head.addView(txt(en, 11.5f, ink3, MONO | TRACKED));
        body.addView(head, new LinearLayout.LayoutParams(-1, -2));
    }

    private View space(int h) {
        final View v = new View(getContext());
        v.setLayoutParams(new LinearLayout.LayoutParams(1, h));
        return v;
    }

    private View hspace(int w) {
        final View v = new View(getContext());
        v.setLayoutParams(new LinearLayout.LayoutParams(w, 1));
        return v;
    }

    private View hair() {
        final View v = new View(getContext());
        v.setBackgroundColor(hairline);
        return v;
    }

    // ── header ────────────────────────────────────────────────────────────
    private LinearLayout header(String title, String tag, Runnable back, boolean done) {
        final LinearLayout wrap = new LinearLayout(getContext());
        wrap.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout h = new LinearLayout(getContext());
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(D(6), 0, D(10), 0);
        h.setMinimumHeight(D(54));

        final LinearLayout left = new LinearLayout(getContext());
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        final TextView arrow = txt("<", 16, ink, MONO);
        arrow.setPadding(D(10), 0, D(6), 0);
        left.addView(arrow);
        final TextView t = txt(title, 16, ink, SEMI);
        left.addView(t);
        left.setOnClickListener(v -> back.run());
        h.addView(left, new LinearLayout.LayoutParams(0, -1, 1f));

        if (done) {
            final TextView ok = txt("完成", 14.5f, accent, MED);
            ok.setPadding(D(14), 0, D(4), 0);
            ok.setGravity(Gravity.CENTER_VERTICAL);
            ok.setOnClickListener(v -> back.run());
            h.addView(ok, new LinearLayout.LayoutParams(-2, -1));
        } else if (tag != null) {
            final TextView g = txt(tag, 10, ink3, MONO | TRACKED);
            h.addView(g);
        }
        wrap.addView(h, new LinearLayout.LayoutParams(-1, -2));
        wrap.addView(hair(), new LinearLayout.LayoutParams(-1, Math.max(1, D(1))));
        return wrap;
    }

    // ── build / refresh ───────────────────────────────────────────────────
    private Snapshot last;

    void begin() {
        rootPage.removeAllViews();
        final Snapshot s = host.snap();
        last = s;
        rootPage.addView(header("设置", null, this::closeSelf, true), new LinearLayout.LayoutParams(-1, -2));
        scroll = new PaneScroll(getContext());
        scroll.setVerticalScrollBarEnabled(false);
        body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, D(20), 0, D(44));
        scroll.addView(body, new LinearLayout.LayoutParams(-1, -2));
        rootPage.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        // **The chrome only.** The sixty rows are built by the first
        // `refresh()`, which the activity calls after the corner transition
        // has started -- filling here would put the build between the tap and
        // the first moving frame.
    }

    /** Re-reads everything. Safe to call while open: the scroll position holds. */
    void refresh() {
        final Snapshot s = host.snap();
        last = s;
        final boolean wasDark = dark;
        dark = s.dark;
        sc = clampScale(s.fontScale);
        motion = s.anim;
        retint();
        if (wasDark != dark) setBackgroundColor(bg);
        rootPage.setBackgroundColor(bg);
        if (scroll != null) scroll.setBackgroundColor(bg);
        buildRoot(s);
        if (openSub != null) {
            buildSub(s, openSub, false);
            subLayer.removeAllViews();
            subLayer.addView(subPage, new FrameLayout.LayoutParams(-1, -1));
            subPage.setTranslationX(0f);
        }
    }

    private void buildRoot(Snapshot s) {
        if (body == null) return;
        final float keep = scroll == null ? 0f : scroll.posFloat();
        body.removeAllViews();

        section(body, 1, "外观", "APPEARANCE", true);
        body.addView(row("外观与主题", null, s.appearance, false, true, () -> push("appearance")));
        body.addView(row("语言", "界面文字，改完需要重新打开应用", s.langValue, false, true,
                this::showLangSheet));

        final SegBar orient = new SegBar(getContext(),
                new String[]{"跟随系统", "竖屏", "横屏"}, s.orientation);
        orient.onPick(host::setOrientation);
        body.addView(stack("屏幕方向", "横屏时画布在左，参数在右", orient));

        final SegBar slider = new SegBar(getContext(), new String[]{"尺子", "轨道"},
                s.sliderTrack ? 1 : 0);
        final ExposureStrip strip = new ExposureStrip(getContext());
        strip.setTrack(s.sliderTrack);
        slider.onPick(i -> {
            strip.setTrack(i == 1);
            host.setSliderTrack(i == 1);
        });
        final LinearLayout sliderBox = new LinearLayout(getContext());
        sliderBox.setOrientation(LinearLayout.VERTICAL);
        sliderBox.addView(slider, new LinearLayout.LayoutParams(-1, D(36)));
        final LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(-1, -2);
        stripLp.topMargin = D(8);
        final LinearLayout stripWrap = new LinearLayout(getContext());
        stripWrap.setOrientation(LinearLayout.VERTICAL);
        stripWrap.setBackgroundColor(tint);
        stripWrap.setPadding(0, 0, 0, 0);
        stripWrap.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        sliderBox.addView(stripWrap, stripLp);
        body.addView(stack("滑杆样式",
                "尺子 = 原来的样子；轨道 = 拇指跟手，刻度印在下面", sliderBox));

        body.addView(switchRow("界面动画",
                "文字逐字、边框、滑竿刻度、相纸条、页面转场；关掉更快",
                s.anim, on -> host.setToggle("anim", on)));
        // **The one sound the app makes.** A detent click under the thumb while
        // a slider or a dial is dragged; off is silent for every bar at once.
        body.addView(switchRow("滑杆声音", "拖滑杆、拨盘时的咔哒声", s.dialSound,
                on -> host.setToggle("dialSound", on)));

        section(body, 2, "预览", "PREVIEW", false);
        body.addView(switchRow("直方图", "叠在画布左上角的分布",
                s.histogram, on -> host.setToggle("histogram", on)));
        body.addView(row("HDR 屏幕预览", s.hdrSub, s.hdrTag, true, true, this::showHdrSheet));
        body.addView(switchRow("原图提亮", "看原图时抬亮暗部；关掉更接近解码本身",
                s.rawLift, on -> host.setToggle("rawLift", on)));
        body.addView(switchRow("镜头配置文件",
                "按 EXIF 的机身和镜头名查 Lensfun 数据库，自动校正畸变；文件自带的模型优先",
                s.lens, on -> host.setToggle("lens", on)));

        section(body, 3, "工作区", "WORKSPACE", false);
        body.addView(switchRow("同名 JPG 的位置",
                "导入 RAW 时读同目录同名 JPG 的位置，导出 JPEG 写回；DNG 母版不带位置",
                s.jpgGps, on -> host.setToggle("jpgGps", on)));
        body.addView(row("预设", s.presetSub, s.presetValue, true, true, host::openPresets));
        // **What the app keeps of everything it imported.** One private copy per
        // photograph, full size, because a picker grant can die with the process;
        // deleting a chip now takes its copy with it, and this row is where the
        // rest can be seen and cleared.
        body.addView(row("导入缓存", s.importCacheSub, s.importCacheValue, true, true,
                this::showImportCacheSheet));
        body.addView(row("重置新手提示", "重新看一遍取景器、观片台与上传引导", null, false, true, () -> {
            host.resetGuides();
            host.toast("■ 已重置全部新手提示");
        }));
        body.addView(rescanRow(s));

        section(body, 4, "关于", "ABOUT", false);
        body.addView(row("版本", null, s.version, true, true, () -> push("diagnostics")));
        body.addView(row("检查更新", null, s.updateValue, true, true, host::checkUpdate));
        body.addView(switchRowMono("驱动报告", s.driverSub, s.driverReport,
                on -> host.setToggle("driverReport", on)));
        body.addView(row("反馈群", "微信群 / QQ 群", null, false, true, this::showFeedback));
        body.addView(row("开源许可", "引擎、移植与字体", null, false, true, () -> push("licences")));

        final TextView foot = txt("SpektraLab Android · " + s.version, 11, ink3, MONO);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, D(36), 0, D(8));
        body.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        if (scroll != null) scroll.restorePos(keep);
    }

    private LinearLayout switchRowMono(String title, String sub, boolean on,
                                       java.util.function.Consumer<Boolean> set) {
        final LinearLayout row = rowBase();
        row.setBackground(press());
        row.addView(textBlock(title, sub, ink, true), new LinearLayout.LayoutParams(0, -2, 1f));
        final BlockToggle sw = new BlockToggle(getContext());
        sw.set(on, false);
        sw.setContentDescription(Lang.t(title));
        final Runnable flip = () -> {
            final boolean next = !sw.isOn();
            sw.set(next, true);
            set.accept(next);
        };
        sw.onTap(flip);
        row.setOnClickListener(v -> flip.run());
        row.addView(sw, new LinearLayout.LayoutParams(D(42), D(22)));
        return row;
    }

    // ── the rescan row, with a bar that is only as honest as the scan ─────
    private View rescanRow(Snapshot s) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(press());
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(D(20), P(13), D(20), P(13));
        row.setMinimumHeight(D(52));
        row.addView(textBlock("重新扫描相册",
                "在系统相册里删完照片后，重新读一遍", ink), new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView value = txt(s.rescanValue, 13, ink2, MONO | TNUM);
        value.setGravity(Gravity.END);
        value.setPadding(D(12), 0, 0, 0);
        row.addView(value);
        final TextView chev = txt("›", 15, ink3, 0);
        chev.setPadding(D(7), 0, 0, 0);
        row.addView(chev);
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));

        final FrameLayout track = new FrameLayout(getContext());
        track.setBackgroundColor(tint);
        track.setVisibility(View.GONE);
        final View fill = new View(getContext());
        fill.setBackgroundColor(accent);
        track.addView(fill, new FrameLayout.LayoutParams(0, -1));
        final LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(-1, Math.max(1, D(2)));
        trackLp.leftMargin = D(20);
        trackLp.rightMargin = D(20);
        trackLp.bottomMargin = D(2);
        box.addView(track, trackLp);

        final Runnable start = () -> runRescan(value, track, fill);
        row.setOnClickListener(v -> start.run());
        box.setClickable(false);
        return box;
    }

    private boolean rescanRunning;
    private android.animation.ValueAnimator rescanAnim;

    private void runRescan(TextView value, View track, View fill) {
        if (rescanRunning) return;
        rescanRunning = true;
        track.setVisibility(View.VISIBLE);
        value.setTextColor(accent);
        value.setText("000/…");
        if (rescanAnim != null) rescanAnim.cancel();
        rescanAnim = android.animation.ValueAnimator.ofFloat(0f, 0.82f);
        rescanAnim.setDuration(motion ? 1500 : 1);
        rescanAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        rescanAnim.addUpdateListener(a -> {
            final float f = (Float) a.getAnimatedValue();
            final float w = track.getWidth();
            final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fill.getLayoutParams();
            lp.width = Math.round(w * f);
            fill.setLayoutParams(lp);
        });
        rescanAnim.start();
        host.rescan(count -> {
            if (rescanAnim != null) rescanAnim.cancel();
            final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fill.getLayoutParams();
            lp.width = Math.max(2, track.getWidth());
            fill.setLayoutParams(lp);
            value.setTextColor(ink2);
            value.setText(count > 0 ? Lang.f("已同步 %d 张", count) : Lang.t("已同步"));
            rescanRunning = false;
            postDelayed(() -> track.setVisibility(View.GONE), motion ? 700 : 0);
        });
    }

    private void closeSelf() { host.close(); }

    // ---- probe hooks ----------------------------------------------------
    // Reachable only from the offscreen probe (no button calls them). The
    // sheets are the three surfaces a screenshot can otherwise never see.

    void probeSheet(String which) {
        if ("hdr".equals(which)) showHdrSheet();
        else if ("feedback".equals(which)) showFeedback();
        else if ("lang".equals(which)) showLangSheet();
    }

    void probeCloseOverlay() { closeOverlay(false); }

    void probeScroll(int y) { if (scroll != null) scroll.scrollToPos(y); }

    /** The paper this page is drawn on: the system bars have to match it. */
    int bgColor() { return bg; }

    int probeContentHeight() {
        return body == null ? 0 : body.getMeasuredHeight();
    }

    // ── pushed subpages ───────────────────────────────────────────────────
    private void push(String id) {
        if (id.equals(openSub)) return;
        closeOverlay(false);
        openSub = id;
        buildSub(host.snap(), id, true);
        subLayer.removeAllViews();
        subLayer.addView(subPage, new FrameLayout.LayoutParams(-1, -1));
        final int w = Math.max(1, getWidth() > 0 ? getWidth()
                : getResources().getDisplayMetrics().widthPixels);
        subLayer.setVisibility(View.VISIBLE);
        veil.setVisibility(View.VISIBLE);
        subPage.setTranslationX(w);
        veil.setAlpha(0f);
        final int d = motion ? 320 : 0;
        rootPage.animate().translationX(-w * 0.24f).setDuration(d).setInterpolator(EASE).start();
        veil.animate().alpha(1f).setDuration(d).start();
        subPage.animate().translationX(0f).setDuration(d).setInterpolator(EASE).start();
    }

    private void pop() {
        if (openSub == null) return;
        openSub = null;
        final int w = Math.max(1, getWidth());
        final int d = motion ? 320 : 0;
        subPage.animate().translationX(w).setDuration(d).setInterpolator(EASE)
                .withEndAction(() -> {
                    subLayer.removeAllViews();
                    subLayer.setVisibility(View.GONE);
                }).start();
        veil.animate().alpha(0f).setDuration(d)
                .withEndAction(() -> veil.setVisibility(View.GONE)).start();
        rootPage.animate().translationX(0f).setDuration(d).setInterpolator(EASE).start();
    }

    /** True when the page consumed the back press. */
    boolean handleBack() {
        if (openOverlay != null) { closeOverlay(true); return true; }
        if (openSub != null) { pop(); return true; }
        return false;
    }

    /** Back to the root, with no animation: used when the page is closed. */
    void reset() {
        closeOverlay(false);
        if (openSub != null) {
            openSub = null;
            subLayer.removeAllViews();
            subLayer.setVisibility(View.GONE);
            veil.setVisibility(View.GONE);
            rootPage.setTranslationX(0f);
        }
        if (scroll != null) scroll.scrollToPos(0);
    }

    boolean isSubOpen() { return openSub != null; }
    String openSub() { return openSub; }

    /** Used by the probe: open a page without an activity. */
    void showSection(String id) {
        if (id == null) { if (openSub != null) pop(); return; }
        push(id);
    }

    private void buildSub(Snapshot s, String id, boolean reset) {
        final float keep = (!reset && subScroll != null) ? subScroll.posFloat() : 0f;
        final String title = "appearance".equals(id) ? "外观与主题"
                : "diagnostics".equals(id) ? "关于与诊断" : "开源许可";
        final String tag = "appearance".equals(id) ? "APPEARANCE"
                : "diagnostics".equals(id) ? "DIAGNOSTICS" : "LICENCES";

        final FrameLayout frame = new FrameLayout(getContext());
        frame.setBackgroundColor(bg);
        final LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(header(title, tag, this::pop, false), new LinearLayout.LayoutParams(-1, -2));
        subScroll = new PaneScroll(getContext());
        subScroll.setVerticalScrollBarEnabled(false);
        subBody = new LinearLayout(getContext());
        subBody.setOrientation(LinearLayout.VERTICAL);
        subBody.setPadding(0, D(20), 0, D(44));
        subScroll.addView(subBody, new LinearLayout.LayoutParams(-1, -2));
        column.addView(subScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        frame.addView(column, new FrameLayout.LayoutParams(-1, -1));
        // **One structure line, never a shadow.** A pushed page casts no
        // elevation: with the page off-screen (or 1 px in) an elevation would
        // paint a grey band down the right edge of the screen behind it.
        final View edge = new View(getContext());
        edge.setBackgroundColor(hairline);
        frame.addView(edge, new FrameLayout.LayoutParams(Math.max(1, D(1)), -1, Gravity.LEFT));
        subPage = frame;

        if ("appearance".equals(id)) buildAppearance(s);
        else if ("diagnostics".equals(id)) { host.fillDevice(s); buildDiagnostics(s); }
        else buildLicences(s);

        subScroll.restorePos(keep);
    }

    private PaneScroll subScroll;
    private LinearLayout subBody;

    private void buildAppearance(Snapshot s) {
        final LinearLayout note = new LinearLayout(getContext());
        note.setOrientation(LinearLayout.HORIZONTAL);
        note.setBackgroundColor(tint);
        final View bar = new View(getContext());
        bar.setBackgroundColor(accent);
        note.addView(bar, new LinearLayout.LayoutParams(D(2), -1));
        final TextView n = txt("现在用的是这一套，换另一套要重新打开应用；照片和参数会保留。",
                12.5f, ink2, 0);
        n.setLineSpacing(P(2), 1.6f);
        n.setPadding(D(14), P(12), D(14), P(12));
        note.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        final LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
        noteLp.leftMargin = D(20);
        noteLp.rightMargin = D(20);
        subBody.addView(note, noteLp);
        subBody.addView(space(D(24)));

        section(subBody, 1, "字号", "TYPE SIZE", true);
        for (int i = 0; i < SIZES.length; ++i) {
            final float v = SIZES[i];
            final boolean sel = Math.abs(v - sc) < 0.005f;
            subBody.addView(pickRow(SIZE_NAMES[i], SIZE_NOTES[i], sel, null, () -> {
                if (Math.abs(v - sc) < 0.005f) return;
                host.setFontScale(v);
                refresh();
            }));
        }

        final LinearLayout spec = new LinearLayout(getContext());
        spec.setOrientation(LinearLayout.VERTICAL);
        spec.setBackgroundColor(tint);
        spec.setPadding(D(14), P(12), D(14), P(12));
        spec.addView(txt("LIVE SPECIMEN · 实时字号预览", 9.5f, ink3, MONO | TRACKED));

        final TextView l1 = txt("KODAK PORTRA 400 · 曝光 +0.35 EV", 13, ink, MONO | MED | TNUM);
        final LinearLayout.LayoutParams l1lp = new LinearLayout.LayoutParams(-1, -2);
        l1lp.topMargin = D(6);
        spec.addView(l1, l1lp);

        final TextView l2 = txt("暗房显影参数预览 — 行距与正文按比例同步缩放", 12, ink2, 0);
        l2.setLineSpacing(P(2), 1.5f);
        final LinearLayout.LayoutParams l2lp = new LinearLayout.LayoutParams(-1, -2);
        l2lp.topMargin = P(4);
        spec.addView(l2, l2lp);
        final LinearLayout.LayoutParams specLp = new LinearLayout.LayoutParams(-1, -2);
        specLp.topMargin = D(16);
        specLp.leftMargin = D(20);
        specLp.rightMargin = D(20);
        subBody.addView(spec, specLp);

        section(subBody, 2, "配色", "PALETTE", false);
        subBody.addView(pickRow("蓝白", "纸白面板 · 克莱因蓝", !s.dark,
                swatch(false), () -> {
                    if (!s.dark) return;
                    host.setDark(false);
                    refresh();
                }));
        subBody.addView(pickRow("暗黑 · 黑橙", "近黑面板 · 橙色强调", s.dark,
                swatch(true), () -> {
                    if (s.dark) return;
                    host.setDark(true);
                    refresh();
                }));

        if (s.pendingRestart) {
            final TextView re = txt("立即重新打开", 13.5f, dark ? 0xFF0A0A0B : 0xFFFFFFFF, MED);
            re.setGravity(Gravity.CENTER);
            re.setBackgroundColor(accent);
            re.setOnClickListener(v -> host.restart());
            final LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, D(46));
            rlp.leftMargin = D(20);
            rlp.rightMargin = D(20);
            rlp.topMargin = D(28);
            subBody.addView(re, rlp);
            final TextView hint = txt("保存当前照片、参数和摆位，然后重建界面。", 12, ink2, 0);
            hint.setGravity(Gravity.CENTER);
            final LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
            hlp.topMargin = D(8);
            subBody.addView(hint, hlp);
        }
    }

    private View swatch(boolean darkOne) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.HORIZONTAL);
        final View a = new View(getContext());
        a.setBackgroundColor(darkOne ? 0xFF0A0A0B : 0xFFFAFAF8);
        final View b = new View(getContext());
        b.setBackgroundColor(darkOne ? 0xFFFF6A00 : 0xFF0038A8);
        box.addView(a, new LinearLayout.LayoutParams(0, -1, 1f));
        box.addView(b, new LinearLayout.LayoutParams(D(10), -1));
        final android.graphics.drawable.GradientDrawable edge = new android.graphics.drawable.GradientDrawable();
        edge.setColor(0x00000000);
        edge.setStroke(Math.max(1, Math.round(density)), darkOne ? 0x24FFFFFF : 0x1F000000);
        box.setBackground(edge);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(D(28), D(20));
        lp.rightMargin = D(12);
        box.setLayoutParams(lp);
        return box;
    }

    private LinearLayout pickRow(String title, String sub, boolean selected,
                                 View extra, Runnable tap) {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final android.graphics.drawable.StateListDrawable bg =
                new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},
                new android.graphics.drawable.ColorDrawable(tint));
        bg.addState(new int[0], new android.graphics.drawable.ColorDrawable(
                selected ? accentSoft : 0x00000000));
        row.setBackground(bg);

        final View bar = new View(getContext());
        bar.setBackgroundColor(selected ? accent : 0x00000000);
        row.addView(bar, new LinearLayout.LayoutParams(D(2), -1));

        final LinearLayout inner = new LinearLayout(getContext());
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(D(14), P(13), D(14), P(13));
        inner.addView(textBlock(title, sub, ink), new LinearLayout.LayoutParams(-1, -2));
        row.addView(inner, new LinearLayout.LayoutParams(0, -2, 1f));

        if (extra != null) row.addView(extra);
        if (selected) {
            final TextView tick = txt("✓", 15, accent, MONO | SEMI);
            tick.setPadding(0, 0, D(14), 0);
            row.addView(tick);
        }
        row.setOnClickListener(v -> tap.run());
        return row;
    }

    // ── 关于与诊断 ────────────────────────────────────────────────────────
    private void buildDiagnostics(Snapshot s) {
        section(subBody, 1, "本机", "DEVICE", true);
        info("GPU", s.gpu, true);
        info("可导入", s.importMp, true);

        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(tint);
        box.setPadding(D(14), P(12), D(14), P(12));
        engineLine(box, "引擎", s.engine);
        final LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(-1, -2);
        g.topMargin = P(10);
        final LinearLayout second = new LinearLayout(getContext());
        second.setOrientation(LinearLayout.VERTICAL);
        engineLine(second, "第二引擎", s.engine2);
        box.addView(second, g);
        final LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.leftMargin = D(20);
        blp.rightMargin = D(20);
        blp.topMargin = D(12);
        subBody.addView(box, blp);

        info("兼容策略", s.compat, true);
        if (s.selfHeal != null && !s.selfHeal.isEmpty()) info("自愈", s.selfHeal, false);

        section(subBody, 2, "维护", "SUPPORT", false);
        subBody.addView(row("诊断：像素上限 / 驱动绑定", s.debugLine, null, false, true,
                host::openDriverSheet));
        subBody.addView(row("记录号", s.record + " · 点一下复制", null, false, true,
                host::copyRecord));
        subBody.addView(row("发送最近的步骤", "把这次的操作记录交给开发者", null, false, true,
                host::sendSteps));
        subBody.addView(row("诊断包", "设备 / 兼容策略 / GPU 能力 / 帧统计", null, false, true,
                host::sendBundle));
        subBody.addView(row("实况容器",
                "只写 v2 / 只写 v1 —— 相册不显示徽标时换一种再导一次",
                s.liveValue, false, true, host::openLiveSheet));
    }

    private void engineLine(LinearLayout box, String label, String value) {
        box.addView(txt(label, 10, ink3, MONO | TRACKED));
        final TextView v = txt(value, 12, ink, MONO | TNUM);
        v.setLineSpacing(P(1), 1.35f);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = P(2);
        box.addView(v, lp);
    }

    private void info(String key, String value, boolean mono) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(D(20), P(11), D(20), P(11));
        box.addView(txt(key, 10, ink3, MONO | TRACKED));
        final TextView v = txt(value, mono ? 13 : 12.5f, ink, mono ? (MONO | TNUM) : 0);
        v.setLineSpacing(P(2), 1.4f);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = P(3);
        box.addView(v, lp);
        subBody.addView(box, new LinearLayout.LayoutParams(-1, -2));
    }

    // ── 开源许可 ──────────────────────────────────────────────────────────
    private void buildLicences(Snapshot s) {
        section(subBody, 1, "致谢与引擎", "CREDITS", true);
        credit("物理模型与数据", "CC BY-SA 4.0",
                "spektrafilm — Andrea Volpato。胶片过程模型、实测彩色 profile 与放大 LUT，"
                        + "原实现为 Python + Metal，以 CC BY-SA 4.0 分发。");
        credit("原生移植", "GPL-3.0-or-later",
                "SpektraLab — Hanze Qiu。把上面的引擎重写成 C++ / Metal 并做出 macOS 应用，"
                        + "以 GPL-3.0-or-later 分发；本仓库的上游即其 vulkan-engine-1.3.4。");
        credit("第二引擎 — Fotufilm", "Apache-2.0 / CC BY-SA 4.0",
                "Fotufilm — MUAStudio Inc.（fotufilm.com）。引擎代码以 Apache-2.0 分发；"
                        + "47 支胶片的 profile 与光谱样本以 CC BY-SA 4.0 分发，保留其版权、注明改动。"
                        + "本应用通过自己的 C++ 宿主调用它。");
        credit("Android / Vulkan 移植", "GPL-3.0-or-later",
                "本仓库。Vulkan 后端、JNI、界面、分带渲染与显存管理、色相校正标定，"
                        + "同样以 GPL-3.0-or-later 分发。");
        credit("字体", "OFL 1.1",
                "Inter（SIL Open Font License 1.1）；中文为 OPPO Sans，随应用一并分发。");

        section(subBody, 2, "全文", "LICENCE", false);
        subBody.addView(row("在仓库里读 LICENSE",
                "GPL-3.0-or-later、CC BY-SA 4.0、Apache-2.0", null, false, true, host::openLicence));
        subBody.addView(row("二次开发与 AI 声明", "改了就发：AI-NOTICE.md",
                null, false, true, host::openAiNotice));
    }

    private void credit(String title, String chip, String body) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(D(20), P(14), D(20), P(6));
        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(txt(title, 15, ink, MED));
        final TextView c = txt(chip, 9.5f, ink2, MONO);
        final android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
        bgd.setColor(tint);
        c.setBackground(bgd);
        c.setPadding(D(6), D(2), D(6), D(2));
        final LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = D(8);
        head.addView(c, clp);
        box.addView(head, new LinearLayout.LayoutParams(-1, -2));
        final TextView b = txt(body, 12.5f, ink2, 0);
        b.setLineSpacing(P(2), 1.6f);
        final LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = P(6);
        box.addView(b, blp);
        subBody.addView(box, new LinearLayout.LayoutParams(-1, -2));
    }

    // ── overlays ──────────────────────────────────────────────────────────
    private static final class MaxBox extends FrameLayout {
        private final float frac;
        MaxBox(Context c, float frac) { super(c); this.frac = frac; setClipChildren(true); }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            final int maxH = Math.max(1, Math.round(MeasureSpec.getSize(hSpec) * frac));
            final View c = getChildAt(0);
            if (c == null) { setMeasuredDimension(w, maxH); return; }
            c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int natural = c.getMeasuredHeight();
            if (natural > maxH) {
                c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY));
                natural = maxH;
            }
            setMeasuredDimension(w, natural);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            if (getChildCount() > 0) {
                getChildAt(0).layout(0, 0, r - l, getChildAt(0).getMeasuredHeight());
            }
        }
    }

    private int overlayGen;

    private void openOverlay(FrameLayout back) {
        ++overlayGen;
        overlayLayer.removeAllViews();
        overlayLayer.addView(back, new FrameLayout.LayoutParams(-1, -1));
        overlayLayer.setVisibility(View.VISIBLE);
        overlayLayer.setAlpha(0f);
        openOverlay = back;
        overlayLayer.animate().alpha(1f).setDuration(motion ? 220 : 0).start();
        final View content = back.getChildCount() > 0 ? back.getChildAt(0) : null;
        if (content != null && content instanceof View) {
            content.setTranslationY(motion ? D(24) : 0f);
            content.setAlpha(motion ? 0f : 1f);
            content.animate().translationY(0f).alpha(1f)
                    .setDuration(motion ? 300 : 0).setInterpolator(EASE).start();
        }
    }

    private void closeOverlay(boolean animate) {
        if (openOverlay == null) return;
        final int gen = ++overlayGen;
        final View content = ((FrameLayout) openOverlay).getChildCount() > 0
                ? ((FrameLayout) openOverlay).getChildAt(0) : null;
        openOverlay = null;
        if (!animate || !motion) {
            overlayLayer.removeAllViews();
            overlayLayer.setVisibility(View.GONE);
            overlayLayer.setAlpha(1f);
            return;
        }
        overlayLayer.animate().alpha(0f).setDuration(180).start();
        if (content != null) {
            content.animate().translationY(D(18)).alpha(0f).setDuration(180).start();
        }
        postDelayed(() -> {
            if (gen != overlayGen) return;
            overlayLayer.removeAllViews();
            overlayLayer.setVisibility(View.GONE);
            overlayLayer.setAlpha(1f);
        }, 200);
    }

    private FrameLayout backdrop() {
        final FrameLayout back = new FrameLayout(getContext());
        back.setBackgroundColor(backdrop);
        back.setClickable(true);
        back.setOnClickListener(v -> closeOverlay(true));
        return back;
    }

    /**
     * A bottom sheet in the v3 language: a 2 dp accent cap, a header with the
     * page's own mono tag, then a scrollable body.
     */
    private PaneScroll sheetBody;
    private LinearLayout sheetColumn;

    private void sheet(String title, String tag, java.util.function.Consumer<LinearLayout> fill) {
        final FrameLayout back = backdrop();
        final MaxBox box = new MaxBox(getContext(), 0.86f);
        final LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(surface);
        // **A sheet is not a backdrop.** Without this, a tap on the note block
        // travels up to the backdrop's click listener and dismisses the sheet
        // the reader was still reading.
        col.setClickable(true);
        box.addView(col, new FrameLayout.LayoutParams(-1, -2));

        final View cap = new View(getContext());
        cap.setBackgroundColor(accent);
        col.addView(cap, new LinearLayout.LayoutParams(-1, D(2)));

        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(D(20), D(14), D(20), D(10));
        final LinearLayout words = new LinearLayout(getContext());
        words.setOrientation(LinearLayout.HORIZONTAL);
        words.setGravity(Gravity.CENTER_VERTICAL);
        words.addView(txt(title, 16, ink, SEMI));
        if (tag != null) {
            final TextView g = txt(tag, 10, accent, MONO | MED | TRACKED);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = D(10);
            words.addView(g, lp);
        }
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView close = txt("关闭", 13, ink2, 0);
        close.setPadding(D(14), D(6), 0, D(6));
        close.setOnClickListener(v -> closeOverlay(true));
        head.addView(close);
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        final PaneScroll pane = new PaneScroll(getContext());
        final LinearLayout body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(D(20), 0, D(20), D(24));
        pane.addView(body, new LinearLayout.LayoutParams(-1, -2));
        col.addView(pane, new LinearLayout.LayoutParams(-1, -2));
        sheetBody = pane;
        sheetColumn = body;

        fill.accept(body);
        back.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        openOverlay(back);
    }

    // ── HDR 预览强度 ──────────────────────────────────────────────────────
    private static final String[] HDR_KEYS = {"off", "0", "0.5", "0.8", "1.2", "1.6", "2.0"};
    private static final String[] HDR_NAMES = {
            "关（画布走 SDR）", "只还原高光 · 0 档", "轻微 · +0.5 档", "中等 · +0.8 档",
            "明亮 · +1.2 档", "很亮 · +1.6 档", "最亮 · +2.0 档（灯泡）"};
    private static final String[] HDR_TAGS = {
            "SDR", "0.0 EV", "+0.5 EV", "+0.8 EV", "+1.2 EV", "+1.6 EV", "+2.0 EV"};
    private static final int[][] HDR_PCT = {
            {100, 0}, {76, 24}, {68, 32}, {60, 40}, {50, 50}, {40, 60}, {30, 70}};

    private void showHdrSheet() {
        final Snapshot s = host.snap();
        sheet("HDR 预览强度",
                String.format(Locale.US, "HEADROOM %.1f EV", s.hdrHeadroom),
                body -> buildHdrBody(body, s));
    }

    private void buildHdrBody(LinearLayout body, Snapshot s) {
        final LinearLayout note = new LinearLayout(getContext());
        note.setOrientation(LinearLayout.VERTICAL);
        note.setBackgroundColor(tint);
        note.setPadding(D(14), P(12), D(14), P(12));
        final TextView n = txt(Lang.f(HDR_NOTE, s.hdrHeadroom, s.hdrHeadroom), 11.5f, ink2, 0);
        n.setLineSpacing(P(2), 1.55f);
        note.addView(n);
        body.addView(note, new LinearLayout.LayoutParams(-1, -2));
        if (!s.hdrSupported) {
            final TextView no = txt("这台屏幕没有 HDR 显示：档位仍会保存，导出的 Ultra HDR 文件在别处有效。",
                    12, ink3, 0);
            no.setLineSpacing(P(2), 1.5f);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = P(10);
            body.addView(no, lp);
        }

        int index = 0;
        for (int i = 0; i < HDR_KEYS.length; ++i) if (HDR_KEYS[i].equals(s.hdrKey)) index = i;

        final LinearLayout labels = new LinearLayout(getContext());
        labels.setOrientation(LinearLayout.HORIZONTAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        labels.addView(txt("SDR CONTAINER", 9.5f, ink3, MONO | TRACKED),
                new LinearLayout.LayoutParams(0, -2, 1f));
        labels.addView(txt("HDR SHOULDER · " + HDR_TAGS[index], 9.5f, accent, MONO | TRACKED));
        final LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
        llp.topMargin = D(16);
        body.addView(labels, llp);

        final LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(tint);
        final View sdr = new View(getContext());
        sdr.setBackgroundColor(argb(ink3, 0.45f));
        sdr.setLayoutParams(new LinearLayout.LayoutParams(0, -1, HDR_PCT[index][0]));
        final View shoulder = new View(getContext());
        shoulder.setBackgroundColor(accent);
        shoulder.setLayoutParams(new LinearLayout.LayoutParams(0, -1, HDR_PCT[index][1]));
        bar.addView(sdr);
        bar.addView(shoulder);
        final LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, D(6));
        blp.topMargin = D(6);
        body.addView(bar, blp);

        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = D(8);
        body.addView(space(1), alp);

        for (int i = 0; i < HDR_KEYS.length; ++i) {
            final String key = HDR_KEYS[i];
            final boolean sel = i == index;
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            final android.graphics.drawable.StateListDrawable bg =
                    new android.graphics.drawable.StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_pressed},
                    new android.graphics.drawable.ColorDrawable(tint));
            bg.addState(new int[0], new android.graphics.drawable.ColorDrawable(
                    sel ? accentSoft : 0x00000000));
            row.setBackground(bg);
            row.setPadding(0, P(12), 0, P(12));
            row.addView(txt(HDR_NAMES[i], 14, ink, MED), new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView tag = txt(HDR_TAGS[i], 11, sel ? accent : ink3, MONO | TNUM);
            tag.setPadding(D(10), 0, 0, 0);
            row.addView(tag);
            if (sel) {
                final View dot = new View(getContext());
                dot.setBackgroundColor(accent);
                final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(D(6), D(6));
                dlp.leftMargin = D(10);
                row.addView(dot, dlp);
            }
            row.setOnClickListener(v -> {
                host.setHdrKey(key);
                closeOverlay(true);
                refresh();
            });
            body.addView(row);
        }
    }

    // ── 语言 ──────────────────────────────────────────────────────────────
    private void showLangSheet() {
        final Snapshot s = host.snap();
        final String[] names = host.langNames();
        final String[] modes = host.langModes();
        sheet("语言 · LANGUAGE", null, body -> {
            final TextView note = txt("界面文字，改完需要重新打开应用；照片和参数会保留。", 12.5f, ink2, 0);
            note.setLineSpacing(P(2), 1.6f);
            body.addView(note);
            body.addView(space(D(12)));
            for (int i = 0; i < names.length; ++i) {
                final String mode = modes[i];
                final boolean sel = mode.equals(s.langMode);
                body.addView(pickRow(names[i], null, sel, null, () -> {
                    host.setLang(mode);
                    closeOverlay(true);
                    refresh();
                }));
            }
        });
    }

    /**
     * What the imported-originals cache holds, and the two ways to shrink it.
     *
     * <p>Unused copies are what a deleted chip leaves behind; they are the safe
     * half. The rows a frame still points at are the reason 照片已不可访问 went
     * away in 1.7.8, so clearing those is offered with its consequence in the
     * line under it rather than as a default.
     */
    private void showImportCacheSheet() {
        final Snapshot s = host.snap();
        sheet("导入缓存 · IMPORT CACHE", null, body -> {
            final TextView note = txt("导入时会把原文件整份复制到应用目录，这样相册收回权限之后这张照片还能打开。"
                    + "删除照片栏里的照片会连带删掉它那一份；下面的按钮清的是剩下的。", 12.5f, ink2, 0);
            note.setLineSpacing(P(2), 1.6f);
            body.addView(note);
            body.addView(space(D(12)));

            final TextView usage = txt(s.importCacheValue, 20, ink, MONO | SEMI);
            body.addView(usage);
            final TextView sub = txt(s.importCacheSub, 12, ink2, 0);
            body.addView(sub);
            body.addView(space(D(14)));

            body.addView(pickRow("清理未使用的副本",
                    "删掉照片之后留下的那些，清掉不影响照片栏", false,
                    null, () -> {
                        host.clearImportCache(false);
                        closeOverlay(true);
                    }));
            body.addView(pickRow("清理全部导入副本",
                    "照片栏里的照片之后要原文件才能重新打开", false,
                    null, () -> {
                        host.clearImportCache(true);
                        closeOverlay(true);
                    }));
        });
    }

    // ── 反馈与交流 ────────────────────────────────────────────────────────
    private void showFeedback() {
        final FrameLayout back = backdrop();
        final MaxBox box = new MaxBox(getContext(), 0.88f);
        final LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(surface);
        // **A sheet is not a backdrop.** Without this, a tap on the note block
        // travels up to the backdrop's click listener and dismisses the sheet
        // the reader was still reading.
        col.setClickable(true);
        box.addView(col, new FrameLayout.LayoutParams(-1, -2));

        final View cap = new View(getContext());
        cap.setBackgroundColor(accent);
        col.addView(cap, new LinearLayout.LayoutParams(-1, D(2)));

        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(D(20), D(14), D(20), D(6));
        head.addView(txt("FEEDBACK / 反馈与交流", 11, accent, MONO | SEMI | TRACKED),
                new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView close = txt("关闭", 13, ink2, 0);
        close.setPadding(D(14), D(6), 0, D(6));
        close.setOnClickListener(v -> closeOverlay(true));
        head.addView(close);
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        final PaneScroll pane = new PaneScroll(getContext());
        final LinearLayout body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(D(20), D(2), D(20), D(20));
        pane.addView(body, new LinearLayout.LayoutParams(-1, -2));
        col.addView(pane, new LinearLayout.LayoutParams(-1, -2));

        body.addView(txt("遇到问题，或者想聊冲印？", 20, ink, SEMI));
        final TextView intro = txt("渲染报错、导出异常、想要某支胶片，直接发在群里。"
                + "问题能复现的话，把「复制错误信息」的内容一起贴上。", 12.5f, ink2, 0);
        intro.setLineSpacing(P(3), 1.6f);
        final LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = P(8);
        ilp.bottomMargin = P(16);
        body.addView(intro, ilp);

        body.addView(groupRow("wechat_qr", "微信一群", "一群已满，扫下面的二群",
                "二维码会过期，失效就加下面的 QQ 群", true));
        final View second = groupRow("group_qr_2", "微信二群", "扫码加入", null, false);
        final LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = P(16);
        body.addView(second, glp);

        final View rule = hair();
        final LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.max(1, D(1)));
        rlp.topMargin = P(16);
        rlp.bottomMargin = P(14);
        body.addView(rule, rlp);

        body.addView(txt(host.qq(), 26, accent, MONO | SEMI | TNUM));
        final TextView hint = txt("QQ 群 · 没满，直接加", 12, ink2, 0);
        final LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = P(4);
        body.addView(hint, hlp);

        final LinearLayout actions = new LinearLayout(getContext());
        actions.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, D(46));
        alp.topMargin = P(16);
        final TextView open = btn("打开 QQ", false);
        open.setOnClickListener(v -> host.openQq());
        actions.addView(open, new LinearLayout.LayoutParams(0, -1, 1f));
        final TextView copy = btn("复制群号", true);
        copy.setOnClickListener(v -> host.copyQq());
        final LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1.3f);
        clp.leftMargin = D(10);
        actions.addView(copy, clp);
        body.addView(actions, alp);

        final int wMax = Math.max(D(260), Math.min(D(420), getWidth() - D(28)));
        final FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(wMax, -2, Gravity.CENTER);
        back.addView(box, flp);
        openOverlay(back);
    }

    private LinearLayout groupRow(String qrName, String title, String line1, String line2,
                                  boolean full) {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final FrameLayout qrBox = new FrameLayout(getContext());
        qrBox.setBackgroundColor(0xFFFFFFFF);   // a QR needs its own white
        final int res = host.qrRes(qrName);
        final android.graphics.Bitmap live = host.qrBitmap(qrName);
        if (live != null || res != 0) {
            final ImageView qr = new ImageView(getContext());
            if (live != null) qr.setImageBitmap(live);
            else qr.setImageResource(res);
            qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
            final int pad = D(8);
            qr.setPadding(pad, pad, pad, pad);
            qrBox.addView(qr, new FrameLayout.LayoutParams(-1, -1));
        } else {
            final TextView none = txt("QR", 10, 0xFF98989E, MONO);
            none.setGravity(Gravity.CENTER);
            qrBox.addView(none, new FrameLayout.LayoutParams(-1, -1));
        }
        if (full) {
            final TextView badge = txt("FULL", 8, 0xFFFFFFFF, MONO | SEMI);
            badge.setBackgroundColor(0xFF111112);
            badge.setPadding(D(3), 0, D(3), D(1));
            final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2,
                    Gravity.BOTTOM | Gravity.RIGHT);
            qrBox.addView(badge, lp);
            qrBox.setAlpha(0.45f);
        }
        row.addView(qrBox, new LinearLayout.LayoutParams(D(88), D(88)));

        final LinearLayout words = new LinearLayout(getContext());
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(txt(title, 15, ink, MED));
        final TextView a = txt(line1, 12, ink2, 0);
        a.setLineSpacing(P(2), 1.5f);
        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = P(4);
        words.addView(a, alp);
        if (line2 != null) {
            final TextView b = txt(line2, 12, ink2, 0);
            b.setLineSpacing(P(2), 1.5f);
            final LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = P(2);
            words.addView(b, blp);
        }
        final LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, -2, 1f);
        wlp.leftMargin = D(16);
        row.addView(words, wlp);
        return row;
    }

    private TextView btn(String text, boolean primary) {
        final TextView b = txt(text, 13.5f, primary ? (dark ? 0xFF0A0A0B : 0xFFFFFFFF) : ink, MED);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundColor(primary ? accent : tint);
        return b;
    }
}
