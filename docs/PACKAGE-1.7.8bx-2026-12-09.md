# PACKAGE 1.7.8bx / 1001 — 去掉渲染进度面板

2026-12-09 07:28 · 只改 Java（`MainActivity.java`），10 个 `.so` 与 1000 逐字节相同。

## 改了什么

`installRenderTelemetry()` 不再实例化 `RenderHudView` 与 `TileScanOverlayView`：
- 那块 168 dp 的面板（`01 DECODE`、代码流、`BAND … ETA …`、底部 1.5 dp 进度线、
  `× ABORT`）不再出现；
- 画布上的扫描网格/激光也一起不出现（同一个 telemetry 视觉层）。

`RenderTelemetryState` 保留，但只当状态对象用：
- `beginTelemetry` / `pumpTelemetry` / `finishTelemetry` 仍跑（每 64 ms 一次，锁自由读），
  因为 `exportMode` 由它们维护，`showBusy` 靠它避免导出时升起忙碌板；
- `revealTelemetry` 在没有 `renderHud` 时直接返回，**不再隐藏** `previewFoot`、
  `shelfHandle`、`comparePill`（没有面板要腾位置）；
- 所有 `renderHud.*` / `tileOverlay.*` 调用都判空，没有 NPE 面；
- `abortCurrentRender()` 保留（没有按钮触发，但其它入口若调用也不会崩）。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8bx-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,649,221 B**，SHA-256 `eab47a3611f1cc71d49057566979fc24ab36343b634c465588971b04d44c1c5a`
- **1001 / 1.7.8bx**，包内 dex `c17f073228aef69d6e8f01b765812a09`
- `.so` 与 1000 逐字节相同；audit 467<490 全绿
- 备份 `~/spk-debug/dev-1001.apk`；上一版 `~/spk-debug/dev-1000.apk`

## 边界
- 未装真机：渲染时画布现在是干净的（只剩图像本身），观感要实机确认。
- `RenderHudView` / `TileScanOverlayView` 两个类还在树里（没人实例化），要恢复只改
  `installRenderTelemetry()` 一处。
