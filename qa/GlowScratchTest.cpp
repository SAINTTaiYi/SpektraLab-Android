// SPDX-License-Identifier: GPL-3.0-or-later
#include "glow_scratch.hpp"
#include "lrglow.hpp"
#include <cassert>
#include <cstdio>
#include <memory>
int main(int argc, char** argv) {
    assert(argc==2); constexpr int w=1901, h=1179;
    const size_t n = size_t(w)*h*3;
    lrglow::scratch::Plane in(n), reference(n);
    for (size_t i=0; i<n; ++i) in[i]=float((i*281u+((i/w)&1023u))&1023u)/1023.f;
    assert(lrglow::scratch::directory==nullptr);
    for(int k=0;k<5;++k) {
        lrglow::Params p; p.style=k; p.amount=.78f; p.range=.22f; p.spread=.44f;
        p.warmth=.30f; p.direction=-31.f; p.softness=.73f;
        std::memcpy(reference.data(),in.data(),n*sizeof(float));
        lrglow::apply(reference.data(),w,h,p);
        {
            lrglow::scratch::Scope scope(std::string(argv[1])+"/output.jpg");
            lrglow::scratch::Plane mapped(n);
            std::memcpy(mapped.data(),in.data(),n*sizeof(float));
            lrglow::apply(mapped.data(),w,h,p);
            assert(std::memcmp(mapped.data(),reference.data(),n*sizeof(float))==0);
        }
        assert(lrglow::scratch::directory==nullptr);
        std::printf("PASS glow style %d at %dx%d: RAM vs disk-backed float result bit-exact\n",k,w,h);
    }
    bool denied=false;
    try { lrglow::scratch::Scope scope(std::string(argv[1])+"/missing-dir/out.jpg"); lrglow::scratch::Plane mustFail(n); }
    catch (const std::runtime_error& e) { denied=std::strstr(e.what(),"glow scratch open")!=nullptr; }
    assert(denied && lrglow::scratch::directory==nullptr);
    std::puts("PASS scratch unavailable fails explicitly, no silent effect omission");
}
