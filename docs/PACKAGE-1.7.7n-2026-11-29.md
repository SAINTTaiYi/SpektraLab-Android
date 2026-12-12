# SpektraLab 1.7.7n (911) · local lens-coverage hotfix

## Scope

With an automatic Lensfun warp active, a valid calibration can address source
pixels outside the decoded photograph. Both native samplers used their last
row or column there. This can smear a thin subject along the border. The
reporter did not supply the photo; this fix addresses the independently
reproduced issue, not other possible sources of distortion.

Before either engine receives the automatic warp, `LensfunCoverage` checks
radial monotonicity and bounds the four edges of the *current framing*, not
just the four corners. A frame whose source coverage cannot be guaranteed
keeps its manual/embedded geometry only and shows a note. No additive edge
fill, zoom, new crop, rescale or change to the profile database. A manual crop
can bring the frame within coverage; undoing the crop rechecks it. In-bounds
profiles are sent unchanged. This does not claim to correct perspective or
identify JPEGs with baked-in distortion correction.

Source labels: `MainActivity.java`, `engine/LensfunCoverage.java`,
`tools/i18n/en.tsv`, and the new contract/Android render probes. Patch applies
to the GPL-3.0-or-later Android layer, with all 910 notices and third-party
terms retained. See `AI-NOTICE.md` and `README-BUILD.md` in the corresponding
source. The two local Java trees can share the patch; the 911 packaging
manifest is staged separately on top of the verified 910 native payload.

## Gates

- Final signed APK DEX + native JNI on Android (shell probe, no installed
  Activity); same synthetic 1200×800 EXIF-tagged grid, same film/paper, change
  only the automatic Lensfun model. Bright rows at the top-left:

| Render | Off | 910 behavior | 911 |
|---|---:|---:|---:|
| SPK 800×533 preview | 1 | 7 | 1 |
| Fotu 800×533 preview | 1 | 6 | 1 |
| SPK 1200×800 JPEG | 1 | 10 | 1 |
| Fotu 1200×800 JPEG | 1 | 10 | 1 |

  The 50 mm result is pixel-identical to profile off, and the in-bounds
  16 mm result is pixel-identical to the unchanged calibration, different
  from off. Both engine wires also pass the crop/undo and RAW priority tests.
- Canon EF 35–105 at 68 mm isolates edge-only overshoot with four safe
  corners. Large/portrait/straighten coverage and folding-map cases are
  checked by the JVM suite (14 contract groups), plus audit and API-24 lint.
- 16 KiB APK alignment; same certificate and manifest components as 910;
  ten native libraries and 67 runtime shaders verified. Within the unsigned
  payload only the binary manifest (version fields), `classes.dex`, and
  `assets/i18n/en.tsv` differ. The 910 native paths are byte unchanged; this
  regression did not rerun 200 MP or certify every export format.

APK SHA-256: `7dec51ca44ca1104225bfe3755f94536cd172af1ae0f5cd26c1254feefdbb5a2`.
Local-only candidate, not installed or released. Do not replace the tested
910 development APK or update any public announcement on this basis.
