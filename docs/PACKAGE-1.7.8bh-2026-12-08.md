# SpektraLab 1.7.8bh / 985 — 「最近编辑」= 照片栏（含 RAW）

日期：2026-12-08 02:57
包：`/sdcard/Download/SpektraLab-1.7.8bh-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,612,357 B
SHA-256：`09c28d80d254b9fba56d32246e0d266fdd725f008f89790aa1c543b418103825`
versionCode / name：**985 / 1.7.8bh**（上一版 984 / 1.7.8bg）
`classes.dex` 1,866,492 B，md5 **`9b65747ed2d69a64b3222f0b2c8b2f30`**
签名 v2+v3（证书 `ecb8a401…`，可直接覆盖 984）；16 KiB 对齐；11 库闭合
引擎 .so 与 984 逐字节相同（engine `5bb6a509…`、fotu host `4bd1ae93…`、fotu jni `06378d6e…`）
备份 `~/spk-debug/dev-985.apk`

## 报障

01 最近编辑只显示一张，而照片栏里有多张。

## 根因

`MainActivity.refreshLibrary()` 用 `libraryDrawable(Frame)` 过滤：它排除 `f.raw` /
`isRawName` / `.ppm .pgm .pam .f32 .tif .tiff`（2026-12-03 为「空框 / 本机解不开」加的）。

照片栏（编辑器底部的缩略图条）给**每一帧**都保存了一张 42 dp 的 `frame.thumb`——
RAW 也有，因为它就是从画布上已经解出来的画面裁的。于是照片栏能显示 RAW，相册页却把
它们全部过滤掉，只剩 JPEG。用户的照片栏里是 RAW 测试片，01 于是只剩一张。

## 改动（MainActivity.java，两棵树同步）

- 新 `libraryListed(Frame)`：
  - `.ppm / .pgm / .pam / .f32` 永远不列（导入中间文件，不是照片）；
  - `f.thumb != null` → 列（页面画缩略图，点开仍走 `loadImage`，RAW 走 LibRaw）；
  - 没有缩略图 → 退回旧的 `libraryDrawable`（只列自己能解的）。
  `libraryDrawable` 改为 static，继续作为「没有缩略图」时的兜底。
- `refreshLibrary()` 的过滤换成 `libraryListed`。
- `rebuildThumbsLater` 在补完缩略图后，如果相册页正在显示，补一次 `refreshLibrary()`
  （冷启动时缺失的缩略图是异步重建的，页面可能先建好了）。

## 验证（无 adb，离屏）

- `HeroListProbe`（`app_process` + 真 `MainActivity$Frame` 反射）**9/0**：
  RAW+chip 列出、RAW 无 chip 不列、JPEG 无 chip 列出、PPM 有 chip 也不列、
  TIFF 无 chip 不列 / 有 chip 列出、无 uri 不列；
  真 `Library` 四帧（文件不存在、只有 chip）→ strip 4 格、标题 `1.33:1 · 01/04`。
  渲染 `/sdcard/Download/hero-list/hero-four.png`。
- 包内自证：dex md5 与 build 一致；`HeroListProbe` / `RecipeDeleteProbe` 字符串 0；
  `libraryListed` 在 dex；aapt `985 / 1.7.8bh`；apksigner v2+v3；zipalign 16 KiB OK。
- 审计：swallowed 468 < 490，其余规则全在基线；契约 19/19。

## 边界

- 01 的缩略图条按设计放 **5 格**（标题显示总数 `01/N`），不是整条照片栏的完整滚动；
  更早的帧只体现在 N 里。
- RAW 帧的主图在没有导出件时是 42 dp 缩略图放大（会软）；有导出件时用导出件（sharp）。
  点开该帧仍是原帧重开（RAW 走 LibRaw）。
- 未装真机：RAW 帧在 01 里的观感、点击后原帧重开要实机确认。
