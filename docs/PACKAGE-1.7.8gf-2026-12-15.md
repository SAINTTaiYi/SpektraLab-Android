# SpektraLab 1.7.8gf（1113）· 设置页滚动手感重写（PaneScroll v2）

## 一、用户报障

「设置页面的滑动手感不行」。

旧实现（1017/1018 起）的拖拽在 1051 修过 slop 丢失、在之后修过亚像素，但**惯性、触点语义、
多指与回弹**一直没有按平台的曲线和规则做过。逐条复查代码后的真实缺陷：

1. **甩动（fling）不是平台的曲线。** 旧的是 `v *= exp(-3.6 dt)` 并从 `v0` 起积分：
   在 3.25 密度上，3000 px/s 的甩动走 **833 px / 1.35 s**，而 AOSP Scroller 的公式是
   **550 px / 523 ms** —— 距离与时长都是原生的 1.5–2.5 倍，所以「滑得很飘、停不下来」。
2. **松手后有 1 帧空窗。** 旧的 `lastFrameMs == 0` 在 ValueAnimator 第一次回调里只记时间、
   不移动；抬手后要等下一次 vsync 才开始走。
3. **VelocityTracker 里的合成 DOWN 时间戳是错的。** `onInterceptTouchEvent` 在越过 slop 时
   用 `MotionEvent.obtain(e.getDownTime(), e.getEventTime(), ACTION_DOWN, …)` 补了一个
   DOWN —— eventTime 写成了当前 MOVE 的时间。短促的快甩（<100 ms）轨迹里混进两个同时间戳
   样本，速度估算会偏大或偏小（要么过快，要么干脆不甩）。
4. **甩动过程中点一下想停住，会按到下面的行。** `onInterceptTouchEvent` 的 DOWN 停下动画后
   仍返回 false，把 DOWN 交给子控件；抬手就触发那一行的 click / 开关，**停一次滑动顺手改了一个设置**。
5. **多指没有跟 active pointer。** `onTouchEvent` 始终用 `getY()`（pointer 0）；第二根手指
   按下、第一根抬起后，pointer 0 的坐标用错，页面会突然跳一大段。
6. **越界回弹的公式是错的。** `scrollByPx` 每来一个 MOVE 都对**已越界的位置整体乘 0.34**
   而不是对增量做阻尼：拖到顶时几乎拉不动，往回带时又会成倍弹开（不是可逆的橡皮筋）。
7. **第一帧就被判定撞墙。** （本轮新代码里出现的 bug，由探针抓到）`tickFling` 用
   `next <= 0 || next >= max` 判撞墙：页面正好在 `pos=0` 向下甩时，第一帧 `spline(0)=0`
   等于 0，被当成撞到顶边直接取消甩动 —— 也就是**在列表最上方往下滑不会甩**。
8. **refresh() 重建时把位置抹成整数。** `buildRoot`/`buildSub` 用 `pos()`（`Math.round`）
   取旧位置再 `scrollToPos`，停在一个亚像素位置时（拖完刚松手）重建会把画面挪最多 0.5 px，
   且正在跑的动画不停止也不更新到新子视图上。

## 二、改法（只改 `SettingsV3.java` 的 `PaneScroll`，及两处 keep 调用）

1. **惯性换成 AOSP Scroller 的物理**（不依赖 `OverScroller`，app_process 探针仍然能跑）：
   - `INFLEXION = 0.35`、`DECEL_RATE = ln(0.78)/ln(0.9)`；
     `physicalCoeff = g·39.37·(density·160)·0.84`、`coeff = 0.015·physicalCoeff`（scroll friction）；
   - `l = ln(INFLEXION·|v| / coeff)`，`dist = coeff·exp(R/(R-1)·l)`，
     `dur = 1000·exp(l/(R-1))`（与 `Scroller.getSplineFlingDistance/Duration` 同一组式子）；
   - 位置曲线用 Hermite：`p(t) = (k-2)t³ + (3-2k)t² + k·t`，`k = 1/INFLEXION`
     （起始斜率 = 甩动初速，结束斜率 0；`v·T/D ≡ 1/0.35` 所以 k 是常数）；
   - 时长由**抬手那一刻**的 `flingT0` 与墙钟算，首个回调就按已过时间推进（没有空窗）；
   - 速度夹在 `ViewConfiguration` 的 min/max fling 之间（3.25 密度上 min = 163 px/s）。
2. **DOWN 落在正在滑动/回弹的面板上：停住并吞掉整个手势**（`onInterceptTouchEvent` 返回
   true），子行收不到 DOWN/UP，停滑动不会误触开关；停下之后紧接着这一次手势本身也可以继续拖。
3. **VelocityTracker 用真实 downTime 播种**：越过 slop 时 `seedVelocity(e.getDownTime())`，
   合成 DOWN 的 eventTime 就是真实按下时间。
4. **active pointer id**：全程跟踪；`ACTION_POINTER_UP` 换指时重新锚定 `lastY/downY/dragRaw`，
   内容不跳；`ACTION_POINTER_DOWN` 不改变当前手指。
5. **越界橡皮筋**：拖拽期间维护未钳位 `dragRaw`，显示位 `posF = rubber(raw)`；
   `rubber(x) = c·d·x/(d + c·x)`（c = 0.42，d = 视口高；首段 42% 跟手、向视口高饱和），
   反向由 `invRubber` 复原 ⇒ 往回拖可逆；松手越界用 140–320 ms 的减速动画回边。
6. **撞墙判定改严格不等式**（`next < 0` / `next > max`），修掉 `pos=0` 向下甩第一帧被取消。
7. **`refresh()` 保留浮点位置**：`posFloat()` / `restorePos(float)` 取代
   `pos()` + `scrollToPos()`；正在跑的动画在新子视图上接着走。
8. **snap 仍然只在静止时做**（整像素），亚像素拖动不变。

## 三、验证

离屏探针 `~/spk-debug/setprobe/ScrollFeltProbe.java`（`app_process` + **成品 APK 的 classes.dex**
+ 探针 class 用 d8 合成单 jar；`/sdcard/Download/scrollfelt.txt`）：

```
PASS drag-body    · moved=390.0px (finger 390) mono=true toggle=true->true
PASS drag-strip   · moved=390.0px mono=true toggle=true->true
PASS drag-toggle  · moved=390.0px mono=true toggle=true->true   ← 从开关上起手拖动不误触
PASS tap-stops-glide-no-click · animWas=true stopped=true toggle true->true
PASS tap-on-rest-still-clicks · toggle true->false
PASS fling-plan   · dist=549.5792 (aosp 549.5792) dur=523.41ms (aosp 523.41)
PASS fling-first-frames · after 17ms pos=652.25 want=652.25
PASS fling-lands  · end=1150 (from+dist)
PASS fling-wall   · pos=3131 = max
PASS flick-flings · 真实触点路径 8125px/s → dist=3099.7px
PASS multitouch-no-jump · afterFirst=130.0 delta=32.5 (换指后 10dp = 32.5)
PASS rubber-band  · pulled=-129.7 more=-154.1 back=-129.7 recovered=24.4
PASS overscroll-settles · anim=true fling=false
PASS refresh-keeps-fraction · before=43.5 after=43.5
PASS fling-t0-at-release · t0-t=0
FAILS=0
```

旧的 1:1 拖拽探针 `ScrollProbe` 同样通过（body / strip / toggle 均 390 px = 120 dp）。
门禁：`audit.py` 9 条全绿（swallowed 489 < 490）、契约 19/19、12 库闭合、67 SPIR-V、
v2+v3 同证书、16 KiB 对齐。包内 dex 无探针字符串。

## 四、包

- `/sdcard/Download/SpektraLab-1.7.8gf-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **31,321,185 B**；SHA-256 `2c6fbbccc83ef58695571b8a6a316910aec205011b19ef37f5d86a8b9ffb525a`
- **1113 / 1.7.8gf**；dex 2,410,392 B md5 `c9dd00b056407421416ed62389c308eb`
- 与 1.7.8ge 相比只有 `AndroidManifest.xml` 与 `classes.dex` 不同（全部 12 个 `.so`、assets、
  `pack-*.lz` 逐字节相同）⇒ 引擎/golden 未动。
- `~/spk-debug/delta-bases/1.7.8gf.apk` 已归档；Download 的 ge 副本已删。
- 报告在 `~/spektralab-android/docs/`、`~/SpektraLab-apk/docs/`、`/sdcard/Download/`。

## 五、边界

- **未装真机**：惯性观感、停滑动吞点击的手感、多指、越界回弹的动画都要实机确认。
- 只改设置页的 `PaneScroll`；`ExportSheetV6.SheetScroll`、`FilmArchive.Scroll` 等其它自写滚动
  仍是旧实现（如手感要统一可另开一轮）。
- 设置页的 `refresh()`（每次点开关都会重建 60 行）仍同步在 UI 线程；本次只保证它不破坏位置与动画。
