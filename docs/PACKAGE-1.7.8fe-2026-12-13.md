# SpektraLab 1.7.8fe (1086) — 版本检查提速与公告/更新优先级

**本地 bugfix 交付：未发版、未 push、未改正式 update.json / KV / Worker。**
（正式发版只在用户明确说「发版」时进行；本版只是修 bug，versionCode 照常递增。）

## 交付

| | |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8fe-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 34,278,717 B |
| SHA-256 | `d45ca78e151f1c58b45dd2bdd3d5a95dac1bd3c6ec93f84b13a88135676f63a7` |
| 版本 | 1086 / 1.7.8fe |
| dex | 2,349,392 B，md5 `3093878ad8081613a15a963f3f917d18` |
| engine | `3f7053a1…`（未改） |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 1085） |

`/sdcard/Download` 已按约定覆盖：只留本版 + `SpektraLab-dev.apk`，旧的 1.7.8fd 已删。

## 为什么之前「测试增量时不会自动弹」

旧 `UpdateCheck` 有四层叠加：

1. **开屏后 3 秒才开始查**（`postDelayed(..., 3000)`）。
2. **30 分钟节流**：`checked_at` 在**请求前后**就写入，失败也算一次；冷启动/重装后也可能被上一次时间挡住。
3. **未读公告直接 `return`**：`if (noticeDue && !manual) return;`。群公告 20261212 未点开时，版本卡永远排不到。
4. **`seen_code` 永久抑制**：点过「稍后更新」后，同一版本在自动检查里再也不会出现。

所谓「慢」主要是 3 + 4，不是 HTTP 慢。

## 本版改动

- **开屏结束时立刻查**：`Splash.onDone` 里 `UpdateCheck.check(this,false,true)`，`cold` 跳过节流；不再等 3 秒。
- **回前台也查**：`onResume`（`bootSplash == null` 时）按 60 秒节流检查；从安装器回来、切回 app 都能看到新版本。
- **30 分钟 → 60 秒**；冷启动强制绕过；失败后最多 60 秒再试，不会半小时沉默。
- **公告不再挡更新**：先判断版本；有新版本就先弹更新卡，未读公告留到下一次检查/启动。反过来只在「没有更新」时显示公告。
- **`稍后更新` 不再是永远**：记录 `seen_at`，同一版本 6 小时内不重复弹；**版本号一变（1086→1087）立刻弹**。
- **Cache bust**：`/api/update/latest?...&t=`、`latest.json?t=`、jsDelivr/raw 也带 `t=`，不再吃 60 秒边缘缓存或 CDN 旧文件。
- HTTP 超时 3/5 s → **2.5/4.5 s**。
- `sheetOpen` / `inFlight` 守卫，避免一次检查开两张卡。
- **`/api/update/latest` 不再擦掉公告**：它是纯发行行，没有 `notice`/`group`；现在只有带这两个键，或来自 `latest.json`/CDN 的完整清单，才写 `NoticeBook`。否则保留上一次的群二维码。

## 门禁

- `scripts/audit.py`：9 条全绿，swallowed 488 < 490
- `tools/contract-tests/run.sh`：19 passed / 0 failed
- 1086 包内 dex 与 build 目录一致；engine 未变；v2+v3；16 KiB 对齐

## 未验 / 边界

- **未装真机验证「开屏自动弹」**：官方 Worker 已恢复为 1071，1086 没有更新目标，所以本机开屏不会弹（这是正确行为）。
  如要实测，需要临时一条 `vc=1086 → 1087` 的测试路由；本版代码路径已按上面四层逐条改掉。
- 公告优先级的改变意味着「未读公告 + 新版本」同时存在时，更新卡先出现，公告下次再出；公告不会被标记已读，不会丢。
- 若用户点了「稍后更新」，6 小时内同一版本不再自动弹；手动检查仍然立即出现。
