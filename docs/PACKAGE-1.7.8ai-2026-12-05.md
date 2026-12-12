# 竖拍照片「原图尺寸」导出横躺 90° — 1.7.8ai / 960

2026-12-05 20:36 · 本地开发包，未发布

## 一、报告

记录号 **SL-261205-2FA0**，版本 **1.7.8h (933)**，Adreno 840（2048 MiB 单缓冲）。

> 这次导出没有成功。写出来的画面是坏的：整幅几乎同一个颜色，或整幅逐行噪声。
> 已经换了一条渲染路径重试，还是这样。

## 二、日志证据（D1，id 167115）

```
12:25:36.281 exif | orientation=8 bitmap=6240x4160
12:25:36.963 overscan-geom | tier=full 6240x4160 {"valid":false}
12:25:39.050 export-corrupt | canvas NCC 0.131 gap 0.9 rows -1 at 6240x4160
                             tier=full overscan=false ref=mix 0.90 — retrying
12:25:39.073 export-plan | src=4160x6240 importCap=0 frameCap=55458914
12:25:45.968 export | format=jpeg tier=full w=6240 h=4160 renderMs=5954 bytes=18197403
```

读出四件事：

1. **画布是竖的**：`src=4160x6240`（EXIF orientation=8，导入时已转正）。
2. **成片是横的**：`w=6240 h=4160`，正好把宽高换了。
3. **NCC 0.131、gap 0.9**：同一张照片（平均亮度只差 0.9/255），但构图转了 90°。
4. **rows -1**：没有逐行噪声，也不是整幅同色 —— 排除「引擎返回平缓冲」。

所以这是**真坏文件，不是自检误判**。自检做得对：它拦下了一张会横躺在相册里的照片。

## 三、根因

`decodeForExport` 是一次裸的 `BitmapFactory.decodeFile`，**它不看 EXIF 的 tag 274**。
而画布从导入那一刻起就是转正的（`applyExifRotation`）。

这条路以前很少走，因为导入后 `sourcePixels` 还在，导出直接用暂存。
但 1.7.0i 起，>4 MP 的帧在导入完成后会把暂存还给系统（12 B/px）：

```java
if (session != null && sourcePixels != 0
        && (long) sourceWidth * sourceHeight > 4_000_000L) {
    SpektraLabEngine.freePixels(sourcePixels);
    sourcePixels = 0;
}
```

于是每张**大于 4 MP 的竖拍 JPEG**，「原图尺寸」导出必然走：

```
sourcePixels == 0 → path = 文件 → decodeForExport（未旋转 6240x4160）
→ usable=true, bigger=false, fromFile=true
→ openOpaqueBitmap(fullBmp) → session 6240x4160
→ 渲染输出 6240x4160 → 与画布转 90°
```

而 1.7.7ab / 925 之后，「原图全尺寸」**总是**回文件重解（`fileFull`），
所以这不是偶发：**所有 >4 MP 的竖拍 JPEG，原图尺寸导出都会横躺**。

`exportOriginal`（按原图导出）早就单独补过这一步，注释写得很清楚：
「`decodeForExport` is a plain BitmapFactory read: it does not look at tag 274…」
冲印导出这条路漏了同一句。

## 四、960 改了什么（只改 Java，10 个 .so 与 959 逐字节相同）

### 1. 把 EXIF 旋转放进 `decodeForExport` 本身

新增 `turnForExport(Bitmap, String)`：`orientationOfPath(path)` → `rotateForOrientation`。
两个 return 分支（未缩放 / 缩放后）都过它。

这样**每一条从文件重解的导出路径都自动转正**，不用再指望某个调用方记得。

### 2. 删掉 `exportOriginal` 里的重复旋转

它原来自己调 `applyExifRotation(Uri.fromFile(...))`；现在由 `decodeForExport` 统一做，
否则会转两次。

### 3. `alreadyNative` 改用面积比较

```java
final boolean alreadyNative = sourcePixels != 0 && fileSize != null
        && (long) fileSize[0] * fileSize[1] == (long) sourceWidth * sourceHeight;
```

原来按「宽高有序相等」比：竖拍图的 `fileSize` 是 6240×4160，画布是 4160×6240，
永远不等 ⇒ 每个竖拍帧都被迫全尺寸重解。面积相等即同一帧；暂存还在时直接用它，
方向本来就是对的，也省掉一次百兆级解码 + 一次旋转分配。

## 五、验证

- `javap -p -c`：
  - `decodeForExport` 的两个 return 分支都 `invokevirtual turnForExport`（偏移 192 / 310）；
  - `applyExifRotation` 的调用点从 4 处降到 3 处（`exportOriginal` 那处已移除）；
  - `turnForExport` 调用 `orientationOfPath` / `rotateForOrientation`。
- `audit.py`：9 条规则全绿（swallowed 465 < 490）。
- `build-dex.sh`：无错误，dex 1,689,384 B，md5 `8b75bac34408deb1cf53417dc14be3e8`。
- `build-apk.sh`：`check-libs: 11 libraries, every DT_NEEDED resolves`；
  `apk-assets: 67 runtime SPIR-V modules`。
- 包内 `.so` 与 959 逐字节相同：engine `d2235f86…`、fotu host `1f128317…`。
- `aapt dump badging`：`app.spektralab` / 960 / 1.7.8ai。

## 六、交付

```
/sdcard/Download/SpektraLab-1.7.8ai-arm64-v8a.apk
/sdcard/Download/SpektraLab-dev.apk
~/SpektraLab-apk/app/build/SpektraLab-complete.apk
```

- 29,591,983 B
- SHA-256 `bf52cadbee1e23adadfc39bdb7aca4a2c2a570cfb53b63d10a90a865ffab60df`
- 同证书 `ecb8a401…`，可覆盖安装 958 / 959。

## 七、没验证 / 边界

- **未装包**（没有 adb）。需要实机验一张：导入一张竖拍 JPEG（EXIF orientation=8）
  → 选胶片 → 导出「原图尺寸」→ 成片应是竖的，且自检通过（不再报「这次导出没有成功」）。
- 960 同时包含 959 的批量导出修复（批量不再提前关画布会话、失败原因进批次详情、
  0 张不再叫「完成」）。
- 旋转会多一次 `createBitmap` 的瞬时分配（约 4 B/px）；导出时 `beforeBitmap` 已释放，
  这台机器 4–5 GB 可用，余量充足。
- `motion-photo | written: Invalid column is_motion_photo` 是另一个独立的小噪音
  （该 ROM 的 MediaStore 没有这一列），与本次导出无关。
