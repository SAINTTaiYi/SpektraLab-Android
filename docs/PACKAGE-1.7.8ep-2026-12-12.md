# 1.7.8ep / 1071 — 1.7.8eo 的回归：结果缓冲按「块容量」精确比对，换一次预览尺寸就 E-1008

现场 **SL-261212-5F61**（1.7.8eo/1070，Adreno 740，128 MiB，源 4096×3072）：
`渲染失败 [E-1008] 图形资源创建失败（RuntimeException: spk_reprint failed (-5): invalid Vulkan result buffer）`；
同一条日志里更早还有 `prefetch | render …: spk_render failed (-5): invalid Vulkan result buffer`（胶片卡片 `long=256`）。

## 根因（我 1065 引入的）

`VulkanGpu::allocate()` 的复用分支允许把手上的空闲块交给**更小**的请求：
`b->bytes >= bytes && b->bytes <= bytes + max(bytes, 32 MiB)`，并记 `used = bytes`。
1065 之前 host-visible 的结果缓冲**永远不进池**，所以每次都是精确大小分配。

1065 把复用条件从 `if (!persistent && !host_storage)` 改成 `if (!persistent)` 之后，结果缓冲也开始复用，
而 `texture()` 的判据是**精确相等**：

```cpp
size_t(row_stride_px) * height * 4u * sizeof(uint16_t) != buffer->bytes   // ← 块容量，不是请求
```

于是「1536×1152 的帧落在 2048 长 的块里」⇒ `bytes` 对不上 ⇒ `invalid Vulkan result buffer`。
画布只要不改尺寸就一直正常，**改一次预览尺寸或让卡片先跑一遍就炸**。

## 改法（engine/src/gpu/vulkan_gpu.cpp，`texture()` 内五处）

按 `buffer->used`（"这块里调用者要了多少"，字段注释原话）判定与映射，块容量更大的情况自然成立；
`used == 0`（没走过 `alloc` 的块）仍退回 `bytes`。同时 `mapped_range` / `malloc` / `read` / 日志
都改用本次帧的 `frame_bytes`，不再把整块都映射/读回。

## A/B（同一探针，同一二进制路径）

`~/spk-debug/gpu/sizechange.cpp`：一个会话里 `2048 → 1536 → 256 → 2048 → 1536 → 1024`
（4096×3072 合成源，`~spk-debug/res-1040/resources`，`app_d100.json`）：

| 判据 | 结果 |
|---|---|
| 旧（`buffer->bytes != frame_bytes`） | `edge 1536 render st=-5 invalid Vulkan result buffer`，**fails 1** |
| 新（`used`） | 六次全 `render ok`，**fails 0** |

失败点正是「2048 之后再回到 1536」——与用户日志里「先 1536、后改尺寸」的时序一致。

## 回归门

- **Z50 金标 `913ed9890ef57520`**（mean 77.03/90.02/86.64）**未变**。
- `check-libs` 11 库全部 DT_NEEDED 解析；68 shader 0 失败；`audit` 487<490；契约 19/19（本版未跑，Java 未改）。

## 包

- `/sdcard/Download/SpektraLab-1.7.8ep-arm64-v8a.apk` = `SpektraLab-dev.apk`，**30,927,827 B**，
  SHA-256 `696a664e61d1e3dfddb92d733a4113e738e1a5af701072da8f598b13d8dc3311`。
- versionCode **1071** / 1.7.8ep（binary manifest 实测）；`classes.dex` **未变**（`ed2de4cb…`）；
  包内 `libspektrafilm_engine.so` **`49dde6be2f0170514c9cc2fa3b52c2fd`**（3,037,360 B，比 1070 多 16 B），
  其余 10 个库与 1070 逐字节相同。

## 未验

未在真机装包；真机判据是「改一次预览尺寸（或先让胶片卡片跑一轮）再渲染」不再报 E-1008。
