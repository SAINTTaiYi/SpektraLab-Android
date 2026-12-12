// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>
#include <sys/mman.h>
#include <fcntl.h>
#include <unistd.h>

namespace lrglow {
namespace scratch {
inline thread_local const char* directory = nullptr;

inline bool spaceExhausted(int err) noexcept { return err == ENOSPC || err == EDQUOT; }

// Expose errno independently of strerror's locale and the logging layer.
class Failure : public std::runtime_error {
    int err_;
public:
    Failure(const char* stage,int err,size_t bytes)
        : std::runtime_error(std::string("glow scratch ")+stage+": "+std::strerror(err)
              +" (requested="+std::to_string(bytes)+" B)"), err_(err) { }
    int error() const noexcept { return err_; }
};

// Only exports opt in. Every mapped plane is reserved before writing, private
// to this call, and unlinked immediately (including process death cleanup).
class Scope {
    const char* previous_ = directory;
    std::string parent_;
public:
    explicit Scope(const std::string& target) : parent_(target.substr(0, target.find_last_of('/'))) {
        if (target.find('/') == std::string::npos) parent_ = ".";
        if (parent_.empty()) parent_ = "/";
        directory = parent_.c_str();
    }
    Scope(const Scope&) = delete;
    Scope& operator=(const Scope&) = delete;
    ~Scope() { directory = previous_; }
};

class Plane {
    std::vector<float> ram_;
    float* map_ = nullptr;
    size_t count_ = 0;
public:
    Plane() = default;
    explicit Plane(size_t n) : Plane(n,8u<<20) { }
    Plane(size_t n, size_t spillFromBytes) {
        if (!n) return;
        if (n > SIZE_MAX / sizeof(float) || n > size_t(INT64_MAX) / sizeof(float))
            throw std::length_error("glow scratch plane overflows");
        const size_t bytes = n * sizeof(float);
        if (!directory || bytes < spillFromBytes) { ram_.resize(n); return; }
        std::string name = std::string(directory) + "/.spk-glow-XXXXXX";
        const int fd = mkstemp(&name[0]);
        if (fd < 0) throw Failure("open",errno,bytes);
        if (unlink(name.c_str()) != 0) {
            const int err = errno; close(fd);
            throw Failure("unlink",err,bytes);
        }
        const int err = posix_fallocate(fd, 0, off_t(bytes));
        if (err) { close(fd); throw Failure("reserve",err,bytes); }
        void* p = mmap(nullptr, bytes, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        const int mapErr = errno;
        close(fd);
        if (p == MAP_FAILED) throw Failure("map",mapErr,bytes);
        map_ = static_cast<float*>(p);
        count_ = n;
    }
    Plane(const Plane& p) : Plane(p.size()) {
        if (size()) std::memcpy(data(), p.data(), size() * sizeof(float));
    }
    Plane(Plane&& p) noexcept { swap(p); }
    Plane& operator=(Plane p) noexcept { swap(p); return *this; }
    Plane& operator=(std::vector<float>&& v) noexcept {
        Plane fresh; fresh.ram_ = std::move(v); swap(fresh); return *this;
    }
    ~Plane() { if (map_) munmap(map_, count_ * sizeof(float)); }
    float* data() { return map_ ? map_ : ram_.data(); }
    const float* data() const { return map_ ? map_ : ram_.data(); }
    size_t size() const { return map_ ? count_ : ram_.size(); }
    float& operator[](size_t n) { return data()[n]; }
    const float& operator[](size_t n) const { return data()[n]; }
    void swap(Plane& p) noexcept {
        ram_.swap(p.ram_); std::swap(map_, p.map_); std::swap(count_, p.count_);
    }
};
} // namespace scratch
} // namespace lrglow
