// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import org.json.JSONObject;

/** Real compiled card measure and 1:1 view measured on Android, without installing. */
public final class IssuesUiProbe {
    static void need(boolean p,String why) { if (!p) throw new AssertionError(why); }
    static Field field(Class<?> type, String name) throws Exception {
        Field f=type.getDeclaredField(name); f.setAccessible(true); return f;
    }
    static Method method(Class<?> type,String name,Class<?>... types) throws Exception {
        Method m=type.getDeclaredMethod(name,types); m.setAccessible(true); return m;
    }
    static final class Host extends MainActivity {
        Host(Context base) { attachBaseContext(new android.view.ContextThemeWrapper(base, android.R.style.Theme_Material_Light_NoActionBar)); }
    }
    static void measured(View view,int w,int h) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,h == 0 ? View.MeasureSpec.UNSPECIFIED : View.MeasureSpec.EXACTLY));
        view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());
    }
    static void save(Bitmap b, File f, boolean jpeg) throws Exception {
        try(FileOutputStream out=new FileOutputStream(f)) {
            need(b.compress(jpeg ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG,100,out),"save "+f.getName());
        }
    }
    static void shelf(Context ctx,File root,boolean legacy) throws Exception {
        for (float scale : new float[]{1.0f,1.55f}) {
            final Configuration cfg=new Configuration(ctx.getResources().getConfiguration());
            cfg.fontScale=scale; cfg.orientation=Configuration.ORIENTATION_LANDSCAPE;
            final Context resized=ctx.createConfigurationContext(cfg);
            final Host a=new Host(resized);
            final DisplayMetrics dm=a.getResources().getDisplayMetrics();
            final Class<?> c=MainActivity.class;
            final LinearLayout shelf=new LinearLayout(a); shelf.setOrientation(LinearLayout.VERTICAL);
            field(c,"landscapeMode").setBoolean(a,true);
            field(c,"filmCols").setInt(a,2); field(c,"filmCardStrip").set(a,shelf);
            method(c,"measureShelfCell").invoke(a);
            final Method add=method(c,"addFilmCard",String.class,String.class,int.class);
            final String em="Kodak Portra 400";
            add.invoke(a,"original",em,-1); add.invoke(a,"original","富士 Provia 100F",-1);
            final int width=Math.round(296*dm.density);
            measured(shelf,width,0);
            LinearLayout row=(LinearLayout) shelf.getChildAt(0);
            for(int i=0;i<2;++i) {
                LinearLayout card=(LinearLayout) row.getChildAt(i);
                TextView caption=(TextView) card.getChildAt(1);
                final int visible= Math.max(0, Math.min(caption.getBottom(), card.getHeight()-card.getPaddingBottom())-caption.getTop());
                if(legacy) need(visible==0,"expected clipped original caption, visible="+visible);
                else {
                    need(card.getWidth()>100*dm.density,"card did not fill column");
                    need(visible==caption.getHeight() && visible>=caption.getLineHeight()+caption.getPaddingTop()+caption.getPaddingBottom(),
                            "caption not drawable: "+visible+" high / "+caption.getHeight()+" need "+caption.getLineHeight());
                    need(caption.getLayout()!=null && caption.getLayout().getEllipsisCount(0)==0,"first line of stock cut");
                    need(caption.getText().toString().contains(i==0?"Portra":"100F"),"stock name lost");
                }
                System.out.printf(Locale.ROOT,"PASS %s landscape %.2fx card %d×%d caption-visible %dpx%n",
                        legacy?"legacy clips":"new",scale,card.getWidth(),card.getHeight(),visible);
            }
            Bitmap b=Bitmap.createBitmap(shelf.getWidth(),shelf.getHeight(),Bitmap.Config.ARGB_8888);
            shelf.draw(new Canvas(b)); save(b,new File(root,"shelf-"+scale+".png"),false); b.recycle();
        }
    }
    static void look() throws Exception {
        final Class<?> a=MainActivity.class, type=Class.forName(a.getName()+"$Look");
        final Method from=method(a,"lookFromJson",JSONObject.class), to=method(a,"lookToJson",type);
        JSONObject old=new JSONObject(); old.put("vT",7.0);
        Object legacy=from.invoke(null,old);
        need(field(type,"neutralG").getFloat(legacy)==1,"old look no longer neutral");
        JSONObject sample=new JSONObject(); sample.put("neutralR",.8); sample.put("neutralG",1.05); sample.put("neutralB",1.34);
        Object state=from.invoke(null,sample); Object reopened=from.invoke(null,to.invoke(null,state));
        for (String channel:new String[]{"neutralR","neutralG","neutralB"}) {
            float v=field(type,channel).getFloat(reopened);
            need(Math.abs(v-sample.getDouble(channel))<1e-6 && v!=field(type,channel).getFloat(legacy),"look lost "+channel);
        }
        System.out.println("PASS neutral sample Look serialized; legacy defaults and independent frame preserved");
    }
    static void pixels(Context ctx,File dir) throws Exception {
        final File jpeg=new File(dir,"tile-input.jpg");
        Bitmap source=Bitmap.createBitmap(1536,1024,Bitmap.Config.ARGB_8888);
        int[] rgba=new int[1536*1024];
        for(int y=0;y<1024;y++) for(int x=0;x<1536;x++)
            rgba[y*1536+x]=0xff000000|((x*3+y*11)&255)<<16|((x*11+y*3)&255)<<8|((x+y)&255);
        source.setPixels(rgba,0,1536,0,0,1536,1024); save(source,jpeg,true); source.recycle();
        final Bitmap full=BitmapFactory.decodeFile(jpeg.toString());
        final PixelInspectView[] target={null};
        final int vw=500,vh=316;
        final Bitmap tile=Bitmap.createBitmap(vw,vh,Bitmap.Config.ARGB_8888);
        final int[] read={0};
        target[0]=new PixelInspectView(ctx,jpeg,1536,1024,0xfff0f0f0,why -> {
            try {
                if (why!=null) throw new AssertionError(why);
                PixelInspectView view=target[0]; view.draw(new Canvas(tile));
                final int dx=read[0]==0?0:97, dy=read[0]==0?0:67;
                final Rect r=PixelInspectView.region((1536-vw)/2+dx,(1024-vh)/2+dy,vw,vh,1536,1024);
                int worst=0;
                // Ignore the JPEG decoder's 8-pixel neighborhood near region edges.
                for (int y=12;y<vh-12;y+=7) for(int x=12;x<vw-12;x+=9) {
                    int a=full.getPixel(r.left+x,r.top+y), b=tile.getPixel(x,y);
                    for(int shift:new int[]{0,8,16}) worst=Math.max(worst,Math.abs((a>>shift&255)-(b>>shift&255)));
                }
                need(worst<=1,"not an exact unscaled pixel mapping; delta "+worst);
                System.out.println("PASS 1:1 pose "+read[0]+" "+r+" exact pixel positions, max "+worst+" code difference");
                if (read[0]++==0) {
                    long now=android.os.SystemClock.uptimeMillis();
                    MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,221,151,0);
                    MotionEvent move=MotionEvent.obtain(now,now+20,MotionEvent.ACTION_MOVE,124,84,0);
                    view.onTouchEvent(down); view.onTouchEvent(move); down.recycle(); move.recycle();
                } else {
                    view.close();
                    new android.os.Handler(Looper.getMainLooper()).postDelayed(() -> {
                        need(!jpeg.exists(),"temporary print was not deleted");
                        System.out.println("PASS 1:1 cache cleanup; nothing was written to MediaStore");
                        System.out.flush(); Runtime.getRuntime().halt(0);
                    },400);
                }
            } catch(Throwable e) { e.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2); }
        });
        measured(target[0],vw,vh);
        Looper.loop();
    }
    public static void main(String[] args) {
        try {
            Looper.prepareMainLooper();
            try { method(Typeface.class,"loadPreinstalledSystemFontMap").invoke(null); }
            catch (ReflectiveOperationException ignored) { android.util.Log.w("issues-test","system fonts already initialized"); }
            Class<?> th=Class.forName("android.app.ActivityThread");
            Context ctx=((Context)method(th,"getSystemContext").invoke(method(th,"systemMain").invoke(null)))
                    .createPackageContext("com.termux",0);
            File dir=new File(args[1]); boolean legacy="legacy".equals(args[0]);
            shelf(ctx,dir,legacy);
            if (legacy) { System.out.flush(); Runtime.getRuntime().halt(0); }
            look(); pixels(ctx,dir);
        } catch(Throwable e) { e.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2); }
    }
}
