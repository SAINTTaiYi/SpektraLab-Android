# 1.7.8fl / 1093 — 渲染交棒给 UI 的那一段不再能带走进程

现场：**SL-261213-18A3**，`Adreno (TM) 840`，`build=…(Dec 11 2026 05:10:30)`，
`exit: reason=4 (Java crash) status=0 pss=0 rss=671469KB desc=crash`，**没有 Java 栈**。
（D1 里查不到这个 ref —— 报告还没上传；同 build 的另一条 `SL-261213-5329` 标的是
`version=1.7.8ep (1071)`，所以这不是 1092 的包：1092 的引擎是 Dec 13 编的。）

## 1. trail 说明了什么

```
545107s Thread-64 render:alloc 840x630 … render:preview
545107s main       render:ui
545108s main       render:begin
545108s Thread-65 render:lock … render:preview
545109s … Thread-66 … Thread-67 … Thread-68 
```

- **每帧一个新线程**（64→68），**每帧约 1 秒**，尺寸恒为 840×630 ⇒ 连续重渲（拖参数 / 切胶片），
  不是死循环，也不是尺寸抖动。
- 每一帧都走完 `render:preview`；**最后一帧没有 `render:ui`** ⇒ 断点在
  「渲染线程交棒给主线程」这一段。
- `rss 671 MB` 对 840×630 的预览偏高；`pss=0` 是 ROM 没填。
- `CrashTrail.mark` 有 100 ms 节流 ⇒ 最后那条 `render:ui` 本身也可能被吞掉，
  所以只能确定「崩在 preview 之后、下一帧 begin 之前」，不能断言就在 UI 里。
  **这就是为什么修法第一步是让它下次一定会说话。**

## 2. 改了什么

1. **`render:ui` 的整个 Runnable 包进 try/catch。** 它原来没有任何保护，而它一次要碰
   11 个 view、两个缩略图缓存、histogram、`blackBands`、`pictureCheck`。
   一个 recycled bitmap 或一次 OOM 在这里抛出，就是主线程死亡 + 无栈。
   catch 里：复位 `rendering`/`pendingRender`、收起忙碌板、写
   **`render:ui threw <Class: message> <- cause`** 到 sink 与 trail。
   （catch 内不再套空 catch —— 审计会数 swallowed，而且真空 catch 会把下一个 bug 一起藏掉。）
2. **`render:ui` 的 breadcrumb 改用 `markNow`**（同步落盘，不吃 100 ms 节流）。
3. **`blackBands` 加守卫**：`null` / `isRecycled()` / 宽高 ≤ 0 直接返回 `{0,0}`，
   不再在 UI 线程上拿一张读不了的位图去逐行 `getPixels`。

## 3. 验证

- `audit.py`：9 条全绿，swallowed **489 < 490**。
- `contract-tests`：**19 passed, 0 failed**。
- **`assets/pack-core.lz` 与 `lib/arm64-v8a/libspektrafilm_engine.so` 与 1092 逐字节相同**，
  只有 `classes.dex` 变（2,357,612 → 2,358,008）。
  ⇒ **1092 → 1093 的补丁只有 dex**：单独做是 **76,180 B**，整包补丁约 0.1 MB。
  （这正是上一个话题的结论：只改 Java，补丁就小；这一版顺手把它证明了。）

## 4. 包

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8fl-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 31,001,697 B |
| SHA-256 | `4d770db459762c0a70fc8d11f469199f070e9633ea2f65e06c9af5edcf965ac5` |
| versionCode / Name | **1093 / 1.7.8fl**（`getPackageArchiveInfo` 实测） |
| classes.dex | 2,358,008 B |
| engine / pack-core | 与 1092 相同（`8b3a5744…` / `390dafc420f896ec`） |

**未发版、未 push。**

## 5. 判据

- 装 1093 后再出现：日志里会有 `render:ui threw …` 与 trail 的
  `render:ui threw <异常>`，直接指着抛点；
- 若它仍以 `reason=4` 无栈退出 ⇒ 说明崩在 `renderSync` 之外的地方，
  下一步从 `rss 671 MB` 查内存（每帧 840×630 的 Bitmap + 4 B/px 的 `pixels` + 池块）。
