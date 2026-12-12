# 1.7.8ek / 1066 — 报告里加 `raw=<libraw> omp=<0|1>`；含 1065 的池泄漏修复

2026-12-12 20:25 · 本地交付，**未发版、未改 KV、未建 release、未 commit**

## 一、为什么加这一行（今天被它骗了一次）

D1 里 `version=` 是**上传者**的版本，不是崩溃时的版本。今天有一条 **`1.7.8ei (1064)`** 的 RAW 崩溃
（SL-261212-907B），栈是：

```
#03 libraw.so+0x1708c4
#04 libraw.so+0x1754e0
#05 libraw.so+0x106b50
```

`0x1708c4` 比 1063+ 的 `libraw.so`（1,215,120 B = `0x128A98`）**还大**，物理上不可能在这个库里 ——
它是 1062 的 2,007,904 B 那份（`__kmp*` 全在里面）。也就是说：**那是一条 1062 的崩溃，升级后才补传的**，
不是 1064 的回归。`build=` 也帮不上忙：1063/1064 只重编了 libraw、没重链引擎，所以三者的 `build=` 都是 Dec 11。

唯一不可误读的事实是「OpenMP 运行时有没被链进 LibRaw」，所以现在**每条报告的头部**都有它：

```
build=spektrafilm-native 0.1.0 (...)
version=1.7.8ek (1066)
raw=0.22.2 omp=0          ← 新
device=...
```

`import:opening cap=N raw=0.22.2 omp=0` 也带同一行。

实现：`spektralab_raw_jni.cpp` 的 `nativeRawLibInfo()` = `libraw_version()` +
`dlsym(RTLD_DEFAULT, "__kmpc_critical_with_hint")` / `__kmp_acquire_queuing_lock`。
判据实测：1062 的 libraw `.dynsym` 里 `__kmp*` 有 **1003** 个（GLOBAL，dlsym 找得到）；
1063+ 的那份是 **0**。

## 二、1065 的那条（引擎池泄漏）

`VulkanGpu::allocate()` 的复用分支原为 `if (!persistent && !host_storage)`：画布每帧的结果缓冲是
host-visible，**从不进池复用** ⇒ `free_bytes` 每帧净增一块结果缓冲（2048×1365 = 22,364,187 B），
一路涨到 `idle_budget()` 的 1.5 GiB 才被压住。设备报告里 `rss=1,137,092KB` 的那条就是它。

改成 `if (!persistent)` + `(!host_storage || b->host_storage)`。逐字节：第 0 帧哈希
`a5b77370b2d8cc02` 不变；Z50 金标 `913ed9890ef57520` 不变；`free_bytes` 恒定 434,734,080。

## 三、同批的其它改动（1065 起）

- `nativeProgressJson` / `nativeOverscanGeometry` 补 `SPK_GUARD`（渲染后调用，异常穿 JNI = abort）。
- `nativeArmCrashStack()`：给调用线程装 64 KB `sigaltstack`（`sigaltstack` 是 per-thread，原来只有主线程有
  ⇒ 其它线程崩就是「reason=2 status=11 无栈」）。渲染 / 导出 / 预取 / ticker 线程开头都调。
- 渲染路径删掉每帧一次的 `bmp.compress(q85)`（只为打印 `jpegBytes=`，`DebugSink.bytes` 是空实现）。
- ARGB 缓冲单缓冲复用；新增轨迹 `render:progress/overscan/vklog/preview/ui`。

## 四、验证

- 引擎池：12 帧恒定；第 0 帧哈希不变；Z50 金标通过。
- audit 487 < 490；contract 19/19。
- 包内：`classes.dex 806696b4c8ff35f8800699da70456cb5`、
  `libspektrafilm_engine.so e1a9cfe6ad80642b2dcc15f99b621751`、`libraw.so c4eb11079b552421cc441ffaa9422010`
  与 `app/build/{dex,apk/lib}` 一致；`libraw.so` 的 `__kmp*` dynsym = 0；
  引擎导出 `nativeRawLibInfo`；dex 里有 `raw=`。

## 五、交付

`/sdcard/Download/SpektraLab-1.7.8ek-arm64-v8a.apk` = `SpektraLab-dev.apk`
**30,927,827 B**，SHA-256 `3268b38efa66dd135957f4f281f0f1aa389a2a20add18fd6ffd49a4a83fb9375`
1066 / 1.7.8ek，证书 `ecb8a401…`（可覆盖 1062/1063/1064/1065）。

## 六、边界

- 未装真机：`rawLibInfo()` 在真机上的字符串、导入路径、`armCrashStack` 的实际效果未验。
- 3F47（Maleoon 920，`import:opening cap=38698641`）**大概率**是 1062 的 OpenMP 那条；但它没有 native-crash 行，
  所以没有栈可证。装上 ek 再导入同一张 ARW，报告会直接写 `omp=1`（还是旧库）或 `omp=0`（另有原因，下一步查内存/并发）。
- 源码树已同步本次改动的 4 个文件，**未 commit**。
