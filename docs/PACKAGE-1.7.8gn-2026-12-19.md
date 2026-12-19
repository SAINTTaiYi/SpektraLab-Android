# SpektraLab 1.7.8gn（1121）· vivo 实况徽标：VCamera 方言 + vivoMediaExtInfo 尾盒

本地交付，**未发版、未 push、未装真机**。只改 Java + 文档 + AndroidManifest，没有 C++ / shader 改动。
证据与调研见 `docs/VIVO-LIVE-2026-12-19.md`。

## 一、修了什么

1. **`RomFamily.detect` 补 vivo / iQOO 兜底** —— 原来只有 build 字符串里出现
   `OriginOS` 才判 ORIGINOS，vivo 的 build 通常只写 `vivo` → `Other` → 所有
   `romFamily: originos` 的规则静默跳过（D1：V2366GA / V2419A / V2324A /
   V2359A / V2354A 全是 `Other`、`fired=0`）。现在 manufacturer/brand 是
   `vivo` / `iqoo` 就返回 ORIGINOS（同 OPPO 的 manufacturer 兜底）。
2. **`LivePhotoSpec` 增加 vivo 单文件方言**
   - 新字段 `vivoCamera`（默认 false，构造器重载带默认值，`withBlock` /
     `withOplus` 保留它）。
   - 新常量 `VIVO_NATIVE`：primary 无 Length/Padding，v2 块，maxClipEdge 1440，
     h264，audio/silent，mpf=false，standard header，first keyframe。
   - 新常量 `VIVO_USER_COMMENT`：vivo 相机的采集状态句（`multi-frame: 1;`、
     `ispap:1;`、`papproctime:`、`module: photo;`），EXIF UserComment 按
     `withUserComment` 写入。
3. **`LivePhotoXmp.segment`：v2 块 timestamp 之后写 `xmlns:VCamera` 及
   `VCamera:VMotionPhotoVersion="1"` / `VMotionPhotoSource="1"` /
   `VMediaKitVersion="1.0.0.9"`。
4. **新 `compat/format/VivoExtInfo`** —— vivo 的 terminal `uuid` 盒（16 字节
   user type `vivoMediaExtInfo`，payload `vivo` + JSON + JSON 长度 + `cameralbum!`
   + 47 字节尾记录 + 11 字节签名）。默认 id `motionphoto00010001000000000`，
   JSON version 2203（vivo Gallery 11.0.6.9 的默认值），盒长 = 90 + JSON 长度。
5. **`LivePhotoAssembler` 接 vivo 尾盒** —— `spec.vivoCamera` 时在 clip 后追加
   该盒，并把 XMP 的 `Item:Length` 用 `clip + 盒` 的总长（`Result.clipLength`
   新字段）。其它形状逐字节不变（没有 tail 时 `clipLength == clip.length`）。
6. **`MainActivity`：「实况容器」加第 5 项** `vivo / iQOO（VCamera + vivo 尾盒）`
   → `liveSpecForExport()` 的 case 4 → `VIVO_NATIVE`；`live-verify` 的
   `ContainerInspector.inspect(out, ...)` 改用 `assembled.clipLength`。
7. **`tools/contract-tests/tests/VivoDialectTest.java`（34 项）** + `run.sh`
   登记；`CompatLivePhotoSpecTest` 的默认 describe 仍一致（新 `vivo=false`）。
8. `docs/COMPATIBILITY_PLAYBOOK.md` 加入 vivo 一条硬事实。

## 二、没做 / 边界

- 默认仍是 `KNOWN_GOOD_860`，**没有加 BuiltinRules 规则**：单厂证据只能写成
  选项（PLAYBOOK 的加规则检查表），等真机回报。
- X100 / X200 及更早的 vivo 原生实况是 **JPG+MP4 双文件**（28 字符 livephoto id
  配对）；单文件写得再像也不会被这些 ROM 认。这两代先如实说「拿不到徽标」，
  不要用「改好了」去盖。
- 没有真机：这一版只验了字节布局与 `ContainerInspector` 的 `shape=v2`。
- 没改 `filenameSuffixMP`（仍无消费者）—— 这是另一只旋钮，按「一次只动一个」放着。

## 三、门禁

| 项 | 结果 |
|---|---|
| `bash app/build/build-dex.sh` | 全树 javac + d8 → `classes.dex` **2,435,808 B** md5 `094eab23383b1308ac22eac35485b79c` |
| `bash build-apk.sh` | 通过：check-libs 12 库、67 SPIR-V、16 KiB 对齐、apksigner verify |
| `bash scripts/check.sh --fast` | swallowed 489/490、contract-tests **20 passed**（+VivoDialectTest）、all gates green |
| 两树 | `MainActivity.java 8d3ed2203efade7f4db04eded39b290e`；`LivePhotoSpec.java 841da2530bdc791c7abbbfc4d4572f69`；`LivePhotoXmp.java 3ffe8b874fede4e24245fbefdf328413`；`LivePhotoAssembler.java 97137630750bffc5562351da827783fd`；`RomFamily.java f7460a12be57410db9d2ad9253934428`；`VivoExtInfo.java 49d1444b17ed62ca6fb7bedeb07fb3e4` |

## 四、交付（本地）

- `~/SpektraLab-apk/app/build/SpektraLab-complete.apk` = `/sdcard/Download/SpektraLab-dev.apk`
  = `/sdcard/Download/SpektraLab-1.7.8gn-arm64-v8a.apk`
- **31,919,201 B**，SHA-256 **`5f616bb9f676bd8b3c52086e65c118083cd4659c06db359b11944a2363937996`**
- delta base 归档：`~/spk-debug/delta-bases/1.7.8gn.apk`
- versionCode **1121**，versionName **1.7.8gn**
