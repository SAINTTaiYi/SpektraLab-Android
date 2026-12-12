// pack_unpack.cpp -- the first-launch unpacker for assets/pack.lz.
//
// The package carries its big asset trees (the engine's measured profiles and
// spectral constants, the second engine's 462 film/paper configurations, the
// print-frame PNGs, the lens database) as one LZMA stream instead of nine
// thousand individually-deflated zip entries.  Deflate's 32 KiB window cannot
// see that two of those configurations are 99% identical, so the zip paid
// 5.34 MiB for a set of files that LZMA stores in 0.41 MiB.  Total: 10 MiB.
//
// The decoder is the public-domain LZMA SDK's LzmaDec.c, vendored under
// cpp/lzma/ -- no liblzma, no shared object to load, no ABI bet against a
// system library whose exported symbols differ per Android release.
//
// Deliberately no C++ standard library: this object is loaded before anything
// else works, so it must depend on nothing but libc.  (std::string and
// std::vector would add a DT_NEEDED on libc++_shared, i.e. one more thing that
// can fail before the first frame is drawn.)
//
// Container: "SPKPACK1" | u32 version | u32 count | count x (u16 pathLen,
// path, u64 size, u32 crc32) | the file bytes in that order.  The index comes
// first, so a truncated package is rejected before a single file is created.
#define _FILE_OFFSET_BITS 64

#include <errno.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include "lzma/LzmaDec.h"

namespace {

constexpr char kMagic[8] = { 'S', 'P', 'K', 'P', 'A', 'C', 'K', '1' };
constexpr size_t kInBuf = 1u << 20;
constexpr size_t kOutBuf = 1u << 20;
constexpr size_t kPathMax = 1024;

void* packAlloc(ISzAllocPtr, size_t size) { return malloc(size); }
void packFree(ISzAllocPtr, void* address) { free(address); }
ISzAlloc g_alloc = { packAlloc, packFree };

uint32_t crcTable[256];
bool crcReady = false;

void makeCrcTable() {
    for (uint32_t i = 0; i < 256; ++i) {
        uint32_t c = i;
        for (int k = 0; k < 8; ++k) c = (c & 1) ? (0xEDB88320u ^ (c >> 1)) : (c >> 1);
        crcTable[i] = c;
    }
    crcReady = true;
}

uint32_t crc32Of(const unsigned char* data, size_t n, uint32_t seed = 0xFFFFFFFFu) {
    if (!crcReady) makeCrcTable();
    uint32_t c = seed;
    for (size_t i = 0; i < n; ++i) c = crcTable[(c ^ data[i]) & 0xFF] ^ (c >> 8);
    return c;
}

uint16_t le16(const unsigned char* p) { return (uint16_t) (p[0] | (p[1] << 8)); }
uint32_t le32(const unsigned char* p) {
    return (uint32_t) p[0] | ((uint32_t) p[1] << 8) | ((uint32_t) p[2] << 16) | ((uint32_t) p[3] << 24);
}
uint64_t le64(const unsigned char* p) {
    uint64_t v = 0;
    for (int i = 7; i >= 0; --i) v = (v << 8) | p[i];
    return v;
}

/** One LZMA stream over a byte range of an open file descriptor. */
struct LzStream {
    int fd = -1;
    int64_t base = 0, length = 0, fed = 0;
    CLzmaDec dec{};
    bool allocated = false, finished = false;
    unsigned char* in = nullptr;
    unsigned char* out = nullptr;
    size_t inPos = 0, inLen = 0, outPos = 0, outLen = 0;

    ~LzStream() {
        if (allocated) LzmaDec_Free(&dec, &g_alloc);
        free(in);
        free(out);
    }

    bool open(int fdIn, int64_t offset, int64_t len, int64_t* bad) {
        fd = fdIn; base = offset; length = len;
        in = (unsigned char*) malloc(kInBuf);
        out = (unsigned char*) malloc(kOutBuf);
        if (in == nullptr || out == nullptr) { *bad = 1; return false; }
        unsigned char header[13];
        if (len < 13) { *bad = 2; return false; }
        if (::pread(fd, header, sizeof header, (off_t) offset) != (ssize_t) sizeof header) {
            *bad = 2; return false;
        }
        base += 13; length = len - 13; fed = 0;
        LzmaDec_Construct(&dec);
        if (LzmaDec_Allocate(&dec, header, 5, &g_alloc) != SZ_OK) { *bad = 3; return false; }
        allocated = true;
        LzmaDec_Init(&dec);
        return true;
    }

    bool fillIn() {
        if (inPos < inLen) return true;
        if (fed >= length) return false;
        const int64_t remain = length - fed;
        const size_t want = remain < (int64_t) kInBuf ? (size_t) remain : kInBuf;
        const ssize_t n = ::pread(fd, in, want, (off_t) (base + fed));
        if (n <= 0) return false;
        fed += n; inLen = (size_t) n; inPos = 0;
        return true;
    }

    /** Decode one more output block. 1 = produced, 0 = nothing left, -1 = bad. */
    int pump() {
        if (finished) return 0;
        if (!fillIn() && inPos >= inLen) return 0;
        size_t destLen = kOutBuf;
        size_t srcLen = inLen - inPos;
        ELzmaStatus status = LZMA_STATUS_NOT_SPECIFIED;
        const SRes r = LzmaDec_DecodeToBuf(&dec, out, &destLen, in + inPos,
                                           &srcLen, LZMA_FINISH_ANY, &status);
        inPos += srcLen;
        outPos = 0; outLen = destLen;
        if (r != SZ_OK) return -1;
        if (status == LZMA_STATUS_FINISHED_WITH_MARK) finished = true;
        if (destLen == 0 && srcLen == 0) finished = true;
        return destLen ? 1 : 0;
    }

    /** Exactly n bytes, or a short count when the stream ends. */
    size_t readSome(void* dst, size_t n) {
        unsigned char* p = (unsigned char*) dst;
        size_t got = 0;
        while (got < n) {
            if (outPos >= outLen) {
                if (pump() <= 0) break;
            }
            size_t take = outLen - outPos;
            if (take > n - got) take = n - got;
            memcpy(p + got, out + outPos, take);
            outPos += take; got += take;
        }
        return got;
    }
};

bool safePath(const char* rel, size_t len) {
    if (len == 0 || len > kPathMax) return false;
    if (rel[0] == '/' || rel[0] == '\\') return false;
    for (size_t i = 0; i < len; ++i) {
        if (rel[i] == '\\' || rel[i] == '\0') return false;
        if (rel[i] == '/' && i + 1 < len && rel[i + 1] == '/') return false;
    }
    size_t start = 0;
    while (start <= len) {
        size_t end = start;
        while (end < len && rel[end] != '/') ++end;
        const size_t n = end - start;
        if (n == 0) return false;
        if (n == 1 && rel[start] == '.') return false;
        if (n == 2 && rel[start] == '.' && rel[start + 1] == '.') return false;
        if (end == len) break;
        start = end + 1;
    }
    return true;
}

bool mkdirs(const char* path) {
    char acc[kPathMax * 2];
    const size_t len = strlen(path);
    if (len >= sizeof acc) return false;
    size_t i = 0, o = 0;
    if (path[0] == '/') acc[o++] = '/', i = 1;
    while (i <= len) {
        size_t j = i;
        while (j < len && path[j] != '/') ++j;
        if (j > i) {
            if (o > 0 && acc[o - 1] != '/') acc[o++] = '/';
            if (o + (j - i) >= sizeof acc) return false;
            memcpy(acc + o, path + i, j - i);
            o += j - i;
            acc[o] = '\0';
            if (::mkdir(acc, 0755) != 0 && errno != EEXIST) return false;
        }
        if (j == len) break;
        i = j + 1;
    }
    return true;
}

struct Entry {
    char* path;
    uint64_t size;
    uint32_t crc;
};

/**
 * Unpacks one container into root.  Returns 0 or a negative code:
 *   -1 read, -2 container, -3 crc, -4 disk, -5 path, -6 decoder.
 * `onFile(done, total)` is called every few files; `total` is known up front.
 */
template <typename Progress>
int unpack(int fd, int64_t offset, int64_t length, const char* root, Progress onFile) {
    LzStream lz;
    int64_t bad = 0;
    if (!lz.open(fd, offset, length, &bad)) return bad == 3 ? -6 : -2;

    unsigned char head[16];
    if (lz.readSome(head, 16) != 16) return -2;
    if (memcmp(head, kMagic, 8) != 0) return -2;
    const uint32_t version = le32(head + 8);
    const uint32_t count = le32(head + 12);
    if (version != 1 || count == 0 || count > 200000) return -2;

    Entry* entries = (Entry*) calloc(count, sizeof(Entry));
    if (entries == nullptr) return -4;
    int rc = 0;
    unsigned char fix[12];
    for (uint32_t i = 0; i < count && rc == 0; ++i) {
        if (lz.readSome(fix, 2) != 2) { rc = -2; break; }
        const uint16_t pathLen = le16(fix);
        if (pathLen == 0 || pathLen > kPathMax) { rc = -2; break; }
        entries[i].path = (char*) malloc((size_t) pathLen + 1);
        if (entries[i].path == nullptr) { rc = -4; break; }
        if (lz.readSome(entries[i].path, pathLen) != pathLen) { rc = -2; break; }
        entries[i].path[pathLen] = '\0';
        if (lz.readSome(fix, 12) != 12) { rc = -2; break; }
        entries[i].size = le64(fix);
        entries[i].crc = le32(fix + 8);
        if (!safePath(entries[i].path, pathLen)) { rc = -5; break; }
    }

    unsigned char* buf = (unsigned char*) malloc(kOutBuf);
    if (rc == 0 && buf == nullptr) rc = -4;
    if (rc == 0 && !mkdirs(root)) rc = -4;

    for (uint32_t i = 0; rc == 0 && i < count; ++i) {
        const Entry& e = entries[i];
        char full[kPathMax * 2];
        const int n = snprintf(full, sizeof full, "%s/%s", root, e.path);
        if (n <= 0 || (size_t) n >= sizeof full) { rc = -5; break; }
        char* slash = strrchr(full, '/');
        if (slash != nullptr) { *slash = '\0'; if (!mkdirs(full)) { rc = -4; break; } *slash = '/'; }
        const int out = ::open(full, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
        if (out < 0) { rc = -4; break; }
        uint64_t left = e.size;
        uint32_t crc = 0xFFFFFFFFu;
        bool ok = true;
        while (left > 0) {
            const size_t want = left < (uint64_t) kOutBuf ? (size_t) left : kOutBuf;
            const size_t got = lz.readSome(buf, want);
            if (got != want) { ok = false; break; }
            crc = crc32Of(buf, got, crc);
            size_t written = 0;
            while (written < got) {
                const ssize_t w = ::write(out, buf + written, got - written);
                if (w <= 0) { ok = false; break; }
                written += (size_t) w;
            }
            if (!ok) break;
            left -= got;
        }
        ::close(out);
        if (!ok) { rc = -1; break; }
        if ((crc ^ 0xFFFFFFFFu) != e.crc) { rc = -3; break; }
        if (((i + 1) % 8) == 0 || i + 1 == count) onFile((int) (i + 1), (int) count);
    }

    free(buf);
    for (uint32_t i = 0; i < count; ++i) free(entries[i].path);
    free(entries);
    return rc;
}

}  // namespace

#ifdef PACK_HOST
// Host harness: pack_unpack_host <pack.lz> <outdir> [offset]
int main(int argc, char** argv) {
    if (argc < 3) { fprintf(stderr, "usage: %s pack.lz outdir [offset]\n", argv[0]); return 2; }
    const int fd = ::open(argv[1], O_RDONLY | O_CLOEXEC);
    if (fd < 0) { perror("open"); return 3; }
    struct stat st{};
    if (::fstat(fd, &st) != 0) return 4;
    const int64_t off = argc > 3 ? atoll(argv[3]) : 0;
    const int rc = unpack(fd, off, (int64_t) st.st_size - off, argv[2],
                          [](int done, int total) {
                              if (done % 160 == 0 || done == total)
                                  fprintf(stderr, "%d / %d\n", done, total);
                          });
    fprintf(stderr, "rc=%d\n", rc);
    ::close(fd);
    return rc == 0 ? 0 : 1;
}
#else
#include <jni.h>

extern "C" JNIEXPORT jint JNICALL
Java_app_spektralab_engine_AssetPack_nativeUnpack(
        JNIEnv* env, jclass, jint fd, jlong offset, jlong length, jstring outDir, jobject progress) {
    if (outDir == nullptr) return -5;
    const char* dir = env->GetStringUTFChars(outDir, nullptr);
    if (dir == nullptr) return -5;
    jclass cls = progress ? env->GetObjectClass(progress) : nullptr;
    jmethodID call = nullptr;
    if (cls != nullptr) {
        call = env->GetMethodID(cls, "onFile", "(II)V");
        if (call == nullptr) { env->ExceptionClear(); cls = nullptr; }
    }
    const int rc = unpack(fd, (int64_t) offset, (int64_t) length, dir,
                          [&](int done, int total) {
                              if (cls != nullptr) env->CallVoidMethod(progress, call, done, total);
                          });
    env->ReleaseStringUTFChars(outDir, dir);
    return rc;
}
#endif
