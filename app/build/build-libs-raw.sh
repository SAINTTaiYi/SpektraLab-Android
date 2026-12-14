#!/data/data/com.termux/files/usr/bin/bash
# LibRaw, with one change: HE/HE* is recognised by the bits in the file, not
# by a whitelist of four camera names.
#
# LibRaw 0.22.2 decides what a Nikon NEF holds by asking whether the model is
# one of "NIKON Z 9", "NIKON Z 8", "NIKON Z f", "NIKON Z6_3". Every body
# released after that list was written -- Z50II included -- falls through to
# the lossless decoder, which then reads a JPEG-XS bitstream as Huffman codes.
# It does not always throw: on this bench it returned "No error" with
# error_count = 34,353,576, which is the app's "decoder reported corrupt data".
#
# The file itself says what it is -- JPEG-XS starts FF 10 FF 50 -- so the test
# reads four bytes at the strip offset instead of comparing names. Same build
# decodes lossless NEFs to the identical samples (hash 8ce206ae9c0e676e on the
# Z 50 bench file before and after).
set -e
TREE="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$TREE"
PREFIX=/data/data/com.termux/files/usr
ROOT=app/build/libraw
SRC="$ROOT/LibRaw-0.22.2"
TARBALL="$ROOT/LibRaw-0.22.2.tar.gz"
OUT=app/build/native
mkdir -p "$ROOT" "$OUT"

if [ ! -f "$TARBALL" ]; then
  echo "  fetching $TARBALL"
  curl -fsSL -o "$TARBALL" https://www.libraw.org/data/LibRaw-0.22.2.tar.gz
fi
if [ ! -d "$SRC" ]; then
  tar xzf "$TARBALL" -C "$ROOT"
fi
if ! grep -q "JPEG-XS bitstream" "$SRC/src/metadata/tiff.cpp"; then
  patch -p1 -d "$ROOT" < app/build/libraw-he-sniff.patch
fi

# **Every body upstream knows and this tarball does not.** `adobe_coeff` is a
# prefix table: a body with no row keeps `cam_xyz` at the sRGB->XYZ default, so
# its colour is never corrected at all. The Nikon Z 50II is what surfaced it --
# it reports `Z50_2`, with no space, and misses the `"Z 50"` row. The rows come
# from LibRaw master and are appended at the end of the table, so every existing
# lookup is unchanged. Idempotent: safe on every build.
python3 app/build/libraw-new-cameras.py "$SRC/src/tables/colordata.cpp"

# **DNG 1.7 JPEG XL (compression 52546).** Upstream hands that compression to
# Adobe's DNG SDK, which this GPL build cannot link, so the loader is written
# against jxldec instead: one plain-C file, no dependencies, bit-exact on the
# Modular streams every camera writes here. The sources ship in the app tree
# (`app/src/main/cpp/jxldec`), the loader patch is idempotent, and the file is
# copied into LibRaw's own decoder directory because that is where the
# `#include "jxl.h"` in `fp_dng.cpp` resolves.
cp -f app/src/main/cpp/jxldec/jxl.c "$SRC/src/decoders/jxl.c"
cp -f app/src/main/cpp/jxldec/jxl.h "$SRC/src/decoders/jxl.h"
python3 app/build/libraw-jxl-dng.py "$SRC"

# *_ph.cpp are placeholder translation units; they duplicate symbols that the
# real files define.
build_one() {   # $1 = extra flags, $2 = output, $3 = object dir
  local extra="$1" out="$TREE/$2" obj="$TREE/$3"
  rm -rf "$obj"; mkdir -p "$obj"
  ( cd "$SRC" && find src -name '*.cpp' | grep -v '_ph\.cpp$' | sort | \
      xargs -P 8 -I{} sh -c 'o="'"$obj"'/$(echo "$1" | tr "/" "_").o"; exec clang++ -std=c++17 -O2 -fPIC -I. -DUSE_ZLIB -DUSE_JPEG -DUSE_JPEG8 -DUSE_LCMS2 '"$extra"' -w -c "$1" -o "$o"' _ {} )
  # jxldec is C, not C++: `clang` with `-x c`, straight into the same archive.
  clang -O2 -fPIC -w -x c -c "$SRC/src/decoders/jxl.c" -o "$obj/jxldec.o"
  shift 3          # flags, output, objects — the rest is link flags
  relink_one "$out" "$obj" "$@"
}
relink_one() { # $1 absolute output; $2 absolute objects; rest = link flags
  local out="$1" obj="$2"; shift 2
  [ -d "$obj" ] || { echo "missing objects: $obj" >&2; return 1; }
  clang++ -shared -o "$out" "$obj"/*.o -L"$PREFIX/lib" -ljpeg -lz -llcms2 "$@" \
    -Wl,-soname,"$(basename "$out")",-z,max-page-size=16384
}

if [ "${RAW_RELINK_ONLY:-0}" = "1" ]; then
  relink_one "$TREE/$OUT/libraw.so" "$TREE/$ROOT/obj-nothreads"
  relink_one "$TREE/$OUT/libraw_r.so" "$TREE/$ROOT/obj-threads"
else
  # **PPG in parallel.** `misc_demosaic.cpp` -- where `ppg_interpolate` lives --
  # has carried `#pragma omp parallel for` on all three of its row loops since
  # upstream wrote it; every build so far left `LIBRAW_USE_OPENMP` undefined, so
  # none of it ran. Measured on a 20.9 MP NEF: `dcraw_process` 642 ms alone, and
  # the demosaic is the bulk of it. Each row's pixels are independent within a
  # phase, so the pragma changes no value: the same picture, bit for bit.
  # `-static-openmp` links the runtime in, so the APK gains no new .so.
  # **OpenMP is OFF on purpose.** 1.7.8do enabled the upstream `#pragma omp`
  # in `ppg_interpolate` and linked libomp statically into this shared object.
  # Static OpenMP inside a dlopen'ed .so is not a supported configuration, and
  # 1.7.8eg proved it: ten crash reports in ten minutes, every one of them
  # with the faulting PC inside `__kmpc_critical_with_hint`,
  # `__kmp_acquire_queuing_lock` or the aarch64 atomic those locks use, with a
  # garbage lock pointer as the fault address. The demosaic is single-threaded
  # again until it is done with a thread pool we own.
  build_one "-DLIBRAW_NOTHREADS" "$OUT/libraw.so"   "$ROOT/obj-nothreads"
  build_one ""                 "$OUT/libraw_r.so" "$ROOT/obj-threads"
fi
ls -l "$OUT/libraw.so" "$OUT/libraw_r.so"
