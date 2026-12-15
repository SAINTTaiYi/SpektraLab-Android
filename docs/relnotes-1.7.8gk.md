## SpektraLab 1.7.8gk / versionCode 1118

自 **v1.7.8fv (1103)** 以来的修复、优化与新增。安装前请核对 sha256。

- APK（arm64-v8a）：**31,915,105 B**
- SHA-256：`9e478dbb190f468c37aab78e950773b16176ae3cec5d48422216a709d06c724d`
- 差分补丁：`patch_1103_to_1118.hdiff` 等（从最近归档的多个基座生成；1103 及附近版本走增量，过旧的版本自动回退完整包）

### 修复

- **反转片 + 片边 E-9000**（SL-261215-E9C0）：缓存负片与当前 overscan 布局不匹配时 `spk_reprint` 失败（`the negative does not match this pipeline's overscan layout`）。引擎新增 `Pipeline::overscan_fits()`，在 `render_tier` 中检测到不匹配就丢弃该缓存负片并重建重试；Z50 金标不变。
- **改参数不出图 / 第二次改参数没反应**（SL-261215-1FFB）：渲染进行期间 `liveWanted` 与松手精修被直接丢弃；现在入队保留重试，松手精修延迟到渲染空闲。live 位图池（busy/free/orphans）加 `livePoolLock`，UI 回调整体 try/catch。
- **拖过参数后新照片仍按拖动档位渲染**：`applyParamsTo` 的 `liveParamEdge` 污染 `preview_long_edge`，导致 1792/1920 渲染与货架卡片都被钉在 1680。现在只有「目标就是当前会话且调用方没给长边」才回落，货架卡片明确不发送该键。
- **导入非照片**（SL-261215-9B62 / F673 / E652）：`.docx` / `.mp4` 等被系统选择器误交进来时直接报 E-1107 / E-9000。现在按扩展名与 MIME 前置拦截，提示「这不是照片」。
- **创意工坊对比图 / 卡片封面整片纯黄**（1108–1111）：没有成片时用 `gradeMatrix` 猜色，`tempK=10.4` 让蓝增益变负变纯黄。现在改用本机现冲缓存，九个数按各自量纲存储；Worker schema 放宽到控件真实范围（曝光 ±4、颗粒 0–2、光晕 0–4）。
- **fotufilm 解不了三星 DNG 1.7 JPEG XL**（SL-261215-1CC3，1.7.8gh/1115）：第二引擎内嵌的 LibRaw 0.22.2 只有 placeholder。宿主加入上游 `RawDecode.cpp` 同源的 `fh_decode_raw_jxl`（pin 上游 822112e），仅当 Compression=52546 时启用；4000×3000 8.7 s / 8160×6120 30.5 s，JPEG 与 NEF 回归逐像素相同。
- **LibRaw 0.22.2 X-Trans 发丝**（1.7.8fy/1106）：升级 0.22.3，修掉每 496 行一条插值残线（Fuji RAF 0.21 % 像素变化、max 22）。
- **胶片搜索别名**（1.7.8fz/1107）：Harman Phoenix 200（红凤凰）一直在片库却搜不到；别名目标未归一化导致炮塔 / 全能 / 5219 全失效，现已修正并收窄前缀匹配。

### 优化

- **设置页滚动手感**（1.7.8gg/1114）：惯性从 ValueAnimator 改为 Choreographer 墙钟驱动，松手不再立刻停住；AOSP 同款 fling 曲线与橡皮筋。
- **更新弹窗**：无可用增量包时说明原因（版本较旧 / 未归档 / 服务端暂无），不再写「跨多版本直下」。差分通道支持最多 40 个归档基座，小步更新保持 MB 级。
- **预设九个数**：按控件真实范围保存与比较，不再被 schema 夹掉。
- **fotufilm / 冲印面板**：去掉底部那行说明小字，滚动区多出约 30 dp。

### 新增

- **胶片货架分类与搜索**（1.7.8fx / fz）：新增「常用」「收藏」页签；搜索支持品牌、型号、乳剂代号（5203/5207/5219…）与中文别称。
- **胶卷管理**（1.7.8gj/1117）：相册首页长按 02 胶卷分类可改分组或删除整卷；卷内长按多选删除照片（导出文件走 MediaStore + 文件双重删除）。

### 包内变化（相对 1.7.8fv）

- `libspektrafilm_engine.so`（E-9000 布局自愈）
- `libfotufilmhost.so` / `libfotufilm_jni.so`（fotufilm DNG JPEG XL）
- `libraw.so` / `libraw_r.so`（LibRaw 0.22.3）
- `assets/pack-fotu.lz`、`assets/fotufilm/assets.id`、`assets/i18n/en.tsv`
- `classes.dex`、`AndroidManifest.xml`（上述全部 Java 改动）
- 签名证书不变（可覆盖安装）。
