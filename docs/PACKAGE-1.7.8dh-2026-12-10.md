# 1.7.8dh（versionCode 1037）— 相机已校正过的 Sony JPEG 不再被 Lensfun 二次校正

## 一、报障
`SL-261210-0FF0`（1.7.8dg / 1036）：选择引擎、选择胶片后，整个照片就会畸变。
D1 的轨迹显示同一张 `DSC02895.jpg`（5456×3632）在导入时查到了
`Sony E PZ 16-50mm f/3.5-5.6 OSS I/II @ 16mm · Lensfun ptlens · c1 +0.11244 k1 -0.35402 c3 +0.13434 gain 0.91258`，
并把这份 profile 叠加到了画布上。

## 二、根因：这是一张**相机已经校正过**的 JPEG
用 ExifTool 读原图：

```
[Sony] Distortion Correction Setting   : Auto
[Sony] Distortion Corr Params Present  : Yes
[Sony] Distortion Correction           : Applied
[Sony] Distortion Corr Params          : 104 0 -128 -272 -464 -664 -904 -1152 ...
```

Sony 相机（ILCE-5000，E PZ 16-50 @16mm）已经把桶形校正**烘进了 JPEG**。App 只读了
`LensModel`，又用 Lensfun 对同一支镜头做了第二遍校正——已经拉直的墙线被反向弯回去，
所以整张照片像被“畸变”了。选引擎/选胶片只是触发一次重渲，让这个既有错误重新显形。

`LensExif` 原本只读标准 EXIF（Make/Model/LensModel/Focal…），没有读 MakerNote。Sony 的
`DistortionCorrectionSetting` 在 MakerNote 的 tag **0x2013**（0 关 / 1 开 / 2 Auto）。

## 三、修法
- `LensExif` 新增 `cameraDistortionCorrected` / `cameraCorrection`；`walk()` 放行 tag `0x927C`
  （MakerNote），`readSonyMakerNote()` 在 `SONY DSC` 块里扫 12 字节 entry 的 tag 0x2013。
  值为 1 或 2 → 相机已（或按 Auto 已）校正。
- `MainActivity.applyLensfun()`：**非 RAW** 且 `cameraDistortionCorrected` 时，不建 Lensfun frame，
  在「畸变」滑杆下写「这张 JPEG 已由相机校正过畸变，镜头配置文件不再叠加」，并记
  `lens-db … Sony DistortionCorrectionSetting=2 -> skipped (camera already corrected)`。
  手动「畸变」滑杆仍然有效；RAW（ARW/DNG）不受影响——RAW 没有被相机校正，内置 DNG
  OpcodeList3 仍优先。
- 英文表新增同句（`This JPEG was already distortion-corrected by the camera — the lens profile is not applied again`）。

## 四、验证
- `LensProbe`（包内 dex）对同一文件：`own=true Sony DistortionCorrectionSetting=2`；
  对 Vivo / Xiaomi 的 JPEG：`own=false`，Lensfun 照旧。
- 同一张图用 host 渲两次：identity（= 相机 JPEG 原样）墙线直；带 Lensfun 的 `geo:` 版本
  四角多裁 9% 且墙线反向弯曲——这正是被二次校正的样子。
- 审计 9 条全绿（swallowed 474<490）；契约 **19/19**；引擎一行未改，11 个 `.so` 与 1036 逐字节相同。

## 五、交付
`/sdcard/Download/SpektraLab-1.7.8dh-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,796,755 B，SHA-256 `49ae31cc2b60e5be948d260f86b1a2740858f4657db80c8a0e66a5185801624b`
- 1037 / 1.7.8dh；dex 2,134,256 B md5 `c0634e0b214676c8223bc200e0860efd`
- v2+v3（`ecb8a401…`，可覆盖 1036）
- 旧 1.7.8dg 副本已从 Download 删除，只留 dev 与当前版本

## 六、边界
- 目前只识别 **Sony MakerNote 0x2013**。其他厂商把校正烘进 JPEG 的（Canon/Nikon 的部分机型）
  还没有对应字段；那些文件仍可能二次校正，用户可以关掉「镜头配置文件」或用手动滑杆。
- **已经在内存里的当前帧**仍持有旧的 `lensfunFrame`；更新后重开这张图（照片栏点一次）或重导，
  就会走新的跳过路径。已经导出的 `SpektraLab_1796907969543.jpg` 是二次校正版，重导后再导一张即可对比。
- 1.7.8dg 的「新导入不继承上一张构图」仍然有效（那次报障里的旋转/裁切来源）；两条是独立问题。
