// Test adapter, based on MUAStudio Fotufilm CFotufilmCodecs/Codecs.cpp (Apache-2.0).
#include "colour_exact.hpp"
using namespace ffc;
extern "C" int32_t fh_exact_decode(const char *path, uint32_t options, uint32_t raw_long_edge,
                              ffc_image *out, char *error, size_t error_size) {
    if (!out) return 1;
    std::memset(out, 0, sizeof *out);
    out->content_headroom = 1;
    try {
        if (!path) throw Failure("No file was named.");
        const Kind kind = sniff(path);
        if (kind == Kind::RAW) {
            decodeRaw(path, options, raw_long_edge, *out);
            return 0;
        }
        Raster raster;
        switch (kind) {
        case Kind::JPEG: raster = decodeJPEG(path, out->capture); break;
        case Kind::PNG: raster = decodePNG(path, out->capture); break;
        case Kind::TIFF: raster = decodeTIFF(path, out->capture); break;
        case Kind::EXR: raster = decodeEXR(path, out->capture); break;
        case Kind::HEIF: raster = decodeHEIF(path, out->capture); break;
        default: throw Failure(std::string("Could not read image: ") + path);
        }
        if (kind == Kind::JPEG && raster.orientation==1 && raster.channels==3 && !raster.cmyk && !raster.associated && raster.samples==Samples::U8 && uint64_t(raster.width)*raster.height>=4000000) {
            spk_exact_rgb::direct(raster, options & FFC_DECODE_LINEAR_SAMPLES, *out); return 0;
        }
        std::vector<float> rgba = sceneLinear(raster, options & FFC_DECODE_LINEAR_SAMPLES);
        raster.data = {};
        uint32_t width = raster.width, height = raster.height;
        orient(rgba, width, height, raster.orientation);
        out->rgba = static_cast<float *>(std::malloc(rgba.size() * sizeof(float)));
        if (!out->rgba) throw std::bad_alloc();
        std::memcpy(out->rgba, rgba.data(), rgba.size() * sizeof(float));
        out->width = width;
        out->height = height;
        return 0;
    } catch (const std::bad_alloc &) {
        if(error && error_size) copyString(error, error_size, "There is not enough memory to open this image.");
    } catch (const std::exception &failure) {
        if(error && error_size) copyString(error, error_size, failure.what());
    } catch (...) {
        if(error && error_size) copyString(error, error_size, "The image could not be read.");
    }
    ffc_image_free(out);
    return 1;
}

