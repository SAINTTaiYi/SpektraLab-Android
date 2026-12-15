# SpektraLab 1.7.8gb（1109）· 卡片封面跟着修 + 「左右是否拿反」的判定

## 一、卡片封面还是黄的

检验单修好后，**卡片封面**仍读服务器那张伪条图：`Library.coverFromStrip` 直接
`cover.setBitmap(pair[1])` —— 右半是旧的 ColorMatrix 填充，于是架子上那条「PORTRA400 杭州」还是黄带。
只修面板不修这一行，就是「点开正常、外面照样黄」。

改法：
1. `flatFill(Bitmap)` 从 `ComparePlate` 提到 `Library`（面板与卡片共用一条判据）。
2. `coverFromStrip` 第一优先 **`recipe_render/<id>-<lookHash>.jpg`**（本机已经现冲过的那张，零网络）；
   否则取条图：右半平幅（sd<3）⇒ **先用左半（作者原图）**，同时 `developCover()` 单飞后台现冲，
   写好缓存后 `reloadRecipes()`，下一次铺架子就是成片。一次只在跑一个（5 张卡 = 5 次 0.4–0.6 s 的引擎时间），
   画布正在渲时直接跳过，原图留着。
3. 真成片的条图（另外三条）仍走 `pair[1]`，不受影响。

## 二、「原图才是渲染过的」＝没有拿反

判定依据（都可复核）：

1. **几何**：`onDraw` 左半是 `clip(0..sx)` 画**整张原图**、右半是 `clip(sx..w)` 画**整张成片** ——
   两边各自只露出自己那一半，所以跨分割线必须连续。截图里和服袖口、水面、山脊线在分割线两侧对得上
   ⇒ 同一张照片、同一构图。
2. **面板那行写的是「按配方现冲」** —— 右半是本机 develop 出来的，左半是 `stripBefore`（作者原图），
   没有任何交换的路径。
3. **右半为什么暖/雾/平**：这条配方自身 `halationSigmaMM = 2.168`、光学温度 `+10.4`、高光 `+33.4`、
   亮度 `+25`、`exposure_compensation_ev = +4`（`look.cEv`）⇒ 强光晕 + 整体提亮 + 暖移 = 发雾、发粉、发平。
   手机 JPEG 自带 HDR/local contrast/锐化，所以「原图」看着反而更像处理过的。

**另一条还没改（不在本次范围）**：面板/卡片上那九个数是服务端夹取后的摘要
（`ev ±3`、`tempK ±1`），所以写 +3.00 / 7000K，而画面用的是真值 +4 / +10.4 —— 数字与画面本来就不完全对应。

## 三、包

`/sdcard/Download/SpektraLab-1.7.8gb-arm64-v8a.apk` = `SpektraLab-dev.apk`
**31,321,185 B**，SHA-256 `37dabf419806968d3dfb4cf3aa06c8302a0378ab3f3cbbe34c739e92979f1113`
**1109 / 1.7.8gb**；dex 2,407,248 B `b62174fa9dc16171dbc31d1f45589092`（= `app/build/dex`）；
12 库闭合、67 SPIR-V、v2+v3、16 KiB 对齐；audit 489<490、契约 19/19；只改 Java（引擎/assets 未动）。
`delta-bases/1.7.8gb.apk` 已归档，Download 里的 ga 副本已删。

## 四、未验

真机卡片观感（原图先到、成片后换的那一下）、`reloadRecipes` 触发的重建是否打断滚动、
连续滚架子时 developCover 的排队。
