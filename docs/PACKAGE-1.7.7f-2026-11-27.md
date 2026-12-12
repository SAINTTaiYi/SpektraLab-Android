# SpektraLab 原版包构建记录 — 1.7.7f（2026-11-27）

## 交付物

- 包名 `app.spektralab`，应用名 `SpektraLab`，versionCode `903`，versionName `1.7.7f`；不是 `app.spektralab.perf50` 测试包，没有计时 overlay。
- APK `SpektraLab-1.7.7f-arm64-v8a.apk`，31,874,762 bytes，SHA-256 `8c45dd3a7399940a00789d44787c004985ff6a14c4542c19469e53294162ba53`。
- 已复制到 `/sdcard/Download/SpektraLab-dev.apk` 及同目录版本名文件。原 1.7.7e/902 APK 另存为 `/sdcard/Download/SpektraLab-1.7.7e-arm64-v8a.apk`，SHA-256 `84b4d856c260e93ae5637a1b06bb096415d2a2f9308dd3dda36e4d6fa22a8bbe`。

## 构建与检查

- 由标准 `~/SpektraLab-apk/build-apk.sh` 生产。构建期间使用 `SPK_COPY_TO_DOWNLOAD=0`；通过 APK 检查后才替换 Downloads 默认 APK。旧包保留了独立版本名副本。
- 新旧 APK 的签名证书 SHA-256 指纹一致：`ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`。在已安装 1.7.7e 的设备上，1.7.7f 的同签名、更高 versionCode 允许直接升级。
- 通过 `apksigner verify`、16 KiB `zipalign`、APK ZIP 完整性、APK 内 DEX/native 与 staging 逐字节一致性、10 个库依赖闭合及 API24 强导入、ELF LOAD ≥16 KiB、61 个运行时 SPIR-V 模块检查。`aapt dump badging` 确认原包名、版本、名称及启动入口。
- `scripts/check.sh` 全绿：审计、13 组契约测试、Android API24 lint、62 个 shader 编译、0 失败、0 孤儿。
- APK 内 SPK native SHA-256 `2e3ac0552ee1a5f14d19612cfe8bf657258392eac3da1e56326bc65bdbc48fae`；Fotu host SHA-256 `de0fac8bc59fb752be7be8914d4bb6dbfc8db7a739cd8df82a53e9a0ac900425`。Fotu 是 R4 锁定 Halide 的 direct-ABI host；对已实测 R4 host 执行同样的清 RUNPATH 与 strip 后，得到完全相同的字节。Halide pin `58868f0c7106f8e1214c8ae14f55e3157659b8e0`、LLVM 21.1.8。代码、patch 和构建说明在 `~/spektralab-android/tools/perf50-exact/pinned-r4/`。
- 标准原版 Java/Dex SHA-256 `4c90e77c6a511e52605674fd0b76d76422bd77d06139a0680afa6a27226eb1c6`；未包含私有诊断时间线代码。LICENSE、AI-NOTICE 与引擎/光谱数据许可声明均保留在本地源树和资产中。

## 本机验收范围

以该 APK 的标准 DEX 和其中打包的 native 库，通过 `app_process` 对 8192×6144 输入从两个引擎入口各连续跑两次：

- SPK：10.398 / 10.125 s；两份输出与对应基线逐字节一致，仅屏蔽 EXIF IFD0 `DateTime` tag `0x0132`。
- Fotu：16.313 / 15.788 s；均走 `exact-static`；JPEG 均为 19,098,025 bytes；仅 ICC 创建时间变化，其余字节与参考图完全一致。

**限制：**这是该标准 APK 的 DEX/native 引擎入口验收，不等于新 APK 已安装后的 Activity/MediaStore 端到端复测。当前 ADB 无设备；助手没有安装新 APK。用户此前在独立 diagnostic 包上实际测得 SPK 13.614 s、Fotu 17.439 s，但这些结果不能冒称为新重打包 APK 的 UI 实测。本次仅本机打包，未提交 Git、未推送、未发布官网或更新公告。

## 版本

两棵源码树 Manifest 同步设为 903/1.7.7f，未改发布公告。旧 1.7.7e 已归档。源码工作树尚未提交；最终 APK 由用户从 Downloads 文件管理器安装。
