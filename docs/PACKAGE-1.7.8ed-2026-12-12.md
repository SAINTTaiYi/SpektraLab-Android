# 1.7.8ed / 1059 — 旧「预设」自动迁入创意工坊「我的」

本地交付；未装真机、未发版、未提交。

## 1. 包

- `/sdcard/Download/SpektraLab-1.7.8ed-arm64-v8a.apk` = `SpektraLab-dev.apk` = `app/build/SpektraLab-complete.apk`
- **31,210,451 B**，SHA-256 `8406a4200e9b52bf3a55164574dbcbe2d7f836161d2ff2546aeef7044bb858db`
- `classes.dex` md5 `4414d2112db6f2d222714b35dc6fa104`
- 11 个 `.so` 与 1.7.8ec 逐字节相同；`fotufilm/assets.id` 仍 `633d29999f3cae9a`（本次没动 fotufilm 资产，**升级不会再解包 48 MB**）
- `aapt`: `app.spektralab` 1059 / `1.7.8ed`；`apksigner verify`: v2+v3 通过
- 审计 483 < 490；契约 19/19

## 2. 做了什么

新增 `RecipeLegacy.java`（约 170 行），在 `buildUi()` 的 `loadUiFonts()` 之后调用一次。

- 读 `SharedPreferences("presets")/list`（1.7.4t 起的旧预设：`{name, at, look}`）。
- 每条生成一个 `Recipe`：
  - `id = legacy:<at hex>:<name hash>:<index>`（稳定、不与服务器 id 冲突）
  - `code = R-L01 …`，`title = 旧 name`（空则「未命名预设」），`ts = at`
  - `filmId = look.film`，`printId = look.print`，`base = filmId`
  - **`lookJson = look` 原文整份**（应用时与旧预设完全一致，包括片边/日期/光学/粒度）
  - 卡片上六个数字从同一 look 取：`cEv / grain / halation / vT / vC / vS / lat`
  - `swatches` 按 `Archive.filmColor(filmId)` 派生四色
  - `src = SRC_LOCAL`，`mine = true`，`featured = false`，`author/descr` 空
- `Recipe.file(...)` 写进 `recipes/mine`。

**旧接口一行没动**：`presetList()` / `storePresetList()` / `showPresetsPanel()` 全部保留，设置 → 工作区 → 预设 的列表、应用、分享、删除、保存、剪贴板导入照旧。

## 3. 幂等与删除

- 迁移完成才写 `presets/migrated_recipes_v1`；中途崩溃会重跑，靠稳定 id 去重。
- 用户从「我的」删掉迁移卡后，**下次启动不会复活**（标记已写）。
- 旧 `presets/list` 只读：不删、不重排、不改写。

## 4. 验证

- 源码离屏探针 `LegacyProbe`（内存 SharedPreferences + `ContextWrapper(null)`）：
  - 3 条旧预设（其中 1 条缺 `look`）→ `migrate1 2`，`mine` 2 行；
  - `row0` C200 冷调 / `fotu:c200` / `ev -0.2` / `lat 3`；`row1` PORTRA WARM / `kodak_portra_400` / `ev 0.3` / `lat 1`；
  - 第二次 `migrate2 0`；旧 list 仍 392 字节。
- **包内 dex 与源码输出逐字相同**（APK 的 `classes.dex` + `LegacyProbe` 合成单 jar 跑同一断言）。

## 5. 边界

1. 旧预设**没有记录来源照片**，迁移卡的封面会按位置借一张当前「最近编辑」的图；检验单同理。想绑定，重新用导出页「+ 创建预设」存一次即可。
2. 旧预设只有名字和 look，没有作者/说明/色卡/公开行；迁移不会把它上传到云端（仍只是「我的」里的本地卡）。
3. 列表里 `look` 缺失或损坏的条目跳过（不编造）。
4. 迁移发生在进入主界面时；如果用户升级后直接看「我的」，卡片已经在。
