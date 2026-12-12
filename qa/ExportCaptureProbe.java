// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import app.spektralab.compat.format.ContainerInspector;
import app.spektralab.compat.format.LivePhotoAssembler;
import app.spektralab.engine.CaptureExif;
import app.spektralab.engine.FotuFilm;
import app.spektralab.engine.GpsExif;
import app.spektralab.engine.JpegExif;
import app.spektralab.engine.SpektraLabEngine;
import app.spektralab.engine.TiffExportExif;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Uses the real ART DEX and JNI writers, without installing an Activity or touching MediaStore. */
public final class ExportCaptureProbe {
    private static final String LOOK = "{\"film_stock\":\"fujifilm_c200\",\"print_stock\":\"fujifilm_crystal_archive_typeii\","
            + "\"output_color_space\":\"sRGB\",\"output_cctf_encoding\":true,\"auto_exposure\":false,\"grain_active\":false";
    private static final String RAW = LOOK + ",\"input_color_space\":\"ProPhoto RGB\",\"input_cctf_decoding\":false}";
    private static final String JPEG = LOOK + ",\"input_color_space\":\"sRGB\",\"input_cctf_decoding\":true}";
    private static void check(boolean test, String why) { if (!test) throw new AssertionError(why); }
    private static Method method(String name, Class<?>... signature) throws Exception {
        Method m = MainActivity.class.getDeclaredMethod(name, signature); m.setAccessible(true); return m;
    }
    private static void field(MainActivity a, String name, Object v) throws Exception {
        Field f = MainActivity.class.getDeclaredField(name); f.setAccessible(true); f.set(a, v);
    }
    private static MainActivity withoutCanvas() throws Exception {
        Class<?> u = Class.forName("sun.misc.Unsafe");
        Field f = u.getDeclaredField("THE_ONE"); f.setAccessible(true);
        MainActivity a = (MainActivity)u.getMethod("allocateInstance", Class.class).invoke(f.get(null), MainActivity.class);
        field(a, "currentFrame", -1);
        return a;
    }
    private static void verifyJpeg(File file, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.toString(), o);
        check(o.outWidth == w && o.outHeight == h && "image/jpeg".equals(o.outMimeType),
                file.getName()+" wrong JPEG size "+o.outWidth+"x"+o.outHeight);
    }
    private static CaptureExif load(MainActivity a, File f, boolean raw) throws Exception {
        return (CaptureExif)method("loadCaptureExif", Uri.class, String.class)
                .invoke(a, Uri.fromFile(f), raw ? f.toString() : null);
    }
    private static void annotate(File jpeg, CaptureExif c, GpsExif.Fix g, boolean srgb) throws Exception {
        method("annotateJpegExport", File.class, CaptureExif.class, GpsExif.Fix.class, boolean.class)
                .invoke(null, jpeg, c, g, srgb);
    }
    private static void runFotu(String assets, File input, File out, int edge, File scratch, String extra) throws Exception {
        final String root = assets + "/fotufilm";
        final int rc = FotuFilm.process(root, root + "/cfg/c200/crystal-archive/", input.toString(), out.toString(),
                "c200", "paper_crystal_archive.bin", edge, false, 0f,0f,0f,1f,0f,.98f,0f,0f,0f,0f,0f,0f,0f,
                scratch.toString(),null,0f,"30=0;31=0;32=0"+extra);
        check(rc == 0 && out.length() > 128,"Fotu writer "+out.getName()+": "+FotuFilm.lastLog());
    }
    private static void nativeCapture(CaptureExif c, GpsExif.Fix gps) {
        SpektraLabEngine.setExportCapture(JpegExif.captureApp1(c, gps, 1, 1, true));
    }
    private static void run(String[] a) throws Exception {
        final boolean legacy = a[0].equals("before");
        final String lib = a[1], assets = a[2];
        final File raw = new File(a[3]), work = new File(a[4]), input = new File(a[5]), clip = new File(a[6]);
        final File scratch = new File(work,"fotu-cache"); check(scratch.isDirectory() || scratch.mkdir(),"scratch");
        final MainActivity activity = withoutCanvas();
        field(activity, "rawFilePath", raw.toString());
        field(activity, "sourceUri", Uri.fromFile(raw));
        SpektraLabEngine.prepare(lib);
        final SpektraLabEngine spk = SpektraLabEngine.create(assets+"/resources");
        final CaptureExif camera = legacy ? null : load(activity,raw,true);
        if (!legacy) check(camera.hasBasics(), "RAW header independent of null preview session");

        final File spkRaw = new File(work,"spk-raw.jpg");
        try (var s = spk.openRawSession(raw.toString(),RAW,0,0)) {
            if (legacy) {
                String[] fields = (String[])method("sourceExifForExport").invoke(activity);
                check(Arrays.stream(fields).allMatch(String::isEmpty), "914 RAW reader requires canvas session");
                SpektraLabEngine.setExportExif(fields[0],fields[1],fields[2],fields[3],fields[4],fields[5],fields[6]);
            } else {
                method("fillRawExportExif", CaptureExif.class, SpektraLabEngine.Session.class)
                        .invoke(null,camera,s);
                nativeCapture(camera,null);
            }
            s.markOneShotExport();
            try { s.exportJpeg(spkRaw.toString(),95,512,"full"); }
            finally { if (!legacy) SpektraLabEngine.setExportCapture(null); }
        }
        verifyJpeg(spkRaw,5600,3728);
        spk.trimPool();
        System.out.println("PASS SPK Z50 full RAW JPEG (no preview session) 5600x3728");
        final File fotuRaw = new File(work,"fotu-raw.jpg");
        runFotu(assets,raw,fotuRaw,0,scratch,"");
        if (legacy) method("annotateFotuExport",File.class,String.class,String.class)
                .invoke(activity,fotuRaw,"c200","crystal-archive");
        else annotate(fotuRaw,camera,null,false);
        verifyJpeg(fotuRaw,5568,3712);
        System.out.println("PASS Fotu Z50 full RAW JPEG 5568x3712");

        field(activity,"rawFilePath",null);
        field(activity,"sourceUri",Uri.fromFile(input));
        final CaptureExif c = legacy ? null : load(activity,input,false);
        final GpsExif.Fix gps = new GpsExif.Fix(); gps.lat = -12.25; gps.lon = 34.5; gps.alt = 3.0;
        final File normal = new File(work,"spk-jpeg.jpg"), hdr = new File(work,"spk-hdr.jpg");
        try (var s = spk.openJpegRows(input.toString())) {
            s.setParams(JPEG);
            if (!legacy) nativeCapture(c,null);
            try {
                s.exportJpeg(normal.toString(),95,512,"full");
                final int[] h = s.exportUltraHdrPixels(hdr.toString(),95,512,"full",0.8f);
                check(h.length >= 9 && h[8] == 1,"SPK gain map not written "+Arrays.toString(h));
            } finally { if (!legacy) SpektraLabEngine.setExportCapture(null); }
            for (String kind : new String[]{"tiff","tifflin","dng"}) {
                File tmp = new File(work,"spk-"+kind+(kind.equals("dng")?".dng":".tif"));
                final int[] d = kind.equals("tiff") ? s.exportTiff(tmp.toString(),"full")
                        : kind.equals("tifflin") ? s.exportTiffLinear(tmp.toString(),"full") : s.exportDng(tmp.toString(),"full");
                if (!legacy) TiffExportExif.attach(tmp,c,kind.equals("tiff") ? gps : null,d[0],d[1],kind.equals("tiff"));
                check(d[0] == 640 && d[1] == 960, kind+" orientation: "+Arrays.toString(d));
            }
        }
        spk.trimPool();
        check(normal.length() > 128,"JPEG size");
        verifyJpeg(normal,640,960);
        verifyJpeg(hdr,640,960);
        final File f = new File(work,"fotu-jpeg.jpg"), t = new File(work,"fotu-tiff.tif");
        runFotu(assets,input,f,0,scratch,"");
        runFotu(assets,input,t,0,scratch,legacy?";exif:FixtureCamera|SyntheticBody|2023:01:02 03:04:05|1/137|2.8|640|35":"");
        if (!legacy) {
            annotate(f,c,gps,false);
            TiffExportExif.attach(t,c,null,0,0,false);
            final float[] curve = new float[258];
            for (int k=0; k<256; ++k) curve[k] = .4f + .5f*k/255;
            curve[256]=.4f; curve[257]=.9f;
            final File fh = new File(work,"fotu-hdr.jpg");
            final int[] have = SpektraLabEngine.wrapUltraHdr(f.toString(),fh.toString(),curve);
            check(have.length >= 2 && have[0] == 1,"Fotu gain map not written");
            final File live = new File(work,"live.jpg");
            final var req = new LivePhotoAssembler.Request(f,clip,null,0);
            req.userComment="oplus_8388608";
            final var result = LivePhotoAssembler.assemble(req,live);
            check(result.ok && ContainerInspector.inspect(live,clip.length()).ok,"LIVE declaration/clip "+result);
            final Bitmap b=Bitmap.createBitmap(160,120,Bitmap.Config.ARGB_8888);
            b.eraseColor(0xff8a6052);
            try {
                check((boolean)method("writeCapturedBitmap",Bitmap.class,File.class,CaptureExif.class,GpsExif.Fix.class)
                        .invoke(null,b,new File(work,"bitmap.jpg"),c,gps),"bitmap fallback metadata");
                nativeCapture(c,gps);
                final Throwable[] issue = {null};
                Thread worker = new Thread(() -> {
                    try {
                        check(SpektraLabEngine.writeBitmapJpeg(b,new File(work,"other-worker.jpg").toString(),95),"different worker");
                    } catch (Throwable fail) { issue[0]=fail; }
                });
                worker.start(); worker.join();
                if (issue[0] != null) throw new AssertionError(issue[0]);
                nativeCapture(new CaptureExif(),null);
                check(SpektraLabEngine.writeBitmapJpeg(b,new File(work,"blank-source.jpg").toString(),95),"next untagged source");
                SpektraLabEngine.setExportCapture(null);
            } finally { b.recycle(); }
        }
        System.out.println("PASS real JPEG/Ultra HDR/TIFF/linear TIFF/DNG engine outputs " + a[0]);
    }
    public static void main(String[] args) {
        try { run(args); System.out.flush(); Runtime.getRuntime().halt(0); }
        catch(Throwable e) { e.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2); }
    }
}
