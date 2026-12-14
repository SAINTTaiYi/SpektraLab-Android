# jxldec — plain-C JPEG XL decoder

`jxl.c` and `jxl.h` are the amalgamated distribution of **jxldec** by
Krzysztof Kowalczyk (<https://github.com/kjk/jxldec>), used verbatim.

    Copyright (c) 2026 Krzysztof Kowalczyk. MIT License.
    The decoder derivation covers jxl-oxide (MIT OR Apache-2.0) and
    libjxl (BSD-3-Clause) code.

MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## Why this file is here

DNG 1.7 (TIFF compression 52546) stores the raw plane as JPEG XL. Adobe's
reference implementation ships inside the DNG SDK, which this GPL-3.0
application cannot link. jxldec is a single-file, dependency-free decoder that
is bit-exact against libjxl on Modular streams, which is what every camera
writes here. It is compiled into `libraw.so` (see
`app/build/build-libs-raw.sh`); the loader that uses it is
`LibRaw::jxl_dng_load_raw()` in `src/decoders/fp_dng.cpp`.
