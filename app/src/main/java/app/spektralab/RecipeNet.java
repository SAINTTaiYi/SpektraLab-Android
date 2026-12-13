/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The public recipe index, over HTTPS. The worker stores only the numbers and
 * the stock ids — never a photo, a device id or an IP.
 *
 * <p>Everything is best-effort: a failed list falls back to the cached rows,
 * a failed upload keeps the recipe local and says so. Nothing here blocks the
 * UI; the callbacks run on the main thread.
 */
final class RecipeNet {

    static final String BASE = "https://recipes.workshop.skin";
    private static final String PREF_KEY = "remote.v1";
    private static final int TIMEOUT = 20000;
    /**
     * A strip is 150-250 KB and this is a phone on 4G.
     *
     * <p>Measured on a real handset (Adreno 825, China Mobile): the response
     * headers alone took 10.1 s and the 243 KB body another 8.8 s -- 18.9 s in
     * all. The 9 s budget the JSON calls use cut that off every time, so the
     * cards fell back to a borrowed frame and the sheet to its approximation.
     */
    private static final int IMG_TIMEOUT = 30000;

    interface Back<T> {
        void ok(T value);
        default void fail(String why) { }
    }

    private static ExecutorService pool;
    private static final Handler main = new Handler(Looper.getMainLooper());

    private static ExecutorService pool() {
        if (pool == null || pool.isShutdown()) {
            pool = Executors.newFixedThreadPool(2);
        }
        return pool;
    }

    /** Pictures get their own threads: a 30 s strip must not block the list. */
    private static ExecutorService imgPool;

    private static ExecutorService imgPool() {
        if (imgPool == null || imgPool.isShutdown()) {
            imgPool = Executors.newFixedThreadPool(2);
        }
        return imgPool;
    }

    /**
     * One request per strip, however many views ask for it.
     *
     * <p>The card cover, the sheet and every rebuild all ask for the same id;
     * three 250 KB downloads on a slow link would starve each other and all
     * three would time out. The waiters are answered together.
     */
    private static final java.util.HashMap<String, java.util.ArrayList<Back<android.graphics.Bitmap[]>>> waiting =
            new java.util.HashMap<>();

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("recipes", Context.MODE_PRIVATE);
    }

    // ── list ──────────────────────────────────────────────────────────────

    static void list(final Context c, final Back<List<Recipe>> back) {
        pool().execute(() -> {
            try {
                final String body = get(BASE + "/recipes?limit=80");
                // **An empty answer is an answer.** The cache used to be written
                // only when the list was non-empty, so a board that had been
                // emptied kept showing its last rows forever: every pull came
                // back zero, every zero left the old copy in place, and the
                // phone could not tell "nothing published" from "never asked"
                // (the board was cleared on 2026-12-07 and four rows went on
                // being shown). Written whenever the response is *shaped* like
                // a list; a garbage body still leaves the cache alone.
                final JSONObject root = new JSONObject(body);
                if (!root.optBoolean("ok", false) || root.optJSONArray("recipes") == null) {
                    // A 500 that still answers JSON must fall back to the cache
                    // like any other failure, not blank the board.
                    throw new java.io.IOException("bad_envelope");
                }
                prefs(c).edit().putString(PREF_KEY, body).apply();
                final List<Recipe> rows = parseList(body);
                main.post(() -> back.ok(rows));
            } catch (Throwable t) {
                DebugSink.text("recipe-net", "list: " + t);
                final List<Recipe> cached = cached(c);
                main.post(() -> {
                    if (cached.isEmpty()) back.fail(String.valueOf(t));
                    else back.ok(cached);
                });
            }
        });
    }

    private static List<Recipe> parseList(String body) {
        final List<Recipe> out = new ArrayList<>();
        try {
            final JSONObject root = new JSONObject(body);
            final JSONArray arr = root.optJSONArray("recipes");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); ++i) {
                final Recipe r = Recipe.fromRow(arr.getJSONObject(i));
                if (!r.id.isEmpty() && !r.title.isEmpty()) out.add(r);
            }
        } catch (Throwable t) {
            DebugSink.text("recipe-net", "parse: " + t);
        }
        return out;
    }

    static List<Recipe> cached(Context c) {
        final String raw = prefs(c).getString(PREF_KEY, "");
        if (raw.isEmpty()) return new ArrayList<>();
        return parseList(raw);
    }

    // ── upload ────────────────────────────────────────────────────────────

    static void upload(final Context c, final Recipe r, final String owner, final Back<Recipe> back) {
        pool().execute(() -> {
            try {
                final JSONObject wire = r.toWire();
                // The token the submitter keeps. The server stores it and asks
                // for it again on DELETE; no GET ever returns it.
                if (owner != null && !owner.isEmpty()) wire.put("owner", owner);
                final String body = post(BASE + "/recipes", wire.toString());
                final JSONObject o = new JSONObject(body);
                if (!o.optBoolean("ok", false)) {
                    main.post(() -> back.fail(o.optString("error", "server")));
                    return;
                }
                r.remote = true;
                r.uses = o.optInt("uses", 0);
                main.post(() -> back.ok(r));
            } catch (Throwable t) {
                DebugSink.text("recipe-net", "upload: " + t);
                main.post(() -> back.fail(String.valueOf(t)));
            }
        });
    }

    // ── taking one's own row down ─────────────────────────────────────────

    /**
     * DELETE, with the token the upload was given.
     *
     * <p>Only the submitter can: the server compares `x-owner` and answers 403
     * to everyone else. A row that is already gone is a success from here -- the
     * caller wanted it off the board, and it is off the board.
     */
    static void delete(final Context c, final String id, final String owner, final Back<Boolean> back) {
        if (id == null || id.isEmpty() || owner == null || owner.isEmpty()) {
            if (back != null) main.post(() -> back.fail("no_owner"));
            return;
        }
        pool().execute(() -> {
            try {
                final String body = send("DELETE", BASE + "/recipes/" + id, null, owner);
                final JSONObject o = new JSONObject(body);
                final boolean ok = o.optBoolean("ok", false);
                DebugSink.text("recipe-net", "delete " + id + " -> " + ok);
                main.post(() -> {
                    if (ok) forgetCache(c, id);
                    if (back != null) { if (ok) back.ok(true); else back.fail(o.optString("error", "delete")); }
                });
            } catch (Throwable t) {
                DebugSink.text("recipe-net", "delete: " + t);
                final String why = String.valueOf(t);
                main.post(() -> { if (back != null) back.fail(why); });
            }
        });
    }

    /** Drops a row from the offline copy after it has been taken down. */
    static void forgetCache(Context c, String id) {
        try {
            pairs.remove(id);
        } catch (Throwable ignored) { }
        try {
            final String raw = prefs(c).getString(PREF_KEY, "");
            if (raw.isEmpty()) return;
            final JSONObject root = new JSONObject(raw);
            final JSONArray arr = root.optJSONArray("recipes");
            if (arr == null) return;
            final JSONArray keep = new JSONArray();
            for (int i = 0; i < arr.length(); ++i) {
                final JSONObject o = arr.getJSONObject(i);
                if (!id.equals(o.optString("id"))) keep.put(o);
            }
            root.put("recipes", keep);
            prefs(c).edit().putString(PREF_KEY, root.toString()).apply();
        } catch (Throwable t) {
            DebugSink.text("recipe-net", "cache forget: " + t);
        }
    }

    // ── use counter ───────────────────────────────────────────────────────

    static void use(final Context c, final Recipe r, final int d) {
        if (r == null || !r.remote || r.id.isEmpty()) return;
        pool().execute(() -> {
            try {
                final String body = post(BASE + "/recipes/" + r.id + "/use"
                        + (d < 0 ? "?d=-1" : ""), "");
                final JSONObject o = new JSONObject(body);
                if (o.optBoolean("ok", false)) {
                    final int uses = o.optInt("uses", Math.max(0, r.uses + (d < 0 ? -1 : 1)));
                    r.uses = uses;
                    main.post(() -> {
                        bumpCache(c, r.id, uses);
                        DebugSink.text("recipe-net", "use " + r.id + " " + d + " -> " + uses);
                    });
                }
            } catch (Throwable t) {
                DebugSink.text("recipe-net", "use: " + t);
            }
        });
    }

    /** Keeps the offline copy's counter honest after a successful POST. */
    private static void bumpCache(Context c, String id, int uses) {
        try {
            final String raw = prefs(c).getString(PREF_KEY, "");
            if (raw.isEmpty()) return;
            final JSONObject root = new JSONObject(raw);
            final JSONArray arr = root.optJSONArray("recipes");
            if (arr == null) return;
            for (int i = 0; i < arr.length(); ++i) {
                final JSONObject o = arr.getJSONObject(i);
                if (id.equals(o.optString("id"))) { o.put("uses", uses); break; }
            }
            prefs(c).edit().putString(PREF_KEY, root.toString()).apply();
        } catch (Throwable t) {
            DebugSink.text("recipe-net", "cache bump: " + t);
        }
    }

    // ── http ──────────────────────────────────────────────────────────────

    private static String get(String url) throws Exception {
        final HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(TIMEOUT);
        cn.setReadTimeout(TIMEOUT);
        cn.setRequestProperty("accept", "application/json");
        cn.setRequestProperty("accept-encoding", "gzip");
        try {
            final int code = cn.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            return read(cn);
        } finally {
            cn.disconnect();
        }
    }

    // ── the compare strip ─────────────────────────────────────────────────

    /**
     * Decoded strips, split, four recipes at a time.
     *
     * <p>Both halves live in one entry because both are always wanted: the sheet
     * draws them either side of the split, and the card cover is the right one.
     * 1280x480 ARGB_8888 is 2.3 MB a strip, so four recipes is under 10 MB --
     * the canvas this app exists for needs the rest of the heap.
     */
    private static final java.util.LinkedHashMap<String, android.graphics.Bitmap[]> pairs =
            new java.util.LinkedHashMap<String, android.graphics.Bitmap[]>(8, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, android.graphics.Bitmap[]> e) {
                    return size() > 4;
                }
            };

    static String imgUrl(String id) { return BASE + "/img/" + id; }

    /**
     * The author's own pair: one JPEG with the two frames side by side, split
     * into {原图, 效果图}.
     *
     * <p>A miss is not an error. Rows published before strips existed, and the
     * five bundled ones, simply have no image -- the caller falls back to the
     * local ColorMatrix preview, which is what every row had before.
     */
    static void halves(final String id, final Back<android.graphics.Bitmap[]> back) {
        synchronized (pairs) {
            final android.graphics.Bitmap[] hit = pairs.get(id);
            if (hit != null) { main.post(() -> back.ok(hit)); return; }
        }
        synchronized (waiting) {
            final java.util.ArrayList<Back<android.graphics.Bitmap[]>> list = waiting.get(id);
            if (list != null) { list.add(back); return; }
            final java.util.ArrayList<Back<android.graphics.Bitmap[]>> fresh = new java.util.ArrayList<>();
            fresh.add(back);
            waiting.put(id, fresh);
        }
        imgPool().execute(() -> fetchStrip(id, 0));
    }

    /** Two attempts: a cold header on this link can eat most of one budget. */
    private static void fetchStrip(final String id, final int attempt) {
        Throwable last = null;
        try {
            final byte[] bytes = getBytes(imgUrl(id));
            final android.graphics.Bitmap strip =
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (strip == null) throw new java.io.IOException("not an image");
            final int half = strip.getWidth() / 2;
            if (half < 8) throw new java.io.IOException("strip is not two frames");
            final android.graphics.Bitmap[] pair = {
                    android.graphics.Bitmap.createBitmap(strip, 0, 0, half, strip.getHeight()),
                    android.graphics.Bitmap.createBitmap(strip, half, 0, half, strip.getHeight()),
            };
            synchronized (pairs) { pairs.put(id, pair); }
            finishStrip(id, pair, null);
            return;
        } catch (Throwable t) {
            last = t;
        }
        DebugSink.text("recipe-net", "image " + id + " try" + attempt + ": " + last);
        if (attempt < 1) {
            try { Thread.sleep(600); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            fetchStrip(id, attempt + 1);
            return;
        }
        finishStrip(id, null, String.valueOf(last));
    }

    private static void finishStrip(final String id, final android.graphics.Bitmap[] pair,
                                    final String why) {
        final java.util.ArrayList<Back<android.graphics.Bitmap[]>> list;
        synchronized (waiting) { list = waiting.remove(id); }
        if (list == null) return;
        main.post(() -> {
            for (Back<android.graphics.Bitmap[]> b : list) {
                if (pair != null) b.ok(pair); else b.fail(why);
            }
        });
    }

    /** One write, and the worker refuses the second. */
    static void putImage(final String id, final byte[] jpeg, final Back<Integer> back) {
        pool().execute(() -> {
            try {
                final int n = postBytes(imgUrl(id), jpeg);
                main.post(() -> back.ok(n));
            } catch (Throwable t) {
                DebugSink.text("recipe-net", "put-image " + id + ": " + t);
                main.post(() -> back.fail(String.valueOf(t)));
            }
        });
    }

    private static byte[] getBytes(String url) throws Exception {
        final HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(IMG_TIMEOUT);
        cn.setReadTimeout(IMG_TIMEOUT);
        try {
            final int code = cn.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            final java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            final InputStream in = cn.getInputStream();
            final byte[] buf = new byte[16384];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > (4 << 20)) throw new java.io.IOException("strip declared too large");
                bos.write(buf, 0, n);
            }
            in.close();
            return bos.toByteArray();
        } finally {
            cn.disconnect();
        }
    }

    private static int postBytes(String url, byte[] body) throws Exception {
        final HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(IMG_TIMEOUT);
        cn.setReadTimeout(IMG_TIMEOUT);
        cn.setRequestMethod("POST");
        cn.setDoOutput(true);
        cn.setFixedLengthStreamingMode(body.length);
        cn.setRequestProperty("content-type", "image/jpeg");
        cn.setRequestProperty("accept", "application/json");
        try {
            cn.getOutputStream().write(body);
            final int code = cn.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            final JSONObject o = new JSONObject(read(cn));
            return o.optInt("bytes", body.length);
        } finally {
            cn.disconnect();
        }
    }

    private static String post(String url, String json) throws Exception {
        final HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(TIMEOUT);
        cn.setReadTimeout(TIMEOUT);
        cn.setRequestMethod("POST");
        cn.setDoOutput(true);
        cn.setRequestProperty("content-type", "application/json; charset=utf-8");
        cn.setRequestProperty("accept", "application/json");
        try {
            final byte[] out = (json == null ? "" : json).getBytes(StandardCharsets.UTF_8);
            cn.getOutputStream().write(out);
            final int code = cn.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            return read(cn);
        } finally {
            cn.disconnect();
        }
    }

    /** POST with a body, or DELETE with just a token; both answer JSON. */
    private static String send(String method, String url, String json, String owner) throws Exception {
        final HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(TIMEOUT);
        cn.setReadTimeout(TIMEOUT);
        cn.setRequestMethod(method);
        cn.setRequestProperty("accept", "application/json");
        if (owner != null && !owner.isEmpty()) cn.setRequestProperty("x-owner", owner);
        if (json != null) {
            cn.setDoOutput(true);
            cn.setRequestProperty("content-type", "application/json; charset=utf-8");
        }
        try {
            if (json != null) {
                cn.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));
            }
            final int code = cn.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            return read(cn);
        } finally {
            cn.disconnect();
        }
    }

    private static String read(HttpURLConnection cn) throws Exception {
        InputStream in = cn.getInputStream();
        if ("gzip".equalsIgnoreCase(cn.getContentEncoding())) {
            in = new java.util.zip.GZIPInputStream(in);
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
