# SpektraLab 1.7.8cq / 1020 — 调节时照片底下那条白条

本地交付，**未安装、未发版**。2026-12-10。

## 一、症状

拖任意一条参数滑杆（面板淡出、只剩一根滑杆浮在照片上），照片下沿会出现一条
**约 12 dp 高、左右各内缩 16 dp 的白色横条**，上缘是渐隐、下缘是硬边，压在画布蓝上。
松手后消失；再拖又出现。

截图实测（1280×2772，density 3.25）：白色区 **y 2266…2303（38 px = 11.7 dp）**，
**x 51…1228**（左 15.7 dp / 右 16 dp），梯度从画布色到纯白，下沿硬切并带一条 1–2 px 暗边。

## 二、根因

`CappedScroll.dispatchDraw` 在盒子底部画 12 dp 的 `UI_PAPER` 渐隐，表示「下面还有内容」。
拖动滑杆时面板整体变透明，而**这个 CappedScroll 在 keep-chain 里**（`fadeExcept` 只淡它
的兄弟，不淡它），所以它照画 —— 一块纸白横条就悬在照片上。代码里连注释都写着这个症状：
「调节参数的时候底下有一条白色的东西」，并且为此加了 `static volatile boolean fadeOn`。

**开关失效的原因是两行赋值的顺序：**

```java
private void beginDragFocus(DialBar bar) {
    CappedScroll.fadeOn = false;          // ① 先关
    if (dragRow != null) endDragFocus(null);  // ② 上一次没结束时，这里会把它开回来
    ...
    dragRow = bar;                        // ③ 这一次的拖动才开始
```

`endDragFocus` 第一行就是 `CappedScroll.fadeOn = true;`（而且它在 `dragRow == null`
的早退**之前**执行）。只要有一次拖动没有正常收尾（页面在手指下被重建、
`onDetachedFromWindow` 之外的路径），`dragRow` 就非空，于是**下一次拖动一开手就把渐隐打开**，
整段手势里白条都在。

## 三、修法

把 `fadeOn` 改成「由 `dragRow` 推导」的不变量，而不是「进/出各写一次」：

- `beginDragFocus`：先做 `endDragFocus(null)` 的旧账清理，**再**在 `dragRow = bar;` 的下一行
  写 `CappedScroll.fadeOn = false;` —— 所有早退都在它之前，动不到面板的墨。
- `endDragFocus`：`dragRow = null;` 的下一行写 `CappedScroll.fadeOn = true;`（原来在
  第一行、早退之前）。早退不再翻转它。

这样 **`fadeOn` 为真 ⟺ 没有拖动**，也就是 ⟺ 面板是不透明的。白条不可能再出现在照片上。

## 四、验证

| 项 | 结果 |
|---|---|
| 全树编译 | 389 class，0 错误 |
| 审计 | 9 条全绿，`swallowed exception` 467 / 490 |
| 包内自证 | `classes.dex` md5 = `app/build/dex/`；`versionName=1.7.8cq` 在 AXML 里 |
| 未验证 | 装包实测（本机无 adb）。看：拖滑杆时照片下沿**没有**任何白条；松手后面板回到纸白，底部渐隐正常出现；连续拖三条不同滑杆都不复发 |

## 五、产物

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8cq-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 字节 | 30,763,909 B |
| SHA-256 | `44c848ed0f01c9be72ca32b65fedc74d895c1407479f51776be68fc51542af62` |
| dex | 2,084,132 B，md5 `1e32e4e21fe9812aa3ddd4e0df22d659` |
| 版本 | **1020 / 1.7.8cq**（两棵树 Manifest） |
| 与 1019 | 只改 `MainActivity.java`（`c2bb4b10…`）；10 个 `.so` 逐字节相同 |

上一版 1019 / 1.7.8cp（`92776a6d…`）已被取代，`Download` 里的副本已删。
