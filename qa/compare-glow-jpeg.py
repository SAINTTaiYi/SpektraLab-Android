# SPDX-License-Identifier: GPL-3.0-or-later
"""Compare the entire JPEG, allowing only generated metadata clocks."""
import pathlib,re,sys,hashlib

def image(path):
    data=bytearray(pathlib.Path(path).read_bytes()); assert data[:2]==b'\xff\xd8'
    at=2
    while at<len(data):
        m=data[at:at+2]; assert m[0]==255; n=int.from_bytes(data[at+2:at+4],'big')
        if m in (b'\xff\xda',b'\xff\xd9'):break
        lo,hi=at+4,at+2+n
        if m==b'\xff\xe1' and data[lo:lo+6]==b'Exif\0\0':
            for match in re.finditer(rb'\b20\d\d:\d\d:\d\d \d\d:\d\d:\d\d\b', data[lo+6:hi]):
                a,b=lo+6+match.start(),lo+6+match.end(); data[a:b]=b'_'*(b-a)
        elif m==b'\xff\xe2' and data[lo:lo+13]==b'ICC_PROFILE\0\1':
            data[lo+14+24:lo+14+36]=bytes(12)  # ICC profile creation timestamp
        assert n>=2 and hi<=len(data); at=hi
    return data

values=[image(x) for x in sys.argv[1:]]
for i,v in enumerate(values):
    print(hashlib.sha256(v).hexdigest(),sys.argv[i+1])
    assert v==values[0], 'image bytes differ outside generated Exif/ICC clock'
