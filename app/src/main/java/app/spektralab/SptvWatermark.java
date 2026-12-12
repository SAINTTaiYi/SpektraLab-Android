package app.spektralab;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.LruCache;

/**
 * SPTV 13 广电级趣味新闻水印.
 *
 * <p>Ported 1:1 from the browser prototype
 * ({@code spektralab_sptv_watermark_v2.html}): the four bespoke vector glyphs,
 * the supersampled hollow double-line ribbon, the frosted {@code 13} capsule,
 * the live badge and the lower-third. Everything is drawn in the photograph's
 * own pixel space and scaled by one normalised unit {@code u}, so the preview
 * (a View canvas) and the export (a software Bitmap canvas) are the same
 * drawing code at different resolutions.
 *
 * <p>**No system font is used for the wordmark.** S/P/T/V are hand-built
 * {@link Path}s in a 72-unit box, exactly as the prototype's
 * {@code buildGlyphPath()} lays them out, with the same -15.5 degree
 * broadcast slant and the same tight kerning.
 */
public final class SptvWatermark {

    private SptvWatermark() { }

    /* ------------------------------------------------------------------ */
    /* 1. 文案预设                                                          */
    /* ------------------------------------------------------------------ */

    public static final String[] PRESET_IDS = {"classic", "spektralab", "citywalk"};
    public static final String[] PRESET_LABELS = {"经典联播", "SpektraLab", "城市漫游"};

    public static void applyPreset(Config c, String key) {
        if (c == null || key == null) return;
        if ("spektralab".equals(key)) {
            c.preset = "spektralab";
            c.channel = "01";
            c.sub = "胶片";
            c.liveText = "显影";
            c.progZh = "胶片联播";
            c.progEn = "SPEKTRALAB";
            c.time = "星期五  22:01";
            c.cat = "胶卷档案·显影实录";
            c.headline = "银盐颗粒激发新活力 经典胶片焕发新魅力";
            c.ticker = "35mm · f/2.0 · 1/125s · ISO 800 · CineStill 800T 实时光谱渲染完成。";
            c.more = "更多配方，敬请关注";
        } else if ("citywalk".equals(key)) {
            c.preset = "citywalk";
            c.channel = "05";
            c.sub = "纪实";
            c.liveText = "实拍";
            c.progZh = "光影联播";
            c.progEn = "CITY ARCHIVE";
            c.time = "星期五  18:24";
            c.cat = "城市观察·落日实拍";
            c.headline = "晚霞天际线刷新颜值 街头光影定格城市瞬间";
            c.ticker = "今日光照条件良好，建议携带 35mm 镜头出门扫街拍摄。";
            c.more = "更多样片，敬请关注";
        } else {
            c.preset = "classic";
            c.channel = "13";
            c.sub = "新闻";
            c.liveText = "直播";
            c.progZh = "新闻联播";
            c.progEn = "XINWEN LIANBO";
            c.time = "星期五  20:03";
            c.cat = "各地新貌·城市发展";
            c.headline = "文旅融合激发新活力 传统文化焕发新魅力";
            c.ticker = "今年以来，我国经济运行总体平稳，高质量发展扎实推进。";
            c.more = "更多资讯，敬请关注";
        }
    }

    /** Everything the watermark needs, independent of the Activity's Look. */
    public static final class Config {
        public boolean on = false;
        public String preset = "classic";
        /** classic | hd | redp */
        public String style = "classic";
        /** thin | standard | bold */
        public String wall = "standard";
        public float alpha = 0.93f;
        public float scale = 1.0f;
        /** 广电质感融合: subtle 1080p softness. */
        public boolean broadcast = true;
        public boolean bug = true, live = true, bar = true;

        public String channel = "13";
        public String sub = "新闻";
        public String liveText = "直播";
        public String time = "星期五  20:03";
        public String cat = "各地新貌·城市发展";
        public String headline = "文旅融合激发新活力 传统文化焕发新魅力";
        public String ticker = "今年以来，我国经济运行总体平稳，高质量发展扎实推进。";
        public String more = "更多资讯，敬请关注";
        public String progZh = "新闻联播";
        public String progEn = "XINWEN LIANBO";

        public Config copy() {
            final Config o = new Config();
            o.on = on; o.preset = preset; o.style = style; o.wall = wall;
            o.alpha = alpha; o.scale = scale; o.broadcast = broadcast;
            o.bug = bug; o.live = live; o.bar = bar;
            o.channel = channel; o.sub = sub; o.liveText = liveText; o.time = time;
            o.cat = cat; o.headline = headline; o.ticker = ticker; o.more = more;
            o.progZh = progZh; o.progEn = progEn;
            return o;
        }
    }

    /** The three faces the app already loaded (Inter / IBMPlexMono / OPPO Sans). */
    public static final class Fonts {
        public final Typeface han, latin, latinSemi, latinBold, mono;

        public Fonts(Typeface han, Typeface latin, Typeface latinSemi,
                     Typeface latinBold, Typeface mono) {
            this.han = han;
            this.latin = latin;
            this.latinSemi = latinSemi;
            this.latinBold = latinBold;
            this.mono = mono;
        }
    }

    /* ------------------------------------------------------------------ */
    /* 2. 台标参数（72 单位坐标系）                                          */
    /* ------------------------------------------------------------------ */

    /** Normalised to a 72-unit glyph height; matches ~2.8 px at 1080p. */
    private static final float WALL_THIN = 2.85f;
    private static final float WALL_STANDARD = 3.75f;
    private static final float WALL_BOLD = 4.85f;

    private static final float SPTV_TOTAL_W = 251.5f;
    private static final float SPTV_H = 72f;
    private static final float SPTV_SKEW = -0.277f; // -15.5 degrees forward slant

    private static final float[] LAYOUT_X = {0f, 67.5f, 127.0f, 185.5f};
    private static final char[] LAYOUT_CH = {'S', 'P', 'T', 'V'};

    /* ------------------------------------------------------------------ */
    /* 3. 四个自建字形                                                       */
    /* ------------------------------------------------------------------ */

    private static final Path S, P, T, V;

    static {
        S = buildGlyph('S');
        P = buildGlyph('P');
        T = buildGlyph('T');
        V = buildGlyph('V');
    }

    /**
     * Builds one of the four bespoke broadcast glyphs in a 72-unit box.
     * Coordinates are copied from the prototype's {@code buildGlyphPath()};
     * each path is EVEN_ODD so P's counter is a real hole.
     */
    private static Path buildGlyph(char letter) {
        final Path p = new Path();
        if (letter == 'S') {
            p.moveTo(60f, 0f);
            p.lineTo(19f, 0f);
            p.cubicTo(6.5f, 0f, 0f, 7.2f, 0f, 18.5f);
            p.lineTo(0f, 23.5f);
            p.cubicTo(0f, 34.5f, 6.8f, 41.5f, 19.5f, 41.5f);
            p.lineTo(44.5f, 41.5f);
            p.cubicTo(47.8f, 41.5f, 49.5f, 43.2f, 49.5f, 46.5f);
            p.lineTo(49.5f, 51.5f);
            p.cubicTo(49.5f, 54.8f, 47.8f, 56.5f, 44.5f, 56.5f);
            p.lineTo(2f, 56.5f);
            p.lineTo(2f, 72f);
            p.lineTo(45f, 72f);
            p.cubicTo(57.5f, 72f, 64f, 64.8f, 64f, 53.5f);
            p.lineTo(64f, 46.0f);
            p.cubicTo(64f, 34.5f, 57.2f, 27.5f, 44.5f, 27.5f);
            p.lineTo(19.5f, 27.5f);
            p.cubicTo(16.2f, 27.5f, 14.5f, 25.8f, 14.5f, 22.5f);
            p.lineTo(14.5f, 19.5f);
            p.cubicTo(14.5f, 16.2f, 16.2f, 14.5f, 19.5f, 14.5f);
            p.lineTo(60f, 14.5f);
            p.close();
        } else if (letter == 'P') {
            // Outer silhouette
            p.moveTo(0f, 0f);
            p.lineTo(43f, 0f);
            p.cubicTo(55.8f, 0f, 62f, 7.5f, 62f, 19.5f);
            p.lineTo(62f, 27.5f);
            p.cubicTo(62f, 39.5f, 55.8f, 47f, 43f, 47f);
            p.lineTo(17f, 47f);
            p.lineTo(17f, 72f);
            p.lineTo(0f, 72f);
            p.close();
            // Counter (even-odd hole)
            p.moveTo(17f, 14.5f);
            p.lineTo(40.5f, 14.5f);
            p.cubicTo(44.2f, 14.5f, 46f, 16.5f, 46f, 20.5f);
            p.lineTo(46f, 26.5f);
            p.cubicTo(46f, 30.5f, 44.2f, 32.5f, 40.5f, 32.5f);
            p.lineTo(17f, 32.5f);
            p.close();
        } else if (letter == 'T') {
            p.moveTo(0f, 0f);
            p.lineTo(62f, 0f);
            p.lineTo(62f, 15.5f);
            p.lineTo(39.5f, 15.5f);
            p.lineTo(39.5f, 72f);
            p.lineTo(22.5f, 72f);
            p.lineTo(22.5f, 15.5f);
            p.lineTo(0f, 15.5f);
            p.close();
        } else {
            p.moveTo(0f, 0f);
            p.lineTo(18.5f, 0f);
            p.lineTo(33f, 50.5f);
            p.lineTo(47.5f, 0f);
            p.lineTo(66f, 0f);
            p.lineTo(43.5f, 72f);
            p.lineTo(22.5f, 72f);
            p.close();
        }
        p.setFillType(Path.FillType.EVEN_ODD);
        return p;
    }

    private static Path glyphAt(int i) {
        switch (i) {
            case 0: return S;
            case 1: return P;
            case 2: return T;
            default: return V;
        }
    }

    /* ------------------------------------------------------------------ */
    /* 4. 超采样双线镂空字标                                                */
    /* ------------------------------------------------------------------ */

    /** One baked, supersampled SPTV ribbon plus the padding it carries. */
    private static final class Gem {
        Bitmap bmp;
        /** Padding inside the bitmap, in *destination* pixels. */
        float padX, padY;
        /** The whole bitmap's size once painted, in destination pixels. */
        float drawW, drawH;
    }

    private static final LruCache<String, Gem> GEMS =
            new LruCache<String, Gem>(18 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Gem g) {
                    return g.bmp == null ? 0 : g.bmp.getByteCount();
                }
                @Override protected void entryRemoved(boolean evicted, String key,
                                                      Gem old, Gem now) {
                    if (old != null && old.bmp != null && !old.bmp.isRecycled()) old.bmp.recycle();
                }
            };

    private static float wallOf(String key) {
        if ("thin".equals(key)) return WALL_THIN;
        if ("bold".equals(key)) return WALL_BOLD;
        return WALL_STANDARD;
    }

    private static Gem spv(float targetH, String style, String wallKey) {
        final String key = Math.round(targetH * 10f) + ":" + style + ":" + wallKey;
        final Gem hit = GEMS.get(key);
        if (hit != null) return hit;

        final float superScale = 3.5f;
        final float unit = (targetH / SPTV_H) * superScale;
        final float wall = wallOf(wallKey);
        final float padNormX = 28f, padNormY = 14f;
        final int bw = Math.max(2, (int) Math.ceil((SPTV_TOTAL_W + padNormX * 2f) * unit));
        final int bh = Math.max(2, (int) Math.ceil((SPTV_H + padNormY * 2f) * unit));

        final Gem gem = new Gem();
        final Bitmap out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        final Canvas oc = new Canvas(out);
        final float tx = (padNormX + SPTV_H * Math.abs(SPTV_SKEW)) * unit;
        final float ty = padNormY * unit;

        if ("redp".equals(style)) {
            oc.save();
            oc.translate(tx, ty);
            oc.skew(SPTV_SKEW, 0f);
            oc.scale(unit, unit);
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (int i = 0; i < 4; ++i) {
                oc.save();
                oc.translate(LAYOUT_X[i], 0f);
                final Paint.Style style0 = Paint.Style.FILL;
                p.setStyle(style0);
                if (LAYOUT_CH[i] == 'P') {
                    p.setShader(new LinearGradient(0f, 0f, 0f, SPTV_H,
                            new int[]{0xFFF42A32, 0xFFE61A23, 0xFFB50E16},
                            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                } else {
                    p.setShader(new LinearGradient(0f, 0f, 0f, SPTV_H,
                            new int[]{0xFFFFFFFF, 0xFFF1F5FA, 0xFFD8E1EC},
                            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                }
                oc.drawPath(glyphAt(i), p);
                oc.restore();
            }
            oc.restore();
        } else {
            final boolean hd = "hd".equals(style);
            final float effWall = hd ? wall * 0.90f : wall;

            // Step 1: solid white silhouette
            final Bitmap outer = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            final Canvas co = new Canvas(outer);
            co.save();
            co.translate(tx, ty);
            co.skew(SPTV_SKEW, 0f);
            co.scale(unit, unit);
            final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(0xFFFFFFFF);
            for (int i = 0; i < 4; ++i) {
                co.save();
                co.translate(LAYOUT_X[i], 0f);
                co.drawPath(glyphAt(i), white);
                co.restore();
            }
            co.restore();

            // Step 2: uniformly eroded cavity (outer minus 2*wall stroke)
            final Bitmap inner = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            final Canvas ci = new Canvas(inner);
            ci.drawBitmap(outer, 0f, 0f, null);
            ci.save();
            ci.translate(tx, ty);
            ci.skew(SPTV_SKEW, 0f);
            ci.scale(unit, unit);
            final Paint erode = new Paint(Paint.ANTI_ALIAS_FLAG);
            erode.setStyle(Paint.Style.STROKE);
            erode.setStrokeJoin(Paint.Join.ROUND);
            erode.setStrokeCap(Paint.Cap.ROUND);
            erode.setStrokeWidth(effWall * 2f);
            erode.setColor(0xFF000000);
            erode.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            for (int i = 0; i < 4; ++i) {
                ci.save();
                ci.translate(LAYOUT_X[i], 0f);
                ci.drawPath(glyphAt(i), erode);
                ci.restore();
            }
            ci.restore();

            // Step 3: the closed ribbon wall = outer - inner
            final Bitmap ribbon = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            final Canvas cr = new Canvas(ribbon);
            cr.drawBitmap(outer, 0f, 0f, null);
            final Paint cut = new Paint();
            cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            cr.drawBitmap(inner, 0f, 0f, cut);
            final Paint metal = new Paint();
            metal.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
            metal.setShader(new LinearGradient(0f, padNormY * unit, 0f,
                    (padNormY + SPTV_H) * unit,
                    new int[]{0xFFFFFFFF, 0xFFF1F5FA, 0xFFDCE4EE},
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            cr.drawRect(0f, 0f, bw, bh, metal);

            // Step 4: smoked translucent cavity tint
            final Bitmap smoked = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            final Canvas cs = new Canvas(smoked);
            cs.drawBitmap(inner, 0f, 0f, null);
            final Paint smoke = new Paint();
            smoke.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
            smoke.setColor(hd ? 0x330C182C : 0x4D0C182C);
            cs.drawRect(0f, 0f, bw, bh, smoke);

            // Step 5a: hairline dark contrast edge
            oc.save();
            oc.translate(tx, ty);
            oc.skew(SPTV_SKEW, 0f);
            oc.scale(unit, unit);
            final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeJoin(Paint.Join.ROUND);
            // **1.6 user units, exactly the prototype's number.** It is
            // applied inside the 72-unit transform, so it already carries the
            // supersampling factor; scaling it again made the edge twice as
            // thick as the design.
            edge.setStrokeWidth(1.6f);
            edge.setColor(hd ? 0x4208101C : 0x5B08101C);
            for (int i = 0; i < 4; ++i) {
                oc.save();
                oc.translate(LAYOUT_X[i], 0f);
                oc.drawPath(glyphAt(i), edge);
                oc.restore();
            }
            oc.restore();

            // Step 5b/5c: smoked cavity then crisp ribbon
            oc.drawBitmap(smoked, 0f, 0f, null);
            oc.drawBitmap(ribbon, 0f, 0f, null);

            outer.recycle();
            inner.recycle();
            ribbon.recycle();
            smoked.recycle();
        }

        // Step 6: **the drop shadow is baked in.** A hardware View canvas
        // ignores `setShadowLayer` on a bitmap, so drawing the shadow at paint
        // time would make the preview cleaner than the export. Here it is part
        // of the sprite, on a software canvas, and both paths carry it.
        final float blur = SPTV_H * 0.19f * unit;
        final float offY = SPTV_H * 0.055f * unit;
        final int margin = (int) Math.ceil(blur * 1.8f);
        final int ow = bw + margin * 2, oh = bh + margin * 2;
        final Bitmap shadowed = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        final Canvas sc = new Canvas(shadowed);
        final Paint sh = new Paint(Paint.FILTER_BITMAP_FLAG);
        sh.setColorFilter(new PorterDuffColorFilter(0x8A000000, PorterDuff.Mode.SRC_IN));
        sh.setMaskFilter(new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL));
        sc.drawBitmap(out, margin, margin + offY, sh);
        sc.drawBitmap(out, margin, margin, new Paint(Paint.FILTER_BITMAP_FLAG));
        out.recycle();

        gem.bmp = shadowed;
        gem.padX = padNormX * (targetH / SPTV_H) + margin / superScale;
        gem.padY = padNormY * (targetH / SPTV_H) + margin / superScale;
        gem.drawW = ow / superScale;
        gem.drawH = oh / superScale;
        GEMS.put(key, gem);
        return gem;
    }

    /* ------------------------------------------------------------------ */
    /* 5. 文本与几何小工具                                                  */
    /* ------------------------------------------------------------------ */

    private static void setText(Paint p, Typeface face, float size, int color,
                                boolean bold, Paint.Align align) {
        p.setTypeface(face);
        p.setTextSize(Math.max(1f, size));
        p.setColor(color);
        p.setFakeBoldText(bold);
        p.setTextAlign(align);
        p.setStyle(Paint.Style.FILL);
        p.setAntiAlias(true);
        p.setShader(null);
        p.setXfermode(null);
        p.setMaskFilter(null);
    }

    private static float midBaseline(Paint p, float y) {
        return y - (p.ascent() + p.descent()) * 0.5f;
    }

    private static float topBaseline(Paint p, float y) {
        return y - p.ascent();
    }

    private static void roundRect(Canvas c, float x, float y, float w, float h, float r, Paint p) {
        final float rad = Math.min(r, Math.min(w, h) * 0.5f);
        c.drawRoundRect(new RectF(x, y, x + w, y + h), rad, rad, p);
    }

    private static String spaced(String s) {
        if (s == null || s.isEmpty()) return "";
        final StringBuilder b = new StringBuilder(s.length() * 3);
        for (int i = 0; i < s.length(); ++i) {
            if (i > 0) b.append("   ");
            b.append(s.charAt(i));
        }
        return b.toString();
    }

    /** 1 dp-ish dark outline behind white type, so it reads on a white cloud. */
    private static void outlinedText(Canvas c, String text, float x, float baseline,
                                     Paint fill, float outline, int outlineColor) {
        final Paint o = new Paint(fill);
        o.setStyle(Paint.Style.STROKE);
        o.setStrokeWidth(outline);
        o.setColor(outlineColor);
        o.setFakeBoldText(true);
        c.drawText(text, x, baseline, o);
        c.drawText(text, x, baseline, fill);
    }

    /* ------------------------------------------------------------------ */
    /* 6. 主入口                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * Draws the whole watermark into a canvas whose photograph is
     * {@code w x h} pixels. Both the preview and the export call this.
     */
    public static void draw(Canvas c, float w, float h, Config cfg, Fonts f) {
        if (c == null || cfg == null || !cfg.on || w <= 0f || h <= 0f) return;
        final boolean portrait = h > w * 1.05f;
        final float u = (portrait ? w * 1.24f : w) * clampScale(cfg.scale);

        if (cfg.bug) {
            drawStationBug(c, w * 0.046f, h * 0.042f, u * 0.0275f, cfg, f, w, h);
        }
        if (cfg.live && cfg.liveText != null && !cfg.liveText.trim().isEmpty()) {
            final float liveH = u * 0.041f;
            final float liveW = liveWidth(cfg.liveText.trim(), liveH, f);
            drawLiveBadge(c, w * (1f - 0.045f) - liveW, h * 0.046f, liveH, cfg, f, w, h);
        }
        if (cfg.bar) {
            drawLowerThird(c, w, h, u, cfg, f);
        }
    }

    private static float clampScale(float s) {
        if (Float.isNaN(s)) return 1f;
        return Math.max(0.75f, Math.min(1.30f, s));
    }

    private static PreviewLayer layer(Canvas c, float w, float h, float alpha) {
        final int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        if (a >= 255) return null;
        c.saveLayerAlpha(null, a);
        return new PreviewLayer();
    }

    private static final class PreviewLayer { }

    public static void drawInto(Bitmap bmp, Config cfg, Fonts f) {
        if (bmp == null || cfg == null || !cfg.on) return;
        draw(new Canvas(bmp), bmp.getWidth(), bmp.getHeight(), cfg, f);
    }

    /* ------------------------------------------------------------------ */
    /* 7. 左上角台标 SPTV 13 / 新闻                                          */
    /* ------------------------------------------------------------------ */

    private static void drawStationBug(Canvas c, float x0, float y0, float bugH,
                                       Config cfg, Fonts f, float W, float H) {
        final String chan = cfg.channel == null ? "" : cfg.channel.trim();
        final String sub = cfg.sub == null ? "" : cfg.sub.trim();
        final boolean hd = "hd".equals(cfg.style);
        final float sptvW = (SPTV_TOTAL_W / SPTV_H) * bugH;
        final float skewShift = Math.abs(SPTV_SKEW) * bugH;

        c.save();
        final PreviewLayer l = layer(c, W, H, cfg.alpha * (hd ? 0.94f : 1f));

        // 1. the baked ribbon, with its shadow drawn here (software canvas)
        final Gem g = spv(bugH, cfg.style, cfg.wall);
        final Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        bp.setAlpha(255);
        final float bx = x0 - g.padX, by = y0 - g.padY;
        // **The sprite is supersampled 3.5x; paint it back down.** Passing the
        // decoded bitmap without a destination rect drew it at 3.5x, which is
        // what put the whole station bug four times too large on the first
        // probe (and left 新 闻 beside it instead of under it).
        c.drawBitmap(g.bmp, null,
                new RectF(bx, by, bx + g.drawW, by + g.drawH), bp);

        // 2. frosted-glass 13 capsule
        if (!chan.isEmpty()) {
            final float capH = bugH * 1.05f;
            final float capW = Math.max(capH * 1.48f,
                    chan.length() * capH * 0.52f + capH * 0.58f);
            final float capX = x0 + sptvW + skewShift + bugH * 0.14f;
            final float capY = y0 - bugH * 0.025f;
            final float ga = hd ? 0.86f : 1f;

            final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setShader(new LinearGradient(capX, capY, capX, capY + capH,
                    new int[]{
                            rgba(218, 230, 244, 0.78f * ga),
                            rgba(154, 174, 198, 0.72f * ga),
                            rgba(86, 108, 136, 0.80f * ga),
                            rgba(130, 152, 178, 0.74f * ga)},
                    new float[]{0f, 0.36f, 0.76f, 1f}, Shader.TileMode.CLAMP));
            roundRect(c, capX, capY, capW, capH, capH * 0.5f, fill);

            c.save();
            roundRect(c, capX, capY, capW, capH, capH * 0.5f, fill);
            c.clipPath(ovalPath(capX, capY, capW, capH));
            // top elliptical specular
            final Paint spec = new Paint(Paint.ANTI_ALIAS_FLAG);
            spec.setShader(new LinearGradient(capX, capY, capX, capY + capH * 0.54f,
                    new int[]{0x7AFFFFFF, 0x24FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            c.drawOval(new RectF(capX + capW * 0.5f - capW * 0.58f,
                    capY + capH * 0.06f - capH * 0.44f,
                    capX + capW * 0.5f + capW * 0.58f,
                    capY + capH * 0.06f + capH * 0.44f), spec);
            c.restore();

            final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1.1f, bugH * 0.042f));
            rim.setShader(new LinearGradient(capX, capY, capX, capY + capH,
                    new int[]{0xEBFFFFFF, 0xA6DCE8F5, 0x7AC3D4E6},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            roundRect(c, capX, capY, capW, capH, capH * 0.5f, rim);

            c.save();
            c.translate(capX + capW * 0.5f, capY + capH * 0.53f);
            c.scale(0.92f, 1f);
            final Paint np = new Paint(Paint.ANTI_ALIAS_FLAG);
            setText(np, f.latinBold != null ? f.latinBold : f.latin, capH * 0.72f,
                    0xFFFFFFFF, true, Paint.Align.CENTER);
            c.drawText(chan, 0f, midBaseline(np, 0f), np);
            c.restore();
        }

        // 3. 新   闻, strictly centred under the wordmark itself
        if (!sub.isEmpty()) {
            final float centerX = x0 + (sptvW + skewShift) * 0.5f;
            final float subY = y0 + bugH * 1.16f;
            final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            setText(sp, f.han != null ? f.han : f.latin, bugH * 0.64f,
                    0xFFF4F7FB, true, Paint.Align.CENTER);
            c.save();
            c.translate(centerX, subY);
            c.scale(0.95f, 1f);
            final String t = spaced(sub);
            outlinedText(c, t, 0f, topBaseline(sp, 0f), sp,
                    Math.max(1f, bugH * 0.035f), 0xB8000000);
            c.restore();
        }

        if (l != null) c.restore();
        c.restore();
    }

    /** The capsule's own rounded-rect silhouette as a Path (for clipping). */
    private static Path ovalPath(float x, float y, float w, float h) {
        final Path p = new Path();
        p.addRoundRect(new RectF(x, y, x + w, y + h), h * 0.5f, h * 0.5f, Path.Direction.CW);
        return p;
    }

    private static int rgba(int r, int g, int b, float a) {
        final int al = Math.max(0, Math.min(255, Math.round(a * 255f)));
        return (al << 24) | (r << 16) | (g << 8) | b;
    }

    /* ------------------------------------------------------------------ */
    /* 8. 右上角 直播                                                        */
    /* ------------------------------------------------------------------ */

    private static float liveWidth(String text, float boxH, Fonts f) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(p, f.han != null ? f.han : f.latin, boxH * 0.56f, 0xFFFFFFFF, true,
                Paint.Align.LEFT);
        final String shown = text.length() <= 2 ? text.replace("", " ").trim() : text;
        return Math.max(boxH * 2.15f, p.measureText(shown) + boxH * 0.66f);
    }

    private static void drawLiveBadge(Canvas c, float x, float y, float boxH,
                                      Config cfg, Fonts f, float W, float H) {
        final String text = cfg.liveText == null ? "" : cfg.liveText.trim();
        if (text.isEmpty()) return;
        final String shown = text.length() <= 2
                ? (text.length() == 2 ? text.substring(0, 1) + " " + text.substring(1) : text)
                : text;
        final float boxW = liveWidth(text, boxH, f);
        final float rad = Math.max(1.5f, boxH * 0.055f);
        final float blueH = boxH * 0.82f;

        c.save();
        final PreviewLayer l = layer(c, W, H, cfg.alpha);

        final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
        base.setColor(0xFF0A3D9A);
        roundRect(c, x, y, boxW, boxH, rad, base);

        c.save();
        final Path clip = new Path();
        clip.addRoundRect(new RectF(x, y, x + boxW, y + boxH), rad, rad, Path.Direction.CW);
        c.clipPath(clip);

        final Paint blue = new Paint();
        blue.setShader(new LinearGradient(x, y, x, y + blueH,
                new int[]{0xFF3992F0, 0xFF1664CB, 0xFF0A3D9A},
                new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(x, y, x + boxW, y + blueH + 1f, blue);

        final Paint gloss = new Paint();
        gloss.setShader(new LinearGradient(x, y, x, y + blueH * 0.52f,
                new int[]{0x57FFFFFF, 0x08FFFFFF}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(x, y, x + boxW, y + blueH * 0.52f, gloss);

        final Paint red = new Paint();
        red.setShader(new LinearGradient(x, y + blueH, x, y + boxH,
                new int[]{0xFFE01D2A, 0xFF9B0A13}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(x, y + blueH, x + boxW, y + boxH, red);

        final Paint seam = new Paint();
        seam.setColor(0x6BFFAFB4);
        c.drawRect(x, y + blueH, x + boxW, y + blueH + Math.max(1f, boxH * 0.025f), seam);
        c.restore();

        final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, boxH * 0.026f));
        rim.setColor(0x5CFFFFFF);
        roundRect(c, x + 0.6f, y + 0.6f, boxW - 1.2f, boxH - 1.2f,
                Math.max(1f, rad - 0.5f), rim);

        final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(tp, f.han != null ? f.han : f.latin, boxH * 0.56f, 0xFFFFFFFF, true,
                Paint.Align.CENTER);
        final float baseline = y + midBaseline(tp, blueH * 0.52f);
        outlinedText(c, shown, x + boxW * 0.5f, baseline, tp,
                Math.max(1f, boxH * 0.03f), 0x8A000000);

        if (l != null) c.restore();
        c.restore();
    }

    /* ------------------------------------------------------------------ */
    /* 9. 底栏新闻联播                                                       */
    /* ------------------------------------------------------------------ */

    private static void drawLowerThird(Canvas c, float w, float h, float u,
                                       Config cfg, Fonts f) {
        final boolean portrait = h > w * 1.05f;
        final float totalH = Math.min(h * 0.24f, u * (portrait ? 0.215f : 0.114f));
        final float yTop = h - totalH;
        final float upperH = totalH * 0.67f;
        final float tickerH = totalH - upperH;
        final float catH = upperH * 0.37f;
        final float headH = upperH - catH;

        final float leadW = w * (portrait ? 0.034f : 0.046f);
        final float splitX = w * (portrait ? 0.285f : 0.192f);
        final float globeW = splitX - leadW;

        c.save();
        final float barAlpha = cfg.broadcast
                ? Math.min(1f, cfg.alpha + 0.05f) : 1f;
        final PreviewLayer l = layer(c, w, h, barAlpha);

        // 1. frosted lead-in strip
        final Paint lead = new Paint();
        lead.setShader(new LinearGradient(0f, yTop + catH, leadW, yTop + catH,
                new int[]{0x8F0C162C, 0xE6081638}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0f, yTop + catH, leadW, yTop + upperH, lead);

        // 2. globe module
        c.save();
        c.clipRect(leadW, yTop, leadW + globeW, yTop + upperH);
        final Paint bg = new Paint();
        bg.setShader(new LinearGradient(leadW, yTop, leadW, yTop + upperH,
                new int[]{0xFF0A3082, 0xFF041848}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(leadW, yTop, leadW + globeW, yTop + upperH, bg);

        final float gr = globeW * 0.44f;
        final float gcx = leadW + globeW * 0.5f;
        final float gcy = yTop + upperH * 0.64f;

        final Paint sweep = new Paint(Paint.ANTI_ALIAS_FLAG);
        sweep.setShader(new RadialGradient(gcx, gcy - gr * 0.72f, gr * 1.15f,
                new int[]{0xF0FFF0A8, 0x94FFBC48, 0x3D34A2FF, 0x000A3082},
                new float[]{0f, 0.32f, 0.68f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(leadW, yTop, leadW + globeW, yTop + upperH, sweep);

        final Paint sphere = new Paint(Paint.ANTI_ALIAS_FLAG);
        sphere.setShader(new RadialGradient(gcx, gcy, gr,
                new int[]{0xFFFFE89E, 0xFF36A0E8, 0xFF0D4298, 0xFF051A4D},
                new float[]{0f, 0.34f, 0.74f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(gcx, gcy, gr, sphere);

        c.save();
        c.clipPath(circlePath(gcx, gcy, gr));
        final Paint wire = new Paint(Paint.ANTI_ALIAS_FLAG);
        wire.setStyle(Paint.Style.STROKE);
        wire.setStrokeWidth(Math.max(0.85f, u * 0.0008f));
        wire.setColor(0x61A5E4FF);
        for (int m = -2; m <= 2; ++m) {
            c.drawOval(new RectF(gcx - gr * (0.28f + Math.abs(m) * 0.26f), gcy - gr,
                    gcx + gr * (0.28f + Math.abs(m) * 0.26f), gcy + gr), wire);
        }
        for (int lat = -1; lat <= 1; ++lat) {
            c.drawOval(new RectF(gcx - gr, gcy + lat * gr * 0.30f - gr * 0.22f,
                    gcx + gr, gcy + lat * gr * 0.30f + gr * 0.22f), wire);
        }
        c.restore();

        final String progZh = nz(cfg.progZh, "新闻联播");
        final String progEn = nz(cfg.progEn, "XINWEN LIANBO");
        final Paint zp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(zp, f.han != null ? f.han : f.latin,
                Math.min(upperH * 0.32f, globeW * 0.86f / Math.max(1, progZh.length())),
                0xFFFFFFFF, true, Paint.Align.CENTER);
        outlinedText(c, progZh, gcx, yTop + midBaseline(zp, upperH * 0.58f), zp,
                Math.max(1f, u * 0.0028f), 0xC0000A26);

        final Paint ep = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(ep, f.latinBold != null ? f.latinBold : f.latin,
                Math.min(upperH * 0.135f, globeW * 0.86f / Math.max(6, progEn.length() * 0.66f)),
                0xE6EBF6FF, true, Paint.Align.CENTER);
        c.drawText(progEn, gcx, yTop + midBaseline(ep, upperH * 0.84f), ep);

        final Paint sep = new Paint();
        sep.setColor(0xE6B6ECFF);
        c.drawRect(leadW, yTop + upperH - Math.max(1.5f, u * 0.0012f),
                leadW + globeW, yTop + upperH, sep);
        c.restore();

        // 3. crimson date/time block
        final Paint red = new Paint();
        red.setShader(new LinearGradient(0f, yTop + upperH, 0f, h,
                new int[]{0xFFBF131D, 0xFFA20D16, 0xFF82070F},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0f, yTop + upperH, splitX, h, red);
        final Paint rseam = new Paint();
        rseam.setColor(0x7AFFB2B6);
        c.drawRect(0f, yTop + upperH, splitX, yTop + upperH + Math.max(1f, u * 0.0008f), rseam);

        final String timeStr = nz(cfg.time, "星期五  20:03");
        final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(tp, f.mono != null ? f.mono : f.latin,
                Math.min(tickerH * 0.48f, globeW * 0.92f / Math.max(5, timeStr.length() * 0.62f)),
                0xFFFFFFFF, true, Paint.Align.CENTER);
        c.drawText(timeStr, leadW + globeW * 0.5f,
                yTop + midBaseline(tp, upperH + tickerH * 0.52f), tp);

        // 4. translucent navy category strip
        final float rightW = w - splitX;
        final Paint cat = new Paint();
        cat.setShader(new LinearGradient(splitX, yTop, w, yTop,
                new int[]{0xE008225C, 0xC70A2A72, 0x000A2A72},
                new float[]{0f, 0.38f, 0.64f}, Shader.TileMode.CLAMP));
        c.drawRect(splitX, yTop, w, yTop + catH, cat);

        final float catPad = u * 0.012f;
        final float barW = Math.max(2.5f, u * 0.0022f);
        final Paint wb = new Paint();
        wb.setColor(0xFFFFFFFF);
        c.drawRect(splitX + catPad, yTop + catH * 0.22f,
                splitX + catPad + barW, yTop + catH * 0.78f, wb);

        final Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(cp, f.han != null ? f.han : f.latin, catH * 0.58f, 0xFFFFFFFF, true,
                Paint.Align.LEFT);
        c.drawText(nz(cfg.cat, "各地新貌·城市发展"),
                splitX + catPad + barW + u * 0.007f,
                yTop + midBaseline(cp, catH * 0.52f), cp);

        // 5. bright metallic headline
        final float headY = yTop + catH;
        final Paint white = new Paint();
        white.setShader(new LinearGradient(splitX, headY, splitX, headY + headH,
                new int[]{0xFFFFFFFF, 0xFFEFF3F8, 0xFFD3DCE8},
                new float[]{0f, 0.56f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(splitX, headY, w, headY + headH, white);
        final Paint hseam = new Paint();
        hseam.setColor(0x2E0A214A);
        c.drawRect(splitX, headY + headH - Math.max(1.5f, u * 0.0012f),
                w, headY + headH, hseam);

        final String headStr = nz(cfg.headline, "文旅融合激发新活力 传统文化焕发新魅力");
        final float headPad = u * 0.015f;
        final float maxHeadW = rightW - headPad - u * 0.022f;
        final Paint hp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(hp, f.han != null ? f.han : f.latin, headH * 0.62f, 0xFF0A214A, true,
                Paint.Align.LEFT);
        final float mw = hp.measureText(headStr);
        if (mw > maxHeadW && mw > 0f) {
            hp.setTextSize(Math.max(1f, headH * 0.62f * (maxHeadW / mw)));
        }
        c.drawText(headStr, splitX + headPad,
                headY + midBaseline(hp, headH * 0.52f), hp);

        // 6. deep navy ticker
        final float tickY = yTop + upperH;
        final Paint tick = new Paint();
        tick.setShader(new LinearGradient(splitX, tickY, splitX, h,
                new int[]{0xFF082563, 0xFF04153D}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(splitX, tickY, w, h, tick);
        final Paint tseam = new Paint();
        tseam.setColor(0x4C78BAFF);
        c.drawRect(splitX, tickY, w, tickY + Math.max(1f, u * 0.0008f), tseam);

        final float tickSize = tickerH * 0.44f;
        float curRight = w - u * 0.015f;
        final float centerY = tickY + tickerH * 0.52f;

        final String more = nz(cfg.more, "更多资讯，敬请关注");
        final Paint mp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(mp, f.han != null ? f.han : f.latin, tickSize, 0xEBEBF3FF, false,
                Paint.Align.RIGHT);
        c.drawText(more, curRight, midBaseline(mp, centerY), mp);
        curRight -= mp.measureText(more) + u * 0.012f;

        final float bugLeft = drawMiniTickerBug(c, curRight, centerY, tickerH * 0.45f, cfg, f);

        final String tickStr = nz(cfg.ticker, "");
        if (!tickStr.isEmpty()) {
            final float tickLeft = splitX + headPad;
            final float avail = Math.max(40f, bugLeft - tickLeft - u * 0.016f);
            final Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
            setText(rp, f.han != null ? f.han : f.latin, tickSize, 0xF2F2F6FF, false,
                    Paint.Align.LEFT);
            String out = tickStr;
            if (rp.measureText(out) > avail) {
                while (out.length() > 2 && rp.measureText(out + "…") > avail) {
                    out = out.substring(0, out.length() - 1);
                }
                out += "…";
            }
            c.drawText(out, tickLeft, midBaseline(rp, centerY), rp);
        }

        if (l != null) c.restore();
        c.restore();
    }

    private static String nz(String s, String d) {
        if (s == null) return d;
        final String t = s.trim();
        return t.isEmpty() ? d : t;
    }

    private static Path circlePath(float cx, float cy, float r) {
        final Path p = new Path();
        p.addCircle(cx, cy, r, Path.Direction.CW);
        return p;
    }

    /* ------------------------------------------------------------------ */
    /* 10. 底栏里的迷你 S[红P]TV + 新闻胶囊                                  */
    /* ------------------------------------------------------------------ */

    private static float drawMiniTickerBug(Canvas c, float rightX, float centerY,
                                           float logoH, Config cfg, Fonts f) {
        final String sub = nz(cfg.sub, "新闻");
        final float sptvW = (SPTV_TOTAL_W / SPTV_H) * logoH;
        final float skewShift = Math.abs(SPTV_SKEW) * logoH;

        final float pillH = logoH * 1.18f;
        final Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        setText(pp, f.han != null ? f.han : f.latin, pillH * 0.64f, 0xFF082563, true,
                Paint.Align.CENTER);
        final float pillW = Math.max(pillH * 1.72f, pp.measureText(sub) + pillH * 0.58f);
        final float pillX = rightX - pillW;
        final float pillY = centerY - pillH * 0.5f;

        c.save();
        c.translate(pillX + pillW * 0.5f, centerY);
        c.skew(-0.268f, 0f);
        final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
        pill.setColor(0xFFFFFFFF);
        roundRect(c, -pillW * 0.5f, -pillH * 0.5f, pillW, pillH, pillH * 0.16f, pill);
        c.drawText(sub, 0f, midBaseline(pp, pillH * 0.04f), pp);
        c.restore();

        final float unit = logoH / SPTV_H;
        final float logoLeft = pillX - sptvW - skewShift - logoH * 0.18f;
        final float logoTop = centerY - logoH * 0.5f;

        c.save();
        c.translate(logoLeft + skewShift, logoTop);
        c.skew(SPTV_SKEW, 0f);
        c.scale(unit, unit);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 4; ++i) {
            c.save();
            c.translate(LAYOUT_X[i], 0f);
            p.setShader(null);
            p.setColor(LAYOUT_CH[i] == 'P' ? 0xFFE61A23 : 0xFFFFFFFF);
            c.drawPath(glyphAt(i), p);
            c.restore();
        }
        c.restore();
        return logoLeft;
    }
}
