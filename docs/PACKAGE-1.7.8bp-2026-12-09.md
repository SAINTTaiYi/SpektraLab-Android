# SpektraLab 1.7.8bp / 993 — 放大镜镜内明暗分裂修复

2026-12-09 · 本地交付，**未安装真机、未发版**
针对实机反馈「放大镜视野一侧发灰偏暗、一侧泛白偏亮」。

## 1. 交付物

| 项 | 值 |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8bp-arm64-v8a.apk` | 30,645,125 B |
| `/sdcard/Download/SpektraLab-dev.apk` | 同一份字节 |
| `~/spk-debug/dev-993.apk` | 同一份字节 |
| SHA-256 | `798051a6600742d1f2bf41a80d5873eea398a62bb72ded102563369177f34627` |
| versionCode / versionName | 993 / 1.7.8bp |
| classes.dex | 1,934,476 B，md5 `f5494063dc78fde787b7c05056cca88f`（= build dex） |
| 签名 | `ecb8a401…`（与 990–992 相同，可覆盖） |
| 11 个 `.so` | 与 990 逐字节相同 |
| 门禁 | audit 468<490 全绿；契约 19/19；11 库闭合；67 SPIR-V；align ok |
| 上一版备份 | `~/spk-debug/dev-992.apk`（992/1.7.8bo） |

## 2. 根因（两层覆盖，都是「全镜面」级别）

### 2.1 偏心 AR 白膜
`onDraw` 在场景之上画了一层偏心的 `RadialGradient`：
`new RadialGradient(cx−0.44R, cy−0.56R, 1.24R, 0x29FFFFFF, 0x00FFFFFF, CLAMP)`
中心落在左上，16% 白 → 0。**这是截图中镜内左上「泛白发灰」的直接来源。**

### 2.2 `vignette` 把整个圆压暗 16%
原本想只压最外圈：
```java
new RadialGradient(cx, cy, vr,
    new int[]{0x00000000, 0x00000000, 0x29000000},
    new float[]{0f, 0.9535f, 1f}, CLAMP);
```
但在 Skia/驱动上这两个「透明黑」stop 没有保持透明——实测**整个圆**被 `0x29` 均匀压暗，而且左右不等：
- `flat-bare`（关 bloom/vignette）：L 133.0 / R 133.0
- `flat-vig`（只开 vignette）：**L 116.8 / R 112.0**（中心 112.9）
- `flat-loupe`（全开）：**L 138.7 / R 133.0**

这就是「一侧灰、一侧亮」的量化证据——不是内容问题，是覆盖层。

## 3. 修法

1. **删除偏心 AR 白膜**（`arShader` 整块移除）。
2. **`vignette` 改为 4dp 圆环 stroke**：
   `p.setStrokeWidth(4dp); p.setColor(0x29000000); drawCircle(cx, cy, vr−2dp)`
   几何上只覆盖 `vr−4dp … vr`，**不可能触及中央 85% 视场**。
3. **边缘镀膜微光**：`1.5dp`、`0x0F`（5.9%，≤0.06），半径 `vr−0.75dp`。
4. **十字准星**降到 `0x14`（8%），只有两条 1dp 细线。
5. `drawScene` 在 `forLoupe=true` 时本来就跳过关灯表层反光（`sheenA = max(0, 1−1.65·lvl)·0.30`，85% 亮度时为 0），本次确认无叠加。

## 4. 验收（离屏，纯灰 128 的照片，放大镜 5×）

| 场景 | 左 40–70% 半径 | 右 40–70% 半径 | 差 |
|---|---|---|---|
| `flat-bare`（无 bloom/无边缘环） | 133.0 | 133.0 | **0.00** |
| `flat-vig`（只开 4dp 边缘环） | 133.0 | 133.0 | **0.00** |
| `flat-bloom`（只开 bloom） | 158.0 | 158.0 | **0.00** |
| `flat-loupe`（全开） | 158.0 | 158.0 | **0.00** |

- 镜外同一张纯灰照片（避开 collar/执手）也是 **158.0** ⇒ 镜内与镜外亮度、色温、饱和度一致，只多倍率与清晰度。
- 米色/纯灰面上左右零差；`flat-loupe.png` 镜内已无白色竖带。
- 真实照片复验：`light-loupe.png` 镜内为均匀的米色块，无白膜。

## 5. 未验证 / 边界

- 没有装包：真机拖动时的观感、以及「镜内全屏重绘」在低端机上的帧率，需要实机点一次。
- 4dp 边缘环与 1.5dp 微光都在视口几何边缘，拖动时不会进入画面主体。
