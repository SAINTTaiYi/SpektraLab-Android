# 1.7.8al / 963 — 导出闪退：heal 在后台线程改 UI

## 一、报告

`ref=SL-261206-52AA`（真正的崩溃进程是 `SL-261206-B91F`），`version=1.7.4t (839)`，
`device=Adreno (TM) 750 · 单缓冲 128 MiB（分块）`。

```
android.view.ViewRootImpl$CalledFromWrongThreadException:
    Only the original thread that created a view hierarchy can touch its views.
    Expected: main Calling: Thread-18
  at ViewRootImpl.checkThread
  at ViewRootImpl.requestLayout
  at View.requestLayout          (×11, the parent chain)
  at TextView.checkForRelayout
  at TextView.setText
  at MainActivity$TransText.setText          (MainActivity.java:5984)
  at MainActivity.healGateFromError          (MainActivity.java:29857)
  at MainActivity.lambda$exportImage$706     (MainActivity.java:45439)
  at MainActivity$67.run
  at java.lang.Thread.run
```

## 二、不是孤例：D1 里 7 次，全部同一行

`body LIKE '%CalledFromWrongThread%'` → **7 条记录 / 7 个进程**，从 11-25 到 12-06：

| 记录号 | 线程 |
|---|---|
| SL-261125-A5E6 | Thread-10 |
| SL-261125-B579 | Thread-19 |
| SL-261128-6F64 | Thread-84 |
| SL-261203-5CFF | Thread-52 |
| SL-261206-9ADC | Thread-27 |
| SL-261206-52AA | Thread-18 |
| SL-261206-9BC3 | Thread-13 |

栈顶每一份都是 `healGateFromError → TransText.setText`。**只有这一个崩溃源。**

为什么不是每次都崩：`TextView.checkForRelayout` 只在新文本改变了行高时走
`requestLayout`。12-05 那次 `heal | gate x1: engine frame 3575x3000 -> 120_6x7`
就没崩（标签宽度没变），所以这个 bug 藏了两个月。

## 三、这次为什么走到 heal

trail：

```
191695s main     export:begin
191696s Thread-18 export:suspend true
191697s Thread-18 export:full-size 4024x6048 (import was 6048x4024)
191697s Thread-18 export:session fresh
191697s Thread-18 export:write full jpeg       ← 之后进程消失
```

`4024x6048` 与 `6048x4024` 恰好转置。同一个文件在 12-06 的另一次导入里是
`exif | orientation=6 bitmap=4024x6048` → `import-pixels | 6048x4024`（摆正了）。

839 没有 `turnForExport`（12-05 SL-261205-2FA0 才加），所以导出重解码拿到的是
**未摆正的 4024x6048**，而 `geometry_crop_w/h` 是按画布（摆正后）算的：

* 画布：6048x4024 横，裁到 1.354，片门 135_half / 120_645 / 6x8（1.333）
* 导出：4024x6048 竖，`crop w=0.8938` 落在**长边**上 → 3596x6048 = **1.68**
* 1.68 与 1.333 差 26% > 4.5% → `overscan: a ... frame is not the 135 gate's shape` → E-1305
* catch → `healGateFromError` → `edgeValue.setText` → **崩**

同一族的历史样本（`export:full-size` 的 W/H 与 import 互换，全部是 839）：
`SL-261203-5CFF 4032x3024 ← 3024x4032`、`SL-261129-17E5 5530x3109 ← 3109x5530`、
`SL-261128-6F64 4608x3456 ← 3456x4608`、`SL-261125-A5E6/B579 7008x4672 ← 4672x7008`、
12-05 的 `SL-261205-A144`：画布 3000x4000 竖，引擎收到 4000x3000 ——
`a 3575 x 3000 frame` = `4000×0.8938 × 3000×1.0`，crop 明确应用在错的轴上。

**963 里这条链已经断了一半**（`turnForExport` 在 962 已存在），但 heal 本身仍会
被别的原因触发（用户把画面裁成任何片门都不认的比例），所以崩溃必须单独修。

## 四、改了什么（全 Java，三处 + 一个 helper）

1. `onUiThread(Runnable)`：主线程就地跑，否则 `runOnUiThread`。
2. `healGateFromError`：`overscanFormat` / `filmFormatMm` / `overscanOn` 仍**同步**写
   （调用方 `if (heal...)` 要靠它决定重试）；`edgeValue.setText`、
   `overscanMark.setLit`、`showInAppToast`、`refreshEdgeGroups()` 全部进 `onUiThread`。
3. `healCanvasFromError`：`refreshEdgeCards` / `statusText.setText` / toast 同上。
   这三句原来各自包在 `catch (Throwable ignored)` 里，不会崩，但会**静默不更新**
   —— 状态和界面不一致，同样是错的。
4. `TransText.setText`：非主线程调用 → `DebugSink.text("ui-thread", ...)` 记下线程名
   并 `post` 一帧，而不是让进程消失。这是给下一个漏网调用准备的，不是替代修法。

`refreshEdgeGroups()` 与随后的重试都是 `runOnUiThread`，同一个 Handler，FIFO：
先刷新片门页，再重试渲染/导出，顺序不变。

## 五、验证（不装包）

* `javap -p -c app.spektralab.MainActivity`：
  - `healGateFromError` 字节码里**只有** `invokevirtual onUiThread`，
    没有 `setText` / `setLit` / `refreshEdgeGroups`；
  - `lambda$healGateFromError$470(int)` 里才有 `TextView.setText` ×2、`Square.setLit`、
    `showInAppToast`、`refreshEdgeGroups`；
  - `healCanvasFromError` 同样只剩 `onUiThread`，lambda 里有 `refreshEdgeCards` +
    `setText` + toast；
  - `onUiThread`：`Looper.myLooper() == getMainLooper() ? run() : runOnUiThread()`。
* `javap -p -c 'app.spektralab.MainActivity$TransText'`：`setText` 开头就是
  `myLooper != getMainLooper` → 记 `ui-thread` → `post` → `return`。
* 契约 `19 passed, 0 failed`；audit 9 条全绿，swallowed **466 < 490**。
* 包内 `classes.dex` md5 `68834e2d62358004e2171ce3d83477c1` == `app/build/dex/classes.dex`。
* 10 个 `.so` 与 962 **逐字节相同**（engine `d2235f86…`、fotu host `1f128317…`、
  spkpack `21e2308c…`），本次只改 Java。

## 六、交付

* `/sdcard/Download/SpektraLab-1.7.8al-arm64-v8a.apk` = `SpektraLab-dev.apk`
  = `app/build/SpektraLab-complete.apk`
* **29,875,077 B**，SHA-256 `ac22ac411a703e45274c058559c618be87e376e510cf340eefad0a09a0acf0f6`
* versionCode **963** / versionName **1.7.8al**（两棵树 manifest 已同步）
* 同证书（可覆盖安装）、10 库 DT_NEEDED 闭合、67 SPIR-V 无孤儿

## 七、边界

未装包：真机点击、heal 后的重试是否出图、片门页刷新的观感都要实机验一次。
装一次、导一张「旋转过 + 开片边」的照片即可判定：不闪退、状态栏有提示、重试出图。
