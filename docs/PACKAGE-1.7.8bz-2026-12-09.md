# SpektraLab 1.7.8bz / 1003 — 批量导出 + 照片栏自由框选

日期：2026-12-09 · 本地交付，未安装、未发版。

## 交付

| 项 | 值 |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8bz-arm64-v8a.apk` = `SpektraLab-dev.apk` = `app/build/SpektraLab-complete.apk` |
| 大小 | **30,669,701 B** |
| SHA-256 | **`190d5881885e93007eb44685a3c089fc7b6183307311ca9fecd9f9a771a97c32`** |
| 版本 | 1003 / 1.7.8bz（两棵树 manifest 已同步） |
| classes.dex | 1,989,748 B，md5 **`251736093a4a63f07fe96efee7e50c2a`** |
| 签名 | v2+v3，证书 `ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`（可覆盖 1002） |
| 包内 .so | engine `5bb6a50922d4ca391ae16837667c3907`、fotu host `4bd1ae931a063fda9012ec5392a35d2a`、fotu jni `06378d6ee103e15dd56d790969962cab` —— 与 1002 **逐字节相同** |
| 结构 | 11 库 DT_NEEDED 全解析、67 SPIR-V、16 KiB 对齐、`zipalign -c -P 16 4` ok |

## 改了什么

### 新文件

- **`app/src/main/java/app/spektralab/BatchMarqueeGrid.java`**（约 648 行）：4 列 1:1 联络表，自定义 `ViewGroup` + 自绘 `TileView`；所有缩略图、序号、边框、选框都在 Canvas 上画，没有每格嵌套布局。
  - **手势状态机**：点击（≤6 dp）切换单张；`框选` 开启时按下即拦截父级滚动、移动 >6 dp 拉框；未开启时**长按 220 ms**（轻触觉）进入框选，移动 >8 dp 取消长按、正常滚动；鼠标按下即准备拉框。
  - **智能增/减**：起手点在未选中格 → 增选（强调色实线，`+N 张`）；起手点在已选中格 → 反选（暗红虚线，`−N 张`）。松手时按网格顺序提交。
  - **滚动**：内容超过 208 dp 上限时自管纵向滚动；拖到上下边缘 24 dp 内自动滚并持续更新选框。
  - 缩略图按 EXIF 正向（与相册 1.7.8bv 同一规则），未选中 0.42 亮度 + 0.55 饱和；已选中 2 dp 强调色边 + 17 dp 序号；`当前` 与帧号角标。
- **`app/src/main/java/app/spektralab/BatchThumbs.java`**：缩略图解码（`loadThumbnail` → `BitmapFactory`+EXIF → `ImageDecoder`），带「无 tag 时按 MediaStore 宽高比反推 90°」的兜底；HARDWARE 位图转软件位图。

### `MainActivity.java`（+1180 / −66 行）

- 导出面板重写（高度上限 76%）：
  - 48 dp 头部：`EXPORT` / 导出照片、ⓘ 说明、**◐ 配色**（自绘半圆；点了立即重开面板换色并持久化，暗房其它面板沿用「下次启动生效」的既有规则）、关闭。
  - 42 dp「导出范围」两格：`当前照片` / `批量 · 已选 X / Y 张`（全选时 `批量 · 全部 Y 张`）。
  - **批量照片栏**：工具栏（当前照片栏 + 强调色计数 + 框选/全选/反选，26 dp）+ 网格 + 提示行；切换范围时 **280 ms `PathInterpolator(0.22,1,0.36,1)`** 展开/收起，滚动区高度同步过渡。
  - 格式卡 56 dp；批量状态条（左侧 2 dp 强调色，张数 + 实测口径预估）；单张模式隐藏，批量时提示条（hint）收起，两者不重复说话。
  - 主按钮实时联动；**零选中置灰**并写「请选择至少 1 张照片」。
- 批量导出改为**按 picks 顺序写**（Frame 引用快照，不是索引）；`startBatchExport(format, tier, picks)`。
- **实时画质进批量**：SPK 的 `live` tier（1600）现在是合法批量档；fotu 仍只提供原图全尺寸（`exportSizeAvailable` 早已限定）。
- **逐张冲印进度**（覆盖在弹窗内，真实事件驱动）：标题/百分比、2 dp 进度条、`FRAME n/N · MP` 遥测、逐张队列（等待/解码/冲印/✓ 或 ×）、取消导出 → 完成后 `完成`。百分比 = 已处理文件数，**不做假的逐带进度**。
- 导出期间面板锁住返回键与外部点击（取消导出仍在）；`showBusy` 在批量期间不再于弹窗后面升起 READING 板子。
- 说明页「批量」段更新：点选/拉框、序号即写入顺序、格式与尺寸同上、实况与显影要动图。

## 探针（装包前）

`BatchProbe`（已删除）：`app_process` + 真实字体 + 合成图，393 dp 宽：

```
grid 1277x676 … children=10
tap1 [k3]
marquee-select [+[k5, k6, k7]]
marquee-deselect [+[k5, k6, k7], -[k1, k2]]
longpress [+[k5, k6, k7], -[k1, k2], +[k8, k9]]
after-scroll taps=[k3] marquees=3        ← 滚动结束不会误触成点击
thumb exif6 225x300                      ← 1200x900 + ORIENTATION 6，只转一次
eight 1277x654                           ← 8 张两行不滚动
```

- 截图：`/sdcard/Download/batchprobe/grid-{selected,marquee,deselect,after-marquee,dark,eight}.png`，用 PIL 核对过选中/未选中/虚线红框/序号。
- **探针抓到的两个真 bug**：① 滚动分支会重锚 `downY`，抬手距离≈0 → 每次滚动都误判为点击（已加 `dragged`）；② 网格可滚动时根本不 arm 长按 → 10 张的卷上长按失效（已改为始终 arm，移动 >8 dp 取消）。
- 字体度量（真实 TTF，393 dp）：工具栏 288.8 ≤ 359、范围格 152.5 ≤ 177.5、CTA 263 ≤ 361、进度遥测 204 ≤ 329，全部不溢出。
- 门禁：audit swallowed **467 < 490**、其余基线；contract **19/19**。

## 边界（未验证 / 有意为之）

- **未装真机**（无 adb）：版面观感、弹簧/展开动画、长按触觉、编辑区外滚动冲突、120 Hz 手感都要实机点一次。
- 边缘自动滚动未在真机验（离屏未 attach，`postOnAnimation` 不驱动）。
- 批量默认**整条照片栏全选**（保持旧批量语义）；要子集先清空或直接点选。
- ⓘ 仍是原有的整页说明 sheet，不是原型里的三卡浮层。
- ◐ 只立即刷新导出面板；暗房其它面板按设置页既有规则下次启动生效。
- 进度百分比只按文件推进；单张内部的解码/冲印阶段是文字，不伪造百分比。

## 复现要点

- `bash app/build/build-dex.sh` → `bash build-apk.sh`（顺序执行，勿并行）。
- 探针运行前把 `classes.dex` 打成 `ZIP_STORED` jar 并 `chmod 400`；APK 不进 CLASSPATH。
- 打包前必须删除 `BatchProbe.java` 再重编 dex（strings 检查 0）。
