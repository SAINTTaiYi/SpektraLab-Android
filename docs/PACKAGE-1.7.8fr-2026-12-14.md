# 1.7.8fr / 1099 — 批量导出用「画布上的配方」（2026-12-14）

## 报障
「导出 **Ultra HDR** 照片时，测光方式我选的是**平均**，**单张照片导出是正常的**，
**批量照片导出时，测光方式就自动变成了保护高光**。」

## 根因：批量一直按「每张自己的配方」，而 RAW 的配方里预置的是保护高光
- `startBatchExport` 里 `lookForBatch(f, home)` 旧逻辑：**帧自己有胶片就直接返回帧自己的
  look**（整份，含测光）；只有帧没有胶片时才拿画布的胶片/相纸去补。
- `loadImage` 的开头把 `look.meterMethod` 预置成 `isRawFile ? "protect_highlights" : ""`
  —— 一张 RAW 只要没人动过测光，它的 look 里就是保护高光。
- 于是画布上是平均、被选中的其它 RAW 是保护高光；批量逐帧 `applyLook(photo.look)`，
  测光芯片在队列走片时**当着用户的面翻成保护高光**，出片曝光也跟着变。
- 单张导出走的是**字段** `meterMethod`（`exportImage` 的 `sanitizeMeter(meterMethod)`），
  所以单张永远是画布上的那个值 —— 两条路读的不是同一份数据，这就是「单张正常、批量变了」。

## 改法（只改 Java，两个文件）
1. **`MainActivity.lookForBatch`**：画布有胶片时，**每张都用画布的整份配方**
   （胶片、相纸、测光、曝光/放大机曝光、颗粒、光晕、分级、view…），
   再 `keepFraming(patched, own)` 把**这张自己的构图**盖回去：
   裁切/旋转/拉直/翻转/片门/片边（含雾、漏光、片号、边缘印字）/日期/画幅/画框模板。
   这与「预设」用的是同一个 `keepFraming` —— 配方不是构图。
   画布没有胶片时仍然返回帧自己的 look（没有配方就没得显影），`startBatchExport` 会跳过。
2. **`ExportSheetV6.refresh`**：批量模式下 `noteText` 改为
   「批量按画布上的胶片与参数冲洗；每张保留自己的裁切、片边与日期」，
   规则在开跑前就能看见（旧文案那行是引擎能力说明）。旧注释
   「Batch has no one look to capture. Every frame exports its own」一并改掉。
3. i18n：`tools/i18n/en.tsv` +1 条（`A batch develops with the canvas' film and settings;
   each frame keeps its own crop and rebate`）。

## 证据（不装包）
`~/spk-debug/lookbatch/LookBatchProbe.java`：`Unsafe.allocateInstance(MainActivity)`
+ 反射调 `lookForBatch`（不需要 Context / 窗口）。
- 画布 Portra 400 + Endura + 平均 + 颗粒 1.4 + EV +0.7 + turns 1 + 120_6x9；
  帧 C200 + Crystal + 保护高光 + turns 2 + cropW 0.82 + 135_half + 日期开
  ⇒ 出：胶片/相纸/测光/颗粒/EV **全是画布的**，turns 2 / cropW 0.82 / 135_half / 日期
  **全是帧自己的**，源 look 未被改写。
- 画布无胶片 ⇒ 帧自己的 C200 保留。
- 帧没有 look ⇒ 拿到画布配方（含配方自己的构图）。
- **14/14 PASS**，两轮：① `javac` 出的 class 打成单 jar；② **从成品 APK 解出的
  `classes.dex` + 探针 class 用 d8 合成一个 jar**（`pkgdex.jar`）再跑，同样 14/14。
  结果文件 `~/spk-debug/lookbatch/lookbatchprobe{,-pkg}.txt`。

## 门禁
- `scripts/audit.py`：9 条全绿，swallowed **489 < 490**。
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- 12 库闭包（`check-libs.py`）、67 SPIR-V、`zipalign -P 16 4`、v1+v2+v3
  （`META-INF/ANDROIDD.SF/.RSA` + APK Sig Block）。
- **引擎与全部 `.so` 与 1098 逐字节相同** ⇒ Z50 金标 `913ed9890ef57520` 无需重跑
  （`libspektrafilm_engine.so` `57c5d61c…`、`libraw.so` `8c67d26c…`、
  `libfotufilmhost.so` `9660ac42…`）。

## 交付
- `/sdcard/Download/SpektraLab-1.7.8fr-arm64-v8a.apk` = `SpektraLab-dev.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **31,317,089 B**，SHA-256 `726369bfa89ad03e8ee9780ba0cadeab13f88275f88700f49b6b71164f8b2089`
- `classes.dex` 2,373,776 B，md5 `1fcd3061f42184132ba40dae1bc509fd`
- `versionCode 1099` / `versionName 1.7.8fr`（`getPackageArchiveInfo` 读包确认）
- 两棵树 `MainActivity.java` md5 `65ce9c7772c7b7a8d119011d93362c31`、
  `ExportSheetV6.java` `3c9d0aee46f3cd03fb0f3521c6782b27`、
  `tools/i18n/en.tsv` `c7bd00843b500175ad56688fa3c3a54b`
- **未发版、未 push、未动 KV / Release / update.json；未装真机。**

## 边界（写在前面）
- **语义变更是有意的**：一卷一条配方。若某张想让批量用它自己存的胶片，现在做不到
  ——要换胶片就换画布上的。回退只需把 `lookForBatch` 恢复成「帧自己有胶片就用帧自己的」。
- **停在「原图」的帧仍按原图导出**（`Frame.original` → `exportOriginal`，与配方无关）。
  没顺手改：强行显影会把这张的「原图」状态一起写掉（`saveLookIntoFrames` 会记
  `f.original = showingOriginal`），那是丢状态而不是修 bug。
- **画框模板仍在批量里单张失败**（`advanceBatch` 的「画框模板需单张导出」），未动。
- 构图之外的字段全部跟画布走 —— 包括 `filmStrength`（胶片强度）、view 66 数；
  片边/画框存在时强度混合本就不生效，那条闸门没变。
