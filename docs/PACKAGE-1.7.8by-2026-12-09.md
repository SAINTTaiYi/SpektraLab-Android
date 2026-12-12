# PACKAGE 1.7.8by / 1002 — 照片栏回来了

2026-12-09 07:35 · 只改 Java（`MainActivity.java`），10 个 `.so` 与 1001 逐字节相同。

## 根因

1001 把 HUD 关掉之后，`revealTelemetry()` 仍然把 `telemetryRevealed = true`（然后才
`return`）。而 `applyShelfStack()` 的第一条规则是：

```java
if (telemetryRevealed) { shelfHandle.setVisibility(GONE); ... }
```

设计前提是「HUD 占着画布底部，照片叠必须让位」。现在 HUD 不存在了，这个标记却
从没被重置（`dismissTelemetry` 也不清），于是**每一次渲染结束之后照片栏都被 GONE**，
而且 `applyShelfFold` 再跑也还是 GONE。

## 修法（三处）

1. `revealTelemetry()`：`renderHud == null` 时**在设 `telemetryRevealed` 之前**返回 ——
   没有面板可显示，就没有「reveal」要记。
2. `applyShelfStack()`：条件改成 `telemetryRevealed && renderHud != null` ——
   只有真的画在底部的东西才需要照片叠让位。
3. `dismissTelemetry()`：开头 `telemetryRevealed = false`，再 `applyShelfStack(shelfFold)`
   恢复照片栏。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8by-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,649,221 B**，SHA-256 `58b502fcff802af78b170e01cf84b6ab760ef7a670ee23069b296fdd2b83fb25`
- **1002 / 1.7.8by**，包内 dex `fc218b33ef82cd6ec37189c770956d16`
- `.so` 与 1001 逐字节相同；audit 467<490 全绿
- 备份 `~/spk-debug/dev-1002.apk`；上一版 `~/spk-debug/dev-1001.apk`

## 边界
未装真机：照片栏在「收起 / 展开」两种 fold 下的恢复、渲染中途切图，都要实机点一次。
