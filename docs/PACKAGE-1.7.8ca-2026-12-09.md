# 1.7.8ca / 1004 — 暗房导出灵动岛（2026-12-09）

## 交付

| | |
|---|---|
| 版本 | `versionCode 1004` / `versionName 1.7.8ca`（两棵树 manifest 已同步） |
| 包 | `/sdcard/Download/SpektraLab-1.7.8ca-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk` |
| 大小 | **30,690,181 B** |
| SHA-256 | **`92c30556a28fa4f974a9440ef90548f0a5912f3d7520dd1006c10b8eef9f43c5`** |
| classes.dex | 2,027,756 B，md5 **`fd09ee77a8e2ab6dc3edbc1c78d0e73d`**（包内与 `app/build/dex/` 逐字节相同） |
| 引擎 | `libspektrafilm_engine.so` 2,956,000 B，md5 **`89d7c1b6f5e77e3bc9849df69aa8ab69`**（包内与 staging 相同） |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 1003） |
| 对齐 | `zipalign -c -P 16 4` 通过 |
| 门禁 | audit 9 条全绿（swallowed **467 < 490**）；contract-tests **19/19** |
| 备份 | `~/spk-debug/dev-1004.apk`（注意：1003 的 dev 包已被 `build-apk.sh` 覆盖，没有留下） |

## 做了什么

新增 `app/src/main/java/app/spektralab/ExportIsland.java`（约 1,900 行，纯自绘 `View`），
并在 `MainActivity` / `ExportService` / `spektralab_jni.cpp` 接线。

### 四种形态（照原型 1:1）
- 收起：单张 `214×36dp`、批量 `228×36dp`，圆角 22dp，左侧 22dp 缩略图（竖向扫描线 + 5.5dp 呼吸点）、
  批量时后面一张错位叠卡 + `03/08`，右侧 18dp 环（stroke 1.8）+ 等宽百分比；完成时环换 ✓ + `已保存` / `8/8 完成`。
- 展开单张：`364×224dp`，52dp 显影扫描缩略图（右灰左彩、1.5dp 发光交界线、完成 sheen）、
  标题 / 规格 / 22sp 百分比 / ETA、四段管线 + TILE、3dp 条 + 白点、两枚 36dp 按钮。
- 展开批量：`364×306dp`，计数、聚光条、8 格队列（完成 ✓ / 当前 accent 框 + 2.5dp 条 / 排队灰 34%）、
  分段总条（**一格一张**）、暂停 / 取消。
- 完成 / 停止 / 失败三套按钮与文案。

### 真实数据，不是时钟
- 第一引擎：`Session.progressTick()`（`spk_progress_tick_read` 的 lock-free 原子量：fired/total、band/bands、cancelled、done）
  + `Session.stageSnapshot()`（seqlock 节点名）。
- 第二引擎：`FotuFilm.progress()`（phase / done / total）。
- **四段标签由节点名映射**：`export.*` → 01 DECODE；`film_*` → 02 DEVELOP；
  `print_*` / `contrast_mask` → 03 BAND；`print_output` / `cctf` / `hue_correct` → 04 ENCODE。
- 百分比只前进、不跳回；没有可计量的单位时（开会话 / 编码）在它自己的切片里推进并封顶，
  等真实事件到达才越过去。ETA 由已用时间与外推得出，永远写「约」。
- 通知镜像：`ExportService.progressPct`，Android 16 用真实进度条 + `shortCriticalText`，
  HyperOS 的 `textInfo.title` 用百分比。

### ★ 修掉的一个前置 bug
`Session.nativeProgressTick` 从引擎长出原子量的那天起就**只有 Java 声明、没有 JNI 实现**，
每次调用都抛 `UnsatisfiedLinkError`，被 `catch (Throwable) { return null; }` 吞掉 ——
本岛若直接调用会永远读到 null。已在 `spektralab_jni.cpp` 补 6 行转发（`nm -D` 可见
`Java_app_spektralab_engine_SpektraLabEngine_nativeProgressTick`）。

### 交互
- 点收起态 → 460ms `PathInterpolator(0.32,0.72,0,1)` 展开；点展开态非按钮区、或点屏幕任何其他地方
  （`Activity.dispatchTouchEvent` 里判断，**不消费事件**）→ 收起。
- 岛外触摸穿透：`View` 按最大卡面测量，`onTouchEvent` 在壳外返回 false。
- 批量完成一帧：340ms `1 → 1.045 → 1` 轻弹。
- 批量暂停：**只在帧边界**（`BatchRun.paused`，200ms 轮询），文案「将在本张冲洗完成后暂停」——
  `exportJpeg` / `fh_process` 是单次阻塞调用，中途停不了。
- 批量导出不再弹出全屏进度面板：sheet 直接 dismiss，`exportProgressOverlay` 保留构建但 GONE
  （行数据仍给汇总用）。

### 两个自绘层的真坑（都已被离屏渲染抓到）
1. **`Paint.setColor` 自带 alpha，`setAlpha` 会覆盖它**：`0x14FFFFFF`（8% 白）被 `setAlpha(255)`
   画成实心白按钮，把「收起至后台」的字盖住。全部改成 `mulA(color, a)` 把层 alpha 乘进颜色。
2. **展开宽度不能信 `getResources().getDisplayMetrics()`**：离屏/非全屏窗口下它给出 75px，
   卡片被画成一根 23dp 的竖条。改成 `onMeasure` 记录父容器给的 `roomPx`。

## 验证

- **13 张离屏真控件渲染**（`app_process` + 包内真字体/真 `Archive`，393×852@3.25，
  输出 `/sdcard/Download/islandshots/`）：单张收起/展开/完成/sheen、批量收起/展开/完成/30 帧窗口、
  浅色×2、深色×2。逐像素量化过壳 bbox、阴影梯度（250→198→0 平滑）、按钮底色、分段条填充。
- 探针源码 `~/spk-debug/tmp` 流程：`javac` 全量 → `d8` → `chmod 400` → `app_process`；
  产物不含 `IslandProbe`（包内 `strings` 命中 0）。
- `zipalign` / `apksigner verify` / `aapt dump badging` 全过。

## 未验证（要在真机上点一次）

- 460ms 形变的观感、16ms ticker 在 120 Hz 上的流畅度、展开时画布手势是否被误吃。
- 居中挖孔屏：`uiRoot` 已吃 `systemWindowInsetTop`（含 cutout），岛贴在状态栏下方居中；
  「包裹挖孔」在 App 内做不到（那在系统状态栏区域），系统级由前台通知的 Live Updates 承担。
- 批量暂停 / 继续 / 取消的真机链路；`stopBatchExport` 后 `islandFinish` 的文案。
- HyperOS 焦点通知与 ColorOS 流体云的百分比显示（需系统授权/白名单）。
- fotufilm 导出**无法中途停止**：取消只在渲染（`fh_process` 返回）后生效，写文件阶段忽略。

## 已知边界

- 队列条最多 8 格，超过 8 张时窗口跟随当前帧（`qOff = current-1-3`）。
- 分段总条一格一张，30 张以上间距收到 1dp；120 张以下仍可读。
- `TILE x/y` 只在引擎确实在分带时出现（`bands > 0`）；没有时显示节点名缩写。
- 完成态单张：收起 12 秒后自动退场；批量等「完成」。
