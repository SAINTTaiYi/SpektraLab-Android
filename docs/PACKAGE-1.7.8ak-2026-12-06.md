# SpektraLab 1.7.8ak / 962 — 首页纵向节奏（固定间距，余量给主图）

## 一、改了什么（纯 Java，`Library.java`）
按「内部收紧、模块呼吸」重排首页，**取消 space-between**，所有间距为常量：

| 位置 | 值 |
|---|---|
| TopBar | **54dp**（原 44dp），内部垂直居中；底片库↗ / ◐暗 / 设置 / +导入 之间加 16 / 2 / 10dp 外边距，各自内边距加大 |
| TopBar → 01 标题 | **18dp** |
| 模块标题 → 内容 | **11dp**（01/02/03 统一） |
| 01 主图底部 → 缩略图条 | **10dp**（缩略图条自身顶 padding 由 6 改为 0） |
| 01 → 02 | **26dp** |
| 02 → 03 | **26dp** |
| 03 卡片底部 → 底部安全区 | **18dp**（父级 root 已经吃掉系统栏 inset，故不再叠加） |

余量分配：`hero = 窗口高 − 所有常量 − 实卡高`，只给 **01 主图**；主图 > 320dp 之后，剩余 24dp 以内给 03 样片封面（`setCoverHeight`），再多的仍然回主图上限之外的底部呼吸。**任何间距都不参与伸缩。**

主图画幅因此从 187×184 变为约 187×268（393×852 窗口）；真机内容区（扣除状态栏/导航栏，约 800dp）约 187×222。
卡片高度不再由我猜测：`cardBaseHeight()` 优先取轨道里第一张卡的真实测量高，未测量时用同规格探针卡测一次。

## 二、小屏
主图最小 168dp；常量之和超过视口时，body 放进 `ScrollView`（`fillViewport=false`），**平滑纵向滚动，不压缩 26dp 间距**。非滚动路径（离屏探针）用 `Unbounded`（子级 UNSPECIFIED 高度）复刻 ScrollView 的测量语义，避免最后一节被视口高度钳位——这是本轮发现的一个真实测量差异（640dp 屏上 03 会被压到 411px）。

## 三、验证（离屏真控件，app_process + 包内/源码 dex）
- 393×852：body 2593 = 内容 2534 + 底 59，**逐像素填满**；hero 873px = 268.6dp。
- 375×812：body 2463，填满；hero 743px = 228.6dp。
- 360×640：hero 取 168dp 下限，内容 2266 > 1904 → 走滚动。
- 暗色同尺寸渲染通过（`/sdcard/Download/v6-rhythm-{light,dark}.png`）。
- 舍入：`fixed` 改为逐项 `A.dpi()` 相加（整体先加再 round 会少 6px，页面比窗口高 6px）。

## 四、包
`/sdcard/Download/SpektraLab-1.7.8ak-arm64-v8a.apk` = `SpektraLab-dev.apk` =
`~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **29,875,077 B**，SHA-256 `c9263ffe1cd16930df7323a747ecd920af8f56ccc85a9544ec29b2b102b1ebe0`
- versionCode **962** / versionName **1.7.8ak**（两棵树 manifest 同步；APK 内 AXML 复核 962 / 1.7.8ak / app.spektralab）
- dex `f5acca79c55978ecc351b3417edfb648`（1,768,968 B），包内 classes.dex 同 md5
- 10 个 .so 与 961 **逐字节相同**（engine `d2235f86…`、fotu host `1f128317…`、spkpack `21e2308c…`）
- apksigner：v1=false / v2=**true** / v3=**true**，同一 debug 证书 → 可覆盖 961
- zipalign 16KiB ok；audit 465 < 490 全绿

## 五、未验证
未装真机：TopBar 实际手感、手势返回区域、reveal 首帧（主图 184→268 的二次布局发生在 reveal 的 alpha 0 阶段）、分屏/小窗下的滚动。
