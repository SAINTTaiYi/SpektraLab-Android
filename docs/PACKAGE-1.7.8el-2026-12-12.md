> **已被 1.7.8em / 1068 取代**（1.7.8el 未装过；em 补了「没设片边也画片条」的那一半，见 `PACKAGE-1.7.8em-2026-12-12.md`）。

# 1.7.8el / 1067 — 胶片强度在「片门自带画框」上叠出双重曝光（SL-261212-AF60）

## 一、症状
用户截图（vivo V2502A，Mali-G1-Ultra MC12，1.7.8eg/1062）：FOTU + Kodak Verita 200D +
Crystal Archive，片门 Super 35，画面里**整张照片出现两份**——一份满幅、一份略大并向四周
外扩，读作重影 / 双重曝光；上边是 super35 的橙带与齿孔，说明画布确实是带画框的片条。

记录号 `SL-261212-AF60`。D1 轨迹里：
```
11:25:34 border   fotu pf=none card= gate=super35 film=fotu:verita200d
11:25:35 develop  verita200d/crystal-archive edge=1664 rebate=true -> 1266x2338
11:21:02 strength overlay 1152x1536 in 9 ms      ← 胶片强度已离开 100%
11:32:11 develop  verita200d/crystal-archive edge=0  rebate=true -> 3117x5753  (导出)
```
`border | spk … on=false` ⇒ `overscanOn == false`；`pf=none` ⇒ `pfKind == null`。

## 二、根因（两条）
1. **`borderAroundPicture()` 不认识「片门自带的画框」。** 1.7.8 把「印刷边框」那一行删了，
   `pfKind` 不再由 UI 写；七个画框片门（super35 / 16mm / super8 / 4x5 / instax×3）由
   `fotuSlots` 里的 `pfDraw` **仅凭片门**发出 `pf:film;pfg:<gauge>`（`pfDraw` 不要求
   `overscanOn`）。而 `borderAroundPicture()` 只读 `overscanOn` / `frameTemplate` / `pfKind`
   ⇒ 画布明明是带画框的片条（1266×2338 里画 1247×1664，画框占 14% 顶/底），它却回答「没有边框」
   ⇒ `strengthMixFits() == true` ⇒ 胶片强度把**整幅原图按画布比例中心裁剪**后铺回画布：
   成片 1247×1664、叠层按 1266×2338 的 0.54 比例裁剪再放大 1.39× ⇒ 以画布中心为原点向外
   放大的第二份画面。**几何完全吻合用户截图**（中心外扩、女孩向左、男孩向右、树向上）。
2. **fotu 的导出混合没有这道闸门。** `MainActivity` 里 fotu 导出是
   `final boolean mix = "jpeg".equals(format) && strengthMixActive();` ——
   只有「强度 < 100」，**没有 `strengthMixFits()`**（spk 的 `exportJpegMixed` 有）。
   于是片边 / 画框 / 裁切 / 旋转下的 fotu 成片文件同样被稀释成双重曝光
   （本次 `SpektraLab_1797075127829.jpg` 3147×5753 亦是，用户随后删掉了它）。

验证（`~/spk-debug/cpphost/fh_slots_ea`，当前 1062 包内同一份 host）：
`pf:film;pfg:super35` + 1536×2048 测试图 → `canvas 1266x2338, picture 1247x1664 at 10,337`；
把原图按 0.5415 中心裁剪后 50 % 混上去，得到的正是本次截图的双重曝光形态。

## 三、修法（只改 Java，`MainActivity.java`）
1. `borderAroundPicture()` 增加一行：
   `if (isFotuStock(filmStock) && isPrintFrameGauge(overscanFormat)) return true;`
   （super35 / 16mm / super8 / 4x5 / instax×3 在 fotufilm 上一律视作边框；spk 不受影响）
2. 新增通用兜底 `canvasIsFramed(w, h)`：画布宽高比与画面宽高比相差 >1 % 即视为「被边框包住」。
   覆盖「哪一种边框都算」——这是双重曝光这一族（27149 的裁切、SL-261126-72FE 的片边、
   本次的 super35）最后一次复发。
   新增 `strengthMixBlocked(w, h) = !strengthMixFits() || canvasIsFramed(w, h)`，用于：
   - `applyStrengthToCanvas`（画布，两引擎）
   - `exportJpegMixed`（spk JPEG 导出）
   - `applyStrengthToBitmap`
3. fotu 导出：`mix = "jpeg".equals(format) && strengthMixActive() && strengthMixFits()`；
   `mixFotuFileTowardsSource` 再按画布尺寸兜底（`canvasIsFramed`），不满足直接返回原文件。
4. `sptvComposePpm`（水印路径）同样加 `!canvasIsFramed(...)`。

行为：胶片强度在「片边 / 画框（含七个画框片门）/ 画框模板 / 裁切 / 旋转」下**不混合**，
出厂画布与成片文件都保持一张完整的照片——这正是「冲印」页那行说明写的话
（「片边 / 画框 / 裁切 / 旋转后不混合」），此前只是没把「片门自动带的画框」算进去。

## 四、验证
成品 APK 的 `classes.dex`（`app_process` + 反射，`/sdcard/Download/mixfits.txt`，已删）：
```
A fotu 135 off      fits=true  framed(1152,1536)=false framed(1266,2338)=true
B fotu super35 off  fits=false framed(1266,2338)=true      ← 本版修复
C fotu instax-wide  fits=false
D fotu 135 on       fits=false
E spk super35 off   fits=true                              ← 第一引擎不受影响
F fotu crop 0.8     fits=false
G fotu pfKind=film  fits=false
```
D1 的真实画布：成片 1152×1536（无边框）→ 混合照常；1266×2338 / 1908×3539 / 3117×5753
（super35 / 135_half / 导出）→ 三个独立判据（`pfDraw` 片门、`overscanOn`、宽高比）都会拦下。

门禁：`scripts/audit.py` 9 条全绿（swallowed 487 < 490）；`tools/contract-tests/run.sh` 19/19；
11 库 DT_NEEDED 全解析；67 SPIR-V；16 KiB 对齐；v2+v3（证书 `ecb8a401…`）。

## 五、交付
`/sdcard/Download/SpektraLab-1.7.8el-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,927,827 B，SHA-256 `73fec2e3a8cc298c6b7a1c9e0e57d5e56b9f6c68798cdc2ce936c2edac40c917`
- `classes.dex` 2,285,312 B md5 `a04c9278ddad79c8d4385a444742dccd`
- 11 个 .so 与 1066 逐字节相同（engine `e1a9cfe6…`，libraw `c4eb1107…`，fotu host `a4467911…`）
- versionCode 1067 / versionName 1.7.8el（APK 内 binary manifest 实测）
- 未装真机、未发版、未提交

## 六、边界
- 只在 1062 上报（线上只有 1062/1063/1064），1063/1064 同样有这两个洞。
- 带画框时胶片强度「不混合」是既有语义（说明行已写明），不是本版新增限制。
- 判断依赖 `filmStock` 的 `fotu:` 前缀与 `overscanFormat`；从旧 look 恢复的 `pfKind`
  仍在闸门内，不受影响。
