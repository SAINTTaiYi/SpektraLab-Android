# 1.7.8cj / 1013 — 批量导出的失败原因不再消失（SL-261209-B851）

## 报障

记录号 **SL-261209-B851**，build 1.7.8h (933)，Adreno 830：

> 批量导出完成：2 张成功，1 张失败
> 2. 51262.jpg：[E-9000] 未归类的错误，请把这条截图发给开发者

## 先查了 D1

`ref='SL-261209-B851'` 只有 4 条 `boot`（onCreate / buildUi / view set / after
reportPreviousExit），**没有任何 error 行**。同时间窗内其它 1.7.8h 的 ref 也只有 boot 与一条
`previous-exit`。

所以「E-9000 到底是什么」在现有数据里查不出来。两个原因，都在代码里：

### 1. 批量期间的错误弹窗被直接吞掉

```java
private void showTextDialog(String title, String body, boolean report) {
    if (batchExportRunning) {
        try { DebugSink.text("batch-error", title + " | " + body); }
        catch (Throwable ignored) { }
        return;            // ← 不弹窗、不 reportFailure()
    }
    ...
    if (report) reportFailure(shownTitle, shownBody);
```

批量导出时一张失败就弹一个框会盖住整个队列，所以这里早退是对的；但**唯一的副本只进了内存
环形缓冲**，进程一结束就没了。`batchItemFinished` 也只是 `DebugSink.text("batch-export", …)`。
结果就是：用户在屏幕上拿到一个记录号，服务端一条对应的记录都没有。

### 2. `shortForm` 把 E-9000 的原因丢掉了

```java
if (code == 0) code = 9000;
if (code == 9000 && isNativeLoadFailure(raw)) return "[E-9000] 引擎库没有加载成功";
...
return "[E-" + code + "] " + explain(code);     // ← 只剩 explain(9000)
```

队列行与问题列表用的都是 `shortForm`。凡是消息里没有数字码的异常（下面列的都是），
到用户眼前就变成同一句「未归类的错误」，**连返回码、文件名、阶段都没有**。

## 修法（两处，全 Java）

1. **`MainActivity.finishBatch`**：一批结束、`run.problems` 非空时，用
   `reportFailure("批量导出有失败", detail)` 上传**一行**：`format / tier / total / ok /
   fail / stopping` + 前 6 条问题。走的是错误弹窗同一条路（`enqueueReport` + `reportHead()`），
   同样受「同一错误 60 s、任意错误 5 s」的节流，一批最多一条。
2. **`SpkError.shortFormRaw`**：`code == 9000` 时不再回落到 `explain(9000)`，而是输出
   **原始消息的前 88 个字符**。用户看到与转发的是「[E-9000] fotufilm 渲染失败（返回 3）」
   这种句子，而不是一句无法行动的话。没有新增词条，英文界面同样安全。

## 下一次会看到什么（候选项，全部来自代码）

批量路径上会落成 E-9000 的异常（消息里没有码）：

| 消息 | 出处 | 含义 |
|---|---|---|
| `fotufilm 渲染失败（返回 N）` | `MainActivity` 44936 | host 的 rc。**3 = 取消**（`g_cancelled`），1/2 是 host 自己的失败分支，5 是内存 |
| `引擎没有写出文件` / `导出文件是空的（N B）` / `引擎写出来的不是 JPEG` | 44582-44592 | 写出阶段，常见于存储满或编码器拒绝 |
| `写出的 JPEG 未通过内容自检` | 52908 | 自检（NCC / 逐行噪声 / 平幅）判坏 |
| `读不到原图文件；请重新导入这一张` | 44608 | picker 的 URI 已失效 |
| `照片尚未就绪` / `另一个导出正在进行` | 50603 / 51378 | 队列与画布状态 |
| `相册写入失败（…）` | 49880 | MediaStore 拒绝（这条另有 E-1306 分支） |

**「2 张成功 1 张失败」里最值得先排除的是 rc=3**：`fotufilm` 的中途取消和真正的渲染失败
现在共用同一句话。如果重试时看到「返回 3」，那就是队列被停过（`stopBatchExport` 或
ExportIsland 的取消），不是照片的问题——下一版会把 rc=3 单独识别成「已取消」并不计入失败。

## 交付

- `/sdcard/Download/SpektraLab-1.7.8cj-arm64-v8a.apk` = `SpektraLab-dev.apk`
  = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,735,237 B**，SHA-256 `29e4cd727f5a761ef19f88b40adff2a3fa1f7e11d6bedd68d94a0e57ab3dd05a`
- 1013 / 1.7.8cj，两棵树 manifest 一致
- `classes.dex` md5 `36986321ad8e3c79125933dcb77fbb21`（2,029,088 B，+54 B）
- `libfotufilmhost.so` md5 `beabd12e0fc932df4ceb30bfe3fb6e6d`，与 1012 **逐字节相同**
  （本次只改 Java；1.7.8ci 的 band 自适应仍在包里）
- 备份 `~/spk-debug/dev-1013.apk`（1012 的 `dev-1012.apk` 保留）
- 门禁：`scripts/audit.py` 467 < 490（其余在基线）

## 未做 / 边界

- 没装包。真机判据：批量里有一张失败时，问题列表应出现
  `[E-9000] <原始消息>`，且 D1 该记录号下会多一条 `tag=batch-fail`。
- `fotufilm 渲染失败（返回 3）` 仍未单独识别为「取消」，只是现在**看得见**了。
- 1.7.8h 是 12-03 的版本；线上停在旧版的用户会继续报同类问题，这条修复要随正式版发出去才有用。
