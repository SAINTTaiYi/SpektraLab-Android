package app.spektralab;

import android.graphics.Bitmap;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Reads a binary P6 PPM.
 *
 * <p>fotufilm's host writes `.jpg`, `.tif` and `.ppm`. For the SPTV stamp the
 * app asks for the PPM: the host's RGB8 bytes are the same Display P3 numbers
 * the JPEG would carry, no JPEG has been encoded yet, and the one encode the
 * export then does is the only one. Decoding the host's JPEG and re-encoding it
 * would have been a second lossy pass over film grain.
 *
 * <p>Only `maxval == 255` is accepted, which is what `write_ppm` emits; a
 * higher maxval would mean 16-bit samples and a different conversion.
 */
final class Ppm {
    private Ppm() { }

    static Bitmap read(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            final int[] head = readHeader(in);
            if (head == null) return null;
            final int w = head[0], h = head[1], max = head[2];
            if (w <= 0 || h <= 0 || max != 255) return null;
            final long need = (long) w * h * 3L;
            if (file.length() < need) return null;
            final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            if (b == null) return null;
            final int[] row = new int[w];
            final byte[] buf = new byte[w * 3];
            for (int y = 0; y < h; ++y) {
                int got = readFully(in, buf, 0, buf.length);
                if (got != buf.length) { b.recycle(); return null; }
                for (int x = 0, i = 0; x < w; ++x, i += 3) {
                    row[x] = 0xFF000000
                            | ((buf[i] & 0xFF) << 16)
                            | ((buf[i + 1] & 0xFF) << 8)
                            | (buf[i + 2] & 0xFF);
                }
                b.setPixels(row, 0, w, 0, y, w, 1);
            }
            return b;
        }
    }

    /** {w, h, maxval} and the stream is left at the first sample. */
    private static int[] readHeader(FileInputStream in) throws IOException {
        if (in.read() != 'P' || in.read() != '6') return null;
        final int[] v = new int[3];
        for (int i = 0; i < 3; ++i) {
            int c;
            // whitespace
            do {
                c = in.read();
                if (c < 0) return null;
                if (c == '#') {           // comment runs to the end of the line
                    do { c = in.read(); } while (c >= 0 && c != '\n');
                }
            } while (c == ' ' || c == '\t' || c == '\r' || c == '\n');
            int n = 0;
            do {
                if (c < '0' || c > '9') return null;
                n = n * 10 + (c - '0');
                if (n > 100_000_000) return null;
                c = in.read();
            } while (c >= '0' && c <= '9');
            v[i] = n;
            // The single whitespace byte after the last field is consumed by
            // this loop already (c holds it); the next read starts at data.
        }
        return v;
    }

    private static int readFully(FileInputStream in, byte[] b, int off, int len)
            throws IOException {
        int done = 0;
        while (done < len) {
            final int n = in.read(b, off + done, len - done);
            if (n <= 0) break;
            done += n;
        }
        return done;
    }
}
