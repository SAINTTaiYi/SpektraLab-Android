#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Independent mutations of the finished QA exports and one highly compressible big DNG."""
from pathlib import Path
import struct
import sys
import zlib

real, out = map(Path, sys.argv[1:3])
out.mkdir()

def fields(b):
    assert b[:4] == b'II*\0'
    at = struct.unpack_from('<I', b, 4)[0]
    n = struct.unpack_from('<H', b, at)[0]
    return {struct.unpack_from('<H', b, p)[0]: p for p in range(at + 2, at + 2 + 12*n, 12)}

def value(b, pos):
    return struct.unpack_from('<I', b, pos)[0]

for name in ('spk-tiff.tif', 'spk-tifflin.tif', 'spk-dng.dng', 'fotu-tiff.tif'):
    b = (real/name).read_bytes()
    f = fields(b)
    n = value(b, f[273]+4)
    assert n == value(b, f[279]+4)
    offsets_at, counts_at = [value(b, f[t]+8) if n > 1 else f[t]+8 for t in (273,279)]
    offsets, counts = [struct.unpack_from(f'<{n}I', b, g) for g in (offsets_at, counts_at)]
    dims = [value(b, f[t]+8) for t in (256,257)]; assert dims == [640,960],dims
    c = struct.unpack_from('<H',b,f[259]+8)[0]
    if c==8:
        assert sum(len(zlib.decompress(b[o:o+l])) for o,l in zip(offsets,counts)) == 640*960*6
    else:
        assert c==1 and n==1 and counts[0]==640*960*6
    if name=='spk-dng.dng': (out/'partial-root.dng').write_bytes(b[:-12])
    elif name=='spk-tiff.tif':
        a=bytearray(b); a[offsets[-1]+counts[-1]-1] ^= 1; (out/'bad-crc.tif').write_bytes(a)
        a=bytearray(b); struct.pack_into('<I',a,counts_at+4*(n-1),counts[-1]-2); (out/'truncated-stream.tif').write_bytes(a)
        a=bytearray(b); struct.pack_into('<I',a,offsets_at+4*(n-1),offsets[-2]); (out/'wrong-strip.tif').write_bytes(a)
    elif name=='fotu-tiff.tif':
        a=bytearray(b); struct.pack_into('<I',a,counts_at,counts[0]-6); (out/'raw-short.tif').write_bytes(a)

# Exercise checking 1.2 GB of expanded samples without a full-frame array or a
# 1.2 GB on-disk fixture. This does NOT exercise the export render itself.
w,h,rows=12288,16384,64
n=h//rows
assert h%rows==0
packed=zlib.compress(bytes(w*rows*6),6)
entries={256:(4,1,w),257:(4,1,h),258:(3,3,0),259:(3,1,8),262:(3,1,34892),273:(4,n,0),277:(3,1,3),278:(4,1,rows),279:(4,n,0),284:(3,1,1),317:(3,1,2),50706:(1,4,0x0401)}
vals=8+6+12*len(entries)
entries[258]=(3,3,vals)
entries[273]=(4,n,vals+6)
entries[279]=(4,n,vals+6+n*4)
start=vals+6+n*8
with (out/'200mp-structure.dng').open('xb') as f:
    f.write(b'II*\0'+struct.pack('<IH',8,len(entries)))
    for t,(fmt,size,v) in sorted(entries.items()): f.write(struct.pack('<HHII',t,fmt,size,v))
    f.write(struct.pack('<I3H',0,16,16,16)); assert f.tell()==vals+6
    f.write(struct.pack(f'<{n}I',*(start+i*len(packed) for i in range(n))))
    f.write(struct.pack(f'<{n}I',*([len(packed)]*n))); assert f.tell()==start
    for i in range(n): f.write(packed)
print('Independent fixtures verified: current writer TIFF/DNG strips, negative cases, and synthetic 12288x16384')
