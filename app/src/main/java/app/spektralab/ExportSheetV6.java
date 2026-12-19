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
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * **The export sheet, v6: a symmetric hairline matrix with no bottom edge.**
 *
 * <p>Every option group is a full-bleed grid that carries a 1 dp hairline on its
 * top and bottom and 1 dp between its cells -- nothing else. A choice is not
 * marked by a line under it; it is *lit*: the cell's own surface goes from
 * {@code cell-unselected} to {@code cell-selected} over 180 ms, a 5 dp square
 * pops into its top-right corner with a small overshoot, the title takes the
 * ink colour at 600 and the sub-label takes the accent. That is the whole
 * selection language, and it is why the grid has no outer box: the hairline
 * *is* the grid.
 *
 * <p>The sheet owns its state (scope, format, tier, the ordered picks) and
 * talks to the activity through {@link Host}. The export pipeline is untouched:
 * {@link Host#startExport} hands the activity the same format/tier/picks the
 * old panel did, and the progress view reads the engine's own counters rather
 * than inventing any.
 *
 * <p>Two sub-views cover the sheet: the format guide and the darkroom progress
 * telemetry. Neither is a new window -- they are siblings inside this frame, so
 * the sheet's own paper stays behind them.
 */
final class ExportSheetV6 extends FrameLayout {

    // ------------------------------------------------------------------ host

    interface ThumbReady { void ready(Bitmap b); }

    /** One frame, as the sheet needs it: a key, a name, a seed picture. */
    static final class Tile {
        final String key;
        final String name;
        final Bitmap thumb;
        final boolean current;
        Tile(String key, String name, Bitmap thumb, boolean current) {
            this.key = key;
            this.name = name == null ? "" : name;
            this.thumb = thumb;
            this.current = current;
        }
    }

    interface Host {
        boolean isFotu();
        /**
         * The frame the canvas is showing -- the one a single export writes.
         *
         * <p>**A single export is that frame, not the first row of the roll.**
         * The row/thumbnail used to name `tiles.get(0)`, so the panel described
         * the first photo in the strip while the file was the picture on the
         * canvas (SL-261212-0379: 蛋糕 on the canvas, 花 in the row).
         */
        String currentKey();
        /** Same question with the range: a batch has no clip to carry. */
        boolean formatAvailable(String id, boolean batch);
        String formatWhy(String id, boolean batch);
        boolean sizeAvailable(String format, String size);
        String sizeWhy(String format, String size);
        /** "24 MP · 约 22 秒" -- the file's own pixels, measured. */
        /** "24 MP" alone, for the batch form "24 MP × N". */
        String fullMp();
        /** "单缓冲 2048 MiB · 分块渲染", or "" when the driver did not say. */
        String bufferLine();
        int estimateSeconds(String format, String size, int count);
        int liveEdge();
        void setLiveEdge(int edge);
        boolean liveHasTwoEdges();
        void requestThumb(String key, int px, ThumbReady cb);
        void savePrefs(String format, String size);
        /**
         * **May an export start at all?** Answered before the sheet raises its
         * progress view, so a refusal (another export, a frame still opening,
         * the album permission still being asked) never leaves an empty queue
         * on screen. False also covers "asked, and I will call you back".
         */
        boolean readyToExport();
        boolean startExport(String format, String size, boolean batch, List<String> keys);
        void cancelExport();
        boolean exporting();
        /** {fired,total,band,bands,cancelled,done} or null. */
        int[] engineTick();
        String engineStage();
        /** {phase,done,total} or null. */
        int[] fotuTick();
        /** {total, ok, failed, remaining, stopping, current}. */
        int[] batchStats();
        String lastExportKey();
        /**
         * **The receipt comes back, it is not shouted past the dialog.** The
         * activity's own toast draws into the Activity's window; the sheet is a
         * Dialog on top of it, so a 「已创建预设」 shown that way is behind this
         * page -- which is exactly what a press looked like: nothing.
         */
        String createPreset();
        void setLocked(boolean locked);
        void reportProblems();
        void close();
        void mark(String what);
    }

    /** The one place the 创建预设 label is written. */
    private static final String PRESET_LABEL = "+ 创建预设 · 存到创意工坊「我的」";

    static final int EDGE_FULL = 2160;
    static final int EDGE_HALF = 1440;

    /** The two formats that write a motion clip; a batch has neither. */
    private static final String[] FMT_COMMON = {"jpeg", "uhdr", "live", "dev"};
    private static final String[] FMT_DESK = {"tiff", "tifflin", "dng"};
    private static final String[] TIERS = {"live", "preview", "full"};

    // --------------------------------------------------------------- tokens

    private final Archive A;
    private final Host host;
    private final List<Tile> tiles;
    private final float density;

    private final int cSheet, cCell, cCellOn, cHair, cInk, cInk2, cInkOff;
    private final int cAccent, cAccentFg, cDesel, cToastBg, cToastFg;

    // ---------------------------------------------------------------- state

    private String format = "jpeg";
    private String tier = "full";
    private boolean batch;
    private boolean marquee;
    /** Ordered picks; the list is the write order. */
    private final ArrayList<String> picks = new ArrayList<>();

    private final ArrayList<CellView> scopeCells = new ArrayList<>();
    private final ArrayList<CellView> fmtCells = new ArrayList<>();
    private final ArrayList<CellView> tierCells = new ArrayList<>();
    private CellView scopeSingle, scopeBatch, fullCell;
    private LinearLayout drawer;
    private TextView drawerCount, marqueeBtn, clearBtn, invertBtn;
    private BatchMarqueeGrid grid;
    private TextView noteText, footerLine, cta;
    /** The 创建预设 row; hidden in batch mode, where there is no one look. */
    private LinearLayout presetRow;
    private TextView preset;
    private LinearLayout liveRow;
    private TextView liveNative, liveHalf;
    private boolean drawerOpen;
    private ValueAnimator drawerAnim;

    private FrameLayout guide, progress;
    private LinearLayout foot;
    private TextView toast;
    private final Runnable toastHide = () -> {
        if (toast == null) return;
        toast.animate().alpha(0f).translationY(dp(8)).setDuration(200)
                .withEndAction(() -> toast.setVisibility(GONE)).start();
    };

    // -------------------------------------------------------------- progress

    private TextView progTag, progCounter, progPct, progName, progTile, progEta, progAction;
    private TextView[] progStages;
    private Bar2 progBar;
    private ScanThumb progThumb;
    private LinearLayout progQueue;
    private final ArrayList<TextView[]> progRows = new ArrayList<>();
    private final ArrayList<String> progKeys = new ArrayList<>();
    private boolean progVisible, progRunning, progDone, progBatch, progStopping;
    private long progStartedAt;
    private String progLastKey = "";
    private final Runnable progTick = this::tickProgress;

    ExportSheetV6(Context ctx, Archive archive, Host h, List<Tile> roll,
                  String fmt, String size, boolean batchSel) {
        super(ctx);
        A = archive == null ? new Archive(ctx, false) : archive;
        host = h;
        tiles = roll == null ? new ArrayList<Tile>() : roll;
        density = getResources().getDisplayMetrics().density;

        if (A.dark) {
            cSheet    = 0xFF0D0D0F;
            cCell     = 0xFF131316;
            cCellOn   = 0xFF1B1B20;
            cHair     = 0xFF242429;
            cInk      = 0xFFF4F4F6;
            cInk2     = 0xFF8A8A92;
            cInkOff   = 0xFF45454C;
            cAccent   = 0xFFFF6B00;
            cAccentFg = 0xFF0D0D0F;
            cDesel    = 0xFFE55347;
            cToastBg  = 0xFFF4F4F6;
            cToastFg  = 0xFF0D0D0F;
        } else {
            cSheet    = 0xFFF9F9F7;
            cCell     = 0xFFF1F1EC;
            cCellOn   = 0xFFFFFFFF;
            cHair     = 0xFFE2E2DC;
            cInk      = 0xFF111111;
            cInk2     = 0xFF6E6E6A;
            cInkOff   = 0xFFB4B4AE;
            cAccent   = 0xFF002FA7;
            cAccentFg = 0xFFFFFFFF;
            cDesel    = 0xFFB02A1E;
            cToastBg  = 0xFF111111;
            cToastFg  = 0xFFF9F9F7;
        }

        format = fmt == null ? "jpeg" : fmt;
        tier = size == null ? "full" : size;
        batch = batchSel && tiles.size() > 1;
        for (Tile t : tiles) picks.add(t.key);

        setBackgroundColor(0x00000000);
        build();
        clamp();
        refresh(false);
    }

    // ------------------------------------------------------------- utilities

    private int dp(float v) { return Math.round(v * density); }

    private static boolean hasCjk(CharSequence s) {
        for (int i = 0; s != null && i < s.length(); ++i) {
            final char c = s.charAt(i);
            if ((c >= 0x2E80 && c <= 0x9FFF) || (c >= 0x3000 && c <= 0x303F)
                    || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFF65)) return true;
        }
        return false;
    }

    /** A TextView in the sheet's own type system: px sizes, one face per glyph. */
    private TextView text(String s, float sizeDp, int color, Typeface latin) {
        final TextView t = new TextView(getContext());
        t.setText(A.runs(s, latin));
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeDp * density);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        // **`setSingleLine(true)` is not "one line".** It also turns on
        // horizontally scrolling, and a horizontal TextView clips its own text
        // on full-width rows -- the footer telemetry drew nothing at all, even
        // for pure ASCII (measured on the offscreen renderer). `setMaxLines(1)`
        // with an ellipsis is the one-line-with-ellipsis that stays in view.
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private TextView mono(String s, float sizeDp, int color) {
        final TextView t = text(s, sizeDp, color, A.mono);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private static String pad2(int n) { return String.format(Locale.US, "%02d", n); }

    private void say(String msg) {
        if (toast == null || msg == null || msg.isEmpty()) return;
        toast.setText(A.runs(msg, A.mono));
        toast.setVisibility(VISIBLE);
        toast.animate().cancel();
        toast.setAlpha(0f);
        toast.setTranslationY(dp(8));
        toast.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(Archive.EASE).start();
        toast.removeCallbacks(toastHide);
        toast.postDelayed(toastHide, 2000);
    }

    /** A 1 dp rule; the sheet has no other kind of line. */
    private View rule(int color) {
        final View v = new View(getContext());
        v.setBackgroundColor(color);
        return v;
    }

    private int hair() { return Math.max(1, dp(1)); }

    private boolean fmtOk(String id) { return host.formatAvailable(id, batch); }

    private boolean tierOk(String t) { return host.sizeAvailable(format, t); }

    /** The selection can never name something the engine will refuse. */
    private void clamp() {
        if (!fmtOk(format)) format = "jpeg";
        if (!tierOk(tier)) tier = tierOk("preview") ? "preview" : "full";
    }

    private int selCount() { return picks.size(); }

    private boolean inPicks(String key) { return picks.contains(key); }

    private static String fmtTitle(String id) {
        switch (id) {
            case "uhdr":    return "Ultra HDR";
            case "live":    return "实况照片";
            case "dev":     return "显影";
            case "tiff":    return "TIFF 16位";
            case "tifflin": return "TIFF 线性";
            case "dng":     return "DNG";
            default:        return "JPEG";
        }
    }

    private static String fmtSub(String id) {
        switch (id) {
            case "uhdr":    return "JPEG + 增益图";
            case "live":    return "静帧 + 动图";
            case "dev":     return "负片转正片";
            case "tiff":    return "编码 16 位";
            case "tifflin": return "线性光";
            case "dng":     return "Adobe DNG";
            default:        return "通用 · 8 位";
        }
    }

    private static String tierTitle(String id) {
        switch (id) {
            case "live": return "实时画质";
            case "full": return "原图全尺寸";
            default:     return "预览 3400";
        }
    }

    private static String tierSub(String id) {
        switch (id) {
            case "live":    return "当前预览 · 极速";
            case "preview": return "社交推荐 · 数秒";
            // **A placeholder, replaced on the first refresh.** The sub-label
            // exists for all three tiers so the grid never changes height when
            // the full tier's own numbers arrive.
            default:        return "原始像素";
        }
    }

    // --------------------------------------------------------------- build

    private void build() {
        final LinearLayout sheet = new LinearLayout(getContext());
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundColor(cSheet);

        // 1. header
        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(16), dp(20), dp(14));
        final LinearLayout titleRow = new LinearLayout(getContext());
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView kicker = mono("EXPORT", 12, cAccent);
        kicker.setTypeface(A.monoS);
        kicker.setLetterSpacing(0.04f);
        titleRow.addView(kicker, new LinearLayout.LayoutParams(-2, -2));
        titleRow.addView(text(" / 导出照片", 13, cInk, A.sansM),
                new LinearLayout.LayoutParams(-2, -2));
        head.addView(titleRow, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView guideBtn = text("说明", 12.5f, cInk2, A.sans);
        guideBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        guideBtn.setOnClickListener(v -> openGuide());
        head.addView(guideBtn, new LinearLayout.LayoutParams(-2, -2));
        final TextView closeBtn = text("关闭", 12.5f, cInk, A.sansM);
        closeBtn.setPadding(dp(10), dp(6), 0, dp(6));
        closeBtn.setOnClickListener(v -> host.close());
        head.addView(closeBtn, new LinearLayout.LayoutParams(-2, -2));
        sheet.addView(head, new LinearLayout.LayoutParams(-1, -2));
        sheet.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));

        // 2. body -- one scrolling column of full-bleed matrices
        final LinearLayout body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(16), 0, dp(20));

        sectionLabel(body, "01", "导出范围");
        body.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
        final LinearLayout scopeRow = new LinearLayout(getContext());
        scopeRow.setOrientation(LinearLayout.HORIZONTAL);
        scopeSingle = new CellView("single", "当前照片", null, 2, 12.5f, true);
        scopeBatch = new CellView("batch", "批量导出", null, 2, 12.5f, true);
        scopeSingle.setOnClickListener(v -> setBatch(false));
        scopeBatch.setOnClickListener(v -> setBatch(true));
        scopeSingle.setDivider(true);
        scopeRow.addView(scopeSingle, new LinearLayout.LayoutParams(0, dp(46), 1f));
        scopeRow.addView(scopeBatch, new LinearLayout.LayoutParams(0, dp(46), 1f));
        scopeCells.add(scopeSingle);
        scopeCells.add(scopeBatch);
        body.addView(scopeRow, new LinearLayout.LayoutParams(-1, dp(46)));
        body.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));

        // **The drawer lives between the scope matrix and the format matrix.**
        // It is a child of the scrolling body, so growing it grows the content
        // and nothing else -- the header and the footer never move.
        drawer = new LinearLayout(getContext());
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(cCell);
        buildDrawer();
        drawer.setVisibility(GONE);
        body.addView(drawer, new LinearLayout.LayoutParams(-1, 0));
        body.addView(new View(getContext()), new LinearLayout.LayoutParams(-1, dp(20)));

        sectionLabel(body, "02", "常用格式");
        addMatrix(body, FMT_COMMON, fmtCells, 2);
        body.addView(new View(getContext()), new LinearLayout.LayoutParams(-1, dp(20)));

        sectionLabel(body, "03", "桌面后期");
        addMatrix(body, FMT_DESK, fmtCells, 3);
        body.addView(new View(getContext()), new LinearLayout.LayoutParams(-1, dp(20)));

        // Engine telemetry note: a 2 dp accent rule on the left, nothing else.
        final LinearLayout noteRow = new LinearLayout(getContext());
        noteRow.setOrientation(LinearLayout.HORIZONTAL);
        noteRow.setPadding(dp(20), 0, dp(20), 0);
        noteRow.addView(rule(cAccent), new LinearLayout.LayoutParams(dp(2), -1));
        noteText = mono("", 10.5f, cInk2);
        final LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        nlp.leftMargin = dp(10);
        noteRow.addView(noteText, nlp);
        body.addView(noteRow, new LinearLayout.LayoutParams(-1, -2));
        body.addView(new View(getContext()), new LinearLayout.LayoutParams(-1, dp(20)));

        sectionLabel(body, "04", "画质与尺寸");
        addMatrix(body, TIERS, tierCells, 3);

        final SheetScroll scroll = new SheetScroll(getContext());
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // The live clip's own dial: it belongs to the format, not to a matrix.
        liveRow = new LinearLayout(getContext());
        liveRow.setOrientation(LinearLayout.HORIZONTAL);
        liveRow.setPadding(dp(20), 0, dp(20), dp(10));
        liveNative = clipChip("原生动图", EDGE_FULL);
        liveHalf = clipChip("1440 半价档", EDGE_HALF);
        final LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(-2, dp(26));
        l1.rightMargin = dp(6);
        liveRow.addView(liveNative, l1);
        liveRow.addView(liveHalf, new LinearLayout.LayoutParams(-2, dp(26)));
        liveRow.setVisibility(GONE);
        sheet.addView(liveRow, new LinearLayout.LayoutParams(-1, -2));

        // 3. footer
        sheet.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
        foot = new LinearLayout(getContext());
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setPadding(dp(20), dp(12), dp(20), dp(20));
        // **A preset is a decision, not a side effect of exporting.** It sits in
        // the fixed footer, above the estimate line: the reader has to be able
        // to see it without scrolling (1.7.8cv had it at the bottom of the 说明
        // page, which is about format differences -- the button was there and
        // nobody found it). In batch mode there is no single frame to capture,
        // so it steps aside and the footer loses its height with it.
        presetRow = new LinearLayout(getContext());
        presetRow.setPadding(0, 0, 0, dp(10));
        preset = new TextView(getContext());
        preset.setText(A.runs(PRESET_LABEL, A.sansM));
        preset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        preset.setTextColor(cAccent);
        preset.setGravity(Gravity.CENTER);
        final android.graphics.drawable.GradientDrawable pbg =
                new android.graphics.drawable.GradientDrawable();
        pbg.setCornerRadius(0f);
        pbg.setColor(0x00000000);
        pbg.setStroke(hair(), cAccent);
        preset.setBackground(pbg);
        preset.setOnClickListener(v -> {
            // **A press has to look like a press.** The sentence goes in this
            // sheet's own toast (the activity's toast is behind this window),
            // and a created preset also flips the button for a moment.
            final String msg = host.createPreset();
            if (msg == null || msg.isEmpty()) return;
            say(msg);
            if (msg.startsWith("已创建")) {
                preset.setText(A.runs("✓ 已存到「我的」", A.sansM));
                preset.postDelayed(() -> {
                    if (preset != null) preset.setText(A.runs(PRESET_LABEL, A.sansM));
                }, 1600);
            }
        });
        presetRow.addView(preset, new LinearLayout.LayoutParams(-1, dp(40)));
        foot.addView(presetRow, new LinearLayout.LayoutParams(-1, -2));

        footerLine = mono("", 10.5f, cInk2);
        footerLine.setGravity(Gravity.CENTER);
        final LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.bottomMargin = dp(10);
        foot.addView(footerLine, flp);
        cta = mono("", 13, cAccentFg);
        cta.setGravity(Gravity.CENTER);
        cta.setBackgroundColor(cAccent);
        cta.setOnClickListener(v -> beginExport());
        foot.addView(cta, new LinearLayout.LayoutParams(-1, dp(48)));
        sheet.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        buildGuide();
        buildProgress();

        toast = mono("", 11, cToastFg);
        toast.setPadding(dp(14), dp(7), dp(14), dp(7));
        toast.setBackgroundColor(cToastBg);
        toast.setVisibility(GONE);
        final FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tlp.bottomMargin = dp(84);
        addView(toast, tlp);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // **The toast rides above whatever the footer is now.** It used to sit a
        // fixed 84 dp from the bottom -- above a 100 dp footer, inside a 156 dp
        // one (the 创建预设 row moved the bottom edge).
        if (toast != null && foot != null) {
            final int want = Math.max(dp(12), (b - t) - foot.getTop() + dp(10));
            final ViewGroup.LayoutParams lp = toast.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams
                    && ((FrameLayout.LayoutParams) lp).bottomMargin != want) {
                ((FrameLayout.LayoutParams) lp).bottomMargin = want;
                toast.setLayoutParams(lp);
            }
        }
    }

    private void sectionLabel(LinearLayout body, String no, String name) {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(20), 0, dp(20), dp(8));
        final TextView n = mono(no, 10.5f, cAccent);
        n.setTypeface(A.monoS);
        row.addView(n, new LinearLayout.LayoutParams(-2, -2));
        final TextView t = text(name, 11.5f, cInk2, A.sansM);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = dp(8);
        row.addView(t, tlp);
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** A full-bleed grid: 1 dp above, 1 dp below, 1 dp between -- no outer box. */
    private void addMatrix(LinearLayout body, String[] ids, List<CellView> into, int cols) {
        body.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
        final LinearLayout gridRows = new LinearLayout(getContext());
        gridRows.setOrientation(LinearLayout.VERTICAL);
        for (int start = 0; start < ids.length; start += cols) {
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            final int end = Math.min(ids.length, start + cols);
            for (int i = start; i < end; ++i) {
                final String id = ids[i];
                final boolean tiers = into == tierCells;
                final String t = tiers ? tierTitle(id) : fmtTitle(id);
                final String s = tiers ? tierSub(id) : fmtSub(id);
                final CellView c = new CellView(id, t, s, cols, cols == 3 ? 12 : 13, false);
                if (i < end - 1) c.setDivider(true);
                final String cellId = id;
                c.setOnClickListener(v -> pick(into, cellId));
                row.addView(c, new LinearLayout.LayoutParams(0, dp(60), 1f));
                into.add(c);
                if (tiers && "full".equals(id)) fullCell = c;
            }
            gridRows.addView(row, new LinearLayout.LayoutParams(-1, dp(60)));
            if (end < ids.length) {
                gridRows.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
            }
        }
        body.addView(gridRows, new LinearLayout.LayoutParams(-1, -2));
        body.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
    }

    private void pick(List<CellView> group, String id) {
        if (group == fmtCells) {
            if (!fmtOk(id)) { say(host.formatWhy(id, batch)); return; }
            if (id.equals(format)) return;
            format = id;
            clamp();
            refresh(true);
            return;
        }
        if (group == tierCells) {
            if (!tierOk(id)) { say(host.sizeWhy(format, id)); return; }
            if (id.equals(tier)) return;
            tier = id;
            refresh(true);
            return;
        }
        setBatch("batch".equals(id));
    }

    private void setBatch(boolean on) {
        if (on && tiles.size() <= 1) {
            say("照片栏只有 1 张，没有可批量导出的照片");
            return;
        }
        if (on && !batch && selCount() == 0) for (Tile t : tiles) picks.add(t.key);
        batch = on;
        clamp();
        refresh(true);
    }

    private TextView clipChip(String label, final int edge) {
        final TextView t = text(label, 11, cInk2, A.sansM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setOnClickListener(v -> { host.setLiveEdge(edge); refresh(false); });
        return t;
    }

    // ---------------------------------------------------------------- cell

    /**
     * **One matrix cell, lit rather than underlined.**
     *
     * <p>The background walks from {@code cell-unselected} to
     * {@code cell-selected} in 180 ms; a 5 dp square pops into the top-right
     * corner with a small overshoot; the title takes the ink colour at 600 and
     * the sub-label takes the accent. There is no line under a selected cell,
     * and there is no outer box around the grid -- the 1 dp hairs *are* the
     * grid.
     */
    private final class CellView extends FrameLayout {
        final String id;
        final TextView title;
        final TextView sub;
        private final int cols;
        private String titleText;
        private boolean divider;
        private boolean selected, disabled;
        private float selT, dotT;
        private ValueAnimator selAnim, dotAnim;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dot = new RectF();

        CellView(String id, String title, String subText, int cols, float titleDp,
                 boolean centred) {
            super(ExportSheetV6.this.getContext());
            this.id = id;
            this.cols = cols;
            titleText = title;
            setWillNotDraw(false);
            setClickable(true);
            setFocusable(true);

            final LinearLayout col = new LinearLayout(getContext());
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(centred ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
            col.setPadding(dp(cols == 3 ? 16 : 20), 0, dp(cols == 3 ? 16 : 20), 0);
            final boolean monoTitle = !hasCjk(title);
            this.title = text(title, titleDp, cInk2, monoTitle ? A.monoM : A.sansM);
            col.addView(this.title, new LinearLayout.LayoutParams(-1, -2));
            if (subText != null) {
                sub = text(subText, cols == 3 ? 10 : 10.5f, cInk2, A.mono);
                final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
                slp.topMargin = dp(4);
                col.addView(sub, slp);
            } else {
                sub = null;
            }
            addView(col, new FrameLayout.LayoutParams(-1, -1));
            setOnTouchListener((v, e) -> {
                final int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    animate().cancel();
                    animate().scaleX(0.985f).scaleY(0.985f).setDuration(60).start();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    animate().cancel();
                    animate().scaleX(1f).scaleY(1f).setDuration(60).start();
                }
                return false;
            });
            restyle();
        }

        void setDivider(boolean on) { divider = on; invalidate(); }

        void setTitleText(String s) {
            if (s.equals(titleText)) return;
            titleText = s;
            restyle();
        }

        void setSubText(String s) {
            if (sub != null) sub.setText(A.runs(s, A.mono));
        }

        void setState(boolean sel, boolean off, boolean animate) {
            final boolean selChanged = sel != selected;
            final boolean offChanged = off != disabled;
            if (selChanged) {
                selected = sel;
                if (selAnim != null) { selAnim.cancel(); selAnim = null; }
                if (animate) {
                    selAnim = ValueAnimator.ofFloat(selT, sel ? 1f : 0f);
                    selAnim.setDuration(180);
                    selAnim.setInterpolator(new android.view.animation.PathInterpolator(
                            0.2f, 0.8f, 0.2f, 1f));
                    selAnim.addUpdateListener(a -> {
                        selT = (Float) a.getAnimatedValue();
                        invalidate();
                    });
                    selAnim.start();
                } else {
                    selT = sel ? 1f : 0f;
                }
                if (dotAnim != null) { dotAnim.cancel(); dotAnim = null; }
                if (sel && animate) {
                    dotAnim = ValueAnimator.ofFloat(0f, 1f);
                    dotAnim.setDuration(240);
                    dotAnim.setInterpolator(Archive.SPRING);
                    dotAnim.addUpdateListener(a -> {
                        dotT = (Float) a.getAnimatedValue();
                        invalidate();
                    });
                    dotAnim.start();
                } else {
                    dotT = sel ? 1f : 0f;
                }
            }
            if (selChanged || offChanged) {
                disabled = off;
                restyle();
            }
            invalidate();
        }

        private void restyle() {
            final boolean monoTitle = !hasCjk(titleText);
            final Typeface face = monoTitle ? (selected ? A.monoS : A.monoM)
                    : (selected ? A.sansS : A.sansM);
            title.setText(A.runs(titleText, face));
            title.getPaint().setFakeBoldText(!monoTitle && selected);
            if (disabled) {
                title.setTextColor(cInkOff);
                if (sub != null) { sub.setTextColor(cInkOff); sub.setAlpha(1f); }
                return;
            }
            title.setTextColor(selected ? cInk : cInk2);
            if (sub != null) {
                sub.setTextColor(selected ? cAccent : cInk2);
                sub.setAlpha(selected ? 1f : 0.78f);
                sub.getPaint().setFakeBoldText(selected);
            }
        }

        @Override protected void onDraw(Canvas c) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Archive.mix(cCell, cCellOn, selT));
            c.drawRect(0, 0, getWidth(), getHeight(), p);
            if (divider) {
                p.setColor(cHair);
                c.drawRect(getWidth() - hair(), 0, getWidth(), getHeight(), p);
            }
            if (dotT > 0.001f) {
                // 5 dp square, 10 dp from the top and the right. The overshoot
                // lives in the interpolator, so the box never changes size.
                final float cx = getWidth() - dp(10) - dp(2.5f);
                final float cy = dp(10) + dp(2.5f);
                final float s = dp(5) * dotT;
                p.setColor(Archive.alpha(cAccent, Math.min(1f, dotT * 1.6f)));
                dot.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f);
                c.drawRect(dot, p);
            }
        }
    }

    // -------------------------------------------------------------- scroll

    /**
     * **A scroller with no scrollbar and no platform overscroller.**
     *
     * <p>`ScrollView` is not used: on this ROM it reads `Settings.Global`
     * through its touchpad stub (which throws in an off-screen probe), and it
     * draws a scrollbar the sheet must not have. The position is a translation
     * and the fling is a `ValueAnimator`, so the edge stays absolutely clean.
     */
    private final class SheetScroll extends FrameLayout {
        private float downX, downY, lastY;
        private boolean dragging;
        private VelocityTracker vt;
        private ValueAnimator fling;
        private int pos;

        SheetScroll(Context c) {
            super(c);
            setClipChildren(true);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            final int mode = MeasureSpec.getMode(hSpec);
            final int max = MeasureSpec.getSize(hSpec);
            int content = 0;
            if (getChildCount() > 0) {
                getChildAt(0).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                content = getChildAt(0).getMeasuredHeight();
            }
            setMeasuredDimension(w, mode == MeasureSpec.UNSPECIFIED ? content
                    : mode == MeasureSpec.AT_MOST ? Math.min(content, max) : max);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            if (getChildCount() == 0) return;
            final View child = getChildAt(0);
            child.layout(0, 0, r - l, child.getMeasuredHeight());
            clamp();
        }

        int maxScroll() {
            if (getChildCount() == 0) return 0;
            return Math.max(0, getChildAt(0).getMeasuredHeight() - getHeight());
        }

        void clamp() {
            final int max = maxScroll();
            if (pos > max) pos = max;
            if (pos < 0) pos = 0;
            if (getChildCount() > 0) getChildAt(0).setTranslationY(-pos);
        }

        void scrollToPos(int y) {
            pos = Math.max(0, Math.min(maxScroll(), y));
            if (getChildCount() > 0) getChildAt(0).setTranslationY(-pos);
        }

        void stop() {
            if (fling != null) { fling.cancel(); fling = null; }
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    lastY = downY;
                    dragging = false;
                    stop();
                    return false;
                case MotionEvent.ACTION_MOVE: {
                    final float dy = e.getY() - downY, dx = e.getX() - downX;
                    if (!dragging && Math.abs(dy) > dp(6) && Math.abs(dy) > Math.abs(dx)) {
                        dragging = true;
                        lastY = e.getY();
                        return true;
                    }
                    return false;
                }
                default:
                    return false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastY = e.getY();
                    stop();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final float dy = lastY - e.getY();
                    lastY = e.getY();
                    scrollToPos(pos + Math.round(dy));
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (e.getActionMasked() == MotionEvent.ACTION_UP && vt != null) {
                        vt.computeCurrentVelocity(1000);
                        final float v = vt.getYVelocity();
                        if (Math.abs(v) > 300f) startFling(v);
                    }
                    if (vt != null) { vt.recycle(); vt = null; }
                    dragging = false;
                    return true;
                }
            }
            return true;
        }

        private void startFling(float vy) {
            final int from = pos;
            int target = from + Math.round(-vy * 0.22f);
            target = Math.max(0, Math.min(maxScroll(), target));
            if (target == from) return;
            stop();
            fling = ValueAnimator.ofInt(from, target);
            fling.setDuration(Math.max(160, Math.min(900, Math.abs(target - from) * 2)));
            fling.setInterpolator(new android.view.animation.DecelerateInterpolator(2.4f));
            fling.addUpdateListener(a -> scrollToPos((Integer) a.getAnimatedValue()));
            fling.start();
        }
    }

    // -------------------------------------------------------------- drawer

    private void buildDrawer() {
        final LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(12), dp(20), dp(10));
        drawerCount = mono("", 11, cInk);
        bar.addView(drawerCount, new LinearLayout.LayoutParams(0, -2, 1f));

        marqueeBtn = ctrl("⊞ 框选");
        marqueeBtn.setOnClickListener(v -> { marquee = !marquee; refresh(false); });
        final LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(-2, dp(22));
        m1.rightMargin = dp(6);
        bar.addView(marqueeBtn, m1);
        clearBtn = ctrl("清空");
        clearBtn.setOnClickListener(v -> { picks.clear(); refresh(false); });
        final LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(-2, dp(22));
        m2.rightMargin = dp(6);
        bar.addView(clearBtn, m2);
        invertBtn = ctrl("反选");
        invertBtn.setOnClickListener(v -> {
            final ArrayList<String> next = new ArrayList<>();
            for (Tile t : tiles) if (!inPicks(t.key)) next.add(t.key);
            picks.clear();
            picks.addAll(next);
            refresh(false);
        });
        bar.addView(invertBtn, new LinearLayout.LayoutParams(-2, dp(22)));
        drawer.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        grid = new BatchMarqueeGrid(getContext(), A.mono, A.monoS, A.han);
        grid.setColors(cAccent, cAccentFg, cHair, cCellOn, cDesel);
        grid.setFlat(true);
        final ArrayList<BatchMarqueeGrid.Tile> list = new ArrayList<>();
        for (int i = 0; i < tiles.size(); ++i) {
            final Tile t = tiles.get(i);
            list.add(new BatchMarqueeGrid.Tile(t.key, pad2(i + 1), t.thumb, t.current));
        }
        grid.setTiles(list);
        grid.setListener(new BatchMarqueeGrid.Listener() {
            @Override public boolean isSelected(String key) { return inPicks(key); }
            @Override public void onTap(String key) {
                if (!picks.remove(key)) picks.add(key);
                refresh(false);
            }
            @Override public void onMarquee(boolean select, ArrayList<String> keys) {
                for (String k : keys) {
                    if (select) { if (!inPicks(k)) picks.add(k); }
                    else picks.remove(k);
                }
                refresh(false);
            }
        });
        drawer.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        drawer.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
    }

    private TextView ctrl(String label) {
        final TextView t = text(label, 10.5f, cInk2, A.sansM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(7), 0, dp(7), 0);
        return t;
    }

    private void styleCtrl(TextView t, boolean on) {
        final android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(0f);
        bg.setColor(on ? cAccent : cCell);
        if (!on) bg.setStroke(hair(), cHair);
        t.setBackground(bg);
        t.setTextColor(on ? cAccentFg : cInk2);
    }

    private void styleChip(TextView t, boolean on) {
        final android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(0f);
        bg.setColor(on ? cCellOn : cCell);
        bg.setStroke(hair(), on ? cAccent : cHair);
        t.setBackground(bg);
        t.setTextColor(on ? cInk : cInk2);
    }

    private void requestThumbs() {
        final int px = dp(96);
        for (final Tile t : tiles) {
            if (t.thumb != null) continue;
            host.requestThumb(t.key, px, b -> {
                if (b == null || grid == null) return;
                grid.setThumbnail(t.key, b);
                if (progVisible && t.key.equals(progLastKey)) progThumb.setBitmap(b);
            });
        }
    }

    // -------------------------------------------------------------- refresh

    private void refresh(boolean animate) {
        final int total = tiles.size();
        final int sel = selCount();

        scopeSingle.setState(!batch, false, animate);
        scopeBatch.setState(batch, total <= 1, animate);
        // **A batch develops with the canvas' recipe**, but the button says
        // 「存到我的」 about a *preset*, and a preset is a look someone keeps
        // -- the batch's chips each keep their own crop and rebate, so what the
        // button would store is not what the queue writes. Still hidden.
        if (presetRow != null) presetRow.setVisibility(batch ? GONE : VISIBLE);
        scopeBatch.setTitleText(batch
                ? Lang.f("批量导出 · %1$d / %2$d 张", sel, total)
                : Lang.f("批量导出 · %2$d 张", sel, total));

        for (CellView c : fmtCells) c.setState(c.id.equals(format), !fmtOk(c.id), animate);
        for (CellView c : tierCells) c.setState(c.id.equals(tier), !tierOk(c.id), animate);

        // **A batch develops with the canvas' recipe**, not with each chip's
        // stored look (see `MainActivity.lookForBatch`). The strip can hold
        // photographs stored with another film or meter, and this row is the
        // one place the rule is visible before the queue starts -- the meter
        // chip used to flip mid-run, which read as 「测光自己变了」.
        noteText.setText(A.runs(batch
                ? Lang.t("批量按画布上的胶片与参数冲洗；每张保留自己的裁切、片边与日期")
                : host.isFotu()
                ? "fotufilm 引擎 · 仅按原图尺寸出片，不提供 3400 / 实时档"
                : "spektrafilm 引擎 · 支持全尺寸与分级采样出片", A.mono));

        final int count = batch ? Math.max(1, sel) : 1;
        // **One frame is one frame.** In single mode the pick set still holds
        // the whole roll (that is what 批量导出 starts from), so reading its size
        // here made the footer promise "~132 秒" for one photograph.
        final int frames = batch ? Math.max(1, sel) : 1;
        final int est = host.estimateSeconds(format, tier, frames);
        if (fullCell != null) {
            final String mp = host.fullMp();
            final int fullSec = host.estimateSeconds(format, "full", frames);
            final String wide = batch && sel > 0
                    ? Lang.f("%1$s × %2$d · ~%3$d 秒", mp, sel, fullSec)
                    : Lang.f("%1$s · ~%2$d 秒", mp, fullSec);
            // **A third of the sheet is 99 dp of text.** The long form is what
            // the sheet wants; when the numbers make it wider than the cell the
            // short form says the same thing without an ellipsis.
            final String tight = batch && sel > 0
                    ? Lang.f("%1$d 张 · ~%2$d 秒", sel, fullSec)
                    : Lang.f("~%1$d 秒", fullSec);
            final float room = (getWidth() > 0 ? getWidth()
                    : getResources().getDisplayMetrics().widthPixels) / 3f - dp(32);
            fullCell.setSubText(A.measure(wide, 9.5f * density, A.mono) <= room ? wide : tight);
        }

        final String buf = host.bufferLine();
        footerLine.setText(A.runs((buf.isEmpty() ? "" : buf + " · ")
                + Lang.f("分块渲染 · 预计 %1$d 秒", est), A.mono));

        final boolean zero = batch && sel == 0;
        cta.setText(A.runs(zero ? "请至少选择 1 张照片"
                : batch ? Lang.f("批量导出 %1$d 张 · %2$s %3$s", sel,
                        Lang.t(fmtTitle(format)), Lang.t(tierTitle(tier)))
                : Lang.t("导出") + " " + Lang.t(fmtTitle(format))
                        + " · " + Lang.t(tierTitle(tier)), A.mono));
        cta.setBackgroundColor(zero ? cCell : cAccent);
        cta.setTextColor(zero ? cInkOff : cAccentFg);
        cta.setEnabled(!zero);

        final boolean two = "live".equals(format) && host.liveHasTwoEdges();
        liveRow.setVisibility(two ? VISIBLE : GONE);
        if (two) {
            styleChip(liveNative, host.liveEdge() != EDGE_HALF);
            styleChip(liveHalf, host.liveEdge() == EDGE_HALF);
        }

        drawerCount.setText(A.runs(Lang.f("当前照片栏 已选 %1$d / %2$d", sel, total), A.mono));
        styleCtrl(marqueeBtn, marquee);
        styleCtrl(clearBtn, false);
        styleCtrl(invertBtn, false);
        if (grid != null) {
            grid.setMarqueeMode(marquee);
            grid.setSelection(picks);
        }
        animateDrawer(batch && total > 1);
    }

    /** 280 ms ease-out: the drawer grows from zero and the content follows. */
    private void animateDrawer(final boolean open) {
        if (open == drawerOpen) return;
        drawerOpen = open;
        if (drawerAnim != null) { drawerAnim.cancel(); drawerAnim = null; }
        final ViewGroup.LayoutParams lp = drawer.getLayoutParams();
        if (!open) {
            lp.height = 0;
            drawer.setLayoutParams(lp);
            drawer.setVisibility(GONE);
            return;
        }
        drawer.setVisibility(VISIBLE);
        lp.height = -2;
        drawer.setLayoutParams(lp);
        drawer.measure(MeasureSpec.makeMeasureSpec(
                        Math.max(1, getWidth() > 0 ? getWidth() : getResources()
                                .getDisplayMetrics().widthPixels), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        final int full = drawer.getMeasuredHeight();
        drawerAnim = ValueAnimator.ofInt(0, full);
        drawerAnim.setDuration(280);
        drawerAnim.setInterpolator(Archive.EASE);
        drawerAnim.addUpdateListener(a -> {
            final ViewGroup.LayoutParams l = drawer.getLayoutParams();
            l.height = (Integer) a.getAnimatedValue();
            drawer.setLayoutParams(l);
        });
        drawerAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) {
                if (drawerAnim != x) return;
                drawerAnim = null;
                final ViewGroup.LayoutParams l = drawer.getLayoutParams();
                l.height = -2;
                drawer.setLayoutParams(l);
            }
        });
        drawerAnim.start();
        requestThumbs();
    }

    // --------------------------------------------------------------- guide

    private void buildGuide() {
        guide = new FrameLayout(getContext());
        guide.setBackgroundColor(cSheet);
        guide.setVisibility(GONE);
        guide.setClickable(true);
        guide.setFocusable(true);

        final LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(16), dp(20), dp(14));
        final LinearLayout titleRow = new LinearLayout(getContext());
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView kicker = mono("GUIDE", 12, cAccent);
        kicker.setTypeface(A.monoS);
        kicker.setLetterSpacing(0.04f);
        titleRow.addView(kicker, new LinearLayout.LayoutParams(-2, -2));
        titleRow.addView(text(" / 导出格式说明", 13, cInk, A.sansM),
                new LinearLayout.LayoutParams(-2, -2));
        head.addView(titleRow, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView back = mono("← 返回导出", 12, cAccent);
        back.setPadding(dp(10), dp(6), 0, dp(6));
        back.setOnClickListener(v -> guide.setVisibility(GONE));
        head.addView(back, new LinearLayout.LayoutParams(-2, -2));
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));
        col.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));

        final LinearLayout list = new LinearLayout(getContext());
        list.setOrientation(LinearLayout.VERTICAL);
        final String[][] rows = {
                {"JPEG · 通用 · 8 位",
                        "标准 8 位成片，兼顾文件体积与设备兼容性，适合直接分享与日常归档。"},
                {"Ultra HDR · JPEG + 增益图",
                        "在兼容 JPEG 中内嵌 HDR Gainmap，支持 HDR 显示屏完整还原胶片高光肩部。"},
                {"实况照片 · 静帧 + 动图",
                        "保留动态视频轨并套用胶片色彩（仅单张导出且 spektrafilm 引擎支持）。"},
                {"显影 · 负片转正片",
                        "针对翻拍彩色负片去除橙罩并反转显影，仅单张精调模式可用。"},
                {"TIFF 16位 · 编码 16 位",
                        "16 位无损色彩深度成片，保留细腻明暗渐变，适合桌面端进一步调色。"},
                {"TIFF 线性 · 线性光",
                        "未经伽马曲线压缩的线性光度母版，适合专业后期节点合成与 LUT 校色。"},
                {"DNG · Adobe DNG",
                        "开放标准数字负片母版，完整保留宽容度与白平衡元数据。"},
        };
        for (String[] r : rows) {
            final LinearLayout item = new LinearLayout(getContext());
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(20), dp(14), dp(20), dp(14));
            final TextView t = mono(r[0], 12, cInk);
            t.setTypeface(A.monoS);
            item.addView(t, new LinearLayout.LayoutParams(-1, -2));
            final TextView d = text(r[1], 11.5f, cInk2, A.sans);
            d.setSingleLine(false);
            d.setLineSpacing(dp(4), 1f);
            final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
            dlp.topMargin = dp(4);
            item.addView(d, dlp);
            list.addView(item, new LinearLayout.LayoutParams(-1, -2));
            list.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
        }
        final SheetScroll sc = new SheetScroll(getContext());
        sc.addView(list, new FrameLayout.LayoutParams(-1, -2));
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        guide.addView(col, new FrameLayout.LayoutParams(-1, -1));
        addView(guide, new FrameLayout.LayoutParams(-1, -1));
    }

    private void openGuide() {
        guide.setAlpha(0f);
        guide.setTranslationY(dp(10));
        guide.setVisibility(VISIBLE);
        guide.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(Archive.EASE).start();
    }

    // ------------------------------------------------------------ progress

    /** A 2 dp bar that is filled by a fraction, never by a fake timer. */
    private final class Bar2 extends View {
        private float frac;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bar2(Context c) { super(c); setWillNotDraw(false); }
        void setFraction(float f) {
            final float v = Math.max(0f, Math.min(1f, f));
            if (Math.abs(v - frac) < 0.0005f) return;
            frac = v;
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            p.setColor(cHair);
            c.drawRect(0, 0, getWidth(), getHeight(), p);
            p.setColor(cAccent);
            c.drawRect(0, 0, getWidth() * frac, getHeight(), p);
        }
    }

    /** The active frame's picture with the developing scanline across it. */
    private final class ScanThumb extends View {
        private Bitmap bmp;
        private float line = -1f;
        private final Paint img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        ScanThumb(Context c) { super(c); setWillNotDraw(false); }
        void setBitmap(Bitmap b) {
            if (b == bmp) return;
            bmp = b;
            invalidate();
        }
        void setLine(float f) { line = f; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            final int w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(cCell);
            c.drawRect(0, 0, w, h, p);
            if (bmp != null && !bmp.isRecycled() && bmp.getWidth() > 0 && bmp.getHeight() > 0) {
                final float scale = Math.max(w / (float) bmp.getWidth(),
                        h / (float) bmp.getHeight());
                final int sw = Math.min(bmp.getWidth(), Math.round(w / scale));
                final int sh = Math.min(bmp.getHeight(), Math.round(h / scale));
                final int sx = (bmp.getWidth() - sw) / 2, sy = (bmp.getHeight() - sh) / 2;
                src.set(sx, sy, sx + sw, sy + sh);
                dst.set(0, 0, w, h);
                c.drawBitmap(bmp, src, dst, img);
            }
            p.setColor(cHair);
            final int hair = hair();
            c.drawRect(0, 0, w, hair, p);
            c.drawRect(0, h - hair, w, h, p);
            c.drawRect(0, 0, hair, h, p);
            c.drawRect(w - hair, 0, w, h, p);
            if (line >= 0f) {
                // The glow is two passes of the same line, not a blurred rect:
                // a blur on a hardware layer is a no-op on some drivers.
                final float y = Math.round(h * line);
                p.setColor(Archive.alpha(cAccent, 0.28f));
                c.drawRect(0, y - dp(3), w, y + dp(3), p);
                p.setColor(cAccent);
                c.drawRect(0, y - dp(0.75f), w, y + dp(0.75f), p);
            }
        }
    }

    private void buildProgress() {
        progress = new FrameLayout(getContext());
        progress.setBackgroundColor(cSheet);
        progress.setVisibility(GONE);
        progress.setClickable(true);
        progress.setFocusable(true);

        final LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);

        final LinearLayout head = new LinearLayout(getContext());
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(16), dp(20), dp(14));
        final LinearLayout titleRow = new LinearLayout(getContext());
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        progTag = mono("DEVELOPING", 12, cAccent);
        progTag.setTypeface(A.monoS);
        progTag.setLetterSpacing(0.04f);
        titleRow.addView(progTag, new LinearLayout.LayoutParams(-2, -2));
        progCounter = mono(" / 1 / 1", 12, cInk);
        titleRow.addView(progCounter, new LinearLayout.LayoutParams(-2, -2));
        head.addView(titleRow, new LinearLayout.LayoutParams(0, -2, 1f));
        progPct = mono("0%", 14, cInk);
        progPct.setTypeface(A.monoS);
        head.addView(progPct, new LinearLayout.LayoutParams(-2, -2));
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        progBar = new Bar2(getContext());
        col.addView(progBar, new LinearLayout.LayoutParams(-1, dp(2)));

        final LinearLayout body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(16), dp(20), dp(16));

        final LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackgroundColor(cCellOn);
        progThumb = new ScanThumb(getContext());
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(64), dp(64));
        tlp.rightMargin = dp(16);
        card.addView(progThumb, tlp);
        final LinearLayout info = new LinearLayout(getContext());
        info.setOrientation(LinearLayout.VERTICAL);
        progName = mono("", 12.5f, cInk);
        progName.setTypeface(A.monoS);
        info.addView(progName, new LinearLayout.LayoutParams(-1, -2));
        progTile = mono("", 10.5f, cInk2);
        final LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = dp(4);
        info.addView(progTile, plp);
        progEta = mono("", 10, cInk2);
        final LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
        elp.topMargin = dp(2);
        info.addView(progEta, elp);
        final LinearLayout stages = new LinearLayout(getContext());
        stages.setOrientation(LinearLayout.HORIZONTAL);
        progStages = new TextView[3];
        final String[] names = {"01 DECODE", "02 DEVELOP", "03 ENCODE"};
        for (int i = 0; i < 3; ++i) {
            progStages[i] = mono(names[i], 10, cInk2);
            stages.addView(progStages[i], new LinearLayout.LayoutParams(-2, -2));
            if (i < 2) stages.addView(mono(" · ", 10, cInk2), new LinearLayout.LayoutParams(-2, -2));
        }
        final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(8);
        info.addView(stages, slp);
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));

        progQueue = new LinearLayout(getContext());
        progQueue.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
        qlp.topMargin = dp(16);
        body.addView(progQueue, qlp);

        final SheetScroll sc = new SheetScroll(getContext());
        sc.addView(body, new FrameLayout.LayoutParams(-1, -2));
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        col.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
        final LinearLayout foot = new LinearLayout(getContext());
        foot.setPadding(dp(20), dp(12), dp(20), dp(20));
        progAction = mono("取消冲洗", 13, cSheet);
        progAction.setGravity(Gravity.CENTER);
        progAction.setBackgroundColor(cInk);
        progAction.setOnClickListener(v -> onProgressAction());
        foot.addView(progAction, new LinearLayout.LayoutParams(-1, dp(48)));
        col.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        progress.addView(col, new FrameLayout.LayoutParams(-1, -1));
        addView(progress, new FrameLayout.LayoutParams(-1, -1));
    }

    private void onProgressAction() {
        if (progDone) {
            host.reportProblems();
            host.close();
            return;
        }
        if (progStopping) return;
        progStopping = true;
        host.cancelExport();
        progAction.setText(A.runs("正在停止…", A.mono));
        progAction.setEnabled(false);
        progAction.setTextColor(cInkOff);
    }

    // --------------------------------------------------------------- export

    /** The activity re-enters here after the album permission is granted. */
    void beginFromHost() { beginExport(); }

    /** The host's file-size answer landed after the sheet drew: repaint it. */
    void hostRefreshed() { refresh(false); }

    private void beginExport() {
        if (progRunning || host.exporting()) {
            say("正在导出，等这一张写完");
            return;
        }
        if (batch && selCount() == 0) return;
        if (!host.formatAvailable(format, batch)) { say(host.formatWhy(format, batch)); return; }
        if (!host.sizeAvailable(format, tier)) { say(host.sizeWhy(format, tier)); return; }
        // **Asked before anything is on screen.** A refusal must not leave a
        // progress view waiting for an export that will never start.
        if (!host.readyToExport()) return;
        host.savePrefs(format, tier);
        final ArrayList<String> keys = new ArrayList<>();
        if (batch) keys.addAll(picks);
        else {
            final String cur = host.currentKey();
            if (cur != null) keys.add(cur);
            else if (!tiles.isEmpty()) keys.add(tiles.get(0).key);
        }
        if (keys.isEmpty() || keys.get(0) == null) return;

        progBatch = batch;
        progRunning = true;
        progDone = false;
        progStopping = false;
        progStartedAt = SystemClock.elapsedRealtime();
        progLastKey = keys.get(0);
        progRows.clear();
        progKeys.clear();
        progKeys.addAll(keys);
        progQueue.removeAllViews();
        for (int i = 0; i < keys.size(); ++i) {
            final Tile t = tileOf(keys.get(i));
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(8), 0, dp(8));
            final TextView name = mono(pad2(i + 1) + " · " + (t == null ? "" : t.name), 11, cInk);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView st = text("排队中", 11, cInk2, A.sans);
            row.addView(st, new LinearLayout.LayoutParams(-2, -2));
            progQueue.addView(row, new LinearLayout.LayoutParams(-1, -2));
            progQueue.addView(rule(cHair), new LinearLayout.LayoutParams(-1, hair()));
            progRows.add(new TextView[]{name, st});
        }
        final Tile first = tileOf(keys.get(0));
        progThumb.setBitmap(first == null ? null : first.thumb);
        progThumb.setLine(0f);

        progress.setAlpha(0f);
        progress.setTranslationY(dp(10));
        progress.setVisibility(VISIBLE);
        progVisible = true;
        progress.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(Archive.EASE).start();
        // **The window stays dismissible.** A 201 MP develop is two minutes;
        // blocking the back key for it is a worse trade than letting the row in
        // the status bar carry the rest. The export is a thread, not the sheet.
        renderProgress(keys.size(), 0, 0, false, 1, -1f, null, "");

        final boolean started = host.startExport(format, tier, batch, keys);
        if (!started) {
            // **A refusal is not a progress view.** The activity already said
            // why (no permission, another export, nothing ready); the sheet goes
            // back to the matrix rather than sitting on an empty queue.
            progress.setVisibility(GONE);
            progVisible = false;
            progRunning = false;
            host.setLocked(false);
            return;
        }
        removeCallbacks(progTick);
        postDelayed(progTick, 64);
    }

    private Tile tileOf(String key) {
        for (Tile t : tiles) if (t.key.equals(key)) return t;
        return null;
    }

    // ------------------------------------------------ probe hooks (offscreen only)

    /**
     * **The offscreen renderer's only way in.** A view that can only be reached
     * through a Dialog cannot be measured, laid out and drawn without a window,
     * and "it looks right" is not a test. The product never calls these; they
     * are the same shape as `Library.probeSleeve`.
     */
    void probeBegin() { beginExport(); }

    void probeGuide() { openGuide(); }

    void probeBatch(boolean on) {
        setBatch(on);
        if (!on) return;
        drawerOpen = true;
        final ViewGroup.LayoutParams lp = drawer.getLayoutParams();
        lp.height = -2;
        drawer.setLayoutParams(lp);
        drawer.setVisibility(VISIBLE);
        requestThumbs();
    }

    /** Land every transition: no window, no Choreographer, so no vsync. */
    void probeSettle() {
        progress.animate().cancel();
        guide.animate().cancel();
        if (toast != null) {
            toast.animate().cancel();
            toast.setAlpha(1f);
            toast.setTranslationY(0f);
        }
        progress.setAlpha(1f);
        progress.setTranslationY(0f);
        guide.setAlpha(1f);
        guide.setTranslationY(0f);
        if (drawerAnim != null) {
            drawerAnim.end();
            drawerAnim = null;
        }
        final ViewGroup.LayoutParams lp = drawer.getLayoutParams();
        if (drawerOpen) { lp.height = -2; drawer.setVisibility(VISIBLE); }
        drawer.setLayoutParams(lp);
    }

    void probeTickNow() { tickProgress(); }


    /** Every cell's id and rect, for a probe that has to tap one. */
    String probeCells() {
        final StringBuilder b = new StringBuilder();
        walkCells(this, 0, 0, b);
        return b.toString();
    }

    /** Offsets accumulate, because an unattached tree has no window position. */
    private void walkCells(View v, int ox, int oy, StringBuilder b) {
        final int x = ox + v.getLeft(), y = oy + v.getTop();
        if (v instanceof CellView) {
            final CellView c = (CellView) v;
            b.append(c.id).append('=').append(x).append(',').append(y)
             .append(',').append(c.getWidth()).append('x').append(c.getHeight()).append(' ');
        }
        if (v instanceof android.view.ViewGroup) {
            final android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); ++i) walkCells(g.getChildAt(i), x, y, b);
        }
    }

    /** Who would take a touch at (x, y)? The same rule ViewGroup uses. */
    String probeHit(int x, int y) {
        final StringBuilder b = new StringBuilder();
        View v = this;
        String path = "root";
        int ox = 0, oy = 0;
        while (v instanceof android.view.ViewGroup) {
            final android.view.ViewGroup g = (android.view.ViewGroup) v;
            View next = null;
            for (int i = g.getChildCount() - 1; i >= 0; --i) {
                final View c = g.getChildAt(i);
                if (c.getVisibility() != VISIBLE) continue;
                final int cx = ox + c.getLeft() + Math.round(c.getTranslationX());
                final int cy = oy + c.getTop() + Math.round(c.getTranslationY());
                if (x >= cx && x < cx + c.getWidth() && y >= cy && y < cy + c.getHeight()) {
                    next = c;
                    ox = cx;
                    oy = cy;
                    path += ">" + c.getClass().getSimpleName();
                    break;
                }
            }
            if (next == null) break;
            v = next;
        }
        b.append(path).append(" | ").append(v.getClass().getSimpleName())
         .append(" clickable=").append(v.isClickable())
         .append(" enabled=").append(v.isEnabled());
        return b.toString();
    }

    /** Two ways to prove the button: straight to the view, and the click itself. */
    boolean probeDispatchCta() {
        final long t = android.os.SystemClock.uptimeMillis();
        final android.view.MotionEvent d = android.view.MotionEvent.obtain(
                t, t, android.view.MotionEvent.ACTION_DOWN, 100, 220, 0);
        final android.view.MotionEvent u = android.view.MotionEvent.obtain(
                t, t + 40, android.view.MotionEvent.ACTION_UP, 100, 220, 0);
        final boolean r = cta.dispatchTouchEvent(d) | cta.dispatchTouchEvent(u);
        d.recycle();
        u.recycle();
        return r;
    }

    boolean probeClickCta() { return cta.performClick(); }

    /** The progress page's own button: 取消冲洗 / 正在停止 / 完成并返回. */
    void probeProgressAction() { progAction.performClick(); }

    /** 0 = the 创建预设 row is on screen, 8 = it stepped aside for a batch. */
    int probePresetVis() { return presetRow == null ? -1 : presetRow.getVisibility(); }

    /** Probe: press 创建预设 the way a finger would. */
    void probePresetTap() { preset.performClick(); }

    String probeDump() {
        final TextView fv = footerLine;
        final ViewGroup fp = (ViewGroup) fv.getParent();
        return "footer=[" + fv.getText() + "] cta=[" + cta.getText() + "]"
                + " fVis=" + fv.getVisibility() + " fAlpha=" + fv.getAlpha()
                + " fCol=" + Integer.toHexString(fv.getCurrentTextColor())
                + " fSize=" + fv.getTextSize()
                + " footerRect=" + fv.getLeft() + "," + fv.getTop()
                + "," + fv.getWidth() + "x" + fv.getHeight()
                + " parentY=" + fp.getTop() + " parentH=" + fp.getHeight()
                + " ctaRect=" + cta.getLeft() + "," + cta.getTop() + "," + cta.getWidth() + "x" + cta.getHeight()
                + " sheetH=" + getHeight()
                + " drawer=" + drawer.getTop() + "/" + drawer.getHeight()
                + " grid=" + grid.getTop() + "/" + grid.getHeight()
                + " gridMeas=" + grid.getMeasuredHeight()
                + " tiles=" + grid.getChildCount()
                + " prog=" + progVisible + "/" + progDone
                + " preset=" + (presetRow == null ? -1 : presetRow.getVisibility())
                + " presetLabel=[" + (preset == null ? "" : preset.getText()) + "]"
                + " toast=[" + (toast == null ? "" : toast.getText()) + "]"
                + " progAction=[" + progAction.getText() + "]"
                + " progTag=[" + progTag.getText() + "]"
                + " progEta=[" + progEta.getText() + "]"
                + " fmt=" + format + " tier=" + tier + " batch=" + batch
                + " picks=" + picks.size();
    }

    void probeSelect(String[] keys) {
        picks.clear();
        for (String k : keys) picks.add(k);
        refresh(false);
    }

    void probeDone(boolean ok, String why) { settle(ok, why); }

    /** The export ended somewhere the activity knows about and the sheet does not. */
    void settle(boolean ok, String why) {
        // **Once.** The activity's receipt and the sheet's own poll can both
        // see the end of an export, and two settlements would mean two toasts.
        if (!progVisible || progDone) return;
        removeCallbacks(progTick);
        progRunning = false;
        progDone = true;
        progThumb.setLine(-1f);
        // **A queue the user stopped did not fail.** The tag is the one line the
        // reader trusts; 「已停止」 pressed by hand and 「FAILED」 from a broken
        // writer are different outcomes.
        progTag.setText(A.runs(ok ? "COMPLETED" : (progStopping ? "STOPPED" : "FAILED"), A.monoS));
        // **100 % is a claim about the file.** The bar and the number only reach
        // it when the writer said the bytes landed; a failure keeps whatever the
        // engine last reported, which is the truth about how far it got.
        if (ok) {
            progPct.setText(A.runs("100%", A.mono));
            progBar.setFraction(1f);
            progCounter.setText(A.runs(" / " + progKeys.size() + " / " + progKeys.size(), A.mono));
        }
        progEta.setText(A.runs(ok ? "已写入系统相册" : (why == null ? "没有写入" : why), A.mono));
        progAction.setText(A.runs("完成并返回", A.mono));
        progAction.setEnabled(true);
        progAction.setBackgroundColor(cAccent);
        progAction.setTextColor(cAccentFg);
        // The window can be dismissed again, and the canvas behind it is not
        // locked to a sheet that has finished. The paper says so too: an unlock
        // that only exists in the annotation is the bug this project keeps
        // finding.
        host.setLocked(false);
        // **Only a clean finish repaints the rows.** A stopped or partly failed
        // batch has already told each row the truth on the last tick (完成 /
        // 冲印中 / 排队中); stamping them all 失败 would call a written photo a
        // failure. `ok` means every frame wrote.
        if (ok) {
            for (TextView[] r : progRows) {
                r[1].setText(A.runs("完成", A.sans));
                r[1].setTextColor(cInk);
            }
            say("已导出至系统相册");
        }
    }

    /**
     * **The run is gone without a receipt.**
     *
     * <p>Two ways in: a cancel that arrives after the batch already finished
     * (the activity's `stopBatchExport` has no run to stop), and the ticker
     * finding no stats at all. Either way the truth is the same -- the queue is
     * over -- and the page has to stop saying 取消冲洗/正在停止 and give the hand
     * back.
     */
    void settleDead(String why) {
        if (!progVisible || progDone) return;
        removeCallbacks(progTick);
        progRunning = false;
        progDone = true;
        progStopping = false;
        progThumb.setLine(-1f);
        progTag.setText(A.runs("STOPPED", A.monoS));
        progEta.setText(A.runs(why == null ? Lang.t("导出已结束") : why, A.mono));
        progAction.setText(A.runs("完成并返回", A.mono));
        progAction.setEnabled(true);
        progAction.setBackgroundColor(cAccent);
        progAction.setTextColor(cAccentFg);
        host.setLocked(false);
    }

    private void tickProgress() {
        if (!progVisible || !progRunning) return;
        final int[] bs = host.batchStats();
        if (progBatch && bs == null) {
            // **No run, no numbers.** Before 1.7.8cx this fell through to
            // `ok = 0, total = keys.size()`, so a finished batch sat at
            // 「1 / 4 · 0% · 冲印中」 for ever and its 取消冲洗 could not answer.
            settleDead(Lang.t("导出已结束"));
            return;
        }
        final int total = bs == null ? Math.max(1, progKeys.size()) : Math.max(1, bs[0]);
        final int ok = bs == null ? 0 : bs[1];
        final int failed = bs == null ? 0 : bs[2];
        final int remaining = bs == null ? 0 : bs[3];
        final boolean stopping = bs != null && bs[4] != 0;
        final int current = bs == null ? 1 : Math.max(1, Math.min(total, bs[5]));
        final int doneFiles = ok + failed;

        // **Real numbers only.** The engine's own counters drive the bar inside
        // a frame; the file count drives it between frames. When neither can
        // say anything yet the bar does not move -- it does not pretend with a
        // clock.
        final int[] tk = host.engineTick();
        final int[] fk = host.fotuTick();
        final String stage = host.engineStage();
        float within = -1f;
        String tileText = "";
        if (fk != null && fk[2] > 0) {
            within = fk[0] <= 1 ? fk[1] / (float) fk[2] : 1f;
            tileText = "BAND " + fk[1] + " / " + fk[2];
        } else if (tk != null && tk[1] > 0) {
            within = Math.min(1f, tk[0] / (float) tk[1]);
            tileText = tk[3] > 0 ? "BAND " + tk[2] + " / " + tk[3] : "";
        } else if (stage != null && !stage.isEmpty()) {
            tileText = stage;
        }
        renderProgress(total, doneFiles, remaining, stopping, current, within, stage, tileText);

        if (!progBatch && !host.exporting()) {
            // **The single path ended.** Whether it wrote is the activity's
            // answer; the sheet only stops polling.
            final String last = host.lastExportKey();
            final boolean wrote = last != null && last.equals(progLastKey);
            settle(wrote, wrote ? null : "没有写入");
            return;
        }
        if (progBatch && doneFiles >= total && remaining == 0) {
            final boolean allOk = failed == 0 && !stopping;
            settle(allOk || ok > 0,
                    allOk ? null : Lang.f("已导出 %1$d 张，%2$d 张失败", ok, failed));
            return;
        }
        postDelayed(progTick, 64);
    }

    private void renderProgress(int total, int doneFiles, int remaining, boolean stopping,
                                int current, float within, String stage, String tileText) {
        final float frameFrac = within < 0f ? 0f : within;
        final float overall = total <= 1 ? frameFrac
                : Math.min(1f, (doneFiles + frameFrac) / total);
        final int pct = Math.round(overall * 100f);

        progPct.setText(A.runs(pct + "%", A.monoS));
        progBar.setFraction(overall);
        progTag.setText(A.runs(stopping ? "STOPPING" : "DEVELOPING", A.monoS));
        progCounter.setText(A.runs(" / " + current + " / " + total, A.mono));
        progThumb.setLine(within < 0f ? -1f : frameFrac);

        final int index = Math.max(0, Math.min(progKeys.size() - 1, current - 1));
        if (!progKeys.isEmpty()) progLastKey = progKeys.get(index);
        final Tile cur = tileOf(progLastKey);
        if (cur != null && cur.thumb != null) progThumb.setBitmap(cur.thumb);
        progName.setText(A.runs(pad2(current) + " · "
                + (cur == null || cur.name.isEmpty() ? Lang.f("第 %1$d 张", current) : cur.name),
                A.monoS));

        // **The row state follows the real count**, not the index: a frame that
        // failed is still finished, and a queue that stopped leaves rows queued.
        for (int i = 0; i < progRows.size(); ++i) {
            final boolean finished = i < doneFiles;
            final boolean active = i == current - 1 && !finished;
            final TextView st = progRows.get(i)[1];
            st.setText(A.runs(finished ? "完成" : active ? "冲印中" : "排队中", A.sans));
            st.setTextColor(active ? cAccent : (finished ? cInk : cInk2));
            st.getPaint().setFakeBoldText(active);
        }

        final long used = (SystemClock.elapsedRealtime() - progStartedAt) / 1000L;
        progTile.setText(A.runs(Lang.t(fmtTitle(format)) + " · " + host.fullMp()
                + (tileText.isEmpty() ? "" : " · " + tileText), A.mono));
        progEta.setText(A.runs(Lang.f("已用 %1$d 秒", used)
                + (remaining > 0 ? Lang.f(" · 剩 %1$d 张", remaining) : ""), A.mono));

        final int pipe = stage == null ? -1 : pipelineFor(stage, pct);
        for (int i = 0; i < progStages.length; ++i) {
            final TextView s = progStages[i];
            if (pipe >= 0 && i == pipe) { s.setTextColor(cAccent); s.getPaint().setFakeBoldText(true); }
            else if (pipe >= 0 && i < pipe) { s.setTextColor(cInk); s.getPaint().setFakeBoldText(false); }
            else { s.setTextColor(cInk2); s.getPaint().setFakeBoldText(false); }
        }
    }

    /**
     * The engine's own node label, mapped onto the three words the sheet
     * prints. `export.*` is decode and preparation, `film_*` and `print_*` are
     * the develop, and `print_output` is the encode. A label the map does not
     * know falls back to the percentage.
     */
    private static int pipelineFor(String label, int pct) {
        if (label.startsWith("print_output") || label.contains("cctf")
                || label.contains("hue_correct")) return 2;
        if (label.startsWith("print_") || label.contains("contrast_mask")) return 1;
        if (label.startsWith("film_") || label.contains("halation")) return 1;
        if (label.startsWith("export.")) return 0;
        return pct >= 96 ? 2 : (pct >= 12 ? 1 : 0);
    }

    // ------------------------------------------------------------ lifecycle

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(progTick);
        removeCallbacks(toastHide);
        if (drawerAnim != null) { drawerAnim.cancel(); drawerAnim = null; }
        super.onDetachedFromWindow();
    }
}
