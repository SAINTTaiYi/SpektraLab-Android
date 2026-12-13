# PACKAGE 1.7.8fi / 1090 — 导出被自检误杀（SL-261213-55BD）

日期 2026-12-13 17:59

## 现场（D1 实证，1.7.8ep / 1071）
```
07:29:12.386 export-verify | row ok · 10565778 B · 42578
07:29:12.388 export | landed pictures .../42578 SpektraLab_1797146952354.jpg
07:29:12.887 export-corrupt | canvas NCC 0.794 gap 18.9 rows -1 at 5296x3524
                             tier=full overscan=false ref=print — retrying
mixed: yes
```
文件已经写好并进相册，是自检把它判坏、删除、重试（同一路径），最后报「画面是坏的」。

- **NCC 0.794**：构图相同（阈值 0.55；不同取景是 0.35 级）。
- **gap 18.9**：亮度差 19 级。
- **`ref=print` + `mixed: yes`**：文件混了胶片强度，参考却是「纯成片」——
  717 步里**没有一条 `strength` 行**，`strengthSrcBitmap()` 一直是 null
  （画布叠加源要 `beforeBitmap`，那张图在换帧/删帧后被清空）。
- **辉光**：同一帧 `glow | applied 5296x3524 ... in 2872 ms`，画布是 1792x1192。
  `lrglow` 的金字塔按像素数选层（`chooseLevel`），两个尺寸的 halo 不是同一张 ⇒
  19 级差里也有它。

## 改法（MainActivity）
1. `exportJpegMixed`：`mixSrc` 只在 `strengthMixActive()` 时计算。
   100% 时不再谎报 `lastExportMixed=true`。
2. `exportMatchesCanvas`：**没有混合参考时不再判亮度**（原来只在 `diluted` 时放过，
   1071 这个 case 漏了）——`if (noOverlay) return {ncc, -1}`。
3. `exportImage` 自检：`lastExportMixed && refOver == null` ⇒ 完全不判像素
   （`ref=mix-missing`）。
4. 辉光开启 ⇒ **只跳过 gap，NCC 照判**（结构仍能抓真坏图）。
5. `requestStrengthSource` 的沉默分支补 `strength | overlay: no source bitmap`。

## 交付
`/sdcard/Download/SpektraLab-dev.apk` = `SpektraLab-1.7.8fi-arm64-v8a.apk`
**30,997,601 B**，SHA-256 `464b35acd5d116e5e1d57cc1818472b27c3b8508668e83be078557c27374c245`
1090 / 1.7.8fi，`classes.dex` 2,355,816 B md5 `a400f3d01d7c8c0d7c84d2ecd1624c0f`。
11 个 `.so` 与 1089 逐字节相同（纯 Java）。
audit 488<490、contract 19/19、v2+v3。

## 边界
- 未装真机。
- 真坏图（引擎平缓冲）在无辉光、无混合时仍会被删；有辉光时只剩 NCC 与
  `inspectExportedFile` 的平幅/行纹判据。
- 画布侧的混合源缺失没有修（只在日志里说出来）——它需要一次文件解码，
  不想在 UI 线程做；导出侧不再因此误杀。
