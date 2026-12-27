# AI 请求与执行契约

普通工具调用由 `ToolExecutionManager` 委派唯一 `ToolPermissionSystem`，按当前工具 override
或 master 的 ALLOW/ASK/FORBID 批准。模型 `rawText`、XML 标签和参数均不是授权事实；
含 `deny_tool` 的正文或文件名不能跳过用户批准。既有 CLI 公共 search/proxy 入口仍遵循其
明确暴露策略，代理的实际目标由原代理执行入口另行检查权限；本规则不新增通用免批准入口。
权限弹窗的结果捕获创建它的请求 callback，并校验仍是当前请求；旧弹窗迟到结果不转交
当前新请求。取消/超时先清理旧视图再释放互斥锁，避免残留弹窗阻挡后续批准。

本文定义请求编译、提交、取消、恢复与历史重放的不变量。产品总览见 [CONTEXT](../../../CONTEXT.md)，详细设计见 [统一模型能力与可恢复执行](../architecture/model_capability_and_resumable_execution.md)，现场验收见 [AI 中断恢复](../../TODO/ai_interrupted_turn_recovery/index.md)。

## AI 消息中的可视化回答

光标与气泡样式在 AI 正文中注入专用渲染器，仅识别信息串完全匹配的顶层反引号围栏。
普通 Markdown、用户消息和教学用代码块不会因此获得脚本执行能力。生成中的未闭合块只显示准备状态，
终态残缺内容明确标为中断。关闭可视化时不创建交互组件。历史消息保留原文和版本。

- WebChat 光标与两种气泡布局共用 `SafeHtmlCard` 显示已闭合的 `html` 消息块。仅接受配对的被动
  排版标签、换行、分隔线和用户主动打开的链接。链接只接受带引号的 `href`，目标须为无凭据的
  绝对 HTTP 或 HTTPS 地址，新窗口隔离来源与打开者。卡片不加载图片、媒体和其他资源，不接收
  自定义属性、样式或脚本。每块至多 262,144 个 UTF-16 代码单元、4,096 个元素、32 层嵌套。
  超限、属性不符或标记不匹配时整张卡片只显示拒绝原因。原消息身份、内容、普通文本与 Markdown
  的展示入口保持不变。支持数字字符引用及 `amp`、`lt`、`gt`、`quot`、`apos`、`nbsp` 六种命名实体，
  其他命名实体按原文展示。网页端拒绝标签市场中带 `class="status-card"`、`color` 和 `metric` 等
  自定义标记的卡片。该限制不改变原生交互回答的独立渲染协议。
- `kiyori-viz` 沿用 v1 声明和 48 KiB 上限。原生组件负责图形、表格、键盘与触控。
  生成时各类卡片的专有字段一律放入 `data` 对象。`comparison` 对比矩阵同时接受无 `data`、
  根对象含 `columns` 和 `rows` 数组的声明，此时只从根对象读取矩阵、从零计数的推荐列及结论。
  显式提供 `data` 时仅解析该对象。两种结构均要求 2 至 6 列、1 至 16 行，每行的值与列一一对应。
  数据视图按 12 行分页。卡片复制使用当前参数和完整数据，整条消息复制、朗读和摘要按原始回答投影。
  时间轴按同名任务调节时长，仅顺移同一轨道中连续相接的后续任务。
- `kiyori-widget` 承载至多 256 KiB 的独立 HTML 片段。允许内联样式和脚本，禁止外部资源、
  联网、文件与内容提供器访问、弹窗、表单提交和页面跳转。每份文档使用独立的随机 HTTPS 来源，
  只接收匹配来源主框架的高度、错误和状态消息。没有工具调用、宿主对象或聊天数据接口。
  读取 `window.openai.widgetState`，通过 `window.openai.setWidgetState(value)` 保存不超过
  16,384 个 UTF-16 代码单元的 JSON。内联与全屏移动同一个 WebView，查看源码时暂停它。
  渲染失败可查看、复制原始片段。消息摘要和朗读不展开脚本。
- 同一聊天界面的状态以消息、变体、重复序号、节点位置和内容区分，最多缓存最近 48 个条目。
  视图重建可复用选择、输入和小组件主动保存的状态。进程结束、离开聊天或缓存淘汰后不保证保留。
- 承载交互回答的流式和静态 Markdown 不对整条回答做圆角裁剪，保留每张卡片自身的边界。
  普通和宽版 AI 气泡将圆角、图片或玻璃装饰绘制在正文后面，背景裁剪不参与正文命中测试。
  首页在按下时用当前布局坐标把同一根视图内的卡片可见范围转换到 AI 宿主坐标系。
  从卡内开始的指针序列不参与首页翻页判定，手指移出卡片也不改变归属。组件销毁后移除其登记。
  卡内按下即暂停流式自动跟随。子控件优先处理点击和横拖，外层消息不接收
  卡内长按。内联纵向滚动留给阅读列表或仍可滚动的嵌入内容，全屏画布支持二维拖动。
  抬起、取消与组件销毁后释放手势。卡片外仍可右滑返回首页。

## 长任务与单轮请求上限

普通 `CHAT` 在发送时从 `ApiPreferences` 读取一次请求上限。可选 32、64、128、256，默认 64。
首个请求、工具后续请求与纯思考或截断恢复同计，每轮计数单调递增。连续恢复上限仍为 3。
这是模型步骤数，不等同于工具数、传输层 attempt 或价格上限。子任务与专用功能继续使用原有边界。

- `runConversationSteps` 每次等待本批工具、发布和后续模型流结束，再释放任务并处理下一步。
  关联深度只记录先后关系。取消或执行上下文失效后不再领取下一步，失败按原提交边界传播。
- 只读白名单每批最多 4 个并发执行者，完成后继续领取；结果由原发布器按模型顺序发出。
  下载、共享网页访问及写入均作为串行边界，既有权限、账本与批准流程不变。
- 剩余 8 次内提示优先交付与验证，倒数第二次标明最后的工具机会。提示以阶段为单位保持稳定，
  只修改当次请求系统内容，不改历史、工具结果或用户原文。末次请求移除工具声明，保留已闭合的调用与结果。
  若仍给出工具调用、截断调用或只有思考，明确停止，禁止执行新副作用或把无正文当作正常回答。
- 连续整批失败按工具名、有序参数及错误的临时 SHA-256 比较，忽略每次变化的调用 ID。
  第二次起提示纠正，第四次进入只回答阶段。出现成功、不同输入或不同错误即中断连续计数。
  正常重复轮询不因工具同名而受限。不得自动扩额、自动重复提交或换模型。

## 工具返回预算与执行诊断

`ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS` 统一规定文本内联预算为 24000 个
UTF-16 字符，摘要头为 280 字符；这是字符数，不是 UTF-8 字节或 token。系统提示和
`get_artifact_paths.inlineTextChars` 显式公开预算。完整原始工具结果仍进入原审计链，
原始账本提交后，对话投影在超限时保存到本次 Android 产物根的 `tool-results/` 并返回文件链接、
原长度和摘要。成功/失败、调用身份及媒体附件保持原语义，不重新执行已发生的副作用。
保存失败明确报告类型，不输出内部异常正文，不将已成功的原操作改成失败。取消继续传播。
文件读取自身的字节限制、终端捕获上限与最终协议消息 64000 字符保护上限仍分别生效；
已经被源工具截断的内容不能由该落盘层恢复。完整文本可用 `read_file_part` 分段读取。

`code_runner:get_environment_info` 用一次只读命令探测解释器、编译器和受管虚拟环境，不创建 venv。
返回内联脚本的工作目录。命令路径仅说明可以找到该入口，不保证编译、依赖或网络可用。
`super_admin:terminal` 前台非零退出保留原始状态；丢失 Shell 上下文时提醒核对副作用并恢复目录及环境。

`code_runner` 复用可见 PTY；SDK 非零退出抛错时，仅恢复携带合法终端结果的 `Error.data`，
连接/权限/协议错误继续失败。Python、C/C++、Rust、Go、Ruby、Node.js 的源码和文件执行返回独立
`stdout`、`stderr`、`exit_code`/`exitCode`、`phase`、`timed_out`/`timedOut`、`durationMs`、`language`
与 `script_preview`；stdout/stderr 由两个并发 `tee` 消费，等待两者完成后读取，不能把 PTY 混合流称为 stderr。
Go 的编译与运行两阶段、Ruby 和 Node.js 运行均复用该双流路径；编译或运行失败保留对应阶段、退出码、stderr 和可读的源码预览。
QuickJS 的 ES5 脚本/文件执行也返回同形信封：`exitCode=0` 时 `stdout` 为旧展示文本，`stderr` 为空；
异常时 `exitCode=1`、`stdout` 保留日志、`stderr` 给出错误。它们是进程结果的兼容投影，不把 QuickJS 冒充为 PTY 进程。
返回的 `environment=linux` 同时说明源码/流文件的读取环境。失败源码保留在返回的 Linux 绝对路径（Rust 保留对应 Cargo 暂存目录），成功内联源码仍清理；
流文件路径另行返回，位于 Linux `/tmp`；失败和超限输出以 `streams_retained=true` 保留供分段读取，普通成功内联输出即时清理。保留文件在明确清理前可读取，不保证跨环境或跨系统清理存活。
成功返回保留旧 `data` 文本与独立流，省略重复的合并 `output`；失败的结构化细节也写入 `data`，经过脚本工具失败投影后仍可见。

`code_runner:webapp_smoke` 是可信本地 classic JavaScript/Canvas 的确定性运行模拟，
不是浏览器或安全隔离边界。它驱动最多 12000 帧、虚拟 RAF/定时器和显式计划的点击，
通过 `fillText`、`strokeText`、console 与文本赋值观察闭包行为，返回崩溃、帧数、
观察词的首次帧/计数、必需词缺失清单及完整日志路径。`watch` 只观察，`expect` 才作为通过条件。每段源码/帧与总运行均有时限。
模拟 DOM 提供 `documentElement`、`body` 等最小元素，`dataset`、`classList`、属性、父子节点、
事件冒泡与 `stopPropagation`；`clicks` 的每一项可以用非空 `selector`、有限 CSS `x`/`y` 或两者并用，
selector-only 直接按节点派发，x/y-only 在有限静态 CSS 布局上 hit-test，非法输入在启动终端前失败并给出 x/y 指引。
支持的布局是明确的静态子集（块流、flex row/column、relative/absolute/fixed、transform translate、z-index 等），
不是完整 CSS 引擎；未知选择器明确报错，复杂页面的命中仍需真实浏览器验证。module、外部脚本、未支持 DOM/Canvas API 明确拒绝。
有限 Canvas 模拟不验证像素、音频、真实计时、触摸或性能；通过后仍用真实共享浏览器、截图及必要现场交互验收。

## 模型配置检测

Chat Completions 传输失败按真实提交边界提示：请求体开始发送后且响应头未确认时，
服务端结果未知，不自动重发；已开始接收响应时明确说明响应中断。已完成工具的副作用
不会随后续 Provider 失败撤销。EOF、HTTP/2 reset 与长度终态分别解释，不能仅凭保存的
`max_tokens` 数值或历史 ANR 推断原因。诊断导出的失败索引导航到原事件，不改写审计事实。

### 绝对路径与多模态输入

`read_file` 的中英文 Agent schema 按当前请求固定的配置快照暴露
`direct_image`、`direct_audio`、`direct_video`。`ModelMediaInputCapabilities` 是配置与
本机协议编码能力的纯投影，不是第二份模型配置；系统提示、原生 Tool Call schema、后端识别
可用性和 Provider 工厂使用同一投影。仅根据模型名称或只有路径文本不能证明媒体已进入请求。
扩展使用同一文件工具，参数与格式边界见 [文件 API](../package-dev/files.md)。

- 开启某项原生能力时，Agent 优先使用对应直接参数；未开启时保留已有 OCR、显式后端识别或
  元数据入口。显式直接请求不得因读取失败而切换处理方式。
- `ToolRuntimeContext.mediaInputs` 携带本轮固定能力投影，并随脚本异步桥传播；文件执行层在
  读取直接媒体前再次校验，不能依赖 schema 隐藏参数。拒绝是有真实身份的失败工具结果，
  模型可以继续解释或显式选择其他读取方式。显式后端识别失败不自动回退到 OCR 或元数据。
- 图片、音频、视频与带文件名的文件链接由一个有序解析器提取，工具结果先保留完整调用信封，
  再在信封外追加完整媒体链接。并行结果暂存这些纯媒体后缀，真实工具全部闭合后才重放附件。
  普通文本不能获得该豁免。后续历史媒体标明来自工具/助手输出，以输入角色发送。
- 用户侧将正文和通用工具结果中完整的 `<link type="image" id="…">` 投影为可点击缩略图，
  复用 Markdown 图片全屏缩放与保存。只从 `ImagePoolManager` 读取 AI 使用的最终标准图，
  不把控件 XML 还原为截图，也不改变原始工具结果、复制内容或模型输入。未闭合标签等待流式补全；
  失效与解码失败明确显示，禁用对话弹窗时不打开预览。保存保留池中图片的实际格式与字节。
  图片池跨启动保留既有磁盘缓存；内存 LRU 由 `maxPoolSize` / `maxMemoryBytes` 限制，磁盘池
  由独立的 `maxDiskEntries` / `maxDiskBytes` 限制，当前内存活跃图优先保留。它不是永久对话附件库，
  显式移除、清理或容量淘汰后的旧 ID 不可恢复，界面不通过重新读取路径或联网替代。ID 不能成为磁盘路径。
- OpenAI-compatible Chat 使用 `image_url`、`input_audio`、`video_url`；后两种取决于端点实际
  支持。官方 OpenAI 音频输入仅使用 Chat Completions 的 WAV/MP3；不自动转码为不同语义的文件。
  当前 Responses 适配器不编码视频；compatible Responses 保留已有显式 `input_audio`，
  真实兼容性仍需供应商验收。官方 Responses 的音频不作为可用输入暴露。
- Anthropic 当前编码器支持图片，不支持音视频；Gemini 使用 `inline_data`，分别遵守三个
  模型开关。媒体先按原次序传递，不按音频/视频/图片分组重排。
- 当前 llama.cpp 会话只有文本编码，不暴露媒体参数并拒绝媒体输入；MNN 继续取配置开关与
  实际模型 `isVisual/isAudio` 的交集。MNN 视频仍是已有首帧/音轨预处理，不等同于完整视频时序理解。
- 当前新输入在能力关闭、协议未实现、媒体池失效或超限时，提交前明确失败。旧历史媒体由
  `ConversationInputProjection` 投影为明确的“未提供媒体、未读取其内容”说明，原记录不改，
  避免一条旧附件阻塞后续纯文本轮次。需要内容时必须显式重新读取/附加；工具产出的不可用
  媒体同样标明限制，原始工具输出仍进入审计。各文件环境直接读取统一限制为 20 MiB。

协议依据（2026-09-14 核对）：[OpenAI 图片输入](https://developers.openai.com/api/docs/guides/images-vision)、
[OpenAI 音频输入](https://developers.openai.com/api/docs/guides/audio-chat-completions)。这些公开协议资料不证明
用户配置的模型或中转站已通过理解能力测试；本轮现场状态见
[专项计划](../../TODO/unified_model_capability_and_resumable_execution/index.md#2026-09-14-绝对路径多模态读取修复)。

### 检测证据

模型与功能配置测试固定启动时的模型配置及参数。媒体请求使用内置带标记的图片、音频和
视频，回复必须匹配素材中的标记才能验证通过；请求成功但标记不匹配为 `unverified`，
请求失败为 `failed`。测试不会在提示词里泄露预期标记，不把“网络已通”解释为“理解能力已验证”。
工具返回中 `success` 表示没有硬失败，`verified` 表示所有探测通过；`passedTests`、
`unverifiedTests`、`failedTests` 分别计数。取消保持取消语义，测试结束释放服务和临时媒体。
聊天模型选择器订阅现有 DataStore 的一致快照，配置增删和修改无需重新打开选择器。

ToolCall 开关选择原生协议或既有 XML 协议，不是工具总开关。`ConversationInputProjection`
在显式 XML 模式把工具调用和结果编译为 assistant/user 文本，保留真实正文；Provider 仍拒绝
未经此编译的 disabled typed 原生节点。模型测试按所选模式实际请求一次 `echo(text=ping)`，
只执行这一无副作用的内置探针，然后回传随机验证码，要求模型正确续答；不再用伪造调用历史
验证连接。无调用、错误参数或错误续答是 `unverified`。只比较可见答案，思考及协议元数据不
参与验证码比对。关闭的媒体能力不请求测试，也不能由一次连接成功自动开启。

模型检测固定本次流式与思考设置，按实际设置验证工具往返；另外独立检测 system 中的随机
指令。只收到 HTTP 成功或普通问候不能证明端点保留应用指令，未遵循时标为 `unverified`，
不移动指令到 user、不自动切换 ToolCall。原生模式的包激活示例只使用原生函数格式。

`PackageDiscoveryCatalog` 从既有 PackageManager、MCP 与 Skill registry 生成权限过滤目录；
系统提示和原生 `use_package` 描述共用此投影。初始基础函数列表不是完整扩展目录，模型先按
目录选择包，成功激活后按返回定义调用 `package_proxy`。不自动激活所有包、不暴露角色禁止
的来源、不新建 registry。清单构造失败与取消必须传播，不能当成工具列表为空继续请求。

DeepSeek 已知别名在通用兼容入口按模型及显式所选协议编译推理控制与历史，包括
`deepseek-flash`、`deepseek-v4-flash/pro`、`deepseek-v4.1-flash` 及对应命名空间/日期后缀；供应商身份和端点不变，
不获得官方 OpenAI 的 background/resume 权限。按 DeepSeek Harness 规范，Chat 的 `reasoning_content` 与
Responses 的明文 `reasoning` item 均只在当前活跃用户回合的工具循环中回放，已完成的历史回合剥离 `<think>`
标记且不再重放旧推理内容，关闭思考时不写入空 `reasoning_content`；Anthropic 使用其原生字段并解析
`output_tokens_details.thinking_tokens`。
专用 DeepSeek 与通用 OpenAI-compatible Chat 路径执行同一活跃回合判定；XML 工具模式下由工具结果映射出的
`user` 行不构成新的用户回合，历史 assistant 不携带空的 `reasoning_content`。
`package_proxy.params` 在 XML 执行投影后重放回原生协议时仍为 JSON 对象，嵌套布尔、数字、
数组与字符串类型保持原义。其他工具的普通字符串参数不按内容猜测类型。

## 对话数据统计

消息变体批量读取在同一 DAO 事务中按去重排序后的精确时间戳集合分批，每批最多 998 个
时间戳加一个 chatId 参数；跨批保持时间戳/变体顺序与长文本分块读取，不扩大为时间区间。
重新生成回答的 `message_persisted` Hook 在变体与审计事务提交后派发，使用持久化基底与新变体的
不可变快照，保留基底时间戳、收藏和角色，不读取可能已被切换的当前页面消息。

工具轮次插入的结果、拒绝和失败 XML 从独立行开始并以换行结束。纯思考警告的实时流与
保存内容使用相同换行边界，避免工具记录被解析成模型正文。

- 对话栏的统计图标保留上下文进度圆环，打开统一模态底部面板。可切换“对话累计 / 最近请求”，展示提示词缓存、上下文、速度、延迟、用量和覆盖；最近请求展示实际 Provider 模型标识。复制摘要仅包含模型标识、统计数值及口径，不复制对话正文或凭据。
- 上下文百分比为 `TokenStatisticsDelegate.currentWindowSizeFlow / (maxWindowSizeInK × 1024)`，保留一位小数；进度条最多填满，文字保留超过 100% 的真实估算值，上限未知时显示未提供。
- `EnhancedAIService` 每个初始请求和工具后续请求独立使用单调时钟，从首个非空输出计到流收集结束。速度是该请求输出 token / 此区间秒数，排除请求准备、首包等待、后续工具执行及用量持久化，不使用整轮消息耗时。该指标描述客户端接收区间，不是服务端纯解码基准。
- 流式期间使用已有 token 回调并标为估算；完成后按 `ProviderUsageSnapshot` 校正输出量和来源。非流式、单输出块、零时长、无输出、无 usage、流修订回滚均不伪造有效速度。失败请求保留已报告用量与客户端总耗时，速度显示未提供；取消仍禁止失效 owner 发布。首次输出等待、请求总耗时从调用开始计算，包含准备、网络、代理和服务端等待；首次内容可能是思考或工具数据，不冒充纯文本 TTFT、网络 RTT 或纯服务端推理耗时。下一模型请求重新计量。UI 只在面板打开时订阅速度，避免高频分片重组整个聊天栏。
- `GenerationSpeedMonitor` 只允许当前请求发布，旧请求的迟到更新/清理无权覆盖新请求。统计委托按 chat 隔离内存样本；会话切换后使用对应样本，不持久化或从历史累计数推算速度。
- 累计用量继续使用已入账的 `ProviderUsageAggregate`，正在执行的回合稍后计入。总量为输入加输出，缓存是输入细分，推理是输出细分，均不重复相加。推理与缓存写入分别保存字段报告覆盖，最近请求及累计均区分明确 0 与未提供；Room 24→25 只追加默认 0 的覆盖字段，旧零值保持未知，不反推历史事实。消息、变体、聊天、模型累计、Parcel 与归档映射使用同一覆盖语义。
- OpenAI Chat/Responses 的一个 HTTP 请求可分段返回累计 usage，已报告的字段按最后观测覆盖，缺失/null 不清空其他字段，不把多份累计快照相加。每次请求与显式重置清空观测；无效新总数不沿用旧完整快照。真实输出报告后补发文本或工具 XML 只改变展示，不再追加本地 token 估算。失败终态携带的 usage 在传播异常前记录。只有缓存写入而没有读取字段时，不推断读取为 0 或命中率；有效写入仍单独入账。
- 未报告 usage 的流式 Chat 工具调用中，工具参数增量已按估算入账后，最终重建的工具 XML 快照不得再次累加输出 token；未收到参数增量而只有最终快照时仍计入一次。
- 可恢复 Responses 只消费 writer 确认后由 Rust 按原文累计的用量投影，重复事件不再回调。
  兼容 Responses 在校验身份后观察各帧 `response.usage`，包括进度和带顶层错误的失败帧；
  与持久路径分开，不把同一帧交给两个累计器。失败用量不会使请求转为成功。
- Anthropic 与插件的缓存写入也不推断缓存读取覆盖；Gemini、Anthropic 与插件的异常缓存细分不进入旧 Token 回调的命中数。Anthropic 兼容网关报告 `prompt_tokens` 总数时，异常缓存细分不能放大输入总数。
- Gemini 按单请求合并 `usageMetadata` 累计字段，先到缓存或 thoughts 不因输入/candidates 后到而丢失；输出为 candidates 加 thoughts，已报告输出后不追加本地文本估算。无效新输入不沿用旧完整投影，消费/重置/下一请求清空原始观测。
- 没有任何供应商用量或缓存指标时，相应字段显示未提供。完整供应商用量覆盖要求输入和输出均有报告；部分快照不将本地估算补成供应商值，最近请求仍显示已知输入/输出。缓存读取率按 token 加权：有效缓存读取 / 有效缓存指标请求的输入量；分母与缺少缓存指标的输入分别展示。异常缓存分桶不进入分子，输入总数保留在普通/未分类输入桶；历史分子超出分母时显示未提供。计数饱和相加，聚合按 hop 去重，新 hop 增量入账，替换才重新折叠。
- 初始及工具后续 hop 在 `finally` 中闭合供应商用量，失败/取消无报告时仍计入请求分母；请求数与供应商报告覆盖在同一 DataStore 事务落盘。普通发送的非成功回合单独保存累计统计，不触发 Completed 通知；历史删除/截断引起的取消不重新保存被修改的对话。消息详情和脚注统一按供应商字段投影，旧输入/输出仅标注本地估算，旧 `cachedInputTokens` 不证明供应商缓存。明确报告缓存 0 与缓存未报告分别显示。
- OpenAI/DeepSeek、Anthropic、Gemini、ToolPkg 各自按协议解释总量与分桶，拒绝负数、非整数、错类型和越界计数作为有效缓存证据。DeepSeek Chat 的命中与未命中之和必须匹配总输入；两者完整时可恢复缺失总输入。Anthropic 原生输入不含缓存读写，缓存创建只求和协议定义的 5m/1h 桶。Gemini 输出包含候选与思考，尾块更新总输入时重算未缓存桶。
- 只读统计不使用禁用菜单项。底部面板复用统一滚动、模态隔离、拖动、关闭和 Back；数字不截断，大字体或窄窗口的标签和值上下排列；入口提供上下文百分比无障碍描述。

面板请求计数沿用已关闭并入账的 Provider hop，不等于 HTTP attempt 总数，也不证明未返回用量的
失败请求没有产生费用。响应尚未确认、取消、断流与副作用身份仍以对话审计及执行账本为准；
不能从本面板反推出远端未执行，或据此授权重新发送。

## 供应商与协议

- `ApiProviderType` / `apiProviderTypeId` 标识供应商，序列化 `ApiProtocol` 标识传输协议；两者独立，历史枚举仍用于持久化、审计和执行恢复。
- 供应商选择依次分为“中国大陆 / 国际 / 本地与自定义 / ToolPkg”，不重复设置精选供应商。协议目录由 `ApiProviderConfigs` 声明，不支持的供应商与协议组合明确拒绝。
- 多协议供应商由用户显式选定协议，切换供应商只采用该供应商声明的默认协议。地址末尾 `#` 仅控制 endpoint 补全，不触发协议识别；运行失败不自动切换协议。
- Responses 使用 `OpenAIResponsesProvider`，Anthropic Messages 使用 `ClaudeProvider`。Anthropic、Google、xAI 的 OpenAI-compatible Chat 使用通用 `OpenAIProvider`；模型列表的认证、地址和解析仍同时依赖供应商身份与协议。

## 请求、终态与重放

- 聊天提交由生产 `ChatTurnAdmissionCoordinator` 原子受理，HTTP/WebChat 只消费本次 receipt 的
  流、回合标识、最终消息快照和终态；最终消息在释放槽位前由消息 owner 发布，不回查聊天最新消息。
  Web 前端成功与错误回写均绑定发起时的会话、令牌与窗口代际，旧请求不能覆盖新会话或清除新令牌。
  WebChat 在派发消息 POST 前取消时保留待发内容。派发后只有本次请求的明确拒绝可标为未发送。
  首帧前断连、取消、坏帧或通用错误都可能发生在服务端受理之后，未确认的队列项不得重投。
  已确认受理时只清理本次提交的内容，后续生成异常单独提示。刷新只核对历史，不推断本次受理结果。
  切换聊天后仍按原会话结算，离开的历史窗口不再接收增量或终态气泡。
  返回最新时作废旧定位和双向分页。上传与手动重试按单次请求结算，移除后跳过排队项并取消在途请求，
  不采用迟到的回包。建聊迁移须包含未完成的上传，所有上传收尾后才能解除上传忙碌状态。
- 外部异步任务先耐久受理再执行，结果/回调写盘失败时由原任务 owner 保留待提交状态、阻断新受理并
  在存储恢复后继续保存原结果；不重新执行回合来补结果。outbox 受条目与字节预算约束，既有待投递
  承诺不被历史淘汰。已接受附件交接到持久目录，不能继续仅靠上传缓存 TTL 保证历史可读。
工具执行领取的 CAS 与身份读取处于同一 Room 事务，调用方在有界领取区先持有实际
账本身份再传播取消。异常收尾对原账本及审计分别执行最长 10 秒的 NonCancellable
挂起写入；一个 owner 失败不能阻止另一个尝试，清理错误以 suppressed 保留，原异常
继续传播。超时不证明外部副作用未发生，不复位 PENDING 或重新执行 RUNNING/FAILED。
工具主动抛出的 CancellationException 必须进入统一取消收尾，不能包装为正常结束结果。
上述期限约束可协作取消的挂起操作，不能强制中断任意底层不可取消 IO；事务提交后
进程终止或未确认返回仍按未知/已领取处理，禁止重新提交副作用。

- `length` / `max_tokens` / `max_output_tokens` 是已知生成额度耗尽，不属于连接超时。
  UI 明确说明思考也占用输出额度，并给出模型额度、上下文和思考强度的调整方向；截断的工具
  参数不能执行或伪造闭合，安全部分仍由原 replay owner 保存。Chat 在传播终态前先记录同块真实 usage。
- 当前 DeepSeek Flash/Pro 思考模型在未显式配置输出额度时采用 `393216` 上限，Chat、Responses
  与 Anthropic Messages 使用各自字段；显式参数、未知模型及旧 `deepseek-chat/reasoner` 别名不被
  擅自覆盖。依据 [DeepSeek Chat API](https://api-docs.deepseek.com/api/create-chat-completion/)
  （2026-09-25 核对）的 384K 上限；网关能力与输入加输出的上下文容量仍由服务端验证，不自动换路或重发。
  提高上限允许更长的生成，也可能增加耗时与费用；它不是保证完成的无限额度。
- Chat 的 `reasoning_content` 保留独立空格、换行和制表分片，仅空字符串使用兼容 `reasoning`
  字段；完整思考快照继续严格比较，不能因丢弃空白而误报分叉。

- SSE 读取器按 CR、LF、CRLF 分行，仅跳过流起始的一个 BOM。大小写严格匹配 `data`，
  冒号后至多移除一个空格；无冒号的 data 也计为空行值。事件内各值用 LF 拼接，
  注释和其他字段直接跳过，内存不随心跳次数或无关行长度增长。
  保留 HTTP 断流前已消费的尾行，包括未带换行符的尾部；只交付实际字符，
  由 Provider 校验 JSON 与语义终态。真实完成事件可以结束等待，残缺 JSON 或只有正文不能
  冒充完成，原始传输异常继续传播。兼容 Responses 中断保留已观察到的 response ID，
  错误提示区分响应尚未确认与响应已开始；这不新增 GET 续接或自动 POST 权限。
- Responses attempt 审计附带有界的 `lastEventType`、`lastSequenceNumber` 和
  `completedEventReceived`，只表示本地解析事实；sequence 不作为兼容端点的恢复游标。
  没有异常的传输阶段使用 `LLM_TRANSPORT_IN_PROGRESS`，真实失败仍按响应头/正文阶段分类。
  “对话详情”不能证明未返回的远端结果，服务端完成状态仍需该服务提供证据。

- 普通 GPT/OpenAI Responses 使用连接池及 HTTP/2、HTTP/1.1 协商，连续请求复用已建立连接；
  读取静默超时按思考强度自适应（低/中档及关闭为 180 秒，高档为 240 秒，极高/最高档为 360 秒），
  流式期间每次读取重新计时，不是整轮总时限。显式 HTTP 429 重试解析 `Retry-After` 头（秒数或日期，收敛至 1–30 秒）。
  DeepSeek Chat/Responses 保留已验证的独立 HTTP/1.1 连接合同。两者均关闭 OkHttp 自动重发。
  提交前 TLS 握手关闭最多重试一次；证书与主机身份错误不重试，不关闭证书校验。
  失败诊断保留握手阶段、实际代理类型和地址族，不能因 `connectFailed` 改成未知提交。
  已发送请求仍按既有 at-most-once 边界处理，不通过重发掩盖未知结果。
  `Socket closed` 文本不代表用户取消；取消以取消异常传播，真实传输错误交给消息 owner 收尾。

- Gemini 原生协议由 `GeminiReasoningCompiler` 编译思考参数：2.5 Flash/Flash-Lite 关闭时
  显式发送 `thinkingBudget=0`，开启五档为 `1024/4096/8192/16384/24576`；
  2.5 Pro 最后一档为 `32768` 且不能关闭。已识别 Gemini 3 使用 `thinkingLevel`：
  通常为 `low/medium/high/high/high`，3 Pro 原版为 `low/low/high/high/high`，
  3.1 Flash-Lite Image 为 `minimal/minimal/high/high/high`；不能把 minimal 当成真正关闭。
  `includeThoughts` 只控制服务端摘要，不能代替推理开关。自定义 budget/level 不能同时出现，
  已知不支持关闭或参数与关闭冲突时在提交前拒绝；未知模型不猜测注入原生思考字段。
- Anthropic 自适应思考模型发送 `thinking.type=adaptive, display=summarized` 和
  `output_config.effort`；Opus 4.7+、Sonnet 5、Fable/Mythos 5 使用五档
  `low/medium/high/xhigh/max`，Opus/Sonnet 4.6 的最高两档为 `max`。
  手动思考模型按五档生成 `1024/4096/8192/16384/32768` budget，并限于本次
  `max_tokens - 1`；显式 budget 必须至少 1024 且小于输出限制。
  禁用的参数不参与预算解析，自定义 `output_config` 对象及显式 effort 保留。
  Fable/Mythos 5 与 Mythos Preview 不允许关闭；其余自适应模型关闭时显式发送 disabled。
  Opus 5 关闭时不能使用自定义 xhigh/max；不适用的采样参数在请求编译时移除。
- Qwen Chat 的思考开关在开启/关闭时均写入 `enable_thinking`，显式自定义参数仍优先。
  NVIDIA GPT-OSS 五档只使用合法的 `low/medium/high/high/high`；
  OpenRouter 未指定自定义控制时，开启显式发送 `reasoning.enabled=true`。
  Qwen/SiliconFlow、NVIDIA 和 OpenRouter 的档位偏好读取失败直接传播，不静默采用供应商默认。
- Gemini 请求保留自定义中转路径、版本与查询参数，使用 `x-goog-api-key` 头认证；
  流式明确请求 `alt=sse`。Gemini 与 Anthropic 都复用 `ServerSentEventReader`，按完整事件
  解析多行 data、无空格 data 和 BOM。Gemini 使用实际 `finishReason=STOP` 完结，
  STOP 同块内容和 usage 先处理，纯 usage 事件也入账；不等待中转关闭连接。
  缺少终态、MAX_TOKENS、安全阻断和坏事件不作为成功。
- Anthropic 流式同时要求 `message_stop` 与成功生成原因，非流式也检查 `stop_reason`；
  `end_turn/tool_use/stop_sequence/refusal` 为可交付终态，`max_tokens/pause_turn`、
  上下文耗尽及未知原因保持可见失败，不自动重发或伪造后续轮次。
- MNN/llama.cpp 初始化、模板或推理失败抛出失败，取消保留取消语义；只有成功生成后才发布
  缓冲工具。非流式正文在生成成功后一次交付；MNN 同步生成运行于 IO dispatcher，
  输出限制按已启用参数的 `apiName=max_tokens` 读取。JNI 原生执行与设备体验仍需现场验收。
- “思考模式”与现有 `thinking_quality_level: 1..5` 是唯一用户 reasoning 接口；聊天输入抽屉按当前模型真实能力
  自适应渲染实际支持档位（DeepSeek 3 档、GPT-5.4/5.5 4 档、GPT-5.6/6.x 5 档，非推理模型隐藏强度调节，GPT-6 系列锁定开启）。
  普通 OpenAI Chat Completions / Responses profile 的五档显式映射为 `low / low / medium / high / high`；
  支持关闭思考的模型编译为 `none`。`gpt-5.6*` 与已核实的 GPT-6 系列（`gpt-6`、`gpt-6-astra`、`gpt-6-sol`、
  `gpt-6.1-sol`、`gpt-6.1-terra`、`gpt-6.2-astra`、`gpt-6.2-sol`、`gpt-6.3-astra`、`gpt-6.3-sol` 及日期快照）
  使用 Codex 五档 `low / medium / high / xhigh / max`。Pro、Fast、Ultra、传输和执行持久性不是第六档，
  也不能改写用户选择的五档。
- GPT-6 系列不支持 `none`；关闭思考时在本地提示开启思考，不发送非法请求，不静默改为 low。
  官方端点及 `gpt-6-astra / gpt-6.1-sol` 的原生工具调用要求 Responses，Chat 下在提交前提示修改协议。
  GPT-6 系列请求移除不支持的 `temperature/top_p/top_logprobs/logprobs` 与 output logprobs include；Chat 的旧 `max_tokens`
  规范为 `max_completion_tokens`。官方端点使用 `prompt_cache_options.ttl=30m` 与显式前缀断点，不携带旧
  retention；兼容端点不自动增加 `prompt_cache_options` 或 `prompt_cache_breakpoint`。识别只覆盖对应精确名称与日期快照，不推断未知别名。
- 精确 `gpt-5.4/gpt-5.5` 及日期快照使用 `low/medium/high/xhigh/xhigh`；
  已知 GPT-4、GPT-4.1、GPT-4o 和 GPT-3.5 不自动附加 reasoning 参数。
- DeepSeek Chat、Responses、Anthropic 共享 `low/high/max/max/max` 五档映射。
  Chat 显式设置 `thinking.type` 与 `reasoning_effort`，Responses 使用 `reasoning.effort`
  （关闭为 `none`），Anthropic 显式设置 `thinking.type` 与 `output_config.effort`。
  DeepSeek 不沿用 Anthropic 的 token budget；偏好读取失败必须传播，不能静默使用供应商默认。
- DeepSeek Responses 历史保留真实 `<think>` 内容，在 wire 层转换为相邻 assistant 前的
  明文 `reasoning.content` item；普通正文、工具 ID、工具结果顺序和媒体保持原有闭合合同。
  OpenAI encrypted reasoning 与 DeepSeek 明文 reasoning 按供应商隔离，不跨协议伪造元数据。
  非流式 DeepSeek 的 reasoning content 同样进入可见思考区。
- `ModelCapabilityResolver`（Chat 与 Responses 统一委托共享 Rust 核心）与 `ModelRequestCompiler` 是模型能力和 wire 参数的语义所有者。
  `gpt-5.6*` 与 GPT-6 系列进入对应 Codex reasoning profile；其他模型按上述映射和声明能力
  使用思考模式，不能发送未声明档位。官方能力同时
  要求 provider 类型为官方 OpenAI，并且补全后的请求地址精确属于
  `https://api.openai.com/v1/responses`；仅保存为 `OPENAI_RESPONSES` 不能把 Pipio、Pixel、
  Sekiro 或其他自定义地址提升为官方合同。`gpt-5.6* / GPT-6 + Responses` 在官方和兼容 endpoint
  上都请求 `summary=auto`、默认启用 `include: ["reasoning.encrypted_content"]`（支持模型配置中显式关闭）、
  会话亲和 `prompt_cache_key` 以及支持可空可选参数的 Strict Tool Schema（工具执行时忽略 `null` 可选参数）；
  兼容 Responses 仍严格禁止自动获得 `background`、`store`、sequence resume、`prompt_cache_options`/`prompt_cache_breakpoint`
  或 `tool_search`。带外 Codex 遥测事件（不带 `sequence_number` 的 `codex.*` / `responsesapi.*`）被安全忽略而不破坏序列连续性。
  动态会话计划（`<conversation_plan_state>`）在 finalize 去重/合并后的最终当前用户轮尾部注入一次，
  与用量估算共用同一投影；不写入首条系统提示词，也不在群组编排、子任务或无当前用户输入时改动旧历史，
  避免更新计划击穿前缀缓存或重复复制当前消息。
  usage 合并剥离供应商扩展大对象（如 `attribution` / `sub2api_cache_creation_simulation`），并支持
  `cache_write_tokens_details` 与 `thinking_tokens` 统计。摘要增量、
  part 完成、output item 完成和终态快照由一个单调 projection 去重；内容分叉必须报协议
  错误，不能拼接损坏文本。普通 OpenAI Chat 请求使用 `reasoning_effort`，Responses 请求
  使用 `reasoning.effort`。
- 官方 GPT-5.6 / Astra Responses 使用 `background=true`、`store=false`。`ProviderRequestContext`
  在模型请求前固定 chat、message timestamp、variant 与 hop；`ProviderExecutionRepository`
  持久化 response ID、事件和单调 sequence cursor。未应用事件使用 `-1` 哨兵，官方
  Responses 首事件固定从 `sequence_number=1` 开始，后续事件必须严格连续。已知 response ID
  后的传输中断只能用 `starting_after` 续接同一 response，不能创建新 response 或撤回已确认
  UI 内容。
- `response.created` 前只有明确的 HTTP 429 拒绝允许重新提交；408、409、5xx 和传输异常进入
  `SUBMISSION_UNKNOWN`。已知 response ID 后瞬时 HTTP/传输错误只重试同一 GET，404/410
  标记远端状态已 `EXPIRED`。没有声明官方 sequence resume 的兼容 Responses 仍使用同一
  at-most-once 提交边界：未知提交状态不执行普通流式整轮回滚或重新 POST，已经确认的部分内容
  保持原样，当前回合以可见错误结束。
- Responses 请求使用独立的 OkHttp client 并固定为 HTTP/1.1；该 client 不保留空闲连接，且关闭
  OkHttp 的连接失败重试，因此每个串行工具 hop 在上一个流释放后新建连接，一次 Provider 语义
  提交也只对应一个 POST。DeepSeek Chat 同样使用独立 HTTP/1.1 短连接；其他 Chat、Anthropic
  和 AI 请求保留 `HTTP_2 + HTTP_1_1` 与 10 条空闲连接，但同样禁用透明连接失败重试。
  该传输选择不改变序列化 `ApiProtocol`、
  endpoint、provider、model、key 或 at-most-once 提交状态机；未知提交状态仍不重新 POST。
- Responses 每个 POST/续接 GET 使用完整随机 attempt 编号，默认发送 `X-Client-Request-Id`
  及兼容网关读取的 `X-Request-ID`；自定义头大小写不敏感且不覆盖。编号只供关联，不能
  当作幂等键、重发许可或远端恢复能力。标准头依据
  [OpenAI 请求关联说明](https://developers.openai.com/api/reference/overview)（2026-09-14 核对）。
  实际中转可重写任一头，关联须按其实际日志合同核对。
- 请求日志不得调用一次性或双工 RequestBody 的 writeTo。此时结构和摘要标记为不可用，
  字节数只取声明值，无法取得时为 -1。诊断写入失败不得回显内容，取消按原异常传播。
- 可恢复 Responses 对同一份可重复写入的 POST 请求体一次读取生成两种摘要，账本使用完整
  SHA-256，日志仅使用前 8 字节的 16 位十六进制。无法取得完整指纹时在创建执行与发送前
  失败。允许的提交前重试复用原摘要，续接 GET 保留独立追踪。
- 请求日志的角色计数只使用 system、developer、user、assistant、tool、function、model
  和 other。自定义角色和非字符串统一计入 other，缺失、空白和 null 忽略。不得将原值用作
  日志标签。该归类不影响请求体、摘要指纹或实际角色编译。
- 既有 `LlmRequestTraceState` 记录成功取得连接时的代理类型及地址族、OkHttp `canceled`
  回调、请求体发送/响应头到达的单调时钟耗时；审计只增加这些有界元数据及实际关联头的
  哈希，不导出原始网络地址或自定义头。`DIRECT` 不代表系统 VPN 未启用，底层取消也不
  等同于用户停止。成功取得连接清除先前建连失败标记，避免后续提交/响应中断被错分为
  `CONNECT_FAILED`；历史建连失败仍留在原传输日志。
- `OpenAIResponsesExecutionPersistence` 是可恢复 Responses 协调器的持久化依赖边界；生产
  唯一实现直接委托 `ProviderExecutionRepository`，不持有第二份执行状态。本地 JVM 故障注入
  从公开 `sendMessage` 流进入同一生产协调器，通过 loopback HTTP 返回首个
  `response.created` 前的 502，并精确验证只发送一个 POST、repository 收到
  `SUBMISSION_UNKNOWN / HTTP_502_SUBMISSION_UNKNOWN`，且异常到达流收集者。
- 冷 Provider 流转为共享流时，`SharedStream` 是唯一的上游终止传播所有者：正常完成无原因
  关闭，上游失败携带原异常关闭，当前和晚到收集器都从共享流接收失败。完成转发的 owner
  协程不得再次把同一 Provider 异常抛入 `GlobalExceptionHandler`，否则一次可见发送失败会被
  重复升级为 `APP_FATAL`。首包前的请求编译、持久化、HTTP 或协议错误必须继续传播到
  `EnhancedAIService` 和消息层；禁止把失败按零内容正常完成关闭。
- 普通发送由主 `sendJob` 唯一持有消息失败状态。`streamCollectionJob` 在结构化子作用域中
  收集正文，并通过 `CompletableDeferred` 把原始终止原因交给主任务；非取消失败交付后该
  收集 Job 必须正常结束，`CancellationException` 继续保持取消语义。自动朗读、Waifu 分段、
  修订事件、首包探测和可修订文本渲染属于次级观察器：它们记录并结束自己的非取消失败，但
  不得第二次升级同一个 Provider 终止原因。主任务收到原异常后进入现有
  `InputProcessingState.Error`、错误提示和运行态清理链。
- `InputProcessingState.Error` 与错误弹窗是同一次失败的两个投影：前者驱动发送状态，后者由
  `ChatServiceCore` 持有的唯一 `UiStateDelegate.errorMessage` 驱动。消息处理委托的
  `showErrorMessage` 回调必须把安全用户消息写入该共享 delegate；`ChatViewModel` 取得同一
  实例，`AIChatScreen` 再从中显示 `ErrorDialog`。只记录日志会让 Provider 失败正确结束加载，
  却在主界面表现为无提示静默结束。提交状态未知异常的外层安全文本必须包含底层 HTTP 或传输
  摘要，使 502 和上游错误能直接显示，而不是只显示本地 execution ID。
- 模型服务实例按请求持有 `ServiceLease`。单功能刷新和全量配置刷新只清除新请求可见的缓存
  并将旧实例标记为 retired；活跃租约归零前不得调用 `cancelStreaming` 或 `release`，新请求
  必须创建并使用刷新后的实例。最后一个租约归还后，retired 实例只释放一次。
- 助手取消请求以 chat 和 turn ID 为身份记录。只有明确的用户停止和破坏性历史修改可以静默
  进入 `Idle`；配置刷新、生命周期失效、应用退出和来源未知的 `CancellationException` 必须
  投影为可见 `Error`。已取消的发送 Job 只允许在受限 `NonCancellable` 区域提交终态和错误
  提示及 replay-safe 部分消息，不得重新执行请求、工具或其他业务逻辑。用户停止由外层取消
  owner 保存同一安全投影；破坏性历史修改不保留部分回答。
- 工具执行和工具结果 follow-up 属于同一消息主失败链。长期工具 scope 使用
  `SupervisorJob` 隔离不同任务；当前 `Deferred.await()` 仍把原始失败交回调用者。一次
  follow-up 失败不得取消长期父 scope、并行污染其他独立回合或使后续发送继承旧异常；
  `launch + join()` 不得作为失败传播合同。`processStreamCompletion` 不得把异常改写为
  `Idle`，当前响应轮零输出不得投影为 `Completed`。
- 共享流在同一临界区登记 replay、订阅快照与终态，由单个发布者按队列交付；恢复观察者时
  不持有状态锁。观察者退出、同步重入或迟到订阅不能打断生产者、打乱正文或越过关闭信号；
  生产者自身取消仍阻止后续发布。
- Responses 历史中的 assistant 页图/附件在 wire 适配时按原顺序分拆：文本保留 assistant
  角色，图片使用注明来自 assistant 历史的 user 视觉上下文，不能携带为 assistant `input_image`。
  保留图片 URL/文件 ID/精度参数；不改写本地气泡、不丢弃附件，不放宽工具事务闭合校验。
- SSE 的完整 `data` 行在后续分块读取异常时先交付，随后仍传播原始 IO 异常；缓冲尾部 JSON
  也被截断时保留传输原因。只有真实 `response.completed` 可以判为完成，缺终态仍保留未知
  结果语义。明确 `failed/incomplete/cancelled/error` 及本地协议处理错误不得统一包装成提交未知。
- 持久 Responses 从字节流严格解码 UTF-8。非法编码、过长编码、代理码点和正常 EOF 前的
  不完整码点均按协议错误处理。错误前已闭合的帧按原顺序提交，损坏帧和它的前缀不得交付，
  不以替换字符修补数据。合法编码的 U+FFFD 是原文。此规则同时适用于 POST 和同一响应的 GET。
  若传输异常发生在码点中间，保留原始 IO 异常，不交付该帧的文本前缀。码点边界的
  断流仍按原缓冲尾行合同执行。传输异常与正常 EOF 时发现编码损坏分开处理。
- 流退出前补写原始正文的最后一个审计 delta/revision，再生成工具闭合投影；审计故障保留
  `RECORDING_INTERRUPTED` 和日志，不能替换 Provider 的真实失败或阻止独立的聊天正文保存。
  对话标题在截长前剥离思考及私有 `<meta>`；attempt 分别记录思考/可见字符与已知 response ID。
- `MessageProcessingDelegate.completeAssistantResponse` 是普通发送进入成功终态前的最终
  内容 owner。它必须从共享流重放和消息状态重建最终正文，记录 chunk 数、可见字符数、
  provider、model、provider request context 和最后输入状态；空白正文以
  `AI_STREAM_EMPTY_TERMINATION` 进入可见 `Error`。普通非取消异常必须同时写入
  `finalInputStateAfterSend`，保证服务随后重放 `Idle` 时，cleanup 后仍由消息 owner 恢复
  Error；缺失任何终态的回合以 `AI_TURN_TERMINAL_MISSING` 失败。写入 `COMPLETED` 前还必须由
  `AssistantReplayHistoryProjector` 证明所有工具事务闭合，不能把 call-only 正文标记为成功。
- 普通持久发送在服务端结束后冻结正文、计量与完成时间。只有本轮最终消息写入正常返回，才将
  无流快照交给原回执、记录投影完成与 `TURN_COMPLETED`、执行最终朗读并允许发布完成状态。
  统计先于释放，完成计数在匹配回合释放后递增。异步摘要保留独立的界面状态。
- 最终写入抛错时，当前聊天的内存窗口或存储行可能已经变化。消息 owner 用 `Error` 结束，
  审计区分服务端正常结束与本地 `ASSISTANT_PROJECTION_UNCONFIRMED`，不发布成功、不重发请求、
  不把最终正文当作失败前缀再次写入。停止与写入在同一回合槽内裁决，存储在槽锁之外执行。
  一旦认领最终写入，停止路径不再补写该流。写入返回后在槽锁内认领原回执的快照，锁外通知观察者。
  停止先接管时不认领，后接管时保留已认领快照，回调及挂起恢复后复核发布权再继续展示。
  取消继续传播，审计、朗读和滚动异常各自记录，
  均不触发第二次保存。分段、非持久发送和单条重生成仍按各自路径处理。
- 工具执行、截断判定、历史重放和压缩校验以 `ChatMarkupRegex.toolProtocolView` 定位调用。
  顶层 `think / thinking / search` 中引用的调用、结果和残缺标签不参与工具事务，也不消耗截断恢复预算。
  纯思考续答仍受原有预算约束。扫描保留原文 UTF-16 下标，截断候选只认自身起始标签中的 `name`。
  DeepSeek 原生请求与结构化工具桥使用相同边界。只提取闭合的顶层推理，工具参数和结果中的
  同名标签按数据处理。扫描副本不写入展示、哈希、审计或请求。
- `AssistantReplayHistoryProjector` 是 durable assistant replay surface 的唯一纯状态机。它按
  原顺序识别稳定或旧版随机后缀 `tool_* / tool_result_*`、独立 `name`、协议工具名
  `provider_tool_name`、可选 `provider_call_id` 和流式终态标记 `provider_result_terminal`。
  `name` 保留代理目标等 UI 展示名。实时结果和后续请求从调用确定协议名。带 `DEEPSEEK` 来源的
  直接包调用（如 `code_runner:run_python`）按请求封装使用 `package_proxy`。旧版同消息直接调用
  只有在唯一调用 ID、原始目标、显示名与旧协议名一致时，才可在重放副本改写旧协议名。
  带 DeepSeek 来源的历史及 DeepSeek 请求中，若结果缺少协议名，仅可凭同批次唯一调用 ID 与
  调用目标名确认代理映射。映射随结果消费，不能跨批次复用。显式冲突、多余结果、错误 ID 和
  缺失结果沿用严格校验。
- 同一工具 Flow 的中间结果标记为非终态并只留在实时流与审计中，只有正常结束后的终态结果可以闭合
  调用。新生成的真实工具结果标签由 `provider_call_id`（缺失时由工具名/状态/正文）确定性派生，
  实时发布与随后模型 follow-up 共用同一调用身份、重放属性和确定性标签；旧版随机标签仍可解析。
  旧 `package_proxy / proxy` 的同消息结果只有在调用参数能证明原始协议工具名时，才会补写
  `provider_tool_name`；跨消息结果不能原地规范化展示别名，因此不会作为安全闭合证据。并行工具的
  中间 live result 仍按执行顺序到达；最终结果由 `ToolResultPublication` 按批次位置发布已完成前缀，
  即时拒绝、账本复用和实际执行共用同一顺序。两个相同参数调用保留各自位置，不使用对象相等性
  合并结果。投影仍须兼容旧版错序历史，把终态结果匹配到整组 pending calls 并在 durable 副本
  规范为原调用顺序；结果缺失或无 owner 结果直接失败。工具结果后独立输出的纯图片链接属于附件，
  并行或流式结果尚未闭合时由同一投影暂存位置，全部真实终态到齐后移到事务末尾；普通文字
  不获得此豁免。已经有序且附件位于事务外的完整事务逐字保留。未闭合、
  截断、孤立结果、无法唯一匹配或身份冲突从所属事务起移除整个后缀，不生成工具结果。正常完成
  owner 必须保存闭合检查返回的规范化正文，不能校验后写回原始错序正文。实时
  `contentStream` 保留非终态分段，终态按调用位置发布；conversation audit 保留原始完成顺序，
  执行账本在流发布前落定，不因发布失败重新执行副作用；
  每秒消息快照、普通失败收尾、手动停止和非预期取消只把 replay-safe projection 写入
  `messages / message_variants`。
- 活动 assistant 在首个有意义快照前只由 `ChatRuntime.activeStreamingTurn` 持有，不提前写入
  `messages`。投影 eligibility 固定为 `NONE / LOCAL_ONLY_REASONING / REPLAYABLE`：空白、仅状态、
  仅 Provider metadata 和没有安全前缀的未闭合工具事务不形成 durable assistant；仅思考内容可以
  作为本地中断事实保留，但永不进入 Provider replay。发送前修复会对没有 variant 的旧 `NONE`
  assistant 写审计 tombstone 后移除，复杂 variant 仍在请求编译边界重新验证。
- OpenAI-compatible Chat、Anthropic Messages 和 Gemini 的每个流式请求都绑定一个单调 Provider
  session generation。Call、Response、取消状态和清理操作同时校验 session 与句柄 identity；旧流的
  late bind/finally 不能清除或取消新流。OpenAI-compatible Chat 仅对尚未读取响应体的明确 HTTP
  429/5xx 拒绝按既有重试策略重新提交，每次 attempt 重新取 Key 并遵循 `Retry-After`/退避；
  传输失败、未知提交、408/409、其他 4xx 以及响应体已开始读取后不重试。Anthropic Messages、
  Gemini 与 Responses 保持各自显式可重试分类和提交边界；官方 Responses 已知 response ID 后仍只续接同一
  response，未知提交不创建第二个 POST。
- 下一次发送在读取自动 compaction snapshot 和添加新用户轮次之前检查旧历史；通用自动压缩
  入口先等待当前活动回合完成安全终态持久化，再执行同一检查，不能把仍在运行的工具事务当成
  中断残留。恢复读取采用严格失败语义，数据库读取失败时不得以空历史继续请求。截断或未闭合
  事务必须先检查是否在后续持久 AI 消息中按 FIFO 顺序、协议工具名和 call ID 合法闭合；普通
  user/summary 正文中的工具样式 XML 不会被请求编译器解释为工具结果，不能作为闭合证据。若直到
  replay boundary 仍未闭合，它已经是 Provider 无法重放的历史，必须修复，不得再以
  `completedAt != 0` 或缺少同 timestamp 失败审计为由保留。完成时间与终态审计只属于诊断事实，
  不是修复资格。跨消息保留还要求调用消息自身已经满足 Provider FIFO、没有流式中间结果，也没有
  待应用的结果重排或协议名规范化；`call A, call B, result B` 后接 `result A` 不能被误认成合法
  闭合。真正损坏的当前 variant 通过
  `ConversationAuditRepository.reviseMessage` 原子写入修复 revision、投影、审计事件和 seal；
  已由后续消息合法闭合的跨消息事务不改写。`ConversationCompactionContract` 随后只对修复后的
  同一 runtime history 建立 snapshot，并继续执行 digest、route、工具闭合和相邻 summary 门禁。
  通用自动压缩与“插入总结”的切片压缩入口都必须先等待活动回合并执行这项修复；单条消息重新
  生成在保存新 variant 前还必须通过 `regeneration_completion` 闭合断言。
- `ConversationService` 把同一批并行调用产生的连续 `TOOL_RESULT` 合并成一个 Provider turn，
  与首次工具 follow-up 的聚合形状一致；`TOOL_CALL` 继续保持独立，不能丢失调用级元数据。
- 纯思考或工具调用截断时的宿主警告属于普通反馈，只有真实执行结果才使用 `TOOL_RESULT`。
  截断调用组全部作废后，宿主追加带该调用组 SHA-256 的 `kiyori_invalidated_tool_round` meta；
  唯一 replay projector 仅移除字节匹配且没有任何工具结果的整组调用，保留后续回答和有效事务。
  普通警告、哈希不符或已经部分执行的组不能获得此豁免。实时正文与审计保留作废调用及标记，
  最终持久化正文使用同一个安全投影，不生成虚假的工具结果。
- 手动及自动总结的历史清理、工具裁剪和摘要拼装在后台 dispatcher 执行。总结 Provider 请求
  携带独立本地执行身份并关联原聊天；非取消失败记录 `COMPACTION_FAILED`，保留原异常与原历史，
  发送触发的异步总结也必须展示失败。传输提交未知仍遵守单次提交合同，不自动重发或换模型。
- 多工具 follow-up 的 `64000` 字符总预算先为每个真实调用预留完整 `tool_result` XML 信封，再把
  剩余 payload 空间按结果数分配；不得在达到总长度时停止追加后续结果，也不得对最终 XML 直接
  按字符截断。每个结果的 `provider_tool_name` / `provider_call_id` / `provider_result_terminal`
  与实时发布保持同一调用身份，不从展示名或结果下标推断。结构信封本身无法装入上限时必须在本地
  显式失败，不能让 Provider 收到部分结果组。
- OpenAI 请求体编译、工具历史校验或本地请求创建在 `call.execute()` 之前失败时，异常必须原样
  交回消息失败链，不进入网络重试，也不能包装成“连接超时”；HTTP 提交开始后的传输失败继续由
  既有重试与 at-most-once 合同处理。
- Provider 原生工具标签中的 `name`、`provider_name`、`provider_call_id` 和
  `provider_response_id` 是四个独立属性。工具解析只读取独立 `name` 属性，不能把
  `provider_name` 的值当作工具名。
- `response.completed` 的完整 `response.output` 是终态一致性快照。工具项必须保留原始
  `response.output` 位置，并通过稳定 `call_id` 与流事件绑定；过滤后的工具数组位置和随机
  XML 标签只属于本地投影，不能成为工具身份。`ResponsesToolCallAccumulator` 在当前响应内
  按 `output_index` 收集结构化调用，`item.id` 与 `call_id` 分别校验，不能互相冒充。参数 delta
  逐片追加，`output_item`、`function_call_arguments.done` 和完成事件是快照，不按前缀猜测 delta。
  完成快照可以补齐已收到的前缀或保持 JSON 语义等价；身份、名称、参数分叉或已观察调用被
  完成快照遗漏均显式失败。缺少中间事件可以由完整终态补齐，不能伪造空参数。
- Responses 原生工具整组在 `response.completed` 校验通过后一次交付，先关闭思考标签并输出
  本响应全部思考、元数据与正文，再生成相邻工具 XML。并行参数和迟到 reasoning 不得嵌入工具
  XML，工具也不得嵌入 `<think>`；否则会触发纯思考续答、重复请求与 durable replay 截断。
  上层仍在 Provider 流完成后执行工具。失败、取消、缺少终态或坏参数不发布可执行调用，
  已收到的正文仍按既有审计及安全投影保存。非流式 Chat 同样先输出思考/正文再输出调用；
  非流式 Responses 使用相同整组校验。ToolCall 关闭时原生调用显式失败，不静默丢弃。
  错误提示仅声明回合未正常完成与安全内容已保存，不能把本地协议或保存错误统称为传输中断。

上述事件语义依据 [OpenAI Function calling](https://developers.openai.com/api/docs/guides/function-calling)
（2026-09-17 核对）；该协议资料不证明任意中转服务或设备已经现场通过。

- 普通发送实现按单回合状态载体、用户消息准备、助手请求准备、Responses 提交、共享流收集
  和完成收尾分开编译。该结构是针对 vivo Android 16 `SIGABRT / Unexpected instruction:
  unused-e6` 的 ART DEX 兼容性修复；它不增加请求重试、不改变提交次数、不引入模型降级，也
  不改变已知 `response_id` 的 `starting_after` 续接。
- `message_provider_states` 保存同一个 Responses execution 的 provider-private output items、
  sequence cursor 与 usage，只服务已知 `remoteResponseId` 的断流续接；普通下一用户轮次、
  PromptTurn 历史编译和 compaction 不读取该表。跨轮 `function_call / function_call_output`
  仍由 replay-safe `ChatMessage.content` 编译，typed execution state 不能成为第二份跨轮历史
  owner。相同 provider 与 `call_id` 只能对应同一工具名和语义一致的参数；相同身份
  在 XML 投影、当前回合执行和 Responses 历史重放中都只保留一次，冲突必须在副作用前失败。
  compatible endpoint 没有真实远端 response ID 时只做当前回合身份规范化，不伪造 response
  ID。`tool_invocation_ledger` 仅以真实 provider、response ID 和原始 `call_id` 为键，已运行
  或完成的 provider-native 工具调用不能再次执行；每个 `call_id` 的历史输入最多包含一个
  `function_call` 和一个语义一致的 `function_call_output`。
- GPT-5.6/Astra Responses 的官方和兼容端点均可使用标准 Prompt Cache key；DeepSeek 继续自动缓存，不发送该键。key 使用 profile revision、精确模型、稳定 system/developer 前缀和 canonical 排序的
  tool schema，不包含当前用户消息、effort、trace ID 或时间戳。官方 GPT-5.6 Responses 仅在
  大工具集存在足够长尾函数时启用 Tool Search；常用文件、搜索和计算工具保持 eager。
- 首条用户消息从动态输入变为历史时不改变缓存路由键；同一键仅用于供应商路由，实际命中仍取决于
  精确输入前缀与供应商策略。编辑消息、压缩历史、修改系统提示或工具定义均可能影响后续命中。
- 自动分组使用 `kiyori_resp_` 与版本化 Kiyori v2 摘要；Kotlin/Rust 共享 UTF-16 键序、标准
  JSON 字符串转义和有限 binary64 数值位模式。数值投影仅用于分组，不改变正文或工具参数
  精确身份；首次版本切换重新建立远端缓存分组。正式格式见
  [Android Rust 运行时边界](android_rust_runtime_boundary.md#responses-请求编译与失败决策)。
- Responses 实时消息投影先构造隔离候选，再由唯一 Room writer 原子提交事件/游标/消息与审计。
  真实提交结果确认后才推进内存 owner；失败、取消或写入 unknown 不允许内存游标抢先前进。
  重复结果核对 local execution、response、sequence、type、原 payload 与摘要，不再次发射。
  并发提交在同一 owner 内串行，恢复游标必须来自 writer 的已提交事实。
- 对话审计事件的 SHA-256 逐字段输入。每个字段保留十进制 UTF-8 字节长度、冒号、原字节和 LF，
  可空字段仍按原空串规则编码。payload 引用按 ordinal、label、payloadSha256 顺序排序；
  事件链与原 payload 使用各自的摘要，均为包含前导零的 64 位小写十六进制。
- OpenAI Chat 默认请求 `stream_options.include_usage=true`，保留显式关闭；Responses 不注入 Chat 参数。
  官方 GPT-5.6/Astra Responses 在初始 developer 前缀末尾添加一个明确缓存断点，保留默认 implicit 的历史边界；已有显式缓存模式/断点保持调用方策略。兼容端点不自动获得断点、TTL、background、store 或 encrypted reasoning 等官方扩展。
- DeepSeek Responses 把 `developer` 视为用户消息，因此系统提示必须保留 `system` 角色；普通 OpenAI Responses 继续映射为 `developer`。DeepSeek 明文 reasoning 与工具结果保持原有重放和身份闭合，不引入未知提交重发。
- Responses 按 SSE 事件边界合并多行 data，再处理 JSON。收到 `response.completed` 后立即收尾，
  不等待中转关闭连接或额外 `[DONE]`；没有完成事件的 EOF 继续显式失败，不重发未知提交。
- Chat SSE 的 JSON、error payload、工具身份异常原样进入失败链，不吞掉坏块后伪报完成。
  缺少 `finish_reason` 与 `[DONE]` 的 EOF 显式失败；`length/content_filter` 不是成功终态。
  同块正文先交付再处理终态，usage-only 尾块仍可更新统计。非流式 Responses 必须为
  `status=completed`，非流式 Chat 必须具有成功 finish reason；取消异常不包装为解析失败。
- Chat 的完整 message 快照只补齐增量后尚未交付的尾部，重复快照不重复回答，分叉显式失败。
  成功 finish reason 后最多等待五秒可选 usage 尾流，超时以已经确认的成功终态收尾；
  生成过程仍沿用原超时和取消合同，没有 finish reason 时不能获得这一成功豁免。
- Chat 原生工具按 index 累积，delta 参数逐片追加，完整 message 按身份和前缀一致性合并。
  成功终态及尾部快照核对完成前不生成可执行工具 XML；整组 ID、函数名和参数对象先验证，
  再在最终正文之后一次交付，避免 finish reason 后补充的快照正文打断工具事务。
  并行交错、名称拆片、重复字符片段与同块 delta/message 不能导致丢参数或提前闭合；缺少
  终态、截断、坏参数及身份分叉保持失败。正文仍实时显示，Responses 使用自己的事件合同。
  ToolCall 关闭却收到 Chat 原生调用时明确报协议不匹配，不静默丢弃服务端调用。
- reasoning item 的完成快照保留文本首尾空白，与 delta 按相同字节语义比较，不能 trim 后误报分叉。
  OpenAI usage 的 `cache_write_tokens` 与普通输入、缓存读取形成互斥桶；三者之和等于输入总量。
  负数或超出总量的缓存计量标为 `INVALID`，不进入真实缓存命中率。

## 对话项目、目标与任务规划

AI 对话模型由五个正交实体组成，统一由 `ConversationWorkspaceRepository`（位于 `com.kiyori.data.agent`）作为唯一状态所有者：

- **对话（`chats`）**：基础交互单元。左抽屉提供「最近 / 项目 / 归档」三分类：`最近`展示所有未归档对话（含未绑定与已绑定项目的对话）；`归档`集中收纳已归档对话，归档字段（`archived` / `archivedAt`）与分组、项目关联正交，还原后无损归位，支持安全批量清空未锁定归档。三分类共享统一紧凑底部操作抽屉（含单行三键排序条）。
- **历史对话引用**。三类列表的条目主体长按后向右拖动至少 42 dp 且横向位移占主导时进入引用状态。抽屉保持挂载，输入区向上扩展 120 dp。命中松手或选择菜单「引用到当前对话」时，`AttachmentDelegate` 为当前草稿生成 `conversation_ref:<chatId>` 附件。同源替换，读取期间切换对话则放弃添加。仅保留用户和助手非空正文，移除思考和搜索块，转义属性和正文标签。按最近消息优先截取，标注省略条数，含引用标记最多 16,000 个 UTF-16 码元。
- **工作区（`chats.workspace` + `chats.workspaceEnv`）**：运行环境（Android 本地、Linux 终端、远程 `repo:...`），绑定在单个对话上而非项目上；一个运行环境可承载多个项目目录。工作区设置页支持当前项目目录一键绑定、按环境直达与绝对路径直跳。
- **项目（`agent_projects` + `agent_project_folders` + `agent_project_chats`）**：每个项目必须绑定 1..24 个规范化的文件夹绝对路径（以 `/` 开头、不含控制字符与 `..` 跳转片段），支持新建、编辑、删除及在项目下新建/排序/归档/删除对话。删除项目仅移除数据库记录与路径绑定，绝不删除磁盘真实文件夹；默认保留其下对话并解除归属，用户可显式勾选同时删除未锁定对话。
- **目标（`chat_goals`）**：参考 Codex Goal，每个对话至多绑定 1 个目标（`ACTIVE` / `COMPLETED` / `PAUSED`），可由用户在工作台设定或由 AI 提炼维护。
- **任务（`chat_tasks`）**：只绑定单个对话（`PENDING` / `IN_PROGRESS` / `DONE` / `BLOCKED` / `SKIPPED`，最多 40 项），由 AI 通过内置工具 `manage_conversation_plan` 根据目标自主拆解并实时更新状态；同名任务替换时保留原 `taskId` 与创建时间。

### 上下文注入、规划工具与原生计划模式

- `SystemPromptConfig` 在构建系统提示词时读取当前对话的项目名、项目说明、文件夹绝对路径列表、唯一目标与任务清单并注入轻量上下文块；日常无项目、无目标且无任务的对话不注入任何额外文本。
- `manage_conversation_plan` 通过 `ArtifactStorageAccess.currentChatId()` 绑定调用对话，只修改本对话元数据。未显式覆盖时默认放行，仍服从用户或角色卡的 `ASK` / `FORBID` 规则。
- `ConversationWorkspaceRepository.applyPlanUpdate` 在同一 Room 事务内更新目标和任务并返回快照。观察者在两表失效后合并读取一次。替换时按出现顺序逐个复用同名任务，按标题更新必须唯一匹配，有歧义可用从 1 开始的索引。无效参数或任务定位失败时整笔更新不生效。
- 同次请求的 `goal_status` 优先。没有显式状态时，活动目标的全部任务完成或跳过后自动完成。只有新增待办、进行中任务或将任务切换到这些状态才重开已完成目标。修改备注、保留历史阻塞项不会重开目标。暂停目标保持暂停。顶栏及工作台按目标状态展示，任务进度和 `blockedCount` 仍按任务自身计算。
- 原生计划模式由 `NativePlanModePlugin` 接入，开关保存在 `chats.planModeEnabled`。需求明确时 AI 可直接维护计划并执行，有实质歧义时通过 `<planask>` 澄清。用户采纳 `<plantodo>` 方案时，先把目标与步骤写入当前对话，再请求开始实施，保留计划模式偏好。工具仍由既有权限系统逐项授权。
- 聊天页顶栏下方的 `ChatPlanProgressCapsule` 按需显示归档提示。存在当前对话的目标或任务时，单行摘要展示状态、进度和当前步骤。详情抽屉首次定位进行中或下一待办任务，随后保留用户滚动位置。全部步骤按稳定任务 ID 展示，用户可以切换任务状态或进入工作台。
- 进度与工作台只接受当前对话快照。已完成摘要的关闭操作只隐藏对应完成记录，工作台的清除操作需确认并绑定到当前对话。执行工具时输入区保留简短状态，具体工具及执行信息由消息内的执行详情展示。
- 历史选择器与拖放预览覆盖完整聊天窗口，聊天输入区报告相同坐标系下的接收区。输入和回看时收起次栏，三点菜单提供「展开对话快捷栏」。再次滚动或打开键盘后恢复自动收起。其他对话执行时，历史入口显示正在运行的对话总数。当前会话的待审批或控屏活动保持可达。工作台五页签共用一个可见返回动作，优先关闭当前子层。默认运行环境和显式目录绑定分开呈现。
- 顶栏三点菜单左侧的「对话详情」打开当前对话的「工作台 / 变更 / 编队 / 消息 / 审计」五页签，支持管理项目、工作区、目标与任务，审阅 Git 或工作区快照差异，通过内置 `CodeEditor` 编辑或撤销单个文件，以及查看消息修订和筛选审计记录。

### 子智能体模式

子智能体是拥有独立消息流、工具账本、统计与工作区的**一等托管对话**，由 `SubagentRuntimeCoordinator`（位于 `com.kiyori.runtime.extensions.plugins.subagent`）统一调度；数据归 `SubagentRepository`（`com.kiyori.data.agent`）所有。模式按对话持久化在 `chats.subagentModeEnabled`，新对话优先继承来源对话或上次开关；`chats.isSubagent` 仅表示该对话是否由父对话托管，**不占用** `chats.parentChatId`（该列仍专属于人工对话分支）。

- **谱系与隔离**：正交表 `subagent_sessions` 记录 `parentChatId`、`rootChatId`、`depth`、模式（`ONE_SHOT` / `CONTINUABLE`）、派生方式（`FRESH` / `FORK`）、模型路由、只读标志、运行状态、累计耗时与审批工具。子对话默认不出现在左抽屉、项目对话列表、删除/归档后的替代选择、WebChat 列表或聊天管理工具中；用户可经编队、谱系抽屉、工作台、面包屑或工具卡片进入。普通 JSON/Markdown/HTML/TXT 聊天归档只导出主对话（保留 `subagentModeEnabled`），不把子会话拍平为独立主对话；完整子智能体谱系随原始数据库备份恢复。
- **模型与限制**：`ApiPreferences` 持有 `SUBAGENT_MAX_DEPTH`（1..4，默认 2）、`SUBAGENT_MAX_CONCURRENT`（1..6，默认 3）、`SUBAGENT_MODEL_SELECTION_ENABLED` 与 `SUBAGENT_ALLOWED_MODELS_JSON`。开启模型选择时白名单必须至少保留一个当前可用模型；取消最后一个可用模型被拒绝。实际状态机在 DataStore `edit` 中基于最新值执行，快速连点不会丢选择或留下“已启用但无可用模型”。每次派发与续聊重新校验持久化路由，关闭选模或移出白名单后回落到继承父对话模型。达到最大深度的会话不再暴露或执行派发工具。
- **工具契约**：原生与 XML 协议共用 `spawn_subagent`、`fork_subagent`、`message_subagent`、`check_subagent`、`interrupt_subagent`、`list_subagent_models`。关闭模式时，历史工具调用也会在执行入口被拒绝。模型列表只在允许选模时提供。缺失或空白的必填文本、非法枚举、非法布尔值和无效预算返回 `invalid_parameter` 与 `parameter`。编排工具默认放行，显式 `ASK` / `FORBID` 规则仍生效。
- **忙碌续聊**：`message_subagent` 只接受直属子对话，包含已经结束的 `ONE_SHOT`。`on_busy` 默认 `reject`，`wait` 最多等待上一回合 120 秒，`interrupt_and_send` 请求中断并最多等待 1.5 秒。后两者会重新校验会话和空闲状态。仍繁忙时不提交，失败结果的 `busy_reason` 区分 `queued`、`running`、`awaiting_approval` 和 `user_interacting`。独立参数 `wait` 只控制是否等待新回合。
- **查询与中断**：`check_subagent`、`interrupt_subagent` 限于同一谱系。中断只针对调用时的执行槽位或指定回执，已结束的会话保留原终态并返回 `interrupted=false`。中断请求被受理不代表已停止，尚在退出的回合可继续查询。
- **工具权限**。委派和 Fork 可传入 `permission_profile`，按能力从低到高为 `no_tools`、`read_only`、`workspace_write`、`full`。未传档位时读取用户偏好，初始值为 `read_only`。旧 `read_only=true` 仍将能力限制在只读以内。只读不允许修改计划、发送续聊或中断。原生计划模式已取消硬只读锁，父对话开启计划模式不再单边强降子智能体权限，工具安全统一由用户权限、能力档位与工作区沙箱把关。工具声明和执行共用 `SubagentToolCatalog`，代理调用按解包后的目标与参数校验。全局关闭工具时所有档位均禁止调用。
- **派发决策**。`spawn_subagent` 和 `fork_subagent` 的回执与事件包含 `requested_permission_profile`、`requested_permission_source`、`effective_permission_profile` 与 `restriction_reasons`。`permission_profile` 保留生效档位。`effective_tools` 按名称排序，表示派发时工具目录与权限交集，允许为空。显式非空 `allowed_tools` 包含未知或不可见工具、或交集为空时，在创建前返回 `required_capability_unavailable`。`workspace_check` 区分 `bound`、`missing`、`not_required` 和因请求档位被收紧而跳过的 `skipped_after_restriction`。
- **必需能力**。`require_requested_profile=true` 要求保留请求档位。`required_tools` 接收逗号分隔名称或 JSON 数组字符串，按派发时可见的已注册标准工具、已注册的命名空间工具、编排开关和权限交集检查。任一要求不满足返回 `required_capability_unavailable`，不创建子对话或消费模型步骤。实际执行仍校验实时权限、路径与审批。
- **权限继承**。声明与执行均从 Room 读取谱系，按最窄能力、非空 `allowed_tools` 交集和 `denied_tools` 并集判定。两个白名单没有共同工具时全部拒绝。父级收紧影响后续调用。审批 `approval_mode` 从严到宽为 `inherit`、`ask_writes_only`、`auto_allow`，多级取较严者。`auto_allow` 仍遵循全局 `ASK` 和 `FORBID`。仅在用户开启本地只读豁免且有效审批为 `ask_writes_only` 时，本地只读工具可跳过 `ASK`。联网、写入与显式禁止不获豁免。
- **工作区写入**。生效档位为 `workspace_write` 时必须绑定工作区，缺失时直接返回 `missing_workspace`，不创建子对话。文件写入需提供绑定环境内的绝对路径。逐项检查来源、目标及多源列表，统一 Android 外部存储别名，本地 Linux 经原文件工具做挂载映射，子智能体首条任务上下文标明绑定路径并要求显式传入 `environment="linux"`。拒绝上级跳转、修改根目录本身、跨环境和无法验证的远端或书签写入，返回 `sandbox_violation`。只读检索仍受原权限约束。终端、自动化、外部包和记忆写入需要 `full`。
- **委派与预算**。普通执行成员默认不带编排工具。新建成员需同时满足全局允许嵌套、显式 `allow_delegation=true`、深度和能力限制。派发或续聊默认每回合 12 个模型轮次（`max_model_turns`，兼容旧别名 `max_steps`）、可选独立工具调用次数上限 `max_tool_calls`、120,000 个输入与输出 Token、120 秒活跃时间。`max_model_turns`、`max_tool_calls`、`max_tokens` 必须为正整数并受当前全局上限约束。`message_subagent` 默认采用全局预算，仅在显式 `inherit_budget=true` 时沿用创建时的受限预算（通过每会话轻量元数据跨重启保留）。当 `max_model_turns >= 2` 进入末轮或触达 `max_tool_calls` 时，完整落盘当前批次工具结果后自动禁用工具进入无工具优雅收尾汇总，不硬取消丢弃现场。排队和前后台审批等待不消耗活跃时间。一个模型响应结束时结算一步与含缓存读写的细分用量，超时检查不增加步数。默认连续两次工具失败、连续三次参数相同的成功调用或反复触及权限限制即停止。同步结果和结算审计按实际情况给出 `stop_reason`、`missing_capability`、`consumed_steps`、`avg_input_tokens_per_step` 与 `cost_warning`。
- **并发与嵌套**：同一批连续编排调用与本地只读工具分资源执行：本地只读仍最多 4 路并发，子智能体回合由动态并发闸门限流；合计受 `SUBAGENT_MAX_CONCURRENT` 约束，超出进入 `QUEUED` 实时阶段排队。调整上限会立即唤醒等待者。异步派发与 `check_subagent` 在排队态暴露 1-based `queue_position`、`active_concurrency` 与 `max_concurrency`，编队页与谱系抽屉同步显示「排队中 · 第 N 位」。同步 `wait=true` 或带等待的 `check_subagent` 会临时归还父回合许可，子任务结束且全部并发等待闭合后再重新取得，因此 `maxConcurrent=1` 的多级同步委派不会自锁。`wait=false` 立即返回 `subagent_id`，由协调器后台监控收据终态。
- **受理与取消**：调度器登记可取消的执行槽位，排队、等待受理或执行时均可中断。受理中断只处理本次提交返回的回执。全局摘要压缩等短暂占用返回 `Busy(activeTurnId=0)` 时可取消地重试，真实在途回合禁止重发。先释放并发许可和槽位，再通知同步等待方。Room 结算和审批校验本轮起点，迟到的旧结果不得改写新一轮；启动时回收遗留活动状态并累计已发生耗时。
- **回合与用量**：普通发送和单条重新生成共用 `ChatTurnAdmissionCoordinator`。无活跃回执时 `getActiveTurnId` 返回 0。绑定期间允许无锁观察回执。绑定抛错只撤回同一回执，在锁外将尚未发布的流和最终消息结算为空，未完成的终态结算为启动错误，提交方收到原异常。已完成的回执保持原终态，迟到异常不得清除续发回合。后台发送从目标对话读取工作区，首次续发时补入持久化统计基数，不覆盖进程内已有累计。成功回合在发布终态回执前写入累计用量，统计异常记录日志并释放槽位，群聊和自动续聊完成通知在释放后发出。用量允许为零，不根据状态推算计费。
- **结算与查询**。同步结算用 `turn_usage` 表示本轮用量，`usage` 与 `session_usage` 表示会话累计，均包含 `cache_read_tokens`、`cache_write_tokens`、`uncached_input_tokens` 与有效 `cache_hit_rate`。`turn_duration_ms` 包含等待，`active_ms` 与 `approval_wait_ms` 分列。取得回执后记录 `turn_id`。单回合可见输出达到 4,000 字符时自动落盘至 `subagent_outputs/<subagent_id>_turn_<turn_id>.md` 并返回 `artifact_path` 与 `artifact_chars`；同时保留 `last_substantive_summary` 与 `latest_artifact_path`，避免短确认续聊覆盖主报告。`check_subagent(id)` 的 `duration_ms` 仍为会话耗时，`recent_turns` 返回当前进程内该成员最近 8 次结算，按先后排列。活跃期间不把上一轮的停止原因和本轮统计混用。进程重启后历史追溯见[审计契约](../dev-core/AI_CONVERSATION_AUDIT.md#输入provider-和工具接线)。
- **查询粒度**。单查默认 `verbose=true`，直属列表默认精简，`total_count` 为筛选前总数，`count` 为筛选结果数。列表 `status` 可选 `all`、`active`（含排队和审批）、`running`（仅执行中）、`completed`、`failed` 或 `cancelled`。回合开始计时后提供 `live_steps` 和 `live_active_ms`，活跃且尚无累计用量时 `usage` 为 null。
- **部分回答**。已创建成员失败或取消时可用 `resumable` 识别续聊能力。同步结果和进程内最近一次结算的详细单查可返回 `truncated` 与 `partial_output`，只采用该回执绑定的可见正文。任务名超出 120 字符时以省略号结尾并标记 `task_truncated`。摘要压缩空白后超过 280 字符时标记 `summary_truncated` 和 `summary_total_chars`。
- **阶段展示**：`live_phase` 在内存中区分排队、运行、待审批、中止中。顶栏、谱系、工作台和工具卡共用 `ui/chat/SubagentPresentation.kt` 的阶段投影，持久终态优先。排队和审批计入耗时。新审批到达时抽屉滚到顶部。续发冲突及已知结构化停止原因进入专用提示，普通错误保留原文。
- **后台审批**：权限层只通过运行时窄桥 `SubagentPermissionBridge` 查询后台决策，不反向导入 feature。非当前可见的托管子智能体触发 `ASK` 时，挂起为 `AWAITING_APPROVAL` 并由谱系抽屉置顶展示；`ALLOW` 仅本次放行，`ALWAYS_ALLOW` 经二次确认后写入原权限所有者，`DENY` 拒绝。当前正在查看的子对话仍走原前台权限流程；上游取消或中断会释放等待，不占用前台 Overlay 互斥锁。等待超时为拒绝，不静默放行。
- **Fork 与历史**：`fork_subagent` 的 `history_mode=full`（默认）从最新摘要起复制当前未闭合工具回合之前的可重放父历史。`summary` 仅传已有的最新摘要，无摘要时不复制原文。`none` 不加载父历史。不可重放 AI 行剥离，选中变体取当前正文并在子会话归一化为单版本，避免引用不存在的父变体行；三种模式均可传 `context_brief`，在首条任务说明前以 `[Parent Context Brief — Authoritative Override]` 标出优先于旧历史的交接内容。
- **提示词与缓存**：模式开启时，稳定的编排指南只由 `NativeSubagentPlugin` 追加到系统提示；动态 `<subagent_roster_state>` 仅在模式开启、未到最大深度且存在活跃或可续聊直属子智能体时追加到当前用户轮尾部，不写入历史；工具循环中的实时状态通过 `check_subagent` 获取。关闭模式后不追加编排指南、编排工具和动态花名册，受托成员仍保留严格字节级静态的身份与批处理执行模板（按档位固定，不含动态 ID、任务名或路径），动态元数据与绑定工作区路径通过 `[Subagent Context]` 注入首条用户消息头部以保护跨子智能体前缀缓存；`no_tools`、`read_only`、`workspace_write` 启用轻量 Worker 系统提示词模式以跳过无关人设与不可用扩展目录。纯推理档明确禁用工具标签。
- **直接续聊**。子对话保留原生输入栏。已完成、失败或取消的 `ONE_SHOT` 在下一回合准入事务中升级到 `CONTINUABLE`。协调器按外部回执登记用户回合，升级时追加 `SUBAGENT_PROMOTED_ON_USER_REPLY`。单独删除或修订消息、忙碌拒绝均不触发升级。系统返回键在子对话中优先关闭编辑等局部界面，再回到直接父对话。
- **编队与成员视角**。编队页展示状态、谱系、审批、泳道与协作事件。事件列表按摘要与事件类型过滤，泳道默认显示 24 条，可展开已加载记录。消息和审计独立加载，当前对话保留编辑、备注与导出入口。成员预览只读，成员审计取最近 160 条，全编队时间线取最近 250 条，跨会话搜索限于已加载事件字段，按时间合并，不跨对话比较审计序号。
- **级联与一致性**：创建子对话与删除父对话共用谱系写锁。创建时由 `mutateAndAppendEvent` 在一个 Room 事务内写入子对话、谱系、Fork 消息和创建事件；任何后代被锁定时整棵子树拒绝删除，且不会提前取消子任务。分组删除、项目批量删除、缺失角色卡清理与全量清理同样由深到浅删除后代并取消在途执行；清理审计 payload 与当前选择时包含全部被删后代 ID。`MIGRATION_32_33` 为 `chats` 追加两列并创建 `subagent_sessions` 及外键/索引；同版本备份预检额外校验新列、新表与 `PRAGMA foreign_key_check`。

### 数据库迁移与恢复边界

Room 注解与 `RoomDatabaseRestoreManager` 共享 `AppDatabase.CURRENT_SCHEMA_VERSION`（当前为 33）。
`MIGRATION_30_31` 清理已废弃的 `agent_tasks` 与 `agent_project_materials` 表，重建 `agent_projects` 与带 `ON DELETE CASCADE` 外键的 `agent_project_chats`，并新增 `agent_project_folders`、`chat_goals`、`chat_tasks`；`MIGRATION_31_32` 在 `chats` 表新增 `archived`、`archivedAt` 与 `planModeEnabled`；`MIGRATION_32_33` 新增 `chats.subagentModeEnabled`、`chats.isSubagent` 与 `subagent_sessions`（`childChatId` 外键 `ON DELETE CASCADE`，以及父/根/状态/时间索引）。

`MIGRATION_33_34` 为 `subagent_sessions` 增加 `permissionProfile`、`approvalMode` 和工具黑白名单。旧只读行回填为 `read_only`，其余为 `workspace_write`，审批默认 `inherit`。新表 `conversation_turn_steps` 随对话级联删除，消息 DAO 在单条删除、按时间截断和清空事务中同步删除相应步骤。备份副本预检包含两表必要列和外键。

统计按触发消息时间分轮，轮内按步骤号排序。上下文增量与上一条有正数上下文的步骤比较，可跨轮且可为负。轮次缓存命中率为缓存输入总量除以累计上下文，分母为零时不显示。失败数累计失败工具调用。模型与工具指标异步入库，错误摘要脱敏，工具记录不复制参数值。后台摘要和审校不改写主会话的速度与用量累计。没有步骤记录的历史对话继续显示汇总。
备份恢复继续在隔离副本执行完整迁移与 `PRAGMA foreign_key_check`，降级须使用升级前兼容备份。

## 工作区规则引用

工作区规则仅在模板使用对应段、工具开启、文件读取可见且 `read_file_binary` 当前允许自动执行时加载。
按原工具权限覆盖和全局开关判断，要求询问或禁止时不读取，不额外弹窗，不更改授权。
每个候选读取前和正文进入提示前重查，撤权后丢弃迟到结果。按原顺序查找
`AGENT.md`、`AGENTS.md`。经文件工具的 `read_file_binary` 传递路径和环境，
每个文件限制 8192 字节，严格 UTF-8 解码，核对来源与返回字节数。拒绝本地文件符号链接、
控制字符、已识别凭据和转义后超出 12288 字节的规则，拒绝原因不含底层错误和正文。
不把未知环境投到本机路径。规则作为带文件名与规范化正文 SHA-256 的外部引用，
在其他模板替换完成后只插入一次，不增加权限。每个请求重新读取，不跨对话缓存。
这些上限约束输入字节，不代表模型 Token 数，也不保证远程提供方在传输前已完成限流。

## 上下文预算与自动压缩

模型配置是唯一设置 owner；新配置日常上下文默认 272K、最大 1050K，沿用 `1K = 1024 Token`。
日常预算不能超过最大值。Max 模式不再影响运行时，旧开启配置解码为显式最大预算，保留旧外部字段
只为读取兼容，新的开启请求明确拒绝。OpenAI 新配置默认 GPT 6.1 Sol / Responses；DeepSeek 新配置
默认 deepseek-flash（官方 API 模型名）；兼容端点使用其模型目录提供的名称，如
deepseek-v4.1-flash。已有显式模型、协议、窗口、比例和消息计数开关不覆盖。

`summaryTriggerMode=RATIO` 使用既有 `summaryTokenThreshold`（默认 0.70）；`TOKENS` 使用
`summaryTokenLimit`（K，初始输入 240）。绝对阈值必须小于日常预算，以 Double 投影为运行时比例，
发送前与工具检查点复用同一触发链。消息数触发默认关闭；关闭自动总结仍禁用全部自动触发。
保存总结参数不清空自定义规则，也不覆盖未编辑的模式和绝对阈值。

发送前触发压缩时固定本次正文、附件和回复引用，等待摘要生成、写锁验证提交及窗口重算后发送。
不再并发发送旧窗口，也不抬高触发比例；取消停止续发，摘要失败、规则读取失败、过期提交或压缩后仍达阈值时停止并显示错误。
等待期间新编辑的草稿、附件和回复引用不会被发送后的清理覆盖。发送前多轮自动压缩保留最近完整问答原文，单轮仍允许压缩；任务检查点去重保留目标、未完成事项、授权、
关键标识和验证事实。原消息留在历史与审计，不把摘要当作工具授权或原生调用。

兼容中转报告的 GPT 用量按输入总数字段选择对应的 Chat/Responses details；读取、写入、普通输入
形成互斥分桶，推理为输出子集。空或缺失字段不等于零命中；Kotlin 与 Rust 采用同一合同。
本机 Codex 编排字段、端点、密钥与模型目录不随应用发布；`ultra / persistent` 不作为 API effort。
官方容量和计费的十进制 Token 边界不能直接等同于本项目既有 K 单位，也不能证明中转容量。
