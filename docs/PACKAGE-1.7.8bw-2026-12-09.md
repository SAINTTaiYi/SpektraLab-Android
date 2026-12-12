# PACKAGE 1.7.8bw / 1000 — 上传 sheet 的键盘、进度、原图/成片、封面填满

2026-12-09 07:15 · 只改 Java（`Library.java` / `GalleryViews.java`），10 个 `.so` 与 999 逐字节相同。

## 一、四个问题的修法

### 1. 键盘挡住上传表单
**根因**：Android 15+ 强制 edge-to-edge，window 不再为 IME 缩小；`Sheet` 固定贴底、高 88%，键盘一弹，`基底胶卷` 以下和整个 footer 都在键盘后面。

**修法**（`Sheet`）：重写 `onApplyWindowInsets`，API 30+ 读 `WindowInsets.Type.ime().bottom`；
- `panel` 高度改为 `min(capHeight, host − ime)`，`translationY = −ime`（贴底布局上移，footer 正好落在键盘顶）；
- `show()` 后 `requestApplyInsets()`（从聚焦字段打开的 sheet 也能拿到当前 IME）；
- 把当前焦点 `requestChildRectangleOnScreen` 滚进可见区；
- IME 收起时恢复 `capHeight` / `translationY = 0`。

### 2. 上传没有进度条、没有完成提示
**根因**：点提交就 `sheet.close(true)`，只剩一条 toast；两次 HTTP（参数、对比图）在后台，慢和失败长得一样。

**修法**：
- `UploadBar`（新，2 dp）：轨道 + 30% accent 段来回滑动，`stop(true)` 画满整条。
- 提交后 **sheet 不关**，按钮与说明按阶段走：`上传中 · 参数` → `上传中 · 对比图` → `已上传 ✓` + `已公开 · 其他用户可以点赞`，900 ms 后关闭。
- 对比图失败单独说：`已公开 · 对比图稍后补传`（配方已在板上，不谎报整体失败）。
- 参数失败：`创意工坊暂时连不上 · 已存到我的`，按钮变「关闭」，2.4 s 后自动关。
- 进度条由 pub 阶段驱动，**没有百分比**：worker 只回一次，不编字节数。

### 3. 对比图不是原图 vs 成片
**根因**：左右两半都是同一张位图，右半只是 `gradeMatrix`（饱和/对比/曝光）近似；上传的 strip 也是这张近似图。

**修法**：
- `ComparePlate` 右半改为 `sample.picture`（该帧的导出成品）；没有成片的行才回落 ColorMatrix。
- 右半比例与画框不同时用 **centre-cover**（片边/裁切不会被拉伸），左半始终 FIT。
- `compareStrip(left, right, r)`：上传的 strip 也变成 原图 | 成片；`uploadStrip` 先 `load(sample.uri)` 再 `load(sample.picture)`。
- 检验单说明行：有成片时写 `成片 · 本机冲印`，没有才写 `近似预演 · 成片以暗房为准`。
- `load(Uri, Item, px, Ready)` 新重载：一个界面要同时拿「原图」和「成片」两个文件。

### 4. 创意工坊缩略图没有填满框
**根因**：664 把卡片封面改成 `fit`（不裁），竖图在 3:2 条里左右各留一条灰。

**修法**：`PhotoView.setMatte(true)` —— 背景画**同一张照片的 centre-cover 放大版**（alpha 120），前景仍是 `fit` 的完整照片。既填满、又不裁。`RecipeCard` 开启。

## 二、顺带修的一处语义
`RecipeCard` 新增 `preferSample`：
- **我的 / 03 轨道**：本地帧优先（自己的照片）。
- **精选 / 最新 / 热门**：作者上传的对图优先 —— 那里本来就是别人的照片，本地 sample 只是借用。

`openRecipeSheet(r, sample, preferSample)` 用同一个 flag 决定是否 `loadStrip()`。

## 三、验证（离屏真控件）

```
plate print: 772x1029 left=#E6BE29 right=#2E7D32 (want right green)
pv matte   : corner=#E6BF28 centre=#E6BE29
sheet ime0 : cap=2279 h=2279 ty=0
sheet ime900: cap=2279 h=1869 ty=-900     ← 2769-900=1869，正好贴键盘
```

- `plate-print.png`：左半竖图（红/黄/蓝）、右半绿色成片（含 print 自己的黑块，cover 居中），分割线在照片内。
- `pv-matte.png`：3:2 条里 3:4 竖图居中，左右两列是同图放大的黄带，不是灰。
- 上一版的方向回归（`decode exif6/3/8`、三张真机 JPEG、`ratio net`）全部仍 OK。

门禁：`audit.py` 9 条全绿（swallowed 468 < 490）；契约 **19/19**；`check-libs` 11 库闭合；67 SPIR-V；`assets.id` 与 999 相同。

## 四、交付
- `/sdcard/Download/SpektraLab-1.7.8bw-arm64-v8a.apk` = `SpektraLab-dev.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,649,221 B**，SHA-256 `ca36a552d73482409751baa29caa6571ce0327b3aca11012a6d623c4904c7276`
- **1000 / 1.7.8bw**，v2+v3，同证书 `ecb8a401…`（可覆盖 999）
- 包内 `classes.dex` md5 `3adbee409e8b91f38fc434a3370aef9e`（= `app/build/dex/`）
- 包内 `.so` 与 999 逐字节相同：engine `5bb6a509…`、fotu host `4bd1ae93…`、jni `06378d6e…`
- 备份 `~/spk-debug/dev-1000.apk`；上一版 `~/spk-debug/dev-999.apk`

## 五、边界
- **未装真机**：键盘避让、进度条动画、卡片 matte 的观感都要实机点一次。
- IME 路径只对 **API 30+** 生效；Android 11–14 的 `adjustResize` 本来就会缩小窗口，不需要它。
- `sample.picture` 只在该帧**导出过**时存在；没导出过的行仍是近似（说明行已写明）。
- 服务器上已有的旧 strip 不会自动变；重新「上传」同一预设会覆盖 `img`（recipe 行 `INSERT OR IGNORE` 不动）。
