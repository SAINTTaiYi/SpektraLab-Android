> **已被 1.7.8bk / 988 取代**：987 的 `captureLook()` 漏了 6 个字段（胶片强度、解码锐化、降噪、镜头畸变、显影耗尽），预设会存成默认值；988 已修并做了 177 字段全量自检。

# SpektraLab 1.7.8bj / 987 — 预设改成「整套参数」：除片边与裁切

日期：2026-12-08 03:35
包：`/sdcard/Download/SpektraLab-1.7.8bj-arm64-v8a.apk`（= `SpektraLab-dev.apk`）
大小：30,616,453 B
SHA-256：`4e7af188d1cd942b9bddc19f980ea02613e046be7af7495dce25ea7c91bcbebf`
versionCode / name：**987 / 1.7.8bj**（上一版 986 / 1.7.8bi）
`classes.dex` 1,871,464 B，md5 **`30b359ffb8e2a9747abf0bc359bd0845`**
签名 v2+v3（证书 `ecb8a401…`，可直接覆盖 986）；16 KiB 对齐；11 库闭合
引擎 .so 与 986 逐字节相同（engine `5bb6a509…`、fotu host `4bd1ae93…`、fotu jni `06378d6e…`）
备份 `~/spk-debug/dev-987.apk`

## 需求

「创建预设，除了片边，裁切不用，其它全都要。」

## 改了什么

### 预设现在装的是整个 look

- `Recipe.lookJson`：`MainActivity.lookToJson(look)` 的完整文档（胶片、相纸、曝光、颗粒、
  光晕、扫描、CDR/EDR、色彩、光学页的 66 个数、fotufilm 的全部 `ft*`、曲线、白平衡……），
  在写入前经 `stripFraming()` 去掉「属于这张照片」的键。
- **不带的键**（`PRESET_FRAME_KEYS`）：
  - 裁切/旋转/翻转：`gturn grot gcw gch gcx gcy gcri gfh gfv`
  - 片边/漏光/片号/边缘印字：`fog leaks frameno emode egate eholes ecarrier etext efnum overscan format pair psplit pton pkh phr psk psr`
  - 日期/拍摄数据：`date dplace dcorn dstyle dinsx dinsy dsize dev dtext dtextb ddate`
  - 印刷边框/画框模板/片幅/种子：`pfk frt pfcam pffr pfm pffx pffy mm cseed fseed`
- `Recipe.toJson`/`fromJson`/`fromRow` 都能读写这个 `look`（本机归档、离线缓存都保留）；
  **旧的九个数行**（`lookJson` 为空）继续按九个数工作。

### 应用时保住目标照片的构图

`armedLook(base)`：
- 有 `lookJson` → `lookFromJson` 解析后 **`keepFraming(stored, base)`**：把目标帧自己的
  几何与边框字段（上面那一整组）盖回去，再返回；
- `lookFromJson` 无法表达「无相纸」（空 print 会变 Ektacolor）→ 显式按 JSON 里的空串还原成 `null`；
- 没有 `lookJson` → 老路径（九个数）。
- 局部遮挡（Spot：x/y/r/ev）**不在 Look 里**，属于构图位置，不随预设走。

### 去重

- 新行：`presetAlreadyIn` 比较「去掉构图键后的整个 JSON」；
- 老行：仍按九个数比较。

### 说明文案

ⓘ 说明里的「创建预设」改成：整套参数（胶片、相纸、冲印、颗粒、光晕、扫描、光学）；
片边、裁切/旋转、画框和日期跟照片走，不进预设。

## 验证（无 adb，离屏）

`PresetFullProbe`（`app_process` + 反射 `MainActivity$Look`）**47/0**：
- 写入的 JSON 含 film/print/grain/vT/vVb/shp/dd/ftgr；
- 21 个构图/边框键一个都不在（gturn/grot/gcw/gch/gcx/gcy/gcri/gfh/gfv/fog/leaks/frameno/
  overscan/format/pfk/frt/date/ddate/mm/cseed/fseed）；
- `Recipe.toJson → fromJson` 逐字节保持；`fromRow` 从 body 读回；
- `keepFraming`：目标帧的 crop/rotation/gate/pf/date/mm 全部保留，look 的 grain/sharpen/film 保留；
- 去重：同一套参数命中、改一个 vBk 不算、老九个数行仍能命中。

审计 468<490、契约 19/19；包内 dex md5 与 build 一致、三个探针字符串 0。

## 边界

- **只在本地生效**：公开上传仍是旧的九个数字段（worker 的 POST 上限 4096 B，且它只重建
  `params`+`swatches`；要传整份 look 得改 worker 并重新部署，这次没动）。
- 预设不含 局部遮挡（位置相关）；也不含画框模板/印刷边框/日期——这些和片边一样跟照片走。
- 未装真机：整条「导出页创建 → 照片栏点另一张 → 应用」的观感要实机走一遍。
