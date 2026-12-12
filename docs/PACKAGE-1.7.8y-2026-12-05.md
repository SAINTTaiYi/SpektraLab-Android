# SpektraLab 1.7.8y (950) — FOTU 真进度（从 host 内部发布）

本地开发包，未发版。构建 2026-12-05 02:05。

## 一、真进度从哪来

`fh_process` 是一次阻塞调用，但不是一件工作：它在里面分三段跑。

| phase | 名字 | 单位 | 代码位置 |
|---|---|---|---|
| 0 | DECODE | 源行（row decoder 每带回调） | `host.cpp` 的 `decode_scene` / packed sink / spill 写入循环 |
| 1 | DEVELOP | 1080 行一条带（融合核） | `develop_bands` 循环 + `process_tile` 循环 |
| 2 | ENCODE | 无计数单位（扫描/画框/JPEG） | develop 之后 |

实现：`g_prog_phase / g_prog_done / g_prog_total`（relaxed atomics）+ `prog_begin/prog_step/prog_add`，
`extern "C" int fh_progress(int*)`；JNI `nativeProgress` → `FotuFilm.progress()` → `RenderTelemetryState.pumpFotu()`。

界面：FOTU 用**三列**（DECODE / DEVELOP / ENCODE），百分比 = `(phase + 本阶段比例) / 3`，与 SPK 同一套合成、单调不回退。
指标行 `PHASE <名字>` / `BAND 3/8` / `ETA ~44s`。常驻条 `[FOTU 02/03]`。

## 二、像素没有变（这是重点）

1. **构建可复现**：未改动的树用 `FOTU_ART=~/spk-debug/art-822 build-fotuhost.sh` 重编 → `5a215561…`，与包内旧 host **逐字节相同**。
2. 加计数后 host = `e3f4c1a3…`（17,437,072 B，+416 B）。
3. 用同一张 **8000×7600（60.8 MP）JPEG** 走 **s60 融合路径**（`process_region x8 bands`）对比新旧 host：
   - 输出 **像素完全相同**（PIL `ImageChops.difference` bbox = None）；
   - 文件大小完全相同；`cmp -l` 只有 **2 字节**不同，位置 72/74 —— ICC 头的创建时间。
4. 2048×1536 走 `process_tile x2 bands` 路径：同样像素相同、2 字节 ICC 时钟。
5. Z50 金标未受影响（SPK 引擎 `.so` 一个字节没动）。

## 三、实测进度（60.8 MP，c200 / crystal-archive，fh_prog 轮询 50 ms）

```
phase=0 done=0/7600
phase=0 done=192/7600 … done=7424/7600 done=7600/7600
phase=1 done=1/8 … done=8/8
phase=2 done=0/0
rc=0
```

## 四、交付

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `/sdcard/Download/SpektraLab-1.7.8y-arm64-v8a.apk` = `SpektraLab-dev.apk` | 29,448,623 B | `c2525c02be1780d6d49530041479f7c75316b2f7e04ede62fe28752b3fa6c9f1` |

- versionCode **950** / versionName **1.7.8y**（两棵树）。
- 包内 dex `961a0223f361ee25188faaa34c22d0d6`；host `e3f4c1a3d659904c797a3777acac5f51`；fotu JNI `ec73ec55bb76b131a0f6ce659661a957`；SPK engine `9cf39fbd…` 未动。
- 证书 `ecb8a401…`，v2+v3；zipalign / 11 库 / 契约 19/19 / 审计 465<490 全过。
- 离屏预览：`/sdcard/Download/hud3-fotu.png`（三阶段 + `BAND 3/8` + 46%）。
- host 源码已同步源码树；`~/spk-debug/fotu-apk/lib/arm64-v8a/libfotufilmhost.so` 也换成新 host，避免下次从预编译暂存拿到旧库。

## 五、装包后

1. FOTU 导出：条上先 `[FOTU 01/03] DECODE`（大图能看到行数在涨），随后 `02/03 DEVELOP` 按 1080 行一条带推进，`03/03 ENCODE` 收尾；百分比与 `BAND n/N` 同步。
2. 小图（非流式解码）的 DECODE 段可能没有可计数的行，会显示扫描式进度——那是真的没有单位可数。
3. 仍然没有 `×`：host 虽然每带检查 `g_cancelled`，但导出中断后的文件/相册语义还没验收，不给假按钮。
