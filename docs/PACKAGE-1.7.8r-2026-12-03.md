# 1.7.8r / 943 — 分屏对比的「黑边」（SL-261203-DA4B）

## 一、记录号里的事实

- `SL-261203-DA4B`，1.7.8h (933)，OPPO OPD2515 · ColorOS · SDK 37 · **tablet**，Adreno 829。
- 帧：`CZY01176.ARW`，session **5088×7136**（0.713），`raw-view export` **1460×2048**（0.713）。
- 同一次会话里 fotufilm：`develop kodachrome64/screen edge=1792 … -> 1195×1792`（**2:3 = 0.667**）。
- 报障前用户在捏合缩小：`pinch end at 0.40` / `0.26`，屏幕读数 `ZOOM 0.38`。

## 二、根因（代码可证）

`CompareView.onDraw()` 的分屏是这么画的：

```java
drawFit(canvas, base);              // 成片，dst = 成片的矩形
…
canvas.clipRect(0, 0, x, H);
drawFit(canvas, before);            // 原图，**重新按原图自己的比例算 dst**
```

而 `drawFit()` 的矩形是**按传进去的那张位图**算的：

```java
fill = min(fitW / bmp.getWidth(), fitH / bmp.getHeight());
```

两张位图不是同一个形状：

| 半边 | 来源 | 尺寸 | 比例 |
|---|---|---|---|
| 冲印后 | 画布（片门裁切后的帧） | 1195×1792 | 0.667 |
| 冲印前 | `spk_export_source` → `tier_image()` → **`session->source`**（整幅解码，**从不是画布窗口**） | 1460×2048 | 0.713 |

于是左半被装进一个更小、更低的矩形里，**右半（成片）在左半上方露出约 20 px 的一条**——在 `ZOOM 0.38` 下就是一整条横贯左半的深色边（这张照片左上角正好是暗树冠，看起来就是黑边）。另外 `drawTag()` 用的是**最后一次** `drawFit` 留下的 `dst`，两块「冲印前/冲印后」牌子也跟着左半走。

只要画布被裁过（片门、fotufilm 的 gate、构图窗口、4:5 画幅），这个错位就存在；差得越多，露出的边越宽。按 4:5 原图对 2:3 片门算，正好是截图里约 50 px 的那一条。

## 三、改了什么（只有 MainActivity.java）

新增 `CompareView.drawCoverInto(canvas, bmp, frame)`：

- **成片是「画框」**。原图画进成片那个矩形，**centre-cover**：同比例、同裁切，不再自己算一个矩形。
- 两张比例相同时，cover 的源矩形就是整张位图 ⇒ **逐像素等于原来的画法**（无回归）。
- 比例差超出 0.80–1.25 时（旋转 90°、或原图根本没有那块像素）**回退到原来的 `drawFit`**：整幅原图比「侧着的窄条」诚实。实测判定：2:3 对 0.713 → 0.935（cover）；2:3 对 4:5 → 0.834（cover）；竖画幅对横原图（旋转）→ 0.475（fit）。
- `drawTag` 改用这个 frame 的 `top`，牌子落在成片的框上。
- `holding`（按住看原图）同样处理：过去按住时整幅原图会「变矮一下」，现在框不动。

## 四、验证

- `javap -p -c 'app.spektralab.MainActivity$CompareView'`：`drawCoverInto` 两处调用（holding / split），签名 `(Canvas;Bitmap;RectF)V`。
- 数值：band 1080×1620、zoom 0.38 ⇒ 旧 成片 410.4×615.4@y502.3 / 原图 410.4×575.7@y522.2（**差 19.9 px**）；新：两边同一个矩形。
- `scripts/audit.py`：9 条全绿（swallowed 456 < 490）。
- `tools/contract-tests/run.sh`：**19 passed, 0 failed**。
- 包：`app.spektralab` 943 / 1.7.8r，**42,014,811 B**，v2+v3，证书 `ecb8a401…`（可覆盖安装），`zipalign -c -P 16 4` ok。
- 包内 `classes.dex` md5 **8b1a2bc4096ad800f3a5154542391467** = `app/build/dex/classes.dex`；10 个 `.so` 与 942 逐字节相同（引擎 `2398c3b6…`、fotu host `5a215561…`）。
- SHA-256 **0b18fbe6b1dbf75c9a2dd05391f4e9c19d5204aa4c26ef0fe396a445ee2b35e1**

## 五、边界

- 未装包：真机分屏观感、按住原图的过渡、旋转画幅下的回退路径都要实机点一次。
- **旋转过的画幅**：`spk_export_source` 交回的仍是**未旋转**的整幅源（引擎 `tier_image` 只降采样 `session->source`），所以「冲印前」在旋转下还是横的 —— 这次只保证它不被拉进成片的框里。要真正一致得让 JNI 把源按 `geometry_*` 裁/转一遍，那是另一处改动，没动。
- 4:5 等非片门画幅在 fotufilm 下仍会被 host 按胶片 gate 再裁一次（`fotufilm` 的既有语义），左右两半现在至少是「同一块取景」，但成片确实比原图少了那一条边。
