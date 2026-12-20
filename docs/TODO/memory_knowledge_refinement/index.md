---
status: verification_pending
---

# 记忆与知识库重构

## 2026-12-21 第二轮工具链与检索设计

起点为干净的 `main / cc17618aa`。新报告暴露扩展的真实宿主调用路径与隔离测试之间的差距。
先验证从桥接输入到写库回执，再校准检索，最后验证打包结果。回滚点为本轮起点，不改变数据库结构、版本号、包名和角色权限，不导入用户原始记录。

| 问题 | 设计与边界 | 验收 |
| --- | --- | --- |
| BUG-01 | 在 JS 桥按实际内置工具名称分离网络脚本传输身份和记忆参数。保留网络工具可信身份，记忆参数仍使用严格白名单，宿主角色优先 | 带真实可信参数解析 JSON，十种扩展操作进入执行器并核对临时 ObjectBox 状态。伪造角色和未知参数仍失败 |
| BUG-02、03 | 区分自动签发的查询游标和兼容具名已读集合。前者绑定空间、角色、筛选、排序和检索配置，失效或错用明确报错。后者明确告知新建与跨查询去重 | 变更页大小与字符预算可续查，切换条件不可误用，预算失败不消耗结果 |
| BUG-04、06、07、12 | 仅带过滤条件可浏览，正阈值只用于打分检索。明确总量、当前页、未读量、预算省略与历史时点无记录 | 原始调用配对证实 6 条来自 `SQL*` 且有续查提示，5 条来自 `SQLite`。用同一查询改变预算和页大小验证 |
| BUG-05、10、11 | 区分编号、通配和字面搜索。编号折叠连接符并验证边界，优先完整字面命中，抑制中文长句的孤立弱匹配。保留显式多词查询 | 型号正反向与长编号干扰、字面星号、无关长句、标题和正文召回 |
| BUG-08、09、13、14 | 中文标题采用语言排序和稳定次序，读取时对大小写近似提供安全消歧提示，修改仍需精确身份。文档查询增加命中位置并保持块原文。关系参数明确正整数 | 直接读取、重名、隐藏条目、完整文档、元数据和打包 JS 对齐 |

执行 `:app:testDebugUnitTest` 专项、扩展编译与 Node 测试、文档和正式准备检查，串行执行 `:app:assembleDebug` 并核验签名、DEX 和包内脚本。
人工真机、真实模型与云端服务验收单列。只提交本轮代码、测试、正式说明和专项记录。

### 代码与复核重点

- `JsNativeInterfaceDelegates.parseToolCall` 在构造 `AITool` 前分离传输身份。`MemoryToolContractAndSecurityTest`
  从可信脚本参数、JSON 解析到实际工具和隔离 ObjectBox 核对十种操作。脚本编译产物到 `toolCall` 由 Node 独立验证。
  不修改真实用户档案或测试库，保留现有角色和可见性检查。
- `MemoryToolArguments` 统一预检和执行前校验，`MemoryQueryCursors` 管理生命周期和已发布结果。
  对报告的无效 ID 复现区分两种情况。未知的 `mq1_` 续查值报错，既有 SDK 自定义名称仍能创建跨查询集合并明示首次创建。
  报告中两次查询的原始请求不同，新增同条件下调整预算与页大小的回归，核对去重及未读量。
- `MemoryLexicalTerm` 复用同一词法规则。`MemoryRepository` 仅在对应通道启用时计算标签、向量候选和排序所需激活度，
  按请求复用认知快照。范围读取测试用两个各 130 块的文档逆序插入，核对计数、末块、越界、排序和父条目隔离。
- 验收时请从已启用的扩展执行创建、按 UUID 核对、修订、建链与删除预览。在不同角色中复用同一游标应被拒绝。
  复测长会话应记录文档大小、工具轮数、各阶段耗时、温升与渲染帧，勿将离线测试换算成设备加速比例。

### 本轮离线验收

2026-12-21 完成以下检查。测试轮次存在重叠，数量不相加。

- `:app:testDebugUnitTest` 先跑桥接与工具合同 17 项、记忆专项 121 项，最终扩展到记忆、聊天、审计、
  流式处理、网络代理与扩展等 108 套 751 项，失败、错误和跳过均为 0。
- `tsc -p extensions/tsconfig.json --noEmit`、记忆脚本单独编译和 `node --test tools/example_packages/builtin_reliability.test.mjs` 32 项通过。
- `check_formal_readiness.py` 通过。`check_architecture_boundaries.py` 未通过，共 291 条，按规则、路径和引用目标与上轮产物比对，忽略行号后无增减。
- 串行 `:app:assembleDebug` 成功，`audit_android.py` 核验基线签名。包名 `com.kiyori`，版本 `0.1.0`（1）。
  APK SHA-256 为 `f626a39940f382667f2f6f91c36da79f8c0604ba6fe2ac390802801c281c9e3c`。
  DEX 中核实游标、词法匹配、历史空结果、大小写提示和定位标记。唯一入包记忆脚本与编译结果及两份仓库脚本逐字节一致。
- 真机安装、真实模型调用、个人档案写入、云端检索及长会话温升、帧率和导出耗时仍为 `verification_pending`。

## 2026-12-21 记忆工具、检索体验和长任务

起点为干净的 `main / 57c0c2c24`。按用户提供的测试及长对话现象核查实际生产入口。
不提交用户数据，不更换稳定协议名、数据库身份或应用版本。回滚点为本轮起点，
保留原有权重与备份读取能力。设备和真实模型复测保持 `verification_pending`。

1. 对照 F-01 至 F-18 核查扩展清单、JS 包、宿主工具、检索与写入事务，覆盖实际分发物。
2. 提供可解释的检索预设与高级调整，保留自定义参数，明确云端使用条件。
3. 覆盖长消息、多轮工具和诊断导出，保留审计证据与失败可见性。
4. 验证定向测试、文档、APK 与精确 Git 差异，在授权范围提交并核对远端。

### 缺陷与决策

以下编号用于对应外部测试问题，复测使用仓库自建数据。用户记录、导出正文与凭据均不入库。

| 编号 | 本轮处理 | 复核入口与限制 |
| --- | --- | --- |
| F-01 | 按创建、实际记录、有效期、正文起点与替代边界判定历史可见性 | `MemoryWriteAtomicityAndGovernanceTest` 验证同名与未来版本。原地覆盖的旧正文不伪造，优先 `supersedes_uuid` |
| F-02 / F-03 / F-16 | 打通分类、置顶、归档、AI 权限、有效期、内容类型和日记状态 | `MemoryToolContractAndSecurityTest`。显式 `category=decision` 保存决策，`source` 保留来源，既有数据不凭来源重新分类 |
| F-04 / F-18 | 分块只允许一种定位，序号从 1 开始，拒绝无效分块及不适用参数 | 摘要查询和试搜不强化，成功精读可选 `reinforce=false`。按实际文档与普通条目分开处理 |
| F-05 / F-06 / F-14 | 精确编号、分数、命中数、筛选范围、空结果原因、阈值、预算和并发去重游标 | `total` 在翻页前计数，`tags` 任一匹配，标题排序沿用协议，`snapshot_id` 兼容受限自定义 ID。时间切片不显示当前全库总量 |
| F-07 / F-09 / F-15 | 关系端点支持双 UUID，校验自环、重复、缺失 ID 和页大小 | 同标题跨目录、权限和真实回执由工具测试覆盖 |
| F-08 / F-10 / F-11 / F-13 | 严格检查范围和阶段，写入核对修订号，正文未变不增加版本，日记完结后须主动重开，删除回执带解析后的标题 | 标题去两端空白后保留大小写，旧条目不自动归并。`MemoryDiaryPolicyTest` 涵盖旧格式和空收尾 |
| F-12 | 创建时提示可能矛盾的近似记录，读侧显示允许访问的显式冲突 | 启发式提示可能漏报或误报，不让模型自行裁定或覆盖 |
| F-17 | 目录可分页列举、统计可见记录，批量删除先预览并在写入时核验整组目标 | 用户通过「审阅与活动」批准提案，工具不获得自我审批权限 |

### 检索交互与扩展

- 四套预设和权重解释位于记忆库设置，沿用既有按空间配置。试搜读取草稿，不改变保存状态。
  精确查找和接续项目均可离线。云端方案显示发送范围与配置前置条件。
- 保留工具路由和权限标识，区分预览、删除、归档、恢复、停用 AI 等动作标题。
  共用绑定角色与检索策略，扩展无单独环境变量。使用方式见[用户说明](../../user-guide/memory_knowledge.md)与[扩展 API](../../doc-src/package-dev/memory.md)。
- 列表按当前结果一次计算子目录数、认知状态和日记摘要，取消过期试搜与延后统计。预览避免切断代理对。
- `MemorySettingsInteractionTest` 在 360 × 720 的 Robolectric 环境验证云端禁用、试搜草稿、离开确认、手动调权和保存。
  `MemoryToolSchemaTest` 对照双语原生声明与打包清单，`MemorySearchPresetTest` 验证权重及识别规则。
  八套语言资源核查 360 个记忆库键及格式参数。扩展 TypeScript 定向编译通过，`node --test tools/example_packages/builtin_reliability.test.mjs` 通过 32 项。

### 本地核对记录

2026-12-21 运行 `:app:testDebugUnitTest`，覆盖记忆、ObjectBox 身份、工具提示、扩展契约、
抽屉、聊天历史、工具轨迹、Markdown、审计与消息处理相关筛选项。扩大回归一轮共 103 套、
703 项通过，零跳过。完整过程与交付校验另按候选提交核实，不能以该数字代表全仓测试。

`check_architecture_boundaries.py` 在独立的起点副本和本轮实现上均报告 291 条问题。
仅归一化引用位置的行号，保留路径、规则、目标及重复次数，比较后无新增或消失项。
全仓架构门禁仍未通过。实际温升、掉帧及审计耗时见[性能专项](../runtime_performance_refinement/index.md)。

### 复测边界

真实设备需分别测全新库、现有数据、启用云端索引和授权关闭后的回读。选取同名不同目录、精确编号、过期记录和一条完结日记，用实际角色复核读写回执和试搜内容。
关闭 AI 后重新检查列表、关系、统计和写入。设备与实际模型结果仍为 `verification_pending`。

## 2026-12-20 全栈一致性加固、待确认审阅治理与自适应主从 UI 重构轮

起点 `main / e236addd8`，工作区干净；用户授权独立优化并深度重构记忆库架构、AI 工具与 UI，完成后全部提交推送。
实现、定向回归测试（23 套件 108 项）、TypeScript 类型检查、中英文资源对齐检查、文档与正式开发准备检查、以及串行 Debug APK 构建已完成，真机运行现场与真实模型调用保持 `verification_pending`。

- 目标：彻底修复跨目录/跨类型自动提取覆写、创建+替代部分成功、双份合并实现、角色身份伪造、自动保存候选滞留与覆盖截断、副本导入 `cog.supersedes`/`cog.superseded_by` 未重映射、历史 `as_of` 查询排除已替代事实、`include_archived=true` 语义反转、严格 `char_budget` 预算超限、列表刷新全空间洞察阻塞及 JS 桥接真值丢失等 18 项跨层问题；同时将记忆库升级为面向人机协同治理的全新系统，新增「待确认与活动中心」、单条「允许 AI 使用」开关、统一「全部」视图与 `>= 720dp` 宽屏双栏主从工作区。
- 非目标：不改 ObjectBox schema/UID（`apps/android/objectbox-models/default.json` 保持零变更），不增删或改名既有 12 个记忆工具且不混入 `update_user_profile`，不改动 `versionName = "0.1.0"` / `versionCode = 1`，不改根 `README.md` / `README.en.md`，不触碰 `libraries/terminal`，不操作真机或调用真实远端模型。
- 关键设计：
  - 领域与治理存储：`MemoryCognitivePolicy` 复用既有 `Memory.properties` 扩展 `cog.superseded_at`、`cog.revision`、`cog.ai_enabled`、`cog.recorded_at`、`cog.origin`、`cog.evidence_ref`、`cog.project_scope`，并修复 `isValidAt(atMs)` 右开替代边界与未来生效判断；`MemoryLibraryPolicy` 新增浏览专用 `ALL` 视图键与 `ArchiveVisibility`（`ACTIVE_ONLY` / `ARCHIVED_ONLY` / `ALL`）；新增空间级原子落盘 `MemoryGovernanceStore`（`filesDir/memory_governance/<space>/governance.json`）承载 `MemoryProposal` 审阅队列、拒绝证据指纹防重及可撤销 `MemoryActivityEvent` 活动账本。
  - 仓储事务、合并、导入与调度：`createMemory(..., supersedesUuid)` 单事务原子提交并原生支持同名事实替代，未来生效（`validFromMs > nowMs`）不提前归档旧事实；`updateMemory` 合并 `newArchived`/`reinforce`/`newAiEnabled`/`expectedRevision` 为单事务 CAS 更新；`mergeMemories` 统一委托给唯一原子实现 `mergeMemoriesByUuids`（先校源、先算嵌入再进锁与事务）；`setArchived(false)` / `moveMemoriesToFolder` / `deleteFolder` 在事务内原子校验目标活跃标题唯一性；`runSearchMemoriesWithDebug` 修复 `validAtMs` 与 `excludeExpired` 联用时按 `validAtMs ?: nowMs` 评估有效性的根因缺陷；`importMemoriesFromJson` 增加 `previewImportJson` 预览与 `CREATE_NEW` 两阶段 UUID 重映射；`MemoryAutoSaveScheduler` 启动先恢复超时 `processing` 候选且仅清理窗口真实覆盖的候选；`MemoryLibrary` 严格仅匹配活跃普通 `memory`，按 `REVIEW_FIRST`（默认）/ `DIRECT_NEW_ONLY` 路由至审阅队列。
  - 12 个 AI 工具与 JS 桥接：`MemoryQueryToolExecutor` 强制运行时 `callerCardId` 优先且拒绝越权伪造（`POLICY_DENIED`），`query_memory` 支持 `visibility=active|archived|all`、严格 UTF-16 `char_budget`（首条超限返回 `BUDGET_TOO_SMALL` 不污染 snapshot）、排除 AI 停用条目并附带知识分块摘要；`get_memory_by_title` 校验 AI 权限与分块参数互斥并支持 `reinforce=false`；`update_memory` 禁止 `chunk_index` 与元数据混用并映射修订冲突为 `REVISION_CONFLICT`；`memory_folders` 先校验分页参数再执行写操作；`JsTools.kt` 改用 `!== undefined && !== null` 防止空字符串/`false`/`0` 丢失，并同步 `extensions/types/memory.d.ts`、`results.d.ts` 及中英文工具提示词（补齐 `update_memory_link` / `delete_memory_link`）。
  - ViewModel 与 Material 3 自适应 UI：`MemoryViewModel` 将全空间洞察解耦为独立可取消后台任务，默认启动视图可配置为「全部」，筛选/标签/排序变更不再静默提交未确认搜索草稿，搜索模拟统一使用 `MemoryQueryResultData.toString()` 负载；新增两标签「待确认与活动中心」（`MemoryReviewSheet`，含红绿 `−`/`+` 对照、行内修订、保留历史开关、批量确认新增及一键撤销）、共享白盒化详情检查器（`MemoryDetailPane`，含「允许 AI 使用」开关、来源标识与双向版本演进跳转）、精简 4 语义动作顶栏、内联筛选/刷新行、防溢出自适应多选操作栏与 `>= 720dp` 双栏主从布局，严格复用 `KiyoriModalBottomDrawer` / `KiyoriAlertDialog` / `KiyoriCompactTextField`。
- 风险与回滚：关注旧设备大库首次加载与洞察刷新耗时、宽屏/窄屏旋转与大字体排版、多轮对话真实模型对 `visibility`/`expected_revision`/`char_budget` 的遵循度。回滚本轮提交即可恢复，ObjectBox schema 未变化，新增属性全部落在标准 `MemoryProperty` 中，治理 JSON 独立存放不影响旧版本读取。

### 2026-12-20 本轮验证证据

2026-12-20 本地验证（均通过）：

- 记忆库与 UI 契约单元测试（`.\gradlew.bat :app:testDebugUnitTest --tests "*Memory*Test" --tests "*KiyoriBottomDrawerMigrationContractTest" --tests "*KiyoriDialogAndFieldContractTest" --tests "*KiyoriModalBottomDrawerContractTest" --no-daemon --console=plain`）：
  23 个测试套件共 **108 项测试全部通过**（0 失败、0 错误、0 跳过），包含新增的 `MemoryWriteAtomicityAndGovernanceTest`（8 项：同名原子替代与历史 `as_of`、未来生效不提前归档、统一合并源校验与边重定向、恢复/移动/删目录标题冲突、AI 开关检索与邻接隔离、导入预览与 `CREATE_NEW` 两阶段 UUID 重映射、提案审批/拒绝指纹防重/活动撤销、自动保存租约恢复）及 `MemoryToolContractAndSecurityTest`（6 项：`caller_card_id` 越权拒绝、`visibility`/预算/AI 停用隔离、`get_memory_by_title` 互斥与 `reinforce=false`、`update_memory` 混参拒绝与 `REVISION_CONFLICT`、`memory_folders` 写前分页校验、`JsTools` 桥接非空校验），以及 `KiyoriBottomDrawerMigrationContractTest`（1 项）、`KiyoriDialogAndFieldContractTest`（3 项）、`KiyoriModalBottomDrawerContractTest`（2 项）。ObjectBox 输出 `[ObjectBox] ID model file unchanged: default.json`。
- TypeScript 扩展类型声明检查（`.\node_modules\.bin\tsc.cmd --noEmit --skipLibCheck --target ES2020 extensions/types/memory.d.ts extensions/types/results.d.ts`）：通过（退出码 0）。
- 中英文资源键对齐：`values/memory_library.xml` 与 `values-en/memory_library.xml` 共 305 键完全一致（0 差集）。
- 串行 Debug APK 构建（`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`）：通过（2m 25s，430 任务），`verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging` 全部通过。
- Debug APK 产物：`build/android/app/outputs/apk/debug/app-debug.apk`，生成于 `2026-12-20 23:56:30 +08:00`，`591,224,880` 字节，SHA-256：`b31823db74cafeb256ab0bfdbe842aaa70de86bc7824446194b79730a9ac27d2`。
- 文档与正式准备检查：`check_documentation.py --repository . --base e236addd8` 检查 793 个文件、0 个问题（同步 `docs/CATALOG.md`）；`check_formal_readiness.py --repository . --require-main` PASS。
- 未运行/现场边界：真机安装与交互、深浅色与大字体/窄屏/平板宽屏视觉、Back/IME/TalkBack、真实云嵌入与真实大模型多轮自动提取及工具调用、Release 构建与远端 CI 保持 `verification_pending`。

## 2026-12-02 认知记忆引擎、Agent 读写升级与 Memory Studio UI 重构轮

起点 `main / 4b5aa8a32`，工作区干净；用户授权深度重构工具箱记忆库 UI 与功能、完成后全部提交推送。
实现、单元测试、文档与正式开发准备检查、以及串行 Debug APK 构建已完成，真机运行现场保持 `verification_pending`。

- 目标：在零 ObjectBox schema/UID 变更和保持既有 12 个记忆工具名称契约的前提下，将记忆库升级为面向 Agent 与人机协同的认知记忆系统，覆盖核心锚点、双时态有效期与非破坏性演进、字段加权 BM25+ 与 ACT-R 激活衰减多路检索、预算可控渐进披露、UUID 安全图关系、空间健康治理引擎与 Memory Studio 界面体系。
- 非目标：不改 ObjectBox schema/UID（`default.json` 保持不变），不增删或改名既有 12 个工具，不改动 `versionName`/`versionCode`，不改根 `README`，不操作设备或调用真实模型，不触碰无关模块（包括 `libraries/terminal` 与 `KiyoriImageGenerationChrome.kt`）。
- 关键设计：
  - `MemoryCognitivePolicy` 复用既有 `Memory.properties` 持久化 `cog.pinned`、`cog.valid_from`、`cog.valid_until`、`cog.recall_count`、`cog.supersedes`、`cog.superseded_by`、`cog.conflict_note`，并通过 `MemoryExportModel` 的可选 `properties` 字段无损往返备份，完全兼容旧数据与旧备份。
  - `MemoryRetrievalScorer` 实现字段加权 BM25+（标题 3.0x、标签 2.2x、分块 1.2x、正文 1.0x）与 ACT-R 认知激活/衰减（幂律衰减 + 对数召回频次 + 重要/可信先验 + 核心锚点底线 + 过期/替代降权），融合向量与 Rust 图谱传播；召回计数仅在显式读取/强化时记录且保留原 `updatedAt`，避免触发响应式查询死循环。
  - `MemoryHealthAnalyzer` 计算 0–100 空间健康分、重复标题组、过期/被替代提醒、`contradicts` 矛盾边提醒、低激活陈旧条目与知识枢纽；`mergeMemoriesByUuids` / `mergeMemories` 修复 ObjectBox `Memory.links` 独立 `ToMany` 关联表重定向，自动丢弃自环与重复边并归档原条目。
  - Agent 12 工具保持名称不变，全面增强：`query_memory` 支持 `category`/`tags`/`pinned_only`/`valid_only`/`as_of`/`include_archived`/`include_links`/`min_importance`/`min_credibility`/`char_budget`/`sort_by`；`get_memory_by_title` 记录召回并返回一跳关系；`create_memory`/`update_memory` 支持置顶、双时态有效期、事实替代与显式强化并提示近似记忆；4 个关系工具全部支持 `source_uuid`/`target_uuid` 消除同名死锁。
  - Memory Studio UI 严格复用 Material 3 与 `KiyoriModalBottomDrawer` / `KiyoriAlertDialog` / `KiyoriCompactTextField`：新增四标签「记忆洞察与治理中心」、白盒化详情检查器（ACT-R 指标/强化/替代跳转/交互式一跳关系网络）、列表多选批量操作栏（置顶/移动/合并/归档/删除）、JSON 备份导出/导入、Agent 召回实验室双标签（通道分条 + 精确负载预览）、编辑抽屉分类芯片/置顶/有效期预设与图谱缩放复位 HUD。
- 风险与回滚：关注旧备份导入策略、长列表渲染性能、大字体窄屏与横屏布局及真实模型对新工具参数的遵循度。回滚本轮提交即可恢复，持久化 schema 未变，认知元数据存放在标准属性表内不影响旧版读取。

### 2026-12-02 本轮验证证据

2026-12-02 本地验证（串行执行，均通过）：

- 记忆库与模态抽屉契约测试（`.\gradlew.bat :app:testDebugUnitTest --tests "*Memory*Test" --tests "*KiyoriBottomDrawerMigrationContractTest" --tests "*KiyoriModalBottomDrawerContractTest" --no-daemon --console=plain`）：
  20 个测试套件共 **91 项测试全部通过**（0 失败、0 错误、0 跳过），包含新增的 `MemoryCognitivePolicyTest`（4 项）、`MemoryRetrievalScorerTest`（4 项）、`MemoryHealthAnalyzerTest`（2 项）及扩展的原生 ObjectBox `MemoryRepositoryCompatibilityTest`（10 项，覆盖认知置顶、双时态、替代演进、召回计数、一跳邻接、JSON 属性往返与 UUID 合并边重定向）。ObjectBox 输出 `[ObjectBox] ID model file unchanged: default.json`。
- TypeScript 扩展类型声明检查（`.\node_modules\.bin\tsc.cmd --noEmit --skipLibCheck --target ES2020 extensions/types/memory.d.ts extensions/types/results.d.ts`）：通过（退出码 0）。
- 文档与正式准备检查：`check_documentation.py --repository . --base 4b5aa8a32` 检查 617 个文件、0 问题；`check_formal_readiness.py --repository . --require-main` PASS；`memory_library.xml` 中英文 231 键完全对齐。
- 串行 Debug APK 构建（`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`）：通过（6m 29s，332 任务），`verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging` 全部通过。
- Debug APK 产物：`build/android/app/outputs/apk/debug/app-debug.apk`，生成于 `2026-12-02 17:38:36 +08:00`，`692,776,878` 字节，SHA-256：`f640cb8de1a447ee5eb22d3ab9bb2051f6e7bb4d3456e39ea4e9abea5a5fcd0f`。
- 未运行/现场边界：设备安装与交互、深浅色与大字体视觉、Back/IME/TalkBack、真实云嵌入与真实大模型工具调用、Release 构建与远端 CI 保持 `verification_pending`。

## 2026-10-18 内置原生插件与 Rust 共享算法

起点 `main / a75ebf2cc604f3e178296f1986718dd70076579c`；已有模型用量、播放器、
番剧、网络代理与 Rust 工具协调等未提交改动。用户明确选择内置原生能力插件，授权本轮
完成后将全部已审阅改动提交推送。实现及本地回归已完成，现场保持 `verification_pending`。

- 目标：记忆库退出 AI 抽屉独立列表，保留工具箱「AI 助手」入口；由同一个原生插件声明
  导航、原有十二个 AI 工具和首帧后自动保存任务，保持完整原生页面、空间、权限和备份。
- 非目标：不创建 ToolPkg 安装/卸载开关，不更换 ObjectBox 或 schema，不迁移数据文件，
  不接管 `user.md`，不建设第二个 Flutter 业务库，不安装或操作设备。
- 源码调查：`ScreenRouteRegistry` / `AppRouteCatalog` / `ToolboxCatalog` 负责路由投影；
  `ToolRegistration`、`MemoryQueryToolExecutor`、`MemoryLibrary`、`MemoryAutoSaveScheduler`
  分别负责工具装配、角色范围、提取和后台候选；`MemoryRepository` 及 ObjectBox 负责唯一事实；
  `MemoryViewModel`、Provider、备份和网页选择器继续消费同一仓储。
- 方案：复用 `PluginRegistry` 扩展原生能力合同，入口声明不触发安装或后台 IO；宿主阶段
  分别装配导航、工具与 Application scope。Rust 接管 UTF-16 文档分块规划、图扩展种子选择
  与冻结分数传播；Android JNI 与 Dart 异步 FFI 共用核心，不传实体、密钥或授权。
- 取舍：替换数据库会把插件边界问题变成无必要的旧库迁移风险；完整页面改为脚本 DSL 会
  重写已有目录、日记草稿和文档阅读交互。保留这些 owner，将纯计算从平台中抽离。
- 修复范围：图扩展受遍历顺序影响、关系范围判断的线性扫描、并发同名写入、通用保存旧快照
  覆盖、旧快照续写已归档日记，以及检索等待期间变化条目的旧范围发布。
- 阶段：调查、设计、实现、Rust/JNI/ObjectBox/路由回归已完成；最终串行 Debug APK 与
  全部候选树审计、提交、新鲜克隆、推送和远端 ref 按下方实际证据收口。
- 风险：原生库缺失或跨语言输入错误明确失败；同名失败保留原 UUID；不吞错误或使用旧算法
  回退。图分数修正可能改变历史排序，固定种子和 ID 同分顺序提供可复核结果。
- 回滚：以新修复/撤销提交恢复本轮代码，数据库格式、实体 UID、备份、目录与产品版本不变；
  新数据仍是原结构，不需要逆迁移。此前未提交内容按各自领域审阅，不混入私密运行产物。
- 验收：Rust 纯算法、真实 JNI 大整数/UTF-16、ObjectBox 并发与旧数据/备份、插件工具与导航、
  文档/架构/候选树检查及实际 APK。真机 Back、大字体、IME、旧设备库、真实嵌入供应商、
  大库性能和远端 CI 不以本地构建替代。

### 本轮验证证据

2026-10-18 本地验证：

- `cargo test --locked -p kiyori_core -p kiyori_search`：核心 80 项、搜索 16 项通过；
  `cargo check --locked -p kiyori_ffi` 通过。FRB 生成 Dart 异步记忆入口，与 Android JNI 共用核心；
  `flutter analyze --no-pub packages/kiyori_bridge` 无问题。
- 定向 `*Memory*Test` / `*Toolbox*Test`：114 项、19 个套件通过，覆盖真实 JNI 的 UTF-16
  边界与大整数 ID、导航/十二工具、ObjectBox 并发创建、旧快照及日记归档冲突。
- `:app:testDebugUnitTest :buildSrc:test`：全量 JVM 4489 项、709 个套件，0 失败、9 跳过；
  buildSrc 20 项、5 个套件通过。首轮发现旧协议断言、番剧测试宿主和全量测试 512 MB 堆耗尽；
  已保留旧 OpenAI 配置语义、修正宿主注入并以 3 GB 堆复跑通过。同等预算写入正式 Test 配置，
  不依赖本地临时 init script 才能复现。跳过的可选现场/真实供应商测试不算通过证据。
- 两个独立 Java fixture 使用真实 JNI 与 `-Xcheck:jni` 通过，包含 memory 及既有 Responses。
- `ci/test` Python 全量 476 项通过、2 跳过；Web `typecheck` 与生产 `build` 通过。
- 文档检查 576 文件、0 问题；架构边界和正式准备检查通过。全部交付文件审计排除密钥、
  私密配置、工作记录与运行产物；离线 geodata 依 NOTICE 的固定摘要和许可证核对，
  101 字节 ONNX 测试输入保留；ObjectBox 模型与起点逐项一致，terminal gitlink 不变。
- 既有未提交 Rust 工具协调、用量覆盖、模型参数、播放器、番剧与网络代理工作一并纳入回归；
  Room 24→26 为这些既有工作所需，记忆插件不变更 ObjectBox schema。跨层装配归回 data /
  integration，精确架构快照同步，未扩大依赖豁免。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain` 通过；格式收口后再次构建
  确认 Rust 产物与最终源码一致。原生 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，
  594833057 字节，SHA-256 `78c734acf09ee5dc6fe04b2c4f79e7e10bdca88c9b07aec6e4c85b7315b8a684`。
  正式 APK 审计通过：`com.kiyori` / `0.1.0` / `1`、ARM64、71 个 native 库的 ELF 16 KB、
  ZIP 16 KB、唯一 C++ runtime 及动态符号闭合、搜索/Responses/记忆 JNI 与 DEX、辅助 APK
  内容/签名一致。签名锚点来自本机独立发布公钥证书，摘要
  `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`；
  首次误用默认 Debug 证书时审计明确拒绝，核实本机 Debug 复用发布签名配置后再独立核验通过。
- 候选提交须完成新鲜克隆及远端 ref 核对后交付；具体提交与远端结果由交付记录保存。
  设备安装、旧设备数据库、Back/IME/TalkBack、大库性能、真实嵌入/自动提取和远端 CI 未验收，
  保持 `verification_pending`。

## 2026-09-15 日记内容类型引入轮

起点 `main / bb1bcfb5d`，工作区带上一轮遗留的日记分段草稿；用户授权实现、构建、提交推送。

- 目标：把记忆库拆成「记忆 / 日记 / 知识」三个内容类型；日记支持一天多篇、按时间线续写与结束，
  并在 Agent 侧提供只追加的写入工具。
- 范围：`MemoryDiaryPolicy`（新增）、`MemoryLibraryPolicy`、`MemoryRepository` 的创建/更新/追加路径、
  `MemoryViewModel` 与记忆库页面、日记详情与卡片、筛选面板、目录抽屉、`MemoryQueryToolExecutor`、
  工具提示与注册、`JsTools.Memory`，以及中英文资源。
- 非目标：不改 ObjectBox schema、备份格式与检索打分算法；不新增第二套存储；不安装或操作设备，不调用真实模型。
- 关键决定：
  - 日记正文内联保存结构，不新增实体。备份、导出、嵌入和检索因此沿用同一条正文路径，
    旧库与旧备份不需要迁移；代价是单篇正文会持续变长，所以单次追加有 20000 字符上限并明确拒绝超限。
  - 小节标题里的阶段是与界面语言无关的稳定键，界面渲染时才翻译；写入本地化文案会让历史记录在切换语言后含义漂移。
  - 完结状态由「最后一节是否为 `closed`」推导，不新增状态字段，避免出现和正文对不上的第二份事实。
  - 上一轮遗留的日记分段草稿在仓库层会被 `require(libraryKind in [memory, knowledge])` 拒绝，
    本轮改为统一的 `MemoryLibraryPolicy.requireWritableKind`，类型表只有一份。
  - 续写走与普通编辑相同的写入路径，复用已有的并发校验、重新嵌入和索引失效；
    但追加前重新读取库中正文，否则两次续写之间会丢掉先写入的那条。
- 风险与回滚：关注长日记的正文规模、时间线渲染性能、键盘遮挡续写区、旋转后的草稿保留，
  以及模型把 `append_diary` 当成改写工具。回滚本轮提交即可，持久化格式未变，
  已写入的日记在回滚后仍是可读的普通记忆正文。
- 验收：本地源码审阅、日记结构单测、Debug APK 与候选树/远端 ref；
  真机视觉、TalkBack、横屏、大字体、IME 与真实模型的工具调用保持 `verification_pending`。

同轮完成的界面细节：

- 分段控件由两段改三段，去掉选中打勾图标并压缩字号，窄屏下三个标签不被截断。
- 搜索占位文案按内容类型区分，不再用一句话覆盖三种内容。
- 筛选面板按类型给出条件：日记显示进行中/已完结，其余显示主题；顶栏筛选徽标计入日记状态。
- 目录抽屉的目录菜单新增「新建子文件夹」，建嵌套目录不再需要手打完整路径。
- 日记详情的续写草稿改为仅在追加成功后清空；此前的写法会在旋转屏幕时吞掉已恢复的草稿。

### 本轮实际验证结果

2026-09-15 本地验证（串行执行，均通过）：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests '*MemoryDiaryPolicyTest' --tests '*MemoryLibraryPolicyTest' --tests '*MemoryUiPolicyTest' --tests '*MemoryExportCompatibilityTest' --tests '*MemoryRepositoryCompatibilityTest' --tests '*MemoryObjectBoxCompatibilityTest' :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --base bb1bcfb5d
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
.\node_modules\.bin\tsc.cmd --noEmit --skipLibCheck --target ES2020 extensions/types/memory.d.ts extensions/types/results.d.ts
```

- 新增 `MemoryDiaryPolicyTest` 9 项：旧纯文本落入开篇、追加保留全部历史、完结由末节推导、
  空正文仅收尾可用、未知阶段保留原文、摘要跟随最新有内容记录、超长拒绝、
  尾部扫描的 `status` 与完整 `parse` 结果一致、三种可写类型校验。
- `:app:compileDebugKotlin` 无本轮新增警告；首轮出现的 `Icons.Outlined.EventNote` 弃用提示已改用
  `Icons.AutoMirrored.Outlined.EventNote` 消除。
- 文档检查 525 文件、0 问题；正式开发准备检查 PASS；`memory.d.ts` / `results.d.ts` 类型检查通过。
- `extended_memory_tools.js` 的 METADATA JSON 与脚本体分别用 `JSON.parse` 和 `new Function` 解析验证。
- 未运行：单元全量、Lint、Release 构建、设备安装与真实模型的工具调用。
  `memory_library.xml` 仍只提供 `values` 与 `values-en`，本轮新增 40 个 key、移除 1 个被按类型文案取代的 key，沿用该模块既有约定，
  其余 5 个语种的缺失与基线一致，不在本轮机器生成。

### Debug 产物

2026-09-15 最终串行 `:app:assembleDebug` 成功，用时 5 分 54 秒。
标准路径 `apps/android/build/outputs/apk/debug/app-debug.apk`，487,148,155 字节。

SHA-256：`28810c1d583eb04e66c847a0237ffe60b38e396058738aec98141d93fae5d1b8`。
产物信息只描述该次构建，不代表设备或远端 CI 验收。

### 已知限制

- 日记正文随续写单调增长，长期使用的单篇日记会让每次追加重算整篇嵌入；
  当前只有单条 20000 字符上限，没有整篇上限或分段落盘，长库表现待现场观察。
- 时间戳按写入时的设备本地时间落盘，跨时区补写会显示为当时设备的时间；不做二次换算是刻意选择。
- 日记的完结状态、分组日期与摘要都来自正文解析；用户手工改写全文后，这些派生显示会随之改变。
- 续写区在小屏 + 输入法弹出时依赖 `imePadding`，真机 IME、横屏与大字体表现保持 `verification_pending`。

## 2026-09-15 文件夹模式与工具缺陷修复轮

起点 `main / 37672dd7793d633df73a1fc13b70ee3103001d18`，工作区干净；用户授权实现、构建、提交推送。
用户提供了一份 43 用例的记忆工具真机测试报告（D1 同名死锁、D2 报错与入参矛盾、D3 可信度/重要性不可读回、
D4 自环未校验、D5 空匹配移动报失败），本轮把报告结论当作缺陷输入，不当作已验收结论。

- 目标：修复目录身份与同名条目的结构性问题；把非图谱模式改成可逐级进入/回退的文件夹模式；
  同步修复报告中的五项工具缺陷，并完成用户点名的若干界面细节。
- 范围：`MemoryRepository` 目录与创建/更新校验、`MemoryQueryToolExecutor`、`JsTools.Memory`、
  `extended_memory_tools` 包、记忆库首页与位置抽屉、记忆与检索设置抽屉页脚，以及中英文资源。
- 非目标：不改 ObjectBox schema、备份格式、检索打分算法与其他领域；不安装或操作设备，不调用真实模型。
- 关键决定：
  - 「未分类」不再是目录。旧实现把本地化文案当路径返回给树、下拉框和工具参数，
    切换界面语言会改变目录身份。现在根用空路径表达，工具侧显式标识是与语言无关的 `(root)`。
  - 目录列表补全中间层级，逐级浏览不会缺层；目录占位记忆改用稳定 `source` 标识，不再只靠本地化标题识别。
  - 同一目录内标题唯一，创建和改名/移动在写入前校验并返回已存在条目的 UUID；
    同名定位报错同时列出候选 UUID，配合工具包新增的 `uuid` / `uuids` 入参解除 D1 死锁。
  - 目录创建失败改为抛出真实原因，不再吞异常返回 false；删除根目录明确拒绝。
- 风险与回滚：关注深层目录、长路径、窄屏面包屑、Back 归属与空目录展示；
  历史数据若曾把「未分类」写成真实路径，会显示为同名普通目录，可用目录删除把内容移回根目录，内容不丢。
  回滚本轮提交即可恢复上一轮，持久化格式未变。
- 验收：本地源码审阅、目录浏览纯逻辑单测、Debug APK 与候选树/远端 ref；
  真机视觉、TalkBack、横屏、大字体与工具回归重跑保持 `verification_pending`。

同轮完成的界面细节（用户逐条点名，均不改动所在行的行高）：

- AI 对话第二栏左侧两枚图标改为会话（Forum）与小窗（PictureInPictureAlt）并常亮语义色，灰色只留给禁用态；
  右侧统计入口圆环内显示取整到个位的上下文占用读数，面板仍保留一位小数。
- 浏览器顶栏刷新与返回统一使用 chrome 中性墨色，触控尺寸保持 48dp，栏高不变。
- 文件管理首页「存储位置」四个入口的图标徽标由 22/14dp 放大到 32/20dp，仍小于 48dp 行高下限。
- 文件管理器顶栏「筛选」与「排序」分属 ORGANIZE / 新增的 ARRANGE 语义色，相邻图标不再同色。

## 2026-09-15 顶栏与抽屉统一轮

起点 `main / c583ef0d1ceb265bed2cfb1ca7858baa8a76e7dc`，工作区干净；用户授权实现、构建、提交推送。

- 目标：标题右侧固定“关系图谱 / 筛选 / 设置 / 刷新”；文件夹位于类型切换左侧，搜索独占下一行。
- 参考：当前 `AIChatScreen` 的顶栏动作、`KiyoriUiTokens` 和语义彩色图标；浏览器历史使用的
  `KiyoriModalBottomDrawer` / `KiyoriDraggableBottomDrawer`，统一三态、遮罩、安全区和退出动画。
- 范围：记忆库首页、文件夹和筛选抽屉、相关筛选状态与无障碍；保留原有编辑/确认对话框的职责。
- 非目标：不改数据库、Agent 协议、主题 token 或其他领域；不安装或操作设备，不调用真实模型。
- 阶段：核对参考与状态调用链 → 顶栏/布局/抽屉实现 → 针对性状态回归、文档与串行 Debug 构建 → 审计并推送 main。
- 风险与回滚：关注窄屏长目录、大字体、抽屉可见高度、关闭动画、后台页面动作与空间切换；
  回滚本轮提交恢复原布局，不涉及数据迁移。
- 验收：本地源码审阅、筛选状态回归、Debug APK 与候选树/远端 ref；真机视觉、TalkBack、拖动、横屏与键盘保持 `verification_pending`。

本轮实现覆盖四个彩色顶栏动作、两行内容导航、位置与筛选的共享三态抽屉，以及关闭动画和可见高度。
筛选重置保留目录与搜索草稿；已选标签不因零匹配而消失；空间变化清除旧菜单目标，目录忙碌时禁止操作。
最终反向审阅发现图谱筛选后旧框选 ID 仍可进入批量删除，现由查询启动统一清理框选/关联和旧删除确认；
图谱加载期间隐藏旧图谱及相关操作，范围变化后必须重新选择。相关状态和共享抽屉契约均纳入本轮回归。

2026-09-15 本地验证：

- `:app:testDebugUnitTest --tests '*MemoryUiPolicyTest' --tests '*KiyoriBottomDrawerMigrationContractTest' --tests '*KiyoriModalBottomDrawerContractTest' --no-daemon --console=plain`
  通过：7 项、0 失败/错误；其中 MemoryUiPolicy 5 项、全应用抽屉迁移 1 项、模态宿主契约 1 项。
- `check_documentation.py --repository . --base c583ef0d1ceb265bed2cfb1ca7858baa8a76e7dc` 检查 525 文件、0 问题；
  `check_formal_readiness.py --repository . --require-main` 通过；12 个文件精确允许清单、UTF-8/LF、凭据模式和子模块审查通过。
- 未安装或操作设备。真机视觉、手势、TalkBack、键盘、大字体和横屏保持 `verification_pending`。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 成功，43 秒、238 任务（23 执行）；
  单启动器、脚本代理与播放器打包检查通过。最终 APK 包含本轮图谱选择失效修复。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-15 03:29:59 +08:00，487117295 字节；
  `com.kiyori` / `0.1.0` / code 45，min SDK 26、target SDK 34、`arm64-v8a`。
  SHA-256：`A099DCCF3ED222DFA48FA2B126A8AB2ECF474CCC79BD4ACAFD5142E1BBD6AED9`。
  `apksigner verify --verbose` v2 有效、1 个签名者；`zipalign -c -P 16 4` 通过。

## 2026-09-15 界面精修轮

起点 `main / 11f12ee8476bc369e9b5b2adf1b8aeb0053216b0`，工作区干净。用户提供两张真机截图，
要求专门优化界面和相关逻辑，授权最终提交推送。截图是现状证据，不代表新界面已经验收。

- 目标：缩减首屏固定操作区，突出内容；统一 Material 主题、图标、排版和文案；完善位置、筛选、阅读与编辑闭环。
- 范围：MemoryLibraryContent、FolderNavigator、MemoryScreen、相关详情/编辑对话框、MemoryViewModel，以及必要的目录逻辑与中英文资源。
- 非目标：不改数据库 schema、Agent 协议、全局主题或 AI 抽屉归属，不升级依赖，不安装或操作设备。
- 设计：顶部类型切换与更多菜单，填充式搜索，位置与筛选同排；低频操作进入菜单；位置/筛选使用标准模态底部面板。
  空库直接提供新建或导入，非空列表只保留一个主操作；卡片先标题与摘要，再压缩后的主题/来源/日期，详情承载技术元数据。
- 交互：搜索草稿与已提交查询分离，明确忙碌和错误状态；目录操作更新子路径选择；文档未保存修改离开前确认；保存期间禁止修改。
- 参考：当前 Kiyori 主题 `KiyoriUiTokens.kt` 与本轮截图；本地 Operit `f323d6c50fa661837fad06d4618462861779b562`
  的 `MemoryAppBar.kt` 核对主题使用。页面组合按本轮用户要求重新设计，不照搬旧多排工具栏。
- 风险与回滚：关注筛选范围、草稿丢失、模态 Back、窄屏和大字体；回滚本轮提交即可恢复上一轮，持久数据格式不变。
- 验证计划：对目录与查询状态选择针对性测试，静态审阅布局/资源/差异，串行 Debug APK 构建，文档与候选提交检查；
  深浅色、键盘、TalkBack、横屏和真机视觉保持 `verification_pending`，不以编译代替视觉证据。

本轮实现已完成：移除未使用的旧搜索/顶栏入口；首页三层结构、位置/筛选底部面板、内容卡片、
阅读详情和编辑表单均复用既有 Material/Kiyori token。空文件夹保留添加入口，标签输入未点加号也随保存提交。
导入目标在打开系统选择器前保存空间 ID 与目录，并支持 Activity 重建后恢复目标；处理中显示进度。
普通详情提供归档/恢复与删除菜单，文档详情补齐草稿离开确认、保存锁与归档前草稿约束。
目录删除不删除正文，而是用一次事务解除目录及子目录归属；重命名子路径选择按完整路径段更新，避免匹配相似目录名。

2026-09-15 本地验证结果：

- 专项测试 22 项通过、0 失败/错误：MemoryLibraryPolicy 12、MemoryObjectBoxCompatibility 2、
  MemoryRepositoryCompatibility 5、MemoryUiPolicy 3。新增覆盖父/子目录重命名与删除后文档正文保留、相似目录名隔离。
- 命令：`gradlew.bat :app:testDebugUnitTest --tests '*MemoryUiPolicyTest' --tests '*MemoryRepositoryCompatibilityTest' --tests '*MemoryObjectBoxCompatibilityTest' --tests '*MemoryLibraryPolicyTest' --no-daemon --console=plain`。
- 最终 `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，耗时 1m41s；238 个任务，27 执行。
  Debug 单启动器与脚本代理/播放器打包检查通过。最后的空文件夹入口与导入恢复调整包含在最终 APK 中。
- `check_documentation.py --repository . --base 11f12ee8476bc369e9b5b2adf1b8aeb0053216b0` 检查 525 文件、0 问题；
  `check_formal_readiness.py --repository . --require-main` 通过。中英文记忆库资源 87 键一致，21 文件精确允许清单审计通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，生成于 02:46:36 +08:00，487117295 字节；
  `com.kiyori` / `0.1.0` / code 45，min SDK 26、target SDK 34，`arm64-v8a`。
- SHA-256：`097A47A8C7E9B3AFB6AB3131C56EEE282EBB88B5333EE4C6E23A063F2C3E02E4`；
  `apksigner verify --verbose` v2 有效、1 个签名者；`zipalign -c -P 16 4` 通过。
- 未运行安装、设备操作、真实模型、Release 或远端 CI；真实视觉、键盘、横屏、TalkBack 和 Back/草稿恢复保持 `verification_pending`。
  下一步使用此 APK 覆盖安装并按上述矩阵验收；不能把本地编译和 native 测试等同于真机通过。

## 任务契约

2026-09-15 首轮开始时基线为 `main` / `5823c60ab39de48e8b198f38e0433db657c131b4`，工作树干净。
同日第二轮接续该基线上的未提交重构并处理现场崩溃，保留既有实现后整体审阅交付。
用户授权深度研究、先设计后实现，最后提交推送。目标覆盖 AI 抽屉记忆入口的 UI、整理、
存取、检索、向量生命周期、稳定性与性能。设计见[记忆与知识架构](../../doc-src/architecture/memory_knowledge.md)。

不改包名、角色卡记忆空间绑定或其他产品领域；不新增远端数据库、第二存储所有者或模型回退；
不安装/操作设备，不调用用户真实模型服务进行验收。根 README 的能力概述仍成立，本轮更新详细指南。

## 阶段计划

| 阶段 | 交付及主要影响 | 验收 | 状态 |
| --- | --- | --- | --- |
| 1 研究设计 | 调用链、公开设计来源、产品边界、失败模式和实现方案 | 源码与公开资料入口见架构文档 | DONE |
| 2 存储与检索 | MemoryRepository、派生向量身份、分块、类型及归档、备份兼容 | native 旧字段读取、分块、向量兼容、备份与范围回归通过 | DONE（本地） |
| 3 Agent 闭环 | 现有工具类型、UUID、来源及自动提取失败传播 | 协议回归及 TypeScript 声明；真实模型效果待验证 | 实现完成 |
| 4 管理界面 | 列表优先、类型/主题/标签/归档、按需索引统计、草稿与独立保存状态 | 编译与源码审阅；设备视觉和交互待验证 | verification_pending |
| 5 交付 | 专项回归、文档、串行 Debug APK、精确树审计、提交推送 | 本地构建核验通过；提交与远端 ref 以当次 Git 交付核验为准 | DONE（本地），现场待验证 |

## 风险与回滚

- ObjectBox 继续作为唯一事实源；新增字段保持默认值，旧条目根据原文档标记分类。
- 原始记录和知识内容必须先可持久恢复，派生索引失败不可伪装为全部成功。
- 模型标识不同即使维度相同也不兼容；旧向量来源未知必须显式标为待重建。
- 自动提取的内容是历史证据，不是新的操作授权；不自动按相似度删除用户记忆。
- Git 回滚点为上述基线；数据增加保持兼容，不以回退旧二进制验证新索引语义。
- 设备视觉、手势、真实大库 PSS/耗时及模型检索质量均为 `verification_pending`。

## 当前证据

### 崩溃修复与第二轮优化计划

2026-09-15 接续同一基线上的未提交重构，用户报告 `Memory.<init>` 的 `libraryKind` null 崩溃。
本轮保留既有改动，先修复 ObjectBox 实际读取兼容，再完善列表、编辑与异步错误状态，最后整体交付。

1. 新增字符串持久化字段接受旧记录缺失值，由统一策略解释类型、主题和向量有效性；保持属性 UID。
2. 使用本地 ObjectBox native 读写/重开测试覆盖缺失元数据，补齐旧格式、文档、向量回归。
3. 隔离索引统计错误与页面查询，避免未处理后台异常；统计复用配置快照并分批读取。
4. 优化筛选重置、来源/标签与索引状态展示、保存草稿和重复点击；保持列表优先与可选图谱。
5. 更新架构与指南，验证专项测试、文档、最终 Debug APK；审计当前所有相关差异后提交推送 main。

回滚沿用基线提交；不清空数据库，不运行设备或真实模型验收。现场旧库升级仍为 `verification_pending`。

### 第二轮实现与验证边界

已修复首轮新增字段的 ObjectBox 构造器 null 崩溃，补充文档分块同类字段兼容；
旧属性 UID、ID、UUID 和关系保持。普通保存、编辑和导入在事实提交前处理索引失效，
避免数据库已写入后返回失败导致重试重复创建；新建标签随主体事务持久化。

列表展示文件夹、标签、来源与明确的本地/语义状态；重置筛选保留当前类型页。
新建默认继承当前文件夹，编辑关闭前确认未保存修改；保存状态与搜索分离。
索引统计从首屏移到设置按需加载，每批 128 项并复用配置；错误独立呈现并可重试。
标签参与基础词法召回，文档通配查询保持片段顺序；搜索模拟传递类型和归档范围。

最终 38 项专项测试全部通过：提取窗口 7、提取协议 8、备份序列化 2、领域策略 12、
ObjectBox native 缺字段兼容 2、Repository 真实数据库回归 4、HNSW 持久化 3。
Repository 覆盖 260 条记忆/130 个区块的跨批统计、新建编辑与标签/归档、
旧文档备份往返、正文/标签检索和类型/归档/文档通配范围。
曾发现缺失 TextButton 导入和测试桩问题，均已修复并由最终整轮通过覆盖；未禁用检查。
文档检查 525 文件、0 问题；TypeScript 声明检查和正式开发准备检查通过。
精确交付清单 42 个文件，旧 schema 属性保持，无异常大文件或高置信凭据命中；
测试解包的桌面 ObjectBox JNI 已明确忽略，不进入交付。`libraries/terminal` 无修改，远端 main 无分歧。

设备旧库覆盖安装、视觉/Back/键盘/无障碍、真实模型效果和大规模库性能保持待验证。

### 验证命令

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests '*MemoryObjectBoxCompatibilityTest' --tests '*MemoryRepositoryCompatibilityTest' --tests '*MemoryLibraryPolicyTest' --tests '*MemoryExportCompatibilityTest' --tests '*MemoryAnalysisProtocolTest' --tests '*ChatMemoryWindowPlannerTest' --tests '*VectorIndexPersistenceTest' --no-daemon --console=plain
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --base 5823c60ab39de48e8b198f38e0433db657c131b4
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
.\node_modules\.bin\tsc.cmd --noEmit --skipLibCheck --target ES2020 extensions/types/memory.d.ts extensions/types/results.d.ts
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

本轮未运行无关单元全量、Lint 或 Release；不安装、不操作设备、不调用真实模型进行验收。

### Debug 产物

2026-09-15 最终串行 `:app:assembleDebug` 成功，用时 1 分 15 秒。
标准路径 `apps/android/build/outputs/apk/debug/app-debug.apk`，487,100,891 字节；
`com.kiyori`、`versionCode=45`、`versionName=0.1.0`、min SDK 26、target SDK 34、`arm64-v8a`。

SHA-256：`F29C1BC0232E4AACF17FDE62B9D405876D37DC9CD10D0DC2606D3FED45060AC9`。
`apksigner verify --verbose` 通过（v2，1 个签名者）；`zipalign -c -P 16 4` 通过。
中英文记忆库资源 53 个 key 一致。产物信息只描述该次构建，不代表设备或远端 CI 验收。

## 2026-09-15 系统优化轮

- 基线：`219043fbdabb256da32c87e67e50448171dccfce`，`main`，工作区干净。
- 目标：记忆/知识与 AI Tool 一致性优先；统一语义顶栏与固定 Footer 抽屉，补齐文件夹排序持久化。
- 阶段：数据与工具审计 → 公共组件及页面接线 → 持久化与并发修复 → 回归、Lint、Debug APK → 精确提交推送。
- 范围：既有 Repository、ViewModel、偏好、页面及相关契约；不更改协议身份、设备、服务或依赖版本。
- 风险及回滚：保护现有库与稳定 UUID；配置只新增兼容字段；按本轮提交可回退代码。
- 验收：针对性行为测试、工具契约、静态与文档检查、Lint；设备视觉、IME、手势与真实 AI 调用保持 `verification_pending`。

### 本轮实际验证结果

- `:app:compileDebugKotlin` 通过，变更文件无新增编译警告。
- `:app:testDebugUnitTest` 通过：2981 项，0 失败，1 跳过。其中新增 12 项（文件夹排序作用域 8 项、文档编码回退 4 项）。
- `FileManagerPreferencesTest` 中一条断言按新的排序作用域契约重写：全局默认现在会作用到没有局部覆盖的目录，快捷排序写的是当前路径的覆盖而非全局值。
- `:app:lintDebug` 失败，唯一未过项为 `MissingTranslation`（104 条，全部位于 `memory_library.xml`）。
  该模块自建库起只提供 `values` 与 `values-en`，缺 es/id/ko/ms/pt；基线提交 `219043fbd` 的文件构成相同，
  且 `library_memories` 等 key 不在 `apps/android/lint-baseline.xml` 中，因此 **基线同样无法通过 lintDebug**，本轮未引入该失败。
  其中 87 条为既有 key，17 条为本轮新增 key（沿用该模块既有的 zh+en 约定）。
  本轮修复了唯一一条可归因于本次改动的 lint 错误（`LocalContextGetResourceValueCall`）。
- 未运行：Release 构建、APK 打包签名、设备安装、真机视觉/IME/手势验证、真实模型的 Tool 调用。

### 已知限制

- `memory_library.xml` 仍缺 5 个语种，需要人工或本地化流程补齐，不适合在本轮机器生成。
- 导入使用非持久化的 `OpenMultipleDocuments` URI 授权，进程重建后「重试失败资料」可能因授权失效而再次失败。
- 语义检索首次会顺带补写文档索引路径，可能多触发一轮列表刷新；补写后条件不再成立，不会持续自激。
