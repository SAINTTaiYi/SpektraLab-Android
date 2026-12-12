# 导出前台服务 + 各家"灵动岛"接入（2026-11-30）

## 一、为什么做

导出一张 201 MP 的照片是 45–115 秒的连续 GPU 工作。在这之前它跑在
`MainActivity` 里一个普通 `Thread` 上：用户一按 Home，进程掉进 cached
进程，离 SIGKILL 只差一次内存回收，文件就再也不会出现。Android 唯一允许
普通 app 持有的"这个进程正在替用户干活"的凭据是**前台服务**；`dataSync`
是对应的类型（Android 14+ 必须在 manifest 声明，14+ 没有类型会直接拒绝
`startForeground`）。

第二个需求是"时间显示在灵动岛上"。两个引擎都不给 Java 逐带进度回调
（`exportJpeg` / `fh_process` 都是单次阻塞调用），运行期间唯一真实可说的
只有"它从几点开始"。所以通知显示的是**时钟**，不是编出来的百分比。

## 二、各家能力矩阵（2026-11 实测/官方文档）

| 厂商 | 本地第三方 API | 接入方式 | 我们的处理 |
|---|---|---|---|
| Android 16 QPR1+（Pixel） | ✅ 公开 | `POST_PROMOTED_NOTIFICATIONS` + `ProgressStyle` + `requestPromotedOngoing` + `setShortCriticalText` | 全套实现 |
| OPPO / 一加 / realme ColorOS 16 | ✅ 走 Android 16 原生 | 同上；胶囊只认 `shortCriticalText`（不认 chronometer） | 全套实现，胶囊写 `m:ss` |
| 三星 One UI 7/8（Now Bar） | ✅ 读 Android 16 原生 promoted | 同上，部分机型要在开发者选项里打开"为所有应用显示实时通知" | 全套实现 |
| 小米 HyperOS 2/3（焦点通知 / 超级岛） | ⚠️ 有本地协议，但**平台白名单** | 通知 extras 写 `miui.focus.param`（JSON），HyperOS 2 读 `ticker`+`baseInfo`，HyperOS 3 另读 `param_island` | 写好 extras；无权限时靠 `filterWhenNoPermission:false` 退化成普通通知 |
| vivo OriginOS（原子岛） | ❌ 只有推送通道模板 | 无本地 API | 普通通知 |
| 荣耀 MagicOS（胶囊通知） | ❌ 推送通道 / 厂商 SDK | 无公开本地 API | 普通通知 |
| 华为 EMUI/HarmonyOS 4（实况窗） | ❌ 只有鸿蒙原生 LiveViewKit | Android APK 用不上 | 普通通知 |
| 所有 < Android 16 | — | `Notification.Builder.setProgress(…, true)` + `setUsesChronometer(true)` | 普通通知 + 走秒 |

**关键结论：没有统一的"灵动岛 API"。** 能一行代码覆盖的是 Android 16 的
Live Updates；小米要单独写 extras 且要审核；vivo/荣耀/华为对第三方本地
应用不开放。

## 三、实现

新增 `app/src/main/java/app/spektralab/ExportService.java`（539 行）：

- **`begin(ctx, label)`** —— 在 UI 线程、用户点击的那一栈里调用
  （`startForegroundService` 从工作线程、用户已按 Home 之后调用会撞上
  Android 12+ 的后台启动限制）。
- **`wrap(ctx, body)`** —— 包住导出线程体，`finally` 里结算；不知道结局时
  写"导出结束"，绝不写"完成"。
- **`done(ctx, note)` / `fail(ctx, note)`** —— 两个引擎各自在确切的成功/失败
  点显式调用。
- **1 Hz tick** —— 每秒重发同一条通知；头部用 `setWhen(开始时间)` +
  `setUsesChronometer(true)` 由系统自己走秒，胶囊用 `setShortCriticalText`
  推 `m:ss`（ColorOS 只认这个字段）。
- **`Api36` 内部类** —— `ProgressStyle` / `setShortCriticalText` 全部关在里面，
  Android 7–15 的进程验证 `ExportService` 时不必解析这些类。
- **HyperOS JSON** —— 纯文本模板，不引用任何图片 URL；`hintInfo`、`big/smallIslandArea`
  都是文字，字段不认识时系统忽略而不是报错。
- **Watchdog** —— 3 小时未结束自动降级为"导出结束"，不留一条永远不动的行。
- **WakeLock** —— `PARTIAL_WAKE_LOCK`，45 分钟定时释放，保证锁屏后跑完。

Manifest 新增：

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC"/>
<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
<uses-permission android:name="android.permission.POST_PROMOTED_NOTIFICATIONS"/>
<uses-permission android:name="android.permission.WAKE_LOCK"/>
...
<service android:name=".ExportService" android:exported="false"
         android:foregroundServiceType="dataSync"/>
```

`POST_NOTIFICATIONS` 在**第一次点导出**时请求（不在开屏上弹，开屏是设计稿
的一部分）。

## 四、验证（装包前，全部用包内 dex 跑）

探针：`~/spk-debug/svcprobe`（`SvcProbe`、`WireProbe`），
`CLASSPATH=app.apk:probe.jar /system/bin/app_process`。

1. **包内 `ExportService` 可加载**，`clock()`：`0→0:00`、`1000→0:01`、
   `65000→1:05`、`3671000→1:01:11`。
2. **包内 `Api36.running()` 产出的通知 `hasPromotableCharacteristics() == true`**
   （Android 16 上"能不能上岛"的唯一本地判据）；`getShortCriticalText()=="1:05"`；
   `EXTRA_TEMPLATE == android.app.Notification$ProgressStyle`；
   `android.requestPromotedOngoing == true`。
3. **包内 `attachHyperOs()` 产出的 JSON 合法**：788 字节（小米上限 3072），
   `business=export`、`ticker=导出 1:05`、`param_island` 存在；
   完成态 `baseInfo.title=导出完成`、`content=已保存到相册 · 用时 2:07`。
4. Manifest 用 aapt 编过：service `foregroundServiceType=0x1`（dataSync），
   6 条权限齐全。
5. 签名证书 `ecb8a401…`（与 925 同证书，可覆盖安装）。

环境：Redmi 25053RT47C，HyperOS 3（OS3.0.305.0.WOLCNXM），Android 16，
`persist.sys.feature.island=1`。

## 五、边界（必须说清）

- **小米超级岛需要白名单。** 小米开发者平台：企业认证 → 创建应用 →
  启用"小米超级岛"服务 → 场景预审/正式审核 → 设备白名单联调（30 天、
  最多 10 台）→ 上线验证 → 7–15 天灰度。没有权限时 `miui.focus.param`
  被忽略，通知照常显示（`filterWhenNoPermission:false`）。
  导出照片属于"用户主动发起、有明确起止、需要看进度"的场景，
  但**能否通过审核由小米决定**。
- **vivo / 荣耀 / 华为没有本地 API**，第三方只能走各自的推送通道模板；
  这是厂商限制，不是实现遗漏。
- **HyperOS 3 是否也读 Android 16 原生 promoted 通知**未验证（需要装包后
  `dumpsys notification` 看 `PROMOTED_ONGOING` 标志）。
- **没有百分比。** 引擎没有进度回调，任何百分比都是编的。通知显示的是
  已用时间（真实），进度条是不定态。
- 用户从最近任务划掉 app：Activity 被销毁，导出线程与前台服务可能继续
  跑完，但不承诺。
