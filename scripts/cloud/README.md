# 云真机 / 农场：现在能自动化什么，不能自动化什么

这份笔记先把边界写清，免得下一个人以为「装个 Firebase 就完事」。

## 能自动化

1. **装机 + 启动 + 收证据**。App 的 `boot.txt`（`/sdcard/Android/media/app.spektralab/boot.txt`）
   是同步写的，进程被杀也在；里面已经有 `compat: device: …`、`caps {…}`、每一步导入/渲染打点。
2. **诊断包**。设置 → 关于与诊断 → 诊断包：一份 ≤6 KB、经过 `Redactor` 的文本，含设备签名、
   策略、GPU 扩展、帧参数。远程跑一台机器只需要拉这一个字符串。
3. **契约测试与 shader 编译**（不需要设备）：`bash scripts/check.sh`。

## 不能自动化（不装 instrumented test 的前提下）

- **点界面**。没有 UI 自动化依赖，导出、选胶片、片边这些都要手指。
  ⇒ 农场只能验证「启动到可交互」这一层，以及用户手动操作后留下的 boot.txt。
- **判断画面对不对**。`fx_test` 是桌面/本机探针，需要那张 26 MB 的 NEF，不进仓库。
- **iOS/macOS 的对照**。那是另一个仓库。

## 两个脚本

- `device-preflight.sh [serial]`：一台机器接上后，先确认「它是哪台、装的是哪版」，
  并把 `Compat` 会读的每个字段打出来。任何一条与真机库对不上，后面的数据都不能用。
- `farm.sh <apk> [serial…]`：对每台设备 `install -r` → 启动 → 等 25 s → 拉 boot.txt →
  汇总成一份 `farm-<date>.txt`。**没有 adb 环境时它一定跑不了**，这是有意为之：
  这份文件是规范，不是承诺。

## 为什么不做 Firebase Test Lab

它跑 Robo/Instrumentation，而本仓库没有 Gradle、没有 AndroidX、没有 instrumented test
（`build-dex.sh` 是 `javac → d8`，`app/libs` 是空的）。要接它得先引入整套 Gradle 工程，
而 owner 的决定是「没有 CI」。真要接，最小改动是给 Firebase 一个能 `am start` 的 APK +
一个 `adb shell` 脚本 —— 也就是 `farm.sh` 的形状。
