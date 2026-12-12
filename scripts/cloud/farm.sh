#!/usr/bin/env bash
# Install, launch, collect. One device or many.
#
#   bash scripts/cloud/farm.sh <apk> [serial ...]
#
# **No adb here**: this is the shape a runner has to have, not a promise that it
# runs from Termux. The interesting part is what it collects -- boot.txt holds
# `compat: device`, the `caps {…}` line and every import/render mark, which is
# the whole reason the diagnostics layer exists.
set -euo pipefail
APK="${1:?usage: farm.sh <apk> [serial ...]}"
shift || true
OUT="$HOME/spk-debug/farm-$(date +%Y%m%d-%H%M%S).txt"
: > "$OUT"

serials=("$@")
if [ ${#serials[@]} -eq 0 ]; then
  mapfile -t serials < <(adb devices | awk 'NR>1 && $2=="device"{print $1}')
fi

for s in "${serials[@]}"; do
  echo "== $s" | tee -a "$OUT"
  adb -s "$s" install -r "$APK" 2>&1 | tail -2 | tee -a "$OUT"
  adb -s "$s" shell am force-stop app.spektralab || true
  adb -s "$s" shell am start -n app.spektralab/.MainActivity 2>&1 | tail -1 | tee -a "$OUT"
  sleep 25
  adb -s "$s" shell dumpsys package app.spektralab 2>/dev/null \
    | grep -E 'versionCode|versionName' | head -2 | tee -a "$OUT" || true
  adb -s "$s" shell cat /sdcard/Android/media/app.spektralab/boot.txt 2>/dev/null \
    | tail -40 | tee -a "$OUT" || true
  echo | tee -a "$OUT"
done
echo "written $OUT"
