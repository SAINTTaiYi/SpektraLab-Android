# 1.7.8cc / 1006 — D1 报错复查与两条修复（2026-12-09）

## 交付

| | |
|---|---|
| 版本 | `versionCode 1006` / `versionName 1.7.8cc` |
| 包 | `/sdcard/Download/SpektraLab-1.7.8cc-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 30,690,181 B |
| SHA-256 | **`e7782d35df94eb3af7f7b0415d33bb6d13218bb0121c9b0501ea75186f48a9bc`** |
| dex | 2,029,380 B，md5 **`e74109aa99ca4175399756d43062c235`** |
| 引擎 | 未变（`622d5071…`，与 1005 相同） |
| 门禁 | audit 467<490；contract 19/19；align/sign 通过 |

## 一、D1 里到底有什么（2026-12-06 → 12-09，`spektralab-logs`）

| tag | 条数 | 记录号 |
|---|---|---|
| boot | 11,375 | 2,523 |
| dial-sound（正常日志，拨盘第一格） | 616 | 609 |
| **error** | **379** | **125** |
| live-ok | 207 | 63 |
| **crash** | **116** | **87** |
| rotate | 33 | 29 |
| **native-crash** | **28** | **27** |

### ★ 约三分之二的 error 不是我们的

按版本分组（`error` tag）：

| version | 条数 | 记录号 |
|---|---|---|
| **`null (0)`** | **264** | **45** |
| 1.7.4t (839) | 85 | 53 |
| 1.6.0t (341) | 12 | 11 |
| 1.7.8h (933) | 3 | 3 |
| 1.7.8ba (978) | 1 | 1 |

`version=null` 的那 264 条，body 里是：

- `build=(native side not loaded)`、`device=(engine not created this launch)`
- `java.library.path=<path>:/usr/lib/x86_64-linux-gnu/jni:/lib/x86_64-linux-gnu/...` —— **这是 Linux/x86_64 的 JVM，不是 Android**
- `fonts/Inter-Light.ttf` 不存在（我们的字体是 Regular/Medium/SemiBold）
- tag 形如 `m1-result-cleanup` / `m1-capture-save` / `m1-gallery-sweep` / `m1-recovery-discard` —— **全树 grep 不到**

crash 里也有别人的：`com.cunmeng.darkroom`，版本 `0.1.411 (58432)` / `0.1.412 (58433)`，
`reason=6 (ANR)`。这两类都是同一个 sink 被别的项目/测试写进来的，不是用户报障。

**建议**：给 sink 加一个 per-app 的 key（或按 `package` 过滤），否则每次复查都要先剔一遍。

## 二、真实报错里，最大的一类已经在 910 之后修了

`error` 里最多的是 **44 条「导出失败」**，26 个记录号，绝大多数正文是：

```
ArrayIndexOutOfBoundsException: length=2; index=2
```

这正是 1.7.4t (839) 的 `exportJpegMixed` 只返回 `{w, h}`、而调用方读 `info[2]` 的耗时那一行 ——
**1.7.6t 起返回 `{w, h, elapsed}`**（`MainActivity.exportJpegMixed` 的注释点名 SL-261126-5608）。
839 上没有这个修复，所以每张「胶片强度 < 100 %」的 JPEG 都会在写完文件之后抛这个异常，
文件进不了相册。

同样已经修掉、但线上 839 还在报的：

- `this camera is not in the decoder's camera list`（E-1110）—— 文案与机型表都在，只是 839 太旧
- `cannot open Vulkan shader .../spk_geometry_resample_df.spv`（1.7.8h / SL-261207-A902）——
  现在的 `getResourcesDir()` 用**逐文件长度比对**证明镜像完整（`vulkanMirrorOk`），不是只看 `.mirrored` 标记
- `DNG JPEG XL`（E-1109）/ 尼康 HE（E-1108）—— 没有解码器，文案已给转换路径

**结论：这一批不是新 bug，是「该发版了」。** 线上还在 839，比本地落后 167 个版本。

## 三、本次修的两条

### 1. fotufilm：「frame is not the 135 gate's shape」直接失败

`SL-261209-8FBD`：`a 2048 x 1546 frame is not the 135 gate's shape (36.25 x 24.3)`。
一张从别的照片恢复过来的 look 带着 `overscanFormat=135`，而这一帧是 4:3（1.325 vs 1.492，差 11 %），
host 按 4.5 % 规则拒绝整次渲染。

**改成**：`fotuSlots` 里先算 `gateShapeFits()`（与引擎同一个 4.5 % 判据），不符就**不传 `rebate:1`**，
照片照常导出，只是没有片边，`DebugSink` 记一行 `fotu-rebate`。形状在「构图」页裁，不是靠一次失败的导出告诉用户。

### 2. 纹理上限：从 E-9000 变成可操作的 E-1006

`SL-261208-E1E8`：`spk_open failed: frame is too large for this GPU: its 9351 px long edge is above
the device's 8192 px texture limit`。这条以前落进「未归类的错误，请把这条截图发给开发者」。

**改成**：`SpkError.textureLimitPx()` 从引擎自己的句子里取出那个数，`format`/`shortForm` 都走
`E-1006`，文案说清「导入时选『缩到建议尺寸』；导出不受这个上限限制，仍按原图尺寸写文件」。
没有猜「8192 是常量」——Adreno 8xx 是 16384，取消息里的真值。

## 四、还没修 / 需要你定的

| 报错 | 数量 | 现状 |
|---|---|---|
| `Samsung SCG13` 机型未收录（E-1110） | 1 | LibRaw 的 `adobe_coeff` 没有这一条。**不编造矩阵**——要么给我那张原始文件（我按真实数据拟合），要么从 LibRaw master 摘一条带出处 |
| 纹理上限后的**自动缩图** | 1 | 现在只给文案。自动缩要在 `openSession` 失败后重解码一次（约 0.5–1 s），可以做，但那会改变「按原图」的语义，先问 |
| `process_tile -> 3`（fotufilm 返回 1/2） | 2 | `host.cpp` 里 `3` 只有 `g_cancelled` 一处来源；`fh_process` 开头已经清标志，说明是导出中途真被 `fh_cancel` 了。要定位得知道当时有没有切图/取消，样本太少 |
| `这次导出没有成功`（内容自检：平幅/逐行噪声） | 13 / 8 | 已知的「引擎偶发返回平缓冲」，自愈已做（换会话重导一次），这两例是重试也失败 |

## 五、验证

- javac 全量 + audit 467<490 + contract 19/19。
- 包内 dex 与 build 目录 md5 相同；`libspektrafilm_engine.so` 与 1005 逐字节相同（本次没碰引擎）。
- **未装真机**：fotu 片门那条要一张 4:3 的图 + 135 片门才复现，纹理那条要一台 8192 上限的设备。
