# 1.7.8ft / 1101 — 片边设置：直方图让位、面板降高、整张全览（2026-12-14）

本地修复，**未发版、未 push、未装真机**。只改 `MainActivity.java` 与两棵树 manifest；
12 个 `.so`、两包 `pack-*.lz` 与 1100（1.7.8fs）逐字节相同。

## 一、三件事

### 1. 进入片边设置时自动隐藏直方图
- 直方图是画布左上角的一块（148×54 dp，top 62 dp），正好盖住片边印字与日期所在的那一角。
- `openEdgePage(which)` 现在写 `histogramEdgeHidden = which >= 0`，再由新的
  `applyHistogramVisibility()` 统一裁决：`histogramOn && !histogramEdgeHidden`。
- 设置里的开关（光学 → 亮度）与启动读取也改走这一个方法，两个理由不会互相覆盖；
  离开片边页（`which = -1`，返回键、切页签、导入新图都走这里）立刻恢复用户自己的偏好。

### 2. 片边面板降高：400 dp → ~258 dp
- 旧结构是「表头 38 + 开启片边 52 + 片门行 46 + 半格对 52 + 一个自己封顶 240 的滚动盒」，
  而 `enterPanel` 又把**整页**封在 `EDGE_SUBPAGE_CAP_DP = 400`：两个上限互不知情，
  滚动盒只拿到 400−188 = 212，剩下的行在页底被裁掉 —— 画布为此让出 400 dp。
- 现在整段正文是一个滚动体（`cappedScroll(edgeBody, 220)`）：开关、片门格式/方向、半格对、
  片边文字、雾/漏光/张数、片边模式/种子都在同一个 220 dp 的盒子里，页高 = 38 + 220 ≈ 258 dp，
  没有第二个上限来裁它；底部 12 dp 的纸色渐隐（`CappedScroll` 原有）说明还能往下。
- fotufilm 那段说明（十个片门 vs 七个印刷画框）从页首移到**滚动体末尾**：它是参考资料，
  不该每次打开都先占 4 行。SPK 帧上依旧整段 GONE。

### 3. 片边页里照片缩小全览（不再顶到状态栏、不再钻到面板底下）
- 静止态的画布框是「整列 + 面板高度」（`syncCanvasOverflow` 给了负 bottomMargin），
  所以 `computeFit` 的 `fitH` 一直是**整个窗口**：横图缩到宽度后顶部从 y=0 起（压在状态栏/标题下），
  竖图更是直接钻到面板底下 —— 片边、张数、日期恰好都在那几条外边里。
- `CompareView` 新增 `reviewInset`（0..1，260 ms，与构图页的 `cropInset` 共用同一条几何）：
  - 区间取 `anchorTop..anchorBottom`（顶栏下沿到面板上沿），左右/上下各让 12 dp；
  - 再乘 `1 − 0.04·review` 的轻微缩小，整张画布四周都留出可看的纸边；
  - 进入时丢掉上一页的 `zoom/pan`（捏合看过的角落不该带走三面片边）；
  - `clampPan` 用同一条缩放，拖动不会把照片推出可视区。
- 触发点只有 `openEdgePage`：`compare.setReviewInset(which >= 0)`。构图页的 `cropInset` 不动。

## 二、离屏验证（真控件，非截图推断）
`~/spk-debug/edgeprobe/EdgeProbe.java`（包内 `classes.dex` + 探针 class 由 d8 合成单 jar，
`app_process`，1080×2000 视口、顶栏 208 px、面板上沿 900 px）：

```
density=3.25 W=1080 H=2000 topBar=208 stage=900
rest   2000x1500 -> 0.0,45.0 .. 1080.0,855.0    insideStage=false aboveBar=false underPanel=false
review 2000x1500 -> 147.0,259.3 .. 933.0,848.7  insideStage=true  aboveBar=true  underPanel=false
rest   2629x3500 -> 0.0,0.0 .. 1080.0,1437.8    insideStage=false aboveBar=false underPanel=true
review 2629x3500 -> 318.6,259.3 .. 761.4,848.7  insideStage=true  aboveBar=true  underPanel=false
```
- `rest` 两例复现了报障的形状：横图顶边在 y=0（标题/状态栏下），竖图底边 1437 px 深进面板；
- `review` 两例整张都落在 208..900 之间，左右各余 ≥147 px，上下各余 ~51 px。
- 页面高度用 `naturalHeight` 的同一套测量推导：`CappedScroll(220)` 在 UNSPECIFIED 下报 220，
  加表头 38 = 258 dp（旧版 400 dp），不再有「盒子 240 > 页面剩余」的裁剪。

## 三、门禁与包
- audit 9 条全绿（swallowed **489 < 490**）；`tools/contract-tests/run.sh` **19/19**。
- `build-apk.sh`：12 库 DT_NEEDED 全解析、arm64 LOAD ≥16 KiB、67 SPIR-V 无孤儿。
- `apksigner verify`：v2 **true** / v3 **true**；证书 `ecb8a401…`（可覆盖 1100）；
  `zipalign -c -P 16 4` 通过。
- **`/sdcard/Download/SpektraLab-1.7.8ft-arm64-v8a.apk`（= `SpektraLab-dev.apk`）**
  - **31,317,089 B**，SHA-256 **`27e4a88f8125aed2034035a77e6e5ebdad9884d1bb2411af7d4b6b25ee8259c4`**
  - 1101 / 1.7.8ft；`classes.dex` 2,378,668 B，md5 **`83f36a4439ff895f6d7fd22517caf0ea`**
    （= 包内 = `app/build/dex/`；上一版 dex 2,377,036 B `b216233a…`）
  - 包内 `.so`：engine `57c5d61c…`、fotu host `9660ac42…`、libraw `8c67d26c…`、
    spkpatch `d0c2ea84…` —— 全部与 1100 相同；`pack-core.lz` `fdde5174…`、`pack-fotu.lz` `f2b55023…` 未变。
- 备份 `~/spk-debug/dev-1101.apk`；Download 只留 dev + 当前版本号命名（旧 `-1.7.8fs` 已删）。

## 四、未验
未装真机：面板实际高度/滚动惯性、进入/退出 260 ms 观感、四角片边字在浅/深主题下的可读性、
大屏/平板、横屏右栏（`reviewInset` 在横屏也生效，但新页高只影响竖屏）。
