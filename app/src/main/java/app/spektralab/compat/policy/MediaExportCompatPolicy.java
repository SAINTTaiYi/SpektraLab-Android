/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab.compat.policy;

import app.spektralab.compat.CompatDomain;
import app.spektralab.compat.plan.LivePhotoSpec;
import app.spektralab.compat.plan.UltraHdrSpec;

/** The container decisions, per format. */
public interface MediaExportCompatPolicy {
    CompatDomain DOMAIN = CompatDomain.MEDIA;
    LivePhotoSpec livePhoto();
    UltraHdrSpec ultraHdr();
    int jpegQuality();
    String exifSource();
}
