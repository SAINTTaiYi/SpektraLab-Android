# 1.7.8eu / 1076 — 「一直反复导出」= SPTV 水印只在文件上，自检拿位图当参考

报告号 **SL-261212-F2E7**（1.7.8et / 1075，Adreno 825）。同一张照片 23:18 两次、
23:28 两次，导出写了又删，用户点了三次「导出」。

## 一、日志长什么样

```
15:28:47.836 export-corrupt | canvas NCC 0.749 gap 15.9 rows -1 at 4848x3632 tier=full overscan=false ref=print — retrying
15:28:47.889 heal | export-corrupt x1: second attempt on a fresh session (nothing to borrow)
```

`NCC 0.749 / gap 15.9` 与 **SL-261212-6A16** 的四个数字完全相同。
前两次诊断（6A16 判「裁切前后不同源」、35A8 判「画布在冲印前」）都是错的。

## 二、真正的根因：水印画在 Canvas 上，位图上没有

- 画布：`compare.setSptvPainter((cc, ww, hh) -> { if (sptvOn) SptvWatermark.draw(cc, ww, hh, …); })`
  —— 画在 **Canvas** 上，`lastRenderedBitmap` 里没有。
- 导出：`exportJpegMixed` 里 `if (sptvOn) SptvWatermark.drawInto(bmp, …)` —— 画进 **Bitmap**，进文件。
- 自检：`exportMatchesCanvas(file, lastRenderedBitmap, …)` —— 拿**没有水印**的那张当参考。

底部字幕条是亮的（水印），画面是暗的：`meanGap` 必然越过 15.0，NCC 也掉到 0.75。
文件是对的，被删；删了重试还是这张参考，于是再删 —— **无限循环**。

## 三、证据（不靠截图猜）

1. **文件与画布的行签名**（`rowSignature` 的 32 段，同一张 `DSC02895.jpg`、同 `crop 0.8885`）：

   | | 底部四段 |
   |---|---|
   | 用户 23:28 的文件 | `192/196/206  198/204/214  164/157/174  116/103/119` |
   | 我按 export-params 复现（无水印） | `121/102/83  83/65/51  50/39/33  11/15/18` |

   中间 12 段逐字节相同 ⇒ **同一张画面，用户那张底部多了一条亮带**。

2. **同机 01:54 的成品**（`SpektraLab_1797011654561.jpg`，带水印，图里能看到「SPTV 新闻」与
   「文旅融合激发新活力」字幕条）底部是 `194/198/208 202/207/216 166/160/177 120/106/122`
   —— 与 23:28 几乎一致。

3. **把带水印的 01:54 文件与我的无水印画布跑同一个 48 列 NCC**：
   `ncc=0.768 gap=27.1`（我的无水印导出 vs 画布是 `1.000 / 0.6`）⇒ 量级与现场的 0.749/15.9 吻合。

4. **引擎侧排除**：`export-params` 的完整 118 键 JSON 复跑，
   `live 1664 → 1479x1107` 与导出 `4848x3632` 的 NCC **0.997 / gap 0.9**（带辉光、带裁切）。
   同一 session、同一组参数，画布尺寸与文件尺寸本来就一致。

5. **导出耗时对得上 Java 路径**：17.798 → 46.591 = 28.8 s = 渲染约 20 s + `glowInPlace` 在
   4848×3632 上 7.0 s（探针实测 7056 ms）。

## 四、修法

`MainActivity.exportImage` 的像素自检加一条与批量/画框/「冲印前」同级的排除：

```java
final double[] match = (batchExportRunning || pfFramedExport
        || refIsOriginal || sptvOn)
        ? new double[]{-1, -1}          // 不知道 ≠ 有罪
        : exportMatchesCanvas(tmp.getAbsolutePath(), lastRenderedBitmap, refOver, filmStrength);
```

`refLabel` 多一档：`ref=sptv`，以后一眼能认出这一类。
容器检查（`inspectExportedFile`）与行纹测量不变。

## 五、字节码自证（包内 classes.dex 反汇编）

```
6548: getfield  batchExportRunning    6552: ifne 6572
6555: iload     35 (pfFramedExport)   6557: ifne 6572
6560: iload     36 (refIsOriginal)    6562: ifne 6572
6565: getfield  sptvOn                6569: ifeq 6590
6572: new double[]{-1.0, -1.0}  →  6608
6590: exportMatchesCanvas(...)
```

## 六、交付

`/sdcard/Download/SpektraLab-1.7.8eu-arm64-v8a.apk` = `SpektraLab-dev.apk`，
**30,931,923 B**，SHA-256 `8a56f408c5e37e546be5f66986c3d80c7bb403d35e3c8e90d10551f5517c504c`，
versionCode **1076** / 1.7.8eu（binary manifest 实测），v2+v3 证书 `ecb8a401…`（可覆盖 1075）。
`classes.dex` 2,289,692 B md5 `21cb38c5c0ed047984e63c4e8e50c57c`；
11 个 `.so` 与 1075 逐字节相同（engine `49dde6be…`）。

**未装包验证**（本机无 adb）：真机判据 —— 开「SPTV 水印」导出一次，
`boot.txt` 里应出现 `export-corrupt … ref=sptv`（如果还有别的理由）**或直接成功**，
文件留在相册、不再反复重来。
