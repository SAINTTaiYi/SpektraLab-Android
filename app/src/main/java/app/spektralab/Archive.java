/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import java.util.HashMap;
import java.util.Locale;

/**
 * The gallery's visual vocabulary: the dual-theme token table from the v6
 * swiss archival spec, the two-face type system, and the text run splitter
 * that keeps a Latin face and a CJK face on the same baseline.
 *
 * <p>Everything here is measured in <b>density-independent pixels</b> at the
 * call site and converted once with {@link #dp(float)}. The prototype is
 * authored at a 393 px viewport, so 1 CSS px == 1 dp and the numbers in the
 * Java code can be read side by side with the HTML.
 */
final class Archive {

    // ── tokens (v6 §3) ────────────────────────────────────────────────────
    final boolean dark;
    final int bg, surface, tonal, tonalActive, tonalActiveInk;
    final int text, text2, text3;
    final int accent, accentSoft, onAccent;
    final int hairline, border, badgeBg, badgeInk, track, stackEdge;
    final int sheetTop, backdrop, toastBg, toastInk;
    final int imgPlaceholder;

    // ── type ──────────────────────────────────────────────────────────────
    final Typeface monoL, mono, monoM, monoS;
    final Typeface sans, sansM, sansS;
    final Typeface dispL, dispB;
    final Typeface han;
    /** Noto Sans SC, subset to the archive's own vocabulary; may be null. */
    final Typeface hanAlt;
    /** Last-resort face for ↗ ◐ — × ● △ ▾ and friends: the system chain. */
    final Typeface sym;

    final float density;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint probe = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final HashMap<Integer, Boolean> latinHas = new HashMap<>();
    private final HashMap<Integer, Boolean> hanHas = new HashMap<>();
    private final HashMap<Integer, Boolean> altHas = new HashMap<>();

    /** Swiss ease-out: page changes, sheets, tabs, frame transitions. */
    static final Interpolator EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    /** A slightly over-damped spring, for pops and the loupe. */
    static final Interpolator SPRING = new PathInterpolator(0.34f, 1.32f, 0.64f, 1f);

    Archive(Context c, boolean dark) {
        this.dark = dark;
        density = c.getResources().getDisplayMetrics().density;

        if (dark) {
            bg            = 0xFF0A0A0B;
            surface       = 0xFF131316;
            tonal         = 0xFF18181C;
            tonalActive   = 0xFFF2F2EE;
            tonalActiveInk= 0xFF0A0A0B;
            text          = 0xFFF2F2EE;
            text2         = 0xFF8A8A8F;
            text3         = 0xFF5C5C62;
            accent        = 0xFFFF6A00;
            accentSoft    = 0x29FF6A00;
            onAccent      = 0xFFFFFFFF;
            hairline      = 0xFF242429;
            border        = 0xFF36363C;
            badgeBg       = 0xFFF2F2EE;
            badgeInk      = 0xFF0A0A0B;
            track         = 0x1AF2F2EE;
            stackEdge     = 0xFF1B1B20;
            sheetTop      = 0xFF36363C;
            backdrop      = 0xB8000000;
            toastBg       = 0xFFF2F2EE;
            toastInk      = 0xFF0A0A0B;
            imgPlaceholder= 0xFF1E1E22;
        } else {
            bg            = 0xFFFAFAF8;
            surface       = 0xFFFFFFFF;
            tonal         = 0xFFEFEFEA;
            tonalActive   = 0xFF111111;
            tonalActiveInk= 0xFFFFFFFF;
            text          = 0xFF111111;
            text2         = 0xFF767676;
            text3         = 0xFF9E9E98;
            accent        = 0xFF0038A8;
            accentSoft    = 0x1A0038A8;
            onAccent      = 0xFFFFFFFF;
            hairline      = 0xFFE8E8E4;
            border        = 0xFFD4D4CE;
            badgeBg       = 0xFF111111;
            badgeInk      = 0xFFFFFFFF;
            track         = 0x14111111;
            stackEdge     = 0xFFF2F2EE;
            sheetTop      = 0xFF111111;
            backdrop      = 0x66111111;
            toastBg       = 0xFF111111;
            toastInk      = 0xFFFFFFFF;
            imgPlaceholder= 0xFFE8E8E3;
        }

        final Context ctx = c.getApplicationContext();
        monoL = load(ctx, "fonts/IBMPlexMono-Light.ttf");
        mono  = load(ctx, "fonts/IBMPlexMono-Regular.ttf");
        monoM = load(ctx, "fonts/IBMPlexMono-Medium.ttf");
        monoS = load(ctx, "fonts/IBMPlexMono-SemiBold.ttf");
        sans  = load(ctx, "fonts/Inter-Regular.ttf");
        sansM = load(ctx, "fonts/Inter-Medium.ttf");
        sansS = load(ctx, "fonts/Inter-SemiBold.ttf");
        dispL = load(ctx, "fonts/SpaceGrotesk-Light.ttf");
        dispB = load(ctx, "fonts/SpaceGrotesk-Bold.ttf");
        han   = load(ctx, "fonts/OPPOSans.ttf");
        hanAlt = loadOrNull(ctx, "fonts/NotoSansSC.ttf");
        sym   = Typeface.create("sans-serif", Typeface.NORMAL);
    }

    private static Typeface loadOrNull(Context c, String asset) {
        try {
            return Typeface.createFromAsset(c.getAssets(), asset);
        } catch (Throwable t) {
            DebugSink.text("archive", "font(optional) " + asset + ": " + t);
            return null;
        }
    }

    private static Typeface load(Context c, String asset) {
        try {
            return Typeface.createFromAsset(c.getAssets(), asset);
        } catch (Throwable t) {
            DebugSink.text("archive", "font " + asset + ": " + t);
            return Typeface.create("sans-serif", Typeface.NORMAL);
        }
    }

    float dp(float v) { return v * density; }
    int dpi(float v) { return Math.round(v * density); }

    // ── text runs ─────────────────────────────────────────────────────────

    private static boolean isHan(char ch) {
        final Character.UnicodeBlock b = Character.UnicodeBlock.of(ch);
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || b == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                || b == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
                || b == Character.UnicodeBlock.HIRAGANA
                || b == Character.UnicodeBlock.KATAKANA;
    }

    private boolean latinCovers(char ch) {
        final Integer k = (int) ch;
        Boolean v = latinHas.get(k);
        if (v == null) {
            probe.setTypeface(mono);
            v = probe.hasGlyph(String.valueOf(ch));
            if (!v) {
                probe.setTypeface(sans);
                v = probe.hasGlyph(String.valueOf(ch));
            }
            latinHas.put(k, v);
        }
        return v;
    }

    private boolean hanCovers(char ch) {
        final Integer k = (int) ch;
        Boolean v = hanHas.get(k);
        if (v == null) {
            probe.setTypeface(han);
            v = probe.hasGlyph(String.valueOf(ch));
            hanHas.put(k, v);
        }
        return v;
    }

    private boolean altCovers(char ch) {
        if (hanAlt == null) return false;
        final Integer k = (int) ch;
        Boolean v = altHas.get(k);
        if (v == null) {
            probe.setTypeface(hanAlt);
            v = probe.hasGlyph(String.valueOf(ch));
            altHas.put(k, v);
        }
        return v;
    }

    /** Noto when the subset has the glyph, the full OPPO face otherwise. */
    private Typeface hanFor(char ch) {
        return altCovers(ch) ? hanAlt : han;
    }

    /**
     * Exactly one face per glyph, chosen so that nothing can tofu: the Latin
     * face for Latin, Noto/OPPO for CJK, and the system chain for the arrows,
     * circles and triangles the industrial chrome uses.
     */
    private Typeface faceForChar(char ch, Typeface latinFace) {
        if (ch == '\n' || ch == ' ') return latinFace == null ? sans : latinFace;
        if (isHan(ch)) return hanFor(ch);
        if (latinCovers(ch)) return latinFace == null ? sans : latinFace;
        if (hanCovers(ch)) return han;
        return sym;
    }

    float measure(String s, float sizePx, Typeface latinFace) {
        s = Lang.t(s);                    // one table, applied where text meets paint
        if (s == null || s.isEmpty()) return 0f;
        paint.setTextSize(sizePx);
        float w = 0f;
        int i = 0;
        while (i < s.length()) {
            final Typeface f = faceForChar(s.charAt(i), latinFace);
            int j = i + 1;
            while (j < s.length() && faceForChar(s.charAt(j), latinFace) == f) ++j;
            paint.setTypeface(f);
            w += paint.measureText(s, i, j);
            i = j;
        }
        return w;
    }

    /** Draws with the run splitter. {@code y} is the baseline. */
    void drawText(Canvas c, String s, float x, float y, float sizePx,
                  Typeface latinFace, int color) {
        drawText(c, s, x, y, sizePx, latinFace, color, null);
    }

    void drawText(Canvas c, String s, float x, float y, float sizePx,
                  Typeface latinFace, int color, Paint.Align align) {
        s = Lang.t(s);
        if (s == null || s.isEmpty()) return;
        paint.setTextSize(sizePx);
        paint.setColor(color);
        final float total = measure(s, sizePx, latinFace);
        float x0 = x;
        if (align == Paint.Align.CENTER) x0 = x - total * 0.5f;
        else if (align == Paint.Align.RIGHT) x0 = x - total;
        paint.setTextAlign(Paint.Align.LEFT);
        int i = 0;
        while (i < s.length()) {
            final Typeface f = faceForChar(s.charAt(i), latinFace);
            int j = i + 1;
            while (j < s.length() && faceForChar(s.charAt(j), latinFace) == f) ++j;
            paint.setTypeface(f);
            c.drawText(s, i, j, x0, y, paint);
            x0 += paint.measureText(s, i, j);
            i = j;
        }
        paint.setTypeface(null);
    }

    /** Measure with CSS-style em tracking (negative tightens, as the logo does). */
    float measureEm(String s, float sizePx, Typeface latinFace, float em) {
        s = Lang.t(s);
        paint.setLetterSpacing(em);
        final float w = measure(s, sizePx, latinFace);
        paint.setLetterSpacing(0f);
        return w;
    }

    /**
     * The same run splitter, as spans, for a {@code TextView}.
     *
     * <p>Every label in the settings page is a TextView (it has to wrap and to
     * be read by TalkBack), so the "Latin on Inter, Chinese on OPPO" rule has
     * to survive outside {@code Canvas}. One face per glyph, exactly as
     * {@link #drawText} does it -- otherwise a mixed row silently drops to the
     * ROM font, which is the bug this class exists to end.
     */
    CharSequence runs(String s, Typeface latinFace) {
        s = Lang.t(s);
        if (s == null) return "";
        final android.text.SpannableString out = new android.text.SpannableString(s);
        int i = 0;
        while (i < s.length()) {
            final Typeface f = faceForChar(s.charAt(i), latinFace);
            int j = i + 1;
            while (j < s.length() && faceForChar(s.charAt(j), latinFace) == f) ++j;
            out.setSpan(new FaceSpan(f), i, j,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = j;
        }
        return out;
    }

    private static final class FaceSpan extends android.text.style.MetricAffectingSpan {
        private final Typeface f;
        FaceSpan(Typeface f) { this.f = f; }
        @Override public void updateDrawState(android.text.TextPaint p) { p.setTypeface(f); }
        @Override public void updateMeasureState(android.text.TextPaint p) { p.setTypeface(f); }
    }

    /** Draw with em tracking; align is 0 left, 1 centre, 2 right. */
    void drawEm(Canvas c, String s, float x, float y, float sizePx,
                Typeface latinFace, int color, float em, int align) {
        paint.setLetterSpacing(em);
        final float total = measureEm(s, sizePx, latinFace, em);
        float x0 = x;
        if (align == 1) x0 = x - total * 0.5f;
        else if (align == 2) x0 = x - total;
        paint.setLetterSpacing(em);
        drawText(c, s, x0, y, sizePx, latinFace, color);
        paint.setLetterSpacing(0f);
    }

    /** Letter-spaced small caps used for the stamps and spec rows. */
    void drawTracked(Canvas c, String s, float x, float y, float sizePx,
                     Typeface latinFace, int color, float trackingPx) {
        s = Lang.t(s);
        if (s == null || s.isEmpty()) return;
        paint.setTextSize(sizePx);
        paint.setColor(color);
        paint.setTypeface(latinFace == null ? sans : latinFace);
        paint.setFakeBoldText(false);
        float cx = x;
        for (int i = 0; i < s.length(); ++i) {
            final String one = s.substring(i, i + 1);
            // Mixed CJK inside a tracked Latin stamp: hand it to the splitter.
            if (isHan(s.charAt(i))) {
                drawText(c, one, cx, y, sizePx, latinFace, color);
                cx += measure(one, sizePx, latinFace) + trackingPx;
            } else {
                c.drawText(one, cx, y, paint);
                cx += paint.measureText(one) + trackingPx;
            }
        }
        paint.setTypeface(null);
    }

    // ── emulsion colours (v6 §3.3) ────────────────────────────────────────

    static int filmColor(String filmId) {
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US).replace("fotu:", "");
        if (id.contains("portra") || id.contains("gold") || id.contains("ektar")
                || id.contains("ultramax") || id.contains("tmax") || id.contains("tri_x")
                || id.contains("tri-x") || id.contains("double_x") || id.contains("2383")
                || id.contains("2393") || id.contains("endura")) return 0xFFE69F00;
        if (id.contains("provia") || id.contains("velvia") || id.contains("c200")
                || id.contains("superia") || id.contains("acros") || id.contains("fuji")
                || id.contains("astia") || id.contains("sensor")) return 0xFF008A5E;
        if (id.contains("cinestill") || id.contains("vision") || id.contains("verita")
                || id.contains("cine")) return 0xFFD93829;
        if (id.contains("ilford") || id.contains("hp5") || id.contains("fp4")
                || id.contains("delta") || id.contains("pan_f")) return 0xFF7A7A76;
        if (id.contains("instax") || id.contains("polaroid")) return 0xFFC9B79C;
        if (id.contains("agfa") || id.contains("apx")) return 0xFFB4553C;
        return 0xFF8A7A64;
    }

    static String brandOf(String filmId) {
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US);
        if (id.contains("kodak") || id.contains("portra") || id.contains("ektar")
                || id.contains("gold") || id.contains("tmax") || id.contains("tri_x")) return "KODAK";
        if (id.contains("fuji") || id.contains("provia") || id.contains("velvia")
                || id.contains("c200") || id.contains("superia") || id.contains("acros")) return "FUJIFILM";
        if (id.contains("cinestill") || id.contains("vision")) return "CINESTILL";
        if (id.contains("ilford") || id.contains("hp5") || id.contains("fp4")) return "ILFORD";
        return "";
    }

    /**
     * Four archival chips per emulsion, used by the hero, the sleeves and the
     * light table. Deterministic from the stock id: the same roll always shows
     * the same swatches, and two different stocks never share a bar by accident.
     */
    static int[] swatchesFor(String filmId, boolean mono) {
        if (mono) return new int[]{0xFF101010, 0xFF3A3A3A, 0xFF787878, 0xFFE8E8E2};
        final String id = filmId == null ? "" : filmId.toLowerCase(Locale.US);
        if (id.contains("portra")) return new int[]{0xFF8A6756, 0xFFCFA57D, 0xFF6D7E96, 0xFF3F3733};
        if (id.contains("ektar")) return new int[]{0xFF8E3F2C, 0xFFC98A55, 0xFF4E6B4A, 0xFF2A2A26};
        if (id.contains("gold")) return new int[]{0xFFE7CFA9, 0xFFC0986D, 0xFF856547, 0xFF3B2D23};
        if (id.contains("c200") || id.contains("superia")) return new int[]{0xFF9AAE8E, 0xFFD9C8A4, 0xFF6E8A9B, 0xFF3B4238};
        if (id.contains("provia")) return new int[]{0xFFCBD5D5, 0xFF8DA29A, 0xFF60786E, 0xFF3A4D44};
        if (id.contains("velvia")) return new int[]{0xFF7FA845, 0xFFD9C07A, 0xFF3D6B8C, 0xFF232F22};
        if (id.contains("cinestill") || id.contains("800t")) return new int[]{0xFF09151E, 0xFF173A4A, 0xFF6ADAD7, 0xFFE35136};
        if (id.contains("vision")) return new int[]{0xFF2A3A34, 0xFF6E7F5C, 0xFFB98A62, 0xFF241D1A};
        if (id.contains("instax")) return new int[]{0xFFF2E4CD, 0xFFE0C3A5, 0xFFB98D6E, 0xFF6E5443};
        // Hash-stable fallback: warm archival neutrals with one accent.
        final int h = Math.abs(id.hashCode());
        final int[] hues = {0xFF8A6756, 0xFF566451, 0xFF6D7E96, 0xFFC5A992,
                0xFF7A6350, 0xFF4F5E57, 0xFF9A7B54, 0xFF5A4A42};
        return new int[]{hues[h % 8], hues[(h / 7 + 2) % 8], hues[(h / 31 + 4) % 8], hues[(h / 131 + 6) % 8]};
    }

    static boolean looksMono(String filmId, String film) {
        final String s = ((filmId == null ? "" : filmId) + " " + (film == null ? "" : film)).toLowerCase(Locale.US);
        return s.contains("ilford") || s.contains("hp5") || s.contains("fp4")
                || s.contains("delta") || s.contains("tmax") || s.contains("tri_x")
                || s.contains("tri-x") || s.contains("acros") || s.contains("mono")
                || s.contains("pan_f") || s.contains("apx") || s.contains("double_x")
                || s.contains("bw");
    }

    // ── small format helpers ──────────────────────────────────────────────

    static String ratioText(int w, int h) {
        if (w <= 0 || h <= 0) return "--";
        if (w >= h) return String.format(Locale.US, "%.2f:1", w / (float) h);
        return String.format(Locale.US, "1:%.2f", h / (float) w);
    }

    static String dimText(int w, int h) {
        if (w <= 0 || h <= 0) return "--";
        return String.format(Locale.US, "%d × %d", w, h);
    }

    static final String[] EN_MONTH = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

    static String dayOf(long ms) {
        if (ms <= 0) return "-- ---";
        final java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(Locale.US, "%02d %s", c.get(java.util.Calendar.DAY_OF_MONTH),
                EN_MONTH[c.get(java.util.Calendar.MONTH)]);
    }

    static String frameNo(int i) { return String.format(Locale.US, "%02d", i + 1); }

    static String pad2(int i) { return String.format(Locale.US, "%02d", i); }

    /** Fill helper for a flat tonal plate (0 radius, always). */
    static void fill(Canvas c, Paint p, float l, float t, float r, float b, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRect(l, t, r, b, p);
    }

    static int alpha(int color, float a) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, Math.round(a * 255))) << 24);
    }

    static int mix(int a, int b, float t) {
        final float u = Math.max(0f, Math.min(1f, t));
        return Color.argb(Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * u),
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * u),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * u),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * u));
    }
}
