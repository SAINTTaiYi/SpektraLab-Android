#ifndef FOTOFILM_HOST_PAR_HPP
#define FOTOFILM_HOST_PAR_HPP

// The three tables are 33^3 independent cells each. Building them is the only part of a first
// render that is pure arithmetic over the stock and the sheet, so it is also the only part that
// spreads over the cores without touching a single value: every cell reads the same const
// objects and writes its own four floats. Measured on this phone, a colour negative's set goes
// from 406 ms to 86 ms, and a transparency's from 1450 ms to 380 ms.
//
// `FOTU_TABLE_THREADS=1` puts it back on one thread -- that is the A/B for the bit-exact claim.

#include <algorithm>
#include <atomic>
#include <cstdlib>
#include <thread>
#include <vector>

namespace par {

inline int threads() {
    static const int count = [] {
        const char *env = std::getenv("FOTU_TABLE_THREADS");
        int want = (env && *env) ? std::atoi(env) : 0;
        if (want <= 0) want = int(std::thread::hardware_concurrency());
        if (want <= 0) want = 1;
        return std::min(want, 8);
    }();
    return count;
}

/// Runs `fn(i)` once for every i in [0, n). Each i must write only its own output.
template <typename Fn>
inline void cells(size_t n, size_t grain, Fn &&fn) {
    const int want = threads();
    if (want <= 1 || n <= grain) {
        for (size_t i = 0; i < n; ++i) fn(i);
        return;
    }
    const int workers = std::min<int>(want, int((n + grain - 1) / grain));
    std::atomic<size_t> next{0};
    std::vector<std::thread> pool;
    pool.reserve(size_t(workers));
    for (int w = 0; w < workers; ++w) {
        pool.emplace_back([&] {
            for (;;) {
                const size_t begin = next.fetch_add(grain, std::memory_order_relaxed);
                if (begin >= n) return;
                const size_t end = std::min(n, begin + grain);
                for (size_t i = begin; i < end; ++i) fn(i);
            }
        });
    }
    for (std::thread &t : pool) t.join();
}

}  // namespace par

#endif
