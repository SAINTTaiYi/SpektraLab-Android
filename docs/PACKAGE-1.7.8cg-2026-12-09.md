# 1.7.8cg / 1010 — film-grain export twice as fast (the pool was half-sized)

Date: 2026-12-09 19:32 +08
Version: 1.7.8cg (versionCode 1010)

## The finding

The Halide kernels were already parallel; **the pool was not**. Halide sizes
its thread pool from `halide_host_cpu_count()` the first time a parallel loop
runs, and on this 8-core phone it came up with about half of them.

Measured on a real 3072×4096 WeChat JPEG (12.6 MP), same `fh_process` call the
app makes, same `pack-fotu` tree:

| | before | after |
|---|---|---|
| no grain | 7.6–9.3 s | **5.1 s** |
| grain, first frame | 19.0–23.6 s | **13.8 s** |
| grain, second frame | 17.0–22.6 s | **11.8 s** |

`HL_NUM_THREADS=8` reproduced the after-column without any host change
(4 threads: 30.7 s / 8 threads: 13.6 s), which is what identified the pool
rather than the schedule.

## The change

`host.cpp`, at the top of `fh_process`:

```cpp
extern "C" int halide_set_num_threads(int);
static void set_halide_threads() {
    static const bool once = [] {
        unsigned n = std::thread::hardware_concurrency();
        if (n < 2) n = 2;
        if (n > 8) n = 8;
        halide_set_num_threads(int(n));
        return true;
    }();
    (void) once;
}
```

Capped at 8 so a big-core phone does not oversubscribe its little cores.

## Bit-exact

`FotuProbe` renders the same frame through the packaged host and compares the
JPEGs with PIL:

```
out0 bbox= None max= 0
out1 bbox= None max= 0
```

`max = 0` on every channel: identical pixels, only the EXIF clock differs.

## Package

- `/sdcard/Download/SpektraLab-1.7.8cg-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,743,429 B**, SHA-256 `d7ff0726f699eed2ef67f05b543f219570d7e806822765ac97193ace6a58815c`
- dex unchanged (`a2724b50…`, 1009's)
- fotu host `365c9cb39a49bd7eb720f176621f6ea9` (was `4bd1ae93…`)
- engine `622d5071…` unchanged

## Build note (a trap)

`build-fotu.sh` re-runs `build-fotuhost.sh` **without** `FOTU_ART`, which falls
back to `~/spk-debug/fotu/art` (the old kernels) and silently replaces the host
with a different build. After it, the host must be relinked with
`FOTU_ART=$HOME/spk-debug/art-822` and copied into `app/build/apk/lib/arm64-v8a/`
before `build-apk.sh` — otherwise the package ships the old library.
