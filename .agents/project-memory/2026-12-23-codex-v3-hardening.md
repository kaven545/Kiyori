# 2026-12-23 Codex v3 全面加固与稳定性事实

## 学到的关键事实与决策

1. **多来源额度绝对隔离（S01/S02）**：严禁任何无主全局缓存（旧 `codex_rate_limits.enc` 已在 `EncryptedQuotaStore` 与 `LocalEngineLinkStore` 永久清理并返回 `null`）。所有额度读写必须通过 `CodexQuotaRepository` 按 `QuotaKey(engineId, fundingKind, opaqueAccountRef, grantEpoch, restoreGeneration)` 索引，AAD 绑定密文槽位 `v2_quota/slot_<sha256>.enc`。`ChatGptConnectionOwner`（通过 `EngineAssembly` 观察 `directory.chatGpt`）与 `CodexManagedConnectionOwner` 退出或轮换 `grantEpoch` 时必须立即触发 `quotaRepository.revoke(...)`。
2. **绑定恢复与托管判断（S03/S04/S08）**：`bound` 不等于 `usesHostedRunner`。`KIYORI + chatgpt_plan` 虽已绑定但仍走内置 Kiyori 引擎；`EngineModelPanel` 和 `AIChatScreen` 必须以 `execution.usesHostedRunner` 区分外部托管与内置直连。`BindingSourceClassifier` 隔离 `chatgpt_plan` 混带 `managedLoginId` 的历史脏绑定，禁止继续发送。
3. **Room 36 与持久化文件交付（S06/S07/S16）**：Room 已从 35 升至 36（`AppDatabase.MIGRATION_35_36`），为 `engine_runs` 新增 `localCommitId` / `projectionRevision` / `deliveryState`，并新增 `engine_artifacts` 表（唯一索引 `(runId, actionKey, ordinal)`，按 `(chatId, messageTimestamp, variantIndex)` 查询）。设备本地路径信息留在 `noBackupFilesDir/engine_links/v2_artifacts/` 加密槽位并绑定 `restoreGeneration`。测试构造 `EngineBindingEntity` 时需先插入 `ChatEntity` 以满足外键约束。
4. **Codex/DSH/ACP 协议底线（S05/S12/S14/S15）**：
   - Kotlin KDoc 中避免出现 `item/*`，嵌套 `/*` 会触发未闭合注释语法错误。
   - `CodexInteractionCodec` 要求 `item/...` 类请求携带非空且匹配 `activeTurnId` 的 `turnId`；`mcpServer/elicitation` 允许 `turnId = null` 但遇到未知 Schema 必须阻断。
   - `AcpEngineAdapter` 审批只匹配 `kind == "allow_once"`，绝不放宽为 `startsWith("allow")` 或静默授予 `allow_always`。
   - `LocalDshClient` 在 `session/capabilities` 失败时即使 `session/list` 可达，也必须保持 `sessionProtocolSupported = false`、`sessionTransportVerified = false`（`SESSION_TRANSPORT_UNVERIFIED`）。
5. **运行期追问与单调停滞计时（S10/S11）**：`ConversationSubmitCoordinator` 统一 Agent / Classic 两种输入栏，区分 `STEER_CURRENT_TURN` 与 `QUEUE_FOR_NEXT_TURN`，`steer` 超时/失败一律保留草稿且绝不静默转排队。`StallClockAccumulator` 仅用 `SystemClock.elapsedRealtime()` 与 `lastMeaningfulProgressElapsedMs` 差值，并在后台/排队/审批期间暂停。

## 适用时机

后续修改 Codex/DSH/ACP 协议层、账号额度展示、聊天输入框追问、Room 引擎表迁移或文件交付卡片时遵循以上所有权与隔离边界。
