# Kiyori 仓库与源码架构

本文描述当前实现的工程边界和代码归属，适用于定位修改、评估依赖方向和选择重构范围。
产品状态与生命周期以 [CONTEXT](../../../CONTEXT.md) 和 [领域契约](../contracts/README.md)
为准；目录规则见 [仓库布局](../dev-core/REPOSITORY_LAYOUT.md)，未实施重构见专项 TODO。

2026-11-22 起专注原生 Android，Kotlin/Compose 持有 UI 和宿主业务，Rust 经 JNI 保留
已有协议与算法职责；Flutter 与其他平台产品入口退役。决策见
[ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md)，具体跨语言边界见
[Android Rust 合同](../contracts/android_rust_runtime_boundary.md)。

## 工程边界

| 边界 | 当前实现 | 所有权 |
| --- | --- | --- |
| Android 组装 | 根 settings 中现行 Android 模块，`:app` 按既有模块接线 | app 配置产品、资源、依赖、Variant 和最终 APK |
| 构建逻辑 | `buildSrc` 独立编译任务类型；app 注册并供应输入 | 构建代码不进入运行时，不依赖应用源码 |
| AI 与产品 | 内部实现进入 `com.kiyori`，稳定入口集中到 compatibility source set | 分界由组件、JNI/AIDL、插件及持久化契约决定 |
| Native 与 IPC | 各 Android library 的 JNI/CMake，以及稳定 AIDL、组件和动态加载名称 | 各模块持有绑定和实现，APK 只接收经过验证的固定输入 |
| WebChat 与扩展 | `apps/web-chat`、`extensions`、`tools/mcp_bridge` 等独立 JS 工程 | npm lockfile 管依赖；明确生成或分发入口 |
| 仓库检查 | `ci/script`、`ci/test`、`config/architecture` | 可复现检查、对应回归与机器契约分开 |
| 宿主工具 | `tools/<职责>` | 构建、诊断、设备和服务操作入口不与应用源码混放 |
| 文档 | 根入口、正式领域文档、TODO、派生目录 | 定义、流程、当前计划和历史证据各有主要载体 |

`libraries/terminal` 是独立 Git 子模块；其他 Android library 是父仓库源码。`tools/shower` 是自有
Wrapper 的辅助工程，不能与 `:showerclient` 混同。`buildSrc` 不是 APK 运行时模块。

## app 包结构

```text
apps/android/src/
├── main/java/com/kiyori/
│   ├── app/            Application、根组合、壳与启动编排
│   ├── feature/        文件、浏览器、对话、媒体、文档与其他领域展示
│   ├── runtime/        AI、工具、浏览器、媒体与扩展执行
│   ├── data/           偏好、仓库、备份与数据投影
│   ├── ui/             共享展示组件
│   ├── design/         语义颜色、主题及现有主题适配
│   ├── capability/     跨领域能力契约
│   ├── integration/    AI 导航、首启与其他实现适配
│   └── platform/       系统服务、权限、存储、网络与生命周期
├── main/java/...       第三方绑定与兼容源码
├── compatibility/java/com/ai/assistance/operit/  稳定类身份
└── compatibility/aidl/                         稳定 IPC 身份
```

工程目录与内部包已完成归位，原实现与状态所有者保持其领域边界。目录归位不表示
历史耦合已经解除，也不能把 compatibility 称作纯上游或永不修改的区域。
`package-ownership.toml` 同时覆盖 main 与 compatibility。迁移前依赖通过精确边清单固定，
数量或符号漂移会失败；产品层对原运行时的限制不会因共享 `com.kiyori` 前缀而消失。
进一步拆分与命名调整的范围、依赖和验收见架构专项，不能由目录名推断已完成解耦。

设置页框架和通用输入框位于 `ui/components/settings`，设置与工具箱共用的语音资料、
任务展示和试听位于 `ui/speech`。原图区域解码、翻页、方向与缩放模型位于 `ui/media`，
文件页和生成作品页共用该实现；共享层不依赖具体 feature。TTS 文档只读提取位于
`runtime/api/voice`，公开服务商站点目录/身份投影位于 `data/serviceconsole`。
这些归位不迁移偏好、播放器、语音 service 或数据库所有权。

`integration/anima` 保留应用壳使用的纯路由；同时适配 worker 与既有下载/SAF 权限仲裁的
任务协调和局域网工作台接线位于 `integration/ai/anima`。通用有界 HTTP 读取由
`platform/network` 提供；账号平台层只发布已提交的凭据修订，语音实例失效由集成层接线。

标准文件工具的代码搜索实现位于 `runtime/tools/builtin/standard/search`，JVM 测试使用同一相对目录。
`CodeSearchTools` 共用两种路径空间的参数与结果契约，`NativeCodeSearch` 负责 JNI 调用和结果投影，
`CodeContextSearch` 负责编排模型选段。`StandardFileSystemTools` 与 `LinuxFileSystemTools`
继续持有文件工具入口、活动 provider 和正文读取，工具注册继续执行原网络环境与权限分流。

## 依赖与状态方向

1. 应用壳装配领域能力与集成适配，持有全局导航；兼容 Activity 保留 Android 系统入口。
2. 展示层读取真实 owner 的状态并发出命令，不能重新创建 Browser、Player、Download 或权限存储。
3. capability 表达消费者需要的命令和事实；integration 适配具体实现，不把 UI 状态变成第二份持久化事实。
4. 数据与工具层避免依赖具体 Activity、Composable、ViewModel 或展示模型；Android 平台事实仍由平台组件持有。
5. 第三方包、JNI/AIDL 和序列化身份通过显式契约保护，内部目录变化不能隐含改变外部名字。

人工与 AI 浏览器工具共用 `StandardBrowserSessionTools.getSharedInstance`；播放器通过
`PlayerSession` 连接独立 `:player` 进程；终端通过固定子模块的服务和 AIDL 连接。
文件、代理、下载、工作区与扩展各自的失败和恢复边界继续遵守领域契约。

## 构建输入与生成物

- 版本与依赖坐标由 version catalog、Wrapper、Gradle properties 和已提交 lockfile 定义。
- app 的自定义任务类型来自 `buildSrc`，实例仍由 app 注册；Android SDK/NDK 和生成源通过公开 Variant API 连接。
- 根构建约定集中 Android 模块输出到 `build/android/<模块ID>`；CMake staging 与下载源码进入
  根 `.cxx/android/<模块ID>`。依赖源码按模块复用，编译树归当前 CMake 配置与 ABI，不能在
  下载源码目录共享 Debug/Release 或不同 ABI 的对象文件。
- AAR、models、subpack、JNI 等被忽略的本机输入有真实消费者，不能与缓存一起清理。
- 生成 ToolPkg、ripgrep、shell launcher、Mihomo 和 WebChat assets 使用既有生成入口，不新增源码目录里的预编译副本。
- 构建成功只证明本机输入与任务图可用；外部制品完整内容寻址、冷缓存重建、设备及发布仍有各自验收。

## 演进条件

提取 Android library 前必须证明依赖无环、资源和第三方输入的唯一归属、可独立测试或构建的
实际收益。当前 Android library 已归位 `libraries/`；再次移动模块路径会影响 Gradle、CMake、
脚本及外部输入，必须有可验证收益。继续以既有领域 owner 和构建职责为边界，避免空模块与公共杂物层。

每次迁移同步调用方、测试、CI 路由和正式文档；稳定名称变化单独给出兼容设计。历史 TODO
中的目标结构和交付授权仅描述当时计划，不能覆盖当前工作规则。已知未完成领域继续在
[全项目架构专项](../../TODO/kiyori_architecture_refactor/index.md) 追踪。
