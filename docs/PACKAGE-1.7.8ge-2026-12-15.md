# SpektraLab 1.7.8ge（1112）· 去掉 FOTUFILM / 冲印 面板底部那行小字

## 改动

`MainActivity.buildFotuPanel()`（fotuBody / 面板构造处）：

- 删掉 `note` TextView（「fotufilm 引擎：CPU 渲染。拖动时先出小图，松手后出全尺寸。片边与日期是 SpektraLab 引擎专属；构图两个引擎都有。」）
  及其 `setPadding` / `panel.addView(note)`。
- 它原本在 8 页共用的 `CappedScroll` **外面**，所以每一页都显示；不是控件，删掉后那 4+6 dp 留白也一并没了，
  滚动区多出约 30 dp。
- `tools/i18n/en.tsv` 里的两条旧键（133/134）留作数据，不再有代码引用。

## 验证

- `d8` 编译通过；打包后 dex 内已无该串（`old note string present: False`）。
- audit 489<490、契约 19/19、12 库闭合、67 SPIR-V、v2+v3、16 KiB。
- 只改 Java。

## 包

`/sdcard/Download/SpektraLab-1.7.8ge-arm64-v8a.apk` = `SpektraLab-dev.apk`
**31,321,185 B**，SHA-256 `d84cbdf010cba6fe43c9a5bf38bd03181fb5242cd906c4bb57b925ecaec047b5`
**1112 / 1.7.8ge**；dex 2,407,616 B `dd196213b7edb88e55b4359753ff446d`（= `app/build/dex`）。
`delta-bases/1.7.8ge.apk` 已归档，Download 的 gd 副本已删。

## 未验 / 待定

- 真机：面板高度变化（滚动区多 30 dp）、各页底部留白观感。
- 上一轮「导出 22 MB」的档位问题（fotu q98 4:4:4 → 建议 0.95 = SPK 同档 12.6 MB）还没动，等一句话。
