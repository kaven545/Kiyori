---
fork: https://github.com/Kiyori-CN/Kiyori
upstream: https://github.com/AAswordman/Operit
status: verification_pending
observed_at: 2026-12-15 Asia/Shanghai
---

# AI 中断后会话损坏：根因、回合收口与恢复方案

## 普通发送的最终写入确认

基线 `13230c23e`。W020 / G213 / F28-01 针对普通持久发送。按
[AI 请求与执行](../../doc-src/contracts/ai_execution.md) 分开记录服务端结束与本地提交。
先冻结闭合投影，单次写入后再绑定回执、记录投影与发布完成。停止时核对同一轮的写入标记，
已开始写入的正文不再作为中断消息补写。存储异常不主动撤销旧快照，不重发或猜测实际写入结果。

验收为 `verification_pending`。V28-01 在 `MessageProcessingDelegateTest` 中核对已有前缀后的
最终写失败、写入与停止交错、回执回调中停止、审计与朗读挂起后停止、同会话重生成争槽和通知顺序。仍需在隔离库中核对
实际写入与重开、前台与后台聊天窗口及异步摘要。V28-03、V28-07 与外部回合及请求重放联合验收，
V47-05、V97-02 与网页、输入提交链联合验收。撤回时一并撤下本轮发布和停止接线，保留历史和审计。

## 2026-12-15 DeepSeek 思考内容与工具协议隔离

基线为 `main / 8abf53b0f`。目标是阻止思考示例触发工具执行、误判截断或破坏历史闭合，
并统一 DeepSeek 包工具的协议名。先验证扫描与整组作废，再验证并行结果、请求编译、旧历史
与压缩，最后串行构建并核对实包。保留原始审计、调用 ID 校验和恢复次数限制，不重放旧工具。
契约见 [AI 请求与执行](../../doc-src/contracts/ai_execution.md)。

包内独立 Java 实验报告了 13 组样例中的 12 次截断误判和 1 次额外调用，未附原始会话。
在本地完整工程对候选补丁补测，首轮 168 项中有 5 项失败。残缺起始标签会借用后续属性，
带属性的思考与自闭合搜索会改变调用边界，参数内的标签被抽成推理，引用结果被计为额外终态，
缺少 ID 时还可按展示别名闭合。修订后对照原文位置、倒序完成的并行结果及历史协议名进行复测。

- `:app:testDebugUnitTest` 定向运行 27 类，JUnit XML 记录 263 项通过，失败、错误和跳过均为 0。
  17 个新增用例均已运行。覆盖思考与正文中的相同调用、参数与结果中的标签、代理目标与 ID、
  截在名称起始引号或参数中的未执行组、原文哈希及部分执行保护。并行发布使用模拟结果。
- 串行执行 `:app:assembleDebug` 成功。`check_android_mode.py` 和 `audit_android.py` 核对
  `build/android/app/outputs/apk/debug/app-debug.apk`，确认 `com.kiyori / 0.1.0 / 1`、
  原生 ARM64、V2 单签名、88 个原生库的 ELF 与 ZIP 16 KB 对齐、搜索与运行时 JNI。
  包大小为 569,970,337 字节，SHA-256 为
  `e3be45eb353906cd97aa03b7f4abb132de0f3197f2e44ab15f2bae1ed6e15057`。
- 真机工具领取、权限交互、Room 持久化和真实 DeepSeek 多轮请求仍为 `verification_pending`。
  后续用只读样例核对思考区的代理示例没有领取记录，两个真实调用各产生一个终态，重载后仍按原 ID 闭合。

## 2026-12-12 本地主分支合并验收

从 `main / a1eb534bc` 合入 `codex/engineering-maturity-20261212 / 5cc4b645f` 的 54 个提交。
先核对差异与固定终端子模块，再验证 Rust/JNI、MCP、Android 单测和测试源码编译，
串行构建并独立审计 Debug APK。推送前核对候选树，确认远端主分支包含源提交后
才删除仍指向该提交的分支。以下云端交接记录保留当时的范围及证据。

- Windows 主机验证通过。Rust 工作区 161 项、四组 `-Xcheck:jni`、MCP 重建与回环 19 项、
  R8 检查器 5 项、`:buildSrc:test` 40 项通过。MCP 重建产物与候选一致。
- `:app:testDebugUnitTest` 首轮失败 3 项。分支新增两个共享样例后，将逐例比对的总数更新为 33。
  面板测试启用原生绘图以创建矢量图标缓存，并按统一脱敏器的 `<redacted>` 标记核对完整剪贴板文本。
  两组定向复测 6 项通过。应用全量复验 6,040 项通过、14 项条件跳过、零失败及错误。
  Debug AndroidTest 的 Kotlin 与 Java 均编译通过。
- `:app:assembleDebug` 成功。按原有项目签名证书核对 `audit_android.py`，主包 V2 单签名、
  88 个 ARM64 原生库、ZIP/ELF 16 KB 与 JNI 检查通过。另核对生产清单 56 项及三份 MCP 资源。
  Debug APK 为 546,745,407 字节，SHA-256 为
  `556c9878870b391a4edff44ba6e115793ca1b01901a341d16b20207eb2b8155d`。
- 设备端 Room 事务与交互、真实供应商、优化 Nightly 和 Release 保持独立验收，本次未执行。

## 2026-12-12 云端运行时专项与本地交接

状态为 `verification_pending`。开发分支 `codex/engineering-maturity-20261212`，
起点为 `main` 的 `a1eb534bceae279cc0c6d672680f9b3fef71ac99`，终端固定在
`bbf95230005c3e11ac142d7b9b5be4639db49f04`。分支仅供复核，不合并、不发布。

先用真实提交会话复现工具参数快照冲突，再核对取消、恢复及 JNI 句柄隔离，
以离线分帧、故障注入和连续长流验证提交边界。每包单独提交，按依赖逆序 revert。
不改变产品版本、Room 表、工具权限或模型重试政策。长期行为见
[Android Rust 合同](../../doc-src/contracts/android_rust_runtime_boundary.md)。

### A · Responses 工具参数与持久快照

基线工具组允许等价 JSON 重排，`execution_projection.rs` 的文本前缀规则却在
`function_call_arguments.done` 抛出 `Protocol(TextConflict)`。已让函数参数快照调用
`responses_tools.rs` 的原比较器。通过真实 prepare、confirm、重放验证稀疏下标、
Unicode 及大整数原文，冲突时检查游标和候选。回执由夹具模拟，未运行 Room。

2026-12-12 在 Rust 1.100.0 上运行 `cargo test --locked --workspace --features kiyori_core/anima-tokenizer`，
基线 126 项通过，新增回归先复现 1 项失败，修复后 128 项通过。全工作区同特性
`cargo clippy --locked --workspace --all-targets --features kiyori_core/anima-tokenizer -- -D warnings`
及改动文件 rustfmt 通过。`cargo fmt --all -- --check` 仍报告未改动的
`responses_request.rs` 和 `kiyori_search/src/tests.rs` 两处既有格式差异。

### B · 工具领取、拒绝和取消

A 已推送为 `26d47ec3682920a1551d3d46eba3212db83a8566`。
基线 `tool_invocation.rs` 忽略 APPROVED 后同代际的拒绝，且未领取的取消进入
CANCELLING 或 UNKNOWN 也能写成 COMPLETED。两项 Rust 回归均先失败，Java 通过
真实 JNI 复现拒绝后仍能领取。现在仅领取前接受撤销，未领取不能写执行结果。
保留已领取的迟到回执、既有终态及旧账本读取规则。需在 Room 验证拒绝与领取的事务顺序、
旧行 startedAt 缺失及进程重启。不能由宿主模拟回执推断真机并发已通过。

2026-12-12 同 A 命令 130 项通过，Clippy 通过。`cargo build --locked -p kiyori_search_jni -p kiyori_runtime_jni`
后，Linux OpenJDK 21 的 `java -Xcheck:jni` 运行 `KiyoriResponsesCore.java` 通过，
仅代表宿主补充检查，固定 Windows 工具链仍待验收。

### C · MCP 会话隔离与 UTF-8 分帧

B 已推送为 `99a2a8f1b83e515b562159fe749e6cb0431610d4`。
原 bridge 用客户端 ID 索引进程全局请求表，两个 socket 同 ID 并发时 B 收到 A 的结果。
逐块解码另使跨包 emoji 变成替换字符。两项均在原 Android bundle 与本地 stdio 服务复现。
`tools/mcp_bridge/index.ts` 改用独立 IPC ID 和 helper 身份核对，按连接解码。
修改 `bridge.test.cjs`，按锁文件重建 Android `bridge/index.js`，helper 与许可证哈希未变。
契约见[扩展与工作区](../../doc-src/contracts/extensions_workspace.md#mcp)。

2026-12-12 使用宿主 Node 24 / npm 11 补充验证，未改工具链。先执行
`npm --prefix tools/mcp_bridge ci --ignore-scripts --no-audit --no-fund` 和
`npm --prefix tools/mcp_bridge test`，基线三份资产与 Git blob 一致。修复后同一 test
完成锁定 TypeScript 编译、打包及 6 项回环测试。仍需固定 Node 工具链复建和 Android 取消验证。

### D · MCP 停止、重置与重启

C 已推送为 `8ee937f83c6e15e0ad115494b2fb81abb30da97a`。
基线 unspawn 删除注册后延迟 100 ms 回填，立即查询看不到注册，reset 清空等待表后
工具请求超时。旧 helper 的退出也能删除同名新进程。沿用 C 的文件和测试入口，显式撤销
进程身份和重启定时器，分别处理保留注册、注销和更换配置。已派发工具返回结果未知，
不借此重新执行。2026-12-12 重建后 9 项通过，含立即重启、配置替换、reset 与在途调用。
设备上仍需验证后台停止、真实进程退出、断线重连和插件缓存，不能将停止视为远端已取消。

### E · MCP 目录与诊断

D 已推送为 `b6fde3a2b3cfab7e2fc46f94f1fedc25fe9ffa70`。
原全量 list 直接展开注册对象，回环测试在响应中读到合成私有标记。
按 `MCPBridgeClient.getServiceInfo` 的读取范围保留目录信息，排除私有启动和连接配置，
从主动连接日志移除端点，JSON 坏帧使用固定错误。未对第三方服务自行产生的日志作安全承诺。
2026-12-12 C 的构建、回环入口 10 项通过，资产同步。外部自定义消费者若曾从 list 读取
配置需单独核对，禁止用真实凭据测试。C 至 E 回滚时 TypeScript 和资产必须一起还原。

### F · 可重复的 SSE 与中断恢复验证

E 已推送为 `57cf1a207e5709f3ec8cf892e21365addf142bca`。
`crates/kiyori_core/tests/responses_recovery.rs` 用实际 Rust SSE 解码器驱动提交会话，
遍历带 BOM、多行 data、中文和工具参数的每个字节切点。分别在六个事件模拟回执丢失、
事务已提交和未提交两种历史，核对恢复后不重复发布。长流注入 4096 个正文 delta、
每 31 个序号一次重复交付和中途重建。夹具不发 HTTP，也不授予任何重试或执行权限。
2026-12-12 A 的全量 Rust 命令 133 项通过，Clippy、定向 rustfmt 与 JVM Responses JNI 通过。
可单独运行 `cargo test --locked -p kiyori_core --test responses_recovery`。

### G · 减少恢复时的 JNI 快照复制

F 已推送为 `122c86b8940963e6347cbcb35edb5c0debf616b1`。
`OpenAIResponsesExecutionState.restore` 原来逐事件接收、解析再丢弃累积快照。
`committed.rs` 新增操作 5，`KiyoriCommittedResponsesStream` 通过它重放每条事件，
末尾读取一次快照再核对身份和游标。原操作 3 仍可用。仅减少恢复返回数据，
不推断设备延迟或 Rust 内部投影成本。宿主与 JNI 必须一起构建、回滚。

2026-12-12 Rust 134 项、Clippy 和 Responses Java JNI 通过。对照 129 条事件的操作 3/5，
逐条确认返回固定 `{}`、末次快照相同且拒绝重复回执。用 Kotlin 2.4.21、仓库锁定的
org.json 和 JUnit 在 Linux 独立编译两份 JNI 适配源码与 `KiyoriCommittedResponsesStreamTest`，
通过 2 项，覆盖 8 会话及错误回执。未通过 Gradle 编译应用，新增
`OpenAIResponsesCommitBoundaryTest` 恢复用例仍待本地运行，需覆盖截断账本和中间摘要损坏。

### H · Prompt Cache v2 分配

G 已推送为 `456cf4b0d12703f56172cd9d864f34e36390ea22`。
`prompt_cache.rs` 原先逐键和值临时序列化，再拼接完整工具与前缀。改为共用字节写入逻辑，
工具直接送入摘要，前缀只保留一次，维持原 v2 顺序。新增基线固定摘要和非有限数拒绝回归。
2026-12-12 宿主 debug 独立计数仅覆盖一次 key 调用，输入预先构造，按新增测试的 256 个
工具、1 MiB system 和 1 MiB user，alloc/realloc 合计从 4150 次降至 517 次，
累计申请从 12019060 降至 3162244 字节。计数不代表峰值、耗时、真机收益或供应商命中。
A 的 Rust 命令 135 项、Clippy、定向 rustfmt 与 Responses Java JNI 通过。

### I · 搜索 JNI 验收漂移

H 已推送为 `7354473271068bca1313d94e266f90894748930f`。
2026-12-12 补跑四个宿主 Java 入口时，搜索夹具报 `context contract drift`，旧断言仍期待无
行号正文，和生产 `ContextPreview.push_numbered_line`、Rust 精确预览用例不一致。
仅更新 `KiyoriNativeSearch.java` 的逐字断言，增加零上下文、CRLF、无尾换行、跨组与
补充平面字符验证。重新运行四个 `java -Xcheck:jni` 入口全部通过。没有加载真实模型，
没有变更搜索生产输出。Android 存储权限和映射路径仍待设备验收。

### J · Responses 分段用量与故障恢复

首版验收清单为 `c2ce9df11136790969329282b54008754aa76f64`。
原 writer 整体覆盖 usage，失败终态的输入 null 丢失已确认的输入 100 与缓存 72。
Kotlin 宿主 JNI 回归先失败。现在 `responses.rs` 复用 `usage.rs` 的按字段规则，
`committed_responses.rs` 和 `execution_projection.rs` 只共享只读结果，不复制未变的 usage。
成功、失败、重放均测试，覆盖无效值、零、扩展字段及拆分超限。旧事件回执仍按原文校验。

2026-12-12 使用 A 的测试入口通过 137 项、Clippy、定向 rustfmt 和 Responses Java JNI。
G 的 Kotlin/JNI 入口通过 3 项。本地按下方清单另查历史事件重建前后的 usageJson 差异，
验证 Room、UI 统计与同一 HTTP 请求的真实报告一致。不能将同一快照再次累加。

### K · 同一 Responses 快照的输出身份

J 已推送为 `5f213fa25e315c705255c0ed625ab1e42c6c1e02`。
修复前四项回归均失败。终态重复消息被折成一项仍可生成含工具的候选，参数事件可在另一
下标复用正文 ID，空 delta 允许分段在拒答和正文间切换。现在 `responses.rs` 和
`execution_projection.rs` 在合并前定位整份快照，冻结已有位置并检查重复。
writer 用一次有序索引替代每个 item 遍历历史，重复 delta 不再分配相同身份键。

2026-12-12 使用 A 的入口通过 143 项、Clippy、定向 rustfmt 与 Responses Java JNI。
新增测试包含满 1024 项反序定位、过滤后位置碰撞及非终态不提前发布。
本地需重放中转过滤和旧异常记录，确认遇到重复身份停止恢复，原消息可读，
不将协议错误解释为重新执行工具的授权。

### L · 过滤后的工具位置与迟到的 item ID

K 已推送为 `36710e3f31e3aacf21f335e0281bac888bdab0d3`。
两条提交会话用例修复前分别出现工具下标从 1 变成 0、已知调用 7 与正文 0 冲突。
`responses_tools.rs` 登记非终态工具身份，`responses.rs` 和 `execution_projection.rs`
独立按 item 与调用身份交叉核对。新增缺参、遗漏、过滤反序及迟到 ID 回归。
预览本身不提供可执行参数，只有预览而无完整后续观测的中转会被拒绝。

2026-12-12 使用 A 的入口通过 147 项、Clippy、定向 rustfmt、Responses Java JNI，
G 的 Kotlin/JNI 入口通过 3 项。本地重点检查多工具响应顺序、旧事件恢复及服务端省略
output 的情形。回滚时先撤销后续依赖本包的改动。

### M · 并行工具长流的内存预算

L 已推送为 `24001907e125457a52efadf9dff3f7878a7e4cbc`。
每片 delta 过去都重建相同的身份、名称与两个索引键，再遍历全部调用求和。
`responses_tools.rs` 改为仅登记新身份并用当前调用的前后字节差更新组预算。
同目录测试覆盖 128 路交错、逐步与全量求和比对、相同快照、4 MiB 临界值及超限关闭。

2026-12-12 使用 A 的入口通过 149 项、Clippy、定向 rustfmt 与 Responses Java JNI。
宿主 debug 分配计数器在预建 128 份事件上轮流送入 16384 个「中」字 delta，
只统计 arguments 调用区间，收尾逐一检查参数原值。alloc/realloc 由 82688 次降到 768 次，
累计申请字节从 416512 降至 145152。该计数不含 JSON 解析、JNI 或 Room，
不能推断真机延迟和峰值。设备仍需检查多工具长回合的内存与取消。

### N · MCP 等待中的连接

M 已推送为 `d336f6cec5cab946fd3e9d47c953db7ca89a5244`。
Android 读取超时、Node 工具请求和默认启动超时均为 180 秒，但 bridge 在 120 秒无收发
就结束连接。使用真实 bundle、TCP 和 stdio 子进程，在派发完成的同一事件循环注入 timeout，
修复前 spawn、toolcall 两项均提前收到 EOF。现在仅在该连接没有等待中的命令时回收，
下一条 list 回包后再次注入，确认空闲连接确实关闭。没有改变请求超时和重试策略。

2026-12-12 同 C 的源码、资产和验证入口，锁定 TypeScript 编译、打包及 12 项通过。
此处只注入事件，未实等 120 秒。本地另测 120 至 180 秒间真实返回、超时、取消、
断开后迟到响应及服务无输出的场景；不得把超时视为允许重发的证据。

### O · Android MCP 连接回包校验

N 已推送为 `fa1aed00ccb0d0f70f664aab721016f500716482`。
宿主连接原先直接交付下一行 JSON。真实 TCP 测试中，上一条命令的重复成功回包、
缺失 ID 的回包都被错误接受。将 `MCPBridgeConnection` 原类同包独立成文件，
由 `MCPBridge.kt` 注入原 AppLogger 关闭错误处理，保留原互斥锁和连接寿命。
读写两侧严格校验编号，协议异常关闭连接。既有无 ID 低层测试仍可用。

2026-12-12 Kotlin 2.4.21、coroutines 1.11.0、JUnit 4.13.2、宿主 JDK 21 实编连接类与
`MCPBridgeConnectionTest`。新增错包用例修复前 2 项失败，修复后 9 项连续运行五次全通过，
含迟到、类型、错误响应、超时单发和取消后服务端 EOF。完整 `MCPBridge.kt` 依赖 Android，
未随宿主类编译。按下方 Gradle 的 `*MCPBridge*` 入口复查接线，确认旧调用者没有手工传入
数字 ID，检查部署过的旧 bridge 是否原样回传 UUID，并做设备复用与取消验证。

### P · R8 映射和真实 DEX 联合验收

O 已推送为 `8249f4b5a0caa0319fe38d39fab201a7b513b15a`。
现有实包审计以 ELF 导出和 DEX 类名检查 JNI，不能验证优化后的 native 声明、
参数类型及回调。新增 `ci/script/check_android_r8.py`，复用既有 apkanalyzer 调用，
配对 mapping 与 DEX 标记并逐一验证描述符。新增 `ci/test/test_android_r8.py`
交叉核对原 ELF 导出清单并覆盖错包、坏摘要、跨块标记、类型、重载和方法修饰符。
命令见 [Android 构建验证](../../doc-src/dev-core/android_validation.md#r8-与-jni-的独立检查)。

2026-12-12 依据官方仓库摘要核对平台 37.2、Build Tools 37.0.0 和命令行工具 23.0。
Kotlin 2.4.21 / JVM 17 目标实编五个生产 JNI 桥接类，独立运行 Build Tools 所带 R8
和 apkanalyzer，未运行 AGP。带项目规则及 AndroidX annotation 1.9.1 的真实 consumer
规则时，DEX 归档的 28 个 JNI 方法和两个回调通过。隔离实验中省略 consumer 规则，
Observer 被重命名，入口按预期拒绝 generate 签名漂移；混用两次 mapping 也被拒绝。
未删除生产依赖或规则。Python 的 R8 和 Android 审计两组共 21 项通过。
本地必须用完整 APK 复验，独立归档不包含实际应用、签名或原生库。

### Q · 仅限 Nightly 的优化构建入口

P 已推送为 `b4f73c55c7cf5ca27e780b5fdd3ec15842d096f6`。
`buildSrc` 的 `NightlyOptimization` 将显式开关和独立文件名绑定；`apps/android/build.gradle.kts`
只接入 Nightly，保持默认优化、资源、签名、版本及其余变体。QuickJS 的
`KiyoriQuickJsEngine.resolveMethod` 按公开名称和参数个数反射，app 的显式 keep 却仍指向旧包。
校正 `proguard-rules.pro` 到实际 `JsEngine$JsToolCallInterface`，保留现有 @Keep。
未发现已发布包失败证据。未新增忽略告警，也未改工作流。

2026-12-12 以 Kotlin 2.4.21、JVM 17 目标单独编译策略及 JUnit 用例，3 项通过。
新规则下重跑 P 的独立 R8 归档通过，未包含 QuickJS 类。P 的 Python 测试由既有
`ci/test` 发现，策略测试由原 `:buildSrc:test` 发现，未执行 Actions。固定 Gradle、
AGP、完整运行时依赖图、设备及实包均待本地验证，出现问题先移除开关并复建普通 Nightly。

### R · 记忆文档切片的工作内存

Q 已推送为 `9892df601b586fd272405f52c5c61b74cb474bee`。回读确认截至 Q 的 18 个远端提交
父链连续，34 个差异文件的 blob 与审查副本相同，main 仍为起点。另独立实编
`ToolExecutionLifecycleTest` 通过既有 5 项，未据此推断完整执行账本已验收。

原 `memory.rs` 复制整篇 UTF-16 再切片，JSON 输出再次构造 Value 树。现改为滚动窗口和
直接序列化区间，输出仍按原 Kotlin UTF-16 偏移。新增 140 组边界与全量参考比对、
重叠上限及 `KiyoriMemoryCore.java` 跨 JNI 代理对、标点和超限校验。

2026-12-12 使用 A 的入口通过 151 项、Clippy、定向 rustfmt、Responses 和记忆 Java JNI。
预建 200 万个 ASCII 字符，宿主 debug 单次 plan_document_json 的 alloc/realloc
从 3688 次降至 20 次，累计申请从 9616717 降至 134480 字节，1220 个区间的结果摘要一致。
中文、emoji、混合标点另作对照。未计 JNI 转码、Kotlin 切片或设备峰值。
本地检查知识导入时的正文拼接、引用位置、空白片段以及超限错误，禁止用真实私有文档做夹具。

### S · 事件原文与 writer 回执一致

R 已推送为 `923a210a039d32bb5b2ce97956fe049f53dafd65`。
OpenAIProvider 原来先 trim 再通过 JSONObject 重写 SSE data。实测重排了键、空白和
数字拼写，原文回执测试失败。改由原文进入 Rust 协议校验、Room 事件和审计输入；
对照核实 repository 按原文求摘要，DAO 同时比对摘要与文本。旧记录按原存储文本重放，
若旧版归一化记录与上游重复帧拼写不同会安全拒绝，禁止回退到宽松等价。
本地重点复查同序号重传、旧库恢复、前后空白、多行 UTF-8 及超限时的错误归属。

2026-12-12 用固定 Kotlin 编译器、项目真实源文件、Android 平台编译类路径、主机 JNI 与
JUnitCore 运行 OpenAIResponsesCommitBoundaryTest 和 ServerSentEventReaderTest，修改前
新增用例使 14 项中 1 项失败，修复后 14 项通过。G 的恢复测试已在主机执行。
写入回调按测试夹具独立计算回执，未启动 Room，未编译完整 OpenAIProvider 或运行 Android 测试。

### T · SSE 逐字符过滤及断流对照

S 已推送为 `3ac60d744eba7722e6539823b44066fbc53c372e`。
旧读取器先复制每一行，再切出字段追加到事件。改为只保留字段匹配进度和当前事件 data。
混合 BOM、各换行、空 data、错拼字段、中文及 emoji，遍历 UTF-16 截断位置并分别注入
干净 EOF 与 IOException，核对尾行和原异常对象。主机 JUnitCore 的 ServerSentEventReaderTest
在修改前后均为 7 项通过。共享入口影响 OpenAI、Gemini、Anthropic，需本地分别回放终态和断流。

2026-12-12 主机 ThreadMXBean 在构造 reader 后对单次 readData 计数。2 MiB 注释的累计
申请由 6816784 降至 352 字节，十万行心跳由 10401936 降至 104 字节，十万行 abc 数据由
27182328 降至 1579952 字节，输出长度和摘要各自相同。未测设备分配、耗时或进程峰值。

### U · 持久事件在读取阶段执行原字节预算

T 已推送为 `d5343fc63b061d640ecec7f6c8ecdcf626e5fcdc`。
原先 4 MiB 检查发生在整段事件构造、JSONObject 解析和 JNI 转码之后。读取器现对持久
Responses 直接按 UTF-8 计费，代理对、空 data、拼接换行均纳入，超限停止且不交付前缀。
Provider 重查取消后映射到协议错误，避免按传输故障续接。其他端点保持原额度。
本地需检查大图片事件、超限状态写入、取消竞态，以及无自动重提或 GET 循环。

2026-12-12 主机 JNI 与 JUnitCore 运行 S 中两组及 OpenAIResponsesExecutionStateDeltaTest，
共 21 项通过。精确 4 MiB 原文通过双层校验，额外 1 字节在两层分别被拒绝。
初次夹具缺失 created 的嵌套 response，已按真实协议补齐，同时确保小数序号测试只改变数字。
尚未执行完整应用编译和网络端到端测试。

### V · 按写入确认交付精确的累计计数

U 已推送为 `8ef663c0fc0d34cab00fb9f6b8dee1c8725aef51`。
J 已修复快照，JNI 确认结果仍只提供正文、工具与失败标记。现在由 Rust 按已提交原文
解析累计用量，回执带可选 usage DTO；普通 delta 不重复解析，重复回执不发布。
用显式 null 撤销失效投影，精确小数不会在 Android 端被先舍入成整数。
本包仅扩展返回值，Android 消费端需跟进；恢复重放不产生观测副作用。

2026-12-12 KiyoriCommittedResponsesStreamTest 扩展后旧实现 5 项中 3 项失败，修复后
全部通过，覆盖分段、重复、恢复后空用量终态、失败带分桶及非法精确小数。
Rust 工作区 151 项、Clippy、主机 Responses Java JNI、定向 rustfmt 通过。
本地须同步安装本提交及其后续消费端对应的 Android JNI，不能混用旧 so。

### W · Android 消费用量与兼容端点失败顺序

V 已推送为 `224f28b6afcefc16e03ac5bd480ddcb359ddcc20`。
OpenAIProvider 先前只读取末帧局部用量，兼容路径的顶层 error 还会短路计数。
持久路径只消费 V 的确认投影；兼容流在身份检查后先观察 usage，再沿用原错误解析。
本包依赖 V，回滚时先撤本包再撤 V。重点检查取消时旧 owner 不更新、大数字的精度、
分桶覆盖、已报告输出后的估算抑制和失败用量只记一次。

2026-12-12 主机提交边界、delta、SSE 共 22 项通过，包含进度、重复及失败的累计用量。
真实 OpenAIProvider 与 OpenAIProviderUsageStreamingRegressionTest 做了 Kotlin PSI 语法检查，
未完成应用类型检查。新增两项 MockWebServer 兼容流回归待本地执行；一并运行
OpenAIResponsesSubmissionFaultInjectionTest 与 OpenAIUsageObservationTest，复查真机统计面板。

### X · MCP helper 闲置回收与请求所有权

W 已推送为 `391dbf7d62afe3685f735ae35a80a704b4ac5621`。
仅访问服务详情或调用工具才更新 lastUsed，导致单纯 spawn 的进程长期残留，重启还能继承过期时间。
现在以本次启动、就绪、复用、调用及匹配回执更新活动；回收扫描按 helper 排除在途工具，
同时排除等待启动的服务。保留既有五分钟阈值、请求时限及 unspawn 后缓存语义。

2026-12-12 在测试子进程调整单服务活动时间触发生产回收入口，旧包复现未回收及启动被中断。
重新编译 TypeScript 并同步 Android 资产，npm 测试共 14 项通过，含三种实际回环传输。
本地按固定 Node 重建后核对资产，并在真实宿主检查闲置、重启、长启动取消以及连接池回收。

### Y · 工具发现完成前禁止派发

X 已推送为 `ee5993db2fc8ff88923e10bbecc86e5a22683914`。
原 bridge 只检查进程存在，网络握手后工具目录仍在加载时，真实 HTTP 夹具收到了提前调用。
改为校验当前 helper 的 IPC 连接、注册身份及 ready；收到关闭通知即撤销就绪状态，
清理未使用的伪就绪入口。仍用原错误结构回复，不等待就绪后暗中补发。

2026-12-12 使用 SDK 服务阻塞 listTools，旧包实际执行 before，修复后仅显式的 after 抵达。
重新打包 Android 资产，npm 测试 15 项通过。本地检查宿主缓存的连接标志在重启和闲置后
能否随失败失效，以及下一次用户显式调用的重新连接；不能自动重试第一次调用。

### Z · MCP Android 连接缓存失效与显式重连

Y 已推送为 `9622d4bb69c681a8213beebb1f224e2d41d29345`。
Android 原错误识别不包含 bridge 的 not active、not ready 和 helper 停止；
isConnected 仍为 true 时后续调用会持续跳过连接准备。新增结构化 bridgeState，
兼容旧 bridge 的完整错误，并复用工具调用和列表请求的失效判定。失败命令原样返回，不重发。
回滚时可先撤本包，旧宿主仍能读取原 code/message。

2026-12-12 重建并比对 Android bundle，Node 15 项、主机连接和错误判定 JUnit 11 项通过。
MCPBridgeClient 与 MCPBridgeClientTest 通过 Kotlin PSI 语法检查，未编译 Android 调用层；
本地运行两组连接测试及客户端测试，特别验证首次结果不变、显式第二次调用重新检查身份、
普通工具失败不被错认成生命周期错误。

### A 至 Z 阶段核对与后续优先级

Z 已推送为 `18a1eb781d239c7a38daa181eb39a040f2ed28ae`。2026-12-12 读回分支与基线比较，
27 个单父提交连续，45 个差异文件逐项核对 Git blob 一致，main 仍是本节记录的基线。
按下方入口组合复验 Rust 151 项、Clippy、四个主机 Java JNI 程序、Kotlin/JVM 46 项、
Python 五组 57 项、打包 MCP 15 项全部通过。Kotlin 数量包含响应提交、重放、delta、SSE、
工具生命周期、连接、错误分类和 Nightly 策略，不包含完整应用及 Mockito 测试。
18 份 Kotlin 与 Gradle Kotlin 源做了 PSI 语法检查；此结果不能替代类型检查或 AGP 配置。
已改 Rust 文件定向格式检查通过，全仓格式检查仍有 A 记录的两处基线差异。
下一步优先核对工具授权回调与账本中实际调用的一致性、时钟变化及多服务调用路由。

### AA · 授权和执行回调的不可变身份

A 至 Z 交接检查点为 `c2c72e66993ae5c37214e7a6f0f9b79992ff8e58`。
KiyoriToolInvocationCoordinator 原来只比对三个主键字段，传给 Rust 的快照来自当前行，
回调上的工具名、参数与本地 execution 即使不同也会被忽略。实测错误执行 ID 仍能通过批准。
现核对登记后规范化身份，保留原操作 ID 算法、代际与 attempt 决策；状态不要求静态相等。
本地复查旧记录补齐后使用新回执，以及并发授权、重复领取、恢复后迟到结果。

2026-12-12 新增 KiyoriToolInvocationCoordinatorTest，使用真实实体、生产 Kotlin 协调器和
主机 JNI，修复前 2 项中 1 项失败，修复后 2 项通过。包含仅差 1 的大整数参数、独立参数摘要、
工具名、执行 ID、等价重排登记、重复领取和未知结果后的正确代际。Room 事务仍待本地验证。

### AB · 工具账本的时间顺序

AA 已推送为 `ed8278d93ac39e2d9e0b7023e86995914d719003`。
旧实现仅给 updatedAt 保留上次更新时间下界，设备墙钟回拨后 startedAt 可早于批准，
completedAt 可早于领取。读取旧的非规范化参数还会把完成时间改成检查时间。
共享行内时间下界，只在实际进入终态时写完成时间；不改表、不反推历史间隔或跨行顺序。

2026-12-12 AA 主机入口下两条新增回归先失败，修复后共 4 项通过，覆盖领取、完成、拒绝、
取消确认、重复完成及旧行检查。待本地以 Room 实库复验同一行重读、迁移和设备时钟回拨。

### AC · 流式事件和工具身份摘要分配

AB 已推送为 `430d5457ada131c12931c88a2fa20847b0f0b463`。
Rust 事件和工具账本原来按每个摘要字节建立格式化字符串再拼接。改为直接向一份预分配
字符串写小写十六进制，保持原 SHA-256 输入、输出与操作 ID 前缀。新增独立固定向量
覆盖规范化参数、operation ID 与包含中文、emoji、NUL、换行且摘要带前导零的文本。

2026-12-12 Rust 工作区 152 项、Clippy、Responses Java JNI、协调器 JUnit 4 项与定向
rustfmt 通过。主机调试版同一批 8192 个进度事件 prepare 加 confirm，分配及重分配次数
450560 降至 172032，累计申请字节 14916522 降至 12426154，末次摘要相同。
未计 JVM 和 Room。原离线恢复回归仍用独立格式化实现逐事件核对摘要；本地复查旧库回放。

### AD · 对话审计摘要的兼容性与分配

AC 已推送为 `aa6e27e249147ceb598290b2fe83bb121c59e7c5`。云端环境重启后先按远端父版本核对五个文件，
再提交并验证分支。恢复固定 Rust 1.100.0 后又复验工作区 152 项、Clippy 和四组主机 Java JNI。
原 ConversationAuditHasher 每个字段为计算长度编码一次，拼成整条事件后再次编码，
并为每个摘要字节构造 Formatter。改为每字段只编码一次，逐段更新独立摘要实例，
复用 Kotlin 标准十六进制编码。独立向量覆盖 256 种字节、中文、emoji、NUL、换行和原有链序。

2026-12-12 原实现与新实现分别运行 ConversationAuditHasherTest，均为 2 项通过。
主机 JDK 21 预热后 ThreadMXBean 测量 4096 次，四引用事件的累计申请量从 194894000
降至 43384832 字节，短 payload 从 80039480 降至 4849664 字节，输出摘要逐组一致。
未测设备峰值或速度。本地用历史脱敏样本对比审计导出、重放和 seal 校验，禁止重写旧链。

### AE · Android 账本与审计复用字节摘要

AD 已推送为 `5f07699a04dbfb71fa81ff1253d94903699f06ab`。ProviderExecutionRepository 与 ToolExecutionManager
各自保留逐字节 Formatter。三处调用改用 AD 的现有入口，旧行摘要仍核对存储原文。
新增同一大整数与 Unicode 参数在 Android 摘要、Rust 规范化回执和旧行补齐之间的对照，
旧原文带错摘要仍拒绝。

2026-12-12 主机 ConversationAuditHasherTest、KiyoriToolInvocationCoordinatorTest 共 7 项通过，
真实 repository 和 manager 两份文件做 Kotlin PSI 语法检查。两者未完成 AGP 类型检查，
请独立检查生成的 Room DAO 和工具权限到 handler 的链路，并复验旧行和重复事件。

### AF · 请求诊断不能消费实际发送权

AE 已推送为 `e6320d3ddd9919a27288435f638dab8e1e850823`。LlmLogPrivacy.summarizeRequestBody 对所有 RequestBody
执行 writeTo，导致一次性或双工请求在网络发送前就被消费；runCatching 还吞掉取消。
诊断现在跳过这两种请求的写入，保留可取的声明长度。普通读取失败仍只报告 unavailable，
原取消对象继续传给 owner，不把严重运行时错误伪装为缺失诊断。

2026-12-12 主机按固定 OkHttp、Okio 编译并运行 LlmLogPrivacyTest，7 项中 2 项先失败，
修复后 7 项通过。无真实网络和凭据。当前正式 Responses JSON 使用可重复写入的请求体；
持久请求指纹另有独立入口，需继续统一。本地检查各 Provider 追踪与取消时的请求次数。

### AG · 持久请求指纹与诊断共用一次读取

AF 已推送为 `8234b6886883a82c434daf9ae6724aafcb6d5a1c`。持久 POST 原来为账本和日志分别调用 writeTo，
各自构建完整 Buffer 和字节数组。改为读取一次，在原始 Okio 缓冲上计算完整 SHA-256，
再解析结构，日志只保留原 16 位短摘要。不可重复写入或读取失败在创建执行前拒绝，
不改变模型请求、授权与重试策略。本改动减少一次完整请求读取，仍需一次 JSON 解析。

2026-12-12 主机 LlmLogPrivacyTest 共 9 项通过，包含写入次数、跨段 UTF-8、完整指纹、
日志边界、一次性和双工拒绝及失败原因。OpenAIProvider 与 502 故障注入用例仅做 Kotlin PSI
语法检查，后者增加固定请求体完整摘要断言。待本地核对仅一次 POST、账本完整指纹和
传输短摘要，确认断线续接 GET 不携带旧 POST 的结构。

### AH · 诊断角色只记录固定标签

AG 已推送为 `d4da7290d51835ca7648c19595c91948b09a16a9`。诊断把任意 role 转为字符串并用原文作键和日志标签。
测试复现带换行的自定义角色进入日志，2048 个不同角色生成 2048 个键。改为读取原类型，
仅保留七个固定协议角色，其他非空值合并为 other。保留缺失、空白、null 的忽略语义。
跨 messages、input、contents 统一处理，网络请求和指纹不变。

2026-12-12 主机 LlmLogPrivacyTest 新增两项修复前均失败，修复后 11 项全过。待本地
AGP 及设备日志核对自定义角色只剩 other 计数，使用旧标签筛选日志的工具需相应调整。

### AI · 消除多服务默认派发歧义

AH 已推送为 `db517400162802fced10a9b6be7942cadb1d6ce1`。原 toolcall 在 name 省略或为假值时取首个活跃进程。
两个同名 echo 工具的 stdio 实进程复现第一个服务收到 7 次调用，预期仅 2 次。改为只允许
单注册时省略，明确给出的目标原样匹配，歧义或类型错误在 IPC 派发前失败。即使一个服务
闲置也不能隐式切换。MCPBridgeClient 已携带服务名，旧 MCPBridge 无名入口在多服务时
需迁移到明确指定服务的调用。

2026-12-12 npm --prefix tools/mcp_bridge test 重新编译和打包，16 项通过，bundle 与
Android index.js 逐字节一致。逐进程计数证实拒绝路径没有工具副作用。待设备验证多插件、
闲置回收、同名工具和旧客户端的明确错误反馈。

### AJ · 并发启动请求各自结算

AI 已推送为 `b7d1fa26ca64b6c7dbb7b29b524a0df67390de25`。原 bridge 以服务名保存唯一的待启动请求，后到的请求
覆盖并拒绝先到者。真实 HTTP 工具发现和启动中停止两条路径都复现了 spawn request replaced。
现在按服务登记等待集合，先撤销整组再分发成功或终止。超时按请求清理，断开按连接清理。
同一服务限 32 个等待者以约束日志回包放大，第 33 个明确失败。配置变更仍走原注销路径。

2026-12-12 npm --prefix tools/mcp_bridge test 重建并通过 19 项，Android 资产与 bundle
逐字节一致。阻塞真实工具发现期间注入单请求到期、短连接断开、32 个有效等待者和超额请求，
核对回包 ID、就绪与未提前派发。另测启动中 unspawn 两个请求全部失败。待 Android 并行会话
实测连接取消与重启，回滚时将 TypeScript、测试及 Android 资产一起还原。

### A 至 AJ 阶段核对与后续优先级

AJ 已推送为 `8933917279002f634b0daf25385b4ab5ff667ad7`。2026-12-12 从 GitHub 读回 38 个提交，
逐一核对为单父链，基线至该提交共 55 个差异文件，Git blob 逐项一致。main 仍在基线。
主机把 48 份真实 Kotlin 源和测试一起编译，启用 -Xcheck:jni，11 个测试类共 64 项通过。
在上次 46 项基础上增加审计摘要、工具协调器与 LLM 诊断。27 份改动的 kt/kts 通过 PSI
语法检查，13 份改动的 Rust 文件定向格式检查通过。Python 五组 57 项再次通过。
本次组合复验没有加载完整应用，Provider、Room 数据库、MCPBridgeClient 和构建接线仍须
在下方本地矩阵实际验证，不能用主机结果替代。下一步核对 Responses 新旧字段合并与
流式解码资源释放。

### AK · 保留显式 Responses 输出格式

A 至 AJ 交接检查点为 `5c2e9987d270fda6fe80649d5aaf0003fc2c63fb`。原别名转换无条件插入 format，
导致显式严格 schema 被旧 response_format 覆盖。共享夹具和真实 Java JNI 均复现输出
只剩 json_object。现在按字段是否存在补充，保留整个 text.format 和同级 verbosity。
只提供旧字段时沿用原转换，不改变其他模型控制和缓存规则。

2026-12-12 Rust 工作区 152 项、Clippy、四个主机 Java JNI 程序及该文件 rustfmt 通过。
新增共享用例与 Java 的独立、统一编译入口均检查优先级。固定 rustfmt 同时规范了该模块
原正则换行，表达式未改。全仓格式检查仍报告未改动的 kiyori_search/src/tests.rs:184。
本地运行请求共享夹具、真实 Provider 构造及 JNI 联测，复查同时配置两字段的旧模板输出。

### AL · 空 assistant 占位不产生虚构正文

AK 已推送为 `aea8daa30ffd5bde6fec95ad005247069f65698e`。Android Chat 源中空 assistant 可用 JSONObject.NULL
表示，旧转换对所有角色生成字符串 null。共享回归中一条真实字符串和两个 JSON 空值
变成三条正文。已将 assistant 空值在消息投影处排除，保留工具登记与闭合检查，不变更
用户 null 及工具输出 null 的原合同。不清理或改写已存历史。

2026-12-12 共享夹具与 Java JNI 修复前均失败，修复后 Rust 工作区 152 项、Clippy、
四个主机 JNI 程序、定向 rustfmt 通过。覆盖普通与 plain 转换、统一编译及缺工具结果报错。
待本地核对首包前取消、历史恢复与空正文工具轮次，检查实际请求及对应上下文估算。

### AM · 扩展文本不得携带推理元数据正文

AL 已推送为 `ae73a660bf60ddafc2efbbac0216475e0cf45b1d`。扩展片段的 text 会转为 input_text，
但先前绕过标准文本的标签清理。回归复现同一加密元数据既进入独立 reasoning 又原样出现
在正文。合并转换分支，保留普通扩展文本及其他 provider 标签，不更改图片、音频或视频处理。

2026-12-12 新增回归修复前在 extension 失败，修复后普通与 plain 模式各五种文本输入通过。
Rust 工作区 153 项、Clippy、四个主机 Java JNI 程序和两个改动文件 rustfmt 通过。
待本地核对多模态历史与推理开关，确认旧自定义片段中已识别的标签不再作为可见文本发送。

### AN · 逐项约束推理历史展开

AM 已推送为 `0af0961ac5eeae6c07e5aa7c8e9994704bccb154`。原来先收集全部标签位置并解码整条消息，
仅在消息处理完后检查历史项数。边界测试复现只剩一个位置时仍加入两项。
现按需扫描，保留原最内层标签语义，在下一项解码前检查 16384 项总预算，并在建立
片段索引前检查数组长度。清理末尾空白也不再复制整个已清理字符串。

2026-12-12 Rust 工作区 154 项、Clippy、四个主机 JNI 程序和定向格式检查通过。
追加公开编译入口压力断言后定向通过，单条消息含 16384 枚可解码标签和一个损坏尾项，
在请求字节预算内按项数拒绝，预算内坏标签仍返回元数据错误。待设备验证超限错误展示。

### AO · 减少大历史编译的中间副本

AN 已推送为 `511a9e575c3fda434cadacb77a7eb47245d3da45`。关闭思考预处理即使没有匹配标签也复制整段文本，
已转换的 content 还通过 json! 按引用再次序列化。改为未改变时借用，确有清理时才替换，
将转换结果直接移入消息。仍须持有解析后的源历史和输出，不宣称整条链路零复制。

2026-12-12 约 1 MB 中文及 emoji 夹具的地址断言修改前失败，修复后验证扫描、原地预处理
和独立消息构造复用指定缓冲。共享请求、缓存和图文分组等 Rust 工作区 155 项通过，
Clippy、四个主机 JNI 程序、改动文件格式检查通过。实机峰值内存与耗时待本地测量。

### AP · 持久 SSE 严格解码 UTF-8

AO 已推送为 `6973ad6d6a0421b67ba98546f9a5d3da312e82bf`。OkHttp charStream 遇到损坏字节会替换成字符，
实测损坏的参数仍交付。持久 POST 和续接 GET 改为按块严格解码，先交付坏字节前已闭合的
事件，编码错误不能沿用 IO 缓冲尾行。Provider 先复核取消，再以协议错误停止。
仅作用于持久路径，声明其他字符集的非 UTF-8 中转需单独复核，普通兼容流未更换解码器。

2026-12-12 用真实 OkHttp ResponseBody 复现后，主机组合编译 48 个 Kotlin 文件，
11 个测试类共 68 项通过。覆盖合法替换字符、单字节至 8192 字节分片、截断、非法代理、
前一帧与坏终态同批到达。真实 JNI 与模拟写入回执验证游标只到 1，终态未发布。
OpenAIProvider 仅通过 PSI，需在本地验证协议错误落库、取消竞态及无额外 POST 或 GET。

### AQ · 码点中途断流保留原异常

AP 已推送为 `de49508bd3651d21c3a2ff36e5e58fcd14a88bf1`。在合法 JSON 尾部只读到表情第一个字节后注入
EOFException，AP 会交付该字节之前碰巧可解析的前缀。现在检测解码缓冲是否有未消费字节，
中途中断时抛出同一传输异常，不把损坏前缀交付终态判断。字符边界中断仍交付有效尾行。

2026-12-12 主机 ServerSentEventReaderTest 新增回归在第一个字节处先失败，修复后共
13 项通过，逐一覆盖四字节字符前后及内部的五个切点，含前一帧交付和连续读取异常身份。
本地需在真实 HTTP 分块中检查有游标时只续接同一响应，无游标时不重发 POST。

### AR · Rust SSE 结束判定与缓冲释放

AQ 已推送为 `8e85ce39484fe46301bac7c91a3449e3910d1062`。离线 Rust 解码器在无换行 EOF 未应用首个 BOM
规则，且关闭时 clear 仍保留大帧内存和最后 ID。两项回归分别复现 BOM 误判与关闭后
仍持有 ID。统一 UTF-8 和首行处理，关闭时丢弃所有载荷，仅保留重试建议。

2026-12-12 Rust 工作区 157 项、Clippy、四个主机 JNI 程序及定向 rustfmt 通过。
覆盖 512 KiB 未完成帧、非法编码结束、首个与后续 BOM、截断字节和重复关闭。
这是 Rust 分帧器及离线组合链路的行为，Android 实际读取仍按 AP 和 AQ 单独验收。

### AS · 复用 Rust SSE 短行缓冲

AR 已推送为 `a1be4ebae778c514d58698868759a5a1539aa957`。原实现每行移出缓冲后直接丢弃，常规心跳和
短 delta 也反复申请。现在只保留容量不超过 16 KiB 的行，长行及时归还。预留 data
换行字节，复用上次 ID 存储，无 data 的事件块清空类型时不再持有大分配。

2026-12-12 新增 10000 轮心跳、ID 与 data 组合测试，原实现未保留短行缓冲。
修复后验证地址和容量不变，512 KiB 空事件类型结束后两处容量均为零。
Rust 工作区 158 项、Clippy、四个主机 Java JNI 程序、定向格式检查通过。未测设备性能。

### AT · JNI 输入输出错误与候选确认共用会话边界

AS 已推送为 `e279ad8ae5421e22913179330693fa37eb8a97c2`。旧 JNI 在取得会话前转换输入，
无效字符串绕过 abandon。真实 JVM 先传 null 回执再传合法回执，原候选仍能被确认。
现在只在定位句柄时持有注册表锁，单会话锁覆盖输入校验、动作与输出转换。
复用统一 JSON 限制和 JVM 异常处理，不改 JNI 签名或操作码。已关闭句柄先报关闭错误。

2026-12-12 Java -Xcheck:jni 覆盖缺字段、null、孤立代理项和超限输入，均保留原错误，
后续确认被拒且最后游标仍为 -1。Rust 工作区 158 项、Clippy、四个主机 JNI 程序、
定向 rustfmt 通过。未制造真实 JVM 内存耗尽。待本地检查 arm64 重建、并发 close 与跨会话隔离。

### AU · 并发 JNI 句柄与出站故障注入

AT 已推送为 `2465e33db4a0c5550c81004699a6482469744f97`。增加独立并发证据。真实 Java JNI 用 8 线程、
32 轮屏障让 256 个流共享同样的远端 ID、序号与正文，交错正常确认、错会话回执、
无效输入和旧句柄访问。Rust 在会话内注入出站失败，验证确认前丢弃、确认后保留游标，
另在单个动作阻塞时核对 close 先撤销查找、等待完成且不阻塞其他会话。

2026-12-12 并发 Java -Xcheck:jni 程序独立连续运行三次通过。Rust 工作区 160 项、
Clippy、四个主机 Java JNI 程序及定向格式检查通过。注入异常不等同于系统内存耗尽。
Android 真机需核对进程重建与多会话同时取消，逐个比对 Room 事件和最后可见投影。

### A 至 AU 阶段核对与后续优先级

AU 已推送为 `0ac2fbf54b447d9d9b6137a30fc59a361a0c209b`。2026-12-12 从 GitHub 逐项核对 50 个提交
的唯一父提交，历史从本节基线连续，62 个差异文件的 Git blob 均与验证副本一致。
main 仍为原基线。至此交接正文已逐个记录全部 50 个 SHA，可与下方按提交先后排列的日志比对。

AT 后重新加载主机 JNI，Kotlin/JVM 11 个测试类共 69 项通过。Rust 160 项、Clippy、
四个 Java JNI 程序、已改 19 个 Rust 文件格式、Python 57 项、27 份 Kotlin/Gradle 脚本
PSI 通过。MCP 上次随 AJ 重新打包后 19 项通过。全仓 rustfmt 当前仅报告未改动的
`crates/kiyori_search/src/tests.rs:184`。下一步优先核对文件工具取消在读取返回时的边界。

### AV · 搜索阻塞读取返回时先核对取消

A 至 AU 交接检查点为 `313d33dd2688b906385fd64f6e525fb394502c3c`。原来 fill_buf 返回后可复制和匹配已取消的
新行，且把取消包装成路径读取失败。注入取消并返回命中行时，原读取器报告成功，
上层也返回错误分类。文件打开、二进制探测与普通扫描现都在消费返回值前复核取消。
不改变文件授权、遍历规则、预览或匹配上限，不承诺打断内核中的阻塞调用。

2026-12-12 两项回归先失败，修复后覆盖数据、EOF、迟到 I/O 异常，未复制新字节。
Rust 工作区 161 项、Clippy、四个主机 Java JNI 程序、cargo fmt --all -- --check 通过。
本次按固定 rustfmt 规范了同一测试模块原有断言换行，至此两处基线格式差异均已消除。
待设备核对大文件与映射目录中止延迟、协程取消和连续搜索。

### AW · 搜索 JNI 在转换请求前检查取消

AV 已推送为 `2368d988c8dc0152b17c0e352c3bd732d7762b7d`。取消句柄已生效时仍先读取全部路径与模式，
真实 JNI 复现无效路径掩盖已知取消。将核心信号检查复用到 JNI 请求转换过程，
同步调用仍有独立信号，已关闭句柄继续拒绝，不复用另一搜索的状态。

2026-12-12 Java -Xcheck:jni 新增取消后 null 路径及 1024 个模式最后一个含孤立代理
的回归，活跃句柄仍拒绝非法输入，随后正常搜索通过。Rust 工作区 161 项、Clippy、
四个主机 JNI 程序、全工作区格式检查通过。待本地复核协程停止与批量搜索实际响应。

### AX · Provider 事件写入与重复回执的消息归属

AW 已推送为 `1db361a2411032b86ad725d3e46caaab9b5d3157`。创建执行时检查六项身份，追加事件却允许同一执行搭配错误的
消息、供应商或模型，重复分支还会提前返回，外层审计请求随之使用错误归属。将已有六项
约束收敛到 MessageProviderStateEntity.requireOwner，追加与重复回执均核对执行身份及远端 ID。
旧序号可携带当前快照。未改表结构、索引或重放序号。

2026-12-12 Kotlin 2.4.21 与 JUnitCore 主机探针调用真实 DAO 默认事务方法，代理 Room
生成的 SQL 入口。修复前错误会话被接受，修复后首次与重放各七种错配均拒绝，合法首次
与重放通过，连同 ProviderExecutionSequenceTest 共 3 项通过。探针仅在 work 下使用。
四份 Kotlin 变更通过 PSI。提交的 ProviderExecutionDaoAndroidTest 使用真实内存 Room，
仍待本地编译和运行，需检查异常回滚、消息、事件、游标及外层会话审计归属。

下一包先用同一消息的两个 hop 验证旧执行迟到事件是否覆盖新执行的 latestExecutionId。
本包只验证入参和执行行的对应关系。另查系统时钟回拨对时间字段、落库及重开的影响，
先复现再修改。新云端环境从本专项分支尖端读取，不能依赖原 work 探针或部分检出。

### 本地独立审查与验收清单

I 已推送为 `2b9f8d614366876d032bec042be37964b9ecd529`。每个工作包的提交记录在后一节。
交接文档不能包含自身提交哈希，最终 SHA 以本次取回的远端分支尖端为准。若用户另给出
交付 SHA，先比对；若不同，先分离新增提交的来源。以下命令在独立检出目录的仓库根执行。

1. 取回基线和候选，逐个审查 `git show <sha>`，确认父链、精确文件、生成物与源代码同步。
   先审查再整改，禁止自动合并。对比后续 main 在同一状态机、JNI、MCP 和构建文件的差异。
2. A、B 重点核对精确大整数、授权撤销顺序、零 attempt、旧行补齐及取消结果未知。
   C 至 E 在独立本地回环复现同号多连接、跨包 UTF-8、注册替换和重启竞态，再检查日志。
   F、G 独立检查断流原始字节、写入回执、末次快照、进程恢复及 JNI 制品版本一致性。
   H 对比实际模型编译夹具和 v2 摘要，I 核对上层不重复加行号。
   J 至 M 与 S 至 W 核对断线、工具分段、序号冲突、精确用量、4 MiB 边界和跨语言重放。
   N、O、X 至 Z、AI、AJ 检查短连接、闲置、旧进程迟到事件、多服务误派发和启动超额。
   P、Q 对比默认和优化 Nightly，R 核对 UTF-16 窗口与文档分段。
   AA 至 AE 检查授权身份、旧账本回填、时钟回拨、审计与完整摘要一致性。
   AF 至 AH 复核双工或一次性请求、持久 POST、日志标签与异常传播。
   AK 至 AO 对照共享请求夹具、严格 schema、空值、加密推理、多模态和超限拒绝。
   AP 至 AS 同时审查 Android 严格 UTF-8、网络中断与 Rust 离线 EOF 不同交付语义。
   AT、AU 重点验证输入损坏、回包失败时的游标、并发 close 及跨会话回执拒绝。
   AV、AW 用大文件和取消句柄复查读取、转换及错误分类。AX 复核多会话和多模型错配。
   在获准的隔离设备执行下列 Room 专项，检查真实事务，不以语法通过代替。
3. 云端仅按固定提交取得相关源文件及完整 Rust 工作区，按 Git blob 校验。GitHub 接口能够读取
   固定终端提交，未完整克隆。P 取得固定 SDK 的平台和两组工具，后续宿主编译也使用该平台类路径。
   无完整开发配置、NDK、Gradle 缓存及固定预编译输入，
   `apps/android/libs` 在 Git 树中仅有占位文件。按[构建指南](../../doc-src/dev-core/BUILDING.md)
   准备 libs、models、subpack、jniLibs 四份归档、M9 播放器、办公引擎和 Nightmare 固定来源，
   核对工具链和摘要。不要使用宿主 .so 替代 Android 库，不清理本地私有输入。

```powershell
$base = 'a1eb534bceae279cc0c6d672680f9b3fef71ac99'
$branch = 'codex/engineering-maturity-20261212'
git fetch origin main $branch
$tip = git rev-parse "origin/$branch"
git log --reverse --format="%H %s" "$base..$tip"
git diff --check "$base..$tip"
git diff --name-status "$base..$tip"
git log --oneline "$base..origin/main"
git status --short --branch
if ((git rev-parse HEAD) -ne $tip) { throw 'Use a separate checkout at the reviewed tip' }
if (git status --porcelain --ignore-submodules=none) { throw 'Preserve existing changes before verification' }
git submodule update --init --recursive -- libraries/terminal
git submodule status -- libraries/terminal
```

确认当前 HEAD 为已审查候选，工作区干净，gitlink 与本节起点一致。脚本均逐条检查退出码。
本分支不使用 `--require-main`，该参数留给以后实际 main 的正式检查。云端缺完整候选树，
未运行全仓门禁、完整 Python、文档目录、WebChat 及 fresh clone。2026-12-12 项目虚拟环境
Python 3.12 补充运行 `ci.test.test_android_audit`、`test_android_build_mode`、`test_android_export`
和 `test_documentation` 四组共 52 项通过。P 增加 `test_android_r8` 后五组共 57 项通过，
截至 Z 的六份变更文档通过 `style_issues`。全仓格式检查若仅报告
`crates/kiyori_core/src/assistant/responses_request.rs` 与 `crates/kiyori_search/src/tests.rs`，
先对比基线与工具链，不自动修改其他文件。

```powershell
. .\tools\android\activate.ps1 -HostTests
$py = '.\.venv\Scripts\python.exe'
& $py -B tools/android/check_environment.py --host-tests
& $py -B ci/script/check_fresh_clone.py --repository .
& $py -B ci/script/check_formal_readiness.py --repository .
& $py -B ci/script/check_architecture_boundaries.py --repository .
& $py -B ci/script/check_documentation.py --repository . --base $base
& $py -B -m unittest discover -s ci/test -p 'test_*.py'
& $py -B ci/script/normalize_lint_baseline.py --check
cargo test --locked --workspace --features kiyori_core/anima-tokenizer
cargo clippy --locked --workspace --all-targets --features kiyori_core/anima-tokenizer -- -D warnings
cargo fmt --all -- --check
cargo build --locked -p kiyori_search_jni -p kiyori_runtime_jni
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_runtime/com/kiyori/platform/ai/KiyoriResponsesCore.java target/debug/kiyori_runtime_jni.dll
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_runtime/com/kiyori/platform/memory/KiyoriMemoryCore.java target/debug/kiyori_runtime_jni.dll
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_runtime/com/kiyori/platform/anima/AnimaTokenizerBridge.java target/debug/kiyori_runtime_jni.dll
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_search/com/kiyori/platform/search/KiyoriNativeSearch.java target/debug/kiyori_search_jni.dll
npm --prefix tools/mcp_bridge ci --ignore-scripts --no-audit --no-fund
npm --prefix tools/mcp_bridge test
git diff --exit-code -- apps/android/src/main/assets/bridge
npm --prefix apps/web-chat run typecheck
npm run build:webchat
```

所有 Android Gradle 单测、instrumentation 编译及执行、全模块 Lint、Release 和 Debug 均未在
云端运行。按[完整矩阵](../../doc-src/dev-core/QUALITY_VALIDATION.md)准备输入后串行运行。
先看定向用例，再看全部测试 XML、跳过数与各模块 Lint 报告。编译 instrumentation 后，
实际设备运行需用户选择隔离设备和测试账号，单独授权安装，不自动覆盖旧安装。

```powershell
. .\tools\android\activate.ps1
& $py -B tools/android/check_environment.py
.\gradlew.bat :app:testDebugUnitTest --tests "*KiyoriCommittedResponsesStreamTest" --tests "*OpenAIResponses*" --tests "*Responses*ParityTest" --tests "*MCPBridge*" --tests "*ToolExecution*" --tests "*ToolInvocation*" --no-daemon --console=plain
.\gradlew.bat :app:testDebugUnitTest --tests "*OpenAIProvider*" --tests "*OpenAIUsageObservationTest" --tests "*ServerSentEventReaderTest" --tests "*MCPManagerTest" --tests "*LlmLogPrivacyTest" --tests "*ConversationAuditHasherTest" --no-daemon --console=plain
.\gradlew.bat :buildSrc:test testDebugUnitTest compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac lintDebug --continue --stacktrace --no-build-cache --no-daemon --console=plain
# 仅限用户已授权的隔离设备
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.kiyori.data.dao.ProviderExecutionDaoAndroidTest" --no-daemon --console=plain
.\gradlew.bat :app:assembleNightly "-Pkiyori.nightly.r8=true" --no-daemon --console=plain
$optimizedApk = 'build/android/app/outputs/apk/nightly/app-nightly-r8.apk'
$mapping = 'build/android/app/outputs/mapping/nightly/mapping.txt'
& $py -B ci/script/check_android_r8.py --apk $optimizedApk --mapping $mapping --apkanalyzer (Get-Command apkanalyzer.bat).Source
.\gradlew.bat :app:assembleNightly --no-daemon --console=plain
.\gradlew.bat :app:assembleRelease --no-daemon --console=plain
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
$apk = 'build/android/app/outputs/apk/debug/app-debug.apk'
& $py -B tools/android/check_android_mode.py $apk
& $py -B tools/android/export_android.py
apksigner verify --verbose --print-certs $apk
zipalign -c -P 16 -v 4 $apk
Get-FileHash -Algorithm SHA256 $apk
$report = "work/android-audit-$(Get-Date -Format yyyyMMdd-HHmmss).json"
& $py -B tools/android/audit_android.py $apk --expected-certificate-sha256 $trustedCertificateSha256 --report $report
```

签名锚点 `$trustedCertificateSha256` 从本地已知可信公钥或历史证书独立取得。核对
`com.kiyori`、版本 0.1.0 / 1、唯一 launcher、V2、arm64、JNI、16 KB、辅助 APK 和 runtime。
Release 分开查 non-debuggable、签名状态及实际包内容，不套用 Debug 审计。默认关闭 R8 与
资源裁剪，普通 Release 通过不能代替优化验证。对照现有 native 保留规则与动态反射入口，
在单独候选上验证 mapping、缺失类、启动和工具恢复，出现问题不得把开关带入正式版本。

用户参与验收使用不含真实资料的测试会话，分别覆盖真实供应商断流、取消、重启续接、
权限撤销和并行工具、中文及 emoji、MCP 插件停启、文件搜索、旧数据升级与回退。
确认同一副作用不重发，未确认结果不宣称成功，记录脱敏证据。代码回滚在审查分支按
`git revert <sha>` 从新到旧，处理共享 TODO 冲突时保留证据。代码回滚不能撤销外部副作用
或恢复设备数据。不得强推、直接更新 main 或未经授权合并发布。

## 2026-11-16 环境诊断对话复核与标准 Shell 修复

状态：代码实现与本地验收完成；设备与真实 Provider 验收保持 `verification_pending`。

本轮以 `main / 02fbc7cc9c6911a6bcec4c2f1f821e05862a298d` 干净工作区为基线，
目标是核实用户提供诊断中的实际失败、修复可证明的代码根因及相关边界，完成定向回归、
Debug APK 和候选提交审查后提交推送。非目标为更改用户模型、DNS、代理、设备安装或
增加自动重发。变更不涉及持久化格式，可按本轮提交 revert。

### 证据与根因

- 事件 164–168：第 8 个 Provider hop 的 `73997` 字节请求体已发送，HTTP/1.1、
  `connectionReused=false`、`proxyType=HTTP`，`15156ms` 后响应头前 EOF，
  `responseHeadersReceived=false`、`callCancelled=false`。应用正确抑制自动重发；
  中断来自实际网络路由的响应头断连，不能证明是工具执行、ANR、token 限额或 DNS 引发。
  源码不能判断关闭连接的是代理还是服务端，仍需该路由现场证据。
- 文件工具的普通 `mkdir`、`find` 通过标准执行器的 `Runtime.exec(String)` 时，
  Shell 引号成为实参字符，解释了已存在父目录仍失败及异常引号。管道命令走另一分支，
  因而读取与写入表现不一致。标准执行器先等待退出再读取两条管道，也会使大输出阻塞。
- 对话中的“未启用 max_tokens 就按 4096”“堆空闲 13MB 即接近 OOM”“历史 ANR
  导致本次中断”均缺乏本次证据。配置手册原有固定数值建议会误导诊断。
- ANR 分析仍只筛选旧 `com.ai.assistance.operit` 包，遗漏当前 `com.kiyori` 业务帧；
  现同时保留两者并精确匹配包边界。报告的“ANR 次数”更正为疑似 ANR 延迟采样数，
  “空闲内存”更正为已分配堆内空闲，不能据此声称系统 ANR 或接近 OOM。

### 实施与验证计划

1. 统一标准 Shell 解释、同时排空 stdout/stderr、关闭非交互 stdin，保留退出码与取消；
   修复路径单引号、搜索尾部丢失、文件写入失败后的静默重写。
2. 在现有消息 owner 投影 Chat 传输失败阶段；审计导出先展示有界失败索引，保留原事件。
   同步中英文排障手册及生成脚本，不建立第二份审计或网络 owner。
3. 宿主 Shell 行为回归、传输诊断/审计回归、脚本回归与类型检查；串行构建 Debug APK，
   运行文档与正式准备检查，审计精确清单、提交推送并核对远端 ref。

### 本轮验收证据（2026-11-16 Asia/Shanghai）

- `:app:testDebugUnitTest` 定向运行 8 组、49 项，失败/错误/跳过均为 0：
  `StandardShellExecutionTest` 7、`DebuggerShellExecutionTest` 3、
  `ChatTransportFailureKindTest` 3、`LlmTransportDiagnosticsTest` 8、
  `OpenAIProviderLocalFailureRetryTest` 1、`ConversationAuditMarkdownRendererTest` 11、
  `AnrMonitorObservationTest` 4、`AnrCaptureBudgetTest` 12。
  覆盖特殊字符路径、大 stdout/stderr、stdin EOF、退出码、超时与取消、慢消费者尾部、
  分块 UTF-8/CRLF、空闲管道取消及业务栈包边界。宿主使用 Git Bash 执行原脚本，
  Android 固定 `/system/bin/sh -c` 参数另行断言，不视为设备 Shell 实测。
- `node --test tools/example_packages/kiyori_editor.test.mjs`：12 项通过、无失败或跳过；
  `tsc -p extensions/tsconfig.json --noEmit --pretty false` 无错误。
  两份生成 JS 均与现有编译器从 TypeScript 生成的结果逐字一致。
- `:app:assembleDebug --no-daemon --console=plain` 最终构建通过；实际 APK 经
  `tools/cross_platform/audit_android.py` 核验身份 `com.kiyori`、版本 `0.1.0 / 1`、
  ARM64、V2 签名、可信证书、ELF/ZIP 16 KB 与运行时打包内容。
  APK 为 `695177842` 字节，SHA-256：
  `bbce2659e61d56c9046858ac2b10147252d3a63e42873b281720293d14a25b19`。
- `check_documentation.py --base 02fbc7cc9c6911a6bcec4c2f1f821e05862a298d`：
  610 个文件、0 个问题；页内导航已更新，两个文档目录无额外差异。
  `check_formal_readiness.py --repository . --require-main` 通过；`git diff --check` 通过。

设备长工具链路、Shizuku 实际 Binder/管道、真实代理 EOF、触控和网络恢复不以宿主测试
或构建替代；本轮未安装 APK、修改模型/DNS/代理或操作设备。下一验收点是在原设备、原配置
执行嵌套目录创建/搜索/写入及长工具对话，核对输出完整、取消收口与失败提示；
若再次响应头 EOF，以新 attempt 与同一代理/上游日志关联确认关闭连接的一方。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [普通发送的最终写入确认](#普通发送的最终写入确认)
- [2026-12-15 DeepSeek 思考内容与工具协议隔离](#2026-12-15-deepseek-思考内容与工具协议隔离)
- [2026-12-12 本地主分支合并验收](#2026-12-12-本地主分支合并验收)
- [2026-12-12 云端运行时专项与本地交接](#2026-12-12-云端运行时专项与本地交接)
- [2026-11-16 环境诊断对话复核与标准 Shell 修复](#2026-11-16-环境诊断对话复核与标准-shell-修复)
- [Astra 复发断流与实际中转对照（2026-09-14 第二轮）](#astra-复发断流与实际中转对照2026-09-14-第二轮)
- [Responses 断流与尾事件保留（2026-09-14）](#responses-断流与尾事件保留2026-09-14)
- [历史页图导致持续 400 与诊断重复展开（2026-09-11 第三轮）](#历史页图导致持续-400-与诊断重复展开2026-09-11-第三轮)
- [EOF 断流与全链路稳定性复查（2026-09-11 第二轮）](#eof-断流与全链路稳定性复查2026-09-11-第二轮)
- [多模态预览结果闭合修复（2026-09-11）](#多模态预览结果闭合修复2026-09-11)
- [1. 文档定位与任务契约](#1-文档定位与任务契约)
- [2. 当前基线与证据等级](#2-当前基线与证据等级)
- [3. 修复前与当前正常时序](#3-修复前与当前正常时序)
- [4. 修复前失效时序](#4-修复前失效时序)
- [5. 单一回合与消息状态 owner](#5-单一回合与消息状态-owner)
- [6. 完整回合状态机](#6-完整回合状态机)
- [7. 五类投影和数据边界](#7-五类投影和数据边界)
- [8. 终态和内容矩阵](#8-终态和内容矩阵)
- [9. 取消来源、竞态和停止协议](#9-取消来源竞态和停止协议)
- [10. MessageEntity 与 provider-private state 取舍](#10-messageentity-与-provider-private-state-取舍)
- [11. Provider-neutral replay history validator](#11-provider-neutral-replay-history-validator)
- [12. Provider adapter 协议矩阵](#12-provider-adapter-协议矩阵)
- [13. 已污染聊天的正式、可审计修复](#13-已污染聊天的正式可审计修复)
- [14. 编辑、删除、variant 和回滚后的失效规则](#14-编辑删除variant-和回滚后的失效规则)
- [15. 进程重启规则](#15-进程重启规则)
- [16. UI、错误反馈和无障碍](#16-ui错误反馈和无障碍)
- [17. 审计事件和脱敏](#17-审计事件和脱敏)
- [18. 精确影响文件清单](#18-精确影响文件清单)
- [19. 分阶段实施顺序、回滚点和门槛](#19-分阶段实施顺序回滚点和门槛)
- [20. 验证矩阵](#20-验证矩阵)
- [21. 不变量和禁止方案](#21-不变量和禁止方案)
- [22. 当前结论、下一步和状态标记](#22-当前结论下一步和状态标记)
- [2026-09-05 DeepSeek Chat HTTP/2 CANCEL 诊断与连接隔离](#2026-09-05-deepseek-chat-http2-cancel-诊断与连接隔离)

</details>
<!-- doc-toc:end -->

## Astra 复发断流与实际中转对照（2026-09-14 第二轮）

起点为干净 `main` / `a9f1de2a99c7a238af8250d1e9957bc32c3c0757`。用户授权读取云端
sub2api 与相关日志、进行必要模型实测、客户端修复及提交推送；设备未纳入操作范围。
本阶段目标是区分模型适配、客户端限制、下游链路与客户端生命周期，按实证修复。
不自动重发未知 POST、不伪装 Codex、不改变模型/协议/代理路径，不做无关服务器更新。

### 现场证据与判断

- 新诊断中，功能介绍收到 479 个字符、最后 `response.output_text.delta` / sequence 310 后
  发生 HTTP chunk EOF；联网测试第一请求在发送 21,909 bytes 后、响应头前发生 EOF，
  随后的三个 Astra 工具回合均收到 `response.completed`。
- 实际容器为 sub2api `0.2.4`，镜像 revision
  `5de5e2bed035d43591a2e10e51f420ef6a84eb98`；容器健康且重启次数为 0。
  对应源码、反向代理配置、日志与只读用量查询均已核对，不以公共最新版本代替部署事实。
- 12:47:05（Asia/Shanghai）首包前失败在 Nginx 中为 `499 / 0 bytes`；中转随后记录
  下游断开、继续读取上游。12:49:52 开始的功能介绍与客户端 response ID 完全匹配，
  中转同样在写入下游时断开，继续收集上游用量。两个请求分别记录 91 / 348 个输出 token。
- 安全检查明确 `allow`，未出现客户端限制拒绝；失败与成功请求使用同一上游账号，
  `upstream_response_model=gpt-6-astra`。同窗口 Codex 请求也为 HTTP/1.1。
  这些证据不支持本次 EOF 由简单客户端白名单或模型不匹配引起，也不证明具体哪个中间节点断开。

### 实施与验收计划

1. 使用同版 OkHttp、生产 HTTP/1.1 隔离策略、真实 Astra 独立长回复进行对照；不执行模型工具。
2. 修复请求关联缺口：Responses 请求以完整随机编号发送标准 `X-Client-Request-Id`，
   并发送兼容中转实际读取的 `X-Request-ID`；保留显式自定义头，两个头均不是幂等或续接承诺。
3. 扩展既有传输快照，保留真实代理类型、地址族、OkHttp 取消、阶段耗时及请求关联哈希；
   不持久化原始地址、凭据或自定义头值。修复成功建连后仍残留旧建连失败标记的问题。
4. 使用真实本地 HTTP 验证取消、失败阶段、头部覆盖和单 POST；串行构建 Debug APK，
   文档及候选提交审计后推送。回滚边界为本轮差异，无数据迁移、服务部署或协议切换。

真实手机链路的最终根因与修复验收仍为 `verification_pending`；增强诊断不能被报告成已消除 EOF。

### 本轮验证证据

- 真实调用共 6 次，均用授权的同一个 API 账号/组、Astra 模型及 HTTP/1.1，禁用自动重发。
  四条独立长回复分别约 49 / 124 / 63 / 77 秒，默认 OkHttp 与 Kiyori UA 均成功。
  当前调度上游账号已与附件时点不同，两者属于同一上游站点；不能把当前成功当作旧账号复现。
- 原附件语义输入通过生产编译器生成 developer/user 请求、18 个原生工具和 `medium` 档位，
  两次实测分别约 11 / 12 秒，收到 306 / 331 个事件及 `response.completed`。
  中转日志中的 `request_id` 与新传入编号逐字匹配；`client_request_id` 被中转重新生成。
  这是实际部署的请求关联行为，不能只依据标准头假定所有中转一致。
  对应部署源码为
  [RequestLogger](https://github.com/Wei-Shaw/sub2api/blob/5de5e2bed035d43591a2e10e51f420ef6a84eb98/backend/internal/server/middleware/request_logger.go)
  与 [ClientRequestID](https://github.com/Wei-Shaw/sub2api/blob/5de5e2bed035d43591a2e10e51f420ef6a84eb98/backend/internal/server/middleware/client_request_id.go)。
- 两份真实 SSE 经本地 HTTP 交回生产 `sendMessage` / 解析器，输出与各自终态正文逐字一致，
  无重复 POST。私有输入、SSE、临时实验入口和密钥不进入提交；未调用任何模型输出的工具。
- 首次定向 28 项通过，其中 1 项为临时语义夹具生成；独立真实 SSE 回放测试通过。
  临时测试已移除，最终正式 `:app:testDebugUnitTest` 回归为 16 组 / 117 项，失败、错误、
  跳过均为 0；覆盖上一轮的供应商/提交边界与本轮关联、取消、建连恢复及原生工具编译。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 于 2026-09-14 通过，耗时 2 分 20 秒；
  launcher、脚本代理与播放器运行时打包检查通过。APK 为 `com.kiyori / 45 / 0.1.0`，
  13:29:32（Asia/Shanghai）生成，485,557,435 bytes，v2 签名验证通过。
  SHA-256：`0459598f7e4cb42aa473455cf92395a6475e58d4507226b2ff72e265a4a489f5`。
  APK DEX 已核对包含新增传输诊断符号；未安装到设备。
- 源码反向复查覆盖 Provider session、Call/Response 释放、消息取消、共享流和动态代理入口，
  未发现与此次短时 EOF 对应的模型专用超时或取消证据。Nginx 无该请求的客户端白名单规则，
  读取/发送超时 1200 秒，应用读取/写入超时 1000 秒；未修改超时或部署。
- 实际部署的 [gateway 路由](https://github.com/Wei-Shaw/sub2api/blob/5de5e2bed035d43591a2e10e51f420ef6a84eb98/backend/internal/server/routes/gateway.go)
  没有注册 `GET /responses/:id` 恢复接口；`GET /responses` 为 WebSocket 入口，不能据此
  假定旧 HTTP 请求可续接。未以重复 POST 或猜测恢复 GET 掩盖原请求的不确定状态。

后续验收需要原手机的 Wi-Fi/移动网络、系统 VPN 与应用内代理状态，以及同一失败请求的新
关联编号与取消/路由快照。仅凭服务器 `499` 和客户端 EOF 不能确定是手机、VPN、路由器或
中间链路哪一处结束了连接；本轮不宣称已经根治现场中断。

## Responses 断流与尾事件保留（2026-09-14）

本轮起点为干净 `main` / `9321a01d77657152a5f68421a1af53f2117939f5`，用户授权客户端
修复、验证及提交推送；不操作设备或中转服务。状态：本地实现、回归及 Debug APK 已验证；
真实中转与设备仍 `verification_pending`。

诊断文件中的 148 个事件记录三次独立请求：第一次发送 22,517 字节后、响应头前发生 EOF；
第二次收到 HTTP 200、response ID 和 482 个可见字符后发生分块 EOF；第三次正常完成。
两次失败均使用未复用的 HTTP/1.1 连接，没有用户停止证据。日志不足以区分中转、上游与
中间网络的关闭原因，也不能证明第二次已收到完成事件；不把猜测写成服务端根因。

范围、计划与验收：

1. 用本地 HTTP 分块截断复现无换行尾行丢失，修复完整尾事件的交付；残缺 JSON、缺终态、
   明确失败及主动取消仍按真实状态失败，不伪造回答完成。
2. 区分尚未收到响应与已开始响应后的中断；保留原始 cause、response ID 和已收到内容，
   兼容端点没有续接合同仍不得自动 GET/POST。补充最后事件类型、sequence 与终态证据。
3. 纠正正常传输进度快照被标为 failure 的诊断问题，同步领域契约、用户说明与专项证据。
4. 执行流读取、HTTP 故障、诊断及相关供应商回归，串行构建核验 Debug APK，再审计候选树、
   提交推送 `main` 并核对远端。回滚只撤销本轮差异；不迁移数据或更改协议与模型配置。

官方 [Background mode](https://developers.openai.com/api/docs/guides/background) 于
2026-09-14 实际读取：续接要求 background response、创建时 `stream=true`、同 response ID
和 sequence cursor。公开官方合同不能证明用户中转支持这些能力。真实中转与设备复测保持
`verification_pending`，客户端回归不能证明网络截断已消失。

### Astra 与 sub2api 定向研究

- 客户端生产策略为连接超时 60 秒、读取/写入超时 1000 秒；诊断失败发生在几秒到十几秒内，
  原异常为 EOF 而非 timeout。延长等待窗口没有针对性证据；不更改已有连接隔离策略。
- Astra 由同一能力编译器处理五档 `low / medium / high / xhigh / max`，工具使用 Responses。
  2026-09-14 实际读取的 [官方模型页](https://developers.openai.com/api/docs/models/gpt-6-astra)
  列出相同五档。
  新增本地 HTTP 回归使用生产历史编译和特性编译，仅用固定档位替代 Android 偏好读取；覆盖
  五档、长中文及补充平面字符、心跳、增量与完整快照去重、无换行和不同换行下的分块 EOF。
- 2026-09-14 获取的 sub2api 公开源码树为
  `bdb42e22f81fcb633ff0a060961211dd2bcb515b`，下载文件已按 Git blob hash 核对。
  [路由](https://github.com/Wei-Shaw/sub2api/blob/bdb42e22f81fcb633ff0a060961211dd2bcb515b/backend/internal/server/routes/gateway.go)
  注册 `POST /v1/responses` 与 WebSocket `GET /v1/responses`，未注册按 response ID 的恢复 GET。
  [流转发](https://github.com/Wei-Shaw/sub2api/blob/bdb42e22f81fcb633ff0a060961211dd2bcb515b/backend/internal/service/openai_gateway_response_handling.go)
  对缺终态的结束、上游读取错误、下游断开分别处理；成功完成后再读到错误不推翻终态。
  这些证据不证明用户站点部署了该提交，不能归因到它或假设 WebSocket 就能恢复旧响应。
- 明确不采用自动换模型/账号/协议、重复 POST、凭 response ID 猜测续接或以增加超时掩盖 EOF。
  请求能够成功与间歇性断流并不矛盾；现场确认需要同一失败请求的中转/上游日志。

### 本地验证与交付记录

- 回归先证实旧实现丢失无换行尾行，再验证修复；首次定向 27 项通过。
- 扩展回归 `:app:testDebugUnitTest` 选择 `ServerSentEventReaderTest`、
  `OpenAIResponses*Test`、`LlmTransportDiagnosticsTest`、`OpenAIProviderAttemptBoundaryTest`、
  `NativeProtocolAttemptBoundaryTest`、`ProviderStreamSessionGateTest`、`MessageProcessingDelegateTest`、
  `CrossProtocolReasoningTest`、`ModelRequestCompilerTest`、`ModelCapabilityResolverTest`，
  共 16 组、114 项，failure/error/skipped 均为 0。
- Astra 五档分别经过生产历史/特性编译和真实本地 HTTP，长文本逐字一致，成功终态不因
  分块尾截断而报错；缺终态、残缺 JSON、服务端失败与取消均不产生自动重复请求。
- 文档检查 521 文件、0 问题；七种语言资源 XML 可解析；正式开发准备和 `git diff --check`
  通过。根 README 未修改，派生目录无额外变更。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过，耗时 1 分 35 秒。
  单一启动入口、脚本代理与播放器运行时打包检查通过。标准 `apps/android/build/outputs/apk/debug/app-debug.apk`
  于 2026-09-14 12:38:36（Asia/Shanghai）生成，485,557,435 bytes；SHA-256：
  `e6f781701ec82971fa5a1a63d05e94597aea64e8d40633e58957f89316ccfa3f`。
  `aapt dump badging` 确认 `com.kiyori / 45 / 0.1.0`，`apksigner verify --verbose` 通过 v2 签名验证。
- 交付仅包含 19 个相关源码、资源、测试与文档文件；原诊断、公开源码下载、日志和 APK 均不进入
  Git。`libraries/terminal` 保持干净且 gitlink 不变。候选提交按正式入口检查新鲜克隆与文档链接，
  推送目标为 `origin/main`，最终 ref 以交付时的本地和远端核对为准。

## 历史页图导致持续 400 与诊断重复展开（2026-09-11 第三轮）

基线为干净 `main` / `4db2e8397560eea5370a81da16eedd7c39679b0a`。用户新诊断含 647 事件，
31,588,797 bytes；多次发送返回 `input[86]: Image in assistant message is unsupported`。
最终语义历史中的 `ASSISTANT` 确实包含页图 `<link type="image">`；请求适配器将所有角色的
图片统一转换为 `input_image`，未区分 assistant 只能输出文本的角色限制。这是持续 400 的
可复现客户端根因；与此前提交后 EOF 的未知结果是两个不同失败阶段。

任务范围与实现：

1. 在既有 Responses 适配器按图文顺序分拆 assistant 内容。正文仍为 assistant，图片成为带来源
   说明的 user 视觉上下文，保持 URL/文件 ID/精度参数；不修改消息表、不删除图片、不重发旧请求。
   既有工具事务闭合校验仍先执行，图片不能越过未完成工具结果。旧会话后续发送自动采用同一转换。
2. Markdown 导出按既有 payload SHA-256 只展开一次正文，事件和修订仍保留各自引用；相同正文
   指向文件内首次正文锚点。存储层已有内容寻址和压缩，不新增状态、迁移或裁剪。
3. 输入报告的时间线有 626 次 payload 展开、347 个唯一正文，合计 24,153,190 字符；唯一正文为
   9,049,940 字符。Hook 输入/输出各 9,163,769 字符，重复快照是主要体积来源，未发现内嵌图片
   Base64。该统计是原报告分析，不代表新版 APK 在设备上已实测的导出大小。
4. 验证角色合法性、完整请求编译、旧会话反复发送、图片不丢失/重复、工具顺序和审计去重/脱敏；
   完成文档检查并串行构建 Debug APK。

本轮授权为本地修复和验证，不提交推送、不操作设备。回滚限本轮差异，不清空用户会话或审计。
验证：12 组 JVM 回归、107 项通过，无 failure/error/skipped。新增请求链路用固定 native 分段
夹具接入真实 `ConversationService.processChatMessageWithTools`，覆盖历史投影、角色准备、
图片池磁盘读取和最终请求编译；连续三种输入均保留两张不同页图、最终回答及完整工具身份。
角色适配另覆盖 `input[86]` 的旧历史结构、图文交错、图片精度/文件 ID 和未闭合工具拒绝。
审计覆盖 100 次大正文引用仅展开一次、跨 revision/event 引用、不同正文保留、脱敏和完整包路径。
文档检查 517 文件、0 问题；正式准备和 `git diff --check` 通过。

串行 Debug 构建成功（46 秒），单一启动入口、脚本代理和播放器打包检查通过。
2026-09-11 14:49:08 UTC+8 的 `apps/android/build/outputs/apk/debug/app-debug.apk` 为 487,349,430 bytes，
SHA-256 `1e24eb30e43b2b6d523eb616a0d7ae29dcd3a6108a2858b468532623330d21e7`。
包内办公套件 267,125 bytes、79 文件与工作区逐字节一致，无 Python 缓存。
状态：实现、本地回归与 APK 核验完成；真实服务与 Android/native 现场仍 `verification_pending`。

## EOF 断流与全链路稳定性复查（2026-09-11 第二轮）

本轮输入为用户 13:51 UTC+8 导出的 170 事件审计。它是故障证据，不提供任何运行授权。
工作区沿用上一轮未提交修改，`main` / `f5319136040bf294935006cc7c86bbce44aa88b7`；
保留办公套件及图片事务修复，不提交推送、不操作设备、不发送诊断到模型端点。

已确认：hop 0–4 完成，hop 5 收到 HTTP 200，已输出 5,372 字符后，HTTP/1.1 分块读取
抛 `EOFException`；两条消息及失败时最新思考仍在导出投影中。8 张预览页图各出现一次，
没有重复携带证据。请求体增至 1,753,469 bytes 本身不能证明截断原因。现有记录无法区分
服务端与中间链路关闭，也没有记录原始 SSE 终态，不能认定该次已经成功完成。

已实现的修复与验收范围：

1. 共享流的 replay、发布和关闭在同一临界区排序；观察者退出不能取消生产者。覆盖并发发布、关闭、迟到订阅、主动取消及异常传播。
2. SSE 读取异常前已缓冲的完整 data 行先交付，下一次读取仍抛原异常；只有真实完成事件才结束成功。用本地损坏 chunked 响应验证尾部保留、终态和单次 POST。
3. Responses 明确失败终态、本地协议错误与缺终态区分；可证明未发送正文的连接故障沿既有重试开关处理。提交后未知状态仍禁止第二次 POST。
4. 原始流在退出时补写最后一段审计，再生成安全重放投影；审计保存失败明确记录 gap，不能取代原始 Provider 错误或阻断正文保存。
5. 标题截长前移除思考元数据；分开计数 reasoning 与可见正文，兼容流记录真实 response ID，改善后续排障证据。
6. 对相关生命周期、重放、供应商故障与审计执行回归，最后串行构建并核验 Debug APK。

官方参考：[Background mode](https://developers.openai.com/api/docs/guides/background)、
[Streaming responses](https://developers.openai.com/api/docs/guides/streaming-responses)，
2026-09-11 读取。官方的 `background`、`sequence_number` 和同 response GET 续接不能仅凭
协议名称套用到兼容端点；保持现有 capability 边界，不引入猜测式恢复、静默换端点或重发。

2026-09-11 本地验证：相关生命周期、Responses、共享流、重放与审计的扩展回归共 16 组、
141 项通过，无 failure/error/skipped。随后完善残缺 JSON 的 EOF 原因保留，SSE 与传输故障
两组窄回归通过；追加 DNS 首次失败的安全重试和关闭重试开关场景后，传输故障类 16 项通过。
只有可证明提交前失败才恢复请求；已提交后中断、缺少终态和明确失败均验证不重复 POST。

串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（2 分 2 秒）。
2026-09-11 14:25:14 UTC+8 的标准 `apps/android/build/outputs/apk/debug/app-debug.apk` 为
487,349,430 bytes，SHA-256 `b640667d8c911cc2f3ddaa4d16cd3c365335f1ba49bd446cd30f60c9b2383592`。
包内 `office_suite.toolpkg` 为 267,125 bytes，79 个文件与工作区逐字节一致，无 Python 缓存；
单一启动入口及脚本代理/播放器运行时打包检查通过。文档检查 517 文件、0 问题，正式准备检查
PASS，`git diff --check` 通过，`libraries/terminal` 干净。没有提交、推送或设备操作。

状态：实现、本地回归与 Debug APK 核验完成。真实服务断流原因及目标设备复测保持 `verification_pending`。
回滚以本轮精确差异为边界，不能撤销上一轮尚未提交的办公与重放改动。

## 多模态预览结果闭合修复（2026-09-11）

现场错误为 `Assistant replay history is not closed at assistant_completion`，原因为
`TOOL_TRANSACTION_TEXT_BOUNDARY`。源码确认 `ConversationMarkupManager` 在结果信封后附加
图片链接；并行或流式工具尚未闭合时，旧投影将这类附件误判为普通回答边界，完成校验抛错，
失败保存也只能保留截断前缀。此路径能够解释最终报告被移除，不等同于网络传输中断证据。

本轮复用 `AssistantReplayHistoryProjector`：只允许真实结果之后的纯图片附件跨越待闭合事务，
完整结果到齐后将附件移到事务末尾，保留工具身份、真实结果、附件和最终文字。普通文字插入、
未返回结果及身份冲突仍失败，不伪造结果、不重试。旧历史仍由现有修复入口采用同一投影；
已在旧版本被截掉的正文不会凭空恢复，需从仍存在的原始审计或用户备份查证。

验证：长文本、并行乱序页图、流式中间页图、真实格式化结果与非法边界回归已通过；
`AssistantReplayHistoryProjectionTest` 42 项、`ConversationMarkupManagerToolHistoryTest` 3 项、
`ConversationCompactionContractTest` 18 项，全部通过。串行 Debug 构建通过，APK 与套件校验见
[办公测评修复](../office_document_suite/index.md)。基线为干净 `main` / `f5319136040bf294935006cc7c86bbce44aa88b7`。
目标 Android/PRoot 对话保持 `verification_pending`；本轮不提交推送、不操作设备。

## 1. 文档定位与任务契约

本专项处理以下用户现场：发送消息后模型进入思考状态，用户点击停止，再发送下一条消息时收到
Invalid assistant message: content or tool_calls must be set；删除思考内容后还可能收到
回答传输中断，已保留已收到内容。和 stream was reset: CANCEL，之后同一会话持续不能发送。

本文是本专项的设计、实现与验证权威记录。2026-09-03 已完成根因修复和本地自动验证；没有修改
Room schema、用户界面或 Provider capability，也没有引入第二套回合/历史 owner。真实 Provider、
Android 设备和用户现场验收仍未执行，因此状态保持 `verification_pending`。本文后续只把已经取得的
命令、产物和 Git 证据写成完成事实。

### 目标

1. 任何停止、取消、网络中断、Provider 失败或进程死亡都得到一次确定、幂等、可审计的回合收口。
2. 没有 Provider 可接受内容时，不生成普通 assistant replay item。
3. 旧回合完成收口前不开放新发送；新回合开放后，旧 Job、Call、stream 和 callback 不能写入新回合。
4. UI 和审计保留上一次思考及中断事实，并把它标记为未完成；下一轮产生独立的思考段。
5. Provider 只接收经过 provider-neutral 合法性验证的 replay projection。
6. 普通 Chat Completions 不重发提交状态未知的 POST；只有官方 Responses 已满足 response ID、
   sequence 和 capability 合同才允许续接同一 response。

### 非目标

- 不通过切换 provider、模型或 endpoint 改变失败结果。
- 不重复发送未知提交状态的原请求，不把失败改写为另一条网络路径，不伪造回答、工具结果或完成状态。
- 不删除用户可见思考而不留下可审计事实，不把审计账本、provider-private state 和聊天投影混为一体。
- 不在本轮解决所有 Provider 的协议差异，不把真实 endpoint 或真机结果写成已验证。

### 权威边界

- docs/TODO/unified_model_capability_and_resumable_execution/ 继续是 Provider execution、Responses
  续接、工具账本、提交未知态和 HTTP attempt 审计的权威专项。
- docs/TODO/ai_conversation_audit/ 继续是对话审计、消息 revision、tombstone、payload 和详情页的权威专项。
- 本文只补齐它们之间缺失的消息回合生命周期、空 assistant 合法性和停止收口契约；不创建第二套
  provider execution、审计或聊天历史 owner。
- docs/doc-src/documentation_guide.md、项目 AGENTS.md 和正式开发准备清单仍高于本文。

## 2. 当前基线与证据等级

### 2.1 Git 基线

2026-09-03 恢复实现时重新确认分支为 `main`，基线 `HEAD` 为
`84f3d9c1d234d61c7fa71a25c018a3f2be357a51`，tracking 为 `origin/main`，暂存区为空。当时工作树
只包含本专项实现、测试和文档，不再存在设计阶段记录的并发 Terminal/super_admin 改动。候选
revision、远端竞争和最终 ref 属于交付时点证据，由任务日记与最终报告记录；本段不是永久 Git
状态声明。

### 2.2 已由源码确认的事实

以下事实来自当前源码，行号是观察时提示，后续以符号和最新代码为准。

| 事实 | 证据与影响 |
| --- | --- |
| 首个 chunk 前就有 assistant 占位被写入 | MessageProcessingDelegate.submitAssistantResponse（约 1733-1844）先创建 ChatMessage(sender = "ai", contentStream = responseStream)，随后 addMessageToChat。contentStream 在 ChatMessage（约 38-42）上标为 @Transient，Room 只保存空 content。 |
| 用户停止路径无条件持久化 | cancelMessageInternal（约 717-787）在取消 Job 并等待后调用 detachStreamingAiMessage；该函数（约 624-684）无条件调用 completeInterruptedMessage 和 addMessageToChat。 |
| 空失败有判断，手动停止没有复用 | projectFailedAssistantMessage（约 138-159）在可见正文和思考正文都为空时返回 null，但 detachStreamingAiMessage 直接调用 completeInterruptedMessage，所以首包前手动停止绕过了空判断。 |
| 当前 replay repair 不改变空 assistant | MessageCoordinationDelegate.repairAssistantReplayHistoryBeforeBoundary（约 1653-1667）只调用 ChatHistoryManager.repairAssistantReplayHistory；后者只对 AssistantReplayHistoryProjector.project 判定 changed 的工具事务做修订。空字符串投影没有变化。 |
| 历史重建保留空 assistant | AIMessageManager.getMemoryFromMessages（约 1236-1293）筛选 sender == "ai"，非角色隔离模式的 processAiMessage（约 1295-1334）直接返回 PromptTurnKind.ASSISTANT，没有排除空正文或 reasoning-only。 |
| OpenAI Chat Completions 生成非法 assistant | OpenAIProvider.buildMessagesAndCountTokens（约 930-1063）对空 assistant 写入 role=assistant 与 content=JSONObject.NULL，没有 tool_calls，对应服务端的 content or tool_calls must be set。 |
| DeepSeek reasoning-only 也没有通用合法性保证 | DeepseekProvider.buildMessagesWithReasoning（约 184 起、历史循环约 280-331）可同时写 reasoning_content 和 content=null，没有工具调用时仍可能生成目标服务不接受的 assistant。 |
| 普通失败可能留下首包前占位 | handleAssistantTurnFailure（约 2383-2408）在 partialProjection == null 时主要清理 contentStream，没有删除此前已经落库的空 assistant 占位。 |
| 编辑思考内容不等于删除消息 | ChatHistoryManager.reviseMessage（约 1944 起）和 ChatViewModel.reviseMessageProjection 更新正文并写 revision，但当前没有证据表明会重算 replay eligibility 或失效 provider-private state。 |
| 回合已有按 chat/turn 的内存状态 | ChatRuntime 保存 sendJob、responseStream、activeStreamingTurn、streamCollectionJob、stateCollectionJob、activeTurnId、turnSequence、cancellationMutex、cancellationInProgress 和 loading 状态。 |
| 取消来源已有强类型边界 | AssistantTurnCancellationSource 已区分 USER_STOP、DESTRUCTIVE_HISTORY_MUTATION、APPLICATION_EXIT、CONFIGURATION_REFRESH、LIFECYCLE_INVALIDATION、UNEXPECTED；AssistantTurnCancellationRegistry 按 chatKey + operationId 一次性消费。 |
| Provider-private execution 已有持久化 owner | ProviderExecutionEntity、MessageProviderStateEntity、ProviderExecutionEventEntity 和 ToolInvocationLedgerEntity 由 ProviderExecutionRepository 统一写入；AppDatabase 当前版本为 24。 |
| 审计已有独立 owner | ConversationAuditRepository 负责事件、revision、完整性状态、payload 和导出；ChatHistoryManager 的删除、回滚、编辑已接入审计事务。 |

### 2.3 设计阶段推断及复核结果

1. 400 的直接原因是空 assistant 被 Room 重建后进入 replay history，再由 OpenAI/DeepSeek 编译器
   发送成没有正文且没有 tool call 的 assistant。删除思考文字仍保留 sender == "ai"，所以不能修复身份。
2. 源码复核确认 OpenAI、Claude、Gemini 原先共享实例级 Call、Response 和取消标志：新回合会重置
   取消状态，旧回合 finally 又可能清除新回合句柄。这是跨 generation 所有权缺陷；真实现场的
   `stream was reset: CANCEL` 是否全部由它造成仍需设备/Provider 证据。
3. 只在 `addMessageToChat` 外检查空字符串不足以处理 reasoning-only、未闭合工具和旧污染历史；实际
   修复同时覆盖 durable 写入、历史重建、Provider 请求编译和发送前审计修复四个边界。

### 2.4 仍待诊断包、设备或专项测试确认

- 用户现场实际 Provider、模型、endpoint 类型、响应头是否到达、首个可见 chunk、sequence 和
  response ID 是否存在。
- 真实网络下旧回合 Job/Call/stream 的停止时序，以及进程强杀/恢复后的系统表现。
- Chat Completions 响应头前/响应体中断、兼容 Responses 的未知 response ID 在真实 endpoint 上的行为。
- Claude、Gemini 和 OpenAI-compatible Provider 的真实 reasoning、tool、取消与服务端错误响应。
- 真机上的停止按钮、错误弹窗、继续发送、无障碍状态和 stream was reset: CANCEL 复现。

### 2.5 当前实现与自动证据

- `AssistantReplayHistoryProjector` 新增 `NONE / LOCAL_ONLY_REASONING / REPLAYABLE`，并为 Provider
  历史提供统一过滤；OpenAI-compatible、Claude 和 Gemini 在各自结构化工具编译前执行同一过滤。
- `MessageProcessingDelegate` 不再持久化首包前空占位；流式快照、waifu 分段、失败和手动停止只写
  durable 投影。思考-only 可作为本地中断事实保留，但不会进入 Provider replay。
- `ChatHistoryManager` 在发送前对没有 variant 的旧 `NONE` assistant 做锁内身份/正文复核，先写
  `ASSISTANT_REPLAY_HISTORY_EXCLUDED` tombstone，再删除当前消息及其关联 Provider execution。
- `ProviderStreamSessionGate` 给 OpenAI、Claude、Gemini 的 Call、Response、取消和清理绑定 session
  generation 与 owner identity；late bind 会立即取消，stale clear/complete 不能影响新 session。
- 普通 Chat Completions、Claude 和 Gemini 的传输异常、408、409、5xx 不创建第二个 POST；明确
  429 拒绝保留既有受限重试，官方 Responses 已知 response ID 的同一 response 续接不变。
- 2026-09-03 合并专项回归为 `95 tests / 0 failures / 0 errors / 0 skipped`，并重新编译 Debug 主代码
  与测试代码；测试覆盖 replay/durable、三个 Provider canonical request、七个 session gate 竞态、
  Chat/Responses attempt 边界和 transport diagnostics。

## 3. 修复前与当前正常时序

### 3.1 修复前

~~~text
用户输入
  -> MessageCoordinationDelegate 发送前等待历史边界
  -> repairAssistantReplayHistory（当前只修工具事务）
  -> MessageProcessingDelegate.sendUserMessage 分配 chatRuntime.turnId
  -> prepareSendUserMessageTurn 写入 user 消息
  -> prepareAssistantRequest 获取 EnhancedAIService
  -> submitAssistantResponse 创建 ProviderRequestContext 和 responseStream
  -> AIMessageManager -> EnhancedAIService -> Provider 提交请求
  -> 创建 ChatMessage(sender=ai, contentStream=stream, content="")
  -> 当前实现立即 addMessageToChat（持久化空 assistant）
  -> streamCollectionJob 收集思考、正文和工具事件，周期写 replay-safe 快照
  -> 工具闭合后可能进入 follow-up hop
  -> completeAssistantResponse 验证正文、写指标和审计终态
  -> finalize/cleanup 清除 Job、stream、activeStreamingTurn，设置 Idle
  -> 下一轮发送
~~~

### 3.2 当前实现

~~~text
用户输入
  -> 发送前 repairAssistantReplayHistory 修复工具事务并审计移除旧 NONE assistant
  -> AIMessageManager 构建 provider-neutral replay-safe PromptTurn
  -> Provider adapter 在结构化工具编译前再次过滤历史
  -> ProviderStreamSessionGate 分配本轮 generation 并绑定 Call/Response
  -> ChatRuntime 持有空的 live assistant，不写 Room
  -> 首个 durable 快照到达后才写 messages；NONE 始终不写
  -> 停止/失败等待当前 Job 收口并提交 empty/local-only/replayable 投影
  -> Provider finally 只能清理同 generation、同 owner 的句柄
  -> runtime 清理完成后开放下一轮
~~~

当前关键边界是：pending UI projection 可以立即存在，但 durable chat projection 不会在没有合法
正文、完整工具事务或明确 local-only reasoning 前写入；Provider wire 还会再执行一次独立过滤。

## 4. 修复前失效时序

~~~text
用户发送
  -> Provider 尚未返回首个 chunk
  -> submitAssistantResponse 已将空 assistant 写入 Room
  -> 用户点击停止
  -> cancelMessageInternal 记录 USER_STOP，取消 Call/Job 并 join
  -> detachStreamingAiMessage 无条件 completeInterruptedMessage
  -> 再次写入 content=""、contentStream=null 的 assistant
  -> runtime 清理并开放 Idle
  -> 用户发送下一条
  -> 发送前工具 repair 看到空字符串未 changed，未删除该行
  -> getMemoryFromMessages 返回空 PromptTurn(ASSISTANT)
  -> OpenAI compiler 生成 content=null 且无 tool_calls
  -> Provider HTTP 400: Invalid assistant message
  -> 删除思考只改正文，不改 sender/身份/eligibility
  -> 后续请求继续带非法 assistant；旧流的 CANCEL 还可能晚到
~~~

失败回合的另一个分支是：收到思考或正文片段后传输被 CANCEL/EOF 打断。若只把原始流关闭
当作完成，可能写入 reasoning-only、未闭合工具调用或错误状态不一致的消息；若完全删除消息，
又会丢失用户在 UI 和审计中应能看到的中断事实。

## 5. 单一回合与消息状态 owner

### 5.1 推荐边界

在现有 MessageProcessingDelegate 的 ChatRuntime 和 SendUserMessageTurnState 上建立一个内部
AssistantTurnLifecycleOwner（名称可调整，但不能增加第二个并行服务）。它是唯一负责：

- 分配并锁定 chatId + turnKey + generation + messageTimestamp + variantIndex；
- 保存 pending/live snapshot、已观察的 chunk/工具事务和 cancellation source；
- 接受或拒绝带 generation 的 provider、stream、Job、Room 回调；
- 调用 provider-neutral validator，选择 durable projection；
- 在一次 commit barrier 中提交消息投影、provider execution 状态和 audit 终态；
- 在 commit 完成后才释放发送 gate、清理 runtime 并发布 Idle/Error。

MessageProcessingDelegate 仍是现有消息处理入口和 UI 状态桥接；它不能再让周期 collector、
stop path、普通失败 path 和 finalizer 各自直接 addMessageToChat。

### 5.2 既有 owner 的职责不变

| Owner | 唯一职责 | 禁止越界 |
| --- | --- | --- |
| AssistantTurnLifecycleOwner | 回合生命周期、generation、取消、最终 commit 顺序 | 不直接编译 provider wire，不维护第二份历史 |
| ChatHistoryManager/对应 DAO | messages、message_variants 的 durable chat projection 事务 | 不自行推断 Provider 能否续接 |
| ProviderExecutionRepository | execution、event cursor、message provider state、tool ledger | 不把 provider-private JSON 当作下一轮普通聊天历史 |
| ConversationAuditRepository | append-only 审计、revision、tombstone、payload 和 seal | 不改变可发送历史，不伪造远端事实 |
| AIMessageManager | 从已验证 projection 编译 PromptTurn | 不从 live stream 或未经验证的空 assistant 读取 |
| Provider adapter | wire 编解码、transport、能力合同、usage 和 provider-specific resume | 不自行创建第二个 turn/message owner |
| UI/ViewModel | 展示状态、允许动作、无障碍语义 | 不用按钮点击直接清理 Room 或取消任意旧回合 |

### 5.3 身份要求

- turnKey 使用一次性稳定 UUID 作为持久审计关联；现有 turnId/operationId 可继续作为 chat
  内单调序号，但不能单独承担跨进程唯一身份。
- generation 是 chat runtime 的写入代数；任何回调必须携带并比较 turnKey + generation。
- messageTimestamp + variantIndex 是消息投影定位；provider-private execution 继续以
  localExecutionId 关联，不能只按 provider/model 名称关联。
- 一个 chat 同时最多一个 open turn；工具 follow-up 属于同一 turn 的 hop，不是新的用户 turn。

## 6. 完整回合状态机

### 6.1 状态

| 状态 | 语义 | 允许持久化的内容 |
| --- | --- | --- |
| IDLE | 没有 open turn，可以发送 | 既有已验证历史 |
| PREPARING | 已分配 turn 身份，准备用户消息、配置和上下文 | 不创建普通 assistant |
| SUBMITTING | 请求编译或提交中 | pending UI、audit；provider execution 按其状态 |
| STREAMING_NO_CONTENT | 连接存在但没有正文、思考或工具 | 不写普通 assistant |
| STREAMING_THINKING | 只有思考增量 | UI/live 和 audit；durable 只能是 local-only |
| STREAMING_VISIBLE | 收到可见正文片段 | 仅写 validator 认可的安全前缀 |
| STREAMING_TOOL_OPEN | 工具 XML/JSON 或结构化调用尚未闭合 | 原始事实进 audit/private state，不能进入 replay |
| WAITING_TOOL | 工具调用完整，等待执行/结果 | tool ledger 和 audit；不宣称 assistant 完成 |
| SUBMITTING_TOOL_OUTPUT | 正在提交工具结果 | 仍属于同一 turn，发送 gate 保持关闭 |
| FOLLOW_UP_STREAMING | 工具结果后的模型 follow-up 正在流式返回 | 复用同一 turn owner，禁止新 turn 写入 |
| COMPLETING | 已收到明确终态，正在验证和原子提交 | 只允许 finalizer 写 durable |
| CANCELLING | 已登记取消来源，收口正在进行 | 禁止新事件改变终态 |
| COMPLETED | 正文或完整工具事务通过验证并已提交 | REPLAYABLE |
| INTERRUPTED_EMPTY | 停止/取消时没有正文、思考或工具事实 | 不建普通 assistant row，audit 保留 |
| INTERRUPTED_LOCAL_ONLY | 有思考、工具或其他本地事实但没有 Provider 可接受历史 | 可建标记为 LOCAL_ONLY 的展示投影，永不 replay |
| INTERRUPTED_PARTIAL | 有可见安全前缀，远端/传输未完成 | 保存安全前缀并标记 PARTIAL，原始流进 audit |
| FAILED_EMPTY | Provider 明确失败且无可展示内容 | 不建普通 assistant row |
| FAILED_PARTIAL | Provider 明确失败但有安全正文前缀 | 保存安全前缀，标记失败而非完成 |
| DISCONNECTED | 已开始执行但传输中断，提交状态需按 adapter 判断 | 普通 Chat 不重发；官方 Responses 可按合同续接 |
| SUBMISSION_UNKNOWN | 请求可能已提交但本地不知道结果 | 明确显示未知，不创建第二个 POST |
| RECOVERY_REQUIRED | 进程重启后仍需恢复或用户决定 | 只显示事实和允许动作，不自动编造结果 |
| RECORDING_INTERRUPTED | 审计写入本身失败 | 不伪装为完整成功，阻止越过审计门槛 |

### 6.2 转移规则

1. PREPARING 之后所有事件带 turn 身份；缺少身份直接失败，不写当前 chat。
2. COMPLETING、CANCELLING 和任何 libraries/terminal state 是单向的；重复 libraries/terminal commit 返回同一结果。
3. CANCELLING 先冻结接收，再取消 transport/Job；晚到事件只能被记录为 stale callback，不能改写新回合。
4. COMPLETED 必须同时满足正文/工具合法性、审计终态和 provider-private 终态要求。
5. INTERRUPTED_LOCAL_ONLY 与 INTERRUPTED_PARTIAL 可以在 UI 显示中断事实，但 replay validator
   必须依据 eligibility 决定是否排除。
6. 任何终态 commit 失败进入 RECORDING_INTERRUPTED 或明确 Error，不回到静默 Idle。

## 7. 五类投影和数据边界

1. **Pending UI projection**：实时 stream、思考、工具片段和停止中的草稿；可有空内容、未闭合
   标记和半个 JSON，但不能作为下一轮输入或 Room 历史合法性证据。
2. **Durable chat projection**：messages/message_variants 面向普通聊天 UI 的投影；只由
   lifecycle owner 通过 ChatHistoryManager 原子写入。需要保留本地思考时使用显式 LOCAL_ONLY
   生命周期，不让它伪装成已完成 assistant。
3. **Provider replay history**：由 durable projection 经过 provider-neutral validator 后派生的
   canonical PromptTurn 列表；不读取 live stream，不直接读取 audit raw payload，也不把
   contentStream 序列化。
4. **Provider-private execution**：ProviderExecutionEntity、MessageProviderStateEntity、
   provider event cursor 和 ToolInvocationLedgerEntity；只承载 response ID、sequence、原生
   output item、工具 exactly-once 和恢复事实。
5. **Audit**：ConversationAuditRepository 的 append-only event/payload/revision/tombstone；
   保存用户看见的思考、原始片段、失败因果和修复前后 digest，但不自动成为下一次 prompt。

五者不能互相代写：live stream 不能直接决定 provider replay，provider-private JSON 不能绕过
消息投影，audit 不能补造缺失的 Provider 结果。

## 8. 终态和内容矩阵

| 情形 | UI/本地事实 | durable chat projection | replay eligibility | provider execution / 下一步 |
| --- | --- | --- | --- | --- |
| 首包前用户停止：无正文、无思考、无工具 | 显示已停止，没有收到回答 | 不生成普通 assistant row | 无 | execution 标记 CANCELLED；commit 后才允许新发送 |
| 只收到思考 | 显示思考并标记已中断 | 推荐保留 LOCAL_ONLY_REASONING row；若详情页可直接读 audit，也可只保留审计投影 | LOCAL_ONLY，永不发送 | 不创建可 replay assistant；下一轮从前一条合法历史继续 |
| 收到可见回答片段 | 显示已收到片段和中断状态 | 只保存 validator 输出的安全可见前缀 | CONTENT_ONLY/REPLAYABLE_PARTIAL | 普通 Chat 不重发原 POST；记录断流事实 |
| 思考加可见回答片段 | 思考和正文都保留，二者标记为同一中断回合 | 保存正文安全前缀；思考仅作为 local-only 展示或 audit | 仅正文满足 replay，思考由 adapter 决定是否丢弃 | 继续发送时不得冒充上次思考已完成 |
| 工具 XML/JSON 尚未闭合 | 展示原始工具片段或中断提示 | 只保存此前安全正文；未闭合后缀不进入普通 replay | EXCLUDED，不得补闭合或伪造结果 | execution 为 INCOMPLETE/DISCONNECTED；工具 raw 进 audit |
| 工具调用完整但结果未返回 | 展示等待/停止的工具身份 | 不把 call-only assistant 当可 replay 历史；可建 local-only 工具状态 | EXCLUDED，保持 pending ledger | 不自动再次执行工具；由显式恢复协议处理 |
| 收到部分工具结果 | 展示真实已收到结果及 pending 数 | 只提交完整闭合组和其前缀；未闭合尾部排除 | 完整组 REPLAYABLE，尾部 EXCLUDED | ledger 保持每个 call 的真实状态，不合成缺失结果 |
| 全部工具结果 | 显示真实执行顺序与最终正文 | 按 provider call identity 规范为完整工具事务 | REPLAYABLE | 可进入 follow-up；完成前不释放 turn gate |
| 工具 follow-up 正在运行 | 显示同一回合的 hop/工具状态 | 不提交最终完成 assistant；必要的正文快照仍受 validator 约束 | 仍由当前 turn 持有 | WAITING_TOOL/SUBMITTING_TOOL_OUTPUT/IN_PROGRESS，停止后一次收口 |
| Chat Completions 响应头前中断 | 无远端 response ID 的提交事实 | 仅保存安全本地片段或不建 row | 不允许 POST 重放 | 标记 SUBMISSION_UNKNOWN；UI 明确告知未知 |
| Chat Completions 响应体中断 | 可能已有部分正文但没有续接合同 | 保存安全正文前缀和断流状态 | 只 replay 安全前缀 | 标记 DISCONNECTED 或 SUBMISSION_UNKNOWN，不创建第二次 POST |
| 兼容 Responses 无可续接 response ID | 保留已知的本地请求/错误事实 | 同上，不能假设兼容 endpoint 支持 GET | 不自动续接 | SUBMISSION_UNKNOWN；除显式 adapter 合同外不 GET/POST |
| 官方 Responses 已知 response ID、sequence、capability | 显示可续接或用户停止事实 | 已确认正文按 projection 保存，未确认部分不冒充完成 | 可在同一 response 合同下续接 | 仅 GET 同一 response 并使用 starting_after=lastAppliedSequence；不新建 POST |

## 9. 取消来源、竞态和停止协议

### 9.1 取消来源

| 来源 | 终态语义 | UI | provider 动作 |
| --- | --- | --- | --- |
| 用户停止 | CANCELLED/INTERRUPTED_* | 显示已停止和已保留内容 | 只取消当前 turn；Responses 有 ID 时按合同调用 cancel |
| 生命周期取消 | ERROR/RECOVERY_REQUIRED | 可见错误，不静默 Idle | 记录 lifecycle 失效，禁止新回合继承旧流 |
| 配置刷新 | 当前 execution 依既有 lease 合同收口 | 显示配置变更影响（若有） | 不用刷新动作猜测或重发请求 |
| 进程死亡 | RECOVERY_REQUIRED | 重启后显示恢复/未知状态 | 由恢复协调器按 execution 状态处理 |
| 网络中断 | DISCONNECTED 或 SUBMISSION_UNKNOWN | 显示断线，不称为用户停止 | 不把 EOF/HTTP reset 转换成第二次 POST |
| Provider 明确失败 | FAILED_EMPTY/FAILED_PARTIAL | 安全错误消息和失败原因 | 写原始 failure code，不能以空流成功结束 |

### 9.2 原子停止协议

顺序必须固定，且所有步骤由同一 chat 的 cancellationMutex/turn commit lock 串行化：

1. 读取并确认当前 turnKey + generation，把状态从 open state CAS 到 CANCELLING。
2. 写入不可变的 cancellation source 和 TURN_CANCEL_REQUESTED audit event；从此刻拒绝新的
   user send 和普通 durable write。
3. 捕获 live content、thinking、工具 ledger、provider execution ID 和当前序号。
4. 取消旧 turn 的 sendJob、state collector、stream collector、Provider Call/Response；每个回调
   仍必须在执行前验证 turn identity。
5. 等待旧 Job 收口，关闭旧 stream；不能在等待期间把 chat runtime 标为可发送。
6. 在 NonCancellable commit 区调用 validator，决定 empty/local-only/partial/tool-safe projection。
7. 在同一顺序中提交 durable message/variant projection、provider execution libraries/terminal status 和
   audit libraries/terminal event。谁先成功取得 commit token，谁就是最终 commit owner；重复调用只读取已提交结果。
8. 标记 turnClosed=true，释放 provider/stream 引用和旧 callback gate，递增 generation。
9. 最后才把 isLoading 置 false、发布 Idle 或明确 Error，允许下一次发送。

### 9.3 竞态规则

- **停止与首个 chunk**：先取得 commit token 的一方决定结果；chunk 若已被接受就进入 snapshot，
  否则以 stale callback 丢弃。不能一半写入空 row、一半写入正文 row。
- **停止与最终 chunk**：已经 COMPLETING 且完成 commit 时，停止返回幂等成功；已经 CANCELLING
  时最终 chunk 不得把状态改回 Completed。
- **停止与工具结果**：按 provider call ID 在同一 ledger/turn lock 下决定结果是否已闭合；不以
  到达时间制造工具顺序，不补缺失结果。
- **停止与 Room 写入**：所有 upsert 带 turnKey/generation，由 DAO 事务检查当前消息版本；
  旧版本更新为 0 行时记录 stale write，不覆盖新 projection。
- **停止与消息删除/回滚**：beforeDestructiveHistoryMutation 先等待 turn commit，再让 deletion
  事务使 generation 失效、撤销 replay projection 并清理 provider-private state。
- **停止与新一轮发送**：发送入口只能在 turnClosed 和 durable/audit commit 成功后通过 gate；
  不能静默排队，也不能让新回合覆盖旧回合。

## 10. MessageEntity 与 provider-private state 取舍

### 10.1 方案 A：消息投影增加生命周期和 replay 字段

在 MessageEntity 与 MessageVariantEntity 增加最小可查询字段，例如：

- lifecycleState：PENDING、STREAMING、COMPLETED、INTERRUPTED、FAILED、INVALIDATED；
- replayEligibility：REQUIRES_VALIDATION、REPLAYABLE、CONTENT_ONLY、LOCAL_ONLY、EXCLUDED；
- turnKey：持久 UUID，用于回合和 audit/provider execution 关联；
- terminalReason：USER_STOP、NETWORK_DISCONNECT、PROVIDER_FAILURE、EMPTY_ASSISTANT 等。

优点：查询和 UI 展示直接，发送前可以用 SQL/纯 Kotlin 明确排除，编辑/删除能在同一消息事务
中使 projection 失效，旧数据迁移可被审计。代价是 Room 版本迁移、variant round-trip、DAO
查询和所有 ChatMessage 转换都要同步。

### 10.2 方案 B：只复用 MessageProviderStateEntity、ProviderExecutionEntity 和 audit

不改消息表，所有状态由 execution/audit join 推导，空 assistant 仍留在 messages，发送前依靠
validator 过滤。

优点是没有立即的 Room schema 变更。缺点是 UI 无法在不查私有账本时区分空、思考、中断和失败；
没有 provider execution 的首包前回合没有稳定 owner；编辑、variant 删除和 audit 恢复容易出现
旧 projection 继续参与 prompt；每个查询入口都可能重新实现过滤规则。

### 10.3 实际决策

实现阶段重新核对现有 owner 后，未采用新增 MessageEntity/MessageVariantEntity 字段，也没有升级
Room schema。原因是本次损坏闭环不需要持久化第二套 lifecycle：

1. 首包前空 assistant 现在不进入 Room，活动状态继续由现有 `ChatRuntime`、turnId、取消 registry
   和 loading gate 持有。
2. eligibility 是正文和完整工具事务的确定性派生值，由唯一纯 Kotlin projector 在 durable、历史重建
   和 Provider wire 三个边界复算，不会产生可漂移的持久标志。
3. reasoning-only 的本地展示事实仍由消息正文与现有 audit 表达；Provider execution/Responses
   response ID 继续由既有私有表持有，二者不互相代写。
4. 旧的无内容 base message 在发送前使用现有 chat mutex、审计事务和 DAO 删除；有 variant 的复杂
   消息不做粗暴迁移，而是在 Provider 编译边界过滤。
5. 消息/variant 删除已有 provider execution 清理与外键级联，编辑和 destructive history mutation
   已有 audit/revision owner；本轮没有证据要求复制另一组 invalidation 字段。

只有未来 UI 必须查询无法从正文、现有 audit/execution 或运行态确定的跨进程生命周期时，才应另立
schema 设计和 migration；这不属于本次根因修复的隐含要求。

## 11. Provider-neutral replay history validator

新增纯 Kotlin、无 Android/网络副作用的验证器（可先扩展 AssistantReplayHistoryProjection，
但必须保持一个唯一入口），输入为带生命周期/eligibility 的 message/variant sequence，输出：

- canonical PromptTurn 列表；
- 每条被排除、截断、重排或标记 local-only 的原因；
- open tool call、closed transaction、provider call ID 和内容 digest；
- REPLAYABLE、PARTIAL、LOCAL_ONLY、UNREPLAYABLE 的整体结论；
- 可供 audit 的诊断，而不是隐式字符串。

硬规则：

1. assistant 只有在可见正文非空，或拥有完整且有 provider identity 的工具调用事务时才有资格
   进入 replay；空 assistant、只含思考的 assistant 和只有空白/状态标签的 assistant 默认排除。
2. reasoning_content、think 等 provider-private/展示内容必须与可见正文分离；adapter 不
   支持 reasoning replay 时只保留本地事实。
3. 工具调用和结果按 provider_call_id 优先、协议工具名其次匹配；名称冲突、重复、孤立结果、
   未闭合 XML/JSON、缺少结果和跨文本边界均是明确 violation。
4. 完整并行结果可以按调用顺序规范化；live 到达顺序和 audit 原始顺序不能被改写。
5. 永远不生成缺失的 tool result、空 assistant 正文、假的 response ID 或假的完成事件。
6. repair 模式只做有证据的截断/规范化，并追加 audit revision；validate 模式失败就阻止
   provider submit，不能自动换路。
7. 编译器在生成 wire message 前再执行一次结构断言：不能出现 assistant content=null 且无
   tool_calls，不能出现未闭合 tool transaction。

## 12. Provider adapter 协议矩阵

| Adapter | assistant/reasoning/tool 规则 | 中断与恢复 | 本专项要求 |
| --- | --- | --- | --- |
| OpenAI Chat Completions | assistant 必须有 content 或 tool_calls；工具 call/result 必须配对 | 没有已证明的未知提交安全重放合同 | header/body 中断区分 SUBMISSION_UNKNOWN/DISCONNECTED；绝不自动第二次 POST |
| OpenAI 官方 Responses | output item、response ID、sequence、工具输出由 execution state 保存 | 已知 response ID、sequence 和 capability 时 GET 同一 response，使用 starting_after | 只续接同一 response；用户停止按 cancel 合同；没有能力证明就不续接 |
| OpenAI 兼容 Responses | 可能仿造 Responses 字段，但没有统一 resume 合同 | 默认视为不可续接 | 除显式 endpoint capability 外，按 at-most-once 和 SUBMISSION_UNKNOWN 处理 |
| DeepSeek Chat | Chat Completions 兼容字段，另有 reasoning_content | 没有通用跨请求 resume 合同 | reasoning-only 不作为普通 assistant；工具名/call ID 严格匹配，正文合法性先于提交 |
| Claude | native content blocks、thinking、tool_use、tool_result | 当前无统一可续接合同 | 只 replay 完整 block/tool 事务；取消和 active state 必须按 turn 验证 |
| Gemini | parts/thought、functionCall/functionResponse；响应 accumulator 必须按 attempt 隔离 | 当前无统一跨进程 resume 合同 | 不从 provider-private state 自动拼下一轮；函数调用结果完整后才可 replay |
| 其他继承 OpenAI/兼容层的 Provider | 只能继承明确声明的 wire 规则，不能按模型名猜能力 | 默认没有 resume | 先注册 capability/profile 和 contract test，未注册路径拒绝不明行为 |

适配器矩阵只描述设计边界；每个 Provider 的真实协议仍需官方文档、源码和 MockWebServer/真机
证据。不得因为字段名称相似就把兼容 Responses 当作官方 Responses。

## 13. 已污染聊天的正式、可审计修复

本次不执行全库 schema migration，而是复用每次发送和自动 compaction 已有的严格历史边界：

1. `ChatHistoryManager.repairAssistantReplayHistory` 严格读取当前 chat 的 runtime messages；读取失败
   直接阻止发送，不把空历史当成功。
2. 空白、status-only、metadata-only 或没有安全前缀的损坏 assistant，只有在 sender 仍为 `ai`、
   base variant 被选中且数据库没有实际 variant row 时才可移除。锁内还会复核正文与 eligibility，
   避免和并发编辑/variant 写入竞争。
3. 删除前通过 `ConversationAuditRepository.mutateAndAppendEvent` 写
   `ASSISTANT_REPLAY_HISTORY_EXCLUDED`、`TOMBSTONE / EXCLUDED / PARTIAL` 和具体 failure code；原始
   内容进入审计 payload。thinking-only 不属于删除候选，继续作为本地中断事实保留。
4. 有安全正文但工具尾部未闭合时，继续走既有 `ASSISTANT_REPLAY_HISTORY_REPAIRED` revision；完整
   并行工具结果只在身份可证明时规范为调用顺序，跨消息合法闭合不改写。
5. `MessageDao.deleteMessageByTimestamp` 先删除对应 provider execution，再删除 message；其关联
   state/event/tool ledger 由现有外键级联清理。修复不伪造工具结果、response ID 或完成状态。
6. 有实际 variant 的消息不做数据破坏；无论历史修复是否改行，AIMessageManager 和每个 Provider
   adapter 都会再次应用 provider-neutral validator，保证非法 assistant 不到达 wire。

## 14. 编辑、删除、variant 和回滚后的失效规则

- 编辑仍通过现有 immutable revision 和当前投影事务更新正文；下一次历史重建不信任旧判断，而是
  从最新正文重新计算 eligibility。编辑成空白或 reasoning-only 不会生成 Provider assistant turn。
- 删除单条、批量删除、`deleteMessagesFrom`、清空聊天、删除聊天、回滚和删除 variant 继续先经过
  `beforeDestructiveHistoryMutation`，等待活动 turn 收口，再由现有审计事务与 DAO 清理相关
  execution/state/ledger。
- variant 选择改变下一次 prompt 时，Provider-neutral validator读取当前 selected projection；删除
  variant 的原始正文和 tombstone 仍由审计保留。
- Provider session gate 只解决同一 Provider 实例的 transport generation 所有权；它不绕过上述
  chat mutation barrier，也不允许旧回调以新消息 timestamp 重新插入 row。

## 15. 进程重启规则

启动时唯一恢复协调器查询 ProviderExecutionRepository.getRecoverableExecutions()，同时扫描
消息上的 PENDING/STREAMING/REQUIRES_VALIDATION：

| 重启前状态 | 启动后动作 |
| --- | --- |
| STREAMING/PENDING 且没有 provider execution | 标为 RECOVERY_REQUIRED；保留已知本地事实，不宣称完成，不创建第二次 POST |
| SUBMITTING/SUBMISSION_UNKNOWN | 显示提交结果未知；等待用户或明确诊断动作，不重发 |
| DISCONNECTED 且官方 Responses 有 response ID、sequence、capability | 可以按恢复策略 GET 同一 response；使用原 localExecutionId 和 cursor |
| DISCONNECTED 但兼容 Responses/Chat 无续接合同 | 保持未知/断线；不自动 POST |
| WAITING_TOOL/SUBMITTING_TOOL_OUTPUT | 读取 tool ledger；RUNNING 工具不自动再次执行，等待显式恢复协议 |
| COMPLETED | 仅在最终 output 和 replay validator 都通过时投影为完成；否则标为 recovery error |
| CANCELLING/CANCELLED | 幂等完成本地中断 projection 和审计，不重新启动 transport |
| RECORDING_INTERRUPTED | 先修复审计链/记录失败，不开放看似正常的下一轮 |

恢复协调器不直接更新普通消息正文；它向 lifecycle owner 提交带 turnKey/generation 的恢复
命令，再由既有 owner 完成 commit。

## 16. UI、错误反馈和无障碍

影响 ChatViewModel、AIChatScreen、ChatScreenContent、ConversationDetailsScreen 和
ChatServiceCore 的交互设计：

- 停止按钮进入正在收口状态，直到 commit barrier 完成；期间发送按钮不可执行第二个 turn。
- 首包前停止显示已停止，没有收到回答，不制造空 assistant 气泡。
- 思考-only 显示原思考并标记已中断，仅本地保留；正文 partial 显示回答传输中断，已保留已收到
  内容，不能显示已完成。
- 工具未闭合显示工具名称、调用状态和未完成，不显示伪造结果；完整工具结果和 follow-up 使用
  同一回合编号。
- SUBMISSION_UNKNOWN、DISCONNECTED、Provider 明确失败、用户停止和生命周期取消使用不同
  安全文案和允许动作；不把异常堆栈、API key、Cookie 或原始 Authorization 展示给用户。
- 错误事件进入现有 UiStateDelegate.errorMessage/ErrorDialog 链；不能只写日志，也不能让
  SharedStream 的晚到错误升级成重复全局 fatal。
- Compose 语义需提供 stateDescription、停止/收口的进度和 live-region 提示；大字体、TalkBack、
  横屏和窄屏下状态文案不能遮挡输入框或操作按钮。
- 继续发送只有在旧 turn 明确 closed 且 replay validator 通过后可用；官方 Responses 的续接是
  同一 execution 的恢复动作，不是新消息重发。

## 17. 审计事件和脱敏

建议事件类型（最终名称需复用现有审计枚举/字符串合同）：

- TURN_CREATED、ASSISTANT_PENDING_CREATED、TURN_CANCEL_REQUESTED、TURN_COMMIT_STARTED、
  TURN_TERMINAL_COMMITTED；
- ASSISTANT_LOCAL_ONLY_PROJECTED、ASSISTANT_REPLAY_EXCLUDED、ASSISTANT_REPLAY_REPAIRED、
  HISTORY_VALIDATION_FAILED；
- PROVIDER_ATTEMPT_STARTED、PROVIDER_ATTEMPT_CANCELLED、PROVIDER_ATTEMPT_FAILED、
  PROVIDER_EXECUTION_INVALIDATED；
- STALE_CALLBACK_IGNORED、RECOVERY_REQUIRED、REPLAY_MIGRATION_DETECTED、
  REPLAY_MIGRATION_COMPLETED、RECORDING_INTERRUPTED。

每个事件至少带 chatId、turnKey、generation、messageTimestamp、variantIndex、localExecutionId
（若有）、provider call ID（若有）、occurredAt/recordedAt、parentEventId、terminalState、
failureCode、visibility、completeness 和 payload digest。原因顺序必须能证明：

turn opened -> provider submitted -> chunk/tool observed -> cancel/failure -> commit -> libraries/terminal

payload 只保存脱敏正文、思考、工具和错误事实；禁止 API key、Authorization、Cookie、密码、私钥、
令牌和请求签名。用户停止与 Provider 失败必须使用不同 actor/failure code；审计记录失败本身时
使用 RECORDING_INTERRUPTED，不能把缺失事件补写成成功。

## 18. 精确影响文件清单

### 首要实现文件

- apps/android/src/main/java/com/kiyori/platform/services/core/MessageProcessingDelegate.kt
- apps/android/src/main/java/com/kiyori/platform/services/core/MessageCoordinationDelegate.kt
- apps/android/src/main/java/com/kiyori/platform/services/core/ChatHistoryDelegate.kt
- apps/android/src/main/java/com/kiyori/platform/services/ChatServiceCore.kt
- apps/android/src/main/java/com/kiyori/runtime/chat/AIMessageManager.kt
- apps/android/src/main/java/com/kiyori/runtime/chat/AssistantTurnCancellation.kt
- apps/android/src/main/java/com/kiyori/runtime/chat/AssistantReplayHistoryProjection.kt
- 新增的纯 Kotlin lifecycle owner/validator 文件（确有复杂度时才新增）

### 历史、Room 和 provider-private

- apps/android/src/compatibility/java/com/ai/assistance/operit/data/model/ChatMessage.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/model/MessageEntity.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/model/MessageVariantEntity.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/model/MessageProviderStateEntity.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/model/ProviderExecutionEntity.kt
- apps/android/src/main/java/com/kiyori/data/repository/ChatHistoryManager.kt
- apps/android/src/main/java/com/kiyori/data/repository/ProviderExecutionRepository.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/dao/MessageDao.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/dao/MessageVariantDao.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/data/db/AppDatabase.kt

### Provider 和执行链

- apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/EnhancedAIService.kt
- apps/android/src/main/java/com/kiyori/runtime/api/chat/enhance/ConversationService.kt
- apps/android/src/main/java/com/kiyori/runtime/api/chat/enhance/ConversationRoundManager.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/llmprovider/OpenAIProvider.kt
- apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/OpenAIResponsesProvider.kt
- apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/DeepseekProvider.kt
- apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/llmprovider/ClaudeProvider.kt
- apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/GeminiProvider.kt
- 其他继承 OpenAI/兼容层的 Provider 及其 capability/profile

### UI、审计和测试

- apps/android/src/main/java/com/kiyori/feature/chat/viewmodel/ChatViewModel.kt
- apps/android/src/main/java/com/kiyori/feature/chat/screens/AIChatScreen.kt
- apps/android/src/main/java/com/kiyori/feature/chat/components/ChatScreenContent.kt
- apps/android/src/main/java/com/kiyori/feature/chat/details/ConversationDetailsScreen.kt
- apps/android/src/main/java/com/kiyori/data/audit/ConversationAuditRepository.kt
- 对应 apps/android/src/test JVM、Room、MockWebServer、协程竞态和 provider contract 测试
- 若修改持久语义，同步更新职责对应的 CONTEXT.md/正式 docs；不把过程日志写进 README

并发任务当前 dirty 的文件不属于上面实现清单，后续必须先隔离和审阅，不能顺手修复。

## 19. 分阶段实施顺序、回滚点和门槛

| 阶段 | 当前状态 | 实际结果与回滚边界 |
| --- | --- | --- |
| 0. 证据冻结 | DONE | 根因链、Room/audit owner、Provider attempt 合同与 fixture 已复核；无真实 endpoint 请求。 |
| 1. replay/durable 纯合同 | DONE | eligibility、工具安全投影和请求编译测试通过；新增 projector 逻辑可独立回滚。 |
| 2. Room 字段与 migration | NOT REQUIRED | 复核后选择确定性派生 eligibility 和发送前审计修复，没有 schema/数据迁移副作用。 |
| 3. 停止/失败收口 | DONE | pending live 与 durable 写入分离，停止/失败复用 replay-safe 投影；保留现有 ChatRuntime owner。 |
| 4. Provider adapter | DONE | OpenAI-compatible、Claude、Gemini 接入历史过滤与 session gate；未知提交单 POST 有自动证据。 |
| 5. 旧污染历史 | DONE | 无 variant 的 NONE assistant 先审计 tombstone 后删除；工具修订和删除级联复用既有事务。 |
| 6. 进程/UI/无障碍 | DEVICE VERIFICATION PENDING | 本轮没有改变 UI；现有 stopping/error/loading owner 继续使用，真实进程与可访问性场景待设备验收。 |
| 7. 验证与交付 | LOCAL VALIDATION DONE | 95 项专项 JVM、正式门禁与 Debug APK 审计通过；候选 revision 的链接、新鲜克隆和最终 ref 证据由任务日记与交付报告记录。 |

任何剩余门槛失败都停在对应阶段，不能以切换 Provider、重复请求、静默删除或吞错继续。

## 20. 验证矩阵

### 自动化

- **已通过**：`AssistantReplayHistoryProjectionTest` 39、`MessageProcessingDelegateTest` 8、
  `ProviderStreamSessionGateTest` 7、DeepSeek/Claude/Gemini canonical request 22、OpenAI/native
  attempt boundary 4、Responses submission fault injection 11、transport diagnostics 4；合计
  `95/95`，零失败、零错误、零跳过。
- **已覆盖**：空/status/reasoning-only assistant、正文与工具安全前缀、并行工具结果、stale
  completion/clear、cancel/late bind、OpenAI 响应体中断与 503 单 POST、Claude/Gemini 请求提交后
  断连单 POST、官方 Responses 提交未知与同 response 续接既有合同。
- **不适用**：本轮没有 Room schema 变化，因此不运行 24 到新版本 migration；删除 execution 和
  外键级联沿用已有 DAO 合同，并已做源码反向审查。
- **正式门禁**：项目 `.venv` 运行 `check_formal_readiness.py --repository . --require-main` 返回
  `PASS`；`git diff --check` 通过。`check_markdown_links.py` 与新鲜克隆检查依赖候选 revision，结果
  作为交付时点证据记录在任务日记与最终报告中，避免设计文档自引用提交状态。
- **Debug 构建**：`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为
  `BUILD SUCCESSFUL in 4m22s`，`235` 个任务中 `23 executed / 212 up-to-date`；唯一 launcher、脚本
  代理 runtime 和播放器 runtime packaging 任务通过。
- **APK 审计**：`apps/android/build/outputs/apk/debug/app-debug.apk` 写入时间为
  `2026-09-03 14:20:20 +08:00`，大小 `496156261` bytes，SHA-256
  `1A3BE445364E9FD3E89AED5DD7301AC131C85AE7EEAC03D65EB5AC4FF8624490`。manifest 为
  `com.kiyori / 45 / 0.1.0 / minSdk 26 / targetSdk 34 / compileSdk 37`，唯一 launcher 为
  `com.ai.assistance.operit.ui.main.MainActivity`；Android Debug V2 单 signer 与 16 KiB zipalign 通过。
  APK 有 `5512` 个无重复 entry、`44` 个 DEX、仅 `arm64-v8a` 的 `53` 个 `.so` 且 basename 无重复；
  加 `assets/operit_shell_exec` 共 `54/54` 个 ELF64/AArch64，`161` 个 `PT_LOAD` 为
  `0x4000 × 159 + 0x10000 × 2`。49 项生产 package 与白名单名称集合完全一致。

### 真机/用户验收

- Android 目标设备上首包前停止、思考-only 停止、正文 partial、工具中断、Provider 明确失败；
  停止后立即发送新消息和快速连续点击。
- 退后台、旋转、进程强杀、重新打开同 chat；验证 UI/audit 保留事实、发送 gate 和恢复文案。
- OpenAI Chat、DeepSeek、Claude、Gemini 和兼容 endpoint 分别验证；真实网络断开、HTTP/2 reset、
  response header/body EOF、官方 Responses 续接。
- TalkBack、大字体、窄屏、横屏、错误弹窗、停止反馈、继续发送和回到详情页。

本轮不会操作设备或真实收费 Provider。自动测试、构建、Git/远端证据与真机/真实 Provider 证据始终
分开报告。

## 21. 不变量和禁止方案

### 必须长期成立的不变量

1. 每个 chat 至多一个 open turn；一个 turn 的 hop 不产生新的用户 turn。
2. durable assistant 只能是本地 reasoning 事实或含非空可见正文/完整工具事务的 REPLAYABLE 投影；
   只有后者可以进入 Provider history。
3. reasoning-only、空 assistant、未闭合工具和未知提交事实不会进入普通 provider replay。
4. 任何 wire assistant 都满足 content 或合法 tool_calls 至少一个存在。
5. 不生成假的 tool result、response ID、sequence、usage、完成事件或用户回答。
6. 旧 turn 的 Job、Call、stream、callback 和 Compose collector 不能写入新 generation。
7. 旧 turn 未完成 commit 前，发送 gate 不开放；libraries/terminal commit 重复执行幂等。
8. 用户停止、生命周期取消、网络中断和 Provider 失败在 UI、provider execution 和 audit 中可区分。
9. 普通 Chat Completions 和无证明的兼容 Responses 不重发提交未知的 POST。
10. 官方 Responses 续接只使用同一 response ID、已知 sequence 和 capability 合同。
11. 编辑、删除、variant 删除/切换和回滚会重算 replay projection，并使不再适用的 private execution
    失效。
12. 审计链保留原始事实和修复因果；任何审计写入失败都不能伪装成完整成功。

### 明确禁止

- 为掩盖失败而改换 provider、模型、endpoint 或网络路径。
- 对未知提交结果重复 POST；把 transport EOF/HTTP 502/CANCEL 当作可安全重试。
- 给空 assistant 补一个空格、[Empty]、User cancelled 或其他伪造正文。
- 为缺失工具结果写假的成功/失败结果，或把未闭合 XML/JSON 强行闭合后宣称完整。
- 让 audit、provider-private state、live stream 或 UI 各自拥有一份历史真相。
- 依赖 completedAt、消息 sender 或删除思考文字推断 replay 合法性。
- 捕获并吞掉异常、把异常关闭的 stream 当成功 Idle、把 Provider 失败升级为无原因 fatal。
- 在没有官方合同的兼容 Responses 上猜测 GET 续接，或引入第二个 Browser/Provider runtime。

## 22. 当前结论、下一步和状态标记

### 已确认

- 空 assistant 的首包前持久化、停止后再次保存、无条件 replay 和 OpenAI/DeepSeek 非法 wire 是
  现场 400 的完整源码根因链；这些入口均已修复并有自动测试保护。
- OpenAI、Claude、Gemini 的实例级取消字段存在跨 generation 所有权缺陷；现在统一由 session gate
  隔离 Call、Response、取消状态与 finally 清理。
- 现有 ChatRuntime、取消 registry、Provider execution、工具 ledger 和 audit owner 足以完成本次
  闭环，不需要新增 Room 字段、第二生命周期服务或兼容旁路。

### 合理推断

- session gate 修复了源码中可证明的旧 transport 句柄竞争，但现场 `stream was reset: CANCEL` 仍可能
  包含真实网络/HTTP2 断流；没有设备和真实 Provider 证据时不能把所有 CANCEL 归为同一原因。

### 待验证

- 真实 Provider response header/body/sequence、兼容 Responses resume 能力、跨进程行为、设备 UI、
  快速停止后重发和无障碍。

### 最短下一步

1. 在目标设备分别使用真实 OpenAI-compatible、DeepSeek、Claude、Gemini 场景复测首包前停止、
   reasoning-only、正文 partial、网络断流和立即重发；完成前保持 `verification_pending`。

本地实现与自动验证完成不等于设备、真实 Provider 或用户验收完成。

## 2026-09-05 DeepSeek Chat HTTP/2 CANCEL 诊断与连接隔离

状态：`LOCAL IMPLEMENTATION, AUTOMATED VALIDATION AND DEBUG APK VERIFIED / REAL PROVIDER AND DEVICE VERIFICATION PENDING`。

附件 `20260905-151206-954-测试Code Runner与超级管理员功能-621753ac-ai-diagnostics.md` 的末尾事件
597-602 与最终 throwable 形成了完整的传输证据链：第 32 次 DeepSeek Chat Completions 请求的
第 1 次 attempt 已发送完整 `102630` 字节请求体，transport metadata 为
`protocol=h2`、`connectionReused=true`、`requestBodyStarted=true`、
`responseHeadersReceived=false`、`transportStage=WAITING_FOR_RESPONSE_HEADERS`，随后
OkHttp 抛出 `StreamResetException: stream was reset: CANCEL`。没有
`CancellationException` 或 `PROVIDER_ATTEMPT_CANCELLED`，因此这不是用户点击停止；事件 600
正确把它记为提交状态未知并抑制自动重试，事件 601 保留已收到的部分回答。

前约 31 个工具 hop 已成功，失败只出现在长时间连续请求后的复用 HTTP/2 连接上。服务端或中间
代理在响应头前发送 `RST_STREAM(CANCEL)` 是当前可由日志确认的传输根因；请求体已经离开进程，
重新 POST 可能重复提交或重复工具 hop，不能用透明重试掩盖未知提交状态。

本轮实现将 DeepSeek 的 `OPENAI_CHAT_COMPLETIONS` 路由标记为 `DEEPSEEK_CHAT`，并使用独立的
HTTP 客户端策略：只协商 `HTTP/1.1`、`maxIdleConnections=0`、关闭 OkHttp
`retryOnConnectionFailure`。这与已有 OpenAI Responses 隔离策略一致，切断长链路 HTTP/2 连接复用，
同时保持 provider 层 at-most-once 边界，不切换 Provider/endpoint、不增加直连路径或第二代理核心、
不吞异常、不伪造成功。

已修改 `AIServiceFactory.kt` 及其路由/传输回归测试；本地定向测试、Debug APK、正式开发门禁和
新鲜克隆检查均已完成。真实 DeepSeek endpoint、HTTP/2 reset 复现、长工具
链路和 vivo Android 设备复测尚未执行，完成前保持 `verification_pending`。
