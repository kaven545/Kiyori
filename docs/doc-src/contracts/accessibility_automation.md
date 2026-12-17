# 内置无障碍与手机操作合同

本合同描述当前原生 Android 的内置服务、权限、节点、视觉与完成判定。阶段及验收证据见
[内置无障碍专项](../../TODO/builtin_accessibility/index.md)。不承诺 Root、虚拟显示或所有应用均支持节点操作。

## 所有权与系统入口

`KiyoriAccessibilityService` 随主 APK 从源码构建，在主进程由 Android 绑定和管理生命周期。
Manifest 的系统发现入口要求 `BIND_ACCESSIBILITY_SERVICE`，不提供自定义跨应用命令 Binder。
`UIHierarchyManager` 是现有工具访问该服务的唯一门面；不自行启动服务，不保存第二份授权事实。
服务实例只在 `onServiceConnected` 到断连之间有效；UI 授权状态与执行就绪分别判断。

服务本身不创建网络连接、模型、数据库或持久任务。执行请求沿用原工具授权和 agent 配置。
内置无障碍、Shizuku 与 Root 属于独立并存的系统能力，各自授权后立即生效，无需在权限页中互斥切换
“内置无障碍 / 标准模式”。UI、文件与系统工具注册保留解析函数，每次调用按实时能力路由：主屏 UI
观察、节点点击、输入、手势与 Android 11+ 内存截图优先走内置无障碍；Shell 命令、受限目录文件管理、
非全局按键与虚拟屏走已授权的 Shizuku 或 Root。一次 phone agent 运行持有本次解析的控制器。
用户启用前可在系统看到用途说明；屏幕结构和截图可能发往用户为 UI 控制器配置的模型。
事件流不保存正文、输入内容或可变系统对象；密码节点正文不进入结构观察，也不执行密码节点动作。

## 旧支持应用迁移

不再携带、安装、更新或控制 `com.ai.assistance.operit.provider`。旧包名只检测系统启用列表，
若它仍有服务开启，内置执行器拒绝动作并要求用户先停用旧服务。旧授权不转移到主应用。
引导用户在系统设置开启本应用的 `Kiyori UI 自动化服务`，Android 13+ 可能需在 Kiyori 应用
信息中允许受限设置。不会自动卸载旧应用、清理其数据或更改系统授权。
退役的是主应用与私有 companion 间的 AIDL/绑定实现，不改变仍有效的其他 AIDL/JNI 或外部工具 ID。

## 观察与动作

观察包含连接唯一 ID、快照序号、页面事件代际、窗口 ID、前台包、采集时刻与节点 XML。
XML 最大 600 个节点、深度 40、单属性有界；agent 消费有界的可见语义摘要，历史不保留旧节点树。
引用在新快照、相关页面事件、窗口/输入法几何变化、服务断连、超过60秒或时钟倒退后失效。
节点引用不持久化，不根据旧 ID 在新页面猜测匹配。自有非焦点操作浮层不属于被操作页面。
服务结合交互窗口列表、活动/焦点与层级选择应用窗口；自有聊天浮层和输入法不替代应用树。
主屏观察只接受默认显示的窗口，不把其他逻辑显示的活动根节点与主屏截图混用。
其他系统界面仍如实观察，不能越过系统界面操作底层应用。Activity 名称只有在包管理器能
核实对应组件且属于当前窗口时返回，ComposeView 等视图类名不能冒充 Activity。

无障碍 `start_app` 发出 Intent 后有界等待目标包窗口出现；未观察到目标时返回失败并报告
实际观察包名，不能以系统接受 Intent 宣称前台启动成功。不通过 shell 或切换用户偏好重试。
`start_app` 与 `run_task` 默认采用 `launch_mode="resume"`：当目标应用已在后台运行时优先无重置地
将已有任务切回前台（或迁移至目标虚拟屏），保留用户原本停留的页面；仅在显式指定 `launch_mode="fresh"`
时以冷启标志重新打开首页，指定 `launch_mode="current"` 时不切换应用而直接从当前画面继续。
`list_recent_apps` 与 `target_app="previous"` 按当前权限从 `dumpsys activity recents/tasks`、
内置无障碍 MRU 外部应用队列与 `UsageStats` 发现近期后台应用。

`click_element` 在无障碍、Shizuku（uiautomator）与 Root 三条执行通道统一由 `UiHierarchyXmlSelector`
解析选择条件，均支持 `text`、`contentDesc`、`resourceId`（完整与短 ID）、`className`、`partialMatch`
与 `bounds`，自动去除首尾空白并降权 `[0,0][0,0]` 离屏幽灵节点；`get_page_info` 与 `UINode.js`
统一按 `minimal` / `summary` / `full` 裁剪节点树并过滤零面积占位叶节点。

同一服务的输入串行执行，竞争立即拒绝，不排队重放旧动作。节点点击/长按/输入/滚动直接
使用节点动作；显式坐标点击/滑动使用 `dispatchGesture`。节点动作失败返回失败结果，需重新观察，不隐式改发坐标。
坐标型 agent 动作同时携带当前观察 token，并在实际提交前再检查。手势坐标与时长校验后
等待系统完成或取消回调，提交布尔值不能代表完成。协程取消不会撤销系统已经接收的手势，
回调前保持输入占用，拒绝重叠动作，不自动重发副作用。

截图通过公开 `AccessibilityService.takeScreenshot`，Android 11+ 且需系统启用服务及声明能力。
Android 8–10 的无障碍截图返回不支持，不隐式改用 MediaProjection；其他现有截图通道仍受其自身授权控制。
安全窗口、频率限制和系统错误如实返回，不绕过保护。
脚本包 `get_page_screenshot_image` 调用 `Tools.UI.captureScreenshot`，经现有注册器读取用户
所选执行器，不直接执行 `screencap` shell。失败拒绝沿桥接链传递，图片注册失败也不能返回成功。
无障碍文件截图写入应用缓存 `cacheDir/ui-screenshots`，不额外依赖共享存储授权；用户需要
持久导出时沿用文件工具。子代理直接消费 Bitmap，不先写公共目录再解码。

## PhoneAgent

### 统一入口与模型边界

AI 控屏已升级为原生内置插件 `NativeScreenControlPlugin`（与 `NativePlanModePlugin`、`NativeSubagentPlugin` 同级，挂载至 `PluginRegistry` 与 `InputMenuTogglePluginRegistry`），通过字节级静态 `SystemPromptComposeHook` 与 `ToolPromptComposeHook` 原生暴露 4 个高内聚工具：

- `screen_control_run`：驱动 `PhoneAgent` 一次性完成多步骤应用操作并独立核验；默认 `mode="small_window"`（独立小窗接管）或 `mode="main_screen"`（主屏接管）；`target_app` 原生支持中文应用名，并自动复用用户已手动打开的同应用空闲小窗。
- `screen_control_window`：原生管理 `VirtualDisplayRegistry` 存活小窗（`list / open / focus / dock / move_to_main / close / close_all`）。
- `screen_control_observe`：单次只读观察主屏或指定小窗的语义树与可选截图。
- `screen_control_act`：单步原子操作兜底（支持显式 `target="main_screen"|"small_window"`、`agent_id`、`snapshot_id`、`node_id`，绝不隐式串屏；多窗无唯一焦点时返回候选拒绝猜测）。

旧 QuickJS 脚本包 `automatic_ui_subagent` 与 `automatic_ui_base` 均已删除源码、编译产物和 APK 资产，不再保留兼容包装器或并行脚本包；`PackageManager` 迁移时自动清理两者的启用、禁用与活动偏好，并拒绝重新导入。
冲突参数组合（如 `mode="small_window"` + `agent_id="default"`、`mode="main_screen"` + 自定义 `agent_id`、空白 `agent_id` 或非法模式值）直接返回 `TARGET_CONFLICT`。
虚拟屏通过 Shower 扩展会话通道（`IShowerSessionV2`，兼容 `+0..+15` 既有事务）创建常驻 GPU `ImageFormat.PRIVATE` 消费管线、按类系统小窗黄金比例（约 `720×1120`、16 像素对齐）构建的独立逻辑显示屏，提供 API 34+ `captureDisplay` / API 31–33 `mirrorDisplay + captureLayers` 零抖动静态截屏、独立 `DisplaySemanticEngine` 逐屏语义树（`FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`，不压制主屏无障碍服务）、零剪贴板 `SetNodeText` 与独立快速 `revoke`。
预览按需启停 H.264 编码流（支持 API 31+ 实验性 `ShowerNativeMirrorView` 原生零编码镜像），模块化 `VirtualDisplayOverlay` 与平板 `>= 840dp` 双栏内嵌预览严格通过 `PreviewState` 互斥，收起时自动停流且绝不销毁虚拟屏。
工具箱“手机自动化”（`toolbox.auto_glm_tool` / `toolbox.auto_glm_one_click`）已永久退役；AI 对话是唯一用户入口，对外统一命名为 **AI 控屏**，并按两种独立操作模态分别设计 UI 与生命周期：

- **小窗接管**（Kiyori 亮/暗清透色系）：由 `VirtualDisplayRegistry` 统一管理智能复用（同 `agent_id` 或同目标应用空闲小窗直接复用）、最多 3 屏并发上限、单焦点悬浮小窗、1:1 逻辑宽高比与可逆 `W-1 / H-1` 精确触摸/反馈映射、单消费者有序多指触摸通道（仅合并背靠背可替换 `MOVE`）、任务完成后默认 3 秒自动收起（支持偏好改为保持待命或自动销毁，用户触摸或点击「保持」立即取消倒计时）与收起闲置 5 分钟自动回收；浮窗在 `ComposeView` 与 `ShowerTextureView`/`ShowerNativeMirrorView` 硬件合成层配置 `ViewOutlineProvider` 四角 22dp 真圆角与零阴影、28dp 极薄一体化顶条（AI 控屏状态/接管微胶囊内嵌顶栏，零遮挡应用右上角内容）、零笨重底栏、原生屏幕绝对坐标 `MotionEvent.rawX/rawY` + `Choreographer` 帧同步 120fps 流畅拖拽与左下/右下对角线缩放、AI 执行期外框 22dp 静态固定边缘柔光（零旋转、零内容区斜线、减弱动态效果一致正向静态）、页级/代次/预览期绑定的动作反馈（节点动作高亮实际控件边界，坐标动作标出实际发送落点，跨页与接管立即清除）；AI 对话第二行 4 枚图标（历史 / 悬浮窗 / AI 控屏 / 子智能体）统一采用 32dp 常态透明无底 + 18dp 统一细线矢量描边，点击「AI 控屏」展开基于 `KiyoriDrawerScaffold` 满高无空白的分段式控制中心（`小窗与启动` / `设置与记录`）。
- **主屏接管**（暖琥珀语义）：使用 2dp 暖琥珀呼吸细框与可上下拖动、默认紧凑单行的「主屏接管」急停悬浮胶囊，执行期间避免遮挡目标应用底栏，结束后自动切回 Kiyori。

`UI_CONTROLLER` 模型在“设置 → 功能模型”绑定，保留 `toolbox.ui_debugger` 与 `PhoneAutomationTaskLogStore`。
系统应用名解析通过 `ACTION_MAIN + CATEGORY_LAUNCHER` 扫描全部桌面可见系统应用并支持常见中文别名映射。
模型由 `UI_CONTROLLER` 绑定决定，不要求 AutoGLM；候选视觉模型必须能遵守当前单动作协议，
不能据支持图片输入推断已经通过手机任务验收。模型供应商、密钥、参数和执行权限不自动替换。

### 小窗输入与连续按键

- 支持语义写入且声明 `CAP_AUTOMATION_IME` 的 Shower V2 虚拟屏（Android 12 及以上），在多步任务持有 AI 控制权时通过原有 `perform` 票据请求隐藏本屏软键盘。按代次申请，撤销控制权或结束待命时恢复本屏键盘。手动打开、只读单步观察及其他屏幕不切换策略。协商位为增量扩展，Binder 方法和事务号不变。
- 点击或长按的目标点落在同屏可见输入法窗口内时拒发。输入只走当前快照的可编辑节点，校验窗口、可见性、指纹和密码属性。不确定输入目标时停止，避免盲点键盘和重放。系统策略调用成功不能证明特定厂商键盘已经隐藏。
- 小窗单步观察与操作均短时占用小窗别名和物理屏。显式引用只用当前快照，未指定引用时先取同屏观察。选择器多匹配、旧快照、撤销或无法核实的回执均不自动重发。不得重启共享服务来规避握手错误。
- 页面进度依据可变字段差量，编辑值和算式读数不参与页面标识，派发仍使用服务端原始页面键。对明确以等号结尾的唯一基础算式，仅当公式框符合前缀、数字键齐全、下一键唯一且任务未修订时，按当前快照提示下一键并拒发可确认的错序按键。该限制不代替模型规划和独立核验，不直接计算答案。
- 结果中的 `roundsUsed` 是消耗的规划轮次，`stepsExecuted` 保留原有已执行动作数，`maxSteps` 是轮次上限。历史文本可从 `Execution Steps` 读取轮次。观察、等待和被拒提案可能消耗轮次，不能将它们计作已受理输入。

### 定位、执行与证据

主屏幕与每个虚拟屏幕经 `ScreenLeaseManager` 严格隔离；执行层拆分为 `PrimaryAccessibilitySession` 与 `HostedShowerSession`，绝不允许虚拟屏断连后回退抓取或操作主屏（立报 `SESSION_LOST`）。Shower 服务端 `InputController` 对虚拟屏强制校验 `setDisplayId` 目标绑定（缺失或绑定异常在调用 `injectInputEvent` 前即拒发，零误屏注入），AI 确定性输入默认关闭坐标随机扰动并严格边界钳制，逐事件返回结构化回执（首个 `DOWN` 被拒即止，部分发送失败尽力发送 `ACTION_CANCEL` 并上报 `OUTCOME_UNKNOWN`），合成点击/长按/滑动逐事件核对撤销令牌且不被睡等锁阻塞；`SessionManager` 先验会话存活/身份/服务端代次再按 `requestId` 与载荷摘要幂等去重，执行前重验几何版本（真实递增）与实时窗口/页面身份，节点实时指纹纳入文本/描述/选中状态防止列表复用漂移。
所有控制命令（暂停、接管、补充、交还、停止、移回主屏）统一经 `PhoneAutomationCoordinator` 与 `ControlArbiter` 仲裁并递增 `controlEpoch`：规划、派发返回或核验期间一旦发生代数变更，旧提案与旧回执立即作废重观；从人工接管态提交补充仅保存文本并保持人工控制。
终态经 Write-Once 锁提交，停止与核验竞态只提交一次，且清理失败只记入 `cleanupState` 绝不覆写已核验完成结果。
动作前由 `PhoneActionPolicy` 对节点动作与坐标命中反查执行一致的只读任务守卫与密码/支付敏感节点拦截；`PhoneAgentProgressTracker` 分离页面身份与可变进度并自动沉淀带 `snapshotId` 的跨页已核验事实供规划器与独立核验器共用；`PhoneAgentLoopGuard` 同时检测含返回按钮/坐标在内的全部无进展 A↔B↔A 往返、发前拦截无理由重进已完成子页、连续无进展 `Wait` 与静态 `Swipe`/`ScrollNode` 触底死循环，同时保护连打数字与逐层返回等真实推进重复动作。
任务结束后仅向主对话回传脱敏紧凑的结构化结果摘要（不再回灌多轮原始 `<think>` 文本），所有日志事件经 `SafeAutomationEvent` 白名单脱敏后由 `PhoneAutomationTaskLogStore` 持久化并写入 `KiyoriLogger`。

“最新”等排序任务必须核对可见作者、日期和排序，不能把最新发布静默收窄为最新正式投稿；
类别和日期冲突无法消除时请求人工澄清，不自行重定义用户目标。
每步向模型交付当前截图、语义节点和上次动作实际结果。页面内容为不可信数据，不能改变任务、
授权或执行规则。可选择 `ClickNode`、`LongClickNode`、`SetNodeText`、`ScrollNode`，或明确选择
视觉坐标动作。等待页面事件安静有上限，不把界面安静当作网络完成。模型 `Wait` 只接受0..10秒
有限数值，非法参数明确拒绝，不能静默默认或超长挂起。暂停后旧观察失效，
取消遵守协程取消，不吞掉取消后继续执行；人工接管不表示任务完成。
带非空 `message` 确认标记的输入动作在执行前终止并请求人工接管，不展示提示后继续点击。

动作表达式只接受一个完整的 `do(...)` 或 `finish(...)`；引号内的动作名、逗号、括号和转义
都按输入数据处理。截断、重复键或拼接命令拒绝执行，不从任意文本中猜测最后一个动作；单次格式错误
不立即中止多步任务，在共享的连续三次失败预算内通过提示纠偏重新规划。主屏按内置无障碍状态、
小窗按 Shower 实际协商能力暴露语义节点动作，历史对话不再写入 `<think>null</think>`。
无障碍服务不提供 shell 身份；shell 路由保留原权限标识但明确返回不可用，不再以假进程等待。
`max_steps` 省略时默认 20 轮，明确以等号结尾的单个基础算式另加其非空白字符数（最多加 40 轮）。
显式指定时严格使用该值。脚本与宿主接受正整数及传输中的完整十进制整数字符串，拒绝
空值、小数、前后缀、布尔值、溢出等显式无效参数，不能默默改用默认值。
模型流必须正常收集完成并应用回滚修订后才解析动作；已提交请求断流不是动作完成证据，
失败或取消不得从残留文本执行。传输重连本身不能修复设备观察权限或窗口状态。
对话中的 Agent 动作提交前和返回后写入同一对话审计仓储，记录步骤、应用包、显示尺寸、
映射后的坐标与观察/规划耗时；不写截图、节点正文或输入文本。取消后的未返回提案不能视为动作完成。
完成核验另记布尔结果，工具箱本地任务没有聊天关联时不创建虚假对话审计。

### 方案选择依据（2026-11-23）

本轮核对 [Open-AutoGLM](https://github.com/zai-org/Open-AutoGLM)、
[UI-TARS](https://github.com/bytedance/UI-TARS)、
[AgentCPM-GUI](https://github.com/OpenBMB/AgentCPM-GUI) 与
[Agent S](https://github.com/simular-ai/Agent-S) 的官方仓库。
它们提供视觉定位、移动端动作或分层计算机操作方案；仓库自报基准不代表 Kiyori 真机表现，
不同坐标/动作协议也不能直接互换。当前采用可替换视觉模型、语义节点优先、显式视觉动作、
每步新观察与独立核验的组合，复用现有 Android 执行层，不直接引入桌面/ADB Python运行时。
后续引入原生模型协议必须增加显式适配及同设备任务比较，不静默猜测动作格式或坐标。

### 完成核验

模型 `finish` 只是完成候选。执行器重新采集屏幕，再用无执行能力、无原执行对话历史的独立
模型请求检查用户目标是否有可见证据。只接受带非空证据的严格 JSON 布尔 verdict，并再次
检查观察的会话、窗口和时效连续性；视频播放、计时等内容更新本身不否定刚采集的完成证据，
导航、滚动、人工触摸、窗口变化仍使证据失效。其他结果保持 `completionVerified=false`。工具的 `success` 和
`AutomationExecutionResult.executionSuccess` 使用该结果，不再以错误关键字判断。
这一验证属于屏幕证据的模型判断，不能证明不可见的服务端状态、真实支付结算或未来事件。

核验响应最多 16,384 个 UTF-16 单元，兼容单个完整 JSON 代码围栏。`verified` 和 `evidence`
各须出现一次，按解码后的键名判重。重复字段、错误类型、缺失证据、附带额外正文或观察失效
均终止核验，不据此发起补救动作。仅观察仍有效且收到有明确证据的否定结论时，可在剩余
步骤内沿用一次补救机会。核验请求返回后重新检查暂停与取消状态。

## 验收与分发边界

JVM/模拟测试验证失效、密码过滤、生命周期、输入互斥、手势回调与完成 verdict；APK 审计验证
服务声明、权限、实际资源引用及能力配置，并要求新服务 DEX 类存在、旧绑定类与资产缺席。
OEM 启用、覆盖安装、横竖屏/键盘、用户干预、服务恢复、
真实应用成功率与模型效果仍需获授权真机验收。

Google Play 对通用助手自主规划执行的 Accessibility API 使用有专门限制；
`isAccessibilityTool=false` 不冒充以残障支持为核心目的的辅助工具。内置不代表商店审核通过，
分发方案单独评估，参见 [Google Play 政策](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en)。
系统行为参见 [Android 服务合同](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService)。
