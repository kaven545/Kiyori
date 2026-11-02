---
For_Agent: native dependency FetchContent migration notes
---

# Native 依赖 FetchContent 迁移

本页保留原迁移计划，下文“默认跟随上游主分支”是当时方案。后续 JNI 稳定性收口已将 llama.cpp 与 MNN 改为精确提交，当前要求见 [可复现开发](../formal_development_readiness/02_reproducible_development.md)；不能据此恢复移动 ref。

## 旧状况

- `ufbx`、`Bullet3`、`Saba`、`ncnn`、`llama.cpp`、`sherpa-ncnn`、WAMR、QuickJS 和 MNN 由 Git 子模块固定到仓库路径
- MNN 的 KleidiAI 子依赖原本由 MNN CMake 在深层构建目录中下载
- `sherpa-ncnn` 内置的 `ncnn.cmake` 使用固定 zip 包

## 本次意图

- 将这些原生依赖改成 CMake `FetchContent`
- 默认跟随各自上游主分支
- 每次配置先解析远端 ref 的 commit，再下载对应 GitHub archive
- 保留 `OPERIT_*_GIT_REF` 参数，便于 CI 或发布构建指定 ref
- FetchContent 源码和构建目录落在各模块 `.cxx/operit_deps`，降低 Windows native build 路径长度

## 作用域

- `.gitmodules`
- `libraries/fbx/CMakeLists.txt`
- `libraries/mmd/CMakeLists.txt`
- `libraries/llama/CMakeLists.txt`
- `libraries/quickjs/src/main/cpp/CMakeLists.txt`
- `libraries/mnn/CMakeLists.txt`
- `tools/cmake/kiyori-git-source.cmake`
- `apps/android/src/main/cpp/cmake/ncnn.cmake`
- `apps/android/src/main/cpp/CMakeLists.txt`
- 开发构建文档

## 状态

[DONE]

## 2026-11-02：Android QuickJS 启动崩溃修复

目标是修复覆盖安装后启动约 3 秒发生的 native `SIGABRT`，保留原有脚本接口、数据和模型。
不关闭 Android 指针标签检查、不切换脚本引擎、不操作手机，由用户手动覆盖安装验收。

日志的 `libquickjsjni.so` Build ID `8ef1a7ad30cdb39d2207394bfe06cc5a8f7be389`
与交付库匹配；`llvm-addr2line` 将 `0x9f760` 定位为 `js_def_malloc_usable_size:2178`，
`0xe3600` 为 `next_token:23431`。实际源码 `2833510432045f72915919cef680ba59e5153b16`
在 ARM64 启用 47 位 NaN boxing，`JS_VALUE_GET_PTR` 丢弃了 Android 堆指针高位标签。

实施与验证顺序：

1. 固定当前 QuickJS 提交；只在生成目录适配头文件，保留下载缓存与系统指针检查。
2. 引擎和 JNI 使用同一生成头，编译期检查 16 字节 `JSValue`；未知上游布局拒绝构建。
3. 运行 CMake 生成规则测试、真实固定源码的 C/C++ 指针往返与脚本回归，再标准构建并审计 APK。
4. 用户手动验证覆盖安装、冷启动和脚本初始化；设备启动验收仍为 `verification_pending`。

回滚点为本轮基线 `7809611c966792bea007236d76f47ac8410af0dc`，旧 APK 保留作比较；
不得通过卸载或清除数据排除崩溃。验证结果在本节更新，不将宿主执行当成 Android 现场通过。

本轮验证结果：

- `ci.test.test_quickjs_header` 与 `ci.test.test_cmake_git_source` 共 4 项通过；正式准备检查通过。
- 真实固定源码的宿主 C/C++ 回归通过，包括完整指针往返、生产兼容脚本、JSON、BigInt、GC、
  Promise、内存限制、中断及后续恢复；ASan/UBSan 同样通过。旧头的负向样本明确丢失 top byte。
- 标准 `:app:assembleDebug --no-daemon --console=plain` 通过（1 分 6 秒，243 tasks）。
  新包为 `727372239` bytes，SHA-256
  `851b80eedf7eb3a55c0a8b126f79a1aa27cd5cc42a97071825f6f6492c9ea016`。
- 实际 APK 签名与上一份相同，`com.kiyori / 0.1.0 / 1`、78 个 ELF、16 KB 对齐和依赖审计通过。
  对比所有 ZIP 条目后，内容变化仅为 `lib/arm64-v8a/libquickjsjni.so`；其新 Build ID 为
  `ab09a60fef0918386beefbfedcfb6413d6f517db`，已核对与本次编译产物一致。生图引擎与模型包未变。
- 同日用户随后确认覆盖安装后可以正常启动和生图，并提供成功生成诊断；这是用户现场反馈，
  本轮没有安装应用或操作手机。该修复随[性能与五栏工作台升级](../anima_local_generation/index.md)一同审计交付；
  新界面与新性能core的手机速度、内存、画质及持续运行仍为 `verification_pending`。
