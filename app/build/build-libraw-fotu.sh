#!/data/data/com.termux/files/usr/bin/bash
# LibRaw 0.22.2 (with the DNG 1.7 JPEG XL loader from `libraw-jxl-dng.py`)
# compiled as hidden-symbol objects for libfotufilmhost.so.
#
# The second engine's codecs library statically carries LibRaw 0.22.2 from
# upstream's own build, without the JPEG XL loader this tree adds
# (`app/build/libraw-jxl-dng.py`, jxldec). libfotufilmcodecs.so is a prebuilt
# artefact (Swift + Halide), so the loader reaches the second engine through
# the host: `app/src/main/cpp/fotufilm/raw_jxl.cpp` runs the same RawDecode
# ladder only for a DNG whose IFD0 says compression 52546, after the codecs
# library has refused it.
#
# Symbols are hidden on purpose: libfotufilmcodecs.so exports its own LibRaw
# 0.22.2 symbols (built with different defines), and the host's copy must never
# interpose those. USE_JPEG / USE_LCMS2 stay off: the only caller is the JXL
# loader and RawDecode's camera-RGB path, which never reaches libjpeg or lcms2;
# zlib is the NDK's libz, which the host already links.
set -euo pipefail
cd "$(dirname "$0")/../.."
SRC=$PWD/app/build/libraw/LibRaw-0.22.2
OBJ=$PWD/app/build/libraw/obj-fotu
STAMP="$OBJ/.stamp"
if [[ ! -d "$SRC/src/decoders" ]]; then
  # Same source the first engine's LibRaw uses; fetch it and apply the same
  # idempotent JPEG XL patch (`jxldec` + libraw-jxl-dng.py).
  ROOT="$PWD/app/build/libraw"
  mkdir -p "$ROOT"
  [[ -f "$ROOT/LibRaw-0.22.2.tar.gz" ]] || curl -fsSL -o "$ROOT/LibRaw-0.22.2.tar.gz" https://www.libraw.org/data/LibRaw-0.22.2.tar.gz
  tar xzf "$ROOT/LibRaw-0.22.2.tar.gz" -C "$ROOT"
  cp -f app/src/main/cpp/jxldec/jxl.c "$SRC/src/decoders/jxl.c"
  cp -f app/src/main/cpp/jxldec/jxl.h "$SRC/src/decoders/jxl.h"
  python3 app/build/libraw-jxl-dng.py "$SRC"
fi
[[ -d "$SRC/src/decoders" ]] || { echo "missing $SRC (LibRaw 0.22.2 source)" >&2; exit 1; }
key=$(find "$SRC/src" "$SRC/libraw" "$SRC/internal" -type f \( -name '*.cpp' -o -name '*.c' -o -name '*.h' \) -print0 \
      | sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)
if [[ -f "$STAMP" && "$(cat "$STAMP")" == "$key" && -f "$OBJ/jxldec.o" ]]; then
  echo "  obj-fotu up to date ($key)"
  exit 0
fi
echo "  compiling LibRaw 0.22.2 (fotu host copy, hidden)"
rm -rf "$OBJ"; mkdir -p "$OBJ"
( cd "$SRC" && find src -name '*.cpp' | grep -v '_ph\.cpp$' | sort | \
    xargs -P 8 -I{} sh -c 'o="'"$OBJ"'/$(echo "{}" | tr "/" "_").o"; exec clang++ -std=c++17 -O2 -fPIC -fvisibility=hidden -fvisibility-inlines-hidden -w -DUSE_ZLIB -I. -c "{}" -o "$o"' )
clang -O2 -fPIC -w -fvisibility=hidden -x c -c "$SRC/src/decoders/jxl.c" -o "$OBJ/jxldec.o"
echo "$key" > "$STAMP"
echo "  obj-fotu: $(ls "$OBJ" | wc -l) objects"
