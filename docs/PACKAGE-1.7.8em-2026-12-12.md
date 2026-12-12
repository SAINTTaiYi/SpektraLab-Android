> **已被 1.7.8en / 1069 取代**（未装过；en 在此基础上修 D1 的批量/取消/观片台 GL 崩溃）。

# 1.7.8em / 1068 — 「没设片边，它自己冒出来了」（vivo X300 Pro，2026-12-12）

## 一、症状
群报（宁波-robinking，vivo X300 Pro，1.7.8eg/1062）：FOTU + Kodak Vision3 500T + Crystal
Archive，**没有打开片边**，画布上却是一整条带齿孔的片条（上下橙边、左右齿孔）。截图里
「片边」页一次都没进过。前一条 `SL-261212-AF60`（vivo V2502A）的重影是同一个根的另一种表现。

## 二、根因（一条，两个入口）
**`pfDraw` 只凭片门就画印刷画框。** 1.7.8 删掉「印刷边框」行后，`fotuSlots` 里的
`pfDraw = withRebate && (isPrintFrameGauge(overscanFormat) || pfKind != none) && …`
—— 只要片门落在七个画框片门（Super 35 / 16mm / Super 8 / 4x5 / Instax×3）上，**不看
`overscanOn`、也不看用户有没有选过**，就直接发 `pf:film;pfg:<gauge>`。

而 `refreshEdgeFormats()` 又**把十七个片门一起称**（fotufilm 一帧不过滤），按
`|画幅比例 / 片门比例 − 1|` 取最近：4:3 的图正好落在 **Super 35（24.92×18.67 = 1.3347）**，
3:4 的图落在 135_half，但只要当前片门不在列表里，自动挑就可能挑到画框上。于是：
「导入一张 4:3 照片 → 片门被自动设成 Super 35 → 一条片条凭空出现」。

AF60 的 `border | fotu pf=none card= gate=super35` 与 `develop … -> 1266x2338` 就是这个状态；
他另外把「胶片强度」拨离 100，`borderAroundPicture()` 又不认这种画框，于是叠成双重曝光。

## 三、修法（五处，只改 Java）
1. **`pfDraw` 需要「被要求」**：`pfAsked = overscanOn || (pfKind != none)`；
   `pfDraw = withRebate && pfAsked && (…原条件…)`。片门单独存在不再画框。
2. **自动选门永不落在画框上**：`refreshEdgeFormats` 另记 `bestCarrier`（跳过
   `isPrintFrameGauge`），自动挑只用它；七个画框仍留在列表里（显式可选）。
3. **陈旧状态自愈**：`overscanOn == false` 且片门是画框且 `pfKind == none` ⇒ 回落到最近的
   **载体**片门（3:4 → 135_half）。已经躺在屏幕上的那一帧，下次导入 / 裁切 / 恢复也会好。
4. **显式选画框 = 要片边**：`applyGate` 的画框分支补 `overscanOn = true` + 点亮开关，
   面板不再一边说「未开启」一边画着片条；**关掉「片边」时顺带清 `pfKind`**（否则
   「片边开关关不掉」复现）。
5. **`pfKind=film` 挂在载体片门上**（旧 look）清成 `none`：胶片片条放不到 rebate 的载体上，
   这个状态什么都画不出来。
   `borderAroundPicture()` 里上一版加的「画框片门 ⇒ 有边框」随之撤掉（现在是
   `overscanOn` / `pfKind` / 画框模板三条，加上 `canvasIsFramed` 的宽高比兜底）。

## 四、验证（成品 APK 的 classes.dex，app_process + 反射）
```
A fotu 135 off        fits=true  framed(1152,1536)=false framed(1266,2338)=true
B fotu super35 off    fits=true                     ← 片门不再算边框
C fotu instax-wide    fits=true
D fotu 135 on         fits=false
E spk super35 off     fits=true
F fotu crop 0.8       fits=false
G fotu super35+film   fits=false                    ← 显式画框仍拦混合
H fotuSlots(true)  super35/none/off     pf=false    ← 本版修复：不再发 pf:film
I fotuSlots(true)  super35/none/on      pf=true
J fotuSlots(true)  super35/film/off     pf=true     ← 显式选择保留
K fotuSlots(true)  135/on(3:4 不合门)   rebate=false（引擎会拒，正确）
L refreshEdgeFormats  3:4 + super35 + none -> 135_half / none   ← 自愈
M refreshEdgeFormats  3:4 + super35 + film -> super35 / film    ← 显式保留
```
门禁：audit 9 条全绿（swallowed 487 < 490）；contract 19/19；11 库闭合；67 SPIR-V；
16 KiB 对齐；v2+v3 证书 `ecb8a401…`。

## 五、交付
`/sdcard/Download/SpektraLab-1.7.8em-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,927,827 B，SHA-256 `aba36971e849ecff967689ebf88d3dc7be1275ee7af1b8c35af315b964fe4d4d`
- `classes.dex` 2,285,652 B md5 `5223d48d7e4ca6a0abac47b21949f324`（1.7.8el 是 `a04c9278…`）
- 11 个 .so 与 1066/1067 逐字节相同（engine `e1a9cfe6…`、libraw `c4eb1107…`、fotu host `a4467911…`）
- versionCode 1068 / versionName 1.7.8em（APK 内 binary manifest 实测）
- 1.7.8el（1067）未装过、已被本版取代
- 未装真机、未发版、未提交

## 六、边界
- 装了 em 之后，旧 look 里被自动设成画框的片门会在下一次刷新（导入 / 裁切 / 恢复会话）回落到
  最近的载体；想保留片条就在「片边」页把开关打开（或显式重选那个画门）。
- 「片边」开关现在是 fotu 唯一的总开关：开 = 有边（片门是画框 ⇒ 印刷画框，是载体 ⇒ rebate），
  关 = 无边。
