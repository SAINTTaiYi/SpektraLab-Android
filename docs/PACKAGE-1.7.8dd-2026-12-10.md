# 1.7.8dd（versionCode 1033）— 新手引导系统（取景器 / 观片台 / 上传蓝图）

本地交付，未安装、未发版、未提交。构建在打包树 `~/SpektraLab-apk`，源码同步到 `~/spektralab-android`。

## 一、包

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8dd-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 30,796,755 B |
| SHA-256 | `8a42e7f9adad485767c047be607219ca2476410a234484f4812cf2af21309e17` |
| 版本 | `app.spektralab` 1.7.8dd / 1033（用 `PackageManager.getPackageArchiveInfo` 从包内读回） |
| 签名 | v2+v3，v1=false；证书 `ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`（可覆盖 1032） |
| classes.dex | 2,131,560 B，md5 `2266a48043d38d787788bccd10b67b08` |
| 引擎库 | engine `622d5071dfc128195e24342862d80418`、fotu host `1e6532d1ae1487901a7888a9652dfe56`（与 1032 逐字节相同；本次一行 C/C++ 未改） |
| 门禁 | audit 9 条全绿（swallowed 474 < 490）；contract 19/19；11 库 DT_NEEDED 全解析；67 SPIR-V；16 KiB 对齐由 `check-libs` 校验 |

## 二、新增文件

- `Guides.java` — 三个独立标记 `guide_home_v1` / `guide_lighttable_v1` / `guide_preset_upload_v1`（`ui` prefs）；读失败按「已看过」处理（`app_process` 没有数据目录，探针不能被它弹两次）；`reset()` 清三个键。
- `HomeGuideView.java` — 首页三步光学取景器（**1,900 行级**实现：Canvas 暗幕/挖空/L 标/AF/引出线 + 真实卡片 + 二阶弹簧）。
- `GuideBar.java` — 观片台就地遥测条（1dp 细框、3dp 强调色脊线、`知道了`、已掌握折叠）。
- `UploadBlueprint.java` — 上传页三步蓝图头（1dp 卡片、三等分、实时光标）。

## 三、三个场景的行为

### 1. 首页取景器（`HomeGuideOverlayView` ≡ `HomeGuideView`）

- 挂载在 `Library`（档案页根 `FrameLayout`）**page 之上、sheet/观片台之下**；`rebuildAll()` 重建。
- **挖空**：四个矩形拼出的暗幕（不用 `clipOutRect`，API 24 起逐像素一致且每帧零分配）；外扩 `8dp/6dp`（第 2 步 `4dp/4dp`）。
- **弹簧**：stiffness 260 / damping 26，`Choreographer` 逐帧积分；`dt` 夹 0.04。安静后自行停表，切步再唤醒。
- **L 标**：白 2dp、臂长 9dp、外偏 3dp；**AF 读数** `AF-LOCK · 0N/03`，9sp mono 白字，右上角目标时自动左移避免出屏。
- **引出线**：目标框朝向卡片一侧的中点，白 1dp，`lineProg` 0→1（约 220 ms），末端 5×5dp 强调色方点。
- **卡片**：左右 16dp、1dp 发丝框、顶部 2dp 强调色通栏、`■` 为矢量方块 + `GUIDE 0N / 03`、右上`跳过`、15sp 加粗标题（CJK 用 fakeBold）、12.5sp 最多 2 行说明、底栏 3 段进度 + `上一步` / `下一项 →` / `开始使用`。
- **卡片翻转**：默认在目标下方 32dp；下方放不下就翻到上方（第 3 步优先上方）；320×640 实测卡片仍在屏内（card 616–1193 / 977–1551）。
- **第 3 步**：进入时先 `smoothScrollTo(bottom)`；**逐帧重读目标框**（滚动过程中弹簧跟着走），并且**卡片在目标滚进视口之前保持 INVISIBLE**，不会先在屏幕底部闪一下再飞上去。
- **直达**：挖空区吞掉触摸，抬起时命中即执行 —— 第 1 步 `openNegativeSheet(currentHero())`、第 2 步进入下一步、第 3 步 `openUploadPicker(currentHero())`，并标记已读。返回键也等于「跳过」（`Library.back()` 先看引导）。
- **只在有东西可指时出现**：`edits` 为空（全新安装）不弹；首次导入后回到档案页才出现。

### 2. 观片台就地提示条

- 位于 `column` 里、**phoenix 控制台正上方**（左右 18dp，不压底片）；1dp 细框 + 左 3dp 强调色竖线 + 5dp 方块 + 两行文案 + `知道了`。
- 文案按真实控件写：`轻按左下「电源」开关灯箱 · 开启「放大镜」拖动检视颗粒与细节`（V11 的灯是默认点亮的，不能写「点亮」）。
- `togglePower()` 与 `showLoupe()` 都调用 `mastered()`：切强调色 `■ 已掌握 · 观片台操作提示已收起`、隐藏方块与按钮、700 ms 后 300 ms 高度折叠并落标记。
- 每次 `open()` 若仍未读会 `replay()`（所以设置里重置后无需重启）。

### 3. 上传蓝图头

- 插在提交表单 `ScrollView` 最顶部（不是浮层，键盘/选片/输入都照常）。
- `GUIDE · 三步发布胶片配方` + `收起 ×`；三列 `01 选样片 / 02 读参数 / 03 命名发布`，1dp 分栏线；默认 01 亮面 + 强调色编号。
- 点选样片 → 02；配方名有内容 → 03（先有名字再选片也不会被降回 02，用 `nameRef`）。带草稿进来（seed）直接 03。
- `收起 ×` 折叠为 0 并落标记。

### 4. 设置 → 工作区

- `重置新手提示 / 重新看一遍取景器、观片台与上传引导`，点击清三个键 + toast `■ 已重置全部新手提示`；关闭设置后 420 ms 档案页直接重播第 1 步（不用重启）。

## 四、验证（不装包，包内 dex + 包内 assets）

探针 `~/spk-debug/guideprobe/GuideProbe.java`：`CLASSPATH=packdex.jar:probe.jar /system/bin/app_process …`，其中 `packdex.jar` 是**从成品 APK 里解出来的 classes.dex**（`ZIP_STORED`），字体/i18n 走 `AssetManager.addAssetPath(APK)`。日志与截图在 `/sdcard/Download/guideprobe2/`。

| 项 | 实测 |
|---|---|
| 第 1 步挖空 | `cut=1048,229 190×85`，目标 `1074,248 138×46` ⇒ 外扩 26px（8dp）/19px（6dp） |
| 第 2 步 | `cut=52,1297 780×293`，目标 `65,1310 754×267` ⇒ 13px（4dp） |
| 第 3 步 | `cut=941,1655 155×87`，卡片 `52,977 1173×574`，`above=true` |
| 320×640 dp | 第 2 步卡片翻到上方 616–1193、第 3 步 977–1551，都在屏内 |
| 带 insets 的父容器 | 档案页放在 padding(40,120,30,60) 的 FrameLayout 里：`dx=0 dy=0`（**曾按窗口坐标算，会整体高出一个状态栏**；已改为相对挂载容器） |
| 英文 | 三步卡片 / 灯条 / 蓝图全部无 CJK 残留、无省略号截断（`guide-en-1..3.png`） |
| 深色 | 琥珀橙 `A.accent`、卡片 #0A0A0B、白 L 标（`guide-dark-1..3.png`） |
| 观片台条 | 高 209px（64dp），已掌握文案/折叠/落标记/`replay` 全部通过 |
| 蓝图 | 330px（101dp）；01/02/03 亮面格像素实测 `#FFFFFF` vs `#EFEFEA`；折叠 flag=true |
| 设置行 | `setprobe-new/root-bottom.png` 可见「重置新手提示」+ 说明行 |
| 版本 | 包内读回 `pkg=app.spektralab ver=1.7.8dd code=1033` |

## 五、与提示词的有意偏差

1. **色值用 app 既有令牌**（`#FAFAF8 / #FFFFFF / #E8E8E4 / #0038A8` 与暗色 `#0A0A0B / #F2F2EE / #242429 / #FF6A00`），不另造 `#F9F9F7/#002FA7`：档案页、观片台、设置页必须同色，否则四套灰会互相对不上。
2. **文案「灯箱」改成「电源」**：V11 的灯默认点亮，左下是电源开关；照抄原型会教错。
3. **观片台提示条是真视图、在控制台上方**，不是 absolute 浮层；视觉相同，但它永远不可能盖住底片。
4. **第 3 步不做「260 ms 后一次性测量」**：滚动开始时逐帧跟随 + 卡片等目标入屏，落地结果相同，且不会出现「框先飞到屏幕外再飞回来」。
5. 蓝图 `收起` 记的是 `guide_preset_upload_v1`，下次打开上传表单不再出现；未点收起就发布，下次仍会出现一次（提示语仍在）。

## 六、英文表的一个坑（本次踩到，已修）

`Archive.runs()` 与 `Label.fit()` 都会调用 `Lang.t`，也就是**从 `Lang.t` 回来的英文会被再翻一遍**。所以英文值里**不能留汉字**：`Tap 「电源」…` 会被第二遍按短语表改成 `Tap "Power"…`，还会把「」变引号。`en.tsv` 里本次新增的三条说明已改成纯 ASCII（`Tap "Contact Sheet"…` / `"Upload"…` / `Tap "Power"…`）。以后所有进 Canvas/TextView 的英文值都按这条办。

## 七、未验

- 没装真机（这台机器无 adb）：220 ms 引出线/弹簧观感、120 Hz、挖孔与系统栏、真手势下的「点挖空直达」、观片台折叠动画、键盘下的蓝图滚动。
- 档案页在真机上的 `ScrollView` 平滑滚动（`app_process` 里不能构造 ScrollView，探针用 `scrollable=false`）；偏移数学已用带 padding 的父容器验证。
- 相册为空时不弹引导（策略，不是缺陷）。
