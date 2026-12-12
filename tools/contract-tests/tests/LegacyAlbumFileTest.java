/* SPDX-License-Identifier: GPL-3.0-or-later */
package app.spektralab.compat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

public final class LegacyAlbumFileTest {
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("legacy-pictures").toFile();
        File album = new File(root, "Pictures/SpektraLab");
        File src = new File(root, "render.tmp");
        byte[] payload = new byte[600123];
        new java.util.Random(47).nextBytes(payload);
        try {
            Files.write(src.toPath(), payload);
            File f = LegacyAlbumFile.publish(src, album, "print.jpg", complete -> {
                Assert.ok(Arrays.equals(payload, Files.readAllBytes(complete.toPath())), "index sees complete bytes");
                Assert.ok(!complete.isHidden(), "published file is not hidden");
                return complete;
            });
            Assert.eq("print.jpg", f.getName(), "stable export name");
            Files.write(f.toPath(), new byte[]{7});
            File next = LegacyAlbumFile.publish(src, album, "print.jpg", complete -> complete);
            Assert.eq("print_1.jpg", next.getName(), "suffix only the new file");
            Assert.eq(1, f.length(), "previous user's file untouched");
            Assert.fails(() -> LegacyAlbumFile.publish(src, album, "failed.dng", complete -> null), "null row fails");
            Assert.fails(() -> LegacyAlbumFile.publish(src, album, "failed.tif", complete -> { throw new IOException("provider"); }), "index error fails");
            Assert.fails(() -> LegacyAlbumFile.publish(src, album, "../outside.jpg", complete -> complete), "no traversal");
            Files.write(src.toPath(), new byte[0]);
            Assert.fails(() -> LegacyAlbumFile.publish(src, album, "empty.jpg", complete -> complete), "no empty export");
            Assert.eq(2, album.list().length, "only the two committed files remain");
            System.out.println("  LegacyAlbumFileTest: " + Assert.checks + " checks");
        } finally {
            if (album.isDirectory()) for (File f : album.listFiles()) f.delete();
            album.delete(); album.getParentFile().delete(); src.delete(); root.delete();
        }
    }
}
