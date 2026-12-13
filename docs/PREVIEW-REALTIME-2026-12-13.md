# 实时参数预览管线重构（2026-12-13）

改动范围：**只动实时预览的调度、缓存、尺寸与上屏**。没有动任何布局、滑杆样式、
页面导航、预设数据结构；导出路径一行没改（见「导出回归」）。

## 一、新的五层（对照任务书）

### 1. 管线分段脏标记缓存（Dirty-Stage）
引擎侧本来就分四个语义层：`spk_set_params` 的 shoot 层（丢负片缓存、重显影）、
print 层（`spk_reprint`，复用负片）、view 层（`copyArgbRange` 内的逐像素光学层，
不经过引擎），以及 SetupCache（胶片/相纸 profile 表）。
本次把它们接到一条明确的判定上，而不是新增第二套缓存：

| 层 | 谁在重算 | 什么时候 |
|---|---|---|
| 负片（shoot） | `spk_render` 全链 | 只在该层字段真的变了（引擎自己判定） |
| 印片（print） | `spk_reprint` | 只发变了的那几个键（`deltaFor` 账本） |
| 光学（view） | `copyArgbRange` | delta 为空时**不渲染**，只重读引擎结果（8 ms） |
| 表（setup） | `SetupCache` | 换胶片/相纸才重解 |

关键修正：`preview_long_edge` 现在**只有 live 车道会发**（`liveParamEdge`），
货架卡片（384）和分叉出去的导出会话（0）不再把画布的 live tier 冲掉。
原来一张卡片会让下一帧 live 重建 tier image + 重渲缓存负片。

### 2. 自适应拖影分辨率（PreviewFlow）
新文件 `app/src/main/java/app/spektralab/PreviewFlow.java`（纯逻辑，无线程无视图）：

- 档位 `{0.55, 0.70, 0.82, 0.92, 1.00}` × **视口 1:1 像素**（`stageViewportEdge()`，
  短边地板 720 px，上限仍是 `previewEdge()`）。
- `emaRenderMs` = 最近帧真实端到端耗时（参数发出 → 像素可读）的 EMA（0.65/0.35，
  单帧钳 220 ms，只采「拖动帧且非 reuse」）。
- 阈值：≤18 ms 升档、>34 ms 降档、中间保持；**需要连续两帧同向**才动，防抖。
- 拖动边量化到 **120 px** 并 8 对齐 —— 一次光标微动不会改数字；改了就是
  `spk_set_params` 重建 tier（`preview_long_edge`），所以必须粗且粘。
- `interactiveClean()`：这一帧是 1.00 且没过 glow/画框 → 松手可以完全跳过精修。
- 换照片（`loadImageFor`）`reset()`；FOTU 有独立实例（`previewFlowFotu`）。

### 3. Latest-Wins 单槽 + 松手精修可打断
- `AtomicInteger liveSlot`：每次请求与每次 cancel 都 ++；工作线程在
  **取锁前 / renderBegin 之后 / UI 回帖**三处核对，旧帧直接丢，不排队。
- JNI 侧 `g_live_generation`（`beginLiveGeneration`）：`nativeCopyArgbRange`
  在进入 view 层前记一次、出来后再核一次，变了就 return 0（Java 当「放弃」，
  不当失败）。这是 native 侧的同一句话：旧参数集的像素一个都不往 Java 送。
- 松手：`scheduleReleaseRefine()` —— 90 ms 防抖后 `renderImage(refineEdge())`；
  `gestureDrewFrame` 保证没拖过滑杆的点击不触发；新按下（`onGestureDown`）
  立刻取消并 ++slot，精修不会挡住下一轮拖动。

### 4. 零闪烁双缓冲 + 亚像素 + 交叉淡入
- 实时帧的 Bitmap 改为 **3 槽轮转**（`reuseLiveBitmap`/`reuseLiveFramed`）：
  前台正在画、工作线程正在写、再留一个；第三个回了才进空闲表。
  旧路径每帧 `createBitmap` 4.6–12 MB。
- 上屏只有一次引用赋值 + `setAfter`，从不 `clear`、不闪白。
- `CompareView.crossFade(from, 60ms)`：只有 `from < 0.85 × to` 才淡入，
  画在 `onDraw` 最末（不压新帧的 tag/grid/水印），再按下立即断。
- 两帧共用同一 `dst`（`drawFit` 的结果只由位图的长宽比与视口决定，
  而拖动帧与精修帧**比例相同**——同一会话同一 crop），所以不存在 1 px 位移。

### 5. 热路径零分配
- 每帧 `newFrameBitmap` → 3 槽复用（唯一重建时机：尺寸或 P3 变）。
- 画框合成 `Bitmap.createBitmap` → `reuseLiveFramed`。
- 请求路径的 `liveLog("request ok")` 改成 4 s 节流（原来每次 onProgress 一行）。
- 仍保留但**没有改动**的两处：`nativeCopyArgbRange` 的 `tmp` 与 `curve`
  （每次 8–30 ms 的拷贝里各一次小分配，属 JNI 内部，不在 Java 热路径上）。

## 二、导出回归（硬判据）

- `fx_test` Z50 NEF：`913ed9890ef57520`，mean 77.03/90.02/86.64 —— **未变**。
- 导出链路上的唯一交叉点 `applyParamsTo`：`liveParamEdge` 为 0 时行为与原来
  逐字段相同（导出/货架走的是 `0`，等于「不发 preview_long_edge」——原来它们
  发的是自己的尺寸，只是现在不会再去冲 live tier）。导出会话是独立 `openSession`，
  本来就发全量键。
- `nativeCopyArgbRange` 的 generation 门只在 live 流程里被 ++；导出走
  `nativeRenderBegin`+`copyArgbRange` 时该代数不动，`== was_generation` 恒成立。

## 三、门禁与验证

| 项 | 结果 |
|---|---|
| `python3 scripts/audit.py` | 9 条规则全绿（swallowed 488 < 490） |
| `tools/contract-tests/run.sh` | 19/19 |
| `tools/regress.sh`（Z50） | `913ed9890ef57520` ok |
| `FlowProbe`（JVM，PreviewFlow 单测） | 14/14 PASS（起步 100%、单帧不动、连两帧降档、持续快回 100%、地板 55%、静止恒 1.0、clean 语义、淡入阈值） |
| `build-dex.sh` | 0 error，classes.dex `ca04d8e7e4e064e6b42d5e89fff36430` |
| `check-libs.py` | 11 libraries, every DT_NEEDED resolves |
| `check-apk-assets.py` | 67 SPIR-V |
| `apksigner verify` / `zipalign` | v2+v3 true / ok |
| 包内 dex 与 build 目录 dex | md5 相同 |
| 包内 engine .so 与 staging | md5 相同（`3f7053a1…`） |

## 四、开关（回归时逐项关掉即可对照）

`SPK_PREVIEW_ADAPTIVE=0`（固定 448/800 老尺寸）、`SPK_PREVIEW_LATEST_WINS=0`
（不按 slot 丢帧、不做 native 门）、`SPK_PREVIEW_RELEASE_DEFER=0`（松手立即
渲染，不等 90 ms）。

## 五、诚实边界

- **未装真机。** 90 ms 防抖的观感、60 ms 淡入、`dispatchTouchEvent` 与两指
  捏合/长按的共存都只能实机验。
- 拖动的机械上限仍是引擎那几十毫秒的印片：`interactiveScale` 只能决定它画
  多少像素，不能让它变快。真正「零松手二次刷新」要求某台机器全程稳在 1.00——
  旗舰上轻量参数（光学页、曝光/对比/白平衡）走的是 view 层或 print 层，可以做到；
  颗粒/光晕这类 shoot 层参数在拖动里仍会触发一次重显影（分辨率已随档位降低）。
- 交叉淡入只覆盖「低倍率 → 精修」这一种跳变；引擎自身的换 session/换胶片
  仍是硬切（那不是同一条管线的两帧）。
