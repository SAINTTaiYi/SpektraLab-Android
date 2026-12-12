# PACKAGE 1.7.8ae / 956 — Velvia 100 特性曲线按 AF3-207U 重制

日期 2026-12-05

## 一、改了什么

唯一的数据改动：`app/src/main/assets/resources/profiles/fujifilm_velvia_100.json`
的 `density_curves` / `density_curves_model` / `density_curves_layers`。

| | 旧（spektrafilm 0.3.2） | 新（AF3-207U p.23 右栏矢量路径） |
|---|---|---|
| 净 Dmax R/G/B | 2.731 / 3.573 / 2.859 | 3.694 / 3.565 / 3.260 |
| gamma（3 层 CDF 均值） | 1.30 | 1.87 |
| 50% 密度点 R/G/B | −0.549 / −0.668 / −0.503 | −0.548 / −0.667 / −0.502 |

- 曲线来源：FUJIFILM PROFESSIONAL DATA GUIDE **AF3-207U** p.23 右栏
  （FUJICHROME Velvia 100 Professional [RVP100]，Status A，
  density 1.0 above minimum density）。
- datasheet 的 logH 零点与 profile 的 logE 差 0.65–0.81 档，所以**逐通道对齐
  50% 密度点**（+0.813 / +0.653 / +0.800 logH），只改形状不改位置。
- 3 层 CDF 拟合 rms 0.0034 / 0.0016 / 0.0026 D。
- `channel_density` 仍是 null（AF3 的染料密度图没有并入，见遗留）。

## 二、构建链

```
SPK_BASE_STOCKS=~/spk-debug/fitmore/assets-before-films/stocks.bin \
SPK_BASE_CATALOG=~/spk-debug/fitmore/assets-before-films/catalog.txt \
python3 ~/spk-debug/fitmore/tools/makebatch.py
# 只调 install_batch.install_assets()（patch_java/bump 的 assert 是 953→954 的）
python3 -c "import sys;sys.path.insert(0,'~/spk-debug/fitmore/tools');import install_batch;install_batch.install_assets()"
# 版本手动 bump 955/1.7.8ad -> 956/1.7.8ae（两棵树）
bash ~/SpektraLab-apk/build-apk.sh
```

- 只有 `velvia100` 的 5 个 cfg 变了（`cineon-log` / `ilfochrome-clm-1k` /
  `ilfochrome-cps-1k` / `negative` / `screen`）；其余 60 个 config **逐字节相同**。
- Java 一行未改，`classes.dex` 仍是 `668f350996bfd482fd2da9e4659e8c2b`。

## 三、交付

- `/sdcard/Download/SpektraLab-1.7.8ae-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
- **29,542,831 B**，SHA-256
  `c990dc9b7a4aaca3d3f2c05237b4cead3bfe142ee968b0b606682f49305ee5b2`
- versionCode **956** / versionName **1.7.8ae**，证书 `ecb8a401…`（可覆盖 954/955）
- `assets.id`：resources `19ff2e3dc73306b5`、fotufilm `3dbaa933682b239d`
- pack-core 10,582,326 B / pack-fotu 2,412,166 B
- `zipalign -c -P 16 4` ok；v2+v3；11 库 DT_NEEDED 全解析；67 SPIR-V

## 四、门禁

- Z50 金标 `913ed9890ef57520`（mean 77.03 / 90.02 / 86.64）
- fotu 全配置 sweep **65 / 65 通过**（6 支胶片 × 12 介质，velvia100 5 个）
- 契约 **19 / 19**
- audit：swallowed **464 < 490**，其余 9 条 0
- 包内 dex / .so / profile 一致

## 五、画面变化（未装包）

同图同参数（fotu `velvia100` + `screen`）：

| | 旧 | 新 |
|---|---|---|
| chart.jpg luma mean / std | 121.4 / 50.0 | 138.7 / 55.7 |
| B01.jpg luma mean / std | 109.3 / 73.6 | 125.7 / 84.0 |

对比度 +11–14%（这正是 gamma 1.30→1.87 的目的）；亮度 +16 是「旧曲线在中低曝光
压得过狠」被纠正后的结果，不是错误。spk 侧（用 `density_curves_model`）mean
0.4531 → 0.4540，几乎不变。

## 六、边界

- 未装包：实机观感、`velvia100` 的卡片/相册/导出全部未验。
- 光谱没改：Velvia 100 的 R/B 层与 datasheet 仍差 13–14nm（残差 0.39），
  `channel_density` 仍为 null。
- Superia 100 / Portra 800 / Delta 100 的问题见
  `/sdcard/Download/fotu-datasheet-check.md`。
