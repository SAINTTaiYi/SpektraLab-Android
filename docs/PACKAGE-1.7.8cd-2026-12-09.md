# 1.7.8cd / 1007 — English coverage

Date: 2026-12-09 17:42 +08
Version: 1.7.8cd (versionCode 1007)

## Symptom

Setting the interface language to English left large parts of the UI in
Chinese: the album page (Library), the light table (V11), the export island,
the export notification, the splash poster, most error text, and many settings
notes. The mechanism worked, its reach did not.

## Two causes, both real

1. **The translation only happened where a `TextView` was filled.**
   `Lang.t` sat in `TransText.setText`, `MainActivity.label` and
   `MainActivity.mixedText`; that covers the darkroom's panels and dialogs.
   Everything drawn by `Canvas` never passed through it: `Archive.drawText` /
   `measure` / `drawEm` / `drawTracked` (Library, LightTableV11, ExportIsland),
   `NegativeDesk`'s two canvas lines, `Splash`'s poster text, and the strings
   `ExportService` puts into a Notification / HyperOS focus JSON.
2. **The tables were missing ~565 whole strings and the fragments they are
   composed from.** `en.tsv` had 1382 entries against 2249 CJK literals; the
   album's own vocabulary (RECENT EDITS / BY ROLL / WORKSHOP / contact sheet,
   all the recipe-sheet copy), the island's buttons, Splash's eleven module
   lines, every `ExportService` title and the whole `SpkError` advice set were
   absent.

## What changed

- `Archive`: `measure`, `drawText` (7-arg), `measureEm`, `drawTracked` call
  `Lang.t(s)` first. This is the single gate every album / light-table /
  island label goes through.
- `GalleryViews.Label.fit`: **translate before truncating** — cutting in
  Chinese and translating the cut produced half-translated rows; the cache key
  is the translated string.
- `ExportIsland`: `fit()` translates; every directly drawn label
  (`SPEKTRALAB · batch …`, `JPEG · full EXIF`, `%d/%d done`, buttons, ETA)
  goes through `Lang.t` / `Lang.f`.
- `NegativeDesk`, `Splash` (module lines, table progress), `ExportService`
  (channel name, title, text, HyperOS ticker/aodTitle/baseInfo/island/share),
  `SpkError` (`PARAMS_REJECT`, `IMPORT_PERMISSION`, `ALBUM_WRITE`,
  `OUT_OF_MEMORY`, `MISSING_SHADER`, `NO_VULKAN`, `NATIVE_LOAD`, every
  `shortForm` line), `DeviceProbe.describe`, `DeviceReport` status,
  `Library.field` hint and `LightTableV11` content descriptions.
- Tables: `en.tsv` 1382 → **1838**, `phrases.tsv` 276 → **1590**. Both trees
  and `assets/i18n` carry the same md5.

## Verification

- Static pass over all 565 CJK literals still missing from the table: **0
  residues** outside `LightTableV6/V7` (dead classes, never instantiated).
- `LangProbe` (app_process, the **package's own classes.dex**, assets read
  from the signed APK): `english=true`, `exact=1838 phrases=1590`, 30
  representative strings incl. composed ones (`批量 · 全部 8 张`,
  `已加入 3 张，跳过 1 张`, `约 2 分 5 秒`, `用时 0:42`, a 90-character
  permission note) — **0 CJK left**.
- `LibraryProbe` (real `Library`, 1277×3200 offscreen, four frames):
  **24 labels, 0 CJK left**; `2 卷` → `2 rolls`.
- Engine `.so` and fotu host are byte-identical to 1006
  (`622d5071…`, `4bd1ae93…`, `06378d6e…`).

## Package

- `/sdcard/Download/SpektraLab-1.7.8cd-arm64-v8a.apk` = `SpektraLab-dev.apk`
- **30,731,141 B**, SHA-256 `152e7df1d5d50db0f9e8e43e19d6b7c2c1df8c43ace43b1de646efed130eb74d`
- dex `6a076308958adb07ddb0201f9dd7294a` (2,029,024 B)
- v2 + v3, same certificate `ecb8a401…` (installs over 1006)
- `assets/i18n/en.tsv` `abe7557b…`, `phrases.tsv` `13728649…`

## Boundary

The language switch still needs "立即重新打开" / a restart — the preference is
written but `Lang` is deliberately not re-read until the Activity is rebuilt
(the page has to keep reading the old language until then).
