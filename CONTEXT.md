# Kiyori 项目上下文

本文件适合开发会话按需注入，只保留产品语言、核心所有权和兼容边界。详细行为见 [运行时契约](docs/doc-src/contracts/README.md)，当前进度见 [开发任务索引](docs/TODO/README.md)，工作规则见 [AGENTS](AGENTS.md)。

## 产品与身份

| 项目 | 定义 |
| --- | --- |
| Kiyori | 面向 Android 的人机协作应用；当前由产品壳、共享浏览器、文件/媒体及 Operit AI 运行时组成，AGI 是长期研发方向 |
| Operit AI | 内置 AI 子系统，负责对话、模型、工具、工作流、记忆与扩展运行时 |
| Android application ID | `com.kiyori` |
| 产品版本 | 未发布开发期固定 `0.1.0 / 1`，自有辅助 APK 同样固定；构建以 Git/SHA-256 区分，与市场兼容版本独立 |
| 仓库 | `Kiyori-CN/Kiyori`；持续开发分支为 `main` |
| 终端 | `libraries/terminal/` 是 KiyoriTerminalCore 子模块，父仓库锁定 gitlink |
| 当前发行状态 | 尚无稳定发行；当前身份可从源码构建，历史内测曾提供 native/hybrid Debug 附件，安装身份与降级限制见[安装合同](docs/doc-src/dev-core/android_installation.md)；不接收 Operit 更新、补丁或远程公告 |

协作愿景不表示已经实现通用智能，也不改变下列唯一运行时与兼容边界。
定位演进见 [设计决策](docs/doc-src/decisions/0001_kiyori_product_positioning.md)。

2026-11-22 决定专注 Android，Flutter/Dart 与其他平台产品路线退出。长期采用原生
Kotlin/Jetpack Compose，保留 Android 已用的 Rust/JNI；不要求继续迁移业务 owner。
决策见 [ADR 0009](docs/doc-src/decisions/0009_android_focus_and_flutter_retirement.md)，
实施与验收见 [Android 专注专项](docs/TODO/android_focus/index.md)。

### Android 与 Rust

| 能力 | 当前边界 |
| --- | --- |
| 搜索 | `kiyori_search` 经 `kiyori_search_jni` 供文件工具使用；权限、路径映射和工作区仍归原 owner |
| AI 协议 | `kiyori_core` 经 `kiyori_runtime_jni` 编译 Responses 请求、模型能力、工具发现、缓存摘要与失败分类 |
| 用量 | Chat/Responses 用量解析与累计归 Rust，Kotlin 持有单请求快照 |
| 流提交 | 同一 Rust 会话生成持久快照与可见投影，原 Room writer 确认后才发布正文及工具候选；EOF 不等于成功 |
| 工具协调 | Rust 校验稳定身份、参数、授权代际与 attempt；原 Room CAS、权限系统与 handler 持有真实执行 |
| 记忆 | Rust 提供冻结输入的算法，ObjectBox/向量、配置和 UI 仍归原 owner |

网络、数据库、凭据、审计、文件/浏览器/终端和工具授权保持原唯一所有者。
现行边界见 [Android Rust 合同](docs/doc-src/contracts/android_rust_runtime_boundary.md)。

## 唯一所有权

“所有者”指实际持有状态、生命周期或持久化事实的组件。UI、适配器和兼容入口只能消费或委托它，不能复制第二份事实。

| 领域 | 唯一边界与关键符号 | 详细契约 |
| --- | --- | --- |
| 应用壳 | `KiyoriApplication` → `KiyoriApp` → `KiyoriAppShell`；`KiyoriShellState` 持有壳状态 | [应用壳与导航](docs/doc-src/contracts/product_shell.md) |
| 负一屏快捷工具 | `MinusOneQuickToolsPreferences` 唯一持有显示清单、顺序、配色与重置；负一屏和“全部”管理页只消费/委托，显式空清单保持为空，暂不可见工具箱扩展保留稳定 ID | [快捷工具](docs/doc-src/contracts/product_shell.md#负一屏快捷工具) |
| 浏览器 | `StandardBrowserSessionTools.getSharedInstance` 构造唯一 Browser Runtime；人工与 AI 共用 WebSession / 真实 WebView | [浏览器](docs/doc-src/contracts/browser.md) |
| 下载 | `BrowserDownloadManager` 持有内部任务；系统下载留在 Android DownloadManager | [媒体与下载](docs/doc-src/contracts/media_downloads.md) |
| 播放器 | 主进程 `PlayerSession`；非导出的 `:player` 进程持有 mpv，Surface 通过 lease 交接 | [播放器架构](docs/doc-src/dev-core/PLAYER_ARCHITECTURE.md) |
| 视频小窗 | `PlayerFloatingService` 只拥有系统窗口、通知与几何；所有视频来源复用 `PlayerSession`，授权后可在后台显示 | [小窗设计与验收](docs/TODO/kiyori_browser_product_completion/23_video_floating_window.md) |
| 音乐 | 工具箱入口；复用 `PlayerSession`，`MusicPlaybackService` 只负责系统媒体控制；视频占用后手动恢复音乐 | [音乐架构与阶段方案](docs/doc-src/architecture/music_player.md) |
| 天气 | 工具箱 `kiyori.weather`（展示名“天气”）与软件首页左上角胶囊共用同进程全屏 `WeatherAppScreen`；`WeatherRepository` 唯一持有 4 级抗脆弱定位、6 级城市名解析、多城市缓存、单位与数据源路由（智能优先 / 纯免费 Open-Meteo + MET Norway / 仅和风天气 v1+v7）；和风专属 Host（严格 `*.qweatherapi.com` HTTPS 白名单）与 Key 委托 `EnvPreferences` 原子托管；原生 AI 工具 `weather_service` 及 `qweather` / `daily_life` 脚本包共用同一 owner 与新鲜缓存 | [天气与窗口专项](docs/TODO/kiyori_home_ui_refresh/02_weather_and_browser_windows.md) |
| 网络代理 | 主进程 `KiyoriNetworkProxyManager`、一个加密配置、一个 Mihomo。应用内与系统 VPN 共用规则和节点，系统 VPN 显式授权 | [网络路由](docs/doc-src/contracts/network_proxy.md) |
| Kiyori 账号与权益 | 独立服务端决定设备绑定和模块权益，Android 主进程验证设备绑定票据，图片生成进程只查询本次准入结果 | [账号与权益](docs/doc-src/contracts/kiyori_account.md) |
| 设置 | 产品设置与 AI 助手设置各有领域所有者，共用来源保持的设置会话 | [应用壳与导航](docs/doc-src/contracts/product_shell.md) |
| 产品账号 | `GitHubAuthPreferences` 持有设置/市场共用的设备加密账号及 OAuth 代际，候选凭据验证成功后整体提交；`BilibiliAccountRepository` 持有哔哩哔哩账号与设备绑定加密凭据，AI 哔哩工具包默认复用此账号；`AnimeBangumiAccount` 投影 Bangumi 身份，凭据归原 `AnimeSyncCredentials`；设置与工具箱共用账号，浏览器由用户显式导入，凭据不进入备份或插件环境变量 | [GitHub 账号](docs/doc-src/contracts/github_account.md)、[哔哩哔哩账号](docs/doc-src/contracts/bilibili_account.md)、[番剧](docs/doc-src/contracts/kazumi_anime.md) |
| 工具箱 | Shell 持有底栏与 AI 抽屉共用入口和来源返回；`ToolboxCatalog` 投影注册目录，`ToolboxPreferences` 持有常用、用途分组、归属、顺序、折叠与稳定颜色；执行沿用各工具 owner | [应用壳与导航](docs/doc-src/contracts/product_shell.md) |
| 性能监控 | `toolbox.runtime_performance` 进入同 APK 非导出工作台；`PerformanceMonitor` 持有设备/应用/图层的唯一采样与私有记录，前台服务只持有用户记录租约及悬浮窗，Root/Shizuku 委托原权限 owner；原主进程诊断保留 | [性能监控](docs/doc-src/contracts/performance_monitor.md) |
| 网页打包 | `toolbox.html_packager` 进入同 APK `:webtoapp`；WebToApp 持有项目、预览、签名和 Android 导出，AI 工作区通过非导出构建服务共用同一打包器，Windows 保留既有 owner；独立 shell 模板不包含 Kiyori 宿主 | [网页打包](docs/doc-src/contracts/webtoapp_packaging.md) |
| 独立番剧 | `AnimeRepository` 持有规则、追番、历史与下载关联；来源解析、播放和下载委托原浏览器/播放器/下载 owner，同步凭据独立加密且不进入备份 | [番剧](docs/doc-src/contracts/kazumi_anime.md) |
| AI 执行 | `ModelCapabilityResolver` / `ModelRequestCompiler`；执行仓库与工具账本分别持有恢复状态和副作用身份；普通对话由 `ConversationTurnBudget` 按发送时冻结的请求上限预留末次回答；`ToolResultPublication` 在原始账本提交后发布有界结果；`ChatTurnAdmissionCoordinator` 管理普通发送与重新生成回执；`SubagentRuntimeCoordinator` 调度子智能体，投影排队、审批、中止与续发冲突，`SubagentRepository` 唯一持有 `subagent_sessions` 谱系与状态 | [AI 请求与执行](docs/doc-src/contracts/ai_execution.md#子智能体模式) |
| 对话项目与计划 | `ConversationWorkspaceRepository`（`AgentProjectRepository`）持有项目多文件夹绝对路径绑定、对话归属、每对话唯一目标与 AI 经 `manage_conversation_plan` 原子更新的任务清单，显式目标状态优先；工作区仍归 `ChatEntity` | [对话项目、目标与任务规划](docs/doc-src/contracts/ai_execution.md#对话项目目标与任务规划) |
| 对话审计 | `ConversationAuditRepository` 持有不可变事件、修订、加密 payload 与 seal | [完整审计](docs/doc-src/dev-core/AI_CONVERSATION_AUDIT.md) |
| 扩展 | PackageManager、ToolPkgManager、SkillManager、MCPManager 各自管理所属 registry 与生命周期 | [扩展与工作区](docs/doc-src/contracts/extensions_workspace.md) |
| 手机操作 | **AI 控屏**升级为原生内置插件 `NativeScreenControlPlugin`（暴露 `screen_control_run / window / observe / act`，彻底取代旧 `automatic_ui_base` 脚本包），分为独立设计的「小窗接管」与「主屏接管」双模态：`PhoneAutomationCoordinator` 持有会话五维状态，`VirtualDisplayRegistry` 持有存活虚拟屏智能复用、最多 3 屏并发上限、单焦点小窗与 5 分钟闲置自动回收；AI 对话首行采用玻璃导航圆钮与合并操作胶囊，第二行 4 枚常态图标复用输入框圆形描边按钮，工具箱手机自动化入口已退役 | [无障碍与手机操作](docs/doc-src/contracts/accessibility_automation.md) |
| 平台 | `KiyoriPaths`、`KiyoriExportPreferences`、`KiyoriLogger`、权限目录及终端分别持有布局、主动导出根、日志、权限事实和会话；`CrashReportStore` 持有结构化报告，独立 `:crash` 进程提供诊断和恢复入口 | [平台与存储](docs/doc-src/contracts/platform_storage.md) |
| AI 产物 | `KiyoriArtifactStoragePolicy` 持有默认保存偏好；`ArtifactStorageAccess` 只投影已有对话工作区，工具不复制路径状态 | [产物存储](docs/doc-src/contracts/artifact_storage.md) |
| 文档工作台 | `DocumentWorkspace` 持有活动正文、后台窗口快照、修订、阅读进度与草稿；Shell 挂载一次模态 Host 并提供文件管理原索引；单个 Office 引擎只服务活动文档 | [文档工作台](docs/doc-src/architecture/document_workbench.md) |
| 内置阅读 | `kiyori.reading` 打开同 APK 的 Legado MD3 `:reader` 进程；界面采用 Kiyori 纯设计 token，书架、章节进度、书源与正文样式归阅读 owner，文档 TXT/EPUB 以只读 URI 交接，草稿仍归工作台 | [MD3 阅读](docs/doc-src/contracts/legado_md3_reading.md) |
| 记忆与知识 | 内置 `MemoryLibraryPlugin` 组合工具箱入口、工具与后台任务，`MemoryToolPrompts` 统一内置声明和入参约束，试搜与 Agent 共用 `MemoryResultProjection`。检索配置按空间管理，`MemoryQueryCursors` 按空间和角色隔离已读集合。`MemoryRepository` 持有同一空间内的事实与派生向量；Rust `memory` 持有分块与图扩展算法，日记结构由 `MemoryDiaryPolicy` 解析；`user.md` 仍由用户档案所有者维护 | [记忆与知识](docs/doc-src/architecture/memory_knowledge.md) |
| 图片生成 | 既有工具 ID 与兼容路由进入同 APK `:nightmare` 进程；固定 Nightmare Mobile 原版 `MainActivity` / `HarnessViewModel`、执行器及存储持有功能，主题与抽屉复用 Kiyori，外观快照由主进程交接；Android 12+，数据根与偏好加命名空间。旧 Kiyori 模型、作品和转换工具保留，不自动迁移或改用旧后端；完整功能与本轮 UI 现场待验收 | [内置合同](docs/doc-src/architecture/nightmare_mobile.md)、[替换专项](docs/TODO/nightmare_mobile_integration/index.md) |
| 图片处理 | 工具箱 IMAGE 组位于文本处理与 AI 助手之间，默认仅展示“图片生成”与“图片编辑”（`toolbox.image_editor`）；旧拼接/缩小/放大偏好与隐藏兼容路由均合并至同一入口；`ImageEditorViewModel` 持有非破坏文档、命令历史、工具草案、6 分组与统一九层返回规则、latest-wins 预览、多实例协调原子草稿（`ImageDraftStore` + `persistGeneration`）与冻结导出，`ImageRenderPlan` / `ImageRenderEngine` 统一预览与导出（含透视矩阵、自然裁剪、非重采样画板与区域解码），`ImageFiles` 处理安全副本、编码与发布，`RealSrModels` / `RealSrRunner` 持有按需下载的独立进程超分与透明通道保护；内置图库经非导出 `InternalGalleryImageEditorActivity`、外部 `image/*` `ACTION_EDIT`/显式分享经 `ImageEditorActivity`（无 `"w"` 探测副作用且复用宿主 `KiyoriTheme`）共用同一 owner，保留 `MainActivity` 的 AI 附件分享；不接管生成作品或模型 | [图片处理](docs/doc-src/contracts/image_processing.md) |
| 剪辑 | 工具箱 `toolbox.ffmpeg_toolbox`（展示名“剪辑”）；`MediaStudioWorkspace` 为唯一状态所有者，与 `MediaRenderPlan` 统一时间轴、双通道预览与导出规则；持久化采用 schema v2 原子备份与修订保护，AI 协同支持前置校验与事务回滚，`media_studio` 工具复用同一 owner，渲染与探测委托 `:ffmpeg` 的 `FFmpegRuntimeClient`，保留 `FFmpegWorkbenchViewModel` 高级终端；真机验收见[剪辑专项](docs/TODO/media_studio_refinement/index.md) | [工具工作台](docs/doc-src/contracts/toolbox_workbench.md#剪辑) |
| 题库 | 工具箱 `toolbox.question_bank`（展示名“题库”）；`QuestionBankWorkspace` 为唯一状态所有者，`QuestionBankDatabase` 分离管理 `catalog.sqlite3`（规范题、内容版本、原题位置、A3/A4 病例题组、题图 BLOB，优先原生复用 FTS5 否则基于 `docid = rowid` 后台分批可暂停/可取消续建 FTS4 索引，支持原子替换、SQL `ATTACH` 增量合并、按文件夹/导入批次整批删除与文件级一键清空）与 `study_state.sqlite3`（练习会话、智能组卷、四模式进度、一键全部归档/恢复、原路径错题/收藏双视图、自动移出掌握度、私有笔记、搜索/阅读偏好、目标与题内讲题会话）；`QuestionBankVectorIndex` 采用并发流式流水线（429/5xx 退避重试、400/413 自动二分拆批、分窗拉取与磁盘追加落盘、1 MB `FileChannel` 分块流式扫描 + 4 路展开点积 Min-Heap Top-K 检索，避免大题库加载整表 OOM）；题库内「AI 助手」点击直接全屏进入并隐藏底栏，复用 `AIChatScreen`、左抽屉三横按钮与 `SOFT_INPUT_ADJUST_NOTHING` 局部键盘处理，返回回到题库首页；题内问 AI 复用共享三态可拖拽底部抽屉，「设置」页采用软件同款分组子页面架构；`question_bank` AI 工具与 `assets/packages/question_bank.js` 共用同一 owner 并对查题/搜题/复盘统一执行测试保密边界 | [工具工作台](docs/doc-src/contracts/toolbox_workbench.md) |

GitHub 默认使用 Kiyori 公开 Client ID 的设备验证码授权，普通用户无需 secret 或自建 PAT；
等待任务与验证码展示状态由 `GitHubAuthPreferences` 在进程内持有，离开弹窗/设置或切换浏览器不取消；
明确取消、改用其他登录方式或退出会停止等待，不跨进程恢复。账号凭据与代际仍归同一 owner，身份验证后整体提交。

“设置 → 我的账号”根页只展示 Kiyori 身份摘要和统一的服务卡片；点击卡片进入真实 Router 详情页。Kiyori 详情再进入“设备与授权”与“资料与安全”两个二级目录，四个大列表仍为底部抽屉；第三方详情继续直接复用各自原 owner、登录弹窗与安全确认，不新增第二份账号或凭据状态。路由与视觉合同见 [账号中心](docs/doc-src/contracts/product_shell.md#账号中心)。

AI 对话历史抽屉提供「最近 / 项目 / 归档」三分类切换：`最近`展示全部未归档对话（含未绑定与已绑定项目的对话）；`项目`由 `ConversationWorkspaceRepository` 持有，每个项目绑定 1..N 个文件夹绝对路径并支持新建、编辑、删除（绝不删磁盘真实文件）以及项目内新建、排序、归档或删除对话；`归档`集中收纳已归档对话，归档不破坏原分组与项目关联，支持随时还原或彻底删除。三分类共享统一紧凑底部操作抽屉。长按条目可从菜单引用或向右拖到当前输入框，引用由 `AttachmentDelegate` 按来源对话去重，随用户发送提交。
工作区（Android / Linux / 远程）继续由 `ChatEntity` 绑定在单个对话上，设置页置顶支持当前项目目录一键绑定与升级版文件浏览器（支持直接输入绝对路径跳转）；每个对话至多绑定 1 个目标（Goal）与 0..N 个由 AI 经 `manage_conversation_plan` 工具自主拆解维护的任务（Tasks），主聊天页顶栏下方以一行显示计划进度，点开底部抽屉查看全部步骤。隐藏完成摘要只影响当前完成记录，清除计划在工作台单独确认。归档和计划模式提示独立展示。
原生计划模式（`NativePlanModePlugin`）取代旧独立 `extensions/plan_mode` 插件，不强制依赖工作区，引导 AI 先规划目标与任务再按工具权限逐步执行（工具写操作由既有权限体系逐项把关，而非硬只读黑名单），原生渲染 `<planask>` / `<plantodo>` 卡片并在批准实施时原子性写入本对话 Goal + Tasks。
普通对话由模型胶囊选择本次会话的引擎和模型。Kiyori 持有本地历史、费用来源和工具授权，Codex 与 Antigravity 配套组件分别持有隔离会话和官方凭据。「扩展 → 插件」中的两项工具连接分别授权宿主能力，Antigravity 原生搜索和生图由其 CLI 提供。Antigravity 默认模型、强度和权限按注册与授权代际隔离，已有对话保持独立选择。ACP 上下文、回合用量与账号额度分开统计，额度查询不回收对话连接。组件自检与正式会话共用 ACP 启动环境，原生 Bash 的可用性独立显示。空白对话点选即切换，已有历史通过新分支保留原对话。详见[账号与引擎契约](docs/doc-src/contracts/unified_accounts_and_engines.md)。

AI 对话顶栏右侧固定为「AI 电脑 / 对话详情 / 更多工具」。三点菜单打开浏览器首页、文件管理器或音乐播放器，沿用原会话。对话详情绑定当前对话，以五页签「工作台 / 变更 / 编队 / 消息 / 审计」统一承载当前对话的项目、工作区、目标、任务、双引擎文件变更审阅（Git 分支/工作树/提交/拉取/推送或工作区快照 Diff + 内置 `CodeEditor` 人工编辑 + 单文件撤销）、消息修订与单行横向筛选的高可视审计诊断；旧的独立项目中心、资料对照与手工审批流已移除。

编队页展示谱系、协作事件与审批，消息和审计支持只读预览成员。Room 34 的 `subagent_sessions` 保存权限与审批策略，`conversation_turn_steps` 按对话持有统计步骤。子智能体终态允许直接续聊，权限仍受上级和全局工具开关限制。新装默认只读，已有权限偏好保持。执行成员默认不继续委派，工作区写入受绑定目录约束。五项执行限制支持预设与自定义值。协调器按回合管理步数、用量和活跃时长，审批等待暂停计时。`SubagentDispatchPolicyResolver` 统一解释权限收紧与必需能力拒绝。协调器在进程内按成员保留最近 8 轮结算，持久证据归对话审计。

Room 33 通过 `MIGRATION_32_33` 新增 `chats.subagentModeEnabled`、`chats.isSubagent` 与正交表 `subagent_sessions`（不占用分支列 `chats.parentChatId`）；子智能体模式按对话开关，顶栏统计左侧胶囊与谱系抽屉承载实时状态/审批/跳转，工作台与输入菜单可切换，独立多次元数据随原始数据库备份而非主聊天文本归档保存。恢复旧备份先验证迁移副本，降级须使用升级前兼容备份。详见[子智能体模式](docs/doc-src/contracts/ai_execution.md#子智能体模式)。

## 高频不变量

工具箱入口显示“文档、音乐”，初始常用仅有这两项；已有自定义常用与分组保留。
AI 抽屉在“AI 助手”下方默认仅显示“记忆库”；项目空间收敛至 AI 对话历史抽屉的「项目」模式，不再在工具箱保留多余的独立项目页入口；快捷项长按移除、排序或配色。
快捷 ID 与顺序归同一 ToolboxPreferences，独立于常用和分组；颜色共用，停用工具保留配置，显式移除不补回。
全局工具箱设置管理布局、颜色与文本/语音转换；语音唤醒仍属于 AI 助手。
AI 控屏（原手机自动化）已全面升级为原生内置插件 `NativeScreenControlPlugin`（直接提供 `screen_control_run`、`screen_control_window`、`screen_control_observe`、`screen_control_act`），旧 `automatic_ui_base` 与 `automatic_ui_subagent` 脚本包以及工具箱“手机自动化”
（`toolbox.auto_glm_tool`、`toolbox.auto_glm_one_click`）已全部永久退役并在迁移时自动清理历史偏好；
`UI_CONTROLLER` 模型绑定仍在“设置 → 功能模型”配置（未启用识图时显示醒目提示），AutoGLM 是可选模型，
`toolbox.ui_debugger` 与 `PhoneAutomationTaskLogStore` 历史记录保留。主屏与独立虚拟屏由隔离的
`PhoneExecutionSession` 承载，通过 `PhoneAutomationCoordinator`、`ControlArbiter`（单调 `controlEpoch`）
与 `ScreenLeaseManager` 隔离目标、一次提交终态并仲裁人机接管。
`ScreenControlTurn` 保留本轮原始约束，`KeypadEvidence` 只依照同次运行的回执和后续可见证据推进有序输入。
默认助手和命令执行器退出工具目录，兼容路由保留。办公插件仅从文档内部交接，
OpenAI 搜索与 DeepSeek 搜索均仅作为 AI 工具与对话内结果卡片提供，不在工具箱单独设工具页；
两者均支持官方与第三方兼容站点并自动适配端点后缀（含或不含 `/v1/response`、`/v1/responses` 等），
使用各自的独立包级 API Key，不依赖账号登录或主聊天模型配置；
模型服务商保存网站选择，不接管模型连接或站点账号。
日志控制台委托同一 KiyoriLogger 管理应用与扩展快照，详细边界见[工具工作台](docs/doc-src/contracts/toolbox_workbench.md)。
语音转文字工作台与设置共用同一当前 STT profile；设置显式保存，任务冻结配置，成功追加正文，
失败与取消保留正文。豆包网页直连及官方付费预设仅由主动任务联网，微信独立直连尚未实现；
新装 STT 为“默认配置 / Sherpa NCNN（本地）”；豆包录音共用实时 PCM 传输，文件保持协议节奏。
服务协议、凭据字段与输入限制见[语音契约](docs/doc-src/contracts/speech_transcription.md)。
文档设置只从文档内部进入，详见应用壳契约。

工具箱“哔哩哔哩”包含推荐、热门、番剧、影视、我的五栏；栏目会话归模块宿主，
原番剧/视频路由分别定位番剧/我的，工具偏好在原 DataStore 合并为唯一入口。
账号、`PlayerSession`、下载管理与 FFmpeg 仍只有原 owner；推荐/热门与四类影视浏览
消费同一官方 API 客户端。详见[模块与资源契约](docs/doc-src/contracts/bilibili_library.md)；
时间表、索引和选集细节见[番剧契约](docs/doc-src/contracts/bilibili_bangumi.md)。

工具箱“影音阅读”另有独立“番剧”入口 `toolbox.anime`，包含索引、时间表、追番、规则、我的，
复用哔哩哔哩模块的顶栏与共用底栏。内置最新官方活跃 KazumiRules 快照，规则栏与选集支持直达自带浏览器打开对应官网。
`AnimeRepository` 持有番剧规则、追番与历史；规则执行兼容 Kazumi API 1–9（含 `sourceTemplate`、CSS 风格 XPath 属性谓词与 403/CF 验证识别）及官方规则镜像，
番剧源请求与媒体验证走 `BROWSER` 模块共享浏览器站点直连与 Mihomo 规则模式，播放页解析委托共享 WebSession，
视频及下载仍由原 `PlayerSession`（主进程动态 `PLAYER` 代理桥接）/ `BrowserDownloadManager` 持有。
同步凭据独立加密且不进入番剧备份，详见[番剧契约](docs/doc-src/contracts/kazumi_anime.md)与
[番剧专项](docs/TODO/kazumi_anime/index.md)。

内置 `music` AI 脚本通过宿主能力桥调用同一音乐工作区和播放器，短期 `track_ref`/`lyric_ref`
仅用于有界查询，不是持久曲库；播放受理与真实播放状态分开，音源凭据不进入工具结果。
工具协议见[音乐架构](docs/doc-src/architecture/music_player.md#ai-音乐脚本与能力桥)。

1. **一个事实只有一个状态所有者。** AI 通过能力契约调用产品功能，不直接驱动 Activity、Composable 或 ViewModel；不创建第二个浏览器、播放器、下载器或设置存储。
2. **应用壳控制全局导航。** 软件首页居中，左侧负一屏、右侧 AI 首页；底栏包含软件首页、浏览器、工具箱、文件管理、设置。
3. **AI 抽屉只属于 AI 页面。** AI 首页和明确注册的 AI 顶层页显示菜单按钮，深层页显示返回；浏览器、工具箱、文件管理和 Kiyori 设置不显示该按钮。固定快捷入口依次为“扩展 / 工具箱 / 工作流”；工具箱进入第三底栏的同一目录，AI 来源及全屏搜索隐藏软件底栏，来源返回与搜索呈现由 Shell 持有。
4. **Back 遵循实际来源和生命周期。** 先关闭当前弹层，再退所属子栈；非软件首页根返回软件首页，软件首页根请求退出确认。仍在组合中的后台页面不得抢占前台 Back。
5. **权限与首启共用事实。** `POST_NOTIFICATIONS` 只走集中式运行时权限流程；首启完成后不存在独立的启动通知请求所有者。
6. **请求失败保持可见。** 未知提交状态不能被当作未执行；不得通过重新 POST、换模型、换端点或静默直连掩盖失败。已知 Responses ID 的恢复只续接同一 response。
7. **历史重放必须工具闭合。** `AssistantReplayHistoryProjector` 只持久化可重放的安全投影；真实实时流和审计保留原始事实，不伪造工具结果。
8. **异步发布校验代际。** 旧请求、旧 WebView、旧服务实例和清理回调不得覆盖新状态；资源释放由实际生命周期所有者完成。
9. **敏感信息先脱敏再持久化或导出。** API Key、Authorization、Cookie、密码、私钥、令牌和签名不进入日志、审计明文或仓库。
10. **构建通过不等于现场通过。** 设备交互、真实服务、发行签名和远端 CI 分别验收；专项 TODO 中的 `verification_pending` 保持原义。
11. **文件管理器会话由主进程共享。** Shell 与阅读的非导出文件窗口租用同一 `FileManagerSessionStore`，设置往返和最小化复用同一个 `FileManagerViewModel`，最后一个租用者退出才释放。网络环境只经标准文件工具分流，未实现操作明确失败。固定 Android/Linux 双工作区路径由 `FileManagerPreferences` 持有，目录入口不自动改写 AI 对话绑定。本地 Linux 经原挂载映射复用安全文件引擎。
12. **文件管理显示偏好只有一份。** `FileManagerPreferences` 持有跨页面偏好；启动目录与初始排列只定义新会话默认值，当前目录、排序、过滤和选择归各窗格。隐藏不改变文件本体；桌面入口交给 Shell 解析，`FileManagerHistoryStore` 只保存历史，不执行任务。详细行为见 [文件管理器架构](docs/doc-src/architecture/kiyori_file_manager.md)。
    归档在原左右窗格中浏览，保持原顶底栏；虚拟位置进入同一导航历史且不能作为磁盘写目标。压缩/解压复用标准安全文件后端；`ArchivePasswordVault` 只持有本机设备加密密码，位于不备份目录，工具和历史不接收明文密码。
13. **文件首页不复制运行时。** Shell 持有全屏搜索、快捷文件页和分组管理呈现；首页布局与应用/目录快捷入口写入原文件偏好，搜索、六类计数与快捷目录范围消费同一次内部存储索引。应用快捷入口关联保存目录，不启动应用。首页设置来源 `FILE_MANAGEMENT_HOME` 返回原页，分类、快捷范围与双栏保留各自会话。

## 包结构与兼容性

- Android 实现位于 `apps/android`，内部源码按 `com.kiyori` 的 app、feature、runtime、data、ui、design、capability、integration、platform 归属组织。
- `src/compatibility/java` 与 `src/compatibility/aidl` 保留系统组件、JNI/AIDL、插件 Java 桥及持久化类型的稳定身份；库中的 native 绑定也保持原协议名称。Gradle namespace 仍为 `com.ai.assistance.operit`。
- `com.kiyori.capability` 定义跨领域能力，`com.kiyori.integration.ai` 适配 AI 运行时；目录和包名不决定状态所有权，既有实现边界与后续计划见 [架构专项](docs/TODO/kiyori_architecture_refactor/index.md)。
- 根 settings 声明原有九个 Android 模块及 `reader`、`reader:book`、`reader:rhino`；`buildSrc` 只持有 Gradle 任务实现，不进入 APK。app 注册任务并提供 Variant 输入；宿主工具统一由 `tools/` 按职责管理，详细边界见 [仓库与源码架构](docs/doc-src/architecture/repository_architecture.md)。
- 平台产物统一进入根 `build/<平台>/`；Android 模块以 Gradle ID 隔离，主 Debug APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`。核验脚本只写旁车信息，同变体包原位覆盖，不复制历史安装包；唯一原生模式见[产物布局](docs/doc-src/dev-core/android_validation.md#产物模式与命名)。
- Android native staging 与源码下载缓存归根 `.cxx/android/<模块ID>`，编译树按配置/ABI 隔离；受保护的办公输入归 `apps/android/libs/office-runtime-arm64`，`work` 只承载临时实验与报告。
- Gradle namespace、AIDL/JNI、稳定组件、数据库、偏好、备份、工作区、ToolPkg/MCP 和 `.operit/config.json` 保持兼容；当前自有 action 使用 `com.kiyori.*`，OAuth scheme 使用 `kiyori://`，不同时注册旧 Android 对照版路由。
- 新内置脚本采用 Kiyori 展示名与约定的 `com.kiyori.*`、`remote_kiyori`、`kiyori-pc-agent` 标识；历史 Operit 输入只按显式兼容契约导入。
- 新建 Java/Go/Node/TypeScript/Flutter 模板采用 Kiyori 工程名与对应包目录，已有工作区不自动改名；旧夜间发布工具已退出，构建与实包审计统一使用 `tools/android` 入口。
- Windows 工具包保持 `windows_control` / `WINDOWS_AGENT_*` 兼容；手机配置与执行共用现有环境变量所有者，电脑管理与远程执行分端口、共用服务状态。连接与文件限制见扩展契约。
- `BuildConfig.OPERIT_MARKET_COMPAT_VERSION` 服务市场 `minAppVer/maxAppVer` 判断，不能用 Kiyori 的 `versionName` 替代。
- Kiyori 是独立 application ID，不能覆盖旧 Operit 安装；迁移通过用户明确选择的备份或文件入口。
- 新公开文件写入 `Download/Kiyori` 或 `Pictures/Kiyori`；不自动扫描、合并或删除 `Download/Operit`。设备绑定的凭据和派生缓存按各领域备份边界处理。
- 共享文件回收使用源存储卷的 `.kiyori-recycle-bin/<applicationId>`，避免跨入 `Android/data` 的挂载限制；共享回收内容手动清理，内部及旧专属回收内容仍受应用数据清理影响。
- 上游作者、许可证和来源继续准确标注 Operit 及其他项目，不受产品品牌替换规则影响。

## 按需阅读

- 修改 UI：先读 [设计来源决策](docs/doc-src/decisions/0003_ui_design_source_hierarchy.md)、[Material 设计系统](docs/doc-src/architecture/material_design_system.md)与对应页面契约，再核对实际 AndroidX API 和参考源码。
- 修改运行时：从 [领域契约索引](docs/doc-src/contracts/README.md) 进入，继续追踪列出的正式架构与源文件。
- 修改构建：读 [构建指南](docs/doc-src/dev-core/BUILDING.md)、[仓库布局](docs/doc-src/dev-core/REPOSITORY_LAYOUT.md) 与 [CI 指南](ci/README.md)。
- 恢复任务：以专项 TODO `index.md` 为状态入口；[历史记录](docs/TODO/history/README.md) 仅供追溯，不作为当前源码或当前验证结果。
