# SpektraLab 1.7.7h（904 → 905）— 2026-11-27 D1 报错修复包

## 交付物
- `SpektraLab-1.7.7h-arm64-v8a.apk` = `/sdcard/Download/SpektraLab-dev.apk`
- 31,874,762 bytes，SHA-256 `eb65330e54a7b539f87469b86ece6c0660c70230897979e692985306cf811d56`
- versionCode 905 / versionName 1.7.7h，包名 `app.spektralab`
- 1.7.7g（=`/sdcard/Download/SpektraLab-1.7.7g-arm64-v8a.apk`，SHA-256 `05cabf36…169cd`）作为同日前一包保留

## 依据
2026-11-27 00:00–20:00（+08:00）D1 `spektralab-logs`：50 条 error、52 条 crash 记录、18 条 native-crash、7 条 steps，涉及 40 个记录号。

## 本包改动（全部在 Java 层，native 未重编）
1. **颜色轨迹动画的圆角读取**：`GradientDrawable.getCornerRadii()` 在部分 ROM 上对只设了统一圆角的 drawable 抛 NPE。12 份 Java 崩溃栈（`collectFrames` → `getCornerRadii`）都是它。改为 `safeCornerRadius()`，任何 `RuntimeException` 按"直角"处理。
2. **迟到的弹窗**：更新公告与错误详情在 Activity 已 detach 后 `show()`，`BadTokenException`（2 份 Java crash）。新增 `canShowDialog()` / `showDialogSafely()`，所有自定义弹窗与底部面板统一走它；`UpdateCheck` 的 `post`/`toast`/`show` 增加生命周期判定。
3. **启动缩略图不得解码照片**：`restoreSessionState`（UI 线程）对缺失缓存调用 `rebuildThumb` → 对 DNG 走 SkRawCodec（`libdng_sdk`），一份输入分发超时 ANR。改为只读缓存，缺失项交给 `thumbs-rebuild` 线程逐个补建后回填。
4. **旧版 3D LUT 伪胶片 id**：`filmStock = "lut:nostalgic_neg"` 被送进 `spk_open`（3 条 `bad stock name`）。`applyLook` 现在丢弃 `lut:` 前缀的旧值并按"原图"恢复。
5. **场景宽容度双膝交叉**：手动高光膝位覆盖求解值时可能 `shadow_knee >= highlight_knee`，引擎硬拒（1 条）。拟合结果现在夹到 `hk - 0.02` 并记 `knee-order-clamped`。
6. **fotufilm 取消不再报错**：`rc == 3` 改为 `CancellationException`，画布显示"已取消"，不再弹"渲染失败"错误框、不再上传 error 行（1 条）。
7. **内存类失败的错误码**：`buffer too small` / `single-frame ceiling` / `above half of this device's GPU memory` / `cannot allocate` 现在都归入 E-1003，不再落到 E-9000"未归类"。
8. **不再建议缩小导入**：按原图重开失败、以及 fotufilm 超单帧上限时，文案不再建议「缩到…」；改为说清内存不足、原文件与编辑保持不变。引擎侧限制本身未改。

## 本机验证
- `scripts/check.sh`：审计 9 条规则通过（吞异常 485/490）；13 组契约测试 394 项全过；API 24 lint 干净；61 个运行时 SPIR-V 模块匹配；62 个 shader 编译 0 失败 0 孤儿。
- APK：`apksigner verify`（v2/v3）、`zipalign -c -P 16 4`、10 个库 DT_NEEDED 闭合、API 24 强导入、ELF LOAD ≥16 KiB 全过；包内 dex 与打包树 `app/build/dex/classes.dex` 逐字节相同。
- 引擎入口回归（`app_process`，8192×6144 输入，用本 APK 的 dex 与 native）：
  - SPK `exportJpeg`：8192×6144，10.326 s；与 1.7.7g 同输入输出**除 EXIF IFD0 DateTime（字节 [166,185)）外逐字节相同**，52,703,624 B。
  - Fotu `FotuFilm.process`：8192×6144，rc=0，13.86 s，19,098,025 B；与 R4 参考**除 ICC 创建时间（[62,74)）外逐字节相同**。

## 明确没有修的（有证据，但不在本包内解决）
- **native-crash 18 条**（1.6.2m 11 / 1.7.0 4 / 1.7.4t 3）：全部是旧版本包的上传（含 1.6.2m 的 build 时间 Nov 11），栈落在 1.6.2m/1.7.0/1.7.4t 各自的 `.so` 偏移，不是 903/905 的代码。903 的 10 个库与 905 逐字节相同，本包未改动 native。
- **`ArrayIndexOutOfBoundsException: length=2; index=2` 19 条**：全部来自 1.7.4t(839)。当前源码里 `exportJpegMixed` 已返回 `{w,h,ms}`，导出侧也用了 `info.length > 2` 的防御读法；本机无法在 905 上复现，只能确认代码路径已非旧形态。
- **系统原因退出**：`reason=3` LOW_MEMORY 7 条、`reason=2 status=9` SIGKILL 4 条（OEM 清理器）、`reason=6` ANR 7 条（其中 3 条是启动缩略图，已按第 3 条修；其余 4 条主线程等 `renderMutex`，需把 `loadImage` 整体移出 UI 线程，属结构性改动，未在无真机验证的情况下改动）。
- **RAW 报错**：`decoder reported corrupt data` 6 条、Nikon HE/HE★ 2 条、DNG JPEG XL 2 条、`Unsupported file format` 1 条 —— 都是解码器能力/文件本身，文案已明确指路。
- **`fotufilm` 12000×8000 + 片边超 84 MP 单帧上限**：引擎按像素上限拒绝，本包只改文案，未做分带。
- **`E-1011` fma probe 失败**（1.6.0e，旧包）、**`照片已不可访问`** 7 条（1.6.0t，旧包的授权失效）：旧版本行为，903 起私有副本 + 权限预检已覆盖。

## 未验证
- 未安装到真机，未走 Activity/MediaStore 全流程；ADB 无设备。上述 `app_process` 只覆盖两个引擎入口。
