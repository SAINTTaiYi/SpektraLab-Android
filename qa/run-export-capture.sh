#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Usage: bash qa/run-export-capture.sh before|candidate APK-or-DEX raw-fixture.nef NEW-work-dir [payload-dir]
# A DEX needs a payload dir containing assets/ and lib/arm64-v8a/.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd); cd "$root"
mode="$1"; code=$(realpath "$2"); raw=$(realpath "$3"); work=$(realpath -m "$4")
sha256sum -c <(printf 'b25081cf9adcd51fec020b6d227ff094bc0327cbd26d76bad7e1dee3fb4c034a  %s\n' "$raw")
mkdir "$work"; mkdir "$work/classes" "$work/scratch"
export TMPDIR="$work" SPK_SCRATCH_DIR="$work/scratch" SPK_SETUP_CACHE_DIR="$work/scratch"
sdk=${ANDROID_SDK:-$HOME/Android/Sdk}; jar="$sdk/platforms/android-36/android.jar"
javac -J-Xmx470m -encoding UTF-8 -cp "$jar" -sourcepath app/src/main/java -d "$work/classes" qa/ExportCaptureProbe.java
java -Xmx256m -cp "$sdk/build-tools/36.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$jar" --min-api 24 --output "$work/probe.jar" "$work/classes/app/spektralab/ExportCaptureProbe.class"
cp "$code" "$work/app.${code##*.}"; chmod 400 "$work/probe.jar" "$work/app.${code##*.}"
if [[ -n ${5:-} ]]; then payload=$(realpath "$5"); else
    payload="$work"; unzip -q "$work/app.apk" 'assets/fotufilm/*' 'assets/resources/*' 'lib/arm64-v8a/*' -d "$payload"
fi
magick -size 960x640 gradient:'#102036-#f2e3cc' -rotate 180 -colorspace sRGB -sampling-factor 4:4:4 -quality 94 "$work/source.jpg"
exiftool -overwrite_original -ExifByteOrder=MM -Make=FixtureCamera -Model=SyntheticBody -DateTimeOriginal='2023:01:02 03:04:05' \
 '-SubSecTimeOriginal=013' '-OffsetTimeOriginal=+05:30' '-ExposureTime=1/137' '-FNumber=2.8' -ISO=640 \
 -FocalLength=35 -FocalLengthIn35mmFormat=50 -LensMake=FixtureLensCo '-LensModel=Fixture lens 35mm' \
 '-ExposureCompensation=-2/3' -MeteringMode#=5 -Flash#=0 -Orientation#=6 -Software='Not SpektraLab' \
 -Artist='QA owner' -SerialNumber='QA-body' -LensSerialNumber='QA-lens' '-GPSLatitude=54.3' \
 -GPSLatitudeRef=N '-GPSLongitude=27.1' -GPSLongitudeRef=E "$work/source.jpg" > /dev/null
ffmpeg -hide_banner -loglevel error -f lavfi -i 'color=blue:s=192x128:r=10:d=0.5' -an -c:v libx264 -threads 1 -pix_fmt yuv420p "$work/clip.mp4"
l="$payload/lib/arm64-v8a"; cd /
CLASSPATH="$work/probe.jar:$work/app.${code##*.}" LD_LIBRARY_PATH="$l:/system/lib64:$PREFIX/lib" \
 timeout -k 5s 210s /system/bin/app_process "-Djava.library.path=$l:/system/lib64" /system/bin app.spektralab.ExportCaptureProbe \
 "$mode" "$l" "$payload/assets" "$raw" "$work" "$work/source.jpg" "$work/clip.mp4"
printf 'outputs %s\n' "$work"
