# 1.7.8cn / 1017 — 设置系统 v3（2026-12-09）

## 交付

- `/sdcard/Download/SpektraLab-1.7.8cn-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,755,717 B**，SHA-256 **`6fda2850bdffd4103e860acdab377c5670504e2c2c61fed520fa807f72856cf6`**
- versionCode **1017** / versionName **1.7.8cn**，v2 + v3 签名（同 debug 证书，可覆盖 1016）
- `classes.dex` 2,070,680 B，md5 **`f80bbfe0eb03025898a759545f1b6bdf`**
- `assets/pack-core.id` `7a3589965622cb24`、`assets/pack-fotu.id` `93b9483e825b93a7`
  —— 与 1.7.8cm **完全相同**，升级不会重解 48 MB 资源树
- 原生库与 1016 逐字节相同：engine `622d5071…`、fotu host `beabd12e…`、
  fotu jni `9ac5b15e…`、codecs `5292dd02…`、spkpack `21e2308c…`
- 离线快照：`~/spk-debug/setprobe/shots/`（15 张，含英文与深色）

## 结构

新文件 **`SettingsV3.java`**（约 1,800 行，纯 View + Canvas + ValueAnimator）：

- **一页 + 三子页 + 三浮层**：根页（外观 / 预览 / 工作区 / 关于）、
  外观与主题、关于与诊断、开源许可；HDR 强度（底部 sheet）、反馈与交流（居中 modal）、
  语言（底部 sheet）。预设 / 驱动绑定 / 实况容器仍走应用原有的 sheet（它们带真实状态）。
- **三个自绘控件**：
  - `BlockToggle` 42×22 dp、0 直角、无描边；200 ms `(0.22,1,0.36,1)` 滑动，
    按下时柄宽 16→19 dp；
  - `SegBar` 36 dp 柔和底槽 + 白/深灰滑块，240 ms；
  - `ExposureStrip` 实时拖动（尺子 / 轨道两种形态、双击复位 0.00 EV）。
- **`PaneScroll`**：自己写的滚动容器（`setTranslationY` 驱动 + VelocityTracker 惯性），
  没有 `ScrollView`、没有 `OverScroller` —— 既没有滚动条，也让离屏探针能驱动整页
  （本机 `app_process` 里 `new ScrollView` 会因 MIUI 的 `OverScrollerForTouchpadStubImpl`
  抛 SecurityException）。
- **字号是像素不是 sp**：全页 `sp * density * scale`（`COMPLEX_UNIT_PX`）。Activity 已经
  按 `font_scale` 覆盖了 `Configuration.fontScale`，再用 sp 会二次缩放 —— 预览 110%
  和重启后的 110% 必须是同一串像素。
- **推入转场**：320 ms，根页退 24% + 蒙层，二级页 100%→0，左缘只有 1 dp 结构线，
  **零 elevation / 零阴影**（关掉时彻底 GONE，右缘不会漏灰条）。

## 数据

`MainActivity` 里新增 `SettingsHost`（唯一出口）：

- `snap()` 一个 `Snapshot`（主题/字号/语言/方向/滑杆样式/六个开关/预设数/HDR 档/
  版本/记录号/驱动策略/实况容器…全部由 Activity 格式化好）。
- `fillDevice()` **只在诊断页打开时**调 `probeNow()`（它可能建引擎，不能让根页付这笔钱）。
- 所有写操作照旧：`ui` SharedPreferences、`DeviceReport.setEnabled`、`applyLensfun`、
  `DialBar.setStyle` + `invalidateDialBars`、`setArrivalAnim`、`spk`/`fotu` 重渲。
- `syncRoomBars()` 现在取 `settingsV3.bgColor()`：状态栏/导航栏跟设置页的纸同色
  （页面是 #FAFAF8 / #0A0A0B，不再是旧的 UI_PAPER）。

删掉的旧实现：`fillSettingsRoot/Theme/Lang/About/Licence`、`settingsGroup/row/switch/
checkRow/info/licenceBlock`、`SettingsSwitch`、`CheckMark`、`showOrientationSheet`、
`showSliderStyleSheet` —— **−26,984 B**（一次性源码差）。

## 英文

- `tools/i18n/en.tsv` +32 条（分区名、字号/配色说明、HDR 长文案、诊断/许可、
  `%d 组` / `已同步 %d 张` / `%.1f MP（内存上限）` 等模板）；`标准` 从 `100%` 改成 `Standard`，
  `跟随策略（默认）` 缩短成 `Follow policy`（值列在 393 dp 上不再挤成两行）。
- 新增 `Lang.probeEnglish(Context)`：离屏探针没有 prefs 也能强制英文，
  否则「英文界面长什么样」永远只有截图能回答一次。

## 验证（不装包）

`~/spk-debug/setprobe/SetProbe.java`（`app_process` + 包内真字体/真二维码资源，
393×852 @3.25 = 1277×2769，单 jar `chmod 400`）：

```
root-light / root-scroll / root-bottom / root-dark / root-xl
appearance / appearance-dark / diagnostics / licences
hdr-sheet / hdr-dark / feedback / lang-sheet
root-en / diagnostics-en          (Lang.probeEnglish)
```

- 内容高：标准 5,252 px（1,616 dp）、特大 6,042 px（1,859 dp）。
- 中英两套、深浅两套均无截断；**英文长句（如 Live photo container 的说明）会多折两行**，
  属预期（TextView 自己折行，行高随之增长）。
- `python3 scripts/audit.py`：9 条规则，`swallowed exception 467 < 490`，其余 0。
- `bash tools/contract-tests/run.sh`：**19 passed / 0 failed**。
- `bash scripts/check-shaders.sh`：**68 compiled / 0 failed / 0 orphan**。

## 未验证（需要真机）

1. 惯性滚动与 320 ms 推入的手感、120 Hz 观感；
2. 设置页里开始纵向滚动（尤其从滑杆/分段器上起手）是否顺畅；
3. 装包后 corner 转场 → 新页面 → `syncRoomBars` 的衔接；
4. HDR 预览切换即时生效后窗口色彩模式的观感；
5. 英文字号 特大 + 长值行（如 Live photo container）的极端折行。

## 与提示词的有意偏差

1. **「在仓库里读 LICENSE / AI 声明」仍打开浏览器**，没有内嵌全文 sheet：
   把 GPL 全文塞进 APK 只会多一份可能过期的副本；这两行原本就是仓库入口。
2. 字号/配色改动后，若「立即重新打开」还没点，页面下方会出现一枚**橙色实心按钮**
   —— 原型没有它，但重启是这套设置唯一真正的落点，没有按钮就只能杀进程。
3. 预设 / 驱动绑定 / 实况容器复用应用原有的选择 sheet（真实项、真实副作用）。
4. 反馈弹窗用**真二维码资源**（`wechat_qr` / `group_qr_2`），不是原型里生成的占位方块。
5. 根页「界面动画」沿用应用原话「文字逐字、边框、滑竿刻度、相纸条、页面转场；关掉更快」。

## 复现

```
J=$HOME/Android/Sdk/platforms/android-36/android.jar
cd ~/SpektraLab-apk
javac -source 17 -target 17 -cp "$J:app/build/classes" -d ~/spk-debug/setprobe/cls ~/spk-debug/setprobe/SetProbe.java
d8 --lib "$J" --min-api 24 --output ~/spk-debug/setprobe/set.jar \
   $(find app/build/classes -name '*.class') $(find ~/spk-debug/setprobe/cls -name '*.class')
chmod 400 ~/spk-debug/setprobe/set.jar
CLASSPATH=$PWD/../spk-debug/setprobe/set.jar /system/bin/app_process /system/bin \
   app.spektralab.SetProbe /sdcard/Download/setprobe /sdcard/Download/SpektraLab-1.7.8cn-arm64-v8a.apk
```
