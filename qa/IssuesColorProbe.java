// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import app.spektralab.engine.FotuFilm;
import app.spektralab.engine.SpektraLabEngine;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;

/** Same editable look through Android preview/export and both native wires. */
public final class IssuesColorProbe {
    static void check(boolean ok,String why) { if(!ok) throw new AssertionError(why); }
    static MainActivity editor() throws Exception {
        Class<?> c=Class.forName("sun.misc.Unsafe"); Field f=c.getDeclaredField("THE_ONE");f.setAccessible(true);
        return (MainActivity)c.getMethod("allocateInstance",Class.class).invoke(f.get(null),MainActivity.class);
    }
    static void f(MainActivity a,String name,float v) throws Exception {
        Field f=MainActivity.class.getDeclaredField(name); f.setAccessible(true); f.setFloat(a,v);
    }
    static Object call(MainActivity a,String name) throws Exception {
        Method m=MainActivity.class.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(a);
    }
    static MainActivity wire(float[] gain) throws Exception {
        MainActivity a=editor();
        for(String n:new String[]{"cbHue","cbSat","cbLum","hslHue","hslSat","hslLum"}) {
            Field f=MainActivity.class.getDeclaredField(n); f.setAccessible(true); f.set(a,new float[n.startsWith("cb")?4:8]);
        }
        f(a,"neutralR",gain[0]); f(a,"neutralG",gain[1]); f(a,"neutralB",gain[2]);
        f(a,"viewTemperature",24f); f(a,"viewTint",-12f);
        return a;
    }
    static double[] patch(Bitmap image) {
        double[] patch=new double[147];int i=0;
        int cx=image.getWidth()/2,cy=image.getHeight()/2;
        for(int y=cy-3;y<=cy+3;y++) for(int x=cx-3;x<=cx+3;x++) {
            Color p=image.getColor(x,y);patch[i++]=p.red();patch[i++]=p.green();patch[i++]=p.blue();
        }
        image.recycle();return patch;
    }
    static double spread(double[] x) {
        double a=0,b=0,c=0;
        for(int i=0;i<x.length;i+=3) { a+=x[i];b+=x[i+1];c+=x[i+2]; }
        return (Math.max(a,Math.max(b,c))-Math.min(a,Math.min(b,c)))/(x.length/3)*255;
    }
    static double[] read(File f) {
        Bitmap b=BitmapFactory.decodeFile(f.toString());check(b!=null,"JPEG " + f.getName());return patch(b);
    }
    static void same(double off,double on,String who) {
        check(off>=10 && on<=3 && on<=off*.2,who+" channels: "+off+" -> "+on);
        System.out.printf(Locale.ROOT,"PASS %s neutral patch max channel spread %.2f -> %.2f (8-bit codes)%n",who,off,on);
    }
    static double[] spkPreview(SpektraLabEngine.Session session, double[] view) {
        SpektraLabEngine.setViewAdjust(view);
        int[] d=session.renderBegin("preview"); int[] pixels=new int[d[0]*d[1]];
        check(session.copyArgbRange(pixels,0,d[1])==pixels.length,"short preview pixels");
        return patch(Bitmap.createBitmap(pixels,d[0],d[1],Bitmap.Config.ARGB_8888));
    }
    static void fotu(String assets, File source, File out, File cache, int edge, String extra) {
        String root=assets+"/fotufilm";
        int rc=FotuFilm.process(root,root+"/cfg/c200/crystal-archive/",source.toString(),out.toString(),
                "c200","paper_crystal_archive.bin",edge,false,0f,0f,0f,1f,0f,.98f,0f,0f,0f,0f,0f,0f,0f,
                cache.toString(),null,0f,"30=0;31=0;32=0;"+extra);
        check(rc==0,"Fotu process: "+FotuFilm.lastLog());
    }
    static void run(String[] a) throws Exception {
        SpektraLabEngine.prepare(a[0]); final String assets=a[1]; File w=new File(a[2]);
        final int width=1200,height=800; File input=new File(w,"chart.jpg");
        Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        for(int y=0;y<height;y++) for(int x=0;x<width;x++)
            b.setPixel(x,y,x>=300&&x<900&&y>=200&&y<600 ? 0xffa7776f : 0xff000000 | (88+x%89)<<16 | (60+y%109)<<8 | (40+(x+y)%79));
        b.setHasAlpha(false);try(FileOutputStream o=new FileOutputStream(input)) {check(b.compress(Bitmap.CompressFormat.JPEG,98,o),"fixture");} b.recycle();
        MainActivity neutral=wire(new float[]{1,1,1}); double[] neutralView=(double[])call(neutral,"viewAdjustValues");
        check(neutralView.length==66,"legacy wire length");
        var engine=SpektraLabEngine.create(assets+"/resources");
        final String params="{\"film_stock\":\"fujifilm_c200\",\"print_stock\":\"fujifilm_crystal_archive_typeii\",\"auto_exposure\":false,\"grain_active\":false,\"preview_long_edge\":800}";
        try(var s=engine.openJpegRows(input.toString())) {
            s.setParams(params);
            double[] off=spkPreview(s,neutralView);
            float[] k=NeutralPatch.gains(off,1,1,1);check(k!=null,"SPK pick: "+Arrays.toString(Arrays.copyOf(off,3)));
            MainActivity correction=wire(k); double[] v=(double[])call(correction,"viewAdjustValues");
            check(v.length==69 && v[0]==24 && v[1]==-12 && v[66]==k[0],"SPK combined view wire");
            same(spread(off),spread(spkPreview(s,v)),"SPK preview");
            File offFile=new File(w,"spk-pick-off.jpg"), onFile=new File(w,"spk-pick-on.jpg");
            SpektraLabEngine.setViewAdjust(neutralView);s.exportJpeg(offFile.toString(),95,512,"full");
            SpektraLabEngine.setViewAdjust(v);s.exportJpeg(onFile.toString(),95,512,"full");
            same(spread(read(offFile)),spread(read(onFile)),"SPK full JPEG");
        }
        engine.trimPool();
        File cache=new File(w,"fotu-cache");check(cache.mkdir(),"Fotu cache");
        File off=new File(w,"fotu-pick-off.jpg"), on=new File(w,"fotu-pick-on.jpg"), exported=new File(w,"fotu-pick-export.jpg");
        final String base=(String)call(neutral,"fotuViewSlot");
        fotu(assets,input,off,cache,800,base);
        final double[] before=read(off);float[] k=NeutralPatch.gains(before,1,1,1);
        check(k!=null,"Fotu pick: "+Arrays.toString(Arrays.copyOf(before,3)));
        final String wire=(String)call(wire(k),"fotuViewSlot");
        fotu(assets,input,on,cache,800,wire);
        same(spread(before),spread(read(on)),"Fotu preview");
        fotu(assets,input,exported,cache,0,wire);
        same(spread(before),spread(read(exported)),"Fotu full JPEG");
    }
    public static void main(String[] a) {
        try { run(a);System.out.flush();Runtime.getRuntime().halt(0); }
        catch(Throwable t){t.printStackTrace();System.err.flush();Runtime.getRuntime().halt(2);}
    }
}
