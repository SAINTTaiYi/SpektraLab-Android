#!/usr/bin/env python3
"""Resample probe: our tier downscale vs zimg, on a zone plate.

The tier downscale in the engine is NOT a 2x2 bilinear tap: `downscale()` in
src/pipeline/engine.cpp applies a separable Gaussian prefilter of
sigma = (factor - 1) / 2 (radius 4 sigma) on each axis and then takes a
bilinear sample. The geometry shader's 4-tap bilinear is for crop/rotate at
1:1, where it is exact.

This script renders the same zone plate through
  (a) that prefilter + bilinear (our path, emulated in float64),
  (b) zimg BILINEAR (anti-aliased by construction),
  (c) zimg LANCZOS (the "sharp ideal" reference),
and reports the energy above the output Nyquist (aliasing, impossible content)
and RMSE against Lanczos.

Needs: numpy, zimg (pkg-config zimg), and ./zresize built from zresize.c:
  gcc -O2 zresize.c -o zresize -lzimg -lm
"""
import argparse, os, subprocess, sys
import numpy as np

def zone_plate(w, h):
    y, x = np.mgrid[0:h, 0:w].astype(np.float64)
    r = np.sqrt((x - w / 2.0) ** 2 + (y - h / 2.0) ** 2)
    return (0.5 + 0.5 * np.cos(np.pi * 0.9 / 2800.0 * r * r)).astype(np.float32)

def gauss(sigma):
    if sigma <= 0:
        return np.array([1.0], np.float32)
    r = int(np.floor(4.0 * sigma + 0.5))
    k = np.exp(-0.5 * (np.arange(-r, r + 1) / sigma) ** 2)
    return (k / k.sum()).astype(np.float32)

def conv_axis(a, k, axis):
    r = len(k) // 2
    pad = [(0, 0), (0, 0)]
    pad[axis] = (r, r)
    p = np.pad(a, pad, mode="edge")
    out = np.zeros_like(a)
    for i, w in enumerate(k):
        sl = [slice(None)] * 2
        sl[axis] = slice(i, i + a.shape[axis])
        out += w * p[tuple(sl)]
    return out

def our_downscale(src, ow, oh):
    fy, fx = src.shape[0] / oh, src.shape[1] / ow
    cur = src
    for f, ax in ((fy, 0), (fx, 1)):
        k = gauss(max(0.0, (f - 1.0) / 2.0))
        if len(k) > 1:
            cur = conv_axis(cur, k, ax)
    ys = (np.arange(oh) + 0.5) * fy - 0.5
    xs = (np.arange(ow) + 0.5) * fx - 0.5
    y0 = np.clip(np.floor(ys).astype(int), 0, src.shape[0] - 1)
    x0 = np.clip(np.floor(xs).astype(int), 0, src.shape[1] - 1)
    y1 = np.minimum(y0 + 1, src.shape[0] - 1)
    x1 = np.minimum(x0 + 1, src.shape[1] - 1)
    ty = np.clip(ys - y0, 0, 1)[:, None].astype(np.float32)
    tx = np.clip(xs - x0, 0, 1)[None, :].astype(np.float32)
    top = cur[np.ix_(y0, x0)] * (1 - tx) + cur[np.ix_(y0, x1)] * tx
    bot = cur[np.ix_(y1, x0)] * (1 - tx) + cur[np.ix_(y1, x1)] * tx
    return top * (1 - ty) + bot * ty

def spectrum_stats(a, name):
    A = np.fft.fftshift(np.abs(np.fft.fft2(a - a.mean())))
    h, w = A.shape
    fy = np.fft.fftshift(np.fft.fftfreq(h))[:, None]
    fx = np.fft.fftshift(np.fft.fftfreq(w))[None, :]
    rad = np.sqrt(fx * fx + fy * fy)
    P = A ** 2
    tot = P.sum()
    alias = P[rad > 0.5].sum() / tot
    detail = P[(rad > 0.15) & (rad <= 0.5)].sum() / tot
    print(f"  {name:18s} alias(>0.5)={alias:.4f}  detail(0.15-0.5)={detail:.4f}")
    return alias, detail

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--w", type=int, default=5600)
    ap.add_argument("--h", type=int, default=3728)
    ap.add_argument("--edge", type=int, default=2048)
    ap.add_argument("--tmp", default=".")
    args = ap.parse_args()
    ow = args.edge
    oh = int(round(args.h * ow / args.w))

    src = zone_plate(args.w, args.h)
    src.astype(np.float32).tofile(os.path.join(args.tmp, "zp.f32"))

    def zimg(filt, out):
        subprocess.run([os.path.join(args.tmp, "zresize"),
                        os.path.join(args.tmp, "zp.f32"), str(args.w), str(args.h),
                        os.path.join(args.tmp, out), str(ow), str(oh), str(filt)],
                       check=True, stdout=subprocess.DEVNULL)

    zimg(1, "zp_z1.f32"); zimg(5, "zp_z5.f32")
    ours = our_downscale(src, ow, oh)
    bi = np.fromfile(os.path.join(args.tmp, "zp_z1.f32"), np.float32).reshape(oh, ow)
    lp = np.fromfile(os.path.join(args.tmp, "zp_z5.f32"), np.float32).reshape(oh, ow)

    print(f"zone plate {args.w}x{args.h} -> {ow}x{oh}")
    for a, n in ((ours, "our downscale"), (bi, "zimg bilinear"), (lp, "zimg lanczos")):
        spectrum_stats(a, n)
    for a, n in ((ours, "our downscale"), (bi, "zimg bilinear")):
        d = a - lp
        print(f"  {n:18s} vs lanczos rmse={np.sqrt((d * d).mean()) * 255:5.2f}/255  max={np.abs(d).max() * 255:6.1f}")

if __name__ == "__main__":
    main()
