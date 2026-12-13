# 增量更新端到端测试（1092 → 1093，2026-12-13）

## 1. 服务端

```
GET /api/update/latest?vc=1092&abi=arm64-v8a
→ versionCode 1093, full{size 31001697, sha256 4d770db4…}
  patch{fromVersionCode 1092,
        url  …/releases/download/v1.7.8fl/patch_1092_to_1093.hdiff,
        size 1095410, sha256 8a655fd727820ebf…}
GET …?vc=1071 → patch null（只给上一版做补丁）
```

补丁 URL 支持 Range：`302 → 206, content-range: bytes 0-99/1095410`
（`UpdateManager` 的续传走这条路）。

## 2. 补丁本身（桌面端 hpatchz）

```
hpatchz SpektraLab-1.7.8fk-arm64-v8a.apk patch.hdiff out.apk
→ patch ok!   0.039 s
out.apk  31,001,697 B
sha256   4d770db459762c0a70fc8d11f469199f070e9633ea2f65e06c9af5edcf965ac5   ← 等于发布包
```

## 3. App 自己的合成路径（libspkpatch + NativePatcher）

`app_process` 探针（`~/spk-debug/tmp/delta/probe`，`PatchProbe` 放在 `app.spektralab` 包内，
直接调 package-private 的 `NativePatcher.nativeApplyPatch`）：

```
progress 8744048/31001697
progress 17488096/31001697
progress 26232144/31001697
progress 31001697/31001697
rc=0 in 31 ms
sha256 4d770db4…  ← 与发布包逐字节相同
```

- 用的是 `app/build/apk/lib/arm64-v8a/libspkpatch.so`，与包内**逐字节相同**；
- 31 ms 合成 31 MB（桌面 hpatchz 39 ms，同量级）；
- 进度回调按 8 MB 粒度触发，`written == total` 时也有一次。

## 4. 合成件能装吗

```
apksigner verify --print-certs out.apk
V3.0 Signer: SHA-256 digest: ecb8a401558e0a0dd5c7b91c20c32e99974f1ee2317f2516d4817326da17af67
```

v3 签名有效，证书与发布包相同 ⇒ 可覆盖安装。

## 5. 没测到的那一步

**真机点「检查更新」→ 下载 → 合并 → 调起安装器**。本机没有 adb，装包只能由用户做。
`UpdateManager` 的下载器（8/12 s 超时、206/200/416、暂停续传、双 SHA、失败转全量）
在 1.7.8fc 的 canary + 真机上验过（记忆 705），这次只换了补丁 URL 的来源（GitHub 资产）。

**判据**：在 **1.7.8fk (1092)** 上点检查更新，面板应显示补丁 **约 1.0 MB**，
而不是 31 MB；下载完后点安装。若显示完整包，说明拿到的 `vc` 不是 1092。

## 数字

| | |
|---|---|
| 补丁 | 1,095,410 B（1.05 MB，3.5% of 31 MB） |
| 合成耗时 | 31 ms（设备端 libspkpatch） |
| 输出 | 31,001,697 B，sha256 = 发布包 |
