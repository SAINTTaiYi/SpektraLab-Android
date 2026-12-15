/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Animation;
import android.view.animation.Transformation;
import android.animation.ValueAnimator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The archive: a single-screen swiss gallery (01 最近编辑 / 02 按胶卷 / 03 配方)
 * and the four half-sheets behind it, rebuilt against the v6 prototype.
 *
 * <p>Rules this file obeys, because the prototype is unforgiving about them:
 * every corner is square, no element gets a box it does not need, the sample
 * photograph is never covered, and all numerals are tabular monospace. The
 * <b>only</b> circle in the whole product lives on the light table's loupe.
 */
public final class Library extends FrameLayout {

    // ── public contract ───────────────────────────────────────────────────

    public interface Host {
        void onImport();

        void onOpen(Item item);

        void onSettings();

        /** Top-right ◐: the host owns the palette, the album only asks. */
        default void onToggleTheme() { }

        default void onOpenShared(Item item, SharedSource source) { onOpen(item); }

        /**
         * 02 / 单卷档案: delete the photographs the user picked. For exports
         * this removes the files from 相册; otherwise it removes the frames
         * from the strip. `done` runs on the UI thread after the album data
         * has been refreshed.
         */
        default void deleteItems(List<Item> items, Runnable done) {
            if (done != null) done.run();
        }

        /**
         * 应用此预设: **arm it for the next photograph.**
         *
         * <p>The sheet is opened from the album, so there is no frame in front
         * of the user to apply to -- applying to "whatever was last edited" was
         * a guess, and it was usually the wrong photograph. The host goes to the
         * darkroom and holds the recipe until a photograph arrives.
         */
        default void onApplyRecipe(Recipe recipe) { }

        /** The 底片库 wall: open a system photo with no recipe attached. */
        default void onOpenPhoto(Item item) { onOpen(item); }

        /**
         * **Develop one recipe onto a photograph.** Runs on the album's pool.
         *
         * <p>The workshop's compare strip needs this preset on that picture, and
         * a phone reading it has neither the frame nor an export of it. Until
         * now the right half was a ColorMatrix guess, and a preset's own numbers
         * (+4 EV, optical temperature +10.4) turned that guess into a negative
         * blue gain -- the half came out solid yellow.
         *
         * @return the developed bitmap (the album owns it), or null when this
         *         install cannot develop it. Never throws.
         */
        default android.graphics.Bitmap developRecipe(Recipe r,
                android.graphics.Bitmap src, int px) {
            return null;
        }
    }

    /** A rectangle of the album that a shared-element transition can start from. */
    public static final class SharedSource {
        public final View view;
        public final Bitmap bitmap;
        public final int padding;
        public final float fit;

        public SharedSource(View view, Bitmap bitmap, int padding, float fit) {
            this.view = view;
            this.bitmap = bitmap;
            this.padding = padding;
            this.fit = fit;
        }
    }

    public static final class Item {
        public final Uri uri;
        public final String name;
        public final String film;
        public final String filmId;
        public final String printId;
        public final String source;
        public final long added;
        public final int width, height;
        public final int ratioW, ratioH;
        /**
         * The frame's own saved thumbnail, when the host has one.
         *
         * <p>**A photograph can stop being readable while the app is not
         * running.** A picker URI's grant dies with the process (ColorOS refuses
         * to persist it), and a file the user moved is just gone -- either way
         * `bind` decodes nothing and the page drew a grey ERR for a frame it
         * still knew the film, the date and the proportions of (2026-12-07).
         * The strip has kept a thumbnail on disk all along; this is it, and it
         * is only ever used when the source will not decode.
         */
        public final Bitmap fallback;

        /**
         * **What to draw, which is not always what to open.**
         *
         * <p>A frame is identified by its source file, and that file can be a
         * picker URI whose grant died, or a photograph the user moved. The
         * developed JPEG this frame produced is a file of ours, always readable
         * and sharp -- so 01 and 03 draw *that* and still open the frame
         * (2026-12-08). Null means "draw `uri`".
         */
        public final Uri picture;

        /**
         * **Which frame this cell was drawn from.** The host assigns it from
         * `MainActivity.Frame.sid`; zero means the cell came from a file (an
         * export, a MediaStore row) or from a build that predates it, and the
         * host falls back to matching the source URI.
         */
        public long sid;

        public Item(Uri uri, String name, String film, String filmId, String printId,
                    String source, long added) {
            this(uri, name, film, filmId, printId, source, added, 0, 0, 0, 0, null);
        }

        public Item(Uri uri, String name, String film, String filmId, String printId,
                    String source, long added, int width, int height) {
            this(uri, name, film, filmId, printId, source, added, width, height, 0, 0, null);
        }

        public Item(Uri uri, String name, String film, String filmId, String printId,
                    String source, long added, int width, int height, int ratioW, int ratioH) {
            this(uri, name, film, filmId, printId, source, added, width, height, ratioW, ratioH, null);
        }

        public Item(Uri uri, String name, String film, String filmId, String printId,
                    String source, long added, int width, int height, int ratioW, int ratioH,
                    Bitmap fallback) {
            this(uri, name, film, filmId, printId, source, added, width, height, ratioW, ratioH,
                    fallback, null);
        }

        public Item(Uri uri, String name, String film, String filmId, String printId,
                    String source, long added, int width, int height, int ratioW, int ratioH,
                    Bitmap fallback, Uri picture) {
            this.picture = picture;
            this.fallback = fallback;
            this.uri = uri;
            this.name = name == null ? "" : name;
            this.film = film == null ? "" : film;
            this.filmId = filmId == null ? "" : filmId;
            this.printId = printId == null ? "" : printId;
            this.source = source == null ? "" : source;
            this.added = added;
            this.width = width;
            this.height = height;
            this.ratioW = ratioW;
            this.ratioH = ratioH;
        }
    }

    // ── state ─────────────────────────────────────────────────────────────

    // ── the home's vertical rhythm (v6 spacing pass) ─────────────────────
    // Fixed gaps, top-down; leftover height goes to the photograph, never to
    // the space between sections. "Inner tight, outer loose": 10-12 inside a
    // module, 26 between modules.
    private static final float HEADER_DP = 54f;
    private static final float TOP_GAP_DP = 18f;
    private static final float HEAD_DP = 22f;
    private static final float HEAD_GAP_DP = 11f;
    private static final float STRIP_GAP_DP = 10f;
    private static final float STRIP_DP = 44f;
    private static final float SECTION_GAP_DP = 26f;
    private static final float SLEEVE_DP = 82f;
    private static final float BOTTOM_DP = 18f;
    private static final float HERO_BASE_DP = 184f;
    private static final float HERO_MIN_DP = 168f;
    private static final float HERO_MAX_DP = 320f;
    private static final float COVER_BASE_DP = 116f;
    private static final float COVER_EXTRA_DP = 24f;

    private final Host host;
    private final boolean scrollable;
    private Archive A;
    private boolean dark;

    private final List<Item> edits = new ArrayList<>();
    /** The app's own exported photographs, newest first; see `fillSleeves`. */
    private final List<Item> exports = new ArrayList<>();
    /** The 03 index's empty-state headline; it names the shelf that is empty. */
    private Label emptyTitle;
    private final List<Item> photos = new ArrayList<>();

    // ── 02 roll grouping: long-press 改分组 / 删除整卷 ────────────────────
    //
    // `exp_<name>` (and the SPK1 EXIF stamp) say which film made a print, and
    // that is what groups a roll. A user who wants two old prints in one roll
    // (or out of 未标注) needs an override layered ON TOP of that metadata --
    // changing the film record would lie about the stock. One JSON map in the
    // same `ui` prefs the rest of the album reads; keys are stable per item
    // (`e|name` for an export, `s|sid` / `u|uri` for a frame).
    private static final String ROLL_GROUPS_PREF = "roll_groups_v1";
    private final Map<String, String> rollGroups = new HashMap<>();
    private boolean rollGroupsLoaded;
    private List<Recipe> shelf = new ArrayList<>();

    private LruCache<String, Bitmap> cache;
    private ExecutorService io;
    private final Handler main = new Handler(Looper.getMainLooper());

    private FrameLayout page;
    private LinearLayout body;
    private View sec01, sec02, sec03;
    private PhotoView heroPhoto;
    private SlotNumber heroNum;
    private Label heroBadge, heroSub, heroRatio, heroDate, heroDim, heroTopMeta;
    private Strip strip;
    private Swatches heroSwatches;
    private final List<PhotoView> heroThumbs = new ArrayList<>();
    private LinearLayout sleeveTrack, recipeTrack;
    private Label sleeveCount, recipeCount;

    private int hero = 0;
    private boolean introPlayed;
    private boolean rebuilt;
    private View heroStageView;
    private ScrollView homeScroll;
    private HomeGuideView guide;
    private View guideInspect, guideUpload;
    private int rhythmHost = -1;
    private int lastHeroPx = -1, lastCoverPx = -1, cardBaseH = 0;

    private FullIndex fullIndex;
    private PhotoWall wall;
    /** 02 胶卷档案库: mounted only while it is on screen, like the light table. */
    private FilmArchive archive;
    private LightTableV11 table;
    private Sheet sheet;
    private ToastBar toast;

    // ── construction ──────────────────────────────────────────────────────

    public Library(Context c, boolean dark, Host host) {
        this(c, dark, host, true);
    }

    /**
     * {@code scrollable == false} replaces every ScrollView with a clipping
     * plate. It exists for off-device layout runs: MIUI's OverScroller reads
     * Settings.Global while being constructed, and a shell process cannot reach
     * a ContentProvider.
     */
    public Library(Context c, boolean dark, Host host, boolean scrollable) {
        super(c);
        this.host = host;
        this.dark = dark;
        this.scrollable = scrollable;
        this.A = new Archive(c, dark);
        cache = new LruCache<String, Bitmap>(56 * 1024) {
            @Override protected int sizeOf(String k, Bitmap b) {
                return Math.max(1, b.getByteCount() / 1024);
            }
        };
        io = newPool();
        setBackgroundColor(A.bg);
        setClickable(true);
        shelf = Recipe.shelf(c);
        buildChrome();
        rebuildAll();
    }

    private static ExecutorService newPool() {
        final int n = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
        return Executors.newFixedThreadPool(n);
    }

    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

    public void setDark(boolean dark) {
        if (this.dark == dark && A != null) return;
        this.dark = dark;
        this.A = new Archive(getContext(), dark);
        cache.evictAll();
        rebuildAll();
    }

    private void applyBodyPadding() {
        if (body == null) return;
        body.setPadding(A.dpi(20), 0, A.dpi(20), A.dpi(BOTTOM_DP));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (h != rhythmHost) {
            rhythmHost = h;
            // **Never mutate layout params inside a layout pass.** The posted
            // run lands after this traversal and asks for a clean second one;
            // the first frame is still invisible behind the reveal.
            post(this::applyRhythm);
        }
    }

    /**
     * The only place heights are decided. Everything above/below the hero is a
     * constant; the hero (then the recipe cover) absorbs the leftover. If the
     * constants alone exceed the viewport, the hero takes its minimum and the
     * body scrolls.
     */
    private void applyRhythm() {
        final int host = getHeight();
        if (host > 0) applyRhythm(host);
    }

    /** Dev probe: apply the rhythm against an explicit host height. */
    void probeRhythm(int hostPx) {
        rhythmHost = hostPx;
        applyRhythm(hostPx);
    }

    private void applyRhythm(int host) {
        if (heroStageView == null) return;
        if (host <= 0) return;

        final int cardH = cardBaseHeight();
        // **Round each constant, not the sum.** A.dpi(x) rounds to a whole
        // pixel; summing the dp first loses up to half a pixel per item and
        // leaves the page 6 px taller than the window.
        final int fixed = A.dpi(HEADER_DP) + A.dpi(TOP_GAP_DP) + A.dpi(HEAD_DP) + A.dpi(HEAD_GAP_DP)
                + A.dpi(STRIP_GAP_DP) + A.dpi(STRIP_DP) + A.dpi(SECTION_GAP_DP)
                + A.dpi(HEAD_DP) + A.dpi(HEAD_GAP_DP) + A.dpi(SLEEVE_DP)
                + A.dpi(SECTION_GAP_DP) + A.dpi(HEAD_DP) + A.dpi(HEAD_GAP_DP) + A.dpi(BOTTOM_DP);

        int heroPx = host - fixed - cardH;
        int coverExtra = 0;
        final int maxHero = A.dpi(HERO_MAX_DP);
        if (heroPx > maxHero) {
            coverExtra = Math.min(A.dpi(COVER_EXTRA_DP), heroPx - maxHero);
            heroPx = maxHero;
        }
        heroPx = Math.max(A.dpi(HERO_MIN_DP), heroPx);

        if (heroPx != lastHeroPx) {
            lastHeroPx = heroPx;
            heroStageView.setLayoutParams(new LinearLayout.LayoutParams(-1, heroPx));
        }

        final int cover = A.dpi(COVER_BASE_DP) + coverExtra;
        if (cover != lastCoverPx) {
            lastCoverPx = cover;
            if (recipeTrack != null) {
                for (int i = 0; i < recipeTrack.getChildCount(); ++i) {
                    final View c = recipeTrack.getChildAt(i);
                    if (c instanceof RecipeCard) ((RecipeCard) c).setCoverHeight(cover);
                }
            }
        }
    }

    /** A 216 dp card with the base cover, measured once per palette. */
    private int cardBaseHeight() {
        if (recipeTrack != null && recipeTrack.getChildCount() > 0) {
            final View c0 = recipeTrack.getChildAt(0);
            if (c0.getMeasuredHeight() > 0) return c0.getMeasuredHeight();
        }
        if (cardBaseH > 0) return cardBaseH;
        try {
            final Recipe sample = shelf.isEmpty() ? new Recipe() : shelf.get(0);
            final RecipeCard probe = new RecipeCard(getContext(), sample, null);
            probe.setCoverHeight(A.dpi(COVER_BASE_DP));
            probe.measure(MeasureSpec.makeMeasureSpec(A.dpi(216), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            cardBaseH = probe.getMeasuredHeight();
        } catch (Throwable t) {
            DebugSink.text("library", "card measure: " + t);
        }
        if (cardBaseH <= 0) cardBaseH = A.dpi(204);
        return cardBaseH;
    }

    // ── data ──────────────────────────────────────────────────────────────

    public void setEdits(List<Item> list) {
        if (sameItems(edits, list)) return;
        final long keepSid = hero >= 0 && hero < edits.size() ? edits.get(hero).sid : 0L;
        final String keep = hero >= 0 && hero < edits.size() ? edits.get(hero).uri.toString() : null;
        edits.clear();
        if (list != null) edits.addAll(list);
        // **The frame survives a refresh, not just the file.** With two copies
        // of one photograph on the page, "keep the hero by URI" found the older
        // copy, so the stage jumped back to the first cell after every refresh.
        boolean kept = false;
        if (keepSid != 0L) {
            for (int i = 0; i < edits.size(); ++i) {
                if (edits.get(i).sid == keepSid) { hero = i; kept = true; break; }
            }
        }
        if (!kept && keep != null) {
            for (int i = 0; i < edits.size(); ++i) {
                if (keep.equals(edits.get(i).uri.toString())) { hero = i; break; }
            }
        }
        if (hero >= edits.size()) hero = 0;
        rebuildAll();
    }

    /**
     * **The light table's first frames, decoded before it opens.**
     *
     * <p>`LightTableV11` asks this class's own `load` for a 700 px single frame
     * and 180 px contact prints; the cache is shared, so laying the first six
     * here turns the table's opening beat into map hits. `load` is cache-first
     * and submits to the page's decode pool, so a repeat call is six lookups and
     * nothing else. The frames are the same list 01 draws, so the one the user is
     * most likely to inspect is first.
     */
    void prewarmTable(final int px, final int n) {
        if (n <= 0 || edits.isEmpty()) return;
        final int count = Math.min(n, edits.size());
        for (int i = 0; i < count; ++i) {
            final Item it = edits.get(i);
            try {
                load(it, px, b -> { });
            } catch (Throwable t) {
                DebugSink.text("library", "prewarm: " + t);
            }
        }
    }

    /** 02's own rows: the app's exports, newest first. */
    public void setExports(List<Item> list) {
        if (sameItems(exports, list)) return;
        exports.clear();
        if (list != null) exports.addAll(list);
        fillSleeves();
        if (archive != null && archive.isOpen()) archive.dataChanged();
    }

    public void setPhotos(List<Item> list) {
        if (sameItems(photos, list)) return;
        photos.clear();
        if (list != null) photos.addAll(list);
        if (wall != null) wall.refill(photos);
    }

    /** Same objects, same order, same facts -- nothing to rebuild or replay. */
    private static boolean sameItems(List<Item> a, List<Item> b) {
        if (b == null) b = java.util.Collections.emptyList();
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); ++i) {
            final Item x = a.get(i), y = b.get(i);
            if (!x.uri.equals(y.uri) || !x.name.equals(y.name)
                    || !x.film.equals(y.film) || !x.filmId.equals(y.filmId)
                    || !x.printId.equals(y.printId) || x.added != y.added
                    || x.width != y.width || x.height != y.height
                    || x.ratioW != y.ratioW || x.ratioH != y.ratioH) return false;
        }
        return true;
    }

    public int bgColor() { return A.bg; }

    /**
     * Test hook: every label's source text, in tree order. The product never
     * calls this; the English-coverage probe does, so a screen can be checked
     * for untranslated Chinese without a device screenshot.
     */
    void probeCollectTexts(java.util.List<String> out) {
        probeCollect(this, out);
    }

    private static void probeCollect(View v, java.util.List<String> out) {
        if (v instanceof Label) {
            final String s = ((Label) v).getText();
            if (s != null && !s.isEmpty()) out.add(s);
        } else if (v instanceof android.widget.TextView) {
            final CharSequence s = ((android.widget.TextView) v).getText();
            if (s != null && s.length() > 0) out.add(s.toString());
        }
        if (v instanceof android.view.ViewGroup) {
            final android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); ++i) probeCollect(g.getChildAt(i), out);
        }
    }

    public void home() {
        closeArchiveNow();
        if (guide != null) guide.hide();
        if (fullIndex != null && fullIndex.isOpen()) fullIndex.close(false);
        if (wall != null && wall.isOpen()) wall.close(false);
        if (table != null && table.isOpen()) table.close(false);
        if (sheet != null) sheet.close(false);
    }

    /** Close the top-most layer. Returns true when something was dismissed. */
    public boolean back() {
        // A tour that eats the back key is a page you cannot leave; back is the
        // third way out, beside 跳过 and finishing step 03.
        if (guide != null && guide.isShowing()) { dismissHomeGuide(); return true; }
        if (sheet != null && sheet.isOpen()) { sheet.close(true); return true; }
        if (table != null && table.isOpen()) {
            if (table.backLoupe()) return true;
            table.close(true);
            return true;
        }
        if (archive != null && archive.isOpen()) {
            if (archive.back()) return true;
            closeArchive();
            return true;
        }
        if (fullIndex != null && fullIndex.isOpen()) { fullIndex.close(true); return true; }
        if (wall != null && wall.isOpen()) { wall.close(true); return true; }
        return false;
    }

    /** A cold-start arrival only; returning from the darkroom presents it settled. */
    public void reveal() {
        if (page == null) return;
        final View[] blocks = {sec01, sec02, sec03};
        if (introPlayed) {
            for (View v : blocks) {
                if (v == null) continue;
                v.animate().cancel();
                v.setAlpha(1f);
                v.setTranslationY(0f);
            }
            maybeShowHomeGuide();
            return;
        }
        introPlayed = true;
        refreshRemote(false);
        for (int i = 0; i < blocks.length; ++i) {
            final View v = blocks[i];
            if (v == null) continue;
            v.setAlpha(0f);
            v.setTranslationY(A.dp(10));
            v.animate().alpha(1f).translationY(0f)
                    .setStartDelay(i * 45L)
                    .setDuration(320)
                    .setInterpolator(Archive.EASE)
                    .start();
        }
        maybeShowHomeGuide();
    }

    // ── the album's one-time guide ────────────────────────────────────────

    /**
     * Mount the viewfinder above the page, and only above it: sheets and the
     * light table are added later, so they still open over the guide.
     */
    private void installGuide() {
        if (guide != null) return;
        guide = new HomeGuideView(getContext(), A, new HomeGuideView.Host() {
            @Override public View target(int step) {
                if (step == 0) return guideInspect;
                if (step == 1) return sleeveTrack != null && sleeveTrack.getChildCount() > 0
                        ? sleeveTrack.getChildAt(0) : null;
                if (step == 2) return guideUpload;
                return null;
            }

            @Override public void prepare(int step) {
                if (homeScroll == null) return;
                if (step == 0) {
                    homeScroll.smoothScrollTo(0, 0);
                } else if (step == 1) {
                    final View t = sleeveTrack == null || sleeveTrack.getChildCount() == 0
                            ? null : sleeveTrack.getChildAt(0);
                    if (t != null && body != null) {
                        final int[] o = HomeGuideView.offsetIn(t, body);
                        homeScroll.smoothScrollTo(0, Math.max(0, o[1] - A.dpi(120)));
                    }
                } else {
                    homeScroll.smoothScrollTo(0, Math.max(0,
                            body == null ? 0 : body.getHeight()));
                }
            }

            @Override public void onTarget(int step) {
                if (step == 0) {
                    dismissHomeGuide();
                    final Item it = currentHero();
                    if (it != null) openNegativeSheet(it);
                } else if (step == 1) {
                    if (guide != null) guide.advance();
                } else {
                    dismissHomeGuide();
                    openUploadPicker(currentHero());
                }
            }

            @Override public void onDismiss() {
                dismissHomeGuide();
            }
        });
        addView(guide, new FrameLayout.LayoutParams(-1, -1));
        guide.setVisibility(View.GONE);
    }

    private void dismissHomeGuide() {
        Guides.mark(getContext(), Guides.HOME);
        if (guide != null) guide.hide();
    }

    /**
     * **Only when there is something to point at.** A brand-new install has no
     * frames, no roll and no upload row worth highlighting; the guide waits for
     * the first import instead of framing empty space and being dismissed.
     */
    private void maybeShowHomeGuide() {
        if (guide == null || edits.isEmpty() || getVisibility() != VISIBLE) return;
        if (!Guides.unseen(getContext(), Guides.HOME)) return;
        final long delay = introPlayed ? 420L : 820L;
        guide.postDelayed(() -> {
            if (guide == null || getVisibility() != VISIBLE || edits.isEmpty()) return;
            if (!Guides.unseen(getContext(), Guides.HOME)) return;
            guide.show();
        }, delay);
    }

    HomeGuideView probeGuide() { return guide; }

    int probeFiledCount() { return myFiled().size(); }

    int probeFreshCount() { return myPresets().size(); }

    String probeUploadGate() { return uploadGate(); }

    /** The target box the current guide step points at, in Library pixels. */
    int[] probeGuideTarget(int step) {
        View v = step == 0 ? guideInspect
                : step == 1 ? (sleeveTrack != null && sleeveTrack.getChildCount() > 0
                        ? sleeveTrack.getChildAt(0) : null)
                : guideUpload;
        if (v == null) return null;
        final int[] o = HomeGuideView.offsetIn(v, this);
        return new int[]{o[0], o[1], v.getWidth(), v.getHeight()};
    }

    /** The settings row's「重置新手提示」replays it without a relaunch. */
    void replayHomeGuide() {
        if (!isShown()) return;
        if (edits.isEmpty()) {
            note("先导入一张底片，再看新手提示");
            return;
        }
        if (guide == null) installGuide();
        if (guide == null) return;
        home();
        guide.show();
    }

    // ── chrome & page ─────────────────────────────────────────────────────

    private void buildChrome() {
        toast = new ToastBar(getContext(), A);
        addView(toast, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        toast.setVisibility(View.GONE);
    }

    private void rebuildAll() {
        final boolean wasIntro = introPlayed;
        final int keepHero = hero;
        removeAllViews();
        guide = null;
        lastHeroPx = -1;
        lastCoverPx = -1;
        cardBaseH = 0;
        rhythmHost = -1;
        toast = new ToastBar(getContext(), A);
        addView(toast, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        buildPage();
        installGuide();
        if (fullIndex != null && fullIndex.isOpen()) fullIndex.close(false);
        fullIndex = null;
        wall = null;
        table = null;
        sheet = null;
        archive = null;
        hero = Math.min(keepHero, Math.max(0, edits.size() - 1));
        introPlayed = wasIntro;
        rebuilt = true;
    }

    private void buildPage() {
        page = new FrameLayout(getContext());
        page.setBackgroundColor(A.bg);
        addView(page, new FrameLayout.LayoutParams(-1, -1));

        final LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        page.addView(column, new FrameLayout.LayoutParams(-1, -1));

        column.addView(buildHeader(), new LinearLayout.LayoutParams(-1, A.dpi(HEADER_DP)));

        body = new LinearLayout(getContext());
        body.setOrientation(LinearLayout.VERTICAL);
        applyBodyPadding();
        // **Fixed rhythm, scroll only when the room is genuinely too short.**
        // A ScrollView with fillViewport=false keeps the computed heights; if
        // the sum exceeds the viewport (small screen, 1.25x type) the page
        // scrolls instead of squeezing the 26 dp gaps.
        if (scrollable) {
            final ScrollView sc = new ScrollView(getContext());
            homeScroll = sc;
            sc.setFillViewport(false);
            sc.setVerticalScrollBarEnabled(false);
            sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sc.setClipToPadding(false);
            sc.addView(body, new FrameLayout.LayoutParams(-1, -2));
            column.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            // Off-screen probes cannot instantiate ScrollView on MIUI, but they
            // still need its measurement rule: unbounded child height, so the
            // sections keep their rhythm instead of being clamped by the frame.
            final Unbounded box = new Unbounded(getContext());
            box.addView(body, new FrameLayout.LayoutParams(-1, -2));
            column.addView(box, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        buildHome();
    }

    private View buildHeader() {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(A.dpi(20), 0, A.dpi(20), 0);

        final Wordmark mark = new Wordmark(getContext(), A);
        row.addView(mark, new LinearLayout.LayoutParams(-2, -2));

        row.addView(gap(0, 1f));

        // **Two buttons left the bar** (2026-12-09): 底片库 ↗ (the system-album
        // wall) and ◐ 暗 (a second palette switch that only this header had).
        // Both duplicated a way in that already exists -- the album's own
        // photo grid and Settings > 配色 -- and in English their translations
        // ("Negative library", "◐ Dark") pushed `+ Import` off the right edge.
        // The bar is the wordmark, Settings and Import; nothing else.

        final Label settings = label("设置", sp(12f), A.han, A.text2);
        settings.setPadding(A.dpi(11), A.dpi(6), A.dpi(6), A.dpi(6));
        settings.setOnClickListener(v -> host.onSettings());
        final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = A.dpi(2);
        row.addView(settings, slp);

        final Label imp = label("+ 导入", sp(11f), A.monoM, A.onAccent);
        imp.setBackground(new ColorDrawable(A.accent));
        imp.setTrackingEm(0.03f);
        imp.setPadding(A.dpi(12), A.dpi(7), A.dpi(12), A.dpi(8));
        imp.setOnClickListener(v -> host.onImport());
        final LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, -2);
        ilp.leftMargin = A.dpi(10);
        row.addView(imp, ilp);
        return row;
    }

    /**
     * One screen, three sections, fixed top-down rhythm. The leftover height
     * is handed to the hero (and then, a little, to the recipe cover) — never
     * to the gaps between modules.
     */
    private void buildHome() {
        body.removeAllViews();
        heroThumbs.clear();
        heroStageView = null;

        sec01 = buildSection01();
        sec02 = buildSection02();
        sec03 = buildSection03();

        body.addView(vgap(TOP_GAP_DP));
        body.addView(sec01, new LinearLayout.LayoutParams(-1, -2));
        body.addView(vgap(SECTION_GAP_DP));
        body.addView(sec02, new LinearLayout.LayoutParams(-1, -2));
        body.addView(vgap(SECTION_GAP_DP));
        body.addView(sec03, new LinearLayout.LayoutParams(-1, -2));
        updateHeroMeta(currentHero());
        applyRhythm();
    }

    private View sectionHead(String number, String title, View right) {
        return sectionHead(number, title, null, right);
    }

    private View sectionHead(String number, String title, View extra, View right) {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        final LinearLayout left = new LinearLayout(getContext());
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        final Label num = label(number, sp(12f), A.monoS, A.accent);
        left.addView(num);
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = A.dpi(8);
        final Label name = label(title, sp(13f), A.han, A.text);
        left.addView(name, tlp);
        if (extra != null) {
            final LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, -2);
            elp.leftMargin = A.dpi(6);
            left.addView(extra, elp);
        }
        row.addView(left);

        row.addView(gap(0, 1f));
        if (right != null) row.addView(right);
        return row;
    }

    // ── 01 最近编辑 ────────────────────────────────────────────────────────

    private View buildSection01() {
        final LinearLayout sec = new LinearLayout(getContext());
        sec.setOrientation(LinearLayout.VERTICAL);

        final Label inspect = label("检验单", sp(10.5f), A.mono, A.text);
        inspect.setOnClickListener(v -> openNegativeSheet(currentHero()));
        final Arrow ia = new Arrow(getContext(), A, A.accent, A.dp(8));
        ia.setOnClickListener(v -> openNegativeSheet(currentHero()));
        final LinearLayout right = new LinearLayout(getContext());
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.CENTER_VERTICAL);
        heroTopMeta = label("-- · 00/00", sp(10.5f), A.mono, A.text3);
        right.addView(heroTopMeta);
        final LinearLayout inspectGroup = new LinearLayout(getContext());
        inspectGroup.setOrientation(LinearLayout.HORIZONTAL);
        inspectGroup.setGravity(Gravity.CENTER_VERTICAL);
        inspectGroup.addView(inspect);
        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(A.dpi(10), A.dpi(13));
        alp.leftMargin = A.dpi(1);
        inspectGroup.addView(ia, alp);
        guideInspect = inspectGroup;
        final LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.leftMargin = A.dpi(12);
        right.addView(inspectGroup, mlp);

        final View head = sectionHead("01", "最近编辑", right);
        sec.addView(head, new LinearLayout.LayoutParams(-1, A.dpi(HEAD_DP)));
        sec.addView(vgap(HEAD_GAP_DP));

        heroStageView = buildHeroStage();
        sec.addView(heroStageView, new LinearLayout.LayoutParams(-1, A.dpi(HERO_BASE_DP)));

        sec.addView(vgap(STRIP_GAP_DP));
        sec.addView(buildStripRow(), new LinearLayout.LayoutParams(-1, A.dpi(STRIP_DP)));
        return sec;
    }

    private View buildHeroStage() {
        final LinearLayout stage = new LinearLayout(getContext());
        stage.setOrientation(LinearLayout.HORIZONTAL);

        heroPhoto = new PhotoView(getContext(), A);
        heroPhoto.setBackgroundColor(A.imgPlaceholder);
        heroPhoto.setOnClickListener(v -> {
            final Item it = currentHero();
            if (it == null) return;
            host.onOpenShared(it, new SharedSource(heroPhoto, heroPhoto.getBitmap(),
                    heroPhoto.getPaddingLeft(), 0f));
        });
        stage.addView(heroPhoto, new LinearLayout.LayoutParams(0, -1, 0.53f));

        final LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(A.dpi(16), A.dpi(1), 0, A.dpi(1));
        stage.addView(col, new LinearLayout.LayoutParams(0, -1, 0.47f));

        final View bar = new View(getContext());
        bar.setBackground(new ColorDrawable(A.accent));
        col.addView(bar, new LinearLayout.LayoutParams(A.dpi(22), A.dpi(2.5f)));

        heroNum = new SlotNumber(getContext());
        col.addView(heroNum, new LinearLayout.LayoutParams(-1, A.dpi(44)));

        col.addView(gap(0, 1f));

        final FrameLayout badgeWrap = new FrameLayout(getContext());
        heroBadge = label("SPEKTRALAB", sp(9.5f), A.monoM, A.badgeInk);
        heroBadge.setTrackingEm(0.06f);
        heroBadge.setSingleLine(true);
        heroBadge.setBackground(new ColorDrawable(A.badgeBg));
        heroBadge.setPadding(A.dpi(6), A.dpi(3), A.dpi(6), A.dpi(3));
        badgeWrap.addView(heroBadge);
        col.addView(badgeWrap, new LinearLayout.LayoutParams(-2, -2));

        heroSub = label("ENGINE", sp(9f), A.mono, A.text3);
        heroSub.setTrackingEm(0.04f);
        heroSub.setSingleLine(true);
        final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = A.dpi(4);
        col.addView(heroSub, slp);

        col.addView(gap(0, 1f));

        final LinearLayout bottom = new LinearLayout(getContext());
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.BOTTOM);

        final LinearLayout meta = new LinearLayout(getContext());
        meta.setOrientation(LinearLayout.VERTICAL);
        heroRatio = label("--", sp(9.5f), A.mono, A.text3);
        heroDate = label("--", sp(9.5f), A.mono, A.text3);
        heroDim = label("--", sp(9.5f), A.mono, A.text3);
        meta.addView(heroRatio);
        meta.addView(heroDate);
        meta.addView(heroDim);
        bottom.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

        final Label plus = label("+", sp(15f), A.mono, A.text);
        plus.setAlign(1);
        plus.setBorder(A.border, A.dp(1));
        plus.setBackground(new ColorDrawable(A.surface));
        plus.setOnClickListener(v -> openUploadPicker(currentHero()));
        bottom.addView(plus, new LinearLayout.LayoutParams(A.dpi(28), A.dpi(28)));

        col.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        return stage;
    }

    private View buildStripRow() {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, 0);

        strip = new Strip(getContext());
        row.addView(strip, new LinearLayout.LayoutParams(0, A.dpi(44), 1f));

        final LinearLayout right = new LinearLayout(getContext());
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        heroSwatches = new Swatches(getContext(), A);
        right.addView(heroSwatches, new LinearLayout.LayoutParams(A.dpi(64), A.dpi(4.5f)));

        final LinearLayout dark = new LinearLayout(getContext());
        dark.setOrientation(LinearLayout.HORIZONTAL);
        dark.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        final Label d = label("DARKROOM", sp(9.5f), A.monoM, A.text);
        d.setTrackingEm(0.05f);
        d.setOnClickListener(v -> {
            final Item it = currentHero();
            if (it != null) host.onOpen(it);
        });
        dark.addView(d);
        final Arrow da = new Arrow(getContext(), A, A.accent, A.dp(8));
        da.setOnClickListener(v -> {
            final Item it = currentHero();
            if (it != null) host.onOpen(it);
        });
        dark.addView(da, new LinearLayout.LayoutParams(A.dpi(10), A.dpi(13)));
        final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.topMargin = A.dpi(5);
        right.addView(dark, dlp);

        row.addView(right, new LinearLayout.LayoutParams(A.dpi(70), -2));
        return row;
    }

    private Item currentHero() {
        return hero >= 0 && hero < edits.size() ? edits.get(hero) : null;
    }

    private void selectHero(int index) {
        if (index < 0 || index >= edits.size() || index == hero) return;
        final int old = hero;
        hero = index;
        final Item it = edits.get(index);
        if (heroNum != null) heroNum.roll(index);
        if (strip != null) strip.select(index);
        if (heroPhoto != null) {
            heroPhoto.animate().cancel();
            heroPhoto.setAlpha(0.55f);
            heroPhoto.setScaleX(1.02f);
            heroPhoto.setScaleY(1.02f);
            heroPhoto.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(220).setInterpolator(Archive.EASE).start();
            bind(heroPhoto, it, A.dpi(320));
        }
        updateHeroMeta(it);
        // The filmstrip's own thumbs refresh their activity tint.
        for (int i = 0; i < heroThumbs.size(); ++i) {
            heroThumbs.get(i).setAlpha(i == index ? 1f : 0.6f);
        }
        heroSwatches.setColors(swatchesFor(it), true);
    }

    private void updateHeroMeta(Item it) {
        if (heroPhoto != null) {
            if (it == null) heroPhoto.setBitmap(null);
            else bind(heroPhoto, it, 760);
        }
        if (it == null) {
            heroTopMeta.setText("-- · 00/00");
            heroBadge.setText("NO FRAME");
            heroSub.setText("IMPORT A NEGATIVE TO BEGIN");
            heroRatio.setText("--");
            heroDate.setText("--");
            heroDim.setText("--");
            heroNum.setNumber(0);
            heroSwatches.setColors(new int[]{A.hairline, A.hairline, A.hairline, A.hairline}, false);
            return;
        }
        ensureSize(it);
        heroTopMeta.setText(ratioOf(it) + " · "
                + Archive.pad2(hero + 1) + "/" + Archive.pad2(Math.max(1, edits.size())));
        heroBadge.setText(badgeFor(it));
        heroSub.setText(subtitleForHero(it));
        heroRatio.setText(ratioOf(it));
        heroDate.setText(Archive.dayOf(it.added));
        heroDim.setText(dimOf(it));
        heroNum.setNumber(hero);
        heroSwatches.setColors(swatchesFor(it), false);
    }

    private int w(Item it) {
        if (it.width > 0) return it.width;
        if (it.ratioW > 0 && it.ratioH > 0) return Math.round(1000f * it.ratioW / it.ratioH);
        return 0;
    }

    private int h(Item it) {
        if (it.height > 0) return it.height;
        if (it.ratioW > 0 && it.ratioH > 0) return 1000;
        return 0;
    }

    private int[] swatchesFor(Item it) {
        if (it == null) return new int[]{A.hairline, A.hairline, A.hairline, A.hairline};
        return Archive.swatchesFor(it.filmId.isEmpty() ? it.film : it.filmId,
                Archive.looksMono(it.filmId, it.film));
    }

    // ── 02 按胶卷 ──────────────────────────────────────────────────────────

    private View buildSection02() {
        final LinearLayout sec = new LinearLayout(getContext());
        sec.setOrientation(LinearLayout.VERTICAL);

        sleeveCount = label("0 卷", sp(10.5f), A.mono, A.text3);
        final View head = sectionHead("02", "按胶卷分类", archiveLink());
        sec.addView(head, new LinearLayout.LayoutParams(-1, A.dpi(HEAD_DP)));
        sec.addView(vgap(HEAD_GAP_DP));

        sleeveTrack = new LinearLayout(getContext());
        sleeveTrack.setOrientation(LinearLayout.HORIZONTAL);
        sec.addView(rowOf(sleeveTrack), new LinearLayout.LayoutParams(-1, A.dpi(SLEEVE_DP)));
        fillSleeves();
        return sec;
    }

    private void fillSleeves() {
        if (sleeveTrack == null) return;
        sleeveTrack.removeAllViews();
        // **02 is the wall of prints, not the strip of negatives.**
        // It used to group the *frames* -- pictures that may no longer exist and
        // whose only image is a 300 px thumbnail. The app's own exports are
        // real files it wrote itself: sharp, always readable, and they carry the
        // film they were made with (2026-12-08).
        final Map<String, List<Item>> byFilm = groupedRolls();
        sleeveCount.setText(byFilm.size() + " 卷");
        int i = 0;
        for (Map.Entry<String, List<Item>> e : byFilm.entrySet()) {
            final SleeveCard card = new SleeveCard(getContext(), e.getValue(), i);
            card.setOnClickListener(v -> openArchive(e.getKey()));
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(A.dpi(232), A.dpi(82));
            if (i > 0) lp.leftMargin = A.dpi(10);
            sleeveTrack.addView(card, lp);
            ++i;
        }
        if (!byFilm.isEmpty()) {
            final LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(A.dpi(132), A.dpi(82));
            lp.leftMargin = A.dpi(10);
            sleeveTrack.addView(new ArchiveEntryCard(getContext(), byFilm.size()), lp);
        }
        if (byFilm.isEmpty()) {
            final Label empty = label("导入一张底片，胶卷档案会自己排起来", sp(10.5f), A.han, A.text3);
            empty.setPadding(A.dpi(2), A.dpi(30), 0, 0);
            sleeveTrack.addView(empty, new LinearLayout.LayoutParams(-2, A.dpi(82)));
        }
    }

    // ── 02 胶卷档案库 (the vault behind the strip) ─────────────────────────

    /** One group per roll: the same grouping the sleeve strip draws. */
    private Map<String, List<Item>> groupedRolls() {
        final List<Item> source = exports.isEmpty() ? edits : exports;
        final Map<String, List<Item>> byFilm = new LinkedHashMap<>();
        for (Item it : source) {
            final String key = canonicalRollName(titleFor(it));
            byFilm.computeIfAbsent(key, k -> new ArrayList<>()).add(it);
        }
        return byFilm;
    }

    /** The header's `N 卷 · 全部 ↗`; the entry cards carry the same destination. */
    private View archiveLink() {
        final LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(sleeveCount);
        final Label dot = label(" · ", sp(10.5f), A.mono, A.text3);
        row.addView(dot);
        final Label all = label("全部", sp(11f), A.monoM, A.accent);
        row.addView(all);
        final Arrow ar = new Arrow(getContext(), A, A.accent, A.dp(8));
        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(A.dpi(10), A.dpi(13));
        alp.leftMargin = A.dpi(1);
        row.addView(ar, alp);
        row.setOnClickListener(v -> openArchive());
        return row;
    }

    private void openArchive() { openArchive(null); }

    /**
     * Push 02 胶卷档案库 over the album. The album keeps its place (moved a
     * quarter to the left and dimmed), which is the same grammar as the corner
     * transitions. A roll key opens that roll's contact sheet directly.
     */
    private void openArchive(String rollKey) {
        if (archive == null) {
            archive = new FilmArchive(getContext(), A, new FilmArchive.Host() {
                @Override public List<FilmArchive.Roll> rolls() { return buildRolls(); }

                @Override public void load(Item it, int px, FilmArchive.Ready cb) {
                    Library.this.load(it, px, cb::done);
                }

                @Override public void bounds(Item it, FilmArchive.Size cb) {
                    boundsOf(it, cb);
                }

                @Override public void openFrame(Item it) { host.onOpen(it); }

                @Override public void deleteItems(List<Item> items, Runnable done) {
                    deleteItemsNow(items, done);
                }

                @Override public void inspectRoll(FilmArchive.Roll roll, int index) {
                    final String fid = roll.filmId.isEmpty() ? roll.name : roll.filmId;
                    openTable(roll.key, fid, roll.frames, Math.max(0, index));
                }

                @Override public void toast(String message) { Library.this.toast(message); }

                @Override public void exitArchive() { closeArchive(); }
            });
            addView(archive, new FrameLayout.LayoutParams(-1, -1));
        }
        archive.open();
        if (page != null) {
            page.animate().translationX(-getWidth() * 0.28f).alpha(0.38f)
                    .setDuration(300).setInterpolator(Archive.EASE).start();
        }
        if (rollKey != null) {
            for (FilmArchive.Roll r : archive.currentRolls()) {
                if (r.key.equals(rollKey)) { archive.showRoll(r, true); break; }
            }
        }
    }

    /** Read a frame's pixel box from its header, off the main thread. */
    private void boundsOf(final Item it, final FilmArchive.Size cb) {
        submit(() -> {
            int w = 0, h = 0;
            try {
                final BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                final java.io.InputStream in =
                        getContext().getContentResolver().openInputStream(pictureOf(it));
                if (in != null) {
                    try { BitmapFactory.decodeStream(in, null, o); } finally { in.close(); }
                }
                w = o.outWidth;
                h = o.outHeight;
            } catch (Throwable t) {
                DebugSink.text("library", "bounds: " + t);
            }
            final int fw = w, fh = h;
            main.post(() -> cb.done(fw, fh));
        });
    }

    private void closeArchive() {
        if (archive == null) return;
        if (page != null) {
            page.animate().translationX(0f).alpha(1f)
                    .setDuration(300).setInterpolator(Archive.EASE).start();
        }
        final FilmArchive closing = archive;
        closing.close(() -> {
            if (archive == closing) {
                removeView(closing);
                archive = null;
            }
        });
    }

    /** Presenting the album: no transition, just drop the layer. */
    private void closeArchiveNow() {
        if (archive == null) return;
        removeView(archive);
        archive = null;
        if (page != null) {
            page.setTranslationX(0f);
            page.setAlpha(1f);
        }
    }

    private List<FilmArchive.Roll> buildRolls() {
        final Map<String, List<Item>> byFilm = groupedRolls();
        final List<FilmArchive.Roll> out = new ArrayList<>();
        for (Map.Entry<String, List<Item>> e : byFilm.entrySet()) {
            final List<Item> frames = e.getValue();
            if (frames.isEmpty()) continue;
            // A regrouped roll can start with an 未标注 item; take the film
            // identity from any member that still knows it.
            String filmId = "";
            String filmName = "";
            for (Item f : frames) {
                if (filmId.isEmpty() && !f.filmId.isEmpty()) filmId = f.filmId;
                if (filmName.isEmpty() && !f.film.isEmpty()) filmName = f.film;
            }
            if (filmId.isEmpty()) filmId = filmName;
            long added = 0;
            for (Item f : frames) added = Math.max(added, f.added);
            final String name = e.getKey().isEmpty() ? "未标注" : e.getKey();
            out.add(new FilmArchive.Roll(e.getKey(), name, filmId,
                    FilmArchive.brandOf(name, filmId),
                    FilmArchive.categoryOf(filmId, name),
                    FilmArchive.isoOf(filmId),
                    Archive.dayOf(added), added,
                    Archive.filmColor(filmId.isEmpty() ? name : filmId), frames));
        }
        out.sort((a, b) -> Long.compare(b.added, a.added));
        for (int i = 0; i < out.size(); ++i) {
            out.get(i).code = String.format(Locale.US, "R-%02d", i + 1);
        }
        return out;
    }

    // ── 03 配方 ────────────────────────────────────────────────────────────

    private View buildSection03() {
        final LinearLayout sec = new LinearLayout(getContext());
        sec.setOrientation(LinearLayout.VERTICAL);

        final LinearLayout right = new LinearLayout(getContext());
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.CENTER_VERTICAL);
        final Label submit = label("上传", sp(11f), A.mono, A.text2);
        submit.setOnClickListener(v -> openUploadPicker(currentHero()));
        final Arrow sa = new Arrow(getContext(), A, A.text2, A.dp(8));
        sa.setOnClickListener(v -> openUploadPicker(currentHero()));
        final LinearLayout uploadGroup = new LinearLayout(getContext());
        uploadGroup.setOrientation(LinearLayout.HORIZONTAL);
        uploadGroup.setGravity(Gravity.CENTER_VERTICAL);
        uploadGroup.addView(submit);
        uploadGroup.addView(sa, new LinearLayout.LayoutParams(A.dpi(10), A.dpi(13)));
        guideUpload = uploadGroup;
        right.addView(uploadGroup);
        final Label all = label("全部", sp(11f), A.monoM, A.accent);
        all.setOnClickListener(v -> openIndex());
        final LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(-2, -2);
        allLp.leftMargin = A.dpi(12);
        right.addView(all, allLp);
        final Arrow aa = new Arrow(getContext(), A, A.accent, A.dp(8));
        aa.setOnClickListener(v -> openIndex());
        right.addView(aa, new LinearLayout.LayoutParams(A.dpi(10), A.dpi(13)));

        recipeCount = label("", sp(10f), A.mono, A.text3);
        recipeCount.setText(String.valueOf(workshopCount()));
        final View head = sectionHead("03", "创意工坊", recipeCount, right);
        sec.addView(head, new LinearLayout.LayoutParams(-1, A.dpi(HEAD_DP)));
        sec.addView(vgap(HEAD_GAP_DP));

        recipeTrack = new LinearLayout(getContext());
        recipeTrack.setOrientation(LinearLayout.HORIZONTAL);
        sec.addView(rowOf(recipeTrack, false), new LinearLayout.LayoutParams(-1, -2));
        fillRecipes();
        return sec;
    }

    private void fillRecipes() {
        if (recipeTrack == null) return;
        recipeTrack.removeAllViews();
        // **The same rows the workshop shows.** `shelf` also carries the twelve
        // recipes that ship inside the APK; they belong to nobody, so the strip
        // on the album must not be the one place they still appear.
        final List<Recipe> shown = workshopRows();
        final int n = Math.min(6, shown.size());
        for (int i = 0; i < n; ++i) {
            final Recipe r = shown.get(i);
            final Item bound = sampleOf(r);
            final RecipeCard card = new RecipeCard(getContext(), r, bound != null ? bound : heroSample(i));
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(A.dpi(216), -2);
            if (i > 0) lp.leftMargin = A.dpi(10);
            recipeTrack.addView(card, lp);
        }
        if (n == 0) {
            final Label empty = label("创意工坊还是空的", sp(10.5f), A.han, A.text3);
            empty.setPadding(A.dpi(2), A.dpi(20), 0, A.dpi(20));
            recipeTrack.addView(empty);
        }
        applyRhythm();
    }

    /**
     * The frame the preset was made from, when this install still has it.
     *
     * <p>Nil for a row filed before the URI was recorded, or one whose frame has
     * since left the strip -- the caller falls back to the positional borrow.
     */
    private Item sampleOf(Recipe r) {
        if (r == null || r.sampleUri == null || r.sampleUri.isEmpty()) return null;
        for (Item it : edits) {
            if (it != null && it.uri != null && r.sampleUri.equals(it.uri.toString())) return it;
        }
        return null;
    }

    /** Recipe covers are the six most recent frames, one per card. */
    private Item heroSample(int i) {
        if (edits.isEmpty()) return null;
        return edits.get(i % edits.size());
    }

    // ── rows, labels and other primitives ─────────────────────────────────

    /**
     * The scroller stand-in used by off-device layout runs. It must measure the
     * way ScrollView/HorizontalScrollView do (child dimension UNSPECIFIED),
     * otherwise a wrap-content child is clamped to the viewport and the probe
     * reports a clipping that cannot happen on a device.
     */
    /** FrameLayout that measures its one child with an unbounded height. */
    private static final class Unbounded extends FrameLayout {
        Unbounded(Context c) { super(c); }

        @Override protected void measureChildWithMargins(View child, int pw, int wUsed, int ph, int hUsed) {
            final MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            final int cw = getChildMeasureSpec(pw,
                    getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin + wUsed,
                    lp.width);
            child.measure(cw, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
    }

    private final class Clipper extends FrameLayout {
        private final boolean horizontal;

        Clipper(Context c, boolean horizontal) {
            super(c);
            this.horizontal = horizontal;
        }

        @Override protected void measureChildWithMargins(View child, int parentW,
                int widthUsed, int parentH, int heightUsed) {
            final ViewGroup.LayoutParams lp = child.getLayoutParams();
            final int w = horizontal
                    ? MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(parentW)
                            - getPaddingLeft() - getPaddingRight() - widthUsed), MeasureSpec.UNSPECIFIED)
                    : getChildMeasureSpec(parentW, getPaddingLeft() + getPaddingRight() + widthUsed, lp.width);
            final int h = horizontal
                    ? getChildMeasureSpec(parentH, getPaddingTop() + getPaddingBottom() + heightUsed, lp.height)
                    : MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(parentH)
                            - getPaddingTop() - getPaddingBottom() - heightUsed), MeasureSpec.UNSPECIFIED);
            child.measure(w, h);
        }

        @Override protected void measureChild(View child, int parentW, int parentH) {
            final ViewGroup.LayoutParams lp = child.getLayoutParams();
            final int w = horizontal
                    ? MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(parentW)
                            - getPaddingLeft() - getPaddingRight()), MeasureSpec.UNSPECIFIED)
                    : getChildMeasureSpec(parentW, getPaddingLeft() + getPaddingRight(), lp.width);
            final int h = horizontal
                    ? getChildMeasureSpec(parentH, getPaddingTop() + getPaddingBottom(), lp.height)
                    : MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(parentH)
                            - getPaddingTop() - getPaddingBottom()), MeasureSpec.UNSPECIFIED);
            child.measure(w, h);
        }
    }

    private View rowOf(View content) { return rowOf(content, true); }

    private View rowOf(View content, boolean fillHeight) {
        final int ch = fillHeight ? -1 : -2;
        if (scrollable) {
            final HorizontalScrollView h = new HorizontalScrollView(getContext());
            h.setHorizontalScrollBarEnabled(false);
            h.setOverScrollMode(View.OVER_SCROLL_NEVER);
            h.setClipToPadding(false);
            h.addView(content, new FrameLayout.LayoutParams(-2, ch));
            return h;
        }
        final Clipper clip = new Clipper(getContext(), true);
        clip.setClipChildren(true);
        clip.addView(content, new FrameLayout.LayoutParams(-2, ch));
        return clip;
    }

    private View columnOf(View content) {
        if (scrollable) {
            final ScrollView s = new ScrollView(getContext());
            s.setVerticalScrollBarEnabled(false);
            s.setOverScrollMode(View.OVER_SCROLL_NEVER);
            s.setClipToPadding(false);
            s.addView(content, new FrameLayout.LayoutParams(-1, -2));
            return s;
        }
        final Clipper clip = new Clipper(getContext(), false);
        clip.setClipChildren(true);
        clip.addView(content, new FrameLayout.LayoutParams(-1, -2));
        return clip;
    }

    private View vgap(float dp) {
        final View v = new View(getContext());
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, A.dpi(dp)));
        return v;
    }

    private View gap(int sizeDp, float weight) {
        final View v = new View(getContext());
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                sizeDp <= 0 ? 0 : A.dpi(sizeDp), sizeDp <= 0 ? 0 : A.dpi(sizeDp));
        if (weight > 0) lp.weight = weight;
        v.setLayoutParams(lp);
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

    // Probe hooks for the roll-grouping override (never called by the product).
    String probeTitle(Item it) { return titleFor(it); }
    boolean probeRegroup(List<Item> items, String name) { return applyRollGroup(items, name); }
    List<Item> probeGrouped(String key) {
        final Map<String, List<Item>> m = groupedRolls();
        final List<Item> v = m.get(key);
        return v == null ? new ArrayList<Item>() : v;
    }
    void probeForgetGroups(List<Item> items) { forgetRollGroups(items); }
    int probeRollGroupCount() { ensureRollGroups(); return rollGroups.size(); }
    void probeRollActions(List<Item> items) { showRollActions(items); }
    void probeDeleteItems(List<Item> items, Runnable done) { deleteItemsNow(items, done); }

    // ── bitmap pipeline ───────────────────────────────────────────────────

    private interface Ready { void done(Bitmap b); }

    private static String keyOf(Uri u) { return u == null ? "" : u.toString(); }

    /** The file a row is drawn from: its developed JPEG when there is one. */
    private static Uri pictureOf(Item it) {
        return it.picture != null ? it.picture : it.uri;
    }

    private void bind(final PhotoView pv, final Item it, final int px) {
        final Uri draw = pictureOf(it);
        final String key = keyOf(draw) + "|" + px;
        pv.setTag(key);
        final Bitmap hit = cache.get(key);
        if (hit != null) { pv.setBitmap(hit); return; }
        pv.setBitmap(null);
        pv.setLoading(true);
        submit(() -> {
            Bitmap b = decode(draw, px);
            // The original file, not the print: a print's box is its own.
            if (b != null && draw.equals(it.uri)) b = orientToSample(b, it, draw);
            if (b == null) b = scaleFallback(it.fallback, px);
            final Bitmap fb = b;
            main.post(() -> {
                if (!key.equals(pv.getTag())) return;
                pv.setLoading(false);
                if (fb == null) { pv.setFailed(true); return; }
                cache.put(key, fb);
                pv.setBitmap(fb);
            });
        });
    }

    private void load(final Item it, final int px, final Ready ready) {
        load(pictureOf(it), it, px, ready);
    }

    /** **One named file, not "whatever pictureOf says".** The compare plate
     *  needs the frame* and the print* in the same sheet; a single entry point
     *  could only ever hand back one of them. */
    private void load(final Uri draw, final Item it, final int px, final Ready ready) {
        if (draw == null) { ready.done(null); return; }
        final String key = keyOf(draw) + "|" + px;
        final Bitmap hit = cache.get(key);
        if (hit != null) { ready.done(hit); return; }
        submit(() -> {
            Bitmap b = decode(draw, px);
            if (b != null && it != null && draw.equals(it.uri)) b = orientToSample(b, it, draw);
            if (b == null && it != null) b = scaleFallback(it.fallback, px);
            if (b != null) cache.put(key, b);
            final Bitmap out = b;
            main.post(() -> ready.done(out));
        });
    }

    private void submit(Runnable r) {
        try {
            if (io == null || io.isShutdown()) io = newPool();
            io.execute(r);
        } catch (Throwable t) {
            DebugSink.text("library", "submit: " + t);
        }
    }

    /**
     * A copy of the frame's saved thumbnail at the size the page asked for.
     *
     * <p>**Never the frame's own bitmap.** `thumb` is replaced and recycled by
     * the strip; handing it to a view or to the LRU cache would leave a recycled
     * bitmap in one of them, which is the `createScaledBitmap` trap with a
     * different entry point.
     */
    private static Bitmap scaleFallback(Bitmap src, int px) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0) return null;
        try {
            final int w = src.getWidth(), h = src.getHeight();
            final float k = Math.min(1f, px / (float) Math.max(w, h));
            if (k >= 1f) return src.copy(Bitmap.Config.ARGB_8888, false);
            return Bitmap.createScaledBitmap(src,
                    Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), true);
        } catch (Throwable t) {
            DebugSink.text("library", "fallback: " + t);
            return null;
        }
    }

    private Bitmap decode(Uri uri, int px) {
        if (uri == null) return null;
        // **A provider's thumbnail is not a promise about orientation.**
        // `ContentResolver.loadThumbnail` rotates only when the provider's own
        // thumbnail did: MediaProvider does, a SAF DocumentsProvider does not.
        // A portrait picked through the file manager therefore came back lying
        // on its side on the card and the compare sheet while the canvas --
        // which the engine draws -- was upright. Read the tag first; when it
        // says the pixels are turned, decode them here and turn them once.
        final int orientation = orientationOf(uri);
        final boolean turned = orientation != android.media.ExifInterface.ORIENTATION_NORMAL
                && orientation != android.media.ExifInterface.ORIENTATION_UNDEFINED;
        if (!turned && android.os.Build.VERSION.SDK_INT >= 29
                && "content".equals(uri.getScheme())) {
            try {
                return getContext().getContentResolver().loadThumbnail(
                        uri, new android.util.Size(px, px), null);
            } catch (Throwable t) {
                DebugSink.text("library", "thumb " + uri + ": " + t);
            }
        }
        try {
            final BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            java.io.InputStream in = getContext().getContentResolver().openInputStream(uri);
            if (in != null) {
                try { BitmapFactory.decodeStream(in, null, probe); } finally { in.close(); }
            }
            if (probe.outWidth > 0 && probe.outHeight > 0) {
                int sample = 1;
                final int longEdge = Math.max(probe.outWidth, probe.outHeight);
                while (longEdge / (sample * 2) >= px) sample *= 2;
                final BitmapFactory.Options opt = new BitmapFactory.Options();
                opt.inSampleSize = sample;
                opt.inPreferredConfig = Bitmap.Config.RGB_565;
                in = getContext().getContentResolver().openInputStream(uri);
                if (in != null) {
                    try {
                        final Bitmap b = BitmapFactory.decodeStream(in, null, opt);
                        // **The one branch that never applies a tag.** We only
                        // land here when the file has an orientation tag (a
                        // provider's thumbnail cannot be trusted to have turned
                        // it) or when that thumbnail failed; either way the raw
                        // pixels come back unrotated here, so turn them once.
                        if (b != null) return uprightByExif(b, orientation);
                    } finally { in.close(); }
                }
            }
        } catch (Throwable t) {
            DebugSink.text("library", "decode " + uri + ": " + t);
        }
        return decodeViaImageDecoder(uri, px);
    }

    /** **The tag, read once per URI.** Both decoders and the sheet ask for it. */
    private final java.util.concurrent.ConcurrentHashMap<String, Integer> exifCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    private int orientationOf(Uri uri) {
        if (uri == null) return android.media.ExifInterface.ORIENTATION_NORMAL;
        final String k = keyOf(uri);
        final Integer hit = exifCache.get(k);
        if (hit != null) return hit;
        int o = android.media.ExifInterface.ORIENTATION_NORMAL;
        try {
            java.io.InputStream in = getContext().getContentResolver().openInputStream(uri);
            if (in != null) {
                try {
                    o = new android.media.ExifInterface(in).getAttributeInt(
                            android.media.ExifInterface.TAG_ORIENTATION,
                            android.media.ExifInterface.ORIENTATION_NORMAL);
                } finally { in.close(); }
            }
        } catch (Throwable t) {
            DebugSink.text("library", "exif " + uri + ": " + t);
        }
        exifCache.put(k, o);
        return o;
    }

    /** Applies EXIF orientation to a raw BitmapFactory result and recycles it. */
    private Bitmap uprightByExif(Bitmap b, Uri uri) {
        return b == null ? null : uprightByExif(b, orientationOf(uri));
    }

    /** All eight EXIF cases, mirror included: a FLIP tag must not be ignored. */
    private Bitmap uprightByExif(Bitmap b, int o) {
        if (b == null || o == android.media.ExifInterface.ORIENTATION_NORMAL
                || o == android.media.ExifInterface.ORIENTATION_UNDEFINED) return b;
        try {
            final android.graphics.Matrix m = new android.graphics.Matrix();
            switch (o) {
                case android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    m.postScale(-1f, 1f); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_180:
                    m.postRotate(180f); break;
                case android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    m.postScale(1f, -1f); break;
                case android.media.ExifInterface.ORIENTATION_TRANSPOSE:
                    m.postRotate(90f); m.postScale(-1f, 1f); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_90:
                    m.postRotate(90f); break;
                case android.media.ExifInterface.ORIENTATION_TRANSVERSE:
                    m.postRotate(270f); m.postScale(-1f, 1f); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_270:
                    m.postRotate(270f); break;
                default: return b;
            }
            final Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) { b.recycle(); return r; }
        } catch (Throwable t) {
            DebugSink.text("library", "rotate " + o + ": " + t);
        }
        return b;
    }

    /**
     * **The last word on which way up a picture is.**
     *
     * <p>`Item.ratioW/ratioH` is the frame's own chip, cut from the canvas and
     * therefore upright. When a decoded bitmap's ratio is the <em>reciprocal</em>
     * of that, the pixels arrived unrotated -- an EXIF tag a provider hid, or a
     * cached JPEG that lost it -- and one quarter turn puts it right. Only ever
     * consulted when the file itself has no orientation tag; a photograph with
     * a real tag has already been turned once by {@link #uprightByExif}.
     */
    private Bitmap orientToSample(Bitmap b, Item it, Uri uri) {
        if (b == null || it == null) return b;
        // 0 is UNDEFINED, not "a turn": a file with no tag at all is exactly
        // the case this net exists for, so it must fall through, not return.
        final int o = orientationOf(uri);
        if (o != android.media.ExifInterface.ORIENTATION_NORMAL
                && o != android.media.ExifInterface.ORIENTATION_UNDEFINED) return b;
        final float want = it.ratioW > 0 && it.ratioH > 0
                ? it.ratioW / (float) it.ratioH
                : it.width > 0 && it.height > 0 ? it.width / (float) it.height : 0f;
        if (want <= 0f) return b;
        final float got = b.getWidth() / (float) b.getHeight();
        final float tol = 0.06f * Math.max(1f, want);
        if (Math.abs(got - want) <= tol) return b;
        if (Math.abs(1f / got - want) > tol) return b;
        try {
            final android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(90f);
            final Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) {
                DebugSink.text("library", "ratio turn " + it.name + " "
                        + b.getWidth() + "x" + b.getHeight());
                b.recycle();
                return r;
            }
        } catch (Throwable t) {
            DebugSink.text("library", "ratio turn: " + t);
        }
        return b;
    }

    /** Offscreen probe: the EXIF rotation alone, on an already-decoded bitmap. */
    Bitmap probeUpright(Bitmap b, Uri uri) { return uprightByExif(b, uri); }

    /** Offscreen probe: the whole decoder, exactly as a card or the sheet gets it. */
    Bitmap probeDecode(Uri uri, int px) { return decode(uri, px); }

    /** Offscreen probe: the ratio safety net, on an already-decoded bitmap. */
    Bitmap probeOriented(Bitmap b, Item it) { return orientToSample(b, it, it.uri); }

    /**
     * The third decoder, because the first two fail on real files: a 170 MB
     * export or a 10-bit HEIF is refused by loadThumbnail and reads no bounds
     * through BitmapFactory, yet decodes fine through ImageDecoder.
     */
    private Bitmap decodeViaImageDecoder(Uri uri, int px) {
        if (android.os.Build.VERSION.SDK_INT < 28) return null;
        try {
            final android.graphics.ImageDecoder.Source src;
            if ("content".equals(uri.getScheme())) {
                src = android.graphics.ImageDecoder.createSource(
                        getContext().getContentResolver(), uri);
            } else {
                final String path = uri.getPath();
                if (path == null) return null;
                src = android.graphics.ImageDecoder.createSource(new java.io.File(path));
            }
            final int target = Math.max(1, px);
            return android.graphics.ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                final int w = info.getSize().getWidth();
                final int h = info.getSize().getHeight();
                int sample = 1;
                while (Math.max(w, h) / sample > target * 2 && sample < 64) sample *= 2;
                decoder.setTargetSampleSize(sample);
                decoder.setMutableRequired(false);
            });
        } catch (Throwable t) {
            DebugSink.text("library", "imagedecoder " + uri + ": " + t);
            return null;
        }
    }

    /** A single line from the host: the album's own toast plate. */
    public void note(String message) { toast(message); }

    private void toast(String message) {
        if (toast == null) return;
        toast.show(message);
    }

    /** Off-device only: show a toast settled, and report its z-order. */
    void probeToastNow(String message) {
        if (toast == null) return;
        toast.show(message);
        toast.setAlpha(1f);
        toast.setTranslationY(0f);
        toast.invalidate();
    }

    int[] probeToastState() {
        if (toast == null) return null;
        return new int[]{indexOfChild(toast), getChildCount(), toast.getVisibility()};
    }

    // ── half-sheets ───────────────────────────────────────────────────────

    private final class Sheet extends FrameLayout {

        final View scrim;
        final LinearLayout panel;
        final LinearLayout header;
        final LinearLayout content;
        final LinearLayout footer;
        boolean open;
        /** The height show() settled on; the IME shrinks and lifts from here. */
        private int capHeight;
        private int imeNow;
        private android.widget.ScrollView bodyScroll;
        private float downY;
        private long downMs;
        private android.view.VelocityTracker vt;

        Sheet(Context c) {
            super(c);
            scrim = new View(c);
            scrim.setBackground(new ColorDrawable(A.backdrop));
            scrim.setAlpha(0f);
            scrim.setOnClickListener(v -> close(true));
            addView(scrim, new FrameLayout.LayoutParams(-1, -1));

            panel = new LinearLayout(c);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackground(new ColorDrawable(A.surface));
            // **A sheet is a fixed stage, not a wrap.** Weighted children in a
            // WRAP_CONTENT LinearLayout measure to zero height (the scroll body
            // collapsed and the panel vanished), so the panel is pinned to 92%
            // of whatever height the archive actually has.
            addView(panel, new FrameLayout.LayoutParams(-1, 0, Gravity.BOTTOM));

            final View top = new View(c);
            top.setBackground(new ColorDrawable(A.sheetTop));
            panel.addView(top, new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));

            header = new LinearLayout(c);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(A.dpi(20), 0, A.dpi(12), 0);
            panel.addView(header, new LinearLayout.LayoutParams(-1, A.dpi(52)));

            content = new LinearLayout(c);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(A.dpi(20), 0, A.dpi(20), A.dpi(20));
            final FrameLayout contentHost = new FrameLayout(c);
            final View body = columnOf(content);
            if (body instanceof android.widget.ScrollView) {
                bodyScroll = (android.widget.ScrollView) body;
            }
            contentHost.addView(body, new FrameLayout.LayoutParams(-1, -1));
            panel.addView(contentHost, new LinearLayout.LayoutParams(-1, 0, 1f));

            footer = new LinearLayout(c);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.setPadding(A.dpi(20), A.dpi(14), A.dpi(20), A.dpi(18));
            footer.setBackground(new ColorDrawable(dark ? 0xFF16161A : 0xFFFCFCFA));
            panel.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        }

        void header(String spec, int accentColor) {
            final Label s = label(spec, sp(10.5f), A.mono, accentColor);
            s.setTrackingEm(0.06f);
            s.setSingleLine(true);
            s.setPadding(0, A.dpi(10), A.dpi(10), A.dpi(10));
            // **The drag handle is the title, not the whole bar.** A touch
            // listener on the header consumed ACTION_DOWN before the × ever
            // saw it, so the close button did nothing.
            s.setOnTouchListener((v, e) -> drag(e));
            header.addView(s, new LinearLayout.LayoutParams(0, -2, 1f));
            final Label x = label("×", sp(16f), A.mono, A.text2);
            x.setAlign(1);
            x.setOnClickListener(v -> close(true));
            header.addView(x, new LinearLayout.LayoutParams(A.dpi(34), A.dpi(34)));
        }

        private boolean drag(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = e.getRawY();
                    downMs = android.os.SystemClock.uptimeMillis();
                    panel.animate().cancel();
                    if (vt != null) vt.recycle();
                    vt = android.view.VelocityTracker.obtain();
                    vt.addMovement(e);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (vt != null) vt.addMovement(e);
                    final float dy = Math.max(0f, e.getRawY() - downY);
                    panel.setTranslationY(dy * (dy > panel.getHeight() * 0.5f ? 0.55f : 0.9f));
                    scrim.setAlpha(Math.max(0f, 1f - dy / Math.max(1f, panel.getHeight())));
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float vy = 0f;
                    if (vt != null) { vt.addMovement(e); vy = vt.getYVelocity(); vt.recycle(); vt = null; }
                    final float dy = Math.max(0f, e.getRawY() - downY);
                    final long held = android.os.SystemClock.uptimeMillis() - downMs;
                    if (dy > panel.getHeight() * 0.28f || (vy > 1100f && held > 60)) {
                        close(true);
                    } else {
                        panel.animate().translationY(0f).setDuration(280)
                                .setInterpolator(Archive.SPRING).start();
                        scrim.animate().alpha(1f).setDuration(220).start();
                    }
                    return true;
                }
            }
            return false;
        }

        boolean isOpen() { return open; }

        void show() {
            if (getParent() == null) Library.this.addView(Sheet.this,
                    new FrameLayout.LayoutParams(-1, -1));
            int host = Library.this.getHeight();
            if (host <= 0) host = getResources().getDisplayMetrics().heightPixels;
            if (host <= 0) host = Math.round(800f * A.density);
            int hostW = Library.this.getWidth();
            if (hostW <= 0) hostW = Math.round(393f * A.density);
            final int full = Math.round(host * 0.88f);
            int want = 0;
            try {
                final int wSpec = MeasureSpec.makeMeasureSpec(hostW, MeasureSpec.EXACTLY);
                header.measure(wSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                footer.measure(wSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                content.measure(MeasureSpec.makeMeasureSpec(hostW - A.dpi(40), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                want = header.getMeasuredHeight() + footer.getMeasuredHeight()
                        + content.getMeasuredHeight() + Math.max(1, A.dpi(1)) + A.dpi(8);
            } catch (Throwable t) {
                DebugSink.text("library", "sheet measure: " + t);
            }
            final ViewGroup.LayoutParams lp = panel.getLayoutParams();
            lp.height = want > 0 ? Math.min(want, full) : full;
            panel.setLayoutParams(lp);
            final int cap = lp.height;
            capHeight = cap;
            open = true;
            setVisibility(View.VISIBLE);
            panel.post(() -> {
                // The IME may already be up (a sheet opened from a focused
                // field); ask for the insets once the view is attached.
                requestApplyInsets();
                panel.setTranslationY(panel.getHeight());
                panel.animate().translationY(0f).setDuration(320)
                        .setInterpolator(Archive.EASE).start();
                scrim.animate().alpha(1f).setDuration(220).start();
            });
        }

        void close(boolean animate) {
            if (!open) return;
            open = false;
            panel.animate().cancel();
            if (!animate) {
                setVisibility(View.GONE);
                if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
                return;
            }
            panel.animate().translationY(panel.getHeight()).setDuration(260)
                    .setInterpolator(Archive.EASE).start();
            scrim.animate().alpha(0f).setDuration(200).start();
            postDelayed(() -> {
                setVisibility(View.GONE);
                if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
            }, 280);
        }

        /**
         * **The keyboard is an inset, not a resize.**
         *
         * <p>Android 15+ paints edge to edge and no longer shrinks the window
         * for the IME, so a sheet pinned to the bottom sat behind the keyboard:
         * the fields under 基底胶卷 and the whole footer were unreachable. Lift
         * the panel by exactly the IME and shrink it to the visible band.
         */
        @Override public android.view.WindowInsets onApplyWindowInsets(
                android.view.WindowInsets in) {
            final int ime;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                ime = in.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            } else {
                ime = 0;
            }
            applyIme(ime);
            return super.onApplyWindowInsets(in);
        }

        private void applyIme(int ime) {
            if (!open || ime == imeNow) return;
            imeNow = ime;
            final ViewGroup.LayoutParams lp = panel.getLayoutParams();
            if (lp == null || capHeight <= 0) return;
            final int host = Library.this.getHeight() > 0
                    ? Library.this.getHeight()
                    : getResources().getDisplayMetrics().heightPixels;
            lp.height = ime > 0
                    ? Math.max(A.dpi(150), Math.min(capHeight, host - ime))
                    : capHeight;
            panel.setLayoutParams(lp);
            // Bottom gravity: lifting the panel by the IME puts the footer
            // directly on top of the keyboard.
            panel.setTranslationY(ime > 0 ? -ime : 0f);
            if (ime > 0) scrollFocusIntoView();
        }

        private void scrollFocusIntoView() {
            if (bodyScroll == null) return;
            final View f = findFocus();
            if (f == null) return;
            bodyScroll.post(() -> {
                try {
                    bodyScroll.requestChildRectangleOnScreen(f,
                            new android.graphics.Rect(0, 0,
                                    f.getWidth(), Math.max(1, f.getHeight())), true);
                } catch (Throwable t) {
                    DebugSink.text("library", "ime scroll: " + t);
                }
            });
        }
    }

    /**
     * A 2 dp indeterminate bar for the two HTTP posts.
     *
     * <p>There is no byte count to report -- the worker answers once, at the
     * end -- so it is a stage light, not a gauge: a short accent segment
     * travelling the track, then the whole track on "done".
     */
    private static final class UploadBar extends View {
        private final Paint track = new Paint();
        private final Paint bar = new Paint();
        private float t;
        private boolean done, running;
        private android.animation.ValueAnimator anim;

        UploadBar(Context c, int trackColor, int barColor) {
            super(c);
            track.setColor(trackColor);
            bar.setColor(barColor);
            setWillNotDraw(false);
        }

        void start() {
            done = false;
            running = true;
            setVisibility(VISIBLE);
            if (anim == null) {
                anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
                anim.setDuration(1100);
                anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                anim.setInterpolator(new android.view.animation.LinearInterpolator());
                anim.addUpdateListener(a -> {
                    t = (Float) a.getAnimatedValue();
                    invalidate();
                });
            }
            if (!anim.isStarted()) anim.start();
            invalidate();
        }

        void stop(boolean complete) {
            running = false;
            done = complete;
            if (anim != null) anim.cancel();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            c.drawRect(0, 0, w, h, track);
            if (done) {
                c.drawRect(0, 0, w, h, bar);
                return;
            }
            if (!running) return;
            final float bw = w * 0.30f;
            final float x = (w + bw) * t - bw;
            c.drawRect(Math.max(0f, x), 0f, Math.min(w, x + bw), h, bar);
        }
    }

    private void openNegativeSheet(Item it) {
        if (it == null) { toast("先导入一张底片"); return; }
        if (sheet != null) sheet.close(false);
        sheet = new Sheet(getContext());
        sheet.header("FRAME " + Archive.pad2(hero + 1) + " · 底片检验单", A.text3);

        final PhotoView pv = new PhotoView(getContext(), A);
        pv.setBackgroundColor(A.imgPlaceholder);
        bind(pv, it, 1200);
        final LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, A.dpi(196));
        sheet.content.addView(pv, plp);

        final LinearLayout title = new LinearLayout(getContext());
        title.setOrientation(LinearLayout.HORIZONTAL);
        title.setPadding(0, A.dpi(16), 0, A.dpi(16));
        final LinearLayout info = new LinearLayout(getContext());
        info.setOrientation(LinearLayout.VERTICAL);
        final Label badge = label(badgeFor(it), sp(9.5f), A.monoM, A.badgeInk);
        badge.setTrackingEm(0.06f);
        badge.setBackground(new ColorDrawable(A.badgeBg));
        badge.setPadding(A.dpi(6), A.dpi(2), A.dpi(6), A.dpi(3));
        info.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        final Label sub = label(subtitleForHero(it), sp(10f), A.mono, A.text2);
        final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = A.dpi(5);
        info.addView(sub, slp);
        title.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        final Swatches sw = new Swatches(getContext(), A);
        sw.setColors(swatchesFor(it), false);
        title.addView(sw, new LinearLayout.LayoutParams(A.dpi(56), A.dpi(6)));
        sheet.content.addView(title);
        sheet.content.addView(hairline());

        sheet.content.addView(ledger(new String[][]{
                {"RATIO", ratioOf(it), "RESOLUTION", dimOf(it), "DATE", Archive.dayOf(it.added)},
                {"FILM", pretty(it.filmId), "PAPER", it.printId.isEmpty() ? "SCAN ONLY" : pretty(it.printId), "FRAME", Archive.pad2(hero + 1)}
        }));

        final Label note = label("检验单只记录这一帧的档案事实；要改色彩请进暗房。",
                sp(10.5f), A.han, A.text3);
        note.setPadding(0, A.dpi(14), 0, 0);
        sheet.content.addView(note);

        sheet.footer.addView(button("上传预设", false, () -> {
            sheet.close(true);
            openUploadPicker(it);
        }), new LinearLayout.LayoutParams(0, A.dpi(48), 1f));
        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, A.dpi(48), 1.4f);
        alp.leftMargin = A.dpi(10);
        sheet.footer.addView(button("进入暗房 ↗", true, () -> {
            sheet.close(false);
            host.onOpen(it);
        }), alp);

        sheet.show();
    }

    private void openRollSheet(String key, List<Item> frames) {
        if (frames == null || frames.isEmpty()) return;
        if (sheet != null) sheet.close(false);
        final Item first = frames.get(0);
        final String filmId = !first.filmId.isEmpty() ? first.filmId : first.film;
        sheet = new Sheet(getContext());

        final View strip = new View(getContext());
        strip.setBackground(new ColorDrawable(Archive.filmColor(filmId)));
        sheet.panel.addView(strip, 1, new LinearLayout.LayoutParams(-1, A.dpi(3)));

        sheet.header("ROLL · 胶卷档案", A.text3);

        final Label name = label(canonicalRollName(titleFor(first)), sp(16f), A.mono, A.text);
        name.setTrackingEm(-0.01f);
        name.setBold(true);
        sheet.content.addView(name, new LinearLayout.LayoutParams(-1, -2));
        final Label meta = label(pretty(filmId) + " · " + frames.size() + " FRAMES",
                sp(10f), A.mono, A.text2);
        meta.setPadding(0, A.dpi(4), 0, A.dpi(14));
        sheet.content.addView(meta);

        final int picks = table == null ? 0 : table.pickedCount(key);
        sheet.content.addView(ledger(new String[][]{
                {"FRAMES", Archive.pad2(frames.size()), "ISO", isoFor(filmId),
                        "BASE TEMP", baseTempFor(filmId), "已选片", String.valueOf(picks)}
        }));
        sheet.content.addView(hairline());

        final LinearLayout previews = new LinearLayout(getContext());
        previews.setOrientation(LinearLayout.VERTICAL);
        previews.setPadding(0, A.dpi(14), 0, 0);
        sheet.content.addView(previews);
        fillPreviews(previews, key, filmId, frames, false);

        final Label hint = label("点任一印样直达观片台精检 · 灯箱、片条与放大镜都在那里",
                sp(10.5f), A.han, A.text3);
        hint.setPadding(0, A.dpi(12), 0, 0);
        sheet.content.addView(hint);

        sheet.footer.addView(button("⊞ 进入观片台 ↗", true, () -> {
            sheet.close(false);
            openTable(key, filmId, frames, 0);
        }), new LinearLayout.LayoutParams(-1, A.dpi(48)));
        sheet.show();
    }

    /**
     * **九宫格，第九格是整卷。**
     *
     * <p>A row of three thumbnails turned a thirty-six exposure roll into three
     * holes. Eight photographs and a "…" is what a contact sheet looks like, and
     * the ninth cell is the way to the rest of the roll -- *inside this sheet*,
     * so the way back is the same way back (2026-12-08).
     */
    private void fillPreviews(final LinearLayout host, final String key, final String filmId,
                              final List<Item> frames, final boolean expanded) {
        if (host == null || frames == null) return;
        host.removeAllViews();
        final int total = frames.size();
        final boolean more = !expanded && total > 8;
        final int cells = more ? 9 : total;
        LinearLayout row = null;
        for (int i = 0; i < cells; ++i) {
            if (i % 3 == 0) {
                row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                final LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = A.dpi(6);
                host.addView(row, rlp);
            }
            final View cell;
            if (more && i == 8) {
                cell = moreCell(total, () -> fillPreviews(host, key, filmId, frames, true));
            } else {
                cell = previewCell(frames, i, key, filmId);
            }
            final LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(0, A.dpi(96), 1f);
            if (i % 3 != 0) lp.leftMargin = A.dpi(6);
            row.addView(cell, lp);
        }
        final int used = cells % 3;
        if (row != null && used > 0) {
            for (int i = used; i < 3; ++i) {
                final View pad = new View(getContext());
                final LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0, A.dpi(96), 1f);
                lp.leftMargin = A.dpi(6);
                row.addView(pad, lp);
            }
        }
    }

    private View previewCell(final List<Item> frames, final int idx,
                             final String key, final String filmId) {
        final PhotoView pv = new PhotoView(getContext(), A);
        pv.setBackgroundColor(A.imgPlaceholder);
        bind(pv, frames.get(idx), 320);
        pv.setOnClickListener(v -> {
            if (sheet != null) sheet.close(false);
            openTable(key, filmId, frames, idx);
        });
        return pv;
    }

    /** The ninth cell: the rest of the roll, opened in place. */
    private View moreCell(final int total, final Runnable expand) {
        final android.widget.FrameLayout box = new android.widget.FrameLayout(getContext());
        box.setBackgroundColor(A.imgPlaceholder);
        final Label l = label("⋯\n全部 " + total + " 张", sp(10.5f), A.mono, A.text2);
        l.setAlign(1);
        box.addView(l, new android.widget.FrameLayout.LayoutParams(-1, -2,
                android.view.Gravity.CENTER));
        box.setOnClickListener(v -> expand.run());
        return box;
    }

    private void openRecipeSheet(Recipe r, Item cardSample) {
        openRecipeSheet(r, cardSample, true);
    }

    /**
     * @param preferSample true on 我的 / the 03 strip: the card's own frame is
     *     the honest picture. False on 精选/最新/热门: those rows are somebody
     *     else's photograph, so the uploaded pair is the only real one.
     */
    private void openRecipeSheet(Recipe r, Item cardSample, boolean preferSample) {
        if (r == null) return;
        if (sheet != null) sheet.close(false);
        sheet = new Sheet(getContext());
        sheet.header("NO." + r.code.replace("R-", "") + " · 配方检验单", A.text3);

        // **The sheet shows the card's own photograph.** Every row used to
        // borrow `currentHero()`, so opening four different recipes showed the
        // same frame four times. The card's sample is the picture printed on
        // it; only a card without one falls back to the album's hero.
        final Item sample = cardSample != null ? cardSample
                : currentHero() != null ? currentHero() : heroSample(0);
        final boolean local = cardSample != null && preferSample;
        // A row from the board with no picture of its own: the plate must not
        // pass off this install's frame as the author's.
        final boolean authorOnly = !local && r.remote && !r.img;
        final ComparePlate cmp = new ComparePlate(getContext(), A, sample, r, local, authorOnly);
        // -2: the plate measures itself from the photograph's aspect.
        sheet.content.addView(cmp, new LinearLayout.LayoutParams(-1, -2));
        cmp.bind(this, sample);

        final LinearLayout readout = new LinearLayout(getContext());
        readout.setOrientation(LinearLayout.HORIZONTAL);
        readout.setPadding(0, A.dpi(8), 0, 0);
        readout.addView(label("ORIGINAL", sp(9.5f), A.mono, A.text3), new LinearLayout.LayoutParams(0, -2, 1f));
        // **Say which right half the plate is showing.** A real print, a develop
        // this phone made and a ColorMatrix guess are three different claims, and
        // the plate is the only thing that knows which one is on screen -- it may
        // start with the author's strip and replace it with its own develop a
        // moment later. So the line follows the plate instead of predicting it.
        final Label mid = label(cmp.claim(), sp(9.5f), A.han, A.text3);
        mid.setAlign(1);
        cmp.onClaim = () -> mid.setText(cmp.claim());
        readout.addView(mid, new LinearLayout.LayoutParams(0, -2, 1.4f));
        final Label right = label("RECIPE", sp(9.5f), A.mono, A.text);
        right.setAlign(2);
        readout.addView(right, new LinearLayout.LayoutParams(0, -2, 1f));
        sheet.content.addView(readout);

        final LinearLayout title = new LinearLayout(getContext());
        title.setOrientation(LinearLayout.HORIZONTAL);
        title.setPadding(0, A.dpi(14), 0, A.dpi(14));
        final LinearLayout info = new LinearLayout(getContext());
        info.setOrientation(LinearLayout.VERTICAL);
        final Label t = label(r.title, sp(16f), A.mono, A.text);
        t.setBold(true);
        t.setTrackingEm(-0.01f);
        t.setSingleLine(true);
        info.addView(t, new LinearLayout.LayoutParams(-1, -2));
        final Label sub = label(r.base + " · " + r.author, sp(10f), A.mono, A.text2);
        sub.setPadding(0, A.dpi(5), 0, 0);
        info.addView(sub);
        title.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        final Swatches sw = new Swatches(getContext(), A);
        sw.setColors(r.swatches, false);
        title.addView(sw, new LinearLayout.LayoutParams(A.dpi(56), A.dpi(6)));
        sheet.content.addView(title);
        if (r.descr != null && !r.descr.isEmpty()) {
            final Label note = label(r.descr, sp(11f), A.han, A.text2);
            note.setPadding(0, 0, 0, A.dpi(12));
            sheet.content.addView(note);
        }
        sheet.content.addView(hairline());

        sheet.content.addView(ledger(new String[][]{
                {"BASE STOCK", r.base, "EXPOSURE", r.expText(), "HALATION", r.halationText()},
                {"GRAIN", r.grainText(), "COLOR TEMP", r.tempText(), "TONE CURVE", r.curveText()}
        }));

        final Label used = label(likeLine(r), sp(10.5f), A.mono,
                r.liked ? A.accent : A.text3);
        used.setPadding(0, A.dpi(14), 0, 0);
        // **The same line is the switch.** Pressing it again withdraws the like.
        used.setOnClickListener(v -> {
            likeRecipe(r);
            used.setText(likeLine(r));
            used.setColor(r.liked ? A.accent : A.text3);
        });
        sheet.content.addView(used);

        // **Anything on 我的 can come off it.** A row published from this
        // install falls from the board; a filing, or a row kept from the
        // index, only leaves the shelf. Label and sentence both say which.
        final boolean owned = Recipe.isMine(getContext(), r.id);
        final boolean removable = Recipe.inMyShelf(getContext(), r);
        if (removable) {
            final Label del = label(owned ? "删除这条预设 ×" : "从我的移除 ×",
                    sp(10.5f), A.mono, A.text3);
            del.setPadding(0, A.dpi(12), 0, 0);
            del.setOnClickListener(new View.OnClickListener() {
                private boolean armed = false;
                @Override public void onClick(View v) {
                    if (!armed) {
                        armed = true;
                        del.setText(owned ? "再按一次 · 删除不可撤回" : "再按一次 · 从我的移除");
                        del.setColor(A.accent);
                        return;
                    }
                    del.setOnClickListener(null);
                    if (owned) {
                        deleteOwnRecipe(r, () -> { if (sheet != null) sheet.close(false); });
                    } else {
                        Recipe.unkeep(getContext(), r);
                        refreshShelf();
                        toast("已从「我的」移除 · " + r.title);
                        if (sheet != null) sheet.close(false);
                    }
                }
            });
            sheet.content.addView(del);
        }

        final Label save = button(r.saved ? "■ 已收藏" : "□ 收藏", false, null);
        save.setColor(r.saved ? A.accent : A.text);
        save.setOnClickListener(v -> {
            Recipe.setSaved(getContext(), r, !r.saved);
            save.setText(r.saved ? "■ 已收藏" : "□ 收藏");
            save.setColor(r.saved ? A.accent : A.text);
            refreshShelf();
            toast(r.saved ? "已收藏 · " + r.title : "已移出收藏 · " + r.title);
        });
        sheet.footer.addView(save, new LinearLayout.LayoutParams(0, A.dpi(48), 1.05f));

        final LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, A.dpi(48), 1.6f);
        alp.leftMargin = A.dpi(10);
        sheet.footer.addView(button("应用此预设 ↗", true, () -> {
            sheet.close(false);
            host.onApplyRecipe(r);
        }), alp);
        sheet.show();
    }

    /**
     * **Upload a filed preset, not a fresh nine-number card (989).** Every row
     * on the public board carries the whole look the export page captured; the
     * picker is where that filing is chosen. A photo detail sheet passes its
     * frame along as the sample for the compare strip.
     */
    private void openUploadPicker(Item preferred) {
        final List<Recipe> mine = myPresets();
        final String gate = uploadGate();
        if ("empty".equals(gate)) {
            toast("先在导出页「+ 创建预设」，再回来上传");
            return;
        }
        if ("all".equals(gate)) {
            // **Every preset is already on the board.** Listing the published
            // rows again would offer an action the worker would ignore
            // (`INSERT OR IGNORE`), so the entry says so instead.
            toast("预设已全部上传，暂无新增预设");
            return;
        }
        if (sheet != null) sheet.close(false);
        sheet = new Sheet(getContext());
        sheet.header("UPLOAD · 选择一条预设", A.accent);
        final Label h = label("上传哪一条？", sp(15f), A.han, A.text);
        sheet.content.addView(h);
        final Label note = label("每条都带着整套参数（胶片、光学、颗粒、曲线…）。样片只用来做对比图。",
                sp(11f), A.han, A.text2);
        note.setPadding(0, A.dpi(4), 0, A.dpi(12));
        sheet.content.addView(note);
        for (int i = 0; i < mine.size(); ++i) {
            final Recipe r = mine.get(i);
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, A.dpi(11), 0, A.dpi(11));
            final LinearLayout top = new LinearLayout(getContext());
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            final Label t = label(r.title, sp(12.5f), A.monoM, A.text);
            t.setSingleLine(true);
            top.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            final Label badge = label("整套", sp(9f), A.monoM, A.accent);
            badge.setBorder(A.accent, A.dp(1));
            badge.setPadding(A.dpi(5), A.dpi(2), A.dpi(5), A.dpi(3));
            top.addView(badge);
            row.addView(top);
            final Label sub = label((r.base.isEmpty() ? "—" : r.base) + " · "
                    + (r.author == null || r.author.isEmpty() ? "@YOU" : r.author)
                    + " · " + Archive.dayOf(r.ts), sp(10f), A.mono, A.text2);
            sub.setPadding(0, A.dpi(3), 0, 0);
            row.addView(sub);
            row.setOnClickListener(v -> {
                sheet.close(true);
                openSubmitSheet(preferred, r);
            });
            sheet.content.addView(row);
            sheet.content.addView(hairline());
        }
        sheet.show();
    }

    /** Filed here, has a look, and is not already on the public board. */
    /**
     * Every preset this install filed, published or not.
     *
     * <p>A published row arrives from the index as `SRC_PUBLIC` and replaces
     * the local filing (`Recipe.shelf`), so "mine" cannot be `SRC_LOCAL`: it is
     * the local filing **or** the `mine:` mark that was written when it was
     * created. Without this, publishing a preset made it vanish from the
     * upload picker and the app could not tell "nothing filed yet" from
     * "everything already published".
     */
    private List<Recipe> myFiled() {
        final List<Recipe> out = new ArrayList<>();
        for (Recipe r : shelf) {
            if (r.lookJson == null || r.lookJson.isEmpty()) continue;
            if (r.src != Recipe.SRC_LOCAL && !r.mine) continue;
            out.add(r);
        }
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.ts, a.ts));
        return out;
    }

    /** The ones that still have something to publish. */
    private List<Recipe> myPresets() {
        final List<Recipe> out = new ArrayList<>();
        for (Recipe r : myFiled()) {
            if (r.uploaded) continue;
            out.add(r);
        }
        return out;
    }

    /** "empty" / "all" / "ok" -- one place for the upload entry's answer. */
    private String uploadGate() {
        if (myFiled().isEmpty()) return "empty";
        return myPresets().isEmpty() ? "all" : "ok";
    }

    /** 01 until a sample is tapped, 02 then, 03 once the name reads. */
    private void updateBlueprint(UploadBlueprint bp, boolean picked, EditText name) {
        if (bp == null) return;
        final boolean named = name != null && name.getText().toString().trim().length() > 0;
        bp.setStep(named ? 3 : picked ? 2 : 1);
    }

    private void openSubmitSheet(Item preselected, Recipe seed) {
        if (sheet != null) sheet.close(false);
        sheet = new Sheet(getContext());
        sheet.header("ARCHIVE SUBMISSION · 上传预设", A.accent);

        // **The blueprint is part of the form, not a layer over it.** It sits
        // inside the scroll, so the keyboard, the picker and every field keep
        // working while it is visible; `收起 ×` is the only way it leaves.
        final UploadBlueprint blueprint = Guides.unseen(getContext(), Guides.UPLOAD)
                ? new UploadBlueprint(getContext(), A) : null;
        if (blueprint != null) {
            blueprint.setOnCollapse(() -> Guides.mark(getContext(), Guides.UPLOAD));
            final LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.bottomMargin = A.dpi(14);
            sheet.content.addView(blueprint, blp);
        }

        final Label h = label("上传一条预设", sp(15f), A.han, A.text);
        sheet.content.addView(h);
        final Label note = label("公开会送出配方参数、作者代号、这条说明，加一张缩小的对比图（左原图 / 右效果图，640 px，约 90 KB）。设备、位置、完整原图都不上传。发布之后可以在这里删掉。",
                sp(11f), A.han, A.text2);
        note.setPadding(0, A.dpi(4), 0, A.dpi(12));
        sheet.content.addView(note);

        // The shelf is useful on its own; publishing is a second, explicit act.
        final boolean[] share = {true};
        final Label[] submitBtn = new Label[1];
        final LinearLayout shareRow = new LinearLayout(getContext());
        shareRow.setOrientation(LinearLayout.HORIZONTAL);
        shareRow.setGravity(Gravity.CENTER_VERTICAL);
        shareRow.setPadding(0, A.dpi(10), 0, A.dpi(10));
        final Label shareLabel = label("上传到创意工坊", sp(12f), A.han, A.text);
        shareRow.addView(shareLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        final Label shareVal = label("公开", sp(10f), A.monoM, A.accent);
        shareVal.setPadding(A.dpi(8), A.dpi(4), A.dpi(8), A.dpi(5));
        shareVal.setBorder(A.accent, A.dp(1));
        shareRow.addView(shareVal);
        shareRow.setOnClickListener(v -> {
            share[0] = !share[0];
            shareVal.setText(share[0] ? "公开" : "仅本机");
            shareVal.setColor(share[0] ? A.accent : A.text2);
            shareVal.setBorder(share[0] ? A.accent : A.border, A.dp(1));
            if (submitBtn[0] != null) {
                submitBtn[0].setText(share[0] ? "上传 ↗" : "存到我的 ↗");
            }
        });
        if (seed == null) sheet.content.addView(shareRow);
        sheet.content.addView(hairline());

        sheet.content.addView(fieldLabel("样片 · 选择一张底片"));
        final LinearLayout picker = new LinearLayout(getContext());
        picker.setOrientation(LinearLayout.HORIZONTAL);
        // **The default is a frame that is actually in the picker.** It used to
        // be `currentHero()`, which is right when the hero is one of these six
        // and silent nonsense when it is not: nothing read as selected, and the
        // strip that went up was a photo the picker never showed.
        final Item[] chosen = {pickSample(edits, preselected)};
        final boolean[] picked = {false};
        final EditText[] nameRef = {null};
        final List<View> edges = new ArrayList<>();
        final List<Item> shown = new ArrayList<>();
        for (int i = 0; i < Math.min(6, edits.size()); ++i) {
            final Item it = edits.get(i);
            final android.widget.FrameLayout box = new android.widget.FrameLayout(getContext());
            final PhotoView pv = new PhotoView(getContext(), A);
            pv.setBackgroundColor(A.imgPlaceholder);
            // A sample that will not decode shows the film's four colours, not
            // the word ERR in the middle of a submission sheet.
            pv.setFallbackNumbers(swatchesFor(it));
            bind(pv, it, A.dpi(220));
            final View edge = new View(getContext());
            box.addView(pv, new FrameLayout.LayoutParams(-1, -1));
            box.addView(edge, new FrameLayout.LayoutParams(-1, -1));
            final int idx = i;
            box.setOnClickListener(v -> {
                chosen[0] = it;
                picked[0] = true;
                for (int j = 0; j < edges.size(); ++j) markSample(edges.get(j), j == idx);
                updateBlueprint(blueprint, true, nameRef[0]);
            });
            shown.add(it);
            edges.add(edge);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(A.dpi(52), A.dpi(52));
            if (i > 0) lp.leftMargin = A.dpi(6);
            picker.addView(box, lp);
        }
        for (int j = 0; j < edges.size(); ++j) markSample(edges.get(j), sameItem(shown.get(j), chosen[0]));
        sheet.content.addView(picker);

        sheet.content.addView(fieldLabel("配方名称"));
        final EditText name = field("PORTRA WARM 800");
        nameRef[0] = name;
        sheet.content.addView(name);
        if (blueprint != null) {
            name.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(android.text.Editable e) {
                    updateBlueprint(blueprint, picked[0], name);
                }
            });
        }

        sheet.content.addView(fieldLabel("基底胶卷"));
        final EditText base = field("");
        if (seed != null) base.setText(seed.base);
        else if (chosen[0] != null) base.setText(canonicalRollName(titleFor(chosen[0])));
        sheet.content.addView(base, new LinearLayout.LayoutParams(-1, -2));

        sheet.content.addView(fieldLabel("作者代号"));
        final EditText author = field("@YOU");
        sheet.content.addView(author, new LinearLayout.LayoutParams(-1, -2));

        // **The note is the half of a recipe a card cannot show.** "Portra warm
        // 800" says nothing about when to reach for it; two lines from the
        // person who made it do.
        sheet.content.addView(fieldLabel("预设说明 · 选填"));
        final EditText descr = field("它适合什么场景，对肤色、天空、颗粒做了什么");
        descr.setSingleLine(false);
        descr.setMinLines(2);
        descr.setMaxLines(4);
        descr.setGravity(Gravity.TOP | Gravity.START);
        sheet.content.addView(descr, new LinearLayout.LayoutParams(-1, -2));
        if (seed != null) {
            // The filing already carries the name and the note; this sheet is
            // the publish step, not a second drafting of it.
            name.setText(seed.title);
            base.setText(seed.base);
            author.setText(seed.author == null || seed.author.isEmpty() ? "@YOU" : seed.author);
            descr.setText(seed.descr);
            if (blueprint != null) blueprint.setStep(3);
        }

        final Label warn = label("", sp(10f), A.han, A.accent);
        warn.setPadding(0, A.dpi(10), 0, 0);
        sheet.content.addView(warn);

        // Public or local is a choice made above; the button repeats it back so
        // "上传" is never pressed to keep something on the phone.
        // **An upload is two posts, and this sheet is where you watch them.**
        // It used to close on the tap and leave one toast behind: no bar, no
        // "done", and a slow network looked exactly like a failed one.
        final UploadBar bar = new UploadBar(getContext(), A.track, A.accent);
        bar.setVisibility(View.GONE);
        final int barAt = sheet.panel.indexOfChild(sheet.footer);
        sheet.panel.addView(bar, barAt < 0 ? sheet.panel.getChildCount() : barAt,
                new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(2))));

        submitBtn[0] = button(share[0] ? "上传 ↗" : "存到我的 ↗", true, () -> {
            final String nm = name.getText().toString().trim();
            if (nm.isEmpty()) {
                warn.setText("配方需要一个名字");
                return;
            }
            final Item it = chosen[0];
            if (it == null && seed == null) {
                warn.setText("先导入一张底片");
                return;
            }
            final Recipe r = new Recipe();
            // **A seeded upload keeps the filing's identity.** The row on the
            // board and the row on 我的 are the same id, so the shelf merges
            // them instead of showing the same preset twice.
            r.id = seed != null ? seed.id : "local-" + System.currentTimeMillis();
            r.code = seed != null ? seed.code
                    : "R-" + String.format(Locale.US, "%03d", shelf.size() + 1);
            r.title = nm.toUpperCase(Locale.US);
            r.base = base.getText().toString().trim().toUpperCase(Locale.US);
            if (r.base.isEmpty() && it != null) r.base = canonicalRollName(titleFor(it));
            r.filmId = seed != null ? seed.filmId : it.filmId;
            r.printId = seed != null ? seed.printId : it.printId;
            String a = author.getText().toString().trim();
            if (a.isEmpty()) a = "@YOU";
            r.author = a.startsWith("@") ? a : "@" + a;
            r.descr = descr.getText().toString().trim();
            if (r.descr.length() > 200) r.descr = r.descr.substring(0, 200);
            r.ts = seed != null ? seed.ts : System.currentTimeMillis();
            r.featured = true;
            r.mine = true;
            // The sheet's sample is the frame this recipe is about.
            if (seed != null && (r.sampleUri == null || r.sampleUri.isEmpty()))
                r.sampleUri = seed.sampleUri;
            if ((r.sampleUri == null || r.sampleUri.isEmpty()) && it != null && it.uri != null)
                r.sampleUri = it.uri.toString();
            r.swatches = seed != null ? seed.swatches : swatchesFor(it);
            if (seed != null) {
                // **Everything the preset is.** Without this the upload is the
                // 974 nine-number recipe with a name on it.
                r.lookJson = seed.lookJson;
                r.ev = seed.ev;
                r.grain = seed.grain;
                r.halation = seed.halation;
                r.tempK = seed.tempK;
                r.contrast = seed.contrast;
                r.sat = seed.sat;
                r.latitude = seed.latitude;
            }
            final boolean canShare = !r.filmId.isEmpty() && !r.base.isEmpty();
            Recipe.file(getContext(), r);
            refreshShelf();
            if (!canShare) {
                sheet.close(true);
                toast("已存到我的 · 缺少胶卷信息，未上传");
                return;
            }
            if (!share[0]) {
                sheet.close(true);
                toast("已存到我的 · " + r.title);
                return;
            }
            // **Stay open while it publishes.** Closing here is what made a
            // two-post upload look like nothing happened at all.
            final Sheet self = sheet;
            final Runnable closeWhenDone = () -> {
                if (Library.this.sheet == self && self.isOpen()) self.close(true);
            };
            submitBtn[0].setOnClickListener(null);
            submitBtn[0].setText("上传中 · 参数");
            warn.setColor(A.accent);
            warn.setText("正在上传 · 参数与说明…");
            bar.start();
            // The token this row can be taken down with. Generated here,
            // never shown, never sent anywhere but this one POST.
            String token = Recipe.ownerOf(getContext(), r.id);
            if (token == null || token.isEmpty()) {
                token = Recipe.newOwnerToken();
                Recipe.setOwner(getContext(), r.id, token);
            }
            final String tok = token;
            RecipeNet.upload(getContext(), r, tok, new RecipeNet.Back<Recipe>() {
                @Override public void ok(Recipe value) {
                    // **Only the server's ok writes the stamp.** A POST that
                    // failed keeps the preset uploadable; the card must not
                    // claim it is on the board.
                    Recipe.markPublished(getContext(), value.id);
                    refreshShelf();
                    submitBtn[0].setText("上传中 · 对比图");
                    warn.setText("正在上传 · 对比图…");
                    // Self-reference: the retry button posts the same task again.
                    final RecipeNet.Back<Integer>[] again = new RecipeNet.Back[1];
                    again[0] = new RecipeNet.Back<Integer>() {
                        @Override public void ok(Integer bytes) {
                            bar.stop(true);
                            submitBtn[0].setText("已上传 ✓");
                            warn.setColor(A.accent);
                            warn.setText("已公开 · 其他用户可以点赞");
                            toast("已公开 · " + r.title);
                            refreshRemote(true);
                            self.panel.postDelayed(closeWhenDone, 900);
                        }

                        @Override public void fail(String why) {
                            // **The recipe is on the board; only the picture
                            // missed.** Say which one, and leave a way to try
                            // again: the old sheet closed on the spot and the
                            // row stayed picture-less for good.
                            bar.stop(false);
                            final boolean noSample = "no_sample".equals(why) || "encode".equals(why);
                            warn.setColor(A.accent);
                            warn.setText(noSample ? "已公开 · 这张照片本机读不到，没有附对比图"
                                    : "已公开 · 对比图未传上，可点重试");
                            if (noSample) {
                                submitBtn[0].setText("关闭");
                                submitBtn[0].setOnClickListener(v -> {
                                    if (self.isOpen()) self.close(true);
                                });
                            } else {
                                submitBtn[0].setText("重试对比图");
                                submitBtn[0].setOnClickListener(v -> {
                                    submitBtn[0].setOnClickListener(null);
                                    submitBtn[0].setText("上传中 · 对比图");
                                    warn.setText("正在上传 · 对比图…");
                                    bar.start();
                                    uploadStrip(value.id, chosen[0], r, again[0]);
                                });
                            }
                            refreshRemote(true);
                        }
                    };
                    uploadStrip(value.id, chosen[0], r, again[0]);
                }

                @Override public void fail(String why) {
                    bar.stop(false);
                    submitBtn[0].setText("关闭");
                    submitBtn[0].setOnClickListener(v -> {
                        if (self.isOpen()) self.close(true);
                    });
                    warn.setColor(A.accent);
                    warn.setText("创意工坊暂时连不上 · 已存到我的");
                    self.panel.postDelayed(closeWhenDone, 2400);
                }
            });
        });
        sheet.footer.addView(submitBtn[0], new LinearLayout.LayoutParams(-1, A.dpi(48)));
        sheet.show();
    }

    /**
     * Ship the compare strip: **one JPEG, 原图 | 效果图 side by side**.
     *
     * <p>The sheet can show this pairing on *your* photo because you have it.
     * A published row is opened on somebody else's phone, which has neither
     * frame, so the pair has to travel with the recipe.
     *
     * <p>Rendered through the same two ColorMatrixes the plate draws with, so
     * what the uploader saw is what the reader gets. 640 on each half's long
     * edge at q78 measured 83-90 KB on a phone capture; the worker caps at
     * 400 KB and refuses a second write.
     *
     * <p>Best effort on purpose: a strip that fails to upload costs the picture,
     * not the recipe -- the recipe is already on the board by this point.
     */
    private void uploadStrip(final String id, final Item chosen, final Recipe r,
                             final RecipeNet.Back<Integer> done) {
        if (id == null || id.isEmpty() || r == null) {
            if (done != null) done.fail("no_sample");
            return;
        }
        // **The photograph the preset was made from, not whatever the form
        // happened to have selected.** A seeded upload arrives with no chosen
        // frame at all (the sheet only lists presets), and the preset still
        // remembers its own `sampleUri` -- that is the picture the uploader
        // saw, so that is the picture the strip must carry.
        final Item own = sampleOf(r);
        final Item sample = own != null ? own : chosen;
        // **A strip already on disk is the whole answer.** It outlives the
        // session, so a picture post that missed is retried without decoding
        // the frame again -- and without needing the frame at all.
        final byte[] cached = readStrip(id);
        if (cached != null) {
            DebugSink.text("library", "strip " + id + " cached " + (cached.length / 1024) + " KB");
            uploadStripBytes(id, cached, done);
            return;
        }
        if (sample == null) {
            DebugSink.text("library", "strip " + id + ": no sample");
            if (done != null) done.fail("no_sample");
            return;
        }
        // **The pair is 原图 + 成片.** Left is the frame's own file; right is
        // the print it became, when this install has one.
        load(sample.uri, sample, 1280, left -> {
            if (left == null) {
                DebugSink.text("library", "strip " + id + ": no sample");
                if (done != null) done.fail("no_sample");
                return;
            }
            if (sample.picture == null) {
                // **A develop, not a guess.** The author's phone has the frame
                // and the recipe; 720 px measured 55 ms of engine time on the
                // first engine and 0.4-0.6 s end to end on the second. The
                // ColorMatrix this replaces put a negative blue gain into the
                // strip at this preset's own numbers and uploaded solid yellow.
                // **On the strip worker, never on this callback.** `load` hands
                // back on the main thread, and a develop that is not the canvas
                // is a few hundred milliseconds of engine time.
                submit(() -> {
                    final android.graphics.Bitmap dev =
                            host == null ? null : host.developRecipe(r, left, 720);
                    DebugSink.text("library", "strip " + id + " develop "
                            + (dev == null ? "failed" : "ok"));
                    buildStrip(id, left, dev, r, done);
                });
            } else {
                load(sample.picture, sample, 1280, right ->
                        buildStrip(id, left, right, r, done));
            }
        });
    }

    private void buildStrip(final String id, final Bitmap left, final Bitmap right,
                            final Recipe r, final RecipeNet.Back<Integer> done) {
        submit(() -> {
            final byte[] jpeg = compareStrip(left, right, r);
            if (jpeg == null) {
                DebugSink.text("library", "strip " + id + ": encode failed");
                // This runs on the strip worker; the callback paints.
                main.post(() -> { if (done != null) done.fail("encode"); });
                return;
            }
            DebugSink.text("library", "strip " + id + " " + (jpeg.length / 1024) + " KB"
                    + (right != null ? " print" : " grade"));
            // **On disk before on the wire.** A POST that never lands must not
            // also cost the bytes: the repair pass reads this file later.
            writeStrip(id, jpeg);
            uploadStripBytes(id, jpeg, done);
        });
    }

    /** The picture half of a publish: one POST, and the row learns `img=1`. */
    private void uploadStripBytes(final String id, final byte[] jpeg,
                                  final RecipeNet.Back<Integer> done) {
        RecipeNet.putImage(id, jpeg, new RecipeNet.Back<Integer>() {
            @Override public void ok(Integer bytes) {
                DebugSink.text("library", "strip ok " + bytes);
                // The row only learns `img=1` when the upload lands, and
                // until it does every card for it draws a borrowed frame.
                // One re-pull closes that window (and starts the next repair).
                refreshRemote(true);
                if (done != null) done.ok(bytes);
            }

            @Override public void fail(String why) {
                DebugSink.text("library", "strip failed " + why);
                if (done != null) done.fail(why);
            }
        });
    }

    /**
     * The strip of a preset that is already on the board but has no picture.
     *
     * <p>Rows only ever had one shot at the picture: the sheet closed a second
     * after the POST, and a failure left `img=0` forever -- the recipe was
     * public, and every reader got a borrowed frame of their own instead of
     * the uploader's photograph. The bytes are now kept on disk and this pass
     * retries one row per pull, so a missed post heals by itself.
     */
    private boolean repairingStrip;

    private void repairStrips() {
        if (repairingStrip) return;
        Recipe target = null;
        byte[] cached = null;
        Item own = null;
        for (Recipe r : shelf) {
            if (r == null || r.id == null || r.id.isEmpty()) continue;
            if (!(r.remote && r.mine) || r.img) continue;
            final byte[] f = readStrip(r.id);
            final Item s = sampleOf(r);
            if (f == null && s == null) continue;
            target = r;
            cached = f;
            own = s;
            break;
        }
        if (target == null) return;
        repairingStrip = true;
        final String id = target.id;
        final Recipe row = target;
        final byte[] bytes = cached;
        final Item sample = own;
        final RecipeNet.Back<Integer> back = new RecipeNet.Back<Integer>() {
            @Override public void ok(Integer n) {
                repairingStrip = false;
                DebugSink.text("library", "strip repaired " + id + " " + n);
                // The re-pull inside uploadStripBytes lands img=1 and calls
                // this again, which takes the next row.
            }

            @Override public void fail(String why) {
                repairingStrip = false;
                DebugSink.text("library", "strip repair failed " + id + ": " + why);
            }
        };
        DebugSink.text("library", "strip repair " + id + (bytes != null ? " cached" : " fresh"));
        if (bytes != null) uploadStripBytes(id, bytes, back);
        else uploadStrip(id, sample, row, back);
    }

    /** One JPEG per preset under filesDir, so a missed strip can be retried. */
    /**
     * **A half that is one flat fill is a fill, not a photograph.**
     *
     * <p>Every compare strip built by the ColorMatrix fallback has one: the
     * yellow half measured sd 0.6 over 255, the clamped one sd ~2. Nothing a
     * camera and a darkroom produce is flat across 540 x 720, and a genuinely
     * flat subject would develop flat too -- so mistaking it costs nothing.
     */
    static boolean flatFill(Bitmap b) {
        if (b == null || b.isRecycled()) return true;
        final int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return true;
        int n = 0;
        double sum = 0, sum2 = 0;
        for (int j = 0; j < 16; ++j) {
            final int py = Math.min(h - 1, (j * 2 + 1) * h / 32);
            for (int i = 0; i < 16; ++i) {
                final int px = Math.min(w - 1, (i * 2 + 1) * w / 32);
                final int c = b.getPixel(px, py);
                final double y = 0.2126 * ((c >> 16) & 255)
                        + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255);
                sum += y;
                sum2 += y * y;
                ++n;
            }
        }
        if (n < 4) return true;
        final double mean = sum / n;
        return Math.sqrt(Math.max(0.0, sum2 / n - mean * mean)) < 3.0;
    }

    /**
     * **The develop this phone made for one recipe.** A plate that opens twice
     * pays once: the file is ~100 KB and outlives the session, so the second
     * look at a preset costs a decode instead of a develop.
     */
    private java.io.File renderFile(Recipe r) {
        if (r == null || r.id == null || r.id.isEmpty()) return null;
        final java.io.File dir = new java.io.File(getContext().getFilesDir(), "recipe_render");
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        final String look = r.lookJson == null ? "" : r.lookJson;
        return new java.io.File(dir, r.id + "-" + Integer.toHexString(look.hashCode()) + ".jpg");
    }

    private void writeRender(Recipe r, android.graphics.Bitmap b) {
        final java.io.File f = renderFile(r);
        if (f == null || b == null || b.isRecycled()) return;
        java.io.FileOutputStream out = null;
        try {
            out = new java.io.FileOutputStream(f);
            b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out);
        } catch (Throwable t) {
            DebugSink.text("library", "render write " + r.id + ": " + t);
        } finally {
            if (out != null) try { out.close(); } catch (Throwable t) {
                DebugSink.text("library", "render close " + r.id + ": " + t);
            }
        }
        pruneRenders(f.getParentFile());
    }

    /** Sixty develops is six megabytes; the oldest go first. */
    private void pruneRenders(java.io.File dir) {
        if (dir == null || !dir.isDirectory()) return;
        final java.io.File[] all = dir.listFiles();
        if (all == null || all.length <= 60) return;
        java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i + 60 < all.length; ++i) {
            if (!all[i].delete())
                DebugSink.text("library", "render prune kept " + all[i].getName());
        }
    }

    private java.io.File stripFile(final String id) {
        final java.io.File dir = new java.io.File(getContext().getFilesDir(), "recipe_strips");
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        return new java.io.File(dir, id + ".jpg");
    }

    private void writeStrip(final String id, final byte[] jpeg) {
        final java.io.File f = stripFile(id);
        if (f == null || jpeg == null) return;
        java.io.FileOutputStream out = null;
        try {
            out = new java.io.FileOutputStream(f);
            out.write(jpeg);
        } catch (Throwable t) {
            DebugSink.text("library", "strip write " + id + ": " + t);
        } finally {
            if (out != null) try { out.close(); }
            catch (Throwable t) { DebugSink.text("library", "strip close " + id + ": " + t); }
        }
    }

    private byte[] readStrip(final String id) {
        final java.io.File f = stripFile(id);
        if (f == null || !f.isFile()) return null;
        final long len = f.length();
        // The worker's own window: shorter is not a JPEG, longer it refuses.
        if (len < 1024 || len > (400 << 10)) return null;
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(f);
            final byte[] buf = new byte[(int) len];
            int at = 0, n;
            while (at < buf.length && (n = in.read(buf, at, buf.length - at)) > 0) at += n;
            return at == buf.length ? buf : null;
        } catch (Throwable t) {
            DebugSink.text("library", "strip read " + id + ": " + t);
            return null;
        } finally {
            if (in != null) try { in.close(); }
            catch (Throwable t) { DebugSink.text("library", "strip read close " + id + ": " + t); }
        }
    }

    /**
     * **原图 | 成片, not 原图 | 近似.** The right half is the developed JPEG
     * this frame produced when there is one; only a frame that never left the
     * darkroom falls back to the ColorMatrix approximation.
     */
    private static byte[] compareStrip(Bitmap left, Bitmap right, Recipe r) {
        if (left == null) return null;
        final int sw = left.getWidth(), sh = left.getHeight();
        if (sw <= 0 || sh <= 0) return null;
        // **720 on the long edge, q72.** The 960x640 / q78 this used to write
        // measured 243 KB -- 19 s on the link that failed to show it at all.
        final float k = Math.min(1f, Math.min(720f / sw, 720f / sh));
        final int w = Math.max(1, Math.round(sw * k));
        final int h = Math.max(1, Math.round(sh * k));
        Bitmap strip = null;
        try {
            strip = Bitmap.createBitmap(w * 2, h, Bitmap.Config.ARGB_8888);
            final Canvas c = new Canvas(strip);
            final android.graphics.Rect from = new android.graphics.Rect(0, 0, sw, sh);
            // **The left half is the photograph, untouched.** It used to be a
            // "flat scan" -- saturation 0.34, contrast 0.86 -- a darkroom term
            // nobody reads on a phone, and it made every before/after look like
            // a colour failure on the left (2026-12-07).
            final Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(left, from, new android.graphics.Rect(0, 0, w, h), pf);
            final RectF rightBox = new RectF(w, 0, w * 2, h);
            if (right != null) {
                // **A print is not the same box as its frame** (rebate, crop):
                // fill the half and trim the edge instead of stretching it.
                drawCover(c, right, rightBox, pf);
            } else {
                final Paint pg = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                pg.setColorFilter(new android.graphics.ColorMatrixColorFilter(gradeMatrix(r)));
                c.drawBitmap(left, from, rightBox, pg);
            }
            final java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            strip.compress(Bitmap.CompressFormat.JPEG, 72, bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            DebugSink.text("library", "strip build: " + t);
            return null;
        } finally {
            if (strip != null) strip.recycle();
        }
    }

    /** Centre-cover a bitmap into a box; never stretch it. */
    private static void drawCover(Canvas c, Bitmap b, RectF dst, Paint p) {
        if (b == null || b.isRecycled()) return;
        final float bw = b.getWidth(), bh = b.getHeight();
        if (bw <= 0 || bh <= 0) return;
        final float s = Math.max(dst.width() / bw, dst.height() / bh);
        final float dw = bw * s, dh = bh * s;
        final float l = dst.left + (dst.width() - dw) * 0.5f;
        final float t = dst.top + (dst.height() - dh) * 0.5f;
        c.drawBitmap(b, null, new RectF(l, t, l + dw, t + dh), p);
    }

    /** The sample to upload with: one of the six shown, or the first one. */
    private static Item pickSample(List<Item> edits, Item preselected) {
        if (preselected != null) {
            for (Item it : edits) if (sameItem(it, preselected)) return it;
        }
        return edits.isEmpty() ? preselected : edits.get(0);
    }

    private static boolean sameItem(Item a, Item b) {
        return a != null && b != null && a.uri != null && a.uri.equals(b.uri);
    }

    /**
     * **A frame, not an alpha.** `setAlpha(0.45)` on a PhotoView was the whole
     * selection state and it dimmed nothing anyone could see, so the picker had
     * no selected state at all -- and the strip went up with whatever the code
     * had silently defaulted to. A 2dp accent frame is the house line weight.
     */
    private void markSample(View edge, boolean on) {
        final android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(0x00000000);
        g.setStroke(Math.max(1, (int) A.dp(on ? 2 : 1)), on ? A.accent : A.hairline);
        edge.setBackground(g);
    }

    private Label fieldLabel(String text) {
        final Label l = label(text, sp(9f), A.mono, A.text3);
        l.setTrackingEm(0.08f);
        l.setPadding(0, A.dpi(16), 0, A.dpi(6));
        return l;
    }

    private EditText field(String hint) {
        final EditText e = new EditText(getContext());
        e.setHint(Lang.t(hint));
        e.setTypeface(A.han);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sp(13f));
        e.setTextColor(A.text);
        e.setHintTextColor(A.text3);
        e.setBackground(new HairlineField(A.hairline, Math.max(1, A.dpi(1))));
        e.setPadding(0, A.dpi(8), 0, A.dpi(9));
        e.setSingleLine(true);
        return e;
    }

    private View hairline() {
        final View v = new View(getContext());
        v.setBackground(new ColorDrawable(A.hairline));
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1)));
        v.setLayoutParams(lp);
        return v;
    }

    private Label button(String text, boolean accent, Runnable action) {
        final Label b = label(text, sp(13f), A.han, accent ? A.onAccent : A.text);
        b.setAlign(1);
        if (accent) b.setBackground(new ColorDrawable(A.accent));
        else { b.setBorder(A.border, A.dp(1)); b.setBackground(new ColorDrawable(A.surface)); }
        if (action != null) b.setOnClickListener(v -> action.run());
        return b;
    }

    /** Rows of label/value pairs, separated by hairlines only. */
    private View ledger(String[][] rows) {
        final LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < rows.length; ++r) {
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, A.dpi(13), 0, A.dpi(13));
            final int cols = rows[r].length / 2;
            for (int c = 0; c < cols; ++c) {
                final LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(LinearLayout.VERTICAL);
                final Label k = label(rows[r][c * 2], sp(9f), A.mono, A.text3);
                k.setTrackingEm(0.08f);
                final Label v = label(rows[r][c * 2 + 1], sp(11.5f), A.monoM, A.text);
                v.setSingleLine(true);
                final LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
                vlp.topMargin = A.dpi(4);
                cell.addView(k);
                cell.addView(v, vlp);
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
                if (c > 0) cell.setPadding(A.dpi(10), 0, 0, 0);
            }
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
            if (r < rows.length - 1) box.addView(hairline());
        }
        return box;
    }

    // ── 全部配方 ──────────────────────────────────────────────────────────

    /** Applying a recipe writes its numbers into the frame. It is not a like. */
    /**
     * A like -- or the taking back of one; the same press both ways.
     *
     * <p>A published row's counter is the server's (`/use` adds, `?d=-1`
     * withdraws, floored at zero); a row that never left the phone just bumps
     * its own pref. The shelf is rebuilt afterwards so the card, the index and
     * the sheet cannot show three different ▲/△.
     */
    private void likeRecipe(Recipe r) {
        if (r == null) return;
        final int d = Recipe.toggleLike(getContext(), r);
        if (d == 0) return;
        if (r.remote) {
            r.uses = Math.max(0, r.uses + d);
            RecipeNet.use(getContext(), r, d);
        } else {
            Recipe.addUse(getContext(), r, d);   // bumps r.uses itself
        }
        toast(d > 0 ? "已点赞 · " + r.title : "已取消赞 · " + r.title);
        refreshShelf();
    }

    /** The one shape of a like line: `▲ 12 个赞 · 创意工坊`. */
    private String likeLine(Recipe r) {
        final String mark = r.liked ? "▲ " : "△ ";
        final String n = r.uses > 0 ? r.uses + " 个赞" : "点赞";
        return mark + (r.remote ? "创意工坊 · " : "本机预设 · ") + n;
    }

    /**
     * Take down a row this install published.
     *
     * <p>The token is the whole of the authority. A row with none -- published
     * before 1.7.8aw, or from a phone whose data is gone -- is never sent to the
     * server, because the only answer would be 403.
     */
    private void deleteOwnRecipe(Recipe r, Runnable after) {
        if (r == null) return;
        final String owner = Recipe.ownerOf(getContext(), r.id);
        if (owner.isEmpty()) {
            toast("这条不是这台设备上传的，删不掉");
            return;
        }
        toast("正在删除 · " + r.title);
        RecipeNet.delete(getContext(), r.id, owner, new RecipeNet.Back<Boolean>() {
            @Override public void ok(Boolean value) {
                Recipe.forget(getContext(), r.id);
                refreshShelf();
                refreshRemote(true);
                toast("已删除 · " + r.title);
                if (after != null) after.run();
            }

            @Override public void fail(String why) {
                // **The row can already be gone.** Taken down from another
                // phone, or the board cleared from the console -- that is not a
                // failure to take it off *this* phone, and leaving it in 我的
                // with no way to remove it is worse than saying so.
                if (why != null && (why.contains("404") || why.contains("no_recipe"))) {
                    Recipe.forget(getContext(), r.id);
                    refreshShelf();
                    refreshRemote(true);
                    toast("服务端已经没有这条 · 已从本机移除");
                    if (after != null) after.run();
                    return;
                }
                toast("删除失败 · " + (why != null && why.contains("403")
                        ? "这条不是这台设备上传的" : why));
            }
        });
    }

    /**
     * Long press: the same two answers the sheet gives, without the walk.
     * Only a row that is on 我的 in the first place has anything to confirm.
     */
    private void confirmRemove(Recipe r) {
        if (r == null) return;
        final boolean owned = Recipe.isMine(getContext(), r.id);
        if (!owned && !Recipe.inMyShelf(getContext(), r)) return;
        if (sheet != null) sheet.close(false);
        sheet = new Sheet(getContext());
        final Sheet box = sheet;
        box.header(owned ? "DELETE · 删除预设" : "SHELF · 从我的移除", A.accent);
        final Label h = label(r.title, sp(15f), A.monoM, A.text);
        h.setUppercase(true);
        h.setSingleLine(true);
        box.content.addView(h);
        final Label note = label(owned
                        ? "会从创意工坊和这台设备上一起删除，不可撤回。"
                        : r.src == Recipe.SRC_LOCAL
                                ? "这条只存在本机，删除后不可找回。"
                                : r.src == Recipe.SRC_BUNDLED
                                        ? "会从「我的」移除。这是随包预设，创意工坊里没有这一条。"
                                        : "会从「我的」移除，创意工坊里这一条还在。",
                sp(11.5f), A.han, A.text2);
        note.setPadding(0, A.dpi(8), 0, A.dpi(16));
        box.content.addView(note);
        box.footer.addView(button("取消", false, () -> box.close(true)),
                new LinearLayout.LayoutParams(0, A.dpi(48), 1f));
        final LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, A.dpi(48), 1.4f);
        dlp.leftMargin = A.dpi(10);
        box.footer.addView(button(owned ? "删除" : "移除", true, () -> {
            box.close(true);
            if (owned) {
                deleteOwnRecipe(r, null);
            } else {
                Recipe.unkeep(getContext(), r);
                refreshShelf();
                toast("已从「我的」移除 · " + r.title);
            }
        }), dlp);
        box.show();
    }

    private long lastRemotePull = 0L;

    /** Pull the public index; the cached rows are already on screen. */
    private void refreshRemote(boolean force) {
        final long now = android.os.SystemClock.elapsedRealtime();
        if (!force && now - lastRemotePull < 60000L) return;
        lastRemotePull = now;
        RecipeNet.list(getContext(), new RecipeNet.Back<List<Recipe>>() {
            @Override public void ok(List<Recipe> rows) {
                shelf = Recipe.shelf(getContext());
                if (recipeCount != null) recipeCount.setText(String.valueOf(workshopCount()));
                fillRecipes();
                if (fullIndex != null) fullIndex.refill();
                // A row published without its picture gets another try here.
                repairStrips();
            }

            @Override public void fail(String why) {
                if (fullIndex != null) fullIndex.offline();
            }
        });
    }

    /**
     * What 03 counts: the rows the workshop can actually show.
     *
     * <p>`shelf` also carries the twelve recipes that ship inside the APK.
     * They are nobody's upload, so they appear in none of the four tabs -- and
     * an empty board that reads "12" beside it is a lie the header was telling.
     */
    /** The rows the workshop can show: published, or filed on this phone. */
    private List<Recipe> workshopRows() {
        final List<Recipe> out = new ArrayList<>();
        for (Recipe r : shelf) {
            if (r.src == Recipe.SRC_PUBLIC || r.mine) out.add(r);
        }
        return out;
    }

    private int workshopCount() {
        return workshopRows().size();
    }

    private void refreshShelf() {
        shelf = Recipe.shelf(getContext());
        if (recipeCount != null) recipeCount.setText(String.valueOf(workshopCount()));
        fillRecipes();
        if (fullIndex != null) fullIndex.refill();
    }

    /** The editor filed a preset (export page); the workshop must hear it. */
    void reloadRecipes() { refreshShelf(); }

    private void openIndex() {
        refreshRemote(true);
        if (fullIndex == null) {
            fullIndex = new FullIndex(getContext());
            addView(fullIndex, new FrameLayout.LayoutParams(-1, -1));
        }
        fullIndex.refill();
        fullIndex.open();
    }

    private final class FullIndex extends FrameLayout {

        private final TabBar tabs;
        private final LinearLayout chips;
        private final LinearLayout gridHost;
        private final View empty;
        private final Label count;
        private Label headLine;
        private final View scroller;
        private boolean open;
        private String tab = "featured";
        private String brand = "ALL";

        FullIndex(Context c) {
            super(c);
            setBackgroundColor(A.bg);
            setTranslationX(getResources().getDisplayMetrics().widthPixels);

            final LinearLayout column = new LinearLayout(c);
            column.setOrientation(LinearLayout.VERTICAL);
            addView(column, new FrameLayout.LayoutParams(-1, -1));

            final LinearLayout head = new LinearLayout(c);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(A.dpi(20), 0, A.dpi(20), 0);
            final Label back = label("← 相册", sp(12f), A.han, A.text);
            back.setPadding(0, A.dpi(10), A.dpi(10), A.dpi(10));
            back.setOnClickListener(v -> close(true));
            head.addView(back);
            head.addView(gap(0, 1f));
            final LinearLayout mid = new LinearLayout(c);
            mid.setOrientation(LinearLayout.HORIZONTAL);
            mid.setGravity(Gravity.CENTER_VERTICAL);
            final Label n = label("03", sp(11.5f), A.monoS, A.accent);
            mid.addView(n);
            final Label t = label("创意工坊", sp(13f), A.han, A.text);
            final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = A.dpi(6);
            mid.addView(t, tlp);
            head.addView(mid);
            head.addView(gap(0, 1f));
            final Label submit = label("+ 上传", sp(11.5f), A.monoM, A.accent);
            submit.setPadding(A.dpi(10), A.dpi(10), 0, A.dpi(10));
            submit.setOnClickListener(v -> openUploadPicker(currentHero()));
            head.addView(submit);
            column.addView(head, new LinearLayout.LayoutParams(-1, A.dpi(46)));

            tabs = new TabBar(c, A, new String[]{"精选", "最新", "热门", "我的"});
            tabs.setOnTab(i -> {
                tab = i == 0 ? "featured" : i == 1 ? "latest" : i == 2 ? "popular" : "saved";
                refill();
            });
            column.addView(tabs, new LinearLayout.LayoutParams(-1, A.dpi(40)));

            final View rule = new View(c);
            rule.setBackground(new ColorDrawable(A.hairline));
            column.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));

            chips = new LinearLayout(c);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setPadding(A.dpi(20), A.dpi(10), A.dpi(20), A.dpi(10));
            column.addView(rowOf(chips), new LinearLayout.LayoutParams(-1, A.dpi(45)));

            count = label("", sp(10f), A.mono, A.text3);

            gridHost = new LinearLayout(c);
            gridHost.setOrientation(LinearLayout.VERTICAL);
            gridHost.setPadding(A.dpi(20), A.dpi(4), A.dpi(20), A.dpi(32));
            scroller = columnOf(gridHost);
            column.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1f));

            empty = buildEmpty();
            addView(empty, new FrameLayout.LayoutParams(-1, -1));
            empty.setVisibility(View.GONE);
        }

        private View buildEmpty() {
            final LinearLayout box = new LinearLayout(getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(0, A.dpi(120), 0, 0);
            final Label a = label("ARCHIVE · EMPTY", sp(10f), A.mono, A.text3);
            a.setTrackingEm(0.1f);
            box.addView(a);
            final Label b = label("我的里面还没有预设", sp(12f), A.han, A.text2);
            emptyTitle = b;
            b.setPadding(0, A.dpi(8), 0, A.dpi(20));
            box.addView(b);
            final Label c = label("逛创意工坊 ↗", sp(11f), A.monoM, A.accent);
            c.setOnClickListener(v -> {
                tabs.setSelected(0, true);
                tab = "featured";
                refill();
            });
            box.addView(c);
            return box;
        }

        /**
         * One tab's rows, before the brand chip.
         *
         * <p>**The public shelf and your shelf are two lists, not one blended
         * list.** 精选 / 最新 / 热门 come from the index (server rows plus the
         * copy that ships in the APK, which is what makes them readable
         * index). 我的 is yours -- filed on this phone, or kept from the
         * index. A row that is yours never appears under the first three, and
         * a row from the index never appears under 我的 unless you kept it.
         */
        private List<Recipe> rowsFor(String tab) {
            final List<Recipe> out = new ArrayList<>();
            for (Recipe r : shelf) {
                if ("saved".equals(tab)) {
                    if (r.mine || r.saved) out.add(r);
                } else if (r.src == Recipe.SRC_PUBLIC) {
                    // **Uploaded, or not here at all.** The five rows shipped in
                    // the APK used to fill this page on a fresh install; they
                    // are nobody's upload, so they are nobody's entry in the
                    // public index. A recipe filed on this phone without
                    // publishing lives under 我的 and only there.
                    out.add(r);
                }
            }
            return out;
        }

        void refill() {
            final List<Recipe> base = rowsFor(tab);
            if (chips != null) buildChips(base);
            final List<Recipe> list = new ArrayList<>(base);
            if ("latest".equals(tab)) {
                list.sort((a, b) -> Long.compare(b.ts, a.ts));
            } else if ("popular".equals(tab)) {
                list.sort((a, b) -> Integer.compare(b.uses, a.uses));
            }
            if (!"ALL".equals(brand)) {
                final List<Recipe> keep = new ArrayList<>();
                for (Recipe r : list) if (brand.equals(Archive.brandOf(r.filmId))) keep.add(r);
                list.clear();
                list.addAll(keep);
            }
            gridHost.removeAllViews();
            empty.setVisibility(View.GONE);
            scroller.setVisibility(View.VISIBLE);
            // **One shelf per line.** The old line blended two sources into
            // one sentence because the list below it was blended; there is
            // nothing to blend now.
            final String source = "saved".equals(tab) ? "本机" : "创意工坊";
            headLine = label(list.size() + " 条预设 · " + source,
                    sp(10f), A.mono, A.text3);
            headLine.setPadding(0, A.dpi(2), 0, A.dpi(10));
            gridHost.addView(headLine);
            if (list.isEmpty()) {
                if (emptyTitle != null) emptyTitle.setText("saved".equals(tab)
                        ? "本机还没有预设" : "创意工坊还没有内容");
                empty.setVisibility(View.VISIBLE);
                scroller.setVisibility(View.GONE);
                return;
            }
            for (int i = 0; i < list.size(); i += 2) {
                final LinearLayout row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int j = i; j < Math.min(i + 2, list.size()); ++j) {
                    final Recipe r = list.get(j);
                    final Item bound = sampleOf(r);
                    final RecipeCard card = new RecipeCard(getContext(), r,
                            bound != null ? bound : (edits.isEmpty() ? null : edits.get(j % edits.size())),
                            "saved".equals(tab), "saved".equals(tab));
                    card.setCoverHeight(A.dpi(120));
                    final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                    if (j > i) lp.leftMargin = A.dpi(10);
                    row.addView(card, lp);
                }
                if (row.getChildCount() == 1) {
                    final View pad = new View(getContext());
                    final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                    lp.leftMargin = A.dpi(10);
                    row.addView(pad, lp);
                }
                final LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
                rowLp.topMargin = i == 0 ? 0 : A.dpi(14);
                gridHost.addView(row, rowLp);
            }
        }

        private void buildChips(List<Recipe> rows) {
            chips.removeAllViews();
            final List<String> brands = new ArrayList<>();
            brands.add("ALL");
            for (Recipe r : rows) {
                final String b = Archive.brandOf(r.filmId);
                if (!b.isEmpty() && !brands.contains(b)) brands.add(b);
            }
            // A brand that is not in this tab (KODAK kept under 本机 but absent
            // from the public rows) would filter the page down to nothing.
            if (!brands.contains(brand)) brand = "ALL";
            for (int i = 0; i < brands.size(); ++i) {
                final String b = brands.get(i);
                final boolean on = b.equals(brand);
                final Label chip = label("ALL".equals(b) ? "全部" : b,
                        sp(10f), A.mono, on ? A.badgeInk : A.text2);
                chip.setTrackingEm(0.06f);
                chip.setPadding(A.dpi(8), A.dpi(4), A.dpi(8), A.dpi(5));
                chip.setBorder(on ? A.badgeBg : A.hairline, A.dp(1));
                chip.setBackground(new ColorDrawable(on ? A.badgeBg : A.bg));
                chip.setOnClickListener(v -> { brand = b; refill(); });
                final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                if (i > 0) lp.leftMargin = A.dpi(8);
                chips.addView(chip, lp);
            }
        }

        private boolean anyRemote(List<Recipe> list) {
            for (Recipe r : list) if (r.remote) return true;
            return false;
        }

        private boolean anyLocal(List<Recipe> list) {
            for (Recipe r : list) if (!r.remote) return true;
            return false;
        }

        void offline() {
            if (headLine != null) headLine.setText("离线 · 显示缓存");
        }

        boolean isOpen() { return open; }

        void open() {
            open = true;
            setVisibility(View.VISIBLE);
            animate().translationX(0f).setDuration(300)
                    .setInterpolator(Archive.EASE).start();
        }

        void close(boolean animate) {
            if (!open) return;
            open = false;
            if (!animate) { setVisibility(View.GONE); setTranslationX(getWidth()); return; }
            animate().translationX(getWidth()).setDuration(280)
                    .setInterpolator(Archive.EASE)
                    .withEndAction(() -> setVisibility(View.GONE)).start();
        }
    }

    // ── 底片库（系统相册）───────────────────────────────────────────────

    private void openWall() {
        if (wall == null) {
            wall = new PhotoWall(getContext());
            addView(wall, new FrameLayout.LayoutParams(-1, -1));
        }
        wall.refill(photos);
        wall.open();
    }

    private final class PhotoWall extends FrameLayout {

        private final LinearLayout grid;
        private final Label count;
        private final View scroller;
        private final View empty;
        private boolean open;

        PhotoWall(Context c) {
            super(c);
            setBackgroundColor(A.bg);
            setTranslationX(getResources().getDisplayMetrics().widthPixels);

            final LinearLayout column = new LinearLayout(c);
            column.setOrientation(LinearLayout.VERTICAL);
            addView(column, new FrameLayout.LayoutParams(-1, -1));

            final LinearLayout head = new LinearLayout(c);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(A.dpi(20), 0, A.dpi(20), 0);
            final Label back = label("← 相册", sp(12f), A.han, A.text);
            back.setPadding(0, A.dpi(10), A.dpi(10), A.dpi(10));
            back.setOnClickListener(v -> close(true));
            head.addView(back);
            head.addView(gap(0, 1f));
            final LinearLayout mid = new LinearLayout(c);
            mid.setOrientation(LinearLayout.HORIZONTAL);
            mid.setGravity(Gravity.CENTER_VERTICAL);
            // An index plate, not a fourth section: no numeral in front.
            mid.addView(label("底片库", sp(13f), A.han, A.text));
            head.addView(mid);
            head.addView(gap(0, 1f));
            count = label("", sp(10.5f), A.mono, A.text3);
            head.addView(count);
            column.addView(head, new LinearLayout.LayoutParams(-1, A.dpi(46)));

            final View rule = new View(c);
            rule.setBackground(new ColorDrawable(A.hairline));
            column.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));

            grid = new LinearLayout(c);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setPadding(A.dpi(20), A.dpi(12), A.dpi(20), A.dpi(30));
            scroller = columnOf(grid);
            column.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1f));

            empty = buildEmptyForWall();
            addView(empty, new FrameLayout.LayoutParams(-1, -1));
            empty.setVisibility(View.GONE);
        }

        private View buildEmptyForWall() {
            final LinearLayout box = new LinearLayout(getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(0, A.dpi(120), 0, 0);
            final Label a = label("NO MEDIA · 相册是空的", sp(10f), A.mono, A.text3);
            box.addView(a);
            final Label b = label("给 SpektraLab 相册读取权限，或直接用 + 导入", sp(11.5f), A.han, A.text2);
            b.setPadding(0, A.dpi(8), 0, 0);
            box.addView(b);
            return box;
        }

        void refill(List<Item> items) {
            if (grid == null) return;
            grid.removeAllViews();
            count.setText(items.size() + " 张");
            if (items.isEmpty()) {
                empty.setVisibility(View.VISIBLE);
                scroller.setVisibility(View.GONE);
                return;
            }
            empty.setVisibility(View.GONE);
            scroller.setVisibility(View.VISIBLE);
            final int pageW = getResources().getDisplayMetrics().widthPixels;
            final int cell = Math.max(1, (pageW - A.dpi(40) - A.dpi(6)) / 3);
            for (int i = 0; i < items.size(); i += 3) {
                final LinearLayout row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int j = i; j < Math.min(i + 3, items.size()); ++j) {
                    final Item it = items.get(j);
                    final PhotoView pv = new PhotoView(getContext(), A);
                    pv.setBackgroundColor(A.imgPlaceholder);
                    bind(pv, it, 460);
                    pv.setOnClickListener(v -> host.onOpenPhoto(it));
                    final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, cell);
                    if (j > i) lp.leftMargin = A.dpi(3);
                    row.addView(pv, lp);
                }
                final LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
                rowLp.topMargin = i == 0 ? 0 : A.dpi(3);
                grid.addView(row, rowLp);
            }
        }

        boolean isOpen() { return open; }

        void open() {
            open = true;
            setVisibility(View.VISIBLE);
            animate().translationX(0f).setDuration(300)
                    .setInterpolator(Archive.EASE).start();
        }

        void close(boolean animate) {
            if (!open) return;
            open = false;
            if (!animate) { setVisibility(View.GONE); setTranslationX(getWidth()); return; }
            animate().translationX(getWidth()).setDuration(280)
                    .setInterpolator(Archive.EASE)
                    .withEndAction(() -> setVisibility(View.GONE)).start();
        }
    }

    // ── 观片台 ────────────────────────────────────────────────────────────

    private void openTable(String key, String filmId, List<Item> frames, int index) {
        if (table == null) {
            table = new LightTableV11(getContext(), A, new LightTableV11.Loader() {
                @Override public void load(Item it, int px, LightTableV11.Load cb) {
                    Library.this.load(it, px, cb::done);
                }

                @Override public void open(Item it) {
                    host.onOpen(it);
                }

                @Override public void toast(String message) {
                    Library.this.toast(message);
                }

                @Override public Bitmap quick(Item it) {
                    final String k = keyOf(it.uri) + "|180";
                    return cache.get(k);
                }
            });
            addView(table, new FrameLayout.LayoutParams(-1, -1));
        }
        table.open(key, filmId, frames, index);
    }

    // ── the filmstrip under the hero ───────────────────────────────────────

    private final class Strip extends ViewGroup {

        private final List<PhotoView> thumbs = new ArrayList<>();
        private int selected;
        private float lineX;
        private ValueAnimator lineAnim;

        Strip(Context c) {
            super(c);
            setWillNotDraw(false);
            refill();
        }

        void refill() {
            removeAllViews();
            thumbs.clear();
            final int n = Math.min(5, edits.size());
            for (int i = 0; i < n; ++i) {
                final int idx = i;
                final PhotoView pv = new PhotoView(getContext(), A);
                pv.setBackgroundColor(A.imgPlaceholder);
                pv.setAlpha(i == hero ? 1f : 0.55f);
                pv.setOnClickListener(v -> selectHero(idx));
                bind(pv, edits.get(i), 180);
                addView(pv);
                thumbs.add(pv);
            }
            selected = Math.min(hero, Math.max(0, n - 1));
            lineX = selected * A.dp(44);
            invalidate();
        }

        void select(int index) {
            selected = index;
            final float to = index * A.dp(44);
            if (lineAnim != null) lineAnim.cancel();
            lineAnim = ValueAnimator.ofFloat(lineX, to);
            lineAnim.setDuration(280);
            lineAnim.setInterpolator(Archive.EASE);
            lineAnim.addUpdateListener(a -> { lineX = (Float) a.getAnimatedValue(); invalidate(); });
            lineAnim.start();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(MeasureSpec.getSize(wSpec), A.dpi(44));
            for (PhotoView pv : thumbs) {
                pv.measure(MeasureSpec.makeMeasureSpec(A.dpi(38), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(A.dpi(38), MeasureSpec.EXACTLY));
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < thumbs.size(); ++i) {
                final int x = Math.round(i * A.dp(44));
                thumbs.get(i).layout(x, 0, x + A.dpi(38), A.dpi(38));
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (thumbs.isEmpty()) return;
            A.fill(c, A.paint, lineX, A.dpi(41), lineX + A.dpi(38), A.dpi(43), A.accent);
        }
    }

    /** The 44 px index numeral: a vertical slot roll, never a cross-fade. */
    private final class SlotNumber extends View {

        private int number;
        private int previous;
        private float t = 1f;
        private ValueAnimator anim;

        SlotNumber(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        void setNumber(int n) { set(n, false); }

        void roll(int n) { set(n, true); }

        private void set(int n, boolean animate) {
            number = n;
            if (!animate || getWidth() == 0) { t = 1f; invalidate(); return; }
            previous = Math.max(0, number - 1);
            t = 0f;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(220);
            anim.setInterpolator(Archive.EASE);
            anim.addUpdateListener(a -> { t = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        private void draw(Canvas c, int n, float dy) {
            final float size = 44f * getResources().getDisplayMetrics().scaledDensity;
            A.drawEm(c, Archive.pad2(n + 1), 0, A.dp(36) + dy, size,
                    A.monoL, A.text, -0.04f, 0);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            c.clipRect(0, 0, getWidth(), A.dp(46));
            final float h = A.dp(46);
            if (t < 1f) draw(c, previous, -t * h);
            draw(c, number, (1f - t) * h);
            c.restore();
        }
    }

    // ── 02 card ───────────────────────────────────────────────────────────

    /** The trailing card of the 02 strip: the way into the vault. */
    private final class ArchiveEntryCard extends View {
        private final int count;

        ArchiveEntryCard(Context c, int n) {
            super(c);
            count = n;
            setWillNotDraw(false);
            setClickable(true);
            setOnClickListener(v -> openArchive());
        }

        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            A.fill(c, A.paint, 0, 0, w, h, A.bg);
            final Paint p = A.paint;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(A.dark ? 0xFF262629 : 0xFFE5E5E0);
            c.drawRect(A.dp(0.5f), A.dp(0.5f), w - A.dp(0.5f), h - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            final float left = A.dp(12);
            A.drawEm(c, Lang.f("全部 %d 卷 ↗", count), left, A.dp(28),
                    sp(11f), A.monoM, A.accent, 0.01f, 0);
            A.drawEm(c, fitText("进入胶卷档案库", sp(9.5f), A.han, 0.02f, w - A.dp(24)),
                    left, A.dp(50), sp(9.5f), A.han, A.text2, 0.02f, 0);
            A.drawEm(c, "02 · VAULT", left, h - A.dp(12),
                    sp(8.5f), A.mono, A.text3, 0.08f, 0);
        }
    }

    private final class SleeveCard extends View {

        private final Archive A2 = A;
        private final List<Item> items;
        private final int index;
        private Bitmap cover;
        private boolean loading;
        private float pulse;
        private ValueAnimator anim;

        SleeveCard(Context c, List<Item> items, int index) {
            super(c);
            this.items = items;
            this.index = index;
            setWillNotDraw(false);
            setClickable(true);
            setOnLongClickListener(v -> {
                showRollActions(items);
                return true;
            });
            if (!items.isEmpty()) {
                loading = true;
                startPulse();
                load(items.get(0), 220, b -> {
                    loading = false;
                    stopPulse();
                    cover = b;
                    invalidate();
                });
            }
        }

        private void startPulse() {
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(1100);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.addUpdateListener(a -> { pulse = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        private void stopPulse() {
            if (anim != null) { anim.cancel(); anim = null; }
        }

        @Override protected void onDetachedFromWindow() {
            stopPulse();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            final Item first = items.isEmpty() ? null : items.get(0);
            final float w = getWidth(), h = getHeight();
            A.fill(c, A.paint, 0, 0, w, h, A.surface);
            final Paint p = A.paint;
            // One hairline on all four sides. No tinted edge strips, no
            // exposure rail: the only colour on this card is the 5 dp emulsion
            // dot before the roll name.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(A.dark ? 0xFF262629 : 0xFFE5E5E0);
            c.drawRect(A.dp(0.5f), A.dp(0.5f), w - A.dp(0.5f), h - A.dp(0.5f), p);
            p.setStyle(Paint.Style.FILL);

            final String filmId = first == null ? "" : (first.filmId.isEmpty() ? first.film : first.filmId);
            final String rollName = canonicalRollName(titleFor(first)).toUpperCase(Locale.US);
            final boolean known = first != null && !rollName.isEmpty()
                    && !"未标注".equals(rollName) && !"--".equals(rollName);

            final float left = A.dp(14);
            final float right = w - A.dp(11);
            A.drawEm(c, "ARCHIVE · " + (first == null ? "--" : Archive.dayOf(first.added)),
                    left, A.dp(23), sp(9f), A.mono, A.text3, 0.06f, 0);

            // 5 dp matte emulsion swatch, aligned with the roll name; a 1 dp
            // hollow square when the roll was never named.
            final float dotX = left, dotY = A.dp(37.5f);
            if (known) {
                A.fill(c, p, dotX, dotY, dotX + A.dp(5), dotY + A.dp(5),
                        Archive.filmColor(filmId));
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, A.dp(1)));
                p.setColor(A.text3);
                c.drawRect(dotX + A.dp(0.5f), dotY + A.dp(0.5f),
                        dotX + A.dp(4.5f), dotY + A.dp(4.5f), p);
                p.setStyle(Paint.Style.FILL);
            }
            final float titleX = left + A.dp(11);
            A.drawEm(c, fitText(rollName, sp(11.5f), A.monoM, 0.01f,
                            right - A.dp(64) - titleX),
                    titleX, A.dp(44), sp(11.5f), A.monoM, A.text, 0.01f, 0);

            A.drawEm(c, Archive.pad2(items.size()), left, A.dp(66), sp(12.5f), A.monoM, A.text, 0, 0);
            final float nw = A.measureEm(Archive.pad2(items.size()), sp(12.5f), A.monoM, 0);
            A.drawEm(c, "/ 36 EXP", left + nw + A.dp(4), A.dp(66), sp(9.5f), A.mono, A.text3, 0, 0);

            final float coverR = right;
            final float coverL = coverR - A.dp(54);
            final float coverT = A.dp(14);
            A.fill(c, p, coverL, coverT, coverR, coverT + A.dp(54), A.imgPlaceholder);
            if (cover != null) {
                drawCrop(c, cover, coverL, coverT, coverR, coverT + A.dp(54));
            } else if (loading) {
                A.fill(c, p, coverL + A.dp(54) * 0.2f * pulse, coverT + A.dp(50),
                        coverL + A.dp(54) * (0.2f * pulse + 0.3f), coverT + A.dp(52), A.accent);
            }
            // The 3 px stack edge: the second print peeking out behind the first.
            final float edgeL = coverR + A.dp(2);
            A.fill(c, p, edgeL, coverT + A.dp(4), edgeL + A.dp(3), coverT + A.dp(50), A.stackEdge);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, A.dp(1)));
            p.setColor(A.border);
            c.drawRect(edgeL, coverT + A.dp(4), edgeL + A.dp(3), coverT + A.dp(50), p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    /** Offscreen probe: one recipe compare plate at an explicit width. */
    Bitmap probeCompare(Item sample, Bitmap bmp, int wPx) {
        return probeCompare(sample, bmp, null, wPx);
    }

    /** Offscreen probe: 原图 left, an explicit print right. */
    Bitmap probeCompare(Item sample, Bitmap bmp, Bitmap print, int wPx) {
        final ComparePlate plate = new ComparePlate(getContext(), A, sample, new Recipe(), true);
        if (bmp != null) plate.bitmap = bmp;
        if (print != null) plate.finished = print;
        plate.measure(android.view.View.MeasureSpec.makeMeasureSpec(wPx,
                        android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(0,
                        android.view.View.MeasureSpec.UNSPECIFIED));
        final int h = plate.getMeasuredHeight();
        plate.layout(0, 0, wPx, h);
        final Bitmap b = Bitmap.createBitmap(wPx, h, Bitmap.Config.ARGB_8888);
        plate.draw(new Canvas(b));
        return b;
    }

    /** Offscreen probe: a sheet without EditText (its constructor reads
     *  DeviceConfig, which a shell process may not). Same Sheet class, same
     *  insets, same measure. */
    void probeOpenRecipe(Item sample) {
        final Recipe r = new Recipe();
        r.swatches = new int[]{0xFF333333, 0xFF666666, 0xFF999999, 0xFFCCCCCC};
        openRecipeSheet(r, sample);
    }

    /** Offscreen probe: feed an IME height into the open sheet. */
    int[] probeSheetIme(int imePx) {
        if (sheet == null || !sheet.isOpen()) return null;
        sheet.applyIme(Math.max(0, imePx));
        final android.view.ViewGroup.LayoutParams lp = sheet.panel.getLayoutParams();
        return new int[]{sheet.capHeight, lp == null ? -1 : lp.height,
                Math.round(sheet.panel.getTranslationY())};
    }

    /** Offscreen probe: one 02 sleeve card, outside the album. */
    Bitmap probeSleeve(List<Item> items, int wPx, int hPx, Bitmap coverBmp) {
        final SleeveCard card = new SleeveCard(getContext(), items, 0);
        if (coverBmp != null) {
            card.cover = coverBmp;
            card.loading = false;
        }
        card.measure(android.view.View.MeasureSpec.makeMeasureSpec(wPx,
                        android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(hPx,
                        android.view.View.MeasureSpec.EXACTLY));
        card.layout(0, 0, wPx, hPx);
        final Bitmap b = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888);
        card.draw(new Canvas(b));
        return b;
    }

    private String fitText(String s, float size, Typeface face, float tracking, float maxW) {
        if (s == null || s.isEmpty()) return "";
        if (A.measureEm(s, size, face, tracking) <= maxW) return s;
        String cut = s;
        while (cut.length() > 1
                && A.measureEm(cut + "\u2026", size, face, tracking) > maxW) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "\u2026";
    }

    private void drawCrop(Canvas c, Bitmap b, float l, float t, float r, float bt) {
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

    /** The right half of the author's strip: the frame with the recipe on it. */
    private void coverFromStrip(final PhotoView cover, final Recipe r) {
        // **A develop this phone already made is the best cover.** It is the
        // print the sheet shows, and the file is on disk -- no network at all.
        final java.io.File dev = renderFile(r);
        if (dev != null && dev.isFile()) {
            submit(() -> {
                final Bitmap b = android.graphics.BitmapFactory.decodeFile(dev.getAbsolutePath());
                if (b == null) return;
                main.post(() -> cover.setBitmap(b));
            });
            return;
        }
        // **A strip can take 20 s on a slow link.** An empty grey band reads as
        // "no picture"; the pulse says the picture is coming.
        cover.setLoading(true);
        RecipeNet.halves(r.id, new RecipeNet.Back<Bitmap[]>() {
            @Override public void ok(Bitmap[] pair) {
                cover.setLoading(false);
                if (pair == null || pair.length < 2 || pair[1] == null) {
                    cover.setFailed(true);
                    return;
                }
                // **The card used to show the guess too.** Fixing the sheet and
                // leaving this line alone is how the shelf kept a yellow band
                // beside the row that had just opened correctly: the cover is
                // drawn from the strip's right half, and that half was the
                // ColorMatrix fill. The left half is the author's own original
                // -- a photograph -- and the develop that replaces it starts
                // here, one at a time, so the next look at the shelf has the
                // print instead.
                if (flatFill(pair[1])) {
                    cover.setBitmap(pair[0]);
                    developCover(r, pair[0]);
                    return;
                }
                cover.setBitmap(pair[1]);
            }

            @Override public void fail(String why) {
                cover.setLoading(false);
                cover.setFailed(true);
                DebugSink.text("library", "cover " + r.id + ": " + why);
            }
        });
    }

    /** One shelf develop at a time; the sheet's own develop is separate. */
    private boolean coverDevelopBusy;

    /**
     * **The cover becomes the print, in the background.**
     *
     * <p>A shelf of five such rows is five develops (0.4-0.6 s each on the
     * second engine), so one at a time and never a second copy of the same
     * file: the develop lands in `recipe_render/`, and rebuilding the cards
     * reads it from disk. A develop the engine cannot take right now (the
     * canvas is rendering) is simply skipped -- the original stays.
     */
    private void developCover(final Recipe r, final Bitmap src) {
        if (coverDevelopBusy || host == null || r == null || src == null) return;
        coverDevelopBusy = true;
        submit(() -> {
            Bitmap made = null;
            try {
                made = host.developRecipe(r, src, 720);
                if (made != null) writeRender(r, made);
            } finally {
                coverDevelopBusy = false;
            }
            if (made != null) main.post(this::reloadRecipes);
        });
    }

    // ── 03 card ───────────────────────────────────────────────────────────

    private final class RecipeCard extends LinearLayout {

        private final Recipe recipe;
        private final Item sample;
        private final boolean preferSample;
        /** True when this card stands on 我的, not on the public board. */
        private final boolean mineShelf;
        /** True when `sample` is this preset's own frame, not a borrowed one. */
        private final boolean sampleExact;
        private final PhotoView cover;
        private final Swatches swatches;
        private final Label save;
        private final View rule;

        RecipeCard(Context c, Recipe r, Item sample) {
            this(c, r, sample, true, false);
        }

        RecipeCard(Context c, Recipe r, Item sample, boolean preferSample, boolean mineShelf) {
            super(c);
            recipe = r;
            this.sample = sample;
            this.mineShelf = mineShelf;
            this.sampleExact = sample != null && r != null && r.sampleUri != null
                    && !r.sampleUri.isEmpty() && sample.uri != null
                    && r.sampleUri.equals(sample.uri.toString());
            // Its own frame is the cover; otherwise the uploaded one; only a row
            // with neither borrows whatever sits at its index.
            this.preferSample = preferSample && (sampleExact || !(r.remote && r.img));
            setOrientation(VERTICAL);
            setBackground(new ColorDrawable(A.surface));
            setClickable(true);
            setOnClickListener(v -> openRecipeSheet(r, sample, preferSample));
            // **Long press is the shortcut to taking a row off 我的.** Filed
            // here, kept from the index, or published here -- the sheet carries
            // the same two-tap row, this just skips the walk.
            setOnLongClickListener(v -> {
                if (!Recipe.inMyShelf(getContext(), r)) return false;
                confirmRemove(r);
                return true;
            });

            cover = new PhotoView(c, A);
            cover.setBackgroundColor(A.imgPlaceholder);
            // **The card cover is the whole photograph, not a crop of it.**
            // `cover` filled the 3:2 strip by cutting the top and bottom off a
            // 4:3 frame -- the strip and the compare sheet disagreed on what
            // the picture was, which reads as "the sheet cropped my photo".
            // Fit keeps the frame's own ratio and centres it on the card's
            // placeholder grey.
            cover.setFit(true);
            // The band is full again: the same photo, centre-covered and
            // dimmed behind the uncropped frame.
            cover.setMatte(true);
            // The cover is a sample photograph borrowed from the frame strip.
            // When that sample will not open, the recipe's own four colours
            // stand in -- a block of colour reads as a design choice, "ERR"
            // reads as a bug (the 4th card of the 03 index, 2026-12-06).
            cover.setFallbackNumbers(r.swatches);
            addView(cover, new LinearLayout.LayoutParams(-1, A.dpi(116)));
            // **The crop on the card is the recipe's own frame.** It used to be
            // whatever photo sat at this index in *our* strip -- so a card had
            // nothing to do with the recipe it named, and the author's upload
            // was invisible until the sheet was opened. Rows without a strip
            // keep borrowing a local frame, which is all they ever had.
            // **A published row is covered by the picture uploaded with it.**
            // 我的 used to put the borrowed local frame first, so one recipe
            // showed the uploaded photo on 精选 and whatever frame happened to
            // sit at this index on 我的 (the same recipe, two different
            // pictures). The strip only stands in for a row that has none --
            // still unuploaded, or its image post failed. The 999 change that
            // introduced the local-first order was fixing sideways strips; the
            // decode that caused those is fixed at the source since 1.7.8bv,
            // and a cover that disagrees with the board is the worse bug.
            if (sample != null && sampleExact) bind(cover, sample, 760);
            else if (r.remote && r.img) coverFromStrip(cover, r);
            // A borrowed frame is only honest on a row of our own. Somebody
            // else's picture-less row shows its four colours -- the cover
            // must not claim to be a photograph it is not.
            else if (sample != null && (r.mine || !r.remote)) bind(cover, sample, 760);
            // Neither the author's picture nor one of ours: its four colours,
            // not a blank band that reads as a broken image.
            else cover.setFailed(true);

            final LinearLayout meta = new LinearLayout(c);
            meta.setOrientation(VERTICAL);
            meta.setPadding(A.dpi(10), A.dpi(8), A.dpi(10), A.dpi(8));
            addView(meta, new LinearLayout.LayoutParams(-1, -2));

            final LinearLayout top = new LinearLayout(c);
            top.setOrientation(HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            final Label code = label(r.code, sp(8.5f), A.mono, A.text3);
            code.setTrackingEm(0.06f);
            top.addView(code, new LinearLayout.LayoutParams(0, -2, 1f));
            // **The stamp names where the row lives, not what was done to it.**
            // 我的 is the only place "已上传" means anything: you filed it on
            // this phone and it is also on the board. A row on 精选 / 最新 /
            // 热门 came down from the server, so it reads "云端" -- the old
            // unconditional "已上传" told every visitor that they had uploaded
            // somebody else's preset (the card on 精选 and the same card on
            // 我的 were saying two different things about one row). A row kept
            // from the board sits on 我的 but is still somebody's upload, so it
            // reads 云端 there too; only your own published row says 已上传.
            final String stamp = (mineShelf && r.uploaded) ? "已上传"
                    : (r.remote ? "云端" : null);
            if (stamp != null) {
                final boolean mine = "已上传".equals(stamp);
                final Label up = label(stamp, sp(8f), A.monoM, mine ? A.accent : A.text2);
                up.setTrackingEm(0.02f);
                up.setPadding(A.dpi(4), A.dpi(1), A.dpi(4), A.dpi(2));
                up.setBorder(mine ? A.accent : A.text3, A.dp(1));
                final LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, -2);
                ulp.rightMargin = A.dpi(6);
                top.addView(up, ulp);
            }
            swatches = new Swatches(c, A);
            swatches.setColors(r.swatches, false);
            top.addView(swatches, new LinearLayout.LayoutParams(A.dpi(26), A.dpi(4)));
            meta.addView(top, new LinearLayout.LayoutParams(-1, -2));

            final Label title = label(r.title, sp(11f), A.monoM, A.text);
            title.setUppercase(true);
            title.setTrackingEm(-0.01f);
            title.setSingleLine(true);
            final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = A.dpi(4);
            meta.addView(title, tlp);

            final Label sub = label(r.base + " · " + r.author, sp(9f), A.mono, A.text3);
            sub.setSingleLine(true);
            final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = A.dpi(3);
            meta.addView(sub, slp);

            rule = new View(c);
            rule.setBackground(new ColorDrawable(A.hairline));
            addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, A.dpi(1))));

            final LinearLayout actions = new LinearLayout(c);
            actions.setOrientation(HORIZONTAL);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            actions.setPadding(A.dpi(10), A.dpi(6), A.dpi(10), A.dpi(6));
            // △ hollow = not liked by this install yet, ▲ solid + accent = liked.
            final String mark = r.liked ? "▲ " : "△ ";
            final Label use = label(r.uses > 0 ? mark + r.uses : mark + "点赞",
                    sp(10.5f), A.mono, r.liked ? A.accent : A.text2);
            // **The card's △ counts a like; it does not apply the recipe.**
            // 套用 was both things at once -- pressing it developed the frame
            // and bumped the counter -- and a number that moves when you use a
            // preset is not a like. 应用 lives in the sheet, one tap deeper.
            use.setOnClickListener(v -> {
                likeRecipe(r);
                use.setText((r.liked ? "▲ " : "△ ") + (r.uses > 0 ? "" + r.uses : "点赞"));
                use.setColor(r.liked ? A.accent : A.text2);
            });
            actions.addView(use, new LinearLayout.LayoutParams(0, -2, 1f));
            save = label(r.saved ? "■ 已收藏" : "□ 收藏", sp(10f), A.mono,
                    r.saved ? A.accent : A.text2);
            save.setOnClickListener(v -> {
                Recipe.setSaved(getContext(), r, !r.saved);
                save.setText(r.saved ? "■ 已收藏" : "□ 收藏");
                save.setColor(r.saved ? A.accent : A.text2);
                refreshShelf();
                toast(r.saved ? "已收藏 · " + r.title : "已移出收藏 · " + r.title);
            });
            actions.addView(save);
            addView(actions, new LinearLayout.LayoutParams(-1, -2));
        }

        void setCoverHeight(int h) {
            cover.setLayoutParams(new LinearLayout.LayoutParams(-1, h));
        }
    }

    /**
     * The two grades behind the compare plate, and now behind the uploaded
     * strip as well: **whatever the plate draws is what leaves the phone**, so
     * the reader sees the picture the uploader saw.
     */
    private static android.graphics.ColorMatrix gradeMatrix(Recipe r) {
        final android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
        // **Every number is clamped before it is used.** `tempK` is documented
        // -1..1, but a preset filed before the nine numbers were scaled carries
        // the optical temperature itself (10.4), and `1 - 0.18 * 10.4` is
        // negative: a blue gain below zero clips the blue channel to nothing and
        // turns the whole half solid yellow -- measured (255,255,1) corner to
        // corner on the row that reported it. `ev` is a camera EV that reaches
        // +4 against a ±3 field. A guess that cannot be right is worse than one
        // that is merely approximate.
        final float tempK = Math.max(-1f, Math.min(1f, r.tempK));
        final float ev = Math.max(-3f, Math.min(3f, r.ev));
        m.setSaturation(Math.max(0.2f, 1f + Math.max(-1f, Math.min(1f, r.sat))));
        final float k = 1f + r.contrast;
        m.postConcat(new android.graphics.ColorMatrix(new float[]{
                k, 0, 0, 0, (1f - k) * 128f,
                0, k, 0, 0, (1f - k) * 128f,
                0, 0, k, 0, (1f - k) * 128f,
                0, 0, 0, 1, 0}));
        final float gain = (float) Math.pow(2.0, ev);
        final float warm = tempK * 0.18f;
        m.postConcat(new android.graphics.ColorMatrix(new float[]{
                gain * (1f + warm), 0, 0, 0, 0,
                0, gain, 0, 0, 0,
                0, 0, gain * Math.max(0.05f, 1f - warm), 0, 0,
                0, 0, 0, 1, 0}));
        return m;
    }

    // ── RAW / RECIPE compare plate ────────────────────────────────────────

    private final class ComparePlate extends View {

        private final Archive A2 = A;
        private final Recipe recipe;
        private final Item sample;
        /** True when the card handed us its own frame (not the album hero). */
        private final boolean local;
        /**
         * A public row whose author never attached a picture.
         *
         * <p>Without this the plate borrowed a local frame and showed *the
         * reader's own* photograph where the uploader's pair belongs -- two
         * different people looking at one preset each saw their own picture
         * and concluded the upload had worked. An empty plate that says why is
         * the honest answer.
         */
        private final boolean authorOnly;
        /** Display ratio (EXIF already applied) known before any bitmap lands. */
        private float ratio = 1.5f;
        private boolean logged;
        private Bitmap bitmap;
        /** This frame's own print, when one exists: the real right half. */
        private Bitmap finished;
        /** The author's two frames, when this row carries a strip. */
        private Bitmap stripBefore, stripAfter;
        private boolean stripAsked;
        /** The author's pair did not arrive: say so instead of borrowing. */
        private boolean stripFailed;
        /**
         * **Developed on this phone, from the strip's own original.**
         *
         * <p>A row whose author never exported the frame has no print, and the
         * ColorMatrix that stood in for one is a guess -- at a preset's own
         * numbers it came out solid yellow. This is the real develop, and it
         * outranks the strip's right half wherever it exists.
         */
        private Bitmap rendered;
        /** The strip's right half was one flat fill: a guess, not a print. */
        private boolean stripFake;
        private boolean developAsked;
        private int developTries;
        private boolean developFailed;
        private Library lib;
        /** Told whenever {@link #claim()} changes, so the sheet's line agrees. */
        private Runnable onClaim;
        private final Paint plain = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private float split = 0.5f;
        /** Where the current gesture started, and where the divider was. */
        private float downX, downY, downSplit;
        /** The plate owns this gesture (started on the handle, or proved horizontal). */
        private boolean claimed;
        private final int slop =
                android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
        private final Paint graded = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        /** The picture's own box inside the plate; the divider and badges bind to it. */
        private final RectF imageRect = new RectF();

        ComparePlate(Context c, Archive A, Item sample, Recipe r, boolean local) {
            this(c, A, sample, r, local, false);
        }

        ComparePlate(Context c, Archive A, Item sample, Recipe r, boolean local,
                     boolean authorOnly) {
            super(c);
            this.sample = sample;
            this.local = local;
            this.authorOnly = authorOnly;
            recipe = r;
            this.ratio = displayRatio();
            graded.setColorFilter(new android.graphics.ColorMatrixColorFilter(gradeMatrix(r)));
            setWillNotDraw(false);
        }

        void bind(Library lib, Item sample) {
            this.lib = lib;
            // **One develop is enough for a session.** The file it leaves is the
            // recipe on this very photograph; a second look decodes it instead.
            loadStoredRender();
            // **A local sample is the photograph, the strip is a JPEG of it.**
            // The sheet of a 我的 card must show this install's own frame; the
            // uploaded pair is only for rows that have no local frame at all.
            if (!local) loadStrip();
            // **A public row has exactly one honest picture: the author's.**
            // It used to fall back to *this install's* frame whenever the
            // download was slow, so two people looking at one preset each saw
            // their own photograph and believed the upload had worked.
            if (authorOnly || !local || sample == null) { invalidate(); return; }
            // **原图 on the left, 成片 on the right.** The card used to put a
            // ColorMatrix of the same bitmap on the right, which is a guess at
            // the grade; a frame that has been through the darkroom already has
            // the real print on disk, so show that. A frame without one keeps
            // the approximation (and the note under the plate says so).
            lib.load(sample.uri, sample, 1200,
                    b -> { bitmap = b; requestLayout(); invalidate(); });
            if (sample.picture != null) {
                lib.load(sample.picture, sample, 1200, b -> {
                    if (b != null) { finished = b; requestLayout(); invalidate(); }
                });
            }
        }

        /**
         * **The plate is as tall as the photograph, not as tall as the sheet.**
         *
         * <p>The width is the sheet body's; the height follows the picture's own
         * display ratio (EXIF-rotated 90/270 included), capped at
         * {@code min(38 % of the screen, 340 dp)} so the 2×3 ledger and the
         * footer stay inside one screen. A portrait locks its height to that cap
         * and shrinks its width, centred; a panorama keeps the full width and
         * its true height, with a 120 dp minimum touch area around it.
         */
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            // **AT_MOST still owes the parent its size.** A wrap-content plate
            // in a scroller arrives AT_MOST; taking the full size here and then
            // re-deriving the height from a 0.75 photograph is how the sheet
            // ended up taller than the window it lives in.
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.EXACTLY || w <= 0) {
                w = Math.min(w > 0 ? w : A.dpi(320), A.dpi(360));
            }
            final float r = Math.max(0.05f, displayRatio());
            final float maxH = maxPlateHeight();
            float ph = w / r;
            if (ph > maxH) ph = maxH;
            final int viewH = Math.max(A.dpi(120), Math.round(ph));
            setMeasuredDimension(w, viewH);
        }

        /** Display width / height, EXIF already applied by the source ratios. */
        private float displayRatio() {
            final Bitmap b = stripBefore != null ? stripBefore
                    : bitmap != null ? bitmap : finished;
            if (b != null && b.getHeight() > 0) return b.getWidth() / (float) b.getHeight();
            if (sample != null) {
                if (sample.ratioW > 0 && sample.ratioH > 0) {
                    return sample.ratioW / (float) sample.ratioH;
                }
                if (sample.width > 0 && sample.height > 0) {
                    return sample.width / (float) sample.height;
                }
            }
            return 1.5f;
        }

        private float maxPlateHeight() {
            final float screen = getResources().getDisplayMetrics().heightPixels;
            return Math.min(screen * 0.38f, A.dp(340f));
        }

        /** Centre the true-aspect picture inside the plate; never crop it. */
        private void computeImageRect(float w, float h) {
            final float r = Math.max(0.05f, displayRatio());
            final float maxH = maxPlateHeight();
            float pw = w;
            float ph = pw / r;
            if (ph > maxH) {
                ph = maxH;
                pw = ph * r;
            }
            final float left = (w - pw) * 0.5f;
            final float top = (h - ph) * 0.5f;
            imageRect.set(left, top, left + pw, top + ph);
        }

        /** What the right half is, in the sheet's own words. */
        String claim() {
            if (authorOnly) return "作者未附对比图";
            if (local && finished != null) return "成片 · 本机冲印";
            if (rendered != null) return "按配方现冲";
            if (!local && stripAfter != null) return "作者对比图";
            if (developAsked) return "正在冲印…";
            if (developFailed) return "按配方冲印失败";
            if (!local && stripFailed) return "对比图载入失败";
            return "近似预演 · 成片以暗房为准";
        }

        private void claimChanged() {
            if (onClaim != null) onClaim.run();
        }

        /** A right half that is one flat fill is a fill, not a photograph. */
        private static boolean flatHalf(Bitmap b) {
            return flatFill(b);
        }

        private void loadStoredRender() {
            if (local || lib == null || recipe == null) return;
            final java.io.File f = lib.renderFile(recipe);
            if (f == null || !f.isFile()) return;
            lib.submit(() -> {
                final Bitmap b = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
                if (b == null) return;
                lib.main.post(() -> {
                    rendered = b;
                    claimChanged();
                    requestLayout();
                    invalidate();
                });
            });
        }

        /**
         * **Develop the recipe here, at 720.** One develop covers both halves:
         * the strip's left half is the author's original, the recipe is the
         * preset, and the engine does the rest -- the same builders the canvas
         * and the export use, so this cannot drift from them.
         */
        private void askDevelop() {
            if (developAsked || developFailed || developTries >= 4) return;
            final Bitmap src = stripBefore != null ? stripBefore : (local ? bitmap : null);
            if (src == null || lib == null || recipe == null) return;
            developAsked = true;
            ++developTries;
            claimChanged();
            lib.submit(() -> {
                final Bitmap b = lib.host == null ? null : lib.host.developRecipe(recipe, src, 720);
                lib.main.post(() -> {
                    developAsked = false;
                    if (b == null) {
                        // A canvas render may simply have been in the way; a
                        // develop is a few hundred milliseconds, so ask again.
                        if (developTries < 4) postDelayed(this::askDevelop, 900);
                        else developFailed = true;
                        claimChanged();
                        invalidate();
                        return;
                    }
                    rendered = b;
                    lib.writeRender(recipe, b);
                    claimChanged();
                    requestLayout();
                    invalidate();
                });
            });
        }

        /** **One line per sheet, on the draw that finally has a picture.**
         *  The numbers that decide whether a portrait is upright and uncropped:
         *  the bitmap the plate got, the ratio it measured, and the rect it
         *  painted into. Memory-only (DebugSink ring), never uploaded. */
        private void logOnce(float w, float h) {
            if (logged || bitmap == null) return;
            logged = true;
            DebugSink.text("compare", "sample=" + (sample == null ? "null" : sample.name)
                    + " local=" + local
                    + " bmp=" + bitmap.getWidth() + "x" + bitmap.getHeight()
                    + " print=" + (finished == null ? "null"
                            : finished.getWidth() + "x" + finished.getHeight())
                    + " strip=" + (stripBefore == null ? "null"
                            : stripBefore.getWidth() + "x" + stripBefore.getHeight())
                    + " view=" + Math.round(w) + "x" + Math.round(h)
                    + " ratio=" + String.format(java.util.Locale.US, "%.3f", displayRatio())
                    + " rect=" + Math.round(imageRect.left) + "," + Math.round(imageRect.top)
                    + "," + Math.round(imageRect.right) + "," + Math.round(imageRect.bottom));
        }

        /**
         * The uploader's pair, if the row has one.
         *
         * <p>One request, one JPEG: left half is the original, right half the
         * graded frame. Split in memory so the slider keeps its exact
         * clip-at-split semantics. A miss is not an error -- the plate falls
         * back to the local ColorMatrix preview, which is what every row had
         * before the strips existed.
         */
        private void loadStrip() {
            if (stripAsked || !recipe.remote || !recipe.img || recipe.id.isEmpty()) return;
            stripAsked = true;
            RecipeNet.halves(recipe.id, new RecipeNet.Back<Bitmap[]>() {
                @Override public void ok(Bitmap[] pair) {
                    if (pair == null || pair.length < 2) return;
                    stripBefore = pair[0];
                    stripAfter = pair[1];
                    stripFailed = false;
                    // **A right half that is one flat fill is a guess, not a
                    // print.** Every strip built by the ColorMatrix fallback is
                    // (the yellow one measured sd 0.6 over 255). The left half is
                    // the author's original, so it is also the source the develop
                    // needs: drop the fake and develop it here.
                    stripFake = flatHalf(stripAfter);
                    if (stripFake) {
                        stripAfter = null;
                        askDevelop();
                    }
                    claimChanged();
                    requestLayout();
                    invalidate();
                }

                @Override public void fail(String why) {
                    stripFailed = true;
                    requestLayout();
                    invalidate();
                    DebugSink.text("library", "strip " + recipe.id + ": " + why);
                }
            });
        }


        @Override protected void onDraw(Canvas c) {
            final float w = getWidth(), h = getHeight();
            // The sheet's own colour outside the picture; the photograph is the
            // only thing inside imageRect.
            A.fill(c, A.paint, 0, 0, w, h, A.surface);
            computeImageRect(w, h);
            logOnce(w, h);
            A.fill(c, A.paint, imageRect.left, imageRect.top,
                    imageRect.right, imageRect.bottom, A.imgPlaceholder);

            // **Ours only on our own row.** A public row draws the author's
            // halves and nothing else; our frame is not a stand-in for them.
            final Bitmap left = stripBefore != null ? stripBefore
                    : (local ? bitmap : null);
            // **The real print first, then the develop this phone made, then
            // the author's strip.** A local frame's own export is the best of
            // the three; the strip is the author's and is only ever used when it
            // is a picture (a flat fill was dropped in `ok`).
            final Bitmap right = local && finished != null ? finished
                    : rendered != null ? rendered
                    : stripAfter != null ? stripAfter
                    : (local ? bitmap : null);
            final float sx = imageRect.left + imageRect.width() * split;
            if (left == null || right == null) {
                // Above the handle, not under it.
                A.drawText(c, authorOnly ? "作者未附对比图"
                                : developAsked ? "正在冲印…"
                                : developFailed ? "按配方冲印失败"
                                : !local ? (stripFailed ? "对比图载入失败" : "对比图载入中…")
                                : "NO SAMPLE", imageRect.centerX(),
                        imageRect.top + imageRect.height() * 0.16f + A.dp(4),
                        sp(10f), A.mono, A.text3, Paint.Align.CENTER);
            } else {
                // **A print is not the same box as its frame.** A developed
                // JPEG can carry the rebate or a crop, so its ratio differs
                // from the original's; cover fills the same rect and trims the
                // edge rather than letterboxing half the plate. The left half
                // is always the frame itself, fitted, never cropped.
                final boolean same = right == left;
                c.save();
                c.clipRect(imageRect.left, imageRect.top, sx, imageRect.bottom);
                drawPhoto(c, left, imageRect, plain, false);
                c.restore();
                c.save();
                c.clipRect(sx, imageRect.top, imageRect.right, imageRect.bottom);
                drawPhoto(c, right, imageRect, same ? graded : plain, !same);
                c.restore();
            }

            // Divider and handle ride the picture's own box, never the padding.
            A.fill(c, A.paint, sx - A.dp(0.5f), imageRect.top,
                    sx + A.dp(0.5f), imageRect.bottom, 0xFFFFFFFF);
            final float hy = imageRect.centerY();
            A.fill(c, A.paint, sx - A.dp(11), hy - A.dp(11),
                    sx + A.dp(11), hy + A.dp(11), 0xFFFFFFFF);
            A.drawText(c, "◁ ▷", sx, hy + A.dp(3), sp(9f), A.sym, 0xFF111111,
                    Paint.Align.CENTER);

            final float badgeT = imageRect.top + A.dp(8);
            A.fill(c, A.paint, imageRect.left + A.dp(9), badgeT,
                    imageRect.left + A.dp(9) + A.dp(62), badgeT + A.dp(15), 0xBF000000);
            A.drawText(c, "ORIGINAL", imageRect.left + A.dp(13), badgeT + A.dp(11),
                    sp(9f), A.mono, 0xFFFFFFFF);
            A.fill(c, A.paint, imageRect.right - A.dp(9) - A.dp(48), badgeT,
                    imageRect.right - A.dp(9), badgeT + A.dp(15), A.accent);
            A.drawText(c, "RECIPE", imageRect.right - A.dp(13), badgeT + A.dp(11),
                    sp(9f), A.mono, A.onAccent, Paint.Align.RIGHT);
        }

        /**
         * **The divider is a handle, not the whole plate.**
         *
         * <p>The plate lives inside the sheet's vertical scroll, and the first
         * version claimed every DOWN: a finger anywhere on the picture moved the
         * divider (a tap at the right edge threw it there), and the sheet could
         * not be scrolled from the picture -- which is most of the sheet.
         *
         * <p>Now a finger that lands on the divider takes the gesture at DOWN;
         * anywhere else the drag has to prove it is horizontal before the plate
         * takes it, and a vertical drag is left to the scroll. Once the plate
         * owns a gesture the scroll is locked out until the finger lifts.
         */
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = e.getX();
                    downY = e.getY();
                    downSplit = split;
                    computeImageRect(getWidth(), getHeight());
                    final float sx = imageRect.left + imageRect.width() * split;
                    // 26 dp around the divider, plus 16 dp outside each picture
                    // edge so 0 % and 100 % stay reachable on a narrow portrait.
                    claimed = Math.abs(downX - sx) <= A.dp(26)
                            || (downX >= imageRect.left - A.dp(16f) && downX <= imageRect.left)
                            || (downX >= imageRect.right && downX <= imageRect.right + A.dp(16f));
                    if (claimed) hold(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    final float dx = e.getX() - downX;
                    final float dy = e.getY() - downY;
                    if (!claimed) {
                        if (Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                        // Horizontal and decisive, or it belongs to the scroll.
                        if (Math.abs(dx) <= Math.abs(dy) * 1.2f) return true;
                        claimed = true;
                        hold(true);
                    }
                    computeImageRect(getWidth(), getHeight());
                    split = Math.max(0f, Math.min(1f,
                            downSplit + dx / Math.max(1f, imageRect.width())));
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (claimed) hold(false);
                    claimed = false;
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }

        /** FIT keeps every pixel; COVER fills the box and trims the edge. */
        private void drawPhoto(Canvas c, Bitmap b, RectF dst, Paint p, boolean cover) {
            if (b == null || b.isRecycled()) return;
            final float bw = b.getWidth(), bh = b.getHeight();
            if (bw <= 0 || bh <= 0) return;
            final float s = cover
                    ? Math.max(dst.width() / bw, dst.height() / bh)
                    : Math.min(dst.width() / bw, dst.height() / bh);
            final float dw = bw * s, dh = bh * s;
            final float l = dst.left + (dst.width() - dw) * 0.5f;
            final float t = dst.top + (dst.height() - dh) * 0.5f;
            c.drawBitmap(b, null, new RectF(l, t, l + dw, t + dh), p);
        }

        /** Keep the sheet's scroll out of a gesture the plate owns. */
        private void hold(boolean on) {
            final android.view.ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(on);
        }
    }

    // ── dev probe only (no shipping code path calls this) ────────────────

    /** Puts every animated layer at its settled position for an offscreen draw. */
    void probeSettle() {
        if (page != null) { page.animate().cancel(); page.setAlpha(1f); }
        final View[] blocks = {sec01, sec02, sec03};
        for (View v : blocks) {
            if (v == null) continue;
            v.animate().cancel();
            v.setAlpha(1f);
            v.setTranslationY(0f);
        }
        if (fullIndex != null) {
            fullIndex.animate().cancel();
            fullIndex.setTranslationX(0f);
        }
        if (wall != null) {
            wall.animate().cancel();
            wall.setTranslationX(0f);
        }
        if (table != null) {
            table.animate().cancel();
            table.setAlpha(1f);
            table.setTranslationY(0f);
            table.probeSettle();
        }
        if (sheet != null && sheet.isOpen()) {
            sheet.panel.animate().cancel();
            sheet.panel.setTranslationY(0f);
            sheet.scrim.setAlpha(1f);
        }
        applyRhythm();
    }

    // ── facts about a frame ───────────────────────────────────────────────

    private final Map<String, int[]> realSizes = new HashMap<>();
    private final java.util.Set<String> sniffing = new java.util.HashSet<>();

    /** The file's own pixel box, read from its header, never from the thumbnail. */
    private void ensureSize(final Item it) {
        if (it == null || it.width > 0) return;
        final String key = keyOf(it.uri);
        if (realSizes.containsKey(key) || sniffing.contains(key)) return;
        sniffing.add(key);
        submit(() -> {
            int[] got = null;
            try {
                final BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                java.io.InputStream in = getContext().getContentResolver().openInputStream(it.uri);
                if (in != null) {
                    try { BitmapFactory.decodeStream(in, null, o); } finally { in.close(); }
                }
                int w = o.outWidth, h = o.outHeight;
                if (w > 0 && h > 0) {
                    try {
                        final android.media.ExifInterface ex = new android.media.ExifInterface(
                                getContext().getContentResolver().openInputStream(it.uri));
                        final int or = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                                android.media.ExifInterface.ORIENTATION_NORMAL);
                        if (or == 6 || or == 8) { final int t = w; w = h; h = t; }
                    } catch (Throwable ignore) {
                        DebugSink.text("library", "exif " + it.name);
                    }
                    got = new int[]{w, h};
                }
            } catch (Throwable t) {
                DebugSink.text("library", "sniff " + it.name + ": " + t);
            }
            final int[] result = got;
            main.post(() -> {
                sniffing.remove(key);
                if (result != null) realSizes.put(key, result);
                if (it == currentHero()) updateHeroMeta(it);
            });
        });
    }

    private int[] sizeOf(Item it) {
        if (it == null) return null;
        if (it.width > 0 && it.height > 0) return new int[]{it.width, it.height};
        return realSizes.get(keyOf(it.uri));
    }

    private String ratioOf(Item it) {
        if (it == null) return "--";
        final int[] s = sizeOf(it);
        if (s != null) return Archive.ratioText(s[0], s[1]);
        if (it.ratioW > 0 && it.ratioH > 0) return Archive.ratioText(it.ratioW, it.ratioH);
        return "--";
    }

    private String dimOf(Item it) {
        final int[] s = sizeOf(it);
        return s == null ? "--" : Archive.dimText(s[0], s[1]);
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "").toUpperCase(Locale.US);
    }

    private static boolean hasAny(String hay, String... needles) {
        for (String n : needles) if (hay.contains(n)) return true;
        return false;
    }

    /** `C200`, `FUJI C200` and `FUJIFILM C200` are one roll. */
    private static String canonicalRollName(String s) {
        if (s == null) return "";
        String t = s.trim().replaceAll("\\s+", " ").toUpperCase(Locale.US);
        if (t.isEmpty()) return t;
        if (t.equals("FUJI")) t = "FUJIFILM";
        else if (t.startsWith("FUJI ")) t = "FUJIFILM " + t.substring(5);
        if (t.startsWith("FUJIFILM") || t.startsWith("KODAK") || t.startsWith("ILFORD")
                || t.startsWith("CINESTILL") || t.startsWith("CINSTILL")
                || t.startsWith("KONICA") || t.startsWith("AGFA")
                || t.startsWith("LOMO") || t.startsWith("SPEKTRALAB")) return t;
        final String k = t.replaceAll("[^A-Z0-9]", "");
        if (hasAny(k, "C200", "SUPERIA", "VELVIA", "PROVIA", "ASTIA", "PRO400H",
                "ACROS", "NEOPAN", "ETERNA", "FORTIA", "INDUSTRIAL")) return "FUJIFILM " + t;
        if (hasAny(k, "PORTRA", "EKTAR", "GOLD", "ULTRAMAX", "COLORPLUS", "TRIX",
                "TMAX", "EKTACHROME", "ELITE", "VISION", "DOUBLEX", "ROYAL",
                "PROIMAGE")) return "KODAK " + t;
        if (hasAny(k, "HP5", "FP4", "DELTA", "XP2", "PANF", "SFX", "MULTIGRADE",
                "ORTHO")) return "ILFORD " + t;
        if (hasAny(k, "800T", "400D", "50D", "BWXX")) return "CINESTILL " + t;
        return t;
    }

    private String titleFor(Item it) {
        if (it == null) return "";
        final String grouped = rollGroupOf(it);
        if (!grouped.isEmpty()) return canonicalRollName(grouped);
        if (!it.film.isEmpty()) return canonicalRollName(it.film);
        if (!it.filmId.isEmpty()) return canonicalRollName(pretty(it.filmId));
        return "未标注";
    }

    private static String rollGroupKey(Item it) {
        if (it == null) return "";
        if ("export".equals(it.source) && it.name != null && !it.name.isEmpty())
            return "e|" + it.name;
        if (it.sid != 0L) return "s|" + it.sid;
        return it.uri == null ? "" : "u|" + it.uri.toString();
    }

    private void ensureRollGroups() {
        if (rollGroupsLoaded) return;
        rollGroupsLoaded = true;
        try {
            final String raw = getContext().getSharedPreferences("ui", Context.MODE_PRIVATE)
                    .getString(ROLL_GROUPS_PREF, "");
            if (raw == null || raw.isEmpty()) return;
            final org.json.JSONObject o = new org.json.JSONObject(raw);
            final java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                final String k = keys.next();
                final String v = o.optString(k, "");
                if (k != null && !k.isEmpty() && v != null && !v.isEmpty())
                    rollGroups.put(k, v);
            }
        } catch (Throwable t) {
            DebugSink.text("library", "roll groups read: " + t);
        }
    }

    private void persistRollGroups() {
        try {
            final org.json.JSONObject o = new org.json.JSONObject();
            for (Map.Entry<String, String> e : rollGroups.entrySet()) o.put(e.getKey(), e.getValue());
            getContext().getSharedPreferences("ui", Context.MODE_PRIVATE).edit()
                    .putString(ROLL_GROUPS_PREF, o.toString()).apply();
        } catch (Throwable t) {
            DebugSink.text("library", "roll groups write: " + t);
        }
    }

    private String rollGroupOf(Item it) {
        if (it == null) return "";
        ensureRollGroups();
        final String v = rollGroups.get(rollGroupKey(it));
        return v == null ? "" : v;
    }

    /** Long-press on a 02 sleeve card: 改分组 / 删除整卷. */
    private void showRollActions(final List<Item> items) {
        if (items == null || items.isEmpty()) return;
        final String roll = canonicalRollName(titleFor(items.get(0)));
        if (sheet != null) sheet.close(false);
        final Sheet s = new Sheet(getContext());
        sheet = s;
        s.header("胶卷选项", A.text3);
        final Label name = label(roll, sp(15f), A.monoM, A.text);
        name.setBold(true);
        name.setPadding(0, A.dpi(10), 0, A.dpi(4));
        s.content.addView(name);
        final Label count = label(Lang.f("%d 张 · 长按胶卷分类", items.size()),
                sp(10.5f), A.mono, A.text3);
        count.setPadding(0, 0, 0, A.dpi(10));
        s.content.addView(count);
        s.content.addView(hairline());
        final Label rg = label("改分组…", sp(14f), A.han, A.text);
        rg.setPadding(0, A.dpi(14), 0, A.dpi(14));
        rg.setOnClickListener(v -> {
            if (sheet == s) s.close(false);
            promptRollGroup(items, roll);
        });
        s.content.addView(rg);
        s.content.addView(hairline());
        final Label del = label(Lang.f("删除整卷 · %d 张", items.size()),
                sp(14f), A.han, A.accent);
        del.setPadding(0, A.dpi(14), 0, A.dpi(14));
        del.setOnClickListener(v -> {
            if (sheet == s) s.close(false);
            confirmDeleteRoll(items, roll);
        });
        s.content.addView(del);
        s.footer.addView(button("取消", false, () -> { if (sheet == s) s.close(false); }),
                new LinearLayout.LayoutParams(-1, A.dpi(44)));
        s.show();
    }

    private void promptRollGroup(final List<Item> items, final String current) {
        if (sheet != null) sheet.close(false);
        final Sheet s = new Sheet(getContext());
        sheet = s;
        s.header("改分组", A.accent);
        final Label now = label(current, sp(14f), A.monoM, A.text);
        now.setBold(true);
        now.setPadding(0, A.dpi(8), 0, A.dpi(4));
        s.content.addView(now);
        final Label note = label("同一分组名的照片会合到一卷。输入已有胶卷名即可合并。",
                sp(11f), A.han, A.text2);
        note.setPadding(0, 0, 0, A.dpi(14));
        s.content.addView(note);
        final EditText input = field("");
        input.setText(current);
        input.setSelection(input.getText().length());
        s.content.addView(input, new LinearLayout.LayoutParams(-1, -2));
        s.footer.addView(button("取消", false, () -> { if (sheet == s) s.close(false); }),
                new LinearLayout.LayoutParams(0, A.dpi(44), 1f));
        final LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, A.dpi(44), 1.4f);
        slp.leftMargin = A.dpi(10);
        final Label save = button("保存", true, null);
        save.setOnClickListener(v -> {
            String name = input.getText() == null ? "" : input.getText().toString().trim();
            if (name.isEmpty()) { toast("分组名不能为空"); return; }
            name = canonicalRollName(name);
            final boolean changed = applyRollGroup(items, name);
            if (sheet == s) s.close(false);
            toast(changed ? Lang.f("已改分组 · %s（%d 张）", name, items.size())
                    : Lang.t("分组没有变化"));
        });
        s.footer.addView(save, slp);
        s.show();
    }

    /** Write a group name onto every item that does not already carry it. */
    private boolean applyRollGroup(final List<Item> items, final String wanted) {
        if (items == null || items.isEmpty() || wanted == null || wanted.isEmpty()) return false;
        final String name = canonicalRollName(wanted);
        ensureRollGroups();
        boolean changed = false;
        for (Item it : items) {
            final String key = rollGroupKey(it);
            if (key.isEmpty()) continue;
            if (name.equals(rollGroups.get(key))) continue;
            rollGroups.put(key, name);
            changed = true;
        }
        if (changed) {
            persistRollGroups();
            fillSleeves();
            if (archive != null && archive.isOpen()) archive.dataChanged();
        }
        return changed;
    }

    private void forgetRollGroups(final List<Item> items) {
        ensureRollGroups();
        boolean changed = false;
        if (items != null) for (Item it : items) {
            final String key = rollGroupKey(it);
            if (!key.isEmpty() && rollGroups.remove(key) != null) changed = true;
        }
        if (changed) persistRollGroups();
    }

    private void confirmDeleteRoll(final List<Item> items, final String roll) {
        if (items == null || items.isEmpty()) return;
        new android.app.AlertDialog.Builder(getContext())
                .setTitle(Lang.f("删除整卷「%s」？", roll))
                .setMessage(Lang.f("会删除这一卷的 %d 张照片，无法恢复。", items.size()))
                .setNegativeButton(Lang.t("取消"), null)
                .setPositiveButton(Lang.t("删除"), (d, w) -> deleteItemsNow(items, null))
                .show();
    }

    /** Route a deletion through the host and refresh both 02 surfaces afterwards. */
    private void deleteItemsNow(final List<Item> items, final Runnable done) {
        host.deleteItems(items, () -> {
            forgetRollGroups(items);
            fillSleeves();
            if (archive != null && archive.isOpen()) archive.dataChanged();
            if (done != null) done.run();
        });
    }


    private String badgeFor(Item it) {
        final String t = norm(titleFor(it));
        if (t.isEmpty() || "未标注".equals(t)) return "UNTAGGED";
        String s = shortFilm(titleFor(it)).toUpperCase(Locale.US)
                .replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "UNTAGGED";
        if (s.contains("HP5")) return "HP5+";
        if (s.startsWith("TRI X")) return s.replace("TRI X", "TRI-X");
        if (s.startsWith("T MAX")) return s.replace("T MAX", "T-MAX");
        if (s.contains("C200")) return "C200";
        return s;
    }

    private String subtitleForHero(Item it) {
        if (it == null) return "";
        final String title = norm(titleFor(it));
        String sub = it.printId.isEmpty() ? "" : pretty(it.printId);
        if (sub.isEmpty() && !it.filmId.isEmpty()) sub = pretty(it.filmId);
        final String cand = norm(sub);
        if (sub.isEmpty() || cand.equals(title) || cand.contains(title) || title.contains(cand)) {
            return "SPEKTRA ENGINE";
        }
        return sub;
    }

    private static String shortFilm(String s) {
        if (s == null || s.isEmpty()) return "";
        final String[] w = s.trim().split("\\s+");
        if (w.length <= 1) return s;
        final StringBuilder b = new StringBuilder();
        for (int i = 1; i < w.length; ++i) {
            if (i > 1) b.append(' ');
            b.append(w[i]);
        }
        return b.toString();
    }

    private static String pretty(String id) {
        if (id == null) return "";
        return id.replace("fotu:", "").replace('-', ' ').replace('_', ' ')
                .trim().toUpperCase(Locale.US);
    }

    private static String isoFor(String filmId) {
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US);
        final String[] keys = {"100", "125", "160", "200", "400", "800", "1600", "3200", "50"};
        for (String k : keys) {
            if (id.endsWith(k) || id.contains("_" + k) || id.contains(k + "_")) return k;
        }
        return "—";
    }

    private static String baseTempFor(String filmId) {
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US);
        if (id.contains("800t") || id.contains("100t") || id.contains("320t")
                || id.contains("64t") || id.contains("160t") || id.contains("500t")) return "3200K";
        if (id.contains("250d") || id.contains("500d") || id.contains("50d")
                || id.contains("200d") || id.contains("100d")) return "5600K";
        return "5500K";
    }
}
