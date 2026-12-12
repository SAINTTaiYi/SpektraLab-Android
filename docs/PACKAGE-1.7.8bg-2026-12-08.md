# SpektraLab 1.7.8bg / 984 — 创意工坊：删除 / 移除预设

日期：2026-12-08 02:25
包：`/sdcard/Download/SpektraLab-1.7.8bg-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,612,357 B
SHA-256：`963fdf268659a78d2843169853d406820f3ff64481d3dbce48199781a05eabfc`
versionCode / name：**984 / 1.7.8bg**（上一版 983 / 1.7.8bf）
`classes.dex` 1,866,188 B，md5 **`b7153047da0b720ca95654f9b941d62a`**
签名 v2+v3（证书 `ecb8a401…`，可直接覆盖 983）；16 KiB 对齐；11 库闭合；67 SPIR-V
引擎 .so 与 983 逐字节相同（engine `5bb6a509…`、fotu host `4bd1ae93…`、fotu jni `06378d6e…`）
备份 `~/spk-debug/dev-984.apk`

## 报障

「我的」界面长按预设没有任何反应，点开检验单也没有删除按钮。

## 根因

检验单里的删除行只认 `Recipe.isMine()`（本机是否持有 `owner:<id>` 令牌）。用户「我的」里的 5 条是：

- 3 条本机归档（`local-…`，R-013 / R-014 / R-015 —— 编号是对着 12 条随包预设算出来的）；
- 2 条被收藏的随包预设（R-002 KLEIN BLUE HOUR / R-004 FUJI GREEN SHADE）。

前三类都没有上传令牌（本机归档从未发布；随包预设不属于任何上传者）⇒ 删除行不显示；
卡片上也没有任何长按处理。D1 `recipes` 表当前 0 行，所以不存在「服务端有、本机没令牌」的情况。

另：`⌫`（U+232B）在 IBM Plex Mono 子集里没有字形，会渲染成豆腐块 ⇒ 统一改成 `×`。

## 改动（两棵树同步）

### Recipe.java

- `inMyShelf(c, r)`：`r.mine || r.saved || isMine(id)` —— 本机归档 / 已收藏 / 本机发布，三者都算「我的」。
- `unkeep(c, r)`：只把行从「我的」拿掉 —— 删本机归档 JSON、清 `saved:` / `mine:`、同步内存里的
  `r.saved` / `r.mine`；不碰公开板，不发网络请求（没有令牌时服务端只会回 403）。

### Library.java

- 检验单（配方检验单）底部：
  - 有 `owner` 令牌 →「删除这条预设 ×」两段确认 → `deleteOwnRecipe`（DELETE + forget，404 也当已删）；
  - 否则 →「从我的移除 ×」两段确认 → `Recipe.unkeep` + `refreshShelf()`。
- 所有 `RecipeCard` 增长按：`Recipe.inMyShelf` 成立才响应 → 弹确认单
  （`DELETE · 删除预设` / `SHELF · 从我的移除`），[取消] [删除/移除]；
  说明文字按来源分三种：本机归档「这条只存在本机，删除后不可找回。」/
  随包预设「会从「我的」移除。这是随包预设，创意工坊里没有这一条。」/
  公开收藏「会从「我的」移除，创意工坊里这一条还在。」
- `⌫` → `×`（字体缺字形）。

## 验证（无 adb，全部离屏）

- **逻辑探针**（真 `Recipe` 代码 + 内存 SharedPreferences 假实现，`RecipeDeleteProbe`）：19 项全过。
  file → shelf → inMyShelf → unkeep → shelf 消失；saved 随包 → inMyShelf → unkeep 清标志；
  owner 令牌 → isMine/inMyShelf；无关行不响应。
- **真控件离屏渲染**（包内真字体、393×852@3.25）：
  - `/sdcard/Download/recipe-del/recipe-sheet-{light,dark}.png` —— 检验单底部「从我的移除 ×」
  - `/sdcard/Download/recipe-del/recipe-confirm-{light,dark}.png` —— 长按确认单
  - 局部：`crop-sheet-row.png`、`crop-confirm.png`
- 包内自证：dex md5 与 build 一致；`RecipeDeleteProbe` 字符串 0；`unkeep` / `inMyShelf` /
  `confirmRemove` 在 dex；aapt `984 / 1.7.8bg`；apksigner v2+v3；zipalign 16 KiB OK。
- 审计：swallowed 468 < 490，其余规则全在基线；契约 19/19。

## 边界

- 未装真机：长按手势、确认单动画、移除后的列表刷新要实机点一次。
- 不是本机发布的公开行没有令牌，服务端删不掉 —— 这是无账号设计的既有边界；
  「从我的移除」只影响这台设备的「我的」，公开板不动。
- 随包预设被移除后不会在创意工坊重新出现（随包 12 条本来就不进公开页），说明文字已如实写明。
- 公开行被「从我的移除」后只清收藏；下一次拉取索引时服务端的真实行仍在。
