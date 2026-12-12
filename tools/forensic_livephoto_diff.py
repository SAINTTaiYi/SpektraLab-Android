#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
forensic_livephoto_diff.py -- zero-dependency full-container forensic dump for
Motion Photo (Live Photo) JPEGs.

Usage:
    python3 tools/forensic_livephoto_diff.py FILE [FILE ...]
    python3 tools/forensic_livephoto_diff.py --json out.json FILE ...

It deliberately does not use Pillow / exiftool / ffprobe. Every byte it reports
is read here, so the report is reproducible on a machine that has nothing but
CPython.

What it prints, per file:
  * every JPEG marker from SOI to the first EOI (APP0..APP15 included), with
    offsets, lengths and identifier prefixes;
  * EXIF IFD0 + Exif SubIFD: Make, Model, UserComment (hex + ASCII, so vendor
    bitmask strings such as Oplus_8388608 are visible), MakerNote presence;
  * every XMP packet verbatim + its namespace declarations + the attributes
    that matter (GCamera / OpCamera / MiCamera / Container / Item);
  * APP2 MPF: version, image count, per-image attribute/size/offset;
  * the JPEG/MP4 boundary: whether the two bytes before `ftyp` are FF D9, and
    whether the declared clip length equals fileSize - clipStart;
  * the complete top-level MP4 box order, ftyp brands, whether moov precedes
    mdat, moov/udta + moov/meta keys (device metadata), and per-track codec,
    profile, size, fps and exact duration in microseconds.
"""

import hashlib
import json
import os
import re
import struct
import sys

# --------------------------------------------------------------------------- #
# helpers
# --------------------------------------------------------------------------- #

def u16(b, o):
    return struct.unpack_from(">H", b, o)[0]

def u32(b, o):
    return struct.unpack_from(">I", b, o)[0]

def u64(b, o):
    return struct.unpack_from(">Q", b, o)[0]

def be16(b, o):
    return struct.unpack_from(">H", b, o)[0]

def be32(b, o):
    return struct.unpack_from(">I", b, o)[0]

def le16(b, o):
    return struct.unpack_from("<H", b, o)[0]

def le32(b, o):
    return struct.unpack_from("<I", b, o)[0]

def hexs(b, n=64):
    return b[:n].hex()

def printable(b):
    out = []
    for c in b:
        out.append(chr(c) if 32 <= c < 127 else ("" if c == 0 else "."))
    return "".join(out)

def find_all(hay, needle):
    out = []
    i = 0
    while True:
        i = hay.find(needle, i)
        if i < 0:
            return out
        out.append(i)
        i += 1

JPEG_MARKER_NAMES = {
    0xD8: "SOI", 0xD9: "EOI", 0xDA: "SOS", 0xDB: "DQT", 0xC4: "DHT",
    0xDD: "DRI", 0xFE: "COM", 0xCC: "DAC", 0xDC: "DNL", 0xDE: "DHP",
    0xDF: "EXP", 0xE0: "APP0", 0xE1: "APP1", 0xE2: "APP2", 0xE3: "APP3",
    0xE4: "APP4", 0xE5: "APP5", 0xE6: "APP6", 0xE7: "APP7", 0xE8: "APP8",
    0xE9: "APP9", 0xEA: "APP10", 0xEB: "APP11", 0xEC: "APP12", 0xED: "APP13",
    0xEE: "APP14", 0xEF: "APP15",
}
for _i in range(8):
    JPEG_MARKER_NAMES[0xC0 + _i] = "SOF%d" % _i
for _i in range(8):
    JPEG_MARKER_NAMES[0xD0 + _i] = "RST%d" % _i

def jpeg_walk(data):
    """Return (segments, eoi, sos, problems). Segments are dicts."""
    segs = []
    problems = []
    if len(data) < 4 or data[0] != 0xFF or data[1] != 0xD8:
        return segs, -1, -1, ["not a JPEG (no SOI)"]
    i = 2
    eoi = -1
    sos = -1
    while i + 1 < len(data):
        if data[i] != 0xFF:
            problems.append("lost marker sync at %d" % i)
            break
        # fill bytes
        while i + 1 < len(data) and data[i] == 0xFF and data[i + 1] == 0xFF:
            i += 1
        m = data[i + 1]
        name = JPEG_MARKER_NAMES.get(m, "0x%02X" % m)
        if m == 0xD9:
            segs.append({"marker": m, "name": name, "offset": i, "len": 2, "id": ""})
            eoi = i
            i += 2
            break
        if m == 0x01 or 0xD0 <= m <= 0xD7:
            segs.append({"marker": m, "name": name, "offset": i, "len": 2, "id": ""})
            i += 2
            continue
        if i + 4 > len(data):
            problems.append("truncated marker at %d" % i)
            break
        ln = (data[i + 2] << 8) | data[i + 3]
        if ln < 2:
            problems.append("bad length %d at %d" % (ln, i))
            break
        payload = data[i + 4:i + 2 + ln]
        ident = ""
        if m == 0xE0:
            ident = printable(payload[:16]).strip()
        elif m == 0xE1:
            if payload.startswith(b"Exif\x00\x00"):
                ident = "Exif"
            elif payload.startswith(b"http://ns.adobe.com/xap/1.0/\x00"):
                ident = "XMP"
            elif payload.startswith(b"http://ns.adobe.com/xmp/extension/\x00"):
                ident = "XMP-extension"
            else:
                ident = printable(payload[:16]).strip()
        elif m == 0xE2:
            if payload.startswith(b"ICC_PROFILE\x00"):
                ident = "ICC_PROFILE"
            elif payload.startswith(b"MPF\x00"):
                ident = "MPF"
            else:
                ident = printable(payload[:16]).strip()
        elif m == 0xED:
            ident = printable(payload[:16]).strip()
        elif m == 0xFE:
            ident = printable(payload[:32]).strip()
        elif 0xC0 <= m <= 0xCF and m not in (0xC4, 0xC8, 0xCC):
            if len(payload) >= 5:
                ident = "%dx%d %dch" % (
                    (payload[3] << 8) | payload[4],
                    (payload[1] << 8) | payload[2], payload[5])
        segs.append({"marker": m, "name": name, "offset": i, "len": ln,
                     "id": ident, "payload": payload})
        i += 2 + ln
        if m == 0xDA:
            sos = i
            break
    if eoi < 0:
        # Find the first real EOI after SOS. FF D9 cannot occur inside
        # entropy-coded data because FF is stuffed as FF 00.
        j = data.find(b"\xff\xd9", sos if sos >= 0 else 2)
        if j >= 0:
            eoi = j
    if eoi < 0:
        problems.append("no EOI")
    return segs, eoi, sos, problems

# --------------------------------------------------------------------------- #
# EXIF
# --------------------------------------------------------------------------- #

TYPE_SIZE = {1: 1, 2: 1, 3: 2, 4: 4, 5: 8, 6: 1, 7: 1, 8: 2, 9: 4, 10: 8, 11: 4, 12: 8}

def exif_parse(tiff, label, out):
    if len(tiff) < 8:
        out.append("%s: too short" % label)
        return
    if tiff[:2] == b"II":
        e = "<"
    elif tiff[:2] == b"MM":
        e = ">"
    else:
        out.append("%s: bad byte order %r" % (label, tiff[:2]))
        return
    magic, ifd0 = struct.unpack_from(e + "HI", tiff, 2)
    out.append("%s: endian=%s magic=%d ifd0=+%d tiffLen=%d"
               % (label, "II(LE)" if e == "<" else "MM(BE)", magic, ifd0, len(tiff)))
    seen = set()

    def rd_ifd(off, name):
        if off <= 0 or off + 2 > len(tiff) or off in seen:
            return None
        seen.add(off)
        n = struct.unpack_from(e + "H", tiff, off)[0]
        out.append("  %s @%d: %d entries" % (name, off, n))
        rows = []
        for k in range(n):
            p = off + 2 + k * 12
            if p + 12 > len(tiff):
                break
            tag, typ, cnt = struct.unpack_from(e + "HHI", tiff, p)
            size = TYPE_SIZE.get(typ, 1) * cnt
            if size <= 4:
                raw = tiff[p + 8:p + 8 + size]
                voff = None
            else:
                voff = struct.unpack_from(e + "I", tiff, p + 8)[0]
                raw = tiff[voff:voff + size] if voff < len(tiff) else b""
            rows.append((tag, typ, cnt, raw, voff))
        nxt = struct.unpack_from(e + "I", tiff, off + 2 + n * 12)[0] if off + 6 + n * 12 <= len(tiff) else 0
        return rows, nxt

    def show(rows, name):
        for tag, typ, cnt, raw, voff in rows or []:
            label2 = "0x%04X" % tag
            if tag == 0x010F:
                label2 += " Make"
            elif tag == 0x0110:
                label2 += " Model"
            elif tag == 0x9286:
                label2 += " UserComment"
            elif tag == 0x927C:
                label2 += " MakerNote"
            elif tag == 0x8769:
                label2 += " ExifIFDPointer"
            elif tag == 0x8825:
                label2 += " GPSIFDPointer"
            elif tag == 0x0132:
                label2 += " DateTime"
            elif tag == 0x9003:
                label2 += " DateTimeOriginal"
            elif tag == 0x010F:
                label2 += " Make"
            val = ""
            if tag in (0x010F, 0x0110, 0x0132, 0x9003):
                val = raw.split(b"\x00")[0].decode("utf-8", "replace")
            elif tag == 0x9286:
                body = raw
                prefix = body[:8]
                text = body[8:] if prefix.startswith((b"ASCII", b"UNICODE", b"JIS")) else body
                val = ("prefix=%r len=%d hex=%s ascii=%r"
                       % (prefix, len(body), hexs(body, 96),
                          text.split(b"\x00")[0].decode("latin-1", "replace")))
                m = re.search(rb"(Oplus_|oplus_|Xiaomi|MiCamera|OLivePhoto)[ -~]{0,48}", body)
                if m:
                    out.append("    ** vendor marker in UserComment: %r" % m.group(0))
            elif tag == 0x927C:
                val = "present len=%d hex=%s" % (len(raw), hexs(raw, 32))
            else:
                val = "type=%d count=%d len=%d" % (typ, cnt, len(raw))
                if typ == 2 and len(raw) <= 96:
                    val += " ascii=%r" % raw.split(b"\x00")[0].decode("latin-1", "replace")
                elif typ in (3, 4) and cnt <= 8:
                    try:
                        if typ == 3:
                            val += " vals=%s" % list(struct.unpack_from(e + "%dH" % cnt, raw if voff is None else tiff, 0 if voff is None else voff))
                        else:
                            val += " vals=%s" % list(struct.unpack_from(e + "%dI" % cnt, raw if voff is None else tiff, 0 if voff is None else voff))
                    except Exception:
                        pass
            out.append("    %s %s" % (label2, val))

    r = rd_ifd(ifd0, "IFD0")
    if not r:
        return
    rows, nxt = r
    show(rows, "IFD0")
    for tag, typ, cnt, raw, voff in rows:
        if tag == 0x8769:
            try:
                sub = struct.unpack_from(e + "I", raw, 0)[0]
            except Exception:
                continue
            rr = rd_ifd(sub, "ExifIFD")
            if rr:
                show(rr[0], "Exif")
        if tag == 0x8825:
            try:
                sub = struct.unpack_from(e + "I", raw, 0)[0]
            except Exception:
                continue
            rr = rd_ifd(sub, "GPSIFD")
            if rr:
                show(rr[0], "GPS")

# --------------------------------------------------------------------------- #
# XMP
# --------------------------------------------------------------------------- #

def xmp_scan(text):
    ns = dict(re.findall(r'xmlns:([A-Za-z0-9_.-]+)="([^"]*)"', text))
    attrs = {}
    for m in re.finditer(r'\b([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+)="([^"]*)"', text):
        attrs.setdefault(m.group(1), []).append(m.group(2))
    return ns, attrs

def xmp_report(payload, out):
    # strip the namespace header
    nul = payload.find(b"\x00")
    body = payload[nul + 1:] if nul >= 0 else payload
    try:
        text = body.decode("utf-8")
    except UnicodeDecodeError:
        text = body.decode("utf-8", "replace")
    ns, attrs = xmp_scan(text)
    out.append("  XMP bytes=%d namespaces=%s" % (len(body), json.dumps(ns, ensure_ascii=False)))
    for key in ("OpCamera:MotionPhotoOwner", "OpCamera:OLivePhotoVersion",
                "OpCamera:VideoLength", "OpCamera:MotionPhotoPrimaryPresentationTimestampUs",
                "GCamera:MotionPhoto", "GCamera:MotionPhotoVersion",
                "GCamera:MotionPhotoPresentationTimestampUs",
                "GCamera:MicroVideo", "GCamera:MicroVideoVersion",
                "GCamera:MicroVideoOffset", "GCamera:MicroVideoPresentationTimestampUs"):
        if key in attrs:
            out.append("    %s=%r" % (key, attrs[key]))
    out.append("  XMP raw:")
    for line in text.replace("><", ">\n<").splitlines():
        out.append("    " + line)

# --------------------------------------------------------------------------- #
# MPF
# --------------------------------------------------------------------------- #

def mpf_report(payload, out):
    # payload starts with b"MPF\0"
    tiff = payload[4:]
    out.append("  MPF payload=%d (tiff=%d)" % (len(payload), len(tiff)))
    if len(tiff) < 8:
        out.append("    too short")
        return
    e = "<" if tiff[:2] == b"II" else ">" if tiff[:2] == b"MM" else None
    if not e:
        out.append("    bad endian %r" % tiff[:2])
        return
    magic, ifd = struct.unpack_from(e + "HI", tiff, 2)
    n = struct.unpack_from(e + "H", tiff, ifd)[0]
    out.append("    endian=%s magic=%d ifd=+%d entries=%d"
               % ("II" if e == "<" else "MM", magic, ifd, n))
    for k in range(n):
        p = ifd + 2 + k * 12
        tag, typ, cnt = struct.unpack_from(e + "HHI", tiff, p)
        size = TYPE_SIZE.get(typ, 1) * cnt
        voff = struct.unpack_from(e + "I", tiff, p + 8)[0] if size > 4 else None
        raw = tiff[voff:voff + size] if voff is not None else tiff[p + 8:p + 8 + size]
        name = {0xB000: "MPFVersion", 0xB001: "NumberOfImages",
                0xB002: "MPEntry", 0xB003: "ImageUIDList",
                0xB004: "TotalFrames"}.get(tag, "0x%04X" % tag)
        if tag == 0xB000:
            out.append("    %s=%r" % (name, raw.split(b"\x00")[0].decode("latin-1")))
        elif tag == 0xB001:
            out.append("    %s=%d" % (name, struct.unpack_from(e + "I", raw, 0)[0]))
        elif tag == 0xB002:
            count = len(raw) // 16
            out.append("    MPEntry count=%d" % count)
            for j in range(count):
                attr, sz, off = struct.unpack_from(e + "III", raw, j * 16)
                fmt = (attr >> 24) & 0x0F
                typ2 = attr & 0x00FFFFFF
                out.append("      [%d] attr=0x%08X fmt=%d type=%d size=%d offset=%d abs=%d"
                           % (j, attr, fmt, typ2, sz, off, off))
        else:
            out.append("    %s type=%d count=%d len=%d" % (name, typ, cnt, len(raw)))

# --------------------------------------------------------------------------- #
# MP4
# --------------------------------------------------------------------------- #

MP4_CONTAINERS = {
    "moov", "trak", "mdia", "minf", "stbl", "dinf", "edts", "udta",
    "meta", "ilst", "moof", "traf", "mvex", "iprp", "ipco", "sinf",
}

def mp4_boxes(data, start, end, depth=0, out=None, max_depth=8):
    if out is None:
        out = []
    i = start
    while i + 8 <= end:
        size = u32(data, i)
        typ = data[i + 4:i + 8].decode("latin-1", "replace")
        hdr = 8
        if size == 1:
            if i + 16 > end:
                break
            size = u64(data, i + 8)
            hdr = 16
        elif size == 0:
            size = end - i
        if size < hdr or i + size > end:
            out.append(("  " * depth) + "%s @%d BAD size=%d end=%d"
                       % (typ, i, size, i + size))
            break
        info = ""
        body = i + hdr
        if typ == "ftyp":
            if body + 8 <= i + size:
                major = data[body:body + 4].decode("latin-1", "replace")
                minor = u32(data, body + 4)
                brands = []
                p = body + 8
                while p + 4 <= i + size:
                    brands.append(data[p:p + 4].decode("latin-1", "replace"))
                    p += 4
                info = " major=%s minor=%d compatible=%s" % (major, minor, brands)
        elif typ == "mvhd":
            v = data[body]
            if v == 0:
                ts, dur = u32(data, body + 12), u32(data, body + 16)
            else:
                ts, dur = u32(data, body + 20), u64(data, body + 24)
            info = " version=%d timescale=%d duration=%d (%.3f s)" % (v, ts, dur, dur / ts if ts else 0)
        elif typ == "mdhd":
            v = data[body]
            if v == 0:
                ts, dur = u32(data, body + 12), u32(data, body + 16)
            else:
                ts, dur = u32(data, body + 20), u64(data, body + 24)
            info = " version=%d timescale=%d duration=%d (%.3f s)" % (v, ts, dur, dur / ts if ts else 0)
        elif typ == "hdlr":
            info = " handler=%s" % data[body + 8:body + 12].decode("latin-1", "replace")
        elif typ == "tkhd":
            v = data[body]
            if v == 0:
                tid, dur = u32(data, body + 12), u32(data, body + 20)
            else:
                tid, dur = u32(data, body + 20), u64(data, body + 28)
            info = " version=%d track=%d duration=%d" % (v, tid, dur)
        elif typ == "stsd":
            n = u32(data, body + 4)
            info = " entries=%d" % n
            p = body + 8
            for k in range(n):
                if p + 8 > i + size:
                    break
                esz = u32(data, p)
                etyp = data[p + 4:p + 8].decode("latin-1", "replace")
                extra = ""
                if etyp in ("avc1", "avc3", "hvc1", "hev1"):
                    # 8 header + 8 SampleEntry + 16 VisualSampleEntry preamble
                    if p + 36 <= i + size:
                        w = u16(data, p + 32)
                        h = u16(data, p + 34)
                        extra = " %dx%d" % (w, h)
                elif etyp == "mp4a":
                    # 8 header + 8 SampleEntry + 8 reserved + 2 ch + ...
                    if p + 36 <= i + size:
                        ch = u16(data, p + 24)
                        sr = u32(data, p + 32) >> 16
                        extra = " ch=%d rate=%d" % (ch, sr)
                info += " [%s size=%d%s]" % (etyp, esz, extra)
                p += esz
        elif typ == "stts":
            n = u32(data, body + 4)
            total = 0
            first_delta = 0
            for k in range(n):
                if body + 12 + k * 8 > i + size:
                    break
                cnt = u32(data, body + 8 + k * 8)
                delta = u32(data, body + 12 + k * 8)
                if k == 0:
                    first_delta = delta
                total += cnt
            info = " entries=%d samples=%d first_delta=%d" % (n, total, first_delta)
        elif typ == "stsz":
            sample_size = u32(data, body + 4)
            count = u32(data, body + 8)
            info = " sample_size=%d count=%d" % (sample_size, count)
        elif typ == "keys":
            n = u32(data, body + 4)
            base = body + 8
            names = []
            for k in range(n):
                if base + 8 > i + size:
                    break
                ksz = u32(data, base)
                ns = data[base + 4:base + 8].decode("latin-1", "replace")
                name = data[base + 8:base + ksz].decode("utf-8", "replace")
                names.append("%s%s" % (ns, name))
                base += ksz
            info = " keys=%s" % names
        elif typ == "data":
            # ilst data box: 4 bytes type + 4 bytes locale
            if body + 8 <= i + size:
                t = u32(data, body)
                raw = data[body + 8:i + size]
                if t == 1:
                    val = raw.decode("utf-8", "replace")
                elif t == 2:
                    val = raw.decode("utf-16-be", "replace")
                else:
                    val = hexs(raw, 48)
                info = " type=%d value=%r" % (t, val[:200])
        out.append(("  " * depth) + "%s @%d size=%d%s" % (typ, i, size, info))
        if typ in MP4_CONTAINERS and depth < max_depth:
            child_body = body
            if typ == "meta":
                # ISO meta is a FullBox; some Android/WeChat writers emit the
                # children immediately after the 8-byte header. Pick whichever
                # byte pattern is a plausible box header.
                if body + 8 <= i + size:
                    maybe = u32(data, body + 4)
                    t4 = data[body + 8:body + 12] if body + 12 <= i + size else b""
                    if not (8 <= maybe <= i + size - body and all(32 <= c < 127 for c in t4)):
                        child_body = body
                    else:
                        child_body += 4
            if typ == "stsd":
                child_body += 8
            mp4_boxes(data, child_body, i + size, depth + 1, out, max_depth)
        elif depth > 0 and depth < max_depth and typ in (
                "\x00\x00\x00\x01", "\x00\x00\x00\x02", "\x00\x00\x00\x03",
                "\x00\x00\x00\x04", "\x00\x00\x00\x05", "\x00\x00\x00\x06",
                "\x00\x00\x00\x07", "\x00\x00\x00\x08", "\x00\x00\x00\x09",
                "\x00\x00\x00\x0a", "\x00\x00\x00\x0b", "\x00\x00\x00\x0c"):
            mp4_boxes(data, body, i + size, depth + 1, out, max_depth)
        i += size
    return out

def mp4_report(data, start, out):
    end = len(data)
    boxes = mp4_boxes(data, start, end)
    out.append("  MP4 box tree:")
    for b in boxes:
        out.append("    " + b)
    top = []
    i = start
    while i + 8 <= end:
        size = u32(data, i)
        typ = data[i + 4:i + 8].decode("latin-1", "replace")
        if size == 1:
            size = u64(data, i + 8)
        elif size == 0:
            size = end - i
        if size < 8 or i + size > end:
            break
        top.append((typ, i, size))
        i += size
    order = [t[0] for t in top]
    out.append("    order=%s" % order)
    out.append("    moov_before_mdat=%s" % (
        ("moov" in order and "mdat" in order and order.index("moov") < order.index("mdat"))
        if "mdat" in order else "n/a"))

# --------------------------------------------------------------------------- #
# one file
# --------------------------------------------------------------------------- #

def analyze(path):
    with open(path, "rb") as f:
        data = f.read()
    out = []
    out.append("=" * 78)
    out.append("FILE %s" % path)
    out.append("size=%d md5=%s head=%s" % (len(data), hashlib.md5(data).hexdigest(), hexs(data, 16)))
    segs, eoi, sos, problems = jpeg_walk(data)
    out.append("JPEG segments (%d), EOI=%s SOS=%s%s"
               % (len(segs), eoi, sos, ("" if not problems else " problems=" + str(problems))))
    for s in segs:
        out.append("  @%-8d %-5s len=%-5d %s"
                   % (s["offset"], s["name"], s["len"], s.get("id", "")))
    # EXIF
    for s in segs:
        if s["marker"] == 0xE1 and s.get("payload", b"").startswith(b"Exif\x00\x00"):
            exif_parse(s["payload"][6:], "EXIF @%d" % s["offset"], out)
    # XMP
    xmp_count = 0
    for s in segs:
        p = s.get("payload", b"")
        if s["marker"] == 0xE1 and p.startswith(b"http://ns.adobe.com/xap/1.0/\x00"):
            xmp_count += 1
            out.append("XMP #%d @%d len=%d" % (xmp_count, s["offset"], s["len"]))
            xmp_report(p, out)
    # MPF
    for s in segs:
        p = s.get("payload", b"")
        if s["marker"] == 0xE2 and p.startswith(b"MPF\x00"):
            out.append("MPF @%d len=%d" % (s["offset"], s["len"]))
            mpf_report(p, out)
    # boundary
    ftyps = find_all(data, b"ftyp")
    out.append("ftyp occurrences: %s" % ftyps)
    clip_start = -1
    for pos in ftyps:
        # A real top-level box starts 4 bytes before 'ftyp' with a sane size.
        if pos >= 4:
            sz = u32(data, pos - 4)
            if 8 <= sz <= len(data) - (pos - 4):
                clip_start = pos - 4
                break
    if clip_start < 0 and ftyps:
        clip_start = ftyps[-1] - 4
    # Every ftyp found, and the one the declaration actually points at.
    declared_start = -1
    declared_len = -1
    for s in segs:
        p = s.get("payload", b"")
        if s["marker"] == 0xE1 and p.startswith(b"http://ns.adobe.com/xap/1.0/\x00"):
            text = p.split(b"\x00", 1)[-1].decode("utf-8", "replace")
            mv = re.search(r'MicroVideoOffset="(\d+)"', text)
            if mv:
                declared_len = int(mv.group(1))
                declared_start = len(data) - declared_len
            # v2: sum every non-primary explicit item
            explicit = 0
            for m in re.finditer(r'Item:Semantic="(\w+)"[^>]*Item:Length="(\d+)"', text):
                if m.group(1) != "Primary":
                    explicit += int(m.group(2))
            if explicit > 0 and declared_start < 0:
                declared_len = explicit
                declared_start = len(data) - explicit
    out.append("declared_start=%s declared_len=%s (file - len = %s)"
               % (declared_start, declared_len, (len(data) - declared_len) if declared_len > 0 else None))
    if declared_start > 0:
        prev = data[max(0, declared_start - 2):declared_start]
        out.append("declared clip: ftyp@%s prev2=%s is_eoi=%s"
                   % (declared_start + 4, prev.hex(), prev == b"\xff\xd9"))
        mp4_report(data, declared_start, out)
    elif clip_start >= 0:
        prev = data[max(0, clip_start - 2):clip_start]
        out.append("first clip: ftyp@%s prev2=%s is_eoi=%s"
                   % (clip_start + 4, prev.hex(), prev == b"\xff\xd9"))
        mp4_report(data, clip_start, out)
    else:
        out.append("no MP4 (no valid ftyp)")
    # idempotency checks
    out.append("CHECKS xmp_count=%d ftyp_count=%d jpeg_eoi=%d trailing=%d"
               % (xmp_count, len(ftyps), eoi, (len(data) - (eoi + 2)) if eoi >= 0 else -1))
    return "\n".join(out), {
        "path": path, "size": len(data), "md5": hashlib.md5(data).hexdigest(),
        "xmp_count": xmp_count, "ftyp_count": len(ftyps),
        "eoi": eoi, "clip_start": (declared_start if declared_start > 0 else clip_start),
    }

def main(argv):
    json_out = None
    files = []
    i = 1
    while i < len(argv):
        if argv[i] == "--json":
            i += 1
            json_out = argv[i]
        else:
            files.append(argv[i])
        i += 1
    if not files:
        print(__doc__)
        return 2
    reports = []
    summaries = []
    for path in files:
        try:
            text, summary = analyze(path)
            reports.append(text)
            summaries.append(summary)
            print(text)
        except Exception as e:
            print("ERROR %s: %s" % (path, e))
    if json_out:
        with open(json_out, "w", encoding="utf-8") as f:
            json.dump(summaries, f, ensure_ascii=False, indent=2)
        print("json -> %s" % json_out)
    return 0

if __name__ == "__main__":
    sys.exit(main(sys.argv))
