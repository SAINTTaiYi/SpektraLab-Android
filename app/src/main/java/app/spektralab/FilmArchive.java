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
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 02 胶卷档案库 — the film roll vault, and the 单卷档案 contact sheet behind it.
 *
 * <p>The page owns its own three-level stack (album → vault → roll) and is
 * mounted as a sibling layer over the album, so the album's layout and the
 * darkroom never learn about it. Visual rules are the archive's own: 0 dp
 * corners, no shadows, hairlines instead of boxes, tabular numerals, and one
 * accent colour per theme.
 *
 * <p>Photographs are decoded by the album's shared pool through {@link Host};
 * nothing here holds a file handle or a second cache.
 */
final class FilmArchive extends FrameLayout {

    interface Ready { void done(Bitmap b); }

    /** Header read of a frame's file box: no full decode. */
    interface Size { void done(int w, int h); }

    interface Host {
        /** Rebuilt on every refresh; cheap (already-grouped items). */
        List<Roll> rolls();

        void load(Library.Item it, int px, Ready cb);

        /** The frame's own pixel box (a JPEG export carries none in Item). */
        void bounds(Library.Item it, Size cb);

        /** 进入暗房 ↗ — the host opens the frame in the editor. */
        void openFrame(Library.Item it);

        /** 检验单 ↗ / 整卷检视 — the album's light table. */
        void inspectRoll(Roll roll, int index);

        /**
         * 长按多选删除: the album deletes these photographs and refreshes its
         * lists, then calls `done` (UI thread). A fake host may leave it as
         * the no-op default.
         */
        default void deleteItems(List<Library.Item> items, Runnable done) {
            if (done != null) done.run();
        }

        void toast(String message);

        /** ← 相册: the album slides back in. */
        void exitArchive();
    }

    /** One developing run of the same stock; built by the album from its exports. */
    static final class Roll {
        final String key;
        final String name;
        final String filmId;
        final String brand;
        final String cat;
        final String iso;
        final String date;
        String code;
        final long added;
        final int dot;
        final List<Library.Item> frames;

        Roll(String key, String name, String filmId, String brand, String cat, String iso,
             String date, long added, int dot, List<Library.Item> frames) {
            this.key = key == null ? "" : key;
            this.name = name == null ? "" : name;
            this.filmId = filmId == null ? "" : filmId;
            this.brand = brand == null ? "" : brand;
            this.cat = cat == null ? "" : cat;
            this.iso = iso == null ? "" : iso;
            this.date = date == null ? "" : date;
            this.added = added;
            this.dot = dot;
            this.frames = frames == null ? new ArrayList<Library.Item>() : frames;
        }

        int exp() { return frames.size(); }
        int shownExp() { return Math.min(36, exp()); }
        int percent() { return Math.min(100, Math.round(exp() * 100f / 36f)); }
        boolean full() { return exp() >= 36; }
    }

    // ── categories, brands, ISO: named the way the vault labels them ──────

    static final String[] CATS = {"全部", "彩色负片", "黑白", "电影卷", "反转片"};

    static String categoryOf(String filmId, String name) {
        final String id = (filmId + " " + name).toLowerCase(Locale.US);
        if (has(id, "cinestill", "vision", "verita", "800t", "500t", "250d", "200t",
                "50d", "double_x", "doublex", "2383", "2393", "eterna")) return "电影卷";
        if (has(id, "provia", "velvia", "astia", "ektachrome", "elite", "chrome", "slide")) {
            return "反转片";
        }
        if (Archive.looksMono(filmId, name)) return "黑白";
        return "彩色负片";
    }

    static String brandOf(String name, String filmId) {
        final String b = Archive.brandOf(filmId);
        if (!b.isEmpty()) return b;
        final String n = name == null ? "" : name.toUpperCase(Locale.US).trim();
        for (String k : new String[]{"KODAK", "FUJIFILM", "CINESTILL", "ILFORD", "KONICA", "AGFA"}) {
            if (n.startsWith(k)) return k;
        }
        for (String k : new String[]{"C200", "SUPERIA", "VELVIA", "PROVIA", "ACROS", "NEOPAN"}) {
            if (n.contains(k)) return "FUJIFILM";
        }
        for (String k : new String[]{"PORTRA", "EKTAR", "GOLD", "TRI-X", "TRIX", "T-MAX", "TMAX"}) {
            if (n.contains(k)) return "KODAK";
        }
        for (String k : new String[]{"800T", "400D", "50D"}) {
            if (n.contains(k)) return "CINESTILL";
        }
        for (String k : new String[]{"HP5", "FP4", "DELTA", "XP2", "PAN F"}) {
            if (n.contains(k)) return "ILFORD";
        }
        return "";
    }

    static String isoOf(String filmId) {
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US);
        final java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("(?<![0-9])([0-9]{2,4})(?![0-9])").matcher(id);
        while (m.find()) {
            final int v = Integer.parseInt(m.group(1));
            if (v >= 25 && v <= 6400) return String.valueOf(v);
        }
        return "—";
    }

    private static boolean has(String hay, String... needles) {
        for (String n : needles) if (hay.contains(n)) return true;
        return false;
    }

    // ── state ─────────────────────────────────────────────────────────────

    private final Archive A;
    private final Host host;

    private String category = "全部";
    private String brand = "全部";
    private int sortIdx;              // 0 recent · 1 count · 2 name
    private boolean gridMode = true;

    private List<Roll> all = new ArrayList<>();
    private List<Roll> shown = new ArrayList<>();
    private final List<Label> chips = new ArrayList<>();
    private final List<String> chipNames = new ArrayList<>();

    private FrameLayout archiveScreen, detailScreen;
    private TabRail tabRail;
    private LinearLayout tabRow, contentHost, detailBody;
    private FrameLayout contactHost;
    private Label telemetry, sortLabel, gridLabel, listLabel;
    private View gridDot, listDot;
    private Label detailBack, detailTitle;
    private View detDot;
    private Label detName, detMeta;
    private ExpBig detExp;
    private Track detBar;
    private LinearLayout footer;
    private final List<FrameCell> cells = new ArrayList<>();

    private final Map<String, int[]> sizes = new HashMap<>();
    private Roll active;
    private boolean fromHome;
    private int selected = -1;
    private boolean detailShown;
    /** 长按进入多选：marked 是 active.frames 的下标。 */
    private boolean selectMode;
    private final java.util.LinkedHashSet<Integer> marked = new java.util.LinkedHashSet<>();
    private boolean closing;
    private int token;

    FilmArchive(Context c, Archive a, Host h) {
        super(c);
        A = a;
        host = h;
        setBackgroundColor(A.bg);
        setClipChildren(true);
        // **A layer that lets a stray finger through scrolls the album
        // underneath it.** Both screens swallow whatever their children did
        // not: empty gutters, the hairline under a top bar, the space beside a
        // short grid.
        setClickable(true);
        build();
        setVisibility(GONE);
    }

    @Override protected void onDetachedFromWindow() {
        animate().cancel();
        super.onDetachedFromWindow();
    }

    float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

    boolean isOpen() { return getVisibility() == View.VISIBLE; }

    List<Roll> currentRolls() { return all; }

    private boolean animated() { return isAttachedToWindow(); }

    // ── open / close ──────────────────────────────────────────────────────

    void open() {
        closing = false;
        ++token;
        refresh();
        detailShown = false;
        fromHome = false;
        selected = -1;
        archiveScreen.setVisibility(VISIBLE);
        archiveScreen.setTranslationX(0f);
        archiveScreen.setAlpha(1f);
        detailScreen.setVisibility(GONE);
        detailScreen.setTranslationX(0f);
        setVisibility(VISIBLE);
        if (animated()) {
            setTranslationX(getWidth() > 0 ? getWidth() : A.dp(360));
            animate().translationX(0f).setDuration(300)
                    .setInterpolator(Archive.EASE).start();
        } else {
            setTranslationX(0f);
        }
    }

    void close(final Runnable done) {
        if (closing) return;
        closing = true;
        detailShown = false;
        final int mine = ++token;
        final Runnable finish = () -> {
            if (mine != token) return;
            setVisibility(GONE);
            setTranslationX(0f);
            archiveScreen.setTranslationX(0f);
            archiveScreen.setAlpha(1f);
            detailScreen.setVisibility(GONE);
            closing = false;
            if (done != null) done.run();
        };
        if (animated()) {
            animate().translationX(getWidth() > 0 ? getWidth() : A.dp(360))
                    .setDuration(260).setInterpolator(Archive.EASE)
                    .withEndAction(finish).start();
        } else {
            finish.run();
        }
    }

    /** Hardware / gesture back. Returns true when a level was consumed. */
    boolean back() {
        if (selectMode) {
            cancelSelect();
            return true;
        }
        if (!detailShown) return false;
        if (fromHome) {
            host.exitArchive();
            return true;
        }
        popDetail();
        return true;
    }

    /** The dataset moved while the vault was open: re-group, keep the page. */
    void dataChanged() {
        if (!isOpen()) return;
        if (selectMode) { selectMode = false; marked.clear(); }
        refresh();
        if (!detailShown || active == null) return;
        Roll again = null;
        for (Roll r : all) if (r.key.equals(active.key)) again = r;
        if (again == null) {
            popDetail();
        } else {
            active = again;
            bindDetail();
        }
    }

    // ── 02 page ───────────────────────────────────────────────────────────

    private void build() {
        archiveScreen = new FrameLayout(getContext());
        archiveScreen.setBackgroundColor(A.bg);
        archiveScreen.setClickable(true);
        addView(archiveScreen, new FrameLayout.LayoutParams(-1, -1));

        final LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        archiveScreen.addView(col, new FrameLayout.LayoutParams(-1, -1));

        sortLabel = label(sortText(), sp(12f), A.mono, A.text2);
        sortLabel.setOnClickListener(v -> {
            sortIdx = (sortIdx + 1) % 3;
            sortLabel.setText(sortText());
            renderContent();
            host.toast(sortIdx == 1 ? "已按「张数」排序"
                    : sortIdx == 2 ? "已按「名称」排序" : "已按「最近」排序");
        });
        col.addView(topBar("← 相册", v -> host.exitArchive(), "02", "胶卷档案库", sortLabel),
                new LinearLayout.LayoutParams(-1, A.dpi(54)));
        col.addView(hairline());

        tabRail = new TabRail(getContext());
        tabRail.setBackgroundColor(A.bg);
        tabRow = new LinearLayout(getContext());
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(A.dpi(18), 0, A.dpi(18), 0);
        for (int i = 0; i < CATS.length; ++i) {
            final String cat = CATS[i];
            final Label t = label(cat, sp(13f), A.han, A.text2);
            t.setAlign(0);
            final LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(-2, A.dpi(44));
            if (i > 0) lp.leftMargin = A.dpi(20);
            t.setOnClickListener(v -> selectCategory(cat));
            tabRow.addView(t, lp);
        }
        tabRail.addView(tabRow, new FrameLayout.LayoutParams(-2, -1));
        col.addView(tabRail, new LinearLayout.LayoutParams(-1, A.dpi(44)));
        col.addView(hairline());

        // brand chips + telemetry + view toggles
        final LinearLayout filter = new LinearLayout(getContext());
        filter.setOrientation(LinearLayout.VERTICAL);
        filter.setPadding(A.dpi(18), A.dpi(12), A.dpi(18), A.dpi(10));
        chipRail = new Rail(getContext());
        filter.addView(chipRail, new LinearLayout.LayoutParams(-1, A.dpi(28)));
        filter.addView(vgap(12));

        final LinearLayout tele = new LinearLayout(getContext());
        tele.setOrientation(LinearLayout.HORIZONTAL);
        tele.setGravity(Gravity.CENTER_VERTICAL);
        telemetry = label("0 卷 · 0 EXP", sp(11f), A.mono, A.text2);
        tele.addView(telemetry, new LinearLayout.LayoutParams(0, -2, 1f));

        final LinearLayout gridToggle = new LinearLayout(getContext());
        gridToggle.setOrientation(LinearLayout.HORIZONTAL);
        gridToggle.setGravity(Gravity.CENTER_VERTICAL);
        gridDot = square();
        gridLabel = label("网格", sp(11.5f), A.han, A.text);
        gridToggle.addView(gridDot, new LinearLayout.LayoutParams(A.dpi(5), A.dpi(5)));
        final LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = A.dpi(6);
        gridToggle.addView(gridLabel, glp);
        gridToggle.setOnClickListener(v -> setGrid(true));
        tele.addView(gridToggle);

        final LinearLayout listToggle = new LinearLayout(getContext());
        listToggle.setOrientation(LinearLayout.HORIZONTAL);
        listToggle.setGravity(Gravity.CENTER_VERTICAL);
        listDot = square();
        listLabel = label("列表", sp(11.5f), A.han, A.text3);
        listToggle.addView(listDot, new LinearLayout.LayoutParams(A.dpi(5), A.dpi(5)));
        final LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
        llp.leftMargin = A.dpi(6);
        listToggle.addView(listLabel, llp);
        listToggle.setOnClickListener(v -> setGrid(false));
        final LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(-2, -2);
        tglp.leftMargin = A.dpi(14);
        tele.addView(listToggle, tglp);
        // Grid is the default view: only its marker is lit.
        listDot.setVisibility(INVISIBLE);
        filter.addView(tele, new LinearLayout.LayoutParams(-1, A.dpi(16)));
        col.addView(filter, new LinearLayout.LayoutParams(-1, -2));

        contentHost = new LinearLayout(getContext());
        contentHost.setOrientation(LinearLayout.VERTICAL);
        final Scroll sc = new Scroll(getContext());
        sc.addView(contentHost, new FrameLayout.LayoutParams(-1, -2));
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        buildDetail();
    }

    private Rail chipRail;

    private View topBar(String left, View.OnClickListener leftTap, String num, String title,
                        View right) {
        final FrameLayout bar = new FrameLayout(getContext());
        bar.setBackgroundColor(A.bg);

        final Label l = label(left, sp(13f), A.han, A.text);
        final FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.START | Gravity.CENTER_VERTICAL);
        llp.leftMargin = A.dpi(18);
        l.setOnClickListener(leftTap);
        bar.addView(l, llp);

        final LinearLayout mid = new LinearLayout(getContext());
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        final Label n = label(num, sp(12.5f), A.monoS, A.accent);
        mid.addView(n);
        final Label t = label(title, sp(14f), A.han, A.text);
        t.setBold(true);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = A.dpi(7);
        mid.addView(t, tlp);
        bar.addView(mid, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        if (right != null) {
            final FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(-2, -2,
                    Gravity.END | Gravity.CENTER_VERTICAL);
            rlp.rightMargin = A.dpi(18);
            bar.addView(right, rlp);
        }
        return bar;
    }

    private String sortText() {
        return sortName() + " ↕";
    }

    private String sortName() {
        return sortIdx == 1 ? "张数" : sortIdx == 2 ? "名称" : "最近";
    }

    private void selectCategory(String cat) {
        if (cat.equals(category)) return;
        category = cat;
        for (int i = 0; i < tabRow.getChildCount(); ++i) {
            final Label t = (Label) tabRow.getChildAt(i);
            final boolean on = CATS[i].equals(cat);
            t.setColor(on ? A.text : A.text2);
            t.setBold(on);
            t.requestLayout();
        }
        renderContent();
        tabRail.setActive(tabIndex(), true);
    }

    private void setGrid(boolean grid) {
        if (gridMode == grid) return;
        gridMode = grid;
        gridDot.setVisibility(grid ? VISIBLE : INVISIBLE);
        listDot.setVisibility(grid ? INVISIBLE : VISIBLE);
        gridLabel.setColor(grid ? A.text : A.text3);
        listLabel.setColor(grid ? A.text3 : A.text);
        renderContent();
    }

    private View square() {
        final View v = new View(getContext());
        v.setBackground(new ColorDrawable(A.accent));
        return v;
    }

    private void rebuildChips() {
        chipRail.removeAllViews();
        chips.clear();
        chipNames.clear();
        final List<String> brands = new ArrayList<>();
        brands.add("全部");
        for (String k : new String[]{"KODAK", "FUJIFILM", "CINESTILL", "ILFORD"}) {
            for (Roll r : all) if (k.equals(r.brand)) { brands.add(k); break; }
        }
        for (Roll r : all) {
            if (r.brand.isEmpty() || brands.contains(r.brand)) continue;
            brands.add(r.brand);
        }
        if (!brands.contains(brand)) brand = "全部";
        for (int i = 0; i < brands.size(); ++i) {
            final String b = brands.get(i);
            final Label chip = label(b, sp(10.5f), A.mono, A.text2);
            chip.setTrackingEm(0.04f);
            chip.setPadding(A.dpi(10), 0, A.dpi(10), 0);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, A.dpi(28));
            if (i > 0) lp.leftMargin = A.dpi(7);
            chip.setOnClickListener(v -> selectBrand(b));
            chipRail.addView(chip, lp);
            chips.add(chip);
            chipNames.add(b);
        }
        styleChips();
    }

    private void styleChips() {
        for (int i = 0; i < chips.size(); ++i) {
            final Label c = chips.get(i);
            final boolean on = chipNames.get(i).equals(brand);
            if (on) {
                c.setBackground(new ColorDrawable(A.tonalActive));
                c.setColor(A.tonalActiveInk);
                c.setBold(true);
                c.setBorder(0, 0);
            } else {
                c.setBackground(null);
                c.setColor(A.text2);
                c.setBold(false);
                c.setBorder(A.hairline, Math.max(1f, A.dp(1)));
            }
        }
    }

    private void selectBrand(String b) {
        if (b.equals(brand)) return;
        brand = b;
        styleChips();
        renderContent();
    }

    private void refresh() {
        all = host.rolls();
        if (all == null) all = new ArrayList<>();
        rebuildChips();
        renderContent();
        tabRail.setActive(tabIndex(), false);
    }

    private int tabIndex() {
        for (int i = 0; i < CATS.length; ++i) if (CATS[i].equals(category)) return i;
        return 0;
    }

    private void renderContent() {
        if (contentHost == null) return;
        contentHost.removeAllViews();
        final List<Roll> list = new ArrayList<>();
        for (Roll r : all) {
            if (!"全部".equals(category) && !category.equals(r.cat)) continue;
            if (!"全部".equals(brand) && !brand.equals(r.brand)) continue;
            list.add(r);
        }
        if (sortIdx == 1) {
            list.sort((x, y) -> {
                final int c = Integer.compare(y.exp(), x.exp());
                return c != 0 ? c : Long.compare(y.added, x.added);
            });
        } else if (sortIdx == 2) {
            list.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
        } else {
            list.sort((x, y) -> Long.compare(y.added, x.added));
        }
        shown = list;

        int total = 0;
        for (Roll r : list) total += r.exp();
        telemetry.setText(list.size() + " 卷 · " + total + " EXP");

        contentHost.addView(hairline());
        if (list.isEmpty()) {
            final EmptyBox box = new EmptyBox(getContext());
            contentHost.addView(box, new LinearLayout.LayoutParams(-1, A.dpi(168)));
            contentHost.addView(hairline());
            return;
        }
        if (gridMode) {
            final Grid g = new Grid(getContext());
            for (Roll r : list) g.addView(new RollCell(getContext(), r));
            if ((list.size() & 1) == 1) g.addView(new SummaryCell(getContext(), list, total));
            contentHost.addView(g, new LinearLayout.LayoutParams(-1, -2));
        } else {
            final LinearLayout box = new LinearLayout(getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundColor(A.surface);
            for (int i = 0; i < list.size(); ++i) {
                box.addView(new RollRow(getContext(), list.get(i), i, i == list.size() - 1),
                        new LinearLayout.LayoutParams(-1, A.dpi(74)));
            }
            contentHost.addView(box, new LinearLayout.LayoutParams(-1, -2));
        }
        contentHost.addView(hairline());
    }

    // ── grid (2 columns, shared hairlines) ────────────────────────────────

    private int gridCellHeight(int wPx) {
        return Math.round(A.dp(100) + (wPx - A.dp(24)) * 2f / 3f);
    }

    private final class Grid extends ViewGroup {
        private int cellW, cellH, rows;
        private final int gap = Math.max(1, A.dpi(1));

        Grid(Context c) {
            super(c);
            setBackgroundColor(A.hairline);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            final int n = getChildCount();
            rows = (n + 1) / 2;
            cellW = Math.max(1, (w - gap) / 2);
            cellH = gridCellHeight(cellW);
            for (int i = 0; i < n; ++i) {
                getChildAt(i).measure(
                        MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY));
            }
            final int h = n == 0 ? 0 : rows * cellH + (rows - 1) * gap;
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); ++i) {
                final int col = i % 2, row = i / 2;
                final int x = col * (cellW + gap);
                final int y = row * (cellH + gap);
                getChildAt(i).layout(x, y, x + cellW, y + cellH);
            }
        }
    }

    private final class RollCell extends View {
        private final Roll roll;
        private Bitmap cover;
        private boolean loading;
        private float pulse;
        private ValueAnimator anim;

        RollCell(Context c, Roll r) {
            super(c);
            roll = r;
            setWillNotDraw(false);
            setBackgroundColor(A.surface);
            setClickable(true);
            setOnClickListener(v -> showRoll(roll, false));
            if (!roll.frames.isEmpty()) {
                loading = true;
                pulse();
                host.load(roll.frames.get(0), 360, b -> {
                    cover = b;
                    loading = false;
                    if (anim != null) { anim.cancel(); anim = null; }
                    invalidate();
                });
            }
        }

        private void pulse() {
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(1100);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.addUpdateListener(a -> { pulse = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) { anim.cancel(); anim = null; }
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            final float pad = A.dp(12);
            A.fill(c, A.paint, 0, 0, w, h, A.surface);

            final float dateY = A.dp(21);
            A.drawEm(c, "ARCHIVE · " + roll.date, pad, dateY, sp(9.5f), A.mono, A.text3, 0.04f, 0);
            if (roll.full()) {
                final String s = "FULL";
                final float tw = A.measureEm(s, sp(8.5f), A.monoM, 0.04f);
                final float bx = w - pad - tw - A.dp(8);
                final Paint p = A.paint;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, A.dp(1)));
                p.setColor(A.accent);
                c.drawRect(bx, A.dp(12), bx + tw + A.dp(8), A.dp(23), p);
                p.setStyle(Paint.Style.FILL);
                A.drawEm(c, s, bx + A.dp(4), A.dp(20.5f), sp(8.5f), A.monoM, A.accent, 0.04f, 0);
            } else {
                A.drawEm(c, roll.code, w - pad, dateY, sp(9.5f), A.mono, A.text3, 0.04f, 2);
            }

            final float tl = pad, tt = A.dp(31);
            final float tr = w - pad, tb = tt + (tr - tl) * 2f / 3f;
            A.fill(c, A.paint, tl, tt, tr, tb, A.imgPlaceholder);
            if (cover != null) drawCover(c, cover, tl, tt, tr, tb);
            else if (loading) {
                final float bw = (tr - tl) * 0.26f;
                A.fill(c, A.paint, tl + (tr - tl - bw) * pulse, tb - A.dp(2),
                        tl + (tr - tl - bw) * pulse + bw, tb, A.accent);
            }
            final String cnt = "01–" + Archive.pad2(roll.shownExp());
            final float cw = A.measureEm(cnt, sp(8.5f), A.mono, 0.04f);
            A.fill(c, A.paint, tr - cw - A.dp(11), tb - A.dp(16),
                    tr - A.dp(5), tb - A.dp(5), 0xB8111113);
            A.drawEm(c, cnt, tr - A.dp(8), tb - A.dp(8.5f), sp(8.5f), A.mono, 0xFFFFFFFF, 0.04f, 2);

            final float ny = tb + A.dp(24);
            final float dotY = ny - A.dp(6.5f);
            A.fill(c, A.paint, pad, dotY, pad + A.dp(5), dotY + A.dp(5), roll.dot);
            final String nm = fit(roll.name, sp(11.5f), A.monoS, 0.01f, w - pad - A.dp(11) - (pad + A.dp(11)));
            A.drawEm(c, nm, pad + A.dp(11), ny, sp(11.5f), A.monoS, A.text, 0.01f, 0);

            A.drawEm(c, "ISO " + roll.iso + " · " + Lang.t(roll.cat), pad, ny + A.dp(13),
                    sp(9.5f), A.mono, A.text3, 0, 0);

            final float base = h - A.dp(19);
            final String n = Archive.pad2(roll.shownExp());
            A.drawEm(c, n, pad, base, sp(10.5f), A.monoM, A.text, 0, 0);
            final float nw = A.measureEm(n, sp(10.5f), A.monoM, 0);
            A.drawEm(c, " / 36 EXP", pad + nw + A.dp(2), base, sp(9.5f), A.mono, A.text3, 0, 0);

            final float ty = h - A.dp(14);
            A.fill(c, A.paint, pad, ty, w - pad, ty + A.dp(2), A.hairline);
            A.fill(c, A.paint, pad, ty, pad + (w - pad * 2) * roll.percent() / 100f,
                    ty + A.dp(2), roll.dot);
        }
    }

    private final class SummaryCell extends View {
        private final int total;
        private final int rolls;

        SummaryCell(Context c, List<Roll> list, int totalExp) {
            super(c);
            total = totalExp;
            rolls = list.size();
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight(), pad = A.dp(12);
            A.fill(c, A.paint, 0, 0, w, h, A.bg);
            A.drawEm(c, "ARCHIVE INDEX", pad, A.dp(21), sp(9.5f), A.mono, A.text3, 0.08f, 0);
            A.drawEm(c, String.valueOf(total), pad, h * 0.58f, sp(26f), A.monoS, A.text, 0, 0);
            A.drawEm(c, rolls + " ROLLS · TOTAL EXP", pad, h * 0.58f + A.dp(15),
                    sp(9.5f), A.mono, A.text2, 0, 0);
            final float ly = h - A.dp(31);
            A.fill(c, A.paint, pad, ly, w - pad, ly + A.dp(1), A.hairline);
            A.drawEm(c, "SPEKTRALAB VAULT", pad, h - A.dp(16),
                    sp(9f), A.mono, A.text3, 0.10f, 0);
        }
    }

    // ── list ──────────────────────────────────────────────────────────────

    private final class RollRow extends View {
        private final Roll roll;
        private final int index;
        private final boolean last;
        private final Bitmap[] thumbs = new Bitmap[3];

        RollRow(Context c, Roll r, int i, boolean lastRow) {
            super(c);
            roll = r;
            index = i;
            last = lastRow;
            setWillNotDraw(false);
            setBackgroundColor(A.surface);
            setClickable(true);
            setOnClickListener(v -> showRoll(roll, false));
            for (int k = 0; k < 3 && k < roll.frames.size(); ++k) {
                final int at = k;
                host.load(roll.frames.get(k), 140, b -> {
                    thumbs[at] = b;
                    invalidate();
                });
            }
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            A.fill(c, A.paint, 0, 0, w, h, A.surface);
            if (!last) A.fill(c, A.paint, A.dp(18), h - A.dp(1), w, h, A.hairline);

            final float mid = h * 0.5f;
            A.drawEm(c, Archive.pad2(index + 1), A.dp(18), mid + A.dp(4),
                    sp(11f), A.mono, A.text3, 0, 0);

            final float nameX = A.dp(46) + A.dp(11);
            final float dY = mid - A.dp(8);
            A.fill(c, A.paint, A.dp(46), dY, A.dp(46) + A.dp(5), dY + A.dp(5), roll.dot);
            A.drawEm(c, fit(roll.name, sp(12f), A.monoS, 0.01f, w - A.dp(170) - nameX),
                    nameX, mid - A.dp(2), sp(12f), A.monoS, A.text, 0.01f, 0);
            A.drawEm(c, fit(Lang.t(roll.cat) + " · ISO " + roll.iso + " · " + roll.date,
                            sp(10f), A.mono, 0, w - A.dp(170) - nameX),
                    nameX, mid + A.dp(12), sp(10f), A.mono, A.text3, 0, 0);

            final float arrowX = w - A.dp(18);
            A.drawEm(c, "↗", arrowX, mid + A.dp(4), sp(11f), A.mono, A.text3, 0, 2);

            final float colR = w - A.dp(18) - A.dp(18);
            final float colL = colR - A.dp(44);
            final String n = Archive.pad2(roll.shownExp());
            final float nw = A.measureEm(n, sp(10.5f), A.monoM, 0);
            final String suf = "/36";
            final float sw = A.measureEm(suf, sp(9.5f), A.mono, 0);
            A.drawEm(c, n, colR - sw - A.dp(2), mid - A.dp(2), sp(10.5f), A.monoM, A.text, 0, 2);
            A.drawEm(c, suf, colR, mid - A.dp(2), sp(9.5f), A.mono, A.text3, 0, 2);
            final float ty = mid + A.dp(8);
            A.fill(c, A.paint, colL, ty, colR, ty + A.dp(2), A.hairline);
            A.fill(c, A.paint, colL, ty, colL + A.dp(44) * roll.percent() / 100f,
                    ty + A.dp(2), roll.dot);

            final float stripR = colL - A.dp(10);
            for (int k = 0; k < 3; ++k) {
                final float x = stripR - A.dp(26) - A.dp(28) * (2 - k);
                final float t = mid - A.dp(13);
                A.fill(c, A.paint, x, t, x + A.dp(26), t + A.dp(26), A.imgPlaceholder);
                if (thumbs[k] != null) drawCover(c, thumbs[k], x, t, x + A.dp(26), t + A.dp(26));
                final Paint p = A.paint;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, A.dp(1)));
                p.setColor(A.hairline);
                c.drawRect(x + A.dp(0.5f), t + A.dp(0.5f),
                        x + A.dp(25.5f), t + A.dp(25.5f), p);
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    // ── 单卷档案 ──────────────────────────────────────────────────────────

    private void buildDetail() {
        detailScreen = new FrameLayout(getContext());
        detailScreen.setBackgroundColor(A.bg);
        detailScreen.setClickable(true);
        addView(detailScreen, new FrameLayout.LayoutParams(-1, -1));

        detailBody = new LinearLayout(getContext());
        detailBody.setOrientation(LinearLayout.VERTICAL);
        detailScreen.addView(detailBody, new FrameLayout.LayoutParams(-1, -1));

        detailBack = label("← 档案库", sp(13f), A.han, A.text);
        detailBack.setOnClickListener(v -> {
            if (selectMode) { cancelSelect(); return; }
            if (fromHome) host.exitArchive();
            else popDetail();
        });
        final Label inspect = label("检验单 ↗", sp(12.5f), A.han, A.accent);
        inspect.setBold(true);
        inspect.setOnClickListener(v -> {
            if (active != null) host.inspectRoll(active, Math.max(0, selected));
        });
        detailTitle = label("", sp(13f), A.monoM, A.text);
        final View top = topBar2(detailBack, detailTitle, inspect);
        detailBody.addView(top, new LinearLayout.LayoutParams(-1, A.dpi(54)));
        detailBody.addView(hairline());

        // canister header
        final LinearLayout can = new LinearLayout(getContext());
        can.setOrientation(LinearLayout.VERTICAL);
        can.setPadding(A.dpi(18), A.dpi(16), A.dpi(18), A.dpi(14));
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.BOTTOM);
        final LinearLayout left = new LinearLayout(getContext());
        left.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout nameRow = new LinearLayout(getContext());
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        detDot = new View(getContext());
        nameRow.addView(detDot, new LinearLayout.LayoutParams(A.dpi(7), A.dpi(7)));
        detName = label("", sp(16f), A.monoS, A.text);
        detName.setBold(true);
        final LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
        nlp.leftMargin = A.dpi(8);
        nameRow.addView(detName, nlp);
        left.addView(nameRow);
        detMeta = label("", sp(10.5f), A.mono, A.text2);
        final LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.topMargin = A.dpi(5);
        left.addView(detMeta, mlp);
        row.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
        detExp = new ExpBig(getContext());
        row.addView(detExp, new LinearLayout.LayoutParams(-2, A.dpi(26)));
        can.addView(row, new LinearLayout.LayoutParams(-1, -2));
        detBar = new Track(getContext());
        final LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, A.dpi(2));
        blp.topMargin = A.dpi(10);
        can.addView(detBar, blp);
        detailBody.addView(can, new LinearLayout.LayoutParams(-1, -2));
        detailBody.addView(hairline());

        contactHost = new FrameLayout(getContext());
        final Scroll sc = new Scroll(getContext());
        sc.addView(contactHost, new FrameLayout.LayoutParams(-1, -2));
        detailBody.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        detailBody.addView(hairline());
        footer = new LinearLayout(getContext());
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setBackgroundColor(A.bg);
        footer.setPadding(A.dpi(18), A.dpi(12), A.dpi(18), A.dpi(20));
        detailBody.addView(footer, new LinearLayout.LayoutParams(-1, -2));
    }

    /**
     * Detail top bar: left button, the roll's name in the middle, 检验单 on the
     * right. The name takes exactly what the two buttons leave, so a long
     * stock ("FUJIFILM NEOPAN ACROS 100 II") ellipsizes instead of sliding
     * under the accent button — a fixed centred width overlapped at 393 dp.
     */
    private View topBar2(View left, Label title, View right) {
        final LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(A.dpi(18), 0, A.dpi(18), 0);
        bar.addView(left, new LinearLayout.LayoutParams(-2, -2));
        title.setAlign(1);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = A.dpi(8);
        tlp.rightMargin = A.dpi(8);
        bar.addView(title, tlp);
        bar.addView(right, new LinearLayout.LayoutParams(-2, -2));
        return bar;
    }

    void showRoll(Roll r, boolean home) {
        if (r == null) return;
        active = r;
        fromHome = home;
        selected = -1;
        selectMode = false;
        marked.clear();
        bindDetail();
        detailShown = true;
        detailScreen.setVisibility(VISIBLE);
        archiveScreen.setAlpha(0.38f);
        archiveScreen.setTranslationX(-getWidth() * 0.28f);
        if (animated()) {
            detailScreen.setTranslationX(getWidth() > 0 ? getWidth() : A.dp(360));
            detailScreen.animate().translationX(0f).setDuration(300)
                    .setInterpolator(Archive.EASE).start();
        } else {
            detailScreen.setTranslationX(0f);
        }
    }

    private void popDetail() {
        detailShown = false;
        if (animated()) {
            archiveScreen.animate().translationX(0f).alpha(1f).setDuration(300)
                    .setInterpolator(Archive.EASE).start();
            detailScreen.animate().translationX(getWidth() > 0 ? getWidth() : A.dp(360))
                    .setDuration(300).setInterpolator(Archive.EASE)
                    .withEndAction(() -> {
                        detailScreen.setVisibility(GONE);
                        detailScreen.setTranslationX(0f);
                    }).start();
        } else {
            archiveScreen.setTranslationX(0f);
            archiveScreen.setAlpha(1f);
            detailScreen.setVisibility(GONE);
            detailScreen.setTranslationX(0f);
        }
    }

    private void bindDetail() {
        if (active == null) return;
        detailBack.setText(fromHome ? "← 相册" : "← 档案库");
        detailTitle.setText(active.name);
        detDot.setBackground(new ColorDrawable(active.dot));
        detName.setText(active.name);
        detMeta.setText("ISO " + active.iso + " · " + Lang.t(active.cat)
                + " · 最近编辑 " + active.date);
        detExp.set(Archive.pad2(active.shownExp()), "/ 36 EXP");
        detBar.set(active.percent(), active.dot);

        contactHost.removeAllViews();
        cells.clear();
        final Contact grid = new Contact(getContext());
        grid.setBackgroundColor(A.hairline);
        for (int i = 0; i < active.frames.size(); ++i) {
            final FrameCell cell = new FrameCell(getContext(), active.frames.get(i), i);
            cells.add(cell);
            grid.addView(cell);
            cell.paintSelected(selectMode ? marked.contains(i) : i == selected);
        }
        contactHost.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        renderFooter();
    }

    private boolean inFooter;

    private void renderFooter() {
        if (inFooter) return;
        inFooter = true;
        try {
            buildFooter();
        } finally {
            inFooter = false;
        }
    }

    private void buildFooter() {
        footer.removeAllViews();
        if (active == null) return;
        if (selectMode) {
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            final Label count = label(Lang.f("已选 %d / %d", marked.size(), active.frames.size()),
                    sp(11.5f), A.monoM, A.text);
            row.addView(count, new LinearLayout.LayoutParams(0, -2, 1f));
            final Label cancel = label("取消", sp(12f), A.han, A.text2);
            cancel.setPadding(A.dpi(8), A.dpi(10), A.dpi(8), A.dpi(10));
            cancel.setOnClickListener(v -> cancelSelect());
            row.addView(cancel, new LinearLayout.LayoutParams(-2, A.dpi(40)));
            final Label all = label("全选", sp(12f), A.han, A.text2);
            all.setPadding(A.dpi(8), A.dpi(10), A.dpi(8), A.dpi(10));
            all.setOnClickListener(v -> selectAll());
            row.addView(all, new LinearLayout.LayoutParams(-2, A.dpi(40)));
            final Label del = accentButton(Lang.f("删除 %d 张", marked.size()), sp(12.5f));
            if (marked.isEmpty()) del.setOnClickListener(null);
            else del.setOnClickListener(v -> confirmDeleteSelected());
            row.addView(del, new LinearLayout.LayoutParams(-2, A.dpi(40)));
            footer.addView(row, new LinearLayout.LayoutParams(-1, A.dpi(40)));
            return;
        }
        if (selected >= 0 && selected < active.frames.size()) {
            final Library.Item it = active.frames.get(selected);
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            final LinearLayout meta = new LinearLayout(getContext());
            meta.setOrientation(LinearLayout.VERTICAL);
            final int[] box = sizeOf(it);
            final Label l1 = label("FRAME " + Archive.pad2(selected + 1) + "A · "
                    + Archive.dimText(box == null ? 0 : box[0], box == null ? 0 : box[1]),
                    sp(11f), A.monoM, A.text);
            l1.setBold(true);
            final Label l2 = label(active.name + " · ISO " + active.iso,
                    sp(10f), A.mono, A.text3);
            final LinearLayout.LayoutParams l2lp = new LinearLayout.LayoutParams(-2, -2);
            l2lp.topMargin = A.dpi(2);
            meta.addView(l1);
            meta.addView(l2, l2lp);
            row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));
            final Label btn = accentButton("进入暗房 ↗", sp(12f));
            btn.setOnClickListener(v -> host.openFrame(it));
            row.addView(btn, new LinearLayout.LayoutParams(-2, A.dpi(40)));
            footer.addView(row, new LinearLayout.LayoutParams(-1, A.dpi(40)));
        } else {
            final Label btn = accentButton(
                    Lang.f("在观片台检视整卷 (%d 张) ↗", active.exp()), sp(13f));
            btn.setOnClickListener(v -> host.inspectRoll(active, 0));
            footer.addView(btn, new LinearLayout.LayoutParams(-1, A.dpi(46)));
        }
    }

    /** The selected frame's pixel box; the item often has none (an export). */
    private int[] sizeOf(Library.Item it) {
        if (it.width > 0 && it.height > 0) return new int[]{it.width, it.height};
        final Object key = it.picture != null ? it.picture : it.uri;
        final String k = key == null ? "" : key.toString();
        final int[] have = sizes.get(k);
        if (have != null) return have;
        host.bounds(it, (w, h) -> {
            if (w <= 0 || h <= 0) return;
            sizes.put(k, new int[]{w, h});
            if (active != null && selected >= 0 && selected < active.frames.size()
                    && active.frames.get(selected) == it) {
                // A header read can answer on this very stack (probes read
                // synchronously); never re-enter the footer mid-build.
                post(this::renderFooter);
            }
        });
        return null;
    }

    private void selectFrame(int idx) {
        if (selectMode) { toggleMark(idx); return; }
        selected = selected == idx ? -1 : idx;
        for (FrameCell c : cells) c.paintSelected(c.index == selected);
        renderFooter();
    }

    private void enterSelect(int idx) {
        if (active == null || idx < 0 || idx >= active.frames.size()) return;
        selectMode = true;
        selected = -1;
        marked.clear();
        marked.add(idx);
        paintMarks();
        renderFooter();
    }

    private void toggleMark(int idx) {
        if (!selectMode) { enterSelect(idx); return; }
        if (!marked.remove(idx)) marked.add(idx);
        if (marked.isEmpty()) selectMode = false;
        paintMarks();
        renderFooter();
    }

    private void selectAll() {
        if (active == null) return;
        selectMode = true;
        marked.clear();
        for (int i = 0; i < active.frames.size(); ++i) marked.add(i);
        paintMarks();
        renderFooter();
    }

    private void cancelSelect() {
        selectMode = false;
        marked.clear();
        paintMarks();
        renderFooter();
    }

    private void paintMarks() {
        for (FrameCell c : cells)
            c.paintSelected(selectMode ? marked.contains(c.index) : c.index == selected);
    }

    /** The positive side of the delete confirmation; split out for probes. */
    private void deleteMarkedNow() {
        if (active == null || marked.isEmpty()) return;
        final List<Library.Item> targets = new ArrayList<>();
        for (int i = 0; i < active.frames.size(); ++i)
            if (marked.contains(i)) targets.add(active.frames.get(i));
        if (targets.isEmpty()) return;
        selectMode = false;
        marked.clear();
        for (FrameCell c : cells) c.paintSelected(false);
        renderFooter();
        host.deleteItems(targets, () -> {
            if (detailShown && active != null) bindDetail();
        });
    }

    private void confirmDeleteSelected() {
        if (active == null || marked.isEmpty()) return;
        final int n = marked.size();
        boolean files = false;
        for (int i = 0; i < active.frames.size(); ++i)
            if (marked.contains(i) && "export".equals(active.frames.get(i).source)) {
                files = true;
                break;
            }
        final String note = Lang.t(files ? "会从相册删除这些导出文件，无法恢复。"
                : "会从照片栏移除这些照片（文件本身不动）。");
        new android.app.AlertDialog.Builder(getContext())
                .setTitle(Lang.f("删除 %d 张照片？", n))
                .setMessage(note)
                .setNegativeButton(Lang.t("取消"), null)
                .setPositiveButton(Lang.t("删除"), (d, w) -> deleteMarkedNow())
                .show();
    }

    // Probe hooks for long-press multi-select (never called by the product).
    boolean probeSelecting() { return selectMode; }
    int probeMarkedCount() { return marked.size(); }
    void probeLongPress(int index) {
        if (selectMode) toggleMark(index);
        else enterSelect(index);
    }
    void probeTap(int index) {
        if (selectMode) toggleMark(index);
        else selectFrame(index);
    }
    void probeSelectAll() { selectAll(); }
    void probeCancelSelect() { cancelSelect(); }
    void probeDeleteMarked() { deleteMarkedNow(); }

    private final class FrameCell extends FrameLayout {
        final Library.Item item;
        final int index;
        final PhotoView photo;
        final Label tag;
        final FrameBorder border;

        FrameCell(Context c, Library.Item it, int i) {
            super(c);
            item = it;
            index = i;
            setBackgroundColor(A.imgPlaceholder);
            setClickable(true);
            photo = new PhotoView(c, A);
            photo.setBackgroundColor(A.imgPlaceholder);
            addView(photo, new FrameLayout.LayoutParams(-1, -1));
            border = new FrameBorder(c);
            border.setVisibility(GONE);
            addView(border, new FrameLayout.LayoutParams(-1, -1));
            tag = new Label(c, A);
            tag.setText(Archive.pad2(i + 1) + "A");
            tag.setSizePx(sp(8.5f));
            tag.setFace(A.mono);
            tag.setColor(0xFFFFFFFF);
            tag.setTrackingEm(0.04f);
            tag.setPadding(A.dpi(4), A.dpi(1), A.dpi(4), A.dpi(2));
            tag.setBackground(new ColorDrawable(0xB8111113));
            final FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2,
                    Gravity.BOTTOM | Gravity.START);
            tlp.leftMargin = A.dpi(5);
            tlp.bottomMargin = A.dpi(5);
            addView(tag, tlp);
            photo.setLoading(true);
            host.load(it, 300, b -> {
                photo.setLoading(false);
                if (b != null) photo.setBitmap(b);
            });
            setOnClickListener(v -> {
                if (selectMode) toggleMark(index);
                else selectFrame(index);
            });
            setOnLongClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                if (selectMode) toggleMark(index);
                else enterSelect(index);
                return true;
            });
        }

        void paintSelected(boolean on) {
            border.setVisibility(on ? VISIBLE : GONE);
            tag.setBackground(new ColorDrawable(on ? A.accent : 0xB8111113));
            tag.setColor(on ? A.onAccent : 0xFFFFFFFF);
            tag.setBold(on);
        }
    }

    private final class FrameBorder extends View {
        FrameBorder(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas c) {
            final Paint p = A.paint;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(2)));
            p.setColor(A.accent);
            c.drawRect(A.dp(1), A.dp(1), getWidth() - A.dp(1), getHeight() - A.dp(1), p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    private final class Contact extends ViewGroup {
        private int cellW, cellH, rows;
        private final int gap = Math.max(1, A.dpi(1));

        Contact(Context c) {
            super(c);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            final int n = getChildCount();
            cellW = Math.max(1, (w - 2 * gap) / 3);
            cellH = Math.round(cellW * 4f / 3f);
            rows = (n + 2) / 3;
            for (int i = 0; i < n; ++i) {
                getChildAt(i).measure(
                        MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY));
            }
            final int h = n == 0 ? 0 : rows * cellH + (rows - 1) * gap;
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); ++i) {
                final int col = i % 3, row = i / 3;
                final int x = col * (cellW + gap);
                final int y = row * (cellH + gap);
                getChildAt(i).layout(x, y, x + cellW, y + cellH);
            }
        }
    }

    // ── small pieces ──────────────────────────────────────────────────────

    private final class ExpBig extends View {
        private String num = "00";
        private String suffix = "/ 36 EXP";

        ExpBig(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        void set(String n, String s) {
            num = n;
            suffix = s;
            requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final float w = A.measureEm(num, sp(20f), A.monoS, 0)
                    + A.dp(4) + A.measureEm(suffix, sp(11f), A.mono, 0);
            setMeasuredDimension(Math.round(w) + 1, A.dpi(26));
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth();
            final float sw = A.measureEm(suffix, sp(11f), A.mono, 0);
            A.drawEm(c, num, w - sw - A.dp(4), A.dp(21), sp(20f), A.monoS, A.text, 0, 2);
            A.drawEm(c, suffix, w, A.dp(21), sp(11f), A.mono, A.text3, 0, 2);
        }
    }

    private final class Track extends View {
        private int pct;
        private int color = 0xFF888888;

        Track(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        void set(int p, int col) {
            pct = Math.max(0, Math.min(100, p));
            color = col;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            A.fill(c, A.paint, 0, 0, w, h, A.hairline);
            A.fill(c, A.paint, 0, 0, w * pct / 100f, h, color);
        }
    }

    private final class EmptyBox extends View {
        EmptyBox(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            A.fill(c, A.paint, 0, 0, w, h, A.surface);
            final Paint p = A.paint;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(A.hairline);
            c.drawRect(A.dp(0.5f), A.dp(0.5f), w - A.dp(0.5f), h - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);
            A.drawEm(c, "当前筛选条件下暂无胶卷", w * 0.5f, h * 0.5f - A.dp(4),
                    sp(12f), A.mono, A.text2, 0, 1);
            A.drawEm(c, "可切换「全部」分类或品牌查看完整档案", w * 0.5f, h * 0.5f + A.dp(16),
                    sp(10.5f), A.han, A.text3, 0, 1);
        }
    }

    /**
     * The category tabs: a horizontal rail that scrolls when the words are
     * longer than the screen (English "Colour negative" … "Slide film"), with
     * the 2 dp marker riding on the rails' own scroll offset.
     */
    private final class TabRail extends Rail {
        private int active;
        private float curX, curW, toX, toW;
        private boolean animating;
        private ValueAnimator anim;

        TabRail(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        void setActive(int idx, boolean animate) {
            final int at = Math.max(0, idx);
            active = at;
            final View tab = tabRow == null || tabRow.getChildCount() <= at
                    ? null : tabRow.getChildAt(at);
            if (tab == null) return;
            if (tab.getWidth() == 0) {
                post(() -> setActive(at, animate));
                return;
            }
            final float nx = tabRow.getLeft() + tab.getLeft();
            final float nw = tab.getWidth();
            if (!animate || !animated()) {
                curX = toX = nx;
                curW = toW = nw;
                invalidate();
                return;
            }
            toX = nx;
            toW = nw;
            if (anim != null) anim.cancel();
            final float fx = curX, fw = curW;
            animating = true;
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(240);
            anim.setInterpolator(Archive.EASE);
            anim.addUpdateListener(a -> {
                final float t = (Float) a.getAnimatedValue();
                curX = fx + (toX - fx) * t;
                curW = fw + (toW - fw) * t;
                invalidate();
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    animating = false;
                }
            });
            anim.start();
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (animating) return;
            final View tab = tabRow == null || tabRow.getChildCount() <= active
                    ? null : tabRow.getChildAt(active);
            if (tab != null && tab.getWidth() > 0) {
                curX = toX = tabRow.getLeft() + tab.getLeft();
                curW = toW = tab.getWidth();
            }
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            A.fill(c, A.paint, curX, getHeight() - A.dp(2),
                    curX + curW, getHeight(), A.accent);
        }
    }

    private class Rail extends ViewGroup {
        private int contentW;
        private float downX, downY;
        private int lastX;
        private boolean dragging;
        private VelocityTracker vt;
        private ValueAnimator fling;

        Rail(Context c) {
            super(c);
            setClipChildren(true);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            int h = MeasureSpec.getSize(hSpec);
            if (MeasureSpec.getMode(hSpec) == MeasureSpec.AT_MOST) h = A.dpi(28);
            int total = 0;
            for (int i = 0; i < getChildCount(); ++i) {
                final View ch = getChildAt(i);
                final MarginLayoutParams lp = (MarginLayoutParams) ch.getLayoutParams();
                ch.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                        MeasureSpec.makeMeasureSpec(Math.max(0, h - lp.topMargin - lp.bottomMargin),
                                MeasureSpec.EXACTLY));
                total += ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            }
            contentW = total;
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int x = 0;
            for (int i = 0; i < getChildCount(); ++i) {
                final View ch = getChildAt(i);
                final MarginLayoutParams lp = (MarginLayoutParams) ch.getLayoutParams();
                x += lp.leftMargin;
                ch.layout(x, lp.topMargin, x + ch.getMeasuredWidth(),
                        lp.topMargin + ch.getMeasuredHeight());
                x += ch.getMeasuredWidth() + lp.rightMargin;
            }
            scrollTo(getScrollX(), 0);
        }

        @Override public void scrollTo(int x, int y) {
            final int max = Math.max(0, contentW - getWidth());
            super.scrollTo(Math.max(0, Math.min(max, x)), 0);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            final int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    dragging = false;
                    if (fling != null) { fling.cancel(); fling = null; }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(e.getX() - downX) > slop
                            && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY)) {
                        dragging = true;
                        lastX = (int) e.getX();
                        return true;
                    }
                    return false;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = (int) e.getX();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final int x = (int) e.getX();
                    scrollBy(lastX - x, 0);
                    lastX = x;
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    vt.computeCurrentVelocity(1000);
                    final float v = vt.getXVelocity();
                    vt.recycle();
                    vt = null;
                    if (Math.abs(v) > 400) fling(-v);
                    return true;
                }
            }
            return true;
        }

        private void fling(float velocity) {
            final float start = getScrollX();
            final float dx = velocity * 0.28f;
            if (fling != null) fling.cancel();
            fling = ValueAnimator.ofFloat(0f, 1f);
            fling.setDuration(520);
            fling.setInterpolator(new DecelerateInterpolator());
            fling.addUpdateListener(a -> {
                final float t = (Float) a.getAnimatedValue();
                scrollTo(Math.round(start + dx * t), 0);
            });
            fling.start();
        }
    }

    private final class Scroll extends FrameLayout {
        private float downX, downY;
        private int lastY;
        private boolean dragging;
        private VelocityTracker vt;
        private ValueAnimator fling;

        Scroll(Context c) {
            super(c);
            setClipChildren(true);
            setClipToPadding(true);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            final int w = MeasureSpec.getSize(wSpec);
            final int h = MeasureSpec.getSize(hSpec);
            if (getChildCount() > 0) {
                getChildAt(0).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            if (getChildCount() == 0) return;
            final View c = getChildAt(0);
            c.layout(0, 0, getWidth(), c.getMeasuredHeight());
            final int max = Math.max(0, c.getMeasuredHeight() - getHeight());
            if (getScrollY() > max) scrollTo(0, max);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            final int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    dragging = false;
                    if (fling != null) { fling.cancel(); fling = null; }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(e.getY() - downY) > slop
                            && Math.abs(e.getY() - downY) > Math.abs(e.getX() - downX)) {
                        dragging = true;
                        lastY = (int) e.getY();
                        return true;
                    }
                    return false;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastY = (int) e.getY();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    final int y = (int) e.getY();
                    scrollBy(0, lastY - y);
                    lastY = y;
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    vt.computeCurrentVelocity(1000);
                    final float v = vt.getYVelocity();
                    vt.recycle();
                    vt = null;
                    if (Math.abs(v) > 400) fling(-v);
                    return true;
                }
            }
            return true;
        }

        @Override public void scrollTo(int x, int y) {
            final int max = getChildCount() == 0 ? 0
                    : Math.max(0, getChildAt(0).getMeasuredHeight() - getHeight());
            super.scrollTo(0, Math.max(0, Math.min(max, y)));
        }

        private void fling(float velocity) {
            final float start = getScrollY();
            final float dy = velocity * 0.28f;
            if (fling != null) fling.cancel();
            fling = ValueAnimator.ofFloat(0f, 1f);
            fling.setDuration(560);
            fling.setInterpolator(new DecelerateInterpolator());
            fling.addUpdateListener(a -> {
                final float t = (Float) a.getAnimatedValue();
                scrollTo(0, Math.round(start + dy * t));
            });
            fling.start();
        }
    }

    // ── primitives ────────────────────────────────────────────────────────

    private View hairline() {
        final View v = new View(getContext());
        v.setBackgroundColor(A.hairline);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));
        return v;
    }

    private View vgap(float dp) {
        final View v = new View(getContext());
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, A.dpi(dp)));
        return v;
    }

    private Label label(String text, float sizePx, Typeface face, int color) {
        final Label l = new Label(getContext(), A);
        l.setText(text);
        l.setSizePx(sizePx);
        l.setFace(face);
        l.setColor(color);
        return l;
    }

    private Label accentButton(String text, float sizePx) {
        final Label b = label(text, sizePx, A.han, A.onAccent);
        b.setAlign(1);
        b.setBold(true);
        b.setPadding(A.dpi(14), 0, A.dpi(14), 0);
        b.setBackground(new ColorDrawable(A.accent));
        return b;
    }

    private String fit(String s, float size, Typeface face, float tracking, float maxW) {
        if (s == null || s.isEmpty()) return "";
        if (A.measureEm(s, size, face, tracking) <= maxW) return s;
        String cut = s;
        while (cut.length() > 1
                && A.measureEm(cut + "…", size, face, tracking) > maxW) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private void drawCover(Canvas c, Bitmap b, float l, float t, float r, float bt) {
        if (b == null) return;
        final float bw = b.getWidth(), bh = b.getHeight();
        final float w = r - l, h = bt - t;
        final float s = Math.max(w / bw, h / bh);
        final float dw = bw * s, dh = bh * s;
        final RectF dst = new RectF(l + (w - dw) * 0.5f, t + (h - dh) * 0.5f,
                l + (w + dw) * 0.5f, t + (h + dh) * 0.5f);
        c.save();
        c.clipRect(l, t, r, bt);
        c.drawBitmap(b, null, dst, A.paint);
        c.restore();
    }

    // ── probes (never called by the product) ──────────────────────────────

    void probeShow(String cat, String brandName, int sort, boolean grid) {
        category = cat == null ? "全部" : cat;
        brand = brandName == null ? "全部" : brandName;
        sortIdx = Math.max(0, Math.min(2, sort));
        gridMode = grid;
        refresh();
        setVisibility(VISIBLE);
        archiveScreen.setVisibility(VISIBLE);
        detailScreen.setVisibility(GONE);
    }

    void probeRoll(int index) {
        if (index >= 0 && index < all.size()) showRoll(all.get(index), false);
    }

    void probeFrame(int index) {
        selectFrame(index);
    }

    List<Roll> probeRolls() { return all; }

    String probeTelemetry() { return telemetry == null ? "" : telemetry.getText(); }
}
