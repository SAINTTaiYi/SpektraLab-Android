# 1.7.8g / 932 — Digital Reference (.screen) 对齐

## 三处修正

1. **`film_screen.hpp` 的 `DensityUnmix` 换成 #356 的非线性解混。**
   旧的线性 cofactor 逆矩阵换成「等染料量 → 中性轴精确」+ damped Gauss-Newton
   （8 次迭代、`solve3` 3×3 LDL、步长折半回溯、`clampChroma` ±6），
   `band` 用 `referenceIlluminant`（`0.20 + 0.30/(1+exp((λ−535)/18))` 的 mid-mask），
   与 `DigitalReferenceReceiver.DensityUnmix` 逐行一致。
   **c200 + screen 的 film 表从 max 4.64 / mean 0.067 降到 max 0.0001 / mean 1e-6。**

2. **`tone.hpp` 的 `levels_for(stock, true, white, ev)`。**
   原来传 `white + boost`，而 `boost = ev − white + 3`，和恒为 `ev + 3`，
   `stops` 因而恒为 3 —— 每一帧都按 bake 场景的影子摆位。
   Swift 的 `retimeShift` 读的是 `white − ev`（本帧自己的高光）。
   **c200 + screen 13.71 → 9.81；cinestill800t + screen 41 → 4.79。**

3. **`host.cpp` 的 `.screen` 负片分支：`config[62]` / `8695` / `8696` 三个记录都写。**
   旧代码只把红/蓝写成 `config[62] + (shift[r] − shift[g])`，绿留在 bake 的
   `PAPER_MIDPOINT` 上，整帧被 bake 的场景定时。
   现在三条都写 `metered.shift[c]`（绝对）。
   也试过从 `cfg/<stock>/<medium>/meter.bin` 取 baseline 做 delta（`applyMeteredLevels` 的形式），
   **更差**（c200 10.11、cinestill800t 19.65）：那个 `meter.bin` 是另一场景的
   （读 −0.049 而表坐 −0.056）。绝对写留用。

## 实测（Swift `fotufilm_probe_822` vs host `fh_slots_822`，400 边，同图）

| 组合 | 修前 | 修后 |
|---|---|---|
| c200 / screen | max 16 / mean 13.71 | **max 12 / mean 9.81** |
| cinestill800t / screen | max 41 / mean 38.93 | **max 8 / mean 4.79** |
| c200 / crystal-archive | max 2 / 0.35 | 0.35（不变） |
| portra400 / endura-premier | max 4 / 0.51 | 0.51（不变） |
| vision250d / vision-2383 | max 5 / 0.58 | 0.58（不变） |
| provia100f / screen | max 2 / 0.34 | 0.34（不变） |

47 支 × screen 全量：**反转片 / instax 12 支 0.34–0.40**（provia100f 0.34、velvia50 0.35、
astia100f 0.34、agfachrome×3 0.35、kodachrome×3 0.35–0.39、ektachromee100 0.34、
infraredcolor 0.34、instaxmini 0.36、instaxwide 0.40）；
**负片 / 黑白 35 支 4.19–15.49**（最好 cinestill400d 4.19、doublex5222 4.23、
verita200d 1.42；最差 acros100 15.49、delta3200 13.32、trix400 12.83、pro160ns 12.94）。

## 诚实边界

`screen` 对负片仍有 4–15 级的整体偏暗，**没有完全对齐**。
剩余差在 `levels.shift` 的起点：Swift 的 `meterLevels` 由 bake 时的 `levels` 生成，
而 host 只能拿 `meter.bin`（另一场景）或绝对写，两者都差一点。
`c200 / screen` 的 config 表与 Swift 逐字节相同、film/paper/exposure 三表都 ≤2e-6，
所以差只可能在这三个 mid-point 槽的 starting point 上。
纸路径（`build_paper`）不走 `levels_for`，**321 组纸组合无回归**（抽查 6 个全不变）。

## 包

`/sdcard/Download/SpektraLab-1.7.8g-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **38,371,575 B**，SHA-256 `79a33406a12f6486b97fdea327e512d599d2c7b58ee6c519cc8a4bf2903ae349`
- 932 / 1.7.8g，v2+v3，证书 `ecb8a401…`（与 931 同，可覆盖安装），`zipalign -c -P 16 4` ok
- 包内 host `5a21556102213deccfe11ade28175b4e`（17,068,768 B）、`stocks.bin` `35c45f63…`、
  462 个 cfg、`assets.id` `12ebd02c2712c297`（源码变了）、`classes.dex` `6f1bbec1…`（Java 没改）
- **`build-fotu.sh` 必须带 `FOTU_ART=$HOME/spk-debug/art-822`**：不带会回落到
  `~/spk-debug/fotu/art`（旧 kernels）重编 host，包内出图差 40+（本次踩到）
