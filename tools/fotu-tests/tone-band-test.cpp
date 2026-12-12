/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include "tone.hpp"
#include <array>
#include <cassert>
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <numeric>

namespace {

template<class T> bool identical(const std::vector<T>& a, const std::vector<T>& b) {
    return a.size() == b.size() && (a.empty() || std::memcmp(a.data(), b.data(), a.size()*sizeof(T)) == 0);
}
void exact(int w, int h, int band, bool colour, bool threads, bool global) {
    const size_t n = size_t(w) * size_t(h);
    std::vector<float> r(n), g(n), b(n);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        size_t i = size_t(y) * w + x;
        r[i] = ((x * 19 + y * 7) % 997 - 200) / 328.f;
        g[i] = ((x * 41 + y * 3) % 503 - 100) / 233.f;
        b[i] = ((x * 59 + y * 5) % 831 - 300) / 217.f;
    }
    tone::Measurement whole, window;
    const float wb[] = {0.87f, 1.02f, 1.23f};
    whole.global_read = window.global_read = global;
    whole.init(w, h, wb, 1.33f, colour);
    window.init(w, h, wb, 1.33f, colour);
    whole.add(r.data(), g.data(), b.data(), w, h, threads);
    // Feed only the selected rows: no valid pixels follow the end of a band.
    for (int y = 0; y < h; y += band) {
        const int rows = std::min(band, h-y);
        const size_t first = size_t(y)*w, last = first + size_t(rows)*w;
        std::vector<float> red(r.begin()+first, r.begin()+last);
        std::vector<float> green(g.begin()+first, g.begin()+last);
        std::vector<float> blue(b.begin()+first, b.begin()+last);
        assert(window.add_band(red, green, blue, w, h, y, rows, threads));
    }
    assert(std::accumulate(window.counts.begin(), window.counts.end(), size_t(0)) == n);
    assert(identical(window.counts, whole.counts));
    assert(identical(window.log_sum, whole.log_sum));
    assert(identical(window.channel_sum, whole.channel_sum));
    std::vector<float> wa, wbv, sa, sb;
    tone::solved_coefficients(whole, wa, wbv);
    tone::solved_coefficients(window, sa, sb);
    assert(identical(wa, sa) && identical(wbv, sb));
    std::printf("PASS %dx%d rows=%d colour=%d parallel=%d global=%d exact sums and coefficients\n",
                w,h,band,colour,threads,global);
}
}  // namespace
int main() {
    exact(997, 1111, 512, false, false, false);
    exact(257, 1029, 512, true, true, false);
    exact(33, 517, 143, true, false, true);
    exact(5, 7, 2, false, true, false);
    exact(1, 1, 512, true, false, false);
    tone::Measurement m;
    const float wb[] = {1,1,1};
    m.init(32, 29, wb, 1, true);
    const auto pristine = m;
    std::vector<float> good(64), short_band(63);
    assert(!m.add_band(good, good, short_band, 32, 29, 0, 2));
    assert(!m.add_band(good, good, good, 32, 29, 28, 2));
    assert(!m.add_band(good, good, good, 32, 29, -1, 2));
    assert(!m.add_band(good, good, good, 0, 29, 0, 2));
    assert(!m.add_band(good, good, good, 32, 29, 0, 0));
    assert(identical(m.counts, pristine.counts) && identical(m.log_sum, pristine.log_sum));
    std::puts("PASS bad ranges and truncated channels rejected before measurement");
}
