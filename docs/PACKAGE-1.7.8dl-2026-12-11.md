# PACKAGE 1.7.8dl (1041) — 2026-12-11

## 报告
- **SL-261211-6E39**，1.7.8db / 1031，Adreno 750（128 MiB 单缓冲）。
- 轨迹：导入 3072×4096 JPEG → engine/session 正常 → 渲染开始 →
  `Thread-2 shader exists=0 len=-1 dir=0 files=-1` → `main engine:create sim=0` →
  `exit: reason=2 (SIGNALED) status=6`。
- D1 `native-crash`：`signal 6 (SIGABRT)`，`#07 libspektrafilm_engine.so+0x19ea60`。
  用未剥离构建的符号表（`readelf -sW` 地址包含）符号化：
  **`spk_trim_pool`**（0x19ea3c, size 116）——不是引擎创建、不是渲染节点。
  同一签名（`+0x24c360` = crash_handler，`+0x19ea60` = spk_trim_pool）在
  Adreno 750 / 830、Mali-G925-Immortalis、Maleoon 955 共 6 台、全部 1031 上出现，
  是系统性竞态，不是这台设备。

## 两个根因
### 1）着色器镜像每次启动都被“重建”，而且是删除后就地复制
`vulkanMirrorOk` 用 `getAssets().openFd("resources/vulkan/*.spv").getLength()`
比对长度；但 aapt 把这 **67 个 .spv 全部存成 Defl:N**（实测 67/67），
`openFd` 对压缩条目抛异常 ⇒ 检查永远 false ⇒ 每次 `getResourcesDir()` 都
`deleteTree(vulkan)` 再复制。`shader exists=0 dir=0 files=-1` 正是删除窗口里
probe 看到的空目录；渲染在这个窗口里打开 `spk_geometry_resample_df.spv` 就得到
`cannot open Vulkan shader`，随后触发引擎重建。
（这一条同时解释了 2026-12-07 的 SL-261207-A902 / 3EE7 一类“镜像少一个文件”。）

修法：
- 检查改成 **APK 的 `resources/assets.id` + 每个 `.spv` 的 SPIR-V magic（0x07230203）+
  文件长度 4 字节对齐 + 数量 ≥60**；不再使用 `openFd`。
- 复制改成**先写到 `vulkan.staging`，再 rename 原子换入**（旧目录 rename 成
  `vulkan.old`，换入后删除）。任何在途打开持有旧 inode，不会看到半个目录。
- 镜像里写入 `.id`（与 `resources/assets.id` 比对），旧镜像第一次启动会重建一次。

### 2）`prefetchEngine.trimPool()` 与引擎重建竞态 → SIGABRT
`rebuildEngineAndReload` 在 `renderMutex` 内 `session.close()` + `engine.close()`；
而片基预取队列在 `renderMutex` **外**调用它启动时捕获的 `prefetchEngine.trimPool()`。
引擎被关闭后，`spk_trim_pool` 里的 `std::lock_guard` 锁的是已销毁的 mutex，
libc++ 抛 `std::system_error`，JNI `nativeTrimPool` 没有 catch ⇒
`std::terminate` ⇒ SIGABRT，栈正好落在 `spk_trim_pool`。

修法：
- `prefetchEngine` 的 trim 放进 `synchronized (renderMutex)` 并**重新读 `engine`
  字段、只有仍等于捕获的那个才 trim**。
- `rebuildEngineAndReload` 先 `stopPrefetch()` + `clearShelfCache()`，再在锁内关闭。
- 其余 trim（`onTrimMemory`、`onLowMemory`、`loadImage` 两处、
  `trimPoolIfBloated`）全部进 `renderMutex`；`trimPoolIfBloated` 的
  `memoryReport()` 与 trim 一起在锁内。
- 原生兜底：
  - `spk_trim_pool` 整体 `try/catch(...) -> 0`；
  - `nativeTrimPool` 也 catch，绝不把异常抛过 JNI；
  - `spk_memory_report` / `spk_capabilities` / `spk_device_profile` /
    `spk_device_caps` 同样 catch，返回空串/`{}`（诊断读不该杀进程）。

## 验证
- 引擎像素：Z50 golden **`913ed9890ef57520`**（mean 77.03/90.02/86.64），
  新旧 `.so` 一致（try/catch 不改变任何计算）。
- 镜像检查探针（`~/spk-debug/mirrorprobe`，用成品 APK 的 assets + 新 dex）：
  正常 true；删一个 `.spv` false；截断到 2 B false；改 magic false；
  缺 `.id` false；恢复后 true。**0 failures**。
- audit 475 < 490；契约 19/19；`check-libs` 11 库闭合；`check-apk-assets` 67 SPIR-V；
  `zipalign -c -P 16 4` ok；v2+v3，证书 `ecb8a401…`（可覆盖 1040）。
- 包内 `classes.dex` = `64867f7e56aae601d41b394704b9ef13`（与 build/dex 一致）；
  包内 engine = `2dcacddc3bbe640240d0e03e8217cb49`（与 staging 一致）。

## 交付
`/sdcard/Download/SpektraLab-1.7.8dl-arm64-v8a.apk` = `SpektraLab-dev.apk`
= `app/build/SpektraLab-complete.apk`
30,821,331 B
SHA-256 `a349d9489f0b5ca5493712570b7d412c26a3ca34b229d25589cb73614839390c`

## 边界
未装真机。镜像竞态与 trim 竞态的复现依赖并发时序，探针只覆盖了检查逻辑本身；
真机需要观察第二次启动后 `boot.txt` 是否有 `mirror rebuilt`（应只在升级后第一次出现）。
