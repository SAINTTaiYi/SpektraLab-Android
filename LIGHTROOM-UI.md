# SpektraLab for Android · Lightroom Mobile 风格 UI 增强版（v1.7.4t-lr2.1）

本分支（`feat/lr-ui-v2`）在 `v1.7.4t-lr-ui` 与 `v1.7.4t-lr2` 的基础上持续深化打磨，引入 Lightroom Mobile 竖向胶片分类浏览、原图快调引擎、灵动悬浮直方图与全局磨砂玻璃浮层交互，同时完整保留 **SpektraLab-Android `v1.7.4t`** 原版双光谱胶片引擎与全部后期能力。

> **上游基线**：基于 [`SAINTTaiYi/SpektraLab-Android`](https://github.com/SAINTTaiYi/SpektraLab-Android)（commit `b17e73b` / tag `v1.7.4t`）  
> **当前版本**：`1.7.4t-lr2.1`（`versionCode = 846`）  
> **修改范围**：仅 Android UI / 交互层与 Windows 构建脚本；C++ / Vulkan / Halide 引擎及 `CC BY-SA 4.0` 光谱数据未改动  
> **公开源码仓库**：<https://github.com/waisiwei17/SpektraLab-Android>  
> **架构与维护手册（供开发者与 AI 阅读）**：详见 [**`MAINTENANCE.md`**](MAINTENANCE.md)  
> **开源协议**：`GPL-3.0-or-later`（详见 [LICENSE](LICENSE) 与 [AI-NOTICE.md](AI-NOTICE.md)）

---

## 直接下载可安装 APK（v1.7.4t-lr2.1）

- **GitHub Release 页面**：<https://github.com/waisiwei17/SpektraLab-Android/releases/tag/v1.7.4t-lr2.1>
- **APK 直链下载**：[`SpektraLab-1.7.4t-lr2.1.apk`](https://github.com/waisiwei17/SpektraLab-Android/releases/download/v1.7.4t-lr2.1/SpektraLab-1.7.4t-lr2.1.apk)
- **架构与系统要求**：`arm64-v8a`，Android 7.0+（`minSdkVersion 24` / `targetSdkVersion 36`，`versionCode = 846`）
- **安装提示**：使用本地调试签名证书（`CN=SpektraLab UI Dev`）进行 v1/v2/v3 签名；若此前安装过官方原版签名包，请先卸载原版再安装；若此前安装的是同一签名生成的 `v1.7.4t-lr-ui` / `v1.7.4t-lr2` 及测试版则可直接覆盖升级。

---

## v1.7.4t-lr2.1 更新说明（2026-11-29）

本次发布汇总整合自 `v1.7.4t-lr2` 以来的全部 UI 重构、交互打磨与稳定性修复：

1. **Lightroom Mobile 风格竖向胶片分类浏览器与预设页（[`LrFilmBrowserView.java`](app/src/main/java/app/spektralab/ui/LrFilmBrowserView.java)）**：
   - 将原横向胶片卡片条重构为 LR 风格 **「分类 / 全部 / 预设」** 竖向浏览界面：
     - 一级「分类」采用左方图 + 标题 + 数量 + 右箭头竖向卡片布局，首项「全部」默认以 `CineStill 800T` 为代表图标，第二项为「色彩」，其下接黑白、反转、电影及各胶片厂牌，点击丝滑推入二级竖向胶片列表（顶部带 `‹ 返回分类`）。
     - 在胶片列表再次点击当前已选胶片，可直接在行下原地展开/收起 **内联「胶片强度」滑杆**。
     - 「预设」标签支持直接浏览应用「电脑版基准」与已保存用户预设，或点击右上角 `+ 保存当前`。
2. **光学「原图快调」引擎、SPK 视图层零重渲与可滚动顶条（[`LrOpticsPreview.java`](app/src/main/java/app/spektralab/ui/LrOpticsPreview.java)）**：
   - 新增独立多线程 CPU 预览引擎（`860px` 拖拽 / `1600px` 停手双档源像素缓存 + 双缓冲 `Bitmap`），支持相机曝光、线性白平衡、曝光/高光阴影/黑白场、5 通道三次样条曲线、8 色域 HSL、4 区色彩分级、暗角、局部径向蒙版与纹理/锐化的毫秒级预览；只要已导入照片即可先调原图再选胶片。
   - **「⚡ 原图快调 / 成片直调」** 切换胶囊与「渲染胶片 / 重置」合并为随子页内容一起滚动的顶部状态条，向上翻阅调参时自动滑出让出完整视野，常规抽屉限高提升至 `248dp`；同时在 `LrSubBar` 二级胶囊下方新增已修改子页强调色圆点指示。
   - 保留 SPK 引擎渲染后的原生 `g_result` 缓冲实现视图层零重渲复用（~20ms）；修复在「光学 → 原图快调」调整后直接点击 **「渲染胶片」** 无反应的问题，一键直达 SPK/FOTU 胶片成片合成并实时更新「渲染胶片 ↔ 已合成」状态与提示。
3. **紧凑高透「灵动悬浮直方图」与全局 ~88% 暗室磨砂玻璃操作菜单**：
   - **灵动悬浮直方图（[`HistogramView.java`](app/src/main/java/app/spektralab/ui/HistogramView.java)）**：尺寸缩小至 **`104×38dp`**（较旧版 `148×54dp` 占地面积减半），采用高透暗色毛玻璃底板（`0x5E101016`）与半透发光 RGB 轮廓；支持**单击一键折叠为 `36×24dp` 迷你实时波形胶囊**（含过曝/欠曝角标点）、**单指按住拖拽磁吸画布四角避让主体**（自动避开顶栏徽章与右下按钮并持久化记忆），拖动滑杆时自动淡化至 `0.48` 透明度、裁剪模式自动隐去。
   - **~88% 不透明度微透磨砂玻璃菜单**：放开竖屏画布底部裁剪并将工具抽屉、底栏、二级胶囊栏及全部底部弹窗统一为 ~88% 不透明暗室磨砂玻璃质感（带顶部微光描边），并在拖动滑杆时固定画布不下滑、淡出外围抽屉壳层，照片全程不被遮挡。
4. **交互重构与多图 / 持久化稳定性修复**：
   - **右下角改为单击切换按钮（「看原图」↔「恢复胶片 / 恢复效果」）**：移除原 `↔` 按钮混合短按分屏与长按看原图引起的无响应与状态反转缺陷，改为单手轻点即刻切换纯原图/胶片模拟（保留内存成片缓存零耗时切回，兼容 SPK、FOTU 与原图快调）。
   - **根治「冲印 → 胶片强度」拖动卡顿并补全持久化**：拖动期间仅丝滑刷新百分比（支持 SPK / FOTU 双引擎及内联强度），松手后后台异步混合；修复 `Look` 恢复与分享遗漏 `filmStrength` 问题，并为全量 `rangeRow` 补齐点击数字精准输入。
   - **修复多图导入切换时胶片选择页显示/渲染上一张照片缩略图**：引入 `frameLoading` 互斥门控，并在切图修改 `sourceUri` 前立即停止后台预取、清理旧 `session` 与像素缓冲，全链路绑定不可变 `(Uri, epoch, session, rawPath)` 快照并增加 URI 哈希防同名文件覆盖。
   - **修复图库编辑记录重启丢失**：引入 `editorFrameLoaded` 门控防止冷启空状态覆写已保存 `Look`，`onPause()` 改为同步 `commit()` 落盘，`scheduleUndo()` 联动持久化，补全非胶片修改判定及 `tryHealFrameUri()` 临时 URI 本地自愈。
5. **暂时隐藏前端「自动曝光 / 原图提亮」入口（保留完整底层模块）**：
   - 鉴于当前自动曝光策略仍在调优，通过 `ENABLE_AUTO_EXPOSURE_UI = false` 暂时隐藏「胶片与相纸」顶栏测光 / `AUTO` 按钮（`meterChip`）与「光学 → 亮度」/设置页中的「原图提亮 · 自动」（`rawAutoBright`）入口，并屏蔽非 RAW 照片历史测光残留；**底层测光/自动曝光代码模块与 RAW 线性显影基线已完整保留**，后续版本完善效果后可随时重新启用（详见 [`MAINTENANCE.md`](MAINTENANCE.md)）。
6. **核心 UI 控件模块化拆分**：
   - 将 `DialBar`（含 `Ticker` 拨盘音效）、`CompareView`（最高 `16×` 缩放对比画布）、`HistogramView`、`CappedScroll`、`LrFilmBrowserView`、`LrOpticsPreview` 等抽离为 `app/spektralab/ui/` 下共 **14 个独立 Java 类**，大幅精简 `MainActivity.java` 并保持纯代码构图零 XML/零 `R.*`。

---

## v1.7.4t-lr2 审查修复与丝滑交互升级清单

### 一、代码审查与关键 Bug 修复
1. **修复局部蒙版（`局部` 页签）状态丢失与无法撤销问题**：
   - 将 `spotOn`、`spotX`、`spotY`、`spotR`、`spotEv` 完整纳入 `Look`、`captureLook()`、`applyLook()`、`defaultLook()` 及会话/预设 JSON（`spon`/`spx`/`spy`/`spr`/`spev`），确保切换照片、重启应用、保存预设、复制粘贴参数及 400 步撤销均能无损保留局部曝光蒙版。
2. **修复批量导出后台线程触碰 UI 风险**：
   - 将 `applyLook()` 中的 `refreshLocalPanel()` 移入主线程 `Looper.getMainLooper()` 保护块内，避免后台线程批量导出调用 `applyLook()` 时触发 `CalledFromWrongThreadException`。
3. **修复双指缩放手势全局劫持问题**：
   - 限定 `dispatchTouchEvent` 的画布双指缩放仅在编辑器画布活跃区域（`!libraryOpen && !settingsOpen && !negMode && curveStage == null` 且触点位于画布内）生效，不再误拦截图库滚动、设置页、曲线/HSL 浮层及底部抽屉的多指触摸。
4. **修复图库缩略图主线程缩放掉帧与异步读写竞态**：
   - 将 `persistLibThumb` 中的大图 `createScaledBitmap` 移至后台单线程合并队列（`pendingLibThumbs` 自动合并连续渲染请求），采用 `.tmp` 临时文件 + 原子重命名避免读写冲突，并通过 `LrLibraryView.putLiveThumb` 实时直写内存 LRU 与在屏卡片，消除返回图库时的旧图闪烁。
5. **修复系统返回手势（含 Android 15 预测返回）层级异常**：
   - 在设置子页（外观、语言、关于、许可）按系统返回键先退回设置主页而非直接关闭整个设置；在编辑器收起抽屉状态下按返回键直接退回图库，不再被隐藏子页静默吞掉。
6. **修复「边框」页签遗留 `‹ 返回` 入口与子页重置丢失**：
   - 将片边、日期、印刷框、画框四个二级页顶部统一替换为带独立「重置」的 `sectionHead`，移除会跳回旧版双卡入口的遗留返回按钮，并在切换主工具或导入新图时记忆当前边框子页；画布拖拽日期严格限定在「边框 → 日期」展开态下生效。
7. **修复横竖屏旋转时底栏蓝色指示条错位与竖屏胶片网格展开 200ms 空等**：
   - `LrBottomBar` 新增 `onSizeChanged` 自动重算指示条坐标；竖屏展开胶片网格时跳过对已隐藏 `sourceBar` 的折叠等待，点击即刻零延迟展开。
8. **修复图库滚动复位、空状态双按钮重叠与 `RAW · 实况` 复合角标**：
   - 返回图库刷新列表时保留原滚动位置；图库采用 LIFO 优先解码当前视口缩略图；空图库隐藏右下角重复 `+` 按钮；同时包含 RAW 与动态视频的照片显示 `RAW · 实况` 徽章。

---

### 二、Lightroom Mobile 丝滑前端与设置页升级
1. **跟手拖拽参数抽屉 + 底栏上滑展开**：
   - 抽屉顶部横条支持**手指实时跟手下拉（带阻尼位移与透明度过渡）+ 快速轻扫收起**；当抽屉处于收起看大图状态时，在底部六段主导航栏任意位置**向上轻扫**即可直接展开对应工具面板，全程配备细腻线性马达轻触反馈。
2. **四点可缩放交互式径向蒙版 + 一键暗房预设（「局部」页签）**：
   - [LocalSpotOverlay.java](app/src/main/java/app/spektralab/ui/LocalSpotOverlay.java) 在虚线圆环上下左右新增 **4 枚缩放控制点**，拖动圆环边缘即可直接在照片上实时缩放蒙版半径并渲染柔光遮罩提示，双击圆心一键回中；面板顶部新增「中心提亮 / 主体聚光 / 天空压暗」三枚快捷胶囊。
3. **编辑器顶栏快捷切图胶囊与 `⋯` 调色菜单**：
   - 多图导入时，顶栏品牌名旁自动浮现 `当前 / 总数 ▾` 胶囊，点击即可呼出**底部横向胶片快切抽屉**（支持上一张 / 下一张与缩略图直达），竖屏无需退回图库即可无缝换片。
   - 右上角 `⋯` 升级为 **Lightroom 风格快捷菜单**（支持**复制当前调色参数**、**一键粘贴调色参数**、批量套用、预设库、直方图开关、导入与设置；长按 `⋯` 可直达设置）。
4. **Lightroom 深色工作室分组卡片设置页 & 实时强调色切换**：
   - 将打开/关闭设置的 800ms 克莱因蓝/橙色块擦除替换为 **220ms 丝滑侧滑推入转场**，子页面进出具备方向感平移动画。
   - 全部设置项重构为 `#0B0B0D` 深空底色上的 `#1C1C21` **圆角内嵌分组卡片**，修复顶栏「完成」按钮垂直偏位，并新增：
     - **工作室强调色实时切换**（`LR 经典深空蓝 #3897F0` / `暗房安全灯暖珀橙 #F59E0B` / `纯净钛银冰蓝 #7DD3FC`，无需重启即时全局生效）
     - **编辑预览清晰度四档调节**（`标准 2048px` / `高清 3072px 默认` / `超清 4096px` / **`原图无损 1:1`** 最高直达 `8192px` / 50MP+，修复原版导入普通图片固定缩至 `1024px` 导致放大发糊的问题，并将双指放大倍率提升至 `16×`；编辑器右上角 `⋯` 菜单也可随时切换）
     - **图库网格密度**（3 列标准 / 4 列紧凑）
     - **进入编辑时抽屉状态**（默认收起看大图 / 默认展开 / 记住上次）
     - **全局触感震动反馈开关**
5. **图库按日期分组一键全选**：
   - 图库进入多选模式后，每个日期分组标题右侧自动显示「选本组 / 取消本组」，一键勾选当天导入的全部照片。

---

## Windows 构建与打包方法

在仓库根目录执行 [`build-ui-apk.ps1`](build-ui-apk.ps1)：

```powershell
# 1. 仅校验 Java 编译与资源打包
.\build-ui-apk.ps1 -DexOnly

# 2. 基于根目录 base-official.apk 完整打包签名可安装 APK
.\build-ui-apk.ps1
```

打包完成后，可安装 APK 输出在：
`app\build\SpektraLab-ui-signed.apk`（`versionName = 1.7.4t-lr2.1`，`versionCode = 846`；根目录同步提供 `SpektraLab-1.7.4t-lr2.1.apk`）

---

## 许可与致谢声明（GPL-3.0-or-later）

- 本衍生修改基于 [`SAINTTaiYi/SpektraLab-Android`](https://github.com/SAINTTaiYi/SpektraLab-Android)（commit `b17e73b` / `v1.7.4t`），仅针对 UI/交互层与 Windows 构建脚本进行修改与增补，未改动原始许可证、声明文件及应用内「开源许可」入口。
- 依据 `GPL-3.0-or-later` 与 [AI-NOTICE.md](AI-NOTICE.md)，本分支及对应二进制分发物的完整源代码应随分发一并公开于：<https://github.com/waisiwei17/SpektraLab-Android>。
- 光谱模型、胶片/相纸配置文件等资产保留原作者（Andrea Volpato、Hanze Qiu、MUAStudio Inc. / Fotufilm）各自原始开源/知识共享协议（`CC BY-SA 4.0`、`Apache-2.0`、`GPL-3.0-or-later`）。
