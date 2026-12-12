#!/data/data/com.termux/files/usr/bin/bash
# Every Vulkan compute shader compiles, and no shipped .spv is an orphan.
#
# It does NOT compare bytes with the .spv in assets. This toolchain and the one
# that produced the shipped binaries encode the same module with different
# generator words and different decoration ordering (measured: 27 of 24,100
# bytes differ on spk_iir_df_acc, all of them in the header/ID region), so a
# byte gate would fail on every machine and teach everyone to ignore it.
# What it catches is the failure that actually happens: a shader edited into a
# state that no longer compiles, or a .spv committed with no source.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENGINE="${SPK_ENGINE:-$HOME/SpektraLab-android-adreno/engine}"
SH="$ENGINE/src/shaders/vulkan"
ASSETS="${SPK_VULKAN_ASSETS:-$HOME/SpektraLab-apk/app/src/main/assets/resources/vulkan}"

if [ ! -d "$SH" ]; then
  echo "check-shaders: engine tree not found at $SH (set SPK_ENGINE); skipped"
  exit 0
fi
if ! command -v glslangValidator >/dev/null 2>&1; then
  echo "check-shaders: glslangValidator not installed; skipped" >&2
  exit 1
fi

TMP="${TMPDIR:-$HOME/spk-debug/tmp}/spv-check"
rm -rf "$TMP"
mkdir -p "$TMP"

ok=0
fail=0
for f in "$SH"/*.comp; do
  n="$(basename "$f" .comp)"
  if ( cd "$SH" && glslangValidator -V --target-env vulkan1.1 -I. "$n.comp" -o "$TMP/$n.spv" ) >/dev/null 2>"$TMP/$n.err"; then
    ok=$((ok + 1))
  else
    echo "FAIL $n.comp" >&2
    head -4 "$TMP/$n.err" >&2
    fail=$((fail + 1))
  fi
done

orphan=0
if [ -d "$ASSETS" ]; then
  for f in "$ASSETS"/*.spv; do
    [ -e "$f" ] || continue
    n="$(basename "$f" .spv)"
    if [ ! -f "$SH/$n.comp" ]; then
      echo "ORPHAN assets/resources/vulkan/$n.spv has no source" >&2
      orphan=$((orphan + 1))
    fi
  done
fi

echo "shaders: $ok compiled, $fail failed, $orphan orphan(s)"
[ "$fail" -eq 0 ] && [ "$orphan" -eq 0 ]
