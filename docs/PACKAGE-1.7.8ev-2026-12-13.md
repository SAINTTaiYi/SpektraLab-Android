# 1.7.8ev / 1077 — 观片台闪退：把 GL 灯箱默认关掉（它从引入起就没稳过）

报告号 **SL-261213-54EE**（1.7.8eu / 1076，Adreno 825）。

```
2363018s main gl:active
2363018s main gl:available 1280x1385
2363018s lightbox-gl gl:first-frame 1280x1385
exit: reason=2 (SIGNALED) status=11 pss=0KB rss=0KB
```

`status=11` 是 SIGSEGV，**没有栈** —— `sigaltstack` 是 per-thread，启动时装的 handler 只覆盖主线程，
`lightbox-gl` 这个 EGL 线程从来没有过。

## 一、这不是一例，是一族

D1 里 `body LIKE '%gl:%'` 的 `crash` 一共 **16 条**，跨 6 个版本、7 种 GPU：

| 版本 | 条数 | 形态 |
|---|---|---|
| 1063 eh | 1 | `gl:active` + first-frame |
| 1064 ei | 5 | 全部 `gl:active`（surface 还没创建） |
| 1070 eo | 3 | 2× `gl:active`，1× first-frame |
| 1071 ep | 4 | 3× `gl:active`，1× first-frame |
| 1076 eu | 1 | `gl:active` + first-frame |

设备：Adreno 825 / 830 / 740 / 612、Mali-G720 / G925-Immortalis。

1.7.8en 做的「等页面滑完 320 ms 再显示 GL」确实把崩溃点从「available 之前」推到了
「first-frame 之后」——**但它没有修掉**。中间只隔一次 `eglSwapBuffers`。

## 二、决定：默认用 canvas 场景，GL 变 opt-in

观片台的 canvas 场景（`Stage.drawScene`）画的是同一个灯箱：凹槽、蛋白石、乳剂、齿孔、
放大镜、控制台。GL 多出来的是四段光路的物理感（GGX 镜面、Beer-Lambert、1 px 切边、菲涅尔）。
在拿到栈之前，用「进不去」换这点差别不值得。

- `LightTableV11` 构造：`glBox = lightboxGlEnabled(c) ? new LightboxGL(c, A) : null;`
- `static boolean lightboxGlEnabled(Context)` 读 `ui/lightbox_gl`，**默认 false**，读失败也 false。
- 所有 `glBox.` 调用点复核过：除了构造，全部在 `if (glBox != null)` 里。
- 想恢复只改这一个默认值（或把 `ui/lightbox_gl` 设 true）。

## 三、同时补上诊断

1. **`Painter.run()` 开头 `SpektraLabEngine.armCrashStack()`** —— 这个线程第一次有自己的
   64 KB `sigaltstack`。下一次（如果打开 GL 后再崩）会有 backtrace，而不是裸的 `status=11`。
2. **`mark()` 改用 `CrashTrail.markNow`** —— 原来 `mark` 是节流的异步写，进程死在驱动里时
   那条 post 永远不跑，八份报告都是「最后一步正好在崩溃前一步」。`gl:` 一共五个节点（active /
   inactive / available / first-frame / stopped），同步写没有成本。

## 四、验证（离屏真控件，包内 dex）

`~/spk-debug/ltv11probe`（`Ltv11Probe` + `appclasses.jar` 合成单 dex，`chmod 400`）：

- `probe.txt` 里 **`live=false`** —— `glBox` 为 null，`Stage` 走 canvas。
- 17 张真控件渲染全部产出，`light-inspect.png` 1277×2769，mean 217.4 / std 56.9，
  中心有画面（不是白屏）；灯箱凹槽、色温条、旋钮、`正片 POS` / `放大镜` / `选片` / `送入暗房` 都在。

## 五、交付

`/sdcard/Download/SpektraLab-1.7.8ev-arm64-v8a.apk` = `SpektraLab-dev.apk`，
**30,931,923 B**，SHA-256 `0d37ee7438203aebf090bfffef6ccd0f5c38da97fc6abad33fd4ea020c42752a`，
versionCode **1077** / 1.7.8ev（binary manifest 实测），v2+v3 证书 `ecb8a401…`（可覆盖 1075/1076）。
`classes.dex` 2,289,848 B md5 `48f415a839b172cd2b034814d11f197a`；11 个 `.so` 与 1075 逐字节相同。

本版同时包含 1076 的导出修复（SPTV 水印不再让自检删文件）。

**未装包**；真机判据：进观片台 → 三个页签都能切、能点选、不闪退。
