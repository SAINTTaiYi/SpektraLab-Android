# 1.7.8ap / 967 — 「无相纸 · 数字参考」：不印相纸，按扫描仪的方式反相

## 一、来源

群里的反馈（赵二）：

> spektral 引擎的相纸里也添加纯数字参考、无相纸呢…… 真正的那些冲印馆，它们扫出来的
> 电子版胶片，是不是其实都不添加相纸的？毕竟相纸的色彩倾向特点比胶片本身的还强许多。

## 二、现状：两个「不印相纸」，缺的是后面那个

相纸列表里本来就有 **「无相纸 · 直接看胶片」**（`PAPER_SCAN = __scan__`），
它发的是 `io.scan_film = true`。引擎的语义是「跳过相纸」，**不是「反相」** ——
负片在它下面就是负片：橙片基、密度反的，note 也一直写着「反相不还原」。

**引擎里早就有正确的那条路**：`io.digital_intermediate`（RFC-028 的 Digital
Intermediate）。它以印刷密度读负片、**逐波长去掉片基**（物理扫描仪做不到的事）、
按胶片自己的中性曲线反相、再用 Cineon log 显示化。注释里写得很直白：
「It replaces the paper exactly as `scan_film` does」。

问题有两个：

1. 它只是「冲印」页六十多个旋钮里的一个（「数字中间片」，符号 `I`），不在相纸列表里；
2. **它的 LUT 从来没进过包。** `build-pack.sh` 把整个 `resources/DI/` 剔了
   （理由：JNI 没调 `spk_export_di`），而 `di_view_table` 就靠那个
   `SpektraLab DI view, Cineon to ProPhoto RGB.cube` —— 所以线上版本里那个旋钮
   **一点就报 `DI view LUT is missing from engine resources`**。

## 三、改了什么

### 1. 新的一项相纸

```
相纸 / 拷贝片
  …
  无相纸 · 数字参考       扫描负片 · 片基已去除 · 反差比相纸低   ← 新
  无相纸 · 直接看胶片     胶片本身 · 橙片基 · 反相不还原
```

`PAPER_DI = "__di__"`，与 `PAPER_SCAN` 并列。`applyParamsTo` 里：

```java
final boolean scanMedium = PAPER_SCAN.equals(paper);   // 看胶片本身
final boolean diMedium   = PAPER_DI.equals(paper);     // 扫描负片
kv.put("scan_film", b(scannedPositive));
kv.put("digital_intermediate",
        b(!scannedPositive && (diMedium || digitalIntermediate)));
```

反转片不认它：`paperFitsFilm` 放行、但 `applyPaper` 切到反转片时把它换成
`PAPER_SCAN`（反转片本来就是 `scan_film`）。

### 2. 旋钮与相纸行是同一个概念

`pickPaper()` 里 `digitalIntermediate = PAPER_DI.equals(id)`；
`setDigitalIntermediate()` 反过来改 `printStock`（开 → `__di__`，关 → `__scan__`）。
原来两处各说各话，相纸行能显示「Portra Endura」而引擎其实在跳相纸。

### 3. LUT 进包

`make-pack.py` 的 `skip_prefix` 从 `"resources/DI/"` 改成只跳
`"resources/DI/SpektraLab DI view, Cineon to Rec709.cube"`（那个属于 `spk_export_di`，
Java 从不调用）。ProPhoto 那张 7.4 MB 进 `pack-core`：

```
[core] 166 files, 35.55 MiB raw
[core] pack-core.lz: 10.77 MiB  id=7a3589965622cb24     (was 10.06 MiB)
```

APK +0.71 MB（29,875,077 → 30,575,493 B）。

### 4. 两个跟着换的出口

- **Ultra HDR**：DI 跳过相纸，没有肩部可还 —— 与 `PAPER_SCAN` 同等置灰。
- **实况 · 显影**：同样需要一张「印出来的相纸」，DI 不是。

## 四、DI 到底长什么样（实测，Z50 NEF，2048）

| | 相纸（Portra Endura） | 数字参考（DI） |
|---|---|---|
| luma 均值 | 114.1 | 118.2 |
| p05 / p50 / p95 | 33.3 / 90.4 / 213.7 | **72.8 / 106.9 / 180.8** |
| luma 标准差 | 65.9 | **35.6** |

**反差只有相纸的一半，这是物理的**：Cineon log 把负片的密度范围整个装进一档
显示区间，而相纸的 S 曲线会把它重新拉开。赵二说的「相纸的色彩倾向比胶片本身还强」
就是这个数字。要反差就自己拉对比度/黑白点（在 view 层，DI 之后应用），
或者回去用纸。

## 五、验证

- **包里资源能跑出同样的图**：把 `pack-core.lz` 解包，补上 mirror 的 `vulkan/`，
  用同一张 NEF、同一套参数跑 DI —— 与源码树 resources 的结果**逐字节相同**
  `11ad0c0b7a06bea1b50a03f98f3b7396`。包的 `resources/DI/` 里正好是那 1 个 7,415,293 B 的 LUT。
- `javap`：`paperFitsFilm` 先比 `__scan__` 再比 `__di__`；`applyParamsTo` 里
  `__di__` / `digital_intermediate` 都在。
- 契约 19/19；audit 9 条全绿，swallowed 466 < 490；67 SPIR-V 无孤儿；11 库闭合。
- 包内 `classes.dex` `d8439b254b6cf9afcfca19a203193a00` == `app/build/dex/`；
  `pack-core.lz` 11,296,182 B 两处一致；10 个 `.so` 与 966 逐字节相同。

## 六、交付

- `/sdcard/Download/SpektraLab-1.7.8ap-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,575,493 B**，SHA-256 `f89259510ba0625ac332d29ef25a5fef70832a10b81a6a31fb0ff59fed014dad`
- 967 / 1.7.8ap

## 七、边界

- 未装真机。首次启动会重解一次 `pack-core`（id 变了），多 0.7 MB，约 0.1 s。
- DI 的蓝补偿（`digital_intermediate_blue_compensation`）仍在「冲印」页，
  只在数字参考/旋钮打开时可用，默认关。
- 「数字参考」这个名字与第二引擎的 `screen` 介质同名；两者物理上不同
  （fotu 的 screen 是把胶片当正片看，spk 的 DI 是扫描负片反相），但用户看到的效果
  是同一类东西：不经过相纸的胶片。
