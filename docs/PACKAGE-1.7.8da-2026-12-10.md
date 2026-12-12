# PACKAGE 1.7.8da / 1030 — 开屏重写（解码模式 v2）

日期：2026-12-10 16:30 +08
来源：`SpektraLab 开屏界面 v1.3 (代码生成字标与蓝橙光学弥散).html` 的「解码」模式 + 同名提示词。
交付：`/sdcard/Download/SpektraLab-1.7.8da-arm64-v8a.apk`（= `SpektraLab-dev.apk`），**本地包，未安装、未发版**。

## 一、改了什么

| 文件 | 内容 |
|---|---|
| `app/src/main/java/app/spektralab/Splash.java` | **整体重写**，1751 → 1219 行。删掉 WebGL（TextureView + EGL14 + 21 抽样着色器）、SVG 字标（10 条 path 解析器）、48 dp 进度环 + 矢量字形、WELCOME/泛光/环波。换成：低分辨率光学弥散 + 逐字十六进制解码字标 + 底部遥测校准轨 + 580 ms 纵走快门。 |
| `app/src/main/assets/fonts/Inter-ExtraBold.ttf` | 新增，3408 B，md5 `551a0c3950efcd59a7a9eb0c372aa413`。Inter VF 在 opsz=32 / wght=800 实例化后子集到 `spektralab` 十个字形。实测 `spektra` = 3.6421 em，与原型 96 px 的排版一致。 |
| `MainActivity.java` | ① 安全区从开屏外框改到里层板（`plate.setSafeInsets(...)`）——外框 padding 会把板缩掉，弥散与压暗停在导航栏上沿，露出一条纸色；② `splashSystemBars` 纸色 `#F9F9F7 / #0B0B0D`；③ **导航栏一律浅色图标**（底部是深色压暗），状态栏在浅色主题下仍用深色图标。 |
| `tools/i18n/en.tsv`（两棵树） | +11 条：新阶段名、`显影引擎 · %d / %d`、`显影引擎 · fotufilmUnpack · READY`。 |

`Splash` 的公开契约没变：`plan / unpackBegin / unpackFile / unpackDone / tables / finish / abort / setOnAbort / setOnDone`，宿主调用点一行没改。`Splash(Context,boolean,boolean)` 保留（`withGl` 只为旧探针签名）。

## 二、视觉与动效

- **弥散**：120×260 离屏 Bitmap，留白模式画 5 个旋转椭圆径向渐变（电光蓝 / 深蓝锚点 / 珊瑚橙 / 靛紫桥 / 白色光楔）+ 顶部 0–38 % 纸色 cap；暗房模式在 `#0B0B0D` 上以 `PorterDuff.SCREEN` 叠 3 个光团 + 黑曜石光楔 + 黑 cap。三遍半径 6 的方框模糊 ≈ CSS `blur(22px)`，再放大 1.10 贴满全屏；顶层 128 px 噪点 tile，`OVERLAY`、α=8（0.032）。光团按原型 9–13 s 的正弦周期漂移 ±2 % / 缩放 ±3 %，光场 30 fps 更新、文字 60 fps。
- **字标**：Inter ExtraBold，字号 `clamp(76, 24vw, 96)`（**dp**，logo 不随系统字体缩放），行高 0.88 em、字距 −0.055 em；按 Inter 的 hhea 指标算 line box 与基线（`base0/base1`）。10 个字符槽位按各自自然宽度排，乱码切换零水平抖动。
- **状态机**：pending = 1 dp 描边 + `·`（紧邻前沿的下一个随 42 ms 节拍闪 0/1）；active = 反色块 + 0.68 em 等宽乱码（`#*01X/%=ABCDEF`，42 ms 一帧）+ 槽位上方 9 sp 反色 `0xXX` 浮标；locked = 实心 + 锁定瞬间 48 ms 反色闪（CSS `steps(2)` 的 95 ms 两段）。
- **等宽数字**：所有 IBM Plex Mono 画笔都 `setFontFeatureSettings("tnum")`；实测对这批数字无像素影响（Plex Mono 本来就是 tabular），写明是为了不靠字体假设。
- **编译行**：`> compile_glyph[nn/10] 0x6B -> 'k'  [95ms]`，10.5 sp 等宽 muted，后接 6×11 dp 强调色方块光标（720 ms 步进）；100 % 换成 `> emit_wordmark("spektra/lab")  [OK 0.00ms]`。
- **头部**：5×5 强调色方点 + `00 / COLD BOOT`（11 sp 等宽 SemiBold、0.12 em）+ 右侧 `SPEKTRALAB ARCHIVE`（11 sp Regular、muted）+ 1 dp 发丝线；16 dp 安全区下沿、24 dp 侧距。
- **底部**：14.5 sp 阶段名（Inter + OPPOSans 逐字混排）、10.5 sp 等宽副标（0.08 em、80 % 白）、38 sp 等宽百分比；1.5 dp 校准轨（32 % 白轨 / 白填充 / 6×6 方头 / 5 组 1×4 刻度 + `00 25 50 75 100`）；右下 `↗ LOADING` / `■ READY`（矢量箭头与方块 + 0.14 em 字距）。整块底部有 `rgba(0,14,62,.26)→透明`（暗房 `rgba(6,6,10,.65)`）的压暗，铺到屏幕最底。
- **退场**：100 % 起算 360 ms 的 READY，`PathInterpolator(0.76,0,0.24,1)` 580 ms `translationY 0 → −h`，然后摘视图。

## 三、进度是真的

- 设计曲线 `0/16/35/37/64/67/92/100`（在 0.14/0.32/0.42/0.64/0.72/0.90/1.0 处）驱动前段文案；冷启总时长 3000 ms、热启 1250 ms（`tablesMissing > 0`）。
- 真实回路：`unpackFile` → 阶段 5「显影引擎 · n / N」，`unpackDone` 后变 `· READY`；`tables(done,total,id)` → 阶段 9「正在备表 · n/N · id」。解包追上前沿（曲线 ≥54 %）时时间轴停住，只按文件比例 43→58 % 走。
- **真实工作没结束前进度封顶 99 %**；设计时间轴走完后按 `82 + 18 × (已完成/总数)`。只有 `realDone && u ≥ 0.999` 才 `complete()`，然后 360 ms READY、580 ms 快门。
- 装包 dex 实测两个脚本：
  - 热启：220 ms 时 `finish(0)` → 进度按曲线到 100 → READY → `ty=−844`、视图被摘掉、`onDone` 恰好 1 次。
  - 冷启：`plan(5,57)`、2290 文件拷贝、52→57 张表；**备表期间停在 99 %**，`finish` 之后才 100 %。日志在 `splash-anim.txt` / `splash-cold.txt`（probe 输出目录）。

## 四、与原型的有意偏差（都要记住）

1. **右上预览工具条与下方假 DARKROOM 工作区不搬**：白/暗、解码/点阵/构建、35 %、0.4×、重播都是审稿控件；软件里开屏下面是真界面。只实现「解码」模式（提示词指定）。
2. 乱码集里的 `▓ ░` 换成 `*`：自带的 IBM Plex Mono 子集没有这两个方块字形，会画成豆腐。
3. 阶段副标不写会过期的硬编码：`ADRENO 825` → `VULKAN · FP16 COMPUTE`；`57 STOCKS` → `SPEKTRA + FOTUFILM · CATALOG`。
4. 字号：字标用 dp（390 dp 上是 93.6 dp，等于原型的 24vw）；其余按 sp，跟随系统字体大小。极端 fontScale 下靠水平/垂直收字号兜底。
5. 校准轨只显示进度，不做拖动检视（原型是审稿交互，且会与「点一下跳过」冲突）。
6. 点击语义沿用旧版：加载中点一下 = 跳过（`abort`），READY 后点 = 立刻拉起。
7. **矮屏（<640 dp）启用紧凑遥测**：阶段名 12 sp / 副标 9 sp / 百分比 26 sp、上下边距 20/14 dp、轨道间距收紧。竖屏版式直接塞进横屏会让 hero 与 footer 打架。
8. 顶部右侧 `SPEKTRALAB ARCHIVE` 在极窄屏（与左侧字有 <12 dp 间距时）不画，而不是叠上去。

## 五、验证（不装包）

- **离屏真控件**：`app_process` + **包内 `classes.dex`**（`CLASSPATH=pkgdex.jar:probeonly.jar`）+ APK 资源（字体、i18n 都从 APK 的 `addAssetPath` 读），渲染：
  - 双主题 × 0 / 35 / 70 / 82 / 100 %（10 张）；
  - 备表态（`plan(5,57)`、`tables(40,57,kodak_portra_400)`、91 %）；
  - 解包态（`unpackFile(1234,2290)`、44 %）；
  - 英文（`Lang.probeEnglish`，读包内 `assets/i18n/en.tsv`）。
  - 样张：`/sdcard/Download/SpektraLab-splash-1.7.8da-light-35.png`、`…-light-100.png`、`…-dark-100.png`、`…-landscape.png`。
- **源构建 vs 包内 dex**：在加入 anchor/header 兜底之前的那一版做过 10/10 PNG **逐字节相同**，证明「离屏链路看到的」就是「包里的」。最终版用包内 dex 重渲通过（`splash-probe.txt`：`size=93.63692`、`locked=3`、`label=设备档案 · deviceProfile · 95ms`）。
- **尺寸矩阵**：390×844 / 360×800 / 320×640 / 844×390（紧凑）/ fontScale 1.3。无重叠；320 下头部两串字相距 17 dp；横屏 hero 64.3 dp、footer 顶 250 dp、编译行不压遥测。
- **静态门禁**：`python3 scripts/audit.py` 9 条全绿（swallowed 468 < 490）；`tools/contract-tests/run.sh` **19/19**。
- **包**：30,776,275 B，SHA-256 `d4bac614d5bd5d28cc1894461983399e6294b3e3672fd38a11ace911aeb2afe7`；`classes.dex` 2,093,968 B md5 `b1076662162eff4a219fa215a43d61c7`；1030 / 1.7.8da；label `SpektraLab`；v2+v3 签名（v1=false，与 909/910 以来一致）；`zipalign -c -P 16 4` 通过；11 库 DT_NEEDED 全解析；67 SPIR-V 无多无缺；包内字体 3408 B / md5 `551a0c39…`。

## 六、没验证 / 边界

- **未装真机**（无 adb）：手势、状态栏/导航栏图标的实际观感、120 Hz、开屏 → 库页的衔接、首次冷启 57 张表的时长与热降频，都只能靠实机点一次。
- `handOff` 在 100 % 就调用（库页提前 360 ms 铺好，避免快门揭开时露出编辑器）；首次启动的相册权限弹窗可能正好出现在 READY 那一刻，位于开屏之上。这是有意的取舍。
- 导航栏图标在 READY 的 360 ms 里仍是浅色（开屏自己的 bars），快门拉起后才切回应用主题。
- 系统字体大小 >1.3、运行中切换字体大小、横屏左右 cutout inset 未实机验证。
- 弥散是软件 Canvas（120×260 场 + 三遍方框模糊 + 全屏纹理 + 颗粒 OVERLAY），不是 GPU 着色器；如果弱机上开屏掉帧，第一刀应该是把光场降到 24 fps 或缩到 96×208。
- 尚未 commit / push / 发版。
