# SpektraLab 1.7.8gk / 1118 正式发版（2026-12-15）

自 **v1.7.8fv (1103)** 以来的修复、优化与新增已发布。发版执行时间：2026-12-15 21:09 +08。

## 一、产物

- `/sdcard/Download/SpektraLab-1.7.8gk-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **31,915,105 B**，SHA-256 **`9e478dbb190f468c37aab78e950773b16176ae3cec5d48422216a709d06c724d`**
- versionCode **1118** / versionName **1.7.8gk**（`ApkInfo` 读包确认；`aapt` 同）
- v2+v3 签名，证书 `ecb8a401…`（与 1.7.8fv 相同，可覆盖安装）；16 KiB 对齐、12 库闭合、67 SPIR-V
- 包内：`classes.dex` 2,429,992 B md5 `03dee6fcc60e8afb5d48d70fc786bcea`；`libspektrafilm_engine.so` 3,039,928 B md5 `7d48ae1f9ea0e008c577a6477cd51a61`；`libfotufilmhost.so` 18,846,544 B md5 `a431680c…`；`libraw.so` 1,498,032 B md5 `e3f44be0…`
- 相对 1.7.8fv 变 14 个条目：Manifest、`classes.dex`、`assets/i18n/en.tsv`、`assets/pack-fotu.lz`、`assets/fotufilm/assets.id`、engine、fotufilm host/jni、libraw/libraw_r（+ META-INF）
- 门禁（本版已在本地完成）：audit swallowed 489<490 全绿、contract 19/19、Z50 金标 `913ed9890ef57520`（新 engine）、check-libs 12、zipalign/apksigner 通过

## 二、GitHub Release

- Tag **`v1.7.8gk`**，目标 master，release commit **`d38f63e230b49a2606f78a414bfde1d7adc51c7c`**（`3df89a7` 之上，含自 fv 以来全部本地未提交源码/报告）
- Release commit message: `release(1.7.8gk/1118): 自 v1.7.8fv 以来的 8 项修复、4 项优化与 2 项新增`
- Release URL: https://github.com/SAINTTaiYi/SpektraLab-Android/releases/tag/v1.7.8gk
- 14 个资产：`SpektraLab-1.7.8gk-arm64-v8a.apk`、`SpektraLab-arm64-v8a.apk`（同字节），以及 12 个 `.hdiff` 补丁
- Release 正文：`~/spk-debug/relnotes-1.7.8gk.md`（同时拷到 `/sdcard/Download/relnotes-1.7.8gk.md`）

### 差分补丁（1093/1103/1108–1117 → 1118）

| from | 大小 | sha256 | 文件 |
|---|---:|---|---|
| 1117 | 2,599,024 B | `5e8c7f1dd19deabd…` | `patch_1117_to_1118.hdiff` |
| 1116 | 2,620,955 B | `a98b1a1aa21cba35…` | `patch_1116_to_1118.hdiff` |
| 1115 | 2,620,904 B | `151ff6cb7a382d4b…` | `patch_1115_to_1118.hdiff` |
| 1114 | 15,068,005 B | `6b3a4777ba124c11…` | `patch_1114_to_1118.hdiff` |
| 1113 | 15,068,082 B | `7a6257b247fc0d94…` | `patch_1113_to_1118.hdiff` |
| 1112 | 15,068,057 B | `3bcdac52603aa171…` | `patch_1112_to_1118.hdiff` |
| 1111 | 15,068,282 B | `749a267a120fbf62…` | `patch_1111_to_1118.hdiff` |
| 1110 | 15,068,570 B | `b0ea33baa562f9a5…` | `patch_1110_to_1118.hdiff` |
| 1109 | 15,068,325 B | `2a5935f8080374e6…` | `patch_1109_to_1118.hdiff` |
| 1108 | 15,068,608 B | `296421516f53aa37…` | `patch_1108_to_1118.hdiff` |
| 1103 | 16,245,407 B | `5635c2911209da33…` | `patch_1103_to_1118.hdiff` |
| 1093 | 16,296,030 B | `c912ae0784c16033…` | `patch_1093_to_1118.hdiff` |

- 基座取自 `~/spk-debug/delta-bases/`（构建自动归档）。**1104–1107 未包含**（本版补丁预算取舍），那几版客户端自动回落完整包。
- 补丁证据与 manifest：`~/spk-debug/delta/1.7.8gk/release.json`、`~/spk-debug/delta/1.7.8gk/*.hdiff`
- 实测：下载 `patch_1103_to_1118.hdiff` sha256 `5635c2911209da33c760d05e4813e876ccf38587053c31832705dea058ead221` 与 release.json 一致；`hpatchz -f` 用 1.7.8fv 基底应用得到 sha256 `9e478dbb190f468c…` = 发布 APK（逐字节）。

## 三、D1 / API（`spektralab-update` + D1 `8223d7ee…`）

- `POST /api/admin/release` → `{"ok":true,"versionCode":1118,"patches":12}`
- `releases` 行：1118 / 1.7.8gk / buildDate 2026-12-15 / **changelog_since 1104** / 14 条 changelog / summary「自 v1.7.8fv 以来的 8 项修复、4 项优化与 2 项新增」
- `patches` 表：12 行（from = 1093、1103、1108–1117）
- `/api/health` → `{"ok":true,"db":true,"kv":true,"keys":["ADMIN_TOKEN","DB","SPEKTRALAB_KV"]}`
- `/api/update/latest?vc=1103&abi=arm64-v8a` → versionCode 1118、versionName 1.7.8gk、patchState `available`、changelog 14 条、patch = `1103→1118`（16,245,407 B，sha `5635c291…`）、full = GitHub versioned asset
- vc=1117 → 1118 + patch 1117→1118（2,599,024 B）+ 14 条 changelog；vc=1093 → 同上（patch 1093→1118）；vc=900 → 1118、patchState `too_old`、patch=null、43 条累积 changelog

## 四、KV `latest` 与 `/latest.json`

- 通过 `PUT https://update.workshop.skin/admin/latest` 写入合并后的 manifest（保留 `group` version 20261212 / `group_qr_2`），`{"ok":true,"bytes":11482}`
- 两域名 `/latest.json?t=`：`1118 / 1.7.8gk / 31,915,105 / 9e478dbb190f… / 15 条 notes（首行下载地址）/ group 20261212`
- 当前 `mirror_url` 由 Worker 动态计算：因 1118 尚未上 Gitee（`GITEE_TO_CODE=1103`），`/latest.json` 给出 `https://update.workshop.skin/gh/apk`（同字节的 Worker 边缘代理），不是坏链接

## 五、验证摘要

- `GET /download` → 302 `.../releases/latest/download/SpektraLab-arm64-v8a.apk` → 302 `.../releases/download/v1.7.8gk/SpektraLab-arm64-v8a.apk` → 302 release-assets → **200，content-length 31,915,105**；完整下载 sha256 = `9e478dbb…` ✓
- `GET /gh/apk` Range 0-99 → **206** `content-range: bytes 0-99/31915105` ✓
- GH Release 资产：14 个，APK 两件各 31,915,105 B，补丁大小与本地一致 ✓
- 首页 `https://spektralab.workshop.skin/`：含 `1.7.8gk`、`1118`、`31.9 MB`、`9e478dbb`；下载入口 `/download`；`1.7.8fv` 计数 0 ✓
- GitHub `raw/master update.json`（经 API）：1118 / 1.7.8gk / 31,915,105 / `9e478dbb…` ✓
- jsDelivr purge `finished`，`fastly.jsdelivr.net/.../update.json` 返回 1118 ✓

## 六、Gitee 国内镜像与 Worker 更新

- Gitee release **`v1.7.8gk`**（id 1458411）已建，13 个附件全部上传：`SpektraLab-1.7.8gk-arm64-v8a.apk` 31,915,105 B + 12 个 `.hdiff`（与 GitHub 清单一致，均 201）。
- 匿名下载实测：APK sha256 `9e478dbb190f468c37aab78e950773b16176ae3cec5d48422216a709d06c724d` ✓；`patch_1103_to_1118.hdiff` sha256 `5635c2911209da33c760d05e4813e876ccf38587053c31832705dea058ead221` ✓。
- Worker `spektralab-update` 已更新部署：仅将 `const GITEE_TO_CODE = 1103;` → `1118`（断言恰 1 处），metadata 保持 `main_module=worker.js`、`compatibility_date=2026-01-01`、绑定 `DB (d1 8223d7ee…)`、`SPEKTRALAB_KV (kv 5776691a…)` + `keep_bindings:["secret_text"]`；部署后 `/api/health` keys = `ADMIN_TOKEN, DB, SPEKTRALAB_KV`（secret 保留）。本地参考 `~/spk-debug/worker-src/worker-20261215-gitee-1118.js`（sha256 `b910a8e8…`）。
- 线上验证：`/latest.json?t=` → `mirror_url = https://gitee.com/onefishgeeklight/SpektraLab-Android/releases/download/v1.7.8gk/SpektraLab-1.7.8gk-arm64-v8a.apk`；`/gh/apk` → 302 到 Gitee；`latest.json` 仍 1118 / group 20261212。
- 注：本机当前出口被 Cloudflare 判为非 CN，所以 `curl /api?vc=1103` 实测返回 GitHub URL（`isCN=false` 分支）；CN 分支走同一函数，`GITEE_TO_CODE=1118` 已由 `mirror_url` 变为 Gitee 证实，且 12 个补丁 + APK 均在 Gitee，CN 手机应拿到 full/patch 全 Gitee。

## 七、待办 / 边界（诚实）

- **未装真机**（无 adb）：更新弹窗、下载/安装、新功能观感待真机确认。
- 1104–1107 这四版仅本地存在、未归档进本版补丁（见 §二），从它们升级会走完整包。

## 八、发布说明条目（与 update.json notes 一致）

1. 下载地址 spektralab.workshop.skin/download
2. 新增 · 胶片货架分类与搜索：新增「常用」「收藏」，支持品牌 / 型号 / 乳剂代号 / 中文别称
3. 新增 · 胶卷管理：长按 02 胶卷可改分组或删除整卷，卷内长按多选删照片
4. 优化 · 设置页滚动手感：重写惯性滑动，松手不再立刻停住
5. 优化 · 更新弹窗：无可用增量包时说明原因
6. 优化 · 预设九个数放宽到控件真实范围（曝光 ±4、颗粒 0–2、光晕 0–4）
7. 优化 · 去掉 fotufilm / 冲印面板底部那行说明小字
8. 修复 · 胶片搜索「红凤凰」等别名：一直在片库却搜不到，炮塔 / 全能 / 5219 同样失效
9. 修复 · 反转片 + 片边 E-9000：缓存负片与片边布局不匹配时重印失败，现自动重建重试
10. 修复 · 改参数不出图：渲染期间的实时预览请求被丢弃；位图池跨线程竞争
11. 修复 · 拖过参数后新照片按旧档位渲染（liveParamEdge 污染）
12. 修复 · 导入 .docx / .mp4 等非照片：前置拦截并明确提示
13. 修复 · 创意工坊对比图 / 封面整片纯黄：改用本机现冲，九个数按各自量纲存储
14. 修复 · fotufilm 解不了三星 DNG 1.7 JPEG XL（Expert RAW 12/50 MP）
15. 修复 · LibRaw 0.22.2 X-Trans 每 496 行一条发丝（升级 0.22.3）

headline：自 v1.7.8fv 以来的 8 项修复、4 项优化与 2 项新增
