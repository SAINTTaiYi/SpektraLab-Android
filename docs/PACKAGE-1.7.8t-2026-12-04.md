# 1.7.8t / 945 — 「整个屏幕暗下来」：HDR 预览默认关

日期：2026-12-04
基线：1.7.8s / 944（29,448,623 B）
交付：`/sdcard/Download/SpektraLab-1.7.8t-arm64-v8a.apk`
大小：29,448,623 B
SHA-256：`28bf00d974d8fed82aeba86a875f98c12d6d3efd2538806c3bc30333af93263a`
签名：v2 + v3，证书 `ecb8a401…`；`zipalign -c -P 16 4` 通过

## 症状

v1.7.8h / 933 用户反馈「进入 app 后整个屏幕都暗了下来」。截图里：纸白面板变成中灰、顶栏蓝变成深蓝、文字发灰；但缩略图（Bitmap）颜色正常、自绘直方图的白底正常。用户实测：**关掉 HDR 就恢复正常**。

## 根因

`MainActivity.hdrPreviewPref()` 的默认值是 **true**：

```java
getBoolean("hdr_preview", true)
```

于是 `applyWindowColorMode()`（每次 `onResume`）在设备报告支持 HDR 时执行：

```java
getWindow().setColorMode(ActivityInfo.COLOR_MODE_HDR);
```

整个 Activity 窗口进入 HDR 容器。系统会把窗口里所有 SDR 内容（View 背景、文字、线条）按 HDR 容器的亮度映射重新合成——整体压暗；只有画布上的 FP16 位图保持高光。所以「面板灰了、缩略图还鲜艳」，用户第一眼读作「屏幕坏了」。

这不是导出、也不是 gain map：HDR 导出只影响文件；这里被改的是**窗口的 color mode**。

## 修复

1. **HDR 预览默认关**，并且换 key：
   - `ui` / `hdr_preview` → `ui` / `hdr_preview2`，默认 `false`。
   - 旧默认值从未落盘，所以大多数用户改默认就够了；换 key 是为了让**曾经手动开过**的人（磁盘上有 `hdr_preview=true`）也回到能用的首屏——想开的人在设置里重新开。
2. 设置里「HDR 预览强度」的说明加一句：
   > 开启后窗口进入 HDR 模式：面板、文字这些 SDR 内容会被系统按 HDR 容器映射，会暗一截——这是屏幕上看高光的代价。
3. 顺带把 `themes.xml` 的 `android:forceDarkAllowed` 设为 `false`。app 的深浅色是设置里的 `ui`/`dark`，不跟随系统，也没有 `values-night`；targetSdk 36 下系统深色模式会再叠一层 force dark。**这条不是本次根因**（用户实测关 HDR 恢复），但它是同类「面板变灰、Bitmap 正常」症状的另一个来源，一起堵掉。

## 验证

- `classes.dex` 1,652,956 B；`hdr_preview2` 在 dex 中。
- 11 库闭合、67 SPIR-V、v2+v3、16 KiB 对齐。
- 金标 `913ed9890ef57520` 不受影响（只改 Java + theme）。
- 契约 19/19、审计（待补跑）。

## 未验证

未装包。**请用 945 验证**：首次进入应为正常纸白色（SDR）；设置 → HDR 预览强度 → 开启后应能复现「界面变暗、画布高光更亮」，关掉即恢复。
