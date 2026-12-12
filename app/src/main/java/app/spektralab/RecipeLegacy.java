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

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The pre-1.7.8 「预设」 shelf, imported once into 创意工坊「我的」.
 *
 * <p>Two shelves have lived beside each other for a while: 设置 → 工作区 →
 * 预设 writes `SharedPreferences("presets")/list` (a name, a timestamp and a
 * whole Look), and 创意工坊 writes `SharedPreferences("recipes")/mine` (a
 * Recipe row). A user who filed presets under 1.7.4t looks in 我的 after an
 * update and finds nothing -- not because the data went away, but because the
 * two shelves never talked.
 *
 * <p>This is **read-only on the old shelf**: the list is not edited, not
 * reordered and not deleted, so 设置 → 预设 keeps working exactly as it did.
 * A marker (`migrated_recipes_v1`) makes the import a one-shot -- a recipe the
 * user later deletes from 我的 must not come back on the next launch.
 *
 * <p>Cards made here carry the whole `look` verbatim, so applying one is the
 * same as applying the old preset: every field the Look had, plus whatever
 * defaults this build has added since.
 */
final class RecipeLegacy {
    private RecipeLegacy() { }

    private static final String PREFS = "presets";
    private static final String LIST = "list";
    /** Written only after a complete pass, so a crash retries cleanly. */
    private static final String MARK = "migrated_recipes_v1";

    /** @return how many rows were filed (0 when the import was already done). */
    static int migrate(Context c) {
        if (c == null) return 0;
        final SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(MARK, false)) return 0;

        final JSONArray list;
        try {
            list = new JSONArray(p.getString(LIST, "[]"));
        } catch (Throwable t) {
            DebugSink.text("recipe", "legacy list: " + t);
            return 0;
        }
        if (list.length() == 0) {
            p.edit().putBoolean(MARK, true).apply();
            return 0;
        }

        final Set<String> have = new HashSet<>();
        try {
            for (Recipe r : Recipe.shelf(c)) if (r.id != null) have.add(r.id);
        } catch (Throwable t) {
            DebugSink.text("recipe", "legacy shelf: " + t);
        }

        int made = 0;
        for (int i = 0; i < list.length(); ++i) {
            final JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            final JSONObject look = o.optJSONObject("look");
            if (look == null) continue;

            final String name = o.optString("name", "").trim();
            final long at = o.optLong("at", 0L);
            // **Stable across a retry.** The index is part of the key because a
            // preset may have no usable timestamp, and a crash half way through
            // must not file the same row twice.
            final String id = "legacy:" + Long.toHexString(at) + ":"
                    + Integer.toHexString(name.hashCode()) + ":" + i;
            if (!have.add(id)) continue;

            final Recipe r = new Recipe();
            r.id = id;
            r.code = String.format(Locale.US, "R-L%02d", i + 1);
            r.title = name.isEmpty() ? "未命名预设" : name;
            r.filmId = look.optString("film", "");
            r.printId = look.optString("print", "");
            // A display line only: the id is what the recipe actually applies.
            r.base = r.filmId;
            r.lookJson = look.toString();
            r.ts = at > 0L ? at : System.currentTimeMillis();

            // The six numbers the sheet prints. They come from the same look;
            // applying the recipe still uses the whole `lookJson`.
            r.ev = (float) look.optDouble("cEv", 0.0);
            r.grain = (float) look.optDouble("grain", 1.0);
            r.halation = (float) look.optDouble("halation", 1.0);
            r.tempK = (float) look.optDouble("vT", 0.0);
            r.contrast = (float) look.optDouble("vC", 0.0);
            r.sat = (float) look.optDouble("vS", 0.0);
            r.latitude = Math.max(0, Math.min(4, look.optInt("lat", 0)));
            r.swatches = swatches(r.filmId);

            r.featured = false;          // a filing, not an index row
            r.src = Recipe.SRC_LOCAL;
            r.mine = true;
            r.author = "";
            r.descr = "";
            Recipe.file(c, r);
            ++made;
        }

        p.edit().putBoolean(MARK, true).apply();
        if (made > 0) {
            try {
                DebugSink.text("recipe", "legacy imported " + made
                        + " of " + list.length() + " into 我的");
            } catch (Throwable ignored) { }
        }
        return made;
    }

    /** Four chips keyed on the film, so the card reads as that stock. */
    private static int[] swatches(String filmId) {
        int base;
        try {
            base = Archive.filmColor(filmId);
        } catch (Throwable t) {
            base = 0xFF8A6756;
        }
        return new int[]{base, darken(base, 0.72f), lighten(base, 0.22f), 0xFFC5A992};
    }

    private static int darken(int c, float k) {
        return (c & 0xFF000000)
                | (Math.round(((c >> 16) & 0xFF) * k) << 16)
                | (Math.round(((c >> 8) & 0xFF) * k) << 8)
                | Math.round((c & 0xFF) * k);
    }

    private static int lighten(int c, float t) {
        final int r = Math.round(((c >> 16) & 0xFF) * (1f - t) + 255f * t);
        final int g = Math.round(((c >> 8) & 0xFF) * (1f - t) + 255f * t);
        final int b = Math.round((c & 0xFF) * (1f - t) + 255f * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
