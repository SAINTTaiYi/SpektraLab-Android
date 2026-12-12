# SpektraLab 1.7.8bi / 986 — 导出页「创建预设」

日期：2026-12-08 03:20
包：`/sdcard/Download/SpektraLab-1.7.8bi-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,612,357 B
SHA-256：`2ab0a9d2a4d3314a6a48f3396c0e951f49947ad73d8ddb7297aecfd8b81fba37`
versionCode / name：**986 / 1.7.8bi**（上一版 985 / 1.7.8bh）
`classes.dex` 1,869,800 B，md5 **`d3be6051a3e16ac6d6dadd597b1619cf`**
签名 v2+v3（证书 `ecb8a401…`，可直接覆盖 985）；16 KiB 对齐；11 库闭合
引擎 .so 与 985 逐字节相同（engine `5bb6a509…`、fotu host `4bd1ae93…`、fotu jni `06378d6e…`）
备份 `~/spk-debug/dev-986.apk`

## 需求

导出页加一个「创建预设」按钮；**只有点了它**，当前参数才写进创意工坊的「我的」。
不再是「要存预设只能去创意工坊 › 上传预设（那个按钮是公开发布）」。

## 改动（两棵树同步）

### MainActivity.java

- 导出面板底部、硬件提示行上方新增一个 40 dp 描边按钮：
  `+ 创建预设 · 存到创意工坊「我的」`（点击后临时显示 `已存到创意工坊「我的」` 1.8 s）。
  底部高度增加 46 dp，`maxBody` 的预留从 96 改为 144，面板总高不变。
- `createPresetFromExport()`：
  - 没有胶片 →「先在胶片页选一支胶片，再创建预设」；
  - `Recipe.shelf(this)` 里已有**同样九个数**的本机预设 →「这组参数已经在「我的」里 · <标题>」，不重复添加；
  - 否则 `Recipe.file()` 写本机归档（`local-<ms>` id、`mine`、`R-xxx`），**不发任何网络请求、不动公开板**；
  - 成功后刷新相册页的配方架（`Library.reloadRecipes()`）并 toast。
- `presetFor(Look, shelf)`（static，供探针）：
  - 标题 = `prettyStock(filmId)` + 同一胶片的第 N 条序号（`FUJIFILM C200 01`、`02`…）；
  - 九个数：`filmId` / `printId`，`ev`←cameraEv、`grain`←grainAmount、`halation`←halationAmount、
    `tempK`←viewTemperature、`contrast`←viewContrast、`sat`←viewSaturation、`latitude`←printLatitude；
  - author `@YOU`、ts、swatches（`Archive.swatchesFor`）。
- `presetAlreadyIn(shelf, Look)`（static）：按九个数做去重，只认 `mine` 行。
- 说明页（ⓘ 说明）加一段「创建预设」：只写这台手机，不联网、不发帖。

### Library.java

- `void reloadRecipes()`：编辑器在导出页创建后，让「03 创意工坊」和全览页立刻看到这条。

## 验证（无 adb，离屏）

- `PresetCreateProbe`（`app_process` + 反射 `MainActivity$Look` / static helpers）**25/0**：
  标题/序号/base/九个数/纸张/author/mine/id/code/swatches；
  同胶片第二条 = `02`、code = `R-002`；相同九个数命中去重、不同 ev / 公开行 / 不同纸张不算；
  空胶片仍能生成标题（UI 会先拦）。
- 包内自证：dex md5 与 build 一致；`PresetCreateProbe` / `HeroListProbe` / `RecipeDeleteProbe` 字符串 0；
  `createPresetFromExport` / `presetFor` / `presetAlreadyIn` / `reloadRecipes` 在 dex；
  aapt `986 / 1.7.8bi`；apksigner v2+v3；zipalign 16 KiB OK。
- 审计 468 < 490、契约 19/19。

## 边界

- 预设沿用创意工坊的既有定义：**九个数**（胶片、相纸 + 七个 look 字段），
  不含裁切/旋转/片边/画框/强度，也不含光学页那 66 个数 —— 应用时只替换这九个。
- 标题自动生成（胶片名 + 同胶片序号），没有改名入口；公开上传仍是创意工坊 › 上传预设。
- 未装真机：导出面板的实际版式（多了 46 dp）、按钮点击、创建后的「我的」刷新要实机点一次。
