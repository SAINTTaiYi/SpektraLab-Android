# 1.7.8an / 965 — 预设：改名、△ 改成点赞、公开页只放上传过的

## 一、四个名字

| 原来 | 现在 | 在哪 |
|---|---|---|
| 配方索引 | **预设** | 首页 03 标题、03 模块的标题、索引页标题、空状态 |
| 套用 | **点赞** | 卡片左下 `△ 点赞`；`N 个赞` |
| 收录 | **收藏** | 卡片右下 `□ 收藏` / `■ 已收藏`，详情页按钮，两个 toast |
| 已收录（tab） | **我的** | 四个 tab 的第四个 |

顺带：`条配方 · 公开索引` → `条预设 · 公开预设`；空状态
`我的里面还没有预设` / `公开预设还没有内容`；`浏览精选索引 ↗` → `浏览公开预设 ↗`；
`套用此预设 ↗` → `应用此预设 ↗`。

## 二、△ 现在只是点赞

原来卡片的 `△` 是一个**双功能**按钮：按下就 `applyRecipe()`（把参数写进当前帧并进暗房），
顺手 `uses+1`。所以那个数字其实是"被应用过几次"，不是赞。

现在：

- `△ 点赞` / `△ N` → `likeRecipe()`：计数 +1，**不**碰画面。
  - 服务器行：乐观 +1 + `POST /recipes/{id}/use`（服务器回真实数，写回缓存）
  - 本机行：`Recipe.addUse()`
- `应用此预设 ↗`（详情页）→ `applyRecipe()`：只写参数，**不**计数

`applyRecipe` 的字节码只剩 `toast` + `onApplyRecipe`，没有 `RecipeNet.use` / `Recipe.addUse`；
`likeRecipe` 里有这三个。这就是这次的验收判据。

## 三、公开页只放上传过的

`FullIndex.rowsFor()`：

```java
if ("saved".equals(tab)) { if (r.mine || r.saved) out.add(r); }   // 我的
else if (r.src == Recipe.SRC_PUBLIC) out.add(r);                  // 精选/最新/热门
```

**随包的 5 条（R-001…R-005）不再出现在公开页。** 它们不是任何人的上传，
放在"精选"里就是一个假条目 —— 截图里那 12 条有 5 条是它们。

后果要说清楚：首次启动、或者断网且没有缓存时，公开页是**空的**（不再有兜底内容），
空状态写「公开预设还没有内容」。要让它有内容，只能等 `GET /recipes` 拉回来。

投递那条路本来就是对的两条分支（`Recipe.file()` 总是写本机，`share[0]` 为 true 才
`RecipeNet.upload()`）：选「仅本机」的预设只在「我的」里，选「公开」的才进公开页，
并且因为 `mine:<id>` 也留在「我的」。

## 四、验证

- 字节码：`rowsFor` = `getfield src; iconst_1; if_icmpne`（只有 1 = SRC_PUBLIC 通过）；
  `likeRecipe` 三个调用齐全；`applyRecipe` 一个都没有。
- 契约 19/19；audit 9 条全绿，swallowed 466 < 490。
- 包内 `classes.dex` `5fecf9f80e91efb84408fe8ee873d196` == `app/build/dex/`；
  10 个 `.so` 与 964 逐字节相同（只改 Java）。
- 上一版（964）的色卡回落已经在真机截图上看到：KLEIN BLUE HOUR 的封面现在是四段蓝。

## 五、交付

- `/sdcard/Download/SpektraLab-1.7.8an-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **29,875,077 B**，SHA-256 `3ec056ee9794d19ecebf225b73433ef188373226f1cfde86f13e3cf2e5a1f56e`
- 965 / 1.7.8an

## 六、没动的

- 「+ 投递」「投递配方」「ARCHIVE SUBMISSION · 配方投递」保留原词（你要的话一起改成「上传」）。
- 「归档一条配方」保留（投递表单的标题）。
- 首页 03 的卡片和索引页共用 `RecipeCard`，所以两处的 △ 都是点赞。
- 点赞不防重：连点就连续 +1。要"一人一赞"得再加一个已点赞集合，这次没做。
