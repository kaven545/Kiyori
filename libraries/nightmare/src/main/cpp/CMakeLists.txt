cmake_minimum_required(VERSION 3.22.1)
project(KiyoriNightmare C CXX)

# 入口必须随仓库存在，避免新鲜克隆在生成任务执行前找不到 CMakeLists。
# 具体目标仍由逐字节保留的原 CMakeLists 定义，生成依赖先于 configureCMake。
if(NOT EXISTS "${NIGHTMARE_GENERATED_SOURCE}/CMakeLists.txt")
    message(FATAL_ERROR "Run the Nightmare prepare task before configuring native targets")
endif()
add_subdirectory("${NIGHTMARE_GENERATED_SOURCE}" "nightmare")
