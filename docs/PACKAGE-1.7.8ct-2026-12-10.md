# SpektraLab 1.7.8ct / 1023 — 系统返回手势：设置页退到桌面（+ 全量审计）

用户报：**设置页用系统手势返回会直接退回桌面**；并问「软件里还有其它地方用不了系统返回手势吗」。

## 一、根因（一行顺序）

`backOneLevel()` 的判定顺序是「相册 → … → 设置 → …」，而**设置是叠在相册上面的一整页**：

```java
if (libraryShown) return library != null && library.back();   // ← 先问相册
...
if (settingsOpen) { ... }                                      // ← 永远轮不到
```

从相册点「设置」时 `libraryShown` 仍是 `true`（`showSettings` 不该、也不会去隐藏相册 —— 它要把鉴底留在下面）。返回时先问相册：相册自己的四个浮层（配方检验单 / 观片台 / 全览 / 照片墙）都没开 ⇒ `library.back()` 返回 `false` ⇒ `backOneLevel()` 返回 `false` ⇒ `activity.finish()` ⇒ **桌面**，设置页还留在后景。

从编辑器 ☰ 进设置时 `libraryShown == false`，所以同一个设置页、同一个手势，在编辑器里是好的 —— 这正是「只有相册进设置才退桌面」的原因。

**修法**：把整条链改成「屏幕最上面的一层在前」：

```
开屏 → 设置（浮层 → 子页 → 整页）→ 相册（四个浮层）→ 编辑器各层 → 编辑器本身 → 相册
```

## 二、顺手修的两处（同一类问题）

1. **批量导出中，返回手势什么都不做。** 进度页是 Dialog，导出期间 `setLocked(true)` → `setCancelable(false)`，back 在 dialog 自己的窗口就被吃掉，根本到不了 Activity —— 所以 `onBackPressed()` 里那句 `if (batchExportRunning) stopBatchExport();` 在 35+ 上是**死代码**。现在：批量导出时进度页保持 cancelable，**返回 = 停止队列**（与「停止」按钮同义，`stopBatchExport()`），单张导出仍然锁死（正在写文件，半个 JPEG 不如慢一点）。
2. **观片台里放大镜开着时，back 一次关两层。** `LightTableV11.backLoupe()`：镜在 → 先关镜；镜不在 → 再关台。

## 三、全量审计（每层一个字：谁处理返回）

| 层 | 状态 | 返回 |
|---|---|---|
| 开屏 Splash | `bootSplash` | 中止开屏，留在 app ✓ |
| **设置页整页** | `settingsOpen` | **关设置回相册** ✓（本次修） |
| 设置页的浮层（HDR / 反馈 / 语言） | `SettingsV3.openOverlay` | 先关浮层 ✓ |
| 设置页的子页（外观 / 诊断 / 许可） | `openSub` | 先退子页 ✓ |
| 相册：配方检验单 | `Library.Sheet` | 关单 ✓ |
| 相册：观片台 | `Library.table` | **先关放大镜，再关台** ✓（本次修） |
| 相册：全览（接触印样） | `FullIndex` | 关 ✓ |
| 相册：照片墙 | `PhotoWall` | 关 ✓ |
| 相册本身（首页） | `libraryShown` 且无浮层 | 交给系统（退出 app）✓ 正确 |
| 胶片网格展开 | `shelfExpanded` | 收 ✓ |
| 观片曲线工具 | `curveStage` | 关 ✓ |
| 中性灰取样 | `neutralSample` | 取消取样 ✓ |
| 检查窗口（排队中） | `inspectWork` | 取消 + 提示 ✓ |
| 负片台 | `negMode` | 离开 ✓ |
| 片边 / 印刷边框二级页 | `edgePageIndex` | 回上一级 ✓ |
| 构图子页 | `composeSubPage` | 回第 0 页 ✓ |
| 编辑器（无子页） | — | 回相册 ✓ |
| 所有弹窗（动作表 / 选择 / 文本 / 检查） | `Dialog` | 平台自己 dismiss ✓ |
| 导出弹窗（选择页） | `exportPanel` | 平台 dismiss ✓ |
| **导出进行中 · 单张** | `setLocked(true)` | **故意吞掉**（文件正在写） |
| **导出进行中 · 批量** | 同上 | **现在会停队列** ✓（本次修） |
| 批量导入 / 解码进行中 | 无分支 | 交给系统（退出 app） |
| 相册↔编辑器共享元素转场（320 ms） | `sharedOpening` | 无分支（窗口太短，放过） |

结论：除了设置页那一处**真错**，其余只有两处**行为不完整**（批量导出、观片台放大镜），都已修；再往下就没有「该在 app 内关一层、却退到桌面」的地方了。剩下的两个「吞掉」是**故意的**：单张导出在写文件，批量导入在解码。

## 四、验证

- **字节码级证明**（不是看代码猜）：`javap -p -c` 对**包内 dex 编译出的类**：
  - `backOneLevel` 的调用顺序 = `Splash.abort` → `settingsOpen` → `SettingsV3.handleBack` / `closeSettings` → `libraryShown` → `Library.back` → … → `showLibrary`；
  - `setLocked` 先读 `batchExportRunning` / `batchRun` 再 `setCancelable`；
  - `Library.back` 顺序 = `Sheet` → `LightTableV11.isOpen` → **`backLoupe`** → `close` → `FullIndex` → `PhotoWall`。
- 包内 `classes.dex` 2,085,284 B md5 **`5ec0b7e6144a061066d27ccc31d4cc68`** = 构建目录。
- audit 全绿、契约 19/19；11 个 `.so` 与 1.7.8cs 逐字节相同（本次只动 Java）。

## 五、交付

- `/sdcard/Download/SpektraLab-1.7.8ct-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,768,005 B**，SHA-256 `e529041d32e2728bcae3c6d5eae23f307375555a3e83242157f8a84e6e1d9302`
- versionCode **1023** / versionName **1.7.8ct**，两棵树 manifest 同步；证书 `ecb8a401…`（可覆盖 1022）

## 六、边界

- 未装真机：手势要实机点一遍（相册→设置→返回、相册→设置→外观→返回×2、观片台→放大镜→返回、批量导出中返回）。
- `onBackPressed()` 保留给 API < 35；35+ 走 `OnBackInvokedCallback`（`BackApi33`，targetSdk 36 默认启用）。
- 「批量导入/解码中返回直接退出」没有改：那一段本来就不接手势，改成拦截反而会让用户觉得卡住。
