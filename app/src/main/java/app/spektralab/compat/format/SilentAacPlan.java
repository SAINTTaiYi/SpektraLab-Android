/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab.compat.format;

/**
 * The frame arithmetic of a silent AAC-LC track, without MediaCodec.
 *
 * <p>{@code SilentAac} needs a device to encode; the contract tests need to
 * know that the plan covers the clip and that every timestamp is monotonic.
 * Keeping the numbers here means a test can prove the shape of the track even
 * when it cannot run the encoder.
 */
public final class SilentAacPlan {

    public static final int SAMPLE_RATE = 48000;
    public static final int FRAME_SAMPLES = 1024;

    private SilentAacPlan() {}

    /** Frames to encode for a clip of {@code durationUs}; two extra flush the tail. */
    public static int frames(long durationUs) {
        if (durationUs <= 0) return 1;
        // Mirror the runtime encoder bound before multiplying arbitrary caller input.
        durationUs = Math.min(durationUs, 60_000_000L);
        final long wanted = (durationUs * SAMPLE_RATE + FRAME_SAMPLES * 1000000L - 1)
                / (FRAME_SAMPLES * 1000000L);
        return (int) Math.min(60000, wanted + 2);
    }

    public static long ptsUs(int index) {
        return (long) index * FRAME_SAMPLES * 1000000L / SAMPLE_RATE;
    }

    public static long durationUs(int frames) {
        return (long) frames * FRAME_SAMPLES * 1000000L / SAMPLE_RATE;
    }
}
