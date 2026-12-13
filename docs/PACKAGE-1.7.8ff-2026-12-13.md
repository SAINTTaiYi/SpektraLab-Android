# PACKAGE 1.7.8ff / 1087 — 预设对比图没上传成功，别人看到的是自己的照片

日期 2026-12-13 13:16

## 现场（D1 / KV 实证）
`recipes` 表：
- `local-1796880467688`「上传测试2」：`img=0`，KV `spektralab_recipe_images` 里**没有** `img:local-1796880467688`
  ⇒ 对比图从来没有上传成功。
- `local-1796825070015`「预设上传测试1TEST」：`img=1`、KV 有图 ⇒ 参数 → 图片这条链路本身是通的。

客户端因此：`img=0` 的公开行在检验单里借本机帧当对比板（「成片 · 本机冲印」/「NO SAMPLE」），
两台设备各看到自己的一张照片；卡片封面同样借位。

## 三个根因
1. `uploadStrip(value.id, chosen[0], r, …)` 的样本取**表单当前选中的帧**，不是预设自己的
   `sampleUri`；表单没有选中帧（或帧已失效）时直接 `no_sample`，一张图都不生成。
2. 失败分支只把 `warn` 写成「已公开 · 对比图稍后补传」，1.1 s 后关面板 —— **没有任何补传机制**，
   `img` 永远停在 0。
3. `img=0` 的公开行在 `ComparePlate` / `RecipeCard` 里借本机帧，冒充作者照片
   （用户原话：「别的用户看到的也是他自己的照片」）。

## 改法（全在 Library.java）
- `uploadStrip`：先 `sampleOf(r)`（预设绑定的那张），再退回表单选中帧。
- strip 生成后**先落盘** `filesDir/recipe_strips/<id>.jpg`（1024–409600 B 窗口与 worker 一致），
  再 POST；下次命中磁盘直接重传，不必再解码原图。
- 新增 `repairStrips()`：每次 `refreshRemote` 成功后，对 `r.remote && r.mine && !r.img` 的行补传，
  一次一条（成功→重新拉列表→下一条）；失败只记 `strip repair failed <id>: <why>`。
- 上传面板：`no_sample/encode` → 「已公开 · 这张照片本机读不到，没有附对比图」+「关闭」；
  其它 → 「已公开 · 对比图未传上，可点重试」+「重试对比图」（自引用 `again[0]` 重发）。
- `ComparePlate` 新增 `authorOnly`：公开行且无作者图时不加载借用帧，画「作者未附对比图」。
- 卡片封面：别人的无图行不再借位帧（四色占位）；只有 `r.mine || !r.remote` 才借。
- i18n 4 条（两棵树 `tools/i18n/en.tsv`，md5 5ed27c3b…）。

## 交付
`/sdcard/Download/SpektraLab-dev.apk` = `SpektraLab-1.7.8ff-arm64-v8a.apk`
**30,997,601 B**，SHA-256 `745c1f80b5cc4debae704de49e2266c0966a120739d5b819fc86be6669e20a26`
versionCode **1087** / 1.7.8ff（两棵树 manifest），v2+v3（v1=false）。
`classes.dex` 2,354,028 B md5 `4cd1d84b761dc94524e4d499539a6757`。
11 个 .so 与 1.7.8fe 逐字节相同（只改 Java）。

## 验证
- audit：9 条全绿，swallowed 488 < 490。
- contract-tests 19/19。
- 包内 dex 字符串含 `repairStrips` / `recipe_strips` / `uploadStripBytes` / `authorOnly` / `stripFile`。
- `assets/i18n/en.tsv` 含 4 条新译文。
- apksigner：v2 true / v3 true。

## 边界
- 未装真机。
- 已有的 `img=0` 行只有**作者本人设备**、且那张照片还在 `frames` 里（或磁盘已有 strip）才会补传；
  补传成功后其它设备拉到 `img=1` 即显示作者对图。
- 若首次失败原因是 409/413/415，补传会再次失败，只在轨迹里留 `HTTP nnn`。
- `SPK_INCLUDE_DI` 未开（普通包 31.0 MB；1084–1086 的 34.2 MB 是 canary 带 DI 表）。
