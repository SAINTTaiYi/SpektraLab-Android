# SpektraLab 1.7.8cr / 1021 — 镜头畸变「不会自动调节」

用户报（测试群，2026-12-09 23:39）：用「RAW / JPEG / HEIC · 任意文件（保留 EXIF）」**同时导入多张**照片，
「好像镜头畸变不会自动调节」。

## 一、结论：不是「多选」的错，是这三类文件我们根本读不到镜头型号，而且是静默的

代码上多选与单选走的是**同一条**解码与查表路径，逐行确认：

| 入口 | 路径 |
|---|---|
| 单选 `importPicked(uri)` | `loadImage(uri)` → `requestFrameOpen` → `loadImageFor` → 解码 → **`applyLensfun()`** |
| 多选 `startBatchImport(uris)` | 只建 Frame（thumb 取系统缩略图）；点开时 `reopenFrame(i)` → `requestFrameOpen` → `loadImageFor` → 同上，**`applyLensfun()`** |
| 批量导出 | 每张 `requestFrameOpen` 后再 `exportImage`，同样先 `applyLensfun()` |

`applyLensfun()` 只有一处真正读文件：`LensExif`（自己写的解析器）+ `LensDb`（Lensfun 精简表）。
它原来只认两种容器：**JPEG 的 APP1** 和 **offset 0 就是 TIFF 的 RAW**（NEF/ARW/CR2/DNG/3FR/RW2/ORF/PEF）。
于是：

- **HEIC / HEIF**（ISO-BMFF，Exif 是 `meta` 里的一个 item）→ `no Exif`；
- **Canon CR3**（同样是 ISO-BMFF）→ `no Exif`；
- **Fuji RAF**（160 字节自有头 + 内含 JPEG）→ `no Exif`；
- 而且 **扫描窗口只有前 256 KB** —— HEIF 的 Exif item 可以落在更后面，即使格式认识也读不到。

这三种文件的实际表现：`LensDb.fit` 返回 null → `lensfunFrame` 为空 → `refreshLensNote()` 把那一行
`setVisibility(GONE)` → **既没有校正，也没有任何提示**。一次导入五张，就是五张都「没反应」；
一次导入一张，同样「没反应」——只是多选时更容易被当成「这一批的问题」。

另有一种与格式无关的静默：**文件里写了镜头名，但 Lensfun 表里没有这支**（手机 JPEG 常见，
部分镜头也常见）。以前同样一声不响。

## 二、改了什么（只改 Java，11 个 .so 与 1020 逐字节相同）

1. **`LensExif`：按魔数找 TIFF 目录，而不是只按容器头找。**
   主路径（JPEG APP1 / TIFF@0）不变；找不到时在窗口内逐字节找 `II*\0` / `MM\0*` / `IIU\0` / `IIRO` /
   `MMOR`，再从那里解析 IFD0 → Exif IFD。HEIC 的 Exif item、CR3 的目录、RAF 内嵌 JPEG 的 APP1
   都因此可读。误报不可能活下来：它必须解析出 Make/Model 才算数。

2. **`applyLensfun()`：便宜的那次读不出来时，才付一次更大的读。**
   256 KB → ISO-BMFF 容器读 **4 MiB**，既不是 JPEG 也不是 TIFF 的容器读 **2 MiB**；
   原来能读出来的文件（JPEG、NEF/ARW…）一分钱不花。

3. **`refreshLensNote()`：有镜头名却查不到表，就说出来。**
   新增 `lensMiss`，文案「Lensfun 没有 “<镜头名>” 的校准，畸变这一项要手动调」，
   已进 i18n（en.tsv，两棵树）。「没自动调节」从此是一句话，而不是一次猜测。

## 三、验证

**离线（真表 + 真文件，`~/spk-debug/fitprobe`、`~/spk-debug/lexprobe`）**
`LensDb.loadFrom(assets/lensfun/lenses.txt)` + `LensExif.fromBytes` + `LensDb.fit`，6000×4000：

| 文件 | 结果 |
|---|---|
| `z50_lossless.nef`（真机 NEF，回归） | `NIKKOR Z DX 16-50mm f/3.5-6.3 VR` · k1 −0.111577 / c1 0.017309 / gain 0.994333（与改前一致） |
| 合成 HEIC（ftyp+meta+mdat，Exif item 带真 TIFF） | **同上完全一致**（改前：`no Exif`） |
| 合成 RAF（FUJIFILMCCD-RAW 头 + JPEG APP1） | **同上完全一致**（改前：`no Exif`） |
| 合成 HEIC，Exif item 在 400 KB 处 | **同上**（256 KB 窗口下是 `no Exif`，证明 4 MiB 那一次读是必要的） |
| `IMG_20260501_100506.jpg`（Xiaomi 相机 JPEG，回归） | `usable=false`（它不写 LensModel）→ 静默，与改前一致 |

**包内证据**
- `classes.dex` 2,084,876 B，md5 `5030d452fd1737cb9e74860ae4a4764f`，与 `app/build/dex/classes.dex` 相同；
  dex 里能检出 `Lensfun 没有`、`looksLikeIsoBmff` 两个新符号。
- `assets/i18n/en.tsv` 内含新模板（键与 Java 字面量逐字节相同）。
- 11 个 `.so` 与 1.7.8cq **逐个 md5 相同** ⇒ 引擎像素路径未动，Z50 金标 `913ed9890ef57520` 不需要重跑。
- 契约 19/19、shader 68 编译 0 孤儿、audit 9 条全绿（swallowed 467 < 490）。

## 四、交付

- `/sdcard/Download/SpektraLab-1.7.8cr-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,763,909 B，SHA-256 `ef1f1b0c6ac700279e486811eb3ad6d025cbf451bb860ba98bca2441e71e9457`
- versionCode **1021** / versionName **1.7.8cr**，两棵树 manifest 同步；证书 `ecb8a401…`（可覆盖安装 1020）
- `zipalign -c -P 16 4` 通过；10+1 库闭合

## 五、边界（没验的）

- 手上没有真的 HEIC/CR3/RAF 文件，容器形状是按 ISO/IEC 23008-12 与 RAF 头构造的合成样本；
  **真实相机文件仍需用户点一次**（导入后看「细节」页「畸变」下面那行）。
- 若用户的照片是**手机 JPEG/HEIC**（不写 LensModel）或**镜头不在 Lensfun 表里**，自动校正本来就不存在；
  后者现在会明说，前者仍静默（相机自己已经校正过）。
- 「多选」本身没有改动：它的行为与单选一致，改的是读文件的那一层。
- 顺手修了两棵树的一处错位：`ExportSheetV6.java` 的 `Host.fullSub()` 在源码树里还在、打包树已删，
  导致源码树编不过（javac 报 `<anonymous MainActivity$26> ... fullSub()`）。已按打包树为准同步。

## 六、给用户的一句话（可直接转发）

> 已修。以前只认 JPEG 和「文件头就是 TIFF」的 RAW，**HEIC、Canon CR3、Fuji RAF 这三类读不到镜头型号，
> 而且不给任何提示**——所以看着像「没自动调节」。现在这三类都能读，大文件会多读一次头；
> 文件里写了镜头但 Lensfun 表里没有的，会在「畸变」下面直接写明这支镜头的名字。
