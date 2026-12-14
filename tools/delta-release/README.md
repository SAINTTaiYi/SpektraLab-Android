# Delta release

1. **Sign the new APK first.** `hdiffz` must see the final bytes; the client
   verifies the synthesized file against `full.sha256`, which is the signed
   file's hash. A patch made from an unsigned intermediate can never verify.
2. Build the patch and manifest:

   ```
   python3 tools/delta-release/make_delta.py \
     --new ~/SpektraLab-apk/app/build/SpektraLab-complete.apk \
     --old ~/spk-debug/SpektraLab-1.7.8ep-arm64-v8a.apk \
     --version-code 1081 --version-name 1.7.8ez \
     --asset-base https://github.com/SAINTTaiYi/SpektraLab-Android/releases/download/v1.7.8ez \
     --changelog notes.json --out ~/spk-debug/delta/1.7.8ez
   ```
3. Upload `SpektraLab-<ver>-arm64-v8a.apk` and every
   `patch_<from>_to_<to>.hdiff` to that GitHub release.
4. Publish the row: `ADMIN_TOKEN=… python3 … --post
   https://update.workshop.skin/admin/release` (or POST the printed JSON).
5. Client check: `curl 'https://update.workshop.skin/api/update/latest?vc=1071&abi=arm64-v8a'`
   must contain a `patch` with `size`/`sha256`.

The Worker keeps the newest five patch sources. A client older than all of them
gets `patch: null` and the sheet says "full package" — that is the intended
cross-version path, not a failure.

## Measured (1071 → 1081, 2026-12-13)

| build | full APK | `.hdiff` | apply |
|---|---|---|---|
| `lib/**.so` deflated (default) | 30,993,505 B | **2,560,348 B** | 33 ms, RSS +4,148 KB, byte-identical |
| `lib/**.so` STORED (`SPK_STORE_SO=1`) | 45,534,305 B | 15,039,550 B from a deflated 1071 | — |

Storing the native libraries is only a win once *both* sides of a patch are
stored: the first stored release pays the whole 27.8 MB of raw `.so` as new
data, and every full download grows by 14.5 MB. With them deflated, an
unchanged `.so` is a byte-identical deflate stream, so a Java-only release is
already a 2.5 MB patch. Flip `SPK_STORE_SO=1` only if you are willing to ship
two stored baselines first.

## Keep every base APK

A patch can only be built from the **exact signed APK** a client has. Keep the
last six releases under `~/spk-debug/delta-bases/<versionName>.apk` and pass
each as `--old`; delete the Download copies, never the bases. On 2026-12-14
`1.7.8fu` was removed during cleanup, so 1102 → 1103 had to fall back to the
full package even though only `classes.dex` had moved.

