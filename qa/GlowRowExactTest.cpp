// SPDX-License-Identifier: GPL-3.0-or-later
#include "lrglow.hpp"
#include <algorithm>
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <vector>

// Independent build of the 916 translation unit: -Dlrglow=oldglow.
// Declaration and layout are unchanged.
namespace oldglow {
struct Params { int style; float amount,range,spread,warmth,direction,softness,boostGain; };
void apply(float*,int,int,const Params&,const float*);
}
struct Rows {
    float* pixels;
    size_t width;
    int written=0;
};
void read(void* p,int y,float* dst) {
    auto& r=*static_cast<Rows*>(p);
    assert(y>=r.written);
    std::copy_n(r.pixels+size_t(y)*r.width,r.width,dst);
}
void write(void* p,int y,const float* src) {
    auto& r=*static_cast<Rows*>(p);
    assert(y==r.written++);
    std::copy_n(src,r.width,r.pixels+size_t(y)*r.width);
}
int main(int argc,char** argv) {
    int max=argc==1?5:std::atoi(argv[1]);
    const int cases[][2]={{1,1},{1,59},{128,1},{37,63},{512,768},{577,1179},{1901,1179},{301,2399}};
    int n=0;
    for(auto& wh:cases) for(int style=0;style<5;++style) for(int knob=0;knob<max;++knob) {
        const int w=wh[0],h=wh[1];
        const size_t count=size_t(w)*h*3;
        std::vector<float> src(count);
        uint32_t rng=0x1738abcd;
        for(size_t i=0;i<count;++i) { rng=rng*1664525u+1013904223u;src[i]=float(rng>>16)/65535.f; }
        for(size_t i=0;i<count;i+=43)src[i]=1.f;
        std::vector<float> ref=src, same=src;
        lrglow::Params p; p.style=style; p.amount=knob==4?0.f:.85f; p.range=knob<3?.42f:1.f;
        p.spread=knob==0?0.f:knob==1?.44f:knob==2?1.f:0.2f;
        p.warmth=knob%2?.65f:-.35f; p.direction=knob%2?58.f:-36.f; p.softness=.77f;
        oldglow::Params r{p.style,p.amount,p.range,p.spread,p.warmth,p.direction,p.softness,p.boostGain};
        oldglow::apply(ref.data(),w,h,r,nullptr);
        lrglow::apply(same.data(),w,h,p);
        if (std::memcmp(ref.data(),same.data(),count*sizeof(float))!=0) {
            std::fprintf(stderr,"old preview mismatch %dx%d style=%d knob=%d\n",w,h,style,knob);return 1;
        }
        Rows rows{src.data(),size_t(w)*3};
        lrglow::applyExportRows(w,h,p,&rows,read,write);
        assert(rows.written==h);
        if (std::memcmp(ref.data(),src.data(),count*sizeof(float))!=0) {
            size_t i=0;while(i<count&&std::memcmp(&src[i],&ref[i],4)==0)++i;
            std::fprintf(stderr,"rows mismatch %dx%d style=%d knob=%d %zu (%a vs %a)\n",w,h,style,knob,i,src[i],ref[i]);return 2;
        }
        ++n;
    }
    std::printf("PASS %d cases: 916 whole-frame, unchanged preview arithmetic and new rows are bit-exact\n",n);
}
