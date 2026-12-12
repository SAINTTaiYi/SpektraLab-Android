# SpektraLab 1.7.8w (948) — 导出接入遥测 HUD（补 1.7.8v 的缺口）

本地开发包，未发版。构建 2026-12-05 01:22。

## 一、为什么 1.7.8v 导出什么都不显示

1.7.8v 只把 HUD 接在 **画布渲染**（`renderImage` / `renderFotu`）上；`exportImage` 是另一条路径——它有自己的会话、自己的 worker、自己的错误归因，`rendering` 标志从头到尾都是 false。所以导出一条都不显示。这是当时报告里写明的边界，不是坏了；现在补上。

## 二、这一版接了什么

**SPK 导出（`exportImage`）**
- 导出开始时（`showBusy("EXPORTING")` 那一刻）就升起遥测：`beginExportTelemetry(tier)`，主题是「相纸 · 画布尺寸 / 原图尺寸」。
- 会话在 worker 深处才创建，`telemetryAttach(exportSession)` 在**原生导出调用前**把它交给轮询器；`stageSnapshot` / `progressTick` 都是 lock-free，导出全程可读。
- worker 的 `finally` 清 `exportTelemetryLive`，轮询器在 64 ms 内收尾 → DONE 摘要。
- **× 真的能停**：`cancelRender()` 设引擎标志，原生调用返回 `render cancelled`；catch 里的 `abortRequested` 分支不弹错误框、删临时文件、状态写「已中断导出」。
- **迟到取消不算数**：`w>0 && tmp.exists()` 之后清 `abortRequested`——文件都写出来了，界面不能说是被中断的。
- 导出失败（非取消）：HUD 以红色结束，`导出失败 · <原因>`，不再显示「完成」。

**FOTU 导出（`exportFotu`）**
- 同样升起（`beginTelemetry("FOTU", …)`），显示已用时间与日志。
- **没有 ×**（`RenderTelemetryState.canAbort=false`）：host 是一次阻塞调用，导出会照写文件；给一个停不掉的按钮比不给更糟。抽屉右按钮显示「关闭」。

## 三、交付物

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `/sdcard/Download/SpektraLab-1.7.8w-arm64-v8a.apk` = `SpektraLab-dev.apk` | 29,469,103 B | `9170f89d861cd3036fc879325d7efac402c1094a1fdaaa6756b8576e7d07f5f0` |

- versionCode **948** / versionName **1.7.8w**（两棵树）；dex `6e64b8bbbe28c468a53eef480df9eb38`；engine 仍为 `9cf39fbd…`（本次只改 Java）。
- 证书 `ecb8a401…`，v2+v3；zipalign/11 库/契约 19/19/审计 465<490 全过；Z50 金标未受影响。
- 上一版：`SpektraLab-1.7.8v-arm64-v8a.apk`（只含画布 HUD）。

## 四、装包后请测

1. **SPEK 导出**（画布尺寸或原图尺寸都行）：~0.5 s 后底部出现常驻条，`[SPK 0x/04]` 随节点推进，点开展开控制台看 `NODE / BAND / ETA`。
2. 导出中点 `×`：应显示「SIGINT · 导出在当前带结束后退出」，随后「已中断导出」，**不弹错误框**，相册里没有半张文件。
3. **FOTU 导出**：有常驻条与计时，**没有 ×**。
4. 快速操作（拖滑杆、<0.5 s 的渲染）：仍然什么都不出现。

## 五、仍未做

- 导出时的画布扫描层：导出会把画布清空（`compare.clear()`），没有图片矩形可扫；常驻条与控制台是这一段的主体。
- 批量导出的 HUD 不显示「第几张 / 共几张」，每张重新计时。
