#!/usr/bin/env python3
"""Distill the Lensfun database into the table the app ships.

Lensfun's data/db/*.xml is 4.8 MB of XML covering cameras, lenses, distortion,
TCA, vignetting and crop. This app needs exactly one of those: the radial
distortion of a lens at a given focal length, so that a photograph taken with a
real lens can be straightened without the user dialling it in by hand.

Output is a tab-separated text file (one row per line, `#` comments):

    V  1
    C  <maker>  <model>  <crop>
    L  <maker>  <model>  <crop>  <aspect>
    D  <model>  <focal>  <real-focal>  <t1>  <t2>  <t3>   (follows its lens)

`D.model` is 1 = poly3, 2 = poly5, 3 = ptlens -- the three models the database
actually uses (measured: 5479 ptlens, 886 poly3, 5 poly5, no acm/ideal).
`real-focal` is 0 when the entry does not carry one.

The coefficients are **Lensfun's own numbers, unmodified**. Turning them into
the engine's three coefficients happens at run time (`LensDb.java`), because
that conversion needs the photograph's own crop factor and pixel size.

Usage: python3 gen_lenses.py <lensfun repo root> <out file>
"""
import os
import sys
import xml.etree.ElementTree as ET

MODEL = {"poly3": 1, "poly5": 2, "ptlens": 3}


def num(el, path, default=None):
    v = el.findtext(path)
    if v is None or not v.strip():
        return default
    try:
        return float(v)
    except ValueError:
        return default


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    out_path = sys.argv[2] if len(sys.argv) > 2 else "lenses.txt"
    db = os.path.join(root, "data", "db")
    files = sorted(f for f in os.listdir(db) if f.endswith(".xml"))

    cams, lenses = [], []
    for f in files:
        try:
            tree = ET.parse(os.path.join(db, f))
        except ET.ParseError as e:
            print("skip %s: %s" % (f, e))
            continue
        for cam in tree.getroot().findall("camera"):
            maker = (cam.findtext("maker") or "").strip()
            model = (cam.findtext("model") or "").strip()
            crop = num(cam, "cropfactor")
            if model and crop:
                cams.append((maker, model, crop))
        for lens in tree.getroot().findall("lens"):
            maker = (lens.findtext("maker") or "").strip()
            model = (lens.findtext("model") or "").strip()
            crop = num(lens, "cropfactor")
            aspect = num(lens, "aspect-ratio", 1.5) or 1.5
            if not model or not crop:
                continue
            rows = []
            for c in lens.findall("calibration") + [lens]:
                for d in c.findall("distortion"):
                    m = MODEL.get(d.get("model", ""))
                    if m is None:
                        continue
                    try:
                        focal = float(d.get("focal"))
                    except (TypeError, ValueError):
                        continue
                    real = float(d.get("real-focal") or 0.0) or 0.0
                    t = [float(d.get(k) or 0.0) for k in ("a", "b", "c", "k1", "k2")]
                    # ptlens spells them a,b,c; poly3 k1; poly5 k1,k2.
                    if m == 3:
                        t1, t2, t3 = t[0], t[1], t[2]
                    elif m == 2:
                        t1, t2, t3 = t[3], t[4], 0.0
                    else:
                        t1, t2, t3 = t[3], 0.0, 0.0
                    rows.append((m, focal, real, t1, t2, t3))
            if rows:
                lenses.append((maker, model, crop, aspect, rows))

    with open(out_path, "w", encoding="utf-8", newline="\n") as o:
        o.write("# SpektraLab lens table -- distilled from the Lensfun database.\n")
        o.write("# Lensfun: https://lensfun.github.io/  (database CC BY-SA 3.0)\n")
        o.write("# V version, C camera, L lens, D distortion (follows its lens)\n")
        o.write("V\t1\n")
        for maker, model, crop in cams:
            o.write("C\t%s\t%s\t%.4f\n" % (maker, model, crop))
        for maker, model, crop, aspect, rows in lenses:
            o.write("L\t%s\t%s\t%.4f\t%.4f\n" % (maker, model, crop, aspect))
            for m, focal, real, t1, t2, t3 in rows:
                o.write("D\t%d\t%g\t%.4f\t%.9g\t%.9g\t%.9g\n" % (m, focal, real, t1, t2, t3))

    n_rows = sum(len(r[4]) for r in lenses)
    print("cameras %d, lenses %d, distortion rows %d -> %s (%d B)"
          % (len(cams), len(lenses), n_rows, out_path, os.path.getsize(out_path)))


if __name__ == "__main__":
    main()
