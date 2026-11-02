cmake_minimum_required(VERSION 3.22.1)

project(quickjsjni)

include("${CMAKE_CURRENT_LIST_DIR}/../../../../../tools/cmake/kiyori-git-source.cmake")

# 该提交的 Android JSValue 布局由下方兼容头适配，不能随 master 或旧 CMakeCache 漂移。
set(OPERIT_QUICKJS_GIT_REF "2833510432045f72915919cef680ba59e5153b16"
    CACHE STRING "Reviewed QuickJS source revision" FORCE)

kiyori_prepare_git_source(
    QUICKJS_DIR
    OPERIT_QUICKJS_BINARY_DIR
    quickjs
    "https://github.com/bellard/quickjs.git"
    "2833510432045f72915919cef680ba59e5153b16"
)

file(READ "${QUICKJS_DIR}/VERSION" QUICKJS_VERSION_RAW)
string(STRIP "${QUICKJS_VERSION_RAW}" QUICKJS_VERSION)

set(OPERIT_QUICKJS_GENERATED_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
include("${CMAKE_CURRENT_LIST_DIR}/prepare_quickjs_header.cmake")
kiyori_prepare_quickjs_header("${QUICKJS_DIR}" "${OPERIT_QUICKJS_GENERATED_DIR}")
# quickjs.c 的同目录 include 会优先找到原头；预包含生成头后由 QUICKJS_H 防止二次定义。
# 只修 JNI 或只修核心会造成 JSValue 调用 ABI 不一致，因此二者必须同时使用生成头。
set_source_files_properties("${QUICKJS_DIR}/quickjs.c" PROPERTIES
    COMPILE_OPTIONS "-include;${OPERIT_QUICKJS_GENERATED_DIR}/kiyori_quickjs.h")

add_library(
    quickjsjni
    SHARED
    quickjs_jni.cpp
    ${QUICKJS_DIR}/cutils.c
    ${QUICKJS_DIR}/dtoa.c
    ${QUICKJS_DIR}/libregexp.c
    ${QUICKJS_DIR}/libunicode.c
    ${QUICKJS_DIR}/quickjs.c
)

target_compile_definitions(
    quickjsjni
    PRIVATE
    _GNU_SOURCE
    CONFIG_VERSION="${QUICKJS_VERSION}"
    NDEBUG
)

target_compile_options(
    quickjsjni
    PRIVATE
    # Keep QuickJS optimized on latency-sensitive paths even in debug app builds.
    -O3
    -fwrapv
    -funsigned-char
    -Wall
    -Wextra
    -Wno-sign-compare
    -Wno-missing-field-initializers
    -Wno-unused-parameter
    -Wwrite-strings
    -Wchar-subscripts
)

target_include_directories(
    quickjsjni
    PRIVATE
    "${OPERIT_QUICKJS_GENERATED_DIR}"
)

set_target_properties(
    quickjsjni
    PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED ON
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
)

target_link_libraries(
    quickjsjni
    android
    log
    m
)

target_link_options(quickjsjni PRIVATE "-Wl,-z,max-page-size=16384")
