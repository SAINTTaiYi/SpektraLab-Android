# 1.7.8ck / 1014 — 「我的」卡片封面与精选不一致

## 症状

同一条预设「预设上传测试」（CINESTILL800T · @SAINT）：

- **精选**：封面上传的那张对图（粉色花架），正确。
- **我的**：封面变成另一张照片（沙丘/胡杨），与这条预设毫无关系。

## 根因

`RecipeCard` 的封面有两种来源：借来的本地帧（`sample`，取自 `edits` 里按索引的那张）
与上传的对图（`r.img` → `coverFromStrip`）。1.7.8bv/999 把**借本地帧**放在了「我的」的
第一位：

```java
if (preferSample && sample != null) bind(cover, sample, 760);
else if (r.remote && r.img) coverFromStrip(cover, r);
```

那句注释写得很清楚，当时是为了修另一个 bug：早期版本上传的对图是用「没有旋正」的
bitmap 烘的，到了服务器就无法再转，于是「我的」四张卡都横躺着，而照片明明在本机。
用本地帧盖过去，眼不见为净。

但 1.7.8bv 已经从源头修掉了那个方向问题（`decode` 的 `loadThumbnail`/`BitmapFactory`
两条路径都做 EXIF 旋正），而「同一条预设在两个页签显示两张不同的照片」是更糟的 bug：
用户会以为上传错了。

## 修法（`Library.java`，三处）

```java
// 封面：上传过的行先看它自己的图
if (r.remote && r.img) coverFromStrip(cover, r);
else if (sample != null) bind(cover, sample, 760);

// 点击进对比板时用同一张：本地帧只在没有上传图时才算「local」
this.preferSample = preferSample && !(r.remote && r.img);
```

- 已上传且有对比图 ⇒ 我的 / 03 轨道 / 精选 / 最新 / 热门 显示**同一张**。
- 只有还没上传、或对比图那次 POST 失败（`img=0`）时才借本地帧——这正是它原本的用途。
- 对比板（`openRecipeSheet`）跟着同一个 `preferSample` 走，不会出现「卡片是上传图、点开是本地图」。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8ck-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,735,237 B**，SHA-256 `b595ef165704e47f429ad4443dfafcdd267df2e920a807e9c5c434e03c54a9af`
- 1014 / 1.7.8ck，两棵树 manifest 一致
- `classes.dex` md5 `621f1e432da115bef04b92e69c0806ed`（2,029,112 B）
- `libfotufilmhost.so` `beabd12e…` 与 1013 逐字节相同（只改 Java）
- 下载目录只保留 `dev.apk` 与这一个版本号文件（1.7.8cj 已删）
- 备份 `~/spk-debug/dev-1014.apk`

## 未装包验证

没有真机。判据：装包后进「03 创意工坊 → 我的」，卡片封面应与「精选」里同一条一致；
断网时封面应停在占位色块（`setFallbackNumbers`），而不是退回另一张照片——因为本地帧
只在 `img=0` 时才会被用上。
