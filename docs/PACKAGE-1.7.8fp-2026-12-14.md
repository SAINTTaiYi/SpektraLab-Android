# 1.7.8fp / 1097 — 不选胶片时「原图全尺寸」导出的是画布预览尺寸

## 一、症状与判据
导入 RAW，不选引擎和胶片，导出面板选「全尺寸」→ 得到的 JPG 是画布预览尺寸
（2048 长边，12 MP 的机器上 **1536×2048 = 3.15 MP**），而面板上写的是「原图全尺寸 · 12 MP」。

## 二、根因（代码可证）
`exportImage` 在 `showingOriginal || filmStock == null` 时整条走 `exportOriginal`：

```java
} else if (beforeBitmap != null) {
    // A raw's 原图 *is* the engine's source frame, and that
    // only exists at working size ...
    bmp = beforeBitmap.copy(Bitmap.Config.ARGB_8888, false);
}
```

而 `beforeBitmap` 来自 `exportSourceBitmap(session, 0.0)`，里面写死的是
`source.exportSource("live")` —— **live 档**。引擎里 live 就是画布这一档（2048 长边），
所以「原图」= 画布所见，导出就是 3.15 MP。`exportFullSub()` 读的是文件，两个数字从来不一致。

## 三、改法（只改 Java）
1. `exportSourceBitmap(Session, double)` 变成 `exportSourceBitmap(Session, double, String tier)`
   的重载；旧签名保留并委托 `"live"`（其余调用点不动）。
2. 新增 `rawOriginalAtFileSize()`：用 `openRawSession(path, params, 0, 0)`（不设上限）按**文件自身尺寸**
   解码开会话，再取 `exportSource("full")`；参数与导入一致（ProPhoto 输入、sRGB 输出、
   沿用 `wbUserMul`、相纸名照旧），不请求任何胶片。
3. `exportOriginal` 的 RAW 分支改用它；**打不开就退回画布帧**，并且 `rawWorking` 让提示行写
   「RAW 工作尺寸」，不再把缩过的图叫全尺寸。失败原因进 `export-original` 日志与 `rawOriginalRefused`。

## 四、实测（引擎探针，包内 `.so`，`~/spk-debug/rawfull/probe`）
```
12 MP  s24_12mp_jxl.dng :  decode 860 ms · open 365 ms
    live    1536x2048  (3.15 MP)   ← 旧路径写出来的就是这个
    preview 2550x3400  (8.67 MP)
    full    3000x4000  (12.00 MP)  ← 现在写这个，59 ms
50 MP  s24_50mp_jxl.dng :  decode 3333 ms · open 579 ms
    live    1535x2047  (3.14 MP)
    preview 2549x3400  (8.67 MP)
    full    6112x8152  (49.83 MP)  ← 947 ms
```
三档的均值一致（12 MP：362.0/366.3/322.5），说明只是分辨率不同、显示规则相同。

## 五、代价与边界
- 全尺寸路径要**再解一次 RAW**（解码 0.9–3.3 s + open 0.4–0.6 s；`RawDecodeCache` 命中则更快），
  峰值 ≈ 引擎平面 + `int[]` 4 B/px + Bitmap 4 B/px + 写出器 8 B/px：12 MP 约 300 MB、50 MP 约 1.4 GB。
- 打不开/放不下时退回画布帧并注明「RAW 工作尺寸」——**不再静默**，也不假装是全尺寸。
- 只改 Java：`.so` 与 1096 逐字节相同（`libraw.so` `8c67d26c…`、engine `57c5d61c…`），
  所以 Z50 金标不会动（`913ed9890ef57520` 这一版没有重跑，判据是包内 `.so` md5）。
- 未装真机：手势/进度文案/相册写入仍需实机点一次。

## 六、交付
- `/sdcard/Download/SpektraLab-1.7.8fp-arm64-v8a.apk` = `SpektraLab-dev.apk`，**31,308,897 B**，
  SHA-256 `36122f13f78d25c8bb95783bd54c790a536e219bacd6bc94930ef1328cd58b0b`，**1097 / 1.7.8fp**，
  v1+v2+v3、16 KiB 对齐、证书 `ecb8a401…`（可覆盖 1096）。
- `classes.dex` 2,363,600 B `e51b2d3339faad4d6286546c1b859008`（+1,476 B，只有 Java 变）；
  其余 12 个 `.so` 与 1096 相同。
- 字节码自证：dex 里存在 `rawOriginalAtFileSize`、`raw file-size session`、`raw file-size refused`。
- audit 489<490、contract 19/19。
