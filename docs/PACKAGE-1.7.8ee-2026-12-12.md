# 1.7.8ee / 1060 — 设置页滚动的两个真根因

本地交付；未装真机、未发版、未提交。

## 1. 包

- `/sdcard/Download/SpektraLab-1.7.8ee-arm64-v8a.apk` = `SpektraLab-dev.apk` = `app/build/SpektraLab-complete.apk`
- **31,210,451 B**，SHA-256 `ea86d9c8990a8cead59103ccadbac8383efdfc0d9b00e5670aafc1a47ba41265`
- `classes.dex` md5 `e14ead33ed5205713b5d9301ed4a675a`（包内 `classes.dex` 同 md5）
- `aapt`: 1060 / `1.7.8ee`；`apksigner`: v2+v3；审计 484 < 490；契约 19/19
- 11 个 `.so`、`fotufilm/assets.id` 与 1.7.8ed 相同

## 2. 根因一：整数位移，每帧进 1 px 还偏 20 %

`PaneScroll` 的位置是 `int pos`，每帧 `scrollByPx(Math.round(dy))`。

120 Hz、手指 300 px/s 时每帧是 **2.5 px**，`Math.round(2.5)` 恒为 3：

| 帧 | 旧（int + round） | 真实 |
|---|---|---|
| 1 | 3 | 2.5 |
| 2 | 6 | 5.0 |
| … | … | … |
| 12 | **36 px** | **30 px** |

12 帧多走 6 px（**+20 %**），120 帧 360 vs 300。所以它不只是「抖 0.5 px」，是**滑得比手指快 20 %，且每帧在 2/3 px 之间交替**——文字边缘每帧跳一次，这就是「跳帧 / 不跟手」。

修：`posF` 改为 `float`，`scrollByPx(float)` 不再取整，`setTranslationY(-posF)` 由 HWUI 做亚像素采样；**松手、fling 结束、clamp 时 `snap()` 回整像素**，静止页面仍然清晰。

## 3. 根因二：1.7.8eb 的硬件层套在了 4 屏高的页面上

设置根页约 60 行 ≈ 4 个屏高（1080 × ~10,000 px ≈ **43 MB** 的单张层）。1.7.8eb 给内容无条件 `setLayerType(HARDWARE)`，本意是「拖动只重新合成」，但一个 4 屏高的单层在每帧合成时反而更吃带宽，而且大层在部分驱动上会被 HWUI 丢弃 / 反复重建。

修：**只在内容 ≤ 3 屏时启用硬件层**（根页不再设层，靠每帧只画 12 行可见行 + 浮点位移；外观/诊断/许可这些短页仍保留层）；层类型变化时记一条诊断：

```
settings-scroll  pane h=<内容高> vp=<视口高> layer=hw|none
```

用户点「导出最近的步骤」时这条会一起上传，下次报障能直接看出跑的是哪条路。

## 4. 顺带

- `scrollToPos` 不再显式 `invalidate()`：`setTranslationY` 自己会标脏，之前每帧把整屏又标一次。
- fling 从 `ofInt` 换成 `ofFloat`，与拖动同一套浮点位置。

## 5. 边界

- 未装真机，滚动的观感需要实机确认；判据是慢动作录屏（120 fps）看文字边缘是否还每帧跳动，以及「滑 300 px，内容是否正好走 300 px」。
- 如果仍然跳，下一步是**分块层**：把内容按 ≤1.2 屏切成若干块，各自一个硬件层，滚动时只平移各块。方案已备，但会改 `body` 的 View 树，所以先看这一版的实测。
