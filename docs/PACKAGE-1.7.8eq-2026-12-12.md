# 1.7.8eq / 1072 — 自检拿「不同取景框」硬比，删掉正确文件（SL-261212-6A16）

## 现场（1.7.8ep，Adreno 740，4948 行日志）

```
14:49:31.200 strength | a rebate/frame, or a crop/turn, is on at 4848x3632 -- exported at full strength
14:49:41.404 export | landed pictures content://media/external/images/media/1000053107 SpektraLab_1797086981244.jpg
14:49:42.420 export-corrupt | canvas NCC 0.749 gap 15.9 rows -1 at 4848x3632 tier=full overscan=false ref=print — retrying
14:49:42.460 heal | export-corrupt x1: second attempt on a fresh session (nothing to borrow)
```

- `ref=print` ⇒ 1.7.8eo 的「参考要不要稀释」修复是对的，没有再把参考混一遍。
- `NCC 0.749` 是关键字：**NCC 对整体亮度不敏感**，两张同一画面的图不会因为 6 % 的亮度差掉到 0.75；只有**取景框不同**才会。
- 源 `5456×3632`，`geometry_crop_w = 0.888536` ⇒ 导出是**裁切后**的 `4848×3632`（比例 1.335）；
  而 `lastRenderedBitmap` 是**裁切前**渲染的（比例 1.502）。
  `exportMatchesCanvas` 用**文件**的宽高比建 `48×gh`，再把画布硬缩进同一个框 ⇒ 特征整体横移 11 % ⇒
  `NCC 0.75`、`gap 15.9 > 15.0` ⇒ 判坏 ⇒ 删 ⇒ 重试（同一条路，`tier=full` 借用不到画布会话）⇒ 再删。

## 用户看到的四件事，同一根

| 现象 | 机制 |
|---|---|
| 「导不出」 | 文件写成功了（`recordExport` 在相册行写成功**之后**才记），随即被自检删掉；`album: listed 123` 张数一直不变 |
| 「缩略图跟导出的不是同一张」 | 参考位图与导出帧不同源（一个是裁切前/另一帧，一个是本次导出） |
| 「进度条反复跑了四五次」 | 每次判坏 → 重试 → 进度从头走 |
| 「取消按不掉」 | 重试是重新发起一次 `exportImage`，它不看取消标志；`showErrorDialog` 又是 Activity 对话框，被压在导出面板背后，所以只剩面板停在「冲印中 / 正在停止…」 |

## 改法

`MainActivity.java` 新增 `static boolean sameFraming(int fw, int fh, int cw, int ch)`：
`|fw/fh ÷ cw/ch − 1| <= 0.02`。`exportMatchesCanvas` 在解码成品之后先判取景框，
不一致就 `return {-1, -1}` —— **不知道不等于有罪**（与这条自检一贯的「读不出就返回 −1」一致）。
2 % 是任何片门的一个裁切步，也是任何重采样能动到的比例偏差的两个数量级之上；片边/画框两边一起变，不受影响。

## 验证

`~/spk-debug/framing/FramingProbe.java`（`app_process` + **包内** `classes.dex`）：

```
A crop 4848x3632 vs canvas 5456x3632 -> false   ← 这次现场，从「判坏」变「不下结论」
B preview 5456x3632 vs 2048x1363     -> true    ← 正常预览/全尺寸比较不受影响
C same size                          -> true
D rebate grows both sides (1.4%)      -> true    ← 片边画布仍然可比
E 4:3 vs 3:2                          -> false
F zero dims                           -> false
```

- `scripts/audit.py` 9 条全绿（swallowed 487 < 490）
- `tools/contract-tests/run.sh` **19 passed / 0 failed**
- `check-libs.py` 11 库全部 DT_NEEDED 解析
- 包内 `classes.dex` `60c8cc23926fd39fe518ff76b564f1cc`；`libspektrafilm_engine.so` `49dde6be…`（与 1071 相同）

## 交付（**本地，未 push、未发版**）

`/sdcard/Download/SpektraLab-1.7.8eq-arm64-v8a.apk` = `SpektraLab-dev.apk`，**30,927,827 B**，
SHA-256 `0ecad958379ec4ce207f8acccb23bb605253880e1c54c1e457efe0bd54f060a8`，
versionCode **1072** / 1.7.8eq，v2+v3 证书 `ecb8a401…`。

## 根上还没修

`lastRenderedBitmap` 仍然可能是裁切前 / 另一帧的位图（这一版只是让「比不了的时候不杀文件」）；
`recordExport` 记的 `sourceUri` 也可能是画布那张而不是被导出的那张。
要彻底对齐，需要给画布位图绑一个 key（uri + 裁切 + 旋转），导出时核对同一把 key。
