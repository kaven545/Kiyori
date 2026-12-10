---
document_type: contract
status: verification_pending
---

# 内置 MD3 阅读运行时

本文定义工具箱「阅读」与「文档」之间的所有权、平台接线和兼容边界。
固定来源、完整功能矩阵和逐阶段验收见[阅读专项](../../TODO/legado_md3_reading/index.md)。
源码和本地编译证据不代表设备上的 UI、手势、媒体或漫画推理已验收。

## 来源和呈现

`libraries/reader` 保存 Legado MD3 的固定 `main + comic`、`book`、`rhino` 和 Web 源码。
`upstream.json` 保存来源 Git blob、摘要与初次物化文件清单；`kiyori-resource-overlay.json`
保存同名资源映射。阅读运行时、导航、正文排版、漫画增强与原数据owner直接参与编译。
2026-11-11用户明确要求阅读UI采用Kiyori设计，替代此前原版视觉保真要求；
宿主在进程初始化注入`ReaderDesign`纯设计值与无状态`ReaderChrome`呈现插槽，共享颜色、字体角色、
形状、底栏及抽屉，不启动宿主DataStore或数据库。阅读库不反向依赖宿主app。
`KiyoriReaderChrome` 在架构清单中精确登记为阅读集成，仅访问阅读 UI 接口与共享组件；
Application 仅增加该插槽及同包抽屉主题的初始化参数，规范化摘要随审阅同步。
阅读界面使用不透明顶底栏与分组设置，独立应用配色/引擎选项退出生产界面，正文样式继续保留。
嵌入主题仅在表现层关闭大标题折叠，首页、书架、发现、订阅与「我的」均使用固定顶栏；
不回写阅读原有主题偏好。顶栏按宿主字体行高容纳标题/副标题，固定指滚动时位置稳定，
不固定大字体下的总高度。设置和管理列表共用紧凑内容布局，普通行至少 48dp，
说明、当前值和长名称可换行增高；菜单采用连续表面、无额外行间隙，选中/禁用语义保留。
选择弹层的选项卡按内容增高并可滚动，不以缩小字体、裁字或缩小点击区压缩高度。
发现、正文搜索历史和配音列表沿用同一紧凑行；字体及正文样式选项允许长文字撑高，
管理行的开关、编辑、更多、背景重置和菜单配置操作保留各自命中区与回调。
「我的」全部条目通过 `ReaderChrome.SettingsIcon` 复用设置首页同一彩色图标组件；
规则管理行减少文字末尾及操作区外侧留白，不缩小开关、编辑和更多的独立触控区。
发现分类使用紧凑可视表面及居中文字，仍保留至少 48dp 点击区，长标签可显示两行。
书源登录表单最多两列，输入框及书源显式整行独占一行；所有输入、按钮、选择和切换控件有描边。
字段值、失焦提交、点击、长按及选择回调保持原 owner；WebView 遇到证书错误取消加载。
背景预览中的白字由遮罩保证可读，不依赖图片亮度、加载成功或文字阴影。
正文搜索结果的章节标题、进度标签和命中摘要顺序排版，避免标签覆盖长标题。
首页的书源分页复用既有分页同步组件，导入/替换来源后读取最新集合和回调，落位后同步选择。
「我的」按阅读资料、规则、阅读设置、连接与维护重排；原「关于阅读」入口已移除，
Legado/MD3 来源与开源许可统一整合至 Kiyori 设置「开源协议」，阅读运行日志、崩溃日志、
日志导出与堆转储诊断收拢至阅读设置「常规与高级 → 阅读日志与诊断」，Kiyori 日志控制台
同步支持查看与导出应用、扩展、阅读日志与阅读崩溃记录。
首开流程改为Kiyori阅读欢迎说明，保留备份、目录和显示设置；不再展示或要求同意上游产品协议。
旧`privacyPolicyOk`启动标记沿用以兼容已有进度，不作为协议同意记录；原条款资产仍保留在来源中。
许可资产与来源记录不删除。阅读的「关于」显示固定`appComic`源码版本，Debug保留`_debug`后缀。
源码审计从固定提交核对基础版本；宿主包版本和更新仍由 Kiyori 管理。

`:reader`、`:reader:book`、`:reader:rhino` 是同一 APK 的 Android 库；不需要另装 Legado，
也不注册第二个 Launcher。源码编译不读取 `work/` 或本机上游 checkout。
构建、导入工具及其输入边界见[工具索引](../../../tools/README.md)。

宿主和阅读只能共享同一套 AndroidX 二进制。Compose/Material3 必需的原版预发布接口属于
有实测依据的兼容例外，不能默默压回宿主稳定 BOM。其余依赖优先沿用兼容的稳定版；
Jsoup 的旧书源行为以重定位保留，宿主原 Jsoup 不变。不同 Maven group 下的同名类
必须显式对账，不能通过忽略重复类或删除原版功能解决。

## 入口与状态所有权

| 入口 | 承载与所有权 | 返回语义 |
| --- | --- | --- |
| 工具箱「影音阅读 → 阅读」 | `ToolboxCatalog` 的 `kiyori.reading`，`ReaderLauncher.openShelf` 打开原版 `MainActivity` | Android 任务栈返回原工具箱 |
| AI 抽屉的阅读快捷项 | 同一目录与快捷偏好，调用同一 `ReaderLauncher` | 返回原宿主页 |
| 阅读「我的 → 文件管理」 | 主进程非导出 `ReaderHostFilesActivity`，租用宿主同一文件管理会话并打开原阅读 `root` | 关闭窗口回到阅读，不由 singleTask 主入口清除阅读栈 |
| 阅读「AI 对话 / 正文划词问 AI」 | 主进程非导出 `ReaderHostAiChatActivity`，直接复用宿主 `AIChatScreen`、对话历史与模型配置，并可选透传当前书名/章节/选段上下文 | 关闭窗口回到阅读原位置 |
| 阅读「语音设置 / TTS 中转」与朗读合成 | 主进程 `ReaderHostTtsSettingsActivity` 与同 UID 非导出 `KiyoriTtsBridgeProvider`（`${applicationId}.tts.bridge`），复用宿主唯一 `SpeechServiceProfilesPreferences` + `VoiceServiceFactory`；工具箱「文本转语音」提供 Android 系统 `KiyoriTtsRelayService` 与本机 `127.0.0.1` HTTP 中转服务供其他软件调用 | 返回阅读原页；阅读与外部应用共用唯一语音配置 owner |
| 文档 TXT/EPUB「阅读」动作 | `DocumentWorkspace.prepareReaderHandoff` → `DocumentReadActivity` → 原版正文路由 | 不增加 `NEW_TASK`，回到原文档会话 |

阅读 AI 主进程窗口在模型配置分支提供 `KiyoriSettingsTheme`，从当前根主题投影设置颜色，
直接进入与聊天内进入使用同一分支。AI 抽屉与主窗口共用目录投影，保留底部设置入口及
工具箱快捷路由；宿主只交接原导航项，不复制设置、模型或对话状态。

工作台继续持有可编辑文本、Office 引擎、草稿、最近记录和保存动作。
MD3 唯一持有书架、目录、正文排版、书签、章节位置、书源、媒体和阅读设置。
两边的位置坐标不直接转换，也不创建第二份 MD3 进度。
工具箱初始常用仍为文档、音乐；新增阅读不覆盖用户现有归属、常用、颜色和排序。

文档的预览和编辑会话保持原位；点击 TXT/EPUB 阅读动作后才交接。
存在未保存修改或新草稿时，由用户明确选择原文档或当前编辑内容。
阅读不自动保存、丢弃修改或写回原文件。阅读方新建的记录带 `BookType.notShelf`，
是否加入书架由原版动作决定。已有同主键记录直接复用，不能调用会删除目录的普通重新导入。
本地临时文档同时带 `BookType.local`；启动维护仅清理非本地的 `notShelf` 预览记录，
不能删除正在交接的 TXT/EPUB 身份和章节进度。显式 `bookUrl` 查找失败时明确报错，不能读上一本书。
交接失败提示检查内容及读取权限，诊断不记录 URI 或正文。

阅读五项底栏由宿主共享组件绘制，50dp 内容行及系统安全区分开，文字固定在图标下方。
Compose `AppModalBottomSheet` 在嵌入模式使用同一共享拖动抽屉，保留标题、动作和正文 owner；
退出动画完成后才卸载，导航/IME inset 由宿主消费一次。原生 View 兼容抽屉使用宿主
`legacySheetTheme` 和可访问拉柄；书源显式窗口尺寸与 behavior API 继续有效，不改其脚本协议。
正文阅读主菜单为贴边固定顶底栏，显示时使用实色背景，系统安全区保持可读；
底栏动作按实际宽度分配等宽位置，保留至少 48dp 触控区；长标签在自身位置内居中换行，
不覆盖相邻动作，窄窗口按可用宽度减少每行列数并保留分页，不回写用户排列偏好。
正文点击关闭菜单，系统返回先关闭当前弹层或菜单，再退出书籍。
样式、排版、信息、边距、主题、朗读和自动翻页设置走上述共用抽屉；标题固定，内容按可用空间滚动。
主题网格使用标题、标签和搜索行以外的实际剩余空间，不按固定像素扣减。
关闭子路由返回唯一主菜单栈；字体等更深子抽屉关闭后恢复上层，退出回调不覆盖新抽屉状态。
旧浮动、玻璃和透明偏好只退出呈现及对应设置入口，不写回正文样式、菜单动作或既有持久化字段。

## 进程与存储

所有阅读运行时 Activity、服务及阅读 Provider 在 `:reader` 中运行；
权限设置及文件管理的宿主桥接窗口在主进程运行，均非导出，不持有阅读业务状态。
`KiyoriApplication` 在启动主进程 owner 前按精确进程名分流；阅读先配置 WebView，
再安装 `ReaderContext`、Splitties Context，最后初始化原版设置、DI、脚本和通知通道。
媒体服务可以直接冷启动此进程，通知通道不能延后到异步清理任务。

`ReaderContext` 为文件、缓存和外部专属目录增加 `legado-md3` 子目录，为数据库和
SharedPreferences 增加 `legado_md3_` 前缀。配置 Context 和基础服务沿用同一存储边界。
阅读不使用宿主的数据库、DataStore、Office profile 或全局语言偏好。
阅读语言通过阅读 Context 及资源配置应用，不写 Android 包级的 per-app locale。
通知 channel 和整数 ID 使用阅读自己的命名空间。

WebView 使用 `kiyori_reader` 数据目录后缀；API 26–27 必须有支持此启动特性的 WebView。
缺少能力时明确报错，不能打开宿主共享目录。清理只遍历阅读后缀目录，保留进程锁并拒绝跳转目录。
进程分离仍共享 UID，不能据此声称书源脚本已获得操作系统沙箱。

Rhino 同时检查类名和返回对象，宿主类型、反射、原始文件 API 和任意 Context 不成为书源 API。
原 `org.jsoup` 类名经阅读类加载器映射到阅读解析器；合法脚本文件接口仅使用阅读缓存内相对路径。
书源的 `System.getProperty/setProperty/clearProperty` 使用阅读进程独立的易失属性表，
保持共享库、请求头、登录与正文之间的临时状态兼容；仅初始化复制公开 `http.agent`，
不读取或修改宿主 JVM 的其他属性，`getProperties`、环境变量、进程退出和动态库加载继续屏蔽。
常用书源的 `ZipUtil.unGzip` 仅投影内存字节解压，`Build.VERSION.SDK_INT` 仅投影版本数值，
`Thread.sleep` 仅投影可随规则取消的等待；均不返回原始 Java 类或实例。登录及 RSS 的
既有 `JsExtensions` 桥可执行表单更新和阅读动作，Activity/Source 的弱引用及宿主类型不对脚本开放。
规则、解压、WebView 桥及网络端点仍需分别执行恶意输入与兼容夹具，不能只检查拒绝列表。

## Web 前端构建与打包

阅读器 Web 管理的前端源码归 `libraries/reader/modules/web`，运行资源归
`libraries/reader/app/src/main/assets/web/vue`，继续由阅读进程的既有 Web 服务提供。
使用 `toolchains.json` 对应的 Node 与该模块 `packageManager` 固定的 pnpm，
先执行 `pnpm install --frozen-lockfile`，再执行 `pnpm build`；不另建前端服务 owner。

`build` 串联章节位置与资源同步测试、类型检查、生产打包和资源同步。
同步不依赖 CI 环境标记；先确认构建入口、目录与固定目标不含链接，再暂存复制并替换。
失败必须退出非零；安装失败恢复原包，恢复失败时保留备份并报告位置，不允许带旧包继续宣称构建成功。
旧的生成文件随完整资源目录替换移除；同级帮助页和其他 Web 资源保持各自 owner。
路由保留动态导入，HTTP 客户端单独分包，不将所有第三方依赖强行并为单一 vendor。

安全更新须同时核对清单、锁文件及 APK 中的实际资源；依赖审计通过不等于设备端 Web 管理已验收。
原始 `upstream.json` provenance 保留初次物化事实，后续依赖、构建脚本与生成资源差异由 Git 追踪。

## 文档和分享 URI

已持久授权的 SAF 原文件可沿用稳定 `content://` 身份及真实显示名。
其他来源使用 `${applicationId}.reader.documents` 的私有只读 Provider：

- URI 仅含 SHA-256 身份及 TXT/EPUB 扩展名，不含内部路径；原文件和编辑快照身份分离。
- 快照存放在主进程 no-backup 专用目录，用临时文件和原子替换发布。
- 内容不变时修订时间不变，内容变化时单调递增，供上游检查本地书是否需要刷新目录。
- 仅同 UID 可读；拒绝写入、删除、查询参数、路径逃逸和目录跳转。
- 文档窗口销毁、切换与协程取消不会重新触发打开，也不覆盖已经发布的快照。

阅读图片、主题和二维码分享使用 `${applicationId}.legado.fileProvider`，仅授予单个文件的临时读权限。
不开放宿主根目录，不执行原版的 world-readable 文件操作。
外部阅读导入必须经过窄入口清理 Intent；文件带实际读授权，不能借同 UID 打开宿主私有 Provider。
系统「打开方式」同时识别阅读 MIME 和带支持后缀的 `content://` 文件；两类请求共用同一只读校验。
一键导入沿用 `legado://`、`yuedu://`，不接管通用的 `app://` 协议。
通知权限等包级能力委托主进程的集中式权限设置页，不复制权限 owner。

## 平台差异与验收

上游独立 APK 的更新安装、统计账号和 Launcher 图标切换不接管 Kiyori。
更新入口说明由 Kiyori 更新内置阅读；上游许可与来源信息仍可查看。
三星 S Pen 的翻页和切章映射由私有 MD3 主界面声明，复用原版按键处理，需在支持 Air Actions 的设备上验收。
上游 `ReaderProvider` 以 `${applicationId}.readerProvider` 暴露同一数据协议，受
`${applicationId}.permission.READER_DATA` 危险权限保护，调用方须主动申请。
书架 API 与 Web 管理共用本地文件及临时文档检查：未加入书架的文档记录不对外返回，
外部请求不能读写宿主路径或注入文档草稿；已授权的阅读导入仍复用原版模型和控制器。
跨应用授权、冷启动 Provider 及真实客户端互操作仍需现场验收。

ZIP 备份、libarchive 解压与书源文件均使用按路径段和实际链接目标校验的路径解析。
不能用字符串前缀判定目录归属；同名前缀兄弟目录、绝对路径、上级跳转及链接逃逸必须拒绝。

必须分别记录源码保留、JVM/Robolectric、合包及 APK 内容、设备交互和真实网络服务证据。
TXT/EPUB、在线书源、漫画 OCR/ONNX、有声/TTS、WebDAV、备份恢复和外部分享均需对照固定原版；
缺少必要现场证据时保留 `verification_pending`。
