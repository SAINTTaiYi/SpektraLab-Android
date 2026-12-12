# SpektraLab 1.7.7m (versionCode 910) — local package

Built 2026-11-29 on the owner's device (REDMI Turbo 4 Pro, Adreno 825, Android 16). **Local install package only: not announced, not uploaded, `update.json` untouched.**

## What this package is

The 200 MP original-size JPEG work that was measured in the "stable 60 s" series, folded into the shipping app instead of living in probe libraries. The two engines still miss the 60 s goal (SPK 113.966 s, Fotufilm 70.422 s on the 201.327 MP photo), so this is a normal release-candidate build with the gains enabled, not a 60 s milestone.

| Engine | Route taken from the experiments | 66 MP | 201.327 MP |
|---|---|---:|---:|
| SPK | DIR tail inside the band, deferred log10, exact RGB8 source spill, paired horizontal IIR, folded halation cores | 35.178 s | 113.966 s |
| Fotufilm | exact RGB24 dictionary decode, fixed real MTF radii, 768 MiB best-fit page arena, 1080+180 bands, row-sink JPEG | 19.452 s | 70.422 s |

All four comparisons are byte-exact against the 1.7.7l reference renders (only generated EXIF/ICC timestamps masked), and the Z50 NEF golden is unchanged at `913ed9890ef57520`.

## Files

- `SpektraLab-1.7.7m-arm64-v8a.apk` — 38,416,631 B, SHA-256 `42e293c22b0bdc3b01929e2f08b7a07a2cc63adc3a27880a24cce6a103da7687`
- `SpektraLab-1.7.7m-source.tar.zst` — 8,429,837 B, SHA-256 `02190203c0ce2c64f45108884337b1dbac91c5bdd60908c6928e49661c37b3b4` (GPL-3.0-or-later corresponding source: app, engine fork, Fotufilm host and every Halide generator, recipes, QA harness)
- signature: same key as 909, certificate SHA-256 `ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`, v2 + v3
- `libspektrafilm_engine.so` `26866d3d016b991d92cac6ee7cd5b64900746e22405e633a9d1fe715db5101f9`
- `libfotufilmhost.so` `c7efcf1096c8a13fc805a1425931cef33e411654c822a3f6e3ebfe03c8020a28`

## How the routes select themselves

There is no switch in the package. The SPK fast path needs a one-shot export-row session on Adreno 825, ≥60 MP, identity geometry, no lens, no crop/upscale, no overscan, sRGB with CCTF, and the neutral view layer; anything else falls back to the previous RGBA16 pipeline. The Fotufilm path needs an original-size JPEG with no geometry, rebate or print-frame edit and a `.jpg` destination; otherwise `fh_process` runs exactly as before.

## Known limits

- Not 60 s. Memory pressure has not moved much either: SPK VmHWM about 440 MiB, Fotufilm about 2.0–2.15 GiB for the 201 MP frame.
- The best-fit arena is the option that produced 77.893 s in measurement and 70.422 s here, but one run of the same A/B series took 142.915 s under major-fault pressure (855,033 major faults). Treat Fotufilm's large-export time as variable under memory pressure, not fixed.
- Verified only on this device. 200 MP RAW, TIFF/DNG, Ultra HDR, live photo, strength blending and overscan were not part of this run.
- Asset/resources and the 10 sibling libraries are unchanged from 1.7.7l; only DEX, the two engines' libraries, `assets.id` and six added SPIR-V modules differ.
