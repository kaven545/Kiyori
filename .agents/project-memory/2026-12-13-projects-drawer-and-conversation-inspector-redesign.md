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
