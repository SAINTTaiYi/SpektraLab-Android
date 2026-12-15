# 1.7.8fx / 1105 — 胶片卡片的重新分类：搜索 · 常用 · 收藏

本地交付，**未发版、未 push、未装真机**。

## 一、交付

| | |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8fx-arm64-v8a.apk` = `SpektraLab-dev.apk` | 31,312,993 B |
| SHA-256 | `1eb52911b0efe824d5616bb64af80b73e5c16dc2a92a4c7abb1f29f5e757a9bf` |
| versionCode / versionName | **1105 / 1.7.8fx**（两棵树 manifest） |
| `classes.dex` | 2,394,528 B，md5 `7c4d6e20577e15713fb26732fc7ab53a`（= `app/build/dex/classes.dex`） |
| 原生库 | **一行 C/C++ 未改**：12 库闭合、67 SPIR-V、16 KiB 对齐、DT_NEEDED 全解析 |
| 备份 | `~/spk-debug/dev-1105.apk`、`~/spk-debug/delta-bases/1.7.8fx.apk`（build-apk 自动归档） |

只有 `MainActivity.java` 与 `tools/i18n/en.tsv`（+ 两棵树 manifest）变了。

## 二、四件事

### 1. 重新分类：13 个页签

```java
BRAND_IDS   = {all, common, fav, portrait, color, mono, reversal, cine,
               kodak, fujifilm, ilford, cinestill, other}
BRAND_NAMES = {全部, 常用, 收藏, 人像, 彩色, 黑白, 反转, 电影,
               KODAK, FUJIFILM, ILFORD, CINESTILL, 其他}
```

- 「常用」「收藏」是**两个入口**，不参与那四个类型页签的分区加总（彩色/黑白/反转/电影
  仍然相加 = 全部）。
- **与旧的唯一区别是它们永远显示**：其余页签沿用 `count == 0 → 不画`。「攒够三条才
  出现」的按钮等于没有（点进去会自己说怎么放东西进来）。
- 页签名字改成**先翻再拼计数**（`Lang.t(BRAND_NAMES[i]) + " " + count`）：否则要在
  碎片表里加一条「收藏」，那会顺手把「已收藏 · X」改成「已Saved · X」。

### 2. 常用

- `ui/use:<卡片键>`（`cardKeyFor`，两支引擎共有的片子只算一支），每在货架上选中一次
  `noteFilmUse` 记一笔并重排页签计数。
- 常用页签按次数**降序**（`List.sort` 稳定，次数相同保持货架原序）；空的时候写
  「还没用过任何胶片 · 选过一支就会排在这里」。

### 3. 收藏 = 创意工坊里按过「□ 收藏」的预设

- 数据是 `Recipe.saved`（**严格收藏**；不含 `mine`/我创建的 —— 那是工坊「我的」的语义）。
- 这一趟装的是**另一种卡**（`addRecipeCard`，tag = `recipe:<id>`）：四条理由不用胶片盒
  —— 它不是一支胶片；封面是这张预设自己的四色样 + 底部编号（`R-014`），名字两行
  （标题 + 胶片）。
- 点一下**套到当前画布**：`armedLook(captureLook())` → `applyLook` → `saveLookIntoFrames`
  → `renderImage`，与「在创意工坊套用」逐字同一条路（含 `keepFraming`：预设带的是
  look，不是你的构图）。
- 三个遍历 `filmCards` 的地方（`healShelfOnEntry` / `ensureShelfQueue` /
  `startPrefetch` 的排队）都加了 `isRecipeCardId(id)` 跳过，预设卡不会进渲染队列。

### 4. 搜索（分类条最左的放大镜）

- **占的是分类条那个 38 dp 槽位**（`brandScroll` ↔ `filmSearchRow` 只换可见性），所以
  这一页总高一点不变（`PANEL_CAP_DP` 正好是 46 + 38 + 111 + 35）。
- 行内：放大镜（自绘，不靠字体里有没有这个字）· 输入框 + 1 dp 底线 · 命中数 · `×`。
  提示语：「搜索 · 炮塔 / 5219 / 蓝凤凰」。输入 150 ms 防抖再重装货架。
- 匹配四样：**型号名 / id / 品牌名 / 别称与代号表**。
  - 归一化：全角转半角、去空白与 `- _ / . ·`、小写（`Ｐｏｒｔｒａ ４００` = `portra400`）。
  - 别称按**前缀双向**匹配，剩下的字用来收窄：「炮塔」= 整族，「炮塔8」= Portra 800。
- 搜索时「原图」卡不出现；结果从第一条开始（`scrollTo(0)`）；命中数写在行内。

#### 别称表（`FILM_ALIAS`，只写确定的）

```
5203 → kodak_vision3_50d      炮塔 → kodak_portra_     柯达 → kodak
5207 → kodak_vision3_250d     全能 → kodak_ultramax_400   富士 → fujifilm
5213 → kodak_vision3_200t     双x / xx → kodak_double_x_5222   伊尔福 / 依尔福 → ilford
5219 → kodak_vision3_500t     爱克发 / 阿克发 → fotu:agfachrome
5222 → kodak_double_x_5222
5263 → kodak_vision_500t_5263
```

#### 搜不到时的两句话

- **4 位代号打错**：同一组数字换位置（`nearestFilmCode`）→「1259 不是片库里的代号 ·
  按相近的 5219 找」，然后把 5219 的卡装上。
  **⚠ 1259 这个对应是推测**（1259 与 5219 恰好是第 1、3 位互换），请用户确认；若指的是
  别的胶片，改 `FILM_ALIAS` 一行即可。
- **片库里确实没有**（`FILM_ABSENT`）：「蓝凤凰 = Harman Phoenix 200 II · 本机片库没有
  这支胶片」。125 条 `stock_catalog.json` 与 57 条 `fotufilm/catalog.txt` 里**没有任何
  Harman / Phoenix 条目**，也不拿相近的胶片顶上。

## 三、键盘（Edge-to-edge）

Android 15 起强制 edge-to-edge，窗口不再为 IME 缩小，而竖屏的胶片页长在屏幕最底下。
`installImeResize()` 在**第一次开搜索**时给 decor view 挂一次
`setOnApplyWindowInsetsListener`，把 `Type.ime().bottom − uiRoot 的下内边距` 折成
`editorRoot` 的下内边距（等于自己做一次 adjustResize）；不消费任何 inset，键盘收起时
自动复原。SDK < 30 时什么都不做。

## 四、验证

- `python3 scripts/audit.py`：9 条全绿（swallowed **489 < 490**）；其余 0。
- `tools/contract-tests/run.sh`：**19 passed / 0 failed**。
- `build-apk.sh`：12 库 DT_NEEDED 全解析、67 SPIR-V、16 KiB、dex 与 `app/build/dex` 逐字节。
- **离屏逻辑探针 `ShelfProbe`（30/30 PASS）**：`~/spk-debug/shelfprobe/`
  —— 归一化（全角/分隔符/中文）、`nearestFilmCode`（1259→5219、9999→null、字母→null）、
  `absentFilmName`（蓝凤凰/凤凰/炮塔）、以及用 `Unsafe.allocateInstance(MainActivity)`
  + 反射填 `filmIds/filmLabels/fotuIds/fotuNames/FOTU_BRAND` 后逐例验证 `filmSearchHits`：
  炮塔/炮塔8/5219/1259/5222/全能/富士/依尔福/portra400/c200/蓝凤凰/空串。
  跑法：`{ find app/build/classes -name '*.class'; find cls -name '*.class'; } | sort -u > args.txt`
  → `d8 --lib android.jar --min-api 24 --output probe.jar @args.txt` → `chmod 400`
  → `CLASSPATH=probe.jar app_process /system/bin app.spektralab.ShelfProbe`。
  （这一轮抓到两个真 bug：**别名目标没归一化**（`kodak_portra_` 永远比不过去掉了 `_` 的
  id，炮塔/全能/5219 全不中）；**「炮塔8」匹配了整族**。）

## 五、边界（未验 / 已知）

- **未装真机**：搜索行观感、IME 抬升、常用排序手感、收藏卡的对比板、页签横滚。
- 收藏架**不含我创建的预设**（严格 `saved`）。要「我的 + 收藏」改 `rebuildRecipeCards`
  的一个条件即可。
- 搜索结果的顺序 = 片库次序（第一引擎在前、第二引擎独有的在后），不按相关度。
- 「常用」的次数是安装本地的（`ui` prefs），清数据即归零。
- `FILM_ALIAS` 里的品牌行（柯达/富士…）会让搜索跨两个引擎命中；片库里没有的品牌
  （如「禄来」）目前只能靠型号名命中。
