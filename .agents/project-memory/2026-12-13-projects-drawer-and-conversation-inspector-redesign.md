# 2026-12-13 对话抽屉（对话/项目）与三页签对话工作台架构重构（Room v31）

## 关键决策与事实

- **五实体正交模型（Room v31，`ConversationWorkspaceRepository` 为唯一状态所有者）**：
  - **对话（`chats`）**：无论是否绑定项目，均显示在左抽屉「对话」列表中；已绑定项目的对话展示项目色标、工作区环境与任务进度徽标。
  - **工作区（`chats.workspace` + `chats.workspaceEnv`）**：运行环境（Android 本地 / Linux 终端 / 远程 `repo:...`），绑定在单个对话而非项目上；一个环境可承载多个项目目录。
  - **项目（`agent_projects` + `agent_project_folders` + `agent_project_chats`）**：每个项目强制绑定 1..24 个规范化绝对路径（以 `/` 开头、禁止 `..` 与控制字符），支持在左抽屉直接新建、编辑、删除（绝不删磁盘真实文件夹；默认保留对话、可选勾选同时删除未锁定对话）以及项目下新建/删除对话。
  - **目标（`chat_goals`）**：参考 Codex Goal，每个对话至多绑定 1 个目标（`ACTIVE` / `COMPLETED` / `PAUSED`），可由用户或 AI 设定。
  - **任务（`chat_tasks`）**：仅绑定单个对话（`PENDING` / `IN_PROGRESS` / `DONE` / `BLOCKED` / `SKIPPED`，最多 40 项），由 AI 通过内置工具 `manage_conversation_plan`（严格绑定 `ArtifactStorageAccess.currentChatId()`，未显式覆盖时默认放行）自主规划并更新状态。
- **两层扁平交互界面与零遗留入口**：
  - 左抽屉（`ChatHistorySelector` + `ChatHistoryProjectDrawer.kt`）提供「对话 / 项目」双模式切换，内置多目录可视化选择器（`FileBrowser`）与手输绝对路径。
  - 主聊天页顶栏下方挂载 `ChatPlanProgressCapsule`，仅在当前对话存在目标或任务时显示。
  - 顶栏最右侧图标严格绑定当前对话，采用方案 A 三页签「工作台 / 消息 / 审计」（`ConversationDetailsScreen` + `ConversationWorkbench.kt`）；彻底移除独立项目中心、`Screen.Projects` / `Screen.ProjectDetails` / `Screen.TaskDetails`、`NavItem.Projects`、`main.projects` / `native.projects`、4 步任务向导、资料对照与手工审批流。
- **架构边界与日志约定**：
  - `feature.chat.components` 与 `feature.chat.details` 禁止跨切片互引（`ARCH002`）。
  - 新增/重写 Kiyori Kotlin 文件统一使用 `com.kiyori.platform.logging.KiyoriLogger`，并同步登记至 `config/architecture/m05b-kiyori-logger-consumers.txt`、`check_architecture_boundaries.py` 与 `test_architecture_boundaries.py`。
  - 修改 `AppDatabase.kt` 或 `KiyoriApp.kt` 后同步更新 `critical-file-hashes.txt`、`stable-identifiers.txt` 与 `m04-root-sha256.txt`。
