# 自主 Agent 任务、项目协作与上下文

本专项最初从 `main / 03a68ca34297f095671cca1e080845ef9b065665` 开始。目标是让用户在原生对话中
建立可修订的计划，按真实回合跟进并验收交付，再把多会话组织、工作区规则与检查点连起来。
范围限主仓，不调整产品版本、Release 默认值、外部服务、真机数据、权限与终端 gitlink。

## 2026-12-13 项目入口与对话详情

基于 `main / df9f69039`。左抽屉与工具箱进入同一项目中心，对话详情聚焦当前会话。
沿用原有项目、任务、审计、目录与权限所有者，不改 Room 表结构、工具权限或产品版本。
需要撤回时按提交逆序还原界面与入口，保留项目数据、文件和偏好。

| 阶段 | 交付与验收 |
| --- | --- |
| 入口 | 「AI 助手」后默认显示「项目」，共用记忆库快捷抽屉、排序与配色。检查旧清单、主动移除、工具箱搜索和来源返回 |
| 项目 | 区分项目与跨项目任务、来源选择、当前行动、历史和资料。检查空态、归档、搜索、草稿和跨对话查看 |
| 详情 | 概览指向下一步，消息便于定位与修订，任务突出执行与验收，审计分离浏览与诊断。核验失败重试、长正文和返回 |
| 验收 | 使用主题、共用搜索与弹层、Material 页签。检查窄屏、宽屏、大字、深浅色和语义，运行定向宿主测试、文档检查和 Debug 构建，审计提交与远端 |

### 入口与作用域

「项目」和「记忆库」均从工具箱目录投影。保留 `main.projects`、`native.projects` 和用户自定义顺序。
从工具箱项目详情主动打开聊天时，`KiyoriApp` 只移除本次工具箱临时路由及下层，再保存原一级栈、打开聊天根。
普通返回继续按原路径弹出。核对根文件差异和 `KiyoriToolboxNavigationTest` 后，同步 ARCH020 的
`m04-root-sha256.txt` 从 `E39C232F` 到 `A897B732`，保留唯一宿主、原过渡导入集合及检查器。

关联已有对话与新建任务共用分页选择器，候选条件分别由相应 Room 查询控制。当前会话任务固定来源快照。
历史重建移入原审计分页观察器，打开面板不再预读完整消息。对话、项目、任务与审计页沿用主题和现有仓库。

### 交互与数据核对

- 入口检查覆盖旧清单、空清单、手动排序、禁用项和并发新增。使用真实快捷行和工具箱组件长按「项目」，
  经后移、移除、按旧名查找、重新添加回到抽屉，核对点击次数和同一路由。
- 使用 Room 内存库验证待核验任务不会被 41 条更新的已结束记录挤掉，项目内外搜索分别限域。
  查看其他会话的活动任务不能执行、取消或验收。执行角色变化后收起旧回复，恢复角色后重新核对。
  打开「退回此步」后切换角色或所属会话，旧确认随即失效。即使确认先于界面收到变更通知，
  退回事务也会重新核对执行绑定，原待验收任务保持不变。
- 审计展开行的选择手势曾与折叠竞争，改为只点标题收起。消息和备注共用独立编辑窗口，
  修复了备注输入时宿主测试持续无法空闲的问题。覆盖放弃确认、保存失败保留草稿、重试与导出格式选择。
  以排版坐标检查「定位匹配」确实滚入可见区域，另测跨页命中与代理对拼接还原全文。
- 宿主截图位于 `apps/android/build/outputs/agent-task-qa/`，使用模拟对话和测试回执。
  诊断备注与导出界面测试通过替身回调观察请求，不向外发送或导出用户内容。
  真机键盘遮挡、系统返回手势、TalkBack 和设备覆盖升级保留 `verification_pending`。

### 窄屏页签与回归

320 dp 英文夜间模式、1.5 倍字号下，`Messages` 的固有宽度为 100 px。只给外层或文字设最小宽度后，
截图中标题可见，但语义布局报告的段落宽度仍为 `Int.MAX_VALUE`。页签改用正常和选中字重中较大的实测宽度，
给文字设置有限宽度，短标签等宽排列，空间不足时由整行滚动。回归逐项检查选中态、单行、溢出、省略、
末字符及返回消息页时保留的搜索结果。

2026-12-13 本地验收（`main`，起点 `df9f69039`）：

- `:app:testDebugUnitTest` 定向覆盖项目与对话详情、任务仓库与控制器、工具箱、应用壳、导航、记忆库插件、
  对话审计和共用弹层。修正文字约束后同批 93 类、605 项通过，失败、错误、跳过均为 0。
  `:app:compileDebugAndroidTestKotlin` 通过，未运行设备仪器测试。
- `check_architecture_boundaries.py`、`check_formal_readiness.py` 通过。八套 `strings_agent.xml`
  各 191 条，资源名与格式参数一致。文档与链接以本轮起点对照候选树检查。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功。标准产物
  `build/android/app/outputs/apk/debug/app-debug.apk` 为 565487342 字节，
  SHA-256 `ca7d18132ed21dd05df2daaa470930b4e33dfb901093a7784229c982a951f711`。
  `check_android_mode.py` 和 `audit_android.py` 核对原生模式、`com.kiyori / 0.1.0 / 1`、
  `arm64-v8a`、唯一启动入口、已登记证书的 V2 签名、ZIP 与 88 个原生库的 16 KiB 对齐。

## 2026-12-13 Windows 接管

开工本地 main 与实际远端 MAIN_BASE 均为 `563f278741341112fa7999eb2cf62c8dab162cd0`，工作树干净。
从 origin/main 建立 `integration/agent-workspace-2.0-20261213`，快进至
CLOUD_HEAD `8ec9a16bab821d90db6fedc6eca884a8254c92db`，合并 HEAD 同值。
逐个确认 6 个提交已纳入。终端仍为 `bbf95230005c3e11ac142d7b9b5be4639db49f04`。
按阶段独立提交，可逆序撤销本地变更。保留旧库、用户文件和原始历史，不安装或操作设备。

| 阶段 | 工作与验收 |
| --- | --- |
| L0 | 受管环境已通过预检，重跑云端候选编译、Room、Compose 和 JNI，复现并修正回归 |
| L1 | 核对四页导航、查询、草稿、状态与视觉层级，验证交互和旧数据 |
| L2 | 校验范围、授权、实际请求、三步回环、证据和反例 |
| L3 | 只在 L2 有充分证据后启用有界定位，验证停机、竞争、失效及重做 |
| L4 | 逐项审核、独立授权另存、文件与交付复核，验证中断及原件完整 |
| L5 | 全量门禁、Debug 实包、文档、候选提交和新鲜克隆 |
| L6 | 复查远端、快进 main、主分支检查和正常推送，确认远端祖先和 CI 后才清理本轮分支 |

### L0 候选回归

受管 HostTests 环境预检通过，Kotlin、Room 与测试源码编译成功。首跑 57 类 332 项有 5 项失败。
Windows 根路径被当作 Android 相对路径拒绝，且 JDK 27 的 Windows fileKey 恒为 null。
分离原生根目录与相对路径校验，Windows 使用真实路径和创建时间，Android 仍要求文件键。
概览取消与页签重复的任务标题。第一次复测 25 项仍有 4 项文件身份失败，修正后随 L1 重跑
6 类 66 项，全部通过，无跳过。使用临时目录、Robolectric 与内存库，未操作设备或真实服务。

### L1 搜索与宿主交互

2026-12-13，Room 29→30 仅添加可空目标列，每批至多 32 条，超限或歧义记录保留原文。
新写入与任务同行，任意子串使用 instr，避免为非前缀匹配新增无效索引。补测换行、
反斜线、引号、中文、旧行和损坏行。对话身份隔离，草稿恢复，切换项目后先查看再执行。
使用 `:app:testDebugUnitTest` 定向 66 项通过。再调整分页失败保留、标题层次、内边距和
真实主题后复跑 ProjectCenterTest、AgentTaskPanelTest 均通过。逐张查看 10 张宿主图，
覆盖窄屏、横屏、大字、深浅色、空态、失败、跨聊天任务。失败下的空态仍需分离。
主机测试不代表实际输入法、读屏、旋转或覆盖升级验收。

### L2 资料对照协作

2026-12-13，以 `:app:testDebugUnitTest` 定向执行。首轮 18 项 2 失败，实际 Rust 对单条 user
也会生成无前缀缓存键。改由同一 JNI 算法重算。次轮 18 项 1 失败，恢复 HTTP 400 反例，
发现成功回复进入通知，宿主缺少 Android 的 streamnative，且可能把资料引文展示在通知。
隔离通知、朗读、自动记忆和历史压缩后 18 项通过。审计失败不再误报空列表，已复看宿主图。

新增逐步回环覆盖 MAIN 控制器、真实提交与槽位、服务租约、Rust 编译及 Responses SSE、
Room 消息与执行登记、结束和逐次验收。检查 3 次 POST、3 组独立回执与摘要、零工具、
A/B/报告隔离、未选行和项目规则哨兵。复用正式协议校验，加入空选段、单侧待确认、
双空拦截、变更原件后修订、迟到审查回执反例。替代点为宿主聊天与角色配置、前台和
权限回调、服务工厂的本机 HTTP 客户端、聊天持久化回调和审计加密。未使用真实账号、
模型、设备或用户库。宿主夹具反射注入 MultiServiceManager，JDK 27 有 final 字段警告。
扩大至 7 类 86 项，前两轮分别 1、2 项失败，定位到 ChatHistoryManager 缓存了已关闭的库。
与 Room 和审计共同隔离并等待退出后 86 项全部通过，无跳过。

### L3 有界定位

2026-12-13，协作链及反例通过后，沿用同一 MAIN 控制器和 Room 领取事务。
逐次确认与本次有界授权分开，重新检查前台、选择、授权和代际。
`:app:testDebugUnitTest` 定向 7 类 91 项通过，无跳过。新增回环验证单会话三次真实 POST、
两次定位回执、报告留在人审、双击、撤权、后台变化、原件替换、空匹配、重做 A 保留 B。
权限和生命周期用可控宿主回调驱动，不代表实际设备的系统事件。

### L4 报告审核、另存与交付复核

2026-12-13，补齐已验收对照报告的独立 Markdown 另存与双端交付复核。
另存前需人工验收，完整明文预览将外来文本置入缩进代码块，校验敏感内容、绝对路径与双向控制符；
先在 Room 登记待核对目标与预期 SHA-256，再经 `CREATE_NEW` 与 `NOFOLLOW_LINKS` 独占写入并回读核验。
写后登记失败保留原文件与待核对记录，人工复核只确认当前摘要相符而不冒认原始写入方。
审核截图复核中定位并修复 `ComparisonAction` 中 `SnapshotStateList` 直接比对导致未修改草稿误标「人工修订」及重复标题的问题，
同时调整 360 dp 屏宽下的模式切换位置。

`:app:testDebugUnitTest` 定向 8 类（`AgentProjectTest`、`EvidenceProtocolTest`、`EvidenceSourcesTest`、
`ReportDeliveryTest`、`AgentTaskPanelTest`、`ProjectCenterTest`、`AgentTaskControllerTest`、
`RustResponsesRoomToolIntegrationTest`）共 95 项全部通过，失败、错误、跳过均为 0。
其中 `ProjectCenterTest.selectedFilesThroughApprovalReviewAndSave` 从项目资料页实点双选、编辑行段、
选对话建任务、切至有界自主执行、展开引文、修订结论、人工验收、预览并另存 `Report-v1-1.md`、
核对摘要并打开目录，全程核验 3 次真实 POST、隔离哨兵与原件未改，逐张复看
`compare-consent`、`compare-citation`、`compare-export`、`compare-delivery` 四张 360 dp 宿主截图。
真机权限窗口、真实文件系统与外部编辑器仍保留 `verification_pending`。

### L5 综合验证、Lint 清理与实包审计

2026-12-13，按 Room 29 → 30 的实际源码树核对并同步 `config/architecture/critical-file-hashes.txt`
与 `config/architecture/stable-identifiers.txt`。在受管 HostTests 与 WSL `Ubuntu-26.04` 环境下串行完成全仓门禁：

- `check_documentation.py --repository . --base 563f278741341112fa7999eb2cf62c8dab162cd0`：641 个文件，0 个问题。
- `check_formal_readiness.py --repository .` 与 `check_architecture_boundaries.py --repository .`（`phase=m03`）：均通过。
- `python -B -m unittest discover -s ci/test -p 'test_*.py'`：568 项中 566 通过、2 跳过、0 失败/错误（53.8s）。
- 全量 Gradle 矩阵（`:buildSrc:test testDebugUnitTest compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac lintDebug --continue --stacktrace --no-build-cache --no-daemon --console=plain`）：24m 02s 通过（874 任务中 59 执行、815 UP-TO-DATE）。1,676 份测试 XML 共 10,913 项，10,891 通过、22 跳过、0 失败、0 错误（`app` 6,154 / 跳过 14、`buildSrc` 40、`nightmare` 1,734 / 跳过 7、`reader` 2,876 / 跳过 1、`terminal` 92、`webtoapp` 17）。AndroidTest Kotlin/Java 编译通过，未执行设备用例。
- 核查全仓 15 份 Lint XML 与本轮变更文件交集，定位并修复 3 处新增 Warning：`AgentTaskPanel.kt` 的 `MutableCollectionMutableState`（改用不可变 `List<String>?` 与 `listSaver`）、`agent_line_count` 的 `PluralsCandidate`、以及 8 套资源中已无引用的 `agent_center_no_tasks`。未修改 Lint 基线。复跑受影响 8 类 95 项单测、AndroidTest 编译与 `:app:lintDebug`（23m 58s）全部通过，15 份 Lint XML 共 5,295 Warning、164 Hint、0 Error/0 Fatal，本轮变更文件新增告警为 0。
- 串行构建 `:app:assembleDebug --no-daemon --console=plain`（2m 22s）通过，生成 `build/android/app/outputs/apk/debug/app-debug.apk`（2026-12-13 03:48:05 +08:00，565,381,522 字节，SHA-256 `01015104473da678fa94a55f9a147f3845849421920a820a86764851da9eae28`）。
- 实包审计 `tools/android/audit_android.py`（独立证书锚点 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`）通过：`com.kiyori`、`0.1.0 / 1`、`minSdk 26 / targetSdk 36`、唯一 Launcher `com.ai.assistance.operit.ui.main.MainActivity`、V2 签名、`arm64-v8a`、ZIP 与全部 88 个原生库 16 KiB 对齐、JNI 与无障碍/生图组件核验全部通过。
- DEX 审计 `ci/script/check_message_processing_dex.py` 0 违规：`executeSendUserMessageTurn` 大小 29,411 / 100,000，三个续体寄存器 36/64、34/128、37/128；已核对 `ReportDelivery`、`EvidenceProtocol`、`AgentTaskRepository`、`ReportExportKt`、`ComparisonActionKt`、`ProjectCenterKt`、`AppDatabase_Impl` 均打入 DEX。
- 本轮涉及 Room 29 → 30 升级：同签覆盖升级前请先通过「设置 → 更多功能 → 存储与路径 → 日志与自动备份 → 管理数据库备份」留存升级前兼容备份；需要回退旧包时须使用该备份恢复，不可用旧版直接打开 v30 数据库。真机安装与覆盖升级、真实模型与计费、真实用户库、系统权限弹窗、读屏/IME、OEM 后台限制及远端 CI 保持 `verification_pending`。

## Agent Workspace 2.0 云端候选

起点 `563f278741341112fa7999eb2cf62c8dab162cd0`，仅写 `codex/agent-workspace-2.0-20261213`。
终端固定 `bbf95230005c3e11ac142d7b9b5be4639db49f04`。不操作设备、真实模型、发行或 main。
按 S1 中心、S2 项目、S3 执行与对话、S4 资料证据、S5 审核与导出、S6 回归推进。逆序撤回，保留外部文件。

### S0 源码与导航审查

| 入口与保留能力 | 原问题 | 决策与验收 |
| --- | --- | --- |
| 抽屉 main.projects，项目搜索、归档、阶段分页 | 任务缺少新建、来源和跨项目筛选，空态混淆 | 同一主栈，选现有单角色对话后保存，列表只解码当页，详情返回保留查询和位置 |
| ProjectDetails，关联、工作区、资料、交付 | 设置与内容混排，列表过长，任务打开与切聊天难区分 | 分概览、对话、任务、资料，项目仓库核验成员与修订，任务优先进入详情 |
| TaskDetails 与对话任务，计划、验收、重做、委派、历史 | 当前动作在计划之后，技术标识过早，缺回复正文 | 共用控制器，先目标与已验收进度，再当前动作和计划。过期、未知、历史不得误执行 |
| 对话详情，消息修订、审计分页、注释与导出 | 默认诊断、数字下标、固定头挤占消息视口 | 先概览，再消息、任务、审计。无审计也能进任务，旧审计接口与脱敏保持 |

证据来自 Compose、ProjectRoutes、ChatViewModel、Room v29、任务控制器与现有测试源码。
视觉、焦点、字号、返回及宿主交互须单独实测。页面只持有筛选、草稿、选择与展开状态。
不另建导航、消息提交、工具授权或文件存储所有者。

### S1 与 S2

S1 `064e87a` 支持来源标题搜索、按阶段分页、选择单角色会话、创建前比对归属。搜索不含目标正文。
S2 使用项目 ID 限定同一任务查询，分区保留位置，设置收纳编辑、目录入口及归档。
只允许显式关联当前对话，可逐项解绑。交付区仍限定最近 40 项，文件元数据不代表正文相同。
SQLite 合成库直接执行 DAO 两段 SQL，覆盖同时间分页、已归档、群组、活动任务及历史解绑。
S1 架构检查通过。Android 交互未实测，见末轮验证。

### 任务入口二次设计

按工具箱空态和文档库筛选方式区分无记录、无结果与失败。列表优先待验收，恢复前核对已有副作用，
历史收起进度图。任务目标仅查 v29 写入器的目标字段，新增引号、通配字面量及跨字段反例。
目标、步骤、模式、确认四阶段共用草稿，重新选会话可保留草稿。保存后另行运行。
本阶段 SQLite 与 AAPT2 通过，Robolectric 新路径待本地验证。

### S3 执行台与对话

执行台把当前步骤、核验原文、停止或恢复置于计划前。新增退回、已验收原文读取及交付复核。
对话详情改为概览、消息、任务、审计，审计详情按需打开。覆盖无审计、控制器移除及退回竞争的
宿主用例已写，原生渲染与实际点击仍待验收。撤回时先撤销入口，再撤销查询和仓库动作。

### S4 资料对照

项目资料双选与限定范围预览走原文件授权。EvidenceSourcesTest 在 Linux 临时目录用实际 Kotlin
文件流跑过四项，包括换内容、取消、链接、替换及范围。未模拟 Android ASK 窗口，实机待验。
文件读取和模型同意分离。撤回此切片先去掉项目入口，再撤回摘要流复用。

S4 第二切片串接三步人工协作、隔离请求、原账本、引文和报告编辑。协议与文件 7 项 JVM
测试通过。Room 授权和原生 Responses 回环反例已写，Android/原生 JNI 未运行。回环以本机
HTTP 400 检查错误前的真实 POST 及登记，不能证明成功链。自动跨步没有开放，完整 MAIN
成功链、流式配置、恢复、切后台、审计、隐私和无障碍保留 verification_pending。

## 2026-12-12 下一阶段 · 有界自主执行与项目空间

本阶段从 `main / f82740dccf162b5a4edf2e3410853a681e6c4e68` 开始。以下编号仅指本阶段，前序证据保留原义。

| ID | 实施与依赖 | 风险、验证与回滚 |
| --- | --- | --- |
| A0 | 主聊天启动时核对失主运行，核实回执与原账本 | Room 并发、错配、删除与重启测试。保留兼容读，撤回执行入口可停止新领取 |
| A1 | 依赖 A0，用户明确授权的有限调度，仍走原权限和回执 | 暂停、切换、取消及跨步预算回归。关闭自主入口后保留人工核对 |
| A2 | 依赖 A1，限定可复核的验收条件 | 两步回环与反例，失效时停止，撤回策略并保留历史 |
| B1 | 复用项目与任务仓库，接入抽屉、列表及详情 | 查询边界、归属与导航测试，独立撤回入口 |
| B2 | 依赖项目入口，按显式来源关联上下文和文件 | 隔离、撤权与路径测试，解除引用不删除文件 |
| C1 | 前述闭环后复核原子任务与工具接线 | 先验证授权交集和取消，不能证明时禁用自动委派 |

仅使用隔离宿主夹具与回环服务。真机、真实模型、用户库、远端 CI、发行均单列验收。

### A0 执行链与证据

| 位置 | 可观察事实与限制 |
| --- | --- |
| MAIN 服务、协调委托 | 任务固定 chatId、正文和空附件，保留草稿。协调委托再次检查当前对话与角色。切换不授权跨会话后台运行 |
| 消息处理委托 | 每聊天槽位原子分配 submissionId、turnId。Busy 未获槽，Rejected 未受理，Accepted 仅代表已受理。最终消息交给对应回执，清理释放匹配槽位后才有终态 |
| beforeProvider | 先绑定运行、提交、回合和消息时间戳。绑定不证明已经发到网络，绑定后异常按不确定处理 |
| Provider 与工具 | Responses writer 建立 localExecutionId，工具仓库持有 operationId、授权代际和 attempt。普通协议没有同等持久回执。权限和校验通过才计直接执行，内部动作、摘要及独立子任务另计 |
| finish 与验收 | 原回执对象、唯一消息行、变体 0、完成时间、正文指纹和实际登记的账本共同限定证据。复核已验收前缀，禁止替换同文消息。外部文件只能说明观察时的状态 |

2026-12-12 起点执行 `:app:testDebugUnitTest --tests '*AgentTaskControllerTest'`，原 12 项通过，
新增 3 项失败，分别复现无观察者时失主未收口、同聊天串回执、同文重插仍可验收。
修复后追加已登记执行丢失的反例。相同 Gradle 入口按类名筛选 AgentTaskControllerTest、
AgentProjectTest、AgentTaskPanelTest、ChatHistoryManagerHardeningTest、ConversationCompactionContractTest
及 RustResponsesRoomToolIntegrationTest，最终 XML 64 项全部通过，无跳过。正式准备、架构与文档
检查通过。检查点增加可选字段，Room 仍为 v28。回到旧客户端请先恢复兼容快照。

### A1 与 A2 交付计划

复用 MAIN 控制器、原生工具准入、Responses 与人工验收事务。先支持用户选定的算式和预期值，
每步仅一次精确 calculate，非等式交给人工。验证两步真实账本、错值、超时、权限、暂停、
额度保留和旧任务。模型建议只能经用户确认转回协作模式。撤回入口不删除历史记录。

2026-12-12 隔离回环以真实 Room、Responses Provider、Rust JNI、原工具管理器和计算器核对两步。
夹具替代聊天提交适配、权限回答和最终消息写入，使用原回合槽完成终态释放。第二步领取前检查
第一步已经验收和槽位已经归还。两次 HTTP 请求、两条不同的操作和两个 HOST_V1 验收均持久化。
错值只进入人工验收，拒绝权限和删除操作记录不会启动第二步。没有调用真实服务或启动完整聊天界面。

缺失策略字段和时钟截止误判在修复前的控制器 24 项中复现 2 项失败。策略 v1 使用必填字段，
缺少整个策略的旧任务保持协作。超时在准入处复核。服务通过 AIToolHandler 观察权限变更，
不引用界面权限类型。正式准备、架构边界和文档检查通过。

最终在 A0 的六类上增加 AutomaticToolPermissionTest，七类 XML 共 79 项通过，失败、错误、
跳过均为 0。AndroidTest Kotlin 和 Java 编译通过，末轮为 UP-TO-DATE，未运行设备用例。
真机、真实模型、锁屏与进程回收、用户库和远端 CI 仍为 `verification_pending`。

### B1 项目入口及查询

共用原聊天 ViewModel 和项目仓库，一级抽屉入口保持原快捷项顺序。详情使用独立路由，原对话面板
保留。列表每页 20 项，检查点只解码当前页与一项翻页提示。项目活跃筛选和聚合不需要读取消息。
隔离验证空项目、跨页、不写入观察、原始和当前归属、横屏与大字体、抽屉与返回。撤回入口不改变数据。

2026-12-12 两轮定向 XML 各 128 项全部通过，无跳过。包括 KiyoriShellStateTest、
KiyoriAiDrawerHostContractTest、AgentTaskControllerTest、AgentProjectTest、AgentTaskPanelTest、
ProjectCenterTest。Robolectric 覆盖 360dp、1.5 倍字号和 960×600 横屏，复测包含步骤排序。
原生路由经 integration 接入，复用注册表列表项。已逐行审查 KiyoriApp 仅对项目中的打开对话
恢复原 AI 主栈，同步根文件 SHA-256 快照。AndroidTest 已编译。真机手势、IME 和草稿连续性待验。

### B2 默认工作区与项目资料

Room 28 → 29 新增可空来源对话 ID、资料引用表与时间排序索引。旧项目无默认来源。只复用 Android
本地工作区，从新建对话的审计事务回读关联和用户确认的原路径，原对话不会被覆盖。资料不进入模型
上下文，不改变权限、记忆或角色。解除关联级联删除资料引用，保留文件。退回旧版前恢复兼容备份。
按隔离迁移副本、旧任务、删除、同路径不同归属、过期确认、文件核对和原生界面交互验证。

2026-12-12 两轮定向九类均 165 项通过，0 失败、错误和跳过，AndroidTest 完成编译。
末轮追加交付物核验前后复核绑定与解除关联拒绝打开测试。正式准备、架构及文档检查通过。
复核根入口仅接线原文件管理器，Room 仅增加项目来源、索引、材料和迁移预检，同步对应哈希和表名。
未实现独立项目记忆、自动检索及跨环境文件访问。设备权限、旧版覆盖安装仍待验证。

### C1 受限协作及工具发现

复用原 EnhancedAIService 子任务、SubtaskExecutionState 和执行管理器，父尝试只领取一次。
只允许用户主动委派无工具审查，父任务仍需人工验收。复核取消传播、权限交集、超时、重复领取、
窗口、旧数据、过期绑定和不可执行的建议。关闭委派入口可撤回功能，保留历史。

文件、浏览器、终端、题库、网页打包、媒体与记忆已有 owner。内部 file_info 的文件管理器模式
可生成 SHA-256，但模型可见的 read_file 未声明摘要选项。保留内部工具范围，复用原读权限、
产物根与可取消的摘要实现。核对参数、环境、文件类型、大小、变更和失败不能转为读取正文。

2026-12-12 只读审查首轮 111 项、含确认界面 112 项、加入撤权、重启、摘要和原生执行入口
回归后 152 项全部通过。Node 运行 `node --test extensions/subagent/tests/subagent_protocol.test.cjs`
14 项通过。审查控制器用隔离子调用测试，生产模型调用、真实权限窗口、后台与设备仍待验证。

复查 A2 发现原测试直接构造工具清单，普通模型目录未包含内部计算器。补充任务专用发现路径，
保留普通目录，在角色及全局工具管理中加入计算器。更换为生产参数声明与实际请求体构造器，
本地回环服务器核对收到的唯一函数和 expression 参数。两步仍使用原槽位、模拟授权和最终消息写入。
末轮 13 类 153 项无失败、错误和跳过，AndroidTest 编译、正式准备、架构及文档检查通过。

### 综合验证与交付

2026-12-12 至 13 日，Windows 受管工具链启用 HostTests，实际 WSL 为 Ubuntu-26.04。
基于 `26a67b029` 完成全仓矩阵，首轮 29 分 39 秒。核对变更行发现 6 条 PluralsCandidate，
修正数量文字，保留原占位符、Lint 基线和规则。复核 8 种语言的 5 组格式，覆盖 0、1、12、64。
最终 Android 源码子树为 `aca4faba049be0a2dd025418a5e4ec5632d6bb23`。

```powershell
. .\tools\android\activate.ps1 -HostTests
$env:KIYORI_PTY_WSL_DISTRO='Ubuntu-26.04'
.\gradlew.bat :buildSrc:test testDebugUnitTest compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac lintDebug --continue --stacktrace --no-build-cache --no-daemon --console=plain
.\.venv\Scripts\python.exe -B -m unittest discover -s ci/test -p 'test_*.py'
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

- 两轮各 1672 份 XML，10882 项中 10860 通过、22 跳过，失败与错误均为 0。
  末轮 18 分 24 秒，874 个 Gradle 任务中执行 41 个、833 个为最新。app 两轮执行各 6124 项，
  WebToApp 17 项首轮执行。末轮复用 WebToApp、buildSrc 40 项、终端 92 项、阅读 2876 项、
  Nightmare 1733 项。跳过分布为 app 14、阅读 1、Nightmare 7，含账号、联网、模型包、
  文件系统与办公环境限制。AndroidTest Kotlin / Java 编译通过，末轮复用，无设备执行。
- 末轮 15 份 Lint XML 共 5292 个 Warning、164 个 Hint，0 Error、0 Fatal，变更行无新增告警。
  既有弃用提示和基线中已匹配不到的 15 条记录未调整。Python 初轮 566 项，
  补充发送审计回归后 568 项中 558 通过、10 跳过，无失败。
  正式准备、架构边界检查通过。远端 CI 另行核对，未以本地测试代替。

```powershell
$apk='build/android/app/outputs/apk/debug/app-debug.apk'
$cert='d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e'
.\.venv\Scripts\python.exe -B tools/android/audit_android.py $apk --expected-certificate-sha256 $cert
.\.venv\Scripts\python.exe -B ci/script/check_message_processing_dex.py --apk $apk --apkanalyzer "$env:ANDROID_HOME/cmdline-tools/23.0/bin/apkanalyzer.bat" --json
```

- 12 月 13 日 00:08:51（北京时间）生成 Debug APK，2 分 22 秒。429 项执行 43 项、缓存 1 项、
  最新 385 项。561416458 字节，SHA-256 为
  `cd5e150e718eed154f9a20753c91bf4f54ff07926644a7c55850a81074d67303`。
  首次误用 SDK 默认调试证书，按构建签名配置及两份已登记历史包的同一证书重新核对。
  V2 签名、`com.kiyori`、0.1.0 / 1、唯一启动页 `com.ai.assistance.operit.ui.main.MainActivity`、
  仅 arm64-v8a、ZIP 与 88 个本地库的 16 KiB 对齐均通过。
- 在 50 份 DEX 核实 15 个目标类各一份，含数据库及两个 DAO 实现。核对 28 个 JNI 方法、
  2 个回调签名、102 个 JS 暴露方法，以及 14 个 ToolPkg 与 3 个桥接文件。未构建 Release。
- 发送审计首次查找旧 `sendUserMessage` 启动类失败。以源码和实际 DEX 定位到
  `submitUserMessage`，只接受唯一顶层启动 Job。新增正反例先失败后通过。原限制下复测
  启动、执行和收集分别使用 36/64、34/128、37/128 个寄存器，执行方法大小 29411/100000。
  审计脚本与文档更新后 Android 源码树未变。

### 设备人工验收清单

以下均为 `verification_pending`。由用户选择一台 arm64-v8a 测试机和隔离资料，记录系统版本、
OEM、安装的提交与 APK SHA-256。仅使用自行授权的测试模型。先保留同签名旧包，用「设置 →
更多功能 → 存储与路径 → 日志与自动备份 → 管理数据库备份」立即备份，另存测试工作区。

| 操作 | 预期结果 |
| --- | --- |
| 同签名覆盖升级，打开旧任务、聊天和项目 | 原资料可读，旧任务保持协作，无自动发送、迁移清库或目录覆盖 |
| AI 抽屉打开项目与任务，建空项目，再关联已有对话 | 建项目不增加对话。返回原聊天，草稿和滚动位置保留。横屏、大字体、深色及键盘下操作均可达 |
| 用已关联的 Android 目录作来源，分别普通新建和确认使用默认工作区，关联一个临时文件 | 只有确认创建的对话使用来源。核对文件、打开所在目录、修改和删除文件均反映真实状态，移除引用不删除文件 |
| 选择 Responses 原生工具，允许显示 calculate，确认两行 6*7=42 与 7+8=15 | 先核对第一步的真实工具回执，通过后才领取第二步。关闭详情再从全局任务进入，无重复提交，显示两条验收 |
| 将第一行预期改成 41，另测隐藏工具、拒绝权限、暂停、切换对话、退后台及强制结束进程 | 错值需人工核对。其他情形不再自动领取下一步。重启后未知执行不会自动重发，核对原对话和文件后再决定是否继续 |
| 协作模式待验收时委派只读审查，另测停止审查、取消父任务、过期后返回 | 未确认不发送，工具调用为零，建议不能验收。单独停止保留父任务。取消或失效不因迟到结果推进 |
| 未结束任务期间尝试归档、改指令及解绑，再结束任务重试 | 运行绑定受保护，结束后允许受支持的操作。解绑不会把旧交付记录转给另一项目 |

失败时先停止新请求，记录任务阶段、运行时间与对应对话。查看「对话详情 → 时间线 / 原始事件」
和「工具箱 → 应用运行日志」，导出前核对隐私。取消本地操作不会撤回外部副作用。需要回退时保留
现场副本，在隔离环境用匹配版本旧包恢复升级前备份，禁止用旧包直接打开 v29 数据库。

### README 变更说明

- 目标读者：从概览进入任务的单角色对话用户。
- 变更理由：新增可主动选择的有界执行，旧概览的每步人工验收只适用于默认协作模式。
- 权威来源：AI 执行契约、上手指南、AgentTaskController、AgentTaskRepository 与 TaskPolicy。
- 排版验证：以起点 SHA 运行文档检查，641 个文件 0 个问题。离线预览两版变更段落在 360 和 1100 像素宽度下的换行与链接，均可读。
- 双语核对：已核对入口、默认模式、原生回执范围和中断限制，安装渠道与其他导航未变。

## 工作队列

| 标识与状态 | 事实、目标与实施范围 | 依赖、风险与验收 | 回滚 |
| --- | --- | --- | --- |
| N0 构建与审计通过 | 基线的优化构建在 R8 可选类、Lint FIR 分析失败。已核对固定 Node 的 MCP | 固定源码复跑，检查真实 DEX、mapping 和反射入口。设备事务另验 | 去掉命令行开关，复核普通变体 |
| A1 宿主与构建通过 | 普通聊天已有独占回执，缺少跨回合目标与人工验收。在对话详情加入任务，复用主聊天、原权限与账本 | Room 迁移、并发抢占、取消、迟到、重新打开、未知副作用及证据失效须有回归。不能靠模型声称完成 | 撤回 UI 与执行接线，保留兼容读库路径，降库前需迁移前备份 |
| B1 宿主与构建通过 | 分组与工作区路径不能独立表达项目。提供显式关联与跨会话查看 | 依赖 A1。核对同路径不同项目、环境变更与解除关联，不删除真实文件 | 保留关联表，撤回项目入口 |
| A2 宿主通过 | 跨回合证据可能变化。复核已接受结果、重开后续步骤和按需采纳计划建议 | 依赖 A1 与 C1。验证陈旧修改、无权限扩张、缺失用量与快照可读 | 保留可选字段，独立撤回提案 UI |
| C1 宿主通过 | 规则读取与压缩已有入口。约束来源和预算，核验恢复时上下文连续性 | 依赖任务与工作区身份。合成多轮、过期输入、权限与压缩失败测试 | 独立撤回请求投影，保留执行与审计 |
| D1 宿主与构建通过 | 从手机操作完成证据、跨工具验收中选择有复现依据的问题 | 仅用本地夹具，现场手势、真实模型另验 | 独立撤回对应变更 |
| V1 本地通过 | 按改动风险串行验证、审包并分段交付 | 检查实际 XML、APK、候选 Git 树、新鲜克隆和远端 ref | 仅新增修复或反向提交，不改写历史 |

## 2026-12-12 基线

- 主仓与子模块初始干净，远端 main 与起点一致。项目激活脚本作用于当前进程，
  `tools/android/check_environment.py` 返回 ready。Node 26.13.1 / npm 12.2.2
  执行 `npm --prefix tools/mcp_bridge test`，19 项通过，Android bridge 资产无差异。
- WorkManager 由现有工作流调度器持有，手机后台应用任务切换属于系统操作工具。
  单次子任务预算、摘要安全提交、供应商执行、工具账本、记忆库和审计继续使用原有入口。
- 未指定可安装的隔离 Android 目标。设备 Room 事务、真实供应商、OEM、Release 和远端 CI
  保持 `verification_pending`。

### README 变更说明

- 目标读者：希望在现有对话中执行、检查并继续多步骤任务的用户。
- 变更理由：“对话详情”新增持久化任务与逐步验收能力，需要在 AI 能力概览说明入口和人工核对边界。
- 权威来源：AI 执行契约、上手指南、`AgentTaskPanel`、`AgentTaskController` 与 `AgentTaskRepository`。
- 排版验证：以起点 SHA 执行 `check_documentation.py --write-catalogs --base`，641 个文件无问题，目录只新增本专项。用仓内 React Markdown 和 GFM 渲染双语变更章节，Chrome 360 / 960 像素预览无重叠、截字。
- 双语核对：两版都说明普通单角色对话的任务入口、逐步验收与中断后先核对结果，均指向同一指南。安装渠道和原有章节导航无变化。

## 2026-12-12 验证记录

### A1 任务回合与人工验收

- 迁移 26 → 27 只增加 `agent_tasks` 和索引，旧会话不自动创建任务。更新 Room 指纹与
  精确版本快照。任务页由对话详情持有，平台日志新增一个控制器消费者，只记录操作类别和异常类型。
- 首轮定向 JVM 测试 79 项有 1 项失败。无说明的恢复请求校验异常传播到普通父协程，
  已将操作结果交还发起者。新断言确认拒绝后仍保持暂停，原取消、迟到和权限检查保留。
- `:app:testDebugUnitTest` 定向复跑含两项旧库迁移。XML 10 个类、81 项，失败、错误、
  跳过均为 0。Robolectric 运行真实 Room、Compose 360 dp 和 1.5 倍字体；
  回环 HTTP 夹具使用生产 Responses 提供方、Rust JNI、执行仓库、工具协调器、计算器和回执，
  模型输出、权限输入和聊天宿主提交由测试控制。未覆盖真实模型或整机服务生命周期。
- `check_formal_readiness.py --require-main`、`check_architecture_boundaries.py --require-main`
  和以本轮起点执行的 `check_documentation.py --base` 通过。首次架构检查发现的入口依赖、
  旧日志入口与持久化快照已更正。
- N0 第一次 `:app:assembleNightly -Pkiyori.nightly.r8=true` 未生成有效产物。R8 报告
  五个缺失类，另有 `lintVitalAnalyzeNightly` 在源码发生变化时报告 FIR 错误。
  此轮不据此判断最终源码的 Lint 结果。

- 同源 `:app:assembleDebug --no-daemon --console=plain` 通过，实包 561,360,766 字节，
  SHA-256 `83e912a6cb2fb5e3ab5d3e9b833812a0785321a723009ea8fddd9ed93781a7dd`。
  `audit_android.py` 独立证书、Launcher、ZIP、ELF、88 个原生库与依赖通过。50 个 DEX 内
  确认任务页、执行对象、控制器、仓库、Room DAO 实现，逐项复核 28 个 JNI 方法及 2 个回调。
  14 个 ToolPkg、3 个 bridge 文件与生成目录或源文件逐字节一致。仅供本阶段追溯。

### B1 协作项目

- A1 本地候选 `bcf100a2f259ca3d60be7fa78b320d66337bb905`。首次候选卫生检查因 N0 两个未提交文件拒绝，
  已把 N0 修正单独保留并复核一致候选树。其余候选检查以本轮起点与实际提交为准。
- 项目身份使用 27 → 28 迁移，不从分组或路径推断。仅在任务请求附加版本化偏好，
  在事务内保护新建对话及其项目关联。项目视图只显示当前关联且创建时归属一致的近期任务，
  文件按需核对。旧版不能直接打开新库，回退仍需升级前的兼容快照。

- A1 候选卫生、Markdown 链接、本地化及新鲜克隆通过并推送；本地、跟踪和远端 main
  已核对为 `bcf100a2f259ca3d60be7fa78b320d66337bb905`。沿用既有本地化差距和历史链接排除项。
- B1 首轮编译发现可空状态委托、旧库绑定参数类型问题，修正后 11 类定向测试 87 项通过。
  复审发现恢复上限仍为 26，会拒绝 A1 的 27 和本阶段 28。现用一个编译期常量约束
  Room 与恢复器。把已失效的独立数字快照替换为注解、常量值、恢复引用三处约束。
- 备份修复后 `:app:testDebugUnitTest` 的 15 类定向回归 128 项，失败、错误和跳过均为 0。
  其中 6 项项目验证包括真实 Room、临时物理库、合成旧结构、隔离预检副本升级和原文件不变、
  新版重开、未来版本及同版缺表拒绝。未恢复真实用户库。Robolectric 检查 360 宽大字和
  960 × 600 横屏，未代替设备验收。

- 修正后正式准备、架构和文档检查通过。重新执行 `:app:assembleDebug` 和独立证书实包审计，
  564,937,850 字节，SHA-256 `90b7706f4a91a3470e6a644141a2e5835cc43684f1cbd32cbbaf4425f470b50b`。
  50 个 DEX 包含任务、项目、DAO 与 UI，QuickJS 103 个公开方法签名、JNI 28 项与回调 2 项、
  ToolPkg 14 件与 bridge 3 件均通过本地检查。保留设备恢复、进程终止和真实服务验收。

### C1、A2 与 D1 本地验证

- B1 候选 `82d8234f7cc882f961231da62eb08210ba473482`。已通过起点到该提交的卫生检查。
- C1 使用既有二进制文件工具和权限判定。验收包括源身份、编码、预算、敏感命中、权限撤销、
  真实 Room 摘要提交后的继续执行、原消息证据及产物复核。Android 文件工具另有设备夹具。
- A2 的建议仅修改未开始步骤，用户确认时重新从精确回复派生。已使用量只采用完整供应商回报。
- D1 对重复布尔键的编译前夹具复现了误验收。变更限制完成判定和复核，不执行实际手机操作。

- B1 候选链接、本地化和新鲜克隆通过，已推送且三处 main 同为 `82d8234f7`。
- `:app:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin` 和
  `:app:compileDebugAndroidTestJavaWithJavac` 联合执行。首次 160 项两项失败，原因是宿主
  没有 AndroidKeyStore、夹具把合法新步骤 read 当作 review。改用原有
  `ChatHistoryManagerHardeningTest` 的测试密钥及真实审计路径，同时断言新步骤合法和重复步骤拒绝。
  复跑 24 类 160 项全通过，失败、错误和跳过均 0。AndroidTest 仅编译。
- 长会话覆盖 120 轮中英混排、未闭合工具和陈旧范围拒绝。另用真实聊天管理器提交合成摘要，
  从运行时视图移出的原消息仍可复核，任务重新加载后保留项目及未完成步骤，伪完成摘要和回复
  不能代替本地文件。未触发真实模型生成摘要，未联调远端知识召回。
- 不改变已有记忆配置、用户窗口阈值与工具协议。规则只按显式允许投影，Linux、SAF、特权工具
  的底层读取和设备权限仍需现场核实。已执行正式准备、架构与文档检查。

- D1 拒绝重复和转义后重复的决策字段、类型错误、过长和多文档响应。过期窗口不能触发
  纠正动作，暂停后复核取消和窗口。5 项判定回归全通过。未在真实应用执行点击。
- A2+C1 提交 `6871dbf4be25b1a91605891e9a434394dff2d6ee`。上述定向回归及阶段 Debug
  使用包含 D1 的集成源码。实包 564,953,770 字节，SHA-256
  `0544fd10e62d1248fa34218d121124d47119cd77c49bae7e4fe8d9fc73486d4f`。
  独立证书审计、任务和项目 DEX、QuickJS、JNI、ToolPkg 与 bridge 均通过。

### N0 与 V1 综合验收

- A2、C1 和 D1 的集成候选 `25585d8b8b58c0271952eb302ec9d99e9a957a46`，分两次提交以便独立回滚。
- 首次优化构建缺失五个引用。通过固定依赖的 `javap -p -c` 检查 PDFBox、Commons Compress、
  Markwon 和 SSHD 的调用点，只对已有能力探测或 Android 不进入的分支指定精确类名。
  复跑仅通过本次 Gradle 命令提高堆上限，不持久化开关或改变 Release 和资源裁剪设置。

- 集成候选四项检查通过。完整 Python CI 首次 565 项中 1 项失败、10 项跳过。A1 增加日志消费者，
  测试夹具仍少 1 条。补齐后 565 项 0 失败、10 跳过；激活固定 `-HostTests` 并显式使用现有
  Ubuntu-26.04，CMake、Ninja、宿主编译器与 WSL 用例均执行，565 项全部通过。
  修复提交 `b596097d9fe2edc8b270cd39094cc6adab7efa25` 以实际起点复验四项检查后推送。
  本地、跟踪、远端 main 一致，终端子模块未动。
- 优化实构建 `:app:assembleNightly -Pkiyori.nightly.r8=true` 成功，用时 14 分 56 秒，
  R8 9.5.29，未裁剪资源。7 个 DEX，410,768,857 字节，SHA-256
  `77a174fddc7ccfae70db62ef7e43cac7f66e23169d4cfa3cd716998f25218acf`。
  最终 mapping 1,072,739,464 字节，文件 SHA-256
  `b6926ac49fe668d60b5208faf64e2b1125b2b297a6221f45f0a439df07033c93`。
  原始 R8 ID `109fdd26e9d980a45f05bfca9ca5a9c5b32d1489ab460a7a03cfc0df1ef8342f`。
- 首次配对检查错把原始 ID 当作合并后哈希。实测 L8 与 Compose 追加段，修正分段核验并加入
  跨块及篡改测试。6 项 R8 回归和更新后的完整 Python CI 566 项均通过，无跳过。
  已配对实包和映射，检查项目与任务 DAO、控制器、运行及步骤、尝试和检查点的序列化类。
  `MessageImageGenerator.generateMessageImage` 的 Compose 堆栈映射收集有一条告警，
  该调用点反查不保证完整，不能据静态检查认定设备兼容。
- 去掉开关后普通 Nightly 构建 9 分 9 秒，29 个 DEX，477,149,267 字节，SHA-256
  `eba402276e19748ea8c7d89d4995904cd84521ec61483180452d310c7bd1d3e6`。
  唯一携带 R8 标记的 `classes29.dex` 与 L8 脱糖输出逐字节一致，未执行应用压缩。
  开启优化后减少 66,380,410 字节，约 13.9%。
- 两种 Nightly 经独立证书核对、单启动入口、ZIP、88 个 ARM64 原生库、16 KiB ELF、
  28 个 JNI 方法和 2 个回调、103 个 QuickJS 方法及参数个数、Shizuku、Shower、图标抽样、
  ToolPkg 14 件和 bridge 3 件检查。初用 Debug 构建的证书锚点核对 Nightly 失败；
  已分别从实际签名配置的密钥库取得锚点。此机两个构建类型证书不同，不能直接交叉覆盖。

### V1 收尾回归

- N0 的构建规则与检查器提交 `3c58a56b7aa512fc1098d0b0844fd3266c58743e`。记录的两个
  Nightly 产物均对应本阶段 Android 源码，早于末尾的输入框、判定类和题库修正。
- 按全仓质量入口串行执行 `:buildSrc:test testDebugUnitTest compileDebugAndroidTestKotlin
  compileDebugAndroidTestJavaWithJavac lintDebug`，使用 `--continue --stacktrace --no-build-cache
  --no-daemon --console=plain` 和本次 Gradle 进程的 16 GiB 堆上限。
- 首次矩阵 10,842 项中 1 失败、0 错误、24 跳过。两页 8 个输入框直接调用 Material，
  已统一改为共享组件，保留输入限制。手机核验结果不再生成可绕过私有构造的复制方法。
- 第二次矩阵 10,842 项中 1 失败、0 错误、22 跳过。输入框合同 3 项均通过。
  `KIYORI_PTY_WSL_DISTRO=Ubuntu-26.04` 下强制重跑终端 92 项与 buildSrc 40 项，全通过。
  此次失败来自题库快速返回管理目录时，异步查询将路径从根目录写回“一级”。
  两轮 15 个 Android 模块的 Lint 报告均无 Error 或 Fatal，未修改 Lint 基线。

- `4310b953d1a103fd43b4f8a2ed7c41ea6ff61da2` 已分离提交输入框及判定类修正。
  题库失败点位于未改动的基线代码，旧查询在状态更新外校验代次并在更新内重写路径。
  现只让导航同步修改路径，在每次原子更新内复核代次、路径和视图类别，异步结果只写列表。
  真实 SQLite 测试覆盖快速回退后的最终目录、条目及收藏类别，保留原失败用例。
- 第三次全矩阵通过，用时 26 分 51 秒。874 个 Gradle 任务中 63 个执行、811 个为最新。
  1,671 份测试 XML，10,843 项中 10,821 通过、0 失败、0 错误、22 跳过。
  应用 6,085 项（跳过 14，含真实模型包、办公运行时、授权账号、网络和供应商现场）、
  WebToApp 17 项本次执行。复用本轮已运行的 buildSrc 40、终端 92、阅读 2,876
  （跳过 1 个仅 core 适用的用例）和 Nightmare 1,733（跳过 7 个真实模型或样本、Unix 文件系统用例）。
  题库 24 项全通过。无测试源的任务未计入。AndroidTest Kotlin 和 Java 编译通过，未安装或执行。
- 实际 15 份模块 Lint XML 共 5,292 个 Warning、164 个 Hint，Error 与 Fatal 为 0。
  已按实际任务图修正模块说明。正式准备、架构与文档复查通过。

- 末次串行 `:app:assembleDebug --no-daemon --console=plain` 成功，用时 1 分 35 秒。
  `build/android/app/outputs/apk/debug/app-debug.apk` 为 573,316,261 字节，SHA-256
  `3adc8ca627ff5cea3dd6ff97932a5e8496e16a647e54432926abe31d938e440b`。
  已核对 `com.kiyori`、0.1.0（1）、arm64-v8a、单 Launcher、独立证书、ZIP、16 KiB ELF、
  88 个原生库和依赖闭包、50 个 DEX、任务与项目的执行入口及 Room DAO、28 个 JNI 方法和
  2 个回调、103 个 QuickJS 公开方法和参数个数、14 个 ToolPkg 和 3 个 bridge 文件。
- `verification_pending` 保留给 Android 设备安装和升级、长期任务进程中断、真实权限、
  设备事务、OEM、外部模型和用户验收。用户自行安装，本轮不操作设备。
