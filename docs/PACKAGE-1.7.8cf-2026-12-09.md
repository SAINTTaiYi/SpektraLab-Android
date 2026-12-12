# 1.7.8cf / 1009 — honest batch ETA, notification hint

Date: 2026-12-09 18:21 +08
Version: 1.7.8cf (versionCode 1009)

## Two user reports

1. **A four-photo fotufilm batch "is too slow"** — the island said
   `6% · 约 19 分 46 秒`.
2. **The export never reached the system island** — only the in-app capsule.

## Measurements (package host, real 3072×4096 WeChat JPEG, 12.6 MP)

`FotuProbe` (app_process, the APK's own `libfotufilm_host`, the real
`pack-fotu` tree, `FH_*` slots as the app sends them):

| pass | slots | result | time |
|---|---|---|---|
| 0 | none | 8,446,670 B | **9.1 s** |
| 1 | `grain:records-cinestill800t.txt` | 10,250,354 B | **34.8 s** |
| 2 | same again | same bytes | **33.8 s** |

- stderr carried **no** `[grain] laying` on pass 1 or 2: the bank is built once
  per process (the `held_path` static) and reused. The 25 s is the **film-grain
  kernel** sampling the tiles per pixel — 3 layers × 4 marks × 17 levels.
- No grain: 9 s cold (decode + tables + develop + encode). With grain: 34 s on
  a warm (throttled) phone, 21 s when cool.
- So four frames ≈ **1.5–2.5 minutes**, not twenty.

## The ETA was the lie

`etaText()` extrapolated from `shownPct`, the four-slice blend (open 6 %,
render 90 %, write 4 %). The render slice does not move until the host call
returns, so at 6 % a frame that had already spent 19 s was multiplied by 16.

Fixed: **batch ETA is now the average of frames that actually finished × the
number left**; before the first frame finishes it says 估计中. A single export
keeps the old rule (there is no history to average).

## System island

HyperOS 3's 超级岛 is a **whitelisted** surface (Xiaomi developer platform,
enterprise verification, scenario review, device whitelist). An ordinary app's
`miui.focus.param` degrades to an ordinary notification; Android 16's
Live Updates (`POST_PROMOTED_NOTIFICATIONS` + `ProgressStyle` +
`requestPromotedOngoing`) are sent, but whether the ROM promotes them is the
ROM's call.

What was **not** verified: whether this build's notification row appears at
all. `ExportService.begin` now records `notif=` (the app's own
`areNotificationsEnabled()`) and the UI says once, on the first export with the
permission off: 「系统通知关着：状态栏不会显示导出进度。设置 → 通知 → SpektraLab」.

## Package

- `/sdcard/Download/SpektraLab-1.7.8cf-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,731,141 B**, SHA-256 `c7a6196869c0deb237ea5e9c12474f02c1b7fb7920abebcf473281b8b7490128`
- dex `a2724b507718a24985d220b6affda81c` (2,028,400 B)
- v2 + v3, same certificate
