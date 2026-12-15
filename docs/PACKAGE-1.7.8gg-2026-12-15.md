# SpektraLab 1.7.8gg（1114）· 设置页「松手就停」：惯性脱开 ValueAnimator 与「界面动画」

## 一、现场

1.7.8gf（1113）实测反馈：**「滑起来就感觉，松手了就停，而且停得非常生硬」**。
1113 的离屏探针 15/15 都过，但那是**手动调 `tickFling()`** 验的曲线 ——
在真机上，驱动惯性的是 `ValueAnimator`，而它在**两种常见状态下根本不跑**：

1. **系统动画时长缩放 = 0 / 「移除动画」**（开发者选项/无障碍）：`ValueAnimator`
   的 `getScaledDuration()` 变成 0，第一帧就 `fraction = 1` → 直接 `onAnimationEnd`
   （旧版 1017–1113 的 `lastFrameMs == 0` 还会让它一整段不动）⇒ 松手即停。
   原生 `ScrollView` 的惯性由 `Scroller`/`computeScroll` 驱动，**不经过 ValueAnimator**，
   所以系统关动画时原生列表照样滑。
2. **应用内「界面动画」关掉（`motion = false`）**：`startFling` 第一行是
   `if (!motion || Math.abs(v0) < minFling) { snap(); return; }`，
   `settle` 也有 `if (!motion) { posF = target; return; }`。
   而设置页给这个开关的说明是「文字逐字、边框、滑竿刻度、相纸条、页面转场」——
   **并不包括滚动惯性**。用户关它换速度，结果每一次松手都变成硬切。

## 二、改法（只改 `SettingsV3.java` 的 `PaneScroll`）

1. **惯性不再用 ValueAnimator**。`anim` 变成状态机 `IDLE(0) / FLING(1) / SETTLE(2)`，
   由 **`postOnAnimation(stepper)`（Choreographer 帧回调）+ 墙钟** 驱动：
   - `stepper` 每帧按 `(now - flingT0) / flingDurMs` 走 AOSP 的 Hermite 样条
     （距离/时长公式同 1113，未动），到墙或 t≥1 → `anim = IDLE; snap();`；
   - 回弹（越界松手）同理由 `settleFrom/settleTo/settleDurMs/settleT0` 驱动，
     缓动 `1-(1-t)^3.2`（与旧 DecelerateInterpolator(1.8) 同形）；
   - `stopAnim()` 只 `anim = IDLE; removeCallbacks(stepper);`（DOWN 吞手势 / clamp /
     scrollToPos 都走它）。
   `postOnAnimation` 不受系统「动画时长缩放」影响，和原生 Scroller 一样在动画关闭时照滑。
2. **去掉 `motion` 门控**：`startFling` 只判 `|v0| < minFling`；`settle` 总是回弹。
   `motion` 继续管它该管的东西（转场、逐字、开关动画等）。
3. 其余 1113 的修复原样保留：AOSP 距离/时长、t0 在抬手、真实 downTime 播种
   VelocityTracker、DOWN 落在运动面板吞手势、多指 active pointer、可逆橡皮筋、
   撞墙严格不等式、refresh 保留浮点位置。

## 三、验证

`ScrollFeltProbe`（成品 APK 的 classes.dex + 探针 class 合成单 jar）**16/16 PASS**：

```
PASS drag-body / strip / toggle · moved=390.0px (finger 390) toggle 不变
PASS tap-stops-glide-no-click · animWas=true stopped=true
PASS tap-on-rest-still-clicks · toggle true->false
PASS fling-plan · dist=549.5792 (aosp 549.5792) dur=523.41ms (aosp 523.41)
PASS fling-first-frames · after 17ms pos=652.25 want=652.25
PASS fling-lands / fling-wall · 落到 from+dist / 恰在 max，anim=0
PASS flick-flings · anim=1 dist=3099.68（真实触点路径 8125px/s）
PASS multitouch-no-jump · afterFirst=130.0 delta=32.5
PASS rubber-band · pulled=-129.67 more=-154.06 back=-129.67 recovered=24.39
PASS overscroll-settles · anim=2 pulled=-129.67 →(tickSettle 60ms) -34.91
PASS refresh-keeps-fraction · before=43.5 after=43.5
PASS fling-t0-at-release · t0-t=0
PASS fling-ignores-motion-off · motion=false 时 state=1 dist=549.58 after30ms=87.87
FAILS=0
```

旧 `ScrollProbe` 的 body/strip/toggle 1:1（390 px = 120 dp）仍过。
审计 9 条全绿（swallowed 489 < 490）、契约 19/19、12 库闭合、67 SPIR-V、v2+v3。
在 `startFling` 加了一行 `DebugSink.text("settings-scroll", "fling v=… dist=… dur=…px/s")`
（只进内存环），下次若还有问题，错误报告/「导出最近的步骤」里直接能看到真机上算出的速度。

## 四、包

- `/sdcard/Download/SpektraLab-1.7.8gg-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 31,321,185 B；SHA-256 `a9a8dd7a3192cec345bce7c40dc49fd3579c7f4bbcd1fd70853445ee471420c8`
- **1114 / 1.7.8gg**；dex 2,409,052 B md5 `858f7be25f65679ef98e22b177eda02d`
- 与 1.7.8ge/gf 相比只有 Manifest + `classes.dex` 变；12 个 `.so`/assets/pack 逐字节相同。
- `~/spk-debug/delta-bases/1.7.8gg.apk` 已归档（最终版）；Download 的 gf 副本已删。
- 报告：两棵树 `docs/` + `/sdcard/Download/`。**未发版、未 push、未装真机。**

## 五、边界

- 真机上 1114 仍要用户确认：松手是否有惯性（以及是不是顺带解决了「生硬」）。
  若仍有问题，`settings-scroll | fling v=…` 会告诉我们算出的速度；
  `v≈0` ⇒ VelocityTracker 采样；`v>minFling` 但没滑 ⇒ 帧驱动还有问题。
- ValueAnimator 仍用于装饰动画（SegBar/BlockToggle 等）；系统关动画时它们照旧瞬时完成。
