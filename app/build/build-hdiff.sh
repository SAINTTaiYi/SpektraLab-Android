#!/data/data/com.termux/files/usr/bin/bash
# libspkpatch.so -- the in-app HDiffPatch decoder.
#
# It is a separate library on purpose.  The engine's .so must stay
# byte-identical for the Z50 golden and for every delta ever published; adding
# a new translation unit to it would force a full engine rebuild for a feature
# that has nothing to do with rendering.  This object needs libc and libz only,
# and links with the same guarantees as libspkpack.so.
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=$PWD
NDK=${NDK:-$HOME/Android/Sdk/ndk/28.2.13676358}
SYS="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
OUT=app/build/native
TMP=$HOME/spk-debug/tmp/hdiff-obj
mkdir -p "$OUT" "$TMP"

CLANG=clang
CLANGXX=clang++

CFLAGS="--target=aarch64-linux-android24 -std=c11 -O2 -fPIC -ffunction-sections -fdata-sections \
  -D_IS_NEED_ALL_CompressPlugin=0 -D_IS_NEED_DEFAULT_CompressPlugin=0 \
  -D_IS_NEED_ALL_ChecksumPlugin=0 -D_IS_NEED_DEFAULT_ChecksumPlugin=0 \
  -D_CompressPlugin_zlib -D_IS_NEED_DIR_DIFF_PATCH=0 -D_IS_USED_MULTITHREAD=0 \
  -Iapp/src/main/cpp/hdiff -I\"$SYS/usr/include\""

$CLANG $CFLAGS -c app/src/main/cpp/hdiff/libHDiffPatch/HPatch/patch.c -o "$TMP/patch.o"
$CLANG $CFLAGS -c app/src/main/cpp/hdiff/file_for_patch.c -o "$TMP/file_for_patch.o"

$CLANGXX --target=aarch64-linux-android24 -std=c++17 -O2 -fPIC \
  -fno-exceptions -fno-rtti -ffunction-sections -fdata-sections \
  -nostdinc++ -I"$SYS/usr/include" -Iapp/src/main/cpp/hdiff \
  -D_IS_NEED_ALL_CompressPlugin=0 -D_IS_NEED_DEFAULT_CompressPlugin=0 \
  -D_IS_NEED_ALL_ChecksumPlugin=0 -D_IS_NEED_DEFAULT_ChecksumPlugin=0 \
  -D_CompressPlugin_zlib -D_IS_NEED_DIR_DIFF_PATCH=0 -D_IS_USED_MULTITHREAD=0 \
  -c app/src/main/cpp/hdiff/hpatch_jni.cpp -o "$TMP/hpatch_jni.o"

$CLANGXX --target=aarch64-linux-android24 -shared -nostdlib++ \
  -Wl,--gc-sections -Wl,-soname,libspkpatch.so -Wl,-z,max-page-size=16384 \
  -Wl,--hash-style=both -Wl,-z,noexecstack -Wl,--build-id=sha1 \
  "$TMP/hpatch_jni.o" "$TMP/patch.o" "$TMP/file_for_patch.o" \
  -L"$SYS/usr/lib/aarch64-linux-android/29" -lz -llog -lc -lm -ldl \
  -o "$OUT/libspkpatch.so"
strip --strip-all "$OUT/libspkpatch.so"
echo "built $OUT/libspkpatch.so $(stat -c%s "$OUT/libspkpatch.so") bytes"
readelf -d "$OUT/libspkpatch.so" | grep -E 'NEEDED|SONAME'
readelf -lW "$OUT/libspkpatch.so" | awk '/LOAD/{print "LOAD align " $NF}'
