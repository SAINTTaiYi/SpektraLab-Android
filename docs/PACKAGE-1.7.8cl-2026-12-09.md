# 1.7.8cl / 1015 — 预设卡片记住「自己那张照片」

## 追问

> 本地的照片原图和成片我也没删啊，怎么就给我用其它照片了

对。照片一直在照片栏里，成片也在 `Pictures/SpektraLab`。问题不是文件没了，而是
**预设从来没有记下「我是用哪一张做的」**，卡片只能按位置去借。

## 三层根因

1. **按位置借帧**。`fillRecipes()` 与「我的」网格都这样取封面：

   ```java
   edits.get(j % edits.size())    // 第 j 张卡 = 照片栏第 j 张
   ```

   导入一张新照片，`edits` 顺序一变，所有卡的封面集体换人。这与「这条预设是用哪张
   照片做的」毫无关系。

2. **`Recipe` 没有 sample 字段**。本地预设只存九个数 + 整套 look、片名、色卡，
   没有一个字节说明它属于哪张照片。

3. **上传后连记下的也会丢**。`Recipe.shelf()` 里，同 id 的本地行会被服务器行取代
   （服务器拥有真实的 use 计数），而服务器不知道这台手机的照片。所以就算本地记了
   URI，合并后也变成空。

## 修法（`Recipe.java` + `Library.java` + `MainActivity.java`）

1. `Recipe` 新增 `sampleUri`，`toJson/fromJson` 持久化（键 `sample`）。
2. **创建预设时记录**：`MainActivity.createPresetFromExport` 把当前画布帧的 URI 写进预设。
3. **上传时补记**：上传表里 `seed.sampleUri` 继承，空则用本次选中的样片 URI。
4. **合并时不丢**：`Recipe.shelf()` 在跳过本地行前把 `sampleUri` 存进 `sampleById`，
   远端行按 id 取回。
5. **卡片按 URI 取**：新增 `sampleOf(Recipe)`，在照片栏里找这一张；`RecipeCard` 增加
   `sampleExact`，封面优先级变成

   ```
   自己的那张（sampleUri 命中） > 上传的对图（r.img） > 按位置借（兜底）
   ```

   点开对比板时用同一张（`preferSample = preferSample && (sampleExact || !(r.remote && r.img))`）。

## 旧数据边界

已经上传、当时没有记录 URI 的那条预设，`sampleUri` 是空的——无法反推它属于哪张照片，
所以它落在第二档：显示**上传的那张对图**（与「精选」完全一致，不会再出现第三张照片）。
**从这一版起新建的预设**都会绑回你当时那张（原图/成片都在照片栏里的话，卡片就是它）。

想让旧那条也绑回某张：再「+ 创建预设」一次即可（会记录当前帧）。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8cl-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,735,237 B**，SHA-256 `d9b6d6a82e34a86c75551615da1335396b32feaf92be6d1a2b9626d9b985fa1c`
- 1015 / 1.7.8cl，两棵树 manifest 一致
- `classes.dex` md5 `9207b293c40e7ccc14e8da43e6974564`（2,029,776 B）
- `libfotufilmhost.so` `beabd12e…` 与 1014 逐字节相同（只改 Java）
- 下载目录只留 `dev.apk` 与这一个版本号文件（1.7.8ck 已删）
- 备份 `~/spk-debug/dev-1015.apk`

## 未装包验证

真机判据：新建一条预设 → 「我的」卡片应显示**当前画布那张**；再导入一张新照片，
卡片封面不变（旧行为会换人）。上传后仍显示同一张（不是上传图覆盖）。
