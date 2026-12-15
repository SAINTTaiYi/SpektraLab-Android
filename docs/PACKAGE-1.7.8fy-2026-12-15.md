# 1.7.8fy / 1106 — LibRaw 0.22.3；两条上游事项的实测结论

本地交付，**未发版、未 push、未装真机**。这一版只有原生库与版本号变了：`classes.dex` 与上一版**逐字节相同**。

## 一、交付

| | |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8fy-arm64-v8a.apk` = `SpektraLab-dev.apk` | 31,317,089 B |
| SHA-256 | `0c2e2994d8d627a7ff038b054b576bb2ed3be121ba0d31716be43236756c6326` |
| versionCode / versionName | **1106 / 1.7.8fy**（两棵树 manifest） |
| `classes.dex` | 2,394,528 B md5 `7c4d6e20577e15713fb26732fc7ab53a`（= 1.7.8fx，**没变**） |
| `libraw.so` | **1,498,032 B md5 `e3f44be00a57d0e3ff5652063c488e48`**（0.22.2 是 1,497,456） |
| `libraw_r.so` | 1,497,040 B md5 `c35ee87e4ceac4de72e6503cb8e00c41` |
| engine / pack | `b63ac969…` / 未变；12 库闭合、67 SPIR-V、16 KiB 对齐、v2+v3 |
| 备份 | `~/spk-debug/dev-1106.apk`、`delta-bases/1.7.8fy.apk` |

## 二、LibRaw 0.22.2 → 0.22.3（已进包，已验）

`app/build/build-libs-raw.sh`：`SRC`/`TARBALL`/URL 换成 0.22.3，HE 嗅探补丁从 `-p1 -d $ROOT` 改成 **`-p2 -d $SRC`**（pat**ch 头里带 `pristine/LibRaw-0.22.2/`），并在文件头写清为什么停在这个版本。三个本地补丁都幂等、都在 0.22.3 上原样生效：HE 嗅探（`tiff.cpp`）、**23 条新机型**（`colordata.cpp`，`Z50_2` 在编出来的 .so 里）、DNG 1.7 JPEG XL（`fp_dng.cpp`）。

0.22.3 是**纯 bugfix**（32 个提交，无新机型），真正落在我们路径上的是两条 X-Trans：

- `xtrans_demosaic.cpp`：插值**读原始像素**（先把整幅拷进 `destimage` 再写）。代价是**整幅第二块图像缓冲**（(h+6)(w+6)×8 B）。
- `misc_demosaic.cpp`：**half-size** 的全绿相位改从 CFA 布局推断，不再靠「扫像素找 R==B==0」（左上角暗的时候会挑错相位）。

### A/B 实测（`~/spk-debug/rawab/`，`ab <raw> [half]`，直接调 LibRaw 公共 API，user_qual=2）

| 文件 | 0.22.2 | 0.22.3 | 结论 |
|---|---|---|---|
| `nef/z50_lossless.nef`（Bayer） | `e69370972c910bd5` 64.03/68.36/57.08 | **同** | **逐字节相同** |
| `dng/s24_12mp_jxl.dng`（JXL 52546） | `121956fff12fdb4e` | **同** | 补丁没被版本变化打断 |
| `dng/s23_12mp.dng`（lossless 3 通道） | `3dbcc0bfb2ac9383` | **同** | 同上 |
| Fuji `RAF预览图…RAF` full（4170×6246） | `fd8ee3be22bf27e2` 22.419/18.619/6.878 **404 MB** 7089 ms | `f16923e2792557a6` 22.420/18.618/6.880 **467 MB** 6952 ms | 像素变了，**峰值 +63 MB**，时间不变 |
| 同上 half_size=1 | `1040be384f0406ef` 143 MB | **同** | 这一帧的相位本来就挑对了 |

**差异在哪里**：两版逐像素比，只有 0.21 % 的像素 >1/255（max 22），而且**全部落在 `row % 496 == 282` 这一条上**（496 = `LIBRAW_AHD_TILE 512 − 16`）—— 每个 tile 一行。最差 8 行的 `row % 496` 全是 282，行均值 |Δ| 0.55 对中位 0.0023。⇒ 0.22.2 的 bug 在画面上是**每 496 行一条发丝**，修掉的就是它。

### 产品级回归

- `fx_test` Z50 NEF：**`913ed9890ef57520`，mean 77.03/90.02/86.64**（金标，包内 .so 跑）。
- `fx_test` Fuji RAF：`be55e51dea9da668`（0.22.2）→ **`bbb824d508c18545`**（0.22.3），st=0，mean 两版到两位小数相同 —— 与上面「一条发丝」一致。
- `check-libs`: 12 libraries, every DT_NEEDED resolves；`apk-assets`: 67 SPIR-V。

**边界**：26 MP 的 X-Trans 全尺寸解码峰值 +63 MB（404→467）。100 B/px 的预算口径没变，但低内存机型做 40 MP 富士全尺寸时余量要按这个再让一点。

## 三、Generic Color (C-41) / Generic B&W：**没有做**，理由在代码里

上游把这两支写在 `Sources/FotufilmCore/GenericNegativeStock.swift` 里，**不是**量测档案：

- id 是 `generic-c41` / `generic-bw`，**schemaVersion 2**，曲线是解析式
  （C-41：dMin 0.20/0.58/0.85，gamma 0.65，toe −1.25；B&W：dMin 0.15，gamma 0.65）;
- 染料与片基是**高斯近似**（`normalizedGaussian(660/545/445 nm)`、`0.18 + blueMask + greenMask`），
  不是测出来的光谱；
- 它们只经 `negativeStock(id:)` / `isGenericNegative(id:)` 暴露，**专给「扫未知底片」**的 workflow，
  `presetIDs` 里没有它们 —— 上游自己也说「kept separate … so they only appear for scanned negative
  workflows and never clutter positive digital film catalogues」。

我们是一张**策展胶片货架**（选一支「看」的胶片），把两支解析式占位放进货架，正好落进
「不许编造」那一条。要加也行，但得先认下「这不是一支胶片」。

**更值得加的是同一目录里已经存在的真档案**：`Sources/FotufilmCore/Stocks/` 有 `phoenix200.json`
（Harman Phoenix 200 = **红凤凰**，schema v4，随 #352 迁到 QDI 耦合）、`kodacolor100`、
`superia400`、`reala100`、`infraredcolor` —— 我们的 57 条 catalog 里都没有。加 `phoenix200`
还能把搜索里的「红凤凰」从「片库没有这支」变成真的。**代价是一条真档案的 cfg 要按老办法克隆模板生成**
（我们没有 Halide，`mkassets.py` 那条路），需要你点头。

## 四、Portra 400 在 Endura 上的「趾部查 print 表」：**我们的引擎里没有这个阶段**

`src/core/print_lut.cpp` 的 print LUT 只服务 `preview_stock_lut` 与 DI 包，**不在渲染路径上**；
我们的冲印是光谱链（负片密度 → 透射 → 相纸曝光 → 相纸 H&D 曲线），没有「按胶片密度查相纸表」这一步。
所以 2.4.3 那个说法在我们的代码里无法成立 —— 但仍然量了一次，确认没有同症状：

`~/spk-debug/toeprobe/toe_probe <res> <film> <print>`：1024×64 一列一档（−6 … +4 EV），**整幅逐行平均压掉颗粒**，±0.23 EV 居中斜率。

```
kodak_portra_400 + kodak_portra_endura      maxLuma 216.9
  -4.59 15.69 (1.33)   -3.50 17.98 (3.42)   -2.86 21.13 (7.17)   -2.56 24.34 (10.9)
  -4.28 16.14 (1.67)   -3.34 18.54 (4.61)   -2.72 22.58 (8.98)   -2.25 28.19 (16.1)
  -4.04 16.57 (1.72)   -3.18 19.28 (5.22)   -2.48 24.80 (12.0)   -1.62 41.36 (28.6)
fujifilm_c200 + crystal_archive_typeii      maxLuma 218.8（同形状，底部更低）
```

−2.5 EV 附近**没有台阶、没有平台**：斜率从 1.3 平滑升到 31；真正的平台只在 −4.4 EV 以下
（相纸黑，2.4 log ≈ 8 档的地板，两支胶片都一样）。判决：**没有要移植的东西**。

## 五、没做 / 边界

- 未装真机（富士导入、实机内存）。
- `LibRaw-0.22.2` 源码树与 tarball 留着做 A/B 基线（8.8 MB + 1.7 MB），`~/spk-debug/libraw-0222.so` 也是。
- 0.22.3 的 Sony YCbCr/CRX/3FR 边界检查只是「坏文件不越界」，没有样本可复现；它们随版本一起进来了。
