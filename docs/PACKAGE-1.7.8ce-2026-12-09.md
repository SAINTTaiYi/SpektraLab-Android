# 1.7.8ce / 1008 — top bar trimmed, Import visible in English

Date: 2026-12-09 17:52 +08
Version: 1.7.8ce (versionCode 1008)

## What the user asked

1. Delete the two circled buttons in the album's top bar: `底片库 ↗` and `◐ 暗`.
2. In English the `+ 导入` button was missing from the bar.

## Why Import disappeared

The bar was `wordmark · weight-1 gap · 底片库 ↗ · ◐ 暗 · 设置 · + 导入`, all
`wrap_content` in one 393 dp row with 40 dp of padding. In English the three
middle labels become "Negative library", "◐ Dark" and "Settings"; the row ran
past the right edge and the last child (`+ Import`) was clipped away. The gap
had already collapsed to zero.

## Change (Library.buildHeader)

- Removed `底片库` (the system-album wall) and `◐ 暗` (a second palette switch
  that only this header carried). Both duplicated an existing way in — the
  album's own photo grid and Settings → 配色.
- Bar is now `wordmark · weight-1 gap · 设置 · + 导入`.

## Verification (offscreen, real Library, English)

`LibraryProbe` at 1277×3200 px (393 dp @ 3.25), four frames:

```
header w=1277 children=4
  child 0 Wordmark l=53 r=324 w=271
  child 1 View    l=324 r=827 w=503   (gap)
  child 2 Label   l=832 r=992 w=160   text=设置
  child 3 Label   l=1018 r=1224 w=206 text=+ 导入
import inside=true
```

- Label count 24 → 22: `底片库` and `◐ 暗` are gone from the tree.
- `设置` → `Settings`, `+ 导入` → `+ Import`; the import button's right edge
  (1224 px) sits 53 px inside the bar.
- 22 labels, **0 CJK left**.

## Package

- `/sdcard/Download/SpektraLab-1.7.8ce-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,731,141 B**, SHA-256 `525a013ef36d96dfa1c82985aff7d88d7cfeb5a86841aafcee678c241cc96ff2`
- dex `4820992b5f8270631943e6cce3f43106` (2,027,432 B)
- v2 + v3, same certificate `ecb8a401…`
