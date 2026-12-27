---
status: verification_pending
---

# 内置 Legado MD3 阅读

## 阅读传输校验（W007 / G271 / F35-01）

- 对照 `libraries/reader/upstream.json` 固定的 `35d013a0` 来源和宿主基线 `13230c23`。
  共享客户端、书源脚本、URL 适配器与 Cronet 按[阅读契约](../../doc-src/contracts/legado_md3_reading.md)使用平台校验。
  限于传输信任，保留书源参数、超时、路由、缓存与 Cookie 行为。代理桥未决状态另由 G193 处理。
- V35-01、V47-04 与 W003 准入均为 `verification_pending`。主开发机先运行
  `:reader:testDebugUnitTest --tests "*ReaderTransportPolicyTest"`，再于隔离环境核对受信且主机名匹配、
  证书不受信和主机名不匹配三类握手。在设备上分别复核默认客户端、脚本和 Cronet，检查失败时没有
  二次请求，显式代理与取消仍有效。旧书源出现校验错误时暂停受影响来源，保留严格校验。

## 2026-12-10 阅读 AI 宿主崩溃修复

- 基线：`main@a3ad9d1b8ab91849519d5fb9a160fbbac6f5de78`；已有三个未跟踪 `.agents` Markdown，保留内容并单独审查提交。用户授权修复、全部提交和推送。
- 目标与验收：修复阅读 AI 模型配置缺少设置主题和 AI 抽屉目录缺少设置入口两处崩溃；定向回归、Debug 构建、实包身份与签名核验后提交推送。
- 方案与影响：在 `ReaderHostAiChatActivity` 的模型配置分支提供 `KiyoriSettingsTheme`；主窗口与阅读窗口共用 `selectKiyoriAiDrawerEntries`，保留底部设置、工具箱快捷路由及动态插件顺序。必需设置入口仍严格查找，不以隐藏入口或默认颜色掩盖接线问题。
- 非目标与风险：不改模型、对话或阅读数据 owner，不升级依赖、不增加兜底、不安装或操作设备；目录投影需保持原对象、顺序与主窗口路由语义。回滚使用本轮独立修复提交的反向提交。
- 计划：先补齐宿主接线及回归，再更新契约、运行文档检查与串行 Debug 构建，最后审计候选树、提交并核对远端 ref。
- 定向验证：`:app:testDebugUnitTest` 指定 `KiyoriAiDrawerHostContractTest`、`OperitNavigationIntegrationTest` 和 `AiDrawerShortcutsTest`，共 10 项、0 失败、0 错误、0 跳过；其中宿主主题为静态接线契约，不能替代页面运行实测。日志：`work/crash-reader-ai-tests-20261210.log`。
- 文档与正式准备：624 份文档检查及 `check_formal_readiness.py --repository . --require-main` 通过。同步本轮触及的主 Composable 摘要与导入快照，独立 `check_m04_root_composition` 通过。
- 额外架构检查：全仓 `check_architecture_boundaries.py --repository . --require-main` 未通过；存在未修改的 `AiScreens.kt`、番剧等模块导入偏差及多处历史快照漂移。`ReaderHostAiChatActivity` 在起点已没有 ownership 登记，本轮未扩大规则允许范围或把全仓结果记为通过；全仓架构修复另行收敛。
- 构建与实包：标准 `:app:assembleDebug --no-daemon --console=plain` 成功，332 项任务（29 执行）；日志 `work/crash-reader-ai-debug-20261210.log`。APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，696,663,298 字节，SHA-256 `ad810d1233f88e7d1be9d82c97ba80efd9ae2c7c625d170d5ca5fff84068167e`。
- 实包独立核验：`audit_android.py` 使用从 keystore 公钥独立取得的证书锚点，通过身份 `com.kiyori / 0.1.0 / 1`、唯一 launcher、V2 签名、ARM64、80 个原生库的 ELF 16 KB 与 ZIP 16 KB 对齐、必要 JNI/DEX 及 C++ 闭合检查。报告 `work/crash-reader-ai-apk-audit-20261210.json`；`deviceVerified=false`。
- 交付状态：实现、定向验证、Debug 构建和实包核验完成；按授权提交推送 `main`，最终提交与远端 ref 以 Git 为准。目标手机的直接打开模型配置、聊天内进入模型配置、打开抽屉及设置返回仍为 `verification_pending`。

## 2026-11-14 我的、发现、登录与阅读工具栏完善

- 基线：干净 `main@900b3aa04e0e747dced0179b42f6e2dd259f6452`，参考只读 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0`。用户授权实现、验证、提交与推送。
- 目标：我的所有入口采用设置首页同款彩色图标；文件管理复用宿主会话并打开原阅读 `root`；规则行尾部紧凑靠右；发现分类降低视觉高度并居中；登录最多两列、所有控件有边框；阅读菜单采用实色固定顶底栏及共用底部抽屉。
- 方案：沿用 `ReaderDesign/ReaderChrome` 设计桥和 Shell 文件管理 owner；复用原书源脚本、登录状态、菜单路由与正文配置。先修改共用布局及入口，再处理抽屉与返回生命周期，最后完成定向回归、文档检查、串行 Debug 构建和实包核验。
- 非目标：不升级依赖或版本，不迁移书源、书架、凭据及正文设置，不安装或操作设备，不更改只读参考仓库。
- 风险与验收：窄屏/大字体、两列长名称、脚本动态更新、独立尾部点击区、文件来源返回、抽屉子页切换与 Back；本地 Compose 与路由测试验证几何和回调，手机系统栏、IME、真实书源和手势单独保留 `verification_pending`。
- 回滚：本轮独立提交可反向撤销，不覆盖持久化数据。
- 实现：设置首页彩色图标抽为同一 `KiyoriSettingsIconBadge`，阅读只消费无状态插槽；规则尾部减去 20dp 多余留白；发现分类使用约 32dp 可视表面和至少 48dp 命中区；登录表单最多两列并描边，输入、选项及脚本动作继续使用原 owner。
- 文件接线：`ReaderHostFilesActivity` 为非导出主进程窗口，与 Shell 租用同一 `FileManagerSessionStore`，打开原 `ReaderContext.externalFiles` 下的阅读目录。只读路径解析不初始化阅读数据库或 WebView；写任务进行中不强制切换目录，关闭一个窗口不取消另一个窗口的任务。
- 正文：移除旧主菜单悬浮、居中和透明几何，主菜单改为实色贴边顶底栏，样式/排版/主题/朗读/自动翻页复用共享抽屉。主题网格按实际剩余高度分配；动作按视口分配等宽位置和至少 48dp 触控区，长标签居中换行，最后一行不重新拉散。
- 缺陷修复：系统 Back 先关闭菜单，不直接退出书籍；关闭嵌套抽屉回到唯一主菜单栈；长动作标签不再使用无界宽度覆盖邻项；登录 WebView 证书错误取消加载；文件窗口补齐浏览器打开回调。
- 本地回归：阅读首轮 8 类 60 项全部通过，最终固定栏/主题视口/登录/发现布局回归 6 项通过；宿主文件会话、接线及共享 UI 共 12 项通过；架构正反向夹具 6 项通过。最终均无失败、错误或跳过，分别见 `work/reader-refine-tests-20261114.log`、`work/reader-refine-final-layout-tests-20261114.log`、`work/reader-refine-host-tests-final-20261114.log` 与 `work/reader-refine-architecture-tests-20261114.log`。
- 离线渲染：已查看登录、发现、五按钮阅读栏及系统 180% 字号主题抽屉；宿主图标与设置首页在相同像素位置逐像素一致。测试使用固定主题/模拟窗口，不能替代目标手机颜色、手势、IME 和系统栏验收。
- 架构：完整检查通过；精确登记宿主文件窗口的组件、导入及主题消费者。发现基线 `KiyoriApp.kt` 摘要滞后于既有设置会话清理，复核与基线源码一致后仅同步摘要，不改原实现；文档检查 608 份通过。
- 最终构建：标准 `:app:assembleDebug --no-daemon --console=plain` 通过，331 项任务中执行 36 项；实际 APK 为 685,846,069 字节，SHA-256 `87344523c029448edcc67205a8ced9bb85aac8f3769f20f82209ef0b383bd809`，日志为 `work/reader-refine-final-debug-20261114.log`。
- 实包核验：同一 APK 的身份 `com.kiyori / 0.1.0 / 1`、V2 签名、ZIP/ELF 16 KB 对齐、单 Launcher 及原生运行时通过；当前 104 个阅读资产逐字节一致，29 个阅读组件和合计 54 个必要类具有实际 DEX 定义，新文件窗口仅声明一次、非导出且位于主进程。报告为 `work/reader-refine-final-apk-audit-20261114.json`、`work/reader-refine-final-reader-audit-20261114.json`。
- 既有边界：固定上游原始资产审计仍保留基线已有的 `web/vue/index.html` 差异，本轮阅读资产零改动，当前源码打包核对不替代该审计。Gradle 的既有废弃 API 提示不在本轮升级依赖处理。
- 交付阶段：实现、本地回归、构建和实包核验完成，按本轮授权独立提交推送 `main`，最终提交及远端 ref 以 Git 为准；不安装或操作设备，手机验收继续 `verification_pending`。下一验收为目标手机上逐项检查我的图标、文件目录和返回、规则尾部点击、发现分类、登录键盘/两列布局，以及正文固定栏/抽屉切换/大字体。

## 2026-11-14 固定顶栏与紧凑界面

- 完整覆盖复核：在 `main@d5fec491dfb7c077a0a714792e8b5f66243fc9f5` 上继续同一目标，检查阅读 UI 入口及共用组件调用，不把上一批共用组件测试当作所有页面的手机验收。补齐发现/正文搜索/配音列表的独立行、字体选择、正文样式选项、菜单配置以及独立尾部操作的明确遗漏。风险是共用卡片最小点击区影响窄行几何，需核对选择、主/尾部独立回调和滚动；保留正文、预览、编辑器与媒体视口的内容语义，不缩小用户正文排版。
- 目标：以「我的」为参照，将首页、书架、发现、订阅改为固定顶栏；统一设置子页、管理列表、菜单及选择弹层的密度，并修复相关文字裁切和交互问题。
- 基线与授权：干净 `main@3d448d3a353e41260310a1163493bda94cddb157`；用户授权实现、验证及提交推送。全程不使用 MuMu，不安装或操作设备；不改版本、依赖、书源、阅读正文偏好与数据所有权。
- 设计依据：Kiyori Material 设计合同、Material 3 UI skill，以及图片生成的紧凑操作行、文档的内容自适应设置行、音乐的分组设置结构；继续消费 `ReaderDesign`，不新建主题或状态源。
- 实施计划：先关闭嵌入主题的大标题折叠；再统一设置与管理行、菜单和选择组件的间距，保留至少 48dp 触控目标及大字体自然增高；检查开关、选择、展开与菜单关闭的原回调；最后执行定向 Compose 回归、文档/差异检查、标准 Debug 构建和 APK 审计。
- 风险与回滚：共用组件影响所有调用子页，重点验证长文本、禁用、选中、独立尾部按钮、窄屏/大字体和弹层滚动。回滚以本轮独立提交为边界，不改持久化设置。源码/离线截图与手机现场分开记录。
- 实现：嵌入主题投影关闭大标题折叠，不改持久化偏好；设置与管理列表共用内容自适应紧凑行；菜单取消额外行间隙并保留选中/禁用语义；下拉当前值移到标题下，导入选项改为紧凑图文布局，长文案可换行，选择弹层保留滚动。
- 修复：`TinySettingItem` 固定 56dp 导致大字体说明被裁切；固定顶栏计入标题和副标题实际行高；首页自建分页监听捕获首次加载的旧书源集合，现复用 `rememberTabPagerState` 读取最新集合/回调并在滑动落位后同步选择。
- 2026-11-14 本地验证：`ReaderPresentationTest` 22 项、`RoundDropdownMenuLazyTest` 1 项全部通过，0 失败/错误/跳过；覆盖固定顶栏、48dp 普通行与菜单、禁用/选中、下拉选择、大字体长文本、原设置回调和导入/替换后的分页同步。已人工审阅离线截图；它们使用测试主题，不代替实际宿主色板和手机验收。608 份文档检查、正式准备检查与 `git diff --check` 通过。
- 标准 `:app:assembleDebug --no-daemon --console=plain` 通过；实际 APK 为 687,702,262 字节，SHA-256 `32529bc973f57abe135b62a698ac4eca3c4718d47515c004a9587d86246b2d94`。完整 Android APK 审计通过，身份 `com.kiyori / 0.1.0 / 1`、签名、ZIP/ELF 16 KB 对齐及原生打包核验通过；本次源码的 104 个阅读资产与 APK 字节一致，29 个阅读组件及新增共用布局具有实际 DEX 定义。
- 既有审计边界：固定上游原始资产审计仍因基线已有 `app/src/main/assets/web/vue/index.html` 差异失败；本轮阅读资产零差异，未修改审计或用当前源码打包核对替代上游原始资产审计。日志与实包报告位于忽略的 `work/reader-compact-ui-*-20261114.*`。
- 当前状态：实现和本地验证完成，按本轮授权独立提交推送 `main`；新包的视觉、系统栏、TalkBack、输入法及手机交互保持 `verification_pending`，不沿用上一轮登录阅读实测作为本轮验收。下一验收：手机检查五页滚动时的顶栏、设置及管理子页、导入/选择弹层、200% 字体和书源分页切换。

### 全范围源码覆盖复核

2026-11-14 对当前 `ui/` 下 794 个 Kotlin 文件按页面入口与组件所有权分类检查。
覆盖范围和本地证据如下；共用组件调用覆盖不等于每个子页均已在手机上验收。

| 范围 | 共享入口与本轮处理 | 验证方式 |
| --- | --- | --- |
| 首页、书架、发现、订阅、我的 | 嵌入主题关闭大标题折叠；保留原分页、搜索、筛选及导航 owner | 主题投影、滚动固定顶栏及导入后分页回归 |
| 我的与设置子页 | `SettingItem`、`TinySettingItem`、复选和下拉选项共用紧凑布局；当前值位于标题下，长文字增高 | 原设置回调、禁用、长选项与 200% 字体回归 |
| 书源、订阅、规则与菜单管理 | `SelectionItemCard`、`ConfigListEntryRow`；去除开关额外缩放，菜单名称/说明可换行，分组/隐藏/拖动操作保留 48dp 空间 | 管理主行、开关、编辑、菜单、选择、图标与显隐回调独立验证；真实拖动现场待验收 |
| 发现、正文搜索与配音列表 | 独立 Material 列表行接入 `CompactPreferenceLayout`；配音说明按内容换行，搜索标题/进度标签不再叠放 | 发现登录菜单、搜索历史删除与范围切换、搜索结果长标题回归 |
| 字体与正文样式 | 字体预览从固定行高改为内容自适应，加入选中语义；背景重置为独立 48dp 按钮，亮图或图片失效时仍保留标签对比度；样式动作及自定义字重按内容增高 | 默认 48dp 字体行、200% 字体、禁用、边缘点击、字重步进及渲染对比度回归 |
| 菜单、选择与弹层 | 共用 `RoundDropdownMenu`、选项卡、确认弹窗和模态 Host；字体排序复用同一菜单主题与选中语义 | 选中/禁用、弹层主题继承、列表滚动、独立回调及弹层生命周期回归；现场 IME/TalkBack 待验收 |

- 本轮新增 12 项真实组件回归。最终 `:reader:testDebugUnitTest --tests io.legado.app.ui.theme.ReaderPresentationTest --tests io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuLazyTest --no-daemon --console=plain --offline` 通过：34 + 1 项，0 失败、错误或跳过。独立开关核对框架的 48dp 触控区并在边缘实际点击，不以放大 32dp 可视轨道代替；背景图片失效夹具的白字与实际渲染底色对比度达到 4.5:1。日志为 `work/reader-compact-ui-tests-20261114-final.log`。
- 本地截图使用测试主题和 Robolectric 渲染，仅供检查换行、几何及遮挡，不代表宿主实际色板、真实手势或全部页面视觉验收。
- 覆盖收口的标准 `:app:assembleDebug --no-daemon --console=plain` 成功，日志为 `work/reader-compact-ui-final-debug-20261114.log`。最终 APK 为 687,702,262 字节，SHA-256 `0ccff416cb02126369b255c9331d8e6973fe0565df5a4212bfe6fb9d8bf478a1`；身份 `com.kiyori / 0.1.0 / 1`、单 Launcher、V2 签名与 ZIP/ELF 16 KB 对齐通过。实包审计使用 `toolchains.json` 对应 JDK，报告为 `work/reader-compact-ui-final-apk-audit-20261114-r2.json`。
- 同一 APK 的当前 104 个阅读资产逐字节一致，29 个阅读组件及合计 53 个必要类有实际 DEX 定义，包含本轮字体、菜单配置、正文设置及列表实现；见 `work/reader-compact-ui-final-reader-audit-20261114.json`。本轮没有改变阅读资产，不替代上文保留失败边界的固定上游原始资产审计。
- 首批固定顶栏和共用布局已推送 `d5fec491d`；本增量在该基线上独立交付，最终提交和远端 ref 以 Git 记录为准。实现与本地验证完成；新包的手机视觉、真实拖动、IME、TalkBack 及未逐页现场验证项目仍为 `verification_pending`。

## 2026-11-14 书源登录、执行与日志抽屉修复

- 目标：以用户提供的菠萝包书源复现共享库、请求头、登录与调试故障，修复登录页打开日志后退出的问题，并实际验证登录、搜索、阅读和下载。
- 基线：干净 `main@76491d550dfeac2374bd5860c9ca6fc67aa591df`；不改书源原始规则、宿主身份、版本及既有阅读数据；用户于 2026-11-14 手机实测后明确授权提交、推送本轮修复。
- 计划：核对共享脚本与弹层调用链；建立失败回归；最小修复并运行兼容/边界/弹层回归；串行标准 Debug 构建；现场验收按用户后续要求改由用户手机测试，不再使用 MuMu。
- 影响：阅读 Rhino 的 System 属性兼容层、原生 Java 类包装、阅读弹层生命周期与对应测试；必要的兼容 API 逐项审计，不开放真实宿主属性、文件或反射。
- 风险与回滚：脚本 API 放宽可能触及同 UID 宿主，必须保持负向回归；弹层切换完成不能再发业务返回。回滚以本节对应代码差异为单位，不删除阅读数据。
- 已确认：公开书源共享库第 43 行调用 `System.setProperty`，现有策略隐藏此方法，造成共享库初始化中断；请求头、登录、调试共用该库。日志抽屉切换会让旧登录抽屉退出动画触发 `Back`，导致登录路由退出。
- 验收：定向 JVM/Robolectric 回归、标准 Debug APK、真实书源登录/搜索/正文/下载及日志抽屉分别记录证据；实现及本地回归已完成，现场验收范围见下文，凭据不进入项目或任务记录。
- 实现：System 属性改为阅读进程独立易失表；gzip 解压、SDK 版本与等待采用窄接口；补齐原登录/RSS 脚本桥的精确类型许可，不暴露 Activity 弱引用。外部关闭旧弹层仅卸载窗口，用户主动关闭仍发送原业务动作。
- 2026-11-14 本地验证：`ReaderScriptBoundaryTest` 7 项、`ReaderPresentationTest` 13 项全部通过；使用公开书源原文执行的 2 项临时离线探针通过（共享库/请求头、登录脚本/UI），临时探针不进入正式源码。正式准备检查、608 份文档检查与 `git diff --check` 通过。
- 标准 `:app:assembleDebug --no-daemon --console=plain` 通过，APK 为 687,702,079 字节，SHA-256 `1483e7278f21ad80277e567c7eaf73733db90f31c76c83aeb16b7d1f3ff92118`；当前 99 个阅读资产与 APK 字节一致，新增属性/静态接口及登录桥/共享作用域有实际 DEX 定义。
- 固定上游原始资产审计未通过：`web/vue/index.html` 已在本轮基线中不同于初始物化版本，该文件本轮零差异；本轮未改动或绕过审计，当前打包核对不能替代原始资产审计。此项与书源现场验证分别保留。
- 现场准备：唯一 MuMu Android 15 实例已启动；旧 `com.kiyori` 为 versionCode 45，使用现有 `com.kiyori.clone` 变体隔离验证，不覆盖旧安装。共享服鉴权只读探针返回 HTTP 200、业务码 0；应用内完整流程仍待下面的现场证据。
- 2026-11-14 用户手机实测反馈：指定书源可以登录并阅读；这是用户报告的现场证据，未额外推断搜索、下载、调试或日志抽屉已验收。后四项继续 `verification_pending`；用户已要求停止 MuMu 验证，本轮交付不再操作模拟器。

## 2026-11-11 文档阅读启动清理与共享 chrome 增量

本轮在 `main@0189879841234dcbff1a8a24a2033874f561ffcb` 上修复文档 TXT/EPUB 的
“没有书籍”根因：启动维护异步清除所有 `notShelf` 记录，与本地文档交接竞争。
`BookDao.deleteNotShelfBook` 仅删除非本地临时预览，保留本地只读文档身份及进度，不强制上架；
显式 `bookUrl` 不存在时不回退上一本书。文档异常提示内容/权限检查，日志不记录正文或 URI。

`ReaderChrome` 只注入无状态 UI：五项底栏复用宿主 50dp 整格组件，标签固定在图标下；
Compose 抽屉经同一三态拖动组件呈现，原生兼容窗口统一默认主题与拉柄，脚本窗口行为保留。
导航、书架、正文、书源、服务和存储仍归原阅读 owner。

2026-11-11 最终阅读定向回归 4 类、32 项，0 失败/错误/跳过，涵盖真实 Room 启动清理后
TXT/EPUB 目录与正文、导入身份隔离、呈现合同及共享弹层退场生命周期。
宿主定向回归 44 类、437 项全部通过；标准 Debug 与同包审计结果统一记录在
[UI 专项本增量](../ui_style_unification/index.md#2026-11-11-媒体抽屉文件显示与文档阅读增量)，
不沿用下文上一轮产物作为本增量证据。设备真实阅读、手势、TalkBack 与 IME 保持 `verification_pending`。
本增量标准 Debug 与 Android/阅读双审计已通过，实际 APK SHA-256 为
`95711bc0d8bd9debdd7cff58f45c70f9c2d4e7be0c5ef4f26d44bdcc0690b3af`；
105 份原始资产字节一致、29 个阅读组件 DEX 定义存在，新增共享 chrome 已打包。

## 2026-11-11 Kiyori 阅读界面重设计

本轮用户明确要求阅读的全部页面、子页面与组件采用 Kiyori 风格，取代下文历史任务的
“保持原版 UI”要求；原版书源、独立数据、正文排版、许可和来源归属继续保留。
宿主只注入纯颜色、Typography、Shapes与同包View主题标识，不在阅读进程初始化宿主运行时 owner。
共享主题、顶底栏、设置行/分组、触控区与字体缩放已实现统一；“我的”“阅读设置”
“界面与交互”“关于阅读”重排，关于页移除上游开发者、隐私协议和产品更新入口，
保留来源、版本、开源许可及诊断。此处的隐私协议入口不等于密码保护等实际隐私功能。
首开欢迎页也移除上游协议与“同意”操作，改为Kiyori阅读说明；备份、目录与显示流程保留。

交付与验证跟随[全应用 UI 专项](../ui_style_unification/index.md)的当前 Goal；
稳定树的相关阅读回归126项全部通过；完整初轮2,824项的唯一失败已在相关回归中修复并验证。
应用回归5,017项零失败/零错误、14跳过；串行标准Debug与同一APK的Android/阅读双审计通过。
新APK摘要为`f909bc90f7c84e73d1a7cb103c26abbc2c0aa01450f6ce1b0e3a21b5da6be4e4`，
105份阅读资产字节一致、29个阅读组件DEX定义通过；详细命令和边界见
[本轮最终验证](../ui_style_unification/01_material_design_plan.md#2026-11-11-阅读重设计与系统栏最终验证)。
源码已随`30c53500edb9e4490176b6f8fd506a766d408eb6`提交推送`origin/main`，候选卫生、链接与
新鲜克隆通过；推送后本地、tracking和远端ref一致。不能沿用下一节旧APK摘要作为新实现验收。
设备安装和真实书源/媒体/系统能力验收不在本轮授权内，继续 `verification_pending`。

## 2026-11-11 完整工作树交付

用户在全应用UI续作中明确授权将此前未提交工作一并提交推送，覆盖下文原先的本地开发边界；
不包括安装、发布或设备修改。阅读启动器移入 `com.kiyori.integration.reading`，
工具与文档仅委托显式Intent；宿主权限设置复用应用根主题和字体偏好。
架构合同登记私有Provider/Activity、两个精确源码owner和主题消费者，
Application的阅读进程初始化/语言隔离经逐行复核后更新摘要；不放宽feature互调。
固定上游来源/资源审计本轮通过，设备验收继续 `verification_pending`。

本轮完整工作树的标准Debug构建成功；当前APK为786,452,275字节，
SHA-256 `7531ac6bede3d1c7620585ee08e3977bd585698f606c9366127c6172efcad4b1`。
阅读资源/DEX组件审计与Android身份、签名V2和16KiB对齐审计对照同一摘要通过。
11类阅读集成边界共33项、0失败、0跳过；本轮未重跑全部原版阅读用例，
下文2,818项隔离回归仍是2026-11-06证据。完整命令与交付范围见
[全应用最终验证](../ui_style_unification/01_material_design_plan.md#2026-11-11-完整工作树最终验证)。

上述实现已随 `79bb92fcc59b9688b0b1d090ff397552f68e2681` 提交推送 `origin/main`；
候选链接与新鲜克隆检查通过，终端固定提交不变。原版逐页、书源与系统能力的现场
对照仍待验证，不把本次Git交付表述为完整阅读移植的现场验收完成。

## 目标与基线

- 在工具箱「影音阅读」加入独立的「阅读」。应用内启动原版 MD3 书架和导航，使用上游真实页面、主题、排版、动效、弹层及功能；不另绘一套相似界面，也不要求先安装另一个应用。
- 唯一上游基线为 [HapeLee/legado-with-MD3@35d013a0](https://github.com/HapeLee/legado-with-MD3/tree/35d013a0803931c333156d847ef1d1f3f324d83f)。选择 `appComic`，保留 `main + comic`，不以缺少本地漫画推理的 `core` 代替。Kiyori 起点为干净 `main@cfdc6b6836396abed7e350204b55a636ac604005`。
- 「文档」以 Office 阅读、编辑和原生画布为主，保留现有文本编辑、保存、导出和恢复。TXT/EPUB 的阅读动作调用同一个 MD3 阅读运行时。只在新链路可用并完成回归后移除被替代的小说阅读路径。
- Android 优先，不改产品包名、版本、target SDK、Office 数据、Kiyori 全局主题、文件与音乐的现有所有者。本任务不提交、推送、安装或发布。

## 源码与功能对应

| 保留的上游行为 | 核心源码或输入 | 端到端验收 |
| --- | --- | --- |
| MD3 书架、首页、发现、订阅、我的、主题与自适应导航 | `ui/main/MainActivity`、`MainNavGraph`、`MainScreen`、`ui/theme`、`res` | 同书架、主题、字号和显示参数下对照原版手机与平板；动态色、系统栏、转场、预测性返回、触控和无障碍逐项比对 |
| 书源、发现、搜书、书籍详情、登录与调试 | `ui/book/source`、`ui/book/search`、`ui/book/explore`、`feature`、`model/analyzeRule`、`modules/rhino` | 导入同一组本地夹具 JSON；对照搜索、详情、目录、正文、换源、源登录、规则异常、脚本和存储边界 |
| 本地书、TXT/EPUB、归档漫画、其他上游支持格式 | `ui/book/import/local`、`ui/association`、`model/localBook/LocalBook`、`modules/book`、`ui/book/read` | TXT 编码与章节规则、EPUB 目录/插图、同名不同 URI、损坏文件、失效 URI、阅读位置、书签、批量导入与离线重启 |
| 正文、菜单、翻页、排版、长书、阅读记录、替换规则 | `ui/book/read`、`model/ReadBook`、`ui/replace`、`ui/book/readRecord` | 原版与嵌入版使用同一书、样式、位置，验证连续翻页、目录、检索、书签、正文选择和排版预设 |
| 漫画、OCR、识别/翻译/重绘 | `ui/book/manga`、`src/comic`、`assets/manga-vision`、ONNX Runtime、ML Kit | 本地和在线漫画逐项跑通；本地识别模型的依赖/打包证据与实际推理结果分别记录 |
| 有声书、视频、系统/HTTP/云端朗读 | `ui/book/audio`、`model/VideoPlay`、`ui/book/readaloud`、`service` | 连续播放、跳章、音频焦点、后台、通知、媒体按钮、耳机切换、与 Kiyori 音乐交替；云端需要配置的项目单列 |
| 缓存、导出、RSS、网络/文件关联、Web 管理、备份 | `ui/book/cache`、`ui/rss`、`ui/association`、`help/storage`、`web`、`modules/web` | 下载断开与恢复、分享、导入/导出备份、恢复前后对比、局域网/WebDAV 按用户动作开启和关闭；无权限时保留可恢复路径 |

## 集成设计

### 源码、构建与 UI

采用同 APK 的 Android 库边界，保留上游 `io.legado.app` 及内部类名、原生 View 和 Compose 页面，复用 `:modules:book`、`:modules:rhino` 与漫画产品输入。Kiyori 只提供入口和平台接线。重写成 Kiyori Compose 页面会丢失导航、渲染和运行时细节；独立 APK 跳转需要安装另一个应用。两条路线均不满足本次范围。

上游干净快照与宿主补丁分开，保存来源提交、许可证、版权、第三方 notice、逐文件摘要和构建输入。Firebase 配置、签名、上游自动安装、调试/发布专用入口不成为 Kiyori 的运行依赖。上游 About、许可证和版本信息继续可见；Kiyori 包的更新交给 Kiyori，不能让上游更新按钮安装另一个应用或覆盖宿主。上游项目更新检查与阅读能力分开核对。

上游使用 `compileSdk 37.1`、Compose `1.13.0-beta01`、Material3 `1.5.0-beta01`；宿主使用 `37.0` 和强制 Compose BOM。先构建原版漫画增强版作为对照；同 APK 对共享 AndroidX 依赖选择单一兼容图，必要时同步 CI SDK 输入，保持 `targetSdk 36`。上游 Jsoup/JsoupXpath 的规则行为要求 `1.16.2`，而宿主为 `1.24.1`；只对读取模块重定位旧 Jsoup 和 Xpath 消费端，保留 Kiyori 现用版本，使用规则夹具验证。Cronet、Media3、ONNX、Web 静态包、原生 ABI 及许可证逐项审计。资源冲突由可复查映射在库边界解决，覆盖 XML、样式继承、`R`、ViewBinding 与动态资源引用，不以宿主同名资源覆盖阅读内容。

### 生命周期、数据与安全

- 以 `:reader` 承载上游 Activity、服务、DI、主题和 WebView，Kiyori 的 Application 在对应进程启动阅读初始化。原名空间和独立 Activity 栈保留上游系统栏、预测返回和媒体生命周期。进程分离不等于 UID 隔离；脚本、URI、文件以及网络的访问必须另行收敛。
- 在 API 28+ 用独立 WebView 数据目录且先于任何 WebView 初始化；清理逻辑只能访问该目录。API 26–27 需用 [AndroidX ProcessGlobalConfig](https://developer.android.com/reference/androidx/webkit/ProcessGlobalConfig) 查询设备 WebView 是否支持目录后缀；没有隔离能力的实现不能打开共享目录，兼容性仍需现场验证。
- 阅读的 Room、设置、书架、进度、缓存、媒体通知、备份路径和 Keystore 别名由阅读持有。检查所有 `appCtx`、Activity/Application context、默认偏好与 DataStore 落点；避免同名文件或覆盖。双入口不得各写一份阅读进度，不自动读取旧独立 Legado 的数据。旧文档原始文件、草稿、最近列表和现有设置按原策略保留，不能把不兼容的字符坐标直接当作 MD3 章节坐标。
- 固定版本 `RhinoClassShutter` 是 Java 类拒绝列表，`JsExtensions.getFile` 使用 external cache 父目录和字符串前缀；直接共享宿主环境会扩大书源脚本的访问面。嵌入版本限制脚本为经过审计的 Java 兼容 API，限定脚本文件到阅读专用根目录、按路径段比较规范路径；审计归档、WebView JS 桥、下载、IPC、Provider、URI 及网络入口。禁止让书源访问 Kiyori 类型、数据库、凭据、Shell 或任意应用内文件。对已知合法书源和恶意夹具分别验证；如果兼容 API 需要更强隔离，将规则执行移到隔离服务并通过白名单能力代理，不能用普通进程隔离宣称安全。
- 首次启动与网络行为核对 `DefaultData`、统计、自动更新、开机/前台服务、导出组件和局域网绑定。上游隐私和内容协议说明应匹配嵌入行为，不继承上游分析账号；仅经用户显式导入书源、书籍或开启相应服务访问关联数据。

### 「文档」交接协议

- 工具箱和可用快捷入口启动 MD3 书架；从「文档」只在 TXT/EPUB 阅读动作打开书籍正文，Back 回到原文档及编辑/预览会话，不绕经 MD3 书架。其它格式仍在文档内处理。
- SAF 文件优先使用原稳定 `content://` 标识及已有只读授权；普通文件和明确打开的草稿快照使用窄范围只读 Provider。不要用工作台一次性 `.snapshot` 文件名猜格式，不传真实内部绝对路径。要求文件名、MIME、来源及修订身份明确，拒绝未授权 URI、越界、丢失或变动的输入。编辑中的 TXT 用用户选择的保存版本；进入阅读前不得丢弃、自动写回或外发未保存文本。
- 使用上游 `ReadBookInitRequest` 的非书架阅读和 `BookType.notShelf`，复用同一 Book 主键及 MD3 进度。上游 `LocalBook.importFile` 会插入或刷新书架书并清理目录，不能原样作为文档“阅读”动作；建立独立的调用入口复用解析和上游加入书架动作，先查已存记录以避免重置进度或创建重复条目。显式导入后仍由 MD3 统一维护；阅读方不能改源文件。
- 已保存文档的 URI 身份跨修订稳定，Provider 同时提供真实文件名、大小与 `lastModified`，让原版 `Book.isLocalModified` 可以触发目录刷新。可恢复的草稿快照与原文件使用不同身份；读草稿前明确选择，阅读不会把草稿当成已保存文件。打开命令由文档工作台消费一次，返回或重组不再次触发。

## 执行顺序与验收门槛

1. 锁定干净源码，完成静态来源与功能清单、冲突量化，建立原版 `:app:assembleAppComicDebug` 基准。
2. 物化上游模块，先编译原版源；保留上游 UI 资源与 Kotlin/Java 文件，逐个审查宿主补丁。核对依赖与 Manifest 后，执行 Kiyori APK 构建；风险未关闭前不暴露生产工具入口。
3. 接通工具箱、导航和文档交接，回归 Office、文件、媒体及宿主启动。检查同包、无第二图标、无外部安装要求及未改变的稳定标识；同时验证脚本、WebView、Provider 和权限的负向样本。
4. 同设备并行比较原版与内置版。记录固定源提交、APK 摘要、主题、语言、尺寸和样本，每行功能矩阵单独标记证据。静态、构建、设备和第三方服务分开；缺少现场验收保持 `verification_pending`。

验收优先复用固定上游的适配导航、书架冲突、阅读与朗读、WebView、漫画分区/排版和 OCR 测试；本机源树有 447 份 JVM 测试源码、15 份 Android 测试源码。上述数量是源文件清点，不代表已执行测试。宿主单独覆盖同包冷启动、文档只读跨进程和回退、权限拒绝、两个阅读入口与进度归一，以及 Office 和媒体回归。

回滚单位为阅读模块、平台适配、宿主路由和编译输入的一组差异；保留基线 Office 和文档数据，回滚时不删除已写入的阅读数据。候选 APK 与现场验收分别记录。

## 当前实现与复现

### 2026-11-05 续接执行计划

正式 Goal 已建立，验收范围仍为固定 `appComic` 的全部 UI 和功能，不把独立 AAR 当作移植完成。
当前阶段：把已验证探针物化为正式 `libraries/reader` 源码，接入 `:reader`、`:reader:book`、
`:reader:rhino`；生产构建不读取 `work/`、探针 init 脚本或本机上游 checkout。

| 阶段 | 影响范围、依赖和风险 | 完成信号 | 状态 |
| --- | --- | --- | --- |
| 恢复与差距核对 | 原有脏树、固定来源、文档交接、两处强制 BOM | 实际源码与记录一致，保留全部既有修改 | 已核对 |
| 正式模块 | 原版 main/comic/book/rhino/web、资源映射、许可证、旧 Jsoup、共享依赖与 SDK 37.1 | 无临时工程依赖；定向测试、主包链接和 APK 内容审计通过 | 已合包并审计 |
| 生命周期和权限边界 | 阅读进程初始化、语言、路径/WebView、脚本、Provider、通知与媒体 | 正反样本通过；宿主 owner 不被复制或误用 | 本地边界已验证，系统生命周期待现场 |
| 双入口 | 工具箱分类、搜索/快捷项；文档 TXT/EPUB 与草稿选择 | 同一上游阅读器和主键，来源返回及会话保留 | 已接线；宿主定向回归通过，现场待验证 |
| 全功能对账 | 本文功能矩阵的全部原版页面、服务、模型及外部互操作 | 每项有源文件/打包/测试或现场证据，不以占位代替 | 固定来源和实包已核对，逐项设备对照待执行 |
| 最终验证 | 串行 assembleDebug、真实 APK、文档检查与最终差异 | 构建证据完整；缺少设备证据保持 verification_pending | 集成候选已生成，现场待验证 |

只改阅读移植与必要宿主接缝，不改版本/targetSdk、不提交推送、不安装或改变设备。
回滚单位为上述模块和接缝；不删除已有文档、阅读数据或任何前阶段恢复记录。

### 正式集成验证（2026-11-05）

正式源码位于 `libraries/reader`，根 `settings.gradle.kts` 已注册三个模块。
`ReaderLauncher` 接通工具箱和文档双入口；宿主 Application 按精确 `:reader` 进程分流，
原版 Activity、服务、书架、正文、主题与漫画引擎直接参与编译。
来源清点确认保留 3,332 个原始输入，唯一排除项为上游 Firebase 统计初始化；
原版 105 个 assets、UI 资源值及 23 个业务组件均有源码保留审计。

| 检查 | 本轮结果和证据 | 边界 |
| --- | --- | --- |
| 文档、工具箱宿主回归 | `work/legado-reader-host-regression-20.log` 成功；90 项测试、0 失败 | JVM / Robolectric，含文档工作区既有 69 项，不是设备返回栈验收 |
| 阅读运行时与外部输入 | `work/legado-reader-boundary-regression-21.log` 成功；19 项测试、0 失败 | 覆盖脚本、Context、导入、快捷入口、临时书籍、Markdown、原始文件路径与 ZIP；不代表任意书源均兼容 |
| 依赖重定位 | buildSrc 的 Markdown 2 项、Jsoup 1 项通过 | 实际宿主依赖运行和打包仍需主 APK 检查 |
| 正式准备 | `check_formal_readiness.py --repository . --require-main` 及其 19 项单元测试通过 | 检查源码合同与已跟踪文件，不代表未提交目录已形成可复现候选提交 |
| 首次主包尝试 | `work/legado-reader-integrated-debug-22.log` 因固定 MNN 归档下载中断失败 | 先前 `19:43` 的 APK 为未包含阅读模块的基线；后续集成结果见下方 |
| Android 26–32 特效兼容 | 测试保留；Robolectric 平台包首次下载发生 `Premature EOF`，正在校验获取 | 尚未执行通过，不能当成代码断言通过或设备兼容通过 |

本轮修正了外部文件原始路径在 URI 转换前丢失校验语义的风险，并将 ZIP 备份解压的
字符串前缀检查改为复用逐段路径边界，防止同名前缀兄弟目录和链接逃逸。
不改变原版备份内容、页面或导入交互。

### 集成回归续接（本机观察 2026-11-06）

Goal 继续沿用完整 `appComic` 的同 APK 移植目标。下一验收顺序为：完整阅读回归、
标准主包构建、实际 APK 内容与身份审计、功能矩阵逐项现场对照。
未授权安装或设备变更，设备验收不能被本地检查替代。

- `source-audit-23` 确认 3,332 个原始输入、105 个 assets、23 个原始组件和原 UI 资源值保留。
- 全量回归首次运行暴露上游测试仅注入 Splitties Context，未安装内嵌阅读 Context。
  测试专用 `ReaderRobolectricTestRunner` 在每个用例前安装阅读 Context，保留原测试主体和断言；
  不给生产初始化增加回退，不启动真实网络、DI 或后台服务。
- 上游循环脚本测试改用脚本数组记录输出，保留原循环结果断言并增加输出断言；
  不因测试而开放已受限的 `System.out`。
- `work/legado-reader-fixture-regression-27.log`：7 套、29 项、0 失败、0 跳过。
  覆盖脚本循环、阅读样式转移、文档主键/进度、来源验证、气泡、Web 管理和旧 Android 特效检查。
- 新增真实 EPUB URI 夹具，调用原版 EPUB 引擎核对元数据、目录、正文和同一书籍身份；
  与原版 JVM/Robolectric 测试一起执行时暴露测试宿主缺项；补齐 Manifest 和文件描述符夹具后的证据见下方。
- `integrated-debug-22` 实际因 MNN 官方固定归档下载中断而失败，不能用旧 APK 交付。
  完整归档已从同一 GitHub 提交获取，8,314 个缓存源码文件逐项一致。
  `libraries/mnn/CMakeLists.txt` 为原提交增加归档摘要，防止 CMake 因缺少摘要删除完整缓存重新下载；
  不改变 MNN 版本、源码、编译选项或产品能力。证据为 `work/legado-reader-mnn-archive-proof-26.json`。

### 当前收尾计划（2026-11-06）

以本专项的功能矩阵验收完整移植。正式模块和双入口已经接入，先关闭本地剩余项，再交付同设备对照所需的两个 APK。

1. 以固定原版 `testAppComicDebugUnitTest` 对照仍有失败的阅读用例。固定上游与嵌入版用例各自运行，核对相同断言的结果；不把偶发通过当作已修复。
2. 补齐外部文件扩展名匹配和三星 S Pen 映射，保留只读 URI 边界和唯一 Launcher。用合并资源测试覆盖识别与拒绝路径，再检查实际 APK Manifest。
3. 串行完成标准 Debug 构建，使用源码和 Android APK 审计核对同一份 SHA-256。运行文档检查、审阅最终差异并记录能复现的命令。
4. 现场先验收冷启动、文档返回与进度，再逐项验证书源、漫画 OCR/重绘、媒体、备份、WebDAV 与系统入口；使用相同样本、显示配置及固定原版。系统与第三方接口单列。当前没有设备安装、升级或服务变更授权。

已观察到的阶段证据：

- `integrated-debug-32` 首次产出包含阅读的 Debug APK，随包原版资产和组件 DEX 定义、宿主身份、签名与 16 KiB 对齐已审计。该包早于气泡设置和本轮 Manifest 修改。
- `upstream-regression-37` 的嵌入版全量测试为 2,814 项，6 失败、1 跳过。随后相同六组用例的定向复跑 `targeted-six-38` 为 12 项、2 失败；长按和菜单高度持续失败，朗读切书、两个返回手势和栏位布局本次通过。
- `source-audit-41` 复核 3,332 个固定输入、105 个资产和 23 个原版组件，另有 39 份原版 Markdown 逐字节一致。

### 2026-11-06 首份集成候选

标准构建 `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，证据为 `work/legado-reader-integrated-debug-45.log`。
固定副本 `work/deliverables/Kiyori-0.1.0-legado-md3-20261106-b529d129.apk` 为 778,423,410 字节，
SHA-256 为 `b529d12967d54835aaa4dc15e61e8842a66f3fea817b928a449914b786207a83`。
校验确认包身份 `com.kiyori / 0.1.0 / 1`、minSdk 26、targetSdk 36、arm64-v8a、单 Launcher、V2 签名与 16 KiB 对齐。
两份 APK 审计的摘要一致（`final-integration-47.json`、`final-android-48.json`）。
包内 105 个原始资产逐字节一致；19 个关键实现类和全部 29 个阅读组件存在实际 DEX 定义。

二进制 Manifest 核对了 29 个阅读组件的进程与导出策略、私有文档 Provider、S Pen 映射及新旧文件后缀过滤，
证据为 `work/legado-reader-final-manifest-49.json`。这是编译产物证据；
多点文件名的系统选择器、真实跨应用只读授权和 Air Actions 仍需对应设备验证。

固定原版 `original-isolated-six-43` 使用每类独立 JVM、串行执行，同样六类共 12 项、0 失败。
嵌入版全量共享 JVM 的失败与上游预先记录的调度污染一致，恢复了固定上游的
`forkEvery = 1` 和 `maxParallelForks = 1`，生产阅读代码不因此改动。
最终嵌入版隔离回归 `embedded-isolated-46`：8 类、22 项、0 失败、0 跳过，
包括此前失败的六类和 API 30/35 的外部文件、S Pen 元数据、URI 只读与快捷动作测试。
早期共享 JVM 全量结果仅为历史证据；本轮没有在逐类隔离模式下重跑全量，
共享跑法中另有一项 core 专用断言按 `appComic` 产品条件跳过。

### 隔离全量回归（2026-11-06）

`gradlew.bat :reader:testDebugUnitTest --no-daemon --console=plain --offline` 在每类独立 JVM、
串行执行的配置下成功。根据本轮的 462 份 JUnit XML，2,818 项中 2,817 项通过、0 失败、
1 项跳过；六项历史失败全部通过。唯一跳过为 core 产品不含本地模型的断言，
本候选为带本地模型的 `appComic`。结果见 `work/legado-reader-full-isolated-50-summary.json`，
完整日志为 `work/legado-reader-full-isolated-50.log`。
回归使用启动时已经编译的候选；后续 About 版本修正由下述新包编译和实包检查覆盖。

### 2026-11-06 当前 Debug 候选

全量回归结束后串行运行标准 `gradlew.bat :app:assembleDebug --no-daemon --console=plain`，
构建成功，日志为 `work/legado-reader-integrated-debug-52.log`。
当前固定副本 `work/deliverables/Kiyori-0.1.0-legado-md3-20261106-88bb9633.apk` 为 780,179,276 字节，
SHA-256 为 `88bb96336acee788e53fadc486ff52eaea16a164afe2be6fc48282b7e18d7326`，供后续同设备对照。

- `final-about-59.json`：反汇编确认 Material 与 Miuix 的 About 方法都取 `3.26.23_debug`，不再读取宿主包版本。
- `final-integration-59.json`、`final-android-59.json`：摘要均与交付副本一致；确认 105 个原版资产逐字节一致、29 个阅读组件存在实际 DEX 定义，以及 `com.kiyori / 0.1.0 / 1`、minSdk 26、targetSdk 36、arm64-v8a、V2 签名和 16 KiB 对齐。
- `final-manifest-59.json`：单 Launcher、私有文档 Provider、S Pen 映射、阅读组件及文件后缀过滤策略复核通过。

上述证据为 JVM、构建及实包审计；完整复刻仍须通过下列现场验收。

### 现场验收顺序

现场优先核对以下路径，再按本文功能矩阵扩展：

1. 记录设备、Android 版本、屏幕尺寸、主题和两个 APK 摘要。确认工具箱入口冷启动进入书架，并能返回原工具箱。
2. 从文档用同一份 TXT 和 EPUB 进入正文；TXT 有未保存改动时分别选择原文与当前编辑内容，返回核对原文件、编辑会话与阅读进度。
3. 对照同一份书源、漫画和有声样本，逐项确认排版、OCR/重绘、连续朗读、通知和音频焦点。
4. 检查系统打开方式、分享、数据 Provider、备份恢复、WebDAV、快捷方式及适配设备的 S Pen；覆盖升级单独记录。

当前交付为本地候选，没有安装、覆盖升级或实机对照结果；完整复刻保持 `verification_pending`。

### 同设备对照准备（2026-11-06）

重新计算了原版和集成版 APK 的 SHA-256，均与上文一致。
本地 `work/deliverables/legado-md3-device-fixtures/` 已准备三个无个人数据的样本：
带独立章节和续读标记的 UTF-8 TXT、仓库已有的双锚点 EPUB3，以及双页 CBZ。
同目录的 `SHA256SUMS` 固定样本；`现场对照.md` 记录两个 APK、设备配置及七条首轮验收用例。
仅检查了样本摘要、文本标记与 EPUB/CBZ 归档结构；原版和集成版在设备上的结果均未采集。

对照两个 APK 的二进制 Manifest：原版为 `io.legado.kazusa.debug / 3.26.23_debug`，
集成候选为 `com.kiyori / 0.1.0`；两包的包名、Provider authority 和自定义权限声明均不重叠，
可作为同设备对照的静态证据，未执行实际安装。

固定上游源码版本为 `3.26.23`，原版 Debug 的「关于」通过包信息显示 `3.26.23_debug`。
集成源码的两种 About 界面按构建类型取该阅读版本，Debug 保留 `_debug`；
`audit_integration.py` 对照固定 Git 提交的 `app/version.properties` 验证基础版本。
这项变更已进入当前固定候选，不改变 Kiyori 包版本或更新方式。

### 历史探针证据

以下记录描述正式模块接入前的逐阶段观察；其中“尚未接宿主”等表述以记录阶段为准，
当前接线和验证状态以上表为准，不能把独立 AAR 或旧基线 APK 当作正式集成产物。

2026-11-05 已实现固定源码提取、资源名改写与独立 Android 库编译工程的生成。三个脚本属于宿主工具；`work` 中的暂存工程没有被 Kiyori 的 Gradle `settings` 引入。编译探针将上游实际 `main + comic` 作为库输入，组件限制在 `:reader`、不注册外部 Intent 或 Launcher、不引入上游统计配置。探针内的 `LocalBook.openDocumentForReading` 使用同一书籍主键并区分非书架记录，`DocumentReadActivity` 按只读授权将其交给原版 `MainActivity`，保持调用者任务栈；两者尚未接宿主调用，任务栈行为仍需现场核对。

```powershell
.\.venv\Scripts\python.exe -B tools/legado_md3/audit_upstream.py --source D:\10_Project\legado-with-MD3 --extract work/legado-md3-import-35d013a0
.\.venv\Scripts\python.exe -B tools/legado_md3/prepare_resources.py --source work/legado-md3-import-35d013a0 --target work/legado-md3-overlay-35d013a0
.\.venv\Scripts\python.exe -B tools/legado_md3/prepare_library_probe.py --upstream D:\10_Project\legado-with-MD3 --source work/legado-md3-import-35d013a0 --target work/legado-md3-library-35d013a0
```

三个输出路径必须不存在；源码输入按 Git 对象和字节摘要检查，不从本地工作区复制文件。资源层对 56 个上游资源改名，保留内容；另修正上游 `styles.xml` 一处非 XML 注释，使 AAPT2 可直接编译。基线导入 3,333 个 Git blob、50,307,483 字节，源资源改写共 232 个文件。Android Build Tools 37.0.0 的 `aapt2 compile` 对改写后的 `app/src/main/res` 通过；这项检查未链接宿主资源，也未编译、安装或启动 MD3。

`tools/legado_md3/tests/ScriptFilesTest.kt` 的 18 个 JVM 路径用例通过，覆盖合法相对路径、非绝对路径、转义控制字符、`..` 和指向同名前缀兄弟目录的 junction（包括还未创建的目标文件）。探针中书源文件读写使用阅读专用缓存，归档使用同一逐级路径校验，Rhino 添加宿主包拒绝规则。尚未运行 Android 文件服务、恶意书源/WebView、网络代理和归档端到端用例；这些是发布入口前的验收项。

独立启动探针增加了 `LegadoReaderRuntime`、`ReaderContext` 和 `ReaderWebView`。宿主应只从 `:reader` 初始化，先配置 WebView，再建立阅读自己的路径、偏好和数据库，随后执行原版设置、主题、DI 和 Rhino 初始化。150 个使用上游进程 Context 的源码文件被接到阅读存储；基础 Activity、Service 以及使用真实 Application 路径的已知漫画与 TTS 位置也已改写。实际 Android 路径和生命周期仍待验证；原版使用系统级应用语言接口、隐式网络初始化、脚本 Java 桥和对外文件能力还需适配或审计，不能把这个 Context 当作安全边界。

`ReaderContext` 和 `ReaderWebView` 用 Kotlin 2.4.21、SDK 37.1 与 WebKit 1.17.0 单独编译通过。JVM 文件测试确认只清理阅读目录，保留宿主 Cookie 和阅读 WebView 进程锁，处理不存在的目录并阻止链接逃逸；不代表 Android WebView Provider 兼容性或浏览器登录功能已验收。

上游原始 Wrapper 的 Gradle 9.8.0 首次下载摘要与官方不符，第二次直连下载超时；保留校验。用本机 Gradle 9.8.2、JDK 21 和独立 SDK 37.1 视图运行 `:app:assembleAppComicDebug`，采用 12 GiB Gradle JVM 进程内 Kotlin 编译，`BUILD SUCCESSFUL`。对照 APK 位于 `work/legado-md3-baseline-35d013a0/source/app/build/outputs/apk/appComic/debug/app-app-comic-debug.apk`，SHA-256 `FFF9D24BD874B1B1AA0E40637F9C09A585C67D599F936A437F5D7900F09C66AB`。v2 签名和包内五个漫画模型与许可资产通过校验；未运行真机。此记录属于兼容构建，与原版 Wrapper 分开记证。

首版 Android 库探针移除不能从 AAR 继承的应用级 R8 全局选项，保留阅读反射、脚本和 JNI 所需的规则；`:app:assembleDebug` 成功，AAR 位于 `work/legado-md3-library-35d013a0-v5/app/build/outputs/aar/app-debug.aar`，SHA-256 `5B8DD461ABF07C0A6012EFC253135FD83EC63766923B83ED0DDD955ADBF3AD74`。已核对原版书架、文档交接类、漫画引擎、原模型和 25 个私有组件。该 AAR 早于运行时隔离改动，不能作为 Kiyori 主 APK 或可运行的产品交付。

加入运行时隔离的库探针同样完成 `:app:assembleDebug`。AAR 位于 `work/legado-md3-library-35d013a0-v7/app/build/outputs/aar/app-debug.aar`，SHA-256 `837FD3C31AAE91CC6FF10BD171A725240C5463850BF0D231CD1C82EB5F85514A`；复核了启动、存储、WebView、文档交接类、25 个私有组件和原模型。尚未与宿主链接或启动。

静态比较实际引用的 Gradle 别名，发现 37 个直接依赖坐标重合，19 个声明不同（包含由 BOM 决定的坐标）。合并前须检查 Compose/Material3、Jsoup/JsoupXpath、ONNX、Media3、WebKit、DataStore 和 OkHttp 的实际解析结果；Kiyori 已用 ONNX `1.31.1`，上游 comic 使用 `1.28.0`，因此保留模型文件不等于本地推理兼容。静态别名交集不代表运行时依赖图已核对。

临时 composite 实测 Gradle 拒绝在同一构建混用上游 AGP `9.4.1` 和宿主 AGP `9.5.0`。使用 `prepare_library_probe.py --host-toolchain` 生成统一工具链的探针；`KIYORI_LEGADO_PROBE` 指向其绝对路径，用 `gradlew.bat :app:dependencies --configuration debugRuntimeClasspath --no-daemon --console=plain --offline --no-configuration-cache -I tools/legado_md3/host_graph.init.gradle` 解析合并图，宿主构建文件不变。

统一 AGP/Kotlin 后复现实测：宿主 BOM 把阅读 Compose `1.13.0-beta01` 降到 `1.12.1`、Material3 `1.5.0-beta01` 降到 `1.4.0`；同时统一 ONNX `1.31.1`、WebKit `1.18.0`、Media3 `1.11.1` 和 Jsoup `1.24.1`。离线报告仍有 66 条标记 `FAILED` 的依赖行（含重复），不能视为图已通过。原版 Foundation AAR 元数据明确要求 `minCompileSdk=37` 和 `minCompileMinorSdk=1`。

Jsoup 隔离可通过暂存脚本的 `--relocate-jsoup JAVA ASM_CLASSPATH JSOUP_JAR XPATH_JAR` 重现。工具核对 Jsoup `1.16.2` 与 JsoupXpath `2.5.5` 的输入摘要、迁移类引用并保留许可；仅修改阅读原生源引用，通过 Rhino 类加载器将书源原有 `org.jsoup` 解析到阅读版本。JVM 验证两版 Jsoup 共存、XPath 使用阅读类型、原有 JS 类名返回阅读版文档。宿主工具链探针的 `:modules:rhino:compileDebugKotlin --offline` 通过；Android 合并、反射和既有书源仍待验证。

Kiyori 基线 Debug（2026-11-05）：`gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功。实际 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`（735,482,094 字节，SHA-256 `F8183F0132488C0DC0F2E35925512E54B8F9F70D93B1B5D322552F20BFFA827A`）；`com.kiyori / 1 / 0.1.0`，minSdk 26、targetSdk 36，v2 签名和 16 KiB 对齐通过。此包验证 Kiyori 基线，未包含 MD3 阅读。
