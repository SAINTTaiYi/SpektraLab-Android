#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Check actual arm64 ELF loads and strong imports against the minSdk NDK stubs.

Accepts a staging directory or a finished APK. Weak imports may legally resolve
as null. This cannot prove the caller handles that case, or replace a device run.
"""
import argparse
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

PLATFORM = set('libc.so libm.so libdl.so liblog.so libandroid.so libjnigraphics.so '
               'libvulkan.so libEGL.so libGLESv3.so libGLESv2.so libz.so libstdc++.so'.split())
ROOTS = {'libspektrafilm_engine.so', 'libfotufilmhost.so', 'libfotufilm_jni.so', 'libfotufilmcodecs.so'}


def run(*args):
    return subprocess.check_output(args, text=True, env={**os.environ, 'LC_ALL': 'C'})


def symbols(path):
    exports, strong = set(), set()
    for line in run('readelf', '-W', '--dyn-syms', path).splitlines():
        f = line.split()
        if len(f) < 8 or f[4] not in ('GLOBAL', 'WEAK', 'UNIQUE'):
            continue
        if f[6] == 'UND':
            if f[4] != 'WEAK': strong.add(f[7])
        elif f[5] in ('DEFAULT', 'PROTECTED'):
            sym = f[7]
            exports.add(sym.replace('@@', '@'))
            if '@@' in sym: exports.add(sym.split('@@')[0])
    return exports, strong


def segments(path):
    b = path.read_bytes()
    if b[:6] != b'\x7fELF\x02\x01' or struct.unpack_from('<HH', b, 16) != (3, 183):
        raise ValueError(f'{path.name}: expected arm64 shared ELF')
    off, = struct.unpack_from('<Q', b, 32)
    ent, num = struct.unpack_from('<HH', b, 54)
    loads = 0
    for i in range(num):
        typ, _, offset, addr, _, size, _, align = struct.unpack_from('<IIQQQQQQ', b, off+i*ent)
        if typ != 1: continue
        loads += 1
        if offset+size > len(b) or align < 16384 or align & (align-1) or (addr-offset) % align:
            raise ValueError(f'{path.name}: PT_LOAD offset={offset:#x}, vaddr={addr:#x}, p_align={align:#x}; needs >=16 KiB and congruent offsets')
    if not loads: raise ValueError(f'{path.name}: no PT_LOAD segments')


def audit(directory, stubs):
    libs = {p.name:p for p in sorted(directory.glob('*.so'))}
    errors = ['missing JNI root: '+n for n in sorted(ROOTS - libs.keys())]
    deps, tables = {}, {}
    for name, p in libs.items():
        try: segments(p)
        except (ValueError, struct.error) as e: errors.append(str(e))
        dyn = run('readelf', '-dW', p)
        deps[name] = re.findall(r'\(NEEDED\).*?\[([^]]+)\]', dyn)
        names = re.findall(r'\(SONAME\).*?\[([^]]+)\]', dyn)
        if names and names != [name]: errors.append(f'{name}: wrong SONAME {names}')
        if re.search(r'\((?:RUNPATH|RPATH)\).*?\[[^]]*(?:/data/data/|/home/)', dyn):
            errors.append(f'{name}: absolute build-host library path')
        tables[name] = symbols(p)
    for name in libs:
        vis, todo, seen = set(), [name], set()
        while todo:
            n = todo.pop()
            if n in seen: continue
            seen.add(n)
            if n not in tables:
                if n not in PLATFORM or not (stubs / n).is_file():
                    errors.append(f'{name}: unavailable dependency {n}'); continue
                tables[n] = symbols(stubs / n)
            vis.update(tables[n][0]); todo.extend(deps.get(n, ()))
        for sym in sorted(tables[name][1] - vis): errors.append(f'{name}: unresolved strong import {sym}')
    if errors: raise ValueError('\n'.join(dict.fromkeys(errors)))
    print(f'check-libs: {len(libs)} libraries, every DT_NEEDED resolves; arm64 LOAD >=16 KiB, API {stubs.name} strong imports resolved')


def check(args):
    if args.path.is_file():
        badging = run('aapt', 'dump', 'badging', args.path)
        m = re.search(r"^sdkVersion:'(\d+)'", badging, re.M)
        if not m: raise ValueError('APK minSdk missing')
        sdk = int(m[1]);
    else:
        manifest = Path(__file__).resolve().parents[1]/'src/main/AndroidManifest.xml'
        sdk = int(ET.parse(manifest).find('uses-sdk').attrib['{http://schemas.android.com/apk/res/android}minSdkVersion'])
    dirs = list(args.ndk.glob(f'toolchains/llvm/prebuilt/*/sysroot/usr/lib/aarch64-linux-android/{sdk}'))
    if not dirs: raise ValueError(f'NDK API {sdk} stubs not found: {args.ndk}')
    if args.path.is_dir(): return audit(args.path, dirs[0])
    with zipfile.ZipFile(args.path) as z, tempfile.TemporaryDirectory() as scratch:
        done = set()
        for info in z.infolist():
            if not info.filename.startswith('lib/') or info.is_dir(): continue
            m = re.fullmatch(r'lib/arm64-v8a/(lib[^/]+\.so)', info.filename)
            if not m or m[1] in done: raise ValueError(f'unexpected/duplicate native entry: {info.filename}')
            done.add(m[1]); (Path(scratch)/m[1]).write_bytes(z.read(info))
        audit(Path(scratch), dirs[0])


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('path', type=Path, nargs='?', default=Path('app/build/apk/lib/arm64-v8a'))
    parser.add_argument('--ndk', type=Path, default=Path(os.environ.get('ANDROID_NDK', Path.home()/'Android/Sdk/ndk/28.2.13676358')))
    try: check(parser.parse_args())
    except (OSError, ValueError, KeyError, struct.error, zipfile.BadZipFile, subprocess.CalledProcessError) as e:
        sys.exit('check-libs failed:\n'+str(e))
