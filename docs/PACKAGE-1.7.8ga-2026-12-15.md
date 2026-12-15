# SpektraLab 1.7.8ga（1108）· 创意工坊对比图「纯黄」根因与修复

## 一、症状

`recipes` 表 `local-1797262012108`（PORTRA400 杭州）在创意工坊打开后，检验单右半是**整片纯黄**：
左边是原图（正常），右边 (255,255,1) 铺满，没有任何细节。同表另外三条 `img=1` 的行右半都正常。

## 二、根因（两条，叠在一起）

### 1. 右半不是照片，是「没有成片」时的 ColorMatrix 猜测

`Library.uploadStrip` 在 `sample.picture == null`（这一帧从没导出过）时走 `compareStrip(left, null, r)`，
右半 = 左半套 `gradeMatrix(r)`：

```java
final float gain = (float) Math.pow(2.0, r.ev);     // 2^4   = 16
final float warm = r.tempK * 0.18f;                // 10.4 * 0.18 = 1.872
B 增益 = gain * (1f - warm)                        // 16 * (-0.872) = -13.95  ← 负
```

蓝通道增益为负 ⇒ 蓝被夹到 0；R、G 被 ×45.9 / ×16 顶满 ⇒ **整幅 (255,255,0)**。
用条图左半重算，得到 255.0/255.0/0.0，与服务器上那半实测 255.0/255.0/1.1 逐像素吻合（JPEG 底噪）。

### 2. 为什么这两个数会越界：九个数直接塞了别的量纲

`MainActivity.presetFor`：

```java
r.ev    = lk.cameraEv;          // 相机曝光补偿，这条是 4
r.tempK = lk.viewTemperature;   // 光学温度滑杆值，这条是 10.4（Recipe.tempK 的语义是 -1..1）
r.contrast = lk.viewContrast;   // 同上，±100 量纲
r.sat      = lk.viewSaturation;
```

服务端 `worker.js` 按自己的 schema 夹取（`ev: [-3,3]`、`tempK: [-1,1]`），所以**面板显示的数字是被夹过的**
（+3.00 / 7000K），而条图是拿没夹取的 4 / 10.4 画的 —— 于是「数字看着对，图是黄的」。

## 三、改法（只动 Java，引擎与 assets 未改）

### A. 真冲，不再猜

- 新增 `MainActivity.developRecipe(Recipe, Bitmap, px)`：把配方写进字段（借用新拆出的 `assignLookFields`），
  在 `renderMutex` 内跑**一次真的显影**，然后原样还原。
  - 第二引擎：`fotuDevelopFrom(...)`（画布/导出用的同一个调用，`view:` 槽一起带上）。
  - 第一引擎：`engine.openOpaqueBitmap` + `applyParamsTo` + `renderBegin("copy")`，与画布同一套参数构造。
  - 借用期间 `rendering/fotuRendering = true`、`recipeHold` 置位；`captureLook()` 在该窗口内返回借用前的快照，
    绝不会把配方当成当前帧存下来。
- `applyLook` 拆成 `assignLookFields(Look)`（只赋值，含 `refreshLatitude`）+ 界面刷新两段 —— 单一真源，
  开发用的就是画布用的那份列表，不会漂移。

### C. `gradeMatrix` 夹取（最后一档兜底）

`ev` 夹 ±3、`tempK` 夹 ±1、蓝增益 `max(0.05, 1-warm)`。探针实测：tempK=10.4/ev=4 时 B 增益 **+6.56**（此前 −13.95）。

### D. 显示端：伪图识别 + 本机现冲

- 条图到达后按 16×16 采样判「整半近单色（sd < 3）」——伪造的右半必然如此（纯黄 sd 0.6、夹取后的近白 sd ~2），
  作者的真成片不会。
- 判伪 ⇒ 丢掉右半，用条图**左半**（作者那张压缩原图）本机现冲 720，落盘
  `filesDir/recipe_render/<id>-<lookHash>.jpg`（LRU 60 张）；第二次打开只解码。
- 面板那行跟着状态走：`作者对比图` / `按配方现冲` / `成片 · 本机冲印` / `近似预演 · 成片以暗房为准`。

### E. 上传端：没有成片就现冲

`uploadStrip` 在 `sample.picture == null` 时先在条图 worker 上现冲 720 再拼条图（不再写伪图）。
**注意在 `submit(...)` 里跑**：`load(...)` 的回调在主线程。

## 四、验证

| 项 | 结果 |
|---|---|
| `applyLook` 拆分 | 原 350 条语句 → 297 赋值 + 52 界面，逐条对账**无丢失/无新增** |
| `flatHalf` 探针（包内真实类） | 纯黄 true、近白 true、**条图左半 false**、条图右半 true、null true |
| `gradeMatrix` 探针 | tempK=10.4/ev=4 → R 9.440 / G 8.000 / **B 6.560**（>0）；范围内 tempK=0.5/ev=0.5 → 1.963/1.644/1.678 |
| 真冲 720（fotu CLI，同一条的 view 槽） | mean 154.9/135.2/133.3，sd 48–53 —— 正常暖调人像，非平幅；417 ms |
| 引擎耗时（本机） | spk 540×720 渲染 **55–58 ms**；fotu 720 全流程 **561 ms 冷 / 399 ms 热** |
| 门禁 | audit 489<490、契约 19/19、12 库闭合、67 SPIR-V、v2+v3、16 KiB 对齐 |
| 包 | 31,317,089 B，sha256 `73fa433f…`，dex `c5766ba5…` = `app/build/dex`，无探针串 |

样张：`/sdcard/Download/SpektraLab-cmp-1797262012108.png`（左 原图 / 中 现在的纯黄 / 右 真冲 720）。

## 五、边界

- 真冲的源是**条图左半（720 压缩原图）**，颗粒/MTF 按 mm/px 缩放 ⇒ 比作者全尺寸成片略粗，物理上正确。
- 有作者真成片的行**不重渲**（一次网络 + 解码，零成本）。
- `lookJson` 缺失的行（989 之前）无法现冲，退回夹取后的近似并如实标注。
- 渲染中（画布/导出）时本机现冲会让位，最多重试 4 次、每次 900 ms。
- 未装真机：面板四态观感、真机现冲耗时、连续开关检验单的缓存命中。
