cmake_minimum_required(VERSION 3.22.1)
project(quickjs_pointer_regression C CXX)

# 显式使用生产构建下载的固定源码；测试不联网、不修改共享下载缓存。
if(NOT EXISTS "${QUICKJS_SOURCE_DIR}/quickjs.c")
    message(FATAL_ERROR "Set QUICKJS_SOURCE_DIR to the reviewed QuickJS source directory")
endif()
include("${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/prepare_quickjs_header.cmake")
kiyori_prepare_quickjs_header("${QUICKJS_SOURCE_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/generated")
add_library(engine STATIC
    "${QUICKJS_SOURCE_DIR}/quickjs.c"
    "${QUICKJS_SOURCE_DIR}/cutils.c"
    "${QUICKJS_SOURCE_DIR}/dtoa.c"
    "${QUICKJS_SOURCE_DIR}/libregexp.c"
    "${QUICKJS_SOURCE_DIR}/libunicode.c")
set_source_files_properties("${QUICKJS_SOURCE_DIR}/quickjs.c" PROPERTIES
    COMPILE_OPTIONS "-include;${CMAKE_CURRENT_BINARY_DIR}/generated/kiyori_quickjs.h")
target_compile_definitions(engine PRIVATE _GNU_SOURCE CONFIG_VERSION="pointer-regression")
target_compile_options(engine PRIVATE -fwrapv -funsigned-char)
# Linux 宿主只模拟 Android 的头文件选择；这不是 Android 设备执行证据。
target_compile_definitions(engine PUBLIC __ANDROID__=1)
target_include_directories(engine PUBLIC "${CMAKE_CURRENT_BINARY_DIR}/generated")
target_link_libraries(engine PUBLIC m pthread)
add_executable(quickjs_pointer_regression value_representation_test.cpp)
target_compile_features(quickjs_pointer_regression PRIVATE cxx_std_17)
target_link_libraries(quickjs_pointer_regression PRIVATE engine)
enable_testing()
add_test(NAME quickjs_pointer_and_runtime COMMAND quickjs_pointer_regression)
