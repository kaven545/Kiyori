---
status: verification_pending
---

# AI 对话全界面与交互优化

## 2026-12-27 输入插件改写与发送

状态为 `verification_pending`。普通发送和排队发送共用[输入钩子契约](../../doc-src/package-dev/toolpkg.md#聊天输入框返回chatinputhookreturn)。
本轮只处理 ToolPkg 到宿主提交链的最终文本交接，保留原有提交回执、取消、超时和队列恢复规则。

1. 先核对包间加载顺序、包内注册 ID 顺序与后续钩子的正文和光标位置。
2. 用 `HookInput73Test` 和 `ChatInputHookSubmissionTest` 复核替换后放行、阻断及消费。普通和排队入口应各只接收一次最终正文。
3. 主机另验真实插件、附件快照、超时提示与切换聊天后的取消。本轮未运行测试、构建或设备验收。

## 2026-12-21 对话执行过程与滚动稳定性

状态为 `verification_pending`。从 `fa9fbe2ef993a657bebcafcc15a313ed31e525ac` 的原生 Android 光标、气泡两套入口开始。
目标是连续查找文件、检索代码、检查与重试时保持对话阅读位置，让用户能按需查清每次调用。

### 根因与目标

- `ThinkToolsXmlNodeGrouper.RenderGroup` 原先用任一 XML 子流决定整组开合。
  一个工具片段闭合、下一个片段尚未出现时，整组开始收起。后续片段又触发展开。
- 原先的十二项分页仍把整页多行参数、结果和富组件放在聊天滚动层。即使锁住开合，
  内容高度和翻页条仍可改变 `ChatArea` 的滚动上限，底部跟随会放大位移。
- 原先的首尾 ID、末尾长度和节点数指纹不能识别中间等长更正。小组首次同步配对还会在主线程解析大结果。
- 不修改模型、调用执行、授权弹窗、消息存储、正文跟随开关、版本或分享协议。正文增长仍可正常跟随。
  不以屏蔽滚动、延时猜测任务结束或在底部压住正文解决问题。

### 实施顺序

1. 以消息流生命周期决定默认开合，隔离对话、消息、变体、分组与手动选择。
2. 将配对、状态归一、摘要、失败索引放到同一次后台计算。分享图单独同步渲染完整组。
3. 在消息中显示定高预览，完整记录进入应用统一抽屉，复用单步检查器及富结果。
4. 验证分组、修订、取消、隐私和长轨迹，分别记录静态、编译、JVM、APK 与设备证据。

### 设计与交互决策

详见[运行性能与展示快照](../../doc-src/architecture/runtime_performance.md#对话执行过程)。

- 主对话只回答正在做什么、有没有异常、到哪里核对。单层浅色表面和细边框沿用主题，
  序号、状态图标、短标题、时间从左到右排列。工具返回的大段英文、错误堆栈和设备完整路径留在详情。
  同名文件操作优先以文件末段区分。亮暗模式都使用语义色，错误只强调相关步骤和计数，未知状态用问号。
- 最近三项整体替换，保留固定行槽。单步等待时有意留白，避免第二、三项到来时挤动正文。
  主预览不嵌套纵向滑动；在卡片上拖动和在正文中拖动具有相同含义。标题负责开合，
  展开时点预览或“执行详情”进入抽屉，收起时点列表图标可直接查看详情。
- 详情默认请求屏高的 85%，使用共享抽屉的手势和返回机制。全部与失败过滤分别记位置，
  支持首项、末项跳转。打开后新记录不会抢走阅读位置。失败项被修订为成功后保留空态与取消筛选入口。
- 对话内不播放高度弹簧和无限加载动画。运行中使用时钟符号与文字。
  在详情卡中保留原生结果呈现、图片和输入、输出、原始内容检查器；减少动态效果时使用静态运行标记。
- 记录中的思考步骤与工具步骤共同构成总步数。成功、失败和执行中统计指向工具步骤，
  因此三者之和不一定等于总步数。执行失败与结果检查失败均能筛出，不能据此推断整个任务失败。
- 按既有折叠设置区分只读、多工具和全部工具。允许单次工具在生成期间临时成组，
  未交互的普通单次调用结束后回到原单项展示。重新进入历史时沿用原单项分组边界。
  默认组在整条消息结束时可收起一次，手动选择优先。此方案不要求整个消息在任何时刻都等高。

### 代码与验证覆盖

| 入口 | 责任 | 回归关注点 |
| --- | --- | --- |
| `AiMessageComposable`、`BubbleAiMessageComposable` | 从消息和实际覆盖流提供生命周期 | 两套样式、历史变体、取消 |
| `ThinkToolsXmlNodeGrouper` | 连续分组、后台配对调度、分享和详情分流 | 工具在前、混合思考、相同长度修订、只读排除 |
| `ExecutionTimeline` | 同一快照生成计数、失败集与三条预览 | 冲突、孤立结果、检查失败、取消、隐私 |
| `ExecutionTracePanel`、`ChatArea` | 保持高度与滚动所有权 | 冷加载、等高替换、拖动、回到底部 |
| `TraceTimelineDrawer`、`PairedToolStepCard` | 详情列表和既有检查器 | 多次开关、筛选、回到原位、富结果和复制 |

2026-12-21 工作区只取得本次相关源码。使用 Kotlin 2.4.21、Compose 编译插件 2.4.21、
Compose 1.13.0-beta01、Material 3 1.5.0-beta01、JDK 21 做隔离编译。
编译范围包括分组器、轨迹投影、预览、抽屉、步骤卡及两个 Android 测试用例。
宿主主题、资源 ID、抽屉外壳、流、图片和检查器等用接口替身，复用了仓库配对器、脱敏、
检查解析器及相关模型和工具函数源码。没有编译整个应用、两套完整消息宿主或运行设备测试。

- 隔离 JUnit 4.13.2 运行 `ExecutionTimelineTest`、`ThinkToolsXmlNodeGrouperTest`、
  `ToolCallPairingResolverTest` 共 34 项通过，含 303 步、同长度中间修订、取消后继续解析和手动状态。
2026-12-21 主仓合并复核与深度优化（以 `b47e8786` 为起点合并至 `main`）：

- 审查并修复以下问题：
  1. `TraceReaderSession` 缓存各组 `TraceIndex` 与最新 `ExecutionTimeline`（按会话/消息时间戳/出现次序/变体隔离，配置切换不重建会话），消除流转静态交接时预览卡与已打开详情抽屉的“加载中”闪屏。
  2. 打开详情仅将临时单工具组写入 `session.interacted`，不再覆写 `TraceGroupExpansionStore` 手动开合偏好，避免流式查看详情后破坏回合结束自动收起。
  3. 修复 `PairedToolStepCard` → `ToolExecutionInspectorDrawer` 状态口径不一致：传递 `step.indicator()` 与后台已解析的 `step.assessment`，消除检查失败在检查器中误显示绿色“成功”及主线程重复解析；补齐 `ToolInspectorStatusPill` 减少动态效果适配、`FlowRow` 防裁切、分页签独立 `LazyListState`、原子 `filterRevision` 搜索键与 `KiyoriLazyListScrollHandle`。
  4. 修复 `AiMessageComposable` 流式徽标脉冲与 `BubbleAiMessageComposable` 显隐动画在组合期读取动画值导致的每帧整消息重组（下沉至 `graphicsLayer` 绘制期）；修复 `ChatArea` 自动跟随与用户上甩惯性滑动的竞态窗口。
  5. 深化 `ExecutionTracePanel` 与 `TraceTimelineDrawer` 交互与视觉：保持 0 px 等高不变性的同时补齐绘制期细分隔线、分段纵轴连线、等宽数字对齐、失败行语义高亮、统一预览/底栏点击区、去重 `pendingCount`、详情顶部遥测条、全部/失败分段筛选、无失败空态一键返回全部、冷加载单次跳至末项、`KiyoriLazyListScrollHandle` 快速滚动与原始步序 `#ordinal` 徽标；修复 `PairedToolStepCard` 长工具名挤压耗时与右箭头的问题。
- 完整父仓验证结果（2026-12-21）：
  - 定向单元与 Robolectric Compose 界面测试：`.\gradlew.bat :app:testDebugUnitTest --tests "*ExecutionTimelineTest" --tests "*ThinkToolsXmlNodeGrouperTest" --tests "*ToolCallPairingResolverTest" --tests "*ExecutionTracePanelUiTest" --no-daemon --console=plain` 全部通过（41/41：`ExecutionTimelineTest` 14、`ThinkToolsXmlNodeGrouperTest` 9、`ToolCallPairingResolverTest` 14、`ExecutionTracePanelUiTest` 4，0 失败 0 跳过）。
  - Android 界面测试编译：`.\gradlew.bat :app:compileDebugAndroidTestKotlin --no-daemon --console=plain` 通过（含 `ExecutionTracePanelAndroidTest`）。
  - 完整 Debug APK 构建：`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（含 `verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging`），产物 `build/android/app/outputs/apk/debug/app-debug.apk`（591,224,880 字节，SHA-256：`7BDB7E3BAFDF35FD750A70DFC56D08238FD5C63FFDAE648A5422CE48FCC283BE`）。
  - 真机/模拟器现场：`adb devices -l` 当前无已连接设备，`connectedDebugAndroidTest`、真机手势/TalkBack 与 Perfetto FrameTimeline 基准仍保持 `verification_pending`。

### 合并前复验

先在完整父仓、固定子模块和 Android 工具链上执行以下命令。Windows 可用 `gradlew.bat`。

```bash
./gradlew :app:testDebugUnitTest --tests '*ExecutionTimelineTest' --tests '*ThinkToolsXmlNodeGrouperTest' --tests '*ToolCallPairingResolverTest' --no-daemon --console=plain
./gradlew :app:assembleDebug --no-daemon --console=plain
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kiyori.feature.chat.components.part.ExecutionTracePanelAndroidTest
```

- [ ] 使用两套消息样式重放查找文件、检索代码失败、重试、思考、正文。分别验证 1、3、18、303 步，
  在流式期间和静态历史都检查。固定字体和窗口时，等高更新前后下方标记的纵坐标差应为 0 px。
- [ ] 在荣耀 WIN RT2 上先开启底部跟随，再上滑查看历史，工具连续返回时不应自动拉回。
  在预览中拖动应滚动聊天且不触发点击。手动收起后继续十次调用，验证收起状态不变。
- [ ] 打开详情，切换失败筛选，跳至首项，等待新增记录，核对滚动位置。检查原始内容复制、
  图片、搜索、文件差异、子智能体结果；关闭单步检查器后回到原列表。检查授权弹窗可响应且只执行一次。
- [ ] 生成中切换详情、停止、切换变体、返回历史、切换会话，检查无串组、无无穷进度、
  无隐藏思考泄漏。长图分享检查首尾步骤与富结果。只读模式中写入请求应独立显示。
- [ ] 在窄屏、横屏、深色、1.5 倍和更大字体、减少动态效果、TalkBack 下检查标题及筛选按钮可达性。
  第二台设备复核同一任务。应用切后台及进程重启不承诺保留临时抽屉位置。
- [ ] 在同一设备、刷新率、构建类型和相同录制事件下分别测基线和候选，每组预热后重复至少五次。
  用 Perfetto FrameTimeline 分开记录预览更新、打开详情、快速滚动、返回聊天的 P50/P95/P99 帧耗时、
  超时帧比例、主线程长任务、GC 和峰值内存。按实际刷新周期判断，报告原始数据，不能仅凭平均帧率判定通过。

## 2026-12-19 第三轮文件、媒体和下载联动

`verification_pending`。从 `43b44d65d6f945f892d4a3b5b8edb20f41c67a59` 继续。
目标是让附件引用、文件选区、下载名称和歌单标识与实际交付一致。
保留原有工具授权、原始审计、数据库、下载任务和播放器所有权。无需迁移已保存的消息或任务。

### 变更与验证入口

- `MediaLinkScanner` 按出现次序识别完整附件，`MediaLinkParser` 的查询、提取和替换消费同一结果。
  验证乱序属性、撇号、实体、旧转义引号、重复属性、残缺标签后紧跟有效附件。
- `ToolResponseBudget.bound` 合并计算错误、预览、完整输出位置和媒体引用的 24,000 UTF-16 单元预算。
  超限先保存完整内容，预览移除附件后按顺序追加完整标签，并注明省略数量。用 1,200 个附件验证只保存一次。
- `FileTextWindow` 为 Android 和 SAF 流式统计总行数，避免整份文件或超长单行驻留内存。
  统计总行数仍需扫描到 EOF，允许按缓冲块取消。Linux 和调试器仍由各自 provider 读取，
  返回区间按实际展示行数计算，截断标记仍保留。文件前缀、分段与 diff 分别按字节或字符预算处理。
- 下载命名和音乐行为详见[媒体与下载](../../doc-src/contracts/media_downloads.md)。
  对照新建弹窗、重命名预览、重名编号和分片落盘，核对含中文与表情的长名称。
  验证四个平台的歌单链接、混合用户和歌单编号、重复时间戳、已有同名歌词时的音频命名。

### 证据与待验项

1. 新增 32 项测试。旧实现已复现 8 项附件与工具输出失败、5 项音乐失败。独立 Kotlin/JUnit 环境通过
   本轮 100 项及前轮 46 项回归。使用实际生产逻辑，部分 Android、HTTP URL、媒体池、Compose 状态、
   日志及外部数据类型采用测试替身。文件测试含 800 组固定种子输入和 500 万字符单行。
2. 本轮 25 个 Kotlin 文件通过语法解析，`node --test tools/example_packages/*.mjs` 通过 41 项。
   Gradle 9.9.2 分发包下载受网络限制，尚无本轮 APK 或设备证据。
3. 合并前在完整仓库运行 `./gradlew :app:assembleDebug --no-daemon --console=plain` 和
   `:app:testDebugUnitTest`，包括原有 Robolectric 文件行号、下载策略和 MIME 用例。
   真机验证 SAF 大文件读取与中途取消、断点续传、重命名旋转保留、内置和系统下载分流、
   音频及歌词保存与重新导入。独立 JVM 结果不覆盖这些场景。

## 2026-12-19 第二轮对话内容与原生卡片回归

`verification_pending`。以 `44c29ec6487b415cd2cebc0e7e432140abd6c22b` 为起点。目标是让同一条回答
在复制、朗读、摘要、工具预览和交互数据表中都保留应见内容，避免改写持久化消息和工具执行结果。

### 已复现与处理

- 复制时先保护行内和围栏代码，再处理完整的外层工具与思考区块。原样保留代码空行、首行缩进和示例。
  自闭合标签不吞掉后面的正文。朗读在用户自定义清理规则前排除未完整结束的思考。
- 可视化摘要覆盖不含 XML 的历史和 Hook 内容。工具预览先按字段屏蔽敏感值再截断，
  独立结果卡、配对卡与读屏沿用同一预览逻辑。详情及明确复制原始结果的操作仍需按原始内容对待。
  摘要裁剪在固定总预算内先扣除短结果的实际长度，再给长结果分配可用空间，保留省略标记和统计。
- 公式遵循幂优先于一元负号、幂右结合的规则。`-2^2` 得到 `-4`，负数底数请用 `(-2)^2`。
  支持科学计数法，表达式嵌套按语法计数。图表拒绝拼接的 JSON、非整数网格位置、
  无效推荐列及超过行数限制的核对卡，避免显示截断后仍显得完整的数据。
- 时间轴按原始条目位置独立调整，移位只沿同轨道的连续串行任务传播。切换选中项不丢失调整，
  可恢复初始值。核对卡的选中状态按分组和条目区分。阶梯滑块的键盘、读屏和触控共用同一刻度，
  保留不足整步的最终端点。核验时对比卡片复制与数据视图，整条消息复制按原始回答呈现。

### 合并前验证

1. 已通过 46 项独立 JVM 测试，包含本轮新增测试和既有套件中的可独立执行用例。使用实际解析、裁剪、
   计算和会话代码，Compose 状态容器、日志、媒体池等运行时依赖使用替身。21 份 Kotlin 文件通过
   语法解析，`node --test tools/example_packages/*.mjs` 通过 41 项。
2. `./gradlew :app:assembleDebug --no-daemon --console=plain` 在下载 Gradle 9.9.2 时受网络限制。
   在完整仓库执行构建，并运行 `:app:testDebugUnitTest`，至少覆盖 `ChatContentIntegrityTest`、
   `ConversationSummaryTranscriptFormatterTest`、`ConversationToolResultPrunerTest`、`VisualDataIntegrityTest`、
   `VisualAnswerDataTest`、`VisualAnswerEngineTest` 和 `VisualAnswerInteractionTest`。
3. 真机核对长代码复制、TTS 自定义规则和 TalkBack。用两条同名任务分别更改时长后切换卡片视图、复制、
   重置，验证独立轨道不串改。用 0 到 100、步长 30 的滑块验证 90 与 100 双向可达。
   新增的两项 Compose 交互测试与真实设备结果待验。

## 2026-12-19 工具结果配对、检查结论与小组件交互

`verification_pending`。目标是避免同名工具跨调用串接、终态回退、工具完成被误读为页面通过，
并让键盘与触控共用标签激活路径。范围限于呈现、诊断索引、会话内 WebView 与离线样例，
不修改执行账本、重试、会话持久化范围、资源权限和版本号。

1. 先做调用 ID、孤立进度、重复终态、旧格式和检查包解析回归。独立 JVM 已通过 12 项定向测试。
   使用真实解析器、配对、标记和脱敏代码，替代 Markdown 节点、代理名称和媒体等外围依赖。
   独立提取诊断索引逻辑复核旧格式，分别识别能力缺口、断言失败和历史覆盖未知。
2. 宿主脚本测试覆盖嵌套和禁用标签、焦点、一次激活、重复测高与保存失败。
   `tools/example_packages/fixtures/math-viz-widget.html` 可单独打开。应用不内置特定页面业务。
3. 合并前在完整工程执行 `./gradlew :app:assembleDebug --no-daemon --console=plain` 和
   `./gradlew :app:testDebugUnitTest --tests '*ToolCallPairingResolverTest' --tests '*SmokeAssessmentTest' --tests '*ConversationAuditMarkdownRendererTest' --tests '*VisualAnswerInteractionTest'`。
   本次 Gradle 9.9.2 分发下载受网络限制，尚未编译 Android 工程。Kotlin 语法解析不替代构建。
4. 真机验收包括 240/390 px、深浅主题、200% 字号、TalkBack、快速纵滑取消缩放、旋转、
   进入全屏及返回 20 次、源代码折返与后台恢复。检查 180→360→180 高度回报、长内容夹取与单实例释放。
   对照原始结果确认复制内容完整，工具失败计数独立，原记录不变。设备结果待补。

## 2026-12-19 对话回执的失败结算

基线 `main@3dcb5ec0432ec0bd3611b2d22a27c244530ad0a5`，分支 `codex/android-reliability-20261219`。状态为 `verification_pending`。

追踪普通发送和重新生成共用的准入锁。模拟运行时绑定抛错、回执等待者同步续发、旧回合取消迟到，检查每个等待者都能结束、原始异常传回提交者、不同对话互不阻塞。

不改变产品版本、存储格式、依赖或模块划分。按专项运行定向回归，最后串行构建 Debug；现场按下列步骤复核。

### 方案二 · 让绑定失败的对话也能结束等待

源码相对 `apps/android/src/main/java/com/kiyori/platform/services/core/`。参见 [AI 执行契约](../../doc-src/contracts/ai_execution.md)。

- 普通发送在 `MessageProcessingDelegate.kt` L1100 绑定运行时，单条重新生成在 L2779 复用准入槽。读取方可在绑定结束前通过 `activeReceipt` 取得已发布的回执，这项无锁读取避免与子智能体的锁形成循环等待。
- 基线中 `ChatTurnSubmission.kt` 的 `tryAdmit` 在绑定抛错后直接清空槽并抛出。已经取得回执的观察者没有收到流、最终消息或终态。若绑定过程中同步完成并续发，旧异常还可能清空下一轮。
- 修复在 `tryAdmit` L84–114 按回执对象身份撤回。退出临界区后，通过已有 `completeTerminal` 结算尚未完成的流、不可变消息和错误终态。提交方继续收到原异常，观察方只看到固定启动错误。已成功完成的回执不能被重写。
- `beginCancellation` L117、`releaseIfMatches` L129 对不存在的会话直接返回。创建槽位只发生在准入路径。曾经受理过的会话仍保留递增序号，不回收后重置，以免旧取消请求命中新回合。

### 并发验收与交接

| 时序 | 必须满足的结果 |
| --- | --- |
| 绑定中取得回执，绑定随后抛错，终态回调立即续发 | 原提交收到同一异常，三项等待都结束，空流与空消息没有伪造回答，续发取得更大序号 |
| 绑定内同步释放 A 并受理 B，A 的绑定代码随后抛错 | A 保持原终态，B 仍占用槽位，使用 A 的序号停止或释放均失败 |
| 正常发送和重新生成同时到达，随后执行停止并保存部分正文 | 只受理一次，取消清理结束前不能进入新回合，历史与对应回执一致 |
| 另一线程在绑定期间读取回执 | 沿用 `Wave6SubagentHardeningTest` 的 ACT-09 线程闩测试，读取不等待绑定锁 |

新增两项回归，保留已有并发、部分回答和用量结算用例。建议在完整检出中执行下列命令。

```bash
./gradlew :app:testDebugUnitTest --tests 'com.kiyori.platform.services.core.MessageProcessingDelegateTest' --tests 'com.kiyori.runtime.extensions.plugins.subagent.Wave6SubagentHardeningTest' --tests 'com.kiyori.integration.http.Round2AuditVerificationTest' --tests 'com.kiyori.integration.http.Round3AuditVerificationTest' --no-daemon --console=plain
```

本轮静态核对了异常分支、回执身份与锁外通知顺序。Gradle 9.9.2 下载受限，JVM、Debug 和真实并发对话待验证。
未改动供应商请求、用量、历史表或模型路由。若出现卡住，先区分绑定前异常、已启动任务失败与取消接管，再对照对应回执的完成状态。回滚仅撤销本专项提交。

## 2026-11-24 负一屏、历史空分组与首页点击反馈

状态：`verification_pending`（实现、本机回归、最终构建与实包核验完成，设备现场待验）。
起点为干净 `main / e4ed172d18bec2338b3c9fffeeb4939f7db49ed0`。
用户授权本轮实现、验证、全部提交并推送 `origin/main`。

- 目标与范围：负一屏两个分区标题左缘一致；历史抽屉无悬浮搜题记录时不显示该文件夹；
  首页上方提示区在搜索和 AI 模式均取消灰色点击反馈。
- 非目标：不改变数据格式、聊天来源、导航目的地、依赖和版本；不操作设备或发布附件。
- 方案与依赖：复用现有页面内距、`historyFolderItems` 唯一可见分组投影和 Compose 点击语义；
  空专用来源组统一按实际成员出现，保留默认 AI 对话空组。提示区只移除 indication。
- 主动审查：核对分组搜索、角色范围、删除与折叠恢复、拖拽扁平序列，以及提示区与模式/工具按钮的命中边界。
  增加最后一条记录移除、三类来源一致性、搜索临时展开与角色范围的回归覆盖。
- 风险与回滚：空来源组不能再作为空拖拽目标，符合按历史显示的需求；默认组仍保留。
  基于本轮精确提交回滚，不更改用户数据。
- 计划与验收：定位 → 三处最小修复 → 历史分组定向回归与文档检查 → 串行 Debug 与实包审计 →
  精确暂存清单审查、提交推送与远端 ref 核对。设备目视和触控保持 `verification_pending`。

### 本轮验证

以下为 2026-11-24 本机证据：

- 定向 `:app:testDebugUnitTest`：`ChatHistoryPresentationTest` 18 项、`ChatHistoryGroupPolicyTest` 2 项、
  `KiyoriSoftwareHomeSearchTest` 10 项，共 30 项，0 失败、错误与跳过；BUILD SUCCESSFUL，1m53s。
  覆盖实际分组投影、默认空组、旧 null 记录、排序/拖拽约束，以及首页布局和导航目标。
- 主动审查未发现需要扩大范围的其他确定缺陷。搜索/删除后的空分组、折叠恢复与角色范围已补充回归，
  其余输入框模式切换、工具按钮和持久化路径保持既有实现。
- `check_documentation.py --base e4ed172d18bec2338b3c9fffeeb4939f7db49ed0`：615 文件、0 问题；
  `check_formal_readiness.py --repository . --require-main`：PASS；`git diff --check` 通过。
- 最终串行 `gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，1m22s，
  332 tasks（26 执行、306 up-to-date）；唯一 launcher 与脚本/播放器打包验证通过。
- `tools/android/audit_android.py`：PASS，身份、V2 签名、ZIP/ELF 16KB、JNI/DEX 与运行时内容核验通过。
  初次使用通用 Debug 证书锚点被审计拒绝；核对 Gradle 既有配置确认 Debug 沿用本机配置签名，
  从其 keystore 公共证书独立取得实际锚点后通过，未更改签名配置或放宽校验。
  报告为忽略的 `work/home-history-apk-audit.json`，`deviceVerified=false`。
- `tools/android/export_android.py`：身份、native 模式与稳定字节检查通过，旁车如实记录上述起点的 dirty 构建来源。
  APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，709860702 bytes，`com.kiyori / 0.1.0 / 1`；
  SHA-256：`ffd757e50cc9c3760257e2bd1e28f6cd4d4c9a5ca1727f6cd9c9bcad39966eee`。
- 本轮交付仅包含三处生产实现、一份历史回归测试及本专项/两个正式契约；
  `work/` 恢复记录、日志和审计报告不进入 Git，提交与远端同步以该增量提交及 `origin/main` 为准。
- 原生设备上的标题对齐、按压视觉和真实抽屉交互未运行，不以构建或宿主单测代替现场验收。

## 2026-11-24 对话弹窗、文本选择与阅读排版

状态：`verification_pending`（实现与本机验证完成，设备现场待验）。基线：干净
`main / 27632f77b22e407842977f8d523056d2e943c75f`。
用户授权完成本轮实现、验证、提交与推送 `origin/main`。

- 目标与范围：用户/AI 消息长按菜单采用页面背景，至少 48dp 的可增长行及选项分隔线；
  Agent/经典输入区及嵌套弹窗共享页面背景；选择文本只出现应用工具条，避让消息状态栏；
  默认 Cursor 正文字号、行距和段距适度增大。
- 非目标：不改变消息内容、模型请求、数据协议、字体偏好或依赖，不操作设备及发布附件。
- 方案：复用对话子树的 popup token 覆盖（含外层挂载的记忆/角色弹窗），保留全局其他表面；拦截新旧 Compose 选择菜单入口；
  用实际测量的状态栏范围排除工具条落点；静态与流式回复共用阅读基线。
  `@` / `/` 建议菜单清理失效的输入框透明/玻璃样式投影，统一为不透明 popup 表面，输入框本身不变。
- 风险与回滚：大字/短窗口菜单需滚动；状态栏坐标随滚动更新；仅按本轮精确差异回滚，不改用户数据。
- 阶段：定位、实现、针对性回归、文档检查、串行 Debug 与实包核验已完成；
  本轮交付使用精确候选提交及远端 ref 核对，设备验收单独保留。
- 验收：菜单顺序/禁用逻辑不变，工具条几何、大字布局和菜单抑制有定向回归；Debug APK 成功生成；
  真机的 OEM 选条、手柄拖动、键盘与视觉体验保持 `verification_pending`，不以宿主测试代替。

### 本机验证与产物

以下为 2026-11-24 本机证据，Python 使用项目 `.venv`，Gradle 和 APK 审计使用合同 JDK。

| 检查 | 结果与范围 |
| --- | --- |
| 定向回归 | `:app:testDebugUnitTest` 筛选四类：`ChatMessageTextSelectionTest` 12 项、`ChatOverlayLayoutTest` 2 项、`ChatTextSelectionInteractionTest` 2 项、`KiyoriSurfaceTokensTest` 3 项；最终 19 项通过，0 失败、错误、跳过 |
| 实际 Compose 交互 | API 35 宿主：非空长按选区、只读、系统菜单 provider 零调用、六个选项滚动点击、窄屏及两倍字体避让；实际截图已审阅 |
| 宿主测试边界 | Robolectric 的 Magnifier 没有真实 Surface，只替代放大镜窗口绘制，手势、选区及菜单仍走生产代码；不证明设备放大镜视觉效果 |
| 文档与正式准备 | `check_documentation.py --base 27632f77b22e407842977f8d523056d2e943c75f`：615 文件、0 问题；`check_formal_readiness.py --repository . --require-main`：PASS |
| 最终串行 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，1m49s，332 tasks |
| 实包独立审计 | `tools/android/audit_android.py`：PASS；用本机 keystore 公共证书独立取得签名锚点，验证身份、唯一 launcher、V2、ZIP/ELF 16KB、80 个 native 库、必要 JNI/DEX 与运行时内容 |
| 旁车 | `tools/android/export_android.py`：身份、native 模式和稳定字节通过；构建来自上述起点的 dirty 工作树，如实保留来源，不事后改标构建提交 |

产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，709860702 bytes；
身份保持 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`。
SHA-256：`2f562a681129fbdee8a48c0879ed90fe106b88f8705eff2500df5ea46a206ce2`。
审计报告为忽略的 `work/chat-overlay-apk-audit.json`，最终测试及构建日志为
`work/chat-overlay-tests-final-tree.log`、`work/chat-overlay-assemble-debug.log`。
没有安装设备或更新 Release 附件。

### 扩展架构审查

全仓 `check_architecture_boundaries.py --require-main --base 27632f77b22e407842977f8d523056d2e943c75f`
仍失败，18 项：13 项依赖问题、稳定标识计数、根组合快照、语义主题消费者和两项日志合同问题。
本轮将排版辅助归入 `design/theme`，只删除已退役 `MentionSuggestionPanelStyle` 的精确继承依赖记录，
没有新增宽泛豁免。使用起点 Git 源码快照运行同一 ownership 检查，起点/当前各 13 项，
归一化行号后新增与移除均为 0。其余差异的来源分别核对为未修改的根组合源码、未修改的
onboarding/日志消费者及本轮无增删的稳定标识；原有旧 logger 文件未改。
这些属于当前基线欠账，不把本轮交付写成全仓架构通过，也不扩展修复无关子系统。
原报告和起点比对证据在忽略的 `work/chat-overlay-architecture*.json` 与
`work/chat-overlay-other-baseline-evidence.json`。

## 2026-11-21 拍照工作台第二轮：浮球回原应用、像素对齐与答案排版

状态：`verification_pending`。起点 `34320b7d6`。代码、定向单元与构建验证见下方记录；
未连接 Android 设备，像素叠图与现场交互未运行。

- 目标：搜题球每搜完一题回到正在使用的应用；删除「深度解题」的「新」角标与「悬浮窗搜题」上方
  「双击问」；浮球截图框选页、拍照问 AI 提问页按参考图重排；答案/历史抽屉与浏览器「历史」「下载」
  抽屉同一宿主、标题栏与初始高度；拍题回答逐项解析并给出知识点与易错点；修复流式闪烁。
- 非目标：不实现图片工具胶囊（找同款等）、长按语音与 AI 生成的建议问题；不改历史 schema、
  模型配置或版本号。

### 根因核实

| 问题 | 根因 | 修复 |
| --- | --- | --- |
| 浮球搜题后回到 Kiyori 首页 | 截图 Intent 以 `NEW_TASK` 启动主任务中的 `PhotoWorkbenchActivity`，选屏页也无独立 affinity，系统把整个主任务拉到前台 | 新增 `PhotoFloatingWorkbenchActivity`（独立 `taskAffinity`、`singleTask`、不进最近任务，结束 `finishAndRemoveTask`）；选屏页改独立透明任务 |
| 框选页图片缩成窄条 | `wholeImageRect` 是未旋转原图尺寸，竖拍照片按横向 4:3 计算盒子（实机盒高约 304dp，图宽约 228dp） | 比例与初始框按 `rotatedDegrees` 换算（`photoDisplayAspectRatio`、`photoCropRectForDisplay`），框内用实际角度而非 `turns` |
| 答案文字持续闪烁 | 每段流把累积字符串交给 `MarkdownTextComposable`；静态渲染器 `remember(content)` 新建状态并以新 `rendererId` 重建画布、异步重解析全文 | 生成中改用 `toCharStream` + 流式渲染器，完成后共用同一渲染状态，再淡入分区排版 |
| 抽屉与浏览器不一致 | 答案抽屉传入 `.72f` 并使用 `KiyoriDrawerScaffold` 纯文字标题 | 统一为默认高度、`KiyoriAccentTheme`、`WebSessionDrawerHeader`；历史抽屉同步 |

### 逐页对照（参考图 1440×3104，1dp = 3.75px）

| 页面 | 参考量取 | 改动前实机 | 本轮实现 |
| --- | --- | --- | --- |
| 浮球框选：图片区 | x 49.7–334.4dp，y 56–669.6dp，等比居中 | 满屏铺图，按钮压在图上 | 区域 y 56dp 至距底 158dp，按比例居中 |
| 浮球框选：遮罩 | 框外白色压到 RGB 75 | 约 32% 黑 | `CROP_MASK_SCREEN` 约 71% 黑 |
| 浮球框选：提示 | 中心 y 630dp（图片内下部），14sp 粗体 | 叠在底部按钮行 | 图片底内 30dp |
| 浮球框选：按钮 | 返回 x 80dp、确认 x 192dp 外径 70dp、旋转 x 304dp，中心 y 741dp（距底 86.7dp） | 返回 x 71.5、旋转 x 312.5，紧贴图片 | 按参考坐标，距底 86.7dp |
| 浮球框选：关闭悬浮窗 | x 269–363dp，y 107.6–137.8dp | 右边距 13dp、97×31dp | 右边距 21dp、94.5×30dp |
| 拍题框选 | 图片顶 103dp 满宽 3:4，初始框 x 8%–92%、y 40%–70% | 竖拍图在横向盒内缩小，初始框偏移 | 比例与初始框按显示方向 |
| 拍照问 AI：结构 | 拍照后直接进提问页，右上裁剪图标中心 (352, 94)dp | 先框选，再进黑底输入页 | 直接进提问页，点裁剪图标才框选 |
| 拍照问 AI：图片 | y 123–635dp 满宽 | 居中缩小 | 顶 123dp，满宽 Fit |
| 拍照问 AI：胶囊 | 左 16.5dp、高 36dp，行距约 8.5dp，工具行底距图片底约 10dp | 横向 chip 行 | 两条建议问题 + 工具行 |
| 拍照问 AI：输入框 | y 651–704.6dp，左右 16.5dp，2dp 白描边，底色 RGB 40 | 52dp 深色胶囊 | 53.6dp、圆角 26.8dp、笔加星图标 |
| 拍照问 AI：底部 | 返回中心 x 74.5dp；确认实心圆直径 63dp、RGB 41,85,236，中心距输入框底 52.4dp | 无 | 按参考坐标，三键导航时整体上移 |

### 本轮本地验证

- 定向单元 `:app:testDebugUnitTest --tests com.kiyori.feature.camera.PhotoQuestionPresentationTest`：
  2026-11-21 退出 0，26 项通过、0 失败、0 跳过（新增逐项解析/知识点/易错点解析、旧格式兼容、
  逐项解析回退、粗体答案前缀、显示比例与初始框坐标换算共 7 项）。
- 文档检查 `check_documentation.py --base 34320b7d6`：610 个文件、0 个问题；`git diff --check` 通过。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：2026-11-21 退出 0，3 分 21 秒，
  332 项任务（30 项执行、302 项最新）。产物 `build/android/app/outputs/apk/debug/app-debug.apk`
  695366778 字节，23:18:18（Asia/Shanghai）生成，SHA-256：
  `952b77fe91e6094aab4f027af0f3c09257f721a1c72bf4913e89d9bf86a6668c`。合并清单含
  `PhotoFloatingWorkbenchActivity`（`:photo_floating`）与选屏页 `:photo_screen_permission` 任务亲和性。
- 未连接设备：任务栈（`adb shell dumpsys activity activities`）、参考图叠图、流式无闪烁、
  键盘与旋转、TalkBack/大字体/深色模式均为 `verification_pending`。

### 自查补充

- 浮球多次搜题：每题新建独立任务，ViewModel 状态不跨题；工作台可见时隐藏球，结束后球恢复。
- 拍照问 AI 的待发送图可能就是源图：框选、重新框选与替换时不删除源图，页面结束时统一清理。
- 生成中贴底跟随，用户上滑阅读时不抢滚动；键盘弹出时隐藏复制行，抽屉锚点由共享宿主抬高。
- TalkBack：分区标题标记为 heading，选项卡片合并朗读并标出「本题答案」；颜色使用语义色，
  深色模式自动换色。

## 2026-11-21 拍照工作台参考相机界面还原与裁剪崩溃修复

状态：`verification_pending`。界面还原、悬浮球统一、裁剪崩溃修复与缓存清理已实现并通过本地
编译/单元/构建检查；未连接 Android 设备，像素比对与现场交互未运行。

- 目标：首页相机图标与 AI「+」→「拍照」打开的工作台按用户提供的参考相机截图还原取景、框选、
  浮球截图框选、拍题结果与问 AI 输入页；品牌词替换为「Kiyori相机」「拍照问AI」。
  只有拍题、拍照问 AI 接入真实流程；其余九种模式正常取景，按钮、chip、分段只切换选中态。
- 崩溃根因：`PhotoCropEditor` 以 `Uri.fromFile` 作为裁剪输出，裁剪库
  `BitmapUtils.validateOutputUri` 只接受 `content://`，抛出 `SecurityException`。
  修复为本应用 FileProvider 缓存 URI，并以 `RESIZE_INSIDE` 限制 2048×2048、质量 92。
- 悬浮球改为复用浏览器最小化球组件与关闭策略：40dp、长按右上角叉号、点叉号关闭；
  删除颜色 extra 与旧的整页说明，未授权悬浮窗时先弹窗说明再跳转系统设置。
- 自查修复：入口改为直接启动 Activity，避免重组/重建重复打开；中间图（相机原片、浮球截图、
  导入副本、裁剪输出）按前缀与缓存根目录识别并及时删除；黑底页面使用浅色系统栏图标；
  拍摄中忽略重复点击；旋转次数随状态保存，重建后恢复方向；自绘控件补充无障碍描述。
- 非目标：不实现其余九种模式的业务、不改历史 schema、模型配置或版本号。

### 本轮本地验证

- 定向单元 `:app:testDebugUnitTest --tests com.kiyori.feature.camera.PhotoQuestionPresentationTest`：
  2026-11-21 退出 0，19 项通过、0 失败、0 跳过（新增缓存归属判定 5 项、模式顺序与接线 1 项、
  模式默认选中项 1 项）。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：2026-11-21 退出 0，1 分 49 秒，
  332 项任务（26 项执行、306 项最新）。产物 `build/android/app/outputs/apk/debug/app-debug.apk`
  695366778 字节，22:01:53（Asia/Shanghai）生成，SHA-256：
  `b8c47c38199734cea607df404cc8f51b8f08ea27f6c5cbf39d361fadce9ec00c`。
- 文档检查 `check_documentation.py --base dbaeb3c81`：610 个文件、0 个问题；`git diff --check` 通过。
- 未连接设备（`adb devices` 为空）：参考截图像素比对、相机/裁剪/悬浮球现场交互均为
  `verification_pending`，不以构建或单元结果代替。

### 现场验收清单（本轮新增）

- 与参考截图逐页对比：取景各模式、框选页、浮球截图框选页、拍题结果页、问 AI 输入页。
- 拍照/相册→框选→确认不再崩溃，输出不超过 2048 边长；旋转后框选与比例正确。
- 悬浮球 40dp 外观、拖动、长按叉号、3 秒自动隐藏、点叉号关闭；无悬浮窗权限时的说明与跳转。
- 相机权限首次申请、拒绝后的「去开启」、手电筒、证件照翻转镜头；TalkBack 读出自绘按钮。

## 2026-11-21 拍题与拍照问 AI 真实功能

状态：`verification_pending`。两项真实功能实现和本地验证已完成，设备相机、跨应用授权与浮球、
真实模型响应及视觉验收待现场验证；前一阶段 UI 证据不能证明这些真实业务已验收。

- 目标：相机实时预览、相册导入、真实自由裁剪与旋转；直接拍题、跨应用悬浮截图搜题、
  拍照问 AI 与追问；真实模型结果、题型排版、复制与原聊天历史闭环。
- 复用 CameraX、已有裁剪库、`ChatServiceCore(LOCAL_ONLY)`、`ChatHistoryManager` 和共享抽屉。
  新非导出 Activity 承载相机与跨应用截图的返回；专用悬浮服务只持有窗口和本次屏幕授权。
- 不实现其余九项工具，不改模型配置、版本策略或历史 schema，不提交推送、不安装设备。
- 阶段：取图/裁剪与生命周期 → 聊天请求及持久历史 → 题型与追问 UI → 系统浮窗与撤销 →
  定向行为验证、文档检查、串行 Debug 构建及 APK 核验。
- 风险：Android 授权取消与撤销、单次 projection token、旋转尺寸、异步回调离开竞态、
  请求取消/失败与历史一致性。每次授权只创建一个虚拟屏，停止时释放窗口/图像/投影。
- 回滚边界：仅撤回本专项精确差异，保留前轮和其他用户工作；现场验收保持独立证据。

### 实现与验收边界

- CameraX 实拍/相册临时 URI 接收、真实自由裁剪/旋转、选区预览和确认发送已接线。
  AI 两种输入布局传递实际 chatId，拍照问 AI 保留原上下文；未提供会话时按来源创建会话。
- 实际请求、图片池、用量、持久消息和审计均复用原 owner。题型请求与结果分区、明确选项强调、
  逐空答案、分步解析、定义/条件、Markdown/LaTeX、复制和追问已接线。
- 浮球使用真实 overlay 与 mediaProjection 前台服务；系统选择器拥有应用/全屏授权。
  显式点球才取图，先隐藏球再截屏，进入本应用前保存画面；授权撤销、长按和通知可停止。
- 捕获管理器持续消费帧队列，仅持有最新原始帧，避免缓冲堵塞后误取旧页面；旋转原地 resize。
  RGBA 逐行移除 padding，兼容末行无 padding，避免返回已回收 Bitmap；各资源独立释放。
- 历史真实终态直接读取原审计仓储，不把失败/取消后的部分文本排版为已完成答案。
  追问草稿在原消息 owner 保存新用户消息后才清空；初始化/预检失败保留草稿。

### 本地验证

- 最终定向命令 `:app:testDebugUnitTest` 选择 `PhotoQuestionPresentationTest`、
  `ProjectionImageBitmapTest`、`ChatUtilsThinkingTest`：19 项通过、0 失败、0 跳过；
  2026-11-21 命令退出 0，5 分 17 秒。包括题型/复制/终态及逐空多行公式 12、
  Robolectric RGBA 像素回归 3、思考内容过滤 4。之前 13/17 项轮次也通过；
  不以主机像素检查代替设备录屏验证。
- 第一轮编译因裁剪回调 `Exception?` 传给非空日志参数失败，已修复；下一轮编译与上述检查通过。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：2026-11-21 退出 0，
  5 分 35 秒，332 项任务（28 项执行、304 项最新）；唯一启动器、脚本代理和播放器打包校验通过。
- 实际产物 `build/android/app/outputs/apk/debug/app-debug.apk`：695366778 字节，
  2026-11-21 18:22:21（Asia/Shanghai）生成。SHA-256：
  `2a697e1039544c1efcc1667e3a9a29bd82c4b796df32ae53ec6c546bc0b27250`。
  `aapt2` 核对 `com.kiyori / 0.1.0 / 1`、minSdk 26、targetSdk 36、arm64-v8a；
  新增两个 Activity 与悬浮服务均非导出，服务类型包含 `specialUse|mediaProjection`。
- 文档检查：610 个文件、0 个问题；`git diff --check` 通过。无依赖升级、schema 迁移、
  提交、推送或设备安装；基线仍为 `main@dbaeb3c81d9ae14e890c7d148a43825ec2c9d3da`。

### 现场验收清单

- 相机权限拒绝/设置返回、前后镜头、补光、对焦缩放；相册、EXIF、真实裁剪与旋转；
  选择/填空/解答/名词解释、公式与表格、复制、失败重试及连续追问，验证原 AI 会话上下文。
- 悬浮球首次系统选屏与再次截图，单应用/全屏、取消、授权撤销、系统旋转、长按和通知停止；
  历史默认分组、重开与实际终态，确认不捕获工作台自身或旧帧。
- 深浅色、大字体、横竖屏、短屏与键盘展开的抽屉/复制/追问排版、TalkBack。
  以上及真实模型响应均未运行，不以本地构建、单元或主机像素检查代替现场证据。

## 2026-11-21 拍照工作台与双模式拍题 UI

以下为追加完整功能要求之前的 UI 阶段记录；其中演示路径及未接入说明已由上方真实功能实现替代。

状态：`verification_pending`。本轮可交互 UI 框架和本地构建已完成，真实相机取景、图片裁剪输出、
系统浮窗、屏幕捕获与 AI 解题不属于本轮交付。设备视觉与手势验收保持 `verification_pending`。
基线为干净的 `main@dbaeb3c81d9ae14e890c7d148a43825ec2c9d3da`；未授权提交、推送或设备操作。

### 目标、设计与边界

- 首页搜索框拍照直接打开工作台，关闭回首页；AI 加号的两种附件布局与外部拍照 quick action
  进入相同工作台。原系统拍照附件能力保留在 AI 入口的「拍照问AI」内。
- 参考用户提供的相机、框题与截图页面结构，继承 Kiyori 主题、形状和共享三态底部抽屉。
  不引入依赖，不调整版本、权限、Manifest、模型或存储格式。
- 下方横向工具依次为翻译、批改、拍题、拍照问AI、扫描文件、扫描试卷、转Office、提取文字、
  证件照、图片处理、扫码计数；默认拍题，其余保留可切换的 UI 入口与待接入说明。
- 直接拍题以显式示例演练框题：上下拖动位置、滑块调整高度、重新取图、查看示例解析。
  当前框选不会生成实际裁剪图片，样例不来自相机、相册或屏幕。
- 悬浮搜题以应用内可拖动搜题球演示首次选择来源、再次取图进入搜索页、框题和答案流程。
  应用页面/手机全屏为授权流程示意，不伪造系统选择器，不申请权限、不运行服务。
- 答案抽屉复用 `KiyoriModalBottomDrawer` 与 `KiyoriDrawerScaffold`：固定标题和复制操作，
  正文独立滚动；支持选择题选项强调、逐空答案、分步解答、名词定义与条件辨析、解析折叠。
  「复制答案」与「复制含解析」写入剪贴板，其余真实业务操作留待接入。
- 历史在无同名真实分组且未搜索时预留「悬浮搜题」空分组；不创建空聊天、不持久化演示内容。
  未来真实搜题沿用现有聊天仓储的 `group`，禁止建立第二历史存储。

### 实施计划与风险

1. 入口与共享工作台：`KiyoriSoftwareHome`、`AttachmentSelector`。
2. 页面状态、取景/框题演示、悬浮搜题流程与题型结果：`feature/camera`。
3. 原历史选择器中的空分组投影；同步 AI 交互和应用壳契约。
4. 审阅返回、取消、短屏滚动与示例隔离；串行构建 Debug APK 并核验产物。

风险主要是 Dialog/Popup 的返回交接、抽屉滚动与短屏/大字体布局；真实系统授权与跨应用
生命周期单列后续验收。回滚仅撤回本轮精确文件差异，保留其他工作，不重置仓库。

### 验证记录

- 静态差异与入口调用链审阅、`git diff --check`：通过。
- `check_documentation.py --repository . --base dbaeb3c81d9ae14e890c7d148a43825ec2c9d3da`：
  610 个文件、0 个问题，最终记录回填后复查同样通过。
- `:app:assembleDebug --no-daemon --console=plain`：最终通过，4 分 56 秒，
  332 项任务（30 项执行、302 项最新），包含唯一启动器、脚本代理和播放器打包校验。
  中途调整新页面 Slider 重载时因固定依赖不接受 `valueRange` 命名参数而编译失败；
  已按本地 AAR 实际签名改用 `SliderState` 的参数顺序并通过最终构建，未升级依赖或抑制检查。
- 实际产物 `build/android/app/outputs/apk/debug/app-debug.apk`：695366778 字节；
  `aapt2 dump badging` 核对 `com.kiyori / 0.1.0 / 1`、minSdk 26、targetSdk 36、arm64-v8a。
  2026-11-21 SHA-256：`e7db3a8a04f8c630b4868ceb256d90d9ef07a345cd90fc82b07a650a08c374e6`。
- 真机、TalkBack、深浅色、大字体、旋转、跨应用搜题：未运行；真实取图、系统浮窗、
  屏幕捕获和 AI 解题尚未接入。
- 下一步：完成本地验证后按参考图进行设备 UI 验收，再单独接入取图、裁剪输出、MediaProjection、
  悬浮服务、模型请求与原聊天历史写入。

## 2026-09-23 长按朗读与文档工作台一致的连续出声

基线 `main@264c75ff357f94e742da96b119ba32d9978ca0dd`，起始工作区干净。
本轮授权：分析、实现、本地验证；未提交、未推送，未操作设备。
状态：实现与本地验证完成，真机与真实语音引擎的听感验收保持 `verification_pending`。

### 需求与根因

用户要求：AI 对话长按消息后的朗读，要与文档工作台 TXT/小说阅读一致地连续朗读，
不能再“读完一句停两秒”。

根因在调用侧而非引擎：`ChatViewModel.speakMessage` 原实现把整条消息切句后**逐句串行**执行
`VoiceService.speak()`。HTTP/本地推理引擎的 `speak()` 直到这一句**真正播完**才返回，于是
后一句的**合成请求要等前一句播完才发出**，一次网络往返加合成耗时直接落在句间，表现为固定停顿。
文档工作台朗读不受影响，因为它提前提交了后续两句。

### 方案与影响面

| 范围 | 方案 | 验收 |
| --- | --- | --- |
| 能力契约 | 新增 `api/voice/QueuedSpeechService.kt`：以 `enqueueSentence()` 声明「按序提交、句柄在真正播完时完成」；不满足语义的引擎不实现 | 编译期接线、源码审阅 |
| 有界预取 | 新增 `BoundedSpeechPrefetch`（窗口 3）：提交与等待分离，窗口内后续句先提交，再按原顺序回收 | 5 项 JVM 测试，含「首句未播完时窗口已全部提交」 |
| 调用点 | `ChatViewModel.speakMessage` 仅对「整条消息朗读」（`interrupt=true`，该 Job 独占播放）且实现契约的服务走预取；自动朗读的流式分段会并发创建多个朗读 Job，继续逐句提交以免并发争抢播放顺序；其余保持逐句 `speak()` | 定向回归、源码审阅 |
| 引擎接线 | HTTP 队列（含 Doubao/MiniMax/MiMo）与 SiliconFlow、VITS 实现契约；Doubao/MiniMax/MiMo 在提交前刷新配置，保证 `voice`/`cluster` 占位符被替换 | 定向回归 |
| 失败路径 | 预取后某句未播放时显式 `stop()` 引擎并提示；不调用 `stopSpeaking()`，避免取消当前 Job 导致提示被吞 | 源码审阅 |

非目标：不改 `VoiceService` 既有 `speak()` 语义、不改文档工作台朗读实现、不改浮窗朗读、
不新增依赖、不改持久化格式。

### 自动验证

- 定向 JVM 回归：463 项、0 失败、0 错误、1 跳过（`--tests api.voice.*`、
  `SpeechLogPrivacyTest`、`ui.features.documents.*`、`TtsSegmenterTest`）；其中新增
  `BoundedSpeechPrefetchTest` 5 项。
- `:app:compileDebugKotlin` 通过。
- `check_architecture_boundaries.py` 仍失败，失败项为基线已有漂移（ARCH040 `DocumentViewerShell.kt`
  的 `KiyoriBrowserTheme` 消费快照、ARCH041 语义颜色快照），本轮未新增
  `com.kiyori.design.theme` 引用，未扩大范围修复。
- 设备层未运行：句间真实听感、暂停/恢复断点、跨引擎（系统 TTS 与各 HTTP 服务）验收
  保持 `verification_pending`。

## 2026-09-19 历史抽屉操作与状态一致性

基线 `main@55879830d058f5858ded05dbeeb67522dda5c72f`，起始工作区干净。
本轮授权：分析、实现、本地验证、提交并推送 main；不安装或操作设备。
状态：实现与本地验证完成，触控、读屏、IME、深浅色和大字体现场验收保持 `verification_pending`。

### 方案与验收矩阵

| 范围 | 源码发现与最佳适配方案 | 验收证据 |
| --- | --- | --- |
| 八项操作 | 固定为编辑标题、锁定对话、置顶、置底、上移、下移、对话详情、删除对话；锁定/置顶态显示反向动作；沿用共享底部抽屉，退出动画完成后交接弹窗 | 源码审阅、构建；设备验证菜单滚动与弹层交接 |
| 密度与配色 | 操作行最小 48dp，缩减上下留白与重复说明；图标复用语义色，正文保持主题文字色，禁用态降对比，删除保持危险色 | 主题/共享组件回归，深浅色和大字体待验收 |
| 排序 | 原菜单按原始列表相邻项移动，与分组投影不同；改为当前文件夹、角色显示桶和置顶分区内排序。上/下移按搜索可见邻居，置底到该桶完整列表末尾；不隐式取消置顶、不改角色绑定 | 纯策略与真实仓储排序函数联合回归，覆盖隐藏项、边界、绑定与过期快照 |
| 异步操作 | 锁定/置顶原回调没有异常处理；保持面板到持久化完成，失败保留重试，防重复点击，目标失效禁操作 | 代码错误路径审阅、Debug 构建 |
| 详情 | 复用当前会话的审计详情 owner；先等待目标会话切换，再加载详情并验证会话身份与面板代次；失败保持历史入口 | 切换/详情调用链审阅，设备跨会话详情待验收 |
| 搜索与折叠 | 搜索命中会被持久折叠状态隐藏；搜索时临时展开，不覆盖原折叠偏好。取消的旧搜索不能结束新搜索的加载态；分组键采用无歧义编码 | 策略回归，搜索与清空恢复现场验收 |
| 可达性与手势 | 原 pointerInput 只以 ID 为键，捕获旧快照且缺少语义点击；改为 combinedClickable。更多与拖柄保留独立点击区；锁定对话禁删除侧滑，排序提交时禁侧滑冲突；快滚区与更多按钮避让，边界按真实可滚动状态判定 | 源码审阅与构建，TalkBack/触控待验收 |
| 列表性能与信息 | 父聊天索引按列表构建，避免逐行遍历；当前/锁定/置顶/生成状态进入读屏描述；分组最新名称优先实时来源 | 本地验证，长列表现场性能待验收 |

非目标：不改变存储格式、协议、全局导航或其他页面；不引入新仓储或自动降级。
参考 `Operit@f323d6c50fa661837fad06d4618462861779b562` 的 `ChatHistorySelector.kt`，
保留 Material 排版、形状与图标语义；菜单顺序、密度、颜色和错误反馈按当前用户要求与 Kiyori 契约调整。
风险：过滤与分组排序必须保留完整数据库中隐藏项；详情不能打开原会话或被迟到请求覆盖。
回滚点为本轮独立提交，只回退精确变更，不重置工作区。

计划：先实现菜单和纯排序策略，再修复搜索/折叠/可达性及详情调用链，最后串行执行相关 JVM 回归、
Debug 构建、文档与架构检查，审计候选树后提交推送并核对本地/跟踪/远端 ref。

### 实现复核

- 本次历史交付菜单高度曾设为 85%；2026-09-19 后续用户反馈后恢复共享初始高度，见[底部抽屉返回与工具箱布局统一](../kiyori_product_shell/index.md#2026-09-19-底部抽屉返回与工具箱布局统一)。行高最小 48dp、上下内边距 4dp，八项顺序保持不变。
- 目标失效、保存失败、连续点击、关闭动画交接都有明确状态；锁定/置顶的 DAO 返回受影响行数，零行更新明确失败。排序只用原 Room 事务，不写第二份状态。
- 详情复用同一 ViewModel 的加载与分页；切换前固定面板代次，异步完成时再次核对。不会将顶栏的 toggle 当作历史“打开详情”。
- 搜索临时展开；碰撞安全的分组键替换旧歧义键，旧版本已保存的文件夹折叠项会重新展开一次，角色折叠与对话数据保持原值。实时角色群组名称优先于旧查找缓存。
- 拖拽限制置顶边界和无归属位置，搜索期间使用菜单排序；读屏支持点击/长按、选中、锁定、置顶和生成状态。相对时间跨年刷新，删除确认移除重复警告。
- 新增 8 项文案覆盖中文与 en/es/id/ko/ms/pt-rBR；移除两项已失去引用的旧说明。新增语义色消费者的精确快照与计数同步，未改变色板或放宽规则。

### 自动验证

- 定向 JVM 回归：64 项、0 失败、0 错误、0 跳过；其中 `ChatHistoryPresentationTest` 12 项覆盖隐藏排序、分组/角色/置顶边界、删除目标、旧快照、键冲突与搜索折叠。另覆盖原排序、元数据、分组、共享抽屉与主题。
- 完整 `check_architecture_boundaries.py --repository .` PASS；语义色检查器两个定向单元测试 PASS。
- `check_formal_readiness.py --repository . --require-main` PASS；文档结构与精确差异审阅继续在提交前复核。
- 最终 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` PASS（1m57s，239 tasks）。2026-09-19 13:14（Asia/Shanghai）产物 `apps/android/build/outputs/apk/debug/app-debug.apk`，583,685,083 bytes，SHA-256 `081a267c14ad269585a443bd084b343f5ac8837f4f57a9def7d2e0b4efd14658`。元数据 `com.kiyori / 45 / 0.1.0 / debug`，APK v2 签名验证通过，ripgrep 与 shell launcher 存在，无 `libsudo.so`。
- `check_documentation.py --base 55879830d058f5858ded05dbeeb67522dda5c72f`：537 文件、0 问题；七种资源 XML 验证通过。候选树、新鲜克隆与远端 ref 在最终交付时单独核验，不以工作区检查代替。
- 设备层未运行：窄屏/大字体、深浅色、TalkBack、IME、侧滑/拖拽/快滚、详情切换与真实持久化交互保持 `verification_pending`。本轮未运行全量 Lint、Release 或远端 CI；没有修改发布或设备状态。

## 2026-09-15 对话历史入口图标与左侧抽屉现代化

本轮基线 `main@bed6fa794`，工作区干净，用户要求实现后提交推送。
状态：实现与本地验证完成，真机现场验收 `verification_pending`（当前环境无可用设备或模拟器）。
范围限定在 AI 对话顶栏下方那一行的“对话历史”入口，以及它打开的左侧抽屉；顶栏高度、消息区、
悬浮小窗与 `FloatingChatWindowScreen` 的同名入口不在本轮改动内。

| 阶段 | 方案与影响面 | 验收 |
| --- | --- | --- |
| 入口图标 | `ChatHeader` 的会话入口由 `Icons.Rounded.Forum` 填充图标改为 `Icons.Outlined.Forum` 线性轮廓，语义色由 ORANGE 改为 BLUE；保留主题自定义色覆盖、32dp 触摸目标与 `KIYORI_SECONDARY_BAR_VERTICAL_PADDING_DP` | 栏高与两种运行任务态（普通 / `runningTaskCount >= 2` 计数徽标）均不变 |
| 抽屉外形与动效 | 面板宽度改用共享 `calculateKiyoriDrawerWidthDp`，表面改为不透明 `surfaceContainerLow` + 16dp 末端圆角；遮罩改用 `colorScheme.scrim` 与 `KiyoriSurfaceTokens.modalScrimAlpha`，补无障碍语义；滑入容器只包裹面板本身 | 窄屏/平板宽度、深浅色遮罩、进出动画偏移 |
| 交互与逻辑 | 系统返回先收起抽屉；搜索常驻并可一键清空；条目与分组新增显式“更多”入口；条目操作、分组管理、分组删除与历史设置统一到共享底部抽屉 | 返回优先级、搜索过滤可见性、键盘操作、读屏朗读 |
| 信息密度 | 条目补相对更新时间与分支来源，选中态改用 `secondaryContainer`；空列表、无结果与搜索中各自有占位与下一步动作 | 长标题截断、置顶/锁定/流式指示、三种占位状态 |
| 交付 | 新增 17 条文案并补齐 en/es/id/ko/ms/pt-rBR 六种翻译，修订 `chat_history_empty_hint` 描述行，移除失去引用的 `swipe_hint` / `long_press_manage` | 串行 Debug APK、架构与正式准备检查、精确差异审查 |

非目标：不改顶栏高度与结构、不改对话数据模型或仓储、不新增第二份历史状态所有者、
不引入 Material `ModalBottomSheet`（共享抽屉迁移契约禁止）、不改悬浮小窗与浮动窗口入口。

### 已确认缺陷与处理

| 证据入口 | 原问题 | 本轮处理 |
| --- | --- | --- |
| `ChatHistorySelector` 搜索开关 | 折叠搜索框不清空 `searchQuery`，列表继续被一个界面上看不见的条件过滤 | 搜索常驻，尾部清除按钮同时收起键盘；过滤口径写进标题下的计数行 |
| 同上，搜索图标 | 展开态用 `SearchOff`（“停用搜索”）表达“收起”，清除按钮同样用 `SearchOff` | 收起与清除统一为 `Icons.Outlined.Close` |
| 同上，空状态 | `searchFailed` 为真时空状态被整体跳过，正文搜索失败且无标题命中会得到一块全空列表 | 空列表、无结果、搜索中三态各自渲染，失败提示回到输入框的 `supportingText` |
| 同上，`selectionError` | 切换失败只渲染一行常驻文案，没有关闭入口，也无法判断重试是否已成功 | 改为可关闭的错误条，与排序失败共用同一版式 |
| 同上，条目与分组操作 | 条目操作与分组管理只有长按一个入口，分组还把“(长按管理)”写进标题占用宽度 | 两处都新增显式“更多”按钮，长按保留；移除标题内联提示与 `has_long_pressed_group` 状态 |
| 同上，锁定对话删除 | 锁定对话在操作菜单里仍可点“删除”，点完才用 Toast 解释失败 | 该行禁用并在行内说明原因，冲突在点击前可见 |
| 同上，设置弹窗 | 选项即时生效，关闭按钮却写作“取消”，与实际行为相反；三个显示模式没有单选语义 | 按钮改为“完成”，显示模式改为 `Role.RadioButton` 可选行，开关行整行 `Role.Switch` |
| `ChatScreenContent.ChatHistorySelectorPanel` | 面板宽度硬编码 280dp，与文件存储抽屉共享的宽度几何不一致；`surface` 叠 0.95 alpha 导致列表透出下层内容 | 改用 `calculateKiyoriDrawerWidthDp` 与不透明 `surfaceContainerLow` |
| `AIChatScreen` 抽屉层 | 滑入容器 `matchParentSize()`，`initialOffsetX = { -it }` 按整屏宽计算，面板要等动画走完大半才进入视野 | 动画容器只包裹面板，偏移按面板自身宽度计算，并补 fade |
| 同上 | 系统返回不收起抽屉，遮罩没有无障碍名称，遮罩色写死 `Color.Black` 0.3 | 新增 `BackHandler`，遮罩补 `Role.Button` 与语义名称，改用主题 `scrim` 与共享 alpha |
| 条目侧滑 | 条目容器一度设为透明会让侧滑时的删除/编辑背景透过正文 | 未选中沿用抽屉底色的不透明表面，保持“无卡片”观感 |
| 条目信息 | 列表只有标题，没有任何时间线索，长列表只能靠标题回忆顺序 | 复用既有 `time_*` 文案，一周内相对时间、更早用数字日期；一分钟一次的时钟仅在抽屉可见时运行 |

`chatHistoriesFlow` 的条目不加载消息正文，所以时间只取 `updatedAt`，不展示消息条数。
排序、分组、绑定与置顶桶的既有规则未改动；置顶边界仍禁止跨桶移动，只是把原因写进了操作行。

### 自动验证与待验收

- `./gradlew.bat :app:assembleDebug :app:lintDebug --no-daemon --console=plain`：`assembleDebug`
  与单一 Launcher 校验通过，产物 `apps/android/build/outputs/apk/debug/app-debug.apk`，
  2026-09-15 22:19 生成，487,160,175 bytes，
  SHA-256 `96B6C435D518FB765EBF0FDE2FFAE9EB61AA266FF7E767D1BCE08FCF2CD39E45`。
- `lintDebug` 报 150 errors、110 warnings、2 hints。本轮改动的四个 Kotlin 文件与全部新增
  `chat_history_*` 文案在报告中零命中；150 个 error 全部来自上一提交的
  `values/memory_library.xml`（148 条）与 `values/strings.xml` 的
  `toolreg_append_diary_desc`、`memory_error_append_diary`，属于既有 `MissingTranslation`。
  过程中把英文计数文案改成数字结尾（"1 conversations" 本身不成立），消除 `PluralsCandidate`；
  面板宽度改用 `LocalWindowInfo.containerSize` 消除 `ConfigurationScreenWidthHeight`；
  时钟状态改 `mutableLongStateOf` 消除 `AutoboxingStateCreation`；删除本轮改动后不再引用的
  `swipe_hint` 与 `long_press_manage` 六语言条目，避免留下新的 `UnusedResources`。
- `./gradlew.bat :app:testDebugUnitTest --tests "com.ai.assistance.operit.ui.components.*"
  --tests "com.kiyori.design.theme.*"` 通过，含共享底部抽屉迁移契约与语义色契约。
- `python -B ci/script/check_formal_readiness.py --repository . --require-main` PASS；
  `python -B ci/script/check_documentation.py --base bed6fa794` 525 文件 0 问题。
- `python -B ci/script/check_architecture_boundaries.py --repository .` 仍报 ARCH009/ARCH010
  （`apps/android/objectbox-models/default.json`）与 ARCH041（`KiyoriToolbarAction.kt` 语义色消费者）两项。
  已用 `HEAD` 的独立 worktree 复跑，同样失败且内容一致，属于本轮之前就存在的快照漂移，
  与本轮差异无关；本轮没有新增语义色消费者，也没有触碰 ObjectBox 模型。
- `verification_pending`：真机窄屏与大字体下的抽屉排版、深浅色遮罩与选中态对比、读屏朗读顺序、
  侧滑与拖拽重排的手势冲突、键盘弹出时的搜索框可见性。当前环境未连接设备或模拟器，
  未安装 APK，未执行真实对话切换、删除或分组操作。

## 2026-09-14 对话统计、缓存与调用稳定性升级

本轮基线 `main@1576b3457d06d1f35ad8f0c7a23895389342181d`，工作区干净，用户授权修复后提交推送。
状态：本轮实现与本地验证完成，现场验收 `verification_pending`。继续复用 Provider 用量、
TokenStatisticsDelegate、共享模态抽屉和应用代理所有者。

| 阶段 | 方案与影响面 | 验收 |
| --- | --- | --- |
| 计量正确性 | OpenAI/DeepSeek 字段严格解析，排除异常缓存样本，饱和聚合；保留存储兼容 | 缺失、零值、错类型、溢出、命中/未命中矛盾和多请求回归 |
| 缓存请求 | 核对 Codex 公开请求构造、稳定历史与工具排序；Chat 请求用量尾块；官方新模型稳定前缀断点 | 请求 JSON、显式配置优先、兼容端点不注入未证实扩展 |
| 面板与性能 | 缓存读取率和可计量分母、覆盖提示、当前/最近请求计时、层级和自适应排版、摘要 | 格式化和计时回归，资源检查、Debug APK；设备排版待验收 |
| 稳定性 | 核对 SSE 终态、工具身份闭合、未知提交禁重发、代理生命周期；修复本轮可复现缺陷 | 故障注入与取消回归，不以自动重试掩盖失败 |
| 交付 | 更新 AI 契约与使用说明，审查精确差异和候选提交 | 必要自动检查、串行 Debug APK、新鲜克隆、本地与远端 ref |

非目标：改端点/凭据、安装或操作设备、切换模型或代理节点、引入第二统计存储、承诺固定命中率。
风险：中转站 usage 字段与缓存策略不一定等同官方；历史累计无法反推出逐请求细分；UI 与真实服务性能
须分别验收。回滚按本轮精确提交差异执行，不重置已有工作。

公开依据（2026-09-14 实际读取）：[OpenAI Prompt caching](https://developers.openai.com/api/docs/guides/prompt-caching)、
[DeepSeek Context Caching](https://api-docs.deepseek.com/guides/kv_cache)、
[Codex client.rs](https://github.com/openai/codex/blob/main/codex-rs/core/src/client.rs)。
Codex 的连接复用、相同会话键和增量输入具有协议及服务端前提，不能把专属路由头复制到任意中转。
缓存由服务端按完整前缀和模型规则决定，客户端只改善可复用条件并准确呈现供应商报告。

### 已确认缺陷与实现

| 证据入口 | 原问题 | 本轮处理 |
| --- | --- | --- |
| ProviderUsageSnapshot / ProviderUsageAggregate | INVALID 缓存仍进入读取分子；累计简单相加存在溢出与重复遍历 | 异常分桶不入分子，保留输入总量；饱和运算、同步去重、新 hop 增量入账，替换时重算 |
| OpenAIResponsesPayloadAdapter | optInt 把错类型、空值、非整数或溢出计量转换成零或截断 | 严格计数；DeepSeek hit + miss 与总输入一致性；推理不得超出输出 |
| OpenAIProvider / ModelCapabilityProfile | Chat 默认未请求 usage 尾块；GPT-5.6/Astra 中转没有稳定键 | Chat 请求 include_usage 并尊重显式关闭；GPT Responses 兼容键与官方扩展分离 |
| OpenAIPromptCachePolicy | 官方新模型稳定 developer 前缀没有独立写入边界 | 为官方 GPT-5.6/Astra 添加一个断点并保留 implicit；尊重用户已有模式/断点，不向中转和 DeepSeek 注入 |
| DeepSeek Responses 转换 | system 被通用逻辑改成 developer，而 DeepSeek 将 developer 视为 user | 按 DeepSeek 身份保留 system；工具闭合与明文 reasoning 重放保持原路径 |
| Claude / Gemini / ToolPkg | 部分快照可能混入本地输出估算；创建桶递归计数；Gemini 总输入变化后分桶陈旧 | 供应商字段覆盖独立记录；完整覆盖才入累计；只计算定义的创建桶；Gemini 使用同一快照重新分桶 |
| GenerationSpeedTracker / TokenStatisticsDelegate | 缺少等待与总耗时；无有效速度时也丢掉最近用量；迟到 collector 可覆盖新窗口数 | 使用同一单调时钟样本，保留最近已完成请求字段；会话发布与服务身份检查同锁 |
| ChatStatisticsSheet | 只有累计视角，难区分冷启动与最近请求，口径分母不直观 | 最近/累计切换、突出缓存读取率和有效分母、覆盖与未知输入、计时、响应式换行、按需复制 |

最近请求是内存投影，累计仍使用既有数据库和消息合同。没有新增价格表、第二用量数据库、
伪造“节省金额”、缓存命中承诺或重复 POST 路径。历史推理/缓存写入零值来源无法还原；
旧记录若缓存分子大于有效分母则隐藏无效比率，不能凭当前修复改写历史账目。

### 真实端点合成验证

2026-09-14 使用用户指定的两条路由及独立合成内容，12 次带认证请求均完成；只保存数值、
协议与终态，不保存认证头、对话正文或真实工具副作用。以下为小样本可达性和字段验证，
不是 Kiyori APK 性能基准，也不经过 Android 内置代理。

| 路径 | 观察 | 边界 |
| --- | --- | --- |
| GPT-6 Astra · 中转 · Responses SSE | 三轮均 completed；首轮 cached=0，第三轮 cached=2944 / input=3084（95.5%） | 稳定键与递增合成历史；不构成相对旧 APK 的 A/B 证明 |
| DeepSeek Flash · 官方 Responses SSE | 三轮均 completed；后两轮 2816/3051（92.3%）、2816/3066（91.8%） | 服务端自动缓存，没有 OpenAI 缓存参数 |
| GPT / DeepSeek · Responses 原生工具 | 各完成调用、唯一 call_id、对应结果与下一次回答，两次模型请求 | 工具仅返回固定合成值，无文件/网络/设备副作用 |
| DeepSeek Flash · Chat SSE | DONE 及 usage 尾块；prompt=8、output=1、hit=0、miss=8 | 验证 Chat 计量字段与零命中 |
| DeepSeek Flash · Anthropic SSE | message_stop；input=8、read=0、write=0、output=1 | 验证 Messages 起始/增量用量与终态 |

新增依据：[DeepSeek Responses 兼容说明](https://api-docs.deepseek.com/guides/responses_api)、
[DeepSeek Anthropic 兼容说明](https://api-docs.deepseek.com/guides/anthropic_api)。其 Responses
不支持 previous_response_id、background、store、prompt_cache_key；不能把 OpenAI 服务端能力
按模型名套用给 DeepSeek。Codex 的稳定会话键和追加历史可参考，WebSocket 增量传输及专用
路由状态不能无依据移植到通用中转。

### 自动验证与待验收

- 首批七类定向 JVM 回归通过。
- 全量首轮 2,924 项暴露 16 个既有文件管理测试断言问题，均与基线 `b8aa8ef42`
  新增父目录导航行有关。只修正四份测试中实际文件/目录的统计对象，并增加父目录保留断言，
  不改文件管理产品运行时；最终完整回归 492 suites、2,924 tests，0 failures、0 errors，
  1 个既有 Bilibili 真实媒体样本测试跳过；新增缓存/用量回归 8 项全部通过。
- 正式开发准备与完整架构检查通过（phase=m03，未放宽架构快照）；文档工作区检查
  522 文件、0 问题，本地化候选树检查 0 errors、0 warnings。
- 首轮 Lint 发现 8 条新文案缺少五种语言翻译，已补齐韩语、葡萄牙语、马来语、印尼语和西班牙语，
  保留原 Lint 基线；补齐后的复跑 0 errors、79 warnings。随后反审修正推理 token 超过输出时
  不能截断冒充真实用量，新增断言随最终 2,924 项回归全部通过。
- 最终联合命令 `./gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon --console=plain`
  通过（11m57s）；最终 Lint 为 0 errors、79 warnings、2 hints，保留既有基线，未新增忽略或降级断言。
- 最终 Debug APK 已生成并核验：2026-09-14 20:58:47 +08:00，487,050,391 bytes，
  `com.kiyori / 0.1.0 / 45`，arm64-v8a；签名 v2、单一 Launcher 和 16 KiB ZIP 对齐检查通过。
  SHA-256：`5533E79C3EC95999FE72DBBA09D9C83722C7CE4E58ECB18EE054D4E72649DF3D`。
- Git 交付核验入口：`check_repo_hygiene.py --base <本轮基线> --candidate <候选提交>`、
  `check_fresh_clone.py --repository .`，推送后核对 HEAD、origin/main 和远端 main。
  2026-09-14 查询 GitHub Actions 当前关闭，不能把本地检查表述为远端 CI 通过。
- `verification_pending`：手机窄屏/大字体/深浅色/无障碍与抽屉交互，实际对话历史的缓存 A/B，
  Android 内置代理开关、RULE/GLOBAL/DIRECT、后台恢复、网络切换、长工具链和长期稳定性。
  远端 Actions 与设备验收独立于本地测试及电脑合成 API 请求。

本专项覆盖软件首页右侧 AI 对话及其可达子页面、消息弹层、输入组件、历史选择器、悬浮小窗和语音界面。目标是修复有源码或实测依据的问题，并在既有 Kiyori 视觉体系中完善布局、反馈和操作连续性。本文是本专项唯一进度入口；长期所有权见 [AI 执行契约](../../doc-src/contracts/ai_execution.md) 与 [产品壳契约](../../doc-src/contracts/product_shell.md)。

## 对话详情与执行诊断全面优化（2026-09-10）

- 状态：`verification_pending`；本轮实现、本地回归及最终 Debug APK 已完成，当前任务授权审计后提交推送；真实 UI、Provider 弱网和远程工具现场尚未验收。
- 目标：检查详情 UI、文案、三视图分工、搜索、导出、批注与编辑；核查错误留证、缓存、流恢复及终端/SSH/Windows 工具边界。
- 阶段：① 全记录搜索和详情交互；② 导出完整性与诊断信息；③ 传输和工具稳定性复核及有证据的修复；④ 针对性测试、串行 Debug 构建和精确交付。
- 影响：详情 Composable、审计 repository/exporter、必要的运行时调用链、资源与测试。复用既有状态所有者与不可变事件，不迁移数据库。
- 边界：不重新 POST 未知提交，不新增模型/端点回退，不操作设备或远端电脑，不把本地模拟当作网络与设备验收。
- 基线：`main / 9504b5538d174556631ea9890273992f96dc776a`；保留已有删除性能、code_runner、grep 改动，最终分别审查验证。回滚按提交撤回，不改写原始审计数据。
- 验收：跨分页正文/错误/工具搜索、取消及旧结果隔离；导出修订与 usage 数据；中断保留部分输出与真实错误；相关回归和 APK 通过。UI、真实供应商与终端远程交互保持 `verification_pending`。

本轮实现与结论：

- 保留时间线、当前对话和机器事件三个视图，中文 Raw 改为“原始事件”；导出与备注有文字标签，未加载完成时禁用动作，展示最近异常及跨日期时间。
- 时间线搜索全聊天事件及 UTF-8 正文，分词 AND、命中片段、逐页扫描和取消隔离；大量命中可继续查找。超长正文分页显示并定位搜索词所在页，完整数据不因 UI 分页截断。
- 备注事件与 seal 原子提交；关闭详情后停止分页观察。历史重建、payload 解密及正文搜索使用 IO，不建立第二份明文搜索数据库。
- Markdown 逐段写入，按选中 variant 展示当前对话，同时保留基础 variant 0、其他版本、修订正文及当前投影；增加 usage v2 覆盖率和缓存读写，缺失指标明确为 `not_reported`。
- 导出文件名先脱敏，明确两种导出都不加密及二进制附件边界；导出完成事件保留当前完整性，不用旧快照覆盖运行状态。审计终态写入失败进一步标记记录中断。
- 内置 SSH/Windows 长输出的受管临时日志随工具事件脱敏快照；越界、缺失、编码或 8 MiB 限额问题明确标记 `PARTIAL`。未返回数据、远端缓冲截断和 tmux 未采集屏幕仍不可重建。
- Responses 读取完整 SSE 事件，修复多行 JSON 漏读及完成后继续等 socket 导致误报；保留真实缺少完成事件的失败和 at-most-once 边界。未知状态的用户文案提供下一步，原始异常仍入审计。
- 缓存键排除首用户锚点在首轮/后续工具请求间的漂移；不改请求正文或伪造缓存命中。实际命中率仍依赖供应商和相同前缀。
- 工具箱入口改为“应用运行日志”，保留其跨对话诊断用途。已有 Python 非交互/参数引用、Linux grep 路径和删除性能改动纳入此次验证与交付。
- 2026-09-10 最终定向 JVM：29 套件、125 项，0 失败/错误/跳过；覆盖审计、导出、仓库全文搜索、SSE、Responses 故障注入、缓存键、工具执行、消息收尾、正文分页、终端采集和 grep 路径。最终命令为 `:app:testDebugUnitTest` 配合上述相关 `--tests` 过滤，耗时 4m08s。
- 同日已有改动验证：SQLite 删除回归 7 项、Rust native 搜索 6 项、真实 Bash/PTY/Python 11 项通过；TypeScript `extensions/tsconfig.json --noEmit` 通过，生成 JS 与生产资产逐字节一致。正式准备与文档检查通过。
- 收尾复核补齐完整包 `chat.json` 与时间线普通聊天投影的凭据脱敏，保留原始签名链；文件名聊天标识改用 SHA-256 前缀。追加导出、归档序列化与脱敏回归 3 套件、10 项全部通过（3m48s），包括标题、基础正文、历史 variant 和快照不被改写。
- 最终 Debug：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（2m10s，238 tasks），单 launcher、脚本代理和播放器打包检查通过。APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-10 05:59:44 +08:00，485,731,920 bytes，`com.kiyori / 45 / 0.1.0 / arm64-v8a`；SHA-256 `8752D84BBA8151A19619A6F708D8DE695F24FD71DB36175BE68F5FB4B9F02821`，V2 单 signer 及 16 KiB ZIP 对齐通过。
- 交付范围：50 个文件；libraries/terminal 固定 `3a5f22da2afc3b83f47c05907420b8fbd891e76e` 且无修改。未执行 Lint、Release、安装、设备操作、真实 Provider 请求或远程电脑控制。下一现场验收为长对话三视图/搜索/导出/修订、真实弱网及 SSH/Windows 长输出；不承诺任意网络或程序绝不中断。
- 官方合同核对（2026-09-10）：[Responses background 与续接](https://developers.openai.com/api/docs/guides/background)、[Prompt caching](https://developers.openai.com/api/docs/guides/prompt-caching)。官方同 response 续接需要相应后台/序列能力，不能据此给所有兼容中转开启重发。

## 历史删除性能优化（2026-09-10）

- 状态：实现、针对性验证与 Debug APK 构建完成；现场为 `verification_pending`。本轮未提交、未推送、未操作设备。
- 目标：降低单条、分组及设置批量删除的等待，保留锁定、共享 payload、当前选择和清理失败语义。
- 已确认：单条删除同步扫描全库 payload 引用；清理逐文件独立提交元数据；文件操作沿调用线程执行。
- 已实施：删除事务内收集候选哈希；生命周期锁内按候选重新校验引用；IO 清理与 128 项分块事务；全库查询改用索引存在性检查。
- 范围：`ChatHistoryManager`、`ConversationAuditRepository`、`ConversationAuditDao`、`ConversationAuditPayloadCleanup` 及针对性测试；不改数据库格式与界面设计。
- 风险与验证：真实 SQLite 验证共享引用、级联、空集合及查询执行成本，JVM 检查清理失败语义，最后串行构建 APK。回滚仅撤回本轮文件差异，无数据迁移。
- 现场完成条件：在相同设备与历史数据上复测单条、长对话、分组和批量删除耗时；本地查询结果不代表设备体验。
- 2026-09-10 本地证据：`ci.test.test_conversation_audit_deletion` 的 7 项测试直接执行源码 DAO SQL 与正式迁移中的七张审计表及索引；SQLite 3.50.4、10,000 个无关 payload，原查询 100,052 VM 指令 / 2.856 ms，定向查询 41 VM 指令 / 0.005 ms，新增候选快照 35 VM 指令。时间为本机五次均值，回归断言使用指令数量，不依赖墙钟阈值。
- JVM：`ConversationAuditPayloadCleanupTest` 5 项、`ConversationAuditPayloadLifecycleContractTest` 1 项、`ChatDeletionCompletionTest` 6 项、`ChatGroupTargetTest` 12 项全部通过，0 失败/错误/跳过，命令耗时 1m56s。1,000 文件验证 8 批元数据提交；文件/数据库失败与取消不被解释为成功，已删文件的无引用元数据可续清理。
- 文档检查：512 文件、0 问题；差异空白检查通过。请求取消与当前选择同步保持原有生命周期，不绕过正在执行任务的终止等待。
- Debug：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（1m35s），启动入口、脚本代理和播放器打包检查通过。`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-10 04:46:00 +08:00，482,929,358 bytes，`com.kiyori / 45 / 0.1.0`，SHA-256 `F115DCD5B224426513B491FEAE6A92FCBB4194040E54DA948E0AD6153160D34D`。
- 交付基线：`main` / `9504b5538d174556631ea9890273992f96dc776a`；保留进入任务时已有 README、code_runner、grep 等未提交改动，APK 由当前完整工作区生成，libraries/terminal 未修改。未执行设备、远端、Lint、Release 或新鲜克隆验收。

## 目标与边界

- 从用户的打开、输入、发送、等待、停止、修改、历史切换、语音和退出流程逐项审查；从 Agent 的工具执行、权限等待、流式输出、失败和恢复流程反向验证。
- 保持固定浅深主题、局部 AI 外观设置、唯一 ChatServiceCore/ChatViewModel 与现有语音及浮窗生命周期所有者。
- 不新增静默重试、模型/网络回退、第二套状态存储，不改兼容协议、持久化格式或无关浏览器、播放器与终端架构。
- 当前授权包含本轮优化、本地验证及最终提交推送。安装、清数据、操作设备和真实付费请求不包含在本地验证中。
- 不能以“无已知本地问题”证明不存在未知缺陷；触控、IME、TalkBack、真实语音、OEM 悬浮窗与网络验收分别保留 `verification_pending`。

## 观察基线与来源

### 当前续审基线（2026-09-09 13:45 +08:00）

本轮为上一交付的继续审查，整体仍为 `in_progress`。父仓库 `main` / `4b1be98686075019bba32e392bd4e9af4612ca77`，libraries/terminal `main` / `53a8ea5b1bb747bb2caa4dcc6c447631aa650480`；两个工作区均清洁，`git ls-remote origin refs/heads/main` 分别与本地 HEAD、跟踪 ref 一致。可选夜间构建子模块未初始化，不属于本轮构建依赖。

本节及[续审矩阵](01_surface_inventory.md#当前续审矩阵)负责当前状态；下方旧批次中的“待修”“正在构建”“尚未提交”等表述只描述当时观察，不能直接推定当前缺陷或完成。历史 APK 和测试数量不作为本轮源码验证证据。

| 阶段 | 当前真实进度 | 下一验收点 |
| --- | --- | --- |
| A / P0 | 规则、正式契约、日记续段、双仓远端与入口恢复；活动矩阵已校准，定位组继续逐叶展开 | 文档与阶段构建已通过；进入B |
| B / P1–P5 | 上轮首批实现存在；剩余菜单、输入、历史、浮窗与语音消费者尚未逐叶复核 | 按用户动作与共享 owner 逐项审查，必要修复、定向测试、APK |
| C / P6a | 已核实绑定/解绑为等待服务 async 结果，DAO 有原绑定比较；其余旧结论须逐项核实 | 工作区创建/冲突/恢复，终端设置/日志/会话叶子 |
| D / P6b | 正式审计契约与当前入口恢复；上轮修订/导出不等于本轮完整反审 | 三 Tab、payload、修订、批注、统计、导出与敏感边界 |
| E / P6c | 脚本发布改造存在；disablePackage 仍在锁外读取和分别写入关联名单 | 发布状态与引擎释放顺序设计，再闭合各扩展与市场叶子 |
| F / P6d | 当前目录明确注册 16 个原生工具箱入口，另有动态 ToolPkg 项 | 按注册项而非文件名逐页确认；SQL Canvas 等残余范围 |
| G / P6e | 列表已有读取代次；详情 loadWorkflow 无目标代次，写入仍需审查 | 详情/日志身份、写入互斥与草稿、节点/连接、执行、导入导出 |
| H / P6f | 搜索有局部代次；loadMemoryGraph 与搜索仍可互相覆盖，改查询不撤销旧请求 | 统一现有 ViewModel 的图谱发布资格，再审文档/文件夹/链接/索引 |
| I / P6g | 模型、提示词、角色、语音、备份页面和既有配置 owner 已定位 | 参数与保存边界、每个选择/编辑弹层及持久化失败 |
| J / P7 | 上轮交付 refs 已核实；本轮尚未形成候选提交 | 全矩阵对账、正式检查、最新 APK、精确双仓审计与 main 推送 |

执行优先级：先 B 收口主链，再依次 C–I；每个增量完成相关测试、`git diff --check`、文档检查、串行 `:app:assembleDebug` 和 APK 元数据核验才进入下一实现增量。最终执行正式准备检查；候选提交形成后检查链接、仓库卫生、本地化及 fresh clone。libraries/terminal 有变更时先独立测试、审计、提交并推送，再记录父 gitlink。没有源码变更的领域以实际阅读符号和无变更理由闭合，不制造修改。

已确认高风险点：registry 关联状态丢更新及引擎释放锁顺序；工作流详情迟到发布；记忆搜索与文件夹图谱竞争。工作区文件系统与 SQL、市场文件与元数据无共同事务是设计边界，需验证部分失败反馈，不能承诺原子回滚。回滚点为上述已推送双仓基线及每个增量精确差异；不重置工作区、不覆盖并发用户修改。设备、IME、TalkBack、SAF、真实语音、SSH、OEM 浮窗与市场服务均未操作，继续 `verification_pending`。

### 本轮阶段证据

本轮阶段 A 验证：文档检查501文件0问题，`git diff --check`通过；`:app:assembleDebug --no-daemon --console=plain`于2026-09-09通过（59s，238任务中20执行、218 up-to-date），launcher及两项runtime packaging验证通过。此阶段只修改文档，APK复用构建缓存、未重新打包；实际产物486090601 bytes，时间13:26:17 +08:00，SHA-256 `1EA82785CFE5BCF9E227605E847C4B98C724FBE5AAD41C90F0764DAA6FA7A3D4`，aapt核实`com.kiyori / 45 / 0.1.0 / arm64-v8a`。不能把此产物用于后续代码增量验收。

阶段 B 首增量：历史标题/角色绑定弹窗原先分别派发异步写入并立即关闭，失败丢草稿且可能产生半次保存。现改为`ChatMetadataSnapshot/mergeChatMetadataEdit → ChatHistoryManager.editChatMetadata → ChatHistoryDelegate → ChatViewModel → ChatHistorySelector`，同一聊天锁与Room事务内比较原值、合并实际修改、成功后关闭；失败保留正文，显示安全错误，取消继续传播，未保存关闭需确认。原列表Flow负责投影，保留其他兼容入口。`:app:testDebugUnitTest --tests '*ChatMetadataEditTest' --no-daemon --console=plain`通过（2m5s），7项执行、0失败/错误/跳过；文档501/0及diff检查通过。`:app:assembleDebug --no-daemon --console=plain`通过（2m21s），新APK时间2026-09-09 14:07:19 +08:00，494437403 bytes，SHA-256 `E935E2478548ECD422D3E489ECAE0647FB62C3F98D241369F172172763A58A85`，aapt核实`com.kiyori/45/0.1.0/arm64-v8a`，launcher/runtime packaging通过。Room事务故障与实际IME仍待设备验证。历史分组/删除/重排与消息正文编辑的异步关闭仍在下一增量队列，不计为关闭。

阶段 B 消息编辑增量：`ChatScreenContent/MessageEditor`保存委托原审计修订并检查原文，失败留草稿、保存中禁用重复操作；组合按chat/timestamp/variant隔离，取消后不发布旧结果。解析器保留标签间逐字空白，输入回调同步更新编辑值；模式切换不触发Effect写回。`testDebugUnitTest --tests '*MessageEditorContentTest' --tests '*ConversationAuditTextChangeTest'`通过（1m32s），新增4项与原审计4项合计8通过、0失败/错误/跳过。文档501/0及diff检查通过；Debug构建通过（56s），APK时间2026-09-09 14:17:07 +08:00，494438699 bytes，SHA-256 `E2A8CDE52ECE718C430AC4D43F32D61F0CF320B75C219497A16C0328564D6E6A`，`com.kiyori/45/0.1.0/arm64-v8a`，launcher/runtime packaging通过。编辑重发、分组/删除/重排仍未闭合。

阶段 B 输入插件/队列增量：提交hook异常安全传播并阻断发送；队列临时移出项在准备失败、切chat取消及协程尚未启动即取消时归还原owner，保持稳定ID顺序，不复活已删除聊天。插件明确消费或开始调用发送后不恢复，异常提示区分准备失败和派发后结果待核对，不将未知提交当作未发送。`testDebugUnitTest --tests '*ChatInputHookSubmissionTest' --tests '*PendingQueueSubmissionTest' --tests '*PendingMessageQueueStoreTest'`最终13项通过（3+6+4，0失败/错误/跳过，1m35s）；文档501/0及diff检查通过。Debug构建通过（3m55s），APK时间2026-09-09 14:33:37 +08:00，494440159 bytes，SHA-256 `9F9E7B1AB5E224518C813B68391038CD7723B29023D0599DC661E80AD7FA4634`，`com.kiyori/45/0.1.0/arm64-v8a`，launcher/runtime packaging通过。主/浮窗共享发送owner仍需继续审查。

阶段 B 历史删除增量：`ChatHistorySelector → ChatViewModel.deleteChatHistoryAwait → ChatHistoryDelegate.deleteChatHistoryAwait → ChatHistoryManager`等待实际结果，执行期间保留确认并禁重复操作，不提前隐藏条目。`completeChatDeletion`区分删除前失败与实体已删后的清理失败；后者清除原待发队列并显示部分完成，不在原确认里重复删除。DataStore清除选择在同次edit中比较ID；数据库预检异常不再误报锁定。`testDebugUnitTest --tests '*ChatDeletionCompletionTest' --tests '*PendingMessageQueueStoreTest'`通过（2m13s）：6+4共10项，0失败/错误/跳过。文档换行检查曾发现3项CRLF，已修正并复验501文件0问题，diff检查通过。Debug构建通过（2m14s），APK时间2026-09-09 14:43:02 +08:00，494442143 bytes，SHA-256 `4A207572276FC28272C02EB0561740FE3B0888D9275F60A40CBB5AADFE69D205`，`com.kiyori/45/0.1.0/arm64-v8a`，launcher/runtime packaging通过。分组/重排和消息重发仍未闭合。下一高优先级已确认：`GroupTarget/HistoryListItem.Header`只携带角色名，角色群组和未绑定分类丢失scope；`ChatDao`的null角色入口操作全局同名分组。须显式保留全部/角色卡/角色群组/未绑定范围，贯通改名、删除、等待结果与后台执行停止。

阶段 B 分组范围/改名/删除增量：`ChatGroupScope/ChatGroupTarget`统一原生分类匹配，修复群组/未绑定操作落入全局同名SQL，以及默认角色当前分类混入群组聊天。Header携带显式scope；角色资料尚未加载时不生成替代操作范围。`renameChatGroup/deleteChatGroup`在原manager事务中提交，服务先停止待删成员并迁移当前chat，事务重新核对成员/锁定快照；锁定聊天移到未分组，清理失败明确部分完成。UI等待结果、保留失败草稿、改名未保存关闭确认，删除执行期间禁重复操作；旧Web协议入口保留。`testDebugUnitTest --tests '*ChatGroupTargetTest' --tests '*ChatDeletionCompletionTest'`通过（1m54s），11+6共17项，0失败/错误/跳过；文档501/0及diff检查通过。Debug构建通过（2m22s），APK时间2026-09-09 15:00:26 +08:00，494444643 bytes，SHA-256 `31F22B5694726DDFF63961BED15C06FD1D37709ADEFC41B9FE48BC0FD75C6F3E`，`com.kiyori/45/0.1.0/arm64-v8a`，launcher/runtime packaging通过。分组创建与历史重排、消息重发仍待下一增量。

阶段 B 分组创建增量：`createGroupAwait/completeChatCreation`先使用原仓储创建（不顺带设置全局选择），再根据原选择身份申请切换；`compareAndSetCurrentChatId`在DataStore同次edit内比较，迟到创建不抢回新选择。UI固定打开时绑定、等待结果、失败保留名称、未保存关闭确认；角色资料未加载时不替代为未绑定。创建已提交但选择失败明确提示已创建，禁重复创建。首轮测试样本漏传messages导致编译失败，补齐后6+11共17项通过（1m5s，0失败/错误/跳过）。随后兼容反审确认旧Web改名可留下空白名称，已允许精确定位以便修复，不匹配null未分组；最终`testDebugUnitTest --tests '*ChatCreationCompletionTest' --tests '*ChatGroupTargetTest'`通过（1m16s），6+12共18项，0失败/错误/跳过。旧VM/服务层分组fire-and-forget无调用入口已移除，Web仓储兼容入口保留。文档501/0与diff检查通过；最终Debug构建通过（50s），APK时间2026-09-09 15:15:55 +08:00，494446579 bytes，SHA-256 `CBCF46195F757759F2F6546EFA9C2F3E49345C6CB1EF2908DD37CCF781B1D89F`，`com.kiyori/45/0.1.0/arm64-v8a`，launcher/runtime packaging通过。`loadChatMessages`吞异常和取消、旧collector迟到发布/加载状态仍须下一增量处理；创建完成不代表此项已关闭。历史重排与消息重发继续待审。

阶段 B7 聊天窗口增量（2026-09-09）：原窗口控制器复用原chatId/history Flow，统一选择/刷新/前后分页/最新/定位的请求资格与消息边界快照；旧完成、失败、取消不能重置新请求。实时更新（含同一stream对象）使旧SQL读取失效，原内容保留并显示手动重载。global collector改collectLatest，null清窗口，chatExists异常传播；开场白持久化后按快照发布。ChatArea错误条包含安全文案、重载与关闭，重试原子消费错误并固定目标，失败提示存在时阻止自动最新窗口请求。首轮控制器12项通过（1m51s，0失败/错误/跳过），最终控制器14项全部通过（4m35s，0失败/错误/跳过）；补齐MainActivity启动取消传播及WebChatHttpBridge安全500错误边界，Debug APK构建通过（5m10s），launcher与两项runtime packaging验证通过。产物时间2026-09-09 15:58:04 +08:00，494448207 bytes，SHA-256 `E74C4B68F6702D70490043E25FA34DE5D658CA617DCE0E628283694B8DC1FD17`，aapt核实`com.kiyori/45/0.1.0/arm64-v8a`；文档501/0、diff通过。用户疑似误改仅确认controller第60行末尾3个空格，已修复并保留本轮实现。选择提交失败反馈、历史重排及消息重发仍属后续审查，不宣称阶段B全部完成。

阶段 B8 历史移动增量（2026-09-09）：确认筛选/折叠子集被当作完整列表乐观回写，跨角色拖动分开派发绑定和顺序保存，350ms debounce子任务失败不进入外层catch。新增`ChatOrderMove/ChatPositionSnapshot`，原Room事务校验移动项与锚点位置/绑定，完整当前列表内移动单项，只更新顺序及移动项的组/绑定；其他字段、隐藏项和置顶类别保留。移除原生整表投影与debounce，UI等待服务持有结果，拖拽与上下移动共用提交，菜单内进度/错误可见。Web旧列表协议保持，内部改为事务内只写指定列。`testDebugUnitTest --tests com.ai.assistance.operit.data.repository.ChatOrderMoveTest`通过（2m3s），12项执行、0失败/错误/跳过；补充菜单错误与置顶边界禁用后，Debug APK构建通过（2m24s）；launcher与两项runtime packaging通过。产物时间2026-09-09 16:12:05 +08:00，494448863 bytes，SHA-256 `C5D2FCEAC0397391E9F64A8EA55FF814DB25CDFB8753839DF90CD8AF0A8AA51E`，aapt核实`com.kiyori/45/0.1.0/arm64-v8a`；文档501/0及diff通过。Room真实并发、连续拖动手感、TalkBack和大字体仍为`verification_pending`。

阶段 B9 选择提交/观察恢复增量（2026-09-09，本批本地验证通过）：接完历史入口 suspend 等待、原聊天统计快照、选择互斥与 DataStore 原值比较；共享 CurrentChatSelectionObserver 保留最后有效选择，显式 Loading/Ready/Failed，失败身份控制重载且无静默重试。主到浮窗改为 collectLatest 和实际结果等待，来源协程取消撤销本地读取资格；浮窗返回主应用等待持久化并禁重复点击。选择投影等待有5秒失败终态，不把超时当未写入或自动重发。69129集中测试通过（10m5s）：新增6项观察与原窗口14项合计20通过、0失败/错误/跳过；44644曾因R引用缺失编译失败，已修复。另将统计读取明确绑定原窗口chatId，避免统计collector迟到读错聊天。最终APK15997构建通过（6m3s，238任务中27执行），launcher与两项runtime packaging通过；实际产物2026-09-09 17:01:19 +08:00，494450227 bytes，SHA-256 `35B28A8F223FCC00EA4577D05FF8F7061ADCB4720D9A0B53E02CC6A9DF93BDCD`，`com.kiyori/45/0.1.0/arm64-v8a`。文档501/0、diff检查通过；父与libraries/terminal未提交推送，libraries/terminal仍干净。自动角色切换现已在角色查找及双偏好写入间核对聊天资格；若聊天已切换，后续清理写入会停止。主题/Waifu管理器内部的单次DataStore事务仍可能在资格变化后完成，按部分完成事实保留，不伪造原子跨存储。编辑重发/回滚部分完成和其余B域叶子仍未闭合，不将B9整体标记完成。

B9 编辑重发/回滚增量（2026-09-09，继续实施）：编辑器不再在启动异步回档/重发后立即清除输入草稿；工作区确认上下文暂不因调用协程而提前丢失。当前已新增 workspaceRewindState（Idle/Running/Succeeded/Failed/Unknown）并将执行中状态接入确认弹层禁用重复确认；索引/消息类型前置失败不会误留Running。成功/未知终态的上下文收口与派发观察仍需完成。角色激活协调器已统一请求代次、取消和原偏好写入资格；`:app:compileDebugKotlin` 通过（2m53s）。

### 上一轮起点（历史）

2026-09-09：`main` / `1ea07fd9193ac56b711eb9c2e8434313b87ff04a`，父仓库干净；libraries/terminal 固定 `88681c2d3c7bab2aec093b7b85f0451de85fc64e` 且干净。当前 chat 与 floating UI 目录共 202 个文件。

- 视觉优先级：[UI 设计来源](../../doc-src/decisions/0003_ui_design_source_hierarchy.md)、[固定主题](../../doc-src/decisions/0007_professional_browser_theme.md) 与当前 `com.kiyori.design.theme`。
- 本机 Operit 源码观察 HEAD 为 `f323d6c50fa661837fad06d4618462861779b562`；具体组件对照记录文件与刻意差异。参考不覆盖已接受 Kiyori 产品行为。
- 保留已有对话统计、请求失败可见、未知提交禁止重发、历史工具闭合与来源保持导航契约。

## 阶段计划

2026-09-09 用户补充：右上角终端、对话详情、工作区，以及左抽屉扩展、工具箱、工作流、记忆库等全部纳入本轮；覆盖深度到最小子页面、弹窗、菜单与按钮。P6 按下列功能域独立推进，每域完成调用链盘点后补全叶子清单与问题证据，不能用一级页面审查代替子页覆盖。

| 子阶段 | 必须展开的范围 | 状态 |
| --- | --- | --- |
| P6a 终端与工作区 | 内嵌终端、会话、环境、SSH、键盘/粘贴/选择、工作区绑定/文件/预览/命令/导出及确认弹窗；子模块变更独立审查 | 主批次本地通过，剩余叶子反审 |
| P6b 对话详情 | 消息定位、审计事件、payload、修订、导出、统计与筛选弹层 | 首轮叶子实现及本地验证通过 |
| P6c 扩展 | 脚本、ToolPkg 插件、Skill、MCP 各标签；详情、配置、环境变量、导入/创建/删除/刷新；市场列表/详情/作者/管理/发布编辑及所有确认弹窗 | 多批本地通过；标记持久化补充中，registry并发等剩余反审 |
| P6d 工具箱 | 实际注册工具清单及各工具子页，包括默认助手、权限、Shell、工具测试、UI 调试、数据库、日志、STT/TTS、HTML 打包、FFmpeg 等实际可达入口 | 入口布局与导航首批实施，Shell等叶子继续 |
| P6e 工作流 | 列表、编辑器、节点/连接编辑、触发器、变量、运行/停止、日志、导入导出及确认弹窗 | 待实施 |
| P6f 记忆库 | 文件夹、文档、图谱、搜索、编辑、链接、导入、搜索设置/模拟/测试及删除确认 | 待实施 |
| P6g 助手与 AI 设置 | 模型/协议/参数、功能路由、提示词、角色/群组/用户偏好、上下文、工具权限、语音、对话历史、备份及其编辑与选择弹层 | 待实施 |

可达 UI 的逻辑修复属于本轮范围；实际安装扩展、部署 MCP、执行终端命令、发布市场内容、运行工具/工作流、调用模型或操作设备作为验收时，仍须遵守相应外部副作用授权边界。

各阶段按“发现 → 实现 → 差异反审 → 必要测试 → 串行 Debug 构建 → 核验 APK”推进；一个阶段形成完整可构建增量后再进入下个阶段。回滚边界是该阶段精确文件差异，不重置工作区、不删除未确认文件。最终统一审计提交，不把中间未验收状态发布为完成。

| 阶段 | 范围与主要文件 | 重点场景与验收 | 状态 |
| --- | --- | --- | --- |
| P0 覆盖与方案 | AIChatScreen、ChatViewModel、ChatServiceCore、设计 token、正式契约 | 明确入口、共享所有者、既有工作、基线和风险；持续登记源码证据 | 进行中 |
| P1 主对话与输入 | AgentChatInputSection、ClassicChatInputSection、FullscreenInputDialog、AttachmentPanel、PendingMessageQueuePanel | 首批输入策略、提交插件挂起隔离、编辑恢复、附件/队列可读性已通过测试与构建；后续叶子审查继续覆盖 | 首批本地验证通过 |
| P2 消息与弹层 | ChatScreenContent、ChatArea、消息菜单、编辑/分享/删除/回滚、ConversationDetailsScreen | 首批稳定身份、分享取消与编辑布局已验证；详情和剩余叶子继续审查 | 首批本地验证通过 |
| P3 历史与导航 | ChatHistorySelector、ChatHeader、角色选择、AI 模态抽屉 | 搜索错误、标题/正文匹配、查询隔离与分组输入已修复；其余动作继续审查 | 首批本地验证通过 |
| P4 小窗 | FloatingChatWindowScreen、FloatingChatWindowInputControls、FloatContext、窗口 owner | 草稿保持、IME owner、窄窗输入与组合焦点已验证；真实窗口交接待设备 | 首批本地验证通过 |
| P5 语音 | FloatingFullscreenScreen、BottomControlBar、EditPanel、FloatingFullscreenModeViewModel | 录音 owner、TTS 归属、准备防重和失败保持已验证；附件部分成功与其他共享消费者继续审查 | 首批本地验证通过 |
| P6 可达子页与总复查 | 工作区/电脑/详情、模型/记忆/工具设置弹层、相关设置入口 | 按 P6a–P6g 子阶段和叶子清单逐项闭合 | P6c 实施中，P6a 剩余反审继续 |
| P7 交付 | 正式契约、专项状态、候选提交 | 本地检查、最终 APK、精确暂存审计、候选链接与 fresh clone、推送及三方 ref 核对；现场边界明示 | 待实施 |

## 验收矩阵

[页面与弹层定位清单](01_surface_inventory.md)记录源码入口和初始状态；定位不等于完成审阅，阶段验收还必须检查行内弹层与按钮回调。

| 维度 | 必须覆盖的条件 | 证据要求 |
| --- | --- | --- |
| 页面层级 | AI 根、深层页、模态弹层、历史面板、小窗、全屏语音 | 源码入口与关闭链；设备 Back/焦点待验收 |
| 主题与布局 | 浅/深色、默认/个性化背景、窄屏、横屏、大字体、长标题 | 使用语义 token 与内容约束；实际视觉待设备 |
| 输入 | 空白、附件、中文组合、换行、Shift+Enter、长按、快速重复、回复、排队 | 生产策略边界测试与调用链检查；IME 待设备 |
| 消息生命周期 | 准备、连接、输出、工具、等待授权、停止、错误、完成 | 唯一 owner、无重复请求、失败可见；风险匹配测试 |
| 数据与异步 | 切聊天、分页、重命名、删除、回滚、搜索、离开再返回 | 稳定身份、旧回调隔离、确认目标一致 |
| 小窗与语音 | 焦点、键盘、附件、模式切换、录音取消、TTS 中断、退出 | 生命周期与清理代码；真实设备/服务待验收 |
| 可访问性 | 有意义的动作名、选中/禁用态、最小点击区、正文滚动 | Compose 语义与布局审查；TalkBack 待设备 |

## 问题登记

问题只有确认调用链与触发条件后才能列为缺陷；纯待查线索不写成已修复事实。

| 编号 | 证据与触发条件 | 处理与验证 | 状态 |
| --- | --- | --- | --- |
| I01 | Agent 与 Classic 在每个 Enter KeyDown 执行提交，未隔离重复事件与中文 composition | 共用 ChatEnterKeyPolicy/Handler；3 项边界测试与 P1 APK 通过 | 本地已验证 |
| I02 | 小窗 BottomInputBar 只在焦点变化时暂停唤醒监听，需核对离开组合后的释放 owner | P4 检查服务与其他输入入口，防止清理污染新 owner | 调查中 |
| I03 | 输入插件挂起时重复点击可再次派发，返回后未核对当前草稿；取消异常被吞掉 | 提交 Job 隔离、chat/正文/附件/回复快照校验、取消继续传播；P1 构建通过 | 本地已验证，插件现场待验收 |
| I04 | 多选、编辑和回滚确认保留显示索引，分页或删除前项会改变目标 | 多选与确认绑定时间戳；删除固定 chat 与目标；2 项分页/删除测试通过 | 本地已验证 |
| I05 | 分享预览生成脱离弹窗生命周期，参数改变期间旧图可能回写 | 消息快照、生成 Job、DisposableEffect 取消与发布前 ensureActive；长标签换行 | 本地已验证，截图效果待设备 |
| I06 | 工作区回滚 I/O 后按当时当前 chat 截断和重发，可能操作新聊天 | 操作前固定 chat 与消息，truncate 显式接受期望 chat 并返回结果，后续草稿操作再次校验 | 本地构建通过；跨系统场景待进一步验证 |
| I07 | 历史正文搜索异常被改写为空结果且记录原搜索词；查询变化仍短暂保留旧匹配 | 数据层传播异常，UI 保留明确错误；查询隔离结果，标题/正文并集，搜索期间可清空 | P3 本地构建通过 |
| I08 | 浮窗收起扩展编辑器时无条件清空草稿；扩展输入延迟焦点任务不随组合取消 | 保留草稿，焦点请求使用 LaunchedEffect；窄窗输入分为文字与动作两行，IME 不隐式停止生成 | P4 本地构建通过 |
| I09 | 主窗口和浮窗直接覆盖同一 IME 布尔值，旧组件关闭可能恢复仍需暂停的唤醒监听 | 前台服务汇总独立声明身份，退出仅释放自身；2 项交错生命周期测试通过 | P4 本地已验证 |
| I10 | 语音启动协程在交接延迟后仍可能启动，取消等待最终识别时不会撤销结果资格 | SpeechCaptureOperations 串行操作与调用身份；取消立即清状态，清理不依赖已取消 UI scope | P5 首批本地通过；剩余叶子继续审查 |
| I11 | 语音最终结果可能被旧 partial 覆盖；编辑框 IME Send 没有事件绑定 | 最终非空结果进入待发送正文；编辑面板补齐 IME 行为并使用共享浅深主题 | P5 首批本地通过；剩余叶子继续审查 |
| I12 | 浮窗服务关闭时另起无归属协程取消共享录音/TTS，旧关闭可干扰新窗口 | 组合显式释放，SpeechInteractionManager 按身份及串行区间释放；附件采集返回成功状态，准备失败保留正文 | P5 首次构建通过，交接补充测试中 |
| I13 | 工作区 saveFile 忽略工具 success，保存按钮立即清 dirty，保存后关闭未等待写入 | 按文件路径绑定保存快照，成功且正文未再改变才清 dirty；保存后关闭等待成功 | P6a 保存增量本地通过 |
| I14 | 工作区外部更新整表覆盖 openFiles，未保护 dirty；关闭非活动标签强制切换活动标签 | 仅更新仍未编辑的相同文件版本，关闭按路径保持活动文件 | P6a 保存增量本地通过 |
| I15 | 文件管理器创建/删除忽略工具结果且吞异常，刷新被自身 isLoading 拦截，删除菜单无确认 | 固定目录/环境目标、可见错误、成功后刷新与删除确认；新建校验文件名及重名 | P6a 本地验证通过 |
| I16 | 回滚使用当前分页窗口前驱；备份清单读取失败可作为空清单，恢复对象缺失被跳过，之后仍可能截断聊天 | 从持久历史取得边界；预览失败禁用确认；恢复失败阻断历史截断并保留备份 | P6a 本地验证通过；跨文件系统/SQL 无共同事务 |

## 验证与交付记录

2026-09-09 P1 首批：`testDebugUnitTest --tests '*ChatEnterKeyPolicyTest' --no-daemon --console=plain` 通过，3 项测试、0 失败、0 错误；`assembleDebug --no-daemon --console=plain` 通过（1m27s）。APK 483934515 bytes，`com.kiyori / 45 / 0.1.0`。文档检查 499 文件、0 问题。尚未提交或推送；设备和真实服务均为 `verification_pending`。

2026-09-09 P2 首批：输入策略与消息选择合计 5 项 JVM 测试通过；Debug 构建通过（3m17s），APK 483935107 bytes，SHA-256 `E21388B1C4FE6A53A4D93EDDDDC9662CCB544BC44C9579FF8B3FC019B01CFA04`。构建报告一处新增恒真条件警告，已在后续 P3 批次去除。文档 500 文件、0 问题。工作区前一消息边界与预览失败处理仍需 P6a 深查，不能把这批身份修复当作整个工作区完成。

2026-09-09 P3 首批：Debug 构建通过（2m33s），APK 483936291 bytes，SHA-256 `EA83AA60D7AF2B4030A74E9CBADF77D18F3BFEAF0C34EFE45EAC3E1AAE8476DE`；上一批新增恒真条件警告已消除。

2026-09-09 P4 首批：首轮验证发现不可变引用遗留 `@Volatile` 导致 kapt 非法 `final volatile`，修正后 2 项 IME 所有权测试通过；Debug 构建通过（1m36s），APK 483936291 bytes，SHA-256 `75357289AA798728B99B5D49BB4D707918EF133FF64CB88A0381CA8A6203FD3E`。不得以产物字节数相同认定内容未变化，应比较哈希。

2026-09-09 P5 首批：修正长按等待块的 Boolean 条件推断后，补齐新 owner 先启动、旧 owner 后释放的交接场景；4 项 SpeechCaptureOperations 测试通过，Debug 构建通过（2m5s），APK 486769109 bytes，SHA-256 `742C18E1259C0491815FA830CFCBD5339F2BF885C7853737F9D688981712339F`。附件准备、TTS 归属、真实录音与触控保留设备验证边界；P5 其余叶子审查仍须继续。

2026-09-09 P6a 保存增量：4 项 WorkspaceEditorState 测试通过，Debug 构建通过（3m24s），APK 495028151 bytes，SHA-256 `C1094B3CBE4C0D6E5A3282F25DC574CC7DF41C36E25B9A44C8E8FDDD9CC929A6`。覆盖写失败保留 dirty、保存期间继续编辑、关闭非活动标签、外部刷新保留编辑及不重开已关闭文件。文件浏览器、回滚和终端仍在后续增量中。

2026-09-09 P6a 文件浏览器增量：1 项 WorkspaceEntryName 测试通过，Debug 构建通过（5m58s），APK 495029939 bytes，SHA-256 `5179D6BF5E561113088CED5059B29BC28D7E11DCA525A23A29B117EFAB2EA710`。编译报告一处不必要类型转换，已在下一批去除。此批闭合失败反馈、刷新、删除确认、当前目录名称校验及工作区环境约束；书签授权与模板绑定的进一步审查仍进行中。

### P6a 继续审查记录

- `WorkspaceSetup` / `WorkspaceUtils`：ToolPkg 导入先删除已有同 chat 工作目录，内置模板拷贝覆盖同名文件且 IOException 只打印；解绑后再次创建可能损失旧内容。需增加明确的已有目录处理和失败保持，不得静默重置。
- `FileBrowser`：书签添加/删除仍需补异步失败状态；管理模式不应移除仍绑定工作区的目录授权。文件创建当前以二次存在性检查保护重名，但各文件 provider 的原子创建能力还需核对。
- `WorkspaceBackupManager`：恢复失败现在传播，但跨文件系统与 SQL 没有共同事务；部分写入或 SQL 失败的恢复边界需继续复查。不能用单元测试宣称原子回滚。
- `SSHConfigEditDialog`：端口和心跳参数以 `toIntOrNull() ?: 默认值` 静默替代错误输入，范围与反向隧道字段未完整验证；配置卡片“exit 回到本地”与 SSH 断线不落本地的当前契约不一致。终端尚未修改。

2026-09-09 P6a 回滚首批：4 项 WorkspaceRestorePlan 测试通过，Debug 构建通过（5m11s），APK 495031095 bytes，SHA-256 `0965BCE38B28066E0DD09DFD2F671068AF1F5A2E99CA3CB405DDD4BC25D4B5A9`。下一批将前驱定位收敛为单条元数据 SQL（已用 SQLite 验证 5 个场景）、补充无效哈希拒绝与删除已不存在目标的幂等性；工作区创建使用 staging，旧目录提供重新绑定入口，测试和构建进行中。

### 仍需闭合的状态与覆盖

- 工作区编辑状态已由既有 ChatViewModel 按路径与环境持有，WorkspaceScreen 按 chat/工作区隔离组合；页面切换保留内存正文，不承诺进程重建持久化。重命名/解绑后的缓存生命周期与回滚交互继续审查。
- 创建完成时的回调、选择目录授权与当前 chat 的代际绑定需复查；创建失败保留原目录，不能把 UI 错误提示误作模板完整性证明。
- P6b 入口为 `ui/features/chat/details/ConversationDetailsScreen.kt`：时间线 payload、筛选、全部展开、原始 JSON、修订编辑、批注、导出均需逐项追踪；初读发现批注/修订在异步结果前关闭，确认期间的生成状态也需复核。
- 终端 SettingsTheme 固定深色，实际设置/SSH/键盘编辑子页共用它；主题改进应与宿主 MaterialTheme 对齐，保留原生终端画布颜色配置与 IPC/runtime 所有权。

2026-09-09 P6a 创建与引用增量：WorkspaceCreation 3 项、SpeechCaptureOperations 5 项通过，Debug 构建通过（5m1s），APK SHA-256 `B847A25DF88220A2CE51D67486FDE9F346716BD0439C6A7C1C6D89F674C2C9FB`。后续工作区编辑状态持有、书签写入等待/错误/移除确认与绑定引用保护通过 Debug 构建（7m45s），APK 483945515 bytes，SHA-256 `0B314272D48E788E32779E65F37DC336EA855AD969088C1F006108A9F9D80F5D`。这些构建均未操作设备。

P6a 回滚提交顺序继续修复：恢复先返回待清理清单，历史 SQL 成功后清理；SQL 失败保留备份依据。未保存或保存中的编辑阻止回滚，恢复中隔离编辑，结束后失效旧磁盘快照。新增 3 项编辑状态边界测试，测试与构建进行中。文件系统与 SQL 仍不是共同事务，部分 I/O 失败、取消和进程中断不得标记为原子回滚。

P6b 已确认待修：详情页 BackHandler 未接收宿主可见性；批注/修订在异步写入前清空输入；切 chat 未隔离页面临时状态；时间线和 Raw 搜索无匹配时隐藏“加载更早事件”；payload 失败显示堆栈且无明确重试；打开详情及旧分页加载的迟到回调需核对目标身份。

2026-09-09 P6a 回滚提交顺序增量：首次构建发现编辑状态引用早于声明，修正后 7 项 WorkspaceEditorState 测试通过，Debug 构建通过（14m49s）。APK 483947287 bytes，SHA-256 `7056E396BE1D0F0AAED1350610ACB03DD38624E45153828136E2529D2C7AA593`。恢复结束关闭的是已保存标签，未保存内容提前阻止操作；跨系统取消与进程中断仍不具有共同事务。

P6b 实施增量：三个标签页的搜索/列表位置按页保存，聊天身份及宿主 Back 隔离；批注/修订/导出等待结果，失败留正文与局部提示；修订仓储检查打开时原文；payload 读取绑定可见行并释放；分页无匹配仍可继续加载，旧分页清理核对代次；首次/实时加载失败提供重载。审计导出改为独立 staging，失败清理且不覆盖已有结果，文件已生成但完成记录失败明确提供路径。新增 3 项导出文件行为测试；本批测试与构建进行中。

终端继续调查确认：`SSHConfigManager.parseConfig/toJson` 没有读写 `enableKeepAlive/keepAliveInterval` 与三项正向端口转发配置，UI 设置在重载后会恢复默认；SSH 编辑器又重建整个对象，未保留不可见字段。心跳转换到毫秒的乘法使用 Int，范围验证必须防溢出。`SettingsScreen` 两个“前往环境配置”按钮实际只回终端首页，需接入现有 setup 路由。`SourceManager` 将源名称/URL 原样嵌入 Shell 字符串，需统一引用和输入校验；这些缺陷尚未修改。

2026-09-09 P6b：9 个 ConversationAudit 测试套件共 19 项通过（含 3 项导出文件失败/成功/重名测试），Debug 构建通过（8m49s）。APK 483951487 bytes，SHA-256 `BBC38893276F219F029C3CFA3D20CA4D74581590EFC86DBD86E0C00572E81EFA`。编译提示一处新 helper 的 parentFile 可空访问，已在终端增量开始前改为显式检查绝对目标父目录，将随下一次构建复核。终端现在开始实施，子模块尚未提交。

2026-09-09 终端首批：设置/SSH/键盘配置页消费宿主主题；缺工具提示接入 setup；SSH 心跳及正向转发字段补齐持久化，表单保留未暴露字段并校验端口、心跳毫秒溢出、认证及反向隧道；保存/删除等待结果。字号保留小数，字号与 FPS 显示范围错误并禁用无效确认。`:terminal:testDebugUnitTest :terminal:assembleDebug` 通过（1m47s），73 项中 71 项执行通过、2 项因未配置 `KIYORI_PTY_WSL_DISTRO` 跳过，无失败或错误；新增 SSH 表单测试 5 项通过。父 APK 构建正在进行。

终端软件源下一增量：已核实本地启动脚本在 `initializeEnvironment` 后使用 `configure_sources`；SettingsViewModel 的可空管理器向 `default` 发命令没有可靠实际目标。应保留正式启动配置 owner、明确新本地会话/安装的生效时机，清除失效派发；自定义源需 URL/配置文本/Shell 三层边界校验及引用、删除确认和等待保存。不得把配置命令发送到未知交互会话或 SSH 主机。

构建期间预查 P6c：`PackageEnvironmentVariablesSheet` 以 `remember(variableKeys, currentValues)` 重置编辑值，外部刷新可能覆盖正在输入的草稿；保存回调同步调用全局 `setAllEnv` 和逐个 host `setValue`，随后关闭。后续需检查仅提交变更键、并发原值校验、关联配置批次、失败/取消反馈及作用域隔离。当前仅记录源码事实，扩展模块尚未修改。

2026-09-09 终端首批父 APK 已通过（6m10s），483958531 bytes，SHA-256 `D261EB29E4F3913878A00D3F58D9ED579C3A934402A712927755B8C994496191`。后续软件源/环境主题/草稿保持增量模块测试与构建通过（1m39s）；随后的认证 URL 兼容、列表脱敏与环境全选投影修正再次进行终端验证。新软件源策略已测试 URL 和 Shell 载荷，不代表真实安装或 SSH 验收。

终端重置/FTP 后续根因队列：`SettingsScreen` 未消费 `isClearingCache`，可重复确认重置并同时启停 FTP；`getCacheSize` 的旧取消 finally 可清新 Job；`clearCache` 忽略 FTP 停止失败。更底层 `CacheManager.deleteRecursivelyNoFollow/deleteBinLinks` 吞删除异常，`readMountPoints` 失败当空列表，存在错误成功提示；`TerminalManager.prepareForMaintenance` 未清理 `isEnvInitialized`，清目录后下一次初始化可能只刷新脚本而漏建环境。需沿 provider disconnect/start/hidden-exec 的互斥边界完整修复，不能只禁用按钮便声称重置闭合。当前这些根因尚未修改。

2026-09-09 软件源与环境 UI 增量最终本地证据：终端测试 78 项中 76 执行通过、2 WSL 跳过；父 APK 构建通过（4m38s），483961911 bytes，SHA-256 `03751F32973E0B8F659C8150479E0968FA7F88073A7C481A8E50DA61234FAA52`。认证 URL 兼容、列表脱敏、环境全选派生投影均包含在此产物中。

终端维护增量正在验证：新增 TerminalEnvironmentOperations，围绕原 TerminalManager 注册初始化/provider/会话启动/隐藏执行；维护取消并等待这些操作，有界失败阻断删除，清理后失效初始化状态。现有 provider 关闭进程等待退出，隐藏进程确认退出前保留登记；CacheManager 的挂载读取与 no-follow 删除失败传播。FTP 单例共用启停/维护互斥区，UI 防重复和冲突动作。新增维护取消/拒绝/失败/超时 4 项、文件删除成功/失败 2 项测试；真实进程、挂载、FTP、并发外部文件访问仍待设备验证，文件系统清理不是可回滚事务。

2026-09-09 终端维护补充后：86 项测试中 84 执行通过、2 WSL 跳过（新增维护测试共 6 项、文件清理 2 项），父 APK 构建通过（5m25s），483962663 bytes，SHA-256 `A85C65261DDBC82742B2FD73BBB43EC9048E0D138B75CBEB8E34878963A480D1`。文档复查 501 文件、0 问题。字体/键盘下一增量现在已实现并进行模块验证：像素单位、保存等待/失败保持、文件加载失败可见、键盘原布局冲突检查；此批尚未包含在该 APK。

终端 SSH 连接应用待闭合：`setSSHEnabled` 只改偏好；`createNewSession` 依偏好标记类型，而 `getTerminalProvider` 缓存首次 provider，可能出现 SSH 标签配本地运行目标。应让会话身份来自实际 provider，应用连接更改时经明确确认停止现有会话并释放原 provider，复用已有维护边界。`SSHConfigManager.getConfig` 的损坏 JSON 返回 null 可使启用 SSH 的路径落到本地，需显式失败及可恢复的配置 UI；当前尚未修改这些根因。

2026-09-09 字体/键盘增量：终端 86 项测试中 84 执行通过、2 WSL 跳过；父构建通过（4m34s），APK 483964983 bytes，SHA-256 `5844A36ED7A39CD408E05BD5FD061A335DD5CB7B129A7E072763FAE2E891CCE0`。新增保存等待、像素单位、字体读取失败提示与键盘布局冲突保护已包含该产物。

终端 SSH 与人工输入增量正在验证：会话类型由实际 provider 派生，连接偏好仅在明确确认应用后经既有维护边界重连；配置损坏明确失败并提供重载/移除入口，开关等待持久化。创建会话纳入维护取消并移除脱离创建的启动协程；会话被移除时停止等待。人工命令、直接输入和中断固定触发时会话，命令提交失败保留正文并提示，新增会话防重复。真实 SSH、进程/网络中断及输入交错保留设备验证边界；模块验证会话 50273 运行中。

2026-09-09 终端 SSH/输入增量：模块测试86项中84通过、2 WSL跳过，父 APK 通过（5m29s），483972939 bytes，SHA-256 `B6D05B123F6FD68001A6C631F50D02849F3FA9472E9844742A0DB2A2C4FA8C93`。字体/键盘、维护、连接应用与人工输入目标修复均已包含此产物。

工作区命令下一增量已实施待验证：引用绝对目录并以同次 Shell 的目录成功条件阻止错误目录执行；共享结果/取消固定 commandId、呈现退出码/未确认结果；输出限制2000条并明确省略数量，查看旧输出时不强行跟随。专属启动防重、等待实际写入及切chat后的面板隔离。终端原始输入、输出块和命令正文调试日志移除，保留事件身份。工作区绑定/解绑、工具按钮、workingDir契约、配置编辑和导出仍待后续审查，不能把此批当作工作区完成。

工作区后续根因确认：绑定/解绑在 ChatHistoryDelegate 内另起协程，界面回调不等待数据库；ViewModel 与 WorkspaceManager 同时修改 LocalWebServer，且无工作区时旧根目录未清理。服务器磁盘静态文件与文件列表的 canonical 路径检查仅 startsWith 根目录字符串，相邻同名前缀目录可误判内部。下一增量需闭合持久化等待/原绑定冲突、单例目标协调及路径边界，避免仅修改弹窗反馈。

2026-09-09 工作区命令测试：6 项 WorkspaceShellCommand/WorkspaceCommandExecutionState 测试通过；终端86项中84通过、2 WSL跳过，文档501文件0问题。父 APK 会话2850正在构建，尚未取得最终产物证据。

2026-09-09 工作区命令父 APK 通过（3m28s），483975235 bytes，SHA-256 `181B212B30189645049AE9B35D9BF057411B9C2F258FE086D35C1508CEFD8EAA`。后续绑定/预览增量已实施并准备验证：绑定与解绑等待、SQL 原值比较、未保存/保存中阻止解绑，服务器更新集中协调和逐请求路径/环境快照，canonical 边界拒绝相邻目录，预览不隐式创建已不存在路径。实际 DAO 查询已在 SQLite 验证6个绑定/冲突/环境/删除场景；新增2项文件边界测试待运行。聊天与服务器不构成共同事务，服务器失败单独可见；真实 WebView 请求交错仍待设备。

2026-09-09 绑定/边界测试2项通过（5m56s），编译两处冗余表达式已去除；同属 P6a 的导出闭环合并到下一份 APK。导出增量：包名/版本号从现值校验、保留 beta 字母与无效草稿、图标通过 Coil 异步加载；临时产物完整后发布且不覆盖、进度不倒退、主线程回调及取消隔离。AIChatScreen/ChatScreenContent 固定导出目录并按聊天管理生命周期；共用 HTML 打包器补实际取消、输入快照、独立临时目录、取消后清理及 SAF 复制失败传播。新增4项验证/发布测试待运行；真实 APK签名导出、SAF/cropper/provider I/O与设备现场仍为 verification_pending。

2026-09-09 导出4项测试通过（5m14s），无新增编译警告。绑定持久化与内存投影继续保留原服务 owner，通过 await 向 UI 返回结果，页面离开只取消等待。父 APK 会话82578正在构建。

下一轮反审队列：LocalTerminalProvider 的隐藏执行日志仍包含命令首行和输出正文；ExportDialogs.copyDirectory 与 ApkReverseEngineer.addWebContentToZip 尚需补齐符号链接越界/循环及读取失败边界。终端首次初始化在实际 provider 创建前运行，需核查未出现会话时的准备/失败提示。FileBrowser 初次读取失败仍可点击绑定，需让目录可绑定资格来自成功读取。HTML 打包器首次目录读取仍使用主线程 DocumentFile.listFiles，另在 P6d 继续闭合。上述条目均未标记完成。

2026-09-09 绑定/预览/导出父 APK 已通过（6m20s），483977915 bytes，SHA-256 `7B27451A6F1AD645F1E850E37247466BA2B4F44A5ED146E8F9720C9FD70BF034`。后续导出树与 ZIP 路径测试通过（4m28s）：越界链接、目录循环、内部别名、空目录、取消传播和模板路径边界；`resolveZipEntryTarget` 编辑误删已按 HEAD 原实现恢复。结果弹窗改为语义主题、滚动与文本选择；尚未包含在该 APK。

P6a 下一增量待验证：目录绑定须有读取成功依据；工作区命令使用 workingDir，拒绝无 argv 合同的 shell=false，Android 本地路径拒绝投向 SSH 会话；工具按钮固定环境并防重复、取消继续传播。默认终端准备过程由原 TerminalManager 发布状态，首次失败提供重新准备/设置入口。LocalTerminalProvider 隐藏执行命令及输出正文不再进入日志。Linux 文件环境与独立 SSH 文件连接的目标匹配、配置加载错误及其余叶子继续反审，尚未关闭 P6a。

2026-09-09 终端准备/工作区参数增量通过：终端86项中84通过、2 WSL跳过，工作区命令4项通过；父 APK 通过（4m23s），483979787 bytes，SHA-256 `397C3CE4660C2BF54B8BEBCCF409BDB7C7BEC67C80147C89A55C227BC9D2A423`。导出树、空目录、取消、结果弹窗主题和目录绑定资格包含在此产物。

下一增量正在验证：人工输入按触发顺序等待，不依赖 IO 调度，提交后清正文核对草稿修订号；PDF页失败呈现终态、渲染最长边2048px，非本地预览独立临时文件随组合释放，HTML转换临时文件始终清理。编辑器复用既有LightTheme/DarkTheme跟随宿主，语言切换不覆盖主题；补全菜单采用窗口坐标并限制可用边界，符号栏和补全行48dp，新增输入顺序2项和弹窗定位3项测试。WorkspaceManager后台预览Back复核已有可见性投影，重命名冻结输入并检查saving/restoring，取消继续传播。配置加载与远端文件环境等剩余问题尚未闭合。

2026-09-09 输入/预览/编辑器增量测试通过（5m3s）：终端88项中86执行通过、2 WSL跳过；补全定位3项通过。测试后补充文件工具调用移出主线程，Linux/书签预览更新使用本次刷新版本；代码编译由随后父APK确认。

2026-09-09 输入/预览/编辑器及文件IO父APK通过（6m50s），483980831 bytes，SHA-256 `069D1B93ED18A77649A5FBB27C4B5F161248613D0674AEF407567C189ABAC080`。

配置与环境增量正在验证：工作区配置只有实际不存在时使用既有默认值，损坏/失效链接/读取失败传播且解析异常不带原文入日志；页面异步加载、错误重载与文件管理入口、保存配置后刷新；失败停止预览服务但仍可打开工作区修正。Linux配置通过实际文件provider读取并保留借用身份，命令检查当前文件provider与终端provider一致；会话缓存和结果按路径/环境区分。工具按钮的Linux路径参数必须明确匹配environment，不猜测任意工具的环境合同。ChatServiceCore捕获watcher创建失败并显示一次错误，保持历史观察器存活。新增4项配置读取测试，会话75198运行中。

2026-09-09 配置4项与命令状态3项测试通过（2m6s）。构建前补充工作区动作菜单：保留可拖动FAB，按56dp真实按钮与当前可用窗口约束位置，拖动结束才持久化；操作列表使用标准可滚动DropdownMenu，撤销/重做消费当前编辑器状态。文件标签48dp、关闭区40dp、选中语义与明确关闭目标；没有启用服务器且没有预览地址时显示文件入口，不请求空的localhost。非本地工作区禁用只接受Android File的导出入口，避免导出同名手机目录。本批父APK随后验证。

2026-09-09 P6a 配置/菜单增量：构建先因嵌套作用域的 `maxHeight` 隐式 receiver 失败，提取 `menuMaxHeight` 后配置及命令状态 7 项、路径与导出树 5 项测试通过。父 APK 构建通过（1m23s），483985439 bytes，SHA-256 `8916958900F9392155A11FFB792C08EFFBC5BF9A1013390DF51D9151476E2539`。后台工作区弹窗/菜单与模板选择受可见性约束；本地 canonical 与虚拟规范化路径均检查工作区边界；导出改用显式栈并保留祖先循环检查。此产物尚不含以下 P6c 增量。

P6c 首批正在验证：环境变量表单固定打开时字段与原值，只提交变更键，现有两个偏好仓储各自锁内校验与批次 commit，冲突/失败保留输入，部分保存后可重试同一目标。外部刷新不重置草稿；退出/跳转先确认未保存内容；保存中禁用写入和关闭，底部按钮可换行；敏感字段及默认值不明文展示。两个偏好文件之间没有共同事务，部分完成文案明确说明。共享底部抽屉增加关闭确认回调，拒绝手势关闭时回到部分展开位置。终端 SSH/OpenSSH 缺失说明同时补滚动与文本选择。

2026-09-09 P6c 环境配置首批：4 项冲突/重试校验、2 项变更键投影和9项既有分类策略测试通过；父 APK 构建通过（1m53s），485966551 bytes，SHA-256 `FA2F1B7077AD6F5EB02AF4830325A93CC88E40DF1FFF3578C2B3047C75C20EC0`。文档 501 文件、0 问题。终端缺工具/OpenSSH 弹窗滚动与文本选择已包含该产物。

P6c 详情/脚本下一增量实现并构建中：详情读取错误不显示为空工具，提供重载；删除固定包身份、等待、防重并保留失败确认；子包开关串行 UI 操作、成功读取后发布，工具详情先显示加载态且关闭取消旧读取；脚本固定点击时正文/参数、Main 发布状态，执行中关闭先确认，调用者取消不写成普通失败。此批仅闭合该界面的重复操作和迟到读取，底层 PackageManager 启用/禁用跨入口的读改写互斥与两个启用字段批次持久化仍需专项核对，不能宣称整个 registry 并发问题已解决。

P6c 详情首批构建通过（2m22s），随后反审继续：默认工具改从原始元数据读取，防止将当前状态合并结果再次作为继承基底；工具列表 remember 依赖实际包元数据。脚本父页每次回传最近结果曾重置整个结果列表，已改为仅初始化时读取。加载错误弹窗新增固定源文件确认、等待、防重与局部错误，成功删除后单独刷新目录。环境枚举/布尔选项保留标准单选行为，使用独立清除动作。这些补充处于下一轮构建，不能使用前一产物代替。

2026-09-09 P6c 详情/执行补充：父 APK 构建通过（2m22s），485981883 bytes，SHA-256 `1194D267338C9BF3E72C9506F9117A21E35D4A7ADC4833FF84A1C3061862A9CE`。源文件确认、默认工具基底与流结果回传修复已包含。随后开始 Skill 详情：目录预览显式栈、不跟随链接、取消检查与失败终态；详情读取随可见目标取消，删除固定目录并等待，列表刷新串行且失败保留原列表。4 项目录预览测试进行中，详情长说明滚动与 Tab 索引约束也在此批。

Skill 导入进一步确认待修：UI 用外部 DISPLAY_NAME 直接构造 cacheDir 下文件，可越界或覆盖同名缓存；ZIP 元数据 name 直接拼接最终技能目录，缺少单目录名/根边界校验；ZIP 导入 copyRecursively 失败可能残留最终目录；手动导入在 SkillManager mutationLock 之外提前创建最终目录，失败按路径递归清理。应复用 SkillManager 作为唯一发布 owner，完整 staging 后发布，详细结果决定是否关闭表单，保留既有字符串兼容入口；当前仅完成调查，尚未实施这些导入修复。

2026-09-09 Skill 目录预览4项测试全部执行通过（无跳过）。随后 Skill 导入边界增量已实现，测试进行中：新增 SkillImportFiles 单目录名/root检查、完整目录移动发布、no-follow删除；ZIP与手动输入复用SkillManager锁；Repository提供详细结果并保留原字符串入口；UI冻结输入、临时随机文件、失败不关闭。GitHub原下载池保留，池外临时下载文件隔离。当前源码尚未生成新APK；既有 SkillManagerLifecycleContractTest 因委托签名新增参数需要按实际锁边界同步断言，下一批重验。

2026-09-09 Skill 文件发布4项及目录预览4项测试全部通过，均无跳过。反审后移除新增冗余safe-call警告、同步原有锁契约测试、补导入弹窗滚动/48dp标签/执行中禁用切换，并将多个候选技能改为明确歧义错误。当前再次进行9项相关验证，完成后仍须生成包含这些源码的父APK；最新已核验APK仍为详情批次 `1194D267`。

2026-09-09 Skill 本批收口：9项测试全部执行通过，无失败/错误/跳过；Debug APK构建通过（1m23s），483997411 bytes，SHA-256 `5F219B569BC945E4F5E2A99975ED2C6CA3798A6BC3196705B45E7F442DE73ADC`。文档501文件零问题，父/terminal差异空白检查通过。真实SAF、网络下载、设备文件权限、IME和取消时外部I/O仍待设备；当前没有执行真实技能导入。

P6c MCP待修已确认：远程编辑立即启动ViewModel任务并关闭/显示成功；MCPRepository的新增日志包含bearerToken前10字符；MCPLocalServer.saveMCPConfig吞写失败，多个配置更新先发布内存再无锁writeText；savePluginConfig以异常从完整格式切到单服务格式，完整格式缺目标可被错误重解；部署命令状态未绑定pluginId，UI以列表非空判断可复用，旧命令可跨目标保留。MCP环境变量与命令编辑被外部StateFlow刷新重置草稿。以上尚未写入MCP源码。

MCP 解析/日志首批已实施并测试中：新增显式完整/单服务格式解析，完整格式缺目标或同时含单服务 command 不再重新解释；command、参数、disabled 和环境变量字段检查真实 JSON 类型，解析异常不携带原文/cause。移除配置预览、命令/参数和 bearerToken 前缀日志。接下来配置写入将在既有 MCPLocalServer 内复用一个串行临界区，先完整写入/发布文件再发布 StateFlow；要覆盖 reload、merge、启停、元数据、导入与清理各写入口，不能只包住 saveMCPConfig。MCP源码当前尚未实施该存储改造。

MCP 配置与编辑增量已实施，验证中：同目录完整文件原子发布、失败保留原文、配置锁覆盖所有读改写与 reload；加载失败状态进入页面并提供重载。远程新增/编辑等待保存，字段合并保留并发启停和安装信息，同字段冲突保留草稿；校验 HTTP(S) 端点、唯一 Header 名称和单行值，认证字段隐藏。详情配置固定可见插件，正文直接传入保存，校验原配置、未保存关闭确认、固定目标卸载确认。首轮41093因引用不存在的retry字符串编译失败，已改已有mcp_retry；44762正在测试。部署命令、安装导入、市场及其余MCP叶子继续反审，不能标记整个MCP完成。

2026-09-09 MCP 配置增量：44762的11项测试全部通过；补充未部署插件原配置不存在与规范化重试后，52885的12项测试全部执行通过（1m29s），无失败/错误/跳过。文档501文件0问题，父与libraries/terminal差异空白检查通过。当前开始生成包含MCP改造的父APK。下一增量审查确认：MCPRepository每个实例创建无归属观察协程，页面手动创建ViewModel无清理；部署缓存未绑定pluginId，环境变量与命令编辑刷新覆盖草稿；底层部署目录/命令结果与取消清理还需核对。

2026-09-09 MCP 配置父 APK 已通过（1m20s），484001003 bytes，SHA-256 `55C0E956A1CA902F3777987E334F7799FCD1C9F93AD3674D9FF580119F9E2BD2`。部署与生命周期下一增量4503测试中：命令请求绑定目标/代次，默认部署重新分析，失败重试和草稿初始化分开；真正的ViewModelOwner持有页面操作，仓库观察随scope清理。进度滚动/输出上限、环境变量防重复与敏感值隐藏；底层目录检查退出码、同次命令目录条件、取消释放会话、拒绝部署配置歧义。没有执行真实部署；详情确认弹层层级、安装/卸载与其余MCP边界继续反审。

2026-09-09 MCP 部署6项测试通过（1m47s）：目标切换、迟到/取消、失败清旧结果及配置/路径输入。随后详情布局改为按实际高度测量底栏、标准48dp标签语义、长说明呈现，未保存远程编辑关闭确认；这些补充由当前父APK验证。继续确认ZIP直接拼接entryName未检查根边界，安装下载前删除旧目录且固定缓存名，卸载按未验证pluginId删除；下一增量处理这些根因，尚未实施。

2026-09-09 MCP 安装文件：48806首轮5项通过，补保留配置文件名/非目录目标拒绝、移除可空parent编译警告和下载清理后，9702的6项文件测试通过（1m30s）。89163的3项控制器测试全部执行通过（33s，无跳过）：重复提交、卸载错误身份与重试、固定ZIP URI。导入等待时禁用输入、认证值隐藏、48dp标签和空下载清理已补，28976正在构建。最新已核验APK仍为部署/详情批次7C9736BF。

2026-09-09 MCP 目录/工具增量：48985项目目录3项测试通过（1m32s），明确已发布路径优先、旧目录唯一候选和依赖/边界行为。随后配置合并改为完整类型预检、失败不带原文，64438解析6项测试通过（1m39s）；ZIP选择统一Compose Activity Result，移除双启动及手工注册回调。配置正文滚动、图标真实异步加载、长标题/说明和已有环境变量编辑已补，38712父APK构建中。

2026-09-09 MCP目录/工具/选择器与布局父APK通过（2m10s），484004851 bytes，SHA-256 `542FB54941ADB8C728E3182DB8A160DCD98E87D988B941F7051F5159E3955C70`。随后发现reload已改为传播异常，但页面首次refresh缺少catch；已补可见刷新错误，统计仅计启用插件，开关保存防重、后台弹层可见性和部署确认滚动。22146构建通过（2m9s），同大小，SHA-256 `9D05F136B41EED069A7D90C21C86FDDED8B6F33E91010986414994D6DCE78A65`，产物时间09:33:41。MCP运行时SSH环境匹配仍为剩余反审项，扩展市场继续展开。

P6c市场安装首批正在53864验证：Skill更新移除下载前删除，锁内检验目标/来源、完整目录与标记发布；MCP市场资料改为锁内合并并保留生命周期字段。安装状态无论取消、刷新失败或scope已关闭均随Job完成释放。市场详情评论错误清空/立即关闭、脚本更新先删除、外部下载文件名和分页代次问题已确认，下一增量继续处理；整体Goal保持active，全部未提交推送。

2026-09-09 市场安装首批53864的9项测试全部执行通过（1m50s），无失败/错误/跳过。随后移除MCP资料合并一处冗余可空表达式；评论新增/编辑明确成功才关闭，失败正文与错误留在弹窗，未保存退出确认、删除固定目标确认、点赞成功选中、同步防重与评论读取代次已实施。评论4项行为测试90627进行中，尚未构建包含市场增量的APK。

2026-09-09 评论90627的4项测试通过（1m33s）；移除重复状态释放并补下载缓存隔离、失败/取消清理后，8887的评论4项与文件3项全部执行通过（1m32s），无失败/错误/跳过。市场安装投影排除Skill staging/backup与符号链接目录，MCP开关回调缩进已复核修正。文档501文件0问题；35413正在生成本批Debug APK。脚本更新、分页及其他市场叶子仍未闭合。

2026-09-09 市场安装/评论/下载父APK35413通过（2m20s），484007083 bytes，SHA-256 `2180957988F8E689BFF99B077E45F302EDC14EF078569CC213BC2802431CACEA`，产物时间09:57:25。下一增量44661测试中：Browse刷新/排序与分页同步占位、请求代次及取消隔离，本地安装投影只发布匹配当前列表的结果；翻页失败保留明确重试入口，搜索说明仅筛选已加载条目且可继续加载；分类真实加载/空/错误终态，分类Tab和排序筛选控件48dp。页面通知/协议/发布/管理与脚本更新继续反审。

2026-09-09 Browse44661的3项测试全部执行通过（1m34s）。补充实际LazyColumn索引的分页触发、排序回顶部和搜索Back后，40812父APK通过（2m13s），484008623 bytes，SHA-256 `B074B41E11A35D208495B8F31F43AC2B4873CE52629018C49D5E4EDF2740C7E4`，产物时间10:05:18。文档501文件0问题，父与libraries/terminal差异空白检查通过。

作者/通知增量86548测试中：作者列表与详情打开分离状态，同步防重、失败可重载、离页取消待跳转；通知刷新有终态/错误入口，通知全文滚动与文字选择、固定通知打开条目，原Screen路由闭合；通知类别/相对时间使用本地化资源/平台日期，市场首页协议/发布选择/登录弹层受可见性约束。当前源码尚未生成新APK；账号切换下的市场缓存与请求隔离、管理/发布、脚本registry更新、标记原子持久化及其余叶子继续反审。

2026-09-09 作者/通知86548因新测试夹具缺少relation字段在测试编译阶段失败，源码编译通过；修正后7993的作者2项与Browse/通知4项测试全部执行通过（1m1s）。进一步确认MarketStatsApiService的进程级marketSession不核对当前账号，已改为凭据指纹绑定的唯一缓存，每次使用核验登录/过期，认证完成重验身份，不重发业务请求；通知页账号变化清空列表、关闭全文并取消旧读取。2665的认证4项和Browse/通知4项测试随后全部通过（1m40s），27971父APK通过（1m21s）。

2026-09-09 市场管理43822与补充后的98391测试通过，后者2项全部执行，无失败/错误/跳过。管理加载绑定账号，隐藏分类不自动请求；撤回失败保留确认与目标，等待禁止重复，切号清旧列表，离页取消待跳转。58969父APK通过（1m10s），484010643 bytes，时间10:29:59，SHA-256 `7E84FFC16E3E0AA55FE841F7415FC20F8B2548E787CDE37F0BE273B180B57E19`。没有执行真实撤回。Repo发布增量正在实施：原ViewModel唯一提交状态、调用时快照与防重、取消传播、草稿旋转恢复和未保存返回保护、贡献者描述权限、分类重载与滚动确认；测试和新APK待验证，Artifact发布及安装registry等剩余队列不变。

2026-09-09 Repo发布首轮97343因在非协程调用挂起的账号读取编译失败，移入原提交协程后源码通过；60988的一项测试因Mockito对Kotlin Result的thenAnswer装箱及Android日志桩失败，改用类型确定的thenReturn后12914的2项测试全部通过（38s，无失败/错误/跳过）。67156父APK通过（53s），484011263 bytes，时间10:43:31，SHA-256 `B129271730D853367C6BCED522F255CFD14C90ED975E49A95728E411C248ABC7`。Artifact发布下一增量45521测试中：同步占位、错误与取消终态，仓库地址变更清旧Release/资产并取消读取；表单等待禁用、后台弹层约束、滚动确认、未保存返回、本地制品读取错误与重载。上传后登记失败的精确恢复、旧Release附件发布及其余反审仍未闭合。

2026-09-09 Artifact目录45521的2项测试通过（1m29s）。补成功返回与登记快照后，29809的目录2项及恢复3项全部通过（4m2s）：同内容复用、不同内容保留旧资产、原账号仅登记不调用GitHub上传。随后补请求结果边界：市场HTTP类型明确区分拒绝，写请求不自动重定向或连接重试，下载统计保持单独语义；未知登记禁止重发，关闭说明不解除当前页占位，原账号不匹配但尚未发送可在恢复账号后重试。39942正在验证恢复与HTTP分类5项。仍未生成包含Artifact批次的新APK，且跨进程未知提交恢复、完整账号生命周期、其余发布叶子与registry更新须继续反审。

2026-09-09 39942的恢复3项/HTTP分类2项全部通过（1m52s）。补旧Forge弹窗关闭不重置活动提交、服务完成进度由ViewModel接收结果后发布、待确认登记时锁定表单后，74238的目录/状态3项全部执行通过（1m31s）。41429父APK构建中；文档501文件0问题，相关差异空白检查通过。下一安装增量已确认：`findPackageFile`仅扫描JS，TS/HJSON来源投影、发布和删除缺失；普通导入仅按包名查重却按文件名覆盖目标，可能覆盖同文件名的另一包；市场更新仍先删除。须在原PackageManager与PackageScanPublicationGate内闭合文件准备、原目标校验、发布与registry状态，不能把ToolPkg引擎销毁放进initLock。工具箱卡片延迟导航可重复排队和固定高度大字体风险已定位，尚未修改。

2026-09-09 发布批次41429父APK通过（6m12s），484014115 bytes，时间11:12:38，SHA-256 `2FC817820786D3B4ECA5CF870D354F2E512A74156001ACB87A233C13FC313E40`。这是该批已核验产物，未安装或执行真实发布。安装下一增量确认`parsePackageCandidate`只接纳JS/ToolPkg，TS/HJSON导入后刷新或重启会从registry消失；应同步修复来源定位、扫描格式、唯一目标、同文件名冲突与原子发布。整体Goal active，P6d–P6g与前序剩余叶子继续，父仓库和libraries/terminal均未暂存、提交或推送。

2026-09-09 普通脚本安装增量已实施：独立完整文件准备、同目录原子替换与失败恢复，在原registry发布锁内核验声明身份、旧SHA和文件名冲突；市场更新移除先删除。扫描/来源定位覆盖既有JS/TS/HJSON，来源索引每次投影只解析一次文件集合；没有新增TS编译器。62165与66021各12项测试通过。随后复用原环境变量校验，已激活脚本更新缺必填配置时保留安装与启用意图、撤去活动工具；类型化已安装结果让市场先记录来源并刷新，再显示需配置原因。环境校验抽取、部分完成反馈和跨扩展名失败恢复补充仍待本轮验证；最新APK仍为41429。普通启停/删除并发、ToolPkg状态发布、市场标记与其余扩展叶子仍需反审。

2026-09-09 安装补充93165的13项测试全部执行通过（4m39s），无失败/错误/跳过；85955父APK通过（1m59s），484014115 bytes，时间11:48:28，SHA-256 `A18E4FB592CCE5DD60514B680A0887AD9C6828DF0496B46B4E36D0CC7F7C723B`。随后市场标记改为完整写入并同步后原子替换，失败保留旧来源。工具箱入口参照同路径Operit组件，保留既有主题/图标/路由；去除延迟导航协程、回调跟随当前入口、卡片允许随大字体增高并消除图标重复朗读。此两项补充待验证。ScreenRouteRegistry现有16项宿主工具，另有动态ToolPkg入口；Shell键盘发送可重复执行、等待时新输入被清空、历史读写为空实现，SQL查询缺同步占位检查已定位，尚未修改这些叶子。

2026-09-09 标记19669的2项测试全部通过（1m20s），63095父APK通过（1m1s），484014115 bytes，时间11:53:22，SHA-256 `F44173DC5BDA88940C4501CAD9756BD264678E0D9E94D733FF2899E50B236B86`；文档501文件0问题。Shell下一增量76027测试中：ViewModel统一草稿/执行/最近100条会话历史，防重复与迟到清草稿、历史建议真实读取、历史清除确认、后台弹层隔离、48dp预设按钮。原历史持久化代码从未实现读写，本批保留会话内语义并清理这些空入口，没有新增磁盘命令存储。Shell布局/输出、工具箱其余叶子及扩展registry等剩余反审继续。

2026-09-09 Shell76027的3项测试全部通过（1m24s，无失败/错误/跳过）；补完整命令与可选择滚动输出后32418父APK通过（1m42s），484014771 bytes，时间12:00:39，SHA-256 `3E74BFE13F4937E4B7B19B620119BB099CC105C55ECB0E1D8A00EF4EFC7A6B37`，com.kiyori / 45 / 0.1.0。SQL下一增量52615测试中：原ViewModel同步防重、代次释放、翻页绑定结果查询和页大小，SELECT/CTE外层分页、PRAGMA/EXPLAIN直接读取、页大小显式校验、后台弹层隔离、参数面板滚动和正文错误提示。SQLite内存实证复现PRAGMA/重复LIMIT语法错误及页大小2改4跳过第3/4条；参数快照并不承诺跨页数据库一致性。其余工具箱叶子及P6c/P6e–P6g仍需继续。

2026-09-09 SQL52615的4项测试全部执行通过（2m44s），无失败/错误/跳过；20228父APK通过（1m4s），484015307 bytes，时间12:09:12，SHA-256 `265DF3D9DE7D0F8B8BC8FC459067A5DF273066FA5FC23CEA211B5CD9861CA303`。这是当前最新已核验产物。SQL Canvas表格的无障碍、单元格查看/复制及更多复杂SQL边界仍需继续，不将首轮分页修复标成整页完成。日志下一增量初查：清除无确认/无结果，复用的KiyoriLogger.resetLogFile为启动入口，会吞删除失败且不清所有包日志；导出结果3秒自动消失且取消捕获为普通错误，读取计数与实际导出是两遍活跃文件，尚未修改日志源码。全部改动仍未暂存/提交/推送，Goal active。

2026-09-09 日志增量23595验证中：显式清除与快照复用KiyoriLogger写入队列，清除失败可观察且只处理当前应用文件；导出计数/正文来自同一临时快照，取消传播并清理快照。原ViewModel持有导出/清除互斥状态，清除成功才关闭确认；路径结果手动关闭，后台页面不弹层，去重复标题并统一卡片/滚动布局。三个文件操作和两个页面操作测试及架构检查待核验；未运行真实日志清除或导出。

2026-09-09 日志20875的5项测试全部执行通过（1m38s），48786父APK通过（1m59s），484017503 bytes，时间12:27:36，SHA-256 `B0BA43C921D64D9E02CA5E803F07D48723BE13779092CF27B60FE72740B7ADA2`。完整架构85933曾因快照漂移失败：逐项审阅本轮Workspace/Env测试、普通脚本持久化与Shell空历史入口移除、日志原owner新增API，以及已有d3d1c2c8数据库singleton和182ff876统计面板迁移后更新精确快照。m05a2/m05b行为测试4项通过，83689完整架构命令PASS（phase=m03）。日志设备导出与清除仍待验证。

2026-09-09 工具测试页首批实施中：参考Operit f323d6c50fa661837fad06d4618462861779b562 同路径ToolTesterScreen，沿用分组与主题，改为单层网格、可增高卡片和正文完整查看/复制。新增页面ViewModel同步占位、用例身份、串行批量、真实范围确认、系统/UI单项运行、停止后续调度与异常终态；独立会话目录，ZIP位于源外，清理不再指向公共测试根。21586执行5项行为/目录测试；真实网络、设备操作未执行。下一个反审点为滚动后输入用例焦点与取消前未启动状态。工具箱其他叶子及P6c/P6e–P6g仍未完成。
