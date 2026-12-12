# SpektraLab 1.7.8p / 941 — 相册 → 编辑器的共享元素转场

日期：2026-12-03 20:30 +08
包名：`app.spektralab`
版本：`versionCode 941` / `versionName 1.7.8p`
签名：与 940/939 同一张证书（v2 + v3，可覆盖安装）
未安装到真机、未发版、未推送、未改公告。

## 一、交付物

| 文件 | 大小 | SHA-256 |
| :--- | ---: | :--- |
| `/sdcard/Download/SpektraLab-1.7.8p-arm64-v8a.apk` | 41,891,104 B | `7696237cc9e54f0f7b8560174958a1d6991e440606d69d14f4be63afd43eb9bb` |
| `/sdcard/Download/SpektraLab-dev.apk` | 同上，逐字节相同 | 同上 |

包内：
- `classes.dex` = **`c7dad79775591bce3d027bbcd8c89a60`**
- 10 个 arm64-v8a `.so`，`check-libs` 闭合、16 KiB LOAD、API 24 强导入解析
- 67 个运行时 SPIR-V，`check-apk-assets` 通过
- 引擎 `libspektrafilm_engine.so` = `2398c3b65338b4906bcbe15799b7ace3`（未动）
- fotu host `libfotufilmhost.so` = `5a21556102213deccfe11ade28175b4e`（未动）
- v2/v3 验证通过

## 二、新增的共享元素转场

### 1. 相册端（`Library.java`）

- **`Host.onOpenShared(Item, SharedSource)`**：新增的默认方法，默认仍调用旧的 `onOpen(Item)`。探针、无窗口调用者和旧路由不需要改一行。
- **`SharedSource`** 携带转场真正需要的四件事：
  - `view`：被点中的 `PhotoView`（不是单元格，也不是卡片）；
  - `bitmap`：它此刻正在画的那张位图；
  - `padding`：它此刻的内边距（像素）；
  - `fit`：1 = 居中缩放，0 = 裁切铺满。
- 覆盖三处入口：
  - **01 主舞台**：点主图 → 取当前可见的 `front` PhotoView；
  - **03 网格**：点一格 → 取该格的 `PhotoView`；
  - **卷宗叠层**：点一张 → 取该印样格的 `PhotoView`，不再先关叠层再走旧路。
- **陈旧图守卫**：`PhotoView` 的 tag 是 `uri|px`；只有 tag 的前缀与 `item.uri` 一致且 bitmap 非空时才发起转场。英雄位正在换图、旧图还在屏上时不会拿错照片，直接回落旧入口。
- 卷宗叠层在 `onOpenShared` 返回后复位（`rollOpen=false`、`GONE`），下一次进相册不会留着上一次的叠层。

### 2. 编辑器端（`SharedGhost.java` + `MainActivity.openLibraryShared`）

- **`SharedGhost`**（新文件，`app/src/main/java/app/spektralab/SharedGhost.java`，GPL-3.0-or-later 头）：
  - 按“内边距 + fit 因子”画一张位图，和相册格子用的是同一套几何；
  - 起始帧就是被点中的格子（fit 1 的装裱格带 10dp 内边距，fit 0 的满铺格无内边距），终止帧是编辑器的图像矩形；
  - 不用 `ImageView`：`CENTER_CROP → FIT_CENTER` 会在飞行中途换绘制模式，装裱格第一帧会跳。
- **`openLibraryShared`** 的步骤：
  1. `source.view.getGlobalVisibleRect()` 取屏幕像素的源矩形（被滚动裁掉的部分也正确）；
  2. 取 `uiRoot` 内容原点（root 的屏幕位置 + 系统栏 padding），把源矩形换到 overlay 坐标；
  3. 目标矩形：
     - 点的是编辑器当前帧 → `compare.imageRect()`，**精确**到当前图像（含缩放/平移/构图内缩）；
     - 点的是别的帧/相册照片 → 按源位图比例在 `compare` 画布里算 fit，预测编辑器即将显示的那块；
  4. `hideLibrary()` 后，在 `uiRoot` 上覆盖一层可点击的 `FrameLayout`（吃掉飞行期间的触摸），里面是 `SharedGhost`，先放在源矩形；
  5. `openLibraryItem(item)` 走原来的按 URI 重开；
  6. 320ms `EditorialEasing (0.22, 1, 0.36, 1)` 把位置、宽高、padding、fit 一起插值到目标；
  7. 落位后 120ms 淡出 overlay，露出编辑器的真实画布。
- **每一条失败路径都回落旧路**：没有 bitmap、源视图被裁到 <2px、`compare` 为 0、目标矩形无效、overlay 取不到 → `hideLibrary(); openLibraryItem(item);`，不会出现点不开。
- 页面上的 `+导入`、设置、卷宗卡片的打开仍然走原有的 280ms 叠层/路由（提示词允许的退路）；**照片 → 编辑器**是真正的共享元素。

## 三、验证

- `app/build/build-dex.sh`：通过，零错误。
- `scripts/audit.py`：9 条规则，`swallowed 456 < 490`，其余 0。
- `tools/contract-tests/run.sh`：**19 passed / 0 failed**。
- **相册源描述探针** `~/spk-debug/libprobe3`（真实解码 + 真实点击）：
  - 主图：`bmp=972×1296 pad=0 fit=0.0 view=702×936 tag=…|1280`；
  - 网格装裱：`bmp=486×648 pad=33 fit=1.0 view=381×381`；
  - 网格满铺：`bmp=486×648 pad=0 fit=0.0 view=394×394`；
  - 三条 tag 都与 item 的 URI 前缀一致 → 会走共享元素，不会误用旧图。
- **`SharedGhost` 绘制探针** `~/spk-debug/ghostprobe/GhostProbe.java`：**PASS**
  - fit=1 在 200×100 画布里居中 100×100、两侧透明；
  - fit=0 铺满 200×100；
  - padding=20 + fit=1 时内边距透明、中心为图。
- 包体：`aapt` 941/1.7.8p；10 库闭合；67 SPIR-V；v2/v3；版本化 APK 与 dev 的 sha256 相同。
- 本次只改 Java（`Library.java`、`MainActivity.java`、新增 `SharedGhost.java`）与两棵树 manifest 版本号；引擎/fotufilm 资产/SPIR-V 一字未动。

## 四、边界

- **未装真机**（本机无 adb）：320ms 的实际观感、状态栏从相册纸白切到编辑器蓝的瞬间、卷宗叠层里点的路径、长距离飞行的帧率，均需实机确认。
- 目标矩形对“非当前帧”是**预测**：按源位图比例在画布里做 fit；如果该帧保存了裁切/旋转，最终画布比例可能略有偏差，落位后会以编辑器真实画面为准（当前帧的 `imageRect` 路径是精确的）。
- 卡片 → 卷宗叠层仍是 280ms 滑入，没有做卡片到叠层的共享元素；这是提示词允许的退路。
- 转场期间 overlay 吃掉触摸；系统返回仍可用。
- `1.7.8o/940` 的相册重构报告仍然有效（`PACKAGE-1.7.8o-2026-12-03.md`）；本包只在其上新增共享元素。

## 五、复现

```bash
cd ~/SpektraLab-apk
bash app/build/build-dex.sh
bash build-apk.sh

# 源描述探针（相册）
cd ~/spk-debug/libprobe3
CLASSPATH=$PWD/all3.jar LIB_APK=~/SpektraLab-apk/app/build/SpektraLab-complete.apk \
  /system/bin/app_process /system/bin LibProbe3 /sdcard/Download shared light
cat /sdcard/Download/shared-source.log

# ghost 绘制探针
cd ~/spk-debug/ghostprobe
CLASSPATH=$PWD/ghost.jar /system/bin/app_process /system/bin GhostProbe
cat /sdcard/Download/ghost-probe.log
```

—— 报告结束 ——
