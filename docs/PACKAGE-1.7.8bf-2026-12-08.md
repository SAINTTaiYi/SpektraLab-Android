# SpektraLab 1.7.8bf / 983 — 光学观片台 v7 交付

日期：2026-12-08 01:50
包：`/sdcard/Download/SpektraLab-1.7.8bf-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,612,357 B
SHA-256：`502edc20eafd1756b3498398546d60fa491d47e326c28cefa5994eab77d65503`
versionCode / name：**983 / 1.7.8bf**（上一版 982 / 1.7.8be）
同签名证书 `ecb8a401…`，v2+v3，可直接覆盖安装；16 KiB 对齐通过。

包内：
- `classes.dex` 1,862,848 B，md5 **`f04676be07c00497e8db3229a8bf2616`**
- `libspektrafilm_engine.so` md5 **`5bb6a50922d4ca391ae16837667c3907`**（与 982 相同）
- `libfotufilmhost.so` md5 **`4bd1ae931a063fda9012ec5392a35d2a`**（与 982 相同）
- `assets/pack-core.lz` md5 `beb124a83b36448d8f1ea0ae6b8c676f`；`pack-fotu.lz` `7742c1540153cd577752d8c98dc3ebb9`（未动资源）
- 11 个 `.so` 全部 DT_NEEDED 闭合；67 个 SPIR-V

## 改动

1. **新增 `LightTableV7.java`**（约 2,500 行，纯 Java + 自绘 View），把 v6 的「四档灯 + 132dp 放大镜」整体替换为 v7 提示词里的连续光学观片台。
2. `Library.java` 三处类型/构造从 `LightTableV6` 切到 `LightTableV7`（数据流、选片 map、`host.onOpen` 路由、`pickedCount` 全未改）。
3. `AndroidManifest.xml` 版本号 983 / 1.7.8bf（两棵树一致）。
4. `LightTableV6.java` 保留在树里但已无引用；native / assets / 构建链未动。

## 实现要点（对照 v7 提示词）

- **一个光学引擎**：`powerOn / kelvin / brightness / opticalLevel` 四态驱动所有可见底片。
  - 黑体 RGB：5000K 中性，2800K 钨丝，7500K 冷日光，50K 步进，5000K±80K 磁吸。
  - 乳剂模型：`brightness = 0.21 + lvl*0.95`、`contrast = 0.85 + lvl*0.26`、`saturation = 0.52 + lvl*0.62`；负片 = invert + sepia .32 + hue −14° + saturate ×1.32 + brightness + contrast。
  - 色温透射被折进同一个 `ColorMatrix`（逐通道乘法，与 CSS multiply 等价），所以精检 / 片条 / 印样 / 放大镜不可能互相漂移。
  - 高光透射用 **SCREEN** 径向层；熄灯醋酸反光用 126° 线性渐变；边缘溢光用色温外扩环。
- **灯箱**：12dp 下沉凹槽（开灯时凹槽变暗，模拟瞳孔适应）+ 蛋白石底板（中心 +12 / 边缘 −18 的径向渐变、82% 透光、内阴影、磨砂噪点）+ 1dp 内唇。
- **35mm 齿孔是真镂空**：`Path.FillType.EVEN_ODD`，孔内直接透出当前灯箱色温与亮度（不是画白色方块）。滚动时只把可见孔加进 Path。
- **精检**：90% 宽、黑色片框 + 上下绿色片边（`FUJIFILM C200`、`▸ 05A`、`6000×4000 · 27 NOV`、`ISO 200 · DX`）；左右 16% 边缘轻点切帧；横滑 14dp + 210ms 淡入。
- **片条**：216dp/帧，上下 18dp 齿孔轨，横向拖拽 + OverScroller 惯性；点帧进精检。
- **印样**：3 列 3:2 灯箱印样，黑卡 3dp，10dp gap，帧号 + 选片点；纵向拖拽 + 惯性；点照片进精检。
- **超大放大镜**：192dp（≤380dp 屏 184dp），6dp 阳极氧化黑镜圈、AR 镀膜、15% 双线；下方不挡手指的 dock（三纹抓手 / 3×→5×→8× / ×）。镜内实时复用主灯箱的同一条滤镜、灯箱底色、醋酸反光与高光；移动时中心离开照片会露出灯箱玻璃。
- **控制台三层**：物理电源开关（LED + 220ms 点火/余晖）、连续色温滑条（光谱渐变 + 3200/5000/6500 刻度）、博朗/莱卡 66dp 旋钮（270° 弧、上下拖 + 横向辅助、双击复位 85%、关灯上拧自动点亮）；正片/负片 + 放大镜；选片 34% + 送入暗房 66%。
- **元数据**：`FRAME 05 · 27 NOV` + 40×5dp 四色胶片色卡 + 可横滑帧号游标（当前帧粗体 + 2dp 强调色底线，已选帧 3.5dp 点）。

## 验证（装包前）

- **14 张离屏真控件渲染**（`app_process` + 包内真 `Archive`/真字体，软件 Canvas）：
  `/sdcard/Download/ltv7shots/`
  - 393×852@3.25：`light-single`、`light-strip`、`light-grid`、`light-picked`、`light-off`、`light-warm-neg`、`light-loupe`、`dark-single`、`dark-grid-warm`、`dark-loupe`、`strip36`、`grid36`、`single36`
  - 375×812：`narrow-single`
  - 36 帧卷：片条居中第 21 帧、印样居中第 21 帧、游标自动滚到 9–21。
- 视觉核对：灯箱凹槽/蛋白石底板/片框/齿孔透光/负片橙色/暖 2800K/冷 6500K/关灯醋酸反光/选中描边/选片点/已选计数/Toast 全部出现在位。
- 包内自证：`classes.dex` md5 与 `app/build/dex/classes.dex` 一致；`strings classes.dex` 中 `LightTableV7` 出现、`Ltv7Probe` 为 0；`Library` 的 `openTable` 引用 `LightTableV7`。
- 门禁：`scripts/audit.py` swallowed 468 < 490，其余规则全在 baseline；`tools/contract-tests/run.sh` **19 passed / 0 failed**；`check-libs.py` 11 库闭合；`check-apk-assets.py` 67 SPIR-V；`apksigner verify` 通过；`zipalign -c -P 16 4` 通过。

## 与提示词的偏差 / 边界

1. **表内没有放 `◐ 暗/亮` 按钮**：主题是全局设置，`Library.setDark()` 会 `rebuildAll()` 把观片台一起销毁。观片台本身两套令牌（Klein 蓝 / 暗房琥珀）已全量适配，跟随全局切换。若要在表内切，需要先改 Library 的重建策略。
2. **精检保留照片自己的比例**，不强制 3:2 裁切（提示词写的是 3:2 片框）。3:2 照片与原型完全一致；4:3/16:9 会按真实比例落在 35mm 黑框里，避免在「精检」这个判断构图的界面里裁掉画面。片条/印样仍按 3:2 cover（与原型一致）。
3. **竖屏优先**：横屏没有重排（v6 也没有）；在 360dp 高的横屏上舞台会被压扁。需要的话下一版做横屏双栏。
4. **选片仍是进程内 map**（沿用 v6，未落盘）。关闭 app 后丢失，和之前一致。
5. **未装真机**（本机无 adb / `pm install` 不可用）：
   - 触摸手感、触觉反馈、220ms 点火曲线、放大镜拖拽的跟手度；
   - 真实 GPU 上的 `SCREEN` 混合、`EVEN_ODD` 路径与 120Hz；
   - 状态栏 / 导航栏在观片台里的颜色（MainActivity 的 `syncRoomBars` 管的是旧的观片台，新表在 Library 内，沿用 Library 的系统栏处理）。
6. 提示词的「IBM Plex Mono + tnum」：字面量数字全部走 `A.mono`（Plex Mono 本身等宽），Label 与自绘 `Paint` 均为等宽数字；没有给 `Label` 单独设 `fontFeatureSettings`。

## 文件

- 新：`app/src/main/java/app/spektralab/LightTableV7.java`
- 改：`Library.java`（3 处类型）、`AndroidManifest.xml`（版本）
- 未改：`LightTableV6.java`（保留但无引用）、native、assets、tools、i18n
- 备份：`~/spk-debug/dev-983.apk`（本包的副本）

报告同步：`~/spektralab-android/docs/PACKAGE-1.7.8bf-2026-12-08.md`、`~/SpektraLab-apk/docs/`、`/sdcard/Download/`
