# 1.7.8en / 1069 — D1 报错全量盘点后的修复（2026-12-12）

## 一、盘了什么
D1 `spektralab-logs`，窗口 2026-12-10 00:00 起（`ts>=1796900000000`，9122 行）：
`error` 164 行 / 75 个记录号，`crash`（上一次退出）123 / 122，`native-crash` 70 / 70。
另有 `version=null` 的外部写入（`m1-*`、`com.cunmeng.darkroom`）已在统计里剔除。

## 二、逐类处置
| 报错 | 量 | 版本 | 处置 |
|---|---|---|---|
| 批量导出「没有选胶片」`[E-9000]` | **90 行 / 6 次批量**（total 9–47，fail 6–31） | 1062、1064 | **本版修**（见下） |
| `fotufilm 渲染失败（返回 1）`，主机日志 `process_tile -> 3` | 2 | 1062 | **本版修**（取消被压成 1） |
| `[E-1012] 引擎自己的着色器文件读不到`（`spk_zoom_bilinear_mirror` / `spk_mask_reduce` / `spk_geometry_resample_df`） | 3 | 1062 | 1064 已修（`vulkanMirrorOk` 长度校验 + `vulkan.staging` 原子换入） |
| `[E-1110] 这台相机还没有收录`（Samsung Galaxy S25 Ultra） | 2 | 1062、1064 | 需要原始文件；LibRaw 0.22.2 机型表里没有它，不编造矩阵 |
| `这次导出没有成功`（整幅同色 / 逐行噪声） | 1（839 另有 3） | 1062 | 自愈已换路径重试两次仍坏 ⇒ 引擎返回平缓冲，未定位（不是本次能闭的） |
| `导入失败 [E-1107]`（`.zip`、`1000009622`） | 2 | 1062 | 选择器给了非图片；文案已说明「这不是一张能解的图片」。后续可加 MIME 过滤 |
| native SIGSEGV 在 `libGLES_mali` / `libGLESv2_adreno`（hwui/TextureView） | **50（1062）/ 2（1063）/ 7（1064）** | 1062–1064 | **本版缓解**（观片台 GL 层生命周期，见下） |
| native SIGSEGV 在 `libraw.so+0x1708c4 / 0x18975c …` | 大批 | 1062 | 1063 已修（libraw 去掉静态 OpenMP）；`SL-261212-907B` 是 1062 崩溃补传（pc 超出 1064 的 libraw 长度） |
| `reason=3 LOW_MEMORY` / `reason=2 status=9` | 少量 | 多版本 | LMK / OEM 清理器，非可控；1066 的池子修复降低常驻 |
| `照片已不可访问` | 11 | 1.6.0t/e/f | 老版本；现行版本已改为本地副本 + 可读性预检 |

## 三、本版改了什么
1. **批量导出：每帧都有胶片可用。** 导入时还没选胶片（或旧会话恢复）的帧，`look.filmStock` 是空的，批量于是逐张报「没有选胶片」——一次 6–31 行。现在**以画布当前这支胶片/相纸兜底**，帧自己的构图（裁切/旋转/片边/日期）不动；`lut:` 同样按兜底处理；**视频**（`.mp4/.mov/…`，MediaStore 会混进同一格）直接跳过；一条都没有时只提示一次「先在胶片页选一支胶片，再批量导出」。
2. **fotu 的取消不再算失败。** 主机的瓦片循环在 `fh_cancel` 中途到达时返回 3，而 `fh_process` 把 `rc != 0` 一律当 1 —— 所以拨「光学印片机」（取消在跑的那次、起下一次）会弹「fotufilm 渲染失败（返回 1）」（SL-261212-B43F）。现在读到 `process_tile -> 3` 就按取消处理（静默）。下次重编 host 时应把 `host.cpp:5302` 改成 `return rc == 3 ? 3 : 1;`。
3. **观片台 GL 层不再在页面动画中途出现。** 199 条 native 崩溃里绝大多数（1062 的 50 条、1064 的 7 条）都以 `gl:active` 结尾 —— 那是 `LightboxGL`（TextureView + 自有 EGL 线程）刚被设为可见、SurfaceTexture 还没创建的时刻，栈在 `libGLES_mali` / `libGLESv2_adreno`（hwui 合成 TextureView）。改法：
   - 页面滑入动画**结束后**（320 ms）才 `setActive(true)`；关闭时**先** `setActive(false)` 再淡出。此前 `Stage` 一直在画同一张画面的 canvas 版（`Stage` 只在 GL 活着时跳过自己），所以不会白屏。
   - `isLive()` 现在是 `active && live && !failed`：隐藏即把画面交还 canvas。
   - **永不从渲染线程 `SurfaceTexture.release()`**：`stopPainter` 超时保留表面（`return false` + `failed`），宁可泄漏一个 SurfaceTexture，也不在 hwui 还持有它时释放（SL-261212-8838 那类）。
   - `setPhoto` 只上传软件像素：HARDWARE 位图先 `copy(ARGB_8888)`，回收/拷不出来就不上传（canvas 继续画）。
4. （上一版 1.7.8em/1068 的）「没设片边也冒片条」与胶片强度双重曝光，一并在这里。

## 四、验证
- 成品 APK 的 `classes.dex` + `app_process` 反射：
  `A 无胶片帧 → fotu:verita200d / fotu:crystal-archive（copy，不是原对象）`；
  `B look 为 null → 画布那套`；`C 自己有胶片 → 原对象`；`D lut: → 兜底`；
  `E 画布也没胶片 → null（批量只提示一次）`；`F clip.MP4 → true，a.JPG → false`。
- 批量计划/probe 记录 `/sdcard/Download/batchfix.txt`（已删）；引擎侧 `process_tile -> 3` 的判据来自 B43F 的 74 KB 日志。
- audit 9 条全绿（swallowed 487 < 490）；contract 19/19；11 库闭合；67 SPIR-V；16 KiB 对齐；v2+v3。

## 五、交付
`/sdcard/Download/SpektraLab-1.7.8en-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,927,827 B，SHA-256 `2b535fae01f32b77bc74fd4f734d474c1369ea9d9c5cf76464f428377208dc44`
- `classes.dex` 2,286,996 B md5 `468af4e90521fa9e7e267c56d2c3113f`
- 11 个 .so 与 1066–1068 逐字节相同（engine `e1a9cfe6…`、libraw `c4eb1107…`、fotu host `a4467911…`）
- versionCode 1069 / versionName 1.7.8en（APK 内 binary manifest 实测）
- 1.7.8em（1068）已被本版取代；未装真机、未发版、未提交

## 六、还开着的
- `[E-1110]` Samsung S25 Ultra：需要那张原始文件才能补机型表。
- `这次导出没有成功`（平缓冲）：需要引擎侧定位，不是 UI 能自愈的。
- `导入失败` 里非图片被选择器放进来：下一步按 MIME 过滤 + 专门文案。
- 观片台 GL 崩溃：本版去掉了「动画中途显示」这个已知触发点，真机判据是 `boot.txt` 不再出现「`gl:active` 是最后一条」。
