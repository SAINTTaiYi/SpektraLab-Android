#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# bash qa/run-diagnostic-tiff.sh base-915.apk candidate.apk-or-dex 915-master-fixture-dir new-work-dir
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd); cd "$root"
a=$(realpath "$1"); b=$(realpath "$2"); fixtures=$(realpath "$3"); run=$(realpath -m "$4")
mkdir "$run"; mkdir "$run/classes" "$run/out"
export TMPDIR="$run"
sdk=${ANDROID_SDK:-$HOME/Android/Sdk}; jar="$sdk/platforms/android-36/android.jar"
sha256sum -c <(printf '40f9a2005be4c1be41b2a0ae2987be93bf612b7d2241ff696c6ac88954fbbe6f  %s\n' "$a")
python3 qa/master-check-fixtures.py "$fixtures" "$run/cases"
sha256sum "$fixtures"/spk-tiff.tif "$fixtures"/spk-tifflin.tif "$fixtures"/spk-dng.dng "$fixtures"/fotu-tiff.tif > "$run/fixtures.sha256"
javac -J-Xmx440m -encoding UTF-8 -cp "$jar" -sourcepath app/src/main/java -d "$run/classes" qa/DiagnosticSinkProbe.java qa/MasterCheckProbe.java
java -Xmx192m -cp "$sdk/build-tools/36.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$jar" --min-api 24 --output "$run/probe.jar" "$run/classes/app/spektralab/"{DiagnosticSinkProbe,MasterCheckProbe}*.class
cp "$a" "$run/before.apk"; cp "$b" "$run/after.${b##*.}"; chmod 400 "$run/probe.jar" "$run/before.apk" "$run/after.${b##*.}"
cd /
for mode in before after; do
    dest="$run/$mode.apk"; if [[ "$mode" = after ]]; then dest="$run/after.${b##*.}"; fi
    export CLASSPATH="$run/probe.jar:$dest"
    timeout -k 3s 38s /system/bin/app_process /system/bin app.spektralab.DiagnosticSinkProbe "$mode" "$run/out"
    timeout -k 3s 40s /system/bin/app_process /system/bin app.spektralab.MasterCheckProbe "$mode" "$fixtures" "$run/cases"
done
sha256sum -c "$run/fixtures.sha256"
printf '%s\n' "RECEIPT $run"
