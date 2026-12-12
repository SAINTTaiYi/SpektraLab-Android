# PACKAGE 1.7.8bv / 999 — 相册卡片与配方检验单的方向、比例

2026-12-09 06:40 · 只改 Java（`Library.java`），10 个 `.so` 与 998 逐字节相同。

## 一、两个根因（这次是真的那两条）

### 1. `loadThumbnail` 被当成「会旋正」，而它不是
`Library.decode()` 的第一级是 `ContentResolver.loadThumbnail`，命中就 `return`。
它只保证 **provider 自己的缩略图**旋过：MediaProvider 会，SAF
`DocumentsProvider`（文件管理器导入的照片走这条）**不会**。而 997 只给
`BitmapFactory` 那一支补了 `uprightByExif`，这一支一直没补 —— 竖拍照片在卡片
（760 px）与检验单（1200 px，`loadThumbnail` 在大图上本来就常失败）之间来回
换一支，所以「修了一半又复发」。

### 2. 卡片与检验单优先用了服务器上的旧 strip
`RecipeCard`：`if (r.remote && r.img) coverFromStrip(...) else if (sample != null) bind(...)`；
`ComparePlate.bind()`：`loadStrip()` 无条件先跑。
strip 是 989 版 `compareStrip()` 用**当时未旋正的 bitmap** 烘进 JPEG 的，一旦
落在服务器上客户端就无法再旋转它 —— 本地解码修好了，页面上画的仍是那张横躺的
旧 JPEG。「我的」四条本机预设全部命中这一条。

## 二、改动（全部在 `app/src/main/java/app/spektralab/Library.java`）

1. **`decode()` 先读方向再选解码器**：`orientationOf(uri)`（`ConcurrentHashMap`
   缓存，一次 IO）；`turned`（6/8/3/2/4/5/7）时**绕开 `loadThumbnail`**，自己
   `BitmapFactory` 采样解码 + 旋转一次；只有 1/0 才用 provider 缩略图。
2. **`uprightByExif(Bitmap, int)`**：补齐 EXIF 八种（含 FLIP/TRANSPOSE/TRANSVERSE）。
3. **`orientToSample()` 比值兜底**：文件**没有** orientation tag、但解码宽高比
   正好是 `Item.ratioW/ratioH` 的倒数时，转 90°。只对原图生效（导出件不参与），
   只对无 tag 生效（有 tag 的照片已经转过一次，绝不二次旋转）。
4. **卡片封面：本地 sample 优先，strip 只在没有本地帧时用**
   （`if (sample != null) bind(...); else if (r.remote && r.img) coverFromStrip(...)`）。
5. **检验单：`local == true`（卡自带 sample）不 `loadStrip()`**，画本机照片；
   公开行（无本地帧）仍用作者对图。
6. **`onMeasure` 夹 AT_MOST**（`Math.min(size, 360dp)`），不再吞掉父给的上限。
7. **一行诊断**：`DebugSink.text("compare", "sample=… bmp=WxH strip=… view=… ratio=… rect=…")`，
   每张检验单首次带图绘制时写一次，只在内存环里，不上传。

`ComparePlate` 本身早已是 `drawBitmap(bmp, null, imageRect)` + `clipRect(sx)` 的
FIT 画法（995 的 `computeImageRect`），本次没有改绘制，只保证喂进去的 bitmap
是正向的、比例是它的真实比例。

## 三、验证（离屏真控件 + 真包内 dex）

探针 `~/spk-debug/fixprobe/`：`FixProbe`（`app_process` + 包内真 `Library`），
PIL 合成五张 900×1200 正立图（顶红/中黄/底蓝 + 顶部黑块），分别存成
EXIF 6 / 3 / 8 / 无 tag 的横躺图与正立对照。

```
decode exif6: 900x1200 OK top=#DE1C18 bottom=#183CDE
decode exif3: 900x1200 OK top=#DE1C18 bottom=#183CDE
decode exif8: 900x1200 OK top=#DE1C18 bottom=#183CDE
decode plain(no tag): 1200x900 OK          ← 不冤枉一张没有 tag 的横图
decode upright: 900x1200 OK top=#DE1C18 bottom=#183CDE
ratio net plain_lying: 900x1200 OK top=#DC1E1E bottom=#1E3CDC   ← 无 tag 也能扶正
real real6.jpg    ori=6 stored=1440x1080 decoded=1080x1440 ratio=0.750 want=0.750 OK
real real6big.jpg ori=6 stored=4096x3072 decoded=1536x2048 ratio=0.750 want=0.750 OK
real real8.jpg    ori=8 stored=1920x1280 decoded=1280x1920 ratio=0.667 want=0.667 OK
plate portrait: 772x1029 (want 772x1029)   ← 0.75，满宽时高按比例
plate landscape: 772x579  (want 772x579)
```

`plate-portrait.png` / `plate-landscape.png` 目视：分割线在照片内、角标贴
`imageRect`、左右两半同一构图、零裁切。竖图在真实 sheet 宽度（393 dp 屏、88 %
宽、20 dp 边距 ≈ 995 px）下 `995/0.75 = 1327 > maxH(1052)` ⇒ 会收窄到
789×1052 居中，左右各留 103 px 弹窗底色 —— 即用户要求的「等比收窄居中」。

## 四、门禁

- `python3 scripts/audit.py`：9 条规则，swallowed 468 < 490，其余在基线。
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- `build-apk.sh`：`check-libs: 11 libraries, every DT_NEEDED resolves`；
  67 SPIR-V；`assets.id` 与 998 相同（只改 Java）。
- 包内 `classes.dex` md5 = `dc1f9c218f1bc52c0b2d60f2c68f5cf6`（= `app/build/dex/`）。
- 包内 `.so` 与 998 逐字节相同：engine `5bb6a509…`、fotu host `4bd1ae93…`、
  jni `06378d6e…`。

## 五、交付

- `/sdcard/Download/SpektraLab-1.7.8bv-arm64-v8a.apk` = `SpektraLab-dev.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,645,125 B**，SHA-256 `b7c89f423c6782aba8cb8bd8f7e382234ad35dd3965514a83daa99dd8a71424d`
- 999 / 1.7.8bv，v2+v3，同证书 `ecb8a401…`（可覆盖 998）
- 备份 `~/spk-debug/dev-999.apk`；上一版 `~/spk-debug/dev-998.apk`

## 六、边界

- **未装真机**：三条预设的实际观感、卡片 fit 后的左右留白、开屏 60 张缩略图
  的 3 秒预算（竖拍照片现在走 BitmapFactory 而不是 provider 缩略图，单张
  400 px 量级多 30–60 ms）都要实机点一次。
- **服务器上的旧 strip 不会被这张包改向**：`精选/最新/热门` 里别人上传的
  对图仍是旧 JPEG；本次让「有本机帧的行」不再用它。修好上传端后新上传的
  strip 才是正向的。
- 镜像方向（EXIF 2/4/5/7）会画对，但手机相机不产出这类文件，只有合成的
  EXIF 3/6/8 做了像素级验证。
