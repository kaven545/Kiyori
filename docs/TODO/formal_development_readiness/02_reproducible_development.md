# 可复现开发

## 源码入口

```bash
git clone https://github.com/Kiyori-CN/Kiyori.git
cd Kiyori
git switch main
git submodule sync -- libraries/terminal
git submodule update --init --recursive libraries/terminal
```

`libraries/terminal` 是当前唯一固定子模块。旧 Operit 夜间发布工具与可选私有
release gitlink 已退役；当前构建不读取上游发布仓库。

父仓库只使用 `main` 作为持续开发分支。`libraries/terminal` 子模块固定到父仓库 gitlink 指定的提交，子模块自身也只使用 Kiyori 远端的 `main` 发布。

## 版本和工具链

- 2026-10-09 构建输入已统一至根 `toolchains.json`，准确版本与准备状态见
  [工具链合同](../../doc-src/dev-core/cross_platform_toolchains.md)；不要使用历史证据中的旧版本启动当前构建。
- JDK 27 运行 Gradle；Java/Kotlin 字节码目标保持 JVM 17。
- Gradle Wrapper、Android Gradle Plugin、Kotlin 与 CMake 的准确版本统一读取根
  `toolchains.json`，不在本清单重复维护易漂移的版本号。
- Android compile SDK 37.1、target SDK 36、Build Tools 37.0.0；Compose ABI 例外见
  [工具链合同](../../doc-src/dev-core/cross_platform_toolchains.md#版本政策)，提升 target 需单独行为审查。
- 所有 Android native 模块通过根公共约定使用 NDK 30.0.16248370 与固定 CMake；
  16 KB 能力仍需检查实际 APK 中所有源码和预编译库。
- JNI API 敏感的 llama.cpp 与 MNN 分别锁定到精确 commit
  `885c5bbe8e04dc78db25beb911a2715312ad7b54` 与
  `ea44a3ebd5dd6348eea501047b17c43aa3ecccb6`；不得改回会随时间漂移的 `master`/`main`
- MNN 同时在 `libraries/mnn/CMakeLists.txt` 固定该提交原始 GitHub 归档的 SHA-256。
  CMake 只有在摘要一致时才复用下载缓存；不能因下载中断降低校验或更换源码提交。
- QuickJS 固定 `2833510432045f72915919cef680ba59e5153b16`；Android 64 位使用保留完整
  堆指针的 16 字节 `JSValue`，生成头同时应用于引擎 C 与 JNI C++，不得关闭系统指针标签
  检查或只修改其中一侧 ABI。下载缓存保持上游原样；兼容生成规则在上游布局变化时明确失败。
- `tools/cmake/kiyori-git-source.cmake` 对 40 位十六进制 commit 直接进行内容寻址，不执行远端 ref
  解析；长度错误或非十六进制 token 不得伪装成固定 commit
- 代码搜索由 `crates/kiyori_search` 唯一算法、`kiyori_search_jni` Kotlin 适配与 `kiyori_ffi`
  Dart 桥组成；使用根 Cargo workspace/lock 和 `toolchains.json` 固定的 Rust，Android Gradle 构建 arm64 JNI 库。
- shell identity launcher 固定从 `tools/shell_identity_launcher/native-lib.cpp` 生成；Gradle 使用合同 NDK、API 26、`-nostdlib++` 和 16 KB linker 对齐参数构建并验证 ELF，源码 assets 不保留预编译副本。
- libraries/terminal 的 `sudo` 命令由唯一 `TerminalManager` 在私有 bin 目录生成 `/system/bin/sh` shim；仓库不保留伪装成 native library 的 `libsudo.so`
- Node.js、npm 和 Python 版本以 `.github/workflows/`、已提交 lockfile 和现有脚本为准
- 本地凭据仅放在未跟踪的 `local.properties`，不得写入仓库或 CI 日志

## 预置插件资产

自定义任务类型位于 `buildSrc/src/main/kotlin/com/kiyori/buildlogic/tasks/`，app 继续持有
任务注册与 Variant 输入。类型迁移不改变以下白名单、生成目录、任务名或缓存合同。
构建逻辑开发与离线行为测试见 [buildSrc 说明](../../../buildSrc/README.md)。

- `tools/example_packages/packages_whitelist.txt` 是生产预置清单
- 普通 JS 脚本包继续使用已审阅并提交的 `apps/android/src/main/assets/packages/*.js`
- 白名单中的目录型 ToolPkg 由 `generateBundledToolPkgAssets` 在构建目录确定性生成，并通过 Android Variant Sources API 接入所有变体
- 生成的 `.toolpkg` 不写回源码 assets，也不得提交；缺失 manifest、运行入口、符号链接、越界路径或重复输出名时构建必须失败

## Native ripgrep 构建

- `buildNativeRipgrep` 将 Cargo 产物写入 `build/android/app/generated/nativeRipgrep/jniLibs/arm64-v8a/`
- Android Variant Sources API 把该生成目录接入每个 APK 变体，`assembleDebug` 和 CI 不再向 `apps/android/src/main/jniLibs` 复制 ripgrep 产物
- 开发机和 CI 在构建前准备合同 Rust 与 Android target；Cargo 编译、NDK linker 选择、输出存在性检查和 APK 打包由 Gradle 统一持有。
- `KiyoriNativeSearch` 没有替代搜索路径，缺少库时构建链必须在交付前暴露问题。

## 必须验证的内容

- 新鲜克隆可以初始化 `libraries/terminal`，且子模块工作树干净
- `git diff --check` 通过
- formal readiness 确认 llama.cpp 与 MNN 的精确 commit，CMake 单元测试确认 SHA 判断边界
- 根 `package.json` 为私有工具包，不可被 npm 误发布
- 资源、JSON、Markdown 和现有 CI 单元检查通过
- `assembleDebug` 通过并生成 `build/android/app/outputs/apk/debug/app-debug.apk`
- APK 包含 `lib/arm64-v8a/libkiyori_search_jni.so`，该文件为 AArch64 ELF 且 `PT_LOAD` 对齐不低于 16 KB。
- APK 包含 `assets/operit_shell_exec`，该文件为 AArch64 ELF、所有 `PT_LOAD` 对齐不低于 16 KB，且不依赖 `libc++_shared.so`
- APK 不包含 `libsudo.so`，源码树也不包含预编译 `apps/android/src/main/assets/operit_shell_exec`
- APK 的 `assets/packages/` 包含生产白名单中的预置 ToolPkg

本文件不把 release 签名、商店发布或真机体验当作 Debug 构建的隐含结果。那些项目必须在单独的发布与设备验收清单中确认。
