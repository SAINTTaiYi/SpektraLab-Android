# SpektraLab 1.7.8gj（1117）· 长按胶卷分类（改分组 / 删除整卷）+ 分类内长按多选删照片

本地交付，**未发版、未 push、未装真机**；只改 Java / 翻译表，所有原生 `.so` 与 1.7.8gi 逐字节相同。

## 一、长按 02 胶卷分类：改分组 / 删除整卷
- 位置：`Library.SleeveCard`（相册首页 02 按胶卷分类卡片）新增长按 → 底部 `Sheet`「胶卷选项」（无系统默认弹窗样式）：显示卷名、张数、`改分组…`、`删除整卷 · N 张`、`取消`。
- **分组覆盖（不改胶片元数据）**：新增 `ui` prefs `roll_groups_v1`（JSON map），key 稳定标识条目（导出件 `e|<文件名>`，帧 `s|<sid>`，兜底 `u|<uri>`）。`titleFor()` 先读覆盖组名，再回落 `film` / `filmId` / 未标注；`canonicalRollName()` 统一大小写与品牌前缀，所以输入 `portra 400` 会并入 `KODAK PORTRA 400`，`c200` 并入 `FUJIFILM C200`。
- `改分组…` 打开自定义 Sheet：当前卷名 + `EditText` 输入新组名；同一组名即合并到同一卷；保存写覆盖 map、重建 02 分类条并通知已打开的档案库 `dataChanged()`；卷名未变时提示「分组没有变化」。
- `删除整卷…` 走系统确认对话框（标题/说明写明张数与不可恢复）；确认后经 `Library.Host.deleteItems` 删除该卷全部照片。
- `FilmArchive.buildRolls()` 取卷内**任一**带 `filmId` 的成员作为卷身份（原来只看第一张；未标注合并进 Portra 后能正确显示品牌/类型/ISO 与颜色点）。

## 二、单卷档案分类内长按多选删除
- 位置：`FilmArchive.FrameCell`（02 单卷档案 3 列 contact sheet）。
- 普通模式：点一下仍选中单张查看底部信息（原行为）。
- **长按**（带 `LONG_PRESS` 触觉反馈）：进入多选模式，当前照片即被选中；底部切换为选择栏：`已选 N / M` · `取消` · `全选` · `删除 N 张`。
- 选择模式下点任意照片切换选中；长按也切换；取消最后一张选中会自动退出多选；系统返回键与左上返回在选模式下先退出选择，不直接退页。
- `删除 N 张` → 确认对话框（导出件说明「会从相册删除这些导出文件，无法恢复」；帧来源说明「会从照片栏移除这些照片（文件本身不动）」）→ `FilmArchive.Host.deleteItems`。
- 选中态复用原边框/序号底色强调色（截图 `detail-select.png`：04A 边框高亮，底栏 `已选 1 / 4`、`删除 1 张` 显示在 393dp 宽内）。
- 删除进行中/导出中：`MainActivity.deleteLibraryItems` 拒绝并提示，避免与导出/换图竞争。

## 三、删除的数据路径（`MainActivity.deleteLibraryItems`）
- 导出件（`Item.source=="export"`）：
  1. `File.delete()`（本 App 写入 `Pictures/SpektraLab` 的文件；删除成功立即 `MediaScannerConnection.scanFile` 清相册行）；
  2. 失败则按 `DISPLAY_NAME + RELATIVE_PATH='Pictures/SpektraLab/'`（Android 10+）查 MediaStore 行并 `ContentResolver.delete`；
  3. 再失败则按 `DATA` 路径查 `MediaStore.Files` 行删除；行删掉后再 `File.delete()`；
  4. 成功删除后清 `ui/exp_<文件名>`、`exportStamps`、`exportStampsChecked`。
- 帧（无导出时 02 用 `edits` 兜底，`Item.source==""`）：按 `sid` 优先、URI 兜底在 `frames` 定位，按从后往前顺序调用既有 `removeFrame()`（会安全清当前帧/画布/会话/缩略图栏并保存会话）。
- 删除后 `refreshLibrary()` → `Library.setExports/setEdits` → 02 分类条 + 档案库 `dataChanged()`；`Library.deleteItemsNow` 回调里再 `forgetRollGroups` 清覆盖 key 并刷新。并用 `Lang.f` 提示「已删除 N 张照片」或「已删除 N 张，N 张没能删除」。

## 四、i18n
- 两棵树 `tools/i18n/en.tsv` 各 +19 条（胶卷选项 / 改分组… / 删除整卷模板 / 改分组提示 / 已选 m / n / 删除确认等），三处 md5 一致；`build-apk.sh` 会拷进 `assets/i18n/`。
- 新界面中英文均由探针读取成品 APK 内表验证（`Roll options`、`Change group…`、`Selected %d / %d`、`Group changed · %s (%d photos)`、`Delete roll · %d photos`）；英文菜单截图 `roll-actions-en.png` 无中文残留。

## 五、验证
- 探针：`~/spk-debug/rollprobe/RollEditProbe.java`（**成品 `classes.dex` + 探针 class 经 d8 合成单 jar，`app_process` 跑**，结果 `/sdcard/Download/rollprobe.txt`）：**34/34 PASS**
  - Library 分组：初始 未标注=2 / KODAK PORTRA 400=1 → 改分组并入后 =3、未标注消失、title 规范化；重复改同名返回 no-op；
  - 持久化：新实例读同一 prefs 仍是 3 张；forget 后回 2/1，覆盖 map 清空；
  - 删除转发 wrapper：`deleteItemsNow` 收到 2 个条目、回调触发、覆盖 map 自动清除；
  - FilmArchive：长按进入选择（1/4）、点选加/减（2→1）、取消清零、`probeDeleteMarked` 传出 P1/P2 两件且清状态、假宿主更新后剩 2 帧、全选=2、点选减一、长按取消最后一张自动退出；
  - 英文 5 项断言全过。
- 离屏渲染（app_process 真控件 + APK 字体）：`detail-select.png`（单卷选择态）、`roll-actions.png`（中文分类长按菜单）、`roll-actions-en.png`（英文菜单）；均正常出图无溢出。
- `scripts/audit.py`：9 条规则全绿（swallowed **489 < 490**，其余 baseline/0）。
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- 构建门禁（`build-apk.sh` 内）：check-libs **12 libraries** 全解析、67 SPIR-V、16 KiB LOAD、zipalign -P 16、apksigner verify（v1+v2+v3）通过。
- 包内 `classes.dex` 2,428,584 B md5 **`a2e1b602c90ad02bde684c734b5e2b0a`**（= `app/build/dex/classes.dex`）；与 1.7.8gi 相比 APK 只新增/变更 `AndroidManifest.xml`、`META-INF/*`、`assets/i18n/en.tsv`、`classes.dex` 6 项；12 个 `.so` 与 1.7.8gi 逐字节相同（engine `b63ac969…`、host `a431680c…`、libraw `8c67d26c…`）⇒ Z50 金标不用重跑。
- 两树源码 md5 一致：`Library.java 2fc2fa1b5a9f3d9a2a6df5482cf1b57c`、`FilmArchive.java fbdc8286103f7d78f3190c2cf03d68df`、`MainActivity.java 5e41f4c4f1eab3159dab971b0adacedd`、`en.tsv 66c621497431749e22aa644046ed15d2`。

## 六、交付（本地，未发版、未 push、未装真机）
- `/sdcard/Download/SpektraLab-1.7.8gj-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/spk-debug/delta-bases/1.7.8gj.apk`
- **31,915,105 B**
- SHA-256 **`60ec4a98c248031eed9ec2ba857864dee64f4ccf1f2f7aae5bdbbb066ddf562d`**
- versionCode **1117** / versionName **1.7.8gj**（`ApkInfo` 读包确认）；与 1.7.8gi 同证书 `ecb8a401…`（可覆盖安装）。
- 旧 1.7.8gi 版本化副本已从 Download 删除。

## 七、边界与未验
- 未装真机（无 adb）：长按手势与系统滚动冲突、选态触觉反馈、删除确认对话框的真实观感、`EditText` 键盘弹出与 Sheet 高度、File/MediaStore 真实删除权限（ColorOS/HyperOS 上自行导出的文件）、删除后返回相册的列表刷新均需实机点一遍。
- 02 分类长按菜单针对首页 02 卡片；档案馆内部的卷列表/格子未另加长按菜单（需求指向的 02 分类卡片 + 单卷内照片已实现）。
- 改分组仅改显示/归档分组（`ui/roll_groups_v1` 覆盖）；不改 EXIF 里的胶片/相纸，也不改导出文件本身。卸载清数据会丢失覆盖（与 `ui/exp_` 同性质）。求删除整卷、单张/多选删除均为不可恢复操作（均二次确认）。
- 删除帧（`edits` 兜底）路径只经探针假宿主与代码核对；未真实在 Activity 中跑 `removeFrame` 多选删除（`removeFrame` 是既有单张删除函数，本次只加按索引逆序调用）。
- 02 单卷头部 `36 / 36 EXP` 与底栏 `(58 张)` 的既有显示口径差异（`shownExp()` 封顶 36）本次未改。
