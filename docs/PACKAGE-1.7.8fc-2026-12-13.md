# SpektraLab 1.7.8fc (1084) — 增量下载/校验失败后在应用内下载完整包

**本地交付，未发版、未 push、未改正式 update.json / KV。** 1085 / 1.7.8fd 与 1084
同一份代码，只有版本号不同；它在真机上完成了新 UI 的第二次全量回退，**现在是本地最新**
（设备上装的就是 1085）。

## 交付

| | |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8fc-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 34,278,717 B |
| SHA-256 | `1133f62e90ad7114f2548d2249be72fff49e83889e26a7aa659385f1dfc32a83` |
| 版本 | 1084 / 1.7.8fc（两棵树 manifest 已改回 1081 / 1.7.8ez 作为基线） |
| dex | 2,349,060 B，md5 `3574ff3b7548a94de48e000517aca890` |
| engine | `3f7053a1c8bced3050424837ef1e006d`（与 1.7.8ex 相同） |
| libspkpatch | 70,664 B，md5 `d0c2ea84a16723deff287ca397f5c7ef` |
| pack-core / pack-fotu | `beb124a8…` / `6c9e1aa4…` |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 1083） |

## 行为变化

1. **TIMEOUT_ERROR（增量下载失败）**：不再有「浏览器下载」。左「继续增量 (N%)」，
   右（强调）「下载完整包 · X MB」→ `fallbackFull()` 在同一张卡片里下载完整 APK。
2. **VERIFY_ERROR（增量校验失败）**：左「稍后更新」，右（强调）「下载完整包」。
   文案明确「完整包在应用内下载并校验，安装前不会打开浏览器」。
3. **全量下载中断**：`state.delta=false` 时显示「取消 / 继续下载 (N%)」，`.part` 保留，
   Range 续传。
4. **全量校验失败**：显示「取消 / 重新下载完整包」；完整包的坏 `.part` 已在校验失败时删除。
5. `fallbackFull()` 切到全量前删除已无用的增量 `.part`，避免两份缓存占空间。
6. 全量下载复用既有下载器：8 s/12 s 超时、206/200/416、双 SHA、暂停/续传、后台线程、
   安装器（显式 URI 授权 + `ACTION_INSTALL_PACKAGE` 兜底）。全程不调用 `openBrowser()`。

`canFull()` 为假（清单没有 `full.size` / URL）时按钮置灰，不会假装能下。

## 实测（不装包）

### UpdateManager（包内 dex + 真 JNI，app_process）

| 场景 | 结果 |
|---|---|
| 增量 SHA 失败 → 点「下载完整包」 | `VERIFY_ERROR` → fallback → `READY`，34,278,717 B，sha `1133f62e…`，12.2 s |
| 增量 HTTP 404 → 点「下载完整包」 | `TIMEOUT_ERROR` → fallback → `READY`，同上，8.6 s |
| 1084→1085 增量 SHA 失败 → fallback | `READY`，sha `7d46e853…`，8.8 s |
| 全量 `/gh/apk` Range | `HTTP/2 206`，`content-range: bytes 0-99/30927827` |

### UI（真控件离屏，393×852@3.25）

`/sdcard/Download/flow-fallback/`：中文/英文 × 浅/深 × timeout/verifyfail。
- timeout：`■ 增量下载失败 · 已缓存 39% (0.95 MB)` / `可以直接在应用内下载完整包并安装，不需要浏览器` / `继续增量 (39%)` / `下载完整包 · 29.6 MB`，总高 691 dp，脚 125 dp。
- verifyfail：`■ 增量包校验未通过 · 请下载完整包` / `完整包在应用内下载并校验，安装前不会打开浏览器` / `稍后更新` / `下载完整包 · 29.6 MB`，总高 691 dp，脚 125 dp。
- 英文：`Delta download failed · 39% cached (0.95 MB)`、`Delta verification failed · download the full package`，无中文残留。

## canary（已临时部署，测试后必须恢复）

现有 `spektralab-update` Worker 插入 `/api/update/latest`，原脚本备份在 KV
`backup/update-worker-20261213`（26,890 B，SHA `20d66618…`）。当前 patched SHA
`8bec0c3d…`。

| 当前 vc | 目标 | patch | full |
|---|---|---|---|
| 1082 | 1084 / 1.7.8fc | 2,845,784 B，**sha 故意写 64 个 0** | 1084，34,278,717 B，sha `1133f62e…` |
| 1083 | 1084 / 1.7.8fc | 1,106,456 B，**sha 故意写 0** | 同上 |
| 1084 | 1085 / 1.7.8fd | 14,538 B，**sha 故意写 0** | 1085，34,278,717 B，sha `7d46e853…` |

**patch sha 是故意错的**，这一轮就是要看 `VERIFY_ERROR` 之后能不能只用 app 内全量下载完成安装。
本地服务 `python3 ~/spk-debug/canary/canary_server.py 8772`（PID 9757，`termux-wake-lock`），
`.hdiff` 约 320 KB/s、`.apk` 约 4 MB/s（33 MB ≈ 8.5 s）。

建议顺序：1083 →（校验失败）→ 下载完整包 → 1084 →（1084 上再校验失败）→ 新 UI 下载完整包 → 1085。
两次都应由系统安装器完成，不出现浏览器。

## 门禁

- `scripts/audit.py`：9 条全绿，swallowed 488 < 490
- `tools/contract-tests/run.sh`：19 passed / 0 failed
- `check-libs`：12 库闭合；`check-apk-assets`：67 SPIR-V；zipalign 16 KiB
- 1084 包内无探针字符串；`UpdateDialog` / `UpdateManager` 两树同步

## 边界 / 未做

- 正式 Worker / D1 / GitHub Release / KV `latest` / `update.json` 均未动。
- 真机只验证到 1083 的增量安装；本轮 1084/1085 需用户实机点两次。
- 全量 URL 必须直出 APK（新 API 的 `full.url` 是 GitHub release 资产；扁平清单回退
  `https://update.workshop.skin/gh/apk`，已实测 206）。若清单只剩官网页面，应用内无法下载。
- 全量下载失败没有浏览器出口；这是有意的（用户要求），网络彻底不通时只能稍后再试。
- 未跑弱机/低存储；33 MB 全量下载需要约 34 MB 缓存空间。


## 2026-12-13 真机验证（用户确认「测试成功」）

两次完整链路都通过：1083 →（增量校验失败）→ 应用内下载完整包 → 1084；1084 →（新 UI
再次校验失败）→ 应用内下载完整包 → 1085。全程没有打开浏览器，安装器正常启动。

- 设备当前：**1085 / 1.7.8fd**，SHA-256 `7d46e8533ccf43de8c9298780cb779634304d9b41ac9c4914732f9f500b9d3dd`，34,278,717 B。
- 本地最新改为 1085（与 1084 同代码）；`/sdcard/Download/SpektraLab-1.7.8fd-arm64-v8a.apk` = `SpektraLab-dev.apk`。
- 下一次正式发版 versionCode 必须 **>1085**（建议 1086 / 1.7.8fe 起），否则无法覆盖安装。
- canary Worker 已从 KV `backup/update-worker-20261213` 恢复（26,890 B，SHA `20d66618…`），
  `/api/update/latest` 恢复 404；`latest.json` 仍是 1071 / 1.7.8ep；站点 200。
- 本地 8772 服务已停止；`~/spk-debug/canary` 只保留 1085 包与 1084→1085 补丁作证。
- `tools/update-worker` 正式 D1 Worker 仍未部署；本次只验证客户端与临时路由。
