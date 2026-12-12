# 1.7.8cm / 1016 — 移除软件内的导出灵动岛

## 要求

「删除导出和批量导出时软件内的灵动岛」。

## 做法

`ExportIsland`（1.7.8ca 起，浮在 `uiRoot` 最上层的那块 168 dp 卡片）不再创建：

- `buildUi()` 末尾的 `installExportIsland()` 调用去掉。`exportIsland` 恒为 null，
  所有 `islandSingle* / islandBatch* / setDark / containsScreenPoint` 调用都走已有的
  判空短路，不需要逐处删除。
- 类本身留在树里（`ExportIsland.java`），`installExportIsland()` 也保留未调用——
  与 `RenderHudView` / `TileScanOverlayView` 同样的处理，将来要恢复只改一行。

## 批量导出恢复原来的进度面板

1.7.8ca 为了给岛让位，批量启动时把 `exportProgressOverlay` 建好却立刻置 GONE，
进度只在岛上。删岛后必须把这块还回来，否则批量变成「看不见进度、也停不了」：

```java
beginExportProgress(picks);
// 这一行删掉了：
// if (exportProgressOverlay != null) exportProgressOverlay.setVisibility(View.GONE);
```

面板本身一直带着逐帧列表、百分比和底部的「取消导出」（`exportProgAction` →
`stopBatchExport()`），底栏的「停止」胶囊（`abortBatchPill`）也仍在。

## 单张导出

`beginIslandSingle()` 返回 0，`islandSettle(0)` 直接返回。单张导出保留
`showBusy("EXPORTING")` 那块忙碌板与 fotufilm 自己的计时 ticker，与 1003 之前一致。

## 没动的

- **系统通知**（`ExportService`：常驻通知、ColorOS/HyperOS 胶囊、Android 16 Live
  Updates）不在 app 窗口里，未改。批量/单张仍有它。
- `ExportService.progress(ctx, n)` 的计数照旧。

## 已知退化（诚实记录）

1. **系统的实时百分比不再更新**：`ExportService.progressPct()` 原来只由岛的回调
   （`islandPercent`）驱动。删岛后胶囊退回到计时 + 计数，没有 0-100 %。
   若要补，应在 `batchItemFinished` 里按 `(success+failed)/total` 调一次。
2. **批量暂停入口消失**：`pauseBatchExport()` 只挂在岛上。现在批量只能取消
   （面板按钮 / 底栏「停止」），不能「本张完成后暂停」。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8cm-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,735,237 B**，SHA-256 `3d9c0d55473bac302c328df1e36aa89317909bbd5b6a73111efa4fbffd2e0146`
- 1016 / 1.7.8cm，两棵树 manifest 一致
- `classes.dex` md5 `33b569da5f9311cc60f2ad2e45b61aae`
- `libfotufilmhost.so` `beabd12e…` 与 1015 逐字节相同（只改 Java）
- 下载目录只留 `dev.apk` 与这一个版本号文件（1.7.8cl 已删）
- 审计 467 < 490；备份 `~/spk-debug/dev-1016.apk`

## 未装包验证

判据：单张导出时屏幕上没有那块顶部卡片，只有「EXPORTING」忙碌板；批量导出时
出现全屏队列面板（每帧一行 + 百分比 + 取消导出），完成后照旧弹问题列表（若有）。
