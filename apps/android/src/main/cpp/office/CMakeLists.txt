file(READ "${CMAKE_CURRENT_SOURCE_DIR}/upstream/manifest.json" office_manifest)
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../../tools/office_native_build/source_lock.json" office_source_lock)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
    "${CMAKE_CURRENT_SOURCE_DIR}/upstream/manifest.json"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../../tools/office_native_build/source_lock.json")
string(JSON office_header_commit GET "${office_manifest}" commit)
string(JSON office_source_commit GET "${office_source_lock}" commit)
if(NOT office_header_commit STREQUAL office_source_commit)
    message(FATAL_ERROR "Office C ABI headers and native source commit differ")
endif()
foreach(index RANGE 0 3)
    string(JSON input_name GET "${office_manifest}" files ${index} path)
    string(JSON expected_hash GET "${office_manifest}" files ${index} sha256)
    file(SHA256 "${CMAKE_CURRENT_SOURCE_DIR}/upstream/${input_name}" actual_hash)
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/upstream/${input_name}")
    if(NOT actual_hash STREQUAL expected_hash)
        message(FATAL_ERROR "Office upstream input hash mismatch: ${input_name}")
    endif()
endforeach()

add_library(kiyori_office_bridge SHARED office_session.cpp office_jni.cpp)
target_compile_features(kiyori_office_bridge PRIVATE cxx_std_17)
target_compile_options(kiyori_office_bridge PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
# 父 native 工程默认静态 STL；办公桥必须复用 APK 已核验的唯一 libc++_shared，
# 避免它和后续 LOK 核心持有不同的异常/分配运行时。仅对本目标关闭自动 STL 链接。
target_link_options(kiyori_office_bridge PRIVATE -nostdlib++
    "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/office_exports.map")
set_property(TARGET kiyori_office_bridge APPEND PROPERTY LINK_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/office_exports.map")
target_link_libraries(kiyori_office_bridge PRIVATE dl c++_shared)
