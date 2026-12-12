# SpektraLab 1.7.8bq / 994 — `02 按胶卷分类` 卡片去彩边、统一极简

2026-12-09 · 本地交付，**未安装真机、未发版**

## 1. 交付物

| 项 | 值 |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8bq-arm64-v8a.apk` | 30,645,125 B |
| `/sdcard/Download/SpektraLab-dev.apk` | 同一份字节 |
| `~/spk-debug/dev-994.apk` | 同一份字节 |
| SHA-256 | `312c4028ca494511cc616ebfbd49931ef149d3d52d445f573648a309021fa273` |
| versionCode / versionName | 994 / 1.7.8bq |
| classes.dex | 1,935,472 B，md5 `5a82281f70afe5c192efb1264401e2e6`（= build dex） |
| 签名 | `ecb8a401…`（与 990–993 相同，可覆盖） |
| 11 个 `.so` | 与 990 逐字节相同 |
| 门禁 | audit 468<490 全绿；契约 19/19；11 库闭合；67 SPIR-V；align ok |
| 上一版备份 | `~/spk-debug/dev-993.apk` |

## 2. `SleeveCard` 重绘

- **删除左侧 `3dp` 彩条**（`Archive.filmColor` 竖条）。
- **删除底部曝光进度条**（`A.track` 灰轨 + 彩色填充 + 8% 地板）。
- **四边统一 `1dp` 边框**：日间 `#E5E5E0`、暗黑 `#262629`，`0dp` 直角；与 03 卡片一致。
- **`5dp × 5dp` 直角方点**：位于胶卷名左侧（`left=14dp`，方点 y `37.5…42.5dp`，标题基线 `44dp`），颜色 `Archive.filmColor(filmId)`，与观片台 header 的小方点同源。
- **`未标注`**：同一位置改为 `5dp × 5dp` 的 `1dp` 空心浅灰方框（`A.text3`）。
- **排版**：`ARCHIVE · dd` 基线 23、片名 44、`40 / 36 EXP` 66；右侧封面仍 54×54dp、T=14，文字块与封面中心相差 <1dp。
- **标题截断**：新增 `Library.fitText()`（按 `measureEm` 逐字截断 + `…`），最长可用 `w−100dp`（232dp 卡片约 132dp）。
- 保留右侧 3dp 的「第二张印样探出」细节（`A.stackEdge` + 1dp 描边），它不是彩色。

## 3. 验证

`app_process` + 包内 dex 的离屏渲染（232×82dp @3.25 = 754×267 px），四张：
`/sdcard/Download/ltv11shots/sleeve-day.png`、`sleeve-day-untagged.png`、`sleeve-night.png`、`sleeve-night-untagged.png`。

- 四边边框像素：日间 `(229,229,224)` = `#E5E5E0`，暗黑 `(38,38,41)` = `#262629`，上下左右完全一致。
- 左侧无彩条、底部无进度轨：边缘即 1dp 边框。
- 方点/空心框、`40 / 36 EXP` 字重对比、标题截断均符合。
- 探针：`Library.probeSleeve(items, w, h, coverBmp)`（保留，产品路径不调用）；`LibSleeveProbe` 用内存 `SharedPreferences` + `scrollable=false` 绕开 shell 进程限制。

## 4. 未验证 / 边界

- 没有装包：真机上的实际观感（尤其 `#E5E5E0` 在 OLED 白底上的可见度）需要实机看一眼。
- 03 卡片的边框仍是 `A.hairline`（`#E8E8E4`），与本次指定的 `#E5E5E0` 差 3 级；如需完全同色，下一版把 03 一并改。
