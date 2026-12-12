# 1.7.8ch / 1011 — the bar moves while fotufilm renders

Date: 2026-12-09 20:02 +08
Version: 1.7.8ch (versionCode 1011)

## Report (SL-261209-4412, 1010, Xiaomi 25053RT47C, 24 MP frames)

- The island sat at **6 %** for the whole frame, then jumped to 100 %.
- A four-frame batch took about **40 s a frame**.

## Why 6 %

`ExportIsland.computeRealPct()` read `FotuFilm.progress()`:

```java
d = fotuTotal > 0 ? fotuDone / fotuTotal : 0;
if (fotuPhase <= 1) return (phase == 0 ? 0 : SLICE_OPEN) + slice * d;
```

A **whole-frame decode has no band counter**: 24 MP is below
`FH_JPEG_ROW_MIN_PIXELS`, so the host never enters the row-streaming path that
publishes `done/total`. It reports the phase and `total == 0`, so `d` stayed 0
and the bar sat at `SLICE_OPEN` (6 %) until `fh_process` returned.

## The change

- A counter that has not moved for three seconds is treated as absent.
- Without a counter the bar follows age: `1 - exp(-t/12)`, i.e. ~63 % at
  twelve seconds and ~92 % at forty, capped at 92 — **100 % still waits for the
  real completion**.

## The 40 s is the frame, not a leftover pool

- The four frames are 6000×4000 (24 MP), `CINESTILL800T` through
  `CRYSTAL ARCHIVE`, with the **film-grain model on**.
- 1.7.8cg (same host) measured 12.6 MP at **13.8 s** with grain; 24 MP is
  ~1.9× the pixels and lands at ~40 s when the phone is warm — the pool is
  already using all eight cores (`HL_NUM_THREADS=8` reproduced it before the
  code change).
- With the grain model **off** the same frame is a different order of
  magnitude (noise + gaussian + tile sampling are the bulk).

## Package

- `/sdcard/Download/SpektraLab-1.7.8ch-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,747,525 B**, SHA-256 `5cb247ace3c884e1d9079d23986a975227cec628474c75fdd1c3ba7f14d58931`
- dex `6ceb677e0318255ea5b25225ca37e260`
- fotu host `365c9cb3…` unchanged (1010's), engine unchanged
