# 1.7.8h / 933 — 上游 96 支 product profiles 搬入

## 做了什么

从上游 `JamesQiu2005/SpektraLab` 的 commit `7c3196a7`（2026-12-01，2.5.0 预览）的
`engine/resources_product/profiles/` 搬入 **96 支**胶片 profile（102 个文件里跳过 6 个
本仓库已有的：`kodak_tri_x_400`、`kodak_tmax_100`、`fujifilm_neopan_acros_100_ii`、
`ilford_hp5_plus_400`、`ilford_multigrade_iv_rc`、`cinestill_800t`）。

- `assets/resources/profiles/` 34 → **130** 个 JSON。
- `stock_catalog.json` 的 `films` 25 → **121 支**（92 负片 + 29 反转），与上游 2.5.0
  的 "the film browser at 121 films" 一致。
- `neutral_print_filters.json` 合并上游 `neutral_print_filters_colour.json`，新增
  **608 条**（新片 × 8 张彩纸 × TH-KG3），已有条目一条不覆盖。
- `product-neutral-print-filters.json` 合并上游 `neutral_print_filters.json`，新增
  **14 条**黑白（Multigrade，`[0,0,68]`），覆盖 18 支银盐片。
- `Product-profiles-NOTICE.md` 加一节署名（上游 GPL-3.0-or-later，从厂商 datasheet
  经 spektrafilm factory 9428440 拟合）。

**没有改一行引擎代码**：`libspektrafilm_engine.so` 仍是 `2398c3b6…`（与 932 相同），
`classes.dex` 仍是 `6f1bbec1…`（Java 没改）。这些是纯数据。

## 验证

- **121 支 × `one_render` 512×384：0 失败**（`fujifilm_velvia_50`、`ilford_delta_100`、
  `kodak_velvia` 系列、`kodak_ektachrome_*`、`kodak_vision/vision2` 全过）。
- **Z50 金标 `913ed9890ef57520` 通过**，mean 77.03/90.02/86.64 —— 新增片不影响已有 25 支。
- 上游 4 个纯别名（`kodak_elite_chrome_200` / `kodak_high_definition_200` /
  `kodak_royal_supra_200` / `kodak_elite_chrome_extra_color_100`）由 `derived_from`
  指向实片，引擎的别名加载器直接支持（`profile.cpp` 的 `load_profile`）。
- 每支的 `target_print` 全部落在本仓库 9 张相纸里（15 crystal-archive / 19 kodak_2383 /
  14 multigrade / 21 endura / 27 反转片无相纸）。

## 包

`/sdcard/Download/SpektraLab-1.7.8h-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **41,870,624 B**（比 932 大 3.5 MB），SHA-256
  `c8828a3d61b94194ea7294b54cd5d8750762f81246f2fc22f64ed9981157f12f`
- 933 / 1.7.8h，v2+v3，证书 `ecb8a401…`（可覆盖），`zipalign -c -P 16 4` ok
- 包内：130 个 profile、`catalog 121`、`filters 768`、`assets.id` `3a09e78cb39937df`、
  dex `6f1bbec1`、engine `2398c3b6`

## 未验

- 未装包：UI 列表的 121 行滚动/分组、每支的卡片缩略图、滤镜在真机上的观感。
- 新黑白 14 支只在 `[0,0,68]` 的 Multigrade 滤镜下 smoke 过，没有逐张看片。
- 上游 2.x 的 profile 带 `metadata`（几十 KB/个），引擎忽略；不占运行内存。
- 96 支的 `use: cine` 只有 `kodak_double_x_5222` 一支，UI 的分组是否按 `use` 区分未验。
