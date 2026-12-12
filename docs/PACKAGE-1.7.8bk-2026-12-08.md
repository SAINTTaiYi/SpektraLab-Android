> **已被 1.7.8bl / 989 取代**：988 的云端预设仍然只有九个数；989 起 `toWire` 带整份 look、worker 存 look（上限 16 KB），并加了「从我的预设上传」的选择器。

# SpektraLab 1.7.8bk / 988 — 预设全面自检（本地 + 云），修掉 captureLook 漏掉的 6 个字段

日期：2026-12-08 04:00
包：`/sdcard/Download/SpektraLab-1.7.8bk-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,616,453 B
SHA-256：`ad1d3e22b70c3a399f04d96f62be3d06f6bbde5b78f2a5c3ce69e60350b0a3fd`
versionCode / name：**988 / 1.7.8bk**（987 / 1.7.8bj 是验证前的包，已被本版取代）
`classes.dex` 1,871,528 B，md5 **`a9ade6629495922af3f0b7ca7fc9495c`**
签名 v2+v3（证书 `ecb8a401…`）；16 KiB 对齐；11 库闭合
引擎 .so 与 987 逐字节相同（engine `5bb6a509…`、fotu host `4bd1ae93…`、fotu jni `06378d6e…`）
备份 `~/spk-debug/dev-988.apk`

## 验证发现的两个真问题（都已修）

### 1. `captureLook()` 漏掉 6 个字段

`captureLook()` 是「创建预设」和 `saveLookIntoFrames` 的数据源。它写了 177 个 Look
字段里的 171 个，漏了：

`filmStrength`、`captureSharpen`、`captureSharpenRadius`、`lensDistortion`、
`denoiseStrength`、`developerDepletion`

后果：预设存的是默认值（强度 100%、解码锐化 0、降噪 0…），**会话保存/重开一张照片
也会丢这六项**（`applyLook` 一直在恢复它们，只是从没被存下来）。

修法：在 `captureLook()` 里补六行。静态核对（javap 的 177 个字段 vs 源码赋值）现在
是 **177/177 captured、177/177 applied**。

### 2. 应用路径不可测

`armedLook` 里既有 UI 收尾（`hideArmedBar`）又有取值逻辑。拆出 package-visible 的
`MainActivity.lookFor(Recipe, Look)`：整份 look → 解析 → `keepFraming` → 返回；
没有 look → 九个数。`armedLook` 只剩三行收尾。探针因此能直接测「整条应用路径」。

## 验证手段：`PresetVerifyProbe`（app_process，无 Activity）

- **A. 177 个字段全量**：把 `Look` 的每个字段都设成已知值（float/int/boolean/字符串/
  4 个数组/曲线），另一个「目标帧」设成不同的裁切、片门、边框、日期；`presetFor` 存成
  预设，`lookFor` 应用到目标帧后逐字段比对——
  **177/177 全部回来**，其中 9 个几何 + 40 个片边/日期/画框字段必须等于**目标帧**的，
  其余等于预设的。不是抽样，是每一个字段。
- **B. 九个数（云端格式）**：filmId/printId/ev/grain/halation/tempK/contrast/sat/latitude
  全部生效；空相纸还原成「无相纸」；目标帧其它字段不动。
- **C. 存储**：`toJson → fromJson` 逐字节；`fromRow`（body 里带 look）读得回；
  `toWire` 不带 look、长度 < 4096；**真本机存档** `Recipe.file → Recipe.shelf` 能带回
  look 并原样应用。
- **D. 去重**：同一套 look 命中；改一个 `vBk` 不算重复；老的九个数行仍按九个数命中。
- **E. 真云端（每轮都做两遍）**：
  POST `https://recipes.workshop.skin/recipes` → 200 `{"ok":true}`；
  GET 列表能找到这一行；`Recipe.fromRow` 解析；云端行没有 look（worker 只存
  `params+swatches`，4096 B 限制仍在）；用它应用仍能生效且保住目标帧裁切；
  错 token DELETE → **403 not_yours**；正确 token DELETE → 200；再 GET 已消失。

**跑了几遍**：4 次在 build 目录的 dex 上 56/0（更早一次 55/1 是探针自己的 HSL 数组长度写错，没动产品代码）；
第 5 次**直接拿成品 APK 的 `classes.dex`** 跑（`CLASSPATH=SpektraLab-1.7.8bk.apk:probe.jar`），同样 56/0 —— 包里那份字节就是验证过的。
云端一共创建/删除 12 条临时行，D1 `recipes` 表回到 **0 行**（两次复核）。

## 边界

- **云端预设仍是九个数字**：worker 的 POST 上限 4096 B，并且它只重建
  `body={params,swatches}`。要让公开预设也带整份 look，得改 worker 并重新部署
  （客户端 `toWire` 也要带 look）——这次没动服务端。
- 局部遮挡（Spot）不在 Look 里，按构图处理，不进预设。
- 没有装真机：`applyLook` 的 UI 收尾（面板重绘、渲染触发）没有实机跑过；
  数据层的正确性已由上面的字段比对证明。
