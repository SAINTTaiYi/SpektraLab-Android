// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "s60_fotu_route.hpp"
#include "HalideRuntime.h"
#include <array>
#include <mutex>
#include <cstdlib>
#include <cstdio>
#include "page_arena.hpp"

// Probe: reuse only byte storage during the serialized still render. Halide's
// own aligned allocation/free pair is preserved and the cache dies at the
// return of develop_bands, even on cancel. This holds no live image afterward.
class CpuScratch {
    static constexpr size_t cache_limit = 384ull << 20;
    static constexpr size_t min_size = 1u << 20;
    struct Entry { void* p = nullptr; size_t n = 0; bool free = false; };
    std::array<Entry, 128> entries_{};
    size_t cached_ = 0, reused_ = 0;
    std::mutex mutex_;
    FhPageArena pages_;
    bool enabled_ = false;
    halide_malloc_t malloc_ = nullptr;
    halide_free_t free_ = nullptr;
    inline static CpuScratch* active_ = nullptr;
    static void* get(void* context, size_t n) {
        auto& self = *active_;
        if (self.pages_.active()) {
            if (context || n < min_size) return self.malloc_(context,n);
            {
                std::lock_guard<std::mutex> lock(self.mutex_);
                if (void* p=self.pages_.get(n)) return p;
            }
            return self.malloc_(context,n);
        }
        if (context || n < min_size || n > cache_limit / 2) return self.malloc_(context, n);
        std::lock_guard<std::mutex> lock(self.mutex_);
        Entry* slot = nullptr;
        for (Entry& e : self.entries_) {
            if (!e.p && !slot) slot = &e;
            if (e.free && e.n == n) {
                e.free = false;
                self.cached_ -= n;
                self.reused_ += n;
                return e.p;
            }
        }
        void* p = self.malloc_(context, n);
        if (p && slot) *slot = {p, n, false};
        return p;
    }
    static void put(void* context, void* p) {
        auto& self = *active_;
        if (!p) return;
        std::lock_guard<std::mutex> lock(self.mutex_);
        if (self.pages_.put(p)) return;
        for (Entry& e : self.entries_) if (e.p == p) {
            if (e.n <= cache_limit - self.cached_) {
                self.cached_ += e.n;
                e.free = true;
                return;
            }
            e = {};
            break;
        }
        self.free_(context, p);
    }
public:
    explicit CpuScratch(bool enable) : enabled_(enable) {
        if (!enabled_) return;
        if (const char* mode=fh_s60::option("FH_S60_PAGE_ARENA"); mode && mode[0]=='1' && mode[1]=='\0') {
            if (!pages_.start()) std::fprintf(stderr,"[s60-page-arena] mapping unavailable, retain old allocator\n");
        }
        active_ = this;
        malloc_ = halide_set_custom_malloc(get);
        free_ = halide_set_custom_free(put);
    }
    ~CpuScratch() {
        if (!enabled_) return;
        // The region kernels are synchronous and no context escapes the call.
        halide_set_custom_malloc(malloc_);
        halide_set_custom_free(free_);
        active_ = nullptr;
        if (std::getenv("FH_STREAM_LOG")) pages_.report();
        for (const Entry& e : entries_) if (e.free) free_(nullptr, e.p);
        if (std::getenv("FH_STREAM_LOG")) std::printf("[fh-arena] recycled %.2f MiB\n", double(reused_) / (1u << 20));
    }
};
