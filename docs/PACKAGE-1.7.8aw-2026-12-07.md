# 1.7.8aw / 974 — 创意工坊：清空、说明、点赞可撤销、自管

2026-12-07

## 一、这一版做了什么

1. **所有预设已清空**（服务端）：D1 `recipes` 4 条全删、KV 对比图全删、`/health` 回 `recipes:0`。
   随包的 12 条内置预设不动 —— 它们在任何 tab 里都不出现（`rowsFor` 只认 `SRC_PUBLIC` /
   `mine||saved`），因此看不到。03 磁贴的计数改成「创意工坊真正能显示的条数」，空板不再显示 12。
2. **预设 → 创意工坊**：03 磁贴标题、内页标题、"公开预设" 全部改为「创意工坊」；
   条目本身仍叫预设（应用此预设 / 上传预设 / 条预设）。
3. **点赞可取消**：`Recipe.markLiked`（一次闩锁）换成 `toggleLike`（返回 +1/−1）；
   服务端 `/use` 支持 `?d=-1`，`MAX(0, uses-1)` 不会数到负数；卡片与检验单共用 `likeLine()`，
   按第二次就是撤赞，带 toast 回执。
4. **预设说明**：上传单新增「预设说明 · 选填」，2–4 行、上限 200 字；
   D1 新增列 `descr TEXT`，`POST /recipes` 收、`GET /recipes` 回、检验单在标题下整段显示。
5. **自管**：上传时本机生成 32 位十六进制 `owner` 令牌（`Recipe.newOwnerToken()`），
   随 POST 送出、存 prefs `owner:<id>`、**任何 GET 都不返回**。
   检验单里对自己发布的条目显示「删除这条预设 ⌫」，再按一次确认 →
   `DELETE /recipes/<id>` 带 `x-owner`，服务端逐字比对，不符答 403；
   删成功同时清 KV 对比图、清本机 `mine`/`owner`/`liked`/`saved`/`uses`。

## 二、服务端（已上线）

Worker `spektralab-recipes` → https://recipes.workshop.skin
- `tools/recipes-worker/worker.js` sha256 `78a7c4cbac824094fc160c7d96daa5562cd0054407ab38b5b26828b2e8cef808`
  （部署方式：读回线上 → 同 6 处替换 → sha 必须相等 → PUT；8880 字符）
- D1 `recipes`：新增 `descr`、`owner`（默认空串，`ALTER TABLE` 已执行）
- CORS：`GET,POST,DELETE,OPTIONS` + `x-owner`
- 端到端实测：说明中文往返一致；+1 → −1 → 再 −1 得 0（不越界）；
  无令牌 403、错令牌 403、对令牌 200 且行消失。

## 三、客户端改动

`Recipe.java`：`descr` 字段（row / local / wire / json 四处）、`toggleLike`、`addUse(c,r,d)`、
`ownerOf` / `setOwner` / `isMine` / `newOwnerToken` / `forget`。

`RecipeNet.java`：`upload(c,r,owner,back)`、`use(c,r,d)`（`?d=-1`）、
`delete(c,id,owner,back)` + `send()`（同一份 HttpURLConnection 代码，多一个 x-owner）、
`forgetCache()`（离线副本同步删除，避免刷新把它捞回来）。

`Library.java`：改名、上传单说明框、检验单说明段 + 可点击点赞行 + 两段式删除、
`likeLine()`、`deleteOwnRecipe()`、`workshopRows()` / `workshopCount()`。
**相册 03 那条横滑条也改成 `workshopRows()`** —— 它原来直接取 `shelf`，空板时会摆出随包的 12 条内置预设。

## 四、门禁

- `build-dex.sh` 零错误；dex **1,791,384 B / md5 `78a72e48dc490b15192f0d5d93b67e1e`**
- `scripts/audit.py`：swallowed **468 < 490**，其余 0（已知 `format without Locale` 1）
- 包内 dex md5 = 构建目录 ✓；包内 engine `5bb6a509…`（与 973 相同，本版没动 native）
- 证书 `ecb8a401…`（可覆盖安装）；versionCode **974** / versionName **1.7.8aw**

## 五、交付

`/sdcard/Download/SpektraLab-1.7.8aw-arm64-v8a.apk` = `SpektraLab-dev.apk`
= `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`

**30,579,589 B**，SHA-256 `32d64a9db44972fff1d8b5fa3777b704e68a78759f736b710db23aabfbf2d70b`

## 六、未验证 / 边界

- 未装真机：说明框的软键盘/多行高度、删除的两段式观感、撤赞后列表重建的闪烁。
- 「管理」目前只有删除；编辑已发布条目的说明需要再加一条 PATCH（这次没做）。
- `descr` 只在检验单里显示（卡片高度固定 176 dp，多一行会把操作行挤掉）。
- 上传前的 4 条历史数据没有 owner 令牌，已随这次清空一起消失。
