// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <array>
#include <cstdint>
#include <cstring>
#include <memory>
#include <vector>

namespace fh_rows {
// An RGB24 key is a code, not a cell in an interpolated LUT. Cache the exact
// answer of this image's SceneConverter (including its ICC transform).
// Drop the cache if the per-image working set exceeds 128 RGBA MiB.
class ExactRgbRows {
    static constexpr uint32_t kShift = 11;
    static constexpr uint32_t kPages = 1u << (24 - kShift);
    static constexpr uint32_t kMask = (1u << kShift) - 1;
    static constexpr uint32_t kMaxPages = 4096;
    std::array<std::unique_ptr<float[]>, kPages> pages_{};
    std::vector<uint64_t> seen_;
    std::vector<uint32_t> keys_;
    std::vector<uint8_t> codes_;
    std::vector<float> values_;
    uint32_t allocated_ = 0;
    static uint32_t key(const uint8_t* s) {
        return (uint32_t(s[0]) << 16) | (uint32_t(s[1]) << 8) | uint32_t(s[2]);
    }
    bool learn(const uint8_t* rgb, uint32_t count) {
        keys_.clear(); codes_.clear();
        for (uint32_t i = 0; i < count; ++i, rgb += 3) {
            const uint32_t k = key(rgb);
            const uint64_t bit = UINT64_C(1) << (k & 63u);
            uint64_t& word = seen_[k >> 6];
            if (word & bit) continue;
            auto& page = pages_[k >> kShift];
            if (!page) {
                if (allocated_ == kMaxPages) return false;
                page.reset(new float[(kMask + 1u) * 4u]);
                ++allocated_;
            }
            word |= bit;
            keys_.push_back(k);
            codes_.push_back(rgb[0]); codes_.push_back(rgb[1]); codes_.push_back(rgb[2]);
        }
        return true;
    }
public:
    ExactRgbRows() : seen_(size_t(1u << 24) / 64u, 0u) {}
    bool convert(const uint8_t* rgb, uint32_t width, uint32_t rows, float* out,
                 const ffc::SceneConverter& converter) {
        const uint32_t count = width * rows;
        if (!learn(rgb, count)) return false;
        const uint32_t fresh = uint32_t(keys_.size());
        if (fresh) {
            values_.resize(size_t(fresh) * 4);
            constexpr uint32_t step = 4096;
            ffc::parallelRows(16u * ((fresh + step - 1u) / step), [&](uint32_t lo, uint32_t hi) {
                const uint32_t a = std::min(fresh, (lo / 16u) * step);
                const uint32_t b = std::min(fresh, (hi / 16u) * step);
                for (uint32_t x = a; x < b; x += step) {
                    const uint32_t n = std::min(b - x, step);
                    converter.row(codes_.data() + size_t(x) * 3, n, values_.data() + size_t(x) * 4);
                }
                for (uint32_t x = a; x < b; ++x) {
                    const uint32_t k = keys_[x];
                    std::memcpy(pages_[k >> kShift].get() + size_t(k & kMask) * 4,
                                values_.data() + size_t(x) * 4, 4 * sizeof(float));
                }
            });
        }
        ffc::parallelRows(rows, [&](uint32_t lo, uint32_t hi) {
            const uint32_t a = lo * width, b = hi * width;
            const uint8_t* src = rgb + size_t(a) * 3;
            float* dst = out + size_t(a) * 4;
            for (uint32_t i = a; i < b; ++i, src += 3, dst += 4) {
                const uint32_t k = key(src);
                std::memcpy(dst, pages_[k >> kShift].get() + size_t(k & kMask) * 4, 4 * sizeof(float));
            }
        });
        return true;
    }
    uint32_t last_misses() const { return uint32_t(keys_.size()); }
    uint32_t pages() const { return allocated_; }
};
}  // namespace fh_rows
