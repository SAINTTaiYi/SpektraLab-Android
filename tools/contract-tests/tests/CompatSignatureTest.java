package app.spektralab.compat;

public final class CompatSignatureTest {
    public static void main(String[] args) {
        Assert.eq(RomFamily.detect("Xiaomi", "Redmi", "OS1.0.4.0.UNBCNXM", "1.0.4.0"),
                RomFamily.HYPEROS, "hyperos");
        Assert.eq(RomFamily.versionOf(RomFamily.HYPEROS, "OS1.0.4.0.UNBCNXM", ""),
                "1.0.4.0", "hyperos version");
        // Real strings from a Redmi 25053RT47C (onyx, SDK 36) on HyperOS 3:
        // DISPLAY is the platform build, the ROM version lives in INCREMENTAL.
        Assert.eq(RomFamily.detect("Xiaomi", "Redmi", "BP2A.250605.031.A3", "OS3.0.305.0.WOLCNXM"),
                RomFamily.HYPEROS, "hyperos 3 keeps its version out of DISPLAY");
        Assert.eq(RomFamily.versionOf(RomFamily.HYPEROS, "BP2A.250605.031.A3", "OS3.0.305.0.WOLCNXM"),
                "3.0.305.0", "hyperos 3 version from INCREMENTAL");
        Assert.eq(RomFamily.detect("Xiaomi", "Redmi", "V14.0.6.0.TKDCNXM", "miui"),
                RomFamily.MIUI, "miui");
        Assert.eq(RomFamily.detect("OPPO", "OPPO", "ColorOS 15.0.1", "15.0.1"),
                RomFamily.COLOROS, "coloros");
        Assert.eq(RomFamily.versionOf(RomFamily.COLOROS, "ColorOS 15.0.1", ""),
                "15.0.1", "coloros version");
        Assert.eq(RomFamily.detect("OnePlus", "OnePlus", "PJZ110_16.0.0", "16.0.0"),
                RomFamily.COLOROS, "oneplus is coloros");
        Assert.eq(RomFamily.detect("vivo", "vivo", "OriginOS 5", "5.0"),
                RomFamily.ORIGINOS, "originos");
        Assert.eq(RomFamily.detect("HONOR", "HONOR", "MagicOS 9.0", "9.0"),
                RomFamily.MAGICOS, "magicos");
        Assert.eq(RomFamily.detect("HUAWEI", "HUAWEI", "HarmonyOS 4.2", "4.2"),
                RomFamily.HARMONYOS, "harmonyos");
        Assert.eq(RomFamily.detect("samsung", "samsung", "UP1A", "UP1A"),
                RomFamily.ONEUI, "oneui");
        Assert.eq(RomFamily.detect("Acme", "Acme", "X1", "X1"), RomFamily.OTHER, "other");

        final DeviceSignature s = new DeviceSignature("Xiaomi", "Redmi", "2410DPN6CC", "diting",
                36, 881, RomFamily.HYPEROS, "2.0.6.0", "Qualcomm",
                "Adreno", "Adreno (TM) 825", "512.800", FormFactor.PHONE, true);
        Assert.ok(s.describe().contains("HyperOS"), "describe");
        Assert.eq(s.key().length(), 16, "key length");
        Assert.eq(s.key(), s.key().toLowerCase(), "key lower");
        final String json = s.toJson();
        try {
            final DeviceSignature back = DeviceSignature.fromJson(json);
            Assert.eq(back.key(), s.key(), "roundtrip key");
            Assert.eq(back.romFamily, RomFamily.HYPEROS, "roundtrip family");
            Assert.eq(back.gpuRenderer, "Adreno (TM) 825", "roundtrip gpu");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        System.out.println("  CompatSignatureTest: " + Assert.checks + " checks");
    }
}
