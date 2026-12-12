package app.spektralab.compat;

/**
 * The rules that ship inside the build.
 *
 * <p>Two properties matter and they pull in opposite directions: a vendor that
 * earned a rule must get it with no network at all, and the vendors that did
 * not must come out byte-identical to the build before the rule existed. Both
 * are asserted here, plus the one that makes a bad rule survivable -- a
 * downloaded document can still turn it off.
 */
public final class CompatBuiltinRulesTest {

    private static DeviceSignature phone(RomFamily fam, String model, String gpu) {
        return new DeviceSignature(fam == RomFamily.HYPEROS ? "Xiaomi" : "OPPO",
                fam == RomFamily.HYPEROS ? "Redmi" : "OPPO", model, model.toLowerCase(java.util.Locale.US),
                36, 887, fam, "15.0.1", "Qualcomm", "Adreno", gpu, "512.800",
                FormFactor.PHONE, true);
    }

    public static void main(String[] args) {
        colorosShipsNoRule();
        xiaomiStaysUntouched();
        downloadedCanUndoIt();
        revDoesNotLeak();
        System.out.println("  CompatBuiltinRulesTest: " + Assert.checks + " checks");
    }

    private static void colorosShipsNoRule() {
        // **The v1-only rule from 890 is gone.** Four unique ColorOS samples are
        // pure v1, but that describes their *camera*; a pure-v1 file from this
        // app showed no badge on a OnePlus PJZ110 (SL-261126-5608) while a
        // pure-v2 file had shown one on an OPPO PMA110 (SL-261126-9D4E). The
        // family now runs the container that was proven on its own hardware.
        final QuirkRegistry r = QuirkRegistry.of(phone(RomFamily.COLOROS, "PJZ110", "Mali-G925"),
                null);
        Assert.ok(r.isInert(), "coloros: no shipped rule fires");
        Assert.eq(r.livePhoto().describe(),
                app.spektralab.compat.plan.LivePhotoSpec.KNOWN_GOOD_860.describe(),
                "coloros: the whole spec is unchanged");
    }

    private static void xiaomiStaysUntouched() {
        final QuirkRegistry r = QuirkRegistry.of(phone(RomFamily.HYPEROS, "diting", "Adreno (TM) 825"),
                null);
        Assert.eq(r.livePhoto().v1MicroVideo, false, "hyperos: v1 stays off");
        Assert.ok(r.isInert(), "hyperos: inert");
        Assert.eq(r.livePhoto().describe(),
                app.spektralab.compat.plan.LivePhotoSpec.KNOWN_GOOD_860.describe(),
                "hyperos: the whole spec is unchanged");
    }

    private static void downloadedCanUndoIt() {
        final String on = "{\"schema\":1,\"rev\":9,\"rules\":[{\"id\":\"try-v1\","
                + "\"domain\":\"media\",\"priority\":100,\"match\":{\"romFamily\":\"coloros\"},"
                + "\"set\":{\"media.live.v1MicroVideo\":true,\"media.live.v2MotionPhoto\":false}}]}";
        final QuirkRegistry r = QuirkRegistry.of(phone(RomFamily.COLOROS, "PJZ110", "Mali-G925"), on);
        Assert.eq(r.livePhoto().v1MicroVideo, true, "a downloaded rule can add v1");
        Assert.eq(r.livePhoto().v2MotionPhoto, false, "…and drop v2, per key");
        Assert.eq(r.rev(), 9L, "rev comes from the download");
    }

    private static void revDoesNotLeak() {
        final QuirkRegistry r = QuirkRegistry.of(phone(RomFamily.HYPEROS, "diting", "Adreno (TM) 825"),
                "{\"schema\":1,\"rev\":7,\"rules\":[]}");
        Assert.eq(r.rev(), 7L, "rev is the download's");
        Assert.eq(r.livePhoto().v1MicroVideo, false, "a download with no rules keeps the defaults");
    }
}
