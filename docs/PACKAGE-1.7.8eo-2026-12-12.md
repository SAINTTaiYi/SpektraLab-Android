# 1.7.8eo / 1070 — 「这次导出没有成功」的最大一类：校验拿错了参考

## 结论（可证）

`exportMatchesCanvas` 的参考图是按 `strengthMixActive()`（= 胶片强度 < 100%）挑的，
但 **导出侧真正决定要不要混的判据是 `strengthMixBlocked(w,h)`**：

- `exportJpegMixed`：`bordered = strengthMixBlocked(w,h)` → `mixSrc = bordered ? null : source`
  → `mixSrc == null` 时**不混**，并打 `strength | a rebate/frame, or a crop/turn, is on …
  exported at full strength`。
- 校验侧（旧）：`refOver = strengthMixActive() ? strengthSrcBitmap() : null` → 仍然把
  参考图按 82% 混合一遍，然后拿去和一个**纯成片**的文件比。

后果：NCC 塌到 0.35 一档 → `export-corrupt` → 重试（`tier=full` / `overscan=true` 时
`exportReuseCanvas` 恒 false，第二次就是第一次的逐字节复制）→ 再失败 → **删掉文件**并弹
「这次导出没有成功 · 整幅几乎同一个颜色，或整幅逐行噪声」。文件其实是对的。

现场：**SL-261212-3055**（1.7.8eg/1062，Adreno 830）里三行日志拼在一起就是证据 ——
`ref=mix 0.82` / `strength | a rebate/frame … exported at full strength` / `canvas NCC 0.352`。

## 改了什么（`MainActivity.java`，四处 + 一个字段）

1. 新增 `volatile boolean lastExportMixed`：由 `exportJpegMixed` 在**真正决定混的那一行**
   置位（`mixSrc != null`），每次写文件前在 `export:write` 前清零。
2. 校验参考改成 `(lastExportMixed && !pfFramedExport) ? strengthSrcBitmap() : null`。
   —— 文件没混就按成片比，文件混了才按混合比。
3. **`pfFramedExport` 时跳过 NCC/gap**：印刷画框由合成器在引擎返回之后按文件自己的
   mm/px 画，画布走的是预览路径画同一个框，两张图差的不只是影调。容器自检
   （`inspectExportedFile`）本来就为这个导出售跳过，NCC 是同一个比较，一起跳过。
   **行纹（`rows permille`）保留**，它读的是引擎自己的缓冲。
4. 诊断：`inspectExportedFile` 原来只在 NCC 通过的支路跑，于是每次 NCC 失败都**没有文件
   本身的证据**。现在每次导出都跑，并把 `file: …` 与 `mixed: yes` 写进 `export-corrupt`
   那一行 —— 下一份现场报告就能分清「平缓冲」和「参考选错」。

## 没改（诚实边界）

- `tier=full` / `overscan=true` 的重试仍然是同一条路的逐字节复制（`exportReuseCanvas`
  在 `full` 与 `overscanOn` 下恒 false）。真正的平缓冲还能靠它救回来，确定性失败救不回来；
  这一版**没有**动它，因为改「重试要不要换变量」会在没有真机的情况下改变
  删/留文件的判定。
- `pfFramedExport` 不再做 NCC 之后，**画框 JPEG 只剩平幅/XY 比这条兜底，而且只提示不删**。
  这是有意的取舍（框的绘制路径不同源，误判会删正确文件），写在代码注释里。
- 只在这台机器上编译验证；**未装真机**。

## 验证

- `build-dex.sh` 零错误；`classes.dex` 2,287,300 B md5 `ed2de4cbc758611334bf71d62b583284`。
- `javap`：`lastExportMixed` 字段存在，字节码 6 处引用；`exportMatchesCanvas(String,Bitmap,Bitmap,float)` 仍是唯一四参签名。
- `scripts/audit.py` 9 条全绿（swallowed 487 < 490）；`check-shaders.sh` 68 编译 0 失败 0 孤儿；
  `tools/contract-tests/run.sh` **19 passed / 0 failed**；`check-libs.py` 11 libraries 全部 DT_NEEDED 解析。
- 包内实测：versionCode **1070**、versionName **1.7.8eo**（binary manifest 解析）。
- 11 个 `.so` 与 1.7.8en **逐字节相同**（engine `e1a9cfe6…`、fotu host `a4467911…`、libraw `c4eb1107…`）；
  本次只改 Java。

## 交付

`/sdcard/Download/SpektraLab-1.7.8eo-arm64-v8a.apk` = `SpektraLab-dev.apk`，
**30,927,827 B**，SHA-256 `caf23fe17ad73e2bbf5ac35d5e62ad53d77a65c0c5a3602f0ec1d57121cafd62`，
v2+v3（证书 `ecb8a401…`，可覆盖 1.7.8en）。未装真机、未发版、未提交。
