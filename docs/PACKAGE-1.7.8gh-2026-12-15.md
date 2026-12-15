# SpektraLab 1.7.8gh（1115）· fotufilm 解不了三星 DNG 1.7 JPEG XL（SL-261215-1CC3）

## 一、现场
- 记录号 **SL-261215-1CC3**，用户设备 **Samsung SM-S9180（Galaxy S23 Ultra）**，Adreno 740（128 MiB 分块），
  线上版 **1.7.8fv / 1103**；报障 `fotufilm 渲染失败（返回 1）` · `provia100f / screen`。
- D1 日志：`19:25:33.009 open-params | path=…/by-uri-v1/73c9…/20261207_181049.dng`，
  `19:25:33.990 probe-import | opened=true cap=36009136 edge=12000`（**第一引擎解码正常，4000×3000**），
  随后每一次 fotu 渲染：`fotufilm | rc=1 … src=…/20261207_181049.dng` →
  `decode failed (2): Could not unpack raw file: Unsupported file format or not RAW file`
  （c200/provia100f/acros100 等全部胶片、全部相纸、edge 256/1536 一致）。
- 用户指出素材在 `/sdcard/Download/QQ/`：**两张 S23 Ultra Expert RAW DNG**，TIFF IFD0 实测：

| 文件 | 大小 | 尺寸 | BitsPerSample | WhiteLevel | StripByteCounts |
|---|---|---|---|---|---|
| `20261207_181125.dng` | 25,373,965 B | 4000×3000 | 16,16,16 | 65535 | 23,875,128 |
| `20261206_184140.dng` | 68,750,460 B | 8160×6120 | 14,14,14 | 16383 | 59,991,422 |

  两者 `Make=samsung` `Model=Galaxy S23 Ultra` `DNGVersion 1.7` `Compression=52546`（**JPEG XL**）
  `Photometric=34892`（LinearRaw）`SamplesPerPixel=3` `ActiveArea` 全幅。
- 第一引擎 `rawjxl/probe`（libraw.so 0.22.2/0.22.3 + jxldec）两张都 ok：
  25 MB → `ok 4000x3000 decoder=jxl_dng_load_raw() 3246 ms`；68 MB → `ok 8160x6120 6230 ms`。

## 二、根因
1.7.8fo（1096）给**第一引擎**的 LibRaw 加了 DNG 1.7 JPEG XL 解码器（`jxldec` + `libraw-jxl-dng.py`，
  `identify.cpp` 52546 → `jxl_dng_load_raw`），但**第二引擎**用的是预编译 `libfotufilmcodecs.so`：
  - `strings` = `0.22.2-Release`；`nm -D` 只有 `LibRaw::jxl_dng_load_raw_placeholder`，**没有** `jxl_dng_load_raw`；
  - 这份 LibRaw 是上游 `tools/build-android-codecs.sh` 编译的，未打我们的补丁 ⇒ `unpack()` 走 placeholder
    `throw LIBRAW_EXCEPTION_UNSUPPORTED_FORMAT` → `libraw_strerror` = `Unsupported file format or not RAW file`。
  ⇒ 只要用户选第二引擎（任何 fotu 胶片/相纸）就必失败；第一引擎正常。

## 三、修法（只动 `libfotufilmhost.so`，不重建预编译 codecs）
- 新增 `app/src/main/cpp/fotufilm/Codecs.hpp` + `raw_jxl.cpp`：
  - `raw_jxl.cpp` 取自上游 `DhaliwalX/fotufilm-engine@822112e` 的 `Sources/CFotufilmCodecs/RawDecode.cpp`
    （Apache-2.0，文件头已注明出处/改动），**逐行保留**那套 RawDecode 阶梯（LibRaw 参数、DNG 双标定矩阵、
    BaselineExposure、绿增益/65535 归一、默认裁切、面积/双线性缩小、相机 RGB→Rec.2020 等）；
  - 只换入口：`fh_decode_raw_jxl()` 先查 TIFF IFD0 `Compression==52546`（`jxlDngCompression`，只读 header+IFD），
    是才解码，返回 0/1/2（成功 / 是 JXL 但失败 / 不是 JXL）。
- 新增 `app/build/build-libraw-fotu.sh`：把 **LibRaw 0.22.2 源码（已打 jxldec 补丁）** 编成
  `app/build/libraw/obj-fotu/*.o`（`-O2 -fPIC -DUSE_ZLIB`，**不开 USE_JPEG/USE_LCMS2**，**`-fvisibility=hidden`**，
  源树缺失时自动下载 tarball + 应用同一补丁）。隐藏符号是关键：`libfotufilmcodecs.so` 本身导出它内嵌的
  LibRaw 0.22.2 符号，host 的副本绝不能插到前面（`nm -D libfotufilmhost.so | grep LibRaw` = **0**）。
- `host.cpp` 解码调用点：`ffc_decode_raw(...)` 返回非 0 后 `fh_decode_raw_jxl(...)` 再试一次；
  成功则 `status=FFC_RAW_OK` 并打印 `raw-jxl | WxH decoded through the patched LibRaw`；
  非 52546 或失败保持 codecs 原来的错误文本不变。
- `build-fotuhost.sh` / `build-fotu-from-source.sh` 接线（`-I LibRaw-0.22.2`、`raw_jxl.cpp`、`obj-fotu/*.o`）。
- 两棵树已同步：`host.cpp` md5 `b251aaad…`、`raw_jxl.cpp` `1bffe0e8…`、`Codecs.hpp` `19d44991…`、
  `build-libraw-fotu.sh` `833f5e24…`、`build-fotuhost.sh` `d22ce94b…`、`build-fotu-from-source.sh` `1a987e26…`、
  `libraw-jxl-dng.py` `37c9dde6…`；Manifest 两树 1115/1.7.8gh。

## 四、验证（用**成品 APK 里解出的** host/codecs，不经 App UI）
- 包内 `libfotufilmhost.so` md5 `a431680cd640f0f40e96a4994dc9404a`（18,846,544 B，比 1114 的 17,452,448 大 1.39 MB，
  隐藏 LibRaw+jxldec），`libfotufilmcodecs.so` `5292dd02…` 未变；包内 host 导出 `fh_decode_raw_jxl`、0 个 LibRaw 动态符号。
- **两张 QQ DNG（`fh_slots_ea` + 包内 libs + `fitmore/res`，provia100f/screen）**：
  - 25 MB：edge 1024 / 1536 / **0（4000×3000 全幅，8.7 s）** 全部 `fh_process -> 0`，
    日志 `raw-jxl | 2560x1920 decoded through the patched LibRaw`（全幅 `4000x3000`）；
  - 68 MB：edge 1024 / 1536 / **0（8160×6120 全幅 49.9 MP，30.5 s）** 全部 `fh_process -> 0`，
    日志 `raw-jxl | 2560x1920 …`（全幅 `8160x6120`）；
  - 成片目视正常（25 MB = 晚霞天际线，68 MB = 夜景城市），`out25_full.jpg` 4,000×3,000、`out68_full.jpg` 8,160×6,120。
- 既有 S24 Ultra JXL DNG（`~/spk-debug/dng/s24_12mp_jxl.dng`、`s24_50mp_jxl.dng`）：edge 1024 也 `fh_process -> 0`。
- 回归（旧 host `d6b8f8c9…` vs 新 host，同参数同缓存）：
  - `fitmore/chart.jpg`（JPEG，provia100f/screen）：像素逐点相同（PIL max=0 / ndiff=0），
  - `nef/z50_lossless.nef`（NEF，c200/crystal-archive）：像素逐点相同（max=0 / ndiff=0）；仅 JPEG 容器字节（时间戳）不同。
- 门禁：audit 9 条全绿（swallowed 489 < 490）、contract-tests 19/19、`check-libs` 12 libraries 闭合、
  67 SPIR-V、`zipalign -c -P 16 4` ok、`apksigner verify` v2+v3（证书 `ecb8a401…`，可覆盖安装）。
- 与 1.7.8gg 对比：变的是 `AndroidManifest.xml`（versionCode/Name）、`libfotufilmhost.so`、`libfotufilm_jni.so`
  （重建，符号/大小 43,864 不变）；`classes.dex` md5 `858f7be2…` 与 gg 相同（Java 一行未改）、其余 10 个 `.so` 逐字节相同。

## 五、包
- `/sdcard/Download/SpektraLab-1.7.8gh-arm64-v8a.apk` = `/sdcard/Download/SpektraLab-dev.apk`
  = `~/spk-debug/delta-bases/1.7.8gh.apk`
- **31,902,817 B**，SHA-256 `e440316c335819180c5d1e67721acb4cbbd861cf49a5f6c9b6fc93e16b8a190b`
- **1115 / 1.7.8gh**；dex 2,409,052 B md5 `858f7be25f65679ef98e22b177eda02d`
- Download 的 `1.7.8gg` 副本已删；`~/spk-debug/delta-bases/` 保留 gg/gh。
- 两棵树 `docs/PACKAGE-1.7.8gh-2026-12-15.md` 同步；**未发版、未 push、未装真机。**

## 六、边界 / 未验
- **未装真机**：Activity 内点按/切引擎/导出面板未跑；只验到 fh_process（包内 host + 包内 codecs）。
- 50 MP 预览：RawDecode 的 `half_size` 判据是 `4×longEdge <= nativeLong`（2560×4=10240 > 8160），
  所以预览仍全尺寸 develop 再面积缩小；50 MP 全幅在 Termux 峰值可用内存 2.6 GB 下 30.5 s 成功，
  真机 App 进程（S23 Ultra 日志 pre avail 4.5 GB）未实测。
- libfotufilmcodecs.so 的 LibRaw 仍然没打补丁；本修复只覆盖 host 的 RAW 解码路径。
  若有绕过 host 直接调 `ffc_decode_raw` 的旁路（如未来加 `ffc_thumbnail`/其它调用点），需同样走回退。
- `libfotufilm_jni.so` 重建后 md5 变了（6d37…→00b0…），大小/导出符号相同；行为经上面回归覆盖。
