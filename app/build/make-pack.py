#!/usr/bin/env python3
"""Builds assets/pack-{core,fotu}.lz -- two LZMA streams for the big trees.

Why this exists
---------------
The APK's zip deflates every entry on its own.  Deflate's window is 32 KiB, so
when 462 `cfg/<stock>/<medium>/config.f32` files share 99% of their 74 KiB of
floats, the packer cannot see it: those files cost 5.34 MiB compressed.  LZMA
over the same bytes, one stream, costs 0.41 MiB.  The same holds for the 130
measured film profiles (4.44 MiB -> ~1.3 MiB).  Together ~10 MiB of the
download, for identical bytes on disk.

Two streams, not one
--------------------
`core` is what the engine needs before it can be created, so it is unpacked on
the launch thread; `fotu` is the second engine's 40 MB of skeletons, already
unpacked on a background thread today.  Splitting keeps the launch thread's
share at what it copies now (30 MB).  Measured: core 10.10 MiB + fotu 2.25 MiB
= 12.35 MiB, i.e. the split costs nothing -- the two trees share no bytes.

What is *not* in either
-----------------------
* `fonts/` and `i18n/`: the launch plate and the first UI frame need them
  before the unpacker can finish, so they stay ordinary assets.
* `resources/vulkan/`: keeping the 772 KiB of SPIR-V in the APK is what lets
  `check-apk-assets.py` keep proving the shader registry matches the tree.
  It is mirrored next to the unpacked tree (~40 ms).
* `resources/DI/`: dropped from the package entirely (see build-apk.sh).
* `stock_catalog.json` and `fotufilm/catalog.txt`: also kept as ordinary
  assets, because `buildUi` reads them before the unpacker can run.  They are
  40 KB together and are in the packs too, where native code reads them.
"""
import hashlib
import os
import struct
import subprocess
import sys
import zlib

ROOT = os.path.expanduser("~/SpektraLab-apk")
ASSETS = os.path.join(ROOT, "app/src/main/assets")
TMP = os.path.join(ROOT, "app/build/pack.payload")

PACKS = {
    "core": {
        # `licenses/` stays in the APK: it is the GPL/Apache/CC notice bundle,
        # and keeping it a plain file is worth 0.35 MiB.
        "trees": ["resources", "frames", "lensfun"],
        "skip_prefix": ("resources/vulkan/", "resources/DI/"),
        "skip_name": ("assets.id",),
    },
    "fotu": {
        "trees": ["fotufilm"],
        "skip_prefix": (),
        "skip_name": ("assets.id",),
    },
}


def collect(spec):
    out = []
    for tree in spec["trees"]:
        base = os.path.join(ASSETS, tree)
        if not os.path.isdir(base):
            print("  missing tree: " + tree, file=sys.stderr)
            continue
        for dp, dns, fns in os.walk(base):
            dns.sort()
            for fn in sorted(fns):
                full = os.path.join(dp, fn)
                rel = os.path.relpath(full, ASSETS).replace(os.sep, "/")
                if any(rel.startswith(p) for p in spec["skip_prefix"]):
                    continue
                if fn in spec["skip_name"]:
                    continue
                out.append((rel, full))
    out.sort(key=lambda x: x[0])
    return out


def build(name, spec):
    files = collect(spec)
    total = sum(os.path.getsize(f) for _, f in files)
    print("[%s] %d files, %.2f MiB raw" % (name, len(files), total / 1048576))

    with open(TMP, "wb") as w:
        w.write(b"SPKPACK1")
        w.write(struct.pack("<II", 1, len(files)))
        for rel, full in files:
            b = rel.encode("utf-8")
            assert len(b) < 65535
            w.write(struct.pack("<H", len(b)))
            w.write(b)
            w.write(struct.pack("<QI", os.path.getsize(full),
                                zlib.crc32(open(full, "rb").read())))
        for rel, full in files:
            with open(full, "rb") as r:
                while True:
                    chunk = r.read(1 << 20)
                    if not chunk:
                        break
                    w.write(chunk)

    payload = open(TMP, "rb").read()
    digest = hashlib.sha256(payload).hexdigest()[:16]
    lz = os.path.join(ASSETS, "pack-%s.lz" % name)
    with open(lz, "wb") as w:
        subprocess.run(["xz", "--format=lzma", "-9e", "-c"], input=payload,
                       stdout=w, check=True)
    with open(os.path.join(ASSETS, "pack-%s.id" % name), "w") as w:
        w.write(digest)
    os.unlink(TMP)
    print("[%s] %s: %.2f MiB  id=%s" % (name, os.path.basename(lz),
                                        os.path.getsize(lz) / 1048576, digest))


def main():
    for name in ("core", "fotu"):
        build(name, PACKS[name])
    return 0


if __name__ == "__main__":
    sys.exit(main())
