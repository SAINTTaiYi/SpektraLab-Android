# 1.7.8dg（versionCode 1036）— 新导入不再继承上一张的构图（裁切/旋转/翻转），并复核畸变校正本身

## 一、用户报障
「开启了畸变矫正，照片会矫正歪」。截图是 CineStill 800T + Crystal Archive 的画布，原图
`/sdcard/Pictures/QQ/DSC02895(1).jpg`（5456×3632，SONY ILCE-5000，E PZ 16-50 @16mm）。

## 二、两条独立结论

### 1) 畸变本身的数学是对的（对 liblensfun 0.3.4 逐点复核）
用 Termux 里安装的 `lensfun 0.3.4`（不是 master）做真值：

| 输出坐标 | Lensfun `reverse=0` 源坐标 | 我们 `f1/gain` 映射 |
|---|---|---|
| (0.5,0.5) | 238.331, 158.640 | 238.83, 159.14 |
| (2728,0) | 2727.999, 3.354 | 2728.00, 3.398 |
| (4092,1816) | 4115.502, 1816.009 | 4115.518, 1816.00 |
| (5456,3632) | 5217.354, 3473.121 | 5217.17, 3472.86 |

`fit` 为 ptlens：c1=0.112443、k1=-0.354019、c3=0.134343、gain=0.912578、中心≈(0.50009,0.50014)。Lensfun 自己的
`autoscale=0.911708`，差 0.1%。**镜头配置文件会把画面在四角各裁掉约 4.5%（总共 9%），这是正常行为**
（不裁就会露出黑角）。它**只修桶形/枕形，不修相机本身的倾斜/透视**。

另外，这条右侧墙缝在本映射下斜率从 0.100 → 0.088（更直），**不会把线变得更斜**。

### 2) 真正的 bug：新导入继承了上一张的构图
`rememberFrame()` 里新帧是：

```java
frame = new Frame(uri, isRawFile, open.inspection.name);
frame.look = captureLook();   // ← 连 geometryRotation / geometryCrop / cropRatioIndex 一起复制
```

`captureLook()` 会带上 `geometryTurns / geometryRotation / geometryCropW/H/X/Y / cropRatioIndex /
geometryFlipH/V`。用户 01 区那张图元数据写着 **1:1.33**，说明上一张用了裁切；若同时有过一次旋转
（哪怕 1–2° 的构图微调），在上一张还开着时点「+ 导入」，新照片就会**一进来就是裁过、转过**的。
再打开镜头配置文件，Lensfun 又裁 9%，这个既有的斜就变得非常显眼——看起来像「矫正把照片弄歪了」。

## 三、修法
新增 `MainActivity.resetNewFrameFraming(Look)`：只清构图九项（turns / rotation / crop W,H,X,Y /
cropRatioIndex / flipH / flipV），**不动胶片、相纸、view、片边、日期**——那些才是要继承的「配方」。
`rememberFrame()` 在 `captureLook()` 之后调用它，并落盘一行
`import: own framing prevRot=… turns=… cropW=…`，boot.txt 可直接验证。

这与预设系统「构图不属于配方」的规则一致（`stripFraming` 早就这么做了），只是普通导入漏了。

## 四、验证
- 包内 dex 反射探针 `FrameResetProbe`：预置 turns=2 / rot=4.5 / crop 0.8×0.7 / x=0.1 / y=0.2 /
  ratio=3 / flips=true，调用后输出
  `turns=0 rot=0.0 w=1.0 h=1.0 x=0.0 y=0.0 ratio=-1 fh=false fv=false`。
- Lensfun 对照表见上（4 个点，误差 <0.5 px）。
- 审计 9 条全绿（swallowed 474<490）；契约 **19/19**。
- 引擎一行未改，11 个 `.so` 与 1.7.8df 逐字节相同。

## 五、交付
`/sdcard/Download/SpektraLab-1.7.8dg-arm64-v8a.apk` = `SpektraLab-dev.apk`
- 30,796,755 B，SHA-256 `2f1597ac5f9169b82574a17e85269cb64f22b64b50741ae5e9c811f4a8159a15`
- 1036 / 1.7.8dg；`classes.dex` 2,133,436 B md5 `30da8b5f5f276225486e18644036efbe`
- v2+v3（证书 `ecb8a401…`，可覆盖 1035）
- 旧 1.7.8df 副本已从 Download 删除，只留 dev 与当前版本

## 六、边界
- **已经导入过的那张蛋糕不会自动变正**：它的 look 已保存了当时的构图。要复核请
  「构图 → 重置」或重新导入一次；镜头的 9% 裁切是正常的，倾斜要靠「构图 → 旋转」。
- 本次只重置「新导入」的构图；重开旧帧仍恢复它自己的 look（这是必须的）。
