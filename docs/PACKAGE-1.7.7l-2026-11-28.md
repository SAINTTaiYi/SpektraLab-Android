# SpektraLab 1.7.7l / 909：SPK + Fotufilm 原尺寸 200 MP JPEG

日期：2026-11-28。**本地签名开发包，不是线上发布。**

- 文件：`SpektraLab-1.7.7l-arm64-v8a.apk`；包名 `app.spektralab`，minSdk 24，arm64-v8a。
- 大小：31,915,722 B。SHA-256：`035c261a0d83c78d782a545154500d53a23a5e267dc2e4a3d9c88feea7e02ef9`。
- 下载目录的版本名文件和 `SpektraLab-dev.apk` 都是这份已测包。与原开发包签名一致；旧 dev 另行保存，未安装或推送。
- 包内 MD5：`classes.dex` `a0167328917ab12a93005ec6013d6a81`；SPK `02d6adb57e47135a0920961720be1678`；Fotu host `b6130cf1477cd91bdd72f9cc18483576`；Fotu codecs `e3b70f57e07f4d0ea4b0acd76c7eea20`。10 个 `.so` 和 `classes.dex` 均与打包目录对应文件相等。

## 最终 APK 实机验收

REDMI Turbo 4 Pro，SM8735 / Adreno 825，Android 16。同一张真实的 40,654,321 B JPEG，12288×16384 = 201,326,592 像素。实际调用最终 APK 的 Java/JNI，以两颗引擎各自的 C200 和 Crystal Archive 从文件解码、显影、冲印到 JPEG；未缩放、未贴预览、未借用完成文件、未关闭渲染阶段。SPK `full`，Fotu `maxEdge=0`；普通静帧、胶片强度 100%，未加片边、用户裁切、画框或实况。

| 引擎 | 源尺寸 | 成品尺寸 | 解码到写出 | 成品大小 | 独立解码 |
|---|---|---|---:|---:|---|
| SPK（q95） | 12288×16384 | 12288×16384 | 199.875 s | 180,807,903 B | 4:4:4，ICC 588 B，Exif 162 B，0 warning |
| Fotufilm（q98） | 12288×16384 | 12288×16384 | 122.565 s | 51,831,978 B | 4:4:4，ICC 580 B，Exif 316 B，0 warning |

独立 libjpeg 解码器读完了两张成品的每一行；该样本没有常色行或重复行。两次 200 MP 测试**同引擎之间**全 JPEG 字节相等（仅屏蔽新生成的 Exif/ICC 时钟）；不要求两颗引擎出相同色彩。合跑峰值 RSS 1981.24 MiB，系统最少可用 2932.51 MiB（RSS 含文件映射页，非独占系统内存）。SPK 渲染池高水位 801.9 MiB，另以 1,610,612,736 B 无名临时文件储存 RGBA16。建议从内置存储预留约 8 GiB（临时占用，不是成品所需）。

这次测试运行于手机的 `app_process`，验证的是所交付包的引擎及 Java/JNI 导出接口，没有安装 APK、操作 Activity 或实测 MediaStore 交互，没有覆盖其他 SoC。200 MP 的 RAW 输入、TIFF/DNG、Ultra HDR、实况、低强度混合、片边及其他组合不在本次验收范围内。

## 实现与回归

- **SPK**：原 JPEG 按行读取，复用 Android ICC 转换和 EXIF 矩阵；大图以无名磁盘文件为完整平面的存储，已有 Vulkan 着色器只绑定对齐的窗口，同一平面别名仍共享窗口。同步提交和同步回写保留，IIR 的 carry/物理参数不变，冲印末段直接送连续 RGBA16 行给现有 JPEG 编码路径。不会去申请整个 200 MP RGB32F 显存。保留普通会话既有策略。
- **Fotu**：从原 JPEG 读 scanlines；使用同一个 Fotu ICC scene converter 和 JPEG RGB encoder。scene 和输出中间层落盘，Halide 用现有区域版执行，保留原尺寸、原编解码选项和默认物理计算；不先分配整幅 RGBA，不再为 JPEG 做整图 RGBA→RGB 的往返拷贝。
- **入口**：SPK 导入选「按原图」，导出选「JPEG · 全尺寸」；无误用缩小的画布重试。Fotu 的全尺寸大 JPEG 调用传实际 `edge=0`，状态不会提示已缩小；超过三分钟的活跃导出也不会被预览 watchdog 当作已死而另起一遍。
- **50 MP 对照**：同一张 8192×6144 JPEG。SPK 整图解码/行解码/磁盘窗口三个分支彼此相等；Fotu 旧版/新版整图解码/新版行解码彼此相等（均只屏蔽生成的时钟）。SPK 4:2:0 宽色域 EXIF 1–8 全部逐像素通过。Fotu 小样本几何对照逐字节相同。
- **RAW 回归**：SPK Z50 NEF golden `913ed9890ef57520`；Fotu 同一 NEF 旧/新 JPEG 比对相同（仅允许生成时钟不同）。
- **门禁**：`scripts/check.sh`（13 组契约、API 24 lint、61 个运行时 SPIR-V、62 个 shader 编译 0 错误 0 孤儿）通过；签名、16 KiB 对齐、10 库闭合、强符号 API 24、资产和原生库/DEX 字节校验通过。

复跑工具：`tools/export200/`。本机证据目录：`~/spk-debug/export200-2wDcSDo9/`，`deliverable200-gate.log` 是最终验证；`deliverable200/out/` 是两张成品。原图和成品未上传。
