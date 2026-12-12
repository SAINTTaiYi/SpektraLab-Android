#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# bash qa/run-issues-glow.sh fixed.apk reference-z50-lossless.nef [one|both engines]
set -euo pipefail
root=$(cd "$(dirname "$0")/.."; pwd); cd "$root"
apk=$(realpath "$1"); raw=$(realpath "$2"); engines=${3:-both}
sha256sum -c <(printf 'b25081cf9adcd51fec020b6d227ff094bc0327cbd26d76bad7e1dee3fb4c034a  %s\n' "$raw")
mkdir -p tmp; w=$(mktemp -d "$root/tmp/issues-glow.XXXXXXXX"); mkdir -p "$w/cache" "$w/classes"
export TMPDIR="$w" SPK_SCRATCH_DIR="$w/cache" SPK_SETUP_CACHE_DIR="$w/cache"
sdk=${ANDROID_SDK:-$HOME/Android/Sdk}; jar="$sdk/platforms/android-36/android.jar"
javac -J-Xmx450m -encoding UTF-8 -cp "$jar" -sourcepath app/src/main/java -d "$w/classes" qa/IssuesGlowProbe.java
java -Xmx192m -cp "$sdk/build-tools/36.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$jar" --min-api 24 --output "$w/probe.jar" "$w/classes/app/spektralab/IssuesGlowProbe.class"
cp "$apk" "$w/app.apk"; chmod 400 "$w/probe.jar" "$w/app.apk"
unzip -q "$w/app.apk" 'assets/fotufilm/*' 'assets/resources/*' 'lib/arm64-v8a/*' -d "$w"
lib="$w/lib/arm64-v8a"; cd /
case "$engines" in both) engines='fotu spk';; fotu|spk) ;; *) exit 64;; esac
for e in $engines; do
    CLASSPATH="$w/probe.jar:$w/app.apk" LD_LIBRARY_PATH="$lib:/system/lib64:$PREFIX/lib" \
      timeout -k 3s 115s /system/bin/app_process "-Djava.library.path=$lib:/system/lib64" /system/bin app.spektralab.IssuesGlowProbe \
      "$e" "$lib" "$w/assets" "$raw" "$w" fixed
    test -s "$w/$e-on.jpg"; ! cmp -s "$w/$e-off.jpg" "$w/$e-on.jpg"
done
printf 'outputs %s\n' "$w"
