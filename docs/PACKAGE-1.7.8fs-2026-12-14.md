# 1.7.8fs / 1100 — 按胶卷分类改成「读文件本身」（2026-12-14）

## 报障
「卸载重装之后，这个按胶卷分类就不起作用了，**全是未标注**，去设置里点重新读取相册也不行。」
截图：02 只有一张卡 `未标注 · 60 / 36 EXP`，点进去整卷都是 `未标注`（ISO —）。

## 根因：胶卷名一直只存在 SharedPreferences 里
- 02 的每一格来自 `scanExports()`，胶片名读 `ui/exp_<文件名>`（`recordExport` 在导出时写：
  `film|paper|lens|focal|fnum|shutter|iso|filmId|printId|sourceUri`）。
- **卸载把这份 prefs 删了**，`Pictures/SpektraLab` 里的 60 个成品还在，于是 `titleFor()` 回落到
  `未标注`，`groupedRolls()` 把整库并成一卷。
- 「重新扫描相册」只是重新列文件（删完照片后重读），不补元数据，所以怎么点都没用。
- **文件里本来就没有这些信息**：实测导出的 JPEG 只有 `Make / Model / Software=SpektraLab Android /
  ModifyDate / 拍摄参数`，没有胶片、没有相纸。也就是说这张照片离开这台机器的 prefs 之后，
  谁都不知道它是拿什么冲的。

## 改法（两处，纯 Java；引擎与任何 `.so` 都没动）
### 1. 导出时把配方写进照片本身
`engine/JpegExif`：
- `recipeLabel(filmId, printId)` → `SPK1|<filmId>|<printId>`（只有 id，ASCII、精确；两者皆空返回 null）。
- `withRecipe(app1, filmId, printId)` → 重建 APP1，把这一行写进 **IFD0 的 ImageDescription (0x010E)**；
  同 tag 先删后加（幂等），其余条目（Make/Model/Software/DateTime/拍摄参数/GPS）原样保留。
- `parseRecipe(text)` → 解析回两个 id；不是这一行就返回 null（别的软件写的 Description 不会被误认）。
- **刻意不用 UserComment (0x9286)**：那是 OPPO 实况照片的令牌（`ASCII\0\0\0oplus_8388608`，
  见 `withUserComment`），抢了它要么坏动图、要么坏标注。ImageDescription 没人占，
  而且 Lightroom / 访达把它显示成「描述」，人也能看懂。

`MainActivity.exportApp1(capture, gps, w, h, srgb)` = `captureApp1` + `withRecipe(filmStock, printStock)`，
接了三处：主导出 `setExportCapture`、`writeCapturedBitmap`、`annotateJpegExport`（fotu 与位图兜底）。
（`annotateJpegExport` / `writeCapturedBitmap` 由 static 改为实例方法，因为它们现在要读当前胶片。）

### 2. 记录丢了就问照片
`scanExports()`：`ui/exp_<name>` 有就用；没有就看这次扫出来的 `exportStamps`（文件名 → 两个 id）；
还没有就丢进 `missing`，由 `scanExportStamps()` 在 **`export-stamps` 线程**上逐个 `ExifInterface`
读 ImageDescription（60 个文件就是 60 次文件读，不能塞进 `onResume`），读完
- 写回 `ui/exp_<name>`（与 `recordExport` 同一种十段格式，下一次扫描不再打开这些文件），
- 在主线程 `refreshLibrary()` 一次 —— 02 先显示「未标注」，几百毫秒后自己变成卷名。
- `exportStampsChecked` 记住「看过了、没有」的名字，刷新不会反复读同一批文件。

## 证据
1. **JVM `~/spk-debug/exifstamp/StampTest`：18/18**（跑真正的 `captureApp1` 段）：
   Description 写入并读回、`A002/A003`（4848×3632）仍在 ExifIFD、`Make/Software` 仍在、
   **没有**顺手写 UserComment、连写两次仍只有一条、`SPK1||kodak_2383` 只带相纸也能解析、
   外来 Description / null 一律返回 null、`fotu:c200` 这种带冒号的 id 原样往返。
2. **把原生 `size_exif` 的判据用 Python 重放一遍**（对 dump 出来的段）：
   `a002=4848 / a003=3632`、description 在 IFD0 —— **PASS**。也就是说 Java 段变大到 364 B 之后，
   `nativeSetExportCapture` 的结构校验仍然接受（它只认尺寸两个 tag 的位置与类型）。
3. **`~/spk-debug/exifread/StampReadProbe`（app_process，真 510 066 B 成品）**：
   `inject ok: true`、**熵编码区（FF DA → EOF）md5 前后一致**（文件只从 510 066 长到 510 430，
   动的只有标记链）、`ExifInterface` 读出 `SPK1|kodak_portra_400|kodak_portra_endura`、
   `parseRecipe` 得到两个 id、没有盖章的文件读出来是 `null`（不会瞎编一卷）。

## 门禁
audit 9 条全绿（swallowed 489 < 490）、contract 19/19、12 库闭包、67 SPIR-V、
v1+v2+v3、`zipalign -P 16 4`。**`libspektrafilm_engine.so` 仍是 `57c5d61c…`（与 1099 逐字节相同）**
⇒ Z50 金标 `913ed9890ef57520` 不用重跑。

## 交付
`/sdcard/Download/SpektraLab-1.7.8fs-arm64-v8a.apk` = `SpektraLab-dev.apk`
= `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **31,317,089 B**，SHA-256 `0d2f25bb2047ae95442ca234d6165ab1ffc8a6aed25beebeb60964d0ca5677eb`
- `classes.dex` 2,377,036 B，md5 `b216233a7442630a10b119667418ecad`
- 1100 / 1.7.8fs（`getPackageArchiveInfo` 读包确认）；证书 `ecb8a401…`（可覆盖 1099）
- 两棵树 `MainActivity.java` `31b1f5451f7db73b1e3def1529823817`、
  `engine/JpegExif.java` `ad3d138f6b39c581244d186453a63473`
- **未发版、未 push、未装真机。**

## 边界（写在前面）
- **已经导出的旧成品补不回来**：它们的胶片只存在于被卸载掉的 prefs 里，文件里从来没有。
  实测用户那 60 张（`Pictures/SpektraLab`）只有 `Software=SpektraLab Android` 与拍摄参数。
  从这一版起每张导出都带 `SPK1|…`，重装、换机、拷到电脑都还在。
- 想让旧的一卷显示卷名，只有两条路：**重新导出那几张**，或者我加一个「标注这卷胶片」
  （选一支胶片 → 给整卷的 JPEG 盖章 + 写回记录；动的是用户自己的成品文件，需要确认）。
- 只写了 JPEG 的 APP1。TIFF / 线性 TIFF / DNG 没有盖章（相册本来也不列它们）；
  PNG 同理（不是现在的导出格式）。
- 02 只在 `Pictures/SpektraLab` 里找成品；别人放进来的 JPEG 会是「未标注」，这是对的。
