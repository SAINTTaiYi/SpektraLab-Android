// SPDX-License-Identifier: GPL-3.0-or-later
// Private, offline diagnostic build only. Real Android ContentResolver; no mock provider.
package app.spektralab;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import java.io.*;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

final class Perf50Timeline {
    static final String PKG="app.spektralab.perf50";
    private static final AtomicInteger serial=new AtomicInteger();
    private static final ThreadLocal<Perf50Timeline> slot=new ThreadLocal<>();
    final Context app; final long t0; final int sequence,inW,inH;
    final String engine,stock,paper,tier;
    long entered=-1,encoded=-1,store=-1,inserted=-1,copied=-1,published=-1,readable=-1;
    String route="unobserved",dest="unknown"; int attempts;
    private Perf50Timeline(Context c,long start,String e,String s,String p,String q,int w,int h){
        app=c.getApplicationContext();t0=start;engine=e;stock=s;paper=p;tier=q;inW=w;inH=h;sequence=serial.incrementAndGet();
    }
    static long now(){return SystemClock.elapsedRealtimeNanos();}
    static void init(Context c){if(PKG.equals(c.getPackageName())) try {android.system.Os.setenv("FH_DECODE_LOG","1",true);} catch(Exception ex){Log.w("SPK50","route diagnostics not available");}}
    static void attach(Context c,long start,String fmt,String e,String s,String p,String q,int w,int h){
        slot.remove();if(start>0 && PKG.equals(c.getPackageName()) && "jpeg".equals(fmt))slot.set(new Perf50Timeline(c,start,e,s,p,q,w,h));
    }
    static void enter(){Perf50Timeline t=slot.get();if(t!=null)t.entered=now();}
    static void encoded(){Perf50Timeline t=slot.get();if(t!=null)t.encoded=now();}
    static void route(String l){Perf50Timeline t=slot.get();if(t!=null && l!=null){if(l.contains("[develop] exact-static"))t.route="exact-static";else if(l.contains("[develop] generic"))t.route="generic";}}
    static void failed(Throwable x){Perf50Timeline t=slot.get();if(t==null)return;slot.remove();JSONObject j=new JSONObject();try{j.put("schema",1).put("process",android.os.Process.myPid()).put("engine",t.engine).put("sequence",t.sequence).put("tier",t.tier).put("tap_elapsed_ns",t.t0).put("error",x==null?"no_output":x.getClass().getSimpleName()).put("failed_ms",t.ms(now())).put("jpeg_closed_ms",t.ms(t.encoded)).put("row_published_ms",t.ms(t.published));}catch(org.json.JSONException e){Log.w("SPK50","failed to encode error record");}t.record(j);}
    static boolean active(){return slot.get()!=null;}
    static void store(){Perf50Timeline t=slot.get();if(t!=null)t.store=now();}
    static void attempt(boolean image){Perf50Timeline t=slot.get();if(t!=null){++t.attempts;t.dest=image?"Images":"Downloads";t.inserted=t.copied=t.published=-1;}}
    static void inserted(){Perf50Timeline t=slot.get();if(t!=null)t.inserted=now();}
    static void copied(){Perf50Timeline t=slot.get();if(t!=null)t.copied=now();}
    static void published(){Perf50Timeline t=slot.get();if(t!=null)t.published=now();}
    private double ms(long ns){return ns<0?-1:(ns-t0)/1_000_000.;}
    static void verify(ContentResolver cr,Uri row,File f){
        Perf50Timeline t=slot.get(); if(t==null)return; slot.remove();
        JSONObject j=new JSONObject();try{
            j.put("schema",1).put("engine",t.engine).put("stock",t.stock).put("medium",t.paper).put("tier",t.tier).put("route",t.route).put("process",android.os.Process.myPid()).put("sequence",t.sequence).put("tap_elapsed_ns",t.t0).put("input_w",t.inW).put("input_h",t.inH).put("file_bytes",f.length()).put("collection",t.dest).put("attempts",t.attempts);
            j.put("engine_enter_ms",t.ms(t.entered)).put("jpeg_closed_ms",t.ms(t.encoded)).put("store_start_ms",t.ms(t.store)).put("row_inserted_ms",t.ms(t.inserted)).put("stream_closed_ms",t.ms(t.copied)).put("row_published_ms",t.ms(t.published));
            final String[] cols=Build.VERSION.SDK_INT>=29?new String[]{MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.IS_PENDING}:new String[]{MediaStore.MediaColumns.SIZE};
            int tries=0;for(int i=0;i<4;++i){++tries;boolean visible=false;
                try(Cursor c=cr.query(row,cols,null,null,null)){visible=c!=null&&c.moveToFirst()&&!c.isNull(0)&&c.getLong(0)==f.length()&&(cols.length==1||(!c.isNull(1)&&c.getInt(1)==0));}
                if(visible)try(InputStream is=cr.openInputStream(row)){if(is!=null && is.read()==255 && is.read()==216){t.readable=now();break;}}
                if(i<3)SystemClock.sleep(70);
            }
            // Everything below is verification. None of its I/O is counted as time-to-readability.
            j.put("provider_readable_ms",t.ms(t.readable)).put("read_probes",tries);
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getAbsolutePath(),o);
            j.put("output_w",o.outWidth).put("output_h",o.outHeight).put("test_shape",o.outWidth==8192&&o.outHeight==6144);
            if(t.readable>=0){boolean same=true;long length=0;MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] a=new byte[65536],b=new byte[65536];
                try(InputStream x=new BufferedInputStream(new FileInputStream(f));InputStream y=cr.openInputStream(row)){
                    if(y==null)throw new IOException("row stream not open");int n;while((n=x.read(a))!=-1){if(n==0)continue;int at=0;while(at<n){int z=y.read(b,at,n-at);if(z<=0){same=false;break;}at+=z;}if(!same)break;for(int k=0;k<n;k++)if(a[k]!=b[k]){same=false;break;}if(!same)break;digest.update(b,0,n);length+=n;}if(y.read()!=-1)same=false;
                }same=same&&length==f.length();j.put("row_matches_temp",same);if(same){StringBuilder hex=new StringBuilder(64);for(byte z:digest.digest())hex.append(Character.forDigit((z>>4)&15,16)).append(Character.forDigit(z&15,16));j.put("row_sha256",hex.toString());}
            }
        }catch(Exception ex){try{j.put("probe_error",ex.getClass().getSimpleName());}catch(org.json.JSONException ignored){Log.w("SPK50","probe log encoding");}}
        finally {t.record(j);}
    }
    private void record(JSONObject j){
        try{File d=null;File[] dirs=app.getExternalMediaDirs();if(dirs!=null)for(File f:dirs)if(f!=null&&(f.isDirectory()||f.mkdirs())){d=f;break;}if(d==null)d=app.getFilesDir();
            synchronized(Perf50Timeline.class){try(OutputStream out=new FileOutputStream(new File(d,"export-times.jsonl"),true)){out.write((j.toString()+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
            Log.i("SPK50",j.toString());
        }catch(Exception ex){Log.w("SPK50","Cannot persist diagnostic: "+ex.getClass().getSimpleName());}
    }
}
