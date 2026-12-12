// SPDX-License-Identifier: GPL-3.0-or-later
package app.spektralab;

import java.util.Arrays;

public final class NeutralPatchTest {
    private static int checks;
    private static void check(boolean ok, String label) { ++checks; if (!ok) throw new AssertionError(label); }
    private static double[] square(double r, double g, double b) {
        double[] a = new double[147];
        for (int i = 0; i < a.length; i += 3) { a[i] = r; a[i+1] = g; a[i+2] = b; }
        return a;
    }
    public static void main(String[] args) {
        float[] k = NeutralPatch.gains(square(.65,.43,.28), 1,1,1);
        check(k != null, "warm patch");
        check(Math.abs(.65*k[0]-.43*k[1]) < 1e-6 && Math.abs(.43*k[1]-.28*k[2]) < 1e-6,
                "all three channels converge at chosen grey");
        float[] same = NeutralPatch.gains(square(.42,.42,.42), k[0], k[1], k[2]);
        for (int i=0; i<3; i++) check(Math.abs(k[i]-same[i]) < 1e-6, "repeat pick does not accumulate on neutral");
        double[] clipped = square(.65,.43,.28); Arrays.fill(clipped, 0, 9, 1);
        check(Arrays.equals(k, NeutralPatch.gains(clipped,1,1,1)), "isolated clip removed");
        check(NeutralPatch.gains(square(.98,.6,.5),1,1,1) == null, "clipped red");
        check(NeutralPatch.gains(square(.04,.04,.05),1,1,1) == null, "black");
        check(NeutralPatch.gains(new double[]{.6,.5,.4},1,1,1) == null, "insufficient samples");
        check(NeutralPatch.gains(square(.06,.52,.54),1,1,1) == null, "near-zero channel");
        check(NeutralPatch.gains(square(Double.NaN,.6,.5),1,1,1) == null, "nonfinite samples");
        check(NeutralPatch.gains(square(.061,.89,.9),1,1,1) == null, "correction outside supported range");
        double[] seam = square(.7,.65,.31); Arrays.fill(seam, 0, 72, .28);
        check(NeutralPatch.gains(seam,1,1,1) == null, "seam not a homogeneous patch");
        check(NeutralPatch.validGain(Double.NaN)==1 && NeutralPatch.validGain(-3)==1 && NeutralPatch.validGain(1.1)==1.1f,
                "persistent gain validation");
        System.out.println("NeutralPatchTest: " + checks + " checks");
    }
}
