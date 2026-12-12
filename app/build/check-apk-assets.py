#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Check packaged Vulkan modules against the engine's actual runtime registry."""
from pathlib import Path
import re
import struct
import sys
import zipfile


def kernels(engine):
    source=(engine/'src/gpu/vulkan_gpu.cpp').read_text()
    block=source.split('constexpr KernelSpec kKernels[] = {',1)[1].split('};',1)[0]
    names=set(re.findall(r'\{\s*"(spk_[A-Za-z0-9_]+)"',block))
    if not names: raise ValueError('runtime Vulkan kernel registry was empty/unreadable')
    return names


def check_archive(path, engine):
    want=kernels(engine)
    with zipfile.ZipFile(path) as archive:
        have={Path(n).stem:n for n in archive.namelist()
              if n.startswith('assets/resources/vulkan/') and n.endswith('.spv')}
        missing=want-have.keys(); stale=have.keys()-want
        if missing or stale:
            raise ValueError(f'missing runtime shaders={sorted(missing)}; unreferenced shaders={sorted(stale)}')
        for name in sorted(want):
            data=archive.read(have[name])
            if len(data)<20 or len(data)%4 or struct.unpack_from('<I',data)[0]!=0x07230203:
                raise ValueError(f'{have[name]} is not a valid SPIR-V module')
    print(f'apk-assets: {len(want)} runtime SPIR-V modules present, valid, no stale/extra modules')


def check_tree(path, engine):
    want=kernels(engine)
    files=list(path.glob('*.spv'))
    have={p.stem:p for p in files}
    if want-have.keys() or have.keys()-want:
        raise ValueError(f'missing runtime shaders={sorted(want-have.keys())}; unreferenced shaders={sorted(have.keys()-want)}')
    for name,p in have.items():
        data=p.read_bytes()
        if len(data)<20 or len(data)%4 or struct.unpack_from('<I',data)[0]!=0x07230203:
            raise ValueError(f'{p.name} is not a valid SPIR-V module')
    print(f'assets: {len(want)} runtime SPIR-V modules present, valid, no stale/extra modules')


if __name__=='__main__':
    target=Path(sys.argv[1]); engine=Path(sys.argv[2]) if len(sys.argv)>2 else Path.home()/'SpektraLab-android-adreno/engine'
    try:
        if target.is_file(): check_archive(target,engine)
        else: check_tree(target,engine)
    except (OSError, IndexError, ValueError, zipfile.BadZipFile) as e:
        sys.exit('check-apk-assets failed: '+str(e))
