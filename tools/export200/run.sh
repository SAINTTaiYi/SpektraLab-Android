#!/data/data/com.termux/files/usr/bin/bash
# A clean directory on internal storage is used for extracted libraries and
# scratch. Never overwrite a previous test, or the photograph being tested.
set -euo pipefail
HERE=$(cd "$(dirname "$0")"; pwd)
if [ "$#" -lt 3 ]; then echo "usage: $0 <candidate.apk> <real-original.jpg> <new-work-dir> [both|spk|fotu]" >&2; exit 2; fi
APK=$(realpath "$1"); INPUT=$(realpath "$2"); WORK=$(realpath -m "$3"); WHICH=${4:-both}
JAR=${ANDROID_SDK:-$HOME/Android/Sdk}/platforms/android-36/android.jar
mkdir "$WORK"
mkdir "$WORK/classes" "$WORK/out" "$WORK/out/cache"
cp "$APK" "$WORK/under-test.apk"; chmod 400 "$WORK/under-test.apk"
unzip -q "$WORK/under-test.apk" 'lib/arm64-v8a/*' 'assets/resources/*' 'assets/fotufilm/*' -d "$WORK"
LIB="$WORK/lib/arm64-v8a"
# Stub declarations alone would not exercise the final APK's classes. Use the
# source for javac's type resolution, but put only the probe in its DEX.
javac -cp "$JAR" -sourcepath "$HERE/../../app/src/main/java" -d "$WORK/classes" "$HERE/Export200.java"
d8 --min-api 24 --lib "$JAR" --output "$WORK/probe.jar" "$WORK/classes/Export200.class"
chmod 400 "$WORK/probe.jar"
cc -O2 "$HERE/check-jpeg.c" -ljpeg -o "$WORK/check-jpeg"
export SPK_SCRATCH_DIR="$WORK/out/cache" SPK_SETUP_CACHE_DIR="$WORK/out/cache"
export SPK_PEAK_LOG=1 FH_TIME=1 FH_STREAM_LOG=1
export CLASSPATH="$WORK/probe.jar:$WORK/under-test.apk" LD_LIBRARY_PATH="$LIB:/system/lib64:$PREFIX/lib"
cd /
exec /system/bin/app_process "-Djava.library.path=$LIB:/system/lib64" /system/bin Export200 \
    "$LIB" "$WORK/assets" "$INPUT" "$WORK/out" "$WHICH"
