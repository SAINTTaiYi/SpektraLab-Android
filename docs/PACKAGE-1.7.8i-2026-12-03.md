# 1.7.8i / 934 — 相册页重做（接触印样）

## 设计来源

翻的是**停在概念稿上的那一类**，不是现成 app 的截图：

- **Grain**（DraftScreens）：暗房仪器，chrome 不带 accent，照片是唯一的颜色，读数全部 mono。
- **Roll**（DraftScreens）：白纸 + 暖灰、零阴影、发丝线分隔，日期用衬线斜体，计数用 tabular。
- **Contact sheet**（21st.dev / Framer / Design Lounge / Animorio 的同一套语汇）：35mm 条、齿孔、edge print、帧号、红蜡笔圈 keeper。
- **Spool / Selects**：作品集作为一条连续胶片。

取的是**它们的骨架**：一条胶片条 + 帧号 + 日期作为索引 + 发丝线。没有取任何一张稿子的色块、破格、留白比例，也没有取它们的 accent。

## 改了什么

`Library.java` 一页，四组：

1. **Header 多一个「卷数」**（8 sp mono，tabular）。接触印样先报它有几卷，再给一张图。
2. **「最近编辑」= 一条胶片条**。原来是 96 dp 的卡片；现在是 76 dp 见方的帧，**帧右下角是帧号**（`001`，6.5 sp mono，黑底白字），**帧下方是胶片名**（7 sp，去掉厂名前缀：`PORTRA 400` / `800T` / `C200` / `HP5 PLUS`）。横向 12 帧。
3. **「按胶卷」行右侧加三帧微型条**（3 × 28 dp）。一行就是这张接触印样的一行：卷名、卷里前三帧、张数。
4. **「最近照片」按天分组**：每天一条 `03 DEC`（7 sp mono）+ 1 dp 发丝线，组内仍是 3 列 1:1，**每格右下角是帧号**（`001`…，黑底白字）。

没动的：纸面/墨色/靛蓝 token、Host 接口、数据来源（`frames` = 照片栏，`MediaStore` = 最近照片）、空的/加载态。

## 验证

离屏真控件渲染（`LibProbe2`，`app_process`，1339 × 3000 @ 412 dp），亮/暗两版：

- `/sdcard/Download/lib2-light-0.png`
- `/sdcard/Download/lib2-dark-0.png`

版式实测：header 54 dp、导入 52 dp、胶片帧 76 dp、卷行 56 dp、照片格 3 列 1:1、日期头 7 sp；没有溢出、没有截断（胶片名改短名后完整）。

## 包

`/sdcard/Download/SpektraLab-1.7.8i-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **41,870,624 B**，SHA-256 `1836607a1943731e3c63ed5d48fc6398713ac28e156f346e785529646f8d3cf1`
- 934 / 1.7.8i，v2+v3，证书 `ecb8a401…`，`zipalign -c -P 16 4` ok
- 包内 dex `e0332a6f…`（只有 Java 变）、`assets.id` `3a09e78c…`（assets 没动，App 不会重解包）

## 未验

没装包：真机上的横滑手感、点击回冲印、暗色下缩略图的观感、121 支胶片的列表滚动（这页只显示最近 12 帧和 4 卷）。
