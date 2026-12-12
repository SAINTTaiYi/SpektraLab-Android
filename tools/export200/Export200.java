// SPDX-License-Identifier: GPL-3.0-or-later
import android.graphics.BitmapFactory;
import app.spektralab.engine.FotuFilm;
import app.spektralab.engine.SpektraLabEngine;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;

// Calls the APK's own Java/JNI classes. This is not an Activity test and it
// does not replace the source, generate pixels, or publish to MediaStore.
public final class Export200 {
    private static void verify(String label, File file, int width, int height, long start) {
        final BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), o);
        if (o.outWidth != width || o.outHeight != height || !"image/jpeg".equals(o.outMimeType))
            throw new AssertionError(label + " wrong file dimensions/type: " + o.outWidth + "x" + o.outHeight);
        System.out.printf(Locale.ROOT, "PASS %s %dx%d %d B %.3f s%n", label,
                width, height, file.length(), (System.nanoTime() - start) / 1e9);
        System.out.flush();
    }
    public static void main(String[] a) throws Exception {
        final String lib = a[0], res = a[1], input = a[2];
        final File out = new File(a[3]);
        final String which = a.length > 4 ? a[4] : "both";
        if (!Arrays.asList("both", "spk", "fotu").contains(which)) throw new IllegalArgumentException(which);
        final BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(input, o);
        if (!"image/jpeg".equals(o.outMimeType) || (long)o.outWidth * o.outHeight < 190_000_000L)
            throw new IllegalArgumentException("pass a real original-resolution 200 MP JPEG");
        System.out.printf(Locale.ROOT, "INPUT %dx%d %d B%n", o.outWidth, o.outHeight, new File(input).length());
        System.out.flush();
        if (!"fotu".equals(which)) {
            SpektraLabEngine.prepare(lib);
            final long start = System.nanoTime();
            final File jpg = new File(out, "spk.jpg");
            try (SpektraLabEngine e = SpektraLabEngine.create(res + "/resources");
                 SpektraLabEngine.Session s = e.openJpegRows(input)) {
                s.setParams("{\"film_stock\":\"fujifilm_c200\",\"print_stock\":\"fujifilm_crystal_archive_typeii\","
                        + "\"input_color_space\":\"sRGB\",\"input_cctf_decoding\":true,"
                        + "\"output_color_space\":\"sRGB\",\"output_cctf_encoding\":true,\"preview_long_edge\":1536}");
                s.markOneShotExport();
                int[] r = s.exportJpeg(jpg.getAbsolutePath(), 95, 512, "full");
                if (r == null || r[0] != o.outWidth || r[1] != o.outHeight)
                    throw new AssertionError("SPK result " + Arrays.toString(r));
            }
            verify("SPK", jpg, o.outWidth, o.outHeight, start);
        }
        if (!"spk".equals(which)) {
            final File jpg = new File(out, "fotu.jpg");
            final String root = res + "/fotufilm";
            final long start = System.nanoTime();
            final int rc = FotuFilm.process(root, root + "/cfg/c200/crystal-archive/", input,
                    jpg.getAbsolutePath(), "c200", "paper_crystal_archive.bin", 0, false,
                    0f,0f,0f,1f,0f,0.98f,0f,0f,0f,0f,0f,0f,0f,
                    new File(out, "cache").getAbsolutePath(), null, 0f, "");
            System.out.println(FotuFilm.lastLog());
            if (rc != 0) throw new AssertionError("Fotu rc=" + rc);
            verify("FOTU", jpg, o.outWidth, o.outHeight, start);
        }
    }
}
