// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab.engine;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Capture facts only. No source image layout, preview, XMP, GPS or private camera payload. */
public final class CaptureExif {
    private static final int ASCII = 2, SHORT = 3, LONG = 4, URAT = 5, SRAT = 10;
    private static final long U32_MAX = 0xffffffffL;
    private static final class Tag {
        final int id, type, count;
        final String name;
        Tag(int id, int type, int count, String name) {
            this.id = id; this.type = type; this.count = count; this.name = name;
        }
    }
    private static Tag t(int id, int type, String name) { return new Tag(id, type, 1, name); }
    private static final Tag[] IFD0 = {t(0x010f, ASCII, "Make"), t(0x0110, ASCII, "Model")};
    private static final Tag[] EXIF = {
            t(0x829a, URAT, "ExposureTime"), t(0x829d, URAT, "FNumber"),
            t(0x8822, SHORT, "ExposureProgram"), t(0x8827, SHORT, "PhotographicSensitivity"),
            t(0x8830, SHORT, "SensitivityType"), t(0x8831, LONG, "StandardOutputSensitivity"),
            t(0x8832, LONG, "RecommendedExposureIndex"), t(0x8833, LONG, "ISOSpeed"),
            t(0x9003, ASCII, "DateTimeOriginal"), t(0x9004, ASCII, "DateTimeDigitized"),
            t(0x9011, ASCII, "OffsetTimeOriginal"), t(0x9012, ASCII, "OffsetTimeDigitized"),
            t(0x9201, SRAT, "ShutterSpeedValue"), t(0x9202, URAT, "ApertureValue"),
            t(0x9203, SRAT, "BrightnessValue"), t(0x9204, SRAT, "ExposureBiasValue"),
            t(0x9205, URAT, "MaxApertureValue"), t(0x9206, URAT, "SubjectDistance"),
            t(0x9207, SHORT, "MeteringMode"), t(0x9208, SHORT, "LightSource"),
            t(0x9209, SHORT, "Flash"), t(0x920a, URAT, "FocalLength"),
            t(0x9291, ASCII, "SubSecTimeOriginal"), t(0x9292, ASCII, "SubSecTimeDigitized"),
            t(0xa402, SHORT, "ExposureMode"), t(0xa403, SHORT, "WhiteBalance"),
            t(0xa404, URAT, "DigitalZoomRatio"), t(0xa405, SHORT, "FocalLengthIn35mmFilm"),
            t(0xa406, SHORT, "SceneCaptureType"), new Tag(0xa432, URAT, 4, "LensSpecification"),
            t(0xa433, ASCII, "LensMake"), t(0xa434, ASCII, "LensModel")
    };
    private final Map<Integer, JpegExif.Entry> fields = new LinkedHashMap<>();

    public boolean isEmpty() { return fields.isEmpty(); }

    public boolean hasBasics() {
        return fields.containsKey(0x010f) && fields.containsKey(0x0110) && fields.containsKey(0x9003)
                && fields.containsKey(0x829a) && fields.containsKey(0x829d)
                && fields.containsKey(0x8827) && fields.containsKey(0x920a);
    }

    /** Keep original values; a secondary metadata reader may supply facts the first missed. */
    public void supplement(CaptureExif source) {
        for (JpegExif.Entry e : source.fields.values()) fields.putIfAbsent(e.tag, e);
    }


    void copyInto(JpegExif.Ifds out) {
        for (JpegExif.Entry e : fields.values())
            (e.tag == 0x010f || e.tag == 0x0110 ? out.ifd0 : out.exif).add(e);
    }

    /** The platform supplies only fields our container reader did not find. */
    public interface Attributes { String value(String name); }
    public void fillMissing(Attributes attrs) {
        for (Tag t : IFD0) fill(t, attrs, false);
        for (Tag t : EXIF) fill(t, attrs, false);
    }

    /** Known fallbacks from the already-open export RAW decoder, never the canvas. */
    public void fillNative(String[] values) {
        if (values == null || values.length != 7) return;
        int[] ids = {0x010f, 0x0110, 0x9003, 0x829a, 0x829d, 0x8827, 0x920a};
        for (int i = 0; i < ids.length; ++i) {
            final String value = values[i];
            fill(find(ids[i], i < 2 ? IFD0 : EXIF), name -> value, true);
        }
    }

    private static boolean positive(int tag) {
        return tag == 0x829a || tag == 0x829d || tag == 0x8827 || tag == 0x920a;
    }

    private void fill(Tag tag, Attributes attrs, boolean nativeFallback) {
        if (fields.containsKey(tag.id)) return;
        String text = attrs.value(tag.name);
        if (text == null && !nativeFallback && tag.id == 0x8827) text = attrs.value("ISOSpeedRatings");
        if (text == null || text.length() > 256) return;
        text = text.trim();
        if (tag.type == ASCII) { putText(tag.id, text); return; }
        try {
            final String[] parts = text.split(",", -1);
            if (parts.length != tag.count) return;
            if (tag.type == SHORT || tag.type == LONG) {
                final long v = Long.parseLong(parts[0].trim());
                if (v < (positive(tag.id) ? 1 : 0) || v > U32_MAX) return;
                final int type = tag.type == SHORT && v <= 65535 ? SHORT : LONG;
                if (type != tag.type && tag.id != 0x8827) return;
                final byte[] data = new byte[type == SHORT ? 2 : 4];
                put(data, 0, v, data.length);
                fields.put(tag.id, new JpegExif.Entry(tag.id, type, data));
            } else {
                final byte[] data = new byte[tag.count * 8];
                final long limit = tag.type == URAT ? U32_MAX : Integer.MAX_VALUE;
                for (int n = 0; n < parts.length; ++n) {
                    final String[] pair = parts[n].trim().split("/", -1);
                    long a, b;
                    if (pair.length == 2) { a = Long.parseLong(pair[0]); b = Long.parseLong(pair[1]); }
                    else if (pair.length == 1) {
                        final double decimal = Double.parseDouble(pair[0]);
                        if (!Double.isFinite(decimal) || Math.abs(decimal) > limit) return;
                        b = Math.max(1, Math.min(1_000_000L, (long) (limit / Math.max(1., Math.abs(decimal)))));
                        a = Math.round(decimal * b);
                    } else return;
                    if (a > limit || a < (tag.type == URAT ? 0 : Integer.MIN_VALUE)
                            || b <= 0 || b > limit || (positive(tag.id) && a == 0)) return;
                    put(data, n * 8, a, 4); put(data, n * 8 + 4, b, 4);
                }
                fields.put(tag.id, new JpegExif.Entry(tag.id, tag.type, data));
            }
        } catch (NumberFormatException badValue) { return; }
    }

    private void putText(int id, String text) {
        if (text.isEmpty() || "null".equalsIgnoreCase(text) || text.length() > 256) return;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) < 32 || text.charAt(i) > 126) return;
        if ((id == 0x9003 || id == 0x9004) && !text.matches("[0-9]{4}:[0-9]{2}:[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}")) return;
        if ((id == 0x9011 || id == 0x9012) && !text.matches("[+-][0-9]{2}:[0-9]{2}")) return;
        if ((id == 0x9291 || id == 0x9292) && !text.matches("[0-9]{1,12}")) return;
        final byte[] value = (text + (char) 0).getBytes(StandardCharsets.US_ASCII);
        fields.put(id, new JpegExif.Entry(id, ASCII, value));
    }

    private static Tag find(int id, Tag[] tags) {
        for (Tag t : tags) if (t.id == id) return t;
        return null;
    }

    private interface Seek { boolean read(long at, byte[] dst) throws IOException; }
    private void readTiff(Seek s) throws IOException {
        final byte[] h = new byte[8];
        if (!s.read(0, h)) return;
        final boolean le = h[0] == 'I' && h[1] == 'I';
        if (!le && !(h[0] == 'M' && h[1] == 'M')) return;
        final long magic = number(h, 2, 2, le);
        if (magic != 42 && magic != 0x55 && magic != 0x4f52 && magic != 0x524f && magic != 0x5352) return;
        final long exif = readIfd(s, number(h, 4, 4, le), le, IFD0, magic == 0x55);
        final JpegExif.Entry vendorIso = magic == 0x55 ? fields.remove(0x8827) : null;
        if (exif >= 8) readIfd(s, exif, le, EXIF, false);
        if (vendorIso != null) fields.putIfAbsent(0x8827, vendorIso);
    }

    private long readIfd(Seek s, long offset, boolean le, Tag[] tags, boolean rw2) throws IOException {
        final byte[] n = new byte[2];
        if (offset < 8 || !s.read(offset, n)) return 0;
        final int size = (int) number(n, 0, 2, le);
        if (size > 1024) return 0;
        final byte[] entries = new byte[size * 12];
        if (!s.read(offset + 2, entries)) return 0;
        long exif = 0;
        for (int at = 0; at < entries.length; at += 12) {
            final int id = (int) number(entries, at, 2, le);
            final int type = (int) number(entries, at + 2, 2, le);
            final long count = number(entries, at + 4, 4, le);
            final long ptr = number(entries, at + 8, 4, le);
            if (id == 0x8769 && tags == IFD0 && (type == LONG || type == 13) && count == 1) { exif = ptr; continue; }
            final Tag t = rw2 && id == 0x0017 ? find(0x8827, EXIF) : find(id, tags);
            if (t == null || fields.containsKey(t.id)
                    || (type != t.type && !(t.id == 0x8827 && type == LONG))) continue;
            if (type == ASCII ? (count < 1 || count > 256) : count != t.count) continue;
            final int unit = type == ASCII ? 1 : type == SHORT ? 2 : type == LONG ? 4 : 8;
            final byte[] v = new byte[(int) count * unit];
            if (v.length <= 4) System.arraycopy(entries, at + 8, v, 0, v.length);
            else if (ptr < 8 || !s.read(ptr, v)) continue;
            if (type == ASCII) {
                int end = 0; while (end < v.length && v[end] != 0) ++end;
                putText(t.id, new String(v, 0, end, StandardCharsets.US_ASCII).trim());
            } else {
                // Each rational is two independent 32-bit words, not a u64.
                final int step = unit == 8 ? 4 : unit;
                if (positive(t.id) && number(v, 0, step, le) == 0) continue;
                boolean valid = true;
                if (unit == 8) for (int i = 4; i < v.length; i += 8)
                    if (number(v, i, 4, le) == 0) valid = false;
                if (!valid) continue;
                if (!le) for (int i = 0; i < v.length; i += step) put(v, i, number(v, i, step, false), step);
                // The actual Exif IFD takes priority over the RW2 vendor ISO.
                fields.put(t.id, new JpegExif.Entry(t.id, type, v));
            }
        }
        return exif;
    }

    /** Reads only IFD entries and allowed values; offsets may be far beyond 1 MiB. */
    public static CaptureExif readFile(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            if (in.length() < 2) return new CaptureExif();
            if (in.readUnsignedShort() == 0xffd8) {
                try (InputStream jpeg = new java.io.FileInputStream(file)) { return readJpeg(jpeg); }
            }
            final CaptureExif capture = new CaptureExif();
            final long size = in.length();
            capture.readTiff((at, dst) -> {
                if (at < 0 || at > size - dst.length) return false;
                in.seek(at); in.readFully(dst); return true;
            });
            return capture;
        }
    }

    /** One header walk, no decode. Stop at SOS; never read source pixel or video data. */
    public static CaptureExif readJpeg(InputStream stream) throws IOException {
        final CaptureExif out = new CaptureExif();
        final DataInputStream in = new DataInputStream(new BufferedInputStream(stream, 8192));
        if (in.readUnsignedShort() != 0xffd8) return out;
        int inspected = 2;
        for (int count = 0; count < 4096 && inspected < (4 << 20); ++count) {
            if (in.readUnsignedByte() != 0xff) return out;
            int marker = in.readUnsignedByte();
            int fill = 0;
            while (marker == 0xff && ++fill <= 256) marker = in.readUnsignedByte();
            if (marker == 0xda || marker == 0xd9 || marker == 0 || marker == 0xff) break;
            final int len = in.readUnsignedShort() - 2;
            if (len < 0) break;
            inspected += len + 4 + fill;
            if (marker == 0xe1 && len >= 14) {
                final byte[] section = new byte[len]; in.readFully(section);
                if (!exifHeader(section)) continue;
                out.readTiff((at, dst) -> {
                    if (at < 0 || at > section.length - 6L - dst.length) return false;
                    System.arraycopy(section, (int) at + 6, dst, 0, dst.length); return true;
                });
                if (!out.isEmpty()) break;
            } else {
                int left = len;
                while (left > 0) {
                    final int skip = in.skipBytes(left);
                    if (skip > 0) left -= skip;
                    else { if (in.read() < 0) throw new EOFException("in JPEG header"); --left; }
                }
            }
        }
        return out;
    }

    static boolean exifHeader(byte[] b) {
        return b.length >= 6 && b[0] == 'E' && b[1] == 'x' && b[2] == 'i' && b[3] == 'f' && b[4] == 0 && b[5] == 0;
    }

    static long number(byte[] b, int at, int n, boolean le) {
        long r = 0;
        for (int k = 0; k < n; ++k) r |= (b[at + (le ? k : n - 1 - k)] & 255L) << (k * 8);
        return r;
    }

    static void put(byte[] b, int at, long value, int n) {
        for (int i = 0; i < n; ++i) b[at + i] = (byte) (value >>> (8 * i));
    }
}
