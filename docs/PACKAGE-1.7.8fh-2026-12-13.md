# PACKAGE 1.7.8fh / 1089 — 设置里可以关掉滑杆的咔哒声

日期 2026-12-13 17:40

## 改了什么
- `MainActivity.Ticker`（SoundPool 的拨盘/滑杆咔哒声）新增 `volatile boolean enabled`
  与 `setEnabled(boolean)`；`play()` 第一行检查，关掉后连 `pool.play` 都不进。
- `MainActivity.onCreate` 在 `DialBar.setStyle(...)` 之后读 `ui/dial_sound`（默认 true）。
- `SettingsV3` 根页「外观」段、紧跟「界面动画」：
  `滑杆声音 · 拖滑杆、拨盘时的咔哒声`（`switchRow` → `host.setToggle("dialSound", on)`）。
- `Host.setToggle` 新增 `case "dialSound"`：**先** `Ticker.setEnabled(on)` 再写 prefs，
  下一个刻度就已经静音。
- `Snapshot.dialSound` 供设置页回显。
- i18n：`Slider sound` / `The detent click while dragging a slider or dial`。

## 语义
这是 app 自己唯一的发声点（`export-live` 通知渠道是静音、观片台用振动）。
关掉后所有 DialBar（参数页、导出面板、预设页、观片台滑杆）一起静音；重启保留。

## 交付
`/sdcard/Download/SpektraLab-dev.apk` = `SpektraLab-1.7.8fh-arm64-v8a.apk`
**30,997,601 B**，SHA-256 `eaac32dd7186dbc1255c149371f80cc3ed0e7c9cecee4b4f943e25450a71a379`
1089 / 1.7.8fh，`classes.dex` 2,355,576 B md5 `a6ad3374f7e3f1993cbaa9348c9f4355`。
11 个 `.so` 与 1.7.8fg 逐字节相同（只改 Java + i18n）。
audit 488<490、contract 19/19、v2+v3。

## 边界
- 未装真机：开关回显、关掉后拖动的静音、重启保留都需要实机点一次。
- 已经加载好的 SoundPool 不释放（`enabled=false` 只是不播），内存不变。
