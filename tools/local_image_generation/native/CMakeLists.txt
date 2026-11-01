cmake_minimum_required(VERSION 3.22.1)
project(kiyori_anima_native C CXX)

if(NOT ANDROID OR NOT ANDROID_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "Anima native profile requires Android arm64-v8a")
endif()
if(NOT ANDROID_STL STREQUAL "c++_static")
    message(FATAL_ERROR "Standalone Anima must own its static C++ runtime")
endif()
if(NOT DEFINED KIYORI_ANIMA_SOURCE OR NOT DEFINED QNN_SDK_ROOT)
    message(FATAL_ERROR "Verified Anima source and SDK inputs are required")
endif()
# 兼容固定第三方 CMake 声明；实际编译器、NDK 与 CMake 版本仍由宿主合同严格核验。
set(CMAKE_POLICY_VERSION_MINIMUM 3.5 CACHE STRING "Pinned dependency policy floor" FORCE)
set(KLEIDIAI_SRC_DIR "${KIYORI_ANIMA_SOURCE}/extra/kleidiai")
add_subdirectory("${KIYORI_ANIMA_SOURCE}/app/src/main/cpp" engine)
target_include_directories(libkiyori_anima_core.so PRIVATE "${CMAKE_CURRENT_LIST_DIR}")
file(READ "${CMAKE_CURRENT_LIST_DIR}/flexible-runtime-lock.json" KIYORI_FLEXIBLE_LOCK)
string(JSON KIYORI_FLEXIBLE_DSP_SHA256 GET "${KIYORI_FLEXIBLE_LOCK}" dsp_sha256)
target_compile_definitions(libkiyori_anima_core.so PRIVATE
    KIYORI_ANIMA_FLEXIBLE_DSP_SHA256="${KIYORI_FLEXIBLE_DSP_SHA256}")
target_link_options(libkiyori_anima_core.so PRIVATE
    "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")
