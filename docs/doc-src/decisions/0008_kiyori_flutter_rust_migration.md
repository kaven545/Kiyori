# ADR 0008：Kiyori 跨平台架构与渐进迁移

> 历史文档：2026-11-22 被 [ADR 0009](0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

## 状态与适用范围

2026-10-09 接受目标路线，实施进度以[跨平台重构专项](../../TODO/kiyori_cross_platform_refactor/index.md)为准。
本决策覆盖 Android、Windows、iOS、macOS、Linux；Android 与 Windows 优先。
“接受路线”不表示五平台、工具链组合、数据升级或原生桥接已验收。

本决策将 ADR 0001 中以“内置 Operit AI 子系统”为长期结构中心的描述替换为
Kiyori 自有助手与共享应用服务；现有 Android 的实际所有权仍由领域契约描述，
直到对应阶段完成接管。其余有效产品定位、交互和数据约束继续适用。

## 问题与约束

- `Kiyori` 是唯一主仓；`Kiyori-flutter` 停止独立功能开发，只提供已审查的实现参考。
- 完整能力涉及 WebView、PTY、办公引擎、媒体、推理、系统权限、扩展和数据存储。
  框架替换无法自动迁移这些句柄与行为。
- 每个完整迁移阶段必须能构建完整 Android APK；未迁移领域继续使用其现有实现。
- 主产品保留 `com.kiyori`、原签名与递增的版本序列；安装兼容和数据兼容分别验证。
- 新工具链一律以核对日的最新稳定发布为目标，排除 preview、beta、RC 和 nightly。
  固定版本用于复现；新稳定版出现后通过独立升级批次更新，构建时不动态追随 `latest`。
- 用户数据、凭据和外部接口不可通过全局名称替换迁移。

## 决策

采用模块化单体、Flutter/Dart 展示层、Rust 共享应用服务与按能力划分的原生适配。
每个领域在一个进程/会话内只有一个事实所有者。人工、AI、工作流和扩展通过同一应用服务执行。
FFI 和平台通道传输命令、快照、事件、错误和句柄，不建立第二套业务规则。

Android 先采用原生宿主的 Flutter Add-to-app；Windows 使用独立 Flutter runner。
两者依赖同一 `kiyori_app` 展示与装配包，以及同一 Rust 核心。过渡 module 只有启动代码，
没有独立设置、业务数据库或页面副本。Android 最终切换至 Flutter runner，随后删除过渡 module。
必要的 Kotlin、Swift、C/C++ 与脚本保留在明确的平台/扩展边界。

源代码接入和 AAR 接入均是官方支持方式。优先验证源代码接入，以支持持续开发；
若 Native Assets、插件、Gradle 或打包存在可复现问题，记录具体证据后比较 AAR 方案，
不得隐藏失败、自动切换旧运行时或把不完整产物称为可用 APK。
[官方 Android 接入文档](https://docs.flutter.dev/add-to-app/android/project-setup)
说明 `.android` 为生成目录，并要求 module 包名与宿主区分。

## 候选方案比较

| 方案 | 连续完整 APK | 复用与迁移成本 | 主要失败模式 | 结论 |
| --- | --- | --- | --- | --- |
| 原地全面同时改写 | 很难保持 | 修改面集中、难区分行为回归 | 构建与业务问题交织；数据接管缺少隔离 | 不采用 |
| 独立新软件长期并行 | 主产品保留，新软件功能另行补齐 | 两份产品壳、数据和发布线持续分叉 | 两套状态、签名与迁移路径漂移 | 不采用 |
| 主仓逐领域接管 | 每阶段可验证 | 增加有限的过渡桥接；复用已有行为与实现 | owner 接管、生命周期和跨语言打包需明确证明 | 采用 |

## 命名与来源

Kiyori 自有的新生产代码、包、目录、日志标签、生成入口与 native 库使用 Kiyori 标识。
旧备份、持久化 wire 值、JNI/AIDL 和扩展 API 必须有具体消费者与退出方案，
集中进入迁移/导入边界，不允许新业务继续写旧格式。
第三方许可证、准确来源和 Git 历史保留原文。删除失效实现前检查所有活动引用和数据迁移结果。
详见[目录设计](../dev-core/cross_platform_repository_layout.md)。

## 代价、退出与验收

过渡期同时维护原生宿主与 Flutter runner 的装配代码，增加插件、线程、资源交接和打包检查。
不会因此保留两个活动浏览器、终端、播放器或数据库 owner。
性能以同设备 Profile、首次启动、帧耗时、流量更新与内存测量，不能根据语言推断提升。

每个领域的旧实现仅在新 owner、用户入口、AI 入口、数据升级、错误/取消/恢复、资源释放
与相关旧功能验证后删除。最终宿主切换必须验证所有 Manifest 外部入口、后台服务和覆盖升级。
未具备的设备、Apple/Linux 宿主与远端证据保留 `verification_pending`。

## 关联文档

- [目标架构](../architecture/kiyori_cross_platform_architecture.md)
- [目录与依赖](../dev-core/cross_platform_repository_layout.md)
- [工具链准备](../dev-core/cross_platform_toolchains.md)
- [跨语言运行时契约](../contracts/cross_platform_runtime_boundary.md)
- [Android 升级与数据接管](../dev-core/cross_platform_android_upgrade.md)
- [验证矩阵](../dev-core/cross_platform_validation.md)
