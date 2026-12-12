> **建议用 1.7.8bm / 990**：989 的胶片卡片每次启动都会重渲 154 张（磁盘缓存没接上）；990 修了这个，预设的云端整套不受影响。

# SpektraLab 1.7.8bl / 989 — 公开预设也带整套参数（协议 + 上传入口）

日期：2026-12-08 04:20
包：`/sdcard/Download/SpektraLab-1.7.8bl-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,616,453 B
SHA-256：`224be32f4aedefe0f0723444a78f0b834cbe12236710713e8fbff13f26874fbc`
versionCode / name：**989 / 1.7.8bl**（988 / 1.7.8bk 是「云端只有九个数」的最后一版）
`classes.dex` 1,873,976 B，md5 **`d2c7fdf9a67d4b1fd5059b395b7a8144`**
签名 v2+v3（`ecb8a401…`）；16 KiB 对齐；11 库闭合；引擎 .so 与 988 逐字节相同
备份 `~/spk-debug/dev-989.apk`

## 一、为什么改

987/988 只把整套 look 存进了本机「我的」。公开板仍是 974 的九个数：`toWire()` 不发 look，worker 也把 body 重建为 `{params,swatches}`。用户的要求是「导出页创建预设 → 创意工坊上传 → 一个参数都不能落」。

## 二、协议（客户端 + worker）

- `Recipe.toWire()`：`lookJson` 非空时带 `"look"`（整份文档，片边/裁切/日期/画框仍是剥掉的）。
- worker `spektralab-recipes`：
  - POST 上限 **4096 → 16384 B**（实测 look：曲线 2 点 2.6 KB、9 点 3.0 KB、17 点 3.6 KB、33 点 4.9 KB、65 点 7.7 KB）；
  - `look` 是对象就存进 `body`；`body` 超过 14000 B 回 413 `too_large`；
  - 没有 look 的九个数行原样保存（旧客户端、旧行不变）；
  - GET 原样返回 body；`Recipe.fromRow` 读回 look；应用走 988 的 `lookFor`。
- 部署：worker 源 `tools/recipes-worker/worker.js`（源码树），sha256 **`c20a4c769675d13d0b72b964dc05dbb122c1a890ff0bd744cb000486d5a52655`**，与线上逐字节相同；D1 `DB` / KV `IMG` 绑定保留，`compatibility_date` 2025-01-01。

## 三、上传入口

- 「+ 上传」/「03 上传」/ 照片检验单的「上传预设」→ **`openUploadPicker`**：只列本机「我的」里带 look、且还没公开的预设（按时间倒序，标「整套」）。
- 没有可上传的预设 → 提示「先在导出页「+ 创建预设」，再回来上传」。
- 选中后进上传单：名称/基底/作者/说明预填；**胶片、相纸、look、九个数、色卡全部取自预设**；样片只用于对比图（没有样片也能上传，只是没有对比图）。
- 上传沿用预设自己的 `id` / `code` / `ts`：公开行和「我的」是同一个 id，`Recipe.shelf` 会合并，不会出现两份。
- owner token 复用（没有就生成），删除逻辑不变。

## 四、验证

探针 `PresetVerifyProbe`，共 **59 项**，其中云端做两轮：

1. **九个数行**（旧格式）：`toWire` 无 look、POST/GET/`fromRow`/应用/删除，全部通过。
2. **整套行**（新格式）：`toWire` 带 look（≥100 个键）、POST/GET、`fromRow` 带回 look，**177 个 Look 字段从云端取回后逐一比对全部一致**（几何/片边/日期取目标帧），删除。

结果：
- **3 次完整 59/0**：2 次 build 目录 dex + **1 次直接拿成品 APK 的 `classes.dex`**（`CLASSPATH=apk:probe.jar`）。
- worker 直连测试：带 look 的行能存能取；九个数行 body 只有 `params/swatches`；20 KB 的 look 被 413 拒绝；`/health` 正常。
- 所有临时行已删，D1 `recipes` 复核 **0 行**。

## 五、边界

- **同 id 重传不会更新**：worker 是 `INSERT OR IGNORE`。预设发布后再改参数，要先把公开行删掉（「我的」里删除），本地行会重新出现，再上传即可；直接重传不会覆盖旧 body。
- 公开板行变大（2.6–7.7 KB body）；GET 列表会一起返回。
- 对比图仍是九个数 + ColorMatrix 的近似预览，不是整份 look 的引擎渲染。
- 没有装真机：选择器、预填、上传三个界面动作没实机跑过；协议与数据层已由上面的探针证明。
