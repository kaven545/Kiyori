# 模型与 API 供应商及协议重构

## 2026-12-14 AI 助手三份审计复核

状态：实现与本地验证完成，真实供应商与设备现场保持 `verification_pending`。起点 `main / 35120c4af`，
保留并接续执行专项已有的未提交计划；仅处理本次 AI 调用、配置与相关设置，不动应用身份、备份兼容标识、
子模块、设备或生产服务。

- 协议与请求：OpenAI-compatible Chat 对明确 HTTP 429/5xx 拒绝做有限重试，每次 attempt 重新取 Key 并遵守
  `Retry-After`/退避，传输未知、408/409、其他 4xx 与已读响应体不重试；Responses 保持已知 response 只续接/
  未知不重放；取消统一收口远端 cancel。Claude 去除首包阻塞、补齐 schema items/enum/稳定顺序、5.x/中转
  max-tokens、SSE error 保留类型、1h beta 与 trace，工具 XML 终态发布；Gemini 修复 schema、grounding 尾包、
  XML 转义、DEBUG、requiresThinking；Kimi/DeepSeek 修复 thinking、usage、null content 与按 call ID 精确配对；
  Chat 流保留字面量 `null`，Responses 图片帧覆盖，不再拼接损坏 PNG/WebP。
- 服务层：限流装饰器转发 usage/replay 接口与修订事件通道；多会话 Gate 按 session 隔离取消；
  `MultiServiceManager` 缓存忽略 Key 游标，`MultiApiKeyProvider` 支持 ROUND_ROBIN/RANDOM；Llama 六项配置接线，
  限流器用单调时钟；`ModelConfigConnectionTester` 按 `requiresThinking` 探活，辅助标题/总结/翻译按能力流式与思考。
- 数据与设置：`ModelConfigManager` 单次 DataStore 事务、维护写锁、协议校准、旧 Max 模式迁移、重复导入 ID 去重、
  进程级损坏标记；`EndpointCompleter` 与 Rust `complete_endpoint` 及模型列表 URL 保留 query/fragment。
  模型设置页修复自动保存僵尸异常、服务商切换凭据/Key 池/专有字段隔离、参数类型/范围/刷新、测连竞态与取消、
  Key 池导出确认、ContextSummary/限流 flush、Locale 小数点与稳定 LazyColumn key。
- 更多实现细节、设置/运行时配套和未完成边界见
  [联合审计专项](../unified_model_capability_and_resumable_execution/index.md#2026-12-14-ai-核心设置与多协议联合审计) 与
  [设置专项](../kiyori_settings_information_architecture/index.md#2026-12-14-ai-助手设置与视觉交互修复)。
- 回滚使用反向提交，不改写历史、用户凭据或审计事实；测试与 Debug 构建证据见联合审计专项。

## 2026-10-13 用量统计、思考档位与连续对话验证

状态：`local_complete / verification_pending`。起点 `main / 2f22694958a542b13713e2b1a784ea5484af2733`；
承接工作区已有模型、统计、播放器等未提交修改，仅补齐本次 AI 范围，不提交推送。

目标与阶段：

1. 核对协议 usage、请求档位、单请求/工具 hop、消息/模型累计及缓存覆盖率的唯一所有者。
2. 修复同一请求分段 usage 丢字段与异常缓存指标，确保请求间隔离、思考不重复计入输出。
3. 以合成稳定前缀验证授权端点的 Chat Completions / Responses、各档位与连续历史；
   不支持、真实零、未报告与未知提交分别记录，不自动换协议、模型或重放 POST。
4. 定向协议/状态/持久化回归、Rust 协议一致性检查、文档检查与串行 Debug APK。

范围：复用现有 Provider、`ProviderUsageSnapshot`、聚合、消息持久化和统计投影；
增加 Room 24→25 的两个默认未知覆盖字段，闭合既有消息/变体/聊天及归档映射；
不改变原有数值、代理 owner、产品版本或其他产品领域。凭据只驻留测试进程，
报告仅保存端点别名、协议/模型/档位、数值和脱敏状态；不发送用户对话或源码。
风险与回滚：网关返回字段或能力可能与官方不同，只报告实测；仅撤销本轮精确补丁。
Android 网络、设置切换、取消与进程恢复现场仍需单独验收。

本轮实现：

- OpenAI 单请求按字段合并累计 usage，下一请求隔离；空细分不遮蔽另一协议形状的字段，
  无效终态不保留先前命中，真实输出后不再把工具 XML 计入本地输出估算。
- Gemini 同样保留一个请求的原始累计字段，先到缓存或 thoughts 不被后到的输入/
  candidates 覆盖；真实输出之后的文本不再追加估算，无效新输入不沿用旧报告。
- 失败 Responses 终态先保留供应商 usage，再传播异常；不自动重放已提交请求。
- 缓存读取、写入、未缓存输入互斥；写入字段独立报告，不推断读取为零。
  Anthropic/Gemini/插件的异常细分不污染旧接口命中数；兼容 prompt 总数不被放大。
- 推理与缓存写入的覆盖数贯通消息、变体、聊天、模型 DataStore、Parcel 与 JSON 归档；
  新明确零可恢复，旧零值保持未知。Room 24→25 六条 ALTER 只追加默认 0 字段。
- DeepSeek Chat/Responses/Anthropic 共用五档映射，Chat 关闭思考时去掉旧 effort，
  不读取无关程度设置。统计工具数据投影位于 data/model，避免兼容层反向依赖 feature UI。

测试说明：真实流式矩阵调用 Kiyori OpenAI Provider，以固定合成指令和连续历史覆盖关闭/
五档及每档两轮；失败回合不追加历史、不重放同一 POST。探针读取静默 60 秒、整次 90 秒，
不同于应用普通 GPT 读取静默 180 秒；探针超时只能证明本次等待界限，不能宣称应用同样超时。
GPT 6.1 关闭思考在本地明确拒绝。官方 DeepSeek 使用用户确认的 `deepseek-flash`；
Sekiro 使用模型列表核实的 `deepseek-v4.1-flash`。独立原生 HTTP 验证与 Provider 流式验证分开。
JVM Android Context 字符串及 Base64 必须用真实语义的测试实现，旧测试宿主的空值错误
不能被报告为供应商或 Android 产品故障；最终矩阵单独保留证据。

2026-10-13 完整矩阵：108 次真实流式请求全部完成，6 个 GPT 关闭思考组合在本地拒绝，
没有发送非法 `none`。每个 GPT 档位两轮、每个 DeepSeek 关闭/档位两轮；成功返回的字段
逐项对照原始 usage，hop 消费一次且累计不重复。缓存率为本次合成样本的 token 加权值：

| 端点 / 模型 | Chat 完成 | Responses 完成 | 缓存字段覆盖 Chat / Responses | 读取率 Chat / Responses |
| --- | --- | --- | --- | --- |
| pipio.io / gpt-6.1-sol | 10/10 | 10/10 | 2/10 · 10/10 | 90.49% · 0.00% |
| ai-pixel.online / gpt-6.1-sol | 10/10 | 10/10 | 7/10 · 10/10 | 75.44% · 29.85% |
| sekirocloud.shop / gpt-6.1-sol | 10/10 | 10/10 | 5/10 · 10/10 | 77.56% · 71.05% |
| sekirocloud.shop / deepseek-v4.1-flash | 12/12 | 12/12 | 12/12 · 12/12 | 68.41% · 71.22% |
| api.deepseek.com / deepseek-flash | 12/12 | 12/12 | 12/12 · 12/12 | 94.66% · 94.94% |

以上矩阵验证 usage 口径，未注入应用自动生成的缓存路由键；路由键由生产编译器单独补测。
不能把覆盖 2/10 的 Chat 比率解释为全部请求比率，也不能承诺这些数值适用于用户现场。
思考覆盖同样保留差异：官方 Chat 10/12、Responses 12/12；Sekiro DeepSeek Chat 12/12、
Responses 0/12。真实未报告不按思考正文长度反推。独立官方 Anthropic HTTP 12/12 完成，
缓存读取 30976 / 输入 48496（63.87%）；无推理 token 细分。Sekiro 的 `/v1/messages`
六个档位首轮均为 403 `This group does not allow /v1/messages dispatch`，未绕过权限。

早期新合成会话遇到 ai-pixel HTTP 200 内 `Our servers are currently overloaded`，
Sekiro GPT Chat 遇到探针 SocketTimeout；不自动补发，不能保证供应商持续可用。
早期未配置 JVM Base64 的 Responses 伪错误已隔离，不能计为产品或服务商故障。
最终矩阵与汇总位于 `build/reports/ai-usage/20261013-final-live.jsonl`、
`20261013-final-summary.json`；全部 572 个定向 JVM 测试通过，0 失败/错误/跳过，
套件摘要另存 `20261013-full-suite-summary.json`。Rust usage 7 测试通过；
Room 实际六条迁移 SQL 的定向回归及宿主 SQLite 行保留/默认未知验证通过。
架构 `m03 --require-main`、正式准备与文档 574 文件检查通过；设备层保持待验证。

生产 `buildPromptCacheKey` 路由补测：三个 GPT Responses 各 low 两轮，6/6 完成，
第二轮 pipio 3456/3667（94.25%）、ai-pixel 2816/3678（76.56%）、Sekiro 6912/8047
（85.90%）缓存读取；原始字段与 Provider 统计一致。不是受控 A/B 因果实验，也不保证远端
命中率；证据 `20261013-cache-route.jsonl`。补测及缓存/异常终态回归 17 个测试通过。
收尾 Gemini 分段输入/缓存/思考、迟到文本与无效终态回归及相关原生协议检查 40 个测试通过，
0 失败；`20261013-native-final-suite-summary.json` 保留最终结果。不再次运行付费矩阵。

默认配置收尾：官方预设 Chat/Responses/Anthropic 的新配置统一采用已实测的
`deepseek-flash`，修正此前中转专有名称写入官方预设导致的新配置 400；不修改已保存模型
或端点。Sekiro 仍使用目录给出的 `deepseek-v4.1-flash`，不自动替换其名称。
默认配置、跨协议思考与分段 usage 收尾回归 16 个测试通过，0 失败/错误/跳过；
结果保留于 `20261013-defaults-final-suite-summary.json`。上述补测有重叠，不累加为独立测试数。

最终串行 `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（2 分 23 秒）。
APK：`build/android/app/outputs/apk/debug/app-debug.apk`，601654369 字节，2026-10-13
13:06:55（Asia/Shanghai）；实际身份 `com.kiyori / 0.1.0 / 1`，native 模式，45 个 dex。
ZIP 完整性无坏条目、v2 签名验证通过；生产导出器同步 `.sha256` 与 `build-info.json`，
包括辅助 APK 的实际身份核对。SHA-256：
`e9ad517d155a098639476ef3ebb6c3f6c0238c0ea1817f85e829a8a8fa4d6eeb`。
最终差异空白检查通过，工作区变更文本及本轮报告未发现密钥形状；测试进程结束，
临时凭据引用清除。HEAD 与 origin/main 跟踪 ref 均未改变，不提交推送、不操作设备。
手机代理链路、真实设置切换/停止/聊天切换、进程恢复与 Room 覆盖升级保持
`verification_pending`；Gemini/其他未提供账号的原生供应商只具备本地协议回归证据。

## 2026-10-12 对话稳定性与统计全链排查

状态：`local_complete / verification_pending`；承接本页上一节的 46 个未提交变更，保持同一 main/HEAD。
用户更正附件为 AI 审计；浏览器附件不作为本次证据。原诊断与凭据不复制到仓库。

已观察：成功首轮 0.312 秒完成上传，13.056 秒收到响应头，服务商报告 5202 输入、缓存 0。
第二轮 TLS 握手关闭，六次提交前 attempt 和 31 秒指数退避；第三轮请求体已发后用户停止，
不能通过重复 POST 判定远端结果。成功请求走 HTTP 代理；失败握手的代理/地址族未保留。

已实现：

1. 真实合成流式重复前缀测时，区分服务商缓存零、排队等待与客户端丢统计。
2. 按已验证供应商边界处理连接复用，限制提交前 TLS 失败重试等待，保持未知提交单次提交。
3. 补齐失败/取消 hop 的用量闭合与最近请求耗时，统计覆盖率包含未报告请求；
   消息详情与脚注采用服务商来源，避免把本地公共前缀估算当作供应商缓存。
4. 保留握手失败阶段、代理类型及地址族；提示原因与阶段，日志只含脱敏元数据。
5. 定向故障注入、统计投影和既有模型/压缩回归；文档及串行 Debug APK。

范围边界：不切换端点/模型、不关闭 TLS 验证、不绕过应用代理、不重发未知提交；
DeepSeek 已有 fresh HTTP/1.1 现场合同保持。仅本轮差异可回滚；Android 代理现场单列待验证。

本轮合成真实测试（2026-10-12，固定 developer 前缀、同一缓存路由键、两轮不同 user 输入，
low 流式 Responses；仅合成数据，失败不重放）：

| 端点 | 轮次与响应头耗时 | 服务商报告缓存 | 已确认边界 |
| --- | --- | --- | --- |
| pipio.io | 200 completed；5.944 秒 / 18.708 秒 | 0/7224；7040/7224，97.45% | 高缓存读取仍可能等待首包；应用不保证服务商排队时间 |
| ai-pixel.online | 200 completed；7.981 秒 / 9.385 秒 | 两轮均 0/7235 | 相同前缀和路由键不保证中转命中 |
| sekirocloud.shop | 首轮传输失败 | 未报告 | 结果未知，不执行第二轮或自动重放 |

实现补充：普通 GPT Responses 使用连接池与 HTTP/2、HTTP/1.1 协商，读取静默超时为 180 秒；
TLS 关闭仅重试一次，证书/主机身份错误不重试。实际路由选择继续由原代理 owner 负责。
失败/取消在 finally 闭合 Provider hop，模型累计请求数与供应商报告覆盖率在同一事务写入；
普通非成功回合另存聊天累计但不触发 Completed，历史删除/截断取消不重新保存聊天。
不按 Socket closed 字符串吞掉真实失败；消息详情和脚注不再把旧本地缓存估算当作供应商缓存。
明确报告零值、未报告和本地估算分别展示。

本轮验证：10 个定向 JVM 套件共 65 测试通过，0 失败、0 错误；真实 Provider 重复 TLS
故障注入只尝试两次；GPT 连续请求连接序号 0/1，DeepSeek 仍为 0/0；未知提交禁止重放继续通过。
文档检查 574 文件、0 问题，差异空白检查通过，60 个最终变更文件未发现凭据形状。
密钥仅驻留合成测试进程内存，测试内核已重置；本轮临时检查脚本已删除。
最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功；APK 为
`build/android/app/outputs/apk/debug/app-debug.apk`，589807052 字节，2026-10-12 15:11:24
（Asia/Shanghai），`com.kiyori / 0.1.0 / 1`。ZIP 完整性检查无坏条目，45 个 dex。
SHA-256：`e70f1e00e6b618a518529f15fd1dcafe44771f7057e81dd994d3a728af061049`。
未安装或操作设备、不提交推送。
手机代理链路、失败/取消面板更新、重启后的累计恢复与连续工具轮次保持 `verification_pending`。

## 2026-10-12 上下文设置、自动压缩与 GPT 6.1 Sol

状态：`local_complete / verification_pending`，实现、定向真实 API、回归与 Debug APK 已完成；
Android 设置交互、取消、聊天切换与长会话连续压缩现场待验收。起点
`main / 2f22694958a542b13713e2b1a784ea5484af2733`，工作区干净。
用户授权本地实现和指定中转的合成真实测试，不提交推送、不操作设备。

目标与计划：

1. 新配置上下文默认 272K、最大 1050K；消息数触发默认关闭，保留已有显式设置。
2. 总结可选比例或绝对 Token 阈值，绝对阈值默认输入 240K，默认仍采用既有 70% 比例。
   沿用原单位 `1K = 1024 Token`，不静默迁移既有窗口单位；阈值必须为正数且小于上下文预算。
3. 移除 Android/WebChat Max 开关及工具声明，旧开启配置转换为显式长窗口；外部旧字段保持
   可读 false，尝试开启明确失败。保留模型思考档位 `max`。
4. DeepSeek 默认 `deepseek-v4.1-flash`，OpenAI 默认 `gpt-6.1-sol` 和 Responses；不覆盖既有模型或协议。
5. GPT 6.1 Sol 五档为 `low / medium / high / xhigh / max`，不支持 `none`；原生工具需 Responses。
   不将本机 Codex 的 `ultra / persistent` 编排配置当作供应商 API 参数，不导入本机凭据或端点。
6. 自动压缩成功提交并重算窗口后才发送冻结的输入、附件和回复引用；失败明确停止，
   取消不续发，不把阈值临时加 0.5。多轮历史保留最近一轮完整问答；摘要改为去重任务检查点。
   原始历史、范围 digest、路由、工具闭合与写锁验证继续由原 owner 保证。
7. 定向 JVM、Rust usage、WebChat 类型检查、文档和串行 Debug APK；现场验收单列。

风险与回滚：仅本轮精确差异可撤销，不修改用户数据库，不调用 `/responses/compact` 或自动切换协议。
目前使用 Kiyori 既有摘要事务，不宣称复制 Codex 的加密 compaction item。
1050K 是配置上限，实际中转容量未通过百万 Token 请求测试；估算不等于服务端精确计数。
官方 GPT 6.1 Sol 的 272K 价格边界采用十进制 Token，不能把既有 K 单位直接视为价格保证。

真实合成测试（2026-10-12，无凭据落盘、无请求自动重发）：

| 端点/模型 | 已观察结果 | 边界 |
| --- | --- | --- |
| pipio.io / gpt-6.1-sol | Responses low、max、high 流式 completed；固定前缀第二轮缓存 8960/9122，约 98.22%；max 请求推理 20/输出 27 | 未验证大窗口容量与 Android 网络现场 |
| ai-pixel.online / gpt-6.1-sol | Responses low completed；固定前缀一次缓存 8960/9129，约 98.15% | 另一轮固定前缀请求超时，结果未知，不重发 |
| sekirocloud.shop / gpt-6.1-sol | high 流式 completed，缓存 3840/4394，约 87.39% | 首次非流式请求超时，不重发 |
| sekirocloud.shop / deepseek-v4.1-flash | 模型目录含目标；Chat 200，输入 500、缓存 256、输出 1 | 旧名 deepseek-flash 返回 model_not_found；一次目录请求发生传输错误 |

发现并修复：空 `prompt_tokens_details` 会遮挡 Responses 的 `input_tokens_details`；Kotlin 与 Rust
按输入总数字段选择对应 details。用量统计继续区分缓存未报告与真实零，读取/写入/普通输入不重复相加。
保存总结开关或阈值现在保留自定义规则与绝对阈值，审计记录压缩模式及阈值。

本轮验证（2026-10-12）：

- JVM：10 个定向套件共 66 测试通过，覆盖模型默认值/旧 Max、五档思考、协议约束、
  真实 Provider 的 SSE 用量接收、缓存来源、阈值边界与压缩事务；最终发送状态调整后，
  `MessageProcessingDelegateTest / ConversationCompactionContractTest / AutoCompactionThresholdTest`
  三个套件共 28 测试再次通过（含重复回归），0 失败、0 错误。
- `cargo test -p kiyori_core assistant::usage --locked`：6 通过。
- WebChat `typecheck / build / sync:android-assets` 通过；最终 APK 内 7 个 WebChat 文件
  与本轮 dist 逐字节一致。压缩等待期间新草稿、附件和回复引用不会被清理覆盖；
  规则读取失败明确阻断压缩；取消在续发前再次检查。
- 文档检查：574 文件、0 问题；`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 最终成功；标准 APK 为
  `build/android/app/outputs/apk/debug/app-debug.apk`，589804656 字节，`0.1.0 / 1`；SHA-256：
  `85d646dd0dbc37259f8f9bde62b0bf44c480b440e74acd1641bc362454a0a3a2`。
- 本轮 46 个变更/新增文件的凭据形状检查无命中；测试只发送合成内容，未保存 API 密钥。
  `main` 与起点 HEAD 保持不变，没有提交推送，未操作 Android 设备。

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
