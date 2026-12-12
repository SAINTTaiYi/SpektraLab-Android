# SpektraLab 1.7.8m / 938 — 相册页「设置」打不开

**2026-12-03 16:05 · Adreno 825 / Turbo 4 Pro 构建 · 未装包**

## 症状

相册首页右上角的「设置」点了没有任何反应。用户记录：`SL-`（本次口头报告，无 D1 记录号）。

## 根因

`MainActivity` 给 `Library.Host` 的实现里，`onSettings()` 直接调了
`openSettingsCorner()` —— 那是 **corner 转场的其中一步**，不是入口：

```java
private void openSettingsCorner() {
    if (uiRoot == null || settingsScreen == null) return;   // ← 首次点击在这里返回
```

`settingsScreen` 只由 `showSettings()` 惰性创建，`settingsOpen` 也只在
`showSettings()` 里置 true。于是：

1. **从没打开过设置**（冷启动进相册）：`settingsScreen == null` ⇒ 静默 return，
   点击等于没发生。
2. **之前在编辑器打开过设置**：页面会显示，但 `settingsOpen` 仍是 false ⇒
   `closeSettings()` 第一行 `if (!settingsOpen) return;`，返回键（50052 行同样看
   `settingsOpen`）和「完成」都关不掉，只能杀进程。

编辑器标题栏的 ☰ 走的是 `showSettings()`（16244 行），相册这一处接错了。

## 修法

`Library.Host.onSettings()` → `showSettings()`。一行语义修正，转场照旧由
`showSettings()` 内部调 `openSettingsCorner()` 起。

同时加一条同步落盘诊断（与编辑器 ☰ 的同款，便于下次「点不出设置」直接看
`boot.txt`）：

```
library settings tap open=<settingsOpen> stage=<settingsCorner!=null> parent=<settingsScreen 非 null>
```

catch 里调 `DebugSink.text("settings-tap", ...)`，不是空 catch（审计第 9 条）。

## 顺手修掉的一条审计 FAIL（既有，不属于本次改动）

`scripts/audit.py` 的 `wall clock in an interval` 在 `Library.java:823` 命中：

```java
final long d = Math.max(0, System.currentTimeMillis() - ms);   // when(long ms)
```

`when()` 是把 MediaStore/EXIF 的 **epoch 时间戳**换算成「3 天前」，这是两个墙钟
瞬间的日历差；单调时钟既不能表达它，也与文件时间戳没有关系。它不是这条规则
要抓的超时/节流。**不整文件豁免**：只放过「减的是 epoch 参数 `ms`」这一行，
注释写在规则旁边。

## 验证

| 项 | 结果 |
|---|---|
| 包内 `classes.dex` md5 | `0a79b44d7019024bfc7e37635e5d34a8`（= `app/build/dex/classes.dex`） |
| 包内字节码证据 | `javap -c 'MainActivity$14'`：`onSettings()` 末尾 `invokevirtual app/spektralab/MainActivity.showSettings:()V`，且带 `markFile` 诊断 |
| versionCode / versionName | 938 / 1.7.8m（两棵树 manifest 一致） |
| 10 个 `.so` | 与 937 包**逐字节相同**（纯 dex 变更）；engine `2398c3b6…`、fotu host `5a215561…` |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 937） |
| 16 KiB 对齐 | `zipalign -c -P 16 4` ok |
| 审计 | 9 条规则全绿（swallowed 460 < 490） |
| 两棵树 | `MainActivity.java` md5 `f5707ad1a53ad598be949b7a3be01cd6` 相同 |

## 交付

- `/sdcard/Download/SpektraLab-1.7.8m-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
- **41,870,624 B**，SHA-256 `5bbe210cd31fb5db6bdc7afb12b62685fadd1796cdbf0ff1474c7e7b8689fb34`
- 报告同名副本在 `/sdcard/Download/PACKAGE-1.7.8m-2026-12-03.md`

## 边界

未装包：真机上的点击、转场观感、从相册进设置再返回相册的滚动位置都未验证。
这次修复的可判定部分（`onSettings` 到底调了谁）由包内字节码证明，不依赖截图。
