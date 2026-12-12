# 1.7.8ad / 955 — 日期水印修复（spk + fotufilm）

## 一、结论先说

用户报「时间水印不起效」，两个引擎各有一组真实原因，全部已在本版修掉：

| 引擎 | 现象 | 根因 |
|---|---|---|
| spk | 小画布（live 预览 800 / 小图导出）日期完全不出现 | `rasterise()` 的「小于 5 mm 的印记在 <900 px 画布上丢弃」把**日期组**也丢了；日期是用户内容，不该走这条制造商边缘印记的规则 |
| spk | 选「片边」时日期画在画面里 | 135 / 135_half 的 rebate 分支把 `t_c` 夹在片门内。**这是有意保留的**：135 的干净胶片只有片门与齿孔之间那一窄条，外移会压到齿孔（透明）或 DX 码（已印），实测反而看不见。120 的片边日期仍在真实片边里 |
| fotu | fotufilm 帧不开片边 → 日期无任何反应 | App 只在 `rebateDraw` 里发 `rdate`；host 没有「只画日期」的路径 |
| fotu | 有印刷画框（Super 35 / 16mm / Super 8 / 4x5 / Instax）时日期也消失 | `pf:film` 会把 `g_rebate` 置 1，而 rebate 又被 `pf_draws_film()` 跳过；判断「有没有片边」用错了变量 |
| fotu | 「日期亮度」滑杆完全无效 | host 没有 `rev:` 槽，`DateImprintParams.exposure_ev` 恒 3.5（比第一引擎暗两挡） |
| fotu | 恢复的 look 上日期开着却什么都不发 | 槽里用的是裸 `dateText` 字段（恢复后是 null），不是 `imprintDate()` |
| 两端 | 自己改的日期文字切一张图 / 重启就没了，还会串到下一张 | `dateText` 根本不在 `Look` 里（只有 Activity 字段），`ddate` 未持久化 |

## 二、改了什么

### App（两棵树同一份 `MainActivity.java`）
- `Look` 增加 `dateText`，序列化键 **`ddate`**（`dtext` 已是拍摄数据）；`saveLookIntoFrames` / `applyLook` / `reset*` 同步。旧 look 无 `ddate` → null → `imprintDate()`，与旧行为一致。
- fotu 的日期槽从 `rebateDraw` 里移出，统一由 `appendDateSlots(b)` 在两条边框分支之后发送；**`withRebate=false` 的货架卡片不发**。
- `appendDateSlots` 用 `imprintDate()`（用户文字 → 该帧 EXIF → 今天），不再用可能为 null 的 `dateText`。
- 新增 **`rev:`**（日期亮度）槽，两个引擎终于用同一个 `dateEv`。

### 第一引擎（`engine/src/pipeline/overscan.cpp`）
- `Group` 增加 `is_date`，日期组置位；`rasterise` 的 5 mm/900 px 小印记门槛与 `Op::Text` 的 <900 skip 都对日期组豁免。日期在 live 800（canvas 836）和小图导出里都会画。
- 新增 `SPK_DATE_TRACE=1` 诊断（组数 / bbox / 失败原因），便于下次先看证据。

### 第二引擎（`app/src/main/cpp/fotufilm/`）
- `rebate.{cpp,hpp}`：同样的 `is_date` 豁免；新增 `masks_date_only()`（`masks()` 要求 valid layout，裸帧日期是唯一合法的 invalid 情况）。
- `host.cpp`：
  - **date-only 路径**：`rdate` 且没有片边（或印刷画框自己画胶片边）时，用单位布局（canvas = frame，A=I，无齿孔/雾/漏光）走一遍 canvas pass + 日期 mask，再正常显影。不是把日期直接写进位图（那样绕过化学链，且会污染 scene 缓存）。
  - `strip_canvas = g_rebate && !pf_draws_film()`；`pf:film` 在 PF 画幅上不再把日期一起关掉。
  - `ctx.di.exposure_ev = g_rebate_date_ev`，新增 `--rdateev` / `rev:`；strip 缓存键加入 EV。
  - `FOTU_DATE_TRACE=1` 打印 rebate/date_only/strip 判定。

### 135「片边」为什么不动
实测把 135 的 rebate 日期移到片门外的上下边距（31.9 mm 处）后，bbox 与齿孔重叠：孔是透明的（曝光加不上去），DX 码是已印的暗条，日期只剩 400–800 个像素可见（max Δ 10–27）；原位置（片门前沿、旋转 90°）在 2048 下 13 个 LCD 段全部可见。所以保留原位置，只修「该画没画」。

## 三、验证（全部用探针，逐像素）

- **spk 日期**（`one_dump`，参数 = app 的 99 键 + 覆盖）：
  - 512×341 画面内：bbox 338,258 118×36，哈希变化。
  - 600×400 + 135 片边：修复前 `rasterise failed`（0 像素），修复后 bbox 24,269 18×44。
  - 800×533 + 135 片边（live 档）：bbox 32,360 22×56。
  - 2048×1365 + 135 片边：bbox 92,1683 43×135（片门内前沿，同修复前）。
  - 620×500 + 120_6x7 片边：bbox 564,518 27×13（真实片边，未动）。
- **Z50 金标**：`913ed9890ef57520`，mean 77.03/90.02/86.64（native 与**包内** `.so` 各跑一次，均通过）。
- **fotu 日期**（`fh_slots_cur`，包内 host）：
  - 2048 无边框 + 日期：26,732 px 变化，max 123（新 date-only）。
  - 2048 `pf:film;pfg:super35` + 日期：26,732 px，max 123（新）。
  - 600 + 135 片边 + 日期：799 px，max 11（低分辨率笔画细，2048 下清晰）。
  - 无日期对照：0 px。
- **65/65** 组 (stock, medium) 用**包内** host + 资产全 rc=0。
- 审计 464<490、契约 19/19、11 库 DT_NEEDED 全解析、67 SPIR-V、zipalign -P 16、v2+v3 同证书。

## 四、包

- `/sdcard/Download/SpektraLab-1.7.8ad-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **29,514,159 B**，SHA-256 `72ddde78bfcd5e326adb448534f1bd6e375903a9c03e1aa58d89de5c7e5f8315`
- versionCode **955** / versionName **1.7.8ad**；证书 `ecb8a401…`（可覆盖 954）
- dex `668f350996bfd482fd2da9e4659e8c2b`（1,687,484 B）
- engine（包内）`d2235f8614e3f174985358503098fe7c`；fotu host（包内）`1f1283173efc0e67632675fe1a530993`
- fotufilm `assets.id` `2a3900381be6f15e`、`build.id` `3b4a07545ad481a9`；pack-core 10,553,736 B / pack-fotu 2,410,934 B；catalog 53、stocks 53

## 五、边界

- **未装真机**：Activity 的日期面板、live 拖动、画框路径、相册写入都要实机点一次。
- live 800 的日期是细笔画（max Δ≈11），2048 才清晰；这是分辨率，不是逻辑。
- 135 的「片边」日期在片门前沿（旋转 90°），不在齿孔区——原因见上。
- fotu 的 date-only 会为帧做一次同尺寸 canvas 拷贝（>8 MP 且流式时走带内，无整幅拷贝）。
