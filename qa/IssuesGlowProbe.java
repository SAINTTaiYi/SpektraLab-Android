// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.graphics.BitmapFactory;
import app.spektralab.engine.FotuFilm;
import app.spektralab.engine.SpektraLabEngine;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/** Actual signed DEX entrypoints, real Z50 lossless RAW at native output size. */
final class IssuesGlowProbe {
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private static String opticalWire() throws Exception {
        final Class<?> u = Class.forName("sun.misc.Unsafe");
        final Field f = u.getDeclaredField("THE_ONE"); f.setAccessible(true);
        final Object app = u.getMethod("allocateInstance", Class.class).invoke(f.get(null), MainActivity.class);
        final String[] names = {"glowAmount", "glowRange", "glowSpread", "glowWarmth", "glowDirection", "glowSoftness"};
        final float[] controls = {85f, 22f, 58f, 20f, 0f, 50f};
        final Field style = MainActivity.class.getDeclaredField("glowStyle"); style.setAccessible(true); style.setInt(app, 1);
        for (int i = 0; i < names.length; ++i) {
            final Field c = MainActivity.class.getDeclaredField(names[i]); c.setAccessible(true); c.setFloat(app, controls[i]);
        }
        final Method m = MainActivity.class.getDeclaredMethod("fotuOutputGlow"); m.setAccessible(true);
        return (String) m.invoke(app);
    }
    private static void dims(File f, int w, int h, long start) {
        BitmapFactory.Options b = new BitmapFactory.Options(); b.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.toString(), b);
        check("image/jpeg".equals(b.outMimeType) && b.outWidth == w && b.outHeight == h && f.length() > 30000,
                f.getName() + " wrong output " + b.outWidth + "x" + b.outHeight);
        System.out.printf(Locale.ROOT, "PASS %s %dx%d %d B %.1f s%n", f.getName(), w, h,
                f.length(), (System.nanoTime() - start) / 1e9);
        System.out.flush();
    }
    public static void main(String[] a) {
        try {
            final String engine = a[0], lib = a[1], assets = a[2], raw = a[3];
            final File out = new File(a[4]);
            final boolean before = "legacy".equals(a[5]);
            final File cache = new File(out, "scratch"); check(cache.mkdir() || cache.isDirectory(), "cache");
            final String[] mode = {"off", "on", "reset"};
            if ("spk".equals(engine)) {
                SpektraLabEngine.prepare(lib);
                final var e = SpektraLabEngine.create(assets + "/resources");
                final String params = "{\"film_stock\":\"fujifilm_c200\",\"print_stock\":\"fujifilm_crystal_archive_typeii\","
                    + "\"input_color_space\":\"ProPhoto RGB\",\"input_cctf_decoding\":false,\"output_color_space\":\"sRGB\","
                    + "\"auto_exposure\":false,\"grain_active\":false}";
                for (String m : mode) {
                    if ("reset".equals(m)) continue; // SPK's boolean travels through JNI each time
                    long t = System.nanoTime();
                    SpektraLabEngine.setGlow("on".equals(m), 1, .85f, .22f, .58f, .2f, 0, .50f);
                    File file = new File(out, engine + "-" + m + ".jpg");
                    try (var s = e.openRawSession(raw, params, 0, 0)) {
                        final int[] d = s.getDimensions();
                        s.markOneShotExport(); final int[] r = s.exportJpeg(file.toString(), 95, 512, "full");
                        check(r[0] == d[0] && r[1] == d[1], "SPK reduced native size");
                        dims(file, 5600, 3728, t);
                    }
                    e.trimPool();
                }
            } else {
                final String root = assets + "/fotufilm";
                final String glow = before ? "" : ";" + opticalWire();
                for (String m : mode) {
                    long t = System.nanoTime();
                    final File file = new File(out, engine + "-" + m + ".jpg");
                    // Legacy JS/host wiring never passed the panel effect to Fotu; toggling
                    // the SPK global still did not change its own host. Use exact fixed wire after.
                    final String slot = "30=0;31=0;32=0" + ("on".equals(m) ? glow : "");
                    final int rc = FotuFilm.process(root, root + "/cfg/c200/crystal-archive/", raw,
                            file.toString(), "c200", "paper_crystal_archive.bin", 0, false,
                            0f,0f,0f,1f,0f,.98f,0f,0f,0f,0f,0f,0f,0f,cache.toString(),null,0f,slot);
                    check(rc == 0, "Fotu: " + FotuFilm.lastLog());
                    dims(file, 5568, 3712, t);
                }
            }
            Runtime.getRuntime().halt(0);
        } catch (Throwable t) { t.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2); }
    }
}
