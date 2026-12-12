/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The three one-time guide marks.
 *
 * <p>**Each scene owns its own key.** The album's three-step viewfinder, the
 * light table's in-situ bar and the upload blueprint are read at three
 * different moments; one shared "onboarded" flag would mean the second scene
 * never gets its hint once the first is dismissed.
 *
 * <p>Every read is defensive: off-device probes run under `app_process`, which
 * has no package data directory, and `getSharedPreferences` throws there. An
 * unreadable mark answers "already seen" -- a probe must never be the reason a
 * user sees the tour twice, and a probe that wants the tour asks for it through
 * the explicit `probeShow` door.
 */
final class Guides {

    static final String HOME = "guide_home_v1";
    static final String LIGHT_TABLE = "guide_lighttable_v1";
    static final String UPLOAD = "guide_preset_upload_v1";

    private static final String FILE = "ui";

    private Guides() { }

    static boolean unseen(Context c, String key) {
        return !done(c, key);
    }

    static boolean done(Context c, String key) {
        try {
            return prefs(c).getBoolean(key, false);
        } catch (Throwable t) {
            DebugSink.text("guide", "read " + key + ": " + t);
            return true;
        }
    }

    static void mark(Context c, String key) {
        try {
            prefs(c).edit().putBoolean(key, true).apply();
        } catch (Throwable t) {
            DebugSink.text("guide", "mark " + key + ": " + t);
        }
    }

    /** The settings row: every scene becomes unseen again. */
    static void reset(Context c) {
        try {
            prefs(c).edit()
                    .remove(HOME)
                    .remove(LIGHT_TABLE)
                    .remove(UPLOAD)
                    .apply();
        } catch (Throwable t) {
            DebugSink.text("guide", "reset: " + t);
        }
    }

    private static SharedPreferences prefs(Context c) {
        if (c == null) throw new IllegalStateException("no context");
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
