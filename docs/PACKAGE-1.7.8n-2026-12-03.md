# SpektraLab 1.7.8n / 939 — 相册里「加载不出来」的格子

**2026-12-03 16:52 · 未装包 · 记录号 SL-261203-76BD**

## 症状

相册首页「最近编辑」前两格是空框（下面还印着 C200），「最近照片」里也有多格
空框；点进去弹「导入失败 · [E-1107] 这张图本机解不开」。

## 证据

D1 `ref='SL-261203-76BD'`（id 156107）里的 `decode` 段落：

```
08:40:02.996 decode | no bounds -1x-1
08:40:03.004 decode | imagedecoder ... 'unimplemented' Input contained an error.
08:40:03.031 decode | codecs ... Could not read image:
    /data/user/0/app.spektralab/files/import/by-uri-v1/f8eb…/v4-swift-crystal.ppm
```

同一个上传里，相册缩略图一侧：

```
library | thumb content://…myprovider/external_files/Download/Hasselblad_X2D100C_B0000079.3FR:
    Can't open … as type image/*
library | thumb content://media/external/images/media/1000045493: FileNotFoundException:
    Failed to create image decoder with message 'unimplemented'Input contained an error.
（同样 1000045474 / 1000045475 / 1000045485 / 1000045466 / 1000045467，一秒内五个）
```

离屏探针（app_process + `ImageDecoder.createSource(File)`，同一台机）：

```
OK 172926514B  /sdcard/Pictures/SpektraLab/SpektraLab_1796050139497.jpg
OK 120214683B  /sdcard/Pictures/SpektraLab/SpektraLab_1796085864836.jpg
OK   3677734B  /sdcard/Pictures/SpektraLab/SpektraLab_1795588796779MP.jpg（实况）
OK   6204488B  /sdcard/DCIM/Camera/IMG_20261202_202737.jpg
```

⇒ **文件本身没坏，`ImageDecoder` 在同一个进程里能解**（172 MB 的也能）。失效的是
`loadThumbnail` 这一条管线，以及 `BitmapFactory` 读 HEIF 类文件时拿不到 bounds。

## 两个独立原因

1. **「最近编辑」的两格**：一个是 `Hasselblad_X2D100C_B0000079.3FR`（RAW，
   `BitmapFactory`/ImageDecoder 都不认），一个是 `v4-swift-crystal.ppm`
   —— 一个**已删源的 PPM 中间文件**（`files/import/by-uri-v1/…` 的私有副本）。
   两者都不该出现在「一排缩略图」里：RAW 要在照片栏里走 LibRaw 才打得开，
   PPM 根本不是照片。
2. **「最近照片」的空格**：MediaStore 行的 `loadThumbnail` 抛
   `'unimplemented' Input contained an error`（五个 id 连续，同一批导出），
   而 `BitmapFactory` 对同一文件读不到 bounds，于是 `decode()` 静默返回 null；
   `refreshLibrary` 与 `loadLibraryPhotos` 都没有第二道。

## 修法（四处，全在 Java）

1. **`Library.decode()` 加第三级 `ImageDecoder`**（`setTargetSampleSize` 硬采样，
   `content://` 走 ContentResolver、`file://` 走 File）。前两级失败才走，正常图
   一个字节都不多花。
2. **`Library.decode()` 的第二级不再静默**：`openInputStream` 返回 null、
   bounds 读不到时都继续往下走，而不是 `return null`。
3. **`refreshLibrary()` 只列「画得出来」的帧**：`f.raw` / `isRawName()` /
   `.ppm .pgm .pam .f32 .tif .tiff` 不进「最近编辑」「按胶卷」。它们仍在照片栏
   （那里才知道怎么打开）。
4. **`loadLibraryPhotos()` 探活一行一字节**：`openInputStream(u).read() >= 0`
   才收；`SecurityException`（没授权）当作可读，不能因为拒绝授权就把整页清空。
   三秒预算，超时后不再探活（慢 provider 不拖死首屏）。
5. **文案分层**：`decodeImport` 把原因写进 `lastDecodeFailure` ——
   读不到 →「这个文件已经读不到了（可能被移动或删除）」；
   都不认 →「这不是一张能解的图片（文件名）」。不再一律说「本机解不开」。

## 验证

| 项 | 结果 |
|---|---|
| 包内 `classes.dex` | `a3cfde938da1208e4f102c31d8dc68da`（= build/dex） |
| 包内类 | `javap`：`Library.decodeViaImageDecoder`、`MainActivity.libraryDrawable` / `mediaReadable` / `lastDecodeFailure` 均在 |
| 版本 | 939 / 1.7.8n（两棵树一致） |
| 10 个 `.so` | 未变（纯 dex） |
| 签名 / 对齐 | v2+v3 `ecb8a401…`；`zipalign -c -P 16 4` ok |
| 审计 | 9 条全绿（swallowed 461 < 490） |
| 探针 | `ImageDecoder` 对 172 MB / 实况 / 相机原图全部 OK（见上） |

## 交付

`/sdcard/Download/SpektraLab-1.7.8n-arm64-v8a.apk` = `SpektraLab-dev.apk`
**41,870,624 B**，SHA-256 `6aaf4d7247c3a6ce565532048fb3a759e30cea79836205b90917d760d5f1dc9c`

## 边界

- 没有 MediaStore 查询权限（Termux uid 不是 app），**无法离屏复现那五个 id 的真实
  文件**；两条修复分别覆盖「行陈旧 → 探活」与「缩略图管线失败 → ImageDecoder」，
  装包后点一次相册即可判定。
- 未验证：真机首屏是否需要 >3 s 探活、部分授权（只选了几张）时的表现。
- 测试残留（3FR、ppm）仍在 `PREFS_SESSION` 的照片栏里；相册首页不再显示它们。
