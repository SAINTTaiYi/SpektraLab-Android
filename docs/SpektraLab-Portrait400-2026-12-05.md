# SpektraLab Portrait 400 —「日系通透」特调胶片（1.7.8af / 957）

## 一、它是什么

不是厂商数据表的复刻，是我们自己调的一支人像负片。基底是 **Portra 400 的骨架**
（CC BY-SA 4.0，Andrea Volpato），在三个层面做了改动：

| 层面 | 改动 | 目的 |
|---|---|---|
| 曲线 | `density_curves` × **0.85**（gamma 0.604/0.548/0.632 → 0.514/0.466/0.537）| 低对比，印出来更柔 |
| 光谱 | 三层 `log_sensitivity` 平移 **−0.020 / +0.015 / +0.035**（R/G/B）| 肤色偏青、去黄 |
| 化学（fotu cfg）| `SATURATION` ×0.90、`SHADOWS` +0.12、`HIGHLIGHTS` +0.06、`GRAIN` ×0.75、`COUPLER` 3×3 ×0.65 | 淡饱和、阴影不黑、高光收敛、细颗粒、肤色不脏 |

- profile：`resources/profiles/spektralab_portrait_400.json`（Dmax 1.692/1.529/1.839）
- fotu stock：`portrait400`，12 个介质（与 Portra 400 同）
- catalog：`portrait400|Portrait 400|SpektraLab · airy portrait|0|0|0`
- 双引擎映射：`spektralab_portrait_400` ↔ `portrait400`
- **不是厂商产品**，metadata 里写明了来源与改动

## 二、实测（同一张人像，1200×1600，32.8% 肤色）

| | Portra 400 | Portrait 400 | 变化 |
|---|---|---|---|
| luma mean | 151.2 | 149.4 | −1.8 |
| **luma std（对比度）** | 87.3 | **81.1** | **−7.1 %** |
| 高光 >200 | 17.5 % | **15.3 %** | −2.2 pp |
| 死黑 <30 | 5.7 % | **4.2 %** | −1.5 pp |
| 肤色 hue | 34.67° | 34.68° | ≈ 0 |
| **肤色 sat** | 0.445 | **0.349** | **−21.6 %** |
| **肤色 lum** | 0.750 | **0.783** | **+4.4 %** |
| 肤色 RGB | 217/195/166 | **219/202/181** | B +15（偏青）|

**R−B 从 51 降到 38** —— 这就是「日系」的黄→青走向。

## 三、怎么做的（可重跑）

```bash
# 1. profile：曲线 ×0.85 + 光谱平移，重拟合 3 层 CDF（rms 0.0009）
python3 - <<'PY'   # 见 ~/spk-debug/datasheets 会话记录
PY
# 2. fotu stock
python3 ~/spk-debug/fitmore/tools/fitfilm.py \
  .../profiles/spektralab_portrait_400.json \
  ~/spk-debug/fotu-upstream/Sources/FotufilmCore/Stocks/portra400.json \
  portrait400.json portrait400 "Portrait 400" "SpektraLab · airy portrait"
# 3. 批量（7 支）
SPK_BASE_STOCKS=.../assets-before-films/stocks.bin \
SPK_BASE_CATALOG=.../assets-before-films/catalog.txt \
python3 ~/spk-debug/fitmore/tools/makebatch.py
# 4. cfg 调味
python3 ~/spk-debug/fitmore/tools/tune_portrait.py
# 5. install / dex / apk
```

## 四、交付

`/sdcard/Download/SpektraLab-1.7.8af-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **29,522,351 B**
- SHA-256 `dea95f48a9098135b46ff38975cb4146b21952954a2aa668fdf5200691d02d1e`
- versionCode **957** / versionName **1.7.8af**
- dex `bbc4e16478bcfaa212482116ad0922b6`
- assets.id：resources `f766d140850dd3d9` / fotufilm `073bee5ec8e7eda3`
- pack-core 10,552,415 B / pack-fotu 2,418,580 B
- catalog 54 / stocks.bin 54（47 原生 + 7 拟合）
- `zipalign -c -P 16 4` ok，v2+v3

## 五、门禁

- fotu 全配置 sweep **77 / 77 通过**（7 支 × 12 介质，velvia100 5 个）
- Z50 金标 `913ed9890ef57520`（mean 77.03/90.02/86.64）
- 契约 **19 / 19**
- audit：swallowed 464 < 490，其余 0
- 11 库 DT_NEEDED 全解析、67 SPIR-V
- 包内 `cfg/portrait400/` 12 个介质、stocks.bin 与 catalog 均含 portrait400

## 六、边界

- **未装包**：实机观感、卡片缩略图、121 → 122 支的胶片列表滚动、导出全部未验。
- 只有 fotu 有这支；spk 侧有 profile 和 catalog 条目，但**没有专门的参数预设**（DIR/room/grain 那组还没挂到 UI）。
- 调味的数值是按一张样片定的，不同肤色/光线下可能需要二次微调。
- `channel_density` 沿用 Portra 400（负片印相纸用得到），没有重新设计。
