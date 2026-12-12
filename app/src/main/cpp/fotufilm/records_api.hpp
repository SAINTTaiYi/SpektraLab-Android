// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstdint>
extern "C" void fh_r5_noise_begin();
extern "C" void fh_r5_noise_end() noexcept;
extern "C" int fh_r5_prepare_records(const float* exact_rgba,int colours,const float* config,const float* exposure,float* result);
extern "C" int fh_r5_render_indexed(const uint8_t* ids,const float* records,int colours,
    float* out,int w,int h,int origin_y,int interior_top,int interior_h,const float* config,
    const float* exposure,const float* film,const float* paper,int32_t mask,uint32_t seed);
