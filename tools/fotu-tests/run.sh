#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
if [[ ${1:-} == android-host ]]; then headers="$root/fotufilm/android-host"; else headers="$root/app/src/main/cpp/fotufilm"; fi
mkdir -p "$root/tmp"; export TMPDIR="$root/tmp"
work=$(mktemp -d "$TMPDIR/tone-band.XXXXXXX")
trap 'rm -f "$work/test"; rmdir "$work"' EXIT
"${CXX:-clang++}" -std=c++17 -O2 -pthread -ffp-contract=off \
  -I"$headers" -I"$root/app/src/main/cpp/fotufilm" \
  "$root/tools/fotu-tests/tone-band-test.cpp" -o "$work/test"
"$work/test"
