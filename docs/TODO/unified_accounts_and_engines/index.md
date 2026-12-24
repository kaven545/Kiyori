---
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
last_updated: 2026-12-24
---

# 统一账号与智能体引擎融合专项

## 2026-12-24 Antigravity 原生图片导入与并发工具诊断

以 `7b8ce923d` 为双包回滚点。复核原生读图成功但正文引用失败、后续产物列表为空及多项工具同时失败的记录。沿现有只读描述符、会话图库、产物索引与授权导出路径修复，不放宽私有目录或代理范围，不重发未知状态的调用。验收覆盖路径别名、会话隔离、分片链接、原字节导出、并发与中断，执行定向 JVM 测试、文档检查和双包构建核验。真机复测单独记证。

- 记录同时出现两种 Android 用户 0 私有路径。旧实现要求传入路径与规范路径逐字相同，且未处理成功的原生 `read_file` 图片回执。现在仅映射本应用受信根，按当前会话和工具 ID 识别产物，核验原始字节后进入图库和索引。MCP 根据实际声明提示工作区、报告、Linux 终端和跨轮导出用法。
- 修正并发注册同一目录时根 ID 竞争、相同操作 ID 向不同位置重复发布、条件覆盖误建文件和回读未核实仍报成功。重建索引后按授权和持久回执核验原目标。原图已进入图库但索引写入失败时保留独立诊断。
- Windows JDK 27 对照起点与本轮 `AcpStdioTransport.readMessage`，在内存中读取单个 JSONL 对象并解析 JSON。预热后交替采样 9 组，合成 572,000 和 3,900,000 字节字段的每帧中位耗时分别由 23.4 降至 12.5 毫秒、148.6 降至 79.2 毫秒。该数据不包含 Binder、网络和设备解码耗时。
- 2026-12-24 定向 JVM 测试主应用 83 项、配套组件 20 项通过，无跳过。覆盖拆分链接、当前会话读图、JPEG 原件、七个并发 MCP 请求中单项故障隔离、工作区根注册竞争、Room 回执恢复和拒绝覆盖。双包 Debug 构建、V2 同签名、16 KiB ZIP 对齐、ZIP 完整性、DEX 特征及配套 CLI 与 Bash 校验通过。主包 SHA-256 前 12 位为 `85215d353240`，配套包为 `d2e2c7333dbe`。
- `verification_pending` 保留 ARM64 真机双包覆盖、真实生图与跨 UID 读取、下一轮授权导出及摘要比对、网页访问与大图和终端混合调用。原记录缺少当时的进程及连接日志，不能据此认定七项失败由某一工具或内存不足引起。未修改原生网络白名单或安装可选依赖。

## 2026-12-24 Antigravity 多模型首轮启动失败

双包更新后多个模型首轮均报 `ENGINE_TURN_FAILED`。以 `57c13900f` 为双包回滚点，单独检查 ACP 启动、Bash 命令可用性、配套服务资源释放与安全错误传递。验收覆盖工具目录不可用时的正式会话、自检与对话环境一致、错误回执脱敏、定向测试与双包核验。保留账号、工作区和消息，不自动重发。

- 已确认旧版 `installShellLink` 位于正式会话启动路径，任一校验失败会阻止启动。账号握手与目录探测当时不走这段代码。组件返回的 `PROCESS_LAUNCH_FAILED` 又会被宿主改写为通用失败。
- 本地对照旧、新代码，在 Bash 缺失及命令目录存在未授权文件两种条件下，旧版均未到达进程创建，新版均可启动测试子进程，不将异常目录加入 PATH。单独验证新链接、升级后旧链接及拒绝外部目录。Windows 官方 CLI 1.6.3 通过 Kiyori ACP 向 `claude-sonnet-5-5` 发送合成问候，收到正文和两次统计事件。
- 定向 JVM 测试主应用 101 项、配套 19 项通过，无跳过。故障注入覆盖自检和正式 ACP、错误分类、回执脱敏及无自动重发。原手机的底层错误已被旧版遮蔽，仍需双包覆盖后在「我的账号 → Antigravity」核对 ACP 与 Bash 两项，再验证原模型及另一模型首轮回复和连续对话，保留 `verification_pending`。

## 2026-12-24 Antigravity 对话统计、默认权限与并发工具

起点及双包回滚点为 `9868f60f9`。按当前账号和授权代际核对用量快照、额度读取与连接复用，修复终端并发、图片展示和附件错误提示。运行时设置用共享抽屉选择模型、思考强度和三档权限，扩大权限须明确确认。保持主应用与配套组件的文件和凭据隔离，不重发未知状态的请求。

验收覆盖稀疏与重复统计、跨账号隔离、并发命令、审批、权限与模型切换。执行定向 JVM 测试、文档检查、双包构建和 APK 核验，手机现场与真实服务单独记证。

Windows 官方 CLI 1.6.3 实测（合成输入，无用户文件或真实工作区写入）：

- 同一 ACP 连接的纯文本首轮在正文前上报初始占用，输出完成才报告实际占用，后续短轮次仅在末尾上报。独立 `agy usage --json` 在对话中返回两组四个额度窗口。`gemini-helium` 两次模拟 MCP 调用被 CLI 串行派发，未复现手机上的七项同时失败。
- 本轮 Kiyori ACP 编译代码直连同版本 CLI，人工、自动审查各三轮，每组仅首轮调用一次模拟计划工具，后两轮复述及计算结果正确。自动审查首轮上下文 25,225、消耗 50,372，三轮累计 102,932。后两轮缓存读取分别为 0 和 24,140 / 26,303。不能由单次命中推断稳定提升。
- 手机记录中的附件会被纯文本准入拒绝，旧提示误指 Codex。已确认宿主视觉能力写死、终端分区忽略会话名、同终端命令与目录探测可重叠、MCP 子任务异常可能取消同一轮其他调用。记录不足以认定七项失败的唯一原因。网络白名单未放宽。

本轮验收记录（`verification_pending`）：

- `:app:testDebugUnitTest` 定向 99 项及 `:antigravity-runtime:testDebugUnitTest` 18 项全部通过，无跳过。覆盖发送前取消、停止未获确认、同一终端排队、额度租约、同一连接连续对话、稀疏用量及 320dp 抽屉选择、大字号滚动、深色模式和权限确认。
- 串行构建两个 Debug APK，验签通过且证书一致。ZIP 完整性与 DEX 特征核对通过，配套包内 CLI 匹配锁定值，Bash 与固定子模块文件一致。主包 SHA-256 前 12 位 `577b246e311d`，配套包 `461e11b66ac9`。
- 真机需成对更新两包。打开用量抽屉跨分钟连续对话，核对额度时间、上下文上报、热连接和授权代际隔离。核对原生 Bash、图片读取、同终端并发、长粘贴及停止后续聊。复现异常时仅记录脱敏错误码和阶段，不自动重放有副作用的工具。

## 2026-12-24 Antigravity 连续对话、原生工具与用量

起点与成对回滚点为 `9843878d0`。先核对 ACP 审批、模型确认和会话生命周期，再接通原生搜索、生图与按回合去重的用量记录。配套包通过追加接口按账号代际查询额度，保留旧接口和 Parcel 布局。最后统一设置与抽屉，DSH 排在 Antigravity 后。不改账号凭据、手机文件或终端授权，不自动重发消息。

验收覆盖人工审查、自动模式能力、无限制确认、取消和跨会话隔离，重复用量快照、额度零值、缓存读写、工具结果、连续两轮与历史回放。运行定向 JVM 测试、文档检查和双包构建，真机及服务端缓存命中另验。

- 已实现独立的「Antigravity 工具连接」，默认关闭。复用受控工具目录与审批，按会话、授权代际与开关限制 HTTP MCP 的调用。账号页、运行时页及对话抽屉共用额度查询与模型能力。此前按纯文本策略直接拒绝工具的路径已从 Antigravity 生产会话移除。
- Windows 官方 CLI 1.6.2 实测同一 ACP 会话的多轮回复、原生联网搜索、图片子代理及 JPEG 产物，另测本机 HTTP MCP、明确拒绝后的终止、按模型切换思考选项和分组额度。观察到缓存读取与终态重复的回合快照。账户数据、原始会话和图片不入库。
- 用主应用编译产物直连 Windows CLI，限定为单个测试计划工具。人工模式两轮和自动模式三轮均只调用一次，后续正确复述返回值。自动模式第二轮缓存读取为 0，第三轮命中 45,604 / 45,815 个输入 token。仅记录实际回报，不能承诺服务端命中。
- 2026-12-24 定向 JVM 回归通过，主应用 66 项、配套包 16 项。覆盖 MCP 鉴权拒绝后连接隔离、撤销、审批等待与跨会话拒绝、逐模型选项、快照去重、图片路径约束。两份 Debug APK 的构建、签名一致性、包名、版本、DEX 接线和内嵌 CLI 校验通过。主应用 SHA-256 为 `6cf5260a7777c6fde339e746c5a503660f400071acbad205db5d7376fb15921b`，配套包为 `8655b57e3230fe7523a3c92799cf71eb1ee7cffbe41109a849a140361ca49eea`。
- `verification_pending` 包括 Android ARM64 CLI 1.6.3 同签名双包升级、实际网络路由、权限弹窗与中断、进程回收后恢复、跨 UID 图片回传、手机缓存命中和额度刷新。Windows 实测、JVM 与 APK 校验各自独立。

## 2026-12-24 Antigravity 正式对话引擎集成（B0–B6）

起点 `1fe60fccd`。结合用户真机 4/4 登录与冷启动正向截图证据及源码审阅，完成 Antigravity 作为第四独立智能体引擎的端到端接入（`:app`、`:agent-runtime-contract` 与 `:antigravity-runtime` 均保持 `0.1.0 / 1`）：

1. **ACP 协议与网络中继根因修复（B0–B1）**：
   - 修复 `AcpSessionClient.parsePermissionRequest` 缺失 `kind` 时默认补 `allow_once` 的缺陷，严格拒绝缺失 `kind` 与重复 `optionId`；扩展 `parseConfigOptions` 支持 ACP v1 分组选项（`SessionConfigSelectGroup`）并新增 `resumeSession` 支持。
   - 强化 `LiveAcpSession` 明确阶段状态机（`OPENING → INITIALIZING → LOAD_REPLAY → CONFIGURING → PROMPT_ACTIVE → CANCELLING → SETTLED → CLOSED`）：`session/load` 回放更新严格隔离不泄漏至当前回合、发送 `session/prompt` 前严格回读确认 `model` 与 `thought_level`（不符即 0 prompt 中止）、真实暴露 `SessionIdentity` 且不再伪造 `remoteTurnId = runId`、首版 `L1_TEXT_ONLY` 自动按 `reject_once`/`cancelled` 拦截非授权 CLI 权限请求。
   - 重构 `HostRuntimeProxyRelay` 为结构化 `ProxyRelayObservation` 与 `ProxyRelayFailureCategory`（独立区分请求格式、鉴权失败、目标受限、上游失败），消除成功与失败拼接歧义并严格隐藏未授权外部域名。
2. **配套会话服务与排他协调器（B2）**：
   - 在 `:agent-runtime-contract` 保持 `IAntigravityRuntime` 原样兼容，新增有版本 `IAntigravitySession.aidl` 及 `AntigravitySessionParcels`（`hello`、`probeCatalog`、`openTurn`、`closeTurn`、`stopTurn`、`AntigravityCatalogCodec`）。
   - 在 `:antigravity-runtime` 新增 `AntigravityCoordinator`（`AntigravityService` 与 `AntigravitySessionService` 共用唯一排他租约）、`AntigravityIdentityStore`（免备份目录持久化不透明 `installationId` / `registrationId` / 单调 `grantEpoch`，普通复查不变、退出/新登录递增）、`AntigravityStdioPump`（PFD 双向流 + 有界脱敏 stderr + 客户端死亡回收）与 `AntigravitySessionService`（按绑定隔离空工作区，同签名 UID 校验）。
3. **宿主连接、身份归属、执行路由与账本闭合（B3–B4）**：
   - 新增 `ConnectionProvider.ANTIGRAVITY` 并接入 `ConnectionDirectory` / `DefaultConnectionDirectory`；修复 `PrepareTurnUseCase` 按 `FundingRef.HostAccount.runtime` 分派 DSH 与 Antigravity；收紧 `ResolveTurnPlan`、`BindingSourceClassifier` 与 `restoreConversationChoice` 严格隔离跨运行时资金来源并校验目录模型。
   - 新增 `AntigravityRuntimeConnector` 与 `AntigravityEngineAdapter` 并注册进 `TrustedEngineRegistry` 与 `ConversationRouteResolver`；`RunJournal` 新增 `markRunningSessionCorrelated`（保留 Codex 强校验同时支持 ACP 会话级关联）；`ExternalEngineTurnRunner` 接入 `RuntimeSessionArbiter` 独立排队、修正 `EngineAssembly.syncThreadLifecycle` / `reconcileChatStatus` 引擎分派，消除非 Codex 串调。
4. **账号详情页、模型抽屉与全入口体验重构（B5）**：
   - 重构 `AntigravityAccountPage`：分离账号状态与「对话能力」、仅聊天来源显示「返回选择模型」、默认折叠「账号与组件检查」（区分 `3 项通过 · 冷启动待复查` 与失败态）与结构化「网络路径」、底部「退出登录」增加运行中任务防护。
   - 以 `AntigravityUnifiedModelPanel` 替换预览卡片：支持只读浏览、准确区分旧配套包/未登录/加载中/空目录/可用模型、单层内联首次确认与已有历史新建分支（空白/最近/提取问题 + 可编辑草稿）、动态 `thought_level` 选择；统一 Agent / Classic 与 `/model` 斜杠抽屉锁定及排队限制（`ConversationEditBlockReason`），补齐模型胶囊 `RocketLaunch` 图标、`ChatStatisticsSheet` 与 `ConversationStatusProjection` 的 Antigravity 展示及 `EngineManagementPage` 的统一 `RuntimeStatusProjection.projectAntigravity`。

### 本轮验证与候选包（2026-12-24）

- 单元测试：`:antigravity-runtime:testDebugUnitTest`（2 类 15 例）+ `:app:testDebugUnitTest` 定向 14 类 65 例（含 `AcpTranscriptTest`、`AntigravityIntegrationTest`、`AntigravityBindingTest`、`AntigravityAccountTest`、`ResolveTurnPlanTest`、`ProductionRegistrationMatrixTest`、`RuntimeArchitectureAndWiringTest`、`ModelPickerReducerTest`、`RuntimeSessionArbiterTest`、`RunSettlementAndRouteTest`、`ExternalEngineTurnRunnerTest` 等），合计 **16 类 80 例，0 失败 / 0 错误 / 0 跳过**。
- 串行双包 Debug 构建与二进制校验：`:antigravity-runtime:assembleDebug`、`prepare_antigravity_runtime.py --apk`（内置 CLI 1.6.3 SHA-256 与锁文件一致）与 `:app:assembleDebug`（含单启动器、脚本代理与播放器校验）全部通过。
- `verification_pending`：真机同签名双包覆盖安装、旧配套包兼容降级提示、真实 Google 账号拉取 1.6.3 实际模型目录与 `thought_level`、真机首轮真实推理、第二轮 `session/load` 不重复历史验证、生成中停止与断网待核对恢复、切换账号隔离、320/360/412dp/大字体/深浅色与 TalkBack 无障碍验收。

| 2026-12-24 Antigravity 正式集成 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 584064326 | `20dd84fd92992e70685b57e9db70982408eed599c8a42372a03d790763e48c1b` |
| antigravity-runtime-debug.apk | 90145274 | `a9ddcf62ecf2c14c83d93a674bdbd719917bf33d628d86ed731f1bf56ef12492` |

## 2026-12-24 默认浏览器与账号登录返回

- 用户反馈已进入等待 Google 授权阶段。手机将 Kiyori 设为默认浏览器时，系统选择器未显示候选项，尚未验证此次授权码交换。
- 主应用改为从通用 HTTPS 处理器中列出外部浏览器，过滤自己和分身。优先显示支持 Custom Tabs 的浏览器，点选后明确指定包。没有候选时可以重新检测，Google 授权另提供用户主动复制敏感链接的入口。该步骤不修改手机默认应用。
- Antigravity 在弹窗收起后保持当前登录任务。外部网页使用所选浏览器网络，配套组件通过宿主的浏览器路由中继交换凭据。账号页保留运行时自检、错误提示与脱敏诊断，不接入对话执行。
- ARM64 配套包与上一轮一致，SHA-256 为 `1ae9000371df42336c7fd179bdc8108158f77c55ff2f2ceecb074b0a1be7e1d9`。核验 13 项测试、APK 中的 CLI 哈希、包名、无桌面入口、签名和 ZIP 对齐。
- `verification_pending`。保留 Kiyori 为默认浏览器，在手机确认浏览器列表、完成授权后返回原输入框、提交一次、代理观测、空会话及冷启动。原生程序及 ACP 的现场结果沿用当次记录，登录和持久化仍需用户操作。

## 2026-12-23 Antigravity 首次绑定与组件自检

- 真机反馈上一版静态安装签名检查通过，`bindService` 返回 false，原生程序、ACP 和登录均未执行。未取得系统拒绝原因。
- 对齐 Codex 显式绑定动作、签名权限检查与前台自检，保留独立 UID、无桌面入口和已有登录数据。用户主动自检后仅复查连接，不重发登录、退出或授权码。
- 复测拒绝绑定、释放连接、停止标记及签名保护，串行出包并审计合并清单。回滚点为下节记录的上一轮双包及本轮前的绑定逻辑，不改变账号存储。
- 主应用 31 项定向测试和配套组件 13 项测试通过，含 Robolectric 模拟拒绝绑定、连接释放、权限、停用、分身配对和自检入口校验。双包 Debug 构建通过。核验 APK 内绑定动作、自检入口、同签名权限、无配套桌面入口、DEX、官方 CLI 哈希及 ZIP 对齐。
- 主包 SHA-256 `b59647e4ad6e8dde83bfb4105bfbbe0faa3530269749d6cb1858fb5600341336`，配套包 SHA-256 `1ae9000371df42336c7fd179bdc8108158f77c55ff2f2ceecb074b0a1be7e1d9`。与刚才的服务版使用同一签名，均可覆盖安装。
- `verification_pending`。由用户先覆盖配套包再覆盖主包。若仍未绑定，点「启动配套组件并复查」，确认实际跨应用连接、原生启动与 ACP 后再验收登录。未操作设备。

## 2026-12-23 Antigravity 正式账号入口与登录复查

- 现场基线为上轮验证 APK。用户确认原生启动、ACP v1 握手通过，Google 网页授权码提交后出现 `InterruptedIOException`，尚不能判断是交换、状态复查还是建会话失败。
- 目标为同签名无桌面入口服务、主应用账号页、浏览器共用代理路由、分阶段诊断和退出登录。保留聊天禁用边界。旧验证包与主应用证书不同，不能直接覆盖，保留旧产物，不自动卸载或迁移凭据。
- 验收覆盖进程管道中断与取消、跨进程身份、代理目标限制、设置路由、双包签名和入口。用户自行安装、登录及冷启动验收。
- 已接入「设置 → 我的账号 → Antigravity」、设置搜索及引擎管理。每次操作由主应用提供浏览器路由的认证中继，外部 Google 授权网页使用系统浏览器网络。授权码只写一次，读取中断不主动结束交换，凭据另由新进程与 ACP 空会话复核。见[账号与配套组件](../../doc-src/contracts/unified_accounts_and_engines.md#antigravity-账号与配套组件)。
- 离线检查通过。配套端 13 项覆盖持续读中断、复查失败、进程取消与冷启动标记，主应用 25 项覆盖账号导航、设置搜索、中继限制、诊断脱敏和 Codex 回归，CI 分类 23 项通过。已串行完成配套包及主包 Debug 构建，核验两包 V2 同签名、ZIP 对齐、配套无桌面入口、主包绑定权限及官方程序哈希。
- 主包 579,007,836 字节，SHA-256 `b2aeb5aa31d4c794ae1d6134ef25e4bce8573883cd52be207720e4c5a4926d84`。配套包 90,113,882 字节，SHA-256 `33d982738ac28bb11c6024e4ec8aa67293067651e54f5cf24d0deb9fb2e845b2`。
- `verification_pending`。未操作设备。由用户卸载旧验证包后安装同签名双包，检查 Google 登录、代理实际连接、空会话、重启后冷启动凭据和退出。旧错误仅有阶段范围，离线模拟不证明真实设备根因。

## 2026-12-23 Antigravity 独立验证组件

- 起点 `8a00ac831`。仅构建 ARM64 本机验证 APK，由用户在手机执行四项检查。主应用的账号、聊天、协议注册和 Codex 组件保持原样。
- 先校验官方 Android 程序并独立打包，再验证启动、ACP v1 握手、Google 授权和冷启动后凭据可用性。凭据只归官方程序，不能从旧界面状态推断认证成功。
- 验收分开记录单测、构建、APK 内原始程序哈希、设备结果。关注 Termux 环境假设、登录进程超时及进程重启。回滚时移除本轮独立模块与构建接线，不动原有运行时和用户数据。
- 2026-12-23 本地验证通过 `:antigravity-runtime:testDebugUnitTest :antigravity-runtime:assembleDebug`，8 个离线测试覆盖模拟子进程收发、取消回收、登录链接、空会话和跨进程判定。CI 路径分类 23 项通过。构建与手机操作见[现行配套组件说明](../../doc-src/contracts/unified_accounts_and_engines.md#antigravity-账号与配套组件)。
- 本机 APK 共 97,056,526 字节，SHA-256 `ddbd139a0e4bf0588528d5c990c78e095428c2e47fe941de780bfcb8f47948d0`。V2 签名和 ZIP 对齐通过，内置 CLI 1.6.3 的 SHA-256 与[锁定记录](../../../config/agent-runtimes/antigravity.lock.json)一致。
- `verification_pending`。按用户要求不安装、不连接设备、不登录。官方 Android 程序启动、ACP、真实 Google 登录及冷启动凭据四项均由用户在手机验收，模拟程序结果不计为现场证据。

## 2026-12-23 第三轮复测后的重复文本定位

以 `19828b0ea` 为回滚基线。第三轮用户复测中，未提供行号时三次都误改了第一段。将非空原文的唯一匹配检查提前到写入前，验证三组换行组合、两套行号字段、旧对话的唯一上下文和显式首处模式。复用既有工具声明与授权，不调整终端和回合恢复。

- 验收结果：`:app:testDebugUnitTest` 引擎定向测试 30 类 145 例全部通过。三组换行组合分别使用 LF 和 CRLF 片段，无范围的 6 次歧义请求均返回 `AMBIGUOUS_MATCH`，写入回调未执行。两套行号参数共 6 次精确修改第 4–5 行，临时文件的 BOM、换行和撤销恢复均按字节核对通过。
- 可写工作区的新线程工具声明包含两套行号参数与可选布尔值 `requireUniqueMatch`。历史远端线程的实际声明和设备端复测仍为 `verification_pending`。调用方式见[工作区文本与回合收尾](../../doc-src/contracts/unified_accounts_and_engines.md#工作区文本与回合收尾)。

## 2026-12-23 工作区文本编辑与回合收尾

以 `853955cda` 为回滚基线。核对已有的混合换行、BOM、唯一匹配和分段写入改动，验证取消时的消息保存、空闲只读对账和不确定终态。沿用现有授权和单次终态仲裁，不重发回合。验收覆盖引擎定向测试、文档与正式准备检查、串行 Debug 构建及实包核验，真实设备与远端运行时另验。

- 文本编辑与回合行为见[引擎契约](../../doc-src/contracts/unified_accounts_and_engines.md#工作区文本与回合收尾)。分段提交从同一份文件快照读取摘要、正文和 BOM，拒绝基线变化。对账复用消息 ID，取消时保存最后一次检查点之后的内容。
- `:app:testDebugUnitTest` 定向覆盖数据、运行时、工具集成、引擎 UI 和 `ExternalEngineTurnRunnerTest`，30 类 142 例通过，无跳过。正式准备检查通过。`ci/test` 初检 8 项失败，修复应用壳检查、工具参数断言及 Brave Search 脚本同步后，复跑 578 项，568 项通过、10 项跳过。
- `check_architecture_boundaries.py --repository . --require-main --json` 仍未通过。独立克隆的基线报告 446 条，当前 442 条。消除 4 条 `ARCH049`，两处原有引用仅行号移动，未新增诊断。跨模块引用等存量问题另行处理。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功。主包 `com.kiyori` 版本 `0.1.0 (1)`，579007826 字节，SHA-256 为 `e1699511bc470d934c09a9591587910bf94ff82730f3df742d09a3a420f6e948`。按项目固定 JDK 和[已有证书锚点](../toolchain_r3_fixes/index.md)运行 `audit_android.py` 与 `check_android_mode.py`，原生模式、V2 单签名、90 个原生库与 16 KB 对齐通过。实包中的 Brave Search、FFmpeg 和 super_admin 脚本与仓库产物逐字节一致。
- `verification_pending` 保留真机长回合中断、配套进程长时间无响应、审批期间恢复及真实工作区写入与撤销。未执行安装或发布。

## 2026-12-23 按产品管理账号（合入 `codex/kiyori-product-accounts` 并集成优化）

基线 `c0b06ce8`。将远端分支 `codex/kiyori-product-accounts`（`16e70fd1f`）与本地多运行时纯净交互及全链路接线收口（`8223896f1`）合并至 `main`，并完成以下集成优化与修复（`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持 `0.1.0 (1)`）：

1. **账号中心按产品重组与多语言合规**：合并 6 处代码与文档冲突，保留四标签纯净模型抽屉、`RuntimeStatusProjection` 单一状态源、条件性历史授权入口与多账号身份切换分支保护；消除 `KiyoriApplicationSettingsPages.kt` 中两处硬编码中文，补齐 7 套 `kiyori_account.xml` 资源（`kiyori_account_other_platforms`、`kiyori_account_isolated_auth_note`）并纳入 `KiyoriApplicationSettingsLocalizationTest` 守卫。
2. **Codex 多账号按分区隔离额度与设备码安全复制**：升级 `CodexManagedConnectionOwner` 将额度快照按 `(partitionId, grantEpoch)` 严格分槽缓存（`rateLimitsByPartition` + `rateLimitsFor(id)`），非默认账号刷新不再丢弃额度且切换默认/撤销断连时互不串账；`CodexAccountsPage` 接入 `ChatStatisticsFormatter` 展示各账号规范额度窗口与余额，并在设备码授权卡片补充带 `EXTRA_IS_SENSITIVE` 标记的一键复制按钮。
3. **路径与编译告警收口**：同步 `RuntimeArchitecture.kt` 引导路径至「我的账号 → OpenAI → Codex」，清理 `ModelDirectory.kt`、`EngineModelPanel.kt` 与 `ModelDirectoryIdentityTest.kt` 编译告警，并在 `ProductAccountIsolationTest` 新增跨默认切换与撤销的每分区额度隔离单测。

### 合并验收与候选包（2026-12-23）

- 定向 JVM 与 Robolectric 单元测试（含 `ProductAccountIsolationTest`、`ModelDirectoryIdentityTest`、`BilibiliAccountTest`、`KiyoriAccountCenterUiTest`、`KiyoriAccountCenterNavigationTest`、`KiyoriApplicationSettingsLocalizationTest` 与 `RuntimeArchitectureAndWiringTest`）：`:app:testDebugUnitTest` 覆盖 **99 类 528 例，0 失败 / 0 错误 / 0 跳过**。
- 文档与正式准备检查：`check_documentation.py --base c0b06ce85`（806 文件、0 问题）与 `check_formal_readiness.py --repository . --require-main`（PASS）。
- 串行主包构建：`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（含单启动器、脚本代理与播放器打包校验）。
- 尚未验证边界（`verification_pending`）：
  1. 在保留原数据的设备上覆盖安装。确认原 Codex 与哔哩哔哩登录可见，添加 B 后确认 A 原有授权仍可使用。默认选 B 后续聊 A、冷启动再打开 A，核对账号、线程、模型和额度。切换身份须先确认新分支。验证退出、断网重试、移除与重新登录。
  2. 在支持多配置文件的 WebView 打开同一产品的两个空间，登录后交替打开并清除其中之一。另一空间、普通窗口、其他产品与客户端授权不应变化。在不支持的设备上应明确阻止打开。若站点拒绝登录，保持原限制。
  3. 检查 320/360/412dp、大字体、深浅主题、TalkBack 与返回栈。核对搜索能直达具体产品，主列表无邮箱、UID、套餐或设备码。核对备份与诊断不包含网页数据和账号凭据。

| 2026-12-23 合并优化 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 570638479 | `b33e3dcb652530579d8ad4605c0343b2320c2a838bf66e39badef8becc13929c` |

## 2026-12-23 多运行时纯净交互与全链路实接线收口（Kiyori / Codex / DSH / Antigravity）

起点 `c0b06ce85`。针对底部模型胶囊抽屉与全链路生产接线进行深度优化与彻底闭环（`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持 `0.1.0 (1)`）：

1. **底部模型胶囊与四运行时抽屉彻底净化**：
   - `EngineModelPanel` 彻底移除 Kiyori 标签页中的 Codex 模型与「ChatGPT 套餐 · Kiyori 直连 / 官方登录」内容；Kiyori 标签页纯粹展示自有 API 与本地模型（仅已绑定旧版 `KIYORI + chatgpt_plan` 会话显示只读兼容横幅与一键新建标准分支）。
   - 顶部横向可滚动四标签升级为 `Kiyori | Codex | DSH | Antigravity`（`Antigravity` 呈现诚实预览预留卡片，零写入、`ResolveTurnPlan` 仍 fail-closed）；补齐 `/model` 斜杠抽屉（`AIChatScreen`）的 Kiyori 自有模型列表；升级底部左下角模型胶囊（`AgentChatInputSection`）按运行时展示明确图标（Kiyori 思考星芒/圆点、Codex 终端、DSH 节点）；修复 `AgentChatInputSection` 与 `ClassicChatSettingsBar` 切回 Kiyori 时隐藏本地/API 模型列表的分支缺陷。
2. **五维运行时架构与单一状态源**：
   - 新增 `RuntimeArchitecture.kt`（`RuntimeLocation`、`RuntimeInstance`、`RuntimeLifecycleState`、`UnifiedAgentCapabilities`、`WorkspaceFileId` / `kiyori://workspace/<rootKey>/<relPath>` URI 与 `<rootKey>:<relPath>` 前缀编解码、单一权威 `RuntimeStatusProjection`）。
   - `EngineManagementPage`、`KiyoriRuntimePage`、`CodexSettingsPage`、`DshRuntimePage` 与 `EngineModelPanel` 统一消费 `RuntimeStatusProjection`（消除 DSH 列表与详情页绿/橙状态冲突，修正 `KiyoriRuntimePage` 过时两层文案）；`CodexSettingsPage` 与 `ConnectedServicePages` 移除显眼的「ChatGPT 套餐 vs Codex 官方登录」双来源竞争开关，新对话默认直达 Codex 官方登录。
3. **生产链路实接线闭环（工作区、产物、投递、终端、预算、仲裁与 DSH 官方协议）**：
   - `EngineAssembly` 正式装配 `WorkspaceRootRepository`、`WorkspaceAccessResolver`、`ArtifactIndex`、`ArtifactTransferService`、`TerminalSessionBroker` 与 `RuntimeSessionArbiter`，并在启动时后台触发 `deliveryRecovery.recoverPendingTerminalDeliveries()`，删聊同步清理 `ArtifactIndex` 私有原件（保留用户工作区导出副本）；`KiyoriApp` 为 `WorkspaceOpenCoordinator` 注入真实 `resolveArtifactOpenRoot`（支持稳定 `rootKey` 与 `chat_gallery`，未映射旧 `root_0` 触发 `ROOT_RELOCATE_REQUIRED`）。
   - `ConversationTools` 正式实现 `kiyori_artifact_list`、`kiyori_artifact_stat`、`kiyori_artifact_view`（透传 `degradationNotice`）与 `kiyori_artifact_export`（同步在 `EngineToolCatalog` 声明读写风险分级），并升级 `resolveBoundRoots` / `resolveTargetFile` 支持稳定 `rootKey`、`kiyori://workspace/...` 与 `<rootKey>:<relPath>` 解码；`handleTerminalExec` 接入 `TerminalSessionBroker` 与缺失 `rg` 结构化提示；`ExternalEngineTurnRunner` 自动登记 Room 37 `TurnTargetEntity` 与生图 `ArtifactIndex`。
   - `HostCallBudget` 新增 `HostBudgetTier`（`FAST = 64`、`STANDARD = 256`、`DEEP = 1024`）与连续 5 次相同失败循环守卫，`CodexEngineAdapter` 生产默认升级至 `STANDARD_LIMIT = 256` 并在系统指令引导使用 `kiyori_artifact_*` 替代 Base64 文件写入；`DshGatewayTransport` 与 `DshJournalCodec` 对齐上游官方 `session/prompt` 的 `request.content` 块结构、`session/selectModel` 的 `(provider, model)` 复合选择与对象/布尔双态解码，并补齐 `/api/remote.mux` 订阅帧（`DshMuxSubscribeFrame`）。

### 本轮验证与候选包（2026-12-23 收口）

- Android 定向 JVM 与 Robolectric 单元测试（含新增 `RuntimeArchitectureAndWiringTest`）：`:app:testDebugUnitTest`（49 类 196 例）+ `:codex-runtime:testDebugUnitTest`（1 类 7 例），合计 **50 类 203 例，0 失败 / 0 错误 / 0 跳过**。
- 串行主包构建：`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（含单启动器、脚本代理与播放器打包校验）。
- 尚未验证边界（`verification_pending`）：Android ARM64 真机覆盖安装、模型胶囊四标签与 `/model` 真机交互、Room 36 → 37 实机升级、Codex 官方登录真机生图 + `kiyori_artifact_export` 实测、真实本机 DSH Host `/api/remote.mux` 联调与 Antigravity 独立运行时实机验收。

| 2026-12-23 收口 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 578998967 | `338a32e3571569a9e9cbd1b78985ca28c71a1233778e34701c9b76b3f9e7ed8d` |
| codex-runtime-debug.apk | 162916934 | `544e414868c891e6db224d32c48785b568ebbaadf0c7e0b6c6ed676f1931d628` |

## 2026-12-23 Kiyori 与 Codex 双运行时全链路架构重构（B00–B11 / F01–F18）

起点 `29e33277f`。对照《Kiyori 与 Codex 双运行时工程实施书》（`Kiyori-Gemini-Kit`）完整实施 B00–B11 全部批次，全面消除 F01–F18 架构与交互矛盾（`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持未发布开发期 `versionName = "0.1.0"`、`versionCode = 1`）：

1. **B01（严格注册表、五维能力证据与 Room 36 → 37 迁移）**：新增 `RuntimeRegistration`、`EffectiveFeatures` 与 `RegisteredRouteHandler` / `RouteHandlerRegistry`；`TrustedEngineRegistry` 增加冲突隔离（`registerSafe`，禁止后写覆盖）；`ResolveTurnPlan` 生产默认拒绝未知引擎与预览预留的 `EngineId.ANTIGRAVITY`（消除 `else -> true` 宽松回退）；`AppDatabase` 升至 **Room 37**（`MIGRATION_36_37`），为 `messages` 与 `message_variants` 增加 `contentRevision`（同步更新 `ChatContentDao` 投影）并新增 `workspace_roots`、`turn_targets`、`artifact_objects`、`artifact_links`、`runtime_operations` 五张非秘密表；`RunDeliveryCoordinator` 全面升级为主键 + `contentRevision` CAS（保护手工编辑含同前缀场景、支持非零变体更新不劫持当前显示、旧路径多条同时间戳返回 `AMBIGUOUS_MESSAGE_TIMESTAMP`）；新增 `DeliveryRecovery` 独立扫描终态 `deliveryState = 'PENDING'` 与未完成 `runtime_operations`。
2. **B02–B03（统一模型目录、版本化选择事务、额度展示与能力解耦）**：新增 `ModelChoice`、`ModelDirectoryBuilder`、`ConversationChoiceWriter`（按 `chatId` 串行、`operationId` 幂等、`VersionStamp` CAS、单次消费 `ChoiceConsentToken` 与临时 `draftId` 原子提升）与 `UsagePresentationBuilder`（仅在服务端明确证明同 `(subject, billingWorkspace, poolId, windowId)` 时去重取最新权威快照、绝不求和或按邮箱合并、缺失额度保持 `null` 而非 `0%`）；修复 `CodexConnectionPlugin.nativeImages` 与 `EngineAssembly.prepareCodex`，彻底禁止从视觉能力推导原生生图授权并消除未声明搜索/视觉的乐观推断。
3. **B04（单层只读浏览选择器与信息架构打磨）**：新增纯状态机 `ModelPickerReducer` 与 Material 3 单层组件 `RuntimeModelSheet`；重构 `EngineModelPanel` 根除切换标签自动 `applyChoice` 及加载后自动选中（浏览全程零写入），移除 Kiyori 与 Codex 两层来源开关（Kiyori 合并 API/本地与直连套餐；Codex 新对话直达官方登录，仅已绑定旧套餐 Codex 线程保留兼容继续与新建官方分支入口），付费确认与开分支改为单层内联复核；`EngineManagementPage` 中 DSH 配对未验证协议时明确展示「已连接 · 待验证会话协议（实验）」与警示色调；`KiyoriSettingsSearchCatalog` 保留「现有 API / 套餐 / 官方登录 / 配对」旧搜索别名且不索引预览态 Antigravity。
4. **B05–B06（稳定工作区根、边界解析与终端会话经纪）**：新增 `WorkspaceLocation` / `WorkspacePathValidator`、`WorkspaceRootRepository`（稳定随机 `rootKey`、嵌套根最长前缀最严只读边界、SSH 指纹核验、显式空根不回退）与 `WorkspaceAccessResolver`（动态 `/sdcard` 用户卷归一化、逐段拒绝符号链接逃逸、SAF 保持句柄）；升级 `WorkspaceOpenCoordinator` 接入 `rootPathResolver` 并独立路由 `chat_gallery`（拒绝未映射历史 `root_0` 盲拼）；新增 `TerminalSessionBroker` 按完整 `(chatId, bindingId, env, rootKey, mountRev, subject, epoch)` 隔离会话、核验物理 `cwd`、拦截只读未隔离 shell 并按环境探测 `rg`。
5. **B07–B08（受控产物索引、流式导出与工具统一准入）**：新增 `ArtifactHandle`、`ArtifactIndex`（Room 37 统一覆盖 Kiyori 原生与外部引擎、`(turnKey, originKey)` 去重、魔数与 24 MiB 校验、跨对话不泄露存在性）与 `ArtifactTransferService`（64 KiB 常量原字节流式导出、默认 `create_only` 冲突提示与副本建议、`operationId` 幂等、删聊保留用户工作区副本）；`CodexDynamicTools` 新增 `kiyori_artifact_list/stat/view/export`；`CodexImageInput` 增加小透明 PNG 无损保留与降级说明；新增 `ToolFailure`、`BraveLlmContextValidator`（同步更新 `extensions/brave_search.ts` 与 `assets/packages/brave_search.js` 本地校验 `maximum_number_of_tokens ∈ [1024, 32768]`）与 `HostToolDispatcher`（强制 `ToolExecutionScope`、递归/别名禁用、UTF-8 字节预算分页及结构化 HTTP/attempts 错误透传）。
6. **B09–B10（会话容量仲裁、非零变体透传与未来协议边界）**：新增 `RuntimeSessionArbiter` 按实例限制 `maxCapacity = 1`、独立控制通道免排队直达（`stop`/`approval`/`steer` 无自死锁）与停止超时污染隔离；修复 `ExternalEngineTurnRunner` 与 `EngineAssembly` 两处硬编码 `variantIndex = 0`，真实透传 `assistantMessage.selectedVariantIndex`；新增 `DshProtocolProfile`（严格回环配对校验、能力分级、复合 `(provider, model)` 选模与连接代际守卫）、`AcpPeerProfile`（修复 `AcpEngineAdapter` 缺 `loadSession` 时拒绝静默调用 `session/new`）与 `DelegationBoundaryGuard`（离线跨运行时委派环路、单通道死锁与权限交集守卫）。

### 本轮验证与候选包（2026-12-23 B00–B11）

- Rust 单元测试：`cargo test --manifest-path crates/kiyori_core/Cargo.toml --locked chatgpt_plan` 通过（**4 passed, 0 failed, 0 ignored**）。
- Android 定向 JVM 与 Robolectric 单元测试：`:codex-runtime:testDebugUnitTest`（1 类 7 例）与 `:app:testDebugUnitTest`（30 类 124 例，含 `ProductionRegistrationMatrixTest`、`MessageTargetOwnershipTest` 真 SQLite Room 36 → 37 迁移、`ModelDirectoryIdentityTest`、`ModelPickerReducerTest`、`WorkspaceResolverConformanceTest`、`TerminalSessionBrokerTest`、`ArtifactTransferRecoveryTest`、`ToolContextIsolationTest`、`RuntimeSessionArbiterTest`、`DshProtocolProfileTest`、`DelegationBoundaryTest` 及全部既有回归），合计 **31 类 131 例，0 失败 / 0 错误 / 0 跳过**。
- 串行双包构建：`:codex-runtime:assembleDebug --no-daemon --console=plain` 与 `:app:assembleDebug --no-daemon --console=plain` 均通过（含单启动器、脚本代理与播放器打包校验）。
- 尚未验证边界（`verification_pending`）：Android ARM64 真机同签名双包覆盖安装与 Room 36 → 37 真机覆盖升级、真实 ChatGPT 套餐 / Codex 官方登录模型目录与实付能力核对、真机透明 PNG 导出与 Ubuntu PRoot 跨环境读写、真机 Code Mode A/B 视觉识别、真机 320/360/412dp/大字体/RTL/TalkBack 无障碍与滚动帧率采样、真实本机 DSH Host 与外部 ACP CLI 联调。

| 2026-12-23 B00–B11 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 578998958 | `4eb3eb25a3bb80aef24810aadeb677b2d470e5be0a1c8eff1b337e09c333669d` |
| codex-runtime-debug.apk | 162916934 | `544e414868c891e6db224d32c48785b568ebbaadf0c7e0b6c6ed676f1931d628` |

## 2026-12-23 Codex v3 深度修复、多来源额度隔离、Room 36 持久化交付与协议收口（S01–S16）

起点 `3d076dbab`。按《Kiyori Codex 深度修复方案 v3》与原型交互规范完成全部 6 批加固并主动清理额外边界缺陷（`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持未发布开发期 `versionName = "0.1.0"`、`versionCode = 1`）：

1. **第 1 批（S03 / S04 / S08 绑定恢复与来源归属隔离）**：新增 `ExecutionKind`、`QuotaKey`（SHA-256 槽位）、`BindingSourceClassifier`（隔离历史混合绑定如 `chatgpt_plan` 混带 `managedLoginId`）；抽离纯函数 `restoreConversationChoice` 正确恢复 `KIYORI + chatgpt_plan` 与 `CODEX + codex_managed`（保留真实正数 `grantEpoch`，清除 `?: 1L` 猜测）；修复 `usesHostedRunner`、`AIChatScreen.externalChat` 及 `EngineModelPanel` 误将 `KIYORI + Plan` 判作外部托管的缺陷；升级 `executeThreadCompaction` 接收 `FundingRef` 并统一经 `CodexSource.resolve` 路由。
2. **第 2 批（S01 / S02 / S09 / S13 多来源隔离额度、稀疏合并与诚实上下文展示）**：废除无主全局 `codex_rate_limits.enc`，新增 `CodexQuotaReducer`、`EncryptedQuotaStore`（`noBackupFilesDir/engine_links/v2_quota/slot_<sha256>.enc`，AAD 绑定 `QuotaKey`）与 `CodexQuotaRepository`（单键互斥、并发刷新合并、请求序号票据、会话租约、撤销 Tombstone 防迟到回包复活）；同步接入 `CodexManagedConnectionOwner` 与 `directory.chatGpt` 退出/换代撤销钩子；重构 `ChatStatisticsFormatter`、`ChatScreenHeader` 与 `ExternalEngineStatisticsSheet`（精确窗口标题、剩余方向进度条、单调 TTL + 重置点刷新、空对话 `0%` / 已发无快照 `—` / 超窗环满 100% 真实文案与脱敏报告复制）。
3. **第 3 批（S06 / S07 Room 36、两阶段提交、双通道启动关联与原消息写回）**：Room 升级 **35 -> 36**（`AppDatabase.MIGRATION_35_36`），为 `engine_runs` 补齐 `localCommitId` / `projectionRevision` / `deliveryState` 并新增 `engine_artifacts` 持久化交付表；`LocalEngineLinkStore` 实现候选暂存/原子提升/废弃；`RunJournal` 写入前校验既有状态与远端 ID 不可变及终态锁；新增 `TurnStartCorrelator` 与 `RunDeliveryCoordinator`（单事务幂等写回原助手消息并保护用户手工编辑）；`RunSettlementCoordinator` 提升至 `EngineAssembly` 统一仲裁终态与 `finally` 清理。
4. **第 4 批（S05 / S12 / S15 类型化审批与输入、ACP 严格 `allow_once`、Advice 说明包隔离）**：新增 `EngineInteraction`、`CodexInteractionCodec`、`PendingInteractionStore`，完整编解码 5 类 Codex v2 服务端请求（`commandExecution`、`fileChange`、`permissions`、`requestUserInput` 含 `isSecret` 瞬态输入、`mcpServer/elicitation` 阻断未知 Schema），严格校验 `turnId` 与 `hostEpoch` 并支持多请求排队（`1/N`）；`AcpEngineAdapter` 严格仅匹配 `kind == "allow_once"`（废除 `startsWith("allow")` 宽松回退）并区分 `ACP_MAX_TOKENS` / `ACP_MAX_TURN_REQUESTS`；`EngineToolCatalog` / `ConversationTools` 共享 `isDocumentationOnlyAdvice` 阻断 `advice = true` 包并正确跳过 `JSONObject.NULL` 与按真实 UTF-8 字节分页。
5. **第 5 批（S10 / S11 / S16 持久化文件交付、统一输入栏追问与单调停滞计时）**：新增 `ArtifactReceiptRepository`（Room 36 `engine_artifacts` + `v2_artifacts/` 加密设备明细，唯一键去重、跨轮/切换/冷重启保留、备份恢复代际失效与删会话同步清理），移除 `MessageArtifactDeliveryStrip` 对活跃流式态的依赖；新增 `ConversationSubmitCoordinator` 统一 Agent / Classic 输入栏追问（区分 `STEER_CURRENT_TURN` 与 `QUEUE_FOR_NEXT_TURN`，附件转排队，`steer` 未知/失败保留草稿绝不静默转排队，迟到回执不清空已改草稿）；`ConversationStatusProjection` 新增 `StallClockAccumulator` 严格使用单调时钟并在后台/排队/审批期间暂停。
6. **第 6 批（S14 DSH 能力探测与流式合同、Codex 设置页与搜索收口）**：`LocalDshClient` 抽离纯函数 `evaluateDshSessionCapabilityProbe`，`session/capabilities` 失败降级 `session/list` 时保持 `sessionProtocolSupported = false`、`sessionTransportVerified = false`（诊断码 `SESSION_TRANSPORT_UNVERIFIED`）；`DshJournalCodec` / `DshGatewayTransport` 支持 `-1L` 初始空游标、`records`/`cursor`/`snapshot.assistantRevision`；`CodexSettingsPage` 将 `requiresUpdate` 限定于 `CODEX_OFFICIAL` 避免阻断可用 `ChatGPT Plan`，并补充「仅影响以后新建的 Codex 对话」提示；`KiyoriSettingsSearchCatalog` 补齐额度、设备码、工具连接等高频搜索别名。

### 本轮验证与候选包（2026-12-23 v3）

- 定向 JVM 与 Robolectric 单元测试：`:codex-runtime:testDebugUnitTest`（1 类 7 例）与 `:app:testDebugUnitTest`（19 类 106 例，含真 SQLite Room 35 -> 36 迁移、两阶段日志、原消息写回与文件交付冷重启测试），合计 **20 类 113 例，0 失败 / 0 错误 / 0 跳过**；补充回归测试（`ManagedCodexLoginRaceTest`、`*SettingsSearch*`、`*RoomDatabaseRestore*`）全部通过。
- 文档与正式准备检查：`check_documentation.py --base 3d076dbab` 与 `check_formal_readiness.py --repository . --require-main`（均已实测通过）。
- 串行双包构建：`:codex-runtime:assembleDebug --no-daemon --console=plain` 与 `:app:assembleDebug --no-daemon --console=plain` 均通过（含单启动器、脚本代理与播放器打包校验）。
- 尚未验证边界（`verification_pending`）：Android ARM64 真机同签名双包覆盖安装与自检往返、Room 35 -> 36 真机数据覆盖升级、真实 ChatGPT 套餐 OAuth / Codex 官方设备码登录与真实多账号额度拉取、真机连续多轮对话 + `turn/steer` + 断线重连后文件交付与冷重启打开、真机 320/360/412dp 窄屏与 TalkBack 无障碍检查、真实本机 DSH Host 与外部 ACP CLI 联调。

| 2026-12-23 v3 加固 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 578998960 | `0bc2a0a5c315b9ff73887220500355551e0866132f3511e6aa6fda58b2349a77` |
| codex-runtime-debug.apk | 162916934 | `544e414868c891e6db224d32c48785b568ebbaadf0c7e0b6c6ed676f1931d628` |

## 2026-12-23 多运行时重构、会话交付、原生 DSH 协议与 ACP v1 客户端（B0–B11）

起点 `d9d19955e`。按《Kiyori 多运行时与会话交付完整重构方案》完成 B0–B11 全部 12 批次（`:app` 与 `:codex-runtime` 均保持未发布开发期 `versionName = "0.1.0"`、`versionCode = 1`）：

1. **B1 文件、分段写入与无损 Git 解析**：新增 `WorkspaceArtifact` / `WorkspaceMutationCoordinator`（共享单文件互斥锁、`FileRead` 强类型分级、`writeVerifiedManualEdit` 保留 UTF-8 BOM 与 CRLF 并阻止基线冲突覆盖）；强化 `StagedWorkspaceWriteStore` 独立 `.part` 分段与 `manifest.json`、`UNCERTAIN` / `QUARANTINED` 状态与孤儿草稿清理；`PatchProposalRepository` 补充 `fileDeletedAfterApply` 撤销保护；`WorkspaceChangesEngine` 改用 `git status -z` / `numstat -z` 无损解析（Linux PTY 走 Base64 边界封装）并分离工作区恢复与取消暂存。
2. **B2 48 次 F/Q/E 预算账本与单次终态仲裁**：新增 `HostCallBudget`（严格维护 `used + reserved + ordinaryRemaining == 48` 并在分段写入开启时按草稿预留 F/Q/E 槽位）、`RunJournal`（先写本机关联、幂等校验运行态、有序对账队列）与 `RunSettlementCoordinator`（统一仲裁实时 `turn/completed`、手动对账与断连 `UNCERTAIN`）；`CodexRecovery` 区分未知非空阶段并检测重复 `itemId` 冲突；`CodexEngineAdapter` 与 `ExternalEngineTurnRunner` 接入单调停滞时钟、`decideConfirmed` 确认回执与真实运行时显示名。
3. **B3 配套组件诊断与连接加固**：`RuntimeConnector` 在绑定前预注册 `ServiceConnection`、细化 `BindFailureDetail` / `StoppedFlagState` / `AUTH_PIPE_WRITE_FAILED` 与实时握手回调；`CodexComponentDiagnostics` 改用锁外共享 `Deferred`、`reduceProbe` 代际单调归约与 `SelfCheckTripCoordinator` 一次性自检往返协调；`RuntimeCheckActivity` 补全 `try/finally` 按钮恢复，`codex_diagnostics.xml` 7 套语言补齐 `codex_bind_rejected`。
4. **B4–B6 统一账号归属、Kiyori 套餐直连、速度档位与安全边界**：新增 `CodexSource` 与进程级 `CodexManagedConnectionOwner`（独立于 `ChatGptConnectionOwner`，支持设备码登录、候选分区切换、目录/v2 限额缓存与独立退出）；`ManagedCodexLogin` 落盘单锁无竞态 `LoginCompletionMatcher` 与 `NonCancellable` 取消；`LocalEngineLinkStore` 增设未来 schema 只读保护，`EngineBindingRepository` 补充按会话响应流 `observeChoice` 并停止反向覆写默认配置；新增 `ConversationRoute` / `RuntimeCapabilities` / `ConversationRouteResolver`，打通 `Kiyori + ChatGPT 套餐` 原生直连（`ExecutionRoute.BuiltInPlan`，零配套组件依赖、`enableSummary = false`），同步加固 `ChatGptPlanTransport` 与 Rust `crates/kiyori_core/src/assistant/chatgpt_plan.rs` 递归工具校验；按轮下发 `serviceTierForTurn`（`default` / `priority`），加固 `kiyori_list_extensions`、`StandardBrowserSessionTools`、`ExternalEcosystemMarkets`、`:codex-runtime` `RuntimePolicy` 原子备份与 `LocalDshClient` 内锁只读守卫。
5. **B7–B8 信息架构、单一状态条与统一文件交付链**：新增纯逻辑 `ConversationStatusProjection`（单条状态行、已完成工具绝不误选、单调停滞时钟、外部接管时抑制旧 Kiyori 进度条）并移除输入框上方常驻文件卡片栈，改为在助手消息渲染 `MessageArtifactDeliveryStrip`；抽离 `WorkspaceOpenCoordinator` 与 `WorkspaceTextEditorPanel`，补齐 `EnginePatchReview` 勾选保持与中文状态反馈、`ConversationChangesTab` 校验保存与冲突横幅；重构「智能体运行时」（纯目录 + `KiyoriRuntimePage` / `CodexSettingsPage` / `DshRuntimePage`）、「我的账号 → ChatGPT」（双来源聚合摘要 + 设备码与额度管理）与精简后的「Codex 工具连接」，`EngineModelPanel` 支持 Kiyori 直连套餐、Codex 双来源与响应速度切换，修复 `ChatScreenHeader` 运行中会话并集计数。
6. **B9–B10 DeepSeek Harness 原生协议与通用 ACP v1 客户端**：新增 `DshGatewayTransport` 与 `DshJournalCodec`，对齐上游 `models/catalog`、`session/create`、`session/selectModel`、`session/follow`（含缺口回补与 `DSH_SEQ_CONTENT_CONFLICT` 校验）、`session/prompt`（显式 `accepted`）与日志对账，`DshEventReducer` 诚实区分 `last` 与 `total` 用量；新增通用 ACP v1 客户端与适配器（`AcpStdioTransport`、`AcpConnection`、`AcpSessionClient`、`AcpEngineAdapter`），默认关闭发布入口（`productionVisible = false`）并默认拒绝手机 `fs/` 与 `terminal/` 反向调用。

### 本轮验证与候选包（2026-12-23）

- Rust 单元测试：`cargo test --manifest-path crates/kiyori_core/Cargo.toml --locked chatgpt_plan` 通过（4 passed, 0 failed, 0 ignored）。
- Android 定向 JVM 单元测试：`:codex-runtime:testDebugUnitTest`（1 类 7 例）与 `:app:testDebugUnitTest`（19 类 80 例），合计 **20 类 87 例，0 失败 / 0 错误 / 0 跳过**，覆盖 `HostCallBudgetTest`、`ServiceTierForTurnTest`、`ManagedCodexLoginRaceTest`、`ComponentInspectionRaceTest`、`ConversationStatusProjectionTest`、`WorkspaceOpenCoordinatorTest`、`WorkspaceChangesParserTest`、`DshGatewayTranscriptTest`、`AcpTranscriptTest`、`RunSettlementAndRouteTest` 及全部既有回归与 7 语言本地化检查。
- 串行双包构建：`:codex-runtime:assembleDebug --no-daemon --console=plain` 与 `:app:assembleDebug --no-daemon --console=plain`（含 `kiyori_runtime_jni` 编译及单启动器/脚本代理/播放器打包校验）均通过。
- 尚未验证边界（`verification_pending`）：Android 真机同签名双包覆盖安装与自检往返、真实 ChatGPT 套餐 OAuth / Codex 官方设备码及额度接口、Kiyori 直连套餐真机流式对话、真机大文件分段写入长任务与断线恢复、真机 320/360/412dp 窄屏与无障碍检查、真实本机 DSH Host 与外部 ACP CLI 联调。

| 2026-12-23 B0–B11 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 570636453 | `1d80ef066a2ff906b10b1bb6f5957e8ff71d0c910d2656f33163d8e119513ee4` |
| codex-runtime-debug.apk | 162916934 | `544e414868c891e6db224d32c48785b568ebbaadf0c7e0b6c6ed676f1931d628` |

## 2026-12-22 Codex 长任务可靠性、分段写入、统一账号来源与三生态市场（A–F 六批）

起点 `d49abc377`。对照《Kiyori × Codex 长任务交付、统一账号与三生态扩展》实施方案，按 A–F 六批完成核心修复、分段暂存写入、账号来源解耦与三生态市场桥接（`:app` 与 `:codex-runtime` 均保持 `0.1.0 (1)`）：

1. **A 批（P0 核心缺陷与文件事务安全）**：删除 `ConversationTools.commitWorkspaceFileWrite` 在提案失败/冲突后的 `tmp.renameTo` / `target.writeText` 静默覆盖路径及 0 字节占位写入；在 `WorkspaceGrantStore` 增加无磁盘副作用的 `createWriteGrant` 与严格 UTF-8 解码，在 `PatchProposalRepository` 区分新建（`CREATE_NEW`/硬链防覆盖，撤销删除新建文件）与覆盖（保留换行/单 BOM，撤销恢复旧字节）、内置 `Dispatchers.IO` 与有界 Diff 预算；读写统一 1 MiB 上限；`CodexDynamicTools` 用 `FieldSpec` 同步输出 Schema 范围（`minimum`/`maximum`/`maxLength`）并向有权调用者返回可自纠的结构化 `INVALID_ARGUMENT` JSON（同时无有效选区授权时不声明旧选区工具）；`handlePlanUpdate` 改为 `applyPlanUpdate` 原子事务、`handleMemorySearch`/`Save` 诚实返回结果并区分精确与语义匹配；新增脱敏轨迹预览 `sanitizeInputPreview` / `sanitizeOutputPreview`。
2. **B 批（P0 协议生命周期、真实状态条与恢复）**：`CodexRpcPeer` 为出站帧引入 `flushed` 信号、将待决注册/编码/入队/等待纳入同一 `withTimeout` 生命周期，并建立 reader/writer/EOF/close 单次断连仲裁（先关流唤醒阻塞 I/O、排空挂起等待）；`:codex-runtime` `StdioPump` 不再空吞管道异常并执行有界进程清理；`LiveCodexSession` 为每个 `item/tool/call` 绑定一次性答复协调器、解耦展示层异常与真实落盘回包、支持 `turnId` 分配前的中断记录；`CodexEventReducer` 核对 `turn/completed` 嵌套 `turn.id`、幂等去重 `turn/started` 并将普通 `error` 通知与终态分离；`ExternalEngineTurnRunner` 保留 item 首次出现顺序、禁止迟到 `IN_PROGRESS` 覆盖终态、`EngineDao` 保护全部终态项、`ConversationToolsPanel` 仅选取非终态活动项并提供 15s/45s/90s 非阻塞进展提示与「检查状态」入口；`CodexRecovery` 对齐锁定版 `rust-v0.178.0` 的 `data[].turnId + data[].item` 结构，页错立即终止（不再重试 32 次），并接入 `EngineAssembly.reconcileChatStatus` / `reconcilePendingStoredRuns`（绝不重发 `turn/start`）。
3. **C 批（P1 分段长文件写入、交付卡片与只读看图）**：新增 `StagedWorkspaceWriteStore` 与 `kiyori_fs_write_begin/_chunk/_status/_commit/_abort`（每轮最多 2 草稿 / 2 MiB、单段 ≤ 32,768 UTF-16 与 ≤ 64 KiB UTF-8、顺序校验与幂等重放、单轮 48 次配额原子预留 2 槽位）；多工作区统一稳定 `rootId + relativePath`，读写列表搜索在序列化前按字符预算分页；分离 `EngineItemKind.IMAGE_VIEW` 与 `IMAGE_GENERATION`，新增只读宿主看图工具 `kiyori_fs_view_image`（复用 `CodexImageInput.prepareWorkspaceImage`，不向审计/历史落盘 data URL）；优化 `EnginePatchReview` 为有界惰性预览（`extractBoundedDiffPreview`）并在聊天区呈现已保存文件交付卡与「撤销创建 / 恢复」操作。
4. **D 批（P1 统一账号来源、登录/额度/模型目录与能力解耦）**：新增 `FundingRef.CodexManaged`（仅限 Codex，保留既有 `ChatGptPlan` 兼容与旧线程不自动迁移），打通 `ResolveTurnPlan` / `PrepareTurnUseCase` / `EngineBindingRepository` / `CodexEngineAdapter` / `ConversationTools` / `EngineAssembly`；`ManagedCodexLogin` 增加 `LoginCompletionMatcher`（正确承接早到 `account/login/completed` 并按 `loginId` 匹配）、浏览器授权 URL 校验与 `account/rateLimits/read` 解析；`CodexEngineAdapter` 新增完整元数据分页 `listRuntimeModelCatalog` 与 `readManagedRateLimits`；`CodexConnectionPlugin.nativeImages` 与宿主工具桥解耦。
5. **E/F 批（P2 四类扩展桥接、三生态归属与安全配置持久化）**：`kiyori_list_extensions` 覆盖脚本/ToolPkg/AI 可见 Skills/MCP 四类目录，新增只读分页 `kiyori_read_skill`，`isExplicitlyForbidden` 改为失败关闭；`CodexConnectionPlugin` 归属调整至 `PluginEngineFilter.KIYORI`（副标题标明提供给 Codex）；新增 `CodexPluginMarketClient`（强制 `plugin/list` 传 `marketplaceKinds:["local"]`、保留 `marketplaceLoadErrors`、分页 `plugin/search`）与独立于配对的 `DshPublicMarketClient`（严格区分 `CLEAN`/`WARNING`/`RISK_FLAGGED`/`VERSION_MISMATCH`/`AUDIT_MISSING`）；`:codex-runtime` `RuntimePolicy` 新增按分区隔离的白名单插件配置持久化（安全 `[features]` 始终优先）；`LocalDshClient` 新增受限 `DshPluginTransport`（沿用固定连接与 `hostEpoch` 校验，未具备并行取消能力时不展示虚假取消）。

### 本轮验证与候选包（2026-12-22）

- 定向单元测试：`./gradlew.bat :codex-runtime:testDebugUnitTest --tests "*RuntimePolicyTest" --no-daemon --console=plain && ./gradlew.bat :app:testDebugUnitTest --tests "*CodexRpcTranscriptTest" --tests "*ExternalEngineTurnRunnerTest" --tests "*EngineWorkspacePatchTest" --tests "*StagedWorkspaceWriteStoreTest" --tests "*CodexDynamicToolsTest" --tests "*EngineToolCatalogTest" --tests "*PackageCategoryFilterPolicyTest" --tests "*ExternalEcosystemMarketsTest" --tests "*ResolveTurnPlanTest" --no-daemon --console=plain` 全部通过（`:codex-runtime` 1 类 7 例、`:app` 9 类 52 例，合计 10 类 59 例，0 失败 / 0 错误 / 0 跳过）。
- 文档与正式准备检查：`check_documentation.py --base d49abc377`（802 文件、0 问题）与 `check_formal_readiness.py --repository . --require-main` 均通过。
- 串行双包构建：`:codex-runtime:assembleDebug` 与 `:app:assembleDebug --no-daemon --console=plain` 均通过。
- 尚未验证边界（`verification_pending`）：Android 真机同签名双包覆盖安装、真实 ChatGPT OAuth/设备码与额度接口、真机大文件分段写入长任务与断连恢复、真机跨 UID `kiyori_fs_view_image`、真机 320/360/412dp/大字体/TalkBack 与 Perfetto 帧率采样、真实 Codex/DSH 插件安装与远端市场联调。

| 2026-12-22 A–F 批 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 578997834 | `cdc248a06523176c91676962d6108ae876a7cd236096f5d157056b573e0f29f4` |
| codex-runtime-debug.apk | 162880739 | `498959a68a571a83e04128bc1df21aae579603956102f5ab3b36b91e40b0af5b` |

## 2026-12-22 Codex 连接和实际工具复核

从干净的 `main@3fac26ac7` 出发。复现 CLI 目录误路由，核验官方联网和生图的真实声明、事件与产物。
把连接纳入插件列表，统一启停和实际分发，修复会话即选、引擎诊断和设置标题。
保留既有账号、绑定和历史，禁止静默换源或自动付费。以协议回归、定向 JVM、文档检查、双包构建和远端核对为验收，
账号现场与 Android 交互单独记录。回滚通过撤销本轮提交，保留原数据。

补充范围包含两套输入栏的模型胶囊、插件引擎筛选与排序、组件检测状态共享、账号浏览器与工作区、Codex 分组设置。参照 dsh-Go 的分组摘要与渐进展开方式，复用现有 Compose 主题与设置容器。

- 复查发现通用扩展目录向模型暴露仅 CLI 可用的 `search`。已在目录和实际调用两端排除，区分官方搜索、指定网址、宿主搜索。原套餐通道不提供托管生图，另接入官方设备码、独立凭据分区和显式原生绘图开关。
- 2026-12-22 使用桌面同版本 Codex CLI 0.178.0 App Server，当前账号官方登录，模型 `gpt-6.3-astra`。只读临时线程读取 IANA Example Domains，原生生图完成一张 1254 × 1254 PNG（809984 字节）。保留 Kiyori 动态目录声明的独立关键词检索收到 `webSearch` 的 `search` 动作及 18 条结果。非推理校验返回 12 个可见模型，包含上述模型。未读取或迁移凭据，未核算费用。
- 原套餐通道本机模拟请求可见 `web_search`，特定模型同时声明 `tool_search`。按[官方限制](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)，此种声明在套餐接口上不受支持。未将模拟请求计入联网实测，也不自动换用官方账号。
- 定向验证覆盖目录与审批、模型与选择、组件状态、图片解码、事件归属、时间线和设置布局。主应用 12 个测试类共 75 项，配套 `RuntimePolicyTest` 6 项，均无失败或跳过。图库用例在 Robolectric 原生图形模式校验 MIME、坏数据拒绝、原样入库及会话隔离。文档检查覆盖 802 个文件。
- `:codex-runtime:assembleDebug` 和串行 `:app:assembleDebug` 通过。两包 ARM64、版本 0.1.0 (1)、同签名、ZIP 校验通过。主应用 SHA-256 为 `c7a0957ddfb60c8ea4312aec02f44d4ca40bbf0d28e652a68e3f074a8455c89a`，配套应用为 `52ef95c778a72aa291eb31debd002ff624770f0987731592bb45ede25fbacd74`。
- Android 现场保留 `verification_pending`。同签名双包覆盖后，依次验收设置标题、两种输入栏点选与旧线程分支、插件筛选及撤权、组件重检、本人完成设备码登录、搜索来源和图像落盘、退出后不跨分区续聊。桌面同版本测试不覆盖手机的 UID、网络与浏览器回跳。

## 前序实施范围

本专项实施 Kiyori 的统一账号目录（仅新增 Google、ChatGPT、DeepSeek 三项连接，保留既有五账号与原数据）与多执行引擎架构（内置 Kiyori 引擎 + 独立 UID 配套应用 Codex 引擎 + 本机可信配对 DeepSeek Harness 引擎）。长期契约见 [统一账号与智能体引擎契约](../../doc-src/contracts/unified_accounts_and_engines.md)。

## 2026-12-22 多引擎对话全面重构（模型事实、工具目录、压缩状态机、防跳动宿主与 DSH 闭环）

起点 `60d555552`。对照《Kiyori 多引擎对话重构方案》与 `dsh-Go`、`codex-rs`（`rust-v0.178.0`）源码完成五批次端到端重构（`:app` 与 `:codex-runtime` 版本保持 `0.1.0 (1)`）：

1. **会话事实、模型错配修复与安全配置迁移**：`EngineAssembly.prepareCodex` 严格分离「设置默认预设」「当前对话下一轮意图（`choice`）」「最近服务端确认事实（`LocalBindingLink.actualModelId`/`effortId`）」，修复已绑定会话切换模型/强度不生效问题；`SelectionStamp` 补齐 `choiceRevision`、`policyRevision`、`characterRevision`、`grantEpoch`、`declarationFingerprint`；`LocalEngineLinkStore` 实现 schema v1→v2 原子备份迁移（旧 `engineId=codex` 拆分为 Codex 预设、普通新对话恢复默认 Kiyori，显式空工具集合与显式空白补充指令均严格保留）；移除所有 `tools.ifEmpty` 静默重开路径与聊天内 `makeDefault` 写入。
2. **统一工具目录、权限底线与生图/搜索闭环**：新增 `EngineToolCatalog` 与内置「扩展 → 引擎工具连接」管理页 `EngineToolConnectionPage`，统一可见集合、声明指纹、`web_search` 与 `web_open` 权限分离及分页过滤通用扩展目录；关闭 ChatGPT 套餐通道的虚假原生生图宣称，改为显式选择绘图扩展或单密钥 OpenAI 独立 API（每次逐次确认、禁止猜包名、严验 MIME/像素后原子入库）；`ConversationTools` 拆除跨审批与 I/O 全局大锁，改为 `(runId, callId, argsDigest)` 幂等账本、单文件互斥锁与前置 `READ_ONLY` 硬拦截，并输出搜索/绘图包的四段诊断。
3. **手动/自动压缩状态机、完整 Long 用量与正文清洁**：新增 `CodexCompactionCoordinator` 按 `bindingId` 排他调度，`CodexEngineAdapter.executeThreadCompaction` 经 `singleSessionGate` 先挂通知、再 `thread/resume` 加载线程并等待 v2 `contextCompaction` 终态（断线/超时标 `UNVERIFIED`）；`EngineUsageReport` 与 `CodexEventReducer` 完整保留可空 `Long` 的 `last`/`total` 及 `modelContextWindow`；`ChatStatisticsSheet` 新增四块外置引擎视图并移除 Codex 下 Kiyori 摘要阈值控件；`CodexMessageProjector` 在 `finalize` 时不再把未终结工具误写 `status="success"`，`ExecutionBranches` 复用 `VisualAnswerTextExtractor` 保护代码围栏。
4. **防跳动执行详情宿主、统一抽屉高度、角色卡与斜杠菜单**：新增 `ChatTraceDrawerHost` 提升至 `AIChatScreen` 稳定层（消除流转静态/滚动回收重建 Dialog）；`TraceTimelineDrawer` 改为固定高度等宽统计条 + 「有新步骤」胶囊；`ToolCallPairingResolver` 移除 `callId` 键中的 `localIdx` 消除锚点跳动；统一 8 处 AI 对话抽屉使用共享分档高度；淘汰 `CodexControlCenterDrawer` 与 `CodexDefaultsDrawer`，以精简 `CodexPermissionDrawer`、直展全量模型的 `EngineModelPanel` 与 dsh-Go 风格 `EngineManagementPage` / `CodexSettingsPage` 替代（待审查提案与图库移至工作台卡片保留）；`ChatScreenHeader` 恢复角色卡头像与选择器并新增只读风格投影 `EngineCharacterProjection`；新增 `EngineSlashCommands` 接入 `MentionSuggestionPanel` 双分组。
5. **DeepSeek Harness（DSH）本机原生会话最小闭环**：`LocalDshClient` 暴露受限白名单 `DshSessionTransport` 与配对/登录/会话协议三段独立探测；新增 `DshSessionClient`、`DshEventReducer`、`DeepSeekHarnessAdapter` 注册至 `TrustedEngineRegistry`，通过 `prepareExternalTurn` 接入同一发送链，支持文本流式、会话恢复、按 `eventId` 审批与严格匹配活动回合的 `session/cancel`。

### 本轮验证与候选包

- 定向单元测试：`.\gradlew.bat :codex-runtime:testDebugUnitTest --tests "*RuntimePolicyTest" --no-daemon --console=plain && .\gradlew.bat :app:testDebugUnitTest --tests "*ResolveTurnPlanTest" --tests "*CodexDynamicToolsTest" --tests "*CodexRpcTranscriptTest" --tests "*ExternalEngineTurnRunnerTest" --tests "*EngineWorkspacePatchTest" --tests "*CodexImageInputTest" --tests "*ConversationChoiceTest" --tests "*EngineToolCatalogTest" --tests "*DshEventReducerTest" --tests "*ExecutionTimelineTest" --tests "*ExecutionTracePanelUiTest" --tests "*ToolCallPairingResolverTest" --no-daemon --console=plain` 全部通过（0 失败、0 错误、0 跳过）。
- 文档与正式准备检查：`check_documentation.py`（802 文件、0 问题）与 `check_formal_readiness.py --repository . --require-main` 均通过。
- 串行双包构建：`:codex-runtime:assembleDebug` 与 `:app:assembleDebug --no-daemon --console=plain` 均通过；真机现场验收（覆盖安装、真实 ChatGPT 账号切模型/强度、真实绘图扩展与独立 API 计费、官方/宿主搜索、长会话自动/手动压缩、360dp/大字体/TalkBack 抽屉几何及真实本机 DSH Host 会话）保留 `verification_pending`。

| 2026-12-22 多引擎重构 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 563707687 | `dafb72226c0067901781ce99a647b6c20f880d9413c80577813abf7974e86d16` |
| codex-runtime-debug.apk | 162875170 | `b0459d2fca3faf74d687907a899110dc6042041c7804722f43dbbcd5d5b0f884` |

## 2026-12-22 并发崩溃修复、统一默认工作区对齐与稳定性加固

起点 `2637bf57c`。针对真机 `ConcurrentModificationException` 崩溃报告（ID `9070a53c-d379-4a0f-a594-b2efde515c12`）与默认工作区归属反馈，完成全栈并发加固与路径政策对齐（仅修改 `:app`，`:codex-runtime` 无需重装）：

1. **彻底根除 `ConcurrentModificationException` 崩溃**：`ExternalEngineTurnRunner` 使用协程 `Mutex` 严格串行化所有 `sink.onEvent` 与收尾 `render(finalize = true)`，防止 Codex 读取协程与异步动态工具协程并发修改 `LinkedHashMap`/`StringBuilder` 与消息检查点；`CodexMessageProjector` 全方法增加 `@Synchronized` 纵深防御，`CodexEventReducer` 增加 `@Volatile`/`@Synchronized`，`CodexEngineAdapter.calls` 改为并发集合。
2. **默认跟随 Kiyori 统一工作区（`KiyoriArtifactStoragePolicy`）**：移除私有的 `$filesDir/codex_workspaces` 回退，未绑定项目/自定义目录时自动跟随 `KiyoriArtifactStoragePolicy.roots(context)`（默认 Android `/storage/emulated/0/Download/Kiyori/workspace` 与 Ubuntu `/workspace`），产出文件直接可见于 Kiyori 文件管理且与内置 Ubuntu 终端共用绝对路径。
3. **写回校验与交互打磨**：`ConversationTools.commitWorkspaceFileWrite` 严格校验 `PatchProposalRepository.approveAndApply` 返回的 `WritebackResult.Applied` 并在失败时安全清理占位文件或回退原子写入；`ConversationToolsPanel` 支持关闭终态错误提示、本地化断连/忙碌错误并优化三按钮窄屏排版；`HostCodexProxyRelay` 监听队列扩容至 16。

### 本轮验证与候选包

- 定向单元测试：`./gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.runtime.engines.*" --tests "com.kiyori.platform.engines.*" --tests "com.kiyori.platform.accounts.*" --tests "com.kiyori.ui.engines.*" --no-daemon --console=plain` 通过（20 类 60 例，0 失败、0 错误、0 跳过，含 `CodexMessageProjector` 6 线程并发压力测试）。
- 文档与正式准备检查：`check_documentation.py`（801 文件、0 问题）与 `check_formal_readiness.py --repository . --require-main` 均通过。
- 主应用构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过；真机覆盖安装后验证并发工具调用无崩溃、默认工作区读写及文件管理可见性仍保留 `verification_pending`。

| 2026-12-22 崩溃修复与工作区对齐 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 563707695 | `c3b12d9f7c3a1b0076f4487b1ecad90d043187ade1a49e95da9e2199f922a59a` |

## 2026-12-22 真机实测根因修复与四层路径/控制中心重构

起点 `1a4697ac`。针对真机首次测试暴露的 5 类问题与输入栏拥挤反馈，完成前后端根因修复与架构统一（本次仅变更 `:app`，`:codex-runtime` 无改动，无需重装配套包）：

1. **工具声明按组过滤、轨迹去重与失败态修正**：`CodexDynamicTools.declarations(enabledGroups)` 仅向 Codex 声明当前启用的 `kiyori` 工具组（默认不暴露未启用的 `kiyori_image` 与 `kiyori_web_search`，根除 `KIYORI_TOOL_DENIED`）；`CodexEngineAdapter` 复用 Codex 原生 `callId` 合并轨迹段消除重复工具卡片；`CodexEventReducer` 准确识别 `status="failed"` / `success=false` / 非零 `exitCode` 为 `FAILED`（`status="error"`）。
2. **联网搜索、绘图扩展与终端输出修复**：`ConversationTools.handleWebSearch` 修正为真实工具名（已启用 `openai_web_search:openai_search` / `deepseek_web_search:deepseek_search` 与内置 `various_search:search_web`，不再误传 `visit_web(visit_key=query)`）；`handleImageGenerate` 自动发现并激活已启用 `*_draw` 扩展包；`handleTerminalExec` 合并错误码与输出正文并绑定会话工作目录。
3. **Android / 内置 Ubuntu PRoot / 独立对话沙箱 / Codex 四层路径统一**：新增 `CodexWorkspaceRoot`，`EngineAssembly.resolveWorkspaceBindings` 接入 `PRootMountMapping` 同时支持 Android 目录（`/storage/emulated/0/...` 与 `/sdcard` 归一化）、Ubuntu Linux 目录（`/root/...`）及未绑定项目时的独立每对话沙箱目录（`$filesDir/codex_workspaces/<uuid>`，在 PRoot 中挂载至相同绝对路径），彻底消除空白对话 `NO_WORKSPACE_BOUND`；同步修复 `ConversationExecution` 与 `EngineModelPanel` 继承全局 Codex 设置且保存默认时不清空 `tools`。
4. **输入栏减负与底部控制中心升级**：移除窄屏输入栏中拥挤的权限胶囊，在 Agent 与 Classic 两种输入布局的 `Tune` 按钮上以轻量状态点提示非默认权限模式并统一弹出 `CodexControlCenterDrawer`；抽屉内采用全宽四档权限选择卡（请求批准 / 帮我批准 / 完全访问权限 / 仅只读）与工作区/代理路径概览，并支持一键「同时保存为新对话默认策略」。

### 本轮验证与候选包

- 定向单元测试：`./gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.runtime.engines.*" --tests "com.kiyori.platform.engines.*" --tests "com.kiyori.platform.accounts.*" --tests "com.kiyori.ui.engines.*" --no-daemon --console=plain` 通过（20 类 59 例，0 失败、0 错误、0 跳过，含 `CodexDynamicToolsTest` 5 例回归测试）。
- 文档与正式准备检查：`check_documentation.py`（801 文件、0 问题）与 `check_formal_readiness.py --repository . --require-main` 均通过。
- 主应用构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过；真机实测新包文件读写、Ubuntu 终端、官方/补位联网、绘图扩展及底部控制抽屉仍保留 `verification_pending`。

| 2026-12-22 根因修复 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 563707693 | `5ea6055f2e4bb7222b6fb3018cbbc8869a621142f5e9a33a74810b0ad2556e91` |

## 2026-12-22 深度架构升级（全链路代理、过程可视化、三档权限、能力桥接与全页面适配）

起点 `7907a15ad`。本轮完成六阶段端到端重塑，保持 `:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均为 `0.1.0 (1)`：

1. **统一内置代理**：主进程 `OkHttpChatGptOAuthClient`、`ChatGptCatalogClient`、`OidcSignatures`、`CodexImageGeneration` 全面接入 `KiyoriNetworkProxyManager.applyDynamicRoute`；新增 `HostCodexProxyRelay` 与 `:codex-runtime` `CodexNetwork` 认证 CONNECT 中继，使 Codex 流量动态走唯一 Mihomo（并在系统 VPN/PAC 接管时自动交接）；ChatGPT 授权页与用量页在内置代理活跃时默认使用 Kiyori 共享浏览器打开，并支持切换外部浏览器。
2. **协议全事件、三档权限与过程可视化**：`CodexEngineAdapter` 与 `RuntimePolicy` 支持四档策略（请求批准 / 帮我批准 `auto_review` / 完全访问 / 仅只读）、推理摘要、输出详细程度、运行速度、`turn/steer` 实时引导与 `thread/compact/start` 上下文压缩；`CodexEventReducer` 完整解析思考流、官方联网搜索、官方生图 Base64（`imageGeneration`）、V8 代码执行、自动审阅与动态工具；`ExternalEngineTurnRunner` 通过 `CodexMessageProjector` 将完整执行过程流式投影并持久化至聊天气泡（无缝复用 `ExecutionTracePanel`）及 `ConversationAuditRepository`。
3. **官方默认与 Kiyori 能力桥接**：联网搜索与图片生成在 Codex 引擎下默认走 Codex 官方能力（`web_search = "live"` 与官方 `imageGeneration` 内联渲染），同时通过 `kiyori` 命名空间分层动态工具桥接已绑定项目/工作区的文件读写/搜索/编辑（自动记录可撤销 Diff）、Kiyori 终端/Linux、记忆语义检索、对话计划同步及 MCP/Skills/扩展包/子智能体，受三档权限与 `ToolPermissionSystem` 显式 `FORBID` 底线治理。
4. **独立设置页与全对话页面适配**：新增独立 `CodexSettingsPage`（含生效 `config.toml` 只读检视）、输入框权限快捷胶囊与 `CodexControlCenterDrawer`（支持实时 Steer/Queue）；`ChatScreenHeader` 自适应展示 Codex 权限胶囊、真实 Token 用量与一键压缩；左抽屉「最近 / 项目 / 归档」展示 `Codex` 徽标、引擎筛选与删除/改名双向同步；详情「工作台」新增 `CodexWorkbenchRuntimeCard`。

### 本轮验证与候选包

- 定向单元测试：`./gradlew.bat :codex-runtime:testDebugUnitTest :app:testDebugUnitTest --tests "com.kiyori.runtime.engines.*" --tests "com.kiyori.platform.engines.*" --tests "com.kiyori.platform.accounts.*" --tests "com.kiyori.ui.engines.*" --no-daemon --console=plain` 通过（`codex-runtime` 1 类 4 例、`app` 20 类 58 例，0 失败、0 错误、0 跳过）。
- 文档与正式准备检查：`check_documentation.py`（801 文件、0 问题）与 `check_formal_readiness.py --repository . --require-main` 均通过。
- 串行双包构建：`:codex-runtime:assembleDebug` 与 `:app:assembleDebug --no-daemon --console=plain` 均通过；真机代理直连、真实 ChatGPT OAuth 登录、官方生图与终端/文件真机现场仍保留 `verification_pending`。

| 2026-12-22 深度融合 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 563707693 | `b247df895151aa6c4733a9f6e9e3d26d3d191a257987ec36b75a41eb102a0c82` |
| codex-runtime-debug.apk | 162875170 | `b0459d2fca3faf74d687907a899110dc6042041c7804722f43dbbcd5d5b0f884` |

## 2026-12-22 五阶段深度融合

起点 729c5e53a。用户已在手机上确认上版 Codex 可以使用。每个增量保留独立提交，必要时按逆序回退。沿用本机加密映射、Room 35、既有权限与单次发送受理槽。不得默默切换账号、费用或外部服务。

1. 两种输入布局共用会话选择，胶囊与发送冻结一致，分开会话设置和默认值。
2. 从会话解析账号，补齐设置、失败恢复和真实用量。官方没有返回额度时保留用量入口。
3. 验证固定 CLI 下的搜索事件和图片输入，按授权及能力限制请求。
4. 为 Codex 接入按次授权的宿主工具，复用记忆、图片与项目服务。
5. 提供项目审阅、跨引擎分支和多任务管理，保留原会话和受控文件边界。

验证覆盖定向 JVM、实际 app-server 本机夹具、两个 Debug 包及签名、文档、架构基线和新鲜克隆。账号、付费、设备及授权目录现场另验。无安装和线上操作。

### 本轮落地与复核

- 两种对话布局共用模型胶囊。选择按会话加密保存，默认值只为后续合适的对话初始化。恢复线程时仅请求元数据，验证线程、模型与提供方，避免图像历史超过单帧上限。旧线程未注册动态工具时，可手动从原对话建立新分支。
- 诊断补充了用户报告的独立宿主缺失。旧准备脚本只提取主程序，官方归档另有代码宿主。双程序校验与启动结果通过现有握手能力列表传递。保留旧版文字兼容，不开放 Shell、直接文件系统或设备提权。
- 本地验证使用固定 0.178.0 的真实桌面 app-server、临时目录和回环 Responses 服务，不使用用户凭据。运行 `tools/android/test/codex/smoke_local_app_server.py <cli>` 及 `--code-host` 两种模式。前者验证动态工具往返，后者显式打开测试代码模式，执行 JS 加法返回 42。两者都检查图片传入、搜索开关、恢复后请求历史增长和返回元数据。此凭据模式的额度调用返回需账号鉴权，界面不推测套餐余额。
- 使用 Gradle 执行 `:buildSrc:test` 定向用例、`:codex-runtime:testDebugUnitTest`、`:app:testDebugUnitTest` 定向用例，覆盖配置修订、账号隔离、工具参数、图片容器、授权、冲突撤销、分支内容、排队中止、设置与本地化。无效图片最初被测试解码器接受，已补充文件头检查。主应用 91 项、组件 3 项、构建校验 1 项均通过，零跳过。
- Python 项目入口运行 `ci/script/check_architecture_boundaries.py --repository . --json` 返回非零，忽略行号后与基线相同，399 条既有诊断，本轮零新增。未修改检查规则。CI 范围分类测试 21 项通过。
- 现场仍待验证。用同签名主应用和配套包覆盖更新，检查「代码执行宿主已通过启动检查」。在新对话测试 JavaScript、搜索及图片理解，检查实际模型可用性、授权到期、离线撤销和重启。另行确认付费生图、真机无障碍、大字号、横屏、多会话切换和文件写回。桌面测试未访问用户项目或真实付费服务。

### 五阶段候选包

首次主应用打包暴露 Compose 的 `return@key` 在两个生成类中留下 5 处非法 DEX 标记。拆出函数并将空会话检查前移后，`javap` 检查为零，再次运行上述定向测试、`:codex-runtime:assembleDebug` 和串行 `:app:assembleDebug --no-daemon --console=plain` 均通过。两个包的签名一致，`zipalign -c -P 16 4` 通过。只在配套包检测到两个锁定的 ARM64 程序，主应用 DEX 中可见本地配置的公开 Web 客户端 ID，未检出 Google 客户端密钥前缀。

| 2026-12-22 Debug 包 | 字节 | SHA-256 |
| --- | ---: | --- |
| app-debug.apk | 555345182 | `a27153d858db3c0fd1d35571c6502b107bade6287943defc69a6ef81edf9e0fa` |
| codex-runtime-debug.apk | 162870152 | `e09d809f777d997f6c7e848e451ebf3b2d7c1698b49b01e7609d13c06c03e042` |

## 2026-12-22 实机反馈与修正计划

基线 725b9c8f2。用户确认套餐已授权并曾读到 9 个模型，授权页同时显示浏览器倒计时。安装配套应用后检查显示故障，未见 CLI 版本。先验证包、签名权限、绑定和握手，按失败阶段给出用户操作与脱敏诊断，再验证可执行文件探测与真实重试。为配套应用增加受同签名权限保护的手动本机自检入口。账号状态与授权事务分开呈现，保留原授权和会话。只增补诊断信息，保持 AIDL 和持久化格式，旧包组合须能明确提示能力边界。回滚可还原本轮工作区差异，无需清除数据。

验收包括错误阶段和脱敏映射、首次失败后重试、登录状态变化、双 APK 构建与签名、组件清单和定向回归。手机启动、授权和计费继续单独记录。

### 反馈修正与验证

- 从旧版显示条件可知，未显示 CLI 版本时主应用没有取得通过校验的握手结果。无法单凭这一点区分安装、签名、服务连接和握手中的具体失败，也无法把安装工具的 PackageManager 堆栈归因到 Kiyori。
- 引擎页和对话入口统一读取连接层的诊断结果，区分 5 个步骤。新增受签名权限保护的独立自检页。版本检查不接收推理凭据，每次重试重新探测。IPC 1.1 不改变 Parcel 格式，保留与 1.0 组件的握手兼容。
- 当前授权和浏览器操作分开显示。套餐可用时以刷新模型为主操作，重新授权需确认。已核对 7 种语言的 41 项新增文案键。架构检查曾因界面直接引用 IPC 新增 4 条，调整后与 725b9c8f2 同为 399 条，按引用行号归一化后无增减。
- 手机上的首次连接、进程能否启动、独立自检界面、实际模型请求及计费保留 verification_pending。使用同签名配套包覆盖更新，保留主应用数据。若仍失败，仅需记录检查步骤和诊断码。

### 2026-12-22 诊断版候选产物

主应用 17 类 77 例和组件 3 例均通过，无失败、错误或跳过。Robolectric API 35 模拟不同签名、权限拒绝、自检目标、绑定失败、超时、空绑定、拒绝握手和再次连接。首次组包在资源移动后引用旧索引，按最终资源重新编译并串行执行 :app:assembleDebug 通过。使用 apksigner、aapt2 和 zipalign 核对两个 Debug 包，签名一致、版本与组件权限符合契约，ARM64 程序与锁文件摘要一致。

| Debug APK | 字节 | SHA-256 |
| --- | ---: | --- |
| com.kiyori | 570363561 | 164580576f64aab28e62f12db037419fd839f23267957072b4006f1a139486d1 |
| com.kiyori.codexruntime | 137580674 | 6f13f7f9e6e35804bbf0e974ec32adddf802ed6e7d74f88be87315a1f0edfe50 |

## 2026-12-22 接续计划

从干净的 main@3f6c596dd 接续。按实际用户操作复核上轮记录。先闭合 Google 选择器、两家 OIDC 验签和 ChatGPT 单次回环，再配对本机 DSH，最后核验 Codex 可执行输入、组件协议和对话入口。界面只显示当前可用操作，费用与文件访问须在发送前明确。

验收覆盖错误回调后正确回调、取消和重登、签名与主体、Host 状态和真实 CLI 协议、双 APK 内容与签名。执行定向 JVM、文档、正式准备和串行构建检查。保留旧数据和现有模型配置，禁止隐式切换付费来源。真机与账号现场单列，未授权安装、外部账号操作及发布。回滚用反向提交恢复该基线，保持 Room 35。

### 接续结果与验收边界

- 2026-12-22 核查时，上轮浏览器等待没有闭合真实回调，Google 缺少选择器和实际验签，DeepSeek 没有可用的本机传输，旧配套包只有约 2.6 MB。账号页现在区分身份、套餐、API 配置和 DSH 配对。引擎页按状态显示下一步，移除了没有执行逻辑的停止、清理和默认切换操作。
- Android 端接入 Credential Manager、固定公钥来源的 OIDC 验签、进程持有的 ChatGPT 回环事务及 DSH 本机配对协议。Google Web 客户端 ID 由构建者本地提供，不进入仓库。第三方客户端密钥不属于移动端配置。
- 前台空白对话可显式选择 Codex，复用统一受理槽、Room 绑定和加密线程映射。仅开放 L1 文字。项目工具、代码写回、原生引擎套餐直连未开放。引擎选择、续聊、取消及计费边界见[正式契约](../../doc-src/contracts/unified_accounts_and_engines.md)。
- 通过项目 Python 执行 tools/android/test/codex/smoke_local_app_server.py 并传入锁定版本的桌面 CLI 路径。真实子进程使用配套策略及本机 Responses 夹具。首轮和重启恢复各发一次请求，输入历史从 4 项增长至 6 项。检查流式响应、关闭存储、关闭读图、子智能体及自动目标工具。此证据不覆盖真实 API 计费或 Android 进程。
- 架构检查通过独立起点副本对照。check_architecture_boundaries.py 在起点与暂存候选各报 399 项，忽略行号后仅原有 ARCH008 记录的实际摘要变化，对应 Google Play 服务 package 查询。未更新全仓历史快照。CI 分类测试 23 例、文档检查 801 文件及正式准备检查通过。
- 设备验收保持 verification_pending。分别需要登记过包名及签名的 Google Play 服务设备、实际 ChatGPT 账户与同一设备上的可信 DSH Host。验证浏览器取消、错误回调、切工作区、退出和重登。另需在同签名双包的 ARM64 设备核对握手、文本首轮、停止、重启续聊、断线不重发，并以窄屏、大字体和 TalkBack 检查布局。未安装应用，未使用真实账号，未产生付费请求。

### 2026-12-22 接续候选产物

- 首次编译修正 Row 布局与资源。首次执行刷新取消测试时，编译器已读入旧实现，新增测试复现失败。重新编译后通过字节码核对清理逻辑并复跑同一断言。主应用 15 类 72 例、配套应用 2 例、构建逻辑 1 例均通过，0 失败、0 错误、0 跳过。最终串行 :app:assembleDebug 通过。
- apksigner 校验两个 Debug APK 同签名。aapt2 核对包名和版本。主包 DEX 核验公开 Web 客户端 ID，未发现客户端密钥前缀。仅配套包携带锁定的 ARM64 可执行文件，包内 SHA-256 以及策略、许可和声明均与输入相符。

| Debug APK | 字节 | SHA-256 |
| --- | ---: | --- |
| com.kiyori | 555114178 | a0548a72fc3ce9718403f6e58cd8a16e1db904c5f9674e917a18695a1928a1a4 |
| com.kiyori.codexruntime | 137504364 | 91f309123284f1c377365d85b447cb4a77aab480c87f02953d50c6d2d9827cdb |

## 上轮范围与边界

- **产品范围**：只新增 Google、ChatGPT、DeepSeek 三项连接；保留 Kiyori、GitHub、哔哩哔哩、豆包、Bangumi 现有入口、顺序与持久化存储。
- **必做引擎**：内置 Kiyori 引擎（含 ChatGPT 套餐受限 Responses 直连）与独立 UID 配套组件 `:codex-runtime` 驱动的 Codex 引擎；未来 DeepSeek Harness 引擎通过 `fake-dsh` 测试适配器验证契约扩展性，不提前展示未实现入口。
- **版本合同**：`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持未发布开发期 `versionName = "0.1.0"`、`versionCode = 1`。
- **证据边界**：本地 JVM 单测、Rust 单测、静态协议锁与 Debug APK 构建结果均单独记录；当时真实付费 OAuth 授权、GMS 真机登录、Android aarch64 Codex 二进制打包及真机跨进程隔离均保留 `verification_pending`。

## 上轮批次实施状态（B0–B7）

| 批次 | 内容 | 状态 | 备注 |
| --- | --- | --- | --- |
| B0 基线 | 核对基线 `6f76a3a2`、既有账号与 DeepSeek 调研文档、创建专项索引与契约 | verified | 仓库与工具链核对完成 |
| B1 风险验证 | 采集宿主机真实 `codex-cli 0.178.0` JSON Schema（v2 SHA-256 `7ff933f0...`），锁定 `config/agent-runtimes/codex.lock.json`，建立 `:agent-runtime-contract` 与 `:codex-runtime` | partial | 协议锁与模块构建完成；Android aarch64 ELF 打包保持 `verification_pending` |
| B2 领域与迁移 | 纯 Kotlin `capability/accounts` 与 `capability/engines`（含纯函数 `ResolveTurnPlan`）、Android Keystore AES-GCM `DeviceRegistrationStore`、`GrantCoordinator`、Room 35 `MIGRATION_34_35` 四表、`LocalEngineLinkStore`、数据库恢复代际失效与 `package-ownership.toml` | implemented | 待真机 Room 迁移与覆盖升级实测 |
| B3 三个账号 | `GoogleConnectionOwner`、`ChatGptConnectionOwner`（动态注册回环 + `models[]` 目录）、`DeepSeekAccountBridge`（Host 脱敏桥）与 `DeepSeekApiProjection`（单密钥查余额）、账号中心 UI、引擎管理页、路由搜索与 7 套语言资源 | implemented | 真实 OAuth 与 GMS/DSH 真机现场保持 `verification_pending` |
| B4 套餐直连 | Rust `chatgpt_plan.rs` + `RequestConfiguration.access_profile`、Kotlin `AccountInferenceProfile` / `ChatGptPlanTransport` / `ModelCapabilityProfile` 认证模式隔离 / `AIServiceFactory.createAccountService` / `MultiServiceManager.acquireServiceForPlan` / 非恢复型执行账本过滤 | implemented | Rust 与 Kotlin 合同单测覆盖；真账号端到端保持 `verification_pending` |
| B5 Codex 融合 | `RuntimeConnector`（签名校验 + Binder + 管道）、`CodexRpcPeer`、`CodexEventReducer`、`CodexRecovery`、`CodexEngineAdapter`、`PrepareTurnUseCase`、`TurnPublicationPort`、`ExternalEngineTurnRunner`、`EngineAssembly` 与共享准入槽位接入 | implemented | JSONL/分片/恢复/fake-dsh 单测覆盖；真机 CLI 运行保持 `verification_pending` |
| B6 代码工作流 | `EngineToolBroker`（严格四工具白名单）、`WorkspaceGrantStore`（敏感文件/软链/穿越排除）、`PatchProposalRepository`（基线校验、原子写回、冲突与撤销）、`EngineSelectionSheet`、`EngineActivityPanel`、`EngineApprovalSheet` 与 `ConversationChangesTab` 候选补丁审阅区 | implemented | 样本 B 工作流单测覆盖；真机 UI/大字体/TalkBack 保持 `verification_pending` |
| B7 集成验证 | Rust 单测、定向 Android JVM 单测、文档目录检查、`:codex-runtime:assembleDebug` 与串行 `:app:assembleDebug` | verified | 本地静态、单测与双 APK 构建均于 2026-12-22 实测通过；真机 OAuth/GMS/DSH 与 aarch64 二进制保持 `verification_pending` |

## 上轮关键验证与待验收记录

```yaml
case: B1-Codex-Schema
status: verified
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
observed_date: 2026-12-22
evidence_kind: host_real_cli_schema
runtime_version_and_schema_digest: "codex-cli 0.178.0 / v2=7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224"
expected: "生成真实 app-server JSON Schema 并锁定方法集与摘要"
observed: "成功生成 36+ schema 文件并登记至 config/agent-runtimes/codex.lock.json 与 tools/android/test/codex/"
```

```yaml
case: B7-Local-Tests-And-APK-Builds
status: verified
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
observed_date: 2026-12-22
evidence_kind: local_unit_static_and_debug_apk_build
expected: "Rust 单测、16 个定向 Android JVM 测试类、文档与正式准备检查、:codex-runtime:assembleDebug 与串行 :app:assembleDebug 全部通过"
observed:
  rust_tests: "cargo test --locked -p kiyori_core -> 142 passed, 0 failed"
  android_jvm_tests: "16 test classes, 85 tests, 0 failures, 0 errors"
  docs_and_readiness: "check_documentation.py (801 files, 0 issues) + check_formal_readiness.py PASS"
  codex_runtime_debug_apk:
    path: "build/android/codex-runtime/outputs/apk/debug/codex-runtime-debug.apk"
    size_bytes: 2622104
    sha256: "ecc39278402027c8c42d95dc4cf7cb9b560c46279eeaaecd54a86ab16ab42406"
  app_debug_apk:
    path: "build/android/app/outputs/apk/debug/app-debug.apk"
    size_bytes: 554761370
    sha256: "85824926fd5be29c0c3b43153f14037ae3b93367e622b12499149a6efca9fb3b"
```

```yaml
case: EN03-Android-Real-CLI
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
evidence_kind: android_real_cli
expected: "独立 UID 配套应用在 Android 真机启动真实 codex app-server 并完成多轮 thread/resume"
observed: null
blocking_reason: "尚未打包经可复现验证的 Android arm64-v8a libcodex_cli.so 及真机授权现场"
```

```yaml
case: AC03-AC08-AC10-Live-OAuth
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
evidence_kind: device_live_oauth
expected: "真实 Google Credential Manager、ChatGPT 套餐 OAuth 授权与 DSH Host 账号登录真机验收"
observed: null
blocking_reason: "本地构建环境无真实第三方 OAuth 凭据与真机 GMS/DSH 运行现场"
```
