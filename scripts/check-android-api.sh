#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Lint CLI does not see this non-Gradle packaging layout by default. Supply a
# temporary Android project with explicit source AND actual bytecode. No network.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
JAR="$SDK/platforms/android-36/android.jar"
export JAVA_HOME="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
export ANDROID_HOME="$SDK"
LINT="${SPK_LINT:-$SDK/cmdline-tools/latest/bin/lint}"
if [ ! -f "$LINT" ]; then LINT="$SDK/cmdline-tools/cmdline-tools/bin/lint"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
P="$T/SpektraLab"; mkdir -p "$P/src" "$P/bin/classes"
cp "$ROOT/app/src/main/AndroidManifest.xml" "$P/"
cp -R "$ROOT/app/src/main/java/." "$P/src/"
cp -R "$ROOT/app/src/main/res" "$P/"
printf 'target=android-36\n' > "$P/project.properties"
find "$P/src" -name '*.java' | sort > "$T/sources"
javac -source 17 -target 17 -encoding UTF-8 -nowarn -classpath "$JAR" -d "$P/bin/classes" @"$T/sources"
# A separate positive control prevents an empty source scan from looking green.
mkdir -p "$P/src/control"
printf '%s\n' 'package control; final class ApiSentinel { void guard(android.graphics.Bitmap b, android.graphics.ColorSpace c) { b.setColorSpace(c); } }' > "$P/src/control/ApiSentinel.java"
LINT_OPTS="${LINT_OPTS:--Xmx1800m}" bash "$LINT" --offline --sdk-home "$SDK" --java-language-level 17 \
    --check NewApi,InlinedApi --xml "$T/result.xml" "$P"
python3 - "$T/result.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
issues=ET.parse(sys.argv[1]).findall('issue'); sentinel=0; other=[]
for i in issues:
    l=i.find('location'); file=l.get('file','') if l is not None else ''; msg=i.get('message','')
    if file.endswith('/control/ApiSentinel.java') and i.get('id')=='NewApi' and 'setColorSpace' in msg and '29' in msg:
        sentinel+=1
    else: other.append((file, l.get('line','?') if l is not None else '?', msg))
for f,n,m in other: print(f'{f}:{n}: {m}',file=sys.stderr)
if sentinel!=1 or other: sys.exit(f'API lint failed: sentinel={sentinel}, findings={len(other)}')
print('API lint: NewApi/InlinedApi clean; API-29 sentinel detected at minSdk 24')
PY
