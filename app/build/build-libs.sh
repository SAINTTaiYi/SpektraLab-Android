#!/data/data/com.termux/files/usr/bin/bash
# Stage the app's native libraries, under names an APK is allowed to carry.
#
# `libjpeg.so.8` and `libz.so.1` are what upstream calls jpeg-turbo and zlib,
# and the package installer will not extract either one: NativeLibraryHelper
# only copies entries under lib/ whose file name ends in ".so". Shipped under
# those names they never reach nativeLibraryDir, and libraw -- whose DT_NEEDED
# still says "libjpeg.so.8" -- then fails with "library libjpeg.so.8 not found",
# which takes the engine with it. That is the E-9000 every device reported, and
# reinstalling could never fix it.
#
# They are copied out as libjpeg_8.so / libz_1.so. The new names are the same
# length as the old ones, so rewriting the DT_NEEDED and SONAME strings inside
# .dynstr is a byte-for-byte replacement: no offset moves, no section grows, and
# the result is still the vendor's library. The names avoid the ones the system
# already owns -- calling ours "libjpeg.so" shadows the platform's copy for any
# system library that asks for it, which fails with a symbol mismatch instead of
# a clean error.
set -e
cd "$HOME/SpektraLab-apk"
PREFIX=/data/data/com.termux/files/usr
NDK="${ANDROID_NDK:-$HOME/Android/Sdk/ndk/28.2.13676358}"
CXXLIB="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
DST=app/build/apk/lib/arm64-v8a

rm -rf "$DST"
mkdir -p "$DST"
# libc++ must be the NDK's copy, not Termux's: the engine's objects were
# compiled against the NDK's headers, and Termux ships a different (1.3 MB vs
# 9.2 MB) build of the same soname. Swapping it is a silent ABI bet.
cp "$CXXLIB" "$DST"/
cp "$PREFIX/lib/liblcms2.so"      "$DST"/
# LibRaw is ours now: the HE/HE* sniff in `src/metadata/tiff.cpp` is what
# turns a Nikon high-efficiency NEF into a clean "unsupported" instead of
# 34 million out-of-range pixels that the engine reports as "corrupt data".
# It is built from source by app/build/build-libs-raw.sh and lands in
# app/build/native/; the Termux package is only the fallback for a tree that
# has not run that step.
if [ -f app/build/native/libraw.so ]; then
  echo "  libraw: patched build from app/build/native"
  cp app/build/native/libraw.so    "$DST"/
  cp app/build/native/libraw_r.so  "$DST"/
else
  echo "  libraw: WARNING falling back to the Termux package (no HE sniff)"
  cp "$PREFIX/lib/libraw.so"        "$DST"/
  cp "$PREFIX/lib/libraw_r.so"      "$DST"/
fi
cp "$PREFIX/lib/libjpeg.so.8"     "$DST"/libjpeg_8.so
# Keep the private ABI/name LibRaw expects, without the 4-KiB Termux zlib.
# The archive is NDK PIC code; link with API-24 shared stubs, never libc.a.
ARCHLIB="$(dirname "$CXXLIB")"
ld.lld -shared -soname libz_1.so -z max-page-size=16384 --no-undefined \
  --hash-style=both --build-id=sha1 "$ARCHLIB/24/crtbegin_so.o" \
  --whole-archive "$ARCHLIB/libz.a" --no-whole-archive -L"$ARCHLIB/24" -lc -ldl \
  "$ARCHLIB/24/crtend_so.o" -o "$DST/libz_1.so"
mkdir -p app/src/main/assets/licenses
cp "$NDK/NOTICE" app/src/main/assets/licenses/Android-NDK-NOTICE.txt
cp app/build/native/libspektrafilm_engine.so "$DST"/

# The second engine. Its libraries do not need the jpeg/zlib rename: the codec
# build links the NDK stubs only (libz/libm/liblog/libdl), never libjpeg.so.8.
# `libfotufilm_jni.so` is this tree's bridge, built by build-fotu.sh.
for f in libfotufilmhost.so libfotufilmcodecs.so libfotufilm_jni.so; do
  if [ -f "app/build/native/$f" ]; then
    cp "app/build/native/$f" "$DST"/
  elif [ -f "app/build/native/fotufilm/$f" ]; then
    cp "app/build/native/fotufilm/$f" "$DST"/
  else
    echo "  $f: MISSING (run app/build/build-fotu.sh)" >&2
    exit 1
  fi
done

# The first-launch unpacker for assets/pack-*.lz.  Built by build-pack.sh and
# linked against libc only: it must not need another library to load.
if [ -f app/build/native/libspkpack.so ]; then
  cp app/build/native/libspkpack.so "$DST"/
else
  echo "  libspkpack.so: MISSING (run app/build/build-pack.sh)" >&2
  exit 1
fi

# The in-app delta synthesizer (HDiffPatch patch side). Built by
# build-hdiff.sh; links zlib from the platform, like every other stub.
if [ -f app/build/native/libspkpatch.so ]; then
  cp app/build/native/libspkpatch.so "$DST"/
else
  echo "  libspkpatch.so: MISSING (run app/build/build-hdiff.sh)" >&2
  exit 1
fi

# Rewrite the historical vendor dependency strings without shifting offsets.
python3 - "$DST" <<'PY'
import sys, pathlib

dst = pathlib.Path(sys.argv[1])
subs = {b'libjpeg.so.8': b'libjpeg_8.so',
        b'libz.so.1':    b'libz_1.so'}
for old, new in subs.items():
    assert len(old) == len(new), (old, len(old), len(new))

# Every object that names them: the two libraries' own SONAME, and the
# DT_NEEDED of everything that links against them.
for name in ('libjpeg_8.so',
             'libraw.so', 'libraw_r.so', 'libspektrafilm_engine.so'):
    p = dst / name
    d = p.read_bytes()
    size = len(d)
    hits = 0
    for old, new in subs.items():
        hits += d.count(old)
        d = d.replace(old, new)
    assert len(d) == size, 'a rewrite changed the file size'
    p.write_bytes(d)
    print('  %-26s %d rewrite(s)' % (name, hits))
PY

# Every staged object ships stripped. The NDK sysroot's libc++_shared.so
# arrives with full DWARF -- 9.2 MB of file for 1.2 MB of code -- and our own
# objects still carry .symtab. Neither is loadable state: the crash handler
# resolves frames through .dynsym, which strip keeps. This is 1.9 MiB of the
# package for nothing.
for f in "$DST"/*.so; do strip --strip-all "$f"; done

python3 app/build/clear-runpath.py "$DST"/*.so
python3 app/build/check-libs.py "$DST"

echo '--- staged ---'
ls -l "$DST"
