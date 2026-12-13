# 实际部署形态（2026-12-13，1.7.8fk 起）

**不是独立 Worker。** 2026-12-13 部署时，运维用的 Cloudflare token 没有
`workers-routes.write`，创建不了 `update.workshop.skin/api/*` 的 route，所以 API
**合并进了现有的 `spektralab-update`**（它本来就挂在 `update.workshop.skin/*`）。

## 形态

- worker：`spektralab-update`（原有的站点 / `/latest.json` / `/download` / `/gh/apk` / `/admin/*` 一个字节没动）
- 合并方式：原 `export default {` 改名为 `const __spektralabSite =`，文件末尾追加
  `__updateApi` + `__apiFetch` + 新的 `export default { fetch }`，只拦 `pathname.startsWith("/api/")`。
- 新路径：
  - `GET  /api/update/latest?vc=<code>&abi=arm64-v8a`
  - `GET  /api/admin/release` → POST（Bearer `ADMIN_TOKEN`）
  - `GET  /api/health` → `{"ok":true,"db":true,"kv":true,"keys":[…]}`
- 绑定（顺序无关，名字必须一字不差）：
  | 类型 | 名字 | 值 |
  |---|---|---|
  | secret_text | `ADMIN_TOKEN` | 站点同一个 |
  | kv_namespace | **`SPEKTRALAB_KV`**（无下划线） | `5776691aaf3b4749ac250629c36a329e` |
  | d1 | `DB` | `8223d7ee-f02b-4441-ab47-e8dfaf717896` |
- `compatibility_date` 保持 `2026-01-01`（原值）。

## ★ 部署时踩到的

把 KV 绑定名写成 `SPEKTRA_LAB_KV`（多一个下划线）→ 运行期 `env.SPEKTRALAB_KV` 是
undefined → 现有 worker 的 `/latest.json` 立刻返回空。**改绑定时必须原样抄 `/settings`
里的名字**，不要手打。改完用 `/api/health` 的 `keys` 字段核对。

## 回滚

部署前把原始 `content/v2` 的 multipart 正文存进 KV：`backup/update-worker-<ts>`。
回滚 = 读出该 key → 直接 `PUT /accounts/<acc>/workers/scripts/spektralab-update`
（multipart，metadata 用当时的两个绑定，不加 D1）。

## 数据

- D1 表在 `spektralab-logs`：`releases` / `patches`（`schema.sql`）。
- `POST /api/admin/release` 用 `tools/delta-release/release.json`，**注意 URL 是
  `/api/admin/release`，不是 `/admin/release`**（后者仍归站点 worker）。
- Worker 只保留最近 5 个补丁源；更老的客户端拿到 `patch: null` → 完整包。

## 第一次升级仍是全量

1071 里没有 `UpdateManager`（差分 1081 才进来），所以 1071 → 1092 无论如何走完整包。
补丁从「装好 1092 之后」的每一次更新开始生效。公告文案必须这么写。

## 每版的 changelog 只写自己那一版（`changelog_since`）

`/api/update/latest?vc=N` 会**拼接**所有 `version_code > N AND changelog_since > N` 的行。
所以：

- 普通发版：`release.json` 的 changelog 只放**这一版**的条目，`changelogSince` 留空（= 自己的 code）。
- 一次性跳很多版（比如 1.7.8fk 把 1.7.8ep 之后的 18 项一起发）：`--changelog-since 1072`，
  这样从 1071 上来的客户端能看到那 18 项，而 1092 的客户端只看新的一行。
- **不要再 POST 一个已存在的 row 而不带 `--changelog-since`** —— 默认值会把 `changelog_since`
  改回它自己的 code，历史就会漏掉。重新发同一条时把原值写上。
