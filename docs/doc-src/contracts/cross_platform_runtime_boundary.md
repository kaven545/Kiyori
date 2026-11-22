# 跨语言运行时与领域接管契约

> 历史文档：2026-11-22 被 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [适用范围](#适用范围)
- [一个领域一个事实所有者](#一个领域一个事实所有者)
- [命令、快照与事件](#命令快照与事件)
- [错误、取消与重试](#错误取消与重试)
- [线程与资源](#线程与资源)
- [Responses 请求编译与失败决策](#responses-请求编译与失败决策)
- [平台能力与权限](#平台能力与权限)
- [工具调用协调与唯一账本](#工具调用协调与唯一账本)
- [敏感数据与审计](#敏感数据与审计)
- [接管交接协议](#接管交接协议)

</details>
<!-- doc-toc:end -->

## 适用范围

本契约约束 Flutter、Rust 和平台适配之间的交互。目标结构见[目标架构](../architecture/kiyori_cross_platform_architecture.md)，
阶段状态见[专项](../../TODO/kiyori_cross_platform_refactor/index.md)。当前原生领域契约继续有效。
基础接入探针只证明构建/调用链，不能被视为对话、浏览器或持久化已经接管。

当前 `kiyori_platform` 的 `HostObservationPort` 是显式内部只读边界，
channel 为 `kiyori/platform_probe/v1`。`snapshot` 仅接受协议版本 1，返回绑定代际、
采样序号、真实文件读取授权与现有 browser/terminal 会话身份，不返回 URI、路径、网页正文或命令。
观察不调用会初始化真实引擎的 `getInstance`；未绑定的 owner 标记观察不可用，不能由此推断引擎未初始化。
关闭 observer 只使在途响应失效、解绑 channel，不关闭 Browser Runtime、PTY 或后台任务。
采样序号不是领域 revision；它不能用于授权或写操作的并发判断。
只读 observer 没有事件订阅或工具执行，不能据此宣称 R2 全部完成。

`kiyori_platform.FileAccessPort` 的实际只读文件边界采用 `kiyori/file_access/v1`：
先创建独立绑定，再由人工明确触发 Android 系统 `ACTION_OPEN_DOCUMENT` 选择器；
宿主为所选 content URI 签发绑定期内的不透明资源引用，不向 Dart 返回 URI/路径。
请求严格校验协议版本、generation、requestId 与资源归属，系统授权只在 resolver 实际打开时验证。
桥不调用 `AIToolHandler.executeTool` 绕过工具批准，也不增加持久授权/工作区数据库。
`release` 使该引用及在途读取失效；`closeBinding` 清理本绑定，其他 owner 的 SAF 权限保持原义。
系统选择器取消返回明确 cancelled，许可撤销、失效资源、超限/二进制、无效 UTF-8 与读取失败
分别显式失败。关闭旧 Activity/绑定不能发布旧结果；选择器回调 ID 不复用，计数随 Activity
saved state 恢复，旧回调不能给新请求颁发资源。

Android 读取复用自有 `KiyoriUtf8DocumentReader`，原文件管理器的本地读取也委派相同规则：
完整内容最多 1 MiB，保留 BOM/CRLF/Unicode，严格解码，不截断或替换损坏字节，输入流
无前进时明确失败。I/O 在 Dispatchers.IO，取消信号传给 provider；释放时关闭本操作流。
正文以有界 UTF-8 byte array 跨 channel，Dart 严格解码并保留前导 BOM，避免标准字符串 codec
解码移除 BOM。每次响应携带匹配的 requestId、generation 和 resourceId；内容长度与字节数核对。
绑定上限 8、每绑定资源 16/在途请求 4；release/close 不受读取容量限制。
Android 跨 Activity 共享实际 IO 上限 32，已取消但 provider 未返回的任务仍计入容量。
调用方等待读取后在 finally 释放引用；关闭中的返回不进入展示。provider 的远程读取、内容版本
与撤销时序受系统实现影响，本接口不承诺一致版本快照或强制中断任意 provider 内部工作。
内部 Android 混合页与 Windows 基础页均有人工选择/读取消费者，原 Android 产品 UI 不变。
Windows 使用 STA `IFileOpenDialog`，仅接受系统选择的文件；真实 `HANDLE` 留在原生绑定中，
不向 Dart 返回路径、不根据后续字符串重新打开。只接受本机磁盘上的普通文件，拒绝网络路径、
目录与直接重解析点，不以 Windows 搜索夹具路径授予文件端口访问。
选择后以 `FILE_SHARE_READ` 保持句柄身份，拒绝并发新写入/删除打开；每次读取拥有独立
`OVERLAPPED` 偏移与 event，在 worker 分段读取，检查前后大小/修改事实并严格验证 UTF-8。
取消后等待该重叠 IO 完成再释放缓冲区；release/close 立即使响应失效，worker 收束后关闭句柄。
释放期间未退出的 worker 仍计入实际上限，不能反复 release 绕过并发限制；原生 worker 不调用
Flutter messenger 或 COM。主窗口定时器只在有效绑定内发布结果，销毁桥先于 messenger。
空闲时不维持轮询定时器；只有存在实际读取时检查完成并在收束后停止。
这不承诺外部内存映射 writer 的事务快照，也没有引入保存/持久授权/AI 执行能力。

选择器线程与重叠 IO 生命周期依据 [Microsoft Common Item Dialog](https://learn.microsoft.com/en-us/windows/win32/shell/common-file-dialog)
与 [ReadFile](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-readfile) 的合同实施；
Android 系统许可依据 [SAF](https://developer.android.com/training/data-storage/shared/documents-files)。
系统对话框、真实 provider 撤销与关闭现场按专项单独验收。

代码搜索算法已迁入无状态的 `kiyori_search`，Kotlin 通过自有 JNI 外观、Dart 通过现有 FFI
调用同一算法。算法与 FFI DTO 中的路径属于调用 owner 验证后的本机路径，不是授权凭据；
Linux guest 路径继续由原文件 owner 映射，不能把此 API 直接注册成绕过权限的 AI/扩展工具。
新 Flutter 业务入口仍需经实际 FileAccessPort 的资源引用/授权后装配，当前 Windows 引擎验证
只搜索自身创建的临时夹具，不接管产品工作区。搜索只读，不创建第二份文件或授权状态。

扫描保留所有匹配计数和既有短预览规则，按行流式处理；单行最多 8 MiB、上下文最多 4096 行、
匹配模式最多 1024 个且合计 1 MiB、结果最多 10000 个文件。超过限制明确失败，不能截断搜索输入
或把 I/O/正则错误伪装为没有匹配。预览仍为每上下文行 400 字符、合并上下文 4000 字符；
这是原代码搜索结果摘要规则，不改变文件正文。UTF-8 损坏字节、CRLF 与原投影保持一致。

Dart 的可取消搜索使用操作独享的 `CodeSearchCancellation` 不透明句柄。取消只设置原子信号，
Rust 在目录遍历、逐行/分段读取及返回前检查；确认取消时返回错误而非部分成功。
句柄销毁由调用方在任务结束后显式执行，关闭页面不等于搜索已经停止。
取消不能中断操作系统当前阻塞的同步读取，生效边界是下一次读取分段检查；
它不撤销文件权限，也不持有工作区事实。Kotlin 既有搜索入口继续使用同一算法。

`kiyori_platform.BrowserPort` 使用 `kiyori/browser/v1`，只引用实际存在的共享
Browser Runtime / WebSession / WebView。`listSessions` 不构造引擎，返回最多 256 个
会话 ID/Profile；`attachSession` 签发绑定期内引用，不能创建、激活或关闭网页。
`observe` 仅返回当前 URL/标题、loading/pageLoaded/SSL 事实及原文档 token/导航 generation；
URL/标题最多 32768/8192 UTF-16 单元，超限明确拒绝，不读取 DOM、Cookie 或凭据。
这些内存投影不持久化，无痕页面不因此进入恢复/历史。

`navigate` 需要该引用观察所得的文档身份，只接受明确 HTTP(S) 或 `about:blank`，
拒绝 user-info、脚本、file/content、裸路径、控制字符与非法 URI；不附加任意 headers。
提交先走原 `ToolPermissionSystem` 的 `browser_navigate` 批准，再核对同一绑定、引用、
owner、会话对象、WebView 和原文档 token/networkReadyNavigationGeneration。
人工导航或已排队代理导航均可使旧观察失效；失败不自动重试。
原 owner 受理后可能等待代理启动，响应仅 `accepted=true`，不能推断页面完成。
后续显式 `observe` 才提供当时的加载事实，不将一个采样升级为完整网络/页面验收。

绑定最多 8、每绑定引用 16/待批准导航 4，同一引用只能等待一次导航批准。
所有桥操作在主线程，`request-N` 在每绑定内严格单调且不能重放。
`release`/`closeBinding`/Activity 销毁使迟到批准与响应失效，取消未提交操作；已经受理
的导航继续归原 owner，桥不调用 stopLoading/destroy 或修改其他消费者的导航状态。
内部混合页为唯一人工消费者，Windows 浏览器端口及 AI 审计/账本迁移仍独立验收。

## 一个领域一个事实所有者

每个领域有明确的 `native` 或 `rust` 接管状态，在进程初始化时装配，不能在执行失败后自动换实现。
切换表由宿主能力装配读取；不根据“哪个调用成功”决定 owner。
UI Controller 保存展示状态和订阅；Rust/原生 owner 保存业务与实际引擎事实。

| 操作 | 必须使用的共同事实 |
| --- | --- |
| 人工浏览、AI 网页操作、用户脚本 | 同一 WebSession、授权与真实 WebView |
| 人工终端、AI 执行、代码运行器 | 同一终端会话与执行身份；输出可在可见终端观察 |
| 文件管理、工具操作、文档打开、AI 产物 | 同一资源引用、工作区与授权范围 |
| 音乐、视频、网页媒体、AI 播放 | 同一播放会话和占用规则 |
| 对话、工作流、插件请求工具 | 同一能力编译、授权、执行账本和取消机制 |

UI 先迁移时，通过类型化 channel 委托现有 owner，不直接读取其数据库文件。
Rust 接管时，所有旧客户端先切到新外观，再关闭旧写入口。没有双写阶段。

## 命令、快照与事件

接口使用稳定 DTO、枚举和明确可空字段。公共业务接口不使用无约束 `dynamic`、
任意 JSON 字符串或 UI 类型。FFI 生成器、Rust 运行库与 Dart 绑定版本必须一致。

每条有副作用的命令至少包含 request/operation 标识、所属 session/resource、预期修订和必要授权上下文。
返回区分“已受理”“已提交”“完成”“失败”“取消”“提交结果未知”；受理不等于真实引擎完成。
Snapshot 携带 owner generation 和 revision；Event 携带 session、generation、sequence 与类型。
旧代际回调被拒绝，事件缺口触发重新订阅权威快照，不能用本地猜测补事件。

事件只在权威写入后发布，订阅取消与资源释放分别处理。
高频 token/终端/进度更新使用有界批次、流与背压；重要执行与审计事件不得静默丢失。
新界面订阅先取得快照与续接位置，避免“快照和后续事件之间”的竞态。

## 错误、取消与重试

内部 Android `TerminalPort` 使用 `kiyori/terminal/v1`，以 binding→现有 session→临时 resource
附着逻辑终端，列举/附着不 initialize/create/switch/closeSession。原人工终端两处入口将已有
TerminalManager 注册给同一薄 `Terminal` 外观；桥只读取 existingInstance，未装配明确失败。
构造 TerminalManager 会自动初始化默认会话，因此不能为能力列举调用 getInstance。

一次绑定内 requestId 为严格单调 `request-N`；已完成身份不复用，拒绝重放真实命令。
执行前实际 `ToolPermissionSystem` 按当前 ALLOW/ASK/FORBID 批准，批准后再次核对 owner/session
及资源。端口不接收任意 AITool，也不接管 AI 审计/执行账本；人工调用不能冒充 AI 已批准调用。
本桥最多 8 bindings、16 references/binding、4 operations/binding，跨绑定真实执行最多 4。
取消/释放/关闭等待命令 runner 收束，未确认时明确 cleanup_unconfirmed；取消中的任务仍占容量。
销毁 Activity 会使回复失效并取消精确命令，不能关闭其他 owner 的 session 或销毁 terminal。

runner 与原工具共用有界 transcript，完整输出保留 BOM/CRLF，超过原 4 Mi 字符安全上限则按
原工具明确 head/tail 和 outputTruncated/originalOutputChars，不把短前缀冒充完整输出。
channel 用 outputBytes，回包携带匹配的 operation/resource/request/generation，Dart 验证
完成/超时、sessionHealthy/recovered/contextPreserved 事实；默认前台 deadline 30 分钟。
内部消费者只汇报读取量和执行事实，实际终端 UI 继续由原 owner 显示输出，避免复制大文本布局。
Windows 对此 channel 明确尚未实现；PTY、SSH 与实际批准/取消现场仍按专项验收。

Windows 内部页另使用独立 `kiyori/pty/v1` 交互端口。原生 `PtySession` 持有 HPCON、
真实 cmd 进程、Job 与同步 client/overlapped host 管道；绑定/会话引用不暴露 OS 句柄或 PID。
人工 create 才启动系统 `cmd.exe /d /q`，显式 application 与禁止继承宿主 std handles 保持
输出归入同一 ConPTY，既不构建平行 Android owner，也不冒充 `TerminalPort` 命令执行。

协议严格校验版本、字段、binding/resource 与单调 request。最多 8 bindings、8 个尚未清理
的实际会话及每 binding 8 个待操作；每会话按主线程受理顺序用单个 worker 执行，避免键入
乱序。read 最多 64 KiB，1 MiB 输出队列提供背压；Dart 单消费者校验 frame sequence，
严格持续 UTF-8 decoder 保留拆分字符，xterm 4.0.0 的 2000 行 buffer 只拥有可见投影。

write 只确认输入字节送达；Ctrl-C 不等于已取消，退出码只由真实进程退出事实产生。
显式关闭先撤销消费者/取消写等待，reader drain 避免旧 Windows HPCON 同步关闭死锁；
Job 终止、进程等待、Job active process 为零与句柄释放后才返回 settled。
closeBinding 同时收束已创建、创建中和关闭中的会话，关闭中的资源继续占容量；
不能从新版 Windows ClosePseudoConsole 的返回推断进程树已退出。
桥销毁时清理脱离 messenger 执行，未确认清理记录诊断。AI 批准/账本、SSH 与现场输入法
仍独立验收，不能通过向 shell 写文本伪造工具完成或恢复事实。

- 错误保留稳定代码、所属领域、脱敏诊断和操作身份。平台不可用与尚未实现均明确可见。
- FFI 边界禁止 Rust panic 跨 ABI 传播；错误转换为可观察结果，不能吞掉实际失败。
- 取消是 owner 对执行的请求；只有 owner 确认后显示取消完成。子任务、进程树、网络流与句柄一起闭合。
- 超时不表示未执行。模型 POST、文档保存、文件操作等提交结果未知时不自动重做。
- 只对有明确幂等/未提交证据的操作设计重试；未知执行保留 operation_id 并按原身份查询/恢复。
- 用户授权绑定范围、代际、身份和有效期；旧对话、旧窗口、旧授权回调不得继承到新请求。

沿用[现有 AI 执行](ai_execution.md)、[网络路由](network_proxy.md)和对应领域的失败语义。
不得为框架迁移新增静默直连、换模型、换 endpoint、伪造结果或原生回退。

## 线程与资源

共享 Rust `transport::sse` 只持有一条网络流的 framing 状态，不接管模型请求、数据库或审计。
`decodeModelEventStream` 将调用者提供的字节流以 4 KiB 批次串行交给不透明 Rust decoder，
通过 Dart Stream 背压返回 event/data/lastEventId 与服务器 retry 建议；取消或结束释放解析引用。
framing 支持单次首 BOM、CR/LF/CRLF、拆分 UTF-8、多行与空 data、id 清空/NUL 忽略语义。
采用模型协议的严格 UTF-8 策略，损坏输入明确失败；保留最多 1 MiB 总字段 buffer 和 4 KiB id，
FFI 单次输入 64 KiB/输出 1024 个事件，超限后 decoder 关闭，不能复用坏流继续拼参数。
EOF 丢弃未闭合事件并明确失败；正常帧边界 EOF 仍只表示传输结束，provider 明确终态与工具
参数/审计收尾必须独立验证。retry 建议不授权重发模型 POST。当前 Kotlin provider 继续拥有
真实模型网络执行，本模块尚未接入默认产品数据或 AI 工具链。

`assistant::responses_tools` 与不透明 `ResponsesToolStreamDecoder` 只解析一条响应的工具组。
每个 JSON event 必须携带真实 `sequence_number` 与稳定 response identity。
官方[创建接口完整流示例](https://developers.openai.com/api/reference/resources/responses/methods/create)
从 `0` 开始，[事件参考](https://developers.openai.com/api/reference/resources/responses/streaming-events)
另有 `1` 起始示例。首条仅兼容 `0` 或已有 `1` 起始格式，此后严格逐条递增，不跳号、不重编号。
Room 的 `-1` 仍只表示尚未提交，已存事件及 schema 不改写；恢复必须读取真实已提交游标，
合法 `0` 不能当作未提交状态丢弃。
delta 按稳定 item/call 身份和 output_index 追加，不能按文本前缀去重。completed 文档须有
一致 status 与完整 observed 工具集合，参数必须是完整单个 JSON object，名称/身份/参数冲突
或缺项/重复均在整组发布前失败。最多 128 calls、单参数 1 MiB、总组 4 MiB、身份 4 KiB；
serde_json 的 arbitrary_precision 保留数值精确性，原始参数字符串不重新序列化后覆盖。
`decodeResponsesToolGroup` 串行消费真实 framing 事件，完成并验收流尾后才返回不可变候选；
failed/incomplete、重放/缺号、EOF/[DONE] 缺 completed 或尾部失败不会返回可执行组。
候选仍须通过原工具权限与副作用账本，不代表工具已执行，也不证明完整正文/思考/用量等
provider 字段已迁移或验收；当前 Kotlin provider 与 UI 继续运行原有效链。

`assistant::responses::ResponsesStream` / `ResponsesStreamDecoder` 提供统一 Responses 投影，
每个 JSON event 只解析一次，顺序/身份/终态与工具组共用原协议核心。正文严格追加；
done、part.done、item.done 和 completed 只补齐兼容前缀，实际分叉明确失败。
思考 summary/content 按 output 与 part 身份去重，分段使用原 `\n\n` 分隔；
reasoning item 的 `encrypted_content` 只保留为独立重放资料，不当作明文思考。
正文与思考各最多 4 MiB、1024 parts，metadata 另有 4 MiB 上限；超限拒绝，不截断正文。

用量解析与流式累计合并统一归 `assistant::usage`：Android Chat/Responses 的真实消费者通过
JNI `projectUsage` / `observeUsage` 委托共享核心，Flutter 流端口消费同一解析。宿主只持有
单请求累计快照与 DTO；Rust 合并函数无隐藏状态，clear 由原请求生命周期执行。
累计字段是快照而非增量，不能相加；缺失/null 不清空已报告字段，非空坏值必须覆盖旧值。
非对象 details 使缓存报告无效或撤销推理上报，不能延续旧计数冒充有效值；合法后续对象可恢复。
字段优先级、缓存命中/写入互斥、未知与无效标识保持原合同。
整值小数/指数通过十进制精确检查，禁止 f64 舍入、负数、分数或 Int32 越界计数入账；
推理计数必须是输出子集，缓存矛盾仍保留 `Invalid`。这不授权计费、持久化或审计写入。
`decodeResponsesStream` 串行 await FFI 并在取消时 dispose，普通片段可以即时投影，
completed 更新及工具候选只在 framing 流尾与 decoder.finish 全部通过后发布。
`decodeResponsesToolGroup` 使用同一入口，不创建第二条正文/工具事实源。
恢复续接、真实 HTTP 请求、拒绝/音频等其他内容类型及完整 provider 接管仍按专项推进。
事件字段依据 [Responses 官方事件参考](https://developers.openai.com/api/reference/resources/responses/streaming-events)
与原 Kotlin 投影核对；缺失的 response_id 继承已建立身份，显式身份变化拒绝。

| 资源 | 持有者 | 跨边界表示 | 释放条件 |
| --- | --- | --- | --- |
| Runtime 与 AppStore | 产品装配 | 不透明 Runtime handle | 全局停止，等待任务关闭并完成存储刷盘 |
| WebView / WKWebView / WebView2 | 平台 browser adapter | session id + generation | 会话 owner 关闭；页面隐藏仅解除展示 |
| PTY / process tree | terminal adapter | terminal/operation handle | 退出或显式停止；收束读写与系统句柄 |
| Surface / Texture / Office 引擎 | 原生 media/documents adapter | 有代际的 lease | detach 确认后释放；旧 lease 不释放新资源 |
| File/SAF/bookmark | FileAccessPort | 稳定 resource ref + access grant | 明确 revoke/close；不是任意字符串路径 |
| FFI stream/subscription | bridge 与真实 owner | subscription id | 页面退订；业务后台生命周期继续由 owner 管理 |

在 Android UI 线程执行 WebView/系统视图操作，在 Office/推理引擎指定线程执行引擎调用。
Rust async 执行器不能阻塞等待 UI 线程同步回调；双向调用需要异步完成和有界超时。
禁止调用者通过析构/GC 的偶然时序决定业务停止；dispose/close 有显式协议并可重复安全调用。

大文件、帧、音频和文档块避免重复全量跨语言复制。采用有界缓冲、必要的零拷贝或共享句柄时，
必须描述长度、所有权、有效期和释放方；借用内存不能超过 Rust 对象生命周期。

## Responses 请求编译与失败决策

`assistant::responses_request` 将调用者提供的 Chat-style JSON 编译为 Responses wire JSON；
异步 `compileResponsesRequest` 仅转换请求，不发送 HTTP、不读配置、不改历史或数据库。
Android 实际 `OpenAIResponsesProvider` 由宿主一次装配 Chat 历史、参数和工具 schema，随后通过
独立 `kiyori_runtime_jni` / `KiyoriResponsesCore.compileModelRequest` 调用统一核心；旧 Kotlin
分段 feature/prefix 生产编译已经退出。低层 `OpenAIResponsesPayloadAdapter.toResponsesRequest`
继续通过 `compileRequest` 复用历史转换。JNI 不拥有网络、配置、Room 或工具权限。错误以不含正文的机器标识明确抛出，
没有备用编译器。JNI 在复制前检查长度，严格解码 JVM modified UTF-8 并拒绝孤立 UTF-16
代理项，不使用 `jni 0.21` 的 lossy 字符串转换；直接复用其已经锁定的 `cesu8 1.1.0`，
没有引入新版本或远端服务。最终 UTF-8 字节限制仍由核心核对。
保留额外用户参数，转换 max_tokens、response_format、reasoning_effort 与嵌套 function tools；
已有 max_output_tokens / reasoning.effort 优先，旧 max_tokens 在任何键序下均移除，避免双额度字段；
plain reasoning 模式保留 system 指令层级。
历史工具调用按稳定 ID 与精确参数身份去重，平行结果允许逆序，孤儿、缺失、冲突在提交前失败。
非文本工具输出采用 canonical JSON，避免原 JSONObject 键序影响精确去重；正文输出保持原文本。
assistant 图片按原 text/image 顺序拆为 assistant/user 组，视觉组带来源说明；图片不删减，
encrypted reasoning 与明文 think 分别重放，不能把 encrypted_content 变成可见正文。
标签按最内层线性提取，保留外层/其它 provider 内容；坏 metadata、坏字段类型、超限明确失败，
不复制旧 Kotlin 的损坏 metadata 忽略行为。显式 JSON null 沿用原历史转换为 `"null"` 文本。
请求/结果 16 MiB、历史/内容 16384 items、4096 calls、单参数 1 MiB、身份 4 KiB；
base64 0.23.1 用于原 metadata 的可选 padding 与空白解码，regex 复用已有 1.13.1 版本。
正式共享夹具由 Rust、原 Kotlin JVM 与 Windows 真 FFI 消费，严格新错误边界单独标记。
`assistant::tool_discovery` 纯工具发现编译保留原 8 个延迟函数门槛、即时工具名单和已有
tool_search 配置，输入不修改；enabled 必须来自模型能力事实，不能从工具数量猜端点支持。
该模块由统一编译 FFI 与 Android `OpenAIResponsesToolSearchCompiler` 的 JNI 薄适配共用；
请求配置与历史装配仍由 Kotlin owner 提供。非法工具元素明确拒绝，不静默丢弃。
`assistant::model_request` 只编译调用者提供的已确认 profile 与用户五档思考意图；
验证完整质量映射、wire/summary/replay 兼容和非空缓存命名空间。不支持关闭思考时明确拒绝，
不生成默认档位；关闭思考不启用 summary/encrypted replay，background/store 只来自显式能力。
此纯模块未接管模型目录、端点识别、配置或 provider 接线，具体供应商事实仍由原 owner 持有。
`assistant::responses_features` 接收已编译意图，设置 effort/summary/include/background/store，
保留用户已配置 summary 与不相关 include；Astra/Sol 6.1 参数移除与官方缓存 TTL 按原 profile 事实
接线，compatible endpoint 不自动取得官方缓存字段。坏 reasoning/include 与缺失 store 明确失败。
`assistant::request_compiler` 将 profile 解析、用户意图、历史转换、工具发现、缓存分组、
供应商字段和稳定前缀标记串为一个纯入口；`compileModelResponsesRequest` 返回请求及能力事实，
不跨边界传递 API key、HTTP client 或数据库。供应商身份与协议合同分开；只有原始官方端点
及 OpenAI 合同身份能授予官方权限，generic 配置、别名和路径规范化不能提升权限。
配置与 source 的 model/stream 冲突在提交前拒绝。关闭思考先移除 encrypted metadata，
用户已设置缓存键、模式、额度与 summary 保持原合同。JSON null tools 不参与自动分组。
此入口已接入 Android 实际 Responses provider，Flutter 通过类型化请求端口使用同一规则。
`ModelCapabilityResolver` 的 Responses 分支也通过 `resolveModelProfile` 解码 Rust 能力快照，
保持 UI、路由、流恢复和请求编译的能力一致；Chat resolver 保持原接口与策略。
精确匹配 `gpt-6.1-sol` 及完整日期后缀，不将 preview/年份别名自动视为该能力。
JNI 配置上限 64 KiB，缺字段或错误类型明确拒绝；供应商身份不替代 Responses 协议合同。
统一编译在同一 JSON value 上连续处理，仅预存连续 system/developer anchors 的 canonical
缓存摘要输入，不复制整份动态历史或反复解析中间 JSON；有用户历史但无 anchor 时仍保留原空 anchor 分组。
Kotlin HTTP、配置与数据 owner 继续持有真实调用；此接线不等于 Flutter 产品主 UI 或数据库迁移完成。

`assistant::prompt_cache` 沿用原 Kotlin canonical 实现的 Kiyori v2 路由格式：
摘要输入以 `kiyori:prompt-cache:v2|` 开始，保留 namespace/model/toolCall/tools 和连续
system/developer anchors，动态用户轮次不进入分组。对象键按 UTF-16 排序，逗号空格分隔；
字符串采用标准 JSON 转义，数值采用有限 binary64 的 16 位十六进制位模式，正负零统一。
该数值投影只用于分组，超出 binary64 精度的数值可能共享路由；真实前缀匹配仍由供应商
完成，不影响工具身份、精确参数比较或请求正文。非有限数值明确拒绝。
SHA-256 前 48 hex 加 `kiyori_resp_`；这是远端缓存分组，无持久化消费者，变更只使首次分组
重新建立。不得复用该摘要作为请求、恢复、工具或审计身份。
sha2 0.11.0 是此纯核心摘要所需的锁定依赖，不引入网络能力。
Android `buildPromptCacheKey` 同样经 JNI 调用该共享实现，旧 Kotlin canonical/hash 实现已经退出；
namespace/model/toolCall/messages/tools 来自原 owner，动态轮次不改变缓存分组。

`assistant::responses_execution` 只解释宿主确认的 HTTP 失败与已提交恢复游标，不创建网络或账本。
Android 实际 `OpenAIResponsesHttpFailurePolicy` 经同一 JNI 调用共享失败分类，wire 编码显式映射，
不依赖 enum ordinal，也不把超范围 Int 截断为另一 HTTP 状态；HTTP 客户端仍执行原请求与退避。
POST 429 为显式拒绝；408/409/5xx 为 submission unknown，不授权重新 POST。
已知 response 的 GET 404/410 过期，408/409/429/5xx 仅支持重试同一 response。
恢复 ID 非空且不超过 4 KiB，序号必须在非负 Long 范围；调用者须从唯一持久化 writer 的已提交
事件取得游标，DTO 校验不能证明其已持久化，也不能代替权限、URL 编码、代理或事务校验。

`assistant::committed_responses` 在统一 decoder 前提供纯提交确认边界：prepare 只返回待写事件
身份与待写消息快照，confirm 检查 local execution/response/sequence/type/原始 payload SHA-256 与唯一 writer 的成功结果一致，
此后才返回正文、思考、用量和工具候选。存在未确认事件时不接收下一条，也不允许 finish。
失败/unknown/取消需 abandon，再从唯一 writer 的已提交事件重建，不保留第二份事件账本。
恢复重放不再次发布旧投影；失败、取消、incomplete 终态也必须先确认提交，再报告生成失败，
没有成功或工具候选。回执 DTO 的相等不能证明事务已完成，宿主端口必须取真实 writer 结果，
禁止直接把 prepare 身份回填 confirm。`CommittedResponsesDecoder` typed FFI 与 Dart
`ProviderEventCommitPort` 已接线，串行 readCommitted→prepare→append→confirm；重复事件只交
唯一 writer 校验原字节，确认后无投影、游标不倒退，重建事件必须完整单调，不能跳号/重放。
已存成功或失败终态不再读取网络或重复工具；新 completed 明确收尾，不等待中转 EOF/[DONE]。
提交层检查原始字节/体积并解析 JSON 后，直接借用同一 Value 进入既有协议 decoder，
再生成持久消息候选；不重新编码或解析同一事件，也不持有额外的事件缓存。内部已解析入口
共用原错误收尾与关闭规则，不向 JNI/FFI 开放绕过原始体积限制的入口。
`assistant::execution_projection` 在同一提交会话内生成生命周期、正文/拒答/思考分段、工具参数、
用量和错误快照。中间 delta 也进入 `message_provider_states.outputItemsJson`；重复片段严格追加，
item/part 完整快照只补缺失后缀，已绑定 item 身份优先于被过滤终态 output 的数组位置。
未变化 item 通过只读 Arc 共享，字节预算缓存于 item，候选不复制整段历史；所有输出与分段有界。
拒答是用户可见的模型输出：`response.refusal.delta` 读 `delta`，done/part/item/终态快照读
`refusal`，沿用普通正文的提交、后缀协调与显示通道，不当作 reasoning 或工具调用。
同一 content part 不得在正文/拒答之间变更身份，冲突关闭；完整快照不能重复或抹去已确认文本。
保留的 Kotlin 非 background 与非流式解析也呈现同一拒答原文；通用图像处理器的 handled
只说明内容已呈现，不能跳过 Responses 终态校验或把 incomplete 当作成功。字段依据
[官方事件定义](https://developers.openai.com/api/reference/resources/responses/streaming-events)（2026-10-19 核对）。
`ProviderEventCommitPort.append` 必须在原始事件/游标的同一事务保存 `pendingMessageStateJson`；
该参数是待写内容，不能单独当作提交证明。只读恢复依据真实已提交事件/回执重建同一快照，
既不再次发布旧增量，也不发送请求或调用工具。Android 的 `restore` 是宿主恢复适配入口，
本次没有宣称应用重启后的 UI/自动续流消费者已经接通。
Android background/可恢复请求通过 `kiyori_runtime_jni` 接入同一提交投影：Kotlin 仅绑定宿主身份、
DTO 和 commit Mutex，向唯一 Room writer 提交 Rust 消息快照与审计，Rust 核对 writer 回执后才发布正文、
思考和完整工具组；确认的重复事件不重发，失败终态先入账，再由宿主保留供应商错误详情和用量。
原始工具组进入同一个 markup、权限检查与 CAS 执行账本，不直接执行 Rust 候选。
失败、unknown、取消不污染已提交投影，回执核对原字节和 SHA-256。JNI 句柄为不复用的单调编号，
每个执行显式 close 等待在途同步动作并释放会话；错误和取消路径也必须释放，不依赖 GC。
非 background 端点尚无远端序号/恢复合同，继续走原显式能力路径；不是失败后的自动切换。
Rust 没有创建第二个数据库 writer；Windows 文件夹具与 JVM/Room 集成证据不代替 Android
Keystore、真实模型端点、设备和升级现场验收。

## 平台能力与权限

能力查询报告 `supported`、`available`、`authorized` 和当前具体限制，不能只报告布尔“支持”。
产品 UI 据真实能力呈现操作，授权过程由对应平台 owner 完成。
用户明确授权之前，AI 不得为了探测能力执行真实副作用。
不支持的平台给出准确范围，不展示可点击却没有实现的成功按钮。

Android SAF URI、Windows/Unix 路径、Apple bookmark 不能混为同一可执行路径。
资源引用由核心解释，平台 adapter 解析真实授权；路径规范化、遍历、软链接、TOCTOU 和撤销
在实际打开操作处校验，不能只在 UI 输入时检查一次。

## 工具调用协调与唯一账本

`assistant::tool_invocation` 只计算类型化规则；Android 通过现有 JNI JSON string ABI 和固定的
`Action/Decision/Receipt` 薄适配使用它，其他宿主可消费相同 core 类型。未接入的入口不能宣称已迁移。
原 `ProviderExecutionRepository` 在同一 Room 写事务中读取、校验和更新原账本行，事务成功后才返回
`execute` 或已提交结果。Rust 不建立第二个内存 registry、CAS、数据库、权限 owner 或 handler。

稳定身份为 provider、response ID、call ID；operationId 绑定上述身份和 local execution，
资源绑定当前 chat/execution。参数采用递归 UTF-16 键序 canonical JSON 与 SHA-256，
保留数字词法和精度、数组顺序、字符串类型；同身份参数或工具名冲突拒绝执行。
原字节摘要先验证后 canonical，兼容旧账本已经保存的参数字节，不改历史主键或 call ID。

`PENDING → APPROVED → RUNNING → COMPLETED/FAILED` 表示等待原权限批准、领取和 owner 回执。
`DENIED` 为持久拒绝；`CANCELLING` 仍占用领取，只有实际 owner 的确认才能成为 `CANCELLED`。
`UNKNOWN` 保存 operationId/attempt，不能自动回到 pending 或重做；原 owner 的明确结果可收束它。
`COMPLETED` 仅表示已提交的真实工具结果，结果里的 success/error 决定 UI 成败，不能只据此显示成功。
消费者取消、超时和结果提交失败不能证明副作用未发生；完成通知必须在原账本提交之后发布。

权限回调和执行回执绑定 operation/resource/generation/attempt；旧代际和旧 attempt 不能完成新操作。
已提交结果的复用仍须经过原权限和暴露检查，不能在权限撤销后直接披露旧结果。
进程 epoch 只识别旧 owner，不能授予权限。重启后的旧 running/cancelling 变 unknown，
未领取的旧批准回到 pending 并更新授权代际；已完成调用复用原结果，不自动执行。
schema 25→26 在原工具表增加协调元数据，旧 running 保留为 unknown；不新增持久化 owner。
权限 UI、ToolPermissionSystem、Keystore、系统句柄和具体 handler 始终仍归原宿主。

模型取消的 HTTP 2xx 只表示受理。共享核心要求返回相同 response ID 和 `cancelled` 状态，
否则原执行仍保留 `CANCELLING` 或明确错误；取消与并发完成不能互相伪造终态。

## 敏感数据与审计

平台安全存储持有密钥与凭据，核心取得受限引用或短期需要的值。
凭据不进入插件环境变量、普通 DTO、事件、错误、日志或审计明文。
未知提交、拒绝、取消和实际完成分别保留事实，展示投影不能改写审计事实。
统一 request_id 用于诊断；日志默认脱敏并有容量/保留策略。

## 接管交接协议

1. 对所迁移领域标记维护/交接状态，停止新写入并收束进行中的任务。
2. 在旧 owner 导出/读取已确认事实后，完成有校验与恢复点的数据转换。
3. 原子切换 owner 记录、绑定所有人工/AI/扩展客户端；确认没有旧写入口。
4. 新 owner 发布初始快照，重新绑定必要资源与订阅；系统授权不通过伪造记录恢复。
5. 对同资源修订、并发打开、后台恢复、崩溃重启、重复关闭进行验收。
6. 只有验收满足，才删除旧实现、兼容入口和临时装配。

进程内业务接管不是热替换任意数据库的承诺。涉及 schema/加密/系统句柄的迁移，
在安全生命周期点执行；失败时保持可见的迁移状态和明确恢复操作。
