// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.graphics.BitmapFactory;
import app.spektralab.engine.FotuFilm;
import java.io.File;
import java.io.RandomAccessFile;
import java.util.Locale;

/** Calls the shipping ART/JNI entry, with a read-only test photo and no album. */
final class FotuGlowSpaceProbe {
    static void need(boolean b, String why) { if (!b) throw new AssertionError(why); }
    public static void main(String[] a) {
        try {
            final String root = a[0];
            final File out = new File(a[3]);
            final int edge = Integer.parseInt(a[4]), expect = Integer.parseInt(a[5]);
            final int w = Integer.parseInt(a[6]), h = Integer.parseInt(a[7]);
            // The default film grain is already part of the S60 banded law.
            // A grain: override selects a different, slower crystal-bank route.
            final String slots = "off".equals(a[8]) ? "" : "glow:1,1.0,0.31,0.5,0.0,0.0,0.5";
            final long start = System.nanoTime();
            final int rc = FotuFilm.process(root, root + "/cfg/c200/crystal-archive/", a[1],
                    out.getAbsolutePath(), "c200", "paper_crystal_archive.bin", edge, false,
                    0,0,0,1,0,.98f,0,0,0,0,0,0,0,a[2],null,0,slots);
            final double sec = (System.nanoTime() - start) / 1e9;
            final String log = String.valueOf(FotuFilm.lastLog());
            // Copy only the native outcome (not photo names or absolute paths).
            for (String line : log.split("\n")) {
                if (line.startsWith("JPEG glow failed:") || line.startsWith("JPEG encode failed:")
                        || line.startsWith("process_region ") || line.startsWith("[r5-grain-cache]")
                        || line.startsWith("[s60-fotu-export]")
                        || line.startsWith("could not reserve RGB")) System.out.println(line);
            }
            need(rc == expect, "unexpected host return: " + rc + " (wanted " + expect + ")");
            if (rc != 0) {
                need(log.contains("glow scratch reserve: No space left on device"), "different failure");
                need(!out.exists(), "partial JPEG left behind");
                if (rc == FotuFilm.RESULT_STORAGE_FULL) {
                    String msg = MainActivity.fotuStorageFull().getMessage();
                    need(msg.startsWith("[E-1307] ") && (msg.contains("腾出空间") || msg.contains("Free some space")), msg);
                    System.out.println(msg);
                }
                System.out.printf(Locale.ROOT,"PASS expected failure rc=%d, output absent, %.3f s%n",rc,sec);
            } else {
                BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(out.toString(), bounds);
                need("image/jpeg".equals(bounds.outMimeType) && (w == 0 || (w == bounds.outWidth && h == bounds.outHeight)),
                        "wrong JPEG dimensions " + bounds.outWidth + "x" + bounds.outHeight);
                try (RandomAccessFile f = new RandomAccessFile(out,"r")) {
                    need(f.length() > 1024 && f.readUnsignedShort() == 0xffd8, "SOI");
                    f.seek(f.length()-2);
                    need(f.readUnsignedShort() == 0xffd9, "EOI");
                }
                System.out.printf(Locale.ROOT,"PASS JPEG %dx%d %d B edge=%d glow=%s %.3f s%n",bounds.outWidth,bounds.outHeight,out.length(),edge,a[8],sec);
            }
            System.out.flush();
            Runtime.getRuntime().halt(0);
        } catch (Throwable x) { x.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2); }
    }
}
