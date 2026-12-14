# 1.7.8fq / 1098 — 导入副本不再永久占着存储（「这个 APP 有 7G 这么大吗」）

## 一、先分清两个「内存」
- **运行内存（RAM）**：有上限，不是 7 G 的来源。引擎池空闲上限 `idle_budget = clamp(heap/4, 768 MiB, 1.5 GiB)`，
  Java 只留原图 + 成片两张位图（各 4 B/px），RAW 解码缓存 24 MP ≈ 288 MB，fotufilm 页池 768 MiB。
- **存储**：这里确实有一份**从来没回收过**的东西 —— **每个导入文件的私有整份副本**。

## 二、根因（代码可证）
`SourceFiles.cached()` 把原文件整份复制到 `files/import/by-uri-v1/<sha256(uri)>/<文件名>`
（防 ColorOS 收回 picker 权限）；另一条路 `privateCopy()` 写 `files/import/<毫秒>_<文件名>`。
而 **`removeFrame()` 只从数组里删帧，两份副本都不删**。删照片、删原文件、清空照片栏，它都留在私有目录里，
界面上也看不到。这台机器上的旁证：`/sdcard/Pictures/SpektraLab` 有 125 个成品、1.6 GB，
相册报 `album: listed 125` —— 125 张底片各还有一份私有副本，量级正好是「数据」那 7 G。

## 三、改法（1 + 2，按批准的方案）
新增 **`app/src/main/java/app/spektralab/ImportCache.java`**（约 250 行）：

**1. 孤儿副本直接删**
- `removeFrame()` 末尾 `sweepImportCache("frame removed")`；
- 会话恢复之后 4 s 再扫一次（`postDelayed`，那时 `frames` 已经是最终集合、正在恢复的帧也 touch 过自己的副本）；
- 判据只有一条：**没有任何帧指向它**。`by-uri-v1/<digest>` 按 `sha256(frame.uri)` 对，
  复印件（`file://` 指向副本本身）与 live 片段按绝对路径对；
- **10 分钟在飞宽限**：比这新的副本可能正在写，不当垃圾。

**2. 预算 + LRU + 设置页**
- `touch()`：帧打开副本时刷新 mtime（`getFilePathFromUri` 里），LRU 才有意义；
- `BUDGET_BYTES = 2 GiB`：**只对没人指向的副本生效**；仍是帧在用的那些一分不动
  （动了它们就是 1.7.8 修掉的「照片已不可访问」）；
- 设置 → 工作区新增一行 **「导入缓存」**：值 = `1.2 GB · 137 份`，副标 = `1.9 GB 已经没人用了`；
- 点开一个 sheet：**清理未使用的副本**（安全）/ **清理全部导入副本**（副标写明「照片栏里的照片之后要原文件才能重新打开」）。
  「全部」也会**保留当前画布那一帧的副本**，正在看的照片不会受影响；
- 清理后 toast：`已清理 1.9 GB · 现在占用 4.9 GB`。

## 四、验证
**JVM 测试**（`~/spk-debug/ictest`，纯 `java.io`，不装包）：16/16 全过
```
measure 16600 B / 7 份 / 孤儿 4 份 11900 B      ← 行上那个「没人用了」的数字
sweep 释放 7900 B；孤儿 by-uri 目录 / 复印件 / live 片段都删掉
在用副本（by-uri、复印件、live）全部保留；10 分钟内的在飞副本保留
强制清理释放 4000 B（在飞副本也删）；在用副本仍保留
budget=1 时一个在用的都不删（预算不碰 keep）；根目录不存在时静默返回
ALL OK
```
门禁：audit **489 < 490**（新增的 catch 都不叫 `ignored`，也没有空吞）、contract **19/19**、
`check-libs` 12 库（.so 未动）、v1+v2+v3、16 KiB 对齐。

## 五、交付
- `/sdcard/Download/SpektraLab-1.7.8fq-arm64-v8a.apk` = `SpektraLab-dev.apk`，
  **31,317,089 B**，SHA-256 `bfaafbe7a694333e400068faa1c93b055c1bef1a0e0b93227e159a8b423d9514`，**1098 / 1.7.8fq**；
- `classes.dex` 2,373,740 B `f4a750dbdc26244ea27cdc5a4e4977c8`（+10 KB，新类 + 行 + sheet）；
  **12 个 `.so` 与 1096/1097 逐字节相同**（`libraw.so` `8c67d26c…`、engine `57c5d61c…`）⇒ Z50 金标不用重跑；
- i18n：`tools/i18n/en.tsv` +11 条（两棵树同一 md5 `03ac5b74…`，包内 `assets/i18n/en.tsv` 已含 `Import cache`）。

## 六、边界（没做，也不会偷偷做）
- **帧还在用的副本一台都不删**（预算对它们无效）—— 它们就是「换台机器/相册收回权限之后还能打开」的保险。
  用户想腾这部分，只有删帧或点「清理全部」。
- 「清理全部」之后，那些帧重开需要原文件还在、并且相册权限还在；否则走既有的「照片已不可访问 → 重选」。
- 未装真机：行/文案/两个清理动作的实际效果要在真机上点一次（删一张照片 → 设置里那行应该变小）。
- `import/live/*.mp4` 与复印件一起纳入同一套判据，但**没有再压 live 片段本身的大小**。
