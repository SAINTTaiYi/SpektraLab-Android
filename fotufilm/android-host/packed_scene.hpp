// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <functional>
#include <memory>
#include <vector>

namespace fh_rows {
// Per-export lossless dictionary: RGB24 source code -> dense ordinal -> the
// original SceneConverter's unmodified four float32 results. Ordinals are
// positions, NOT quantized colours. The arena belongs to exactly one decoder.
class PackedColours {
    static constexpr uint32_t kLimit=1u<<20;
    std::vector<uint32_t> key_to_entry_;
    std::vector<uint8_t> new_codes_;
    std::vector<float> exact_;
    uint64_t pixels_=0;
public:
    PackedColours():key_to_entry_(1u<<24,0) { exact_.reserve(4u*kLimit); }
    bool add(const uint8_t* rgb, uint32_t px, uint8_t* codes, const ffc::SceneConverter& cvt) {
        const uint32_t old=count();
        uint32_t next=old;
        new_codes_.clear();
        for (uint32_t i=0;i<px;++i,rgb+=3,codes+=3) {
            auto& slot=key_to_entry_[(uint32_t(rgb[0])<<16)|(uint32_t(rgb[1])<<8)|uint32_t(rgb[2])];
            if (!slot) {
                if (next==kLimit) return false;
                slot=++next;
                new_codes_.push_back(rgb[0]); new_codes_.push_back(rgb[1]); new_codes_.push_back(rgb[2]);
            }
            const uint32_t id=slot-1;
            codes[0]=uint8_t(id);codes[1]=uint8_t(id>>8);codes[2]=uint8_t(id>>16);
        }
        const uint32_t n=next-old;
        exact_.resize(size_t(next)*4);
        if (n) {
            constexpr uint32_t chunk=4096;
            ffc::parallelRows(16u*((n+chunk-1u)/chunk),[&](uint32_t lo,uint32_t hi){
                const uint32_t a=std::min(n,lo/16u*chunk), b=std::min(n,hi/16u*chunk);
                for (uint32_t i=a;i<b;i+=chunk)
                    cvt.row(new_codes_.data()+size_t(i)*3,std::min(chunk,b-i),exact_.data()+size_t(old+i)*4);
            });
        }
        pixels_+=px;
        return true;
    }
    void seal() noexcept {
        std::vector<uint32_t>().swap(key_to_entry_);
        std::vector<uint8_t>().swap(new_codes_);
    }
    static uint32_t unpack_id(const uint8_t* code) noexcept {
        return uint32_t(code[0])|(uint32_t(code[1])<<8)|(uint32_t(code[2])<<16);
    }
    uint32_t count() const noexcept { return uint32_t(exact_.size()/4); }
    uint64_t pixels() const noexcept { return pixels_; }
    const float* data() const noexcept { return exact_.data(); }
};
struct PackedSink {
    std::function<bool(uint32_t,uint32_t,uint32_t,uint32_t,int,const uint8_t*)> write;
    std::unique_ptr<PackedColours>* palette;
    bool retry_float=false;
};
}
