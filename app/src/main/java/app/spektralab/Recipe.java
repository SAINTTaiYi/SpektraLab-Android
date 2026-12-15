/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One archival recipe: a film stock, a paper, and the handful of darkroom
 * numbers that make the look. Nothing here is social — the index is a shelf of
 * formulas that ship with the app (or that you filed yourself), "收藏"
 * means "keep it on my shelf", and a "点赞" is the counter.
 *
 * <p>The numbers are the app's own look fields, so applying a recipe is exact:
 * {@code ev -> Look.cameraEv}, {@code grain -> Look.grainAmount}, and so on.
 */
final class Recipe {

    String id = "";
    String code = "";         // R-001
    String title = "";        // PORTRA WARM 800
    String base = "";         // KODAK PORTRA 400
    /** The author's note on the recipe: what it is for, what it does. <=200. */
    String descr = "";
    String filmId = "";
    String printId = "";
    String author = "";       // @SPK
    int[] swatches = {0xFF8A6756, 0xFF566451, 0xFF6D7E96, 0xFFC5A992};
    boolean featured = true;
    long ts = 0L;

    /**
     * **The whole look, not just the nine numbers.** `MainActivity.lookToJson`
     * writes every print/scan/optical field; the frame's own crop, 片边,
     * 印刷边框, 画框 and 日期 are stripped before it lands here. Empty for a
     * row filed before 1.7.8bj -- those apply their nine numbers only.
     */
    String lookJson = "";

    /**
     * **The frame this preset was made from.** A card on 我的 used to borrow
     * whatever photograph sat at its index in the strip, so the recipe and the
     * cover had nothing to do with each other -- file a second preset and both
     * covers changed. Recording the source URI keeps the card on the picture
     * the preset actually belongs to (the file itself stays untouched; only the
     * URI is kept).
     */
    String sampleUri = "";

    float ev = 0f;
    float grain = 0.28f;
    float halation = 0.14f;
    /**
     * The optical 色温 slider, **on the -1..1 scale this field is written in**
     * (the slider itself is ±100, so the row stores it divided by 100).
     *
     * <p>It used to store the slider itself, which the worker clamps to ±1 --
     * a +10.4 preset came back as +1.0 and the ledger, rendering it as Kelvin,
     * printed 7000 K for a picture that carried +10.4. The look travels the
     * exact number; this is the summary, and it is on its own field's scale.
     */
    float tempK = 0f;
    float contrast = 0f;
    float sat = 0f;
    int latitude = 1;          // RFC-024 contrast mask click (0 off .. 4 limit)

    boolean saved = false;
    boolean mine = false;
    /** Set once this install has liked this row; the counter may only take one. */
    boolean liked = false;
    /** True when this row came down from the public index. */
    boolean remote = false;
    /**
     * **This install has put this row on the board.** Written only after the
     * POST says `ok`, so a failed upload stays uploadable. `src` alone cannot
     * answer it: right after publishing, the local filing is still the one in
     * the shelf until the index comes back.
     */
    boolean uploaded = false;
    /** The row carries an author-supplied compare strip (see RecipeNet.image). */
    boolean img = false;

    /** This phone's own filing. */
    static final int SRC_LOCAL = 0;
    /** A row served by the public index. */
    static final int SRC_PUBLIC = 1;
    /** A row shipped inside the APK (`assets/recipes/index.json`). */
    static final int SRC_BUNDLED = 2;
    /**
     * Which shelf this row belongs to.
     *
     * <p>**Two shelves, and the index shows them apart.** 精选 / 最新 / 热门
     * are the public ones; a recipe filed on this phone used to ride along
     * inside them (`featured` kept `r.mine`), so a local filing sat between
     * two downloaded rows with nothing saying which was which. 我的 is
     * yours: what you filed here, plus what you kept from the index.
     */
    int src = SRC_PUBLIC;
    int uses = 0;

    static Recipe fromJson(JSONObject o) {
        final Recipe r = new Recipe();
        r.id = o.optString("id", "");
        r.code = o.optString("code", "");
        r.title = o.optString("title", "");
        r.base = o.optString("base", "");
        r.filmId = o.optString("filmId", "");
        r.printId = o.optString("printId", "");
        r.author = o.optString("author", "@SPK");
        r.descr = o.optString("descr", "");
        r.sampleUri = o.optString("sample", "");
        final org.json.JSONObject look = o.optJSONObject("look");
        if (look != null) r.lookJson = look.toString();
        r.featured = o.optBoolean("featured", true);
        r.ts = normTs(o.optLong("ts", 0L));
        r.ev = (float) o.optDouble("ev", 0);
        r.grain = (float) o.optDouble("grain", 0.28);
        r.halation = (float) o.optDouble("halation", 0.14);
        r.tempK = (float) o.optDouble("tempK", 0);
        r.contrast = (float) o.optDouble("contrast", 0);
        r.sat = (float) o.optDouble("sat", 0);
        r.latitude = o.optInt("latitude", 1);
        final JSONArray sw = o.optJSONArray("swatches");
        if (sw != null && sw.length() >= 4) {
            r.swatches = new int[4];
            for (int i = 0; i < 4; ++i) r.swatches[i] = (int) Long.parseLong(sw.optString(i, "888888"), 16) | 0xFF000000;
        }
        return r;
    }

    /** Seconds and milliseconds both appear in the wild; one unit only. */
    static long normTs(long ts) { return ts > 0 && ts < 100000000000L ? ts * 1000L : ts; }

    /** A row from GET /recipes: flat columns plus a JSON `body` blob. */
    static Recipe fromRow(JSONObject o) {
        final Recipe r = new Recipe();
        r.id = o.optString("id", "");
        r.ts = normTs(o.optLong("ts", 0L));
        r.title = o.optString("title", "");
        r.base = o.optString("base", "");
        r.filmId = o.optString("film", "");
        r.printId = o.optString("print", "");
        r.author = o.optString("author", "@SPK");
        r.uses = o.optInt("uses", 0);
        r.featured = true;
        r.remote = true;
        r.img = o.optInt("img", 0) != 0;
        r.descr = o.optString("descr", "");
        try {
            final JSONObject body = new JSONObject(o.optString("body", "{}"));
            final JSONObject look = body.optJSONObject("look");
            if (look != null) r.lookJson = look.toString();
            final JSONObject p = body.optJSONObject("params");
            if (p != null) {
                r.ev = (float) p.optDouble("ev", 0);
                r.grain = (float) p.optDouble("grain", 0.28);
                r.halation = (float) p.optDouble("halation", 0.14);
                r.tempK = (float) p.optDouble("tempK", 0);
                r.contrast = (float) p.optDouble("contrast", 0);
                r.sat = (float) p.optDouble("sat", 0);
                r.latitude = p.optInt("latitude", 1);
            }
            final JSONArray sw = body.optJSONArray("swatches");
            if (sw != null && sw.length() >= 4) {
                final int[] cols = new int[4];
                boolean ok = true;
                for (int i = 0; i < 4; ++i) {
                    final String h = sw.optString(i, "");
                    if (h.length() != 6) { ok = false; break; }
                    cols[i] = (int) Long.parseLong(h, 16) | 0xFF000000;
                }
                if (ok) r.swatches = cols;
            }
        } catch (Throwable t) {
            DebugSink.text("recipe", "row: " + t);
        }
        return r;
    }

    /** The upload shape: columns the worker sorts by, numbers in `params`. */
    JSONObject toWire() {
        final JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("ts", ts > 0 ? ts : System.currentTimeMillis());
            o.put("title", title);
            o.put("base", base);
            o.put("film", filmId);
            o.put("print", printId);
            o.put("author", author);
            o.put("descr", descr);
            // **The whole document, not only the nine numbers.** 989 sends the
            // preset as the export page filed it; the worker stores it and
            // `lookFor` applies every field on the other phone. Rows filed
            // before this have no look and keep applying their nine numbers.
            if (lookJson != null && !lookJson.isEmpty()) {
                o.put("look", new org.json.JSONObject(lookJson));
            }
            final JSONObject p = new JSONObject();
            p.put("ev", ev);
            p.put("grain", grain);
            p.put("halation", halation);
            p.put("tempK", tempK);
            p.put("contrast", contrast);
            p.put("sat", sat);
            p.put("latitude", latitude);
            o.put("params", p);
            final JSONArray sw = new JSONArray();
            for (int c : swatches) sw.put(String.format(Locale.US, "%06X", c & 0xFFFFFF));
            o.put("swatches", sw);
        } catch (Throwable t) {
            DebugSink.text("recipe", "wire: " + t);
        }
        return o;
    }

    JSONObject toJson() {
        final JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("code", code);
            o.put("title", title);
            o.put("base", base);
            o.put("filmId", filmId);
            o.put("printId", printId);
            o.put("author", author);
            o.put("descr", descr);
            if (lookJson != null && !lookJson.isEmpty()) {
                o.put("look", new org.json.JSONObject(lookJson));
            }
            if (sampleUri != null && !sampleUri.isEmpty()) o.put("sample", sampleUri);
            o.put("featured", featured);
            o.put("ts", ts);
            o.put("ev", ev);
            o.put("grain", grain);
            o.put("halation", halation);
            o.put("tempK", tempK);
            o.put("contrast", contrast);
            o.put("sat", sat);
            o.put("latitude", latitude);
            final JSONArray sw = new JSONArray();
            for (int c : swatches) sw.put(String.format(Locale.US, "%06X", c & 0xFFFFFF));
            o.put("swatches", sw);
        } catch (Throwable t) {
            DebugSink.text("recipe", "toJson: " + t);
        }
        return o;
    }

    /** True when the whole look travelled with this row (989 and later). */
    private boolean hasLook() { return lookJson != null && !lookJson.isEmpty(); }

    /** One number out of the look, or `fallback` when the row has no look. */
    private float lookNum(String key, float fallback) {
        if (!hasLook()) return fallback;
        try {
            return (float) new org.json.JSONObject(lookJson).optDouble(key, fallback);
        } catch (Throwable t) {
            DebugSink.text("recipe", (id == null ? "?" : id) + " look " + key + ": " + t);
            return fallback;
        }
    }

    private static String percent(float v) {
        return String.format(Locale.US, "%d%%", Math.round(v * 100f));
    }

    /**
     * The six numbers the sheet prints, **exactly as the look will receive them.**
     *
     * <p>The row's nine numbers are a floor, not the truth: they are clamped to
     * the worker's schema (±3 EV, 0..1 grain and halation) while the controls
     * they summarise reach further, and the look is what actually gets applied.
     * So the ledger reads the look when the row carries one -- a +4.00 camera
     * exposure printed as +3.00, and a 颗粒 knob past 1.00 printed as 100 %,
     * for rows that were perfectly faithful everywhere else.
     */
    String expText() {
        return String.format(Locale.US, "%+.2f", hasLook() ? lookNum("cEv", ev) : ev);
    }

    String grainText() { return percent(hasLook() ? lookNum("grain", grain) : grain); }

    String halationText() {
        return percent(hasLook() ? lookNum("halation", halation) : halation);
    }

    /**
     * **The 色温 slider's own number, not a Kelvin reading.**
     *
     * <p>The view layer is not a white balance: it tilts the channels by ±35 %
     * and the optical page shows the slider as +10.4. The nine numbers used to
     * be rendered as `5600 + tempK·1400` K, which printed 7000 K for a picture
     * carrying +10.4. A row filed before the look travelled keeps the old
     * reading -- it has nothing better to show.
     */
    String tempText() {
        if (hasLook()) return String.format(Locale.US, "%+.1f", lookNum("vT", 0f));
        final float k = Math.max(-1f, Math.min(1f, tempK));
        return (Math.round(5600 + k * 1400f) / 100 * 100) + "K";
    }
    String curveText() {
        switch (latitude) {
            case 0: return "LINEAR";
            case 2: return "HARD S";
            case 3: return "BRUTE";
            case 4: return "LIMIT";
            default: return "SOFT S";
        }
    }

    // ── the shelf ─────────────────────────────────────────────────────────

    private static List<Recipe> bundled;
    private static boolean bundledTried;

    static List<Recipe> bundled(Context c) {
        if (bundledTried) return bundled;
        bundledTried = true;
        bundled = new ArrayList<>();
        try {
            final InputStream in = c.getAssets().open("recipes/index.json");
            final byte[] buf = new byte[(int) in.available()];
            int off = 0;
            while (off < buf.length) {
                final int n = in.read(buf, off, buf.length - off);
                if (n <= 0) break;
                off += n;
            }
            in.close();
            final JSONObject root = new JSONObject(new String(buf, 0, off, StandardCharsets.UTF_8));
            final JSONArray list = root.optJSONArray("recipes");
            if (list != null) {
                for (int i = 0; i < list.length(); ++i) bundled.add(fromJson(list.getJSONObject(i)));
            }
        } catch (Throwable t) {
            DebugSink.text("recipe", "bundled: " + t);
        }
        return bundled;
    }

    /** Your filings + the public index's cached rows + the bundled shelf. */
    static List<Recipe> shelf(Context c) {
        final List<Recipe> out = new ArrayList<>();
        final java.util.Set<String> seen = new java.util.HashSet<>();
        final SharedPreferences p = prefs(c);

        final List<Recipe> remote = RecipeNet.cached(c);
        final java.util.Set<String> remoteIds = new java.util.HashSet<>();
        for (Recipe r : remote) remoteIds.add(r.id);
        // **The local filing still knows which frame the preset came from.**
        // A published row replaces the local one (same id, server owns the use
        // counter), and the server has no idea about this phone's photographs --
        // so carry the sample URI across instead of losing it with the skipped
        // local row.
        final java.util.Map<String, String> sampleById = new java.util.HashMap<>();

        try {
            final JSONArray arr = new JSONArray(p.getString("mine", "[]"));
            for (int i = 0; i < arr.length(); ++i) {
                final Recipe r = fromJson(arr.getJSONObject(i));
                r.mine = true;
                r.src = SRC_LOCAL;
                // A filed recipe that has since been published is served by the
                // index row: same id, but the server owns the real use counter.
                if (remoteIds.contains(r.id)) {
                    if (r.sampleUri != null && !r.sampleUri.isEmpty())
                        sampleById.put(r.id, r.sampleUri);
                    continue;
                }
                if (seen.add(r.id)) out.add(r);
            }
        } catch (Throwable t) {
            DebugSink.text("recipe", "mine: " + t);
        }

        for (Recipe r : remote) {
            r.src = SRC_PUBLIC;
            final String carried = sampleById.get(r.id);
            if (carried != null) r.sampleUri = carried;
            if (seen.add(r.id)) out.add(r);
        }

        for (Recipe r : bundled(c)) {
            r.src = SRC_BUNDLED;
            if (seen.add(r.id)) out.add(r);
        }

        for (Recipe r : out) {
            r.saved = p.getBoolean("saved:" + r.id, false);
            r.liked = !r.id.isEmpty() && p.getBoolean("liked:" + r.id, false);
            if (!r.remote) r.uses = p.getInt("uses:" + r.id, 0);
            r.mine = r.mine || p.getBoolean("mine:" + r.id, false);
            // **A remote row that is also mine cannot be anything but an
            // upload from here.** The index is the only way the local filing
            // becomes a remote row, so this backfills every preset published
            // before `pub:` existed (1.7.8dd) without asking the user to
            // upload it again. `pub:` still carries the offline/lagging case:
            // POST ok, index not back yet.
            r.uploaded = !r.id.isEmpty()
                    && (p.getBoolean("pub:" + r.id, false) || (r.remote && r.mine));
        }
        return out;
    }

    /**
     * A like -- or the taking back of one.
     *
     * <p>Without accounts there is no such thing as a person, so "one like per
     * person" is "one like per installation": the flag lives in the recipe
     * prefs next to `saved:`, and clearing the app's data is the same as
     * reinstalling. That flag is now a switch rather than a latch (1.7.8aw):
     * a second press withdraws the like, and nothing is sent to the server
     * that could tell two installations apart.
     *
     * @return +1 when this press added the like, -1 when it removed it,
     *         0 for a row that has no id to key the flag on
     */
    static int toggleLike(Context c, Recipe r) {
        if (r == null || r.id.isEmpty()) return 0;
        final SharedPreferences p = prefs(c);
        final boolean on = !p.getBoolean("liked:" + r.id, false);
        p.edit().putBoolean("liked:" + r.id, on).apply();
        r.liked = on;
        return on ? 1 : -1;
    }

    static void setSaved(Context c, Recipe r, boolean on) {
        prefs(c).edit().putBoolean("saved:" + r.id, on).apply();
        r.saved = on;
    }

    /** @param d +1 for a like, -1 for the undoing of one; the count floors at zero */
    static void addUse(Context c, Recipe r, int d) {
        r.uses = Math.max(0, r.uses + d);
        prefs(c).edit().putInt("uses:" + r.id, r.uses).apply();
    }

    // ── who may take a row down ───────────────────────────────────────────

    /**
     * The token this install was handed when it published `id`.
     *
     * <p>There are no accounts, so this is the whole ownership model: 32 hex
     * characters generated on the phone, sent once with the upload, kept in the
     * recipe prefs. The server compares it on DELETE and answers 403 otherwise.
     * Losing it (clear data, new phone) leaves the row up for good -- the
     * honest cost of having no accounts, which is why the sheet says so.
     */
    static String ownerOf(Context c, String id) {
        if (id == null || id.isEmpty()) return "";
        return prefs(c).getString("owner:" + id, "");
    }

    static void setOwner(Context c, String id, String token) {
        if (id == null || id.isEmpty() || token == null || token.isEmpty()) return;
        prefs(c).edit().putString("owner:" + id, token).apply();
    }

    static boolean isMine(Context c, String id) {
        return !ownerOf(c, id).isEmpty();
    }

    /** Called only from the upload's success callback (the row is on the board). */
    static void markPublished(Context c, String id) {
        if (id == null || id.isEmpty()) return;
        try {
            prefs(c).edit().putBoolean("pub:" + id, true).apply();
        } catch (Throwable t) {
            DebugSink.text("recipe", "pub: " + t);
        }
    }

    /**
     * True when the row is on 我的 for this install: filed here, kept from the
     * index, or published from here. All three can come off the shelf; only
     * the third can come off the public board as well.
     */
    static boolean inMyShelf(Context c, Recipe r) {
        return r != null && r.id != null && !r.id.isEmpty()
                && (r.mine || r.saved || isMine(c, r.id));
    }

    /**
     * Takes a row out of 我的 without touching the public board: a filing on
     * this phone disappears, a kept index row stays wherever it came from.
     *
     * <p>No server call: without an owner token there is no credential the
     * worker would accept, and a row that was never published has nothing to
     * take down. The token path lives in {@code Library.deleteOwnRecipe}.
     */
    static void unkeep(Context c, Recipe r) {
        if (r == null || r.id == null || r.id.isEmpty()) return;
        final String id = r.id;
        final SharedPreferences p = prefs(c);
        try {
            final JSONArray arr = new JSONArray(p.getString("mine", "[]"));
            final JSONArray keep = new JSONArray();
            for (int i = 0; i < arr.length(); ++i) {
                final JSONObject o = arr.getJSONObject(i);
                if (!id.equals(o.optString("id"))) keep.put(o);
            }
            p.edit().putString("mine", keep.toString())
                    .remove("saved:" + id)
                    .remove("mine:" + id)
                    .apply();
        } catch (Throwable t) {
            DebugSink.text("recipe", "unkeep: " + t);
        }
        // The in-memory row goes with the prefs: a stale card must not claim
        // it is still on the shelf before the shelf is rebuilt.
        r.saved = false;
        r.mine = false;
    }

    /** The only credential the system has: 32 hex characters, generated here. */
    static String newOwnerToken() {
        final java.util.Random rng = new java.util.Random();
        final StringBuilder b = new StringBuilder(32);
        for (int i = 0; i < 32; ++i) b.append("0123456789abcdef".charAt(rng.nextInt(16)));
        return b.toString();
    }

    /** Forgets a row this install published, once the server says it is gone. */
    static void forget(Context c, String id) {
        if (id == null || id.isEmpty()) return;
        final SharedPreferences p = prefs(c);
        try {
            final JSONArray arr = new JSONArray(p.getString("mine", "[]"));
            final JSONArray keep = new JSONArray();
            for (int i = 0; i < arr.length(); ++i) {
                final JSONObject o = arr.getJSONObject(i);
                if (!id.equals(o.optString("id"))) keep.put(o);
            }
            p.edit().putString("mine", keep.toString())
                    .remove("owner:" + id)
                    .remove("liked:" + id)
                    .remove("saved:" + id)
                    .remove("uses:" + id)
                    .remove("mine:" + id)
                    .remove("pub:" + id)
                    .apply();
        } catch (Throwable t) {
            DebugSink.text("recipe", "forget: " + t);
        }
        RecipeNet.forgetCache(c, id);
    }

    static void file(Context c, Recipe r) {
        try {
            final SharedPreferences p = prefs(c);
            final JSONArray arr = new JSONArray(p.getString("mine", "[]"));
            final JSONArray next = new JSONArray();
            next.put(r.toJson());
            for (int i = 0; i < arr.length(); ++i) {
                final String id = arr.getJSONObject(i).optString("id", "");
                if (!id.equals(r.id)) next.put(arr.getJSONObject(i));
            }
            p.edit().putString("mine", next.toString()).putBoolean("mine:" + r.id, true).apply();
        } catch (Throwable t) {
            DebugSink.text("recipe", "file: " + t);
        }
    }

    static int savedCount(Context c) {
        int n = 0;
        for (Recipe r : shelf(c)) if (r.saved) ++n;
        return n;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("recipes", Context.MODE_PRIVATE);
    }
}
