# SpektraLab-Android (`v1.7.4t-lr2.1`) 维护与架构变更手册（Maintainer & AI Guide）

本文档面向**人类维护者**与 **AI 编程助手（Coding Agents）**，系统记录本分支（`feat/lr-ui-v2` / `v1.7.4t-lr2.1`）相对于上游原版 `SAINTTaiYi/SpektraLab-Android`（tag `v1.7.4t`，commit `b17e73b`）的全部架构差异、新增模块、大文件代码索引、持久化字段协议、底层红线约束以及构建与升级流程。

---

## 0. AI 编程助手速读摘要（AI Quick Context）

```yaml
project: SpektraLab-Android (Lightroom Mobile Style UI Edition v2)
upstream_baseline:
  repo: https://github.com/SAINTTaiYi/SpektraLab-Android
  tag: v1.7.4t
  commit: b17e73b
fork_info:
  repo: https://github.com/waisiwei17/SpektraLab-Android
  branch: feat/lr-ui-v2
  version_name: 1.7.4t-lr2.1
  version_code: 846
  package_name: app.spektralab   # 严禁修改包名，预编译 JNI .so 符号强绑定此包名
licence: GPL-3.0-or-later        # 见根目录 AI-NOTICE.md 与 AGENTS.md，分发 APK 必须同步公开源码
modified_layer: Java UI & Windows Repack Script ONLY
untouched_layer:
  - C++ / Vulkan / Halide native engines (lib/arm64-v8a/*.so from official 1.7.4t APK)
  - Spectral film/paper profiles & LUTs (assets/, CC BY-SA 4.0)
  - Engine JNI wrappers (SpektraLabEngine.java, FotuFilm.java, *Exif.java)
  - License & notice files (LICENSE, LICENSE-SPEKTRAFILM.txt, AI-NOTICE.md, AGENTS.md, CLAUDE.md)
ui_paradigm:
  - 100% programmatic Android Views in Java (NO XML layouts, NO generated R.java class)
  - Monolithic orchestrator: app/src/main/java/app/spektralab/MainActivity.java (~45.4k lines)
  - Modular LR UI package: app/src/main/java/app/spektralab/ui/ (14 classes)
windows_build_cmd:
  verify_compile_only: .\build-ui-apk.ps1 -DexOnly
  full_signed_apk: .\build-ui-apk.ps1
```

---

## 1. 与上游原版（`v1.7.4t`）的核心差异全景对比

本版本**未改动任何胶片色彩科学与渲染算子**（成片色彩与原版 `1.7.4t` 100% 一致），所有改动集中在**前端视觉体系、交互工作流、预览分辨率策略与构建链路**：

| 维度 | 上游原版 (`v1.7.4t` / `b17e73b`) | 本分支 (`v1.7.4t-lr2.1` / `feat/lr-ui-v2`) |
|---|---|---|
| **启动首屏与图库** | 启动进入编辑器或照片墙/观片台（`LightTableCanvas` / `NegativeDesk`），冷启动会直接解码上次打开的原图 | 默认进入 **Lightroom 风格「所有照片」图库**（`LrLibraryView`），按导入日期（今天 / 昨天 / M月d日 / 跨年）分组；冷启动零阻塞，点选照片时按需解码；支持 3/4 列网格切换、按日期组一键全选、批量套用调色、批量导出与批量移除 |
| **底部主导航栏（6 栏）** | `胶片 \| 冲印 \| 光学 \| 尺度 \| 构图 \| 边框`（纯文字 + 底部滑条） | **方案 B 重组**：`胶片 \| 冲印 \| 光学 \| 局部 \| 裁剪 \| 边框`（`LrBottomBar` 矢量图标 + 文字 + 顶部弹性滑条 + 旋屏自动对齐 + **收起态底栏上滑直接展开面板**） |
| **二级子菜单** | 仅「冲印 / 光学」使用文字下划线 `ChipRow`；「构图」嵌在面板内；「边框」使用双卡入口页（`edgePageIndex = -1`） | 统一使用横向可滚动胶囊栏 **`LrSubBar`**：覆盖冲印（7 组）、光学（6 组）、裁剪（`裁切 / 旋转 / 片门`，原「尺度」17 种片门并入此处）、边框（`片边 / 日期 / 印刷框 / 画框` 四页直达，移除遗留双卡入口陷阱并记忆当前子页） |
| **参数面板抽屉交互** | 固定展开或点击当前页签切换折叠，无顶部拖拽手柄 | 新增圆角抽屉手柄 `drawerHandle`：**支持手指实时跟手下拉（阻尼位移 + 透明度渐变）+ 快速轻扫收起**；支持在设置中配置进入编辑器时的默认抽屉状态（默认收起看大图 / 默认展开 / 记住上次） |
| **局部遮挡/加深（Dodge & Burn）** | 藏在「冲印」滑杆列表深处的 4 个数值旋钮（`LX/LY/LR/LE`），无画布交互反馈 | 独立为第 4 主页签 **「局部」** + 画布交互蒙版层 **`LocalSpotOverlay`**：支持**拖圆心移动、拖虚线圆环上下左右 4 个控制点直接缩放半径、双击圆心回中、柔光蒙版实时提示**，新增「中心提亮 / 主体聚光 / 天空压暗」一键预设，并补全 `Look` 与 JSON 持久化及撤销支持 |
| **编辑器顶栏与竖屏切图** | 顶栏左侧 `☰` 菜单进设置，竖屏靠画布下方 `sourceBar` 照片条切图 | 竖屏隐藏底部照片条以释放纯净画布；顶栏品牌旁新增 **`当前 / 总数 ▾` 快捷切图胶囊**（点开呼出底部横向缩略图胶片条 + 上一张/下一张）；右上角 `⋯` 升级为 **LR 快捷菜单**（复制调色、粘贴调色、批量套用、预设库、直方图开关、预览清晰度切换、导入、设置；长按 `⋯` 直达设置） |
| **画布预览分辨率与放大** | 导入普通图片原图（`beforeBitmap`）硬编码压至 **`1024 px`**；胶片渲染预览固定锁在 **`2048 px`**；最大双指放大 **`8×`** | 解除 `1024 px` 原图压缩限制；新增 **4 档「编辑预览清晰度」实时切换**：`标准 2048px` / `高清 3072px（默认）` / `超清 4096px` / **`原图无损 1:1（最高直达引擎极值 8192px / 50MP+）`**，双引擎同步生效；最大双指放大提升至 **`16×`** |
| **视觉主题与设置页** | 蓝白纸色 / 黑橙两套主题（切换需重启）+ 800ms 左上角克莱因蓝/橙三色块 `CornerSwitch` 转场；启动自动弹反馈群二维码 | 统一 **Lightroom 深空暗室主题**（`#0B0B0D` 画布 / `#16161A` 栏 / `#1C1C21` 面板 / `#25252B` 卡片）；设置页改为 **220ms 侧滑推入 + 圆角内嵌分组卡片**，支持 **3 套工作室强调色实时无感切换**（深空蓝 / 暗房暖珀橙 / 纯净钛银冰蓝）及全局触感反馈开关；移除启动自动弹窗（保留设置页手动入口） |
| **滑杆控件（`DialBar`）** | 默认尺子刻度模式（`STYLE_RULER = 0`） | 默认 **LR 轨道模式**（`STYLE_TRACK = 1`）：支持双极居中原点向两侧双向填充、原点刻度线、双击圆点复位与线性马达轻触震动（仍可在设置切回尺子模式） |
| **构建方式** | 依赖 Linux + Android NDK + Gradle 完整重编原生层（`build-apk.sh`） | 新增纯 Windows PowerShell 打包脚本 **`build-ui-apk.ps1`**：直接用 `javac` + `d8` + `aapt` 编译 Java UI，自动复用官方 `1.7.4t` 底包中的 `.so` 与 `assets/`，保证 `resources.arsc` 无压缩 4 字节对齐并完成 v1/v2/v3 签名 |

---

## 2. 文件级改动清单（File Inventory）

相对于上游 `b17e73b`，改动严格收敛在以下 **18 个文件**中：

### 2.1 新增的 `app.spektralab.ui` 模块（14 个独立类，职责单一）

| 文件路径 | 核心职责与关键方法 |
|---|---|
| `app/src/main/java/app/spektralab/ui/LrTheme.java` | LR 暗室色彩 Token（含约 88% 不透明度磨砂玻璃 `BG_SHEET_GLASS` / `BG_BAR_GLASS` / `BG_CARD_GLASS`）、`topRoundedGlassSheet` 顶部高光描边、3 套实时强调色切换（`applyAccent`）、圆角/涟漪 Drawable 工厂、全局触感震动封装（`tick(View)`） |
| `app/src/main/java/app/spektralab/ui/LrIcons.java` | 纯 `Canvas` / `Path` 绘制的 24 枚 24dp 矢量图标（含 `CHEVRON_RIGHT`，支持动态改色 `setColor`）与圆形涟漪按钮工厂 `iconButton(...)` |
| `app/src/main/java/app/spektralab/ui/LrAnim.java` | 统一动效插值器（`EASE_DECEL`、`EASE_EMPHASIZED`）、按压回弹反馈（`attachPressFeedback`）、面板入场（`enterPanel`）、底部弹窗上滑（`animateSheetIn`）、设置子页方向切换（`slideSwap`） |
| `app/src/main/java/app/spektralab/ui/LrBottomBar.java` | 底部 6 段主工具栏；含弹性位移动画指示条、`onSizeChanged` 旋屏自动重定位、`onInterceptTouchEvent` 收起态**上滑手势展开抽屉**、竖屏半透玻璃/横屏实色切换 `setTranslucentMode()` 与 `refreshTheme()` |
| `app/src/main/java/app/spektralab/ui/LrSubBar.java` | 二级横向滚动胶囊子菜单；支持选中态描边高亮、微缩回弹动效、自动居中滚动、已修改子页强调色圆点 `setModifiedFlags()`、`setTranslucentMode()` 与 `refreshTheme()` |
| `app/src/main/java/app/spektralab/ui/LrFilmBrowserView.java` | LR Mobile 风格竖向胶片浏览器（`分类 / 全部 / 预设` 下划线三栏、一级竖向分类卡、二级带返回条竖向胶片列表、选中行内联「胶片强度」滑杆与已保存预设列表） |
| `app/src/main/java/app/spektralab/ui/LocalSpotOverlay.java` | 画布上的交互式径向遮挡/加深蒙版层；支持中心点拖拽移动（`MODE_MOVE`）、外圈四向手柄拖拽调半径（`MODE_RESIZE`）、双击圆心居中与拖拽态径向柔光遮罩渲染 |
| `app/src/main/java/app/spektralab/ui/LrLibraryItem.java` | 图库单张照片的不可变视图数据模型（`frameIndex`、`key`、`importedAt`、`isRaw`、`isLive`、`isEdited`、`filmBadge`、两级缩略图文件句柄） |
| `app/src/main/java/app/spektralab/ui/LrLibraryView.java` | 按日期分组的图库主视图；含 LIFO 优先线程池 + `28MB` `LruCache`、`putLiveThumb` 实时内存刷新、滚动位置保持、多选顶栏及**按日期组一键全选**（`toggleSelectGroup`） |
| `app/src/main/java/app/spektralab/ui/LrOpticsPreview.java` | CPU 原图级光学快速预览引擎（`860px` 拖拽 / `1600px` 停手双档缓存 + 双缓冲 Bitmap + 多线程线性 WB/曝光/高光阴影/5 通道曲线/HSL/四区调色/局部遮罩预览），用于原图光学草稿与无胶片光学实时调整 |
| `app/src/main/java/app/spektralab/ui/DialBar.java` | （自 `MainActivity` 抽离）双样式参数调节滑杆控件（`STYLE_TRACK` LR 轨道 / `STYLE_RULER` 原版尺子刻度、内嵌 `Ticker` 拨盘音效、双击复位、拖动聚焦回调） |
| `app/src/main/java/app/spektralab/ui/CompareView.java` | （自 `MainActivity` 抽离）画布主对比视图（原图/成片分屏线对比、长按看原图、最高 `16×` 双指缩放与平移、旋转裁切取景、HDR 预览适配、九宫格校准网格） |
| `app/src/main/java/app/spektralab/ui/HistogramView.java` | （自 `MainActivity` 抽离并增强）实时 RGB + 亮度「灵动悬浮直方图」（`104×38dp` 低遮挡高透暗色毛玻璃底、`40,000` 采样预算、`SCREEN` 混合、点击折叠为 `36×24dp` 胶囊、拖动四角磁吸避让、拖动滑杆自动半透与曲线底纹 `computeBins`） |
| `app/src/main/java/app/spektralab/ui/CappedScroll.java` | （自 `MainActivity` 抽离）抽屉面板限高滚动容器（支持 `EXACTLY` 高度动画与底部 12dp 渐隐遮罩，`fadeColor` 由 `applyPalette` 同步） |

### 2.2 修改的既有文件与构建文件（4 个文件）

| 文件路径 | 修改摘要 |
|---|---|
| `app/src/main/java/app/spektralab/MainActivity.java` | 编排图库与编辑器切换、方案 B 面板重组、跟手抽屉、顶栏快切胶片条与 `⋯` 菜单、四档/1:1 原图预览清晰度、分组卡片设置页、返回栈与多项并发/手势 Bug 修复（详见第 3 节索引） |
| `app/src/main/res/values/themes.xml` | 窗口默认背景与状态栏/导航栏初始底色统一为 `#0B0B0D` / `#16161A`，消除冷启动白闪 |
| `app/src/main/AndroidManifest.xml` | 升级 `versionCode="846"`、`versionName="1.7.4t-lr2.1"`（保持 `package="app.spektralab"` 不变） |
| `build-ui-apk.ps1` | Windows 纯 UI 编译、资源打包、`resources.arsc` `STORED` 对齐组装与 `apksigner` 签名脚本（兼容多路径 JDK / Android SDK 自动探测与 `-OutBuildDir` 输出目录指定） |

---

## 3. `MainActivity.java` 关键改动锚点索引（供维护者与 AI 快速检索）

由于 `MainActivity.java` 单文件约 **45,000 行**，请优先使用下表中的**方法签名关键字**配合 `Select-String` / `rg` / IDE Symbol 搜索定位，切勿盲目整文件读取：

| 功能域 | 检索锚点（稳定方法名 / 字段名） | 约略行号 | 维护要点说明 |
|---|---|---|---|
| **启动初始化与偏好加载** | `bootUiPrefs` / `LrTheme.applyAccent` | `~655` | 在 `applyPalette(true)` 之前读取 `lr_accent`、`haptics`、`slider_style` |
| **屏幕旋转重排** | `onConfigurationChanged(` | `~741` | 旋屏时同步重算 `lrBottomBar.repositionIndicator()`、Toast 宽度、`localSpotOverlay` 与顶栏切图胶囊 |
| **全局调色盘映射** | `applyPalette(boolean dark)` | `~928` | 将原版 `UI_BLUE / UI_PAPER / UI_GROUND / UI_STAGE` 等静态颜色变量统一映射到 `LrTheme` Token |
| **轨道式双极滑杆绘制** | `DialBar.java` (`drawTrack(`) | 独立类 `ui/DialBar.java` | 当 `resetProgress` 位于中间时从原点向拇指双向绘制高亮条；双击 `hitSlop = 36dp` 复位并触发受 `LrTheme.hapticsEnabled` 控制的震动 |
| **`Look` 数据结构与 JSON** | `class Look` / `lookToJson` / `lookFromJson` | `~2280`, `~2544`, `~2790` | 新增 `spotOn, spotX, spotY, spotR, spotEv`（JSON 键：`spon, spx, spy, spr, spev`）；会话帧 JSON 新增导入时间戳 `at` 与已编辑标记 `ed` |
| **图库缩略图后台原子持久化** | `persistLibThumb(` / `pendingLibThumbs` | `~2901` | 使用 `ConcurrentHashMap` 合并同一 URI 的连续渲染请求，在后台线程缩放至 `360px` `RGB_565`，写 `.tmp` 后原子 `renameTo`，再主线程调用 `lrLibrary.putLiveThumb` |
| **图库 ↔ 编辑器转场与导出** | `enterEditorFromLibrary` / `returnToLibrary` / `exportFramesFromLibrary` | `~3002–3130` | 进入编辑器时按 `default_drawer` 偏好决定抽屉开合；返回图库时自动保存当前 `Look`、会话 JSON 与缩略图 |
| **四档与 1:1 预览分辨率计算** | `previewTierPref()` / `canvasPreviewEdge()` / `fotuPreviewEdge()` | `~3646–3680` | 读取 `preview_tier`（`2048` / `3072` / `4096` / `0=原图`），自动限制在 C++ 引擎与 Android GPU 安全上限 `8192 px` 内 |
| **UI 树构建与方案 B 面板装配** | `buildUi()` / `applyEditorLayout()` | `~14196`, `~14589` | `panels[0..5]` 依次为：0 胶片、1 冲印（Fotu 帧动态切换 `fotuPanel`）、2 光学、3 局部、4 裁剪与片门、5 边框；横屏左图右栏，竖屏上下堆叠 |
| **编辑器浮动顶栏** | `addCanvasChrome(` | `~15521` | 装配返回图库按钮、品牌名、`editorPhotoPill`（`N / M ▾`）、撤销、分享、导出、`moreBtn`（单击弹快捷菜单，长按进设置） |
| **复制/粘贴调色与快切胶片条** | `showQuickFilmstripSheet()` / `showEditorMoreMenu()` | `~17600–17815` | `copiedLookClipboard` 通过 `lookFromJson(lookToJson(...))` 深拷贝实现跨照片无副作用复制粘贴，粘贴后调用 `scheduleUndo()` 入栈 |
| **画布双指缩放拦截与 16× 上限** | `dispatchTouchEvent(` / `CompareView.java` (`setView`) | `~17379`, 独立类 `ui/CompareView.java` | 仅在编辑器画布活跃且无浮层（`!libraryOpen && !settingsOpen && !negMode && curveStage == null`）时拦截双指手势；最高支持 `16f` 放大 |
| **独立「局部」面板与预设** | `buildLocalPanel()` / `syncLocalOverlay()` | `~23795–23920` | 包含开关、3 枚暗房预设胶囊、4 条微调滑杆；画布蒙版仅在 `!libraryOpen && activeTabIndex == 3 && !panelCollapsed && spotOn` 时显示 |
| **裁剪与 17 种片门整合面板** | `buildComposePanel()` / `showComposePage(int)` | `~23923–23990` | `page == 0` 裁切、`page == 1` 旋转、`page == 2` 动态挂载 `formatPanel`（原「尺度」面板的 17 种胶片片门卡片） |
| **边框四子页与独立重置** | `buildEdgePages()` / `openEdgePage(int)` / `resetEdgePanel()` | `~26848–27350`, `~30035` | `edgePageIndex` 默认 `0`（0 片边、1 日期、2 印刷框、3 画框），全部采用 `sectionHead` 独立子页重置；`onCanvasTouch` 拖拽日期限定 `activeTabIndex == 5 && !panelCollapsed && edgePageIndex == 1` |
| **跟手拖拽抽屉手柄** | `buildDrawerHandle()` / `setPanelCollapsed(boolean)` | `~27841`, `~28219` | 监听 `ACTION_MOVE` 实时设置 `panelHolder` 阻尼位移与透明度，下拉超过 `34dp` 或速度 `> 360 dp/s` 自动收起抽屉 |
| **分组卡片设置页与实时主题/清晰度** | `buildSettingsScreen()` / `fillSettingsRoot()` / `applyLiveAccent` / `showPreviewTierSheet` | `~34627–35450` | 220ms 侧滑进出；`settingsGroup` 自动创建圆角卡片容器 `currentSettingsCard`；修改强调色或预览清晰度均实时刷新当前编辑器画布 |
| **图片与 RAW 导入分辨率控制** | `loadBitmapImage` (`beforeEdgeCap`) / `loadRawImage` (`initPreviewEdge`) | `~36260–36400`, `~37055–37090` | 普通图 `pw == sourceWidth` 时直接零拷贝复用 `sourceBitmap`；`preview_tier == 0` 且空闲内存 `>= 1.6GB` 时自动放宽像素预算至 `50.5 MP` |
| **系统返回键与 Android 15 预测返回** | `backOneLevel()` / `BackApi33` | `~47300` | 逐级返回顺序：设置子页 → 设置主页 → 图库多选退出 → 胶片展开网格 → 曲线/HSL 三级工具 → 负片台 → 裁剪子页 → 收起参数抽屉 → 返回图库 → 退出应用 |
| **会话防覆盖与 URI 自愈持久化** | `editorFrameLoaded` / `saveLookIntoFrames` / `tryHealFrameUri` / `isLookModified` | `~650`, `~3200–3550` | 冷启仅打开图库时保持 `editorFrameLoaded=false`，避免切换照片或退后台时用空状态覆盖已保存的 `Look`；`onPause()` 同步 `commit()`；若临时 `photopicker` URI 重启后失权则回退 `filesDir/import/` 本地拷贝 |
| **SPK 视图层零重渲与原图光学草稿** | `commitViewOrRender` / `reapplySpkViewOnly` / `opticsModeBar` / `flushOpticsToFilm` | `~20500–21400`, `~42000–43000` | SPK 曝光/色调/曲线/HSL/调色/白平衡/暗角/锐化/局部调节不触发胶片与颗粒重算，复用 `g_result`（~20ms）；在「光学」Tab 开启「原图光学草稿」时先在 `LrOpticsPreview` 上毫秒级调好光学与曝光，切出/收起/点「渲染胶片」时一次性触发胶片模拟渲染 |
| **滑杆拖动聚焦与画布防下移** | `beginDragFocus` / `endDragFocus` / `dragHolderBackground` | `~26730–26990` | 拖动滑杆时固定 `dragPhotoLift = 0`（禁用 `setDragPhoto(true)` 画布下滑），避免照片掉入底部面板被遮挡；同步清除 `panelHolder` 背景并在竖屏拖动时淡出 `drawerHandle`/`subBar`/`tabsRoot`，同时保护 `refreshOpticsModeBar()` 不在拖动中刷新导致透明度被还原 |

---

## 4. 新增持久化配置与数据协议（SharedPreferences & JSON Schema）

维护或重构时请保持键名与默认值向后兼容：

### 4.1 `SharedPreferences("ui", MODE_PRIVATE)` 新增/调整键

| Key | 类型 | 默认值 | 取值说明 |
|---|---|---|---|
| `lr_accent` | `String` | `"blue"` | `"blue"`（经典深空蓝 `#3897F0`）、`"amber"`（暗房暖珀橙 `#F59E0B`）、`"ice"`（纯净钛银蓝 `#7DD3FC`） |
| `preview_tier` | `int` | `3072` | `2048`（标准）、`3072`（高清默认）、`4096`（超清）、`0`（1:1 原图尺寸，最高 `8192`） |
| `lib_cols` | `int` | `3` | 图库每行列数：`3` 或 `4` |
| `default_drawer` | `String` | `"collapsed"` | 从图库进入编辑器时抽屉状态：`"collapsed"`（默认收起）、`"expanded"`（默认展开）、`"remember"`（记住上次） |
| `haptics` | `boolean` | `true` | 全局线性马达轻触震动开关 |
| `slider_style` | `int` | `1` (`STYLE_TRACK`) | `1` = LR 双极轨道圆点滑杆，`0` = 原版尺子刻度盘 |
| `optics_source_mode` | `boolean` | `true` | 光学面板「原图草稿」模式开关（开启时调曝光/白平衡/影调先在原图毫秒级预览，切出或点渲染再合成胶片） |
| `histogram_collapsed` | `boolean` | `false` | 灵动悬浮直方图是否处于 `36×24dp` 折叠迷你胶囊状态 |
| `histogram_corner` | `int` | `0` | 灵动悬浮直方图磁吸停靠角位：`0` 左上、`1` 右上、`2` 左下、`3` 右下 |

### 4.2 会话状态（`PREFS_SESSION` / `KEY_SESSION`）与 `Look` JSON 扩展字段

- **单帧对象（`frames[i]`）新增字段**：
  - `"at"` (`long`)：首次导入毫秒时间戳（用于图库按日期分组排序；旧数据缺失时回退当前时间）。
  - `"ed"` (`boolean`)：是否已编辑标记（用于图库左下角蓝色圆点徽章）。
- **`Look` JSON（`lookToJson` / `lookFromJson`）新增字段**（同时作用于会话恢复、用户预设保存/分享与 400 步撤销栈）：
  - `"spon"` (`boolean`, 默认 `false`)：是否启用局部暗房遮挡/加深。
  - `"spx"` / `"spy"` (`double`, 默认 `0.5`, 范围 `[0.0, 1.0]`)：局部圆心归一化坐标。
  - `"spr"` (`double`, 默认 `0.25`, 范围 `[0.05, 0.60]`)：局部半径占长边比例。
  - `"spev"` (`double`, 默认 `-0.6`, 范围 `[-2.0, 2.0]`)：局部曝光档位（正数提亮，负数压暗）。

---

## 5. 维护红线与防踩坑指南（Critical Invariants — 人类与 AI 必读）

在修改代码或使用 AI 继续迭代时，**必须遵守以下 8 条底层约束**：

1. **严禁修改 `package="app.spektralab"` 包名**：
   - `build-ui-apk.ps1` 直接复用官方底包中的 `libspektrafilm_engine.so` 与 `libfotufilm_jni.so`，其 JNI 导出函数名硬编码为 `Java_app_spektralab_engine_...`。若要支持与官方版共存安装，需改用 `aapt --rename-manifest-package` 而**绝不能修改 Java 包路径**。
2. **禁止引入 XML 布局或引用 `R.*` 常量**：
   - 工程无 Gradle 生成的 `R.java` 类。所有新建 UI 一律使用纯 Java 视图代码配合 `LrTheme` / `LrIcons` 构建；若必须访问 `res/drawable` 下的既有资源，请使用 `getResources().getIdentifier("name", "drawable", getPackageName())`。
3. **C++ 引擎 `preview_long_edge` 参数硬边界为 `[240, 8192]`**：
   - 原生层 `params.cpp` 对 `"preview_long_edge"` 有严格范围校验（`240.0 .. 8192.0`）。传入 `0` 或大于 `8192` 的整数会直接导致原生会话抛出 `[E-1106]` 参数拒绝错误，同时超过 `8192` 的 `Bitmap` 在部分手机 GPU 硬件加速 `Canvas` 上会触发纹理尺寸超限崩溃。所有预览边长必须走 `canvasPreviewEdge()` 钳制。
4. **`applyLook(Look)` 的跨线程安全**：
   - `applyLook()` 不仅在主线程切图时调用，也会在**批量导出后台线程**（`startBatchExport`）中被调用。在 `applyLook()` 内新增任何操作 Android `View`（如 `setVisibility`、`setText`、`invalidate`）的调用时，**必须包裹在 `if (Looper.myLooper() == Looper.getMainLooper())` 判断块内**，否则批量导出必崩 `CalledFromWrongThreadException`。
5. **双引擎并发锁纪律**：
   - 第一引擎（Vulkan `session`）与全局输出缓冲 `g_result` 受 `synchronized (renderMutex)` 保护，任何新增的 `session.renderBegin` / `exportSource` / `setParams` / `close` 必须在 `renderMutex` 锁内执行。
   - 第二引擎（Halide CPU `FotuFilm`）内部持有进程级全局状态，已在 `FotuFilm.process` 内受 `RENDER_LOCK` 串行化保护，切勿绕开它并发调用 JNI。
6. **撤销栈（`undoStack`）存的是「修改后」快照**：
   - `MainActivity` 的撤销机制约定栈顶为**当前已生效状态**，执行 `undoStep()` 时先弹出当前栈顶，再恢复新的栈顶。因此任何新增的一键预设、粘贴参数等操作，必须在**修改完字段之后**调用 `scheduleUndo()`（或 `pushUndoNow()`），切勿在修改前压栈。
7. **Android 11+ (`targetSdkVersion 36`) 的 `resources.arsc` 打包约束**：
   - 若修改 `build-ui-apk.ps1` 中的 `ApkPacker`，必须确保 `resources.arsc` 以 `ZipEntry.STORED`（`method = 0` 不压缩）写入并经过 `zipalign -p -f 4` 对齐，否则 Android 11+ 系统安装器会直接拒绝安装（`INSTALL_PARSE_FAILED_RESOURCES_ARSC_COMPRESSED`）。
8. **开源协议合规（`GPL-3.0-or-later` & `CC BY-SA 4.0`）**：
   - 严禁删除或弱化根目录的 `LICENSE`、`LICENSE-SPEKTRAFILM.txt`、`AI-NOTICE.md`、`AGENTS.md`、Java 文件头部的 `SPDX-License-Identifier` 以及设置页中的 `fillSettingsLicence()`。每次发布新修改版 APK 时，必须将对应的完整修改源码同步推送到公开 GitHub 仓库。

---

## 6. 日常开发、构建与上游同步流程

### 6.1 Windows 快速编译与打包测试
```powershell
# 1. 快速语法与字节码校验（约 5 秒，修改 Java 代码后优先跑这一条）
.\build-ui-apk.ps1 -DexOnly

# 2. 生成完整对齐并签名的可安装 APK（输出至 app\build\SpektraLab-ui-signed.apk）
.\build-ui-apk.ps1

# 3. 当替换了新的官方底包 base-official.apk 时，强制重新解压 .so 与 assets/
.\build-ui-apk.ps1 -RefreshAssets
```

### 6.2 跟进上游 `SAINTTaiYi/SpektraLab-Android` 新版本指南
当上游发布新版本（例如未来的 `1.7.5`）时，建议按以下步骤升级：
1. 下载上游对应版本的官方 APK 替换根目录 `base-official.apk`。
2. 拉取上游仓库更新：
   ```powershell
   git fetch upstream
   ```
3. 查看上游在 Java 层的变动范围：
   ```powershell
   git diff b17e73b upstream/master -- app/src/main/java/
   ```
   - `app/spektralab/ui/*.java` 为本分支完全独立新增包，与上游**零冲突**。
   - 合并重点仅在 `MainActivity.java`（对照本文第 3 节锚点表处理冲突）与 `AndroidManifest.xml` 版本号。
4. 执行 `.\build-ui-apk.ps1 -RefreshAssets` 重新提取新底包 `.so` 与资源并编译打包验证。

---

## 7. 版本变更日志（Changelog）

### `v1.7.4t-lr2.1`（`versionCode = 846`，2026-11-29）
- **Lightroom 竖向胶片分类浏览器与预设页（[`LrFilmBrowserView.java`](app/src/main/java/app/spektralab/ui/LrFilmBrowserView.java)）**：
  - 将胶片面板重构为 LR 风格「分类 / 全部 / 预设」三段式竖向浏览器：一级「分类」列表以 CineStill 800T 为「全部」代表图标、第二项为「色彩」（接黑白/反转/电影/各厂牌），点击分类推入带「‹ 返回分类」的二级竖向胶片列表；再次点击已选胶片可原地展开内联「胶片强度」滑杆；支持应用「电脑版基准」/用户预设与保存当前参数；后台预取队列优先渲染分类代表缩略图。
- **光学「原图快调」工作流、SPK 视图层零重渲与可滚动顶条**：
  - 新增 [`LrOpticsPreview.java`](app/src/main/java/app/spektralab/ui/LrOpticsPreview.java) 多线程 CPU 快速预览器（`860px` 拖拽 / `1600px` 停手缓存 + 双缓冲 `Bitmap`），支持无胶片直接调原图，或在光学面板开启「⚡ 原图快调 / 成片直调」（`optics_source_mode` 默认 `true`）毫秒级预览，并在合成时统一渲染胶片与 RAW 白平衡解码。
  - 将「⚡ 原图快调 / 渲染胶片 / 重置」合并为随子页内容滚动的 `attachOpticsHeaderTo()` 顶条（向上滚动自然隐藏），常规抽屉限高放宽至 `248dp`；`LrSubBar` 新增 `setModifiedFlags()` 为已修改子页点亮强调色指示圆点。
  - 保留 SPK 原生 `g_result` 缓冲实现 `commitViewOrRender()` / `reapplySpkViewOnly()` 视图层与局部蒙版零重渲复用；抽离 `commitOpticsToFilmEngine(boolean)` 修复点击 `opticsApplyBtn`（「渲染胶片」）被 `shouldUseOpticsDraft()` 拦截无反应的问题，并同步「渲染胶片 ↔ 已合成」状态与 Toast 反馈。
- **紧凑高透「灵动悬浮直方图」（[`HistogramView.java`](app/src/main/java/app/spektralab/ui/HistogramView.java)）与全局 ~88% 磨砂玻璃菜单**：
  - 展开态尺寸缩减为 **`104×38dp`**（面积减半），改为 `0x5E101016` 高透暗色毛玻璃底板与半透 RGB 轮廓；支持单击折叠为 `36×24dp` 实时波形+裁切警示胶囊、按住拖拽四角磁吸停靠（`applyHistogramLayout` 自动避让顶部徽章与右下角按钮并持久化 `histogram_collapsed` / `histogram_corner`）、拖动滑杆淡化至 `0.48` 透明度与裁剪隐藏。
  - 在 `LrTheme` 新增 `BG_SHEET_GLASS` / `BG_BAR_GLASS` / `BG_CARD_GLASS` / `topRoundedGlassSheet`，释放竖屏画布底部裁剪并将抽屉与弹窗统一为 ~88% 不透明暗室磨砂玻璃；在 `beginDragFocus()` 中固定 `dragPhotoLift = 0` 并淡出外围抽屉壳层（拖动中屏蔽 `refreshOpticsModeBar()` 重排），避免拖动滑杆时照片下移被遮挡。
- **交互重构与多图 / 持久化稳定性修复**：
  - **画布右下角改为单击切换按钮（`comparePill`）**：移除 `↔` 短按分屏与长按看原图冲突手势，重构为「看原图」↔「恢复胶片 / 恢复效果」单击切换胶囊；修复 `setOriginalVisual(boolean)` 在新版胶片浏览器下因 `originalAction == null` 提前返回导致 `CompareView.standIn` 锁死的隐藏缺陷，同步更新 `opticsDraftLoop()`、`commitFilmStrength()` 与竖屏底边距适配。
  - **冲印「胶片强度」异步丝滑混合**：拖动期间仅刷新数值（支持 SPK / FOTU 双引擎与内联强度），松手后由 `commitFilmStrength()` 在后台线程混合像素（缓存扩至 `16.8MP`，大图走 256 行分带）；`spkSourcePixels()` 补全 `renderMutex` 锁并修复 `captureLook()` / `applyLook()` / `SHARE_DEFAULTS` 遗漏 `filmStrength`（`"fs"`）；为全量 `rangeRow` 补齐点击数字精准输入。
  - **修复多图导入切换照片时胶片页显示/渲染上一张缩略图**：新增 `frameLoading` 门控并在 `loadImage()` 更改 `sourceUri` 与 `applyLook()` 前立即终止旧预取、关闭旧 `session`、清空像素与货架缓存；全链路绑定不可变 `(Uri, epoch, session, rawPath)` 快照并守卫 `loadRawImage()` 回调；`privateCopy()` / `getFilePathFromUri()` / `tryHealFrameUri()` 加入 URI 哈希防同名碰撞。
  - **修复图库编辑记录重启丢失**：引入 `editorFrameLoaded` 门控防止冷启动空状态覆写已保存 `Look`，`onPause()` 改为同步 `commit()` 落盘，`scheduleUndo()` 联动持久化，补全 `isLookModified()` / `hasFrameEdited()` 与 RAW 成片缩略图保护，并新增 `tryHealFrameUri()` 本地拷贝自愈。
- **暂时隐藏前端「自动曝光 / 原图提亮」入口并完整保留底层模块**：
  - 新增静态开关 `ENABLE_AUTO_EXPOSURE_UI = false`（位于 `MainActivity.java` `meterMethod` 旁），暂时隐藏「胶片与相纸」顶栏测光 / `AUTO` 按钮（`meterChip`）与「光学 → 亮度」/设置页中的「原图提亮 · 自动」（`rawAutoBright`）控件，并屏蔽非 RAW 照片套用历史残留自动曝光参数。
  - **底层自动曝光模块完整保留**：`showMeterPicker()`、`setMeterMethod()`、`refreshMeterChip()`、`METER_IDS` / `METER_NAMES` / `METER_NOTES`、`rawAutoBright`、`refreshOriginalView()`、`SpektraLabEngine.setSourceDisplayEv()` 以及原生 `auto_exposure` / `auto_exposure_method` 链路均保留不动，后续完善后可将 `ENABLE_AUTO_EXPOSURE_UI` 设为 `true` 或替换算法。
- **前端核心控件轻度模块化拆分**：
  - 将 `DialBar`（含 `Ticker`）、`CompareView`、`HistogramView`、`CappedScroll`、`LrFilmBrowserView`、`LrOpticsPreview` 等抽离为 `app/spektralab/ui/` 下共 14 个独立 `public` 类，为 `MainActivity.java` 显著减重且保持纯代码 UI 零 XML / 零 `R.*`。

### `v1.7.4t-lr2`（`versionCode = 841`）
- 完成基于上游 `v1.7.4t`（`b17e73b`）的 Lightroom Mobile 风格 UI 重构与 8 项审查修复：按日期分组图库与多选全选、跟手抽屉手柄与底栏上滑展开、四点可缩放交互式径向局部蒙版（`LocalSpotOverlay`）及 JSON/撤销补全、顶栏快捷切图胶囊与 `⋯` 菜单、分组卡片设置页与 3 套实时强调色、4 档/1:1（最高 `8192px`）预览清晰度与 `16×` 缩放，以及 Windows 纯 UI 构建脚本 `build-ui-apk.ps1`。
