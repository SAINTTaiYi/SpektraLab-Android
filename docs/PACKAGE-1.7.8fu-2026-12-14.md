# 1.7.8fu / 1102 — 竖幅画布里的画面内日期是上下镜像（SL-261214-165B，2026-12-14）

本地修复，**未发版、未 push、未装真机**。改 **两处 C++**（第二引擎 `rebate.cpp` + 第一引擎 `overscan.cpp`），
Java 一行未改（dex 与 1101 逐字节相同）。

## 一、症状与判定
用户报 SL-261214-165B：「这个日期水印是不是反了啊」。截图：fotufilm、120_6x9、片边开、日期在画面内、
`br` 角、大小 4.44 —— 日期贴在画面**左下**且每个数字上下颠倒。

**用像素证明是镜像，不是字体或截图**（`~/spk-debug/tmp/datedbg/`）：

1. 同一张 1024×1536 灰帧，`rebate:1;rgate:120_6x9;rdate:25 12 14;rplace:frame;rcorner:br`
   与关日期的同参数帧相减，取出日期墨迹。
2. 横向（非 turned）120_6x9 的同一串日期是已知正向的参考。
3. 逐字符归一化后比 IoU：**旧版每个字形与「上下翻转的参考」0.93–0.98，与正向参考只有 0.32–0.47**。
   修复后四个角（br/bl/tr/tl）全部 **0.96 以上对正向**。
4. 并且旧版位置也错：`br` 落在左下（bbox 109..722 / 画布 1160），`tr`、`tl` 落到画面**下边缘**
   （y 1569..1668，画布高 1668）；修复后 `br` 在右下（466..1079）、`tr` 在顶部（y 79..194）。

## 二、根因（一处符号 + 一处错误的角点锚）
`overscan.cpp` / `rebate.cpp` 的画面内日期分支在 `turned`（竖幅：s = v、t = −u）时写的是：

```cpp
ss = (gs + gw) - ((bottom ? inset_y : -inset_y) + h) + y;   // ← y 加进了 s
tt = t_edge - (right ? inset_x : -inset_x) - x;             // ← t_edge 还按 135/120 分叉
```

- 画布上 `+y`（字面朝上）必须走 `s` **减小**；`+y` 却让 `s` 增大 ⇒ 整张脸上下镜像。
- 常数项把 `top` 与 `bottom` 都锚在胶片的**远端**（`gs+gw`），`tr/tl` 因此掉到画面下缘。
- `is_120 ? gt+gh : gt` 的横向分叉也是错的：`t` 对所有片门都朝画布左增大，
  120 的 `br` 因此被放到左下。实测 135 用 `gt` 才是右缘，120 用 `gt+gh` 是左缘。

修法（两处同一段）：

```cpp
double s_base = bottom ? (gs + gw) - d.inset_y : gs + d.inset_y + h;
s_base = clamp(s_base, gs + h + 0.1, max(gs + h + 0.1, gs + gw - 0.1));
double t_start = right ? gt + d.inset_x + w : gt + gh - d.inset_x;
// 文本在 t 上占 [t_start-w, t_start]；宽过片门时按横向分支的老规矩从近端起算。
const double t_wide = gt + w + 0.1, t_edge = max(gt + 0.1, gt + gh - 0.1);
t_start = t_wide <= t_edge ? clamp(t_start, t_wide, t_edge) : clamp(t_start, gt + 0.1, t_edge);
ss = s_base - y;      // 字面朝上 = s 减小
tt = t_start - x;     // 字面朝右 = t 减小
```

`inset_x` / `inset_y` 的语义与横向分支完全一致：距画面左/右、上/下的毫米数。

## 三、回归（逐字节与逐像素）
- **非 turned 路径完全没变**：
  - fotufilm：横图 + 日期（120_6x9, br, 4.44）新旧 host 渲染 **max|d| = 0**。
  - 第一引擎：横图 + 日期（120_6x9, br, 2.0）新旧 `.so` 渲染 **max|d| = 0**。
- **关日期的画面没变**：fotufilm 同参数 `rebate:1;rgate:120_6x9` 新旧 host 解码后 **0 像素不同**。
- **第一引擎** Z50 金标 `913ed9890ef57520`、mean 77.03/90.02/86.64 ✅（日期/片边未开，不进这段）。
- turned 路径的差异**只在日期墨迹**：新旧 PPM 差 bbox (52,965)-(709,1042)，即旧位置与旧字形。
- 另测两个片门：120_6x12 竖幅 br 落 (778..932, 1802..1848)/1010×1914（右下、inset 正常），
  与横幅参考比正向 **0.91–0.94 / 翻转 0.35–0.57**。

## 四、包
- **`/sdcard/Download/SpektraLab-1.7.8fu-arm64-v8a.apk`（= `SpektraLab-dev.apk`）**
  - **31,308,897 B**，SHA-256 **`091c93741846a747021b436923418da69a1e406dddbc2fde5100ab7577c4187e`**
  - **1102 / 1.7.8fu**；v2+v3 证书 `ecb8a401…`（可覆盖 1101）；`zipalign -c -P 16 4` 通过
  - 包内 `classes.dex` 2,378,668 B、md5 **`83f36a4439ff895f6d7fd22517caf0ea`**（= 1101，Java 未改）
  - 包内 `libspektrafilm_engine.so` **3,039,080 B / `b63ac969d60a48c17edeb5c47b331c9c`**
  - 包内 `libfotufilmhost.so` **17,452,448 B / `d6b8f8c97b459be9a087fb6ce0fd580d`**
  - 其余 10 个 `.so`、`pack-core.lz`、`pack-fotu.lz` 与 1101 相同
- 备份 `~/spk-debug/dev-1102.apk`（旧的 dev-1092/1095 已清）；Download 只留 dev + 当前版本号命名。
- 证据与探针：`~/spk-debug/gpu/date_ovs_probe.cpp`（第一引擎）、`~/spk-debug/cpphost/fh_slots_ea`（第二引擎），
  样片与中间件在 `~/spk-debug/tmp/datedbg/`。

## 五、未验
真机装包点一次；6x6 / 6x7 / 6x17 与 135_half 的画面内日期（公式同一条，未逐个出图）；
半格对 + 日期、`dots` 样式、极大字号（>4.5）在片门内的夹取边界；宽过片门时的溢出方向与横向分支一致但未实机确认。
