# Android 专注与 Flutter 多平台退役

## 2026-12-27 本地整合静态审计候选

从 `13230c23e` 创建独立工作树。先校验终端固定输入与定向选测，再分批检查凭据草稿、日志、
取消、输入钩子、中转语音、账号、网络、阅读与扩展分发。每个候选保留来源，修正独立记录。
若验证失败，按依赖逆序撤回对应候选及修正。主工作树进行中的 UI 和终端变更不参与。

验收按原报告的发现与验证编号跟踪，覆盖本地冷检出、宿主与阅读器定向测试、扩展预构建、
文档检查、串行 Debug 构建和 APK 核验。远端工作流、设备与真实账号等未覆盖环节保持
`verification_pending`。本轮仅在本地整合分支开展。

## 2026-12-27 终端固定输入与正式准备顺序

W001 候选在 PR 和 Android Build 的原检出树中先核准并准备终端 gitlink，再运行正式准备检查。
主机需分别验证空目录检出、错误来源及对象、无法获取对象、两项必需源码缺失和 PR 汇总。
保留双父核验、ARCH014 与独立新鲜克隆检查。状态为 `verification_pending`，本轮未执行工作流或构建。

## 2026-12-26 Wave 1 构建与测试提速

- 起点为隔离工作树 `codex/wave1-build-test-speed` 的 `68fc7760d`。先记录两个模块全量 XML、墙钟及 Gradle profile，再按实际共享状态处理阅读分池和主应用夹具，最后验证路径路由及 APK 布局。
- 风险是热进程状态残留、分池遗漏和误判 ZIP 对齐填充。比对用例身份、失败和跳过集合，串行执行两个模块全量单测、Python 定向测试及 Debug 构建。只读分析 APK，不改签名或版本。回滚点为起点提交对应文件，保留其他工作。
- 基线来自本工作树同日 `--profile` 运行，复测使用 `--no-daemon --console=plain`。墙钟覆盖 Gradle 启停、编译和测试，缓存状态与失败路径有差异，不能将全部差值归因于分池。去重按 XML 套件名和用例名核对。
- `:reader:testDebugUnitTest` 从 407.4187783 s（2 失败）到 231.3259659 s（0 失败、0 错误）。原来热池 324 套、逐类进程 148 套；现在热池 430 套 2,613 例、隔离池 42 套 285 例，合计 472 套 2,898 例。两池零重叠，用例身份完全一致，保留原 1 个跳过。按需隔离全局 DI、调度器及常驻状态，修复 Locale 泄漏，更新外观与滚动夹具。
- 主应用两个历史串扰点在 `1bb64203f` 已采用内存偏好流、共享的内存模型配置和日志开关复原。首轮四进程定向运行 16 套 102 例，点名的 9 例全部通过。剩余 2 个失败暴露出 Pager 预加载的同名星期与搜索输入框抢占清空键边缘点击，分别按筛选行限定语义和预留实际 48dp 热区。
- `:app:testDebugUnitTest` 基线 409.3421128 s（20 失败），修复后 353.0291462 s。Windows 裸星号在启动器展开成路径，复测改用覆盖全部已核对包名的 `--tests "com.*" --profile`，耗时 305.4127498 s。两轮均 4 路并行、每 250 类回收，1,186 套 7,565 例，7,551 通过、原 14 跳过、0 失败、0 错误。基线仅 1 个角色头像用例按 ACCOUNT 语义改名，复测两轮用例完全相同。两个点名套件两轮均 9/9 通过。
- App 的 Gradle 测试任务在两次 profile 中分别为 228.93 s 和 229.11 s。番剧子页独立挂载后全套从 67.487 s 到 64.235 / 60.699 s；重试夹具用协程测试时钟，从 14.113 s 到 8.393 / 9.823 s。浏览器复用位图，手绘软件帧显式使用非实时玻璃；硬件渲染未验收。同步当前 UI 契约，液态玻璃页改用已有共用滑块，保留控件门禁。
- [定向回归及 APK 空洞定位](../../../tools/android/README.md#本地定向回归)的 Python 回归 17 项通过，PR 范围与 APK 审计回归 39 项通过。两份工作流本地 YAML 解析通过，远端未运行。
- 串行 `:app:assembleDebug` 通过，墙钟 481.6028662 s。接力前打包中断，无完整耗时基线。实包 `com.kiyori / 0.1.0 / 1 / arm64-v8a`，547,202,106 字节，SHA-256 `a1772c5e2ceaaf956248113c59beb5cea8a3d2cfb76d9177c20c33e54039d699`。空隙 0 字节，签名块 4,096 字节，按固定证书摘要执行 `audit_android.py` 通过，V2、16 KB 对齐和 90 个原生库均已核对。未执行设备验收。

## 2026-12-15 终端环境配置失败修复

- 现场：终端可进入，但 PNPM 12 + TypeScript 7、OpenJDK 25 LTS 显示需要配置，点击配置仍失败；终端反复报 `/proc/sys/kernel/random/{uuid,boot_id}` 缺失，Rust 安装器报 `no /proc/self/exe available`。这是 [终端专项](../code_runner_terminal_toolchain/index.md#终端环境配置与-procfs-兼容2026-12-15-晚间) 的 procfs 与 PRoot 兼容问题，不是 PNPM/Java 本身损坏。
- 修复：随包 PROOT 与 loader 升级到 Termux 上游 `5.1.107.105`，补齐 `libkiyori_talloc.so` / `libkiyori_shmem.so`、`$ORIGIN` RUNPATH 与 PROOT 进程依赖路径；当 Ubuntu 升级带来 systemd OSC 3008 提示符钩子时，仅在 guest 挂载表用 `/dev/null` 遮住该脚本，不修改 rootfs 文件、不伪造随机数据。可见 PTY、隐藏执行器与探针共用同一运行时。
- 验证：终端测试 101 项通过；WSL 上用最新 PRoot 验证 TypeScript 7、OpenJDK 25、真实 rustup-init 的 `/proc/self/exe` 路径与遮罩前后提示符（uuid/boot_id 报错 6→0）；MuMu Android 15 上原生 x86_64 PRoot 用 `-b /proc` 实测自路径、stat 与随机 uuid 可读，去掉绑定即缺失；串行构建 Debug APK 通过，实包审计 90 个原生库、16 KB 对齐、V2 签名通过。完整 ARM64 应用终端仍因 Houdini/Scudo 环境崩溃不可作为验收证据。
- 剩余：原设备需更新后打开新本地会话，重新检查并安装上述工具；WSL/模拟器证据不等于原设备现场通过，保持 `verification_pending`。

## 2026-12-15 近期提交回归审计与终端交付

- 目标与基线：审计父仓 `762eb8134` 之前多轮代码提交及终端子模块 `7dce969`，先修复用户反馈的“终端准备失败”，再处理审计确认的其他回归。起点工作区含前序未提交的终端启动、工具链、绘制修复及两份文档，均先复核后保留或修正。
- 范围：终端启动链与脚本组装、PRoot 绑定、环境配置；工作区环境/提供者/受管根与默认目录保存；浏览器后台截图与 resize；AI 历史推理与流式 token 估算；对应回归测试与权威契约。不改版本、依赖、Room schema、rootfs 或设备数据，不启用 Actions。

### 修复结果

- 终端：恢复 PRoot 逐项组合探测，保留设备与进程视图，移除 procfs/PID 登录门槛；`/proc/self/fd*` 不绑定 tracer 描述符；完整登录模板先 `trimIndent()` 再注入动态片段，修复 heredoc 未终止阻断；启动脚本写入后 `force(true)` 再原子替换；安装器按运行架构请求 pnpm/TypeScript 原生包，独立运行 pnpm linker 并校验命令真实退出；刷新后只保留仍可配置的选择。实现和证据见[终端专项](../code_runner_terminal_toolchain/index.md#ubuntu-进程视图与原生工具链2026-12-15)。
- 工作区：删除未接入任何消费端的独立 `ssh`/`remote` 工作区环境，历史值归一到 `linux`，界面不再提供“远程 SSH”假入口；恢复工作区命令对实际终端 provider 与文件 provider 同一实例的校验；重命名和未绑定清理统一使用私有根、旧默认根和当前 Android 产物根的受管根集合；默认目录双写先校验后持久化并尽力回滚，失败不再报同步成功；`.kiyori` 加入默认排除。契约见[扩展与工作区](../../doc-src/contracts/extensions_workspace.md)。
- 浏览器：修复 Android 8–13 后台软件截图对已滚动 WebView 再次平移滚动量导致的裁切错误；`browser:resize` 从主线程同步包装的异常链中还原 `IllegalStateException` 诊断。契约见[浏览器](../../doc-src/contracts/browser.md)。
- AI：通用 OpenAI-compatible DeepSeek 别名仅在当前活跃回合回放 `reasoning_content`，历史回合与空推理不再写入；隐藏推理边界只按可见正文判断；没有真实 usage 的流式工具调用不重复累计 JSON 参数与重建 XML 的估算 token。契约见[AI 请求与执行](../../doc-src/contracts/ai_execution.md)。

### 验证与边界

- 终端最终套件 101 项通过、0 跳过；真实环境安装冒烟 3 项通过（Node、npm、pnpm、TypeScript 安装/修复/全局与项目编译）；`terminal-proc` 对最终包 DEX 在空、陈旧、正常 procfs 下验证交互、隐藏 stdin 与 SSH 标记九组场景通过。
- 父仓定向回归 131 项通过；受影响包的扩展回归 1183 项通过、仅 2 项需外部实服务的可选测试跳过、0 失败/错误；末次空推理保护改动后复测 Relay/Reasoning/Deepseek 相关 44 项通过。
- 最终串行 `:terminal:assembleDebug`、`:app:assembleDebug` 通过；APK `574051592` bytes、SHA-256 `f51d049031ea8109b0938a58831c1fa5c636001d348d034065d70cf187cc6164`，v2 证书摘要与固定锚点一致，`audit_android.py` 实包审计通过；`git diff --check`、文档检查与正式准备检查通过。
- 真机、真实 SSH、API 34+ 后台 `PixelCopy`、API 26–33 WebView 像素、实际 DeepSeek 网关与远端 CI 均未执行，保持 `verification_pending`。本机未连接设备，未操作设备或生产服务。
- 审计另确认一项需独立架构改造的风险：同一缓存 `AIService` 在 `maxConcurrentRequests > 0` 时允许多流并发，但 provider 的输出 token/usage 快照、`cancelStreaming()` 仍是实例级共享；本轮未冒险改写该请求级所有权，后续应将会话句柄与用量改为按请求隔离，再补双流并发回归。本轮所有静态检查、JUnit 与包内脚本证据不等同于该现场及并发矩阵验收。

## 2026-12-11 内置示例删除与启动优化

- 目标：核对报告 `a74c9fe4-f3e3-42d5-9884-55efa4fcc043` 的外键删除失败与崩溃，确保内置示例在全新题库和外部导入题库中均可删除。
- 基线：`main / a012c0eafeb763b69216e97f6c11b6bae67cfadb`，起始工作区干净；基线已包含下节的删除顺序修复及单题集删除异常处理。
- 范围与计划：复用现有生产修复，补齐真实 SQLite 两种 schema 的示例加载、目录删除、单题集删除、重开及外键完整性回归；确认原有题集完整保留，然后串行执行题库 JVM 套件与 Debug 构建并核验 APK。
- 风险与回滚：不变更 schema 或设备数据；启动顺序、UI 状态与测试以本轮基线为代码回滚点。本轮不提交、不推送、不操作设备。
- 删除验证：题库 JVM 套件 20 项通过（新增两项内置示例回归），0 失败/错误/跳过；第一轮串行 Debug 构建通过。
- 追加目标：修复首次启动先显示空库引导、数秒后才出现已导入目录的问题。目录先于全库统计与索引状态发布，全文索引按需探测，重复初始化合并；加载、失败与真实空库分别展示。
- 追加影响：`QuestionBankWorkspace`、`QuestionBankDatabase`、`QuestionBankLibraryTab` 及领域合同；不新增磁盘缓存或 schema，不更改题库内容。验证目录发布顺序、重复初始化、错误重试、目录导航及搜索兼容，最终再串行构建并核验 APK。
- 最终验证：`:app:testDebugUnitTest --tests 'com.kiyori.feature.toolbox.screens.questionbank.QuestionBankCoreAndToolsTest' --no-daemon --console=plain` 共 23 项，0 失败/错误/跳过。受控阻塞统计时目录已发布，10 次重复初始化仅一轮统计，晚到概览未覆盖目录导航；加载失败重试、真实空库及延迟 FTS 探测通过。
- 最终交付：串行 `:app:assembleDebug --no-daemon --console=plain` 成功；`export_android.py` 与 `audit_android.py` 核验 `com.kiyori / 0.1.0 / 1 / arm64-v8a`、签名、16 KB 对齐与运行时打包通过。标准 APK 大小 `701870565` 字节，SHA-256 `a2d714179be84e95895ad7c4026c58656f9396d52eb8ff96caae81e99075d43f`。
- 文档与差异：`check_documentation.py --base a012c0eafeb763b69216e97f6c11b6bae67cfadb` 检查 630 文件、0 问题；`git diff --check` 通过。
- 状态：实现与本地验证完成；未安装设备，报告对应现场及 HONOR 大库冷启动耗时保持 `verification_pending`。本轮未提交、未推送。

## 2026-12-11 Shell 崩溃与题库删除修复

- 目标与范围：修复报告 `9e83b60c-a174-457a-9dd8-38de61527bf5` 对应的流关闭竞争，以及题库删除外部 SQLite 数据时的外键错误；主动检查同一调用链的资源与界面状态一致性。
- 基线：`main / df4a9233bfeaae25289a75625d138001cba4390e`，起始工作区干净。本轮授权代码、测试、契约及记录变更提交推送，不操作设备或生产服务。
- 实现：共享 Shell 读取器保留取消与真实 I/O 失败的区别；Shizuku 监控结构化拥有双管道与进程、排空 stderr、序列化启停；UI 调试器清理不再向已取消 scope 投递。
- 题库：显式按外键依赖清理来源、原题和孤立规范题的版本/题图/冲突，保留共享题与独立学习库；孤立题检查限定在本次来源涉及的候选集合，目录/搜索/练习投影同步失效。
- 验证计划：严格 NO ACTION 外键的真实 SQLite 导入库、删除失败回滚重试、共享题与个人记录保留、取消中 I/O 竞争、双读者停止顺序及晚到启动；定向 JVM 回归后串行 Debug APK 构建并核验实际包。
- 风险与回滚：不迁移 schema、不禁用外键、不自动重试或降级；数据库写入失败由事务回滚，代码以基线为回滚点。设备真实停止/重启监控及原始题库复测保持 `verification_pending`。
- 当前状态：实现与本地验收完成，设备验收保持 `verification_pending`；实际提交与推送状态以 Git 引用为准。

| 2026-12-11 本轮验证 | 结果 |
| --- | --- |
| `:app:testDebugUnitTest` 定向四套件 | 34 项全部通过：题库 18、标准 Shell 9、Shizuku 命令 3、监控 4；0 失败、0 错误、0 跳过 |
| `:app:assembleDebug --no-daemon --console=plain` | 串行构建成功；唯一 launcher、脚本代理与播放器打包验证通过 |
| `tools/android/export_android.py` 与 `audit_android.py` | 实包身份 `com.kiyori / 0.1.0 / 1 / arm64-v8a`，V2 签名、16 KB 对齐与运行时审计通过；`deviceVerified=false` |
| 证书来源核对 | 首次使用未被 app 采用的默认 Debug 证书时审计拒绝通过；根据 `:app:signingReport` 独立读取实际 keystore 证书 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` 后核对通过，未修改签名配置 |
| 正式准备与文档 | `check_formal_readiness.py --require-main` 通过；`check_documentation.py --base df4a9233bfeaae25289a75625d138001cba4390e` 检查 630 个文件、0 问题；`git diff --check` 通过 |

标准产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，本轮构建大小 `701870565` 字节，
SHA-256 为 `c3b3962f8e053a1172435fa408727ce35dc3b9d5f4d5294fced296633f9a8fff`。
原生编译中的第三方警告不影响本轮构建通过；未运行设备、生产或远端 CI 验收。

## 2026-12-02 Wave 3（核心大所有者并发/取消/流清理加固与 ARCH000 持久化门禁修复）

目标与边界：在 `main / af454ed315c621a24b10fe3963c7006b9a35c78d` 的 Wave 1/2 已复核工作区上，
仅加固 `ChatHistoryManager`、`MemoryRepository`、ToolPkg `PackageManager`，追加真实 JVM 回归，
为题库两处 `SQLiteDatabase.open*` 增加精确持久化提取器与登记。保护起点文件的 SHA-256，
共用检查器、单测和清单只增加本波所需内容，专项正文除顶部本节外保持原始字节。
不新增生产 Kotlin 文件，不改版本、依赖、终端子模块、根 README，不构建 APK、不提交、不推送。

计划与验收：先保存起点源码和架构报告，再审计所有捕获/流资源、实现取消与补偿边界，
以真实 Room/ObjectBox/临时目录回归并运行持久化正反例、正式准备、文档和差异检查。
风险与回滚：保留普通业务/IO 异常原有返回语义及文案；取消继续传播，已经开始的事实补偿
在不可取消上下文中完成，清理本身的取消继续抛出。回滚只撤销本波精确差异。

本轮精确实现：

- `ChatHistoryManager` 预加载、惰性共享 Flow、当前选择观察共用唯一 `managerScope`；
  `chatMutexes.computeIfAbsent` 保持同一 ID 的单一锁，不在删除时移除等待中的锁。
  宽泛捕获显式透传取消；分支/审计导入失败先补偿，再传播原异常，普通补偿失败保留 suppressed。
  JSON、长文本和 Markdown ZIP 使用同一底层流所有权及失败目标清理，逐层 `.use`；
  导入 reader/ZIP 包装链逐层闭合，并在聊天、条目、数据块和写入回调粒度检查取消。
- `MemoryRepository` 合并、批删和导入异常边界重抛取消；删除失败后的索引恢复不再吞取消，
  普通恢复失败附于原错误。记忆/链接导入循环检查当前 Job，原 ObjectBox 查询均保持 `.use`。
- `PackageManager` 加载/安装/协程刷新调用链的宽泛捕获和 `runCatching` 透传取消，
  初始化被取消时先完成共享 future；同步能力探测保持现有容错语义。
  ZIP 输出的底层流与缓冲包装分别 `.use`，资产输入/文件输出/解析器回调的流所有权均已核对。
- SQLite 提取器仅审阅 `SQLiteDatabase.openOrCreateDatabase` 与 `SQLiteDatabase.openDatabase`，
  首参数分别登记 `file` 与 `file.absolutePath`；Context 同名 API、其他未审阅 API 和导入别名
  仍拒绝，不改 `QuestionBankSqlite.kt`。同时核验并补登此前被 `ARCH000` 遮蔽的既有
  `KiyoriTtsRelayPreferences.kt`（`"kiyori_tts_relay"`），保留所有既有登记行（含 Wave 1 快捷工具 DataStore）。
- 协调收尾另修复 `ChatHistoryManager.exportChatHistoriesToDownloadsInternal` 冷启动直接读取惰性
  `chatHistoriesFlow.first()` 返回空列表的竞态，改为直接读取 Room 快照 `chatDao.getAllChats().first()`。

2026-12-02 验证结果：

- 指定 6 类 JVM 单测（`ChatHistoryManagerHardeningTest` 9、`MemoryRepositoryHardeningTest` 2、
  `PackageManagerHardeningTest` 2、`RustResponsesRoomToolIntegrationTest` 9、
  `PackageManagerRefreshLifecycleContractTest` 1、`PhoneAutomationRetirementTest` 1）共 **24 项通过**，
  失败/错误/跳过均为 0（`BUILD SUCCESSFUL in 5m 2s`）。
- Python 架构行为测试（SQLite 提取器 3 项 + 持久化扫描 4 项 + 平台日志 2 项）共 9 项通过；
  独立调用 `check_persistence_api_calls`、`check_m04b_shell_state_owner`、`check_m05b_platform_logging`
  均为 **0 错误**（全仓 `ARCH000` 持久化检查器错误从 1 归零）。
- 正式准备检查 PASS；文档检查 617 文件 0 问题；本地化检查 `errors=0 warnings=0`；`git diff --check` 通过。
- **协调收尾（本轮 Wave 1–3 汇总串行 Debug APK 与实包审计，2026-12-02）**：
  - 串行执行 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 4m 21s`，
    332 个任务（25 执行、307 up-to-date）；`verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、
    `verifyDebugPlayerRuntimePackaging` 全部通过。
  - 实际产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，
    大小 `691,072,954` 字节，SHA-256 为 `8ebc4c630ca8c52edcc900fa738d436686aeea703aac538bc1ebd4bee7c7ab5b`。
  - 使用固定 JDK 27（`D:\01_Environment\Toolchains\Java\jdk-27.0.1.0.2+1`）与独立可信证书锚点
    `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` 运行 `tools/android/audit_android.py` 通过：
    80 个 native 库全部 16 KB ELF/ZIP 对齐、V2 签名、搜索与运行时 JNI、C++ 闭合与内置无障碍契约均通过
    （`deviceVerified = false`，报告位于忽略的 `work/final-apk-audit-20261202-w123.json`）。
- 真机交互与视觉、真实 WebView/Ubuntu/MCP/覆盖升级保持 `verification_pending`。


## 2026-12-02 Wave 2（工具目录剩余 runBlocking 收口与取消边界加固）

基线为 `main / af454ed315c621a24b10fe3963c7006b9a35c78d`，在本轮 Wave 1 已复核工作区上追加。
保护起点的 22 个既有路径：除本专项顶部增加本节外，其余内容逐字节保留；
不新增生产 Kotlin 文件，不改架构清单、版本、依赖、终端子模块或根 README，
不构建 Debug APK、不提交、不推送。

计划与验收：为网页、六项终端、特权 Shell、十四项记忆及 MCP 保留携带工具运行上下文的
同步薄桥，挂起入口与注册路径继承收集者 Job；清理 WebView 取消竞态与 OCR Bitmap 所有权。
MCP 沿用锁外连接、registrationLock 内代际校验、在途计数与卸载重装互斥，以可取消的协程 Mutex
取代不能跨挂起点持有的线程锁。同步与挂起调用共用原递归 Map/List/null 参数转换。
风险与回滚：保留工具名、顺序、描述与默认验证语义，普通错误消息不变；
取消不得成为失败结果。回滚仅限本轮精确差异，Wave 1 不参与回退。

本轮精确变更：

- `StandardWebVisitTool` 提供 `invokeSuspend` 与原生挂起 Flow，`visit_web` 改为挂起注册；
  WebView/ComposeView/WindowManager 按单次请求持有资源，取消回调在投递创建前安装，完成与取消共用一次清理。
- `StandardTerminalCommandExecutor` 六项 `*Suspend` 与六项挂起注册落地，保留原同步方法与原流式工具；
  `prepareSshCommand` 使用 `KiyoriNetworkProxyManager.proxySelector` 挂起入口，避免路由等待中藏有阻塞桥。
- `StandardShellToolExecutor.invokeSuspend` 直接挂起执行并重抛取消，`execute_shell` 改为挂起注册。
- `MemoryQueryToolExecutor` 的全局空间解析及十四项分发挂起化，十五处宽泛异常边界均重抛取消；
  `MemoryLibraryPlugin` 十二项和 `SettingsAndAiToolRegistrations` 两项改为挂起注册。
- `StandardFileSystemTools` 移除四处媒体识别嵌套阻塞桥，OCR 解码和 `finally` 回收位于同一 IO 上下文；
  `OCRUtils.recognizeTextFromBitmap` 补齐取消重抛，避免取消被识别空结果掩盖。
- `MCPToolExecutor` 与 `MCPManager` 增加挂起入口，连接、激活检查、工具信息和调用均直接挂起；
  `MCPBridgeClient` 提取原有递归转换供同步/挂起共用，保持嵌套 Map/List/null、基础类型及非字符串键处理一致。
- 新增 `Wave2SuspendToolsCancellationTest`；适配 `MCPToolExecutorTest`、`MCPManagerTest`、
  `MemoryLibraryPluginTest` 的挂起边界。MCP 互斥等待测试接受协程桥的 `TIMED_WAITING`，保留并发与代际断言；
  取消断言核对协程栈恢复后的原始因果链。OCR 夹具初始化 ML Kit 上下文，实际执行图片解码及回收。

注册兼容：保留全部 181 个内建名和 12 个记忆插件名，共 193 项，0 缺失、0 新增、0 重复；
描述生成器与顺序不变。`visit_web` 沿用原注册层默认验证语义，参数检查仍由执行器完成。
同步桥均携带 `ToolExecutionManager.currentToolRuntimeContext()`。

| 目标文件 | 起点 runBlocking 调用数 | 收口后 |
| --- | ---: | ---: |
| StandardWebVisitTool.kt | 2 | 1 |
| StandardTerminalCommandExecutor.kt | 6 | 6 |
| StandardShellToolExecutor.kt | 1 | 1 |
| MemoryQueryToolExecutor.kt | 2 | 1 |
| StandardFileSystemTools.kt | 4 | 0 |
| MCPToolExecutor.kt（含 MCPManager） | 3 | 2 |
| 合计 | 18 | 11 |

以上按调用表达式计数，不含 import/标签；保留的 11 处全部属于同步兼容入口，挂起/注册路径不经过它们。
无未使用的 `runBlocking` import，无新增生产文件、`AppLogger` 引用或架构清单修改。

2026-12-02 JVM 验证：执行用户指定的六类及相关七类测试，使用
`:app:testDebugUnitTest --no-daemon --console=plain` 的十三项 `--tests` 过滤器。
命令退出码为 0，`BUILD SUCCESSFUL in 2m 30s`（257 tasks：2 executed / 255 up-to-date）。
最终 XML 合计 **149 tests / 0 failures / 0 errors / 0 skipped**：

| 测试类 | tests | failures | errors | skipped |
| --- | ---: | ---: | ---: | ---: |
| ToolExecutorTest | 11 | 0 | 0 | 0 |
| ProxyToolRegistrationsTest | 9 | 0 | 0 | 0 |
| MCPToolExecutorTest | 7 | 0 | 0 | 0 |
| CancellableHttpAndToolsTest | 24 | 0 | 0 | 0 |
| LinuxFileSystemToolsConsistencyTest | 26 | 0 | 0 | 0 |
| Wave2SuspendToolsCancellationTest | 23 | 0 | 0 | 0 |
| ToolRegistrationInventoryTest | 1 | 0 | 0 | 0 |
| MemoryLibraryPluginTest | 2 | 0 | 0 | 0 |
| MCPManagerTest | 15 | 0 | 0 | 0 |
| MCPBridgeClientTest | 14 | 0 | 0 | 0 |
| MCPBridgeConnectionTest | 4 | 0 | 0 | 0 |
| TerminalCommandRunnerTest | 8 | 0 | 0 | 0 |
| KiyoriNetworkProxyMatrixTest | 5 | 0 | 0 | 0 |

新用例包括真实 loopback 的响应头/正文阻塞取消、底层 OkHttp Call 取消与 1.5s 结束上限，
Shell 参数/普通异常/取消区分，六项终端校验和等待清理、SSH 路由等待取消，十四项记忆分发及文档块查询取消，
MCP connect/isActive/getTools/callTool 取消、互斥等待与代际隔离、同步/挂起参数等价，
OCR 正常/空结果/普通异常/等待取消/直接取消异常五条 Bitmap 回收路径。

本地证据位于 `work/wave2-tools-tests-final.log`、`work/wave2-tools-audit-final.log`、
`work/wave2-tools-formal.log`、`work/wave2-tools-documentation.log` 与
`work/wave2-tools-architecture-comparison-final.log`；工作记录不纳入提交。
正式准备检查 `check_formal_readiness.py --repository . --require-main` 为 PASS；
文档 `check_documentation.py --repository . --base af454ed315c621a24b10fe3963c7006b9a35c78d`
检查 617 个文件、0 个问题，`git diff --check` 通过。
Wave 1 的 21 个独立路径 SHA-256 与起点一致，共用 TODO 除顶部本节外原始字节不变。

架构全量检查仍报告 **387 项既有错误，Wave 2 新增 0 项**，不能记作全仓通过。
其中 383 项与保存的 Wave 1 报告一致；额外四项稳定标识/固定文件哈希诊断已用原检查器、
只读起点源码覆盖复现，确属起点已存在（未回退磁盘文件或改清单）。
真机 WebView 窗口生命周期/验证码交互、真实 Ubuntu/SSH 终端与真实 MCP 服务保持 `verification_pending`；
JVM 证据不代表这些现场验收。不构建 Debug APK、不提交、不推送。

## 2026-12-02 Wave 4（本轮 Wave 1）：负一屏快捷工具长按底部抽屉与“全部”管理页

目标与范围：保留默认 8 项的名称、顺序、图标、功能色与动作语义，在唯一
`MinusOneQuickToolsPreferences` 上实现显示清单、排序、配色与重置；增加长按底部抽屉、
“全部”管理页、13 个常用页面与设置入口及实时工具箱投影。本轮不构建 APK、不提交、不推送，
不改版本、依赖、终端子模块或根 README。

计划与验收：先实现偏好事务与稳定 ID 算法，再接入共享组件、管理页与来源导航，
最后执行指定 JVM 测试、定向架构、正式准备、文档、本地化和差异检查。
风险与回滚：不可见扩展不得丢槽，拖拽草稿不得覆盖并发增删，显式空清单不得重新插入默认项；
失败保留原持久化事实并显示错误。回滚只撤销本轮精确差异。

实现事实：

- 显示清单、顺序与颜色只归独立 DataStore `kiyori_minus_one_quick_tools`；首次缺键与显式 `[]`
  区分，重置原子移除两个键，读写与解码失败向 UI 传播并记录平台日志，取消继续重抛。
- 保留原 8 项顶层列表与旧单参数 UI 重载。长按抽屉支持打开、四种移动、配色、移除和管理；
  “全部”管理页支持搜索、按来源添加、开关、菜单及稳定 ID 拖拽，搜索期间禁用拖拽，松手一次落盘。
- Shell 从完整 `LocalAppNavigationModel.navigationEntries` 投影工具箱，页面不导入 toolbox 实现。
  `MINUS_ONE_QUICK_TOOLS` 子页与 `MINUS_ONE_PAGE` 设置来源保持来源返回；设置直达子页不插入设置首页，
  更深设置先逐级返回。工具箱 Router 入口保存原 Shell 快照，文档、音乐、阅读、图片生成委托既有 owner。

本轮验证（2026-12-02）：

- 指定五类加 `MinusOneQuickToolsNavigationTest` 的 `:app:testDebugUnitTest` 命令最终
  `BUILD SUCCESSFUL in 6m 38s`，257 个任务（10 执行、247 up-to-date）。逐份 XML 核对共 141 项，
  失败、错误、跳过均为 0：偏好 9、导航新增 6、壳状态 86、设置页 27、清理 5、顶栏布局 8。
  偏好测试使用真实临时 DataStore，并销毁实例后重新打开文件核对状态；长按测试验证无障碍语义动作，
  触屏长按、震动与实际拖拽仍需现场验收。首轮 6 个测试失败分别来自普通 JVM 的 Android rename
  宿主和长按触屏夹具，改为 Robolectric 磁盘宿主与语义动作验证后通过，未改生产存储以绕过失败。
- 日志检查三项 Python 行为测试通过；导航 policy 与语义设计四项行为测试通过。
  本轮只精确登记三个生产文件的 ownership、新 DataStore、共享适配器 logger consumer、
  Shell 状态指纹、新 Shell 导入与颜色/主题消费者，保留规则及其他基线快照。
- 最终全量架构命令退出 1：与 `work/arch-check-baseline.log` 均为 383 条报告，
  各规则数量相同，按规则与诊断身份比较为零新增（已有失配指纹的实际摘要随源码变化，单独保留原始输出）。
  定向 `check_ownership` 的 346 条报告全部属于基线；Shell owner、导航 policy、日志分别为 0 错误。
  全仓持久化扫描仍被题库 `QuestionBankSqlite.kt:52` 的既有 extractor 缺失阻塞，
  已核对该文件与起点逐字节一致；相同检查器限制到本轮 8 个生产源码后为 0 错误。
  AppShell 与语义设计各保留 1 条基线已有失配，没有修改无关旧快照来清除它们。
  完整日志与比较位于 `work/wave1-minus-one-architecture-full-final.log`、
  `work/wave1-minus-one-architecture-comparison-final.log` 和 `work/wave1-minus-one-architecture-final.log`。
- 正式准备检查通过；文档检查 617 个文件、0 问题；`git diff --check` 通过。
  原本地化命令缺少脚本实际必需的 `--candidate`，补 `--candidate HEAD` 后为
  `Localization: errors=0 warnings=0`；另行确认相对起点无 XML 资源差异，未以 HEAD 检查替代修改资源验收。

真机长按/拖拽/抽屉动画、视觉、动态扩展现场与真实入口往返保持 `verification_pending`，
协调者完成所有波次后统一串行构建交付。本轮未构建 APK、提交或推送。

## 2026-12-02 Wave 3：HTTP 与核心工具取消、日志清理

目标与范围：在 Wave 1/2 未提交工作区上追加可取消 OkHttp、12 个核心工具取消传播、
3 个 TTS relay 的 ARCH043 日志迁移及真实 JVM 回归。保留前两轮源码和现有专项正文；
不改终端子模块、依赖、版本、根 README，不构建 APK、提交或推送。

计划：用 enqueue 和协程取消联动 Call，覆盖响应头及正文生命周期和响应关闭竞态；
审计宽泛 catch、runCatching 与超时边界；精确同步来源和 logger 清单；
执行指定四类 JVM 测试并核对 XML、ARCH043、差异和前两轮文件哈希。
风险与回滚：取消可能与响应交付、IO 错误或本地超时同时发生；只回退本轮精确差异。
真机、真实公网与覆盖升级保持 `verification_pending`，最终 APK 由协调轮次验证。


本轮已核验事实（2026-12-02）：

- `OkHttpCancellableCall.kt` 使用 enqueue/continuation 取消联动，未被接收的响应在取消竞态中关闭；
  `useCancellableResponse` 在 `.use` 全生命周期保留取消监听，正文阻塞读取同样取消 socket，
  socket 取消导致的 IO 异常恢复为父 Job 的取消。HTTP、流式 HTTP、multipart 和脚本 WebVisit
  共四处移除同步 execute；流 reader 与 SAF 文件描述符使用 `.use`。
- 12 个文件的 175 个宽泛捕获块均在普通错误处理前重抛取消，24 处 runCatching 保护取消；
  对话工具 6 个本地超时捕获先核对父 Job，保留本地超时行为。工作流 13 处仓库 Result 消费
  额外重抛以 failure 返回的取消；既有工作流、UI Agent、终端取消清理分支保留。
- 按检查器实际筛选，Kiyori-owned stale logger 从 3 降为 0（仅迁移三个 TTS relay 文件）。
  logger 清单保留既有有效条目，替换已不存在的 ImageWorkbenchViewModel 路径为 ImageEditorViewModel，
  补登 3 个既有 direct logger owner 与三个 relay；清单共 45 项，排序且唯一。
  检查器数量和明确路径合同及其夹具同步，独立调用 `check_m05b_platform_logging` 全部错误为 0；
  三项 logger Python 行为测试通过。全量架构中途检查另有 387 条非 ARCH043 报告，未扩大本轮治理范围；
  中途进程读取过修改中的清单，其 ARCH043 输出不能替代最终独立复核。
- Wave 1/2 的 27 个非共享路径逐字节不变；来源清单仅追加一个 helper，既有条目完整保留，
  移除本节插入后，本专项原始字节与基线一致。`visit_web` 的 Wave 1 同步注册未改，
  本轮不将其同步 invoke 桥宣称为已继承 AI 收集者 Job 的完整异步入口。
- 指定四类 JVM 命令最终 `BUILD SUCCESSFUL in 1m 50s`，257 个任务（3 执行、254 up-to-date），
  XML 共 70 项，失败、错误、跳过均为 0：
  `CancellableHttpAndToolsTest` 24、`ToolExecutorTest` 11、`ProxyToolRegistrationsTest` 9、
  `LinuxFileSystemToolsConsistencyTest` 26。真实 loopback 七条用例覆盖 helper 与普通/流式/multipart
  的响应头和正文取消，均断言 30 秒读取超时下取消后 1.5 秒内结束及底层 Call 已取消；
  受控调度器覆盖取消前后交付响应的关闭、取消后失败回调及普通成功/IO 失败。
  代表性九类工具调用覆盖路由、SAF 嵌套元数据、系统、设置 Flow、工作流、角色卡与 Intent/广播。
  第一次编译修正了 OkHttp 新接口夹具；第二轮 68 项中的 5 项夹具失败经同步点、有效表单和
  权限偏好初始化修正；第三轮 70 项通过，最终再复核夹具返回类型与 API 一致。
- 正式准备通过，文档检查 617 个文件、0 问题，差异检查通过；最终测试前后代码与配置哈希一致。
  报告位于 `build/android/app/reports/tests/testDebugUnitTest/`；未提交推送。
- **协调收尾（Wave 1–3 汇总串行 Debug APK 与实包审计，2026-12-02）**：
  - 协调复核修正了 Wave 1 `ProxyToolExecutor.invokeAndStream` 对非 CLI `package_proxy` 缺少 `if (cliMode)` 守卫的问题，使 `package_proxy` 流式与同步路径均保持直接委托语义（由 `ToolExecutionManager` 统一处理权限，不重复弹窗），并复验 `ProxyToolRegistrationsTest` 与 `ToolExecutorTest` 全部通过。
  - 最终串行执行 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 16m 6s`，332 个任务（29 执行、303 up-to-date）；`verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging` 全部通过。
  - 实际产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，大小 `691,072,954` 字节，SHA-256 为 `ca029df596f8bffae8170855b07fdcf0cf5139320ed60a4c0c22dba089b62f0a`。
  - 使用固定 JDK 27 与独立可信证书锚点 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` 运行 `tools/android/audit_android.py` 通过：80 个 native 库全部 16 KB ELF/ZIP 对齐、V2 签名、搜索与运行时 JNI、C++ 闭合与无障碍契约均通过。
  - 真机交互与取消延迟、真实 Ubuntu/SSH 切换、真实公网服务与覆盖升级仍保持 `verification_pending`。

## 2026-12-02 Wave 2：Linux provider 一致性与取消传播

基线为 `main / b736b75748af80182c581d574e339dccfdc6086a`，在现有 Wave 1 未提交工作区上追加。
范围仅为标准、Linux、Debugger 文件工具与代码搜索会话；不改终端子模块、依赖、版本和根 README，
不提交或推送，按本轮要求不运行 `assembleDebug`。回滚以本轮精确差异为界，保留 Wave 1。

计划与验收：固定单次文件操作及递归跨环境复制的 provider；让 Linux 搜索目标与片段读取器在
同一会话共享捕获的本地 provider；审计三类文件工具及辅助逻辑的取消捕获和资源关闭；
用可控 A/B provider、真实挂起模型等待与普通错误夹具回归，再执行指定 11 类 JVM 测试、
正式准备和差异检查。正式语义见[平台与存储](../../doc-src/contracts/platform_storage.md)。

本轮结果（2026-12-02）：

- 14 个 Linux 文件操作固定本次 provider；`readFilePartWithProvider` 复用原分段实现，
  `readFile` 委托完整读取时继续传递原 provider。跨环境复制的目录、文件和递归子项共用同一实例；
  高级本地管理操作的来源、目标及多个路径映射也只解析一次 provider。
- Linux 代码搜索会话同时持有固定目标与片段读取器，只确认一次本地 provider；模型挂起后
  三轮扫描和扩读不重新解析活动后端。下一次调用重新解析，活动 SSH 仍明确拒绝 native 搜索；
  Android 目标准备、默认片段读取、工具参数、结果字段和显式错误文案保持原合同。
- 三文件共审阅 68 个宽泛捕获块（Linux 15、Standard 30、Debugger 23），均在错误处理前
  重抛取消；补齐两处 Debugger `runCatching` 的取消保护，ZIP 流改为 `.use`。
  provider 获取本身仍保留原普通错误边界，不把获取失败当作未处理异常。
- A/B 夹具在模型真实挂起期间从本地 A 切至模拟 SSH 的 B，核对三轮扫描与三次片段扩读
  全部保持 A、B 调用为 0；覆盖 14 个 Linux 操作的取消、Standard/Debugger 代表性取消、
  双向跨环境目录复制、普通 IO/权限/参数错误。`fileInfo` 和 `writeFile` 各只有一次实际 provider
  调用，没有 `exists` 预检；相应测试在真实调用点切换，不新增探测。跨 `withContext` 的取消测试
  同时核对异常类型与原始因果链，兼容协程栈恢复复制异常对象的机制。
- 指定 11 类 JVM 命令最终 `BUILD SUCCESSFUL in 4m 38s`，257 个任务（9 执行、248 up-to-date）；
  XML 核验共 100 项，失败、错误、跳过均为 0。按类分别为一致性 26、搜索工具 6、搜索目标 10、
  native 搜索 1、覆盖写入 4、本地搜索 12、暂存文本写入 7、校验移动 10、Debugger 列表 4、
  代理注册 9、执行器 11。报告位于 `build/android/app/reports/tests/testDebugUnitTest/`。
- 正式准备通过；文档检查 617 个文件、0 问题；`git diff --check` 通过。Wave 1 的 20 个既有
  路径逐字节不变，本文件原内容完整保留；最终测试前后源码和测试哈希一致。本轮没有新增生产
  Kotlin 文件，架构来源与日志清单保留 Wave 1 原样。

本轮源码与本地 JVM 验收完成，未构建 APK、提交或推送。真机取消延迟、真实模型与 Ubuntu/SSH
切换保持 `verification_pending`；本地模拟 provider 切换不替代真实连接或设备验收。

## 2026-12-02 Wave 1：AI 工具执行与注册拆分

基线为干净的 `main / b736b75748af80182c581d574e339dccfdc6086a`。
本轮仅统一挂起工具执行器、代理流式取消与领域注册；不改终端子模块、依赖、版本和根 README，
不提交或推送。按用户要求不执行 `assembleDebug`，最终串行 APK 构建由后续协调轮次负责。

计划与验收：

1. 在 `AIToolHandler` 新增挂起注册入口，保留同步重载；取消测试必须证明 action 的 finally 执行。
2. 抽取六个领域注册文件及共享上下文，保留公共 FQN 和每次执行解析文件权限的规则。
3. 保留代理参数、错误和同步行为；流式权限等待与目标收集直接挂起，中间结果逐条转发。
4. 对比基线全部注册名（含常量和循环），同步架构路径清单并执行用户指定八个 JVM 测试类。

回滚以基线和本轮精确差异为准，不重置工作区。定向测试结果在本节回填，设备与最终 APK
证据不由本轮 JVM 测试替代。执行契约见[默认工具架构](../../doc-src/architecture/DEFAULT_TOOLS_ARCH.md)。

本轮结果（2026-12-02）：

- `ToolRegistration.kt` 收敛为 15 行协调入口；六领域注册与共享上下文保持同包，
  `grep_code` / `grep_context` 改用通用挂起执行器，删除旧专用执行器及其重复测试。
- 对比基线的 181 个显式、常量与循环注册名，缺失、新增、重复均为 0；180 条注册调用
  （一个调用展开两个名称）的名称与描述内容一致。真实 coordinator 测试连同原有 12 个
  记忆插件工具核验完整 193 项清单及注册次数。
- 指定八类 `:app:testDebugUnitTest --no-daemon --console=plain --tests ...` 最终
  `BUILD SUCCESSFUL in 1m 26s`，257 个任务（3 执行、254 up-to-date）；44 项测试，
  失败、错误、跳过均为 0。XML 与 HTML 位于 `build/android/app/test-results/testDebugUnitTest/`
  和 `build/android/app/reports/tests/testDebugUnitTest/`。
- 回归覆盖冷流、分发器与调用上下文、异常及 validator、代理流顺序、全部系统上下文参数、
  精确错误和同步 hooks，以及角色解析、权限等待、目标执行三个阶段的取消与 finally。
- 六个注册文件中的 `runBlocking` 为 0；新增阻塞调用仅位于两个执行器的同步 `invoke()`。
  全目录文本匹配从基线 180 处降为 51 处，仍包含 13 个未改动文件里的既有桥接或内部实现
  （如终端、JS、MCP、浏览器和产物路径）。因此全目录“只剩三个指定位置”的断言并非本轮
  已成立事实；不为该断言扩展修改既有实现。
- 架构来源清单有序且唯一，登记全部 9 个新增生产文件；无新增 `AppLogger`。
  正式准备通过，文档检查 617 个文件、0 问题，`git diff --check` 通过。

源码与本地 JVM 验收完成；最终 APK、设备交互与覆盖升级仍由后续轮次分别验收。
本轮保持 `main / b736b75748af80182c581d574e339dccfdc6086a` 的未提交工作区，未推送。

## 2026-12-02 Android 文件工具代码搜索归位

- 基线为 `main / a9fa9864f1d4808729d2d8c6f40ab075a6e12a30`，本地跟踪与远端一致，工作区、索引和终端子模块干净。
- `ToolRegistration` 的搜索执行器从流调用进入独立的 `runBlocking`；Android `grep_context` 的外层又把取消转换为失败结果。模型最终选段使用整轮候选索引，而提示仅展示前 60 项，重复和未展示的 ID 可能占用返回额度或带入未选段落。
- 在 `runtime.tools.builtin.standard.search` 集中代码搜索的 native 调用、结果投影、模型编排与路径类型。将内部 `NativeGrepTarget` 及对应 JVM 测试移出 compatibility／平台测试目录，统一命名为 `CodeSearchTarget`。标准和 Linux 文件工具保留入口、现有权限与后端决策，终端 provider、挂载映射及正文读取仍委托原所有者。
- 核对注册 ID、参数、结果 DTO、稳定包名和 JNI，覆盖 Android/Linux 结果路径、普通错误、取消及模型选段回归。本轮以本节精确差异为回滚边界，推送后用普通 revert。结束前执行定向 JVM、架构基线对照、正式准备、文档、串行 Debug 与实包装配审计。设备取消延迟、Ubuntu/SSH 实机切换及真实模型保留 `verification_pending`。

### 实现与回归

- `grep_code` 和 `grep_context` 的注册执行器共用同步与可取消的流执行入口。流收集取消可以到达 JNI；Android 上下文搜索把取消继续抛给调用者，普通失败沿工具结果反馈。旧源码下 Android 外层取消定向回归失败，修复后通过。
- 两后端共用参数校验、搜索和结果投影。每轮并行查询只准备一次搜索根；native 结果解析时直接生成显示路径，去掉中间的宿主路径结果副本。Linux 单文件上下文搜索与 Android 一样以该文件为准，因此附带不匹配的目录 glob 也能搜索。
- 模型显式选段按提示展示的前 60 项解析，去掉重复 ID 后再限制数量；候选的模型排序、失败提示和结果 DTO 仍经原工具接口返回。
- 2026-12-02 本机定向 JVM 8 套件共 41 项通过，0 失败、错误和跳过。搜索 Rust/JNI 两 crate 共 18 项通过，同范围 Clippy 通过；独立 Java `-Xcheck:jni` 夹具验证 12 个搜索场景和取消生命周期。正式开发准备、文档检查和 3 项架构日志规则夹具通过。
- 完整 `check_architecture_boundaries.py --repository . --require-main` 在干净基线和本轮均报告 389 条。逐条对比时，将日志消费者诊断化为期望与实际路径的差集，两侧差集一致，新增和消除问题均为 0。路径清单同步这两处重命名，日志清单精确登记新消费者。

### 本机产物

- `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 串行构建成功，耗时 9m26s，共 332 个任务。
- `build/android/app/outputs/apk/debug/app-debug.apk` 为
  `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，691,072,954 字节。
  SHA-256 为 `dd704ae3f340d66b78c8890b2f085d8e9325595a6d76b4d7636dd22f31b8fb20`。
- `audit_android.py` 使用固定 JDK 和本专项前次记录的独立可信证书摘要核验实包，V2、搜索与运行时 JNI、
  DEX、ZIP/ELF 16 KB 和 C++ 运行时闭合检查通过。`export_android.py` 写入的旁车摘要一致。
  旁车记录构建时的基线 HEAD 与待提交源码；候选提交、克隆与远端证据记入任务日记。

后续优先追踪 Linux 上下文扩读的 provider 一致性。长搜索期间，当前 provider 可能在模型选段等待中切换，现有 `read_file_part` 仍动态取得 provider。后续用可控的本地/SSH 切换夹具验证，确保扩读与命中使用同一路径提供者，并在设备上量化取消延迟。

## 2026-12-02 搜索取消与文件历史提交

- 基线为干净的 `main / 25f2acc885b1487c90d84df19485a0bbd662f87d`，与 `origin/main` 和远端 `main` 一致。
- 文件工具的 IO 调度无法停止在途原生扫描。把 Android 协程取消传给 Rust 已有的取消信号，
  保证单次搜索独立释放，取消后不交付部分结果。保留旧 JNI 入口、搜索结果及路径授权规则。
- 非零上下文会给滑动窗口中的每一行分配预览字符串。复用窗口淘汰项的容量，用字节精确回归
  核对 Unicode 截断、重叠上下文、4000 字符摘要和匹配计数。
- 文件历史的只读或无变化操作重复全量写盘，首次恢复失败还可能提前发布恢复状态。
  让没有变化的操作跳过写盘，有变化时等原子提交后再发布，维持现有文件格式和迟到结果规则。
- 先验证历史负路径，再接通 Rust、JNI、Android 和实包导出检查；按风险补充回归。
  尾段串行构建 Debug，核验签名和 ARM64 导出后形成候选提交，检查新鲜克隆再推送。
- 回滚以本轮基线和精确差异为准。设备取消延迟、真实服务、覆盖升级及真机性能保持
  `verification_pending`。协议、版本、子模块和发布附件不在本轮变更范围。

### 实现与回归

- 普通代码搜索和并行代码上下文搜索经 `StandardFileSystemTools`、Kotlin 协程和 JNI，
  共用 Rust 搜索的取消检查。通知线程只发信号，IO 线程退出后在 `finally` 释放句柄。
  真实 JNI 夹具覆盖跨线程发信号、关闭与失效句柄、并发搜索隔离。原 Rust 读中取消回归
  验证没有部分结果，Android JVM 夹具运行实际 Kotlin JNI 入口。已阻塞的系统调用返回后才响应。
- 文件历史在同一锁内比较已保存和下一状态，仅发生变化时写入。首次恢复写入失败时，
  原文件和已发布状态保持一致，后续可重试。旧实现的两条故障回归均失败，修复后通过；
  同时覆盖历史缺失、损坏、记录删除后的迟到结果及既有并发写入。
- 2026-12-02 宿主微基准使用固定 Rust 工具链编译的 Windows Debug DLL，同步 JNI 入口、
  34.2 MB 合成文本、60 万行后首次命中，每组预热一次并取五次中位数。3 行上下文
  从 1261.967 ms 降至 408.476 ms，零上下文对照为 362.718 ms 与 365.303 ms。
  两组的前后 JSON SHA-256 分别完全一致。该数据只描述宿主合成样本。

### 本机验证与产物

| 检查 | 2026-12-02 本机结果 |
| --- | --- |
| Rust | `cargo test --locked --offline --workspace --features kiyori_core/anima-tokenizer` 共 125 项通过，同范围 Clippy 与涉及 crate 的格式检查通过 |
| 真实宿主 JNI | 固定 JDK 加 `-Xcheck:jni` 加载实际 Windows DLL，搜索、Responses、记忆、Anima tokenizer 四组夹具通过 |
| Android JVM | `:app:testDebugUnitTest` 定向执行搜索 JNI、文件历史和文件搜索生命周期共 16 项，零失败、错误和跳过 |
| 工程检查 | 正式准备、文档结构和链接通过，16 项 APK 审计 Python 测试通过 |
| 最终 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，6m52s，332 个任务，重编译 ARM64 搜索 JNI |
| 实包与旁车 | 独立证书摘要、V2 单签名、ARM64 导出、ZIP/ELF 16 KB 和 C++ 闭合通过，旁车与审计摘要一致 |

实际 APK 位于 `build/android/app/outputs/apk/debug/app-debug.apk`，身份为
`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，大小 691,072,954 字节。
APK SHA-256 为 `71cb99439a71da5f0ae755669f44a31fa37354cb94a0db48d3b7d7b82fc69954`。
证书锚点来自本专项已有的独立证书基线
`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`。
审计、微基准样本和构建日志位于忽略的 `work/rust-search-maintenance-*`。
构建时的旁车记录基线 HEAD 和待提交工作区；此后仅回填本节文档，候选和远端 ref 核对记录在本轮任务日记中。

后续用本节 APK 摘要标记真机验收，记录大目录搜索取消到 IO worker 退出的用时，
并验证单次取消期间其他搜索仍可完成。真实供应商恢复、真实工具取消和覆盖升级继续分别验收。

## 2026-12-02 核心 Rust 可靠性与热路径完善

- 目标：主动修复核心 Rust/JNI 中可复核的缺陷，完善既有算法，验证后提交推送 `main`。
- 基线：干净 `main / c261ca7559f48d139e7cfa0c996547bf12b81164`；没有既有工作区改动。
- 范围：Responses 双重身份校验与提交重放、搜索排除目录遍历、工具参数规范化和记忆图扩展。
- 非目标：依赖升级、UI 重写、网络/数据库/授权 owner 迁移、设备操作、正式发布和子模块变更。
- 依赖与风险：保持现有 JNI/JSON/持久化身份；双身份矛盾必须明确失败；算法优化不得改变
  UTF-16 键序、数字精度、种子排序、浮点累加顺序或错误检测。以基线和精确差异作为回滚点。
- 计划：先补负路径与算法等价回归，再实施；运行 Rust、真实宿主 JNI、必要 Android 调用侧检查、
  文档和正式准备检查，最后串行构建 Debug APK 并审计，核对候选提交和远端 ref。
- 当前状态：本轮实现与本机验证完成；设备、真实供应商、性能与覆盖升级保持
  `verification_pending`，Git 交付以本轮提交及远端 ref 为准。

### 本轮实现与验证

- Responses：正常流、重复事件和失败终态共用双身份校验；坏类型、超限或矛盾身份明确失败，
  不产生待提交消息或推进已提交游标。修复前新增的两项回归均失败，修复后通过。
- 搜索：共用排除目录清单，在递归下降前剪枝；保留显式根、同名文件和相似目录名的原语义。
- 工具协调：canonical JSON 使用单个输出缓冲，避免逐层子树字符串及 `join` 列表；
  回归覆盖 UTF-16 键序、补充字符、NUL/转义、精确整数、指数数字原文和账本往返。
- 记忆：种子排序缓冲只保留十个候选，只复制并排序实际参与扩展的边；仍验证全部分数/关系。
  用 4,000 个分数、12,000 条关系与原全量排序对照，覆盖权重关闭、范围过滤和反向输入顺序。

以下结果为 2026-12-02 本机观察，不代表真机性能或真实供应商验收：

| 检查 | 命令或输入 | 结果 |
| --- | --- | --- |
| Rust | `cargo test --locked --offline --workspace --features kiyori_core/anima-tokenizer` | 125 项通过；后续扩充身份终态用例的定向测试通过 |
| Rust 静态 | `cargo clippy --locked --offline --workspace --all-targets --features kiyori_core/anima-tokenizer` | 通过，无 Clippy 诊断 |
| 真实 JVM/JNI | 三个 Java 夹具以 `-Xcheck:jni` 加载本轮 DLL | 运行时、记忆与搜索通过；包含新增正常/重复事件身份冲突测试，搜索 12 个场景 |
| Android 调用侧 | `:app:testDebugUnitTest` 定向执行 `RustResponsesRoomToolIntegrationTest` 与 `KiyoriMemoryCoreTest` | 12 项通过，0 失败、错误或跳过；真实 loopback HTTP/JNI/Room 集成不代表真实供应商 |
| 正式准备 | `check_formal_readiness.py --repository . --require-main` | PASS |
| 文档 | `check_documentation.py --repository . --write-catalogs --base c261ca7559f48d139e7cfa0c996547bf12b81164` | 617 个文件、0 个问题；未改根 README |
| 最终完整 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL，7m18s；332 tasks，30 执行、302 up-to-date；两个 Rust/JNI 库重新编译 |
| 实包与旁车 | `audit_android.py` 使用既有可信证书摘要；`export_android.py` | PASS；身份、签名、JNI/DEX、ZIP/ELF 16 KB、C++ 闭合与 native 模式通过；设备未验证 |

最终 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，691,072,954 bytes，
SHA-256 为 `cecac9fd7dc420cbdd6f12e00259f292376c7a4acd318736fdab16decf7b4e49`。
证书锚点沿用本专项既有独立可信基线
`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`，未从待验 APK 反推。
构建、审计与导出记录位于忽略的 `work/rust-core-20261202-*`，APK 同目录旁车如实记录
构建时的起点 HEAD 与 dirty 工作区；此后只回填文档，运行时代码不变。
没有设备或真实供应商性能数据，不以算法结构变化推断提速比例；后续优先验证真实流恢复、
工具提交/取消与大目录搜索、记忆检索的延迟和内存。没有新增阻塞。

本专项记录 2026-11-22 的方向收缩及后续深度维护。方向收缩已完成；下文保留该轮原始
授权与证据，后续新增授权、架构欠账修复、环境更新和提交推送状态见
[深度维护轮次](#2026-11-22-深度维护轮次)。设备与覆盖升级继续待验收。
架构决策见 [ADR 0009](../../doc-src/decisions/0009_android_focus_and_flutter_retirement.md)。

## 方向收缩轮次契约

- 目标：原生 Android 成为唯一产品路线，退出 Flutter 多平台接入，保留现有 Android Rust/JNI。
- 范围：源码、Cargo、Gradle、环境激活/预检、CI、验证工具、现行合同和中英文入口。
- 非目标：业务重写、依赖升级、数据迁移、共享环境卸载、历史产物清理、设备操作和远端发布。
- 基线：干净 `main / 863206733991dd4414500aae9b952324c4fed447`，终端 gitlink 不变。
- 授权：本地实现与验证；不提交、不推送、不修改 Release 附件。

## 阶段与完成条件

| 阶段 | 内容与依赖 | 完成条件 | 状态 |
| --- | --- | --- | --- |
| S1 设计 | ADR、消费者与精确保留/移除清单 | 所有 Android owner、数据与身份边界明确 | 已完成 |
| S2 实施 | 工具迁移、Flutter/FFI 退役、Gradle/Cargo/环境/CI 接线 | 普通 Android 无 Flutter 依赖，宿主 JNI 和审计工具可用 | 已完成 |
| S3 文档 | 当前合同、README 双语、历史路线终止说明 | 文档结构/链接/目录通过，宽窄屏预览完成 | 已完成 |
| S4 验证 | 定向 Python、Rust/真实 JNI、串行 Debug 与实包审计 | 必要检查通过，报告记录实际最终产物 | 已完成；扩展架构欠账另列 |

## 清理与保留清单

- 移除：`apps/kiyori/`、`apps/flutter_module/`、三个 `packages/kiyori_*` Dart 包、
  `apps/android/foundation/`、`crates/kiyori_ffi/` 和根 Dart workspace/lock。
- 移除：Flutter 专用配置、代码生成、Windows 产品构建/安装辅助与引擎探针入口。
- 迁移：`tools/cross_platform/` 中 Android 构建、JDK 选择、环境、导出、审计、CI 准备、
  历史保留审核工具与 JNI/协议夹具到 `tools/android/`。
- 保留：四个 Android Rust crate、Cargo lock、宿主 Rust 及其 C++ 工具、既有 Android 模块、
  WebChat、远程扩展、Flutter 开发模板、签名配置和全部既有数据/权限 owner。
- 只删除已核对的跟踪源码；忽略的缓存、模型、历史 APK 和仓库外参考源码不在清理范围。

## 风险、回滚与验证计划

主要风险是误删仍用工具、JNI 夹具路径漂移、Cargo 无关升级、旧命令静默改变语义，以及
文档把历史 Release 当成当前交付。先迁移消费者并审查差异，再删除源文件；锁文件只剪除
已无消费者的依赖，不升级保留依赖。基线提交和工作区精确差异用于恢复，不重置用户数据。

验证使用项目 `.venv`：定向工程测试、正式准备检查、文档检查与目录生成；Rust 使用固定
工具链验证四个 crate 及真实 Java/JNI 夹具。最终串行运行
`./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，再独立审计实际 APK。
设备、覆盖升级、远端 CI 和 Release 附件继续分别标记 `verification_pending` 或未执行。

## README 变更说明

- 目标读者：Android 使用者和从源码构建的新贡献者。
- 变更理由：项目支持范围、目标架构与构建依赖改变，需要撤回五平台和 Flutter 迁移承诺。
- 权威来源：ADR 0009、Gradle/Cargo 实际接线、Android 工具链和运行时合同；远端历史附件不在本轮更新。
- 排版验证：已用基线 SHA 执行结构、锚点、链接和目录检查，613 个文件、0 个问题；中英文分别以 1280 px 和 390 px 预览首页与架构段落，8 张截图人工检查，页面无横向溢出。证据在忽略的 `work/android-focus/preview/`，最终记录后复核文档结构。
- 双语核对：已核对 Android 唯一产品范围、Kotlin/Compose 与 Rust/JNI 职责、历史 hybrid 附件和安装限制、工具与构建导航一致；不把未来计划或历史附件写成当前交付。

## 验证与交付证据

以下为 2026-11-22 本机观察；命令均在仓库根执行，Python 使用项目 `.venv`。

| 验证 | 命令或输入 | 结果 |
| --- | --- | --- |
| 工程回归 | `python -B -m unittest`：`test_android_toolchains`、`test_android_build_mode`、`test_android_export`、`test_android_audit`、`test_formal_readiness`、`test_pr_check` | 77 项通过 |
| JDK 与历史审核 | `test_gradle_jdk_selection`、`test_android_history` | 12 项通过；未实际清理历史 APK |
| 环境 | `tools/android/check_environment.py --report work/android-focus/environment.json` | ready，23 项检查通过；不要求 Flutter/FRB |
| Rust | `cargo test --offline --workspace --features kiyori_core/anima-tokenizer` | 117 项通过；锁文件 182→122 个包，移除 60 个，保留包无新增版本或来源 |
| 真实宿主 JNI | 构建两个 JNI crate 后，四个 Java 夹具以 `-Xcheck:jni` 加载实际 DLL | 搜索、Responses、记忆和 tokenizer 接口通过；不代表真实模型或设备性能 |
| Kotlin 调用侧 | `:app:testDebugUnitTest` 定向运行三个 parity/usage 类 | 10 项通过，0 失败、错误或跳过 |
| 夹具迁移 | 比较基线 Git 内容与新目录中的七个 Java/JSON 夹具 | 字节完全一致 |
| 退役参数负路径 | `gradlew.bat help '-Pkiyori.flutter.foundation=true'` | 明确报退役错误；辅助构建入口也拒绝 `--foundation` |
| 正式准备 | `ci/script/check_formal_readiness.py --repository . --require-main` | PASS |
| 文档 | `ci/script/check_documentation.py --write-catalogs --base 863206733991dd4414500aae9b952324c4fed447` | 613 个文件，0 个问题；目录最小差异已审阅 |
| 扩展架构检查 | `ci/script/check_architecture_boundaries.py --repository . --require-main` | FAIL，21 条基线问题，见下文；未放宽检查器 |
| 最终完整 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL，16m43s，332 tasks；31 执行、301 up-to-date |
| 主 APK 审计 | `tools/android/audit_android.py`，独立 keystore 公共证书作为签名锚点 | PASS；native、80 个 native 库、必要 JNI/DEX、唯一 launcher、V2、ZIP/ELF 16 KB 与 C++ 闭合通过；Flutter 运行时缺席 |
| 迁移消费者审计 | `tools/nightmare_mobile/audit_apk.py`、`tools/realsr_runtime/audit_apk.py` | 均 PASS；三个审计报告的 APK SHA-256 相同 |
| 旁车 | `tools/android/export_android.py` | 身份、模式、稳定字节核对成功，摘要和 `build-info.json` 与审计一致；如实记录 main、基线 HEAD 和 dirty 工作区 |

扩展检查的 21 条问题涉及七个 camera 源文件未纳入 ownership、相关跨模块导入、四个
Manifest 组件及语义快照、Software Home/theme 消费清单、旧 logger 和存储路径快照。
已核对 `config/`、检查器、Android main/compatibility 源码差异：除本轮删除 Dart 表述的
`KiyoriResponsesCore.kt` 注释外均与基线一致，相关 camera/Manifest/存储源码和快照未改。
这是当前基线的架构合同欠账；本轮不扩展修改拍照功能，也不宣称全仓架构检查通过。
原始报告和输入比对分别在忽略的 `work/android-focus/architecture-check.log`、
`architecture-baseline-evidence.json`；后续需依实际 owner 修复并重新验收，不能直接批量接受快照。

## 最终本地产物与交付

- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，695366778 bytes。
- 身份：`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，包名、版本和签名配置未改变。
- SHA-256：`052e9858f743cadb47db00789b5ae8c655a9b0bfa99947ac99acefcb47852c3d`。
- 证书 SHA-256：`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`；
  来自本机配置的 keystore 公共证书，未以待验 APK 自证。
- 摘要与构建信息在 APK 同目录；主审计及两个专项报告在忽略的 `work/android-focus/`。
- 最终源码构建后只回填文档证据；未改产品运行时。终端 gitlink 未变，未卸载共享工具、
  未删除忽略的模型/历史包/用户数据，未操作设备。
- Git 仍为 `main / 863206733991dd4414500aae9b952324c4fed447`；工作区含本轮已审查的未提交改动，
  未暂存、提交、推送、部署或更新远端附件。

设备交互、覆盖升级和数据恢复仍为 `verification_pending`；远端 CI、候选提交 fresh clone、
提交推送及 Release 附件更新未执行，不据此宣称完成。
后续优先按实际 owner 修复上述架构合同欠账，再在获授权设备上完成代表功能和覆盖升级验收。
日常开发从原生 Android 入口继续，新增 Rust 仅按具体收益决定，不恢复逐领域强制迁移。

## 2026-11-22 深度维护轮次

用户进一步授权彻底清理多平台垃圾、完善架构命名与合同、主动修复缺陷并维护开发环境。
本轮承接前述未提交改动，HEAD 不变；独立保存起点工作区 patch、现存修改文件和哈希清单，
不重置或覆盖上一轮工作。正式实现与本机验证不授权提交推送、设备操作或卸载共享工具。

| 阶段 | 范围与验收 | 状态 |
| --- | --- | --- |
| M1 清理 | 按精确清单清理退役生成态，校验真实路径、链接和进程；加退役残留回归检查 | 已完成，三批 181 个目标、2,954 个文件、4,956,427,814 bytes |
| M2 架构与缺陷 | camera 入口经 integration，历史分组归数据合同；迁移现行日志；改善源码命名与职责；修复路径校验并审阅 21 条架构欠账 | 已完成，140 项定向回归、全量架构检查与 Android 全矩阵通过 |
| M3 环境与文档 | 核对官方稳定版本、现有依赖/环境健康和必要兼容例外，修复当前合同中的退役命令；保留有效宿主工具和固定输入 | Gradle / CMake / Browserslist 更新完成，环境 ready；兼容例外见下文 |
| M4 全仓验证 | Python、Node/TypeScript、Office、Rust/JNI、架构/文档/正式准备、Android JVM/instrumentation 编译/Lint；最终串行 Debug 和实包审计 | 已完成；设备与覆盖升级仍为 `verification_pending` |

清理候选是根 `.dart_tool`、两个退役 runner、Dart 包缓存、空 FFI 与旧工具目录、
`build/windows` 和 Flutter 专用 native/test 资产。先核对 manifest 再删除；不删除有效 Android
构建缓存、模型、密钥、`.venv`、依赖输入、终端子模块、用户文件或历史验收报告。
源码回滚使用本轮起点独立备份与精确差异；退役生成态仅能从历史源码重建，不备份垃圾副本。
每个失败先定位实际根因，不放宽检查或新增兜底；远端、真实账号、设备和用户体验证据独立记录。

### 维护实现与清理证据

第一批删除 `.dart_tool`、两个退役 runner、Dart 包缓存、空 FFI、旧工具字节码目录及
Flutter/Windows 专用输出，共 3,092,526,158 bytes。第二批进一步定位 foundation 模块的
旧 Android 构建树及 41 个独属 `kiyori_ffi` / `flutter_rust_bridge` 的 Cargo artifact 根，
共 1,777,794,673 bytes。逐个预检绝对路径、祖先和子树链接、占用进程与文件清单后删除；
有效 Cargo/Android 缓存不执行全量 clean。精确清单与原工作区恢复包在私有任务记录目录，
不提交垃圾副本或机器路径清单。正式准备检查拒绝退役目录回流，保留有效 Flutter 用户模板的正向测试。

第三批按基线与现行 Cargo lock 的差集核对 57 个完全退役的包名，并用固定工具链的
`cargo metadata --locked --offline --all-features --filter-platform x86_64-pc-windows-msvc`
排除所有当前活动包和目标，继续清理其孤儿 fingerprint/build/deps 输出：129 个目标、
260 个文件、86,106,983 bytes。核对过程中未运行 Cargo 编译；保留当前依赖的其他特征/版本缓存。

首页与 AI 附件分别经 `integration/camera` 的两个无状态启动函数进入原 Activity；
会话仍由原 owner 持有。历史分组常量移至 `data/model/PhotoConversationGroups.kt`，值不变。
`KiyoriPhotoWorkbench.kt` 改名 `PhotoWorkbenchScreen.kt`，浮窗和录屏许可 Activity 独立文件，
包名、Manifest 类名和 Intent 数据不变。四个 camera 文件使用现行 `KiyoriLogger`。
图片会话目录复用统一路径段校验，并在创建失败或文件冲突时明确抛错，不覆盖原文件。
增加无效 ID 不落盘及文件冲突保真测试；未修改公共目录权限策略。

对旧 21 条架构问题逐项审阅后更新精确 owner/import 与 Manifest/theme/logger/path 快照，
修复实际跨层调用，不禁用规则或新增包级豁免。全量 `check_architecture_boundaries.py --require-main`
已 PASS。重建示例还同步了既有源码应产生的输出：Bilibili 包的严格模式，以及 editor 全局脚本
移除不适用的 `__esModule` 标记；生产白名单恢复为 normal，54 项齐全。

### 工具链、依赖与授权

- [Gradle 官方 9.9.2 说明](https://docs.gradle.org/9.9.2/release-notes.html)包含安全与构建修复。
  同步版本合同、Wrapper properties、官方 wrapper JAR 与分发 SHA-256；未覆盖自定义 JDK 选择脚本。
  本机 Java 初次下载停滞，线程栈确认尚在 Wrapper 下载阶段；停止该次下载后，以相同官方 URL
  下载并核对同一分发摘要，再交回标准 Wrapper 执行，没有换镜像、降版本或绕过摘要验证。
- [CMake 官方 4.5.1](https://cmake.org/download/)按官方 SHA-256 校验，并行安装至受管版本目录，
  保留 4.5.0 及全局默认。同步项目版本约定、Linux CI 摘要与本机 `cmake.dir`；不提交本机配置。
- JDK 27.0.1.1+4 的最新跨平台 release 没有 Windows 制品；
  [官方 Windows x64 API](https://api.adoptium.net/v3/assets/latest/27/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse)
  仍返回已安装的 27.0.1.0.2+1，保留该版本，不伪造安装新 JDK。
- [Visual Studio 发布记录](https://learn.microsoft.com/en-us/visualstudio/releases/2026/release-history)
  已有 18.12.1。本轮用户只授权 JDK/CMake 并行维护，保留通过宿主验证的 VS/MSVC/Windows SDK；
  不把该现有组合称为最新版本，不擅自升级共享 VS。
- Rust 1.100.0、Node 26.13.1、Python 3.15.2、Go 1.27.4、Kotlin 2.4.21、AGP 9.5.1
  与本轮官方稳定发行核对一致；Ninja 1.13.2 保持。Compose 预发布 ABI 例外仍按音乐专项维护。
- WebChat Browserslist 4.29.5 → 4.29.6，同步必要浏览器映射传递依赖；typecheck、构建与资产同步通过。
  根工具、MCP、WebChat、账本与 PC Agent 的 npm audit 未报告漏洞，直接依赖 outdated 均为空。
- `.venv` 的 `pip check` 无冲突。outdated 查询只作更新候选，科学计算/导出参考输入继续保留
  带哈希 requirements；例如 SymPy 明确要求 mpmath `<1.4`，不能按 latest 强升至 1.4.1。
  未变更模型计算精度、导出后端或固定 native 来源。

用户后续明确授权：最终构建和实包核验通过后，提交全部本任务变更并推送 `origin/main`。
收尾增加精确暂存清单、候选树 hygiene/链接/本地化、新鲜克隆检查与远端 ref 核对；
设备、部署、Release 附件和共享 VS 更新仍不在本轮授权范围。

### 全矩阵发现与修复

首轮主应用运行 5,317 项测试，1 失败、14 跳过。失败为既有
`FileManagerWorkLifecycleTest` 的未知新建结果用例，JUnit 堆栈指向原 156 行：
关闭弹窗会同步标记目标目录刷新中，而测试未推进调度器就尝试重新新建，
被生产 `canCreateHere` 的非加载条件正确拒绝。修正夹具，新增刷新期间仍禁止新建的断言，
等待真实目录投影后再断言新弹窗可打开和旧未知状态清除；保留原重复提交保护，生产状态机不改。
后续结果以复验记录为准，首轮失败不会整理成通过。

复验结果：`FileManagerWorkLifecycleTest` 定向运行 BUILD SUCCESSFUL。完整矩阵复跑中主应用
5,317 项测试 0 失败、14 跳过；reader 2,876 项（1 跳过）、terminal 92 项（2 跳过）、
nightmare 1,724 项（7 跳过）均 0 失败；`:buildSrc:test` 与 AndroidTest 编译通过。

同一矩阵的 `lintDebug` 报告 3 个既有错误，均不在本轮新增逻辑内，按根因修复而不写入 baseline：

- `ModelPromptsSettingsScreen.kt` 的 `TagDialog`：`AlertDialog` 缩进与上一语句不一致
  （`SuspiciousIndentation`），只修正缩进，语义不变。
- `PhotoImageEditors.kt` 的沉浸状态栏：`LocalContext` 强转 `Activity` 改用 `LocalActivity`
  （`ContextCastToActivity`），在包装 Context 下也能取得宿主 Activity。
- `message_chat_submission_unknown` 缺少 es/ko/ms/id/pt-rBR 翻译（`MissingTranslation`），
  按中英文原意补齐，未改默认与英文文案。

修复后单独运行 `gradlew.bat :app:lintDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，
1h5m6s，0 错误、2,460 警告、56 提示（baseline 过滤 700 警告、2 提示），与修复前除 3 个错误外一致，
`lint-baseline.xml` 未改。

### 维护轮次最终产物

最终串行 `gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，10m32s，
332 tasks；90 执行、242 up-to-date。

- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，684360678 bytes。
- SHA-256：`5bb4513ec7cc30c6a20714576009709cbb6635f8f1dac2a3273f74dafaf39847`。
- `tools/android/audit_android.py`（证书锚点同上）、`tools/nightmare_mobile/audit_apk.py`、
  `tools/realsr_runtime/audit_apk.py` 均 PASS，报告在忽略的 `work/android-focus/final-*-20261122-1440.json`；
  三份报告均为 `deviceVerified=false`。
- 收尾 `check_documentation.py --write-catalogs --base 863206733`、`check_formal_readiness.py --require-main`、
  `check_architecture_boundaries.py --require-main` 均 PASS。
- 设备交互、覆盖升级、数据恢复与远端 CI 仍为 `verification_pending`；GitHub Actions 保持禁用。

2026-11-22 通过 GitHub API 实时核对，仓库 Actions 仍为 `enabled=false`；
单次进程排除过期环境 Token 后使用本机既有认证读取，未变更全局认证或远端设置。
Git 推送 dry-run 成功。当前授权包含提交推送，不包含启用 Actions 或消耗 CI 资源，
本轮保留禁用状态，本地验证和远端运行状态分别交付。

## 2026-11-22 负一屏快捷工具接线

- 目标：快捷工具改为实心身份色；搜索、工具箱、清理、备份、退出接入真实目的地，新版/手册/版本保留空点击；新增数据与缓存清理页。
- 范围：`KiyoriMinusOnePage`、`KiyoriShellChild.DATA_CLEANUP`、`KiyoriDataCleanupPage`、`BrowserCredentialVault.clearAll`；契约见[应用壳与导航](../../doc-src/contracts/product_shell.md#负一屏清理)。
- 顺带修复：负一屏全屏搜索提交后浏览器返回点固定为软件首页，现按 `resolveExternalBrowserReturnTarget()` 返回负一屏。
- 定向单测：`KiyoriDataCleanupTest`（5）、`KiyoriSettingsPagesTest`（27）、`KiyoriShellStateTest`（86）全部通过。
- 文档检查：`check_documentation.py --base 3ee034e20` 613 个文件 0 个问题。
- 构建（2026-11-22）：`gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，用时 2m 57s；
  `app-debug.apk` 688439971 字节，SHA-256 `2f63ed3732dc7d9639f6afbafe31904ca76d888b227cf479c8ba6f9281461dcc`。
- 设备验收：`verification_pending`（未在真机/模拟器上目视核对配色、清理结果与退出行为）。

## 2026-11-27 全项目深度优化与收口轮次

基于干净 `main / 4f554954a`（终端子模块 `libraries/terminal` gitlink 未改），完成一轮跨 Rust/JNI、Android 运行时稳定性、安装包体积、Material 3 界面与无障碍/本地化、CI 合约及权威文档的深度优化；用户已明确授权本轮提交并推送至 `origin/main`。

### 关键优化摘要

- **Rust 与 JNI 瘦身与加固**：
  - 根 `Cargo.toml` 启用 `[profile.release]`（保留 `panic = "unwind"` 以保障 JNI `catch_unwind` 边界，`opt-level = "z"`、`lto = "fat"`、`codegen-units = 1`、`strip = "symbols"`；`kiyori_search` 采用 `opt-level = "s"`），并在 `BuildRustJniTask` 追加 Android 链接参数（`--pack-dyn-relocs=android`、`--icf=safe`、`-z,max-page-size=16384`）。
  - `kiyori_core` 关闭 `regex` 默认 Unicode 巨表并改用显式 ASCII 类；重构 `prompt_cache`、`responses_request`、`execution_projection`、`committed_responses`、`memory` 热点消除无谓克隆与潜在 `.unwrap()`。
  - `kiyori_search` 缓存排除 glob 并复用行缓冲与 32 KiB `BufReader`；`kiyori_search_jni` 与 `kiyori_runtime_jni` 使用 `GetStringLength` 预检及严格 CESU-8 解码，拒绝孤立 UTF-16 代理项并扩充宿主 `-Xcheck:jni` 夹具。
- **Android P0/P1 缺陷、并发与资源泄漏修复**：
  - `PlayerFrameInterpolationPipeline` 修复关闭时的原生 UAF 竞态（原子关闭标志 + 先停止回调线程并 `join` 再 `nativeDestroy`）。
  - `QuestionBankVectorIndex` 与 `ImageFiles` 移除 Android 8–12（API < 33）会触发 `NoSuchMethodError` 的 `compareAndExchange` / `readNBytes` 调用；题库向量检索改用读写锁并增加构建代次与有界 16 MiB 图片缓存。
  - `ImageRenderEngine` 修复 >32MP/EXIF 旋转降级裁剪错误；`ImageEditorViewModel` 修复 CAS 重试分支错误回收新位图；`KiyoriNetworkProxyManager.testActiveProxyConnection` 移出锁外执行最长 20 秒的 HTTP 探测，消除全局路由阻塞。
  - 闭合 `MemoryRepository`（5 处 ObjectBox `Query`）、`DocumentConversionUtil`（`PdfRenderer`/`ParcelFileDescriptor`/`Page`，并移除 `itextg` 改用 `pdfbox-android`）、`RealSrRunner`、`AdminShellExecutor`、`MessageProcessingDelegate`、`DebuggerActionListener`、`SherpaSpeechProvider`、`SherpaMnnSpeechProvider`、`Terminal`、`BrowserImageMode` 与 `BubbleImageBackgroundSurface` 的资源与协程泄漏；`MainActivity` 补充 `smallestScreenSize`；清理 `BackgroundAppTaskManager` 与 `PooledImageRenderer` 遗留 `AppLogger`。
- **APK 瘦身与构建提速**：
  - 从 `:app` 移除 9 组确认无消费者的依赖与重复声明（`mcp-sdk`/`jackson-bom`、`security-crypto`、`mlkit-text-devanagari`、`retrofit`/`moshi`/`okhttp-logging`、`android-gif`、`kotlin-logging`、`accompanist-systemuicontroller`、`uuid`、`itextg`、重复 `commons-compress` 与未使用 `glide`），保留 `libraries/terminal` 依赖的目录别名。
  - 启用 `androidResources.localeFilters` 仅保留 Kiyori 支持的 13 个区域设置，移除源码重建库 `libnmjs.so` / `libnmqnn.so` 的 `keepDebugSymbols`，排除无关打包元数据，并为 `verifyPlayerNativeInputs` 增加增量输出标记、移除 `settings.gradle.kts` 失效 Maven 仓库。
- **Material 3、暗色模式、无障碍与 i18n**：
  - `QbSemanticPalette` 全量支持浅/深色高对比度语义色；题库练习页隔离 1 Hz 计时器并绑定 `repeatOnLifecycle(STARTED)`；补齐搜索/弹窗 `imePadding()` / `navigationBarsPadding()` 与 `KiyoriUiShapes` 统一。
  - `PlayerScreen` 错误卡片新增显式恢复入口（重试/诊断日志/返回），并将 1 Hz 流量与电量采集绑定至控制栏可见与生命周期活跃态并迁至 `Dispatchers.IO`。
  - 补齐多处 `contentDescription` 与过小触控目标（提升至 40–48 dp），补齐 21 条英文缺失词条并修正 es/id/ms/pt-rBR 中的 10 处中文泄漏，合并 `values-pt/`（`anime_strings.xml`、`strings_toolbox_layout.xml`）至 `values-pt-rBR/`。
- **CI 合约与权威文档同步**：
  - 修复 6 项漂移的 CI Python 合约测试（主题过渡、状态栏锚点、播放器 6 枚旗舰着色器哈希与顶栏高度、代理脱敏日志、Media Studio 路径）。
  - 同步更新 `PLAYER_ARCHITECTURE.md`、`toolbox_workbench.md`、`network_proxy.md`、`kiyori_material_surfaces.md` 与 `docs/user-guide/toolbox.md`。

### 体积与验证证据（2026-11-27 本机观察）

| 指标 | 优化前（`4f554954a`） | 优化后（本轮） | 变化 |
| --- | --- | --- | --- |
| Debug APK 总大小 | `702,065,436` bytes（669.54 MiB） | `672,318,219` bytes（641.17 MiB） | **-28.37 MiB（-29.75 MB）** |
| DEX 压缩 / 原始 | 127.34 / 352.64 MiB | 122.76 / 341.60 MiB | -4.58 / -11.04 MiB |
| `resources.arsc`（STORED） | 10.80 MiB（94 locales） | 5.72 MiB（13 支持 locales + 默认） | **-5.08 MiB** |
| `libkiyori_runtime_jni.so` 原始 / 压缩 | 4.45 / 1.80 MiB | 2.79 / 1.31 MiB | **-37.3% 原始** |
| `libkiyori_search_jni.so` 原始 / 压缩 | 2.41 / 1.00 MiB | 1.44 / 0.69 MiB | **-40.2% 原始** |
| `libnmjs.so` + `libnmqnn.so` 原始 | 9.01 MiB | 1.35 MiB（1.03 + 0.32 MiB） | **-85.0% 原始** |

| 验证项 | 命令或范围 | 结果 |
| --- | --- | --- |
| Rust 测试与 Clippy | `cargo +1.100.0 test --offline --workspace --features kiyori_core/anima-tokenizer` 与 `clippy -- -D warnings` | 118 项通过、0 失败；Clippy 0 警告 |
| 真实宿主 JNI | `KiyoriNativeSearch`、`KiyoriResponsesCore`、`KiyoriMemoryCore`（`-Xcheck:jni`） | 全部 PASS |
| Python CI 与构建逻辑 | `unittest discover -s ci/test`、`:buildSrc:test`、`check_formal_readiness.py`、`normalize_lint_baseline.py`、`check_environment.py` | 552 项 Python 测试通过（10 跳过）；`:buildSrc:test`、正式准备、Lint 基线与 23 项环境检查均 PASS |
| 定向 Android JVM 单测 | `:app:testDebugUnitTest`（覆盖题库、图片编辑、播放器、代理、Responses、记忆/ObjectBox、文档转换、语音、Shell、首页、剪辑） | 100 套件、619 项通过，0 失败、0 错误、0 跳过 |
| 最终串行 Debug APK | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL；SHA-256 `6f2643debc3f9ea6b1019042724f71e87a84cb2f8488624d1b8e028d7b0d1583` |
| 实包审计 | `tools/android/audit_android.py`（证书锚点 `d6c7f391...`）、`nightmare_mobile/audit_apk.py`、`realsr_runtime/audit_apk.py` | 全部 PASS；`com.kiyori / 0.1.0 / 1 / arm64-v8a`、80 个 native 库全部 16 KB ELF/ZIP 对齐、V2 签名与 C++ 闭合通过 |
| 架构边界基线说明 | `check_architecture_boundaries.py --repository . --require-main` | 基线 `4f554954a` 存在 368 条既有快照欠账（近期新模块未批量改写快照）；本轮已修复 `ARCH043` 遗留 `AppLogger` 违规，其余基线快照按模块 owner 单独治理 |

设备端交互、暗色模式目视对比度、播放器 VFI/着色器实机表现、覆盖升级与远端 CI 保持 `verification_pending`。
