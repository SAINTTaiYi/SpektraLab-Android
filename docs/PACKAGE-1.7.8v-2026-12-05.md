# SpektraLab 1.7.8v (947) — 渲染遥测 HUD（画布状态栏 + 分块扫描）

本地开发包，未发版、未改公告。构建时间 2026-12-05 00:53。

## 一、交付物

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `/sdcard/Download/SpektraLab-1.7.8v-arm64-v8a.apk` = `SpektraLab-dev.apk` | 29,465,007 B | `63cbe927439a98a81c53a334528fb8f19d1c0a55d92ce02b537601b9a3f18a04` |

- versionCode **947** / versionName **1.7.8v**（两棵树 manifest 同步）。
- 证书 `ecb8a401…`，v2+v3，可覆盖安装；`zipalign -c -P 16 4` 通过；`check-libs.py` 11 库闭合。
- 包内 dex `d0299fb790977ea72c7e684b9d168379`（1,681,816 B）= `app/build/dex/classes.dex`。
- 包内 engine `9cf39fbd827433c152ed5d12d564237a`（2,953,480 B）= staging。
- 包内 fotu host `5a21556102213deccfe11ade28175b4e`（未改）。
- 上一版 dev 备份仍在 Downloads：`SpektraLab-1.7.8u-arm64-v8a.apk`。

## 二、做了什么

三层，全部自绘、零第三方依赖（`android.view.View` + `Canvas` + `ValueAnimator`）：

1. **`RenderHudView`（30 dp 常驻条 + 185 dp 控制台）**
   - 常驻条：呼吸点、`[SPK 03/04]` 阶段片、单行实时日志（按 token 上色：关键字紫 / 函数蓝 / 数字琥珀 / 成功绿 / 中止红）、已用/剩余、百分比、展开箭头、红色 `×`、底部 2 dp 进度边。
   - 控制台：四阶段列（PREPARE / EXPOSE / DEVELOP / PRINT，○/●/✓ + 子条）、5 行控制台日志（4 位行号，最新两行带绿竖条与辉光、旧行 55 %）、`NODE / BAND / ETA` 指标行、`收起` 与 `中断渲染` 双按钮。
   - 两套视觉：默认 **LINEAR_BLOOM**（暗房辉光），**HARNESS²**（冰青、去辉光）。**双击常驻条最左侧 64 dp 切换**，写 `ui/hud_harness`。
2. **`TileScanOverlayView`（画布层）**
   - 渲染期在**照片自己的矩形**（`CompareView.imageRectInto`）内画 1 px 坐标网格（>60 MP 用 8×8，否则 4×4）。
   - 分带运行：真实 band 位置的绿色描边 + 14 % 填充 + `[BAND 12/84]` 标签；非分带：顶部到底部的扫描线 + 24 dp 渐隐拖尾。
   - DEVELOP 阶段 6 个琥珀十字准星（装饰性仪器标记，**不声称是高光位置**——引擎不提供）。
   - 完成瞬间 350 ms 白光（0.35 → 0），随后网格/准星/扫描全部撤除。
3. **`RenderTelemetryState`**：状态、环形日志（8 条）、阶段映射、百分比合成、ETA。

### 数据是真的

- **阶段/节点名**：`spk_stage_snapshot`（既有 seqlock，另一线程安全）。
- **计数**：新增 `spk_progress_tick_read`（lock-free 原子量）：`fired/total`、`band/bands`、`cancelled/done`。
  - 分带执行器在每条带开始时发布 `note_band(index,total)`，每执行一个节点 `note_fired()`，每个 run 开始 `add_planned(bands×stages)`；`total` 在读取时取 `max(planned, fired)`，百分比永不超过 100 %。
  - 非导出渲染现在也发布阶段名与计数（原来 `labels = exporting ? … : nullptr`，预览整段显示 "queued"）。
- **中止**：`spk_cancel` 既有 API 接到 JNI（`nativeCancelRender`）。**实测 2600 px 帧、400 ms 时取消 → 533 ms 返回 `st=-7`、`cancelled=1`**（在下一个 band 边界退出，最多等待一条带）。
- **ETA**：`elapsed × (1−pct) / pct`，界面写 `~`。
- **百分比**：`(stage + 当前 run 自身比例) / 4`，单调棘轮；比例在分带时是 `band/bands`，整幅时是 `fired/total`（封顶 0.92）。四个阶段等分是呈现选择，不是测量。

### 交互规则

- **渲染 < 500 ms 完全不出现**（滑杆提交是交互，不是等待）。超过 500 ms 才升起常驻条与画布层。
- 完成后保留摘要 `max(4 s, min(12 s, 用时))`，点一下条或 `关闭` 立即收起，状态脚恢复。
- 中止后常驻条显示 `SIGINT · 引擎在当前带结束后退出`；FOTU 显示 `SIGINT · 结果已丢弃（host 不可中断）`（第二引擎是一次阻塞调用，没有 cancel）。

## 三、没有做（诚实边界）

- **导出路径没接 HUD**。`exportImage` 的会话/错误处理与画布渲染是两套，200 MP 导出的取消要连带改它的失败归因；不做未经 200 MP 真机验收的取消按钮。下一步可接（`exportJpeg` 前 attach、返回后 finish）。
- **FOTU 不能真中断**，只能丢弃结果；文案已明说。
- 未装包：Activity 接线、真实手势、通知/相册、120 Hz 观感均需实机点一次。

## 四、验证

1. **金标**：`fx_test` Z50 NEF = `913ed9890ef57520`，mean 77.03/90.02/86.64（引擎改动后重跑，逐位不变）。
2. **计数器探针**（`~/spk-debug/p0/tickprobe`，同一 API 另一线程轮询）：
   - 强制分带 `SPK_BAND_ROWS=128`：`band=5/11`、`9/11` 移动，结束 `fired=54/54`。
   - 自然：`fired=19/21`（表里两个节点永不触发，所以封顶 0.92）。
   - 取消：见上。
3. **离屏真控件渲染**（`app_process`，真实 JetBrains Mono，393 dp 与 320 dp 两档）：`/sdcard/Download/hud-{collapsed,expanded,done,abort}.png` 与 `hud-s-*.png`。四态、两宽度均无重叠；320 dp 下 `NODE/BAND/ETA` 仍不撞。
4. 审计 `python3 scripts/audit.py`：9 条规则全绿（swallowed **465 < 490**）。
5. 契约 `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
6. 包内自证：dex/engine 的 md5 与构建产物逐字节相同；`HudProbe`（离屏探针）**未进包**（dex 里 0 处）。

## 五、装包后请点这四处

1. 导入一张 ~20 MP 以上的照片 → 看常驻条是否在 ~0.5 s 后升起、日志是否随节点滚动、`[SPK 0x/04]` 是否推进。
2. 拖一次滑杆（快速渲染）→ 应当**什么都不出现**。
3. 渲染中途点 `×` → 画面保持上一帧、状态栏写「已中断渲染」、无错误弹窗。
4. 双击常驻条左端 → HARNESS² 冰青模式；再双击回 LINEAR_BLOOM（重启后保持）。
