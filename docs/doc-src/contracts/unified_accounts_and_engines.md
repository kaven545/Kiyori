# 统一账号与智能体引擎契约

本契约定义 Kiyori 的统一账号连接目录、设备本机加密凭据边界、ChatGPT 套餐受限 Responses 协议、Room 35 引擎执行表以及独立 UID 的 Codex 运行时组件边界。实施进度与真机验收状态见 [统一账号与智能体引擎融合专项](../../TODO/unified_accounts_and_engines/index.md)。

## 1. 账号目录与凭据所有权

- **范围**：设置「我的账号」在 Kiyori 身份摘要卡下方依次展示「AI 与云服务」（Google、ChatGPT、DeepSeek，固定顺序）与「第三方账号连接」（GitHub、哔哩哔哩、豆包、Bangumi，保持原有顺序与状态所有者）。
- **状态模型**：`com.kiyori.capability.accounts` 以独立的 `IdentityState`、`GrantState`、`AttemptState`、`HealthState`、`grantEpoch`、`tokenVersion` 描述连接状态，不把多维状态压缩为单一布尔值。
- **凭据隔离**：
  - `DeviceRegistrationStore` 使用 Android Keystore AES-256-GCM 加密每个注册记录，AAD 绑定 `(formatVersion, packageName, providerId, connectionId)`，原子落盘于 `noBackupFilesDir/connected_services/v1/`，不进入系统备份或 Room 数据库快照。
  - `GrantCoordinator` 按注册串行化刷新、撤销与 CAS 提交，不持锁发起网络 I/O；并发刷新共享同一 `Deferred`，退出立即递增 `grantEpoch` 使迟到回调失效。
  - 现有 `ModelConfigManager` 密钥配置保持原所有者；DeepSeek API 密钥投影（`DeepSeekApiProjection`）只读官方配置，不修改密钥池轮询游标，且不伪造已登录 DeepSeek 账号。
  - DeepSeek 账号登录通过 `DeepSeekAccountBridge` 对接可信本地 DSH Host，凭据停留在 Host 内；缺少受信任 Host 时如实显示 `HOST_MISSING`。

## 2. 引擎注册、选择计划与 Room 35

- **纯函数预检**：`com.kiyori.capability.engines.ResolveTurnPlan` 为无 I/O 纯函数，UI 选择器与发送链路共用同一决策；禁止从外部 HTTP、Intent、语音、子智能体或 `LEGACY_UNSPECIFIED` 来源调用新引擎或套餐路由。
- **Room 35 增量表**：`MIGRATION_34_35` 新增 `engine_bindings`、`engine_runs`、`engine_items`、`engine_actions` 四张非秘密表，外键级联挂接 `chats(id)`；旧聊天零回填。
- **本机映射与恢复失效**：`LocalEngineLinkStore` 在 `noBackupFilesDir/engine_links/v1/` 加密保存 `bindingId -> registrationId/remoteThreadId/workspaceGrantId` 映射；`RoomDatabaseRestoreManager` 完成数据库恢复后立即调用 `rotateRestoreGeneration()`，确保恢复的旧快照不会误连先前活动线程或复用过期授权。

## 3. ChatGPT 套餐直连 Responses 合同

- Rust `crates/kiyori_core/src/assistant/chatgpt_plan.rs` 与 Kotlin `ModelCapabilityProfile` / `OpenAIResponsesProvider` / `ChatGptPlanTransport` 共享同一受限规则：
  - 仅允许 OpenAI 官方 Responses 端点（`POST https://api.openai.com/v1/responses`），禁止 HTTP 重定向、自定义请求头、ToolPkg 接管与密钥池轮询。
  - 强制 `stream = true`、`store = false`、`executionPersistence = RESPONSES_AT_MOST_ONCE`、`toolDiscovery = EAGER_ONLY`，并剥离 `background`、`temperature`、`top_p`、`max_output_tokens`、`previous_response_id`、`metadata`、`user` 等禁止字段。
  - 非恢复型套餐执行使用 `transportKind = RESPONSES_CHATGPT_PLAN` 并从 `ProviderExecutionRepository.getRecoverableExecutions()` 排除，不进入背景 GET 续流。

## 4. 独立 UID Codex 运行时与受控工作区

- **模块边界**：`:agent-runtime-contract`（Android Library，仅含 AIDL 与有界 Parcelable）被 `:app` 与 `:codex-runtime`（独立 `applicationId = com.kiyori.codexruntime`、独立 UID、`allowBackup = false`）共同依赖。
- **双向身份认证**：`CodexRuntimeService` 在每个 Binder 入口核验 `Binder.getCallingUid()`、预期宿主包名及真实 APK 签名证书 SHA-256 交集；`RuntimeConnector` 在绑定前同样校验签名证书与契约主版本。
- **协议与工具白名单**：`CodexRpcPeer` 采用字节缓冲 UTF-8 JSONL 帧（4 MiB 上限）与高优先级中断/审批写队列；`EngineToolBroker` 仅允许 `kiyori_list_selection`、`kiyori_read_selection`、`kiyori_propose_patch`、`kiyori_get_patch_status` 四项工具，绑定显式 `WorkspaceGrantStore` 快照（排除 `.env`/`.git`/`.codex`/软链/二进制与路径穿越）；`PatchProposalRepository` 仅在主应用内由用户显式批准后校验 SHA-256 基线并原子写回。
