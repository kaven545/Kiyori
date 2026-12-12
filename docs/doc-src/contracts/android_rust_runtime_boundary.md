# Android 与 Rust 运行时边界

本契约维护原生 Android 经 JNI 使用 Rust 的现行边界，方向依据
[ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md)。它不要求逐领域迁移业务，
不包含已退役的 Dart/Flutter 端口。源码行为与本轮验收分别记录在领域合同和
[Android 专注专项](../../TODO/android_focus/index.md)。

## 适用范围

| Rust 模块 | Android 消费者与职责 |
| --- | --- |
| `kiyori_search` / `kiyori_search_jni` | `StandardFileSystemTools` → `CodeSearchTools` / `NativeCodeSearch` → `KiyoriNativeSearch`，共用唯一无状态内容搜索算法 |
| `kiyori_core` / `kiyori_runtime_jni` | `KiyoriResponsesCore`；请求编译、模型能力、工具发现、缓存摘要、用量和 HTTP 失败分类 |
| 提交会话 | `KiyoriCommittedResponsesStream`；流候选、持久消息快照与可见投影的同一 Rust 状态 |
| 工具协调 | `KiyoriToolInvocationCoordinator`；稳定身份、参数、授权代际、attempt 与状态转换校验 |
| 记忆算法 | `KiyoriMemoryCore`；不可变输入的文档规划与图扩展接口，实际入口以消费者为准 |
| tokenizer feature | 现有 `AnimaTokenizerBridge` 与原生模型算法兼容边界；保留不表示当前 Nightmare UI 使用此路径 |

`kiyori_ffi` 与 FRB 已退出。JNI 名称、JSON 协议版本和限制保持现有实现，不因语言职责调整更名。
Flutter 项目模板是用户可创建的开发材料，不是应用运行时。

## 一个领域一个事实所有者

Android UI、导航和生命周期由 Kotlin/Compose 持有；HTTP 客户端、模型配置、Room、ObjectBox、
审计、凭据、文件授权、工作区、终端及真实工具 handler 继续由原 owner 持有。
Rust 不能从路径 DTO、流候选、工具名称或 JNI 调用推导权限，也不打开产品数据库或另建网络栈。
现有文件/终端/浏览器能力继续经原工具和权限系统使用，不再经过 Flutter MethodChannel。

## Responses 请求编译与失败决策

请求能力解析、完整请求装配、thinking/reasoning replay、tool discovery、prompt cache key 和
用量投影由原 Rust 实现完成。Kotlin 冻结真实配置和历史后调用 JNI，并由原客户端发起 HTTP。
请求编译失败明确终止，不调用旧实现改变语义；Chat/Responses 用量保留供应商原始口径及
累计合并规则，不能把缺失字段伪装成零或把快照重复累计。
Responses 编译同时收到 Chat 旧字段与显式参数时，`max_output_tokens` 和 `text.format`
分别优先于 `max_tokens` 和 `response_format`。仅缺少对应字段时才由旧字段补充，
旧键不进入结果，保留原有格式对象整体及同级选项。独立转换和统一请求编译共用该规则。
Chat 历史转换为 Responses 时，assistant 的 JSON null 正文不生成 message 项。
字符串 `"null"` 是真实文本。工具调用和结果仍须逐项闭合，用户及工具的 null 转换不变。
转成 input_text 的标准及扩展文本片段共用同一元数据清理逻辑。识别出的
`openai:responses_reasoning` 标签不能进入可见正文。是否产生独立 reasoning 项
仍依照原有回放模式决定，其他 provider 的标签按原文保留。
一个文本片段可以产生多个 reasoning 项，每一项都占用 Responses 历史的 16384 项
预算。按顺序扫描，超过预算时在解码下一份元数据前返回 `RESPONSES_REQUEST_LIMIT`，
不构建部分请求。预算内的无效数据仍按原有元数据错误处理。
清理推理元数据时，没有匹配项的正文直接借用原文，保留末尾空白。已转换的文本和
图片组直接移入 message，分组边界、图片来源说明与 Prompt Cache 前缀顺序保持不变。
同一 Responses 流的成功投影、失败事件落盘与历史恢复共用一份用量快照。已知计数和
details 指标取最后一次非 null 上报，保留明确零及无效值。未知扩展仅保留最近一份
usage 对象携带的字段，合并结果按 JSON 字节限制在 4 MiB。提交前不得替换已确认快照。
提交会话操作 1 的非重复回执在本帧上报用量或到达终态时，从已确认累计快照提供
可选 `usage` 计数 DTO。缺少该键表示没有更新，显式 null 表示当前计数无法形成有效投影。
失败终态也交付有效计数。重放、重复确认及没有上报的普通正文不重复触发用量更新。

Prompt Cache v2 的摘要依次写入命名空间、模型和工具开关、可选工具及连续 system/developer
前缀。工具 schema 按 UTF-16 键序和原有 JSON 转义、有限 binary64 格式直接送入 SHA-256，
不再拼装含整份工具及前缀的摘要字符串。仍取前 24 字节的小写十六进制并加 `kiyori_resp_`。

background Responses 由同一提交会话产生持久消息候选与可见投影。原 Room writer 确认准确
事件提交后，才发布正文和工具候选；错误、拒绝和终态也遵守持久化顺序。EOF 不等于成功。
事件正文以 SSE 解码后用 LF 拼接的 data 字段为准，保留首尾空白、键序和数字拼写。
Rust prepare、Room 事件与审计使用同一份文本，以 UTF-8 计算 SHA-256。不得使用
JSONObject 重排后的结果替代事件正文。已有记录按其存储文本重放；同序号不同正文拒绝确认。
事件、规范化工具参数与操作身份的 SHA-256 均用 64 位小写十六进制，包含前导零；
三者的输入各自独立，不能互作回执。Prompt Cache 的截断摘要保持原 v2 合同。
Android 事件 writer、工具登记和旧账本补齐复用 `ConversationAuditHasher.sha256`。
旧行按存储原文核对，登记返回的规范化参数再按其自身原文核对。Rust 保持独立校验。
单条 background 事件的 data 原文上限为 4 MiB，按 UTF-8 字节包含拼接 LF。Android 在
读取阶段检查，Rust prepare 独立复核。超限不交付部分帧，不以 IO 中断续接；主动取消仍优先。
此预算不改变其他端点或协议的图片和普通事件限制。
序号、response 身份、工具身份、pending/unknown 与恢复游标按原协议校验，不重新编号。
事件同时提供 `response.id` 与 `response_id` 时，所有非空身份必须一致；任一字段类型错误、
超限或身份矛盾均明确失败，重复事件同样校验，不能让某一字段遮住另一字段，也不推进已提交游标。
一份 output 快照内同一 item ID 和同一目标位置均只能出现一次，过滤列表仍按已知 ID 定位。
工具参数事件上的 item ID 也受跨类型约束；空正文和空拒答仍绑定分段身份。非终态快照
不提前发布正文或工具。冲突关闭候选，不自动改名、合并或重新分配位置。
工具项单独按 `call_id` 与 item ID 定位，两者指向不同位置时拒绝整组。
created、queued 和 in_progress 的工具列表仅登记身份、名称和原位置；其中的参数
不能作为可执行依据。迟到的 item ID 可由已有调用位置补齐，终态不能遗漏已观察的工具。
每组至多 128 个调用。单个参数快照和累计 delta 分别最多 1 MiB。整组 4 MiB 预算
按 UTF-8 字节计入 item ID、调用 ID、名称、delta 和快照，重复身份和相同快照不重复计费。
网络失败后的续接只访问已知的同一 response；不因取消或未知提交而重新 POST 制造副作用。
函数参数的 done、item 和终态快照由工具组与持久投影共用参数比较规则。
仅键顺序或空白不同的等价 JSON 保留已收集的参数原文，数值精度及类型冲突不能被重排掩盖。
正文、拒答与思考仍使用各自的文本前缀规则。
具体请求与执行语义继续见 [AI 请求与执行](ai_execution.md)。

恢复时 `committedStreamAction` 操作 5 逐条校验 writer 原事件和回执，成功仅返回空对象。
整段重放完成后操作 4 取一次完整快照，宿主核对 execution 的远程身份及最终游标再交付。
操作 3 保留原单条重放并返回快照的语义。两种重放共用校验和错误收口，不发布历史正文或工具。
新版宿主必须与含操作 5 的 JNI 一同构建，操作不匹配应失败并关闭句柄。
提交会话的 JNI 输入校验、动作与结果字符串转换在同一会话锁内执行。转换失败与无效回执
一样撤销候选，不以更正后的回执继续确认。只读快照仍指向已确认事实，若 writer 已落盘而
回包失败须重新开会话并从账本恢复。原有 JVM 异常优先，注册表锁不跨越字符串转换。

## 工具调用协调与唯一账本

Rust 只校验/投影调用身份、operation/resource、参数、授权 generation、attempt 和状态转换。
原 Room 事务持有唯一 CAS，原权限系统及 handler 决定实际执行；流中出现工具候选不是执行授权。
授权和执行回调使用登记返回的规范化行。宿主逐一核对 provider、远端响应、call ID、
本地执行 ID、工具名、规范化参数和摘要，再交 Rust 核对授权上下文与 attempt。
operation ID 本身不证明工具名或参数一致；状态、时间和结果不属于回调的不可变身份。
领取和首次进入终态的时间不得早于同一行的上次更新或已知开始时间。设备墙钟回拨时
沿用已知下界，允许相邻事件时间相同；只规范化旧行时保留原来的开始和完成时间。
拒绝、取消中、结果已提交、未知提交必须分别保留；重复回执不能重复发布或倒退游标。
取消请求、底层取消确认和已提交副作用分别记录，不能把未知状态当成未执行。
同代际拒绝可以在领取前撤销批准，已领取调用仍由原执行者收尾。
仅领取产生正数 attempt。领取前的取消可确认或在重启后记录未知，但 attempt 为零的
取消中或未知调用不能通过 complete 或 fail 写入执行者结果。已领取的未知调用仍可接收
匹配原 attempt 的迟到结果，不能重新领取。

## 搜索、资源与错误

搜索输入路径已经由原文件 owner 验权并完成 Android/Linux 映射，Rust 返回结果不授予路径权限。
沿用流式扫描、匹配计数、Unicode/CRLF 和预览摘要合同；无效模式、I/O、取消和超限明确失败，
不能静默截断输入或将失败伪装成零命中。JNI 的局部引用、UTF-8/UTF-16 范围、原生会话句柄
及释放规则由相应适配维护；已关闭句柄不能复用，旧异步回调不能覆盖新代际。
搜索 `matchContext` 直接包含原文件从 1 开始的行号（最小宽度 6），命中行以 `|>` 标识，
上下文以竖线和空格标识，不连续组间用独立的 `--` 行分隔。调用方不能从预览位置反推行号。

Android 文件工具在 IO 线程通过 JNI 注册单次搜索的取消信号。协程取消触发该信号，
Rust 在遍历、分段读取和处理匹配模式时检查，退出后由 Kotlin 释放句柄。已关闭句柄不能
影响其他搜索。协程取消沿原调用链传播，取消前的部分扫描结果不会发布；正在阻塞的系统
I/O 在返回后才可观察取消。既有同步 `searchJson` 导出及 JSON 结果格式继续保留。
文件打开及分段读取返回后先检查取消，再消费返回值。读取期间已取消时，不复制该段、
不匹配新行、不把 EOF 或迟到的读取错误当成最终结果，统一返回 `code search cancelled`。
未取消的 I/O 失败继续带路径和原始原因。
JNI 在读取搜索路径、文件模式和每个匹配模式之前检查同一个取消信号。已关闭句柄
仍报告关闭，已取消的有效句柄不再复制输入，活跃请求照常校验 UTF-16 与数量、字节限制。
聊天和脚本的搜索结果流在收集方的 Job 下执行，取消贯穿两种搜索和 Android/Linux 分支。
同步工具调用仍沿用原调用接口。
宿主 JVM 测试调用实际 JNI，实包审计覆盖同步入口和取消生命周期的全部导出。

搜索的既有 `.backup`、`.operit` 与 `backup` 目录排除在下降遍历前剪枝，避免排除树的 I/O
和读取错误影响有效文件；同名普通文件仍按原规则判断。滑动上下文复用已淘汰的行缓冲，
保持 Unicode 字符截断、预览字节和匹配计数。工具参数以同一缓冲写出 canonical JSON，
保持 UTF-16 键序、字符串转义、精确数字和持久化摘要。记忆图扩展只保留十个冻结种子、排序
有效关系；同分 ID 顺序及浮点累加顺序不变，被剪枝的输入仍需通过原有效性检查。
知识文档以 UTF-16 单元计长和返回半开区间，最多 200 万单元。切片使用 1800 单元滚动窗口，
优先在后半段按末次标点或换行断开。相邻窗口回看 160 单元，起止位置不拆代理对，
跳过纯空白片段。只保留当前窗口的 UTF-16 数据，返回偏移始终相对原文。

记忆算法消费冻结的范围、分数和边，不接管 ObjectBox 实体或向量存储。模型 tokenizer 输入
继续遵守原模型 lease、来源摘要、长度及 token 范围，不在本次替换模型或推理后端。

## 敏感数据与验证

JNI 层不自行读取 API Key、账号、Cookie、路径权限或数据库；敏感诊断依照原日志/审计脱敏。
协议夹具在 `tools/android/test/`，Rust、真实 Java/JNI 和 Kotlin 消费相同输入。
宿主回归与 Android APK/JNI/16 KB 审计分别提供证据；真实设备、真实模型、覆盖升级和
进程故障恢复仍须按对应专项记录，构建通过不解除 `verification_pending`。

`cargo test --locked -p kiyori_core --test responses_recovery` 单独运行离线分帧与提交回归。
它组合 Rust SSE、提交会话和按原文独立计算的测试回执，覆盖任意字节截断、回执丢失、
重复交付、长流中途恢复。Android 的网络读取器、Room 事务和真实权限仍需分别验证。
Rust 分帧器在换行与 EOF 都只忽略流开头的一个 BOM。EOF 不合成空行或派发未闭合帧，
不完整 UTF-8 仍然失败。解码器关闭时释放行、正文、事件类型和 ID 缓冲，保留 retry 建议，
该建议不构成自动重试授权。
Rust 活跃流只复用容量不超过 16 KiB 的行缓冲，长行解析后释放。1 MiB 预算仍按
当前行、累计 data、事件类型与最后 ID 的实际字节计算，不把保留容量当作有效载荷。
