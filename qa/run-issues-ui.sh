#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# bash qa/run-issues-ui.sh legacy.apk fixed.apk-or-dex
set -euo pipefail
root=$(cd "$(dirname "$0")/.."; pwd); cd "$root"
mkdir -p tmp
w=$(mktemp -d "$root/tmp/issues-ui.XXXXXXXX"); mkdir -p "$w/classes"
jar="${ANDROID_SDK:-$HOME/Android/Sdk}/platforms/android-36/android.jar"
d8="${ANDROID_SDK:-$HOME/Android/Sdk}/build-tools/36.0.0/lib/d8.jar"
export TMPDIR="$w"
javac -J-Xmx460m -encoding UTF-8 -cp "$jar" -sourcepath app/src/main/java -d "$w/classes" qa/IssuesUiProbe.java
java -Xmx192m -cp "$d8" com.android.tools.r8.D8 --lib "$jar" --min-api 24 --output "$w/probe.jar" "$w/classes/app/spektralab/IssuesUiProbe"*.class
chmod 400 "$w/probe.jar"
for mode in legacy fixed; do
    mkdir "$w/$mode"; subject="$w/$mode/app.${1##*.}"; cp "$1" "$subject"; chmod 400 "$subject"; shift
    CLASSPATH="$w/probe.jar:$subject" timeout -k 2s 25s /system/bin/app_process /system/bin app.spektralab.IssuesUiProbe "$mode" "$w/$mode"
done
