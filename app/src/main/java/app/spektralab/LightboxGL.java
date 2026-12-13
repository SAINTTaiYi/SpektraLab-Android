/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The physical light table: a four-pass linear HDR GLES2 pipeline that draws
 * the bare emulsion lying on an opal acrylic diffuser.
 *
 * <p>Pass 1 evaluates the scene radiance — Planckian backlight, frosted
 * diffuser with a Cook-Torrance GGX studio reflection, the contact shadow of
 * the sheet, Beer-Lambert transmission of the photograph through silver-halide
 * density, a low-frequency acetate micro-curl normal and the light-piped
 * 1 px cut edge. Passes 2 and 3 are a separable half-resolution highlight
 * bloom / veiling glare. Pass 4 composites, runs the true optical loupe
 * (spherical refraction, lateral colour fringing, barrel, catch light) and
 * tone-maps with an AgX-style filmic curve plus triangular dither.
 *
 * <p>Radiance is carried in RGBM so the whole pipeline works on GLES2 without
 * float colour attachments. The view is a {@link TextureView} driven by a
 * dedicated EGL thread, so it takes part in the page alpha/slide animations
 * exactly like any other view and the loupe chrome can be painted on top of
 * it by the ordinary canvas overlay.
 *
 * <p><b>Nothing here touches the strip or the contact sheet.</b> The caller
 * shows this view only for the 精检 page; every other page keeps the canvas
 * scene.
 */
final class LightboxGL extends FrameLayout implements TextureView.SurfaceTextureListener {

    interface FirstFrame { void onFirstFrame(); }

    private static final String TAG = "lightbox-gl";

    private final TextureView view;
    private final Engine engine = new Engine();
    private FirstFrame firstFrame;
    private Painter painter;

    private volatile boolean active;
    private volatile boolean live;
    /**
     * **Has the first frame actually been shown?**
     *
     * <p>`live` goes true on the GL thread the moment `eglSwapBuffers` returns;
     * the view is still transparent at that instant (see `setActive`). `Stage`
     * must keep drawing the canvas until the reveal has happened on the UI
     * thread, or the page goes blank for a frame.
     */
    private volatile boolean revealed;
    private volatile boolean failed;

    LightboxGL(Context c, Archive A) {
        super(c);
        engine.ctx = c == null ? null
                : (c.getApplicationContext() == null ? c : c.getApplicationContext());
        view = new TextureView(c);
        view.setOpaque(true);
        view.setSurfaceTextureListener(this);
        addView(view, new FrameLayout.LayoutParams(-1, -1));
        setVisibility(GONE);
    }

    /** Called once, on the UI thread, the first time the pipeline really drew. */
    void setFirstFrame(FirstFrame cb) { firstFrame = cb; }

    /**
     * Is the GL pipeline the thing drawing the page right now?
     *
     * <p>**Not merely 「did it ever draw」.** `Stage` skips its own canvas copy
     * while this answers true, so the flag has to follow the view: hiding it
     * (a mode switch, the way out) has to hand the page back to the canvas
     * immediately, or the fade-out runs over an empty stage.
     */
    boolean isLive() { return active && live && revealed && !failed; }

    /** Trail marks: which side of a surface lifecycle the process died on. */
    private void mark(String step) {
        DebugSink.text(TAG, step);
        // **Written, not queued.** `mark` throttles and posts; a process that
        // dies inside the driver never runs the post, which is how eight of
        // these reports arrived with the trail stopping one step *before* the
        // interesting one. These are five calls per session, so the cost of a
        // synchronous write is nothing.
        CrashTrail.markNow(getContext(), "gl:" + step);
    }

    // ── state pushed from the light table (UI thread) ─────────────────────

    void setPhoto(Bitmap b) {
        if (b != null) {
            // **`GLUtils.texImage2D` needs software pixels.** A hardware bitmap
            // has none and a recycled one points at freed memory; either way
            // the call reaches the driver with a bad pointer. A picture that
            // cannot be uploaded is simply not uploaded -- the canvas keeps
            // drawing the frame while the GL view has nothing new to show.
            // **Only a plain ARGB_8888 goes to the driver.** `GLUtils.texImage2D`
            // hands the bitmap's native pixel pointer straight to `glTexImage2D`;
            // a HARDWARE bitmap has no such pointer, and a `null` config (which
            // some providers do return) is not the same as a soft one. Copy
            // anything that is not exactly what the upload wants.
            final boolean plain = !b.isRecycled()
                    && b.getConfig() == Bitmap.Config.ARGB_8888;
            if (!plain) {
                b = b.isRecycled() ? null : b.copy(Bitmap.Config.ARGB_8888, false);
            }
        }
        engine.setPhoto(b);
    }

    void setOptical(float level, int kelvin, boolean neg, boolean dark) {
        engine.setOptical(level, kelvin, neg, dark);
    }

    void setTweaks(float spec, float bloom, float curl) {
        engine.setTweaks(spec, bloom, curl);
    }

    void setLoupe(boolean on, float cx, float cy, float radiusPx, float mag) {
        engine.setLoupe(on, cx, cy, radiusPx, mag);
    }

    /** Frame rect in view pixels, y down. */
    void setFilmRect(float l, float t, float r, float b) {
        engine.setFilmRect(l, t, r, b);
    }

    void setTilt(float x, float y, boolean held) { engine.setTilt(x, y, held); }

    /** Probe only: the eased reflection tilt the GL thread is using. */
    float[] tiltForProbe() { return engine.tiltForProbe(); }

    void setActive(boolean on) {
        active = on;
        if (on) {
            // **Visible, but transparent, until there is a frame to show.** A
            // TextureView that hwui composites before its producer has drawn
            // anything is the other half of this crash family: the surface
            // exists, the buffer is empty, and several drivers fault on the
            // first composite (SL-261212-54EE ends at `gl:first-frame`, one
            // swap after the surface appears). With alpha 0 the view is
            // skipped entirely; `Stage` keeps drawing the canvas underneath;
            // the reveal happens in the first-frame post below.
            revealed = false;
            setAlpha(0f);
            setVisibility(VISIBLE);
            view.setVisibility(VISIBLE);
        } else {
            revealed = false;
            setAlpha(0f);
            setVisibility(GONE);
        }
        if (painter != null) painter.wake();
        mark(on ? "active" : "inactive");
    }

    void pause() {
        active = false;
        if (painter != null) painter.wake();
    }

    void resume() {
        if (painter != null) painter.wake();
    }

    // ── TextureView.SurfaceTextureListener ────────────────────────────────

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        // One surface, one producer thread. If a previous painter is still
        // inside the driver, start nothing: two EGL window surfaces over one
        // buffer queue is how a random SIGSEGV inside libGLES_mali happens.
        if (failed) { mark("available-skipped"); return; }
        if (painter != null) { failed = true; mark("available-busy"); return; }
        engine.markDetached();
        painter = new Painter(st, w, h);
        painter.start();
        mark("available " + w + "x" + h);
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        if (painter != null) painter.resize(w, h);
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        // `true` releases the SurfaceTexture right here. That is only safe once
        // the EGL thread has left the driver: releasing it under a live window
        // surface is a SIGSEGV inside the GL driver (SL-261212-8838, three
        // Mali-G720 reports at one PC). If the thread will not stop, keep the
        // surface alive and let the painter release it on its way out.
        final boolean gone = stopPainter();
        if (!gone) { mark("surface-kept"); return false; }
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        stopPainter();
        super.onDetachedFromWindow();
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }

    /** @return true when the painter thread has really left the driver. */
    private boolean stopPainter() {
        final Painter p = painter;
        painter = null;
        live = false;
        revealed = false;
        if (p == null) return true;
        p.shutdown();
        p.quiesce(250);
        try {
            p.join(1500);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        if (p.isAlive()) {
            // **Leak the surface rather than release it under the framework.**
            // Returning false keeps it out of TextureView's hands, and a
            // SurfaceTexture released from the render thread while hwui still
            // holds a compositor reference is the SIGSEGV this class already
            // records (SL-261212-8838, three Mali-G720 reports at one PC).
            // One leaked surface per stuck painter dies with the process.
            failed = true;
            mark("stop-timeout");
            return false;
        }
        mark("stopped");
        return true;
    }

    // ── the EGL render thread ─────────────────────────────────────────────

    private final class Painter extends Thread {

        private final SurfaceTexture st;
        private volatile int w, h;
        private volatile boolean run = true;
        /** Held for exactly one frame, so a stop can wait out the driver call. */
        private final ReentrantLock frameLock = new ReentrantLock();
        // Nothing is released from this thread; see `stopPainter`. 

        private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        private EGLSurface surf = EGL14.EGL_NO_SURFACE;

        Painter(SurfaceTexture surface, int width, int height) {
            super("lightbox-gl");
            setPriority(Thread.NORM_PRIORITY);
            st = surface;
            w = width;
            h = height;
        }

        void resize(int width, int height) { w = width; h = height; }

        void wake() { synchronized (this) { notifyAll(); } }

        void shutdown() { run = false; wake(); }

        /** Let the frame that is inside the driver finish, bounded. */
        void quiesce(long ms) {
            try {
                if (frameLock.tryLock(ms, TimeUnit.MILLISECONDS)) frameLock.unlock();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }

        @Override public void run() {
            // **This thread had no stack for its own SIGSEGVs.** `sigaltstack`
            // is per-thread; the handler installed at startup covers the main
            // thread only, so every `lightbox-gl` crash arrived as
            // 「reason=2 status=11」 with nothing under it. Arming it here is
            // what turns the next report into a backtrace.
            app.spektralab.engine.SpektraLabEngine.armCrashStack();
            if (!setup()) {
                DebugSink.text(TAG, "egl setup failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
                failed = true;
                teardown();
                return;
            }
            engine.attach();
            if (!engine.ready) {
                DebugSink.text(TAG, "shader/program init failed");
                failed = true;
                teardown();
                return;
            }
            int failures = 0;
            while (run) {
                try {
                    final int tw = w, th = h;
                    if (tw <= 0 || th <= 0) {
                        idle(6);
                        continue;
                    }
                    if (tw != engine.surfaceW || th != engine.surfaceH) engine.resize(tw, th);
                    if (active && !engine.usable()) {
                        // **A target the driver refused is not a frame.** Swapping
                        // it would mark `live` and reveal a black TextureView over
                        // the canvas; stand the pipeline down instead and let the
                        // canvas keep the page.
                        failed = true;
                        mark("targets-unusable");
                        break;
                    }
                    if (active) {
                        frameLock.lock();
                        try {
                            engine.draw();
                            if (!EGL14.eglSwapBuffers(dpy, surf)) {
                                if (++failures > 3) {
                                    DebugSink.text(TAG, "swap failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
                                    failed = true;
                                    break;
                                }
                            } else {
                                failures = 0;
                                if (!live) {
                                    final int err = GLES20.glGetError();
                                    if (err != GLES20.GL_NO_ERROR) {
                                        DebugSink.text(TAG, "first frame gl error 0x" + Integer.toHexString(err));
                                    }
                                    live = true;
                                    mark("first-frame " + engine.surfaceW + "x" + engine.surfaceH);
                                    final FirstFrame cb = firstFrame;
                                    // **The reveal, on the UI thread, after the
                                    // swap that produced the picture.** No
                                    // animation: an alpha fade on an opaque
                                    // TextureView asks hwui for a layer, which
                                    // is the thing this is trying to avoid.
                                    post(() -> {
                                        revealed = true;
                                        setAlpha(1f);
                                        if (cb != null) cb.onFirstFrame();
                                    });
                                }
                            }
                        } finally {
                            frameLock.unlock();
                        }
                    } else {
                        idle(10);
                    }
                } catch (Throwable t) {
                    DebugSink.text(TAG, "render: " + t);
                    failed = true;
                    break;
                }
            }
            engine.detach();
            teardown();
        }

        private void idle(int ms) {
            try {
                synchronized (this) { wait(ms); }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }

        private boolean setup() {
            try {
                dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                if (dpy == EGL14.EGL_NO_DISPLAY) return false;
                final int[] ver = new int[2];
                if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) return false;
                final int[] cfgAttrs = {
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                        EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                        EGL14.EGL_NONE};
                final EGLConfig[] cfg = new EGLConfig[1];
                final int[] n = new int[1];
                if (!EGL14.eglChooseConfig(dpy, cfgAttrs, 0, cfg, 0, 1, n, 0) || n[0] <= 0) return false;
                final int[] ctxAttrs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
                ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, ctxAttrs, 0);
                if (ctx == EGL14.EGL_NO_CONTEXT) return false;
                final int[] surfAttrs = {EGL14.EGL_NONE};
                surf = EGL14.eglCreateWindowSurface(dpy, cfg[0], st, surfAttrs, 0);
                if (surf == EGL14.EGL_NO_SURFACE) return false;
                return EGL14.eglMakeCurrent(dpy, surf, surf, ctx);
            } catch (Throwable t) {
                DebugSink.text(TAG, "egl: " + t);
                return false;
            }
        }

        private void teardown() {
            try {
                if (dpy != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
                    if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
                    EGL14.eglTerminate(dpy);
                }
            } catch (Throwable t) {
                // A dead EGL driver has nothing left to release; record why.
                DebugSink.text(TAG, "teardown: " + t);
            }
            dpy = EGL14.EGL_NO_DISPLAY;
            surf = EGL14.EGL_NO_SURFACE;
            ctx = EGL14.EGL_NO_CONTEXT;
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // Shaders — ported 1:1 from the WebGL prototype
    // ══════════════════════════════════════════════════════════════════════

    private static String j(String... ls) {
        final StringBuilder b = new StringBuilder();
        for (int i = 0; i < ls.length; ++i) {
            if (i > 0) b.append('\n');
            b.append(ls[i]);
        }
        return b.toString();
    }

    static final String VS_QUAD = j(
            "attribute vec2 aPos;",
            "varying vec2 vUv;",
            "void main() {",
            "  vUv = aPos * 0.5 + 0.5;",
            "  gl_Position = vec4(aPos, 0.0, 1.0);",
            "}");

    static final String RGBM = j(
            "const float HDR_RANGE = 6.0;",
            "vec4 encodeRGBM(vec3 c) {",
            "  vec3 rgb = max(c, vec3(0.0)) / HDR_RANGE;",
            "  float m = clamp(max(max(rgb.r, rgb.g), max(rgb.b, 1e-5)), 0.0, 1.0);",
            "  m = ceil(m * 255.0) / 255.0;",
            "  return vec4(rgb / max(m, 1e-5), m);",
            "}",
            "vec3 decodeRGBM(vec4 rgbm) {",
            "  return rgbm.rgb * (rgbm.a * HDR_RANGE);",
            "}");

    static final String FS_PASS1 = j(
            "#ifdef GL_FRAGMENT_PRECISION_HIGH",
            "precision highp float;",
            "#else",
            "precision mediump float;",
            "#endif",
            "varying vec2 vUv;",
            "uniform sampler2D uPhoto;",
            "uniform vec2 uRes;",
            "uniform vec4 uFilmRect;",
            "uniform float uImgAspect;",
            "uniform float uLamp;",
            "uniform float uKelvin;",
            "uniform float uAmbient;",
            "uniform float uIsNeg;",
            "uniform vec2 uTilt;",
            "uniform float uSpecScale;",
            "uniform float uCurlScale;",
            RGBM,
            "float hash21(vec2 p) {",
            "  p = fract(p * vec2(123.34, 456.21));",
            "  p += dot(p, p + 45.32);",
            "  return fract(p.x * p.y);",
            "}",
            "float vnoise(vec2 p) {",
            "  vec2 i = floor(p);",
            "  vec2 f = fract(p);",
            "  vec2 u = f * f * (3.0 - 2.0 * f);",
            "  float a = hash21(i);",
            "  float b = hash21(i + vec2(1.0, 0.0));",
            "  float c = hash21(i + vec2(0.0, 1.0));",
            "  float d = hash21(i + vec2(1.0, 1.0));",
            "  return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);",
            "}",
            "vec3 kelvinToLinear(float k) {",
            "  float t = clamp((k - 2800.0) / 3700.0, 0.0, 1.0);",
            "  vec3 warm = vec3(1.00, 0.56, 0.24);",
            "  vec3 d50  = vec3(1.00, 0.96, 0.90);",
            "  vec3 d65  = vec3(0.88, 0.94, 1.00);",
            "  return (t < 0.595) ? mix(warm, d50, t / 0.595) : mix(d50, d65, (t - 0.595) / 0.405);",
            "}",
            "float D_GGX(float NdotH, float alpha) {",
            "  float a2 = alpha * alpha;",
            "  float denom = NdotH * NdotH * (a2 - 1.0) + 1.0;",
            "  return a2 / (3.14159265 * denom * denom + 1e-5);",
            "}",
            "float G_SchlickGGX(float NdotV, float alpha) {",
            "  float k = (alpha + 1.0) * (alpha + 1.0) * 0.125;",
            "  return NdotV / (NdotV * (1.0 - k) + k + 1e-5);",
            "}",
            "vec3 F_Schlick(float cosTheta, vec3 F0) {",
            "  return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);",
            "}",
            "vec3 evalGGXStudio(vec3 N, vec3 V, float roughness, float F0val, float amb) {",
            "  float alpha = roughness * roughness;",
            "  vec3 Ldir = normalize(vec3(0.28 + uTilt.x * 0.55, 0.34 + uTilt.y * 0.50, 1.15));",
            "  vec3 H = normalize(V + Ldir);",
            "  float NdotL = max(dot(N, Ldir), 0.0);",
            "  float NdotV = max(dot(N, V), 0.001);",
            "  float NdotH = max(dot(N, H), 0.0);",
            "  float HdotV = max(dot(H, V), 0.0);",
            "  float D = D_GGX(NdotH, alpha);",
            "  float G = G_SchlickGGX(NdotV, alpha) * G_SchlickGGX(NdotL, alpha);",
            "  vec3 F = F_Schlick(HdotV, vec3(F0val));",
            "  vec3 spec = (D * G * F) / (4.0 * NdotV * NdotL + 0.001);",
            "  vec3 L2 = normalize(vec3(-0.35 + uTilt.x * 0.35, -0.25 + uTilt.y * 0.35, 1.0));",
            "  vec3 H2 = normalize(V + L2);",
            "  float D2 = D_GGX(max(dot(N, H2), 0.0), min(0.9, alpha * 1.8));",
            "  vec3 envTint = mix(vec3(0.75, 0.82, 0.92), vec3(0.98, 0.99, 1.0), amb);",
            "  return (spec * NdotL * 0.42 + vec3(D2 * F0val * 0.08)) * envTint * amb * uSpecScale;",
            "}",
            "void main() {",
            "  vec2 uv = vUv;",
            "  float aspect = uRes.x / max(uRes.y, 1.0);",
            "  vec3 kColor = kelvinToLinear(uKelvin);",
            "  float lampHDR = pow(uLamp, 1.25) * 2.55;",
            "  vec3 V = normalize(vec3((uv - 0.5) * vec2(aspect, 1.0) * 0.35, 1.0));",
            "  vec2 centered = (uv - 0.5) * vec2(1.0, 1.0);",
            "  float edgeFalloff = 1.0 - 0.065 * dot(centered * 1.45, centered * 1.45);",
            "  vec2 grainUv = uv * uRes * 0.42;",
            "  float gnX = vnoise(grainUv) - 0.5;",
            "  float gnY = vnoise(grainUv + vec2(17.3, 9.1)) - 0.5;",
            "  vec3 N_opal = normalize(vec3(gnX * 0.055, gnY * 0.055, 1.0));",
            "  vec3 opalAlbedo = mix(vec3(0.022, 0.025, 0.030), vec3(0.46, 0.48, 0.51), uAmbient);",
            "  vec3 opalSpec = evalGGXStudio(N_opal, V, 0.44, 0.04, uAmbient);",
            "  vec3 opalRadiance = opalAlbedo * (0.65 + 0.35 * uAmbient) + kColor * lampHDR * edgeFalloff + opalSpec;",
            "  vec2 rectCenter = 0.5 * (uFilmRect.xy + uFilmRect.zw);",
            "  vec2 rectHalf   = 0.5 * (uFilmRect.zw - uFilmRect.xy);",
            "  vec2 dBox = abs(uv - rectCenter) - rectHalf;",
            "  float outsideDist = length(max(dBox, 0.0));",
            "  float insideDist  = min(max(dBox.x, dBox.y), 0.0);",
            "  float sdf = outsideDist + insideDist;",
            "  float pxSize = 1.0 / max(uRes.x, 1.0);",
            "  float contactAO = 1.0 - 0.38 * exp(-max(sdf, 0.0) / (pxSize * 3.8));",
            "  opalRadiance *= mix(1.0, contactAO, step(0.0, sdf));",
            "  if (sdf <= 0.0) {",
            "    vec2 fUv = (uv - uFilmRect.xy) / max(uFilmRect.zw - uFilmRect.xy, vec2(1e-4));",
            "    float boxAspect = ((uFilmRect.z - uFilmRect.x) * uRes.x)",
            "                    / max((uFilmRect.w - uFilmRect.y) * uRes.y, 1e-4);",
            "    if (uImgAspect > boxAspect) {",
            "      fUv.x = 0.5 + (fUv.x - 0.5) * (boxAspect / uImgAspect);",
            "    } else {",
            "      fUv.y = 0.5 + (fUv.y - 0.5) * (uImgAspect / boxAspect);",
            "    }",
            "    vec3 srgb = texture2D(uPhoto, vec2(fUv.x, 1.0 - fUv.y)).rgb;",
            "    vec3 linT = pow(max(srgb, vec3(0.0008)), vec3(2.2));",
            "    vec3 D_pos = -log(max(linT, vec3(0.0008))) / log(10.0);",
            "    vec3 D_scaled = mix(vec3(0.06), vec3(3.15), clamp(D_pos / 3.1, 0.0, 1.0));",
            "    vec3 invLin = pow(max(vec3(1.0) - srgb, vec3(0.0008)), vec3(2.2));",
            "    vec3 D_neg = -log(max(invLin, vec3(0.0008))) / log(10.0);",
            "    vec3 D_c41 = vec3(0.12, 0.48, 0.88) + mix(vec3(0.05), vec3(2.35), clamp(D_neg / 3.1, 0.0, 1.0));",
            "    vec3 D_final = mix(D_scaled, D_c41, uIsNeg);",
            "    vec3 transmittance = pow(vec3(10.0), -D_final);",
            "    vec3 L_trans = (kColor * lampHDR * edgeFalloff) * transmittance;",
            "    float luma = dot(linT, vec3(0.2126, 0.7152, 0.0722));",
            "    vec3 emulsionBase = mix(vec3(0.003, 0.0035, 0.004), vec3(0.012, 0.013, 0.014), uAmbient);",
            "    vec3 frontRelief = mix(linT, vec3(luma), 0.45) * 0.042 * uAmbient * (1.0 - 0.55 * uLamp);",
            "    vec2 curlUv = fUv * vec2(2.4, 1.9);",
            "    float eps = 0.04;",
            "    float h0 = vnoise(curlUv) + 0.4 * vnoise(curlUv * 2.1 + 3.7);",
            "    float hx = vnoise(curlUv + vec2(eps, 0.0)) + 0.4 * vnoise((curlUv + vec2(eps, 0.0)) * 2.1 + 3.7);",
            "    float hy = vnoise(curlUv + vec2(0.0, eps)) + 0.4 * vnoise((curlUv + vec2(0.0, eps)) * 2.1 + 3.7);",
            "    vec2 curlGrad = vec2(hx - h0, hy - h0) / eps;",
            "    vec3 N_film = normalize(vec3(-curlGrad * 0.055 * uCurlScale, 1.0));",
            "    vec3 filmSpec = evalGGXStudio(N_film, V, 0.125, 0.045, uAmbient);",
            "    float edgePipe = smoothstep(-pxSize * 2.4, 0.0, sdf) * uLamp * 0.48;",
            "    vec3 filmRadiance = emulsionBase + frontRelief + L_trans + filmSpec + kColor * edgePipe;",
            "    float aa = smoothstep(-pxSize * 1.2, 0.0, sdf);",
            "    vec3 finalRad = mix(filmRadiance, opalRadiance, aa);",
            "    gl_FragColor = encodeRGBM(finalRad);",
            "  } else {",
            "    gl_FragColor = encodeRGBM(opalRadiance);",
            "  }",
            "}");

    static final String FS_BLUR = j(
            "#ifdef GL_FRAGMENT_PRECISION_HIGH",
            "precision highp float;",
            "#else",
            "precision mediump float;",
            "#endif",
            "varying vec2 vUv;",
            "uniform sampler2D uTex;",
            "uniform vec2 uDir;",
            "uniform float uExtract;",
            RGBM,
            "vec3 sampleHDR(vec2 uv) {",
            "  vec3 c = decodeRGBM(texture2D(uTex, clamp(uv, vec2(0.001), vec2(0.999))));",
            "  if (uExtract > 0.5) {",
            "    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));",
            "    float knee = smoothstep(0.55, 1.45, luma);",
            "    return c * (knee * 0.85 + 0.08);",
            "  }",
            "  return c;",
            "}",
            "void main() {",
            "  vec3 acc = sampleHDR(vUv) * 0.163;",
            "  acc += (sampleHDR(vUv + uDir * 1.4) + sampleHDR(vUv - uDir * 1.4)) * 0.152;",
            "  acc += (sampleHDR(vUv + uDir * 3.2) + sampleHDR(vUv - uDir * 3.2)) * 0.122;",
            "  acc += (sampleHDR(vUv + uDir * 5.4) + sampleHDR(vUv - uDir * 5.4)) * 0.082;",
            "  acc += (sampleHDR(vUv + uDir * 8.0) + sampleHDR(vUv - uDir * 8.0)) * 0.044;",
            "  acc += (sampleHDR(vUv + uDir * 11.0) + sampleHDR(vUv - uDir * 11.0)) * 0.0185;",
            "  gl_FragColor = encodeRGBM(acc);",
            "}");

    static final String FS_COMPOSITE = j(
            "#ifdef GL_FRAGMENT_PRECISION_HIGH",
            "precision highp float;",
            "#else",
            "precision mediump float;",
            "#endif",
            "varying vec2 vUv;",
            "uniform sampler2D uBaseTex;",
            "uniform sampler2D uBloomTex;",
            "uniform vec2 uRes;",
            "uniform float uBloomScale;",
            "uniform float uLamp;",
            "uniform float uLoupeOn;",
            "uniform vec2 uLoupePos;",
            "uniform float uLoupeRad;",
            "uniform float uLoupeMag;",
            RGBM,
            "vec3 agxToneMap(vec3 x) {",
            "  mat3 inset = mat3(",
            "    0.842, 0.078, 0.079,",
            "    0.042, 0.878, 0.079,",
            "    0.042, 0.078, 0.879",
            "  );",
            "  vec3 v = inset * max(x, vec3(0.0));",
            "  vec3 num = v * (2.51 * v + 0.03);",
            "  vec3 den = v * (2.43 * v + 0.59) + 0.14;",
            "  return clamp(num / den, 0.0, 1.0);",
            "}",
            "float ditherTri(vec2 fragCoord) {",
            "  float n = fract(sin(dot(fragCoord, vec2(12.9898, 78.233))) * 43758.5453);",
            "  return (n - 0.5) / 255.0;",
            "}",
            "vec3 sampleSceneHDR(vec2 uv) {",
            "  vec3 base  = decodeRGBM(texture2D(uBaseTex, clamp(uv, vec2(0.001), vec2(0.999))));",
            "  vec3 bloom = decodeRGBM(texture2D(uBloomTex, clamp(uv, vec2(0.001), vec2(0.999))));",
            "  return base + bloom * (0.28 * uBloomScale * (0.25 + 0.75 * uLamp));",
            "}",
            "void main() {",
            "  vec3 hdr = sampleSceneHDR(vUv);",
            "  if (uLoupeOn > 0.5) {",
            "    vec2 pxPos = vUv * uRes;",
            "    vec2 lCenter = uLoupePos * uRes;",
            "    vec2 delta = pxPos - lCenter;",
            "    float dist = length(delta);",
            "    float R = uLoupeRad;",
            "    float shDist = length(pxPos - (lCenter + vec2(0.0, 7.0)));",
            "    float shadow = 1.0 - 0.42 * exp(-max(shDist - R, 0.0) / 14.0) * step(R, dist);",
            "    hdr *= shadow;",
            "    if (dist < R + 4.5) {",
            "      if (dist <= R) {",
            "        vec2 normD = delta / R;",
            "        float r2 = dot(normD, normD);",
            "        float mag = uLoupeMag * (1.0 - 0.135 * r2);",
            "        vec2 refrUv = uLoupePos + (delta / uRes) / mag;",
            "        vec2 caShift = (normD * r2 * R * 0.011) / uRes;",
            "        float cr = sampleSceneHDR(refrUv + caShift).r;",
            "        float cg = sampleSceneHDR(refrUv).g;",
            "        float cb = sampleSceneHDR(refrUv - caShift).b;",
            "        vec3 lensCol = vec3(cr, cg, cb);",
            "        lensCol *= (1.0 - 0.16 * r2 * r2);",
            "        float catchLight = smoothstep(0.78, 0.96, dot(normalize(normD + 1e-4), normalize(vec2(-0.6, 0.8))))",
            "                         * smoothstep(0.75, 0.98, sqrt(r2));",
            "        lensCol += vec3(0.45) * catchLight;",
            "        hdr = lensCol;",
            "      } else {",
            "        float rimT = (dist - R) / 4.5;",
            "        vec3 barrel = mix(vec3(0.18), vec3(0.06), rimT);",
            "        float rimEdge = smoothstep(0.0, 0.25, rimT) * (1.0 - smoothstep(0.75, 1.0, rimT));",
            "        hdr = mix(hdr, barrel + vec3(0.06) * rimEdge, 1.0 - smoothstep(3.8, 4.5, dist - R));",
            "      }",
            "    }",
            "  }",
            "  vec3 mapped = agxToneMap(hdr);",
            "  vec3 srgb = pow(mapped, vec3(1.0 / 2.2)) + ditherTri(gl_FragCoord.xy);",
            "  gl_FragColor = vec4(clamp(srgb, 0.0, 1.0), 1.0);",
            "}");

    // ══════════════════════════════════════════════════════════════════════
    // The pipeline state and passes (GL thread only, except the setters)
    // ══════════════════════════════════════════════════════════════════════

    static final class Engine {

        // ── state: written on the UI thread, read on the GL thread ────────
        private volatile float level = 0.85f;
        private volatile int kelvin = 5000;
        private volatile boolean neg;
        private volatile boolean dark;
        private volatile float specScale = 1f;
        private volatile float bloomScale = 1f;
        private volatile float curlScale = 1f;
        private volatile boolean loupeOn;
        private volatile float loupeCx, loupeCy, loupeRad = 90f, loupeMag = 5f;
        private volatile float filmL, filmT, filmR = 1f, filmB = 1f;
        private volatile float imgAspect = 1.5f;
        private volatile Bitmap pendingPhoto;
        private volatile float tiltX, tiltY;
        private volatile boolean tiltHeld;

        // ── GL objects ───────────────────────────────────────────────────
        private int progP1, progBlur, progComp;
        private int quadBuf;
        private int photoTex;
        private int fboA, texA, fboB, texB, fboC, texC;
        private boolean inited;
        boolean ready;
        /** False when a render target failed completeness in `resize`. */
        private boolean targetsOk = true;
        /** Frames drawn on this thread; the first three are traced step by step. */
        private int frames;
        /** For the trail; set by the owning view at construction. */
        android.content.Context ctx;

        /** One step of the first frames, written to disk. */
        private void step(String what) {
            DebugSink.text(TAG, what);
            CrashTrail.markNow(ctx, "gl:" + what);
        }
        int surfaceW = 1, surfaceH = 1;

        private int locQuadP1, locQuadBlur, locQuadComp;
        // pass 1 locations
        private int u1Photo, u1Res, u1Rect, u1Aspect, u1Lamp, u1Kelvin, u1Ambient,
                u1Neg, u1Tilt, u1Spec, u1Curl;
        // blur locations
        private int uBTex, uBDir, uBExtract;
        // composite locations
        private int uCBase, uCBloom, uCRes, uCBloomScale, uCLamp, uCLoupeOn,
                uCLoupePos, uCLoupeRad, uCLoupeMag;

        private Bitmap uploaded;
        private float animTiltX, animTiltY;
        private long lastNs;

        // ── setters (any thread) ─────────────────────────────────────────
        void setPhoto(Bitmap b) { pendingPhoto = b; }

        void setOptical(float level, int kelvin, boolean neg, boolean dark) {
            this.level = Math.max(0f, Math.min(1f, level));
            this.kelvin = kelvin;
            this.neg = neg;
            this.dark = dark;
        }

        void setTweaks(float spec, float bloom, float curl) {
            specScale = Math.max(0f, spec);
            bloomScale = Math.max(0f, bloom);
            curlScale = Math.max(0f, curl);
        }

        void setLoupe(boolean on, float cx, float cy, float radiusPx, float mag) {
            loupeOn = on;
            loupeCx = cx;
            loupeCy = cy;
            loupeRad = Math.max(8f, radiusPx);
            loupeMag = Math.max(1f, mag);
        }

        void setFilmRect(float l, float t, float r, float b) {
            filmL = l;
            filmT = t;
            filmR = r;
            filmB = b;
        }

        void setImgAspect(float a) { imgAspect = a; }

        void setTilt(float x, float y, boolean held) {
            tiltX = Math.max(-1f, Math.min(1f, x));
            tiltY = Math.max(-1f, Math.min(1f, y));
            tiltHeld = held;
        }

        float[] tiltForProbe() { return new float[]{animTiltX, animTiltY}; }

        /** Ready to draw, and every render target passed completeness. */
        boolean usable() { return ready && targetsOk && surfaceW > 1 && surfaceH > 1; }

        void markDetached() {
            inited = false;
            ready = false;
            uploaded = null;
            frames = 0;
        }

        /** Probe only: a fixed, fully eased reflection so runs compare bit for bit. */
        void resetTiltForProbe() {
            tiltHeld = true;
            tiltX = 0f;
            tiltY = 0f;
            animTiltX = 0f;
            animTiltY = 0f;
            lastNs = 0L;
        }

        // ── lifecycle ────────────────────────────────────────────────────
        void attach() {
            if (inited) return;
            inited = true;
            ready = false;
            uploaded = null;
            if (!build()) {
                DebugSink.text(TAG, "programs failed");
                return;
            }
            ready = true;
        }

        void detach() {
            if (ready) {
                GLES20.glDeleteProgram(progP1);
                GLES20.glDeleteProgram(progBlur);
                GLES20.glDeleteProgram(progComp);
                GLES20.glDeleteTextures(1, new int[]{photoTex}, 0);
                releaseTargets();
                GLES20.glDeleteBuffers(1, new int[]{quadBuf}, 0);
            }
            ready = false;
            inited = false;
            uploaded = null;
        }

        private boolean build() {
            progP1 = program(VS_QUAD, FS_PASS1);
            progBlur = program(VS_QUAD, FS_BLUR);
            progComp = program(VS_QUAD, FS_COMPOSITE);
            if (progP1 == 0 || progBlur == 0 || progComp == 0) return false;

            locQuadP1 = GLES20.glGetAttribLocation(progP1, "aPos");
            locQuadBlur = GLES20.glGetAttribLocation(progBlur, "aPos");
            locQuadComp = GLES20.glGetAttribLocation(progComp, "aPos");

            u1Photo = GLES20.glGetUniformLocation(progP1, "uPhoto");
            u1Res = GLES20.glGetUniformLocation(progP1, "uRes");
            u1Rect = GLES20.glGetUniformLocation(progP1, "uFilmRect");
            u1Aspect = GLES20.glGetUniformLocation(progP1, "uImgAspect");
            u1Lamp = GLES20.glGetUniformLocation(progP1, "uLamp");
            u1Kelvin = GLES20.glGetUniformLocation(progP1, "uKelvin");
            u1Ambient = GLES20.glGetUniformLocation(progP1, "uAmbient");
            u1Neg = GLES20.glGetUniformLocation(progP1, "uIsNeg");
            u1Tilt = GLES20.glGetUniformLocation(progP1, "uTilt");
            u1Spec = GLES20.glGetUniformLocation(progP1, "uSpecScale");
            u1Curl = GLES20.glGetUniformLocation(progP1, "uCurlScale");

            uBTex = GLES20.glGetUniformLocation(progBlur, "uTex");
            uBDir = GLES20.glGetUniformLocation(progBlur, "uDir");
            uBExtract = GLES20.glGetUniformLocation(progBlur, "uExtract");

            uCBase = GLES20.glGetUniformLocation(progComp, "uBaseTex");
            uCBloom = GLES20.glGetUniformLocation(progComp, "uBloomTex");
            uCRes = GLES20.glGetUniformLocation(progComp, "uRes");
            uCBloomScale = GLES20.glGetUniformLocation(progComp, "uBloomScale");
            uCLamp = GLES20.glGetUniformLocation(progComp, "uLamp");
            uCLoupeOn = GLES20.glGetUniformLocation(progComp, "uLoupeOn");
            uCLoupePos = GLES20.glGetUniformLocation(progComp, "uLoupePos");
            uCLoupeRad = GLES20.glGetUniformLocation(progComp, "uLoupeRad");
            uCLoupeMag = GLES20.glGetUniformLocation(progComp, "uLoupeMag");

            final FloatBuffer quad = ByteBuffer.allocateDirect(8 * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
            final int[] b = new int[1];
            GLES20.glGenBuffers(1, b, 0);
            quadBuf = b[0];
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadBuf);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 32, quad, GLES20.GL_STATIC_DRAW);

            photoTex = genTexture();
            if (photoTex == 0) return false;
            placeholder();
            return true;
        }

        private void placeholder() {
            final ByteBuffer bb = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
            bb.put((byte) 0x6A).put((byte) 0x6A).put((byte) 0x66).put((byte) 0xFF).position(0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, photoTex);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bb);
            uploaded = null;
        }

        private int genTexture() {
            final int[] t = new int[1];
            GLES20.glGenTextures(1, t, 0);
            if (t[0] == 0) return 0;
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            return t[0];
        }

        private static int program(String vs, String fs) {
            final int v = shader(GLES20.GL_VERTEX_SHADER, vs);
            final int f = shader(GLES20.GL_FRAGMENT_SHADER, fs);
            if (v == 0 || f == 0) {
                if (v != 0) GLES20.glDeleteShader(v);
                if (f != 0) GLES20.glDeleteShader(f);
                return 0;
            }
            final int p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, v);
            GLES20.glAttachShader(p, f);
            GLES20.glLinkProgram(p);
            final int[] ok = new int[1];
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
            GLES20.glDeleteShader(v);
            GLES20.glDeleteShader(f);
            if (ok[0] != GLES20.GL_TRUE) {
                DebugSink.text(TAG, "link: " + GLES20.glGetProgramInfoLog(p));
                GLES20.glDeleteProgram(p);
                return 0;
            }
            return p;
        }

        private static int shader(int type, String src) {
            final int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            final int[] ok = new int[1];
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] != GLES20.GL_TRUE) {
                DebugSink.text(TAG, "compile: " + GLES20.glGetShaderInfoLog(s));
                GLES20.glDeleteShader(s);
                return 0;
            }
            return s;
        }

        // ── render targets ───────────────────────────────────────────────
        private void releaseTargets() {
            if (texA != 0 || texB != 0 || texC != 0) {
                GLES20.glDeleteTextures(3, new int[]{texA, texB, texC}, 0);
            }
            if (fboA != 0 || fboB != 0 || fboC != 0) {
                GLES20.glDeleteFramebuffers(3, new int[]{fboA, fboB, fboC}, 0);
            }
            texA = texB = texC = fboA = fboB = fboC = 0;
        }

        void resize(int w, int h) {
            surfaceW = Math.max(2, w);
            surfaceH = Math.max(2, h);
            if (!ready) return;
            releaseTargets();
            final int bw = Math.max(2, surfaceW / 2);
            final int bh = Math.max(2, surfaceH / 2);
            final int[] t = new int[3];
            GLES20.glGenTextures(3, t, 0);
            texA = t[0];
            texB = t[1];
            texC = t[2];
            texA = target(texA, surfaceW, surfaceH);
            texB = target(texB, bw, bh);
            texC = target(texC, bw, bh);

            final int[] f = new int[3];
            GLES20.glGenFramebuffers(3, f, 0);
            fboA = attach(f[0], texA);
            fboB = attach(f[1], texB);
            fboC = attach(f[2], texC);
            // **An incomplete target is a driver fault waiting to happen.** The
            // report SL-261213-72F2 faults inside `libGLESv2_adreno` from a JNI
            // entry point with a heap address; a colour attachment the driver
            // refused is one of the ways a later draw reaches unmapped memory.
            // Ask before drawing, and stand the pipeline down if it says no --
            // `Stage` then keeps the canvas, which is a picture either way.
            boolean complete = true;
            for (int fb : new int[]{fboA, fboB, fboC}) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb);
                final int st = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
                if (st != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                    complete = false;
                    DebugSink.text(TAG, "fbo 0x" + Integer.toHexString(fb)
                            + " incomplete 0x" + Integer.toHexString(st));
                }
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            targetsOk = complete;
        }

        private static int target(int tex, int w, int h) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            return tex;
        }

        private static int attach(int fbo, int tex) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, tex, 0);
            return fbo;
        }

        // ── the frame ────────────────────────────────────────────────────
        void draw() {
            if (!ready || !targetsOk || surfaceW <= 1 || surfaceH <= 1) return;
            // **The first three frames are traced, one mark per step.** The
            // crash report SL-261213-72F2 faults inside the Adreno driver from
            // a JNI entry point, and the entry point has no exported name -- so
            // the only way to name the call is to bracket them. Three frames is
            // six writes, once per session.
            final boolean trace = frames < 3;
            if (trace) step("draw#" + frames);
            if (fboA == 0) resize(surfaceW, surfaceH);

            final Bitmap b = pendingPhoto;
            if (b != null && b != uploaded) {
                if (trace) step("upload");
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, photoTex);
                try {
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
                    uploaded = b;
                    imgAspect = b.getWidth() / (float) Math.max(1, b.getHeight());
                } catch (Throwable t) {
                    DebugSink.text(TAG, "tex upload: " + t);
                    pendingPhoto = null;
                }
            }

            // Breathing / finger tilt, eased on the GL clock.
            final long now = System.nanoTime();
            float dt = lastNs == 0 ? 0.016f : Math.min(0.05f, (now - lastNs) * 1e-9f);
            lastNs = now;
            final float t = now * 1e-9f;
            final float tx = tiltHeld ? tiltX : (float) Math.sin(t * 0.55) * 0.18f;
            final float ty = tiltHeld ? tiltY : (float) Math.cos(t * 0.42) * 0.14f;
            final float ease = Math.min(1f, dt * 8f);
            animTiltX += (tx - animTiltX) * ease;
            animTiltY += (ty - animTiltY) * ease;

            final float lvl = level;
            final float amb = dark ? 0.14f : 1.0f;

            // Film rectangle: view pixels (y down) → GL UV (y up).
            final float fl = filmL / surfaceW, fr = filmR / surfaceW;
            final float fb = 1f - filmB / surfaceH, ft = 1f - filmT / surfaceH;

            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES20.glColorMask(true, true, true, true);

            if (trace) step("pass1");
            // ── pass 1 ──
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboA);
            GLES20.glViewport(0, 0, surfaceW, surfaceH);
            GLES20.glUseProgram(progP1);
            bindQuad(progP1, locQuadP1);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, photoTex);
            GLES20.glUniform1i(u1Photo, 0);
            GLES20.glUniform2f(u1Res, surfaceW, surfaceH);
            GLES20.glUniform4f(u1Rect, fl, fb, fr, ft);
            GLES20.glUniform1f(u1Aspect, imgAspect);
            GLES20.glUniform1f(u1Lamp, lvl);
            GLES20.glUniform1f(u1Kelvin, kelvin);
            GLES20.glUniform1f(u1Ambient, amb);
            GLES20.glUniform1f(u1Neg, neg ? 1f : 0f);
            GLES20.glUniform2f(u1Tilt, animTiltX, animTiltY);
            GLES20.glUniform1f(u1Spec, specScale);
            GLES20.glUniform1f(u1Curl, curlScale);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            final int bw = Math.max(2, surfaceW / 2);
            final int bh = Math.max(2, surfaceH / 2);

            if (trace) step("pass2");
            // ── pass 2: horizontal highlight extraction ──
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboB);
            GLES20.glViewport(0, 0, bw, bh);
            GLES20.glUseProgram(progBlur);
            bindQuad(progBlur, locQuadBlur);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texA);
            GLES20.glUniform1i(uBTex, 0);
            GLES20.glUniform2f(uBDir, 1.6f / bw, 0f);
            GLES20.glUniform1f(uBExtract, 1f);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            if (trace) step("pass3");
            // ── pass 3: vertical blur ──
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboC);
            GLES20.glViewport(0, 0, bw, bh);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texB);
            GLES20.glUniform1i(uBTex, 0);
            GLES20.glUniform2f(uBDir, 0f, 1.6f / bh);
            GLES20.glUniform1f(uBExtract, 0f);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            if (trace) step("pass4");
            // ── pass 4: composite + loupe + tone map ──
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glViewport(0, 0, surfaceW, surfaceH);
            GLES20.glUseProgram(progComp);
            bindQuad(progComp, locQuadComp);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texA);
            GLES20.glUniform1i(uCBase, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texC);
            GLES20.glUniform1i(uCBloom, 1);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glUniform2f(uCRes, surfaceW, surfaceH);
            GLES20.glUniform1f(uCBloomScale, bloomScale);
            GLES20.glUniform1f(uCLamp, lvl);
            GLES20.glUniform1f(uCLoupeOn, loupeOn ? 1f : 0f);
            GLES20.glUniform2f(uCLoupePos, loupeCx / surfaceW, 1f - loupeCy / surfaceH);
            GLES20.glUniform1f(uCLoupeRad, loupeRad);
            GLES20.glUniform1f(uCLoupeMag, loupeMag);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glUseProgram(0);
            ++frames;
        }

        private void bindQuad(int prog, int loc) {
            if (loc < 0) return;
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadBuf);
            GLES20.glEnableVertexAttribArray(loc);
            GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 0, 0);
        }
    }
}
