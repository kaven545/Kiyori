# Android CLI 工具集成、官方 Skills 与开发工作流配置（2026-12-19）

## 后续开发工作流偏好

- **优先使用官方 Android CLI 与已安装 Skills**：在 Kiyori 的 Android 开发、调试、Compose 预览、性能优化、测试、架构与安全审计中，优先使用官方 `android` CLI（`1.1.17205650` + `android-cli-plugin`）及项目级 `.agents/skills/` 下已安装的 15 项 Google 官方 Android Skills。
- **主动检索官方知识库**：涉及 Android API、Jetpack Compose、Material 3、Edge-to-Edge、Navigation、Glance、CameraX 等最佳实践或迁移规范时，优先通过 `android docs search "<query>"` 与 `android docs fetch kb://...` 查询本地索引的官方 Android Knowledge Base（5,768 条文档）。
- **保持工具链锁定合同**：构建与验证始终通过 `. .\tools\android\activate.ps1`（需要本机 Rust/JVM JNI 回归时加 `-HostTests`）激活受管 JDK `27.0.1.0.2+1`、CMake `4.5.1`、`cmdline-tools/23.0` 与 NDK `30.0.16248370`，不覆盖全局 `D:\01_Environment\Toolchains\Java\current`（JDK 21），也不擅自升级项目依赖或锁定 SDK 包（`cmdline-tools/23.0`、`platform-tools 37.0.1`）。

## 本机环境核实与已补齐配置（2026-12-19）

- **官方插件**：`antigravity-plugins-official/plugin/android-cli-plugin`（`1.0.16625370`）已安装并启用，内置 `android-cli`、`android-device-hub`、`compose-preview` 三项技能及对应 sidecar 配置。
- **Android CLI 已升级就绪**：已通过 `android update` 从 `1.0.15857036` 升级至 **`1.1.17205650`**，完整解锁 `sidecar`、`preview`（`list` / `render` / `release`）、`install`（`--use-delta-install` 增量安装）、`device`（桌面镜像与远程真机）、`input`、`profiler`、`analyze`、`build`、`signals`、`auth`、`completion`。
- **Compose Preview 已实测验证**：`android preview list --format=text "gradle://.?:app@debug"` 已完成 Gradle 支持包预热，并准确识别 Kiyori 的 `@Preview` 入口（`com.kiyori.feature.chat.screens.AIChatScreenKt.AIChatScreen`、`com.kiyori.feature.toolbox.screens.StreamMarkdownDemoKt.StreamMarkdownDemoScreenPreview`），无需设备或 Android Studio 即可离线渲染。
- **SDK 辅助组件与默认 AVD 已补齐**：
  - `sources/android-36`（对应 `targetSdk = 36`）与 `sources/android-37.2`（对应 `compileSdk = 37.2`）官方框架源码；
  - `extras/google/usb_driver`（`13.0.0`，Windows 真机 USB ADB 驱动）；
  - `emulator`（`37.3.10`）与 `system-images/android-36/google_apis_playstore/x86_64`（`7.0.0`）；
  - 已创建默认 AVD `medium_phone`（位于 `D:\01_Environment\Work\Android\user-home\avd`），配合 **Android Device Hub** 面板即开即用。注：Kiyori 主 APK 锁定 `arm64-v8a`，复杂原生模块（mpv / FFmpeg / MNN / llama.cpp）仍以 `arm64-v8a` 真机验收为准。
- **已安装并更新至最新的项目级官方 Android Skills（15 项，位于 `.agents/skills/`）**：`adaptive`、`jetpack-compose-performance`、`edge-to-edge`、`navigation-event`、`navigation-3`、`testing-setup`、`android-profiler`、`anr-audit-and-fix`、`r8-analyzer`、`android-jni-security`、`android-intent-security`、`android-permissions-security`、`glance-appwidget-updates-and-memory`、`camerax`、`migrate-xml-views-to-jetpack-compose`。
- **已知边界**：本机未安装 Android Studio（`android studio *` 需 Quail 1+）；受管环境检查 `tools/android/check_environment.py --host-tests` 全部 26 项返回 `ready: true`。
