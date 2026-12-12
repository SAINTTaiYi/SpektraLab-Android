# 1.7.8de（versionCode 1034）— 预设「已上传」标识 + 上传入口的全量判断

本地交付，未安装、未发版、未提交。构建在打包树 `~/SpektraLab-apk`，源码已同步 `~/spektralab-android`。

## 一、包

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8de-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 30,796,755 B |
| SHA-256 | `5940976369a285d8bc785f39f6ffc33deed083860cf8e61d614fcba0c4c1dd04` |
| 版本 | 1.7.8de / 1034（包内读回） |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 1.7.8dd/1033） |
| classes.dex | 2,132,852 B，md5 `ee2fdfd6e805f90c21d715ad4023c1e0` |
| 门禁 | audit 全绿（swallowed 474<490）；contract 19/19；引擎 `.so` 未变 |

## 二、问题

- 我的里的预设**无法区分「只在本机」和「已发布到创意工坊」**；发布之后它变成 `SRC_PUBLIC`（同 id 的服务器行替换本地行），看起来和「收藏来的公共行」一样。
- 上传入口只查 `SRC_LOCAL` 的预设：发布过的预设从选择列表里消失；当**所有**预设都已上传时，点「+ 上传」得到的却是「先在导出页创建预设」——完全答错。

## 三、改法

### Recipe

- 新增 `boolean uploaded`。
- **只在 POST 返回 ok 时写** `pub:<id>`（`Recipe.markPublished`）；`Recipe.forget`（从服务器删除）把它一起清掉。POST 失败不写，所以失败后仍可重试。
- `shelf()` 里：
  ```java
  r.uploaded = pub:<id> || (r.remote && r.mine);
  ```
  后半句是**给老数据的回填**：一条既在公共索引里、又带本机 `mine:` 标记的行，只可能是从这台机器传上去的（本地文件变远程行只有发布这一条路）。用户截图里那两条旧上传因此立刻有标识，不需要重新上传。
- `uploaded` 在 `mine:` 之后计算（顺序有要求）。

### Library

- `myFiled()`：本机的全部预设（本地行，或 `mine` 的公共行；都要求带 `lookJson`），按时间倒序。
- `myPresets()`：`myFiled()` 里 `uploaded == false` 的那些 —— 只列真正还能上传的。
- `uploadGate()`：`empty` / `ok` / `all`，上传入口只认这一个判断：
  - `empty` → 原文案「先在导出页『+ 创建预设』，再回来上传」；
  - `all` → **「预设已全部上传，暂无新增预设」**；
  - `ok` → 打开选择列表。
- `RecipeCard` 顶行（编号与四色片之间）新增 1dp 描边的强调色小标 **`已上传`**（8sp mono），03 胶卷条、创意工坊「我的」共用同一个卡片，所以两处同时生效。

### i18n

`已上传` → `Uploaded`；`预设已全部上传，暂无新增预设` → `Every preset is already published — nothing new to upload`。两条都是纯 ASCII 英文值（`Archive.runs` 会二次调用 `Lang.t`，英文值里不能留汉字）。

## 四、验证（成品 APK 的 dex + 包内 assets，`app_process`）

新增探针段落，结果：

| 场景 | 结果 |
|---|---|
| 空 shelf | `gate=empty` |
| 刚创建、未上传 | `gate=ok filed=1 freshN=1`，卡片文本**没有**`已上传` |
| POST ok 之后 | `gate=all filed=1 freshN=0`，卡片文本**有**`已上传` |
| 老数据（remote+mine，无 `pub:`） | `gate=all filed=1 freshN=0 badge=true`（回填生效） |
| 英文文案 | `Every preset is already published — nothing new to upload` |

截图：`upload-badge-before.png`（无标）、`upload-badge-after.png`（有标）、`upload-badge-backfill.png`（老数据回填），在 `/sdcard/Download/SpektraLab-guide-1.7.8dd/`。

## 五、边界

- 没装真机：真机上的 03/我的卡片观感与 toast 未实机点一次。
- 上传失败（POST 非 ok）保持未上传状态，可以重试；这是有意的。
- 公共索引拿不到（离线）时，旧上传只能靠 `pub:` 判断；本次之前的老数据在**从未成功拉过列表**的设备上仍会显示为未上传 —— 一旦列表拉到就会回填。
- `myFiled()` 仍要求预设带 `lookJson`（989 起的整套参数）；更早的九个数预设不在上传入口里，与既有语义一致。
