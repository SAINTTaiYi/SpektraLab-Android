# SpektraLab 1.7.8bs / 996 — 配方检验单用「这张卡自己的照片」

**日期** 2026-12-09 · **版本** 996 / 1.7.8bs · **证书** `ecb8a401…`（可覆盖 990–995）

## 一、交付

| | |
|---|---|
| APK | `/sdcard/Download/SpektraLab-1.7.8bs-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/spk-debug/dev-996.apk` |
| 大小 | 30,645,125 B |
| SHA-256 | `06f13e4fa0e64b52b917b779c5cb7ea0c248bf6d7a90edcdb66fd0a9b7d2a782` |
| dex | 1,936,036 B md5 `6d5453be671d3694205c6c0db2786c82` |
| 库 | 11 个 `.so` 与 994 **逐字节相同**（`diff -r` 通过） |
| 门禁 | audit swallowed 468 < 490；contract 19/19；zipalign `-c -P 16 4` ok |

## 二、症状与根因

**症状**：创意工坊「我的」里四张预设（R-014、R-013、R-002、R-004），点开任意一张，检验单里都是同一张照片；卡片封面明明各不相同。

**根因**：`openRecipeSheet(Recipe)` 的第一行取样是

```java
final Item sample = currentHero() != null ? currentHero() : heroSample(0);
```

`currentHero()` 是**相册 01 的主图** —— 与点的是哪张预设无关。四张卡点开都拿同一帧，所以对比板永远是同一张。卡片封面用的是**卡片自己的 sample**（`heroSample(i)` / `edits.get(j % edits.size())`），两边不是同一个来源。

## 三、修法（`Library.java`）

- `openRecipeSheet(Recipe r, Item cardSample)`：先认卡片自己的 `cardSample`，只在卡片没有 sample 时回落 `currentHero()` / `heroSample(0)`。
- `RecipeCard` 新增 `private final Item sample`，构造时存下；卡内 `setOnClickListener` 改为 `openRecipeSheet(r, sample)`。
- 删掉两处「构造完再从外面覆盖点击」的 `card.setOnClickListener(v -> openRecipeSheet(r))`（03 轨道与「我的」页）——它们把带 sample 的卡内点击覆盖成了不带 sample 的旧签名。
- 32 dp 以下的 `RecipeCard` probe（`sample = null`）仍然安全：sheet 回落到 `currentHero()`。

## 四、验证

- `javap` 字节码：
  - `Library.openRecipeSheet(Recipe, Library$Item)` 存在（唯一签名）；
  - `Library$RecipeCard.lambda$new$0(Recipe, Item, View)` 第 6 条指令即 `invokevirtual Library.openRecipeSheet:(Recipe, Item)V`；
  - 全树 `openRecipeSheet` 只剩这一处调用。
- 「我的」页卡片的 sample 是 `edits.get(j % edits.size())`，与封面同一张：用户截图里四张封面依次是 `edits[0..3]`（躺地 / 绿衣 / 女人 / 城市）⇒ 修后点 R-004 显示城市那张，点 R-002 显示女人那张，不再全部是 `edits[0]`。
- 有作者对图（`remote && img`）的预设仍由 `ComparePlate.loadStrip()` 优先显示作者的两帧。

## 五、边界

- 未装真机：四张卡逐一点开、`RecipeNet.halves` 成功/失败两条路径、深色主题。
- 卡片封面与检验单现在是**同一张 sample**；若某张预设只有作者对图而没有本地 sample，仍会落到 `currentHero()`，直到 `halves` 返回。
