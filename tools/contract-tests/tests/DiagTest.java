package app.spektralab.compat;

import app.spektralab.compat.diag.Diag;
import app.spektralab.compat.diag.Redactor;

/**
 * The diagnostics bundle is the one thing a user may forward without reading
 * it first. Two properties are load-bearing: it says what silicon and which
 * policy, and it cannot carry a path.
 */
public final class DiagTest {

    public static void main(String[] args) {
        redaction();
        bundle();
        System.out.println("  DiagTest: " + Assert.checks + " checks");
    }

    private static void redaction() {
        // Every shape below appeared in a real crash body or log line.
        final String blob = "QUJDREVGR0hJ0SktMTU5PUFFSU1RVVldYWVphYmNkZWZnaGlq";  // 49, has digits
        final String digest = "9f2c04a1b7de83c6f05a1d2e9b4c7f30a8e61d5b2c93f47e0a6d81b5c3e29f4a";
        final String nasty = "cannot open /data/user/0/app.spektralab/files/import/1000036421.jpg\n"
                + "content://media/external/images/media/1234\n"
                + "file:///storage/emulated/0/DCIM/Camera/IMG_0421.jpg\n"
                + "C:\\Users\\me\\Pictures\\x.jpg\n"
                + "chunk " + blob + " done\n"
                + "sha " + digest + " end\n"
                + "data:image/jpeg;base64,QUJDREVGR0hJSktMTU5PUA==\n"
                + "/sdcard/Pictures/SpektraLab/SpektraLab_1795586793928.jpg";
        final String r = Redactor.apply(nasty, 4096);
        Assert.ok(!r.contains("/data/"), "no /data/");
        Assert.ok(!r.contains("content://"), "no content://");
        Assert.ok(!r.contains("file://"), "no file://");
        Assert.ok(!r.contains("/storage/"), "no /storage/");
        Assert.ok(!r.contains("/sdcard/"), "no /sdcard/");
        Assert.ok(!r.contains("C:\\"), "no windows path");
        Assert.ok(!r.contains(blob), "no long blob");
        Assert.ok(!r.contains(digest), "no hex digest");
        Assert.ok(!r.contains("QUJDREVGR0hJSktMTU5PUA=="), "no data url payload");
        // **A redactor that eats identifiers makes the report lie.** These two
        // names are 32-38 characters long and were removed by a
        // `[A-Za-z0-9+/]{32,}` rule in the first real bundle.
        final String identifiers = "shaderStorageImageExtendedFormats "
                + "shaderStorageImageWriteWithoutFormat vertexPipelineStoresAndAtomics";
        Assert.eq(Redactor.apply(identifiers, 4096), identifiers, "identifiers survive");
        Assert.ok(r.contains("<path>"), "paths are marked");
        Assert.ok(r.contains("<uri>"), "uris are marked");
        Assert.ok(r.contains("<blob>"), "blobs are marked");
        Assert.ok(!Redactor.leaks(r), "leaks() agrees");

        // Idempotent: a second pass must not eat the markers or expose anything.
        Assert.eq(Redactor.apply(r, 4096), r, "idempotent");

        // A 16-hex device key is not a blob: it is the whole point of the field.
        Assert.ok(!Redactor.apply("key=1a2b3c4d5e6f7a8b", 4096).contains("<blob>"),
                "short key survives");

        // Caps.
        final StringBuilder longLine = new StringBuilder();
        for (int i = 0; i < 900; ++i) longLine.append('x');
        final String cut = Redactor.apply(longLine.toString(), 4096);
        Assert.ok(cut.length() <= Redactor.MAX_LINE + 2, "line cap");

        final StringBuilder many = new StringBuilder();
        for (int i = 0; i < 300; ++i) many.append("line ").append(i).append('\n');
        final String capped = Redactor.apply(many.toString(), 1024);
        Assert.ok(capped.length() <= 1100, "total cap");
        Assert.ok(capped.contains("lines cut"), "truncation is stated");
    }

    private static void bundle() {
        final DeviceSignature sig = new DeviceSignature("Xiaomi", "Redmi", "25053RT47C", "onyx",
                36, 885, RomFamily.HYPEROS, "3.0.305.0", "QTI/qcom",
                "Adreno", "Adreno (TM) 825", "512.800.71", FormFactor.PHONE, true);
        final Diag.Input in = new Diag.Input();
        in.build = "1.7.6n (885)";
        in.sig = sig;
        in.plan = "compat rev=0 fired=0 kill: none"
                + " | live primary=absent v1=false mp=false edge=1440 codec=h264 audio=false ts=last_frame"
                + " | uhdr hdrgm=gain_xmp iso=false floor=0.8"
                + " | graphics transpose=true band=512 checkpoint=false preview>=800"
                + " | store pending=true dateTaken=false wh=false scan=false verify=true"
                + " | ui hdrWindow=true hdrPreview=true inset+=0";
        in.firedLine = "compat: no rule fired";
        // The real object is 864 characters; a single field would be cut at the
        // 400-character line cap, losing subgroup and limits.
        in.caps = "{\"api\":\"1.3.284\",\"ext\":{\"VK_KHR_cooperative_matrix\":false,"
                + "\"VK_KHR_shader_float16_int8\":true,\"VK_KHR_16bit_storage\":true,"
                + "\"VK_KHR_8bit_storage\":true,\"VK_KHR_storage_buffer_storage_class\":true,"
                + "\"VK_KHR_buffer_device_address\":true,\"VK_KHR_timeline_semaphore\":true,"
                + "\"VK_KHR_push_descriptor\":true,\"VK_KHR_shader_atomic_int64\":true,"
                + "\"VK_KHR_shader_integer_dot_product\":true,"
                + "\"VK_EXT_subgroup_size_control\":true},"
                + "\"features\":{\"shaderFloat64\":false,\"shaderInt64\":true,"
                + "\"shaderInt16\":true,\"shaderStorageImageExtendedFormats\":true,"
                + "\"shaderStorageImageWriteWithoutFormat\":true,"
                + "\"fragmentStoresAndAtomics\":true,\"vertexPipelineStoresAndAtomics\":true,"
                + "\"textureCompressionASTC_LDR\":true,\"textureCompressionETC2\":true},"
                + "\"subgroup\":{\"size\":64,\"stages\":48,\"ops\":703},"
                + "\"limits\":{\"shared\":32768,\"wgInvocations\":1024,"
                + "\"wgSize\":[1024,1024,1024],\"wgCount\":65535,"
                + "\"offsetAlign\":64,\"nonCoherentAtom\":1}}";
        in.frame = "5164x3873 preview=1664 engine=spk film=fujifilm_c200 paper=__scan__ gate=135";
        // The one free-form field: an engine sentence with a path in it.
        in.notes = "cannot open /data/user/0/app.spektralab/files/profiles/x.json";

        final String b = Diag.of(in);
        Assert.ok(b.startsWith(Diag.MAGIC), "magic");
        Assert.ok(Diag.safe(b), "safe");
        Assert.ok(b.contains("key=" + sig.key()), "key");
        Assert.ok(b.contains("HyperOS 3.0.305.0"), "rom");
        Assert.ok(b.contains("SDK 36"), "sdk");
        Assert.ok(b.contains("policy=rev=0 fired=0 kill: none"), "policy");
        Assert.ok(b.contains("plan.live=primary=absent"), "plan domain");
        Assert.ok(b.contains("plan.graphics=transpose=true"), "plan graphics");
        Assert.ok(b.contains("caps.api=1.3.284"), "caps api");
        Assert.ok(b.contains("caps.ext.VK_KHR_cooperative_matrix=false"), "caps extension");
        Assert.ok(b.contains("caps.subgroup.size=64"), "caps subgroup");
        Assert.ok(b.contains("caps.subgroup.ops=703"), "caps ops");
        Assert.ok(b.contains("caps.limits.offsetAlign=64"), "caps limits");
        Assert.ok(b.contains("caps.limits.wgSize=1024,1024,1024"), "caps array");
        Assert.ok(b.contains("caps.features.shaderFloat64=false"), "caps feature");
        Assert.ok(b.contains("caps.features.shaderStorageImageExtendedFormats=true"),
                "a 36-character feature name survives redaction");
        Assert.ok(!b.contains("<blob>"), "nothing in the caps block looks like data");
        Assert.ok(b.contains("frame=5164x3873"), "frame");
        Assert.ok(!b.contains("/data/"), "notes redacted");
        Assert.ok(b.length() <= Diag.MAX_BYTES + 64, "size");
        // Nothing may be silently cut: every line fits, and the tail of the caps
        // object (the part the old shape lost) is present.
        for (String line : b.split("\n", -1)) {
            Assert.ok(line.length() <= Redactor.MAX_LINE, "line fits: " + line.length());
        }
        Assert.ok(b.contains("nonCoherentAtom=1"), "caps tail survives");

        // A null signature must still produce a bundle, not a crash: this is
        // built from a crash path where nothing is guaranteed.
        final Diag.Input empty = new Diag.Input();
        final String e = Diag.of(empty);
        Assert.ok(e.startsWith(Diag.MAGIC), "empty magic");
        Assert.ok(e.contains("device=unknown"), "empty device");
        Assert.ok(e.contains("policy=none"), "empty policy");
        Assert.ok(Diag.safe(e), "empty safe");
        Assert.ok(Diag.of(null).startsWith(Diag.MAGIC), "null input");

        // A caps object that is not JSON degrades to one raw line, not to a crash.
        final Diag.Input bad = new Diag.Input();
        bad.caps = "not-json";
        Assert.ok(Diag.of(bad).contains("caps=not-json"), "bad caps degrade");
    }
}
