# Kiyori 构建逻辑

本目录是 Gradle 自动编译的构建辅助工程，不是 Android 模块，也不进入 APK。
它持有任务实现及可独立测试的构建输入校验；应用与库模块保留配置、依赖版本、任务注册与 Android
接线，主应用入口为 [`apps/android/build.gradle.kts`](../apps/android/build.gradle.kts)。

## 任务职责

源码位于 `src/main/kotlin/com/kiyori/buildlogic/tasks/`，每个任务类对应一个文件：

| 类型 | 输入与职责 | 输出 |
| --- | --- | --- |
| `GenerateBundledToolPkgAssetsTask` | 生产白名单、已构建示例；验证路径、敏感文件、大小与重名 | 每个 Variant 的生成 assets |
| `BuildRustJniTask` | 根 Cargo workspace/lock/toolchain、JNI 与共享 crate 输入、固定 NDK/API；Rust linker 与 cc-rs 的 CC/CXX/AR 均绑定同一 NDK；库名显式指定 | arm64 搜索 `libkiyori_search_jni.so` 与协议/Anima 分词 `libkiyori_runtime_jni.so`，各自独立生成目录 |
| `BuildShellIdentityLauncherTask` | 指定 C++ 源码、固定 NDK/API；验证 linker、ABI 与 16 KB 对齐 | shell asset 或 Mihomo parent-death launcher |
| `PrepareMihomoRuntimeTask` | 固定 Go 模块/工具链、源码补丁、CA 与 NDK；验证源码和 ELF | arm64 Mihomo JNI 输入 |
| `PrepareLocalDreamRuntimeTask` | 固定官方 APK 的源提交、长度、SHA-256；仅提取白名单 core / DiT / QNN、许可，验证 AArch64 ELF 和 16 KB LOAD 对齐 | 独立进程 arm64 JNI 输入、DSP assets 与第三方许可 |
| `PrepareNightmareTask` | 固定原版/Foxlet 源码、原 APK、QuickJS/QAIRT 输入；通过唯一脚本审计和生成兼容副本 | `build/android/nightmare/generated/` 的生产/测试源码、资源、assets、固定 native 与原 JNI 构建输入；完整产物审计由专项工具负责 |
| `PrepareRealSrRuntimeTask` | 固定 RealSR 官方 APK，校验摘要、长度、arm64 和 16 KB 对齐，只提取程序与依赖，不提取模型 | 独立可执行程序、隔离依赖及许可 |
| `VerifySingleDebugLauncherTask` | AGP 提供的合并 Manifest | 只读验证唯一 launcher，无输出文件 |
| `VerifyGitHubOAuthConfigurationTask` | OAuth App 公开 Client ID 是否存在的布尔值，不接收凭据 | 交付设备授权 APK 前验证 ID 存在，无输出文件 |
| `RelocateReaderJsoupTask` | 固定阅读器 Jsoup 依赖；重定位类名和资源引用，隔离宿主与阅读器的同名实现 | 独立阅读器依赖制品，不写回源码 |

任务通过带注解的 Gradle Property 显式声明输入、输出、本地缓存和机器工具链约束。

`reader/ReaderMarkdownTransform` 与 Java 字节码重定位器属于依赖制品变换，
不是运行时服务。根构建为 app 打包和 reader 单测注册同一变换，隔离 Markwon /
CommonMark，保留宿主原实现；相应行为测试验证实际类重定位和 Markdown 调用。
阅读器源码、资源与文档交接边界见 [MD3 阅读契约](../docs/doc-src/contracts/legado_md3_reading.md)。

`GitHubOAuthBuildConfiguration` 默认使用 Kiyori 公开 Client ID，设备授权无需 secret。
环境或本机文件可以覆盖 ID，可选网页授权的 secret 必须与 ID 来自同一来源。
拒绝单独提供 secret、旧 `null` 文本、占位值和错误引号，诊断不回显凭据。注入和使用说明见
[GitHub 账号契约](../docs/doc-src/contracts/github_account.md#构建-oauth-配置与排障)。

内置 ToolPkg 收集固定运行目录（包括 `dist`、`resources`、`skills` 等），不会仅因
manifest 的 `distribution.include` 写了一个新目录就自动收集。随包 Skill 的 Markdown
经过文本体积和私钥检查；其资源路径必须在最终 `.toolpkg` 中核实。行为测试覆盖 Skill
内容逐字节保留与确定性打包，避免“manifest 引用存在但资源漏打包”。
不读取业务单例，不跨项目寻找 Android extension，不向源码 assets 写生成物。
`@CacheableTask` 只用于确定性资产；本地 Rust/NDK 执行和无输出验证保持显式非缓存声明。

`PrepareMihomoRuntimeTask` 通过 Go 获取固定模块并验证缓存，在独立临时副本应用
[`Mihomo 源码修复`](../tools/mihomo_runtime/README.md)。APK 必须与本次已验证 ELF 字节一致；
不覆盖共享模块缓存，不把二进制或工具链写入源码树。

## 工具链与测试

`kotlin-dsl` 使用当前 Gradle Wrapper 对应的 Kotlin 编译器，不使用 Android 应用的 Kotlin
插件版本。编译器 JDK 为 27，Java/Kotlin 字节码为 JVM 17；JUnit 版本复用根 `gradle/libs.versions.toml`，没有第二份测试版本。

在仓库根目录执行：

```powershell
.\gradlew.bat :buildSrc:test --no-daemon --console=plain
```

行为测试使用 Gradle `ProjectBuilder` 和临时目录，覆盖真实归档内容、无效输入、Manifest 与
Mihomo ELF ABI/PIE/对齐；不联网、不执行 native 程序、不操作设备。Go/Rust/NDK 编译及 Android Variant
接线通过最终 `:app:assembleDebug` 验证。`buildSrc/build/`、`.gradle/` 等输出不提交。

Local Dream 制品的下载、离线缓存与再现边界见[固定运行时](../tools/local_image_generation/README.md)。

新增任务时必须同步 [CI 路由](../ci/script/pr_check.py)、受影响正式文档和相称的行为测试。
本工程变更进入完整 Android 检查范围；本地测试通过不能代替 APK、设备或远端 CI 验收。
