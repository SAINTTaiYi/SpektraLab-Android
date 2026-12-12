// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "s60_fotu_route.hpp"

#include "ffc_codec_rows_abi.hpp"
#include <algorithm>
#include <cerrno>
#include <csetjmp>
#include <cstdio>
#include <cstdlib>
#include <cstring>
// libfotufilmcodecs embeds libjpeg-turbo's v6b ABI. Termux's SPK JPEG
// writer uses the v8 ABI instead; do not put that library in this link.
#include <jconfig.h>
#undef JPEG_LIB_VERSION
#define JPEG_LIB_VERSION 62
#define JCONFIG_INCLUDED
#include <jpeglib.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <unistd.h>

#include "rgb24_lut.hpp"
#include "packed_scene.hpp"

namespace fh_rows {

// RGB decode uses the same libjpeg defaults and SceneConverter as ffc_decode.
// The JPEG object and buffers live outside the setjmp scopes; no C++ object
// with a destructor is crossed when libjpeg reports an error.
class JpegReader {
    struct Error {
        jpeg_error_mgr manager{};
        std::jmp_buf jump;
        char message[JMSG_LENGTH_MAX]{};
        static void fail(j_common_ptr j) {
            auto* self = reinterpret_cast<Error*>(j->err);
            j->err->format_message(j, self->message);
            std::longjmp(self->jump, 1);
        }
        static void warn(j_common_ptr j, int level) { if (level < 0) fail(j); }
    } error_;
    jpeg_decompress_struct info_{};
    std::FILE* file_ = nullptr;
    bool created_ = false;
public:
    JpegReader() = default;
    JpegReader(const JpegReader&) = delete;
    JpegReader& operator=(const JpegReader&) = delete;
    ~JpegReader() { if (created_) jpeg_destroy_decompress(&info_); if (file_) std::fclose(file_); }
    bool open(const char* path) {
        file_ = std::fopen(path, "rb");
        if (!file_) { std::snprintf(error_.message, sizeof error_.message, "%s", std::strerror(errno)); return false; }
        info_.err = jpeg_std_error(&error_.manager);
        error_.manager.error_exit = Error::fail;
        error_.manager.emit_message = Error::warn;
        if (setjmp(error_.jump)) return false;
        created_ = true;
        jpeg_create_decompress(&info_);
        jpeg_stdio_src(&info_, file_);
        jpeg_save_markers(&info_, JPEG_APP0 + 1, 0xffff);
        jpeg_save_markers(&info_, JPEG_APP0 + 2, 0xffff);
        return jpeg_read_header(&info_, TRUE) == JPEG_HEADER_OK;
    }
    bool icc(JOCTET*& profile, unsigned& size) {
        if (setjmp(error_.jump)) return false;
        jpeg_read_icc_profile(&info_, &profile, &size);
        return true;
    }
    bool start() {
        if (setjmp(error_.jump)) return false;
        info_.out_color_space = info_.jpeg_color_space == JCS_GRAYSCALE ? JCS_GRAYSCALE : JCS_RGB;
        return jpeg_start_decompress(&info_);
    }
    bool row(uint8_t* dst) {
        if (setjmp(error_.jump)) return false;
        return jpeg_read_scanlines(&info_, &dst, 1) == 1;
    }
    bool finish() {
        if (setjmp(error_.jump)) return false;
        return jpeg_finish_decompress(&info_);
    }
    const jpeg_decompress_struct& info() const { return info_; }
    const char* message() const { return error_.message[0] ? error_.message : "incomplete JPEG stream"; }
};

// Raw byte/float output planes, not compressed caches. File pages are
// reclaimable and their unlinked file is recovered even after SIGKILL.
template <class T> class OutputPlane {
    T* mapped_ = nullptr;
    size_t bytes_ = 0;
    std::vector<T> memory_;
public:
    OutputPlane() = default;
    OutputPlane(const OutputPlane&) = delete;
    OutputPlane& operator=(const OutputPlane&) = delete;
    ~OutputPlane() { if (mapped_) ::munmap(mapped_, bytes_); }
    bool create(size_t elements, bool disk, const std::string& dir) {
        if (!disk) { memory_.resize(elements); return true; }
        if (!elements || elements > size_t(INT64_MAX) / sizeof(T)) { errno = EOVERFLOW; return false; }
        std::string name = dir + "/.fh-plane-XXXXXX";
        int fd = ::mkstemp(&name[0]);
        if (fd < 0) return false;
        bytes_ = elements * sizeof(T);
        bool ok = ::unlink(name.c_str()) == 0 && ::ftruncate(fd, off_t(bytes_)) == 0;
        // Reserve backing: a late ENOSPC would otherwise become SIGBUS on a
        // store into the map, not an export error.
        if (ok) {
            const int status = ::posix_fallocate(fd, 0, off_t(bytes_));
            if (status != 0) { errno = status; ok = false; }
        }
        if (ok) {
            void* p = ::mmap(nullptr, bytes_, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
            if (p != MAP_FAILED) mapped_ = static_cast<T*>(p);
            else ok = false;
        }
        const int saved = errno;
        ::close(fd);
        errno = saved;
        return ok;
    }
    T* data() { return mapped_ ? mapped_ : memory_.data(); }
    const T* data() const { return mapped_ ? mapped_ : memory_.data(); }
    size_t size() const { return mapped_ ? bytes_ / sizeof(T) : memory_.size(); }
    // The old print-frame compositor returns a separate byte vector.
    void swap(std::vector<T>& v) {
        if (mapped_) { ::munmap(mapped_, bytes_); mapped_ = nullptr; bytes_ = 0; }
        memory_.swap(v);
    }
};

// Writer receives file-oriented rows and the exact source EXIF orientation.
// A JPEG that requires transpose is decoded once, in 64-row blocks.
template<class Begin, class Write, class Stop>
bool decode(const std::string& path, ffc_image& image, Begin begin, Write write,
            Stop stop, std::string& error, PackedSink* packed=nullptr) {
    JpegReader jpeg;
    if (!jpeg.open(path.c_str())) { error = jpeg.message(); return false; }
    const auto& j = jpeg.info();
    if (j.jpeg_color_space == JCS_CMYK || j.jpeg_color_space == JCS_YCCK) {
        error = "CMYK JPEGs are not supported"; return false;
    }
    ffc::Raster meta;
    for (auto* m = j.marker_list; m; m = m->next) {
        if (m->marker != JPEG_APP0 + 1 || m->data_length <= 6 ||
            std::memcmp(m->data, "Exif\0\0", 6) != 0) continue;
        try {
            meta.orientation = ffc::parseExif(m->data + 6, m->data_length - 6, image.capture).orientation;
            ffc::keepExif(m->data + 6, m->data_length - 6, image.capture);
        } catch (const ffc::Failure&) { /* same invalid-EXIF policy as ffc_decode */ }
        break;
    }
    const int orientation = std::max(1, std::min(8, meta.orientation));
    JOCTET* icc = nullptr;
    unsigned icc_size = 0;
    const bool icc_ok = jpeg.icc(icc, icc_size);
    std::unique_ptr<JOCTET, decltype(&std::free)> release_icc(icc, &std::free);
    if (!icc_ok) { error = jpeg.message(); return false; }
    if (icc && icc_size) { meta.encoding.kind = ffc::Encoding::Profile; meta.encoding.icc.assign(icc, icc + icc_size); }
    if (!jpeg.start()) { error = jpeg.message(); return false; }
    meta.width = image.capture.stored_width = j.output_width;
    meta.height = image.capture.stored_height = j.output_height;
    meta.channels = j.output_components;
    image.width = orientation >= 5 ? meta.height : meta.width;
    image.height = orientation >= 5 ? meta.width : meta.height;
    image.content_headroom = 1;
    if (!begin(image.width, image.height)) { error = "could not create scene row scratch"; return false; }

    ffc::SceneConverter converter(meta, false);
    if (packed && meta.channels==3 && (orientation==1 || fh_s60::option("FH_R5_PACK_TURN"))) {
        try {
            constexpr uint32_t band=64;
            auto palette=std::make_unique<PackedColours>();
            std::vector<uint8_t> rgb(size_t(meta.width)*band*3), ids(rgb.size());
            for (uint32_t y=0;y<meta.height;) {
                if (stop()) { error="cancelled"; return false; }
                const uint32_t n=std::min(band,meta.height-y);
                for (uint32_t r=0;r<n;++r)
                    if (!jpeg.row(rgb.data()+size_t(r)*meta.width*3)) { error=jpeg.message(); return false; }
                if (!palette->add(rgb.data(),meta.width*n,ids.data(),converter)) {
                    packed->retry_float=true; error="exact palette reached colour budget"; return false;
                }
                if (!packed->write(meta.width,meta.height,y,n,orientation,ids.data())) {
                    packed->retry_float=orientation!=1 && errno!=ENOSPC;
                    error=std::string("could not write packed scene scratch: ")+std::strerror(errno);
                    return false;
                }
                y+=n;
            }
            if (!jpeg.finish()) { error=jpeg.message();return false; }
            palette->seal();
            if (std::getenv("FH_STREAM_LOG")) std::printf(
                "[r5-packed] pixels=%llu colours=%u hits=%llu scene_bytes=%llu dictionary_bytes=%llu\n",
                (unsigned long long)palette->pixels(),palette->count(),
                (unsigned long long)(palette->pixels()-palette->count()),
                (unsigned long long)(palette->pixels()*3),
                (unsigned long long)(palette->count()*16ull));
            *packed->palette=std::move(palette);
            return true;
        } catch (const std::bad_alloc&) {
            packed->retry_float=true; error="packed palette memory not available";return false;
        }
    } else if (packed && std::getenv("FH_STREAM_LOG")) {
        std::printf("[r5-packed] declined orientation=%d channels=%u\n",orientation,unsigned(meta.channels));
    }
    std::unique_ptr<ExactRgbRows> cache;
    const char* fast = fh_s60::option("FH_ROW_RGB24_CACHE");
    if (meta.channels == 3 && fast && *fast && *fast != '0')
        cache = std::make_unique<ExactRgbRows>();
    constexpr uint32_t band = 64;
    const size_t row_bytes = size_t(meta.width) * meta.channels;
    std::vector<uint8_t> encoded(row_bytes * band);
    std::vector<float> linear(size_t(meta.width) * band * 4);
    uint64_t requests = 0, fresh = 0;
    bool budget_exhausted = false;
    const bool requested = bool(cache);
    for (uint32_t y = 0; y < meta.height;) {
        if (stop()) { error = "cancelled"; return false; }
        const uint32_t n = std::min(band, meta.height - y);
        for (uint32_t r = 0; r < n; ++r)
            if (!jpeg.row(encoded.data() + r * row_bytes)) { error = jpeg.message(); return false; }
        const bool converted = cache && cache->convert(encoded.data(), meta.width, n, linear.data(), converter);
        if (converted) {
            requests += uint64_t(meta.width) * n;
            fresh += cache->last_misses();
        }
        if (cache && !converted) { budget_exhausted = true; cache.reset(); }
        if (!converted) ffc::parallelRows(n, [&](uint32_t lo, uint32_t hi) {
            for (uint32_t r = lo; r < hi; ++r)
                converter.row(encoded.data() + r * row_bytes, meta.width, linear.data() + size_t(r) * meta.width * 4);
        });
        if (!write(int(meta.width), int(meta.height), int(y), int(n), orientation, linear.data())) {
            error = std::string("could not write scene row scratch: ") + std::strerror(errno); return false;
        }
        y += n;
    }
    if (cache && std::getenv("FH_STREAM_LOG"))
        std::printf("[jpeg-rows] exact RGB24 cache: %u blocks\n", cache->pages());
    if (std::getenv("FH_STREAM_LOG")) {
        const uint64_t full = uint64_t(meta.width) * meta.height;
        std::printf("[r5-rgb24] mode=%s requests=%llu hit=%llu miss=%llu fallback_px=%llu pages=%u\n",
            cache ? "active" : budget_exhausted ? "budget" : requested ? "declined" : "off",
            static_cast<unsigned long long>(requests), static_cast<unsigned long long>(requests - fresh),
            static_cast<unsigned long long>(fresh), static_cast<unsigned long long>(full - requests),
            cache ? cache->pages() : 0u);
    }
    if (!jpeg.finish()) { error = jpeg.message(); return false; }
    return true;
}
} // namespace fh_rows
