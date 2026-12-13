# PACKAGE 1.7.8fg / 1088 — 对比图 19 秒才下载完，9 秒预算把它判死

日期 2026-12-13 13:49（在 1.7.8ff / 1087 之上）

## 实测（同一台手机、同一张 243 KB 的 strip）
`app_process` + `HttpURLConnection`（与 App 同一套代码）拉
`https://recipes.workshop.skin/img/local-1796825070015`（960×640，243,248 B）：

| 请求 | 结果 |
|---|---|
| `/health`（44 B） | 首字节 **3.9 s** |
| `/img/...` `Range: bytes=0-65535` | 206，头 1.6 s，body 8 s 内读不完 ⇒ 超时 |
| `/img/...` 全量 | 200，头 **10.06 s**，body 8.8 s ⇒ **18.86 s 成功** |
| `/img/...` + `Accept-Encoding: gzip` | 8.6 s 超时 |

⇒ `RecipeNet.TIMEOUT = 9000` 对这张图**必然失败**（实际 18.9 s）。
失败是静默的：卡片封面空白，检验单退回本机帧，看起来像「作者没传图」。

## 改法
- `RecipeNet`：新增 `IMG_TIMEOUT = 30000`（只给 `getBytes` 与 `postBytes`），JSON 的 `TIMEOUT` 9000 → 20000。
- 新增 `imgPool()`（2 线程），图片不再与列表抢 `pool()`。
- `halves` 增加**同 id 请求合并**（`waiting` map）：卡片、检验单、每次重建只发一次下载。
- `halves` 失败后**重试一次**（600 ms 间隔），冷首字节常常吃掉一个预算。
- `ComparePlate`：公开行**只用作者图**（`local=false` 时不加载本机帧）；
  板内文案分「对比图载入中… / 对比图载入失败 / 作者未附对比图」三态。
- `RecipeCard` 封面：`coverFromStrip` 先 `setLoading(true)`（脉冲条），失败 `setFailed(true)`（四色）；
  既无作者图也无本机帧的行也画四色，不再是空白灰条。
- `compareStrip`：长边 640 → **720**、q78 → **q72**（**不放大**），新上传的 strip 约 150–180 KB 而不是 243 KB。

## 交付
`/sdcard/Download/SpektraLab-dev.apk` = `SpektraLab-1.7.8fg-arm64-v8a.apk`
**30,997,601 B**，SHA-256 `81d99e9cda767a506e9c708cf2c353f7bb24188333695beebc144a6a1ded5ea8`
1088 / 1.7.8fg，`classes.dex` 2,354,844 B md5 `500365164320783de46f54b1cb265c22`。
11 个 `.so` 与 1.7.8fe/ff 逐字节相同（只改 Java + i18n）。
audit 488<490、contract 19/19、v2+v3。

## 边界
- 已有的 243 KB strip 不会被缩小（worker 的 `/img` 一次性写，第二次 409 exists）；靠 30 s 预算显示。
- 若首次失败原因仍超 30 s×2，卡片会显示四色、检验单显示「对比图载入失败」。
- **`/health` 首字节 3.9 s** 说明这台手机到这个 worker 的边缘本来就慢，不是单张图的问题。
- 未装真机。
