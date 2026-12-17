# 2026-12-17 AI 对话交互精修与子智能体运行时架构升级

## 关键决策与架构事实

- **AI 首页外层手势拦截边界（`AIChatScreen.kt`）**：
  - `resolveAiChatExternalGestureBlocked` 必须同时覆盖 `chatScreenGestureConsumed`、`showChatHistorySelector`、`showAiComputer`、`showConversationDetails` 与 `showWebView`，任一覆盖层展开时即锁定外层软件首页 `HorizontalPager`，杜绝左滑误退软件首页；左抽屉遮罩层支持右向左滑动关闭抽屉。
- **AI 对话顶栏第二行、输入框左下角与统计抽屉**：
  - `ChatHeader` 与右侧 `SubagentHeaderCapsule` 统一对齐 `KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP`（32dp）、`KiyoriUiShapes.control`、18dp Material Outlined 图标与 `KiyoriSemanticTone.resolveColors()`，消除 `KiyoriIconRole.BROWSER` 误借与图标家族混用。
  - `AgentChatInputSection` 删除重复的独立思考胶囊，将模型胶囊左侧 6dp 圆点升级为 `AnimatedContent` 内联思考状态位（开启思考切换 14dp `Icons.Outlined.AutoAwesome` + 主色边框微提亮），模型名称改用 `Modifier.weight(1f, fill = false)` 彻底避免长模型名挤压右侧按钮。
  - `ChatStatisticsSheet` 抽离纯函数 `resolveChatStatsUsageView` 统一「累计 / 最近一次」KPI 与明细口径，修复暗黑模式图例色点硬编码，精简为三张卡片（次级用量与缓存细项折叠并入第 2 卡，轮次与步骤账本置底）。
- **对话详情五页签滑动与 UI 统一（`ConversationDetailsScreen.kt` 等）**：
  - 接入 `HorizontalPager(beyondViewportPageCount = 1)` 双向同步 `WorkspaceTabs`，跨成员 IO 加载严格绑定 `pagerState.settledPage`，子页 `BackHandler` 仅在活跃页启用；成员视角条与工具栏下沉各自页内并加 0.5dp 分割线；`ConversationChangesTab` 重构为懒加载 `LazyColumn` + `KiyoriLazyListScrollHandle`；`ConversationWorkbench` 经 `resolveConversationTotalTokens` 优先取供应商实报 Token。
- **子智能体系统深度改造**：
  - **Plan Mode 一致性**：移除 `SubagentDispatchPolicyResolver` 对 `parentPlanModeEnabled` 的旧版单边 `READ_ONLY` 硬降级，与 `NativePlanModePlugin` 保持同一工具权限边界。
  - **静态前缀缓存与轻量 Worker 模式**：`NativeSubagentPlugin.buildSubagentIdentityPrompt` 严格静态化（按档位/环境固定，零动态 ID/任务名/路径），动态元数据与绑定路径经 `buildSubagentContextHeader` 注入首条 User 消息头部；`before_compose_system_prompt` 为 `no_tools` 跳过全量模板、为 `read_only` / `workspace_write` 注入 `subagentLightweightWorker=true` 跳过角色卡人设与不可用扩展目录。
  - **预算、优雅收尾、防覆盖落盘与排队位次**：新增 `max_model_turns` / `max_tool_calls` / `inherit_budget`（默认 `false` 不再隐式继承创建限制），经 `filesDir/subagent_meta/<id>.json` 轻量持久化以避开 Room 迁移；接入 `EnhancedAIService` 末轮与 `max_tool_calls` 无工具优雅收尾；全链路补齐 `cache_read_tokens` / `cache_write_tokens` / `uncached_input_tokens` / `cache_hit_rate` / `avg_input_tokens_per_step` / `cost_warning`；4,000+ 字符长报告自动落盘至 `subagent_outputs/` 并保留 `last_substantive_summary` 防止短续聊覆盖；`DynamicConcurrencyGate` 暴露不可变 `SubagentConcurrencySnapshot` 与 1-based `queue_position`，并在编队页与谱系抽屉渲染「排队中 · 第 N 位」。
