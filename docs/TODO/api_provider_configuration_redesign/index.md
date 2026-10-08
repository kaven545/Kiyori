# 模型与 API 供应商及协议重构

## 2026-09-17 Responses 工具事务与回答保存修复

状态：`local_complete / verification_pending`。起点
`main / 28c2e88e7bd67454243cc6bc2dff4cb58b94a111`，起点工作区干净。
本轮依据用户新诊断处理工具调用反复续答、完成后重放报错和正文截断；附件中的历史命令与
凭据只作背景，不扩大当前授权。用户授权本轮修复后全部提交推送，不操作设备。

诊断事实：实际端点为 Responses；九次 Provider HTTP attempt 均完成，前六次原生调用
出现在思考标签内，宿主误判为纯思考并重复续答。最后两次工具真实完成，最终保存却因
`TOOL_TRANSACTION_TEXT_BOUNDARY` 在首个调用处截断，消息只剩思考前缀。

实施与验收计划：

1. 用本地 HTTP 流复现 reasoning → function_call → completed，验证真实工具提取及历史闭合。
2. Responses 按身份与索引累计调用，区分增量与完成快照；整组验证成功后在思考、正文之外
   发布工具，覆盖并行交错、重复字符、迟到快照、缺终态、失败和取消，不伪造结果或重发。
3. 核查非流式顺序与失败持久化，纠正把本地处理失败统称为传输中断的提示。
4. 执行相关回归、必要完整 JVM 回归及串行 Debug 构建，更新正式契约；审查精确文件清单后
   提交推送并核对远端 ref。设备与真实中转现场保留 `verification_pending`。

风险与回滚：原生工具仅延迟到 Provider 成功终态交付，上层原本也在流结束后执行工具；
正文与思考保持实时输出。严格闭合检查、工具身份、协议选择及执行账本不变。回滚以本轮独立
提交为单位，不修改已保存的用户历史、不触碰 `libraries/terminal`。

已完成的根因验证：使用本地 MockWebServer 驱动真实 Provider。在旧 `OpenAIProvider`
上，`responsesReasoningThenToolIsExecutableAndReplayClosed` 断言失败，输出确为
`<think>…<tool_…>…</tool_…></think>`；本轮修复后通过。同批五个套件共 83 项测试，
0 失败、0 错误、0 跳过，覆盖 Responses 并行工具、迟到思考、重复字符分片、done 先到、
完整快照补齐、缺失/冲突身份、坏参数、禁用原生模式、失败/取消/缺终态、非流式 Chat 顺序及
实际工具提取、重放闭合、失败保存完整正文。随后补充 Chat finish reason 后完整快照正文的
顺序断言，纳入最终完整回归。文档检查 525 文件零问题、正式开发准备通过。

实现收口：移除旧 Responses 逐片 XML 拼接及自动补闭合路径；原生调用只从整组已验证数据
生成 XML，参数错误不能改为 `{}`，也不再记录原始参数。七语言失败提示及审计摘要统一为
“未正常完成／已保存可安全恢复内容”，不再把协议错误等同于传输中断。

验证边界：本轮未调用附件中的凭据或执行历史命令，未操作设备；真实中转、目标 Android
与旧对话恢复保持待验收。诊断中的原始回答仍可在审计 delta 中追溯，但已被旧版本截掉的
消息投影不会因升级自动重建，不宣称已恢复用户数据库。

最终本地证据（2026-09-17）：

- 完整 `:app:testDebugUnitTest --no-daemon --console=plain`：519 套件、3152 测试，
  0 失败、0 错误；1 项既有 `BilibiliMediaLiveTest` 跳过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功；唯一 Launcher、Script Proxy
  与 Player Runtime 打包校验通过，`apksigner verify --verbose` 通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`com.kiyori / 45 / 0.1.0`，
  487177631 bytes，生成于 15:02:19（Asia/Shanghai），SHA-256
  `DBA32C3D547C1F966F73D9240B142F60CB0F9DAE4AAE1F6049F85CA019B60470`。
- 正式准备 `check_formal_readiness.py --repository . --require-main` 与架构
  `check_architecture_boundaries.py --repository . --require-main`（m03）通过；
  七语言 XML 可解析，差异空白检查通过。文档使用本轮起点 SHA 检查。
- 本轮交付允许清单仅含 16 个源码、测试、资源与正式文档文件；APK、原始诊断、凭据、
  任务日记及 `work/` 过程文件不进入提交，`libraries/terminal` 没有改动。提交后核对候选卫生检查、
  新鲜克隆和远端 main；现场复测与远端 CI 不由本地结果代替。

## 2026-09-17 中转模型工具协议修复

状态：`local_complete / verification_pending`（客户端实现、真实协议对照、回归与 APK 完成；
设备和中转服务限制分别待验收）。起点
`main / db26b9226c6fd5d0bb395958d7fd4c552395a185`，工作区干净。

本轮目标是修复官方与中转 DeepSeek 在不同供应商、显式 API 协议、流式及 ToolCall
开关下的工具发现、调用与续轮；同时修复共用窗口页普通/无痕标签居中。用户授权三个指定
端点的真实测试及最终提交推送；不操作设备，不改协议选择，不新增自动重发或模型回退。

实施计划与验收：

1. 调查注册 → 权限过滤 → 提示词/schema → Provider → 流解析 → 工具历史闭合。
   用合成工具验证 Chat、Responses、Anthropic 的原生/XML 模式，独立记录远端不支持。
2. 修复原生模式仍注入 XML 包激活示例的矛盾；明确基础工具与按需激活扩展的发现路径，
   清单构造失败必须显式失败，不能静默发送无工具请求。完善 ToolCall 开关说明。
3. 对已知 DeepSeek 模型别名按所选协议编译推理控制与历史，保留供应商身份与端点，
   不把中转识别为官方。修复 typed TOOL_CALL 推理重放。
4. Chat 工具分片按 index 缓冲，在成功终态完整验证后交付；覆盖交错并行、分片名称、
   重复参数片段、完整 message 快照、身份冲突、截断及取消。正文继续实时流式显示。
5. 共用窗口标题按整体内容居中；针对协议与风险执行 JVM 回归，再串行构建 Debug APK。
6. 文档/差异/凭据/子模块与候选树审查后提交推送，核对本地及远端 ref。

回滚点为本轮起点提交；用后续 revert 回退本轮精确变更，不覆盖其他工作。
真实 API 探针不执行文件、设备或其他副作用，凭据只在进程输入中使用。远端结果不能证明
Android 完整运行链路；设备交互与用户现场验收保留 `verification_pending`。

调查事实：三个端点在 33 个合成工具中均成功返回过指定原生调用并完成流式结果续答；
sekirocloud 一次非流式响应额外选择了一个工具，严格选择断言未通过。模型口述工具清单
不等于工具可用性证据；基础清单以 `getAIAllCategories*` 为准，扩展通过包机制发现。

### 根因与本轮修复

- 原生模式包目录仍嵌入 XML 激活示例，形成两套调用指示；现在按模式生成。
- 原生 `use_package` schema 缺少扩展目录。统一 `PackageDiscoveryCatalog` 投影，按已有
  角色权限从同一 registry 读取，供 system 与原生函数描述共同使用。激活必须真正成功。
- 通用供应商下已知 DeepSeek 模型缺少推理控制/历史重放；按模型与显式协议适配，保留端点
  与供应商身份。修复 DeepSeek typed TOOL_CALL 未提取 reasoning 的遗漏。
- Chat 在工具 index 切换时尝试闭合，可能破坏交错参数；现在成功终态前按 index 缓冲并整组
  验证。完整 message 的工具快照不再漏掉，delta 与快照语义分开，重复片段不会被误当快照。
- `package_proxy.params` 历史重放原先变成 JSON 字符串；Chat/Responses、Anthropic、Gemini
  与本地结构桥均经现有对象解析器还原，保留嵌套参数类型，不猜测普通字符串参数。
- 工具清单失败原先返回 null，导致静默发送无工具请求；改为传播失败和取消。
- 模型检测原先固定非流式且未应用当前思考设置；现在固定当前设置，增加独立 system 随机
  指令检测。七种语言同步 ToolCall 说明、系统指令测试标签与未验证提示。
- 窗口总览标题的填满权重改为内容宽度权重，普通/无痕标题与计数组合在各自半宽内居中。

### 真实端点证据（2026-09-17）

只发送合成测试内容，不运行真实文件/终端/设备工具；凭据不进入仓库或结果记录。
请求采用明确协议地址、单次 POST、禁用重定向；超时/失败不自动重发，不探测其他模型。
Chat 为 `/v1/chat/completions`，Responses 为 `/v1/responses`；官方 Anthropic 为
`/anthropic/v1/messages`，中转按 `/v1/messages` 测试。首次官方 Anthropic 误用通用路径的
四次 404 属于探针路径错误，已纠正，不作为供应商不支持的证据。

| 端点/模型 | 原生与 XML 流式矩阵 | 扩展发现三步往返 | 明确限制 |
| --- | --- | --- | --- |
| `api.deepseek.com / deepseek-flash` | Chat、Responses、Anthropic × 原生/XML × 思考开/关，共 12 组合通过严格随机结果续答 | 目录进入 schema 后激活、嵌套参数代理调用与随机结果完全匹配 | 仍非 Android 设备实测 |
| `sekirocloud.shop / deepseek-v4-flash` | Chat/Responses 原生有真实调用；XML 四组合未按 system 调用，严格最终格式断言未通过 | system-only 目录猜成 `browser`；相同目录进入 schema 后三步调用与结果读取成功 | system/developer/instructions 指令对照均未遵循；Anthropic 当前分组 403；最终回答有额外文字 |
| `pipio.io / deepseek-v4-flash` | Chat 原生成功过；严格单工具矩阵仍有参数/格式未验证；Responses 出现 502 与超时 | system-only 目录猜成 `browser`；相同目录进入 schema 后三步调用与结果读取成功 | Anthropic 严格往返未验证；回答中出现 Nation2API 名称；不将其宣称为官方直连语义 |

三步对照的每个样本使用独立随机包名与随机最终结果；用户任务不暴露包名。两个分组的请求
结构区别是目录是否同时进入 `use_package` schema；工具结果给出精确的 `package:tool`、嵌套对象、布尔与数组参数，
成功必须按返回定义调用后从结果读出随机值。三个端点 schema 版本均成功；这是合成工具
协议往返证据，不是实际 Android 浏览器或终端执行验收。

独立系统指令对照：官方和 pipio 的 Chat system/user 均通过；sekiro 的 Chat system 与
Responses system/developer/instructions 均未遵循，Chat user 对照通过。由此能确认这些
请求的可观察行为，无法证明服务端内部丢弃、替换还是模型忽略。未实现 user-role 旁路。

协议依据：[DeepSeek 工具调用](https://api-docs.deepseek.com/guides/tool_calls/)、
[思考模式](https://api-docs.deepseek.com/guides/thinking_mode/)、
[Anthropic 地址](https://api-docs.deepseek.com/guides/anthropic_api/)。官方协议资料不保证
任意中转具备同等支持，也不能证明模型自报的身份或工具目录真实。

### 本地验证与交付边界

- 最终 `.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`：
  `BUILD SUCCESSFUL in 2m 21s`，518 个 JUnit 套件、3137 tests、0 failures、0 errors、
  1 skipped。跳过项为原有 `BilibiliMediaLiveTest.explicitMediaSamplesUseTheProductionRangeDownloader`，
  本轮未启用该无关在线媒体测试；新增中转适配与系统指令测试均执行通过。
- `check_architecture_boundaries.py --repository . --phase m03 --require-main`、
  `check_formal_readiness.py --repository . --require-main` 与 `git diff --check` 通过，
  未修改架构快照或降低断言。`check_documentation.py --base db26b9226c6fd5d0bb395958d7fd4c552395a185`
  检查 525 个文档、0 问题；README 未改。
- 最终 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：
  `BUILD SUCCESSFUL in 1m 40s`，238 tasks，23 executed、215 up-to-date；唯一 launcher、
  script proxy 与 player runtime packaging 校验通过。
- `apps/android/build/outputs/apk/debug/app-debug.apk`：2026-09-17 14:20:14 +08:00，487177519 bytes，
  SHA-256 `6EA0DD8C36EAF2A6B6F6720FD78EE720BCEFFEBE2F0CD32380B36CA25BDB38D0`。
  `aapt dump badging`：`com.kiyori / 45 / 0.1.0 / min 26 / target 34 / compile 37 / arm64-v8a`。
- libraries/terminal 保持 `bc4aeed3e791f0a6157496f3859f70357766f90f`，无子模块修改。
  交付只包含本轮客户端、测试、七种语言资源和权威文档；测试凭据、探针日志与 APK 不入 Git。
- 本轮未安装 APK、未操作设备；首页与浏览器两个窗口入口的实际视觉，以及 Android 上的
  长会话、多包调用、网络代理与供应商现场验收仍为 `verification_pending`。
  sekiro 指令遵循/403、pipio Responses 502/超时属于已观察到的剩余外部限制，不能宣称所有
  供应商、协议与模型组合都已稳定通过。

## 目标、范围与状态

状态：`AUTO-DETECTION REMOVAL, DRAWER UNIFICATION AND RESPONSES TOOL FIX IN PROGRESS / PRIOR DELIVERY COMPLETE`。

2026-08-21 用户再次调整当前方案：彻底删除“API 协议自动识别”，将当前仓库全部底部
`ModalBottomSheet` 统一为浏览器书签、历史和下载共用的三态抽屉，并修复 DeepSeek 及其他
Responses 供应商的工具调用结果关联。当前任务的唯一详细设计、12 处迁移矩阵和验收边界见
[`09_auto_detection_removal_drawer_unification_and_responses_tools.md`](09_auto_detection_removal_drawer_unification_and_responses_tools.md)。
本文件下方关于自动识别“保留并修复”的描述只属于上一轮历史实现，不再代表当前目标。

2026-08-21 用户复核后纠正了分组和协议范围：不设置“主流供应商”独立分类；OpenAI、
Anthropic 应位于国际供应商顶部，DeepSeek 应位于国内供应商顶部；供应商名称需要统一重命名，
并且协议选项必须逐供应商研究，不能只覆盖 OpenAI、Novita 和 Other。下方先前本地验证证据只
代表被纠正前的实现快照，不再构成当前最终交付证据。

本专项承接 2026-08-21 的中断任务，重构以下入口：

`软件首页 → AI助手 → 模型与API → API提供商`

目标是让用户先选择一个清晰的供应商，再在供应商配置内部选择实际协议、端点和协议相关
能力；同时修复当前 OpenAI Responses、Anthropic-compatible 端点和思考模式的运行时错配。

本轮 DeepSeek/多协议/长上下文后续方案不在本专项创建第二份协议架构；provider/protocol
能力边界、DeepSeek Responses replay-only 约束、canonical request 和 usage 语义统一见
[`../unified_model_capability_and_resumable_execution/06_deepseek_long_context_cache_and_usage_plan.md`](../unified_model_capability_and_resumable_execution/06_deepseek_long_context_cache_and_usage_plan.md)。

范围包括：

- 供应商身份、协议、端点默认值和协议选择器
- 供应商分组、排序、搜索、名称、摘要、颜色和按钮布局
- 现有模型配置 JSON、DataStore、连接测试、模型列表、AIServiceFactory 和请求编译链
- 普通思考模式与 `gpt-5.6*` 五档 reasoning effort
- 定向 JVM/Kotlin 验证、正式开发准备门禁、Debug APK、Git 审计、提交并推送 `main`

非目标：

- 不复制 sub2api/new-api 的计费、渠道权重、负载均衡、配额、运营后台或数据库
- 不操作设备、不安装 APK、不执行 Release/签名发布
- 不新增第二个模型配置状态 owner、第二份供应商存储或隐藏协议切换
- 不通过静默吞错、自动改写用户端点或未声明的协议切换掩盖配置错误

## 已验证基线

- Kiyori：实现前基线为 `main@d802052b6d247556f32509bd611a0d015808b590`，本地 `main`、
  `origin/main` 一致。
- `D:\10_Project\sub2api`：`main@3548256745c2168caf63e68963f2791834353eef`，干净。
- `D:\10_Project\new-api`：`main@f116414284162ad15d8925f7bca494c109b83e93`，干净。
- `python -B ci/script/check_formal_readiness.py --repository . --require-main` 已通过。
- Kiyori 尚未公开发行；本专项按未发布版本清理重复可见入口，但不删除仍被持久化、运行时、
  审计、备份或工具协议引用的旧标识。

## 设计决策

1. `ApiProviderType` 不再作为用户界面的协议目录。它仍保留为兼容枚举和供应商/运行时标识，
   新增序列化的 `ApiProtocol` 字段承担 `OPENAI_CHAT_COMPLETIONS`、`OPENAI_RESPONSES`、
   `ANTHROPIC_MESSAGES` 和 `PROVIDER_NATIVE` 四种协议语义。
2. 旧 JSON 没有 `apiProtocol` 时，根据 `apiProviderType` 和明确的旧端点规则推导协议；
   旧的 `OPENAI_RESPONSES`、`OPENAI_RESPONSES_GENERIC`、`ANTHROPIC_GENERIC` 等值继续可读。
   新 UI 不再显示这些重复入口，保存新选择时写入供应商身份加协议。
3. 所有可见供应商都由 `ApiProviderConfigs` 显式登记默认协议和完整协议列表；多协议供应商
   显示协议选择器，单协议供应商不显示无意义的单选控件。DeepSeek、阿里云百炼、OpenRouter、
   火山方舟、MiMo、LM Studio、Ollama 等已按各自能力登记，不能只覆盖 OpenAI、Novita 和
   Other。Anthropic-compatible 端点必须进入 `ClaudeProvider`，不能继续由
   `OpenAIProvider` 处理。
4. 供应商列表只保留国际供应商、国内供应商、本地与自定义、ToolPkg。OpenAI、Anthropic
   位于国际供应商顶部，DeepSeek 位于国内供应商顶部；不存在“主流供应商”独立分类。
5. 用户已有五档思考滑杆不变。普通 OpenAI Chat / Responses profile 使用
   `low/low/medium/high/high` 的显式 wire 映射；`gpt-5.6*` 使用
   `low/medium/high/xhigh/max` 五档映射。关闭思考时发送 `none` 的协议只对已声明
   reasoning 能力的 OpenAI 请求生效。
6. 不根据任意模型名称猜测 Codex 专属的 `xhigh/max`。只有 `gpt-5.6` 前缀进入 Codex
   五档 profile；普通 OpenAI profile 只声明标准三档。
7. endpoint 补全必须以 `ApiProtocol` 为主入口，旧的 `completeEndpoint(endpoint, providerType)`
   继续保留并委托到旧 ID 的协议推导，以保护既有测试和调用者。
8. 协议始终由用户显式选择并保存为具体 `ApiProtocol`；切换供应商时只应用 catalog 的明确
   默认协议。不存在自动识别入口、自动协议状态或运行时协议切换。

## 阶段状态

1. [DONE] 研究 Kiyori 当前供应商枚举、持久化、UI、请求工厂、端点补全和思考编译链。
2. [DONE] 对照 sub2api/new-api 的供应商/平台、协议/relay format 和表单组织方式。
3. [DONE] 冻结目标数据合同、UI 信息架构、思考模式和兼容边界。
4. [DONE] 重做无“主流供应商”的展示策略、统一命名和逐供应商协议矩阵。
5. [DONE] 按新矩阵修订协议选择器、自动识别、默认端点、连接测试、模型列表和运行时路由。
6. [DONE] 资源、文档、定向/完整测试、formal readiness、Debug APK 和产物审计已重新通过。
7. [DONE] 精确 Git 审计、提交、推送和远端 ref 对账。
8. [DONE LOCAL / PENDING DEVICE] 本轮删除自动识别、统一底部抽屉并修复 Responses 工具调用
   的本地实现与自动化合同已完成；目标设备上的供应商弹层、协议切换、保存、连接测试、Back、键盘、
   滚动和真实服务请求验收。

各阶段的文件范围和验收命令见下列分项文档。

本轮后续需求、根因、方案取舍、里程碑和验收矩阵见
[`08_followup_interaction_and_reasoning_design.md`](08_followup_interaction_and_reasoning_design.md)。

本轮新决策与当前实施状态见
[`09_auto_detection_removal_drawer_unification_and_responses_tools.md`](09_auto_detection_removal_drawer_unification_and_responses_tools.md)。

上一轮后续范围如下；其中自动识别已被本轮新决策删除：

- 上一轮曾修复配置阶段自动识别；当前实现和资源将在 M11 中彻底删除；
- 国际供应商新增 xAI（Grok 系列），国内分组移动到国际分组前；
- 删除海外供应商切换时的底部通知，保留并优化 API 协议下方说明；
- 供应商与协议选择器改为稳定底部抽屉；
- 修复上游模型选择抽屉的测量/滚动抖动；
- 五档思考程度改为低/中/高/极高/最高，并完善帮助文案；
- 为官方与兼容 endpoint 下的 gpt-5.6 Responses 补齐可见的服务端推理摘要请求、事件投影
  和去重；encrypted replay、background 与 sequence resume 仍限精确官方合同。

后续阶段编号从 M5 开始，M1-M4 的上一轮实现和交付证据仍保留在本专项历史中。

当前后续实现已通过最新 Kotlin 编译、`60` 项定向 JVM 测试、完整 JVM、资源/文档/架构门禁
和 Debug APK 审计；精确 Git 提交推送和远端对账仍在执行中，不能复用下方上一轮交付数字
作为本轮完成证据。

## 本轮后续本地验证证据

- 定向 JVM：`60` tests，零失败。
- 完整 JVM：`261` 份 JUnit XML、`1551` tests、`0` failures、`0` errors、`0` skipped。
- 七份目标语言 XML 可解析，`12` 个新增键各出现一次且占位符一致；architecture boundaries
  `m03`、formal readiness、fresh clone 和 `git diff --check` 均通过。
- Debug 构建：`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`，
  `BUILD SUCCESSFUL in 1m 15s`；`232` 个任务中 `23` 个 executed、`209` 个 up-to-date。
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，
  `2026-08-21T20:56:19.5383320+08:00`，`472745050` bytes，SHA-256
  `ECE56F04F306553E0EB42551FBF37C54068AB2E6898D4A68D1F938114097897E`。
- APK 身份：`com.kiyori / 45 / 0.1.0 / min 26 / target 34 / compile 37`，debuggable，
  唯一 launcher 为 `com.ai.assistance.operit.ui.main.MainActivity`。
- 签名与对齐：Android Debug V2 单 signer；`zipalign -c -P 16 -v 4` 为
  `Verification successful`。
- 内容与 native：arm64-only；`51` 个 `.so` basename 零重复，`44` 个 DEX、`43` 个生产
  ToolPkg 文件、一份共享 AAPT2；包含 `liboperit_ripgrep.so` 与
  `assets/operit_shell_exec`，不包含 `libsudo.so`、本专项文档或测试包。
- `51` 个 `.so` 加 shell 共 `52` 个 ELF 均为 ELF64 AArch64；`153` 个 `PT_LOAD` 为
  `0x4000 × 151` 与 `0x10000 × 2`。

## 当前实现的本地验证证据

- `.\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`：`BUILD SUCCESSFUL`。
- 覆盖 catalog 完整性、逐供应商协议矩阵、自动识别、展示排序、endpoint completion、
  service route、模型列表 route、Chat/Responses reasoning、Anthropic endpoint/auth 和
  readiness 的定向 `testDebugUnitTest`：`BUILD SUCCESSFUL`。
- `.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`：
  `BUILD SUCCESSFUL in 3m 9s`；当前 JUnit XML 为 `258` 份、`1534` tests、`0` failures、
  `0` errors、`0` skipped。
- `git diff --check` 通过；仅输出工作树换行规范提示，没有空白错误。
- `.\.venv\Scripts\python.exe -B ci\script\check_formal_readiness.py --repository . --require-main`
  与 `.\.venv\Scripts\python.exe -B ci\script\check_fresh_clone.py --repository .` 均通过；
  fresh-clone 基线为 `d802052b6d247556f32509bd611a0d015808b590`。
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 最终收尾构建：
  `BUILD SUCCESSFUL`，`232` 个任务中 `19` 个 executed、`213` 个 up-to-date；
  唯一 launcher 为 `com.ai.assistance.operit.ui.main.MainActivity`，player runtime packaging
  门禁通过。
- Debug APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，mtime
  `2026-08-21T17:11:48.3777744+08:00`，`472731986` bytes，SHA-256
  `D2561E7F0550F59E5CC22AC1C5AEEAB73F1ADBDE559FAD5737C17020466A1FC0`。
- APK 身份为 `com.kiyori / 45 / 0.1.0 / min 26 / target 34 / compile 37`，debuggable；
  Android Debug V2 单 signer，`zipalign -c -P 16 -v 4` 为 `Verification successful`。
- APK 仅含 `arm64-v8a`，`51` 个 `.so` basename 零重复，`44` 个 DEX、`43` 个生产
  ToolPkg 条目和一份共享模板 AAPT2；包含 `liboperit_ripgrep.so` 与
  `assets/operit_shell_exec`，不包含 `libsudo.so` 或本专项文档。DEX 未定义 JUnit、
  AndroidX Test、`com.kiyori.test` 或本专项测试类。
- `51` 个 `.so` 加 shell identity 共 `52` 个 ELF 均为 ELF64 AArch64；`153` 个
  `PT_LOAD` 为 `0x4000 × 151` 与 `0x10000 × 2`，没有低于 16 KB 的段。
- 最终 Git allowlist、敏感内容、构建产物、异常大文件、reparse/symlink、mode、子模块、
  嵌套 `.git` 和远端竞争审计通过；任务提交已推送 `origin/main`，本地 `HEAD`、
  `origin/main` 与远端 `refs/heads/main` 已完成一致性对账。

## 被需求纠正取代的本地验证快照

- 以下证据验证的是“存在主流分类、仅少数供应商可选协议”的旧候选实现，不能复用于最终交付。
- 七份语言资源 XML 均可解析，本专项 provider/protocol 键集合一致；旧的重复 OpenAI /
  Anthropic / Gemini 可见资源键和 protocol-specific section 键为 0。OpenAI 的供应商名称
  已统一为品牌/模型系列语义，Chat Completions 与 Responses 只在内部协议选择器中区分。
- `.\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`：
  `BUILD SUCCESSFUL`，`83` 个任务中 `9` 个 executed、`74` 个 up-to-date。
- 覆盖协议迁移、路由、endpoint、模型列表、reasoning 请求体、Anthropic 官方地址和供应商
  展示策略的定向 `testDebugUnitTest`：`BUILD SUCCESSFUL`，`159` 个任务中 `9` 个 executed。
- 最终资源修正后的完整 `.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`：
  `BUILD SUCCESSFUL`；JUnit XML 为 `257` 份、`1514` tests、`0` failures、`0` errors、
  `0` skipped。
- `check_formal_readiness.py --require-main` 与 `check_fresh_clone.py` 均通过；fresh-clone
  基线为 `d802052b6d247556f32509bd611a0d015808b590`。
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：
  `BUILD SUCCESSFUL`，`232` 个任务中 `22` 个 executed、`210` 个 up-to-date；唯一 launcher
  和 player runtime packaging 门禁通过。
- Debug APK：
  `apps/android/build/outputs/apk/debug/app-debug.apk`，`472730146` bytes，
  SHA-256 `5EA95FF7FD9D1EDEDADE6A7832F0DA691ADDF06242847851F0089A6A7ED1E071`；
  `com.kiyori / 45 / 0.1.0 / min 26 / target 34 / compile 37`，debuggable。
- APK 使用 Android Debug V2 单 signer；`zipalign -c -P 16 -v 4` 为
  `Verification successful`。APK 仅含 `arm64-v8a`，`51` 个 `.so` basename 零重复，
  `44` 个 DEX、`43` 个生产 ToolPkg 条目、一份共享模板 AAPT2，并包含
  `liboperit_ripgrep.so` 与 `assets/operit_shell_exec`，不包含 `libsudo.so`、测试类或本专项
  文档。
- APK 内 `51` 个 `.so` 加 shell identity 共 `52` 个 ELF 均为 ELF64 AArch64；
  `153` 个 `PT_LOAD` 为 `0x4000 × 151` 与 `0x10000 × 2`，没有低于 16 KB 的段。
- 未安装或操作设备；供应商弹层视觉、IME/滚动/Back、真实 endpoint、连接测试和实际服务请求
  仍为 `verification_pending`。
