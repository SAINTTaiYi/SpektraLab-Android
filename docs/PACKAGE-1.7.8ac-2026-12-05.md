# 1.7.8ac / 954 — fotufilm 拟合扩充 6 支胶片（2026-12-05）

## 一、交付

| 项 | 值 |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8ac-arm64-v8a.apk` = `/sdcard/Download/SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk` |
| 大小 / SHA-256 | 29,510,063 B / `41610d6b5d669328f08410085fa67fac1ea7a36769c2a9a294d457fe7ba69527` |
| 版本 | 954 / 1.7.8ac（两棵树 manifest 同步） |
| dex | `cb4d27094d4f712f5e560f4aa33aac5b`（1,687,116 B） |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 953） |
| fotu assets | `pack-fotu.lz` 2,408,498 B / 3020 文件；`stocks.bin` 53 支；`catalog.txt` 53 行；`assets.id` `092eab911a0740c4` |
| 上一版 953 | 29,448,623 B（本版 +61,440 B） |

新增 6 支：`portra160`、`portra800`、`superia100`、`tmax400`、`delta100`、`velvia100`。

## 二、做法

1. **数据转换**（`spk-debug/fitmore/tools/fitfilm.py`）：读 SpektraLab profile 的
   `log_sensitivity` / `channel_density` / `base_density` / 256 点 `density_curves`，
   写成 fotufilm 的 `spectral.kind=separatedBase` + `curves[].sampled`。
   - 灵敏度尺度：`linear = 10^(log_sens - 2.74)`（20 支两边都有的胶片实测的同一常数，
     2.70–2.81；全体同乘一常数，在测光里相消，保留的是层间比例）。
   - 反转片：spk 存的是正像染料密度（随曝光下降），fotu 存显影银（随曝光上升）并做
     `developComplement`。翻过来铺到模板的密度区间，再整体移轴 +0.20 档；在
     Velvia 50 / Provia 100F 上残差 0.02–0.04 D（形状是同一条曲线，只差锚点）。
2. **骨架**（`mkassets.py`）：每个介质克隆同族模板的 `cfg/<tpl>/<medium>/`，只改
   `CURVES` 0..17、`CURVE_SECONDARY` 8764..8778（置无）、`SAMPLED_CURVES`
   8804 + 3073·L；其余（化学、tone grid、放大机、相纸槽）留模板。实测同一相纸下
   **tone grid / coupler warp 在不同胶片之间逐字节相同**，把曲线槽换对之后，
   模板骨架与真骨架的差只有 mean 0.076/255。
3. **stocks.bin**：追加 STK7 记录（与 config 用同一组曲线与 sampled 点）。
4. **目录与 UI**：`catalog.txt` 按 id 排序插入；`DIRECT_READ` 加 `velvia100`；
   `FOTU_TWIN` 加 6 对（与第一引擎同名胶片合并成一张卡，避免两张卡同名）。
5. 每支一个 `seed`（crc32(id)），颗粒图案不共享。

## 三、验证

- **同片自拟合**（两边目录都有的胶片，同一 host、同一骨架、同图）：
  彩色图 mean|d|/255：portra400 **4.08**、superia200 **4.41**、tmax100 **3.38**、
  velvia50 **6.70**；真实照片：2.13 / 3.59 / 4.86 / 6.09。
  这是两套测量之间的差，不是拟合器的偏置；双引擎同片的既有基准是 ΔE00 p50 8.45。
- **骨架移植**：把 portra400 的曲线槽写进 gold200 的骨架，再渲 portra400，
  与 portra400 真骨架相差 mean **0.076**/255（p95 1）——证明曲线槽之外没有残余依赖。
- **全介质**：6 支 × 各自介质（portra/superia/tmax/delta 各 12、velvia 5）共 **65/65**
  用 **APK 里解出来的 pack** 渲 `fh_process` 全 rc=0。
- 门禁：audit 9 条全绿（swallowed 464<490）、契约 19/19、11 库闭合、67 SPIR-V、
  `zipalign -c -P 16 4` ok、签名证书同 953。

## 四、边界（如实）

- **化学与颗粒**（coupler/halation/扩散/MTF/晶体分布）沿用同族模板：这些量 spk profile
  里没有。实测借错骨架时在色卡上是 mean 2.2/255，真实照片更低；不是零。
- **没有逐 (stock, medium) 的 Ultra HDR 肩部表**：新片导出 HDR 时走解析式回落，
  与 47 支的实测表不是同一条曲线。
- **没有片边印字**：新 id 不在生成自官方档案的 `edge_printing.hpp` 里，宁可不画，
  不编造。（片边孔、格线、日期仍正常。）
- 未装真机：Activity、相册、卡片、片边 UI 都未在设备上点过。
