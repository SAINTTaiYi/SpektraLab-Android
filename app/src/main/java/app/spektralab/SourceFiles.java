/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Materialize a ContentResolver source without confusing a filename with an identity. */
final class SourceFiles {
    private SourceFiles() { }
    @FunctionalInterface interface Open { InputStream stream() throws IOException; }

    static File cached(File importRoot, String source, String displayName, long expected, Open open)
            throws IOException {
        // Do not inspect or migrate legacy copies: their names cannot prove
        // which URI they were made from. A URI-specific subdirectory retains
        // the extension and display name passed to the native RAW codecs.
        final File dir = new File(new File(importRoot, "by-uri-v1"), digest(source));
        final File dst = new File(dir, leaf(displayName));
        if (expected > 0 && dst.isFile() && dst.length() >= expected) return dst;
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
            throw new IOException("cannot create source cache directory");
        for (int attempt = 0; attempt < 2; ++attempt) {
            final File part = File.createTempFile("source-", ".part", dir);
            try {
                try (InputStream in = open.stream()) {
                    if (in == null) throw new IOException("source provider didn't open this document");
                    try (FileOutputStream out = new FileOutputStream(part)) {
                        final byte[] buf = new byte[64 * 1024];
                        for (int n; (n = in.read(buf)) != -1; ) {
                            if (n > 0) out.write(buf, 0, n);
                        }
                    }
                }
                // Some providers under-report size. Reject a short or empty
                // transfer, never discard an otherwise complete longer copy.
                if (part.length() == 0 || (expected > 0 && part.length() < expected)) continue;
                // Same-directory rename: a reader sees the old complete file
                // or the new complete file, never a partially written source.
                if (!part.renameTo(dst)) throw new IOException("cannot publish the source copy");
                return dst;
            } finally {
                if (part.exists()) part.delete();
            }
        }
        throw new IOException("source provider returned an incomplete file");
    }

    private static String leaf(String name) {
        final String n = name == null ? "" : new File(name.replace('\\', '/')).getName();
        return n.isEmpty() || n.equals(".") || n.equals("..") || n.indexOf(0) >= 0 ? "photo" : n;
    }

    /** The directory name a source's copy lives under; {@link ImportCache} reads it too. */
    static String digest(String id) {
        try {
            final byte[] d = MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));
            final char[] h = "0123456789abcdef".toCharArray();
            final char[] chars = new char[d.length * 2];
            for (int i = 0; i < d.length; ++i) {
                chars[i * 2] = h[(d[i] & 255) >>> 4];
                chars[i * 2 + 1] = h[d[i] & 15];
            }
            return new String(chars);
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 required by Java", e);
        }
    }
}
