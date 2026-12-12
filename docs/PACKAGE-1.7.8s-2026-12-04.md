# 1.7.8s / 944 — 安装包 42.0 MB → 29.4 MB（−29.9%）

日期：2026-12-04
基线：1.7.8r / 943（42,014,811 B）
交付：`/sdcard/Download/SpektraLab-1.7.8s-arm64-v8a.apk`
大小：**29,448,623 B（28.09 MiB）**
SHA-256：`7a0287d72a959c3a6a59bc978941fa01d9e9814f9e9821338d8911aea1395b94`
证书：`ecb8a401…`（与 943 相同，可覆盖安装）
签名：v2 + v3；`zipalign -c -P 16 4` 通过

## 一、钱花在哪了

| 手段 | 之前 | 之后 | 省 |
|---|---:|---:|---:|
| `libc++_shared.so` 未 strip（9.24 MB 里 8 MB 是 DWARF） | 2.17 | 0.38 | 1.79 MiB |
| `libz_1.so` / `libspektrafilm_engine.so` 的 `.symtab` | 1.59 | 1.44 | 0.15 MiB |
| `assets/resources` 130 支 profile + 光谱常数 + frames/lensfun 合成一个 LZMA 流 | 22.2 | 12.32 | 9.85 MiB |
| **合计** | 42,014,811 B | **29,448,623 B** | **−12.57 MB (−29.9%)** |

## 二、为什么 LZMA 能省 10 MB

zip 对每个条目单独 deflate，窗口 32 KiB。462 组 `cfg/<stock>/<medium>/config.f32` 每组 74 KB、彼此 99% 相同，deflate 看不见 ⇒ 5.34 MiB。同一个集合用 LZMA 单流：**0.41 MiB**。130 支 profile JSON 同理（4.44 → 约 1.3 MiB）。

两个流，不是一个：
- `assets/pack-core.lz` = resources（除 vulkan/DI）+ frames + lensfun，**10.06 MiB / 161 文件 / 27.81 MiB 原始**
- `assets/pack-fotu.lz` = fotufilm，**2.26 MiB / 2707 文件 / 39.87 MiB 原始**

分开是因为 `core` 要在 `spk_engine_create` 之前就绪（UI 线程），而 `fotu` 本来就在后台线程解。实测两流合计 12.32 MiB，与合成单流（12.37）几乎相同——两棵树没有共享字节，拆开不损失压缩率。

## 三、解码器为什么不用 liblzma

- `/system/lib64/liblzma.so` 是 **7-Zip SDK 的 C 接口**（`LzmaDec_*`），不是 liblzma 的稳定 ABI；结构体大小随 AOSP 版本变化，不能作为运行期依赖。
- Termux 的 `liblzma.so.5` 只有 160 KB，但 LOAD 对齐是 **4 KiB**，Android 15+ 的 16 KiB 页设备拒绝加载。
- 采用 **public-domain LZMA SDK 的 `LzmaDec.c`**（vendored 到 `app/src/main/cpp/lzma/`），编进新库 `libspkpack.so`：**20,184 B**，只依赖 libc/libm/libdl，LOAD 0x4000。

容器（`SPKPACK1`）：索引（path/size/crc32）+ 数据，整体 `xz --format=lzma -9e`。索引在前，截断的包在任何文件创建之前就被拒绝。**自带 CRC32 逐文件校验**。

## 四、验证

| 项 | 结果 |
|---|---|
| SPK 金标（解包后的 resources） | `913ed9890ef57520`，mean 77.03/90.02/86.64 ✓ |
| 契约测试（源码树） | 19 passed / 0 failed |
| 审计 | swallowed 457 < 490，其余 0 |
| 11 个 native 库 | `every DT_NEEDED resolves`，全部 16 KiB LOAD |
| SPIR-V | 67 registered，无 stale/extra |
| 最终包两流解包 | core 161 + fotu 2707 文件**逐字节相同** |
| 真实 app 进程（app_process） | `libspkpack.so` 加载成功；`nativeUnpack rc=0`，**963 ms** 解完 pack-core |

## 五、首启与磁盘

- `core` 解包 **0.96 s**（同一台机器上，旧版逐文件拷 30 MB 约 0.3 s；净增 0.6 s，仍在开屏 3 s 内）。
- `fotu` 解包约 1.4 s，仍在原来的后台线程。
- 装后磁盘：APK 28 MiB + 解包 68 MiB ≈ 96 MiB；旧版 42 + 78 = 120 MiB。**装完反而少约 24 MiB。**
- 升级自 943：首次启动会把旧的 `filesDir/resources`、`filesDir/fotufilm` 删掉（新树在 `filesDir/pack-core`、`pack-fotu`）。

## 六、留了什么在 APK 里（都是有理由的）

- `fonts/` + `i18n/`：开屏与首帧要在解包完成前就画出来。
- `resources/vulkan/`（772 KB）：`check-apk-assets.py` 用它证明 SPIR-V 注册表与管线一致；解包后镜像到 `pack-core/resources/vulkan`（约 40 ms）。
- `resources/stock_catalog.json`、`fotufilm/catalog.txt`：`buildUi` 在解包器能跑之前就要读（40 KB）。
- `licenses/`：GPL/Apache/CC 材料保持普通文件（0.35 MiB）。
- `resources/DI/`：仍然整包丢弃（15 MB 的 .cube，App 没有路径到达）。

## 七、未验证

- **未装包**：真机 Activity 启动、开屏进度、首帧、相册写入未验。
- 升级路径（旧 `filesDir` 目录清理）只有代码推演。
- 低存储设备：解包需要 68 MiB 空闲；失败会抛 `IOException`，`getResourcesDir()` 会让引擎创建失败并弹 E-1005 类错误，**不会**静默。
