# 2026-12-20 记忆库全栈重构与人机治理闭环

## 核心经验与架构事实

1. **零 ObjectBox Schema 变更扩展治理能力**：
   - 新增的认知与治理元数据（`cog.superseded_at`、`cog.revision`、`cog.ai_enabled`、`cog.recorded_at`、`cog.origin`、`cog.evidence_ref`、`cog.project_scope`）全部复用现有 `Memory.properties`（`ToMany<MemoryProperty>`），`apps/android/objectbox-models/default.json` 必须保持零变更。
   - 提案审阅队列（`MemoryProposal`）与活动回执（`MemoryActivityEvent`）独立落在空间级原子 JSON 存储 `MemoryGovernanceStore`（`filesDir/memory_governance/<space>/governance.json`），带空间级锁与临时文件原子替换，避免改动数据库 schema。

2. **双时态历史查询与事务原子性陷阱**：
   - `MemoryRepository.runSearchMemoriesWithDebug` 同时收到 `validAtMs`（`as_of`）与 `excludeExpired = true` 时，`isExpired` / `isSuperseded` / `isUpcoming` 必须以 `validAtMs ?: nowMs` 为基准，不能写死 `nowMs`，否则历史时间切片查询会误杀已被替代的旧事实。
   - `createMemory(..., supersedesUuid)` 必须在同一数据库事务内先对旧事实执行 `applySupersessionInTx`（如非未来生效则先归档）再调用 `requireUniqueTitle`，才能原生支持“同名事实替代”且无部分成功窗口。
   - `mergeMemoriesByUuids` 必须继续使用 `store.runInTx { ... }`（而非 `callInTx`），与 `MemoryRepositoryHardeningTest` 的事务取消注入保持契约一致；且嵌入计算必须在进入 `indexLock` 和数据库事务前完成。

3. **AI 工具安全边界与预算控制**：
   - `MemoryQueryToolExecutor.resolveCallerCardId` 必须让 `ToolExecutionManager.currentToolRuntimeContext()?.callerCardId` 优先于工具显式传入的 `caller_card_id`，不一致直接拒绝并返回 `POLICY_DENIED`。
   - `query_memory` 的 `char_budget` 必须以 `MemoryQueryResultData.formatMemoryInfo` 的实际渲染长度严格打包；首条即超限时返回 `BUDGET_TOO_SMALL` 且不能污染分页 snapshot。
   - `MemoryQueryToolExecutor` 路径调用 `getMemoryNeighbors` 必须显式传 `includeArchived = false, includeAiDisabled = false`；仓储层默认保持 `true` 以兼容用户详情页与既有兼容测试。

4. **Kiyori UI 契约与自适应主从**：
   - 记忆库 UI 绝不直接调用 Material `ModalBottomSheet`、`AlertDialog` 或 `OutlinedTextField`，统一复用 `KiyoriModalBottomDrawer`、`KiyoriAlertDialog`/`KiyoriConfirmDialog`、`KiyoriCompactTextField`/`KiyoriSearchField`（受 `KiyoriBottomDrawerMigrationContractTest` 与 `KiyoriDialogAndFieldContractTest` 静态守卫）。
   - `values/memory_library.xml` 与 `values-en/memory_library.xml` 保持 100% 键集合对齐（当前 305 键）。
   - 宽屏（`>= 720dp`）在 `MemoryLibraryContent` 右栏常驻 `MemoryDetailInspectorContent`，此时 `MemoryScreen` 必须抑制模态 `MemoryInfoDialog` 以避免重复弹窗。

## 适用时机

后续修改记忆库检索、自动提取、AI 工具协议、备份导入导出或记忆库 Compose UI 时遵循上述不变量与回归守卫。
