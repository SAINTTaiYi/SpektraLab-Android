package app.spektralab.compat;

public final class CompatRuleEngineTest {

    private static DeviceSignature xiaomi() {
        return new DeviceSignature("Xiaomi", "Redmi", "2410DPN6CC", "diting",
                36, 881, RomFamily.HYPEROS, "2.0.6.0", "Qualcomm",
                "Adreno", "Adreno (TM) 825", "512.800", FormFactor.PHONE, true);
    }

    private static DeviceSignature oppo() {
        return new DeviceSignature("OPPO", "OPPO", "PJZ110", "ossi",
                35, 881, RomFamily.COLOROS, "15.0.1", "MediaTek",
                "Mali", "Mali-G925-Immortalis MC12", "1.3.305", FormFactor.PHONE, true);
    }

    public static void main(String[] args) {
        defaults();
        priorityWinsPerKey();
        domainIsolation();
        maxBuildRetires();
        regexAndRanges();
        unknownMatchRejectsRule();
        badValueDropsKeyNotFile();
        kills();
        duplicates();
        System.out.println("  CompatRuleEngineTest: " + Assert.checks + " checks");
    }

    private static void defaults() {
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), "{\"schema\":1,\"rev\":7,\"rules\":[]}");
        Assert.eq(r.rev(), 7L, "rev");
        Assert.ok(r.isInert(), "empty config is inert");
        Assert.eq(r.livePhoto().primaryLength, app.spektralab.compat.plan.LivePhotoSpec.PrimaryLength.ABSENT,
                "primary length defaults to absent");
        Assert.eq(r.livePhoto().v1MicroVideo, false, "v1 off");
        Assert.eq(r.livePhoto().filenameSuffixMP, false, "mp off");
        Assert.eq(r.graphics().iirTranspose, true, "transpose on");
        Assert.eq(r.graphics().bandRows, 512L, "band rows");
        Assert.ok(r.feature("live_photo"), "features on by default");
        Assert.eq(r.featureReason("live_photo"), "", "no reason");
    }

    private static void priorityWinsPerKey() {
        final String cfg = "{\"schema\":1,\"rev\":2,\"rules\":["
                + "{\"id\":\"a\",\"domain\":\"media\",\"priority\":10,\"match\":{\"manufacturer\":\"Xiaomi\"},"
                + "\"set\":{\"media.live.v1MicroVideo\":true}},"
                + "{\"id\":\"b\",\"domain\":\"media\",\"priority\":20,\"match\":{\"manufacturer\":\"Xiaomi\"},"
                + "\"set\":{\"media.live.v1MicroVideo\":false}}]}";
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(r.livePhoto().v1MicroVideo, false, "higher priority wins");
        Assert.ok(r.config().fired.contains("a"), "lower rule fired on the way");
        Assert.ok(r.config().fired.contains("b"), "higher rule fired last");
    }

    private static void domainIsolation() {
        final String cfg = "{\"schema\":1,\"rev\":3,\"rules\":["
                + "{\"id\":\"m\",\"domain\":\"media\",\"match\":{\"manufacturer\":\"OPPO\"},"
                + "\"set\":{\"media.live.primaryLength\":\"zero\"}},"
                + "{\"id\":\"bad\",\"domain\":\"media\",\"match\":{\"manufacturer\":\"OPPO\"},"
                + "\"set\":{\"storage.pending\":false}}]}";
        final QuirkRegistry o = QuirkRegistry.of(oppo(), cfg);
        Assert.eq(o.livePhoto().primaryLength, app.spektralab.compat.plan.LivePhotoSpec.PrimaryLength.ZERO,
                "media rule applies to oppo");
        Assert.eq(o.store().pending, true, "media rule cannot touch storage");
        boolean noted = false;
        for (String n : o.config().notes) if (n.contains("belongs to storage")) noted = true;
        Assert.ok(noted, "rejection is recorded");
        final QuirkRegistry x = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(x.livePhoto().primaryLength, app.spektralab.compat.plan.LivePhotoSpec.PrimaryLength.ABSENT,
                "oppo rule leaves xiaomi alone");
        Assert.ok(x.isInert(), "xiaomi config inert");
    }

    private static void maxBuildRetires() {
        final String cfg = "{\"schema\":1,\"rev\":4,\"rules\":["
                + "{\"id\":\"old\",\"domain\":\"media\",\"priority\":10,\"maxBuild\":800,"
                + "\"match\":{\"manufacturer\":\"Xiaomi\"},\"set\":{\"media.live.v1MicroVideo\":true}}]}";
        Assert.eq(QuirkRegistry.of(xiaomi(), cfg).livePhoto().v1MicroVideo, false, "retired by build");
        final DeviceSignature old = new DeviceSignature("Xiaomi", "Redmi", "2410DPN6CC", "diting",
                36, 790, RomFamily.HYPEROS, "2.0.6.0", "Qualcomm",
                "Adreno", "Adreno (TM) 825", "512.800", FormFactor.PHONE, true);
        Assert.eq(QuirkRegistry.of(old, cfg).livePhoto().v1MicroVideo, true, "applies before the fix");
    }

    private static void regexAndRanges() {
        final String cfg = "{\"schema\":1,\"rev\":5,\"rules\":["
                + "{\"id\":\"r\",\"domain\":\"graphics\",\"priority\":10,"
                + "\"match\":{\"gpuRenderer\":\"~Adreno.*\",\"sdk\":\">=33\",\"build\":\"800..900\"},"
                + "\"set\":{\"graphics.iirTranspose\":false,\"graphics.bandRows\":256}}]}";
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(r.graphics().iirTranspose, false, "regex matched");
        Assert.eq(r.graphics().bandRows, 256L, "int applied");
        Assert.eq(QuirkRegistry.of(oppo(), cfg).graphics().iirTranspose, true, "mali untouched");
    }

    private static void unknownMatchRejectsRule() {
        final String cfg = "{\"schema\":1,\"rev\":6,\"rules\":["
                + "{\"id\":\"typo\",\"domain\":\"media\",\"match\":{\"manufacturr\":\"Xiaomi\"},"
                + "\"set\":{\"media.live.v1MicroVideo\":true}}]}";
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(r.livePhoto().v1MicroVideo, false, "typo must not match everything");
        boolean noted = false;
        for (String n : r.config().notes) if (n.contains("unknown match field")) noted = true;
        Assert.ok(noted, "typo recorded");
    }

    private static void badValueDropsKeyNotFile() {
        final String cfg = "{\"schema\":1,\"rev\":7,\"rules\":["
                + "{\"id\":\"half\",\"domain\":\"media\",\"match\":{\"manufacturer\":\"Xiaomi\"},"
                + "\"set\":{\"media.live.primaryLength\":\"maybe\",\"media.live.maxClipEdge\":2160}}]}";
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(r.livePhoto().primaryLength, app.spektralab.compat.plan.LivePhotoSpec.PrimaryLength.ABSENT,
                "bad enum dropped");
        Assert.eq(r.livePhoto().maxClipEdge, 2160L, "good key kept");
    }

    private static void kills() {
        final String cfg = "{\"schema\":1,\"rev\":8,\"kill\":{"
                + "\"live_photo\":{\"enabled\":false,\"reason\":\"badge regression\"},"
                + "\"uhdr\":{\"enabled\":false,\"maxBuild\":800}},"
                + "\"rules\":[]}";
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(r.feature("live_photo"), false, "killed");
        Assert.eq(r.featureReason("live_photo"), "badge regression", "reason");
        Assert.eq(r.feature("uhdr"), true, "kill retired by build");
        Assert.eq(r.feature("glow"), true, "unknown feature on");
        Assert.eq(r.feature("live_photo"), false, "kill not undone by rules");
    }

    private static void duplicates() {
        final String cfg = "{\"schema\":1,\"rev\":9,\"rules\":["
                + "{\"id\":\"x\",\"domain\":\"media\",\"priority\":1,\"match\":{},\"set\":{\"media.live.maxClipEdge\":1440}},"
                + "{\"id\":\"x\",\"domain\":\"media\",\"priority\":2,\"match\":{},\"set\":{\"media.live.maxClipEdge\":2160}}]}";
        final QuirkRegistry r = QuirkRegistry.of(xiaomi(), cfg);
        Assert.eq(r.livePhoto().maxClipEdge, 1440L, "first id wins");
        boolean noted = false;
        for (String n : r.config().notes) if (n.contains("duplicate rule id")) noted = true;
        Assert.ok(noted, "duplicate noted");
    }
}
