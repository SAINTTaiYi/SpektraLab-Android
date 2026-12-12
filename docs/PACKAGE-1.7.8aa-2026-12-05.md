# SpektraLab 1.7.8aa (952) — 状态栏数据流：真值高刷新

本地开发包，未发版。构建 2026-12-05 03:13。

## 一、问题

上一版只有「阶段变化」才写一行：一次 60 s 的 FOTU 导出只有 `DECODE / DEVELOP` 两三行，控制台 5 行里空 3 行，条上那行一分钟不动 —— 和原型里每秒好几行在滚的数据流完全不是一回事。

## 二、做法：心跳行，全部是真值

`RenderTelemetryState.heartbeat(now)`：每 **450 ms** 写一行，只由这次渲染真实拥有的数组成：

```
T 39.8s  46%  02 DEVELOP  band 3/8  2.9 s/band  eta 47.0s
T 40.4s  46%  02 DEVELOP  band 3/8  2.9 s/band  eta 47.7s
```

- `T` 已用时间：**一位小数到 60 秒**（原来 10 s 后变整秒，条看着像冻住）。
- `%`：与条上的百分比同源。
- `02 DEVELOP`：host 的 phase（FOTU）/ 引擎节点阶段（SPK）。
- `band 3/8`：分带执行器的真实位置；解码阶段换成 `5120/7600 rows`。
- `2.9 s/band`：**上一条带真实耗时**（不是平均值，不是猜的）。
- `eta`：`elapsed × (1−pct) / pct`。

控制台 8 条环形缓冲在 450 ms/行下 3.6 秒滚一轮；条上的 feed 永远是最新一行，所以也在动。

指标行相应变为：`BAND 3/8`（青）`2.9 s/B`（dim）…… `T 42.2s` `ETA ~49.8s`。

## 三、顺带修的三个

1. **行/带混用**：FOTU 的 DECODE 用「行」计数，DEVELOP 用「1080 行带」，之前都塞进 `band/bands` → 解码时指标显示 `BAND 3/7600`、首条带耗时算成 9.0 s/B。现在 `fired/total` 放行数、`band/bands` 只放带数。
2. **首条带的计时**从 decode 开始算：进入 DEVELOP 时重置计时基准，第一条带完成前不显示 `s/B`。
3. **代码行不裁剪**：长心跳行在 320 dp 上会溢出面板，现在整个视口 `clipRect`。

## 四、交付

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `/sdcard/Download/SpektraLab-1.7.8aa-arm64-v8a.apk` = `SpektraLab-dev.apk` | 29,448,623 B | `65d0dad050796c8d1ed7fbc12183df0732b450e44f091011e35882016920a05f` |

- versionCode **952** / versionName **1.7.8aa**；dex `864ec42ef7174fdcbaf5ddd1f1cd6d8d`；host `e3f4c1a3…`；证书 `ecb8a401…`。
- 对齐/签名/11 库/契约 19/19/审计 465<490 全过；`HudProbe` 未进包。
- 离屏预览：`/sdcard/Download/hud5-fotu.png`、`hud5-spek.png`。

## 五、边界

- 心跳里的数都是实测；不写随机十六进制、不编 VRAM/温度（原型是演示稿，这两项没有可信来源）。
- 450 ms 是权衡：再快（150 ms）会让同一组数字重复三遍，反而像假的。
