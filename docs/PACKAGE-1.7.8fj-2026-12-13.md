# 1.7.8fj / 1091 — 导出遇到 DEVICE_LOST 时自动重建引擎重试一次

现场：**SL-261213-D662**，1.7.8fi / 1090，Xiaomi 25053RT47C（Redmi Turbo 4 Pro），
Adreno 825 / 驱动 512.800.71，4284×5712（24.47 MP），FUJIFILM 400 + Kodak Portra Endura，
`tier=full`，JPEG，无片边、无裁切、几何恒等。

用户看到：

```
[E-1004] GPU 驱动被重置（过热或单次运算过久），请等机器凉下来再试
（RuntimeException: full render failed (-5): Vulkan upload failed (VkResult -4, DEVICE_LOST)）
```

## 1. 结论：不是过热，也不是这张图太大

同一条 `boot.txt` 里，从开 session 到报错**只有 5.5 秒**：

```
12:09:00.182 export | fresh session for tier=full
12:09:02.540 export-mem | 5s avail=1947MiB  pool total 1.62 GB, live 1.33 GB
12:09:02.781 export-mem | 5s avail=1922MiB  pool total 1.75 GB
12:09:05.702 export-error | tier=full ... Vulkan upload failed (VkResult -4, DEVICE_LOST)
```

5.5 秒、33–38 °C，谈不上「单次运算过久」；pool high-water 1.62 GB，对 24.5 MP
（100 B/px 的账约 2.45 GB）也不越界。E-1004 那句「过热」是以前编的因果。

## 2. 本机复现：同帧同参数，十次只掉一次

引擎与包内逐字节相同（`libspektrafilm_engine.so` = `3f7053a1c8bced3050424837ef1e006d`），
参数取 D1 里 `export-params | tier=full` 的原文，源图用 `exp_speed` 的合成渐变（DEVICE_LOST 与画面内容无关）：

| 组 | 条件 | 结果 |
|---|---|---|
| A | `contrast_mask_active=true`（用户原参数） | 第 1 次 **FAIL** `Vulkan upload failed (VkResult -4, DEVICE_LOST)`；之后 9 次全过（6.1–6.5 s） |
| B | `contrast_mask_active=false` | 4/4 过（5.97–6.15 s） |
| C | `contrast_mask_scale=0.07 → 0.02` | 过（6.34 s） |
| D | 10 MP 同参数 | 过 |

所以 `contrast_mask` **不是**根因：同一份参数在一台机器上连续跑十次，只有一次掉。
`MainActivity.isDeviceLost()` 的注释早就写着同一件事（44.7 MP / 128 MiB 机型上「about once in three runs」）。

## 3. 修复路径的端到端验证（探针 `~/spk-debug/gpu/retrytest.cpp`）

`retrytest` 复制了 App 现在做的事：失败 → `spk_engine_destroy` → `SPK_FORCE_CHECKPOINT=1` → `spk_engine_create` → 同一帧再跑：

```
[0] FAIL 3737 ms Vulkan batch submit/wait failed (VkResult -4, DEVICE_LOST)
[0] after rebuild ok 5991 ms 4284x5712 mean=0.604414 hash=7c4decb4734c4a3d
[1] ok 4533 ms 4284x5712 mean=0.604414 hash=7c4decb4734c4a3d
[2] ok 4580 ms 4284x5712 mean=0.604414 hash=7c4decb4734c4a3d
[summary] ok=3 lost=1 rebuilt=1 hashMismatch=0
```

- 重建后**同一帧立刻成功**；
- 三次的整幅 FNV-1a **完全相同**（`7c4decb4734c4a3d`）⇒ 重试不改变一个像素；
- `spk_engine_destroy` 在 DEVICE_LOST 之后**不 abort**（rc=0）。

## 4. 改了什么（只改 Java，`.so` 一个字节没动）

`MainActivity.exportImage` 的 catch 里，在片边/片门自愈之前插入：

```java
if (!batchExportRunning && exportHeals < 2 && isDeviceLost(msg)) {
    ++exportHeals;
    try { SpektraLabEngine.setEnv("SPK_FORCE_CHECKPOINT", "1"); } catch (Throwable ignored) { }
    SelfHeal.repaired("export-device-lost", msg.substring(0, Math.min(90, msg.length())));
    runOnUiThread(() -> {
        if (exportProgressBar != null) hideBusy();
        statusText.setText("显卡驱动重置了一次，正在重建引擎重试…");
        rebuildEngineOnly("export device lost");   // UI 线程：它会动货架队列与引擎
        exportImage(f2, t2, onDone);
    });
    return;
}
```

- **批量路径早就有这一半**（`batchItemFinished` → `uiHandler.post(() -> rebuildEngineOnly("batch device lost"))`），
  单张是漏的；这里复用同一个 `rebuildEngineOnly`，它不 `reopenFrameForced`，所以不会打断画布。
- `exportHeals` 是**每次用户导出**（`exportFromSheet` 36672 / `startBatchExport` 51385）置 0，
  自愈递归里不重置 ⇒ 最多两次（与片边/片门自愈共用预算），不会无限重试。
- 原来那句注释（「a plane that does not fit, **a lost device** … fails the same way a second time」）是错的，已按实测改写。

`SpkError` 的 1004 文案改成事实：

> 显卡驱动丢弃了这一次渲染（同一张图多数次能过，Adreno 上偶发）。程序已自动重建引擎重试过；
> 仍然失败请关掉其它应用再试，并把这条发给我——驱动状态与可用内存比温度更相关

## 5. 验证

- `audit.py`：9 条全绿，swallowed **489 < 490**，其余 0。
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- 包内 dex 里五个新串各出现一次：`export-device-lost` / `export device lost` /
  `显卡驱动重置了一次，正在重建引擎重试…` / `显卡驱动丢弃了这一次渲染` / `SPK_FORCE_CHECKPOINT`。
- 12 库闭合、67 SPIR-V、v3 签名（证书 `ecb8a401…`，可覆盖 1090）。
- `libspektrafilm_engine.so` `3f7053a1…`、`libfotufilmhost.so` `a4467911…`、`libspkpatch.so` `d0c2ea84…`
  与 1.7.8fi(/1090) **逐字节相同**。引擎未重编 ⇒ Z50 金标 `913ed9890ef57520` 不受影响。

## 6. 包

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8fj-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | **30,997,601 B** |
| SHA-256 | `968f1689d9e467b9cbcf80aa202015a9f0fc8fe7d1dc5d7907b465ef28d9c60b` |
| MD5 | `9bf342edb9f68ec4e035b45225b23c69` |
| versionCode / Name | **1091 / 1.7.8fj**（`PackageManager.getPackageArchiveInfo` 实测） |
| classes.dex | 2,357,236 B, md5 `18d694bd5814a4def8c463aa2ddd2ea4`（包内 = `app/build/dex/`） |
| 备份 | `~/spk-debug/dev-1091.apk` |
| 旧包 | `SpektraLab-1.7.8fi-arm64-v8a.apk` 已删 |

**未装真机**（本机无 adb）。判据：同一张 4284×5712 再导出，若驱动再掉一次，
状态栏应显示「显卡驱动重置了一次，正在重建引擎重试…」，约 3–6 秒后正常完成；
连续两次失败才会看到新的 1004 文案。

## 7. 这次日志里另外三个真 bug（**没修**，不在本次范围）

1. **`frame | index unreadable: …/pack-core/frames/index.txt: ENOENT`（每次启动）**
   `app/src/main/assets/frames/` 只有 5 个模板的 `{under,over}.png` + `text.txt`，**没有 `index.txt`**
   （`pack-core.lz` 里 `index.txt` 出现 0 次）。`FrameTemplate.all()` 只从这份文件建列表、没有内置兜底
   ⇒ **画框模板列表永远为空，功能整体不可用**。恢复办法：从 `under.png`/`over.png` 都透明的矩形
   量出窗口（`id|name|W|H|winX|winY|winW|winH`），生成后打进 `pack-core`。**不编造矩形。**
2. **`deconv | set failed: UnsatisfiedLinkError: nativeSetCaptureSharpen`**
   **`denoise | set failed: UnsatisfiedLinkError: nativeSetDenoise`**
   Java 只有声明（`SpektraLabEngine.java:211/230`），`app/src/main/cpp/` 里**没有任何实现**
   ⇒ 「拍摄锐化」「降噪」两个参数从下发到解码全程为空。与 1.7.7z 那条「JNI 只有声明没有实现」同族。
3. **`motion-photo | column: IllegalArgumentException: Invalid column is_motion_photo`**
   MediaStore 查询列名不存在，每张图抛一次并被 catch；实况识别只能靠后面的 XMP 探测。
