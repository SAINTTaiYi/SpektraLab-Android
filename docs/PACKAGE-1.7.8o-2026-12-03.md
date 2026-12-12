# SpektraLab 1.7.8o / 940 — 相册「无边界留白 × 瑞士工业档案风」重构

日期：2026-12-03 19:40 +08
包名：`app.spektralab`
版本：`versionCode 940` / `versionName 1.7.8o`
签名证书：与 939/1.7.8n 同一张（可覆盖安装），v2 + v3
未安装到真机、未发版、未推送、未改公告。

## 一、交付物

| 文件 | 大小 | SHA-256 |
| :--- | ---: | :--- |
| `/sdcard/Download/SpektraLab-1.7.8o-arm64-v8a.apk` | 41,887,008 B | `e4ce45617f0208c6c7b0e2aff04f6b87d9a90d1eddcdd51e77dafbe8213dde88` |
| `/sdcard/Download/SpektraLab-dev.apk` | 同上，逐字节相同 | 同上 |

包内：
- `classes.dex` = **`d3776b68c9bfad94e46f4964c94dff63`**（1,626,428 B）
- 10 个 arm64-v8a `.so`，`check-libs` 闭合、16 KiB LOAD、API 24 strong imports 全解析
- 67 个运行时 SPIR-V，`check-apk-assets` 通过
- 引擎 `libspektrafilm_engine.so` = `2398c3b65338b4906bcbe15799b7ace3`（与 928 起逐字节相同）
- fotu host `libfotufilmhost.so` = `5a21556102213deccfe11ade28175b4e`（与 932 起逐字节相同）
- `assets/fotufilm/assets.id` = `12ebd02c2712c297`；`assets/resources/assets.id` = `3a09e78cb39937df`
- `zipalign -c -P 16 4` 通过；`apksigner verify` v2/v3 true

## 二、改了什么

### 1. `app/src/main/java/app/spektralab/Library.java` 整体重写（约 2,100 行）

按提示词的设计系统实现，不引入 Compose / androidx / RecyclerView，沿用现有纯 View 技术栈：

- **令牌**：浅色纸白 `#F8F8F6` / 卡面 `#F1F1EC` / 按压 `#E7E7E0` / 墨 `#111111` / 次 `#6E6E6A` / 弱 `#9E9E98` / 克莱因蓝 `#002FA7`；深色 `#0A0A0A` / `#141414` / `#1E1E1E` / `#F2F2EE` / `#8E8E88` / `#5A5A55` / 琥珀橙 `#FF6A00`。
- **0 分割线 / 0 描边 / 0 圆角 / 0 阴影**：全树只用纯色块与留白；`grep` 无 `setStroke` / `GradientDrawable` / `elevation`。
- **顶部单行**：`spektra`（20sp SemiBold，−0.02em）+ `lab`（20sp Regular，次色），右侧「N 卷」11sp mono、`设置` 13sp、`+ 导入` 实心 accent（13sp，14×9 dp，最小 40 dp 高）。删除旧的通栏导入行与上下细线。
- **01 最近编辑主舞台**：`HeroStage` 4 态
  - `PORTRAIT r≤0.85`：左 60%，右 40%；18×3 accent、44sp 帧序、13sp 型号 + 11sp 副参数、10sp mono 技术栈。
  - `SQUARE 0.85<r≤1.15`：左 68%，右 32%；14×3、32sp、底部 12sp 型号 + 10sp 日期。
  - `LANDSCAPE 1.15<r≤1.65`：左 82%，右 18%；10×3、顺时针 90° 竖排书脊（自绘 `VerticalText`，交换测量宽高并按目标高度自动降字号，绝不截断）。
  - `CINEMA r>1.65`：左 90%，右 10%；`bgSurface` 窄条 + 满宽 4dp accent + 竖排帧序；主图下方展开「型号 / 比例 · 日期」单行微注。
  - 锁高：`safeRatio = clamp(r, 0.68..2.10)`，`targetHeight = clamp(leftWidth/safeRatio, 176..336 dp)`；左右共用同一个动画高度。
  - 比例来自 `Item.width/height`（照片栏用 `Frame.thumb` 的等比尺寸；相册查 MediaStore `WIDTH/HEIGHT/ORIENTATION`），默认 1.0。
- **01 底部速切条**：48dp 方块、8dp 间隔、未选中 alpha 0.55、选中 1.0；48×2 accent 指示条在 6dp 下方，用 TactileSpring 水平滑动；选中项自动滚入视野。
- **02 按胶卷分类**：横向磁吸 `SnapScroll`；卡宽 = 屏幕 68% 钳位 240–300dp、高 168dp、`bgSurface`、顶部 3dp 品牌色带、内边距 16（色带下 14）；15sp 型号 + 3dp + mono 副标（去重后为 `ARCHIVE · 03 DEC` / `35MM ARCHIVE`）；34sp 大张数 + `/ EXP`；右侧最多 3 张 38×48 小图。点卡片打开卷宗印样叠层。
- **卷宗叠层**：280ms 上滑淡入；3dp 左色条 + 26sp 标题 + mono 副标 + 38sp 张数；2 列 1:1 装裱格，点一张 → 关闭并打开该帧。系统返回键先关叠层（`Library.back()`）。
- **03 最近照片**：无边框 `装裱 / 满铺` 文本开关（12sp，1.5dp accent 下划线 TactileSpring 滑移，偏好写入 `ui/library_mounted`）；日期头 11sp mono 0.08em（首个上 4dp，其后 24dp，下 12dp）。
  - 装裱：列距 10dp / 行距 18dp；1:1 `bgSurface` 底托，照片在自己的 10dp 内边距里按原比例 `Fit` 居中；帧号在底托外下方 5dp、10sp mono 弱色。
  - 满铺：列/行距 4dp、内边距 0、`Crop` 铺满，帧号 alpha + 高度同步收起到 0。
  - 底托微光：`bgSurface ↔ bgSurfaceActive` 1200ms 往返呼吸（单个共享 Animator，不是 60 个）；解码完成 180ms 淡入；失败居中 `ERR`（10sp mono 弱色，无红叉）。
- **动效**：`SpringAnim` 真实阻尼弹簧（`0.86/320` 用于主形变，`0.82/520` 用于指示条/下划线），可中途改目标；主图 240ms `0.97→1.0` 淡入、旧图 180ms 淡出；同形态信息条 200ms ±8dp，跨形态 140ms 出 + 40ms 延迟 + 240ms 入；cinema 微注 220ms 展开 / 140ms 收起；`+导入`、设置、主图、卡片、速切条、网格项统一 0.97 按压回弹，无水波纹；首屏仅冷启一次 45ms 错峰 12dp/320ms 进场。
- **加载/异常**：不再出现纯灰方块；加载中呼吸底托，失败 `ERR`。
- **滚动**：整页一个纵向 `ScrollView`，只有横向列表/速切条是 `HorizontalScrollView`，没有 RecyclerView 嵌套。

### 2. `MainActivity.java` 配合改动

- **`Frame.added`**（最后导入/打开/编辑时间，epoch ms）：新建默认 now；`rememberFrame` 每次打开/导入更新；`saveLookIntoFrames` 每次编辑更新；`saveSessionState` 写 `"added"`；`restoreSessionState` 读回，旧会话回落到缩略图文件 mtime。
- `refreshLibrary()` 改用 `f.added` 并按它倒序排序（最近编辑在前），同时把 `Frame.thumb` 的宽高传给 `Library.Item`。
- `loadLibraryPhotos()` 增加 `WIDTH / HEIGHT / ORIENTATION` 三列，90/270 时交换宽高。
- **状态栏**：`syncRoomBars()` 的图标极性改为按**实际栏色亮度**（>140 深图标）判定，不再用主题布尔；`onWindowFocusChanged` 在有房间/相册时强制 `roomIconsShown=-1; applyRoomBars()`，防止 Android 15 失焦后重置成白字；无房间时仍回到编辑器的蓝底白字。
- `backOneLevel()`：相册可见时先让 `Library.back()` 关卷宗叠层，否则按原行为退出。

## 三、验证

### 编译与门禁
- `app/build/build-dex.sh`：通过，零错误。
- `scripts/audit.py`：9 条规则，`swallowed exception 456 < 490`，其余全 0。
- `tools/contract-tests/run.sh`：**19 passed / 0 failed**（含 PhotoWork 1028 项、LivePhoto 877 B golden 等）。
- `scripts/check-android-api.sh`：NewApi sentinel 检测正常；仅剩 **ExportService 既有的 11 条 API 36 调用**（`Api36` 内部类，本次未触碰），Library/MainActivity 无新增 API 发现。

### 不装包的真 View 离屏渲染
工具 `~/spk-debug/libprobe3`：`app_process` + APK 的 AssetManager（真字体），1339×12000 画布，4 段 3000 px 截图，真实 JPEG 解码。
- 四态实测容器：3:4 → 936 px（702×936，0.750）、1:1 → 796（795.6×795.6）、3:2 → 640（959.4×639.6，1.500）、16:9 → 593（1053×592.6，1.778）；与公式一致。
- 浅色/深色、装裱/满铺（含 10 张最后一行只有 1 格的边界）、卷宗叠层、10 张网格全部渲染通过。
- 网格左右边距实测 65 px = 20 dp（1339 画布）；装裱/满铺的 gap、内边距、帧号收起与指示条位置均按目标值。
- 最终 `Library` 的 classes jar 与最终源码一致；APK 内 `classes.dex` md5 与构建目录相同（`d3776b68…`）。

### 包体
- `aapt dump badging`：`app.spektralab 940 1.7.8o`。
- 10 个 `.so`、DT_NEEDED 全部闭合；67 个 SPIR-V；`zipalign` 16 KiB；v2/v3。
- 版本化 APK 与 `SpektraLab-dev.apk` 的 sha256 完全一致。

## 四、边界与未验证

- **未安装到真机**（本机无 adb）：状态栏真实观感、120Hz 手势/弹簧、长页滚动帧率、MediaStore 60 张与授权、点开编辑器的转场、卷宗叠层的系统返回键，均需实机确认。
- **共享元素转场未做**：打开编辑器仍走现有路由的转场；卷宗叠层本身有 280ms 滑入，符合提示词的退路。若要在编辑页做共享元素，需要动现有 `loadImage`/Activity 路由，风险高，未在本包内做。
- 相册照片的 `WIDTH/HEIGHT` 已读取，但当前网格只用 1:1 底托，不需要比例；「最近编辑」的比例来自 `Frame.thumb`。
- 卷宗叠层使用 `View.post` 的滚动复位；在 MIUI 的 `OverScroller` 问题上沿用原有 `scrollable=false` 探针规避，真机走正常 `ScrollView`。
- 本次只改 Java（`Library.java`、`MainActivity.java`）与两棵树 manifest 版本号；引擎 `.so`、fotufilm 资产、SPIR-V 未改。

## 五、复现

```bash
cd ~/SpektraLab-apk
bash app/build/build-dex.sh
bash build-apk.sh
# 门禁（源码树）
cd ~/spektralab-android
python3 scripts/audit.py
bash tools/contract-tests/run.sh
```

离屏渲染：
```bash
cd ~/spk-debug/libprobe3
J=$HOME/Android/Sdk/platforms/android-36/android.jar
javac -source 17 -target 17 -cp "$J" -d cls LibProbe3.java \
  ~/SpektraLab-apk/app/src/main/java/app/spektralab/Library.java \
  ~/SpektraLab-apk/app/src/main/java/app/spektralab/DebugSink.java
d8 --lib "$J" --min-api 24 --output all3.jar $(find cls -name '*.class' | sort)
chmod 400 all3.jar
CLASSPATH=$PWD/all3.jar LIB_APK=~/SpektraLab-apk/app/build/SpektraLab-complete.apk \
  /system/bin/app_process /system/bin LibProbe3 /sdcard/Download portrait light
```

—— 报告结束 ——
