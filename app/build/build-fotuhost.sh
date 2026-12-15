#!/data/data/com.termux/files/usr/bin/bash
# libfotufilmhost.so -- the Fotu host with the 910 s60 export graph.
#
# **The Halide variants this links are not in `art/`.** The 910 session built
# R7/R8/R9/s60 kernels that the exact-JPEG path needs, and they live outside the
# vendor drop; they are frozen under `spk-debug/fotu/s60/` so a rebuild here is
# reproducible. Without them the host still compiles, but `direct.cpp` is the
# only thing that reaches the best-fit arena and the row-decode path, so the
# export falls back to the 136 s whole-frame route.
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=$PWD
ART=${FOTU_ART:-$HOME/spk-debug/fotu/art}
S60=${FOTU_S60:-$HOME/spk-debug/fotu/s60}
NDK=${NDK:-$HOME/Android/Sdk/ndk/28.2.13676358}
SYS="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
D=app/src/main/cpp/fotufilm
OUT=${1:-app/build/native/fotufilm}
mkdir -p "$OUT"

# DNG 1.7 JPEG XL (compression 52546) reaches this host through a hidden
# copy of the patched LibRaw (`raw_jxl.cpp`); build-libraw-fotu.sh keeps
# its objects up to date next to the LibRaw 0.22.2 source.
LIBSRC="$ROOT/app/build/libraw/LibRaw-0.22.2"
bash app/build/build-libraw-fotu.sh

for f in "$S60/include/fh_render_r9d3.h" "$S60/lib/fh_render_r9d3.a" \
         "$S60/lib/noise.o" "$ART/kernels/fotufilm_halide_android_develop.a"; do
  [[ -f "$f" ]] || { echo "!! missing $f" >&2; exit 1; }
done

clang++ --target=aarch64-linux-android24 -std=c++17 -O2 -fPIC -ffp-contract=off -shared -w \
  -nostdinc++ -I"$SYS/usr/include/c++/v1" -I"$SYS/usr/include" \
  -I"$ART/include" -I"$ART/engine/include" -I"$ART/engine" -I"$ART/kernels" \
  -I"$D" -I"$D/.." -I"$D/rebate" -I"$D/rebate/third_party/stb" -I"$S60/include" -I"$LIBSRC" \
  -DFOTUFILM_HALIDE_ANDROID_AOT=1 -DFH_NO_MAIN=1 -Dffc_decode=fh_exact_decode \
  "$D/host.cpp" "$D/direct.cpp" "$D/print_frame.cpp" "$D/raw_jxl.cpp" \
  "$D/rebate/rebate.cpp" "$D/rebate/rebate_composite.cpp" "$D/rebate/imprint_raster.cpp" \
  app/src/main/cpp/lrglow.cpp "$S60/lib/fast.o" "$S60/lib/noise.o" \
  -Wl,--start-group "$ROOT"/app/build/libraw/obj-fotu/*.o "$S60"/lib/*.a "$ART"/kernels/*.a -Wl,--end-group \
  -L"$ART" -l:libfotufilmcodecs.so \
  -L"$ART/jniLibs/arm64-v8a" -l:libc++_shared.so \
  -L"$SYS/usr/lib/aarch64-linux-android/29" -lc -lm -ldl -llog -lz \
  -Wl,-soname,libfotufilmhost.so -o "$OUT/libfotufilmhost.so"
strip --strip-all "$OUT/libfotufilmhost.so" 2>/dev/null || true
python3 app/build/clear-runpath.py "$OUT/libfotufilmhost.so" >/dev/null
echo "built $OUT/libfotufilmhost.so $(stat -c%s "$OUT/libfotufilmhost.so") bytes"
