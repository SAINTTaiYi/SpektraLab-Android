# SpektraLab 1.7.8gl（1119）· 批量导出下「显影 / 实况」重新置灰并说明

本地交付，**未发版、未 push、未装真机**；只改 Java 与 AndroidManifest（版本号）。

## 一、报告

群聊截图（星期四 01:39）：
- 「批量导出时，选择显影，然后点击导出时，完全没有反应」
- 「导出单张时，选择显影，就可以导出」

## 二、根因

- 导出面板在 1.7.8eg 换成 `ExportSheetV6` 后，旧面板里给 `exportBatchSel` 赋值的两处代码被一并删除。
  字段留在 `MainActivity` 里永远为 `false`，于是 `exportFormatAvailable("dev")` 只问 `developLiveAvailable()`，
  在批量范围下也返回 true：**「显影」没有被置灰，还是可以选中**。
- 点「批量导出」后：`startSheetExport("dev", "full", true, keys)` → `startBatchExport(...)` 第一道门
  `if ("live".equals(format) || "dev".equals(format)) return;` 静默返回 → `startSheetExport` 返回 false →
  面板把进度页藏回去，**全程没有一个字**——就是「完全没有反应」。
- 单张路径不走 `startBatchExport`，所以「导出单张时，选择显影，就可以导出」。
- 1.7.8cp 的 v6 设计说明原本写着「批量下 实况照片 / 显影 置灰」（不是新限制：这两者要写动图）。
  换表时把 batch 状态这条线漏掉了，是 1.7.8eg 起的回归。

## 三、修复（只改 Java，不改引擎）

- `ExportSheetV6.Host` 的 `formatAvailable(id)` / `formatWhy(id)` 改为带 `boolean batch`；
  `ExportSheetV6.fmtOk()` / `pick()` 把本面板的真实 `batch` 状态传进去（不再经过一个永远 false 的宿主字段）。
- `MainActivity.exportFormatAvailable(id, batch)` / `exportFormatWhy(id, batch)` 按参数判断：
  `batch && ("live"|"dev")` 返回 false；`exportFormatWhy` 仅对 live/dev 说
  「批量导出暂不支持实况照片，请切回单张」/「批量逐张冲洗，写不了动图与显影动画」，其他不可用格式仍落到自己的原因。
- 删除已死的 `exportBatchSel` 字段与所有赋值。
- `startSheetExport`：`exportFormatAvailable` / `exportSizeAvailable` 拒绝时 `showInAppToast(...why)`，不再静默 false。
- `startBatchExport` 的 `live/dev` 门：从裸 `return` 改为 `showInAppToast(exportFormatWhy(format, true)); return;`（兜底）。
- 切到批量：`clamp()` 把 `dev` 选中回退 `jpeg`；`dev` / `live` 单元格禁用，点它提示原因。
  切回单张没有共享状态残留，`exportFormatAvailable` 仍按单张的 `developLiveAvailable()` 判断。

## 四、门禁

- `bash app/build/build-dex.sh`：全树 javac + d8 成功，`classes.dex` **2,430,132 B** md5 `ba7bff88aa2473dd8f9675f466f0db04`。
- `bash build-apk.sh`：check-libs 12 库全解析、67 SPIR-V、16 KiB 对齐、apksigner verify 通过；
  `aapt dump badging` → versionCode **1119** / versionName **1.7.8gl**。
- `scripts/audit.py`：9 条全绿（swallowed **489 / 490**）；`tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- 两树源码一致：`MainActivity.java ffba5af296d5eb0fb4fa93e7dfe0a544`、
  `ExportSheetV6.java eec8692e7127b22cbacdc7ac54702d96`。
- 无真机（无 adb）：批量面板的置灰观感、点按提示、单张→批量→单张来回切换待真机点一遍。

## 五、交付（本地）

- `/sdcard/Download/SpektraLab-dev.apk` = `/sdcard/Download/SpektraLab-1.7.8gl-arm64-v8a.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **31,915,105 B**，SHA-256 **`cf0c1c75743f008ea274f66970862eef13b8d93361b4217d6eb165198bf8eb8a`**
- 已归档 delta base：`~/spk-debug/delta-bases/1.7.8gl.apk`
