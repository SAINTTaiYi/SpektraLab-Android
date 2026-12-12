# 1.7.8di / 1038 — 配方卡片的标记改说「它在哪里」

**日期** 2026-12-10 · **本地交付，未装真机、未发版、未提交**

## 一、报障

用户圈出「03 创意工坊 → 精选」里的两张卡：**两张都挂着「已上传」**，而那是别人的/从服务器下来的预设。
用户的原话要求：**上传到云端的应该显示「云端」，只有「我的」里才显示「已上传」**。

## 二、根因

`Library.RecipeCard` 的标记是**无条件**按 `r.uploaded` 画的（1.7.8de / 1034 引入，当时只为让
「+ 上传 → 预设已全部上传」有一个可见的凭据）。但同一张卡被三个地方复用：

| 位置 | 来源 | 旧标记 |
|---|---|---|
| 精选 / 最新 / 热门 | 服务器索引行（`src == SRC_PUBLIC`） | 只要本机发布过就写「已上传」→ **在别人的卡上也写** |
| 我的 | `r.mine || r.saved` | 正确 |
| 03 创意工坊轨道（相册页） | `workshopRows()` | 同上，混着写 |

卡片不知道自己在哪个货架上，于是「已上传」被画到了 `精选` 的每一张卡上 —— 访客看到的是
「你上传了别人的预设」。

## 三、修法（一处，`Library.java`）

`RecipeCard` 增加 `mineShelf` 上下文（构造参数），标记由「位置 + 来源」共同决定：

```java
final String stamp = (mineShelf && r.uploaded) ? "已上传"
        : (r.remote ? "云端" : null);
```

- `mineShelf == true`：**我的**（创意工坊第 4 个页签）。只有自己发布过的行写 **「已上传」**（强调色描边）。
- 其它（精选 / 最新 / 热门 / 相册 03 轨道）：从服务器来的行写 **「云端」**（中性 `text3` 描边 + `text2` 字），
  本机独有、未发布的行不带标记。
- **从云端收藏到「我的」的行**（`remote && !mine`）仍然写「云端」—— 它在你的货架上，但它不是你上传的。
- 3 参构造（相册 03 轨道、`cardBaseHeight()` 的量体探针）→ `mineShelf = false`；
  创意工坊网格按 `"saved".equals(tab)` 传入。

i18n：`tools/i18n/en.tsv` 新增 `云端 → Cloud`（两棵树一致，`已上传 → Uploaded` 早已存在）。
`Archive` 的 `measure/drawText` 会在绘制时走 `Lang.t`，所以英文下卡片显示 `CLOUD` / `UPLOADED`，源码里只存中文。

## 四、验证（不装包，`app_process` 跑包内 dex）

探针 `~/spk-debug/badgeprobe2/BadgeStamp.java`：反射构造 `Library$RecipeCard`（6 参构造），
量体、绘制，并读回视图树里的 `Label.getText()`（顺带修正：`Label` 是自绘 View，`getText()` 是包私有，
必须 `getDeclaredMethod` + `setAccessible`）。

```
A 我的 / filed here only      -> none      h=665
B 我的 / published by me      -> 已上传    h=673
C 我的 / kept from the board  -> 云端      h=673
D 精选 / somebody else        -> 云端      h=673
E 精选 / my own upload        -> 云端      h=673   ← 报障的那张
F 精选 / bundled, no network  -> none      h=665
en 云端=Cloud 已上传=Uploaded
G 精选 / english              -> 云端      h=673
```

样张（1268×…、216 dp 卡，浅色）：`/sdcard/Download/badgeprobe2/stamp-{cloud,cloud-mine,cloud-my,uploaded,local-my,none,cloud-en}.png`。
像素与先前一版（`badgeprobe/card-cloud.png`、`card-uploaded.png`）逐字节相同（同样 22487 / 22482 B）。

门禁：`scripts/audit.py` 9 条全绿（swallowed 474 < 490）；`tools/contract-tests/run.sh` **19/19**。

## 五、交付

- `/sdcard/Download/SpektraLab-1.7.8di-arm64-v8a.apk` = `SpektraLab-dev.apk`
  **30,796,755 B**，SHA-256 `183157615ea379d50c829da93161570559dd60210fe4643139b058ac3fbc8900`
- `classes.dex` 2,134,360 B md5 `526851108550e23df6728710eaf7e660`（与包内解出的逐字节相同）
- 1038 / 1.7.8di（两棵树 manifest），v2+v3，证书 `ecb8a401…`（可覆盖 1037），`zipalign -c -P 16 4` ok
- 11 个 `.so` 与 1037 逐字节相同（engine `622d5071…`、fotu host `1e6532d1…`）、67 SPIR-V、包内无探针字符串
- 旧的 `SpektraLab-1.7.8dh-arm64-v8a.apk` 已删

## 六、边界

- **未装真机**：卡片观感、深色主题、03 轨道与网格的同屏一致性要实机看一眼。
- 「云端」是中性灰描边、「已上传」是强调色描边 —— 两个都说「它在哪里」，不是说「谁做了什么」。
- 公开板的行如果与本机同一 id（自己发布的），在 `我的` 里是「已上传」、在 `精选` 里是「云端」—— 这是有意的：
  同一个配方在两个货架上本来就是两件事。
