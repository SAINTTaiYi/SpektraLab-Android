# SpektraLab 1.7.8gn / 1121 正式发版（2026-12-19）

自 **v1.7.8gk (1118)** 以来的三个本地版本（1.7.8gl / 1.7.8gm / 1.7.8gn）一并发布。发版执行时间：2026-12-19 21:00 +08。

## 一、产物

- `/sdcard/Download/SpektraLab-1.7.8gn-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **31,919,201 B**，SHA-256 **`5f616bb9f676bd8b3c52086e65c118083cd4659c06db359b11944a2363937996`**
- versionCode **1121** / versionName **1.7.8gn**（aapt 读包确认）
- 包内：`classes.dex` 2,435,808 B md5 `094eab23383b1308ac22eac35485b79c`；`libspektrafilm_engine.so` 3,040,920 B md5 `fbe54bb87f8ec7cd902157ea1e58e789`（与 1.7.8gm 相同）
- 相对 1.7.8gk：`classes.dex`、`libspektrafilm_engine.so`、`assets/resources/vulkan/spk_geometry_resample_df.spv`、`AndroidManifest.xml`
- 签名证书不变（可覆盖安装）；check-libs 12 库、67 SPIR-V、16 KiB 对齐、apksigner verify 通过

## 二、GitHub Release

- Tag **`v1.7.8gn`**，目标 master，release commit **`03e17828420cff400fa6ee93bf94e1dc4f29a60e`**
  （其上依次是 `dfeceff` 1.7.8gn 修复 → `f9124aa` 1.7.8gm → `01bb220` 1.7.8gl → `13113c4` 1.7.8gk）
- Release URL: https://github.com/SAINTTaiYi/SpektraLab-Android/releases/tag/v1.7.8gn
- Release title: `SpektraLab 1.7.8gn / 1121`；正文：`~/spk-debug/relnotes-1.7.8gn.md`（= `docs/relnotes-1.7.8gn.md`，同时拷到 `/sdcard/Download/relnotes-1.7.8gn.md`）
- **21 个资产**：`SpektraLab-1.7.8gn-arm64-v8a.apk`、`SpektraLab-arm64-v8a.apk`（同字节）+ 19 个 `.hdiff`
- 资产 digest 逐项已查（GitHub API `digest` 字段）：APK 两件 `sha256:5f616bb9…` ✓

### 差分补丁（1093、1103–1120 → 1121，共 19 个）

| from | 大小 | sha256（前16） | 文件 |
|---|---:|---|---|
| 1120 | 1,140,223 | `7f9d6bc30f029eaa` | `patch_1120_to_1121.hdiff` |
| 1119 | 2,553,811 | `ae93cf507a9e04f3` | `patch_1119_to_1121.hdiff` |
| 1118 | 2,553,742 | `6273cf686e3f4ba3` | `patch_1118_to_1121.hdiff` |
| 1117 | 2,625,922 | `f34f93bc57b6be5a` | `patch_1117_to_1121.hdiff` |
| 1116 | 2,639,419 | `7b1be764eed83b9f` | `patch_1116_to_1121.hdiff` |
| 1115 | 2,639,205 | `80d69baf37dbc97d` | `patch_1115_to_1121.hdiff` |
| 1114 | 15,087,021 | `f895c57ba2e73b42` | `patch_1114_to_1121.hdiff` |
| 1113 | 15,086,808 | `a201eb8cd91c8b89` | `patch_1113_to_1121.hdiff` |
| 1112 | 15,086,890 | `9b494d93efe5a8dd` | `patch_1112_to_1121.hdiff` |
| 1111 | 15,086,296 | `0fbf52cb469e3f66` | `patch_1111_to_1121.hdiff` |
| 1110 | 15,086,696 | `f53d21fdb637a419` | `patch_1110_to_1121.hdiff` |
| 1109 | 15,086,331 | `98998fe5b5e8f259` | `patch_1109_to_1121.hdiff` |
| 1108 | 15,086,323 | `59a385948cb18177` | `patch_1108_to_1121.hdiff` |
| 1107 | 15,085,901 | `0aa4ae7944b07d55` | `patch_1107_to_1121.hdiff` |
| 1106 | 15,086,495 | `495145f3ecc3c50f` | `patch_1106_to_1121.hdiff` |
| 1105 | 16,264,316 | `7cfe15ad82a911f4` | `patch_1105_to_1121.hdiff` |
| 1104 | 16,262,491 | `aac55dd22ca2886d` | `patch_1104_to_1121.hdiff` |
| 1103 | 16,264,331 | `159ddfae00d8f2a8` | `patch_1103_to_1121.hdiff` |
| 1093 | 16,308,996 | `473ff6281c2401a1` | `patch_1093_to_1121.hdiff` |

- 总补丁 215,031,217 B。**这次 19 个归档基座全包**（上次 1104–1107 未带的也带上）
- manifest：`~/spk-debug/delta/1.7.8gn/release.json`
- `hpatchz -f` 实测：`patch_1118_to_1121.hdiff` 用 1.7.8gk 基底 → sha256 `5f616bb9…` = 发布 APK（逐字节）

## 三、D1 / API（`spektralab-update` + D1 `8223d7ee…`）

- `releases` 行：1121 / 1.7.8gn / buildDate 2026-12-19 / **changelog_since 1119** / **8 条 changelog** / summary「自 v1.7.8gk 以来的 3 个版本：批量显影 / D1 报错 6 项 / vivo 实况徽标」/ full 31,919,201 / sha `5f61…`
- `patches` 表：19 行（from = 1093、1103–1120），总 215,031,217 B
- 直接走 CF D1 API 写入（字段与 Worker `POST /api/admin/release` 的 upsert 相同；本次无 ADMIN_TOKEN 可用）
- `/api/health` → `{"ok":true,"db":true,"kv":true,"keys":["ADMIN_TOKEN","DB","SPEKTRALAB_KV"]}`
- `/api/update/latest?vc=1118` → 1121 / 1.7.8gn / patchState `available`；patch = 1118→1121（2,553,742 B，sha `6273cf68…`）；changelog 8 条
- `vc=1120` → patch 1120→1121（1,140,223 B）；`vc=1103` → 1103→1121（16,264,331 B，changelog 22 条 = 本版 8 + 1118 的 14）；`vc=900` → `too_old`（51 条累积）
- 注：本机出口被 Cloudflare 判非 CN，`/api/update/latest` 返回的 full/patch 是 GitHub URL；CN 分支走 `GITEE_TO_CODE=1121`（已由 `mirror_url` 变 Gitee 证实）

## 四、KV `latest` 与 `update.json`

- KV `latest` 已写：11,402 B；`latest_version_code=1121` / `1.7.8gn` / `apk_size=31919201` / sha `5f61…` / 9 条 notes；`group` 原样保留（version 20261212）；写前备份 `backup/latest-20261219-before-1121`
- `update.json` 已更新并 push（`latest_version_code 1121`、notes 9 条、updated_at 2026-12-19T12:49:28Z）；GitHub raw → 1121 ✓；jsDelivr purge `finished` 后 → 1121 ✓
- `/latest.json?t=1` → 1121 / 1.7.8gn / 31,919,201 / mirror_url = Gitee `.../v1.7.8gn/SpektraLab-1.7.8gn-arm64-v8a.apk` / notes 9
- `/gh/apk` → 302 → Gitee（200 落 `foruda.gitee.com/.../spektralab-1.7.8gn-arm64-v8a.apk`）
- `/download` → 302 链 → 200（31,919,201 B）

## 五、Gitee 国内镜像与 Worker 更新

- Gitee release **`v1.7.8gn`**（id **1480101**）已建；**20 个附件上传**：`SpektraLab-1.7.8gn-arm64-v8a.apk` 31,919,201 B + 19 个 `.hdiff`；加上 Gitee 自动源码包共 22 个 assets
- 匿名下载实测：APK sha256 `5f616bb9…` ✓；`patch_1118_to_1121.hdiff` 2,553,742 B sha `6273cf68…` ✓
- Worker `spektralab-update` 已部署：`const GITEE_TO_CODE = 1118;` → `1121`（恰 1 处），metadata `main_module=worker.js`、`compatibility_date=2026-01-01`、绑定 `DB`、`SPEKTRALAB_KV` + `keep_bindings:["secret_text"]`；部署后 bindings 回读 `ADMIN_TOKEN:secret_text`、`DB:d1`、`SPEKTRALAB_KV:kv_namespace`，`/api/health` 三项齐全
- 本地参考 `~/spk-debug/worker-src/worker-20261219-gitee-1121.js`（sha256 `00a0d17614e7553d41565370ab094263db1b33c51bd3586d83fa35c4ad792852`）；部署前脚本备份到 KV `backup/update-worker-20261219-before-1121`
- 线上验证：`/latest.json?t=1` 的 mirror_url 已是 Gitee；`/gh/apk` 302 → Gitee ✓

## 六、待办 / 边界

- **未装真机**（无 adb）：vivo 方言（实况容器第 5 项）待真机确认；1.7.8gm 的几何/zoom/ANR 修复也待真机复测
- vivo X100 / X200 及更早为 JPG+MP4 双文件，单文件导出可能拿不到徽标（已写进 relnotes）
- 本版 1104–1107 也进了补丁（19 个基座全包）；补丁总量 215 MB，均从归档基座生成

## 七、发布说明条目（与 update.json notes 一致）

1. 下载地址 spektralab.workshop.skin/download
2. 修复 · 批量导出「显影」无反应：批量状态没传进格式矩阵；批量下显影 / 实况重新置灰并说明原因
3. 修复 · fotufilm 推拉档位：换卷后旧推拉档位不合法 → no ±X stop condition；按 0 出片并清空
4. 修复 · 批量导出 + 画框模板：计划阶段就提示，不再逐张报 E-9000
5. 修复 · 导出面板 ANR：进度 tick 不再在 UI 线程 sniffImageSize，按源缓存、后台只测一次
6. 修复 · lens 头读取 ANR：applyLensfun 预读 256 KB→4 MiB 头并缓存；readSourceHead 命中即回
7. 修复 · 四分之一转 E-1001 128 MiB：turns 1/3 的几何分带改矩形 tile；spk_geometry_resample_df 同改
8. 修复 · E-1009 zoom 分带：downscale band 按实际字节逐次减半，不再 132.9 MiB
9. 修复 · vivo 实况徽标：「实况容器」新增 vivo 方言：VCamera 三字段 + EXIF UserComment + vivoMediaExtInfo 尾盒；RomFamily 认 vivo/iQOO

headline：自 v1.7.8gk 以来的 3 个版本：批量显影 / D1 报错 6 项 / vivo 实况徽标
