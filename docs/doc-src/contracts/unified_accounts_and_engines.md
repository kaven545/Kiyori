# 统一账号与智能体引擎契约

本契约定义 Kiyori 的统一账号连接目录、设备本机加密凭据边界、ChatGPT 套餐受限 Responses 协议、Room 37 引擎执行表以及独立 UID 的 Codex 运行时组件边界。实施进度与真机验收状态见 [统一账号与智能体引擎融合专项](../../TODO/unified_accounts_and_engines/index.md)。

## 1. 账号目录与凭据所有权

在「设置 → 我的账号」保留 Kiyori 身份和权益入口。首页只显示昵称、连接状态和产品数量。平台作为分组，点击产品直接进入账号列表。列表右侧的快捷操作只处理当前行，点击主体查看详情。详情页区分本机备注、授权状态、默认选择和移除。其他平台继续使用各自已有的凭据存储。

| 平台 | 产品 | 连接与使用范围 |
| --- | --- | --- |
| Google | Gemini | 独立网页空间，仅供本人浏览 |
| Google | Antigravity | 显示尚未接入，不能选择为执行引擎 |
| OpenAI | ChatGPT | 独立网页空间，不参与模型目录和计费 |
| OpenAI | Codex | 配套组件的设备码授权，可保存多个分区 |
| DeepSeek | DeepSeek Chat | 独立网页空间 |
| DeepSeek | DeepSeek Harness | 受信任的本机 Host 配对、登录和协议检查 |
| 哔哩哔哩 | 视频账号 | 按验证后的 UID 保存与切换，见[账号契约](bilibili_account.md) |

### 身份选择与授权生命周期

1. `ProductRegistry` 只定义平台、产品和入口。实际能力由现有运行时注册、服务端目录与选中模型共同决定。Google 身份验证不授予 Gemini 或 Antigravity 权限。
2. `CodexManagedConnectionOwner` 管理本机分区目录。沿用 `engine_links/v1/managed_codex.enc` 的密钥与 AAD，单记录在首次修改时原子转换。解密失败禁止覆盖。主应用只保存分区标识、脱敏显示名、备注、工作区与授权代次等元数据。设备码只在本轮登录期间显示，官方凭据留在配套组件。
3. 默认账号仅供未选择身份的新会话使用。浏览账号、模型和强度不写入对话。确认后按分区和授权代次读目录，已有会话校验原绑定、工作区授权和线程。切换身份需新建分支，不继承原线程或工作区授权。额度不可用时不得自动轮换。工作区名取自运行时，不能按邮箱、备注或套餐名称合并身份。
4. 退出先停用本地分区，递增代次，作废对应连接与额度，再请求组件退出。未获确认保留重试入口。退出保留备注，移除删除目录记录，两者均保留历史消息。重新登录创建新分区，不自动接续旧会话。删除默认账号后不会自动选中其他已保存账号。
5. `BrowserProfileManager` 将网页空间、默认空间及最近使用的空间分别记录在 Keystore 加密的 `noBackupFilesDir/accounts/web_spaces.v1`。仅在系统支持 [WebView 多配置文件](https://developer.android.com/reference/androidx/webkit/WebViewCompat#setProfile(android.webkit.WebView,java.lang.String)) 时打开。按产品与随机标识绑定 WebView，网站自行处理登录，可能拒绝嵌入式登录。空间数不代表已验证身份数。关闭页面销毁 WebView，清除时交由 [ProfileStore](https://developer.android.com/reference/androidx/webkit/ProfileStore) 删除网站数据。遇到占用时保留记录供重试，不清理普通浏览器或其他账号。重新打开已清除的记录分配全新空间。
6. 网页空间不注册宿主脚本桥、不传给模型或文件工具。网站数据由 WebView 管理，账号目录没有密码和 Cookie 副本。普通浏览器、网页空间、运行时授权、模型密钥和旧版套餐凭据不互换。

### 原有授权与凭据存储

- **状态模型**：`com.kiyori.capability.accounts` 以独立的 `IdentityState`、`GrantState`、`AttemptState`、`HealthState`、`grantEpoch`、`tokenVersion` 描述连接状态，不把多维状态压缩为单一布尔值。
- **凭据隔离**：
  - `DeviceRegistrationStore` 使用 Android Keystore AES-256-GCM 加密每个注册记录，AAD 绑定 `(formatVersion, packageName, providerId, connectionId)`，原子落盘于 `noBackupFilesDir/connected_services/v1/`，不进入系统备份或 Room 数据库快照。
  - `GrantCoordinator` 按注册串行化刷新、撤销与 CAS 提交，不持锁发起网络 I/O；并发刷新共享同一 `Deferred`，退出立即递增 `grantEpoch` 使迟到回调失效。
  - 现有 `ModelConfigManager` 密钥配置保持原所有者；DeepSeek API 密钥投影（`DeepSeekApiProjection`）只读官方配置，不修改密钥池轮询游标，且不伪造已登录 DeepSeek 账号。
  - DeepSeek 账号登录通过 `DeepSeekAccountBridge` 对接可信本地 DSH Host，凭据停留在 Host 内；缺少受信任 Host 时如实显示 `HOST_MISSING`。

### Android 登录与可用条件

- Google 使用 Credential Manager 的显式 Google 登录选项。开发者在[同一 Google Cloud 项目](https://console.cloud.google.com/auth/clients)中登记 Android 客户端（实际包名与签名证书 SHA-1）和 Web 应用客户端。测试应用须把登录者加入对应受众。使用 Android SDK 的 `apksigner verify --print-certs <apk>` 确认指纹。主包为 `com.kiyori`，不同签名、分身包分别登记。
- 本机 `local.properties` 中设置 `KIYORI_GOOGLE_SERVER_CLIENT_ID=<Web 客户端 ID>`，也可在 Gradle 命令指定 `-Pkiyori.google.serverClientId=<Web 客户端 ID>`。只需要公开 ID。禁止将客户端密钥写入 Android 工程。未配置或缺少 Google Play 服务时显示原因。登录用于本机身份识别，不授予 Gemini 额度或云备份权限。参见 [Android 登录文档](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation)。
- [ChatGPT 个人或开源应用授权](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)使用外部浏览器、单次回环监听、PKCE、state 和 nonce。仅在本次监听的 127.0.0.1 端口接收，三分钟内可取消或重试。首次必须取得签发的客户端 ID，再授权沿用原 ID 和主体。多个工作区分开保存。仅身份登录不能发起套餐推理。账号卡片以当前已保存授权为准。添加账号或重新授权时，浏览器等待和倒计时只属于这次操作，取消不会移除已有账号。已有套餐时，可直接刷新模型，重新授权须在账号管理中确认。
- 两项身份验证均以指定签发者的 HTTPS JWKS 校验 RS256 签名与密钥 ID，并检查签发者、受众、有效期、nonce 与主体。网络或签名验证失败不能建立登录。
- DeepSeek 须由用户在同一手机启动可信的 [DSH Host](https://github.com/deepseek-ai/deepseek-harness/tree/9e7a0955611d0ce6ad198b8b750cbb90ee1d120b/packages/account/deepseek-account)，在「我的账号 → DeepSeek Harness」输入 `dsh web` 给出的 `http://127.0.0.1:端口/?token=…`。启动链接与会话仅供本机配对，禁止分享。配对固定同一连接，断线后须重新配对。浏览器只打开官方 `https://platform.deepseek.com/dsh/authorize` 授权页，由 Host 管理登录回调与凭据，以远端资料确认身份。断开配对保留 Host 登录，退出会影响共用该 Host 的客户端。主应用及 Codex 配套应用均未内置 DSH。

## 2. 引擎注册、选择计划与 Room 37

- **纯函数预检与冲突隔离**：`com.kiyori.capability.engines.ResolveTurnPlan` 为无 I/O 纯函数，生产模式严格拒绝未注册引擎与非法 `(EngineId × FundingRef)` 组合（含预览预留的 `Antigravity`）；`TrustedEngineRegistry` 与 `RouteHandlerRegistry` 均隔离重复 `EngineId` 冲突（禁止后写覆盖）。`EffectiveFeatures` 独立判定 `visionInput`、`nativeWebSearch`、`hostWebSearch`、`nativeImageGeneration`、`hostImageGeneration` 五项谓词，空证据保持 `UNKNOWN`，绝不从视觉输入推断原生生图授权。
- **Room 37 增量表与主键内容修订 CAS**：`MIGRATION_34_35` 新增 `engine_bindings`、`engine_runs`、`engine_items`、`engine_actions`，`MIGRATION_35_36` 为 `engine_runs` 补齐 `localCommitId`/`projectionRevision`/`deliveryState` 并新增 `engine_artifacts`，`MIGRATION_36_37` 为 `messages` 与 `message_variants` 增加 `contentRevision` 并新增 `workspace_roots`、`turn_targets`、`artifact_objects`、`artifact_links`、`runtime_operations` 五张非秘密表。`RunDeliveryCoordinator` 通过 `turn_targets` 与主键 `contentRevision` CAS 写回原消息或指定非零变体（切换展示变体不劫持当前选择、手工编辑即使同前缀亦触发 `CONFLICT_SKIPPED`、旧路径多条同时间戳记录返回 `AMBIGUOUS_MESSAGE_TIMESTAMP`）；`DeliveryRecovery` 独立扫描终态 `deliveryState = 'PENDING'` 与未完成 `runtime_operations`，绝不重放付费推理。
- **统一模型目录与单层只读浏览抽屉**：`ModelDirectoryBuilder`、`ConversationChoiceWriter`、`ModelPickerReducer` 与 `RuntimeModelSheet` 统一 Agent / Classic 输入栏与 `/model` 三入口：切换标签仅改变 `browseEngine`（零持久化写入、禁止加载后自动选模）；Kiyori 新会话仅展示 API 与本地模型；Codex 新对话默认直达官方登录（`codex_managed`），仅已绑定的旧套餐 Codex 线程保留兼容继续与新建官方分支入口；付费确认与开分支在单层抽屉内完成并校验单次消费 `ChoiceConsentToken` 与 `VersionStamp` CAS。`UsagePresentationBuilder` 仅在服务端明确证明同一 `(subject, billingWorkspace, poolId, windowId)` 时去重取最新权威快照（绝不求和、绝不按邮箱合并），缺失额度保持 `null`/未知而非 `0%`。
- **统一工作区根、终端会话、受控产物导出与工具安全边界**：`WorkspaceRootRepository`、`WorkspaceAccessResolver` 与 `WorkspaceOpenCoordinator` 使用稳定随机 `rootKey`（不随顺序偏移）、最长前缀嵌套根最严边界、逐段拒绝符号链接逃逸、`chat_gallery` 独立路由及显式空根不回退；`TerminalSessionBroker` 按完整 `(chatId, bindingId, env, rootKey, mountRev, subject, epoch)` 隔离会话、核验物理 `cwd`、拦截只读未隔离 shell 并按环境探测 `rg`；`ArtifactIndex` 与 `ArtifactTransferService` 通过 `kiyori_artifact_list/stat/view/export` 64 KiB 常量流式导出透明原件（绝不经 `paramsJson` 搬运 Data URL、支持 `CREATE_ONLY` 冲突提示与 `operationId` 幂等）；`HostToolDispatcher` 强制显式 `ToolExecutionScope`、递归/别名禁用、UTF-8 字节预算分页及 `ToolFailure` 结构化错误保留（同步校验 Brave `llm_context` 的 `maximum_number_of_tokens ∈ [1024, 32768]`）；`RuntimeSessionArbiter` 按实例强制单会话容量并允许 `stop`/`approval`/`steer` 走独立控制通道避免自死锁；`DshProtocolProfile`、`AcpPeerProfile` 与 `DelegationBoundaryGuard` 严格校验回环配对、DSH 能力分级、ACP 缺 `loadSession` 拒绝静默 `session/new` 及离线模拟跨运行时委派环路/权限/死锁边界。
- **本机映射与恢复失效**：`LocalEngineLinkStore` 在 `noBackupFilesDir/engine_links/v1/` 加密保存 `bindingId -> registrationId/remoteThreadId/workspaceGrantId` 映射；`RoomDatabaseRestoreManager` 完成数据库恢复后立即调用 `rotateRestoreGeneration()`，确保恢复的旧快照不会误连先前活动线程或复用过期授权。

在普通对话左下角点击模型胶囊。两种输入布局共用会话选择，支持在 Kiyori、Codex 与 DeepSeek Harness（DSH）之间切换；普通新对话默认始终由 Kiyori 执行。浏览引擎和账号不提交变更。点选模型并完成必要确认后才保存。两种输入布局的 Codex 胶囊直接显示模型和已选强度，抽屉保留引擎名称。组件忙碌、账号无授权或模型不可用时不能据此推断切换成功。Codex 下在面板内直接列出该账号所有可选模型与选中模型的合法思考强度，应用仅修改当前对话的下一轮意图，持久默认值只在「设置 → AI 助手 → 引擎管理」编辑。已绑定角色模型、群组、自动发送与语音入口不会自动转交外部引擎；顶栏第二行中间始终保留角色卡头像、名称与选择器，外部引擎仅发送用户明确同意的角色风格字段（绝不导出高级系统提示词、开场白、语音参数、私有记忆或凭据）。

- Kiyori 管理草稿、消息历史、账号、文件授权和最终展示。Codex 在配套应用内维护隔离线程，DSH 通过本机可信配对的 DSH Host（`127.0.0.1`）维护原生会话（`session/create` → `session/watch` 确认订阅 → 稳定 `requestId` 提交 `session/prompt`，断线按序列号去重并严格匹配活动回合的 `session/cancel`）。Kiyori 不会把所有本地记忆、项目、密钥或系统工具交给外部引擎；DSH 第一期不暴露 Kiyori 反向执行工具。
- 受理前检查加密选择修订（含 `choiceRevision`）、账号授权代次、会话绑定、模型目录和安装签名；已绑定对话锁定引擎、账号身份、资金来源与线程归属，下一轮发送以最新合法 `choice` 为准，仅在服务端回执后更新 `LocalBindingLink.actualModelId` / `effortId`。运行时再执行真实握手。首次发送建立绑定，续聊使用同一注册和原线程。运行时一次执行一个 Codex 会话，其他任务按顺序排队，可从抽屉切换和停止。排队期间不取得临时令牌。无法确认是否受理的请求不会自动重发。
- 旧对话切换引擎或向已有 Codex 线程新增动态工具声明时创建独立分支（缩权则原地立即拒绝旧调用）。可从空白、最近可见消息、用户提问摘录开始，正文提取复用代码围栏感知的 `VisualAnswerTextExtractor`；预览可编辑，最多 12000 字符，保留为草稿等待用户发送。文件选择、工具开关和远端线程不会继承。
- 账号显示实际归属，最近一轮和累计用量完整解析 Codex v2 `ThreadTokenUsage`（可空 `Long` 保留 `total`/`last` 及 `modelContextWindow`）。统计抽屉分四块展示（最近一次上下文估算、最近一次请求、线程累计服务端快照、压缩记录与官方用量链接），分母缺失不画环，压缩后旧值标记「压缩前」直到新快照到达。套餐剩余额度和重置时间以[官方用量页](https://chatgpt.com/settings/usage)为准。
- 「扩展 → 插件 → Codex引擎连接」是内置插件，归属 Kiyori 分类（副标题标明“提供给 Codex”），和普通插件共用搜索、筛选、计数和启停入口。插件页先按「全部 / Kiyori / Codex / DSH」归属筛选，再叠加分类、搜索与启用状态。归属只决定展示，不能授予执行权限。当前 ToolPkg 属于 Kiyori；Codex 原生插件目录由 `plugin/installed`、`plugin/list`（显式 `marketplaceKinds=["local"]`）与分页 `plugin/search` 只读查询，按分区持久化白名单启停配置且安全特性始终优先生效；DSH 公开目录独立于 Host 配对只读浏览（严格区分静态审计状态），本机插件管理通过专用受限 `DshPluginTransport` 沿用固定连接与 `hostEpoch` 校验。连接偏好由加密预设持有，插件不执行脚本；停用连接只暂停宿主能力桥，不静默改变已显式确认的原生搜索或原生绘图。已有线程新增宿主工具需新开对话，撤权在分发与审批完成时重查。
- 搜索可选官方实时、官方缓存、明确指定的 Kiyori 搜索扩展或关闭。官方能力取决于模型与工作区，按实际 `webSearch` 事件报告结果。指定 URL 读取单独授权。扩展目录排除仅供 CLI 查目录的 `search` 及代理，通用扩展调用不得绕过专用提供方选择。
- Kiyori 的 [Sign in with ChatGPT 套餐通道](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)支持适用模型的图片输入，不提供托管生图。原生绘图需在插件中通过[官方设备码登录](https://developers.openai.com/codex/app-server/)同一账号和工作区，核对脱敏身份，再明确选中「Codex 原生绘图」并新建 Codex 对话。只读模式禁用绘图。开启后原生请求使用该官方账号额度，无逐张确认。应用不能通过脱敏标签证明两个登录属于同一账号。退出后旧官方线程保留本地历史，禁止切换到其他分区续聊。
- 独立 OpenAI API 仅支持明确配置的官方单密钥，绘图扩展须明确选定且通过可调用性检查。两者逐次确认，不自动切换来源。原生回执须包含有效图片结果，不能用配套应用私有路径替代。校验 MIME、像素和采样解码后原子写入会话图库，失败标记工具失败。输入附件暂存后缩放、去元数据并编码 JPEG，最多 4 张，每张原始文件 12 MiB，合计编码后 3 MiB。
- 权限策略采用精简四档单选抽屉 `CodexPermissionDrawer`（只读 `read_only` / 按需询问 `ask` 默认 / 自动审查 `auto_review` / 完全访问 `full_access` 需二次确认），只改当前对话下一轮；只读模式在所有分发之前强制拦截，宿主计费工具每次逐次确认且不复用会话批准。手动压缩由 `CodexCompactionCoordinator` 按 `bindingId` 排他调度，经 `singleSessionGate` 连接后先挂通知监听、再 `thread/resume` 加载线程与提交 `thread/compact/start` 并等待 v2 `contextCompaction` 终态（断线或超时标 `UNVERIFIED`），区分手动与自动触发，Codex 下隐藏 Kiyori 本地摘要阈值控件。
- 统一网络代理路由：主进程账号 OAuth（`OkHttpChatGptOAuthClient`）、模型目录（`ChatGptCatalogClient`）、OIDC JWKS 公钥验签（`OidcSignatures`）与独立生图（`CodexImageGeneration`）均接入 `KiyoriNetworkProxyManager.applyDynamicRoute`；隔离 UID 配套应用通过一次性管道传入的主进程认证 CONNECT 中继（`HostCodexProxyRelay`）动态查询 `KiyoriNetworkProxyManager`，优先走唯一内置 Mihomo 代理并在外部系统 VPN/PAC 接管时自动切换，不在配套应用启动第二个 Mihomo；ChatGPT 登录授权与用量页在内置代理活跃时默认使用 Kiyori 共享浏览器打开，并保留外部浏览器切换入口。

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
- **引擎管理、设置与对话交互统一**。「设置 → AI 助手 → 引擎管理」固定 Kiyori 首行（内置、默认、始终开启），随后展示 Codex 与 DeepSeek Harness（配对 / 登录 / 会话协议三段独立探测）；引擎设置可跳转至「Codex引擎连接」，官方登录后可通过 `model/list` 校验运行时与目录的模型交集，不发送推理请求，不代表额度验证；对话内精简为三张主面板（模型与思考强度 / 权限与执行策略 / 上下文与统计），共用统一分档抽屉高度；斜杠菜单在既有 `MentionSuggestionPanel` 中双分组呈现（`Kiyori · 工具与技能` + 当前外部引擎指令）；执行详情抽屉由 `AIChatScreen` 稳定层 `ChatTraceDrawerHost` 托管单 Dialog，配合固定高度等宽统计栏、`callId` 稳定行键与「有新步骤」提示胶囊根除流式跳动。

### 组件自检与故障定位

引擎管理按安装、身份、服务连接、协议握手、程序启动五步定位故障。目录、详情与连接插件共享最近一次组件检查。回到页面时在后台检查安装信息，组件被替换、禁用或签名异常时丢弃旧结果。运行时每次另行握手。账号授权、组件启动、模型目录和模型识别分别判断。账号切换会清空旧模型与思考强度。Codex 详情按模型、执行权限、补充指令、回答与追问、工作区分组，文本和路径编辑显式保存，其余选项即选即存。连接与握手分别限时 20 秒。每次检查在组件的独立目录重新运行一次 `--version`，限时 8 秒，随后以独立环境启动代码执行宿主的帮助命令，限时 5 秒，不读取账号或项目。握手能力列表中的 `code_mode_host` 表示双程序启动自检通过。旧版组件仍兼容文字对话，但会提示更新。界面显示的 CLI 版本来自组件的构建记录，只有通过启动检查才能判断本机程序可执行。

IPC 1.1 沿用 1.0 的 AIDL 与 Parcel 布局，通过 `RuntimeHello.statusCode` 返回限定的启动结果。1.0 主应用仍收到通用启动错误，1.1 主应用可连接 1.0 组件，但旧组件不提供进程退出值和本机自检入口。复制诊断只包含系统 API 级别、ABI、本端协议版本、可用的版本信息和受限错误码，不含账号、令牌、路径或进程输出。

已验证的新版组件若支持「在组件中自检」，主应用通过显式组件打开签名权限保护的检查页。此页不接受外部参数，不返回账号信息。自检通过只能说明组件内的程序能启动，返回后还需在主应用重新检查服务连接。更新应用请保留数据并使用同一来源的配套包，不需要为排查本地故障重新授权 ChatGPT。

### 配套应用构建与使用

在项目根目录使用项目 Python 运行下列命令。可向准备脚本传入 `--archive <官方 tgz 路径>` 离线复用下载。主应用可独立构建。

```powershell
./.venv/Scripts/python.exe -B tools/android/prepare_codex_runtime.py
./gradlew.bat :codex-runtime:assembleDebug --no-daemon --console=plain
./gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

[运行时锁](../../../config/agent-runtimes/codex.lock.json)固定官方 npm Linux ARM64 musl 归档、成员与摘要。准备脚本验证归档 SHA-512、可执行文件 SHA-256 和 ELF 布局。Android 只提取符合原生库命名约定的文件。构建准备时校验原始 CLI 和伴随程序，再按锁内两个固定位置，把 CLI 查找的同目录文件名等长调整为 `libcodexcode_host.so`，不改宿主本体。配套构建复核两个产物，缺失、多余或摘要不符即终止。二进制只进入本机构建目录和配套 APK，随包保留许可与声明。

同一台 ARM64 手机使用同签名的主应用与配套应用。在「智能体运行时 → Codex」检查组件，在「我的账号 → OpenAI → Codex」完成设备码登录，然后进入对话选择运行时、账号来源、模型、思考强度与响应速度（标准 / 快速，按轮下发 `serviceTierForTurn`）。握手会运行版本检查。继续旧版套餐会话时通过一次性管道提供当前访问令牌，子进程按注册隔离目录并使用[受限模型提供方配置](https://developers.openai.com/siwc/token-sharing-open-source/codex-app-server)。该通道的认证 CONNECT 中继仅允许 `api.openai.com:443`。官方登录要求握手能力 `codex_managed`，使用内置 `openai` 提供方，主应用不传套餐令牌，可独立于 ChatGPT 套餐存在。由配套应用在独立 UID 的免备份目录按随机分区持有官方凭据。此通道的认证中继仅允许 `auth.openai.com`、`chatgpt.com`、`api.openai.com` 的 443 端口。Android 解析地址，子进程校验 TLS。

补充多运行时与交付契约（2026-12-23）：

- **历史套餐授权**仅服务已绑定的 Kiyori 与 Codex 会话。模型目录和执行层同时限制新建，失效后不自动切换身份。
- **单一状态投影与文件交付**：聊天输入区上方仅保留单一运行状态条（`ConversationStatusProjection`），已完成工具不参与活跃态选取，停滞计时使用单调时钟并在排队、审批和后台时暂停；验证落盘的文件改由助手消息交付条与工作台「变更」页承接，通过单次消费的 `WorkspaceOpenCoordinator` 路由，并经 `WorkspaceMutationCoordinator` 执行 SHA-256 基线校验与 BOM/CRLF 保留。
- **48 次宿主调用预算与单次终态仲裁**：分段写入按草稿预留 F/Q/E 槽位（`used + reserved + ordinaryRemaining == 48`），终态由 `RunSettlementCoordinator` 与 `RunJournal` 统一仲裁，仅允许经手动对账将 `UNCERTAIN` 推进为确定终态。
- **页面职责分离**：「我的账号 → OpenAI → Codex」管理设备码登录及额度，旧授权独立保留；「智能体运行时」仅作为运行时目录（Kiyori、Codex、DeepSeek Harness）；「Codex 工具连接」仅管理 Kiyori 宿主工具桥接开关，不影响 Codex 原生联网搜索与原生图片生成。
- **DeepSeek Harness 与 ACP v1**：DSH 对齐原生主机 `models/catalog`、`session/create`、`session/selectModel`、`session/follow`（含 `-1L` 初始空游标、`records`/`cursor`/`snapshot.assistantRevision`、缺口回补与同序号内容冲突检测）、`session/prompt`（显式 `accepted`）与日志对账；`session/capabilities` 失败仅降级 `session/list` 时必须保持 `sessionProtocolSupported = false`、`sessionTransportVerified = false`（诊断码 `SESSION_TRANSPORT_UNVERIFIED`），绝不误报会话协议就绪。通用 ACP v1 客户端（`AcpEngineAdapter`）默认关闭发布可见性（`productionVisible = false`），默认拒绝 `fs/` 与 `terminal/` 反向调用，审批仅接受显式 `kind == "allow_once"`（禁止向 `allow_always` 降级放行），并区分 `ACP_MAX_TOKENS` / `ACP_MAX_TURN_REQUESTS` 未完成终止态。
- **多来源隔离额度、两阶段提交、类型化审批与持久化交付（2026-12-23 v3 加固）**：
  - 废除全局无主 `codex_rate_limits.enc`，由 `CodexQuotaRepository` + `EncryptedQuotaStore`（`v2_quota/slot_<sha256>.enc`，AAD 绑定 `QuotaKey`）按 `(engineId, fundingKind, opaqueAccountRef, grantEpoch, restoreGeneration)` 严格隔离额度读写、合并稀疏推送、合并并发刷新并在账号退出或换代时立即 Tombstone 清除且防迟到回包复活。
  - `BindingSourceClassifier` 与纯函数 `restoreConversationChoice` 统一判定历史绑定归属，恢复 `KIYORI + chatgpt_plan` 与 `CODEX + codex_managed`（保留真实 `grantEpoch`），并隔离混合旧绑定（如 `chatgpt_plan` 混带 `managedLoginId`）禁止继续发送；`usesHostedRunner` 与 `externalChat` 不再仅凭 `bound` 误判内置直连会话。
  - `RunJournal` 按 `runId` 互斥执行两阶段提交（写候选 -> Room CAS -> 提升主槽位），写入前先校验既有 `remoteThreadId`/`remoteTurnId` 不可变与终态不可覆盖；`TurnStartCorrelator` 双通道归并 `turn/start` 响应与早到 `turn/started`；`RunDeliveryCoordinator` 在单事务内幂等写回原助手消息并保护用户手工编辑。
  - `CodexInteractionCodec` 与 `PendingInteractionStore` 按方法实现 5 类 Codex v2 服务端请求的强类型编解码与多请求排队（`commandExecution`、`fileChange`、`permissions`、`requestUserInput` 含 `isSecret` 瞬态输入、`mcpServer/elicitation` 阻断未知 Schema），严格核对 `turnId` 与 `hostEpoch`；`EngineToolCatalog` / `ConversationTools` 共享 `isDocumentationOnlyAdvice` 拒绝 `advice = true` 说明包且正确过滤 `JSONObject.NULL`。
  - `ConversationSubmitCoordinator` 统一 Agent / Classic 输入栏运行期追问（区分 `STEER_CURRENT_TURN` 与 `QUEUE_FOR_NEXT_TURN`，附件走队列，`steer` 未知/失败保留草稿绝不静默转排队，迟到成功不清空已改草稿）；`StallClockAccumulator` 使用单调 `elapsedRealtime` 并在后台/审批/排队期间准确暂停；`ArtifactReceiptRepository` 将验证落盘文件与生成图片持久化锚定至 `(chatId, messageTimestamp, variantIndex)`，跨轮次、切会话与冷重启不丢失。
- 真实设备上的进程执行、系统网络、真实账号授权、计费与覆盖升级恢复均保持 `verification_pending`，须单独验收。
