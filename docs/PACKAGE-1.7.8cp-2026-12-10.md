# SpektraLab 1.7.8cp / 1019 — 导出弹窗 v6（重写）

本地交付，**未安装、未发版**。日期 2026-12-10。

## 一、产物

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8cp-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 字节 | **30,763,909 B** |
| SHA-256 | **`92776a6dffcf7ce561bbc60c7b6e81f914351d65a61cc12f967ce691a94a5804`** |
| versionCode / Name | **1019 / 1.7.8cp**（两棵树 Manifest） |
| classes.dex | 2,084,132 B，md5 **`0de8a105bbcdd16ea4d351c25cf01f57`** |
| 签名 | `ecb8a401…`，v1 + v2 + v3，`apksigner verify --verbose` 与 `zipalign -c -P 16 4` 在 `build-apk.sh` 里断言通过 |
| 库 | 11 个 `arm64-v8a`，`check-libs` 全部 DT_NEEDED 可解析；67 个 SPIR-V 注册表一致 |
| 未变 | 10 个 `.so` 与 1018 逐字节相同（本次只动 Java） |

## 二、做了什么

### 1. 新文件 `ExportSheetV6.java`（约 1,500 行）

一个自包含的 `FrameLayout`，实现了 v6 原型：

- **零圆角、零卡片、零阴影**：结构只有 1 dp 细线（`#E2E2DC` / `#242429`）。矩阵 = 上 1 dp + 单元格间 1 dp 竖线 + 下 1 dp，通栏铺满。
- **「点亮」代替下划线**：单元格底色 180 ms 从 `cell-unselected` 走到 `cell-selected`，右上角 10 dp 内缩处弹一个 5 dp 方块（240 ms `SPRING`，`0→1.15→1`），**选中项下方没有任何底边**。
- **四段**：01 导出范围（1×2，46 dp）、02 常用格式（2×2）、03 桌面后期（1×3）、04 画质与尺寸（1×3），中间夹引擎遥测微注（左侧 2 dp accent 竖线 + 10.5 dp 等宽）。
- **批量抽屉**：位于 01 之下，280 ms `Archive.EASE` 高度动画；工具条 `当前照片栏 已选 X / Y` + `⊞ 框选` / `清空` / `反选` 三枚描边文字按钮；4 列 1:1 方块、gap 6 dp、上限 186 dp 可滚。
- **两个子视图**：GUIDE（7 条格式说明 + `← 返回导出`）、DEVELOPING（`DEVELOPING / 1 / N` + 百分比 + 2 dp 进度条 + 扫描线缩略图 + 三阶段 + 队列 + 48 dp 动作按钮）。
- **自带 toast**（底部 84 dp）——`showInAppToast` 加在 `uiRoot` 上会被 Dialog 窗口盖住。
- **`SheetScroll` 是自己写的**（translationY + VelocityTracker + fling），因为本机 MIUI 的 `app_process` 里 `new ScrollView` 会读 `Settings.Global` 抛 `SecurityException`；顺带天然没有滚动条。

### 2. `BatchMarqueeGrid` 增加 `setFlat(true)`（v6 观感）

不复制那 650 行手势：只加一个模式开关 + 一段 `drawFlat`。差异：网格高 208→**186 dp**、内边距 8→**0**、长按 220→**200 ms**、已选边框 2→**1.5 dp**、角标 17→**15 dp**、未选从「去饱和 + alpha 107」改成**纯 0.44 不透明度 + 1 dp 细边**、去掉未选格的空方框、帧号改成「白字 + 阴影」而不是底板、拉框两种模式都 1 dp 虚线且**标签写真实增量**（`+0` 是真的会发生的）。

### 3. `MainActivity` 接线（−1,328 行）

删掉了整个旧面板：`ExportCard` / `ExportProgRow` / `MarqueeGlyph` / `ThemeDot` / `buildExportBatchPanel` / `buildExportProgressOverlay` / `beginExportProgress` / `exportProgItem*` / `exportProgFinish` / `refreshExportPanel` / `refreshExportLiveChips` / `setExportHint` / `animateExportHeights` / `exportHintFor` / `exportButtonLabel` / `exportHardwareLine` / `showExportInfo` / `runExportFromPanel` / `measureHeight` / `onUi` …

保留并复用：`exportFormatAvailable/Why`、`exportSizeAvailable/Why`（真实引擎约束）、`exportSourceDims`、`exportEstimateSeconds`、`load/saveExportPrefs`、`clampExportSelection`、`exportFrameForKey`、`exportThumbCache/Pool`、以及 `presetFor/presetAlreadyIn/sameNine/sameText/PRESET_FRAME_KEYS/stripFraming/keepFraming`。

新增 `ExportSheetV6.Host` 的实现（匿名类），以及：

- **`SheetWrite`**（receipt）：单张导出传 `exportImage(fmt, tier, new SheetWrite())`；`batchWritten/batchWriteProblem` 现在也认它，于是**画框与原图这两条从不报告「写好了」的老路径**第一次会说真话。
- **`exportSheetBusy`**：`exportFramed` / `exportOriginal` 跑在自己的线程上、不设 `exportThread`，所以 `exportInFlight()` 在它们运行时是 false —— 旧的「一次只能导出一张」守卫对它们从来没生效，v6 的轮询也会在点下去一帧后就判「没有写入」。加一个显式忙标志。
- **`readyToExport()`**：把守卫与相册权限问在**进度页升起之前**；授权回调 `exportSheet.beginFromHost()` 重新进一次，于是拒绝永远不会留下一个空队列。
- **`cancelSheetExport()`**：批量 → `stopBatchExport()`；单张 → `session.cancelRender()`（引擎在节点边界退）；fotufilm → `FotuFilm.cancel()`（host 在检查点返回 3）。
- **`exportImage` 的 `telemetry.abortRequested` 分支补 `onDone`**：这是唯一一个「返回了但不给回执」的出口，批量会因此永远停在同一项（`work.owns(item)` 不释放）。
- **fotufilm 取消**：返回 3 → `CancellationException` → `已取消冲洗` toast，不再弹「导出失败」。

### 4. 行为变化（有意）

- **单张导出不再关弹窗**：进度页是弹窗自己的子视图（原型要求）。
- **批量导出不再关弹窗**（1016 起 `exportProgressOverlay` 随 `exportPanel.dismiss()` 一起消失，那条进度面板实际从未被看见过 —— 这次它真的在屏幕上了）。
- 窗口保持可关闭：导出是线程，状态栏那条通知继续管它。
- 单张模式下估算用 **1 帧**（旧逻辑读 `pickSet.size()`，一打开就写「~132 秒」）。

## 三、验证

| 项 | 结果 |
|---|---|
| 全树编译 | `javac` 96 个源文件 → **389 个 class，0 错误** |
| 审计 `scripts/audit.py` | 9 条全绿；`swallowed exception` **467 / 490**、`format without Locale` 1 / 1 |
| 契约测试 | **19 passed, 0 failed** |
| 离屏渲染 | `app_process` + 包内真字体（1277×2271 = 393×852@3.25 的 82 %），**8 个状态**：浅色 / 深色 / Ultra HDR 选中 / 批量抽屉（4 of 6）/ 批量空选 / GUIDE / DEVELOPING 37 % / COMPLETED。样张 `/sdcard/Download/v6shots/` |
| 按钮接线 | `cta.performClick()` → 进度页升起（`prog=true`）。离屏**不能**合成触摸：未 attach 的 `View.post` 把 `performClick` 放进 `HandlerActionQueue`，真实窗口里才会执行 |
| 包内自证 | `classes.dex` md5 = `app/build/dex/`；`versionName=1.7.8cp` 在包内 AXML 里；11 库闭合；v1+v2+v3 |

### 离屏渲染抓到的两个真 bug

1. **`setSingleLine(true)` 会打开横向滚动** → 满宽的一行文字（页脚遥测）**一个字都画不出来**，纯 ASCII 也一样。改成 `setMaxLines(1)` + `setEllipsize(END)` 后 6,711 个像素回来了。这一条影响 `text()` 造出来的每一个 TextView（单元格标题恰好是 wrap_content，才没暴露）。
2. **`settle()` 不写 100 %**：完成态停在 37 %。现在「完成」才把百分比、进度条、`N / N` 拉到满 —— 失败保留引擎最后报的位置，那才是真相。

## 四、与提示词的有意偏差（都在报告里，便于回退）

1. **头部没有 ◐ 配色按钮**：原型头部只有 `说明` / `关闭`；主题跟设置走。
2. **`+ 创建预设` 挪到 GUIDE 页底部**（描边 40 dp）。原型的页脚只有「遥测 + CTA」，而这个功能是 986/987 用户明确要的，不能静默删。
3. **实况照片的 `原生动图` / `1440 半价档` 保留成一条紧凑行**，只在「实况照片 + 动图长边 > 1440」时出现（矩阵没覆盖这个控件，删了会丢功能）。
4. **批量下 实况照片 / 显影 置灰**：不是新限制，是真实管线（`startBatchExport` 对这两个直接 return），文案说原因。
5. `showExportInfo` 的整页说明被 GUIDE 取代（旧的 7 条长文案还留在 `en.tsv`，无人引用）。
6. 批量导出面板里的「暂停」没有搬进 v6（岛上才有过）；现在是取消。

## 五、没验证 / 风险

- **没有装包**（本机无 adb）。真机要看的：抽屉 280 ms 手感、单元格按下 0.985 缩放、120 Hz、系统栏颜色、进度页 64 ms 轮询的实际流畅度。
- 触摸只在 `performClick` 层面验过；**没有合成过真手势**。
- fotufilm 的取消**只在检查点生效**（一整幅 develop 可能几十秒后才退）；文案已按「当前这一步完成就停」写。
- 批量导出时若用户关掉弹窗，进度只剩状态栏；再点「导出」会给出「批量导出中 / 停止」。
- `exportSheetKey` 只在单张路径用来判断「是不是这一张写好的」；多张同名文件不影响（键是 uri）。

## 六、怎么看它有没有生效（真机）

1. 打开任意照片 → 导出：应看到 v6 面板（不是旧的四卡片）。
2. `boot.txt`（`/sdcard/Android/media/app.spektralab/boot.txt`）里应有一行
   `export panel v6: clip=… edge=… dev=… film=… paper=… picks=6/6`。
3. 点主按钮后**弹窗不关**，进度页从下方 200 ms 淡入；`DEVELOPING / 1 / 1` 的百分比应当随分带推进，`BAND k / N` 只在真的分带时出现。
4. 完成后按钮变「完成并返回」（accent），点它回到矩阵；把弹窗关掉，导出继续，状态栏仍有进度。
