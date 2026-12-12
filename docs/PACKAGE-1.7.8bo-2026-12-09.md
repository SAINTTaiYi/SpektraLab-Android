# SpektraLab 1.7.8bo / 992 — 无边框发光面板 + 放大镜拖动修复

2026-12-09 · 本地交付，**未安装真机、未发版**
在 1.7.8bn / 991（光学观片台 v11 首版）之上两项改动：

1. **放大镜拖动抽搐**（用户实机反馈）——根因修复。
2. **去掉观片台铝合金边框，让整个面板都发光**（用户要求）。

## 1. 交付物

| 项 | 值 |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8bo-arm64-v8a.apk` | 30,645,125 B |
| `/sdcard/Download/SpektraLab-dev.apk` | 同一份字节 |
| `~/spk-debug/dev-992.apk` | 同一份字节 |
| SHA-256 | `99c6adb1e4c06c440e85dc81983a377493518e767ecc8b9ba4eed2c111d5a37a` |
| versionCode / versionName | 992 / 1.7.8bo |
| classes.dex | 1,934,092 B，md5 `5b2322c75463b6c2f44ac74972e6e2a1`（= `app/build/dex/classes.dex`） |
| 签名证书 | `ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67`（与 990/991 相同，可覆盖） |
| 11 个 `.so` | 与 990 **逐字节相同** |
| 门禁 | audit 468<490 全绿；契约 19/19；11 库闭合；67 SPIR-V；v1+v2+v3；align ok |
| 上一版备份 | `~/spk-debug/dev-991.apk`（991/1.7.8bn，30,645,125 B） |

> APK 总大小与 991 一字不差是 zip 填充的巧合，判据始终是 dex md5（991 `c922c7db…` → 992 `5b2322c7…`）。

## 2. 放大镜拖动抽搐：根因与修法

### 根因
991 的 `Loupe` 是一个 **D×D 的独立小 View**，拖动时 `reposition()` → `layoutSelf()` 把**视图本身**移到手指下：
- `ACTION_MOVE` 的 `e.getX()` 是相对**视图左上角**的；
- 视图一移动，同一个屏幕点对应的局部坐标就变了；
- `loupeX = startLX + (x − downX)` 里 `x` 已经包含上一帧的位移 ⇒ 负反馈自激，画面抽搐。

### 修法
`Loupe` 改成**覆盖整个 Stage 的静止图层**：
- `onMeasure` 直接取父给的尺寸（不再 D+152）；
- 中心 `cx()/cy()` = `loupeX/loupeY`（stage 坐标），绘制/命中/执手/collar 全部以它为准；
- 拖动、`⤢` 径向拖、双指捏合都用这同一个稳定坐标系（视图永不移动）；
- `reposition()` 只做 clamp + `invalidate()`，不再 `layout()`。
- 透明区域 `ACTION_DOWN` 返回 `false`，触摸照常透传给 Stage。

### 证明（离屏合成拖动）
`probeLoupeTouch` 注入 DOWN + 5 次 MOVE（每次 +10dp x / +6dp y，density 3.25）：
```
drag0 661,763
drag1 693,783     (+32, +20)
drag2 726,802     (+33, +19)
drag3 758,822     (+32, +20)
drag4 791,841     (+33, +19)
drag5 823,861     (+32, +20)
```
每步严格 +32.5 px / +19.5 px，完全线性，无回退、无抖动。修复前同样的序列会在 0 与 2×位移之间摆动。

## 3. 无边框发光面板

- **删除 `Workbench` 类**（约 200 行）：1dp 外线 + 7dp 喷砂铝面 + 颗粒纹理 + 1dp 钻石倒角 + 2dp EPDM + 桌影 + 暗房溢光 + `CRI 98+` 蚀刻，全部移除。
- `stage` 直接作为 `column` 的 weight-1 子项：**393dp × 489dp 连续发光面**，左右到屏幕边缘，上接 tabs、下接 FRAME 行。
- 玻璃本身的 12dp 边缘衰减、1.5dp 内反射线、微霜颗粒保留——现在就是一块无边灯箱。
- 照片最大可视区随之从 295×197dp 变为 **345×230dp**（`W−48` / `H−46`），片条/印样同样按新的全宽计算。

## 4. 验证

- 离屏真控件渲染 1277×2769（393×852@3.25），10 张：`/sdcard/Download/ltv11shots/`
  `light-inspect`、`light-contact`、`light-loupe`、`light-loupe-drag`（拖动后）、`light-loupe-seam-252`（跨缝）、`light-loupe-left`（执手）、`light-2800`、`light-off`、`light-neg`、`dark-inspect`。
  （探针 dex 与成品 dex 来自同一份 `LightTableV11.java`，仅多一个探针类。）
- `scripts/audit.py` 全绿（swallowed 468 < 490）；`tools/contract-tests/run.sh` 19/19。
- 包内 dex md5 = build dex；`check-libs` 11 库闭合；67 SPIR-V；`apksigner verify`；`zipalign -c -P 16 4`。

## 5. 未验证 / 边界

- **没有装包**：真机拖动跟手度、双指捏合、`⤢`、执手、240ms 点亮曲线、无边框面板与 header/meta 的衔接观感，需要实机点一次。
- 放大镜仍按原型 `clamp(40dp, W−40dp)`，中心靠边时镜筒会被面板边缘裁掉一部分（设计行为）。
- 无边框后暗色模式不再有机身外溢光（没有机身）；面板自身的发光与边缘衰减不变。
