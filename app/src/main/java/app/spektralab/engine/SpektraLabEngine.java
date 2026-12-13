package app.spektralab.engine;

import android.graphics.Bitmap;

import java.nio.ByteBuffer;

/**
 * Java facade over the SpektraLab C ABI (spk_engine.h).
 */
public class SpektraLabEngine implements AutoCloseable {
    // **Not a `static {}` block on purpose.** A class initialiser that throws
    // leaves the class *erroneous*: the first access reports the real reason
    // (an UnsatisfiedLinkError, usually swallowed by a caller), and every later
    // one reports a bare `NoClassDefFoundError: app.spektralab.engine.
    // SpektraLabEngine` with nothing in it. That is exactly what E-9000 was
    // showing on the phones where the native library did not load: the cause was
    // reported once, to nobody, and the visible failure had lost it. Keeping the
    // failure in a field means every caller sees the cause, every time.
    private static volatile boolean nativeLoaded;
    private static volatile String nativeLoadError;
    private static volatile String nativeLibDir;

    /**
     * The app's own native-library directory, before anything native is used.
     *
     * Optional: without it the plain loader is tried, which is what a desktop
     * build of these classes would want. With it, every bundled object is
     * loaded by absolute path first.
     */
    public static void prepare(String libraryDir) {
        nativeLibDir = libraryDir;
        ensureLoaded();
    }

    /**
     * Loads the engine, and the objects it is linked against, once.
     *
     * <p>`libraw.so` names `libjpeg_8.so` and `libz_1.so` as DT_NEEDED. Those
     * two are jpeg-turbo and zlib, whose real sonames are `libjpeg.so.8` and
     * `libz.so.1` -- names an APK is not allowed to carry. The package
     * installer only extracts entries under `lib/` whose file name ends in
     * `.so` (NativeLibraryHelper checks exactly that), so shipped under their
     * upstream names they are silently left out of the install. Every library
     * that needs them then dies with `dlopen failed: library "libjpeg.so.8"
     * not found`, and the engine never loads. That was E-9000 on every device
     * whose installer is strict about it -- the reference device's is not,
     * which is why it took a user's screenshot to see it.
     *
     * <p>They are renamed at package time and the DT_NEEDED of everything that
     * names them is rewritten to match (app/build/build-libs.sh), so every
     * installed name is a plain `lib*.so`. Loading each one by absolute path
     * first still earns its keep: it puts the object in the namespace under its
     * soname before the engine asks for it, and it names the one that failed.
     */
    private static synchronized void ensureLoaded() {
        if (nativeLoaded) return;
        if (nativeLoadError != null) throw new RuntimeException(nativeLoadError);
        final String[] bundled = {
                "libc++_shared.so", "libjpeg_8.so", "libz_1.so",
                "liblcms2.so", "libraw.so", "libraw_r.so",
        };
        final StringBuilder tried = new StringBuilder();
        final String dir = nativeLibDir;
        if (dir != null && !dir.isEmpty()) {
            for (String name : bundled) {
                final java.io.File f = new java.io.File(dir, name);
                if (!f.isFile()) { tried.append(name).append("=missing "); continue; }
                try { System.load(f.getAbsolutePath()); }
                catch (Throwable e) { tried.append(name).append('=').append(brief(e)).append(' '); }
            }
            try {
                System.load(new java.io.File(dir, "libspektrafilm_engine.so").getAbsolutePath());
                nativeLoaded = true;
                return;
            } catch (Throwable e) {
                tried.append("engine=").append(brief(e)).append(' ');
            }
        }
        try {
            System.loadLibrary("spektrafilm_engine");
            nativeLoaded = true;
            return;
        } catch (Throwable e) {
            tried.append("loadLibrary=").append(brief(e));
        }
        nativeLoadError = "引擎库没有加载成功（libspektrafilm_engine.so）。" + tried;
        throw new RuntimeException(nativeLoadError);
    }

    /**
     * `Class: message` plus the cause chain. A dlopen failure names the missing
     * file or symbol in its *cause*, not in the top-level message, so the chain
     * is the part worth keeping.
     */
    private static String brief(Throwable t) {
        final StringBuilder b = new StringBuilder();
        for (Throwable c = t; c != null && b.length() < 400; c = c.getCause()) {
            if (b.length() > 0) b.append(" <- ");
            b.append(c.getClass().getSimpleName()).append(": ").append(c.getMessage());
            if (c.getCause() == c) break;
        }
        return b.toString();
    }

    private final long handle;

    private SpektraLabEngine(long handle) {
        this.handle = handle;
    }

    /**
     * Install the native signal handler that writes a backtrace to `path`.
     *
     * <p>A Java exception arrives with a stack; a SIGSEGV inside a dispatch
     * arrives as "the process is gone", and this ROM does not report
     * `ApplicationExitInfo` either. Idempotent: the first call wins.
     */
    public static int installCrashHandler(String path) {
        try { return nativeInstallCrashHandler(path); } catch (Throwable ignored) { return 5; }
    }

    public static SpektraLabEngine create(String resourcesDir) {
        return create(resourcesDir, null);
    }

    /**
     * @param logPath when non-null, the Vulkan backend writes its per-submit and
     *                per-allocation diagnostics to this file (the app cannot
     *                read stderr).
     */
    public static SpektraLabEngine create(String resourcesDir, String logPath) {
        ensureLoaded();
        if (logPath != null) {
            nativeSetEnv("SPEKTRAFILM_TRANSFER_TIMINGS", "1");
            nativeSetEnv("SPK_VK_LOG", logPath);
        }
        long handle = nativeCreateEngine(resourcesDir);
        if (handle == 0) throw new RuntimeException("Failed to create SpektraLab engine");
        return new SpektraLabEngine(handle);
    }

    /**
     * Debug only: an environment variable the native side reads when it creates
     * the Vulkan device.
     *
     * <p>`SPEKTRAFILM_STORAGE_LIMIT` is how a phone whose driver reports a 2 GiB
     * binding range is made to behave like one that reports 128 MiB -- which is
     * the device class the banded renderer exists for (docs/tiling.md, P0) and
     * which is not in this drawer. It can only lower the limit; the engine
     * refuses a value above what the driver advertises.
     */
    public static void setEnv(String name, String value) {
        ensureLoaded();
        nativeSetEnv(name, value);
    }

    public static String buildInfo() {
        ensureLoaded();
        return nativeGetBuildInfo();
    }

    /** The engine's `capabilities` JSON: backend, device, pool and memory types. */
    public String capabilities() {
        return nativeCapabilities(handle);
    }

    /** Buffer ledger: what the engine holds and where it was allocated. */
    /**
     * Drop the pooled render buffers that nothing is using, and say how many
     * bytes that gave back. Called after an export: the pool keeps a full
     * render's working set by design, and on a big frame that is more device
     * memory than the rest of the phone can afford to lose.
     */
    public long trimPool() {
        if (handle == 0) return 0;
        return nativeTrimPool(handle);
    }

    public String memoryReport() {
        return nativeMemoryReport(handle);
    }

    /**
     * Drop the open RAW file's unpacked data.
     *
     * <p>Decoding keeps the LibRaw object alive so a white-balance change only
     * re-runs `dcraw_process` (2.4 s instead of 3.0 s at 20 MP). That object
     * holds the sensor plane and a demosaiced copy, so it is dropped when the
     * picture changes rather than kept for a frame nobody is looking at.
     */
    public static void clearRawCache() { nativeClearRawCache(); }

    /**
     * Capture sharpening: Richardson-Lucy deconvolution of the camera's own
     * blur, run at decode time on the mosaic's linear frame (see
     * io/capture_sharpen.hpp). It applies to the NEXT {@link #openRawSession}:
     * the current session keeps whatever it was decoded with, and the native
     * decode cache is dropped when a parameter actually changes, so the caller
     * re-opens after moving a control.
     *
     * Strength 0 is the structural bypass -- nothing is allocated and no pixel
     * moves. Radius 0 means "measure the blur from this frame's mosaic".
     * Threshold is the local-contrast gate; higher is more conservative.
     */
    public static void setCaptureSharpen(float strength, float radius, float threshold) {
        ensureLoaded();
        // Not swallowed: the next decode depends on it, and the caller logs.
        nativeSetCaptureSharpen(strength, radius, threshold);
    }

    private static native void nativeSetCaptureSharpen(float strength, float radius, float threshold);

    /**
     * vkdt's wavelet denoiser, at decode time and after the deconvolution.
     *
     * <p>`strength` is the soft threshold in band sigmas: 1.0 is exactly what
     * vkdt's own default computes, 0.5 is a gentle pass, 2.0 is heavy enough to
     * read as a blur. Zero is the structural bypass -- nothing is allocated and
     * no pixel moves. `luma` is how much of the denoised luminance replaces the
     * original (0.6 is vkdt's default; the leftover 40 % is what keeps fine
     * texture from turning to plastic).
     */
    public static void setDenoise(float strength, float luma) {
        ensureLoaded();
        // Deliberately not swallowed here: the caller decodes with this setting
        // and has to know when it did not take.
        nativeSetDenoise(strength, luma);
    }

    private static native void nativeSetDenoise(float strength, float luma);

    private static native void nativeClearRawCache();
    /**
     * Pixels as a native address, not a direct {@code ByteBuffer}.
     *
     * The runtime counts a direct buffer against the heap growth limit (512 MB
     * on many phones) so a 55 MP frame at 12 B/px could not be allocated with
     * 4 GB free -- and on some ART builds {@code NewDirectByteBuffer} does not
     * refuse it, it dies inside libart. malloc has neither behaviour.
     */
    public static long allocPixels(long bytes) { return nativeAllocPixels(bytes); }

    /** Release an {@link #allocPixels} block. The caller must also forget it. */
    public static void freePixels(long addr) { if (addr != 0) nativeFreePixels(addr); }

    /** One row of ARGB ints into the float32 RGB buffer at {@code pixelOffset}. */
    public static void fillRow(long addr, long pixelOffset, int[] argb, int count) {
        nativeFillRow(addr, pixelOffset, argb, count);
    }

    /** Caller owns width*height*3 floats. Only opaque sRGB RGBA_8888 is eligible. */
    public static native boolean fillOpaqueBitmap(long address, Bitmap bitmap, int width, int height);

    private static native long nativeAllocPixels(long bytes);
    private static native void nativeFreePixels(long addr);
    private static native void nativeFillRow(long addr, long pixelOffset, int[] argb, int count);

    public Session openSession(long pixels, int width, int height, int channels) {
        return openSession(pixels, width, height, channels, 0L);
    }

    /**
     * **Opening with the buffer's real size.**
     *
     * <p>`spk_open` receives an address and a width/height pair, and it sizes its
     * upload from those numbers -- it has no way to ask how much memory is
     * behind the address. A buffer that is smaller than `width * height *
     * channels * 4` is therefore a read past its end, and that read happens
     * inside `memcpy`, with no Java frame anywhere: the process dies with
     * SIGSEGV and the last trail mark is whatever asked for the render.
     *
     * <p>Three reports (SL-261122-5433 / -44F1 / -700B, all 1.7.0) are exactly
     * that, so the size is now stated and checked. `0` keeps the old behaviour
     * for a caller that cannot know it.
     */
    public Session openSession(long pixels, int width, int height, int channels,
                               long pixelsBytes) {
        long sessionHandle = nativeOpenSession(handle, pixels, width, height, channels, pixelsBytes);
        if (sessionHandle == 0) throw new RuntimeException("Failed to open session");
        return new Session(sessionHandle, width, height);
    }

    /** Exact EXIF quarter-turn/reflection used by both the editor and the large JPEG reader. */
    public static android.graphics.Matrix jpegOrientationMatrix(int orientation) {
        if (orientation < 2 || orientation > 8) return null;
        final android.graphics.Matrix matrix = new android.graphics.Matrix();
        switch (orientation) {
            case 2: matrix.postScale(-1, 1); break;
            case 3: matrix.postRotate(180); break;
            case 4: matrix.postScale(1, -1); break;
            case 5: matrix.postRotate(90); matrix.postScale(-1, 1); break;
            case 6: matrix.postRotate(90); break;
            case 7: matrix.postRotate(-90); matrix.postScale(-1, 1); break;
            case 8: matrix.postRotate(270); break;
            default: throw new AssertionError(orientation);
        }
        return matrix;
    }

    /** Same sRGB float conversion as liftRows, uploaded through reusable staging. */
    public static boolean canUploadOpaqueBitmap(android.graphics.Bitmap bmp) {
        return bmp != null && !bmp.hasAlpha()
                && bmp.getConfig() == android.graphics.Bitmap.Config.ARGB_8888
                && (android.os.Build.VERSION.SDK_INT < 26
                    || (bmp.getColorSpace() != null && bmp.getColorSpace().isSrgb()));
    }

    public Session openOpaqueBitmap(android.graphics.Bitmap bmp) {
        if (!canUploadOpaqueBitmap(bmp)) throw new IllegalArgumentException("opaque sRGB bitmap required");
        final long h = nativeOpenOpaqueBitmap(handle, bmp);
        if (h == 0) throw new IllegalStateException("SPK bitmap row upload returned no session");
        return new Session(h, bmp.getWidth(), bmp.getHeight());
    }

    /**
     * The print frame over a preview bitmap, or `null` when the gauge is not the
     * compositor's.
     *
     * <p>Same `print_frame` the export uses, so the canvas shows the border the
     * file will carry. `sizeOut` receives {w, h} of the composed canvas; the
     * returned array is opaque ARGB, row-major, `w * h` long.
     */
    public static int[] composeArgb(android.graphics.Bitmap bmp, String kind, String gauge,
                                    int frames, float margin, boolean showsPrint, String stock,
                                    int[] sizeOut) {
        // `AndroidBitmap_lockPixels` needs ARGB_8888, and a recycled bitmap must
        // never reach JNI. The render always hands back exactly that.
        if (bmp == null || bmp.isRecycled()
                || bmp.getConfig() != android.graphics.Bitmap.Config.ARGB_8888) return null;
        return nativeComposeArgb(bmp, kind, gauge, frames, margin, showsPrint, stock, sizeOut);
    }

    private static native int[] nativeComposeArgb(android.graphics.Bitmap bmp, String kind, String gauge,
                                                 int frames, float margin, boolean showsPrint,
                                                 String stock, int[] sizeOut);

    public static boolean isLargeJpeg(String path) {
        if (path == null) return false;
        final android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(path, o);
        return "image/jpeg".equals(o.outMimeType) && (long) o.outWidth * o.outHeight >= 60_000_000L;
    }

    // Match the editor's BitmapFactory + EXIF turn + getPixels path, but
    // operate on slabs. EXIF 5–8 read a vertical slab of the file instead.
    private static final class JpegBands implements AutoCloseable {
        final android.graphics.BitmapRegionDecoder decoder;
        final int width, height;
        final boolean transposed, reverseAlong;
        final android.graphics.Matrix turn;
        Bitmap slab;
        int top, thick;
        int[] codes;
        JpegBands(String path) throws java.io.IOException {
            final int orientation;
            // The filename constructor can consult MediaProvider; the stream
            // constructor works without it and matches the editor's importer.
            try (java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(path))) {
                orientation = new android.media.ExifInterface(in).getAttributeInt(
                        android.media.ExifInterface.TAG_ORIENTATION, 1);
            }
            transposed = orientation >= 5 && orientation <= 8;
            reverseAlong = orientation == 3 || orientation == 4 || orientation == 7 || orientation == 8;
            turn = jpegOrientationMatrix(orientation);
            decoder = android.graphics.BitmapRegionDecoder.newInstance(path, false);
            if (decoder == null) throw new java.io.IOException("could not open original JPEG");
            width = transposed ? decoder.getHeight() : decoder.getWidth();
            height = transposed ? decoder.getWidth() : decoder.getHeight();
        }
        @SuppressWarnings("unused") // JNI: decode logical rows, with orientation applied
        private int[] readRows(int first, int rows) throws java.io.IOException {
            if (first < 0 || rows <= 0 || first > height - rows)
                throw new java.io.IOException("invalid JPEG row request");
            final int a = reverseAlong ? height - first - rows : first;
            final int lower = Math.max(0, (a & ~31) - 32);
            final int upper = Math.min(height, ((a + rows + 31) & ~31) + 32);
            if (slab == null || lower < top || upper > top + thick) {
                if (slab != null) slab.recycle();
                // Keep one MCU's chroma context outside what we hand to the
                // engine, including the two edges of a vertically cut slab.
                final int slabRows = Math.max(96, (8_388_608 / width) & ~31);
                top = reverseAlong ? Math.max(0, Math.min(lower, upper - slabRows) & ~31) : lower;
                final int end = reverseAlong ? upper : Math.min(height, Math.max(upper, top + slabRows));
                thick = end - top;
                final android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                final android.graphics.Rect rect = transposed
                        ? new android.graphics.Rect(top, 0, end, width)
                        : new android.graphics.Rect(0, top, width, end);
                final Bitmap encoded = decoder.decodeRegion(rect, opts);
                if (encoded == null || encoded.getWidth() != rect.width() || encoded.getHeight() != rect.height()) {
                    if (encoded != null) encoded.recycle();
                    throw new java.io.IOException("original JPEG region did not decode at 1:1");
                }
                slab = encoded;
                if (turn != null) {
                    // Match the importer's transform before getPixels. Just
                    // permuting sRGB ints differed by one code on wide-gamut
                    // JPEGs for which Android copies the wide-gamut bitmap.
                    slab = Bitmap.createBitmap(encoded, 0, 0, rect.width(), rect.height(), turn, true);
                    if (slab != encoded) encoded.recycle();
                }
            }
            final int need = Math.multiplyExact(width, rows);
            if (codes == null || codes.length < need) codes = new int[need];
            final int localY = reverseAlong ? top + thick - a - rows : a - top;
            slab.getPixels(codes, 0, width, 0, localY, width, rows);
            return codes;
        }
        @Override public void close() {
            if (slab != null) slab.recycle();
            decoder.recycle();
        }
    }

    public Session openJpegRows(String path) throws java.io.IOException {
        try (JpegBands reader = new JpegBands(path)) {
            synchronized (Session.RENDER_LOCK) {
                final long h = nativeOpenJpegRows(handle, reader.width, reader.height, reader);
                if (h == 0) throw new java.io.IOException("SPK JPEG row upload returned no session");
                return new Session(h, reader.width, reader.height);
            }
        }
    }

    /**
     * The whole RAW, at the file's own size, through the row pipeline.
     *
     * <p>Why this exists at all: `openRawSession` goes through `spk_open`, and a
     * source plane is 12 B/px -- a 100 MP negative is 1.2 GB of device memory
     * before the pipeline has any working set, and a canvas past 84 MP is
     * refused by name. `openJpegRows` has no such ceiling because it spills into
     * disk-backed planes; LibRaw hands back one float buffer, so a RAW can ride
     * the same reader. The values are already in the working space the session
     * declares for a RAW, so nothing is converted.
     *
     * <p>`maxPixels` is the decode hint, 0 for the file's own size.
     */
    public Session openRawRows(String path, int maxPixels) {
        final int[] dims = new int[2];
        synchronized (Session.RENDER_LOCK) {
            final long h = nativeOpenRawRows(handle, path, maxPixels, dims);
            if (h == 0) throw new IllegalStateException("SPK RAW row export returned no session");
            return new Session(h, dims[0], dims[1]);
        }
    }

    /**
     * Open a session from a RAW file path. Decodes via LibRaw internally.
     * The paramsJson is applied at spk_open time.
     */
    public Session openRawSession(String filePath, String paramsJson) {
        return openRawSession(filePath, paramsJson, 0, 0);
    }

    /** Opens a RAW session, optionally bounding the source by area and long edge. */
    public Session openRawSession(String filePath, String paramsJson, int maxPixels, int maxLongEdge) {
        long sessionHandle;
        try {
            sessionHandle = nativeOpenRawSession(handle, filePath, paramsJson, maxPixels, maxLongEdge);
        } catch (RuntimeException refused) {
            // **The refusal states the answer.** `'preview_long_edge'=400 is
            // outside [800, 8192]` is a sentence about a number this app chose
            // and the engine's own bounds; re-reading it as an instruction is
            // what SelfHeal is for. The RAW itself is already decoded and the
            // decode cache serves the retry, so the second attempt costs a
            // profile load, not a second demosaic.
            final String repaired = app.spektralab.SelfHeal.retry(paramsJson, refused.getMessage());
            if (repaired == null) throw refused;
            sessionHandle = nativeOpenRawSession(handle, filePath, repaired, maxPixels, maxLongEdge);
        }
        if (sessionHandle == 0) throw new RuntimeException("Failed to open RAW session");
        return new Session(sessionHandle, 0, 0); // width/height unknown until render
    }

    /**
     * The same open, with the decode white balance chosen instead of taken from
     * the camera's as-shot record. {@code mul} is R, G, B, G2 with green at 1.
     */
    public Session openRawSessionTuned(String filePath, String paramsJson, int maxPixels, int maxLongEdge,
                                       float[] mul) {
        long sessionHandle;
        try {
            sessionHandle = nativeOpenRawSessionTuned(handle, filePath, paramsJson, maxPixels, maxLongEdge, mul);
        } catch (RuntimeException refused) {
            final String repaired = app.spektralab.SelfHeal.retry(paramsJson, refused.getMessage());
            if (repaired == null) throw refused;
            sessionHandle = nativeOpenRawSessionTuned(handle, filePath, repaired, maxPixels, maxLongEdge, mul);
        }
        if (sessionHandle == 0) throw new RuntimeException("Failed to open RAW session");
        return new Session(sessionHandle, 0, 0);
    }

    /**
     * Largest frame this device can render, in pixels, from the GPU's
     * maxStorageBufferRange (0 when it has none). Every kernel binds a whole
     * plane and a plane is 12 bytes per pixel, so a frame past this fails at
     * render time with "buffer exceeds maxStorageBufferRange".
     */
    public int maxFramePixels() {
        // **0: no binding ceiling.** `nativeMaxPlaneBytes` still reports what the
        // driver advertises, and `describe()` still shows it, but a frame is no
        // longer bounded by it -- the renderer bands every pass that would
        // otherwise need the whole plane (docs/tiling.md, P0). The budget is the
        // memory one; returning the old range/12 figure here would quietly
        // reinstate the 8.95 MP ceiling on every 128 MiB device.
        return 0;
    }

    /** The edge measurement on the frame the engine last produced. `nativeCopyArgbRange`
     *  does not free it, so this must be called before `renderEnd`. */
    public static String edgeReport() {
        try { return nativeEdgeReport(); } catch (Throwable t) { return null; }
    }

    @Override
    public void close() {
        if (handle != 0) nativeDestroyEngine(handle);
    }

    public static class Session implements AutoCloseable {
        /** Guards the single native result buffer against a second thread. */
        private static final Object RENDER_LOCK = new Object();
        /** **Not final: it has to be zeroed on close.** A final handle outlived
         *  its session, so a `solve()` still in flight after `close()` reached
         *  `spk_solve` with a dangling pointer and died inside the meter
         *  (SL-261110-F858: SIGSEGV addr=0x1340). Zeroing it turns that into a
         *  catchable "session is null" instead of a dead process. */
        private volatile long handle;
        public final int width;
        public final int height;

        Session(long handle, int width, int height) {
            this.handle = handle;
            this.width = width;
            this.height = height;
        }

        public void setParams(String paramsJson) {
            try {
                nativeSetParams(handle, paramsJson);
            } catch (RuntimeException refused) {
                // **One retry, and only when the engine named the cure.** A
                // rejected range is a value that never reached the picture, so
                // clamping it cannot lose an edit -- it makes the edit the one
                // the engine can actually apply. Anything else (a session that
                // is gone, a profile that does not exist after the paper
                // fallback) is thrown unchanged: `applyParamsTo` clears its
                // delta ledger on a throw, and a swallowed one would leave that
                // ledger claiming the engine had been told something it had not.
                final String repaired = app.spektralab.SelfHeal.retry(paramsJson, refused.getMessage());
                if (repaired == null) throw refused;
                nativeSetParams(handle, repaired);
            }
        }

        /** The rebate's own layout: canvas_w/h, mm_per_px, vertical, gate quads.
         *  `{"valid":false}` when the frame has no rebate. */
        public String overscanGeometry() {
            return nativeOverscanGeometry(handle);
        }

        public String getParams() {
            return nativeGetParams(handle);
        }

        public String sourceExifJson() { return nativeRawExifJson(handle); }

        /**
         * Writes this session's persistent planes -- its source and every tier
         * it has rendered -- to a scratch file and releases the device copies,
         * so a job that needs the memory more can have it. {@link #resume}
         * reads them back and the session is exactly as it was.
         *
         * <p>Returns false when no scratch file could be created; the session
         * is untouched in that case, and the caller should carry on. This is
         * not a cache and not an error path: it is the difference between an
         * export holding one frame's planes and two.
         */
        public boolean suspend() {
            if (suspended) return true;
            suspended = nativeSuspendSession(handle) == 0;
            return suspended;
        }

        /** Why the last native call failed, or "" when it did not. */
        public static String lastError() {
            try { return nativeLastError(); } catch (Throwable t) { return ""; }
        }

        private static native String nativeLastError();

        /** Undo {@link #suspend}. A no-op when nothing was suspended. */
        public boolean resume() {
            if (!suspended) return true;
            suspended = nativeResumeSession(handle) == 0;
            return suspended;
        }

        public boolean isSuspended() { return suspended; }

        /**
         * Apply `ev` stops of auto-exposure on this session instead of letting
         * the meter decide.
         *
         * <p>Not the same thing as `exposure_compensation_ev`, even though both
         * are a factor of 2^ev. That field is applied after the highlight
         * rolloff; this one before it, in `film_prefix`, where the canvas'
         * meter does its work. Moving an export from one to the other is what
         * made a file look "as if the enlarger exposure never moved": on a
         * 20 MP frame the two differ by 2.1x in mean and 13x in the shadows.
         *
         * <p>Pair it with `auto_exposure = true` in the params: the engine
         * still gates the node on that flag.
         */
        public void pinAutoExposureEv(double ev) { nativePinAutoExposureEv(handle, ev); }

        /** Undo {@link #pinAutoExposureEv}; the meter decides again. */
        public void clearPinAutoExposureEv() { nativeClearPinAutoExposureEv(handle); }

        private boolean suspended;

        public int[] getDimensions() {
            return nativeGetSessionDimensions(handle);
        }

        public int[] getLastRenderInfo() {
            return nativeGetLastRenderInfo();
        }

        /** Renders `tier` and keeps the result alive. Returns {width, height}. */
        // The native render result is one buffer shared by every session, so a
        // second thread entering between renderBegin and copyArgbRange would
        // hand back another frame's dimensions. Rare, and it looks like a
        // randomly rotated or shifted picture rather than a crash.
        public int[] renderBegin(String tier) {
            synchronized (RENDER_LOCK) { return nativeRenderBegin(handle, tier, false); }
        }

        /**
         * Render `tier` over the session's cached negative: the whole film side
         * is skipped and only the print runs (`spk_reprint`).
         *
         * <p>Byte-identical to {@link #renderBegin(String)} when the negative is
         * current -- verified with `live_probe` group H, grain and glare off,
         * reprint == render on every parameter step. The engine drops that
         * cache itself whenever a shoot-layer field changes, so this cannot
         * bring back a stale negative; it just costs a full render that frame.
         *
         * <p>32 ms against 200 ms at an 800-pixel preview, which is the
         * difference between a slider that tracks and a slider that waits.
         */
        public int[] renderBegin(String tier, boolean reprint) {
            synchronized (RENDER_LOCK) { return nativeRenderBegin(handle, tier, reprint); }
        }

        /** Converts `rowCount` rows starting at `rowOffset` into opaque ARGB. */
        public int copyArgbRange(int[] dst, int rowOffset, int rowCount) {
            synchronized (RENDER_LOCK) { return nativeCopyArgbRange(dst, rowOffset, rowCount); }
        }

        /**
         * The size of the frame {@link #copyArgbRange} would read right now, or
         * null when there is none.
         *
         * <p>**The copy is not only a copy.** The view layer runs inside it, so
         * an optics-only edit is a re-read of the same engine pixels: the live
         * path asks this first and only renders when it answers null.
         */
        public int[] resultSize() {
            synchronized (RENDER_LOCK) { return nativeResultSize(); }
        }

        /** The decoded frame at `tier`, before the film. Keeps it alive for copyArgbRange. */
        public int[] exportSource(String tier) {
            synchronized (RENDER_LOCK) { return nativeExportSource(handle, tier); }
        }

        /**
         * The last render's progress JSON. `auto_exposure_ev` in it is the EV
         * the meter applied to this frame -- null when the meter was off. It is
         * the only way to tell "the render is dark" from "the render is dark
         * *because* the meter took 1.7 stops off it".
         */
        /**
         * **RFC-023's solver: the scene and the paper, fitted together.**
         *
         * <p>`spk_scene_latitude` measures the paper's own boundaries (a neutral
         * ramp through the real print, at this film, paper, filter and enlarger
         * setting) and the scene's robust extremes, then solves the knee and the
         * room that land the scene inside the medium. The reply carries
         * `fit.params_delta` -- exactly the `spk_set_params` payload -- and a
         * refused fit carries none, so it cannot be committed by accident.
         *
         * <p>Null when the engine refused; the caller keeps whatever curve it
         * had. The probe is cached on both sides (medium by the wire params,
         * scene by the meter key), so a repeat call is a few milliseconds.
         */
        public String sceneLatitude(String requestJson) {
            synchronized (RENDER_LOCK) { return nativeSceneLatitude(handle, requestJson); }
        }

        public String progressJson() {
            synchronized (RENDER_LOCK) { return nativeProgressJson(handle); }
        }

        /**
         * Where the render is, asked from another thread.
         *
         * **Deliberately not under `RENDER_LOCK`.** That lock is held for the
         * whole of a render, so taking it here would make the watchdog wait for
         * the very call it is watching -- it would return after the crash, not
         * before it. The engine side is a lock-free seqlock for exactly this
         * reason: 96 bytes, published with a release store, read under a
         * sequence check.
         *
         * Null when no consistent read was possible in three tries, which means
         * the render is crossing nodes quickly rather than sitting in one.
         */
        public String stageSnapshot() {
            if (handle == 0) return null;
            try { return nativeStageSnapshot(handle); } catch (Throwable t) { return null; }
        }

        /**
         * The renderer's own counters, read without the session lock.
         *
         * <p>{@link #progressJson()} cannot answer this while a render runs: it
         * takes `RENDER_LOCK`, which the render holds from `renderBegin` to
         * `renderEnd`, so a poll would return after the thing it was asking
         * about. The engine publishes the same numbers as atomics for exactly
         * this caller.
         *
         * <p>Returns `{fired, total, band, bands, cancelled, done}`; `bands == 0`
         * means the current run is not banded (show a dash, not "0 of 0").
         * Null when the session is gone.
         */
        public int[] progressTick() {
            if (handle == 0) return null;
            try { return nativeProgressTick(handle); } catch (Throwable t) { return null; }
        }

        /** Ask the engine to unwind at its next node or band boundary. */
        public void cancelRender() {
            if (handle == 0) return;
            try { nativeCancelRender(handle); } catch (Throwable ignored) { }
        }

        public void renderEnd() {
            synchronized (RENDER_LOCK) { nativeRenderEnd(); }
        }

        public SimResult render(String tier, int outWidth, int outHeight) {
            // If width/height are 0 (RAW session), we need to query the actual size
            if (outWidth <= 0 || outHeight <= 0) {
                // For RAW sessions, get params to find actual dimensions
                String params = getParams();
                // Parse width/height from params JSON
                // This is a fallback; normally caller should provide dimensions
                throw new IllegalArgumentException("outWidth/outHeight must be positive for RAW sessions; use getParams() to query dimensions first");
            }
            int bufSize = outWidth * outHeight * 4 * 2; // uint16 RGBA
            ByteBuffer buffer = ByteBuffer.allocateDirect(bufSize);
            double elapsedMs = nativeRenderToBuffer(handle, tier, buffer, outWidth, outHeight);
            if (elapsedMs < 0) throw new RuntimeException("Render failed");
            int[] info = nativeGetLastRenderInfo();
            int actualW = info[0];
            int actualH = info[1];
            int rowStride = info[2];
            return new SimResult(buffer, actualW, actualH, rowStride, elapsedMs);
        }

        /** Solve the print exposure / enlarger filter pack ("Process"). */
        public String solve(String target) {
            return nativeSolve(handle, target);
        }

        /** Only for a fresh, disposable session after its last solve. */
        public void markOneShotExport() { nativeMarkOneShotExport(handle); }

        /** Full-resolution render + JPEG write, all native. Returns {w, h, renderMs, totalMs}. */
        public int[] exportJpeg(String path, int quality, int stripRows, String tier) {
            return nativeExportJpeg(handle, path, quality, stripRows, tier);
        }

        /**
         * The print frame this export is to be placed on, or `null` to leave the
         * picture bare.
         *
         * <p>`print_frame` is fotufilm's 1:1 port of the official compositor and
         * it runs after image formation: the film strip, paper sheet, carrier
         * rebate, slide mount or posting canvas is drawn around a picture that
         * was already developed and printed. The seven gauges the Vulkan
         * engine never had -- Super 35, 16 mm, Super 8, 4x5 and the three
         * Instax cuts -- are exactly the ones it draws, so both engines share
         * one border from one table.
         *
         * <p>Process-wide and cleared by the next call: exports are
         * single-flight, and the default (`null`) is byte-for-byte the old
         * path.
         */
        public void setPrintFrame(String kind, String gauge, int frames, float margin,
                                  boolean showsPrint, String stock, boolean mediumFormatBack) {
            nativeSetPrintFrame(kind, gauge, frames, margin, showsPrint, stock, mediumFormatBack);
        }

        /**
         * Enable HDR's file: the same JPEG, plus the gain map that says how much
         * of the print's shoulder it left out (ISO 21496-1 / Ultra HDR 1.0).
         *
         * <p>The primary is written by the same encoder as {@link #exportJpeg},
         * so a reader without gain-map support sees the SDR export to the byte.
         * The curve is the session's own -- the engine measures the medium ramp
         * for this film, paper, filter and enlarger setting and the C++ derives
         * family A from it -- so Exp. Comp. and the enlarger move the highlights
         * the way they move the print.
         *
         * @return {width, height, renderMs, totalMs, mean16, peMilli, gainMilli,
         *         stripePermille, mapWritten}, where the last is 0 when the
         *         medium had no shoulder and a plain JPEG was written instead.
         */
        public int[] exportUltraHdr(String path, int quality, int stripRows, String tier) {
            return nativeExportUltraHdr(handle, path, quality, stripRows, tier, false, -1f);
        }

        /**
         * Ultra HDR whose gain map is <b>per pixel</b>: each sample is how far the
         * rendition went past the file (log2 of the largest channel), so a slide's
         * HDR scan can carry its headroom instead of a curve's one number per
         * code. {@code floor} is the map's minimum — the viewing condition — and
         * {@code -1} means "use the curve".
         */
        public int[] exportUltraHdrPixels(String path, int quality, int stripRows, String tier,
                                          float floor) {
            return nativeExportUltraHdr(handle, path, quality, stripRows, tier, true, floor);
        }

        /**
         * The session's own gain curve, for the screen.
         *
         * <p>`{256 log2 gains..., GainMapMin, GainMapMax}` or null when this
         * medium has no shoulder to give back. Exactly the table the exported
         * gain map is made from -- the preview and the file cannot disagree.
         */
        public float[] gainCurve(float headroomStops) {
            return nativeGainCurve(handle, headroomStops);
        }

        /**
         * The same render as 16-bit sRGB TIFF: no 8-bit quantisation, and the
         * profile is in the file rather than assumed by the reader. Returns
         * {width, height, renderMs, totalMs}.
         */
        public int[] exportTiff(String path, String tier) {
            synchronized (RENDER_LOCK) { return nativeExportTiff(handle, path, tier); }
        }

        /**
         * The same 16-bit file with the transfer curve left off, tagged linear sRGB.
         *
         * <p>Lightroom reads this as light rather than display codes, so its own tone mapping
         * and highlight recovery meet the render's real shoulder instead of a curve that has
         * already been applied once. The numbers are the same picture: the linear buffer and an
         * un-encoded display render agree to eight-bit quantization.
         */
        public int[] exportTiffLinear(String path, String tier) {
            synchronized (RENDER_LOCK) { return nativeExportTiffLinear(handle, path, tier); }
        }

        /**
         * The same render as a linear 16-bit DNG. Linear on purpose: a DNG
         * holds light, so Lightroom gets the whole ramp to develop instead of
         * a curve it would have to guess and invert.
         */
        public int[] exportDng(String path, String tier) {
            synchronized (RENDER_LOCK) { return nativeExportDng(handle, path, tier); }
        }

        @Override
        public void close() {
            final long h = handle;
            // Zero first: every caller that has not entered native code yet
            // now gets "session is null" instead of a released pointer.
            handle = 0;
            if (h != 0) nativeCloseSession(h);
        }

        /** For call sites that must not touch a closed session. */
        public boolean isClosed() { return handle == 0; }
    }

    public static class SimResult {
        public final ByteBuffer pixels; // little-endian uint16 RGBA
        public final int width;
        public final int height;
        public final int rowStridePx;
        public final double elapsedMs;

        SimResult(ByteBuffer pixels, int width, int height, int rowStridePx, double elapsedMs) {
            this.pixels = pixels;
            this.width = width;
            this.height = height;
            this.rowStridePx = rowStridePx;
            this.elapsedMs = elapsedMs;
        }

        SimResult(ByteBuffer pixels, int width, int height, double elapsedMs) {
            this(pixels, width, height, width, elapsedMs);
        }
    }

    // JNI methods
    private static native void nativeSetEnv(String name, String value);
    private static native long nativeCreateEngine(String resourcesDir);
    private static native void nativeDestroyEngine(long handle);
    /** The rebate's layout for whatever was rendered last: canvas, mm/px, gate quads. */
    private static native String nativeOverscanGeometry(long handle);

    /** The edge measurement on whatever the engine last rendered, or null.
     *  Same line `log_edge_profile` writes to the export's `.prog`; read-only. */
    private static native String nativeEdgeReport();
    private static native String nativeGetBuildInfo();
    private static native String nativeCapabilities(long handle);
    private static native String nativeMemoryReport(long handle);
    private static native long nativeTrimPool(long handle);
    private static native long nativeOpenJpegRows(long engineHandle, int width, int height, JpegBands reader);
    private static native long nativeOpenRawRows(long engineHandle, String filePath, int maxPixels, int[] outDims);
    private static native long nativeOpenOpaqueBitmap(long engineHandle, android.graphics.Bitmap bitmap);
    private static native void nativeMarkOneShotExport(long sessionHandle);
    private static native long nativeOpenSession(long engineHandle, long pixels, int width, int height, int channels, long pixelsBytes);
    /** The GPU as JSON: binding range, heaps, workgroup limits. */
    public String deviceProfile() { return nativeDeviceProfile(handle); }

    /**
     * What the driver supports, as JSON: the extension watchlist, the core
     * feature flags a kernel could branch on, the subgroup shape and the
     * compute limits.
     *
     * <p>`deviceProfile` answers "how big a frame may this device take"; this
     * answers "which code paths are legal on it". The pair is what a graphics
     * report needs before any other question makes sense -- `cooperative_matrix
     * is available` was measured to mean `not faster here`, so a rule that
     * turns it on has to name the device, not the extension.
     *
     * <p>Never null; `{}` when the engine is gone.
     */
    public String deviceCaps() { return nativeDeviceCaps(handle); }

    /**
     * Does this driver enforce the range it reports, or only say it?
     *
     * Nothing in the Vulkan API distinguishes the two: a descriptor whose
     * range exceeds {@code maxStorageBufferRange} updates without complaint
     * and the writes past the limit are dropped with no error at all. This
     * asks the engine to find out -- it allocates a buffer larger than the
     * reported range, binds the whole thing, and writes probes through it.
     *
     * @param needBytes the plane size we want; when the reported range
     *                  already covers it this returns immediately without
     *                  allocating anything.
     * @return JSON: reported_range, cap, probe_ok, effective_range, skipped,
     *         tiers[]. Never null; {@code "{}"} when the engine is gone.
     */
    public String probeCanary(long needBytes) { return nativeProbeCanary(handle, needBytes); }

    /** Stable code for an engine message, 0 for empty, 9000 for unrecognised. */
    public static int errorCode(String message) { ensureLoaded(); return nativeErrorCode(message); }

    /** Read this session's source capture fields, if it came from a RAW. */
    public static String rawExifJson(Session session) {
        return session == null ? "{}" : session.sourceExifJson();
    }

    /** The RAW decoder's own frame size, before the device cap shrank it. */
    public static int[] rawSourceSize() { ensureLoaded(); return nativeRawSourceSize(); }

    private native String nativeDeviceProfile(long engineHandle);
    private native String nativeDeviceCaps(long engineHandle);
    private static native int nativeErrorCode(String message);
    private static native int[] nativeRawSourceSize();
    private static native String nativeRawExifJson(long sessionHandle);
    private static native long nativeMaxPlaneBytes(long engineHandle);
    private static native String nativeProbeCanary(long engineHandle, long needBytes);

    private static native int nativeInstallCrashHandler(String path);

    /**
     * Gives the calling thread a signal-handler stack of its own.
     *
     * <p>`sigaltstack` is per-thread: the install above arms the thread that
     * runs it, and every other thread would have to unwind a fault on the
     * stack it just exhausted. That is why a crash on a render or an export
     * thread comes back with `reason=2 status=11` and no frames at all. Cheap
     * enough to call at the top of every long job.
     */
    /**
     * Which LibRaw is loaded, e.g. `0.22.2 omp=0`.
     *
     * <p>A crash report's `version=` is the build that *uploaded* it, so an
     * older build's crash arrives labelled with the newer one. Whether the
     * OpenMP runtime is linked into LibRaw is what actually tells the two
     * apart, and it is a fact of the loaded library, not of the report.
     */
    public static String rawLibInfo() {
        if (rawLibInfo == null) {
            String v = null;
            try { v = nativeRawLibInfo(); } catch (Throwable ignored) { }
            rawLibInfo = v == null ? "?" : v;
        }
        return rawLibInfo;
    }
    private static String rawLibInfo;
    private static native String nativeRawLibInfo();

    public static void armCrashStack() {
        try { nativeArmCrashStack(); } catch (Throwable ignored) { }
    }

    private static native void nativeArmCrashStack();
    /** The RAW's own dimensions from its header. Does not decode. */
    private static native int[] nativeRawDimensions(String path);

    /**
     * How big the file is, asked before it is unpacked so the import can tell
     * the user what it will cost. Null when the container cannot be read.
     */
    public static int[] rawDimensions(String path) {
        try { return nativeRawDimensions(path); } catch (Throwable t) { return null; }
    }

    private static native long nativeOpenRawSession(long engineHandle, String filePath, String paramsJson,
                                                    int maxPixels, int maxLongEdge);
    private static native long nativeOpenRawSessionTuned(long engineHandle, String filePath, String paramsJson,
                                                         int maxPixels, int maxLongEdge, float[] mul);
    private static native void nativeSetViewAdjust(double[] values);
    private static native void nativeSetGlow(boolean on, int style, float amount, float range,
                                             float spread, float warmth,
                                             float direction, float softness);
    private static native int nativeApplyGlow(int[] argb, int w, int h);
    private static native String[] nativeGlowStyles();
    private static native void nativeSetViewCurves(double[] packed);
    private static native void nativeSetSourceDisplayEv(double ev, boolean autoLevel);
    private static native void nativeSetExportExif(String make, String model, String datetime,
                                                   String shutter, String aperture, String iso, String focal);
    private static native String nativeReadJpegExif(byte[] head);
    private static native void nativeSetExportGps(String line);
    private static native float[] nativeRawMulForKelvin(long sessionHandle, double kelvin, double tint);

    /**
     * The DNG display profile, as [baselineEV, x0, y0, x1, y1, ...].
     *
     * Null when the file ships no {@code ProfileToneCurve} -- which is the case
     * for camera DNGs, NEF and RAF. The canvas uses it to show a phone's raw
     * the way the phone asked for it; the engine never sees it.
     */
    public static float[] sourceDisplayProfile(String path) {
        try { return nativeSourceDisplayProfile(path); } catch (Throwable t) { return null; }
    }
    private static native float[] nativeSourceDisplayProfile(String path);

    /** Canvas-only: apply a vendor tone curve, or null to clear it. */
    public static void setSourceToneCurve(float[] profile) {
        try { nativeSetSourceToneCurve(profile); } catch (Throwable ignored) { }
    }
    private static native void nativeSetSourceToneCurve(float[] profile);

    /** The optical page's continuous controls, in the kernel's own order. */
    public static void setViewAdjust(double[] values) {
        try { nativeSetViewAdjust(values); } catch (Throwable ignored) { }
    }

    // ---------------------------------------------------------------- glow
    //
    // Lightroom's five glow styles, reimplemented from its own binary and
    // calibrated against its exports ('lrglow.cpp'). The pass runs on the
    // finished picture -- after the film and after the view layer -- which is
    // where Lightroom puts it. It is a screen-space operation on opaque ARGB,
    // so the caller hands it a pixel array rather than asking the engine for a
    // result: the engine's own pipeline knows nothing about it.
    //
    // Five parameters, Lightroom's names and ranges:
    //   style   0 = Diffusion (漫射), 1 = Bloom (光华), 2 = Halation (光晕),
    //           3 = Motion (动感), 4 = Streak (拖影). Lightroom's UI order is
    //           Bloom, Diffusion, Halation, Motion -- `glowStyleNames()` follows
    //           the enum, and the panel maps the other way.
    //   amount  0..1   (UI 0..100)   how much of the glow is mixed in
    //   range   0..1   (UI 0..100)   how bright a pixel must be to feed it
    //   spread  0..1   (UI 0..100)   how far it reaches
    //   warmth -1..1   (UI -100..100) blue -> neutral -> amber
    public static void setGlow(boolean on, int style, float amount, float range,
                               float spread, float warmth,
                               float direction, float softness) {
        try {
            nativeSetGlow(on, style, amount, range, spread, warmth, direction, softness);
        } catch (Throwable ignored) { }
    }

    /**
     * Applies the configured glow in place on {@code argb}.
     *
     * @return 1 applied, 0 off (or amount is zero), -1 bad arguments,
     *         -2 out of memory. Any negative value means the array was left
     *         untouched, so a caller can safely ignore the failure and keep
     *         the un-glowed picture.
     */
    public static int applyGlow(int[] argb, int w, int h) {
        if (argb == null || w <= 0 || h <= 0) return -1;
        try { return nativeApplyGlow(argb, w, h); } catch (Throwable t) { return -1; }
    }

    /**
     * Writes an ARGB_8888 bitmap as a JPEG through the export writer.
     *
     * <p>This exists for the one picture the app did not render: 原图. It goes
     * through the same encoder a print does -- 4:4:4 chroma, sRGB ICC, Exif --
     * and picks up the glow pass on the way in, so "export the original" is the
     * file the canvas was showing. Eight bits in, eight bits out: nothing here
     * invents precision the source never had.
     *
     * @return false when the bitmap cannot be read or the file cannot be written.
     */
    public static boolean writeBitmapJpeg(Bitmap bmp, String path, int quality) {
        if (bmp == null || path == null) return false;
        try { return nativeWriteBitmapJpeg(bmp, path, quality); }
        catch (Throwable t) { return false; }
    }

    private static native boolean nativeWriteBitmapJpeg(Bitmap bmp, String path, int quality);

    /** The five style names, indexed by the {@code style} argument. */
    public static String[] glowStyleNames() {
        try { return nativeGlowStyles(); } catch (Throwable t) { return null; }
    }

    /** Five tone curves, eight control points each, as (x, y) pairs. */
    public static void setViewCurves(double[] packed) {
        try { nativeSetViewCurves(packed); } catch (Throwable ignored) { }
    }

    /**
     * Display-only exposure for the "original" side; never touches an export.
     *
     * {@code autoLevel} is the old behaviour: put this frame's median on sRGB
     * mid-grey and lift the encoded shadows. False shows the decode as
     * measured -- which is what Lightroom's canvas does, and what the label
     * "RAW 原始数据（未调色）" promises.
     */
    public static void setSourceDisplayEv(double ev, boolean autoLevel) {
        try { nativeSetSourceDisplayEv(ev, autoLevel); } catch (Throwable ignored) { }
    }

    // The pixels and their actual dimensions may not exist yet. The worker's
    // writer fills its own dimensions (including crop/print-frame) at encode.
    public static void setExportCapture(byte[] app1) {
        if (!nativeSetExportCapture(app1)) throw new IllegalArgumentException("invalid export capture EXIF");
    }

    private static native boolean nativeSetExportCapture(byte[] app1);

    /** Source EXIF for the next export; empty strings mean "do not write". */
    public static void setExportExif(String make, String model, String datetime,
                                     String shutter, String aperture, String iso, String focal) {
        try { nativeSetExportExif(make, model, datetime, shutter, aperture, iso, focal); }
        catch (Throwable ignored) { }
    }

    /**
     * The position for the next export, as {@code lat,lon,alt,below,time,date}.
     *
     * <p>Separate from {@link #setExportExif} because it comes from a **different
     * file**: a raw carries no GPS, and the JPEG the camera wrote beside it does.
     * Call it after that method -- which resets the whole struct -- and pass an
     * empty string when there is no fix.
     */
    public static void setExportGps(String line) {
        try { nativeSetExportGps(line == null ? "" : line); } catch (Throwable ignored) { }
    }

    /**
     * The Exif APP1 the **first** engine writes, for a file the second one encoded.
     *
     * <p>{@code ffc_encode} carries the source camera's own record through, and
     * that block is the only metadata difference left between the two engines'
     * exports -- one is read as a motion photo by every reader tested, the other
     * is not. Building the block here, from the same C++ that writes the first
     * engine's, is what makes them the same bytes rather than merely similar.
     *
     * <p>Returns the complete segment (marker, length, "Exif\0\0", TIFF), ready
     * for {@code JpegExif.inject}; null when the library is not loaded.
     */
    public static byte[] buildExifSegment(int width, int height) {
        try { return nativeBuildExifSegment(width, height); }
        catch (Throwable t) { return null; }
    }

    private static native byte[] nativeBuildExifSegment(int width, int height);


    /** The source JPEG's own EXIF, seven fields; empty strings when unreadable. */
    public static String[] readJpegExif(byte[] head) {
        final String[] out = {"", "", "", "", "", "", ""};
        try {
            final String joined = nativeReadJpegExif(head);
            if (joined == null || joined.isEmpty()) return out;
            final String[] parts = joined.split("\u0001", -1);
            for (int i = 0; i < 7 && i < parts.length; ++i) out[i] = parts[i] == null ? "" : parts[i];
        } catch (Throwable ignored) { }
        return out;
    }

    /** Channel gains for a blackbody at {@code kelvin}; null when the sensor has no matrix. */
    public static float[] rawMulForKelvin(Session session, double kelvin, double tint) {
        if (session == null) return null;
        try { return nativeRawMulForKelvin(session.handle, kelvin, tint); }
        catch (Throwable t) { return null; }
    }
    private static native void nativeCloseSession(long sessionHandle);
    private static native void nativeSetParams(long sessionHandle, String paramsJson);
    private static native String nativeGetParams(long sessionHandle);
    private static native String nativeProgressJson(long sessionHandle);
    private static native String nativeSceneLatitude(long sessionHandle, String requestJson);

    private static native String nativeStageSnapshot(long sessionHandle);
    private static native int[] nativeProgressTick(long sessionHandle);
    private static native void nativeCancelRender(long sessionHandle);

    /**
     * **Marks the frame the live path is about to draw.**
     *
     * <p>`nativeCopyArgbRange` returns `0` instead of pixels when this counter
     * has moved since the frame was announced: the parameter set that frame was
     * rendered for is no longer the one on screen, and its view-layer pass is
     * the most expensive part of a drag frame. Java reads `0` as "abandoned",
     * not as an error -- the frame that superseded it is already in the queue.
     */
    public static void nativeBeginLiveGeneration() {
        try { beginLiveGeneration(); } catch (Throwable ignored) { }
    }

    private static native void beginLiveGeneration();
    private static native int[] nativeGetSessionDimensions(long sessionHandle);
    private static native double nativeRenderToBuffer(long sessionHandle, String tier, ByteBuffer outBuffer, int outWidth, int outHeight);
    private static native int nativeGetLastRowStride();
    private static native int[] nativeGetLastRenderInfo();
    private static native int[] nativeRenderBegin(long sessionHandle, String tier, boolean reprint);
    private static native int[] nativeExportSource(long sessionHandle, String tier);
    private static native int nativeCopyArgbRange(int[] dst, int rowOffset, int rowCount);
    private static native int[] nativeResultSize();
    private static native void nativeRenderEnd();
    private static native int[] nativeExportJpeg(long handle, String path, int quality, int stripRows, String tier);
    private static native void nativeSetPrintFrame(String kind, String gauge, int frames, float margin,
                                                  boolean showsPrint, String stock, boolean mediumFormatBack);
    private static native int[] nativeExportUltraHdr(long handle, String path, int quality, int stripRows, String tier,
                                                      boolean perPixel, float gainFloor);
    private static native float[] nativeGainCurve(long handle, float headroomStops);

    /**
     * The SDR bitmap, rewritten as an HDR one: linear light times
     * `2^(gain * weight)` a pixel, in an `RGBA_F16` bitmap.
     *
     * <p>Both bitmaps must be the same size; `dst` must be
     * `Bitmap.Config.RGBA_F16` (its `ColorSpace` is the caller's business --
     * EXTENDED_SRGB is linear, which is what the numbers are). Returns 1 on
     * success and a negative step number otherwise; never throws.
     */
    public static int hdrPreview(android.graphics.Bitmap src, android.graphics.Bitmap dst,
                                 float[] curve, float weight, float[] statsOut) {
        return nativeHdrPreview(src, dst, curve, weight, statsOut);
    }

    /**
     * How far above its own SDR value every pixel is declared to sit, in stops.
     *
     * <p>0 gives back the paper's shoulder and moves nothing else; 2.0 puts the
     * print's white at 13x SDR white on a full-headroom panel, which is a light
     * bulb rather than a photograph. The export and the screen take this same
     * number, so they cannot disagree.
     */
    public static void setHdrFloor(float stops) { nativeSetHdrFloor(stops); }

    private static native void nativeSetHdrFloor(float stops);

    /**
     * A finished JPEG plus an ISO 21496-1 gain map, written beside it.
     *
     * <p>The primary is copied byte for byte -- its Exif, its ICC, its own
     * encoding -- so a reader without gain-map support shows exactly the file
     * the export would have written. Returns `{1, bytes}`; throws with the
     * reason when the container cannot be assembled.
     */
    public static int[] wrapUltraHdr(String primaryPath, String outPath, float[] curve) {
        return nativeWrapUltraHdr(primaryPath, outPath, curve);
    }

    private static native int[] nativeWrapUltraHdr(String primaryPath, String outPath,
                                                   float[] curve);

    /**
     * **A print on a lit panel.** The SDR bitmap, rewritten as what comes out
     * of the light box: `I = backlight * Y^(p-1)` a channel, i.e. Beer-Lambert
     * over the film's own density. `dst` must be `Bitmap.Config.RGBA_F16` of
     * the same size; returns 1 on success, a negative step otherwise.
     */
    public static int transilluminate(android.graphics.Bitmap src, android.graphics.Bitmap dst,
                                      float backlight, float p) {
        return nativeTransilluminate(src, dst, backlight, p);
    }

    /**
     * Fill a half-float bitmap with one **linear** colour (values above 1 are
     * the point). The panel is a source, not a blend: an opaque fill drawn over
     * the layer is the one formulation that cannot come out as grey.
     */
    public static int fillHalf(android.graphics.Bitmap dst, float r, float g, float b) {
        return nativeFillHalf(dst, r, g, b);
    }

    private static native int nativeFillHalf(android.graphics.Bitmap dst,
                                             float r, float g, float b);

    private static native int nativeTransilluminate(android.graphics.Bitmap src,
                                                    android.graphics.Bitmap dst,
                                                    float backlight, float p);

    private static native int nativeHdrPreview(android.graphics.Bitmap src,
                                               android.graphics.Bitmap dst,
                                               float[] curve, float weight,
                                               float[] statsOut);
    private static native int[] nativeExportTiff(long handle, String path, String tier);
    private static native int[] nativeExportTiffLinear(long handle, String path, String tier);
    private static native int[] nativeExportDng(long handle, String path, String tier);
    private static native String nativeSolve(long handle, String target);

    // Residency, for the export path: a whole frame's plane written to a
    // scratch file and given back. Refused (non-zero) when the host named no
    // writable scratch directory, which leaves the session as it was.
    // The EV a second session must reproduce without metering again.
    private static native void nativePinAutoExposureEv(long sessionHandle, double ev);
    private static native void nativeClearPinAutoExposureEv(long sessionHandle);

    private static native int nativeSuspendSession(long sessionHandle);
    private static native int nativeResumeSession(long sessionHandle);
}
