#!/usr/bin/env python3
"""Teach this LibRaw build to decode DNG 1.7 JPEG XL (compression 52546).

LibRaw 0.22.2 selects `jxl_dng_load_raw_placeholder` for that compression and
the placeholder throws LIBRAW_EXCEPTION_UNSUPPORTED_FORMAT, because upstream
delegates the decoding to Adobe's DNG SDK. That SDK's licence cannot be carried
by this application, so the loader is written here on top of jxldec (see
app/src/main/cpp/jxldec). Three edits, all idempotent:

  1. src/decoders/fp_dng.cpp            -> LibRaw::jxl_dng_load_raw()
  2. src/metadata/identify.cpp          -> case 52546 selects it
  3. src/utils/decoder_info.cpp         -> a name and the ADOBECOPYPIXEL flag
  4. internal/libraw_internal_funcs.h   -> the declaration

`jxl_dng_load_raw_placeholder` stays where it is: a build without jxldec keeps
throwing "unsupported" instead of failing somewhere worse.
"""
import sys

src = sys.argv[1]
MARK = "void LibRaw::jxl_dng_load_raw()"

CODE = r'''
/* ------------------------------------------------------------- JPEG XL ---
 * DNG 1.7 keeps the raw plane as one JPEG XL codestream per strip or tile
 * (TIFF compression 52546). Adobe's reference decoder lives inside the DNG
 * SDK, whose licence this build cannot carry, so the codestream is decoded
 * here by jxldec (`src/decoders/jxl.c`, MIT; attribution in
 * `app/src/main/cpp/jxldec/LICENSE.md`), and the samples go exactly where
 * every other integer DNG loader puts them: `image` for a three-colour
 * LinearRaw plane, `raw_image` for CFA.
 *
 * The scaling. jxldec hands back the codestream samples stretched to a full
 * 16-bit range, u = round(s * 65535 / (2^bits-1)). DNG has two layouts for
 * those samples, and rawspeed names both: "from codestream" when WhiteLevel
 * fits inside what the codestream can hold (the samples *are* the codestream
 * values), and the stretched one -- s * WhiteLevel / (2^bits-1) -- when it
 * does not. One line covers both, because the target is whichever is larger:
 * v = round(u * max(WhiteLevel, 2^bits-1) / 65535). Samsung writes 16-bit
 * codestreams for both its 12 MP (WhiteLevel 65535) and 50 MP (WhiteLevel
 * 16383, values already 14-bit) modes, so this is the identity for both; a
 * 14-bit codestream in a 14-bit file lands back on s exactly, because the one
 * rounding u took cancels in the division.
 */

static thread_local char g_jxl_message[512];

extern "C" const char* libraw_jxl_message(void) { return g_jxl_message; }

static void jxl_log(void*, jxl_severity sev, const char* msg)
{
  if (sev < JXLDEC_SEVERITY_ERROR || !msg) return;
  snprintf(g_jxl_message, sizeof(g_jxl_message), "%s", msg);
}

/// Leave a sentence behind for the engine's error text. LibRaw can only throw
/// a numeric code, so the reason has to travel out of band.
static void jxl_fail(const char* fmt, ...)
{
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(g_jxl_message, sizeof(g_jxl_message), fmt, ap);
  va_end(ap);
}

static unsigned jxl_scale_sample(unsigned u, unsigned target)
{
  if (target == 0 || target == 65535u) return u;
  return unsigned((uint64_t(u) * target + 32767ull) / 65535ull);
}

namespace
{
struct JxlContext
{
  jxl_ctx* p;
  JxlContext() : p(jxl_ctx_new(nullptr, nullptr, jxl_log, nullptr)) {}
  ~JxlContext() { if (p) jxl_ctx_free(p); }
  JxlContext(const JxlContext&) = delete;
  JxlContext& operator=(const JxlContext&) = delete;
};

struct JxlDoc
{
  jxl_doc* p;
  explicit JxlDoc(jxl_doc* d) : p(d) {}
  ~JxlDoc() { if (p) jxl_doc_close(p); }
  JxlDoc(const JxlDoc&) = delete;
  JxlDoc& operator=(const JxlDoc&) = delete;
};
} // namespace

void LibRaw::jxl_dng_load_raw()
{
  int iifd = find_ifd_by_offset(libraw_internal_data.unpacker_data.data_offset);
  if (iifd < 0 || iifd >= int(libraw_internal_data.identify_data.tiff_nifds))
    throw LIBRAW_EXCEPTION_DECODE_RAW;
  struct tiff_ifd_t *ifd = &tiff_ifd[iifd];

  // LinearRaw (SamplesPerPixel 3) and CFA (1) are the shapes DNG 1.7 allows
  // for this compression.
  if (ifd->samples != 1 && ifd->samples != 3)
  {
    jxl_fail("this JPEG XL compression carries SamplesPerPixel=%u; only 1 (CFA)"
             " and 3 (LinearRaw) are decoded here", unsigned(ifd->samples));
    throw LIBRAW_EXCEPTION_UNSUPPORTED_FORMAT;
  }
  if (libraw_internal_data.unpacker_data.tiff_samples != (unsigned)ifd->samples)
    throw LIBRAW_EXCEPTION_DECODE_RAW;            // a different IFD
  if (imgdata.idata.filters && ifd->samples > 1)
    throw LIBRAW_EXCEPTION_DECODE_RAW;

  tile_stripe_data_t tiles;
  tiles.init(ifd, imgdata.sizes, libraw_internal_data.unpacker_data,
             libraw_internal_data.unpacker_data.order,
             libraw_internal_data.internal_data.input);
  if (tiles.tOffsets.size() < 1 || tiles.tBytes.size() < 1)
    throw LIBRAW_EXCEPTION_DECODE_RAW;

  const unsigned cpp = unsigned(ifd->samples);
  const unsigned white =
      imgdata.color.maximum ? unsigned(imgdata.color.maximum) : 65535u;
  const jxl_format fmt = cpp == 3 ? JXLDEC_FORMAT_RGB48 : JXLDEC_FORMAT_GRAY16;
  const INT64 cap = INT64(imgdata.rawparams.max_raw_memory_mb) * 1024 * 1024;

  g_jxl_message[0] = 0;
  JxlContext ctx;
  if (!ctx.p) throw LIBRAW_EXCEPTION_ALLOC;
  // The strip layout is the TIFF's, not the codestream's: never let the
  // decoder rotate what it finds.
  jxl_ctx_set_keep_orientation(ctx.p, 1);

  std::vector<unsigned char> in;
  std::vector<unsigned short> out;

  for (int t = 0; t < tiles.tileCnt; ++t)
  {
    checkCancel();

    if (t >= int(tiles.tOffsets.size()) || t >= int(tiles.tBytes.size()) ||
        tiles.tBytes[t] < 8 || INT64(tiles.tBytes[t]) > cap)
      throw LIBRAW_EXCEPTION_DECODE_RAW;

    libraw_internal_data.internal_data.input->seek(tiles.tOffsets[t], SEEK_SET);
    in.resize(size_t(tiles.tBytes[t]));
    if (libraw_internal_data.internal_data.input->read(in.data(), 1, in.size()) !=
        size_t(tiles.tBytes[t]))
      derror();

    const jxl_signature sig = jxl_signature_check(in.data(), in.size());
    if (sig != JXLDEC_SIG_CODESTREAM && sig != JXLDEC_SIG_CONTAINER)
      throw LIBRAW_EXCEPTION_DECODE_RAW;

    JxlDoc doc(jxl_doc_open(ctx.p, in.data(), in.size()));
    if (!doc.p) throw LIBRAW_EXCEPTION_DECODE_RAW;

    jxl_image_info info;
    ZERO(info);
    if (jxl_doc_info(doc.p, &info) != 0) throw LIBRAW_EXCEPTION_DECODE_RAW;

    // Integer samples only: jxldec has no floating-point output.
    if (info.exponent_bits != 0 || info.bits_per_sample < 1 ||
        info.bits_per_sample > 16 || info.width < 1 || info.height < 1 ||
        info.num_color_channels != int(cpp) || info.num_extra_channels != 0 ||
        info.num_frames != 1)
    {
      jxl_fail("this JPEG XL compression stream is not decodable here"
               " (%dx%d, %d colour + %d extra channels, %d bits, %d exponent bits,"
               " %d frames; the file says %u colours)",
               info.width, info.height, info.num_color_channels,
               info.num_extra_channels, info.bits_per_sample, info.exponent_bits,
               info.num_frames, cpp);
      throw LIBRAW_EXCEPTION_UNSUPPORTED_FORMAT;
    }

    const INT64 pixBytes = INT64(info.width) * INT64(info.height) * INT64(cpp) * 2;
    if (pixBytes > cap) throw LIBRAW_EXCEPTION_TOOBIG;

    const unsigned bits = unsigned(info.bits_per_sample);
    const unsigned codeMax = bits >= 16 ? 65535u : ((1u << bits) - 1u);
    const unsigned target = white > codeMax ? white : codeMax;

    out.resize(size_t(info.width) * size_t(info.height) * cpp);
    if (jxl_frame_render_into(doc.p, 0, fmt, (unsigned char*)out.data(),
                              int(size_t(info.width) * cpp * 2)) != 0)
      throw LIBRAW_EXCEPTION_DECODE_RAW;

    const unsigned x0 = unsigned(t % int(tiles.tilesH)) * tiles.tileWidth;
    const unsigned y0 = unsigned(t / int(tiles.tilesH)) * tiles.tileHeight;
    if (x0 >= imgdata.sizes.raw_width || y0 >= imgdata.sizes.raw_height)
      throw LIBRAW_EXCEPTION_DECODE_RAW;

    // An edge tile's codestream can be wider or taller than the space left in
    // the image; copy only what exists on both sides.
    const unsigned cols = MIN(MIN(tiles.tileWidth,
                                 unsigned(imgdata.sizes.raw_width) - x0),
                              unsigned(info.width));
    const unsigned rows = MIN(MIN(tiles.tileHeight,
                                 unsigned(imgdata.sizes.raw_height) - y0),
                              unsigned(info.height));

    for (unsigned r = 0; r < rows; ++r)
    {
      const unsigned short *src = out.data() + size_t(r) * size_t(info.width) * cpp;
      const size_t dstRow =
          size_t(y0 + r) * size_t(imgdata.sizes.raw_width) + x0;
      if (imgdata.rawdata.raw_image)
        for (unsigned c = 0; c < cols; ++c)
          imgdata.rawdata.raw_image[dstRow + c] =
              imgdata.color.curve[jxl_scale_sample(src[c], target)];
      else
        for (unsigned c = 0; c < cols; ++c)
        {
          unsigned short *px = imgdata.image[dstRow + c];
          for (unsigned k = 0; k < cpp; ++k)
            px[k] = imgdata.color.curve[jxl_scale_sample(src[c * cpp + k], target)];
        }
    }
  }
}

'''


def edit(path, old, new, count=1):
    with open(path, "r", encoding="utf-8", errors="surrogateescape") as f:
        s = f.read()
    if new in s:
        return False
    n = s.count(old)
    assert n == count, "%s: anchor appears %d times, expected %d\n%r" % (
        path, n, count, old[:120])
    s = s.replace(old, new, count)
    with open(path, "w", encoding="utf-8", errors="surrogateescape") as f:
        f.write(s)
    return True


fp = src + "/src/decoders/fp_dng.cpp"
with open(fp, "r", encoding="utf-8", errors="surrogateescape") as f:
    body = f.read()
if MARK not in body:
    edit(fp,
         '#include "../../internal/libraw_cxx_defs.h"\n',
         '#include "../../internal/libraw_cxx_defs.h"\n'
         '#include <cstdarg>\n'
         '#include <cstdio>\n'
         '#include "jxl.h"\n')
    edit(fp,
         "#ifdef USE_ZLIB\nvoid LibRaw::deflate_dng_load_raw()\n",
         CODE + "#ifdef USE_ZLIB\nvoid LibRaw::deflate_dng_load_raw()\n")
else:
    print("  fp_dng.cpp: loader already present")

edit(src + "/src/metadata/identify.cpp",
     "      load_raw = &LibRaw::jxl_dng_load_raw_placeholder;\n",
     "      load_raw = &LibRaw::jxl_dng_load_raw;\n")

edit(src + "/src/utils/decoder_info.cpp",
     "  else if (load_raw == &LibRaw::jxl_dng_load_raw_placeholder)\n",
     "  else if (load_raw == &LibRaw::jxl_dng_load_raw)\n"
     "  {\n"
     "    d_info->decoder_name = \"jxl_dng_load_raw()\";\n"
     "    // ADOBECOPYPIXEL keeps `raw_image` out of the way so the loader writes\n"
     "    // into `image`; HASCURVE because `curve[]` is applied per sample, the\n"
     "    // same as every other DNG loader.\n"
     "    d_info->decoder_flags =\n"
     "        LIBRAW_DECODER_HASCURVE | LIBRAW_DECODER_ADOBECOPYPIXEL;\n"
     "  }\n"
     "  else if (load_raw == &LibRaw::jxl_dng_load_raw_placeholder)\n")

edit(src + "/internal/libraw_internal_funcs.h",
     "\tvoid        jxl_dng_load_raw_placeholder();\n",
     "\tvoid        jxl_dng_load_raw_placeholder();\n"
     "\tvoid        jxl_dng_load_raw();\n")

print("  libraw-jxl-dng.py: patched")
