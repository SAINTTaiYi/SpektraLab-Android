# 1.7.8er / 1073 — 单张导出导的是画布那张，不是面板选的那张（SL-261212-6A16）

## 一、1.7.8eq 修的是哪一半（不够）

1.7.8eq 加的 `sameFraming()` 只让「参考位图与成品取景框不同」时**不下判决**，也就是**不再删掉正确文件**。
它没有改变「导出渲染的是谁」——所以用户看到的仍然是：面板列 `mmexport1796767141681.jpg`、
编辑器左下角写着 `DSC02895.jpg`、进度 100 % 卡在「冲印中」。用户原话「你修了个啥」，成立。

## 二、真正的根（代码可证）

`startSheetExport(... batch=false ...)` 原来只做了一件事：

```java
exportSheetKey = keys.isEmpty() ? null : keys.get(0);   // 记下来
...
exportImage(format, size, new SheetWrite());            // 直接导
```

`exportImage` 渲染的是 `sourceUri`——**画布当前帧**，从头到尾没有人去打开 `exportSheetKey` 指的那张。
所以单张导出 = 导出画布那张；面板里的选择只影响 `lastExportKey()`。
`recordExport` 随后把画布那张的 uri 记进 5 个字段（`02 按胶卷` / 预设 sample 也跟着错）。

这也解释了 1.7.8eq 里 `NCC 0.749` 的另一半：面板选的源 `5456×3632` 经 `geometry_crop_w=0.8885`
裁成 `4848×3632`，而画布参考当时是未裁切那张（`1.502`）——**两者本来就不是同一张照片**。

## 三、改了什么

1. **单张导出先打开面板指定的那张**，与批量完全一致：`requestFrameOpen(new FrameOpen(pick.uri, pick, pick.look, 0, cb))`，
   回调里核对 `canvasFrame == pick && canvasOwnsSelection()` 后才 `exportImage(...)`；
   失败就把面板 `settleDead`，不会把「照片尚未就绪」吞掉。
   **面板选的就是画布那张时不做任何重开**，点击手感不变。
2. **失败必须到面板上**：catch 分支与「内容自检未通过」分支都先 `exportSheet.settleDead(...)`。
   原来只调 `showErrorDialog`——那是 Activity 对话框，被压在导出面板（另一个 Dialog）背后，
   用户只看到 100 %、「冲印中」、按钮变成「正在停止…」，取消也无处可施。

## 四、验证

- `build-dex.sh` 零错误；`classes.dex` 2,288,792 B `fed12c78c9771beb0873ee030a1be595`；
  包内可 `strings` 到 `export:open-sheet-pick`（新分支确实编进去了）。
- `scripts/audit.py` 488 < 490；`tools/contract-tests/run.sh` 19 passed / 0 failed。
- 包内 `classes.dex` 与 build 目录一致；`libspektrafilm_engine.so` 仍是 `49dde6be…`（只改 Java）。
- **未装真机**：`requestFrameOpen` 是异步的，这条路径只能靠真机点一次确认。

## 五、交付（本地，未 push、未发版）

`/sdcard/Download/SpektraLab-1.7.8er-arm64-v8a.apk` = `SpektraLab-dev.apk`，**30,931,923 B**，
SHA-256 `ff3822f1ab1593f4384de4cb712137eecc940c3461c0aecbf403b795818de47d`，
versionCode **1073** / 1.7.8er，v2+v3 证书 `ecb8a401…`（可覆盖 1072/1071）。

## 六、未做

- `lastRenderedBitmap` 仍可能不属于本次导出（eq 只是不再据此删文件）。要彻底对齐，得给画布位图绑 key。
- 单张导出 20 MP 的渲染本身约 25 s（`renderMs=25611`），没有优化。
