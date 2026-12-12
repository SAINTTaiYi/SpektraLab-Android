/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab.compat.policy;

import app.spektralab.compat.CompatDomain;
import app.spektralab.compat.plan.GraphicsPlan;

/** One immutable plan, computed once per device+config. */
public interface GraphicsCompatPolicy {
    CompatDomain DOMAIN = CompatDomain.GRAPHICS;
    GraphicsPlan graphics();
}
