# 2026-12-24 三运行时统一规范、左抽屉重构、审计与办公工具修复

## 学到的关键事实与决策

1. **三运行时统一身份与未来跨运行时子智能体协作预留**：
   - `RuntimeProfiles`（`RuntimeArchitecture.kt`）成为 `KIYORI` / `CODEX` / `ANTIGRAVITY` / `DEEPSEEK_HARNESS` 的单一权威元信息源，统一管理展示名、短标签、语义配色、审计 actor/eventType/payloadLabel 及协作能力声明。
   - `DelegatedTask.kt` 在既有 `DelegationBoundaryGuard` 离线安全边界之上扩展 `RuntimePeerAddress`、`CrossRuntimeCollaborationEnvelope`、`CrossRuntimeCollaborationPort` 与 `GuardedCrossRuntimeCollaborationPort`，为后续三运行时子智能体互相交流协作预留解耦、强类型的路由插槽（默认仍严格遵循离线最小权限与防环路/防死锁边界）。
   - `EngineDao.observeAllChatEngineBindings()` 以单条轻量查询替代写死的 `observeChatIdsByEngine("codex")`，覆盖全部运行时的左抽屉归属投影。
2. **对话左抽屉与顶栏 UI 规范统一**：
   - 左抽屉 `LocalChatEngineByChatId` + `LocalExternalRunningChatIds` 取代旧 `LocalCodexBoundChatIds`；顶部 `HistoryRuntimeFilterStrip` 提供横向可滚动的「全部 / Kiyori / Codex / Antigravity（按需含 DSH）」微计数筛选条，并修复筛选时头部统计口径与一键重置。
   - `UnifiedHistoryChatRow` 第一行纯粹展示对话标题与状态图标，第二行最左侧统一放置规范的 `HistoryRuntimeBadge`（Kiyori 蓝 / Codex 绿 / Antigravity 紫 / DSH 青），与时间、工作区、项目及任务进度胶囊同基线对齐。
   - `AppContent.kt` 修复 AI 对话顶栏主标题为空时出现孤立 `- ` 前缀并挤压聊天标题的显示缺陷。
3. **三运行时功能与审计一致性修复**：
   - `MessageProcessingDelegate.submitExternalEngineTurn` 补齐外部运行时首条消息自动语义标题生成（不覆盖用户手动重命名）与 `ANTIGRAVITY_*`/`ACP_*` 中文错误映射。
   - `ExternalEngineTurnRunner` 新增 `onEngineAuditEvent(engineId, ...)`、`onTurnSettled` 与 `auditedTerminalItemIds` 去重，根除 Antigravity 审计事件误记为 `CODEX_PROVIDER`/`actor=codex`、Codex 失败工具成对重复记录以及 `toolName · toolName` 重复摘要；终态写回 `ChatMessage` 真实填充 `sentAt`/`waitDurationMs`/`outputDurationMs`/`completedAt` 与已上报 token 指标并触发审计 `seal`。
   - `ConversationAuditPromptHookBridge` 启用 `preserveCompleteness = true`，防止回合完成后的 `PromptEstimateFinalizeHook` 估算事件把 `COMPLETE` 审计状态错误降级回 `IN_PROGRESS`。
   - `AcpEngineAdapter` / `AcpTools` / `AcpHostTools` 打通 ACP `plan` 与原生 `update_steps` → `EngineEvent.PlanChanged` 同步、加固 `antigravity-cli/` 私有路径脱敏，并保留已导入图片的 Markdown 图片引用 `![alt](file://$localPath)`（普通文本链接仍维持原去重契约）。
4. **Agent 工具体验修复**：
   - `ToolResponseBudget` 在超预算落盘头注明 `raw_saved=true`（提示磁盘文件为完整原始 UTF-8，避免 Agent 误将 `read_file` 的行号与 32KB 截断当成落盘文件内容）。
   - `extensions/office_suite` 的 `docx_create` Markdown 模式支持 `**加粗**`/`__加粗__`/`*斜体*`/`` `code` `` inline 解析，`tools.json` 补全 `pdf_create.cjk_font`（ReportLab 默认 `STSong-Light`）与 `pptx_create.slides` 元素几何约束说明，并同步重打 `office_suite.toolpkg`。

## 适用时机

后续扩展第四运行时、实现跨运行时子智能体协作、修改对话左抽屉或维护外部引擎审计与办公套件时，遵循上述唯一所有权与不变量。
