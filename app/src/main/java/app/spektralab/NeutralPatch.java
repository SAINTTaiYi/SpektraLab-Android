// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import java.util.Arrays;

/** Neutralize the sampled encoded print color in its own primaries, not sensor Kelvin. */
final class NeutralPatch {
    private NeutralPatch() {}

    static float validGain(double x) { return Double.isFinite(x) && x >= .25 && x <= 4 ? (float) x : 1f; }

    /** The caller gathers three channels per pixel, in [0,1]. */
    static float[] gains(double[] pixels, float r, float g, float b) {
        final int count = pixels.length / 3;
        final double[][] sorted = new double[3][count];
        int n = 0;
        for (int i = 0; i < count; ++i) {
            double a = pixels[3*i], c = pixels[3*i+1], d = pixels[3*i+2];
            if (!(a > .06 && a < .975 && c > .06 && c < .975 && d > .06 && d < .975)) continue;
            sorted[0][n] = a; sorted[1][n] = c; sorted[2][n++] = d;
        }
        if (n < 9 || n * 3 < count * 2) return null;
        final double[] mid = new double[3];
        for (int k = 0; k < 3; ++k) {
            Arrays.sort(sorted[k], 0, n);
            // A boundary crossing the aperture is not a reliable grey patch.
            if (sorted[k][(n * 3) / 4] - sorted[k][n / 4] > .13) return null;
            mid[k] = (sorted[k][(n-1)/2] + sorted[k][n/2]) / 2.0;
        }
        final double y = .22897456 * mid[0] + .69173852 * mid[1] + .07928692 * mid[2];
        final float[] k = {r, g, b};
        for (int i = 0; i < 3; ++i) {
            final double x = k[i] * y / mid[i];
            if (!(x >= .25 && x <= 4)) return null;
            k[i] = (float) x;
        }
        return k;
    }
}
