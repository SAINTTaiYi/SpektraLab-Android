# SpektraLab 1.7.8gd（1111）· 九个数放宽到控件自己的范围（客户端 + Worker 已部署）

## 一、服务端（`spektralab-recipes`，已上线）

`schema` 从「±3 / 0..1」改成控件真正的范围：

```js
// 之前
const RANGES = { ev: [-3,3], grain: [0,1], halation: [0,1], tempK: [-1,1], contrast: [-1,1], sat: [-1,1] };
// 现在
const RANGES = { ev: [-4,4], grain: [0,2], halation: [0,4], tempK: [-1,1], contrast: [-1,1], sat: [-1,1] };
```

来源：`相机曝光` 滑杆 ±4 EV、`颗粒` 0..2、`光晕` 0..4。`tempK / contrast / sat` 是「滑杆 ÷100」后
进 −1..1 字段，范围不动。

**部署证据**
- 线上源码与 `~/spektralab-android/tools/recipes-worker/worker.js` **逐字节相同**，
  sha256 `951a4a3e350b99b90b2599c71af0f2fae393084ca5e311487ca8ca0339b6957d`（改前 `c20a4c76…`）；
- 部署时用「读线上源码 → 就地替换 → sha256 先与本树比对 → PUT」的走法，`matchesTree: true`；
- 绑定原样：`d1:DB`（8223d7ee…）、`kv_namespace:IMG`（ee7eb0cb…），compat `2025-01-01`；
- **真 POST 复核**（`probe-range-1110`，送 `ev 4 / grain 1.8 / halation 2.17 / tempK 0.104 / contrast -0.12 / sat 0.08 / lat 2`）：
  D1 回读 **原样保存，不再夹取**；随后 `DELETE`（`x-owner`）成功，`/recipes` 回到 5 条，探针行已消失。

## 二、客户端（1111）

`presetFor` 的夹取改成控件范围（±4 / 0..2 / 0..4），与上面的 schema 一致。九个数现在存的就是真值。

## 三、验证（`~/spk-debug/nineprobe`）

```
presetFor: ev=4.00 grain=1.800 halation=2.170 tempK=0.1040 contrast=-0.120 sat=0.080 lat=2
  ledger : EXPOSURE=+4.00  GRAIN=180%  HALATION=217%  TEMP=+10.4
  applied: vT=10.400 vC=-12.000 vS=8.000 cEv=4.000 grain=1.800 hal=2.170 lat=2
legacy   : vT=10.400 vC=-12.000 vS=8.000   ledger: EXPOSURE=+4.00  TEMP=7000K
broken   : vT=10.400 vC=-12.000 vS=8.000
```

## 四、旧行不用迁移

`local-1797262012108` 的 `params` 里仍是 `ev 3 / tempK 1`（当年被夹的），但它带 look：
账本读 `look.cEv / vT` ⇒ 显示 `+4.00 / +10.4`。颗粒/光晕同理。**没有要重写的行。**

## 五、包

`/sdcard/Download/SpektraLab-1.7.8gd-arm64-v8a.apk` = `SpektraLab-dev.apk`
**31,321,185 B**，SHA-256 `0d8251b05136d79a96843bd337ea5de83a9a9c38d166cdd5e6e01bbd765efe60`
**1111 / 1.7.8gd**；dex 2,407,836 B `163ecddb470e10b82fb936c62d6b215e`（= `app/build/dex`）；
12 库、67 SPIR-V、v2+v3、16 KiB；audit 489<490、契约 19/19；只改 Java。
`delta-bases/1.7.8gd.apk` 已归档，Download 的 gc 副本已删。

## 六、兼容

- 老客户端（994–1110）写的九个数照样被新 schema 接受（范围只是放宽），写的 `tempK` 仍是滑杆值 →
  仍被 ±1 夹住，行为与之前一样；它们带 look 的行不受影响。
- 新客户端写 `tempK = 滑杆/100`；老客户端读新行的九个数（仅当没有 look 才会走到）会偏弱 100 倍，
  但新行都有 look，实际走不到。
