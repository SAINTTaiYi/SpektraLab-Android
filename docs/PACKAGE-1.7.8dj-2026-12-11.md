# SpektraLab 1.7.8dj / 1039 — 02 胶卷档案库（Film Roll Archive）

## 交付

- APK：`/sdcard/Download/SpektraLab-1.7.8dj-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 大小 **30,821,331 B**，SHA-256 **`8fb3a8b7fa212554876393b639f6785c160229f9c0ad9536982eb4e13c7b532b`**
- `classes.dex` **2,186,940 B**，md5 **`927650cd4b0f142a0709fc9a4ff92da3`**（包内与 `app/build/dex` 一致）
- 11 个 `.so` 与 1038 逐字节相同（本次一行 C/C++ 未改）
- 1039 / 1.7.8dj，v1+v2+v3，证书 `ecb8a401…`（可覆盖 1038）
- `aapt dump badging`：`versionCode='1039' versionName='1.7.8dj'`，minSdk 24，target 36

## 作用域（只动 02）

新增 `app/src/main/java/app/spektralab/FilmArchive.java`（约 1,500 行，自包含）：

- 02 胶卷档案库页（吸顶栏 / 类型 Tab + 2 dp 指示条 / 品牌芯片 / 遥测 / 网格·列表双视图 / 奇数卷 `ARCHIVE INDEX` 印章格 / 空态）
- 单卷档案页（胶卷盒参数头 + 3 列 3:4 瑞士印样 + 选择态 + 吸底操作栏）
- 三级水平推入（相册 → 档案库 → 单卷），下层 −28% + α 0.38

`Library.java` 只改接入点：

1. 字段 `archive`；`rebuildAll`/`home()`/`back()` 生命周期
2. `02 按胶卷分类` 右侧 `N 卷 · 全部 ↗`（可点）+ 横向条末尾 `全部 N 卷 ↗ / 进入胶卷档案库` 入口卡
3. 单卷卡点击 → 水平推入该卷（`← 相册`）
4. `setExports` 时若档案库开着则重分组
5. `buildRolls()`（exports 优先、否则 edits；`R-01` = 最新；ISO/类型/品牌解析）

**未改动**：01 最近编辑、03 创意工坊、设置页、导出面板、更新弹窗、开屏、暗房、观片台。

## 视觉

沿用 `Archive` 现有令牌（浅 #FAFAF8 / #0038A8、暗 #0A0A0B / #FF6A00），不搬原型里的另一套纸色；0 dp 直角、零阴影、1 dp 发丝线、IBM Plex Mono（`tnum`）。

## 验证

- 离屏真控件渲染（`app_process` + 包内真字体/真 i18n，1277×2769 = 393 dp；1040×2255 = 320 dp）：
  网格 / 列表 / 黑白筛选 / 单卷 / 选中帧 / 长片名 / 浅色 / 暗色 / 英文，全部无重叠、无落单半行
- 遥测实测 `10 卷 · 247 EXP`（与原型数据集对齐）
- 英文覆盖：新增 18 条 en + 7 条 phrases；截图核对无中文残留
- `python3 scripts/audit.py`：swallowed 474 < 490，其余全 0
- `tools/contract-tests/run.sh`：19 passed / 0 failed
- 包内 `check-libs` 11 库闭合、67 SPIR-V、zipalign ok

## 未验 / 边界

- 未装真机：推入/返回 300 ms 观感、惯性滚动、返回键链路、状态栏、升级覆盖安装
- 02 的条目来自现有的「导出优先、否则最近编辑」分组；详情里的「进入暗房」对成品条目会打开那张成品（现有数据没有更强的源帧映射）
- 英文长词（Slide film）在 320 dp 会超出，Tab 条是横向可滑的（自定义 Rail），未做自动滚入
