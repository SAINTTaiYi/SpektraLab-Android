/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See AI-NOTICE.md at the repository root for the corresponding source terms.
 */
package app.spektralab.engine;

/** Preflight for an automatic Lensfun warp, not a second distortion model. */
public final class LensfunCoverage {
    private LensfunCoverage() { }

    // A pixel is centred on an integer, but its footprint extends by half a
    // pixel. Bilinear edge sampling inside that footprint is not filling in
    // missing sensor area. Test the frame at its decoded size, not the proxy.
    private static final double HALF_PIXEL = 0.5;
    private static final int MAX_DEPTH = 20;

    /** The fitted radial warp must cover the user's frame without changing it. */
    public static boolean fits(int width, int height,
                               double x, double y, double w, double h, double degrees,
                               double c1, double k1, double c3, double k2, double k3,
                               double cx, double cy, double gain) {
        if (width < 2 || height < 2 || !(w > 0 && h > 0)) return false;
        final double f1 = 1 + c1 + k1 + c3 + k2 + k3;
        if (!(f1 > 1e-3 && gain > 0)) return false;
        final double lastX = width - 1.0, lastY = height - 1.0;
        final double ox = cx * lastX, oy = cy * lastY;
        final double r = Math.hypot(Math.max(ox, lastX - ox), Math.max(oy, lastY - oy));
        final Map map = new Map(c1, k1, c3, k2, k3, gain / f1, r,
                -ox - HALF_PIXEL, lastX - ox + HALF_PIXEL,
                -oy - HALF_PIXEL, lastY - oy + HALF_PIXEL);

        // Match the inverse affine in SPK and Fotu. Turns/flips only reorder
        // this rectangle's samples. The half extents end at pixel centres.
        final double fw = w * width, fh = h * height;
        final long cols = Math.max(1, Math.round(fw)), rows = Math.max(1, Math.round(fh));
        final double angle = Math.toRadians(degrees);
        final double c = Math.cos(angle), s = Math.sin(angle);
        final double cover = Math.abs(c) + Math.abs(s) * (double) Math.max(cols, rows) / Math.min(cols, rows);
        final double hx = fw * (1.0 - 1.0 / cols) / (2.0 * cover);
        final double hy = fh * (1.0 - 1.0 / rows) / (2.0 * cover);
        final double px = (x + w / 2) * width - HALF_PIXEL - ox;
        final double py = (y + h / 2) * height - HALF_PIXEL - oy;
        final double ax = hx * c, ay = hx * s, bx = -hy * s, by = hy * c;
        final double x0 = px - ax - bx, y0 = py - ay - by;
        final double x1 = px + ax - bx, y1 = py + ay - by;
        final double x2 = px + ax + bx, y2 = py + ay + by;
        final double x3 = px - ax + bx, y3 = py - ay + by;
        final double rMax = Math.sqrt(Math.max(Math.max(norm2(x0, y0), norm2(x1, y1)),
                Math.max(norm2(x2, y2), norm2(x3, y3)))) / r;
        // A positive monotone radial map takes a ray to a ray: the furthest
        // sample on it is at the perimeter. Also catches a manual k1 which
        // would make the fitted profile fold after that term is added.
        return Double.isFinite(rMax) && map.increasing(0, rMax, MAX_DEPTH)
                && map.edge(x0, y0, x1, y1, MAX_DEPTH)
                && map.edge(x1, y1, x2, y2, MAX_DEPTH)
                && map.edge(x2, y2, x3, y3, MAX_DEPTH)
                && map.edge(x3, y3, x0, y0, MAX_DEPTH);
    }

    private static double norm2(double x, double y) { return x * x + y * y; }

    /** One-sided interval Horner bound of 1 + a*r + ... + e*r^5, r >= 0. */
    private static double bound(double lo, double hi, double a, double b, double c,
                                double d, double e, boolean upper) {
        double z = e;
        z = d + z * ((z >= 0) == upper ? hi : lo);
        z = c + z * ((z >= 0) == upper ? hi : lo);
        z = b + z * ((z >= 0) == upper ? hi : lo);
        z = a + z * ((z >= 0) == upper ? hi : lo);
        return 1 + z * ((z >= 0) == upper ? hi : lo);
    }

    private static final class Map {
        final double a, b, c, d, e, factor, invR, left, right, top, bottom;

        Map(double a, double b, double c, double d, double e, double factor, double r,
            double left, double right, double top, double bottom) {
            this.a = a; this.b = b; this.c = c; this.d = d; this.e = e;
            this.factor = factor; this.invR = 1 / r;
            this.left = left; this.right = right; this.top = top; this.bottom = bottom;
        }

        boolean increasing(double lo, double hi, int depth) {
            final double mid = (lo + hi) * 0.5;
            final double a1 = 2 * a, b1 = 3 * b, c1 = 4 * c, d1 = 5 * d, e1 = 6 * e;
            if (bound(lo, hi, a1, b1, c1, d1, e1, false) >= 0) return true;
            return depth > 0 && bound(mid, mid, a1, b1, c1, d1, e1, false) > 0
                    && increasing(lo, mid, depth - 1) && increasing(mid, hi, depth - 1);
        }

        boolean inside(double x0, double y0, double x1, double y1) {
            return x0 >= left && x1 <= right && y0 >= top && y1 <= bottom;
        }

        boolean point(double x, double y) {
            final double r = Math.sqrt(norm2(x, y)) * invR;
            final double f = factor * bound(r, r, a, b, c, d, e, true);
            return inside(x * f, y * f, x * f, y * f);
        }

        boolean edge(double x0, double y0, double x1, double y1, int depth) {
            if (!point(x0, y0) || !point(x1, y1)) return false;
            final double dx = x1 - x0, dy = y1 - y0;
            final double len2 = norm2(dx, dy);
            if (len2 == 0) return true;
            final double t = Math.max(0, Math.min(1, -(x0 * dx + y0 * dy) / len2));
            final double lo = Math.sqrt(norm2(x0 + t * dx, y0 + t * dy)) * invR;
            final double hi = Math.sqrt(Math.max(norm2(x0, y0), norm2(x1, y1))) * invR;
            final double s0 = Math.max(0, factor * bound(lo, hi, a, b, c, d, e, false));
            final double s1 = factor * bound(lo, hi, a, b, c, d, e, true);
            final double minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
            final double minY = Math.min(y0, y1), maxY = Math.max(y0, y1);
            if (inside(minX * (minX < 0 ? s1 : s0), minY * (minY < 0 ? s1 : s0),
                       maxX * (maxX > 0 ? s1 : s0), maxY * (maxY > 0 ? s1 : s0))) return true;
            // Bound the entire edge, not just corners or a sparse fixed grid.
            // An interval not proven safe is not sent to a clamping renderer.
            final double mx = (x0 + x1) * 0.5, my = (y0 + y1) * 0.5;
            return depth > 0 && edge(x0, y0, mx, my, depth - 1)
                    && edge(mx, my, x1, y1, depth - 1);
        }
    }
}
