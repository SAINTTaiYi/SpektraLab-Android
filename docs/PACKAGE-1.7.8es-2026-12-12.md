# 1.7.8es / 1074 — 单张导出的「名字」取错了行；1.7.8er 让它变成了内容错误（SL-261212-0379）

## 一、1.7.8er 是怎么把问题弄糟的

`ExportSheetV6.beginExport()`：

```java
if (batch) keys.addAll(picks);
else if (!tiles.isEmpty()) keys.add(tiles.get(0).key);   // ← 单张永远取“列表第一张”
```

单张导出交给宿主的 key 从来不是「你正在看的那张」，而是**面板列表的第一张**（花）。
1.7.8er 我照着这个 key 去 `requestFrameOpen`，于是：**画布被切成花 → 导出花 → 连胶片/相纸/引擎都套用了花那张的 look**
（截图里 FOTU + CineStill 800T 就是这么来的）。用户「我选的蛋糕、我选的是 SPK」全部被覆盖。

在此之前（1.7.8ep 及更早）导出渲染的其实是画布那张（蛋糕，内容是对的），只是**进度行和缩略图写着花** ——
这才是「缩略图跟导出的不是同一张照片」的真正来历。

## 二、改法（两处）

1. `ExportSheetV6.Host` 新增 `String currentKey()`，`MainActivity` 返回 `sourceUri` —— **画布当前帧**。
   单张导出的 key 改成它；只有它为空时才退回 `tiles.get(0)`。
   于是进度行、`progThumb`、`progLastKey` 全部指向**真正被写的那张**。
2. 1.7.8er 加的那段「先打开面板那张」保留，但 key 正确时 `exportFrameForKey(key) == canvasFrame`，
   **不会重开**（手感不变、引擎/胶片/相纸不会被别的帧的 look 覆盖）；它只剩「key 与画布真的不一致」时的兜底。

## 三、为什么这次能确定

- 面板的 key 来源只有这一处（`beginExport`），`grep` 全树只有 `MainActivity` 实现 `Host`。
- 修完 key 与画布一致 ⇒ `sheetPick == canvasFrame` ⇒ 不再走 `requestFrameOpen`
  ⇒ 不会 applyLook ⇒ SPK/FOTU、胶片、相纸都保持用户选的。

## 四、验证

- `build-dex.sh` 零错误；`classes.dex` 2,289,016 B `116665e36a2bc1aeb40b48f36c5655aa`。
- `scripts/audit.py` 488 < 490；`tools/contract-tests/run.sh` 19 passed / 0 failed。
- 包内 `classes.dex` 与 build 目录一致；`libspektrafilm_engine.so` 仍是 `49dde6be…`（只改 Java）。

## 五、交付（本地，未 push、未发版）

`/sdcard/Download/SpektraLab-1.7.8es-arm64-v8a.apk` = `SpektraLab-dev.apk`，**30,931,923 B**，
SHA-256 `7107ce8f7fc2b5bc9a0a1d1afd3f0a90b643672fced136966709a3b2aeac6af9`，
versionCode **1074** / 1.7.8es，v2+v3 证书 `ecb8a401…`（可覆盖 1071–1073）。

## 六、仍未验

未装真机。真机判据：**在照片栏点蛋糕 → 打开导出面板 → 行里应写蛋糕 → 导出出来的也是蛋糕**，
且引擎那一行仍是 SPK。
