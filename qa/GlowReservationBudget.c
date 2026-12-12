// SPDX-License-Identifier: GPL-3.0-or-later
// QA-only LD_PRELOAD, never linked or packaged in the app. Throttle only the
// optical allocator; do not fill /data or affect the source/read/album paths.
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

int posix_fallocate(int fd, off_t offset, off_t length) {
    static int (*actual)(int,off_t,off_t);
    static uint64_t total;
    if (!actual) actual=(int (*)(int,off_t,off_t))dlsym(RTLD_NEXT,"posix_fallocate");
    if (!actual) return ENOSYS;
    const char* cap=getenv("QA_GLOW_RESERVE_BUDGET");
    const char* trace=getenv("QA_GLOW_RESERVE_TRACE");
    if (!cap || !trace) return actual(fd,offset,length);
    char proc[64], path[4096];
    snprintf(proc,sizeof proc,"/proc/self/fd/%d",fd);
    const ssize_t n=readlink(proc,path,sizeof(path)-1);
    if (n<0) return actual(fd,offset,length);
    path[n]=0;
    const char* base=strrchr(path,'/');
    if (!base || strncmp(base,"/.spk-glow-",11)!=0) return actual(fd,offset,length);
    // Native Fotu glow is serialized by the host lock. A cumulative budget is
    // stricter than peak live allocations; released blocks are not credited.
    const uint64_t limit=strtoull(cap,NULL,10), request=(uint64_t)length;
    const int injected=(total > limit || request > limit-total);
    const int rc=injected ? ENOSPC : actual(fd,offset,length);
    if (!rc) total+=request;
    const int logfd=open(trace,O_CREAT|O_APPEND|O_WRONLY|O_CLOEXEC,0600);
    if (logfd>=0) {
        char line[180];
        const int k=snprintf(line,sizeof line,"budget=%llu requested=%llu accepted_total=%llu errno=%d injected=%d\n",
            (unsigned long long)limit,(unsigned long long)request,(unsigned long long)total,rc,injected);
        if (k>0 && k<(int)sizeof line) write(logfd,line,(size_t)k);
        close(logfd);
    }
    return rc;
}
