# 统一账号与智能体引擎契约

本契约定义 Kiyori 的统一账号连接目录、设备本机加密凭据边界、ChatGPT 套餐受限 Responses 协议、Room 37 引擎执行表以及独立 UID 的 Codex、Antigravity 运行时组件边界。实施进度与真机验收状态见 [统一账号与智能体引擎融合专项](../../TODO/unified_accounts_and_engines/index.md)。

## 1. 账号目录与凭据所有权

在「设置 → 我的账号」保留 Kiyori 身份摘要卡与统一分组目录，仅展示已真实接入产品能力的账号服务，不保留占位入口或隔离网页壳。根页分为「AI 与引擎」（Codex、Antigravity、DeepSeek Harness、豆包）与「应用服务」（GitHub、哔哩哔哩、Bangumi）两组，每组复用同一套分组卡片与统一账号行（40dp 语义徽标 + 精简标题/用途 + `AccountStatusPill` 彩色状态胶囊），点击直达对应独立详情页。旧版 ChatGPT 套餐授权仅在存在本机历史记录时收敛于 Codex 账号页与 `KiyoriRuntimePage` 底部，无记录时不展示；「对话引擎」保留「设置 → AI 助手 → 引擎管理」为唯一设置入口。各平台继续使用各自已有的加密凭据存储。

| 分组 | 服务 | 连接与使用范围 |
| --- | --- | --- |
| AI 与引擎 | Codex | 配套组件的官方设备码授权，支持多分区与额度查询 |
| AI 与引擎 | Antigravity | Google 网页授权、配套会话服务（`IAntigravitySession`）、真实 ACP 目录、工具审批、对话和额度 |
| AI 与引擎 | DeepSeek Harness | 受信任的本机 Host 配对、登录与官方 API 密钥投影 |
| AI 与引擎 | 豆包 | 语音转文字与文字转语音凭据 |
| 应用服务 | GitHub | 扩展市场发布、管理与通知 |
| 应用服务 | 哔哩哔哩 | 按验证后的 UID 保存与切换，驱动影音栏目与 AI 工具，见[账号契约](bilibili_account.md) |
| 应用服务 | Bangumi | 独立番剧追番收藏与进度同步 |

### 身份选择与授权生命周期

1. 账号能力由现有运行时注册、服务端目录与选中模型共同决定；未接入客户端授权的预览运行时不在账号中心展示占位入口。
2. `CodexManagedConnectionOwner` 管理本机分区目录。沿用 `engine_links/v1/managed_codex.enc` 的密钥与 AAD，单记录在首次修改时原子转换。解密失败禁止覆盖。主应用只保存分区标识、脱敏显示名、备注、工作区与授权代次等元数据。设备码只在本轮登录期间显示，官方凭据留在配套组件。
3. 默认账号仅供未选择身份的新会话使用。浏览账号、模型和强度不写入对话。确认后按分区和授权代次读目录，已有会话校验原绑定、工作区授权和线程。切换身份需新建分支，不继承原线程或工作区授权。额度不可用时不得自动轮换。工作区名取自运行时，不能按邮箱、备注或套餐名称合并身份。
4. 退出先停用本地分区，递增代次，作废对应连接与额度，再请求组件退出。未获确认保留重试入口。退出保留备注，移除删除目录记录，两者均保留历史消息。重新登录创建新分区，不自动接续旧会话。删除默认账号后不会自动选中其他已保存账号。
5. 各服务的普通浏览器、运行时授权、模型密钥和旧版套餐凭据严格隔离、互不混用。

### 原有授权与凭据存储

- **状态模型**：`com.kiyori.capability.accounts` 以独立的 `IdentityState`、`GrantState`、`AttemptState`、`HealthState`、`grantEpoch`、`tokenVersion` 描述连接状态，不把多维状态压缩为单一布尔值。
- **凭据隔离**：
  - `DeviceRegistrationStore` 使用 Android Keystore AES-256-GCM 加密每个注册记录，AAD 绑定 `(formatVersion, packageName, providerId, connectionId)`，原子落盘于 `noBackupFilesDir/connected_services/v1/`，不进入系统备份或 Room 数据库快照。
  - `GrantCoordinator` 按注册串行化刷新、撤销与 CAS 提交，不持锁发起网络 I/O；并发刷新共享同一 `Deferred`，退出立即递增 `grantEpoch` 使迟到回调失效。
  - 现有 `ModelConfigManager` 密钥配置保持原所有者；DeepSeek API 密钥投影（`DeepSeekApiProjection`）只读官方配置，不修改密钥池轮询游标，且不伪造已登录 DeepSeek 账号。
  - DeepSeek 账号登录通过 `DeepSeekAccountBridge` 对接可信本地 DSH Host，凭据停留在 Host 内；缺少受信任 Host 时如实显示 `HOST_MISSING`。

### Android 登录与可用条件

- [ChatGPT 个人或开源应用历史授权](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)使用外部浏览器、单次回环监听、PKCE、state 和 nonce，以指定签发者的 HTTPS JWKS 校验 RS256 签名与密钥 ID，并检查签发者、受众、有效期、nonce 与主体。仅用于维护已有历史对话的旧套餐凭据，在存在历史记录时从 Codex 账号页或 Kiyori 运行时详情进入；新对话必须使用 Codex 官方设备码登录。
- DeepSeek 须由用户在同一手机启动可信的 [DSH Host](https://github.com/deepseek-ai/deepseek-harness/tree/9e7a0955611d0ce6ad198b8b750cbb90ee1d120b/packages/account/deepseek-account)，在「我的账号 → DeepSeek Harness」输入 `dsh web` 给出的 `http://127.0.0.1:端口/?token=…`。启动链接与会话仅供本机配对，禁止分享。配对固定同一连接，断线后须重新配对。浏览器只打开官方 `https://platform.deepseek.com/dsh/authorize` 授权页，由 Host 管理登录回调与凭据，以远端资料确认身份。断开配对保留 Host 登录，退出会影响共用该 Host 的客户端。主应用及 Codex 配套应用均未内置 DSH。

## 2. 引擎注册、选择计划与 Room 37

- **纯函数预检与冲突隔离**：`com.kiyori.capability.engines.ResolveTurnPlan` 为无 I/O 纯函数，生产模式严格拒绝未注册引擎与非法 `(EngineId × FundingRef)` 组合（`DEEPSEEK_HARNESS` 仅允许 `HostAccount(LOCAL_DSH_HOST)`，`ANTIGRAVITY` 仅允许已验证安装且目录匹配的 `HostAccount(ACP_ANTIGRAVITY)`，跨运行时串用一律拒绝）；`TrustedEngineRegistry` 与 `RouteHandlerRegistry` 均隔离重复 `EngineId` 冲突（禁止后写覆盖）。`EffectiveFeatures` 独立判定 `visionInput`、`nativeWebSearch`、`hostWebSearch`、`nativeImageGeneration`、`hostImageGeneration` 五项谓词，空证据保持 `UNKNOWN`，绝不从视觉输入推断原生生图授权。
- **Room 37 增量表与主键内容修订 CAS**：`MIGRATION_34_35` 新增 `engine_bindings`、`engine_runs`、`engine_items`、`engine_actions`，`MIGRATION_35_36` 为 `engine_runs` 补齐 `localCommitId`/`projectionRevision`/`deliveryState` 并新增 `engine_artifacts`，`MIGRATION_36_37` 为 `messages` 与 `message_variants` 增加 `contentRevision` 并新增 `workspace_roots`、`turn_targets`、`artifact_objects`、`artifact_links`、`runtime_operations` 五张非秘密表。`RunDeliveryCoordinator` 通过 `turn_targets` 与主键 `contentRevision` CAS 写回原消息或指定非零变体（切换展示变体不劫持当前选择、手工编辑即使同前缀亦触发 `CONFLICT_SKIPPED`、旧路径多条同时间戳记录返回 `AMBIGUOUS_MESSAGE_TIMESTAMP`）；`DeliveryRecovery` 独立扫描终态 `deliveryState = 'PENDING'` 与未完成 `runtime_operations`，绝不重放付费推理。
- **统一模型目录与单层只读浏览抽屉**：`ModelDirectoryBuilder`、`ConversationChoiceWriter`、`ModelPickerReducer` 与 `RuntimeModelSheet` 统一 Agent / Classic 输入栏与 `/model` 三入口：切换标签仅改变 `browseEngine`（零持久化写入、禁止加载后自动选模）；Kiyori 新会话仅展示 API 与本地模型；Codex 新对话默认直达官方登录（`codex_managed`），仅已绑定的旧套餐 Codex 线程保留兼容继续与新建官方分支入口；付费确认与开分支在单层抽屉内完成并校验单次消费 `ChoiceConsentToken` 与 `VersionStamp` CAS。`UsagePresentationBuilder` 仅在服务端明确证明同一 `(subject, billingWorkspace, poolId, windowId)` 时去重取最新权威快照（绝不求和、绝不按邮箱合并），缺失额度保持 `null`/未知而非 `0%`。
- **统一工作区根、终端会话、受控产物导出与工具安全边界**：`WorkspaceRootRepository`、`WorkspaceAccessResolver` 与 `WorkspaceOpenCoordinator` 使用稳定随机 `rootKey`（不随顺序偏移）、最长前缀嵌套根最严边界、逐段拒绝符号链接逃逸、`chat_gallery` 独立路由及显式空根不回退；`TerminalSessionBroker` 按完整 `(chatId, bindingId, env, rootKey, mountRev, subject, epoch, sessionName)` 隔离会话、核验物理 `cwd`、拦截只读未隔离 shell 并按环境探测 `rg`；`ArtifactIndex` 与 `ArtifactTransferService` 通过 `kiyori_artifact_list/stat/view/export` 64 KiB 常量流式导出透明原件（绝不经 `paramsJson` 搬运 Data URL、支持 `CREATE_ONLY` 冲突提示与 `operationId` 幂等）；`HostToolDispatcher` 强制显式 `ToolExecutionScope`、递归/别名禁用、UTF-8 字节预算分页及 `ToolFailure` 结构化错误保留（同步校验 Brave `llm_context` 的 `maximum_number_of_tokens ∈ [1024, 32768]`）；`RuntimeSessionArbiter` 按实例强制单会话容量并允许 `stop`/`approval`/`steer` 走独立控制通道避免自死锁；`DshProtocolProfile`、`AcpPeerProfile` 与 `DelegationBoundaryGuard` 严格校验回环配对、DSH 能力分级、ACP 缺 `loadSession` 拒绝静默 `session/new` 及离线模拟跨运行时委派环路/权限/死锁边界。
- **本机映射与恢复失效**：`LocalEngineLinkStore` 在 `noBackupFilesDir/engine_links/v1/` 加密保存 `bindingId -> registrationId/remoteThreadId/workspaceGrantId` 映射；`RoomDatabaseRestoreManager` 完成数据库恢复后立即调用 `rotateRestoreGeneration()`，确保恢复的旧快照不会误连先前活动线程或复用过期授权。

在普通对话左下角点击模型胶囊。两种输入布局共用会话选择，支持在 Kiyori、Codex、Antigravity 与 DeepSeek Harness（DSH）之间切换；普通新对话默认始终由 Kiyori 执行。浏览引擎和账号不提交变更。点选模型并完成必要确认后才保存。两种输入布局的 Codex 胶囊直接显示模型和已选强度，抽屉保留引擎名称。组件忙碌、账号无授权或模型不可用时不能据此推断切换成功。Codex 下在面板内直接列出该账号所有可选模型与选中模型的合法思考强度，应用仅修改当前对话的下一轮意图，持久默认值只在「设置 → AI 助手 → 引擎管理」编辑。已绑定角色模型、群组、自动发送与语音入口不会自动转交外部引擎；顶栏第二行中间始终保留角色卡头像、名称与选择器，外部引擎仅发送用户明确同意的角色风格字段（绝不导出高级系统提示词、开场白、语音参数、私有记忆或凭据）。

- Kiyori 管理草稿、消息历史、账号、文件授权和最终展示。Codex 在配套应用内维护隔离线程，DSH 通过本机可信配对的 DSH Host（`127.0.0.1`）维护原生会话（`session/create` → `session/watch` 确认订阅 → 稳定 `requestId` 提交 `session/prompt`，断线按序列号去重并严格匹配活动回合的 `session/cancel`）。Kiyori 不会把所有本地记忆、项目、密钥或系统工具交给外部引擎；DSH 第一期不暴露 Kiyori 反向执行工具。
- 受理前检查加密选择修订（含 `choiceRevision`）、账号授权代次、会话绑定、模型目录和安装签名；已绑定对话锁定引擎、账号身份、资金来源与线程归属，下一轮发送以最新合法 `choice` 为准，仅在服务端回执后更新 `LocalBindingLink.actualModelId` / `effortId`。运行时再执行真实握手。首次发送建立绑定，续聊使用同一注册和原线程。运行时一次执行一个 Codex 会话，其他任务按顺序排队，可从抽屉切换和停止。排队期间不取得临时令牌。无法确认是否受理的请求不会自动重发。
- 旧对话切换引擎或向已有 Codex 线程新增动态工具声明时创建独立分支（缩权则原地立即拒绝旧调用）。可从空白、最近可见消息、用户提问摘录开始，正文提取复用代码围栏感知的 `VisualAnswerTextExtractor`；预览可编辑，最多 12000 字符，保留为草稿等待用户发送。文件选择、工具开关和远端线程不会继承。
- 账号显示实际归属，最近一轮和累计用量完整解析 Codex v2 `ThreadTokenUsage`（可空 `Long` 保留 `total`/`last` 及 `modelContextWindow`）。统计抽屉分四块展示（最近一次上下文估算、最近一次请求、线程累计服务端快照、压缩记录与官方用量链接），分母缺失不画环，压缩后旧值标记「压缩前」直到新快照到达。套餐剩余额度和重置时间以[官方用量页](https://chatgpt.com/settings/usage)为准。
- 「扩展 → 插件」中的「Codex 工具连接」与「Antigravity 工具连接」均为 Kiyori 宿主提供的内置桥接插件，统一归属 Kiyori 分组（卡片带内置与目标运行时桥接徽标），和普通插件共用搜索、筛选、计数和启停入口。插件页顶部采用统一的横向滑动语义胶囊条（「全部 / Kiyori / Codex / Antigravity / DSH」，带各分组计数与语义色），其中 `Codex`、`Antigravity`、`DSH` 分组严格保持纯净，仅承载各自原生插件生态（空态提供桥接设置快捷入口）。归属只决定展示，不能授予执行权限。当前 ToolPkg 属于 Kiyori；Codex 原生插件目录由 `plugin/installed`、`plugin/list`（显式 `marketplaceKinds=["local"]`）与分页 `plugin/search` 只读查询，按分区持久化白名单启停配置且安全特性始终优先生效；DSH 公开目录独立于 Host 配对只读浏览（严格区分静态审计状态），本机插件管理通过专用受限 `DshPluginTransport` 沿用固定连接与 `hostEpoch` 校验。连接偏好由加密预设持有，插件不执行脚本；停用连接只暂停宿主能力桥，不静默改变已显式确认的原生搜索或原生绘图。已有线程新增宿主工具需新开对话，撤权在分发与审批完成时重查。
- 搜索可选官方实时、官方缓存、明确指定的 Kiyori 搜索扩展或关闭。官方能力取决于模型与工作区，按实际 `webSearch` 事件报告结果。指定 URL 读取单独授权。扩展目录排除仅供 CLI 查目录的 `search` 及代理，通用扩展调用不得绕过专用提供方选择。
- Kiyori 的 [Sign in with ChatGPT 套餐通道](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)支持适用模型的图片输入，不提供托管生图。原生绘图需在插件中通过[官方设备码登录](https://developers.openai.com/codex/app-server/)同一账号和工作区，核对脱敏身份，再明确选中「Codex 原生绘图」并新建 Codex 对话。只读模式禁用绘图。开启后原生请求使用该官方账号额度，无逐张确认。应用不能通过脱敏标签证明两个登录属于同一账号。退出后旧官方线程保留本地历史，禁止切换到其他分区续聊。
- 独立 OpenAI API 仅支持明确配置的官方单密钥，绘图扩展须明确选定且通过可调用性检查。两者逐次确认，不自动切换来源。原生回执须包含有效图片结果，不能用配套应用私有路径替代。校验 MIME、像素和采样解码后原子写入会话图库，失败标记工具失败。输入附件暂存后缩放、去元数据并编码 JPEG，最多 4 张，每张原始文件 12 MiB，合计编码后 3 MiB。
- 权限策略采用精简四档单选抽屉 `CodexPermissionDrawer`（只读 `read_only` / 按需询问 `ask` 默认 / 自动审查 `auto_review` / 完全访问 `full_access` 需二次确认），只改当前对话下一轮；只读模式在所有分发之前强制拦截，宿主计费工具每次逐次确认且不复用会话批准。手动压缩由 `CodexCompactionCoordinator` 按 `bindingId` 排他调度，经 `singleSessionGate` 连接后先挂通知监听、再 `thread/resume` 加载线程与提交 `thread/compact/start` 并等待 v2 `contextCompaction` 终态（断线或超时标 `UNVERIFIED`），区分手动与自动触发，Codex 下隐藏 Kiyori 本地摘要阈值控件。
- 统一网络代理路由：主进程账号 OAuth（`OkHttpChatGptOAuthClient`）、模型目录（`ChatGptCatalogClient`）、OIDC JWKS 公钥验签（`OidcSignatures`）与独立生图（`CodexImageGeneration`）均接入 `KiyoriNetworkProxyManager.applyDynamicRoute`；隔离 UID 配套应用通过一次性管道传入的主进程认证 CONNECT 中继（`HostCodexProxyRelay`）动态查询 `KiyoriNetworkProxyManager`，优先走唯一内置 Mihomo 代理并在外部系统 VPN/PAC 接管时自动切换，不在配套应用启动第二个 Mihomo；旧版 ChatGPT 授权和 DeepSeek 官方 OAuth 使用用户选定的外部浏览器。用量页与 Codex 设备码的固定公开验证地址通过账号页的共享浏览器打开，设备码也可选择外部浏览器。

## 3. ChatGPT 套餐直连 Responses 合同

以下为传输约束。旧版套餐传输只供已绑定的历史对话继续使用。新 Codex 对话必须使用客户端独立授权。

- Rust `crates/kiyori_core/src/assistant/chatgpt_plan.rs` 与 Kotlin `ModelCapabilityProfile` / `OpenAIResponsesProvider` / `ChatGptPlanTransport` 共享同一受限规则：
  - 仅允许 OpenAI 官方 Responses 端点（`POST https://api.openai.com/v1/responses`），禁止 HTTP 重定向、自定义请求头、ToolPkg 接管与密钥池轮询。
  - 强制 `stream = true`、`store = false`、`executionPersistence = RESPONSES_AT_MOST_ONCE`、`toolDiscovery = EAGER_ONLY`，并剥离 `background`、`temperature`、`top_p`、`max_output_tokens`、`previous_response_id`、`metadata`、`user` 等禁止字段。
  - 非恢复型套餐执行使用 `transportKind = RESPONSES_CHATGPT_PLAN` 并从 `ProviderExecutionRepository.getRecoverableExecutions()` 排除，不进入背景 GET 续流。

## 4. 独立 UID Codex 运行时与受控工作区

- **模块边界**：`:agent-runtime-contract`（Android Library，含 AIDL、有界 Parcelable 和两端共用的诊断码及说明）被 `:app` 与 `:codex-runtime`（独立 `applicationId = com.kiyori.codexruntime`、独立 UID、`allowBackup = false`）共同依赖。
- **双向身份认证**：`CodexRuntimeService` 在每个 Binder 入口核验 `Binder.getCallingUid()`、预期宿主包名及真实 APK 签名证书 SHA-256 交集；`RuntimeConnector` 在绑定前核对安装状态、当前签名、签名权限和明确的服务组件，握手后校验契约主版本、运行时标识、CLI 版本和协议摘要。
- **协议与能力桥接**。RPC 默认使用 4 MiB 上限的 UTF-8 JSONL 帧，仅开启原生绘图时携带图片结果的入站 `item/completed` 通知上限为 16 MiB，优先处理中断、`turn/steer` 实时引导、审批与工具回包；出站帧具备写入 flush 完成信号与 reader/writer/EOF/close 单次断连仲裁，单个动态工具调用绑定一次性答复协调器且与展示层异常解耦，避免写盘成功后回包丢失或重复执行。配套应用按一次性认证管道下发的受限策略运行 `codex app-server` 与伴随 V8 代码宿主，不直接获得 Android 外部存储或原始 Shell，管道错误不再空吞并执行有界进程清理。创建线程时由 `EngineToolCatalog` 产出唯一可见集合并仅声明允许的 `kiyori` 命名空间动态工具（`FieldSpec` 同步驱动 Schema 范围与结构化可自纠 `INVALID_ARGUMENT` 反馈，无有效选区授权时不声明旧选区工具，支持四类扩展分页目录 `kiyori_list_extensions`、`kiyori_read_skill`、只读宿主看图 `kiyori_fs_view_image` 及长文件分段暂存事务 `kiyori_fs_write_begin/_chunk/_status/_commit/_abort` 与提交槽位原子预留），空工具集合保持为空绝不重开默认；工作区读写统一 1 MiB 上限、稳定多根 `rootId` 与严格 UTF-8 校验，完全删除提案失败后的静默 `renameTo`/`writeText` 覆盖路径，新建文件使用无占位创建意图与 `CREATE_NEW` 防覆盖并在撤销时安全删除新建文件；计划与记忆工具改为事务化/诚实返回；`ExternalEngineTurnRunner` 与 `ConversationToolsPanel` 仅选取非终态活动项、保留首次出现顺序、提供真实进展计时与 `CodexRecovery` 按锁定版 `data[].turnId + data[].item` 结构的只读分页恢复（绝不重发 `turn/start`）。
- **引擎管理、设置与对话交互统一**。「设置 → AI 助手 → 引擎管理」固定 Kiyori 首行（内置、默认、始终开启），随后展示 Codex、Antigravity 与 DeepSeek Harness（配对 / 登录 / 会话协议三段独立探测）；引擎设置可跳转至「Codex引擎连接」，官方登录后可通过 `model/list` 校验运行时与目录的模型交集，不发送推理请求，不代表额度验证；对话内精简为三张主面板（模型与思考强度 / 权限与执行策略 / 上下文与统计），共用统一分档抽屉高度；斜杠菜单在既有 `MentionSuggestionPanel` 中双分组呈现（`Kiyori · 工具与技能` + 当前外部引擎指令）；执行详情抽屉由 `AIChatScreen` 稳定层 `ChatTraceDrawerHost` 托管单 Dialog，配合固定高度等宽统计栏、`callId` 稳定行键与「有新步骤」提示胶囊根除流式跳动。

Codex 配套端先申请宿主到运行时、运行时到宿主两对管道，再创建网络对象并启动子进程。
任一步骤失败时，监督器从最后取得的资源开始逐个尝试关闭，单个关闭失败不阻断其余清理。
普通异常返回 `PROCESS_LAUNCH_FAILED`，拒绝通道不携带描述符。取消和 `Error` 在清理后继续抛出。
启动成功后，标准流泵接收运行时侧的读端和写端，
宿主侧的另两端随 `RuntimeChannel` 返回，网络对象交给活动会话管理。

### 工作区文本与回合收尾

- `kiyori_fs_read` 默认返回 LF 规范化文本，`lineEndings=raw` 保留原分隔符。空行参与行号计算。回执用 `hasUtf8Bom` 单独标明文件头，摘要覆盖原始字节。
- `kiyori_fs_edit` 对非空 `oldText` 默认要求唯一匹配。LF、CRLF 和 CR 等价计数，重叠匹配也计入。多处命中时在审批和写入前返回 `AMBIGUOUS_MATCH`、`written=false`、`matchCount`、前 20 个起始行 `matchLines` 及截断标记 `matchLinesTruncated`。仅显式设置 `requireUniqueMatch=false` 时沿用首处模式，显式 CR 或 CRLF 片段在该模式下优先精确匹配。空 `oldText` 仍表示直接替换选定行，无范围时替换全文。
- 编辑读取过的片段时，请传入 `kiyori_fs_read` 返回的 `startLine`、`endLine` 及 `digest`（作为 `expectedDigest`）。行号从 1 开始，范围含两端。`expectedStartLine` 和 `expectedEndLine` 是行号别名，同一端的值冲突时拒绝请求。摘要校验文件版本，行号限定搜索范围。旧线程若未声明行号参数，可在新旧片段中加入相同的唯一上下文，或新建对话获取当前工具声明。
- 编辑默认保留原 BOM，按被替换片段的换行顺序适配 LF 输入。整文件写入与分段写入默认按输入处理。`lineEnding` 支持 `as_input`、`preserve`、`lf` 和 `crlf`。`utf8Bom` 支持 `as_input`、`preserve`、`include` 和 `omit`。分段写入在 `begin` 固定策略，提交时重新核对基线。仅改变 BOM 也生成可撤销提案，最终文件含 BOM 不超过 1 MiB。
- Codex 已绑定远端回合且连续 45 秒没有回合进展时，宿主每 5 秒检查一次是否需要只读对账。执行宿主工具或等待审批期间暂停计时。对账沿用原消息 ID 校正已接收正文，连续两次 RPC 超时且期间没有新进展时，以 `CODEX_IDLE_STALL_TIMEOUT` 断开并保留 `UNCERTAIN`。禁止自动重发 `turn/start`。
- 外部引擎结束、取消或异常退出时统一保存尚未发布的流式正文，按实际结算状态关闭工具展示。最终回执仅引用发布端已接受的消息。

### 组件自检与故障定位

引擎管理按安装、身份、服务连接、协议握手、程序启动五步定位故障。目录、详情与连接插件共享最近一次组件检查。回到页面时在后台检查安装信息，组件被替换、禁用或签名异常时丢弃旧结果。运行时每次另行握手。账号授权、组件启动、模型目录和模型识别分别判断。账号切换会清空旧模型与思考强度。Codex 详情按模型、执行权限、补充指令、回答与追问、工作区分组，文本和路径编辑显式保存，其余选项即选即存。连接与握手分别限时 20 秒。每次检查在组件的独立目录重新运行一次 `--version`，限时 8 秒，随后以独立环境启动代码执行宿主的帮助命令，限时 5 秒，不读取账号或项目。握手能力列表中的 `code_mode_host` 表示双程序启动自检通过。旧版组件仍兼容文字对话，但会提示更新。界面显示的 CLI 版本来自组件的构建记录，只有通过启动检查才能判断本机程序可执行。

IPC 1.1 沿用 1.0 的 AIDL 与 Parcel 布局，通过 `RuntimeHello.statusCode` 返回限定的启动结果。1.0 主应用仍收到通用启动错误，1.1 主应用可连接 1.0 组件，但旧组件不提供进程退出值和本机自检入口。复制诊断只包含系统 API 级别、ABI、本端协议版本、可用的版本信息和受限错误码，不含账号、令牌、路径或进程输出。

已验证的新版组件若支持「在组件中自检」，主应用通过显式组件打开签名权限保护的检查页。此页不接受外部参数，不返回账号信息。自检通过只能说明组件内的程序能启动，返回后还需在主应用重新检查服务连接。更新应用请保留数据并使用同一来源的配套包，不需要为排查本地故障重新授权 ChatGPT。

### Antigravity 账号与配套组件

`apps/antigravity-runtime` 是 Android ARM64 配套 APK，包名 `com.kiyori.antigravityruntime`，分身使用 `.clone` 后缀。组件没有桌面入口，手机运行无需电脑、Termux 或 Ubuntu。
主应用通过显式组件名和 `com.kiyori.engine.action.BIND_ANTIGRAVITY_RUNTIME` 动作绑定 `AntigravityService`，检查应用、组件启用状态、双方签名、服务配置及宿主实际持有的签名权限。服务仅接受检查、登录、提交本次授权码、取消和退出。授权按回调 Binder 隔离，断开时回收子进程。

同进程配套服务 `AntigravitySessionService`（动作 `com.kiyori.engine.action.BIND_ANTIGRAVITY_SESSION`，受同一签名权限保护）提供有版本的 `IAntigravitySession` 合同（原有 `hello`、`probeCatalog`、`openTurn`、`closeTurn`、`stopTurn`，1.1 追加 `readQuota` 与 `openImage`，按能力位调用），与 `AntigravityService` 共用进程级租约协调器 `AntigravityCoordinator` 与本机不透明身份代际存储 `AntigravityIdentityStore`（普通复查保持代际，新登录或退出递增 `grantEpoch`）。旧版仅含 `AntigravityService` 的配套包保持账号检查可用，主应用明确区分并提示更新配套组件后使用对话功能。

身份记录按配套进程内的文件路径串行读取、初始化及更新。只有首次明确缺失才创建。
原件损坏、无法读取、进程内已见的文件消失或存在未提交的临时记录时，保留现有内容并报告失败。
登录或退出变更写入失败后，本进程不得用普通复查重新认领旧代际。
确认已退出或未登录后，先使旧授权失效，再清理冷启动验证标记。清理失败仍报告错误。
握手及目录探测无法取得有效身份时，以 `IDENTITY_UNAVAILABLE` 中止调用，不向宿主返回文件路径、原始异常或虚构的身份。
回合入口获取租约后复核登录状态、注册标识和授权代际，再打开工作目录和管道。
未取得租约返回 `RUNTIME_BUSY`，身份不可读返回 `IDENTITY_UNAVAILABLE`，未登录和代际不符分别返回
`AUTH_REQUIRED` 和 `IDENTITY_EPOCH_MISMATCH`。准入失败只释放本次回合租约，保留并行额度查询。

Antigravity 的原生工具在配套 UID 内运行，主应用仍关闭 ACP 客户端 `fs/` 与 `terminal/`。人工审查复用会话审批队列，自动模式须由 CLI 提供并确认，无限制须明确确认，原生审批仅选择唯一的 `allow_once`，不写永久规则。恢复时先核对身份、模型和思考强度，历史回放不得进入本轮消息、审批或用量。

- **新对话默认设置**　在「智能体运行时 → Antigravity」打开底部抽屉选择默认模型、思考强度和默认权限。默认模型在对话目录置顶，切换后清空旧强度。默认权限提供「人工审查」「自动审查」「无限制」。无限制须二次确认，仍受系统和宿主工具授权约束。默认设置按 Google 注册和授权代际隔离，已有对话不变。新对话及分支确认页列出实际权限。自动审查可以先保存，发消息前必须由当前 CLI 确认，未支持或未确认时提示切换。
- **连续对话**　只在一次性目录探测会话中切换模型并读取各自的 `thought_level`。成功结束且绑定、身份、工具、工作区与策略匹配时，复用原 ACP 连接，最长空闲 3 分钟。其他对话、账号操作和目录刷新可释放空闲连接，后续按原线程恢复。等待人工审批与流式进展分开计时。停止后 8 秒仍未确认则断开连接，已派发的操作保留结果待核对状态，不自动重发。
- **工具与文件**　「扩展 → 插件 → Antigravity 工具连接」默认关闭。开启后仅通过本机回环 HTTP MCP 提供所选的文件、终端、计划、记忆、指定网页和扩展。密钥只在内存和 ACP 会话参数中传递。执行时复核开关、类别、账号、全局工具权限和工作区范围。新增类别下一轮声明，撤权后拒绝旧调用。一个工具异常不会取消其他调用。终端按对话、绑定及会话名串行处理同一终端的命令和目录检查，独立名称使用不同会话。宿主看图同时检查同账号目录、所选模型与实时握手的图片输入能力。工作区编辑回执的 `lineEndingPolicy` 表示请求策略，`commitLineEndingPolicy` 表示写入已处理文本的策略。
- **原生能力**　`search_web` 和生图子代理由官方运行时执行，可消耗额度。配套包从固定终端子模块打包 ARM64 Bash，原生命令在配套 UID 内运行。自检、目录探测与正式对话共用 ACP 启动环境。系统 Shell 固定为 `/system/bin/sh`。只有验证目标和目录后才将 Bash 命令目录加入 `PATH`。账号检查的 ACP 握手行显示 Bash 可用性。Bash 链接异常不会阻止纯文本对话，不会执行未校验目录中的命令。它的私有目录与 Kiyori 工作区相互隔离。主应用按工具 ID 合并增量。输入框仅发送纯文本，长粘贴留在正文，不自动转附件。
- **统计口径**　`usage_update.used/size` 描述当前上下文。回合用量来自 `_meta.antigravity.turnUsage` 和终态 `usage`，稀疏字段按同一回合合并，以本轮开始前累计值为基准。输入含新输入、缓存读取和缓存写入，命中率为读取量占输入比例。服务端控制实际命中。流式阶段独立展示已输出字符和步骤，未上报时标明上次数据，不把字符数或回合消耗当作上下文。
- **账号额度**　账号页与「用量与上下文」消费同一登录代际的 [官方额度命令](https://antigravity.google/docs/cli/commands/usage/) 快照。对话期间面板在前台可见时每分钟检查一次，结束时主动刷新，也可手动刷新。快照复用 60 秒，读取失败保留同身份上次数据和时间，缺失窗口不推算。支持 `quota_live` 的组件允许一个 `agy usage --json` 与一个对话连接并行，不释放热连接。登录、退出和目录探测仍排他。旧组件忙碌时提示更新。
- **原生图片**　ACP 图片块、正文中的本地图片链接，以及当前会话 `brain/<sessionId>/` 内成功的原生 `read_file` 图片回执可进入会话图库。按工具 ID 合并读图事件，历史回放、失败读取和其他会话的图片不触发导入。同一轮已成功导入的路径再次出现时保留链接说明。仅在配套应用自身的用户 0 私有目录内识别 `/data/data` 与 `/data/user/0` 两种写法。配套服务仍校验活动通道、调用者、会话产物或隔离工作区边界、文件描述符与单链接常规文件。原件上限 12 MiB，宿主分块复制并核验长度、PNG/JPEG/WebP、尺寸和采样解码。链接不可读时保留文字提示。
- **复制到工作区**　图库与产物索引共用同一份生成事件。索引写入失败保留图库并标记 `ARTIFACT_INDEX_FAILED`。开启文件工具后，`kiyori_artifact_list` 的 `current_turn` 仅查本轮，`shared_with_turn` 包含同一对话此前的产物。用户要求复制时按原件 ID、工作区根和相对路径调用 `kiyori_artifact_export`，复核授权并按原始字节导出。条件覆盖要求目标仍存在且摘要相符。并发操作按操作 ID 和目标目录串行，同一操作重放时复核授权、回执和文件，无法确认时返回 `EXPORT_UNVERIFIED`，不自动追加副本。

配套服务在会话目录、通信管道或进程创建失败时释放本次租约。宿主区分会话准备、组件连接、启动和运行阶段的错误。ACP 按块读取有界 JSONL，忽略空白保活行，终态区分 `ACP_FRAME_TOO_LARGE`、`ACP_RPC_TIMEOUT`、`ACP_STREAM_EOF`。工具已派发但执行或回执转换异常时，MCP 返回 `KIYORI_TOOL_RESULT_UNCERTAIN`。仅明确尚未投递的阶段提示未发送，结果不确定时先核对操作，不自动重发或透传异常原文。

若系统返回 `BIND_RETURNED_FALSE`，主应用重新读取安装状态并释放本次连接。诊断中的 `stopped` 为绑定前后采集的系统标记，不能单独推断拒绝原因。若组件已通过身份校验且带有受保护的自检入口，绑定失败或等待连接超时后可点「启动配套组件并复查」。主应用按包名和签名权限显式打开 `RuntimeCheckActivity`。该入口仅响应配对的主应用，不接收账号数据，不出现在桌面或最近任务中。组件内部绑定成功后返回 Kiyori，主应用重新执行一次独立检查。自检不会重放登录、授权码或退出操作，也不能替代跨应用连接。
Google 官方程序在独立 UID 的免备份目录管理凭据。主应用只在本轮内存中传递授权链接和授权码，不在主应用复制 OAuth 令牌。

主应用按操作创建仅监听本机的认证 CONNECT 中继。CLI 通过代理环境变量使用该中继，单独限制 Google 登录和会话服务的 443 端口。每次连接按内置浏览器的 `BROWSER` 路由及站点直连规则解析，组件不保存代理订阅。中继以结构化 `ProxyRelayObservation` 独立统计已放行连接与异常/拒绝类别（格式异常、鉴权失败、目标受限、上游失败），不拼接歧义文本且不外显未识别目标域名；不能仅凭环境变量断定官方程序的全部请求均采用代理。
[Google 授权页面](https://developers.google.com/identity/protocols/oauth2/policies)交给外部浏览器，使用该浏览器的网络环境，无法继承应用内代理。

在仓库根目录按锁定版本准备自己使用的官方程序。只对本地验证包签名，不把官方程序或 APK 放入 Git、CI 附件或公开下载。
可用 `--archive <本地官方压缩包>` 取代 `--download`。构建前验证程序 SHA-256，构建后另查 APK 内程序。

```powershell
.\.venv\Scripts\python.exe -B tools/android/prepare_antigravity_runtime.py --download
.\gradlew.bat :antigravity-runtime:testDebugUnitTest :antigravity-runtime:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B tools/android/prepare_antigravity_runtime.py --apk build/android/antigravity-runtime/outputs/apk/debug/antigravity-runtime-debug.apk
```

1. 安装同签名的主包和组件。若曾安装签名不同的「Antigravity 验证」，需先自行卸载旧验证包，会删除该组件的本地凭据。无需卸载主应用或 Codex。
2. 在「设置 → 我的账号 → Antigravity」检查组件身份、原生版本和 ACP v1 握手。点「使用 Google 账号登录」和「打开 Google 授权网页」。选择可信的外部浏览器，完成授权后返回原弹窗，将一次性授权码粘贴回 Kiyori 并点「提交并验证」。若没有候选项，启用外部浏览器后重新检测，或自行复制授权链接到可信浏览器。
3. 官方 `login --no-browser` 只接收一次授权码。输出管道短暂中断可续读，提交后中断会独立检查状态。先用新进程执行 `login --status`，再以 `agy acp` 建立空会话。两者成功才显示已登录。退出使用官方 `logout`，并复查未登录状态。
4. 重启手机后重新进入账号页。仅在新的配套应用进程再次通过登录状态和空会话检查后，冷启动凭据才显示通过。同一进程重新检查不计入。

登录等待最长 15 分钟。「稍后继续」仅收起弹窗，「继续 Google 授权」恢复当前任务，「取消登录」终止任务。外部浏览器使用指定包打开，不更改默认浏览器。若进程被系统回收，重新进入账号页检查。授权对话框限制截屏，输入只在当前页面内存中保留。复制的授权链接属于敏感内容。排查时只分享「复制脱敏诊断」的文本，不要发送授权码、完整链接或凭据。
冷启动检查不证明令牌到期后的续期、账号额度、实际推理或多账号隔离。官方接口见 [登录命令](https://antigravity.google/docs/cli/reference/) 和 [ACP](https://antigravity.google/docs/ide/extensions/acp/)。

### 配套应用构建与使用

在项目根目录使用项目 Python 运行下列命令。可向准备脚本传入 `--archive <官方 tgz 路径>` 离线复用下载。主应用可独立构建。

```powershell
./.venv/Scripts/python.exe -B tools/android/prepare_codex_runtime.py
./gradlew.bat :codex-runtime:assembleDebug --no-daemon --console=plain
./gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

[运行时锁](../../../config/agent-runtimes/codex.lock.json)固定官方 npm Linux ARM64 musl 归档、成员与摘要。准备脚本验证归档 SHA-512、可执行文件 SHA-256 和 ELF 布局。Android 只提取符合原生库命名约定的文件。构建准备时校验原始 CLI 和伴随程序，再按锁内两个固定位置，把 CLI 查找的同目录文件名等长调整为 `libcodexcode_host.so`，不改宿主本体。配套构建复核两个产物，缺失、多余或摘要不符即终止。二进制只进入本机构建目录和配套 APK，随包保留许可与声明。

同一台 ARM64 手机使用同签名的主应用与配套应用。在「智能体运行时 → Codex」检查组件，在「我的账号 → Codex」完成设备码登录，然后进入对话选择运行时、账号来源、模型、思考强度与响应速度（标准 / 快速，按轮下发 `serviceTierForTurn`）。握手会运行版本检查。继续旧版套餐会话时通过一次性管道提供当前访问令牌，子进程按注册隔离目录并使用[受限模型提供方配置](https://developers.openai.com/siwc/token-sharing-open-source/codex-app-server)。该通道的认证 CONNECT 中继仅允许 `api.openai.com:443`。官方登录要求握手能力 `codex_managed`，使用内置 `openai` 提供方，主应用不传套餐令牌，可独立于 ChatGPT 套餐存在。由配套应用在独立 UID 的免备份目录按随机分区持有官方凭据。此通道的认证中继仅允许 `auth.openai.com`、`chatgpt.com`、`api.openai.com` 的 443 端口。Android 解析地址，子进程校验 TLS。

补充多运行时与交付契约（2026-12-23）：

- **历史套餐授权**仅服务已绑定的 Kiyori 与 Codex 会话。模型目录和执行层同时限制新建，失效后不自动切换身份。
- **单一状态投影与文件交付**：聊天输入区上方仅保留单一运行状态条（`ConversationStatusProjection`），已完成工具不参与活跃态选取，停滞计时使用单调时钟并在排队、审批和后台时暂停；验证落盘的文件改由助手消息交付条与工作台「变更」页承接，通过单次消费的 `WorkspaceOpenCoordinator` 路由，并经 `WorkspaceMutationCoordinator` 执行 SHA-256 基线校验与 BOM/CRLF 保留。
- **48 次宿主调用预算与单次终态仲裁**：分段写入按草稿预留 F/Q/E 槽位（`used + reserved + ordinaryRemaining == 48`），终态由 `RunSettlementCoordinator` 与 `RunJournal` 统一仲裁，仅允许经手动对账将 `UNCERTAIN` 推进为确定终态。
- **页面职责分离**：「我的账号 → Codex」管理设备码登录、多分区与额度，旧版套餐授权仅在存在历史记录时收纳于其底部；「我的账号 → Antigravity」以单层分组卡片区分账号状态、对话能力、可折叠的「账号与组件检查」及结构化「网络路径」，仅从聊天进入时提供「返回选择模型」；「智能体运行时」统一消费 `RuntimeStatusProjection` 按 Kiyori、Codex、Antigravity、DeepSeek Harness 的顺序展示；「Codex 工具连接」仅管理 Kiyori 宿主工具桥接开关，不影响 Codex 原生联网搜索与原生图片生成。
- **DeepSeek Harness 与 ACP v1**：DSH 对齐原生主机 `models/catalog`、`session/create`、`session/selectModel`、`session/follow`（含 `-1L` 初始空游标、`records`/`cursor`/`snapshot.assistantRevision`、缺口回补与同序号内容冲突检测）、`session/prompt`（显式 `accepted`）与日志对账；`session/capabilities` 失败仅降级 `session/list` 时必须保持 `sessionProtocolSupported = false`、`sessionTransportVerified = false`（诊断码 `SESSION_TRANSPORT_UNVERIFIED`），绝不误报会话协议就绪。通用 ACP v1 客户端（`AcpEngineAdapter`）默认关闭发布可见性（`productionVisible = false`），默认拒绝 `fs/` 与 `terminal/` 反向调用，审批仅接受显式 `kind == "allow_once"`（禁止向 `allow_always` 降级放行），并区分 `ACP_MAX_TOKENS` / `ACP_MAX_TURN_REQUESTS` 未完成终止态。
- **多来源隔离额度、两阶段提交、类型化审批与持久化交付（2026-12-23 v3 加固）**：
  - 废除全局无主 `codex_rate_limits.enc`，由 `CodexQuotaRepository` + `EncryptedQuotaStore`（`v2_quota/slot_<sha256>.enc`，AAD 绑定 `QuotaKey`）按 `(engineId, fundingKind, opaqueAccountRef, grantEpoch, restoreGeneration)` 严格隔离额度读写、合并稀疏推送、合并并发刷新并在账号退出或换代时立即 Tombstone 清除且防迟到回包复活。
  - `BindingSourceClassifier` 与纯函数 `restoreConversationChoice` 统一判定历史绑定归属，恢复 `KIYORI + chatgpt_plan` 与 `CODEX + codex_managed`（保留真实 `grantEpoch`），并隔离混合旧绑定（如 `chatgpt_plan` 混带 `managedLoginId`）禁止继续发送；`usesHostedRunner` 与 `externalChat` 不再仅凭 `bound` 误判内置直连会话。
  - `RunJournal` 按 `runId` 互斥执行两阶段提交（写候选 -> Room CAS -> 提升主槽位），写入前先校验既有 `remoteThreadId`/`remoteTurnId` 不可变与终态不可覆盖；`TurnStartCorrelator` 双通道归并 `turn/start` 响应与早到 `turn/started`；`RunDeliveryCoordinator` 在单事务内幂等写回原助手消息并保护用户手工编辑。
  - `CodexInteractionCodec` 与 `PendingInteractionStore` 按方法实现 5 类 Codex v2 服务端请求的强类型编解码与多请求排队（`commandExecution`、`fileChange`、`permissions`、`requestUserInput` 含 `isSecret` 瞬态输入、`mcpServer/elicitation` 阻断未知 Schema），严格核对 `turnId` 与 `hostEpoch`；`EngineToolCatalog` / `ConversationTools` 共享 `isDocumentationOnlyAdvice` 拒绝 `advice = true` 说明包且正确过滤 `JSONObject.NULL`。
  - `ConversationSubmitCoordinator` 统一 Agent / Classic 输入栏运行期追问（区分 `STEER_CURRENT_TURN` 与 `QUEUE_FOR_NEXT_TURN`，附件走队列，`steer` 未知/失败保留草稿绝不静默转排队，迟到成功不清空已改草稿）；`StallClockAccumulator` 使用单调 `elapsedRealtime` 并在后台/审批/排队期间准确暂停；`ArtifactReceiptRepository` 将验证落盘文件与生成图片持久化锚定至 `(chatId, messageTimestamp, variantIndex)`，跨轮次、切会话与冷重启不丢失。
- 真实设备上的进程执行、系统网络、真实账号授权、计费与覆盖升级恢复均保持 `verification_pending`，须单独验收。
