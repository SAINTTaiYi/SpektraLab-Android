# SpektraLab 1.7.8z (951) — HUD 按网页原型重做外观

本地开发包，未发版。构建 2026-12-05 02:41。依据 `/sdcard/Download/SpektraLab v1.7.8r 长耗时 RAW 分块渲染与高速遥测原型.html`。

## 一、按原型改了什么

1. **阶段列编号**：`✓ 01 PREPARE · ✓ 02 EXPOSE · ✓ 03 DEVELOP · ● 04 PRINT`（FOTU 为 `01 DECODE / 02 DEVELOP / 03 ENCODE`），图标 + 8.5 px 名字 + 2 px 条，条下面是 `white/10` 轨道。
2. **常驻条**：`01/04` 改成**色块徽章**（accent 20 % 底 + 40 % 边），不再是 `[SPK 01/04]`；feed 9 px、百分比 9.5 px semibold、玫瑰色 `×`、底部 2 px 进度条带空槽。
3. **控制台**：高度 185 → **170 dp**；代码视口是 `black/35` 的**内嵌深色块**，5 行 9 px、行距 2 px；活动行用**向右淡出的绿色渐变**（`#22C55E` 16 % → 4 % @80 % → 0，预建 `LinearGradient`）而不是整条实心，左侧 2 px 绿线。
4. **指标行**：`BAND 3/8`（青）+ `NODE 71/118`（SPK）/ `PHASE DEVELOP`（FOTU）+ 右对齐 `ETA ~44s`。
5. **按钮**：`[ 收起视口 ]` 幽灵描边；`[ 中断渲染 ]` 玫瑰 15 % 填充 + 35 % 边 + `#FDA4AF` 字。修掉一个 alpha bug：`setColor(0x26…)` 后 `setAlpha(255)` 把 15 % 覆盖成了**实心大红**。
6. **代码行号**改回 slate-500（原型如此），不再用琥珀。

## 二、顺带修的两个真问题

- **照片叠盖住条**：`shelfHandle` 是 `canvasColumn` 的子视图，收起时正好落在条的位置，且每次 `applyShelfFold` 都会把它重新显示 —— 只在 reveal 时隐藏不够。现在 `applyShelfStack` 里以 `telemetryRevealed` 为准一直 GONE，收起后还原。
- **日志重复**：同一次导出里出现 `DECODE, DEVELOP, DECODE, DEVELOP`（host 调用重启会重置 phase）。现在每个阶段名在一次渲染里**最多打印一次**。
- 导出期间不显示画布扫描层：导出会清空/盖住画布，空蓝底上的网格是噪音。

## 三、刻意没做的（原型里有，我们没有可信数据源）

- `VRAM 0.62/2.0G`：引擎不暴露显存占用，不编造；该位置给真实的 `NODE`/`PHASE`。
- `37°C`：没有统一的温度 API，跳过优于显示一个错误的数。
- `backdrop-blur`：Android 实时高斯代价高，用 90 % 不透明底色替代。

## 四、交付

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `/sdcard/Download/SpektraLab-1.7.8z-arm64-v8a.apk` = `SpektraLab-dev.apk` | 29,448,623 B | `fea79deeb07e00b7d7de9ac4d6ce205b2a41894454a79c682985bd5e658f71c8` |

- versionCode **951** / versionName **1.7.8z**；dex `cd8890c736b6c163d49e3dd8ea8a4490`；host `e3f4c1a3…`；证书 `ecb8a401…`；align/签名/11 库/契约 19/19/审计 465<490 全过。
- 离屏预览：`/sdcard/Download/hud4-fotu.png`、`hud4-spek.png`。
