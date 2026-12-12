package app.spektralab;

import app.spektralab.compat.plan.LivePhotoSpec;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

/**
 * The one live-photo shape that is known to work, as bytes.
 *
 * <p>The fixture is the XMP segment of `SpektraLab_1795586793928.jpg` -- the
 * 1.7.5o export that showed the LIVE badge on HyperOS 3's gallery and in
 * WeChat. It is 877 bytes of metadata, no pixels.
 *
 * <p>If this fails, the default `MotionPhoto.segment` output changed. That may
 * be intentional, but it must be a decision with a new fixture name and a
 * record of which phone verified it -- not a silent "spec improvement".
 */
public final class LivePhotoGoldenTest {
    public static void main(String[] args) throws Exception {
        final byte[] golden = Files.readAllBytes(
                Paths.get("tools/contract-tests/fixtures/live_xmp_860.bin"));
        final byte[] got = MotionPhoto.segment(918884L, 2966637L);
        if (!Arrays.equals(golden, got)) {
            int at = 0;
            while (at < golden.length && at < got.length && golden[at] == got[at]) ++at;
            throw new AssertionError("default segment changed at byte " + at
                    + " (golden " + golden.length + " B, got " + got.length + " B)");
        }

        final byte[] zero = MotionPhoto.segment(918884L, 2966637L,
                new LivePhotoSpec(LivePhotoSpec.PrimaryLength.ZERO, false, false,
                        1440, "h264", false, LivePhotoSpec.Timestamp.LAST_FRAME));
        if (Arrays.equals(zero, golden)) throw new AssertionError("ZERO changed nothing");
        if (!new String(zero, "UTF-8").contains("Item:Length=\"0\" Item:Padding=\"0\"")) {
            throw new AssertionError("ZERO is missing the primary length");
        }

        final byte[] v1 = MotionPhoto.segment(918884L, 2966637L,
                new LivePhotoSpec(LivePhotoSpec.PrimaryLength.ABSENT, false, true, false,
                        1440, "h264", true, true, true,
                        LivePhotoSpec.HeaderOrder.NATIVE, LivePhotoSpec.Timestamp.FIRST_KEYFRAME));
        if (!new String(v1, "UTF-8").contains("GCamera:MicroVideo=\"1\"")) {
            throw new AssertionError("v1 is missing MicroVideo");
        }
        // **One block at a time.** ColorOS's own files carry MicroVideo and
        // nothing else; a file with both lost the badge on two vendors.
        final byte[] onlyV1 = MotionPhoto.segment(918884L, 2966637L,
                new LivePhotoSpec(LivePhotoSpec.PrimaryLength.ABSENT, false, true, false,
                        1440, "h264", false, LivePhotoSpec.Timestamp.LAST_FRAME));
        final String onlyXml = new String(onlyV1, "UTF-8");
        if (!onlyXml.contains("GCamera:MicroVideo=\"1\"")) {
            throw new AssertionError("v1-only is missing MicroVideo");
        }
        if (onlyXml.contains("MotionPhoto")) {
            throw new AssertionError("v1-only still names MotionPhoto");
        }
        if (onlyXml.contains("Container:Item")) {
            throw new AssertionError("v1-only still carries a directory");
        }
        if (onlyV1.length >= golden.length) {
            throw new AssertionError("v1-only is not smaller than v2");
        }

        System.out.println("  LivePhotoGoldenTest: 7 checks, fixture " + golden.length + " B");
    }
}
