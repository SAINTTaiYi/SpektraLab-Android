# Native-size still export check (Android arm64)

The input for the acceptance test is a real >=190 MP JPEG, not a generated
frame inside the engine. Use a photo's own local path. The probe invokes the
APK's shipped Java/JNI entry points, C200 with Crystal Archive, JPEG full
size, strength 100%, no user crop/rotation, no rebate/template/gain map/video.
It does not install the app or publish anything to MediaStore. Use a new work
directory **on internal storage**, not `/sdcard` (native libraries must map
executable). Allow ~8 GiB free for unlinked scratch during the run.

```sh
bash tools/export200/run.sh /path/to/candidate.apk /path/to/original.jpg \
  "$HOME/spk-debug/my-200mp-check" both | tee "$HOME/spk-debug/my-200mp-check.log"
```

The `INPUT` and both `PASS` lines must name the original dimensions. Check the
actual files too, not the export result tuple or the gallery thumbnail:

```sh
W="$HOME/spk-debug/my-200mp-check"
# Replace W/H with the original's dimensions if using a different photograph.
"$W/check-jpeg" "$W/out/spk.jpg" 12288 16384
"$W/check-jpeg" "$W/out/fotu.jpg" 12288 16384
```

`check-jpeg` decodes **every** row, requires a 4:4:4 JPEG with an ICC profile,
and reports decode warnings, Exif presence and flat/repeated row counts. Those
row counts are content diagnostics, not an assumption that a blank scan is
invalid. It checks the container independently of Android's header sniff.
`compare-jpeg.py A.jpg B.jpg ...` compares all bytes of repeated outputs from
**the same engine** and input, ignoring only the generated Exif and ICC
clocks. Do not compare renders from the two different film models for equality.

For a smaller input on which the former full-image path fits, use the same
stock, medium, geometry, quality and tier for the A and B. The diagnostic
switches are `SPK_EXPORT_DISK_MIN_PIXELS=0` (disabled), `=1` (force for row
input) and `FH_JPEG_ROW_MIN_PIXELS=0`/`=1`. Normal production selection is
60 MP for each; this is a route selection, **not** a resolution ceiling.
`ExportRowsInputTest.java` compares the SPK reader's complete sRGB row values
with BitmapFactory + the editor's EXIF transform (requires eight identical
JPEGs with EXIF orientations 1–8 respectively; include a wide-gamut 4:2:0
fixture crossing more than one decode slab).

`build-fotu-from-source.sh` uses the pinned Fotu codecs ABI for libjpeg v6b
and the codec's own ICC converter and RGB encoder. The verified 909 package
was built with the same pinned R4 Halide kernels as the previous local test
build (see `tools/perf50-exact/pinned-r4/`). It does not use the operating
system JPEG library for Fotu.
