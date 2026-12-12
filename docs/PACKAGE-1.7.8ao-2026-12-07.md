# 1.7.8ao / 966 — 投递改成上传；一人一赞

## 一、投递 → 上传

| 位置 | 现在 |
|---|---|
| 首页 03 模块右上 | `上传 ↗` |
| 索引页右上 | `+ 上传` |
| 相框检验单的副按钮 | `上传预设` |
| 上传单的表头 | `ARCHIVE SUBMISSION · 上传预设` |
| 上传单的大标题 | `上传一条预设` |
| 公开开关 | `上传到公开预设` |
| 提交按钮 | `上传 ↗` / `存到我的 ↗`（跟着开关变） |

**提交按钮会说自己要做什么**：开关是「公开」时是「上传 ↗」，切成「仅本机」就变成
「存到我的 ↗」。按一个写着"上传"的按钮却只存到本地，是这个界面最容易撒的谎。

toast 也顺过来：`已存到我的 · 缺少胶卷信息，未上传` / `已存到我的 · …` /
`已存到我的 · 正在上传到公开预设` / `已存到我的 · 公开预设暂时连不上`。

## 二、一人一赞

`Recipe.markLiked(Context, Recipe)`：

```java
if (p.getBoolean("liked:" + r.id, false)) { r.liked = true; return false; }
p.edit().putBoolean("liked:" + r.id, true).apply();
r.liked = true;
return true;
```

`likeRecipe()` 先问它，false 就 `toast("已经赞过 · " + r.title)` 并 return —— **计数不动，
也不发请求**。首次点赞才 `uses+1`，服务器行才 `POST /recipes/{id}/use`。

界面上能看出来：未赞是空心 `△`（`A.text2`），赞过是实心 `▲`（`A.accent`）。
卡片和详情页的计数行同一套符号。

`Recipe.shelf()` 每次读 `liked:<id>`，所以状态跨会话、跨重建都在。

### 诚实边界

没有账号系统，"一人"只能是"一次安装"：这个标记在 `SharedPreferences("recipes")` 里，
**清应用数据或重装就清零**。服务器端仍是纯计数 —— 要真正做到服务端一人一票就得
上传设备标识，而这是这个功能承诺不做的事（`公开只会送出配方参数与作者代号`）。

所以现在的保证是：**在这一台设备的这一次安装里，同一条预设只能贡献一次计数。**

## 三、验证

- `javap -p -c`：
  - `likeRecipe`：`markLiked` → `ifne`（false 才走 toast+return）→ `getfield remote` →
    `RecipeNet.use`（true）/ `Recipe.addUse`（false）
  - `markLiked`：`getBoolean` → 已赞 `iconst_0; ireturn`；否则 `putBoolean; iconst_1; ireturn`
- 契约 19/19；audit 9 条全绿，swallowed 466 < 490
- 包内 `classes.dex` `7d9daca2e2dda68e8cc56bd50696eb78` == `app/build/dex/`
- 10 个 `.so` 与 965 逐字节相同（只改 Java）
- `投递` / `索引` 两个词在 `Library.java` 里已经一次都不剩

## 四、交付

- `/sdcard/Download/SpektraLab-1.7.8ao-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **29,875,077 B**，SHA-256 `12a26d52013effd3025a2c49c291dbde294899b51bda5c30816aef29dfcc8974`
- 966 / 1.7.8ao

## 五、边界

- 未装真机。赞过的实心 `▲` 只在重建卡片后从 `shelf()` 读回；当次点击是就地 `setText`，
  两条路都用同一个 `r.liked`。
- 上传到服务器后，别的设备看到的 `uses` 包含这一次；那台设备自己还能再赞一次 ——
  这是"一次安装一票"的必然结果，不是 bug。
