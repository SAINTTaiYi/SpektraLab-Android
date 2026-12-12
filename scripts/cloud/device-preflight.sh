#!/usr/bin/env bash
# What is this handset, and is the build on it the one we think?
#
#   bash scripts/cloud/device-preflight.sh [serial]
#
# Prints exactly the fields `Compat` resolves against, so a run can be
# attributed to a row in the device library. Requires adb. **Unverified here**:
# Termux has no adb server and the owner's phones are not reachable from this
# machine -- treat this as the spec of what a farm runner must collect.
set -euo pipefail
SER="${1:-}"
ADB=(adb)
if [ -n "$SER" ]; then ADB=(adb -s "$SER"); fi

p() { "${ADB[@]}" shell getprop "$1" 2>/dev/null | tr -d '\r'; }

echo "serial=$("${ADB[@]}" get-serialno 2>/dev/null | tr -d '\r')"
echo "manufacturer=$(p ro.product.manufacturer)"
echo "brand=$(p ro.product.brand)"
echo "model=$(p ro.product.model)"
echo "device=$(p ro.product.device)"
echo "sdk=$(p ro.build.version.sdk)"
echo "display=$(p ro.build.display.id)"
echo "incremental=$(p ro.build.version.incremental)"
echo "soc=$(p ro.soc.manufacturer)/$(p ro.soc.model)"
echo "hardware=$(p ro.hardware)"
echo "uptime=$("${ADB[@]}" shell uptime 2>/dev/null | tr -d '\r')"

# The build that is actually installed -- a stale package is the most common
# reason a farm run disagrees with a bench measurement.
"${ADB[@]}" shell dumpsys package app.spektralab 2>/dev/null \
  | grep -E 'versionCode|versionName' | head -2 | tr -d '\r' || true

# boot.txt is written synchronously and survives a kill; the ring does not.
"${ADB[@]}" shell ls -l /sdcard/Android/media/app.spektralab/boot.txt 2>/dev/null || true
