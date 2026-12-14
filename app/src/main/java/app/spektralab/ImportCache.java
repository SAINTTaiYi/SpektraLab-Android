/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The private copies this app keeps of everything it imports.
 *
 * <p>Two kinds, both written the first time a photograph is opened:
 *
 * <ul>
 *   <li>{@code files/import/by-uri-v1/<sha256(uri)>/<name>} -- the whole
 *       original, kept because a picker grant dies with the process on some
 *       ROMs (ColorOS refuses to persist it), and the frame has to reopen
 *       tomorrow. {@link SourceFiles} owns this one.</li>
 *   <li>{@code files/import/<millis>_<name>} -- the same thing on the path
 *       where the grant was refused outright, so the frame's own URI *is*
 *       the copy. {@code privateCopy} owns this one.</li>
 * </ul>
 *
 * <p>Both are full-size photographs: a hundred 50 MP imports is five
 * gigabytes, and until 1.7.8fq nothing ever removed one -- deleting a frame
 * only dropped it from the array, and the copy stayed until the app was
 * uninstalled. On one phone that was reported as "这个 APP 有 7G 这么大吗".
 *
 * <p>What is safe to delete is exactly what no frame points at: a copy whose
 * frame is gone can never be opened again. A copy a frame *does* point at is
 * the only thing standing between that frame and "照片已不可访问" -- it is
 * kept, and {@link #BUDGET_BYTES} does not touch it. Getting the space back
 * from those is the user's call ({@code clearEverything}).
 */
final class ImportCache {
    private ImportCache() { }

    /** The content-addressed directory {@link SourceFiles} fills. */
    static final String BY_URI = "by-uri-v1";
    /** Live-photo clips cut out of the source at import. */
    static final String LIVE = "live";

    /**
     * What the app is willing to keep of copies nothing points at any more.
     *
     * <p>Orphans are deleted on the spot by {@link #sweep}, so this only
     * matters when a sweep could not run (a crash between delete-frame and
     * sweep) or when a copy is newer than the in-flight grace.
     */
    static final long BUDGET_BYTES = 2L * 1024L * 1024L * 1024L;

    /**
     * A copy younger than this may still be being written, or be a frame that
     * is mid-import; neither is garbage.
     */
    private static final long IN_FLIGHT_MS = 10L * 60L * 1000L;

    static File root(Context c) {
        return new File(c.getFilesDir(), "import");
    }

    /** What the copies occupy. */
    static final class Usage {
        long bytes;
        int files;
        /** The part no frame points at: what {@link #sweep} would free. */
        long orphanBytes;
        int orphans;
    }

    static final class Swept {
        long bytes;
        int files;
        /** What is still there afterwards, including what frames need. */
        long remaining;
    }

    /** "1.2 GB" / "740 MB" -- the one number a settings row has room for. */
    static String human(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0);
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.0f MB", bytes / 1048576.0);
        }
        if (bytes >= 1024L) {
            return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    /** Refreshes the LRU clock of a copy that was just used. */
    static void touch(File file) {
        if (file == null) return;
        // Returns false on a read-only volume; the clock is a hint, not a rule.
        if (file.isFile()) file.setLastModified(System.currentTimeMillis());
    }

    /**
     * Walks the copies without deleting anything.
     *
     * @param keepUris  {@code content://} sources a frame still points at
     * @param keepPaths absolute paths a frame still points at (a copy that is
     *                  itself the frame's URI, and the live clips)
     */
    static Usage measure(File root, Set<String> keepUris, Set<String> keepPaths) {
        final Usage out = new Usage();
        final Set<String> keepDigests = digests(keepUris);
        for (Item item : items(root, keepDigests, keepPaths)) {
            out.bytes += item.bytes;
            out.files += item.files;
            if (item.orphan) {
                out.orphanBytes += item.bytes;
                out.orphans += item.files;
            }
        }
        return out;
    }

    /**
     * Deletes every copy nothing points at.
     *
     * @param keepUris    sources a frame still needs (a {@code content://} URI
     *                    keeps its whole {@code by-uri-v1/<digest>} directory)
     * @param keepPaths   absolute paths a frame still needs
     * @param budget      when the survivors are over this, nothing more is
     *                    deleted -- they are all a frame's own copy, and that
     *                    is the half a sweep must never take. Pass a negative
     *                    number to skip the check.
     * @param force       delete even a copy younger than the in-flight grace.
     *                    An explicit "clear" from the user sets this; the
     *                    background sweep does not.
     */
    static Swept sweep(File root, Set<String> keepUris, Set<String> keepPaths,
                       long budget, boolean force) {
        final Swept out = new Swept();
        if (root == null || !root.isDirectory()) return out;
        final Set<String> keepDigests = digests(keepUris);
        final long now = System.currentTimeMillis();
        for (Item item : items(root, keepDigests, keepPaths)) {
            final boolean victim = item.orphan && (force || now - item.newest > IN_FLIGHT_MS);
            if (victim) {
                out.bytes += item.delete();
            } else {
                out.remaining += item.bytes;
            }
        }
        if (budget >= 0 && out.remaining > budget) {
            // Nothing here is safe to drop: every byte left belongs to a frame
            // that would then need its original file back. The caller shows the
            // number and offers the deliberate clear instead.
            out.remaining = out.remaining;
        }
        return out;
    }

    // ── internals ──────────────────────────────────────────────────────────

    /** One entry of the cache: a by-uri directory, a legacy file, or a clip. */
    private static final class Item {
        final File file;
        final boolean orphan;
        final long bytes;
        final int files;
        final long newest;

        Item(File file, boolean orphan, long bytes, int files, long newest) {
            this.file = file;
            this.orphan = orphan;
            this.bytes = bytes;
            this.files = files;
            this.newest = newest;
        }

        long delete() {
            long freed = 0;
            if (file.isDirectory()) {
                final File[] kids = file.listFiles();
                if (kids != null) for (File kid : kids) freed += delete(kid);
                if (file.delete()) freed += 0;   // directories carry no bytes
            } else if (file.delete()) {
                freed += bytes;
            }
            return freed;
        }

        private static long delete(File f) {
            if (f.isDirectory()) {
                long freed = 0;
                final File[] kids = f.listFiles();
                if (kids != null) for (File kid : kids) freed += delete(kid);
                f.delete();
                return freed;
            }
            final long n = f.length();
            return f.delete() ? n : 0;
        }
    }

    private static List<Item> items(File root, Set<String> keepDigests, Set<String> keepPaths) {
        final List<Item> out = new ArrayList<>();
        final File[] top = root.listFiles();
        if (top == null) return out;
        for (File entry : top) {
            final String name = entry.getName();
            if (entry.isDirectory() && BY_URI.equals(name)) {
                final File[] dirs = entry.listFiles();
                if (dirs == null) continue;
                for (File dir : dirs) {
                    if (!dir.isDirectory()) continue;
                    out.add(new Item(dir, !keepDigests.contains(dir.getName()),
                            sizeOf(dir), countOf(dir), newestOf(dir)));
                }
            } else if (entry.isDirectory() && LIVE.equals(name)) {
                final File[] clips = entry.listFiles();
                if (clips == null) continue;
                for (File clip : clips) {
                    out.add(new Item(clip, !keepPaths.contains(clip.getAbsolutePath()),
                            clip.length(), 1, clip.lastModified()));
                }
            } else {
                out.add(new Item(entry, !keepPaths.contains(entry.getAbsolutePath()),
                        entry.isFile() ? entry.length() : sizeOf(entry),
                        entry.isFile() ? 1 : countOf(entry), newestOf(entry)));
            }
        }
        return out;
    }

    private static Set<String> digests(Set<String> uris) {
        final Set<String> out = new HashSet<>();
        if (uris != null) for (String uri : uris) out.add(SourceFiles.digest(uri));
        return out;
    }

    private static long sizeOf(File dir) {
        long total = 0;
        final File[] kids = dir.listFiles();
        if (kids != null) for (File kid : kids) total += kid.isDirectory() ? sizeOf(kid) : kid.length();
        return total;
    }

    private static int countOf(File dir) {
        int n = 0;
        final File[] kids = dir.listFiles();
        if (kids != null) for (File kid : kids) n += kid.isDirectory() ? countOf(kid) : 1;
        return n;
    }

    /**
     * The newest <em>file</em> under this entry, which is the copy's own clock.
     *
     * <p>Directories are skipped on purpose: their mtime moves whenever anything
     * is created in them (`createTempFile` + rename is how {@link SourceFiles}
     * publishes), so counting it would let a directory stay "fresh" forever and
     * never be swept.
     */
    private static long newestOf(File dir) {
        if (dir.isFile()) return dir.lastModified();
        long newest = 0;
        final File[] kids = dir.listFiles();
        if (kids != null) {
            for (File kid : kids) newest = Math.max(newest, kid.isDirectory() ? newestOf(kid) : kid.lastModified());
        }
        return newest == 0 ? dir.lastModified() : newest;
    }
}
