# 1.7.8k / 936 — 左上角字标显示不全

## 症状

相册页 header 只显示 `spektra`，`lab` 不见了。

## 根因

`Library.Wordmark` 复制的 10 条 path 是**开屏的两行字标**（`Splash.java:312` 注释写明：
`spektra / lab，viewBox 0 0 412 204`），但 `Wordmark` 把 viewBox 写成了 `596 × 118`。
`lab` 三条 path 的 y 是 108–197，超出 118 的盒高，被 View 裁掉。

## 修法

在 `PATHS` 构建时，对第 8–10 条（`lab`）做一次变换：按 `S` 的 cap height 缩放
（70 / 88 = 0.795），基线上移到 93，左沿平移到 `a` 右沿 + 12（414.3）。
一行 `spektralab`，与 `spektra` 的 cap height 齐平，右沿 540 < 596。

## 验证

离屏渲染 header 放大 2×：`/sdcard/Download/lib2-header-zoom.png` —— `spektralab` 完整，`l`、`a`、`b`
与 `spektra` 同基线，无截断。

## 包

`/sdcard/Download/SpektraLab-1.7.8k-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 41,870,624 B，SHA-256 `b5c2cec4501ff7ac2e89cf0b18d9e6ad28e963b51d6d36a278e6567659031634`
- 936 / 1.7.8k，同证书，align ok；dex 变了，`assets.id` `3a09e78c…` 不变
- 两棵树 `Library.java` md5 `d3899c8f05405896b99b03037c91afbf`
