# R3 AI 核心与导出历史证据

本页保存 2026-10-09 工程整理前的原始观察、失败根因与阶段验收，以及明确标注日期的后续增量。
当前状态以[专项入口](index.md)为准；正文中的“正在运行”、Goal active、停止与未提交描述均为历史，
不代表当前进程或持续授权。work 中历史 APK 的保留/清理见[本轮整理](04_engineering_delivery.md)，
被清理路径仅用于追溯原摘要，不表示制品仍存在。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [R3 Rust AI 流式协议基础增量](#r3-rust-ai-流式协议基础增量)
- [2026-10-18 工具调用协调器与取消回执](#2026-10-18-工具调用协调器与取消回执)
- [下一步与恢复](#下一步与恢复)

</details>
<!-- doc-toc:end -->

## R3 Rust AI 流式协议基础增量

先迁入不持有数据库或执行事实的纯 SSE framing，作为共享模型传输的依赖；不提前接管
现有 Kotlin provider，不把传输 EOF/空行/[DONE] 直接判作生成或工具成功。
对照原 provider 的明确终态及只读参考仓 `crates/kiyori_core/src/chat/sse.rs`，扩展
event/id/retry 语义、空 data 事件、BOM、跨块 UTF-8、CR/LF/CRLF、有界内存与失败后拒绝复用。
权威为 [WHATWG SSE](https://html.spec.whatwg.org/multipage/server-sent-events.html#parsing-an-event-stream)；
原参考解析器不投影事件身份，首 BOM 使用 trim_start_matches 可能移除多个 BOM，且失败后可复用，
不能原样迁入。空 data 与缺 data 的差异在新实现中明确覆盖测试。
新增 Rust transport 模块和负路径测试；无新依赖、不更改 UI/数据/授权，也不产生网络请求。
下一步接同一 Rust 模型请求/响应状态机、审计与宿主批准后才能算完整 AI 领域接管。
回滚点为原 Kotlin provider 与已保存本批两包；验收为协议夹具和有界/错误/EOF 行为测试。

已实现纯 Rust framing、FRB 不透明 decoder 与 Dart `decodeModelEventStream` 串行背压消费者。
核心 10 个、FFI 2 个测试全部通过；重复生成绑定摘要一致，定向 Dart analyze 无问题。
真实 Windows engine 的 SSE/EOF/密集空事件验证通过，报告 `windows_sse_probe_final.json`；
更新后的混合构建与普通 Windows runner 均通过，标准原生包仍以本批末次完整 APK 验收为准。

下一增量：依据原 `ResponsesToolCallAccumulator` / `OpenAIResponsesTerminalSnapshot` 迁入
Rust Responses 工具组解析。只按稳定 item/call 身份与 output_index 归组，保留真实 delta，
completed 快照核对身份/名称/参数且整组原子发布；failed/incomplete、缺终态、坏 JSON、
冲突与重复不能产生可执行调用。复用根锁文件已有 serde_json 1.0.150，必要性为精确 JSON
结构/语义校验；不引入网络客户端、数据库或第二执行 owner。新增 core/FFI 合同及真实引擎夹具。
Responses 工具流进一步校验稳定 `sequence_number`、response identity、completed 状态与
终态工具候选；Rust core 当前 23 个测试、FFI 3 个测试通过，Dart 真实 engine 已覆盖工具组
闭合、缺终态拒绝，输入成功只返回候选，仍不绕过宿主授权/账本。
最新引擎报告 `work/cross_platform/windows_responses_tools_tail_final.json` 全部通过，
包含完成后流尾截断拒绝；普通 runner 已恢复。最新工具组混合与标准两包正在串行收尾。

迁移比对发现现有 Kotlin 恢复状态 `OpenAIResponsesExecutionState.mergeArguments` 对 delta
使用前缀猜测去重，与真实 ResponsesToolCallAccumulator 的严格追加不同。重复片段会在
Room 恢复快照丢失，尽管实时工具解析正常；本批直接修正为按已验连续 sequence 追加，
补恢复快照/重复输入/重放拒绝测试，不改 schema 或 owner。Rust 工具流同步拒绝
`response.error` 失败终态。验收为定向 JVM、Rust 与最终完整标准 APK。

## 2026-10-18 工具调用协调器与取消回执

本轮基线 `main / a75ebf2cc604f3e178296f1986718dd70076579c`，既有脏工作区保留，
terminal 固定 `3563bb08d35667b39f7cb04231f91d87f3e97bb7`；ADB 无设备。未提交、未推送。

### 实现与所有权

- `assistant/tool_invocation.rs` 是无状态规则转换器，定义 request、identity、authorization、state、command、decision、receipt 与稳定错误；不维护内存账本或第二个 CAS。宿主在原 Room 写事务中读取当前行、调用 Rust、更新同一行并提交，之后才能返回可执行决定。
- 稳定主键仍为 provider/response/call。operationId 由这些值和 local execution 的 JSON 数组摘要产生；资源绑定 chat/execution，授权 generation 持久化，执行 attempt 在唯一领取时递增。参数按 UTF-16 键序 canonical，保留数字原文与字符串类型，避免 binary64 精度损失；参数冲突明确拒绝。
- 原权限 UI、ToolPermissionSystem、ToolExecutionManager、handler、Keystore 和 ProviderExecutionRepository/Room owner 保留。先登记再请求权限，策略/Hook/用户拒绝均持久化 `DENIED`，不能因重放而重新执行。同一已完成调用通过当前权限检查后复用原结果；批量去重包含 response ID，不合并不同响应中的相同 call ID。
- 执行中、取消中与 unknown 均不可重领；取消请求只得到 `CANCELLING`，owner 确认才可变 `CANCELLED`。消费者取消/超时或结果提交失败保留 `UNKNOWN`，等待原 owner 查询或权威回执，不自动重试。
- schema 25→26 扩展原表 operationId、resourceIdentity、authorizationGeneration、executionAttempt。旧 running 迁移为 unknown；旧已完成结果与主键不改。重启后批准需重新授权，旧 generation 回调被拒绝；进行中的旧 owner 状态恢复为 unknown。
- R3 修复：原模型取消路径把 HTTP 2xx 直接视为取消成功；改为 Rust 校验匹配 response ID 的 `cancelled` 回执。非终结/竞争终态保留待确认，缺失/错误身份回执明确失败。既有提交前不发布、重放不重复发布、失败终态先入 Room、unknown POST 不自动重发的实现继续复用。

### 本地验证与待验收

- Rust 最终 `cargo test --workspace`：99 项通过、0 失败；新增协调器 9 项，取消回执 1 项。`cargo clippy -p kiyori_runtime_jni --no-deps --all-targets -- -D warnings` 通过。
- core 严格 Clippy 已执行但未通过：`request_compiler.rs`、`responses.rs`、`responses_request.rs`、`responses_tools.rs` 共 9 处既有 `collapsible_if`、`manual_strip`、`derivable_impls`；新协调模块没有新增诊断，未禁用规则或批量改动无关文件。
- 最终 `:app:testDebugUnitTest` 使用 11 个定向类过滤器：76 项通过，0 失败/错误/跳过；其中 `RustResponsesRoomToolIntegrationTest` 6 项、schema 迁移 1 项、提交故障注入 23 项。覆盖并发只有一个执行权、参数/资源/授权代际冲突、取消与 unknown、旧 owner 恢复、完成提交触发器失败、legacy 结果恢复、跨 response 去重及复用结果前重新验权。日志为 `work/tool-coordinator-reviewed-jvm.log`，实际 XML 位于 `build/android/app/test-results/testDebugUnitTest/`。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，1m 2s，240 项任务；实包审计通过，`com.kiyori / 0.1.0 / 1`、ARM64、71 个 native 库、新 JNI 导出、单 launcher、V2 签名、ZIP/ELF 16 KB、唯一 C++ runtime/符号闭合及两份辅助 APK 均已核验。APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，596435577 字节，SHA-256 `3e162d5052cd02fcb56084edea4cf19feaae60fc9ae1d972f02590ec0148fc74`。审计报告为 `work/tool-coordinator-final-apk-audit.json`；日志为 `work/tool-coordinator-final-debug.log`。该包由完整当前脏工作树构建，包含保留的既有改动。
- 审计工具回归 `python -B -m unittest ci.test.test_android_audit`：7 项通过（含两个新增 JNI 缺失导出负路径）；正式开发准备 PASS，文档 576 文件零问题，`git diff --check` 通过。项目 Python 均使用 `.venv/Scripts/python.exe`；无候选提交，未运行 fresh-clone 或远端 CI。
- 设备权限 UI、Android Keystore、真实 kill/relaunch、原有数据覆盖升级、真实 Android 模型链路、Windows/Flutter 工具入口和远端 CI 为 `verification_pending`。JVM 模拟旧 owner 不是现场进程重启证据；loopback 权限决定替身不是系统授权验收。
- 真实端点新观察：使用本轮临时凭据在进程内执行 `/v1/models` 与 Responses 探针；SSE 收到 reasoning/function call，参数 `a=6,b=7` 正确，完整回放原 output 与 `function_call_output=42` 后 HTTP 200、最终正文为 `42`。本轮省略 reasoning 的对照请求也返回 HTTP 200，未复现先前记录的 400；历史观察保留，不能据其推断当前服务必然拒绝。产品继续保留可用的原 reasoning item，服务端显式错误仍按失败处理。首个探针请求格式曾返回 400，调整测试请求后通过；未在产品增加静默 fallback，未保存凭据、完整请求或响应正文。

定向回归包含 `AppDatabaseToolCoordinatorMigrationTest`、`ToolExecutionLifecycleTest`、
`ToolExecutionManagerTest`、`ToolResultPublicationTest`、`CrossProtocolReasoningTest`、
`DeepseekCanonicalRequestTest`、`OpenAIResponsesResumeUrlTest`、
`OpenAIResponsesSubmissionFaultInjectionTest`、`ProviderToolCallIdentityContractTest`、
`ResponsesRequestSharedParityTest` 和 `RustResponsesRoomToolIntegrationTest`。
测试使用原 `:app:testDebugUnitTest --no-daemon --console=plain`，每个完整类名分别传入一个 `--tests`。

## 下一步与恢复

2026-10-09 新限定任务：用户要求优化导出目录与安装包命名并完成构建，本轮不恢复整体重构。
目标为保留标准 Gradle 输出与安装身份，新增 `build/artifacts/android/<版本+构建号>/`
下 native/hybrid 与摘要目录，自动导出 Kiyori 文件名、SHA-256 和 build-info；历史文件保留。
修改范围为 export/build_android 入口、定向 CI 测试、构建与验证文档；不改 UI、业务或设备。
验收为身份/模式/损坏/重复/历史保全测试和完整混合→原生串行构建、实际产物审计。
导出实现及 mode 定向测试共 9 项通过；最终双模式构建已串行完成，构建完成后停止。

混合 `build_android.py --foundation`：`BUILD SUCCESSFUL in 3m 2s`，292 tasks；自动导出
`build/artifacts/android/0.1.0+45/hybrid/99d98037e657/Kiyori-0.1.0+45-android-arm64-debug-hybrid.apk`，
635210956 bytes，SHA-256 `99d98037e6576aae8980e533ebdc122a888dc0df6064e89c7be1eab60fae819c`。
模式、aapt 身份和导出复制校验通过；独立 APK 审计通过，71 SO、ELF/ZIP 16 KB、唯一 C++
runtime/符号闭合、`com.kiyori / 45 / 0.1.0` 与 Debug V2 signer 通过。

原生 `build_android.py`：`BUILD SUCCESSFUL in 2m 21s`，239 tasks；自动导出
`build/artifacts/android/0.1.0+45/native/5bdf9c3bee8e/Kiyori-0.1.0+45-android-arm64-debug-native.apk`，
619381755 bytes，SHA-256 `5bdf9c3bee8e1333e54b9a33a952e9fa38e8b12cf27665b74caa5b51f2f05dee`。
独立 APK 审计通过，68 SO、ELF/ZIP 16 KB、唯一 C++ runtime/符号闭合、身份与 signer 通过；
`apps/android/build/outputs/apk/debug/app-debug.apk` 已恢复 native，SHA 与导出包一致。
两模式 `latest.json`、`build-info.json` 与 `.sha256` 均存在且摘要重核通过；签名与设备仍由
独立审计/现场层负责，导出器明确标记为未检查。

2026-10-09 本轮收尾复盘：已建立同仓 Flutter/Dart/Rust 基础链，搜索是已接入原生产消费者的
真实算法迁移；文件/浏览器/终端端口与 AI 纯编译/投影分别具备代码和本机证据。
完整聊天、唯一 Room writer 接管、真实网络与同 response 恢复、主要业务 UI parity、旧数据
覆盖升级及旧 namespace/组件退出仍未闭合，不以模块数量或双 APK 成功报告整体完成率。
Windows 当前是实际引擎及能力基础入口，不是完整 Android 产品的桌面等价版。

后续效率应以完整领域为交付单位：集中相关代码与定向测试，领域实现闭合后做完整双模式
构建，减少每个纯模块增量都切换模式造成的重复编译。阶段证据应提炼最新状态，保留必要
失败根因与历史产物，避免过多过程叙述淹没当前验收边界。本轮不新增实现，暂停后不自动恢复。

2026-10-09 统一 Responses 增量：新增 Rust `assistant::responses` 与精确用量 `assistant::usage`，
正文/summary/明文 reasoning、终态尾部补齐、独立 encrypted reasoning 重放资料与工具组共用
一次事件解析、sequence 和 response identity。Dart 工具消费者改用统一流入口，completed
更新仅在完整流尾通过后发布。原 Kotlin provider/UI 与真实 HTTP、审计和存储 owner 不变。
目前 Rust core 38、FFI 4 tests 零失败，包含无 response_id 的真实增量、重复文本、分段 done
去重、快照列表位置不覆盖 item 身份、终态分叉/缺号/坏尾部拒绝、精确用量与缓存矛盾。
原 Kotlin 参数 delta 的恢复投影已修复，2 个 JVM tests 零失败；架构 PASS m03。
前一过渡混合构建 8m34s/292 tasks 成功，保存在
`work/cross_platform/r3-responses-delta-hybrid-debug.apk`；此包早于统一 decoder 最终接线。
最新 Dart 定向分析 `No issues found!`；Windows 真实引擎报告
`work/cross_platform/windows_responses_projection_final.json` 中统一投影及已有字段全部 true，
普通 runner 已恢复。随后追加终态整条前缀校验，防止 part 重排/中间插入损坏可见文本，
38/4 定向测试通过；最后内部改动后的 Windows 报告
`work/cross_platform/windows_responses_projection_parity_final.json` 全部 true，普通 runner 再次恢复。
最后混合完整构建 5m7s/292 tasks 成功，标准原生恢复与产物审计继续串行执行。
最后混合包 `work/cross_platform/r3-responses-projection-parity-hybrid-debug.apk`：622089372 bytes，
SHA-256 `6523547b14fab513fe8a5c192f6ea0c9d1779a930e01694e2a1d76eb06a920b1`；
71 SO/16 KB/签名/单 C++ 与符号闭合通过。定向资产核对证实没有 Windows/DLL 清单污染。
发现 APK 增量 ZIP 空隙使标准/混合文件大小接近，实际压缩条目为 575173521 / 618049253 bytes；
不能从大小推断串包。新增正式 `check_android_mode.py` 并接入构建入口，4 项模式切换/错平台/
缺资产/产品模板边界回归通过，真实两包核对通过。
最后标准完整构建 `:app:assembleDebug --no-daemon --console=plain` 4m40s/239 tasks 成功；
默认产物恢复为原生入口，并保留 `work/cross_platform/r3-responses-projection-parity-native-debug.apk`。
622088159 bytes，SHA-256 `6bf76b51ee62743afa3aa1a7679d854601a00abe2957032509011d44661e1b0e`；
68 SO/ELF 与 ZIP 16 KB/单 C++ runtime/符号闭合/原 Debug V2 signer 通过，无 Flutter runtime。
与前一标准包摘要一致；最后核心改动只影响明确混合包，原生 Kotlin delta 修复已包含。
本批文档 564/0、架构 PASS m03，真实设备/覆盖升级/数据与远端 CI 仍待验证；Goal active。
统一投影首份混合包 `work/cross_platform/r3-responses-projection-hybrid-debug.apk`：
637890028 bytes，SHA-256 `9fdcb58164965ccdcbc3f91ddcd968905368db00aa06b24a1949cd0c7f089760`；
2m27s/292 tasks，71 SO/ELF 与 ZIP 16 KB/单 C++ runtime/符号闭合/原 V2 signer 通过。
该包早于最后整体前缀校验，不替代最终包。

2026-10-09 请求编译增量：新增纯 `assistant::responses_request` 与异步 FFI
`compileResponsesRequest`，正式 `tools/cross_platform/test/responses_request_parity.json` 包含
29 份有效历史/失败/边界夹具，其中 26 份同时检验原 Kotlin，3 份标记新严格错误边界。
Rust core 42 / FFI 5 tests 全通过；Windows 真实引擎
`work/cross_platform/windows_responses_request_parity_final.json` 全部字段 true，包含
`responsesRequestPassed`，普通 runner 已恢复。Dart 定向分析无问题。
显式 null 已对齐原 Kotlin 的 `"null"` 文本；非文本工具结果 canonical JSON 修复键序造成的
伪输出冲突。嵌套 metadata 线性提取最内层并保留外层；坏重放资料明确拒绝，原有效历史不删减。
新增 base64 0.23.1 已真实 registry 解析并锁定，regex 复用现有 1.13.1。
新增 `responses_execution` 纯 HTTP 失败/已提交恢复游标策略，不接管网络或 Room。
追加 `tool_discovery` 纯工具发现编译，4 份共享门槛/禁用/已有 tool_search 夹具的 Rust 测试通过；
15 份 HTTP 分类夹具也由 Rust 与 Kotlin 测试消费。核心测试计数增至 43，FFI 仍为 5。
工具发现尚未接入 FFI/provider，模型能力与缓存仍需迁移，不能据纯模块完成声明业务接管。
继续新增 `model_request` 纯 profile/用户意图编译，4 项定向测试通过：五档原映射、禁止关闭思考、
无能力不伪造、坏档位/profile 拒绝；包含 60 份 Kotlin/Rust 共用意图矩阵，core 计数增至 47。
模型目录/配置和默认 feature wire 接线待接管。
`responses_features` 纯 feature wire 编译已添加，3 项定向测试通过；包含 Astra 参数清理、
保留 summary/include、official 缓存 TTL、compatible 与非流式边界、坏字段拒绝。core 共 50。
新模块尚未串为默认 provider；模型目录/profile resolver、缓存 key 与 FFI 接线仍须闭合。
Windows 最后 UTF-16 canonical 排序版本报告
`work/cross_platform/windows_responses_request_utf16_final.json` 全部 true，普通 runner 已恢复。
Kotlin Robolectric 曾因 JDK 27 / ASM class major 71 失败，已按
[ASM 官方版本](https://asm.ow2.io/versions.html) 修复仅测试类路径五个 ASM 模块。
首次 9.11 解析失败，实查 Maven Central POM 404、metadata latest/release 为 9.10.1；
现显式固定可获取且支持 JDK 27 的 9.10.1，无 JDK 降级或禁用测试。
修复后共享 Kotlin parity 实际报告 4 tests / 0 failures / 0 errors：26 请求、15 HTTP、
4 工具发现、60 用户意图矩阵全部通过；Rust 最新 50 core/5 FFI 零失败。
架构 PASS m03、正式准备 PASS、文档 564/0。最新混合完整构建 11m30s / 292 tasks 成功，
保存为 `work/cross_platform/r3-responses-request-hybrid-debug.apk`，619276748 bytes，SHA-256
`bcb83af1badb505673667e90341ae56313cf7859b6cba949ab746d55100f56de`；
71 SO、ELF/ZIP 16 KB、单 C++ runtime/符号闭合、原 com.kiyori / 45 / 0.1.0 / V2 signer 通过，
正式 Android 模式检查为 foundation；随后完成下述标准原生串行恢复。
标准原生最终收尾 `:app:assembleDebug --no-daemon --console=plain` 5m35s / 239 tasks 成功，
默认 `apps/android/build/outputs/apk/debug/app-debug.apk` 恢复为 native，另保存
`work/cross_platform/r3-responses-request-native-debug.apk`；619275535 bytes，SHA-256
`02aed1d0b785c9f6f1b96a938be9a7a04961ac436b90cfe83d828d40b4d86c2f`。
68 SO、ELF/ZIP 16 KB、单 C++ runtime/符号闭合、原安装身份/Debug V2 signer 全通过，无 Flutter
runtime。实际压缩条目 575173572 bytes；总大小仍有增量 ZIP 空隙，不代表混合资产污染。
本批构建已闭合，设备/升级/数据与远端仍 pending；当前无运行中的构建，不提交推送。
不使用 MuMu，不提交推送；当前实际 UI、HTTP、能力配置与数据 writer 仍由 Kotlin owner 持有。

2026-10-09 统一请求编译增量：新增 `model_profile`、`prompt_cache`、`request_compiler`，
将纯请求链通过 `compileModelResponsesRequest` 接入 FRB typed Dart API；实际 provider 尚未切换。
原 40 profile / 6 cache / 7 pipeline 夹具已由 Kotlin 原组件实际通过（3 tests / 0 failures）；
随后扩展为 44 / 8 / 11，包含端口/percent path、八函数发现、显式额度和数值/转义边界，
最终 Kotlin 对照 3 tests / 0 failures / 0 errors 已通过全部扩展集。
Rust 最终 57 core / 6 FFI 零失败，包含 model/stream 冲突、坏档位和 null tools 分组回归；
新 FFI 测试验证官方 URL + compatible 合同仍无官方恢复/缓存扩展能力。
缓存采用自有版本化 v2 canonical，避免 Java Number/JSONObject 与 Rust 表示差异；
前缀改为 `kiyori_resp_`，首次远端分组冷缓存，不涉及持久化/恢复/工具身份或正文变更。
新增 sha2 0.11.0 已真实解析并锁定；旧 UI 与唯一 HTTP/Room/config owner 保持现状。
FRB 已真实生成，Dart 定向分析无问题；Windows 真实引擎报告
`work/cross_platform/windows_responses_compiler_final.json` 全部字段 true，包含
`responsesCompilerPassed`，普通 runner 已恢复。架构 PASS m03、正式准备 PASS、文档 564/0。
混合完整 APK 7m36s / 292 tasks 成功，保存
`work/cross_platform/r3-responses-compiler-hybrid-debug.apk`，635090641 bytes，SHA-256
`dabe07f19c10640c4f6a2ce20562701775f947715b890df1efa44694634c478e`；71 SO、ELF/ZIP
16 KB、单 C++ runtime/符号闭合、原安装身份/V2 signer 全通过，模式 foundation。
标准原生最终恢复 `:app:assembleDebug --no-daemon --console=plain` 3m15s / 239 tasks 成功，
默认产物恢复为 native，另保存 `work/cross_platform/r3-responses-compiler-native-debug.apk`，
619275535 bytes，SHA-256 `5467f3c04bc0b33ff2a6eb4a571e21e1d8215907f0437f1c084ad47a5357e73b`。
68 SO、ELF/ZIP 16 KB、单 C++ runtime/符号闭合、原安装身份/V2 signer 全通过，无 Flutter
runtime；实际压缩条目 575174502 bytes。双包构建闭合，设备/升级/数据与远端仍 pending。
无 MuMu、无提交推送。下一阶段仍是提交后事件投影与工具授权/执行账本接管。
下一增量已实现纯 `committed_responses` 提交确认边界，4 项定向 Rust 测试通过：候选无投影、
单 pending、错误确认/写入 unknown、无重复恢复、失败终态先提交再报告错误。
prepare 不返回正文/用量/工具，确认必须来自唯一 writer 的真实提交结果；该模块无账本、
尚未接入 FRB/Room，不包含在上述混合包的新运行路径中，真实事务故障注入仍待接线。
最新工作区 Rust 全集 61 core / 6 FFI 零失败；双包不作为该未桥接模块的运行证据。

2026-10-09 事件提交接线增量：`CommittedResponsesDecoder` typed FFI 与 Dart
`ProviderEventCommitPort` 已实现，绑定 local execution，单 pending、重复 writer 回执无投影，
恢复完整单调重建，已存 completed 不读网络，新 completed 不等待中转 EOF。
Rust 62 core / 7 FFI 零失败。Windows 真实引擎文件事务夹具
`work/cross_platform/windows_responses_commit_faults_final.json` 全部字段 true，覆盖写前阻塞、
写失败、已写后 unknown、重复/恢复、取消、错执行回执、改 payload 冲突、失败终态先落盘、
连接不关闭的明确 completed；最后 DONE 缺成功拒绝版本报告
`work/cross_platform/windows_responses_commit_done_final.json` 全部字段 true，普通 runner 已恢复。
原 Kotlin owner 发现并修复提交前内存游标前进：隔离候选→真实 Room writer→回执确认→owner，
增加 Mutex、原字节/SHA/执行身份校验；sequence 不再 optLong 截断/饱和小数与超范围值。
候选采用对受影响 item 的 copy-on-write，失败 delta 不污染已提交参数，避免每个片段复制整组。
首轮新测试失败源于测试误以为无事件游标为 0，实际合同为 -1；已修正夹具断言，
生产游标语义未改。新的 6 commit + 2 delta 已通过；原请求传输故障注入首轮 16 项因
Mockito 传递 Byte Buddy 1.14.4 不支持 JDK 27/class major 71，在创建 mock 阶段失败。
已核对官方兼容表与 Maven Central 1.18.14 core/agent POM 200，仅 testImplementation 固定
两模块为 1.18.14，不启用 experimental、不改 APK/androidTest；最终 JVM 正在重新验证。
未以首轮失败或 Windows 成功代替 Kotlin/Room 证据。最后 APK 构建待本轮实现闭合后串行执行。

最终 JVM 已完成：`BUILD SUCCESSFUL in 13m 19s`，162 tasks；实际 XML 为 commit 6、delta 2、
原传输故障注入 20，共 28 tests / 0 failures / 0 errors。Byte Buddy 修复在固定 JDK 27 上
验证通过；该依赖只进入单元测试。前述“正在验证”保留为过程记录，以本条为最终结果。

2026-10-09 用户要求本轮完成构建后停止：不再推进 Room channel、真实 HTTP 或新 UI 实现。
按当前代码串行完成混合与原生 APK、审计与恢复记录后暂停 Goal；总重构仍为部分完成。
恢复须由用户重新要求，不能因旧持续开发授权自行续跑。两种 APK 是同一应用的构建模式，
没有新增独立产品、安装 ID 或 launcher；名称与目录建议见
[产物模式与命名](../../doc-src/dev-core/cross_platform_validation.md#产物模式与命名)。

最终混合构建 `BUILD SUCCESSFUL in 7m 12s`，292 tasks；保存为
`work/cross_platform/r3-responses-commit-hybrid-debug.apk`，619382968 bytes，SHA-256
`de01685ce427f7ce3095ed96218f7a7d98044c81fcec50df850c435adca690c1`。
实际模式 foundation；71 SO 的 ELF/ZIP 16 KB、唯一 C++ runtime/符号闭合、
原 `com.kiyori / 45 / 0.1.0` 与 Debug V2 signer 均通过。实际唯一 launcher 仍为旧
`com.ai.assistance.operit.ui.main.MainActivity`；不能宣称旧命名已完全退出。
标准原生完整 APK 正在串行恢复，当前混合证据不代替其最终产物。

标准原生收尾 `BUILD SUCCESSFUL in 5m 12s`，239 tasks；保存为
`work/cross_platform/r3-responses-commit-native-debug.apk`，619381755 bytes，SHA-256
`5bdf9c3bee8e1333e54b9a33a952e9fa38e8b12cf27665b74caa5b51f2f05dee`。默认
`apps/android/build/outputs/apk/debug/app-debug.apk` 已恢复为同一原生包；模式检查为 native，
68 SO、ELF/ZIP 16 KB、唯一 C++ runtime/符号闭合、安装身份与 signer 通过。
本轮双包构建完成，未提交或推送；设备、覆盖升级、旧数据和真实 UI 仍是 `verification_pending`。

共享搜索/文件授权、Android 终端/浏览器真实批准及 Windows 可见 ConPTY 的本机构建已闭合。
Rust SSE 与统一 Responses 正文/思考/用量/工具投影已落地，下一步按以下边界接管：

| 工作单位 | 原实现与接管条件 | 本批状态/下一验收 |
| --- | --- | --- |
| 请求编译与模型约束 | `OpenAIResponsesPayloadAdapter` 与供应商/协议目录；保留用户参数、工具开关与思考档位 | 纯统一编译/typed FFI 已实现，共享 Kotlin、Windows 最终验证继续；实际 provider 尚未接管 |
| HTTP 传输与 unknown | `OpenAIResponsesHttpFailurePolicy`、实际 request body 阶段及代理 owner | 纯分类/游标策略已迁移，真实网络未接管；提交前/提交后失败注入，429 显式拒绝与 408/409/5xx unknown 分别验收 |
| 恢复与事件提交 | `ProviderExecutionRepository` / Room 唯一 writer、同一 response GET 与 committed sequence | 提交确认核心/FRB/Dart端口已实现并验证，Kotlin原路径先提交再推进修复；实际Room仍未由Rust接管，继续真实writer故障/重启与同响应续接 |
| 工具权限与账本 | 原 ToolPermissionSystem、批准代际与 CAS 领取身份 | 平台委派已实现、Rust 执行未接管；撤销、并发领取、取消与 unknown 不重执行 |
| 对话与现有 UI | 原可见正文/think/metadata、工具 markup 与 usage 入账 | decoder 已本机验证；用户画面/真实请求/旧数据与交互仍待验收 |

真实网络与模型请求、审计/工具授权/执行账本继续按同一事实源接管；共享工作区与 SSH 保持独立边界，
SSH 路径不能映射成本机同名文件，观察快照不能授予执行权。
R1 Android 首帧、返回/销毁与代表性旧数据仍单列待现场验证；
非必要不使用 MuMu，不因这一边界中断独立代码开发。
首个业务 UI 领域仍需按依赖与原行为确定，不由基础身份页直接替换用户首页。
恢复时先读取本页与 `toolchains.json`，核对 Git、进程、产物和最新日记；不要重开已运行的 Gradle。
本专项是跨平台状态的唯一入口；任务日记保存本轮执行的恢复点，正式文档保存长期契约。
