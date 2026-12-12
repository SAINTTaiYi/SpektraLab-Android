package app.spektralab.engine;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The two packed asset trees, unpacked once per build.
 *
 * <p>`assets/pack-core.lz` carries the engine's measured film profiles, its
 * spectral constants, the print-frame PNGs, the lens database and the
 * licences; `assets/pack-fotu.lz` carries the second engine's 39.9 MB of
 * film/paper configurations.  Deflate's 32 KiB window cannot see that two of
 * those configurations are 99% identical, so the zip spent 5.34 MiB on bytes
 * LZMA stores in 0.41 MiB; the two streams together are 12.4 MiB where the
 * zip paid 22.2 MiB.
 *
 * <p>Two streams, not one: `core` is what the engine needs before it can be
 * created, so it is unpacked on the launch thread, while `fotu` is already
 * unpacked on a background thread today.  Splitting keeps the launch thread's
 * share at what it copies now.  Measured: 10.11 + 2.26 MiB -- the split costs
 * nothing, because the two trees share no bytes.
 *
 * <p>This replaces the two copies the app used to make
 * (`copyAssetTree("resources")` and `FotuFilm.unpack`), so an upgrade that
 * changed one shader no longer re-copies 78 MB, and one that changed nothing
 * copies nothing.
 *
 * <p>Fonts and the i18n tables are not in either pack: the launch plate needs
 * them before the unpacker can finish, so they stay ordinary assets.
 */
public final class AssetPack {
    public interface Progress {
        void onFile(int done, int total);
    }

    private static final Object LOCK = new Object();
    private static volatile boolean loaded;
    private static volatile String loadError;
    /**
     * Ids this process has already swapped in.
     *
     * <p>**A check we cannot satisfy must never cost a second swap.** The
     * completeness test below used to demand `frames/index.txt`, which the
     * build does not ship: every `ensure("core")` therefore answered "not
     * intact" and unpacked the 28 MB tree again -- swapping `pack-core`
     * under a live engine, which also takes the mirrored SPIR-V tree with it.
     * The first symptom was 125 failed film cards and a phone that never
     * cooled down (SL-261212-52A6). One id, one unpack, per process.
     */
    private static final java.util.HashSet<String> SWAPPED = new java.util.HashSet<>();

    private AssetPack() {}

    /** Loads the native unpacker from the app's own library directory. */
    public static void prepare(String libDir) {
        synchronized (LOCK) {
            if (loaded || loadError != null) return;
            try {
                System.load(new File(libDir, "libspkpack.so").getAbsolutePath());
                loaded = true;
            } catch (Throwable t) {
                loadError = String.valueOf(t);
                try { app.spektralab.DebugSink.text("pack", "libspkpack not loaded: " + t); } catch (Throwable ignored) {}
            }
        }
    }

    public static boolean ready() { return loaded; }

    public static String failure() { return loadError; }

    /** The APK's content hash for one pack, or "" when the build predates it. */
    public static String id(Context context, String name) {
        try (InputStream in = context.getAssets().open("pack-" + name + ".id")) {
            final byte[] b = new byte[64];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new String(b, 0, off, java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * One unpacked tree, unpacking it first when this build has not been seen.
     *
     * @param name "core" or "fotu"
     * @throws IOException when the pack cannot be opened or unpacked; the
     *     caller must not fall back to reading assets, because half of them
     *     are not there any more.
     */
    public static File ensure(Context context, String name) throws IOException {
        return ensure(context, name, null);
    }

    public static File ensure(Context context, String name, Progress progress) throws IOException {
        final File root = new File(context.getFilesDir(), "pack-" + name);
        final String want = id(context, name);
        if (want.isEmpty()) {
            throw new IOException("assets/pack-" + name + ".id is missing from this build");
        }
        if (intact(root, name, want)) return root;
        synchronized (LOCK) {
            if (intact(root, name, want)) return root;
            if (SWAPPED.contains(name + ":" + want)) {
                // Already unpacked by this process; a failing check is a bug,
                // not a reason to swap the tree out from under the engine.
                try {
                    app.spektralab.DebugSink.text("pack", name + " present but not intact; keeping it");
                } catch (Throwable ignored) { }
                return root;
            }
            prepare(context.getApplicationInfo().nativeLibraryDir);
            if (!loaded) throw new IOException("libspkpack did not load: " + loadError);
            final File tmp = new File(context.getFilesDir(), "pack-" + name + ".tmp");
            deleteTree(tmp);
            if (!tmp.mkdirs() && !tmp.isDirectory()) {
                throw new IOException("cannot create " + tmp);
            }
            final long t0 = android.os.SystemClock.uptimeMillis();
            try {
                unpack(context, "pack-" + name + ".lz", tmp, progress);
            } catch (IOException e) {
                deleteTree(tmp);
                throw e;
            }
            // Swap the finished tree in.  The old one is only removed after
            // the new one is in place, so a failure above never leaves the
            // app without a tree it can read.
            final File old = new File(context.getFilesDir(), "pack-" + name + ".old");
            deleteTree(old);
            if (root.exists() && !root.renameTo(old)) {
                deleteTree(root);
            }
            if (!tmp.renameTo(root)) {
                throw new IOException("cannot move " + tmp + " to " + root);
            }
            deleteTree(old);
            writeSmall(new File(root, ".ok"), want);
            SWAPPED.add(name + ":" + want);
            if ("core".equals(name)) {
                // The per-tree copies this class replaced.  Pure cache: 30 MB
                // of engine resources and 48 MB of fotufilm, now duplicated.
                deleteTree(new File(context.getFilesDir(), "resources"));
                deleteTree(new File(context.getFilesDir(), "fotufilm"));
            }
            try {
                app.spektralab.DebugSink.text("pack", name + " unpacked in "
                        + (android.os.SystemClock.uptimeMillis() - t0) + " ms (" + want + ")");
            } catch (Throwable ignored) {}
        }
        return root;
    }

    /** True when the tree carries every file a render needs, without unpacking. */
    private static boolean intact(File root, String name, String want) {
        if (root == null || want.isEmpty()) return false;
        if (!new File(root, ".ok").isFile()) return false;
        if (!want.equals(readSmall(new File(root, ".ok")))) return false;
        if ("core".equals(name)) {
            if (!present(new File(root, "resources/stock_catalog.json"))) return false;
            if (!present(new File(root, "resources/spektrafilm_constants.bin"))) return false;
            if (!new File(root, "resources/profiles").isDirectory()) return false;
            // `frames/index.txt` used to be demanded here and the build does
            // not ship one (the five cards carry under/over/text only), so
            // this test answered `false` forever and every caller re-unpacked.
            if (!new File(root, "frames").isDirectory()) return false;
            if (!present(new File(root, "lensfun/lenses.txt"))) return false;
        } else {
            if (!present(new File(root, "fotufilm/stocks.bin"))) return false;
            if (!present(new File(root, "fotufilm/catalog.txt"))) return false;
            if (!present(new File(root, "fotufilm/rec2020-reflectance-prior.coeff"))) return false;
            if (!new File(root, "fotufilm/cfg").isDirectory()) return false;
        }
        return true;
    }

    private static boolean present(File f) {
        try { return f.isFile() && f.length() > 0; } catch (Throwable t) { return false; }
    }

    private static void unpack(Context context, String asset, File outDir, Progress progress) throws IOException {
        try (AssetFileDescriptor afd = context.getAssets().openFd(asset)) {
            // Uncompressed in the APK (build-apk.sh stores it), so the whole
            // stream is one range of the package file -- no 12 MB copy first.
            final int fd = afd.getParcelFileDescriptor().getFd();
            final int rc = nativeUnpack(fd, afd.getStartOffset(), afd.getLength(),
                    outDir.getAbsolutePath(), progress);
            if (rc != 0) throw new IOException(asset + " unpack failed: " + rc);
            return;
        } catch (IOException e) {
            // `openFd` refuses a deflated entry.  A package built by something
            // that ignored that still has to work: copy it out and unpack the
            // copy.  Costs the pack's size of scratch, only on first launch.
            final File copy = new File(context.getFilesDir(), asset + ".tmp");
            try (InputStream in = context.getAssets().open(asset);
                 FileOutputStream out = new FileOutputStream(copy)) {
                final byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            try (FileInputStream in = new FileInputStream(copy);
                 android.os.ParcelFileDescriptor pfd =
                         android.os.ParcelFileDescriptor.dup(in.getFD())) {
                final int rc = nativeUnpack(pfd.getFd(), 0, copy.length(),
                        outDir.getAbsolutePath(), progress);
                if (rc != 0) throw new IOException(asset + " unpack failed: " + rc);
            } finally {
                //noinspection ResultOfMethodCallIgnored
                copy.delete();
            }
        }
    }

    private static String readSmall(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            final byte[] b = new byte[(int) Math.min(f.length(), 64)];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new String(b, 0, off, java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void writeSmall(File f, String text) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable t) {
            // The marker only saves the next unpack; the tree is complete.
        }
    }

    private static void deleteTree(File f) {
        if (f == null) return;
        final File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static native int nativeUnpack(int fd, long offset, long length,
                                           String outDir, Progress progress);
}
