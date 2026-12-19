#!/data/data/com.termux/files/usr/bin/bash
# The compatibility contract tests. Plain javac + main(), no Gradle, no
# android.jar: every class compiled here is pure Java, which is exactly the
# property that lets these run on a desktop JVM and inside Termux.
#
#   bash tools/contract-tests/run.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/app/build/compat-tests"
rm -rf "$OUT"
mkdir -p "$OUT/classes"

# Pure classes only. The three Android-facing files (Compat, the signature
# provider, the remote manager) are deliberately not compiled here: a contract
# test that needs android.jar is not a contract test.
CORE=$(find "$ROOT/app/src/main/java/app/spektralab/compat" -name '*.java' \
  | grep -v -e '/Compat.java$' -e '/DeviceSignatureProvider.java$' -e '/RemoteCompatConfigManager.java$' \
           -e '/compat/live/' \
  | sort)
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/MotionPhoto.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/engine/JpegExif.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/engine/CaptureExif.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/engine/TiffExportExif.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/engine/GpsExif.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/engine/LensfunCoverage.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/PhotoWork.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/SourceFiles.java"
CORE="$CORE $ROOT/app/src/main/java/app/spektralab/NeutralPatch.java"
TESTS=$(find "$HERE/tests" -name '*.java' | sort)

javac -source 17 -target 17 -encoding UTF-8 -Xlint:-options -nowarn \
  -d "$OUT/classes" $CORE $TESTS

cd "$ROOT"
pass=0
fail=0
for c in app.spektralab.compat.LegacyAlbumFileTest \
         app.spektralab.compat.MediaReadPermissionPlanTest \
         app.spektralab.compat.JsonTest \
         app.spektralab.compat.CompatSignatureTest \
         app.spektralab.compat.CompatSchemaTest \
         app.spektralab.compat.CompatRuleEngineTest \
         app.spektralab.compat.CompatLivePhotoSpecTest \
         app.spektralab.compat.CompatBuiltinRulesTest \
         app.spektralab.compat.DiagTest \
         app.spektralab.FormatContractTest \
         app.spektralab.LivePhotoGoldenTest \
         app.spektralab.LivePhotoContractTest \
         app.spektralab.OplusDialectTest \
         app.spektralab.VivoDialectTest \
         app.spektralab.SourceFilesTest \
         app.spektralab.PhotoWorkTest \
         app.spektralab.NeutralPatchTest \
         app.spektralab.engine.CaptureExifTest \
         app.spektralab.TiffMasterCheckTest \
         app.spektralab.engine.LensfunCoverageTest; do
  if java -cp "$OUT/classes" "$c"; then
    pass=$((pass + 1))
  else
    echo "FAIL $c" >&2
    fail=$((fail + 1))
  fi
done
echo "contract-tests: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
