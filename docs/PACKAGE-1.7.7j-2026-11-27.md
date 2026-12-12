# 1.7.7j (907) — 分带第 2–4 步：画布按窗、输出流式、源图落盘

构建时间 2026-11-27 22:52 CST。包名 `app.spektralab`，versionCode 907，versionName 1.7.7j。
开发包：`/sdcard/Download/SpektraLab-dev.apk` = `SpektraLab-1.7.7j-arm64-v8a.apk`，
31,891,146 B，SHA-256 `214f97468c1a9b37eee323acc976326db2e95c13b14d6b6ef10b64753ec9ae92`。

## 一、做了什么

1. **画布按窗生成**（`rebate_composite.cpp`）。`canvas_pass` 拆成
   `sample_frame_window` + `canvas_band(P, frame, fw, fh, stride, frame_y0, frame_rows,
   out_r/g/b, out_stride, gate, film, cov_stride, cy0, cy1)`：一次只算 `[cy0, cy1)` 行，
   输入的帧是 `[frame_y0, frame_y0+frame_rows)` 的窗口，但**夹取用的是整帧的边界**
   （`fw/fh`），所以窗口只要覆盖这一带读到的所有行，算术与整幅逐位相同。
   `canvas_pass` 保留为包装（三平面 + 交织），小画布/ Strip 缓存仍走它。
   新增 `canvas_rows_source(P, fw, fh, cy0, cy1, &y0, &y1)`：把一条画布带的四角经
   同一仿射映射回源行，并并上闸门 flare 的夹取范围（clamp 单调 ⇒ 只扩到闸门边），
   再按双线性 floor/floor+1 各留 1 行。
2. **输出流式**（`host.cpp`）。每带 `fotufilm_halide_process_region(...)`（紧凑输出，
   只写 interior 行）→ 交织 → 视图层 → `display_p3_into` → `print_after_rows` →
   `film-positive` 夹取，全部按行。整幅 8-bit `rgb` 仍保留（100 MP ≈ 300 MB，设计如此），
   但 12 B/px 的 `got_r/g/b`、`interleaved` 全部变成一条带。
   `print_after` 拆出 `print_after_rows(..., cov_y0, y0, y1)`；`Canvas` 覆盖面
   （gate/film/ink）也只按带分配。
3. **源图落盘**（`host.cpp`）。新增 `SceneSpill`（`<cache>/scene-<pid>-WxH.f32`，
   裸 float，逐位不变；`create` 会先清掉上次崩溃留下的 `scene-*.f32`）。
   缩放到目标尺寸也改成按带直接写盘：`reduce_into_spill(...)` ——
   分离式面积重采样的**水平中间层只保留一条带的源行**（50 MP 时原来是 750 MB），
   抽头与求和顺序不变。之后 meter、画布、develop 都从盘上按窗口读回。
4. **测光按带**（`tone.hpp` 的 `Measurement::add_rows`）。每个 cell 的行区间是连续的，
   自上而下喂带 ⇒ 同一个 `double` 里同一顺序累加 ⇒ 与整幅 `add` 逐位相同。
5. **视图层按带**（`view_adjust.hpp` 的 `apply_float_spatial_rows`）。
   `spatial_core` 增加 `band_y0/band_y1`；读入与写出分开（整幅版读的是 ring 里的
   *写前*值，所以带版必须用干净的输入缓冲）。develop 的 interior 因此带上 12 行
   `view_reach` 的余量。

开关：`FH_STREAM=0` 强制整幅（A/B），`FH_STREAM=1` 任意尺寸强制分带；
`FH_BAND_ROWS`/`FH_BAND_APRON` 不变。默认 ≥8 MP 的帧走分带。

## 二、逐字节（唯一允许的差异是 ICC 创建时间，偏移 [62,74)）

| 用例 | 画布 | 整幅 vs 分带 |
|---|---|---|
| 135 片边，edge 3000 | 3278×3028 (9.9 MP) | **相同**（1 字节，ICC） |
| 135 片边，edge 5200 | 5684×5249 (29.8 MP) | **相同**（1 字节） |
| 135 片边，edge 6000 | 6558×6056 (39.7 MP) | **相同**（1 字节） |
| 无片边，edge 6000 | 6558×6056 | **相同**（1 字节） |
| 锐化 60 / 半径 1.2 / 蒙版 20 / 纹理 30 | 3278×3028 | **相同**（1 字节） |
| TIFF 16-bit linear | 3278×3028 | **完全相同（0 字节）** |
| 印刷画框 paper-5x7 | 2939×2099 | **相同**（1 字节） |

## 三、内存与时间（Adreno 825，设备 12 GB）

| 画布 | 整幅峰值 | 分带峰值 | 整幅耗时 | 分带耗时 |
|---|---|---|---|---|
| 39.7 MP (edge 6000) | 2225 MiB | **1069 MiB** | 21.9 s | 21.2 s |
| 74.0 MP (edge 8192) | —（未跑，整幅需 >3 GB） | **1482 MiB** | — | 35.2 s |
| **116.1 MP (edge 0 → 10726×7151 源)** | — | **2024 MiB** | — | **57.4 s** |

116 MP 那一档是本次的目标形态（11214×10356 片边画布，JPEG q0.98 31,305,994 B），
峰值 2.0 GB 里 1.23 GB 是解码器给出的整幅 float（16 B/px，源 76.7 MP），
分带链自身约 0.8 GB。**离 ≤1 GB 还差一个「解码也分带」**——那是下一步，不是这一步。

## 四、门禁

- `scripts/audit.py`：9 条规则全过（swallowed exception 487 ≤ 基线 490）。
- `tools/contract-tests/run.sh`：13 组全过（368 项）。
- `check-libs`：10 libraries，DT_NEEDED 全部可解析；61 个 SPIR-V 无孤儿。
- 包内 `classes.dex` / `libfotufilmhost.so` 与 `app/build/` 产物 md5 相同
  （`8612b106…` / `642ba8df…`）。
- 包内 dex + 包内 native 跑 `app_process` 入口：edge 3000 与打包前逐字节相同（仅 ICC）。

## 五、顺带的 Java 改动

`MainActivity` 的画布上限模型从 68 B/px 改成 26 B/px（实测 18.3 B/px + 42 % 余量）：
分带之后与画布同长的只有一条带、字节图和编码器副本，不再是整幅浮点平面。
84 MP 的地板不变，所以小内存设备行为与 1.7.7i 完全一致。

## 六、没做的

- 解码器仍然一次给出整幅 float（16 B/px），这是 116 MP 的 2.0 GB 里最大的一项。
- 印刷画框的 `compose` 仍整幅（它是另一条路，输入是已完成的 rgb）。
- JPEG 编码仍是 `ffc_encode` 整幅 RGBA（+4 B/px 的副本）；codecs 库没有流式入口。
