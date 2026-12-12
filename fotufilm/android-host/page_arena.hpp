#pragma once
#include "s60_fotu_route.hpp"
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstddef>
#include <cstdlib>
#include <sys/mman.h>

// Only for single-flight develop calls. This pool owns storage, never values.
// Use lazy anonymous pages, no prefault, no pin, no outstanding GPU work.
// Keeping it below one GiB and scoped to develop_bands prevents overlap with
// libjpeg's optimized coding coefficient arrays later in the same export.
class FhPageArena {
    static constexpr size_t kCap=768ull<<20, kAlign=64;
    struct Range { size_t offset=0,size=0; bool used=false; };
    std::array<Range,128> entries_{};
    size_t count_=0, live_=0, peak_=0, span_=0;
    uint64_t bytes_=0, misses_=0, requests_=0, reused_=0;
    uint8_t* memory_=nullptr;
    bool best_fit_=false;
    // Caller holds CpuScratch's existing mutex. The list is address-ordered.
    void erase(size_t i) noexcept {
        for (size_t j=i; j+1<count_; ++j) entries_[j]=entries_[j+1];
        entries_[--count_]={};
    }
public:
    FhPageArena()=default;
    FhPageArena(const FhPageArena&)=delete;
    FhPageArena& operator=(const FhPageArena&)=delete;
    bool start() noexcept {
        void* p=::mmap(nullptr,kCap,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
        if (p==MAP_FAILED || !p) return false;
        memory_=static_cast<uint8_t*>(p);
        const char* mode=fh_s60::option("FH_S60_ARENA_BEST_FIT");
        best_fit_=mode && mode[0]=='1' && mode[1]=='\0';
        entries_[0]={0,kCap,false}; count_=1;
        return true;
    }
    bool active() const noexcept {return memory_!=nullptr;}
    bool owns(void* p) const noexcept {
        const auto u=reinterpret_cast<uintptr_t>(p), b=reinterpret_cast<uintptr_t>(memory_);
        return memory_ && u>=b && u-b<kCap;
    }
    void* get(size_t n) noexcept {
        ++requests_;
        if (n>kCap-3*kAlign) {++misses_;return nullptr;}
        // A padded 64-byte alignment preserves Halide's legal vector read
        // before/after an allocation even when neighbouring buffers are live.
        const size_t size=((n+kAlign-1)&~(kAlign-1))+2*kAlign;
        // First-fit on lowest addresses: after one stage frees temporaries we
        // use the same dirty pages rather than ask malloc for a new mapping.
        size_t i=count_;
        for (size_t j=0;j<count_;++j) {
            const auto& e=entries_[j];
            if (e.used || e.size<size) continue;
            if (i==count_ || e.size<entries_[i].size) i=j;
            // Preserve the old leftmost tie break. For a fixed-cap pool the
            // tightest fitting range leaves large runs intact for later planes.
            if (!best_fit_ || e.size==size) break;
        }
        if (i==count_ || (entries_[i].size>size && count_==entries_.size())) {++misses_;return nullptr;}
        const auto prev=entries_[i];
        if (prev.size>size) {
            for (size_t j=count_; j>i+1; --j) entries_[j]=entries_[j-1];
            entries_[i+1]={prev.offset+size,prev.size-size,false}; ++count_;
        }
        entries_[i]={prev.offset,size,true};
        live_+=size; peak_=std::max(peak_,live_); bytes_+=n;
        if (prev.offset<span_) reused_+=std::min(size,span_-prev.offset);
        span_=std::max(span_,prev.offset+size);
        return memory_+prev.offset+kAlign;
    }
    bool put(void* p) noexcept {
        if (!owns(p)) return false;
        size_t i=0;
        while (i<count_ && memory_+entries_[i].offset+kAlign!=p) ++i;
        if (i==count_ || !entries_[i].used) std::abort();
        live_-=entries_[i].size; entries_[i].used=false;
        if (i+1<count_ && !entries_[i+1].used) {entries_[i].size+=entries_[i+1].size; erase(i+1);}
        if (i>0 && !entries_[i-1].used) {entries_[i-1].size+=entries_[i].size; erase(i);}
        return true;
    }
    void report() const noexcept {
        if (!memory_) return;
        std::fprintf(stderr,"[s60-arena-fit] mode=%s cap_mib=%zu\n",best_fit_?"best":"first",kCap/(1u<<20));
        std::fprintf(stderr,"[s60-page-arena] cap_mib=%zu requests=%llu misses=%llu peak_live_mib=%.3f span_mib=%.3f request_mib=%.3f reused_mib=%.3f live_bytes=%zu\n",
            kCap/(1u<<20), (unsigned long long)requests_, (unsigned long long)misses_,
            double(peak_)/(1u<<20),double(span_)/(1u<<20),double(bytes_)/(1u<<20),double(reused_)/(1u<<20),live_);
    }
    ~FhPageArena() noexcept {
        if (memory_) ::munmap(memory_,kCap);
    }
};
