# Android 堆指针的 top byte 属于分配器，不能存进只保留 47 位地址的 JSValue。
# 只修改本次编译目录的头文件，下载缓存保持上游原样；JNI 和引擎必须共用此布局。
function(kiyori_prepare_quickjs_header source_dir generated_dir)
    file(READ "${source_dir}/quickjs.h" upstream_header)
    set(boxing_condition "#elif defined(__x86_64__) || defined(__aarch64__) || defined(__riscv)")
    string(REGEX MATCHALL "#elif defined\\(__x86_64__\\) \\|\\| defined\\(__aarch64__\\) \\|\\| defined\\(__riscv\\)" matches "${upstream_header}")
    list(LENGTH matches match_count)
    if(NOT match_count EQUAL 1)
        message(FATAL_ERROR "QuickJS value representation changed; review Android pointer tagging before building")
    endif()
    string(REPLACE "${boxing_condition}"
        "#elif !defined(__ANDROID__) && (defined(__x86_64__) || defined(__aarch64__) || defined(__riscv))"
        patched_header "${upstream_header}")
    file(MAKE_DIRECTORY "${generated_dir}")
    file(CONFIGURE OUTPUT "${generated_dir}/quickjs.h" CONTENT "${patched_header}" @ONLY)
    file(CONFIGURE OUTPUT "${generated_dir}/kiyori_quickjs.h" CONTENT [=[
#pragma once
#include "quickjs.h"
#if defined(__ANDROID__) && defined(JS_PTR64)
#ifdef JS_NAN_BOXING
#error "Android QuickJS must preserve all heap pointer bits"
#endif
#ifdef __cplusplus
static_assert(sizeof(JSValue) == 16, "QuickJS JNI value ABI must preserve full pointers");
#else
_Static_assert(sizeof(JSValue) == 16, "QuickJS engine value ABI must preserve full pointers");
#endif
#endif
]=] @ONLY)
endfunction()
