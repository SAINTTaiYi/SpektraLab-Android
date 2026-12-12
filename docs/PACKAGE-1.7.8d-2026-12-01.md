# SpektraLab 1.7.8d / 929 — 数字中间片 / DI 蓝补偿「自动归零」

## 报告的现象

「开了补偿蓝去划中间片，返回补偿蓝，再去看中间片，中间片归零。试了几次都归零。
现在蓝补偿也会自动归零。」

## 根因

`DialBar.onTouchEvent` 的 `ACTION_UP` 无条件写 `lastUpMs = SystemClock.uptimeMillis()`，
不管这次手势是**点击**还是**拖动**。而双击归位的判定在 `ACTION_DOWN`：

```java
if (onPointer && resetProgress >= 0 && now - lastUpMs < 300) {
    final boolean moved = getProgress() != resetProgress;
    setProgress(resetProgress);
    if (moved && onReset != null) onReset.run();   // set.accept(def) + refresh + render
}
```

于是「拖一下看效果 → 300 ms 内再按下」被读成双击：第二次按下把值写回 `def`，
并立刻重新渲染。**这两个开关的 `def` 都是 0**，所以就是「归零」。

0..1 的开关最容易中招：滑杆短，拖完手指仍落在指针 26 dp 内（`onPointer` 成立），
第二次按下正好落在窗口里。颗粒、光晕、曝光等行同样受影响，只是它们的默认值不是 0，
被归位时不那么像「归零」。

## 修

```java
lastUpMs = movedWhileDown ? 0L : android.os.SystemClock.uptimeMillis();
```

只有「按下 → 抬起、中间没有越过拖动阈值」的那一次才开启 300 ms 窗口。
真正的双击仍然归位。

## 顺手修掉的三个隐患

1. `adjustRow` 的 `refresh` 不再回写字段（`writingBack`）。`SeekBar.setProgress`
   会回调 `onProgressChanged`，而这一行的 listener 会把听到的值写回字段 ——
   刷新本来是读，任何 clip/取整都会把重绘变成编辑。
2. 松手即 `saveLookIntoFrames()`，不再只等 1.2 s 防抖：拖完立刻切走/重开，
   `frame.look` 里已经是新值。
3. 「DI 蓝补偿」在「数字中间片」关闭时置灰 + 文案说明。引擎的 `di_active_` 是
   `digital_intermediate && !scan_film && !positive`，中间片关着时这一项本来就不跑。

## 取证

`CrashTrail` 现在记 `di 0/1`、`dibc 0/1`（滑杆）、`di look x bc y`（恢复）。
若还出现归零，trail 会说明是哪一条路径写的。

## 包

- `/sdcard/Download/SpektraLab-1.7.8d-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 38,551,799 B
- SHA-256 `3ea661c5b9fb997cba153774c73088e29b036ab01637c6fdd4ca2e17be00d4f4`
- versionCode 929 / versionName 1.7.8d
- 包内 `classes.dex` md5 `da10fd4d383eb308ab1ed4c31de4175d` == `app/build/dex/classes.dex`
- 10 个 `.so` 与 928 逐字节相同（只改了 dex + manifest）
- v2/v3 签名，16 KiB 对齐，check-libs 10 库闭合，67 SPIR-V

## 验证

- `build-dex.sh` 通过
- `tools/contract-tests/run.sh`：19 passed, 0 failed
- 未安装、未验证真机手势 / Activity（本机无 adb）
