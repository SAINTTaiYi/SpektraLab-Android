# 1.7.8ci / 1012 — fotufilm 带颗粒导出：band 自适应（逐位相同，−26…−38 %）

## 症状与量化

第二个引擎（fotufilm）打开颗粒（`grain_mode=1`，Swift tile 模型）后导出时间成倍增加。
同一张 13.4 MP（4096×3277，c200 + crystal-archive）：

| 配置 | 时间（热机） |
|---|---|
| 不带颗粒槽（clump 场，`grain_mode=0`） | 14.0 s |
| 带颗粒（tile 模型） | 28.3 s（1080 行带） |

`[r4-fh]` 分段显示颗粒全部落在 develop，print 只占 0.4 s/带。颗粒本身是
Halide AOT kernel 里对 summed-area table 的采样（每像素 3 record × 层数 × 8 次查表），
没有重编工具链改不动（见文末）。

## 根因：band 的 apron 被重复 develop

`develop_bands` 把画面切成 1080 行一条带，每条带上下各多 develop 180 行
（`FH_BAND_APRON`）作为卷积的 overlap。**这 360 行是被下一条带重新 develop 的**：

- 13.4 MP、3277 行 ⇒ 4 条带 ⇒ 重复 1440 行 = 全幅的 44 %
- 28 MP、4735 行 ⇒ 5 条带 ⇒ 重复 1800 行 = 38 %

无颗粒时这段重复的工作很便宜（clump 场每行几百纳秒）；tile 颗粒每行贵十倍，
于是同样的 apron 变成了两倍的颗粒成本。

## 修法（`app/src/main/cpp/fotufilm/host.cpp`，只此一处）

`band_rows` 默认从 1080 改为按条件自适应：

```cpp
const bool tile_grain = config[FOTUFILM_CONFIG_GRAIN_MODE] == 1.0f;
if (tile_grain) {
    size_t fit = size_t(16'000'000) / size_t(width);   // 窗口 ≈ 18 MP 封顶
    if (fit < 256) fit = 256;
    if (fit > size_t(height)) fit = size_t(height);
    band_rows = int(fit);
} else {
    band_rows = std::min(1080, height);               // clump 场保持原样
}
```

- **16 MP/带的上限不是随意取的**：窗口 = 带行数 + 两侧 apron。带到 22 MP 窗口时
  （28 MP 图上 3605 行）分配与页缓存反而吃掉收益，实测 72.2 s，比 5×1080 的 48.0 s 更慢。
- **clump 场不能跟着变大**：同样的 13.4 MP，一条 3277 行的带 16.6 s，4 条 1080 行的带 14.0 s
  —— 没有昂贵工作被重复时，只有工作集在变大。
- `FH_BAND_ROWS` 仍然可以强制覆盖（`0`/空 = 自适应）。

## 实测（Adreno 825 / 一加 13，`fh_slots_pkg` + 包内 `.so`）

| 帧 | 颗粒模型 | 1080 行带 | 自适应 | 变化 |
|---|---|---|---|---|
| 13.4 MP (4096×3277) | tile | 28.3 s | **18.1 s** | −36 % |
| 13.4 MP（另一轮，更热） | tile | 55.4 s @70 C | **39.7 s** @61 C | −28 % |
| 28 MP (5919×4735) | tile | 48.0 s | **29.9 s**（2703 行 ×2） | −38 % |
| 13.4 MP | clump | 14.0 s | 14.6 s（保持 1080） | 噪声内 |
| 2048 预览 | tile | 6.7 s | 7.0 s | 噪声内 |

**像素：以上每一对都是 `max |d| = 0`、`mean = 0`（PIL 解码后逐像素 8-bit 比较），
包括 13.4 MP、28 MP、2048 预览，以及 clump 路径。** apron 的存在本来就是让 band 边界
正确的机制，减少 band 数只是少做了重复的那部分。

日志证据（包内 `.so`）：

```
tile  : process_region x1 bands of 3277 rows (apron 180)
clump : process_region x4 bands of 1080 rows (apron 180)
```

## 未解决（诚实边界）

- **颗粒采样本体没有变快**。它就是 `fh_develop_narrow`/`fotufilm_halide_android_develop`
  里的 tile 采样，改它要重编 Halide AOT kernel，而 `libHalide.so.22` 在 11-29 的清磁盘中
  被删（`~/spk-debug/perf50-S1tGnpQ7/...` 已不存在），`gen` 二进制还在但跑不起来。
- 试过 `fh_render_graincache`（自带 `fh_r5_exact_noise`，噪声生成实测只要 0.42 s/13.4 MP，
  且是融合 kernel，`fuse_s` 1.1–1.6 s/带）。**它的 print 输出不对**：放宽 `narrow` 门槛到
  生产 mask `0x802042e` 后成片是中性偏暗（mean 59 vs 103），无颗粒时也一样（所以不是颗粒
  的问题），再补一次 `run_print` 会过印（mean 19–25）。这套变体是为 mask `0x802062e` +
  `direct_print` 写的，喂 `0x802042e` 打印不出正确的纸。**不要**在没有逐位证据时把它接进
  默认路径。
- 生产 462 个 cfg 的 `feature_mask` **没有一个等于 `0x802062e`**（最多的是 `0x802042e`，
  差 `1<<9 = MTF_LUMA`），所以 `narrow` / `use_records` / `direct_print` 三条快速路径在
  现网从未生效过。给 generic 加 `mask|0x200` 会真的改变画面（mean 1.09），不能直接补。
- 温度是第一变量：同一份引擎在 44 C 与 70 C 之间差 2.5–4 倍。任何后续 A/B 必须交替跑并
  记录 `/sys/class/thermal/thermal_zone0/temp`。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8ci-arm64-v8a.apk` = `/sdcard/Download/SpektraLab-dev.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,735,237 B**，SHA-256 `93beb4f2f47790c4f68906ec34e3495bf18d792dbf758f4bef2d1c7ad674f55a`
- 1012 / 1.7.8ci，两棵树 manifest 一致
- 包内 `libfotufilmhost.so` md5 `beabd12e0fc932df4ceb30bfe3fb6e6d`（17,438,800 B）
- `classes.dex` md5 `6ceb677e0318255ea5b25225ca37e260`，**与 1011 逐字节相同**（Java 未改）
- 其余 10 个 `.so` 与 1011 相同；11 库闭合、16 KiB 对齐、67 SPIR-V
- 备份 `~/spk-debug/dev-1012.apk`（旧版 `dev-1011.apk` 保留）
- 门禁：`scripts/audit.py` 467 < 490（其余在基线）；`tools/contract-tests/run.sh` 19/19

## 未装包验证

Activity / 通知 / 相册写入都没跑（本机无 adb）。装包后判据：
带颗粒导出时日志应出现 `process_region x1 bands of <height> rows`（13.4 MP 级）
或 `x2/x3`（20 MP 以上），而 clump 路径仍是 `x4 bands of 1080 rows`。
