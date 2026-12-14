# SpektraLab 1.7.8fn / 1095 — 「画布画了一张被回收的位图」（SL-261214-8D75）

## 一、现场
- `ref=SL-261214-8D75`（同一批还有 `SL-261214-2720`），Adreno 750，单缓冲 128 MiB。
- `exit: reason=4 (Java crash) status=0 pss=590939KB rss=740084KB desc=crash`
- trail 是连续 5 次 `renderImage`（991×1320，每帧约 1 s），主线程 `render:ui` 之后再无日志 —— **本身没有 Java 栈**。
- D1 `tag=crash` 那一条里夹着**另一份**（2720 那次）的完整栈，那就是根因：

```
java.lang.RuntimeException: Canvas: trying to use a recycled bitmap android.graphics.Bitmap@edb60bc
  at android.graphics.BaseCanvas.throwIfCannotDraw
  at android.graphics.BaseRecordingCanvas.drawBitmap
  at app.spektralab.MainActivity$CompareView.drawFit(MainActivity.java:37924)
  at app.spektralab.MainActivity$CompareView.onDraw(MainActivity.java:37675)
  at android.view.View.draw / updateDisplayListIfDirty …（UI 线程硬件绘制）
```

## 二、`drawFit` 自己的守卫为什么没用（判据）
`drawFit` 开头唯一的检查是 `bmp.getWidth() == 0`。**栈本身证明 `getWidth()` 在一张已回收的位图上
正常返回了**（否则会在 37936 行抛 `IllegalStateException`，不是 37959 行的 `drawBitmap`）。
现代 Android 的 `Bitmap.getWidth()` 不检查回收状态，所以「宽 0」这道门槛在死图上通过，
下一行 `drawBitmap` 才抛 —— 而 `onDraw` 里的 `RuntimeException` 是**进程级崩溃**：
1.7.8fl 给 `renderImage` 的 UI Runnable 加的 try/catch 抓不到它（崩溃发生在之后那一帧的绘制阶段）。

## 三、真根因：live 位图池把「屏幕上那一张」回收了
1.7.8ex（1079）的 `reuseLiveBitmap` / `reuseLiveFramed` 是 3 槽轮转。**只要拖动档位
（`previewFlow` 的 0.55→0.70→0.82→1.00）一变，尺寸就变 ⇒ `flushLiveBitmaps()` 立刻把 busy 里
所有位图 `recycle()`** —— 里面就有 `compare.after` 正指着、屏幕上正显示的那一张；而且这个
`recycle()` 跑在渲染线程，UI 线程同一时刻可能正在画它。991×1320 恰好是 `interactiveEdge()`
量化出来的拖动态尺寸。

同一族的前科（都已修，这次是第三处）：
- `lastFotuPlain`（45900 行注释：回收它 = 画面消失 + 下一帧画死图）；
- `createScaledBitmap` 目标尺寸等于源尺寸时返回源对象（40530 行注释：`beforeBitmap` 被回收，
  每次启动都崩）。

## 四、修法（只改 Java；引擎与 assets 一个字节没动）
1. **池只「退休」不「回收」**：新增 `liveOrphans` + `retireLive()` + `sweepLiveOrphans()`。
   `flushLiveBitmaps`、free 列表裁剪、`reuseLiveFramed` 换尺寸三条路全改为 retire；
   **只在 UI 线程回收**，且 `canvasHolds(b)`（`lastRenderedBitmap` / `beforeBitmap` /
   `lastFotuPlain` / `compare.holds(b)` 为真）的绝不回收。每帧 live 落地后 sweep 一次；
   交叉淡入那一张靠 120 ms 后的第二次 sweep（`fadeFrom` 计入 `holds`）。
2. **绘制层防御**：`CompareView.usable()`（非空 / 未回收 / 宽高 > 0）用于 `onDraw` 的 base 选择、
   `drawFit`、`drawCoverInto`、`hasMix()`、mixOver 合成、`before` / `after` 两个状态分支。
   死了就不画，绝不抛。
3. **不再沉默**：跳过时 `DebugSink.text("canvas-dead", …)` + `CrashTrail.markNow("canvas: …")`，
   写明 `after/before/mix/fade` 四组状态（`dead` 或 `991x1320`），1 s 限一次。
   下次若还有别的回收源，`boot.txt` 会直接点名是哪一格。

## 五、门禁
- `scripts/audit.py` 9 条全绿（swallowed **489 < 490**）；`tools/contract-tests/run.sh` **19/19**。
  （第一版在 `noteDeadDraw` 里写了两个空 catch，审计立刻 491 FAIL —— 改成记录字段后通过。）
- 包内 `classes.dex` md5 `cb2929167111e19d13deb302fd744b73` == `app/build/dex/classes.dex`。
- 包内 `libspektrafilm_engine.so` `8b42892e2dec27c892e83f6dae2fa69f`（与 1.7.8fm 逐字节相同）、
  `libfotufilmhost.so` `9660ac4282341b7a1f626ddab2402223`；12 库 DT_NEEDED 全解析、67 SPIR-V。
- `PackageManager.getPackageArchiveInfo` 读成品包：`versionCode=1095 versionName=1.7.8fn`。

## 六、交付（本地；未发版、未 push、未动 KV/Release/update.json）
`/sdcard/Download/SpektraLab-1.7.8fn-arm64-v8a.apk` = `/sdcard/Download/SpektraLab-dev.apk` = `~/spk-debug/dev-1095.apk`

- 30,989,409 B（与 1.7.8fm 同大小 —— zip 填充；判据看包内 dex md5）
- SHA-256 `13307db6faeee0198653e679a9e17267689e00e0d7eebe55dd54e5d6e0e4e62a`
- v2+v3，证书 `ecb8a401…`（可覆盖 1094 安装）
- 改动：`MainActivity.java`（两棵树 md5 `99c152806018c331812fb36df1bc5118`）+ 两棵树 manifest 版本号

## 七、未验（装包后 3 分钟就能判定）
- 连续拖滑杆跨档位（0.55↔1.00 来回）、拖完立刻松手、连续缩放/切胶片 300 次不崩。
- `boot.txt` **不应**再出现 `canvas: …` 行；出现就说明还有第二个回收源，那行会写出是哪一格。
- 淡入（60 ms cross-fade）观感、拖动手感、内存（`liveOrphans` 不应超过 1–2 张）。
