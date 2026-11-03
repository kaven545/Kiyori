# 2026-11-03 全项目架构与质量审阅

本轮从 `main@c0ec15bb53d3e384ea853b84e324f532b6e11ab0` 的干净工作区开始。
用户授权全项目梳理、修复、目录优化、垃圾清理、安装包体积分析及本轮提交推送。
本文记录本轮发现和验收证据；长期架构定义仍以[仓库架构](../../doc-src/architecture/repository_architecture.md)为准。
任务跨至 2026-11-04，日记和过程日志保留 2026-11-03 创建路径；下文以各项实际观察时间为准。

## 工程与状态所有权

| 工程/模块 | 职责与边界 | 本轮审阅入口 |
| --- | --- | --- |
| `:app` / `apps/android` | 产品壳、领域展示、运行时和 Android 集成；稳定身份保留在 compatibility | `CONTEXT.md`、`ScreenRouteRegistry`、架构所有权清单 |
| `:dragonbones` | DragonBones 动画与模型展示支持 | module Gradle、app 依赖、Android 检查矩阵 |
| `:terminal` | 固定 gitlink 的独立终端服务、会话与 AIDL | 独立 Git 状态；不混入父仓库修改 |
| `:mnn`、`:llama` | 本地推理 JNI 和原生绑定 | module Gradle、CMake、最终 APK 的 ABI/库清单 |
| `:mmd`、`:fbx` | 角色/三维资源的加载与原生绑定 | module Gradle、app 加载入口 |
| `:showerclient` | 自有辅助 APK 通信客户端；不等同 `tools/shower` | module Gradle、稳定 IPC 标识 |
| `:quickjs` | JavaScript 工具、扩展及脚本运行支撑 | ToolPkg 注册、Node 契约和 JNI 输入 |
| `buildSrc` | 生成资源、固定输入验证及构建任务类型 | 构建任务测试；不持有运行时状态 |
| `crates` 五个 Rust crate | core、FFI、搜索及 Android JNI；保留 Kotlin/Android 的现有业务 owner | workspace Clippy；跨平台合同 |
| Flutter 应用、module 与三个 Dart package | 显式选择的跨平台入口和 typed bridge | `apps/kiyori`、`apps/flutter_module`、`packages`；不将 probe 视为完整迁移 |
| `apps/web-chat`、`extensions`、JS 工具 | WebChat、ToolPkg 工作台和可分发脚本 | TypeScript 检查、白名单和 Node 契约 |
| `ci`、`config`、`tools`、`docs` | 检查、机器契约、宿主工具与正式文档 | 正式准备、架构、文档、输入来源及资源审计 |

Android 是模块化单体。`app` 持有组装，`feature` 持有展示，`runtime` 执行操作，
`data` 持有偏好/数据，`platform` 提供系统能力，`integration` 适配具体实现，
`capability` 表达跨领域契约，`ui`/`design` 提供共享展示和视觉语义。
目录归位不等于历史耦合已解除；不为增加模块数量而拆出空库。

原生 `feature` 包覆盖 about、agreement、anime、assistant、bilibili、browser、chat、demo、
documents、extensions、files、floating、github、help、knowledge、permissions、player、
recovery、scanner、settings、startup、token、toolbox、widgets、workflows。
导航、浏览器会话、播放器、下载/SAF 权限、ObjectBox、备份及插件注册继续复用各自唯一 owner。

## 工具箱完整入口核对

可见目录来自 `ScreenRouteRegistry` 的 `TOOLBOX` 条目、原生 capability plugin、已启用的
ToolPkg 导航，以及文档和音乐两个既有壳入口。`ToolboxCatalog` 只投影名称、用途、分类和图标；
`ToolboxDisplayPreferences` 持有分组、颜色、排序、常用及 AI 抽屉快捷项。
不能把 presentation 映射中的历史 ID 全算作可见工具。

| 工具/入口 ID | 实际 owner / 调用链 | 主要风险与验证边界 |
| --- | --- | --- |
| 文档 `kiyori.document_workbench` | Shell Workspace → documents → office runtime | 文档路径/原生 office mmap 输入；本地检查不替代真实文件视觉 |
| 音乐 `kiyori.music` | Shell → MusicWorkspace / PlayerSession | 独立播放器与 source service 生命周期；设备播放另验 |
| 图片生成 `toolbox.anima_local_generation` | AnimaGenerationPlugin → integration → local-image UI → worker | 不改变模型、精度、画布和步数；JNI/设备生成另验 |
| 记忆库 `toolbox.memory_library` | MemoryLibraryPlugin → knowledge → 现有 ObjectBox/Rust memory core | 不新增存储；导入、备份与持久化契约受保护 |
| 工具测试 `toolbox.tool_tester` | ToolTesterScreen → AIToolHandler | 参数验证、权限与取消；真实副作用不在宿主测试中执行 |
| 文本转语音 `toolbox.text_to_speech` | TtsWorkbench → 共享语音展示 → VoiceServiceFactory | 本地/在线资料、试听与离页释放；共享 owner 不复制 |
| 语音转文字 `toolbox.speech_to_text` | SpeechToTextScreen → profile/service owner | 录音/文件取消、有界 HTTP 响应与隐私错误 |
| 应用权限 `toolbox.app_permissions` | permissions → Android 平台权限 owner | 权限拒绝、系统版本及授权后刷新需现场 |
| 命令终端 `toolbox.terminal` | terminal 子模块的服务与 AIDL | 不在本轮运行真实 shell 业务命令 |
| 界面调试 `toolbox.ui_debugger` | UIDebugger → 已有设备/无障碍能力 | 真实窗口树与特权操作需设备授权 |
| 哔哩哔哩 `toolbox.bilibili` | BiliHub → feed/library/cinema/account/download/player | 账号、站点变化、真实网络与播放另验 |
| 番剧 `toolbox.anime` | AnimeScreen → repository → 现有浏览器/下载/播放器 | 短列表显式加载更多，滚动分页保持原始 offset |
| 音视频处理 `toolbox.ffmpeg_toolbox` | FFmpeg 页面 → 共享任务 VM → tool executor | 真实执行离开主线程；固定 FFmpeg 输入保留 |
| 图片拼接 `toolbox.image_stitch` | ImageWorkbenchViewModel → imageprocessing | 输入/产物事务与取消发布边界 |
| 图片缩小 `toolbox.image_compress` | 同一 workbench / codec owner | 像素、格式、选区与尺寸限制不变 |
| 图片放大 `toolbox.image_upscale` | 同一 workbench → 隔离 native 运行时 | 模型下载、原生进程及设备内存另验 |
| 日志控制台 `toolbox.logcat` | logger 页面 → KiyoriLogger | 日志默认策略、脱敏与路径所有权 |
| 性能诊断 `toolbox.runtime_performance` | 诊断页面 → 平台采样 | 不将宿主构建耗时视为设备性能 |
| 数据库工具 `toolbox.sql_viewer` | SqlViewer → 文件/SQLite 工具 owner | 只读/写入边界、输入验证和错误反馈 |
| 模型服务商 `toolbox.token_config` | service console → UrlConfigManager → Browser | URL 校验、原配置保存和同站身份去重 |
| 幻象进程限制 `toolbox.process_limit_remover` | 权限/特权平台入口 | 不自动改变系统状态 |
| 网页打包 `toolbox.html_packager` | 打包页面 → 固定 Android/Windows subpack | 不删除可离线生成的模板输入 |
| 手机自动化 `toolbox.auto_glm_tool` | AutoGLM 配置/执行 → 既有工具权限 | 真实设备控制另验 |
| SSH / 连接电脑 / 连接 Kiyori | linux_ssh / windows_control / remote_kiyori ToolPkg | 连接、凭据、远端授权由原扩展持有 |
| 对话上下文 / QQ 机器人 / 世界书 | message_insert / qqbot / worldbook ToolPkg | 停用仍保留用户配置；恢复后由目录重投影 |
| OpenAI 搜索 | openai_web_search ToolPkg → 专用宿主服务 | 无凭据运行时归档、状态/错误码、取消和来源展示 |

`default_assistant_guide`、旧分区 Bilibili、`shell_executor`、`auto_glm_one_click` 等保留可路由定义，
当前未声明 `TOOLBOX` surface；不将隐藏入口恢复为新菜单。扩展显示取决于启用状态和注册结果。

工具执行面还须覆盖 `tools/example_packages/packages_whitelist.txt`，并非只有工作台菜单。
该清单是生成分发输入的唯一来源；以下按用途核对，不复制第二份允许清单：

- 搜索/学术：brave、duckduckgo、google、serpapi、tavily、various、zhipu、arxiv、crossref、
  openalex、pubmed、semantic_scholar、deepsearching、openai_web_search。
- 文件/网络/系统/开发：extended_http、extended_file、file_converter、code_runner、github、
  system_tools、super_admin、apktool、browser、browser_development、kiyori_editor、workflow。
- 内容/生活：12306、daily_life、qweather、time、music、ffmpeg、bilibili_toolkit、office_suite。
- 生图：nanobanana、minimax、qwen、siliconflow、xai、openai、zhipu draw。
- 自动化与连接：automatic_ui_base、automatic_ui_subagent、linux_ssh、windows_control、remote_kiyori。
- 对话/记忆/扩展：extended_memory、extended_chat、context_limiter_c、message_insert、worldbook、
  qqbot、thinking_guidance、plan_mode。

本轮 Node 契约是本地 fixture/mock 证据，不代表上述全部远端服务、账号、设备或付费 API 已实测。

## 发现与设计选择

1. 图片输入/结果发布后若马上取消，旧 catch 会把已进入 UI 状态的文件作为临时文件删除。
   改为显式发布边界；发布前失败清理临时文件，发布后保留已完成产物，并加入取消时序回归。
2. 设置框架和语音工作台/资料展示曾跨 app、settings、toolbox 相互引用。
   公共展示归 `ui/components/settings` 与 `ui/speech`，保留原偏好和 service owner。
3. 图片查看器依赖浏览器菜单 tone 和文件页底栏类型。提取无业务状态的共享动作底栏，
   以设计层 `KiyoriIconRole` 明确动作身份，文件页保留薄适配。
4. 豆包账号平台层曾直接调用语音 HTTP 和 VoiceServiceFactory。
   通用有界 HTTP 读取归平台网络层；凭据提交修订由账号 owner 发布，集成层按实际提交失效语音实例。
5. Anima 任务协调同时适配隔离 worker 与旧下载/SAF 权限仲裁器，归 `integration/ai/anima`；
   纯路由入口仍为 `integration/anima`。不复制权限仲裁，不移动 JNI 身份。
6. service console 的公开站点目录与身份纯投影归 `data/serviceconsole`，不再由具体页面持有；
   继续禁止其他 feature 导入。LocalDream 使用稳定平台 tokenizer 叶子接口，登记明确依赖方向。
7. 语言配置须进入 UI 的观察链。按 Kotlin PSI 的局部变量作用域，将 60 个文件的 711 处
   `LocalContext` 字符串读取改为 `LocalResources`，另补 OCR 浮窗 15 处；缓存文案按配置变化更新，不重建业务 owner。
   工具执行结果新增保留 Context/Resources 实例的语言切换语义回归。
8. 共享滚动拖柄在布局和语义阶段读取进度，正文不再随每个滚动像素重组；保留拖动、
   无障碍定位与原有尺寸。原图绘制复用矩形，分页查看器的无障碍点击复用已有单击动作。
9. 基本类型状态按精确 Lint 建议使用 `mutableInt/Float/Long/DoubleStateOf`；番剧筛选状态
   使用只读集合并整体替换，避免非可观察集合原地修改。浏览器翻译条与播放器读取当前窗口尺寸。
10. Android 8 兼容读取保留大小预算和超限检测，不调用 Android 13 才提供的 `readNBytes`。
    生成服务独立执行 Android 15 支持边界，旧系统返回明确错误；导入前台服务使用 AndroidX 兼容入口。
11. 调试器单例只保留 Application Context；登录 WebView 的释放阶段继续使用已有渲染进程安全 client。
    语音悬浮球保持唯一管理器，回调观察最新消息和语言，替换/释放时取消初始化并清理旧实例。
12. 工作台及历史缺项共新增 1,031 个本地化值，核对 XML、名称与格式参数；修正把 AST 压缩
    写成加密的英文发布说明，以及与实际校验不符的 Token 长度提示。语言自然度与服务现场仍单独验收。
13. 网络设置概览原本会强制扫描所有脚本并初始化 QuickJS。改为进入脚本规则时读取，
    概览明确显示尚未读取，保留原刷新入口；订阅主题测试验证无关操作不会触发脚本读取。
14. 播放器媒体桥以同一生命周期锁协调接收、任务投递与关闭，后台释放已接收的空闲连接。
    客户端 RST 导致错误响应本身写入失败时，记录有界诊断并释放连接，避免预期网络错误逃逸到全局崩溃处理器。
    回环 socket 回归覆盖半条请求关闭与错误响应期间的真实 RST；不替换进程默认异常处理器。
15. 账号提交后，语音服务缓存失效继续在不可取消的 IO 阶段执行，避免把临时音频删除移回主线程。
16. Compose DSL 生成器将 `BoxWithConstraintsScope` 识别为 Box 子作用域，恢复既有 `align` /
    `matchParentSize` 的父布局数据解析；同步生成文件和生成器回归。普通胶囊标签不再使用不读取约束的子组合布局。
17. 使用当前依赖已提供的 `LocalLocale`，工作流日志格式缓存随 Locale 更新；WebP 静态帧按可观察资源和密度重建。
    当前完整 Lint 清单另修复 10 处基本类型状态创建和 30 处唯一位置的装箱读写，不扩大状态所有者。
18. JVM 退出的原始异常通过忽略目录中的只读观察探针定位。服务测试等待取消后的 owned Job 释放通知，
    模型库测试等待恢复屏障，媒体桥错误路径使用有 Android 日志实现的 Robolectric 宿主；探针不进入产品或提交。
19. RootAuthorizer 可从权限页面接收 Activity Context，执行器改为仅保存 Application Context，
    避免全局授权对象长期保留旧窗口。UUID 实验性标记明确采用 BINARY 保留，不改变 UUID 值或生成逻辑。
20. 全量测试发现四处生图相关面板绕过统一底部抽屉：历史、模型选择、提示词库及作品详情均接入
    `KiyoriModalBottomDrawer`；关闭和主动选择经过退出动画，历史删除期间继续禁止关闭。
    对仅依赖 Compose 和同包共享 UI 的模态宿主登记精确 shared-ui owner，从继承运行时清单移出
    该函数与文件；不改功能页面的 forbid 规则，不新增继承依赖豁免。
21. GitHub 取消测试以无响应连接等待真实取消，保留取消、不重试及请求次数断言，避免固定响应延迟
    与 MockWebServer 的关闭等待竞争；不吞掉服务清理异常。
22. 完整 Lint 清单继续修复 274 个普通 UI 省略号值、12 处布局阶段动画位移和 2 处基本类型状态读取。
    共享紧凑弹窗、代码预览及 MCP/共享文件弹窗读取当前窗口尺寸；新增仅改变 WindowInfo 的密度/尺寸回归。
    共享文件弹窗日期格式缓存同时随应用 Locale 更新，技术示例与协议文本保持原语法。
23. 最终 Context 调用链复核又发现形象设置与 AutoGLM 的 factory 接收页面 Context，
    与已经传入 Application Context 的对话、文件、日志、SQL 和市场入口不同。
    这两处在 factory 创建 ViewModel 前归一为 Application Context，防止配置切换后保留旧页面；
    完整空基线快照和正式基线刷新完成后实施，随后以正式 Lint、完整应用测试和最终 APK 复验。
24. 最终 APK 的原生配置又发现源码下载 helper 的 CMP0135 与命名式 Populate 弃用警告。
    本地 fixture 在 CMP0169=NEW 下先复现失败；整改须保持固定源码、只获取不自动配置子项目、
    可复用源码缓存及各配置独立编译目录，不能直接换命令而引入第三方项目配置副作用。
    已采用 `MakeAvailable` / `SOURCE_SUBDIR` 源码获取模式及 CMP0135 NEW，正式 helper 的
    获取源码回归通过；最终 APK 重新构建核验，并比对原生编译命令。
    具体语义见 [CMake FetchContent 文档](https://cmake.org/cmake/help/v4.4/module/FetchContent.html)
    和[构建合同](../../doc-src/dev-core/BUILDING.md)。
25. 实际命令比对发现 WAMR 的浮动 `main` 在重配置后由 `48381c35…` 漂移为 `5e5326a6…`，
    NCNN `master` 也由 `45cfde20…` 漂移为 `14004273…`。这些中间 APK 不作为交付。
    所有仍浮动的直接来源 WAMR、Sherpa NCNN、NCNN、Saba、UFBX 均固定到 helper 调整前
    首份完整 Debug 构建使用的输入，具体 SHA 见构建合同；旧分支默认缓存显式迁移，其他候选保留。
    4 项 CMake 回归和最终 513 项 Python 检查通过。Llama 的 GGML_COMMIT、LLAMA_COMMIT
    诊断标签由旧宿主 HEAD 变为当前宿主 HEAD，真实 Llama 源码 SHA 未变；仅单列这两个标签，
    其余源码路径与编译参数严格比较，不将标签差异当成源码升级。
    最终比较覆盖 34 份现有编译数据库，原始差异仅两份 Llama 数据库中的这两个标签，
    其余比较相同；数据库包含历史配置，本轮实际构建变体为 Debug。

## 告警审阅边界

完整检查使用临时空基线核对 error，不以正式 baseline 过滤后的数量宣称全仓无问题。
正式 baseline 只与当前清单求交集，不新增记录、不新增 suppression、不降低测试断言。
保留项仍是可见的维护事项；以下说明保留理由，不将整类诊断统一判作误报。

| 类别 | 审阅与处理原则 |
| --- | --- |
| Compose 资源、Locale、布局作用域及基本类型状态 | 修复实际观察链、父布局数据与装箱读写；生成器和生成产物同步 |
| Context / StaticFieldLeak | 检查实际调用者和生命周期；Application Context 的持有与 Activity 泄漏分别判断，不按规则名批量改写 |
| UseKtx、ComposableNaming、Modifier 参数/工厂建议 | 涉及现有 DSL 生成接口、函数式 modifier resolver 和调用契约，保留明确命名/执行语义；不为消除提示重写整套接口 |
| Typography / PluralsCandidate | 普通 UI 文案修复；协议示例、命令、脚本代码和技术语法不机械替换字符，数量候选需核对实际参数含义 |
| Typos | `step1` 为示例步骤 ID，`type="video"` 为媒体协议属性；保留机器语法。Lint 9.4.1 为这些位置生成 SARIF quickfix 时报告定位失败，不通过改写协议或禁用检查消除日志 |
| GradleDependency / NewerVersion / JDK 运行时 | 固定组合下记录依赖提示；不擅自升级依赖或添加隐藏 JVM 告警的参数。Gson 反射、DataStore Unsafe、测试插桩 CDS 属上游兼容事项 |
| 平台与运行时 | 外部音乐/语音协议的 AES 模式、浮窗物理坐标、播放唤醒、低版本 WebP 和旧版本兼容行为按真实合同保留；不改为表面等价实现 |
| terminal 子模块 | 维持原固定 gitlink；单独报告其诊断，不把独立仓库的资源变更混入父仓提交 |
| 原生构建 | 本仓库源码获取 helper 的两项 CMake 诊断已修复；固定 MNN/half、NCNN、Sherpa 依赖仍有最低 CMake 兼容、命名式 Populate、literal operator、printf 格式和未使用参数警告；未修改下载缓存中的第三方源码或关闭编译警告 |

`ExportedReceiver` 的两处警告分别属于既有 EXTERNAL_CHAT 与 Tasker 入口，不是未使用组件。
EXTERNAL_CHAT 当前没有调用方认证，默认结果广播也不保证定向投递；这是真实权限边界，不能作为误报略过。
已将现状和授权/兼容迁移条件写入[外部 Intent 对话合同](../../doc-src/feature-protocol/external_intent_chat.md#7-权限与回传边界)。
本轮保持稳定外部接口；权限收敛仍需完成调用方授权、回传约束及旧接入迁移，不宣称已加固。

窗口尺寸、滚动读取、内部 inset、旧 SDK 条件等历史诊断仍需逐项结合现场与现有契约维护。
本轮本地验证不等同于所有页面视觉验收、全部远端工具实测、所有警告清零或证明不存在其他 bug。

最终源码运行启用 `--warning-mode all`。Gradle problems 报告把
`Configuration.setVisible(boolean)` 弃用定位为 `com.android.internal.application`；
仓库构建脚本无该 API 调用。保留上游插件兼容警告，不修改插件二进制或用 JVM/日志参数隐藏它。

### 推送后的依赖安全告警复核

2026-11-04 推送主实现 `17846b48a539cea97efb3d0eb8a35085addc03e3` 时，GitHub 提示
默认分支存在依赖安全告警。随后以仓库 Dependabot API 只读核对：65 条 open 告警，
18 high、38 medium、9 low；这是告警记录数，不是独立漏洞数，也不能直接等同于 APK 漏洞数。
实时状态见 [Dependabot](https://github.com/Kiyori-CN/Kiyori/security/dependabot)。

| 清单 | open 告警数 | 所属环境与治理条件 |
| --- | --- | --- |
| `tools/local_image_generation/qnn/requirements-sdk.txt` | 22 | QAIRT 2.51、隔离 CPython 3.12.12 的既验组合；涉及 ONNX、Mako、setuptools，升级须重做 SDK 转换/产物兼容验证 |
| `tools/anima/requirements-reference-windows.txt` | 12 | 可选 Windows CPython 3.14 CPU 参考导出，含哈希锁；更新需闭合 wheel 哈希和真实导出回归 |
| `tools/anima/requirements-harem-export-windows.txt` | 12 | 继承参考环境的 Harem 导出，不能将重复告警当成独立问题 |
| `tools/mcp_bridge/package-lock.json` | 14 | 含 MCP SDK、body-parser、zod；bridge 构建会同步到 APK assets，不能笼统判作只有开发环境影响 |
| `apps/web-chat/package-lock.json` | 5 | 含 Vite 开发服务器等依赖；需分别核对开发环境与实际分发 bundle 的可达性 |

这些依赖告警本轮尚未修复或 dismiss，也未通过扩大 baseline 隐藏。主实现保持原有依赖组合；
后续必须按 API 给出的影响范围和修复版本逐组治理，并以重锁、生成资产一致性、桥接/网页行为、
真实模型导出及必要设备验收关闭对应问题。尤其 MCP bridge 的运行时可达性和外部 Intent
授权边界应优先审查。本轮不能宣称全项目安全告警或所有缺陷已经清零。

## 体积与清理基线

2026-11-03 初始磁盘清单：88.527 GiB、676,608 文件、166 个链接、扫描错误 0；
`work` 56.291 GiB、`.cxx` 14.331 GiB、`build` 12.066 GiB。
清单不跟随链接；被忽略的模型、SDK、native 输入、恢复记录和证据不因名称被判作垃圾。

既有 Debug APK 为 724,565,198 字节，SHA-256
`ec2d072389b5a2ab10cc06165ebffff843d2f590040aaf81b6234fe68252b5c7`。
主要压缩条目组为 native lib 220.6 MB、语音 models 131.7 MB、local_image 76.9 MB、
Ubuntu rootfs 53.8 MB、subpack 36.8 MB、packages 27.9 MB。
大于约 500 KB 的条目无相同 SHA-256 重复项；大小相近不代表功能可互换。
最终 APK 为 722,435,933 字节，相比上述旧产物少 2,129,265 字节；旧产物的源码提交未独立确认，
该差值是观察值，不是同源受控优化收益。最终资源表压缩内容少 226,396 字节，`res` 少 90,941 字节。
本轮同源同输入重打包前 APK 为 730,190,482 字节；增量 ZIP 条目间空洞共 7,754,549 字节。
通过 Gradle `:app:packageDebug --rerun :app:assembleDebug` 重打包后恰好减少这些字节；
6,174 个条目的名称、原始/压缩长度、压缩方法和 CRC 一致。此为打包布局收益，非模型或 native 裁剪。
重打包记录与旧产物观察记录分开保存，不混算两种对比口径。
Office assets 直接 mmap，不能为压缩率改为 DEFLATE；当前版本/功能/设备适配不降级。
现行 Release/nightly 明确关闭 R8 与资源裁剪，见[构建合同](../../doc-src/dev-core/BUILDING.md)。
不能把打开开关等同于兼容优化：动态脚本、反射序列化、JNI/IPC 和生成 DSL 的名称保留均需独立验证。
固定 PIE 程序与办公库的字节由来源摘要约束，不能通过重新 strip 或改变 mmap 打包方式换取表面减包。
后续若要显著减小交付体积，应单独建立压缩候选、闭合 keep 规则并完成真实工具/文档/媒体现场验收，
再以同源同输入产物比较；本轮的无消费者资源清理不能替代这一验收。

已删除未声明服务、无代码/资源消费者的旧 `accessibility_service_config.xml`，以及七种语言的
孤立说明字符串。新完整 Lint 清单与源码/资源/测试/扩展消费者反查确认 315 个字符串 ID 和
18 个 drawable 无消费者；第一批删除 2,194 个本地化值及 88,538 字节 drawable Git blob。
完整清单另核实 66 个历史字符串 ID 无消费者，删除 462 个本地化值；两批共 381 个 ID、2,656 个值。
终端子模块不在父仓修改中清理其资源；
保留构建身份 `host_application_id`。反查也检查了动态资源查找，未发现应用字符串或图标的动态消费者。
运行时偏好键、方法和同名工具不随资源删除；最终节省以 APK 实测为准。
相对本轮 Git 起点独立解析所有 `values*/*.xml`，净新增 1,031 个资源值、净删除 2,638 个值；
操作清单包含本轮新增后再次判定无消费者的值，因此不与 Git 净差异混算。

历史播放器两份构建树的六个 `app/build/{intermediates,kotlin,tmp}` 目录
已形成精确清单：3,350 文件、705,459,163 字节；检查了链接、跟踪状态、进程占用，
并记录源码锁和最终产物保留哈希。自动审批以 `blocked by policy` 拒绝删除，实际未执行，
不得计为已释放空间。计划保存在 `work/quality-20261103/cleanup-plan.json`。

初始 Lint baseline 记录 2,993 项历史诊断，最终结构化交集保留 702 条、移除 2,291 条失效记录，
215 条 current-only 未被吸收。失效记录包含真实源码/资源修复和历史路径/消息签名变化，
不能全部计作缺陷修复。归一化检查与 3 项脚本测试通过；完整快照无 error，保留警告仍可见。
不得以 baseline 或分析器崩溃宣称零警告。

## 本轮验收记录

过程日志和机器清单位于忽略目录 `work/quality-20261103`；不纳入提交。
下表在最终验证后回填，不以早期命令启动或旧报告替代结果。

宿主视觉抽样已实际查看番剧搜索/收藏的深色大字体图，以及最新生图模型页 360px/1.0、
生成页 800px/1.5 的 Robolectric PNG，样本中未见文字溢出或底部导航覆盖主要操作。
这些是本地 fixture 画面，不能证明模型可用、真实生成质量、全部页面或设备窗口行为已验收。

Android/JVM 的 16 项跳过来自现有显式输入门槛：真实模型/AMOD 包、真实 APK 宿主重开、
在线番剧/翻译/Bilibili/模型服务商凭据及 Windows 下真实 WSL PTY/Bash。
未添加跳过、降低断言或用 fixture 代替这些现场条件；清单保存在本轮忽略目录。

完整空基线矩阵后，针对最后两处 factory 修复重新运行完整应用测试：795 suites、4,953 tests，
0 failures、0 errors、14 skipped；最终完整架构复核仍为 `phase=m03, errors=[]`。
正式准备复验通过。早期冻结的 352 个非文档候选路径在原生 helper 修复前摘要/删除状态一致；
后续原生变更另经 CMake 回归、串行完整 Debug 构建和实际编译命令比对验证，不套用早期冻结记录。
正式 Lint XML 另含一条 `LintBaseline` 信息性 Hint；表内的 2 hints 为实际诊断，不包含此元数据。

| 检查 | 当前证据 | 状态 |
| --- | --- | --- |
| 正式准备 | 最终复验通过，分支 main | 已验证 |
| 全项目 Android/JVM/AndroidTest 编译/Lint | 完整矩阵 30m44s 成功；app 4,953、terminal 92、buildSrc 34 项，0 失败、0 错误、16 跳过；AndroidTest Kotlin/Java 编译通过。空基线 app Lint 0 errors、913 warnings、4 hints，terminal 16 warnings，其余七模块零诊断；最后 factory 修复后正式矩阵 31m45s 成功，app 213 warnings、2 hints，过滤 700 warnings、2 hints | 已验证本地矩阵，保留警告 |
| Python CI | 最终 513 项，0 失败、2 跳过；119 项架构夹具及 4 项 CMake 获取源码/缓存迁移回归均通过 | 已验证本地契约 |
| Node | 322 项，306 通过、16 跳过、0 失败 | 已验证本地契约 |
| TypeScript | 全部 28 个扩展工程 noEmit、ToolPkg types、WebChat typecheck 通过 | 已验证类型 |
| Flutter | 5 个工作区入口 analyze 无问题 | 已验证静态 |
| Rust | workspace all-target Clippy `-D warnings` 与 127 项测试通过 | 已验证静态与本地行为 |
| Office / MCP | Office 287 项、MCP 4 项通过；桥资产无未解释漂移 | 已验证本地运行时 |
| 分发输入 | 学术、GitHub、Bilibili、远程连接、WASM 与 WebChat 重建通过；生产白名单 54/54 恢复 | 已验证生成一致性 |
| 架构/文档 | 完整 39 阶段 phase=m03、errors=[]；595 文档、0 问题；最终证据回填后复核文档和候选树 | 已验证本地记录 |
| Debug APK | 固定来源完整构建 5m37s；同源重打包及 assemble 2m07s；实际 722,435,933 字节，com.kiyori、0.1.0/1、arm64-v8a；v2 签名、ZIP/ELF 16 KB、固定输入、JNI 和伴随组件审计通过 | 已验证实际产物 |
| 设备/视觉/性能/真实服务 | 未操作设备或账号、未部署发布 | verification_pending |

最终 APK SHA-256：`948b4f716e9160caf5fcdcbbf7fe2f6ffb2002581e8b02ba0ddb6f3764eb4ae2`。
证书 SHA-256：`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`。
本轮 Git 收尾使用精确允许清单，排除过程日志、APK、私密配置、模型和 `work` 检查点；
候选树、独立新鲜克隆、正常推送及最终 refs 分别验证，结果以本轮提交、任务日记和最终报告为准。
