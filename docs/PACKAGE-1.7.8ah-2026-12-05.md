# 批量导出「显示成功、实际 0 张」— 1.7.8ah / 959

2026-12-05 20:20 · 本地开发包，未发布

## 一、报告

QQ 群「长恨此身非我有」反馈，版本 **1.7.4t-lr2.1 (846)**：

> 如果选择把一张照片的参数应用到所有照片，然后再批量导出所有照片的话，显示导出成功，实际一张也没导出。
> 过程会提示「这张照片还没准备好」。

截图时间 17:35，画面是导出中（蓝色画布 + 直方图 + 胶片条），toast 为「这张照片还没准备好 跳过」。

## 二、根因（两条，都在 846 上成立）

### 1. 批量导出在建立导出会话之前就把画布会话关掉了

846 的 `exportImage` 里：

```java
if (!reuseCanvas && keep != null && (exportTight || !keepSuspended)) {
    keep.close();  keepClosed = true;
}
```

批量导出**故意不 suspend**（`if (keep != null && !batchExportRunning) keep.suspend()`），
所以 `keepSuspended` 恒为 false ⇒ `!keepSuspended` 恒为 true ⇒ **每一张都在
`fresh` 还没建立之前就把唯一的会话关掉了**。

然后只要这次「回文件重解」失败，`exportSession` 就是 null，这一张直接跳过：

```java
final Session exportSession = fresh != null ? fresh : (keepClosed || requireFullRaw ? null : keep);
if (exportSession == null) { showInAppToast("这张照片还没准备好，跳过"); return; }
```

### 2. 846 的第一道导出门把 RAW 当 JPEG 处理

846 里 `sourceWidth > 0 && sourceHeight > 0` 没有 `!isRawFile`，而 RAW 的画布同样
有宽高（例如 5832×4375）⇒ 每个 RAW 都走进 JPEG 分支：

- `BitmapFactory.decodeFile(3FR)` 只能读到内嵌 JPEG（或 null）
- 它比画布小 ⇒ `usable = false` ⇒ `fullBmp` 被回收、`fresh` 仍为 null
- RAW 的 `sourcePixels == 0`（导入时已交给引擎）⇒ 暂存兜底也不成立
- `rawSessionWhy` 保持 null ⇒ 用户只看到「这张照片还没准备好」，日志里一个原因都没有

两条叠加：**批量里每一张都关会话 + RAW 每一张都走不通 ⇒ 0 张**。
`finishBatch` 只在 `run.problems` 非空时弹详情，而这条早退路径从来没往 receipt
里写过 problem ⇒ 结束语仍是「批量导出完成」。

（1.7.8b / 927 已修第 2 条：`!isRawFile`。本条记录保留，用于解释 846 的报告。）

## 三、1.7.8ah / 959 改了什么（只改 Java，10 个 .so 与 958 逐字节相同）

| # | 位置 | 改动 |
|---|---|---|
| A | 49499 | 批量导出**不再在 `fresh` 之前关画布会话**。`if (!reuseCanvas && keep != null && !batchExportRunning && (exportTight \|\| !keepSuspended))`。腾地方改由 `fresh` 建立之后的第二次 close 完成（那次 `fresh != null`，关掉是安全的）。 |
| B | 49681 | 暂存重开 `engine.openSession(sourcePixels, …)` 的 `catch (Throwable ignored)` → 记录 `rawSessionWhy` + `DebugSink.textNow("export-staging", …)`。这是 JPEG 最后一条能给出会话的分支，以前它把引擎的拒绝吞掉，`why` 为空。 |
| C | 49955 | `export-error` 行补全上下文：`keep=gone/closed/alive`、`batch`、`tight`、`src`、`import`、`staging`、`raw`、`why`。`requireFullRaw` 的文案改成「发光要按原图尺寸渲染，而这一帧的原尺寸会话没有打开（批量不做发光…）」。 |
| D | 49992 | 无会话早退时 `batchWriteProblem(onDone, …)`：原因进批次问题清单，不再一律记成「没有写入相册」。 |
| E | 48457 | `finishBatch`：`success == 0 && failed > 0` 时标题为**「批量导出没有写入任何照片：」**，不再叫「完成」。 |
| F | 49901 | 用画布会话兜底时，若文件比画布大，置 `exportSizedDown = true` ⇒ 成片提示会写「按导入尺寸（原尺寸开不了）」，不谎报尺寸。 |

结果：
- 批量每一张都至少有一个会话可用（`keep` 或 `fresh`），**结构上不可能再出现 0 张且无声**；
- 任何一次失败都带原因（批次详情 + D1 `export-error` / `export-staging`）；
- 不会再出现「0 张成功」却显示「完成」。

## 四、验证

- `audit.py`：9 条规则全绿（swallowed 465 < 490）。
- `build-dex.sh`：javac 无错误；dex 1,689,268 B，md5 **`7051f9c01d6598ad010feff508d8015a`**。
- `build-apk.sh`：`check-libs: 11 libraries, every DT_NEEDED resolves`；`apk-assets: 67 runtime SPIR-V modules`。
- 包内 `classes.dex` 含三条新字符串：「批量导出没有写入任何照片」「export-staging」「发光要按原图尺寸渲染」。
- 包内 `.so` 与 958 逐字节相同：engine `d2235f8614e3f174985358503098fe7c`、fotu host `1f1283173efc0e67632675fe1a530993`。
- `aapt dump badging`：`app.spektralab` / 959 / 1.7.8ah。

## 五、交付

```
/sdcard/Download/SpektraLab-1.7.8ah-arm64-v8a.apk
/sdcard/Download/SpektraLab-dev.apk
~/SpektraLab-apk/app/build/SpektraLab-complete.apk
```

- 29,591,983 B
- SHA-256 `61016e69d833c1e44a82cd80d896bc6479371d4b7c2eaf5c3c3df270bab8e1ae`
- 同证书 `ecb8a401…`，可直接覆盖安装 958。

## 六、没验证

- **未装包**：没有 adb，Activity 级批量导出只能实机点一次。
- 批量里的内存峰值：现在「保留画布会话 → 建立导出会话」之间存在双份驻留窗口（A 的代价）。
  该窗口在 `fresh` 成功后被第二次 close 立刻合上；失败的路径直接回落到画布会话。
- 如果 959 上仍然失败，D1 的 `export-error` 会带 `keep/tight/src/import/staging/why`，
  批次详情会列出每张的原因 —— 下一次报告不再是「什么都没说」。
