# 2026-12-13 对话抽屉（最近/项目/归档）、原生计划模式与四页签对话工作台架构（Room v32）

## 关键决策与事实

- **五实体正交模型与 Room v32（`ConversationWorkspaceRepository` 为唯一状态所有者）**：
  - **对话（`chats`）**：Room v32（`MIGRATION_31_32`）新增 `archived`、`archivedAt` 与 `planModeEnabled`。左抽屉升级为「最近 / 项目 / 归档」三分类：`最近`显示所有未归档对话；`项目`显示项目及未归档成员对话；`归档`集中收纳已归档对话，归档不破坏原分组与项目关联，还原后无损归位，支持安全批量清空未锁定归档。三分类共享统一紧凑底部操作抽屉（含单行三键排序条、编辑标题、置顶、锁定、查看工作台、移动项目/解除项目绑定、移动分组、归档/还原、删除）。
  - **工作区（`chats.workspace` + `chats.workspaceEnv`）**：运行环境（Android 本地 / Linux 终端 / SAF `repo:` 书签）绑定在单个对话上。`WorkspaceSetup` 已现代化并支持当前项目目录一键绑定，子页面 `FileBrowser` 支持环境徽标、项目目录快捷入口、绝对路径直跳弹窗与 `KiyoriModalBottomDrawer` 文件操作。
  - **项目（`agent_projects` + `agent_project_folders` + `agent_project_chats`）**：每个项目强制绑定 1..24 个规范化绝对路径，删除绝不删磁盘文件。
  - **目标（`chat_goals`）与任务（`chat_tasks`）**：每对话至多 1 个 Goal + 0..40 个 AI 经 `manage_conversation_plan` 维护的 Tasks，主聊天页顶栏下方展示进度条胶囊、归档提示条与计划模式提示条。
- **原生只读计划模式（`NativePlanModePlugin`，已退役 `extensions/plan_mode`）**：
  - 移除独立外部 `extensions/plan_mode` 插件包与白名单条目；原生计划模式不再强制要求绑定工作区，经 `InputMenuTogglePluginRegistry` 暴露开关、在 `PromptHookRegistry` 与 `ToolExecutionManager` 双重实施只读工具门禁，经 `XmlRenderPluginRegistry` 原生渲染 `<planask>` / `<plantodo>` 卡片；批准实施时原子性写入本对话 Goal + Tasks 并退出只读门禁。
- **四页签当前对话详情（`工作台 / 变更 / 消息 / 审计`）**：
  - **变更（`ConversationChangesTab` + `WorkspaceChangesEngine`）**：双引擎自适应——Git 仓库提供分支切换/新建、工作树管理与一键切换工作区、暂存提交、拉取/推送及真实增删行；非 Git 本地或 SAF 目录无缝走 `WorkspaceBackupManager` 快照追踪；点击文件支持全屏「差异（Unified Diff）| 编辑（通过 `codeEditorSlot` 注入 `CodeEditor`）」双模式与单文件撤销。
  - **审计（`ConversationDetailsScreen`）**：搜索开关、时间线/原始视图切换与更多菜单收拢至顶栏右侧，筛选改为单行横向可滚动条（`WorkspaceHorizontalFilters`），大幅提升时间线上下可视高度。
- **架构边界与日志约定**：
  - `feature.chat.details` 不直接导入 `feature.chat.webview.workspace.editor`（通过 `AIChatScreen` 传入 `codeEditorSlot`）；`runtime.extensions.plugins.planmode` 不反向导入 `feature.chat.components`（由 `InputMenuTogglePluginRegistry` 注册状态监听并构建切换项）。
  - 新增/重写 Kiyori Kotlin 文件统一使用 `com.kiyori.platform.logging.KiyoriLogger`，同步更新 `m05b-kiyori-logger-consumers.txt`、`m05a2-semantic-consumer-imports.txt`、`critical-file-hashes.txt`、`stable-identifiers.txt`、`check_architecture_boundaries.py` 与 `test_architecture_boundaries.py`。
- **2026-12-14 深度精修补充（输入抽屉、通用右侧拉链、Diff 缩放与终端零黑闪）**：
  - 删除 `apps/android/src/main/assets/packages/plan_mode.toolpkg`，重打包 `deepsearching.toolpkg`，并在 `PackageManager` 中对 `RETIRED_PLAN_MODE_PACKAGES` 与 `.plan_mode_bundle` 后缀做启动过滤与老设备缓存清理，根除重复计划模式开关。
  - 输入框左下角模型与右下角 `Tune`/`+` 全部升级为 `KiyoriModalBottomDrawer` + `KiyoriDrawerScaffold`（模型抽屉与对话控制中心抽屉合并保留在 `AgentChatInputSection.kt` 内以遵守 `ARCH002` 继承边），去掉重复插件槽位与双重否定文案。
  - `KiyoriScrollHandle.kt` 抽出 `KiyoriLazyListScrollHandle` 与 `KiyoriScrollStateHandle`，统一接入工作台、变更、消息、审计、Diff、扩展脚本/插件及内置工具管理抽屉；「变更 / 消息 / 审计」全部支持正序/倒序切换；`FileDiffAndEditDialog` 补齐 `statusBarsPadding()` + `navigationBarsPadding()`、`UnifiedDiffViewer` 支持双指缩放字号、变更块上下跳转、自动换行与多文件切换。
  - `libraries/terminal` 子模块将滚动偏移从 `SessionManager` 的 `StateFlow<TerminalState>` 抽离至独立 `SessionScrollOffsetStore`，并将 `CanvasTerminalView` 从 `SurfaceView + RenderThread(lockCanvas + sleep)` 重构为硬件加速 VSync `View`（`onDraw` + `postInvalidateOnAnimation`）+ 幂等 setter，彻底消除滑动黑屏闪烁，并新增 `TerminalScrollHandle.kt`（右侧拉链与回到底部胶囊）及 `TerminalHome`/`SetupScreen`/`SettingsScreen`/弹窗现代 UI 精修。
- **2026-12-14 二次深度精修（计划模式自主推进 + 卡片点击修复 + 输入抽屉紧凑与模型条目加高 + 终端全页面重构）**：
  - 计划模式与目标（Goal）/任务（Tasks）三者协同升级：统一更名为「计划模式」（移除工作台“只读计划模式”和顶部未生成计划时的“计划模式（只读规划中）”常驻横幅），解除 `ToolExecutionManager` 硬性写工具拦截（回归用户工具权限唯一门禁），引导 AI 需求清晰时直接调用 `manage_conversation_plan` 建立 Goal + Tasks 并自主按步推进，仅在实质关键歧义时输出 `<planask>`。
  - 修复 `<planask>` / `<plantodo>` 选项卡片无法点击的根因：外层移除 Material 3 非点击 `Surface` 的 `.pointerInput(Unit) {}` 干扰，选项改用可交互 `Surface(selected, onClick)` + `Role.RadioButton`，解析器兼容单/双引号属性、属性标题与重复 ID 去重，草稿选择持久化至 `NativePlanModePlugin` 并发缓存，并补充「由 AI 决策继续」快捷按钮与 Robolectric Compose UI 点击回归测试。
  - `KiyoriDrawerScaffold` 新增 `compact` / `showScrollHandle` 并消除空 `footer` 24dp 死白；模型抽屉将模型条目最小高度提升至 `50dp~52dp` 并规范字号层次，收紧对话控制与附件/工具抽屉四周与区块留白。
  - `libraries/terminal` 进一步隔离 `TerminalViewportScrollOverlay` 的 `State<TerminalScrollMetrics>` 读取（杜绝滑动时重组 `TerminalHome`）、接入命令输入语法高亮与占位符、工具栏新增一键粘贴与无历史污染 `Ctrl+L` 清屏；重构 `SetupScreen`（状态筛选、全展开/收起、语义图标与胶囊徽标）及 `SettingsScreen`/SSH/镜像源/数值预设/虚拟键盘全套弹窗。
- **2026-12-14 三次深度重构（左抽屉三分类统一手势与视觉 + 计划模式继承/完成态 + 抽屉统一 0.64f + 语音晨雾白 + 对话与全局专业统计面板）**：
  - 左抽屉三分类（最近/项目/归档）共享 `UnifiedHistoryChatRow`，全部统一为 `52dp` 高、选中态左侧主色指示竖条、拖拽柄上下排序持久化（`ChatOrderMove` + 展平项目列表/归档 `displayOrder`）、右滑编辑标题、左滑删除（未锁定）与右侧拉链。
  - 计划模式开关通过 `ApiPreferences.LAST_PLAN_MODE_ENABLED` + `ChatHistoryManager.createNewChat` 继承上次对话开关；所有任务进入终态（`DONE`/`SKIPPED`）时 `ConversationWorkspaceRepository` 自动将 Goal 标为 `COMPLETED` 而不静默删除，顶部胶囊切绿色完成态并支持一键收起/清空，工作台保留记录与 `clearPlan` 一键清除。
  - 列表型底部抽屉（模型、对话控制、内置工具、附件包、对话统计、工作区文件管理器）全部统一至全局 `resolveKiyoriBottomDrawerPartialFraction`（`0.64f`，与浏览器一致）；附件宫格保留紧凑 `0.42f`；`KiyoriDrawerScaffold` 新增 `headerAction`，`ToolPromptManagerDialog` 将「管理扩展」上移释放底部 64dp 并提升行高至 `56dp`；重构 `UserPreferencesSettingsScreen`、`WorkspaceSetup`、`FileBrowser`（可点面包屑 + 搜索 + 右侧拉链 + 语义图标）、`WorkspaceManager`（`KiyoriModalBottomDrawer`）。
  - 审计右上角三点菜单升级为现代圆角卡片浮层；「消息」顶栏右侧新增搜索展开/收起（默认收起）与单对话多格式导出（MD/TXT/JSON/HTML/复制）。
  - 全屏语音页（`FloatingFullscreenScreen` / `MessageDisplay` / `GlassyChip`）升级为高对比晨雾白（浅色）与柔灰暗色（深色）自适应毛玻璃，修复 AI 回复文字看不清。
  - 重构 `ChatStatisticsSheet`（2×2 KPI + 按 Token 降序的「模块与工具 Token 占比」横向百分比条）与 `TokenUsageStatisticsScreen`/`TokenUsageStatisticsComponents`（Codex/Antigravity 风格：今日/7D/30D/全部、CNY/USD、缓存节省估算、Canvas 交互每日堆叠趋势柱图、按模型/服务商/最耗对话 Top 排行、按消耗降序模型明细），同步 `MessageDao.getAiUsageRecordsSince`、`ChatDao.getTopChatsByTokenUsage` 与 `m05a2-semantic-consumer-imports.txt`（150 生产消费者 / 230 导入）。
- **2026-12-14 四次深度重构（项目与运行环境一体化 + 去 `.operit` 配置迁移 + 消除打开工作区卡死 + 统一默认工作目录与文件管理器 AI 项目联动）**：
  - 新增唯一环境规范化模块 `com.kiyori.platform.storage.WorkspaceEnvironment` 与 `WorkspaceEnvironmentUnavailableException`：`null`/`""`/`"android"` 统一归一化为 Android 本地（`null`），明确区分 `linux`、`ssh` 与 `repo:` SAF 书签，彻底根除 `Unsupported workspace environment`。
  - `WorkspaceConfig` / `WorkspaceConfigReader` / `WorkspaceUtils` / `WorkspaceBackupManager` 与多语言文案全面迁移至 `.kiyori/config.json`（只读向后兼容旧目录 `.operit/config.json`，`stable-identifiers.txt` 同步更新 `".operit/config.json"` 计数为 3）；新建模板默认落盘于用户可见的 Android 默认工作目录（`Download/Kiyori/workspace/<name>`），不再默认隐藏至应用私有 files 目录。
  - `ChatViewModel.toggleWebView` 移除阻塞全屏的「正在打开工作区… / 正在启动本地预览服务」等待流程，0ms 即开面板；`loadWorkspaceConfiguration` 为 Linux/SSH 接入 5 秒超时与精准诊断异常；`LoadedWorkspaceConfiguration.shouldAutoStartPreviewServer` 仅对显式启用或根含 `index.html/htm` 的目录懒启动 `LocalWebServer`，普通代码目录在 `WorkspaceManager` 中直接展示内嵌 `FileBrowser` + 按需「启动预览」。
  - `ChatHistoryManager.createNewChat(projectId=...)` 与 `AgentProjectRepository.assignChatToProject` 自动将项目主目录派生为对话活动目录（保留已有同项目子目录焦点）；`ConversationPlanStore.buildPromptContext` 标注项目 `primary`/`active` 目录并注入系统提示词；`ConversationWorkbench` 合并割裂的项目/工作区双卡为一体化 `ProjectAndEnvironmentCard`（目录列表 + Android/Linux/SSH 三段环境切换 + 计划模式）；`ConversationChangesTab` 支持多目录项目切换与项目外默认工作目录直达。
  - 双向同步 `ArtifactStorageSettingsScreen`（`KiyoriArtifactStoragePolicy`）与 `KiyoriFileManagerSettingsPage`（`FileManagerPreferences`），在 `KiyoriStoragePathsPage` 合并重复的「工作区」与「AI 产物目录」区块为单一「默认工作目录（项目外对话 & AI 产物）」；在 `KiyoriFileHomePage` 新增「AI 项目」快捷区（支持多目录底抽屉直达文件管理器，无项目时自动隐藏）。
