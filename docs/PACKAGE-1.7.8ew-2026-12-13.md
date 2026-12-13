# 1.7.8ew / 1078 — GL 灯箱默认开回来，修两处「第一帧之后」的崩溃条件

用户明确否决 1077 的 canvas 回退：「我要的就是 GL 的真实感」。所以 1077 只活了几分钟，本版把它推翻。

## 一、GL 重新默认启用

```java
glBox = lightboxGlDisabled(c) ? null : new LightboxGL(c, A);
```

`ui/lightbox_gl_off`（默认 **false**）从「开关」降级成**逃生门**：调试时可以把它设 true，
一台机器上直接 A/B「GL 场景 vs canvas 场景」，不用重打包。

## 二、两处真正的修复（都指向「第一帧前后」那 1–2 个 vsync）

崩溃族的形状是两类：

| 形态 | 崩溃点 | 数量 |
|---|---|---|
| A | `gl:active` 之后、`gl:available` 之前 | 1064 全部 5 条 + 1070/1071 的 5 条 |
| B | `gl:first-frame` 之后 | 1063、1070×1、1071×1、1076×1 |

### A 类：`postDelayed(320)` 赌不过 300 ms 的动画

`open()` 原来在 **300 ms 动画开始后 320 ms** 才 `setActive(true)`。首帧一慢（UI 线程忙、动画首帧延后），
TextureView 就在父容器 **alpha < 1** 时变成 VISIBLE —— 一个 opaque 的 TextureView 在非整数 alpha 下
会被 hwui 丢进 offscreen layer 合成，这正是四个厂商驱动死在 `gl:active` 的形状。

**改**：`animate().withEndAction(...)` —— 动画自己的结束回调，不可能早于 alpha 到 1。

### B 类：surface 已经存在、buffer 还是空的，就被合成了

`setActive(true)` 立刻 `setVisibility(VISIBLE)`，hwui 从下一帧起就可能合成这个 TextureView，
而生产者线程（`lightbox-gl`）还在 `eglCreateWindowSurface` / 建 FBO / 画第一帧。
1063/1070/1071/1076 的 trail 都停在 `gl:first-frame` —— **第一帧刚 swap 完，下一帧就没了**。

**改**：GL 层以 **alpha 0** 变 VISIBLE（hwui 直接跳过，`Stage` 继续画 canvas），
第一帧 `eglSwapBuffers` 成功后在 UI 线程 `post` 里 `setAlpha(1f)` 才真正露出来：

```java
// Painter.run(), after the first successful swap
post(() -> {
    revealed = true;
    setAlpha(1f);
    if (cb != null) cb.onFirstFrame();
});
```

`isLive()` 也从 `active && live && !failed` 变成 `active && live && revealed && !failed` ——
`Stage` 不会在「GL 已经算 live、但还没露出来」的那一帧把 canvas 让出去（否则闪一帧空白）。

**没有 alpha 动画**：在 opaque TextureView 上做淡入又是在要 layer，正好是这条路径要躲的东西。

## 三、诊断（1077 已有，保留）

- `Painter.run()` 开头 `SpektraLabEngine.armCrashStack()` —— 这个线程第一次有自己的 64 KB sigaltstack；
- `mark()` 用 `CrashTrail.markNow`（同步落盘），`gl:` 五个节点一定在崩溃前写完。

**如果这一版还崩，`native-crash.txt` 里会有栈** —— 那是这条路径第一次能给出答案。

## 四、字节码自证（包内 dex）

```
LightTableV11.<init>
  593: invokestatic lightboxGlDisabled:(Landroid/content/Context;)Z
  596: ifeq 603          ← 没有禁用 → new LightboxGL
  599: aconst_null
LightboxGL.setActive(boolean)
  on : revealed=false → setAlpha(0) → setVisibility(0) → view.setVisibility(0)
  off: revealed=false → setAlpha(0) → setVisibility(8)
LightboxGL$Painter.lambda$run$0(FirstFrame)
  5: this$0.revealed = true
 12: fconst_1
 13: this$0.setAlpha(1.0f)
 17: if (cb != null) cb.onFirstFrame()
LightboxGL.isLive()
  getfield active / live / revealed / failed  ← 四个都在
```

## 五、验证

`~/spk-debug/ltv11probe`（`appclasses.jar` + `Ltv11Probe` 合成单 dex）：17 张真控件渲染全部产出，
`probe.txt` 里 `live=false` —— 离屏没有 SurfaceTexture，`isLive()` 为 false，`Stage` 走 canvas 兜底。
这正是「GL 没跑起来时页面不空」的那条路，它是好的。

## 六、交付

`/sdcard/Download/SpektraLab-1.7.8ew-arm64-v8a.apk` = `SpektraLab-dev.apk`，
**30,931,923 B**，SHA-256 `9c91577e1a0b425579592700608915fde87427a6139e9603b67d1cacdbcd110d`，
versionCode **1078** / 1.7.8ew，v2+v3 证书 `ecb8a401…`（可覆盖 1075–1077）。
`classes.dex` 2,290,212 B md5 `92967a713decc870f7d6ce91bf0b90a5`；11 个 `.so` 与 1075 逐字节相同。

含 1076 的导出修复（SPTV 水印不再让自检删文件）。

**未装包**；真机判据：进观片台 → 精检页出 GL 灯箱（不是 canvas 版）→ 不闪退；
若仍崩，`/sdcard/Android/media/app.spektralab/native-crash.txt` 里会有栈。
