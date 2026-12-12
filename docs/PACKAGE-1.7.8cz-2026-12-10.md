# SpektraLab 1.7.8cz / 1029 — 点「创建预设」没提示：toast 被弹窗挡在后面

## 一、交付

- `/sdcard/Download/SpektraLab-1.7.8cz-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,784,389 B**，SHA-256 **`08172a0a3b10f3eb20ea00ec0605905a2c531a65002a4085a149bd133e3f2ce7`**
- `classes.dex` 2,117,080 B md5 **`2b284d44d7c2ca8a409b8dc1862a6e69`**（包内与 build 逐字节相同）
- versionCode **1029** / versionName **1.7.8cz**，两棵树 manifest 同步
- 11 个 `.so` 与 1028 逐字节相同（纯 Java）
- 证书 `ecb8a401…`（v2+v3，可覆盖 1028）
- **未装包、未发版**

## 二、其实它一直在「提示」，只是提示在人看不到的窗口里

```java
// createPresetFromExport()，1028 及以前
Recipe.file(this, r);
showInAppToast("已创建预设 · " + r.title + "（创意工坊「我的」）");
```

`showInAppToast` 画的是 **Activity 的 `uiRoot`**；导出面板是 `MainActivity` 之上的一层 **Dialog 窗口**。Dialog 在 Activity 之上 —— 那条 toast 就落在导出页背后，手指抬起时什么都不会发生。

面本内部本来就有一套自己的 toast（`say()`，`正在导出，等这一张写完`、`照片栏只有 1 张…` 都是它），因为导出页里的提示**只能**走这条路。

## 三、改了什么

1. **`Host.createPreset()` 从 `void` 改成 `String`**：活动把回执**返回**，不再朝背后喊。
2. **`createPresetFromExport()` 返回句子**（三个出口都覆盖）：

| 情况 | 句子 |
|---|---|
| 没选胶片 | `先在胶片页选一支胶片，再创建预设` |
| 这组参数已存在 | `这组参数已经在「我的」里 · PORTRA 400 01` |
| 新建 | `已创建「PORTRA 400 01」· 存到创意工坊「我的」` |

3. **面板自己说**：按下 → `say(msg)`（面板内 toast），成功时按钮同时翻成 **`✓ 已存到「我的」`** 1.6 秒再翻回来 —— 按下就有动作，不用读字也知道点到了。
4. **toast 的位置改成按底栏算**：它原来固定离底 84dp（底栏 100dp 时刚好在上方），1028 把「创建预设」放进底栏后底栏变成 156dp，84dp 已经落进底栏里。现在 `onLayout` 里按 `foot.getTop() + 10dp` 重锚，压不到按钮和 CTA。
5. 三条句子都走 `Lang.f`，英文同步（`✓ Saved to My` / `Created "%1$s" · saved to Workshop › My` / `This look is already in My · %1$s`）。

## 四、验证

`BatchSheetProbe`（真 `ExportSheetV6` + 假 Host，1268×2020）：

| 按下后的 Host 回执 | 按钮文字 | 面板 toast |
|---|---|---|
| `已创建「PORTRA 400 01」· 存到创意工坊「我的」` | **`✓ 已存到「我的」`** | `已创建「PORTRA 400 01」· 存到创意工坊「我的」` |
| `这组参数已经在「我的」里 · PORTRA 400 01` | `✓ 已存到「我的」`（同一实例的上一态，见边界） | `这组参数已经在「我的」里 · PORTRA 400 01` |
| `先在胶片页选一支胶片，再创建预设` | 同上 | `先在胶片页选一支胶片，再创建预设` |

渲染 `/sdcard/Download/updshots/sheet-preset-toast.png`：深色 toast 停在「创建预设」按钮**上方**，按钮是 `✓ 已存到「我的」`。日志 `/sdcard/Download/updshots/batchsheet.log`。
门禁：audit 468<490、契约 19/19、shader 68/0、包内 dex md5 = build dex、11 个 .so 未变、`aapt` → `1029` / `1.7.8cz`、签名与 16 KiB 对齐均过。

## 五、边界

- **没装真机**：真机上还要看 toast 的 2 秒淡出、`✓` 1.6 秒后翻回、连按两次时第二次的「已经在我的里」。
- 探针里连按三次是同一条面板，`✓` 的 1.6 秒回落在离线环境不会执行，所以第二、三次的按钮停在上一态；产品里每次都是新的一次按下。
- 「创建预设」仍只在单张模式出现（批量没有「这一张的 look」），这一条是 1028 定的，没变。
