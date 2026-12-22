# 2026-12-22 多引擎（Kiyori / Codex / DSH）架构重构与防跳动契约

## 关键事实与永久约束

1. **三时间点模型与偏好分离**：
   - `EngineBindingRepository.codexPreset` 仅初始化新 Codex 会话，普通新对话默认始终为 `kiyori`（`LocalEngineLinkStore` schema v2 迁移保留 v1 加密备份并拆分旧 `engineId=codex` 默认值）。
   - `LocalEngineLinkStore.choice(chatId)` 是下一轮发送意图，聊天 UI 只能修改当前对话 choice（已删除 `makeDefault` 布尔参数），持久默认值只在设置编辑。
   - `LocalBindingLink.actualModelId` / `effortId` 仅在收到服务端确认回执后更新，绝不覆盖用户新选择的 `choice`。
   - 显式空工具集合（`tools = emptySet()`）与显式空白补充指令（`guidanceExplicitlySet = true`）绝不被 `ifEmpty` / `ifBlank` 重填。

2. **统一工具目录与显式提供方**：
   - `EngineToolCatalog` 为 UI、指令、动态工具声明、斜杠菜单与运行期调度的唯一交集源；`EngineToolConnectionPage` 为扩展中心插件页内置入口。
   - ChatGPT 套餐通道关闭原生生图宣称；绘图与宿主搜索均须显式指定提供方（禁止猜 `*_draw` 包名或隐式跨来源回退/扣费），`web_search` 与 `web_open` 权限分离，付费 API 强制每次逐次确认。
   - `ConversationTools` 不再持全局锁跨越审批与 I/O，改为 `(runId, callId, argsDigest)` 幂等去重 + 单文件互斥锁 + 前置 `READ_ONLY` 硬拦截。

3. **压缩状态机与完整 Long 用量**：
   - `CodexCompactionCoordinator` 按 `bindingId` 排他管理手动压缩，经 `CodexEngineAdapter.executeThreadCompaction` 走 `singleSessionGate` 先挂通知、再 `thread/resume` 并等待 v2 `contextCompaction` 终态（断线/超时标 `UNVERIFIED`）。
   - `EngineUsageReport` 使用可空 `Long` 保存 `total`/`last` 及 `modelContextWindow`，`ChatStatisticsSheet` 在外置引擎下呈现 4 块专属统计且隐藏 Kiyori 本地摘要阈值控件。

4. **稳定轨迹宿主、统一抽屉高度与 DSH 闭环**：
   - `ChatTraceDrawerHostProvider` 挂在 `AIChatScreen` 顶层托管单一 `TraceTimelineDrawer` Dialog；`TraceTimelineDrawer` 统计栏固定高度保留零值等宽数字；`ToolCallPairingResolver` 按 `callId` 生成不含 `localIdx` 的稳定行键；AI 对话抽屉统一走 `KiyoriModalBottomDrawer` 共享分档高度。
   - `LocalDshClient` 提供白名单 `DshSessionTransport` 与三段独立探测，`DshSessionClient` + `DshEventReducer` + `DeepSeekHarnessAdapter` 接入 `TrustedEngineRegistry` 与 `EngineAssembly.prepareExternalTurn`。

## 适用场景

后续修改 Codex / DSH 引擎路由、动态工具、权限面板、统计抽屉、执行轨迹详情或扩展中心工具连接时，必须遵守上述边界并保持 `EngineToolCatalogTest`、`DshEventReducerTest`、`CodexDynamicToolsTest`、`CodexRpcTranscriptTest` 与 `ConversationChoiceTest` 全部通过。
