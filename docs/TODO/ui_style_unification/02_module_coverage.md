# 全应用页面与模块覆盖矩阵

本矩阵对应 `01_material_design_plan.md` 的实现，不把静态入口数量当作页面验收数量。
完整工作树包含 82 个原生路由、29 个 Shell 设置路由、9 个 Shell 表面、15 个 manifest
Activity 和 21 份扩展 UI 源码；逐项名称、来源与目标见 [入口清单](entry_inventory.csv)。
313 个源码文件中的 488 个 Compose 声明候选包含私有弹层和辅助函数，见 [声明清单](page_inventory.csv)。
这两份清单只负责发现遗漏，`review_pending` 不由生成器改成通过。

## 共用规则与页面族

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
其原版 UI、书源和独立存储仍由原专项验收；宿主权限设置继承根主题与用户字体，
阅读启动器归入integration，不由feature直接互调。

## 排版与功能边界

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
