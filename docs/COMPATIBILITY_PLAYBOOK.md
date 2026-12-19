# 兼容性 PLAYBOOK

这份文档给「下一个接手的人」——包括未来的我。它回答四件事：**哪些行为可以按设备改、改在哪里、怎么证明改对了、出事怎么退。**

> 阶段 0（审计）与阶段 1（策略核心 + 本地门禁）已完成。阶段 2（诊断接线）、阶段 3（格式契约测试）、阶段 4（云真机）见文末状态表。

---

## 1. 为什么不是一堆 `if (Build.MANUFACTURER…)`

因为那种代码有三个必然结局：

1. **找不到**：修 A 厂时写下的分支，半年后没人知道它为什么在那；
2. **退不掉**：修好了也删不掉，因为不知道删了会不会弄坏另一台；
3. **测不了**：分支藏在 48,000 行的 Activity 里，只能靠真机试。

所以这里把「设备差异」做成**数据**：一张有域、有类型、有默认值、有版本的规则表。代码里只留一个入口 `Compat`。

**硬规则（`scripts/audit.py` 会拦）**：业务代码里不许出现 `Build.MANUFACTURER / BRAND / MODEL / DEVICE`。只有两处例外——遥测载荷 `DeviceReport`，以及读取签名的 `compat/DeviceSignatureProvider`。

---

## 2. 五条边界

| 域 | 它负责什么 | 绝不能做什么 |
|---|---|---|
| `graphics` | 分带行数、IIR 转置开关、强制 checkpoint、预览下限 | 改像素、改色彩、改胶片参数 |
| `media` | 实况照片容器、Ultra HDR 声明、JPEG 质量、Exif 来源 | 改渲染结果 |
| `storage` | MediaStore 的 pending / 日期 / 宽高 / 扫库 / 回读校验 | 改文件内容 |
| `ui` | HDR 窗口、HDR 画布预览、安全内边距 | 改布局结构 |
| `feature` | 功能级 kill switch（实况、Ultra HDR、辉光、Lensfun…） | 改参数值 |

**一个 rule 只能写自己域里的 key。** 跨域写入会在解析时被丢掉并记一条 note，不会生效。这不是约定，是 `CompatSchema` 里的判断。

---

## 3. 目录

```
app/src/main/java/app/spektralab/compat/
  Json.java                    无依赖 JSON（手机与桌面 JVM 同一份）
  DeviceSignature.java         设备签名（纯数据，无标识符）
  DeviceSignatureProvider.java 唯一读 Build 的地方（Android）
  RomFamily.java               厂商 ROM 判定（纯函数；扫 DISPLAY 与 INCREMENTAL 两处）
  CompatKeys.java              白名单：key / 域 / 类型 / 默认值 / 枚举值
  CompatValues.java            规范化后的值表
  CompatMatch.java             规则条件（精确 / A|B / ~regex / 区间）
  CompatRule.java              一条规则
  CompatSchema.java            解析 + 校验（失败即丢弃，不落地）
  RuleEngine.java              按优先级合并，逐 key 覆盖
  FeatureKillSwitch.java       功能级关闭（不被规则覆盖）
  QuirkRegistry.java           不可变的「这台设备要什么」
  Compat.java                  进程级入口
  RemoteCompatConfigManager.java  下载 / 校验 / 存 last-good
  diag/Redactor.java           诊断包的红act化（路径 / URI / 长 blob / 行长与总量）
  diag/Diag.java               诊断包：设备签名 + 策略 + GPU 能力 + 帧参数
  format/JpegWalker.java       JPEG 段表（数 APP1/APP2，遇 SOS 停）
  format/LivePhotoXmp.java     实况 XMP 读回（v2 目录 / v1 四字段 / 主图 Length）
  format/Mp4Boxes.java         ISO-BMFF 只认 ftyp（"视频从这里开始吗"）
  format/ContainerInspector.java  写完的文件再查一遍：一个 XMP、长度对得上、ftyp 在算出来的位置
  plan/                        五个不可变计划对象
  policy/                      四个域接口
```

**纯 Java 的那一层**（除 `Compat` / `DeviceSignatureProvider` / `RemoteCompatConfigManager`）不 import android，所以契约测试用 `javac + main()` 就能跑，不需要 `android.jar`，也不需要 CI。

---

## 4. Key 表（也是白名单）

默认值 = **加入这套东西之前的行为**。空配置安装后必须逐字节不变，这是第一个契约测试。

| key | 域 | 类型 | 默认 | 说明 |
|---|---|---|---|---|
| `media.live.primaryLength` | media | enum | `absent` | `absent` = 主图项不写 Length（已验证形状）；`zero` = `Length="0" Padding="0"`（OPPO 自家文件的形状，未在 ColorOS 上验证） |
| `media.live.v1MicroVideo` | media | bool | `false` | 旧版 Google `MicroVideo*` 四字段。所有实测厂商文件都没有 |
| `media.live.filenameMP` | media | bool | `false` | 文件名加 `MP`。1.7.5p 加过，HyperOS 3 因此丢徽标 |
| `media.live.maxClipEdge` | media | int | `1440` | 动图长边上限（4K 素材才用得到第二档） |
| `media.live.codec` | media | enum | `h264` | `h264` / `hevc` |
| `media.live.copyAudio` | media | bool | `false` | 源音轨直通。实测导出均无音轨 |
| `media.live.timestamp` | media | enum | `last_frame` | 尾帧时刻 / 源时刻 |
| `media.uhdr.hdrgmWhere` | media | enum | `gain_xmp` | 1.7.0 的形状（相册能读）；`primary_xmp` 是 1.7.4y 的坏形状；`both` 未验证 |
| `media.uhdr.iso21496` | media | bool | `false` | ISO 21496-1 APP2。写上后小米相册不读了 |
| `media.uhdr.gainFloor` | media | float | `0.8` | 增益地板（档） |
| `media.jpeg.quality` | media | int | `95` | 第一引擎导出质量；fotu 另有 0.98 |
| `media.exif.source` | media | enum | `engine_block` | 两条链共用引擎产出的 Exif 块 |
| `storage.pending` | storage | bool | `true` | IS_PENDING 两段式写入 |
| `storage.dateTaken` | storage | bool | `false` | 写 DATE_TAKEN |
| `storage.widthHeight` | storage | bool | `false` | 写 WIDTH / HEIGHT |
| `storage.mediaScan` | storage | bool | `false` | 额外 scanFile |
| `storage.verify` | storage | bool | `true` | 写入后回读一行，确认真的被索引 |
| `ui.hdrWindow` | ui | bool | `true` | `COLOR_MODE_HDR` |
| `ui.hdrPreview` | ui | bool | `true` | F16 画布副本 |
| `ui.safeInsetAdjustDp` | ui | int | `0` | 安全区内缩微调 |
| `graphics.iirTranspose` | graphics | bool | `true` | 逐位不变的加速；关掉只影响速度 |
| `graphics.bandRows` | graphics | int | `512` | 分带行数（诊断/低内存） |
| `graphics.forceCheckpoint` | graphics | bool | `false` | 强制 checkpoint（省显存，慢） |
| `graphics.minPreviewLongEdge` | graphics | int | `800` | 预览长边下限（≥240） |

**加一个 key 的流程**：`CompatKeys` 加一行 → 在 plan 里读它 → 在 `CompatLivePhotoSpecTest` / `CompatRuleEngineTest` 里断言默认值 → 才允许远程写它。**不要**先加 JSON 再补代码。

---

## 5. 规则文件

```json
{
  "schema": 1,
  "rev": 12,
  "rules": [
    {
      "id": "coloros-live-primary-length",
      "domain": "media",
      "priority": 10,
      "maxBuild": 0,
      "match": { "romFamily": "coloros", "sdk": ">=33" },
      "set": { "media.live.primaryLength": "zero" },
      "why": "ColorOS 自己写 Length=0；待真机取证后再启用"
    }
  ],
  "kill": {
    "live_photo": { "enabled": false, "maxBuild": 900, "reason": "badge regression" }
  }
}
```

### 语义

- **优先级小的先应用**，同一个 key 后应用的赢。相同优先级按 `id` 排序（两次启动必须得到同一结果）。
- `match` 里的字段：`manufacturer / brand / model / device / romFamily / romVersion / soc / gpuVendor / gpuRenderer / driver / formFactor / sdk / build`。
- 文本：精确（忽略大小写）、`A|B`、`~正则`、`*`。数字：`33`、`>=33`、`<16`、`14..16`、`33+`。
- `maxBuild` 到期自动退休 —— **修好根因就让规则自己消失**，不靠人记得删。
- 未知 key / 跨域 key / 坏枚举：**丢那个 key**，不丢整份文件。
- 未知 `match` 字段：**丢整条规则**。一条本想收窄却变成「匹配所有人」的规则，比没有更糟。
- 重复 `id`：保留第一条。
- 上限：64 KB、128 条规则、id ≤64 字符、正则 ≤64 字符。

### 空配置

`compat.json`（仓库根）就是空配置。远程读不到时用它，或干脆用内置默认值。

---

## 6. Kill switch

`kill` 与 `set` 分开，**永远不被规则覆盖**（否则一次回滚会被下一条规则悄悄改回去）。

```json
"kill": { "uhdr": false }
"kill": { "live_photo": { "enabled": false, "maxBuild": 900, "reason": "…" } }
```

代码里查：`Compat.feature("live_photo")`。未知功能恒为 `true` —— 这个开关只能拿掉东西，不能凭空给出东西。

当前可 kill：`live_photo`、`uhdr`、`hdr_preview`、`glow`、`lensfun`、`denoise`、`deconvolution`、`film_strength`、`film_grain_tiles`。

**已接线**：`live_photo`（`attachLiveClip` 第一行；关掉只写静帧，这是文档里的降级，不是失败）、
`hdr_preview`（`ui.hdrPreview` 已接）。
**未接线**（只有默认值 `true`，发 `kill` 不会改变行为）：`uhdr`、`glow`、`lensfun`、`denoise`、
`deconvolution`、`film_strength`、`film_grain_tiles`。**接线前不要在事故里用它们** ——
一个不生效的 kill 开关比没有更糟，因为它会让人以为已经回滚了。

---

## 7. 远程

- 三个端点，顺序与更新检查相同：
  1. `https://update.workshop.skin/compat.json`
  2. `https://cdn.jsdelivr.net/gh/SAINTTaiYi/SpektraLab-Android@master/compat.json`
  3. `https://raw.githubusercontent.com/SAINTTaiYi/SpektraLab-Android/master/compat.json`
- 12 小时一次；失败保留磁盘上的 last-good。
- **校验在存储之前**：解析失败的文件不落盘，不会活过进程。
- **rev 只能前进**：比磁盘上旧的下载被忽略（CDN 边缘滞后不会把修复回滚）。
- 包内没有签名密钥：这份文件不能执行任何东西，只能从 `CompatKeys` 里选值，而每个值都要过类型检查。

---

## 8. 隐私

签名只含：厂商、品牌、型号、device 代号、SDK、ROM 家族/版本、SoC、GPU 名、驱动版本、形态、宽色域标志、app build。

**不含**：Android ID、广告 ID、序列号、IMEI、MAC、账号、位置、文件路径、照片内容、已安装应用列表。

`DeviceSignature.key()` 是这些公开字段的 FNV 哈希，只用于「两条报告是不是同一台机器」，不能反查。

---

## 9. 门禁（没有 CI，这是 owner 的决定）

```bash
bash scripts/check.sh          # audit + 契约测试 + 61 个 shader 编译
bash scripts/check.sh --fast   # 只跑前两项
```

- `scripts/audit.py`：8 条静态规则 + 基线（含新加的 `vendor check in business code = 0`）。
- `tools/contract-tests/run.sh`：纯 Java，**9 个类、253 项断言**（`DiagTest` 92、`FormatContractTest` 53）。
- `scripts/check-shaders.sh`：61 个 `.comp` 必须全部编译；资产里的 `.spv` 不能是孤儿。
  - **不比较 spv 字节**：这套工具链与产出包内二进制的那套在生成器字/装饰顺序上不同（实测 `spk_iir_df_acc` 24,100 字节里差 27 个），字节门禁会天天红。

改 Java 后：`build-dex.sh → build-apk.sh`；改 C++ 后：`build-engine.sh → build-native.sh → build-libs.sh → build-dex.sh → build-apk.sh`。判据永远是**包内** dex / .so 的 sha。

---

## 10. 证据矩阵（当前）

| 能力 | 小米 HyperOS 3 | OPPO ColorOS | vivo OriginOS | 荣耀 MagicOS | 华为 HarmonyOS | 三星 One UI |
|---|---|---|---|---|---|---|
| 实况徽标（相册） | ✅ 860 形状（v1+v2 未隔离） | ✅ 纯 v2（PMA110）；纯 v1 未在该机型验证 | ❓ | ❓ | ❓ | ❓ |
| 实况（微信） | ✅ 860 形状 | ❌ 纯 v2（PMA110 报无） | ❓ | ❓ | ❓ | ❓ |
| Ultra HDR | ✅ gain_xmp | ❓ | ❓ | ❓ | ❓ | ❓ |
| HDR 画布 | ✅ | ❓ | ❓ | ❓ | ❓ | ❓ |
| 相册索引 | ✅ | ❓ | ❓ | ❓ | ❓ | ❓ |
| 分带/checkpoint | ✅ Adreno 825 | ❓ | ❓ | ❓ | ❓ | ❓ |

**❓ 的意思是「没有证据」，不是「应该没问题」。** 一条规则只有在对应格子里有真机文件/截图之后才允许默认开启。

### 已知的硬事实（别再重新推导）

- **`spk_device_caps` 在这台 Adreno 825 上**（2026-11-26 实测）：`api 1.3.284`、
  `VK_KHR_cooperative_matrix` **不暴露**（其余 9 个 watchlist 扩展都在）、`subgroup.size 64`、
  `ops 703`、`shaderFloat64 false`（所以 double-float 技巧只能软件模拟）、`offsetAlign 64`。
  ⇒ 任何「有 cooperative_matrix 就换算法」的规则在这台机上**永远不会触发**；要按扩展写规则，
  必须先看这一行，而不是假设。
- **HyperOS 的版本号不一定在 `DISPLAY` 里**：Redmi 25053RT47C（onyx, SDK 36）实测
  `DISPLAY = "BP2A.250605.031.A3"`（平台构建号）、`INCREMENTAL = "OS3.0.305.0.WOLCNXM"`（ROM 版本）。
  只读 `DISPLAY` 会把它判成 `other`，而 `other` 会让**所有** `romFamily: hyperos` 的规则静默跳过 ——
  这类「匹配不到所以什么都没发生」正是本层最难查的失败。`RomFamily` 现在两个字段都扫（`OS` + 数字），
  真实字符串用例在 `CompatSignatureTest`。
- **`storage.verify` 只记录、不拦截**：回读失败如果抛异常，会把「ROM 晚一拍才建行」变成
  「每张导出都换名重试、再落到 Downloads」——比它要查的 bug 更糟。它查两次（间隔 120 ms），
  写一行 `export-verify row ok · N B · <id>` 或 `no row yet`。判据：导出失败仍然只能由
  `copyInto` / `insert` 触发。
- **脱敏器不许吃掉标识符**：第一份真诊断包回来时 `caps.features` 里有两行是 `<blob>true` ——
  `shaderStorageImageExtendedFormats`(36 字符) 与 `shaderStorageImageWriteWithoutFormat`(38 字符)
  被 `[A-Za-z0-9+/]{32,}` 当成了 base64。**删掉标识符让报告说谎，比它要防的泄漏更糟。**
  现在只认三种：`base64,` 后的载荷、≥32 位的十六进制摘要、以及 ≥40 字符**且含数字或 `+/=`**
  的长串（这套代码里没有这种 camelCase 标识符）。判据：脱敏前后逐行比，字符数不该变。
- **`APP1` 不等于 XMP**：我们的导出是 `Exif APP1 · ICC APP2 · XMP APP1`，数 APP1 会得到 **2**。
  任何「一个 XMP」的检查都必须看 payload 前缀 `http://ns.adobe.com/xap/1.0/\0`。
  `JpegWalker` 只数段、`ContainerInspector` 认前缀 —— 这两件事分开是有意的，合并过一次就写错过。
- **每次实况导出都会自检**（`live-verify ok · shape=v2 (wrote v2) xmp=1 clip@… +… = …`）。`shape` 是从**字节读回来**的
  实际形状（`v2` / `v1` / `both`），与导出日志里的 `[policy|v2|v1|both]`（意图）对照 —— 两者不一致就是 bug。
  它查的是读者要查的四件事，
  失败写进 boot.txt。判据：报「相册没有徽标」时先看这一行，不要先猜。
- **Live Photo 的 860 形状**：XMP 段 **877 字节**，主图项无 Length、无 v1、文件名无 `MP`。夹具 `tools/contract-tests/fixtures/live_xmp_860.bin`，`LivePhotoGoldenTest` 逐字节比对。
- **1.7.5p 的三处改动同时上，HyperOS 3 立刻不认**（相册 + 微信）。回滚三处才恢复，**从未隔离出是哪一处**。所以现在一次只动一个，且必须有厂商覆盖。
- **OPPO 自己的实况文件**：v2、主图 `Length=0 Padding=0`、视频项无 Padding；**没有 v1**。这就是 `zero` 的来源，但它**没有**在 ColorOS 的读取器上验证过。
- **「v1 + v2 同时写」两次失败，已退役**：1.7.5p 在 HyperOS 3 上丢徽标；888 给 ColorOS 加了 v1
  块之后，OnePlus PJZ110（`fired=[live-v1-coloros]`、`v1=true`）在 ColorOS 相册**没有任何徽标**，
  而同一时间 OPPO PMA110（`v1=false`，纯 v2）**有徽标**。两家的原生文件也从不混写。
  ⇒ 一个文件只写一种块，选哪一种是**按 ROM 的实验**，入口在 关于与诊断 → **实况容器**
  （跟随策略 / 只写 v2 / 只写 v1 / 两者都写），导出日志里有 `live-ok … [v2]` / `[v1]` / `[both]`。
  在真机上确认过的那一种，再以「点名设备」的形式写回 `BuiltinRules`。
- **`romFamily` 会漏 OPPO**：PMA110（ColorOS）的 build 字符串里没有 `coloros`，旧 `detect` 答 `other`，
  于是所有 `romFamily: coloros` 的规则静默跳过。现在 `manufacturer/brand == oppo` 也归 `COLOROS`。
- **vivo 的徽标还要自己的签名**（1.7.8gn）：vivo X300 系的单文件实况除了 `GCamera:MotionPhoto="1"` 还带
  `xmlns:VCamera` 三字段（`VMotionPhotoVersion="1"` / `VMotionPhotoSource="1"` / `VMediaKitVersion="1.0.0.9"`）、
  EXIF `UserComment` 的采集状态句（`multi-frame: 1;` / `ispap:1;` / `papproctime:` / `module: photo;`），
  以及 clip 之后一个 `uuid(vivoMediaExtInfo)` 盒（`Item:Length` 把它算进去，`videoOffset = fileSize − Item:Length` 仍成立）。
  只写 Google v2 的 860 形状在一些 vivo ROM 上就是静图。整套是「实况容器」第 5 项
  `vivo / iQOO（VCamera + vivo 尾盒）`，不是默认（单厂证据）。X100 / X200 及更早是 JPG+MP4 双文件
  （`com.android.camera.livephoto` id 配对），单文件怎么写都不认。`RomFamily` 也补了 vivo/iQOO → ORIGINOS
  （原来答 `Other`，所有 `romFamily: originos` 的规则静默跳过）。证据：`docs/VIVO-LIVE-2026-12-19.md`。
- **ColorOS 的实况只写 v1，而且没有 `OpCamera`**：5 个样本（19.3 / 23.9 / 12.4 / 6.2 / 6.2 MB，经微信转发仍能触发）
  **没有一个带 `GCamera:MotionPhoto`**，全靠 `GCamera:MicroVideo="1"` + `MicroVideoOffset`；
  其中 3 个的 `Container` 只列 `Primary + GainMap`（那是超 HDR，与动图无关），2 个根本没有 Container；
  **5/5 连一个 `xmlns:OpCamera` 都没有**。
  ⇒ 网上 `oppo-live-photo-maker` 那份清单（`OpCamera:MotionPhotoOwner=oplus` / `OLivePhotoVersion` /
  `VideoLength` / `EXIF UserComment=Oplus_*` / MPF）**不是 ColorOS 相机写的**；照它改只会离真机更远。
  真正的 ColorOS 形状就是「只写 v1」那一档（关于与诊断 → 实况容器），XMP 里除 `MicroVideo*` 之外什么都不加。
- **不要用「加 v1」去救相册**：888 给 `coloros` / `realmeui` 打开 v1 的结果是 OnePlus PJZ110 相册丢徽标，
  而同一时间纯 v2 的 OPPO PMA110 **有**徽标（889 已撤销那条规则）。ColorOS 既能读纯 v2 也能读纯 v1，
  但**不读两者混写**。所以 `BuiltinRules` 里现在没有 live 规则，默认 = 860 形状。
- **Ultra HDR**：hdrgm 写在**增益图自己的 XMP** 里时小米相册能读；写在主图 XMP + ISO 21496-1 时读不到。
- **相纸 7.03 档**是物理上限，不是参数问题。

---

## 11. 加一条规则的检查表

1. 有**文件或截图**吗？没有就只能进 `docs/compat/` 当示例，不能进 `compat.json`。
2. 只动一个旋钮吗？两个一起动，出事分不清。
3. `match` 里除了 `romFamily` 还有第二个字段吗？（`gpuRenderer` / `sdk` / `soc` 任一）—— 防止 ROM 自报字符串变了就把所有人卷进去。
4. 写了 `maxBuild` 吗？根因修好后它应该自己退休。
5. 默认值改了吗？**默认值只能由「所有厂商都能用」的证据推动**；单厂证据只能写规则。
6. 跑 `bash scripts/check.sh` 了吗？

---

## 12. 排障入口

`/sdcard/Android/media/app.spektralab/boot.txt` 里现在会有：

```
caps {"api":"1.3.284","ext":{"VK_KHR_cooperative_matrix":false,…},"subgroup":{"size":64,…},…}
compat: device: Xiaomi 2410DPN6CC · HyperOS 2.0.6.0 · SDK 36 · Adreno (TM) 825 · phone · 884 key=…
compat rev=12 fired=1 kill: live_photo=off@<=900 | live primary=absent … | uhdr … | graphics … | store … | ui …
compat: fired=[coloros-live-primary-length] notes=[]
compat: gpu: Adreno (TM) 825 Adreno driver=512.800 · compat: no rule fired
compat: remote stored rev=12 rules=3 kills=1
```

设置 → 关于与诊断 → **兼容策略** 一行给出 `rev · 命中条数 · 设备 key`。用户报障时先要这一行。

设置 → 关于与诊断 → **诊断包**：把上面的东西合成一份 6 KB 以内的文本（`SL-DIAG 1`），
**只有一个按钮**：上传 + 显示原文。它由 `Diag` 从类型化字段拼成，`Redactor` 负责把
引擎句子里的路径 / `content://` / `file://` / 长 blob 换成 `<path>`/`<uri>`/`<blob>`，
上传前再用 `Diag.safe()` 复核一遍（不通过就拒绝上传，不冒险）。设备上真机实测：

```
SL-DIAG 1
build=1.7.6o (886)
key=a6a38e4a891ea7a5
device=Xiaomi 25053RT47C · HyperOS 3.0.305.0 · SDK 36 · phone · wide gamut
gpu=Adreno (TM) 825 (Adreno) driver=512.800.71
soc=QTI/qcom
policy=rev=0 fired=0 kill: none
plan.live=primary=absent v1=false mp=false edge=1440 codec=h264 audio=false ts=last_frame
plan.uhdr=hdrgm=gain_xmp iso=false floor=0.8
plan.graphics=transpose=true band=512 checkpoint=false preview>=800
plan.store=pending=true dateTaken=false wh=false scan=false verify=true
plan.ui=hdrWindow=true hdrPreview=true inset+=0
fired=compat: no rule fired
caps.api=1.3.284
caps.ext.VK_KHR_cooperative_matrix=false
caps.features.shaderStorageImageExtendedFormats=true
caps.subgroup.size=64
caps.limits.offsetAlign=64
frame=5164x3873 preview=1664 engine=spk film=fujifilm_c200 paper=__scan__ gate=135
```

**为什么是每片一行而不是一坨 JSON**：`spk_device_caps` 是 864 个字符，而单行上限 400 ——
把它写成一个字段会把 `subgroup` 和 `limits` **静默截掉**，正好是图形报障最需要的两段。
`plan` 同理（六个域已经 ~350 字符，再加一个域就超）。所以 `Diag` 把两个对象都按叶子拆行：
一行一个事实、可 grep、不会被从中间截断。

---

## 13. 阶段状态

| 阶段 | 内容 | 状态 |
|---|---|---|
| 0 | 审计、证据、设计 | ✅ |
| 1 | 签名 / 白名单 / 规则 / kill / 远程 / 计划对象 / 本地门禁 / Live Photo 回退 | ✅ 本次 |
| 2 | `spk_device_caps`（扩展/feature 列表）+ 帧统计 + 诊断包 | ✅ 本次（884） |
| 3 | 格式契约测试（容器逐字节、坏文件语料） | ✅ 本次（884，MediaStore 探针并入阶段 4） |
| 4 | 云真机脚本（Firebase / 自有 Termux 农场） | 🟡 `scripts/cloud/`（README + preflight + farm；本机无 adb，**未验证**） |
| 5 | 把 Live Photo / Ultra HDR / MediaStore 真正接到 plan 上 | 🟡 Live Photo（XMP 形状 + kill）、graphics env、`ui.hdr*`、`previewEdge`、**`storage.*` 五个** 已接；`media.uhdr.*` / `media.jpeg.quality` / `media.exif.source` 仍只有默认值 |

**阶段 1 已接线的点**（其余 key 只有默认值，等阶段 5）：

- `MainActivity.onCreate` → `Compat.install(this)`
- `ensureEngine` → `Compat.applyGraphicsEnv()`（IIR 转置 / checkpoint / 分带行数）+ 建完引擎 `Compat.attachGpu(...)`
- `hdrPreviewWanted()` / `applyWindowColorMode()` → `ui.hdrPreview` / `ui.hdrWindow`
- `attachLiveClip` → `Compat.livePhoto()` → `MotionPhoto.segment(len, ts, spec)`
- `previewEdge()` → `graphics.minPreviewLongEdge`
- `ensureEngine` → `Compat.attachCaps(engine.deviceCaps())` + 一行 `caps {…}` 进 boot.txt
- `writeExportFile` → `storage.pending`（IS_PENDING）/ `dateTaken`（列）/ `widthHeight`（解码边界）/
  `mediaScan`（扫描广播）/ `verify`（回读 SIZE，**只记录不拦截**）。默认值与加层前逐字节相同
- 设置 → 关于与诊断 → 兼容策略一行 / **诊断包**一行

---

## 14. 明确不做

- **不做** Kotlin / Gradle / 新运行时（owner 决定：不加新语言）。
- **不做** 图片相似度门禁（不同 GPU 的舍入会让它长期假红）；像素回归用引擎自己的 FNV（`fx_test` / `tier_dump` / `ckptframe`）。
- **不做** 远程改胶片/相纸/色彩参数。那会让同一张照片因服务器配置而变色，无法审计。
- **不做** 用「限制尺寸 / 降采样 / 拒绝大图」换能跑。
