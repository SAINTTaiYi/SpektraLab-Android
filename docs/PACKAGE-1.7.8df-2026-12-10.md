# 1.7.8df（versionCode 1035）— 修「点击上传没有提示」：ToastBar 一直被页面盖住

本地交付，未安装、未发版、未提交。构建在打包树，源码已同步。

## 一、包

| | |
|---|---|
| 文件 | `/sdcard/Download/SpektraLab-1.7.8df-arm64-v8a.apk` = `SpektraLab-dev.apk` |
| 大小 | 30,796,755 B |
| SHA-256 | `99af1f4c75ce55c0a63f7449165fdc1d54bc32c444b2446d356e999b1d376b13` |
| 版本 | 1.7.8df / 1035（包内读回） |
| 签名 | v2+v3，证书 `ecb8a401…`（可覆盖 1.7.8de/1034） |
| classes.dex | 2,133,124 B，md5 `c4e5609168f1b29a5a95d3987d341d3c` |
| 门禁 | audit 全绿（swallowed 474<490）；contract 19/19；引擎 `.so` 未变 |

## 二、根因（不是 1034 的判断错，是它的话看不见）

`Library.buildChrome()` 先 `addView(toast)`，随后 `buildPage()` 才 `addView(page, MATCH_PARENT)`；创意工坊整页（`FullIndex`）也是后加的。`ToastBar.show()` 只做 `setVisibility(VISIBLE)` + 淡入，**从不把自己提到最上层**，所以：

- 档案页的所有 `Library.toast(...)` 都画在 `page` **下面**；
- 创意工坊页打开时，再被 `FullIndex` 盖一层。

1.7.8de 的「预设已全部上传，暂无新增预设」走的就是这条 toast → 用户点了两个「上传」都像没反应。判断本身是对的（截图里两张卡已经有 `已上传`，`gate=all`）。

## 三、修法

`GalleryViews.ToastBar.show()` 开头 `bringToFront()`。一行，覆盖整个档案页/创意工坊页的所有 toast（包括「已公开 · …」「先导入一张底片…」这些旧消息）。

## 四、验证

- 探针 `probeToastState()`：显示前 `index=0/3`（page/guide 之上不是它），显示后 **`2/3`、`vis=0`**（VISIBLE，且是最后一个子视图）。
- 截图 `toast-all-uploaded.png`：档案页底部实际画出 **「预设已全部上传，暂无新增预设」**（深色条，中文），不再被页面遮挡。
- 同一轮还复验了 1034 的三态：`empty` / `ok` / `all`，以及旧数据回填 `backfill gate=all badge=true`。

## 五、边界

- 没装真机：真机上 toast 的 1.8 s 停留与导航栏留白未实机看；位置仍是 `Gravity.BOTTOM`（Library 已在 `uiRoot` 的底栏 inset 内）。
- 语言切换后 `Label` 的宽度缓存会让个别标题在**同一进程**里显示成「按…」——这是探针在同一实例里强切 `Lang` 的产物；真机切语言本来就会重启 Activity，不复现。
