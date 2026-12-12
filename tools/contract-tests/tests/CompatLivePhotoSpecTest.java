package app.spektralab.compat;

import app.spektralab.compat.plan.LivePhotoSpec;

public final class CompatLivePhotoSpecTest {
    public static void main(String[] args) {
        final LivePhotoSpec spec = LivePhotoSpec.of(new CompatValues());
        Assert.eq(spec.primaryLength, LivePhotoSpec.PrimaryLength.ABSENT, "default primary");
        Assert.eq(spec.v1MicroVideo, false, "default v1");
        Assert.eq(spec.filenameSuffixMP, false, "default mp");
        Assert.eq(spec.maxClipEdge, 1440L, "default edge");
        Assert.eq(spec.codec, "h264", "default codec");
        Assert.eq(spec.copyAudio, true, "default audio");
        Assert.eq(spec.silentAudio, true, "default silent audio");
        Assert.eq(spec.mpf, false, "default mpf");
        Assert.eq(spec.headerOrder, LivePhotoSpec.HeaderOrder.STANDARD, "default header");
        Assert.eq(spec.timestamp, LivePhotoSpec.Timestamp.FIRST_KEYFRAME, "default timestamp");

        Assert.eq(LivePhotoSpec.KNOWN_GOOD_860.primaryLength, spec.primaryLength, "known good primary");
        Assert.eq(LivePhotoSpec.KNOWN_GOOD_860.v1MicroVideo, spec.v1MicroVideo, "known good v1");
        Assert.eq(LivePhotoSpec.KNOWN_GOOD_860.filenameSuffixMP, spec.filenameSuffixMP, "known good mp");

        final CompatValues v = new CompatValues();
        v.put(CompatKeys.LIVE_PRIMARY_LENGTH, "zero");
        v.put(CompatKeys.LIVE_MAX_CLIP_EDGE, "2160");
        v.put(CompatKeys.LIVE_TIMESTAMP, "source");
        final LivePhotoSpec o = LivePhotoSpec.of(v);
        Assert.eq(o.primaryLength, LivePhotoSpec.PrimaryLength.ZERO, "override primary");
        Assert.eq(o.maxClipEdge, 2160L, "override edge");
        Assert.eq(o.timestamp, LivePhotoSpec.Timestamp.SOURCE, "override ts");
        Assert.ok(o.describe().contains("primary=zero"), "describe");

        // The whole default must be the verified shape, not just the three
        // fields named above: a future default that changed the edge or the
        // timestamp would otherwise slip through.
        Assert.eq(LivePhotoSpec.of(new CompatValues()).describe(),
                LivePhotoSpec.KNOWN_GOOD_860.describe(), "default is the whole known-good shape");
        Assert.eq(QuirkRegistry.of(DeviceSignature.unknown(882), null).livePhoto().describe(),
                LivePhotoSpec.KNOWN_GOOD_860.describe(), "an unconfigured registry is known-good");
        System.out.println("  CompatLivePhotoSpecTest: " + Assert.checks + " checks");
    }
}
