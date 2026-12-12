#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""File-level assertions for the Android EXIF probe; compare bytes, not thumbnails."""
import hashlib
import json
import math
from pathlib import Path
import re
import struct
import subprocess
import sys

B, A, raw = map(Path, sys.argv[1:4])
capture = ('Make Model DateTimeOriginal ExposureTime FNumber ISO FocalLength LensMake LensModel '
           'FocalLengthIn35mmFormat ExposureCompensation SubSecTimeOriginal OffsetTimeOriginal').split()
private = ('MakerNote Artist OwnerName CameraOwnerName SerialNumber BodySerialNumber '
           'LensSerialNumber ThumbnailImage').split()
extra = ('ExifImageWidth ExifImageHeight Software Orientation ColorSpace ImageWidth ImageHeight '
         'GPSLatitude GPSLongitude GPSLatitudeRef GPSLongitudeRef ProfileDescription '
         'UniqueCameraModel ColorMatrix1 AsShotNeutral DNGVersion').split()


def m(file):
    return json.loads(subprocess.check_output(['exiftool', '-j', '-n', *['-'+k for k in capture+extra+private], file]))[0]


def tiff(path):
    b = path.read_bytes()
    assert b[:4] == b'II*\0', path
    at = struct.unpack_from('<I', b, 4)[0]
    entries = {}
    for i in range(struct.unpack_from('<H', b, at)[0]):
        p = at+2+12*i
        tag, typ, n, value = struct.unpack_from('<HHII', b, p)
        unit = {1:1, 2:1, 3:2, 4:4, 5:8, 7:1, 10:8}[typ]
        v = b[p+8:p+8+n*unit] if n*unit<=4 else b[value:value+n*unit]
        assert len(v)==n*unit, (path, tag, n, value)
        entries[tag] = (typ, n, v)
    offs = struct.unpack('<'+'I'*entries[273][1], entries[273][2])
    raw_counts = entries[279]
    sizes = struct.unpack('<'+{3:'H',4:'I'}[raw_counts[0]]*raw_counts[1], raw_counts[2])
    assert len(offs) == len(sizes) and all(z+s <= len(b) for z,s in zip(offs,sizes)), path
    return entries, hashlib.sha256(b''.join(b[z:z+s] for z,s in zip(offs,sizes))).hexdigest()


def jpg(path):
    b = path.read_bytes(); assert b[:2]==b'\xff\xd8', path
    out = bytearray(b[:2]); p=2; exifs=0; mpf=None
    while p+4<len(b):
        assert b[p]==255, (path,p)
        tag=b[p+1]
        if tag==0xda:
            end = b.index(b'\xff\xd9',p)+2
            out += b[p:end]; break
        ln = struct.unpack_from('>H',b,p+2)[0]; assert ln>=2 and p+2+ln<=len(b),path
        body=b[p+4:p+2+ln]
        if tag==0xe1 and body.startswith(b'Exif\0\0'):
            exifs+=1
        elif tag==0xe2 and body.startswith(b'MPF\0'):
            assert mpf is None, path
            mpf=(p+8,body[4:])
        else:
            segment=bytearray(b[p:p+2+ln])
            if tag==0xe2 and body.startswith(b'ICC_PROFILE\0\1\1'):
                segment[42:54]=bytes(12)       # profile generation clock, ICC header bytes 24..35
            if tag==0xe1 and b'Item:Semantic="Primary"' in body:
                # XMP's primary length changes with EXIF. The gain offset below
                # is checked independently against the actual primary and file.
                segment=re.sub(rb'(Item:Semantic="Primary"[^>]{0,120}?Item:Length=")[0-9]+', rb'\g<1>0000000000',segment)
            out+=segment
        p+=2+ln
    else:
        raise AssertionError(('no SOS',path))
    return out, exifs, mpf, end


def same(got, expected, path, fields=capture):
    for k in fields:
        if k not in expected: continue
        if isinstance(expected[k], (int,float)) and not isinstance(expected[k], bool):
            assert isinstance(got.get(k), (int,float)) and math.isclose(expected[k], got[k], abs_tol=1e-9), (path,k,expected[k],got.get(k))
        else:
            assert got.get(k)==expected[k], (path,k,expected[k],got.get(k))


def exposure_file(path, expected, gps=False):
    got=m(path); same(got, expected, path)
    assert all(k not in got for k in private), (path,[k for k in private if k in got])
    assert got['Software']=='SpektraLab Android' and got['Orientation']==1, path
    assert got['ExifImageWidth']==got['ImageWidth'] and got['ExifImageHeight']==got['ImageHeight'], (path,got)
    if gps:
        same(got, {'GPSLatitude':-12.25,'GPSLongitude':34.5,'GPSLatitudeRef':'S','GPSLongitudeRef':'E'}, path,
             ['GPSLatitude','GPSLongitude','GPSLatitudeRef','GPSLongitudeRef'])
    else:
        assert 'GPSLatitude' not in got and 'GPSLongitude' not in got,path
    if path.suffix=='.jpg': assert jpg(path)[1] == 1, path
    return got


ref=m(raw); src=m(A/'source.jpg')
assert all(k in ref and k in src for k in capture), (ref.keys(),src.keys())
for name in ('spk-raw.jpg','fotu-raw.jpg'):
    assert all(k not in m(B/name) for k in ('Make','Model','DateTimeOriginal','ISO','LensModel')), name
    got=exposure_file(A/name,ref)
    assert jpg(A/name)[0]==jpg(B/name)[0],name
    print(f"PASS 914 missing capture -> {name} {got['ImageWidth']}x{got['ImageHeight']}, 13/13 capture fields, exact JPEG image/ICC (except clock)")

for name in ('spk-jpeg.jpg','fotu-jpeg.jpg','spk-hdr.jpg','fotu-hdr.jpg','live.jpg','bitmap.jpg'):
    path=A/name; got=exposure_file(path,src,gps=name in ('fotu-jpeg.jpg','fotu-hdr.jpg','live.jpg','bitmap.jpg'))
    if name in ('spk-jpeg.jpg','fotu-jpeg.jpg','spk-hdr.jpg'):
        assert jpg(path)[0]==jpg(B/name)[0], name
    if name.endswith('-hdr.jpg'):
        _,_,mpf,end = jpg(path)
        assert mpf is not None and path.read_bytes()[end:end+2]==b'\xff\xd8',name
        gain=subprocess.check_output(['exiftool','-b','-MPImage2',path]); assert len(gain)>100 and gain[:2]==b'\xff\xd8',name
        assert path.read_bytes()[end:]==gain, (name,len(gain))
        lengths=json.loads(subprocess.check_output(['exiftool','-j','-DirectoryItemLength',path]))[0]['DirectoryItemLength']
        assert list(map(int,lengths)) == [end,len(gain)], (name,lengths,end,len(gain))
        if name == 'fotu-hdr.jpg':
            plain, _, _, _ = jpg(A/'fotu-jpeg.jpg')
            assert jpg(path)[0].endswith(plain[plain.index(b'\xff\xda'):]), (name,'primary JPEG scan changed')
        if (B/name).is_file(): assert gain==subprocess.check_output(['exiftool','-b','-MPImage2',B/name]),name
    if name=='live.jpg':
        assert path.read_bytes().endswith((A/'clip.mp4').read_bytes()),name
        assert b'oplus_8388608' in path.read_bytes(),name
    print(f"PASS {name} {got['ImageWidth']}x{got['ImageHeight']}, source EXIF, output orientation/size")

layout=(256,257,258,259,262,273,274,277,278,279,284,317,339,34675,50706,50707,50708,50714,50717,50718,50719,50720,50721,50728,50778,50829)
for name in ('spk-tiff.tif','spk-tifflin.tif','spk-dng.dng','fotu-tiff.tif'):
    x,h0=tiff(B/name); y,h1=tiff(A/name)
    # The 914 Fotu EXIF slot was at the front. Removing that slot moves
    # the start of the strip, but does not change its bytes or color profile.
    nonlayout = (273,274) if name.startswith('fotu') else (274,)
    assert h0==h1 and all(x.get(tag)==y.get(tag) for tag in layout if tag not in nonlayout),name
    got=exposure_file(A/name,src,gps=name=='spk-tiff.tif')
    assert 0x8769 in y and 0x9003 not in y and 0x829a not in y, (name,'capture in Exif sub-IFD')
    print(f"PASS {name} {got['ImageWidth']}x{got['ImageHeight']}, exact compressed strips, ICC/DNG geometry unchanged")

for name in ('other-worker.jpg','blank-source.jpg'):
    got=m(A/name)
    assert all(k not in got for k in capture+private+['GPSLatitude','GPSLongitude']), (name,got)
    assert got['Orientation']==1 and got['ExifImageWidth']==160 and got['ExifImageHeight']==120, name
    print(f'PASS {name} no inherited capture or position')
