// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab.engine;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.TreeMap;

/** Writes the capture IFDs to a finished, app-owned classic LE TIFF/DNG temp file. */
public final class TiffExportExif {
    private TiffExportExif() { }

    /** Only metadata is appended: even the original strip offsets and compressed bytes stay put. */
    public static void attach(File file, CaptureExif capture, GpsExif.Fix gps, int w, int h,
                              boolean srgb) throws IOException {
        final byte[] segment = JpegExif.captureApp1(capture, gps, Math.max(1, w), Math.max(1, h), srgb);
        if (segment == null) throw new IOException("capture EXIF is too large");
        final byte[] exif = Arrays.copyOfRange(segment, 10, segment.length);
        if (!file.isFile()) throw new IOException("missing TIFF output");
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            final long length = out.length();
            final long base = (length + 1) & ~1L;
            if (base > 0xffffffffL - 16384) throw new IOException("TIFF has no room for capture EXIF");
            if (out.readInt() != 0x49492a00) throw new IOException("expected app's little-endian TIFF");
            final long root = Integer.reverseBytes(out.readInt()) & 0xffffffffL;
            if (root < 8 || root > length - 6) throw new IOException("bad TIFF directory offset");
            out.seek(root);
            final int n = Short.reverseBytes(out.readShort()) & 0xffff;
            if (n < 1 || n > 512 || root + 6L + 12L * n > length) throw new IOException("bad TIFF directory");
            final TreeMap<Integer, byte[]> fields = new TreeMap<>();
            for (int i = 0; i < n; ++i) {
                final byte[] entry = new byte[12]; out.readFully(entry);
                if (fields.put(tag(entry, 0), entry) != null) throw new IOException("duplicate TIFF tag");
            }
            final int next = out.readInt(); // preserve an output IFD chain, not the source's thumbnail
            final int ew = dimension(fields.get(256)), eh = dimension(fields.get(257));
            if (ew <= 0 || eh <= 0 || (w > 0 && w != ew) || (h > 0 && h != eh))
                throw new IOException("TIFF dimension mismatch");
            fields.remove(0x8825); // a missing authorized fix means NO GPS directory

            // This block is built by JpegExif above. Relocate only its new IFDs
            // and values; old TIFF entries stay byte-for-byte as the encoder wrote them.
            final int first = (int) CaptureExif.number(exif, 4, 4, true);
            final int count = relocate(exif, first, base, true, ew, eh);
            for (int i = 0; i < count; ++i) {
                final int at = first + 2 + 12 * i;
                fields.put(tag(exif, at), Arrays.copyOfRange(exif, at, at + 12));
            }
            final long newRoot = base + ((exif.length + 1) & ~1L);
            if (newRoot + 6L + 12L * fields.size() > 0xffffffffL) throw new IOException("TIFF EXIF offset overflow");
            out.seek(base);
            out.write(exif);
            out.seek(newRoot);
            out.writeShort(Short.reverseBytes((short) fields.size()));
            for (byte[] entry : fields.values()) out.write(entry);
            out.writeInt(next);
            // Switch the header only after all the new bytes are written. The app
            // does not publish this temp file if any of these operations fails.
            out.seek(4);
            out.writeInt(Integer.reverseBytes((int) newRoot));
        }
    }

    private static int tag(byte[] b, int p) { return (int) CaptureExif.number(b, p, 2, true); }

    private static int dimension(byte[] field) {
        if (field == null || CaptureExif.number(field, 4, 4, true) != 1) return 0;
        final int type = tag(field, 2);
        return type == 3 || type == 4 ? (int) CaptureExif.number(field, 8, type == 3 ? 2 : 4, true) : 0;
    }

    private static int relocate(byte[] b, int at, long base, boolean root, int w, int h) {
        final int n = tag(b, at);
        for (int i = 0; i < n; ++i) {
            final int p = at + 2 + 12 * i;
            final int id = tag(b, p), type = tag(b, p + 2);
            final long count = CaptureExif.number(b, p + 4, 4, true);
            final long value = CaptureExif.number(b, p + 8, 4, true);
            final int unit = type == 3 ? 2 : type == 4 ? 4 : type == 5 || type == 10 ? 8 : 1;
            if (root && (id == 0x8769 || id == 0x8825)) {
                relocate(b, (int) value, base, false, w, h);
                CaptureExif.put(b, p + 8, base + value, 4);
            } else if (!root && (id == 0xa002 || id == 0xa003)) {
                CaptureExif.put(b, p + 8, id == 0xa002 ? w : h, 4);
            } else if (count * unit > 4) {
                CaptureExif.put(b, p + 8, base + value, 4);
            }
        }
        return n;
    }
}
