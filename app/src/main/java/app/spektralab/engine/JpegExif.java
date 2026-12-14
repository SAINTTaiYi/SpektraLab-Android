package app.spektralab.engine;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * The APP1 segment the second engine's exports were missing.
 *
 * <p>fotufilm writes its JPEG through its own codec library, which emits the
 * frame and an ICC profile and nothing else: every export came back without the
 * model, the capture time, the shutter, the aperture, the ISO or the focal
 * length, so the album showed a file with no history. The first engine's writer
 * appends an APP1 itself; this is the same idea for the file that arrives from
 * the other side.
 *
 * <p>Deliberately plain {@code java.io}. No Android types, no
 * {@code ExifInterface}: its {@code saveAttributes} re-opens and rewrites the
 * whole file and the segment set it keeps is a per-release detail of the
 * platform. Here the compressed data is copied through untouched -- only the
 * marker chain in front of it is rebuilt -- so a bug in this class can lose
 * metadata but cannot touch one pixel. That also makes it testable on a desktop
 * JVM, which is how it was verified.
 *
 * <p>The orientation is written as 1 on purpose: the pixels handed over are
 * already upright (the decoder applied the source's orientation), so carrying
 * the source's 6 or 8 across would rotate the print a second time.
 */
public final class JpegExif {

    private JpegExif() { }

    /** Export builder; capture facts are independent of the output's geometry and colors. */
    public static byte[] captureApp1(CaptureExif source, GpsExif.Fix gps, int w, int h, boolean srgb) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("missing output dimensions");
        final Ifds out = new Ifds();
        source.copyInto(out);
        out.ifd0.add(shorts(0x0112, 1)); // the output pixels have already been oriented
        out.ifd0.add(ascii(0x0131, "SpektraLab Android"));
        out.ifd0.add(ascii(0x0132, new java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss",
                java.util.Locale.US).format(new java.util.Date())));
        out.exif.add(new Entry(0x9000, T_UNDEFINED, new byte[]{'0','2','3','2'}));
        out.exif.add(shorts(0xa001, srgb ? 1 : 65535)); // non-sRGB is described by the output ICC
        out.exif.add(longs(0xa002, w));
        out.exif.add(longs(0xa003, h));
        if (gps != null && gps.usable()) out.gps.addAll(gpsOf(gps));
        return fromIfds(out);
    }

    /** What goes into the segment. Empty strings are omitted, not written blank. */
    public static final class Meta {
        public String make = "";
        public String model = "";
        /** EXIF's own spelling: "2026:02:05 16:57:48". */
        public String datetime = "";
        /** Seconds: "1/125", "0.008" or "2.5". */
        public String exposure = "";
        /** f-number as a decimal: "2.8". */
        public String aperture = "";
        public String iso = "";
        /** Millimetres as a decimal: "35.0". */
        public String focal = "";
        public String software = "SpektraLab";
        /** Free text, EXIF UserComment -- the film and the sheet this print came off. */
        public String note = "";
        /**
         * Where it was taken, when the source could tell us.
         *
         * <p>A raw file usually cannot: the camera puts the fix in the JPEG it
         * writes beside the raw. See {@link GpsExif} for why the two are read
         * together and written here.
         */
        public GpsExif.Fix gps;
        public int width;
        public int height;
    }

    // ------------------------------------------------------------------ build

    private static final int T_BYTE = 1;
    private static final int T_SHORT = 3;
    private static final int T_LONG = 4;
    private static final int T_RATIONAL = 5;
    private static final int T_ASCII = 2;
    private static final int T_UNDEFINED = 7;

    /** A complete APP1 segment: marker, length, "Exif\0\0", TIFF block. */
    public static byte[] buildApp1(Meta m) {
        if (m == null) return null;
        final List<Entry> ifd0 = new ArrayList<>();
        final List<Entry> exif = new ArrayList<>();

        if (filled(m.make)) ifd0.add(ascii(0x010F, m.make));
        if (filled(m.model)) ifd0.add(ascii(0x0110, m.model));
        ifd0.add(shorts(0x0112, 1));                    // Orientation: already upright
        ifd0.add(rational(0x011A, 72, 1));              // XResolution
        ifd0.add(rational(0x011B, 72, 1));              // YResolution
        ifd0.add(shorts(0x0128, 2));                    // ResolutionUnit: inch
        if (filled(m.software)) ifd0.add(ascii(0x0131, m.software));
        if (filled(m.datetime)) ifd0.add(ascii(0x0132, m.datetime));
        if (m.width > 0 && m.height > 0) {
            ifd0.add(longs(0xA002, m.width));           // PixelXDimension
            ifd0.add(longs(0xA003, m.height));          // PixelYDimension
        }

        final long[] exposure = rationalOf(m.exposure, 1000000L);
        if (exposure != null) exif.add(rational(0x829A, exposure[0], exposure[1]));
        final long[] aperture = rationalOf(m.aperture, 10L);
        if (aperture != null) exif.add(rational(0x829D, aperture[0], aperture[1]));
        final long iso = longOf(m.iso);
        if (iso > 0) {
            if (iso <= 0xFFFFL) exif.add(shorts(0x8827, (int) iso));
            else exif.add(longs(0x8827, iso));
        }
        if (filled(m.datetime)) exif.add(ascii(0x9003, m.datetime));
        final long[] focal = rationalOf(m.focal, 10L);
        if (focal != null) exif.add(rational(0x920A, focal[0], focal[1]));
        if (filled(m.note)) exif.add(userComment(m.note));

        // A segment carrying only "orientation, 72 dpi" is not worth writing; one
        // that carries the camera or the date is. A frame with no size at all is
        // a caller mistake, not a file to enhance.
        final boolean worth = filled(m.make) || filled(m.model) || filled(m.datetime)
                || (m.width > 0 && m.height > 0) || (m.gps != null && m.gps.usable());
        if (!worth) return null;

        // **GPS is its own IFD**, pointed at from IFD0 like the Exif one is. It
        // is written only when there is a fix: an empty GPS IFD is a claim that
        // the photograph has no position, which is not the same as silence.
        final List<Entry> gps = (m.gps != null && m.gps.usable()) ? gpsOf(m.gps) : null;
        if (!exif.isEmpty())
            ifd0.add(new Entry(0x8769, T_LONG, new byte[]{0, 0, 0, 0}));   // ExifIFDPointer
        if (gps != null)
            ifd0.add(new Entry(0x8825, T_LONG, new byte[]{0, 0, 0, 0}));   // GPSInfoIFDPointer
        final byte[] tiff = assemble(ifd0, exif, gps);
        if (tiff == null) return null;

        final int total = 2 + 6 + tiff.length;
        if (total > 0xFFFF) return null;
        final byte[] out = new byte[2 + total];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xE1;
        out[2] = (byte) ((total >> 8) & 0xFF);
        out[3] = (byte) (total & 0xFF);
        out[4] = 'E'; out[5] = 'x'; out[6] = 'i'; out[7] = 'f'; out[8] = 0; out[9] = 0;
        System.arraycopy(tiff, 0, out, 10, tiff.length);
        return out;
    }

    static final class Entry {
        final int tag, type;
        final byte[] data;
        Entry(int tag, int type, byte[] data) { this.tag = tag; this.type = type; this.data = data; }
        int count() { return data.length / sizeOf(type); }
    }

    private static int sizeOf(int type) {
        switch (type) {
            case 1: case 2: case 6: case 7: return 1;
            case 3: case 8: return 2;
            case 4: case 9: case 11: return 4;
            case 5: case 10: case 12: return 8;
            default: return 1;
        }
    }

    /** Up to three IFDs, little-endian, values after them. Null when it does not fit. */
    private static byte[] assemble(List<Entry> ifd0, List<Entry> exif, List<Entry> gps) {
        final Comparator<Entry> byTag = (a, b) -> Integer.compare(a.tag, b.tag);
        ifd0.sort(byTag);
        exif.sort(byTag);
        if (gps != null) gps.sort(byTag);

        final int ifd0At = 8;
        final int ifd0Size = 2 + ifd0.size() * 12 + 4;
        int ifd0Values = 0;
        for (Entry e : ifd0) if (e.data.length > 4) ifd0Values += align(e.data.length);
        final int exifAt = ifd0At + ifd0Size + ifd0Values;
        final int exifSize = 2 + exif.size() * 12 + 4;
        int exifValues = 0;
        for (Entry e : exif) if (e.data.length > 4) exifValues += align(e.data.length);
        final int gpsAt = exifAt + exifSize + exifValues;
        final int gpsSize = gps == null ? 0 : 2 + gps.size() * 12 + 4;
        int gpsValues = 0;
        if (gps != null) for (Entry e : gps) if (e.data.length > 4) gpsValues += align(e.data.length);
        final int total = gpsAt + gpsSize + gpsValues;
        if (total > 65000) return null;

        final byte[] tiff = new byte[total];
        tiff[0] = 'I'; tiff[1] = 'I';                    // little endian
        put16(tiff, 2, 42);
        put32(tiff, 4, ifd0At);

        // The pointers only exist because those IFDs do; write their offsets now.
        for (Entry e : ifd0) {
            if (e.tag == 0x8769) put32(e.data, 0, exifAt);
            if (e.tag == 0x8825) put32(e.data, 0, gpsAt);
        }

        int at = ifd0At;
        put16(tiff, at, ifd0.size()); at += 2;
        int valueAt = ifd0At + ifd0Size;
        for (Entry e : ifd0) {
            put16(tiff, at, e.tag); put16(tiff, at + 2, e.type); put32(tiff, at + 4, e.count());
            if (e.data.length > 4) {
                put32(tiff, at + 8, valueAt);
                System.arraycopy(e.data, 0, tiff, valueAt, e.data.length);
                valueAt += align(e.data.length);
            } else {
                System.arraycopy(e.data, 0, tiff, at + 8, e.data.length);
            }
            at += 12;
        }
        put32(tiff, at, 0);                              // no IFD1: a stale thumbnail
                                                         // would show the ungraded file
        at = exifAt;
        put16(tiff, at, exif.size()); at += 2;
        valueAt = exifAt + exifSize;
        for (Entry e : exif) {
            put16(tiff, at, e.tag); put16(tiff, at + 2, e.type); put32(tiff, at + 4, e.count());
            if (e.data.length > 4) {
                put32(tiff, at + 8, valueAt);
                System.arraycopy(e.data, 0, tiff, valueAt, e.data.length);
                valueAt += align(e.data.length);
            } else {
                System.arraycopy(e.data, 0, tiff, at + 8, e.data.length);
            }
            at += 12;
        }
        put32(tiff, at, 0);
        if (gps != null) {
            at = gpsAt;
            put16(tiff, at, gps.size()); at += 2;
            valueAt = gpsAt + gpsSize;
            for (Entry e : gps) {
                put16(tiff, at, e.tag); put16(tiff, at + 2, e.type); put32(tiff, at + 4, e.count());
                if (e.data.length > 4) {
                    put32(tiff, at + 8, valueAt);
                    System.arraycopy(e.data, 0, tiff, valueAt, e.data.length);
                    valueAt += align(e.data.length);
                } else {
                    System.arraycopy(e.data, 0, tiff, at + 8, e.data.length);
                }
                at += 12;
            }
            put32(tiff, at, 0);
        }
        return tiff;
    }

    // --------------------------------------------------------------------- gps

    /**
     * The GPS IFD for one fix.
     *
     * <p>Latitude and longitude are degrees-minutes-seconds, three rationals
     * each, with the hemisphere in a separate ASCII tag -- EXIF's own shape, not
     * a design decision here. Seconds are stored to a ten-thousandth, which is
     * about three millimetres on the ground: finer than any phone's GPS.
     */
    private static List<Entry> gpsOf(GpsExif.Fix fix) {
        final List<Entry> out = new ArrayList<>();
        out.add(new Entry(0x0000, T_BYTE, new byte[]{2, 3, 0, 0}));         // GPSVersionID
        out.add(ascii(0x0001, fix.lat < 0 ? "S" : "N"));                     // GPSLatitudeRef
        out.add(sexagesimal(0x0002, Math.abs(fix.lat)));                     // GPSLatitude
        out.add(ascii(0x0003, fix.lon < 0 ? "W" : "E"));                     // GPSLongitudeRef
        out.add(sexagesimal(0x0004, Math.abs(fix.lon)));                     // GPSLongitude
        out.add(new Entry(0x0005, T_BYTE, new byte[]{(byte) (fix.belowSea ? 1 : 0)}));
        out.add(rational(0x0006, Math.round(fix.alt * 1000.0), 1000));       // GPSAltitude
        final long[] hms = clockOf(fix.time);
        if (hms != null) {                                                   // GPSTimeStamp
            final byte[] d = new byte[24];
            for (int i = 0; i < 3; ++i) {
                put32(d, i * 8, hms[i]);
                put32(d, i * 8 + 4, 1);
            }
            out.add(new Entry(0x0007, T_RATIONAL, d));
        }
        if (filled(fix.date)) out.add(ascii(0x001D, fix.date));              // GPSDateStamp
        return out;
    }

    /** Degrees to {degrees, minutes, seconds} rationals, with the carry handled. */
    private static Entry sexagesimal(int tag, double degrees) {
        final double a = Math.max(0.0, degrees);
        long deg = (long) Math.floor(a);
        double minutes = (a - deg) * 60.0;
        long min = (long) Math.floor(minutes);
        long secNum = Math.round((minutes - min) * 60.0 * 10000.0);
        long secDen = 10000;
        if (secNum >= 60 * secDen) { secNum -= 60 * secDen; min += 1; }
        if (min >= 60) { min -= 60; deg += 1; }
        final byte[] d = new byte[24];
        put32(d, 0, deg); put32(d, 4, 1);
        put32(d, 8, min); put32(d, 12, 1);
        put32(d, 16, secNum); put32(d, 20, secDen);
        return new Entry(tag, T_RATIONAL, d);
    }

    /** "10:30:00" to {10, 30, 0}, or null when the string is not a clock. */
    private static long[] clockOf(String text) {
        if (!filled(text)) return null;
        final String[] p = text.trim().split(":");
        if (p.length < 2) return null;
        try {
            final long h = Long.parseLong(p[0].trim());
            final long m = Long.parseLong(p[1].trim());
            final long s = p.length > 2 ? Math.round(Double.parseDouble(p[2].trim())) : 0;
            if (h < 0 || h > 23 || m < 0 || m > 59 || s < 0 || s > 60) return null;
            return new long[]{h, m, s};
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int align(int n) { return (n + 1) & ~1; }

    private static Entry ascii(int tag, String v) {
        final byte[] b = v.getBytes(StandardCharsets.US_ASCII);
        final byte[] out = new byte[b.length + 1];        // the spec's trailing NUL
        System.arraycopy(b, 0, out, 0, b.length);
        return new Entry(tag, T_ASCII, out);
    }

    private static Entry userComment(String v) {
        final byte[] body = v.getBytes(StandardCharsets.US_ASCII);
        final byte[] out = new byte[8 + body.length];
        final byte[] id = {'A', 'S', 'C', 'I', 'I', 0, 0, 0};
        System.arraycopy(id, 0, out, 0, 8);
        System.arraycopy(body, 0, out, 8, body.length);
        return new Entry(0x9286, T_UNDEFINED, out);
    }

    // ------------------------------------------------------------------ read

    /**
     * The three IFDs of an APP1 segment, as entries.
     *
     * <p>`assemble` lays them out again (little endian, values after the IFDs,
     * no IFD1). That is deliberate: a camera's IFD1 holds a thumbnail of the
     * *ungraded* frame, and carrying it through is how an export shows the
     * picture before the film was applied.
     */
    public static final class Ifds {
        public final List<Entry> ifd0 = new ArrayList<>();
        public final List<Entry> exif = new ArrayList<>();
        public final List<Entry> gps = new ArrayList<>();
    }

    /** The TIFF block of an APP1 segment (with or without the marker), or -1. */
    private static int tiffAt(byte[] app1) {
        if (app1 == null || app1.length < 12) return -1;
        if ((app1[0] & 0xFF) == 0xFF && (app1[1] & 0xFF) == 0xE1) {
            for (int at : new int[]{4, 2}) {
                if (at + 8 > app1.length) continue;
                if (app1[at] == 'E' && app1[at + 1] == 'x' && app1[at + 2] == 'i'
                        && app1[at + 3] == 'f' && app1[at + 4] == 0 && app1[at + 5] == 0) {
                    return at + 6;
                }
            }
            return -1;
        }
        if (app1[0] == 'E' && app1[1] == 'x' && app1[2] == 'i'
                && app1[3] == 'f' && app1[4] == 0 && app1[5] == 0) {
            return 6;
        }
        return -1;
    }

    private static int u16(byte[] b, int at, boolean le) {
        if (at < 0 || at + 2 > b.length) return -1;
        return le ? ((b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8))
                  : (((b[at] & 0xFF) << 8) | (b[at + 1] & 0xFF));
    }

    private static long u32(byte[] b, int at, boolean le) {
        if (at < 0 || at + 4 > b.length) return 0;
        long v = 0;
        for (int i = 0; i < 4; ++i) {
            final int k = le ? i : 3 - i;
            v |= (long) (b[at + k] & 0xFF) << (8 * i);
        }
        return v;
    }

    private static boolean readOne(byte[] t, int at, boolean le, List<Entry> out) {
        if (at < 0 || at + 2 > t.length) return false;
        final int n = u16(t, at, le);
        if (n < 0 || n > 512 || at + 2 + n * 12 + 4 > t.length) return false;
        for (int i = 0; i < n; ++i) {
            final int p = at + 2 + i * 12;
            final int tag = u16(t, p, le);
            final int type = u16(t, p + 2, le);
            if (tag < 0 || type < 1 || type > 12) return false;
            final long count = u32(t, p + 4, le);
            final long bytes = count * sizeOf(type);
            if (bytes < 0 || bytes > 60000) return false;
            final byte[] data;
            if (bytes <= 4) {
                data = Arrays.copyOfRange(t, p + 8, p + 8 + (int) bytes);
            } else {
                final long off = u32(t, p + 8, le);
                if (off < 0 || off + bytes > t.length) return false;
                data = Arrays.copyOfRange(t, (int) off, (int) (off + bytes));
            }
            out.add(new Entry(tag, type, data));
        }
        return true;
    }

    /** Null when the segment is not an Exif APP1 this class can take apart. */
    public static Ifds readApp1(byte[] app1) {
        final int t0 = tiffAt(app1);
        if (t0 < 0 || t0 + 8 > app1.length) return null;
        final byte[] t = Arrays.copyOfRange(app1, t0, app1.length);
        final boolean le;
        if (t[0] == 'I' && t[1] == 'I') le = true;
        else if (t[0] == 'M' && t[1] == 'M') le = false;
        else return null;
        if (u16(t, 2, le) != 42) return null;
        final Ifds d = new Ifds();
        if (!readOne(t, (int) u32(t, 4, le), le, d.ifd0)) return null;
        int exifAt = -1, gpsAt = -1;
        for (Entry e : d.ifd0) {
            if (e.tag == 0x8769) exifAt = (int) u32(e.data, 0, le);
            else if (e.tag == 0x8825) gpsAt = (int) u32(e.data, 0, le);
        }
        if (exifAt > 0 && !readOne(t, exifAt, le, d.exif)) return null;
        if (gpsAt > 0 && !readOne(t, gpsAt, le, d.gps)) return null;
        return d;
    }

    private static boolean hasTag(List<Entry> l, int tag) {
        for (Entry e : l) if (e.tag == tag) return true;
        return false;
    }

    /** A complete APP1 segment again, in this class's own layout. */
    public static byte[] fromIfds(Ifds d) {
        if (d == null) return null;
        if (d.gps.isEmpty()) d.ifd0.removeIf(e -> e.tag == 0x8825);
        if (d.exif.isEmpty()) d.ifd0.removeIf(e -> e.tag == 0x8769);
        if (!d.exif.isEmpty() && !hasTag(d.ifd0, 0x8769)) {
            d.ifd0.add(new Entry(0x8769, T_LONG, new byte[4]));
        }
        if (!d.gps.isEmpty() && !hasTag(d.ifd0, 0x8825)) {
            d.ifd0.add(new Entry(0x8825, T_LONG, new byte[4]));
        }
        final byte[] tiff = assemble(d.ifd0, d.exif, d.gps.isEmpty() ? null : d.gps);
        if (tiff == null) return null;
        final int len = 2 + 6 + tiff.length;
        if (len > 0xFFFF) return null;
        final byte[] out = new byte[2 + len];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xE1;
        out[2] = (byte) (len >> 8);
        out[3] = (byte) len;
        out[4] = 'E'; out[5] = 'x'; out[6] = 'i'; out[7] = 'f';
        out[8] = 0; out[9] = 0;
        System.arraycopy(tiff, 0, out, 10, tiff.length);
        return out;
    }

    /**
     * Replace the UserComment (0x9286) of an APP1 segment.
     *
     * <p>OPPO's readers look for one, and the value they want is a fixed token
     * rather than a sentence: `ASCII\0\0\0oplus_8388608`. Every other entry
     * survives -- the segment is rebuilt, not replaced, so the camera, the
     * date, the lens and the GPS all come back.
     *
     * <p>Returns {@code app1} unchanged when it cannot be taken apart; a
     * UserComment is not worth losing the rest of the metadata over.
     */
    public static byte[] withUserComment(byte[] app1, String comment) {
        if (app1 == null || comment == null || comment.isEmpty()) return app1;
        final Ifds d = readApp1(app1);
        if (d == null) return app1;
        d.exif.removeIf(e -> e.tag == 0x9286);
        d.exif.add(userComment(comment));
        // **A MakerNote is dropped, not carried.** It is a byte block full of
        // offsets measured from inside the original TIFF; moving it into a
        // rebuilt one leaves those offsets pointing at nothing, which is a
        // worse lie than its absence. Nothing on this desk reads it, and the
        // UserComment is what the reader we are writing for does read.
        d.exif.removeIf(e -> e.tag == 0x927C);
        final byte[] out = fromIfds(d);
        return out != null ? out : app1;
    }

    /**
     * **What the print was made of, written into the print.**
     *
     * <p>02 胶卷分类 used to read a record in SharedPreferences only, and an
     * uninstall takes that with it: every export in `Pictures/SpektraLab` came
     * back as 未标注 (2026-12-14, 卸载重装之后「按胶卷分类不起作用了」). The recipe
     * belongs to the print, so it goes into the file: IFD0's ImageDescription
     * carries one ASCII line, `SPK1|<filmId>|<printId>`.
     *
     * <p>**Not UserComment.** OPPO's live-photo readers own that one - their
     * token is `ASCII\0\0\0oplus_8388608` ({@link #withUserComment}) - and a recipe
     * that fights it would break either the clip or the label. ImageDescription
     * is unclaimed, is what Lightroom and Finder show as the Description, and
     * survives copying the file anywhere.
     *
     * <p>Returns {@code app1} unchanged when there is nothing to stamp or the
     * segment cannot be taken apart.
     */
    public static byte[] withRecipe(byte[] app1, String filmId, String printId) {
        final String label = recipeLabel(filmId, printId);
        if (app1 == null || label == null) return app1;
        final Ifds d = readApp1(app1);
        if (d == null) return app1;
        d.ifd0.removeIf(e -> e.tag == 0x010E);
        d.ifd0.add(ascii(0x010E, label));
        final byte[] out = fromIfds(d);
        return out != null ? out : app1;
    }

    /** `SPK1|film|print`, or null when there is neither. Ids only: ASCII, exact. */
    public static String recipeLabel(String filmId, String printId) {
        final String f = filmId == null ? "" : filmId.trim();
        final String p = printId == null ? "" : printId.trim();
        if (f.isEmpty() && p.isEmpty()) return null;
        return "SPK1|" + f + "|" + p;
    }

    /** The two ids out of {@link #recipeLabel}'s line; null when it is not one. */
    public static String[] parseRecipe(String text) {
        if (text == null) return null;
        final String s = text.trim();
        if (!s.startsWith("SPK1|")) return null;
        final String[] parts = s.substring(5).split("\\|", -1);
        if (parts.length < 2) return null;
        if (parts[0].isEmpty() && parts[1].isEmpty()) return null;
        return new String[]{parts[0], parts[1]};
    }

    private static Entry shorts(int tag, int v) {
        return new Entry(tag, T_SHORT, new byte[]{(byte) (v & 0xFF), (byte) ((v >> 8) & 0xFF)});
    }

    private static Entry longs(int tag, long v) {
        final byte[] b = new byte[4];
        put32(b, 0, v);
        return new Entry(tag, T_LONG, b);
    }

    private static Entry rational(int tag, long num, long den) {
        final byte[] b = new byte[8];
        put32(b, 0, num);
        put32(b, 4, den);
        return new Entry(tag, T_RATIONAL, b);
    }

    private static void put16(byte[] b, int at, int v) {
        b[at] = (byte) (v & 0xFF);
        b[at + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static void put32(byte[] b, int at, long v) {
        b[at] = (byte) (v & 0xFF);
        b[at + 1] = (byte) ((v >> 8) & 0xFF);
        b[at + 2] = (byte) ((v >> 16) & 0xFF);
        b[at + 3] = (byte) ((v >> 24) & 0xFF);
    }

    // ------------------------------------------------------------------ parse

    /**
     * "1/125" / "0.008" / "2.5" to a rational, or null when it is not a number.
     *
     * <p>A decimal is scaled by {@code scale} so a half-stop of aperture keeps
     * its digit; the pair is then reduced so 2.8 does not store as 2800000/1000000.
     */
    private static long[] rationalOf(String text, long scale) {
        if (!filled(text)) return null;
        final String s = text.trim();
        try {
            long num, den;
            final int slash = s.indexOf('/');
            if (slash > 0) {
                num = Math.round(Double.parseDouble(s.substring(0, slash)));
                den = Math.round(Double.parseDouble(s.substring(slash + 1)));
            } else {
                final double v = Double.parseDouble(s);
                num = Math.round(v * scale);
                den = scale;
            }
            if (den == 0 || num <= 0) return null;
            final long g = gcd(Math.abs(num), Math.abs(den));
            return new long[]{num / g, den / g};
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static long gcd(long a, long b) { while (b != 0) { final long t = a % b; a = b; b = t; } return a == 0 ? 1 : a; }

    private static long longOf(String text) {
        if (!filled(text)) return 0;
        try { return Math.round(Double.parseDouble(text.trim())); } catch (Throwable ignored) { return 0; }
    }

    private static boolean filled(String s) { return s != null && !s.trim().isEmpty() && !"null".equals(s); }

    // ----------------------------------------------------------------- splice

    /**
     * Puts {@code app1} in front of the image data and leaves everything else
     * exactly as it was.
     *
     * <p>Rewrites to a temporary beside the file and renames over it, so a
     * failure halfway cannot leave a half-written export. The compressed data is
     * streamed, never loaded: a hundred-megapixel export is forty megabytes.
     *
     * @return true when the segment landed; false means the file was left alone
     */
    public static boolean inject(File file, byte[] app1) {
        if (file == null || app1 == null || app1.length < 14) return false;
        File temp = null;
        try {
            temp = File.createTempFile(".spk-exif-", ".part", file.getAbsoluteFile().getParentFile());
            try (java.io.DataInputStream in = new java.io.DataInputStream(
                         new java.io.BufferedInputStream(new FileInputStream(file), 65536));
                 OutputStream out = new java.io.BufferedOutputStream(new FileOutputStream(temp), 65536)) {
                if (in.readUnsignedShort() != 0xffd8) return false;
                out.write(0xff); out.write(0xd8);
                boolean inserted = false;
                for (;;) {
                    if (in.readUnsignedByte() != 0xff) return false;
                    int marker = in.readUnsignedByte(), prefix = 1;
                    while (marker == 0xff && prefix < 256) { ++prefix; marker = in.readUnsignedByte(); }
                    if (marker == 0 || marker == 0xff || marker == 0xd8) return false;
                    if (!inserted && marker != 0xe0) { out.write(app1); inserted = true; }
                    if (marker == 0xda) {
                        for (int i = 0; i < prefix; i++) out.write(0xff);
                        out.write(marker);
                        final byte[] buf = new byte[262144];
                        int n;
                        while ((n = in.read(buf)) >= 0) {
                            if (n > 0) out.write(buf, 0, n);
                            else { final int single = in.read(); if (single < 0) break; out.write(single); }
                        }
                        break;
                    }
                    if (marker == 0xd9) return false;
                    final int len = in.readUnsignedShort();
                    if (len < 2) return false;
                    final byte[] payload = new byte[len - 2]; in.readFully(payload);
                    if (marker == 0xe1 && CaptureExif.exifHeader(payload)) continue;
                    // MPF offsets include the primary file size. Only rewrite a still
                    // before its Motion Photo / Ultra HDR directory is constructed.
                    if (marker == 0xe2 && payload.length >= 4 && payload[0] == 'M'
                            && payload[1] == 'P' && payload[2] == 'F' && payload[3] == 0) return false;
                    for (int i = 0; i < prefix; i++) out.write(0xff);
                    out.write(marker); out.write(len >> 8); out.write(len & 255); out.write(payload);
                }
            }
            return temp.renameTo(file); // never delete the original to force a rename
        } catch (IOException | SecurityException failure) {
            return false;
        } finally {
            if (temp != null) temp.delete();
        }
    }

    /**
     * Whether the file already carries an APP1 segment.
     *
     * <p>The encoder writes one itself when it has the source's record --
     * `ffc_encode` takes the Exif the decoder captured, which is a fuller copy
     * than anything can be rebuilt from the outside. This is how a caller knows
     * not to write a second, poorer one on top of it.
     */
    public static boolean hasExif(File file) {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] head = new byte[65536];
            final int have = readFully(in, head);
            if (have < 4 || (head[0] & 0xFF) != 0xFF || (head[1] & 0xFF) != 0xD8) return false;
            int pos = 2;
            while (pos + 4 <= have) {
                if ((head[pos] & 0xFF) != 0xFF) return false;
                final int marker = head[pos + 1] & 0xFF;
                if (marker < 0xE0 || marker > 0xEF) return false;
                if (marker == 0xE1) return true;
                final int len = ((head[pos + 2] & 0xFF) << 8) | (head[pos + 3] & 0xFF);
                if (len < 2 || pos + 2 + len > have) return false;
                pos += 2 + len;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The frame's pixel size from its SOF, or null. */
    public static int[] sizeOf(File file) {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] soi = new byte[2];
            if (readFully(in, soi) < 2) return null;
            if ((soi[0] & 0xFF) != 0xFF || (soi[1] & 0xFF) != 0xD8) return null;
            final byte[] b = new byte[2];        // the marker, nothing else
            while (true) {
                if (readFully(in, b) < 2) return null;
                if ((b[0] & 0xFF) != 0xFF) return null;
                final int marker = b[1] & 0xFF;
                if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) continue;
                if (marker == 0xD9 || marker == 0xDA) return null;
                final byte[] len = new byte[2];
                if (readFully(in, len) < 2) return null;
                final int size = ((len[0] & 0xFF) << 8) | (len[1] & 0xFF);
                if (size < 2) return null;
                if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    final byte[] sof = new byte[5];
                    if (readFully(in, sof) < 5) return null;
                    final int h = ((sof[1] & 0xFF) << 8) | (sof[2] & 0xFF);
                    final int w = ((sof[3] & 0xFF) << 8) | (sof[4] & 0xFF);
                    return new int[]{w, h};
                }
                long skip = size - 2;
                while (skip > 0) {
                    final long n = in.skip(skip);
                    if (n <= 0) return null;
                    skip -= n;
                }
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static int readFully(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            final int n = in.read(b, off, b.length - off);
            if (n <= 0) break;
            off += n;
        }
        return off;
    }
}
