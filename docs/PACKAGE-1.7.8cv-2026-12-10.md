# SpektraLab 1.7.8cv / 1025 — 版本更新弹窗重写（固定头 / 滚动中段 / 固定下载）

## 一、交付

- `/sdcard/Download/SpektraLab-1.7.8cv-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,780,293 B**，SHA-256 **`80e89bf61bbd3949887c10c45d126c590c51155aff240d7758c90950c1537187`**
- `classes.dex` 2,112,956 B md5 **`497f1845e1bf07d4d05cc8da63f93860`**（包内与 build 逐字节相同）
- versionCode **1025** / versionName **1.7.8cv**，两棵树 manifest 同步
- 11 个 `.so` 与 1.7.8cu **逐字节相同**（纯 Java 改动）
- 签名证书 `ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`（v2+v3，可覆盖 1024）
- **未装包、未发版**

## 二、做了什么

把 `UpdateCheck.show()` 里用 `showActionSheet` 拼的「标题 + 一串「· 行」+ 三个按钮」换成了原型里的三区面板：

```
┌ 2dp 强调线
├ 头部（固定）
│   UPDATE / 发现新版本 ····························· 关闭
│   v1.8.0   1.7.8ct → 1.8.0
│   BUILD 1042 · 42.6 MB · 2026-12-10
│   一句话摘要（≤2 行）
│   ▏全部 18   增加 6   优化 6   修复 6
│   ────── 阅读进度 ──────────
├ 中段（滚动）
│   01 增加 · ADDED ························· 6 项
│   ＋ 标题
│      说明
│   …（分组之间 1px 线）
│   渐变遮罩 + 首次提示胶囊 + 2dp 右侧滚动指示条
├ 底部（固定）
│   下载地址 · URL ................... ● GitHub  国内镜像
│   ┌ https://github.com/…  复制 ┐
│   [ 稍后更新 34% ] [ 去下载 ↗ 66% ]
└
```

- **新文件** `UpdateDialog.java`（约 780 行，自包含 `LinearLayout`，包内 `present()` 负责 Dialog 窗口、82% 上限、入场动画）。
- **`UpdateCheck.java`**：`Announcement` 增读 `apk_size` / `updated_at` / `headline` / `mirror_url`（`url_mirror` 亦可）；`show()` 改为建 `Model` 后交给 `UpdateDialog`；`ADDRESS_LINE` 常量删除（地址现在在底部的地址条里）。
- **分类**：wire 上仍是扁平的「修复 · 设置页返回」行，按首词分到 `01 增加 / 02 优化 / 03 修复`；`：` 后是说明；认不出的行落在 `04 其它`（**不丢行**）。四个分类 0 条的自动隐藏，只剩「全部」时也不再占位。
- **「关闭」/ 返回键不写 `seen_code`**（下次启动还会提醒）；`去下载` / `复制` / `稍后更新` 写。

## 三、两处必须记住的实现判据

### 1. `A.runs()` + `TextView` 会让行高翻倍 —— 必须 `setIncludeFontPadding(false)`

`Archive.runs()` 是「拉丁走 Inter、汉字走 OPPO」的逐字形 span。给 `TextView` 用时，**12.5 sp 的汉字行会报 117 px 的行盒**（正确是 55 px）：多出的一截正好是 OPPO 那套 ascent/descent 的高度。字形是对的，只有盒子错 —— 于是每行都多出半行空白，头部从 170 dp 涨到 240 dp。

实测四种组合（同样的 20 字中文，12.5 sp）：

| 写法 | 高度 |
|---|---|
| `setTypeface(sans)` 纯文本 | 55 |
| `setTypeface(sans)` + `runs()` | **117** |
| `setTypeface(han)` + 只给拉丁加 `TypefaceSpan` | 57 |
| `setTypeface(sans)` + `runs()` + `includeFontPadding=false` | **49** |

采用最后一种：一行的改动，保留 `Archive` 原本的字体分配。

### 2. `ScrollView` / `HorizontalScrollView` 在 `app_process` 里**构造即崩**

`OverScroller` 的构造会读 `Settings.Global`，本机 ROM 抛 `SecurityException: Given calling package android does not match caller's uid`。所以：

- 中段用自己写的 `LogScroll`（`SheetScroll` / `PaneScroll` 的同族）：一个子视图 + `setTranslationY`，自己算 `maxScroll()`，拖拽 + 惯性；
- 筛选条不再用 `HorizontalScrollView`，四个固定页签直接排（本来就不会溢出）。

顺带两个坑：
- **`getScrollY()` 在翻译式滚动容器上恒为 0** —— 所有反馈（进度条、上下渐变、提示胶囊、指示条）都要读那个 `pos`。第一次写时用了 `getScrollY()`，于是滚到底部仍然显示「向下滑动」。
- **滚动回调里不能用 `setLayoutParams`**：一次拖动每一像素都 requestLayout，而且还晚一帧。改成 `progressFill.setScaleX(ratio)`（pivotX = 0）+ `thumb.layout(...)`，同一帧生效。

## 四、离屏验收（`app_process` + 包内真字体）

`~/spk-debug/updprobe/`（`UpdateDialogProbe`，390×844 dp，密度 3.25，1268×2249 px，cap = 844×0.82），7 个状态输出到 `/sdcard/Download/updshots/`：

| 状态 | 结果 |
|---|---|
| 18 条 / 浅色 | 头 510 px（157 dp）、脚 478 px（147 dp）、体 1254 px；上限 2249 px |
| 18 条 / 深色 | 同上；强调色 `#FF6B00`、纸 `#121215` |
| 4 条 / 浅色 | 内容 1300 px，溢出 48 px（有渐变，无指示条） |
| 18 条 / 只筛「修复」 | 内容 1274 px，**页签切换生效**；只剩「修复 6」，其余页签消失 |
| 滚到底 | `prog=100%`、上下渐变互换、提示胶囊退场、指示条落到 `828+400` |
| 3 条一句话 / 浅色 | **窗口只有 1916 px（590 dp）** —— 内容不到上限就按内容收，不撑满 82% |

几何量（像素分析，不是目测）：

- 2 dp 强调线 `(0,47,167)` = `#002FA7` ✓；头/体分界 1 dp 线在 y=512 ✓；进度条 0% 时就是那条发丝线，100% 时整条变 `#002FA7` ✓
- 项目符号与标题首行对齐（`(marker top 0, h 59)`），不再是行内垂直居中
- 底部渐变的实测：距底 23 dp 处墨色 `105`、11 dp 处 `247`（纸色）⇒ 文字确实溶进纸里，而不是硬切
- 深色未选中页签 `#66666F`、选中 `#FF6B00` + 4×4 点

## 五、线上 839 载荷的干跑

现网 `latest.json` 仍是 `839 / 1.7.4t`（2026-11-24），`notes` 17 行、每行都是「词 · 短语」：

- 分组成 **4 增加 / 7 优化 / 6 修复**，无一落进「其它」；
- 没有 `headline` ⇒ 头部不出摘要行（不编）；
- 有 `apk_size` ⇒ `BUILD 839 · 29.4 MB · 2026-11-24`；
- 没有 `mirror_url` ⇒ 底部不出现「国内镜像」切换（只有一个地址时就只显示一个）。

## 六、验证

- `scripts/audit.py`：9 条规则全绿，`swallowed exception` **468 < 490**
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**
- `scripts/check-shaders.sh`：**68 compiled, 0 failed, 0 orphan**
- `aapt dump badging`：`1025` / `1.7.8cv`；`apksigner verify` 证书同上；`zipalign -c -P 16 4` ok
- 包内 `classes.dex` md5 = build dex md5；`UpdateDialog`、`UPDATE /`、`↓ 向下滑动查看完整更新`、`%d 项`、`■ 已复制`、`国内镜像` 全部命中
- `assets/i18n/en.tsv` 与 `tools/i18n/en.tsv` md5 相同，新增 16 条（`UPDATE / NEW VERSION`、`Later`、`Download`、`All/Added/Improved/Fixed`、`ADDRESS · URL`、`%d items`、`↓ Scroll for the full changelog (%d)` …）

## 六之二、照提示词补齐的五点

1. **版本号与跨度按基线对齐**（`setBaselineAligned(true)`，不是 `CENTER_VERTICAL`）——26 sp 与 11.5 sp 同行时，居中会让小字掉半行；实测两条基线现在重合。
2. **提示胶囊是淡出，不是消失**：滚过 14 dp 后 160 ms 淡到 0 再 `GONE`，回顶部时 `cancel()` 后重置 alpha 1。
3. **切分类回到顶部**：原来调的是 `View.scrollTo(0,0)`，在翻译式滚动容器上**什么都没动** —— 滚到底再切「增加」会把新（更短的）列表落在中间。改 `scrollToPos(0)`，探针 dlg-7 实测 `ty=0.0`。
4. **提示文案用直角括号** `↓ 向下滑动查看完整更新 (N)`，与原型一致（i18n 键同步改）。
5. **分组顺序是固定的，载荷顺序不是**：现网 839 先列「修复」后列「增加」，弹窗必须仍读成 `01 增加 → 02 优化 → 03 修复`（标题上的编号是承诺）。`visible()` 按 `rank(added,improved,fixed,other)` 排序 —— 这一条是拿**线上真载荷**干跑才发现的，合成数据恰好顺序正确。

## 七、边界（没做的）

- **没装真机**：入场动画（260 ms 位移 14 dp + 0.985 缩放）、Dialog 窗口在挖孔屏上的居中、拖拽/惯性手感、日/深主题切换时弹窗只在下次打开生效（与设置页一致）。
- 分类靠**首词**：以后写 `notes` 时请用「新增/增加 · 」「优化/改进/提升 · 」「修复/修正 · 」；不认识的行会进「04 其它」，不会被丢掉。
- 底部「去下载」在**没有 `mirror_url` 时只发 GitHub 直链**；要出双节点就在 payload 里加 `mirror_url`。
- 「关闭」不写 `seen_code`（下次启动再提一次）；如果想让它记住，只需在 `UpdateDialog` 的关闭分支加一行 `host.seen()`。
