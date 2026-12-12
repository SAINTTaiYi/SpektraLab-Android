# SpektraLab 1.7.8bn / 991 — 光学观片台 v11（完全重写）

2026-12-09 · 本地交付，**未安装真机、未发版**
源码 `app/src/main/java/app/spektralab/LightTableV11.java`（新，约 2900 行）
`Library.java` 只改 4 处引用；`LightTableV7.java` 保留未删。

## 1. 交付物

| 项 | 值 |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8bn-arm64-v8a.apk` | 30,645,125 B |
| `/sdcard/Download/SpektraLab-dev.apk` | 同一份字节 |
| `~/spk-debug/dev-991.apk` | 同一份字节 |
| SHA-256 | `d990c2c4893c98a9f4065083b9eca5bbe45a5e101ea0b48f8fad4a71d2cf24dc` |
| versionCode / versionName | 991 / 1.7.8bn |
| classes.dex | 1,939,552 B，md5 `c922c7db4f40c360f42bbc17661a4a4a`（= `app/build/dex/classes.dex`） |
| 签名证书 | `ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`（与 990 相同，可覆盖安装） |
| 11 个 `.so` | 与 990 **逐字节相同**（engine `5bb6a509` / fotu host `4bd1ae93` / fotu jni `06378d6e` / spkpack `21e2308c`） |
| `assets.id` | resources `75a5a09e3d460138`、fotufilm `edfc4f952539b1e5`（与 990 相同，纯 Java 改动） |
| 门禁 | audit swallowed 468 < 490，其余全 0；契约 19/19；11 库 DT_NEEDED 闭合；67 SPIR-V；v1+v2+v3；`zipalign -c -P 16 4` ok |
| 旧 dev 备份 | `~/spk-debug/dev-990.apk`（30,616,453 B） |

## 2. 与 v11 原型逐条对照

### 2.1 无片边（核心颠覆）
`片条` / `印样` / `精检` 三种视图**都没有黑框、白边、齿孔、片边**。照片以 0 dp 直角直接平贴在发光亚克力上，唯一边缘是 `0.5 dp` 的接触压线（`0x33000000`，关灯时 `0x6B000000`）。
- 精检：按照片真实比例 fit（最大宽 `W-48dp`、最大高 `H-46dp`），居中；`slideInspect` 在切帧时从 ±24 dp 回 0（210 ms）。
- 片条：`sw = min(220dp, W*0.64)`、`sh = sw*2/3`、gap 14dp、起始 22dp、当前帧居中；label 在照片下 13dp。
- 印样：3 列、padX 16、gapX 12、gapY 26、cell 2:3；内容超出时纵向可拖 + fling。

### 2.2 CNC 喷砂阳极氧化铝一体机身（~11dp）
由外向内：工作台托盘 `#E4E4DF`（深 `#0A0A0B`）→ `1dp` 外线 `#B3B5BA` / `#111214` → `7dp` 平面（138° 渐变 `#E1E2E5→#D5D6D9→#C7C8CC` / `#2A2B30→#232428→#1A1B1E`）→ `1dp` 钻石倒角 → `2dp` EPDM `#0D0E10`。
- 喷砂：128×128 LCG 生成的 ARGB 白/黑点，alpha 0..13，`BitmapShader.REPEAT`。
- 左上 1dp 高光、右下 1dp 暗线；右下唇边激光蚀刻 `CRI 98+`（5.5sp mono tracking 0.14em，48% 深灰）。
- 倒角实时捕捉灯色：`rgba(kelvin, 0.45+0.55·lvl)`（日）/ `0.28+0.62·lvl`（夜）+ 3.2dp 外发光。
- 机身下/右 4.5dp 桌面投影渐变。
- 暗色模式开灯时，机身**外**侧叠加 4 层色温桌面溢光（`0.20·lvl·(5-i)/4`）。

> 修过的真 bug：溢光最初画在玻璃四周，被 CNC 面 + 倒角 + 胶圈完全盖住，一秒都看不见。改画在 `outer` 外侧才符合原型的 `box-shadow` 语义。

### 2.3 自发光亚克力
`perceptual = pow(opticalLevel, 0.72)` 混合 unlit（`#B5B6B2` / `#151618`）与黑体 RGB；5000K + 100% 时到纯白。仅在最外 12dp 做轻微边缘衰减，1.5dp 亚克力内反射亮线；关灯时整块玻璃有斜向环境反光。玻璃上有 96×96 微霜颗粒（alpha 11）。

### 2.4 照片透射管线（主舞台与放大镜共用）
1. 色温背光绕射：照片外缘 3 层 `1.4dp` 的 kelvin 光晕（`lvl·0.085`）。
2. 底片主体：`b = 0.19 + pow(lvl,0.78)·0.96`、`c = 0.84 + 0.28·lvl`、`s = 0.42 + 0.74·lvl`；负片另加 invert + sepia 0.34 + hue −14° + sat×1.32 + contrast×0.96。色温透射折进同一个 ColorMatrix（`1 − ka·(1−c/255)`，`ka = |K−5000|/2500·0.42·lvl^0.7`）。
3. 高光透射辉光：每张照片预生成 160×106 bloom（`contrast 1.85 × brightness 1.18` = `2.183x − 127.9`，两轮可分离 box blur），`SCREEN` 叠加，alpha `pow(lvl,1.6)·0.45`；负片关闭。
4. 关灯时叠加斜向醋酸纤维表层反光（`max(0,1−1.65·lvl)·0.30`），开灯消隐。
5. 0.5dp 接触边线 + 帧号 label（9.5sp mono，选片点 6×6）。

### 2.5 统一坐标系连续光学放大镜
- `Stage.drawScene(canvas, w, h, forLoupe)` 是**唯一**场景绘制函数；镜内不做「按中心选一张图」的采样，而是：
  `clip(圆) → translate(cx,cy) → scale(zoom) → translate(−loupeX,−loupeY) → stage.drawScene(…)`。
- 离屏证明：`light-loupe-seam-252.png` 中镜内同时呈现照片 5 右端、发光玻璃缝、照片 6 左端，零跳切。
- 口径 **124–252dp**（默认 184）；镜筒外圈 6dp 阳极氧化渐变 + AR 镀膜 + 暗角 + 15% 十字线。
- 同心弧参数环：`Ø` 蚀刻沿 225–315°（`drawTextOnPath`）；`3×/5×/8×` 在 148–216°；`−/⤢/+` 在 232–294°；关闭键在 318°（r 12.5dp）。选中段填充强调色（蓝 / 橙）。
- **4:15 滚花执手**：`rotate(40°)`，lug 16dp + grip 68×22dp（圆角 8）+ 1.4dp/4dp 滚花双色线。
- 三种调口径方式：`−/+` 每次 24dp、`⤢` 径向拖拽（`(dist−13dp)·2`）、双指捏合（`(Δdist)·0.9`）。
- 镜筒/执手都可拖；中心 clamp `[40dp, W−40dp]`，与原型一致（靠边时镜筒/执手会被玻璃裁掉）。

### 2.6 三列博朗 / 徕卡硬件台
`74dp | flex | 74dp`，每列严格 `18dp 读数行 + 8dp 间距 + 44dp 操控行`（共 70dp），中列左右各 `1dp×38dp` 竖线（`#E2E2DC` / `#222227`）。
- 左：电源开关 58×28，LED 5dp（ON `#FF9F2E` + 光晕）、thumb 26×22 右移 26dp、3 道防滑脊。
- 中：色温 6dp 光谱轨道 + 10×22 thumb，`5000K ± 80K` 磁吸 + 50K 步进。
- 右：42dp 旋钮（32dp 滚花 + 27dp 帽 + 270° 弧 r18.5），上下拖 + 左右微调、滚轮、双击复位 85%，关灯上拧自动亮。
- 次操作行 2×44dp（正片/负片、放大镜）；主操作行 48dp（选片 34%、送入暗房 66%）。
- 所有读数 `IBM Plex Mono` tabular（`A.mono`/`A.monoM`）。

### 2.7 节奏（1:1 原型）
header `8+40+36+4 = 88dp`；meta `10+16+8+26+6 = 66dp`；console `10+70+10+44+10+48+16 = 208dp` + `1dp` 顶线；workbench = 489dp（852 全屏）。
离屏实测边界：`y=286px`（=88dp，托盘顶）、`1872px`（meta 顶）、`2088px`（1dp rule）、`2091px`（控制台顶）。

## 3. 验证

- **离屏真控件渲染**：`app_process` + 包内 dex（`AssetManager.addAssetPath` + 自建 `Resources`，density 3.25，393×852），`View.measure/layout/draw` → PNG（1277×2769）。
  - 中间全套 16 场景：浅/深 × 精检/片条/印样、放大镜 124/184/252、跨缝、执手、关灯、2800K、7500K、负片。
  - 最终节奏复验 9 张，留在 `/sdcard/Download/ltv11shots/`：`light-inspect`、`light-contact`、`light-loupe`、`light-loupe-seam-252`（跨缝证据）、`light-loupe-left`（执手完整）、`light-2800`、`light-off`、`light-neg`、`dark-inspect`。
- 探针源码保留：`~/spk-debug/ltv11probe/Ltv11Probe.java`（复制进源码树 → `build-dex.sh` → 把 `classes.dex` 打成 `ZIP_STORED` 的 jar → `chmod 400` → `CLASSPATH=jar /system/bin/app_process /system/bin app.spektralab.Ltv11Probe <out> <apk>`）。
- `python3 scripts/audit.py`：9 条规则全绿（swallowed 468 < 490）。
- `tools/contract-tests/run.sh`：19 passed / 0 failed。
- 包内 dex md5 = `app/build/dex/classes.dex`；`check-libs` 11 库闭合；67 SPIR-V；`apksigner verify` 通过；`zipalign -c -P 16 4` 通过。

## 4. 有意偏差

1. **不做表内 `◐ 暗/亮` 主题按钮**（原型 header 右侧有）。表内切换主题必须走 `Library.setDark()` → `rebuildAll()`，会把观片台本身销毁重建、清空位图缓存并丢失光学状态（V7 报告已定案）。主题仍由相册页/设置控制。
2. 精检按照片**真实比例** fit（原型演示图固定 2:3）；片条/印样按 2:3 cover，与原型一致。
3. 表内字号用项目的 `scaledDensity`（跟随系统字体大小），原型是固定 CSS px。

## 5. 未验证 / 边界

- **没有装包**（本机无 adb）：真机触摸、双指捏合、`⤢` 径向拖拽、执手拖动、惯性、240ms 点亮曲线、120Hz 观感、系统栏配色都需要实机点一次。
- 放大镜每帧重绘整个场景（6 张时 ≈ 6 次带 ColorMatrix 的 drawBitmap + SCREEN）。硬件加速下应可接受，但未在低端机实测。
- 镜筒靠边时会被玻璃边界裁剪（原型 `overflow: hidden` 同样），这是设计而不是 bug。
- 横屏没有重排（与 v6/v7 一致）：852→360 高的横屏下 workbench 会被压到极小。
