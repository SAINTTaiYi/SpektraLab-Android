# 1.7.8ef / 1061 — 快速滑动（fling）的四处问题

本地交付；未装真机、未发版、未提交。

## 1. 包

- `/sdcard/Download/SpektraLab-1.7.8ef-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **31,210,451 B**，SHA-256 `a4975d30aba7f0d3a96bcadc04596cd3eddaf894101492fbbe846146e50814df`
- `classes.dex` md5 `b9ff98c0dc8f044a89ded722fb35af0c`（包内同 md5）
- `1061 / 1.7.8ef`；v2+v3；审计 484<490；契约 19/19；11 .so 与 1.7.8ee 相同

## 2. 四处根因

### a. 松手速度的样本缺了 DOWN
`VelocityTracker` 只在 `onTouchEvent` 里 `addMovement`，而 `onInterceptTouchEvent` 把 DOWN 吞掉了。第一次 MOVE 起算的速度，历史被截断，快甩时可能得到一个手指从未有过的初速。

修：拦截那一刻重建 tracker 并补一个合成的 `ACTION_DOWN`（原 downX/downY/downTime）；当前 MOVE 不重复喂（它随后会进 `onTouchEvent`）。

### b. 松手瞬间速度掉了 42 %
旧 fling 是 `[from, from - vy*0.22]` 的 tween，`DecelerateInterpolator(2.4)`，时长与距离挂钩。6000 px/s 的甩动：

| 帧 | 新（速度积分） | 旧（tween） |
|---|---|---|
| 1 | **50.0 px** | **29.1 px** |
| 2 | 48.5 | 28.8 |
| 3 | 47.1 | 28.4 |

手指出手 50 px/帧，页面接手只有 29——**松手瞬间减速 42 %**，然后拖 900 ms。这就是「快速滑动时会跳」。

修：动画只当节拍器（2400 ms 的 `ofFloat(0,1)` + Linear），每帧用真实 `dt` 做
`vel *= exp(-3.6·dt); pos += vel·dt`。起始速度 = 手指速度，指数摩擦，`|vel| < 24 px/s` 停。
行程 v0/k（6000 → 1667 px）。

### c. 甩到边界后停在半空
拖动到边界外有 0.34 的阻尼，但松手时没有回弹：`target` 被 clamp 成边界、`from` 仍是越界值，`target == from` 时直接 return，页面留在越界处，下次 layout 的 `clamp()` 才突然吸回——一次可见的跳。

修：`ACTION_UP` 先判越界，`settle()` 用 180 ms 回弹到边界；在边界内才 fling。

### d. slop 被一次性打进去
1.7.8dv 为了修「落后 6–20 dp」，让拦截后的第一帧带上整段 slop；慢拖跟手了，但快甩时第一帧就是 6–20 dp 的瞬移。

修：拦截时 `lastY = e.getY()`，把 slop 记为 `catchUp`，按 **≤6 px/帧** 在随后几帧补完（总位移不丢，首帧不跳）。

## 3. 验证

- 数学探针（JS）：6000 px/s 下新旧首帧 50.0 vs 29.1 px；新序列 50 / 48.5 / 47.1 / 45.7 / 44.3 连续。
- 编译零错误；包内 `classes.dex` 与 `app/build/dex/classes.dex` 同 md5。
- 实机判据：快速甩一下松手，第一帧不应「顿」；甩到底应当帧贴边停住，不悬空、不二次跳。

## 4. 边界

未装真机。摩擦系数 3.6 /s、停止阈值 24 px/s 与原生 `OverScroller` 同量级，但最终手感需要实机确认；如果要更「滑」或更「黏」，只改 `FLING_FRICTION` 一个数。
