---
fork: https://github.com/Kiyori-CN/Kiyori
upstream: https://github.com/AAswordman/Operit
status: verification_pending
---

# GPT-5.6 可恢复执行与统一模型能力

## 2026-12-17 子智能体预算与自定义设置

- 从 `main / e9851c299` 和交接的 19 个文件起步。核对工具参数与权限交集、Fork 历史、单步直答与工具续步、续聊预算和部分回答归属，验证五项自定义设置与八组资源。
- 沿用 Room 34、现有偏好和调度器。重点防止空白名单扩大权限、跨回合返回旧内容和窄屏数值误读。版本与终端子模块不变，撤回使用本次提交的反向提交。
- 先运行 `:app:compileDebugKotlin` 与 `:app:testDebugUnitTest` 定向回归、文档与正式准备检查，再串行运行 `:app:assembleDebug --no-daemon --console=plain` 核验实包。真机键盘、多语言大字与真实模型派发保留 `verification_pending`。

### 回归结果

- 子智能体新建默认只读，保留 Room 34 的列定义和已有权限设置。按回执交付中止与失败时保存的可见正文，移除按消息时间猜测归属的逻辑。Fork 摘要模式不复制最近原文。参数、预算、筛选与查询语义见[执行契约](../../doc-src/contracts/ai_execution.md#子智能体模式)，数值范围见[使用指南](../../user-guide/getting_started.md#使用子智能体模式)。
- 扩展回归发现计划模式「补充说明」直接调用 Material 输入框，改用同一公共组件，保留原有三行限制。修正新增测试的 Robolectric 调用与状态枚举导入后，固定源码运行 `:app:compileDebugKotlin`、`:app:testDebugUnitTest`，9 类 106 项全部通过，无跳过。覆盖子智能体核心、调度、卡片、设置交互、对话详情、计划模式、消息收尾、第三轮审计和共用输入框契约。
- Robolectric 以西班牙语 320 dp 窗口验证非法输入、上下界、应用按钮、键盘完成动作和切换预设。八组 `strings_subagent.xml` 中 4 个新键均唯一非空，范围提示与错误占位符匹配。未安装到设备，真实输入法、各语言大字布局与在线模型仍待验收。
- 串行 Debug 构建及 `check_android_mode.py` 通过。首次审计误用了 Android 通用 Debug 证书，改用[Android 专项独立核验的项目证书](../android_focus/index.md)后 `audit_android.py` 通过，签名配置不变。实包为 `com.kiyori / 0.1.0 / 1 / arm64-v8a`，V2 单签名，90 个原生库和 ZIP 均通过 16 KiB 对齐检查。大小 570833337 字节，SHA-256 为 `d0176f0fd3e52defb0cd440c0c31e4be1af1071b7910ed842dd577c9df4aa977`。

## 2026-12-17 子智能体审计与历史对话引用

- 从 `main` / `130d198b4` 和交接的 26 个文件起步。核对派发前拒绝、工具范围、熔断、审批暂停与恢复、单轮和会话统计，验证三类历史列表共用的引用入口与附件发送边界。
- 沿用现有权限、消息、附件与抽屉组件。重点防止旧回合污染续聊、引用落到其他对话、手势抢占和语言资源缺失。不变更 Room、版本、子模块或设备。回滚用本轮提交的反向提交。
- 先运行 `:app:testDebugUnitTest` 定向回归，再串行执行 `:app:assembleDebug --no-daemon --console=plain` 并核验实包。小屏大字、输入法、手柄排序与短滑、拖出和取消、真实模型派发与审批为 `verification_pending`。

### 本轮回归与实包

- 修正交接测试引用的旧接口。首轮编译期间代码有变动，62 项中排队取消的活跃时间断言失败，测得 9 ms。未取得回执的取消与提交失败现走统一结算，未开始执行时活跃时间及本轮用量为零。运行期查询不再带入上一轮停止原因。
- 固定源码后 `:app:testDebugUnitTest` 定向执行 12 类 115 项，全部通过，无跳过。范围包括子智能体核心、调度和卡片，计划模式与详情，历史列表展示、项目抽屉、粘贴与引用附件、附件解析和思考块处理。审批测试以可控时钟模拟等待 150 秒、活跃 5 秒，并验证待审批时中断和同成员续聊。Compose 在 Robolectric 360 dp 窗口验证共用行点击、长按菜单和右拖投放，另测密度换算和取消。
- 八组 `strings_subagent.xml` 各 81 个键，键名、非空和格式占位符检查通过。文档结构与正式开发准备检查通过。旧日志无法区分历史权限收紧的具体开关，后续从派发事件核对。
- 串行 Debug 构建通过，`check_android_mode.py` 与 `audit_android.py` 核验 `build/android/app/outputs/apk/debug/app-debug.apk`，原生 `com.kiyori / 0.1.0 / 1 / arm64-v8a`、V2 签名、90 个原生库和 16 KiB 对齐通过。实包 579194397 字节，SHA-256 为 `c6ae0d73edefcad710cf92dbd99eb4df4faed053adaf0491f4ebcedaf6de123d`。未安装、未调用真实模型，设备与服务验收仍为 `verification_pending`。

## 2026-12-16 子智能体 Phase 1–3 收尾

- 从主仓 `e0c1b2723`、终端 `64b0c5b` 和已存在的修改起步。检查工具权限、工作区路径、委派、预算停止、账本清理与编队交互。终端独立交付，父仓固定 gitlink，回滚按相反顺序反向提交。
- 先执行 `:app:testDebugUnitTest` 子智能体与相关回归，验证 Room、审批、T4 分支与卡片，再串行构建并核验 Debug 实包。按本轮要求跳过 Lint，不改版本、不发布。设备与真实服务单列证据。

- 2026-12-17 修正设置常量、工具目录和测试时钟，统一真实目标、环境及多路径判定。按回执约束监控，续聊读取当前预算，工具结果按序触发熔断。补齐消息删除事务与结构化失败卡片解析。
- 首轮编译发现 3 个无效常量。第二轮 91 项中，新增的消息删除与失败卡片断言各失败一次。主代码与测试编译期间有交叉修改，需用固定输入重验。

- 2026-12-17 固定输入后 `:app:compileDebugKotlin` 与 `:app:testDebugUnitTest` 通过。主应用 22 类 151 项，含上述两项、子智能体、工具代理与调度、生成速度、用量、文件写入、审计、Room、详情、计划模式、滚动手柄和浏览器。终端以 `KIYORI_PTY_WSL_DISTRO=Ubuntu-26.04` 执行 `:terminal:testDebugUnitTest --rerun :terminal:assembleDebug`，23 类 101 项通过。两端均无失败或跳过。终端 `main` 已推送 `0150ad6`。
- 八组 `strings_subagent.xml` 各 67 个键，唯一性、非空与占位符一致。内存 SQLite 校验通过完整迁移的备份探测语句，缺少任一新增权限列或步骤表时均拒绝。Robolectric 覆盖消息按条、截断和清空的跨对话隔离，T4 覆盖未绑定拒绝、执行型成员默认不委派、工作区内 `create_file` 单次写入和越界拦截（真实工具逻辑、替身写入器），以及预算和熔断分支。
- 串行执行 `:app:assembleDebug --no-daemon --console=plain`，经 `check_android_mode.py` 与 `audit_android.py` 核验 native 单启动入口、`com.kiyori / 0.1.0 / 1 / arm64-v8a`、V2 证书及 90 个原生库的 16 KiB 对齐。APK 575112273 字节，SHA-256 为 `0766dfbc015890de59ce87fd38215e9096aab50285d39d333928e5354f6977cc`。
- 本轮未运行 Lint。ADB 未发现已连接设备，未安装或启动应用。真机 T4、整库覆盖升级、真实模型与审批交互、小屏大字及多语言视觉验收为 `verification_pending`。

## 2026-12-16 编队与步骤账本验证

- 从 `main` / `e0c1b2723` 和工作区既有 27 个文件起步，保留原修改，回滚仅反向应用本轮增量。起始范围为子智能体、审计并发、Room 34 和详情统计，不安装、不变更产品版本。
- 先更新终态续聊与审计锁断言，覆盖权限上限、轮次汇总及并发写入，再排查编译和 Lint，串行构建并核验 Debug APK。设备升级、真实服务与交互保留 `verification_pending`。
- 修正权限缓存和白名单空交集、失败回滚误删共享文件、忙碌拒绝提前升级、跨成员搜索与写入口。沿用详情页的 `WorkspaceTabs`、可横滑筛选和更多菜单，覆盖小屏大字与消息独立加载。首轮 47 项有 6 项失败，包括 2 项权限回归及 4 项过期的详情页交互断言。修正后第二轮 49 项通过。
- 首轮 `:app:lintDebug` 报 20 个错误。新增编队时间格式改为观察当前配置，详情导出沿用旧版的 3 处资源读取也改为 Compose 可观察资源。经用户确认，扩展到其余 16 处。浏览器显式判断 API 34，计划卡片观察语言变化，应用与终端滚动条仅在读取尺寸的内层使用约束，补齐模型设置翻译。终端以独立 `main` / `64b0c5b` 为基线，仅改本地滚动条，父仓库保持原 gitlink。
- 2026-12-16 扩展回归通过。执行 `:terminal:testDebugUnitTest :app:testDebugUnitTest`，主应用选取子智能体包、`SubagentUiTest`、`ConversationDetailsTest`、`AgentProjectTest`、`ConversationAuditPayloadLifecycleContractTest`、`NativePlanModeAndChangesTest`、`KiyoriScrollHandleTest`、`BrowserSurfaceCapturePolicyTest` 和 `BrowserScreenshotPolicyTest`。主应用 75 项，终端 101 项（`KIYORI_PTY_WSL_DISTRO=Ubuntu-26.04`），无失败或跳过。正式准备检查通过，8 组语言的 9 个相关资源键均唯一且非空。
- 验收重点为不同父级权限交集、单会话序号完整、迁移回填、原生续聊和步骤统计。Room 测试在 Robolectric 上执行，覆盖 12 个子会话、4 路并发追加、已有审计快速检查和回收。未覆盖真实密钥签名重建与整库设备升级。
- 2026-12-16 再次执行 `:app:lintDebug` 通过，0 个错误、3950 条警告、83 条提示。沿用原基线。随后串行执行 `:terminal:assembleDebug` 与 `:app:assembleDebug --no-daemon --console=plain` 通过。终端本地修改参与此次构建。
- 实包经 `check_android_mode.py` 和 `audit_android.py` 核验。首次审计因系统 Java 版本不符停止，按构建选中的 JDK 27.0.1.0.2+1 和[独立证书记录](../android_focus/index.md)复核通过。native `com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、V2 签名、90 个原生库和 16 KiB 对齐均通过。APK 570808401 字节，SHA-256 为 `56fe6c330eb29d41066049d7ab85cbaba051f6df332f34872faf2d22a2336657`。

## 2026-12-16 子智能体续聊与对话计划

- 基线与范围：从干净的 `main` / `b91a645aa` 审阅 v2 补丁，核对清单、原件与应用后的文件摘要。沿用 Room v33、原模型及权限路径，不涉及版本、设备数据或子模块。回滚以本轮独立提交的反向提交为界。
- 计划：先核对回合统计、准入与取消顺序，再验证排队、等待、中断和下一回合的隔离，最后收口目标与任务原子更新、界面状态和工具说明。
- 验收：对新旧回合交接、重复中断、任务回滚及显式状态补回归，检查工具注册、文档与仓库门禁，串行构建并核验 Debug APK。真实模型、后台审批及设备交互单列 `verification_pending`。
- 合入结果：14 个补丁文件的原始及应用后 SHA-256 均匹配清单。补齐回执与取消归属、冷启动后台续发用量、审批与排队交接、目标和任务原子更新，统一八组语言资源的阶段提示。契约见[对话计划](../../doc-src/contracts/ai_execution.md#对话项目目标与任务规划)和[子智能体模式](../../doc-src/contracts/ai_execution.md#子智能体模式)。
- 2026-12-16 定向验证：`:app:testDebugUnitTest` 涵盖发送与重新生成、用量、协调器、子智能体、项目计划、工具注册、输入投影及 R2-15 / R3-08 等 12 个测试类，共 75 项通过，无跳过。M-05A2 正反例测试 2 项通过。
- 架构检查：共享阶段展示移入 `ui/chat`，同步登记一个语义色使用方及对应导入数。`check_architecture_boundaries.py` 仍失败。与 `b91a645aa` 干净克隆逐项比较，按实际缺失和多出的导入对比 ARCH041，其余报错按原文比较，两边均为相同的 35 项，未新增违规。
- 2026-12-16 串行执行 `:app:assembleDebug --no-daemon --console=plain`、`check_android_mode.py`、`audit_android.py` 通过。主应用按[独立证书记录](../android_focus/index.md)校验，`com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、V2 签名、90 个原生库及 16 KiB 对齐通过。APK SHA-256 为 `8f960f5d236b60c0ace45ff2366d32178afe1335775db1b22b4a48369540ad61`。

## 2026-12-15 工作区长任务与工具闭环

基线 `main / 709c51d10`，工作区干净。以本轮提交为独立回滚单元，不改数据表、权限、版本或终端子模块。

- 对照两次对话的脱敏事件序列，定位第 64 次完成后本地拒绝下一次请求的路径。改用迭代驱动、有限并发、临近上限提醒与只回答的最后一步，长任务由用户显式选档。保持取消、历史闭合、工具账本和子任务边界。
- 验证 Android 文件摘要、整行编辑、复制与归档环境，改善环境探测、浏览器截图与失败反馈。不安装工具链、不更改设备 Git 配置、不代为发起付费请求。
- 以定向 JVM、脚本行为、文档检查、串行 Debug 构建及实包核验为本地验收。真实模型、设备交互及远端 CI 分开记录。

### 诊断与决策

2026-12-15 的有界导出标为 PARTIAL。第一轮 64 个 HTTP attempt 均完成，141 次工具调用中 122 次成功、
19 次失败（含预期反例）。第 64 次模型响应要求创建文件，工具已完成，准备反馈时由宿主拒绝第 65 次请求。
第二轮另有 28 次完成的请求，不能合并计为一次超限。首轮请求体从 26297 增到 422570 字节，
最后两次分别耗时约 22 秒和 20 秒，不能据此认定网络超时或推算实际费用。

参考 [DeepSeek Harness 循环](https://github.com/deepseek-ai/deepseek-harness/blob/master/packages/core/agent-loop/src/agent.ts)
和[调度器](https://github.com/deepseek-ai/deepseek-harness/blob/master/packages/core/agent-loop/src/tool-calls.ts)，
采用逐步执行与顺序发布。移动端保留独立费用边界，详见[长任务合同](../../doc-src/contracts/ai_execution.md#长任务与单轮请求上限)。
报告中两次摘要调用传入的是预期哈希，复制丢参位于脚本包。新增预期值比对、精确片段编辑、归档源保护与脚本参数回归。
编译器缺失、外网、共享存储 Git 对象写入、终端重建与后台页面调度仍取决于运行环境。

### 本地验证与待验收项

- 2026-12-15，`:app:testDebugUnitTest` 定向扩大至 26 个类、242 项通过，无失败或跳过。覆盖 10000 步控制流夹具、
  四档预算、重复失败、取消、并发顺序、DeepSeek Chat 末步实际请求体、协议重放、摘要、编辑及 ZIP 往返。
  控制流夹具不发起真实请求，也不代表实测耗时。
- `tsc -p extensions/tsconfig.json` 输出到任务目录，`node --test` 覆盖 builtin_reliability、terminal_input、
  terminal_timeout、ai_tool_feedback 四组，67 项通过。文档检查 643 个文件无问题，正式开发准备检查通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功，Debug APK 565689123 字节，
  SHA-256 `d97fcb26f8c2fe0df5a2ecb5e89eeb0756cee01a6aedc2fb1475d077d84bd9bd`。核对包名、版本、签名、native 模式与 JNI，
  三份预置脚本与 TypeScript 编译输出逐字节一致。
- `verification_pending` 保留真实 DeepSeek 多步任务、用户取消与恢复、设置页与 TalkBack、真实共享存储、
  终端和 OEM WebView 的 Canvas/滚动截图。Android 14 起核对后台 PixelCopy 与同页前台像素，
  低版本单独核对原离屏绘制及单色警告。未操作设备、部署或启用远端 CI。

## 2026-12-14 AI 核心、设置与多协议联合审计

状态：实现与本地验证完成（定向 Android JVM、Rust 单测、文档检查、串行 Debug 构建与实包核验）；
真实供应商、设备交互与远端服务保持 `verification_pending`。基线 `main / 35120c4af`，保留并接续
既有未提交的计划提示 stage、当前轮去重、媒体投影、记忆安全 footer、工具目录与产物策略修复。
保持包名、版本、备份兼容格式、JNI/AIDL 与子模块不变；不操作设备、真实账号或生产服务。

### 实施结果

- **提示与当前轮**：`NativePlanModePlugin` 仅在 `after_compose_system_prompt` 追加一次，不再覆盖基础模板、
  角色卡、工作区规则或产生三份重复；最终当前用户轮在 finalize/去重/合并后统一追加
  `<conversation_plan_state>`，真实请求与 token 估算共用同一投影，群组编排、子任务、无当前输入不改旧历史。
  `historicalMedia` 只在历史尾部确为当前 USER 时保护最后一条（不要求 hook 后正文相等），无变化时保留原对象。
- **状态机与资源**：新增单轮连续恢复上限 3 次、Provider hop 上限 64 次（子任务按预算放宽），纯思考/截断工具
  恢复不再无界递归；前台服务引用按回合 finally 配对释放，空闲取消不误减；`releaseChatInstance` 幂等释放执行
  上下文、流、工具任务、`initScope`/`toolProcessingScope` 和服务缓存；`TokenStatisticsDelegate` 按 chat 绑定/解绑
  collector 且只重置目标会话；`ChatViewModel` 清理回调并按 service 归属 chat 回写处理状态。
- **压缩与历史**：发送/手动/切片压缩共用互斥锁；`ROUTE_CHANGED` 校验使用 effective override；发送前附件估算纳入
  文件名/MIME/正文；删除/编辑/变体/工作区/角色卡绑定补齐破坏性历史钩子与窗口刷新；后台取消和失败保存按
  `state.chatId`；群组分支完成或透传 `submissionDeferred`，异常/取消不遗留等待方；发送准备移除主线程 `runBlocking`。
- **工具与媒体**：`ToolExecutionManager` 用只读并行波次 + 写操作屏障替代并行/串行裸并发，中间/终态发布共用
  `ToolResultPublication` 互斥与失败锁存，拒绝上下文结算账本终态；`ALWAYS_ALLOW` 先落盘再释放权限锁；
  `ImagePoolManager` 两段式采样解码、MIME 校验缓存、内存/磁盘容量解耦；图片入池失败走回退；附件限制 64 MiB、
  @mention 限制源文件 1 MiB / 输出 32k 字符、无扩展名回退 `.bin`、属性/边界转义并在 UI/WebChat 对应解码。
  `AIMessageManager` 使用 applicationContext，摘要尾部回放封顶 2,000 字符；`PackageDiscoveryCatalog` 同名去重并在
  原生模式只保留 `use_package` schema 一份，移除提示词演示 `sleep`，原生模式继续携带记忆安全 footer，无工具时不注入
  产物策略。工具结果标签由 call ID 确定性派生，实时发布与 follow-up 共用调用身份/重放属性。
- **协议与取消**：OpenAI-compatible Chat 对明确 HTTP 429/5xx 拒绝有限重试并遵循 `Retry-After`/退避，每次重新取 Key；
  传输未知、408/409、其他 4xx 与已读响应体不重试。`RateLimitedAIService` 转发 usage/replay 能力并透传事件通道；
  `ProviderStreamSessionGate` 按会话隔离并发取消；`MultiServiceManager` 缓存忽略 Key 游标，支持 RANDOM 轮换。
  字面量 `"null"` 不再被吞，tool-call 空正文写 `JSONObject.NULL`，Responses 图片帧覆写而非拼接，重复媒体不崩，
  外部取消会远端 cancel 并收口本地状态。Claude 去除 4 KiB `peekBody`、取消不回滚、schema 补 items/enum/稳定顺序、
  max_tokens 覆盖 5.x/中转、SSE error 保留类型并修正 1h beta/trace；Gemini 补 schema/grounding/转义/DEBUG/
  requiresThinking；Kimi/DeepSeek 修复 thinking、usage、按 call ID 精确关闭；`ModelConfigConnectionTester` 按
  `requiresThinking` 探活；AI 工厂接入 Llama 六项配置，限流器改单调时钟。
- **协议之外的数据与设置**：`ModelConfigManager` 所有写入进入维护锁与单次 DataStore edit，读/写/导入做协议校准、
  Max 模式兼容迁移与重复 ID 去重，损坏标记进程级共享，关闭自动总结不受异常阈值阻断，参数更新做防类型转换；
  `EndpointCompleter` 与 Rust `complete_endpoint` 只改 path 保留 query/fragment；模型列表 URL 同步保留查询串。
  设置侧自动保存失败清理、服务商切换凭据/Key 池/专有开关隔离、防抖注册/离场 flush、参数校验/刷新、直连测试
  `AIService` 释放、外部 HTTP 示例 Token 遮罩、TTS 多行草稿、STT 乐观删除/双重 inset、ViewModel 生命周期、唤醒词/
  Waifu 草稿、工具 ASK 覆盖、统计 0 价/负价/时间窗、主题语义色、搜索关键词与资源化路径等见
  [设置专项](../kiyori_settings_information_architecture/index.md)。

### 验收与边界

- 定向 Android JVM：65 个测试类、**398/398 通过**，零失败/错误/跳过，覆盖新补的协议、状态机、工具/媒体、
  配置数据与设置逻辑/契约测试及关键既有回归；最终日志 `work/audit-20261214-tests-final.log`。
  Rust `cargo test -p kiyori_core --lib`：**135/135 通过**，包含端点 query 补全与工具发现共享夹具。
  文档检查 `check_documentation.py --repository . --base 35120c4af`：643 份 0 问题；
  `check_formal_readiness.py --require-main`：PASS；`git diff --check` 通过。
- 串行 `./gradlew :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`（2m 47s，429 任务），
  标准 Debug APK `561607847` 字节，SHA-256 `077dba7aa088203c9b903d3e871b0d95745c72a36b3ee8135f954702d9d3fd8e`，
  `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`；`tools/android/audit_android.py` 用既有可信证书锚点核验通过，
  V2 签名、ZIP/ELF 16 KB、运行时/JNI 与内置无障碍合同通过，报告 `work/audit-20261214-apk-audit.json`，
  `deviceVerified=false`。日志位于 `work/audit-20261214-assembleDebug.log`。
- 未在范围/未完成：功能绑定映射的备份格式扩展、按模型的上游元数据持久化、双状态机与巨型类彻底拆分、
  媒体滑动窗口持久化、其余目录的完整 i18n/视觉重构，以及真实供应商 429/5xx/取消矩阵、真机与远端 CI。
- 回滚：本轮为一个可 revert 提交；无数据库 schema 或备份格式迁移，回滚不影响已有用户凭据和对话数据。

## 2026-12-10 HONOR 像素复测后的截图修正

本轮基线 `main / 104576c93ecaf69db228a4eb990362db6516a2af`，起点干净；实施期间出现的
未跟踪 `.agents/` 为范围外内容，保留且不混入提交。沿用本次任务的提交推送授权；
用户明确选择自行在 HONOR 复测，Agent 不安装或操作设备。

### 实测事实与修复设计

- 用户已验证 mounts、双流诊断、流保留、创建摘要、编辑差异与等待预算；Canvas 参考像素
  非白约 99.9%，软件截图却稳定为白板；普通 DOM、CSS 合成层与隐藏 Canvas 的绿底均正常。
  因此上一轮截图接口/构建通过不能算像素验收。旧 `WebView.draw(Canvas)` 路径已移除。
- 同一 WebView 后台 anchor 的父容器 `alpha=0` 且不聚焦；截图复用 Shell 的 OPEN_BROWSER
  呈现页面并关闭抽屉，不创建第二浏览器、不请求屏幕录制、不使用 canvas.toDataURL 降级。
- 等待 WebView visual-state 和窗口真实 draw/提交：API 29+ 使用帧提交回调，API 26–28
  在实际 draw 后等待后续帧；随后 PixelCopy 仅采集该 WebView 所属窗口区域。
- 视口、文档与所属窗口改变即失败；坐标先校验可见区域，禁止 PixelCopy 隐式裁边后放大。
  整页保持原视口，按滚动分块拼接；限制 1600 万像素、64 块与总时限，恢复本次仍持有的滚动。
  取消后未结束的 PixelCopy 继续持有目标 Bitmap，迟到回调负责回收，不提前释放写入中的内存。
- 成功的 code_runner 省略重复 `output`，保留兼容 `data` 和独立 stdout/stderr；失败仍保留
  合并输出及诊断路径。JSON 的合法斜杠转义不做全局替换，回归按解析后的字段比较。

### 可复用 HONOR 回归

[像素回归脚本包](../../../apps/android/src/androidTest/js/browser_surface_capture_probe.js)
是测试用自定义脚本包，不进入生产预置清单。导入并启用后通过 `use_package` 发现
`browser_surface_capture_probe:run`。它新建带 Kiyori Pixel Regression 标题的专用标签，
在本次 Android 产物根 `browser/pixel-regression-<timestamp>/` 保存测试页、PNG 和 report.json。

| 探测 | 判定 |
| --- | --- |
| A：Canvas 红色，再改蓝色 | 两张 PNG 中心分别为红/蓝，容差 12；不能两次保持白板 |
| A：selector=#c | 裁剪 PNG 为蓝色 Canvas，不包含浏览器 chrome |
| B：普通红色 div | PNG 中心为红色 |
| C：普通红块与 translateZ(0) 蓝块 | 左/右采样分别红/蓝 |
| D：隐藏 Canvas，DOM 绿底 | PNG 中心为绿色 |
| 三屏高红/绿/蓝 DOM 整页 | PNG 上/中/下采样分别红/绿/蓝，滚动恢复 x/y=0 |
| 人工视觉核验 | 对每张 PNG 调用 read_file(direct_image=true)，确认内容、边缘、尺寸和拼接接缝 |

脚本不修改原游戏；测试图与报告保留供审阅，结束后手动关闭专用标签。全页为逐帧滚动采集，
动画与 sticky/fixed 元素可能在各块重复，不能解释为同一时刻的整页画面。
另提供 `BrowserSurfaceCaptureAndroidTest` 的真实窗口 Canvas 像素、DOM 合成层和透明容器拒绝
断言；其编译与设备执行分别记录。设备执行不能以 JVM/构建替代。

### 验证状态

- TypeScript 编译及 54 项 Node/SDK/真实 PTY 回归通过（0 失败、0 跳过）；成功结果缺少
  重复 `output` 的断言通过，失败诊断保持原契约。
- `:app:testDebugUnitTest` 定向运行截图几何、工具结果发布和预置包元数据三组测试，
  共 19 项，0 失败/错误/跳过；`:app:compileDebugAndroidTestKotlin` 通过。
  `BrowserSurfaceCaptureAndroidTest` 仅编译，未安装或执行。
- `:app:assembleDebug --no-daemon --console=plain` 串行通过；实包身份 `com.kiyori / 0.1.0 / 1`，
  大小 684150887 字节，SHA-256 为
  `9df7a589adacf10c6c2e9c630e8c546679287767871b6911c2ca9b6f4741606f`。
  签名锚、V2 签名、ZIP 16 KB、80 个 native 库的 ELF 对齐核验通过；APK 中新捕获类存在，
  browser/code_runner 两份资产与生成源逐字节一致。设备标志仍为 `deviceVerified=false`。
- 正式开发准备检查通过；文档检查显式保留并排除范围外未跟踪 `.agents/` 后，620 个文件
  0 问题。直接扫描整个工作区仍会报告该无关文件的标题格式和由此造成的目录漂移，
  不为通过检查修改或收录它。本轮未新增 Markdown，无需重建目录。
- 候选新鲜克隆与远端 ref 在 Git 交付阶段核验；HONOR 像素回归为
  `verification_pending`，由用户执行。以上构建、JVM、编译和实包证据均不替代真实像素验收。

## 2026-12-10 真实会话工具闭环优化

基线 `main / 5bc31626e553f2a23c4169a011ce2d6dd33f798c`，工作区干净。
依据用户提供的真实会话诊断（事件 452/453 的 Python 失败、浏览器大响应和 Canvas 验证链路），
修复执行诊断、截图入口、返回预算、文件差异和共享挂载发现，提供有界网页运行验证。
授权实现、验证、提交并推送 `main`；不安装设备、不部署、不升级依赖、不修改游戏产物。

阶段与验收：

1. 核对脚本 SDK、终端执行、浏览器与文件结果的实际调用链，区分日志事实与模型猜测。
2. 复用原 owner 实现结构化失败、截图文件、内容预算与摘要、文件元数据、挂载映射及 Canvas preset。
3. 运行生产 JS/SDK/真实 PTY 回归与必要 JVM 测试，检查文档、串行构建并核验 Debug APK。
4. 审计精确差异和候选提交，推送后核对远端 ref。设备/WebView/Ubuntu 现场独立验收。

风险与回滚：PTY 合并输出不能冒充独立 stderr；临时源码位置必须与清理策略一致；
smoke 的 Canvas/DOM 模拟不能冒充真实浏览器。保留原 Unsupported Playwright API 与描述即文档。
回滚仅撤销本轮精确提交，不覆盖其他工作。

### 日志复核与取舍

- 导出为进行中的诊断投影，共 1264 个事件、82 次工具请求；含 36 次 `edit_file`、
  11 次 Python、7 次 Node 内联执行、7 次 browser evaluate、4 次等待和 3 次导航。
  这些是持久事件计数，不把对话正文里的复述重复计入。事件 167 的首份 HTML 为
  54831 个 Unicode 字符、60645 UTF-8 字节、1860 个物理文本行（末尾换行是否另计须区分）。
- 事件 452/453 确认 Python 失败仅剩退出码；源码显示终端捕获仍含输出，SDK 已将
  typed data 附在异常上，包层没有恢复。并非“只读 stdout”或已证实的双管道死锁。
  同一根因还影响环境探测中预期的非零结果；只恢复结构完整的终端执行结果。
- 浏览器原来已有 24000 字符条件，并非无条件落盘。等待默认重复附送快照，
  Canvas 无可见文字时还可能由空 innerText 回退成源码，放大响应。直接截图原生能力
  已存在但没有 browser 包入口，因此复用原能力，没有引入第二浏览器或 base64 旁路。
- JSON 的 `\/` 合法，不做可能破坏字面反斜杠的全局反转义。截图文件路径闭合实际需求。
- 运行预算在原始账本/审计提交后的 `ToolResultPublication` 投影，覆盖合并结果及账本重放，
  不在真实副作用提交前增加文件 IO；完整原始结果与界面/模型的有界结果分开。
- 新文件默认元数据，编辑摘要最多 60 行和 6000 字符，显式 full 可获取完整差异；
  1000 行 HTML/JS 提示运行 smoke 和真实截图。文件写入的 create-only、期望内容校验不变。
- `webapp_smoke` 提供确定性 Canvas/DOM 子集，不引入依赖。`watch` 只观察，`expect`
  才断言必须出现，避免同时观察 STAGE CLEAR/GAME OVER/Uncaught 时误判。
  保留 Unsupported Playwright API 和 use_package 的工具描述发现方式。

### 本地验证与交付

2026-12-10：TypeScript 编译通过；生产 JS/脚本 SDK/宿主 Node 与真实 WSL Bash PTY
回归 **54 项通过、0 失败、0 跳过**。包含原日志非法 Python 首行、两条流各 256 KiB、
C/C++ 编译 stderr、Rust SDK 编译失败投影、超时恢复、截图入口、预算一致性、
Canvas pending 清理回归、多个 RAF/虚拟定时器、未支持 API/死循环及完整 smoke 包调用。
Rust 编译回归使用受控 SDK 失败夹具，不称为实际 Cargo 编译。
Android 定向 JVM **30 项通过、0 失败/错误/跳过**：预算 4、文件结果 3、预置包元数据 7、
路径规则 10、结果发布 6。预置包检查同时覆盖新增工具的 HJSON/JSON 格式、双语参数描述与导出；
最终生产包专项 12 项再次通过。正式准备 PASS、文档 620 文件 0 问题，`git diff --check` 通过。
最终串行 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m 30s，332 任务）。
实际 APK `684123510` 字节，SHA-256 `61e3dc5ea631128c224a15087a57a81936980574386b4e0a6ae99ade86230050`；
`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`。`tools/android/audit_android.py`
使用既有独立可信证书锚点验证通过，V2 签名、16 KB ELF/ZIP、运行时/JNI 与内置无障碍合同通过；
最终 APK 的 browser/code_runner 脚本与源码编译副本逐字节一致。报告保存在忽略的
`work/ai-tool-feedback-apk-audit-20261210.json`，`deviceVerified=false`。
候选提交形成后执行新鲜克隆检查并核对远端 main，最终 Git 交付证据留在任务日记。

现场边界：Android 真实存储权限、WebView 图片像素/裁剪与滚动恢复、手机触控、真实 Ubuntu/PRoot
及 SSH provider 切换仍为 `verification_pending`；宿主模拟或 APK 通过不关闭这些边界。
原始私人诊断日志不进入仓库，`work/` 验证日志不提交。

## 2026-09-16 多模态与工具链路修复

本轮基线 `main / 1340c1db8bd9ba718c80677f6160bbee42ddae86`，起点工作区干净。
用户授权实现、指定 DeepSeek Responses 接口测试、最终提交推送；不安装或操作设备。

### 目标与阶段

1. **能力执行一致性**：直接媒体读取在读取和注册前校验本轮能力快照，覆盖 Android、Linux、
   SAF 与脚本嵌套工具。拒绝返回真实工具失败并闭合调用；不自动换模型、转码或改变读取方式。
2. **工具协议一致性**：原生 ToolCall 与已有 XML 模式显式编译。关闭原生开关仍可使用 XML
   工具，保留调用和结果正文，不削弱 Provider 对错误原生历史的校验。
3. **历史可继续性**：历史媒体失效或当前模型不支持时，用明确不可用说明替换请求投影；
   原始消息和审计保持不变。当前新输入继续严格检查，不暗示模型已理解未发送的媒体。
4. **真实模型探测**：验证真实调用、参数、结果回传与最终回答；禁用媒体不发起探测，
   无调用或错误答案为未验证，协议或请求错误为失败；保持固定快照、取消和清理。
5. **回归与交付**：覆盖四项开关、XML/原生后续轮、历史附件和错误路径；定向 JVM、
   文档检查、串行 Debug 构建及授权接口探测；审查后提交推送并核验远端 ref。

### 风险与回滚

- 复用能力投影、工具运行上下文、请求历史与媒体池，不增加配置或数据库 owner。
- 原生副作用身份、工具账本及 Responses 未知提交状态保持原合同，不重新 POST 掩盖失败。
- 以本轮提交为回滚单元；设备 UI、长对话现场独立验收，保持 `verification_pending`。
- 当前状态：`LOCAL_IMPLEMENTATION_COMPLETE / LOCAL_AI_REGRESSION_PASSED / REMOTE_API_PROBES_PASSED / APK_VERIFIED`；设备现场保持待验证，提交与远端 ref 以本轮 Git 记录为准。

### 已落实的链路修复

- 中英文文件工具描述只列当前可用直接参数，能力快照进入工具运行上下文并随脚本传递；
  Android、Linux、SAF 共享校验，Android 直接媒体读取补齐 20 MiB 上限。
- 工具结果发出与汇总时分别检查不可用媒体，先投影再计算结构预算；原始输出进入审计，
  不产生失配工具结果，也不让旧媒体池 ID 阻塞后续请求。
- XML 模式显式转换角色并标记完整调用，保留调用正文与真实结果，移除不适用的 Provider 私有
  元数据；原生模式保持严格配对，当前工具定义为空也不关闭历史原生编码。
- 测试使用真实 echo 调用和随机结果验证码，原生 OpenAI/Anthropic 探针要求调用身份；
  内置与原生工具分别展示，错误参数、多调用、错误续答均不算通过。思考和元数据不参与答案校验。
- 测试在 IO 调度器运行，单项 90 秒主动取消底层请求、64,000 字符响应上限、取消和资源释放
  闭合；不重试未知提交。工具续轮移除固定 300 毫秒等待。显式后端识别失败不回退冒充成功。

### 本轮验证记录

- 2026-09-16，授权 `https://api.deepseek.com/v1/responses / deepseek-flash`，共 8 次单次 POST：
  非流式原生工具两步、XML 工具两步、图片验证码识别；流式原生调用、结果续答及无新工具定义的
  后续用户轮。全部完成并返回正确验证码/答案，三次流请求均观察到 `response.completed`。
  凭据未写入文件、日志或仓库；未发送音视频，不把本次成功扩张为长期网络或 Android 现场验收。
- 文档检查 `check_documentation.py --repository . --base 1340c1db8bd9ba718c80677f6160bbee42ddae86`：
  525 文件、0 问题；`check_formal_readiness.py --repository . --require-main` 通过。
- 七种语言新增的工具模式与探测结果资源通过 XML、唯一 key、非空检查。
- 全量架构检查存在基线漂移，不能记为通过：`ARCH009/ARCH010` 的 ObjectBox 模型快照期望
  `96106B7C...`，而起点与当前 `apps/android/objectbox-models/default.json` 均为 `664D8FE7...`；
  `ARCH041` 少记录 `KiyoriToolbarAction.kt` 对 `KiyoriSemanticTone` / `resolveColors` 的两项
  既有 import。两个实际文件逐字节与起点一致，本轮不改无关模型或主题快照。新增测试的旧
  AppLogger 静态模拟已改用 Android Log 模拟，不扩大 `ARCH043` 兼容清单。
- 最终定向 JVM：95 suites / 597 tests，失败、错误、跳过均为 0。覆盖 `api.chat.llmprovider.*`、
  `api.chat.enhance.*`、`core.chat.*`、`core.config.*`、`FileMediaReadPolicyTest` 与
  `ModelNameTagEditorContractTest`；命令使用 `:app:testDebugUnitTest --tests <上述各过滤器>`。
- `:app:assembleDebug --no-daemon --console=plain` 通过，构建入口及脚本代理/播放器打包校验通过。
  标准 Debug APK 为 `487173423` bytes，2026-09-16 13:33:46（Asia/Shanghai）生成；SHA-256：
  `C0824EB3C35849CFA35F141A897467534701ED2BBF854A2F123BC784EE25F4E6`。
  `com.kiyori / 45 / 0.1.0`、唯一 Launcher、arm64-v8a、V2 单签名及 16 KiB ZIP 对齐通过。
- 精确交付允许清单为 39 个文件；凭据、临时探测脚本、日志、APK 与运行产物均不进入提交，
  `libraries/terminal` gitlink 与子模块工作区保持原状。
- 设备需复测四开关、取消测试、媒体读取失败后继续
  发送、切换模型后旧历史与长对话；不安装、不操作设备，本项 `verification_pending`。

## 2026-09-14 第二轮全提供商与流式组合深化

状态：`LOCAL_IMPLEMENTATION_COMPLETE / LOCAL_AI_REGRESSION_PASSED / APK_VERIFIED`；
真实服务与设备验收保持 `verification_pending`，提交与远端结果以本轮 Git 记录为准。
起点 `main / d08797b71cd5ae862be7997727c1a6c0da844141`，原任务开始时工作区干净；
中断恢复时接续复核同一轮 17 个未提交文件。

- 目标：审计全部注册提供商及允许协议，覆盖模型能力、思考开关和五档、流式开关、文件与工具往返，
  修复有源码或可复现实验证据的问题；验证后全部提交推送 `main`。
- 阶段一：核对目录、协议路由和当前官方资料，区分共用 Chat/Responses/Anthropic/Gemini 路径、
  供应商专用参数及本地引擎；记录不支持和未知组合，不能用模型名称推定端点能力。
- 阶段二：修复 Gemini 思考控制与 SSE/终态、Anthropic 生成终态和其他确认的参数缺陷；
  沿用请求编译、历史重放、媒体池和工具账本的唯一所有者。
- 阶段三：以参数矩阵、真实 Provider 请求编译和本地 HTTP 故障注入验证；覆盖正常完成、截断、
  坏事件、取消和工具往返，并检查失败请求不会重复 POST。按影响面扩展 AI 与文件工具回归。
- 阶段四：同步 AI 契约及必要用户配置说明，串行构建 Debug APK 并核验实际产物；审阅精确差异、
  敏感内容和子模块，形成独立提交，核对推送后的本地、跟踪和远端 ref。
- 风险：不同模型允许的思考档位及关闭能力不同，HTTP 200/流结束不等于生成成功，
  思考摘要和签名历史不可混同。新增检查必须保留已有工具身份、真实输出和取消语义。
- 非目标：不新增自动回退、降级或未知提交重发，不修改稳定标识、不操作设备、不调用真实付费模型。
  回滚点为本轮独立提交；APK、本地模拟、真实供应商、设备和远端 CI 分层验收。
- 验收：本地回归、构建、文档与 Git 交付形成证据；真实端点全模型组合、缓存命中率和交互延迟
  保留 `verification_pending`，不宣称“所有模型绝对无故障”或无实测的性能提升。

### 提供商与协议覆盖矩阵

本轮核对 `ApiProviderType` 全部 35 种枚举，并由
`ProviderReasoningMatrixTest` 穷举 35 × 4 个供应商/协议组合：目录允许项必须有保留供应商
身份的路由，目录外项必须在提交前拒绝。该矩阵证明客户端接线，不证明远端支持任意模型。

| 提供商类型 | 实际复用路径与本轮覆盖 |
| --- | --- |
| OPENAI、OPENAI_RESPONSES、OPENAI_RESPONSES_GENERIC、OPENAI_GENERIC、XAI | Chat/Responses 编译、Astra/5.6/已知非推理模型、终态、摘要、usage、at-most-once 回归 |
| ANTHROPIC、ANTHROPIC_GENERIC | Anthropic SSE/JSON、effort/budget/关闭、签名块和工具结果历史；显式 Chat 仍走共用 Chat |
| GOOGLE、GEMINI_GENERIC | Gemini 原生 SSE/JSON、2.5/3 系思考、路径/认证、usage、工具/媒体历史；Google 显式 Chat 走通用 Chat |
| DEEPSEEK | Chat/Responses/Anthropic 三协议、开关/五档、真实 reasoning 重放、文件工具与未知提交回归 |
| ALIYUN、SILICONFLOW | Qwen Chat 专用开关、参数保留、偏好错误传播；SiliconFlow budget 沿用既有映射 |
| MOONSHOT、MIMO、DOUBAO、NVIDIA | Kimi/MiMo reasoning 历史与工具闭合、豆包 thinking、NVIDIA GPT-OSS 三档上限；共用 Chat 终态 |
| OPENROUTER、NOUS_PORTAL、FOUR_ROUTER、MISTRAL | 聚合 reasoning 开启语义、偏好错误传播、现有预算/工具 ID 适配；共用 Chat/目录声明协议回归 |
| BAIDU、XUNFEI、ZHIPU、BAICHUAN、IFLOW、INFINIAI、ALIPAY_BAILING、PPINFRA、NOVITA | 源码核对工厂与目录；Chat 共用状态机，NOVITA Anthropic 复用同一 Messages 编码器；不猜测注入模型私有档位 |
| LMSTUDIO、OLLAMA、OPENAI_LOCAL、OTHER | 自定义 Chat/Responses/Anthropic 按各自目录显式路由；保留兼容端点能力边界 |
| MNN、LLAMA_CPP | 本地原生初始化/取消/生成终态、缓冲工具发布、非流式交付和 MNN IO 调度；JNI 现场待验收 |
| 动态 ToolPkg 提供商（不计入 35 个枚举） | 只读核对扩展委托的 enableThinking/stream 传递及错误边界；具体扩展实现和自定义最终输出契约待现场验收 |

### 本轮确认并修复的问题

1. Gemini 原思考开关只改变摘要可见性，关闭/五档未影响推理配置；现在按模型编译真实控制。
2. Gemini 原生请求丢失中转路径和版本；现保留路径/查询，显式 SSE，并使用标准 API Key 头。
3. Gemini 逐行 SSE 与手写 JSON 括号计数不能正确处理完整事件；现与 Anthropic 共用 SSE reader。
4. Gemini 缺终态、截断或安全终态曾可能成为成功；现在检查实际生成结果并保持一次提交。
5. Gemini 纯 usage/无 content 的终态事件曾跳过统计；现独立处理真实用量。
6. Anthropic 忽略 stop_reason；现流式和 JSON 都拒绝截断、暂停、上下文耗尽等非完成状态。
7. Anthropic 自适应思考缺少 effort，手动思考未应用五档；现接入实际参数。
8. 新 Claude 默认思考、不可关闭和采样限制未落地；现发送显式关闭或本地拒绝非法组合。
9. Anthropic 忽略 output_config，并读取已禁用的 max_tokens/budget；现保留合法对象并尊重启用状态。
10. Qwen 关闭未写 false；NVIDIA GPT-OSS 最高档错误使用 max；OpenRouter 开启未显式 enabled。
11. 三类专用提供商读取档位失败会静默改用默认；现错误传播到现有请求失败边界。
12. 本地引擎失败被当作回答文本、取消后仍可能发布工具；现先验证成功，再交付缓冲工具。
13. 本地引擎忽略非流式开关；MNN 同步推理可能占用调用线程，且 max_tokens 按展示名读取。

### 官方依据与验证边界

2026-09-14 读取的官方依据：
[Gemini thinking](https://ai.google.dev/gemini-api/docs/generate-content/thinking)、
[Claude thinking](https://platform.claude.com/docs/en/build-with-claude/thinking)、
[Claude effort](https://platform.claude.com/docs/en/build-with-claude/effort)、
[Claude stop reasons](https://platform.claude.com/docs/en/build-with-claude/handling-stop-reasons)、
[NVIDIA GPT-OSS](https://build.nvidia.com/openai/gpt-oss-20b/modelcard)、
[Qwen 错误契约](https://docs.qwencloud.com/api-reference/preparation/error-messages)、
[OpenRouter reasoning](https://openrouter.ai/docs/guides/best-practices/reasoning-tokens)。
OpenRouter HTML 抓取超时后通过其官方 Markdown 页面读取；未用第三方结论替代。

- 2026-09-14 扩大 JVM 回归：76 套件、493 测试，零失败/错误/跳过。
  命令为 `:app:testDebugUnitTest`，筛选 `com.ai.assistance.operit.api.chat.llmprovider.*`、
  `*AssistantReplayHistory*`、`*FileMediaReadPolicyTest`、`*ToolMediaInputPipelineTest`、
  `*ConversationMarkupManagerToolHistoryTest`、`*StructuredTool*`、
  `*ProviderStreamSessionGateTest`，使用 `--no-daemon --console=plain`。
- 新增请求矩阵实际覆盖 8 个 Gemini 家族的开关/五档、7 个 Claude 家族五档 × 两种交付方式；
  本地 HTTP 故障注入覆盖 SSE/JSON、BOM、多行、缺终态、截断、取消、usage 与一次 POST。
  本地生成终态策略有单元证据，native 引擎的真实加载/推理/设备调度仅有源码与编译证据。
- 本轮不重跑无关全仓 JVM、Lint 或 Release；上轮文件管理 16 项失败不是本轮已修复项目。
- 中断恢复后再次执行上述完整筛选回归，76 套件、493 项仍全部通过，耗时 46 秒；
  源码复核后未再修改运行时代码，正式开发准备与架构边界检查通过；
  `check_documentation.py --repository . --base d08797b71cd5ae862be7997727c1a6c0da844141`
  检查 521 个文档、零问题。
- 独立串行执行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，
  `BUILD SUCCESSFUL in 1m 31s`；实际 `apps/android/build/outputs/apk/debug/app-debug.apk`
  生成于 2026-09-14 12:03:35（Asia/Shanghai），485554651 字节，SHA-256：
  `3FC0E2E59121FFD0009CB37CE5C917F262FC8D4B08038C33FC34BBA6F520B483`。
- `aapt dump badging` 确认 `com.kiyori / 45 / 0.1.0`、min SDK 26、target SDK 34、
  `arm64-v8a` 和 Debug 标志；`apksigner verify --verbose` 确认 V2 单签名，
  `zipalign -c -P 16 4` 通过。APK 不进入 Git。
- 交付清单为 10 个运行时源码、4 个测试和 3 个文档，未发现凭据形态、符号链接或异常大文件；
  `libraries/terminal` 仍为 `bc4aeed3e791f0a6157496f3859f70357766f90f` 且工作区干净。
  候选提交卫生、文档链接、新鲜克隆和推送 ref 在形成候选提交后核对，结果见交付记录。
- 文件内容、工具调用身份、思考签名和缓存稳定前缀沿用已有重放链，并纳入上述回归。
  未新增缓存来源，未测量服务端命中率、首 token 延迟或吞吐，不报告提升百分比。
- 现场矩阵：为实际使用的每个供应商/协议/模型分别切换思考、1..5 档与流式，执行
  “读取文件 → 搜索 → 再次读取 → 总结 → 下一轮”，再覆盖取消/断网/后台往返，
  记录 POST 次数、工具次数、终态、usage 与耗时。MNN/llama.cpp 另测模型加载失败、
  生成失败和取消；所有真实端点、设备、动态插件及远端 CI 保持 `verification_pending`。

## 2026-09-14 绝对路径多模态读取修复

状态：`verification_pending`，源码修复与本地验证已完成。起点为
`main / 442e616630a31e1c6569c8f6cf1ec51b66c4afe5`，接续并复核上一轮四个未提交文件。

- 目标：Agent 读取图片、音频、视频绝对路径时可以使用当前模型已开启且协议支持的原生输入，
  无需人工添加附件；显式直接读取不静默改为 OCR、后端识别或媒体元数据。
- 根因：`SystemToolPrompts` 的中英文 `read_file` 动态 schema 无条件过滤三个 `direct_*`；
  上一轮只补内部 `read_file_full`；结果格式化和并行事务重放只为图片保留独立媒体位置。
- 方案选择：修复原生工具与现有媒体池、Provider 请求链。扩展脚本继续调用同一工具契约，
  不新增插件、第二媒体池、第二配置源或后台自动模型调用。
- 阶段一：统一直接媒体参数、格式判定和错误语义，贯通 Android、Linux 当前文件提供者和 SAF；
  保留文本、PDF/Office 文本提取入口，网络存储未实现读取继续明确拒绝。
- 阶段二：按配置与协议能力暴露参数，三类媒体统一在工具信封外传递，保持并行调用与历史重放闭合；
  不支持的媒体和丢失的媒体内容必须可见，不能发送“已经看过”的纯文本替代。
- 阶段三：测试参数组合、格式/容量/失败边界、混合媒体、并行工具及 Provider 请求；串行构建
  `:app:assembleDebug`，检查 APK 后精确审计提交推送；回滚点为本轮独立提交。
- 验收：针对性 JVM 测试、文档结构及候选树、Debug APK、Git 远端 ref 分层记录。
  Android 解码、SAF 授权、Linux/SSH 文件读取与真实供应商识别效果保持 `verification_pending`。
- 非目标：不改包名、持久化协议、浏览器/播放器，不安装设备、不调用真实模型 API、不修改发行附件。

### 本轮实现与验证证据

- 已完成：中英文 Agent 参数暴露、三类媒体共用读取策略、扩展类型补齐、Android/高权限/Linux/SSH/SAF
  入口接线、混合媒体顺序、并行工具与后续历史重放、配置/协议/实际本地模型能力交集及可见错误。
- 沿用既有媒体池容量与生命周期；失效历史媒体不再被静默删除后继续请求。处理方式见
  [用户指南](../../user-guide/files_and_workspaces.md#让-ai-查看路径中的图片音频和视频)，
  具体协议与格式边界见 [AI 契约](../../doc-src/contracts/ai_execution.md#绝对路径与多模态输入) 和
  [扩展文件 API](../../doc-src/package-dev/files.md#readpath--readoptions)。
- 2026-09-14 最终冻结源码回归：13 套件、110 测试，零失败/错误/跳过。其中历史重放 42 项，
  参数与能力组合、容量失败、混合媒体及真实 Provider 请求构建均有 JVM 证据；Android 解码与远端
  服务使用隔离夹具，不能作为实际识别效果证据。
- 命令：`:app:testDebugUnitTest`，筛选 `FileMediaReadPolicyTest`、`ModelMediaInputCapabilitiesTest`、
  `ToolMediaInputPipelineTest`、`ConversationMarkupManagerToolHistoryTest`、
  `OpenAIResponsesImageHistoryRequestTest`、`MediaLinkParser*Test`、`AssistantReplayHistory*Test`、
  `ProtocolServiceRouting*Test`；均使用 `--no-daemon --console=plain`。
- `npm run test:toolpkg:types` 通过；`check_architecture_boundaries.py --repository . --require-main`
  和 `check_formal_readiness.py --repository . --require-main` 通过；
  `check_documentation.py --repository . --base 442e616630a31e1c6569c8f6cf1ec51b66c4afe5`
  检查 521 个文档、零问题。未运行无关全仓单元测试、Lint 或 Release 构建。
- 中间验证曾发现新增测试使用旧日志 mock，已改用唯一日志 owner；曾在编译期间补充本地模型
  代码而造成一项测试与生产类版本不一致，已停止编辑并冻结全部 27 个源码文件，最终回归和独立
  APK 构建后核对 SHA-256 一致。上述中间结果不作为最终通过证据。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过，实际产物为
  `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-14 09:59:45（Asia/Shanghai），
  485554371 字节。SHA-256：`F9DCC72FFCF2447E810C9FF3EAA57EEFC15DFDAC05E6F27066226E4C98DCFD32`。
- `aapt dump badging` 核对 `com.kiyori / 45 / 0.1.0`、min SDK 26、target SDK 34、
  `arm64-v8a` 与 Debug 标志；`apksigner verify --verbose` 和 `zipalign -c -P 16 4` 通过。
- 交付允许清单为 27 个源码/类型/测试/资源文件与 4 个文档，未含私密配置、产物、工作检查点、
  符号链接或异常大文件；`libraries/terminal` 保持 `bc4aeed3e791f0a6157496f3859f70357766f90f` 且工作树干净。
  候选提交、新鲜克隆与远端 ref 属于随后交付步骤，以提交记录及本次交付报告为准。
- 待现场验收：普通及高权限 Android 图片（含无文字图、旋转图片）、SAF/SSH 实际读取、音频
  语义、视频时序、模型开关/协议切换及重启后历史媒体行为；记录模型、协议、设备、APK 哈希和
  真实请求证据，不把模型仅回答“已读取”判为通过。远端 CI 同样未验收。

## 2026-09-14 跨模型协议可靠性深化

状态：`LOCAL_IMPLEMENTATION_COMPLETE / LOCAL_AI_REGRESSION_PASSED / APK_VERIFIED`；
真实服务与设备验收保持 `verification_pending`，提交与远端结果以本轮 Git 记录为准。
本轮基线 `89dd2a4d41a9aca739322f1b2332447102416e46`，开始时 `main` 工作区干净。
目标是修复可复现的协议、思考、工具连续性、流终态及缓存问题，并提交推送通过本地验证的交付。
真实 endpoint、Android 交互、服务端缓存命中率及远端 CI 分别保留 `verification_pending`。

### 方案与验收

1. **能力与请求编译**：核实 GPT-6 Astra 与 DeepSeek 当前官方文档；在现有
   `ModelCapabilityResolver / ModelRequestCompiler` 表达支持档位、思考关闭能力、协议工具限制和
   不支持的参数。Astra 五档为 `low / medium / high / xhigh / max`，不支持 `none`；
   原生工具要求 Responses。不自动改模型、协议或用户意图，不把 Codex 客户端额外档位当作公开 API 合同。
2. **DeepSeek 三协议一致性**：检查 Chat、Responses、Anthropic 的开关与档位实际请求，统一
   用户五档到 `low / high / max / max / max` 的既有映射。验证历史 reasoning、并行工具 ID、
   结果闭合、文件读取结果和跨用户轮次重放；不生成缺失的思考或工具结果。
3. **摘要与流终态**：检查 reasoning delta、summary、完成快照、无摘要响应、工具参数和正文的
   去重；验证 EOF、HTTP 错误、取消、迟到回调及无输出退出。修复已证实问题，保留唯一失败 owner
   和未知提交不重新 POST 的边界。
4. **缓存与使用量**：核对稳定 system/tools 前缀、模型和路由身份、缓存键及真实 usage；
   接入 Astra 当前支持的缓存请求字段及计量，兼容端点不自动获得官方能力。缓存不复用工具执行结果，
   不把估算当真实命中；跨轮 effort 配置项仅在历史 owner 和协议支持均可证明时采用。
5. **验证与交付**：新增有实际反例的 JVM 回归，运行受影响 Provider、工具历史、摘要、缓存、
   终态和媒体测试；检查架构边界及文档，再串行构建 Debug APK，核验元数据与 SHA-256。
   审计精确允许清单、敏感内容、子模块及远端状态，形成候选提交后检查候选树并推送 `main`。

依赖现有 Provider、replay projector、execution repository、tool ledger 和共享文件能力，
不创建第二历史或执行状态 owner。风险主要是能力误判、工具副作用重复、摘要快照重复和历史兼容性；
各修复须在网络提交前或其既有所有者处闭环。回滚以本轮提交为单位保留 Git 可逆性，不回滚用户数据。
本轮不操作设备、不部署或更新发行附件、不使用私密凭据调用付费模型、不新增异步工具执行架构。

### 本轮权威来源

- [GPT-6 Astra 模型](https://developers.openai.com/api/docs/models/gpt-6-astra)
  与 [迁移指南](https://developers.openai.com/api/docs/guides/latest-model/gpt-6-astra)：
  2026-09-14 实际获取，五档、无 `none`、Responses 工具限制、采样参数及缓存迁移。
- [Background](https://developers.openai.com/api/docs/guides/background)：
  同日核实 `store=false`、临时保留、同一 response 的 sequence 续接。
- [DeepSeek Thinking Mode](https://api-docs.deepseek.com/guides/thinking_mode)：
  同日核实三个协议的开关、档位和带 tools 的完整 reasoning 回传。
- [DeepSeek Responses](https://api-docs.deepseek.com/guides/responses_api) 与
  [Anthropic 兼容](https://api-docs.deepseek.com/guides/anthropic_api)：同日核实明文 reasoning input、
  非流式 reasoning content、无 stateful resume、显式 thinking 开关与 effort。
- [Prompt Caching](https://developers.openai.com/api/docs/guides/prompt-caching)：同日核实
  `prompt_cache_options.ttl=30m`、默认 implicit、缓存写入计费桶及真实 usage 口径。
- [GPT-5.4](https://developers.openai.com/api/docs/models/gpt-5.4)、
  [GPT-5.5](https://developers.openai.com/api/docs/models/gpt-5.5)、
  [GPT-4.1](https://developers.openai.com/api/docs/models/gpt-4.1)：同日核实四档与非思考边界。

### 缺陷、修复与验收矩阵

| 触发条件 | 根因与处理 | 自动验证与现场边界 |
| --- | --- | --- |
| Astra 第四/五档 | 原来落入普通三档；接入 xhigh/max 能力 | Chat/Responses、官方/兼容组合；实际服务待验收 |
| Astra 关闭思考或 Chat 原生工具 | 服务端不支持；提交前提示合法配置，保留选择权 | 请求编译拒绝，不通过重发或切换协议消除错误 |
| Astra 旧采样/缓存配置 | 模型不接受旧参数；按确定模型合同规范请求 | 采样、include、max tokens、缓存 TTL 与自定义 mode 保留 |
| GPT-4.1 普通聊天 | 原来自动注入 reasoning none；非思考模型不自动生成该字段 | 已知模型及开关两侧；其他未知模型仍按声明处理 |
| GPT-5.4/5.5 高档位 | 原来统一降为 high；按已核实模型使用 xhigh | 精确模型和日期快照；不扩大为未经核实的任意后缀 |
| DeepSeek Responses 开关/程度 | 原 profile 没有 reasoning 映射；统一五档 | 与 Anthropic、Chat 映射一致，关闭显式 none |
| DeepSeek Anthropic 关闭思考 | 省略参数会沿用服务端默认开启；发送 disabled | 真实 createRequestJson 路径；不使用无效 budget 控制档位 |
| DeepSeek Responses 下一轮/文件工具 | 原来剥离 think；保留并转换真实明文 reasoning item | 真实历史编译、工具 ID、结果顺序、媒体；不修改源历史 |
| DeepSeek 非流式思考 | 原来只读 summary；补充 reasoning.content | 明文内容解析；不请求不存在的加密或摘要能力 |
| 摘要完成快照前后空白 | trim 改变已经交付的前缀；按原文比较 | 与既有 part/item/terminal 单调去重同一所有者 |
| Chat 坏 JSON/服务错误/截断/无终态 EOF | 异常被吞或 EOF 被当成功；传播真实失败 | loopback 故障注入，只有一次 POST、无自动重试 |
| Chat delta 后重复完整 message 快照 | 原来再次追加完整回答；只补尚未交付尾部，分叉拒绝 | 重复快照 HTTP 回归，正文只显示一次 |
| Chat finish 后中转迟迟不结束 | 原来继续等待长生成超时；完成后给 usage 尾流最多五秒 | loopback 故意暂停尾流，保留正文并结束；生成中的等待不被缩短 |
| 非流式 200 但 incomplete/failed | 原来没有检验语义终态；解析前要求成功终态 | Responses status、Chat finish reason；取消仍为取消 |
| Astra 缓存写入 | 原计量没有读取 cache_write_tokens；互斥桶与总量校验 | 已报告、缺失、溢出/负数与统计累加；不伪造命中率 |
| OpenAI OBJECT 参数损坏 | 原来当字符串发送；编译前明确失败，参数日志不记录值 | 请求编译及本地失败边界回归 |

### 现场验收与后续里程碑

本轮本地验收以请求形状、状态一致性、异常传播、唯一提交和可复现构建为完成信号。
真实环境按以下顺序逐项记录模型精确名、供应商、协议、开关、档位、请求次数、工具次数、
终态、首包/总时长和 usage；不能仅凭模型回答“已读取”判为文件验收通过。

1. **服务矩阵**：DeepSeek 三协议、OpenAI 官方及用户实际中转的 Responses/Chat；合法开关与
   五档逐项发送短文本，随后做读取文件 → 搜索 → 第二次读取 → 总结 → 下一用户轮次。
   Astra Chat 只验收无原生工具的普通对话，不把拒绝非法组合计作服务故障。
2. **工具与文件矩阵**：不存在/无权限文件、中文路径、长文件分段、并行结果乱序、目录和图片
   读取、媒体失效、工具中取消与授权拒绝；成功必须由真实文件内容或独立结果证明，失败后能继续发送。
3. **中断矩阵**：首包前断网、正文中断、工具结果前后中断、用户停止、模型配置刷新、后台往返；
   重复副作用为零，错误保持可见，恢复仅使用已知 response ID，未闭合历史不进入下一请求。
4. **缓存与流畅度**：固定系统提示/工具/相同历史，连续多轮与切换 effort、模型、压缩分别比较
   `cached_tokens/cache_write_tokens/input_tokens`、首包、总时长和成本。客户端不承诺命中率阈值；
   结果必须区分真实 provider usage 和本地估算，缓存写费不能被遗漏。
5. **独立高级功能**：Astra `configuration_update` 需要把最初 effort 与后续变更 item 纳入现有
   历史 owner，闭合编辑、分支、压缩和重启行为后再实施；当前直接更新请求 effort，缓存键本身稳定
   不代表精确前缀不变。异步工具、WebSocket steering 同样需要独立生命周期设计，本轮不以临时字段
   冒充支持。真实无摘要长推理的 UI、用户主动停止和网络恢复保持现场验收项。

源码、schema 和依赖只做以上范围内修改；不为现场验证调用用户未授权的付费凭据或操作设备。

### 2026-09-14 本地验证记录

- 最终冻结源码回归：74 套件、480 项，零失败、错误和跳过。执行
  `:app:testDebugUnitTest`，筛选 `com.ai.assistance.operit.api.chat.llmprovider.*`、
  `*AssistantReplayHistory*`、`*ConversationMarkupManagerToolHistoryTest`、
  `*FileMediaReadPolicyTest`、`*ToolMediaInputPipelineTest`、`*ModelMediaInputCapabilitiesTest`，
  使用 `--no-daemon --console=plain`。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，耗时 2 分 52 秒；
  实际产物 `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-14 11:22:03（Asia/Shanghai），
  485554651 字节，SHA-256 为
  `A78A36E6B04E9649D94A19D6C12232FDFD39D5BC3A593B02AC53305123830527`。
  `aapt dump badging` 核对 `com.kiyori / 45 / 0.1.0`、min SDK 26、target SDK 34、
  `arm64-v8a` 和 Debug 标志；`apksigner verify --verbose` 确认 V2 单签名，
  `zipalign -c -P 16 4` 通过。构建前后 16 个 app 文件内容摘要保持一致。
- 74 个相关 JVM 套件首批 `478/478` 通过；随后新增完整 message 快照去重与终态后尾流等待两个
  loopback 用例。最初将整个 HTTP 请求耗时误当作尾流时间，断言失败；改为从终态块正文到达后
  计时，仍要求低于 6.5 秒（五秒窗口加调度余量），在完整回归中通过。网络行读取试验没有建立
  改善证据，已撤回；最终 SSE reader 保持基线，不扩大传输改动。
- 完整 `:app:testDebugUnitTest --no-daemon --console=plain`：487 套件、2888 项，
  2871 通过、16 失败、1 跳过。本轮 AI/协议/历史/流新增及相关用例均通过；全仓不是绿色。
- 16 项失败集中于 `FileManagerDirectoryLifecycleTest`（10）、`FileManagerSelectionLifecycleTest`
  （4）、`FileManagerBrowseLifecycleTest`（1）、`FileManagerPreferencesTest`（1）。相关源码及测试
  对本轮 HEAD 无差异；既有 `FileManagerBrowserPolicy` 第 59 行会加入 `..`，历史提交
  `b8aa8ef42` 已引入向上导航，旧测试仍按没有父目录行的列表计数或调用 `single()`。
  本轮不修改文件管理 UI 或降低这些断言。跳过项为既有 `BilibiliMediaLiveTest`。
  四类隔离复跑共 53 项，仍精确复现同样 16 项失败，排除了本轮 Provider 测试顺序污染。
- `check_architecture_boundaries.py --repository . --require-main` 与
  `check_formal_readiness.py --repository . --require-main` 通过；文档检查 521 个文件、零问题。
  使用项目 `.venv`，不运行无关 Lint、Release 或设备操作。
- 本轮允许清单为 21 个文本文件；检查未发现高置信度凭据、二进制新增、链接、嵌套 `.git`、
  缓存或产物混入。`libraries/terminal` gitlink 及子模块工作区未修改，远端 fetch 后基线无分歧。

## 目标

本计划将 Kiyori 现有按 provider 分散实现的模型请求改为统一能力与执行架构。第一完整实现
覆盖 `gpt-5.6-sol`、`gpt-5.6-terra` 和 `gpt-5.6-luna`，并保留其他模型通过显式
capability profile 接入的能力。

首要问题是解决 Responses 长推理连接被 HTTP/2 `CANCEL` 重置后，当前实现撤回已显示内容并
完整创建新请求的问题。新的执行链必须持久化远端 response、事件游标和工具调用所有权，断线
后续接同一个 response。

## 状态所有权

- `ProviderExecutionRepository` 是活动 provider 执行、事件游标、消息及 variant 最终
  provider-private state、provider `call_id` 与工具执行结果的唯一写入 owner
- `MessageProcessingDelegate` 分配聊天消息身份
- `EnhancedAIService` 持有一个用户回合内的 hop 顺序
- provider 只负责 wire 编解码、传输、事件标准化和 usage
- 可见消息正文不再作为 provider-private state 的唯一持久化位置

## 用户接口

继续保留：

```text
enable_thinking_mode
thinking_quality_level: 1..5
```

GPT-5.6 映射固定为：

```text
1 -> low
2 -> medium
3 -> high
4 -> xhigh
5 -> max
```

思考关闭映射为 `effort=none`。Pro、Fast、Ultra、传输和执行持久性是独立维度，不进入五档。

## 里程碑

1. [IMPLEMENTED] [Responses 可恢复执行](01_resumable_responses_execution.md)
2. [IMPLEMENTED] [模型能力与请求编译](02_model_capability_and_request_compiler.md)
3. [PARTIAL] [缓存、工具与遥测](03_cache_tools_and_metrics.md)
4. [LOCAL VERIFIED] [验证与交付](04_validation_and_delivery.md)
5. [IN PROGRESS] [故障注入、进程恢复与可观察性收口](05_post_regression_development_plan.md)
6. [M1-M5 LOCAL VERIFIED / M6 LOCAL VALIDATION COMPLETE] [DeepSeek、长上下文缓存、协议适配与对话统计方案](06_deepseek_long_context_cache_and_usage_plan.md)

本轮新增方案以 DeepSeek Harness 官方固定提交
`b150a551b8d465e31e418e1b2eaf5e79bbb7d28e` 为研究基准，冻结 provider usage、DeepSeek
Chat/Responses/Anthropic 边界、canonical request prefix、工具结果保真、自动压缩替换和
顶栏缓存命中率未知态。实现必须按该方案的 M1→M6 串行推进；方案中的历史 `[IMPLEMENTED]`
或 `[DONE]` 仅表示既有专项状态，不替代本轮新测试、构建和审计证据。

当前代码证据：

- `AppDatabase` 版本 24、四张 provider execution 表，以及 provider usage 持久化字段的
  22→23 迁移和 cache-metric prompt 分母的 23→24 迁移
- `ProviderRequestContext` 从消息时间戳/variant 贯穿到 provider hop
- `OpenAIResponsesExecutionState` 与 `starting_after` 同 response 续接
- 官方 Responses 首事件的一基 sequence 校验，未应用事件继续使用独立 `-1` 哨兵
- 提交前 HTTP at-most-once 分类与 `SUBMISSION_UNKNOWN` 状态
- `OpenAIResponsesSubmissionFaultInjectionTest` 使用 loopback HTTP 从公开 `sendMessage`
  驱动生产协调器；首个 `response.created` 前 502 精确验证单次 POST、repository
  `SUBMISSION_UNKNOWN / HTTP_502_SUBMISSION_UNKNOWN` 和异常向收集者传播
- `ModelCapabilityResolver` / `ModelRequestCompiler` 五档强类型编译
- provider-native `call_id` 与 `tool_invocation_ledger` exactly-once
- canonical Prompt Cache key、兼容 strict schema 与大工具集 Tool Search
- SharedStream 与 EnhancedAIService 保留首包前失败原因，不再把错误关闭为空输出成功；
  SharedStream owner 向下游交付失败后正常收口，不把同一异常再次送入全局未捕获异常处理器
- `MessageProcessingDelegate` 主 `sendJob` 是普通发送的唯一消息失败 owner；
  `streamCollectionJob` 交付非取消失败后正常结束，辅助收集器和 Compose 观察器不重复升级
- `ChatServiceCore` 的消息错误回调把安全用户消息写入同一个 `UiStateDelegate.errorMessage`；
  `ChatViewModel` 与 `AIChatScreen` 共享该实例并显示 `ErrorDialog`，Provider 失败不再只留下日志
- `MessageProcessingDelegate.completeAssistantResponse` 在任何成功终态前重建最终正文并记录
  `assistant completion invariant`；空白正文使用 `AI_STREAM_EMPTY_TERMINATION`，没有命中
  任何终态的回合使用 `AI_TURN_TERMINAL_MISSING`
- 普通非取消异常把 Error 同时写入 `finalInputStateAfterSend`，cleanup 后由消息最终 owner
  再次提交，服务 StateFlow 的 `Idle` 不能把失败覆盖为静默结束
- `MultiServiceManager` 的单功能和全量刷新共用 lease 退休合同；配置保存只让旧服务退出新
  请求缓存，活跃聊天完成后才释放旧 Provider，不再通过刷新取消 GPT-5.6 长推理
- `AssistantTurnCancellationRegistry` 按 chat/turn ID 绑定取消来源；只有用户停止和破坏性
  历史修改进入 `Idle`，配置、生命周期和未知取消进入可见 `Error`
- `MessageProcessingDelegate` 的普通发送链按状态载体、准备、请求创建、流收集和收尾拆分；
  这是针对 vivo Android 16 ART `Unexpected instruction: unused-e6` 的 DEX 兼容性修复，不改变
  Responses 业务状态机
- Responses 完成快照会严格补齐未发出的正文尾部和工具调用；与已确认正文分叉的快照按协议错误
  失败，零输出不再进入 `Completed`
- Responses 工具投影遍历完整终态 `response.output` 并保留原始位置，以 `call_id` 绑定流事件
  与终态快照；`function_call_arguments.done` 的最终参数在关闭 XML 前进入同一解析器
- Provider 工具身份属性使用独立 XML 属性边界；`provider_name` 不会再覆盖工具 `name`
- 相同 provider 与 `call_id` 的同名同参调用在 XML、当前回合执行和 Responses 历史重放中只
  保留一次；身份、工具名、参数或同一输出的内容冲突在副作用或下一 hop 前失败
- Chat Completions 历史编译使用 `ProviderToolHistoryState` 严格验证 call/result 配对；缺少、
  多余、孤立、重复或非结构化工具节点在请求体生成前抛出协议错误，不生成伪造结果
- DeepSeek 请求在流式模式固定携带 `stream_options.include_usage=true`；启用的模型参数、
  工具定义、schema 参数和最终 JSON envelope 按稳定顺序 canonicalize，保持未变化前缀
- `StructuredToolCallBridge.compileHistoryForProvider` 保留 typed `TOOL_CALL`/`TOOL_RESULT`
  类型，禁止在原生工具协议关闭时静默改写成普通 assistant/user 消息
- M2 的 5 个定向 JVM suite 共 `34` tests 与 AndroidTest Kotlin 编译通过；阶段 Debug APK
  为 `472736006` bytes，SHA-256
  `5F9372567E0F01CC2BC8D2CE7D77710720D676ABD1097DEA45DD862CDDF733EF`。APK 的唯一
  Launcher、Debug V2 单 signer、16 KiB zipalign、`5504` 个无重复 ZIP entry、`44` 个 DEX、
  `51` 个无重复 `.so` basename、`52/52` 个 AArch64 ELF 和 DEX continuation 门禁均通过
- M3 的 Gemini 响应 replay accumulator 是每个 HTTP attempt 的局部状态；缓存的 provider
  实例不会跨并发请求或 retry attempt 共享 thinking/Part metadata，只有成功 attempt 在
  provider hop 末尾写入一次 metadata
- M3 的 11 个定向 JVM suite 共 `54` tests、AndroidTest Kotlin 编译和 Debug APK 构建通过；
  APK 为 `472736006` bytes，SHA-256
  `D733CAB690B0E65B0419A64B9AA2F8E97C1FF7E62D1BB28ACAA917784E23A6B8`。唯一 Launcher、
  Debug V2 单 signer、16 KiB zipalign、`5504` 个无重复 ZIP entry、`44` 个 DEX、
  `51` 个无重复 `.so` basename、12 个生成式 ToolPkg、`52/52` 个 AArch64 ELF 与 DEX
  continuation 门禁均通过
- M4 自动/手动压缩共用强类型 snapshot/commit owner；范围锚点、digest、工具事务、route
  identity 和相邻 summary 在提交前重新验证，summary 只保存纯文本 checkpoint。超大工具结果
  只在 provider-visible projection 中按 head/middle/tail 剪枝，原始历史与审计事实源不改
- M5 缓存命中率只消费 provider 明确报告 cache metric 的 prompt 分母；Room、消息/变体/
  聊天、归档、偏好、Waifu 分段和顶栏 projection 均保存
  `providerCacheMetricPromptTokens`。顶栏可区分“未提供”和明确 `0.0%`
- M4/M5 的 8 个核心 JVM suite 共 `41` tests 通过；完整 JVM 为
  `284 suites / 1658 tests`，零失败、错误和跳过。AndroidTest Kotlin 编译、formal readiness、
  architecture `phase=m03`、七语言资源差分与 Debug APK 构建审计通过
- 最终 Debug APK 为 `472737774` bytes，SHA-256
  `2858892B6B60D4DA1B5A154984196751540ACF18478AEB49F7CFAC131412DC9B`；唯一 Launcher、
  Debug V2 单 signer、16 KiB zipalign、5504 个无重复 entry、44 DEX、arm64-only、
  51 个无重复 `.so`、12 个 ToolPkg 和 52/52 个 AArch64 ELF 均通过
- compatible endpoint 没有真实 response ID 时只按 `call_id` 做当前回合规范化，不伪造远端
  response ID 或持久化账本身份
- 长期工具 scope 使用 `SupervisorJob` 隔离任务；工具执行和 follow-up 请求以
  `Deferred.await()` 返回主失败 owner，一次 502 不再取消后续独立回合。流完成阶段保留 Error
  并继续抛出，不再将失败清成 `Idle`

## 非目标

- 不改变 application ID、聊天数据库既有消息接口或 ToolPkg/MCP 协议标识
- 不自动切换用户选定的主聊天模型
- 不通过模型名子串推断第三方 endpoint 的高级能力
- 不把 WebSocket 误作正在生成 response 的断线续接协议
- 不调用付费模型 API 作为本地自动测试
- 不提交、不推送、不发布、不安装或操作设备

## 完成标准

- 已取得 `response_id` 的 Responses 流中断后续接同一 response
- 首个 `response.created` 必须按官方 `sequence_number=1` 提交，后续游标严格连续
- `response.created` 前只有明确的 429 拒绝允许重新提交；408、409、5xx 和传输异常不创建
  第二个 response
- 已确认的文本和 reasoning summary 不撤回、不重复
- EOF 未收到明确终态时不报告成功
- 首包前的编译、持久化、HTTP 或协议错误必须到达消息层并显示为失败
- 配置刷新不得取消持有活跃 lease 的模型请求；最后一个租约归还后旧实例只释放一次
- 只有按当前 chat/turn ID 明确记录的用户停止或破坏性历史修改可以静默结束
- provider `call_id` 在重连、进程重建和多 hop 中保持稳定
- 同一 provider `call_id` 只能投影、执行和重放一次；冲突身份必须在副作用前失败
- 一次工具 follow-up 失败不能取消长期工具 scope 或污染后续发送
- GPT-5.6 三模型使用精确 capability profile
- Prompt Cache、工具 schema 和 provider usage 有稳定持久化证据
- 定向测试、正式开发门禁、差异检查和 Debug APK 构建通过
- 真机和真实 endpoint 验收保持独立状态

2026-08-10 的第一次发送即中断修复只覆盖了 SharedStream 转发 owner，用户随后以
Crash `17bc3a28-84be-4fea-98fe-35b7ac406417` 证明消息收集 Job 和 UI 观察器仍存在重复异常
出口。当前实现已补齐消息层单一 owner 与次级观察器边界；包含生产链 502 故障注入在内的
`14/14` 个定向测试和完整 `170 suites / 997 tests` 通过，AndroidTest 编译、formal readiness、
差异检查及 Debug APK
构建审计通过。随后用户提供 vivo Android 16 tombstone：
`SIGABRT / Unexpected instruction: unused-e6`，栈指向
`MessageProcessingDelegate$sendUserMessage$sendJob$1.invokeSuspend`。当前已完成第一阶段
启动 lambda 拆分和第二阶段整轮发送拆分；最新 APK 的 DEX 审计显示主发送 continuation
`33 registers`、主流收集 continuation `30 registers`。真实 endpoint、网络切换、退后台、
进程重建后的自动 UI 恢复与 instrumentation 设备执行仍保持 `verification_pending`。

2026-08-11 的真机复测确认 native 闪退已经消失，但暴露出两条业务链根因：零输出和
`processStreamCompletion` 异常被收成空白完成，以及工具标签的 `provider_name` 被旧正则当成
工具 `name`。当前实现已修正名称边界、工具子任务失败所有权、完成阶段错误传播和 Responses
终态快照补齐。定向 JVM `44/44`、完整 JVM `1005/1005`、AndroidTest Kotlin 编译、
formal readiness、差异检查和 Debug 构建通过；最终 APK SHA-256 为
`C616FCD377C2BB1973DC9AE187ABB9940AE09847FB3B996986E7DEE408D69D80`，DEX continuation
仍为 `35 / 33 / 30 registers` 且无违规。目标设备复测继续保持 `verification_pending`。

同日后续真机复测确认工具调用已经恢复，但 GPT-5.6 仍会在首包前数秒静默结束。生产链审计
定位到全量模型配置刷新会越过活跃 `ServiceLease`，直接对当前 Provider 执行
`cancelStreaming + release`，而消息层又把所有 `CancellationException` 无来源区分地写成
`Idle`。当前实现已统一全量刷新与单功能刷新的 retired/lease 生命周期，并增加按 chat/turn ID
绑定的强类型取消终态。定向 JVM `63/63`、完整 JVM `1017/1017`、AndroidTest Kotlin 编译、
formal readiness、差异检查和 Debug 构建通过；最终 APK 为 `485888849` bytes，SHA-256
`23586FF77D4C8F7C3D51B77AE632B83B132662FE5ABE0B10274C81353770ADDF`，DEX continuation
保持 `35 / 33 / 30 registers` 且无违规。目标设备复测继续保持 `verification_pending`。

最新目标设备复测再次确认上一轮取消链修复没有覆盖最终现场路径：GPT-5.6 仍可在数秒后无正文、
无错误结束。当前增量把根因边界继续下沉到消息最终 owner：即使 Provider、共享流或服务层以
正常完成返回，`completeAssistantResponse` 也必须验证最终正文；零 chunk 或空白正文进入
`AI_STREAM_EMPTY_TERMINATION`，普通异常在 cleanup 后保持 Error，缺失回合终态进入
`AI_TURN_TERMINAL_MISSING`。相关 12 个定向 JVM suite、`72/72` 项和完整
`175 suites / 1024 tests` 均通过，AndroidTest Kotlin 编译、formal readiness、差异检查和
Debug 构建通过；最终 APK 为 `485889709` bytes，SHA-256
`19270A806AF7547D19D5A1AF6821DD51F0EA4CD39B37C552631EFB242904FE10`，Debug v2 单签名与
16 KB ZIP 对齐通过，DEX continuation 保持 `35 / 33 / 30 registers` 且无违规。目标设备复测
继续保持 `verification_pending`。

2026-08-11 15:14 的目标设备日志确认 GPT-5.6 已返回正文和工具调用，但终态快照以过滤后的
工具位置重复投影同一 `call_id`；一次工具 follow-up 502 又取消了长期普通父 Job，使后续回合
继承旧异常。当前实现已按完整 `response.output` 原始位置和稳定 `call_id` 统一流式投影、终态
快照、当前回合执行与历史重放，并在 XML 关闭前消费 `function_call_arguments.done` 的完整
参数。长期工具 scope 使用 `SupervisorJob`，当前 Deferred 仍把原始失败交回消息 owner。
完整 JVM 为 `175 suites / 1033 tests` 且失败、错误和跳过均为 `0`；AndroidTest Kotlin 编译、
formal readiness、差异检查和 Debug 构建通过。最终 APK 为 `485889789` bytes，SHA-256
`E43FB70208FD9F59B87D009D537C46A6524437A3480834A9B5508ED98BFDBE3F`，Debug V2 单签名、
16 KB ZIP 对齐、唯一 `arm64-v8a` 的 `51` 个 `.so` 和 DEX `35 / 33 / 30 registers` 均通过
静态审计；instrumentation 与目标设备复测保持 `verification_pending`。
