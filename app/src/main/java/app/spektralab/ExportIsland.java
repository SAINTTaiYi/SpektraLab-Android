/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import app.spektralab.engine.FotuFilm;
import app.spektralab.engine.SpektraLabEngine;

import java.util.ArrayList;
import java.util.Locale;

/**
 * **The darkroom's island.** A black capsule that hangs under the status bar
 * for as long as an export runs, and opens into a card when tapped.
 *
 * <p>**Why a view and not a notification.** The second engine takes two to
 * three minutes on a 201 MP frame and the first takes one, and during that
 * time the only thing the app used to show was a wave over a covered canvas:
 * the photograph disappeared, the album could not be opened, and the one
 * number that mattered -- how far along the render is -- was nowhere. This
 * view floats over whatever page is up (album, editor, light table), never
 * blocks a touch outside its own shell, and gets its numbers from the
 * renderer itself rather than from a clock.
 *
 * <p>**Where the numbers come from.**
 * <ul>
 *   <li>{@code Session.progressTick()} -- the engine's lock-free atomics:
 *       nodes fired, nodes planned, the banded executor's position, and the
 *       cancellation flag. This is the same snapshot {@code spk_progress_tick_read}
 *       publishes for the crash watchdog.</li>
 *   <li>{@code Session.stageSnapshot()} -- the seqlock stage label, mapped to
 *       the four words on the card (DECODE / DEVELOP / BAND / ENCODE).</li>
 *   <li>{@code FotuFilm.progress()} -- the host's own phase and band counters.</li>
 * </ul>
 * Nothing here invents a percentage: when the renderer has no unit to count
 * (a session being opened, a JPEG being written) the displayed number advances
 * inside the slice that phase owns and stops at its ceiling until the real
 * event arrives. A bar that jumps backwards is worse than a coarse one.
 *
 * <p>**Why it can be tapped through.** The view measures itself at the largest
 * card it can ever be, but {@link #onTouchEvent} returns false for a touch
 * outside the shell, so the canvas underneath keeps its pinch, its divider and
 * its scroll. A tap anywhere else on the screen collapses the card from
 * {@code MainActivity.dispatchTouchEvent}, which does not consume the event.
 */
final class ExportIsland extends View {

    // ── modes and phases ──────────────────────────────────────────────────
    static final int MODE_SINGLE = 0;
    static final int MODE_BATCH = 1;

    static final int PHASE_IDLE = 0;
    static final int PHASE_RUNNING = 1;
    static final int PHASE_DONE = 2;
    static final int PHASE_FAILED = 3;
    static final int PHASE_STOPPED = 4;

    /** The four words on the card, in the order the pipeline runs them. */
    private static final String[] STAGES = {"01 DECODE", "02 DEVELOP", "03 BAND", "04 ENCODE"};

    /** How much of the bar each Java-side phase owns. Sums to 100. */
    private static final float SLICE_OPEN = 6f;
    private static final float SLICE_RENDER = 90f;
    private static final float SLICE_WRITE = 4f;

    private static final Interpolator MORPH = new PathInterpolator(0.32f, 0.72f, 0f, 1f);
    private static final Interpolator SPRING = new PathInterpolator(0.22f, 1.35f, 0.36f, 1f);
    private static final Interpolator EASE_OUT = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    // ── host (the activity's side of the island) ──────────────────────────
    interface Host {
        /** 「收起至后台」 -- collapse and say so once. */
        void islandMinimise();

        /** 「取消导出」 / 「取消队列」. */
        void islandCancel();

        /** 「在相册查看 ↗」. */
        void islandView();

        /** 「分享」. */
        void islandShare();

        /** 「暂停队列」/「继续冲洗」. */
        void islandPause(boolean pause);

        /** 「查看全部 N 张 ↗」. */
        void islandViewAll();

        /** 「完成」, or the auto-dismiss of a finished single export. */
        void islandDismiss();

        /** One of the eight queue frames was tapped. */
        void islandInspect(int index);

        /** The shown percentage changed; the foreground row mirrors it. */
        void islandPercent(int pct);
    }

    /** One photograph of a batch. */
    static final class Frame {
        final String name;
        final String stock;
        final Bitmap thumb;
        /** 0 queued, 1 developing, 2 saved, 3 failed. */
        int state;
        float pct;
        String problem;
        /** When this frame's own develop started and ended, for the batch ETA. */
        long startedAt, doneAt;

        Frame(String name, String stock, Bitmap thumb) {
            this.name = name == null ? "" : name;
            this.stock = stock == null ? "" : stock;
            this.thumb = thumb;
        }
    }

    // ── state ─────────────────────────────────────────────────────────────
    private final Archive A;
    private final float density;
    private Host host;
    /** The activity's palette; the accent follows it live. */
    private boolean dark;

    private int mode = MODE_SINGLE;
    private int phase = PHASE_IDLE;
    private boolean expanded = true;
    private float morphT = 1f;
    private ValueAnimator morph;

    private float pulseT = -1f;
    private float sheenT = -1f;
    private long shownAtMs;
    private long endedAtMs;
    private long lastFrame = 0L;

    private String title = "";
    private String spec = "";
    private Bitmap thumb;
    private Bitmap gray;
    private float thumbRatio = 1f;

    private int totalFrames = 1;
    private int currentFrame = 1;
    private final ArrayList<Frame> frames = new ArrayList<>();
    private boolean paused;

    /** 0 open, 1 render, 2 write. A Java-side slice, not a pipeline stage. */
    private int javaPhase = 0;
    private float phaseEnteredMs;
    private int stage = 0;
    private String stageLabel = "";
    private int fired, total, band, bands;
    private boolean engineDone, engineCancelled;

    /** The export session this island reads from; null for the fotufilm path. */
    private volatile SpektraLabEngine.Session session;
    private volatile boolean fotuActive;
    private int fotuPhase, fotuDone, fotuTotal;

    private float realPct, shownPct;
    private int lastPct = -1;
    private boolean tickLogged;
    private String note = "";

    // ── paints and scratch ────────────────────────────────────────────────
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ColorMatrixColorFilter grayFilter;
    private final RectF rect = new RectF();
    private final RectF rect2 = new RectF();
    private final Rect src = new Rect();
    private final Path path = new Path();

    private final Hot[] hots = new Hot[12];
    private int hotCount;

    private static final class Hot {
        float l, t, r, b;
        int id;
    }

    private static final int HIT_MINIMISE = 1;
    private static final int HIT_CANCEL = 2;
    private static final int HIT_VIEW = 3;
    private static final int HIT_SHARE = 4;
    private static final int HIT_PAUSE = 5;
    private static final int HIT_CANCEL_QUEUE = 6;
    private static final int HIT_VIEW_ALL = 7;
    private static final int HIT_DONE = 8;
    private static final int HIT_FRAME = 100;

    // =====================================================================
    // construction
    // =====================================================================

    ExportIsland(Context c, Archive archive) {
        super(c);
        A = archive == null ? new Archive(c, true) : archive;
        dark = A.dark;
        density = c.getResources().getDisplayMetrics().density;
        final ColorMatrix m = new ColorMatrix();
        // The prototype's `grayscale(0.88) contrast(0.84) brightness(0.82)`.
        m.setSaturation(0.12f);
        final float contrast = 0.84f, bright = 0.82f;
        final float t = (1f - contrast) * 127.5f + bright * 255f - 255f;
        final float[] cm = m.getArray();
        for (int i = 0; i < 3; ++i) {
            for (int j = 0; j < 3; ++j) cm[i * 5 + j] *= contrast;
            cm[i * 5 + 4] = cm[i * 5 + 4] * contrast + t;
        }
        grayFilter = new ColorMatrixColorFilter(m);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setWillNotDraw(false);
    }

    void setHost(Host h) {
        host = h;
    }

    private float dp(float v) {
        return v * density;
    }

    float density() {
        return density;
    }

    // =====================================================================
    // lifecycle, called from the export path
    // =====================================================================

    /** A single-photograph export has been committed to. */
    void beginSingle(String film, String specLine, Bitmap picture) {
        mode = MODE_SINGLE;
        phase = PHASE_RUNNING;
        frames.clear();
        totalFrames = 1;
        currentFrame = 1;
        title = film == null ? "" : film;
        spec = specLine == null ? "" : specLine;
        setThumb(picture);
        resetProgress();
        javaPhase = 0;
        phaseEnteredMs = now();
        expanded = true;
        morphT = 1f;
        note = "";
        paused = false;
        shownAtMs = now();
        endedAtMs = 0;
        lastFrame = 0;
        startTicker();
        invalidate();
    }

    /** A batch export has been committed to. */
    void beginBatch(String label, ArrayList<Frame> plan) {
        mode = MODE_BATCH;
        phase = PHASE_RUNNING;
        frames.clear();
        if (plan != null) frames.addAll(plan);
        totalFrames = Math.max(1, frames.size());
        currentFrame = 1;
        title = label == null ? "" : label;
        spec = "";
        setThumb(frames.isEmpty() ? null : frames.get(0).thumb);
        resetProgress();
        javaPhase = 0;
        phaseEnteredMs = now();
        expanded = true;
        morphT = 1f;
        note = "";
        paused = false;
        shownAtMs = now();
        endedAtMs = 0;
        lastFrame = 0;
        startTicker();
        invalidate();
    }

    /** The queue moved on: item {@code number} (1-based) is on the roller. */
    void frameStart(int number, String film, Bitmap picture) {
        if (mode != MODE_BATCH) return;
        currentFrame = Math.max(1, Math.min(totalFrames, number));
        if (currentFrame - 1 < frames.size()) {
            final Frame f = frames.get(currentFrame - 1);
            f.state = 1;
            f.pct = 0f;
            f.startedAt = now();
            f.doneAt = 0L;
        }
        setThumb(picture != null ? picture
                : (currentFrame - 1 < frames.size() ? frames.get(currentFrame - 1).thumb : null));
        resetProgress();
        javaPhase = 0;
        phaseEnteredMs = now();
        lastFrame = 0;
        invalidate();
    }

    /** Item {@code number} finished, with or without a file. */
    void frameDone(int number, boolean written, String problem) {
        if (mode != MODE_BATCH) return;
        final int i = number - 1;
        if (i >= 0 && i < frames.size()) {
            final Frame f = frames.get(i);
            f.state = written ? 2 : 3;
            f.pct = 100f;
            f.problem = problem;
            f.doneAt = now();
        }
        if (written) {
            // **The 340 ms tick.** The prototype fires it on the collapsed pill,
            // which is where it reads best: a batch of eight otherwise sits
            // still eight times.
            pulseT = 0f;
        }
        invalidate();
    }

    /** The whole run is over. {@code ok} is false for a stop or a failure. */
    void finish(boolean ok, int written, int failed, String why) {
        if (phase != PHASE_RUNNING) return;
        phase = ok ? PHASE_DONE : (engineCancelled ? PHASE_STOPPED : PHASE_FAILED);
        endedAtMs = now();
        note = why == null ? "" : why;
        if (phase == PHASE_DONE) {
            shownPct = 100f;
            realPct = 100f;
            sheenT = 0f;
            stage = 3;
            stageLabel = "ICC · DONE";
        }
        if (mode == MODE_BATCH && ok) {
            for (Frame f : frames) if (f.state != 3) { f.state = 2; f.pct = 100f; }
            pulseT = 0f;
        }
        invalidate();
    }

    /** Attach the session the render is about to run on. */
    void attach(SpektraLabEngine.Session s) {
        session = s;
        if (s != null) fotuActive = false;
    }

    void detach(SpektraLabEngine.Session s) {
        if (s == null || session == s) session = null;
    }

    void fotu(boolean active) {
        fotuActive = active;
        if (active) session = null;
    }

    /**
     * Which Java-side slice the export has entered: 0 session open, 1 render,
     * 2 encode/write. Called from the export thread; the value is only read by
     * the ticker and by {@link #onDraw}, both on the UI thread.
     */
    void slice(int which) {
        javaPhase = Math.max(0, Math.min(2, which));
        phaseEnteredMs = now();
    }

    /** The pipeline's own stage label, for the four words. */
    void stageLabel(String s) {
        stageLabel = s == null ? "" : s;
    }

    private void resetProgress() {
        realPct = 0f;
        shownPct = 0f;
        fired = total = band = bands = 0;
        engineDone = false;
        engineCancelled = false;
        stage = 0;
        stageLabel = "";
        shownAtMs = now();
    }

    // =====================================================================
    // geometry and touch
    // =====================================================================

    private float collapsedW() {
        return dp(mode == MODE_BATCH ? 228 : 214);
    }

    /**
     * **The card's width comes from its parent, never from `DisplayMetrics`.**
     * The first build asked the Resources for the screen width and got a
     * number that made the shell 75 px wide in an offscreen render and would
     * have done the same on any window that is not the whole screen (a split
     * view, a freeform window). `onMeasure` records the room the parent
     * offered; the drawing uses it.
     */
    private int roomPx;

    private float expandedW() {
        final int room = roomPx > 0 ? roomPx : Math.round(dp(376));
        return Math.min(dp(364), Math.max(dp(200), room - dp(12)));
    }

    private float expandedH() {
        return dp(mode == MODE_BATCH ? 306 : 224);
    }

    private float shellTopPx() {
        return dp(8);
    }

    /** The shell's rectangle in this view's own coordinates. */
    private void shellRect(RectF out) {
        final float t = (float) MORPH.getInterpolation(clamp01(morphT));
        final float w = collapsedW() + (expandedW() - collapsedW()) * t;
        final float h = dp(36) + (expandedH() - dp(36)) * t;
        final float l = (getWidth() - w) * 0.5f;
        final float top = shellTopPx();
        out.set(l, top, l + w, top + h);
    }

    /** True when the point (in this view) is inside the painted capsule. */
    boolean containsLocalPoint(float x, float y) {
        if (phase == PHASE_IDLE) return false;
        shellRect(rect);
        return x >= rect.left - dp(4) && x <= rect.right + dp(4)
                && y >= rect.top - dp(4) && y <= rect.bottom + dp(4);
    }

    /** Screen coordinates, for {@code Activity.dispatchTouchEvent}. */
    boolean containsScreenPoint(float sx, float sy) {
        if (phase == PHASE_IDLE) return false;
        final int[] loc = new int[2];
        try { getLocationOnScreen(loc); } catch (Throwable t) { return false; }
        return containsLocalPoint(sx - loc[0], sy - loc[1]);
    }

    boolean isExpanded() {
        return expanded;
    }

    boolean isAlive() {
        return phase != PHASE_IDLE;
    }

    boolean isRunning() {
        return phase == PHASE_RUNNING;
    }

    /** A better picture for the frame on the roller, once its session is open. */
    void frameThumb(Bitmap b) {
        if (b != null) setThumb(b);
        invalidate();
    }

    /** 「03 · KODAK PORTRA 400 · 冲洗中」 -- the queue's tap feedback. */
    String describeFrame(int index) {
        if (index < 0 || index >= frames.size()) return "";
        final Frame f = frames.get(index);
        final String state = f.state == 2 ? Lang.t("已完成") : f.state == 1 ? Lang.t("冲洗中")
                : f.state == 3 ? Lang.t("失败") : Lang.t("排队中");
        final String name = f.stock.isEmpty() ? f.name : f.stock;
        return pad2(index + 1) + " · " + name + " · " + state;
    }

    /** Leave the screen for good. The next `begin*` starts a fresh island. */
    void dismiss() {
        removeCallbacks(ticker);
        phase = PHASE_IDLE;
        expanded = true;
        morphT = 1f;
        pulseT = -1f;
        sheenT = -1f;
        note = "";
        frames.clear();
        thumb = null;
        gray = null;
        setVisibility(GONE);
        invalidate();
    }

    void collapse() {
        if (!expanded) return;
        expanded = false;
        animateMorph(false);
    }

    void expand() {
        if (expanded) return;
        expanded = true;
        animateMorph(true);
    }

    private void animateMorph(final boolean open) {
        if (morph != null) morph.cancel();
        final float from = morphT;
        morph = ValueAnimator.ofFloat(from, open ? 1f : 0f);
        morph.setDuration(open ? 460L : 360L);
        morph.setInterpolator(MORPH);
        morph.addUpdateListener(a -> {
            morphT = (float) a.getAnimatedValue();
            invalidate();
        });
        morph.start();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        final int mode = MeasureSpec.getMode(wSpec);
        final int offered = MeasureSpec.getSize(wSpec);
        final int want = Math.round(dp(376));
        roomPx = (mode == MeasureSpec.UNSPECIFIED || offered <= 0) ? want : Math.min(want, offered);
        setMeasuredDimension(roomPx, Math.round(expandedH() + shellTopPx() + dp(16)));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (phase == PHASE_IDLE) return false;
        final float x = e.getX(), y = e.getY();
        if (!containsLocalPoint(x, y)) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // **The whole shell is the tap target.** Buttons are resolved on
                // the way up so a finger that lands on one and slides off does
                // not fire it.
                downX = x;
                downY = y;
                downInShell = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(x - downX) > dp(10) || Math.abs(y - downY) > dp(10)) {
                    downInShell = false;
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (downInShell) {
                    final int hit = hitTest(x, y);
                    if (hit != 0) fire(hit);
                    else if (expanded) collapse();
                    else expand();
                }
                downInShell = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                downInShell = false;
                invalidate();
                return true;
        }
        return false;
    }

    private float downX, downY;
    private boolean downInShell;

    private int hitTest(float x, float y) {
        for (int i = 0; i < hotCount; ++i) {
            final Hot h = hots[i];
            if (x >= h.l && x <= h.r && y >= h.t && y <= h.b) return h.id;
        }
        return 0;
    }

    private void fire(int id) {
        if (host == null) return;
        if (id >= HIT_FRAME) {
            final int i = id - HIT_FRAME;
            try { host.islandInspect(i); } catch (Throwable t) { DebugSink.text("island", "inspect: " + t); }
            return;
        }
        try {
            switch (id) {
                case HIT_MINIMISE: host.islandMinimise(); break;
                case HIT_CANCEL: host.islandCancel(); break;
                case HIT_VIEW: host.islandView(); break;
                case HIT_SHARE: host.islandShare(); break;
                case HIT_PAUSE: host.islandPause(!paused); break;
                case HIT_CANCEL_QUEUE: host.islandCancel(); break;
                case HIT_VIEW_ALL: host.islandViewAll(); break;
                case HIT_DONE: host.islandDismiss(); break;
                default: break;
            }
        } catch (Throwable t) {
            DebugSink.text("island", "fire " + id + ": " + t);
        }
    }

    void setPaused(boolean p) {
        paused = p;
        invalidate();
    }

    // =====================================================================
    // the ticker: real counters in, one displayed number out
    // =====================================================================

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (phase == PHASE_IDLE) return;
            final long now = now();
            final float dt = lastFrame == 0 ? 0.016f : Math.min(0.2f, (now - lastFrame) / 1000f);
            lastFrame = now;
            poll();
            advance(dt);
            invalidate();
            final boolean busy = phase == PHASE_RUNNING || pulseT >= 0f || sheenT >= 0f;
            postDelayed(this, busy ? (expanded ? 16L : 60L) : 120L);
        }
    };

    private void startTicker() {
        lastFrame = 0;
        removeCallbacks(ticker);
        post(ticker);
    }

    private void poll() {
        if (phase != PHASE_RUNNING) return;
        if (session != null) {
            try {
                final int[] tk = session.progressTick();
                if (tk != null && tk.length >= 6) {
                    fired = tk[0];
                    total = tk[1];
                    band = tk[2];
                    bands = tk[3];
                    engineCancelled = tk[4] != 0;
                    engineDone = tk[5] != 0;
                }
                final String st = session.stageSnapshot();
                if (st != null && !st.isEmpty()) stageLabel = st;
            } catch (Throwable t) {
                // Once, not once a frame: a session closed mid-poll is an
                // expected race, and a ledger line every 16 ms would bury the
                // one that matters.
                if (!tickLogged) {
                    tickLogged = true;
                    DebugSink.text("island", "tick: " + t.getClass().getSimpleName());
                }
            }
        }
        if (fotuActive) {
            try {
                final int[] p = FotuFilm.progress();
                if (p != null && p.length >= 3) {
                    fotuPhase = p[0];
                    fotuDone = p[1];
                    fotuTotal = p[2];
                }
            } catch (Throwable t) {
                if (!tickLogged) {
                    tickLogged = true;
                    DebugSink.text("island", "fotu tick: " + t.getClass().getSimpleName());
                }
            }
        }
        realPct = computeRealPct();
        stage = stageFor(stageLabel, realPct);
    }

    /** The renderer's own numbers, mapped onto the bar's slices. */
    private float computeRealPct() {
        if (fotuActive) {
            final long ageS = Math.max(0L, (now() - shownAtMs) / 1000L);
            // **A count that has not moved in three seconds is not a count.**
            // The host publishes band totals on the streaming path, but a
            // whole-frame decode (24 MP is under `FH_JPEG_ROW_MIN_PIXELS`)
            // reports phase with no counter at all -- and the bar then held at
            // 6 % for the whole forty-second render, which reads as a hang.
            final boolean counting = fotuTotal > 0 && (fotuDone > 0 || ageS < 3);
            final float d = counting ? clamp01(fotuDone / (float) fotuTotal) : 0f;
            if (counting && fotuPhase <= 1) {
                // Phase 0 is the scene decode, phase 1 the develop. The host
                // counts bands in both, so the ratio is real inside each.
                final float slice = fotuPhase == 0 ? SLICE_OPEN : SLICE_RENDER;
                final float base = fotuPhase == 0 ? 0f : SLICE_OPEN;
                return base + slice * d;
            }
            if (counting) {
                return SLICE_OPEN + SLICE_RENDER + SLICE_WRITE * 0.6f;
            }
            // **The host published no band counter.** A whole-frame decode
            // (24 MP is under `FH_JPEG_ROW_MIN_PIXELS`, so there is no row
            // streaming to count) reports phase but `total == 0`, and the bar
            // then held at 6 % for the whole forty-second render -- which reads
            // as a hang, then a jump to 100 %. It follows age instead: twelve
            // seconds to ~63 %, forty to ~92 %; the real completion still has
            // to arrive before 100 %.
            final float ease = 1f - (float) Math.exp(-ageS / 12.0f);
            return Math.min(92f, SLICE_OPEN + (92f - SLICE_OPEN) * ease);
        }
        if (session != null && total > 0) {
            final float r = clamp01(fired / (float) total);
            if (javaPhase <= 1) return SLICE_OPEN + SLICE_RENDER * r;
            return SLICE_OPEN + SLICE_RENDER + SLICE_WRITE * 0.6f * r;
        }
        // No countable unit yet. Advance inside the slice this phase owns and
        // stop at its ceiling: a number that can only be right or early.
        final float age = (now() - phaseEnteredMs) / 1000f;
        final float ease = 1f - (float) Math.exp(-age / 1.6f);
        if (javaPhase == 0) return Math.min(SLICE_OPEN - 0.4f, SLICE_OPEN * ease);
        if (javaPhase == 1) return SLICE_OPEN + Math.min(SLICE_RENDER * 0.92f, SLICE_RENDER * ease * 0.5f);
        return SLICE_OPEN + SLICE_RENDER + Math.min(SLICE_WRITE - 0.6f, SLICE_WRITE * ease);
    }

    private void advance(float dt) {
        if (phase != PHASE_RUNNING) {
            shownPct += (realPct - shownPct) * Math.min(1f, dt * 8f);
        } else {
            // A damped follower: the bar never runs ahead of the renderer, it
            // only closes the distance at a speed the eye reads as motion.
            final float k = 1f - (float) Math.exp(-dt / 0.42f);
            shownPct += (realPct - shownPct) * k;
            if (realPct < shownPct) shownPct = realPct;
        }
        if (mode == MODE_BATCH && currentFrame - 1 < frames.size()
                && frames.get(currentFrame - 1).state == 1) {
            frames.get(currentFrame - 1).pct = shownPct;
        }
        final int shown = Math.round(shownPct);
        if (shown != lastPct) {
            lastPct = shown;
            if (host != null) {
                try { host.islandPercent(shown); } catch (Throwable t) {
                    DebugSink.text("island", "percent: " + t);
                }
            }
        }
        if (pulseT >= 0f) {
            pulseT += dt / 0.34f;
            if (pulseT > 1f) pulseT = -1f;
        }
        if (sheenT >= 0f) {
            sheenT += dt / 0.62f;
            if (sheenT > 1f) sheenT = -1f;
        }
        // A finished single export leaves on its own, the way the system's own
        // island does; a batch waits for 「完成」 because its completion card is
        // the receipt for eight files.
        if (phase == PHASE_DONE && mode == MODE_SINGLE && !expanded
                && endedAtMs > 0 && now() - endedAtMs > 12000L && host != null) {
            host.islandDismiss();
        }
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        super.onDetachedFromWindow();
    }

    private static long now() {
        return android.os.SystemClock.elapsedRealtime();
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    /**
     * **`setColor` carries its own alpha, and `setAlpha` overwrites it.**
     * `0x14FFFFFF` is an 8 % white; one `setAlpha(255)` later it is a solid
     * white button, which is exactly what the first offscreen render showed
     * (「收起至后台」 painted over its own label). Every layer-alpha here is
     * folded into the colour instead of replacing it.
     */
    private static int mulA(int color, float a255) {
        final int own = (color >>> 24) & 0xFF;
        final float a = (own / 255f) * clamp01(a255 / 255f);
        return (color & 0x00FFFFFF) | (Math.round(a * 255f) << 24);
    }

    /** The stage label, mapped onto the four words. */
    private static int stageFor(String label, float pct) {
        if (label == null) label = "";
        if (label.startsWith("print_output") || label.contains("cctf")
                || label.contains("hue_correct")) return 3;
        if (label.startsWith("print_") || label.contains("contrast_mask")) return 2;
        if (label.startsWith("film_") || label.contains("halation")) return 1;
        if (label.startsWith("export.")) return 0;
        return pct >= 96f ? 3 : (pct >= 12f ? 1 : 0);
    }

    // =====================================================================
    // drawing
    // =====================================================================

    /**
     * **The accent follows the palette, not the Archive it was built with.**
     * 暗房 is amber, 日间 is a lightened Klein blue; `applyPalette` changes the
     * static tokens without rebuilding the view tree, so the island has to be
     * told.
     */
    void setDark(boolean d) {
        if (dark == d) return;
        dark = d;
        invalidate();
    }

    private int accent() {
        return dark ? 0xFFFF6A00 : 0xFF2E6BFF;
    }

    private int accentSoft() {
        return dark ? 0x29FF6A00 : 0x2E2E6BFF;
    }

    @Override protected void onDraw(Canvas c) {
        if (phase == PHASE_IDLE) return;
        final int accent = accent();
        final RectF shell = new RectF();
        shellRect(shell);
        final float t = (float) MORPH.getInterpolation(clamp01(morphT));
        final float radius = dp(22) + (dp(30) - dp(22)) * t;

        // The 340 ms completion tick scales from the top centre, like the
        // prototype's `transform-origin: top center`.
        float pulse = 1f;
        if (pulseT >= 0f) pulse = 1f + 0.045f * (float) Math.sin(Math.PI * clamp01(pulseT));
        if (pulse != 1f) {
            c.save();
            c.scale(pulse, pulse, shell.centerX(), shell.top);
        }

        drawShadow(c, shell, radius);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(mulA(0xFF000000, 255));
        c.drawRoundRect(shell, radius, radius, fill);

        // The 1 dp cold rim, then the inset top highlight the prototype keeps
        // from its `inset 0 1px 0 rgba(255,255,255,0.08)`.
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, dp(0.8f)));
        stroke.setColor(0x21FFFFFF);
        c.drawRoundRect(shell, radius, radius, stroke);
        rect.set(shell.left + dp(1), shell.top + dp(1), shell.right - dp(1), shell.top + dp(2));
        fill.setColor(0x14FFFFFF);
        fill.setStyle(Paint.Style.FILL);
        c.drawRoundRect(rect, dp(1), dp(1), fill);

        hotCount = 0;
        c.save();
        c.translate(shell.left, shell.top);
        if (t < 0.999f) {
            final float a = clamp01(1f - t * 1.65f);
            if (a > 0.01f) {
                c.save();
                c.scale(1f - 0.12f * t, 1f - 0.12f * t, shell.width() * 0.5f, shell.height() * 0.5f);
                drawCollapsed(c, shell.width(), shell.height(), accent, a);
                c.restore();
            }
        }
        if (t > 0.001f) {
            final float a = clamp01((t - 0.2f) / 0.8f);
            if (a > 0.01f) {
                final float s = 0.92f + 0.08f * clamp01((t - 0.2f) / 0.8f);
                c.save();
                c.scale(s, s, shell.width() * 0.5f, shell.height() * 0.5f);
                if (mode == MODE_BATCH) drawBatch(c, shell.width(), shell.height(), accent, a);
                else drawSingle(c, shell.width(), shell.height(), accent, a);
                c.restore();
            }
        }
        c.restore();

        if (pulse != 1f) c.restore();
    }

    /**
     * A soft drop shadow without `setShadowLayer`.
     *
     * <p>`setShadowLayer` on a hardware canvas is a no-op for shapes and costs a
     * software layer for text; `RadialGradient` with transparent stops is not
     * trustworthy on every Skia build (it painted a whole lens dark once).
     * Four stroked round rects, each wider and fainter than the last, are cheap
     * and behave the same everywhere.
     */
    private void drawShadow(Canvas c, RectF shell, float radius) {
        // **More rings, not wider ones.** Four 2 dp strokes read as a second
        // shell on a paper background -- the falloff has to be built from
        // enough steps that no single edge is visible (the first light-theme
        // render looked like a grey outline around the capsule).
        stroke.setStyle(Paint.Style.STROKE);
        for (int i = 8; i >= 1; --i) {
            final float grow = dp(1.05f) * i;
            final int alpha = Math.max(2, 18 - i * 2);
            stroke.setColor((alpha << 24));
            stroke.setStrokeWidth(dp(1.5f) * i);
            rect.set(shell.left - grow, shell.top - grow * 0.55f + dp(1.1f) * i,
                    shell.right + grow, shell.bottom + grow * 0.8f);
            c.drawRoundRect(rect, radius + grow, radius + grow, stroke);
        }
    }

    // ---------------------------------------------------------------- collapsed

    private void drawCollapsed(Canvas c, float w, float h, int accent, float alpha) {
        final float cy = h * 0.5f;
        float x = dp(8);
        // The stacked back card of a batch peeks out behind the thumbnail.
        if (mode == MODE_BATCH) {
            rect.set(x + dp(2f), cy - dp(11) - dp(2f), x + dp(2f) + dp(20), cy + dp(9) - dp(2f));
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(mulA(0x40FFFFFF, (int) (64 * alpha)));
            c.drawRoundRect(rect, dp(2), dp(2), fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, dp(0.8f)));
            stroke.setColor(mulA(0x33FFFFFF, (int) (51 * alpha)));
            c.drawRoundRect(rect, dp(2), dp(2), stroke);
        }
        // The 22 dp frame, with the scan line at the current percentage.
        rect.set(x, cy - dp(11), x + dp(22), cy + dp(11));
        c.save();
        path.reset();
        path.addRoundRect(rect, dp(2.5f), dp(2.5f), Path.Direction.CW);
        c.clipPath(path);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(mulA(0xFF1A1A1D, (int) (255 * alpha)));
        c.drawRect(rect, fill);
        if (gray != null) drawCover(c, gray, rect, alpha);
        if (thumb != null && phase == PHASE_RUNNING && shownPct > 0.5f) {
            rect2.set(rect.left, rect.top, rect.left + rect.width() * shownPct / 100f, rect.bottom);
            c.save();
            c.clipRect(rect2);
            drawCover(c, thumb, rect, alpha);
            c.restore();
        }
        if (phase == PHASE_RUNNING) {
            final float lx = rect.left + rect.width() * shownPct / 100f;
            fill.setColor(mulA(accent, (int) (110 * alpha)));
            fill.setStyle(Paint.Style.FILL);
            c.drawRect(lx - dp(2.2f), rect.top, lx + dp(2.2f), rect.bottom, fill);
            fill.setColor(mulA(accent, (int) (255 * alpha)));
            c.drawRect(lx - dp(0.75f), rect.top, lx + dp(0.75f), rect.bottom, fill);
            fill.setColor(mulA(0xCCFFFFFF, (int) (204 * alpha)));
            c.drawRect(lx - dp(0.2f), rect.top, lx + dp(0.2f), rect.bottom, fill);
        }
        c.restore();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, dp(0.8f)));
        stroke.setColor(mulA(phase == PHASE_DONE ? accent : 0x33FFFFFF, (int) (255 * alpha)));
        c.drawRoundRect(rect, dp(2.5f), dp(2.5f), stroke);

        // The breathing status dot, bottom-right of the frame.
        if (phase == PHASE_RUNNING) {
            final float r = dp(2.75f);
            final float dx = rect.right - dp(1f), dy = rect.bottom - dp(1f);
            final float beat = 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.sin(now() / 320.0));
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(mulA(0xFF000000, (int) (255 * alpha)));
            c.drawCircle(dx, dy, r + dp(1.2f), fill);
            fill.setColor(mulA(accent, (int) (255 * beat * alpha)));
            c.drawCircle(dx, dy, r, fill);
        }

        x += dp(22);

        // Batch index, right after the frame.
        if (mode == MODE_BATCH && phase == PHASE_RUNNING) {
            final String idx = pad2(currentFrame) + "/" + pad2(totalFrames);
            text.setTypeface(A.monoM);
            text.setTextSize(dp(11f));
            text.setColor(mulA(0xD9FFFFFF, (int) (217 * alpha)));
            text.setFontFeatureSettings("tnum");
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(idx, x + dp(7), cy + dp(3.9f), text);
        }

        // Right wing: ring + percentage, or the check + word.
        final boolean done = phase == PHASE_DONE;
        final float right = w - dp(10);
        final String pct = done ? (mode == MODE_BATCH ? Lang.f("%d/%d 完成", totalFrames, totalFrames) : Lang.t("已保存"))
                : Math.round(shownPct) + "%";
        text.setTypeface(A.monoS);
        text.setTextSize(dp(11.5f));
        text.setFontFeatureSettings("tnum");
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(mulA(done ? accent : 0xFFFFFFFF, (int) (255 * alpha)));
        c.drawText(pct, right, cy + dp(4f), text);
        final float tw = text.measureText(pct);
        final float iconR = right - tw - dp(6f);

        if (done) {
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(mulA(accent, (int) (255 * alpha)));
            c.drawCircle(iconR - dp(7.5f), cy, dp(7.5f), fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(1.6f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(mulA(0xFFFFFFFF, (int) (255 * alpha)));
            path.reset();
            path.moveTo(iconR - dp(10.7f), cy + dp(0.2f));
            path.lineTo(iconR - dp(8.6f), cy + dp(2.4f));
            path.lineTo(iconR - dp(4.2f), cy - dp(2.2f));
            c.drawPath(path, stroke);
            stroke.setStrokeCap(Paint.Cap.BUTT);
            stroke.setStrokeJoin(Paint.Join.MITER);
        } else {
            final float cx = iconR - dp(9f);
            rect.set(cx - dp(9f), cy - dp(9f), cx + dp(9f), cy + dp(9f));
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(1.8f));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(mulA(0x2EFFFFFF, (int) (46 * alpha)));
            c.drawArc(rect, 0, 360, false, stroke);
            stroke.setColor(mulA(accent, (int) (255 * alpha)));
            c.drawArc(rect, -90, 360f * shownPct / 100f, false, stroke);
            stroke.setStrokeCap(Paint.Cap.BUTT);
        }
    }

    // ---------------------------------------------------------------- single

    private void drawSingle(Canvas c, float w, float h, int accent, float alpha) {
        final float pad = dp(16);
        final float inner = w - pad * 2;
        final float top = dp(16);
        final float bottom = h - dp(14);
        final boolean done = phase == PHASE_DONE;
        final boolean failed = phase == PHASE_FAILED || phase == PHASE_STOPPED;

        // The top row: a 52 dp developing frame, the film and its specs, the
        // large percentage and the estimate.
        final float th = dp(52);
        rect.set(pad, top, pad + th, top + th);
        drawDevelopingFrame(c, rect, accent, alpha, true);

        final float tx = pad + th + dp(12);
        final float rightEdge = pad + inner;
        final float pctW = dp(78);
        final float textW = Math.max(dp(60), rightEdge - pctW - tx);

        // Status dot + film name.
        final float baseline = top + dp(13f);
        if (phase == PHASE_RUNNING) {
            final float beat = 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.sin(now() / 380.0));
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(mulA(accent, (int) (255 * beat * alpha)));
            c.drawCircle(tx + dp(2.5f), baseline - dp(4f), dp(2.5f), fill);
        }
        final String name = done ? "冲印完成 · 已存入相册"
                : failed ? "导出中断" : (title.isEmpty() ? "正在冲印" : title);
        text.setTypeface(A.monoS);
        text.setTextSize(dp(12.5f));
        text.setColor(mulA(0xFFFFFFFF, (int) (255 * alpha)));
        text.setTextAlign(Paint.Align.LEFT);
        text.setFontFeatureSettings("tnum");
        c.drawText(fit(name, dp(12.5f), A.monoS, textW - dp(8)), tx + dp(8), baseline, text);

        final String specLine = done ? spec : (failed ? shortWhy() : spec);
        if (!specLine.isEmpty()) {
            text.setTypeface(A.mono);
            text.setTextSize(dp(10.5f));
            text.setColor(mulA(0x80FFFFFF, (int) (128 * alpha)));
            c.drawText(fit(specLine, dp(10.5f), A.mono, textW), tx, top + dp(31f), text);
        }

        // Right: 22 sp, tabular.
        text.setTypeface(A.monoS);
        text.setTextSize(dp(22f));
        text.setTextAlign(Paint.Align.RIGHT);
        text.setFontFeatureSettings("tnum");
        text.setColor(mulA(done ? accent : 0xFFFFFFFF, (int) (255 * alpha)));
        c.drawText(done ? "100%" : Math.round(shownPct) + "%", rightEdge, top + dp(21f), text);
        text.setTypeface(A.mono);
        text.setTextSize(dp(10f));
        text.setColor(mulA(done ? 0xB3FFFFFF : 0x73FFFFFF, (int) ((done ? 179 : 115) * alpha)));
        c.drawText(done ? "SAVED" : etaText(), rightEdge, top + dp(37f), text);

        // Middle: the four words and the sub-stage readout.
        final float gap = (bottom - dp(36) - (top + th));
        final float stageBase = top + th + gap * 0.52f;
        float sx = pad;
        text.setTypeface(A.mono);
        text.setTextSize(dp(9.5f));
        text.setTextAlign(Paint.Align.LEFT);
        final String sub = done ? "ICC · DONE" : subStage();
        final float subW = A.measure(sub, dp(9.5f), A.mono);
        for (int i = 0; i < 4; ++i) {
            final String s = STAGES[i];
            final boolean active = phase == PHASE_RUNNING && stage == i;
            final boolean past = done || (phase == PHASE_RUNNING && i < stage);
            text.setTypeface(active || past ? A.monoM : A.mono);
            text.setColor(mulA(active ? accent : (past ? 0xE0FFFFFF : 0x42FFFFFF), (int) ((active ? 255 : (past ? 224 : 66)) * alpha)));
            c.drawText(s, sx, stageBase, text);
            sx += text.measureText(s) + dp(10f);
            if (sx + subW > rightEdge) break;
        }
        text.setTypeface(A.mono);
        text.setTextSize(dp(9.5f));
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(mulA(accent, (int) (255 * alpha)));
        c.drawText(sub, rightEdge, stageBase, text);

        // The 3 dp bar with its white tip.
        final float barY = stageBase + dp(10f);
        rect.set(pad, barY, pad + inner, barY + dp(3));
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(mulA(0x26FFFFFF, (int) (38 * alpha)));
        c.drawRoundRect(rect, dp(1.5f), dp(1.5f), fill);
        if (shownPct > 0.2f) {
            final float filled = Math.max(dp(3), inner * shownPct / 100f);
            rect2.set(pad, barY, pad + filled, barY + dp(3));
            fill.setColor(mulA(accent, (int) (255 * alpha)));
            c.drawRoundRect(rect2, dp(1.5f), dp(1.5f), fill);
            fill.setColor(mulA(0x80FFFFFF, (int) (128 * alpha)));
            c.drawCircle(pad + filled - dp(1.2f), barY + dp(1.5f), dp(2.4f), fill);
        }

        // Buttons.
        final float by = bottom - dp(36);
        final float bw = (inner - dp(8)) * 0.5f;
        if (done) {
            button(c, pad, by, pad + bw, by + dp(36), "在相册查看 ↗", 1, accent, alpha, HIT_VIEW);
            button(c, pad + bw + dp(8), by, pad + inner, by + dp(36), "分享", 0, accent, alpha, HIT_SHARE);
        } else if (failed) {
            button(c, pad, by, pad + bw, by + dp(36), "知道了", 0, accent, alpha, HIT_DONE);
            button(c, pad + bw + dp(8), by, pad + inner, by + dp(36), "查看最近导出", 1, accent, alpha, HIT_VIEW);
        } else {
            button(c, pad, by, pad + bw, by + dp(36), "收起至后台", 0, accent, alpha, HIT_MINIMISE);
            button(c, pad + bw + dp(8), by, pad + inner, by + dp(36), "取消导出", 2, accent, alpha, HIT_CANCEL);
        }
    }

    // ---------------------------------------------------------------- batch

    private void drawBatch(Canvas c, float w, float h, int accent, float alpha) {
        final float pad = dp(16);
        final float inner = w - pad * 2;
        final float top = dp(16);
        final float bottom = h - dp(14);
        final boolean done = phase == PHASE_DONE;
        final boolean failed = phase == PHASE_FAILED || phase == PHASE_STOPPED;

        final int n = Math.min(8, Math.max(1, totalFrames));
        final float gap = dp(6);
        final float cell = (inner - gap * (n - 1)) / n;
        // **Five bands, four equal gaps.** The card is a fixed 306 dp and the
        // prototype distributes the slack between its blocks rather than
        // stacking it under the queue; a hand-added y for every row is how the
        // first build ended with 65 dp of nothing above the buttons.
        final float headerH = dp(36);
        final float spotH = dp(62);
        final float segH = dp(3);
        final float btnH = dp(36);
        final float slack = Math.max(0f, (bottom - top)
                - (headerH + spotH + cell + segH + btnH));
        final float g = Math.min(dp(30), slack / 4f);

        float y = top;
        drawBatchHeader(c, pad, inner, y, accent, alpha, done);
        y += headerH + g;
        drawBatchSpotlight(c, pad, inner, y, spotH, accent, alpha, done);
        y += spotH + g;
        drawBatchQueue(c, pad, y, cell, gap, n, accent, alpha);
        y += cell + g;
        drawBatchSegments(c, pad, inner, y, segH, accent, alpha);
        y += segH + g;
        drawBatchButtons(c, pad, inner, y, btnH, accent, alpha, done, failed);
    }

    private void drawBatchHeader(Canvas c, float pad, float inner, float y,
                                 int accent, float alpha, boolean done) {
        text.setTypeface(A.mono);
        text.setTextSize(dp(9.5f));
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(mulA(0x73FFFFFF, (int) (115 * alpha)));
        text.setFontFeatureSettings("tnum");
        c.drawText(Lang.t(done ? "SPEKTRALAB · 批量冲印完成" : "SPEKTRALAB · 批量冲洗"),
                pad, y + dp(7f), text);

        final String cur = done ? pad2(totalFrames) : pad2(currentFrame);
        text.setTypeface(A.monoS);
        text.setTextSize(dp(18f));
        text.setColor(mulA(accent, (int) (255 * alpha)));
        c.drawText(cur, pad, y + dp(28f), text);
        final float cw = text.measureText(cur);
        text.setTypeface(A.mono);
        text.setTextSize(dp(13f));
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(mulA(0x73FFFFFF, (int) (115 * alpha)));
        c.drawText(done ? Lang.t(" 张已全部存入相册") : Lang.f(" / %s 张", pad2(totalFrames)),
                pad + cw, y + dp(28f), text);

        text.setTypeface(A.monoS);
        text.setTextSize(dp(20f));
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(mulA(done ? accent : 0xFFFFFFFF, (int) (255 * alpha)));
        c.drawText(Math.round(done ? 100 : shownPct) + "%", pad + inner, y + dp(15f), text);
        text.setTypeface(A.mono);
        text.setTextSize(dp(10f));
        text.setColor(mulA(0x73FFFFFF, (int) (115 * alpha)));
        c.drawText(done ? Lang.t("JPEG · 完整 EXIF") : etaText(), pad + inner, y + dp(30f), text);
    }

    private void drawBatchSpotlight(Canvas c, float pad, float inner, float y, float spotH,
                                    int accent, float alpha, boolean done) {
        rect.set(pad, y, pad + inner, y + spotH);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(mulA(0x0FFFFFFF, (int) (15 * alpha)));
        c.drawRoundRect(rect, dp(14), dp(14), fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, dp(0.7f)));
        stroke.setColor(mulA(0x12FFFFFF, (int) (18 * alpha)));
        c.drawRoundRect(rect, dp(14), dp(14), stroke);

        rect2.set(pad + dp(10), y + dp(10), pad + dp(52), y + dp(52));
        drawDevelopingFrame(c, rect2, accent, alpha, true);

        final float tx = pad + dp(62);
        final float rightEdge = pad + inner - dp(10);
        final float pctW = dp(46);
        Frame f = null;
        if (currentFrame - 1 >= 0 && currentFrame - 1 < frames.size()) {
            f = frames.get(currentFrame - 1);
        }
        final String stockName = done ? Lang.f("全部 %d 张底片显影完毕", totalFrames)
                : (f == null ? "" : (f.stock.isEmpty() ? f.name : f.stock));
        text.setTypeface(A.monoS);
        text.setTextSize(dp(11.5f));
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(mulA(0xFFFFFFFF, (int) (255 * alpha)));
        c.drawText(fit(stockName, dp(11.5f), A.monoS, rightEdge - pctW - tx),
                tx, y + dp(18f), text);

        text.setTypeface(A.monoS);
        text.setTextSize(dp(11f));
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(mulA(accent, (int) (255 * alpha)));
        text.setFontFeatureSettings("tnum");
        c.drawText(done ? "✓ DONE" : Math.round(shownPct) + "%", rightEdge, y + dp(18f), text);

        text.setTypeface(A.mono);
        text.setTextSize(dp(9.5f));
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(mulA(0x80FFFFFF, (int) (128 * alpha)));
        c.drawText(done ? Lang.t("JPEG · 24 MP · 完整 EXIF") : frameStageLine(), tx, y + dp(32f), text);

        rect.set(tx, y + dp(40f), rightEdge, y + dp(42f));
        fill.setColor(mulA(0x26FFFFFF, (int) (38 * alpha)));
        c.drawRoundRect(rect, dp(1), dp(1), fill);
        if (shownPct > 0.2f) {
            rect2.set(tx, y + dp(40f), tx + (rightEdge - tx) * shownPct / 100f, y + dp(42f));
            fill.setColor(mulA(accent, (int) (255 * alpha)));
            c.drawRoundRect(rect2, dp(1), dp(1), fill);
        }
    }

    private void drawBatchQueue(Canvas c, float pad, float y, float cell, float gap,
                                int n, int accent, float alpha) {
        // **The window follows the roller.** A batch of thirty cannot show
        // thirty cells; eight is the prototype's count, and the eight that
        // include the one developing are the eight worth showing.
        final int qOff = Math.max(0, Math.min(Math.max(0, totalFrames - n),
                currentFrame - 1 - (n - 1) / 2));
        for (int i = 0; i < n; ++i) {
            final float qx = pad + i * (cell + gap);
            rect.set(qx, y, qx + cell, y + cell);
            final int qi = qOff + i;
            Frame qf = qi < frames.size() ? frames.get(qi) : null;
            final int state = qf == null ? 0 : qf.state;
            c.save();
            path.reset();
            path.addRoundRect(rect, dp(4), dp(4), Path.Direction.CW);
            c.clipPath(path);
            fill.setColor(mulA(0xFF1A1A1D, (int) (255 * alpha)));
            fill.setStyle(Paint.Style.FILL);
            c.drawRect(rect, fill);
            if (qf != null && qf.thumb != null) {
                if (state == 0) {
                    image.setColorFilter(grayFilter);
                    image.setAlpha((int) (0.34f * 255 * alpha));
                    drawCover(c, qf.thumb, rect, 1f);
                    image.setColorFilter(null);
                    image.setAlpha(255);
                } else {
                    drawCover(c, qf.thumb, rect, alpha);
                }
            }
            if (state == 1 && qf != null && qf.thumb != null) {
                // The developing frame reads as a strip of colour from the left.
                final float p = clamp01(qf.pct / 100f);
                rect2.set(rect.left, rect.top, rect.left + rect.width() * p, rect.bottom);
                c.save();
                c.clipRect(rect2);
                drawCover(c, qf.thumb, rect, alpha);
                c.restore();
                final float lx = rect.left + rect.width() * p;
                fill.setColor(mulA(accent, (int) (255 * alpha)));
                c.drawRect(lx - dp(0.8f), rect.top, lx + dp(0.8f), rect.bottom, fill);
            }
            c.restore();
            // Borders: done plain, active accent with a glow ring, queued faint.
            stroke.setStyle(Paint.Style.STROKE);
            if (state == 1) {
                stroke.setStrokeWidth(dp(3.5f));
                stroke.setColor(mulA(accentSoft(), (int) (60 * alpha)));
                c.drawRoundRect(rect, dp(5.5f), dp(5.5f), stroke);
                stroke.setStrokeWidth(dp(1.5f));
                stroke.setColor(mulA(accent, (int) (255 * alpha)));
            } else {
                stroke.setStrokeWidth(Math.max(1f, dp(0.8f)));
                stroke.setColor(mulA(0x1FFFFFFF, (int) (31 * alpha)));
            }
            c.drawRoundRect(rect, dp(4), dp(4), stroke);

            if (state == 2) {
                final float bs = dp(11f);
                rect2.set(rect.right - bs - dp(2), rect.top + dp(2),
                        rect.right - dp(2), rect.top + dp(2) + bs);
                fill.setColor(mulA(accent, (int) (255 * alpha)));
                fill.setStyle(Paint.Style.FILL);
                c.drawRoundRect(rect2, dp(1.5f), dp(1.5f), fill);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setColor(mulA(0xFFFFFFFF, (int) (255 * alpha)));
                stroke.setStrokeWidth(dp(1.15f));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                path.reset();
                path.moveTo(rect2.left + dp(2.4f), rect2.centerY());
                path.lineTo(rect2.centerX() - dp(0.4f), rect2.bottom - dp(3f));
                path.lineTo(rect2.right - dp(2.4f), rect2.top + dp(3f));
                c.drawPath(path, stroke);
                stroke.setStrokeCap(Paint.Cap.BUTT);
            } else if (state == 3) {
                text.setTypeface(A.monoS);
                text.setTextSize(dp(12f));
                text.setTextAlign(Paint.Align.CENTER);
                text.setColor(mulA(0xFFFF6E63, (int) (255 * alpha)));
                c.drawText("×", rect.centerX(), rect.centerY() + dp(4.2f), text);
            }
            if (state == 1) {
                final float bw2 = rect.width() * clamp01(qf == null ? 0f : qf.pct / 100f);
                fill.setColor(mulA(accent, (int) (255 * alpha)));
                fill.setStyle(Paint.Style.FILL);
                c.drawRect(rect.left, rect.bottom - dp(2.5f), rect.left + bw2, rect.bottom, fill);
            }
            hots(HIT_FRAME + qi, rect);
        }
    }

    /**
     * One cell per photograph, never one cell per percent.
     *
     * <p>The first build compared the *overall* percentage against the cell
     * index (`i + 1 <= floor(overall)`), which painted every cell solid as
     * soon as the run passed 1 % -- eight full bars for a batch that had
     * finished two frames. A segment is a frame; its fill is that frame's own
     * state and its own percentage.
     */
    private void drawBatchSegments(Canvas c, float pad, float inner, float y, float h,
                                   int accent, float alpha) {
        final int segs = Math.max(1, totalFrames);
        final float sg = segs > 24 ? dp(1f) : dp(2);
        final float sw = Math.max(dp(1), (inner - sg * (segs - 1)) / segs);
        for (int i = 0; i < segs; ++i) {
            final float x = pad + i * (sw + sg);
            rect.set(x, y, x + sw, y + h);
            fill.setColor(mulA(0x26FFFFFF, (int) (38 * alpha)));
            fill.setStyle(Paint.Style.FILL);
            c.drawRoundRect(rect, dp(1), dp(1), fill);
            float own = 0f;
            final Frame f = i < frames.size() ? frames.get(i) : null;
            if (phase == PHASE_DONE) own = 1f;
            else if (f != null && (f.state == 2 || f.state == 3)) own = 1f;
            else if (f != null && f.state == 1) own = clamp01(shownPct / 100f);
            if (own > 0.01f) {
                rect2.set(x, y, x + sw * own, y + h);
                fill.setColor(mulA(accent, (int) (255 * alpha)));
                c.drawRoundRect(rect2, dp(1), dp(1), fill);
            }
        }
    }

    private void drawBatchButtons(Canvas c, float pad, float inner, float y, float h,
                                  int accent, float alpha, boolean done, boolean failed) {
        final float bw = (inner - dp(8)) * 0.5f;
        if (done) {
            button(c, pad, y, pad + bw, y + h, Lang.f("查看全部 %d 张 ↗", totalFrames), 1, accent, alpha, HIT_VIEW_ALL);
            button(c, pad + bw + dp(8), y, pad + inner, y + h, "完成", 0, accent, alpha, HIT_DONE);
        } else if (failed) {
            button(c, pad, y, pad + bw, y + h, "知道了", 0, accent, alpha, HIT_DONE);
            button(c, pad + bw + dp(8), y, pad + inner, y + h, "查看最近导出", 1, accent, alpha, HIT_VIEW_ALL);
        } else {
            button(c, pad, y, pad + bw, y + h, paused ? "继续冲洗" : "暂停队列", 0, accent, alpha, HIT_PAUSE);
            button(c, pad + bw + dp(8), y, pad + inner, y + h, "取消队列", 2, accent, alpha, HIT_CANCEL_QUEUE);
        }
    }

    // ---------------------------------------------------------------- pieces

    private void button(Canvas c, float l, float t, float r, float b, String label,
                        int style, int accent, float alpha, int id) {
        fill.setStyle(Paint.Style.FILL);
        if (style == 1) fill.setColor(accent);
        else if (style == 2) fill.setColor(0x29EB4438);
        else fill.setColor(mulA(0x14FFFFFF, (int) (255 * alpha)));
        c.drawRoundRect(l, t, r, b, dp(12), dp(12), fill);
        text.setTypeface(A.monoM);
        text.setTextSize(dp(12f));
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(mulA(style == 1 ? 0xFFFFFFFF : (style == 2 ? 0xFFFF6E63 : 0xEBFFFFFF), (int) (255 * alpha)));
        text.setFontFeatureSettings("tnum");
        c.drawText(Lang.t(label), (l + r) * 0.5f, (t + b) * 0.5f + dp(4.2f), text);
        hots(id, l, t, r, b);
    }

    private void hots(int id, RectF r) {
        hots(id, r.left, r.top, r.right, r.bottom);
    }

    private void hots(int id, float l, float t, float r, float b) {
        if (hotCount >= hots.length) return;
        Hot h = hots[hotCount];
        if (h == null) {
            h = new Hot();
            hots[hotCount] = h;
        }
        h.id = id;
        h.l = l;
        h.t = t;
        h.r = r;
        h.b = b;
        ++hotCount;
    }

    /** The 52/42 dp frame: grey raw on the right, developed colour on the left. */
    private void drawDevelopingFrame(Canvas c, RectF r, int accent, float alpha, boolean scanline) {
        c.save();
        path.reset();
        path.addRoundRect(r, dp(4), dp(4), Path.Direction.CW);
        c.clipPath(path);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(mulA(0xFF161618, (int) (255 * alpha)));
        c.drawRect(r, fill);
        if (gray != null) {
            image.setColorFilter(null);
            drawCover(c, gray, r, alpha);
        }
        if (thumb != null) {
            final float p = phase == PHASE_DONE ? 1f : shownPct / 100f;
            if (p > 0.004f) {
                rect2.set(r.left, r.top, r.left + r.width() * p, r.bottom);
                c.save();
                c.clipRect(rect2);
                drawCover(c, thumb, r, alpha);
                c.restore();
            }
            if (phase == PHASE_RUNNING && p < 0.999f && scanline) {
                final float lx = r.left + r.width() * p;
                fill.setColor(mulA(accent, (int) (110 * alpha)));
                c.drawRect(lx - dp(2.5f), r.top, lx + dp(2.5f), r.bottom, fill);
                fill.setColor(mulA(accent, (int) (255 * alpha)));
                c.drawRect(lx - dp(0.75f), r.top, lx + dp(0.75f), r.bottom, fill);
                fill.setColor(mulA(0xCCFFFFFF, (int) (204 * alpha)));
                c.drawRect(lx - dp(0.2f), r.top, lx + dp(0.2f), r.bottom, fill);
            }
        }
        // The completion sheen: a slanted band that crosses the frame once.
        if (sheenT >= 0f) {
            final float p = clamp01(sheenT);
            final float bandW = r.width() * 0.55f;
            final float x = r.left - bandW + (r.width() + bandW * 2f) * p;
            c.save();
            c.rotate(-20f, r.centerX(), r.centerY());
            fill.setColor(mulA(0x66FFFFFF, (int) (102 * Math.sin(Math.PI * p) * alpha)));
            c.drawRect(x, r.top - dp(8), x + bandW, r.bottom + dp(8), fill);
            c.restore();
        }
        c.restore();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, dp(0.8f)));
        stroke.setColor(mulA(0x26FFFFFF, (int) (38 * alpha)));
        c.drawRoundRect(r, dp(4), dp(4), stroke);
    }

    /** Cover-crop the bitmap into the rectangle, like `object-fit: cover`. */
    private void drawCover(Canvas c, Bitmap b, RectF dst, float alpha) {
        if (b == null || b.isRecycled()) return;
        final float bw = b.getWidth(), bh = b.getHeight();
        if (bw <= 0 || bh <= 0) return;
        final float s = Math.max(dst.width() / bw, dst.height() / bh);
        final float sw = dst.width() / s, sh = dst.height() / s;
        final float sx = (bw - sw) * 0.5f, sy = (bh - sh) * 0.5f;
        src.set(Math.round(sx), Math.round(sy), Math.round(sx + sw), Math.round(sy + sh));
        image.setAlpha((int) (255 * clamp01(alpha)));
        c.drawBitmap(b, src, dst, image);
        image.setAlpha(255);
    }

    private void setThumb(Bitmap b) {
        if (thumb == b) return;
        thumb = b;
        gray = null;
        if (b == null) return;
        thumbRatio = b.getHeight() <= 0 ? 1f : b.getWidth() / (float) b.getHeight();
        try {
            final int w = Math.max(1, Math.min(160, b.getWidth()));
            final int h = Math.max(1, Math.round(w / Math.max(0.05f, thumbRatio)));
            final Bitmap small = Bitmap.createScaledBitmap(b, w, h, true);
            final Bitmap g = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final Canvas gc = new Canvas(g);
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(grayFilter);
            gc.drawBitmap(small, 0f, 0f, p);
            if (small != b) small.recycle();
            gray = g;
            thumb = b;
        } catch (Throwable t) {
            DebugSink.text("island", "thumb: " + t);
        }
    }

    // ---------------------------------------------------------------- strings

    /**
     * **A batch is extrapolated from finished frames, not from this frame's
     * own slice.**
     *
     * <p>`shownPct` is the four-slice blend (open 6 %, render 90 %, write 4 %)
     * and the render slice does not move until the host call returns -- so at
     * 6 % a 20 s frame had already spent 19 s and the old formula multiplied
     * that by sixteen ("约 19 分 46 秒" for a four-frame batch that finishes in
     * a minute and a half). The first frame now says 估计中, and every later
     * one multiplies the frames that actually finished by the count left.
     */
    private String etaText() {
        if (mode == MODE_BATCH) {
            long avg = 0L;
            int finished = 0;
            for (Frame f : frames) {
                if (f.doneAt > 0 && f.startedAt > 0 && f.doneAt >= f.startedAt) {
                    avg += f.doneAt - f.startedAt;
                    ++finished;
                }
            }
            if (finished == 0) return Lang.t("估计中");
            avg /= finished;
            int left = 0;
            for (Frame f : frames) if (f.state == 0) ++left;
            final long remain = (long) left * avg;
            final long sec = Math.max(1L, Math.round(remain / 1000.0));
            if (sec >= 60) return Lang.f("约 %d 分 %d 秒", sec / 60, sec % 60);
            return Lang.f("约 %d 秒", sec);
        }
        final float pct = shownPct;
        if (pct < 2.5f) return Lang.t("准备中");
        final long elapsed = now() - shownAtMs;
        if (elapsed < 900) return Lang.t("估计中");
        final double totalMs = elapsed / (pct / 100.0);
        final long remain = Math.max(0L, Math.round(totalMs - elapsed));
        final long sec = Math.max(1L, Math.round(remain / 1000.0));
        if (sec >= 60) return Lang.f("约 %d 分 %d 秒", sec / 60, sec % 60);
        return Lang.f("约 %d 秒", sec);
    }

    private String subStage() {
        if (phase != PHASE_RUNNING) return "";
        if (fotuActive) {
            if (fotuTotal > 0) return "TILE " + Math.min(fotuTotal, fotuDone + 1) + "/" + fotuTotal;
            return fotuPhase == 2 ? "WRITE · IO" : "LUT · 32F";
        }
        if (bands > 0) {
            final int b = Math.min(bands, band + (band < bands ? 1 : 0));
            return "TILE " + Math.max(1, b) + "/" + bands;
        }
        if (javaPhase == 0) return "RAW · EXIF";
        if (javaPhase == 2) return "WRITE · IO";
        return stageLabel.isEmpty() ? "DEVELOP" : shortNode(stageLabel);
    }

    private String frameStageLine() {
        if (phase != PHASE_RUNNING) return "";
        final String word = stage == 0 ? "DECODE" : stage == 1 ? "DEVELOP" : stage == 2 ? "BAND" : "ENCODE";
        if (bands > 0) return word + " · TILE " + Math.max(1, Math.min(bands, band + 1)) + "/" + bands;
        if (fotuActive && fotuTotal > 0) {
            return word + " · TILE " + Math.min(fotuTotal, fotuDone + 1) + "/" + fotuTotal;
        }
        return word + " · " + (javaPhase == 2 ? "WRITE" : javaPhase == 0 ? "EXIF" : "MIX");
    }

    private String shortWhy() {
        if (note == null || note.isEmpty()) return phase == PHASE_STOPPED ? Lang.t("已停止") : Lang.t("导出失败");
        final String s = SpkError.shortForm(note);
        return s.length() > 44 ? s.substring(0, 44) + "…" : s;
    }

    private static String shortNode(String s) {
        int i = s.lastIndexOf('.');
        if (i >= 0 && i + 1 < s.length()) s = s.substring(i + 1);
        s = s.replace("film_", "").replace("print_", "");
        return s.toUpperCase(Locale.US);
    }

    private String fit(String s, float sizePx, Typeface face, float maxW) {
        s = Lang.t(s);
        if (s == null) return "";
        if (A.measure(s, sizePx, face) <= maxW) return s;
        final String ell = "…";
        final float ew = A.measure(ell, sizePx, face);
        int lo = 0, hi = s.length();
        while (lo < hi) {
            final int mid = (lo + hi + 1) / 2;
            if (A.measure(s.substring(0, mid), sizePx, face) + ew <= maxW) lo = mid;
            else hi = mid - 1;
        }
        return s.substring(0, Math.max(0, lo)) + ell;
    }

    private static String pad2(int v) {
        return String.format(Locale.US, "%02d", Math.max(0, v));
    }

    /** The overall percentage of a batch: finished frames plus the live one. */
    private float overallPct() {
        if (phase == PHASE_DONE) return 100f;
        if (mode != MODE_BATCH) return shownPct;
        int done = 0;
        for (Frame f : frames) if (f.state == 2 || f.state == 3) ++done;
        final float live = currentFrame > 0 && currentFrame <= frames.size()
                && frames.get(currentFrame - 1).state == 1 ? shownPct / 100f : 0f;
        return Math.min(99.4f, (done + live) * 100f / Math.max(1, totalFrames));
    }

    // =====================================================================
    // probes (offscreen only; no product path calls these)
    // =====================================================================

    /** Test hook: force a deterministic state, then draw one frame. */
    void probeState(int modeIn, boolean expandedIn, int phaseIn, float pct, int frame, int totalOf,
                    String film, String specLine, Bitmap picture) {
        mode = modeIn;
        expanded = expandedIn;
        morphT = expandedIn ? 1f : 0f;
        phase = phaseIn;
        shownPct = pct;
        realPct = pct;
        shownAtMs = now() - 4000;   // a still has to show the estimate, not 「估计中」
        endedAtMs = now();
        currentFrame = Math.max(1, frame);
        totalFrames = Math.max(1, totalOf);
        title = film == null ? "" : film;
        spec = specLine == null ? "" : specLine;
        setThumb(picture);
        pulseT = -1f;
        sheenT = -1f;
        invalidate();
    }

    void probeFrames(ArrayList<Frame> list) {
        frames.clear();
        frames.addAll(list);
        totalFrames = Math.max(1, frames.size());
    }

    void probePulse(float v) {
        pulseT = v;
    }

    void probeSheen(float v) {
        sheenT = v;
    }
}
