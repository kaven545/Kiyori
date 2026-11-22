# Android 工具链与开发宿主

本合同适用于 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 的原生 Android
产品。准确版本与摘要由根 `toolchains.json` 持有，真实执行输入仍是 Gradle、Cargo、Wrapper、
native 来源锁和 npm 锁文件。本页不把目标版本或历史构建当作当前机器已就绪的证据。

## 版本政策

新增和维护工具链采用核对过的稳定发行并精确锁定，不使用浮动 `latest`、自动全局升级或
静默降级。方向收缩本身不要求批量升级保留依赖；维护轮次按具体修复与兼容验证更新。Compose 的既有 ABI 例外继续由
[音乐专项](../../TODO/music_player_migration/index.md#音乐设置-slider-链接崩溃2026-11-07)
维护，不能因移除 Flutter 直接换回不兼容版本。

`toolchains.json` 的版本快照观察日期保留原值；`productPlatforms` 仅为 `android`。
Flutter、Dart、FRB 及 Apple/Linux/Windows 产品发行要求退出该合同。
`windowsHost` 只描述 Windows 上 Rust 编译与 JVM/JNI 测试所需工具，不表示 Windows 产品。

2026-11-22 维护将 Gradle 更新为 9.9.2、CMake 更新为 4.5.1；更新字段另记 `reviewedOn`
或 `gradleReviewedOn`，没有把整份旧快照改写成重新验证过的最新版本清单。
Windows JDK 以官方 Windows x64 制品为准，不从跨平台最新 release tag 推断可安装版本。
已核对的 Windows JDK 仍为 27.0.1.0.2+1。Visual Studio 18.12.1 已发布，但本轮用户仅授权
JDK/CMake 并行维护，继续锁定已通过宿主测试的 VS 18.11.3 / MSVC 14.51.36231 / 原 SDK；
此项是共享工具更新边界，不能报告为最新 VS。详细来源和本轮证据见
[Android 专项](../../TODO/android_focus/index.md#2026-11-22-深度维护轮次)。

## 工具职责

| 工具 | 保留用途 |
| --- | --- |
| JDK、Gradle Wrapper、AGP、Kotlin | Android 与构建逻辑；运行 JVM 与字节码目标分别保持原合同 |
| Android SDK、Build Tools、NDK | Android 资源、打包、JNI 和设备诊断工具；不自动操作设备 |
| Rust / Cargo、rustfmt、Clippy | 搜索、协议/算法核心及 JNI；保留锁文件和精确工具链 |
| CMake、Ninja | 现有 Android native 模块和固定来源构建 |
| Python `.venv` | 仓库检查、准备与审计脚本；全局 skill 仍用各自运行时 |
| Node / npm、Go | WebChat、扩展工具、MCP bridge 与 Mihomo 等实际消费者 |
| Windows MSVC / SDK | Windows Rust 宿主、proc-macro/C 依赖、真实 JVM/JNI 回归 |

Rust 的 `aarch64-linux-android` 是 Android 产品目标；`x86_64-pc-windows-msvc` 是本机开发
宿主目标。Linux/macOS 构建 Android 时使用各自宿主 Rust、JDK 和 NDK，不新增对应产品 runner。
锁定的 native 引擎与办公输入依照其来源清单保留，不能把它们当作可随意替换的 SDK 缓存。

## 受管 Windows 入口

```powershell
. .\tools\android\activate.ps1
.\.venv\Scripts\python.exe -B tools/android/check_environment.py
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

需要运行本机 Rust / JVM JNI 回归时：

```powershell
. .\tools\android\activate.ps1 -HostTests
.\.venv\Scripts\python.exe -B tools/android/check_environment.py --host-tests
cargo test --locked --workspace --features kiyori_core/anima-tokenizer
```

`KIYORI_ENVIRONMENT_ROOT` 或入口的 `-EnvironmentRoot` 选择受管工具根；默认
`D:\01_Environment`。激活仅设置当前进程及后继子进程，不修改注册表、全局 `current`
或其他项目配置。Flutter/FRB 不参加路径与缺项检查。旧 `-Platform Windows`、`--foundation`
等产品入口已退出，不作为兼容别名。

预检核对实际工具输出、Rust targets、Gradle/Cargo 版本声明与 native 约定；它不安装工具，
也不替代构建、APK 和设备验证。宿主 C++ 环境与 Android NDK 链接器各有用途，不能互相替代。

## 环境维护边界

移除项目依赖不等于卸载机器工具。共享 Flutter、VS、SDK、缓存、凭据和仓库外参考源码
由各自消费者管理。现有 `.venv` 不迁至 pixi，也不因目录清理重建；需要维护时另行确定范围。
准备、固定输入和常见问题继续见 [构建指南](BUILDING.md)。
