// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstdlib>
#include <cstring>
namespace fh_s60 {
inline thread_local bool active=false;
struct Scope {
    const bool saved=active;
    Scope() { active=false; }
    ~Scope() { active=saved; }
    Scope(const Scope&)=delete;
};
inline const char* option(const char* n) {
    if (const char* v=std::getenv(n)) return v;
    if (!active) return nullptr;
    return std::strcmp(n,"FH_R7_FUSION")==0 ? "3" : "1";
}
}
