# 全应用页面与模块覆盖矩阵

本矩阵对应 `01_material_design_plan.md` 的实现，不把静态入口数量当作页面验收数量。
完整工作树包含82个宿主原生路由、76个阅读路由、29个Shell设置路由、9个Shell表面、
31个manifest Activity和21份扩展UI源码，共248个入口候选；逐项名称、来源与目标见
[入口清单](entry_inventory.csv)。
2026-11-11清单扩展至阅读模块后，538个源码文件中的865个Compose声明候选包含私有弹层和辅助函数，见[声明清单](page_inventory.csv)。
这两份清单只负责发现遗漏，`review_pending` 不由生成器改成通过。

## 共用规则与页面族

### 2026-11-22 默认对话分组与导航续做

负一屏标题和八个快捷图标、文件顶栏上一级、普通聊天默认分组及空组拖拽序列纳入本轮。
默认组只合并显示旧null记录，专用拍题入口仍显式指定原分类；文件上级导航沿用当前窗格owner。
实施与验收状态统一在专项index首节回填，未完成逐页功能复核或设备现场的模块继续pending。

### 2026-11-22 全应用离线复核

| 页面族 | 本轮复核入口与离线证据 | 现场验收 |
| --- | --- | --- |
| Shell、数据与设置 | 负一屏和工具箱入口、Shell 状态、文件首页导航、历史管理、密码和清理失败重试 | 手势、读屏、长语言、持久化覆盖升级 |
| 文件、文档与阅读 | 文件顶栏窄屏布局、双栏和压缩包、目录回退和回收站。文档阅读栏、抽屉与办公交互走宿主回归 | SAF、网络存储、真实文档、阅读进度和导航 |
| 浏览器与下载 | 浏览器栏、控制台短屏布局、书签和导入待确认状态。已确认写入归同一书签存储，失败后保留可重试内容 | WebView、网页权限、真实下载、IME |
| AI、扩展、工作流和知识库 | 默认历史分组、排序、角色和目录删除。MCP 重试、市场页面反馈、工作流列表读取、记忆库路径和悬浮窗口尺寸策略 | 模型流式回复、执行和拖拽、实际服务、文件 Provider、OEM 悬浮窗 |
| 音乐、播放器、番剧和哔哩哔哩 | 音乐返回和播放策略、播放器多尺寸布局、番剧路由、哔哩哔哩和媒体卡片投影 | 播放与下载、帐号、字幕和画中画 |
| 相机、扫码、首启和权限 | 拍题呈现、扫码状态和取消、可达入口和共享对话框 | 相机与扫码、系统权限、启动与帐号回调 |
| 工具箱 | 核对原生和插件入口、共用布局、执行与结果，按工具记录在[工具箱专项](../toolbox_refinement/index.md) | 真正编解码、模型、语音、系统权限、插件和账号服务 |

源码复核覆盖上述入口与状态链。入口清单仍记录逐页动态状态，所有设备和真实业务服务验收维持
`verification_pending`。反馈迁移覆盖本轮修复的页面，浏览器诊断与脚本抽屉等剩余窗口继续单独审查。

### 保留的颜色与反馈边界

最终 Android 主源码中的 521 处 `Color(0x…)` 按下表核对用途。精确表达式与行号见
[颜色清单](../icon_color_refinement/color_inventory.csv)。目录名称和统计以本批源码为准。

| 范围 | 文件与命中数 | 保留依据 |
| --- | --- | --- |
| 主题与语义令牌 | `KiyoriColorSchemes`、`KiyoriIconColors`、`KiyoriSemanticColors`、`KiyoriUiTokens`，314 处 | 颜色和深浅角色的来源 |
| 软件首页 | `KiyoriSoftwareHome`，7 处 | 搜索框品牌渐变及选中状态浅深配对 |
| 桌面 Glance 与插件组件 | `VoiceAssistantGlanceWidget`、`ToolPkgDesktopWidgetDslRenderer`、`ToolPkgDesktopGlanceWidget`，20 处 | Launcher 中单独绘制的配色和插件 DSL 默认色 |
| 相机与图像编辑 | `PhotoWorkbenchScreen`、`PhotoImageEditors`、`PhotoCameraChrome`，24 处 | 预览上的取景、裁剪和参考相机界面的覆层 |
| 悬浮窗、OCR、诊断覆盖层 | `FloatingScreenOcrScreen`、`GlassyChip`、`BottomControlBar`、`SiriBall`、`BallParticles`、`WaveVisualizer`、`UIOperationOverlay`、`RainbowBorderOverlay`、`FpsCounter`，36 处 | 跨应用透明覆盖、动作识别指示和 FPS 分级 |
| 播放器 | `PlayerScreen`、`PlayerOverlayTheme`、`PlayerGestureLayer`、`PlayerFloatingProgress`、`PlayerDiagnosticsPanel`、`PlayerControls`，31 处 | 视频上的 HUD、手势反馈和诊断，保持覆层对比与媒体控制语义 |
| 代码与编辑器 | `EnhancedCodeBlock`、`CanvasMonospaceCodeBlockBody`、`EditorTheme`，58 处 | 语法高亮、编辑器主题和代码内容层 |
| 选择器与图谱 | `ColorPickerDialog`、`GraphVisualizer`、`GraphModels`，27 处 | 用户实际可选的颜色与图谱节点、关系编码 |
| 文件管理与浏览器 | `KiyoriFileManagerMinimizedIndicator`、`WebSessionDownloadDrawer`，2 处 | 已有最小化状态标识和下载浅色强调，深色使用语义绿 |
| 网页工具内容 | `StandardWebVisitTool`，2 处 | 网页工具结果里的遮罩警告文案及其底色成对使用 |

手写形状保留在非对称聊天气泡、扫描/预览几何、媒体叠层、代码表面和独立编辑器等有专用契约处。
终端、图谱、正文、歌词与字幕沿用自身排版尺度。剩余普通界面形状、字号和 Toast 已计入静态对照，
其中下载、主题、对话附件和独立编辑弹层仍有历史反馈调用，不能将统计解释为全部页面反馈已迁完。
跨系统窗口、后台任务和页面窗口的临时反馈需分别核对生命周期与可见容器，实际表现保留
`verification_pending`。

### 2026-11-22 设置与扩展续做边界

历史管理已补齐残留角色群分配入口、失败保留和逐工作区删除结果；删除时重新核对绑定和根目录，
只移除成功项。MCP 配置的页面反馈与导入弹窗错误各归当前可见宿主，描述生成失败保留草稿并可重试。
这些是定向操作链的修复，不代表全部设置或扩展/市场逐页验收完成；真实服务与设备视觉仍待验证。

### 2026-11-11 媒体与抽屉增量盘点

宿主主源码排除函数定义后有 45 处 `KiyoriModalBottomDrawer` 调用、5 处直接
`KiyoriDraggableBottomDrawer` 调用，兼容源码有 2 处模态宿主调用，均经过共享底层；
未发现绕过共享组件的直接 Material 底部抽屉调用。
这些是源码调用候选数，包含共享包装，不等于文件、页面或验收数量。
阅读 Compose 弹层集中在 `AppModalBottomSheet`，嵌入模式经 `ReaderChrome` 接入同一宿主组件；
保留标题/首尾动作、内容 owner 和退场生命周期，不再自行消费导航/IME inset。
原生入口集中在 `BaseBottomSheetDialogFragment`、`BasePrefDialogFragment` 和 `BottomWebViewDialog`，
其图标、主题导入、图片验证、兼容更新及书源 WebView 窗口使用同包表面主题与可访问拉柄。
原生 behavior 和书源显式窗口 API 保留，不能把默认外观统一写成脚本动态窗口已全部转为 Compose。

本轮媒体集合、详情与封面卡片使用灰画布/白卡片层级，哔哩下载为独立全屏目的地并保活来源页。
阅读及主导航共用 50dp 内容行、图标下固定标签、整格点击与 Material 按压/焦点/悬停反馈。
文件过滤为独立图片/文档阈值和事务抽屉，三种隐藏显示共享原偏好与目录/分类 owner。
当前源码覆盖不替代手势、TalkBack、IME、OEM、真实任务及逐页动态状态验收，继续 `verification_pending`。
本增量 437 项宿主、32 项阅读定向回归及标准 Debug、同包双审计通过；
具体 APK 摘要与审计边界见[本增量证据](index.md#本增量构建与实包证据2026-11-11)。

| 页面族 | 入口与唯一状态 owner | 本轮共用改造与定向处理 | 所需现场证据 |
| --- | --- | --- | --- |
| 首页、负一屏、主导航、AI 抽屉 | `KiyoriSoftwareHomePage`、`KiyoriMinusOnePage`、`KiyoriShellState` | 根 Expressive Theme、语义表面、用户字体、统一栏；负一屏普通文字接入角色 | 导航恢复、桌面/折叠姿态、手势返回 |
| 全部设置 | 29 个 `KiyoriSettingsRoute`、`KiyoriSettingsNavigationState` | 域主题投影根颜色；灰底白色分组、蓝色标题/选中值；Shell不再覆盖强调色，设置行/选择/说明继承字号；首页默认54dp且允许增高 | 每项持久化、长语言、键盘、覆盖升级 |
| AI 会话 | `AIChatScreen`、原 ChatViewModel | 消息与设置文字角色、输入菜单排版、48dp助手设置行；定位器收藏独立48dp且长序号可增宽，历史提示关闭独立可达 | 流式回复、附件、工具审批、会话切换 |
| 悬浮聊天与权限窗口 | 原 FloatingWindowManager、ToolPermissionSystem | 同一 Typography 默认与快照；权限详情滚动，三种决策各自可达 | OEM overlay、授权往返、焦点与读屏 |
| 工作流与记忆 | WorkflowList/Detail、MemoryScreen 原 owner | 根主题和通用栏；工作流状态成对语义色、去掉缩小开关 | 画布拖动、任务取消、记忆导入与恢复 |
| 扩展、MCP、市场、发布 | PackageManager、MCP、UnifiedMarket 与原发布 owner | 根主题、统一空态；插件名称与多状态换行；环境配置与普通文字接入角色 | 安装/停用、真实连接、登录与发布；本轮不执行外部发布 |
| 工具目录 | `ToolboxCatalog`、`ToolboxPreferences` | 胶囊/紧凑列表可切换且持久保存；列表默认56dp、名称/用途/独立更多；字体感知列数，保留分组/顺序/颜色/长按 | 所有工具实际打开、两布局现场切换、分组编辑、快捷入口往返 |
| 图片生成、拼接、缩小、放大 | 原各 Image Route、冻结任务 owner | 三个图片工具补齐 Toolbox 归属；局部字体不重置；生成底栏复用共用组件；提示词菜单和负面折叠独立48dp，折叠不清空内容 | 原模型、精度、画布下的生成/取消/保存；不得以改参数替代 |
| 音视频、网页打包 | FFmpegToolbox、HtmlPackager 原 owner | 表单最大840dp、16dp边距和统一字段/分组；保留执行/导出生命周期 | 文件 Provider、转码、取消、导出、IME |
| 设备诊断与调试 | UIDebugger、RuntimePerformance、ProcessLimit | 共用 ToolboxForm 或限宽 LazyColumn；诊断字号和任务状态保持原 owner | 授权、真实采样、暂停/重试、后台生命周期 |
| 终端、Shell、SQL、工具测试 | 原工具 Route 与原执行 owner | 根主题、共享表单与48dp字段；专业等宽正文和独立选择行为保留 | 会话恢复、命令取消、数据库读写与错误 |
| TTS、STT、AutoGLM、默认助手、权限管理 | 原工具 Route、语音/自动化 owner | 根主题、设置控件和统一工具模式；不复制任务或新增自动降级 | 录音/合成、系统授权、真实自动化与中断 |
| DSL 工具与插件配置 | `ToolPkgComposeDslToolScreen`、原 routeInstanceId/DSL action owner | 已有宿主使用 KiyoriToolboxTheme；生成 MaterialTheme 节点继承根颜色/字体，字段经统一组件 | 21份源码及下载插件的动态状态、脚本错误、取消与返回 |
| 浏览器、窗口、历史、书签、下载、站点设置 | 原 WebSession workspace/下载/凭据 owner | 48dp顶栏和媒体动作、统一空态；诊断/下载/历史/设置文字角色、搜索历史独立删除区 | WebView、真实下载、站点权限、网络日志、键盘、读屏 |
| 文件与文档 | 原 FileManager、DocumentWorkbench owner | 根主题、统一栏与字段；文档窗口空态；文件独立缩放和编辑正文保留 | 多窗、SAF Provider、办公/阅读格式、未保存返回 |
| 音乐与视频 | 原 PlayerSession/MusicWorkspace | 播放器继承根 Typography，触控48dp；音乐普通文字角色、摘要栏可随字体增高 | 播放、队列、后台/通知、音源、字幕、旋转/画中画 |
| 番剧、哔哩哔哩 | 原 Anime/BiliHub owner | 根主题、共用栏与底栏；B站详情/选集文字角色 | 登录、列表详情、选集、下载和播放器来源恢复 |
| 首启、许可、账号、帮助、关于、系统入口 | 原 onboarding/Legal/Account/Activity owner | 根主题、语义配色与共享栏；许可审批沿用唯一 owner | 首启授权、文档阅读、外部系统 Activity、OAuth 返回 |

## 全部工具的检查分组

工具目录仍从原生注册表和插件注册表建立，不复制一份产品清单。上述分组覆盖现行入口及保留兼容路由：

- 内容：文档、音乐、番剧、哔哩哔哩、音视频处理。
- 图片：本地生成、拼接、缩小、放大。
- 文字与语音：文本转语音、语音转文字。
- AI：记忆库、模型服务商、AutoGLM 配置/执行，以及对话上下文、QQ机器人、世界书、OpenAI搜索等插件。
- 开发：终端及其安装/配置、命令执行器、界面调试、日志控制台、性能诊断、数据库工具、工具测试、网页打包。
- 设备：默认助手、应用权限、幻象进程限制，以及 SSH、Windows、远程 Kiyori 等插件。
- 动态扩展：`extensions/**/*.ui.ts` 清单区分 bundled 与 optional；外部下载内容需要运行时验收，不能声称静态穷举。

默认助手、命令执行器和旧终端配置等兼容路由不因此重新显示在目录；实际可见性继续由现行注册表决定。
独立 WebChat 客户端从 `apps/web-chat/src/main.tsx` 进入，`chatTheme.ts` 消费原 `WebThemeSnapshot`
中的颜色、字体和字号；网页内容与编辑器不由 Android 根主题强行改写。本轮不重建另一套 Web 主题或修改其协议。

起点工作区另有未提交的 Legado 阅读入口与 Activity。2026-11-11用户明确授权将此前改动
纳入完整工作树交付，取代先前排除阅读器的隔离候选方案。
2026-11-11本轮用户明确要求阅读界面改用Kiyori设计，替代此前保留原版UI的要求；
阅读共享宿主纯设计值，书源和独立存储仍由原专项验收；宿主权限设置继承根主题与用户字体，
阅读启动器归入integration，不由feature直接互调。

阅读页面族包括首页/模块配置、书架/分组/书籍详情、发现/书源搜索与校验、订阅/文章、
我的/设置/备份/隐私保护、正文/目录/书签/朗读/漫画/翻译、书源/规则编辑、
网络登录/WebView、文件选择/导入导出及全部弹层。新增阅读路由与Activity清单只表示可定位入口，
不代表所有组合状态已验收。共享配色、字体、Shapes、顶底栏、设置行/分组和按钮命中区为本轮基础改造；
「我的」「关于阅读」「阅读设置」「界面与交互」做信息架构重排。逐页业务与现场证据仍逐项登记。
首开欢迎改用Kiyori说明，移除上游协议同意入口；目录、主题与规则面板的搜索统一到
`CompactSearchField`，48dp最低高度随文字增长，目录工具独立换行，规则/目录小动作复用
共享按钮，不再保留32dp局部可点击副本。

## 排版与功能边界

### 2026-11-11 系统栏与主题传播审阅

以下是源码控制链审阅，区分具体修复和既有有效实现；不表示清单中每个状态已完成设备验收。

| 页面族 | 系统栏 / 表面所有者 | 本轮结论 |
| --- | --- | --- |
| 主壳、AI 对话、首页、全局搜索 | `KiyoriTheme` → `KiyoriApplicationSystemBars`；页面内容绘制透明状态栏下方的表面 | 保留唯一 Window 副作用 owner；内容白画布与分组灰画布按用途投影，保活页不写全局系统栏 |
| 工具箱首页与搜索 | `ToolboxPage` → `KiyoriStatusBarSurface` | 修复外层先消费顶部 safeDrawing 导致露出灰画布；白色安全区与标题栏连续，下方保持分组画布 |
| 文件首页、管理、搜索、快捷目录 | `KiyoriFileHomePage`、`KiyoriFileHomeManager`、原 `FileManagerScreen` | 首页与失效快捷入口补齐白色顶部安全区；失效入口提供同风格返回顶栏；管理页原顶栏自行拥有顶部 inset，搜索与文件工作台保持各自所有者，避免重复留白 |
| 设置及设置子页 | `KiyoriCollapsingSettingsPage`、共享紧凑顶栏 | 已在安全区前绘制白色顶栏材质；折叠标题、返回与搜索继续共用栏的原 inset 契约 |
| 浏览器与窗口总览 | `WebSessionBrowserTopBar`、总览根 Surface | 中性根背景连续覆盖状态栏；网页原内容不改写；图片全屏保留暗色媒体表面与浅色图标 |
| 网页阅读模式 | `BrowserReaderScreen` 独立 Dialog | 移除固定白底及固定深色图标；背景、分隔、文字、动作和系统图标跟随宿主深浅主题，保留正文行距/字号；字号面板可换行 |
| 文档与办公 | `DocumentWorkbenchHost`、`DocumentReaderWindowAppearance` | 原模态窗口拥有不透明背景和图标明暗；正文纸张覆盖由同一模态 owner 提交并恢复，不写主壳 Window |
| 阅读主屏、全部 Compose 子页、菜单与弹层 | `ReaderDesign` → `AppTheme`、`AppScaffold`、共享顶底栏 | 强制使用宿主 Material 设计投影；取消旧玻璃底栏与界面壁纸投影；菜单/弹层继承 Typography/Shapes，不再重置；正文样式继续归正文 owner |
| 阅读原生 View 子页 | `ReaderDesign.legacyTheme` → `BaseActivity` / `BaseComposeActivity` | 接入宿主浅深色 Material View 主题，屏蔽旧界面取色/壁纸；自动合同核对 View 资源与 Compose 颜色，原始上游资源不改写 |
| 图片、视频、播放器与专业正文 | 原媒体/内容窗口 | 保留内容有意义的暗色背景、HUD、代码与正文主题；禁止以统一白底破坏媒体/编辑可读性，系统图标由实际窗口所属表面决定 |

已添加状态栏高度0/24/40dp、浅深色像素回归；它验证共享安全区材质，不代替所有 OEM
切口、手势、旋转、分屏和 IME 现场。阅读页面族的真实内容、导航返回及动态服务状态继续按
上文清单验收，静态入口清单仍保持 `review_pending`。

普通界面文字按 Title/Body/Label 角色表达层级，逐步清理局部字号覆盖。
本轮移除66处已有角色上的绝对字号覆盖，将341处普通设置/浏览器/音乐/B站文字接入角色。
这些是源码迁移计数，不代表407个独立页面。
工作流画布、代码、终端、文件专用缩放、小说/网页阅读正文、歌词和媒体 HUD
保留内容排版；首启示意图的图内文字也不能机械放大后宣称适配。

底栏导航保持50dp整格点击；音乐摘要属于两行内容栏，默认50dp，大字体允许增高。
权限三种决策的含义、用户配置、API、数据库、任务执行、路由 ID 和远端副作用均不改变。

## 验收记录方式

离线组件测量覆盖所测尺寸、主题、字体和回调，不能替代列表中每个页面的运行现场。
`review_pending`、`verification_pending` 必须逐项保留；下一轮现场应按入口清单记录
实际页面、状态、尺寸、字体、截图、缺陷与复测结果，不能只记录“整页看过”。
本轮构建、测试、候选树、APK 与 Git 证据统一回填 [设计方案](01_material_design_plan.md)。
