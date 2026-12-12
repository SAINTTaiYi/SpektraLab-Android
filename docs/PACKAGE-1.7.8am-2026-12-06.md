# 1.7.8am / 964 — 03 配方索引：本机与公开分成两架

## 一、诉求

> 本机和服务器里用户上传的预设应该分开，精选、最新、热门这些应该都是服务器里的预设。

截图里那一行写着「8 条配方 · 本机 + 公开」，下面确实混着三种来源：
随包的 R-002/R-004/R-005、公开索引的、以及自己投递的，
而「精选」的过滤条件是 `r.featured || r.mine` —— 本机的那条凭着 `mine` 混进了公开页。

## 二、改了什么

### 1. `Recipe` 记住自己的来处

```java
static final int SRC_LOCAL   = 0;   // 这台手机上投递的
static final int SRC_PUBLIC  = 1;   // 公开索引（服务器）
static final int SRC_BUNDLED = 2;   // APK 里的 assets/recipes/index.json
int src = SRC_PUBLIC;
```

`shelf()` 里三处赋值。随包那份是离线时唯一读得到的内容，所以它站在公开这一侧。

### 2. 四个 tab 的归属

`FullIndex.rowsFor(tab)`：

| tab | 取什么 |
|---|---|
| 精选 / 最新 / 热门 | `src != SRC_LOCAL`（服务器 + 随包） |
| 已收录 | `mine || saved`（本机投递的 + 从索引收下的） |

一条配方只会出现在它该在的那一侧。唯一的两边都有是**自己投递并公开**的那条：
它 id 相同、服务器已有，`Recipe.file()` 写下的 `mine:<id>` 让它也留在「已收录」里 ——
那是「我发出去的」和「我留着的」，不是同一件事。

「精选」不再需要 `featured` 判断：随包与服务器行都是 `featured=true`，
它现在的含义就是「公开索引的全部」。

### 3. 那一行字

| 情况 | 文案 |
|---|---|
| 精选 / 最新 / 热门，有服务器行 | `8 条配方 · 公开索引` |
| 三个 tab 里只有随包（首次启动、离线） | `5 条配方 · 随包` |
| 已收录 | `3 条配方 · 本机` |

不再有「本机 + 公开」。

### 4. 品牌 chip 跟着 tab 走

原来 `buildChips()` 数的是整张 `shelf`，于是「已收录」页可能列着
一个本 tab 一条都没有的品牌，点下去是空白。现在 chip 只从当前 tab 的行里生成，
并且**当前选中的品牌不在这个 tab 时回到「全部」**。

### 5. 空状态说自己那一侧

`emptyTitle`：公开页空 → 「公开索引还没有内容」；已收录空 → 「本机还没有配方」。

### 6. 同一张截图里的 `ERR`

第 4 张卡（KLEIN BLUE HOUR，随包 R-002）封面写着一个 `ERR`。
配方卡的封面是从照片栏借来的一张样片（`edits.get(j % edits.size())`），
那张样片打不开时 `PhotoView` 就画 `ERR`。

`PhotoView.setFallbackNumbers(int[])`：给了色卡就画四段颜色，没给才画 `ERR`
（相册和画布的 PhotoView 不受影响）。配方的身份本来就是它的色卡
（胶片 / 相纸 / 高光 / 阴影），一块颜色读作设计，`ERR` 读作 bug。

## 三、验证

**字节码**（`javap -p -c 'app.spektralab.Library$FullIndex'`，`rowsFor`）：

```
41: ldc "saved" ; 45: equals(tab) ; 48: ifeq 79
51: getfield Recipe.mine ; 56: ifne 67
59: getfield Recipe.saved ; 64: ifeq 96      → 已收录 = mine || saved
79: getfield Recipe.src ; 84: ifeq 96        → 其它 tab = src != SRC_LOCAL
```

**色卡回落逐像素**：`app_process` 离屏画三个 `PhotoView`（150dp×120dp @3.253），
`/sdcard/Download/fallback-{light,dark}.png`：

| 卡 | 采样（卡宽 488，取 1/8、3/8、5/8、7/8） |
|---|---|
| 有 fallback，失败 | `#8A6756 #566451 #6D7E96 #C5A992` — 与 `Recipe.swatches` 默认值逐字节相同 |
| 无 fallback，失败 | `#E8E8E3` ×4（浅）/ `#1E1E22` ×4（深）+ ERR —— 旧行为，留给非配方卡 |
| 正常位图 | 渐变，照常 |

**门禁**：契约 19/19；audit 9 条全绿，swallowed 466 < 490。

## 四、交付

- `/sdcard/Download/SpektraLab-1.7.8am-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **29,875,077 B**，SHA-256 `3424a8f2d7d4cc52a62e5f9c00ff291ae0b35a289dcddd1d99a5a0a04a31243d`
- 964 / 1.7.8am；包内 `classes.dex` `80ca937bb6108126be3ecd17f92aa987` == `app/build/dex/`
- 10 个 `.so` 与 963 **逐字节相同**（只改 Java）

改的文件：`Recipe.java`（+22 行）、`Library.java`（`rowsFor` / `refill` / `buildChips` /
`buildEmpty` / `RecipeCard`）、`GalleryViews.java`（`PhotoView` 的 fallback）。

## 五、边界

- 未装真机。「已收录」这个标签没改（它现在就是本机那一侧）；要叫「本机」只改
  `new TabBar(c, A, new String[]{…})` 里那一个字。
- 首页 03 模块的入口卡片仍显示全量条数（它是个索引入口，不是某一架）。
- 公开页在**首次启动且离线**时只会有随包那 5 条，副标题写「随包」——
  这是诚实的最小集合，不是空页。
