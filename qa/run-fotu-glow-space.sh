#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# bash qa/run-fotu-glow-space.sh build-probe NEW-dir
# bash qa/run-fotu-glow-space.sh unpack APK NEW-payload-dir [candidate-lib-dir]
# bash qa/run-fotu-glow-space.sh probe-dir APK-or-DEX payload-src input output-dir case budget-MiB rc edge w h on|off
# Output dir is private QA scratch. No photo or OS volume is modified by the shim.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd); cd "$root"
case "$1" in
    build-probe)
        w=$(realpath -m "$2"); mkdir "$w" "$w/classes"
        sdk=${ANDROID_SDK:-$HOME/Android/Sdk}; jar="$sdk/platforms/android-36/android.jar"
        javac -J-Xmx430m -encoding UTF-8 -cp "$jar" -sourcepath app/src/main/java -d "$w/classes" qa/FotuGlowSpaceProbe.java
        java -Xmx200m -cp "$sdk/build-tools/36.0.0/lib/d8.jar" com.android.tools.r8.D8 --lib "$jar" --min-api 24 --output "$w/probe.jar" "$w/classes/app/spektralab/FotuGlowSpaceProbe.class"
        chmod 400 "$w/probe.jar"
        clang -fPIC -shared -O2 qa/GlowReservationBudget.c -ldl -o "$w/libglow-probe-budget.so"
        exit 0;;
    unpack)
        apk=$(realpath "$2"); p=$(realpath -m "$3"); mkdir "$p"
        unzip -q "$apk" 'assets/fotufilm/*' 'assets/resources/*' 'lib/arm64-v8a/*' -d "$p"
        if [[ -n ${4:-} ]]; then
            cp "$4/"lib{fotufilmhost,spektrafilm_engine}.so "$p/lib/arm64-v8a/"
        fi
        exit 0;;
esac
probe=$(realpath "$1"); code=$(realpath "$2"); p=$(realpath "$3"); in=$(realpath "$4"); work=$(realpath "$5")
name="$6"; cap=$(( $7 * 1024 * 1024 )); expect="$8"; edge="$9"; w=${10}; h=${11}; glow=${12}
lib="$p/lib/arm64-v8a"; mkdir -p "$work/cache" "$work/code"
# ART refuses writable DEX inputs. On emulated shared storage chmod cannot
# clear write access, so place a private immutable copy in the QA directory.
given="$code"; code="$work/code/$name.${given##*.}"
test ! -e "$code"; cp "$given" "$code"; chmod 400 "$code"
test ! -e "$work/$name.jpg" && test ! -e "$work/$name.alloc"
export QA_GLOW_RESERVE_BUDGET="$cap" QA_GLOW_RESERVE_TRACE="$work/$name.alloc"
export TMPDIR="$work/cache"
(
    # Shipping route defaults, and the tuned glow parameters may not be overridden.
    while IFS= read -r e; do case "$e" in FH_*|FOTU*|SPK_*|G_*|LD_PRELOAD|HL_NUM_THREADS) unset "$e";; esac; done < <(compgen -e)
    cd /
    export FH_STREAM_LOG=1
    export CLASSPATH="$probe/probe.jar:$code" LD_LIBRARY_PATH="$lib:/system/lib64:$PREFIX/lib"
    timeout -k 5s 180s env LD_PRELOAD="$probe/libglow-probe-budget.so" \
        /system/bin/app_process "-Djava.library.path=$lib:/system/lib64" /system/bin app.spektralab.FotuGlowSpaceProbe \
        "$p/assets/fotufilm" "$in" "$work/cache" "$work/$name.jpg" "$edge" "$expect" "$w" "$h" "$glow"
)
if [[ -f "$work/$name.alloc" ]]; then cat "$work/$name.alloc"; fi
if [[ -n $(find "$work" -type f \( -name '.spk-glow-*' -o -name '.fh-plane-*' \) -print -quit) ]]; then
    echo 'Scratch handle not cleaned up' >&2; exit 1
fi
