# 1.7.8l / 937 — 相册页在开屏期间预加载

## 需求

开屏动画一结束，相册页就应该是完整的，不能还在一张张出图。

## 根因

**开屏的三秒什么都没用来加载相册。** `showLibrary()` 是第一个去查「最近照片」和
建六格缩略图的地方，而它只在 `Splash.onDone()` 里被调用 —— 也就是说查询、解码、
布局全部发生在开屏结束之后。935 的四线程解码只是把这段等待从十几秒压到一两秒，
并没有把它挪到开屏里。

## 修法

1. `onCreate` 的 `startBootWarm()` 之后立刻 `refreshLibrary()` + `loadLibraryPhotos()`。
   `Library` 在 `buildUi()` 里已经建好（`GONE`），解码不依赖 layout；权限已有；
   解码走自己的 4 线程池，与开屏的备表并行。
2. `restoreSessionState()` 恢复 `frames` 之后补一次 `refreshLibrary()` —— 「最近编辑」
   那 12 帧与卷行微型条也在开屏期间解码，而不是等 `showLibrary` 再填。
3. `loadLibraryPhotos()` 置 `libraryPhotosStarted`；`showLibrary()` 只在没扫过时调用，
   避免第二次 `++libraryPhotoGen` 把第一次已经解好的结果丢掉。`onResume` 的刷新保留。

## 时序（修后）

```
onCreate → buildUi（library 建好，GONE）
        → startBootWarm（备表）
        → refreshLibrary + loadLibraryPhotos（MediaStore 60 行 + 4 线程解码）
        → post: restoreSessionState → frames 恢复 → refreshLibrary（12 帧 + 卷）
        → Splash 时间轴（3 s）
onDone  → showLibrary：只切可见性 + reveal，图已在缓存里
```

## 包

`/sdcard/Download/SpektraLab-1.7.8l-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 41,870,624 B，SHA-256 `e76dbd2adf9aa496c78432d977694de438fef7ede3c1629495ef75ef1a2874cd`
- 937 / 1.7.8l，同证书、align ok；dex `cb92c059…`，`assets.id` `3a09e78c…`
- 两棵树 `MainActivity.java` / `Library.java` 已同步

## 未验

真机。60 张 `loadThumbnail` 在开屏 3 秒内能否全部完成取决于 MediaProvider 的缩略图
缓存（已缓存 ~10–50 ms/张，未缓存 ~100–300 ms/张）。若仍不够，下一步是开屏只预热
前 12 张 + 把 `reveal()` 推迟到 `photos` 首个可见行解码完成。
