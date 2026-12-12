# SpektraLab 1.7.8f / 931 — 第二引擎接到上游 schema v4（2026-12-02）

## 接的是什么

上游 `DhaliwalX/fotufilm-engine` 从 **`b9049f3e`（2026-11-10）** 走到 **`af32f957`（2026-12-01）**：

- `#343` / `#352`：21 支彩负 + Velvia 50 升级到 **schemaVersion 4** —— DIR coupler 从
  「gamma 0.44–0.55 的 Hill 形式」换成 **QDI（Michaelis–Menten）化学模型**：每层
  `couplerReleaseKappa`（约 0.20）、`couplerGeometry`（层深 14/8/3 µm、层间透过率、
  `receiverSusceptibility`、`selfRetention`）、donor 第四层的 `releaseKappa` / 二级曲线 /
  `receiver`。
- `#355`（2026-11-13）：负片→正片色彩科学，重校准 `vision250d` / `vision500t` /
  `cinestill800t` / `aerocolor2460`。
- `#353` / `#354` / `#356` / `#358`：扫描负片的卷平衡、LAD 白点、非线性 C-41 解混、
  扫描光源——走 `.negative` 那条路，不改印刷路径。
- 胶片档案本身（curves / sensitivity / dye / minimumDensity）**与 v4 JSON 逐项相同**：
  48 支的 `curves` 数值抽查（c200 三层 dMin/gamma/toe/toeWidth/shoulder/shoulderWidth）
  一位不差，所以 `stocks.bin`（STK7）不需要重建。

**没有新增胶片**：fotufilm 仍是 47 支（catalogue 与本机 `catalog.txt` 逐项一致）。

## 构建链怎么改的

`SAINTTaiYi/fotufilm-android-probe` 的 `android-engine.yml`：

1. `FOTUFILM_REF`：`b9049f3e` → `af32f957`。七个 Swift 侧补丁全部照旧套上
   （`apply_spectral_cli` / `apply_probe2` / `apply_config_probe` /
   `apply_spectral_probe` / `apply_swift_physics_dump` / `apply_bake_hook` /
   `apply_lean_codecs`）。
2. **链接修复**：v4 给两个 shim 都加了 `fotufilm_halide_set_extra_donor_lut`，
   Linux 侧的九个重命名列表扩到十个，否则 `ld.lld: duplicate symbol`。
3. `tables` job 现在跑 **47 × 12 = 564 个 (stock, medium)**，并且每个
   (stock, medium) 的 `physio-675x900.txt` 写进它自己的目录（`FOTUFILM_BAKE_DIR`
   跟着调用走），不再互相覆盖。

产物：`BUILD-INFO` 的 `fotufilm ref: af32f957…`，`halide pin: 58868f0c…`，
`built: 2026-12-02T06:01:19Z`。

## 配置布局：纯追加

`FotufilmConfigLayout.h`：`FOTUFILM_FRAME_CONFIGURATION_COUNT` **18,281 → 18,532**。

新字段全部从 18,281 起追加，**0..18,280 的偏移一个没动**：
`COUPLER_MODEL`（0 旧 / 1 QDI）、`COUPLER_EFFECTIVE_SCALE`、`COUPLER_ROW_NORM`、
`COUPLER_RELEASE_KAPPA`、`DONOR_RELEASE_KAPPA`、`DONOR_CURVE_SECONDARY`、
`DONOR_EXTRA_CURVE` / `RELEASE` / `GAMMA`、`DONOR_RECEIVER`、`DONOR_COUNT`、
`DONOR_EXTRA_LUT_ID`、`COUPLER_CROSS_POINTWISE_SHARE`、`SCAN_FLARE`、`SCAN_BALANCE`。

c200 + crystal-archive 的 v4 config 有 438 个值变了（12 段）：coupler 矩阵
（21..29，0.4006 → 0.2561）、grain sigma（30..32）、MTF/grain（42..55）、
coupler warp（66..449，0.0225 → 0）、grain sigma layer（8704..8709）、
print MTF（8710，0.365 → 0.151）等。

## 资产

- `assets/fotufilm/cfg/`：**564 个 (stock, medium)**，每个
  `config.f32`（18,532 floats）+ `meta.txt`（v4 的 `feature_mask` / `seed`）+
  `physio-675x900.txt`（v4 的毫米值）。
- `assets.id` 由 `build-apk.sh` 重算：**`502ff77327012e14`**；
  `build.id`：**`f07b4e8a316c9c2a`**。

## 验证

- `libfotufilmhost.so` 用新 artifact 重编（`FOTU_ART=~/spk-debug/art-v4`）：
  **17,431,024 B**，md5 `c32557a2f2a07454f208d13e1929c836`。
- **47 支 smoke 全过**：`fh_slots_v4` 对 `stocks_run.txt` 的每一支跑
  `paper_ektacolor_edge.bin` + `--screen`，`process_tile -> 0`，FAIL=0。
- 抽样均值正常：c200 `141/123/153`、provia100f `120/122/125`、
  acros100 `144/144/144`（灰度）。
- 同一张图、同一 config 的两次运行逐字节相同（`E.ppm` == `F.ppm`）。
- `tools/contract-tests/run.sh`：19 passed / 0 failed。
- `scripts/audit.py`：唯一 FAIL 是既有的 `Library.java:709`（wall clock），
  `swallowed exception` 460 < 490。
- 包：`aapt` 931 / 1.7.8f；`apksigner` v2+v3（证书 `ecb8a401…` 不变，可覆盖安装）；
  `zipalign -c -P 16 4` ok；`check-libs` 10 库闭合；67 SPIR-V。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8f-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **40,543,872 B**，SHA-256 **`9ac4492d86bc593a0de593ebcc84e34e7673336fb59e212dc129c0a930527ad4`**
- 10 个 .so 与 930 相比：`libfotufilmhost.so` 换新（17,431,024），
  `libfotufilmcodecs.so` 从 v4 artifact 重新 stage（strip 后 2,950,512），
  其余不变；`classes.dex` 未变（Java 一行没改）。

## 遗留（下一步）

1. **`coupler_gamma.txt` / `donor.txt` 还是旧模型**：App 里拖「层间抑制 / DIR reach」
   会走 host 的 `coupler_warp`，它用 Hill 形式的 gamma（0.44–0.55）；v4 的 kernel
   用 `kappa ≈ 0.20` + gamma 1.0。默认路径不受影响（warp 表来自 bake），
   但拖滑杆时需要把 host 的 `inhibitor_release` 换成 `r(a; kappa, gamma)` 并从
   config[18291..] 读 kappa。
2. **`physio-192x128.txt` 和 `meter.bin` 仍是旧 bake**（7.4 mm 片），
   只影响 192×128 卡片与显式 `FH_METER` 路径。
3. **没有做像素级 Swift 对比**：本机 `fotufilm_probe`（Swift 引擎）对 JPEG 和 NEF
   都报 `image_open: Could not open the RAW file`，需要在 CI 或 mac 上跑一次
   434 组合的参考对照。
