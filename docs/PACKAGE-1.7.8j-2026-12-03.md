# 1.7.8j / 935 — 相册页缩略图加载慢

## 症状

装 934 后进相册页：60 个照片格、12 帧最近编辑、12 个卷行微型条全部是空框，要等很久才一张张出来。

## 两个根因

1. **单线程解码。** `Library.bind()` 用 `Executors.newSingleThreadExecutor()`，84 个 `loadThumbnail`
   排一条队。一张 100–300 ms，最后几张要十几秒。
2. **请求尺寸是显示尺寸的 2–9 倍。** `bind()` 的 `px` 参数写的是 dp 数，被当成像素传给
   `loadThumbnail`：
   - 76 dp 的编辑帧请求 `dp(240)`（780 px，实际 247 px）
   - 28 dp 的微型条请求 `dp(80)`（260 px，实际 91 px）
   - 约 400 px 的照片格请求 `dp(220)`（715 px）
   - 64 dp 的抽屉缩略图请求 `dp(160)`（520 px）

   解码量按面积算是 3–10 倍，LruCache 48 MB 也因此装不下 60 张 715 px 的图，滚动即驱逐重解。

## 修法

- `io` 换成 `newFixedThreadPool(clamp(CPU, 2, 4))`；`onAttachedToWindow` 的重建同池。
- `bind()` 全部按实际显示像素请求：`dp(76)` / `dp(28)` / `dp(64)`，照片格传 `cell`（网格自己的 px）。
- `LruCache` 的 key 含尺寸（`uri|px`），不同尺寸不再互相覆盖。
- `iv.setImageDrawable(null)` 加了「本来就有 drawable」判断，60 个空格不再各触发一次无效重绘。

60 张 400 px 图按 4 B/px ≈ 38 MB，加 12 帧 + 12 微型 ≈ 41 MB，48 MB 缓存装得下。

## 验证

离屏渲染（`LibProbe2`，`file://` 走 `BitmapFactory` fallback）：7.3 s 跑完 2.5 s 等待 + 4 张 1339×3000 PNG
编码 + 全部 84 张解码，图全出（`/sdcard/Download/lib2-light-0.png`）。**真机 `content://` +
`loadThumbnail` 的耗时只能装包实测。**

## 包

`/sdcard/Download/SpektraLab-1.7.8j-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 41,870,624 B，SHA-256 `a7d43081123b95e10fb1c103d4fc1bfdd9d73fcb9e118129ce838837bb5414f4`
- 935 / 1.7.8j，同证书、align ok；dex `dc8a0b77…`，`assets.id` `3a09e78c…`（不变）
- 两棵树 `Library.java` md5 `a9924888544eeb206daa1be58879ee25`
