package app.spektralab;

import app.spektralab.compat.Assert;
import app.spektralab.compat.format.ContainerInspector;
import app.spektralab.compat.format.JpegWalker;
import app.spektralab.compat.format.LivePhotoXmp;
import app.spektralab.compat.format.Mp4Boxes;
import app.spektralab.compat.plan.LivePhotoSpec;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The file formats this app writes, checked against the readers that consume
 * them -- without a device and without a gallery.
 *
 * <p>Every container bug in the record was a byte-layout bug that no exception
 * caught: the 861 XMP carried a legacy block and HyperOS 3 dropped the badge;
 * 844 wrote `hdrgm` into the primary XMP where that gallery never looks; a
 * "PNG" once started with `P6`. Each is a property below.
 */
public final class FormatContractTest {

    private static final long CLIP = 918884L;
    private static final long TS = 2966637L;

    public static void main(String[] args) throws Exception {
        fixture();
        generated();
        walker();
        container();
        System.out.println("  FormatContractTest: " + Assert.checks + " checks");
    }

    /** The 877-byte XMP of the one file that is known to show a badge. */
    private static void fixture() throws Exception {
        final byte[] seg = bytes(new File("tools/contract-tests/fixtures/live_xmp_860.bin"));
        Assert.eq(seg.length, 877, "fixture size");
        final byte[] payload = slice(seg, 4);
        Assert.ok(startsWith(payload, LivePhotoXmp.ID), "fixture is an XMP APP1");
        final LivePhotoXmp.Info info = LivePhotoXmp.parse(
                new String(payload, LivePhotoXmp.ID.length, payload.length - LivePhotoXmp.ID.length,
                        StandardCharsets.ISO_8859_1));
        Assert.ok(info.problem == null, "fixture parses: " + info.problem);
        Assert.ok(info.motionPhoto, "motion photo");
        Assert.eq(info.version, 1, "version");
        Assert.eq(info.timestampUs, TS, "timestamp");
        Assert.ok(!info.legacyV1(), "no legacy v1 block");
        Assert.eq(info.items.size(), 2, "two items");
        Assert.ok(info.primary() != null, "primary item");
        Assert.eq(info.primary().length, -1L, "primary has no Length");
        Assert.eq(info.motion().length, CLIP, "motion length");
    }

    /** What we write today must read back as the same shape. */
    private static void generated() {
        final LivePhotoXmp.Info d = parseSegment(MotionPhoto.segment(CLIP, TS, LivePhotoSpec.KNOWN_GOOD_860));
        Assert.ok(d.problem == null, "default parses: " + d.problem);
        Assert.eq(d.items.size(), 2, "default items");
        Assert.eq(d.primary().length, -1L, "default primary absent");
        Assert.eq(d.motion().length, CLIP, "default motion length");

        final LivePhotoSpec zero = new LivePhotoSpec(LivePhotoSpec.PrimaryLength.ZERO, false, false,
                1440, "h264", false, LivePhotoSpec.Timestamp.LAST_FRAME);
        final LivePhotoXmp.Info z = parseSegment(MotionPhoto.segment(CLIP, TS, zero));
        Assert.ok(z.problem == null, "zero parses: " + z.problem);
        Assert.eq(z.primary().length, 0L, "zero primary length");
        Assert.eq(z.primary().padding, 0L, "zero primary padding");

        // **8 args on purpose.** The 7-arg constructor is
        // (primary, v1, mp, ...) and passes v2=true down, so
        // `new LivePhotoSpec(ABSENT, true, false, ...)` is the *both* shape --
        // which is exactly what this case used to be, under a name that said v1.
        final LivePhotoSpec v1 = new LivePhotoSpec(LivePhotoSpec.PrimaryLength.ABSENT,
                false, true, false, 1440, "h264", false, LivePhotoSpec.Timestamp.LAST_FRAME);
        final LivePhotoXmp.Info v = parseSegment(MotionPhoto.segment(CLIP, TS, v1));
        Assert.ok(v.problem == null, "v1-only parses: " + v.problem);
        Assert.ok(v.legacyV1(), "v1-only block present");
        Assert.ok(!v.motionPhoto, "v1-only has no MotionPhoto");
        Assert.eq(v.microVideoOffset, CLIP, "v1-only offset");
        Assert.eq(v.timestampUs, TS, "v1-only timestamp");
        Assert.ok(v.primary() == null, "v1-only has no Container item");

        // Both blocks at once: the shape that lost the badge twice (HyperOS 3 in
        // 1.7.5p, ColorOS in 888). It is no longer constructible, let alone
        // writable -- the constructor is the first line of defence.
        boolean refused = false;
        try {
            new LivePhotoSpec(LivePhotoSpec.PrimaryLength.ABSENT,
                    true, true, false, 1440, "h264", true, LivePhotoSpec.Timestamp.FIRST_KEYFRAME);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        Assert.ok(refused, "a mixed v1+v2 spec is refused");
    }

    private static void walker() {
        final byte[] still = still(stillXml());
        Assert.ok(JpegWalker.isJpeg(still), "jpeg");
        // Exif and XMP are both APP1; anything that counts APP1 is wrong.
        Assert.eq(JpegWalker.count(still, JpegWalker.APP1), 2, "two APP1 segments");
        Assert.eq(JpegWalker.count(still, JpegWalker.APP2), 1, "one APP2");
        final JpegWalker.Seg sos = JpegWalker.first(still, JpegWalker.SOS);
        Assert.ok(sos == null, "walker stops before SOS");
        Assert.ok(!JpegWalker.isJpeg(new byte[]{'P', '6', '\n'}), "ppm is not jpeg");
    }

    private static void container() throws Exception {
        final File dir = new File("app/build/compat-tests/work");
        Assert.ok(dir.isDirectory() || dir.mkdirs(), "work dir");

        // The XMP has to name the clip we actually append, or the first check
        // below fails -- which is the check working, not a test workaround.
        final byte[] clip = ftyp();
        final String xml = stillXml().replace("Length=\"918884\"", "Length=\"" + clip.length + "\"");
        final byte[] still = still(xml);
        final File good = write(dir, "good.jpg", concat(still, clip));
        final ContainerInspector.Report ok = ContainerInspector.inspect(good, clip.length);
        Assert.ok(ok.ok, "good container: " + ok);
        Assert.eq(ok.xmpCount, 1, "one XMP");
        Assert.eq(ok.clipAt, (long) still.length, "clip offset");
        Assert.eq(Mp4Boxes.topLevel(clip, 0, 0).get(0), "ftyp", "ftyp box");

        // The ftyp is not where the arithmetic says (the 1.7.5p class of bug:
        // a segment was inserted after the length was computed).
        final ContainerInspector.Report shifted =
                ContainerInspector.inspect(write(dir, "shift.jpg", concat(still, new byte[24])), clip.length);
        Assert.ok(!shifted.ok, "missing ftyp is caught");
        Assert.ok(shifted.problem.contains("ftyp"), "says ftyp: " + shifted.problem);

        // Declared clip length off by one box.
        final ContainerInspector.Report len =
                ContainerInspector.inspect(good, clip.length + 8);
        Assert.ok(!len.ok, "wrong declared length is caught");

        // The OPPO shape, written for everyone: a reader that trusts Length
        // seeks to the still's own first byte.
        final String zeroXml = xml.replace("Semantic=\"Primary\"/>",
                "Semantic=\"Primary\" Item:Length=\"0\" Item:Padding=\"0\"/>");
        // A primary with an explicit Length is legal (OPPO ships it) but risky, so
        // it is a warning, not a failure. It used to be a failure, which made a
        // rule that turned the shape on write a FAILED line on every export.
        final ContainerInspector.Report zero = ContainerInspector.inspect(
                write(dir, "zero.jpg", concat(still(zeroXml), clip)), clip.length);
        Assert.ok(zero.ok, "primary Length is not fatal: " + zero.problem);
        Assert.ok(zero.warning.contains("primary"), "warns about primary: " + zero.warning);
        Assert.eq(zero.shape, "v2", "zero shape");

        // The v1-only shape -- what ColorOS's own files are: no Container at all,
        // so the clip is sized from MicroVideoOffset. This used to come back as
        // "no MotionPhoto", a false alarm on a perfectly correct file, and it is
        // the shape a ColorOS rule would turn on.
        Assert.eq(ok.shape, "v2", "default shape");
        final String v1Xml = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF "
                + "xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"><rdf:Description "
                + "rdf:about=\"\" xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" "
                + "GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\" "
                + "GCamera:MicroVideoOffset=\"" + clip.length + "\" "
                + "GCamera:MicroVideoPresentationTimestampUs=\"933\"/></rdf:RDF></x:xmpmeta>";
        final ContainerInspector.Report v1ok = ContainerInspector.inspect(
                write(dir, "v1.jpg", concat(still(v1Xml), clip)), clip.length);
        Assert.ok(v1ok.ok, "v1-only container: " + v1ok);
        Assert.eq(v1ok.shape, "v1", "v1-only shape");

        // Both blocks: well formed, but no vendor ships it -- and it is the
        // shape that lost the badge twice, so the *reader* still names it even
        // though the writer now refuses to construct it.
        final String bothXml = xml.replace("GCamera:MotionPhoto=\"1\"",
                "GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\" "
                + "GCamera:MicroVideoOffset=\"" + clip.length + "\" "
                + "GCamera:MicroVideoPresentationTimestampUs=\"933\" "
                + "GCamera:MotionPhoto=\"1\"");
        final ContainerInspector.Report bothR = ContainerInspector.inspect(
                write(dir, "both.jpg", concat(still(bothXml), clip)), clip.length);
        Assert.ok(bothR.ok, "both container: " + bothR);
        Assert.eq(bothR.shape, "both", "both shape");
        Assert.ok(bothR.warning.contains("both blocks"), "warns about both: " + bothR.warning);

        final ContainerInspector.Report v1bad = ContainerInspector.inspect(
                write(dir, "v1bad.jpg", concat(still(v1Xml), clip)), clip.length + 6);
        Assert.ok(!v1bad.ok, "v1 length mismatch is caught");
        Assert.ok(v1bad.problem.contains("MicroVideoOffset"), "says offset: " + v1bad.problem);

        // Two XMP segments: the 844 shape (re-wrapping an already wrapped file).
        final byte[] twice = still(xml, true);
        final ContainerInspector.Report dup =
                ContainerInspector.inspect(write(dir, "dup.jpg", concat(twice, clip)), clip.length);
        Assert.ok(!dup.ok, "two XMP segments caught");
        Assert.ok(dup.problem.contains("XMP"), "says XMP: " + dup.problem);
    }

    // ---- helpers -------------------------------------------------------

    private static String stillXml() {
        final byte[] seg = bytesUnchecked(new File("tools/contract-tests/fixtures/live_xmp_860.bin"));
        final byte[] payload = slice(seg, 4);
        return new String(payload, LivePhotoXmp.ID.length, payload.length - LivePhotoXmp.ID.length,
                StandardCharsets.ISO_8859_1);
    }

    /** The XMP text {@code MotionPhoto.segment} would write for this spec. */
    private static String xmlOf(LivePhotoSpec spec, long clipLength) {
        final byte[] seg = MotionPhoto.segment(clipLength, TS, spec);
        final byte[] payload = slice(seg, 4);
        return new String(payload, LivePhotoXmp.ID.length,
                payload.length - LivePhotoXmp.ID.length, StandardCharsets.ISO_8859_1);
    }

    private static LivePhotoXmp.Info parseSegment(byte[] seg) {
        final byte[] payload = slice(seg, 4);
        return LivePhotoXmp.parse(new String(payload, LivePhotoXmp.ID.length,
                payload.length - LivePhotoXmp.ID.length, StandardCharsets.ISO_8859_1));
    }

    /** A minimal but structurally real JPEG: Exif APP1, ICC APP2, XMP APP1, DQT, SOS. */
    private static byte[] still(String xml) { return still(xml, false); }

    /** @param twoXmps the 844 shape: a second XMP APP1 in the same header. */
    private static byte[] still(String xml, boolean twoXmps) {
        final byte[] tiff = {'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8, 0, 0};
        final byte[] exif = segment(0xE1, tiff);
        final byte[] icc = segment(0xE2, ("ICC_PROFILE\0".getBytes(StandardCharsets.ISO_8859_1)));
        final byte[] xmpPayload = concat(LivePhotoXmp.ID, xml.getBytes(StandardCharsets.ISO_8859_1));
        final byte[] xmp = segment(0xE1, xmpPayload);
        final byte[] dqt = segment(0xDB, new byte[65]);
        final byte[] sos = {(byte) 0xFF, (byte) 0xDA, 0, 2};
        final byte[] entropy = new byte[64];
        final byte[] soi = {(byte) 0xFF, (byte) 0xD8};
        return twoXmps
                ? concat(soi, exif, icc, xmp, xmp, dqt, sos, entropy)
                : concat(soi, exif, icc, xmp, dqt, sos, entropy);
    }

    private static byte[] segment(int marker, byte[] payload) {
        final int len = payload.length + 2;
        final byte[] out = new byte[2 + len];
        out[0] = (byte) 0xFF;
        out[1] = (byte) marker;
        out[2] = (byte) (len >> 8);
        out[3] = (byte) len;
        System.arraycopy(payload, 0, out, 4, payload.length);
        return out;
    }

    private static byte[] ftyp() {
        final byte[] b = new byte[24];
        b[3] = 24;
        System.arraycopy("ftypisom".getBytes(StandardCharsets.ISO_8859_1), 0, b, 4, 8);
        System.arraycopy("isom".getBytes(StandardCharsets.ISO_8859_1), 0, b, 16, 4);
        return b;
    }

    private static File write(File dir, String name, byte[] data) throws IOException {
        final File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
        return f;
    }

    private static byte[] bytes(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            final byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                final int n = in.read(b, off, b.length - off);
                if (n <= 0) break;
                off += n;
            }
            return b;
        }
    }

    private static byte[] bytesUnchecked(File f) {
        try {
            return bytes(f);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] slice(byte[] d, int from) {
        final byte[] out = new byte[d.length - from];
        System.arraycopy(d, from, out, 0, out.length);
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        final byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    private static boolean startsWith(byte[] d, byte[] prefix) {
        if (d.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; ++i) if (d[i] != prefix[i]) return false;
        return true;
    }
}
