# Anima 与既有 MNNWrapper 共用同一 MNN；不再编译或打包第二份 MNN。
# 数值内核与宿主验证器使用同一份源码，避免实验验证和 Android 二进制漂移。
set(KIYORI_ANIMA_SOURCE "${CMAKE_CURRENT_LIST_DIR}/../../tools/anima")
file(READ "${KIYORI_ANIMA_SOURCE}/source_lock.json" KIYORI_ANIMA_LOCK)
string(JSON KIYORI_ANIMA_SDK_URL GET "${KIYORI_ANIMA_LOCK}" sdk url)
string(JSON KIYORI_ANIMA_SDK_SHA GET "${KIYORI_ANIMA_LOCK}" sdk sha256)
set(KIYORI_ANIMA_HEADER_REL "v8_0_10/host/include/neuron/api/NeuronAdapter.h")
string(JSON KIYORI_ANIMA_HEADER_SHA GET "${KIYORI_ANIMA_LOCK}" sdk files "${KIYORI_ANIMA_HEADER_REL}")

if(NOT DEFINED KIYORI_ANIMA_NEURON_SDK_DIR OR KIYORI_ANIMA_NEURON_SDK_DIR STREQUAL "")
    if(NOT DEFINED KIYORI_NATIVE_SOURCE_CACHE OR KIYORI_NATIVE_SOURCE_CACHE STREQUAL "")
        message(FATAL_ERROR "KIYORI_NATIVE_SOURCE_CACHE must be supplied for the pinned Neuron SDK")
    endif()
    # AGP 会重建失败的 ABI 配置目录，不能把不可变 SDK 放在编译树中反复下载。
    # 与固定 native 源码共用持久输入缓存；短目录键只负责隔离，完整摘要仍逐项校验。
    string(SUBSTRING "${KIYORI_ANIMA_SDK_SHA}" 0 16 KIYORI_ANIMA_SDK_CACHE_KEY)
    set(KIYORI_ANIMA_SDK_CACHE "${KIYORI_NATIVE_SOURCE_CACHE}/anima-neuron-${KIYORI_ANIMA_SDK_CACHE_KEY}")
    set(KIYORI_ANIMA_NEURON_SDK_DIR "${KIYORI_ANIMA_SDK_CACHE}/neuro_pilot")
    if(NOT EXISTS "${KIYORI_ANIMA_NEURON_SDK_DIR}/${KIYORI_ANIMA_HEADER_REL}")
        file(MAKE_DIRECTORY "${KIYORI_ANIMA_SDK_CACHE}")
        file(DOWNLOAD "${KIYORI_ANIMA_SDK_URL}" "${KIYORI_ANIMA_SDK_CACHE}/sdk.tar.gz"
            EXPECTED_HASH "SHA256=${KIYORI_ANIMA_SDK_SHA}" TLS_VERIFY ON STATUS KIYORI_ANIMA_DOWNLOAD_STATUS)
        list(GET KIYORI_ANIMA_DOWNLOAD_STATUS 0 KIYORI_ANIMA_DOWNLOAD_CODE)
        if(NOT KIYORI_ANIMA_DOWNLOAD_CODE EQUAL 0)
            message(FATAL_ERROR "Anima pinned Neuron SDK download failed: ${KIYORI_ANIMA_DOWNLOAD_STATUS}")
        endif()
        file(ARCHIVE_EXTRACT INPUT "${KIYORI_ANIMA_SDK_CACHE}/sdk.tar.gz"
            DESTINATION "${KIYORI_ANIMA_SDK_CACHE}"
            PATTERNS "neuro_pilot/${KIYORI_ANIMA_HEADER_REL}" "neuro_pilot/LICENSE AGREEMENT.pdf")
    endif()
endif()
if(NOT EXISTS "${KIYORI_ANIMA_NEURON_SDK_DIR}/${KIYORI_ANIMA_HEADER_REL}")
    message(FATAL_ERROR "Anima Neuron SDK header missing from explicit SDK root")
endif()
file(SHA256 "${KIYORI_ANIMA_NEURON_SDK_DIR}/${KIYORI_ANIMA_HEADER_REL}" KIYORI_ANIMA_ACTUAL_HEADER_SHA)
if(NOT KIYORI_ANIMA_ACTUAL_HEADER_SHA STREQUAL KIYORI_ANIMA_HEADER_SHA)
    message(FATAL_ERROR "Anima Neuron SDK header digest mismatch")
endif()

set(KIYORI_ANIMA_SOURCES
    android_generation_jni.cpp generation_pipeline.cpp package_assets.cpp mnn_vae_decoder.cpp
    mnn_text_encoder.cpp mnn_adapter.cpp mnn_cpu_graph.cpp engine_core.cpp
    dit_host_kernels.cpp host_kernels.cpp attention_host_kernels.cpp flow_host_kernels.cpp
    neuron_runtime.cpp neuron_compiled_source.cpp neuron_backend.cpp harem_modulations.cpp harem_host_kernels.cpp
    harem_sampler.cpp neuron_harem_backend.cpp neuron_harem_vae.cpp harem_text_weights.cpp harem_text_encoder.cpp
    harem_graph_metadata.cpp harem_assets.cpp harem_generation_pipeline.cpp harem_tiling.cpp harem_tiled_sampler.cpp
    harem_tiled_decode.cpp)
list(TRANSFORM KIYORI_ANIMA_SOURCES PREPEND "${KIYORI_ANIMA_SOURCE}/")
target_sources(MNNWrapper PRIVATE ${KIYORI_ANIMA_SOURCES})
# Android Debug默认没有优化。CPU外层仍参与每一步，未优化循环/逐元素函数调用
# 会让NPU等待主机；仅优化Anima源码，保留调试符号和所有有限值/形状检查。
# 明确禁用fast-math及隐式FMA，保持既有FP32运算次序和显式std::fma合同。
set_source_files_properties(${KIYORI_ANIMA_SOURCES} PROPERTIES COMPILE_OPTIONS "-O2;-fno-fast-math;-ffp-contract=off")
target_include_directories(MNNWrapper PRIVATE "${KIYORI_ANIMA_NEURON_SDK_DIR}/v8_0_10/host/include")
target_link_libraries(MNNWrapper dl)
