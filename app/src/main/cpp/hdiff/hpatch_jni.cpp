/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * In-app APK delta synthesis.
 *
 * The decoder is HDiffPatch (MIT, (c) HouSisong), vendored under
 * app/src/main/cpp/hdiff/.  Only the patch side is built: patch.c,
 * file_for_patch.c and the zlib decompression plugin.  `hdiffz` on the build
 * machine writes multi-stream zlib diffs (`-c-zlib-9`), and this side applies
 * them with a fixed 4 MiB cache, so the peak is the cache plus a handful of
 * 64 KiB file buffers -- not the size of the APK.
 *
 * The output is a *byte copy* of the file `hdiffz` saw.  Android's v2/v3
 * signature is over the whole archive, so a patch that passes the SHA-256 in
 * the manifest installs exactly like a full download.
 */
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <android/log.h>
#define SPK_LOG(...) __android_log_print(ANDROID_LOG_INFO, "spkpatch", __VA_ARGS__)
#else
#define SPK_LOG(...) ((void) 0)
#endif

extern "C" {
#include "libHDiffPatch/HPatch/patch.h"
#include "libHDiffPatch/HPatch/patch_types.h"
#include "decompress_plugin_demo.h"
#include "file_for_patch.h"
}

/* One patch session.  Everything the C library sees is on this stack, so a
 * cancelled or failed call cannot leave a file descriptor behind. */
namespace {

enum {
    OK = 0,
    ERR_OPEN_OLD = -1,
    ERR_OPEN_PATCH = -2,
    ERR_OPEN_OUT = -3,
    ERR_INVALID_HEADER = -4,
    ERR_PATCH_FAILED = -5,
    ERR_CANCELLED = -6,
    ERR_OOM = -7,
};

struct Sink {
    hpatch_TStreamOutput base;
    int fd;
    hpatch_StreamPos_t high;
    hpatch_StreamPos_t total;
    hpatch_StreamPos_t lastReport;
    JNIEnv* env;
    jobject callback;
    jmethodID progress;
    int cancelled;
    int writeFailed;
};

hpatch_BOOL sink_write(const hpatch_TStreamOutput* stream,
                       hpatch_StreamPos_t pos,
                       const unsigned char* data,
                       const unsigned char* end) {
    Sink* s = (Sink*) stream->streamImport;
    size_t left = (size_t)(end - data);
    while (left > 0) {
        ssize_t n = pwrite(s->fd, data, left, (off_t) pos);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            s->writeFailed = 1;
            return hpatch_FALSE;
        }
        pos += (hpatch_StreamPos_t) n;
        data += n;
        left -= (size_t) n;
    }
    if (pos > s->high) s->high = pos;
    /* 256 KiB / one percent, whichever comes first: 120 calls for a 30 MB
     * APK, which is cheap enough to redraw a 3 dp bar from. */
    if (s->callback != nullptr && (pos - s->lastReport >= (1u << 18) || pos == s->total)) {
        s->lastReport = pos;
        jboolean keep = s->env->CallBooleanMethod(s->callback, s->progress,
                                                  (jlong) pos, (jlong) s->total);
        if (s->env->ExceptionCheck()) {
            s->env->ExceptionClear();
            keep = JNI_FALSE;
        }
        if (keep == JNI_FALSE) {
            s->cancelled = 1;
            return hpatch_FALSE;
        }
    }
    return hpatch_TRUE;
}

bool sameType(const char* a, const char* b) {
    return a != nullptr && b != nullptr && strcmp(a, b) == 0;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_app_spektralab_NativePatcher_nativeApplyPatch(
        JNIEnv* env, jclass, jstring jOld, jstring jPatch, jstring jOut, jobject callback) {
    Sink sink;
    memset(&sink, 0, sizeof(sink));
    sink.fd = -1;

    hpatch_TFileStreamInput oldIn;
    hpatch_TFileStreamInput patchIn;
    hpatch_TFileStreamInput_init(&oldIn);
    hpatch_TFileStreamInput_init(&patchIn);
    void* cache = nullptr;
    jint result = ERR_PATCH_FAILED;

    const char* oldPath = nullptr;
    const char* patchPath = nullptr;
    const char* outPath = nullptr;

    /* All declarations live above the first `goto`: a jump over an
     * initializer is ill-formed C++, and every failure below is a goto. */
    hpatch_compressedDiffInfo info;
    hpatch_TDecompress plugin;
    hpatch_TDecompress* pluginPtr = nullptr;
    const size_t cacheSize = (size_t) 4 << 20;

    if (jOld == nullptr || jPatch == nullptr || jOut == nullptr) return ERR_OPEN_OLD;
    oldPath = env->GetStringUTFChars(jOld, nullptr);
    if (oldPath == nullptr) return ERR_OOM;
    patchPath = env->GetStringUTFChars(jPatch, nullptr);
    if (patchPath == nullptr) {
        env->ReleaseStringUTFChars(jOld, oldPath);
        return ERR_OOM;
    }
    outPath = env->GetStringUTFChars(jOut, nullptr);
    if (outPath == nullptr) {
        env->ReleaseStringUTFChars(jOld, oldPath);
        env->ReleaseStringUTFChars(jPatch, patchPath);
        return ERR_OOM;
    }

    /* Resolve the callback once.  A null callback is legal: the patch still
     * runs, there is just nobody to tell. */
    if (callback != nullptr) {
        jclass cls = env->GetObjectClass(callback);
        sink.progress = env->GetMethodID(cls, "onProgress", "(JJ)Z");
        env->DeleteLocalRef(cls);
        if (sink.progress == nullptr) {
            env->ExceptionClear();
            result = ERR_OPEN_OUT;
            goto done;
        }
        sink.callback = callback;
        sink.env = env;
    }

    if (!hpatch_TFileStreamInput_open(&oldIn, oldPath)) {
        SPK_LOG("open old failed: %s (errno %d)", oldPath, errno);
        result = ERR_OPEN_OLD;
        goto done;
    }
    if (!hpatch_TFileStreamInput_open(&patchIn, patchPath)) {
        SPK_LOG("open patch failed: %s (errno %d)", patchPath, errno);
        result = ERR_OPEN_PATCH;
        goto done;
    }

    memset(&info, 0, sizeof(info));
    if (!getCompressedDiffInfo(&info, &patchIn.base) || info.newDataSize == 0) {
        result = ERR_INVALID_HEADER;
        goto done;
    }

    /* hpatch_TDecompress carries its own error state; the header's static
     * instance must not be shared between calls. */
    memset(&plugin, 0, sizeof(plugin));
    if (info.compressedCount > 0) {
        if (sameType(info.compressType, "zlib") || sameType(info.compressType, "pzlib")) {
            plugin = zlibDecompressPlugin;
            plugin.decError = hpatch_dec_ok;
            pluginPtr = &plugin;
        } else {
            result = ERR_INVALID_HEADER;
            goto done;
        }
    }

    sink.total = info.newDataSize;
    sink.fd = open(outPath, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (sink.fd < 0) {
        result = ERR_OPEN_OUT;
        goto done;
    }
    if (ftruncate(sink.fd, (off_t) info.newDataSize) != 0) {
        result = ERR_OPEN_OUT;
        goto done;
    }
    sink.base.streamImport = &sink;
    sink.base.streamSize = info.newDataSize;
    sink.base.read_writed = nullptr;
    sink.base.write = sink_write;

    /* 4 MiB is the whole working set of the patch side; `patch_decompress`
     * without a cache is the same algorithm with a 2 KiB one. */
    cache = malloc(cacheSize);
    if (cache == nullptr) {
        result = ERR_OOM;
        goto done;
    }
    if (!patch_decompress_with_cache(&sink.base, &oldIn.base, &patchIn.base, pluginPtr,
                                     (unsigned char*) cache,
                                     (unsigned char*) cache + cacheSize)) {
        if (sink.cancelled) result = ERR_CANCELLED;
        else if (sink.writeFailed) result = ERR_OPEN_OUT;
        else if (pluginPtr != nullptr && pluginPtr->decError == hpatch_dec_mem_error) result = ERR_OOM;
        else result = ERR_PATCH_FAILED;
        goto done;
    }
    if (sink.high != info.newDataSize) {
        result = ERR_PATCH_FAILED;  /* a short output is not a patched APK */
        goto done;
    }
    result = OK;

done:
    if (cache != nullptr) free(cache);
    if (sink.fd >= 0) close(sink.fd);
    if (result != OK && outPath != nullptr) unlink(outPath);
    hpatch_TFileStreamInput_close(&patchIn);
    hpatch_TFileStreamInput_close(&oldIn);
    if (outPath != nullptr) env->ReleaseStringUTFChars(jOut, outPath);
    if (patchPath != nullptr) env->ReleaseStringUTFChars(jPatch, patchPath);
    if (oldPath != nullptr) env->ReleaseStringUTFChars(jOld, oldPath);
    return result;
}
