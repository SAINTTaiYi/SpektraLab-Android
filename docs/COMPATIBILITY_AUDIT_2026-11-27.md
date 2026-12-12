# 多设备兼容性审查记录（2026-11-27）

## 范围

本轮审查覆盖：Android API 24–36 的 Java 调用、HDR/P3 位图、MediaStore 导出与相册读取、Android 14 选择照片权限、MediaCodec 音频补轨、arm64-v8a ELF 依赖与页对齐、Vulkan shader 资产、第一引擎/第二引擎桌面回归。

没有安装 APK、没有修改 `/sdcard/Download/SpektraLab-dev.apk`、没有发布版本。

## 已处理

- 用 `PreviewBitmaps` 统一位图分配：API 26 以下回落 SDR；P3/线性半浮点在创建时指定色彩空间，不再在 API 24–28 调用 Android 10 才有的 `Bitmap.setColorSpace`。
- `Paint.setBlendMode` 仅在 API 29+ 调用。
- 补齐 API 24–28 的公共相册写入：申请 `WRITE_EXTERNAL_STORAGE`，先写隐藏临时文件，再写入 `Pictures/SpektraLab`，最后插入旧版 MediaStore `_data` 行；不使用 `RELATIVE_PATH`/`IS_PENDING`。
- API 29+ 使用 pending 行，复制后校验字节数再发布；失败时清理行并可回落 Downloads。
- API 33/34 读取权限区分 `READ_MEDIA_IMAGES` 与 `READ_MEDIA_VISUAL_USER_SELECTED`，选择照片权限不会被误判成“完全没有权限”。
- Fotufilm host/JNI 改用 API 24 目标构建；移除旧的 Android 9 强符号依赖。
- zlib 改由 NDK API 24 的 PIC archive 重新链接，统一 16 KiB `PT_LOAD` 对齐；LibRaw 的两个库使用正确的独立 SONAME；打包前清理构建机 RUNPATH。
- 增强 native 门禁：检查 APK 中所有 arm64 ELF 的 16 KiB 对齐、DT_NEEDED、SONAME、强导入和 API 24 NDK stub 解析。
- Vulkan 资产按引擎运行时注册表校验；移除无源码/无运行时消费者的旧模块。最终 APK 含 60 个运行时 SPIR-V 模块。
- 重写 silent AAC 的编码/排空状态机，避免旧版 `INFO_TRY_AGAIN_LATER`/EOS 路径在厂商 codec 上提前结束或无限等待。

## 本机验证结果

- `bash scripts/check.sh`：全部通过。
  - 静态审计：485 个吞异常，未超过基线 490；厂商判断、裸日志、时钟间隔、cleartext 等门禁通过。
  - 13 组契约测试，合计 394 个断言，全部通过。
  - API 兼容扫描：除主动注入的 API-29 sentinel 外无 NewApi/InlinedApi 发现。
  - 61 个 shader 源编译通过，0 个 orphan；APK 运行时注册表 60/60 匹配。
- 第一引擎 packaged APK 回归：Z50 NEF
  `mean 77.03/90.02/86.64`，哈希 `913ed9890ef57520`。
- Fotufilm packaged APK 逐字节复核：
  - c200 + crystal-archive + JPEG：`a74bfd88d4e01ef90b877f917e7275a2eb7da1e840912b8a93df9d6ebd16836e`
  - provia100f + screen + JPEG：`a22e9e1fb9cc6597356854cc1ec16846b388a41e4abd9a56722656a1ce017bbb`
  - c200 + crystal-archive + Z50 NEF：`e007b32d175aad9526854cc1ec16846b3885a41e4abd9a56722656a1ce017bbb`
- 私有验证 APK：`1.7.7e / versionCode 902`，SHA-256
  `84b4d856c260e93ae5637a1b06bb096415d2a2f9308dd3dda36e4d6fa22a8bbe`，大小 31,473,262 B。
  V2/V3 签名、APK 对齐、native 依赖门禁全部通过。

## 尚未能在本机证明的项目

- 没有当前可用的真机安装/操作回路，因此尚未证明 ColorOS、HyperOS、One UI 等系统相册的实际徽标、MediaStore 延迟和权限弹窗文案。
- 当前产物仍只有 `arm64-v8a`；32 位 ABI、x86/x86_64 不在本轮范围。
- Vulkan 驱动差异仍需要真实设备的 caps/渲染回归；本轮只保证 shader、库加载和桌面 bit-exact 基线。
- 没有把私有验证 APK 复制到 Downloads，也没有安装或发布。
