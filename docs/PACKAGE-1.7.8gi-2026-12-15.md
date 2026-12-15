# SpektraLab 1.7.8gi（1116）· 第二次改参数不出图 + live 池跨线程保护

## 现场
- 记录号 **SL-261215-1FFB**（version 1.7.8fv / 1103）。D1 只有 4 条 `tag=boot`（213674–213677，本地 16:13:12），**没有 error / crash / native-crash / java-crash 上传**，所以「两次改参数之后加载崩溃」无法从日志得到栈。
- 代码走查确认两处缺陷：A 直接解释「向左拖动增加曝光后图片没有变化」；C 是 live 帧池的跨线程集合访问（UI 线程 `sweepLiveOrphans` 无锁 + UI 转交 lambda 无 try/catch），可能表现为无日志的 Java 崩溃。

## A. 第二次改参数不生效（liveLoop / refinePass 在 rendering 期间静默丢请求）
- 根因：第一次松手 90 ms 后 `refinePass` 调 `renderImage(refineEdge())`（全幅渲染，`rendering=true` 约 1 秒）；这期间拖动第二个参数（放大曝光 `print_exposure`，左=更亮），`requestLivePreview` 的 live 帧在 `liveLoop` 里 `if (rendering) continue;` 被丢弃（`liveWanted` 已清），松手后的 `refinePass` 又因 `rendering` 直接 return，且不置 `pendingRender`；渲染结束后无人补帧，数字变了、图不变。
- 修法（只改 `MainActivity.java`）：
  1. `liveLoop`：`rendering / fotuRendering / wbDecoding` 时**不清 `liveWanted`**，sleep 20 ms 重试；新增 `clearLiveWanted(slot)` 在 `liveLock` 内清请求，且只有 slot 未被新请求取代时才清。`appPaused/session==null/filmStock==null` 仍清请求。
  2. 新增 `gestureEdited`（每个 live 请求置 true；`onGestureDown`、`cancelLivePreview`、`loadImageFor`、`onPause` 清 false）。`refinePass` 的判定由 `gestureDrewFrame` 改为 `gestureDrewFrame || gestureEdited`，所以拖动帧全被丢时松手仍会补 `renderImage(refineEdge())`（也保留 undo 记账）。
  3. `refinePass` 遇到 `rendering / fotuRendering / wbDecoding` 不再 silent return，改为 `deferRefine()`：`pendingRefine=true`，`pendingRefinePass` 每 120 ms 重试直到空闲再跑 `refinePass`；`gestureDown` 时丢待办（下一次松手自己排）。
  4. `cancelLivePreview` / `loadImageFor`（新照片）/ `onPause` 清 `pendingRefine`、`gestureEdited` 并 `removeCallbacks(pendingRefinePass)`，防旧照片的补渲落到新照片/后台。

## C. live 位图池 / 孤儿回收跨线程无保护 + live UI 回调无 try/catch
- 根因：`liveOrphans` 与 `liveBitmapBusy/Free`、`liveFramedBusy/Free` 同时被 live 渲染线程（`reuseLiveBitmap`/`flushLiveBitmaps`/`retireLive`）和 UI 线程（`reuseLiveFramed`、`sweepLiveOrphans`）访问，无同步；`drawLivePreview` 的 `runOnUiThread` lambda 直接调 `sweepLiveOrphans()`/`reuseLiveFramed` 且无 try/catch，异常会变成未捕获 Java 崩溃。
- 修法：
  1. 新增 `livePoolLock`；`flushLiveBitmaps`、`retireLive` 的 `liveOrphans` 增减、`reuseLiveBitmap`、`reuseLiveFramed`、`sweepLiveOrphans` 的快照/移除全部在锁内。`sweepLiveOrphans` 先在 UI 线程拿快照，`canvasHolds()` 判定后锁内 `remove(b)` 成功才 `recycle()`。
  2. `drawLivePreview` 的 UI lambda 整体包 `try/catch(Throwable liveUi)`：`CrashTrail.markNow("live:ui threw …")` + `DebugSink.text("live", "ui threw: …")`（catch 内无空 catch）。

## 验证
- 新增探针 `~/spk-debug/probe1116/DeferProbe.java`（**成品/构建 classes.dex + 探针 class 经 d8 合成单 jar，app_process 跑**；结果 `/sdcard/Download/probe1116.txt`）：**7/7 PASS**
  - refine while rendering -> pending
  - pending waits during render
  - pending clears when free (no edit -> no render)
  - paused refine is a no-op
  - live request kept alive while rendering
  - live request clears when paused
  - retire/sweep null smoke
- `scripts/audit.py`：9 条规则全绿（swallowed **489 < 490**，其余 baseline/0）。
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- 构建/门禁：check-libs **12 libraries** 全解析、67 SPIR-V、16 KiB 对齐、`zipalign -c -P 16 4`、apksigner verify --min-sdk-version 24 均过。
- 包内 `classes.dex` 2,411,188 B md5 **`87d2789b5e80f190ce9c37faafa7a58d`**（= `app/build/dex/classes.dex`，与 1115 不同）。
- 12 个 `.so` 与 1115 **逐字节相同**（engine md5 `b63ac969d60a48c17edeb5c47b331c9c` / host `a431680cd640f0f40e96a4994dc9404a`）⇒ 引擎未动，Z50 金标不用重跑。
- 改动文件：两树 `MainActivity.java` + 两树 `AndroidManifest.xml`（1116 / 1.7.8gi）。

## 交付（本地，未发版、未 push、未装真机）
- `/sdcard/Download/SpektraLab-1.7.8gi-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/spk-debug/delta-bases/1.7.8gi.apk`
- **31,902,817 B**，SHA-256 **`80247b891da1574a82d8a01eda47df348e100e3ceb4168896ebd17e90f9236c9`**
- versionCode **1116** / versionName **1.7.8gi**（`ApkInfo` 读包确认）；签名证书同 1115（可覆盖）。
- 上一版 1.7.8gh 相同大小（zip 填充），但 dex md5 不同；判据以 `classes.dex` 为准。
- 未装真机：需用户实机验证「连续改两个参数」「先改一个等它渲染再改另一个」是否都出新图；若还有崩溃，请提供新的记录号（或现象/时间），并确认是否已装 1.7.8gi。

## 边界
- 「加载崩溃」无日志证据，本次未声称已闭环；仅修了代码走查能证实的请求丢失与线程安全缺陷。
- `pendingRefinePass` 用 UI Handler 120 ms 轮询，最多在渲染结束后 120 ms 内补渲；不会无限重试（`gestureDown`/暂停/换图会清）。
- 拖动中 live 帧仍可能被更新的 slot 取代（latest-wins 设计不变）。
