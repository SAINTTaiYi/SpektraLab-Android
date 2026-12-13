# PACKAGE 1.7.8ey / 1080 — 2026-12-13

`记录号 SL-261213-4727`（上传失败；日志由用户手工提供）。

## 一、日志说明了什么

```
9363s main recipe:armed local-1796825070015
9365s main frame:reopen 0 of 2
9365s main import:inspect queued
9365s main import:load content://.../1000087400_1_1_10425331.jpg
9365s main import:size 4096x2594 ...
9365s main recipe:applied local-1796825070015 full
```

- `frame:reopen 0 of 2` 只由 `reopenFrame(int)` 打印，而照片栏每一格的点击是
  `reopenFrame(frames.indexOf(frame))` —— **Frame 没有 equals，这是对象身份**。
  所以这一行不是「取错下标」，而是「这一次点的是 0 号那一格」。
- 只有**一次** `import:inspect queued` ⇒ 这是那一下点开，`recipe:applied ... full`
  ⇒ 武装的预设确实落在了被打开的那张上。
- 同一时刻 `frames.size()==2`，`currentFrame` 未记录（旧版没打），这是本次唯一缺的证据。

结论：**要么照片栏里「看起来是第 2 张」的那一格持有的就是 `frames[0]`，要么
`frames` 里有两张同一个文件、只有一张能代表它。** 两种都在本版各修了一半：
标识（sid）+ 诊断（下一次可直接判死）。

## 二、改了什么

### 1. 帧有了自己的编号（`Frame.sid` → `Library.Item.sid`）

同一个文件可以被导入两次（重复选、修链、重导），而**相册/01 是按 URI 找帧的**：

```java
for (int i = 0; i < frames.size(); ++i)
    if (frames.get(i).uri.equals(item.uri)) { loadImage(item.uri, i); return; }
```

两张同 URI 的帧，`i` 永远取到**前一张**。用户点第 2 格 → 打开第 1 张 ——
「跳到第一张照片」的典型形状。

- `Frame.sid`：`(currentTimeMillis() << 12) | tick`，构造时分配，写进会话 JSON（`"sid"`），
  旧会话没有就保留新建时那个。
- `Library.Item.sid`（可变字段，默认 0；零 = 文件行/旧构建）。
- `refreshLibrary()` 把 `f.sid` 带进 Item。
- `openLibraryItem()`：**先按 sid 找，找不到再按 URI**（旧会话仍然能用）。
- `rebuildThumbsLater()`：同一文件的所有帧都补缩略图（原来 `break` 只补第一张）。

### 2. 相册主图不再被刷新拉回第一格（`Library.setEdits`）

`keep`（刷新后保持主图）原来只记 URI ⇒ 两张同文件的帧，刷新后 `hero` 落到 **0**。
现在先按 `sid` 找，找不到才退回 URI。

离屏探针 `SidProbe`（真 `Library` + MemPrefs + 真实 dex）：

```
start hero=0 (A)
same-order refresh hero=0 want 0
reversed refresh hero=1 want 1 (sid follows A; URI would say 0)   ← 旧逻辑这里是 0
stage on B hero=0 want 0
after B survives a resort hero=2 want 2
legacy (sid 0) hero=0 (URI rule: 0 is all it can do)
ALL OK
```

### 3. 预设武装时点「已经开着的那张」不再是空操作（`reopenFrame`）

```java
if (... index == currentFrame && canvasOwnsSelection() && session != null) return;
```

点当前那一格，这一行**直接返回**：预设不落、画布不动，而武装条还在说
「点照片栏里的照片」—— 下一次点就落到别的格子上，画布跳到那张。
现在该分支里：`armedLook` → `applyLook` → `renderImage()`（原位生效，不重新解码）。

### 4. `strip.txt`（诊断，可直接读，不需要网络）

`/sdcard/Android/media/app.spektralab/strip.txt`，24 KB 封顶，同步写：

```
<uptime>s strip n=2 cur=0 kids=2 | 0:<sid>:<uri尾> 1:<sid>:<uri尾>
<uptime>s tap child=1 at=0 n=2 x=... w=... scroll=... fold=... folded=...
<uptime>s reopen 0 n=2 cur=... owns=... session=... armed=... name=...
<uptime>s album sid=... at=.../...
<uptime>s armed <id> n=2 cur=... canvas=...
```

`tap child=` 与 `at=` 不一致 ⇒ 照片栏与 `frames` 脱节（那就是真根因，下一版直接改）。
一致 ⇒ 点到的就是 0 号，问题在「两张看着像不同、其实是同一个文件」。

**这一版不是纯诊断**：上面三条都是独立的真 bug，其中 1、2 直接命中「内置两张同文件」的情形。

## 三、回归

- `scripts/audit.py`：9 条全绿（swallowed 488 < 490；bare log 0）。
- `tools/contract-tests/run.sh`：19/19。
- `SidProbe`（真 `Library`，包内 dex 同一份源码）：ALL OK。
- 引擎 / fotu 一行未改：11 个 `.so` 与 1.7.8ex 逐字节相同；只动 Java。

## 四、包

- `/sdcard/Download/SpektraLab-1.7.8ey-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,936,019 B，SHA-256 `946d5379be92d1e641ff49cddfe9d75145d2edc5f0507435d723cb660b80962a`
- versionCode 1080 / 1.7.8ey；v2+v3，证书 `ecb8a401…`（可覆盖 1.7.8ep/1071 与 1.7.8ex/1079）
- `classes.dex` 2,302,576 B md5 `b923ef052d2f282398d5ca4012595366`
- 11 库闭合、67 SPIR-V、`zipalign -c -P 16 4` 通过。

## 五、没做 / 待判

- 未装真机（无 adb）：照片栏点击、武装原位生效、`strip.txt` 落盘都要实机点一次。
- 没有 `frames` 里两张帧的 URI：如果 `strip.txt` 的 `strip` 行显示两个 **相同** 的 uri 尾
  ⇒ 同文件重复导入，本次 1/2 就是根因；如果 uri 尾不同而 `tap child≠at`
  ⇒ 照片栏脱节，下一版按 `child` 那一边查。
