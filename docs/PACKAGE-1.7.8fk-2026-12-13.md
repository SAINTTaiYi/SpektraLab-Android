# 1.7.8fk / 1092 — 画框模板恢复、拍摄锐化/降噪接通、motion-photo 探针不再虚报

在 1.7.8fj 的日志里抓到的三个真 bug（SL-261213-D662 的同一次启动）：

```
12:08:43.951 frame | index unreadable: …/pack-core/frames/index.txt: open failed: ENOENT
12:08:46.641 deconv | set failed: UnsatisfiedLinkError: …nativeSetCaptureSharpen(float,float,float)
12:08:46.642 denoise | set failed: UnsatisfiedLinkError: …nativeSetDenoise(float,float)
12:08:41.794 motion-photo | column: IllegalArgumentException: Invalid column is_motion_photo
```

## 1. 画框模板：`index.txt` 丢了，资源本身没坏

`FrameTemplate.all()` 只从 `pack-core/frames/index.txt` 建列表，没有内置兜底 ⇒ 文件缺失时
**列表永远为空，整个功能不可用**，且每次启动写一行 `index unreadable`。

- `app/src/main/assets/frames/` 里只有 5 套 `{under,over}.png` + `text.txt`，**没有 `index.txt`**
  （`pack-core.lz` 里 `index.txt` 出现 0 次）。10 个 PNG 与 `dev-before-940.apk` **逐字节相同** ⇒
  不是量化把 alpha 洗坏了，就是这一个文件被删了。
- 从 `~/spk-debug/dev-before-940.apk`（1.7.8p 时代，assets 还是逐文件）取回原始内容，**逐字节写回**：

```
# id|name|canvasW|canvasH|winX|winY|winW|winH
gallery|画廊白卡|1301|2000|11|84|1270|1867
film35|35mm 胶片|2000|1823|25|222|1972|1285
instant|一次成像卡|1936|1087|125|19|1696|1042
darkroom|暗房漏光|1434|2000|193|5|1241|1995
editorial|编辑海报|1080|1920|0|0|1080|950
```

- **不是编造**：窗口矩形与从 `over.png` 的 alpha 独立量出来的边界吻合（film35 量得
  (32,238,1940,1258) vs 原值 (25,222,1972,1285)；gallery 量得 (20,98,1248,1840) vs (11,84,1270,1867)）。
- 按 `FrameTemplate.compose` 的同一算法（under → cover-crop 到窗口 → over）用 PIL 合成，
  `film35` 出来是带齿孔与 "FILM" 的 35mm 片条、`instant` 是宝丽来白框圆角窗、`gallery` 是白卡细边 + 顶部 "01"。
  样张 `/sdcard/Download/frames-dbg/{gallery,film35,instant}-card.png`。
- 包内 `pack-core.id` 由 `7a3589965622cb24` 变为 **`390dafc420f896ec`** ⇒ 升级后 `AssetPack`
  会重解一次，`pack-core/frames/index.txt` 落盘。

## 2. 拍摄锐化 / 降噪：JNI 从未实现，现在接上

`SpektraLabEngine.setCaptureSharpen()` / `setDenoise()` 是 `native` 声明，
`app/src/main/cpp/` 与引擎 `.so` 的导出符号里**都没有实现**（`nm -D` 找不到）⇒
每次导入都抛 `UnsatisfiedLinkError` 被 catch，两个滑杆从下发到解码都是空操作。

引擎里的 `CaptureSharpenParams` / `DenoiseParams` 早就是 `RawDecodeCache::decode` 的参数，
只是没人传。改 `spektralab_raw_jni.cpp`：

- 文件级 `g_capture_sharpen` / `g_denoise`（`strength 0` = 结构性旁路 = 默认，因此不碰它们的机器
  解码结果与之前**逐字节相同**）。
- 新增两个 JNI；**参数一变就 `g_raw_cache.clear()`** —— 缓存键是 path/mtime/decode 上限，
  这两个阶段不在键里，不清会让「解码后再拖锐化」拿回旧像素。
- 两处解码调用（`open_raw_impl` / `nativeOpenRawRows`）传
  `cs.strength > 0 ? &cs : nullptr, dn.strength > 0 ? &dn : nullptr`。

验证：
- `nm -D` 包内 `libspektrafilm_engine.so` 有
  `Java_..._nativeSetCaptureSharpen` / `..._nativeSetDenoise`。
- `app_process` 探针（`~/spk-debug/tmp/d662/preprobe/`）加载**新 .so** 后反射调
  `setCaptureSharpen(1,0,0.35)` / `setDenoise(1,0.6)` / 复位为 0：
  `setCaptureSharpen ok` / `setDenoise ok` / `reset ok` —— 不再有 `UnsatisfiedLinkError`。

## 3. `motion-photo` 那行：结论，不是异常

`is_motion_photo` 是**故意按名字问**的（公开 SDK 不导出该列），provider 不认识就抛
`IllegalArgumentException` —— 那正是这条探针要测的答案（这台 ROM 不维护该列）。
原来把异常原文写进日志，读起来像 bug。现在：

```
motion-photo | column: this ROM does not maintain is_motion_photo (expected; the LIVE badge uses XMP)
```

且**每进程只说一次**（`motionColumnSaid`），写入路径同理。LIVE 徽标本来就靠 XMP 探测。

## 4. 验证

- **Z50 金标 `913ed9890ef57520` 通过**（mean 77.03 / 90.02 / 86.64）——
  新引擎只多了两个 JNI 符号，计算路径未动。
- `audit.py` 9 条全绿，swallowed **489 < 490**；`tools/contract-tests/run.sh` **19 passed, 0 failed**。
- `check-libs`: **12 libraries, every DT_NEEDED resolves**；67 SPIR-V。
- 包内 `classes.dex` = `app/build/dex/classes.dex`（`4803d7d5…`）；
  包内 `libspektrafilm_engine.so` = `app/build/apk/lib/arm64-v8a/`（`8b3a5744…`，3,038,600 B）。

## 5. 包

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8fk-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | **31,001,697 B**（fj 30,997,601 + 4,096） |
| SHA-256 | `6870f2444a9ad389e0baaeb1e7b4901f7b2e4388bc06132fe5028aee9f57e5f1` |
| MD5 | `f34677ea9963bd45e44898c870c6f52c` |
| versionCode / Name | **1092 / 1.7.8fk**（`getPackageArchiveInfo` 实测） |
| classes.dex | 2,357,612 B, md5 `4803d7d524643a9c8debc9c87b77ae5a` |
| engine | `8b3a574489e24376a09811086dfa382a`（3,038,600 B；fj 是 `3f7053a1…`） |
| pack-core.id | `390dafc420f896ec`（fj 是 `7a3589965622cb24`） |
| 备份 | `~/spk-debug/dev-1092.apk` |
| 旧包 | `SpektraLab-1.7.8fj-arm64-v8a.apk` 已删 |

**未装真机**。判据：
1. 导出面板出现 5 个画框模板（不再空），选中后成片带对应卡片；
2. 导入 RAW 时日志不再有 `deconv | set failed` / `denoise | set failed`，
   `decoder_name` 在锐化/降噪 > 0 时带 `· deconv sigma …` / `· denoise …`；
3. 启动日志里 `motion-photo` 只出现一次 `this ROM does not maintain …`。
