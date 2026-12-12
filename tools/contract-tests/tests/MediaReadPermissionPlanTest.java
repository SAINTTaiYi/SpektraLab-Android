/* SPDX-License-Identifier: GPL-3.0-or-later */
package app.spektralab.compat;

import app.spektralab.compat.plan.MediaReadPermissionPlan;
import java.util.Arrays;

public final class MediaReadPermissionPlanTest {
    public static void main(String[] args) {
        Assert.eq(MediaReadPermissionPlan.requested(22).length, 0, "no runtime permission pre-M");
        Assert.ok(Arrays.equals(MediaReadPermissionPlan.requested(24),
                new String[]{MediaReadPermissionPlan.LEGACY}), "legacy storage request");
        Assert.ok(Arrays.equals(MediaReadPermissionPlan.requested(32),
                new String[]{MediaReadPermissionPlan.LEGACY}), "legacy request through API 32");
        Assert.ok(Arrays.equals(MediaReadPermissionPlan.requested(33),
                new String[]{MediaReadPermissionPlan.IMAGES}), "granular image request from API 33");
        Assert.ok(Arrays.equals(MediaReadPermissionPlan.requested(34),
                new String[]{MediaReadPermissionPlan.IMAGES, MediaReadPermissionPlan.SELECTED}),
                "full and user-selected access together");
        Assert.ok(MediaReadPermissionPlan.canRead(24, true, false, false), "legacy grant");
        Assert.ok(!MediaReadPermissionPlan.canRead(24, false, true, true), "ignore unknown newer grants on API 24");
        Assert.ok(MediaReadPermissionPlan.canRead(33, false, true, false), "API 33 full images");
        Assert.ok(!MediaReadPermissionPlan.canRead(33, false, false, true), "API 33 has no selected-only grant");
        Assert.ok(MediaReadPermissionPlan.canRead(34, false, false, true), "API 34 selected images");
        Assert.ok(!MediaReadPermissionPlan.canRead(34, false, false, false), "API 34 denied");
        Assert.ok(MediaReadPermissionPlan.canRead(35, false, true, false), "API 35 full images");
        Assert.ok(MediaReadPermissionPlan.requestsMultiple(34), "request selected permission on API 34+");
        Assert.ok(!MediaReadPermissionPlan.requestsMultiple(33), "no selected grant before API 34");
        Assert.eq(MediaReadPermissionPlan.requested(100).length, 2, "future APIs retain granular request");
        System.out.println("  MediaReadPermissionPlanTest: " + Assert.checks + " checks");
    }
}
