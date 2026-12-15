# SpektraLab 1.7.8gk / 1118（2026-12-15 20:45，本地，未发版）

## 今天 D1 报错盘点（ts >= 1797264000000，2026-12-15 本地）
- error 22 行 / 17 号；crash 13 / 13；native-crash 4 / 4；boot 3349 / 796 号。
- 12-15 晚间新报 **SL-261215-E9C0**（1.7.8fv/1103，Adreno 830）：
  `渲染失败 E-9000 · spk_reprint failed (-5): overscan: the negative does not match this pipeline's overscan layout`
  现场：NIKON_A194942.NEF（6064×4040），Kodak Ektachrome E100 2（反转 → scan_film=true），
  Fujifilm Crystal Archive Type II，135 片边开启，live tier edge 1680（画布 1756×1622）。
  拖「显影耗尽(developer_depletion)」滑杆，每次 `spk_reprint` 约 40–60 ms 就失败（18 次 / 1.1 s），
  松手后 `renderImage` 再失败一次，弹 E-9000。
- 其余今天错误分类：
  - **已修**：DNG JPEG XL（1.7.8gh/1115，SL-261215-1CC3，E-1109/第二引擎解不了）、
    `pixel copy incomplete`（1.7.8fv/1103）、`Canvas recycled bitmap`（1.7.8fn/1095）。
  - **环境/旧版**：E-1005 no Vulkan（Xiaomi 2206123SC，1.7.8fv；1.7.4t 旧版同）、
    E-1110 Samsung Galaxy S25 Ultra（LibRaw 没收录，同 1.7.8fv）、
    照片已不可访问（全 1.6.0f/t 旧版）、1.6.2m/1.7.4t native-crash、老版 OOM/ANR。
  - **本版修**：E9C0（下）、非照片文件导入（`.docx` SL-261215-9B62 / `.mp4` F673、E652）、
    liveParamEdge 污染（canvas 一直停在拖动档位 1680，释放精修 1792/1920 不生效）。

## 1. E9C0 根因证据（代码 + 日志）
- `render_tier` 在 `negative_for` 之后调用
  `pipeline->set_overscan_frame(state.overscan_frame_w, state.overscan_frame_h)`，
  注释明确是给「缓存的 negative」用（rebuild 后的新 pipeline 自己没 lay out 过）。
- `set_overscan_frame`：`if (!overscan_wanted() || frame_w == 0 || frame_h == 0) return true;`
  —— **帧尺寸为 0 时静默返回成功，pipeline 的 overscan_ 仍是 invalid**。
- 打印侧第一关 `node_overscan_film_present`：
  `if (!overscan_.valid || in.w != overscan_.canvas_w || row0 + in.h > overscan_.canvas_h)`
  → 正是日志里的句子（全树唯一出处，overscan.cpp:3048）。
- 日志里每次失败只有 40–60 ms（对比本机同引擎实测：新显影一次 250 ms，命中缓存 reprint 40 ms），
  说明 `negative_for` 走了缓存负片（has_negative=true），随后 print 首关因 layout 无效/不符失败。
- 本地复现尝试（`~/spk-debug/ovsrepro/ovs_repro2`）：用真引擎 `b63ac969…` 按 app 顺序
  open(7 键) → 110 键全量 delta → reprint → scene_latitude 4 键 → exposure → deferred →
  developer_depletion(0.55/0.75)；另加 app_params_clean 的 99 键值、scan_film、135 片边、
  scene_latitude_active=true/实测膝点等，均 **未复现**（每次 dd 都是 `invalidated: shoot`，
  且 250 ms 重新显影成功）。⇒ 触发该缓存状态的精确条件没在本地找到，修复做成**自愈**：

## 2. 引擎修复（`SpektraLab-android-adreno/engine`）
- `pipeline.hpp`：新增 `bool overscan_fits(const Image& negative) const;`
- `overscan.cpp`：`overscan_fits` = 无 overscan 恒 true；否则要求
  `overscan_.valid && negative.w==canvas_w && negative.h==canvas_h`。
- `engine.cpp` `render_tier`：`negative_for` + `set_overscan_frame` 之后，若
  `use_reprint && had_negative && !pipeline->overscan_fits(negative)`：
  丢掉该 tier 的缓存负片和 stage cache，把 `had_negative=false`，
  `error.clear()`，再调一次 `negative_for` + `set_overscan_frame`（新显影确定性，同图同像素）。
- 无变化路径零影响：帧尺寸匹配（或 overscan 关）时 `overscan_fits` 为 true，不进重试。
- **包内引擎**：3,039,928 B，md5 `7d48ae1f9ea0e008c577a6477cd51a61`（旧 `b63ac969…` = 3,039,080 B）。
- **Z50 金标**：`913ed9890ef57520`，mean 77.03/90.02/86.64（新 .so 通过）。
- 原 E9C0 探针 `ovs_repro2` 用新 .so 重跑，全部成功（dd reprint 287–313 ms，1756×1622）。

## 3. Java 修复（两树 `MainActivity.java` md5 `d878c4371027f54ab2f632938e6d5606`）
- `applyParamsTo` 新增 7 参重载（最后一个 `keepEngineEdge`）：
  - `statedEdge = longEdge`；仅当 `longEdge <= 0` 且 main session 且 liveParamEdge>0 才回落 liveParamEdge。
    ⇒ liveParamEdge 不再覆盖 `renderImage(1792/1920)`（日志实锤：draw 写 long=1920/1792 而
    engine 实际全是 1680，画布恒 1756×1622）。
  - `keepEngineEdge=true`（货架卡片）：kv **不带** preview_long_edge，不把 live tier 冲掉。
  - `renderStockThumbnail` 改为 `applyParamsTo(session, stock, cardPaper, 0, previewSpace, false, true)`。
  - `loadImageFor` 重置 `liveParamEdge = 0`（换图不再继承上一张的拖动 edge）。
- 非照片导入拦截：`SourceInspection` 新增 `notPhoto`；`obviousNonPhoto(uri,name)` 按扩展名 + MIME 判定
  `.mp4/.mov/.mkv/.avi/...`、`.docx/.doc/.xlsx/.pdf/.txt/.zip/.apk/.mp3/...` 及 `video/*`、`audio/*`、
  `application/pdf|zip|msword|vnd.openxmlformats*`；`loadImageFor` 给出
  `Lang.f("这不是照片：%s（请选择照片或 RAW 文件）", kind)`，不进解码器。
  两树 `tools/i18n/en.tsv` 追加对应英文（md5 `a8efeb3f0066bce7ce5c7a3c970c7aea`）。

## 4. 门禁
- `scripts/audit.py`：全绿，swallowed 489/490；`tools/contract-tests/run.sh`：19/19。
- check-libs 12 库全解析、16 KiB LOAD、67 SPIR-V、zipalign -c -P 16 4、apksigner verify（构建脚本内）。
- 包内 `classes.dex` md5 = 构建 dex md5 `03dee6fcc60e8afb5d48d70fc786bcea`（2,429,992 B）；
  包内 engine md5 `7d48ae1f9ea0e008c577a6477cd51a61`。

## 5. 交付（本地；未发版、未 push）
- `/sdcard/Download/SpektraLab-1.7.8gk-arm64-v8a.apk` = `/sdcard/Download/SpektraLab-dev.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **31,915,105 B**，SHA-256 **`9e478dbb190f468c37aab78e950773b16176ae3cec5d48422216a709d06c724d`**
- versionCode **1118** / versionName **1.7.8gk**（ApkInfo 读包确认）；v2+v3 证书 `ecb8a401…`（可覆盖 1117）
- `~/spk-debug/delta-bases/1.7.8gk.apk` 已归档；旧 1.7.8gj 版本化 APK 已从 Download 删除
- 两棵树 AndroidManifest 均 1118 / 1.7.8gk

## 6. 边界 / 未验
- 未装真机（无 adb）：E9C0 自愈在真机上的触发与否无法直接确认；本次未能本地复现 E9C0，
  修法是把「缓存负片与当前 pipeline 的 overscan layout 不匹配」从硬错误改成自动重显影。
- liveParamEdge 修正后，释放精修会真正按 previewEdge(1792/1920) 渲染（首次会重置 live tier、
  重新显影一次），真机观感/耗时未验；`interactiveEdge` 拖动档位逻辑未动。
- 非照片拦截只按名字/MIME，不嗅探字节；`.heic.raw/.iiq/.mos` 仍走旧 E-1107 分支。
