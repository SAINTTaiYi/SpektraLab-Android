# 1.7.8ec / 1058 — SPTV 广电级台标水印（边框页第 4 层）

本地交付，未装真机、未发版、未提交。

## 1. 文件

- APK `/sdcard/Download/SpektraLab-1.7.8ec-arm64-v8a.apk` = `SpektraLab-dev.apk` = `app/build/SpektraLab-complete.apk`
- **31,210,451 B**，SHA-256 `d5e3173193df96b7b345da4cc4a19435aabb965acb7086312cb4aee4f3adbfa8`
- `classes.dex` 2,244,328 B，md5 `cce207e992bdcc95a5fede202b6d8353`
- 包内 `libspektrafilm_engine.so` `31a6dd9c…`、`libfotufilmhost.so` `a4467911…`、`libfotufilmcodecs.so` `5292dd02…` —— 与 1.7.8eb 逐字节相同（这次一行 C/C++ 都没改）
- `fotufilm/assets.id` `633d29999f3cae9a`（新增 `io/display-P3.icc`，所以解包指纹变了）
- 证书 `ecb8a401…`，v2+v3；`apk-assets` 67 SPIR-V；`check-libs` 11 库全解析

## 2. 新增与改动

新增 3 个 Java 文件（两棵树同 md5）：

| 文件 | 作用 |
|---|---|
| `SptvWatermark.java` | 渲染器：4 条手绘字形、3.5× 超采样双线镂空、13 磨砂胶囊、直播标、底栏联播 |
| `Ppm.java` | 读 fotufilm 的无损 P6 PPM（一次 JPEG 编码，没有二次压缩） |
| `IccPatch.java` | 流式替换/提取 JPEG 的 APP2 ICC（P3 580 B / sRGB 588 B），不动 EXIF/XMP |

改 `MainActivity.java`：

- `Look` 加 20 个 `sptv*` 字段 → JSON `sv*` 键 → `captureLook/applyLook/defaultLook/clearBorderLook` 全链；
- 边框首页第 4 行「SPTV 水印 / BROADCAST BUG」→ 第 4 个子页（`openEdgePage(4)`）；
- 「印刷边框 → 边框样式」picker 末尾加「SPTV 趣味水印」；选中它清 `pfKind / overscan / 画框模板`（一张图只有一层材料）；
- `CompareView` 在 `drawFit(base)` 之后、用 `dst` 映射到照片像素坐标，调同一个 `SptvWatermark.draw`；
- 导出：SPK JPEG 强制走 `exportJpegMixed`（Java 侧成片 Bitmap，glow → 强度混合 → 水印 → `writeBitmapJpeg`）；fotu JPEG 改出 PPM → 读 → 强度混合（如有）→ 水印 → 单次 JPEG 编码 → 回填 P3 ICC；
- 行式大图（≥60 MP JPEG / RAW）在 SPTV 开启时不再走 native 行式（那条路在引擎内部编码，Java 插不进去）；
- 非 JPEG 导出给一次明确提示 + `sptv` 日志（TIFF/DNG 是母版）；
- `tools/i18n/en.tsv` +53 条（只翻 UI 标签；水印文案是内容，用 `SpannableString` 绕过 `Lang.t`）。

## 3. 渲染器移植要点

- 字形严格照抄原型的 72 单位坐标：`S` 宽 64、`P` 宽 62（`EVEN_ODD` 内孔）、`T` 宽 62、`V` 宽 66；`x = 0 / 67.5 / 127 / 185.5`，总宽 251.5，`skewX = -0.277`（-15.5°）。
- 双线：`bufOuter` 实心 → `DST_OUT` 以 `2×wall` 侵蚀 → `bufRibbon = outer − inner` → `SRC_IN` 金属白渐变；内腔 `rgba(12,24,44,0.30)`（HD 0.20）；外描边 1.6 单位。
- **阴影烘进位图**（软件 Canvas 的 `BlurMaskFilter`），因为硬件 View Canvas 会忽略 `setShadowLayer`，预览与导出必须同一张 sprite。
- `13` 胶囊：纵向钢蓝渐变 + 上半椭圆白色高光（`clipPath` + `drawOval`）+ 1.2 单位渐变描边 + `0.92×` 压缩数字。
- 副标：**居中于 SPTV 本身**（不是 SPTV+13），`0.64×bugH`、`0.95×` 压缩、三空格字距。
- 底栏：`totalH = min(h*0.24, u*(竖 0.215 / 横 0.114))`，上层 67 %（分类 37 % + 主标题 63 %），下层 33 %；左地球模块 + 红时间块，右三层；主标题按可用宽自动缩字号；滚动文字截断成省略号，绝不压右侧迷你标。
- 图层透明度：`saveLayerAlpha(局部 bounds)`，不是整幅（20 MP 时整幅 layer 是 80 MB，200 MP 是 800 MB）。
- 字形缓存：`LinkedHashMap`（4 条，访问序）+ 同步；**淘汰不 recycle**（另一线程可能正在 draw）。

## 4. 验证

- 离屏探针 `~/spk-debug/sptv-probe`（`app_process` + `Typeface.createFromFile`）：
  - 1800×1200 / 1200×1600 / 1920×1080 三种画幅；白底、夜景、日落；
  - `classic / hd+bold / redp / thin`；`alpha 100%`、`scale 130%`；
  - 超长主标题：字号自动缩小且完整无截断；
  - 样张 `/sdcard/Download/sptvshots/`（已删，见报告末）。
- 真实 fotufilm 成片：`fh_slots` 出 `1200×650` PPM → `Ppm.read` → 水印 → `Bitmap.compress(98)` → `IccPatch.replace(P3 580 B)`；PIL 复核 `icc 580`、JPEG 可解、EXIF APP1 保留。
- **包内 dex 与源码逐字节相同**：把 APK 的 `classes.dex` 与探针 `d8` 合成单 jar，跑同一 PPM 路径，输出 `fotu-bug.jpg` md5 `c2da848009a4339a19230034f29481a5`，与源码版 `cmp` 为空。
- `scripts/audit.py` 9 条全绿（swallowed 482 < 490）；契约 19/19；`check-libs` 11 库；67 SPIR-V；`zipalign`/签名由 `build-apk.sh` 验证通过。
- `pack-fotu.lz` 2,462,238 B，含 `fotufilm/io/display-P3.icc`；`assets/pack-fotu.id` 同步。

## 5. 已知边界（真机验收时注意）

1. **未装真机**：面板版式、`CappedScroll` 滚动、滑杆跟手、`saveLayerAlpha` 在 Adreno 上的实际开销、英文界面还没实测。
2. **SPTV 只进 JPEG**。TIFF / DNG / Ultra HDR 是母版或已写好的 gain-map 容器，`exportImage` 会 toast 说明。批量导出每张走同一路径，所以 JPEG 批量全带水印。
3. **≥60 MP 的 JPEG 全尺寸导出**：SPTV 开启时不能走 native 行式（引擎内部编码），改走整幅 Java 合成；201 MP 需要 800 MB 的 Bitmap，内存不够会诚实报 E-1003，不会悄悄给一张没有水印的图。
4. **fotufilm 200 MP + SPTV**：PPM 600 MB + Bitmap 800 MB，同上。
5. **水印文案不翻译**：`新闻 / 直播 / 星期五 20:03` 等是画面内容，UI 里也用 `SpannableString` 原样显示；界面标签（台标透明度、模块名…）才翻英文。
6. **开启 SPTV 会清掉片边/印刷边框/画框模板**（可逆），因为水印只属于画面；它不会自己恢复。
7. **旧 look 没有 `sv*` 键**：一律按关闭处理，不会把上一次的水印带到新照片。

## 6. 复跑

```
cd ~/SpektraLab-apk
./app/build/build-dex.sh && bash build-apk.sh
```
探针：`cd ~/spk-debug/sptv-probe && CLASSPATH=probe.jar /system/bin/app_process /system/bin app.spektralab.SptvProbe <fontdir>`
