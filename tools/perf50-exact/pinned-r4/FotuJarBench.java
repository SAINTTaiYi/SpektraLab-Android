import app.spektralab.engine.FotuFilm;
import java.io.File;
public class FotuJarBench {
 public static void main(String[] a){try{
   String fs=a[0], in=a[1], prefix=a[2],cache=a[3];int passes=Integer.parseInt(a[4]);int edge=Integer.parseInt(a[5]);
   for(int i=0;i<passes;i++){String out=prefix+i+".jpg";long t=android.os.SystemClock.elapsedRealtimeNanos(); int rc=FotuFilm.process(fs,fs+"/cfg/c200/crystal-archive/",in,out,"c200","paper_crystal_archive.bin",edge,false,0f,0f,0f,1f,0f,0.98f,0f,0f,0f,0f,0f,0f,0f,cache,null,0f,"");double elapsed=(android.os.SystemClock.elapsedRealtimeNanos()-t)/1e9;String log=FotuFilm.lastLog();System.out.println(log);System.out.println("JNI pass="+i+" rc="+rc+" bytes="+new File(out).length()+" duration_s="+elapsed);if(rc!=0||!log.contains("(direct ABI)"))throw new IllegalStateException("wrong host route");}
 }catch(Throwable e){e.printStackTrace();System.exit(3);}}
}
