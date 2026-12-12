# SpektraLab 1.7.8x (949) — HUD 被照片栏压住 / FOTU 无进度

本地开发包，未发版。构建 2026-12-05 01:36。用户实机截图（v1.7.8w）暴露的两个问题。

## 一、两个问题与修法

### 1. 常驻条被「照片叠」和对比圆钮压住

照片栏收起后的那叠照片（`shelfHandle`）是 `canvasColumn` 的子视图，挂在画布左下 30 dp，**不在** `canvasStage` 里 —— 所以它在 HUD 之上，正好盖住条左端的圆点与阶段片；右端的对比圆钮（`comparePill`）也在条的上沿。

修法：`revealTelemetry()` 时把两者隐藏（`shelfHandle` GONE、`comparePill` GONE）；`dismissTelemetry()` 用 `applyShelfStack(shelfFold)` 与 `refreshComparePill()` 交还给它们自己的规则（叠层在 fold 0 本来就不可见、fold 1 是 dock，不复制第二份判断）。

### 2. FOTU 导出：四个空阶段 + `--%`

第二引擎的 `fh_process` 是**一次阻塞调用**，host 在整段 develop 里不回报任何阶段/分带；它的 `printf` 日志也是调用结束后才从管道读出来的。所以四个 ○ 永远不会填、`NODE 0/0`、`--%` 看上去就是坏了。

修法（诚实版）：`RenderTelemetryState.indeterminate`（`mode == FOTU` 自动置位）：
- 常驻条：片显示 `[FOTU]`（不再 `--/04`），**不显示百分比**，底部 2 dp 走扫描式进度；
- 控制台：四列换成一行 `● FOTU · HOST DEVELOP` + 全宽扫描条；
- 指标行：`ELAPSED 20s` 左、`HOST · 无阶段回调` 右（不再有 NODE/BAND/ETA）；
- 导出仍**没有 ×**（`canAbort=false`）。

真进度要动 host：`host.cpp` 的 develop/print 分带循环加一个原子计数 + JNI getter，需重编 `libfotufilmhost.so` 并复跑 434 组 Swift 校准。这次没做。

### 3. 顺手：画布空的时候不画扫描层

导出会 `compare.clear()`，但 `dst` 还是上一张的矩形，于是空蓝画布上出现整幅网格 + 扫描线。现在 `TileScanOverlayView.setHasPicture(compare.afterBitmap() != null)`，没有照片就整层不画。

## 二、交付

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `/sdcard/Download/SpektraLab-1.7.8x-arm64-v8a.apk` = `SpektraLab-dev.apk` | 29,469,103 B | `4656c66cd7003f319c9cc73d5cdeae1ca2e95030e3ca6d798782ffac7869ec0f` |

- versionCode **949** / versionName **1.7.8x**；dex `44346d9841f1b1a46c27402084b8702c`；engine/fotu host 未动（纯 Java）。
- 证书 `ecb8a401…`，v2+v3；zipalign / 11 库 / 契约 19/19 / 审计 465<490 全过。
- 离屏预览：`/sdcard/Download/hud2-fotu.png`（FOTU 单行 + 扫描）、`hud2-spek.png`（四阶段）。

## 三、装包后

1. FOTU 导出：条上 `[FOTU]` + 计时 + 扫描边，展开是 `FOTU · HOST DEVELOP` 与 `ELAPSED`；左右两端不再被照片叠/对比钮盖住。
2. SPEK 导出：四阶段照旧，但条两端干净了。
3. 导出中的空画布不再有网格；有照片的画布渲染仍有网格与分带条。
