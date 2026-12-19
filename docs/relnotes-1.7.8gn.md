## SpektraLab 1.7.8gn / versionCode 1121

自 **v1.7.8gk (1118)** 以来的三个版本（1.7.8gl / 1.7.8gm / 1.7.8gn）。安装前请核对 sha256。

- APK（arm64-v8a）：**31,919,201 B**
- SHA-256：`5f616bb9f676bd8b3c52086e65c118083cd4659c06db359b11944a2363937996`
- 差分补丁：`patch_1118_to_1121.hdiff` 等（19 个基座：1093、1103–1120；从 1118 及附近版本升级走增量）

### 修复

- **批量导出「显影」无反应**：批量状态没传进格式矩阵；批量下「显影 / 实况」重新置灰并说明原因。
- **fotufilm 推拉档位**：换卷后旧推拉档位不合法 → `no ±X stop condition ...`；按 0 出片并清空。
- **批量导出 + 画框模板**：计划阶段就提示「画框模板需单张导出」，不再逐张报 E-9000。
- **导出面板 ANR**：进度 tick 不再在 UI 线程 `sniffImageSize`；按源缓存，后台只测一次。
- **lens 头读取 ANR**：`applyLensfun` 预读 256 KB→4 MiB 头并缓存，`readSourceHead` 命中即回。
- **四分之一转 E-1001 128 MiB**：turns 1/3 的几何分带改矩形 tile；`spk_geometry_resample_df` 同改。
- **E-1009 zoom 分带**：`downscale` band 按实际字节逐次减半，不再 132.9 MiB。
- **vivo 实况徽标**：「实况容器」新增 `vivo / iQOO（VCamera + vivo 尾盒）`：VCamera 三字段 + EXIF UserComment + `vivoMediaExtInfo` 尾盒；RomFamily 认 vivo/iQOO。

### 已知边界

- vivo X100 / X200 及更早的原生实况是 JPG+MP4 双文件，单文件导出可能拿不到徽标。
- 无真机验证：vivo 方言为选项，默认仍是 860 形状。

### 包内变化（相对 1.7.8gk）

- `classes.dex`（上述 Java 改动）
- `libspektrafilm_engine.so`、`assets/resources/vulkan/spk_geometry_resample_df.spv`（1.7.8gm）
- `AndroidManifest.xml`（1121 / 1.7.8gn）
- 签名证书不变（可覆盖安装）。
