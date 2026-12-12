# SpektraLab 1.7.8cu / 1024 — 公告与服务端可更新（群二维码 / 紧急通知）

用户要求：**公告类内容改成随时可更新** —— 群二维码会过期要经常换，还有紧急 bug 通知要能立刻推。

## 一、做法：不加端点，不加 Worker 代码

客户端本来每 30 分钟（启动后 3 秒）就在取 `update.workshop.skin/latest.json`。公告就放在**同一份 JSON** 里，
多两个对象；KV `latest` 一次 PUT 就生效，**不用发版，也不动 Worker**（Worker 只服务 `/latest.json`、`/download`、`/gh/apk`）。

```json
"notice": { "id": "2026-12-10-export-hazard", "level": "urgent|info",
            "title": "…", "body": ["…", "…"],
            "until": "2026-12-31", "url": "https://…", "urlLabel": "查看说明" },
"group":  { "version": 20261210, "qq": "1134320449", "qqHint": "QQ 群 · 没满，直接加",
            "qrs": [ { "name": "wechat", "label": "微信二群", "hint": "扫码加入",
                       "png": "<base64 PNG>" } ] }
```

- **二维码走 base64 内联**：一张 232×232 的 PNG 约 2.5 KB，base64 后 3.4 KB，两个码也就 7 KB。
  这样**不用另开图片托管、不用 R2、不用 CDN**，一次 KV 写入就是「换码」。`qrs` 是有序列表（1–3 个），
  换群/合并群改列表即可；`name` 是槽位名（`wechat` / `wechat2`），设置页按名字取。
- **`notice` 与版本无关**：`latest_version_code` 仍然只有「有新版」才弹更新框，公告不看版本号。

## 二、客户端的语义

| | `info` | `urgent` |
|---|---|---|
| 弹出时机 | 每个 `id` **一次** | **每次启动**，直到点「知道了」 |
| 关闭方式 | 任意按钮 / 关闭 | 同左；只关不点会再出现 |
| 过期 | `until`（yyyy-mm-dd，当天有效）之后不再出现 | 同左 |

- 每张卡片的标题、正文、按钮、链接全部来自 JSON；卡片里固定的是什么都不加的。
- 一张卡片时只放一张：**公告优先**，那个「发现新版本」留到下次启动（`seen_code` 不写，所以不会丢）。
- **离线/首次启动**：读上一次成功取到的内容（存在 prefs）；从来没取到过 → 用打包进来的二维码和文案。
- 服务端**撤销**：JSON 里去掉 `notice` / `group`，或 `until` 设成过去 —— 客户端下一次取到就清掉。

## 三、群里那两处二维码（都改了）

1. 启动时每版一次的反馈卡片（`showFeedbackGroup`）：优先用 `group.qrs` 的位图与文案，没有才用包内 `wechat_qr` / `group_qr_2`；QQ 号与那行说明读 `group.qq` / `group.qqHint`。
2. 设置 → 关于与诊断 → **反馈群**（`SettingsV3.showFeedback`）：`Host` 新增 `qrBitmap(name)`，同样优先服务端图，回退包内资源。

## 四、发布方式（写给以后，不在 App 里）

```bash
cd ~/spk-debug/site
python3 notice.py \
  --base ~/spektralab-android/update.json \
  --notice notice.json \                     # {"id","level","title","body":[…],"until"?,"url"?}
  --qr wechat=wechat-2026-12.png \
  --qr wechat2=wechat-2026-12-b.png \
  --qq 1134320449 --qq-hint "QQ 群 · 没满，直接加" \
  --out merged.json
# 把 merged.json 写进 KV latest（Cloudflare API `PUT …/values/latest`）
# 同时替换两棵树的 update.json（回退路径 jsDelivr / raw 也一致）
# 验证：curl "https://update.workshop.skin/latest.json?t=$(date +%s)"
```

`notice.py` 只做合并（保留 `latest_version_*` / `notes` / `apk_size` / `apk_sha256` / `url`，首页要读这些），
不发请求 —— 真正写 KV 由我（或带 token 的人）执行，避免把生产入口写坏。
`--drop-notice` / `--drop-group` 用来撤下。

## 五、验证

- **用包里的真类跑**（`app_process` + 内存 SharedPreferences，`~/spk-debug/noticeprobe/`）：
  - urgent：`id/level/title/body/url` 全对，`due=true` → 点「知道了」后 `due=false`；
  - expired（`until=2026-01-01`）：`notice=null`，不再弹，**二维码照常可用**；
  - info：同样解析，`urgent=false`；
  - 两个 base64 二维码都解成 **232×232** 的位图，`qrBitmap("wechat")` 命中；`qq` / `qqHint` 读到。
- **合并工具**：`notice.py` 在真 `update.json` 上合出一份 5,010 B 的 `latest.json`（含 1 个二维码），
  再喂回 `NoticeBook` 仍然全对。
- 包内 `classes.dex` 2,090,772 B md5 **`03eb4ff293d62f26e3113419c0f37ad6`**，能检出 `NoticeBook` /
  `showNoticeCard` / `qrBitmap`；audit 全绿、契约 19/19；`.so` 与 1.7.8ct 逐字节相同。

## 六、交付

- `/sdcard/Download/SpektraLab-1.7.8cu-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,772,101 B**，SHA-256 `ade833b57bf92058516721560a99397af9358b1885aa9d3714167827ef173e8f`
- versionCode **1024** / versionName **1.7.8cu**，两棵树 manifest 同步；证书 `ecb8a401…`

## 七、边界

- **只有装了这一版（1024）之后的人才看得到公告**。线上的 1.7.4t 之类不认这些字段（未知键会被忽略，不会坏），
  所以公告通道要等一次真正发版之后才算对上人。
- 公告正文本身是中文，不做 i18n（服务端文字无法翻译；界面上的「注意 · 知道了 / 查看说明」已进 en.tsv）。
- `latest.json` 同时喂首页（版本号、体积、sha），所以发布必须合并、不能整份覆盖 —— 工具已经这么做。
- 未装真机：卡片观感、二维码在 112 dp 下的可扫性（`ImageBitmap` + FIT_CENTER，理论上与原 drawable 同尺寸同过滤）。
