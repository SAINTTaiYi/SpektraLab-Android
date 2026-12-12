# fotufilm's HDR shoulder, measured

`bake.py` writes `app/src/main/assets/fotufilm/hdr/<stock>__<medium>.f32` — one
table per (stock, medium) the second engine can reach: 256 little-endian
float32, **log2 gain indexed by the print's own SDR code**, the viewing floor
*not* included.

It is a measurement, not a fit. For each pair it develops a 64-step neutral
wedge (7 stops, `--max-edge 1024`, grain/halation/flare off) through that very
skeleton, reads the bars back, and asks one question: *where does this print
stop being linear, and how much did it give up above that point?*

```
knee    = the first bar whose 4-bar slope falls below 0.8 of the mid-tone chord
          (the chord between the bars nearest 30 % and 70 % of paper white)
gain(c) = clamp( straight(c) - measured(c), 0 .. 2 )   for c above the knee only
straight(c) = the mid chord, extended
```

Two details are load-bearing and were both found the hard way:

* **Above the knee only.** Straightening extends the chord in *both* directions,
  and a print's toe sits far under it — a transparency's by four stops. Without
  the gate the gain is largest at the *bottom* of the picture. Provia came out
  with a flat 2.0 everywhere and Instax with a flat 1.34.
* **Collapse plateaus before interpolating.** Near the shoulder two adjacent
  bars land on the same 8-bit code, and `(c - y0) / (y1 - y0)` then divides by
  ~1e-9 and throws the gain off by whole stops. The table came out
  non-monotone, which makes the file's declared `GainMapMax` a lie.

What the tables say (floor excluded, so add the user's 0.5–2.0 on top):

| | provia / screen | portra400 / crystal | acros100 / crystal | c200 / crystal | instax / screen |
|---|---|---|---|---|---|
| top | **0.92** | 1.42 | 1.76 | 1.94 | 2.00 |
| at 18 % refl. | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |

The midtones do not move — that is what makes this a highlight curve and not a
brightness slider — and every medium is its own curve, which is the difference
the fitted single shape could not express.

`.negative` is skipped on purpose: it shows inverted dyes on a light box, not a
print, so it has no shoulder to hand back. The app falls back to its analytic
shape for that one and for `.cineon-log` if a table is missing.

## Running it

Needs `fh_slots` and the packaged `libfotufilmhost.so` + codecs:

```
SPEK_REPO=~/SpektraLab-apk \
SPEK_FH_SLOTS=~/spk-debug/cpphost/fh_slots \
python3 tools/fotufilm-hdr/bake.py [stock...]
```

~420 pairs, about 90 s on a phone, 1.7 MB of assets. Resumable (existing
tables are skipped). **Deterministic**: the same assets give byte-identical
tables — the engine's grain seed comes from `meta.txt`, and grain is off anyway.

The table cache under `cache/` is scratch; `wedge.png` is generated on first run.
