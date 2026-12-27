---
status: completed
observed_on: 2026-12-11
---

# 企业级产品全面审计

## 工作区文档提供方的首次访问（W023 / G024）

本次只处理 F03-06 的工作区入口，作为 G019 启动准入的前置改动。
将安装与实际访问分开，核对首次查询、已有授权直接访问、并发请求、根目录冲突和再次查询。
保留原授权、文档标识和既有文件。子项按实际路径核对归属，根文档不可移除，改名拒绝已存在的目标。
回退时先等在途请求结束，再撤回目录初始化改动。

V03-05 保持 `verification_pending`。仅静态审阅，未执行项目或设备验证。候选命令为
`./gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.kiyori.provider.ProviderColdEntryTest"`。
系统 SAF 冷启动、权限拒绝、真实持久授权、其他进程在校验后替换路径及其他 Provider 仍需分别验证。
W022 的跨进程维护准入与 W023 的恢复前首读限制仍待接入，本次不据此开放数据替换。

## 后续恢复协议候选（W022 / G180）

Room、RawSnapshot 即时回滚和启动恢复先核齐原件与所需副本，再整批暂存、回读并逐件替换。
`RestoreCommitProtocolTest` 补充末件损坏、原件完好、缺摘要、暂存失败和日志重放等用例，
并覆盖旧日志、原有 WAL / SHM 移走后的迟到文件、同名等长改写、已确认投放件的回滚，
以及暂存期间原位保留件被改写时整批停止。旧日志无投放证明且目标异于原件时保留现场并锁定。
V23-02 至 V23-07、V47-06 仍为 `verification_pending`。主开发机需联验 W018 的备份排除、
W023 的首读准入和 G033 的跨进程停写，另核对空间不足和逐件替换中断后的恢复。
回退前须先在兼容读端处置未决事务，不能让旧版忽略投放证据。下列历史结果不涵盖本候选。

## 网页 HTML 卡片复核（2026-12-27）

W017 / G337 / F43-04 沿用[消息展示契约](../../doc-src/contracts/ai_execution.md#ai-消息中的可视化回答)，
核对光标、普通气泡和宽版气泡共用的结构化消息入口。仅限制已闭合 HTML 卡片的节点、属性、
导航和资源加载。普通文本、Markdown、原生解析与已有消息身份保持不变。

W003 前置和 V43-04 均为 `verification_pending`。主机待运行 `node apps/web-chat/scripts/check-html-card.mjs`、
`npm --prefix apps/web-chat run typecheck` 和 `npm --prefix apps/web-chat run build`，
再用 `npm --prefix apps/web-chat run preview -- --host 127.0.0.1` 本地核对合成样本。
逐入口确认合法文本与链接、拒绝提示、无额外请求或导航，另验生成资产同步。撤回时仍须拒绝未获准的内容。

## 工作流单次定时配置（W036 · G262）

计划按原四种日期形状核对编辑、预览、保存和入队。在写入或撤销旧计划前拒绝非法日期，
分别记录未启用、输入无效、请求被拒和已请求。只覆盖指定时间，运行互斥、重启对账与编辑恢复另验。

V34-01 为 `verification_pending`。待执行 `./gradlew.bat :app:testDebugUnitTest --tests "*WorkflowSpecificTimeContractTest"`，
用脱敏旧样本核对数字和历法，在隔离设备核实重启、换区和 WorkManager 受理。复核保存后调度拒绝时
界面仍保留已保存状态、工具返回原 ID、读取刷新不覆盖提示。兼容 Worker 缺少计划修订，
旧任务误执行与启动重投仍待联合审查。先核对架构保护摘要与持久化调用差异，再评估发布。
发生歧义时的回退要求是暂停新写入并保留配置和已排工作，禁止人为补发。

## Antigravity 配套身份与回合准入（W040 · G344）

同一身份文件的读取、首次初始化和变更在进程内串行。回合入口先持租约再核实注册和授权代际。
测试源码使用临时目录与合成状态，覆盖标记删除失败及身份异常脱敏，保留原文件、标识生成方式和额度并行策略。

V43-12 为 `verification_pending`。待执行
`./gradlew.bat :antigravity-runtime:testDebugUnitTest --tests "*LeaseIdentityTest" --tests "*ProbeTest"`。
同文件的退出监督和进程回收仍归 W045 的 G341、V43-08。异常时停用新准入，不重置原身份。

## 三轮整改统一交付（2026-12-11）

用户授权将三轮审计相关改动全部提交并推送至 `origin/main`。本轮基线为
`97b6c0005543c8a43988a7fa2e1207ce8495489b`，第一轮整改已在该提交；当前交付覆盖第二、三轮
相关源码、正式测试、审计报告和必要合同同步。无关功能、依赖升级、安装部署和设备操作不在范围。

- 提交前补强：维护准入与状态切换原子化，拒绝并发维护和重启锁定后的再次恢复；避免后到操作覆盖
  当前维护状态。新增两项正式回归，第三轮套件从 15 项增至 17 项。
- 正式 JVM：8 组共 **75/75 PASS**，0 失败、0 错误、0 跳过，逐 XML 核对；本轮未运行原负面探针冒充通过。
- WebChat：`typecheck`、`build`、`sync:android-assets` 通过；真实函数的 SSE 合/拆分块、终态取消、
  缺终态/非法 UTF-8 拒绝，以及定位 A→B、A→B→A、旧 401 不清新令牌验证通过。
- 文档职责同步：工作区、媒体下载、平台存储和 AI 执行四份正式合同更新；不修改根 README，
  历史审计报告保留观察当时的结论，当前整改状态以本节及下面的第三轮整改记录为准。
- 最终 Debug：BUILD SUCCESSFUL，1m 27s，429 任务（47 执行、382 复用）。完整 APK 审计通过，
  签名与当前配置 keystore 的独立公共证书一致，V2 单 signer、ZIP/ELF 16 KB、88 个 native 库及
  JNI/运行输入合同通过；这些不是设备验收。
- 实际 APK：`build/android/app/outputs/apk/debug/app-debug.apk`，569,038,929 bytes，
  `com.kiyori / 0.1.0 / 1`；SHA-256：`47baa14d4935c263bc0c8cab1359523099b0c900759d82a3ee2be8c0983273e8`。
- formal readiness、640 文件文档结构/链接及 `git diff --check` 通过。交付清单共 55 个相关文件，
  不含凭据文件、构建产物、私有配置和 ignored 审计材料；终端子模块未变且干净。
- 代码交付提交：`9b05cb36613f5a1ec13a1eb89bf6cfd7023b53df`，已推送 `origin/main`。
  对实际提交运行候选链接检查，0 新增错误/警告（基线已有 6 条断链被单独识别）；新鲜克隆及固定
  终端子模块初始化通过。一次 Git 远端查询遇到 TLS 握手失败，随后 GitHub Git Ref API 确认远端
  `main` 与该代码提交一致；工作区和终端子模块干净。后续仅文档记录提交不改变上述产品验证基线。
- 远端依赖告警（2026-12-11 GitHub API 实际读取）：270 条未关闭，其中 critical 18、high 60、
  medium 162、low 30；生态分布 composer 78、Go 63、npm 27、pip 102。全部 18 条 critical 的
  manifest 位于 `libraries/webtoapp/upstream/app/src/main/assets/sample_projects/`，涉及 Django、
  Fiber 和 Echo 多语言模板。该结果不证明 Android APK 存在相同数量的可利用漏洞，也不能作为
  忽略模板风险的理由；模板生成项目和其余告警的实际使用/暴露需独立分拣、升级与验证。
  本轮未更改这些依赖、上游来源锁或远端告警状态，不能把三轮业务整改当作完整供应链安全验收。
- 回滚边界：以新的修复/revert 提交回退，不重写历史、不覆盖已有用户工作；代码回退不能代替
  用户数据恢复。真机、断电/多进程、实网代理、系统云备份、Release/R8 仍为 `verification_pending`。

## 第三轮整改实施与本地验证（2026-12-11）

已针对 [第三轮企业级深度审计](03_third_round_audit.md) 的全部 **18 项发现（R3-01–R3-18）** 完成分批根因整改、正式回归验证、WebChat 资产重建同步与串行 Debug APK 构建；真机、真实多进程/断电、真实代理网络、跨 App 授权接收、系统云备份与 Release/R8 仍诚实保留 `verification_pending`。下方原始第三轮审计观察记录保持原样，不回写历史结论。

- 批次 1（恢复协议、维护状态机与候选校验，R3-01–R3-04）：`DataMaintenanceCoordinator` 升级为显式状态机（`NORMAL` / `ENTERING_MAINTENANCE` / `QUIESCENT` / `REPLACING` / `RESTART_REQUIRED` / `RECOVERY_REQUIRED`），不完整回滚或异常中止强制锁定 `RECOVERY_REQUIRED` 不再重放行，并接入 `AppDatabase.getDatabase`、`ObjectBoxManager`、`QuestionBankDatabase`、`ModelConfigManager` 与 `ExternalChatAsyncJobStore`；`RoomDatabaseFileSwapTransaction` 与 `RawSnapshotBackupManager` 改为真正 write-ahead 日志（移动/覆盖任何正式文件前先落盘 `PHASE_PREPARING` / `PHASE_SWAPPING` 与 `originalSha256`、`fsync` 回滚副本，提交后先记 `PHASE_COMMITTED` 再清理）；`RestoreTransactionRecovery.recoverPendingJournalStrict` 返回强类型 `StartupRecoveryResult`，损坏日志或无摘要可证的缺备份目标直接锁定 `RECOVERY_REQUIRED` 阻止开库；`SqliteCandidateValidator` 校验完整 SQLite 3 页头/页对齐/B-tree 页 1/WAL 帧对齐及 Android 只读 `PRAGMA integrity_check`，并覆盖 `payload/databases/` 全部候选与题库 SQLite。
- 批次 2（结果耐久提交、outbox 预算与回合终态身份，R3-05 / R3-06 / R3-08）：`ExternalChatAsyncJobStore` 保留持久化失败的已完成结果与回调状态（`STATUS_RESULT_PENDING_COMMIT`），阻断故障期间的新受理，由 `ExternalChatHttpServer` 单飞恢复循环在存储恢复后原样落盘并续投 outbox（绝不重做回合）；`tryAccept` 在受理前原子执行 outbox 条目与字节硬上限（`AsyncJobOutboxCapacityExceededException`）；`MessageProcessingDelegate` 直接以 `ChatTurnAdmissionCoordinator` 作为唯一生产受理 owner，并在释放槽位前将不可变 `ChatMessage` 终态快照发布到 `ChatTurnSubmissionReceipt.finalAssistantMessageDeferred`，`WebChatHttpBridge.handleStream` 彻底移除 `latestAssistantMessage` 与 `awaitFinalState` 全局回退。
- 批次 3（出站代理、下载 Cookie、前端守卫、分享、上传租约与虚拟 GET，R3-07 / R3-09 / R3-12–R3-15）：`WorkspaceServerSecurity.buildPinnedHopClient` 校验有效代理路由，对会绕过目标 IP pinning 的 HTTP/SOCKS 代理显式 `403` 拒放；`BrowserDownloadTransport` 逐跳更新 `currentOrigin` 消除 `A→B→A` 返跳 Cookie 错配，`BrowserDownloadSupport` 为 `NORMAL` profile 接入作用域限定 `targetCookieProvider`（`INCOGNITO`/无归属返回 `null`）；`ChatViewModel.ts` 为 `revealMessageForCurrentChat` 接入统一消息窗口代际守卫并为全部 `handleApiFailure` 传入 `activeToken`；`AttachmentViewerDialog.openFile` 接入 `FileProviderShareGuard`；`WebChatUploadQuotaStore` 新增 `UploadConsumerLease` 与持久交接 `promoteLeaseToDurableDir`，保护已提交附件不受缓存 TTL 误删；`read_file_binary` 在 Standard/Linux/SAF 后端支持底层 `max_bytes` 流式上限并由 `LocalWebServer` 强制透传。
- 批次 4（配置安全恢复、崩溃写前脱敏与图片 GC 保护，R3-10 / R3-11 / R3-16–R3-18）：`ModelConfigManager.backupAndResetCorruptedConfig` 写入 `noBackupFilesDir/kiyori_corrupted_configs` 并做 `fsync` 与回读校验，备份失败中止重置并保留原文，DataStore 重置执行记录级 CAS；`KiyoriDiagnosticRedactor` 直接委托 `KiyoriLogRedactor` 统一转义感知密钥脱敏，`CrashReportStore` 在写盘边界对全部诊断字段脱敏，`backup_rules.xml`、`data_extraction_rules.xml` 与 `FileProviderShareGuard` 同步排除 `crash-reports/`、`Kiyori/errors/` 与 `kiyori_corrupted_configs/`；`ImageDraftStore` 区分 `Complete / Incomplete / UnsupportedSchema` 引用扫描结果，草稿/水印预设/批量队列任一清单损坏时停止破坏性素材 GC 并报告阻塞项。

**2026-12-27 网页守卫复核。** W021 / G334 / F43-01 按[网页受理契约](../../doc-src/contracts/ai_execution.md#请求终态与重放)
区分派发前取消、明确拒绝和派发后待确认，复核 G335 的会话归属与 G336 的实交附件。
V43-01、V43-02、V43-03、V47-05 保持 `verification_pending`。本轮仅静态审阅，主机待联验
W017、W020，执行 `npm --prefix apps/web-chat run typecheck` 和
`node apps/web-chat/scripts/check-turn.mjs`，再核实网页构建、资产同步和实际断流。
源码夹具已补跨块 UTF-8 与 CRLF、混合上传、重试、移除、建聊迁移及定位与翻页后返回最新，仍待实跑。
撤回时保留未决状态，禁止自动补发。

| 本地验证项（2026-12-11 第三轮整改后） | 实际结果 |
| --- | --- |
| WebChat `typecheck` + `build` + `sync:android-assets` | PASS（Vite 192ms，资产已同步） |
| 前端 `ChatViewModel.ts` 实际函数守卫验证（A→B、A→B→A、旧 401） | PASS（`WEBCHAT_R3_ALL_3_GUARDS=PASS`） |
| 8 组正式 JVM 回归测试（含新增 `Round3AuditVerificationTest` 15 项） | **73/73 PASS**（0 失败、0 错误、0 跳过；逐 XML 核对） |
| 串行 Debug APK 构建（`:app:assembleDebug`） | BUILD SUCCESSFUL（2m 8s，429 任务：42 执行、387 复用） |
| 实际 Debug APK 身份与校验 | `com.kiyori / 0.1.0 / 1`，`569,038,976 bytes`，SHA-256 `078f91953b664440761b3bd6b0ed98d911a557b0ae4188d4dc9440a11ac44d9d` |
| 真机、断电/多进程恢复、实网代理、系统云备份、Release/R8 | `verification_pending` |

## 第三轮深度审计（2026-12-11）

以下为整改前的审计观察记录；后续实现与当前交付状态见上方章节。

**审计结束时，报告与本地交付验证已完成，产品整改待实施。** 报告入口为
[第三轮企业级深度审计](03_third_round_audit.md)：18 项发现（P1 9、P2 9）、
R2-01–R2-24 关闭复核、10 个工程建设工作包、最低验收矩阵、覆盖/排除清单及 Gemini 交接模板。
不得把第二轮整改的本地通过记录继续解释为所有问题已经关闭；以第三轮逐项判断为准。

第二轮整改已写入工作区，尚未提交；当前 `main` HEAD 仍为
`97b6c0005543c8a43988a7fa2e1207ce8495489b`。第三轮起点有 39 个修改/未跟踪输入文件，
其中包含第二轮报告、整改源码与测试。本轮以实际工作区为准，不用 HEAD 单独代表整改代码。
本机 ignored `work/audits/enterprise_round3/baseline.json` 保存起点路径及 SHA-256，
清单本身 SHA-256 为 `0e727d4a68ee1400ae136df35c72dd7bc11cf198ea3d98fe35294ef7800e2aaa`。

- 目标：独立确认 R2-01–R2-24 关闭程度，追查新整改的失败、并发、崩溃和资源边界，再扩展到前轮浅覆盖链路。
- 范围：维护/恢复日志、任务仓储/outbox、工作区/下载出站策略、聊天 receipt、前端/上传，以及按证据选择的相邻 owner。
- 非目标：不修产品源码，不覆盖现有改动，不升级依赖，不提交推送，不安装或操作设备、账号、远端服务。
- 路线：冻结工作区身份 → 阅读整改及消费者 → 复跑正式回归 → 合成故障/并发实验 → 独立第三轮报告与关闭矩阵 → 文档及串行 Debug 验证。
- 交付：独立第三轮中文报告，逐项给出证据等级、触发/前提、根因、建议、兼容与恢复约束、Gemini 验收要求。
- 验收：结论与当前源码对应；负面探针和产品通过测试分别解释；报告结构/链接通过；核验实际 APK 与最终产品文件摘要。
- 风险与回滚：未提交代码可能变化，收尾比对摘要；本轮项目写入仅审计文档和派生目录，本地实验仅合成数据并放入 ignored work。

| 第三轮阶段 | 当前状态 |
| --- | --- |
| 基线与进度确认 | DONE：核对第二轮记录及 54 项历史测试 XML；源码尚未提交 |
| 整改关闭复核与根因深审 | DONE：24 项关闭矩阵；18 项当前发现及触发/证据/修复/验收 |
| 定向失败/并发验证与扩展覆盖 | DONE：72 项 JVM（58 正式回归、14 负面探针），前端 6 正向条件及 2 负面场景 |
| 独立报告、文档检查与 Debug APK | DONE：640 文件零问题；串行 Debug 与完整 APK 审计通过；产品输入摘要无变化 |
| 第三轮产品整改与现场 | 待实施；真机、多进程/断电、真实代理/网络、Release 仍保留 verification_pending |

第三轮新增 R3-16–18 在中断恢复后独立核实：崩溃原文先落盘、诊断导出转义秘密漏尾、
损坏图片清单未阻止素材 GC。探针只使用临时合成数据；生产 Cookie provider 未接线的
R3-12 明确列为潜在路径，不能表述为当前已泄漏。

- 串行 Debug：BUILD SUCCESSFUL，1m 8s，429 任务（38 执行、391 复用）。
- APK：569,038,976 bytes；`com.kiyori / 0.1.0 / 1`；arm64-v8a。
- APK SHA-256：`a84f6b0c21dfb4afd41c81a20495e75b3990624fbb015e53f3ed8741766bcf89`。
- 完整实包审计：独立当前配置 keystore 公共证书锚点、V2 单 signer、ZIP/ELF 16 KB、88 库及 JNI/运行输入等合同通过；不表示设备或正式发行通过。
- 本轮仅报告/专项入口/派生目录及 ignored 合成材料；未改产品实现、未提交推送、未安装部署。

## 第二轮深度复审（2026-12-11）

以下保留该次审计结束时的观察；第二、三轮整改和最终提交状态见本页上方章节。

当前复审基线为 `main` / `97b6c0005543c8a43988a7fa2e1207ce8495489b`，起点工作区干净。
本轮独立报告为 [第二轮深度审计](02_post_remediation_audit.md)，不改写第一轮的历史发现与整改声明。
中断前已形成 22 项初稿；恢复后补查下载、扩展生命周期、启动、记忆、JNI 与交付链，
现登记 **24 项发现（P1 13、P2 11）**，并给出 F01–F32 关闭复核、12 个企业级建设方向、
实施取舍、故障验收矩阵和 Gemini 交接要求。

- 目标：重新核对 F01–F32 的关闭程度，检查整改回归，继续挖掘数据、安全、并发与性能问题。
- 非目标：不修改产品实现，不升级依赖，不提交推送，不改变设备或生产状态。
- 路线：审查 59 文件整改差异 → 追踪关键 owner 与失败路径 → 用合成数据进行定向实验 → 编写新报告与验收矩阵。
- 验收：每项结论有当前代码证据；区分局部修复与完整关闭；校验文档并串行构建 Debug APK。
- 风险与回滚：本轮仅变更审计文档及派生目录；本地探针放在忽略的 `work/audits/`，不默认提交。
- 状态：第二轮审计报告与本地交付验证已完成；24 项产品问题尚未实施修复。前轮“整改实施 DONE”是先前阶段声明，第二轮已证实多项未闭环及新回归，不能继续作为当前全部关闭结论。

本轮已核对 54 项 JVM 检查的实际 XML：39 项既有测试通过，15 项负面探针复现成功；
3 项前端函数实验及 SQLite 机制实验复跑结果一致。负面探针通过表示缺陷存在，
不是产品正确性通过。文档、最终 APK 和完整交付状态见第二轮报告第 13 节。

- 文档检查：639 文件、0 问题；派生目录与本轮基线检查通过。
- 串行 Debug：BUILD SUCCESSFUL，1m 32s；429 项任务，40 执行、389 复用。
- APK：569,038,976 bytes；`com.kiyori / 0.1.0 / 1`；arm64-v8a；apksigner v2 验证通过。
- APK SHA-256：`255949f75edf1c1d143cf901d81a52de62973d6ec64718e77a663855a3cc1abb`。
- 包体实测：native、assets、DEX 占 APK 92.27%；具体条目及保留消费者见报告第 14.4 节。
- 本轮仅写报告、专项索引与文档目录，未修改产品实现、提交、推送、安装或部署。

本专项交付基于源码与本地检查的审计报告，供维护者及 Gemini 复核、排序和实施。
审计起点为 `main` / `298b3a20c34b390bcba98b07616c50de0a6d1018`，开始时工作区干净。

## 任务契约

- 目标：主动发现缺陷、可靠性风险与有证据的优化机会，并给出可执行修复与验收标准。
- 范围：原生 Android、现有 Rust/JNI、WebChat、扩展与外部入口、数据与备份、浏览器、下载、资源管理及工程交付。
- 非目标：本轮不修产品代码、不升级依赖、不提交推送、不部署、不操作设备或远端服务。
- 交付物：详细中文报告，含证据等级、优先级、触发条件、影响、根因、建议、验证矩阵与 Gemini 交接要求。
- 验收：逐项核对源码调用链；对适合安全本地复核的问题执行定向实验；检查报告链接与结构；按仓库规则构建并核验 Debug APK。
- 授权：仅项目读取、本地验证、审计文档和控制面日记写入；任何后续实现独立授权。

## 阶段与风险

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| 发现 | 读取项目合同，确认 Git 基线与模块边界 | DONE |
| 审计 | 检查高影响入口、数据链、并发、性能与交付体系 | DONE |
| 复核 | 排除已有防护、错误推断与重复发现，执行定向检查 | DONE |
| 交付 | 生成报告、目录、文档检查及 Debug 构建 | DONE |
| 上一轮整改提交 | 先前声明完成 F01–F32 与 O04/O09；第二轮发现多项残留及回归 | 已提交历史，不能视为全部关闭 |
| 第二轮复核与扩展 | 24 项发现、旧项关闭矩阵、企业级路线及交接 | DONE：报告及本地交付验证 |
| 后续整改 | 按第二轮根因组独立修复并执行失败/并发/恢复验收 | DONE（本地源码、54 项 JVM 回归、WebChat 5 项行为与 Debug APK 均通过；设备/真实网络项保留 verification_pending） |
| 现场验收 | 真机多 App 广播、真实网络抓包、大题库/长流性能实测 | verification_pending |

源码证据不能代替设备复现或线上验收。涉及系统广播、OEM 生命周期、实际吞吐、内存峰值和
外部服务的项目必须保留 `verification_pending`，不能将构建与本地测试通过写成设备/线上已验收。

## 交付入口

详见 [完整审计报告](01_audit_report.md)。报告含 32 项发现（P0 2 项、P1 15 项、P2 14 项、
P3 1 项）、12 项改进建议、42 个源码导航入口、分批实施方案、验收矩阵与 Gemini 交接要求。

## 本轮验收

### 审计阶段（2026-12-11）

- formal readiness：PASS；WebChat typecheck：PASS。
- 审计查询/删除 Python 测试：7 项通过；Rust SSE：8 项通过。
- 离线探针：确认 NanoHTTPD 正文约定；复现 WebChat 无终态 EOF/未闭合尾帧行为。
- 文档检查：637 文件、0 问题，派生目录仅增加本专项导航。
- Debug：BUILD SUCCESSFUL，4m 39s；429 项任务，49 执行、380 复用。
- 最终 APK：569,038,971 bytes；`com.kiyori / 0.1.0 / 1`，arm64-v8a；SHA-256：`30cb5088fd09368b99c62e00befecd5b760029b7987f5c6b3d7624f3a2726ead`。

### 全面企业级整改阶段（2026-12-11）

- **F01–F03 / F12(工作区) / O04(Eruda)**：`LocalWebServer` 收敛至 `127.0.0.1` loopback、引入切换工作区自动轮换的随机预览租约（Header + `HttpOnly; SameSite=Strict` Cookie）与可信 Origin 校验；移除 `/api/proxy` 无条件附加全局 `CookieManager`、改为有界原始字节流转发（杜绝 `postData` 当本机文件路径读取）并增加逐跳重定向 SSRF 防护；静默文件改为有界流式 + Range + 零正文 `HEAD`；移除外部未固定 CDN Eruda 自动注入；同步修复 `WebViewHandler` 静默授予 WebView 权限与 `WorkspaceManager` 租约加载。
- **F04–F12 / F29**：`ExternalHttpApiPreferences` 新增默认关闭的 `allowLanAccess`（默认 `127.0.0.1` 回环）与 `intentIntegrationEnabled` 开关、`tokenGeneration` 轮换计数，并将 Bearer Token 迁入 `noBackupFilesDir` 的 AndroidKeyStore AES-GCM 密文文件；`ExternalChatReceiver` 与 `WorkflowTaskerReceiver` / `WorkflowRepository` 强制外部调用开关 + 常量时间令牌认证 + 限流/去重/凭据剥离，取消无目标隐式结果广播；`WebChatHttpBridge` 绑定令牌代际撤销附件 URL、对 HTML/SVG 等活动附件施加 `sandbox` CSP + `nosniff` + `Content-Disposition: attachment`、上传前检查总长度与全局配额并流式输出附件；`ExternalChatHttpServer` 落地 `ExternalChatAsyncJobStore` 幂等受理、重启中断恢复、退避回调重试与状态查询接口 `GET /api/external-chat/jobs/<requestId>`。
- **F13–F16 / F32**：更新 `backup_rules.xml` / `data_extraction_rules.xml` 排除模型与外部 HTTP 凭据 DataStore；题库向量 API Key 迁入 `noBackupFilesDir` 的 Keystore 密文库；新增全局 `KiyoriLogRedactor` 接入 `KiyoriLogger` 与 `MCPStarter`；`SkillManager` 与 `McpPluginFiles` 统一接入 `ArchiveExtractionBudget` 防 ZIP 炸弹；新增 `FileProviderShareGuard` 拦截内部敏感目录共享；清理零引用的 `ArchiveUtil.kt`。
- **F17–F23**：`RoomDatabaseBackupManager` 改为 `VACUUM INTO` / 校验 `wal_checkpoint(TRUNCATE)` 一致性快照 + 只读 `PRAGMA integrity_check` 后原子发布；`RoomDatabaseRestoreManager` 与 `RawSnapshotBackupManager` 增加恢复前完整性与版本校验、旧 `-wal/-shm` 清理、失败完整回滚及 `ChatBackupSettingsScreen` 强制重启；`ModelConfigManager` 损坏配置拒绝静默覆盖并保留原记录；`QuestionBankVectorIndex` 引入完整嵌入空间指纹（归一化 endpoint + model + schema）与不可变代际文件 + 单指针原子提交；`tools/webtoapp/integration.py` 移除 App Studio 破坏性数据库迁移。
- **F24–F28 / F30–F31 / O09**：`ChatHistoryDelegate` / `ChatServiceCore` 新增原子 `createNewChatAndReturnId`、`attachmentsOverride` 冻结请求与 `cancelMessage(chatId, expectedTurnId)` 冻结回合取消；`ExternalChatRequestExecutor`、`StandardChatManagerTool`、`WebChatHttpBridge` 全链路消除串会话、共享草稿污染与旧流误杀新回合，并将 WebChat 流式推送优化为 O(1) 增量 delta + 节流结构化投影；WebChat `chatApi.ts` 实现严格 SSE 终态状态机，`ChatViewModel.ts` 增加代际/令牌/会话守卫与 `AbortController`，新增 `clipboard.ts` 解决局域网 HTTP 复制异常并提供明确反馈；同步重构 WebChat 静态资源与 `ExternalHttpChatSettingsScreen` 安全配置 UI，修正 `01_brand_and_compatibility.md` 版本漂移。
- **本轮验证结果**：
  - WebChat `typecheck` + `build` + `sync:android-assets`：PASS。
  - WebChat SSE F27 行为探针（完整终态、无终态 EOF、未闭合尾帧、终态后事件）：3/3 项 PASS。
  - Android 定向 JVM 行为测试（`WorkspaceServerSecurityTest`、`EnterpriseSecurityHardeningTest`、`ExternalChatRequestBodyReaderTest`）：19/19 项 PASS。
  - `check_formal_readiness.py --require-main`：PASS；`check_documentation.py`：637 文件、0 问题。
  - 串行 Debug APK 构建（`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`）：BUILD SUCCESSFUL（2m 49s，429 项任务：44 执行、385 复用）。
  - 最终 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，569,038,971 bytes，`com.kiyori / 0.1.0 / 1`，SHA-256：`1446e30db792eadd65d3f6a2d4a1a8fed6886c5baff034b0f1b7b9b660b5c8e5`。
  - 真机多 App 广播、真实网络与线上服务验收仍保留 `verification_pending`。

### 第二轮整改实施与回归验收（2026-12-11）

基于基线 `main` / `97b6c0005543c8a43988a7fa2e1207ce8495489b`（未提交，待维护者审阅授权提交），按根因分批修复 [第二轮深度审计](02_post_remediation_audit.md) 登记的全部 **24 项发现（R2-01 至 R2-24）**，并把修复前失败的负面探针全部转化为正式正向/负向/并发回归验证：

- **批次 1（数据保护与恢复完整性：R2-01 ~ R2-05、R2-13）**：
  - `ArchiveExtractionBudget.kt` 引入 `NonClosingOutputStream`、`CountingInputStream`、`copyStreamWithLimit`、`onEntryFinished` 与 `drainSkippedEntry`；修复 `RoomDatabaseBackupManager.writeZip` 与 `RoomDatabaseRestoreManager.writeStreamToFile` 关闭包装流后 `fd.sync()` 抛 `SyncFailedException` 的确定性回归，并闭合 `SkillManager`、`RoomDatabaseRestoreManager` 与 `RawSnapshotBackupManager` 流式 ZIP data-descriptor 压缩比与跳过条目预算。
  - 新增 `DataMaintenanceCoordinator.kt`（全局维护窗口写屏障、持久化恢复事务日志 `RestoreTransactionRecovery`、`SqliteCandidateValidator`）并接入 `KiyoriApplication.onCreate` 主进程最早期与 `AppDatabase.getDatabase`；修复 `RoomDatabaseFileSwapTransaction` 与 `RawSnapshotBackupManager` 回滚失败删除 `rollbackDir` 的风险（回滚不完整时保留副本与持久化 journal 供启动恢复），修复旧 SQLite 分支在写事务内 checkpoint 自锁，补齐 `AppDatabase.validateStagedRoomMigrationCopy` 隔离迁移/身份校验及 `RawSnapshot` 全候选数据库魔数校验。
- **批次 2（异步任务唯一 Owner 与 Outbox：R2-06 ~ R2-09）**：
  - `ExternalChatAsyncJobStore.kt` 升级为先落盘（`fd.sync()` + 唯一 `.tmp` + 原子 move）后提交内存、写失败显式抛 `AsyncJobPersistenceException`、损坏文件保留并抛 `AsyncJobStoreCorruptedException`（提供显式 `quarantineCorruptedStoreAndReset`）；分离 `maxActiveJobs` 与 `maxTerminalHistoryJobs`（活跃及待投递 outbox 任务永不被历史淘汰）；提供 `getSharedInstance` 单一进程级 owner 避免 `ExternalChatHttpServer` 切端口/LAN 重建产生竞争 store；完善持久化单飞 outbox（`CALLBACK_RETRY_WAIT`、`CALLBACK_PERMANENT_FAILED`、重启恢复调度与 `interrupted` 明确错误结果）。
- **批次 3（出站网络、工作区租约、下载凭据与取消、分享守卫：R2-10 ~ R2-14、R2-22 ~ R2-24）**：
  - 新增 `OutboundCredentialPolicy.kt` 共享纯 origin/凭据策略；`WorkspaceServerSecurity.kt` 补齐 `192.0.0.0/24` 与 `198.18.0.0/15` 并新增连接层绑定验证地址的 `createPinnedValidatingDns`；`LocalWebServer.kt` 接入连接层 DNS 绑定、跨源剥离敏感头与禁止带凭据 HTTPS→HTTP 降级、彻底移除 `__kiyori_ws_lease` Cookie 授权改用严格同端口 `X-Kiyori-Workspace-Token` 请求头（配合 `WebViewHandler` 宿主同端口拦截与 HTML 同源闭包），虚拟工作区改为先 `file_info` 零正文 `HEAD` 与体积硬上限。
  - `FileProviderShareGuard.kt` 对齐 `KiyoriPaths` 实际内部私有目录并统一接入 `StandardFileSystemTools`（`openFile`/`shareFile`）、`WebViewHandler`、`BrowserDownloadSupport`。
  - `BrowserDownloadTransport.kt`、`BrowserDownloadM3u8Runtime.kt` 与 `BrowserDownloadSupport.kt` 禁用盲目自动重定向，改为受控逐跳跨站凭据过滤并通过 `probe.effectiveHeaders` 贯穿主下载与 HLS 子资源；新增任务级活跃 `Call` 注册表与取消观察者及可取消退避等待，实时打断阻塞读取与重试循环。
- **批次 4 & 5（回合 Receipt、前端请求上下文、SSE 协议、配置闭环、工作流授权顺序、日志脱敏与上传配额：R2-15 ~ R2-21）**：
  - 新增 `ChatTurnSubmission.kt`（原子准入 `ChatTurnSubmissionReceipt` / `ChatTurnAdmissionCoordinator`）接入 `MessageProcessingDelegate`、`MessageCoordinationDelegate`、`ChatServiceCore` 与 `WebChatHttpBridge`，彻底取代 `preflightStream` 猜测；新增进程级 `WebChatUploadQuotaStore.kt` 实现解析前原子配额预留与重启目录盘点。
  - WebChat `chatApi.ts` 重构为独立于网络分块的逐帧 SSE 状态机（单未闭合帧上限、终态立即结束并 `reader.cancel()`、`fatal: true` UTF-8 校验）；`ChatViewModel.ts` 为 `loadNewerMessages`、`sendPreparedMessage`、`uploadFiles`、`syncActivePromptForChat` 全面补齐代际/令牌/会话守卫；已完成 `typecheck` + `build` + `sync:android-assets`。
  - `ModelConfigManager.kt` + `ModelConfigScreen.kt` 补齐 `Ready / Missing / Corrupted` 状态模型与损坏告警/备份原文并重置闭环；`WorkflowRepository.kt` 改为先认证后消费按主体/工作流隔离的去重与限流；`KiyoriLogRedactor.kt` 升级为 JSON 转义感知脱敏。
- **本轮验证证据（2026-12-11）**：
  - 修复前基线复现：SQLite 机制探针复现事务内 `database table is locked`；WebChat `web-probe.mjs` 复现 3 项前端缺陷（修复后原负面探针首项即转为失败，5 项正向/负向行为回归全部 PASS）。
  - WebChat `typecheck` + `build`（232ms）+ `sync:android-assets`：PASS；Node 行为回归（2.4 MiB 合并分块 vs 8 KiB 分块、终态不等待 EOF 并 cancel、无终态 EOF 报错、非法 UTF-8 报错、`loadNewerMessages` 跨会话拦截）：5/5 PASS。
  - Android 定向 JVM 回归单元测试（真实 XML 核验，0 failures / 0 errors / 0 skipped）：**54/54 PASS**（`WorkspaceServerSecurityTest` 4、`EnterpriseSecurityHardeningTest` 9、`ExternalChatRequestBodyReaderTest` 6、`Round2AuditVerificationTest` 13、`BrowserDownloadTransportTest` 20、`Round2DownloadVerificationTest` 2）。
  - `check_formal_readiness.py --require-main`：PASS；`check_documentation.py`：PASS。
  - 串行 Debug 构建（`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`）：**BUILD SUCCESSFUL**（2m 39s，429 任务：42 执行、387 复用）；单 Debug launcher、脚本代理与 player runtime 包装校验通过。
  - 实际 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，`569,038,976 bytes`，`com.kiyori / 0.1.0 / 1`，minSdk 26，SHA-256：`a84f6b0c21dfb4afd41c81a20495e75b3990624fbb015e53f3ed8741766bcf89`。
  - **仍保留 `verification_pending` 的边界**：真机 Room 完整迁移往返与低版 SQLite 引擎实测、真机 WebView 多窗口/历史切换与代理/DNS 实网测试、多 App 广播/OEM 后台生命周期、长流与大题库实机性能压测、Release/R8 与生产安装验收。

## Android 系统备份排除候选（W018 / G178）

- 按[存储契约](../../doc-src/contracts/platform_storage.md#android-系统备份排除)同步旧版、云备份和设备迁移规则。
  `BackupEntryPolicyTest` 逐渠道核对清单资源、凭据与伴随文件、恢复日志及普通资料对照。仅核声明，不读取用户数据。
- W003 为验收前置。V23-01、V47-04 及 V23-02 的隔离设备传输仍为 `verification_pending`。
  原始快照出入、旧凭据迁移和 Room 动态事务目录另验。回退时保留敏感文件排除，不删除已有资料。
