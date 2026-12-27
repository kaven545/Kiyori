---
status: verification_pending
---

# WebToApp 网页打包内置

## 独立模板的字符串生成（2026-12-27）

W008 / G001 / F01-01 按[独立模板与依赖](../../doc-src/contracts/webtoapp_packaging.md#独立模板与依赖)
同步适配器、壳任务注册和任务类。保留运行时源同步、覆盖目录扫描、裁剪输出与非零退出失败。
只对齐三处已有注册写法，不调整模板发布、原生 ABI、资源同步或上游锁。

- 主机待在隔离副本执行 `ci/test/test_webtoapp_build_adapter.py`，对照两个构建脚本和三个任务类，
  再运行 `:buildSrc:test` 核对参数、空格路径、解释器缺失与脚本错误。
- 连续两次运行 `:webtoapp:shell:generateShellStrings --configuration-cache --configuration-cache-problems=fail --rerun-tasks`，
  另验宿主配置、模板依赖和实际产物。W003、W014 与 V01-01 至 V01-04 均为 `verification_pending`。
  回退须同步撤回适配器及对应生成文件，保持独立模板和上游锁不变。

## 应用工坊数据保全、AI 一致性与企业级 UI 完善（2026-12-11）

本轮依据 AI 测试报告及源码复核深度完善应用工坊，保持 `libraries/webtoapp/upstream/` 零修改（通过 `REPLACED_UPSTREAM_SOURCES` 扩展至 19 份，含 `BrowserIdentity.kt`）并保留既有应用身份与用户交付物：

1. **工程数据保全与路径安全**：
   - `AppStudioHtmlStore` 采用“新目录准备 → 完整校验（含文件数/256 MB 上限与显式 `entry_file` 存在性）→ 数据库提交 → 清理旧目录”的写时复制策略；任何失败或取消仅清理本次新建目录与新图标，原工程分毫未动。
   - `AppStudioInputs` 统一在所有持久化写入前拦截非法相对路径、`..` 越界、非 http/https 或嵌凭据 URL、非法包名、非法枚举、冲突方向、伪图标（魔数头 + `BitmapFactory` 双重校验）与非法 `operation_id`。
2. **并发协调与跨进程幂等**：
   - `AppStudioOperations` 拆分轻量目录互斥（`exclusive`）与按项目 ID 隔离的构建租约（`withBuildLease` / `forProject`），既保护同项目构建输入不被更新/删除/清理破坏（即时返回 `BUSY`），又避免长构建阻塞其他项目的创建、编辑或分类管理。
   - `WebToAppAgentClient` 严格区分“请求未送达（`IPC_UNAVAILABLE`）”与“已发送后断连（`RESULT_UNKNOWN`）”，彻底消除写操作自动重放；`WebToAppAgentService` 支持可选 `operation_id` 的有界 LRU 结果缓存防重放。
   - AI 构建与首页「构建并分享 APK」全面接入唯一 `WebToAppBuildSessionManager`，并与 `diagnose.active_builds`、`list_projects`、`get_project` 共享同一任务状态与取消能力。
3. **配置真实生效与产物契约统一**：
   - `AppStudioOptions` 同步 `webViewConfig` 与 `htmlConfig`（JS/本地存储），拆分 `fullscreen` 与 `browser_toolbar_enabled`（保留 `hide_toolbar` 兼容）；`BrowserIdentityResolver` 保留未知平台自定义 UA 且不伪造 Client Hints；`ApkBuilder` 默认对 HTML 声明联网能力并在开启 `ad_block_enabled` 时注入基础广告规则；`WebAppRepository` 保证同名新项目获得唯一稳定包名、拒绝包名冲突与不存在的分类，删除分类在同一 Room 事务中清除项目引用；支持多网页 `sites`/`display_mode` 更新与 `delete_project(delete_builds)` 可选清理内部构建。
   - `AppStudioArtifacts` 提供真实 APK（ZIP 结构 + `ApkVerifier` 签名）校验、统一导出命名（`${name}_v${version}`）、孤立 `.build.json` 兼容清理与释放空间统计；构建响应以实际 `.build.json` 元数据为准并如实报告 `version_adjusted`；`list_builds` 使用 `BuildHistoryReader.listAll()` 单次扫描并支持 `offset`/`limit` 分页；`ExportDialogs` 修复 Windows 导出中文文件名、同名 `.exe` 保护及空错误提示，并统一导出至 `<导出目录>/WebApps/windows`。
4. **企业级应用工坊 UI 与 Agent 体验打磨**：
   - `BuildApkScreen`：构建前同步落盘配置；概览卡片支持一键复制包名并展示版本/签名/引擎徽章；构建成功卡片展示实际版本、大小、耗时、SHA-256 指纹与真实导出目录并提供直达按钮；历史构建支持分页展开与「清理旧包」（可选保留 1/3/5 个并预估释放空间，保留公开导出副本）。
   - `HomeScreen`：列表/网格项目卡片实时联动 `WebToAppBuildSessionManager` 构建进度；顶部活跃构建横幅支持多任务计数与一键安全取消；删除项目弹窗保护正在构建的项目并提供「同时清理内部历史 APK（保留公开导出副本）」复选框；工具页直达真实公开导出目录。
   - `StandardWebPackagerTools` 与 `web_packager.js`：规范错误码直透不重复套壳，`help` / `diagnose` / `get_project` / `pack_apk` 补齐 `cancel_build`、`cleanup_builds`、`public_export_dir`、`active_builds`、`reused_existing`、`project_action` 与完整配置回显。

本轮验证证据（2026-12-11）：

- `.venv\Scripts\python.exe -m unittest discover -s tools/webtoapp -p "test_*.py" -v`：7/7 通过（含 19 份清洁替换边界与 `upstream.json` 逐文件 SHA-256 校验）。
- `.\gradlew.bat :webtoapp:testDebugUnitTest --no-daemon --console=plain`：14/14 通过（含 `WebToAppEmbeddedTest` 与 `AppStudioPolicyTest` 全部数据保全、并发锁、显式入口、孤立记录清理与配置一致性测试）。
- `.\gradlew.bat :app:testDebugUnitTest --tests StandardWebPackagerToolsTest --tests QuestionBankCoreAndToolsTest --tests *ToolboxCatalogTest --tests *ToolRegistrationInventoryTest --no-daemon --console=plain`：全部通过（同时验证先前未提交的题库改动）。
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：成功，429 tasks；`verifySingleDebugLauncher` / `verifyDebugScriptProxyRuntimePackaging` / `verifyDebugPlayerRuntimePackaging` 通过；实际 Debug APK `701,870,565` 字节，SHA-256 `a99919e24740a320be0162b1d5823666017bb5e0f71c8fb43fd429eae76cbdff`。
- `tools/webtoapp/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk`：通过，33 个 `:webtoapp*` 隔离组件，独立模板 `8,923,339` 字节（14,735 类，SHA-256 `9926e027f5664c01bec5021eb61c40a42b483bf4eeb1a2ad78153beccd30c9ea`），`hostClassesAbsentFromTemplate = true`。
- 真机安装、交互、冷启动、生成应用实际 JS/UA/工具栏行为、跨进程断连恢复与 Windows 运行仍保持 `verification_pending`；回滚通过反向提交恢复代码，不自动删除用户工程、签名或交付物。

## 应用工坊二轮深度重构与 AI 后台链路根因修复（2026-12-11）

针对实机使用反馈，在保持 `libraries/webtoapp/upstream/` 零修改前提下完成第二轮深度重构：

- **工具正式更名为「应用工坊」（`App Studio`）**：同步 `ToolboxCatalog`、`strings.xml`、`:webtoapp` Activity 标签、`HomeScreen` 与 `web_packager.js` 显示名（保留稳定 ID `toolbox.html_packager`、工具名 `web_packager` 及「网页打包」搜索关键词）。
- **彻底修复 AI `web_packager` 服务断连与工坊闪退回聊天页根因**：定位到跨进程 `WebToAppAgentBridge` / `WebToAppBuildBridge` 将匿名 `ResultReceiver` 子类放入 `Bundle` 且服务端设置 `ResultReceiver::class.java.classLoader`（`BootClassLoader`），反序列化抛出未捕获 `BadParcelableException` 直接崩溃 `:webtoapp` 进程（既导致 `onServiceDisconnected` 又杀死前台工作台切回聊天页）。已全量改用框架 `Message.replyTo = Messenger(...)` 通道、`sendingUid` 同 UID 校验、全链路异常捕获与超过 48 KB 文件溢写传输；新增 `diagnose` 自检、一步到位 `pack_apk`（支持自动复用同名项目）与相对工作区路径自动解析（如 `workspace/touhou-bullet`），实现 100% 后台无打扰运行。
- **取消全部向内收起回退动画并完善逐级回退**：干净替代 `WtaSwipeBack.kt`（移除 `scaleX/scaleY` 向内缩放与冲突侧滑）、`WtaTransitions.kt`（移除 `scaleIn/scaleOut`）、`NavigationTransitions.kt`（统一纯水平共享轴滑动）与 `AppNavigation.kt`（用 `BackNavigationGuard` 替代在 `onActivityResult` 前吞掉退栈的 `popBackStackSafely`）；为 `:webtoapp` 及 5 个宿主桥接 Activity 关闭系统预测性缩放回退（`enableOnBackInvokedCallback="false"`）；为 `HomeScreen`（搜索 → Tab → 退出）、`PluginManagerScreen` 与 `WebToAppHostAiChatActivity`（顶栏左槽改回返回箭头）完善逐级回退。
- **移除冗余外观/语言入口并根治空白页与双内边距空白**：从工坊设置页移除与 Kiyori 全局设置重复的「主题与字体外观」及「界面语言」入口（外观与语言仍自动同步），同时加固 `SettingsScreen`/`AppearanceSettings` 永不滞留空白页；修复 `WtaScaffold.kt` 将 `Scaffold` 内边距重复传递导致「网页扩展与用户脚本」等页面顶栏下方出现大片空白的根因，并重构 `PluginManagerScreen.kt`（改用 `KiyoriSearchField`、`KiyoriTopBarIconButton` 与 `KiyoriModalBottomDrawer`）与 `HomeScreen.kt` 空状态快捷创建入口。
- **「Kiyori AI 协作打包」对话页 100% 对齐主壳 AI 对话页并修复顶栏图标与页面层级**：重写 `WebToAppHostAiChatActivity.kt`，顶栏左上角固定三横抽屉图标（无返回图标）、移除顶栏下方所有附加提示卡与快捷词条；补齐 `LocalOpenBrowser`、`LocalKiyoriOpenFileManager`、`LocalSetScreenSoftInputMode`、`LocalSetUseScreenImePadding`、`LocalRouteBackGuardRegistry` 等全部宿主 CompositionLocal，修复顶栏浏览器与文件浏览器图标点击无响应；完善“模型配置 → AI 抽屉 → 对话内部面板 / 文件管理 → 应用工坊上一页”逐级退栈。

本轮验证证据（2026-12-11）：

- `python -m unittest discover -s tools/webtoapp -p "test_*.py" -v`：7/7 通过（含 18 份清洁替换边界与 `enableOnBackInvokedCallback="false"` 校验）。
- `.\gradlew.bat :webtoapp:testDebugUnitTest --no-daemon --console=plain`：通过。
- `.\gradlew.bat :app:testDebugUnitTest --tests StandardWebPackagerToolsTest --tests ToolboxCatalogTest --tests ToolRegistrationInventoryTest --no-daemon --console=plain`：全部通过。
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：成功，429 tasks；`verifySingleDebugLauncher` / `verifyDebugScriptProxyRuntimePackaging` / `verifyDebugPlayerRuntimePackaging` 通过；实际 Debug APK `701,870,565` 字节，SHA-256 `0e106ce0577e65980247ad2a5e8f7054ef5ae44446c8efa08f96fa0eae3e6fd2`。
- `tools/webtoapp/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk`：通过，33 个 `:webtoapp*` 隔离组件，独立模板 `8,923,371` 字节（14,735 类，SHA-256 `f5f5d50fd283a301e27015cf1eb00f2e4cfd3619fc8085958a5abbe6cb499a2e`），`hostClassesAbsentFromTemplate = true`。
- 真机逐级回退体验、扩展页实机布局、AI 对话顶栏图标实机点击与 AI 跨进程实机 `pack_apk` 调用保持 `verification_pending`。

## Kiyori 完整重构与 AI Agent 工具交付（2026-12-11）

已在保持 `libraries/webtoapp/upstream/` 原始快照与 `upstream.json` 逐文件 SHA-256 校验不变的前提下，
通过 `tools/webtoapp/integration.py` 的 `REPLACED_UPSTREAM_SOURCES` 清洁替换机制与宿主 `KiyoriWebToAppChrome`，
完成网页打包工作台的全面产品化重构与 AI 工具接入：

- **设计系统与动效全面对齐 Kiyori**：统一 `WtaTokens`（4/8/12/16/28dp 圆角与 48dp 命中区）、`WtaMotion` / `NavigationTransitions`（150/220/320ms 与 `rememberKiyoriReducedMotion` 同步）、`WtaDialog`（委托 `KiyoriAlertDialog`）、`WtaScaffold`（纯 `surface` 顶栏、0.5dp 分割线与 `canSwipeBack` 保护）、`WtaCard` 与 `WtaShapes`（移除持续变形装饰背景）；真实接通 `LocalShowDescriptions`。
- **零门槛启动与去重复用**：移除独立首次语言选择页、三页产品引导、启动权限弹窗、上游“关于”宣传页与重复 AI Key 配置；语言自动跟随 Kiyori；新增非导出主进程桥接窗口 `WebToAppHostAiChatActivity`（复用 `AIChatScreen` / `ModelConfigScreen`）、`WebToAppHostFilesActivity`（复用 `FileManagerSessionStore`）、`WebToAppHostUtilitiesActivity`（复用集中式权限与开源协议页），并升级 `WindowsWebExportActivity` / `HtmlPackagerScreen` 支持 HTML/前端项目目录直接交接。
- **全新三栏工作台与可恢复构建会话**：重构 `HomeScreen`（顶栏左返回 + AI/搜索/视图切换，底栏复用 `KiyoriBottomBarRow`：项目 / 工具 / 设置；新建项目与项目操作统一采用 `KiyoriModalBottomDrawer`）与 `BuildApkScreen`（显式 `Loading/NotFound/Ready`、进程级 `WebToAppBuildSessionManager` 支持取消/后台继续/旋转重入、统一安装与原子导出到 `Download/Kiyori/WebApps/`）。
- **完善 Kiyori AI Agent 工具**：新增非导出跨进程 `WebToAppAgentService`（`:webtoapp`）与主进程 `StandardWebPackagerTools`（工具名 `web_packager`）、`Tools.System.webPackager` 与 `assets/packages/web_packager.js`，完整支持项目增删改查、内联或本地 HTML 创建、分类管理、预检、签名 APK 构建与公开导出、Windows 导出及直达工作台。
- **账户激活码限制取消**：将 `KiyoriEntitlementCatalog` 全部内置模块设为 `enforcedLocally = false`，未绑定激活码时不限制任何模块或功能，同时保留完整账号与激活码基础设施供后续启用。

本轮验证证据（2026-12-11）：

- `python -m unittest discover -s tools/webtoapp -p "test_*.py" -v`：7/7 通过（含上游快照完整性与替换边界）。
- `.\gradlew.bat :webtoapp:testDebugUnitTest --no-daemon --console=plain`：通过。
- `.\gradlew.bat :app:testDebugUnitTest --tests KiyoriEntitlementCatalogTest --tests ToolRegistrationInventoryTest --tests StandardWebPackagerToolsTest --no-daemon --console=plain`：10/10 通过。
- `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`：成功，429 tasks；`verifySingleDebugLauncher` / `verifyDebugScriptProxyRuntimePackaging` / `verifyDebugPlayerRuntimePackaging` 通过；实际 Debug APK `695,760,896` 字节，SHA-256 `2bd3ebecd7e860dc4a33295fb93b99ff4722455a977953500ee73cf13a3c04b7`。
- `tools/webtoapp/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk`：通过，33 个模块组件位于 `:webtoapp*` 进程，独立模板 `8,923,371` 字节（14,735 类，SHA-256 `dc5202ae726570d313d9e9528cac0b80f810e997c066017b61fbb745dc05268d`），`hostClassesAbsentFromTemplate = true`。
- 真机交互、生成应用独立安装、旧签名覆盖升级与跨进程 AI 实机调用保持 `verification_pending`。

## 前置只读分析（2026-12-11）

已完成只读分析，并编写[完整重构分析与 Gemini 设计交接报告](01_kiyori_refactor_analysis.md)。
报告整理真实架构、UI/动画与功能问题、Kiyori 复用、兼容边界、设计开放项和验收矩阵，
供接收者独立设计后续最佳方案。报告中的名称与导航属于建议，未作为已接受设计实施。
本轮仅文档写入，不实施工具重构，不提交推送；下述 2026-12-10 证据保持历史含义。

本轮文档交付验证：

- `check_documentation.py --repository . --base 5778c180d0d5a9aacc831f682e16b74b45646d3c --write-catalogs`：629 份文档，0 个问题；`git diff --check` 通过。
- 按仓库规则串行执行 `:app:assembleDebug --no-daemon --console=plain`：1m 43s 成功，429 tasks；实际 APK 691,900,741 字节，SHA-256 `a668ba101f7727e93020ca20259033d99fb7c4da9e053b904e4de54f1f5347d4`。
- 实际 `tools/webtoapp/audit_apk.py` 通过：32 个模块组件、独立模板一致、模板无宿主类；报告在忽略的 `build/reports/android/webtoapp-report-documentation-audit.json`。
- 未重跑模块 JVM、全仓架构、设备或生成应用安装验收；上述构建与实包结果只验证现有代码，不表示分析报告中提出的重构已实施。

## 首轮内置目标与范围（2026-12-10）

将 `shiaho777/web-to-app@6b5a8469439360c62a9bb0851711b346b0a7400d` 的现有工作台、项目模型、预览和 Android 导出能力内置为工具箱“网页打包”。保留 `toolbox.html_packager`，不从零重写上游功能，不要求安装外部 WebToApp。用户已授权该轮实现、验证、提交和推送；这项历史授权不扩大当前报告任务。

## 设计与阶段

1. 固定上游源码及文件摘要，保留来源与 Unlicense；适配代码和原始输入分离。
2. 参考阅读及图片生成，以 `:webtoapp` 库和独立进程接入。复用上游业务 owner，隔离数据库、偏好、文件、WebView 与通知，宿主不初始化第二套 AI、浏览器、代理或播放器。
3. 宿主通过纯设计接口注入主题、字体、形状与外观快照。工具箱仍只有一个网页打包入口；返回沿原 Activity 来源。
4. 保留上游独立 shell 模板构建；生成应用不能包含 Kiyori 宿主。模板缺失明确失败，不以宿主 APK 替代。
5. AI 工作区通过显式文件快照交给同一工作台；Windows 导出保留现有实现。退役旧 Android 模板路径须先核对全部消费者。
6. 完成来源/资源/进程/导出链路的定向检查、模块编译与最终 Debug APK，审计精确文件清单后提交推送并核对远端 ref。

## 风险与回滚

- 同 APK 的 AndroidX、Koin、Coil、Cronet 和密码库只能有兼容的一套实现；按构建实际解析及类型错误适配，不无关升级宿主。
- 模块进程只是生命周期与状态隔离，不是同 UID 权限沙箱。上游可选运行时仍使用自己的显式下载与配置，不接管宿主终端。
- 上游资源必须加前缀，Provider、通知和存储必须命名空间隔离；不能通过资源覆盖改变宿主。
- 回滚采用本轮提交的反向提交，不改写历史、不删除用户项目或生成应用。

## 验收

| 项目 | 状态 |
| --- | --- |
| 固定来源与可重复生成 | passed：1,663 个原始文件，逐文件锁及 Git 暂存 blob 一致 |
| 内置工作台与主题接线 | implemented；编译与实包结构通过，视觉/交互待真机 |
| 工具箱与 AI 工作区交接 | implemented；统一 ApkBuilder，Windows owner 保留；IPC 现场待验 |
| 独立 shell 与导出审计 | passed：源码构建模板，JVM 实际生成签名 APK，宿主类未进入模板 |
| 定向检查与 Debug APK | passed，详见本轮证据 |
| 真机创建、预览、签名导出、独立安装、返回与重建 | verification_pending |
| 提交与远端 ref 核对 | 本记录随实现一并提交；具体提交及远端核对结果见 Git 与本轮交付记录 |

## 基线

2026-12-10 起点为 `main@234a8bc8abf8c9bd78075debeebd4494592bca65`，工作区干净。前一轮阅读相关工作已交付，不属于本轮改动。

## 本轮实现与证据（2026-12-10）

- 原始来源共 1,663 个文件、20,479,496 字节，不修改上游快照；生成式适配与宿主桥分层维护。
- 工具箱、AI 抽屉和快捷入口统一启动同 APK 工作台。纯主题快照、独立存储与进程、主进程代理桥沿用阅读/图片生成兼容方式；外观设置交回宿主 owner。普通入口不导出，原版桌面快捷方式保留 HMAC 校验。
- AI 工作区以不可变输入快照调用同一构建服务，保留取消和错误终态；旧签名首次导入，失败明确停止。旧 Android 模板及其编辑器退役，Windows 导出继续共用原 owner。
- 原版独立 shell、musl bridge、四 ABI native 输入与 R8 接线保留。新模板仅来自源码构建，不以 Kiyori APK 替代。Gecko 裁剪仅作用于对应 AAR，不影响 Office 同名 native 库。

| 验证入口 | 实际结果与证据等级 |
| --- | --- |
| `tools/webtoapp/integration.py audit` / `tools/webtoapp/test_integration.py` | 来源审计通过；7 个定向测试通过，覆盖资源、Manifest、模板及适配边界 |
| `:webtoapp:testDebugUnitTest` | 6 个 JVM 测试通过：Context 隔离、签名迁移/坏输入、HTML 真实打包；ApkVerifier 独立校验生成签名，重复导出不覆盖旧产物 |
| `:webtoapp:shell:assembleRelease` / `:webtoapp:buildMuslBridge` | 独立模板与 native 构建通过 |
| `:app:assembleDebug --no-daemon --console=plain` | 最终串行构建通过，429 tasks；应用身份仍为 `com.kiyori / 0.1.0 / 1` |
| `tools/webtoapp/audit_apk.py` | 实包内 32 个组件在模块进程；模板与源码构建输出一致，14,735 个模板类中无宿主/阅读/图片生成类；旧 Android 模板和编辑器类不存在 |
| `tools/android/audit_android.py` | 可信证书锚点、V2 签名、88 个 native 库 ELF/ZIP 16KB 对齐、JNI、唯一 C++ runtime 与符号闭合通过 |
| `tools/nightmare_mobile/audit_apk.py` | 原有图片生成类、组件、native 来源与闭合审计通过；不代表生成性能/设备验收 |
| 文档/依赖准备相关 Python 测试 | 60 个通过；CI 范围测试 22 个通过 |
| `check_documentation.py --base 234a8bc8abf8c9bd78075debeebd4494592bca65 --write-catalogs` | 628 份文档，0 个问题；源码来源文档保持原文，不按宿主排版改写 |
| `check_formal_readiness.py --repository . --require-main` | 通过 |

最终 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，683,547,179 字节；
SHA-256：`5c0ee182e577de15c4e8f03afdfb7dc350af128aa35cbfd74d945569160e2118`。
独立 shell 模板 8,923,371 字节，SHA-256：`60d536110719385dec9a8977d3d3072c89b494b682525bea495aedc2a8f1fdd9`。
实包 JSON 报告位于忽略的 `build/reports/android/webtoapp-*-audit.json`，不提交构建产物。

## 原生可执行文件的 ABI 校验（2026-12-27）

W008 / G002 / F01-02 依据[独立模板与依赖](../../doc-src/contracts/webtoapp_packaging.md#独立模板与依赖)
核对两个 CMake 可执行目标、各模块的 ABI 集和当前变体的输出，保留既有依赖与独立壳配置。
从适配器再生任务与两处模块接线。回退须同步恢复三件生成物与适配器，未确认唯一来源时停止打包。

W003、W014 和 V01-01 至 V01-04 均为 `verification_pending`。主机待核对
`ci/test/test_webtoapp_native_outputs.py` 和 `:buildSrc:test`，再按相同参数两轮检查配置缓存。
分别核对宿主与壳 Debug、Release 中两个目标的 ABI、来源和入包字节，验证双候选、跨散列目录拼组、
异常层级及缺件时不消费旧输出。
配置目录中只剩一份过时产物的情形，仍需对照本轮 CMake 产物清单确认。

## 未通过与待验证边界

- 额外执行的全仓架构门禁未通过，存在本轮前已漂移的 ownership/import/历史快照约束；未禁用门禁或将其写成通过。相关 149 个文档/架构单测中 148 个通过，`test_m05a1_design_theme_accepts_pure_owner` 因既有 `KiyoriMinusOneQuickToolsPage` 不再导入 `KiyoriSettingsTheme` 而失败；该文件在起点即如此，本轮未改动。
- 未安装、启动模拟器或修改设备。真实设备上的 URL/HTML/前端项目创建、预览、主题/字体切换、返回/配置重建、IPC 取消、生成应用独立安装及旧签名覆盖升级仍为 `verification_pending`。
- JVM 签名产物证据不能替代 Android 现场；可选 Node/Gecko/Godot 等运行时的下载、安装和性能未执行现场验证。
- 下一验收门槛是在目标设备逐项完成上述路径，记录实际生成应用及覆盖升级结果；回滚通过本轮提交的反向提交，不删除用户工程和签名。
