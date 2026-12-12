// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import app.spektralab.compat.format.TiffMasterCheck;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.DeflaterOutputStream;

/** Small self-generated masters and malformed copies. No decoder or Android SDK needed. */
public final class TiffMasterCheckTest {
    private static final int W=73, H=81, ROWS=40, FIRST=8, BPS=208, OFF=216, COUNTS=232, BODY=256;
    private static final int[] TAGS={256,257,258,259,262,273,277,278,279,284,317,339,50706};
    private static final int[] TYPE={4,3,3,3,3,4,3,4,4,3,3,3,1};
    private static final int[] COUNT={1,1,3,1,1,3,1,1,3,1,1,3,4};
    private static final int SAMPLES=246;
    private static int checks;

    private static void eq(boolean ok, String why) {
        ++checks;
        if (!ok) throw new AssertionError(why);
    }

    private static byte[] zip(byte[] data) throws Exception {
        final ByteArrayOutputStream mem = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(mem)) { z.write(data); }
        return mem.toByteArray();
    }

    private static byte[] master(ByteOrder order, int compression, boolean dng, int rowDelta) throws Exception {
        final int n=1+(H-1)/ROWS;
        final int[] values={W,H,BPS,compression,dng?34892:2,OFF,3,ROWS,COUNTS,1,
                compression==1?1:2,SAMPLES,0};
        final byte[][] strips=new byte[n][];
        int size=BODY;
        for (int i=0; i<n; ++i) {
            int len=Math.min(ROWS,H-i*ROWS)*W*6+(i==n-1 ? rowDelta : 0);
            byte[] pixels=new byte[len];
            Arrays.fill(pixels,(byte)(i+12));
            strips[i]=compression==1?pixels:zip(pixels);
            size+=strips[i].length;
        }
        final ByteBuffer b=ByteBuffer.allocate(size).order(order);
        final byte byteOrder=(byte)(order==ByteOrder.LITTLE_ENDIAN?'I':'M');
        b.put(byteOrder).put(byteOrder).putShort((short)42).putInt(FIRST);
        final int tags=dng?TAGS.length:TAGS.length-1;
        b.putShort((short)tags);
        for (int i=0; i<tags; ++i) {
            b.putShort((short)TAGS[i]).putShort((short)TYPE[i]).putInt(COUNT[i]);
            if (TYPE[i]==3 && COUNT[i]==1) b.putShort((short)values[i]).putShort((short)0);
            else if (TAGS[i]==50706) b.put(new byte[]{1,4,0,0});
            else b.putInt(values[i]);
        }
        b.putInt(0);
        for (int i=0;i<3;++i) {
            b.putShort(BPS+2*i,(short)16);
            b.putShort(SAMPLES+2*i,(short)1);
        }
        int at=BODY;
        for (int i=0;i<n;++i) {
            b.putInt(OFF+4*i,at); b.putInt(COUNTS+4*i,strips[i].length);
            b.position(at); b.put(strips[i]); at+=strips[i].length;
        }
        return b.array();
    }

    private static ByteBuffer le(byte[] data) { return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN); }
    private static int entry(int i) { return FIRST+2+12*i; }

    private static void inspect(File f, byte[] data, int ew, int eh, boolean dng, String issue) throws Exception {
        Files.write(f.toPath(),data);
        final String got=TiffMasterCheck.inspect(f,ew,eh,dng);
        eq(issue==null?got==null:got!=null && got.contains(issue),"expected " + issue + ": " + got);
        eq(Arrays.equals(data,Files.readAllBytes(f.toPath())),"a check must not mutate the temp file");
    }

    private static void run(File f) throws Exception {
        final ByteOrder little=ByteOrder.LITTLE_ENDIAN, big=ByteOrder.BIG_ENDIAN;
        final byte[] ok=master(little,8,false,0);
        eq(ok.length<W*H*6,"compressed file must be much smaller than unfolded pixels");
        inspect(f,ok,W,H,false,null);
        inspect(f,master(big,8,false,0),W,H,false,null);
        inspect(f,master(little,32946,true,0),W,H,true,null);
        inspect(f,master(big,1,false,0),0,0,false,null);
        inspect(f,master(little,1,false,0),W,H,false,null);
        inspect(f,ok,W+1,H,false,"dimensions");
        inspect(f,ok,W,H,true,"LinearRaw");
        inspect(f,master(little,8,true,0),W,H,false,"RGB");
        inspect(f,Arrays.copyOf(ok,7),W,H,false,"TIFF length");
        inspect(f,Arrays.copyOf(ok,ok.length-1),W,H,false,"strip 3");
        inspect(f,Arrays.copyOf(ok,36),W,H,false,"directory");

        byte[] edit=ok.clone();
        le(edit).putInt(4,-4);
        inspect(f,edit,W,H,false,"image directory outside");
        edit=ok.clone(); le(edit).putShort(entry(1),(short)256);
        inspect(f,edit,W,H,false,"duplicate TIFF tag");
        edit=ok.clone(); le(edit).putInt(entry(5)+4,2);
        inspect(f,edit,W,H,false,"strip table");
        edit=ok.clone(); le(edit).putInt(entry(5)+8,-2);
        inspect(f,edit,W,H,false,"tag 273 outside");
        edit=ok.clone(); le(edit).putInt(OFF,FIRST);
        inspect(f,edit,W,H,false,"points into metadata");
        edit=ok.clone(); le(edit).putInt(OFF+4,BODY);
        inspect(f,edit,W,H,false,"overlapping");
        edit=ok.clone(); le(edit).putInt(COUNTS,0);
        inspect(f,edit,W,H,false,"strip 1");
        edit=ok.clone(); le(edit).putShort(entry(3)+8,(short)5);
        inspect(f,edit,W,H,false,"unsupported master compression");
        edit=ok.clone(); le(edit).putShort(BPS,(short)8);
        inspect(f,edit,W,H,false,"sample layout");
        edit=ok.clone(); le(edit).putShort(entry(9)+8,(short)2);
        inspect(f,edit,W,H,false,"interleaved");

        edit=ok.clone(); edit[edit.length-1]^=1; // intact ranges, bad Adler checksum
        inspect(f,edit,W,H,false,"checksum");
        edit=ok.clone(); le(edit).putInt(COUNTS+8,le(ok).getInt(COUNTS+8)-1);
        inspect(f,edit,W,H,false,"truncated Deflate");
        edit=Arrays.copyOf(ok,ok.length+1); le(edit).putInt(COUNTS+8,le(ok).getInt(COUNTS+8)+1);
        inspect(f,edit,W,H,false,"Deflate length");
        inspect(f,master(little,8,false,-6),W,H,false,"Deflate length");
        inspect(f,master(little,8,false,6),W,H,false,"expands beyond");
        inspect(f,master(little,1,false,-6),W,H,false,"uncompressed byte count");

        // The writer in 915+ moves IFD0 behind the strips when it appends EXIF.
        final int n=TAGS.length-1, bytes=6+12*n;
        edit=Arrays.copyOf(ok,ok.length+bytes);
        System.arraycopy(ok,FIRST,edit,ok.length,bytes);
        le(edit).putInt(4,ok.length);
        inspect(f,edit,W,H,false,null);
        eq(TiffMasterCheck.inspect(new File(f.getParentFile(),"no-such-master.tif"),W,H,false)!=null,"missing file");
        eq(TiffMasterCheck.inspect(null,W,H,false)!=null,"null file");
    }

    public static void main(String[] args) throws Exception {
        final File f=File.createTempFile("master-check-",".tif",new File("app/build/compat-tests"));
        try { run(f); } finally { Files.delete(f.toPath()); }
        System.out.println("  TiffMasterCheckTest: " + checks + " checks (strip layout, both endian orders, Deflate checksum and truncation)");
    }
}
