# 1.7.8fo / 1096 — DNG 1.7 JPEG XL (Compression 52546) 现在能解了

现场：**SL-261214-D8C0**（1.7.8fl / 1093，三星 SM-S9180 / Galaxy S23，Adreno 740）。
三星 Expert RAW 自 2024-01 起把 RAW 平面存成 **DNG 1.7 + JPEG XL**（`Compression=52546`），
LibRaw 0.22.2 对这种压缩只有一个 **placeholder**，直接 `LIBRAW_EXCEPTION_UNSUPPORTED_FORMAT`
⇒ 本机报 `[E-1109]`「DNG JPEG XL 压缩，本机没有解码器」。用户的三张 `20261207_18xxxx.dng` 都是这类文件。

## 一、做法（为什么不是 DNG SDK）

Adobe 的参考实现放在 **DNG SDK** 里，许可与 GPL-3.0 不兼容，不能用。改用
**jxldec**（`kjk/jxldec`，MIT，单文件 C，零依赖，面向 Modular 码流与 libjxl 逐字节一致），
在 LibRaw 里补一个真正的 `LibRaw::jxl_dng_load_raw()`：

- `app/src/main/cpp/jxldec/{jxl.c,jxl.h,LICENSE.md}`（两棵树都有），`build-libs-raw.sh`
  把它拷进 `LibRaw-0.22.2/src/decoders/`，用 `clang -x c` 单独编译成 `jxldec.o` 一起进 `libraw.so`；
- `app/build/libraw-jxl-dng.py`（幂等）改四处：
  1. `src/decoders/fp_dng.cpp` 新增 `LibRaw::jxl_dng_load_raw()`（复用上游 `tile_stripe_data_t`，
     strip / tile 都能走），并在文件头加 `#include "jxl.h"`；
  2. `src/metadata/identify.cpp` 的 `case 52546` 选新解码器（placeholder 保留，供没有 jxldec 的构型）；
  3. `src/utils/decoder_info.cpp` 给它 `LIBRAW_DECODER_HASCURVE | LIBRAW_DECODER_ADOBECOPYPIXEL`
     （与其它整数 DNG 解码器同一条分配路径：3 通道写 `image`，CFA 写 `raw_image`）；
  4. `internal/libraw_internal_funcs.h` 加声明。
- 引擎（`engine/src/io/raw_decoder.cpp`）的 `supported_compression()` 原先用
  `strstr(decoder, "jxl_dng_load_raw")` 拦截，**会连新解码器一起拦**，改成只匹配
  `jxl_dng_load_raw_placeholder`。解码失败时再把 jxldec 自己的错误串
  （新导出的 `libraw_jxl_message()`，声明为 weak）拼进 `RAW unpack` 文案。

### 采样值换算（唯一需要判断的地方）

jxldec 一律把码流样本拉伸到 16 位：`u = round(s * 65535 / (2^bits-1))`。
DNG 里样本的两种布局，rawspeed 用两种模式命名：「from codestream」（`WhiteLevel <= 2^bits-1`，
码流值**就是**样本值）与拉伸模式（`s * WhiteLevel / (2^bits-1)`）。
两式合一是 **`v = round(u * max(WhiteLevel, 2^bits-1) / 65535)`**：

| 文件 | 码流位深 | WhiteLevel | 结果 |
|---|---|---|---|
| S24 Ultra 12 MP | 16 | 65535 | 恒等 |
| S24 Ultra 50 MP | 16（值本身是 14 位） | 16383 | 恒等（不除 4！） |
| 假想的 14 位码流 + 16383 | 14 | 16383 | 回到 s 精确 |
| Apple 10 位码流 + 65535 | 10 | 65535 | 拉伸到 16 位 |

**这一步踩过一次**：先写成 `v = u*WhiteLevel/65535`，50 MP 那张（16 位码流 + WhiteLevel 16383）
会被除以 4，白丢 2 位 —— 探针里整帧均值从 0.0378 掉到 0.0094。判据就是「码流 max 16785 > WhiteLevel 16383」。

## 二、证据

**1. jxldec 与 libjxl 0.12.0 逐字节相同**（同一段码流、同一份输出格式 UINT16/RGB）：

| 样张 | 码流 | 样本数 | 差异 |
|---|---|---|---|
| `20251005_142149.dng`（12 MP，16 位） | 18,987,331 B | 36,000,000 | **0（maxdiff 0）** |
| `20251005_142222.dng`（50 MP，16 位/14 位值） | 59,586,631 B | 149,475,072 | **0（maxdiff 0）** |

**2. LibRaw 写进 `image` 的样本 = 解码器输出**（12 MP 逐通道 min/max/mean 完全一致：
5/10702/183.926、16/21269/359.925、10/12968/188.613；首像素 107 278 95）。

**3. 是同一张照片**：12 MP 的解码结果（gamma 2.2 出 PPM）与文件内嵌 JPEG 预览（4000×3000）
在 64×48 网格上 **NCC 0.956**（旋转 270° 对齐；raw 与相机 JPEG 的白平衡/色调本就不同，0.96 是正常值）。

**4. 走的是 app 的导入路径**（`spk::io::decode_raw_compatible`，包内 `.so`）：

```
12 MP : ok 3000x4000  841–1354 ms  decoder=jxl_dng_load_raw()  unpack 486–752 ms   white=65535 black=0
50 MP : ok 6112x8152  3.6–4.5 s    decoder=jxl_dng_load_raw()  unpack 2.3–3.0 s   white=16383 black=0
        峰值 VmHWM 1,122,972 kB（rgb float 598 MB + LibRaw image 398 MB + 单条带 16 位缓冲 300 MB）
```
`flip=6` 已由 LibRaw 应用（3000×4000）；`decoder=jxl_dng_load_raw()` 证明 `supported_compression()` 放行。

**4b. 失败也要说清原因**：不支持的分支（浮点样本、额外通道、`SamplesPerPixel` 不是 1/3）
不留在「unsupported (-2)」，`jxl_fail()` 把具体形状写进 `libraw_jxl_message()`，
引擎拼在 `RAW unpack` 后面（文案含 `JPEG XL compression` ⇒ 仍映射 E-1109）。

**5. 无回归**
- Z50 NEF 金标 **`913ed9890ef57520`**（mean 77.03/90.02/86.64）：构建目录与**包内** `.so` 都通过。
- 同一张 3 通道 lossless DNG（`s23_12mp.dng`，Compression 7）：新旧 `libraw.so` 输出**逐样本相同**
  （hash `b45943ea539ea3f6`、error_count 7489 都是该公开样本自身的既有行为，不是本次改动）。
- `check-libs.py`：**12 libraries, every DT_NEEDED resolves**；audit 489<490；contract **19/19**。

## 三、交付

- `/sdcard/Download/SpektraLab-1.7.8fo-arm64-v8a.apk` = `SpektraLab-dev.apk`，
  **31,308,897 B**，SHA-256 `897d8cc989ff93a9f0fdbd04afc9ee1b108645173e314a53c2beb91cf159e6c7`，
  **1096 / 1.7.8fo**，v1+v2+v3（`apksigner verify` 在打包脚本里过），16 KiB 对齐。
- 包内：`classes.dex` 2,362,124 B `cb2929167111e19d13deb302fd744b73`（**Java 一行没改**，与 1095 相同）；
  `libraw.so` **1,497,456 B `8c67d26ce1915d6f9cfc158c438ded30`**（改动所在）；
  `libraw_r.so` `41c5b0a0…`；`libspektrafilm_engine.so` 3,039,656 B `57c5d61c…`（`raw_decoder.cpp` 改动）；
  `libfotufilmhost.so` `9660ac42…` 等 9 个与 1095 逐字节相同。
- `libraw.so` 由 1,215,120 B → 1,497,456 B（+282 KB，含 jxldec 与其错误串）。

## 四、边界（写清楚，不夸大）

- 只接受**整数**样本（jxldec 无浮点输出）、`SamplesPerPixel` 1（CFA）或 3（LinearRaw）、无额外通道、
  单帧、码流位深 ≤16；不符合就抛 `UNSUPPORTED_FORMAT`（引擎会把它写成解不出来的原因）。
- 每个 strip/tile 必须是**独立完整码流**（DNG 1.7 就是这么写的，Samsung 是单条带整幅）。
  jxldec 只有整幅渲染接口，所以每块要多一份 `w*h*cpp*2` 字节的 16 位缓冲：50 MP 时 +300 MB、峰值 1.12 GB。
- **未验证**：真机安装（本机无 adb）；CFA 的 JXL DNG、浮点 JXL DNG、lapped/分块多 tile 的真实样本
  （手上只有三星单条带样本）；50 MP 在 8 GB 机器上是否会因 +300 MB 被 LMK（换代时预算公式未动）。

## 五、复现/工具

- 解码正确性：`~/spk-debug/jxlprobe/cmp <dng> <off> <len>`（jxldec vs 系统 libjxl 0.12.0，逐样本比对）。
- LibRaw 层：`~/spk-debug/jxldng/probe <dng>`（open/unpack/error_count/hash + `dcraw_process`）。
- 引擎层：`~/spk-debug/rawjxl/probe <dng> [max_pixels]`（`decode_raw_compatible`，含 VmHWM、可 `WRITE_PPM`）。
- 样张（CC0 / 公开）：`~/spk-debug/dng/s24_12mp_jxl.dng`（22,467,374 B `a6b844d2…`）、
  `s24_50mp_jxl.dng`（66,671,237 B），来自 mirrors.tnonline.net/misc/ExpertRAW/。
