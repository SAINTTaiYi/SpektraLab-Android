// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab.compat.format;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Read-only check of the app's own classic TIFF masters: 16-bit chunky RGB or
 * LinearRaw, in uncompressed or zlib/Deflate strips. Not an import decoder.
 * A strip's on-disk byte count and its size after decompression are different
 * facts. Files need not be larger than the unpacked image to be complete.
 */
public final class TiffMasterCheck {
    private static final int WIDTH=256, HEIGHT=257, BITS=258, COMPRESSION=259, PHOTO=262,
            OFFSETS=273, SAMPLES=277, ROWS=278, COUNTS=279, PLANAR=284, PREDICTOR=317,
            SAMPLE_FORMAT=339, DNG_VERSION=50706;
    private static final int BYTE=1, SHORT=3, LONG=4;
    private static final int MAX_FIELDS=1024; // bounds directory parsing, not pixel dimensions
    private static final int CHUNK=32*1024;

    private TiffMasterCheck() { }

    /** Null on success; a path-free technical reason for the report on failure. */
    public static String inspect(File file, int expectedW, int expectedH, boolean dng) {
        if (file == null || !file.isFile()) return "master file missing";
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            new Reader(in).check(expectedW, expectedH, dng);
            return null;
        } catch (Invalid e) {
            return e.getMessage();
        } catch (IOException | SecurityException e) {
            return "master file could not be read (" + e.getClass().getSimpleName() + ")";
        }
    }

    private static final class Invalid extends IOException {
        Invalid(String problem) { super(problem); }
    }

    private static final class Span {
        final long at, end;
        Span(long at, long size) { this.at=at; end=at+size; }
    }

    private static final class Field {
        final int type, step;
        final long at, count;
        Field(int type, int step, long at, long count) {
            this.type=type; this.step=step; this.at=at; this.count=count;
        }
        boolean unsigned() { return type==SHORT || type==LONG; }
    }

    private static final class Reader {
        final RandomAccessFile in;
        final long length;
        final boolean le;
        final Map<Integer, Field> fields = new HashMap<>();
        final List<Span> metadata = new ArrayList<>();

        Reader(RandomAccessFile in) throws IOException {
            this.in = in;
            length = in.length();
            if (length < 8 || length > 0xffffffffL) throw new Invalid("invalid classic TIFF length");
            final int order = in.readUnsignedShort();
            if (order != 0x4949 && order != 0x4d4d) throw new Invalid("not a TIFF byte order");
            le = order == 0x4949;
            if (number(2) != 42) throw new Invalid("not a classic TIFF header");
            final long root = number(4);
            span(root, 2, "image directory");
            in.seek(root);
            final int n = (int)number(2);
            if (n < 1 || n > MAX_FIELDS) throw new Invalid("invalid TIFF directory tag count");
            metadata.add(span(root, 6L+12L*n, "image directory"));
            for (int i=0; i<n; ++i) {
                final int tag=(int)number(2), type=(int)number(2);
                final long count=number(4), inline=in.getFilePointer();
                final long value=number(4);
                final int step=typeSize(type);
                if (step==0 || count==0) throw new Invalid("invalid TIFF tag " + tag);
                final long bytes=count*step;
                if (bytes>4) metadata.add(span(value, bytes, "tag " + tag));
                if (fields.put(tag, new Field(type, step, bytes<=4?inline:value, count))!=null)
                    throw new Invalid("duplicate TIFF tag " + tag);
                // EXIF rehomes IFD0 after the pixels. Its subdirectories are
                // allowed there, not treated as extra bytes in the last strip.
                if (tag==34665 || tag==34853) {
                    if (type!=LONG || count!=1) throw new Invalid("bad metadata pointer " + tag);
                    final long back=in.getFilePointer();
                    span(value, 2, "metadata directory");
                    in.seek(value);
                    final long count2=number(2);
                    metadata.add(span(value, 6+12*count2, "metadata directory"));
                    in.seek(back);
                }
            }
            // Our writers produce one image directory, not a multi-page file.
            if (number(4)!=0) throw new Invalid("unexpected extra image directory");
            metadata.sort(Comparator.comparingLong(s -> s.at));
        }

        long number(int bytes) throws IOException {
            if (bytes==1) return in.readUnsignedByte();
            if (bytes==2) {
                final short s=in.readShort();
                return (le?Short.reverseBytes(s):s)&0xffffL;
            }
            final int v=in.readInt();
            return Integer.toUnsignedLong(le?Integer.reverseBytes(v):v);
        }

        Span span(long at, long bytes, String what) throws Invalid {
            if (at < 8 || bytes <= 0 || at > length - bytes) throw new Invalid(what + " outside the file");
            return new Span(at,bytes);
        }

        Field field(int tag) throws Invalid {
            final Field f=fields.get(tag);
            if (f==null) throw new Invalid("missing TIFF tag " + tag);
            return f;
        }

        long value(Field f, long i) throws IOException {
            in.seek(f.at + i*f.step);
            return number(f.step);
        }

        long scalar(int tag, long fallback) throws IOException {
            if (!fields.containsKey(tag) && fallback >= 0) return fallback;
            final Field f=field(tag);
            if (!f.unsigned() || f.count!=1) throw new Invalid("invalid scalar TIFF tag " + tag);
            return value(f,0);
        }

        void threeShorts(int tag, int expect) throws IOException {
            final Field f=field(tag);
            if (f.type!=SHORT || f.count!=3) throw new Invalid("invalid TIFF sample layout tag " + tag);
            for (int i=0; i<3; ++i) if (value(f,i)!=expect) throw new Invalid("unexpected TIFF sample layout tag " + tag);
        }

        void check(int ew, int eh, boolean dng) throws IOException {
            final long w=scalar(WIDTH,-1), h=scalar(HEIGHT,-1);
            if (w<=0 || h<=0 || (ew>0 && w!=ew) || (eh>0 && h!=eh))
                throw new Invalid("unexpected master dimensions " + w + "x" + h);
            if (scalar(SAMPLES,-1)!=3 || scalar(PLANAR,1)!=1) throw new Invalid("expected three interleaved samples");
            threeShorts(BITS,16);
            if (fields.containsKey(SAMPLE_FORMAT)) threeShorts(SAMPLE_FORMAT,1);
            if (scalar(PHOTO,-1)!=(dng?34892:2)) throw new Invalid(dng?"expected LinearRaw DNG":"expected RGB TIFF");
            if (dng) {
                final Field version=field(DNG_VERSION);
                if (version.type!=BYTE || version.count!=4 || value(version,0)!=1)
                    throw new Invalid("invalid DNG version tag");
            }
            final long compression=scalar(COMPRESSION,1), predictor=scalar(PREDICTOR,1);
            final boolean deflate=compression==8 || compression==32946;
            if ((!deflate && compression!=1) || (predictor!=1 && !(deflate && predictor==2)))
                throw new Invalid("unsupported master compression or predictor");
            final long rows=scalar(ROWS,-1), rowBytes=w*6L;
            if (rows<=0 || h>Long.MAX_VALUE/rowBytes) throw new Invalid("invalid master strip geometry");
            final long strips=1+(h-1)/rows;
            final Field offsets=field(OFFSETS), counts=field(COUNTS);
            if (!offsets.unsigned() || !counts.unsigned() || offsets.count!=strips || counts.count!=strips)
                throw new Invalid("strip table does not cover all image rows");

            final byte[] packed = deflate ? new byte[CHUNK] : null;
            final byte[] pixels = deflate ? new byte[CHUNK] : null;
            final Inflater z = deflate ? new Inflater() : null;
            long previous=8, firstRow=0;
            int m=0;
            try {
                for (long i=0; i<strips; ++i) {
                    final long at=value(offsets,i), bytes=value(counts,i);
                    if (at < previous || bytes<=0 || at > length-bytes)
                        throw badStrip(i,"missing, overlapping or outside the file");
                    final long end=at+bytes;
                    while (m<metadata.size() && metadata.get(m).end<=at) ++m;
                    if (m<metadata.size() && metadata.get(m).at<end) throw badStrip(i,"points into metadata");
                    final long nRows=Math.min(rows,h-firstRow), expected=nRows*rowBytes;
                    if (deflate) inflate(i,at,bytes,expected,z,packed,pixels);
                    else if (bytes!=expected) throw badStrip(i,"wrong uncompressed byte count");
                    previous=end;
                    firstRow+=nRows;
                }
            } finally {
                if (z!=null) z.end();
            }
        }

        void inflate(long index, long at, long stored, long expected, Inflater z,
                     byte[] packed, byte[] pixels) throws IOException {
            in.seek(at);
            z.reset();
            long left=stored, decoded=0;
            try {
                while (!z.finished()) {
                    if (z.needsInput() && left!=0) {
                        final int n=(int)Math.min(left,packed.length);
                        in.readFully(packed,0,n); left-=n;
                        z.setInput(packed,0,n);
                    }
                    final int n=z.inflate(pixels);
                    if (n > expected-decoded) throw badStrip(index,"Deflate expands beyond its rows");
                    decoded+=n;
                    if (n==0 && !z.finished()) {
                        if (!z.needsInput() || z.needsDictionary()) throw badStrip(index,"invalid Deflate stream");
                        if (left==0) throw badStrip(index,"truncated Deflate stream");
                    }
                }
            } catch (DataFormatException e) {
                throw badStrip(index,"Deflate stream or checksum is invalid");
            }
            if (left!=0 || z.getRemaining()!=0 || decoded!=expected)
                throw badStrip(index,"Deflate length does not match its rows");
        }
    }

    private static Invalid badStrip(long index, String reason) {
        return new Invalid("TIFF strip " + (index+1) + ": " + reason);
    }

    private static int typeSize(int t) {
        switch (t) {
            case 1: case 2: case 6: case 7: return 1;
            case 3: case 8: return 2;
            case 4: case 9: case 11: case 13: return 4;
            case 5: case 10: case 12: return 8;
            default: return 0;
        }
    }
}
