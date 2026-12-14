#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
ROOT="$HOME/SpektraLab-apk"
SDK="$HOME/Android/Sdk"
STAGE="$ROOT/app/build/apk"
OUT="${SPK_AAPT_APK:-$ROOT/app/build/SpektraLab-debug.apk}"
TMP="${SPK_APK_OUTPUT:-$ROOT/app/build/SpektraLab-complete.apk}"
cp "$ROOT/app/src/main/AndroidManifest.xml" "$STAGE/AndroidManifest.xml"

# The staging tree keeps its own copies of res/ and assets/, and that has now
# cost two releases: a shader that only reached one of them, and a theme that
# stayed black under a paper-coloured app. Sync from source every time.
# **The English tables ship even on a fresh clone.** `app/src/main/assets/` is
# gitignored, so the canonical copy lives in `tools/i18n/` and is installed here.
# Retire a stale module before hashing/copying so the manifest and APK agree.
rm -f "$ROOT/app/src/main/assets/resources/vulkan/spv_hue.spv" \
      "$STAGE/assets/resources/vulkan/spv_hue.spv"
mkdir -p "$ROOT/app/src/main/assets/i18n"
if [ -f "$ROOT/tools/i18n/en.tsv" ]; then
    cp "$ROOT/tools/i18n/en.tsv" "$ROOT/tools/i18n/phrases.tsv" "$ROOT/app/src/main/assets/i18n/"
fi
cp -a "$ROOT/app/src/main/res/." "$STAGE/res/"
# **The asset trees carry their own identity.** Both of them used to be keyed
# on `versionCode`, so every release -- including the ones that only touched
# Java -- re-copied 48 MB of fotufilm resources and 30 MB of engine resources
# into `filesDir` on the next launch. Hashing the tree here means an upgrade
# that did not change a single asset does not copy a single byte, and one that
# did (a shader, a paper bin) still refreshes exactly what moved.
for T in resources fotufilm; do
    D="$ROOT/app/src/main/assets/$T"
    [ -d "$D" ] || continue
    ( cd "$D" && find . -type f ! -name assets.id -print0 | sort -z \
        | xargs -0 sha256sum | sha256sum | cut -c1-16 > assets.id )
    echo "assets.id $T = $(cat "$D/assets.id")"
done
# The two packed trees: one LZMA stream each, 12.3 MiB where 9,000 zip
# entries paid 22.2 MiB.  Built before the copy so the pack files are part of
# the tree that gets staged.
python3 "$ROOT/app/build/make-pack.py"
cp -a "$ROOT/app/src/main/assets/." "$STAGE/assets/"
# Move the packed trees out of the zip.  What stays ordinary: fonts and i18n
# (the launch plate reads them before the unpacker can finish), the SPIR-V
# registry (check-apk-assets.py proves it against the packaged set), the two
# catalogues (buildUi reads them before the unpacker runs), the licence bundle
# (a plain file is worth 0.35 MiB), and the pack files themselves.
rm -rf "$STAGE/assets/frames" "$STAGE/assets/lensfun"
find "$STAGE/assets/fotufilm" -mindepth 1 -maxdepth 1 \
     ! -name catalog.txt ! -name assets.id -exec rm -rf {} +
find "$STAGE/assets/resources" -mindepth 1 -maxdepth 1 \
     ! -name vulkan ! -name stock_catalog.json ! -name assets.id -exec rm -rf {} +
cd "$STAGE"
aapt package -f -m -M AndroidManifest.xml -S res -A assets -I "$SDK/platforms/android-36/android.jar" \
  -0 lz -F "$OUT" >/dev/null
python3 - "$OUT" "$TMP" <<'PY'
from pathlib import Path
import os, zipfile, sys
src=Path(sys.argv[1])
out=Path(sys.argv[2])
root=Path.home()/'SpektraLab-apk'
store_so = os.environ.get('SPK_STORE_SO', '0') != '0'

lib=root/'app/build/apk/lib/arm64-v8a'
with zipfile.ZipFile(src) as a, zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as z:
    skipped = 0
    for i in a.infolist():
        if i.filename=='classes.dex': continue
        # Two 7.4 MB .cube tables for a DI view this app has no path to: the
        # JNI never calls spk_export_di / spk_render_digital_intermediate, and
        # the engine opens them lazily by name. 3.3 MB compressed, 18% of the
        # download, for a screen no one can reach. Dropped.
        if i.filename.startswith('assets/resources/DI/'):
            skipped += 1
            continue
        # pack-*.lz is already one LZMA stream: deflating it again would cost
        # a minute of build time to add bytes, and openFd() needs it stored.
        if i.filename.endswith('.lz'):
            z.writestr(i, a.read(i.filename), compress_type=zipfile.ZIP_STORED)
            continue
        # **Native libraries are STORED, not deflated.** A one-line Java change
        # cannot move them, but a one-line engine change rewrites the whole
        # deflate stream of a 3 MB .so and turns a 2 MB patch into a 9 MB one.
        # Uncompressed, the bytes of the next build still cover the bytes of
        # this one, which is what an app-update delta is for. The cost is real
        # -- the package is ~11 MB larger -- and it is paid once per new
        # install; the saving is paid on every update after it.
        if store_so and i.filename.startswith('lib/') and i.filename.endswith('.so'):
            z.writestr(i, a.read(i.filename), compress_type=zipfile.ZIP_STORED)
            continue
        z.writestr(i,a.read(i.filename))
    if skipped:
        print('skip DI tables:', skipped)
    z.write(root/'app/build/dex/classes.dex','classes.dex')
    for f in sorted(lib.iterdir()):
        if f.is_file():
            print('pack',f.name,f.stat().st_size)
            z.write(f,'lib/arm64-v8a/'+f.name,
                    compress_type=zipfile.ZIP_STORED if store_so else zipfile.ZIP_DEFLATED)
PY
# **Page-align before signing, not after.** A STORED .so has to start on a
# 16 KiB boundary for `extractNativeLibs` and for the loader's mmap; `zipalign`
# moves bytes, so it runs before the signature that covers them. apksigner's
# signing block goes between the data and the central directory and leaves the
# entry offsets alone.
if [ "${SPK_STORE_SO:-0}" = "0" ]; then
  echo "SPK_STORE_SO=0: .so left deflated (smaller package, bigger engine patches)"
fi
zipalign -f -P 16 4 "$TMP" "$TMP.aligned"
mv "$TMP.aligned" "$TMP"
# v1 as well as v2/v3: apksigner skips JAR signing at minSdk 24 by default,
# and a few OEM installers still refuse a v2-only package.
apksigner sign --ks "$ROOT/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey --v1-signing-enabled true "$TMP"
# A library that cannot load is E-9000 on every device, and it is invisible in
# the build log: the .so is present, its DT_NEEDED just names a file the APK
# does not carry. Check the closure before the file is allowed to leave.
python3 "$ROOT/app/build/check-libs.py" "$TMP"
python3 "$ROOT/app/build/check-apk-assets.py" "$TMP"
apksigner verify --verbose --min-sdk-version 24 "$TMP" > /dev/null
zipalign -c -P 16 4 "$TMP"
# **Every signed build is a potential delta base.** The app's updater needs
# the exact bytes of the build a tester is running; Download copies get
# overwritten and old ones are cleaned, so keep the last 40 here. 29.9 MB each
# is 1.2 GB at the cap, and one missing base turns a 1 MB update into 29.9 MB
# (1.7.8fu was lost that way on 2026-12-14).
VN=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$ROOT/app/src/main/AndroidManifest.xml" | head -1)
BASES="$HOME/spk-debug/delta-bases"
mkdir -p "$BASES"
if [ -n "$VN" ]; then
  cp "$TMP" "$BASES/$VN.apk"
  ls -1t "$BASES"/*.apk 2>/dev/null | tail -n +41 | while read -r old; do
    [ "$old" = "$BASES/$VN.apk" ] || rm -f "$old"
  done
  echo "delta base: $BASES/$VN.apk (keeping 40)"
fi

if [ "${SPK_COPY_TO_DOWNLOAD:-1}" = "1" ]; then
  cp "$TMP" /sdcard/Download/SpektraLab-dev.apk
  echo "Development APK copied to /sdcard/Download/SpektraLab-dev.apk"
else
  echo "SPK_COPY_TO_DOWNLOAD=0: existing Downloads APK was left untouched"
fi
python3 - "$TMP" <<'PY'
import zipfile, sys
with zipfile.ZipFile(sys.argv[1]) as z:
    print('APK native entries:')
    for n in z.namelist():
        if n.endswith('.so') or n=='classes.dex':
            print(n,z.getinfo(n).file_size)
PY
