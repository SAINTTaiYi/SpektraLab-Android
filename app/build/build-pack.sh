#!/data/data/com.termux/files/usr/bin/bash
# libspkpack.so -- the first-launch unpacker for assets/pack.lz.
#
# One dependency: libc.  The LZMA decoder is vendored (public domain, 7-Zip
# SDK) and the loader uses nothing from libc++ on purpose: this object is the
# first thing the app calls, so it must not need a second library to load.
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=$PWD
NDK=${NDK:-$HOME/Android/Sdk/ndk/28.2.13676358}
SYS="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
OUT=app/build/native
TMP=$HOME/spk-debug/tmp/pack-obj
mkdir -p "$OUT" "$TMP"

CLANG=clang
CLANGXX=clang++

$CLANG --target=aarch64-linux-android24 -x c -std=c11 -O2 -fPIC \
  -ffunction-sections -fdata-sections \
  -I"$SYS/usr/include" \
  -c app/src/main/cpp/lzma/LzmaDec.c -o "$TMP/lzma_dec.o"

$CLANGXX --target=aarch64-linux-android24 -std=c++17 -O2 -fPIC \
  -fno-exceptions -fno-rtti -ffunction-sections -fdata-sections \
  -nostdinc++ -I"$SYS/usr/include" -Iapp/src/main/cpp \
  -c app/src/main/cpp/pack_unpack.cpp -o "$TMP/pack_unpack.o"

$CLANGXX --target=aarch64-linux-android24 -shared -nostdlib++ \
  -Wl,--gc-sections -Wl,-soname,libspkpack.so -Wl,-z,max-page-size=16384 \
  -Wl,--hash-style=both -Wl,-z,noexecstack -Wl,--build-id=sha1 \
  "$TMP/pack_unpack.o" "$TMP/lzma_dec.o" \
  -L"$SYS/usr/lib/aarch64-linux-android/29" -lc -lm -ldl \
  -o "$OUT/libspkpack.so"
strip --strip-all "$OUT/libspkpack.so"
echo "built $OUT/libspkpack.so $(stat -c%s "$OUT/libspkpack.so") bytes"
readelf -d "$OUT/libspkpack.so" | grep -E 'NEEDED|SONAME'
readelf -lW "$OUT/libspkpack.so" | awk '/LOAD/{print "LOAD align " $NF}'
