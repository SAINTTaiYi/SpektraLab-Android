# SpektraLab 1.7.8bt / 997 — 检验单照片横躺 / 原比例被裁：EXIF 在 BitmapFactory 分支丢失

**日期** 2026-12-09 · **版本** 997 / 1.7.8bt · **证书** `ecb8a401…`（可覆盖 990–996）

## 一、交付

| | |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8bt-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/spk-debug/dev-997.apk` |
| 大小 | 30,645,125 B |
| SHA-256 | `fc581e6a523b17f959a6c723903a741d81721cae7e62306593fe6a8503e152ae` |
| dex | 1,936,644 B md5 `006336ccbf4ba5326d39bd1742bfce29` |
| 库 | 11 个 `.so` 与 994 **逐字节相同**（`diff -r` 通过） |
| 门禁 | audit swallowed 468 < 490；contract 19/19；zipalign `-c -P 16 4` ok |

## 二、症状

- 检验单对比板里的照片**横躺**（R-002 的戴帽女子被转了 90°）。
- 照片的原比例**被裁/被拉伸**：原图 3:2，板内 4:3。

## 三、根因

`Library.decode()` 有三条解码路径：

1. `ContentResolver.loadThumbnail`（API 29+）—— **应用 EXIF**；
2. `BitmapFactory.decodeStream` —— **不应用 EXIF**；
3. `ImageDecoder` —— 应用 EXIF。

卡片封面（760 px）命中第 1 条，方向正确；检验单（1200 px）在真实导出件上第 1 条失败，落到第 2 条 —— 返回的是**传感器方向**的像素（横），而 `ComparePlate.displayRatio()` 拿 `bitmap.getWidth()/getHeight()` 当真值，于是 `imageRect` 也按横比例（4:3）算，画面既躺又被裁。

## 四、修法

在 `decode()` 的 `BitmapFactory` 分支出口加 `uprightByExif(b, uri)`：

- 读 `ExifInterface` 的 `TAG_ORIENTATION`；
- 6 / 8 / 3 → `Matrix.postRotate(90 / 270 / 180)`；
- 旋转后 `recycle()` 原图，返回新图；
- `loadThumbnail` 与 `ImageDecoder` 分支**不动**（它们已经旋转，再转会反）。
- 镜像方向（EXIF 2/4/5/7）不处理 —— 手机相机不出这类。

## 五、验证（`Library.probeUpright`，包内 dex 跑 `app_process`）

PIL 生成一张「传感器方向」的 1200×900 JPEG：正立内容为 900×1200（顶部红条、底部蓝条、中央黄块），像素整体逆时针转 90° 存放，EXIF `Orientation=6`。

| 阶段 | 尺寸 | 顶部 | 左/底部 |
|---|---|---|---|
| `BitmapFactory` 原始 | 1200×900 | `#282828` | 左 `#DC1E1E`（红） |
| `probeUpright` 之后 | 900×1200 | `#DC1E1E`（红） | 底 `#1E3CDC`（蓝） |

即：EXIF 6 被正确顺时针 90°，红条回到顶部、蓝条回到底部；`upright.png` 目视正立。样张与日志在 `/sdcard/Download/ltv11shots/{exif6.jpg,upright.png,upright.txt}`。

## 六、边界

- 未装真机：检验单实际显示、卡片封面（走 `loadThumbnail`，本就不受影响）、深色主题。
- 180°（EXIF 3）会转；镜像翻转不处理。
- 旋转发生在 IO 线程，1200 px 图的一次 `createBitmap`，与解码同量级。
