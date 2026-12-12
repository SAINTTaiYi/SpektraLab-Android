// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Locale;

/** Calls the Activity's pre-publish gate from the compiled APK. No gallery is touched. */
public final class MasterCheckProbe {
    private static void need(boolean yes,String why) { if (!yes) throw new AssertionError(why); }
    public static void main(String[] a) {
        try {
            final Method inspect=MainActivity.class.getDeclaredMethod("inspectContainer",String.class,int.class,int.class);
            inspect.setAccessible(true);
            final boolean before="before".equals(a[0]);
            final Method require;
            if (!before) {
                require=MainActivity.class.getDeclaredMethod("requireMaster",File.class,int.class,int.class);
                require.setAccessible(true);
            } else require=null;
            final File samples=new File(a[1]);
            for (String f : new String[]{"spk-tiff.tif","spk-tifflin.tif","spk-dng.dng","fotu-tiff.tif"}) {
                final File file=new File(samples,f); need(file.isFile(),"missing real engine fixture "+f);
                final Object verdict=inspect.invoke(null,file.toString(),640,960);
                if (before && f.startsWith("spk-")) {
                    need(String.valueOf(verdict).contains("16 位像素要"),"915 expected false alarm: "+verdict);
                    System.out.println("REPRO 915 warns on valid "+f+": "+verdict);
                } else {
                    need(verdict==null,"valid master "+f+": "+verdict);
                    if (!before) require.invoke(null,file,640,960);
                    System.out.printf(Locale.US,"PASS %s accepts %s (%d B, 640x960), without rewriting it%n",before?"915":"candidate",f,file.length());
                }
            }
            if (!before) {
                final File cases=new File(a[2]);
                for (String name : new String[]{"partial-root.dng","bad-crc.tif","truncated-stream.tif","wrong-strip.tif","raw-short.tif"}) {
                    try {
                        require.invoke(null,new File(cases,name),640,960);
                        throw new AssertionError("should never publish "+name);
                    } catch(InvocationTargetException e) {
                        final Throwable cause=e.getCause();
                        need(cause!=null && "InvalidMaster".equals(cause.getClass().getSimpleName()),"not a master validation error "+e);
                        System.out.println("PASS blocks before album write "+name+": "+cause.getMessage());
                    }
                }
                final File big=new File(cases,"200mp-structure.dng");
                final long start=System.nanoTime();
                require.invoke(null,big,12288,16384);
                System.out.printf(Locale.US,"PASS 201.3 MP synthetic Deflate container (%d B), structural selfcheck only, %.2f s%n",
                        big.length(),(System.nanoTime()-start)/1e9);
            }
            System.out.flush(); Runtime.getRuntime().halt(0);
        } catch (Throwable t) {
            t.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2);
        }
    }
}
