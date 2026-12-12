#if defined(FOTUFILM_HALIDE_ANDROID_AOT)

#include "fotufilm_halide_android_develop.h"
#include "fh_develop_narrow.h"
#include "fh_render_fused.h"
#include "fh_render_graincache.h"
#include "fh_render_r7d1.h"
#include "fh_render_r7d2.h"
#include "fh_render_r7d3.h"
#include "fh_render_r8d3.h"
#include "fh_render_r9d3.h"
#include "fh_render_s60mtf12x8.h"
#include "fh_render_s60mtf6x4.h"
#include "fh_render_record_cache.h"
#include "fh_r5_make_records.h"
#include "records_api.hpp"
#include <chrono>
#include <type_traits>
#include <cstdlib>
#include <cstdio>
#include "fotufilm_halide_android_print.h"
#include "fotufilm_halide_android_print_reversal.h"
#include "fotufilm_halide_android_print_monochrome.h"
#include "fotufilm_halide_android_print_reversal_monochrome.h"
#include <HalideBuffer.h>

#include "FotufilmHalide.h"
#include "s60_fotu_route.hpp"
#include "FotufilmResolvedFrameParams.h"
#include "Pipeline/FilmTileStore.h"
#include "FotufilmBakeDump.h"

#include <algorithm>
#include <cstring>
#include <cmath>

using Halide::Runtime::Buffer;

namespace {

/// The film grain model's tiles, shared with the Vulkan shim, which keeps its own device copy.
using FilmTileStore = fotufilm::BasicFilmTileStore<Buffer<float>>;

constexpr int kLutDimension = 33;
constexpr int kLutValueCount = kLutDimension * kLutDimension * kLutDimension * 4;

/// Runs the develop kernel over one strip, unpacking the configuration the way the JIT host does.
int run_develop(const float *input_r, const float *input_g, const float *input_b,
                Buffer<float> &density, int32_t width, int32_t height,
                const float *configuration, const float *exposure_lut,
                int32_t feature_mask, uint32_t seed,
                int32_t origin_x, int32_t origin_y, const float *additional_exposure = nullptr,
                const float* fused_film = nullptr, const float* fused_paper = nullptr,
                const uint8_t* ids=nullptr,const float* cached_records=nullptr,int colours=0) {
    Buffer<float> red(const_cast<float *>(input_r), width, height);
    Buffer<float> green(const_cast<float *>(input_g), width, height);
    Buffer<float> blue(const_cast<float *>(input_b), width, height);
    Buffer<float> config(const_cast<float *>(configuration),
                         FOTUFILM_FRAME_CONFIGURATION_COUNT);
    Buffer<float> exposure(const_cast<float *>(exposure_lut), kLutValueCount);

    fotufilm::ResolvedFrameParams resolved(configuration, width, height, seed,
        (feature_mask & FOTUFILM_FRAME_REVERSAL) != 0, origin_x, origin_y);
    const int32_t monochrome = (feature_mask & FOTUFILM_FRAME_MONOCHROME) != 0;
    bool film_on = false;
    Buffer<float> film_tiles = FilmTileStore::shared().tiles_for(configuration, film_on);

    static float zero[4] = {};
    auto extra = Buffer<float>::make_interleaved(
        additional_exposure ? const_cast<float *>(additional_exposure) : zero,
        additional_exposure ? width : 1, additional_exposure ? height : 1, 4);
    static_assert(std::is_same_v<decltype(&fh_develop_narrow), decltype(&fotufilm_halide_android_develop)>);
    const bool narrow = feature_mask == 0x802062e && !monochrome && !film_on &&
                        additional_exposure == nullptr && configuration[FOTUFILM_CONFIG_GRAIN_MODE] == 0.f &&
                        !std::getenv("FH_GENERIC");
    if (std::getenv("FH_DECODE_LOG")) std::fprintf(stderr, "[develop] %s mask=%x (direct ABI)\n", narrow ? "exact-static" : "generic", feature_mask);
    const auto develop = narrow ? &fh_develop_narrow : &fotufilm_halide_android_develop;
    if (fused_film && fused_paper) {
        if (!narrow) return -999; // only a dispatcher refusal; output untouched
        Buffer<float> film(const_cast<float*>(fused_film),kLutValueCount);
        Buffer<float> paper(const_cast<float*>(fused_paper),kLutValueCount);
        if (ids && cached_records && colours>0 && colours<=(1<<20)) {
            const halide_dimension_t dims[3]={{0,width,3,0},{0,height,width*3,0},{0,3,1,0}};
            Buffer<uint8_t> packed(const_cast<uint8_t*>(ids),3,dims);
            Buffer<float> records(const_cast<float*>(cached_records),colours,4);
            return fh_render_record_cache(
        red, green, blue, config, exposure, width, height,
        resolved.mtf_sigma_0, resolved.mtf_sigma_1, resolved.mtf_sigma_2, resolved.mtf_luma_sigma,
        resolved.mtf_radius_0, resolved.mtf_radius_1, resolved.mtf_radius_2, resolved.mtf_luma_radius,
        resolved.halation_stride_0, resolved.halation_stride_1, resolved.halation_stride_2,
        resolved.halation_strided_radius_0, resolved.halation_strided_radius_1, resolved.halation_strided_radius_2,
        resolved.coupler_sigma, resolved.coupler_radius, resolved.adjacency_sigma, resolved.adjacency_radius,
        resolved.adjacency_secondary_sigma, resolved.adjacency_secondary_radius,
        resolved.fringe_sigma, resolved.fringe_radius,
        resolved.grain_sigma, resolved.grain_radius, resolved.grain_lambda, resolved.print_mtf_radius,
        seed, resolved.reversal, monochrome, origin_x, origin_y,
        int32_t(configuration[FOTUFILM_CONFIG_GRAIN_MODE]),
        resolved.mottle_radius, resolved.mottle_lambda,
        resolved.diffusion_stride_0, resolved.diffusion_stride_1, resolved.diffusion_stride_2,
        resolved.diffusion_strided_radius_0, resolved.diffusion_strided_radius_1,
        resolved.diffusion_strided_radius_2, feature_mask,
        film_tiles, film_on ? 1 : 0, extra, additional_exposure ? 1 : 0, film, paper, packed, records, density);
        }
        static_assert(std::is_same_v<decltype(&fh_render_fused),decltype(&fh_render_graincache)>);
        const bool native_grain=fh_s60::option("FH_R5_GRAIN_NATIVE") &&
            resolved.grain_lambda >= 0.0f && resolved.grain_lambda < 16.0f;
        if (!origin_y && std::getenv("FH_STREAM_LOG") && fh_s60::option("FH_R5_GRAIN_NATIVE"))
            std::printf("[r5-native-grain] active=%d lambda=%.6f\n",int(native_grain),resolved.grain_lambda);
        static_assert(std::is_same_v<decltype(&fh_render_graincache),decltype(&fh_render_r7d1)>);
        static_assert(std::is_same_v<decltype(&fh_render_graincache),decltype(&fh_render_r7d2)>);
        static_assert(std::is_same_v<decltype(&fh_render_graincache),decltype(&fh_render_r7d3)>);
        static_assert(std::is_same_v<decltype(&fh_render_graincache),decltype(&fh_render_r8d3)>);
        static_assert(std::is_same_v<decltype(&fh_render_graincache),decltype(&fh_render_r9d3)>);
        const char *r7 = fh_s60::option("FH_R7_FUSION");
        const int mode = r7 && r7[0] >= '1' && r7[0] <= '3' && r7[1] == '\0' ? r7[0]-'0' : 0;
        const int fused_mode = native_grain ? mode : 0;
        const bool no_carrier = configuration[FOTUFILM_CONFIG_CARRIER + 5] < 0.0f;
        const bool r8_enabled = fh_s60::option("FH_R8_NOCARRIER");
        const bool r8_active = r8_enabled && fused_mode == 3 && no_carrier;
        const bool dye_law = configuration[FOTUFILM_CONFIG_GRAIN_LAW] == 0.0f;
        const bool r9_enabled = fh_s60::option("FH_R9_DYE_ONLY");
        const bool r9_active = r9_enabled && fused_mode == 3 && no_carrier && dye_law;
        const int prim=std::max({resolved.mtf_radius_0, resolved.mtf_radius_1, resolved.mtf_radius_2});
        const int sec=resolved.mtf_luma_radius;
        const bool want_fixed = fh_s60::option("FH_S60_MTF_FIXED") != nullptr;
        const int fixed = r9_active && want_fixed &&
                          ((prim==12 && sec==8) || (prim==6 && sec==4)) ? prim : 0;
        if (want_fixed && std::getenv("FH_STREAM_LOG")) {
            std::fprintf(stderr,"[s60-mtf] active=%d r9=%d prim=%d sec=%d origin=%d,%d window=%dx%d\n",
                         fixed,int(r9_active),prim,sec,origin_x,origin_y,width,height);
        }
        const auto fused_kernel = fixed==12 ? &fh_render_s60mtf12x8 : fixed==6 ? &fh_render_s60mtf6x4 :
            r9_active ? &fh_render_r9d3 : r8_active ? &fh_render_r8d3 :
            fused_mode == 1 ? &fh_render_r7d1 :
            fused_mode == 2 ? &fh_render_r7d2 : fused_mode == 3 ? &fh_render_r7d3 :
            native_grain ? &fh_render_graincache : &fh_render_fused;
        if (r8_enabled && fused_mode == 3 && std::getenv("FH_STREAM_LOG")) {
            std::fprintf(stderr,"[r8-carrier] requested=3 active=%d no_carrier=%d native=%d origin=%d,%d window=%dx%d\n",
                         int(r8_active),int(no_carrier),int(native_grain),origin_x,origin_y,width,height);
        }
        if (r9_enabled && fused_mode == 3 && std::getenv("FH_STREAM_LOG")) {
            std::fprintf(stderr,"[r9-grain-law] requested=3 active=%d no_carrier=%d dye_law=%d native=%d origin=%d,%d window=%dx%d\n",
                         int(r9_active),int(no_carrier),int(dye_law),int(native_grain),origin_x,origin_y,width,height);
        }
        if (r7 && std::getenv("FH_STREAM_LOG")) {
            std::fprintf(stderr,"[r7-fusion] requested=%d active=%d native=%d origin=%d,%d window=%dx%d\n",
                         mode,fused_mode,int(native_grain),origin_x,origin_y,width,height);
        }
        return fused_kernel(
        red, green, blue, config, exposure, width, height,
        resolved.mtf_sigma_0, resolved.mtf_sigma_1, resolved.mtf_sigma_2, resolved.mtf_luma_sigma,
        resolved.mtf_radius_0, resolved.mtf_radius_1, resolved.mtf_radius_2, resolved.mtf_luma_radius,
        resolved.halation_stride_0, resolved.halation_stride_1, resolved.halation_stride_2,
        resolved.halation_strided_radius_0, resolved.halation_strided_radius_1, resolved.halation_strided_radius_2,
        resolved.coupler_sigma, resolved.coupler_radius, resolved.adjacency_sigma, resolved.adjacency_radius,
        resolved.adjacency_secondary_sigma, resolved.adjacency_secondary_radius,
        resolved.fringe_sigma, resolved.fringe_radius,
        resolved.grain_sigma, resolved.grain_radius, resolved.grain_lambda, resolved.print_mtf_radius,
        seed, resolved.reversal, monochrome, origin_x, origin_y,
        int32_t(configuration[FOTUFILM_CONFIG_GRAIN_MODE]),
        resolved.mottle_radius, resolved.mottle_lambda,
        resolved.diffusion_stride_0, resolved.diffusion_stride_1, resolved.diffusion_stride_2,
        resolved.diffusion_strided_radius_0, resolved.diffusion_strided_radius_1,
        resolved.diffusion_strided_radius_2, feature_mask,
        film_tiles, film_on ? 1 : 0, extra, additional_exposure ? 1 : 0, film, paper, density);
    }
    return develop(
        red, green, blue, config, exposure, width, height,
        resolved.mtf_sigma_0, resolved.mtf_sigma_1, resolved.mtf_sigma_2, resolved.mtf_luma_sigma,
        resolved.mtf_radius_0, resolved.mtf_radius_1, resolved.mtf_radius_2, resolved.mtf_luma_radius,
        resolved.halation_stride_0, resolved.halation_stride_1, resolved.halation_stride_2,
        resolved.halation_strided_radius_0, resolved.halation_strided_radius_1, resolved.halation_strided_radius_2,
        resolved.coupler_sigma, resolved.coupler_radius, resolved.adjacency_sigma, resolved.adjacency_radius,
        resolved.adjacency_secondary_sigma, resolved.adjacency_secondary_radius,
        resolved.fringe_sigma, resolved.fringe_radius,
        resolved.grain_sigma, resolved.grain_radius, resolved.grain_lambda, resolved.print_mtf_radius,
        seed, resolved.reversal, monochrome, origin_x, origin_y,
        int32_t(configuration[FOTUFILM_CONFIG_GRAIN_MODE]),
        resolved.mottle_radius, resolved.mottle_lambda,
        resolved.diffusion_stride_0, resolved.diffusion_stride_1, resolved.diffusion_stride_2,
        resolved.diffusion_strided_radius_0, resolved.diffusion_strided_radius_1,
        resolved.diffusion_strided_radius_2, feature_mask,
        film_tiles, film_on ? 1 : 0, extra, additional_exposure ? 1 : 0, density);
}

int run_print(Buffer<float> &density, Buffer<float> &result,
              const float *configuration, const float *film_lut,
              const float *paper_lut, int32_t feature_mask) {
    Buffer<float> config(const_cast<float *>(configuration),
                         FOTUFILM_FRAME_CONFIGURATION_COUNT);
    Buffer<float> film(const_cast<float *>(film_lut), kLutValueCount);
    Buffer<float> paper(const_cast<float *>(paper_lut), kLutValueCount);
    const bool reversal = (feature_mask & FOTUFILM_FRAME_REVERSAL) != 0;
    const bool monochrome = (feature_mask & FOTUFILM_FRAME_MONOCHROME) != 0;
    if (reversal && monochrome) {
        return fotufilm_halide_android_print_reversal_monochrome(
            density, config, film, paper, result);
    }
    if (reversal) {
        return fotufilm_halide_android_print_reversal(
            density, config, film, paper, result);
    }
    if (monochrome) {
        return fotufilm_halide_android_print_monochrome(
            density, config, film, paper, result);
    }
    return fotufilm_halide_android_print(density, config, film, paper, result);
}

}

extern "C" int fh_r5_prepare_records(const float* exact_rgba,int count,const float* cfg,
                                      const float* exposure,float* out) {
    if (!exact_rgba || !cfg || !exposure || !out || count<=0 || count>(1<<20)) return -1;
    // A one-cell tone grid has no spatial dependency. No approximate LUT.
    if (cfg[FOTUFILM_CONFIG_TONE_GRID_WIDTH]!=1.0f || cfg[FOTUFILM_CONFIG_TONE_GRID_HEIGHT]!=1.0f ||
        !(std::isfinite(cfg[FOTUFILM_CONFIG_FRAME_WIDTH]) && cfg[FOTUFILM_CONFIG_FRAME_WIDTH]>=1.f) ||
        !(std::isfinite(cfg[FOTUFILM_CONFIG_FRAME_HEIGHT]) && cfg[FOTUFILM_CONFIG_FRAME_HEIGHT]>=1.f) ||
        cfg[FOTUFILM_CONFIG_RECORD_INPUT]!=0.0f) return -999;
    const halide_dimension_t span[2]={{0,count,4,0},{0,4,1,0}};
    Buffer<float> palette(const_cast<float*>(exact_rgba),2,span);
    Buffer<float> c(const_cast<float*>(cfg),FOTUFILM_FRAME_CONFIGURATION_COUNT);
    Buffer<float> e(const_cast<float*>(exposure),kLutValueCount), records(out,count,4);
    return fh_r5_make_records(palette,c,e,records);
}
extern "C" int fh_r5_render_indexed(const uint8_t* ids,const float* records,int colours,
    float* out,int w,int h,int origin_y,int interior_top,int interior_h,const float* config,
    const float* exposure,const float* film,const float* paper,int32_t mask,uint32_t seed) {
    if (!ids || !records || !out || !config || !exposure || !film || !paper || mask!=0x802062e ||
        w<=0 || w>INT32_MAX/3 || h<=0 || interior_top<0 || interior_h<=0 || interior_h>h || interior_top>h-interior_h ||
        colours<=0 || colours>(1<<20)) return -1;
    // The input scene buffers are unused by this AOT variant. Give legacy ABI
    // slots a non-null backing, but do not claim arbitrary reads are allowed.
    static const float dummy=0.f;
    Buffer<float> output(out,w,interior_h,3);
    output.translate(1,interior_top);
    return run_develop(&dummy,&dummy,&dummy,output,w,h,config,exposure,mask,seed,0,origin_y,
                       nullptr,film,paper,ids,records,colours);
}

extern "C" int32_t fotufilm_halide_available(void) { return 1; }

extern "C" int32_t fotufilm_halide_set_film_tiles(int32_t id, const float *tiles,
                                                  int64_t count) {
    fotufilm::bake::dump_tiles(id, tiles, count);
    return FilmTileStore::shared().set(id, tiles, count) ? 0 : -1;
}

extern "C" int32_t fotufilm_halide_develop(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, const float *configuration,
    const float *exposure_lut, int32_t lut_dimension,
    int32_t feature_mask, uint32_t seed) {
    if (!input_r || !input_g || !input_b || !output_r || !output_g || !output_b ||
        !configuration || !exposure_lut || width <= 0 || height <= 0 ||
        lut_dimension != kLutDimension) return -1;
    Buffer<float> density(width, height, 3);
    // The negative on its own: no enlarger images it. See the note on the reference entry point.
    const int32_t film_only = feature_mask & ~FOTUFILM_FRAME_PRINT_MTF;
    const int error = run_develop(input_r, input_g, input_b, density, width, height,
                                  configuration, exposure_lut, film_only, seed, 0, 0);
    if (error) return error;
    const int64_t count = static_cast<int64_t>(width) * height;
    std::memcpy(output_r, density.data(), count * sizeof(float));
    std::memcpy(output_g, density.data() + count, count * sizeof(float));
    std::memcpy(output_b, density.data() + count * 2, count * sizeof(float));
    return 0;
}

extern "C" int32_t fotufilm_halide_print(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, const float *configuration,
    const float *film_output_lut, const float *paper_output_lut,
    int32_t lut_dimension, int32_t feature_mask) {
    if (!input_r || !input_g || !input_b || !output_r || !output_g || !output_b ||
        !configuration || !film_output_lut || !paper_output_lut ||
        width <= 0 || height <= 0 || lut_dimension != kLutDimension) return -1;
    Buffer<float> density(width, height, 3);
    const int64_t count = static_cast<int64_t>(width) * height;
    std::memcpy(density.data(), input_r, count * sizeof(float));
    std::memcpy(density.data() + count, input_g, count * sizeof(float));
    std::memcpy(density.data() + count * 2, input_b, count * sizeof(float));
    Buffer<float> result(width, height, 3);
    const int error = run_print(density, result, configuration, film_output_lut,
                                paper_output_lut, feature_mask);
    if (error) return error;
    std::memcpy(output_r, result.data(), count * sizeof(float));
    std::memcpy(output_g, result.data() + count, count * sizeof(float));
    std::memcpy(output_b, result.data() + count * 2, count * sizeof(float));
    return 0;
}

extern "C" int32_t fotufilm_halide_process(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, const float *configuration,
    const float *exposure_lut, const float *film_output_lut,
    const float *paper_output_lut, int32_t lut_dimension,
    int32_t feature_mask, uint32_t seed) {
    return fotufilm_halide_process_strip(
        input_r, input_g, input_b, output_r, output_g, output_b, width, height,
        width, height, 0, 0, 0, height, configuration, exposure_lut,
        film_output_lut, paper_output_lut, lut_dimension, feature_mask, seed);
}

extern "C" int32_t fotufilm_halide_process_strip(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, int32_t output_width, int32_t output_height,
    int32_t origin_x, int32_t origin_y, int32_t interior_top,
    int32_t interior_height,
    const float *configuration, const float *exposure_lut,
    const float *film_output_lut, const float *paper_output_lut,
    int32_t lut_dimension, int32_t feature_mask, uint32_t seed) {
    return fotufilm_halide_process_tile(
        input_r, input_g, input_b, output_r, output_g, output_b,
        width, height, output_width, output_height, origin_x, origin_y,
        0, interior_top, width, interior_height, configuration, exposure_lut,
        film_output_lut, paper_output_lut, lut_dimension, feature_mask, seed);
}

extern "C" int32_t fotufilm_halide_process_tile(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, int32_t output_width, int32_t output_height,
    int32_t origin_x, int32_t origin_y, int32_t interior_left, int32_t interior_top,
    int32_t interior_width, int32_t interior_height,
    const float *configuration, const float *exposure_lut,
    const float *film_output_lut, const float *paper_output_lut,
    int32_t lut_dimension, int32_t feature_mask, uint32_t seed) {
    return fotufilm_halide_process_tile_with_exposure(
        input_r, input_g, input_b, output_r, output_g, output_b,
        width, height, output_width, output_height, origin_x, origin_y,
        interior_left, interior_top, interior_width, interior_height,
        configuration, exposure_lut, film_output_lut, paper_output_lut,
        lut_dimension, feature_mask, seed, nullptr);
}

static int32_t process_tile_output(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, int32_t output_width, int32_t output_height,
    int32_t origin_x, int32_t origin_y, int32_t interior_left, int32_t interior_top,
    int32_t interior_width, int32_t interior_height,
    const float *configuration, const float *exposure_lut,
    const float *film_output_lut, const float *paper_output_lut,
    int32_t lut_dimension, int32_t feature_mask, uint32_t seed, const float *additional_record_exposure, bool compact_output) {
    if (!input_r || !input_g || !input_b || !output_r || !output_g || !output_b ||
        !configuration || !exposure_lut || !film_output_lut ||
        !paper_output_lut || width <= 0 || height <= 0 ||
        output_width < width || output_height < height || origin_x < 0 || origin_y < 0 ||
        origin_x > output_width - width || origin_y > output_height - height ||
        interior_left < 0 || interior_width <= 0 || interior_width > width ||
        interior_left > width - interior_width ||
        interior_top < 0 || interior_height <= 0 || interior_height > height ||
        interior_top > height - interior_height ||
        lut_dimension != kLutDimension) return -1;
    if (additional_record_exposure) {
        const int32_t unsupported = FOTUFILM_FRAME_NO_FILM | FOTUFILM_FRAME_DENSITY_IN
            | FOTUFILM_FRAME_RECORD_EXPOSURE_IN | FOTUFILM_FRAME_LIGHT_OUT | FOTUFILM_FRAME_TEXTURE;
        if (feature_mask & unsupported) return -1;
        for (int64_t i = 0; i < int64_t(width) * height * 4; ++i)
            if (!std::isfinite(additional_record_exposure[i]) || additional_record_exposure[i] < 0) return -1;
    }

    using Clock = std::chrono::steady_clock;
    const bool profile = std::getenv("FH_R4_TIMING");
    const auto start = Clock::now();
    const auto secs = [](Clock::time_point a, Clock::time_point b) {
        return std::chrono::duration<double>(b-a).count();
    };
    const size_t pw=size_t(interior_width)*interior_height;
    const size_t plane_bytes=pw*sizeof(float);
    const bool direct_print=compact_output && feature_mask==0x802062e &&
        fh_s60::option("FH_R4_DIRECT_PRINT") &&
        reinterpret_cast<uintptr_t>(output_r)%alignof(float)==0 &&
        reinterpret_cast<uintptr_t>(output_g)-reinterpret_cast<uintptr_t>(output_r)==plane_bytes &&
        reinterpret_cast<uintptr_t>(output_b)-reinterpret_cast<uintptr_t>(output_g)==plane_bytes;
    Buffer<float> result = direct_print ? Buffer<float>(output_r,interior_width,interior_height,3)
                                       : Buffer<float>(interior_width,interior_height,3);
    result.translate(0, interior_left);
    result.translate(1, interior_top);
    if (direct_print && profile && origin_y==0) std::puts("[r4-fh-direct] no output materialise/copy");
    int error = -999;
    if (compact_output && feature_mask == 0x802062e && fh_s60::option("FH_R4_FUSE")) {
        error = run_develop(input_r, input_g, input_b, result, width, height,
                            configuration, exposure_lut, feature_mask, seed, origin_x, origin_y,
                            additional_record_exposure, film_output_lut, paper_output_lut);
        if (error != -999 && profile)
            std::printf("[r4-fh] y=%d rows=%d fuse_s=%.6f rc=%d\n", origin_y, height, secs(start,Clock::now()),error);
    }
    if (error == -999) {
        // Reproduce the previous split schedule; only this branch owns a
        // full band's developed density, not the fused program above.
        Buffer<float> density(width, height, 3);
        error = run_develop(input_r, input_g, input_b, density, width, height,
                            configuration, exposure_lut, feature_mask, seed,
                            origin_x, origin_y, additional_record_exposure);
        if (error) return error;
        const auto mid=Clock::now();
        error = run_print(density, result, configuration, film_output_lut,
                         paper_output_lut, feature_mask);
        if (profile) std::printf("[r4-fh] y=%d rows=%d develop_s=%.6f print_s=%.6f rc=%d\n",
                     origin_y,height,secs(start,mid),secs(mid,Clock::now()),error);
    }
    if (error) return error;
    float *destination[3] = {output_r, output_g, output_b};
    if (!direct_print) for (int channel = 0; channel < 3; ++channel) {
        for (int row = 0; row < interior_height; ++row) {
            const float *source = &result(interior_left, interior_top + row, channel);
            const int64_t target = compact_output
                        ? static_cast<int64_t>(row) * interior_width
                        : static_cast<int64_t>(origin_y + interior_top + row) * output_width
                            + origin_x + interior_left;
            std::memcpy(destination[channel] + target, source,
                        interior_width * sizeof(float));
        }
    }
    fotufilm::bake::dump_planar(
        input_r, input_g, input_b, output_r, output_g, output_b,
        compact_output ? 0
                       : int64_t(origin_y + interior_top) * output_width + origin_x
                             + interior_left,
        compact_output ? int64_t(interior_width) : int64_t(output_width),
        width, height, interior_width, interior_height,
        configuration, FOTUFILM_FRAME_CONFIGURATION_COUNT,
        exposure_lut, film_output_lut, paper_output_lut,
        lut_dimension, kLutValueCount,
        int32_t(configuration[FOTUFILM_CONFIG_GRAIN_MODE]),
        int32_t(configuration[FOTUFILM_CONFIG_FILM_TILE + fotufilm::kFilmTileId]),
        feature_mask, seed, origin_x, origin_y, error);
    return 0;
}

extern "C" int32_t fotufilm_halide_process_tile_with_exposure(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, int32_t output_width, int32_t output_height,
    int32_t origin_x, int32_t origin_y, int32_t interior_left, int32_t interior_top,
    int32_t interior_width, int32_t interior_height,
    const float *configuration, const float *exposure_lut,
    const float *film_output_lut, const float *paper_output_lut,
    int32_t lut_dimension, int32_t feature_mask, uint32_t seed, const float *additional_record_exposure) {
    return process_tile_output(
        input_r, input_g, input_b, output_r, output_g, output_b,
        width, height, output_width, output_height, origin_x, origin_y,
        interior_left, interior_top, interior_width, interior_height,
        configuration, exposure_lut, film_output_lut, paper_output_lut,
        lut_dimension, feature_mask, seed, additional_record_exposure, false);
}

extern "C" int32_t fotufilm_halide_process_region(
    const float *input_r, const float *input_g, const float *input_b,
    float *output_r, float *output_g, float *output_b,
    int32_t width, int32_t height, int32_t output_width, int32_t output_height,
    int32_t origin_x, int32_t origin_y, int32_t interior_left, int32_t interior_top,
    int32_t interior_width, int32_t interior_height,
    const float *configuration, const float *exposure_lut,
    const float *film_output_lut, const float *paper_output_lut,
    int32_t lut_dimension, int32_t feature_mask, uint32_t seed, const float *additional_record_exposure) {
    // The compact CPU contract is combined film development with linear output.
    // Other stage/encoding variants must not silently run the Android full-film kernel.
    const int32_t unsupported = FOTUFILM_FRAME_NO_FILM | FOTUFILM_FRAME_DENSITY_IN
        | FOTUFILM_FRAME_DENSITY_OUT | FOTUFILM_FRAME_RECORD_EXPOSURE_IN
        | FOTUFILM_FRAME_LIGHT_OUT | FOTUFILM_FRAME_TEXTURE | FOTUFILM_FRAME_ENCODE_OUT
        | FOTUFILM_FRAME_OUTPUT_LINEAR | FOTUFILM_FRAME_OUTPUT_POWER | FOTUFILM_FRAME_OUTPUT_LOG;
    if (feature_mask & unsupported) return -1;
    return process_tile_output(
        input_r, input_g, input_b, output_r, output_g, output_b,
        width, height, output_width, output_height, origin_x, origin_y,
        interior_left, interior_top, interior_width, interior_height,
        configuration, exposure_lut, film_output_lut, paper_output_lut,
        lut_dimension, feature_mask, seed, additional_record_exposure, true);
}

#endif
