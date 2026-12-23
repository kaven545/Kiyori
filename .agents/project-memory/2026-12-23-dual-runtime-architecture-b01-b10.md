# 2026-12-23 Kiyori 与 Codex 双运行时深度重构（B01–B10）

## 学到的关键事实与决策

1. **Room 36 → 37 增量表与主键内容修订 CAS（B01 / B09）**：
   - `AppDatabase.CURRENT_SCHEMA_VERSION` 升至 `37`（`MIGRATION_36_37`），为 `messages` 与 `message_variants` 新增 `contentRevision`（同步更新 `ChatContentDao` 的 `MESSAGE_CONTENT_ROW_QUERY` 与 `MESSAGE_VARIANT_CONTENT_ROW_QUERY` 列投影），并新增 `workspace_roots`、`turn_targets`、`artifact_objects`、`artifact_links`、`runtime_operations` 五张非秘密表。
   - `RunDeliveryCoordinator` 通过 `TurnTargetEntity` + `contentRevision` CAS 写回指定 `messageId`/`variantId`：用户切换变体时仅更新原变体而不劫持当前视图，手工编辑（即使保持相同前缀）递增 `contentRevision` 并安全记为 `CONFLICT_SKIPPED`，旧路径多条同时间戳记录拒绝猜测（`AMBIGUOUS_MESSAGE_TIMESTAMP`）。
   - `DeliveryRecovery` 独立扫描终态 `deliveryState = 'PENDING'` 与待办 `runtime_operations`，闭合终态落库后被杀的恢复窗口。
   - `ExternalEngineTurnRunner` 与 `EngineAssembly` 已消除所有硬编码 `variantIndex = 0`，真实透传 `assistantMessage.selectedVariantIndex`。
2. **严格注册表与统一单层只读浏览选择器（B01–B04）**：
   - `ResolveTurnPlan` 生产默认 `allowTestAdapters = false`，严格拦截未注册引擎与 `EngineId.ANTIGRAVITY`；`TrustedEngineRegistry` 与 `RouteHandlerRegistry` 均隔离重复 `EngineId` 冲突。
   - `CodexConnectionPlugin.nativeImages` 强制要求独立正向 `nativeImageCapabilityProven`，禁止由视觉输入推导原生生图授权。
   - `EngineModelPanel` 彻底移除切标签自动 `applyChoice` 与目录加载后自动选中（零写入浏览），取消 Kiyori 与 Codex 两层来源切换：**Kiyori 标签页纯粹展示自有 API 与本地模型（不混入 Codex 模型与「官方登录 / ChatGPT 套餐」内容，仅已绑定旧直连会话保留只读兼容横幅）**，Codex 新对话默认直达官方登录（旧套餐 Codex 线程保留兼容继续与新建官方分支入口），顶部提供 `Kiyori | Codex | DSH | Antigravity` 四标签（Antigravity 为预览预留），付费确认与开分支改为单层内联复核页（`RuntimeModelSheet` + `ModelPickerReducer`）。
   - `RuntimeArchitecture.kt` 提供单一权威 `RuntimeStatusProjection` 与 `WorkspaceFileId`（`kiyori://workspace/<rootKey>/<relPath>` 与 `<rootKey>:<relPath>` 解码），由 `EngineManagementPage`、`CodexSettingsPage`、`DshRuntimePage`、`KiyoriRuntimePage` 与 `EngineModelPanel` 统一消费。
   - `EngineAssembly` 已将 `WorkspaceRootRepository`、`WorkspaceAccessResolver`、`ArtifactIndex`、`ArtifactTransferService`、`TerminalSessionBroker`、`RuntimeSessionArbiter` 与启动期 `DeliveryRecovery` 全部实接线至 `ConversationTools`（含 `kiyori_artifact_list/stat/view/export`）、`ExternalEngineTurnRunner`（`TurnTargetEntity` + 生图自动入库）与 `KiyoriApp` 的 `WorkspaceOpenCoordinator`；`HostCallBudget` 升级至 `STANDARD_LIMIT = 256`（含连续 5 次相同失败循环守卫）；`DshGatewayTransport` 与 `DshJournalCodec` 对齐官方 `request.content`、`selected` 复合对象与 `/api/remote.mux` 帧契约。
   - `UsagePresentationBuilder` 仅在服务端明确证明同 `(subject, workspace, poolId, windowId)` 时去重取最新权威快照（绝不求和或按邮箱合并），缺失额度保持 `null`（不显示 `0%`）。
3. **统一工作区、终端会话、受控产物导出与工具准入（B05–B08）**：
   - `WorkspaceRootRepository` + `WorkspaceAccessResolver` + `WorkspaceOpenCoordinator` 使用稳定 `rootKey`、最长前缀嵌套只读边界、逐段防符号链接逃逸、`chat_gallery` 独立路由及显式空根不回退。
   - `TerminalSessionBroker` 按完整 `(chatId, bindingId, env, rootKey, mountRev, subject, epoch)` 隔离会话，拒绝创建失败后盲发与只读未隔离 shell，按环境探测 `rg`。
   - `ArtifactIndex` + `ArtifactTransferService` + `kiyori_artifact_list/stat/view/export` 实现 64 KiB 原字节流式透明 PNG 导出与 `operationId` 幂等，根治百万字符 Data URL 超限问题。
   - `HostToolDispatcher` + `ToolFailure` + `BraveLlmContextValidator`（同步更新 `extensions/brave_search.ts` 与 `assets/packages/brave_search.js` 校验 `maximum_number_of_tokens ∈ [1024, 32768]`）保留结构化 HTTP/attempts 错误并执行 UTF-8 字节预算分页。
4. **会话容量仲裁与未来协议边界（B09–B10）**：
   - `RuntimeSessionArbiter` 按实例限制 `maxCapacity = 1` 并支持控制通道免排队直达（`stop`/`approval`/`steer` 无自死锁）与停止超时污染隔离。
   - `DshProtocolProfile`、`AcpPeerProfile`（修复 `AcpEngineAdapter` 缺 `loadSession` 时误调 `session/new`）与 `DelegationBoundaryGuard` 落盘 DSH 能力分级、ACP 续接策略与离线跨运行时委派安全边界。

## 适用时机

后续修改多引擎模型抽屉、Room 37 引擎表、工作区/终端/产物工具或 DSH/ACP/跨运行时协作时遵循上述唯一所有权与不变量。
