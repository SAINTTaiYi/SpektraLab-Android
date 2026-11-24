# LUT probe — can the app export a faithful 3D LUT?

The upstream project ships `spektrafilm_lut_creator` (a `.cube` exporter with
"wire" shapers). This probe asks whether the same is possible with our engine,
using the sampling contract item 4 called out: **sample uniformly in the
encoded domain, not in linear light**.

## What was measured (33³, c200 + portra endura, grain/halation/glare/overscan off)

### 1. Sampling in linear light wastes the grid
Uniform in display code, mapped as `E = srgb_to_linear(code) * 0.20`:

```
code  0.000 0.125 0.250 0.375 0.500 0.625 0.750 0.875 1.000
out   0.142 0.161 0.251 0.412 0.582 0.710 0.795 0.852 0.892
```

Uniform in **linear** light puts 60 % of the nodes in the bottom stop: by
display code 0.5 the output is already 0.97 (measured), i.e. the whole upper
half of an image collapses into two codes.

### 2. The pipeline is not pointwise — the grid must be padded
`dir_couplers` (interlayer inhibition) is a **spatial blur**. A flat patch at
E = 0.0241 renders **108/104/112**; the same value as a node in a dense 3D grid
renders **79/87/109** — 29 codes of neighbour leakage.

Fix: lay the nodes out as `PAD × PAD` patches and read the centre. With
`PAD = 24` the centre matches the flat render exactly (verified on a 5-patch
strip: node 8 centre = 108/104/112, identical to the flat frame).

### 3. Even padded, a 3D LUT cannot reproduce the pipeline
On a real 12 MP photo (1200×798, same parameters):

```
LUT vs engine:  mean 3.67   p95 15   p99 44   max 194   19.8 % of pixels > 4 codes
channel means:  mine 149.9/147.0/140.5   engine 149.5/146.2/139.6
```

The residual is the neighbourhood term a per-pixel lookup cannot carry: a real
photo's neighbours differ, so the inhibition blur shifts each pixel's density
by an amount that depends on them. Turning `dir_couplers` off to make the model
pointwise is not an option either — measured: the frame goes near-black
(9/10/15 instead of 149/146/140), i.e. it is a main density term, not a
cosmetic one.

## Verdict

**Do not ship a "export this look as a .cube" feature** on the current engine:
a 20 %-of-pixels-by-more-than-4-codes error is visible, and the alternative
(pointwise mode) changes the picture more than the LUT would capture.

If it is ever wanted, the honest shape is: a LUT **plus** a shaper description
(`log2 E` over the paper's ~4.5-stop window, sampled uniformly in that code),
exported from a *padded* grid — and a UI note that interlayer inhibition is the
part of the look a LUT cannot carry.

## Reproduce

```bash
# tier_dump is built against the engine (see docs/REPRODUCING.md):
#   -I engine/src ... -l:libspektrafilm_engine.so
python3 mk_lut.py --engine ~/spk-debug/gpu/tier_dump \
  --res ../../app/src/main/assets/resources \
  --photo /sdcard/DCIM/Camera/IMG_20260205_165748.jpg --out .
```
