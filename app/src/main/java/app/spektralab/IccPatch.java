package app.spektralab;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Replaces a JPEG's embedded ICC profile (APP2, `ICC_PROFILE`).
 *
 * <p>`SpektraLabEngine.writeBitmapJpeg` writes sRGB, which is right for the
 * first engine. fotufilm's numbers are Display P3, and the host puts that
 * profile on its own JPEGs -- a P3 picture relabelled sRGB reads oversaturated.
 * The SPTV export goes through a Bitmap, so the profile has to be put back.
 *
 * <p>Streams the file: a 200 MP JPEG is 180 MB, and reading it whole to change
 * a 580-byte marker is not what a phone export should do.
 */
final class IccPatch {
    private IccPatch() { }

    static boolean replace(File jpeg, byte[] icc) {
        // APP2's length field counts the two length bytes too: 12-byte tag +
        // 1 chunk number + 1 chunk count + profile + 2.
        if (jpeg == null || icc == null || icc.length == 0
                || icc.length > 65533 - 16) return false;
        final File tmp = new File(jpeg.getParentFile(), jpeg.getName() + ".icc");
        boolean done = false;
        try (FileInputStream in = new FileInputStream(jpeg);
             FileOutputStream out = new FileOutputStream(tmp, false)) {
            if (in.read() != 0xFF || in.read() != 0xD8) return false;
            out.write(0xFF);
            out.write(0xD8);
            boolean inserted = false;
            while (true) {
                final int m0 = in.read();
                if (m0 < 0) break;
                if (m0 != 0xFF) { out.write(m0); continue; }
                final int m1 = in.read();
                if (m1 < 0) break;
                if (m1 == 0xD8 || m1 == 0x01 || (m1 >= 0xD0 && m1 <= 0xD7)) {
                    out.write(0xFF);
                    out.write(m1);
                    continue;
                }
                final int l0 = in.read(), l1 = in.read();
                if (l0 < 0 || l1 < 0) break;
                final int len = (l0 << 8) | l1;
                if (len < 2) break;
                final byte[] payload = new byte[len - 2];
                if (readFully(in, payload) != payload.length) break;

                // **Insert before the first non-APP0 segment.** Decoders are
                // lenient, but JFIF-first is what every tool expects.
                if (!inserted && m1 != 0xE0) {
                    writeIcc(out, icc);
                    inserted = true;
                }
                if (m1 == 0xE2 && payload.length > 12 && isIcc(payload)) continue;
                out.write(0xFF);
                out.write(m1);
                out.write(l0);
                out.write(l1);
                out.write(payload);
                if (m1 == 0xDA) {
                    final byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    break;
                }
            }
            if (!inserted) return false;
            out.flush();
            done = true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (!done) tmp.delete();
        }
        if (!jpeg.delete() && jpeg.exists()) { tmp.delete(); return false; }
        if (!tmp.renameTo(jpeg)) { tmp.delete(); return false; }
        return true;
    }

    /** The profile already in the file (all chunks joined), or null. */
    static byte[] extract(File jpeg) {
        if (jpeg == null) return null;
        try (FileInputStream in = new FileInputStream(jpeg)) {
            if (in.read() != 0xFF || in.read() != 0xD8) return null;
            final java.io.ByteArrayOutputStream icc = new java.io.ByteArrayOutputStream();
            while (true) {
                final int m0 = in.read();
                if (m0 < 0) break;
                if (m0 != 0xFF) continue;
                final int m1 = in.read();
                if (m1 < 0) break;
                if (m1 == 0xD8 || m1 == 0x01 || (m1 >= 0xD0 && m1 <= 0xD7)) continue;
                final int l0 = in.read(), l1 = in.read();
                if (l0 < 0 || l1 < 0) break;
                final int len = (l0 << 8) | l1;
                if (len < 2) break;
                final byte[] payload = new byte[len - 2];
                if (readFully(in, payload) != payload.length) break;
                if (m1 == 0xE2 && payload.length > 14 && isIcc(payload)) {
                    icc.write(payload, 14, payload.length - 14);
                }
                if (m1 == 0xDA) break;
            }
            return icc.size() > 0 ? icc.toByteArray() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isIcc(byte[] p) {
        final byte[] tag = {'I', 'C', 'C', '_', 'P', 'R', 'O', 'F', 'I', 'L', 'E', 0};
        for (int i = 0; i < tag.length; ++i) if (p[i] != tag[i]) return false;
        return true;
    }

    private static void writeIcc(FileOutputStream out, byte[] icc) throws java.io.IOException {
        final int len = icc.length + 16;
        out.write(0xFF);
        out.write(0xE2);
        out.write((len >> 8) & 0xFF);
        out.write(len & 0xFF);
        out.write(new byte[]{'I', 'C', 'C', '_', 'P', 'R', 'O', 'F', 'I', 'L', 'E', 0});
        out.write(1);   // chunk number
        out.write(1);   // chunk count
        out.write(icc);
    }

    private static int readFully(FileInputStream in, byte[] b) throws java.io.IOException {
        int done = 0;
        while (done < b.length) {
            final int n = in.read(b, done, b.length - done);
            if (n <= 0) break;
            done += n;
        }
        return done;
    }
}
