# SpektraLab 1.7.8cy / 1028 — 「+ 创建预设 · 存到创意工坊」回到导出页

## 一、交付

- `/sdcard/Download/SpektraLab-1.7.8cy-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,784,389 B**，SHA-256 **`16fda3ba23fb27b5ca9e5845046fdd2d0b8ab16f817c837f2850fc7b3d251810`**
- `classes.dex` 2,116,016 B md5 **`084f4c1c43bb371db44978ac6621c3c3`**（包内与 build 逐字节相同）
- versionCode **1028** / versionName **1.7.8cy**，两棵树 manifest 同步
- 11 个 `.so` 与 1027 逐字节相同（纯 Java）
- 证书 `ecb8a401…`（v2+v3，可覆盖 1027）
- **未装包、未发版**

## 二、它没被删，是被搬到了一个没人会去的页面

按钮其实一直在：`ExportSheetV6.buildGuide()` 的列表末尾，也就是 **「说明 / 导出格式说明」那一页的最下面**。

```java
// buildGuide()，2026-12-10 的 1.7.8cp 起
// **A preset is a decision, not a side effect of exporting.** It lives here
// rather than in the footer: ...
preset.setOnClickListener(v -> host.createPreset());
list.addView(presetRow, …);
```

导出首页（`EXPORT / 导出照片`，你截图那一页）从头到尾没有这一行 —— 要保存预设得先点「说明」，翻到七条格式说明的尽头。重建 v6 时把它从「面板底部」挪进了说明页，理由是「footer 是眼睛开始导出的地方」；这个判断是错的：**保存预设是在导出页做的决定，没人会为了它去读格式说明。**

## 三、改了什么

- **回到导出页的固定底栏**，就在「单缓冲 …· 预计 22 秒」和「导出 JPEG · 原图全尺寸」上方：

```
┌ … 04 画质与尺寸（滚动体）
├ 1dp 线
│ ┌──────────────────────────────────┐
│ │  + 创建预设 · 存到创意工坊「我的」   │  40dp，0 圆角，1dp 强调色描边
│ └──────────────────────────────────┘
│   单缓冲 2048 MiB · 分块渲染 · 预计 22 秒
│ [        导出 JPEG · 原图全尺寸        ]
```

- **固定底栏，不是滚动体**：不用滑一下才看得到（放在 body 末尾时 622 dp 的弹窗里它在折线以下）。代价是单张模式底栏高 +50 dp，正文多一点滚动。
- **批量模式隐藏**：批量没有「这一张的 look」可存（每帧各导各的），切到「批量导出」时这一行整块 `GONE`，底栏随之收回去（实测 `preset=0 → 8 → 0`）。
- **说明页那一份删掉**：一个动作只有一个入口。
- 点击仍然走 `host.createPreset()` → `createPresetFromExport()`（去重、toast、只存本机「我的」）。

## 四、验证

`BatchSheetProbe`（真 `ExportSheetV6` + 假 Host，1268×2020）：

| 状态 | `presetRow` 可见性 | 底栏 CTA |
|---|---|---|
| 单张（当前照片） | **0 = VISIBLE** | `导出 JPEG · 原图全尺寸` |
| 切到批量 | **8 = GONE** | `批量导出 1 张 · JPEG 原图全尺寸` |
| 切回单张 | **0 = VISIBLE** | `导出 JPEG · 原图全尺寸` |

渲染图：`/sdcard/Download/updshots/sheet-preset.png`（有按钮，在 CTA 上方）/ `sheet-batch.png`（没有按钮）。日志 `/sdcard/Download/updshots/batchsheet.log`。

门禁：audit 468<490、契约 19/19、shader 68/0、包内 dex md5 = build dex、11 个 .so 与 1027 逐字节相同、`aapt` → `1028` / `1.7.8cy`、签名与 16 KiB 对齐均过。

## 五、边界

- **没装真机**：真机上还要看一下单张/批量来回切时底栏高度的变化、以及点「创建预设」后的 toast 与「我的」里出现的那一条（`createPresetFromExport` 的去重逻辑没动）。
- 批量模式下现在没有保存预设的入口。如果希望批量也能存「这一套参数」，需要定义它存的是哪一帧的 look（画布上那张），那是另一个决定，这次没做。
