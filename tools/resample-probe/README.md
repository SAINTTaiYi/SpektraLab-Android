# Resample probe — where zimg would and would not help

`zekrit-twc/zimg` (WTFPL v2) was on the list as a scaling/dither reference.
This probe answers the question with numbers instead of opinions.

## What the engine actually does

| path | kernel | where |
|---|---|---|
| tier downscale (12 MP → 2048 / 800 / 512) | separable **Gaussian prefilter** `sigma=(factor-1)/2`, radius 4σ, then bilinear sample | `src/pipeline/engine.cpp::downscale()` |
| crop / rotate / geometry | 4-tap **bilinear**, double-float coordinates | `spk_geometry_resample_df.comp` |
| 8-bit quantization | `round(v * 255)` (no dither) | `spektralab_jni.cpp` (JPEG/TIFF writers) |

The geometry shader is only used at ~1:1, where a 4-tap bilinear is exact.
The **tier** path is the one that shrinks a lot, and it already prefilters.

## Result (zone plate 5600×3728 → 2048×1363, 2.73×)

```
  our downscale      alias(>0.5)=0.1926  detail(0.15-0.5)=0.7290
  zimg bilinear      alias(>0.5)=0.1286  detail(0.15-0.5)=0.7587
  zimg lanczos       alias(>0.5)=0.1793  detail(0.15-0.5)=0.7569

  our downscale      vs lanczos rmse= 9.28/255  max= 45.9
  zimg bilinear      vs lanczos rmse= 8.26/255  max= 57.9
```

Our prefilter + bilinear sits **in the same class as zimg's own anti-aliased
bilinear** (1 RMSE code apart, lower worst-case error). A raw 2×2 tap at the
same reduction — what the code would do without the Gaussian — measures
`alias=0.2453, rmse=50.40/255`, so the prefilter is doing its job.

**Verdict: no change.** Swapping in zimg's kernel would be a lateral move, and
the tier downscale is part of the ported reference behaviour anyway.

## Dither

`round(v*255)` is used everywhere. Measured on real exports (4 MP, default
grain), horizontal runs of identical codes in the smoothest 10 % of rows have
`p50 = 1 px, p99 = 7 px` — the film grain already dithers the 8-bit step, so a
TPDF dither would add noise and break the "≤1 code vs the reference"
calibration for no visible gain. With grain at 0 the image can band, exactly
as the reference does.

**Verdict: no change.**

## Gamut mapping

`node_gamut_compress` is `spk_cam16ucs_compress` — a CAM16-UCS chroma ceiling
indexed by lightness and hue (`cmax` LUT + threshold/limit/scale, plus a
low-chroma branch), ported from `gamut.metal`. It is not the simple knee the
old defect list assumed, so libplacebo's perceptual/saturation curve has
nothing to add here.

**Verdict: no change.**

## Reproduce

```bash
gcc -O2 zresize.c -o zresize -lzimg -lm      # zimg is in Termux ($PREFIX/lib)
python3 emulate.py --tmp .
```
`zp_compare.png` (left→right: ours / zimg bilinear / zimg lanczos) is written
by cropping the centre 560 px of each at 1:1.
