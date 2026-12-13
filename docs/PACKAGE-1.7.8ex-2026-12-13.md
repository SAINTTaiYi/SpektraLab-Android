# 1.7.8ex / 1079 — 第一次拿到 GL 崩溃的栈；前 3 帧分步打点 + 两处加固

报告号 **SL-261213-72F2**（1.7.8ew / 1078，Adreno 825）。

## 一、栈（`armCrashStack` 起作用了）

```
=== native crash: signal 11 (SIGSEGV) addr=0x755c4b2394 tid=24187
  #00 libspektrafilm_engine.so+0x25a584     ← 我们自己的 handler
  #01 libsigchain.so+0x7098
  #02 [vdso]+0x848
  #03 libGLESv2_adreno.so+0x39a5a8          ← 真正的崩溃点
  #04 libGLESv2_adreno.so+0x299648
  #05 libGLESv2_adreno.so+0x316048
  #06 libGLESv2_adreno.so+0x2931f4
  #07 libGLESv2_adreno.so+0x19abe0
  #08 libGLESv2_adreno.so+0x199c90
  #09 libGLESv2_adreno.so+0x19706c
  #10 libGLESv2_adreno.so+0x2403c4
  #11 libGLESv2_adreno.so+0x33554c
  #12 libGLESv2_adreno.so+0x335478
  #13 libandroid_runtime.so+0x26649c        ← JNI 入口（某个 GLES20 调用）
```

判读：
- **`tid=24187` 是 `lightbox-gl`** —— 崩在**我们自己的渲染线程**里，不是 hwui 合成；
- `#13` 是 opengl 的 JNI 桥。用本机 `/system/lib64/libandroid_runtime.so` 的 `.dynsym` 符号化：
  `0x26649c` 落在 `register_android_opengl_classes`（0x264fd4 + 0x314 = 0x2662e8）之后 0x1b4 ——
  **是 opengl 模块里一个 static 函数，没有导出名**，无法直接点名；
- `addr=0x755c4b2394` 是堆地址，`libGLESv2_adreno` 基址约 `0x7548400000` —— 驱动内部访问了一个堆指针；
- 调用深度 10 层、`#11/#12` 相邻（差 0xd4）—— 形状像一次 `glDrawArrays` / `glTexImage2D` 的完整路径。

## 二、两处加固

1. **只有纯 ARGB_8888 才交给驱动。**
   `GLUtils.texImage2D` 把 bitmap 的 **native 像素指针**直接递给 `glTexImage2D`。原来的判据是
   `cfg == null || !"HARDWARE".equals(cfg.name())` —— 把 `getConfig() == null` 当成「软图」。现在只有
   `getConfig() == ARGB_8888` 才直传，其余（HARDWARE / RGB_565 / null）一律 `copy(ARGB_8888, false)`。

2. **FBO 完整性检查。**
   `resize()` 原来建完 target 就直接画，从不问 `glCheckFramebufferStatus`。现在三个 target 都查；
   任何一个不完整 ⇒ `targetsOk = false` ⇒ `Engine.usable()` 为 false ⇒ `Painter` 主动 `failed = true`
   并退场，`Stage` 继续画 canvas。**宁可没有 GL，也不要画一张黑图或者崩在驱动里。**

## 三、前 3 帧分步打点（下一次就能点名）

`Engine.draw()` 在 `frames < 3` 时按步写 trail（`markNow`，同步落盘）：

```
gl:draw#0   gl:upload   gl:pass1   gl:pass2   gl:pass3   gl:pass4
```

一共六个点、只写一次会话。崩溃前最后一条就是**崩在哪一步**：
- 停在 `gl:upload` 之后、`gl:pass1` 之前 ⇒ `GLUtils.texImage2D` / `glTexImage2D`；
- 停在 `gl:pass1` ⇒ pass 1 的 `glDrawArrays`（几何 + 照片纹理）；
- 停在 `gl:pass2`/`pass3` ⇒ 半分辨率 FBO（尺寸/格式）；
- 停在 `gl:pass4` ⇒ 合成 pass 或 `eglSwapBuffers`。

`Engine` 是 static 内部类，拿不到外部实例的 `mark`，所以它有自己的 `step()`（`DebugSink.text` +
`CrashTrail.markNow`），context 在 `LightboxGL` 构造时注入。

## 四、交付

`/sdcard/Download/SpektraLab-1.7.8ex-arm64-v8a.apk` = `SpektraLab-dev.apk`，
**30,931,923 B**，SHA-256 `01626e982d02383b4d762845ee6b7db5d48a3d62d73272434d4b8dbd0355dfd7`，
versionCode **1079** / 1.7.8ex，v2+v3 证书 `ecb8a401…`（可覆盖 1075–1078）。
`classes.dex` 2,291,028 B md5 `1f1ef53e1ac2ad49da66b9d338c73532`；11 个 `.so` 与 1075 逐字节相同。

GL **默认开**（`ui/lightbox_gl_off` 仍是调试逃生门）。

**未装包**；判据：进观片台，若仍崩，把 `ref=` 发我 —— trail 里会多出 `gl:draw#` / `gl:upload` / `gl:passN`。
