// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab.engine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;

public final class CaptureExifTest {
    private static int checks;
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }
    private static void entry(ByteBuffer b, int tag, int type, int n, int value) {
        b.putShort((short)tag).putShort((short)type).putInt(n).putInt(value);
    }
    private static byte[] fixture(int sub) {
        ByteBuffer b = ByteBuffer.allocate(sub + 256).order(ByteOrder.BIG_ENDIAN);
        b.put((byte)'M').put((byte)'M').putShort((short)42).putInt(8);
        b.putShort((short)5);
        entry(b, 0x010f,2,3,0x51410000);  // short inline ASCII, big-endian
        entry(b, 0x0112,3,1,0x00060000);  // camera needs a 90 degree turn
        entry(b, 0x013b,2,6,110);         // Artist must never be copied
        entry(b, 0x8769,4,1,sub);
        entry(b, 0x8825,4,1,0xfffffff0);   // untrusted GPS pointer ignored entirely
        b.putInt(0);
        b.position(110); b.put("owner\0".getBytes(StandardCharsets.US_ASCII));
        b.position(sub); b.putShort((short)6);
        entry(b,0x829a,5,1,sub+100); entry(b,0x8827,3,1,0xc80000);
        entry(b,0x9204,10,1,sub+108); entry(b,0x927c,7,8,0xffffffff);
        entry(b,0xa434,2,10,sub+116); entry(b,0xa435,2,5,sub+128);
        b.putInt(0);
        b.position(sub+100); b.putInt(3).putInt(1000).putInt(-2).putInt(3);
        b.put("Test Lens\0".getBytes(StandardCharsets.US_ASCII));
        b.position(sub+128); b.put("1234\0".getBytes(StandardCharsets.US_ASCII));
        return b.array();
    }
    private static JpegExif.Entry field(java.util.List<JpegExif.Entry> tags, int id) {
        for (JpegExif.Entry item : tags) if (item.tag == id) return item;
        return null;
    }
    private static int word(JpegExif.Entry e, int at, int bytes) {
        return (int)CaptureExif.number(e.data, at, bytes, true);
    }
    private static String ascii(JpegExif.Entry e) { return new String(e.data, StandardCharsets.US_ASCII).trim(); }
    private static byte[] marker(int tag, byte[] payload) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0xff); b.write(tag); b.write((payload.length+2)>>8); b.write((payload.length+2)&255);
        b.write(payload); return b.toByteArray();
    }
    private static byte[] jpeg(byte[]... markers) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0xff); b.write(0xd8);
        for (byte[] m : markers) b.write(m);
        b.write(new byte[]{-1,-38,0,2,17,42,-1,-39});
        return b.toByteArray();
    }
    private static void run(File temp) throws Exception {
        final File raw = new File(temp, "large-ifd.nef");
        Files.write(raw.toPath(), fixture(2_000_000));
        CaptureExif c = CaptureExif.readFile(raw);
        check(!c.hasBasics(), "partial record is not a complete camera header");
        c.fillMissing(Map.of("Make", "Fallback", "Model", "Body", "DateTimeOriginal", "2024:05:06 07:08:09",
                "FNumber", "14/5", "FocalLength", "33", "OffsetTimeOriginal", "+05:30",
                "SubSecTimeOriginal", "012")::get);
        check(c.hasBasics(), "fill missing, never replace present values");
        GpsExif.Fix gps = new GpsExif.Fix(); gps.lat = -12.25; gps.lon = 34.5;
        final byte[] app1 = JpegExif.captureApp1(c, gps, 37, 55, false);
        JpegExif.Ifds d = JpegExif.readApp1(app1);
        check(d != null && ascii(field(d.ifd0, 0x010f)).equals("QA"), "inline big endian Make");
        check(ascii(field(d.ifd0, 0x0110)).equals("Body"), "platform fallback");
        check(ascii(field(d.exif, 0xa434)).equals("Test Lens"), "Exif IFD beyond one MiB");
        check(word(field(d.ifd0,0x0112),0,2)==1 && word(field(d.exif,0xa002),0,4)==37
                && word(field(d.exif,0xa003),0,4)==55, "use output orientation and dimensions");
        check(word(field(d.exif,0x829a),0,4)==3 && word(field(d.exif,0x829a),4,4)==1000,
                "copy exact unsigned rational without reading APEX or rounding");
        check(word(field(d.exif,0x9204),0,4)==-2 && word(field(d.exif,0x9204),4,4)==3,
                "signed rational little-endian conversion");
        check(word(field(d.exif,0x8827),0,2)==200, "big-endian ISO");
        check(field(d.ifd0,0x013b)==null && field(d.exif,0x927c)==null && field(d.exif,0xa435)==null,
                "owner, MakerNote, serial excluded");
        check(!d.gps.isEmpty() && JpegExif.readApp1(JpegExif.captureApp1(c,null,37,55,true)).gps.isEmpty(),
                "location only from authorized per-frame fix");
        d = JpegExif.readApp1(JpegExif.withUserComment(app1,"oplus_8388608"));
        check(!d.gps.isEmpty() && ascii(field(d.exif,0xa434)).equals("Test Lens"), "vendor LIVE note preserves capture EXIF");
        final byte[] junk = new byte[65528]; Arrays.fill(junk, (byte)0x7d);
        final byte[] icc = marker(0xe2,junk), xmp = marker(0xe1,"synthetic XMP".getBytes(StandardCharsets.US_ASCII));
        final byte[] original = "Exif\0\0".getBytes(StandardCharsets.US_ASCII);
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(original); payload.write(fixture(190));
        final byte[] old = marker(0xe1,payload.toByteArray());
        final byte[] jfif = marker(0xe0,new byte[]{1,2,3,4,5});
        final byte[] delayed = jpeg(jfif,icc,icc,xmp,old,old);
        c = CaptureExif.readJpeg(new ByteArrayInputStream(delayed));
        check(c.isEmpty()==false && ascii(field(JpegExif.readApp1(JpegExif.captureApp1(c,null,1,1,true)).ifd0,0x010f))
                .equals("QA"), "source JPEG after multiple large APP2 segments");
        final File jpg = new File(temp,"still.jpg");
        Files.write(jpg.toPath(), delayed);
        check(JpegExif.inject(jpg,app1), "streaming rewrite");
        final byte[] expected = jpeg(jfif,app1,icc,icc,xmp);
        check(Arrays.equals(expected,Files.readAllBytes(jpg.toPath())), "all duplicates removed, ICC/XMP and scan exact");
        check(JpegExif.inject(jpg,app1) && Arrays.equals(expected,Files.readAllBytes(jpg.toPath())), "idempotent rewrite");
        byte[] mpf = jpeg(marker(0xe2,new byte[]{'M','P','F',0,4}),old);
        Files.write(jpg.toPath(),mpf);
        check(!JpegExif.inject(jpg,app1) && Arrays.equals(mpf,Files.readAllBytes(jpg.toPath())), "MPF offsets protected");
        byte[] truncated = Arrays.copyOf(delayed,90);
        Files.write(jpg.toPath(),truncated);
        check(!JpegExif.inject(jpg,app1) && Arrays.equals(truncated,Files.readAllBytes(jpg.toPath())), "failure leaves JPEG alone");

        // Plain classic TIFF fixture: raw layout already chosen by its writer.
        File tif = new File(temp,"output.tif");
        ByteBuffer t = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        t.put((byte)'I').put((byte)'I').putShort((short)42).putInt(8).putShort((short)3);
        entry(t,256,4,1,37); entry(t,257,3,1,55); entry(t,273,4,1,53);
        t.putInt(0); t.position(53); for (int i=53; i<128; ++i) t.put((byte)i);
        Files.write(tif.toPath(), t.array());
        TiffExportExif.attach(tif,c,gps,37,55,false);
        check(!CaptureExif.readFile(tif).isEmpty(), "relocated capture sub-IFD found through output IFD0");
        try (RandomAccessFile r = new RandomAccessFile(tif,"r")) {
            byte[] beforeBody=new byte[120];r.seek(8);r.readFully(beforeBody);
            check(Arrays.equals(beforeBody,Arrays.copyOfRange(t.array(),8,t.capacity())),"existing directory and TIFF pixel bytes never moved");
        }
        try { TiffExportExif.attach(tif,c,gps,36,55,false); throw new AssertionError("dimension check missing"); }
        catch (java.io.IOException ok) { check(true,"wrong output dimensions rejected"); }
        int extra = 0; for (File f : temp.listFiles()) if (f.getName().startsWith(".spk-exif-")) ++extra;
        check(extra==0,"transient files cleaned");
    }
    public static void main(String[] args) throws Exception {
        File temp=Files.createTempDirectory(new File("app/build/compat-tests").toPath(),"capture-").toFile();
        try { run(temp); } finally { for (File f : temp.listFiles()) f.delete(); temp.delete(); }
        System.out.println("  CaptureExifTest: " + checks + " checks (endian, large offsets, TIFF/GPS, JPEG marker preservation)");
    }
}
