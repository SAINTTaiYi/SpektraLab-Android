package app.spektralab;

import app.spektralab.engine.SpektraLabEngine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONObject;

/**
 * The export's lifeboat.
 *
 * <p>**Why a foreground service at all.** A 201 MP export is 45-115 seconds
 * of unbroken GPU work on a phone. Until this class existed the work lived on
 * a plain {@code Thread} inside {@code MainActivity}: the moment the user
 * pressed home, the process dropped to a cached process, one low-memory pass
 * away from a SIGKILL, and the file never appeared. A foreground service is
 * the only thing Android lets an ordinary app hold that says "this process is
 * doing something the user asked for"; {@code dataSync} is the matching type
 * (Android 14+ requires it in the manifest, and 14+ also refuses
 * {@code startForeground} without one).
 *
 * <p>**Why the clock is the progress.** Neither engine hands Java a
 * per-band callback: {@code exportJpeg}/{@code fh_process} are single
 * blocking calls, and the only truthful statement available while they run
 * is "it started at T". So that is what this notification shows -- a
 * chronometer in the header, the elapsed time in the chip
 * ({@code setShortCriticalText} on Android 16, which is also the only field
 * ColorOS reads for its 流体云 capsule), and the same string as the HyperOS
 * ticker. A percentage here would be invented.
 *
 * <p>**What each platform actually draws.**
 * <ul>
 *   <li>Android 16 QPR1+ / Pixel / ColorOS 16: promoted ongoing notification
 *       ({@code ProgressStyle} + {@code requestPromotedOngoing} +
 *       {@code POST_PROMOTED_NOTIFICATIONS}) -- status-bar chip, lock screen,
 *       AOD, Samsung Now Bar.</li>
 *   <li>HyperOS 2/3: {@code miui.focus.param} extras on the same row. Without
 *       the platform's focus-notification grant (which needs an application
 *       to Xiaomi) {@code filterWhenNoPermission:false} makes the system show
 *       the ordinary notification instead. Nothing is faked: the extras are
 *       only a carrier, the system decides.</li>
 *   <li>vivo / Honor / Huawei: no local API (push-channel only), so they get
 *       the ordinary ongoing notification with its chronometer.</li>
 *   <li>Everything below Android 16: the same notification with
 *       {@code setProgress(..., true)} and a wall-clock chronometer.</li>
 * </ul>
 *
 * <p>**Nothing here may throw into the export.** Every entry point is wrapped:
 * a notification that fails to post must never take a two-minute render down
 * with it.
 */
public class ExportService extends Service {

    static final String CHANNEL = "export-live";
    static final int NOTIF_ID = 0x5EED01;
    /** A render can be slow, but three hours means something is wedged. */
    static final long MAX_RUN_MS = 3L * 60 * 60 * 1000;
    static final long WAKE_MS = 45L * 60 * 1000;
    static final long LINGER_MS = 5L * 60 * 1000;

    static final int RUNNING = 0;
    static final int DONE = 1;
    static final int FAILED = 2;
    /** Flow returned without saying how it ended -- early return, conflict. */
    static final int STOPPED = 3;

    /**
     * One export. Written from the export thread, read from the main thread;
     * every mutable field is volatile so a tick scheduled before {@link #end}
     * can never publish a stale title over a fresh one.
     */
    static final class Session {
        final long startWall;
        final long startElapsed;
        final String label;
        /** How many items this run covers. 1 for a single photograph. */
        final int total;
        /** Which one is on the roller right now, 1-based; 0 before the first. */
        volatile int index = 0;
        /**
         * The island's displayed percentage, or -1 when nothing has one.
         *
         * <p>This is the **renderer's** number: the engine publishes nodes
         * fired and bands walked through lock-free atomics, and the island
         * damps that into a display value. It is the one percentage this
         * class may print -- a clock-derived one would be invented.
         */
        volatile int pct = -1;
        volatile int state = RUNNING;
        volatile String note = "";
        volatile long elapsedDone;

        Session(String label, int total) {
            this.startWall = System.currentTimeMillis();
            this.startElapsed = SystemClock.elapsedRealtime();
            this.label = label == null ? "" : label;
            this.total = Math.max(1, total);
        }
    }

    private static volatile Session session;
    private static volatile ExportService live;

    private Handler handler;
    private PowerManager.WakeLock wake;
    private int iconId;
    /** One PendingIntent, rebuilt only when the row is restarted. */
    private PendingIntent open;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            final ExportService svc = live;
            if (svc == null || svc.handler == null) return;
            final Session s = session;
            if (s == null || s.state != RUNNING) return;
            svc.refresh();
            svc.handler.postDelayed(this, 1000);
        }
    };

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            final Session s = session;
            if (s != null && s.state == RUNNING) {
                DebugSink.textNow("export-svc", "watchdog: still running after "
                        + (MAX_RUN_MS / 60000) + " min, dropping the row");
                end(ExportService.this, STOPPED, "");
            }
        }
    };

    // ---------------------------------------------------------------- statics

    /**
     * Arm the lifeboat and start the clock. Called on the export thread before
     * the heavy call. Must be cheap: {@code startForegroundService} posts a
     * message, it does not wait for the service.
     */
    public static void begin(Context ctx, String label) {
        begin(ctx, label, 1);
    }

    /**
     * A batch run: {@code total} items, and {@link #progress} says which one.
     *
     * <p>The island shows "3/5 · 0:42" for a batch and "0:42" for a single
     * photograph -- a count of one is noise, and the chip (the only place the
     * count fits) is better spent on the clock there.
     */
    public static void begin(Context ctx, String label, int total) {
        try {
            final Context app = ctx.getApplicationContext();
            DebugSink.textNow("export-svc", "begin notif=" + notificationsEnabled(app)
                    + " label=" + label + " total=" + total);
            session = new Session(label, total);
            final Intent i = new Intent(app, ExportService.class);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i);
            else app.startService(i);
        } catch (Throwable t) {
            // Background-FGS refusal (Android 12+) lands here. The export still
            // runs; it just has no lifeboat and no row.
            DebugSink.text("export-svc", "begin failed: " + t);
        }
    }

    /**
     * Whether this app may post at all.
     *
     * <p>**A foreground service still runs with the permission denied; its row
     * does not appear.** That is the difference between "the island never went
     * to the status bar" and a real failure, so the service says which one it
     * is and the UI can tell the user where to turn it on.
     */
    public static boolean notificationsEnabled(Context ctx) {
        try {
            final NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(NOTIFICATION_SERVICE);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * One item of a batch has started developing.
     *
     * <p>Cheap on purpose: one volatile write and a refresh post. Called from
     * `advanceBatch` on the UI thread, once per photograph.
     */
    public static void progress(Context ctx, int index) {
        final Session s = session;
        if (s == null) return;
        s.index = Math.max(0, index);
        final ExportService svc = live;
        if (svc != null && svc.handler != null) svc.handler.post(svc::refresh);
    }

    /**
     * The island's shown percentage, mirrored onto the row.
     *
     * <p>Cheap and deliberately without a refresh: the 1 Hz ticker would
     * repost the notification for every step otherwise, and a row that
     * vibrates through ninety-nine updates for one photograph is worse than a
     * row that is one second behind.
     */
    public static void progressPct(Context ctx, int pct) {
        final Session s = session;
        if (s == null || s.state != RUNNING) return;
        s.pct = Math.max(0, Math.min(100, pct));
    }

    /** The file is in the gallery. */
    public static void done(Context ctx, String note) {
        end(ctx, DONE, note);
    }

    /** The export threw; {@code note} is the short form the dialog shows. */
    public static void fail(Context ctx, String note) {
        end(ctx, FAILED, note);
    }

    /**
     * Finish whatever row exists. Idempotent: after {@link #done}/{@link #fail}
     * the state is no longer RUNNING and this is a no-op, so a wrapper's
     * {@code finally} cannot overwrite a real outcome with "ended".
     */
    static void end(Context ctx, int state, String note) {
        final Session s = session;
        if (s == null) return;
        synchronized (ExportService.class) {
            if (s.state != RUNNING) return;
            s.elapsedDone = Math.max(0L, SystemClock.elapsedRealtime() - s.startElapsed);
            s.note = note == null ? "" : note;
            s.state = state;
        }
        final ExportService svc = live;
        if (svc != null && svc.handler != null) {
            svc.handler.post(svc::finishRow);
        } else {
            // No service (start refused, or already gone): at least do not
            // leave the running row behind.
            try {
                final NotificationManager nm = (NotificationManager)
                        ctx.getApplicationContext().getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(NOTIF_ID);
            } catch (Throwable ignored) { }
        }
    }

    /**
     * Wrap an export body so the row is settled exactly when the work stops.
     * A body that returns without {@link #done}/{@link #fail} is reported as
     * "ended", never as "finished" -- the caller knows the difference, this
     * does not.
     *
     * <p>**The start is deliberately not here.** {@code startForegroundService}
     * from a worker a few milliseconds after the user pressed Home is a
     * background start, and Android 12+ refuses those. {@link #begin} is called
     * on the UI thread, inside the tap that asked for the export.
     */
    public static Runnable wrap(final Context ctx, final Runnable body) {
        final Context app = ctx.getApplicationContext();
        return () -> {
            // An export is the longest job the app runs and the one the reports
            // most often lose a stack from.
            SpektraLabEngine.armCrashStack();
            try {
                body.run();
            } finally {
                end(app, STOPPED, "");
            }
        };
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        live = this;
        try {
            ensureChannel();
        } catch (Throwable t) {
            DebugSink.text("export-svc", "channel: " + t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // **Foreground first, everything else later.** Android 12+ kills the
        // process with ForegroundServiceDidNotStartInTimeException when
        // startForeground does not land within ten seconds of the start
        // request, and every other line here is optional.
        try {
            startForegroundCompat(build(current(), false));
        } catch (Throwable t) {
            DebugSink.textNow("export-svc", "startForeground: " + t);
        }
        try {
            final PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SpektraLab:export");
                wake.setReferenceCounted(false);
                // Timed acquire: a wedged export must not hold the CPU awake
                // forever. Long enough for the slowest 201 MP case we have.
                wake.acquire(WAKE_MS);
            }
        } catch (Throwable t) {
            DebugSink.text("export-svc", "wakelock: " + t);
        }
        handler.removeCallbacks(tick);
        handler.post(tick);
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, MAX_RUN_MS);
        final Session s = current();
        if (s != null && s.state != RUNNING) handler.post(this::finishRow);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (handler != null) {
            handler.removeCallbacks(tick);
            handler.removeCallbacks(watchdog);
        }
        releaseWake();
        if (live == this) live = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ rows

    private static Session current() {
        return session;
    }

    private void refresh() {
        try {
            final NotificationManager nm =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.notify(NOTIF_ID, build(current(), false));
        } catch (Throwable t) {
            // A failed refresh must not spam the ledger once per second.
        }
    }

    private void finishRow() {
        try {
            final Session s = current();
            if (s != null) {
                final NotificationManager nm =
                        (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(NOTIF_ID, build(s, true));
            }
        } catch (Throwable t) {
            DebugSink.text("export-svc", "finish row: " + t);
        }
        releaseWake();
        try {
            stopForeground(STOP_FOREGROUND_DETACH);
        } catch (Throwable ignored) { }
        stopSelf();
    }

    private void releaseWake() {
        try {
            if (wake != null && wake.isHeld()) wake.release();
        } catch (Throwable ignored) { }
        wake = null;
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private PendingIntent openIntent() {
        if (open != null) return open;
        try {
            final Intent i = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            open = PendingIntent.getActivity(this, 0, i, immutable());
        } catch (Throwable ignored) {
            open = null;
        }
        return open;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        final NotificationManager nm =
                (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        if (ch == null) {
            ch = new NotificationChannel(CHANNEL, Lang.t("导出进度"), NotificationManager.IMPORTANCE_LOW);
            // Low importance is not a style choice: IMPORTANCE_MIN disqualifies
            // the row from promotion on Android 16, and anything above LOW turns
            // a once-a-second update into a stream of sounds.
            ch.setShowBadge(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
    }

    // ------------------------------------------------------------- the row

    private Notification build(Session s, boolean done) {
        final boolean finished = done && s != null;
        final long elapsed = finished
                ? s.elapsedDone
                : (s == null ? 0L : Math.max(0L, SystemClock.elapsedRealtime() - s.startElapsed));
        final String clock = clock(elapsed);
        final int state = finished ? s.state : RUNNING;

        final String title;
        switch (state) {
            case DONE: title = Lang.t("导出完成"); break;
            case FAILED: title = Lang.t("导出失败"); break;
            case STOPPED: title = Lang.t("导出结束"); break;
            default: title = Lang.t("正在导出"); break;
        }
        final String label = s == null ? "" : s.label;
        final String note = s == null ? "" : s.note;
        final boolean batch = s != null && s.total > 1;
        final String step = batch
                ? Math.min(Math.max(1, s.index), s.total) + "/" + s.total : "";
        final String text;
        if (finished) {
            text = (note.isEmpty() ? "" : note + " · ") + Lang.f("用时 %s", clock);
        } else {
            final int pct = s == null ? -1 : s.pct;
            text = (batch ? step + " · " : "") + (pct >= 0 ? pct + "% · " : "")
                    + clock + (label.isEmpty() ? "" : " · " + label);
        }

        final Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(smallIcon())
                .setContentTitle(title)
                .setContentText(text)
                .setSubText("SpektraLab")
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setContentIntent(openIntent());

        if (finished) {
            b.setOngoing(false)
                    .setAutoCancel(true)
                    .setShowWhen(false)
                    .setUsesChronometer(false)
                    .setProgress(0, 0, false);
            if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(LINGER_MS);
            if (Build.VERSION.SDK_INT >= 36) {
                Api36.finished(b, state == DONE ? Lang.t("完成") : state == FAILED ? Lang.t("失败") : Lang.t("结束"));
            }
        } else {
            b.setOngoing(true)
                    .setWhen(s == null ? System.currentTimeMillis() : s.startWall)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(false);
            // **A measured bar, now that there is a measurement.** The row was
            // indeterminate on purpose while the only truthful statement was
            // "it started at T"; the island reads the renderer's atomics, so
            // the same number can drive this bar. Before the first sample it
            // stays indeterminate rather than claiming 0 %.
            final int pct = s == null ? -1 : s.pct;
            if (pct >= 0) b.setProgress(100, pct, false);
            else b.setProgress(0, 0, true);
            if (Build.VERSION.SDK_INT >= 31) {
                b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
            }
            if (Build.VERSION.SDK_INT >= 36) {
                Api36.running(b, pct >= 0 ? (batch ? step + " · " + pct + "%" : pct + "%")
                        : (batch ? step : clock));
            }
        }

        attachHyperOs(b, state, clock, label, note);
        return b.build();
    }

    /**
     * HyperOS 2 focus notification / HyperOS 3 小米超级岛, client-side route:
     * one JSON string in {@code miui.focus.param}. Both generations share the
     * protocol; HyperOS 2 reads {@code ticker}+{@code baseInfo}, HyperOS 3
     * additionally reads {@code param_island}.
     *
     * <p>Text-only on purpose: every picture slot in Xiaomi's template library
     * wants an HTTPS URL or a {@code miui.focus.pic_*} Icon, and an export
     * card has nothing to show that is worth downloading. A field the running
     * template does not know is ignored by the system, so an incomplete island
     * degrades to the focus card instead of failing.
     *
     * <p>{@code filterWhenNoPermission:false} is the important one: without
     * the grant Xiaomi falls back to the ordinary notification, and this row
     * stays visible instead of being filtered away.
     */
    private void attachHyperOs(Notification.Builder b, int state, String clock,
                               String label, String note) {
        try {
            final boolean finished = state != RUNNING;
            final JSONObject v2 = new JSONObject();
            v2.put("protocol", 1);
            v2.put("business", "export");
            v2.put("updatable", true);
            v2.put("islandFirstFloat", false);
            v2.put("enableFloat", false);
            v2.put("filterWhenNoPermission", false);
            final Session cur = session;
            final boolean batchNow = cur != null && cur.total > 1;
            final String stepNow = batchNow
                    ? Math.min(Math.max(1, cur.index), cur.total) + "/" + cur.total : "";
            v2.put("ticker", finished
                    ? Lang.f("导出%s %s", state == DONE ? Lang.t("完成") : state == FAILED ? Lang.t("失败") : Lang.t("结束"), clock)
                    : (batchNow ? Lang.f("导出 %s · %s", stepNow, clock) : Lang.f("导出 %s", clock)));
            v2.put("aodTitle", finished ? Lang.t("SpektraLab 导出") : Lang.f("导出中 %s", clock));

            final JSONObject base = new JSONObject();
            base.put("title", state == DONE ? Lang.t("导出完成")
                    : state == FAILED ? Lang.t("导出失败")
                    : state == STOPPED ? Lang.t("导出结束") : Lang.t("正在导出"));
            final int pctNow = cur == null ? -1 : cur.pct;
            base.put("content", finished
                    ? ((note.isEmpty() ? "" : note + " · ") + Lang.f("用时 %s", clock))
                    : (label.isEmpty() ? Lang.f("已用 %s", clock) : label + Lang.f(" · 已用 %s", clock))
                      + (batchNow ? " · " + stepNow : "")
                      + (pctNow >= 0 ? " · " + pctNow + "%" : ""));
            base.put("type", 1);
            base.put("colorTitle", "#2130FF");
            v2.put("baseInfo", base);

            final JSONObject hint = new JSONObject();
            hint.put("type", 1);
            hint.put("title", clock);
            hint.put("content", label);
            v2.put("hintInfo", hint);

            final JSONObject island = new JSONObject();
            island.put("islandProperty", 1);
            final JSONObject textInfo = new JSONObject();
            textInfo.put("frontTitle", finished ? Lang.t("导出") : Lang.t("导出中"));
            final int pctIsland = cur == null ? -1 : cur.pct;
            textInfo.put("title", (!finished && pctIsland >= 0) ? pctIsland + "%" : clock);
            textInfo.put("content", finished ? note : label);
            textInfo.put("useHighLight", false);
            final JSONObject left = new JSONObject();
            left.put("type", 1);
            left.put("textInfo", textInfo);
            final JSONObject big = new JSONObject();
            big.put("imageTextInfoLeft", left);
            island.put("bigIslandArea", big);
            final JSONObject smallText = new JSONObject();
            smallText.put("frontTitle", clock);
            final JSONObject small = new JSONObject();
            small.put("textInfo", smallText);
            island.put("smallIslandArea", small);
            final JSONObject share = new JSONObject();
            share.put("title", "SpektraLab");
            share.put("content", Lang.t("正在导出照片"));
            share.put("shareContent", "SpektraLab · " + label);
            island.put("shareData", share);
            v2.put("param_island", island);

            final JSONObject root = new JSONObject();
            root.put("param_v2", v2);

            final Bundle x = new Bundle();
            x.putString("miui.focus.param", root.toString());
            b.addExtras(x);
        } catch (Throwable t) {
            // Extras are a carrier, not a requirement.
        }
    }

    /**
     * Android 16 live-update surface. Kept in its own class so a process on
     * Android 7-15 never has to resolve {@code ProgressStyle} or
     * {@code setShortCriticalText} while verifying {@code ExportService}.
     */
    private static final class Api36 {
        static void running(Notification.Builder b, String chip) {
            b.setShortCriticalText(chip);
            // Indeterminate: the export API has no progress to report.
            b.setStyle(new Notification.ProgressStyle().setProgressIndeterminate(true));
            final Bundle x = new Bundle();
            // setRequestPromotedOngoing is API 36.1; compiling against 36 the
            // documented route is this extra, and it stays valid afterwards.
            x.putBoolean("android.requestPromotedOngoing", true);
            b.addExtras(x);
        }

        static void finished(Notification.Builder b, String chip) {
            b.setShortCriticalText(chip);
            final Notification.ProgressStyle ps = new Notification.ProgressStyle().setProgress(100);
            ps.addProgressSegment(new Notification.ProgressStyle.Segment(100));
            b.setStyle(ps);
        }
    }

    // --------------------------------------------------------------- helpers

    /**
     * Resolved by name: this build has no generated {@code R} class
     * ({@code aapt package -m} writes the APK directly), and every other
     * drawable in the app is looked up the same way. Cached because a
     * once-a-second row should not pay for a resource lookup.
     */
    private int smallIcon() {
        if (iconId == 0) {
            try {
                iconId = getResources().getIdentifier(
                        "ic_export_white", "drawable", getPackageName());
            } catch (Throwable ignored) { }
            if (iconId == 0) iconId = android.R.drawable.stat_sys_download;
        }
        return iconId;
    }

    private static int immutable() {
        return Build.VERSION.SDK_INT >= 23
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
    }

    /** {@code m:ss}, or {@code h:mm:ss} past the hour; ASCII digits only. */
    static String clock(long ms) {
        final long sec = Math.max(0L, ms) / 1000L;
        final long h = sec / 3600L;
        final long m = (sec % 3600L) / 60L;
        final long s = sec % 60L;
        if (h > 0) return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(java.util.Locale.US, "%d:%02d", m, s);
    }
}
