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

### Android 登录与可用条件

- Google 使用 Credential Manager 的显式 Google 登录选项。开发者在[同一 Google Cloud 项目](https://console.cloud.google.com/auth/clients)中登记 Android 客户端（实际包名与签名证书 SHA-1）和 Web 应用客户端。测试应用须把登录者加入对应受众。使用 Android SDK 的 `apksigner verify --print-certs <apk>` 确认指纹。主包为 `com.kiyori`，不同签名、分身包分别登记。
- 本机 `local.properties` 中设置 `KIYORI_GOOGLE_SERVER_CLIENT_ID=<Web 客户端 ID>`，也可在 Gradle 命令指定 `-Pkiyori.google.serverClientId=<Web 客户端 ID>`。只需要公开 ID。禁止将客户端密钥写入 Android 工程。未配置或缺少 Google Play 服务时显示原因。登录用于本机身份识别，不授予 Gemini 额度或云备份权限。参见 [Android 登录文档](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation)。
- [ChatGPT 个人或开源应用授权](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)使用外部浏览器、单次回环监听、PKCE、state 和 nonce。仅在本次监听的 127.0.0.1 端口接收，三分钟内可取消或重试。首次必须取得签发的客户端 ID，再授权沿用原 ID 和主体。多个工作区分开保存。仅身份登录不能发起套餐推理。账号卡片以当前已保存授权为准。添加账号或重新授权时，浏览器等待和倒计时只属于这次操作，取消不会移除已有账号。已有套餐时，可直接刷新模型，重新授权须在账号管理中确认。
- 两项身份验证均以指定签发者的 HTTPS JWKS 校验 RS256 签名与密钥 ID，并检查签发者、受众、有效期、nonce 与主体。网络或签名验证失败不能建立登录。
- DeepSeek 须由用户在同一手机启动可信的 [DSH Host](https://github.com/deepseek-ai/deepseek-harness/tree/9e7a0955611d0ce6ad198b8b750cbb90ee1d120b/packages/account/deepseek-account)，在「我的账号 → DeepSeek」输入 `dsh web` 给出的 `http://127.0.0.1:端口/?token=…`。启动链接与会话仅供本机配对，禁止分享。配对固定同一连接，断线后须重新配对。浏览器只打开官方 `https://platform.deepseek.com/dsh/authorize` 授权页，由 Host 管理登录回调与凭据，以远端资料确认身份。断开配对保留 Host 登录，退出会影响共用该 Host 的客户端。主应用及 Codex 配套应用均未内置 DSH。

## 2. 引擎注册、选择计划与 Room 35

- **纯函数预检**：`com.kiyori.capability.engines.ResolveTurnPlan` 为无 I/O 纯函数，UI 选择器与发送链路共用同一决策；禁止从外部 HTTP、Intent、语音、子智能体或 `LEGACY_UNSPECIFIED` 来源调用新引擎或套餐路由。
- **Room 35 增量表**：`MIGRATION_34_35` 新增 `engine_bindings`、`engine_runs`、`engine_items`、`engine_actions` 四张非秘密表，外键级联挂接 `chats(id)`；旧聊天零回填。
- **本机映射与恢复失效**：`LocalEngineLinkStore` 在 `noBackupFilesDir/engine_links/v1/` 加密保存 `bindingId -> registrationId/remoteThreadId/workspaceGrantId` 映射；`RoomDatabaseRestoreManager` 完成数据库恢复后立即调用 `rotateRestoreGeneration()`，确保恢复的旧快照不会误连先前活动线程或复用过期授权。

在普通对话左下角点击模型胶囊。两种输入布局共用会话选择，切换到 Codex 后选择 ChatGPT 工作区、模型、推理强度、联网模式和补充指令。应用只影响本对话，显式设为默认时仅影响之后创建的合适对话。已绑定角色模型、群组、自动发送与语音入口不会自动转交 Codex。

- Kiyori 管理草稿、消息历史、账号、文件授权和最终展示。Codex 在配套应用内维护自己的线程，接收本轮输入，决定是否请求工具。Kiyori 不会把所有本地记忆、项目、密钥或系统工具交给 Codex。
- 受理前检查加密选择修订、账号授权代次、会话绑定、模型目录和安装签名。运行时再执行真实握手。首次发送建立绑定，续聊使用同一注册和原线程。运行时一次执行一个会话，其他任务按顺序排队，可从抽屉切换和停止。排队期间不取得临时令牌。无法确认是否受理的请求不会自动重发。
- 旧对话切换引擎时创建独立分支。可从空白、最近可见消息、用户提问摘录开始。预览可编辑，最多 12000 字符，保留为草稿等待用户发送。文件选择、工具开关和远端线程不会继承。
- 账号显示实际归属，最近一轮和累计用量来自线程 Token 事件。套餐剩余额度和重置时间以[官方用量页](https://chatgpt.com/settings/usage)为准。当前凭据方式无法可靠读取额度百分比。断开连接、账号变化或模型不匹配时需要用户处理。
- 联网提供关闭、缓存和实时三档。是否调用搜索由模型决定。图片经附件暂存、解码、缩小、去元数据和 JPEG 重编码后传入当前轮次，最多 4 张，每张原始文件 12 MiB，合计编码后 3 MiB。历史记录保留张数。若目录明确排除某能力则不可启用，未知能力按界面提示由用户选择，最终取决于模型和服务端。

## 3. ChatGPT 套餐直连 Responses 合同

以下为传输约束。当前普通对话的套餐入口为 Codex，未开放独立的 Kiyori 套餐直连选项。

- Rust `crates/kiyori_core/src/assistant/chatgpt_plan.rs` 与 Kotlin `ModelCapabilityProfile` / `OpenAIResponsesProvider` / `ChatGptPlanTransport` 共享同一受限规则：
  - 仅允许 OpenAI 官方 Responses 端点（`POST https://api.openai.com/v1/responses`），禁止 HTTP 重定向、自定义请求头、ToolPkg 接管与密钥池轮询。
  - 强制 `stream = true`、`store = false`、`executionPersistence = RESPONSES_AT_MOST_ONCE`、`toolDiscovery = EAGER_ONLY`，并剥离 `background`、`temperature`、`top_p`、`max_output_tokens`、`previous_response_id`、`metadata`、`user` 等禁止字段。
  - 非恢复型套餐执行使用 `transportKind = RESPONSES_CHATGPT_PLAN` 并从 `ProviderExecutionRepository.getRecoverableExecutions()` 排除，不进入背景 GET 续流。

## 4. 独立 UID Codex 运行时与受控工作区

- **模块边界**：`:agent-runtime-contract`（Android Library，含 AIDL、有界 Parcelable 和两端共用的诊断码及说明）被 `:app` 与 `:codex-runtime`（独立 `applicationId = com.kiyori.codexruntime`、独立 UID、`allowBackup = false`）共同依赖。
- **双向身份认证**：`CodexRuntimeService` 在每个 Binder 入口核验 `Binder.getCallingUid()`、预期宿主包名及真实 APK 签名证书 SHA-256 交集；`RuntimeConnector` 在绑定前核对安装状态、当前签名、签名权限和明确的服务组件，握手后校验契约主版本、运行时标识、CLI 版本和协议摘要。
- **协议与工具白名单**。RPC 使用 4 MiB 上限的 UTF-8 JSONL 帧，优先处理中断和审批。配套应用使用只读沙箱，禁用 Shell 和环境继承。不会取得原始项目目录。创建线程时在 `kiyori` 命名空间注册动态工具，旧线程如缺少声明可通过新分支启用。每次调用核对线程、轮次、唯一调用标识、参数、账号和当前会话授权，等待决定期间不阻塞协议读取。
- **项目文件**。从已绑定本机项目中选择相对路径，允许最多一小时的读取，排除凭据文件、软链、二进制与路径穿越。读取和修改建议均需匹配原始快照。抽屉展示差异，用户确认后由主应用再次检查授权和摘要、同目录原子替换、读回校验。授权有效时可撤销，磁盘已改变则拒绝覆盖。文件选择和未处理建议保留在进程内。
- **记忆**。仅允许按标题精确查找当前记忆空间内允许 AI 使用的纯文本，逐次确认，最多 3 条、每条 2000 字符。确认超时视为拒绝。
- **生图**。[套餐接口边界](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)当前未开放托管生图。使用独立的 [OpenAI 图片生成 API](https://developers.openai.com/api/docs/guides/image-generation)，需在工具区选择官方单密钥配置。每次展示完整提示词、模型、费用来源并征得确认。结果保存在本机应用私有目录，可从抽屉另存。只向线程返回执行状态。没有单密钥或取消时不调用，不自动重试。

### 组件自检与故障定位

引擎管理按安装、身份、服务连接、协议握手、程序启动五步定位故障。连接与握手分别限时 20 秒。每次检查在组件的独立目录重新运行一次 `--version`，限时 8 秒，随后以独立环境启动代码执行宿主的帮助命令，限时 5 秒，不读取账号或项目。握手能力列表中的 `code_mode_host` 表示双程序启动自检通过。旧版组件仍兼容文字对话，但会提示更新。界面显示的 CLI 版本来自组件的构建记录，只有通过启动检查才能判断本机程序可执行。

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

同一台 ARM64 手机使用同签名的主应用与配套应用。在「引擎管理」检查组件，在「我的账号」授权 ChatGPT 套餐，然后进入空白对话选择 Codex 与模型。握手会运行版本检查。通过一次性管道提供当前访问令牌，子进程按注册隔离目录并使用[受限模型提供方配置](https://developers.openai.com/siwc/token-sharing-open-source/codex-app-server)。本机临时代理仅接受经验证的 CONNECT 请求至 `api.openai.com:443`，Android 解析地址，子进程校验 TLS。真实设备上的进程执行、系统网络、计费与恢复须单独验收。
