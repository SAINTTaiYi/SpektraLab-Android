# SpektraLab 1.7.8gc（1110）· 九个数按各自量纲写，账本读真值

## 一、问题

卡片/检验单上写 `EXPOSURE +3.00`、`COLOR TEMP 7000K`，而画面用的是 `+4`、`+10.4`。
原因是 `presetFor` 把**控件值**直接塞进按另一种量纲声明的字段：

```java
r.tempK = lk.viewTemperature;   // 色温滑杆 ±100  → Recipe.tempK 文档是 -1..1
r.contrast = lk.viewContrast;   // 对比度滑杆 ±100
r.sat      = lk.viewSaturation; // 饱和度滑杆 ±100
r.ev       = lk.cameraEv;       // 相机曝光滑杆 ±4 → 行 schema ±3
```

服务端 `worker.js` 按 schema 夹取（`ev ±3`、`tempK/contrast/sat ±1`、`grain 0..1`、`halation 0..1`），
于是存的是被夹过的值；面板再拿它乘 1400 当 Kelvin 渲染 ⇒ 7000K。
上一轮那条「纯黄」也是同一个根：`tempK=10.4` 让条图的 ColorMatrix 拿到 `1-0.18·10.4 < 0` 的蓝增益。

## 二、改法

1. **`presetFor` 每个数写在自己的量纲上**
   `tempK/contrast/sat = 滑杆/100`；`ev`、`grain`、`halation` 夹到 schema 内（±3、0..1、0..1）；`latitude` 不变。
2. **`lookFor` 的九个数回填**：带 look 的行乘回 100（look 解析失败也算带 look）；**老行（没有 look）原样**，
   行为不变。
3. **账本读 look**：`expText / tempText / grainText / halationText` 在该行带 look 时取
   `look.cEv / vT / grain / halation`（也就是真正被应用的那份）；没有 look 的老行保持旧行为
   （`tempText` 仍是 `5600+tempK·1400` 的 K）。`tempText` 带 look 时显示**光学页那个数**（`+10.4`），
   不再是捏出来的 Kelvin。
4. `Recipe.tempK` 的注释改成它真正是的东西（滑杆 ÷100，−1..1），并把这次的事故写进去。

## 三、验证（`~/spk-debug/nineprobe`，包内真实类 + 反射调 `Look`）

模拟那条：`cEv 4 / vT 10.4 / 颗粒 1.80 / 光晕 2.17 / 对比 -12 / 饱和 +8 / 画幅 2`

```
presetFor: ev=3.00 grain=1.000 halation=1.000 tempK=0.1040 contrast=-0.120 sat=0.080 lat=2
  ledger : EXPOSURE=+4.00  GRAIN=180%  HALATION=217%  TEMP=+10.4
  applied: vT=10.400 vC=-12.000 vS=8.000 cEv=4.000 grain=1.800 hal=2.170 lat=2   ← 往返精确
legacy   : vT=10.400 vC=-12.000 vS=8.000   ledger: EXPOSURE=+4.00  TEMP=7000K    ← 老行不变
broken   : vT=10.400 vC=-12.000 vS=8.000                                          ← look 解析失败也按新刻度
```

## 四、包

`/sdcard/Download/SpektraLab-1.7.8gc-arm64-v8a.apk` = `SpektraLab-dev.apk`
**31,321,185 B**，SHA-256 `0ac774fa0540690e6ed39510c0f40b67c485d611135e20f1a90748d16af3f5d9`
**1110 / 1.7.8gc**；dex 2,407,836 B `e4a726249e4c689aa162009f60d1acd1`（= `app/build/dex`）；
12 库、67 SPIR-V、v2+v3、16 KiB；audit 489<490、契约 19/19；只改 Java。
`delta-bases/1.7.8gc.apk` 已归档，Download 的 gb 副本已删。

## 五、仍然没有的（需要服务端，不是客户端能修的）

行里那九个数**本身**仍被 schema 夹在 `ev ±3 / grain 0..1 / halation 0..1`。屏幕上现在是真值（读 look），
但要让「存下来的摘要」也承载 +4.00 / 180% / 217%，得把 `tools/recipes-worker/worker.js` 的
`RANGES` 放宽（`ev ±4`、`grain 0..2`、`halation 0..4`）并部署一次。那是一次线上改动，等点头。
