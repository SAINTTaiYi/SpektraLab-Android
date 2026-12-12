# SpektraLab 1.7.7r / 915 · 导出 EXIF · 2026-11-29

本地签名候选，继承 914。抽查旧成片：EXIF 段存在，但机身、快门、光圈、ISO、焦距和拍摄日期确实未写入，并非相册只隐藏这些标签。无安装、无 GitHub 推送或发布、无线上公告变更。原图文件不变。

## 根因和实现

- 旧 SPK 导出从 `MainActivity.session`（画布会话）找 RAW EXIF；全尺寸释放画布后，新开的导出会话虽有信息，旧 getter 仍会返回空。写原图和画框同样依赖此前设置的全局记录。旧 Fotufilm JPEG 抛弃宿主自带的元数据、重建相同的精简记录。SPK 给 TIFF / 线性 TIFF / DNG 的写出没有传拍摄标签；Fotu TIFF 只有少量字段，且本应进入 Exif 子目录的项写在 IFD0。
- `CaptureExif` 按照片读原始容器，处理两种字节序、长 JPEG 段链、RAW 的远偏移；保留有效拍摄标签及原始有理数。平台 / 当前导出 RAW 会话 / Fotu 自己的可读记录仅补缺项。包括机身、镜头、拍摄时间与时区/亚秒、曝光时间、光圈、ISO、焦距、等效焦距、曝光补偿等。默认不搬运 MakerNote、旧缩略图、相机或镜头序列号、所有者等。GPS 从原有同名 JPEG 位置设置与当前帧记录走，未获位置不写，不从宿主的整块 EXIF 恢复它。软件名、方向与尺寸由实际出口写；已经应用过旋转的图不被相册再转一次。MediaStore 写入和其排序策略未改。
- SPK JPEG 普通、按行编码、位图、Ultra HDR 在编码时写当前工作线程的记录；Fotu JPEG 在组合 Live / Ultra HDR 前只替换 EXIF APP1，保留压缩像素、ICC、其它 APP 段。TIFF / DNG 在应用缓存中追加规范 Exif / GPS 子目录并指向新的 IFD0；保持原始图像条带、位深、ICC、DNG 线性颜色/矩阵定义。Fotu 不新增 DNG 写出。
- 验收串起来时发现 914 的 Fotu Ultra HDR Java 声明存在但 JNI 符号缺失，原来会记一行日志后交付 SDR。补上 `nativeWrapUltraHdr`：用现有肩部曲线和同一个增益图函数，从全尺寸 JPEG 行读建立增益图，复用容器组装，不重新编码主图、不改 ICC、不改 HDR 容器方言。大解码中间面预分配并映射到临时文件，不用预览或缩图。

## 验收

先用 914 APK 重现，再测编译出的 DEX + 原生库，通过后打 915，最后从签名包抽出算码与动态库复跑。`qa/run-export-capture.sh` 和 `qa/verify-export-capture.py` 记录可重复的流程；本地日志目录在 `~/spk-debug/capture-exif-current.txt` 所指工作根下 `qa/`。

- Z50 无损 NEF：画布会话缺席的 A/B，SPK 5600×3728、Fotu 5568×3712，914 对照缺机身/拍摄日期/镜头等字段；915 用 ExifTool 逐字段对照两张成品和原片，13/13 成立。两引擎各自新旧 JPEG 码流与 ICC 一致，仅屏蔽 ICC 内生成时钟和 EXIF 段；并不是重新压缩后比较尺寸。
- 960×640 大端 EXIF 合成 JPEG（输入 Orientation=6）：双引擎成片 640×960、Orientation=1，保留镜头、ISO、拍摄时间、时区、亚秒和曝光项，带 GPS 与关闭 GPS 的路径按预期；位图合成/导出 helper 160×120；后一张无标签和另一条工作线程都未继承 EXIF/GPS。
- SPK 16 位 TIFF / 线性 TIFF / DNG 与 Fotu 16 位线性 P3 TIFF：直接比已写条带哈希相同，颜色/线性 DNG 定义不变；独立 ExifTool 可读拍摄标签。SPK 和 Fotu Ultra HDR：主图 EXIF 可读，MPF 与 XMP 长度指向真实第二张 JPEG；SPK 对应 914 HDR 的主图码流和增益 JPEG 不变，Fotu 新增的容器主图与其 SDR JPEG 扫描字节完全相同。Live 文件测试保留 EXIF、Oplus UserComment、XMP 和原 MP4 尾部。
- 18 个契约组通过；新增 `CaptureExifTest` 22 项，含两字节序、大偏移、重复 APP1、JPEG ICC/XMP/扫描保留、拒绝改 MPF 封装、TIFF/GPS 和临时清理。API 24 `NewApi, InlinedApi` lint 干净并检出阳性对照。SPK Z50 金标 `913ed9890ef57520`。签名与 914 同证书；包中仅 Manifest / DEX / `libspektrafilm_engine.so` 三项变化；10 库依赖闭合，16 KiB 对齐，67 个 SPIR-V 检查通过。

- 915 签名包复跑 911 镜头回归，双引擎预览与导出都通过；914 发光对照（同一 Z50 NEF）中，SPK/Fotu 各自开与关四份 JPEG 与 914 相同，仅屏蔽生成时钟。

### 边界

验证使用 Android `app_process`、签名 APK 的实际 DEX/JNI 和生成文件；不等同于安装后的完整 Activity、MediaStore/ROM 相册 UI 或分享验证，无 adb 目标。不能补回在来源文件或相册选择器中已经被删掉的字段，也不会修复先前已导出的文件，需从原片重导。66/201 MP 本轮未测，不引用旧版用时作为 915 成绩。

| 产物 | 字节数 | SHA-256 |
|---|---:|---|
| `SpektraLab-1.7.7r-arm64-v8a.apk` | 38,461,687 | `40f9a2005be4c1be41b2a0ae2987be93bf612b7d2241ff696c6ac88954fbbe6f` |
| `classes.dex` | 见包内 | `e575f16f6a938ef6a2add6b5bb5b17736fbf719c42c116e4e2def125ee7fff81` |
| `libspektrafilm_engine.so` | 见包内 | `04fb6f263f417fed9443e1114a559ce365804826e57b10e93b35c75a11408047` |

完整对应源码与历史许可证、署名同交付。包内已有 Fotu 宿主、AOT/资产及引擎渲染主体未改。通用源码树保留其各自的非 S60 实现；这个候选的精确 S60 源及配方在对应源码包内。
