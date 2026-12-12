#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# bash qa/run-issues-color.sh fixed.apk-or-dex extracted-dir (assets/ + lib/arm64-v8a/)
set -euo pipefail
root=$(cd "$(dirname "$0")/.."; pwd); cd "$root"; code=$(realpath "$1"); payload=$(realpath "$2")
mkdir -p tmp; w=$(mktemp -d "$root/tmp/issues-color.XXXXXXXX"); mkdir "$w/classes"
sdk="${ANDROID_SDK:-$HOME/Android/Sdk}"; jar="$sdk/platforms/android-36/android.jar"; export TMPDIR="$w"
javac -J-Xmx440m -cp "$jar" -encoding UTF-8 -sourcepath app/src/main/java -d "$w/classes" qa/IssuesColorProbe.java
java -Xmx192m -cp "$sdk/build-tools/36.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$jar" --min-api 24 --output "$w/probe.jar" "$w/classes/app/spektralab/IssuesColorProbe.class"
cp "$code" "$w/app.${code##*.}"; chmod 400 "$w/probe.jar" "$w/app.${code##*.}"
l="$payload/lib/arm64-v8a"; cd /
CLASSPATH="$w/probe.jar:$w/app.${code##*.}" LD_LIBRARY_PATH="$l:/system/lib64:$PREFIX/lib" \
  /system/bin/app_process "-Djava.library.path=$l:/system/lib64" /system/bin app.spektralab.IssuesColorProbe "$l" "$payload/assets" "$w"
