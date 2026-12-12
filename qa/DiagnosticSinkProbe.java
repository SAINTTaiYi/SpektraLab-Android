// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Uses the actual APK/DEX. All HTTP is intercepted in-process before app code runs. */
public final class DiagnosticSinkProbe {
    private static final BlockingQueue<Request> seen = new LinkedBlockingQueue<>();
    private static final CountDownLatch unblockOld = new CountDownLatch(1);
    private static final CountDownLatch unblockDisk = new CountDownLatch(1);
    private static final CountDownLatch entersDisk = new CountDownLatch(1);
    private static final AtomicInteger dialPosts = new AtomicInteger();
    private static final AtomicInteger disconnects = new AtomicInteger();
    private static final AtomicInteger uiConnections = new AtomicInteger();
    private static final String LAST_REF="SL-000101-7788";
    private static final class Request {
        final String tag, body, ref;
        final boolean ui;
        Request(String tag, String body, String ref) {
            this.tag=tag; this.body=body; this.ref=ref;
            this.ui=Looper.myLooper()==Looper.getMainLooper();
        }
    }
    private static final class TestContext extends ContextWrapper {
        final File dir;
        volatile boolean holdDisk;
        TestContext(File dir) { super(null); this.dir=dir; }
        @Override public Context getApplicationContext() { return this; }
        @Override public File getFilesDir() {
            need(Looper.myLooper()!=Looper.getMainLooper(),"UI entered pending-file I/O");
            if (holdDisk) {
                entersDisk.countDown();
                await(unblockDisk,"retry-slot writer never released");
            }
            return dir;
        }
    }

    private static void need(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private static void await(CountDownLatch latch, String why) {
        try { need(latch.await(6,TimeUnit.SECONDS),why); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
    private static void mock() {
        URL.setURLStreamHandlerFactory(proto -> {
            if (!"http".equals(proto) && !"https".equals(proto)) return null;
            return new URLStreamHandler() {
                @Override protected URLConnection openConnection(URL url) {
                    if (Looper.myLooper()==Looper.getMainLooper()) uiConnections.incrementAndGet();
                    return new HttpURLConnection(url) {
                        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
                        @Override public void connect() { }
                        @Override public void disconnect() { disconnects.incrementAndGet(); }
                        @Override public boolean usingProxy() { return false; }
                        @Override public OutputStream getOutputStream() { return output; }
                        @Override public int getResponseCode() throws IOException {
                            String tag=url.getQuery().split("&")[0].substring(4);
                            String body=new String(output.toByteArray(),StandardCharsets.UTF_8);
                            Request hit=new Request(tag,body,getRequestProperty("x-ref"));
                            need("POST".equals(getRequestMethod()) && "text/plain".equals(getRequestProperty("Content-Type")),"changed upload contract");
                            seen.add(hit);
                            if (tag.equals("dial-sound")) dialPosts.incrementAndGet();
                            if (body.contains("UI_WAIT_700")) {
                                try { Thread.sleep(700); } catch(InterruptedException e) { throw new IOException(e); }
                            }
                            if (body.contains("OLD_BLOCKED")) await(unblockOld,"mock old transport not released");
                            if (body.contains("NEW_FAILURE")) return HTTP_UNAVAILABLE;
                            if (body.contains("BROKEN_CONNECTION")) throw new IOException("mock entered response and aborted");
                            return HTTP_OK;
                        }
                    };
                }
            };
        });
    }
    private static Request request(String tag) throws Exception {
        Request got=seen.poll(6,TimeUnit.SECONDS);
        need(got!=null && got.tag.equals(tag),"expected " + tag + ", got " + (got==null?"nothing":got.tag));
        return got;
    }
    private static void baseline() throws Exception {
        long start=System.nanoTime();
        need(DebugSink.report("dial-sound","legacy gesture\n","UI_WAIT_700"),"legacy path must enter HTTP");
        long ms=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
        need(ms>=690 && request("dial-sound").ui && uiConnections.get()==1,"baseline did not block UI thread");
        System.out.printf(java.util.Locale.US,"REPRO 915 main Looper waits %d ms in a 700 ms diagnostic HTTP response%n",ms);
    }
    private static void candidate(File dir) throws Exception {
        need(!DebugSink.report("dial-sound","old direct call\n","UI_WAIT_700"),"main-thread report must not return success");
        need(!DebugSink.send("rotate","UI_WAIT_700"),"main-thread send must not return success");
        need(seen.isEmpty() && uiConnections.get()==0,"synchronous request reached UI transport");
        System.out.println("PASS synchronous send/report on UI do not touch HTTP");

        final File slot=new File(dir,"sink-pending.txt");
        final JSONObject old=new JSONObject(); old.put("g","retry-test"); old.put("r",LAST_REF); old.put("b","OLD_BLOCKED");
        Files.write(slot.toPath(),(old+"\n").getBytes(StandardCharsets.UTF_8));
        final TestContext ctx=new TestContext(dir);
        DebugSink.init(ctx); DebugSink.init(ctx); // once per process even across Activity recreation
        final Request retry=request("retry-test");
        need(!retry.ui && retry.ref.equals(LAST_REF) && retry.body.equals("OLD_BLOCKED"),"retry worker/ref");
        need(unblockOld.getCount()==1,"old request should still be blocked");

        DebugSink.text("dial-sound","first detent click kept locally");
        DebugSink.enqueueReport("error","qa-error\n","details from before the next touch");
        DebugSink.text("rotate","marker added after enqueue");
        for(int i=1;i<=10;++i)DebugSink.enqueueReport("burst","case "+i+"\n",null);
        need(seen.isEmpty() && uiConnections.get()==0 && DebugSink.ring().contains("background report queue full"),"bounded queue did not shed excess offline work");

        // New failure arrives while yesterday's request is still waiting. Stall
        // the stash, after it has acquired the disk lock, to prove ring progress.
        ctx.holdDisk=true;
        final FutureTask<Boolean> failure=new FutureTask<>(() -> DebugSink.send("worker-fail","NEW_FAILURE"));
        new Thread(failure,"qa-worker-failure").start();
        need(!request("worker-fail").ui,"worker error used UI transport");
        await(entersDisk,"test did not enter disk-only slot lock");
        long start=System.nanoTime();
        DebugSink.text("qa","ring updated while stash is blocked");
        need(DebugSink.ring().contains("ring updated while stash is blocked") && unblockDisk.getCount()==1,"ring should not wait for disk");
        long ms=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
        ctx.holdDisk=false; unblockDisk.countDown();
        need(!failure.get(6,TimeUnit.SECONDS),"failed HTTP must report failure");
        unblockOld.countDown();

        final Request error=request("error");
        need(!error.ui && DebugSink.REF.equals(error.ref),"wrong error ref/thread");
        need(error.body.contains("first detent click kept locally") && error.body.contains("details from before the next touch")
                && !error.body.contains("marker added after enqueue"),"queued report lost its event-time ring");
        for(int i=1;i<=7;++i)need(request("burst").body.startsWith("case "+i+"\n"),"queue dropped work that fit or reordered it");
        need(seen.isEmpty(),"queue did not stop at the bound");
        final JSONObject latest=new JSONObject(new String(Files.readAllBytes(slot.toPath()),StandardCharsets.UTF_8));
        need("NEW_FAILURE".equals(latest.getString("b")) && DebugSink.REF.equals(latest.getString("r")),"successful stale retry deleted/changed newer failure");
        need(!new File(dir,"sink-pending.txt.new").exists(),"atomic retry-slot temp leaked");
        System.out.printf(java.util.Locale.US,"PASS bounded background reports, event-time ring, and ring access in %d ms while retry-slot I/O is blocked%n",ms);
        System.out.println("PASS original retry ref and newest unsent report preserved across overlapping success/failure");

        final FutureTask<Boolean> manual=new FutureTask<>(() -> DebugSink.report("steps","user-report\n","manual check"));
        new Thread(manual,"qa-explicit-report").start();
        need(!request("steps").ui && manual.get(6,TimeUnit.SECONDS),"manual report must return real success");
        final int before=disconnects.get();
        final FutureTask<Boolean> broken=new FutureTask<>(() -> DebugSink.send("worker-broken","BROKEN_CONNECTION"));
        new Thread(broken,"qa-worker-broken").start();
        need(!request("worker-broken").ui && !broken.get(6,TimeUnit.SECONDS) && disconnects.get()==before+1,
                "failed transport must close connection and report failure");
        need(uiConnections.get()==0 && dialPosts.get()==0,"gesture reached HTTP");
        System.out.println("PASS explicit diagnostic status unchanged; all HTTP off UI, zero real network requests");
    }
    public static void main(String[] args) {
        try {
            Looper.prepareMainLooper(); mock();
            if ("before".equals(args[0])) baseline(); else candidate(new File(args[1]));
            System.out.flush(); Runtime.getRuntime().halt(0);
        } catch (Throwable t) {
            unblockDisk.countDown(); unblockOld.countDown();
            t.printStackTrace(); System.err.flush(); Runtime.getRuntime().halt(2);
        }
    }
}
