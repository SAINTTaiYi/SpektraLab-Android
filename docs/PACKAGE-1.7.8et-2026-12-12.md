# 1.7.8et / 1075 — 崩溃是我造成的（settleDead 在导出线程）+ 「冲印前」被当成参考

## 一、SL-261212-35A8 的崩溃：我的补丁

```
thread=SpektraLab-spk-export
android.view.ViewRootImpl$CalledFromWrongThreadException:
  Only the original thread that created a view hierarchy can touch its views.
  at android.view.View.requestLayout(...)
  at app.spektralab.ExportSheetV6.settleDead(ExportSheetV6.java:1696)
  at app.spektralab.MainActivity.lambda$exportImage$804(MainActivity.java:53155)
exit: reason=4 (Java crash)
```

1.7.8er 我给「失败要显示在面板上」加了 `exportSheet.settleDead(...)`，但这两处都在
**`SpektraLab-spk-export` 线程**里（`exportImage` 的 catch 与「内容自检未通过」分支）。
`settleDead` 会 `requestLayout` ⇒ `CalledFromWrongThreadException` ⇒ **每一次失败的导出都把进程打掉**。
这跟记忆 613 那条一模一样：任何在 catch 里跑的「自愈」都要先问它在哪个线程。

**改**：两处都改成 `runOnUiThread(() -> { … settleDead(why) … })`。

## 二、为什么导出被判坏：画布在「冲印前」

两次判坏的四个数字完全一致：

| ref | NCC | gap | 画布状态 |
|---|---|---|---|
| SL-261212-6A16 | 0.749 | 15.9 | 截图右上角「冲印前」 |
| SL-261212-35A8 | （同一路径） | | 同上 |

`exportMatchesCanvas` 拿 `lastRenderedBitmap` 当参考。开「冲印前」时画布显示的是**未冲印的原图**，
而成片是**冲印后的画面** —— 两者 NCC 0.75、meanGap 15.9，正好卡在 `gap > 15.0` 这条线上。
文件是对的，被删了；删了再重试，还是这张参考，于是再删。

**改**：导出开始时抓 `final boolean refIsOriginal = showingOriginal;`，
为真时像素自检直接返回「不知道」（与 `pfFramedExport` / 批量同一条原则），日志里的 `ref=` 会写 `original`。

## 三、引擎侧已排除

同一张真照片（`Pictures/QQ/DSC02895.jpg`，5456×3632）在本机（Adreno 740，128 MiB）跑：

```
no crop : full 5456x3632  stripe_permille=1008
crop    : full 4848x3632  stripe_permille=1017   ← 两次一致
```

条纹正常（判坏线 3500），裁切后的 19.8 MP 全尺寸渲染可完成。
出现过的 `Vulkan upload failed (VkResult -4, DEVICE_LOST)` 是**瞬时**（与 App 的导出抢 GPU 时），
连续两次重跑都干净 —— 不是引擎的确定性缺陷。

所以 20 MP 导出的 21 秒是**真耗时**，不是卡死。

## 四、验证

- `build-dex.sh` 零错误；`classes.dex` 2,289,652 B `34753550619dc68ff860036d707d6e98`（与包内一致）。
- `scripts/audit.py` 488 < 490；`tools/contract-tests/run.sh` 19 passed / 0 failed。
- 包内 `libspektrafilm_engine.so` 仍是 `49dde6be…`（只改 Java）。

## 五、交付（本地，未 push、未发版）

`/sdcard/Download/SpektraLab-1.7.8et-arm64-v8a.apk` = `SpektraLab-dev.apk`，**30,931,923 B**，
SHA-256 `1f659ada01a5d73b05f0b1bb068bb929430f882d3e509748ca16b8a5d75186f5`，
versionCode **1075** / 1.7.8et，v2+v3（可覆盖 1071–1074）。

## 六、这一版对用户的四个现象

| 现象 | 状态 |
|---|---|
| 「导不出」 | 判坏不再发生在「冲印前」，文件不再被删 |
| 「缩略图跟导出的不是同一张」 | 单张导出的名字改成画布当前帧（1.7.8es），内容本来就是它 |
| 「进度反复跑」 | 判坏不再触发，重试就不会重来 |
| 「取消按不掉 / 卡死」 | 失败不再崩进程；面板由 UI 线程自己收尾 |
