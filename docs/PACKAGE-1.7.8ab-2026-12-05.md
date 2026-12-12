# SpektraLab 1.7.8ab (953) — HUD 按 v2 规范重写：无边框、单层、真代码流

本地开发包，未发版。构建 2026-12-05 03:44。

## 一、推翻的四样东西

| v2 禁令 | 上一版 | 现在 |
|---|---|---|
| 实心黑框 + 1px 边框 | 条是带描边的卡片、控制台是盒子 | **只有一层垂直渐变遮罩**（`#050814` 0 % → 72 % → 92 %），没有一条 `drawRect` 描边 |
| 底部巨型双按钮 | `[ 收起视口 ]` `[ 中断渲染 ]` 两个大方框 | 只留 9sp 文本 `▾` 与 `× ABORT` |
| 上下两份重复信息 | 30dp 条 + 170dp 抽屉各写一遍进度 | **一块面板**：36dp → 168dp 向上生长，收起时那行就是流里最新的一行 |
| 心跳复读机日志 | 每 450 ms 一行 `T 14.7s 42% …` | 语义代码流：长短参差、带缩进、四色高亮、逐字吐出 |
| 满屏九宫格 + 居中竖点 | 4×4/8×8 网格 + busy plate 的波纹 | **无网格**；只标活跃 band；plate 在导出时不再升起 |

## 二、代码流（`PipelineCode.java`，新文件）

- 四色 token：关键字 `#E879F9`、函数 `#38BDF8`、参数 `#FBBF24`、完成 `#34D399`、暗灰 `#64748B`。
- 内容来自真实状态：SPK 直接打印引擎自己的节点名（`await printing.expose.enlarger_spectral(band[9/33])`）；FOTU 按阶段生成 `dispatch process_region(band[3/8], apron=180)`、`.halation(reach=180)`、`.spectral_3dlut("fujifilm_c200")` 这类行。
- **不编数**：没有随机十六进制、没有假毫秒、没有 VRAM/温度。band、阶段、已用时间、完成事件都是引擎或 host 给的。
- 逐字吐出：4 字符 / 16 ms，行尾方块光标；写完停 90–260 ms 再爆发下一行；**真实 band 完成时插队**一条 `return emit_band(k/N) ✓`。
- 行生成全部在 `advanceCode()`（轮询线程），`onDraw` 里零 new。

## 三、视觉

- 单块面板：36dp 收起行 / 168dp 展开。渐变随面板高度重建（收起时是 36dp 的淡入，不是从 168dp 上裁下来的一条硬边）。
- 最新两行：`setShadowLayer(4.5dp)` + 2.2dp 低透明**描边**双 Pass（真机上 shadowLayer 对文本有时是 no-op，描边一定画得出来），左侧 2dp 绿条 + 横向渐隐柔光带。
- 景深：0.34 / 0.48 / 0.64 / 0.92 / 1.0。
- 指标一行：`BAND 3/8 2.9s/b` … `46%  ETA ~16.3s █`。
- 展开时右上 `▾` / `× ABORT`（FOTU 不画 ×，host 不可中断）。

## 四、画布覆盖层（`TileScanOverlayView` 重写）

- 只画当前 band：上下两条 `#3334D399` 虚线、四角 6dp L 角标、`BAND 4/8 · Y:285` 读数（无框）。
- band 内一条 1.5dp 激光自左向右扫，尾部 28dp 由 34 % 分八段衰减。
- 6 个密度计十字星，绿/琥珀呼吸，每 200 ms 漂移一次。
- band 完成 → 220 ms 白光；全部结束 → 900 ms 淡出。
- 网格与居中竖点都没了；**导出时 plate 不再升起**（`showBusy` 在 `exportMode` 下直接返回），否则蓝色波纹会盖住画面。

## 五、交互修正

- 视图永远 168dp 高，但**收起时上方 132dp 的触摸直接返回 false**，交给画布（否则捏合/拖动被吃掉）。
- 点击收起行 → 展开；展开后只有 `▾` / `× ABORT` 两个文本热区响应。
- 双击左下 64dp 仍可切 HARNESS²（不写进 UI）。

## 六、交付

| | |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8ab-arm64-v8a.apk`（= `SpektraLab-dev.apk`） |
| 大小 | 29,448,623 B |
| SHA-256 | `3d70c0bad6658b3a105fba552b8c7190c0e06722898ac71fabfc2841289ab71b` |
| 版本 | 953 / 1.7.8ab |
| dex | `246a55bf5939bfdc48116e1ead00550f` |
| host | `e3f4c1a3d659904c797a3777acac5f51`（未动） |

- 对齐/签名/契约 19/19/审计 464<490；`HudProbe` 未进包。
- 离屏预览：`/sdcard/Download/hud9-expanded.png`、`hud9-collapsed.png`、`hud9-overlay.png`、`hud10-glow.png`（2× 看辉光）。

## 七、未验证

- 真机：逐字节拍的观感、`setShadowLayer` 在 Adreno 上的实际泛光、展开 260 ms 曲线、band 激光与画面叠加的可读性。
- FOTU 仍无 ×（host 的 `fh_cancel` 在带边界检查，但没有验收过中断后的文件语义）。
