/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab.compat.policy;

import app.spektralab.compat.CompatDomain;
import app.spektralab.compat.plan.UiPlan;

/** Display and window decisions. */
public interface UiCompatPolicy {
    CompatDomain DOMAIN = CompatDomain.UI;
    UiPlan ui();
}
