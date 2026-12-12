// SPDX-License-Identifier: GPL-3.0-or-later
// A dictionary of actual 8-bit RGB triples for one decode. No interpolation,
// sampling or global cache. The codec's own SceneConverter computes every entry.
#pragma once
#include "Codecs.hpp"
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <limits>
#include <new>
#include <vector>

namespace spk_exact_rgb {
using namespace ffc;
inline uint32_t rgbkey(const uint8_t *s){return (uint32_t(s[0])<<16)|(uint32_t(s[1])<<8)|s[2];}
inline bool dictionary(const Raster &r, SceneConverter &converter, float *out) {
    const size_t n=size_t(r.width)*r.height;
    if(n<4000000 || r.channels!=3 || r.samples!=Samples::U8 || r.cmyk || r.associated || r.data.size()!=n*3) return false;
    constexpr unsigned W=1u<<18, shards=8;
    std::vector<uint64_t> bits(size_t(W)*shards,0);
    parallelRows(shards*16,[&](uint32_t lo,uint32_t hi){
        for(unsigned s=(lo+15)/16;s*16<hi;++s){
            auto *b=bits.data()+s*W; size_t a=n*s/shards, z=n*(s+1)/shards;
            for(size_t i=a;i<z;++i){unsigned k=rgbkey(&r.data[i*3]);b[k>>6]|=uint64_t(1)<<(k&63);}
        }
    });
    std::vector<uint32_t> base(W); unsigned nkey=0;
    for(unsigned w=0;w<W;++w){uint64_t u=bits[w]; for(unsigned s=1;s<shards;++s)u|=bits[w+s*W];bits[w]=u;base[w]=nkey;nkey+=__builtin_popcountll(u);}
    if(std::getenv("FH_DECODE_LOG"))std::fprintf(stderr,"[palette] %zu px %u unique RGB24\n",n,nkey);
    // Avoid retaining a large table on noisy high-entropy inputs: direct row
    // conversion uses the same converter, and does not require a second frame.
    if(nkey>std::min<size_t>(2u<<20,n/4))return false;
    std::vector<uint8_t> keys(size_t(nkey)*3);
    for(unsigned w=0;w<W;++w){unsigned j=base[w];uint64_t u=bits[w];while(u){unsigned k=w*64+__builtin_ctzll(u);u&=u-1;keys[j*3]=k>>16;keys[j*3+1]=k>>8;keys[j*3+2]=k;++j;}}
    std::vector<float> values(size_t(nkey)*4);
    // Bounded row widths: upstream row() allocates two temporary float triples.
    unsigned blocks=(nkey+2047)/2048;
    parallelRows(blocks,[&](uint32_t begin,uint32_t end){for(unsigned b=begin;b<end;++b){unsigned j=b*2048;converter.row(keys.data()+size_t(j)*3,std::min(2048u,nkey-j),values.data()+size_t(j)*4);}});
    parallelRows(r.height,[&](uint32_t begin,uint32_t end){
        size_t z=size_t(end)*r.width;for(size_t i=size_t(begin)*r.width;i<z;++i){
            unsigned k=rgbkey(&r.data[i*3]),w=k>>6;uint64_t lower=(uint64_t(1)<<(k&63))-1;
            unsigned j=base[w]+__builtin_popcountll(bits[w]&lower);std::memcpy(out+i*4,values.data()+size_t(j)*4,16);
        }
    }); return true;
}
inline void direct(const Raster &r, bool linear, ffc_image &out){
    const size_t n=size_t(r.width)*r.height;
    if(!n || n>std::numeric_limits<size_t>::max()/16 || r.data.size()!=n*3)throw Failure("Invalid RGB dimensions.");
    // The caller already owns the ffc_image. Its normal C error path frees rgba.
    out.rgba=static_cast<float*>(std::malloc(n*16));if(!out.rgba)throw std::bad_alloc();
    SceneConverter converter(r,linear);bool ok=false;
    try{ok=dictionary(r,converter,out.rgba);}catch(const std::bad_alloc&){/* release optional scratch, then fill every row */}
    if(!ok){parallelRows(r.height,[&](uint32_t a,uint32_t b){for(uint32_t y=a;y<b;++y){size_t i=size_t(y)*r.width;converter.row(r.data.data()+i*3,r.width,out.rgba+i*4);}});}
    out.width=r.width;out.height=r.height;
}
} // namespace spk_exact_rgb
