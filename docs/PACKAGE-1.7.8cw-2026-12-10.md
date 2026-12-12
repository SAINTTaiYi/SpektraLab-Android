# SpektraLab 1.7.8cw / 1026 — 「检查更新」现在一定有回答（已是最新 → 弹窗里的「无需更新」卡）

## 一、交付

- `/sdcard/Download/SpektraLab-1.7.8cw-arm64-v8a.apk` = `SpektraLab-dev.apk` = `~/SpektraLab-apk/app/build/SpektraLab-complete.apk`
- **30,784,389 B**，SHA-256 **`667ef557474a136a679deacd3a125427f7874a672a283814115e8a10c22c4d31`**
- `classes.dex` 2,114,644 B md5 **`b5132c5643a31db29d7f9859084f7ce5`**（包内与 build 逐字节相同）
- versionCode **1026** / versionName **1.7.8cw**，两棵树 manifest 同步
- 11 个 `.so` 与 1.7.8cv **逐字节相同**（纯 Java）
- 证书 `ecb8a401…`（v2+v3，可覆盖 1025）
- **未装包、未发版**

## 二、问题

截图里设置页「检查更新」右侧写着 **`已查询`** —— 那行字是**点下去的那一刻**写进去的，跟结果无关：

```java
public void checkUpdate() {
    updateValueLine = Lang.t("已查询");     // 先写，再问
    UpdateCheck.check(MainActivity.this, true);
}
```

而「已是最新」那一条只弹一个系统式 toast（`已是最新版本 1.7.8cv（1025）`），弹窗根本不会出现 —— 因为现网 `latest.json` 是 **839 / 1.7.4t**，比 1025 旧，走的就是「已是最新」分支。

## 三、改了什么

### 1. 手动检查一律用弹窗回答（新 `upToDate` 形态）

`UpdateDialog.Model` 多一个 `boolean upToDate`；同一个组件、同一套令牌，去掉一切会是谎话的东西（没有更新日志可列、没有地址可下），只留一句话和一个按钮：

```
┌ 2dp 强调线
├ UPDATE / 检查更新 ······················ 关闭
│ v1.7.8cw
│ BUILD 1026
│ 已是最新版本，无需更新          ← 15sp，主文字色（不是摘要样式）
├ 1dp 线
└ [        知道了        ]           ← 46dp，强调色，整行
```

- 中段整块 `GONE`（不是留一条空白），所以卡片只有 **201 dp 高**（1268×653 px @3.25）。
- 有新版本时**完全不变**，还是三段式那张；顶部标签按状态分 `UPDATE / 检查更新` 与 `UPDATE / 发现新版本`。

### 2. 设置页那行字改成「结果」，不是「收据」

`updateValueLine` 现在由检查结束时的真实结果写：

| 情况 | 右侧文字 |
|---|---|
| 点下去 | `正在检查…` |
| 已是最新 | `已是最新`（同时弹上面那张卡） |
| 有新版本 | `有新版本 1.8.0`（同时弹真正的更新弹窗） |
| 网络/格式失败 | `检查失败`（同时弹 `[E-2001]` / `[E-2002]` 的具体原因） |

新增 `MainActivity.noteUpdateResult(String)`（包内可见，由 `UpdateCheck` 在 UI 线程调，设置页开着就 `refresh()`）。

### 3. 两个顺手修掉的「手动检查没反应」

- **手动检查不再被 `seen_code` 挡掉**（原来只有自动检查忽略它，手动本来就没挡；这次显式写明）。
- **待读的公告不再吞掉手动检查**：`if (noticeDue) return;` → `if (noticeDue && !manual) return;`。自动检查仍然先让公告（它不能等），手动是用户亲自点的，弹窗照出。

## 四、验证

- 离屏渲染（`app_process` + 包内真字体，390×844dp @3.25）：`/sdcard/Download/updshots/dlg-uptodate-{light,dark}.png`，**h=653px（201dp）**、头 389px（120dp）、脚 257px（79dp）；浅色 `#002FA7` / 深色 `#FF6B00`、纸 `#F9F9F7` / `#121215`、`知道了` 整行 46dp。
- 包内 dex 命中 `upToDate` / `showUpToDate` / `noteUpdateResult` / `正在检查…` / `已是最新版本，无需更新` / `知道了` / `UPDATE / 检查更新`；`assets/i18n/en.tsv` 与 `tools/i18n/en.tsv` md5 相同（新增 6 条：`UPDATE / CHECK`、`You're on the latest version — nothing to update`、`Up to date`、`Checking…`、`Check failed`、`Version %s available`）。
- `scripts/audit.py` 全绿（swallowed 468 < 490）、契约 19/19、shader 68/0；`aapt` → `1026` / `1.7.8cw`；`apksigner`、`zipalign -P 16` 均过。

## 五、边界

- **没装真机**：卡片在设置页之上的观感、`知道了` 与返回键、`refresh()` 时设置页滚动位置（`refresh()` 会重建行，和原来点「检查更新」时一样）。
- 现网 `latest.json` 仍是 839，所以这次装上去点「检查更新」，看到的就是**「无需更新」这张卡**；想看真正的三段式更新弹窗，得先发一个 > 1026 的版本，或者临时把 KV 的 `latest` 指到一个更高的版本号来演练。
- `upToDate` 卡片不写 `seen_code`（本来也没有公告要记）。
