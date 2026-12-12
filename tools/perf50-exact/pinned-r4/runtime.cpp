#include <Halide.h>
#include <iostream>
int main(int argc,char**argv) try { if(argc!=2)return 2; Halide::Target t; t.os=Halide::Target::Android;t.arch=Halide::Target::ARM;t.bits=64;Halide::compile_standalone_runtime(argv[1],t); return 0;} catch(const Halide::Error &e) {std::cerr<<e.what()<<'\n';return 3;}
