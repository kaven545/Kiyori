# Kiyori 跨平台目标架构

> 历史文档：2026-11-22 被 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [文档边界](#文档边界)
- [产品与实现边界](#产品与实现边界)
- [语言职责与状态](#语言职责与状态)
- [装配与进程](#装配与进程)
- [领域接管表](#领域接管表)
- [平台能力矩阵](#平台能力矩阵)
- [非功能约束](#非功能约束)
- [实施与拆包原则](#实施与拆包原则)

</details>
<!-- doc-toc:end -->

## 文档边界

本文描述[ADR 0008](../decisions/0008_kiyori_flutter_rust_migration.md)接受的目标架构。
当前 Android 事实见[运行时契约](../contracts/README.md)，实际迁移状态见
[专项](../../TODO/kiyori_cross_platform_refactor/index.md)。未接管领域不提前声明为 Rust 所有。

## 产品与实现边界

五个平台共享产品领域、数据语义和应用服务。Android 优先保持已有界面与交互基线；
Windows 先验证窗口、键鼠、焦点、快捷键、文件选择和真实原生能力，桌面页面改版单独设计与验收。
iOS 的终端、后台与自动化能力按实际系统限制公开声明，不能承诺与 Android 等价。

Flutter 不要求清除所有原生代码。平台视图、权限、后台服务、凭据、PTY、纹理和专用引擎
应由能正确持有生命周期的原生适配承担。

```mermaid
flowchart TB
    User[人工操作] --> UI[Flutter / Dart 展示]
    UI --> Facade[类型化 Dart 服务外观]
    Facade --> FFI[生成式 FFI]
    AI[AI / 工作流 / 扩展] --> Services[Rust 应用服务]
    FFI --> Services
    Services --> Domain[领域模型与授权策略]
    Services --> Store[统一存储与迁移]
    Services --> Ports[能力端口]
    Ports --> Native[平台句柄 / 视图 / 引擎 / 系统服务]
    Native --> Events[权威事件与快照]
    Events --> Services
    Services --> Facade
```

依赖向内收敛。核心不导入 Flutter、Activity、Widget 或平台 UI 类型。
Flutter 官方建议分离 UI 与数据职责；Kiyori 按复杂度设置应用服务与领域边界，
不为每个简单属性机械增加多层接口。[官方架构建议](https://docs.flutter.dev/app-architecture/recommendations)

## 语言职责与状态

| 层 | 职责 | 允许的状态 | 禁止复制的事实 |
| --- | --- | --- | --- |
| Dart feature | 呈现、输入、焦点、动画、局部选择、订阅与来源返回 | 可重建的展示状态、请求标识 | 会话数据库、实际下载/工具执行状态、系统授权 |
| Rust 应用服务 | 用例、模型传输、执行账本、能力策略、存储、领域协调 | 业务事实、修订、执行身份和恢复状态 | 平台 view 的实际生命周期 |
| 原生适配 | OS 授权、窗口、进程、WebView、媒体/文档/推理引擎 | 不可跨进程复制的句柄、真实引擎状态 | 另一套领域规则或数据库 |
| FFI / channel | DTO、事件、错误、句柄与调度 | 连接、订阅和资源 lease | 业务决策、隐式重试或缓存权威状态 |

Android 过渡时，已有 Kotlin owner 可继续服务 Flutter 页面；只有完整的领域接管完成后
才能换成 Rust 服务。UI 迁移与数据接管分别验收。

## 装配与进程

- Rust Runtime 在一个产品实例中由上层装配一次；使用显式依赖注入，不依赖不可控制的全局静态。
- Flutter Android 过渡入口复用一个受管理的 Engine；页面离开不等于关闭后台任务。
  Engine 创建、缓存、释放和插件注册由宿主统一负责。
- Windows 默认单个业务 Runtime；多窗口订阅相同事实。独立实例的数据锁与工作区冲突需可见。
- Android 媒体 `:player` 的故障隔离可继续保留，使用 IPC 与 Surface lease；
  它是引擎执行进程，不是第二套播放器业务 owner。
- Rust 执行器、Office 专用线程、WebView UI 线程和 PTY 读取线程各有明确边界；
  同步 FFI 不执行网络、磁盘遍历、长解析或等待平台回调。

## 领域接管表

| 领域 | 现有事实/参考 | 目标归属 | 接管前最关键的证明 |
| --- | --- | --- | --- |
| 壳、主题、设置、首启 | `KiyoriShellState`、权限目录、原设置 owner；Flutter 有部分投影 | Dart 壳与设计系统；设置服务委托当前 owner 后逐项迁入 Rust | Back 来源、模态隔离、首启、字体/无障碍、唯一偏好 |
| 模型与文字对话 | 现有能力编译器、执行恢复、审计；参考 `kiyori_core` 与 AppStore | Rust assistant/model/conversation 服务 | unknown submission 不重发、流取消、工具闭合、修订与审计 |
| 文件与工作区 | `KiyoriPaths`、文件工具与文件管理会话 | Rust 资源/任务；平台 FileAccessPort | Android SAF、授权撤销、符号链接/路径范围、冲突、可取消复制 |
| 浏览器与下载 | 共享 `WebSession`、WebView、下载管理 | Rust 会话/任务；平台视图与下载端口 | 人工与 AI 同一 WebView；Cookie、弹窗、上传、恢复、拦截 |
| 终端与执行 | `libraries/terminal`、Ubuntu/PRoot 与 code_runner | Rust 执行服务；Android 现有 adapter、Windows ConPTY | 可见会话、编码、尺寸、取消、进程树、退出/断流 |
| 视频、音乐、资源 | `PlayerSession`、mpv 与系统媒体服务 | Rust 播放队列/资源；原生引擎 adapter | 同一播放事实、纹理/Surface lease、后台、通知、音频焦点 |
| 文档与阅读 | `DocumentWorkspace`、`DocumentOfficeEngine`、阅读排版 | Rust 文档元数据/修订；Dart 呈现；专用引擎 | 连续工作台、保存未知状态、整行翻页、进度、并发关闭 |
| 知识与记忆 | `MemoryRepository`；参考知识/向量实现 | Rust knowledge/memory 服务 | 数据无截断、空间隔离、索引可重建、嵌入授权/脱敏 |
| 工具、工作流、扩展 | 现有 registry；参考部分脚本/扩展 | Rust 执行与能力；Dart 投影；平台 adapter | 授权不可重用、副作用账本、插件版本、卸载/热更新 |
| 账号、代理、自动化 | 加密账号、统一 Mihomo 路由、Shizuku | 核心策略与平台凭据/特权端口 | 凭据不出边界、禁止静默直连、真实身份与撤销 |

参考仓中存在的模型、会话、知识、资源、推理、脚本实现应逐文件审查后迁入。
空动作和展示页不能被计为完整能力。既有修复与测试夹具是行为证据，不自动证明新实现正确。

## 平台能力矩阵

| 能力 | Android | Windows | iOS / macOS | Linux |
| --- | --- | --- | --- | --- |
| 浏览器 | Android WebView；保留已有会话与拦截事实 | 首先验证 WebView2 与 runtime 分发 | WKWebView；系统规则限制 | WebKitGTK/其他后端需独立选型 |
| 文件 | app 私有区、SAF、显式授权路径 | 本地路径、系统选择器、共享盘 | 授权资源与 bookmark；iOS 沙箱 | XDG、挂载、桌面 portal 按发行环境验证 |
| 终端 | 已有 Linux/PRoot 与授权身份 | ConPTY 与系统 shell | macOS Unix PTY；iOS 不提供任意本地进程承诺 | Unix PTY |
| 媒体/Office/推理 | 逐引擎保留并验证 ABI、线程与后台 | DLL、纹理、引擎发行与 GPU 检验 | SDK、编解码、沙箱及后台权限 | 动态库、显示服务与编解码依赖 |
| 凭据/后台/自动化 | Keystore、服务与用户授权 | OS 凭据/任务、窗口与操作权限 | Keychain、系统许可与平台限制 | 系统密钥环/secret service 与桌面权限 |

官方 `webview_flutter` 的平台列表不能作为 Windows/Linux 覆盖依据。
[插件说明](https://pub.dev/packages/webview_flutter)、[WebView2](https://learn.microsoft.com/en-us/microsoft-edge/webview2/)
和[ConPTY](https://learn.microsoft.com/en-us/windows/console/creating-a-pseudoconsole-session)分别核对。
Apple 功能矩阵以真实宿主与分发渠道评估；App Store 对代码执行、后台和浏览器引擎有具体要求。
[Apple 审核指南](https://developer.apple.com/app-store/review/guidelines/)

## 非功能约束

- 大文件、大文档和终端输出使用有界分段、流与背压；不为速度截断原文或丢弃审计事实。
- 关键写入事务化，写后持久化事实才发布；取消、超时与未知提交结果分别描述。
- 日志关联 request/session/generation，不记录密钥、Cookie、正文凭据或签名私钥。
- 依赖、预编译引擎、许可证与可复现构建输入可追溯；没有维护价值的旧模块在接管后删除。
- 准备环境与迁移业务分批验证；环境失败时停止该阶段，未迁移模块的原正常入口继续有效。

## 实施与拆包原则

先建立真实最小链路，再接管一个完整领域，再扩展相关领域；不先建立所有空目录和空接口。
初期 `kiyori_core` 保持模块化单体，只有独立依赖、构建、生命周期或故障边界才能拆 crate。
新状态管理依赖须有实际复杂度依据，不预先引入多套 Controller/状态框架。
完整顺序、版本合同与验收见[专项](../../TODO/kiyori_cross_platform_refactor/index.md)。
