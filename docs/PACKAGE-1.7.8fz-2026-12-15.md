# 1.7.8fz / 1107 — 「红凤凰」能搜到了（它一直在片库里）

本地交付，**未发版、未 push、未装真机**。只改 `MainActivity.java` 一张表与一条注释；
assets、12 个 `.so`、`pack-core.lz`、`pack-fotu.lz` 与 1.7.8fy **逐字节相同**。

## 一、结论先说：这支胶片从来没缺过

| | |
|---|---|
| 卡片 id | `fotu:phoenix200` |
| 目录行（`catalog.txt` 第 33 行） | `phoenix200\|Harman Phoenix 200\|Harman · color negative\|0\|0\|0` |
| cfg | `cfg/phoenix200/` **12 个介质**（agfa-cp30 · cineon-log · crystal-archive · ektacolor-edge · endura-premier · eterna-cp · eterna-cp-3521xd · exr-5386 · negative · screen · vision-2383 · vision-2393） |
| `stocks.bin` | 57 条记录里有它 |
| 自己的 bake | `process_tile -> 0 (mask 0x20024, seed 1179208781)` |

上一版（1.7.8fx）把「红凤凰」「凤凰」写进了 `FILM_ABSENT`（「本机片库没有这支胶片」）。
搜索「红凤凰」时别名表里没有它，于是走到那张表，理直气壮地说了句假话 —— **缺的是中文别名，
不是胶片**。用户看到的「没有」是我自己编的。

## 二、改了什么

### 1. `FILM_ALIAS` 加两行（目标带 `fotu:` 前缀）

```java
{"红凤凰", "fotu:phoenix200"},
{"凤凰",   "fotu:phoenix200"},
```

目标是**裸 id 加前缀**：这张卡只在一台引擎上有，`cardKeyFor` 返回的就是 `fotu:phoenix200`
（`FOTU_TWIN_SPK` 里没有它），`id.startsWith("phoenix200")` 永远不中 —— 与 `fotu:agfachrome`
那条同一个道理。

### 2. `FILM_ABSENT` 只剩蓝凤凰

```java
private static final String[][] FILM_ABSENT = {
        {"蓝凤凰", "Harman Phoenix 200 II"},
};
```

蓝凤凰（Phoenix 200 II）上游确实没有：`Stocks/` 里只有 `phoenix200.json`，`catalog.txt` 里
没有任何 Phoenix II 的条目。「凤凰」从这张表拿掉，是因为它现在命中红凤凰；`absentFilmName`
只在零结果时被调用，留着也是死代码，但**留在表里就会再一次说假话**（用户搜「凤凰」但
货架在别的分类下、零结果时）。

javadoc 里写下了教训：往这张表加一行之前，先去 `catalog.txt` 查一遍。

## 三、验证

### 1. `ShelfProbe`（包内 classes.dex 编进同一个 jar，`app_process`）

37/37 PASS，新增七条：

```
PASS absent 凤凰 none
PASS absent 红凤凰 none
PASS 红凤凰 -> fotu:phoenix200
PASS 红凤凰 -/-> portra
PASS 红凤凰 -/-> 蓝凤凰照样没有
PASS 凤凰 -> fotu:phoenix200
PASS harman -> fotu:phoenix200
PASS 红凤凰2 收窄仍中
```

（`红凤凰2` 走的是「剩下的字要收窄」那条：`id.contains("2")`。）

### 2. 它自己能不能出图（`fh_slots_ea`，本机 assets，512×384 色卡）

```
phoenix200  process_tile -> 0  (mask 0x20024, seed 1179208781)   wrote 512x384 q0.95
gold200     process_tile -> 0  (mask 0x2042c, seed 1179208781)
c200        process_tile -> 0  (mask 0x802042e, seed 1179208781)
```

同一张图同一张相纸（crystal-archive）三支对比：

| | luma mean | luma std | p1 / p99 | 平均饱和 |
|---|---|---|---|---|
| **phoenix200** | 126.9 | **64.7** | 20 / 249 | 58.5 |
| gold200 | 127.4 | 42.8 | 24 / 228 | 67.4 |
| c200 | 127.3 | 46.2 | 23 / 235 | 69.0 |

曝光落点一致，**对比明显更高、饱和度更低** —— 与 Phoenix 200「高反差、颜色发闷、颗粒粗」
的性格一致。这是上游自己的 bake，不是我们拟合出来的。

## 四、门禁

- `scripts/audit.py`：9 条全绿（swallowed **489 < 490**）
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**
- `check-libs.py`：12 libraries, every DT_NEEDED resolves, arm64 LOAD ≥16 KiB
- `check-apk-assets.py`：67 runtime SPIR-V modules，无多余
- `apkinfo`：`versionCode=1107` / `versionName=1.7.8fz`

## 五、交付

| | |
|---|---|
| `/sdcard/Download/SpektraLab-1.7.8fz-arm64-v8a.apk` = `SpektraLab-dev.apk` | 31,317,089 B |
| SHA-256 | `c33389d9dfe12ae88de8648802f90540102c07452f3e21f0816e1ec261eba272` |
| `classes.dex` | 2,394,500 B，md5 `84b3fe08e1e0e7bbe1d90287bce7193c`（1105/1106 是 2,394,528 / `7c4d6e20…`；少了两行人名表，反而小了 28 B） |
| 备份 | `~/spk-debug/dev-1107.apk`、`~/spk-debug/delta-bases/1.7.8fz.apk` |
| 与 1.7.8fy 相同的东西 | `pack-core.lz` `fdde5174…`、`pack-fotu.lz` `629f3b63…`、engine `b63ac969…`、fotu host `d6b8f8c9…`、libraw `e8f44be0…`（逐字节） |

上一版的 `SpektraLab-1.7.8fy-arm64-v8a.apk` 已从 Download 删掉。

## 六、边界

- **未装真机**：卡片外观、点击后是否切到 FOTU 引擎（这张卡只在第二引擎上，SPEK 引擎下点它
  仍然弹「这支胶片在另一台引擎上」的既有提示，没有改成自动切换 —— 没被要求）。
- 搜索占位仍是「炮塔 / 5219 / 蓝凤凰」：蓝凤凰是**故意**留的「本机没有」教学例。
- `phoenix200` 同时出现在「彩色」与「全部」；品牌落 `其他`（`FOTU_BRAND` = Harman）。
