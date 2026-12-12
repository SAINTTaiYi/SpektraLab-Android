#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Remove DT_RPATH / DT_RUNPATH from packaged arm64 objects. Never rewrite .rodata/.dynstr."""
import pathlib
import struct
import sys


def clean(path):
    data = bytearray(path.read_bytes())
    if data[:6] != b'\x7fELF\x02\x01' or struct.unpack_from('<H', data, 18)[0] != 183:
        raise ValueError(f'not a little-endian arm64 ELF: {path}')
    off, = struct.unpack_from('<Q', data, 32)
    entsize, count = struct.unpack_from('<HH', data, 54)
    for i in range(count):
        typ, _, start, _, _, length, _, _ = struct.unpack_from('<IIQQQQQQ', data, off+i*entsize)
        if typ != 2:  # PT_DYNAMIC
            continue
        keep = bytearray()
        for pos in range(start, start+length, 16):
            tag, = struct.unpack_from('<q', data, pos)
            if tag == 0:
                if len(keep) == pos-start:
                    return
                data[start:pos] = keep + bytes(pos-start-len(keep))
                path.write_bytes(data)
                return
            if tag not in (15, 29):
                keep.extend(data[pos:pos+16])
        raise ValueError(f'unterminated dynamic table: {path}')
    raise ValueError(f'no dynamic table: {path}')


if __name__ == '__main__':
    for name in sys.argv[1:]:
        clean(pathlib.Path(name))
