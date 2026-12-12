# SpektraLab 1.7.8e / 930 — 横屏时所有参数界面无法下滑

## 根因

横屏右栏的结构是 `controls → panelScroll(ScrollView, weight 1) → panelHolder → panels[i]`。
`panelHolder` 只有当前页可见（其余 `GONE`），高度是一个页面的高度（约 268 dp），
比右栏视口（约 700 dp）**矮**。

`ScrollView.onInterceptTouchEvent` 在 `ACTION_MOVE` 里只判断「越过 touch slop」，
**不判断自己有没有可滚的距离**：

```java
if (yDiff > mTouchSlop && (getNestedScrollAxes() & SCROLL_AXIS_VERTICAL) == 0) {
    mIsBeingDragged = true;   // 拦截，不再往下传
}
```

于是外层 `panelScroll` 把每一次垂直拖动都吃掉，自己的 range 是 0（`scrollBy` 被
clamp，画面不动），内层每一页的 `CappedScroll` 从头到尾没收到一个 `MOVE`。
所有参数页因此都是「手指滑了，画面不动」。

竖屏没有这一层 `panelScroll`，`panelHolder` 直接挂在 `controls` 里，所以竖屏正常。

## 修

`panelScroll` 换成 `PanelScroll`：当自己的内容不比视口高（range 为 0）时，
`onInterceptTouchEvent` 直接返回 `false`，把拖动留给页内的 `CappedScroll`。
range > 0 的长页面照旧由外层滚。

另外，`applyEditorLayout` 里把 `CappedScroll` 的 cap 重置回 `PANEL_CAP_DP`。
`capPanel` 在竖屏会把高页面的多余高度从 scroll 里扣掉（可能只剩 72 dp），
横屏从不运行 `capPanel`；不重置的话，转屏后那一页只有一个 72 dp 的窗口。

## 包

- `/sdcard/Download/SpektraLab-1.7.8e-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 38,551,799 B
- SHA-256 `4167c7767c1db7f54ab85ec394c05fb9532280a9b59fbd86e8c912853e93e5ae`
- versionCode 930 / versionName 1.7.8e
- 包内 `classes.dex` md5 `6f1bbec1cada771dec9de4a5652590ff` == `app/build/dex/classes.dex`
- 10 个 `.so` 与 929 逐字节相同
- v2/v3 签名，16 KiB 对齐，10 库闭合，67 SPIR-V
- 契约测试 19 passed / 0 failed

## 未验证

真机横屏手势（本机无 adb）。离屏探针不可用：`new ScrollView` 在本机 MIUI 上
会读 `Settings.Global` 并抛 `SecurityException`（`OverScrollerForTouchpadStubImpl`），
所以只能靠 AOSP 的拦截语义与代码路径推断。
