#!/usr/bin/env python3
"""Build a 3D LUT from the engine and measure how faithful it can be.

The engine is not a pointwise transfer function: `dir_couplers` (interlayer
inhibition) is a spatial blur, so a node rendered next to different colours
reads differently from the same node rendered flat. Measured at display code
0.25: a flat patch renders 108/104/112, the same value inside a dense 3D grid
renders 79/87/109 -- a 29-code error.

Two consequences, both measured here:

1. A grid must be **padded**: every node sits at the centre of a PAD x PAD
   patch. With PAD=24 the centre matches the flat render exactly.
2. Even padded, a 3D LUT cannot represent the neighbourhood term. On a real
   photo the padded 33^3 LUT differs from the engine by mean 3.67 codes,
   p95 15, 19.8 % of pixels > 4 codes.

Sampling: uniform in the **display code** domain, mapped to scene light as
E = srgb_to_linear(code) * K (K=0.20 here). Sampling uniform in *linear* light
instead would waste 60 % of the grid on the darkest stop.

Usage:
  python3 mk_lut.py --engine <tier_dump> --res <resources> --photo <jpg> --out <dir>
"""
import argparse, json, os, subprocess
import numpy as np
from PIL import Image

N = 33
PAD = 24
K = 0.20
COLS = 189


def srgb_to_linear(c):
    c = np.asarray(c, np.float64)
    return np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4)


def build_grid(path):
    rows = (N ** 3 + COLS - 1) // COLS
    w, h = COLS * PAD, rows * PAD
    img = np.zeros((h, w, 3), np.float32)
    centres = np.zeros((N ** 3, 2), np.int32)
    for idx in range(N ** 3):
        r, g, b = idx % N, (idx // N) % N, (idx // (N * N)) % N
        e = (srgb_to_linear(np.array([r, g, b]) / (N - 1)) * K).astype(np.float32)
        cx, cy = (idx % COLS) * PAD, (idx // COLS) * PAD
        img[cy:cy + PAD, cx:cx + PAD] = e
        centres[idx] = (cy + PAD // 2, cx + PAD // 2)
    img.tofile(path)
    return w, h, centres


def read_ppm(p):
    d = open(p, "rb").read()
    parts = d.split(b"\n", 3)
    w, h = map(int, parts[1].split())
    return np.frombuffer(parts[3], np.uint8).reshape(h, w, 3)


def apply_lut(lut, rgb):
    n = lut.shape[0]
    p = np.clip(rgb, 0, 1) * (n - 1)
    i0 = np.floor(p).astype(np.int32)
    i1 = np.minimum(i0 + 1, n - 1)
    f = (p - i0).astype(np.float32)
    i0 = np.clip(i0, 0, n - 1)
    r0, g0, b0 = i0[..., 0], i0[..., 1], i0[..., 2]
    r1, g1, b1 = i1[..., 0], i1[..., 1], i1[..., 2]
    fr, fg, fb = f[..., 0:1], f[..., 1:2], f[..., 2:3]
    at = lambda r, g, b: lut[b, g, r]
    c00 = at(r0, g0, b0) * (1 - fr) + at(r1, g0, b0) * fr
    c01 = at(r0, g1, b0) * (1 - fr) + at(r1, g1, b0) * fr
    c10 = at(r0, g0, b1) * (1 - fr) + at(r1, g0, b1) * fr
    c11 = at(r0, g1, b1) * (1 - fr) + at(r1, g1, b1) * fr
    return (c00 * (1 - fg) + c01 * fg) * (1 - fb) + (c10 * (1 - fg) + c11 * fg) * fb


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", required=True, help="tier_dump built against the engine .so")
    ap.add_argument("--res", required=True, help="assets/resources")
    ap.add_argument("--photo", required=True)
    ap.add_argument("--out", default=".")
    ap.add_argument("--open", default="lut_open.json")
    ap.add_argument("--delta", default="lut_delta.json")
    a = ap.parse_args()

    grid = os.path.join(a.out, "lutpad.f32")
    w, h, centres = build_grid(grid)
    print(f"grid {w}x{h} = {N ** 3} nodes, pad {PAD}")
    subprocess.run([a.engine, a.res, grid, a.open, a.delta, "full",
                    os.path.join(a.out, "lutpad.ppm"), str(w), str(h)], check=True)
    img = read_ppm(os.path.join(a.out, "lutpad.ppm"))
    lut = (img[centres[:, 0], centres[:, 1]].astype(np.float32) / 255.0).reshape(N, N, N, 3)
    neutral = np.array([lut[i, i, i].mean() for i in range(N)])
    print("neutral:", " ".join(f"{i / 32:.2f}->{neutral[i]:.3f}" for i in range(0, N, 4)))

    im = Image.open(a.photo).convert("RGB").resize((1200, 798), Image.LANCZOS)
    codes = np.asarray(im, np.float64) / 255.0
    e = (srgb_to_linear(codes) * K).astype(np.float32)
    e.tofile(os.path.join(a.out, "photo.f32"))
    subprocess.run([a.engine, a.res, os.path.join(a.out, "photo.f32"), a.open, a.delta, "full",
                    os.path.join(a.out, "photo_engine.ppm"), "1200", "798"], check=True)
    eng = read_ppm(os.path.join(a.out, "photo_engine.ppm")).astype(np.float64) / 255.0
    d = np.abs(apply_lut(lut, codes) - eng) * 255
    print(f"LUT vs engine: mean {d.mean():.2f} p95 {np.percentile(d, 95):.0f} "
          f"p99 {np.percentile(d, 99):.0f} max {d.max():.0f}  >4 codes {np.mean(d > 4) * 100:.1f}%")


if __name__ == "__main__":
    main()
