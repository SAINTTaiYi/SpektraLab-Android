# SpektraLab 1.7.8bm / 990 — 胶片卡片每次启动都重渲 154 张：磁盘缓存从来没被写过

日期：2026-12-08 04:32
包：`/sdcard/Download/SpektraLab-1.7.8bm-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,616,453 B
SHA-256：`7ab1388f55a8749be14a774a7d26f2c805e4c13cd0c2ee36bd086db0e770a8f7`
versionCode / name：**990 / 1.7.8bm**
`classes.dex` 1,874,036 B，md5 **`ad64632290510a46849f53ad53c5ad8d`**
签名 v2+v3；16 KiB 对齐；引擎 .so 与 989 逐字节相同
备份 `~/spk-debug/dev-990.apk`

## 一、证据（这台设备的 boot.txt）

```
shelf heal stale=false missing=154 thumbs=0 cards=155
prefetch start engine=spk cards=116 sess=true before=true
prefetch done gen=5/5 thumbs=125 missing=0          ← 前后 15,843 ms
```

- 155 张卡（125 支胶片 + 原图/合并卡），**每次启动 `thumbs=0`**；
- 队列把 116 张全部重渲，单张 `prefetch-timing` 110–160 ms，整趟 **15.9 s**；
- 同一天多次启动都是这个数字 —— 不是冷启动一次，是**每一次**。

## 二、根因

`prefetchPass` 把渲染好的卡只放进内存 `filmThumbs`，**没有落盘**。唯一写盘的是
`cacheFilmThumb`，而它只在**画布真正渲过的那一支胶片**上被调用（spk/fotu 各一处）。
所以磁盘缓存里最多只有 1 张卡，其余 124 张每次启动都要重渲。

1.7.8h 把胶片从 25 支加到 125 支（+96 支 SPC profile），冷启动那一趟从 ~4 s 变成
~16 s —— 这就是「之前很快、现在又慢了」的来源。代码里 `saveThumbToDisk` 的注释
（「每张预览写进 filesDir」）与实现不一致，队列这一侧从来没接上。

## 三、修法

1. **队列落盘**：`prefetchPass` 在每张卡渲染成功后
   `saveThumbToDisk(thumbKey(key), thumb)`，并带 generation 守卫（引擎切换中途
   不会把旧引擎的像素写到新键上）。
2. **键里加引擎**：`thumbKey = sourceUri | shelfEngine | stock`。
   `setShelfEngine` 会清内存缓存，但磁盘没有这层区分 —— 不加的话，spk 的缩略图会
   被 fotu 的货架读走（或反过来）。两种渲染本来就不一样。
3. **上限 800 → 2400**（约 24 MB，125 支 × 19 张照片）。800 只够 6 张照片，
   125 支胶片会把回到旧照片的命中率全冲掉。

## 四、预期

- 装 990 后**第一次**仍要冷渲一趟（~16 s），这一趟会把 125 张写进
  `filesDir/thumbs/film/`；
- **第二次启动** `adoptAllDiskThumbs` 在 600 ms 预算内直接绑上，队列应为 0–9 张，
  卡片“一出生就有图”；
- 切换照片再回来同样命中，直到 2400 张上限。

## 五、边界

- 没有装包：这一版只改 MainActivity，未实机点。验收判据在 boot.txt：
  第二次启动的 `shelf heal … thumbs=` 应接近 125、`prefetch start cards=` 应接近 0。
- 卡片的画面仍是「打开这张照片时的 look」——改滑杆不会让货架上的其它卡实时重渲
  （这是既有语义，内存缓存也不在 look 变化时清）；磁盘只是把这同一份画面跨启动留住。
- 989 的预设改动（云端整套）不受影响。
