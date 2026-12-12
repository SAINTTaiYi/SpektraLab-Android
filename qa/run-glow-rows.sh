#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Usage: bash qa/run-glow-rows.sh SHA-pinned-916-source-tree NEW-dir
set -euo pipefail
src=$(cd "$(dirname "$0")/.." && pwd); old=$(realpath "$1")/app/src/main/cpp; w=$(realpath -m "$2")
sha256sum -c <(printf '9c9130aa5202516748b9549897f9ef8b50bb05226764d3f09fe38f95d2cbcf6d  %s\n' "$old/lrglow.cpp")
mkdir "$w"
cxx=(${CXX:-clang++} -std=c++17 -O2 -fno-fast-math -ffp-contract=off)
"${cxx[@]}" -Dlrglow=oldglow -c "$old/lrglow.cpp" -o "$w/old.o"
new="$src/app/src/main/cpp"
"${cxx[@]}" -c "$new/lrglow.cpp" -o "$w/new.o"
"${cxx[@]}" -I"$new" "$src/qa/GlowRowExactTest.cpp" "$w/old.o" "$w/new.o" -o "$w/glow-rows"
"$w/glow-rows"
"${cxx[@]}" -I"$new" "$src/qa/GlowScratchTest.cpp" "$w/new.o" -o "$w/glow-scratch"
"$w/glow-scratch" "$w"
