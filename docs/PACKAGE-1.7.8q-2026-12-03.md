# SpektraLab 1.7.8q / 942 — 相册页高对比视觉精修

日期：2026-12-03 21:45 +08
包名：`app.spektralab`
版本：`versionCode 942` / `versionName 1.7.8q`
签名：与 941/940 同一张证书（v2 + v3，可覆盖安装）
未安装到真机、未发版、未推送、未改公告。

## 一、交付物

| 文件 | 大小 | SHA-256 |
| :--- | ---: | :--- |
| `/sdcard/Download/SpektraLab-1.7.8q-arm64-v8a.apk` | 42,014,811 B | `5b7b4a47a0db49ece1d3a5ebf2464d351b5afa5aa5d5d888205e5c35fb93ab82` |
| `/sdcard/Download/SpektraLab-dev.apk` | 同上，逐字节相同 | 同上 |

包内：

- `classes.dex` = **`3583fef7f0fd4b4529a08a9eae97922d`**（1,647,356 B）
- 10 个 arm64-v8a `.so`，`check-libs` 闭合、16 KiB LOAD、API 24 强导入解析
- 67 个运行时 SPIR-V，`check-apk-assets` 通过
- 引擎 / fotu host `.so` 与 941 逐字节相同（本次只改 Java + 字体资源）
- 新增 `assets/fonts/SpaceGrotesk-*.ttf`（5 个权重，19 KB/个）
- 新增 `assets/fonts/JetBrainsMono-*.ttf`（400/500/600，44 KB/个）
- 新增 `assets/licenses/OFL-SpaceGrotesk.txt`、`OFL-JetBrainsMono.txt`
- v2/v3 验证通过

## 二、按提示词逐项完成

### 1. 三个具体缺陷

1. **「最近编辑」分辨率不再显示缩略图尺寸。**
   - `Library.Item` 拆成两套尺寸：`width/height` = 原图像素框（未知则 0/0），`ratioW/ratioH` = 构图用的等比缩略图。
   - 主舞台显示前，在 IO 线程用 `BitmapFactory.Options.inJustDecodeBounds` 读文件头，再用 `ExifInterface.TAG_ORIENTATION` 将 90/270 交换；provider 不吐流时回落 `MediaStore WIDTH/HEIGHT/ORIENTATION`。
   - 结果按 uri 缓存在 `realSizes`，每张只读一次；读完在 UI 线程 `hero.refreshInfo()`，不闪、不重复 I/O。
   - 实测：`SpektraLab_1793269851885.jpg` 的真实框 **1920 × 1440** 出现在竖幅第三行；过程中从未出现 `137 × 205`。
2. **胶卷卡预览小图间距。**
   - 全部固定 `36 × 46 dp`、`0 dp` 圆角、`Crop`、最多 3 张；相邻间隔 **4 dp**，首张左边 0、其余 `leftMargin 4 dp`。
3. **胶卷名归一化。**
   - 以**规范名**而不是记录 id 聚合：去首尾空白、压空格、转大写；`FUJI x` → `FUJIFILM x`；无品牌前缀的简写按片基推断（`C200 → FUJIFILM C200`、`PORTRA 400 → KODAK PORTRA 400`、`HP5 PLUS 400 → ILFORD HP5 PLUS 400`、`800T → CINESTILL 800T`）。
   - 实测 8 张测试帧（含 `C200` / `FUJIFILM C200` 混排）归为 **5 卷**，C200 三张合成一张 `FUJIFILM C200 / 03`。

### 2. 字体换血

- **Space Grotesk**：Light 300 / Regular 400 / Medium 500 / SemiBold 600 / Bold 700，静态实例（不用 `Typeface.Builder.setFontVariationSettings`，那玩意在 Skia 里让进程直接消失过一次）。
- **JetBrains Mono**：Regular 400 / Medium 500 / SemiBold 600，全部 `fontFeatureSettings="tnum"`。
- 品牌 `spektra`（Bold 22sp，-0.04em）+ `lab`（Light 22sp，textSecondary）。
- 竖幅帧号 **56sp Light / lineHeight 48sp / -0.04em**；方幅 36sp；胶卷卡张数 **40sp Light / lineHeight 33sp**；全部数字 `tnum`。
- 字体只保留本页会用到的拉丁、数字、`× · ↗` 等字形（8 个文件共 228 KB）；OFL 文本进 `assets/licenses/`。
- 中文仍走 OPPO Sans（`latinOr()` 逐码点判断，避免自定义字体缺汉字时出豆腐块）。

### 3. 四大区域

- **顶部**：`+ 导入` 压成 16 / 6.5 dp 内边距、12sp、0.04em、0 圆角的主色锐块；单行结构与状态栏深浅自适应未动。
- **01 最近编辑**：
  - 右栏四态按提示词重排：18×3 / 14×3 / 12×3 / 满宽×4 的 accent 色标，顶部紧抱大帧号 + 反色胶卷标（浅色黑底白字、深色白底黑字），中部真空留白，底部 3/2 行技术参数 + **9×9 dp 光学十字准星**（0.9 dp 线、34% 墨色）。
  - 竖幅 = 比例 / 日期 / 真实分辨率 3 行；方幅 = 比例 / 日期（自动折叠分辨率）；横幅 = 竖排书脊 `简称 · 分辨率`；宽幅 = bgSurface 刃边索引条 + 顶部 4 dp accent + 居中竖排 `01 · 2.39:1`，主图下方单行微注 `反色胶卷标 + 引擎名 | 比例 · 真实分辨率 · 日期`。
  - 缩略图行右侧新增 **88×6 dp 实时 4 色光谱条**（从当前主图 32×32 采样、按色相排序、320ms 流变）+ **`DARKROOM ↗`**（10sp Medium，箭头 accent）；点击两者都进入当前照片编辑台。
  - 缩略图 44×44 dp、间距 8 dp、未选 0.45 透明度、下方 44×2 dp accent 指示条（0.82/520 弹簧）。
- **02 按胶卷分类**：
  - 浅色主题炭黑 **#141414** 卡、深色 **#171717**；主文字 #F2F2EE；次级 #7A7A74 / #72726C；未点亮刻度 14% / 13%。
  - 顶部 3 dp 真实品牌色：富士 #007A4D、柯达 #E5A00D、电影 #D93829、卤化银 #A0A09A、其他回落 accent。
  - 中段 **单个 Canvas 画的 36 格曝光尺**（2×6 dp），前 `min(count,36)` 格用品牌色；下段 40sp 两位张数 + `/ 36 EXP` + 3 张 36×46 预览。
  - 卡宽 74%（钳位 250–305 dp）、高 176 dp、间距 14 dp，保留原有磁吸停靠。
- **03 最近照片**：装裱/满铺、弹簧与下划线未动；日期分组头和外置帧号现在自动落到 JetBrains Mono。

### 4. 动效与性能

- 舞台形变 0.86/320、按压与指示条 0.82/520、交叉淡入 0.22/1/0.36/1，全部沿用原有实现。
- 原图尺寸读取与 4 色采样都在既有 `newPool()` 的 IO 线程；`HARDWARE` 位图先 `copy(ARGB_8888)` 再采（`loadThumbnail` 在 Android 10+ 会返硬件位图，`getPixel` 读不了）。
- 36 格刻度是**一个**轻量 `View.onDraw`，不创建 36 个子 View；光谱条一次画 4 个矩形。
- 切图时先置缓存色（或中性灰）再流到新采样，不出现空条。

## 三、验证

- `build-dex.sh` 零错误；`classes.dex` 与包内逐字节相同（`62876eed…`）。
- `scripts/audit.py`：9 条规则全绿，`swallowed exception 456 < 490`。
- `tools/contract-tests/run.sh`：**19 passed / 0 failed**。
- 离屏真控件渲染（`app_process`，1339×3000，APK 内 assets）：
  - 浅色竖幅 / 方幅 / 横幅 / 宽幅四态各渲染一次；
  - 深色竖幅 + 方幅；
  - 反色胶卷标、十字准星、4 色条、36 格尺、品牌色带均在位；
  - 真实尺寸异步到达后，竖幅第三行从无到 `1920 × 1440`，无缩略图尺寸。
- 未安装真机：手势、弹簧观感、状态栏、相册滚动与 120Hz 只能实机确认。

## 四、边界

- 本次未改引擎、未改 Fotu 资产，Z50 golden `913ed9890ef57520` 不受影响（判据是包内 `.so` md5 与 941 相同）。
- 真实分辨率只在**竖幅**常显；方幅按提示词折叠，横幅/宽幅在书脊/微注中显示。
- 首帧如果 provider 不给文件头，分辨率行会稍后出现（最多一次 header 读），此后走缓存；失败则不显示，绝不回落到缩略图尺寸。
- `Space Grotesk` / `JetBrains Mono` 为 OFL 1.1，许可文本已随包分发。
