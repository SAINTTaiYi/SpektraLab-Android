# PACKAGE 1.7.8dc / 1032 — 真进度开屏 + A–F 预载

日期：2026-12-10 17:20 +08
来源：1.7.8da 开屏之后，用户问「进度条是真的在预载资源吗」，并批准 A–F 全做。
交付：`/sdcard/Download/SpektraLab-1.7.8db-arm64-v8a.apk`（= `SpektraLab-dev.apk`），**本地包，未安装、未发版**。

## 一、交付

| | |
|---|---|
| 版本 | **1032 / 1.7.8dc**（两棵树 manifest） |
| 大小 | **30,780,371 B** |
| SHA-256 | **`ef4ab64766a62755e50fc821caccba109ec1b71f9d64ba5542586b456b044fd8`** |
| `classes.dex` | 2,102,264 B，md5 **`af7a3d36b7452e2ec47bc807ab16f135`** |
| 签名 | v2 + v3，v1=false，证书 `ecb8a401…`（可覆盖 1030） |
| 原生 | 11 个 `.so` 与 1030 逐字节相同（engine `622d5071…`、fotu host `1e6532d1…`）；未改引擎 |
| 资源 | 仅 `tools/i18n/en.tsv` 新增 4 条；`Inter-ExtraBold.ttf` `551a0c39…` 未变 |

## 二、开屏进度条：设计曲线 → 三项真实任务（按剩余工作分配份额）

**结论先说：1.7.8da 之前的百分比大部分不是资源加载**，只有「资源树拷贝 n/N」和「备表 n/N」两个真闸门；热启那 1.25 s 是设计曲线。

本版把时间轴整个拆掉，改成 **3 个任务**，而且 **份额不是固定的 45/20/35**——第一版 1.7.8db 装上就暴露了你截图里的问题：16/57 张表时已经 67 %。原因是 assets 45 % + engine 20 % 在表开始前就全算进去，已备的 16 张又按 28 % 计入。

现在：

- **只计本次启动真正做的工作**。`tablesBase = total − missing`，`tablesTask = 本次补的张数 / missing`；已在盘上的表不再当成绩。
- **份额 = 预估秒数占比**：`tTables = missing × 0.45 s`（实测 293–854 ms/张）、`tEngine = 0.7 s`、`tAssets` **只在拷贝真的开始时**计入（`文件数 × 0.0008 s`，最少 0.3 s）。`unpackBegin` 不触发（热启没有拷贝）就没有 assets 份额——不会再为了 30 ms 的检查跳到 60 %。
- 进度 = `wA·assets + wE·engine + wT·tables`；**未完成封顶 99**，`realDone` 后 100；700 ms 最短展示、360 ms READY、580 ms 上滑不变。
- **标签**：`正在备表 · 本次已补/本次缺`（你截图那台：`16/41`）；**副标**保留库总量：`FILM TABLES · 32/57 READY`。`missing==0` 直接 `暗房就绪`。
- 编译行 `[42ms]` → `[39%]`（真实百分比）。

**同一状态前后对比**（探针 frozen，都是「16 张已备 / 41 张要补」）：

| | 1.7.8db（1031） | 1.7.8dc（1032） |
|---|---|---|
| 百分比 | **67 %**（assets 45 + engine 20 + 16/57 的 9.8，动画中） | **39 %**（16/41 张表 + 引擎份额） |
| 首行 | 正在备表 · 16/57 | 正在备表 · **16/41** |
| 副标 | FILM TABLES · kodak… | FILM TABLES · **32/57 READY** |

样张 `SpektraLab-splash-1.7.8dc-tables.png`。

**冷启探针**（plan 5/57 → 2290 文件 → 52→57 张表 → 6 s finish）：

```
t=1    p=0  st=5 | 显影引擎 · fotufilmUnpack
t=130  p=0  st=5 | 显影引擎 · 343 / 2290
t=422  p=2  st=5 | 显影引擎 · 664 / 2290
t=3007 p=78 st=7 | 渲染管线 · vulkanProbe   ← 表已 57/57；探针不报 engine，缺它的份额
t=6034 p=100 ready=true | 暗房就绪 · darkroomReady
```

（探针的表从 52 开始，所以 53→57 是 5 张；assets 是模拟速率。）

热启：`plan(0,57)` 时 tables 份额为 0，assets 没有拷贝，只剩 engine 的 0.7 s；engine 报 1 后直接 100 → 700 ms 下限 → READY。**不会再有 45/20 的固定块在开头跳。**

## 三、A. Vulkan 引擎 + 小 canary 预热

`startBootWarm` 在资源树就绪后、备表之前调用 `warmEngineForBoot()`：

1. `ensureEngine()`（**新增 `ENGINE_CREATE_LOCK`**：启动预热与 restore 的导入可能同时要引擎，旧代码靠「看一眼是不是 null」并不能防两个引擎）。
2. 96×96 三灰阶 `Bitmap` → `openOpaqueBitmap` → **独立 session**（胶片/相纸取**恢复帧自己的那一对**（没有就 portra/endura），只发 stock id 与 `preview_long_edge 800`，不碰画布的 delta 账本）→ `render("live",96,96)` → 关掉。
3. `startCanaryProbe()` 本来就挂在 `ensureEngine` 末尾，这次它跟着在开屏里跑。

**实测**（Adreno 825，`warm_probe`，2048×1363）：

| | 冷 | 64px canary 之后 |
|---|---|---|
| `engine_create` | 142–195 ms | — |
| 首次 `open` | **707 ms** | **123 ms** |
| 首次 live render | **1145 ms** | **933 ms** |

⇒ 第一张照片大约省 **1.0 s**。

**边界**：如果 restore 的首帧正在渲染（`rendering || fotuBusy() || wbDecoding`），**跳过 session 预热，只保留引擎创建**——不为「下一张」去等「这一张」。preload 结果写 `boot.txt`：`preload: engine … ms` / `preload: engine session skipped (busy)` / `preload: engine session failed …`。

## 四、B. 首屏 6–9 张胶卷卡片

**这条不需要新代码，原来就有，本次只复核了它真的在开屏里启动**：`loadImage` 收尾 `uiHandler.postDelayed(this::ensureShelfQueue, 600)`（`MainActivity` 39233 附近），restore 的 `applyLook` 会把 `shelfEngine` 从帧的 `filmStock` 设成 `spk/fotu`，所以队列在开屏还剩约 1 s 时就开始跑，库页 reveal 时第一屏已经有图。`startPrefetch` 被 `rendering` 挡下时会自己重试。

**一个不能忽略的限制**：**新导入**的照片按设计是「中性货架」（`target == null → shelfEngine = ""`），选引擎之前一张卡片都画不出来——这不是预载能解决的，除非替用户选引擎，而那正是这个设计明确不做的。B 只对「恢复上次帧」成立。

## 五、C. 观片台前 6 张 700 px

`Library.prewarmTable(px, n)`：走**观片台自己的 `load()` / 同一个 LRU**（cache-first，重复调用只是 6 次 map 查询），在库页 reveal 后 **2.5 s** 铺前 6 张 700 px。约 3–5 MB，低于 48 MB 上限。放在 2.5 s 是为了不和第一张照片抢同一个 decode 池。

## 六、D. 颗粒库空闲预热

`+10 s` 后（库页已 reveal），若：上次恢复的帧是 **fotufilm 胶片** + **颗粒开** + 对应 `film_tiles_<id>_<records>.f32` 不在盘上（或 <13 MB），用 **2 线程**跑 `FotuFilm.prewarmGrain`，不弹 toast、不改状态行，只记 `preload: grain <id> rc=… ms`。正在渲染就 6 s 后重试，最多 3 次。`fh_prewarm_grain` 本身不拿 host 锁，所以不会挡渲染。

## 七、E. 导出面板 / 画框模板

做了两件低成本、真在首次打开时省时间的：

1. **导出面板首屏缩略图**：`prewarmExportThumbs()` 在 **+4 s** 用面板同一个 `dp(96)`、同一个 key（`uri|px`）把前 12 张读进它自己的 12 MB LRU。面板打开时这 12 格是 cache hit，不再逐张开文件解码。
2. **画框索引**：`+2.5 s` 后台跑 `FrameTemplate.all()`（`index.txt` + 5 份 `text.txt`），只读索引。

**没有做的，以及为什么**：

- **没有预解码画框 PNG**：最大一张 `film35` 的 `under+over` 是 2 × 4473×4078×4 ≈ **146 MB ARGB**，而且大多数启动根本不会打开画框面板；`FrameTemplate` 只缓存一张卡，预解码等于让每个用户为可能不用的功能付内存。
- **没有缓存 `ExportSheetV6` 的视图树**：它的 Host 把当前胶片/相纸/帧列表/片门都捕进闭包，跨照片复用会带陈旧状态；每次按当前选择重建是安全的那一边。

## 八、F. 相册扫描去重

`loadAlbum` 加 5 s 单飞：`albumScanRunning + albumScanAt`（**从上次扫描开始算 5 s**）。启动时库页、`onResume`、相册页会在两秒内各问一次，旧代码每次 `album: listed 119`；现在只扫一次，其余直接回当前数量。超过 5 s 的显式刷新（设置里的「重新扫描相册」）仍会真扫。

## 九、验证

- `javac`/`d8` 零错误；包内 `classes.dex` md5 = 构建目录（`af7a3d36…`）。
- `scripts/audit.py`：9 条全绿，swallowed **474 < 490**（新增的都是 finally 里的 close/清理）。
- `tools/contract-tests/run.sh`：**19 / 19**。
- 开屏离屏真控件：`states`（备表 91 % / 解包 44 % / 英文）通过；`cold`、`anim` 时间轴见上；样张
  `SpektraLab-splash-1.7.8dc-{tables,unpack,en}.png`。
- `aapt`：`versionCode='1031' versionName='1.7.8db'`；`apksigner` v2+v3；`zipalign -c -P 16 4` 通过；67 SPIR-V、11 库 DT_NEEDED 全解析。
- 未装真机。

## 十、未验证 / 风险

1. **A 让每次启动都建 Vulkan 引擎**（以前第一张照片才建）。少一次首开等待，代价是浏览型启动也占一份引擎内存；若某台设备在开屏里建引擎很慢，`preload: engine … ms` 会先告诉我们。
2. **A 的 session 预热在首帧渲染时会被跳过**（设计如此）——那一趟的首开省不下 1 s。
3. C/D/E 都是「库页 reveal 后 2.5/4/10 s」的定时；如果用户在这之前就打开观片台/导出/上颗粒，收益为零，但也不会更慢。
4. **B 只在恢复上次帧时成立**；新导入的中性货架不画卡片。
5. 热启开屏从 2.19 s 缩到约 1.64 s（700 ms 下限 + 360 READY + 580 上滑）；想要更长品牌时间就调 `MIN_VISIBLE_MS`。
6. 未验证：真机手势、状态栏/导航栏、120 Hz、冷启 57 张表的实际时长、A 在低内存机上的表现。
