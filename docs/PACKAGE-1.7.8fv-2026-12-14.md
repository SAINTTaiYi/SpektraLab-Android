# 1.7.8fv / 1103 — 正式发版（2026-12-14）

自 **1.7.8fl / 1093** 以来的 10 项。GitHub Release、KV、update.json、D1 全部已更新。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8fv-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **31,308,897 B**，SHA-256 `fbd355a3a63a78666d2758b70a877456d80c9cdc9220699904a7608cd72fefd0`
- versionCode **1103** / versionName **1.7.8fv**，v2+v3（证书 `ecb8a401…`），16 KiB 对齐
- `classes.dex` 2,379,828 B `468813d768d30b2c4f13f1173b9bd11b`
- `libspektrafilm_engine.so` `b63ac969d60a48c17edeb5c47b331c9c`（3,039,080 B，日期镜像）
- `libfotufilmhost.so` `d6b8f8c97b459be9a087fb6ce0fd580d`（17,452,448 B，日期镜像）
- `libraw.so` `8c67d26ce1915d6f9cfc158c438ded30`（1,497,456 B，JXL DNG）
- 其余 `.so` 与 1093 逐字节相同；pack-core 未动
- 差分：`patch_1093_to_1103.hdiff` **15,220,688 B**，SHA-256 `905e71f4e43fd63370cc9a8560f4fc176e366abe44782b4448c73fc47ae7a64b`

## 内容（1093 → 1103）

1. 画布闪退：live 位图池回收了 `CompareView` 正在画的那张（今日 19 例）。只 retire 不 recycle + `usable()`。
2. E-9000 `pixel copy incomplete 0/N`（今日 16 例）：0 是「被新帧取代」，重试一次仍 0 则安静收尾。
3. 竖幅画面内日期上下镜像 / 角点错位：两引擎 `turned` 分支改为 `s = s_base − y`、`t = t_start − x`。
4. 场景宽容度膝盖顺序：四个 wire 值发送前统一夹取。
5. 原图全尺寸导出 RAW：按文件尺寸重开会话，不再只给画布预览尺寸。
6. 按胶卷分类：导出写 `SPK1|film|paper` 到 JPEG ImageDescription，卸载重装后读回。
7. 片边设置：进入自动隐藏直方图、面板 400 → 258 dp、整张缩小全览。
8. 批量导出：按画布配方冲洗，每张保留自己的构图。
9. DNG 1.7 / JPEG XL（三星 Expert RAW 12/50 MP）可直接导入。
10. 导入缓存回收：按「有没有帧指向」清私有副本，设置里可看可清。

## 发布状态

- GitHub Release `v1.7.8fv`（target master `1fe94e2`），三资产：两个 APK + 补丁。
- `update.json`（两树）= 1103 / 11 条 notes / 31,308,897 / `fbd355a3…`；`headline` 一句摘要。
- KV `latest` 已合并写入（保留 `group` 群二维码，无 `notice`）。
- D1 `releases` 1103（`changelog_since=1093`）、`patches` 1093→1103。
- 站点首页读到 `v1.7.8fv · 1103 · 2026-12-14`、31.3 MB、sha 前缀。

## 验证

| 项 | 结果 |
|---|---|
| 两个域名 `/latest.json` | 1103 / 1.7.8fv / 31,308,897 / `fbd355a3a6…` |
| `/download` 跟随 302 | 200，31,308,897 B，sha 一致 |
| `/download` Range | 206，`bytes 0-99/31308897` |
| `/gh/apk` 全量 | 200，31,308,897 B，sha 一致 |
| `/gh/apk` Range | 206，`bytes 0-99/31308897` |
| 补丁下载 | 15,220,688 B，sha `905e71f4…` 与 D1 一致 |
| `/api/update/latest?vc=1093` | 10 条 + patch |
| `vc=1092` | 11 条（1093 的一行 + 本次 10） |
| `vc=1071` | 29 条（1092 的 18 + 1093 的 1 + 本次 10） |
| raw.githubusercontent update.json | 1103 / 11 条 |
| jsDelivr purge | finished |

## 国内镜像（Gitee，已完成）

- Gitee Release **`v1.7.8fv`**（id `1453155`，tag `v1.7.8fv`），两个附件：
  - `SpektraLab-1.7.8fv-arm64-v8a.apk` 31,308,897 B
  - `patch_1093_to_1103.hdiff` 15,220,688 B
- 匿名下载实测：APK 16.8 s（≈1.87 MB/s），补丁 9.8 s（≈1.55 MB/s），两者 sha256 与 GitHub 逐字节一致。
- 站点 Worker 的镜像上限已改为 `GITEE_TO_CODE = 1103` 并部署（sha256 `eddb72577fe26e73321878491f6c4c9ca9041351e2313a95871369fded62c058`）。

CN 现在的路径：

| 入口 | CN | 其它地区 |
|---|---|---|
| `/download` | 302 → `gitee.com/.../v1.7.8fv/SpektraLab-1.7.8fv-arm64-v8a.apk` | 302 → GitHub 固定名 |
| `/latest.json` | `mirror_url` = 同一个 Gitee 直链 | 同（镜像链接） |
| `/api/update/latest?vc=1093` | `full` = Gitee、`patch` = Gitee `.hdiff` | GitHub 全量 + GitHub 补丁 |

`/api` 边缘缓存键含 `GITEE_TO_CODE`（`/__update/<vc>/<abi>/<cc>/<to>`），改上限不会再发旧答案。
绑定 `ADMIN_TOKEN`（`keep_bindings:["secret_text"]`）/ `DB` / `SPEKTRALAB_KV` 已回读核对，`/api/health` 三项齐全。
两条路径的判定用 node 单测（8 例）覆盖：CN 1103 → Gitee；CN 1093 → fl；US 1103 → GitHub；CN 1093 → Gitee 全量+补丁；US 1093 → GitHub 全量+补丁；CN 1092 → Gitee 全量、补丁 null；`/latest.json` 两档 mirror 正确。

## 未做

- 未在真机安装（本机不能 `pm install`）；Activity/相册/通知/锁屏未验。
- 1092 → 1103 的补丁（1092 客户端走完整包）。
