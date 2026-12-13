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
