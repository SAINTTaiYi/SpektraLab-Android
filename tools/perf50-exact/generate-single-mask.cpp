#define FOTUFILM_HALIDE_ENABLED 1
#define FOTUFILM_HALIDE_AOT_GENERATOR 1
#include "engine/Pipeline/Cpu.h"
#include <iostream>
int main(int argc,char** argv){
 if(argc<3)return 2; const int mask=std::stoi(argv[1],nullptr,0); Halide::Target t; t.os=Halide::Target::Android;t.arch=Halide::Target::ARM;t.bits=64;
 std::string name=argv[2];fotufilm::pipelines::DevelopPipeline dev(mask,"_android_develop",true);dev.compile_aot(name,name,false,t,true);std::cout<<"generated "<<name<<std::endl;
}
