/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See AI-NOTICE.md at the repository root for the corresponding source terms.
 */
package app.spektralab.engine;

public final class LensfunCoverageTest {
    private static double wire(double n) { return Math.round(n * 1e6) / 1e6; }

    private static double[] ptlens(int w, int h, double cropRatio, double a, double b, double c) {
        double k = Math.hypot(1.5, 1) * cropRatio * Math.hypot(w, h) / Math.hypot(w - 1, h - 1);
        double d = 1 - a - b - c;
        return new double[]{wire(c * k / d), wire(b * k * k / d), wire(a * k * k * k / d),
                0, 0, wire(w / (2.0 * (w - 1))), wire(h / (2.0 * (h - 1))),
                wire(((a * k + b) * k + c) * k + d)};
    }

    private static boolean fits(int W, int H, double x, double y, double w, double h, double rot, double[] q) {
        return LensfunCoverage.fits(W, H, x, y, w, h, rot, q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7]);
    }

    private static boolean full(int w, int h, double[] q) { return fits(w, h, 0, 0, 1, 1, 0, q); }

    private static boolean point(int w, int h, double x, double y, double[] q) {
        final double cx = q[5] * (w - 1.0), cy = q[6] * (h - 1.0);
        final double r = Math.hypot(x - cx, y - cy)
                / Math.hypot(Math.max(cx, w - 1.0 - cx), Math.max(cy, h - 1.0 - cy));
        final double f1 = 1 + q[0] + q[1] + q[2] + q[3] + q[4];
        final double f = (1 + q[0] * r + q[1] * r*r + q[2] * r*r*r
                + q[3] * Math.pow(r, 4) + q[4] * Math.pow(r, 5)) / f1 * q[7];
        final double sx = cx + (x - cx) * f, sy = cy + (y - cy) * f;
        return sx >= -.5 && sx <= w - .5 && sy >= -.5 && sy <= h - .5;
    }

    private static void check(boolean b, String what) {
        if (!b) throw new AssertionError(what);
        System.out.println("PASS " + what);
    }

    public static void main(String[] args) {
        // The original 1 -> 10 scanline regression. Nikon Z DX 16-50 at 50/75 mm.
        double[] nikon50 = ptlens(1200, 800, 1.531 / 1.5, .003, -.004, .02);
        check(!full(1200, 800, nikon50), "Nikon 50 mm: block corner overshoot in landscape");
        check(!full(800, 1200, ptlens(800, 1200, 1.531 / 1.5, .003, -.004, .02)),
                "Nikon 50 mm: block corner overshoot in portrait");
        check(!full(16384, 12288, ptlens(16384, 12288, 1.531 / 1.5, .003, -.004, .02)),
                "Nikon 50 mm: no large-frame exception");
        check(fits(1200, 800, .03, .03, .94, .94, 0, nikon50), "safe user crop retains the exact profile");
        check(!fits(1200, 800, 0, 0, .94, .94, 7, nikon50), "unsafe off-centre rotated crop stays blocked");
        check(fits(1200, 800, .03, .03, .94, .94, -8, nikon50), "safe user crop with straighten");

        // Canon EF 35-105 f/4.5-5.6 at 68 mm, matched crop: every corner passes.
        int w = 6000, h = 4000;
        double[] canon68 = ptlens(w, h, 1, -.02787, .07826, -.05368);
        check(point(w, h, 0, 0, canon68) && point(w, h, 0, h-1, canon68)
                && point(w, h, w-1, 0, canon68) && point(w, h, w-1, h-1, canon68),
                "Canon 68 mm fixture: all four corners inside source");
        check(!point(w, h, w-1, h / 2.0, canon68) && !full(w, h, canon68),
                "Canon 68 mm: out-of-bounds between corners blocks the warp");
        check(full(1200, 800, ptlens(1200, 800, 1.531 / 1.5, .019, -.062, .003)),
                "Nikon 16 mm: in-bounds wide-angle profile is retained");
        check(full(w, h, new double[]{0, 0, 0, 0, 0, .5, .5, 1}), "identity is covered");
        check(!full(w, h, new double[]{0, -.5, 0, 0, 0, .5, .5, .8}), "folding map is not accepted");
        check(!full(w, h, new double[]{0, 0, 0, 0, 0, .5, .5, Double.NaN}), "non-finite map is not accepted");
    }
}
