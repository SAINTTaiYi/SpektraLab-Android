# SpektraLab 1.7.8br / 995 — 配方检验单对比板：动态比例 / 零裁切 / 绑框

**日期** 2026-12-09 · **版本** 995 / 1.7.8br · **证书** `ecb8a401…`（可覆盖 990–994）

## 一、交付

| | |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8br-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/spk-debug/dev-995.apk` |
| 大小 | 30,645,125 B |
| SHA-256 | `eef9529e8b09b3add3d6ba2247cc288dc8b519ec9892a29d7399fd61fa1ab728` |
| dex | 1,936,656 B md5 `2ea50fedb6296ad4ad412768b1b345c9` |
| 库 | 11 个 `.so` 与 994 **逐字节相同**（`diff -r` 通过） |
| 门禁 | audit swallowed 468 < 490；contract 19/19；zipalign `-c -P 16 4` ok |

## 二、改了什么（`Library.java`）

### 1. `ComparePlate.onMeasure` — 第一帧就按真实比例定型

- 比例来源优先级：作者原始对图（`stripBefore/stripAfter`，已解码、EXIF 已应用）→ `Item.ratioW/ratioH`（构图用的显示比例）→ `Item.width/height` → 1.5。
- 构造时就把 `ratio` 定下来；`bitmap` 迟到后 `requestLayout()` 只做校正。**开弹窗第一帧不再按 236 dp 的旧盒测量。**
- 高度：`maxH = min(screenHeight × 0.38, 340 dp)`。
  - 横图：`photoW = 满宽`，`photoH = W / r`；
  - 竖图：`photoH = maxH`，`photoW = maxH × r`，**水平居中**；
  - 超宽全景（`photoH < 120 dp`）：`photoW = 满宽`、**真实 photoH 不变形**，View 高度抬到 **120 dp** 保证触摸热区，画面**垂直居中**。

### 2. `imageRect` — 所有装饰绑到照片框

- `computeImageRect(w,h)` 是唯一几何来源；`onMeasure`、`onDraw`、`onTouchEvent` 共用。
- 双图 `drawBitmap(src, null, imageRect, …)`：**1:1 映射，零裁切**。
- 白色分割线：`x = imageRect.left + imageRect.width() × split`，**高度 = `imageRect.height()`**（原先是整块 View，竖图会画到留白里）。
- `◁ ▷` 滑块圆心 = `imageRect.centerY()`。
- `ORIGINAL` / `RECIPE` 角标：`imageRect.left + 9 dp` / `imageRect.right − 9 dp`，`imageRect.top + 8 dp`（原先锚 View 边缘，竖图会浮在两侧留白上）。
- 两侧留白填 `A.surface`（弹窗底色），只有 `imageRect` 内是占位灰/照片。

### 3. 拖拽 — 0 % / 100 % 可达

- 命中：分割线 ±26 dp，**外加照片左右边缘外侧各 16 dp**（窄竖图上也能起手拖到两端）。
- `split = clamp((x − imageRect.left) / imageRect.width(), 0, 1)`，**允许真正到 0 和 1**（原先钳 0.04–0.96）。

### 4. `Sheet` 高度上限 92 % → 88 %

`full = round(host × 0.88)`；面板仍 `min(want, full)`，footer 固定吸底，中间 `content` 在 `columnOf(content)` 里滚动。小屏放不下时只滚内容区。

## 三、离屏验收（`Library.probeCompare`，353 dp 宽 @3.25 = 1147 px）

| 图 | View 高 | 照片 x | 照片 y | 判据 |
|---|---|---|---|---|
| 横 3:2 | 765 px = 235 dp | 0–1146（满宽） | 0–764 | `1147/1.5` 精确 |
| 竖 3:4 | 1053 px = **324 dp** | **178–968**（宽 791，居中） | 0–1052 | `min(0.38×852, 340)` = 324 dp |
| 全景 3.56:1 | **390 px = 120 dp** | 0–1146 | **34–355**（高 322，居中） | 热区下限生效，画面不变形 |
| 无 bitmap（首帧） | 1053 px | 178–968 | 0–1052 | 仅凭元数据比例定尺寸 |

角标锚定（行 46 扫描）：
- 竖图 `ORIGINAL` 黑块 **x = 208 …408**（照片左沿 178 + 9 dp）、`RECIPE` 蓝块 **x = 783 …938**（照片右沿 968 − 9 dp）；
- 横图 `ORIGINAL` x = 29…230、`RECIPE` x = 962…1117（满宽照片的 9 dp 内缩）；
- 竖图与无图首帧的矩形完全一致 ⇒ **没有「先 236 dp 再跳」的闪烁**。

样张：`/sdcard/Download/ltv11shots/compare-{land,port,pano,first}.png`。

## 四、边界

- **未装真机**：手势容错（±26 dp / 外侧 16 dp）、88 % 弹窗在 640 dp 小屏上的滚动、深色主题、作者原图对图（`RecipeNet.halves`）都需实机点验。
- `displayRatio()` 对 `Item.width/height` 只在没有任何显示比例时兜底；若来源是未旋转的 MediaStore 尺寸，单张竖图在 bitmap 到达前可能先按横向量一帧（`ratioW/ratioH` 存在时不会发生）。
- `NO SAMPLE` 文案上移到 `imageRect.top + 16 %`，避免被滑块压住。
