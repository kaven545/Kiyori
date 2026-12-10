---
document_type: analysis-report
status: analysis_complete
observed_on: 2026-12-11
---

# Kiyori 网页打包工具完整重构分析与设计交接报告

本报告面向将独立设计、评审和实施该工具重构的 Gemini 或开发者。它汇总现有实现、
源码证据、功能缺口、Kiyori 设计来源、兼容边界和验收要求，使接收者无需读取此前聊天
也能理解任务。**它是分析底稿，不是已经批准的最终设计，也不表示重构已经实施。**

观察日期为 **2026-12-11，Asia/Shanghai**。报告基线为
`main@5778c180d0d5a9aacc831f682e16b74b45646d3c`。后续读者必须重新核对实际源码，
不能把此处行号、测试结果或分支状态当成永久事实。

本文采用仓库相对路径，便于在完整仓库内导航；单独上传本文件时，正文仍可作为设计输入。
仅取得报告、没有源码或设备的接收者，可以形成设计方案，但不能据此声称完成代码核验或现场验收。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [1. 用户目标与报告结论](#1-用户目标与报告结论)
- [2. 基线、来源与已有交付](#2-基线来源与已有交付)
- [3. 证据等级与审查范围](#3-证据等级与审查范围)
- [4. 当前架构与状态所有权](#4-当前架构与状态所有权)
- [5. 现有功能清单与保留基线](#5-现有功能清单与保留基线)
- [6. 应参考的 Kiyori 实现](#6-应参考的-kiyori-实现)
- [7. 问题目录与证据](#7-问题目录与证据)
- [8. 删除、迁移、复用与保留矩阵](#8-删除迁移复用与保留矩阵)
- [9. 名称、信息架构与页面设计议题](#9-名称信息架构与页面设计议题)
- [10. UI、布局与无障碍要求](#10-ui布局与无障碍要求)
- [11. 动画、手势和返回规则](#11-动画手势和返回规则)
- [12. 状态、任务与并发设计要求](#12-状态任务与并发设计要求)
- [13. Kiyori 能力复用的具体边界](#13-kiyori-能力复用的具体边界)
- [14. 开源归属、关于与初始化的收敛](#14-开源归属关于与初始化的收敛)
- [15. 构建、依赖与安全兼容底线](#15-构建依赖与安全兼容底线)
- [16. 给 Gemini 的设计交付要求](#16-给-gemini-的设计交付要求)
- [17. 建议实施阶段与审查点](#17-建议实施阶段与审查点)
- [18. 验收矩阵](#18-验收矩阵)
- [19. 验证命令与证据管理](#19-验证命令与证据管理)
- [20. 源码与权威入口索引](#20-源码与权威入口索引)
- [21. 可直接附给 Gemini 的任务说明](#21-可直接附给-gemini-的任务说明)
- [22. 本报告的交付与维护边界](#22-本报告的交付与维护边界)

</details>
<!-- doc-toc:end -->

## 1. 用户目标与报告结论

### 1.1 用户真正要求的结果

用户希望把已经源码内置的 WebToApp 完整适配为 Kiyori 工具箱中的一个工具：

- UI、动画、导航、设置、反馈和系统交互与“阅读”、图片生成及其他 Kiyori 工具统一。
- 工具应具备完整、清晰、可恢复的项目创建、编辑、预览、构建和产物使用流程。
- 清理独立上游应用的首次语言选择、宣传、作者联系、独立“关于”等残留。
- 来源和许可证进入现有“更多功能 → 开源协议”，通用能力尽量复用 Kiyori。
- 允许对工具的呈现、信息架构、状态组织及必要接口进行完整重构。
- 延续最初约束：利用已经引入的上游源码和能力，避免重新从零写一套打包产品。

本轮只编写报告，不实施重构、不调用 Gemini、不向外部模型发送源码，不提交或推送。
后续实施的权限、Git 操作与设备操作仍以接收者所在会话的明确授权和适用规则为准。

### 1.2 核心判断

现状达到“同 APK 内置并接通关键运行链路”，尚未达到“完整 Kiyori 产品体验统一”。
主要差距不只在配色：上游独立初始化、庞杂菜单、功能设置归属、弹层与返回、构建会话
生命周期、输出路径及宿主能力交接仍需要系统整理。

最有价值的路线是保留项目/打包/预览等领域能力，对呈现和协同层作深入改造。
领域内部实现可以在有必要性证据时调整，但必须闭合兼容、状态所有权和验证。
删除不应只隐藏按钮；新增 UI 也不应引入第二个项目数据库、执行器或全局配置 owner。

### 1.3 硬约束与开放设计项

| 类别 | 内容 |
| --- | --- |
| 用户已明确的方向 | 统一 Kiyori UI 和动画；清理独立初始化及上游“关于”呈现；许可集中；复用现有能力；完整重构该工具 |
| 既有稳定约束 | 保留用户项目、签名、数据和外部格式；保留工具稳定 ID；独立生成应用不依赖 Kiyori；遵循项目工作规则 |
| 分析者建议，尚未定案 | 名称“应用构建”；首页四动作底栏；设置具体分组；桥接接口的类名和形状 |
| Gemini 应自主决定 | 最终名称、信息架构、导航类型、页面组合、构建任务呈现、模块内部拆分及实施顺序 |
| 需要实证后决定 | 哪些运行时或高级功能实际不可用；具体迁移范围；性能瓶颈；哪些资源可以零引用删除 |

Gemini 可以推翻本文建议，但应解释对应用户任务、代码证据、代价和验收方法。
不能把“完整重构”解释成任意删功能、替换打包引擎、升级全仓依赖或破坏数据兼容。

## 2. 基线、来源与已有交付

### 2.1 源码身份

| 项目 | 基线事实 |
| --- | --- |
| 宿主仓库 | `Kiyori-CN/Kiyori`，原生 Android Kotlin/Compose，保留既有 Rust/JNI |
| 宿主安装身份 | `com.kiyori`，开发期自有应用及辅助 APK 固定 `0.1.0 / 1` |
| 工具稳定 ID | `toolbox.html_packager`，当前显示名“网页打包” |
| 上游 | [shiaho777/web-to-app](https://github.com/shiaho777/web-to-app) |
| 固定上游 revision | `6b5a8469439360c62a9bb0851711b346b0a7400d` |
| 上游来源许可 | Unlicense；第三方组件保留自己的许可 |
| 原始输入 | `libraries/webtoapp/upstream/`，1,663 个文件、20,479,496 字节 |
| 文件锁 | `libraries/webtoapp/upstream.json`，逐文件 SHA-256 |
| 宿主模块 | `:webtoapp`，目录 `libraries/webtoapp` |
| 导出模板模块 | `:webtoapp:shell`，目录 `libraries/webtoapp/shell` |

原始输入与适配代码分离。`.gitattributes` 保留锁定来源的字节；生成式兼容适配在构建目录
物化，不直接改写上游快照。现有来源锁是已采用的可重复构建机制，应保留其验证能力。
若 Gemini 认为未来长期维护需要另一种补丁组织方式，应先提出同等可审计的替代机制。

### 2.2 已完成的源码内置

- `a39809f0b62c583c21403d54bc5b833ff4b304bc`：源码内置、兼容层、独立模板、工作区导出、文档和 CI。
- `918206f9d527d1b52adebbdad974cb77fe8d058c`：声明适配层对宿主资源 `R` 的精确依赖。
- 当前报告基线 `5778c180d` 是后续图片编辑器修复；相对上述内置提交只涉及图片编辑器三份文件。
  不应将该并行任务的改动并入本工具重构或回滚。

既有正式行为入口见[网页打包合同](../../doc-src/contracts/webtoapp_packaging.md)，
历史验证及未验收项见[专项索引](index.md)。本文不覆盖已生效的合同。

### 2.3 历史验证证据的实际含义

以下为 **2026-12-10 内置交付的历史证据**，不是本次报告新运行的测试：

| 验证层级 | 当时结果 | 不能据此推导 |
| --- | --- | --- |
| 来源/静态 | 来源与暂存 blob 一致，7 个定向测试通过 | 所有 UI 和运行时已可用 |
| 模块 JVM | 6 个通过，包括真实 HTML 改写、签名和独立 ApkVerifier 校验 | Android 设备上可预览、安装和覆盖升级 |
| 构建 | shell、musl bridge、最终 `:app:assembleDebug` 成功 | 交互、热量、性能或 OEM 行为已验收 |
| 实包 | 32 个 WebToApp 组件位于模块进程；模板无宿主类 | 所有组件的功能路径均运行过 |
| 宿主回归审计 | 签名、88 个 native 库 16KB 对齐、JNI、C++ 闭合、Nightmare 产物审计通过 | 阅读、推理、媒体等功能的完整端到端回归 |
| 全仓门禁 | 存在既有架构规则/快照漂移；149 个相关文档/架构单测中 1 个失败 | 可以忽略未来新引入的架构违规 |

当时 Debug APK 为 683,547,179 字节，SHA-256
`5c0ee182e577de15c4e8f03afdfb7dc350af128aa35cbfd74d945569160e2118`。
独立模板为 8,923,371 字节，SHA-256
`60d536110719385dec9a8977d3d3072c89b494b682525bea495aedc2a8f1fdd9`。
这些摘要只用于定位当时产物，后续构建必须另记实际摘要。

## 3. 证据等级与审查范围

### 3.1 本报告的标记

- **F（源码事实）**：可在指定文件和符号确认的当前结构或逻辑。
- **R（静态风险）**：由调用链推导的失败路径，尚未进行针对性的设备复现。
- **D（设计建议）**：分析者认为值得采用的产品/工程方向，允许重新设计。
- **U（未知）**：需要构建、运行、设备或进一步源码调查才能判定。

问题优先级表示整改顺序，不表示已经发生生产事故。
本文未采集新的截图、录屏、TalkBack 结果、性能数据或设备日志。
不能把 R 改写成“已实测崩溃”，也不能因属于 R 就忽略它。

### 3.2 覆盖范围

已定向审查宿主入口、生成适配、MainActivity、导航、首页、关于、语言、主题、公共设计
包装器、构建页、HTML 编辑状态、文件管理、备份、工作区 IPC、Windows 窗口，
以及阅读/图片生成的宿主适配和 Kiyori 共用 UI 合同。

静态盘点：`ui/screens` 下有 67 份 Kotlin 文件；`screens/components/design/agent`
范围有 174 份 Kotlin 文件。按调用名扫描，54 份使用 `WtaAlertDialog`，6 份直接调用
`ModalBottomSheet`，12 份直接调用 `Dialog`。这些计数可重叠，只用于定位适配面，
不等于逐行审查了全部 174 份文件或每个控件已经运行。

## 4. 当前架构与状态所有权

### 4.1 四个不同层次

| 层次 | 当前职责 | 重构时应避免的混淆 |
| --- | --- | --- |
| Kiyori 主进程 | 工具目录、主题偏好、共享 AI、网络代理、通用文件/导出/权限等 | 不能在工具进程重建同一套全局 owner |
| 内置工作台进程 | WebToApp 项目、编辑器、预览协调、构建和专属运行环境 | 可以重组 UI 和必要状态组织，不能用一套新的并行项目库替代而不迁移 |
| 预览/运行子进程 | 上游信任隔离预览、Node 等子进程 | 是同 UID 进程隔离，不是操作系统权限沙箱 |
| 生成的独立应用 | 从 shell 模板生成，携带项目配置、内容和所需运行时 | 必须脱离 Kiyori 独立安装运行，不能引入宿主桥或主应用类 |

### 4.2 当前模块关系

```text
Kiyori 工具目录 / AI 抽屉 / 快捷工具
    → WebToAppLauncher / 旧导航的 WebToAppRoute
    → com.webtoapp.ui.MainActivity（同 APK，非导出，:webtoapp）
    → 上游项目 repository / editor / preview / ApkBuilder

Kiyori AI 工作区 Android 导出
    → ExportDialogs.exportAndroidApp
    → WebToAppBuildClient：冻结 HTML 与图标输入
    → 非导出 Messenger BuildService（:webtoapp）
    → 同一个 ApkBuilder
    → 宿主 WorkspaceExportFile 原子发布

工作台 Windows 动作
    → WindowsWebExportActivity（主进程）
    → 原 HtmlPackagerScreen(windowsOnly = true)
    → 原 exportWindowsApp / ExeEditor

:webtoapp:shell 源码构建
    → shell-release.apk
    → 宿主生成 assets/template/webview_shell.apk
    → ApkBuilder 生成用户独立 APK
```

这说明“共用打包器”已成立；“共用完整构建会话与产物体验”尚未成立。
工作台自身直接调用 `ApkBuilder`，AI HTML 导出经过单独的 IPC 服务会话。

### 4.3 已有隔离措施

- `KiyoriApplication` 在初始化主进程业务前识别模块进程，委托原 `WebToAppApplication`。
- `WebToAppContext` 对文件、缓存、偏好、数据库和外部专属目录作命名空间隔离。
- 主要 WebView 数据目录使用模块后缀；预览/Node 等进程名称加模块前缀。
- 上游资源生成时加 `wta_`，Provider authority 和通知使用模块命名空间。
- 普通工作台/预览 Activity 非导出；桌面快捷方式启动器保留导出和原 HMAC 校验。
- OkHttp/系统代理选择及 WebView 默认路由查询主进程网络桥，不创建第二个 Mihomo。
- 专属项目代理设置仍由项目配置表达，生成应用保留自己的网络策略。

重构应审阅这些措施是否覆盖新增路径，不能因 UI 改造误删。

## 5. 现有功能清单与保留基线

下表表示存在源码和入口，不表示每种类型都已在目标设备验证。

| 功能组 | 当前能力 | 建议归属与重构要求 |
| --- | --- | --- |
| 网址应用 | 单网址、WebView 与网络相关配置 | 保留创建/编辑/预览/构建主链 |
| 多网页 | 多站点、标签/卡片等显示模型 | 保留项目模型，不简化成单一 URL |
| HTML | ZIP/文件夹/文件导入、入口文件、本地加载配置 | 保留导入器及规范化能力，统一可恢复草稿 |
| 前端工程 | 框架工程、依赖与构建、模板样例 | 展示真实准备条件，避免与静态 HTML 混为一类 |
| 离线网站 | 网站离线采集与项目创建 | 保留独立任务、取消、失败和输入范围 |
| 图库/媒体 | 图库、图片和视频应用 | 保留，按复杂度分层，不因改名删去 |
| 服务运行时 | Node、PHP、WordPress、Python、Go | 保留专属环境、端口和二进制前提；不承诺统一支持 Windows |
| 编辑 | 核心配置与通用配置、图标、页面/应用行为 | 可以重设表单，但保留字段语义与存量配置 |
| Android 导出 | APK、引擎、架构、签名、加密、隔离、通知等 | 保留原打包能力，整理配置层级与构建状态 |
| AAB | AAB 导出与发布条件检查 | 名称应表达实际能力，不暗示已上传商店 |
| Windows 导出 | 既有网页工程 EXE 导出 | 保留 owner，补当前项目交接和平台能力说明 |
| 构建产物 | 历史、安装、分享、源项目导出、清理 | 统一入口，内部缓存与显式导出分清 |
| 项目组织 | 搜索、类型/分类、列表/网格、移动分类、删除 | 偏好和项目身份不因新 UI 重置 |
| 快捷启动 | 桌面快捷方式、预览、独立任务 | 保留签名校验与返回语义 |
| 扩展 | 插件管理、编辑、市场 | 与 Kiyori 扩展格式是否兼容需核实，不能假定直接替换 |
| AI/Agent | 独立模型配置、项目生成/编辑和本地 MCP | 复用宿主配置与请求能力的同时保留项目操作语义 |
| 文件库 | 项目、个人文件、日志、导入、保存、分享 | 通用文件 UI 可委托宿主，项目删除等业务仍须通知原 owner |
| 备份恢复 | 项目资源、源包兼容、逐项目签名备份 | 保留格式及密码/失败语义，不能只留下整包备份 |
| 专项管理 | 浏览器引擎、Hosts/广告规则、运行依赖、端口、统计 | 按项目功能归组，避免和宿主全局设置混淆 |

`AdvancedAppTypes` 将图片、视频、WordPress、Node、PHP、Python、Go 标为高级类型；
`HostRuntimePrefs` 的高级开关默认关闭。目前开关位于“关于”，不仅影响展示，
也参与创建、预览和导出的可用性判断。删除“关于”前必须迁移或重新设计这条策略。

## 6. 应参考的 Kiyori 实现

### 6.1 设计权威顺序

1. 当前用户要求及适用 `AGENTS.md`。
2. [Material 设计系统](../../doc-src/architecture/material_design_system.md)与已生效的产品合同。
3. 当前共用 token、组件和真实调用方式。
4. 阅读、图片生成等已完成的适配代码，作为可复用实现证据。
5. 上游外观及第三方规范，作为参考，不能覆盖 Kiyori 的既有产品规则。

不要为了追求“最新 Material”顺手更换 Compose/AGP 版本。具体 API 以当前解析制品为准。
现有正式规则已规定颜色、形状、字体、顶底栏、安全区、弹窗和动效，不应另创一套工具设计系统。

### 6.2 阅读的借鉴点

- `ReaderDesign` 注入纯颜色、Typography、Shapes 和原生 View 主题。
- `ReaderChrome` 提供导航项、设置图标和抽屉槽位，上游仍持有内容、导航与数据。
- `KiyoriReaderChrome` 复用 `KiyoriBottomBarRow/Item`、`KiyoriModalBottomDrawer`。
- 主进程非导出文件、AI、设置和 TTS 窗口保留阅读返回位置，不直接借 singleTask 主入口清栈。
- 阅读仍保留正文排版、书源和业务偏好；统一风格没有变成删除领域能力。

阅读自己的语言偏好是既有兼容选择，不必机械复制到这个新工具。

### 6.3 图片生成的借鉴点

- `KiyoriImageGenerationChrome` 的适配范围包含主题、侧栏、搜索、设置、弹窗、底抽屉等。
- 业务状态、模型、工作流和生成 owner 仍在原运行时，宿主负责呈现及必要能力交接。
- `KiyoriImageGenerationAppearance` 从主进程交接已经解析的外观快照，子进程不重新打开同一 DataStore。
- 导航遮罩、抽屉关闭、返回回调和设置入口有明确生命周期，而非在每页重复搭一个弹层。

当前 WebToApp 直接借用了名称带 ImageGeneration 的外观快照工具。
可评估抽取通用的工具外观契约，但抽取应服务真实复用，不为改名引入不必要层级。

### 6.4 可复用组件地图

| 用途 | 现有入口 | 使用边界 |
| --- | --- | --- |
| 纯根主题 | `design.theme.KiyoriTheme` | 接收已解析颜色/字体，不创建全局偏好 owner |
| 设置布局 | `KiyoriSettingsWorkspacePage`、`KiyoriCollapsingSettingsPage` | 长表单/分组页，业务继续持有自身滚动和草稿 |
| 简单表单 | `ToolboxForm`、`ToolboxSection` | 不强套到代码、日志、预览画布或复杂双栏编辑器 |
| 顶栏 | `KiyoriTopBarActions`、`KiyoriTopBarIconButton` | 对齐动作槽、图案和语义，不缩小命中区凑按钮 |
| 底栏 | `KiyoriActionBar`、`KiyoriBottomBarRow/Item` | 动作与导航语义分清，不能照抄阅读五项数量 |
| 模态 | `KiyoriModalBottomDrawer`、`KiyoriModalSideDrawer` | 关闭动画结束再卸载，遮罩及 inset 由共享宿主持有 |
| 确认/输入/详情 | `KiyoriAlertDialog` 及 Confirm/TextInput/Choice/Detail 变体 | 保留 busy、取消、危险操作和输入语义 |
| 字段与搜索 | `KiyoriOutlinedTextField`、`KiyoriCompactTextField`、`KiyoriSearchField` | 保留 TextFieldValue 选区、IME composing、校验和键盘动作 |
| 状态与反馈 | `KiyoriStateMessage`、`rememberKiyoriSnackbarFeedback` | 区分空/加载/错误；只给当前页面反馈 |
| 形状与颜色 | `KiyoriUiShapes`、语义色与设置色角色 | 不保留一套脱离宿主的 WtaRadius/固定语义色 |
| 动效 | `KiyoriMotion`、`rememberKiyoriReducedMotion`、`kiyoriPressScale` | 同一策略控制有限与持续动效，设备效果另验 |

部分组件是 app 内部可见符号。库不能直接反向依赖 app；应通过宿主实现的纯 UI 接口调用。

## 7. 问题目录与证据

### 7.1 P-01：独立语言与引导阻挡工具入口

**等级 F，整改优先。** `MainActivity.setContent` 调用 `InitializeLanguage`，再等待
`OnboardingPrefs.completedFlow`；只有两者完成才显示 `AppNavigation`。
随后还可能显示 `HostStartupPermissionGuide`。

影响：用户已经完成 Kiyori 初始化，打开一个工具又经历语言、产品介绍和权限说明；
工具的启动及返回不再像其他工具。加载阶段还缺少清晰的任务状态呈现。

应取消独立选择门槛，把语言初始化与 UI 是否可进入解耦。保留按操作触发的必要说明。
验收：全新工具状态直接进入正确语言的项目页；已有项目、偏好和权限不被重置。

### 7.2 P-02：语言列表与宿主不一致

**等级 F。** 宿主支持 zh/en/ko/es/ms/id/pt-BR，另有跟随系统；上游 AppLanguage 有
zh/en/ar/pt/es/fr/de/ru/ja/ko，没有 ms/id 和独立 pt-BR。当前外观快照没有语言字段。
上游 `LanguageManager.applyLanguage` 会设置进程 Locale 并创建配置 Context。

风险：删除页面但不改变 selectedLanguageFlow 的门槛会阻挡启动；只写一个已选择标志
不能解决文字和布局方向；仅把现有 enum 对上也不能补齐缺失翻译。
Android 包级 locale 与已保存上游选择的实际交互还需设备验证，不能假定所有语言必然错乱。

要求：明确已解析语言、跟随系统、地区映射、缺失翻译及各冷入口策略；
不能未经产品决定悄悄新增语言回退。生成应用的本地化能力与宿主语言 UI 分开处理。

### 7.3 P-03：“关于”混合宣传与实际功能

**等级 F，删除前置条件。** `AboutScreen` 包含 AboutHostPermissions、AboutPreferences、
ContactGrid、TrustAndLicenses、Community、FeatureTour、Legal、OtherProjects 和页脚。
Preferences 又含 Descriptions、SeparateTasks、AdvancedFeatures、LocalMcp。
进入页面会触发作者其他仓库缓存读取和加载。

影响：产品归属混乱；直接删页面会造成高级类型和控制接口的设置失联。
处理：先迁移功能设置与按需帮助，再删除内置版的宣传/独立应用维护链。
“关于”不应换个名字继续保留原来的混杂页面。

### 7.4 P-04：“显示说明”开关与嵌入呈现脱节

**等级 F，用户可见逻辑缺口。** 开关写入 ThemeManager.showDescriptionsFlow。
上游正常 Theme 提供 `LocalShowDescriptions`；生成适配在嵌入模式提前委托宿主主题。
当前 `WebToAppDesign.Theme` 只提供 AppTheme、IsDarkTheme 和默认 AnimationSettings，
没有提供 LocalShowDescriptions，消费方因而使用其默认 true。

处理：若保留说明显示偏好，将其作为工具偏好接入唯一状态；也可重设渐进说明机制，
但应取消失效开关，并说明存量设置如何解释。验收应检查真实说明节点，不只检查布尔值。

### 7.5 P-05：构建中侧滑和返回存在不一致路径

**等级 F + R，优先定向复现。** BuildApkScreen 把 onBack 包装成“非构建中才执行”。
WtaScreen 收到非空 onBack 就挂载 WtaSwipeBackContainer；容器完成提交手势后
先把内容移出，再调用回调。构建中该回调不导航，静态路径存在页面移出却未返回的风险。
构建页没有自己的系统 BackHandler，AppNavigation 的 editorSave 保护不覆盖这条构建路由。

本报告没有设备复现，不能把上述路径写成已发生的白屏事故。
处理目标：顶栏、系统返回、手势、弹窗返回都进入同一规则；禁止提交的手势不能先移出内容。
验收：构建/准备/取消中分别操作各类 Back，页面与任务均有明确终态，不重复 pop。

### 7.6 P-06：构建会话依赖页面生命周期

**等级 F + R。** BuildApkContent 使用 rememberCoroutineScope、remember 的 busy/progress/result。
startBuild 包含运行时准备、预检和构建，未以统一的任务 owner 管理整个可恢复会话。
AI 导出另经 WebToAppBuildService，虽然打包器相同，任务呈现和寿命并不统一。

需核实页面离开、系统重建、依赖准备异常和进程死亡时的实际结果。
不应保证后台继续运行，除非新设计真实实现；也不能用关闭 UI 冒充完成取消。
可选方向是模块任务 owner 暴露会话 ID、冻结配置、进度、取消与终态，UI 只订阅。
需要先检查上游锁、缓存和历史机制，再决定最小必要调整，避免再建第二个构建器。

### 7.7 P-07：编辑草稿恢复不足

**等级 F + R。** CreateHtmlAppScreen 等页面的名称、图标、导入分析、文件列表、
加载方式和开关等大量状态采用普通 remember。
Manifest 的 configChanges 规避部分重建，不覆盖进程死亡，也不能证明所有配置变化安全。

需要区分轻量 UI 状态、项目草稿和磁盘资源。不能把大文件/完整模型塞进 Bundle。
建议使用明确草稿修订与可恢复路径，正确处理选择器往返、主题变化、后台回收和离开确认。
对所有编辑页应按字段/资源/保存 owner 做清单，不能只修 HTML 的一两个字段。

### 7.8 P-08：动效与形状仍是并行体系

**等级 F。** 当前 WebToAppChrome 只有三个槽位；WtaMotion 有自己的速度/开关/弹簧，
WtaRadius 和部分语义色独立固定；嵌入分支提供默认 AnimationSettings，跳过原主题的偏好同步。
应用 MaterialTheme 同色并不能统一这些行为。

这并不证明 Android 系统关闭动画后每个 Compose 动画仍会播放；系统实际缩放行为应实测。
整改是接入同一 Kiyori 策略及控件 owner，清理第二套用户级动画配置和硬编码形状。
预览 Activity 的 HostPreviewMotion、页面 NavHost、按压、展开、持续动画都要覆盖。

### 7.9 P-09：首页顶栏与菜单职责过载

**等级 F + D。** 原 actions 有语言、网格/列表、搜索、更多；宿主又插入 Windows 和返回。
返回位于 actions 而非导航槽。菜单混合 Agent、模型、插件、修改器、Linux 环境、依赖、端口、
内核、Hosts、统计、Google Play、文件、备份、外观和关于。

窄屏/大字体实际裁切程度未测，不能给出确定像素故障。
但动作层级和设置归属应重新设计，不能依靠缩小点击区域塞下所有图标。

### 7.10 P-10：Windows 与当前项目割裂

**等级 F。** WindowsWebExportActivity 仅打开 HtmlPackagerScreen(windowsOnly = true)，
没有接收当前项目输入。现有导出能力保留，但用户要进入另一套导入流程。

需要设计“项目类型 × 目标平台”的真实能力表。支持的 HTML/前端输入应交接同一项目快照；
URL、图库、服务运行时是否支持 Windows 必须实证，不能给所有类型显示一个虚假的可用按钮。
禁止失败时自动生成另一平台或忽略不支持字段。

### 7.11 P-11：用户可见产物入口不统一

**等级 F + D。** 工作台 ApkBuilder.resolveOutputDir 使用模块 externalFiles/files 的 built_apks；
AI 导出获取签名文件后由 WorkspaceExportFile 发布到 Kiyori 主动导出目录。

这不等于私有构建目录错误。内部缓存、分析、历史和最终用户导出可以不同，
但需要统一“已构建/已保存/已分享/已请求安装”的表达及结果入口。
重构不应直接搬空旧目录，导致 BuildHistory 路径和既有产物失效。

### 7.12 P-12：空项目状态没有明确终态

**等级 F + R。** BuildApkScreen 将 repository 的初始 null 和项目不存在都显示为加载。
被删除/无效 ID 的实际入口需复现，但代码没有提供明确 NotFound 分支。
应区分 Loading、Ready、NotFound、Failed，并给出返回/重试，不保留无限等待。

### 7.13 P-13：通用 AI、文件和权限仍有重复体验

**等级 F + D。** AiSettingsScreen 构造独立 AiConfigManager/AiApiClient，维护 key/model/catalog；
文件管理使用上游 FileLibraryModel；包级权限由 HostPermission 的独立 UI 管理。

这些实现不一定都是错误，不能直接批量删除。需要逐项比较与 Kiyori 的数据/协议语义，
通用配置和界面复用宿主，项目操作、特殊格式和权限声明保留原职责。
AI 生成器和 Agent 的工程工具能力不能用一个普通聊天窗口替代。

### 7.14 P-14：命名与能力表达不准确

**等级 F + D。** 主页“我的应用”和工具“网页打包”混合工程、可运行预览与已安装应用。
PlayStoreScreen 主要使用 AabExportCoordinator 和 PlayPolicyChecker 做导出及检查。
建议按“项目/预览/构建产物/安装状态”区分，并评估“AAB 导出与发布检查”等准确文案。

## 8. 删除、迁移、复用与保留矩阵

| 内容 | 目标处理 | 删除或迁移前必须确认 |
| --- | --- | --- |
| 强制语言页、主页语言按钮 | 内置版移除，跟随宿主 | 所有冷入口语言初始化、翻译覆盖、RTL、旧值解释 |
| 独立应用三页引导 | 不再阻挡进入工具 | 有价值的操作帮助迁到空态/帮助；不动 Kiyori 全局引导 |
| 作者联系、社群、二维码、推荐项目、宣传页脚 | 内置 UI 与主动调用链移除 | 资源零引用；其他功能不共用；来源快照原文保留 |
| 独立 About route | 移除 | 有效设置和帮助已经迁出，旧入口有明确去向 |
| 上游独立更新/安装维护 | 不接管 Kiyori；清理残留 | 不误删生成 APK 安装能力、运行时下载和插件更新 |
| 开源与来源 | 集中到现有更多功能开源协议 | WebToApp 条目去重、固定 revision、许可原文和依赖归属 |
| 上游隐私/用户协议宣传 | 宿主入口统一 | 文案必须反映实际 AI/联网/本地服务行为，不能只是改品牌 |
| 全局字体/主题/圆角/动画设置 | 使用宿主唯一偏好 | 区分项目导出外观；保留列表/网格等真实工具偏好 |
| 高级类型、独立任务、MCP、说明显示 | 工具设置内重新分组 | 原开关影响的不只是可见性；存量项目应继续可管理 |
| 模型和 key 配置 | 评估宿主能力桥 | 协议、模型角色、工具调用、取消、用量及失败语义兼容 |
| 文件选择/浏览/分享 | 通用 UI 委托宿主 | 目录范围、只读/写入权限、返回位置、仓库状态一致 |
| 签名/项目备份 | 保留并重新适配界面 | 签名密码、导入失败、原格式和恢复能力 |
| 运行环境、端口、引擎 | 工具专属高级管理 | ABI/来源/校验/下载/依赖安装保持完整 |
| 用户生成应用的主题/启动/激活/权限 | 保留项目能力 | 不把宿主的呈现清理应用到独立生成程序 |

删除范围针对内置版产品呈现和失效调用链。许可证、来源锁、协议标识及合法领域配置
不是“上游残留垃圾”。实际代码删除需逐项追踪消费者，并以白名单审查最终差异。

## 9. 名称、信息架构与页面设计议题

### 9.1 名称建议及取舍

| 名称 | 优点 | 风险或限制 |
| --- | --- | --- |
| 应用构建（初步推荐） | 对齐“图片生成”等功能型命名，覆盖多类工程和构建 | 需用说明限定支持范围，不能暗示任意原生应用开发 |
| 应用制作 | 对普通用户易理解，强调制作结果 | 稍偏向低代码产品，专业构建能力要解释 |
| 网页打包 | 沿用已有认知，短而明确 | 对服务运行时、媒体和工程工作台表达不足 |

最终名称由 Gemini 结合全工具目录自行选择并论证。显示名改动应覆盖目录、顶栏、
搜索、抽屉快捷、无障碍标签和对应语言；保留 `toolbox.html_packager`，不重建用户常用与顺序。

### 9.2 必须表达的内容层次

必须清楚区分项目、可运行预览、构建配置、构建过程、构建文件、主动保存和安装请求。
分类应服务任务，不把所有内部模块都暴露成一级菜单。

一个可讨论的候选是：主页显示项目，顶栏返回/搜索/更多，底部“新建/导入/产物/设置”；
新建由共享抽屉分类展示，复杂工具归设置或开发工具页。
**这只是候选，不要求 Gemini 固定采用四动作底栏。** 可比较侧栏、少量主标签、列表详情等方案，
但要说明小屏单手使用、大屏、返回来源和菜单规模如何处理。

### 9.3 页面任务与状态

| 页面/流程 | 主任务 | 至少需要的状态与动作 |
| --- | --- | --- |
| 项目首页 | 找到、创建、导入、继续项目 | 首次空态、筛选无结果、加载失败、项目状态、可发现的主要动作 |
| 创建类型选择 | 选择真实可用的项目类型 | 常用/高级分层、运行环境前提、支持目标、说明与禁用原因 |
| 导入 | 正确取得和规范化输入 | 选目录/ZIP/文件、入口选择、分析进度、错误、取消、重复与资源限制 |
| 编辑 | 修改并保存可恢复工程 | 草稿、脏状态、校验、保存中、失败重试、离开规则 |
| 预览 | 验证项目真实行为 | 准备、运行、失败、停止、返回原位置、权限与网络说明 |
| 构建配置 | 选择目标与必要参数 | 平台能力、签名、版本、引擎/架构、预检、渐进高级配置 |
| 构建过程 | 观察并控制真实任务 | 阶段、进度/未知进度、取消中、失败、恢复或重新打开 |
| 构建结果 | 使用和追踪产物 | 文件身份、签名/版本、保存、定位、分享、请求安装、源码导出 |
| 工具设置 | 管理工具级行为与资源 | 正确 owner、作用范围、生效时间、忙碌状态与失败反馈 |

卡片点击、显式预览、编辑入口和长按兼容需要最终决策。不要同时改变所有默认动作而没有说明。
对已存在的项目应保留可用路径，不因高级开关的呈现变化变成无法编辑的孤立记录。

## 10. UI、布局与无障碍要求

### 10.1 视觉规则

- 使用 Kiyori 共用颜色、Typography 和形状；用户字体/字号及系统缩放保持有效。
- 普通顶底栏使用既有 surface 规则；分组页面、内容层次和浮层使用既有语义角色。
- 共用规则中字段 12dp、内容容器 16dp、模态 28dp；读取 token，不再在各页复制数字。
- 图标采用全项目既有风格和语义色，不把每项都做成不同形状的宣传入口。
- 中性低层级表面、清晰分组和可读信息优先；代码、媒体和项目预览保留内容语义。
- 不引入新的强制玻璃、独立主题选择器、无限装饰动画或全屏品牌欢迎页。

### 10.2 尺寸与输入

- 按真实可用窗口和字体度量布局，覆盖手机、横屏、分屏、平板与折叠变化。
- 触控目标至少遵循共用 48dp/底栏整格合同，不用缩放整个按钮挤布局。
- 普通表单限制可读宽度；代码、日志、预览和列表详情保留专业空间。
- Insets 由明确宿主消费一次；状态栏背景、导航栏、IME、Dialog 各自边界须检查。
- 多行字段自然增高并保持有界编辑滚动，不能固定高度裁掉标签或错误说明。
- 保留 IME composing、选区、撤销、焦点和系统选择器授权；不要用 String 化抹掉类型差异。

### 10.3 无障碍与反馈

- 交互节点有准确 label、role、selected、enabled 和状态说明；图标描述不重复朗读。
- 选中、错误和不可用不能只靠颜色；大字体不隐藏关键操作。
- 加载、空态、没有匹配、项目不存在、准备失败应不同呈现。
- 失败保留输入与上一结果，并标明结果所属项目/修订/任务；不要用旧结果伪装新成功。
- Snackbar 只做简短反馈；破坏性决策、输入和详情使用既有模态组件。
- 构建进度不能让整页在每个日志事件时重组或持续强制滚到底部。

## 11. 动画、手势和返回规则

### 11.1 统一层级

| 场景 | 设计要求 |
| --- | --- |
| 工具箱进入工作台 | 对齐阅读/图片生成直接进入方式，避免多余系统侧滑与重复路由过渡 |
| 工具内部页面 | 采用同一方向和层级策略，前进/返回一致，快速点击不重复导航 |
| 编辑区内展开 | 使用统一面板/效果动效，不改变滚动和焦点 owner |
| 抽屉 | 复用共享开关与 Hidden 后卸载合同，手势取消恢复稳定位置 |
| 预览 Activity | 只允许一个明确的窗口过渡来源，返回恢复原工程与列表位置 |
| 构建状态 | 动效表达实际状态，取消中和失败有文字，不能靠转圈代替终态 |
| 减弱动效 | 跟随 Kiyori 与系统策略，持续装饰动画、位移和触觉分别检查 |

不能把“全部无动画”当成统一方案，也不能为保留上游手感叠加两套 spring、侧滑和遮罩。
具体时长与物理曲线从共用实现读取，Gemini 不应凭旧文档猜测版本/API。

### 11.2 返回优先级

需由最终设计明确并验证以下顺序：当前模态/选择器 → 页面子层 → 脏草稿或运行任务决策 →
工具内部上一位置 → 原工具箱/AI/文档来源。

同一任务必须统一顶栏返回、系统返回、预测性返回或自定义侧滑的接受条件。
不能提交了视觉离场才发现业务拒绝离开；不能一个返回取消任务、另一个返回只关 UI。
若允许离开后运行，应提供可重新进入的任务入口和真实后台生命周期；若取消后退出，
应等待原执行退出再清理输入与窗口。

不要直接调用 singleTask 主 Activity 打开设置/文件/AI，使下方工具栈被清掉。
参考阅读使用主进程非导出桥接窗口，并在返回后刷新必要快照，不复制全局状态。

## 12. 状态、任务与并发设计要求

### 12.1 需要区分的状态所有者

| 状态 | 合适的责任边界 | 不应采用的替代 |
| --- | --- | --- |
| 项目持久事实 | 原 repository/database 及必要的显式迁移 | UI 另存一份独立项目列表 |
| 编辑草稿 | 项目草稿 owner、修订和资源引用 | 全部只放 remember，或把资源字节塞 Bundle |
| 小型呈现状态 | 导航项、滚动、展开、焦点的可恢复状态 | 为每个控件新建持久数据库 |
| 构建执行 | 模块内唯一任务会话与原 ApkBuilder | 按钮各创建一个独立执行器 |
| 全局偏好 | Kiyori 主进程原 owner | 子进程并行打开宿主 DataStore |
| 输出文件 | 构建缓存与显式发布各有职责 | 为统一目录随意搬动或删除历史路径 |

### 12.2 构建会话的最低契约

最终实现可以采用不同类型名，但应表达 Idle、Preparing、Running、Cancelling、Succeeded、
Failed、Cancelled 等真实阶段，并明确哪些阶段可离开、可重试、可重入。

建议每次执行至少具有任务 ID、项目 ID/修订、冻结配置、输入快照身份、开始/终止时间、
阶段与有界进度、产物身份、失败分类和取消状态。哪些必须落盘由恢复目标和成本决定。
重新组合、旋转、返回结果窗口或重复点击都不能重新提交同一副作用。

取消是请求，不等于执行已停止。同步 I/O、native、子进程及下载退出前不得抢先清理其输入。
旧回调必须按任务代际过滤，不能覆盖新任务；同包名锁、输出唯一名及缓存键要继续有效。
IPC 需覆盖绑定失败、服务死亡、重复消息、取消与结果竞态、后台执行限制和大输入传输。

现有 BuildClient 仅交接 HTML 目录，并非全项目通用序列化协议。
如要让所有工作台项目共用任务服务，应设计适用请求类型与冻结策略，不能把任意 WebApp
直接塞 Binder 或让主进程读取上游数据库后复制第二份事实。

### 12.3 保存、删除与恢复

保存应有独立 busy/失败状态，成功确认后才退出编辑；失败保留草稿。
项目资源操作要处理磁盘不足、读取授权失效、文件消失、同名和符号链接。
删除项目、删除产物、清缓存、清运行环境和移除签名是不同操作，不能共用含糊“清理全部”。
重建恢复应验证项目/草稿/资源身份，而不是只恢复页面索引。

## 13. Kiyori 能力复用的具体边界

### 13.1 AI 与模型

目标是用户在 Kiyori 配置模型后，工具可以在明确任务语义下使用该能力，而不是重新录入 key。
需比较上游 provider/model/tool-call/stream/cancel 与宿主协议和模型角色，保留工程操作能力。
优先让请求留在主进程原 AI owner，通过窄接口传递任务和结果；不自动复制凭据到工具偏好、
备份、运行环境变量或生成 APK。

如果初期无法完成全部 Agent 适配，应明确保留边界和差异，不能隐藏能力后声称已经完全融合。
普通聊天、项目生成和可执行工程 Agent 可以有不同界面任务，但使用配置与授权规则应统一。

### 13.2 文件与浏览器

通用文件 UI 可借用主进程现有会话，需限定初始目录、读写范围、后台写入互斥和返回位置。
项目资源的删除/重命名若影响数据库，仍通过原领域操作执行，不能由文件 UI 绕过。

文档、文件和源包导入采用真实 URI 授权及快照校验。预览保持项目隔离和专属配置；
普通“在浏览器打开”可委托宿主浏览器，但必须保留返回来源，不强行复用预览 Cookie/插件状态。

### 13.3 权限、网络、下载与日志

包级授权集中到宿主权限入口，生成应用权限字段继续归项目。
保留唯一 Mihomo 与现有网络桥；本地服务 loopback、项目显式代理和生成程序网络分别解释。

运行时下载可以复用进度列表、通知和统一反馈，安装、摘要、ABI 和布局校验仍归依赖 owner。
不要把“启动下载”显示为“安装成功”。日志可汇入全局诊断入口，构建详细报告继续关联任务；
不记录 API key、签名密码、MCP token 或不必要的用户文件正文。

### 13.4 备份与本地 MCP

保留逐项目签名备份及原格式导入。宿主 RawSnapshotBackupManager 涉及 files、偏好和数据库
整包范围，但这不自动证明活跃工具进程的数据库快照一致，也不等价于可移植的项目备份。
若统一整包备份，应明确跨进程 checkpoint/停写、签名数据策略及恢复后的进程重启。

上游本地 MCP 是项目控制服务，Kiyori 的 MCP 客户端/扩展设置未必是同一角色。
默认开关、地址/端口、token、权限确认和停止应可管理；是否进一步注册为 Kiyori 工具能力
由最终方案决定，不能用无关的 MCP 设置页替代而丢掉控制协议。

## 14. 开源归属、关于与初始化的收敛

### 14.1 来源集中展示

现有开源协议目录已有 WebToApp 基础条目。建议扩展可定位详情，至少表达组件名、用途、
项目地址、固定来源 revision、许可及原文入口；依赖继续在统一清单中按真实制品记录。
作者宣传内容不进入许可中心。上游原始许可证、版权和必要通知继续保存，不能改写归属。

工作台自身不再维护另一套 About/更新/社区/法律中心。
若提供“开源来源”快捷项，通过保持返回栈的宿主窗口定位对应条目即可。
原隐私说明是否适用于 Kiyori 当前 AI、网络、MCP 和下载行为需重新核对，不能只替换名字。

### 14.2 初始化结果

新用户第一次打开应看到正确外观和语言的项目页；无项目时提供创建/导入及简短用途说明。
有运行环境前提的类型在选用时解释，不先展示整套 Linux/AI/权限配置向导。
已有用户的语言、主题或高级偏好迁移要有明确规则，不应为了清理 UI 删除项目、签名和备份。

## 15. 构建、依赖与安全兼容底线

### 15.1 当前构建机制

- `tools/webtoapp/integration.py` 负责来源审计和生成式适配；`configure_build.py` 显式物化 Gradle 适配。
- 自定义任务类型在 buildSrc，模块脚本只负责配置与 Variant 接线。
- shell 使用上游 runtime-only 子集、reduced strings、R8 和 native 构建；生成 APK 不提交源码 assets。
- 宿主共享既有 Compose/Koin/密码库等实际 ABI；Cronet 使用阅读已经供应的制品。
- Gecko transform 只裁剪相应 AAR 的 native/omni，保留 Java/资源，不能全局排除 Office 同名 native。
- 固定 protoc 任务代替与当前 AGP 不兼容的旧插件 DSL；不要因 UI 设计撤回已解决的兼容措施。
- 宿主库保留上游诊断/备份来源版本常量 `2.9.9 / 93`；实际 Kiyori 与自有辅助 APK 仍固定 `0.1.0 / 1`。

准确工具链以根 `toolchains.json` 为准。本报告基线包括 AGP 9.5.1、Kotlin 2.4.21、
Gradle 9.9.2、compile SDK 37.2、target SDK 36、min SDK 26；这些是观察值，不是升级建议。
shell 为生成应用保留自己的低 API 兼容及依赖子集，不能机械套宿主全部依赖。

### 15.2 必须保留的安全与兼容性质

| 领域 | 最低要求 |
| --- | --- |
| 独立模板 | 只能用源码构建的 shell；缺失明确失败，不能以宿主 APK 替代 |
| 生成程序 | 不包含 Kiyori、阅读、Nightmare 或宿主 bridge；不依赖宿主已安装/运行 |
| 签名 | 旧网页导出签名迁移失败明确停止，不换 key 悄悄继续；原输入可恢复 |
| Provider/IPC | 非导出或有明确窄协议；校验路径、身份、输入类型及失败终态 |
| 快捷方式 | 导出 launcher 的 HMAC 校验在解析和使用不可信 payload 之前 |
| 文件输入 | 拒绝路径逃逸/符号链接；快照完整、取消安全；大工程有界处理 |
| Native | 核验实际 APK 的 ABI、16KB 对齐、唯一 C++ runtime 和符号闭合 |
| 凭据 | 宿主 AI、签名密码和 MCP token 不因 UI 复用进入额外偏好、日志或导出 APK |
| 身份 | 不批量替换协议/数据库/JSON/AIDL/JNI/资源锁标识以追求“无上游字符串” |

## 16. 给 Gemini 的设计交付要求

### 16.1 先形成可审阅的最终设计

应至少交付下列内容，具体表达方式可自主选择：

1. 对报告关键事实的复核，以及不同意本报告建议的具体理由。
2. 工具定位、最终名称与能力范围；全工具目录和多语言映射。
3. 完整信息架构、关键用户旅程及小屏/大屏布局，解释导航选择。
4. 页面清单及每页加载、空、错误、busy、取消和恢复状态。
5. 组件/token/动画映射表，说明如何复用 Kiyori，如何处理直接 Material 调用。
6. 模块和状态所有权图，项目草稿、构建会话、IPC 与主进程能力接口。
7. 字段和能力保留矩阵；删除、迁移、保留和明确未支持项。
8. 存量项目、偏好、签名、产物和备份的兼容及回滚设计。
9. 分阶段文件清单、依赖顺序、测试计划、真机矩阵和完成条件。

不要只交几张静态页面，遗漏真实生命周期、错误路径和共享服务接口。

### 16.2 必须自主回答的设计问题

- 主任务是管理可运行应用、管理制作工程，还是两者分层？首页应如何表达？
- 保留哪些一键预览行为，卡片点击/编辑/构建的默认语义是什么？
- 有多少一级目的地，为什么采用底栏、侧栏或列表详情？
- 创建类型如何渐进展示，环境未准备时提供什么真实动作？
- 工作台和 AI 工作区如何共用构建会话，是否支持离开继续，失败后如何恢复？
- Windows 对哪些项目可用，如何避免另导入一份内容？
- AI 生成与工程 Agent 如何借用宿主配置，同时保留工具操作和授权？
- 项目备份与整包备份如何互补，签名如何恢复而不泄露或误换？
- 多少适配放在公共包装器，哪些页面需要重做，如何保持上游升级可审计？
- 哪些共用接口值得抽取，哪些仅是当前工具需要而不应泛化到全项目？

### 16.3 不应提交的“看似完成”方案

- 只换颜色/标题，原独立语言、关于、菜单和返回问题继续存在。
- 删除大量入口后宣称简洁，却丢失高级项目、备份、签名或 AAB 能力。
- 换成新 UI，但点击后仍打开另一套上游 UI，形成双层壳。
- 自动复制模型 key、数据库或全局偏好来假装共享。
- 所有输入塞 Bundle，所有后台任务绑页面，所有错误用 Toast 吞掉。
- 修改来源锁、禁用测试、加降级路径或以旧模板掩盖缺失构建。
- 本地编译通过便称视觉、设备、生成应用和覆盖升级全部完成。

## 17. 建议实施阶段与审查点

阶段名称和次序可以调整，但功能与迁移不应在视觉完成之后才补救。

| 阶段 | 主要产出 | 退出条件 |
| --- | --- | --- |
| A：重新核实与设计 | 实时基线、能力与字段清单、最终 IA/owner/接口方案 | 关键取舍可解释，未知项与实验清单明确 |
| B：状态和返回基础 | 构建会话、草稿、统一 Back、错误与取消终态 | 竞态和恢复的定向测试通过，不损坏旧项目/输出 |
| C：初始化与设置归属 | 语言快照、工具设置、关于/宣传清理、开源路由 | 新用户无重复门槛，有效功能设置全部有入口 |
| D：共用 UI 主干 | 主题以外的顶栏、抽屉、弹窗、字段、反馈、动效 | 主路径和直接调用清单均覆盖，专业内容不被压成普通表单 |
| E：完整工作流 | 新建/导入/编辑/预览/构建/产物、Windows、AI/文件桥 | 每类能力有真实可用路径与明确限制 |
| F：产物与现场验收 | 来源/测试/构建/实包/设备/兼容记录 | 逐项证据，未验项保留 verification_pending |

每阶段应先审阅 diff 的职责、错误路径和旧行为，再扩大验证。禁止并行修改同一状态所有者，
也不应未经当前授权自行派发外部模型、操作设备、提交推送或升级依赖。

## 18. 验收矩阵

### 18.1 UI 与交互

| 编号 | 场景 | 通过信号 |
| --- | --- | --- |
| U01 | 从工具箱、AI 抽屉、快捷工具和旧路由进入 | 同一工具身份，无重复启动，返回各自来源 |
| U02 | 全新模块状态 | 正确语言/主题直接进入项目页，无独立产品向导 |
| U03 | 已有项目与偏好 | 分类、顺序、网格/列表、常用、颜色和草稿按兼容策略保留 |
| U04 | 浅色/深色/自定义字体/大字体 | token 一致，无黑字暗背景、裁切、重叠或关键操作丢失 |
| U05 | 手机窄屏、横屏、短屏、分屏和大屏 | 内容可达，表单可读，日志/代码/预览保留有效空间 |
| U06 | IME、选择器、模态、系统栏 | inset 不重复，字段/动作可见，返回先关当前层 |
| U07 | 系统动画关闭及正常动画 | 统一策略，无持续无关位移；状态仍可理解 |
| U08 | 快速连点、边缘滑动、拖动取消 | 不重复导航/提交，无双 pop、离场空页面和手势抢占 |
| U09 | TalkBack、焦点、触控目标 | label/role/state 正确，命中区和操作顺序符合共用合同 |
| U10 | 开源、帮助、设置桥接往返 | 返回原项目/位置，快照更新，主入口不清掉工具栈 |

### 18.2 项目、构建与错误

| 编号 | 场景 | 通过信号 |
| --- | --- | --- |
| F01 | URL 与多网页创建、编辑、预览、构建 | 字段与原模型一致，保存后重新打开保持配置 |
| F02 | HTML 文件夹/ZIP/单文件及非默认入口 | 输入规范化正确，资源齐全，错误可解释 |
| F03 | 前端工程依赖/构建与样例 | 环境状态真实，输出可预览，失败保留工程 |
| F04 | 离线采集取消、失败和完成 | 状态明确，不产生假成功或误清理输入 |
| F05 | 图库/媒体及全部高级类型 | 无因入口清理而丢失；前提和支持范围清楚 |
| F06 | 预检失败、运行时缺失、磁盘不足 | 有明确失败终态和恢复动作，无永远 busy |
| F07 | 连续构建、同包名并发、不同项目 | 冻结配置正确，锁有效，旧文件不被覆盖 |
| F08 | 准备/构建/取消中使用所有返回入口 | 与最终离开策略一致，等待真实终态再释放资源 |
| F09 | Activity 重建、进程回收、后台切换 | 草稿可恢复，任务不重复，恢复范围如实表达 |
| F10 | IPC bind 失败、服务死亡、取消/结果竞态 | 明确失败/取消，无悬挂或旧结果污染新会话 |
| F11 | 无效/被删除项目 ID | 明确不存在，能返回，无无限加载 |
| F12 | AI 工作区 Android 导出 | 与工作台同一构建能力，输入一致，发布真实完整签名文件 |
| F13 | Windows 支持与不支持类型 | 支持项交接当前输入，不支持项明确，保留原输出能力 |
| F14 | APK/AAB/源码结果保存、分享、定位 | 文件存在、身份明确，主动导出原子提交 |
| F15 | 请求安装与安装权限拒绝 | 请求和成功状态分清，不把打开安装器当作已安装 |

### 18.3 数据、兼容与系统

| 编号 | 场景 | 通过信号 |
| --- | --- | --- |
| C01 | 旧项目/源包/备份导入 | 模型和资源不丢失，格式边界明确 |
| C02 | 旧网页导出签名迁移 | 公共证书身份保持；坏 key 明确失败，不换签名继续 |
| C03 | 逐项目签名备份与密码错误 | 正确恢复、失败不破坏原 key，密码不进日志 |
| C04 | 生成应用独立安装、冷启、覆盖升级 | 不依赖 Kiyori 运行；项目功能与配置可用 |
| C05 | 宿主与模板实包审计 | 单宿主启动器、正确进程/Provider、无宿主类泄漏 |
| C06 | 资源/通知/数据库隔离 | 不污染阅读、图片生成、Office 或主进程偏好 |
| C07 | 代理、离线、loopback、项目显式代理 | 使用正确 owner，错误可观察，不静默绕路 |
| C08 | 各专属运行时下载与校验 | 来源、摘要、ABI、安装及失败均有真实证据 |
| C09 | 快捷方式有效/伪造 payload | 合法可启动，篡改在解析使用前拒绝 |
| C10 | 目录/ZIP 逃逸、符号链接、授权失效 | 拒绝非法输入，保留合法工程，清理目标不越界 |
| C11 | 并行文件任务和备份恢复 | 不抢占宿主写任务，跨进程数据库策略明确 |
| C12 | 全局权限/语言/外观/AI 配置往返 | 唯一 owner 生效，不复制凭据或创建并行偏好 |
| C13 | 阅读、图片生成、文件、代理的相关回归 | 受影响共用组件和二进制兼容不退化 |

矩阵应依据最终方案增删。设备型号、系统版本、源码提交、APK SHA-256、输入和结果应可复核。
不要求每轮机械执行全部场景，但最终声称完整交付前应给出逐项状态与剩余条件。

## 19. 验证命令与证据管理

以下是后续实施者的入口清单，不表示本报告已经执行所有命令。
使用仓库现有 Python/Gradle 入口，准确工具链以当前合同为准。

```powershell
git status --short --branch
git rev-parse HEAD
.\.venv\Scripts\python.exe -B tools/webtoapp/integration.py audit
.\.venv\Scripts\python.exe -B tools/webtoapp/test_integration.py
.\gradlew.bat :webtoapp:testDebugUnitTest --no-daemon --console=plain
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B tools/webtoapp/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --write-catalogs
git diff --check
```

按改动风险补足返回/取消/恢复、布局与契约测试；新增测试应验证真实边界，而非重复实现。
涉及共用组件或二进制时运行相应回归与实际 APK 审计。
`tools/android/audit_android.py` 需要明确可信证书锚点和固定 JDK，按该工具合同运行，
不能从待测 APK 自己反推信任锚点来宣称签名可信。

文档/翻译/仓库卫生候选检查使用本轮真实 base 和候选提交。
`check_fresh_clone.py` 验证已经形成的提交，不能验证未提交工作区。
当前全仓架构存在既有漂移，实施者须保留失败证据并分离新旧问题，不能禁用检查或全部视为无关。

历史记录不等于远端 Actions 结果。来源、JVM、构建、实包、布局、设备、网络及用户验收
分别记录。生成 APK 和构建日志留在忽略的输出目录，不进入源码提交。

## 20. 源码与权威入口索引

以下路径和符号以本报告基线为准，行号可能漂移。优先按符号重新定位。

| 证据 ID | 入口 | 重点 |
| --- | --- | --- |
| E01 | [专项与历史证据](index.md) | 上一轮完成/未验收边界 |
| E02 | [网页打包合同](../../doc-src/contracts/webtoapp_packaging.md) | 当前所有权、进程、模板和导出契约 |
| E03 | [Material 设计系统](../../doc-src/architecture/material_design_system.md) | UI 权威、token、输入、反馈和验证 |
| E04 | [UI 来源决策](../../doc-src/decisions/0003_ui_design_source_hierarchy.md) | 来源优先级与历史归属 |
| E05 | [工具箱合同](../../doc-src/contracts/toolbox_workbench.md) | 稳定目录、共享组件和状态规则 |
| E06 | [阅读合同](../../doc-src/contracts/legado_md3_reading.md) | 阅读的宿主桥、导航、数据与现场边界 |
| E07 | [来源锁](../../../libraries/webtoapp/upstream.json) | revision、文件摘要 |
| E08 | [生成适配](../../../tools/webtoapp/integration.py) | adapt_source、prepare、Theme 提前委托、Manifest |
| E09 | [Gradle 物化](../../../tools/webtoapp/configure_build.py) | 固定兼容和任务提取 |
| E10 | [运行时适配](../../../libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppRuntime.kt) | 进程识别、Application 委托、旧签名迁移 |
| E11 | [Context](../../../libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppContext.kt) | 存储命名空间 |
| E12 | [设计接口](../../../libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppDesign.kt) | 当前仅三个 Chrome 槽位和默认 Local |
| E13 | [构建 IPC](../../../libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppBuildBridge.kt) | BuildClient、BuildService、快照/取消/终态 |
| E14 | [HTML 输入](../../../libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppHtmlInput.kt) | 完整文件清单、入口和符号链接检查 |
| E15 | [网络桥](../../../libraries/webtoapp/src/main/java/com/webtoapp/embedded/WebToAppProxyBridge.kt) | resolve_proxy、webview_proxy |
| E16 | [宿主 Chrome](../../../apps/android/src/main/java/com/kiyori/integration/webtoapp/KiyoriWebToAppChrome.kt) | 外观、actions、设置往返 |
| E17 | [工具启动器](../../../apps/android/src/main/java/com/kiyori/integration/webtoapp/WebToAppLauncher.kt) | 来源栈和外观快照 |
| E18 | [Windows 窗口](../../../apps/android/src/main/java/com/kiyori/integration/webtoapp/WindowsWebExportActivity.kt) | 无当前项目交接 |
| E19 | [MainActivity](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/MainActivity.kt) | 首次语言、onboarding、权限、主题 |
| E20 | [导航](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/navigation/AppNavigation.kt) | Routes、editorSave、构建/预览/设置路由 |
| E21 | [首页](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/HomeScreen.kt) | 创建类型、菜单、AppCardActionsMenu |
| E22 | [关于](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/AboutScreen.kt) | 功能开关、作者仓库加载、联系与许可 |
| E23 | [语言管理](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/i18n/LanguageManager.kt) | AppLanguage、selectedLanguageFlow、applyLanguage |
| E24 | [语言初始化](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/i18n/Strings.kt) | InitializeLanguage |
| E25 | [主题](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/theme/Theme.kt) | LocalShowDescriptions、动画与 RTL |
| E26 | [侧滑容器](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/design/WtaSwipeBack.kt) | 手势提交、移出、onBack |
| E27 | [页面包装器](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/design/WtaScaffold.kt) | WtaScreen、WtaTopBar、侧滑挂载 |
| E28 | [构建页](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/BuildApkScreen.kt) | 空项目、页面 scope、startBuild、构建中 onBack |
| E29 | [HTML 编辑页](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/CreateHtmlAppScreen.kt) | remember 草稿、导入和资源 |
| E30 | [打包器](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/apkbuilder/ApkBuilder.kt) | resolveOutputDir、构建锁、配置和导出 |
| E31 | [高级类型](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/host/AdvancedAppTypes.kt) | 高级开关实际影响 |
| E32 | [AI 设置](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/AiSettingsScreen.kt) | 独立模型/key owner |
| E33 | [文件页](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/FileManagerScreen.kt) | FileLibraryModel、保存/删除/安装 |
| E34 | [备份 UI](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/components/DataBackupDialog.kt) | 项目/签名备份密码与恢复 |
| E35 | [AAB 页面](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/ui/screens/PlayStoreScreen.kt) | AabExportCoordinator、PlayPolicyChecker |
| E36 | [阅读 UI 适配](../../../apps/android/src/main/java/com/kiyori/integration/reading/KiyoriReaderChrome.kt) | 共享底栏、抽屉和原生 sheet |
| E37 | [阅读设计接口](../../../libraries/reader/app/src/main/java/io/legado/app/embedded/ReaderDesign.kt) | 无状态宿主插槽 |
| E38 | [阅读文件窗口](../../../apps/android/src/main/java/com/kiyori/feature/reading/ReaderHostFilesActivity.kt) | 主进程会话、写入互斥和返回 |
| E39 | [生图 UI 适配](../../../apps/android/src/main/java/com/kiyori/integration/imagegeneration/KiyoriImageGenerationChrome.kt) | 搜索、抽屉、设置、弹层全面适配 |
| E40 | [外观快照](../../../apps/android/src/main/java/com/kiyori/integration/imagegeneration/KiyoriImageGenerationAppearance.kt) | 已解析外观交接 |
| E41 | [动效 token](../../../apps/android/src/main/java/com/kiyori/design/theme/KiyoriMotion.kt) | 统一时长、spring、减弱动效 |
| E42 | [共享抽屉](../../../apps/android/src/main/java/com/kiyori/ui/components/KiyoriModalBottomDrawer.kt) | Hidden 后卸载、Dialog/遮罩/inset |
| E43 | [开源清单](../../../apps/android/src/main/java/com/kiyori/feature/about/screens/OpenSourceLicenses.kt) | 已有 WebToApp 与相关组件条目 |
| E44 | [更多功能](../../../apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriMoreFeaturesSettingsPage.kt) | 权限、路径、网络、日志、许可与法律入口 |
| E45 | [导出入口](../../../apps/android/src/main/java/com/kiyori/feature/chat/components/ExportDialogs.kt) | exportAndroidApp、WorkspaceExportFile 与 Windows |
| E46 | [整包备份](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/data/backup/RawSnapshotBackupManager.kt) | 文件/数据库范围及恢复流程 |
| E47 | [实包审计](../../../tools/webtoapp/audit_apk.py) | 模板一致、类边界、Manifest 和旧代码退役 |
| E48 | [模块测试](../../../libraries/webtoapp/src/test/java/com/webtoapp/embedded/WebToAppExportTest.kt) | 真实打包与签名验证；同目录另有 Context/签名迁移测试 |

表中 upstream 文件是原始事实输入。当前编译源码经过 E08 适配，调查时应同时核对两者，
不能因为原始 AppNavigation 仍有 StartupUpdateCheck 就断言当前内置版仍执行更新检查。
同样，不能看到原始输出名固定就忽略当前已适配为唯一输出文件名。

## 21. 可直接附给 Gemini 的任务说明

以下说明可与整份报告一起发送。它描述设计和后续实施目标，不替代当前环境的操作授权。

```text
请基于这份报告，为 Kiyori 已内置的 WebToApp 工具独立设计最佳完整重构方案。
我希望它成为 Kiyori 全项目视觉、动画、导航和功能协同一致的工具，参考阅读和图片生成。

不要把报告中“应用构建”名称、四动作底栏或接口草案当成唯一正确答案。
请自行选择最合适的名称、信息架构、工作流和架构，并用真实用户任务、代码及验证说明取舍。
如果发现报告结论不准确，请指出证据并修正。

需要清理独立语言选择、独立产品向导、上游关于/宣传/作者联系/其他项目推荐等呈现；
开源来源与许可证归入现有“更多功能 → 开源协议”。关于中的高级功能、独立任务、
本地 MCP、说明显示等真实设置要先迁移或合理重设，不能一删了之。

完整重构工具 UI 和必要的状态/交接层，但继续利用现有上游项目、预览、打包和运行时能力。
不要从零再写打包器，不要丢失项目类型、签名、备份、APK/AAB、Windows 或 AI 工作区导出。
全局主题、语言、AI 配置、权限、文件、代理、导出和日志按职责复用 Kiyori；
独立生成应用必须继续脱离 Kiyori 运行，领域专属配置与运行时要保持真实边界。

请先核实当前仓库与适用规则，形成可审阅的最终设计：名称与定位、页面/状态/导航、
组件和动画映射、草稿与构建会话、主进程桥、能力保留表、数据与签名兼容、分阶段文件清单、
测试和设备验收矩阵。取得相应实施授权后再完整落实，并按每项真实证据汇报。

优先解决报告中的返回/侧滑、构建寿命、草稿恢复、语言初始化、失效说明开关、
Windows 交接及产物一致性。不要只画新页面或更换主题。
未知和未实测事项要明确标记；构建成功不代替设备、预览和生成应用安装升级验收。
不要无关升级依赖、批量替换协议标识、复制凭据、禁用检查或新增静默替代路径。

若你只能看到报告而没有源码/设备，请提供充分详细的设计和实施规格，并列出所需核实项；
不要声称已经读取、修改、运行或验证了你实际无法访问的内容。
```

## 22. 本报告的交付与维护边界

本报告交付后，后续重构以最终接受的设计、当前正式合同和真实实现为准。
不要把报告中的候选方案自动升级为已完成事实，也不要用它覆盖后续用户决策。
实施过程与证据继续由[专项索引](index.md)持有，不再建立平行进度源。

本轮仅新增报告、专项导航及派生目录；未改变产品代码、来源锁或运行时配置。
文档检查和仓库要求的 Debug 构建结果在专项中单独记录，不能视为本报告所述重构已经验证。

2026-12-11 报告交付时，文档检查为 629 份、0 个问题，Debug 构建及实际 WebToApp APK
边界审计通过；未运行本报告提出的 UI、任务恢复或设备矩阵。完整问题目录仍是后续重构输入。
