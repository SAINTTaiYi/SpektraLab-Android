# SpektraLab 1.7.7i（906）— 大画布峰值内存

## 交付物
- `/sdcard/Download/SpektraLab-dev.apk` = `SpektraLab-1.7.7i-arm64-v8a.apk`
- 31,874,762 bytes，SHA-256 `e26b2dba75561b05acf96ced001c5981bafd897f1b46659a767e82db906a8321`
- versionCode 906 / versionName 1.7.7i；1.7.7h（905，`eb65330e…1d56`）留在同目录

## 改了什么
1. **片边画布不再同时存在两份**（`host.cpp`）：`canvas_pass` 产出交错 RGB 后，`canvas_r/g/b` 是从它拆出来的；拆完立刻释放交错那份。114 MP 画布上省 12 B/px（1.37 GB）。
2. **`source_rgba` 在画布建好后释放**：有画布时内核develop 的是画布，缩到目标尺寸的 RGBA（16 B/px 画面）已无读者。114 MP/75.5 MP 画面省 1.21 GB。
3. **测光平面在 develop 前释放**：有画布时 `red/green/blue`（12 B/px 画面）只被 `tone::Measurement` 读，读完即释放。75 MP 画面省 0.9 GB。
4. **画布上限改为按可用内存**（Java）：`SPK_MAX_CANVAS_PIXELS = clamp(可用×55%/68 B, 84 MP, 320 MP)`，每次 develop 设置并在结束后恢复原值，避免影响 `spk_engine_create` 自己的上限。低于 84 MP 时行为与之前完全一致。

## 本机实测（这台 12 GB 机器，MemAvailable ≈ 4.4 GB）
| 画布 | 旧 host 峰值 | 新 host 峰值 |
|---|---|---|
| 3278×3028（9.9 MP） | 1167 MiB | **878 MiB（−289 MiB，−25%）** |
| 52 MP | ≥3.6 GB（未跑完） | ≥3.6 GB（未跑完） |
| 11128×10277（114.4 MP） | 未测（会触发低内存杀后台） | 3.4 GB 时人工终止 |

结论：省下的拷贝与模型吻合（12+12+16 = 40 B/px 中在峰值处生效的 28 B/px，9.9 MP 画布上 287 MB）。但 **52 MP 画布仍需 ≥3.6 GB**，说明这一档的峰值由 develop 本身决定（约 68 B/px 画布），不是拷贝。114.4 MP 按此外推需 ~7.8 GB，**这台机器给不出来**。

## 逐字节验证
- 50 MP 无片边（8192×6144，c200/crystal）：新旧 host 输出 **19,098,025 B 逐字节相同**（仅 ICC 创建时间 [62,74) 不同），且等于 R4 参考。
- 3.3 MP 片边（3000 长边，135 门）：新旧 host 输出 **4,410,249 B 逐字节相同**（仅 ICC 时间 2 字节）。
- 906 APK 内 dex 与 `app/build/dex/classes.dex` 相同；包内 `libfotufilmhost.so` = `ee7d93a5…88cb`（本机 R4 配方重建，除 3 处释放外与出厂 host 同源）。
- SPK 8192×6144：10.53 s，与 1.7.7g 逐字节相同（仅 EXIF DateTime）。
- `apksigner` v2/v3、`zipalign -c -P 16 4`、10 库 DT_NEEDED、API 24 强导入、61 SPIR-V 全过。

## 没做的
- **114.4 MP 仍然导不出**：要把 develop 分带（Halide 内核），或改成"先按画面尺寸冲印、再把片基/齿孔/印字合成上去"（后者不是逐字节等同的渲染，属于产品决定）。
- 没有为了能跑而降低任何尺寸或加近似。
