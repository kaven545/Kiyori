# R2 平台与原生能力历史证据

本页保存 2026-10-09 工程整理前的原始观察、失败根因与阶段验收。
当前状态以[专项入口](index.md)为准；正文中的“正在运行”、Goal active、停止与未提交描述均为历史，
不代表当前进程或持续授权。work 中历史 APK 的保留/清理见[本轮整理](04_engineering_delivery.md)，
被清理路径仅用于追溯原摘要，不表示制品仍存在。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [2026-10-19 Flutter/Rust 工具协调探针](#2026-10-19-flutterrust-工具协调探针)
- [R2 代码搜索领域增量](#r2-代码搜索领域增量)
- [R2 人工授权文件端口增量](#r2-人工授权文件端口增量)
- [R2 终端命令生命周期增量](#r2-终端命令生命周期增量)
- [R2 共享浏览器端口增量](#r2-共享浏览器端口增量)
- [R2 AI 执行账本取消边界增量](#r2-ai-执行账本取消边界增量)
- [R2 Windows 可见 ConPTY 增量](#r2-windows-可见-conpty-增量)

</details>
<!-- doc-toc:end -->

## 2026-10-19 Flutter/Rust 工具协调探针

本批把已有 `kiyori_core::assistant::tool_invocation` 无状态规则通过
`kiyori_ffi::coordinate_tool_invocation` 暴露给 Flutter，并接入现有 Windows
`core_probe.dart`。Flutter 侧新增 `ToolInvocationPort`、`ToolInvocationRequest`、`ToolInvocationReceipt`
与 `ToolInvocationAction`，负责 DTO→JSON→FRB→Rust 回执的严格转换；动作通过 enum 和类型化便捷方法
发出，不允许消费者拼接任意 action 字符串。不创建第二个权限、Room、账本或 handler owner。真实引擎探针
使用同一个类型化端口走完 `register → approve → claim → complete → reuse` 状态链，并验证
`localExecutionId`、operation identity、attempt 递增和已完成调用复用。

- FRB codegen 2.13.0 重新生成 Rust/Dart 绑定；Flutter analyze 无问题。
- Windows Flutter Debug 引擎构建成功，`kiyori_ffi.dll` 随 Native Assets 安装。
- 真实 Windows engine 报告 `work/cross_platform/windows_core_probe_tool_coordination_typed_actions_20261019.json`
  通过，`toolCoordinationPassed:true`、`mismatchRejected:true`，同时保留既有 SSE、Responses、提交确认
  和搜索/取消检查。
- 探针完成后已恢复普通 Windows runner；没有访问用户文件、数据库、设备或生产服务。

该切片只证明 Flutter 类型化 DTO→FRB→Rust 规则调用链和本地状态机投影；回执必须由宿主在唯一 Room/CAS
账本事务中持久化后才能驱动执行。AI 工具授权 UI、真实 handler、工作区权限、撤销/并发/取消与执行账本的
逐消费者接管仍未完成，继续保持 `verification_pending`。

## R2 代码搜索领域增量

本批从已有真实业务迁移：`tools/native_ripgrep` 退出，算法移入 `kiyori_search`，
JNI 仅做 DTO/错误转换，Dart 的异步 FFI 复用同一算法。Kotlin 自有路径为
`com.kiyori.platform.search.KiyoriNativeSearch`，库名为 `libkiyori_search_jni.so`；
JNI 导出与唯一生产消费者同步迁移，不保留旧库或第二搜索实现。

2026-10-19 追加 Flutter 类型化消费层：`packages/kiyori_bridge/lib/src/search.dart`
提供 `CodeSearchQuery`、`CodeSearchReport`、`CodeSearchMatch`、`CodeSearchCancellationHandle`
和 `CodeSearchPort`，将生成的 FRB DTO 隔离在端口内部。真实 Windows engine probe 已改用该端口
验证普通搜索、缺失文件错误、启动前取消和读取中取消；Rust 搜索算法、路径授权和取消信号 owner
均保持不变，端口不缓存文件内容、不创建工作区或权限状态。最新报告为
`work/cross_platform/windows_core_probe_r2_search_typed_20261019b.json`，探针后恢复普通 runner。

- [x] 全文件 `lines`/`matches` 缓存改为有界前文环与输出预览，完整匹配计数保持。
- [x] 文件打开/读取错误明确返回，不能通过二进制过滤吞掉。
- [x] literal 参数真正进入 matcher；JNI 局部引用按 pattern frame 释放，panic 止于 ABI。
- [x] 根 workspace/lock、Gradle 输入、CI 范围/缓存与生成式 FFI 接线闭合。
- [x] 16 项 Rust 行为测试、真实 JVM JNI 8 场景与 21 项 CI 分流测试通过；Dart analyze 基础链通过。
- [x] JNI 模式数量/UTF-8 字节超限、Rust 合同扫描回归 2 项及 Native Assets 本地依赖输入闭合。
- [x] Dart 可取消搜索 API 与操作独享的 Rust 原子信号；启动前与读取中取消测试通过。
- [x] 取消 API 最终 Dart 分析与 Windows 真实 FFI 调用验证；报告 `searchCancellationPassed:true`。
- [x] 新 JNI Android 标准/混合 APK 打包、符号及完整产物验收；设备层仍独立待验证。
- [x] Windows 真实 Flutter 引擎调用共享搜索，以及错误协议/缺失文件拒绝。

2026-10-09 本机增量证据：架构 `PASS (phase=m03)`、正式准备 `PASS`，文档 564 文件零问题。
Windows 最新真实引擎报告为 `work/cross_platform/r2_search_final_windows_probe.json`；
同时验证启动前取消与已发起搜索取消，`sharedSearchPassed`/`searchCancellationPassed` 均为 `true`。
标准首次搜索 APK 完整构建 `BUILD SUCCESSFUL in 29m 11s`：576311203 bytes，SHA-256
`353c691f61abd34f9327539e2dfc910f36f7e06278089bce2b94864a317334ae`，68 个 ARM64 native 库。
包身份/Debug V2 证书、ELF/ZIP 16 KB、唯一 C++ runtime 与符号闭合通过；实际包包含新搜索库与
自有 Kotlin JNI 类，不含旧搜索库/类，导出符号已核对。此包不是取消代码加入后的最终收尾产物，
最终标准/混合构建与报告继续单列，不以本条冒充全部增量验收。

最新混合构建 `BUILD SUCCESSFUL in 9m 35s`，独立产物
`work/cross_platform/r2-search-cancel-hybrid-debug.apk`：618581748 bytes，SHA-256
`e1e2a11d2a44bf248832700b2f39341a904e06addee15549789bf7fae3e3d945`。
71 个 ARM64 native 库、Flutter/FFI 资产、新搜索 JNI 及旧类/库退出、身份/Debug V2 证书、
ELF/ZIP 16 KB 和 C++ runtime/符号闭合通过。

最终标准完整构建 `BUILD SUCCESSFUL in 4m 37s`，239 个任务；默认产物恢复为原生入口的
`apps/android/build/outputs/apk/debug/app-debug.apk`：576710661 bytes，SHA-256
`98c7d9d1cae98f3fa1b57c4cd0bf32cb99a7a84b8d2f9bb50cc7f261800b1dd1`。
68 个 ARM64 native 库、身份/Debug V2 证书、ELF/ZIP 16 KB、C++ 唯一 runtime/符号闭合、
新搜索 JNI 与旧搜索类/库退出均通过。默认包不含 Flutter 引擎或基础探针资产；
Windows 最终真实引擎验证通过后已重新构建普通入口。无新增阻塞，未提交或推送。

资源授权与 Linux 路径映射仍属原文件 owner；此批算法迁移不代表 Flutter 的 FileAccessPort
或全部 R2 能力已接管。短预览是原搜索摘要合同，超限请求与超长行明确失败，不截断原文件。
结构快照仅按已核对的 JNI/loadLibrary/生成库名精确迁移；其他持久化、AIDL 与组件身份保持。

## R2 人工授权文件端口增量

目标为 Android 与 Windows 共用类型化 FileAccessPort；本批先实现 Android 系统授权资源与
真实完整读取，并已实现 Windows 系统选择器/只读句柄。原 Android 产品 UI、工具权限设置和文件
工作区 owner 不变；内部混合页只有人工点击才启动选择器。现有 `AIToolHandler.executeTool`
不内含权限批准，因此桥不能直接将它当作已授权入口。

- [x] Dart 独立 binding、请求/资源归属、严格响应与释放/关闭协议。
- [x] Android SAF 人工选择、content URI 实际读取与撤销/失败转换；禁止 URI 当本机路径。
- [x] 自有有界 UTF-8 reader 与原文件管理器共用；零字节无进展输入拒绝。
- [x] Activity 回调身份不复用，saved state 仅保存计数，防止旧回调落到新资源绑定。
- [x] Dart 负路径测试与共享本地 reader/回调身份 JVM 行为测试。
- [x] 新 Android 混合完整构建与标准 APK 串行恢复、产物审计。
- [ ] 系统选择器取消、真实 provider 撤销、关闭与重建现场，保持 `verification_pending`。
- [x] Windows 文件选择与实际文件端口代码，独立偏移/有界读取、取消及 stale binding。
- [x] Windows 真实 Win32 reader 与 Flutter engine 协议测试，恢复普通 runner。
- [ ] Windows 系统选择器取消/关闭/真实人工选文件现场，保持 `verification_pending`。
- [ ] AI/工具授权执行及工作区接管。

本批 Android JVM 验证：2026-10-09 `KiyoriUtf8DocumentReaderTest` 5、
`KiyoriFilePickerRequestsTest` 3、原 `LocalTextDocumentTest` 8 全部零失败。
共享 Dart 平台测试最新 18 个通过，Windows 普通 runner 构建退出零；
系统选择器现场与实际 provider 撤销/重建仍待验证。
修复满载读取时 release 被拒绝、provider cancel/Activity 清理异常阻止后续句柄释放，
并在异步 metadata 发布时重新核对资源数；失败明确 `cleanup_failed`，不吞掉清理问题。
Android 跨 Activity 共享 32 个真实 IO 容量；取消但 provider 未退出的任务继续占用容量，
避免旧绑定退出时请求表为空却仍可无限累积阻塞读取。

2026-10-09 Windows Win32 reader 13 场景通过：BOM/Unicode/CRLF、并发与重复读取、
空文档、严格编码/NUL、准确大小边界、不返回截断正文、取消及并发 writer 拒绝、
网络/缺失路径/目录拒绝。真实 Flutter 首帧 channel 验证协议/任意路径拒绝、8 binding 限额、
旧代际/未选择资源拒绝与关闭后重新绑定；报告明确 `pickerExercised=false`，
不把这些证据写为系统选择器现场通过。
平台 Dart 18 tests 通过，定向分析为 `No issues found!`；正式准备 `PASS`，文档 564 文件零问题。
架构 `PASS (phase=m03)`，未放宽持久化/Manifest/关键接口快照。
Windows idle 不启动完成轮询定时器；仅在实际读取期间维持 20ms 主线程完成发布。

首次最新混合完整构建 `BUILD SUCCESSFUL in 6m 43s`，292 tasks；71 SO/16 KB/单 C++
及符号闭合均通过，身份 `com.kiyori/45/0.1.0`、Debug V2 signer 与基线一致。
该包 633911716 bytes，SHA-256 `50f278321a9b9fb77a59485de28398554269dcfbfa825211096066e0fe01ad50`。
标准完整构建随后 `BUILD SUCCESSFUL in 9m 39s`，239 tasks；68 SO/16 KB/签名与符号闭合通过。
后续追加实际 IO 容量后已启动最终串行混合构建→审计→标准恢复→审计；最终证据随后回填，
不能以上述首包冒充容量追加后的最终混合产物。
容量版本混合包 `BUILD SUCCESSFUL in 7m 19s`，292 tasks，618648977 bytes；
SHA-256 `ccb366a0fbf625ffa703fa1f4ca4f224d4df4754b3c0fb2b9d2a541d9d4f5b88`，
同身份与 signer、71 SO、16 KB ELF/ZIP、单 C++ 和符号闭合通过。
此包在后续 `deny_tool` 修复写入前捕获 Kotlin 输入；权限修复的最终测试/包证据另行记录。

后续批准链调查发现原 `ToolExecutionManager` 在 `rawText.contains("deny_tool")` 时
跳过权限 owner 并记录 granted=true；任意模型正文或含同名词的文件参数可触发，
源码无其他合法消费者。已移除此旁路，普通调用始终走实际 ALLOW/ASK/FORBID；
新增模型正文/文件名、解析后代理目标、无效代理参数、失败/取消、CLI 明确暴露五项回归测试；
直接验证生产批准分支，避免只测试另一个旁路 helper。定向 JVM 回归与标准 APK 构建
`BUILD SUCCESSFUL in 4m 13s`，245 tasks；测试 XML 与最终包审计已生成，具体数值见最终证据。
保留 CLI 公共工具及代理真实目标检查的既有合同，不改变产品 UI。
实际 XML：新批准回归 5、原执行管理器 3，全部零失败/错误/跳过。标准包 579341273 bytes，
SHA-256 `559276072ca437745d7a16a7cda8e6e7864a10ce336338b446e619e5885a5191`；
68 SO、16 KB、单 C++/符号闭合、同身份/Debug V2 signer 审计通过。
权限修复后最终混合→标准恢复链已结束成功：最新混合 618746362 bytes，SHA-256
`f5304269fb9632f6819da7d9ababea4d47a0b63a9ecb932026f1bd50c287db53`；
最新标准 579341273 bytes，SHA-256 `7c99d2a756513dd7e71e1e8004e8c772136ab0b3f1d268b6d8031eca093718f6`。
两包身份/Debug V2 signer 相同；71/68 SO、16 KB ELF/ZIP、单 C++ owner 与符号闭合通过。
权限最终架构 `PASS (phase=m03)`；标准最后构建 6m57s/239tasks。
以上是文件/批准批次证据，后续终端 runner/桥接增量另列，不将其混为已验收终端产物。
权限 Overlay 后续源码审阅同时修复迟到回调转交问题：弹窗及拒绝分支现在捕获本次
`permissionCallback`，复用已有引用身份检查；不经通用函数读取新请求 callback。
UI 不变，真实弹窗取消/迟到现场仍为 `verification_pending`。

回滚点为此前已保存搜索增量包与 main 基线；本批仅调整本地reader到共享函数，不改变保存/
另存合同。验证定向包含原 `LocalTextDocumentTest`，混合构建编译真实Android桥，随后恢复
标准完整APK。无MuMu，设备现场缺项不阻断Dart/原生代码与Windows独立开发。

## R2 终端命令生命周期增量

终端真实能力接入前复核原执行器，发现原 `collectTerminalCommand` 仅在 deadline 超时时
调用 `cancelCommand`；取消调用方或 chunk 消费者失败只关闭事件收集，可能留下真实命令运行。
现已提取 `TerminalCommandRunner`，原非流式与流式工具立即委派相同 runner，不建立第二终端。
后续 Flutter 端口复用同一操作生命周期，而不另写超时/取消实现。

- [x] 原 `Terminal`/TerminalManager 保持唯一 session、PTY、真实命令与恢复 owner。
- [x] 精确 session/command 事件过滤，完成后停止，原有有界输出/截断标识保持。
- [x] caller cancellation/consumer failure/source failure 收束真实命令；首错与清理失败可观察。
- [x] 普通与 streaming 工具不吞 CancellationException；deadline/generation/context 语义保持。
- [x] 新 runner 八项 JVM 行为测试与原输出/timeout 回归。
- [x] Flutter 类型化终端端口、绑定/授权/代际、真实操作与取消消费代码接入。
- [x] 完整混合/标准 APK 构建与产物审计。
- [ ] 现场终端/SSH 取消，保持 `verification_pending`。

测试通过受控真实 Flow 模拟 owner 的排队/输出/完成，覆盖立即完成、外部取消、deadline、
首错及清理异常、消费者失败、shell generation 变化；不把这种 JVM 测试当作真实 PTY 验收。
本增量不修改 terminal 子模块或持久化协议，不更改原终端 UI。
原 Toolbox/Computer 人工入口只将已取得的 manager 注册给同一个薄外观，桥列举不构造 manager。
发现原 manager init 自动创建默认会话，已据此禁止桥为列举调用 getInstance；未注册明确失败。
Dart 平台既有 18 加终端 11 共 29 tests 分批通过，定向分析 `No issues found!`；
Android runner/request sequence/原输出回归与最终混合编译证据见本节下文。
首次 JVM 18 tests 中 3 项失败：两项断言误依赖协程栈恢复后 exception 的引用身份，
现改为检验完整原始因果链与 suppressed 清理失败；另一项生产“无完成提前结束”检查在首次
编译输入捕获后补入。构建未被绕过，最新输入的定向回归与完整混合构建重新运行。
第二次 18 tests 中 17 通过，剩余失败揭示协程恢复解包会丢失仅挂在恢复外层异常上的
suppressed 清理事实。生产 runner 现在同时保留同类型/同消息原始 cause 的清理事实，
测试继续验证原始因果链与取消异常；第三次定向回归结果见下文，未降低断言。
Windows 普通 runner 与正式准备已再次通过；真正终端适配仍限 Android，不声称 Windows PTY 完成。
第三次最新输入 JVM 18 tests 全通过：runner 8、原输出/timeout 8、请求序列 2，零失败/错误/跳过。
`BUILD SUCCESSFUL in 4m 46s`，298 tasks；javap 确认包含最新 onCompletion 参数，
并由 6:30:11 编译产物覆盖 6:28:56 源码，后写补充没有被遗漏。
混合包 `work/cross_platform/r2-terminal-hybrid-debug.apk`：618814729 bytes，SHA-256
`572bd29d965ec92f8b58a0160559080c665a2346a2423055b38c5839cf762556`。
同 `com.kiyori/45/0.1.0` 和 Debug V2 signer，71 SO、16 KB ELF/ZIP、单 C++ 与闭合通过；
DEX 中 runner/request sequence 存在，文件/终端 channel 仅在混合包存在。
标准 APK 串行恢复已通过：`BUILD SUCCESSFUL in 7m 28s`，239 tasks；
`work/cross_platform/r2-terminal-native-debug.apk` 为 579341273 bytes，SHA-256
`29fb5c096f6d3c0375f29b6438876f878d7a95240f65b6b72e72b39236992e9d`。
68 SO、16 KB ELF/ZIP、单 C++ 与符号闭合、身份/Debug V2 signer 均通过；
DEX 存在 runner/请求身份类，不含文件/终端混合 channel。现场仍 `verification_pending`。
本批 architecture `PASS (phase=m03)`、正式准备 PASS、文档 564 文件零问题，
Windows 普通 runner 构建零退出；无 terminal 子模块修改，无提交推送。

## R2 共享浏览器端口增量

本批实现 Dart `BrowserPort` 与 Android 实际会话引用，人工内部消费者先观察已有文档，
再提交 HTTP(S)/空白页导航。原产品页面不变，桥不创建、激活、关闭 WebSession 或 WebView，
也不读取 DOM、Cookie、凭据或持久化网页内容。Windows 浏览器引擎另行实现。

导航经原 `ToolPermissionSystem`，批准后重新核对绑定、资源、owner、WebView、文档 token
和原网络等待 generation；拒绝旧文档操作。返回导航已受理与随后的独立观察，不能把代理
等待或 `loadUrl` 返回当作网页完成。关闭桥只取消未提交操作；已受理导航继续由原 owner 管理。
回滚点为已保存的终端批次完整包和 main 基线，验证包含类型端口负路径、纯导航策略、
实际混合编译与标准完整 APK，必要现场继续单列。

- [x] 类型化会话/资源/文档引用、旧身份与重放拒绝代码。
- [x] 现有 owner 导航、权限批准及迟到结果失效代码。
- [x] 内部人工消费者和 Dart 定向边界验证。
- [x] 混合与标准完整 APK 串行构建及审计。
- [ ] 原 WebView、代理等待、批准取消/迟到现场，保持 `verification_pending`。

2026-10-09 浏览器 Dart 9 tests 和全部平台 38 tests 通过，定向 analyze 无问题；
Windows 普通 runner 构建退出零。架构 `PASS (phase=m03)`、文档 564 文件零问题，
未放宽旧快照。首次 JVM 导航策略 2/共享请求序列 2 全通过，
混合完整构建 `BUILD SUCCESSFUL in 8m 1s`，298 tasks；
首两次手动 Gradle 缺已有 Add-to-app opt-out/arm64 参数而明确失败，第三次补齐参数。
边界复核增加非法端口/IPv6 测试，Dart URI getter 的解析异常也统一拒绝；
补充后 Dart 9 tests/analyze 已通过；最新 JVM 4 tests 零失败/错误/跳过，
最终混合 `BUILD SUCCESSFUL in 2m 17s`，298 tasks。
`work/cross_platform/r2-browser-hybrid-debug.apk`：618936833 bytes，SHA-256
`1beb5720c6cc17d818c91eca8e50ba5d7f9dd3ad6722db4c8e62fd9bbe3a18d2`，
同 `com.kiyori/45/0.1.0` 与 Debug V2 signer、71 SO、16 KB ELF/ZIP、唯一 C++/符号闭合通过。
实际 DEX 包含文件/终端/浏览器 channel；标准完整 APK 串行恢复
`BUILD SUCCESSFUL in 6m 51s`，239 tasks。
`work/cross_platform/r2-browser-native-debug.apk`：579341273 bytes，SHA-256
`9ad33109548cf3f75cf2a722fa4b41830723da8a1baa84d041854f408ddc300a`。
同身份/Debug V2 signer，68 SO、16 KB ELF/ZIP、唯一 C++/符号闭合通过；
默认包不含三种混合 channel 或 Flutter 基础页。最终 Windows 普通 runner 再构建已退出零。
不把 Dart 模拟 messenger 当作真实 WebView 现场，无提交推送、无 MuMu。

## R2 AI 执行账本取消边界增量

已定位两处进入自有核心前需要修复的原生生命周期：`ToolExecutionManager.executeTool`
在异常路径使用当前已取消协程写失败账本，且该写入失败会覆盖原错误、阻止异常审计；
`ProviderExecutionRepository.claimToolInvocation` 的 markRunning/getInvocation 分离，
存在数据库已领取而调用方未取得 identity 的取消窗口。
本批已写 `ToolExecutionLifecycle` 并由生产执行器委派：领取在有界 NonCancellable 内把
结果交给原 ledgerIdentity 后传播父取消；失败账本和审计各有 10 秒有界收尾，彼此失败
不阻止尝试，原错误与 suppressed 清理事实保留。领取 CAS/身份读取进入同一 Room 事务，
工具主动 CancellationException 不转为 Flow 正常失败结果。
当前代码已通过定向回归与首次标准完整包；混合/标准最终串行链继续验收，现场独立待验证。

首次定向 13 tests 中 12 通过，1 项失败为测试对 suppressed 异常使用引用列表相等；
协程栈恢复会复制异常但保留原 cause。现检查每项的类型/消息、完整原始 cause 身份和顺序，
不关闭栈恢复、不删断言；补入生产主动取消回归后 14 tests 与标准完整包重新串行验收。

实现须先用受控挂起复现，再让领取/结果交接及失败持久化拥有明确的有界收尾；
保留原错误和独立清理错误，审计失败不能跳过账本也不能覆盖原因果链。
现有 RUNNING/FAILED 仍禁止重放，取消不能证明外部副作用已撤销；不改变持久化 schema、
不复位 PENDING、不创建新账本或第二审计 owner。修复后再向 Rust 自有执行协议迁移。

- [x] 领取副作用与身份交接的取消回归和真实生产接线。
- [x] 有界失败/取消收尾、独立账本/审计错误与原异常保留。
- [x] 定向测试、架构不变量及首次标准完整 APK。
- [x] 最终混合/标准串行构建与产物审计。
- [ ] Room 真实取消/事务/进程终止现场，保持 `verification_pending`。
- [ ] Rust 执行协议与原账本逐消费者迁移，独立于本轮浏览器人工端口。

2026-10-09 最新 JVM 14 tests 全通过：生命周期 5、主动工具取消 1、批准 5、原执行器 3，
零失败/错误/跳过。标准完整 `BUILD SUCCESSFUL in 3m 45s`，245 tasks；
首次标准包 581350118 bytes，SHA-256
`6bb149e5ecdbb8eaa4bcac1211d29f1209558be3bde0c6bbbe834f0bf61b6f02`，
同身份/Debug V2 signer、68 SO、16 KB ELF/ZIP、单 C++/符号闭合通过，默认不含混合 channel。
本批 architecture `PASS (phase=m03)`、文档 564 零问题；未放宽关键快照。
最终混合 `BUILD SUCCESSFUL in 8m`，292 tasks；
`work/cross_platform/r2-tool-lifecycle-hybrid-debug.apk` 为 618920923 bytes，SHA-256
`380ed7f896e0456c98a03edfcf86ecfc6743c4a35ffeb79ee569c7d59f6efa44`。
身份/Debug V2 signer、71 SO、16 KB ELF/ZIP、单 C++/符号闭合通过，实际三个 channel 存在。
标准恢复 `BUILD SUCCESSFUL in 6m 59s`，239 tasks，串行链退出零。
`work/cross_platform/r2-tool-lifecycle-native-debug.apk`：578715528 bytes，SHA-256
`2f575c7f6a7962ac2dea5fedfdea63bb275d4ca69d8805202a9d090a23e3ffd8`。
同身份/Debug V2 signer、68 SO、16 KB ELF/ZIP、单 C++/符号闭合通过；默认包
不含 Flutter 基础页及三种混合 channel。该最终标准包替代首次标准构建证据用于本批收尾。
未提交推送、未用 MuMu，真实 Room/进程终止现场继续单列待验证。

## R2 Windows 可见 ConPTY 增量

本批为 Windows 实现真实可见交互会话。原生 adapter 持有 HPCON、进程树、管道、尺寸和退出，
Dart 端口只持有绑定/资源引用，Flutter VT 模拟器只投影屏幕；原 Android UI/终端 owner 不变。
新增独立交互端口而不冒充已有命令 `TerminalPort`：Enter/按键/Ctrl-C 为真实输入，不能由
送入文本推断命令退出、取消成功或 shell 上下文保存。AI 执行与 SSH 后续复用此 owner 再接账本。

原生采用 ConPTY，同步 ConPTY 端与宿主可取消 overlapped 管道分离；读输出、写输入、
Resize/关闭都不阻塞 Flutter 主线程。输出有界背压、序号和严格增量 UTF-8；关闭明确撤销
消费者并收束会话/进程树，已受理输入不自动重试。不自动启动 shell，内部页人工创建后显示
真实终端；仅新增 Windows 验证入口，不替换原产品界面。

依赖选择：`xterm` 4.0.0 的 VT 解析/终端渲染用于真正屏幕，固定版本及 pub lock；
避免自行写不完整 ANSI 文本过滤器。依据 [ConPTY](https://learn.microsoft.com/en-us/windows/console/creating-a-pseudoconsole-session)
和 [xterm](https://pub.dev/packages/xterm/versions)，本机工具链保持 toolchains.json。
回滚点为已保存 AI 生命周期两包与 main；验收覆盖真实 ConPTY Unicode/输入/尺寸/退出/
满载关闭/进程树，以及 Dart stale/编码/序号、Windows engine 和标准 APK。

- [x] ConPTY 真实资源 owner 与读写/关闭/进程树代码及实际 API 回归。
- [x] 类型化交互端口、真实 VT 视图与生命周期消费。
- [x] Windows 普通 runner/真实引擎验证与 Android 完整标准包。
- [ ] 人工输入法、键盘/复制/窗口尺寸、终端输出可见现场，保持 `verification_pending`。
- [ ] Windows AI 命令批准/执行账本/取消协议与 SSH 接管。

2026-10-09 本机验证：平台 Dart 45 个测试全部通过，其中新增 PTY 7 个，定向 analyze 无问题。
真实 ConPTY 测试覆盖 Unicode/resize/exit、子进程句柄实际退出、满载/并发读写与关闭；
真实 Flutter engine 报告 `work/cross_platform/windows_pty_probe_final.json` 全部通过，
随后恢复普通 runner。修复继承宿主标准句柄导致输出偏离 ConPTY、timer 身份、输入抢锁乱序、
Job active=0 早于实际退出、关闭绑定过早回复及 pending cleanup 绕过容量问题。
最新混合完整构建 7m57s/292 tasks，包保存在 `work/cross_platform/r2-pty-hybrid-debug.apk`，
身份/原 Debug V2 signer、71 SO 的 ELF/ZIP 16 KB 与唯一 C++ 符号闭合通过。
标准原生完整包 4m31s/239 tasks 已通过，`work/cross_platform/r2-pty-native-debug.apk`
为 578715528 bytes，SHA-256 `b992414687f91b0a19d5d898a28455766b343eea856155f52b68f46fa4298e28`；
混合包 619430995 bytes，SHA-256 `bb85e467d269d676191f1d3dd29a9b62f5d11da99fe6fb43612379631d7fce92`。
两包同 `com.kiyori/45/0.1.0` 与原 V2 signer，标准包 68 SO/不含 Flutter，16 KB 与 C++ 闭合均通过。
架构 PASS m03、正式准备 PASS；文档 564/0。未进行 MuMu/设备现场。
