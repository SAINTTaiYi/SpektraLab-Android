# SpektraLab 1.7.8gm（1120）· D1 报错批量修复

本地交付，**未发版、未 push、未装真机**。改动：Java + 引擎 C++ + 一个 Vulkan shader（+ 资产 SPV）+ AndroidManifest。
D1 盘点全文见 `docs/D1-2026-12-19.md`。

## 一、修了什么（均来自 12-15 ~ 12-19 的 `spektralab-logs`）

1. **fotufilm 渲染失败 返回 2 — `no ±X stop condition for <stock>`**（1.7.8gk 23 行 / 8 号，最大一档）
   - 根因：`fotuPush` 是全局的推拉档位，换卷（或恢复别卷的 look）后不校验。新卷的推拉表
     没有旧档位，`FotuFilm.process` 的 host 就返回 2。
   - 修：`fotuDevelopFrom` 用 `FotuFilm.pushStops(root,id)` 校验，不合法本次按 0 出片并清
     `fotuPush` / 刷新 UI；`onStockChanged` 换卷时同步清。新增 `fotuPushListed()`。
2. **批量导出 + 画框模板**（1.7.8gk 5 行 / 4 号）
   - `startBatchExport` 的 plan 阶段见 `look.frameTemplate` 非空即
     `showInAppToast(Lang.t("画框模板需单张导出"))` 并 return —— 不再建队列、逐张报
     `[E-9000] 画框模板需单张导出`。
3. **导出面板 ANR — `ExportSheetV6.tickProgress → renderProgress → Host.fullMp → exportSourceDims → sniffImageSize`**
   （SL-261218-1499、SL-261219-5E6C）
   - 根因：64 ms 的进度 tick 每次调 `host.fullMp()`，`exportSourceDims()` 每次在 UI 线程
     `ContentResolver.openInputStream`。
   - 修：`exportSourceDims` 按 `sourceUri|rawFilePath` 缓存；首答用 `importedWidth/Height`
     回退，`exportThumbExec` 后台 `exportSourceDimsProbe` 一次（`sniffImageSize` /
     `rawDimensions`），回来后 `exportDims/exportDimsKey` 落地、`exportFullBaseSeconds=-1`、
     `exportSheet.hostRefreshed()`（ExportSheetV6 新增包内方法）重画。
4. **lens 头读取 ANR — `readSourceHead → ContentResolver.openInputStream ← applyLensfun ← loadImageFor`**
   （SL-261218-B7C0）
   - 修：`inspectSource`（import-inspect 线程）调 `prefetchSourceHead(uri)`：按
     `applyLensfun` 同样的 256 KB → (ISO-BMFF 4 MiB / 其它 2 MiB) 步骤预读，存入
     `sourceHeadCache/sourceHeadCacheUri`；`readSourceHead(max)` 命中即返回（截到 max），
     否则才走原 `readUriHead`。新 `readUriHead(Uri,max)` 是原 readSourceHead 的循环。
5. **E-1001 `spk_geometry_resample_df` 128 MiB（四分之一转）**（SL-261216-80E5、
   SL-261218-3A86、SL-261219-6F29）
   - 根因：turns 1/3 把轴交换，一行输出读一列源，`geometry_source_rows` 的 4 角包络
     变成整幅源行（192/291/151 MB）；`node_geometry_band` 的 n 减到 64 也救不了。
   - 修：`geometry_source_rows(... x0,x1 ...)` 增加列范围；`node_geometry_band` 的
     `turns&1` 分支按矩形 tile：`tile_w` 从 frame.w 一路减半直到源窗口 ≤
     `max_storage_buffer_range`（不行再减 n），每块按 x 分；meta[6..8] =
     `tile_w,tile_x0,tile_y0`；`spk_geometry_resample_df.comp` 在 `tile_w>0` 时用
     `i/tile_w, i%tile_w` 解 oy/ox，写 `out_i=ty*ow+ox`（tile_w==0 的旧路径逐位不变）。
   - 新 SPV: 24,488 B md5 `a851f2224cf78cf64306296763a78223`（assets 与 staging、两树同）。
6. **E-1009 `spk_zoom_bilinear_mirror` 132.9 MiB**（SL-261215-54B7）
   - 根因：`downscale()` 的 band 估算 (budget_rows*3/4/row_bytes) 少算两次 64 行对齐：
     6720×4480→171 行输出时选 64 行 band = 1728 源行 = 132.9 MiB。
   - 修：删估算里的 `max(64, span)` 下限，按实际 `sy1-sy0+1` 字节循环
     `rows=max(1,rows/2)` 直到 ≤ limit，首个能用的 band 沿用到余下；只有 rows==1
     还超才报原句。`overhead` 改回 `2*kRowQuantum`。

## 二、没改

E-1110（S25 Ultra 未收录，缺原件）、E-1108（Nikon HE，预期拒绝）、E-1107（document:…）、
`照片已不可访问` 的老版授权收回、1.6.x/1.7.4t/1.7.8fl 的旧报错、旧地址 native-crash
（1.6.2m 13 行同一栈）、无栈 ANR（SL-261218-C8C1）。

## 三、门禁

| 项 | 结果 |
|---|---|
| `bash app/build/build-dex.sh` | 全树 javac + d8 → `classes.dex` **2,433,116 B** md5 `b140927301fb94e44050bbb6e7549bd5` |
| 引擎 | `build-engine.sh pipeline engine` → `build-native.sh` → `build-libs.sh` → `libspektrafilm_engine.so` **3,040,920 B** md5 `fbe54bb87f8ec7cd902157ea1e58e789` |
| `bash build-apk.sh` | 通过：check-libs 12 库、67 SPIR-V、16 KiB 对齐、apksigner verify |
| `bash scripts/check.sh --fast` | swallowed 489/490、contract-tests 19 passed、all gates green |
| 两树 | `MainActivity.java 62e1fb63c8060b5c9dd5ed4b939a4a8b`；`ExportSheetV6.java 8510e2406b5cfb790b17921e29e4bebb` |

## 四、交付（本地）

- `~/SpektraLab-apk/app/build/SpektraLab-complete.apk` = `/sdcard/Download/SpektraLab-dev.apk`
  = `/sdcard/Download/SpektraLab-1.7.8gm-arm64-v8a.apk`
- **31,915,105 B**，SHA-256 **`e337dd9bdf29d7758a390f403a722381775ca8f7c9568a3eba8d806fa5dc96bb`**
- delta base 归档：`~/spk-debug/delta-bases/1.7.8gm.apk`
- versionCode **1120**，versionName **1.7.8gm**
- 无真机（无 adb）：四分之一转几何（2 张 128 MiB 机型报告）与 zoom 分带涉及 GPU 路径，
  待真机复测；ANR 修复的计时行为也待真机点一遍。
