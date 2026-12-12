# SpektraLab 1.7.8cx / 1027 — 批量导出卡在「1 / 4 · 0% · 冲印中」，取消按不动

## 一、交付

- `/sdcard/Download/SpektraLab-1.7.8cx-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,784,389 B**，SHA-256 **`d0f1547c7b428c4c754901e4d169c202f0d80a00689765530f6fb85513c30010`**
- `classes.dex` 2,115,724 B md5 **`0bf30f93b8606489b488591fffd41170`**（包内与 build 逐字节相同）
- versionCode **1027** / versionName **1.7.8cx**，两棵树 manifest 同步
- 11 个 `.so` 与 1026 逐字节相同（纯 Java）
- 证书 `ecb8a401…`（v2+v3，可覆盖 1026）
- **未装包、未发版**

## 二、照片没被重导，是面板没有被告知「结束」

`/sdcard/Android/media/app.spektralab/boot.txt` 的原始时间线（epoch ms）：

```
1796855441712  export panel v6: … picks=4/4
1796855518828  export: SpektraLab_1796855479730 … 141681.jpg   ← 第 1 张写完
1796855564839  export: SpektraLab_1796855522971 … 136791.jpg   ← 第 2 张
1796855627693  export: SpektraLab_1796855568836 … 126382.jpg   ← 第 3 张
1796855682520  export: SpektraLab_1796855631679 … 120524.jpg   ← 第 4 张（06:34:42）
1796855686960  live: no motion xmp · mmexport…141681.jpg       ← 4.4 s 后
1796855687492  fotu: dev cinestill800t/crystal-archive edge=1664 grain=true tag=p
```

**只有四条 `export:`**，之后那条是 `tag=p`（预览）—— 也就是说：**没有第二次导出**。4.4 秒后画布回到第 1 张，是 `finishBatch` 末尾那段「把画布还给批量开始前那一帧」的代码（`requestFrameOpen(home)`，`home` 就是第一张），`tag=p` 说明它只 develop 了一张预览。从屏幕上看，它和「又从第一张开始导出」长得一模一样。

真正坏的是**进度页没有人收尾**：

```java
// Batch 完成 → finishBatch()
batchRun = null;  batchExportRunning = false;  islandBatchFinish(run);  hideBusy();
…  exportBatchProblems = …;  exportPanel.setCancelable(true)…
// ← 到 1.7.8cw 为止，这里没有 exportSheet.settle(...)
```

而进度页的轮询是这么写的：

```java
final int[] bs = host.batchStats();          // batchRun == null → null
final int total = bs == null ? max(1, progKeys.size()) : bs[0];
final int ok = bs == null ? 0 : bs[1];       // → 0
…
if (progBatch && doneFiles >= total && remaining == 0) settle(…);  // 0 >= 4 永远 false
postDelayed(progTick, 64);                    // 于是永远轮询下去
```

⇒ 停在 **`1 / 4`、`0%`、`01 冲印中`、按钮还是「取消冲洗」**，秒数照涨（231 → 258 秒）。点它 → `onProgressAction()` 先把按钮改成 **「正在停止…」** 并禁用，再 `cancelExport()` → `stopBatchExport()`：

```java
final BatchRun run = batchRun;
if (run == null) return;      // ← 已经结束了，直接返回，什么都不回话
```

按钮就永远停在「正在停止…」。

## 三、改了什么（四处）

1. **`finishBatch` 必须告诉面板**（`MainActivity`）：算出 `allOk = failed==0 && !stopping && remaining==0`，然后 `exportSheet.settle(allOk, why)`；`why` 用真实数字，例如 `已停止 · 已写入 3 张，0 张失败`。
2. **「没什么可停」也要有回话**（`MainActivity.stopBatchExport`）：`batchRun == null` 时不再静默 return，`statusText` 写「导出已结束」并 `exportSheet.settleDead("导出已结束")`。
3. **`settleDead(String why)`**（`ExportSheetV6`）：面板没了 run 也不许永远转圈 —— 停轮询、`progDone`、标签 `STOPPED`、说明行写原因、按钮回 **完成并返回** 并重新可点、`setLocked(false)`。
4. **轮询的兜底**（`ExportSheetV6.tickProgress`）：`progBatch && batchStats() == null` 直接 `settleDead("导出已结束")`。
5. 顺带两条诚实性修正：`settle(ok=false)` 不再把**所有**行盖成「失败」（已写进去的会被冤枉），只在 `ok` 时统一盖「完成」；用户亲手按的取消，标签是 **`STOPPED`** 而不是 `FAILED`。

## 四、验证（`~/spk-debug/batchsheet/`，包内真类 + 假 Host）

`BatchSheetProbe` 用真 `ExportSheetV6`、真字体，假 Host 让 `batchStats()` 返回 `null`（就是设备上那一刻），六个状态：

| # | 动作 | 按钮 / 标签 / 说明 |
|---|---|---|
| 1 | 页面刚起来 | `取消冲洗` / `DEVELOPING` / `已用 0 秒` |
| 2 | **run 已消失，轮询一次** | **`完成并返回` / `STOPPED` / `导出已结束`** ← 本次修复 |
| 3 | 再轮询一次 | 同上（幂等，不重复 settle） |
| 4 | 按「取消冲洗」 | `正在停止…`（禁用） ← 用户卡住的那一屏 |
| 5 | 收尾 settle(false, …) | **`完成并返回` / `STOPPED` / `已停止 · 已写入 3 张，0 张失败`** |
| 6 | 正常全部写完 | `完成并返回` / `COMPLETED` / `已写入系统相册` |

日志 `/sdcard/Download/updshots/batchsheet.log`。

## 五、边界

- **没装真机**：这里的验证是「同一个类 + 假 Host 的状态机」，不是真批量。真机上还要点一次四张的批量（约 4×60 秒）确认收尾与「回到原帧」。
- 批量本身的耗时、写文件、去重都没动；`exportBatchProblems` 的失败弹窗仍在「完成并返回」之后弹。
- 这条 bug 从 **1019（导出弹窗 v6）** 就存在：批量的收尾从来没有调过 `settle`，只是以前没人跑到「批量 + 弹窗」这条路上。
