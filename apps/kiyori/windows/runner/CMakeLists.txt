cmake_minimum_required(VERSION 3.14)
project(runner LANGUAGES CXX)

# Define the application target. To change its name, change BINARY_NAME in the
# top-level CMakeLists.txt, not the value here, or `flutter run` will no longer
# work.
#
# Any new source files that you add to the application should be added here.
add_executable(${BINARY_NAME} WIN32
  "flutter_window.cpp"
  "file_access_channel.cpp"
  "file_access_reader.cpp"
  "pty_channel.cpp"
  "pty_session.cpp"
  "main.cpp"
  "utils.cpp"
  "win32_window.cpp"
  "${FLUTTER_MANAGED_DIR}/generated_plugin_registrant.cc"
  "Runner.rc"
  "runner.exe.manifest"
)

# Apply the standard set of build settings. This can be removed for applications
# that need different build settings.
apply_standard_settings(${BINARY_NAME} ENABLE_EXCEPTIONS)
target_compile_options(${BINARY_NAME} PRIVATE /utf-8)

# Add preprocessor definitions for the build version.
target_compile_definitions(${BINARY_NAME} PRIVATE "FLUTTER_VERSION=\"${FLUTTER_VERSION}\"")
target_compile_definitions(${BINARY_NAME} PRIVATE "FLUTTER_VERSION_MAJOR=${FLUTTER_VERSION_MAJOR}")
target_compile_definitions(${BINARY_NAME} PRIVATE "FLUTTER_VERSION_MINOR=${FLUTTER_VERSION_MINOR}")
target_compile_definitions(${BINARY_NAME} PRIVATE "FLUTTER_VERSION_PATCH=${FLUTTER_VERSION_PATCH}")
target_compile_definitions(${BINARY_NAME} PRIVATE "FLUTTER_VERSION_BUILD=${FLUTTER_VERSION_BUILD}")

# Disable Windows macros that collide with C++ standard library functions.
target_compile_definitions(${BINARY_NAME} PRIVATE "NOMINMAX")

# Add dependency libraries and include directories. Add any application-specific
# dependencies here.
target_link_libraries(${BINARY_NAME} PRIVATE flutter flutter_wrapper_app)
target_link_libraries(${BINARY_NAME} PRIVATE "dwmapi.lib")
target_link_libraries(${BINARY_NAME} PRIVATE "ole32.lib" "shell32.lib")
target_include_directories(${BINARY_NAME} PRIVATE "${CMAKE_SOURCE_DIR}")

# Run the Flutter tool portions of the build. This must not be removed.
add_dependencies(${BINARY_NAME} flutter_assemble)

# 定向真实 Win32 句柄测试不进入产品安装包，也不增加第三方测试依赖。
add_executable(kiyori_file_access_tests EXCLUDE_FROM_ALL
  "../test/file_access_reader_test.cpp" "file_access_reader.cpp")
apply_standard_settings(kiyori_file_access_tests ENABLE_EXCEPTIONS)
target_compile_options(kiyori_file_access_tests PRIVATE /utf-8)
target_compile_definitions(kiyori_file_access_tests PRIVATE "NOMINMAX")
target_include_directories(kiyori_file_access_tests PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")

add_executable(kiyori_pty_tests EXCLUDE_FROM_ALL "../test/pty_session_test.cpp" "pty_session.cpp")
apply_standard_settings(kiyori_pty_tests ENABLE_EXCEPTIONS)
target_compile_options(kiyori_pty_tests PRIVATE /utf-8)
target_compile_definitions(kiyori_pty_tests PRIVATE "NOMINMAX")
target_link_libraries(kiyori_pty_tests PRIVATE "ole32.lib")
target_include_directories(kiyori_pty_tests PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
