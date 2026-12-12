/* SpektraLab Android — SPDX-License-Identifier: GPL-3.0-or-later */
package app.spektralab.compat.plan;

import java.util.Arrays;

/** Runtime media-read grants, including Android 14's user-selected photo access. */
public final class MediaReadPermissionPlan {
    public static final String LEGACY = "android.permission.READ_EXTERNAL_STORAGE";
    public static final String IMAGES = "android.permission.READ_MEDIA_IMAGES";
    public static final String SELECTED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED";
    private MediaReadPermissionPlan() {}

    public static String[] requested(int api) {
        if (api >= 34) return new String[]{IMAGES, SELECTED};
        if (api >= 33) return new String[]{IMAGES};
        if (api >= 23) return new String[]{LEGACY};
        return new String[0];
    }

    /** Selected-photo access deliberately means a useful restricted album view, not full access. */
    public static boolean canRead(int api, boolean legacy, boolean images, boolean selected) {
        if (api >= 34) return images || selected;
        if (api >= 33) return images;
        if (api >= 23) return legacy;
        return true;
    }

    public static boolean requestsMultiple(int api) { return api >= 34; }
}
