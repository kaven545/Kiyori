---
fork: https://github.com/Kiyori-CN/Kiyori
status: verification_pending
baseline: c036a03e
---

# 设置页信息架构与统一视觉

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [2026-12-24 智能体设置重构与界面定制拆分实施记录](#2026-12-24-智能体设置重构与界面定制拆分实施记录)
- [2026-12-21 工具箱、界面定制与数据管理](#2026-12-21-工具箱界面定制与数据管理)
- [2026-12-21 AI 助手任务分区](#2026-12-21-ai-助手任务分区)
- [2026-12-14 AI 助手设置与视觉交互修复](#2026-12-14-ai-助手设置与视觉交互修复)
- [2026-11-14 验证码弹窗交接与设置返回崩溃修复](#2026-11-14-验证码弹窗交接与设置返回崩溃修复)
- [2026-11-13 GitHub 验证码授权跨浏览器生命周期修复](#2026-11-13-github-验证码授权跨浏览器生命周期修复)
- [2026-10-21 GitHub 设备授权登录](#2026-10-21-github-设备授权登录)
- [2026-10-20 GitHub 账号登录深度完善](#2026-10-20-github-账号登录深度完善)
- [2026-10-10 第二轮 AI 与媒体设置深度整理](#2026-10-10-第二轮-ai-与媒体设置深度整理)
- [2026-10-10 全设置页密度、分组与输入法修复](#2026-10-10-全设置页密度分组与输入法修复)
- [2026-08-20 AI助手设置全面重构](#2026-08-20-ai助手设置全面重构)
- [2026-08-20 文件管理器与法律文档入口收口](#2026-08-20-文件管理器与法律文档入口收口)
- [2026-08-20 设置首页四组三项重排与子页面统一优化](#2026-08-20-设置首页四组三项重排与子页面统一优化)
- [历史基线（已由 2026-08-20 方案取代）](#历史基线已由-2026-08-20-方案取代)
- [信息归属](#信息归属)
- [视觉合同](#视觉合同)
- [串行实施](#串行实施)
- [验收边界](#验收边界)
- [本地验证证据](#本地验证证据)

</details>
<!-- doc-toc:end -->

## 2026-12-24 智能体设置重构与界面定制拆分实施记录

状态：`verification_pending`（起点 `main@b31a9d913`）。按最终定稿完成「设置 → AI 助手」向「设置 → 智能体」及「设置 → 界面定制」瘦身拆分的原生 Kotlin/Compose 重构（前期调研资料保留在 [01_agent_settings_redesign.md](01_agent_settings_redesign.md)）：

- **信息架构与视觉统一**：设置首页保留 4 组 3 项与固定 `54dp` 行高，仅将 AI 入口更名为「智能体」；「智能体」首页移除顶部当前对话模型卡片，改为搜索胶囊 + 4 组 21 行纯导航结构（`AI` 4 项 / `能力` 7 项 / `对话外观` 4 项 / `通用` 6 项），采用外置组标题与单组单色 `32dp` 圆形图标徽章（蓝 / 橙 / 紫 / 绿），二级页采用 `20dp` 无底色线性图标，并在统一静态搜索目录中支持深层字段锚点直达。
- **智能体管理与 Kiyori 专属编排**：统一界面术语为「智能体」，区分内置（Kiyori）与外部（Codex / Antigravity / DeepSeek Harness）而不改动底层 `EngineId`、账号隔离或默认新对话创建契约；Kiyori 详情页集中承接对话模型校验、模型与服务商、功能模型分配、上下文与历史媒体入口以及严格限定于 `32 / 64 / 128 / 256` 的每轮模型请求上限；取消进入智能体管理时对 DSH 的自动探测。
- **能力分组与安全/并发加固**：
  - 新增 `AgentPersonalizationScreen`（`globalUserName`/`globalUserAvatarUri`/`user.md`、可视化回答互斥串行写入、角色卡与虚拟形象）、`ScreenControlSettingsScreen`（主屏与小窗就绪检查、插件互斥串行开关、`UI_CONTROLLER` 视觉模型告警、虚拟屏/小窗/码率/指示器/无障碍/截图设置与局部重置、只读操作记录抽屉与 UI 调试器）、`SubagentSettingsScreen`、`MemorySettingsScreen`（空间隔离、自动记忆开关、显式保存检索/云端嵌入与 `ON_PAUSE` 密钥重遮罩）、`KiyoriTerminalSettingsHost`/`KiyoriTerminalSetupHost`（复用 `libraries/terminal` 公开组件且不修改子模块）与 `EnvironmentVariablesScreen`（`EnvironmentEditorCoordinator` 双存储顺序提交、部分失败保留草稿与仅重试未保存项、搜索不索引值、`ON_PAUSE`/切分类重遮罩）。
  - `PackageManagerScreen` 顶栏设置齿轮新增「环境变量 / 运行参数」菜单并承接 `toolPkgHookTimeoutSeconds`（1–60s）与 `visitWebWaitSeconds`（0–10s）抽屉；`ToolPermissionSettingsScreen` 切至全局 `ALLOW` 前增加高风险确认并承接 Root 执行模式与 `customSuCommand`。
- **对话外观拆分、主题双作用域与界面定制瘦身**：
  - `UserPreferencesManager.applyPortableThemeScheme` 新增 `applyGlobalThemeAndFont: Boolean = true` 参数，`ThemeSchemesTab` 应用方案前默认仅更新当前角色对话样式，开启附加选项后才同步写入 `THEME_MODE`、`USE_SYSTEM_THEME` 与 `FONT_SCALE`。
  - 退役 `ThemeSettingsScreen.kt` 与 `GlobalDisplaySettingsScreen.kt`，拆分为 `ChatStyleSettingsScreen`（含「所有对话」三态工具折叠）、`ChatBackgroundSettingsScreen`、`ChatChromeSettingsScreen`、`GlobalFontSettingsScreen`、`AgentInteractionSettingsScreen`、`AgentNotificationSettingsScreen`（回复通知主从联动与单次保活服务刷新重试）；`KiyoriAppearanceSettingsPage` 瘦身为全局主题、全局字体、应用语言、全局显示与动效及「对话外观」双向入口；`WebToAppAppearanceActivity` 同步迁至新全局外观页；`KiyoriVoiceWakeupSettingsPage` 页底补充指向工具箱 TTS/STT 的直达入口。
- **跨宿主返回与七语资源**：`KiyoriSettingsNavigationState` / `KiyoriShellState` 新增 `operitDetailReturnDepth` 与 `openShellRouteFromOperitDetail`，从智能体设置详情跳转系统权限、网络代理或全局设置搜索后返回可留在原详情会话；补齐 7 套语言 `strings_agent_settings.xml` 及 `kiyori_ai_settings_title` / `kiyori_engines_title` 同步翻译。
- **仍需真机现场验收（`verification_pending`）**：320dp 窄屏与 1.5x 大字号防溢出、TalkBack 读屏与焦点恢复、平板宽屏双栏、真实无障碍/悬浮窗/Shizuku/通知/电池权限、ExoPlayer 背景视频切换释放、真实终端 Ubuntu 安装返回及 DSH 本机服务手测。

## 2026-12-21 工具箱、界面定制与数据管理

基线 `84884e34ed74a869847e899a29e6ae24c88edaf5`，包含助手分支全部 11 个提交。
在 `codex/kiyori-settings-reimagined` 分批开发。设备、迁移及完整构建保持 verification_pending。

| 批次 | 旧入口与实际边界 | 方案及验收 |
| --- | --- | --- |
| T1 | 设置与工具箱齿轮 → MINI_APPS → 六组长列表、多个独立弹窗标志 | 将日常管理、工具服务、重置拆开。保留条件入口，列表和设置搜索使用同一目标，返回原会话 |
| T2 | ToolboxPage → 常用、分组、搜索、长按、颜色、工具详情 | 用稳定 ID 建可检索的显示管理。隐藏仅影响工作台，保留常用顺序和独立快捷入口。列表、胶囊与自适应网格共用动作 |
| T3 | GroupManager → 新建、改名、排序、删除、GroupEditor、MoveToolsDrawer、常用与抽屉编辑 | 只保留一个活跃编辑层，明确删除影响，切换分组或筛选后不可误操作不可见项 |
| T4 | SpeechServicesSettingsScreen → TtsSettingsScreen、SpeechToTextSettingsScreen；阅读与工作台也使用配置 | 配置写入、试听与识别分离。切换与过期草稿、权限、录音与资源释放分别验证 |
| T5 | ANIMA_MODELS、Nightmare 设置与模型库；阅读配置、书源；音乐设置及动态工具 | 进程交接按目标区分。处理旧系统限制，不恢复旧模型后端。保留安装、来源、书源编辑及各自账号和存储所有者 |
| A1 | AppearanceSettings → 语言、主题、全局显示、布局 | 首页以当前外观和任务为索引。语言区分系统与明确选择，避免重置无关状态 |
| A2 | ThemeSettingsScreen → 基础、字体与头像、聊天与气泡、背景、输入、界面、选择器与预览 | 拆分颜色、消息、字体、媒体和方案。静态会话样例不执行工具，文件选择取消不覆盖原值，离开时释放媒体 |
| A3 | LayoutAdjustment 与 GlobalDisplay → 边距、字距、行高、段距、折叠、通知 | 滑动只改草稿，成组提交，核对真实渲染与极端字号。外观方案不携带凭据与设备路径 |
| D1 | DataManagementSettings → ChatBackupSettingsScreen → 分项、数据库、完整快照、文件与自动备份 | 以任务切分创建和迁移。共享一次目录快照，区分不可读与空。复核保留策略及上次运行状态 |
| D2 | RoomDatabaseBackupManager、RoomDatabaseRestoreManager、RawSnapshotBackupManager | 核对临时副本、完整性、空间、版本、失败与回滚。保护源文件，仅在隔离目录测试，不以名称或时间判断任意用户文件可删除 |
| D3 | ChatHistorySettingsScreen → 角色与群组统计、批量选择、归属、记忆日期、工作区 | 对话检索、归属和空间分开，按稳定 ID 校验选择。保护子会话、项目引用和导入冲突 |
| R1–R9 | 共享链路与历史契约 | 依次复查架构、功能、视觉、交互、并发、性能、隐私、导航与本地化、回归。每项记录证据及未验收范围 |

Shell 持有设置来源、搜索和工具箱返回，Router 持有详情。工具的实际执行由原模块负责。
ToolboxPreferences 管理目录偏好，MinusOneQuickToolsPreferences 独立。语音两类配置独立保存。
主题、排版由原 UserPreferencesManager 写入。分项迁移按聊天、角色、记忆及模型配置各自格式处理，
与 Room 原始数据库和完整快照区分。账号凭据、临时缓存和不可迁移设备资源不能混入新方案。

交互上采用可扫描的操作行、明确的次要状态和渐进展开。长列表保留稳定身份，宽度与字号共同决定列数。
依据 [Android 自适应布局](https://developer.android.com/develop/adaptive-apps/guides/canonical-layouts)
和 [Compose 状态保存](https://developer.android.com/develop/ui/compose/state-saving)，仅恢复页面位置与必要选择。
参考 [周期任务](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest) 和
[备份排除规则](https://developer.android.com/identity/data/autobackup)，避免承诺准点执行，区分本地快照和可分享数据。

**续作边界与决策**

新分支 `codex/kiyori-settings-reimagined-next` 以 `abeb98bd57fe71ab4d9767983a900ccb4a322a85` 为起点。
包含上表 P0、T1、T4a。开始时 main 为 `9a8b6232`，无独有提交。按 T → A → D → R 集成，
同阶段按页面和共享依赖分批。每批对比远端父提交、文件和行数，快进并回读分支。工作区按基准 SHA 取文件，
Git blob 逐一校验。独立 JVM 与资源检查分开记，完整构建、真实服务、迁移和设备交互保持 verification_pending。

| 任务与递进入口 | 设计选择和验收依据 |
| --- | --- |
| 工具箱齿轮、设置、AI → 目录、常用、抽屉、分组和颜色 | 在工作台长按外增加集中管理，避免逐项查找。布局先试排再应用，展示偏好不改插件注册和快捷工具 |
| 语音 → 引擎、凭据、试听和导出、HTTP/VITS/正则；识别 → Sherpa、豆包、热词、结果整理 | 按任务显示参数，保留两套配置身份。切换或取消后晚到的任务不得更新新页面 |
| 图片 → Nightmare models/settings；阅读 → MainIntent 配置、书源；音乐 → MUSIC | 直接交接给运行时，避免设置页另建目录。搜索与页面使用同一启动逻辑，返回保留搜索词 |
| 主题 → 角色及群组绑定、气泡、字体头像、背景裁剪、输入、界面；排版 → 五项参数 | 快速切换外观独立于批量编辑。方案只承载可迁移样式。实用预览复用实际呈现，避免修改正式聊天 |
| 全局显示 → 对话、通知、扩展、自动化与截图；语言 → 系统或指定 | 按操作分类。语言选择记录用户偏好，与当前解析语言区分 |
| 备份 → 概览/审计/FAQ、模块、系统、文件；历史 → 角色群组、失联、归属、记忆、目录 | 参考 [Pixel 备份明细](https://support.google.com/pixelphone/answer/7179901)，分开呈现备份内容与执行状态。数据库快照不等于聊天导出。清理必须复核关联 |
| 跨模块 | 按 R1–R9 复查接口、用户路径、布局、操作效率、异步、数据规模、隐私、搜索与兼容。仅在合成环境验证危险路径 |

**实施记录**

- P0 核对 GitHub 分支及目录树，检查 Shell、设置会话、搜索、工具登记、独立进程、偏好与备份服务。发现模型搜索错投设置页、重组触发系统限制提示、语音保存串写、统计包含子会话等问题。
- T1 工具箱用同一枚举驱动管理行和搜索，独立面板进入 Shell 栈，动态工具按真实目录展开。模型路由进入 models，仅用户操作时提示系统限制。新增搜索目标测试，待 JVM 运行。
- T4a 按语音类别串行更新配置与兼容投影，写入时复核配置身份，避免旧服务字段残留。保留旧版键。已补跨入口测试，双存储不具备跨文件事务。
- T2a 保留工作台一键切换，设置页改为试排后应用。预览复用实际渲染且无启动动作。网格独立键，新增旧版偏好与大字体布局用例，待 Android 验证。
- T2b 新增 TOOLBOX_LIBRARY，搜索、分组移动、改色、按筛选批量显隐和恢复共用目录。排序保留停用槽位。ToolboxOrderTest JVM 4/4，Shell 与工作台 UI 用例待 Android。
- T4b 新建使用内存草稿，在保存时核对旧配置后再启用。先释放保存状态再执行切换，不把密钥写入可恢复页面状态。SpeechEditorStateTest JVM 3/3。
- T3a 共享排序与检索界面，独立提交成员关系。拖动与移除并发时不复活已移除项。ToolboxOrderTest JVM 5/5。
- T5a 核实 MainIntent 的配置标签和 Nightmare 的 initial_view。统一七个外部目标，直接在当前会话打开，避免从搜索绕回设置首页。添加检索目标回归用例，Activity 往返待设备。
- T4c 朗读改为四个任务面板，保留系统、VITS、HTTP 与清洗正则，监听后台并取消试听、释放导出资源。请求头遮挡，响应错误脱敏。Kotlin 语法和中英文资源检查通过。
- T3b 分组管理改为单一活动层，保留筛选与滚动。移动前显示选区，已有目标成员不重排，删除前核对不可用成员，提交时校验布局。ToolboxOrderTest JVM 6/6。
- T5b 书源按整次导入合计限制 24 MiB、64 个 URL、五层子清单，拒绝重复 URL。取消不再回写旧预览，变更筛选清空旧选择。SourceImportBudgetTest JVM 3/3。
- T3c 使用真实图标试色，工作台搜索与目录共用顺序。核对偏好错误的新资源类型、读屏提示与两套 117 个资源。

**中断后接续**

本轮从 `1db9585d8f7f9724a0f9155127cd4e7310883243` 创建 `codex/kiyori-settings-reimagined-continuation`。
起点领先 main 24 个提交、助手分支 13 个提交、工具箱首分支 10 个提交，三者均无独有提交。
沿用上表的页面树、五类工具面板和来源栈，按以下顺序集成并逐批校验远端差异。

| 批次 | 路径、数据与风险 | 选择与验收 |
| --- | --- | --- |
| T6 | 目录 → 筛选、显隐、更多操作；语音 → Sherpa 安装、测试与后处理 | 大批量误触提供撤销，避免每次弹窗；只回写动作实际改变的成员。取消后模型状态可重试 |
| A4 | 界面定制 → 全局样式、角色或群组、字体头像、气泡、背景、输入栏、信息、语言及排版 | 分区定位代替重复路由层。实时样例不持有真实对话。草稿一次应用，拒绝过期写入 |
| A5 | 界面定制 → 保存、预览、应用、复制、管理与文档交换 | 借鉴 [Obsidian 主题管理](https://help.obsidian.md/themes) 将浏览和应用分开。全局偏好内保存有界方案，导出只允许样式字段，导入不能指向设备文件 |
| D4 | 数据 → 本机备份状态、分项迁移、数据库与完整快照、本地文件、历史整理 | 使用任务回执区分执行结果和文件存在；创建、验证、恢复与保留各有条件。分项数据不等于数据库。无权限不能解释为空目录 |
| D5 | 历史 → 统计、失联记录、筛选、批处理、记忆、工作区 | 只按有效 ID 提交，核对真实关联和目录边界。危险操作使用隔离样本 |
| R | 页面树与搜索 → 来源、滚动、弹层、错误、测试及文案 | 沿用 R1–R9 顺序。参照 [Compose 语义](https://developer.android.com/develop/ui/compose/accessibility/semantics) 和 [系统文件选择](https://developer.android.com/training/data-storage/shared/documents-files)，状态、可读名称和用户授权范围均须与操作一致 |

每批使用固定提交的源码副本，按 Git blob 校验。分支通过 GitHub Git 数据接口以预期父提交快进，
对比文件、增删和远端头。测试只记录实际执行部分。JDK 21 与现有 Kotlin/JUnit 可独立验证纯逻辑，
完整工具链与 Android 设备验收仍为 verification_pending。

**本轮实施记录**

- T6 工具目录增加常用与 AI 抽屉的单项动作、按真实写入差集撤销显隐。独立 Kotlin/JUnit ToolboxOrderTest 7/7，中英文资源键与占位符一致。
- T4d 离线模型在派发前登记任务，取消后恢复可操作状态。按清单核对模型文件与使用租约，保留未知文件。独立 JVM 临时目录 3/3，双语 XML 已核对。
- A3a 五个原键按同一份排版快照读取，写入时复核基准值。独立 Kotlin/JUnit 边界、兼容和草稿 3/3。
- A2a 分区保留位置，宽屏用侧栏，重置收回基础页。角色写入排队并核对，添加无资源加载的方案预览。Kotlin PSI 与中英文 XML 检查通过。
- A3b 排版预设与可撤销草稿替代松手直写。和真实 Markdown 共用行距与段距，短屏回流，横屏分栏。Kotlin PSI 及 XML 检查通过。

**本地全量合入与最终收尾（2026-12-21，含 T/A/D/R 全批次深度重构与美学打磨）**

- **合入与拓扑**：无冲突合并 `origin/codex/kiyori-settings-reimagined-continuation`（涵盖 `reimagined`、`reimagined-next`、`reimagined-continuation` 线性链全量提交）至 `main`。
- **工具箱与语音美学打磨（T1–T6 深化）**：
  - `KiyoriToolboxSettingsPage` 新增工具箱总览 Hero 卡片（可见数、当前布局模式、常用/抽屉/分组徽章与双快捷操作按钮）；布局子页升级为带语义图标与简介的单选行、卡片化 `ToolboxLayoutPreview` 与底部「还原当前 + 应用布局」双操作栏。
  - `ToolboxLibrary` 全面卡片化（搜索/筛选/匹配计数头卡、带动画的撤销横幅、工具卡片内直接呈现「常用 / 抽屉」状态徽章与 `AssistantNoMatches` 空态）；`ToolboxGroupManager` 与 `ToolboxColorPicker` 统一卡片圆角、边框与选中态。
  - `SpeechProfileControls` 卡片化并接入 `AssistantInlineBanner` 呈现冲突与新建草稿提示；`TtsSettingsScreen` 升级为 `AssistantSections` 均衡四分区导航、圆角进度条试听卡与双操作底栏；`TtsEditorPanels` 改用 `KiyoriSettingsSliderRow`；`SpeechToTextSettingsScreen` 补齐 `ON_PAUSE` 敏感凭据自动遮罩并将后处理/热词文案全部中英文资源化。
- **界面定制收尾（A1 / A3 / A4 / A5）**：
  - **A1 语言与外观总览**：`LocaleUtils` 新增 `normalizePreferredLanguageCode` / `getPreferredLanguageCode`，修复「跟随系统」无法正确选中与 Android 13+ 切回跟随系统未清空应用级 Locale 覆写的问题；`LanguageSettingsScreen` 拆分「自动适配（跟随系统）」与「指定界面语言」并展示实时解析结果卡；`KiyoriAppearanceSettingsPage` 在全部 4 个入口行展示实时摘要与状态徽章。
  - **A3/A4 排版与全局显示**：`LayoutAdjustmentSettingsScreen` 升级 `KiyoriStateMessage` 错误恢复、`AssistantInlineBanner` 并发冲突提示、预览卡实时四指标胶囊与底部「载入已保存 + 保存排版」双按钮；`GlobalDisplaySettingsScreen` 重构为 `AssistantSections` 三任务分区（对话与输入 / 屏幕与通知 / 扩展与系统），清除全部硬编码中文。
  - **A5 主题方案库（Theme Schemes Studio）**：新增 `ThemeSchemeStore.kt`（`PortableThemeScheme`、`ThemeSchemeCatalog`，内置 4 套精选方案与最多 24 套有界自定义方案持久化，严格校验并拒绝本地路径/URI/凭据字段）与 `ThemeSchemesTab.kt`，正式接入 `ThemeSnapshotPreview` 实现「浏览预览 ≠ 立即应用」、保存当前样式、应用、复制、重命名、删除与便携 JSON 导出/导入，并同步更新设置搜索关键词。
- **数据备份与对话历史治理重构（D1–D5）**：
  - `KiyoriDataSettingsPage` 升级总览 Hero 卡片（含对话数、备份文件数、最近快照时间与不可读目录告警徽章）及「数据备份 + 对话治理」双操作按钮。
  - `BackupSettingsTabs` 与 `BackupCards` 接入 `AssistantSections` 均衡导航、新增「分项迁移 / Room 数据库 / 完整快照」三层作用域说明卡、明确区分不可读目录（权限受限横幅 + 刷新）与空目录（0 文件提示）、新增自动备份运行回执状态卡并清除全部硬编码中文。
  - 新增 `ChatHistoryGovernance.kt` 纯逻辑治理层并在 `ChatHistorySettingsScreen` 落地：隔离主会话与子智能体子会话（修复历史页统计与批量管理混入子会话的 P0 缺陷，同时保留全部工作区绑定扫描避免误删子会话工作区）、新增 4 态筛选胶囊（全部 / 未绑角色 / 角色已失联 / 含工作区）、实时校验稳定 ID 并提示被筛选隐藏的已选项（仅对当前可见已选项提交或一键清除隐藏项）、修复 `UnboundWorkspaceCard` 过期选中残留并接入 `KiyoriStateMessage` 空态。
- **验证边界**：定向单元测试（含新增 `ThemeSchemeStoreTest`、`ChatHistoryGovernanceTest`、`LocalePreferenceTest` 与既有设置/工具箱/语音/排版/阅读书源套件）、文档检查、正式准备检查与标准串行 Debug APK 构建全部验证；真机窄屏/大字、TalkBack、设备存储权限与真实语音/备份恢复流程保持 `verification_pending`。

## 2026-12-21 AI 助手任务分区

从 `9a8b6232` 开始，按用户任务重做 12 项设置、4 个直接子页及入口。沿用设置会话、返回栈、
折叠顶栏、主题和领域写入者。保留语言资源、无障碍名称和原协议。语音转写与合成仍归工具箱。
只保存界面定位状态，凭据、令牌和文档草稿不得进入新增的可恢复状态。

| 批次 | 页面与设计 | 重点验收 |
| --- | --- | --- |
| 1 | 模型与 API 按连接、生成、请求分区。MNN 目录按搜索词与大小排序 | 切换前提交、配置身份、取消测试、下载与删除 |
| 2 | 功能分配按任务定位。上下文按绑定模型与历史作用域区分 | 列表身份、重试、自动保存 |
| 3 | 角色与提示词按当前库查找。标签市场复用筛选约定 | 排序、导入、隐藏选择 |
| 4 | 人设生成与用户资料区分内容编辑和结果检查 | 草稿、预览、长度、返回 |
| 5 | 回复与表情按用途分段。自定义表情按资源查找 | 依赖开关、选择与删除 |
| 6 | 形象、语音唤醒分离预览和高级行为 | 录入生命周期、权限、导入 |
| 7 | 工具授权突出默认与例外。产物目录区分执行环境 | 可撤销例外、路径校验 |
| 8 | 用量聚焦模型明细。局域网服务区分访问与集成 | 计价与重置、令牌可见性 |
| 9 | 助手入口按任务检索，统一核对搜索和来源栈 | 全部入口可达、清空筛选、返回 |

两批追加复核覆盖模型编辑和请求配置。

1. 配置选择器与功能分配订阅配置摘要。验证重命名、同名配置、短密钥、退后台再回到编辑器。
2. 生成参数按启用数量分组，重置须确认。密钥池按状态筛选，每页最多 8 条。验证 21 条密钥逐条编辑、
   删除末页最后一条、重复导入、检测期间禁用编辑、切换服务商后拒绝写入旧凭据。

9 批及追加复核均已实现，并完成第二轮深度视觉与交互重构：

- **共享工作台组件升级（`AssistantWorkspace.kt`）**：`AssistantSections` 改为自适应测量布局（选项可容纳时自动等分撑满轨道、窄屏或大字溢出时平滑横向滚动并遵守 `KiyoriMotion` 减速动效与颜色过渡），`AssistantNoMatches` 统一复用 `KiyoriStateMessage`，新增 `AssistantStatusPill`、`AssistantScopeBanner` 与 `AssistantInlineBanner`。
- **AI 助手总览与模型/功能配置**：总览页顶部卡片对齐数据/账号页卡片规范，新增实时状态徽章、配置名展示、当前角色摘要与失败重试；模型配置页统一全卡圆角/边框与表面色、支持测试结果折叠关闭、重塑配置选择抽屉与新建/重命名提交态；API 密钥池重构动作排布并补齐弹窗明文显隐与空白字符校验；功能模型卡片增加按任务类型区分的语义图标徽标与横幅化警告/测连反馈。
- **个性、上下文、授权、用量与 HTTP 服务**：修复语音唤醒主开关脱离分组卡片的布局缺陷并显示声纹进度；自定义表情分组选择迁移至 `KiyoriModalBottomDrawer` 避免下拉框内嵌输入框焦点冲突；工具权限页改为语义三色单选胶囊、平滑展开动画与状态徽章；产物存储页将目录重置/校验/说明统一卡片化；用量页用轻量筛选胶囊区分时间窗/排序与一级页签层级；HTTP 服务补齐多处按钮图标间距、局域网逐地址复制、未保存标记及错误/回环横幅。
- **验证边界**：定向设置/布局/搜索/合同单测与标准 Debug APK 构建在本轮同步执行；真机小窗/大字、TalkBack、键盘与持久化重进保持 `verification_pending`。按批逆序撤销可回退，不需要数据迁移。

## 2026-12-14 AI 助手设置与视觉交互修复

状态：实现与本地定向验证完成，真实 Compose 交互、设备截图/无障碍与真实供应商保持 `verification_pending`。
基线 `main / 35120c4af`，保留既有未提交 AI 修复；保持包名、备份兼容格式与设置路由稳定，不操作设备或生产服务。

- **模型与 API 设置**：`ModelConfigSaveCoordinator` 清理离场后台失败并隔离旧注册 token，切换配置/滚动不再残留
  “僵尸异常”；ContextSummary 与 Advanced 限流设置接入防抖/离场 flush；LazyColumn 用稳定 key。服务商切换清空
  旧 API Key、暂停并清空旧 Key 池、重置 Google Search/Claude 1h/加密思维链等专有开关；外部重置同步本地状态。
  Locale 无关小数输出、逗号小数输入，修复西/葡/欧语系校验失败；参数模块修复 STRING→数值崩溃、NaN/上下界/
  OBJECT JSON 校验、重置不同步、逐键并发放大与服务缓存未刷新；移除误导的固定推荐温度。功能模型测连按需创建并
  `finally` 释放原生服务，报错保留并可关闭/重试、失败页可重试；连接测试切换配置/离场取消在途 job 与旧结果隔离，
  先 flush 新模型名再测；请求头不因回流丢弃空行；Key 池明文导出先确认；导入模型配置后刷新服务。
- **交互页面**：自定义表情 ViewModel 改用 `viewModel(factory)` 并持有 applicationContext，网格权重不再挤出
  进度条，删除按钮独立可点；TTS 清洗规则用多行草稿保留回车；STT 删除等保存完成再提示，移除重复 IME/导航栏
  inset；外部 HTTP 示例按 Token 可见性统一遮罩、网络回调刷新局域网 IP、Token trim、复制按钮补齐；唤醒词/问候语/
  分组名允许清空与本地草稿，正则合法性校验，声纹录制前申请 `RECORD_AUDIO`，Avatar 模型 key 明确，Snackbar 归宿主；
  Waifu 提示词防抖/返回落盘且关闭主开关后子项禁用；工具权限新增 ASK 显式例外组；用量统计支持显式 0 价、
  拒绝负价/非有限值、时间窗趋势/Top 对话与重置口径；全局显示保存提示、PNG 隐藏 JPEG 质量、通知子项禁用；
  MNN 重复 Completed/真实错误、TagMarket 类型本地化；人设卡生成页打开不再静默把群组改成角色卡、空卡片不查空 ID、
  接入四个导航回调。
- **搜索、视觉与资源**：AI 12 入口补齐中英文 keywords；GlobalDisplay 的虚拟屏/保活/Root su/ToolPkg Hook 超时
  按现有 Detail 目标可搜；ArtifactStorage 路由加入往返与 embedded top-bar 断言；界面定制/数据/账号标题与搜索路径
  资源化并补齐 7 套翻译；主题裁剪/描边/栏色使用语义色 token；状态式输入框补齐统一 colors/shape 契约，复杂
  Dialog 保留既有 Kiyori 形状与描边；ModelPrompts 自绘底部浮层改为宿主 Snackbar。
- **未做/边界**：模型配置导出尚未携带功能绑定映射（需备份格式兼容设计）；上游模型元数据仍只展示，未新增按模型
  持久化 schema；TokenUsage 跨进程显式 0 价受 `ApiPreferences` 旧 `0.0=未设置` 契约限制（本屏会话内已区分）；
  MNN/自定义表情/标签市场/人设生成尚未新增 Detail→Screen 路由，故未硬加入搜索目录；TTS 其余文案、其他设置目录的
  中文路径、GlobalDisplay 大搬迁、巨型页面拆分与 5 套设置原语合并仍属后续架构轮次。
- **验证**：定向 Android JVM、Rust 单测、文档检查与串行 Debug 构建证据见
  [联合审计专项](../unified_model_capability_and_resumable_execution/index.md#2026-12-14-ai-核心设置与多协议联合审计)。
  其中设置/搜索/统计/配置相关定向类已随 65 套 398 项回归通过；本轮为可 revert 提交，无数据库/schema 迁移；
  设备与真实供应商行为单独验收。

## 2026-11-14 验证码弹窗交接与设置返回崩溃修复

状态：实现、定向回归、标准 Debug 构建与实包审计通过，设备和真实 GitHub 授权保持 `verification_pending`。基线 `main@06f8ac3d5270df9e3599ba040232f75d1fb84edb`，保留前轮 GitHub 登录全部既有工作；不提交、不推送。

- 目标与范围：修复报告 `cad05826-7f41-4abe-b2a6-4e5b03db70d6` 的设置 Router 空会话返回崩溃，以及用户补充的默认浏览器被验证码弹窗遮挡、点阴影误取消授权；不调整 OAuth 协议、凭据格式、版本或浏览器运行时，不操作设备与真实账号。
- 根因：验证码弹窗打开浏览器后未主动 dismiss，Dialog 独立窗口仍覆盖同 Activity 的网页；外部点击和返回又显式取消了 owner 轮询。Shell 结束设置会话时未同步释放 Router 的设置根/子页，后续系统返回触发活动会话断言。
- 实现：打开网页成功后收起弹窗，失败保留验证码和错误；普通收起与明确取消分离，沿用唯一账号 owner。设置 Router 根补充会话 ID，Shell 提交时清除失效会话页面，AI 缓存排除临时设置页；来源保留的浏览器暂停会话及文件管理嵌套设置的父会话保持原栈，退出整个流程后释放。
- 阶段与验收：调用链和基线核对；局部修复与回归用例；定向 JVM/Compose 测试；文档检查；串行标准 Debug 构建并核验实际 APK。真机复测浏览器输入、弹窗阴影/返回、授权成功及取消、设置退出后连续 Back。
- 风险与回滚：授权等待仍受原有效期与进程寿命限制，明确取消仍停止请求；只移除失效设置路由，保留有效会话与其他路由。回退本轮局部差异即可恢复前轮行为，无数据迁移。
- 定向回归：正常 Gradle `:app:testDebugUnitTest --tests 'com.kiyori.app.KiyoriSettingsRouterLifecycleTest' --tests 'com.kiyori.app.ai.shell.KiyoriShellStateTest' --tests 'com.kiyori.feature.github.GitHubDeviceLoginDialogTest' --tests 'com.kiyori.integration.ai.github.*' --tests 'com.kiyori.app.shell.KiyoriFileManagerSettingsNavigationTest' --tests 'com.kiyori.app.shell.KiyoriSettingsNavigationStateTest' --tests 'com.kiyori.app.shell.KiyoriMiniAppSettingsNavigationTest' --tests 'com.kiyori.app.shell.KiyoriSettingsSearchNavigationTest' --no-daemon --console=plain`，12 套 `182/182`，零失败、错误、跳过；`BUILD SUCCESSFUL in 1m 57s`，日志 `work/settings-github-dialog-tests-20261114-verified.log`。其中新增 Router 生命周期 9 项、真实 Compose Dialog 交互 5 项，覆盖打开后底层可点击、浏览器启动失败、阴影点击、系统返回及明确取消；既有后台授权成功与取消用例继续通过。XML 位于 `build/android/app/test-results/testDebugUnitTest`。
- 验证过程：首轮阴影点击模拟只发送 `ACTION_OUTSIDE`，核对当前 Compose 制品字节码后改为完整 down/up；补充父会话边界时与编译重叠，第二轮载入早于最后源码修改 3 秒的实现而失败。未降低断言；冻结最终源码后的上述 182 项全部通过。文档检查 608 份零问题，formal readiness 与 `git diff --check` 通过。
- 标准构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL in 1m 48s`，331 任务（25 executed / 306 up-to-date），单 launcher、脚本代理及播放器打包检查通过。日志 `work/settings-github-dialog-build-20261114.log`。
- 实包核验：标准路径 `build/android/app/outputs/apk/debug/app-debug.apk` 原位更新，`684720448` 字节，SHA-256 `cd1956a4c2e0ad8f6732658d0608ebb656318265377480a7fd89f1d03a95214e`；`com.kiyori / 0.1.0 / 1`、native、arm64-v8a、minSdk 26 / targetSdk 36。既有可信证书锚点匹配、V2 签名、80 个 native 库的 ZIP/ELF 16 KB 对齐、C++ 闭合及两份辅助 APK 均通过；报告 `work/settings-github-dialog-apk-audit-20261114.json`。审计初次因进程 `JAVA_HOME` 指向 JDK 21 停止，改为单进程合同 `jdk-27+35` 后通过，未修改持久工具链配置。`app-debug.apk.sha256` 和 `build-info.json` 已按同一摘要更新。
- 最短下一步：在目标设备使用本轮 APK 复测默认 Kiyori 浏览器的验证码输入、阴影/返回仅收起、后台完成授权、明确取消与重入，以及退出设置后的连续系统返回；本轮未安装或操作设备、真实账号。

## 2026-11-13 GitHub 验证码授权跨浏览器生命周期修复

状态：实现与本地验证完成，标准 Debug APK 构建及实包审计通过；设备与真实 GitHub 授权保持 `verification_pending`。基线 `main@06f8ac3d5270df9e3599ba040232f75d1fb84edb`，原任务起点工作区干净，续接保留既有全部改动；本轮不提交、不推送。

- 目标：Kiyori 作为默认浏览器打开 GitHub 验证页后，设置弹窗退出不再中断设备授权；返回账号页可继续等待并自动显示成功结果。
- 范围与非目标：复用 `GitHubAuthPreferences` 持有进程内设备任务、状态与明确取消；不修改权限、加密 schema、浏览器返回协议或产品版本，不操作设备、真实账号、远端 OAuth App，不提交推送。
- 根因：`GitHubDeviceLoginDialog` 在 `LaunchedEffect` 内等待整条授权链路；`ACTION_VIEW` 经 `KiyoriApp` 切入浏览器后移除设置 UI，协程随之取消并清理登录代际。
- 方案：owner 内部的 `GitHubDeviceLoginSession` 串行管理启动/取消，弹窗只订阅脱敏状态；账号行可恢复同一验证码或取消等待。失败、取消、过期保留原账号，其他登录/退出先停止设备任务。
- 阶段与验收：确认调用链；实现 owner 与 UI 接线；验证 UI scope 销毁/重入、重复启动、在途取消、身份验证取消、失败重试、过期、旧清理与新代际；文档检查；串行标准 Debug 构建并核验实包；现场单列待验收。
- 风险与回滚：不持久化验证码或令牌候选；保留现有轮询截止时间及代际校验。回退本轮代码与文档即可恢复原行为，既有加密账号格式不变。
- 当前证据：文档检查 608 份零问题，formal readiness 与 `git diff --check` 通过。正常 Gradle 定向 JVM 为 6 套 `146/146`，零失败、错误、跳过：账号事务 18、认证 HTTP 15、设备协议 10、设备会话 8、OAuth 协调器 9、Shell 状态 86；`BUILD SUCCESSFUL in 6m 30s`，日志 `work/github-device-lifecycle-tests-20261113-final.log`，XML 位于 `build/android/app/test-results/testDebugUnitTest`。
- 历史构建阻塞：测试准备先因 Nightmare 输入缺失、后因 RealSR 下载 `Premature EOF` 停止。固定原始包、QuickJS 与 216 份 QAIRT 头文件已恢复并审计，RealSR `278113887` 字节及固定 SHA-256 已核验。首次标准 Debug 构建因 `ufbx`、`llama.cpp`、`MNN` 源码归档接收中断失败（`3m 19s`）；重试后 `ufbx` 恢复，后两者仍返回 `status_code: 56 / Failure when receiving data from the peer`（`3m 39s`）。后续续建又暴露固定 `kleidiai` 与 Neuron SDK 输入缺失；当时没有本轮可交付 APK。原日志与失败产物核对记录保留在忽略的 `work/`，不把历史旧包当作本轮修复包。
- 续接恢复（2026-11-14，Asia/Shanghai）：核实 MNN 缓存与固定摘要一致；从原 GitHub 归档的官方 `codeload.github.com` 地址恢复同一提交的 `llama.cpp` 与 `kleidiai`，通过 CMake 原有校验/解压步骤，并逐项核对 `3419 / 559` 份解压文件摘要。临时下载脚本的字节与时间均已还原，证据为 `work/github-device-native-cache-import-20261113.json`。从来源锁原 S3 地址恢复 Neuron SDK `66646832` 字节，整包 SHA-256 `f69434d45856964627c750e716b835988a1f07511b6196d7f070fdde26027994` 及四个锁定成员全部通过校验，日志 `work/github-device-neuron-ranges-20261113-balanced.log`。未修改跟踪构建配置、来源锁、依赖版本或持久代理配置，未排除构建任务。
- 标准构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL in 3m 44s`，331 个任务（29 executed / 302 up-to-date）。日志 `work/github-device-lifecycle-build-20261113-sdk-restored.log`；单 launcher、脚本代理及播放器打包验证均通过。
- 独立核心验证：使用本机缓存的合同 Kotlin `2.4.21`、协程 `1.11.0` 与 JUnit `4.13.2`，编译原样的账号事务、设备协议、设备会话源码及三套原样测试。DTO 声明从生产源码逐字提取；`36/36` 通过，含本轮 8 项会话用例。这些用例已包含在上述正常 Gradle 结果中，不重复累计；日志 `work/github-device-core-tests-20261113.log`。
- 实包核验（2026-11-14）：标准路径 `build/android/app/outputs/apk/debug/app-debug.apk` 已由本轮成功构建原位更新，`682374368` 字节，SHA-256 `191b684010fa91c77bc5c57ccd1c102fceb74720874db396af5738dafbe231f9`。身份为 `com.kiyori / 0.1.0 / 1`、minSdk 26 / targetSdk 36、native、arm64-v8a。签名锚点独立从 Gradle 实际配置的 keystore 公共证书读取，与 Kiyori 既有证书一致；单 signer/V2、80 个 native 库、16 KB ZIP/ELF 对齐、C++ 符号闭合及两份辅助 APK 审计通过。首次审计误用默认 Android Debug 密钥锚点而停止，核实既有 Debug 使用本机 Kiyori 签名配置后，以配置证书独立重验通过，未修改签名配置。
- 审计证据：`work/github-device-apk-audit-20261114.json`、`work/github-device-nightmare-apk-audit-20261114.json` 与 `work/github-device-dex-audit-20261113.json` 绑定同一 APK 摘要。50 份 DEX 的实际 `class_defs` 包含新增 `GitHubDeviceLoginSession`、`GitHubDeviceLoginState`、验证码弹窗与账号 owner，不以字符串引用充当实现，测试类未打包。Nightmare 固定制品、原版类、隔离组件与 JNI 闭合通过；标准输出目录的 `.sha256` 与 `build-info.json` 已同步，不复制第二份 APK。
- 最短下一步：使用已核验的本轮 APK 在目标设备执行以下真实授权验收；本轮未安装 APK、操作设备或真实账号。
- 现场完成条件：默认浏览器设为 Kiyori，复制验证码并打开授权页完成 GitHub 确认，返回账号页显示已连接；另验等待中重入、明确取消、验证码过期及外部浏览器往返。

## 2026-10-21 GitHub 设备授权登录

状态：实现与本地验证完成，Android 现场 `verification_pending`。基线 `main@7f9012863d8cfd396f81bd932d6a7235159d29e5`，起点工作区干净。
用户提供 Kiyori 自有 OAuth App 的公开 Client ID，延续登录完善与提交推送授权。

- 目标：默认构建具备 Device Flow；用户获取验证码、打开 GitHub 确认后由同一账号 owner 提交身份，无需 Client Secret 或自建 PAT。
- 范围：构建配置、协议请求/轮询、登录方法和验证码弹窗、行为测试、账号/构建合同与 CI；保留可选网页授权和 PAT，不操作设备、不修改远端 OAuth App、不发布附件。
- 阶段：协议与配置核实；复用原事务接入设备授权；取消/超时/并发及 HTTP 测试；标准 Debug 构建和实包审计；精确提交推送与远端核对。
- 事实：2026-10-21 向 GitHub 官方设备验证码端点请求成功，返回会话有效期 899 秒、间隔 5 秒、官方验证地址；未执行用户授权或取得账号令牌，不代表 Android 登录通过。
- 风险与约束：只按服务端间隔轮询，`slow_down` 至少递增 5 秒；到期、拒绝与网络错误停止；候选身份/权限验证成功后原子替换，退出或新登录使旧轮询失效。
- 验证：定向账号/认证/设备授权回归、构建配置行为测试与 CI 路由；文档/正式准备检查；串行标准 Debug 构建和实际 APK 核验，现场单列待验收。
- 回滚：本轮提交的 revert；不改加密存储 schema、现有账号类型或持久回调协议，回滚后已有账号继续由原 owner 持有。

2026-10-21 本地证据：定向 JVM 9 套 `74/74`，零失败/错误/跳过，其中设备事务 10 项、认证 HTTP 15 项，
覆盖 pending/slow_down、截止时间取消、拒绝/禁用/错误响应、候选身份失败、退出及新登录晚到结果。
构建配置 8 项、CI 路由 22 项、相关架构检查器 4 项通过；文档 584 份零问题，正式准备通过。
全仓架构仍为 45 项历史问题，逐项均在前次报告中，本轮无新增，不报告全仓架构通过。
Debug 生成配置已核对 Client ID 与用户输入一致、secret 为空。
标准 `:app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL in 3m 10s`，240 个任务。
实际 APK 为 `com.kiyori / 0.1.0 / 1 / arm64-v8a`，`587744516` bytes，SHA-256
`b05498839071768b25301e638e48f7e2d88e2bf72daebb18ed55dd0a14792036`。
签名、16 KB ZIP/ELF 对齐、71 个 native 库闭合及辅助 APK 审计通过；DEX 确认设备授权实现、验证码页面、应用 ID 和 device grant 协议。
报告为本机 `work/github-device-apk-audit-20261021.json`。审计首次因终端 Java 与合同不一致停止，
按 `toolchains.json` 显式选定 JDK `27+35` 后通过；不更改系统配置。
真实用户确认、AndroidKeyStore、浏览器往返与页面操作保持 `verification_pending`，未安装或操作设备。

## 2026-10-20 GitHub 账号登录深度完善

历史状态：部分完成。账号实现与定向回归完成；当时网页 OAuth 缺少自有 App 配置，尚未恢复。
真实授权、AndroidKeyStore 与页面现场保持 `verification_pending`。
基线 `main@39387d757ee119150c021bf5df67618396af167d`，起点工作区干净。
本轮授权实现、验证、提交及推送 `main`；不操作设备，不变更外部 OAuth App、不发布附件。

- 目标：参考同页哔哩哔哩与豆包账号，统一 GitHub 资料、重新验证、切换与本地移除；两种 OAuth 登录闭环。
- 阶段：核查设置/市场/回调调用链；实现设备加密存储迁移与原子登录；统一账号表面与错误恢复；行为测试、文档检查、串行 Debug 构建和实包核验；精确提交推送及远端 ref 核对。
- 影响：`GitHubAuthPreferences`、GitHub API/协调器/登录模态、我的账号与兼容详情入口；不创建第二凭据 owner。
- 发现：本机无完整 OAuth 配置。增加显式 classic PAT 验证登录，独立于 OAuth 配置；同样核对身份和所需 scope 后提交，不读取或导入浏览器 Cookie。
- 风险：旧凭据迁移、在途回调覆盖已退出账号、归一化 scope、网络错误与凭据错误混淆。验证成功后整体替换，退出和新登录使旧结果失效；失败保留原账号。
- 回滚：本轮提交的 revert；新加密记录不自动退回明文，回滚后需重新登录，不降低凭据安全边界。
- 验收：定向行为测试覆盖重放/过期/错 state、并发/取消/失败保存、切换及退出；标准 APK 身份/摘要/签名核验；真实授权、Keystore 与页面现场保留 `verification_pending`。

### OAuth 构建缺配置修复

用户反馈“此构建未配置 GitHub OAuth”后，确认前述 PAT 入口不能代替网页授权配置。
增量基线为本地提交 `edb0a386b5d930cb3764e4095a57d03e29ca31d8`，尚未推送；工作区干净。
本机无 OAuth App 配置，2026-10-20 查询仓库 Actions secrets 列表为空。

- 根因：Gradle 只读本机文件，缺键生成字符串 `null`；模板仍写旧 `operit` 回调、带引号占位值且漏列 secret。
- 实现：环境变量或本机文件成对注入，禁止混用来源；缺失生成空字符串，不完整/非法值脱敏报错；
  配置模板改为 Kiyori 回调和两项空值；增加 `verifyGitHubOAuthConfiguration` 交付前检查。
- CI：Android Build 使用 Kiyori 自有 secrets 并先验证配置，PR 保留无秘密构建；buildSrc 已在完整 Android 路由内。
- 验收：定向构建配置行为测试、真实 Gradle 缺配置拒绝、文档/正式准备检查、标准 Debug 构建与实包核验。
- 缺失输入：仍需开发者提供 Kiyori 自有 OAuth App 配置并注册 `kiyori://github-oauth-callback`，
  然后重建安装并完成真实授权。不得将配置读取修复或无配置构建成功写为网页登录已恢复。
- 回滚：本增量提交的 revert；私有配置不进入 Git，不修改远端 OAuth App 或仓库 secrets。

2026-10-20 增量证据：构建配置行为测试 `8/8`、现有 CI 路由测试 `22/22` 通过；实际 Gradle
无配置检查按预期失败，使用合成值的环境注入及生成 `BuildConfig` 核对通过。
文档检查 584 份、零问题，正式准备检查通过。标准 `:app:assembleDebug` 为
`BUILD SUCCESSFUL in 24m 22s`，240 个任务；实际 APK 为 `com.kiyori / 0.1.0 / 1`，
`587719508` bytes，SHA-256 `99ed3b902554958c88039a9f34bd26d449c7bebcaf11d085582b1e361168ebdd`。
实包签名、16 KB ZIP/ELF、运行库闭合及辅助 APK 审计通过，最终生成 OAuth 字段为空且不含探针值。
报告为本机 `work/github-oauth-config-apk-audit-20261020.json`；无 OAuth 配置，不作为可用网页登录包交付。
以上不证明自有 OAuth App、回调注册或真实网页登录可用。

### GitHub 实现与本地回归

参考来源为同一基线的 `KiyoriBilibiliAccountSection.kt`、`KiyoriDoubaoAccountSection.kt`：复用设置分组、
资料展开、操作互斥、错误保留和移除确认，OAuth 不导入浏览器 Cookie。设置与兼容详情页共用
`integration.ai.KiyoriGitHubAccountSection`，内部适配归 `integration.ai.github`，继续由
`GitHubAuthPreferences` 唯一持有凭据、状态和代际；不让 platform 依赖兼容层 DTO。

- 登录前验证候选身份与权限，成功后一次提交；失败、取消、存储失败保留原账号。401 与网络/限流失败分开呈现。
- 设备加密保存账号及外部 OAuth 会话；旧明文写入加密存储成功后才清除。空记录阻止重复迁移。
- state 原子消费、10 分钟有效期、PKCE S256、入口校验与代际保护；旧回调、刷新及关闭清理不能覆盖新账号。
- 提供资料、最近验证/登录时间、重新验证、切换/重新授权、本机移除与 GitHub 管理入口。
- 云备份、设备迁移、快照导出排除旧凭据及临时文件；恢复旧快照也跳过这些文件。
- 清理不再使用的 `GitHubAuthBus`，状态统一由原 owner 的 Flow 投影；更新实际已消失的继承依赖、
  回调/备份源码摘要、设置颜色消费者及新增备份测试的精确持久化字面量计数，不放宽检查规则。

2026-10-20 的本地验证：

- `:app:testDebugUnitTest` 定向 8 套 `59/59`，零失败、零错误、零跳过：账号事务 18、认证 HTTP 10、
  OAuth 协调器 9、启动意图 10、待处理请求 3、备份 4、市场发布操作 2、发布恢复 3。
- `ci.test.test_architecture_boundaries.ArchitectureBoundaryTest` 的主题所有权/依赖漂移、根主题及关键源码摘要
  5 项通过；正式开发准备检查通过；文档检查 584 份、零问题。
- 全仓架构检查仍有历史问题：45 项源码错误均可在起点 HEAD 导出源码快照中复现，涉及语音/工具箱/豆包依赖、
  旧继承依赖、根 Composable 摘要及语义主题快照；不能报告全仓架构通过。导出源码快照没有 Git 索引，
  不用于判断其额外的持久化字面量/索引错误。本轮新增的依赖和字面量问题已修正，最终定向字面量与源码摘要检查通过。
- 曾遇到成功回调未传参、JUnit 返回值/模拟异常配置错误，均已修复后重跑上述完整定向测试；首次完整构建遇到
  Git Schannel TLS 握手错误。构建进程改用已验证可连通的 OpenSSL 后端，证书校验保持开启，未修改全局 Git 配置。

### GitHub 构建与交付证据

- 第二次构建在 MNN 等原生编译完成后，仍因主应用解析 `sherpa-ncnn` 的临时 TLS EOF 失败；同端点重新读取成功后，
  第三次标准 `:app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL in 5m 49s`，
  240 项任务、23 executed / 217 up-to-date。启动器、脚本代理和播放器实包任务通过，未跳过 native 任务。
- 实际原生包为 `build/android/app/outputs/apk/debug/app-debug.apk`，603465069 bytes，SHA-256
  `1fc9a25e48660005786f494a2ea7898ce63e6d1823c23c001bd7a95808846fbc`。
- `audit_android.py` 在合同 JDK `27+35` 下按既有签名锚点核验通过：`com.kiyori / 0.1.0 / 1`、
  min 26、target 36、arm64-only、唯一原生 launcher、Debug V2 单 signer、ZIP/ELF 16 KB 对齐、
  C++ runtime 闭合及两个辅助 APK 身份/签名通过。终端继承的默认 Java 与合同不符时先明确失败，再选择合同 JDK 重验。
- 额外核对 DEX 包含本轮账号事务、加密存储、认证 HTTP 与共享账号 UI 四个实现类；没有沿用旧包冒充新构建。
- 本轮精确交付清单为 34 个路径，33 个现存文本文件及 1 个失效 AuthBus 删除；敏感模式、文件大小、UTF-8、
  JSON/XML、链接及差异审查通过。固定终端 gitlink `3563bb08d35667b39f7cb04231f91d87f3e97bb7` 未改。
  构建日志、APK 审计、基线源码快照和任务日记均保留在本机控制面，不纳入提交。

候选提交检查及新鲜克隆只验证形成后的候选提交，提交后核对；远端 `main` 以推送后的实际 ref 为准。

本机构建缺少完整 OAuth client 配置：网页授权入口明确禁用，classic PAT 登录是独立显式入口。
真实 PAT `/user`、浏览器返回/进程恢复、两步验证/通行密钥、加密迁移及窄屏/大字体/读屏现场继续
`verification_pending`；未安装 APK、未操作设备、未变更远端 OAuth App 或发布附件。

## 2026-10-10 第二轮 AI 与媒体设置深度整理

状态：`verification_pending`。实现与本地验证完成，真实 Android 现场待验收。
基线 `main@e0dc49819f1bffdd00ca149dbd7a0077ef71e0e5`，本轮起点父仓库与终端干净。
用户授权本轮实现、验证、提交和推送，不含设备操作；回滚使用本轮提交的 revert，不改写历史。

1. 恢复首页原 34dp 图标与上下 10dp 留白形成的 54dp 行高，以独立常量固定；以后不随详情页密度调整。
2. 修复角色/标签/群组切换栏 `fillMaxHeight` 撑满视口，正文明确占剩余空间，检查所有关联编辑与导入导出模态。
3. 深入整理 AI 模型/功能分配/角色提示词/偏好/上下文/权限/语音/用量，以及视频和音乐的全部设置与模态；
   分组按用途组织，紧凑但保留依赖与风险提示，复用原设置/PlayerSession/MusicWorkspace 所有者。
4. 复查前轮全入口清单中的其他页面，检查测量、滚动、选择语义、保存取消、错误、禁用和返回边界。
5. 定向回归、正式准备与文档检查，串行 Debug 构建和实际原生 APK 审计；精确提交并推送 main，核对远端 ref。

风险：首页固定高度按用户明确要求，不随大字体增高；详情表单继续自然增高。涉及键盘/窄屏/读屏的现场
保持 `verification_pending`，不以源码测试或构建替代用户症状复测。版本、数据格式、业务 owner 和依赖不变。

### 第二轮实现与覆盖

本轮继续以前轮的 28 个 Shell route、24 个原生详情意图及后续 AI 路由为清单，复核设置首页到更多功能的
入口、分组、来源返回与共享布局；重点展开 AI 与媒体子页面及关联模态。这里记录源码审查及实现范围，
不等同于每个屏幕已进行设备视觉验收。

| 页面族与关联表面 | 本轮结果与保留边界 |
| --- | --- |
| 首页十二入口、搜索与来源会话 | 恢复 34dp 图标、上下 10dp、15.5sp 单行标题；54dp 固定高度和回归合同，顺序与来源返回保持 |
| AI 模型/API、功能模型、上游选择、模型标签、MNN 下载 | 保留首帧 IME owner、模型字段保存协调器及可滚动选择抽屉；功能卡紧凑间距、连接测试首次点击锁定、取消时释放状态 |
| 角色/标签/群组及编辑、分配、导入导出、标签市场、角色生成 | 修复标签撑满正文；正文占剩余视口，标签有选择语义；保存/删除/重置错误保留弹窗，防重入；新建角色/群组后记录 ID，重试不重复创建；移除群组字段无效展开按钮，短视口保留保存区；分配、模型/记忆/工具选择和长导出内容保留独立滚动 |
| 用户偏好、分句模式与表情后续页 | 用户资料操作区可换行，加载或保存时禁输入与保存，取消传播；分句延迟滑块松手写入，写入串行且失败可见，压缩重复留白 |
| 上下文、工具授权、产物目录、HTTP 服务、Token 用量 | 上下文整行开关语义；HTTP 端口/凭据/服务操作互斥，失败保留草稿；保留授权模式、目录校验、统计重置确认、敏感字段显示与原 owner |
| 工具箱、语音转换、语音唤醒及配置/测试模态 | TTS/STT 仍归工具箱，唤醒归 AI；复核资料选择、增删确认、测试与长表单安全区，保留前轮修复及原语音 runtime |
| 视频根、四详情与播放面板 | 网络缓存独立组；详情按字幕文字/轨道、声音输出、弹幕显示/过滤、状态信息/控制栏/片头片尾分组；设置主题与播放面板容器分开，偏好共享；移除详情重复连播；根与详情独立滚动；滑块标题保留数值空间 |
| 音乐根、歌词详情、播放器抽屉 | 桌面歌词独立详情并拆三组，返回恢复根滚动；音质名称一致；歌词字号使用实际 sp；窄屏选择自动换行、整行开关语义与导入禁用一致；滑块草稿不随外部值重置 |
| 音乐音源、下载目录、歌词附加、历史清理、列表备份及所有确认 | 音源/备份启动前加动作锁，失败保留确认及错误；删除期间禁止关闭；歌词依赖先排列内嵌再罗马音，导入期间禁改资料；保留 SAF、容量/格式校验、预览/撤销及原工作区事务 |
| 账号、浏览器所有详情、下载器、文件管理/存储、广告规则、界面/主题、备份历史、权限/法律/引导 | 复核既有路由与共享 UI/模态边界，保留前轮完整实现；没有新增偏好 owner、协议、版本、权限绕路或无依据的布局重写 |

架构依赖审阅：视频设置已不再导入 `PlayerCompactTheme`，仅从 inherited dependency manifest 删除
该条已消失依赖；不放宽架构检查、计数或主题规范。权威合同同步到 `product_shell.md`、
`PLAYER_ARCHITECTURE.md` 与 `music_player.md`，根 README 未改。

### 第二轮验证与交付

首次定向 JVM 为 81 项、2 项失败，均为旧首页尺寸/视频分组预期；按照本轮用户约束更新精确预期，
保留全部能力清单与状态 owner 断言。最终定向 JVM 11 套 `82/82`，零失败、零错误、零跳过；
包含 6 项新增布局回归、27 项设置目录与能力合同、14 项音乐设置策略及原角色字段保存回归。

- `check_architecture_boundaries.py --repository . --require-main`：`PASS (phase=m03)`。
- `check_formal_readiness.py --repository . --require-main`：`PASS`。
- `check_documentation.py --repository . --write-catalogs --base e0dc49819`：570 份 Markdown，零问题；
  仅更新专项标记 TOC，两个 catalog 没有差异；`git diff --check` 通过。
- 标准 `:app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 2m 55s`，
  239 项任务，27 executed / 212 up-to-date。
- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，589555833 bytes，SHA-256
  `fec74ee4b89da58a90f71a266c8354c4b6cbd827912834f40ffc46bb3f3253a6`。
- `audit_android.py` 按既有证书锚点审计原生 APK：`com.kiyori / 0.1.0 / 1`、min 26、target 36、
  arm64-only、唯一 launcher、V2 单 signer、ZIP/全部 ELF 16 KB 对齐、C++ runtime 闭合及两个辅助 APK
  身份签名通过。审计报告为本地 `work/settings-round2-apk-audit.json`，未纳入提交。
- 精确本轮清单共 25 文件；UTF-8、冲突、敏感模式、大小和链接检查通过；终端固定 gitlink
  `3563bb08d35667b39f7cb04231f91d87f3e97bb7`，未修改；过程脚本、日志和任务日记不提交。

候选提交、仓库 hygiene、本地化、新鲜克隆和远端 ref 在实际交付时核对，结果保留于本轮交付记录。
未安装 APK 或操作设备，真实首次聚焦输入法、角色页正文、横竖屏、大字体、读屏及 SAF 返回继续
`verification_pending`。本轮未执行 Release、Lint 或设备操作；未改变发布状态、依赖和产品版本。

## 2026-10-10 全设置页密度、分组与输入法修复

状态：`verification_pending`。实现与本地验证完成，真实 Android 现场待验收。
本节取代旧记录中的 AI 助手语音入口及控件密度，历史验证证据保留原义。
本轮基线 `main@e8b96462a0e106960bddfc739975f0f2834c9ff4`，父仓与 `libraries/terminal`
工作区干净。用户授权范围包含本轮代码、文档、验证及最终提交推送；不包含设备安装或发布。

### 目标、边界与阶段

1. 将文本转语音、语音转文本移到“设置 → 工具箱”，保留原偏好与运行时所有者；
   搜索和来源返回同步迁移，语音唤醒继续属于 AI 助手。
2. 修复模型/API 等设置表单首次聚焦时的键盘空白，统一首帧窗口策略、inset 消费及标题滚动边界。
3. 从我的账号到更多功能审阅十二入口和可达表单，收紧冗余空间及文案，保持明确的风险、
   依赖、自动保存与破坏性确认；不修改业务协议、数据格式、版本、底栏或运行时所有者。
4. 定向设置/导航/模型字段回归，检查文档与源码边界，串行构建 Debug APK；
   审计精确文件清单和候选提交、新鲜克隆后正常推送 main，并核对远端 ref。

用户后续明确要求详细 Goal 与全部子页面、弹窗、抽屉覆盖。本轮继续使用同一专项和任务日记，
以 `KiyoriSettingsRoute` 全部 28 个 Shell route、`KiyoriSettingsDetail` 全部 24 个原生详情意图、
`AiScreens` 的 MNN/标签市场/角色生成/表情/GitHub 后续路由，以及各页面调用的模态组件作为清单来源。
入口、子页、模态边界分别检查；页面已使用统一组件时保留实现，不为改变数量强制改写。

阶段：入口/共享规范、全部可达表面源码审阅与关联缺陷修复、扩展回归和实际 APK 审计完成；
候选提交/远端结果另行核对。验收以当前源码与实际结果为准，不能由旧记录背书。

回滚点是本轮基线及后续交付提交；已推送后使用新修复或 revert 提交，不改写历史。
共享 UI 改动的主要风险为窄屏、大字体、键盘动画与来源 Back；缺少真实 Android 现场时保留
`verification_pending`，自动检查不能关闭该边界。

### 十二入口审阅矩阵

| 入口 | 本轮处理与保持的边界 |
| --- | --- |
| 我的账号 | 精简 GitHub 重复账号文案；哔哩账号保留加密凭据、失效状态和操作确认 |
| AI 助手 | 四组 12 项：模型与生成、个性化与交互、上下文与工具、服务与用量；唤醒归交互，产物归工具 |
| 工具箱 | 页面布局、语音转换、外观三组；颜色恢复文案与实际功能配色一致，分组与语音入口之间有分隔线 |
| 网页浏览器 | 共享行距与排版；保留脚本授权、网站数据、恢复、嗅探依赖及唯一 WebSession owner |
| 文件下载器 | 共享密度；系统/内置下载器依赖、SAF、线程预算、计费网络和确认策略保留 |
| 文件管理器 | 继承共享行距；路径、显示、隐藏、回收与高级入口继续使用原偏好及能力验证 |
| 视频播放器 | 共享密度；渲染生效时机、解码选择、保存位置继承和播放会话保留 |
| 音乐播放器 | 共享密度；音源、歌词、下载、历史和备份使用原 MusicWorkspace/PlayerSession |
| 广告拦截器 | 共享分组/动作密度；规则、订阅、白名单及编译状态保留 |
| 界面定制 | 缩减入口说明和外观选项内边距；语言列表保持尾部提示可见；数字输入使用 Locale.ROOT 小数点 |
| 数据备份 | 备份工作台间距收紧；所有删除/覆盖确认、备份格式及数据所有者保留 |
| 更多功能 | 合并系统与网络组，法律与引导独立；精简重复导语，保留授权、数据处理与责任说明 |

Shell 把已有详情回调从搜索专用名称改成通用设置详情回调，并接入工具箱语音入口；
`KiyoriApp` 传入设置展示状态确定窗口策略，PrimaryNavigation 引用共享底栏几何预留首页空间。
review 后同步 M-04 根、M-04B Shell 哈希与 PrimaryNavigation 导入清单。ARCH050 继续检查父字体继承、共用 Shape 与色板，
新增本轮设置域字号合同与反向测试，不放宽未知 theme owner。

视觉依据为现有 Kiyori Settings Surface、Material 控件及 Operit
`f323d6c50fa661837fad06d4618462861779b562` 的模型设置字段/分组组件；本轮刻意收紧密度，
不引入新的颜色、Shape、字体体系或设置存储。首帧 IME 与安全区实现参照
[Android inset 消费说明](https://developer.android.com/develop/ui/compose/system/insets-ui)。

### 已定位的缺陷与验收

- 原生设置表单多数继承 `adjustPan`，工作台又将包含 IME 的 safeDrawing 变为普通 padding；
  模型字段额外发出一次聚焦滚动。修复统一由 AppContent 持有首帧 resize 和 imePadding，
  工作台移除第二份键盘留白；程序性滚动不折叠标题。
- 模型只读字段原以 disabled 实现，无法选择/复制；保留真实 readOnly 语义和禁用语义。
- 语言页无约束 LazyColumn 可挤掉尾部提示；列表用剩余高度，语言选择采用 RadioButton 语义。
- 布局数值用地区 DecimalFormat 展示、toFloatOrNull 解析，逗号小数地区无法保存；
  展示和解析统一小数点。
- 全局显示重置会同时恢复 Root 执行偏好，原按钮没有确认；增加覆盖范围明确的确认，
  七种资源同步。显示开关支持整行切换并只有一份 Switch 语义。
- 设置主目的地底部改用真实 `KiyoriBottomBarGeometry.contentHeight` 预留软件栏空间；
  折叠列表和工作台消费导航栏/IME inset，来源覆盖首页不添加不存在的软件底栏。
- Shell 覆盖设置时保留的 AI 路由也使用 resize；搜索、网站密码、代理等 Shell 输入框不再继承 pan。
- 角色生成页八种字段原用首次读取的整张卡片 copy 回写，连续修改不同字段会覆盖先前值；
  `CharacterCardFieldSaveCoordinator` 按主线程输入事件顺序排队，串行加载真实 owner 最新卡片再写字段，
  只在 owner 读写时切到 IO，避免调度重排同一字段的输入；保留绑定元数据，失败向用户显示。
- 语音配置、网站密码、标签创建与角色生成的新建/删除，增加操作锁与取消异常传播，失败保留输入与明确反馈。
  角色/群组分配阻止执行期间遮罩、Back 和重新选择；备份单选/复选由一份父级语义负责。
- 主题重置明确说明会清除当前角色/群组专属主题，显示/主题/token 重置防止重复提交并显示失败；
  主题保存改为同协程等待绑定保存，避免独立 fire-and-forget。
- 价格、代理订阅、广告规则、文件路径/帮助、网站凭据、GitHub/标签弹窗可滚动；主题 tab 使用
  横排小图标与自然增高，文字按钮用 minimum height，标签描述不再固定两行像素高度。
- 密钥池编辑默认遮罩并使用密码键盘；表情分类归一化与校验一致，ASCII API 标识按 Locale.ROOT 转小写；
  开源链接启动受系统拒绝或没有处理器时显示错误，不崩溃。
- 最终定向 JVM：9 类 `62/62`，零失败、零错误、零跳过；覆盖目录/搜索/返回、首帧窗口策略、
  模型字段/选择面板与日志隐私，以及角色字段的不同字段保留、同字段排队顺序和失败锁释放。
- 完整架构 `PASS (phase=m03)`，设置 theme 反向测试 `19/19`、正式准备与文档检查通过；
  文档检查为 570 文件、0 问题。未降低 owner、字体/形状/颜色边界检查。
- 首次 Debug 构建因进程 PATH 未载入指定 CMake 4.4.4 报 `CXX1300`；确认已有本机工具版本后，
  仅在重跑进程补入 CMake/Ninja 路径，无安装、版本回退或构建规则变化。
- 交付预审为 77 个精确文件，私密配置、产物、work、软链接与终端子模块均未混入。
  候选提交/远端结果在交付时另行核对。
- 标准原生 Debug 构建 `BUILD SUCCESSFUL in 6m 15s`，239 个任务；唯一 launcher、
  Script Proxy 和播放器打包校验通过。实际 APK 通过与源码身份比对、可信 Debug 签名锚点、
  ARM64-only、ZIP/ELF 16 KB 对齐和辅助 APK 校验，设备标记为 false。
  本轮未启用 `kiyori.flutter.foundation`，此前恢复记录误用 hybrid 审计模式而失败，
  已按实际原生构建重新审计；没有修改或绕过模式检查。
- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，`589555833` bytes，SHA-256
  `60a143cd9be8b8ce5f3a9ea548e76ba47f05d3eee673e43252401e45d0e14759`；
  `com.kiyori / 0.1.0 / 1 / minSdk 26 / targetSdk 36`，70 个 ARM64 原生库；
  204 个 PT_LOAD 对齐为 `16384 × 202 / 65536 × 2`，零低于 16 KB。
- 现场待验收：首次/再次聚焦模型端点、密钥、语音地址等字段，键盘显示/收起与滚动、
  窄屏和大字体、浅深主题、工具箱/搜索/AI 来源返回。无设备安装授权，本轮不操作设备。

### 子页面与模态覆盖记录

下表是本轮源码审阅结论；共享字体、卡片、行距、导航安全区作用于所有使用这些组件的页面。
真实手机视觉、TalkBack、动画与 OEM 输入法仍属于现场验收。

| 入口/子域 | 已审阅子页面、弹窗和抽屉 | 处理/保留依据 |
| --- | --- | --- |
| 首页辅助 | 设置搜索、历史编辑/清除确认、扫码、主题快捷菜单 | 搜索保存锁/失败/返回保留；首页底栏预留、Shell resize；扫码继续原权限与相机生命周期 |
| 我的账号 | 账号根、GitHub 详情、登录方法/嵌入 WebView、哔哩扫码/Cookie/移除确认 | GitHub 详情与方法弹窗可滚动，外部登录准备中防误关；哔哩保留加密、遮罩、轮询取消与失败反馈 |
| 模型与 API | 配置创建/复制/重命名/删除、MNN 下载、Provider/协议选择、上游模型、模型名称排序、请求头、自定义参数、密钥池 | 去除重复 IME 滚动、只读可复制；抽屉依实际可用高度、动作自然增高、密钥遮罩；参数保留校验 |
| 功能模型分配 | 分配选择、模型能力、连接测试、全部重置确认 | 复用模型 owner，保留能力提示与重置确认；继承工作台安全区与字体 |
| 角色与提示词 | 角色/群组卡编辑、模型/记忆绑定、工具访问、标签创建/编辑/导入导出、默认恢复、全屏文本编辑 | 字段保持真实滚动；修改绑定只写原 owner；共享密度、模型动作自然增高 |
| 角色生成与标签市场 | 生成工作台/抽屉、新建/删除/清历史/上限提示、标签预设与创建 | 八字段串行保存防覆盖；创建/删除锁和错误；标签描述自然高度，空白名称禁用 |
| 偏好与回复 | 用户偏好、未保存/丢弃/重置、归档查看抽屉、回复表达 | 未保存确认和归档滚动保留；回复卡片间距收紧；角色专属 owner 保留 |
| 头像与语音唤醒 | 头像选取、个人唤醒录音配置/清除确认、服务模式选择 | 录音期间关闭限制/资源释放保留；共享安全区/字体；不改变麦克风授权 |
| 上下文/工具 | 上下文摘要、重置历史、工具权限级别/工具选择、产物路径/保存/探测/离开确认 | 工具移除触摸区域扩大、复选父级语义；路径 draft/保存锁/明确错误保留 |
| 用量与外部服务 | 用量趋势/定价编辑/单模型及全部重置、HTTP/Intent 接入、token 重置 | 价格编辑滚动、token 重置锁/错误；原服务启动、授权与统计口径保留 |
| 工具箱 | 常用排序抽屉、分组管理/命名/删除/排序、批量移动、颜色恢复 | 共用工具 owner；原保存锁、确认关闭、读屏移动操作保留；语音入口迁移 |
| 语音转换 | TTS/STT 引擎/模板/音色/语言、配置创建/重命名/删除、测试入口 | 自动保存/JSON 校验保留；配置操作失败可见、保存中禁编辑/关闭；原服务和数据不迁移 |
| 浏览器 | 首页定制、插件权限、字体大小、网站密码详情/编辑/删除、网站数据与恢复确认 | 密码操作锁与滚动；插件/网站 owner 与授权提示保留；设置行密度统一 |
| 下载 | 下载方式/线程/预算/位置/网络确认、默认恢复与目录选择 | 原依赖/SAF/网络责任提示保留；共用选择抽屉、卡片与行距 |
| 文件管理 | 左右列/Android/Linux 路径、显示/排序/刷新、隐藏清单、打开默认、回收帮助、清历史/恢复确认 | 路径/帮助滚动；持久清单/后端能力/确认锁保留；安全区统一 |
| 视频播放 | 渲染/解码/字体/手势/恢复等选择面板 | 保留播放会话、生效时机及依赖；共用单选语义与密度 |
| 音乐播放 | 音源/下载/歌词/桌面歌词/播放选择、历史清理、备份导入/导出 | 原 MusicWorkspace、PlayerSession/保存和导入锁保留；滑块密度与安全区统一 |
| 广告拦截 | 概览、URL/元素规则、白名单、订阅列表/编辑/删除确认 | 编辑滚动、列表密度收紧；编译、刷新和错误状态保留，规则不截断 |
| 界面定制 | 语言、主题五标签、颜色/字体/背景/头像选取、表情分类/删除/重置/预览、全局显示/Root、布局微调 | 主题 tab 自然增高、重置确认/错误、颜色与字体继承；分类校验和小数解析修复 |
| 数据备份 | 备份/导出/导入/管理、格式/记忆策略/会话选择、Room 恢复、安全/覆盖/删除、角色/群组分配、记忆重建日期/确认 | 卡片密度收紧；父级单选/复选，分配 busy；原恢复/覆盖锁与实际结果口径保留 |
| 更多功能 | 权限管理、网络代理概览/节点/订阅/规则/脚本/日志、协议/用户协议/隐私/开源、引导回看 | 代理订阅滚动，开源链接失败可见；权限/法律原文本与实际授权动作保留；引导原 Pager/弹窗隔离保留 |

外部浏览器插件工作台、系统字体/文件/授权选择器、系统权限与登录网页属于跳转目的地，
继续由各自 owner 提供实际功能；本轮核查进入/返回合同，不改写第三方页面或把未操作的系统现场标为通过。

## 2026-08-20 AI助手设置全面重构

状态：`LOCAL IMPLEMENTATION, AUTOMATED VALIDATION AND MAIN DELIVERY COMPLETE / DEVICE VERIFICATION PENDING`。
本增量只重构“设置首页 → AI助手”及其所有可达子页、弹层、字段和操作，不修改设置首页另外十一项
的入口矩阵。Kiyori 尚未公开发行，旧 Operit 设置 UI 可以彻底清理；兼容标识、持久化格式、
业务 repository/preferences/service 和现有 `Screen` route 必须保留唯一。

### 当前页面矩阵

| 新根分组 | 根入口 | 当前页面/子页 | 唯一 owner | 本轮 UI 与逻辑重点 |
| --- | --- | --- | --- | --- |
| 模型与生成 | 模型与 API | `ModelConfigScreen`、`MnnModelDownloadScreen`、Provider/模型/请求头/参数/上下文面板 | `ModelConfigManager`、`ModelConfigSaveCoordinator` | 配置选择、创建/重命名/删除、敏感字段、连接测试、折叠参数与错误反馈 |
| 模型与生成 | 功能模型分配 | `FunctionalConfigScreen` | `FunctionalConfigManager` | 按功能分配、模型能力提示、连接测试、批量重置确认 |
| 模型与生成 | 角色卡和提示词 | `ModelPromptsSettingsScreen`、`TagMarketScreen`、角色/群组/标签编辑弹窗 | `CharacterCardManager`、`CharacterGroupCardManager`、`PromptTagManager`、`ActivePromptManager` | 三标签工作台、排序、导入导出、市场、角色生成入口、确认与反馈 |
| 个性化与交互 | 用户资料 | `UserPreferencesSettingsScreen`、旧档案底部面板 | `UserProfileDocumentRepository` | 编辑/预览、字符限制、保存、未保存 Back、重置与旧档案 |
| 个性化与交互 | 虚拟形象 | `KiyoriAvatarSettingsPage`、Avatar 导入、动作/情绪映射弹窗 | `AssistantConfigViewModel`、`AvatarRepository` | 预览、导入、模型类型、动作映射、字段和弹窗一致性 |
| 个性化与交互 | 回复与表情 | `WaifuModeSettingsScreen`、`CustomEmojiManagementScreen` | `WaifuPreferences`、自定义表情 repository | 去除用户可见旧 Waifu 标题，按回复节奏/文本/表情/自拍分类，统一自动保存反馈 |
| 语音 | 文本转语音 | `SpeechServicesSettingsScreen(TEXT_TO_SPEECH)` | `SpeechServicesPreferences` 与 TTS runtime | 引擎、音色、速率、清洗、HTTP/WebSocket 配置、测试与选择面板 |
| 语音 | 语音转文本 | `SpeechServicesSettingsScreen(SPEECH_TO_TEXT)` | `SpeechServicesPreferences` 与 STT runtime | 本地/远程引擎、端点、鉴权、模型、测试和依赖禁用态 |
| 语音 | 语音唤醒 | `KiyoriVoiceWakeupSettingsPage`、个人模板、自动附加弹窗 | `WakeWordPreferences`、`PersonalWakeEnrollment` | 权限、监听、模式、唤醒词、模板录入、问候、新对话和附件规则 |
| 上下文与工具 | 上下文与总结 | `ContextSummarySettingsScreen` | 当前聊天绑定的 `ModelConfigManager` 配置与历史保留 preferences | 绑定配置说明、自动保存、数值校验、自定义规则和历史媒体保留 |
| 上下文与工具 | AI 工具授权 | `ToolPermissionSettingsScreen`、工具选择弹窗 | `ToolPermissionSystem`、`AIToolHandler` | 全局默认、允许/禁止例外、搜索、空状态、工具说明和移除语义 |
| 服务与用量 | AI 用量与费用 | `TokenUsageStatisticsScreen`、定价/重置弹窗 | `ApiPreferences`、`ChatHistoryManager` | 总览优先、模型明细、计费模式、汇率、定价、单项/全部重置 |
| 服务与用量 | 局域网与自动化 | `ExternalHttpChatSettingsScreen` | `ExternalHttpApiPreferences`、`AIForegroundService` | 服务状态、端口、令牌遮蔽/复制/重置、Web/API 地址、示例和风险提示 |

“人设卡生成”作为 `PersonaCardGenerationScreen` 继续存在，但不再是根页重复入口；它由
“角色卡和提示词”的主操作进入，并继续使用 `PersonaCardChatHistoryManager` 和现有模型调用链。

### 新根页排序与文案

从上到下固定为：

1. `模型与生成`：`模型与 API / 功能模型分配 / 角色卡和提示词`
2. `个性化与交互`：`用户资料 / 虚拟形象 / 回复与表情`
3. `语音`：`文本转语音 / 语音转文本 / 语音唤醒`
4. `上下文与工具`：`上下文与总结 / AI 工具授权`
5. `服务与用量`：`AI 用量与费用 / 局域网与自动化`

排序原则是首次可用性和决策依赖优先：先配置可用模型，再分配功能模型与角色提示；随后处理个人
表达和语音；最后放置高级上下文、工具安全、统计和外部集成。根页不再使用硬编码中文，七份当前
语言资源使用同一 string key 集合。

### 双层 Settings Surface

普通列表型设置继续使用 `KiyoriCollapsingSettingsPage`。长表单、编辑器、统计和多标签页面使用
新的 Kiyori 紧凑设置工作台：

- 顶栏自身消费状态栏安全区，背景不透明，Back 使用
  `LocalKiyoriEmbeddedSettingsNavigation` / 页面真实未保存状态；
- 页面背景、卡片、字段、分隔线、开关、按钮、Snackbar、弹窗和底部面板全部位于
  `KiyoriSettingsTheme`；
- 顶栏高度、水平边距、`16dp` 卡片圆角、无阴影层级、`14dp` 字段圆角和底部安全区统一；
- 编辑器、对话、图表和多标签工作台可以保留自己的内部滚动与状态，不强行嵌套到第二个
  `LazyColumn`；
- `OperitScreens` 对这些页面设置 `usesEmbeddedSettingsTopBar = true`，删除外层 Operit
  设置 TopAppBar 的视觉所有权，但不改变 route ID、route stack 或保活语义。

### 控件、弹层与反馈

- 导航行、开关行和单选项分别使用共享设置行、Material Switch 与统一底部选择面板。
- 表单字段必须显示真实单位、范围、错误和生效时机；自动保存项不再同时显示“保存”按钮。
- 默认动作使用 Filled/Tonal，次操作使用 Outlined/Text；破坏性动作只使用错误色并经过确认。
- API Key 与 Bearer Token 默认遮蔽；“显示”“复制”“保存”“连接测试”“重启服务”是独立动作。
- 成功、失败和异步状态统一进入 Snackbar 或页面内状态块；不再新增 Toast/临时底部卡片混用。
- 对话框标题说明当前对象，确认按钮使用明确动词；删除/重置后关闭弹层并更新唯一 owner 的投影。
- 工具搜索、无 Token 记录、无角色、无标签、无网络地址等情况必须有明确空状态与下一动作。

### 已确认的功能修复

1. 功能模型“重置全部”增加确认，避免一次误触改写所有功能映射。
2. Token 统计读取聊天数量失败时记录日志并显示非阻塞错误，不再静默吞掉异常。
3. 外部接口令牌默认遮蔽；重置令牌前确认会使既有客户端失效。
4. 工具选择搜索无结果时显示明确空状态；工具列表使用稳定排序。
5. 用户资料、角色编辑器和其他有草稿的页面只在真实未保存时拦截 Back；退出动画中的旧页面不能
   抢占下一次 Back。
6. 角色生成的引导文案迁入资源，不再按进程 Locale 手写中英分支。
7. 上下文页“重置所有设置”改为与真实操作一致的“恢复历史媒体默认值”，不会改写上下文窗口、
   总结开关或自定义规则。
8. 本地模型列表的初始加载、刷新与重试共用一个刷新入口；删除结果进入可见反馈。
9. 自定义表情内置分类不可删除；分类、表情和默认集合的破坏性动作继续使用确认对话框。
10. 语音 API Key 默认遮蔽；个人唤醒录音异常会记录日志、显示错误并释放录音状态；清除模板和
    删除自动附件必须确认，自动新对话分组在对应开关关闭时不可编辑。
11. Avatar 预览改用零阴影 Settings 卡片；预览加载失败同时写日志和页面反馈；删除模型和自定义
    情绪均在确认后执行。
12. 语音自动附件按类型稳定排序，网格高度覆盖窄屏多行内容；系统 TTS 语言筛选不再混入其他语言
    音色，音色读取失败显示稳定错误文案。
13. 模型自定义请求头的持久化 JSON 损坏时保留原始配置，进入显式不可编辑状态并停止注册保存与
    自动保存；页面显示稳定错误说明，不再把解析失败伪装为空请求头。

### 里程碑与验证

1. [DONE] 根页本地化、五组十三项、共享紧凑工作台、路由标题与静态测试。
2. [DONE] 用户资料、工具授权、用量统计、局域网与自动化。
3. [DONE] 模型/API、功能模型、上下文、MNN。
4. [DONE] 角色卡和提示词、角色生成、回复与表情、自定义表情、标签模板。
5. [DONE] 虚拟形象、语音唤醒、TTS、STT 的最小弹层复核。
6. [DONE] `CONTEXT.md`、资源、测试和反向零引用检查。
7. [DONE] 定向 JVM/Kotlin、architecture、formal readiness、Markdown/XML/localization、
   `git diff --check` 与串行 Debug APK。
8. [DONE] 精确审计、提交、推送和 local/tracking/remote `0/0` 对账。
9. [PENDING DEVICE] 目标设备逐页验证；本任务不安装或操作设备。

第一实现回滚点为本任务基线 `main@5a63f2b59074dbc711c715e3f7a294827c035bb9`。后续每个里程碑
以可编译、可测试的当前树作为新回滚点，不保留隐藏旧页面、并行状态或运行时回退逻辑。

### 当前自动化验证证据

- architecture boundary `PASS (phase=m03)`；ARCH040 M-05A1 的 Settings theme consumer snapshot
  已同步本轮实际新增消费者，未扩大设计 owner 或 import root。
- CI Python `220/220`、formal readiness `PASS`、ToolPkg sync `7/7`；七份语言资源 XML 可解析，
  本轮新增 83 个资源键均在七种语言中各出现一次。
- 定向 `KiyoriSettingsPagesTest` `18/18` 与 `compileDebugKotlin` 同一命令在 `1m 13s` 内成功；AI 设置变更
  Kotlin 文件无 `Toast` / `CustomScaffold`，根级 `OPEN_PERSONA_GENERATION` 无引用。
- Debug 构建 `BUILD SUCCESSFUL in 2m 45s`，`232` 个任务中 `22` 个 executed、`210` 个
  up-to-date；APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，`472726918` bytes；
  构建主机记录的产物时间为 `2026-08-21 07:05:48 +08:00`，仅用于产物识别，不用于判定当前
  会话日期；SHA-256 为
  `E8908268C207EF71FF397947DB2C7C8DF9D2531B55E1EF6FE90B70681E4F27FA`。
- APK 身份 `com.kiyori / 0.1.0 (45) / min 26 / target 34 / compile 37`，唯一 launcher、
  Android Debug V2 单 signer、`zipalign -c -P 16 -v 4`、`5504` 个无重复 ZIP entry、`44`
  个 DEX、arm64-only、`51` 个无重复 native basename、关键 runtime、`libsudo.so` 缺失均通过。
  独立 native 审计为 `52` 个 ELF64/AArch64、`153` 个 `PT_LOAD`，分布
  `0x4000 × 151 / 0x10000 × 2`。
- 实现提交 `9da03846749305cadeb6860ee6f8043a5d57a2d2` 已正常推送到 `origin/main`；推送后
  local、tracking 与远端 `refs/heads/main` 三者一致，分歧为 `0/0`。

## 2026-08-20 文件管理器与法律文档入口收口

状态：`LOCAL DELIVERY VALIDATED / DEVICE REVERIFY PENDING`。
本增量取代下方“文件管理器为空动作”和“更多功能只有权限”的较早基线，其余四组三项设置矩阵、
Settings Surface、来源会话与唯一状态 owner 合同继续有效。

### 入口与 owner

- 设置首页“文件管理器”和文件管理首页“手机存储”都打开
  `KiyoriShellChild.FILE_MANAGER`，直接复用现有 `FileManagerScreen`、
  `FileManagerViewModel` 与 AITool 文件操作链，不创建文件设置镜像页。
- Settings 来源打开文件管理器时，`KiyoriSettingsNavigationState` 继续保存在同一个
  `KiyoriShellState`；child 前景期间不组合 Settings surface，关闭后恢复原 route、来源与 Back 链。
- `FileManagerScreen` 自身绘制全尺寸不透明页面背景，内容统一消费
  `WindowInsets.safeDrawing`；Shell child 仍保持 edge-to-edge 背景，但工具栏和文件内容不会进入
  状态栏、显示 cutout 或导航栏区域。
- “更多功能”固定按“权限 / 网络代理 / 开源协议 / 用户协议 / 隐私政策”展示；五个入口分别进入
  `PERMISSIONS / NETWORK_PROXY / OPEN_SOURCE_LICENSES / USER_AGREEMENT / PRIVACY_POLICY`，首次启动
  同意状态继续由 `AgreementPreferences` 单独持有。开源协议按类别展示用途、许可证、许可证正文入口
  和项目地址，清单版本独立于用户协议版本；FFmpegKit 固定 source lock 与页面条目由 JVM 测试逐项对账，
  两份 Settings 法律正文共享折叠标题与正文分组卡。
- `KiyoriLegalDocumentsScreen` 自身拥有全尺寸不透明背景与 `safeDrawing` 内容边界，概览页和
  两份正文共享同一安全区；Settings Home 不再从法律文档页面的透明区域透出。
- `toolbox.file_manager` 与 `toolbox.agreement` 不再属于可见 `NavigationSurface.TOOLBOX`；
  动态 ToolPkg 工具条目继续由唯一导航注册表投影。
- Settings-owned Operit route 使用直接替换时，`AppContent` 将该无 crossfade 策略保持到下一次
  真实 route 变化，并绕过 alpha tween：当前目标屏幕直接绘制为 `1f`，所有保活非当前屏幕直接
  绘制为 `0f`；AI Home 的对话与内部抽屉状态继续保活，但不能成为权限页首帧。

### 验收

1. [DONE] 核对未发布边界、现有协议/文件 owner、Settings session、Shell child 与 Toolbox 注册表。
2. [DONE] 清理两个 Toolbox host entry，接入 `AGREEMENT` route 和共享 `FILE_MANAGER` child。
3. [DONE] 修正 Settings overlay 与 child 同层遮挡、Back 抢占和文件管理顶栏重复返回动作。
4. [DONE] 根据设备截图修正第二层根因：法律文档/File Manager 根页面安全区与不透明背景，
   以及 `AppContent` 无 crossfade 时保活非当前屏幕错误变为不透明的问题。
5. [DONE] 增加设置矩阵、页面根源码合同、缓存屏幕透明度、Toolbox 零引用、route round-trip、
   save/restore 和来源恢复回归。
6. [DONE] 同步正式架构/TODO，复跑 architecture、formal readiness、Markdown parser 与差异检查。
7. [DONE] 串行构建并核验新的最终 Debug APK。
8. [DONE] 审计 32 文件候选树、敏感内容、构建产物、子模块与远端分歧；最终 commit/push
   结果以收尾 Git 和远端 ref 证据为准。
9. [PENDING DEVICE] 目标设备使用新 APK 验证法律文档逐级 Back、文件管理器页面返回/目录上移、
   Settings 来源恢复、权限页首帧和真实文件操作。

### 首轮本地验证证据（已被设备回归取代）

- `CharacterSelectorVisualContractTest` `4/4`、`KiyoriSettingsPagesTest` `14/14`、
  `KiyoriShellStateTest` `74/74`、`KiyoriDesignThemeTest` `13/13`，合计 `105/105`，
  零失败、零错误、零跳过。
- architecture `PASS (phase=m03)`、architecture 单元测试 `109/109`、
  `check_formal_readiness.py --require-main`、315 份工作树 Markdown 本地链接和
  `git diff --check` 通过。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 在 `1m 48s` 内通过，
  `232` 个任务中 `22 executed / 210 up-to-date`；`verifySingleDebugLauncher` 与
  `verifyDebugPlayerRuntimePackaging` 通过。
- `apps/android/build/outputs/apk/debug/app-debug.apk` 写入于
  `2026-08-21 01:20:27 +08:00`，大小 `472649202` bytes，SHA-256
  `CCBBE04F74981189BF47BFEEBA158E4411BC983972D1E072BC088487D604E237`；
  `com.kiyori / 45 / 0.1.0 / 26 / 34 / 37`，唯一 launcher、仅 `arm64-v8a`、
  Android Debug V2 单 signer 与 `zipalign -c -P 16 -v 4` 通过。
- 未安装 APK、未操作设备；本增量终态保持 `verification_pending`。

### 2026-08-20 设备回归修订后的最终本地证据

- 设备截图证明原协议页同时暴露 Settings Home，且顶栏进入状态栏；权限页首帧同时暴露保活的
  AI 对话历史抽屉。原自动测试只证明 route/presentation 状态互斥，没有覆盖页面根绘制与缓存
  屏幕实际透明度。
- 修订后定向 JVM 已通过：`KiyoriSettingsTransitionPolicyTest` `8/8`、
  `KiyoriSettingsPagesTest` `15/15`、`KiyoriShellStateTest` `74/74`、
  `CharacterSelectorVisualContractTest` `4/4`、`KiyoriDesignThemeTest` `13/13`，
  合计 `114/114`，零失败、零错误、零跳过。
- architecture 单元测试 `109/109`、architecture boundary `PASS (phase=m03)`、formal
  readiness、Markdown parser `7/7` 与 `git diff --check` 已通过。
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为
  `BUILD SUCCESSFUL in 47s`，`232` 个任务中 `22 executed / 210 up-to-date`；
  `verifySingleDebugLauncher` 与 `verifyDebugPlayerRuntimePackaging` 通过。
- 最终 `apps/android/build/outputs/apk/debug/app-debug.apk` 写入于
  `2026-08-21 02:11:54 +08:00`，大小 `472649202` bytes，SHA-256
  `3CDD831C5471E9755D67D759EDAE6D3FBA431CF5A4696C1DDCC2E772FC6C34D4`；
  `com.kiyori / 45 / 0.1.0 / 26 / 34 / 37`，唯一 Launcher、仅 `arm64-v8a`、
  `51` 个 `.so`、`5504` 个无重复 ZIP entry、Android Debug V2 单 signer 和
  `zipalign -c -P 16 -v 4` 均通过。
- 32 个允许文件精确暂存，未暂存/未跟踪、敏感形状、大 blob、文件模式和 gitlink 异常均为零；
  候选 Markdown 为 `errors=0 / warnings=0`。
- 未安装 APK、未操作设备；设备复测继续保持 `verification_pending`。

## 2026-08-20 设置首页四组三项重排与子页面统一优化

状态：`LOCAL IMPLEMENTATION AND AUTOMATED VALIDATION COMPLETE / DEVICE VERIFICATION PENDING`。
本轮使用本文件作为设置专项唯一状态载体；当前 `main` 工作区在设计开始时干净，
Kiyori 依据 `CONTEXT.md` 和 `README.md` 尚未发布，因此旧的设置首页信息架构可以彻底清理，
不保留旧入口兼容层或并行导航路径。

### 目标与非目标

目标是把设置首页从旧的 `4/4/4/4` 十六项收敛为四组各三项，并让仍然存在的设置详情统一使用
Kiyori Settings Surface 的折叠标题、分组说明、圆角卡片、双行行项目、细分隔线、选择面板和
来源保持型 Back 链。

从上到下四组固定为：

1. `我的账号 / AI助手 / 小程序`
2. `网页浏览器 / 文件下载器 / 文件管理器`
3. `视频播放器 / 音乐播放器 / 文档阅读器`
4. `界面定制 / 数据备份 / 更多功能`

本节记录本日较早基线；其中“文件管理器为空动作”已由上方增量取代。本轮原先保留
`小程序 / 文件管理器 / 音乐播放器 / 文档阅读器` 的诚实空入口语义，不凭空创建
没有 owner 的业务页面；“设置子页面 UI 优化”覆盖已有真实详情页以及本轮新增的 TTS/STT 详情页，
不把空入口伪装成已实现功能。

本轮不改变 AI、浏览器、下载、播放器、备份、账号、语音运行时或广告拦截器的业务语义、持久化
格式、协议标识、Browser Runtime、ToolPkg/MCP 标识和外部兼容边界；不执行设备安装、ADB、
模拟器或真机操作。

### 入口与状态所有权合同

| 首页入口 | 进入方式 | 唯一 owner / 处理 |
| --- | --- | --- |
| 我的账号 | `RouteEntrySource.KIYORI_SETTINGS` 进入账号根 | `GitHubAuthPreferences` 与现有账号页 |
| AI助手 | `RouteEntrySource.KIYORI_SETTINGS` 进入 AI 根 | 现有 AI 设置页；新增 TTS、STT 两个独立子项 |
| 小程序 | 空动作 | 底部小程序产品域尚无设置 owner，不接入 AI 包管理或市场 |
| 网页浏览器 | `KiyoriSettingsRoute.BROWSER` | 现有 Browser 设置；广告拦截保留在“内容过滤”组 |
| 文件下载器 | `KiyoriSettingsRoute.DOWNLOAD` | `BrowserDownloadSettingsStore` 与现有下载页 |
| 文件管理器 | `KiyoriShellChild.FILE_MANAGER` | 与文件管理首页手机存储共用现有 `FileManagerScreen` / `FileManagerViewModel` owner |
| 视频播放器 | `KiyoriSettingsRoute.PLAYER` | `PlayerSettingsStore` 与现有播放器设置页 |
| 音乐播放器 | 空动作 | 音乐播放产品域尚无独立设置 owner |
| 文档阅读器 | 空动作 | 文档阅读产品域尚无独立设置 owner |
| 界面定制 | `RouteEntrySource.KIYORI_SETTINGS` 进入界面根 | 现有语言、主题、全局显示和布局设置 |
| 数据备份 | `RouteEntrySource.KIYORI_SETTINGS` 进入数据根 | 现有备份与聊天历史 owner |
| 更多功能 | `KiyoriSettingsRoute.MORE_FEATURES` | 五个固定入口：权限、网络代理、开源协议、用户协议、隐私政策；分别复用设备能力、代理、开源目录和法律文档 owner |

“广告拦截器”不再是首页入口，也不从 `KiyoriSettingsRoute` 中删除其内部规则子路由：
`AD_BLOCK_OVERVIEW` 及其子页只能由 `网页浏览器 → 内容过滤 → 广告拦截器管理` 打开。
这样删除的是错误的信息架构，不是已有 `BrowserAdBlockStore` 能力或数据。

“语音服务”不再是设置根。原混合 TTS/STT 页面按能力拆成：

- `文本转语音`：复用 `SpeechServicesPreferences` 的 TTS 配置、清洗规则、音色和测试能力；
- `语音转文本`：复用同一 preferences owner 的 STT 引擎与 HTTP 配置。

两个页面分别挂在 `AI助手` 的“语音与交互”分组下，使用设置来源为
`RouteEntrySource.KIYORI_SETTINGS` 的独立 `Screen` route；工具箱中的 TTS/STT 工具入口继续保留，
但不再被当作设置页。

### 统一视觉与交互合同

- 首页保持设置专用浅深主题、顶部快捷主题菜单和四组卡片，但卡片固定为三行，删除旧入口对应的
  图标、色板、回调和不可达动作。
- 首页保留 12 个互不重复的图标和浅深主题低饱和 icon/container 色对；色板不改变业务页面的
  `KiyoriSemanticTone` 语义。
- 所有真实详情页继续使用 `KiyoriCollapsingSettingsPage`：状态栏下展开标题、滚动折叠为固定标题、
  页面背景/卡片层级统一、导航图标统一、底部安全区统一。
- 所有分组统一使用“分组标题 + 一句职责说明 + `16dp` 圆角卡片”；行项目统一双行文案、
  `34dp` 图标容器、`16dp` 垂直节奏、`0.6dp` 分隔线和统一右侧值/箭头/开关。
- 复杂表单（TTS/STT、播放器、下载器、浏览器）只保留一层页面标题，不叠加旧式 Embedded
  Settings Top Bar；选择型配置继续复用统一的 `26dp` 圆角选择面板。
- 所有设置页的标题、Back、系统 Back、来源恢复和 Operit route 详情继续由现有
  `KiyoriSettingsNavigationState`、`LocalKiyoriEmbeddedSettingsNavigation` 和 Shell owner
  共同持有，禁止页面自行创建第二套路由或镜像偏好。
- 错误、加载、禁用和空状态必须是明确的当前状态文案；不引入兜底导航、隐藏旧入口或伪造动态数据。

### 实施与验证计划

1. [DONE] 读取项目规则、正式开发准备清单、设置架构、当前 Git 基线和未发布兼容边界。
2. [DONE] 研究设置首页、AI/语音/浏览器/广告拦截详情页、Screen route、Settings session、
   Back owner、持久化 owner 和现有回归测试。
3. [DONE] 冻结上述 3/3/3/3 入口矩阵、AI TTS/STT 归属、Browser 广告拦截归属和统一视觉合同。
4. [DONE] 更新首页、色板、AI 组、TTS/STT 页面与 Screen route；移除旧语音根和首页旧回调，
   保留工具箱入口和底层语音协议。
5. [DONE] 逐页收敛账号、AI、TTS、STT、浏览器、下载器、播放器、广告拦截、界面、备份、
   更多功能的旧式间距、顶栏和状态文案。
6. [DONE] 更新 `CONTEXT.md`、相关正式架构文档、当前专项证据与引用；增加首页矩阵、路由、
   旧入口零引用、色板唯一性和广告拦截归属回归测试。
7. [DONE] 串行执行定向 JVM/Kotlin 编译、`check_formal_readiness.py --require-main`、
   必要 architecture/Markdown/资源检查、`git diff --check`。
8. [DONE] 串行执行 `./gradlew :app:assembleDebug --no-daemon --console=plain`，核验
   `apps/android/build/outputs/apk/debug/app-debug.apk` 的身份、时间、大小、哈希、签名、对齐和 native
   产物。
9. [DONE] 精确审计候选树、敏感内容、构建产物、子模块和远端竞争；交付提交与远端状态以 Git
   历史和本轮最终报告为准。
10. [PENDING] 设备视觉、触控、登录/语音表单、来源返回和跨屏验收保持
    `verification_pending`。

### 风险与完成标准

- 最大风险是拆分语音设置时误复制 `SpeechServicesPreferences` 或丢失 TTS/STT 自动保存语义；
  完成标准是两个新页面均直接读写同一 owner，并覆盖真实配置 round-trip。
- 第二个风险是设置 route 与 Operit route presentation 同事务变化造成残影或错误 Back；
  完成标准是新旧设置来源都能按 `AI/Browser → 设置首页 → 详情 → 设置首页 → 原页面`
  逐级恢复，并且不改变 Browser Runtime 或 AI Host。
- 第三个风险是首页入口删除后仍有旧回调、旧图标色板或文档合同残留；完成标准是代码/测试/文档
  反向搜索只在底层语音协议、日志存储或历史事实中保留相应术语，不在当前 Settings Home
  入口合同中保留旧项。

### 当前自动验证证据

- `:app:compileDebugKotlin --no-daemon --console=plain`：`BUILD SUCCESSFUL`，`83` 个任务。
- 定向设置、Shell 与主题 JVM：`KiyoriSettingsPagesTest 14/14`、
  `KiyoriShellStateTest 72/72`、`KiyoriDesignThemeTest 13/13`，合计 `99/99`，零失败、错误或跳过。
- architecture Python 单元测试 `109/109`；`check_architecture_boundaries.py --require-main`：
  `PASS (phase=m03)`。三个受保护源码快照只同步本轮删除的旧语音/首页广告拦截回调，没有扩大
  import allowlist。
- `check_formal_readiness.py --require-main`、七份 `strings.xml` 解析、315 份 Markdown 本地链接、
  旧语音根/旧首页色板零引用和 `git diff --check` 已通过。
- `:app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 49s`，`232` 个任务；
  `verifySingleDebugLauncher` 与 `verifyDebugPlayerRuntimePackaging` 通过。
- 最终 Debug APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，`472649202` bytes，SHA-256
  `6F8255D7D7A35D29012F30E06A2C109375DD7CF71E81B1E63CBD90C143AE2640`；包名 `com.kiyori`，
  版本 `0.1.0 (45)`，minSdk `26`、targetSdk `34`、compileSdk `37`，唯一 launcher 为
  `com.ai.assistance.operit.ui.main.MainActivity`。
- Android Debug V2 单 signer 与 `zipalign -c -P 16 -v 4` 通过；APK 仅含 `arm64-v8a`，
  `44` 个 DEX、`51` 个 `.so` 且 basename 零重复。加上 `assets/operit_shell_exec` 共审计
  `52` 个 ELF64/AArch64，`153` 个 `PT_LOAD` 为 `0x4000 × 151 / 0x10000 × 2`，零低于
  `0x4000`；两个非播放器 owner 的 `$ORIGIN` RUNPATH 与现有正式合同一致，本轮没有新增。

## 历史基线（已由 2026-08-20 方案取代）

以下内容保留为旧方案的实施证据和迁移背景，不再作为当前入口、路由或视觉合同。

设置首页继续保持固定 `4/4/4/4` 十六入口，但第一组不再保留没有真实页面的“剪贴板口令”和
独立“小程序订阅”。本阶段把原综合 AI 设置按实际状态所有者拆分，并让新增设置根页统一使用
文件下载器设置页已经确立的视觉与交互组件。

第一组从上到下固定为：

1. 我的账号
2. AI助手
3. 语音服务
4. 小程序

第二组从上到下固定为：

1. 网页浏览器
2. 视频播放器
3. 音乐播放器
4. 文档阅读器

最后一组从上到下固定为：

1. 界面定制
2. 数据备份
3. 开发手册
4. 更多功能

## 信息归属

| 设置根 | 内容 | 唯一状态所有者 |
| --- | --- | --- |
| 我的账号 | 进入标题同名的账号根页；GitHub 登录状态、登录与退出 | `GitHubAuthPreferences` |
| AI助手 | 进入现有“AI 助手”根页；用户偏好、模型/API、功能模型、提示词、人设、分句模式、上下文总结、AI 工具授权、Token 统计、外部 HTTP 对话 | 原有 AI preference、repository 与 `ToolPermissionSystem` |
| 语音服务 | TTS、STT、语音测试入口 | `SpeechServicesPreferences` 与现有语音 runtime |
| 小程序 | 本轮只保留 Settings Home 空按钮，等待底部第三个“小程序”产品域建立真实管理页 | 尚未建立 |
| 界面定制 | 语言、主题与外观、全局显示、布局调整 | 原有显示与主题 preference |
| 数据备份 | 进入现有数据根页；聊天及记忆数据备份、聊天历史管理 | 原有备份与聊天 repository |
| 开发手册 | 保留开发文档产品入口，不建立第二套终端、工具箱或开发模式状态 | 尚未建立 |
| 更多功能 | 统一设置风格的系统能力子页；“权限”进入原生权限与设备能力页 | 首次启动与 Settings 共享的 `KiyoriPermissionSnapshot` 和授权动作 |
| 网页浏览器 | 普通网站 Cookie 清理 | `CookiePrivacyManager` |

移动入口只改变信息架构和导航，不复制、迁移或改写任何持久化状态。“小程序”严禁连接
AI 包管理、脚本包、ToolPkg、插件市场或 AI 抽屉路由；小程序订阅能力以后如有真实 owner，应
进入底部第三个“小程序”产品域内部，不重新占用设置首页入口。

## 视觉合同

- AI助手、我的账号、语音服务、界面定制和数据备份继续进入现有
  `KiyoriCollapsingSettingsPage`
- 分组统一使用标题、说明、`16dp` 白色圆角卡片、双行设置项和 `0.6dp` 分隔线
- 可选择项继续使用文件下载器设置页的 `26dp` 圆角底部面板
- 模态 AI 抽屉底部显示通用“设置”，启动 `KiyoriSettingsOrigin.AI_HOST` 的来源保持型设置会话；
  AI 助手详情由设置首页同名入口进入并显示返回
- 账号、语音、界面和备份根页使用 `RouteEntrySource.KIYORI_SETTINGS`，并携带活动设置
  `navigationContextId/sessionId`；根页面 Back 恢复同一 Settings Home，内部子页 Back 先返回
  对应设置根，来源保持会话最后再返回原浏览器或 AI 页面
- 小程序和开发手册保持空动作；更多功能进入 `KiyoriSettingsRoute.MORE_FEATURES`，其中“权限”
  在当前 settings `sessionId` 内压入 `KiyoriSettingsRoute.PERMISSIONS`，与首次启动共享 21 项
  权限目录、真实 snapshot、metadata 和授权动作，不建立第二份权限结果
- 首页 16 个入口分别使用 16 个不同图标和 16 组固定浅深色图标容器；详情页继续使用全应用
  `KiyoriSemanticTone` 身份，但通过 Settings Surface 专用低饱和浅深色对渲染，不把首页专用
  色板扩散到业务状态语义，也不改变文件管理、工具箱等非设置界面
- 顶栏第 4 个按钮在自身下方展开“跟随系统 / 浅色模式 / 深色模式”，直接写入唯一
  `UserPreferencesManager` 主题 owner；菜单固定宽度为 `156dp`，按钮按当前有效主题显示太阳或月亮
- 网页浏览器、视频播放器和文件下载器详情标题直接复用设置首页同名文案，不再追加“设置”
- 浏览器菜单与 AI 抽屉共用 `KiyoriSettingsNavigationState`，不切换到底部设置主目的地；
  覆盖式设置首页隐藏底部五入口，分类和子页按 `KiyoriSettingsRoute` 栈逐级返回

## 串行实施

1. [DONE] 更新 Settings Home 入口、动作与路由来源
2. [DONE] 把旧综合 AI 设置收敛为 AI 助手专属分组
3. [DONE] 新增账号与连接、界面定制、数据备份与同步设置根
4. [DONE] 把语音服务外壳统一为文件下载器设置页风格
5. [DONE] 把 Cookie 清理迁入网页浏览器“网站权限与数据”
6. [DONE] 更新语义文档、README、定向测试并执行正式门禁和 Debug APK 构建核验
7. [DONE] 将设置首页短标签收敛为两组固定四项，并建立 16 图标、16 色的一一对应合同
8. [DONE] 将账号首页与详情标题统一为“我的账号”，将数据根标题统一为“数据备份”，并新增
   主题快捷菜单与 Settings Surface 详情图标色板
9. [DONE] 将第二组末项改为“文档阅读器”，统一浏览器/播放器/下载器同名标题，缩窄
   主题菜单，并建立浏览器与 AI 来源保持型设置首页返回链
10. [DONE] 用 `KiyoriSettingsNavigationState` 和 capability-level `KiyoriSettingsRoute`
    替代设置类 `KiyoriShellChild`、`childBackTarget` 与浏览器局部子页状态；Browser/AI 来源最终
    恢复原页面和原路由栈
11. [DONE] 新增“更多功能”设置子页和“权限”导航项，复用原设备能力 owner，并建立
    权限页 -> 更多功能 -> 设置首页的逐级 Back 合同

## 验收边界

自动测试和 Debug APK 不能证明手机、平板、横屏下的折叠标题、长表单、登录弹窗、返回手势和
输入法体验。实现与本地构建完成后仍需目标设备验收。

## 本地验证证据

- `KiyoriSettingsPagesTest` 为 `10/10`，`KiyoriShellStateTest` 为 `42/42`，零失败、零错误、
  零跳过；覆盖设置首页顺序、小程序空动作、拆分后的能力归属、浏览器 Cookie 行与新增根路由恢复
- `python -B ci/script/check_formal_readiness.py --repository . --require-main` 通过
- `git diff --check` 通过；工作树仅保留本轮未提交修改
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 在 `94.6s` 内完成，
  `233` 个任务，`BUILD SUCCESSFUL`
- Debug APK：
  `apps/android/build/outputs/apk/debug/app-debug.apk`，`482597235` bytes，SHA-256
  `B69DBAD0C2A69733D67759F54FF9DE68A55BE83C78D012D9A72108405A406315`
- APK 为 `com.kiyori`、`45 / 0.1.0`、min 26、target 34、`arm64-v8a`；Android Debug v2
  签名与 `zipalign -c -P 16 -v 4` 验证通过
- 未安装 APK、未操作设备；折叠标题、长语音表单、GitHub 登录弹窗、来源相关返回和横竖屏视觉
  保持 `verification_pending`

### 2026-08-14 增量验证

- 设置/Shell、浏览器菜单/布局和外部入口定向 JVM 共 `82/82`，architecture boundary
  `107/107`，Kotlin 编译、formal readiness、七语种 XML、worktree Markdown 链接和
  `git diff --check` 均通过
- Debug 构建为 `232` 个任务、`22 executed / 210 up-to-date`；APK 为 `471035851` bytes，
  SHA-256 `28BFBC295AEA0433C279FC7EFCF9BE6FF37468E306B5E3C33CCBF4384CAD821C`
- APK 身份为 `com.kiyori / 45 / 0.1.0 / 26 / 34 / 37`，Android Debug V2 单 signer，
  16 KB ZIP 对齐通过；目标设备视觉与交互仍保持 `verification_pending`

### 2026-08-20 权限与设备能力中心增量

- 设置首页“更多功能”已从空动作改为 `KiyoriSettingsRoute.MORE_FEATURES`，使用与其他设置详情
  一致的折叠标题、系统能力分组卡和双行导航项
- “权限”通过当前 settings `sessionId` 打开 `KiyoriSettingsRoute.PERMISSIONS`；权限页 Back
  恢复更多功能，再 Back 返回设置首页，不进入 App Router
- 权限页与首次启动共享 21 项真实设备权限，按应用权限、系统访问和高级设备能力分组；提供总览、
  原位刷新、逐项动作和依次处理待授权项，不启动 Terminal、Node、Python 或 MCP 环境检查
- `Screen.ShizukuCommands / ShizukuDemoScreen` 保留为独立执行通道与开发诊断页面，不再承担
  Settings 权限首页职责
- 本轮定向 JVM 五套测试 `119/119`：`KiyoriSettingsTransitionPolicyTest` `9/9`、
  `KiyoriSettingsPagesTest` `16/16`、`KiyoriShellStateTest` `74/74`、
  `KiyoriOnboardingContractTest` `15/15`、`KiyoriOnboardingPermissionsTest` `5/5`
- architecture `PASS (phase=m03)`、architecture 单元测试 `109/109`、
  `check_formal_readiness.py --require-main`、最终 package 状态的 Kotlin 编译和
  `git diff --check` 通过；设备首帧、授权动作和系统页返回仍保持 `verification_pending`
- 规定 Debug 构建为 `BUILD SUCCESSFUL in 2m 2s`；最终 APK 为
  `apps/android/build/outputs/apk/debug/app-debug.apk`，`472553854` bytes，SHA-256
  `8C08C8D7150BBDB56EE1018BFE1C24FDB07C70F453A3F0AB9ABA74DF267A87E1`，
  包/版本/SDK、唯一 launcher、arm64-only、Android Debug V2 单 signer 与 16 KB ZIP 对齐通过
- 未安装或操作设备；真实点击、逐级 Back 与浅深主题视觉保持 `verification_pending`

### 2026-09-06 权限管理名称与能力增量

- More Features 的系统能力入口文案更新为“权限管理”，子页折叠标题更新为“权限管理”；route、Back
  链和唯一状态 owner 不变。
- 首启与 Settings 共享目录扩展为 23 项，新增“读取已安装应用列表”和“解除设置限制”。前者读取
  `QUERY_ALL_PACKAGES` 授予状态；后者打开应用详情页，由 Android/OEM 在需要时显示受限设置解锁与
  设备认证，应用只在回前台时刷新真实目录状态。
- 首启权限页增加全选/取消全选，集合只包含当前 snapshot 可处理且未完成的项目；单项操作和设置页
  的“依次处理”保持不变。设置首页尾部留白从 `96dp` 调整为 `56dp`。
