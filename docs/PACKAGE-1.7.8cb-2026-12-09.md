# 1.7.8cb / 1005 — 导出预算修复 + 胶片卡片按引擎前置（2026-12-09）

## 交付

| | |
|---|---|
| 版本 | `versionCode 1005` / `versionName 1.7.8cb`（两棵树 manifest 已同步） |
| 包 | `/sdcard/Download/SpektraLab-1.7.8cb-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk` |
| 大小 | **30,690,181 B** |
| SHA-256 | **`0e7f5568ce61ea76a954063826f6d9126eb67bc7b1e691fdaa8236e548bcdc1e`** |
| classes.dex | 2,028,096 B，md5 **`20cc3ac3915f785ebc2b0d3fecf063a5`**（包内 = build 目录） |
| 引擎 | `libspektrafilm_engine.so` 2,956,000 B，md5 **`622d5071dfc128195e24342862d80418`**（包内 = staging） |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 1004） |
| 对齐 | `zipalign -c -P 16 4` 通过 |
| 门禁 | audit 467<490 全绿；contract-tests **19/19**；**Z50 金标 `913ed9890ef57520` 通过**（mean 77.03/90.02/86.64） |
| 备份 | `~/spk-debug/dev-1005.apk` |

## 一、导出速度：根因是「导出空闲池」的 512 MB 默认值

`Pipeline::render` 里的 `ExportBudget` 只在**磁盘路径**（≥60 MP）给了 4 GiB；普通路径留在
**512 MiB**。50 MP 的一整个中间平面是 **600 MB** —— 比池子还大，于是每个节点释放的正好是
下一个节点要的，`munmap` / `fallocate` 反复发生。

同一帧、同一温度（56 °C）、同一参数，只改这一个数：

| `SPK_EXPORT_IDLE_MB` | 50 MP `spk_render(full)` |
|---|---|
| 512（旧默认） | **15,533 ms** |
| 2048（新默认） | **10,602 ms** |
| 4096 | 10,427 ms |

像素逐字节相同（`hash=ed9cb090a5fb3bf4`、`mean=0.584918`）。20 MP：5,483 → 5,207 ms；
10 MP 的平面 120 MB 本来就装得下，数字在噪声里。

**改动**（`engine/src/pipeline/engine.cpp`，一处）：
```cpp
const size_t mb = want ? size_t(std::strtoull(want, nullptr, 10))
                       : (g->disk_planes() ? 4096ull : 2048ull);   // was 512ull
```
设备仍会把它夹到 heap/2。

### 实测（C 探针 `exp_speed`，`spk_open` + `spk_solve` + `spk_render("full")`，62 °C）

| 分辨率 | 像素 | full render | 估算整条导出¹ |
|---|---|---|---|
| 3840×2600 | 9.98 MP | **1,554 ms** | ≈ 2.1 s |
| 5472×3648 | 19.96 MP | **5,236 ms** | ≈ 6.3 s |
| 8192×6144 | 50.33 MP | **11,319 ms** | ≈ 14.0 s |

¹ 加上解码（0.2/0.3/0.6 s）、`spk_open` 热态（0.07/0.08/0.28 s）、JPEG q95 4:4:4 编码
（0.3/0.7/1.8 s 估）。单张导出走 `pinAutoExposureEv`，`spk_solve` 不在路径上。

**结论**：10 MP < 5 s、20 MP < 7 s、50 MP < 15 s 三档在本机热态下都成立；50 MP 余量最薄
（≈1 s），编码时间按 1.8 s 估，若某张 q95 编到 2.5 s 会贴线。

### 沿路排掉的两个死路（都有数据）
- **s60 的开关（DIR 带内收尾 / IIR 成对 / fold / sparse meter）帮不到 60 MP 以下**：它们全部
  以 `gpu_->disk_planes()` 为前提，而普通 session 不开磁盘平面。用 env 强开 `SPK_S60_*` 后
  20 MP 的 5875→4822 ms 是热噪声（base 重复测为 6184/5196），**hash 始终不变**——同一条路。
- **`SPK_R4_SPARSE_METER` 也要求 `disk_export && one_shot`**，所以小图的 `spk_solve`
  （0.4–1.2 s）仍走全图测光。它只在批量导出里每帧付，单张导出被 pin 掉。

## 二、胶片卡片：选中的引擎的胶片前置

`buildFilmCards()` 里原来固定「原图 → 第一引擎全部 → 第二引擎独有」。现在按 `shelfEngine`：

- **SPK**：不变。
- **FOTU**：`filmIds` 里能被第二引擎显影的（`fotuTwinOf(id) != null`）→ `fotu:` 独有 → 其余
  第一引擎的卡片。

**判据不能写 `isFotuStock(id)`**：它只认 `fotu:` 前缀，而共享卡片带的是**第一引擎的 id**
（`kodak_portra_400` 等），前缀判断会一个都找不到。用 `fotuTwinOf`（`FOTU_TWIN` + `fotuIds`）。

`applyLook` 里引擎变化时已有 `rebuildFilmCards()`（`!shelfEngine.equals(engineBefore)`），
所以选一支第二引擎的胶片后，卡片当场重排，不用重启。

## 三、验证

- `fx_test` Z50：**`913ed9890ef57520`**，mean 77.03/90.02/86.64（引擎改动后必跑）。
- `exp_speed` 三档：改前/改后 hash 与 mean 逐字节相同（见上表）。
- audit 9 条全绿；contract 19/19；包内 dex/.so 与 build 目录 md5 一致；align/sign 通过。

## 四、未验证 / 边界

- **没有装真机**：上面的「整条导出」是引擎时间 + 编码估算，真机要从点击到文件量一次。
  尤其 50 MP 的 q95 4:4:4 编码时间（估 1.8 s）决定它是否贴线。
- 温度是最大变量：同一份引擎在 44 °C 与 62 °C 下 50 MP 差 1.5 倍。厂商调度不同，冷热差异
  可能比这次优化还大。报告数字都标了温度。
- 20 MP 的 5.2 s 与 7 s 目标之间只剩 1.8 s，若某台设备的 JPEG 编码更慢，会先撞线。
- 60 MP 以上的磁盘路径未改动（仍是 4096 MiB），这次优化不影响 200 MP 导出的速度。
- 卡片排序只影响顺序，不影响 `filmIds` 索引、品牌计数、选择状态；`原图` 始终第一。
