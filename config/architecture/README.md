# 架构边界控制面

2026-12-17 Android 设置与聊天边界修复。设置控件归 `ui/components/settings`，模型能力与子智能体
展示归 `ui/chat`，跨页面备份统计归 `data/backup`，第三方账号路由归 `app/ai/shell`。
同领域调用按文件、完整符号和次数登记，文件管理的智能筛选显式导入实际使用的模型。
Room 34 与恢复检查沿用已合入的迁移，`api_settings` 由 `ApiPreferences` 唯一持有，
语音后处理使用 `SttPostProcessPreferences`。壳层、主题、日志与路径快照跟随现行调用点。
详见[架构专项](../../docs/TODO/kiyori_architecture_refactor/index.md)。

2026-12-11 全仓维护：补记既有媒体工作台、题库、应用工坊与阅读宿主接线的精确依赖，
清除已不存在的继承边，并为两个阅读宿主窗口登记单文件 owner。登记仍以源码路径、完整符号和
次数为单位；没有增加包级通配许可。现有 Manifest 组件、持久化调用、主题与路径消费者同步
当前实现，历史迁移阶段名称继续作为检查入口，不将快照当作行为测试。
九个现行日志调用点改用唯一 `KiyoriLogger`；异常进入 Logcat 前复用日志脱敏器和有界格式化器。
Application 终止时注销自己的生命周期回调并清空事实，支持同 JVM 的后续 Application 注册。
检查器同步身份集合、批量日志队列与外部 Intent 基类的实际合同；Android `PendingIntent.getService`
只在导入身份匹配时排除 Service Locator 误报，错误导入与未限定调用仍被正反夹具拒绝。
本轮证据及设备边界见[全仓维护专项](../../docs/TODO/dependabot_security_remediation/index.md)。

2026-11-22 Android 维护：拍照入口经无状态 `integration/camera` 接线，历史分组的稳定值归
`data/model`；camera 不再由 Shell 或聊天页直接启动。逐文件审阅相机、浮窗、编辑器、ViewModel
现有依赖并登记精确允许项，四个日志消费者使用现行 `KiyoriLogger`。分离三个 Activity 源文件后，
保留 Manifest 类名与原会话数据。主题、语义、日志、路径和 Manifest 快照同步实际消费者，
不增加包级豁免；路径摘要覆盖统一 chatId 校验与目录创建错误传播。

2026-11-20 桌面首页与归档能力：主应用通过既有路由请求分发五个首页，精确登记快捷发布器的
资源、稳定 MainActivity 和桌面路由 extra 依赖。文件管理内的归档列表、操作选项与路径选择仍由
原 ViewModel/标准后端持有，新增同领域调用逐项登记，不开放新的包级豁免。
审阅根 Composable 的首页分发与 MainActivity 发布调用后同步对应两个源码摘要；
密码只经进程内 ticket 传递，密文独立位于 noBackupFilesDir，没有改变既有备份文件或数据 schema。

2026-11-14 全仓维护：音乐呈现的二十个源码文件及三个测试归入 `feature/toolbox/music`，
同步同包身份、Shell 消费者与精确路径/import 快照，保持原音乐状态和播放 owner。
Application 在读取包名/进程名前先排除 isolated UID；图片生成库声明真实 API31 下限，
宿主仅对该库显式 override，沿用组件版本资源和启动守卫保持 API26 安装边界。
相关 Manifest、Application 和纯路径变更后的 Shell 摘要经审阅同步，不放宽包级规则。

2026-11-14 阅读文件入口登记为非导出主进程窗口，精确允许文件管理、设置和显式宿主导航接线，
不持有阅读运行时或新文件后端；Manifest 与主题消费者同步登记，正反向架构夹具保持覆盖。
同时复核 `94b110aa3` 到本轮基线的既有设置会话清理差异：当前 `KiyoriApp.kt` 与基线逐字节一致，
补记此前漏更新的根 Composable 摘要，本轮不改其实现。

2026-11-13 图片生成工作流长按菜单作为独立纯呈现文件登记，只允许依赖共享 UI 组件；
排序、改名和删除通过回调交还原 ViewModel / WorkflowStore，不开放宿主业务或文件访问。

2026-11-12 图片生成 UI 融合：接线 owner 精确开放运行时呈现接口、共享设计/抽屉和系统栏，
继续禁止宿主 app、data、runtime 和 feature 依赖。审阅隔离进程的纯 Chrome 安装后更新
Application 摘要；AI 抽屉的 Back 契约移至其与图片生成共用的侧抽屉，正反测试同时覆盖委托。
语义消费者新增图片生成 Chrome；并核对补齐本轮起点已存在的 BrowserConsoleSheet 语义导入与
BrowserBookmarkFiles 日志导入，只更新消费者登记，不改浏览器实现或放宽数据权限。

2026-11-12 图片生成替换：旧 Anima/LocalImage 工作台 UI 退出，撤销两组空 owner、两条底栏继承边
及已删除 UI 的主题、日志和路径消费者；图片生成启动器仅允许引用原版 MainActivity。
兼容路由只调用该启动器，不持有原版状态。审阅 Application 的 `:nightmare` 上下文及提前返回后
更新规范化摘要；原版库与资源/native 来源由[内置专项](../../docs/TODO/nightmare_mobile_integration/index.md)
的来源锁和独立 APK 审计覆盖，不扩大旧数据的跨层权限。消费者审计后退出孤立的旧 Coordinator/LAN/worker/LocalDream，
同步收缩日志/路径/manifest 快照；旧传输/数据与共享 JNI 接口保留。

2026-11-11 媒体/阅读增量：哔哩独立下载页由 `integration/ai/BiliFeatureHost` 注入既有下载面板，
功能模块只接收 UI 插槽，不新增 feature → Shell 依赖；撤销哔哩到全局抽屉及旧 Screen 到哔哩宿主的
四条失效继承边。阅读的无状态 `KiyoriReaderChrome` 精确登记，只依赖阅读 UI 接口与共享组件；
审阅 Application 新增的 chrome/原生抽屉主题参数后同步规范化摘要。
独立番剧仅新增 `kiyoriSurfaceColors` 的精确语义表面依赖，不扩大数据/运行时允许范围。

2026-11-11 阅读集成交付：审阅私有 `ReaderDocumentProvider`、宿主权限设置 Activity、
Application 的 `:reader` 提前初始化和语言隔离后更新精确组件与摘要。
阅读启动器归入 `integration/reading`，工具箱和文档只委托显式 Intent，
不允许 feature 互相调用；权限设置沿用唯一应用主题和集中式权限页。
登记两个精确源码 owner、设置主题消费者与第8项根主题消费者，并同步正反夹具。
阅读资源、模型和上游源码由阅读集成审计负责；现场仍见[阅读专项](../../docs/TODO/legado_md3_reading/index.md)。

2026-10-09 个人数据抽屉：文档/音乐/浏览器聚合从 AI UI 移至产品 Shell 的独立装配文件，
为 Host 与纯投影分别登记精确文件、依赖和无持久化职责，撤销旧 Host 的三条继承依赖。
原 `DocumentWorkspace`、`MusicWorkspace`、`PlayerSession` 和浏览器 store 仍为唯一 owner。
Manifest 仅移除 launcher 静态快捷项，Shell 增加可恢复的收藏显示模式和原领域打开回调；
核对这些差异后更新对应 hash/import 快照及脱敏日志消费者，不扩大包级访问权限。

2026-10-09 第二轮目录整理：脚本指南随实现迁入 `com/kiyori/runtime/tools/javascript`，
同步精确生命周期消费者路径；Java 模板的三个包声明与三个 Gradle 身份改为 Kiyori，
`com.operit.` 字符串快照 19 → 13。稳定组件、JNI/AIDL、数据及真实扩展身份未改变；
完整检查与交付证据见[第二轮整理](../../docs/TODO/kiyori_architecture_refactor/25_repository_naming_and_cleanup.md)。

2026-10-09 设置搜索与扫码：搜索目录只生成 capability 层的类型化设置导航意图，
实际 AI 页面解析与返回仍由原 `KiyoriApp` 路由 owner 负责；扫码作为独立 feature 登记，
只允许读取已有浏览器搜索引擎偏好和调用唯一 `KiyoriLogger`，浏览器打开仍交给 Shell。
审阅原根组合、Shell 接线与搜索主题消费后同步精确源码/import/主题及日志消费者记录，
没有新增第二浏览器、设置存储或日志 owner。验证与现场边界见
[产品壳专项](../../docs/TODO/kiyori_product_shell/index.md#2026-10-09-设置全屏搜索与扫码)。

2026-10-08 目录与内部包迁移：Android/WebChat 归入 `apps/`，库归入 `libraries/`，
扩展归入 `extensions/`；main 与 compatibility 同时纳入源码归属、依赖及消费者扫描。
在核对 1861 个生产源码主体与 503 个资源、Manifest、WebChat 输入之后，更新精确路径、
import 与源码摘要。新增显式 import 只替代原同包隐式引用，UI 与业务语句保持一致。

`inherited-runtime-symbols.txt` 与 `inherited-runtime-sources.txt` 记录迁移来源，
`inherited-dependency-edges.json` 固定现有越层边及精确数量，不授权新增依赖。
`forbid_inherited_runtime` 保留产品层原有的运行时隔离；原有效例外继续显式登记，
已修正的包/路径错配例外移除。整体重构暂停，仅收口当前批次，证据见架构专项。

2026-10-08 固定底栏统一：审阅 `KiyoriPrimaryNavigation` 对共享底栏行/槽位组件的两项导入，
同步主导航精确项目import快照，移除其四项失效的浏览器尺寸导入。
导航状态仍由原 Shell 持有，设计几何保持软件/浏览器原50dp基准；未放宽包级依赖范围。
验证与现场边界见 [UI专项](../../docs/TODO/ui_style_unification/index.md#2026-10-08-全软件固定底栏规范统一)。

2026-10-01 Android 并存身份：审阅 application ID、两个对外 action 和 OAuth scheme 后
同步当前 m03 Manifest 精确快照；原权限、组件与进程隔离不变。备份白名单新增 Android/Clone
安装身份，公共目录使用 Kiyori-Android，私有 Kiyori 布局保持兼容；同步这两处源码摘要，
没有放宽架构检查。验证与设备边界见 [并存专项](../../docs/TODO/android_coexistence/index.md)。

2026-10-01 视频系统小窗：审阅非导出 `PlayerFloatingService` 的 mediaPlayback 声明、
`PlayerActivity` 权限流程和共享会话交接后更新精确组件与源码快照。
窗口服务只持有窗口、通知和几何；`PlayerFloatingWindow` 在 UI 层消费 `KiyoriBrowserTheme`，
同步精确消费者及正反夹具，不允许 core 层依赖设计主题，不放宽包级导入边界。

2026-09-30 哔哩视频下载入口：审阅 `KiyoriAppShell` 三行 provider 接线，
`LocalOpenDownloadDrawer` 只调用原 `openDownloadDrawer()`，继续挂载唯一
`KiyoriDownloadDrawerHost`；没有新增下载状态、运行时或包依赖。同步 Shell 归一化哈希，
删除工具页独立下载列表；原 Shell 返回/抽屉可见性测试与架构检查验证边界。

2026-09-29 哔哩哔哩账号：新增 `KiyoriBilibiliAccountSection` 对 `KiyoriSettingsTheme` 与
`LocalKiyoriSettingsColors` 的精确消费者登记及正向夹具。账号由独立领域仓库持有，
UI 复用现有设置主题，浏览器普通 Profile 与插件授权来源保持原所有权，不放宽包级边界。

2026-09-29 音乐下载歌曲行：`MusicDownloads` 复用共享音乐抽屉及现有语义图标色，
新增该文件的 `KiyoriSemanticTone` 精确消费者与正向夹具；生产消费者 82 → 83、import 141 → 142，不扩大包级允许范围。
下载任务仍由 `BrowserDownloadManager` 持有，本地资料投影不建立第二份曲库。

2026-09-29 桌面歌词设置崩溃修复：`MusicDesktopLyricSettings` 共享入口显式提供设置主题，
新增该文件的 `KiyoriSettingsTheme` 精确消费者及正向夹具，修复从播放器抽屉进入时的主题缺失。
不扩大包级允许范围，不改变设置与播放器状态所有权。

2026-09-29 音乐歌曲页与抽屉：新增 `MusicDrawers`、`MusicPlayerPage` 与 `MusicPlaybackUi` 对现有语义色的精确消费登记，
生产消费者 79 → 82、import 136 → 141；共享颜色 owner、七色定义及非 UI 越层规则保持不变。
对应正反夹具同步；音乐继续复用 `PlayerSession`、`MusicWorkspace` 和原下载 owner。


2026-09-29 本地音乐与文件打开：逐项审阅 VIEW/SEND 分离、唯一 Main 待处理请求、
Shell 文件呈现、音乐入口与旧 PlayerActivity 转交后更新精确源码快照。
Manifest 将文件类型选择集中到 Main，保留旧 Activity 组件供显式调用，其他应用选择排除自身。
播放器 surface、DocumentWorkspace、MusicWorkspace、文件偏好和下载 owner 不变；
保留所有边界检查及正反夹具，不扩大导入允许范围。设备验收见[音乐专项](../../docs/TODO/music_player_migration/index.md)。

2026-09-28 音源导入修复：审阅 Application 的隔离 UID 早退，覆盖早于 onCreate 的
attachBaseContext，避免音源服务读取主应用 DataStore。更新唯一 Application 哈希，
不放宽包/导入边界；API 26/28 的隔离 UID 测试与现场验证边界见[音乐专项](../../docs/TODO/music_player_migration/index.md)。

2026-09-28 音乐检索：核对 `3867b7fa1` 已提交的统一搜索主题接线，补登记其遗漏的六个精确
`KiyoriBrowserTheme` 消费者（共享搜索框、聊天历史、包管理标题、浏览器诊断/下载、文件搜索）。
同步正反夹具，不扩大包级规则；本轮音乐仅扩展共享搜索框的可选槽位宽度，默认尺寸不变。

2026-09-28 自动文件设置：日志开关与轮转仍由 `KiyoriLogger` 单队列持有，路径计算由
`KiyoriPaths` 提供无创建投影；备份设置与启动调度复用原 DataStore 和备份互斥锁。
审阅 Application 接线、Shell 备份入口、日志与路径精确差异后同步快照及正反夹具；
仅新增存储设置页的路径消费者，不放宽包级边界。日志偏好只允许一个 `kiyori_diagnostics`
存储入口，检查缺省关闭、串行保存和公共写入开关；继续禁止 AI、页面及通用用户偏好依赖。
设备验收见[日志专项](../../docs/TODO/kiyori_shizuku_privileged_execution_and_log_migration/index.md)。

2026-09-28 音乐 UI 第二轮：音乐页新增品牌标题的 `KiyoriBrowserTheme` 消费，音乐设置新增
`KiyoriSettingsTheme` 消费；同步两个精确消费者及正向夹具，未放宽包级边界。
文件与音乐的模态抽屉提取为无业务状态的共享组件，播放器、资料和下载所有权保持不变。

2026-09-28 音乐列表第三轮：列表筛选/排序、多选批量操作与队列重排继续消费既有
`MusicWorkspace`/`PlayerSession` owner；新增 `MusicListPolicy` 仅为纯投影和位置策略，不引入第二份持久化或队列状态。

本目录保存 Kiyori 架构重构的机器可读契约。它与运行时源码分离，不持有应用状态。迁移计划见 [架构专项](../../docs/TODO/kiyori_architecture_refactor/index.md)，高频所有权见 [CONTEXT](../../CONTEXT.md)。

2026-09-28 音乐工作台：审阅非导出 isolated `MusicSourceService` 与 `:music_script`、
Application 该进程的初始化隔离、Shell 音乐会话恢复、共享文件索引和设置接线后更新对应精确快照。
仅新增音乐悬浮球的 `KiyoriBrowserTheme` 消费者并同步正反夹具；没有放宽包级规则。
音乐仍使用 PlayerSession、原文件索引与下载 owner；设备边界见[音乐专项](../../docs/TODO/music_player_migration/index.md)。

2026-10-08 主身份恢复：审阅 Manifest 一个 OAuth scheme、两个对外 action 与 applicationId 的精确变化，
更新当前 m03 快照；审阅 KiyoriPaths 仅公共根由 Kiyori-Android 恢复 Kiyori 后更新摘要。
私有兼容目录独立保持 Kiyori，路径字面量精确计数为两处；未放宽包、导入或持久化检查。
历史备份白名单保持 Android/Clone，设备并存另行验收，见[迁移专项](../../docs/TODO/main_identity_migration/index.md)。

## 文件职责

2026-09-20 图标功能身份色集中到设计层纯色表，共享 UI 组件按图形名称解析。
原七色状态表、主题宿主、底栏选中填充和天气色保持不变。审阅后移除 ChatHeader、
DocumentLibraryScreen 和工具按钮中五项不再消费的语义色 import，共享组件新增两项，
生产消费者 72→71、精确 import 128→125；同步正反夹具，无包根或所有者边界放宽。

2026-09-19 快捷文件页复用分类会话：Shell 仅扩展 `fileHomePage` 的保存恢复范围，
并让 `quick-files:` 的返回目标为快捷管理页。审阅两处状态分支后，状态哈希由 `4D760D0F` 更新为 `632130B3`；
不新增导航状态所有者、Manifest 组件或权限，行为由快捷页来源与恢复测试验证。

2026-09-19 搜索菜单与文件夹配色：搜索“更多”直接复用分类页 `FileContextMenu` 与工具箱，
Shell 仅向文件首页转交原 AI 入口及返回文件管理来源的浏览器入口；审阅四行接线后，装配哈希
由 `7B05DD49` 更新为 `D063B8B8`。文件夹颜色由设计层按已有 Material 主题解析，公共绘制组件保留禁用透明度，
不新增主题状态或修改稳定 ID 色板顺序；详细行为与验证记录见[文件管理器专项](../../docs/TODO/mt_file_manager_replica/index.md)。

2026-09-19 全屏文件搜索：第三行复用文档工作台的语义工具按钮，选择后的更多操作复用文件管理器动作行。
审阅后为 `KiyoriFileSearchPage` 登记一项 `KiyoriSemanticTone` 消费，生产消费者为 72、精确 import 为 128；
同步正反夹具，不增加主题或颜色所有者，不放宽任意 import。行为及现场验收边界见文件管理器专项。

2026-09-19 文件首页重做：审阅 Shell 的首页子页、底栏和独立设置来源后，同步 Shell 状态哈希
（`7D5B9FAA` → `4D760D0F`）与装配哈希（`5F888D02` → `7B05DD49`）。PrimaryNavigation 只接收
Shell 保留的 `FileManagerViewModel`，不构造第二会话；文档模态工作台可见时撤销搜索页的前台 Back 与索引订阅。登记这一精确 import。
新首页复用 `KiyoriSettingsTheme` 与 `LocalKiyoriSettingsColors`，首页和管理页增加两个
`KiyoriSemanticTone` 消费者，原文件存储模型的语义色消费者保留；清单、数量和正反夹具同步。
没有新增主题、文件后端或偏好存储所有者；导航、搜索与验证边界见[文件管理器专项](../../docs/TODO/mt_file_manager_replica/index.md)。

2026-09-19 插件用途分类：`AppRouteCatalog` 仅将包管理器的可选 `category` 原值投影到
既有 `NavigationEntrySpec`，不新增路由、包管理器实例、import 或生命周期所有者。
审阅这一接线后更新 `m04c-route-catalog-sha256.txt`（`1DB48A8A` → `052A3513`）；
完整边界检查和 M-04C 正反夹具继续校验唯一所有权与源码漂移。

2026-09-19 工具箱布局统一：`ToolboxPage` 复用设置首页 Header、分组 Card 及灰色箭头，
新增 `KiyoriSettingsTheme`、`LocalKiyoriSettingsColors` 两项精确消费者登记。
它们替换目录原有 AccentTheme 包裹，不引入新色板、显示偏好或运行时 owner。

2026-09-19 文档索引搜索：审阅 Shell 的最小接线后，工作台可见期间保留原文件管理 ViewModel，
将同一个 `categoryCatalog` 传给单一 Host。未创建第二索引、文件操作后端或浏览器运行时；
未改变文件管理当前目录与分类状态。工具箱入口显式请求工作台首页；办公 route 返回仍恢复当前正文。
相应 Shell 归一化哈希由 `E8CC1A84` 更新为 `5F888D02`，
完整边界检查与文档会话回归分别验证结构和行为。

2026-09-18 文档工作台：审阅 Shell 单一模态 Host、文件管理正文状态移交和原主题复用后，
更新 Shell 归一化哈希、增加 `DocumentWorkbenchHost` 的精确桥接 import，并将该文件登记为
`KiyoriSettingsTheme` 的实际消费者。没有扩大包根或任意 import 允许范围。正文、草稿和
AI 修订归唯一 `DocumentWorkspace`，办公执行仍归 ToolPkg；见[文档契约](../../docs/doc-src/architecture/document_workbench.md)。
根 Composable 同时增加来源保持的办公 route 往返：使用原 Router 的新 route instance，返回
原 Shell 状态并恢复文档工作台；独立于仅在抽屉打开时有效的选择回调。相应根哈希与精确 import
同步，普通 AI 抽屉、设置和浏览器返回逻辑不变。

同日 Markdown 链接接线经审阅后，Shell 归一化哈希由 `868593A9` 更新为 `62356CEE`：用户检查
并确认地址、Workspace 完成草稿保留后，调用现有 `onOpenBookmarkInTab` 并切到原浏览器页面。
不增加 Shell 状态、import 或运行时所有者；文档继续由原 Workspace 保留。

2026-09-18 性能轮次经源码审查，将 Application 的后台职责偏好读取改为应用协程挂起读取，
同步更新 `m03-application-normalized-sha256.txt`；原启用条件、服务所有者与失败日志保留。
线程边界及验收见[运行性能专项](../../docs/TODO/runtime_performance_refinement/index.md)。

2026-11-11 阅读界面统一：Application 仅在原 `:reader` 进程分支向
`LegadoReaderRuntime.initialize` 传入 Kiyori 的纯颜色、字体、形状与同包 View 主题资源标识，审阅后同步
`m03-application-normalized-sha256.txt`。不初始化宿主数据库、偏好、网络或插件 owner；
进程隔离、初始化顺序和原有早退条件保留。

2026-11-14 全仓维护：修复 `attachBaseContext` 在判断隔离 UID 之前查询宿主包信息的问题。
隔离脚本进程首先按 UID 早退，普通应用 UID 才查询进程并选择阅读或图片生成上下文；
保留主进程与各引擎的唯一初始化所有者。API26／28 隔离启动回归验证后同步 Application
归一化快照，未扩大 import、包根或运行时权限。

| 文件 | 保护的契约 |
| --- | --- |
| `package-ownership.toml` | 将 `apps/android/src/main/java` 下每个 Kotlin/Java 文件归属到唯一所有者，记录同步区域与包依赖方向 |
| `manifest-components.txt` | 主 source set 中组件、action、category、authority、scheme、host、MIME、process、权限及出现次数；M-01 明确列出 application 类的新旧映射 |
| `debug-manifest-components.txt` | Debug 专属导出 QA receiver、action 与 `android.permission.DUMP` 保护，禁止迁入 main/release |
| `manifest-structure-hashes.txt`、`debug-manifest-structure-hashes.txt` | 主迁移阶段及 Debug 的完整 Manifest 语义树，保护层级与全部元素/属性值，忽略 XML 排版、属性顺序和同级顺序 |
| `stable-identifiers.txt` | 产品、生态、序列化与外部身份字面量及其精确次数 |
| `persistence-names.txt` | DataStore、SharedPreferences、数据库、备份等带引号的持久化名称及其精确次数 |
| `persistence-api-calls.txt` | DataStore、SharedPreferences、Room、WorkManager unique-work 调用的源码路径、API、关键参数和精确次数 |
| `native-ipc-identifiers.txt` | native/JNI/AIDL 包、导出 JNI 符号及 `System.loadLibrary` 标识和次数 |
| `critical-file-hashes.txt` | AIDL、Room schema/entity、ObjectBox UID/路径、持久化 Worker/调度入口、备份恢复实现的完整内容哈希，计算前统一 CRLF 为 LF |

## 提取与所有权

本目录约束 Android 运行时，`buildSrc` 是单独的 Gradle 构建工具工程，不纳入 app 包所有权
或稳定运行时标识计数。其任务实现通过行为测试、正式准备中的 native 生成合同和最终 APK
验证；app 中的类型 import、任务注册与 Variant 接线继续被构建器检查。

- 计划中的 capability、feature、integration 领域必须声明精确包根；未声明的新领域视为无人管理并使检查失败。
- 第三方源码根与 Kiyori、Operit 产品包隔离，不通过相互导入绕过分层。
- 持久化调用提取忽略排版与注释，拒绝可能绕过提取器的别名或直接导入。新增持久化创建 API 前，必须先添加提取器与快照。
- 统计只来自 Git 跟踪文件，以及 `apps/android/`、`extensions/`、`tools/` 下未忽略的新源码。被忽略的依赖、生成物、缓存和构建目录不参与，保证新鲜克隆与开发工作区使用同一契约。

快照不能代替迁移设计。只有对应契约变化属于已确认里程碑、正式文档已同步，且差异说明旧值、新值与原因时，才更新快照。

2026-09-19 对话历史菜单复用现有语义色，审阅 `ChatHistorySelector` 新增的
`KiyoriSemanticTone` / `resolveColors` 两项 import；精确消费者 68→69、import 123→125。
不修改色板、所有权或跨层允许规则，菜单行为见 [AI 交互契约](../../docs/doc-src/contracts/ai_interaction.md)。

2026-09-16 图片分类：审阅首页图片导航、Shell 保存恢复、原文件会话复用，以及显式位置/桌面入口与关闭会话清理。
Shell 状态哈希 `35495429 → 56EB67C6`，Shell 归一化哈希 `7AF3709D → 36CD588E`。
新增分类路由标记不创建第二文件会话，文件操作继续由 `FileManagerViewModel` 持有；图片索引为可取消的派生快照。
导航与同名跨目录批次由定向行为测试覆盖，完整架构检查仍需通过；不扩张 import 或持久化 API 允许清单。

2026-09-10 文件管理器 M3j 审阅更新了 Shell/root 哈希、三个 Shell 桥接 import，以及原子文件 JNI 的
`Java_com_ai_assistance_operit_` 计数 8→9、`System.loadLibrary(` 计数 9→10；新增符号为
`NativeNoReplaceCommit_renameNoReplace` 和 `kiyori_fileops`。主题消费者按实际文件页与悬浮球新增，
语义色 import 104→109，保持精确消费者约束。共用抽屉几何位于 design 层，AI 页面没有反向依赖 Shell。

同次审查核对 `213be2b` 后补齐四个既有快照遗漏：Application 初始化哈希、MainActivity 源码哈希、
ToolExecutionManager 的 KiyoriPaths 引用、StandardFileSystemTools 的 `libraries/terminal_settings` 读取。
前两个文件和 ToolExecutionManager 与该 HEAD 完全一致，偏好读取也已存在于 HEAD；本次没有改变这些行为，
只同步机器记录。相关代码与测试验收见[文件管理器专项](../../docs/TODO/mt_file_manager_replica/index.md)。

2026-09-10 文件管理器 M3k 将文件工作表面移出通用 child 滑入层，修复设置返回时的整页位移；
审阅对应 Shell 差异后，归一化哈希从 `C3059EF1` 更新为 `EC0F667D`。
`FileManagerChrome.kt` 成为浏览器主题的第五个精确消费者，仅上下栏及抽屉标题复用中性主题，
列表继续使用设置主题；不改变主题所有者或放宽跨层限制。
AI 抽屉精确 import 表同时新增共用标题组件和三个原值不变的几何常量，标题绘制与文件抽屉保持同源。

## M3l 二级工具箱接线（2026-09-11）

浏览器工具箱通过根 CompositionLocal 接入原文件管理会话和浏览器来源的密码设置；
文件工具箱通过 Shell 最小化文件管理后打开原浏览器。审阅导航差异后，根哈希更新为
`89125AFA`、Shell 归一化哈希更新为 `89F27AD9`。共享二级工具箱成为浏览器主题第六个
精确消费者；文件悬浮球使用既有语义紫色，语义消费者由 61 增至 62、import 由 109 增至 111。
主题所有者、会话所有者和越层规则保持原约束，正反例继续验证消费者漂移。

## 2026-09-17 target SDK 36 与 manifest 死配置清理

`app` 的 `targetSdk` 由 `34` 提升到 `36`，并删除 `<application>` 上的
`android:requestLegacyExternalStorage="true"`。该属性只对 `targetSdk ≤ 29` 生效，
在 `targetSdk 34` 时已经是不产生任何运行时效果的死配置，删除不改变存储行为。

m03 阶段的 Manifest 语义哈希相应更新：

| 项 | 旧值 | 新值 |
| --- | --- | --- |
| `manifest-structure-hashes.txt` m03 | `CCFB6CBC…FD13CB50` | `3E69B8AF…FFCCE4D2` |

`manifest-components.txt` 与 `debug-manifest-structure-hashes.txt` 不变：本轮没有增删组件、
action、authority、scheme、process 或权限，只删除了一个 application 级属性。

行为变更的逐项核对、受影响的前台服务与未验收边界见
[target SDK 36 迁移](../../docs/TODO/android_toolchain_16kb_native/03_target_sdk_36_migration.md)。

## 2026-09-16 文件互通与路径设置审查

审阅本地 Linux 适配复用 PRootMountMapping、严格文件引擎与原内容入口，没有创建第二文件系统。
持久化精确清单增加桥接读取 `libraries/terminal_settings` 和导出路径 owner 的 `kiyori_export_storage`。
新增存储聚合页消费原设置主题；Shell 只新增原子栈内导航，按已审阅源码更新归一化哈希。
导出消费者改用专用导出 owner，工作区准备改用原标准文件工具；更新精确路径消费者清单。

另核对本轮基线 `19c060d`：ObjectBox schema 与 KiyoriToolbarAction 均和 HEAD 完全相同，
已有 schema 哈希及该组件的两条语义色 import 快照遗漏。本轮不修改这两个生产文件，
只同步精确记录；语义色消费数 65 → 66、import 117 → 119。禁止越层和漂移检查保持。

## 2026-09-17 文件分类契约与展示复用

六类文件路由使用 `com.kiyori.capability.files.FileManagerCategory` 纯契约，
Shell 状态不依赖 Operit 文件管理实现；分类识别、扫描、操作与会话仍归原文件管理器。
审阅类别保存、旧图片布尔值恢复和返回/权限恢复行为后，更新 Shell 状态与归一化 Shell 哈希，
Shell 状态及主导航仅新增该契约的精确 import，不放宽跨层允许规则。
分类顶栏复用既有语义色，新增一处消费者及两条 import：生产消费者 `66 → 67`，import `119 → 121`。
检查器正反例同步覆盖上述精确变化；文件管理器专项记录完整验证与设备边界。

## 验证

2026-09-14 抽屉与扩展紧凑布局：环境变量分类行提取为共用 `PackageCategoryFilterRow`，
脚本分类复用同一语义色和 resolver；生产消费者 `64 → 65`、精确 import `115 → 117`。
已审查为展示组件复用，语义颜色、主题、registry 与浏览器会话所有者不变，精确快照和正反例同步。

2026-09-13 浏览器补丁整合：审阅本地 HTML 导航链路后，Manifest 精确新增
`application/xhtml+xml`，M-03 语义树 `82026D3A → CCFB6CBC`；Shell 仅增加原浏览器 URL
队列接线，归一化哈希 `B924EA30 → 280CA894`；Intent decoder 增加本地 HTML VIEW 分流，
哈希 `D0FE25C7 → 149051B5`。MainActivity 移除原始 URL 日志，源码哈希
`677F3ADE → 373057ED`。下载抽屉删除按钮消费既有语义红色，生产消费者 `63 → 64`、
精确 import `114 → 115`，同步正反例夹具；不新增主题、浏览器或文件会话所有者。
行为与设备边界见[浏览器补丁整合](../../docs/TODO/kiyori_browser_product_completion/index.md#2026-09-13-浏览器与文件首页补丁整合)。

2026-09-13 文件管理根目录导航与存储首页：审阅 `fileManagerCanNavigateUp()` 移除内部存储边界、
`FileManagerViewModel.navigateUp()` 同步放开，以及首页携带目标位置打开既有会话后，Shell 状态哈希
`0A0ABB39 → 35495429`，Shell 归一化哈希 `400A5F39 → 558CC9EC`；`fileManagerBackAction` 的
物理返回键边界退出语义未变，会话与导航所有者保持单一。

同次审阅修复 `faf97a8` 遗留漂移：`KiyoriFileManagerSettingsPage` 改用 `KiyoriSettingsTheme` 后
不再消费 `KiyoriSemanticTone` 与 `resolveColors`。M-05A1 的 `KiyoriSettingsTheme` 精确消费者增加该页；
M-05A2 消费者 import 由 116 降至 114、生产消费者由 64 降至 63，语义色所有者、色调顺序与越层规则不变。

2026-09-12 设置与抽屉管理：审阅一次性文件快捷请求接线及关闭会话清理后，root 哈希
`89125AFA → 04DE0837`，Shell 状态 `C64A0D5D → 0A0ABB39`，Shell 归一化哈希
`777A2DDA → 400A5F39`。解析、目录准备及错误提示在文件管理器适配层，Shell 仍复用原会话。
语义色消费者增加设置页与入口管理两处（62 → 64），import 增加 5 条（111 → 116），
只消费现有 tone 与 resolver；对应正反例同步覆盖，主题所有者不变。
`FileManagerShortcuts` 成为 `KiyoriPaths` 的一个精确消费者，用于准备已有默认工作区；
未扩张旧日志或旧路径入口的允许范围，不更改存储根目录及实际文件。

2026-09-12 文件悬浮恢复：逐项审阅 Shell 的会话可见性推导、写入中关闭保护和设置返回后不复活已关闭会话。
状态哈希由 `7150A1AC` 更新为 `C64A0D5D`，Shell 归一化哈希由 `BB3E8918` 更新为 `777A2DDA`；
没有增加会话或导航所有者，精确 import 与其他边界保持原约束。导航行为由定向 JVM 测试覆盖。

2026-09-12 文件管理设置：审阅新增专属设置页及来源返回后，Shell 归一化哈希由 `89F27AD9`
更新为 `BB3E8918`，状态哈希由 `C64B7219` 更新为 `7150A1AC`，Shell 精确 import 增加
`KiyoriFileManagerSettingsPage`。持久化 API 清单仅新增 `FileManagerPreferences` 的
`kiyori_file_manager` 调用，保存显示偏好，不保存权限、路径或第二份会话。导航往返与双栏同步由行为测试验证。

2026-09-11 材质统一：文件操作菜单局部接入 `KiyoriBrowserTheme`，作为第七个精确消费者，
使其与浏览器一级菜单、两套二级工具箱共用中性表面材质。列表仍沿用设置主题；新表面 token
只派生当前 Material ColorScheme，不增加主题状态或放宽跨层依赖。消费者正反例同步覆盖该入口。

本地与 CI 使用同一只读入口：

```powershell
.\.venv\Scripts\python.exe -B ci\script\check_architecture_boundaries.py `
  --repository . `
  --ownership config\architecture\package-ownership.toml `
  --require-main
```

检查器拒绝无人管理的源码、包与路径不一致、禁止或越层的 import/项目全限定引用、Manifest 漂移、稳定契约计数或关键文件哈希漂移、被跟踪的私密/构建产物、libraries/terminal 变化，以及超出 M-01 精确候选清单的变更。依赖提取会屏蔽注释与字符串，不把 package 声明视为依赖边。

## 临时例外

2026-09-18 原生办公桥新增 `DocumentOfficeNativeBridge` 的一个 JNI 前缀宏和显式
`System.loadLibrary("kiyori_office_bridge")`，对应稳定字面计数由 9/10 调整为 10/11；已有标识未改名。
桥只提供原语，未新增 UI 状态或替代 Workspace/OfficeEngine；13 个导出符号由本地 version script 精确限制。
其中 `setPartNative` 在既有 JNI 前缀下增加 Calc/Impress 的真实切换，不改变前缀字面计数。
`partNamesNative` 返回原生名称的标准 UTF-8 字节，供既有 Workspace 的只读画布导航。
完整架构检查须在实际源码和候选树上通过，计数更新不表示原生 LOK 或设备验收完成。

首启检查以当前 `OnboardingProgressHeader` 的步骤来源、snapshot 可处理项和处理中选择锁定为
契约；营销标题文字不属于架构不变量。更新这类检查时必须同时保留绕过真实 owner 的负例，
不能仅修改文本或哈希取得通过。

例外只在 `package-ownership.toml` 中按精确文件记录，必须包含规则、字面文件路径、原因、责任所有者及以 `M-` 开头的 `expires_after` 里程碑。通配符、重复记录和未使用记录均使检查失败；例外用于记录待偿还的架构问题，不是永久允许清单。

## 文档界面与主题统一（2026-09-18）

本轮审阅后，Shell 将文档设置的完整背景和安全区交给页面自身，归一化哈希更新为
`721E082F`。设置页复用 `KiyoriSettingsTheme` 和统一折叠设置容器；`DocumentTopBar`
登记为 `KiyoriBrowserTheme` 的精确消费者，沿用文件管理的字号和顶栏主题。
文件列表的格式图标复用语义色，新增 `DocumentLibraryScreen` 的两项精确引用，
M-05A2 生产消费者为 69、import 为 124。相应测试夹具同步，未扩大包级允许边界。

## 小程序与文档设置入口（2026-09-18）

审阅第三底栏文档卡片、共用文档偏好页、小程序来源返回和广告入口重排后，
Shell 状态哈希由 `E020A458` 更新为 `F1C3574E`，Shell 归一化哈希由 `62356CEE`
更新为 `45859168`。新增精确桥接为 `DocumentSettingsScreen`、`DocumentWorkspace`、
`KiyoriMiniAppSettingsPage` 与主导航的 `KiyoriMiniAppsPage`。
新小程序页登记为 `LocalKiyoriSettingsColors` 和 `KiyoriSemanticTone` 的消费者，
语义色 import 精确计数增加一项；未改变主题所有者、文档存储格式或扩大包级豁免。
设置偏好初始化不显示文档窗口，工作台仍由原 Host 挂载一次；验收见
[文档工作台专项](../../docs/TODO/document_workbench/index.md)。

## 统一工具箱（2026-09-18）

本次将旧小程序入口与 AI 工具箱合为 Shell 的唯一页面。审阅范围包括根入口重定向、
原 Router 的工具返回点、Shell 的 AI 来源保存，以及后台 AI 的 Back 隔离和前景判断。
旧页面删除，`ToolboxPage` 与 `KiyoriToolboxSettingsPage` 分别承担目录和设置，
文档仍委托原 Workspace，动态 ToolPkg 工具继续从原注册目录投影。

根、Shell 状态和归一化 Shell 哈希随已审阅行为同步；三个 Shell import 快照只记录
上述精确桥接。`ToolboxPage` 登记为 `KiyoriBrowserTheme` 消费者，旧页面的设置颜色
直接引用删除。语义色消费者为 68、import 为 123，测试夹具同步，不增加包级豁免。
新增 `kiyori_toolbox` DataStore 只保存可重建的展示偏好（常用顺序、分类折叠），
不迁移或改写原设置；已登记唯一持久化调用。

## 工具箱分组管理与配色（2026-09-19）

工具箱胶囊改用设计系统已有的十二组设置首页淡彩，以页面会话随机种子分配；
不新增颜色所有者。移除 `ToolboxPage` 对七色语义映射的两条 import，
M-05A2 精确消费者从 69 回到 68，import 从 125 回到 123，同步夹具；不扩大允许边界。
分组管理复用既有抽屉和 reorderable 库，分类顺序新增在唯一 `kiyori_toolbox`
DataStore 中，保留常用和折叠键；Shell、工具执行 owner 与包级边界不变。

## 文字对比度与图标身份统一（2026-09-20）

M-05A1 色表加深浅色 primary 为 `#256DB0` 并配白色 onPrimary；首次引导增加一个精确的
`resolveKiyoriColorScheme` 消费者，遵循宿主主题。M-05A2 七色语义前景按文字对比度调整，
枚举顺序、稳定 ID、所有者与状态边界不变；相应两个源码哈希及颜色字面量断言同步更新。

XML 参数高亮、Logcat 等级/标签、浏览器诊断新增四个生产消费者、六条受保护 import，
生产消费者 `71 → 75`、import `125 → 131`；两项日志色对引用加入精确清单，未扩大包级豁免。
跨平台路径比较先统一排序再比较，仍检查全部路径及重复数量，避免 Windows Path 与字符串排序差异。
正反夹具覆盖合法迁移和所有权/依赖漂移。验证证据见[图标与色彩专项](../../docs/TODO/icon_color_refinement/index.md)。

## 共享音乐与 AI 抽屉展示（2026-09-28）

AI 抽屉的品牌/网络头部、三入口卡片与导航行提取为共享 UI，音乐使用相同组件，文件抽屉使用
同一头部。`KiyoriApp` 只把已持有的网络快照加入 CompositionLocal，不新增网络监听或状态所有者；
根哈希及 AI 直接 import 快照按此精确差异更新。音乐移除局部 BrowserTheme 标题包装，
直接继承宿主 Typography；相应 M-05A1 消费者清单与夹具同步。

共享展示组件、音乐抽屉和绿色音乐悬浮球新增三个语义色消费者，AI 原文件移除颜色解析 import；
生产消费者 `76 → 79`、import `133 → 137`。解析器所有权保留在设计层，未新增包级豁免，
正反测试继续检查颜色、依赖和消费者漂移。证据见[音乐专项](../../docs/TODO/music_player_migration/index.md)。

同日抽屉底栏改为共享收起/关闭/设置三图标。根 Composable 新增 AI 关闭回调，保存原一级栈后
回到 AI 根和软件首页；Shell 新增音乐关闭接线，沿用原 Session 停止并关闭可见/会话标记。
根与归一化 Shell 哈希只随上述行为更新，AI import 清单新增唯一 `KiyoriDrawerFooter`。
图标颜色复用设计层 `KiyoriIconRole`，不增加主题、导航或播放状态所有者。

## Rust 运行时 JNI 接入（2026-10-18）

新增独立 `kiyori_runtime_jni` 装载点，精确 native 清单同步为 12 个 `System.loadLibrary`。
搜索与运行时复用 `BuildRustJniTask` 后，库文件名由受校验的 `libraryName` 统一生成；
原先两处搜索库文件名字面量断言改为两种库各自唯一的任务配置断言。
实际 APK 审计继续检查搜索库文件/导出，并新增运行时库与七个 JNI 导出检查；
这项调整不扩大包级依赖或原生标识豁免。

## 记忆插件与候选树收口（2026-10-18）

记忆调度从 Application 的直接字段构造迁至原生插件的首帧后组合入口；仅更新已审阅的
Application 归一化哈希并移除旧 scheduler import。路由目录新增原生插件声明的工具箱投影，
对应路由目录哈希与精确 import 同步；插件运行时只返回中性 DTO，不依赖 app Screen。
记忆 JNI 复用运行时库，装载点由 12 变 13；实际 APK 要求两个 memory JNI 导出。

既有未提交工作包含 Room 24→25 用量覆盖字段及 25→26 工具调用协调元数据迁移，保持原行、
主键与结果；稳定版本文字和 AppDatabase 哈希按实际迁移与定向回归更新。Room 实体映射的
工具协调适配归 data，Bangumi 账号的壳/领域装配归 integration，番剧设置入口由宿主注入。
不扩大 forbidden import 豁免，不修改 ObjectBox 模型、实体 UID、权限或子模块 gitlink。

## AI 抽屉快捷访问（2026-10-19）

根导航目录包含工具箱入口，使快捷工具复用同一 AI 一级子栈和失效缓存清理；Shell 将文档、
音乐入口委派既有 owner。根与 Shell 的精确哈希仅随此接线更新；抽屉精确 import 清单
新增唯一 `AiDrawerToolShortcuts` 投影。显示状态继续归 ToolboxPreferences，没有增加依赖豁免。
共享导航行/图标徽标显式接收同一主题颜色值，语义颜色引用清单只新增这两个已审阅的 UI 消费者。

## Anima 交付审查（2026-10-23）

Anima 分词桥新增一个既有 `kiyori_runtime_jni` 装载点，生成桥显式装载同一 `MNNWrapper`；
`System.loadLibrary(` 的精确计数由 13 变 15，运行时库由 2 变 3。两项保持既有 JNI 名称。
模型传输服务复用原生 KiyoriLogger，已在消费者文件内列出；补齐检查器中的精确路径与总数 26，
定向夹具同步同一路径，不新增通用跨层豁免。
