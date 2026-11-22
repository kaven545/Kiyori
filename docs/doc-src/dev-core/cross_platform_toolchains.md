# 跨平台工具链准备与稳定版本策略

> 历史文档：2026-11-22 被 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [版本政策](#版本政策)
- [2026-11-14 官方稳定快照](#2026-11-14-官方稳定快照)
- [受管 Windows 环境](#受管-windows-环境)
- [本机安装与选择例外](#本机安装与选择例外)
- [准备步骤与可恢复点](#准备步骤与可恢复点)
- [平台准备矩阵](#平台准备矩阵)
- [更新维护](#更新维护)

</details>
<!-- doc-toc:end -->

## 版本政策

所有进入重构构建链的编译器、SDK、生成器和构建工具采用核对日的最新稳定版本。
“最新”以官方发布渠道为准，不能用已安装版本、旧参考项目或搜索摘要代替。
排除 beta、RC、alpha、preview、nightly；尚未正式发布的 Python 版本不提前采用。
新稳定版先核对来源/摘要，旁装、实测，再更新准确锁定版本。
不使用 `+`、浮动 `latest`、无校验下载或构建中的自动全局升级。

Android Compose 有一项明确的 ABI 例外：2026-11-07 崩溃修复将宿主固定到当前 APK
已使用的 Compose `1.13.0-beta01` / Material3 `1.5.0-beta01`，并使用其要求的
至少 compile SDK `37.1`；2026-11-14 随 libarchive 稳定版升级至 `37.2`（target SDK 保持 `36`）。版本来自根版本目录，编译图跟随实际打包图；
不因没有阅读模块而退回旧 API。原因、验证与恢复稳定版本的退出条件见
[音乐专项](../../TODO/music_player_migration/index.md#音乐设置-slider-链接崩溃2026-11-07)。

机器可读版本合同为根 `toolchains.json`；Gradle/Cargo/pub 的真实版本声明仍是执行输入。
准备检查必须同时核对合同与真实输入，防止文档写了新版本而构建仍使用旧版本。
迁移前的旧工具与产物仅作为比较和恢复点，不能算重构环境已符合最新稳定要求。

## 2026-11-14 官方稳定快照

下表是目标快照，安装/构建状态单独保存在[专项](../../TODO/kiyori_cross_platform_refactor/index.md)。
此表不表示所有组合已实测。

| 组件 | 稳定目标 | 官方依据与注意项 |
| --- | --- | --- |
| Flutter / Dart | `3.50.0` / 随附 `3.14.0` | [官方 archive](https://docs.flutter.dev/install/archive)及官方 release JSON；两者一起选择 |
| Rust / edition | `1.100.0` / `2024` | [官方 release notes](https://doc.rust-lang.org/releases.html)；workspace、Native Assets 与原生 ripgrep 统一使用此版本 |
| FRB / hooks / codegen | `2.13.0` | [FRB 发布](https://pub.dev/packages/flutter_rust_bridge)、[hooks](https://pub.dev/packages/flutter_rust_bridge_hooks)与 Cargo 发布分别核对，三个版本一致 |
| Gradle | `9.9.1` | [官方 releases](https://gradle.org/releases/)与 current API；Wrapper 校验 distribution SHA-256 |
| Android Gradle Plugin | `9.5.1` | [官方 AGP API 当前版本](https://developer.android.com/reference/tools/gradle-api)；全部工程统一 |
| Kotlin 插件 | `2.4.21` | [官方版本记录](https://kotlinlang.org/docs/releases.html)；Gradle 内置 Kotlin 随 Gradle 发行，不能擅自替换其内部库 |
| Java | Temurin `27.0.1.0.2+1` | [官方 Temurin 发布](https://adoptium.net/temurin/releases)；[Gradle JVM 27 支持](https://docs.gradle.org/current/userguide/compatibility.html)自 9.8.0 起 |
| Android compile SDK / Build Tools | `37.2` / `37.0.0` | [SDK 管理文档](https://developer.android.com/tools/sdkmanager)及稳定渠道 SDK 包清单；libarchive AAR 元数据要求 37.2，min/target SDK 行为另行审查 |
| Android NDK | `30.0.16248370` | [官方 NDK r30](https://developer.android.com/ndk/downloads)；JNI、C++ runtime 与预编译库另验 |
| SDK Command-line Tools / Platform Tools | `23.0` / `37.0.1` | Google stable repository；受管环境记录过 cmdline-tools 23 的失败，必须用新 JVM 重新验证并记录结果 |
| CMake | Kitware `4.5.0` | [官方最新 release](https://cmake.org/download/)；Android SDK 所带 CMake 和 VS 自带 CMake不是最新版本的证明 |
| Ninja | `1.13.2` | [官方 Ninja](https://ninja-build.org/)与 latest release 重定向核对 |
| Python / pip | `3.15.2` / `26.3` | [官方稳定发布](https://www.python.org/downloads/release/python-3152/)、[pip 发布](https://pypi.org/project/pip/)；仓库 CLI 使用基于它的 `.venv`，全局 skill 仍用各自记录的运行时 |
| Visual Studio / MSVC | `18.11.3` / `14.51.36231` | [VS release history](https://learn.microsoft.com/en-us/visualstudio/releases/2026/release-history)及 installer catalog；正式频道与 C++ 工作负载 |
| Windows SDK | `10.0.28000.2957`，平台目录 `10.0.28000.0` | [官方 SDK 下载](https://learn.microsoft.com/en-us/windows/apps/windows-sdk/downloads)与安装器 manifest；VS 自带旧 SDK 不算此项就绪 |
| Node / npm 与 Go | `26.13.1` / `12.2.2`；Go `1.27.4` | [Node 发布](https://nodejs.org/en/download/releases)、[Go 下载](https://go.dev/dl/)；用于现有 WebChat/Mihomo 构建，不与包依赖混同 |

最新稳定工具链与业务依赖升级分别处理。迁入的新依赖采用实际核对的稳定版本并提交锁文件；
已有 native 引擎的源码/制品 lock 不是可随意变更的 SDK 选择。
发现真实不兼容时修复根因、保留证据和阶段阻塞，不静默降低版本、禁用断言或换实现。

Flutter 3.50 将框架内 Material 导入标记为弃用，自有共享展示与探针已按
[官方迁移指南](https://docs.flutter.dev/release/breaking-changes/material-ui-and-cupertino-ui)
统一使用正式 `material_ui` 包；不混用两个包的 Material 类型。SDK 约束的传递依赖保留
解析器选择，不用 dependency override 强行越过 Flutter 测试和本地化的版本约束。

## 受管 Windows 环境

`D:\01_Environment` 的 `Variables/user-env.json` 是共享用户环境唯一权威；
项目激活入口复用 `Maintenance/EnvPolicy.psm1`。
项目脚本只改变当前进程，选择准确版本和明确路径，不修改注册表、其他项目 profile 或全局 `current`。
外部 SDK 安装旁装到受管 Toolchains；缓存在 Caches，签名/用户状态在 Work。

项目根通过脚本位置计算，不能继续使用旧 `KiyoriAndroid` profile 中的
`D:\10_Project\Kiyori-Android` 路径。
手动环境可提供显式路径参数；缺失准确版本直接报告，不能降级到 ambient PATH。

| 项目 | 选择与验证 |
| --- | --- |
| Flutter | 版本目录中的 `flutter.bat`；验证 channel、frameworkVersion、dartSdkVersion |
| Rust | `rust-toolchain.toml` 与显式 toolchain；验证 cargo/rustc、rustfmt/clippy 和实际目标 |
| Java | 精确 JAVA_HOME，并检查 Gradle `--version` 的 launcher/daemon JVM；buildSrc toolchain 同步审查 |
| SDK | 使用现有 ANDROID_HOME/ROOT；ANDROID_SDK_HOME 保持未设置；检查包 metadata 与命令退出码 |
| CMake/Ninja | 独立稳定版绝对路径；AGP `cmake.dir` 与版本声明必须一致；旧 minimum policy 按源码修复 |
| Windows | vswhere 定位正式安装，MSVC/SDK/catalog 实际版本与桌面 C++ 工作负载；不能只检测目录存在 |
| Python | `.venv` 中解释器版本及依赖锁/requirements；旧环境保留可恢复副本后按合同重建 |
| Signing | 沿用真实证书；只打印公开证书摘要，不能读取/输出私钥或密码 |

Flutter SDK 使用自己的 Dart；不另外升级一个 Dart 并把它拼到 Flutter SDK 中。
只有已准备的 target 可以构建。Rust 标准库安装不提供 Apple/Linux SDK 或链接器。

JDK 27 是 Gradle/buildSrc 的实际编译器；Android 与 buildSrc 明确输出 JVM 17 字节码，
不要求应用最低 JVM 等于构建 JVM，也不能依赖 Kotlin 对 JVM 27 自动回落到 JVM 26。
Flutter/Gradle 自身随发行附带的 Dart、内置 Kotlin、引擎编译库遵循其固定 SDK 合同，
不逐个改写安装包内部版本；项目直接声明的工具则逐项核对最新稳定版。

## 本机安装与选择例外

- 新 JDK/CMake/Node/Go/Ninja/SDK CLI 旁装在受管版本目录，不变更全局 `current` 或 PATH。
- Python 使用官方 NuGet SDK `Python-3.15.2-nuget/tools` 重建仓库 `.venv`；
  原环境保留在忽略的本轮恢复目录，依赖按哈希锁安装并执行 `pip check`。
- VS 旁装后核对 `BuildTools-18.11.3` 正式频道和组件。
  VS 的默认 vswhere 查询不包含 Build Tools，须使用 `-products '*'`。
- Windows SDK 安装器强制复用既有 `D:\Windows Kits\10`；最初新根目录请求返回 `1001`。
  用户明确授权在该根下增加 `10.0.28000.0`，保留旧 SDK/VS，新增 SDK 注册信息。
  此项不能伪装成完全无系统注册变化的 ZIP 旁装；实际结果记录在专项。
- Flutter 自身可能优先选择已有 IDE 及其自带 CMake，不能据此证明已使用项目固定工具链。
  `tools/cross_platform/build_windows.py` 通过项目 CMake、未修改的 SDK `tool_backend.bat`，
  显式选合同中的独立 CMake、VS instance 与 SDK。SDK 升级时重新核对此接口并重新构建。

安装器脚本默认只显示计划，只有明确 `-Install` 执行对应已授权范围。
SDK/VS 不能因安装器返回零就判定完成，必须核对注册版本、headers/libs/tools 与真实构建。

## 准备步骤与可恢复点

1. **建立基线**：保留 Git/已有改动、native 输入清单、现有 APK 身份/证书/摘要。
   旧基线构建串行完成后才改变构建输入。
2. **核对稳定发布**：保存观察日期、官方链接、准确版本、校验摘要和组合约束。
3. **旁装缺项**：保持旧版本和 `current`；核对压缩包哈希与 executable。
   SDK 仅安装构建实际需要的包，不批量安装镜像或 optional 平台。
4. **统一执行输入**：Wrapper、AGP/Kotlin、NDK、CMake、Rust 与生成器同步；
   子模块独立审查，不能留下父仓靠未记录子模块改动才能构建的状态。
5. **验证基础链**：Rust unit/FFI、同一 Dart 页面、Flutter Android module 与 Windows runner；
   实际 native 链接、插件注册、Native Assets hook 和完整 APK 同时检查。
6. **验证 native 兼容**：JNI、C++ runtime 唯一提供者、所有 `.so` 的 ELF/16 KB 对齐和资源冲突。
7. **更新合同与证据**：本机/CI 共用入口，锁文件完整；缺现场证明明确待验证。

不同语言构建并发仅在产物/缓存不冲突时允许。两个 Gradle 操作必须串行；
终止/超时后先确认原进程状态，不删除缓存来掩盖首次错误。

## 平台准备矩阵

2026-10-09 的 Android/Windows 基础组合已验证，详细产物见专项。该轮 Flutter 3.47.6 的 Add-to-app
插件仍调用旧 AGP DSL；混合构建使用 AGP 9.4 的公开 `android.newDsl.optOut=:app,:flutter`，
只限定宿主和生成模块，保留 built-in Kotlin 与其余模块的新 DSL。未降低 AGP/Gradle/Kotlin 版本。
依据 [Flutter 官方说明](https://docs.flutter.dev/release/breaking-changes/migrate-to-built-in-kotlin/for-app-developers)
和 [AGP 模块迁移支持](https://developer.android.com/build/releases/gradle-plugin-roadmap)，
在上游迁移完成后重新验证并删除此设置；不能携带此临时 API 设置直接升级 AGP 10。

Native Assets 的 Rust 构建器要求 crate 内 `rust-toolchain.toml`；该文件由预检约束与根声明一致。
Android hook 通过公开环境参数使用实际请求的最低 NDK API 编译器，覆盖构建器内部固定 API 35；
Windows hook 读取构建入口生成的准确编译器/SDK 选择，只记录必要公开构建输入，且参与缓存失效。
生成器/Flutter/Gradle 安装树保持原样。Linux CI 已同步工具版本及哈希校验的 CMake/Ninja 入口，
远端运行未执行，不能由本机 Windows 验证替代。

| 平台 | 首批范围 | 必需宿主与依赖 | 阶段要求 |
| --- | --- | --- | --- |
| Android | ARM64，现有 minSdk 26 | Windows/Linux/macOS + SDK/NDK/JDK；现有 native 输入 | 完整混合 APK；实际 Android 设备桥接/覆盖升级另验 |
| Windows | x64 | Windows，正式 VS、MSVC、Windows SDK、Flutter、Rust | 同一核心真实引擎调用；DLL/资源齐全 |
| iOS | ARM64 与 simulator 单独记录 | Mac，进入阶段当日最新稳定 Xcode/Swift/SDK、签名 | 真机构建、权限与分发限制；本机不能代验 |
| macOS | ARM64 优先，x64 另测 | Mac、稳定 Xcode/SDK、Rust target | 应用 bundle、沙箱/权限、签名与真实引擎 |
| Linux | x64 优先 | 对应发行版，稳定 C/C++、GTK/pkg-config/Ninja/Flutter/Rust | 原生链接、显示系统、动态依赖与桌面运行 |

[Flutter 平台开发说明](https://docs.flutter.dev/platform-integration)要求相应原生宿主。
没有 Apple/Linux 宿主时只准备合同与共享代码，不宣称对应平台可构建。

## 更新维护

固定 JDK 27 下，Robolectric 4.16.1 的旧传递 ASM 曾在读取标准库 class major 71 时失败。
Android 单元测试类路径显式固定 ASM core/tree/commons/util/analysis 为 9.10.1，保持同一版本族；
该调整不进入 APK，也不改变 AGP 或 buildSrc 运行依赖。依据
[ASM 官方版本记录](https://asm.ow2.io/versions.html)（2026-10-09 核对）选择兼容版本，
不通过降低 JDK、禁用 instrumentation 或跳过失败夹具掩盖问题。
官方页面公布 9.11，但本机 2026-10-09 实查 Maven Central 的该版本 POM 为 404，
发布 metadata 的 latest/release 仍为 9.10.1；因此固定实际可获取且支持 JDK 27 的版本，
依赖解析失败已保留专项证据，普通构建不隐式换版本。

核对最新版本属于准备或独立维护轮次，不在普通 build 中联网改变版本。
原 Mockito 传递 Byte Buddy 1.14.4 在 JDK 27 / class major 71 上拒绝 instrumentation，
导致原 HTTP 故障注入测试在创建 repository mock 时失败。单元测试显式固定
byte-buddy 与 byte-buddy-agent 为 1.18.14，保持版本族，不改 APK/androidTest 或 Mockito 版本。
依据 [Byte Buddy 官方兼容说明](https://github.com/raphw/byte-buddy#java-version-compatibility)
与 Maven Central 2026-10-09 metadata/POM 实查；普通 1.18.14 与 agent POM 均 200，
不使用 experimental 标志或降低 JDK。实际兼容性仍以本轮 JVM 测试结果为准。
2026-10-09 修复后定向 JVM XML 实际为 28 tests / 0 failures / 0 errors，包含提交边界、
delta 与原 HTTP 提交故障注入；不把单元测试通过扩展为 Android Room 现场验收。
每个更新批次记录 before/after、来源、兼容问题、锁文件差异、构建与现场边界。
只有已实际通过的状态能进入“准备完成”；历史参考仓的构建状态不能复制过来。
