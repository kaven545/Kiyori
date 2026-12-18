# AI 控屏架构重构与验收专项

## 2026-12-18 真机三场景故障根治、去 V2 收口与自适应思考升级

- 回滚基线：`main@2d281cc95`。基于荣耀真机三份诊断报告（计算器按比例到手价、美团主屏下单、哔哩哔哩小窗播放与首评），对照 `dsh-Go`（`Actuator.kt` / `MainScreenDriver.kt` / `PrivilegedDisplayCore.kt`）与 `Operit2`（`freefall.ts` / `tools.ts`）完成全链路根治与去版本号收口。
- 核心修复与架构升级：
  - **全面移除未发布期 `V2` / `v2` / `V1_VISUAL` 标识**：重命名 `IShowerSession`、`ShowerSessionClient`、`openSession`，协议默认 `PROTOCOL_VERSION = 1`；统一 `AutomationSummary`、`PRIMARY_*` / `HOSTED_*` / `COMPAT_*` 通道名与界面/文档文案，未触碰外部第三方契约版本号。
  - **Shower 死 Binder 断连与 `DISPLAY_OPEN_UNKNOWN` / `SESSION_HANDSHAKE_FAILED` 根治**：`ShowerBinderRegistry` 增加 `pingBinder()` 与 `IBinder.DeathRecipient` 实时失活清理；`ShowerServerManager` / `ShowerSessionClient` 增加并发互斥锁与零副作用 `DeadObjectException` 单次重启自愈；服务端空闲退出宽限由 15 秒提升至 120 秒并在会话释放时刷新活跃计时。
  - **计算器完成核验与零动作回合守卫**：`buildCompletionVerificationPrompt` 为按键任务提供独立核验提示（明确等号后公式自动隐藏属正常界面、禁止模型心算否决已证实结果）；`KeypadEvidence.corroborates` 兼容前导 `=`；`ScreenControlTurn.finish` 对 0 动作前置失败不标记 `unverifiedSequence`。
  - **美团主屏动态刷新误拒与自定义非可点击卡片双死锁根治**：`KiyoriAccessibilityService`（`gesture` / `globalAction`）与 `PrimaryAccessibilitySession`（`performPrimaryRawAction` / `performPrimaryNodeAction`）对齐窗口级连续性校验 `isObservationWindowCurrent`（免疫 `TYPE_WINDOW_CONTENT_CHANGED` 广告/计时器抖动，窗口切换/滚动/弹窗/人工触摸仍严格拦截）；参考 `dsh-Go/Actuator.kt`，在主屏 `KiyoriAccessibilityService` 与虚拟屏 `DisplaySemanticEngine` / `SessionManager` 同步实现“仅当目标节点与安全祖先均不支持语义点击、零语义点击尝试时，对裁剪可见中心派发单次手势”兜底，避免重复点击风险。
  - **B 站自定义标签 `NO_EFFECT` 纠偏与 `ScreenControlTurn` 有界恢复**：`PhoneAgent` 为非写入/非提交/非开关的普通导航 `ClickNode`（如「投稿」标签）在 `NO_EFFECT` 或 `NODE_REJECTED` / `NODE_CLICK_REJECTED_USE_TAP` 时注入精确四舍五入归一化 `[u, v]` 坐标 `Tap` 引导；`PhoneAgentFailureGuard` 区分真实页面切换与控件拒发；`ScreenControlTurn` 对普通非按键导航的干净止损允许有界恢复与单步接力，同时保持按键/敏感/用户停止/结果未知的严格硬锁。
  - **AI 控屏自适应思考强度与模型可观测性**：修复 `PhoneAgent` 长期硬编码 `enableThinking = false` 与未透传 `UI_CONTROLLER` 模型参数的问题，接入 `resolveScreenControlThinking` 与 `RequestThinkingQualityOverride`（常规步轻快、异常纠偏与完成核验自动开启中等思考 level 2），并在 `UI_AGENT_ACTION_PROPOSED` 审计事件记录实际 `model`、`thinking` 与 `level`。
- 验证记录（观察日期：2026-12-18）：
  - Shower `:app:testDebugUnitTest` 全部通过（含新增 `DisplaySemanticEngineTest`）；`tools/shower/build_server.bat` 重建 `libraries/shower/src/main/assets/shower-server.jar`（1,306,208 字节，SHA-256 `92bb0d16e16195c291791b1d04b4d98bde4e6c560f00a6b6384b12643a835302`）。
  - Android 定向回归测试（`KiyoriAccessibilityServiceTest`、`runtime.tools.agent.*`、`PhoneAutomationResultParserTest`、`ScreenControlResultLayoutTest`、`ToolExecutionManagerTest`）159 项全部通过。
  - `check_documentation.py` 656 个文件 0 个问题；`check_formal_readiness.py --require-main` PASS；`check_architecture_boundaries.py` 无新增违规（仅余未改动文件 `GenericWebSearchToolResultDisplay.kt` 的既有 `ARCH043`）。
  - 串行 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`（含单启动器与运行时打包校验）通过；`build/android/app/outputs/apk/debug/app-debug.apk`（570,869,835 字节，SHA-256 `dc59faaaf446ac039a3407e406d2e5ddd197e97a4ac555e17b0d0f153dc5f2a7`），包内 `assets/shower-server.jar` 与重建资产逐字节一致。
  - 荣耀真机三场景（计算器按比例、美团主屏下单停在付款前、B 站小窗播放并查首评）实机复验保持 `verification_pending`。

## 2026-12-18 从原始任务到屏幕证据

- 回滚基线为干净的 `main@82bf92c03`。仅修改 Kiyori，保留四工具、显示租约、控制代次、单一派发器与独立核验。无数据库迁移或新增回退。按提交逆序撤回，服务端源码与内置资产同步恢复。
- 对照本地 Operit2 `faa3d995e` 的 `automatic_ui_base/src/tools.ts`、`freefall.ts`、`indicator.ts` 与 `android-ui-server`（`ShellUiAutomation.java`、`UiServerMain.java`）。借鉴唯一按键、修订中断、返回后重新定位与稳定观察。Kiyori 继续由 `PhoneAgent` 对每个动作单独取证，不接受模型自报完成。
- 实施与复审修复：`ScreenControlTurn` / `KeypadSequence` / `KeypadEvidence` / `ScreenEvidenceReader` / `ScreenChoice` 闭合原始按键与设置约束、受理后只读等待、等号单次提交与算术矛盾否决；修复 `DisplaySemanticEngine` 与 `KiyoriAccessibilityService` 的 `parent=` 最近输出祖先传递及嵌套 Preference 行归属；修复 `ScreenEvidenceReader` 对 `V2_VISUAL` 通道的误拒；优化 `SessionManager.observeDisplay` 先收敛语义树再零拷贝抓帧以压低帧树偏差；补齐中文算符（乘以/除以/百分比）、前导 `=` 结果与 `result_final` 支持；主屏浮层 `UIAutomationProgressOverlay` 统一接入 `PhoneAutomationCoordinator` 与共享 `AutomationControlBar`（保留人工接管态补充不交回控制权与常驻暖琥珀急停），小窗 HUD 分离“停止任务”与“销毁小窗”并在活跃任务关闭前二次确认；优化结果卡与小窗管理卡语义配色与进度条排版。
- 验证记录（观察日期：2026-12-18）：
  - Shower `:app:testDebugUnitTest` 4 个套件 13 项全部通过；`tools/shower/build_server.bat` 重建 `libraries/shower/src/main/assets/shower-server.jar` SHA-256 为 `6024f427bfe8c87110f17875f0b91aaf2e50d6ebeec5b1349eeaca22051a2c3c`。
  - Android 定向单测（`runtime.tools.agent.*`、`screencontrol.*`、`PhoneAutomationResultParserTest`、`ScreenControlResultLayoutTest`、`PhoneAutomationOverlayTest`、`ToolExecutionManagerTest`）25 个套件 137 项全部通过，并复核 272dp/1.55x 窄屏大字与 368dp 深色卡片实渲染图。
  - `check_documentation.py` 656 个文件 0 个问题；`check_formal_readiness.py --require-main` 通过；`check_architecture_boundaries.py` 无新增违规（仅存既有 `ARCH043` 指向未改动 `GenericWebSearchToolResultDisplay.kt`）。
  - 串行 `:app:assembleDebug --no-daemon --console=plain`（含单启动器与运行时打包校验）通过；`build/android/app/outputs/apk/debug/app-debug.apk`（570,869,835 字节）SHA-256 为 `0dc57d91ceab6187b6c17559010ebfcfbcd7313bcc7d6b871a9bc349ee4b206f`，包内 `assets/shower-server.jar` 与重建产物逐字节一致。
  - 荣耀 BRT-AN00 / WIN RT2、iQOO 真机、真实视觉模型与 TalkBack 现场验收保持 `verification_pending`。

## 2026-12-18 小窗输入与连续按键复盘

- 以 `241bc1f90` 和起始本地补丁为回滚参照。录屏中搜索页被输入法遮挡，误触字母后连续报 `NO_EDITABLE_NODE`。另一任务在 20 步内漏按、错序，后续单步才显示 663。
- 先隔离自动任务与人工输入法，核对同屏快照和撤销边界。再稳定表达式页面身份，按当前输入校验下一键，保留显式预算和独立核验。同步审查现有卡片、日志和单步改动。
- 验收覆盖 Shower 与 Android 定向回归、服务端资产重建、文档检查与串行 Debug 实包验证。荣耀真机重跑两例、接管恢复键盘及多窗隔离保留 `verification_pending`。

### 实施与验证

- 多步小窗任务按控制代次申请输入法策略，接管或结束时恢复。单步读写共用别名与物理屏租约，严格绑定当前快照。拒发被键盘遮挡的点击，不跨代次自动重发，握手失败不重启共享服务。详见[输入与连续按键契约](../../doc-src/contracts/accessibility_automation.md#小窗输入与连续按键)。
- 进度识别区分中文运算符、公式读数和页面身份。按当前公式前缀核对下一键，独立核验前区分预览和等号。对话卡、步骤抽屉和控制栏区分控制权、轮次与动作数。
- Shower `:app:testDebugUnitTest` 9 项通过，`build_server.bat` 重建的资产 SHA-256 为 `7f327eb511ae443bd0711f0aeb2e42c91bd332c3cd3104c72138756a144ed9c9`。Android 定向测试覆盖 `runtime.tools.agent.*`、`NativeScreenControlPluginTest` 和 `PhoneAutomationResultParserTest`，共 90 项通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain`、原生模式检查与固定 JDK 的独立证书审计通过。APK SHA-256 为 `ad670e545c4b39c8bf6caaf14b05404aff420eeb166361d649ca19f47fd09e92`，包内 Shower 资产与上述重建资产逐字节一致。
- 全仓架构检查仍报 `ARCH043`。基线与本轮的 `KiyoriLogger` 导入文件集合相同，额外消费者为已有的 `GenericWebSearchToolResultDisplay.kt`，未修改该组件及检查规则。
- 真机复验须确认搜索框可见且只写入一次，查核作者、发布时间和播放状态。计算器分别从按数值和按比例启动，观察设置、逐键输入和等号后最终读数。两例均须在一次自动任务内独立核验，后续单步补做不算通过。

## 2026-12-18 控屏可靠性与交互再设计

**批次 0 至批次 4（同页误拒根治、控制权与单步统一、全量语义差量与荣耀计算器实测循环根因修复、感知视觉摘要、有序用户修订、以及卡片/抽屉/控制中心完善）已全部实施并通过双端 JVM 单测与 Debug APK 实包核验；真机复测与批次 5 扩展性能实验待续。** [查看对照研究、缺陷台账、架构与界面方案](01_reliability_and_interaction.md)。下方旧阶段记录保留为当时的实现说明，现场结论以重新验收为准。

| 顺序 | 依赖与验收 | 状态 |
| --- | --- | --- |
| 对照研究 | 2026-12-18，Operit2 本地 `546825cd9` 的插件模拟测试 59 项通过。Kiyori `dfbce8912` 两端页面键提取函数隔离回放，6 组同页样例中 5 组键不等 | 已完成源码研究和样例回放 |
| 批次 0 / 批次 1（同页误拒与诊断基线） | 新增 Shower 纯 Java `PageDispatchIdentity` 统一 `observeDisplay` 与 `peekLivePageIdentity` 结构化遍历与坐标目标命中重验；客户端分离服务端 `dispatchPageKey` 与进度 `pageIdentityKey`，对齐反馈过滤域并补充 `failureStage` / `eventsSent`；重建 `shower-server.jar` 并通过 `PageDispatchIdentityTest` | 代码与单测已完成；真机 `verification_pending` |
| 批次 2（输入所有权、控制代次与并发安全） | 复用小窗显式控制代次交接与 `CONTROL_EPOCH_DESYNC` 止损；`observe` / `act` 统一目标解析、短租约与全活跃态互斥、彻底移除 `Long.MAX_VALUE`；`OUTCOME_UNKNOWN` 接入 `queryReceipt` 有界只读核对；协调器命令序号防迟到撤销覆写；统一 `previewEpoch`、有界 64 槽有序触摸队列、按 `sessionHandle` 释放与注册表原子槽位预留 | 代码与单测已完成；真机 `verification_pending` |
| 批次 3（实测循环根治、感知摘要与用户修订） | 基于荣耀计算器实测（`860-25%+18=` 第 28 步 `LOOP_DETECTED`），将 `computeMutableStateDigest` 升级为全量语义树内容指纹 + 字段级差量描述，新增 `8 ↔ C` 清屏重试震荡检测与 `recentTrace` 诊断轨迹；新增纯像素感知 `VisualFrameDigest` 替代图片 UUID 哈希；引入有序 `TaskRevision` 账本贯通规划、动态只读策略与最终核验并脱敏入日志；同步实时尺寸与 `geometryRevision` | 代码与单测已完成；真机 `verification_pending` |
| 批次 4（卡片、结果解析、抽屉与控制中心） | 修复实时/历史步骤抽屉为 `KiyoriDrawerScaffold + weight(1f)`；结果解析器杜绝缺省伪核验并展示 `recentTrace`；聊天顶栏支持多活跃任务切换；实时步骤区分 `EFFECT_OBSERVED` / `ACCEPTED` / `OUTCOME_UNKNOWN` / `NO_EFFECT`；控制中心「全部销毁」增加二次确认与真实结果回执、自适应应用网格与搜索空态清除 | 代码与单测已完成；真机 `verification_pending` |
| 时序优化与真机复测（批次 5 及设备矩阵） | 已缩短小窗与主屏重复稳定等待；后续基于真机分段时延决定二进制图传与受限连续输入；荣耀/iQOO 真机与平板矩阵待复测 | `verification_pending` |

- 本轮只做对照研究与实施设计。沿本地 Operit2 和 Kiyori 的观察、规划、注入、效果核对、对话与抽屉链路，给出可复核的问题、修复顺序和验收矩阵。
- 以 Kiyori `dfbce8912` 为回滚参照。保留原生插件、双模式和现有权限边界，禁止错屏与不确定动作重放。主要风险是跨会话旧动作、误报成功、共享抽屉回归和现场证据不足。
- 验收包括源文件与协议核对、文档目录与链接检查、串行 Debug 构建及产物核验。产品代码待后续实施，历史记录里的流畅度、点击精度和无空白描述均须按当前版本重新实测，维持 `verification_pending`。

## 范围与目标

本专项记录 **AI 控屏**（双模态：**小窗接管** / **主屏接管**）的架构落地、资产校验与真机 `verification_pending` 矩阵。

- 永久退役工具箱“手机自动化”（`toolbox.auto_glm_tool` / `toolbox.auto_glm_one_click`）及旧 QuickJS 脚本包 `automatic_ui_base`，全面升级为原生内置插件 `NativeScreenControlPlugin`（暴露 `screen_control_run / window / observe / act`，字节级静态防误判系统提示词）。
- 构建单状态所有者 `PhoneAutomationCoordinator`、单调 `controlEpoch` 的 `ControlArbiter`、两阶段 `ScreenLeaseManager`、`VirtualDisplayRegistry`（智能复用含手动打开的同应用小窗、最多 3 屏并发上限、单焦点小窗、3 秒默认自动收起与 5 分钟闲置自动回收）及全量系统应用名解析。
- 升级 Shower 扩展会话服务端（`DisplayOutputPipeline` 常驻零拷贝截屏、`DisplaySemanticEngine` 逐屏语义树与零剪贴板输入、`SessionManager` 独立快速 `revoke` 与按需预览）。
- 按两种交互形态分别设计独立 UI：**小窗接管**（硬件 `ViewOutlineProvider` 四角 22dp 真圆角、零阴影、28dp 极薄一体化顶条 + 顶栏内嵌 AI 控屏微胶囊零遮挡内容、零笨重底栏、原生 `rawX/rawY` + `Choreographer` 120fps 流畅缩放/拖拽、AI 执行期外框 22dp 静态固定边缘柔光零旋转零斜线、页级/代次绑定可逆反馈层与单消费者有序触摸通道、无应用内嵌迷你启动器；顶栏第二行 4 枚图标统一无底精雕细线风格，抽屉基于 `KiyoriDrawerScaffold` 全展开零空白）与 **主屏接管**（暖琥珀体系、2dp 呼吸细框、可拖动紧凑单行急停悬浮胶囊）。
- 完成 2026-12-18 录屏与源码深度审计全量 P0/P1/P2 修复：`InputController` 强制目标屏绑定/结构化逐事件结果/可中断手势撤销/确定性坐标零负值、`SessionManager` 发前校验顺序与同窗页面重验、`DisplayOutputPipeline` 真实 `geometryRevision`、`DisplaySemanticEngine` 增强实时指纹与安全祖先边界、`PhoneAgentProgressTracker` 跨页已核验任务事实账本、`PhoneAgentLoopGuard` 进展感知 A↔B↔A 与发前拦截、`screen_control_act` 显式小窗路由及多窗消歧解析。

## 阶段进度（观察日期：2026-12-18）

| 阶段 | 内容 | 当前状态 |
| --- | --- | --- |
| 入口收口与原生插件升级 | 退役工具箱两项入口与旧 `automatic_ui_base` 脚本包、升级为 `NativeScreenControlPlugin`（4 个原生工具 + 防 `am start` 误判静态系统提示词 + 输入菜单开关）、`TARGET_CONFLICT` 校验 | 代码与单测已完成 |
| 协调器与虚拟屏生命周期治理 | `PhoneAutomationCoordinator`、`ControlArbiter`、`ScreenLeaseManager`、`VirtualDisplayRegistry`（智能复用/上限3屏/3秒自动收起/5分钟闲置回收/启动补关键帧）、`SafeAutomationEvent`、`PhoneActionPolicy`、全量桌面系统应用名解析 | 代码与单测已完成 |
| Shower 扩展引擎与服务端打包 | `DisplayOutputPipeline`、`DisplaySemanticEngine`（含复合卡片点击坐标引导）、`SessionManager`、`ShowerSessionV2Client`（修复虚拟返回键）、`ShowerNativeMirrorView`、`shower-server.jar` 重建 | 服务端编译与资产打包已完成 |
| 双模态 UI 与交互体验 | **小窗接管**（硬件四角真圆角 + 零阴影、28dp 极薄顶条、零底栏、原生 `rawX/rawY` VSYNC 120fps 流畅缩放/拖拽、内缘流光 + 悬浮接管圆球；顶栏第二行 4 图标风格统一 + 专属矢量图标、`KiyoriDrawerScaffold` 满高无空白分段式控屏抽屉）与 **主屏接管**（暖琥珀细框、紧凑单行急停胶囊）、双模式聊天卡片与只读结果卡片 | 代码与单测已完成 |
| 真机矩阵与现场验收 | 荣耀 BRT-AN00（MagicOS 11）首轮实测 3/5 通过并完成 5 项缺陷修复；二轮复测与 iQOO 机型待验收 | `verification_pending` |

## 真机验收矩阵（`verification_pending`）

以下真机场景未在当前最新构建上执行二轮实机复测，严格保持 `verification_pending`：

| 设备 | 系统 / 场景 | 验证项 | 状态 |
| --- | --- | --- | --- |
| 荣耀 BRT-AN00 / WIN RT2 | MagicOS 11 / Android 15+ | 静态固定边缘柔光零斜线与顶栏控屏微胶囊、计算器比例模式跨页核验与不重复重进（初始数值/初始比例各 5 轮核对 663）、零跨页旧波纹、1:1 可逆触摸与有序多指拖拽、接管即时中止滑动/长按、任务完成 3 秒自动收起与分段式控屏抽屉 | `verification_pending` |
| iQOO Z10 Turbo+ | OriginOS / Android 15+ | 虚拟屏高帧应用操作、旋转屏幕 `ACTION_CANCEL` 保护、收起胶囊 0% 编码功耗、后台熄屏 WakeLock 保活 | `verification_pending` |
| iQOO Pad 5 Pro | 大屏平板（`>= 840dp`） | 对话页双栏内嵌副屏与悬浮小窗严格互斥、一键弹出与还原、实验性 `ShowerNativeMirrorView` | `verification_pending` |
