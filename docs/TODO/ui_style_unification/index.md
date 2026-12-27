# 全软件 UI 风格统一优化

## 2026-12-27 七页与同类页面 C1–C7

以 main 8e0f5dc28 上已有 B1–B7 工作树为起点，对照 dsh-Go da15c4d81 的 PageFrame、SearchCapsule 和 SegmentedPill。按 A、B、B、A、B、B 实施。

- C1 统一宿主背景、搜索和筛选，检查题库和同类工具子路由。
- C2 数据库拆分表目录与详情，保留 SQL 确认、取消和分页。
- C3 应用权限列表优化检索和排序，调试页按实际权限与运行状态提供操作。
- C4 工坊处理状态栏和空项目创建入口，区分嵌入与独立宿主。
- C5 音乐四栏导航、单一来源选择、分类、热搜与播放反馈。
- C6 阅读发现按书源语义分组，哔哩哔哩统一背景和内容入口。
- C7 针对性单测、文档检查、串行 Debug 构建与实包校验。设备侧核验深浅色、窄屏大字体、键盘、返回、底栏末项和真实权限。

不改变持久数据、外部协议和构建版本。按上述模块独立复核和撤回本轮差异，保留基线工作。

### 本轮检查范围与证据

- 以原清单定位 37 个工具入口和 376 项界面声明，核对注册标识或接线符号。包括 122 项 Android Screen、124 项设置、43 项工坊、77 项阅读、7 项扩展和 3 项终端路由。数量只描述静态检查范围。
- 移除题库 16 处子页面背景，保留题库主画布。性能监控、图像编辑、剪辑和哔哩哔哩下载页保留各自宿主画布。权限、调试和数据库的返回与操作语义按工具工作台契约复核。
- 阅读 8 套件 78 项通过。首次应用回归 740 项中，浏览器在 280dp、双倍字号、RTL 下的清空按钮仅 40×40dp，已按 48dp 操作槽修复并保持原断言。
- 第二轮 `:app:testDebugUnitTest` 与 `:reader:testDebugUnitTest` 定向回归通过。应用 106 套件 742 项，阅读 8 套件 78 项，均无失败、错误或跳过。Robolectric 检查 320dp 双倍字号、380dp 和 600dp 常规字号的个人内容网格与音乐底栏，复核权限行长按独立于点击、浏览器 RTL 清空、SQLite 表结构与分页、阅读分类顺序与显式宽度。
- 2026-12-27 串行 `:app:assembleDebug --no-daemon --console=plain` 成功，用时 2 分 45 秒。实包 `com.kiyori` 0.1.0（1），arm64-v8a，580577666 字节，SHA-256 `8DDAE0AE8015A65DCD119260D106A3E0FD6AF92CF73462317BABE4FEB791B0F4`。v2 签名、单启动入口、14241 项 ZIP 完整性与重名检查通过。68 个 Activity、1 个别名和 14 个 ToolPkg 与基线一致，11 个本轮抽查符号均在 DEX 中。
- 现场验收仍为 `verification_pending`。逐页复拍七张截图的路径，补测工坊跨进程启动、权限与服务回调、悬浮窗、键盘弹出、真实媒体队列与书源、哔哩哔哩登录与资源选择。

## 2026-12-27 全应用导航与内容组件统一

基线为 Kiyori `8e0f5dc28` 与 dsh-Go `da15c4d81`。终端 `5bbe6bd` 上已有 12 个文件的本地修改，分开复核。各批只回撤本轮差异，保留既有工作树、业务路由、持久化数据与工具协议。

1. B1 收敛普通、搜索与设置栏几何，拆开终端导航、系统栏和输入法责任，验证多入口返回。
2. B2 处理对话次栏、计划详情、历史覆盖、工作台与指标卡，验证跨会话及窄屏。
3. B3 统一主壳、设置、文件、浏览器和通用控件的视觉与交互。
4. B4–B6 沿工具注册、内嵌页、独立窗口和扩展宿主复核常规工具、画布及兼容入口。
5. B7 运行布局、导航和模块测试，串行构建并核对 Debug APK。八图真机复拍、跨窗口、输入法和动态插件验证单列。

本轮按 A、B、B、B 实施。普通页顶栏基线 56dp，导航和动作保留 48dp 触控槽，搜索和折叠设置共用几何。终端首页独占深色画布和会话标签，管理页面使用统一顶栏。聊天历史覆盖完整窗口，快捷栏可以从三点菜单重新展开，计划摘要打开底部任务列表，工作台五页签保留可见返回。图表和分段控件按可用宽度排布。

- 工具箱复核包括 4 个直连工具、18 个宿主入口、2 个原生插件、6 个随仓扩展以及 7 个兼容入口。文档、音乐、阅读、工坊和图片生成分别保留业务导航。ToolPkg 由生成器与宿主统一卡片默认样式，显式配置继续生效。
- 2026-12-27 源码核查覆盖 122 个 Android Screen、124 个设置标识、43 个工坊注册点、77 个阅读入口、7 个扩展界面和 3 个终端分支。设置锚点、工具映射及复用入口有重叠，数字不等于独立页面数。现场检查须沿实际入口核对返回、编辑状态、暗色、横屏与键盘。
- 2026-12-27 的定向应用测试通过 100 个套件共 719 项，无失败或跳过。普通顶栏、设置及文件布局覆盖 280、320、360、412、600、840dp 与 1.0、1.3、2.0 倍字号的深浅主题组合。Room 与 Compose 联测验证单项和实际业务上限 40 项的计划摘要不改变正文起点，切换对话后撤回旧抽屉。终端 25 个套件通过 113 项，跳过 3 项，Debug AAR 构建与归档校验通过。Compose DSL 生成器 4 项测试通过。
- `verification_pending` 包括用户八图同机复拍、真机输入法与状态栏过渡、跨进程和动态加载、工具各分支业务流程、横竖屏及无障碍实测。Windows 未配置真实 Bash 与 PTY 测试环境。

## 2026-12-27 全软件弹窗规范与三级液态玻璃统一改造

- 从本地基线 `work/ui-1227-review/popup-system-baseline.patch`（`main 39f63cd5b` + 既有工作区状态）出发，审计全仓 6 模块 1,070+ 处弹层/弹窗/菜单，并结合 6 张实机截图确立 A–E 五类弹层与 L1/L2/L3 三级自适应液态玻璃材质规范。
- **阶段 1（基建与材质引擎）**：新增同窗浮层宿主 `KiyoriOverlayHost`（`KiyoriOverlayHostState` / `LocalKiyoriOverlayHost` / `KiyoriOverlayHostLayer`）并在 AI 对话、设置折叠/工作区页、文件管理与工具箱挂载为兄弟顶层；升级 `KiyoriPopupMenu` 与 `kiyoriPopupPanelSurface()` 实现同窗 L1 真液态玻璃折射、跨窗 L2 零透字晨雾磨砂（彻底消除乳白半透重影）与 L3 实体高对比降级，增加 `360dp` 默认最大高度并新增 `KiyoriExposedDropdownMenu`；新增 `KiyoriDialogSurface`（`kiyoriModalDialogSurface`、`KiyoriFormDialog` / `KiyoriFormDialogSurface`、`KiyoriFloatingPanel`）；增强 `KiyoriDialogOwnsScrim(enableBlurBehind)` 支持 Android 12+ 独立窗口克制背景模糊；升级 `KiyoriAlertDialog` 家族（自动辐射全仓 532 处确认/输入/单选/详情弹窗）与 `KiyoriModalDialog` 为统一 28dp 晨雾实润浮层 + 0.5dp 发丝描边 + 顶缘高光 + 统一胶囊操作栏 + 键盘避让。
- **阶段 2（6 张实机截图痛点收口）**：AI 顶栏三点菜单与 `CharacterSelectorPanel` 接入同窗 L1 真玻璃（角色选择改用 `KiyoriFloatingPanel` 移除 0.4 黑幕死白卡）；浏览器书签 10 项超长菜单重构为带 20dp 线性图标的三分组 `KiyoriModalBottomDrawer` 动作面板；`SearchHistoryClearConfirmationDialog` 收编至标准 `KiyoriConfirmDialog(..., destructive = true)`；`WebSessionBrowserDialogSurface` 全部 20 处浏览器弹窗切换 `kiyoriModalDialogSurface` 并解除对全局 `MaterialTheme.colorScheme.primary` 的绿/紫强刷（仅保留标题徽章语义色）。
- **阶段 3–4（全仓残余清零与子模块同步）**：主应用全部 26 处 `ExposedDropdownMenu`（11 文件）迁至 `KiyoriExposedDropdownMenu` + `KiyoriMenuItem`；浏览器翻译语言菜单、经典设置栏浮层与聊天/设置/工作流手写卡片 `Dialog`（`TokenInfoDialog`、`SharedFileTargetDialog`、`LinkPreviewDialog`、`AttachmentViewerDialog`、`SummaryMessageComposable`、`BubbleUserMessageComposable`、`UserMessageComposable`、`CustomEmojiManagementScreen`、`NodeActionMenu`）全部收口；`app_compat` 4 文件全部原生 `AlertDialog`/`DropdownMenu` 清零；`:reader` 同步 177 处 `AppAlertDialog`、`RoundDropdownMenu`（22dp + 8dp 阴影）与 `PageKeyConfigSheet`；`:nightmare` 两处下拉菜单对齐 22dp + 描边；`:webtoapp` 经既有桥接自动继承；`:terminal` 独立子模块按协作规则未改动、留待子模块独立交付。
- **验证证据（2026-12-27）**：新增契约与行为守卫 `KiyoriUnifiedPopupSystemTest`；定向 `:app:testDebugUnitTest` **18 套件 / 103 项测试全部通过（0 失败、0 跳过）**；`check_documentation.py --base 39f63cd5b` 检查 816 份文件 0 问题；`git diff --check` 0 错误。
- **串行构建与实包核验**：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（2 分 21 秒），通过单启动入口与脚本/播放器打包校验；标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `com.kiyori` `0.1.0 (1)`、`arm64-v8a`、580,999,393 字节，SHA-256 为 `386AEF3119CD51B0AE245EF564C1FB6022A458300141F149FE17E61ECDB75B69`，v2 验签通过，14,241 项归档 CRC 无损，DEX 中已核实 `KiyoriOverlayHostState`、`KiyoriOverlayHostLayer`、`kiyoriModalDialogSurface`、`KiyoriFormDialog`、`KiyoriFloatingPanel`、`KiyoriExposedDropdownMenu` 符号。
- `verification_pending`：真机深浅色、自定义 OKLCH 主题色与「降低透明度/省电模式」下的 6 类典型弹窗实测观感（AI 三点菜单 L1 真玻璃、角色选择悬浮面板、书签分组动作面板、清空搜索历史确认、新建下载跟随全局主题色、以及 Android 12+ 模态暗幕背景模糊与输入法避让），以及独立子模块 `libraries/terminal` 的 13 处 `AlertDialog` 后续独立审查交付。未提交、未推送。

## 2026-12-27 主题快捷菜单与对话工具

- 从 main 39f63cd5b 的 143 项已有状态开始，保留其他工作。回退以本地 work/ui-1227-review/menu-baseline.patch 对照本轮差异，单独处理本轮新增文件。
- 先复用主题快捷菜单的材质、行高、圆角、动效与减弱偏好，迁移普通锚点菜单。再固定 AI 电脑、对话详情、更多三项，更多委托浏览器、文件和音乐的现有宿主。模态确认、输入建议、专用视频控件和第三方生成代码保持既有交互。
- 核对按键、菜单定位、窄屏长标题、独立宿主导航与原选中态，运行定向测试和文档检查，最后串行构建并核验 Debug APK。真机触控、玻璃采样及返回链独立验收。

### 实施与验证

- 提炼共享轻量弹层体系 `KiyoriPopupMenu` / `KiyoriMenuPanel` / `KiyoriMenuVisibility` / `kiyoriPopupPanelSurface` / `KiyoriMenuItem` / `KiyoriMenuPosition`（`KiyoriUiShapes.popupMenu = 22dp`、6dp 内边距、48dp 行高、140ms 淡入 + 94% 起始缩放、90ms 淡出、支持 `selected` 单选 / `checked` 复选 / `trailingContent` 尾部状态、按锚点位置与上下翻转方向动态同步缩放原点，减弱透明/关闭玻璃时提供不透明表面 + 8dp 阴影 + 细描边）。
- 批量迁移主应用普通按钮菜单 82 处与 `KiyoriMenuItem` 206 处（含补齐 `KiyoriCodeEditorStudio` 操作与开关项），同步将浏览器 `SearchEnginePanel` 网格浮层对齐共享容器材质与动效；保留输入建议、表单锚定 `ExposedDropdownMenu`、全屏视频控件与扩展 DSL 原交互。
- AI 对话顶栏右侧固定为「AI 电脑 / 对话详情 / 更多工具」3 枚动作（释放 48dp 标题宽度，取消随标题长度动态隐藏按钮）；三点菜单收录「浏览器 / 文件管理器 / 音乐播放器」，音乐项在展开时只读复用 `PlayerSession.peekInstance()` 显示零轮询播放中音频柱指示（遵循减弱动效）；阅读与网页打包独立 AI 窗口经 `rememberStandaloneChatMusicLauncher` 以同进程 `MusicPlayerPage` 弹出，返回保留原阅读/网页栈。
- 2026-12-27 定向 `:app:testDebugUnitTest` 16 类 94 项全部通过（0 失败、0 跳过），覆盖 `QuickThemeMenuTest`、`KiyoriMenuPositionTest`、`AiHeaderAndComposerRefactorTest`、`WebSessionBrowserChromeRefactorTest`、`BrowserSheetsAndNavigatorTest`、`KiyoriDshControlsTest`、`KiyoriMusicNavigationTest`、`KiyoriSettingsPagesTest` 等；`check_documentation.py --base 39f63cd5b` 检查 816 份文件 0 问题；`git diff --check` 0 错误。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（2 分 2 秒），通过单启动入口及脚本/播放器打包校验；标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `com.kiyori` `0.1.0 (1)`、`arm64-v8a`、580,999,393 字节，SHA-256 为 `1EE5019772F579E5A97E26BFC193C1B35C97EB436B5A6A2A92FA712AA26C1BE8`，v2 验签通过，14,241 项归档 CRC 无损，DEX 中已核实 `KiyoriPopupMenu` / `KiyoriMenuPanel` / `kiyoriPopupPanelSurface` / `ChatToolbarActions` / `MusicPlayingBarsIndicator` / `StandaloneChatMusic` 符号。
- `verification_pending`：真机深浅色与减弱透明度下的玻璃浮层观感、底部触发向上翻转缩放原点手感、AI 顶栏窄屏大字标题截断与三点菜单触控、音乐播放中音频柱实机切换、以及阅读/网页打包独立窗口打开音乐后的返回链。未提交、未推送。

## 2026-12-27 七张实机截图复查

- 本轮基于 main 39f63cd5b 和 132 项既有状态，工作区差异基线保存在本地 work/ui-1227-review/second-baseline.patch。仅按本轮差异回退，保留终端子模块和既有工作。
- 分批处理聊天边界与遮挡、公共控件、执行过程、文件与文档、浏览器、日志、性能监控，最后验证并串行构建。保留原业务状态与操作入口。
- 重点验证长对话锚点、浮层定位、键盘、筛选、图表缺测和大字适配。定向测试、文档检查、Debug 包核验与真机验收分别记录。

### 实施与回归

- 第一、二批按真实对话两端控制第二行可见性。消息视口在滚动层外扣除输入栏，长标题收纳低频操作。全屏按钮恢复按行数和长度显示。修复工具提示导致浮钮丢失父布局定位的问题，同时复查工作流列表入口。
- 第三批在单次搜索卡内提供执行详情。摘要隐藏原始参数，保留手动展开、失败与待确认记录。第四批将目录访问说明移至数量旁的范围入口，列表名称采用两行布局。
- 第五批共享浏览与编辑顶栏、安全区与玻璃操作。键盘避让移到引擎面板外。第六批将日志级别与模块选择移到可检索的草稿抽屉，实时跟随继续使用已有列表状态。
- 第七批监控面板区分采样、记录与悬浮窗，趋势切换局部或全量纵轴并独立展示三项统计，未修改采集和存储单位。
- 2026-12-27 最终 `:app:testDebugUnitTest` 定向 26 类 163 项通过，无失败与跳过。包含对话首尾切换、浮钮布局、搜索分组、日志跟随与监控刻度。此前 51 项和 136 项两轮范围有重叠，未重复计入。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功。Debug 包 com.kiyori 0.1.0 (1)，arm64-v8a，580999393 字节，SHA-256 为 `3E4282B8527C013C3F41E54E31C1E8F1FF31F5342B5A04BEF352B95B212FF810`。
- v2 签名、4 字节对齐、14241 项归档 CRC、单启动入口与脚本及播放器打包检查通过。DEX 中核实聊天折叠、日志筛选、搜索文件名、浏览器顶栏与监控纵轴等本轮符号。
- 真机验收保留 `verification_pending`。需在深浅色、窄屏大字下核对对话首尾与中段定位、输入法动画、搜索选词、日志多来源返回、悬浮窗权限往返和采样期间拖动曲线。

## 2026-12-27 十一张实机截图体验改造

- 基线 `main 39f63cd5b`，保留已有 80 项工作区状态及终端子模块。仅回退本次补丁，不覆盖原有玻璃采样、聊天和工作台调整。
- 顺序为聊天阅读与消息导航、文档文件及权限检索、工坊与浏览器、SSH 与监控、图片生成三视图。复用既有会话、索引、权限、执行器和存储，保持协议与版本。
- 风险为隐藏内容泄漏、滚动定位、筛选误选、重复执行、缺测误读和画布状态丢失。定向测试与扩展构建后串行运行 `:app:assembleDebug --no-daemon --console=plain`，核验包、版本和签名。真机深浅色、窄屏大字、软键盘、返回和真实执行仍需独立验收。

### 五批交付与验证

- 聊天阅读使用双阈值控制次级栏，对话导航改用共享抽屉。真实 Room 用例覆盖跨页索引、隐藏占位、长 Unicode 正文和协议内容。执行过程单独统计工具结果。
- 文档、文件和权限列表按搜索范围、空状态与可操作结果布局。工坊合并重复创建入口，浏览器引擎面板保留输入焦点。
- SSH 配置与终端分区，已确认发送后读取失败不重发。监控按有效指标与缺测信息分区展示。生图保留单一工作流，加入三视图切换、聚焦和独立视口锁。
- 2026-12-27 定向 Android 测试 54 项通过。Robolectric 覆盖消息导航行窄屏大字、生成工作台三视图与深浅色，空图测试不覆盖实际推理。英文长标题在窄屏大字下按单行省略。
- `tools/nightmare_mobile/test_integration.py` 7 项通过。SSH TypeScript 编译完成，`linux_ssh.test.mjs` 和 `toolbox_plugin_forms.test.mjs` 共 15 项通过，未指定 WSL 发行版的 2 项 Shell 用例跳过。
- 2026-12-27 串行 Debug 构建成功，`com.kiyori` 版本 `0.1.0 (1)`，arm64-v8a，580999393 字节。SHA-256 为 `082D875C2446F001F98ADAC390465E1BA75AEF0AA09B337D93A69F1F09D185B8`。v2 签名、归档 CRC、启动入口及脚本和播放器运行时检查通过，包内 SSH 页面脚本和双语资源逐字节一致。
- `verification_pending` 包括真机输入法和返回链、真实 SSH 会话、性能采样权限差异、非空工作流手势与推理。未安装、未连接外部主机、未提交或推送。

## 2026-12-27 相机扫码、玻璃组件与嵌入页面

- 主仓 `39f63cd5b` 保留上一轮 38 项本地修改，终端 `5bbe6bd`。回滚仅撤销本轮差异。沿用已有扫码识别、主题、会话和终端状态，不改变配置存储、权限或 Git 发布状态。
- 统一设置主题和相机入口、播放器与公共玻璃采样、工作台五页及终端嵌入和二级页面。排查其他共用入口，重点预防重复相机、选中态越界、重复安全区和循环采样。
- 验收包括扫码与外观定向测试、终端测试与组装、文档检查、主应用 Debug 组装及验签。真机相机、玻璃、触控与横屏需单独核验。
- 设置和负一屏直达相机扫码。结果抽屉与最近扫描暂停解析，旋转保留会话，离开模式清空。设置主题菜单改在同一窗口取景。修正 15 个文件中的 16 处玻璃采样顺序，补齐音乐迷你栏、AI 通用子页和 GitHub 内嵌登录顶栏。终端三处入口共用页面、顶栏和底部操作区宿主。
- 主应用定向测试 17 类 126 项通过，含主题选择、相机入口和记录清理、工作台大字与窄屏、音乐、顶栏及 GitHub 设备登录弹窗。终端 Debug 组装通过，单测 113 项通过，3 项真实 Bash/PTY 测试因未配置 `KIYORI_PTY_WSL_DISTRO` 跳过。
- `:app:assembleDebug --no-daemon --console=plain` 用时 2 分 37 秒。标准 APK 为 `com.kiyori`、`0.1.0`、`arm64-v8a`，v2 签名验证通过，SHA-256 为 `4DFB6DDA121C4C42E14EC626804D76B4691F41EA82A83641E15DD8561AFAB6B1`。已核对 DEX 中的扫码、主题、工作台、音乐和终端代码标记。
- `verification_pending` 包括真机扫码权限和相册、旋转后恢复、深浅色及省电玻璃、音乐切歌、终端嵌入和独立入口安全区。未安装、未提交，终端改动仍在子模块工作区，父仓 gitlink 未变。

## 2026-12-27 连续背景、浏览器抽屉和歌词交互

- 从 main 的 39f63cd5b 及上轮未提交的双行顶栏继续，回滚保留上轮 15 个文件的差异。范围限对话背景和顶栏承载、浏览器扩展与三个独立抽屉、播放器歌词与摘录。不变更权限、存储、播放和脚本执行策略。
- 对话首行与正文共用背景源，保留分层采样；浏览器移除跨功能切换，收紧空状态和路径，统一 Cookie、油猴列表、详情、编辑与安装；歌词文字渐隐，摘录从更多及长按进入。
- 11 个测试类共 65 项定向测试通过，零跳过。新增覆盖搜索词随油猴详情返回恢复、退出清空，Cookie 遮挡与网址变化，歌词边缘透明度、长按摘录与点按跳转的隔离。
- `:app:assembleDebug --no-daemon --console=plain` 成功，标准 APK 为 `com.kiyori`、`arm64-v8a`，v2 验签通过，SHA-256 为 `42271574B787A7C0BA3DEE01BBAFB00B523F163D5F77B2B1CDEF46E38E22DDB5`。已在 APK 中核对对话前景、扩展顶栏和歌词摘录标记。
- 真机壁纸与深浅色玻璃、抽屉多级滑动返回、歌词滚动与切歌后的交互仍为 `verification_pending`。

## 2026-12-26 AI 对话双行顶栏

- 基线与回滚点为 `main@39f63cd5b`，限本轮顶栏、测试及契约差异。沿用现有导航、动作注册、主题和运行状态，不改数据、输入逻辑或其他页面的顶栏。
- 第一行共用玻璃圆钮与四动作胶囊，单行优先显示当前对话名，取消行间分隔线。第二行常态四键复用输入框圆钮，保留计数、审批、角色选择和上下文环。
- 已通过 `AiHeaderAndComposerRefactorTest`、`CharacterSelectorVisualContractTest`、`KiyoriAiDrawerHostContractTest` 共 16 项定向测试。新增用例在 320dp 宽、1.5 倍字体下验证标题切换、五个独立点击区和第二行按钮与紧凑角色入口的布局。
- `:app:assembleDebug --no-daemon --console=plain` 通过，标准 APK 为 `com.kiyori`、`arm64-v8a`，签名验证通过，SHA-256 为 `CA5BE85A9CB1366CDA6C323B08CD7024C32089010F01366CF1C94CAC61664A2A`。真机深浅色、透明度偏好和运行态验收为 `verification_pending`。

## 2026-12-25 首页触摸阻断修复与全业务页面深度重构轮次：四左抽屉与底抽屉统一、5 组设置与全量 SpotAnchor、AI/浏览器/文件/工具箱子页重做、主题包安全重读与生产 O(1) 缓存接入

- **起点基线**：`18b6d5d1f`（`main` 分支；固定 `versionName = "0.1.0"` / `versionCode = 1`、`applicationId = "com.kiyori"`；严格不修改 `D:\10_Project\dsh-Go`、`libraries/terminal` 子模块与根 `README.md` / `README.en.md`；不拷入 Codex 交接文件）。
- **核心改动（116 个源码/测试/构建文件；原始增删 `+10,588` / `-2,969`；严格有效手写新增代码 `+9,098` 行，其中生产代码 `+6,947` 行占 76.4%、测试代码 `+2,133` 行、构建 `+18` 行）**：
  1. **Batch A（P0 阻断独立修复，提交 `cb7b9d743`）**：针对 `f48b26024` 在 `KiyoriAppShell.kt` 中 `.offset` 前附加 `zIndex(2f)` 全屏 `pointerInput { Initial -> consume() }` 导致首页无法点击和左右滑动的问题，先通过根坐标真实指针测试 `KiyoriHomeTouchRegressionTest` 复现 3 项故障，再引入独立 `Layout` 容器 `KiyoriAiHostContainer`（保活组合与草稿、不可见时跳过放置彻底退出命中与读屏、移除全屏透明拦截器），验证 9/9 根坐标点击/连续滑动/短拖取消/宽表独占/设置防透底与抽屉遮罩回归通过。
  2. **Batch B & C（四左抽屉与底部抽屉基础设施统一）**：`KiyoriDrawerGeometry.kt` 消除 `599→600dp` 宽度断崖并保留 ≥56dp 遮罩区；`KiyoriModalSideDrawer.kt` 提炼唯一 edge-to-edge 表面 `KiyoriDrawerSurface`（单源投影 `14/20dp`、RTL 镜像顶缘高光、RTL 跟手滑退与折叠屏避让）并统一接管 AI 功能抽屉、AI 会话历史抽屉（`AIChatScreen` + `ChatScreenContent` 互斥防双遮罩）、文件存储抽屉（`FileManagerStorageManagement`）与音乐左抽屉（`MusicNavigationDrawer`）；`KiyoriDraggableBottomDrawer` / `KiyoriDrawerScaffold` / `KiyoriModalBottomDrawer` / `KiyoriSheetNavigator` 新增 `DRAG`/`BUTTON`/`BOTH` 单一关闭契约、标题行联动下拉热区、阈值触感、平板 `600dp` 居中限宽、`LazyColumn` 滚动顶线与面板内多步返回栈。
  3. **Batch D（5 组设置 IA 重排与 30 枚全量 SpotAnchor）**：`KiyoriSettingsHomePage` / `KiyoriPrimaryNavigation` / `KiyoriAppShell` 重排为「账号与智能体 / 工具与内容 / 外观与数据 / 系统与诊断 / 帮助与关于」5 组，`权限管理`、`网络代理`（实时状态）、`日志控制台`、`存储与路径`、`阅读`、`使用引导` 与 `关于 Kiyori`（内置版本与协议抽屉）设置首页一击直达，旧 `MORE_FEATURES` 保留兼容路由；将 `KiyoriSettingsSpotAnchor` 提炼至 `com.kiyori.ui.components.settings`（清零 25 条 `ARCH001`），修复 4 条丢失锚点并全量接通全部 22 枚原有锚点 + 8 枚界面定制细分锚点（含 `KiyoriInterfaceCustomizationSection` 4 处子卡片高亮）。
  4. **Batch E & J（AI 对话重构 + 生产 O(1) `ChatRowsCache` 管道）**：将 `ChatHistoryPrefixEpoch` 提炼至 `com.kiyori.data.model`，由 `CurrentChatWindowController` 唯一持有 `ChatHistoryPrefixTracker`（尾部流式更新走 O(1) `updateTail` 保恒 `prefixEpoch`，编辑/收藏/分页/头淘汰/切换均推进 `prefixEpoch`，修复 `applyFlags`/`snapshot` 退化拷贝），`ChatHistoryDelegate` 接入并在 100/1k/10k 真实流水线基准下验证 `prefixChecksPerformed <= 3` 与全量投影一致；重构 `ChatHeader`（新增快捷 `+` 新建会话、48dp 触控、宽度自适应省略）、`AgentChatInputSection` & `ClassicChatInputSection`（动态 `resolveComposerMaxLines`、空态隐藏全屏键、14sp 字号与触感）、`ChatArea`（主题包感知欢迎空态与 4 枚 Starter 卡片、自适应滚动导航偏移）、`AiMessageActionBar`、`EnhancedCodeBlock`（修复空语言工具栏左贴 Bug + 48dp）与 `EnhancedTableBlock`（接入 3 档 `tableTintMode`、48dp 按钮、全屏安全区与纯文本单元格免 JNI 快路径）。
  5. **Batch F & G（浏览器与文件管理器深层重构）**：浏览器修复 `WebSessionBrowserTopBar` 状态栏/刘海背景延伸、视频嗅探徽标与引擎切换 48dp 触控、`WebSessionBrowserScreen` 空标签新建 CTA 与全屏退出键安全区、`WebSessionBrowserBottomBar` 0.5dp 顶线与抗大字号窗口角标、`WebSessionBrowserMenuDrawer` 圆角裁切与 `WebSessionBrowserBottomDrawer` 平板限宽及 10 余个二级面板；文件管理器移除 `SnackbarHost` 硬编码 `56.dp` 与根级 `.imePadding()` 顶底栏冲突，消除窄屏三行叠层顶栏并升级尾优先可点面包屑胶囊、多选计数条、65% 阈值滑选触感、相对时间格式与文件首页真实滚动折叠顶栏。
  6. **Batch H（工具箱与影音子页重做）**：`ToolboxPage`/`ToolboxToolList` 接入 `featureIconStyle` 与 `compactDensity`；`DocumentTopBar`/`DocumentViewerShell` 补齐发丝线、胶囊裁切与 48dp 触控；`MusicPlaybackUi`/`MusicPlayerPage` 移除迷你栏后缀拥挤、歌词微胶囊改独立胶囊条并让极光背景贯通系统栏；`WeatherAppScreen` 全屏连续天空渐变、状态栏图标极性同步、城市标题可点与引导页可滚；`ImageEditorScreen`/`MediaStudioScreen` 修复键盘/导航栏重叠与窄屏顶栏拥挤；`QuestionBankScreen`/`QuestionBankPracticeScreen` 修正 `SnackbarHost` 锚定与 48dp 交卷胶囊；`PlayerScreen`/`PlayerChrome`/`PlayerControls`/`PlayerFloatingProgress` 修复竖屏 A-B 循环胶囊重叠、窄竖屏 9 键拥挤折叠、动态进度预览定位与章节/A-B 越界触感。
  7. **Batch I & 阅读测试分池加固**：修复 `KiyoriThemePackValidator` 中 `loadFromFolder` 传空资源表导致带图/字体主题包重读失败的 P0 缺陷，改用实盘 `validateFolder` + 校验通过后再删旧备份的回滚保护 + `.old-*` 崩溃恢复 + 跨进程 `FileChannel` 锁/TTL + 内存缓存；`KiyoriCrossProcessAppearance` 改为先比内容指纹（含同 ID 资源与字体指纹）再递增单调修订并使用 `noBackupFilesDir` 持久化防倒退（零 `ARCH009`）；`KiyoriTheme` 及隔离进程 Chrome 移除主线程读盘并接通内置 `.ttf/.otf` 字体、修复分离状态、`LocalHapticFeedback` 单点总控 `hapticsEnabled`；`KiyoriSemanticIconBadge`/`KiyoriSettingsIconBadge`/`KiyoriSettingsControls`/`KiyoriSettingsUi`/`KiyoriDshControls` 真实消费 `featureIconStyle`/`compactDensity`/`emptyState`；`libraries/reader/app/build.gradle.kts` 改为解析真实 `package` + 顶层声明类名分池。
- **验证证据（2026-12-25）**：
  - 26 组覆盖全部改造域的新旧核心回归测试（含 `KiyoriHomeTouchRegressionTest`、`KiyoriDrawerUnificationTest`、`KiyoriThemePackSafetyAndConsumersTest`、`KiyoriSettingsRebuildTest`、`WebSessionBrowserChromeRefactorTest`、`FileManagerChromeAndListRefactorTest`、`CurrentChatWindowPrefixEpochTest`、`ChatRowsCacheBenchmarkTest`、`EnhancedTableAndCodeBlockTest`、`ToolboxAndMediaSubpagesRefactorTest`、`KiyoriDshControlsTest`）：修完 4 项细节断言后全部通过。
  - `:reader` 全量单测 `./gradlew.bat :reader:testDebugUnitTest --no-daemon --console=plain`：**471 套件 / 2,892 项测试（324 纯 JVM 1,988 + 147 隔离 904，0 重叠、0 失败、1 既有跳过）**，耗时 **`6m 24s`**。
  - `:app` 全量单测 `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`（`3m 51s`）：**7,515 项测试（7,491 通过、14 跳过、10 失败）**；其中 1 项为 `KiyoriTopBarLayoutTest` 旧窄屏三行顶栏断言（已同步更新为单行溢出契约），另 2 套件（`MemorySettingsInteractionTest`、`MultiServiceManagerConfigRefreshTest`）为热并行进程间既有静态串扰；更新测试后串行复测这 3 套件（`1m 26s`，生产代码 `compileDebugKotlin UP-TO-DATE` 未再变更）全部通过（0 失败）。
  - 最终串行构建 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 **`3m 11s`**），通过全部 3 项打包校验；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 **`572,081,327` 字节（`545.58 MiB`）**，SHA-256 为 `EDFC490AD72D96CF1A0A0EA3756F7FB68A22B21ECF183883EA64B66E7BCB95F0`，条目数 `14,243`，DEX 50 份压缩 `152.78 MiB`（`+0.23 MiB`），物理 ZIP 增量空洞 `12.22 MiB`（13 处 >4KB）。
  - 治理检查：`check_formal_readiness.py --repository . --require-main` 为 `PASS`；`git diff --check` 0 错误；`check_architecture_boundaries.py` 清除全部本轮新增 `ARCH001`/`ARCH009`/`ARCH049`。
- **诚实标注的剩余边界与 `verification_pending`**：
  - 本轮未连接物理设备或模拟器操作，以下项目保留 `verification_pending`：真机冷启首页点击与三页左右滑动手感、四左抽屉真机同屏并列渲染、主题包真机带图/字体跨进程实时热切、设置搜索滚动与双闪高亮实机观感、以及远端 GitHub Actions CI 状态。
  - 官方智能体独立品牌矢量（`EngineId.ANTIGRAVITY` 当前仍为明确标注的几何 `AG` 占位，`CODEX` / `DEEPSEEK_HARNESS` 复用仓库已有供应商矢量）待引入正式授权素材后单点替换。

## 2026-12-25 全局设计系统接管与深度重构轮次：壳层图层/系统栏修复、DSH Go 按压反馈、OKLCH 全球主题中心、文件 8 态视觉、设置与阅读重构及工程性能治理

- **起点基线**：`55c9828ca`（`main` 分支；固定 `versionName = "0.1.0"` / `versionCode = 1`、`applicationId = "com.kiyori"`；严格不修改 `D:\10_Project\dsh-Go`、`libraries/terminal` 子模块与根 `README.md` / `README.en.md`）。
- **核心改动（93 个源码/测试/构建文件：72 修改 + 21 新增；原始增删 `+16,033` / `-1,623`；严格有效手写新增代码 `+12,719` 行，其中生产 `+11,033`、测试 `+1,622`、构建 `+64`）**：
  1. **P0 壳层透底与系统栏统一**：`KiyoriPrimaryNavigation` / `KiyoriCollapsingSettingsPage` / `KiyoriSettingsWorkspacePage` 移除设置首页外层底栏 padding 并全屏铺设不透明基底+晨雾渐变，改为滚动区 `bottomContentPadding`；`KiyoriAppShell` 新增 `shouldRenderKiyoriAiHostLayer` 与 `shouldAllowKiyoriAiHostInteraction` 隔离后台 AI 像素/点击/焦点/TalkBack 同时保活会话草稿；统一 `DocumentViewerShell` / `DocumentTopBar` / `MusicPlayerPage` / `MusicSearchUi` / `MusicPlaybackUi` / `ToolboxPage` 状态栏与导航栏背景延伸和单次 inset 消费。
  2. **DSH Go 专业按压与轮廓反馈**：新增 `KiyoriPressable.kt`（`pressScale = 0.97f`、90ms 滚动竞争延迟、临界阻尼复位、分组轮廓与键盘焦点描边）；重构 `KiyoriBottomBar.kt` 分离满槽触控热区与内层 14dp 胶囊反馈，消除矩形水波纹并保持 280dp + 2.0× 大字号下图标不被挤压；统一 `KiyoriModalNavigationDrawer` / `KiyoriModalSideDrawer` 遮罩、RTL 与底纹，并迁移 `PersonaCardGenerationScreen` 与文件存储抽屉退出裸 `ModalNavigationDrawer` / `ModalDrawerSheet`。
  3. **OKLCH 全局主题引擎、DSH Go 主题包与跨进程实时同步**：新增 `KiyoriOklch.kt`、`KiyoriThemePack.kt`（schema 1 含 5 套内置主题包与 `extends` 继承展开）、`KiyoriThemePackValidator.kt`（流式上限安全校验 + 原子存储库）、`KiyoriGlobalAppearance.kt`（内存预览草稿隔离 + 撤销栈）与 `KiyoriCrossProcessAppearance.kt`（单调 `revision` 防倒退 + 本包 `APPEARANCE_CHANGED` 实时广播）；全量接管 `app/theme/KiyoriTheme`、`KiyoriSurfaceTokens`（7 种程序化底纹）、`KiyoriAccentTheme`、`KiyoriBrowserTheme`、`UserPreferencesManager` 与 `:reader`（含 `ReaderLocale` 统一消费全局语言）/ `:webtoapp` / `:nightmare`；移除浏览器工具箱覆盖全局日夜模式的局部开关（改为直达「界面定制」），音乐封面动态配色改为受全局 `dynamicMediaAccent` 策略约束。
  4. **全局「设置 › 界面定制」中心 UI**：在 `feature/settings/screens/appearance/` 下实现 `KiyoriAppearanceCenterPage`、`KiyoriThemeCustomizationSection`、`KiyoriThemePacksSection`、`KiyoriThemeStudioSheet`（多页面实时迷你预览 + 5 组折叠编辑器 + 实时 JSON）与 `KiyoriInterfaceCustomizationSection`（字体/图标/紧凑密度/状态栏/动效触感/3 模式 `TableTint` 画布预览），全部通过 `KiyoriDshControlsTest` 零裸 M3 控件守卫。
  5. **文件管理 8 态高对比度视觉与死代码清理**：新增 `FileItemVisualTokens.kt`（8 态优先级状态机 + WCAG 2.1 对比度兜底），重构 `FileListItem` / `FileManagerDualPane` / `FileManagerScreen` / `FileManagerStorageManagement` / `FileManagerChrome` / `FileManagerCategoryScreen` 稳定勾选徽章与晨雾抽屉；核实 `FileListPane` UI 无任何业务调用者后删除约 170 行死视图代码，保留并强化 `resolveFileListParentPath`。
  6. **设置体系重建、品牌图标与 `SpotAnchor`**：新增 `KiyoriEngineBrandIcons.kt`（`com.kiyori.ui.engines`，诚实区分 `KIYORI` 官方应用图标、`CODEX`/`DEEPSEEK_HARNESS` 已核实供应商标识与 `ANTIGRAVITY` `AG` 几何占位徽标）并接入 `EngineManagementPage` / `EngineModelPanel`；新增 `KiyoriSettingsSpotAnchor.kt` 接入 `AgentSettingsPage` 实现目标滚入与一次性双闪高亮；重组 `KiyoriSettingsHomePage` / `KiyoriMoreFeaturesSettingsPage` 并扩充 `KiyoriSettingsSearchCatalog` 19 条外观索引（全部通过 7 语言资源化守卫）。
  7. **独立阅读模块（`:reader`）与工程性能治理**：`AppTheme` / `ReaderMistChrome` / `SplicedColumnGroup` / `GlassCard` / `AiChatScreen` 响应 `ReaderDesignOwner.appearance` 实时变化，`OtherConfigScreen` 嵌入态移除冲突语言选择器，`ConfigNavScreen` / `MainNavGraph` 重组为 8 大主题分组；`ChatRowsCache` 升级 `prefixEpoch` + 3 点边界真 O(1) 校验与 31 字段全覆盖（新增 100/1k/10k 基准单测）；`libraries/reader/app/build.gradle.kts` 将 471 套单测按精确补集拆分为 324 套纯 JVM 热池（`forkEvery = 0`）+ 147 套 AGP 隔离池（`forkEvery = 1`）；`apps/android/build.gradle.kts` 安全剔除 `META-INF/androidx/**` 与 POI `.xsd` 源码。
- **验证证据（2026-12-25）**：
  - `:reader` 全量单测 `./gradlew.bat :reader:testDebugUnitTest --no-daemon --console=plain`：**471 套件 / 2,892 项测试（2,891 通过、1 跳过、0 失败、0 错误，0 重叠）**，墙钟时间由上轮 `8m 55s` 降至 **`6m 33s`（再降 2m 22s / -26.5%，较初始 `21m 26s` 提速 3.27×）**，其中 324 套纯 JVM 热池累计仅 `13.7s`。
  - `:app` 全量单测 `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`（6 分 57 秒）：**1,171 套件 / 7,469 项测试（7,452 通过、14 跳过、3 失败）**；3 项失败（`KiyoriBottomBarLayoutTest` 大字号图标垂直边距压缩、`KiyoriApplicationSettingsLocalizationTest` 2 项资源化校验）均已定位修复，修复后复测 5 套件（`KiyoriBottomBarLayoutTest`、`KiyoriApplicationSettingsLocalizationTest`、`KiyoriSettingsRebuildTest`、`KiyoriAppearanceCenterTest`、`ChatRowsCacheBenchmarkTest`，共 27 项）全部通过（2 分 45 秒，0 失败）；本轮新增 16 组专项核心单测此前亦全部通过（未在最终 4 行微调后重跑全量 7,469 套件，诚实记录为全量 7,466/7,469 + 失败项 27/27 定向复测通过）。
  - 最终串行构建 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 **3 分 40 秒**），通过全部 3 项打包校验任务；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 **`566,976,715` 字节（`540.71 MiB`）**，SHA-256 为 `2B440E88E562472F44D32C3C4A28C35722C0554717DB5633181B7230C9155A49`，条目数由 `14,303` 降至 `14,243`（`-60`，`other` 净减 `-0.17 MiB`，新增 1.1 万行生产代码带来 DEX `+0.57 MiB`），同时实测证实 AGP `ZFile` 增量打包会重新引入 **`7.58 MiB`（11 处 >4KB）物理 ZIP 空洞**（剔除空洞后真实载荷 `533.13 MiB`）。
  - 治理检查：`check_formal_readiness.py --repository . --require-main` 为 `PASS`；`check_architecture_boundaries.py` 总违例由开发期 663 清理至 `642`（清除全部本轮新增的 `ARCH001`/`ARCH005`/`ARCH050`）。
- **诚实标注的剩余问题与 `verification_pending`**：
  - `EngineId.ANTIGRAVITY` 在仓库中尚无经过核实的官方矢量素材，当前显式呈现几何 `AG` 徽标；`CODEX` / `DEEPSEEK_HARNESS` 复用仓库已核实的 OpenAI / DeepSeek 供应商矢量标识。
  - `verification_pending`：真机/高刷屏渲染与交互验收（设置底栏透底实测、状态栏/刘海/三键导航连续性、按压与焦点反馈、文件多选对比度、主题实时预览与撤销、跨进程 `:reader` / `:webtoapp` / `:nightmare` 实时换肤与语言切换、TalkBack 朗读）及远端 GitHub CI 状态。

## 2026-12-25 深度大规模重构轮次（Batch 1–Batch 6）：高阶设计系统实装、工具箱/文档/音乐/独立阅读与核心域性能及架构治理

- **起点基线**：`a4168149d`（`main` 分支；固定 `versionName = "0.1.0"` / `versionCode = 1`、`applicationId = "com.kiyori"`；不修改子模块 `libraries/terminal`、根 `README.md` / `README.en.md` 与只读参考仓 `D:\10_Project\dsh-Go` `da15c4d81`）。
- **本轮发现的实际问题与受影响路径**：
  1. **设计系统重名冲突与接入不足**：`KiyoriDshPrimitives.KiyoriPageHero` 与 `KiyoriDshLayoutKit.KiyoriPageHero` 同名冲突；`KiyoriSearchCapsule` 缺少点击聚焦与 48dp 清除区、`KiyoriCollapsibleLogBox` 缺少状态恢复/尾部跟随/内置剪贴板与重复点击计时复位、`KiyoriPageHero` 存在 TalkBack 双重朗读、`KiyoriSegmentedPill` 深浅色判定不统一，且多数高阶组件尚未接入高频业务页。
  2. **工具箱与文档中心交互及性能痛点**：工具箱缺少最近使用入口、真实滚动折叠顶栏、分类快筛与分组拖拽排序，分组编辑器混用不透明 `surface` 与 `KiyoriAccentTheme`；文档库每帧重复计算筛选/多选交集、Office 预览滚动反复全文件 SHA-256、手写笔迹 `points + next` 触发 $O(N^2)$ 拷贝。
  3. **音乐中心高频轮询与全页重组**：`MusicLocalLibraryUi` 与 `MusicNavigationDrawer` 每 1000ms 轮询 `snapshotTasks()`（后者还在主线程），本地音乐标签切换设置或前后台时清零重扫，播放进度 `positionSeconds` 每秒 4–10 次触发主页/底栏/播放页/设置抽屉全树重组，歌词字号动画触发布局跳动且全屏 `Offscreen + DstIn` 离屏合成过重。
  4. **独立阅读模块（`:reader`）视觉割裂与性能缺陷**：宿主与阅读内部存在多套表面色与弹窗样式；`BookInfoScreen.kt` 2,557 行巨石文件且通过 `staticCompositionLocalOf` 驱动 400ms 全色板动画引发逐帧全树重排；`ReadBookScreen` 的 `rememberFeatureActivated` 在关闭面板后永久滞留子流采集；`:reader` 全量单测因 `maxParallelForks = 1` 串行排队耗时 21 分 26 秒。
  5. **AI 对话、扩展市场、设置、文件、浏览器与启动热点**：`AIChatScreen` / `ChatArea` 在流式输出与 IME/抽屉拖动时重复读取布局状态并全表重建；`StreamMarkdownRenderer` / 表格 / 代码块在长内容流式下重复解析；`TokenUsageStatisticsScreen` 存在 N+1 Room 查询与主线程模型定价读取；`FileListPane` 存在未取消协程竞态与根目录父路径缺陷；`WebSessionNetworkLogSheet` 组合期 O(11×N) 扫描；`MainActivity.onNewIntent` 重复调用 `setAppContent()` 重建整棵 UI 树；`KiyoriApplication` 在主线程同步执行代理 Keystore 解密且 API 33+ `AUTO` 语言分支被错误覆写。
  6. **APK 增量空洞与构建告警**：旧 `app-debug.apk` 累积 24.25 MiB 增量 ZIP 空洞（17 处 >64KB），`:webtoapp:shell` 存在 3 处 Gradle 10 弃用写法。
- **状态所有者与边界约束**：
  - 延续既有唯一状态所有者：`ToolboxPreferences`（新增 `recent_tool_ids_v1`）、`DocumentLibrary` 选择策略、`PlayerSession` + `BrowserDownloadManager.taskSnapshots`、`ReaderDesign` 零反向依赖注入、`StreamMarkdownRendererState.renderNodes`（以 `derivedStateOf` 派生不可变快照，杜绝双状态源）、`FileManagerSessionStore`、`KiyoriNetworkProxyManager`。
  - 严格保持 `:reader` 不反向依赖 `:app`，保持 `KiyoriDshControlsTest` 20 个产品域零原生控件回归，不修改任何协议、数据库 schema 或离线运行时资产。
- **核心改动（105 个文件：85 修改 + 20 新增；严格有效手写新增代码 `+6,647` 行，其中生产 `+5,379`、测试 `+1,261`、构建 `+7`）**：
  - **Batch 1 — 设计系统与高阶布局组件治理**：解决 `KiyoriPageHero` 重名（原 `KiyoriDshPrimitives.KiyoriPageHero` 迁名为 `KiyoriHeroSummaryCard`），`KiyoriOverviewCard` 委托 `KiyoriDshOverviewCard`；修复 `KiyoriSearchCapsule`、`KiyoriCollapsibleLogBox`、`KiyoriIdentityAvatar`、`KiyoriInstallCapsuleButton`、`KiyoriPageHero`/`KiyoriHeroStat`、`KiyoriListRow`、`KiyoriFilterStrip`、`KiyoriBentoMetricTile`、`KiyoriSegmentedPill`、`KiyoriGlassIconButton` 触控、IME、TalkBack 与状态问题；新增 `KiyoriActionIconStrip`、`KiyoriCompactMetricBar`、双语资源 `strings_dsh_components.xml` 及 10 项 Compose 行为单测。
  - **Batch 2A — 工具箱深度重构**：`ToolboxPreferences` 新增 MRU 最近使用持久化与坏 JSON 容错；`ToolboxCatalog` 统一 `openToolboxEntry` 启动入口；`ToolboxPage` / `ToolboxToolList` 接入真实滚动 `KiyoriCollapsingSettingsHeader`、`KiyoriFilterStrip` 分类快筛、最近使用区、虚拟化搜索与统一动作抽屉；`ToolboxGroupManager` 接入 `sh.calvin.reorderable` 拖拽排序；`ToolboxGroupEditor` / `ToolboxLibrary` / `ToolboxMoveToolsDrawer` / `AiDrawerToolShortcuts` 统一晨雾玻璃与高阶组件；新增 `ToolboxRefactorTest`。
  - **Batch 2B — 文档中心深度重构**：`DocumentListPolicy` 新增零分配 `countDocumentRecords` 与 `@Immutable DocumentLibraryDisplayItem` 预解析投影；`DocumentLibraryScreen` / `DocumentLibraryDrawers` / `DocumentLibraryFileActions` / `DocumentHomeScreen` 接入 `Set<String>` 记忆化选择交集（同步排除已隐藏项）、内联 `KiyoriSearchCapsule` 与格式 `KiyoriFilterStrip`；`DocumentPreview` 新增有界 `DocumentLocalFileIdentityCache`（按 `(key|path, length, lastModified)` 复用免重复全文件 SHA-256）；`DocumentInkLayer` 新增 `DocumentInkStrokeDraftBuffer` 消除 $O(N^2)$ 拷贝；去重 `DocumentOfficeChrome` 调色板；新增 `DocumentRefactorTest`。
  - **Batch 3 — 音乐中心深度重构**：`MusicLocalLibraryUi` / `MusicNavigationDrawer` 彻底移除 1000ms 轮询，改为生命周期感知订阅 `BrowserDownloadManager.taskSnapshots` 并按状态即发 + 1%/64KB 分桶防抖；`MusicLocalMetadata` 新增 512 标签 + 256 封面有界 LRU 缓存并保留前后台扫描结果；`MusicCoverPalette` 支持本地音频封面流光提取；`MusicLyricsView` 新增 ±0.15s 双语匹配、GPU `graphicsLayer` 缩放替代字号跳动与轻量边缘遮罩替代离屏合成；`MusicPlayerPage` / `MusicPlaybackUi` / `MusicPlayerSettingsDrawer` / `MusicSettingsPage` / `MusicDownloads` / `MusicSearchUi` 通过 `MusicLowFreqPlaybackState` 与进度叶节点彻底隔离高频播放进度重组，歌单队列接入拖拽排序与 `KiyoriSearchCapsule`；新增 `MusicRefactorTest`。
  - **Batch 4 — 独立阅读模块（`:reader`）深度重构**：新增无反向依赖的 `ReaderMistTokens` 与 `ReaderMistChrome.kt` 并由 `KiyoriApplication` 注入；统一 `AppScaffold`（禁用液态玻璃时不再白白分配 3 组 Backdrop）、`GlassTopAppBar`、`GlassMediumFlexibleTopAppBar`、`GlassCard`、`SplicedColumnGroup`、`SearchBar`、`ReaderSettingsPage`、`AppModalBottomSheet`、`SettingItemDivider`、`AppTheme`、`KiyoriReaderChrome`、`ReaderHostAiChatActivity`；修复 `BookInfoScreen` 400ms 全色板重排并按职责拆分为 `BookInfoHeaderComponents`、`BookInfoActionComponents`、`BookInfoMetadataSections`、`BookInfoDialogs`；修复 `ReadBookScreen` 关闭抽屉后的子流滞留；清理 `BookshelfScreen` / `BookshelfConfigSheet` / `ExploreScreen` / `SearchScreen`；新增 `ReaderMistTokensTest` 并修复既有 `ReaderPresentationTest` 过期断言。
  - **Batch 5A/5B — AI 对话、扩展市场、设置、文件管理与浏览器重构**：新增 `ChatRowsCache`（dsh-Go O(1) 尾部增量复用）与 `ChatAutoFollowController`（24dp 容差不打断历史回看）；`AIChatScreen` / `ChatArea` / `ChatScrollNavigator` / `ChatHistorySelector` / `KiyoriAiDrawer` 延迟读取 IME/抽屉位移并消除 `.getOrThrow()` 风险；`StreamMarkdownRenderer` 以 `derivedStateOf` 派生 `MarkdownNodeSnapshotList` 并按节点隔离可见性，`EnhancedTableBlock` / `EnhancedCodeBlock` / `CanvasMonospaceCodeBlockBody` 接入增量解析、2,000 条高亮 LRU 与后台线程高亮；扩展市场（`MarketBrowseList` / `UnifiedMarketDetailScreen` / `UnifiedMarketAuthorScreen` / `ScriptExecutionDialog` / `MCPConfigScreen` / `SkillConfigScreen` / `PluginTabContent` / `PackageCategoryFilterRow`）全量接入 `KiyoriDshLayoutKit` 并修复详情页切换 Tab 销毁 `LazyColumn` 缺陷；`KiyoriSettingsHomePage`、`TokenUsageStatisticsScreen`（消除 N+1 与主线程 IO）、`EngineManagementPage`、`AntigravitySettings`、`FileListPane`（修复协程竞态与父路径）、`FileListItem` / `FileManagerDualPane` / `FileManagerCategoryScreen` / `FileManagerThumbnail`、`WebSessionNetworkLogSheet`（单趟 O(N) 后台快照）全面重构；新增 `ChatRowsCacheTest`、`MarkdownIncrementalCacheTest`、`FileListPaneParentPathTest`、`MarketBrowseGroupingTest`、`WebSessionNetworkLogSnapshotTest`。
  - **Batch 6 — 启动、构建、测试并行与 APK 治理**：修复 `MainActivity.onNewIntent` 重复 `setAppContent()`、主线程快捷方式清理、`KiyoriApplication` 重复 OpenMP 初始化、主线程代理/Keystore 解密与 API 33+ `AUTO` 语言锁死；`libraries/reader/app/build.gradle.kts` 保留 `forkEvery = 1` 同时开启硬件感知 4 进程并行单测（21 分 26 秒 → **8 分 55 秒**，提速 **2.40×**）；修复 `:webtoapp:shell` 3 处 Gradle 10 弃用；`apps/android/build.gradle.kts` 排除 `google/protobuf/*.proto` 与 `META-INF/{maven,proguard,com.android.tools}/**` 并清除旧 APK 24.25 MiB 增量 ZIP 空洞。
- **验证证据（2026-12-25）**：
  - `:app` 全量单测 `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`（4 分 12 秒）：**1,165 个测试套件、7,431 项测试**（7,416 通过、14 跳过、1 失败：`VisualAnswerInteractionTest.lateCalculatorInOneLongAnswerOwnsTouch`）；根因系 `StreamMarkdownRendererState.renderNodesSnapshot` 手动发布与直接修改 `renderNodes` 产生双状态源，改为 `derivedStateOf` 派生后复测 `VisualAnswerInteractionTest`（14/14）、`MarkdownIncrementalCacheTest`、`ChatRowsCacheTest` 全部通过（2 分 31 秒，0 失败）；16 组覆盖全部改造批次的定向单测（122 项，含 `KiyoriDshControlsTest` 20 域守卫与 `KiyoriDshLayoutKitTest`）全部通过。
  - `:reader` 全量单测 `./gradlew.bat :reader:testDebugUnitTest --no-daemon --console=plain`：首轮（单进程 21 分 26 秒）2,885 项暴露 1 项既有历史失败 `ReaderPresentationTest`；修复测试并启用 `forkEvery = 1` + 硬件感知 `maxParallelForks = 4` 后复跑全量 **470 个测试套件、2,885 项测试（2,884 通过、1 跳过、0 失败、0 错误）**，耗时 **8 分 55 秒**（提速 **2.40×**）。
  - 串行构建 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 **3 分 30 秒**），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 **`558,620,217` 字节（`532.74 MiB`）**，较基线 `583,863,020` 字节（`556.82 MiB`）实降 **`-25,242,803` 字节（`-24.07 MiB` / `-4.32%`）**，ZIP 空洞由 `24.25 MiB` 归零至 `0.00 MiB`，SHA-256 为 `AA1CE6348D09CB852A963611E5C3C34B677E4FC4FBA5FAB9FEC9A33DA2F14E20`。
  - `python -B ci/script/check_formal_readiness.py --repository . --require-main` 为 `PASS`，`git diff --check` 通过。
- **风险、回滚与剩余未完成范围（`verification_pending`）**：
  - 回滚点：起点基线 `a4168149d`，本轮按职责拆分清晰提交，任意子域可独立审阅与回退。
  - **已确认但本轮未修改的边界**：`debugCompileClasspath`/`debugRuntimeClasspath` 配置期解析告警来源于上游 `io.objectbox:objectbox-gradle-plugin:5.4.2`（遵守不擅自升级依赖原则）；`build/android/app/outputs/apk/debug/app-debug.apk` 的主要固定载荷（native 187.75 MiB、assets 171.90 MiB、Debug DEX 151.98 MiB）对应离线 Office/Ubuntu/FFmpeg/ONNX/Mihomo 运行时，不可删除功能或改为联网下载；`check_architecture_boundaries.py` 存在 631 条历史既有基线与 `ReaderHostAiChatActivity`/`KiyoriReaderChrome` 的 `ARCH005` 规则记录待下轮统筹治理。
  - **`verification_pending`**：真机/高刷屏渲染与交互验收（含 IME 键盘避让、预测性返回、TalkBack 朗读、音乐后台切歌与桌面歌词、`:reader` 跨进程实时外观切换、冷启动真实耗时与帧率剖析）及远端 GitHub CI 状态。

## 2026-12-25 自动化迭代第 3 轮（Wave 3B + Wave 4 + Wave 5）：dsh-Go 布局套件与全应用 20 个领域 100% 零原生控件收口

- **起点基线**：`b02f9827d`（`main` 分支；固定 `versionName = "0.1.0"` / `versionCode = 1`，不修改子模块 `libraries/terminal` 与根 `README.md` / `README.en.md`）。
- **自动化接力总台账（Wave 1–Wave 6）**：
  - `[done]` **Wave 1**：测试与构建硬件提速 + 临时垃圾清理 + `KiyoriDshControls` 统一控件库 + 文档/音乐/阅读桥接/语音/虚拟形象控件。
  - `[done]` **Wave 2**：全工具箱 100% 晨雾玻璃与 `KiyoriDshControls` 收口。
  - `[done]` **Wave 3A & 3B（本轮完成 3B）**：记忆知识库、工作流、扩展与市场（`feature/extensions`）、番剧（`feature/anime`）、哔哩哔哩（`feature/bilibili`）与播放器（`feature/player`）全量收口至晨雾玻璃与 `KiyoriDshControls`。
  - `[done]` **Wave 4（本轮完成）**：AI 对话主域（`feature/chat` 全部 29 个含原生控件文件：审批抽屉、工具执行检查器、时间线、搜索结果卡、导出/分享弹窗、子智能体设置、工作台与代码编辑器等）、悬浮窗（`feature/floating`）与浏览器抽屉（`feature/browser`）全量收口。
  - `[done]` **Wave 5（本轮完成核心收口）**：设置剩余深层子页（`feature/settings` 20 个文件）、文件管理全部抽屉/弹窗与密码管理箱（`feature/files`）、文档剩余滑块/芯片/办公表（`feature/documents`）、引擎面板（`ui/engines`）、开源许可（`feature/about`）、演示/扫码/令牌控制台/GitHub 登录（`feature/demo`、`feature/scanner`、`feature/token`、`feature/github`）全量收口，并在 `KiyoriDshControlsTest` 锁定全部 **20 个产品域** 零回归。
  - `[pending]` **Wave 6（下轮起点）**：全仓性能热点（重组/启动/大列表）、Gradle 配置期依赖解析警告排查（`debugCompileClasspath` / `debugRuntimeClasspath`）、死代码与冗余资源清理、APK 体积压降专项与核心枢纽页进一步接入 `KiyoriDshLayoutKit` 高阶布局原语。
- **核心改动（127 个源码与测试文件）**：
  - **移植 dsh-Go 高阶布局套件（`KiyoriDshLayoutKit.kt` + `KiyoriDshLayoutKitTest.kt`）**：
    - 对照 `d:\10_Project\dsh-Go\app\lib\ui\common\{overview_card,page_hero,list_page_row,search_capsule}.dart` 与 `ui/{plugins/plugin_widgets,workshop/workshop_widgets}.dart`，实现 `KiyoriDshOverviewCard`、`KiyoriStatusDot`（语义色与显式色重载）、`KiyoriPageHero` / `KiyoriHeroStat`（`kiyoriSplitHeroValueUnit` 数值/单位自动拆分）、`KiyoriListRow` / `KiyoriListDivider`、`KiyoriSearchCapsule`、`KiyoriIdentityAvatar`（`kiyoriIdentityPaletteIndex` / `kiyoriIdentityInitial` 确定性粉彩首字方徽章）、`KiyoriInstallCapsuleButton`、`KiyoriInlineBadge`、`KiyoriCollapsibleLogBox`、`KiyoriFilterStrip` 与 `KiyoriBentoMetricTile`；
    - 率先在 `ExternalHttpChatSettingsScreen`（`KiyoriDshOverviewCard` + `KiyoriStatusDot`）与 `PackageItem`（`KiyoriIdentityAvatar`）落地接入。
  - **Wave 3B — 扩展市场与影音域（35 个文件）**：
    - `feature/extensions`（18 个文件）：`MCPPackageDetailsDialog`、`PackageDetailsDialog`、`ScriptExecutionDialog`、`MarketManageComponents`、`PackageItem`、`MarketBrowseControls`、`UnifiedMarketDetailScreen`、`EngineToolConnectionPage`、`MCPConfigScreen`、`PackageTabContent`、`PluginTabContent`、`SkillConfigScreen`、`UnifiedMarketAuthorScreen`、`ArtifactPublishScreen`、`RepoMarketPublishScreen`、`UnifiedMarketDetailEntryScreen`、`UnifiedMarketScreen`、`MCPCommandsEditDialog` 全量切换 `KiyoriGlassCard` / `KiyoriSwitch` / `KiyoriCapsuleChip`（保留 `PackageManagerScreen` 的 `PrimaryTabRow` 以保持 `Role.Tab` 语义）；
    - `feature/anime`（10 个文件）：全量切换 `KiyoriSwitch` / `KiyoriCapsuleChip`（保留 `AnimeDetail` 的 `PrimaryTabRow` 与 `package-ownership.toml` 边界）；
    - `feature/bilibili`（4 个文件）与 `feature/player`（4 个文件）：`BiliTopBar` 升级透明晨雾顶栏 + `KiyoriGlassIconButton` + `mist.cardHairline`，`BangumiCoverCard` 与 `BiliDetailContent` 切换 `KiyoriGlassCard`，`PlayerPanels` / `PlayerControls` / `PlayerExperienceSettingsContent` / `PlayerFrameInterpolationPanel` 全面切换 `KiyoriSlider` / `KiyoriSwitch` / `KiyoriCapsuleChip`。
  - **Wave 4 — 浏览器、悬浮窗与 AI 对话主域（41 个文件）**：
    - `feature/browser`（9 个文件）与 `feature/floating`（3 个文件）：全部浏览器抽屉切换 `KiyoriSwitch` / `KiyoriCapsuleChip` 与 `mist.sheetFallbackFill`；悬浮聊天窗、附件面板与悬浮结果条切换 `KiyoriGlassCard` 与晨雾底面；
    - `feature/chat`（29 个文件）：`ChatArea`、`ChatHistorySelectorComponents`、`ExportDialogs`、`MessageEditor`、`ShareImagePreviewDialog`、`SharedFileTargetDialog`、`SubagentSettingsSheet`、`VirtualDisplayHeaderControl`、`WorkspaceChangeConfirmDialog`、`EngineApprovalSheet`（多行选项卡升级可选中 `KiyoriGlassCard`）、全部 9 类搜索/设备/天气/工具执行结果展示与检查器/时间线抽屉、`BubbleUserMessageComposable`、`AgentChatInputSection`、`ClassicChatSettingsBar`、`PendingMessageQueuePanel`、`ToolPromptManagerDialog`、`ConversationWorkbench`、`WorkspaceComponents`、`WorkspaceSetup`、`KiyoriCodeEditorStudio` 全面清零原生 `Card` / `OutlinedCard` / `Slider` / `Switch` / `FilterChip`。
  - **Wave 5 — 设置、文件、文档、引擎与其余独立页（44 个文件）**：
    - `feature/settings`（20 个文件）：`BackupDialogs`、`CharacterCardDialog`、`CharacterCardAssignDialog`、`CharacterGroupAssignDialog`、`ColorPickerDialog`、`KiyoriSettingsSectionPrimitives`、`ThemeSettingsComponents`、`UpstreamModelPickerSheet`、`ChatHistorySettingsScreen`、`ContextSummarySettingsScreen`、`CustomEmojiManagementScreen`、`EnvironmentVariablesScreen`、`ExternalHttpChatSettingsScreen`、`ModelConfigScreen`、`ModelPromptsSettingsScreen`、`TokenUsageStatisticsScreen`、`TtsEditorPanels`、`AdvancedSettingsSection`、`ModelApiSettingsSection`、`ModelParametersSection`、`ThemeSettingsBubbleStyleSection`、`ThemeSettingsCoreSections`、`ThemeSettingsFontAvatarSections` 全部清零原生控件；
    - `feature/files`（8 个文件）、`feature/documents`（6 个文件）、`ui/engines`（2 个文件）、`feature/about`、`feature/demo`（2 个文件）、`feature/scanner`、`feature/token`、`feature/github`：全量切换 `KiyoriGlassCard` / `KiyoriSlider` / `KiyoriSwitch` / `KiyoriCapsuleChip`，同步将最后 3 处实底 `TopAppBar`（`FileManagerArchivePasswordVaultUi`、`FileManagerCategoryScreen` 目录选择器、`GitHubLoginWebViewDialog`）升级为晨雾顶栏。
  - **全应用 20 域零回归契约守卫与单测优化**：
    - `KiyoriDshControlsTest.kt` 扩展为全应用 20 个域（`feature/about` 至 `feature/workflows` + `ui/engines`）零回归守卫，同时锁定 `Slider` / `Switch` / `FilterChip` 与 `Card` / `ElevatedCard` / `OutlinedCard`（仅保留 3 个记录在案的专用底层手势/画布组件豁免）；
    - `KiyoriAccountInputDialogTest.kt` 复用单张离屏 `frameBitmap`/`frameCanvas` 并在 `close()` 释放，消除每次交互 4 次原生位图分配抖动；`KiyoriSettingsDesignContractTest.kt` 同步认可 `BangumiScreen` 迁移至 `KiyoriGlassCard`。
- **验证证据（2026-12-25）**：
  - 全量单测 `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` 对最终生产代码完成 7,383 项测试：7,367 通过、14 跳过、2 失败（均在测试文件内：`KiyoriSettingsDesignContractTest:176` 旧静态字符串断言与 `KiyoriAccountInputDialogTest` 跳帧草稿）；修复两份测试文件后（生产代码 `:app:compileDebugKotlin UP-TO-DATE` 未再改动），复跑定向验证 `./gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.app.ai.shell.KiyoriAccountInputDialogTest" --tests "com.kiyori.feature.settings.KiyoriSettingsDesignContractTest" --tests "com.kiyori.ui.components.KiyoriDshControlsTest" --tests "com.kiyori.ui.components.KiyoriDshLayoutKitTest" --no-daemon --console=plain` 全部通过（0 失败、0 错误）。
  - 串行构建 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 **2 分 21 秒**），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 `583,863,020` 字节，SHA-256 为 `A18495EA957688D6AFA7C3FBC342E50401B44E5E792EE4EDE76AB936B31BA0F7`。
  - `python -B ci/script/check_formal_readiness.py --repository . --require-main` 为 `PASS`，`git diff --check` 通过。
- **尚未验证（`verification_pending`）**：真机像素对比与交互体验、IME 联动、TalkBack、跨进程实时主题切换、Gradle 配置期解析排查与 APK 瘦身实测及远端 GitHub CI 状态。

## 2026-12-25 自动化迭代第 2 轮（Wave 2 + Wave 3A）：全工具箱、知识库与工作流零原生控件收口及 AnimeScreenTest 2.2× 提速

- **起点基线**：`361c38dce`（`main` 分支；固定 `versionName = "0.1.0"` / `versionCode = 1`，不修改子模块 `libraries/terminal` 与根 `README.md` / `README.en.md`）。
- **自动化接力总台账（Wave 1–Wave 6，供后续自动迭代按波次推进）**：
  - `[done]` **Wave 1**：测试与构建硬件提速 + 临时垃圾清理 + `KiyoriDshControls` 统一控件库 + 文档（`feature/documents`）+ 音乐（`feature/toolbox/music`）+ 阅读桥接 + 语音工作台 + 虚拟形象参数控件。
  - `[done]` **Wave 2（本轮完成）**：图片编辑（`imageprocessing`）、剪辑（`ffmpegtoolbox`）、题库（`questionbank`）、天气（`weather`）、性能监控（`performance`）及全部其余工具箱子页（`ToolboxGroupEditor` / `ToolboxLibrary` / `AppPermissions` / `SqlViewer` / `LogConsole` / `ShellExecutor` / `ToolTester` / `DefaultAssistantGuide` / `UIDebugger` / `RuntimePerformance` / `StreamMarkdownDemo`）全量晨雾玻璃与 `KiyoriDshControls` 收口。
  - `[in_progress]` **Wave 3**：
    - `[done]` **Wave 3A（本轮提前完成）**：记忆与知识库（`feature/knowledge` 12 处 UI/弹窗/抽屉）与工作流（`feature/workflows` 列表/详情/定时/连线/画布缩放标）全量收口至晨雾玻璃与 `KiyoriDshControls`，并新增 `KiyoriDshControlsTest` 零回归契约守卫锁定 `feature/toolbox`、`feature/knowledge`、`feature/workflows` 禁止回退至原生 `Slider`/`Switch`/`FilterChip`。
    - `[pending]` **Wave 3B（下轮起点）**：扩展与市场（`feature/extensions` 45 个 UI 文件）、番剧（`feature/anime`）、哔哩哔哩（`feature/bilibili`）与播放器（`feature/player`）深度重构与缺陷排查。
  - `[pending]` **Wave 4**：AI 对话主域（`feature/chat` 130 处 UI 组件/气泡/工具卡/输入框/历史抽屉/五页签详情）、悬浮窗与语音球（`feature/floating`）及浏览器（`feature/browser`）深度重构。
  - `[pending]` **Wave 5**：设置剩余深层子页（`feature/settings` 剩余 20 处原生 `Card`/`Slider`）、文件管理细节、全应用文案/名称规范化与暗色/大字号/窄屏视觉回归审计。
  - `[pending]` **Wave 6**：全仓性能热点（重组/启动/大列表）、死代码与冗余资源清理、APK 体积压降专项与全量契约测试补强。
- **核心改动（50 个源码与测试文件）**：
  - **共享顶栏与状态栏透明化**：`KiyoriTopBarActions.kt` 为 `KiyoriStatusBarSurface` 增加可选 `color` 参数，消除 `QbTopBar` 与 `StudioHubView` 顶部状态栏实底色块，实现完整 edge-to-edge 晨雾底景穿透。
  - **全工具箱 100% 统一 dsh-Go 晨雾玻璃与控件（Wave 2）**：
    - 图片编辑（`imageprocessing`）：`ImageEditorScreen`（全屏晨雾底景、透明顶栏 + `KiyoriGlassIconButton`、创作主卡/三列快捷瓷贴/草稿卡切换 `KiyoriGlassCard`、空草稿接入 `KiyoriEmptyState`、新建画布弹窗切换 `KiyoriCapsuleChip`）、`EditorExportSheet`、`EditorCanvasStage`、`EditorToolPanels`（`NumericSliderRow` 统一切换 `KiyoriSlider`，全量 29 处 `FilterChip` 与 9 处 `Switch` 切换为 `KiyoriCapsuleChip` / `KiyoriSwitch`，AI 超分模型选择器切换为 `KiyoriGlassCard`）；
    - 剪辑 / Media Studio（`ffmpegtoolbox`）：`StudioHubView`（透明状态栏 + `KiyoriGlassIconButton` + `KiyoriGlassCard` 快捷瓷贴与草稿卡）、`StudioExportSheet`、`StudioInspectorPanels`（`UndoableLabeledSlider` 统一切换 `KiyoriSlider`，全量 15 处 `FilterChip` 与 6 处 `Switch` 切换为 `KiyoriCapsuleChip` / `KiyoriSwitch`）；
    - 性能监控（`performance`）：`PerformanceMonitorScreen`（全屏晨雾底景、透明顶栏 + `KiyoriGlassIconButton`、标签栏升级 `KiyoriSegmentedPill`、悬浮窗与权限弹窗全量切换 `KiyoriSwitch` / `KiyoriSlider` / `KiyoriCapsuleChip`）、`MonitorAppGameTab`、`MonitorOverviewTab`、`MonitorRecordsTab`；
    - 题库（`questionbank`）：`QuestionBankSharedUi`（`QbTopBar` 升级透明晨雾顶栏 + `KiyoriGlassIconButton` + `0.5dp` 发丝线）、`QuestionBankLibraryTab` / `QuestionBankSearchTab` / `QuestionBankManageTab` / `QuestionBankPracticeScreen` / `QuestionBankAiTab`（全部 `groupedPage` / `card` 实底切换至 `kiyoriMistBackdrop` 与 `mist.cardFill`，补齐 `LocalContentColor` 与 `KiyoriSwitch`）；
    - 天气与全部其余工具箱子页：`WeatherCityManageScreen`、`ToolboxGroupEditor`、`ToolboxLibrary`、`AppPermissionsScreen`、`SqlViewerScreen`、`LogConsoleScreen`、`RuntimePerformanceScreen`、`StreamMarkdownDemo`、`ShellExecutorScreen`、`ToolTesterScreen`、`DefaultAssistantGuideScreen`（接入全屏晨雾底景与 `KiyoriGlassCard`）、`UIDebuggerComponents`、`ActivityMonitorPanel`。
  - **记忆知识库与工作流全量收口（Wave 3A）**：
    - `feature/knowledge`（12 个文件）：`MemoryLibraryContent`、`MemoryDetailPane`、`MemoryDiaryList`、`MemoryFilterSheet`、`MemoryFolderBrowser`、`EditMemoryDialog`、`MemoryCurationDialogs`、`MemoryDialogs`、`MemoryLibrarySettingsSheet`、`MemoryReviewSheet`、`MemorySearchSimulationDialog`、`DiaryViewDialog` 全面清零原生 `Card` / `Slider` / `Switch` / `FilterChip`；
    - `feature/workflows`（5 个文件）：`WorkflowListScreen`、`WorkflowDetailScreen`、`ScheduleConfigDialog`、`ConnectionMenu`、`GridWorkflowCanvas` 统一升级至 `KiyoriGlassCard`（含 `KiyoriSurfaceTier.CHROME` 悬浮提示标签）与 `KiyoriSwitch`。
  - **慢测试优化与契约守卫**：
    - `AnimeScreenTest.kt`：`settle()` 保持完整 `12×100ms` 动画时钟与布局推进，收敛软件光栅化绘制至首/中/末帧（3 次替代 12 次）；`awaitText` / `awaitNoText` 轮询改用单帧 `pumpFrame` 并在命中后统一 `settle()`；`screenshot()` 复用离屏 `frameBitmap`/`frameCanvas` 并通过 `-Dkiyori.anime.writeScreenshots=true` 按需落盘 PNG，耗时由 **141.35s 降至 63.92s（提速 2.2×，节省 77.4s 关键路径）**；
    - `KiyoriDshControlsTest.kt`：新增永久零回归契约单测，守护 `feature/toolbox`、`feature/knowledge`、`feature/workflows` 禁止回退至原生 Material3 `Slider` / `Switch` / `FilterChip`。
- **验证证据（2026-12-25）**：
  - `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` 通过：1,156 个测试套件共 7,380 项，**7,366 通过、14 跳过、0 失败、0 错误**；`AnimeScreenTest` 实测 **63.92s**（原 141.35s，提速 **2.2×**）。
  - `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 **2 分 23 秒**），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 `583,863,018` 字节，SHA-256 为 `A44B40C17A9D8813C1AC04A52DD80472A67373772CDF0F1D082870752A0082FC`。
  - `python -B ci/script/check_formal_readiness.py --repository . --require-main` 为 `PASS`，`git diff --check` 通过。
- **尚未验证（`verification_pending`）**：真机渲染与交互对比、IME 联动、TalkBack、跨进程实时主题切换、APK 资源/依赖瘦身实测及远端 GitHub CI 状态。

## 2026-12-25 自动化迭代第 1 轮（Wave 1）：构建单测提速、统一 dsh-Go 控件库与文档/音乐/阅读/语音重构

- **起点基线**：`2b67f614c`（`main` 分支；固定 `versionName = "0.1.0"` / `versionCode = 1`，不修改子模块 `libraries/terminal` 与根 `README.md` / `README.en.md`）。
- **自动化接力总台账（Wave 1–Wave 6，供后续每小时自动迭代按波次推进）**：
  - `[done]` **Wave 1（本轮）**：测试与构建硬件提速 + 临时垃圾清理 + `KiyoriDshControls` 统一控件库 + 文档工作台（`feature/documents`）+ 音乐播放器（`feature/toolbox/music`）+ 内置阅读桥接（`KiyoriReaderChrome` / `ReaderHostAiChatActivity`）+ 语音工作台（`speechtotext` / `texttospeech` / `ui/speech`）+ 虚拟形象参数控件（`feature/assistant`）。
  - `[pending]` **Wave 2**：图片编辑（`imageprocessing`）、剪辑（`ffmpegtoolbox`）、题库（`questionbank`）、天气（`weather`）与性能监控（`performance`）深度重构（消除剩余原生 `Slider` / `Switch` / `Card` / `FilterChip` 并统一顶栏与抽屉）。
  - `[pending]` **Wave 3**：记忆与知识库（`knowledge`）、工作流（`workflows`）、扩展与市场（`extensions`）、番剧/哔哩哔哩/播放器（`anime` / `bilibili` / `player`）深度重构与缺陷排查。
  - `[pending]` **Wave 4**：AI 对话主域（`chat` 130 处 UI 组件/气泡/工具卡/输入框/历史抽屉/五页签详情）、悬浮窗与语音球（`floating`）及浏览器（`browser`）深度重构。
  - `[pending]` **Wave 5**：设置剩余深层子页（`settings` 剩余 20 处原生 `Card`/`Slider`）、文件管理细节、全应用文案/名称规范化与暗色/大字号/窄屏视觉回归审计。
  - `[pending]` **Wave 6**：全仓性能热点（重组/启动/大列表）、死代码与冗余资源清理、APK 体积压降专项与全量契约测试补强。
- **核心改动**：
  - **测试/构建提速与真实性能 Bug 修复**：
    - `apps/android/build.gradle.kts` & `gradle.properties`：启用硬件感知 4 进程常驻热并行单测（`maxParallelForks`，支持 `-Pkiyori.test.maxParallelForks` 覆盖，去除高频冷启动的 `forkEvery` 轮换），并将 Gradle/Kotlin 守护进程内存调优至 12 GB / 6 GB + G1GC；
    - `DocumentNovelTypesetting.kt`：修复 Android 15（API 35）中文两端对齐在长文本下触发 $O(N^2)$ 整块重复测量的真实性能缺陷，改为按自然段局部二分校正后统一构建，`DocumentNovelTypesettingTest` 从 **41.84s 降至 18.24s（提速 2.3×）**；
    - `EditorIncrementalLayoutTest.kt`：将 Mockito `mockConstruction(SpannableStringBuilder)` 百万级 `charAt` 反射拦截切换为 Robolectric 真实 Android `SpannableStringBuilder`，单测耗时从 **90.90s 降至 3.63s（提速 25×）**；
    - `AnimeScreenTest.kt`：在 `Host` 内复用单张离屏 `Bitmap` + `Canvas` 并于 `close()` 释放，消除每次 `settle()` 12 次全屏位图分配 GC 抖动；
    - 清理仓库 `build/` 根下 18 项陈旧临时日志/JSON/TXT 与 `build/work/` 缓存（释放约 **1.8 GB** 磁盘空间，未触碰根 `work/` 恢复证据）。
  - **统一 dsh-Go 晨雾玻璃控件库（`KiyoriDshControls.kt` + `KiyoriDshControlsTest.kt`）**：
    - 新增 `KiyoriGlassCard`、`KiyoriSwitch`（对齐 dsh-Go 等大圆钮 + WCAG 对比度守卫）、`KiyoriSlider` / `KiyoriSliderRow`（圆角细轨道 + 悬浮发丝圆钮 + 等宽数字胶囊）、`KiyoriFloatingTopBar`、`KiyoriSectionHeader`、`KiyoriEmptyState`、`KiyoriStatusChip`、`KiyoriCapsuleChip`、`KiyoriInlineNotice`、`KiyoriSheetHeader` / `KiyoriSheetIconButton` / `KiyoriSheetActionRow`、`KiyoriPrimaryButton`；
    - `KiyoriSettingsControls.kt` 的 `KiyoriSettingsSwitchRow` 与 `KiyoriSettingsSliderRow` 切换为统一 `KiyoriSwitch` / `KiyoriSlider`，全应用设置页同步受益。
  - **文档、音乐、阅读、语音与助手模块重构**：
    - 文档工作台：升级 `DocumentLibraryScreen`（修复多选顶栏硬编码 `Color.White` / `Color.Black` 暗色缺陷，接入全屏晨雾底景与 `KiyoriSegmentedPill`）、`DocumentTopBar`、`DocumentLibraryDrawers`、`DocumentWindowsScreen`、`DocumentReaderSlider`、`DocumentNovelStyleDrawer`、`DocumentNovelPresetEditor`、`DocumentAiPanel`、`DocumentOfficeChrome`（`rememberDocumentOfficePalette` 改由晨雾色阶推导）、`DocumentOfficeTableDialog`、`DocumentPageOutputsDialog`、`DocumentViewerShell`；
    - 音乐播放器：升级 `MusicPlayerPage`（全屏晨雾底景 + `KiyoriCapsuleChip`）、`MusicSearchUi`（透明悬浮顶栏 + `KiyoriGlassIconButton`）、`MusicDiscoveryUi`、`MusicDownloads`（`KiyoriSegmentedPill` + `KiyoriEmptyState` + `KiyoriInlineNotice`）、`MusicDrawers`（`32dp` 圆形关闭键 + `0.5dp` 发丝线）、`MusicPlayerSettingsDrawer`、`MusicSettingsPage`、`MusicDesktopLyricSettings`、`MusicListToolbar`；
    - 内置阅读与语音/助手：`KiyoriReaderChrome` 为传统 `BottomSheetDialog` 补充 `28dp` 顶圆角与 `36×4dp` 拉柄、`ReaderHostAiChatActivity`（登记 `package-ownership.toml` 后接入晨雾顶栏与上下文卡片）、`SpeechToTextScreen`、`TtsWorkbenchScreen`、`TtsAudioPreview`、`SherpaSttModelCard`、`AvatarConfigSection`（15 处滑块与开关收口至 `AvatarParamSlider` + `KiyoriSlider` / `KiyoriSwitch`）、`VoiceAutoAttachComponents`。
- **验证证据（2026-12-25）**：
  - `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` 通过（耗时 **5 分 57 秒**，较上一轮 **9 分 03 秒** 节省 **3 分 06 秒 / 提速 34%**）：1,156 个测试套件共 7,379 项，**7,365 通过、14 跳过、0 失败、0 错误**。
  - `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 **2 分 28 秒**），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 `583,863,025` 字节，SHA-256 为 `FA66138305FA24DB7E0B0DCB4FC331F78765A1805EB91B3FFFC3D2CCDA3AD70C`。
  - `python -B ci/script/check_formal_readiness.py --repository . --require-main` 为 `PASS`，`git diff --check` 通过。
- **尚未验证（`verification_pending`）**：真机渲染与交互对比、IME 联动、TalkBack、跨进程实时主题切换、APK 资源/依赖瘦身实测及远端 GitHub CI 状态。

## 2026-12-25 深度二次重构：全局抽屉、首页体验修正、终端桥接与全工具链补齐

- **起点基线**：`b65dc1b33`（`main` 分支，较远端 `origin/main` `26275c092` 领先 1 个提交；不改 `versionName = "0.1.0"` / `versionCode = 1`、包名、持久化格式、子模块 `libraries/terminal` 及根 `README.md` / `README.en.md`）。
- **核心改动（49 个文件，含删除无调用的 `CreateScriptDialog.kt`）**：
  - **侧栏与全部底部抽屉底座**：`KiyoriModalSideDrawer` 切换为 dsh-Go 非透明 `sheetFallbackFill`（`#F6F9FE` / `#232730`）+ 柔和晨雾底景、`0.5dp` 侧边发丝线与顶部高光，彻底解决 AI 对话左抽屉过透问题；同步升级 `KiyoriNavigationDrawerContent`、`KiyoriDraggableBottomDrawer`、`KiyoriDrawerScaffold`（dsh-Go `32dp` 圆形关闭钮与滚动羽化顶分割线）与 `KiyoriToolboxDrawer`，自动覆盖全应用 50+ 底部抽屉。
  - **用户逐项指定回归与结构修正**：
    - 文件管理首页（`KiyoriFileHomePage`）：`文件类型` 与 `快捷访问` 恢复一行 4 图标默认网格（仅在 `<260dp` 或大字号 `>=1.45f` 下回落），并升级长按操作抽屉与项目目录卡片至晨雾玻璃；
    - 设置首页（`KiyoriSettingsHomePage` + `KiyoriSettingsIconBadge`）：移除四个分组左上角分组标题，12 个入口图标全部切换为 `KiyoriSettingsHomeIconPalette` 的 12 种互不相同语义色；
    - 负一屏（`KiyoriMinusOnePage`）：`收藏 / 书签 / 历史 / 下载` 恢复为 4 张独立大卡片（`72dp` 最低高度、`20dp` 圆角、语义渐变与 `tnum` 计数）；
    - AI 对话 → 扩展（`PackageManagerHeader` / `PackageManagerScreen` / `PackageTabContent` / `PackageEnvironmentVariablesSheet` / `PluginTabContent` / `MCPConfigScreen`）：`ScriptCategoryGroupCard` 改为可展开/收起分组（搜索时自动展开）；右上角环境变量按钮改为直接打开环境变量底部抽屉（移除「环境变量 / 运行参数」弹窗）；右上角导入按钮改为直接导入脚本包（移除弹窗与「创建脚本」入口并删除无调用的 `CreateScriptDialog.kt`）；环境变量抽屉与 MCP 列表同步升级至晨雾玻璃与 `48dp` 胶囊控件。
  - **设置深层子页与终端宿主**：`KiyoriTerminalEnvironmentPages` 增加父侧 `KiyoriTerminalMistSurfaceWrapper` 晨雾玻璃桥接，在不修改 `libraries/terminal` 子模块的前提下让「设置 → 智能体 → 终端」及环境配置融入晨雾玻璃体系；升级 `KiyoriSettingsUi` 共享选择抽屉（保留 `LazyColumn` `itemsIndexed` 懒加载虚拟化与分组圆角）、`KiyoriBilibiliAccountSection` 与 `CustomEmojiManagementScreen`。
  - **文件管理器内部与全部工具页面补齐**：重构 `FileManagerScreen`、`FileManagerDualPane`、`FileListItem`、`FileManagerCategoryScreen`、`FileManagerCategoryChrome`（接入 `KiyoriSegmentedPill`）、`FileContextMenu`（晨雾玻璃菜单抽屉）、`FileManagerBrowseDrawers`、`FileManagerHiddenDrawer`、`FileManagerHistoryDrawer`、`FileManagerSmartSelectionDrawer`；统一 `ToolboxScreen` 宿主底景，并升级 `UIDebuggerScreen`、`AppPermissionsScreen`、`ShellExecutorScreen`、`RuntimePerformanceScreen`、`HtmlPackagerScreen`、`DefaultAssistantGuideScreen`、`QuestionBankPracticeScreen`、`WeatherCityManageScreen`、`BangumiScreen`、`BiliVideoCard`、`AnimeScreen`、`AboutScreen`。
- **验证证据（2026-12-25）**：
  - `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` 通过（耗时 9 分 3 秒）：1,155 个测试套件共 7,378 项，**7,364 通过、14 跳过、0 失败、0 错误**。修复 1 处编译问题（`MCPConfigScreen` `KiyoriTextStyles.tabular(...)` 调用）、恢复 `KiyoriSettingsUi` 懒加载虚拟化并同步 5 处旧静态契约测试断言。
  - `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 2 分 53 秒），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 `583,863,030` 字节，SHA-256 为 `8F3D960F0C9A3469FF44ECB193A0C842BBE352BF6D3C2960BE487026D586235A`。
  - `python -B ci/script/check_formal_readiness.py --repository . --require-main` 为 `PASS`，`git diff --check` 通过。
- **尚未验证（`verification_pending`）**：真机像素对比、IME 联动、手势返回、TalkBack、高刷动效、真机终端材质与跨进程实时主题切换及远端 GitHub CI 状态。

## 2026-12-25 全应用 dsh-Go UI 全面重构、全局主题接管与测试构建验收

- **基线 SHA**：`26275c09273ad6fc1846b69c27df45310c36419c`（分支 `main`，不改版本号 `0.1.0 / 1`、包名、持久化 Key、子模块及根 README）。
- **对照标准**：`D:\10_Project\dsh-Go`（`da15c4d81`）晨雾玻璃表面、滑动胶囊分段控件、无实底透明顶栏、羽化滚顶遮罩、`20dp`/`14dp`/`28dp`/胶囊圆角、`0.5dp` 发丝描边、`48dp` 触控区、等宽数字 `tnum` 及 `KiyoriMotion` / `kiyoriPressScale` 动效契约。
- **全局主题唯一所有权（设置 → 界面定制）**：
  - **阅读进程（`:reader`）**：扩展 `ReaderDesign` 与 `ReaderDesignOwner.accept(intent)` 接收主进程全局外观快照（深浅模式、字体、字号缩放、状态栏显示），`KiyoriApplication` 切换至 `resolveKiyoriColorScheme(darkTheme)` 与 `createCustomTypography`，`ReaderLauncher` 透传全局外观，`BaseComposeActivity`/`BaseActivity`/`AppTheme`/`ThemeComponents`/`AppDensity` 全部消费宿主外观；删除阅读内冲突的「显示与文字」设置分组（`ThemeConfigScreen`）与嵌入式本地日/夜快捷切换芯片（`GlobalThemePage`），同步更新 `ConfigNavScreen` 副标题与 `KiyoriReaderChrome` 晨雾底栏。
  - **图片生成（`:nightmare`）**：通过 `tools/nightmare_mobile/ui_adaptation.py` 删除生成端冲突的「全局外观」卡片，升级 `KiyoriImageGenerationChrome` 为晨雾背景与轻量化顶栏并清理冲突文案。
  - **浏览器与对话主题方案**：`KiyoriBrowserTheme` 直接继承全局 `MaterialTheme.colorScheme`（保留 `KiyoriBrowserLight/DarkColorScheme` 声明兼容既有单测）；`ThemeSchemesTab` 删除「同时应用全局明暗与字号」开关，固定 `applyGlobalThemeAndFont = false`（同步 `ThemeApplicationScopeTest`）。
- **共享原语与分批覆盖（A1–F 全批次代码重构）**：
  - **共享原语**：升级 `KiyoriSegmentedPill` 为 dsh-Go 滑动同心胶囊滑块并支持水平拖拽吸附与 RTL，补齐 `48dp` 最小触控高度与未匹配旧值不误显滑块保护，新增 `KiyoriSegmentedOption`、`KiyoriGlassIconButton` 与 `KiyoriEdgeFadeVeil`；清零全仓剩余全部 `SingleChoiceSegmentedButtonRow`（替换至 `KiyoriSegmentedPill`）；`KiyoriAppearanceSettingsPage` 接入滑动分段主题切换；`KiyoriCollapsingSettingsPage` 补齐 `LocalContentColor`。
  - **A1 聊天、审批与智能体详情**：重构 `ChatScreenHeader`、`ChatHeader`、`ChatScreenContent`（羽化顶遮罩与玻璃多选底栏）、`AgentChatInputSection`、`ClassicChatInputSection`、`EngineApprovalSheet`、`PairedToolStepCard`、`ChatPlanProgressCapsule`、`CodexPermissionDrawer`、`PhoneAutomationChatCards`、`ConversationChangesTab`、`ConversationSquadTab`、`WorkspaceComponents`。
  - **A2 软件首页与主壳**：重构 `KiyoriSoftwareHome`、`KiyoriPrimaryNavigation`（首页底栏统一晨雾玻璃与发丝线）、`KiyoriBrowserSearch`、`KiyoriAgreementScreen`、`KiyoriOnboardingDesign` / `KiyoriOnboardingScreen`。
  - **B–C 设置与工具箱**：重构 `KiyoriSettingsSearchPage`、`BackupDialogs`、`KiyoriSettingsSectionPrimitives`、`AssistantWorkspace`、`SpeechUiComponents`、`ToolboxWorkbench`、`ToolboxGroupManager`、`ToolboxToolList`。
  - **D1–D5 全工具链**：重构 `SplicedColumnGroup`（阅读）、`MusicPlaybackUi` / `MusicDiscoveryUi`、`WeatherSettingsScreen` / `WeatherCityManageScreen`、`StudioHubView`（剪辑）、`QuestionBankScreen`、`EditorExportSheet` / `EditorToolPanels`（图片编辑）、`TtsWorkbenchScreen`、`SpeechToTextScreen`、`LogConsoleScreen`、`SqlViewerScreen`、`ToolTesterScreen`、`ProcessLimitRemoverScreen`、`KiyoriWebToAppChrome`、`MemoryScreen` / `MemoryLibraryContent` / `MemoryInsightsSheet` / `MemoryReviewSheet` / `MemoryLibrarySettingsSheet` / `MemorySearchSimulationDialog`、`ToolPkgComposeDslScreen`（6 项内置扩展共享宿主）。
  - **E–F 浏览器、文件、播放器、扩展、工作流与独立宿主**：重构 `WebSessionUserscriptEditor`、`BrowserConsoleSheet`、`WebSessionSheetDecor`（全部浏览器抽屉共享壳层）、`KiyoriFileSearchPage`、`FileManagerChrome`、`PlayerOverlayTheme` / `PlayerPanels`、`ArtifactPublishScreen`、`UnifiedMarketScreen`、`PackageManagerScreen`、`WorkflowListScreen`、`WorkflowDetailScreen`、`PhotoCameraChrome`、`AboutScreen`、`HelpScreen`。
- **验证证据（2026-12-25）**：
  - `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` 通过（耗时 8 分 6 秒）：1,155 个测试套件共 7,378 项，**7,364 通过、14 跳过、0 失败、0 错误**。首轮暴露并修复 2 处编译问题（`KiyoriSegmentedOption` 重载与 `StudioHubView` 残留 `surfaceColors`）及 6 项单测失败（补齐 `KiyoriSegmentedPill` `48dp` 触控高度与旧值未匹配保护、移除 `KiyoriApplicationSettingsPages` 硬编码中文页脚、恢复 `BrowserConsoleSheet` 日志标签与 `ChatHeader` 锚点注释、同步 `ToolboxToolListLayoutTest` 首页晨雾底栏与 `KiyoriStartupExperienceSurfaceTest` `CardRadius = 20` 断言）。
  - `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（耗时 2 分 55 秒），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 `575,500,528` 字节，SHA-256 为 `41068A42E7B005F3B724012131998DDB0B2CDEFFB88A4CAF96462EA6742FA815`。
  - `python -B ci/script/check_formal_readiness.py --repository . --require-main` 为 `PASS`，`git diff --check` 无格式问题。
- **尚未验证（`verification_pending`）**：真机与多窗口场景下的 IME 联动、手势返回、TalkBack、高刷动效、跨进程 `:reader` / `:nightmare` / `:webtoapp` 实时外观切换及远端 CI。

## 2026-12-25 设计基线补丁验收

从 `57a277a25` 接收 87 项修改，按 `dsh-Go` 本地参考版本 `da15c4d81` 核对。工作范围包括共享控件、现有页面消费端、相应测试与现行规范。

- 编译验收发现失效动效 API、拆分后的缺失导入和旧常量名。补齐源文件引用，更新标签编辑器、代理页和语义色适配器的契约测试。
- 账号目录与详情使用真实晨雾背景生成预览。阅读进程的原生与 Compose 页面共用中性预设。图标的自动化角色直接取青色语义前景和底色。
- 320dp、1.5 倍字号的审计截图暴露工具栏把匹配数挤到零宽。摘要和操作按实际宽度分行，消息与审计的操作命中区至少 48dp。测试覆盖可见计数和命中区。对话工作台允许注入外部引擎卡片，未绑定的主机测试会话不读设备密钥。
- 应用全测首轮记录 21 项失败。同步 Android 路径断言和归档的 Windows 测试目录映射、五个已注册环境工具的清单、记忆取消测试的合法参数与分块查询校验。没有放宽生产权限、取消传播或归档校验。
- `check_architecture_boundaries.py --repository . --require-main --base 57a277a25` 仍失败。基线独立检出 642 条，本轮为 611 条。按 Kotlin 源行号归一化，原有 ARCH018、ARCH027、ARCH040、ARCH041 四条诊断的内容有变化，涉及宿主阅读主题、首页依赖及拆分后的组件消费者。保留未解决的历史边界，未批量刷新所有权快照。

### 2026-12-25 验证记录

- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` 通过。1,155 个测试套件共 7,378 项，通过 7,364 项，失败和错误均为 0，跳过 14 项。真实模型、部分在线服务和 Office 运行包等可选测试保持未验证。
- 复核 Robolectric 账号目录、服务详情、消息搜索与审计记录预览。320dp、1.5 倍字号下审计匹配数和操作分行可见。另测 280dp 双倍字号、尾部宽控件和代理旧模式的禁用及选择行为。截图输出到模块构建目录的 outputs/account-center-preview 与 outputs/agent-task-qa。
- `ci.test.test_design_theme_contracts`、`ci.test.test_design_inventory_paths`、`ci.test.test_application_network_proxy_contract` 及 `ArchitectureBoundaryTest` 的两项 M05A2 语义色正反例共 42 项通过。架构全量检查结果见上。
- 串行执行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功。标准 Debug APK 为 583,863,042 字节，SHA-256 为 `C5FED308580022EEAAA7465DF61DE50313AA507A73BA5886996431D606145DAF`。Build Tools 37.0.0 的 apksigner 验证 v2 签名通过，aapt2 确认 `com.kiyori`、`0.1.0 / 1` 和 arm64-v8a。

### 2026-12-24 接收范围与本次校正

[ADR 0010](../../doc-src/decisions/0010_dsh_go_visual_and_interaction_standard.md) 确立 dsh-Go 为后续视觉与交互标准。现阶段主要调整了共享设计令牌和部分消费端，页面覆盖仍需逐项验证。

- 修正动效规格、导入和单测引用。区分卡片描边与顶缘高光，按 surface 亮度选择明暗材质。具体值见[设计系统](../../doc-src/architecture/material_design_system.md)和[动效规范](../../doc-src/architecture/kiyori_motion_system.md)。
- 对话历史、统计账本、代理设置、提示词标签拆出独立组件。账号概览、服务详情、代理模式接入共享组件，保留既有状态所有者和代理旧值映射。
- 调整首页工具及歌词触控、文件首页列数、天气分组、工具箱按压反馈和数据库操作说明。设置入口统一图标度量，键值布局依据实际可用宽度换行。
- 后续逐条走查 AI 主链路及子页、软件壳与设置、全部工具及兼容入口、内容工作区、独立窗口与扩展。静态替换颜色和圆角不能证明页面已完成。真机视觉、返回手势、IME、TalkBack 与帧率保持 verification_pending。

## 2026-12-24 全软件 Mist Glass UI 规范与全设置体系极致重构

用户对照 `dsh-Go` 真机截图指出初版存在白色实底顶栏割裂、平涂灰底缺光晕、16dp 实心白卡偏硬、首页多色方形图标杂乱等问题，并明确授权一次性完成全部设计优化与全设置/壳层对齐：

- **晨雾玻璃视觉引擎（Mist Glass）**：新增 `KiyoriMistBackdropColors`、`Modifier.kiyoriMistBackdrop`（浅色 `#EBF1FE → #F6F7FC` + 右上雾蓝/左下暮紫双光晕；深色 `#1D222C → #1B1C23` 深海石板双光晕）与 `Modifier.kiyoriGlassCardEdge`（`20dp` `KiyoriUiShapes.groupCard` + `68%` 磨砂白/`5.5%` 烟灰玻璃 + `0.5dp` 冷墨/浅白发丝描边 + 45% 顶边高光），同步升级 `KiyoriSemanticColors` 为 7 组柔和低饱和水彩身份色阶（全组对比度 ≥ 8:1）。
- **无实底透明顶栏与下沉搜索胶囊**：`KiyoriCollapsingSettingsPage` 与 `KiyoriSettingsWorkspacePage` 移除静止白色顶栏条，改为全屏连续晨雾背景 + 悬浮玻璃圆形返回钮/单色玻璃操作胶囊 + 滚动渐显羽化顶栏遮罩；`KiyoriHubSearchCapsule` 改为无描边下沉半透胶囊；`AssistantSections` 升级为磨砂胶囊分段条。
- **全设置体系与壳层一次性收口**：
  - `KiyoriSettingsHomePage` 增加顶部下沉「搜索设置」胶囊、单色玻璃顶栏操作与按组统一色相的 `CircleShape` 圆形图标（核心与智能-晴蓝 / 浏览与文件-麦黄 / 影音与净化-薰衣 / 外观与维护-苔绿）；
  - 原位升级 `KiyoriSettingsGroupSection`、`KiyoriSettingsSectionCard`、`KiyoriSettingsRow`、`KiyoriAccountCenterUi`（身份卡/目录/详情 Hero），使全部 10+ 产品设置页（浏览器、下载、播放器、音乐、文件、广告拦截、工具箱、网络代理、界面定制、数据备份、更多功能、账号中心）自动统一至同一套 20dp 磨砂玻璃与外置标题语言；
  - 重构智能体核心与重型设置页（`AgentSettingsPage`、`ToolPermissionSettingsScreen`、`DshRuntimePage`、`AntigravityAccountPage`、`AntigravitySettings`、`CodexSettingsPage`、`ExternalHttpChatSettingsScreen`、`ModelConfigScreen`、`FunctionalConfigScreen`、`ChatAppearanceSettingsScreens`、`TokenUsageStatistics*`、`CustomEmojiManagementScreen`、`LanguageSettingsScreen`、`MnnModelDownloadScreen`、`PersonaCardGenerationScreen`、`TagMarketScreen`、`UserPreferencesSettingsScreen`），并清零全仓剩余 6 处原生 `OutlinedTextField` 与 2 处原生 `AlertDialog`（`CodexSettingsPage`、`ConnectedServicePages`、`ProductAccountUi`、`EngineApprovalSheet`、`EngineModelPanel`、`ExecutionBranches`）；
  - `KiyoriBottomNavigation` 在工具箱、文件管理与设置页切换为晨雾玻璃底栏 + `0.5dp` 顶部发丝线。

### 2026-12-24 Wave 1–5 全应用剩余页面收口与实包验证

- **Wave 1 设置与引擎页**：镜像对齐 `CodexSettingsPage`（切换 `KiyoriSettingsStatusBanner` / `KiyoriSettingsSection` / `KiyoriSettingsNavRow` / `KiyoriSettingsRowDivider` / `SnackbarHostState` 并清理 `Toast.makeText` 与本地重复原语）与 `KiyoriRuntimePage`（下沉胶囊分段轨道与 `tnum`）；收口 `ModelConfigScreen`、`AdvancedSettingsSection`、`ModelParametersSection`、`ModelApiSettingsSection`、`ModelPromptsSettingsScreen`、`ChatHistorySettingsScreen`、`ArtifactStorageSettingsScreen`、`KiyoriNetworkProxySettingsPage`、`BackupCards`、`BackupManagementCards`、`ThemeSettingsTabs`、`ThemeSchemesTab`、`AssistantWorkspace`、`CustomEmojiManagementScreen`、`TagMarketScreen`、`TokenUsageStatisticsComponents`、`KiyoriAssistantExperienceSettingsPages` 及 `KiyoriSettingsSectionPrimitives` 的残留手写 `Card`/`OutlinedCard`/硬边框与分隔线。
- **Wave 2 核心壳层、工具箱与文件首页**：将下沉搜索胶囊提取至 `com.kiyori.ui.components.settings.KiyoriSearchCapsuleButton`（`KiyoriHubSearchCapsule` 委托），解除 `ToolboxPage` 对 `app.ai.shell` 的 `ARCH001` 跨层引用；`KiyoriPrimaryNavigation` 将晨雾玻璃底栏扩展至工具箱、文件管理与设置根目的地；统一 `KiyoriMinusOnePage`、`KiyoriMinusOneQuickToolsPage`、`KiyoriDataCleanupPage`、`ToolboxPage`、`ToolboxWorkbench`、`KiyoriFileHomePage` 的晨雾背景（并为 `Box` 宿主补齐 `LocalContentColor` 防深色黑字）、`20dp` 磨砂玻璃卡片、圆形身份徽章与 `tnum`；`KiyoriDraggableBottomDrawer` 保持 `28dp` 顶圆角并补齐 `0.5dp` 顶边发丝线与 `36×4dp` 拉柄，`KiyoriModalSideDrawer` 升级 `24dp` 尾圆角与 `0.5dp` 尾边发丝线。
- **Wave 3 AI 对话壳层、详情与扩展市场**：`AgentChatInputSection` 默认输入条圆角收敛至 `28dp` 连续圆角（保留自定义壁纸、液态玻璃/水波纹开关与手势边界），`DrawerSectionCard` 切至 `KiyoriSettingsGroupCard`；`ChatHeader` 对齐 `0.5dp` 描边与 `tnum`；`RuntimeModelSheet` 统一 `KiyoriSettingsGroupCard`、下沉摘要条、圆形图标徽章与发丝分隔；`ConversationDetailsScreen` 五页签接入晨雾背景与玻璃铬层菜单；`KiyoriAiDrawer` 仅调整分组标题字阶（保持 `m04b-ai-drawer-runtime-imports.txt` 约束）；统一 `PackageItem`、`MarketManageComponents`、`MarketBrowseList`、`PackageTabContent`、`PluginTabContent`、`SkillConfigScreen`、`UnifiedMarketScreen`。
- **Wave 4 垂类工作台外壳**：统一 `BiliHubScreen` 底栏玻璃铬层、`BiliLibraryScreen`、`BangumiScreen`、`AnimeMinePage`、`PerformanceMonitorScreen`、`QuestionBankManageTab`（面包屑与集合行卡）、`DocumentLibraryScreen` 与 `DocumentWindowsScreen` 卡片圆角及 `0.5dp` 发丝边，保持所有媒体、阅读、剪辑、图片、代码与终端专业内容原色与 owner。
- **Wave 5 门禁与根因修复**：扩充 `KiyoriSettingsDesignContractTest` 锁定 Wave 1–4 页面；修复 `kiyoriMistBackdropColors()` 明暗极性判定（改为 `MaterialTheme.colorScheme.surface.luminance() < 0.5f`，避免测试品红画布或深色背景画布误翻转浅色铬层）；更新 `config/architecture/package-ownership.toml` 中 `kiyori-minus-one-quick-tools-page` 与 `kiyori-data-cleanup-page` 的纯视觉依赖登记。
- **验证证据（2026-12-24）**：
  - 定向单测：首轮 16 类 120 项（`task-284`）118 通过、2 失败（`ToolboxToolListLayoutTest` 旧平涂实底像素断言）；同步断言并修复 `surface.luminance()` 后复跑 `ToolboxToolListLayoutTest`、`KiyoriSurfaceTokensTest`、`KiyoriSettingsDesignContractTest` 共 3 类 32 项（`task-310`）全部通过（0 失败、0 错误、0 跳过）；
  - 正式准备检查：`check_formal_readiness.py --repository . --require-main` 为 `PASS`；
  - 架构边界复核：`ToolboxPage` 的 `ARCH001` 与两页新增 `ARCH005` 清零（剩余仅基线既有 `KiyoriDataCleanupPage` 3 条浏览器数据类型引用及基线 `KiyoriPrimaryNavigation` 2 个主题引用差异）；
  - 标准串行 Debug 构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（3 分 11 秒），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`；
  - 实际 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，`583,863,038` 字节，SHA-256：`FD88973BF0382500C75F7CCA15731D222847E155559B36352BD3F8522C85F4B9`。
  - 未操作真机/模拟器，设备像素、TalkBack、IME、系统栏、高刷动效与真实在线服务保持 `verification_pending`。

不改版本号（`0.1.0 / 1`）、包名、持久化 Key、Room/ObjectBox Schema、路由 ID 或既有状态所有者；保留 `KiyoriBrowserLight/DarkColorScheme` 中性浏览器画布及 `KiyoriNeutralLight/DarkColorScheme` 经典灰白预设。真机像素、深浅色、大字号与系统栏表现保持 `verification_pending`。

## 2026-12-24 账号中心与网页登录

基线 `main@8a00ac831` 包含尚未交付的 Antigravity 本地配套工作。按身份卡、详情页、登录方式和授权返回顺序优化。复用主题、共享浏览器和各账号现有凭据所有者。明确区分外部 OAuth、设备码和普通浏览模式导入。保留用户主动取消、敏感内容隔离和原有对话引擎边界。

验证窄屏放大字体、授权中断、空浏览器列表、返回与重复展开、绑定与代理。审计主包和配套包后交付。手机由用户验收，回滚按提交倒序进行，保留原账号数据。

### 账号界面与交互验收

- 目录与详情按身份、状态、说明、操作排列。状态保留文字并配图标，长标题允许换行。登录、注册、找回使用限宽表单、可访问的模式选择和安全窗口。运行时卡片默认收起详细自检，失败时展开。
- 设备码和普通导入使用原页面之上的共享浏览器。点击左上角返回表单，悬浮球按当前页面和标签恢复。外部 OAuth 采用显式选包。合同见[账号中心](../../doc-src/contracts/product_shell.md#账号中心)及 [GitHub 账号](../../doc-src/contracts/github_account.md)。
- 2026-12-24 定向验证通过。主应用 169 项、配套组件 13 项、CI 检查范围 23 项。核对 320dp 宽、150% 字号的两段目录预览和深色详情预览，覆盖设备码返回与取消、到期、空浏览器、指定外部包、站点白名单、设置路由和组件校验。
- `verification_pending`。需在手机以 Kiyori 为默认浏览器检查普通标签与原弹窗之间的往返、悬浮权限开关、输入法、切换外部浏览器及真实授权。Google 授权、凭据持久化与代理观测见[账号专项](../unified_accounts_and_engines/index.md)。

## 2026-12-19 跨页面布局与交互复核

起点为 `main@0bff883e5`。按当前 Android 源码复核历史清单，优先解决会在多处出现的操作不可达、
文字裁切和层级不清问题。沿用 [Material 设计系统](../../doc-src/architecture/material_design_system.md)
与原业务状态，不改版本、存储、外部协议、独立终端子模块和用户已有偏好。

1. 共享搜索、空态与反馈。核查输入前后几何、字体、深浅色、窄屏命中区和短窗口恢复动作。
2. 首页、负一屏、主导航与设置。核查标题、图标、分组与操作层级，兼顾长文案、返回来源和宽屏可读性。
3. 工具箱与文件管理。复核目录密度、分栏、筛选、选择、空态和操作可达性。
4. 浏览器、AI 工作区及扩展。复核顶栏、抽屉、编辑、加载与错误恢复，保护聊天手势和输入草稿。
5. 文档、影音、阅读和工具子页。按实际问题逐项修复，保留专业内容区的原有排版与交互。

每批先用定向测试核对生产组件或行为，检查文档、差异和 Debug 实包，独立提交并核对远端。
回退按依赖倒序撤销对应提交。风险主要是共享组件在固定高度、滚动容器和嵌套操作区的测量变化。
以下逐批记录证据，设备上的 TalkBack、输入法、手势和系统栏仍为 `verification_pending`。

### 搜索框与设置字段

在 57 个调用文件中把已有文字交给共享装饰层，收敛搜索提示的字阶与省略规则，保留高级示例、
选区、输入法组合态和各页面专用名称。音乐平台选择限制占宽，代理设置的节点、规则、脚本清除
操作遵守禁用状态。设置输入与搜索边界从分隔色切换到字段描边色。

2026-12-19 起点运行设计主题、工具列表、顶底栏和阅读栏定向测试，72 项中 1 项失败。
角色卡展开编辑测试漏装实际 `NavItem.Settings` 使用的 `KiyoriSettingsTheme`，已对齐测试宿主。
共享离线布局测试由 `renderKiyoriLayout` 提供窗口、字体、深浅配色、语义和截图。

扩展回归发现待发消息的编辑字段绕开共享形状，已接入 `KiyoriOutlinedTextField`。离线宿主显式
驱动快照与帧后，输入动作暴露默认按钮小于外层槽位的问题。将最小约束传到按钮，加载图案仍按原尺寸
居中。办公查找有内容时原先把清除和关闭塞进单个槽，改为两格，匹配数与上一个、下一个允许整组换行。

2026-12-19 对实际输入更新强制触发宿主测量，避免 View 缓存使新增按钮报零尺寸。最终定向
96 项全部通过，包括 280dp、两倍字号、RTL、明暗外观、保留专用名称和按钮边缘点击。
静态检查以起点独立副本为对照，架构仍有 257 条既有诊断，忽略代码行号后无新增。

正式准备、内置无障碍检查和 `:app:assembleDebug` 通过。默认调试证书与本机实际配置不同，
在 `:app:signingReport` 和已提交的 Android 专项基线上独立核准公共证书，签名配置未改。
`check_android_mode.py` 与 `audit_android.py` 实包核验通过，Debug APK 的 SHA-256 为
`6A19E4E7B5AA81B7FF71B3401D91B32397FA3C69082B7575F9189613992203DF`。

### 搜索历史与提交事务

起点 `7691b4759`。浏览器与音乐页的标签点击会绕过“完成”直接写入。恢复暂存与返回撤销，
让浏览器、音乐、番剧和设置共用能换行的历史标题和清空确认。核对同毫秒记录、保存失败、
新写入记录、长文案、深色、大字号和操作命中区，保留历史存储格式、隐私边界及各页返回来源。

浏览器在一次 DataStore 编辑中按完整记录匹配。两条记录同毫秒、旧项被替换和选择期间新增
记录均不会扩大删除范围。仅明确确认“清空”才清空存储。提交中防止重复触发，失败保留待删项。
音乐继续由原工作区持有历史。设置载入历史后移除过期选择。四处共用标题、暂存提示与清空确认，
七套资源同步提示。长翻译成组换行，编辑标签使用与查询分开的朗读动作名。

复核 `KiyoriBrowserSearch.kt` 仅将删除与清空从另起协程改为等待原存储操作的函数引用，
包路径、导入和宿主所有权未变。`ARCH028` 的精确 SHA-256 快照由 `7123E40C` 更新至
`22A61B55` 开头的完整值，未新增白名单。

2026-12-19 定向单测 80 项全部通过，含真实 DataStore 替换记录、浏览器与音乐编辑、番剧
撤销与清空确认、保存失败重试和 240/280dp 两倍字号的中、西、巴葡布局。截图复核修正
葡语“清空”误译，预留两种提示的实际高度，验证首次删除后其他项不因提示行数变化而移位。
设备测试源码编译、正式准备、内置无障碍检查通过。架构与起点同为 257 条既有诊断。

Debug APK 通过 `:app:assembleDebug`、`check_android_mode.py` 与独立证书 `audit_android.py` 审计，
SHA-256 为 `ACA3E27B430F793EB6A43C729AC48A15DE5C78AB8CD5B8866A55D6192C7023B3`。

### 共享状态反馈、弹层与激活码输入

起点 `b470b809b`。复核共享空态、加载指示、语义配色和授权表单。重点验收短屏下操作可达、列表中不嵌套无界滚动、
加载状态结束时立即隐藏、换绑与授权提示对比度、智能粘贴失败保留输入。只调整页面交互与展示，
不改授权判定、凭据、校验格式、数据访问或联网策略。
复核共享全窗弹层的外部点击、无障碍关闭和内容区误触，不修改宿主的关闭条件。

结果覆盖设置、搜索、工具和授权页共用组件。消息在受限视口内可滚动，列表中的消息随外层滚动。
浅色成功和警告文字在实际背景上的对比度分别从约 4.495、4.017 提高到 5.18、4.54，
深色分别达到 7.22、7.67。弹层只暴露实际按钮和关闭语义。剪贴板首项无法识别时保留已有输入，
成功状态复用原图标位置。账户授权规则不变。

定向单测 83 项通过。原生渲染覆盖 280 × 168dp、两倍字号下的滚动与点击，320 / 960dp
列表中的单层滚动，弹层内外点击、回调更新、授权切换、无效剪贴板和延时加载。
正式准备、内置无障碍静态检查通过。架构边界与起点同为 257 条，逐条比对未新增。
软键盘、手势和 TalkBack 现场仍为 `verification_pending`。

Debug APK 通过 `:app:assembleDebug`、`check_android_mode.py` 与独立证书 `audit_android.py` 审计，
SHA-256 为 `6C67F3974A3313B4B6134377943B2810010AB80383C24391739DC651995B5FDE`。

按本轮收尾要求，交付范围截至以上三批。其余页面逐项复核与设置首页顶栏改动未实施，
不计入本轮验收。

## 2026-12-19 单条长回答的后段触控

从 `b18001ab2` 复核单条回答中第 4 或第 5 张起丢失触控、右滑误翻页。截图为原生双滑杆计算器。
以连续卡片和上方有大段内容的单卡分别验证数量和滚动偏移，覆盖 Markdown 容器、AndroidView、工具栏、首页与纵向阅读。
不全局关闭翻页，不改历史消息。回滚点为本专项起点。
验收使用定向 Compose 测试和标准 Debug 构建，设备验收继续由用户执行。

主机基线中 10 张 HTML 卡片、16 张静态计算器与先显示 4 张再追加至 28 张均能交互。
无法据此确认现场根因或固定序号上限。变更移除交互回答整体的透明裁剪层，并让首页按实际卡片区域
判断是否接受按下事件。覆盖后段点击、滑杆值变化、反向滚回、卡片释放后同位置翻页等路径。
气泡宽版和普通版共用独立背景层，使正文不受整条气泡的裁剪影响。

同轮反馈的「缺少 data 对象」来自将对比矩阵字段直接放入根对象的声明。按四列五行的结构构造回归用例，
验证与标准声明的矩阵、推荐列、结论和复制文本一致，并排除空值、混合拼接和行列错位。
中英文提示均给出含 `data` 的完整对比矩阵示例。将截图中可辨认的声明转录后直接运行已编译的解析器和
文本提取器，核对了 20 个单元格、第二列推荐、摘要及结论。仓库用例使用相同形状的合成数据。

2026-12-19 的 `:app:testDebugUnitTest` 沿用下节 6 类定向用例，共 40 项通过，无跳过。
主机用已分词节点验证 4 张追加至 28 张、双滑杆数值、10 张 HTML 工具栏，并验证气泡中 12,000dp 后的单卡操作。
另模拟子组件未收到按下时的首页仲裁。设备测试 `longMarkdownAnswerRetainsToolbarAndSliderAfterSeveralScreens`
以 12 张完整 Markdown 卡片覆盖原生分词与交互，`:app:compileDebugAndroidTestKotlin` 编译通过，未在设备上运行。

2026-12-19 的 `:app:assembleDebug --no-daemon --console=plain` 构建成功。实际 APK 通过
`tools/android/audit_android.py` 既有签名证书、V2 签名与 16 KB 对齐检查，DEX 含手势、气泡及提示的新实现。
Debug APK 的 SHA-256 为 `040a721450365ff83544f2a7ec584d13dc9dedd17b9c7ed726a4afd4872811ea`。

2026-12-19，用户在 `ed5776512` 交付后反馈本轮问题已修复。此次按用户手动复测结果关闭，
未单独执行上述 Android 设备自动化用例。后续回归可对照第 3、4、5 张与末张的滑杆、工具栏和右滑归属，
并检查历史对比矩阵的展示、横向滚动及复制。

## 2026-12-19 AI 对话可视化回答

基线 `27f6c1455`。先用 Robolectric 与生产 Compose 组件验证卡片命中、纵向阅读与首页横滑，再统一视图状态、
数据投影、工具栏和离线交互内容。保留历史消息协议和现有导航，按本专项文件回退，不改数据库。
对照 `openai/codex@88d254872` 的 `codex-rs/tui/assets/inline_visualization/` 和
`src/inline_visualization/viewer.rs`，Android 保留 48dp 操作槽和离线资源边界。
验收覆盖定向单测、实际 Debug APK 和手动设备交互。设备测试由用户执行。

### 实现与验证边界

按[可视化回答契约](../../doc-src/contracts/ai_execution.md#ai-消息中的可视化回答)统一两种消息样式。
基线测试中，长按卡片标题会触发消息菜单，全屏按钮可以打开。未复现设备上三个按钮同时失效。
首页手势桥保留在 AI 宿主上，交互卡片先取消首页滑动候选，再由内向外处理事件。
未在顶层增加覆盖层或全局关闭翻页。图表与数据表共用状态，长数据分页只影响显示。

Windows 主机缺少 Android 的 `streamnative` 库，Compose 测试从已分词的 Markdown 节点进入实际渲染器，
包含首页手势桥、消息长按和纵向滚动。离线 Chromium 的 240、360、720 CSS 像素样例用模拟消息端口
验证标签点击、方向键、滑杆、状态恢复、超限拒绝与动态高度。此检查不涵盖 Android WebView 桥接。

2026-12-19 的 `:app:testDebugUnitTest` 定向运行覆盖 `*VisualAnswer*Test`、`*EmbeddedChartGestureContractTest`、
`*AiContentHorizontalGestureOwnershipTest` 和 `*KiyoriHomePagerGesturePolicyTest`，6 个类共 32 项通过，无跳过。
`:app:assembleDebug --no-daemon --console=plain` 成功，实际 APK 经 `tools/android/audit_android.py`
按 [Android 专项](../android_focus/index.md) 的历史证书锚点核验通过。另核对 DEX 和资源表包含本轮实现。
Debug APK 的 SHA-256 为 `4ba005e7a383a1b8ecc37d715b8893b01dc274e7e70ae55583d4511b74253895`。

设备现场保留 `verification_pending`，建议按以下顺序核验。

1. 在光标、气泡两种对话样式中打开含折线图和计算器的回答。分别点图表切换、复制和全屏，
   检查复制结果及关闭全屏后的选点、读数。流式输出期间触摸已闭合的卡片，观察列表是否停止跟随。
2. 从图内向右拖，首页应静止。纵滑应能阅读上下文，取消滑动不改变网格。抬手后从普通正文右滑应能返回首页。
3. 在全屏网格和立方体上做二维拖动。切换深浅色、大字体、窄屏和横屏，检查标题、读数、图例和系统栏遮挡。
4. 打开离线交互演示，操作滑杆和页签，反复切换源码与全屏，检查状态、动态高度和长内容滚动。
   对比普通 HTML 教学代码，确认它沿用原代码预览入口。

## 2026-12-10 全应用产品美学与交互深度优化

状态：源码全量优化、编译、定向单测、静态门禁与标准 Debug APK 构建已完成；设备像素、手势、高刷动效、TalkBack、IME 与 OEM 系统栏现场验收保持 `verification_pending`。起点 `main@ef6fa0798`，用户授权本轮全应用深度优化及最终提交推送 `main`；未改动 `versionName = "0.1.0"` / `versionCode = 1`、包名、持久化格式、依赖版本、`libraries/terminal` 子模块及根 `README.md` / `README.en.md`。

### 本轮覆盖范围（260 个源码文件）

1. **共享设计系统与基础组件（11 个文件）**：强化 `KiyoriAlertDialog` 家族（破坏性操作语义、选中高亮过渡与等宽代码详情容器）、`KiyoriModalDialog` / `KiyoriDraggableBottomDrawer`（接入 `KiyoriMotion` 与 `rememberKiyoriReducedMotion()`）、`KiyoriSearchField` 聚焦边框过渡、`KiyoriStateMessage` 图标徽章、`KiyoriStatusBadge`、`ToolboxWorkbench`、`KiyoriSettingsUi` 选择器搜索清除与空态、以及负一屏按压微交互。
2. **工具箱与语音（45 个文件）**：覆盖工具箱主页/列表/迁移抽屉、音乐播放器与桌面歌词、语音组件、AutoGLM、Shell、Logcat、SQL 查看器、UI 调试器、权限/性能/HTML 打包、图片编辑器、媒体工作室与题库全套界面；收敛硬编码字号/亮色底色/圆角，补齐 48dp 触控热区、动效与破坏性确认。
3. **设置、账号、引导、启动、恢复、帮助、关于、协议、Demo、Token、GitHub（38 个文件）**：统一设置子页/账号抽屉/备份与模型配置、修复 `PermissionLevelCard` 36dp 标签栏与裁切顺序、补齐 GitHub/Token 忙态防误关与安全区、保留 `KiyoriOnboardingScreen` 启动页契约并迁移 Toast 与动效。
4. **浏览器、文档、播放器、文件管理、番剧、哔哩哔哩、相机、扫码、阅读宿主与生图壳层（76 个文件）**：全量清理 Compose 层 `Toast.makeText` 与零散圆角/字号，补齐 `KiyoriDialogOwnsScrim()`、安全 `as? DialogWindowProvider`、播放器错误叠层深色主题、`PhotoOptionLetter` 深色对比度、阅读 TTS 设置返回拦截、扫码缩放读数及生图脏态徽章。
5. **AI 对话、悬浮窗、知识库、工作流、扩展市场、小组件、Markdown 与覆盖层（90 个文件）**：统一 `KiyoriMotion` 与系统减弱动效（减弱动效下停用微光与弹跳动画）、修复嵌套滚动冲突与拥挤表单布局、本地化英文控件标签、保留气泡非对称圆角/`ThinkToolsXmlNodeGrouper` 布局与 `PackageEnvironmentVariablesSheet` 抽屉契约。

### 本轮静态指标对照（`ef6fa0798` → 当前源码）

扫描范围：`apps/android/src/main/java/com/kiyori/**/*.kt`，格式为命中数 / 文件数。

| 模式 | 基线 `ef6fa0798` | 本轮当前 | 审查边界 |
| --- | --- | --- | --- |
| 直接 `AlertDialog(` | 2 / 2 | 2 / 2 | 仅 `KiyoriAlertDialog` 与生图壳层豁免重载 |
| 直接 `OutlinedTextField(` | 9 / 5 | 9 / 5 | 仅共享重载、提示词/角色卡编辑器、DSL 与相机追问豁免 |
| `RoundedCornerShape(` | 319 / 86 | 82 / 29 | 保留非对称气泡、相机参考几何、画布预览、悬浮窗与令牌定义 |
| `Toast.makeText(` | 179 / 60 | 64 / 24 | 保留非 Compose 服务、WebView/ViewModel 与系统窗口宿主 |
| `fontSize =` | 330 / 87 | 140 / 49 | 保留阅读正文、字幕预览、画布叠加、代码编辑器与可缩放题干 |
| 数字 `.sp` | 347 / 67 | 99 / 25 | 仅限上述内容/字阶定义例外 |
| `KiyoriStateMessage(` | 20 / 15 | 72 / 49 | 统一空态/错误态层次与语义 |
| `KiyoriMotion` / `rememberKiyoriReducedMotion` | 36 / 7 | 850 / 126 | 全应用统一动效规范与系统减弱动效 |
| `KiyoriUiShapes.` | 1425 / 291 | 1867 / 341 | 全应用形状令牌收敛 |
| `rememberKiyoriSnackbarFeedback(` | 31 / 31 | 62 / 61 | Compose 宿主内联反馈替代全局 Toast |
| `heading()` 无障碍语义 | 23 / 19 | 111 / 72 | 补齐页面、弹窗与分区标题读屏层级 |

### 本轮验证与实包证据（2026-12-10）

- 静态与准备度门禁：`check_formal_readiness.py --repository . --require-main` 通过；`check_builtin_accessibility.py --repository .` 通过；`git diff --check` 通过；零个架构 SHA 锁定文件被改动。
- 定向 UI/设计/契约单测（`:app:testDebugUnitTest`，覆盖共享组件、主题动效、设置、账号、工具箱、浏览器、文档、播放器、番剧、哔哩哔哩、AI 对话、引导、GitHub、崩溃页与文件模块）：首轮 1720 项中 1702 通过、4 跳过、18 失败；修复本轮新增空态图标引起的 `WebSessionEntryIdentityTest` 后单独复验 6/6 通过。其余 17 项为既有基线差异（`dcfe66f70` 对应的 `BrowserConsoleLayoutTest`、`BrowserModalUiTest`、`ToolboxToolListLayoutTest` 共 4 项，以及未改动文件 `DocumentOfficeInputTest` / `FileManagerArchivePaneTest` 在 Robolectric 下的 `KiyoriActivityLifecycle` 13 项）。
- 串行标准构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（2 分 8 秒），通过 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging` 与 `:app:verifyDebugPlayerRuntimePackaging`。
- 实际 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，`688,523,356` 字节，SHA-256：`36200368cbbdb8c3c8c439822cce0cdb55442c09c27db8997ba541a4657d2843`。本轮未操作真机或 MuMu 模拟器，所有设备视觉与现场交互保持 `verification_pending`。

## 2026-11-22 中断恢复与离线收尾

恢复时本地与远端 `main` 均在 `3b86387c9`。工作树包含本轮此前 342 个跟踪文件的修改
及 23 个新增路径，无暂存。上一批 Debug APK 早于最后一批源码，最后一次全量日志中断在
`:app:testDebugUnitTest`，因此复验最终源码。

- 按[模块矩阵](02_module_coverage.md#2026-11-22-全应用离线复核)核对宿主入口、状态所有者和失败链，
  工具箱继续使用[逐工具记录](../toolbox_refinement/index.md#2026-11-22-ui-续做与功能回归)。
- 清理页面换用负一屏同类共享功能徽章，保留各清理项的色板和可用态。删除废弃的设置专用圆角常量，
  设置测试直接验证共用输入框形状。网络日志移除无条件保存成功提示，保留浏览器规则写入结果的反馈。
- 架构检查在隔离的基线树也复现 9 条诊断，来自负一屏清理页及 Shell 既有快照漂移。
  清理页按单文件登记为 Shell 组装入口，由领域存储执行动作，精确声明其依赖。
  清除 12 条已经退出调用链的历史依赖，更新共享形状、弹窗、语义色和仓储消费者快照。
  既有包名、唯一所有权、持久化和 JNI 规则保留原断言。
- 收尾依次验证应用全集、标准 Debug 和实际 APK，再审计候选提交。遵守本轮设备禁令，
  视觉、系统交互和真实服务为 `verification_pending`。

### 最终源码静态对照

同一命令口径扫描 `apps/android/src/main/java/com/kiyori` 的 `*.kt`，
结果为源码命中数 / 文件数。计数包含声明和文档注释，可以复查组件使用范围。

| 模式 | 起点 `3b86387c9` | 当前源码 |
| --- | --- | --- |
| 直接 `AlertDialog(` | 350 / 171 | 1 / 1 |
| 直接 `OutlinedTextField(` | 312 / 94 | 9 / 5 |
| `RoundedCornerShape(` | 675 / 183 | 169 / 70 |
| `Color(0x` | 523 / 36 | 521 / 35 |
| `fontSize =` | 348 / 92 | 230 / 74 |
| 数字 `.sp` | 374 / 79 | 247 / 58 |
| `Toast.makeText` | 276 / 79 | 203 / 68 |
| `CustomScaffold(` | 18 / 13 | 11 / 11 |
| `KiyoriStateMessage(` | 5 / 5 | 15 / 11 |
| 直接 `ModalBottomSheet(` | 0 / 0 | 0 / 0 |

九处直接输入框覆盖共享重载两处、提示词与角色卡的 `TextFieldState` 编辑器五处、
插件 DSL 渲染一处和相机追问一处。编辑器和 DSL 显式使用共用字段形状；相机保持参考界面几何。
其余旧骨架主要承载对话或工作流顶栏、页面自有 Snackbar、市场/包管理操作、独立 WebView
与代码编辑等槽位。已有 Toast 仍见于系统窗口、浏览器运行时、调试入口和部分旧页面反馈，
具体边界见[模块矩阵](02_module_coverage.md#保留的颜色与反馈边界)。

### 收尾复核、import 归位与实包（2026-11-22）

交接时工作树为 342 个跟踪文件修改与 23 个新增路径；交付为 358 个跟踪文件修改（含 2 个删除）
与 26 个新增路径，无暂存改动。收尾复核内容：

- 静态对照按“命中次数 / 文件数”用 `git grep -o -E`（基线）与 `rg -o --pcre2`（当前）独立重算，
  与上表逐项一致；新增的共享弹窗与输入框调用为 `KiyoriAlertDialog` 346 处 / 168 个文件、
  `KiyoriOutlinedTextField` 308 处 / 93 个文件。
- 机械迁移把新导入写在 import 块首，与仓库既有的序数序惯例（基线 1371 个文件符合）不符。
  收尾只把 `package` 之后头部区域的 import 归位，涉及 303 个文件（其中 2 个受架构快照冻结的
  文件随后按登记的原始布局还原，实际保留归位 301 个）；空行分组、注释和其余行不动。
  `:app:compileDebugKotlin` 重新编译后 `:app:testDebugUnitTest` 由 Gradle 判定 UP-TO-DATE，
  `:app:dexBuilderDebug` 与 `:app:packageDebug` 同样未重跑，说明归位没有改变编译输出，
  862 类回归结论仍覆盖最终源码。
- 架构门禁冻结的 `KiyoriAppShell` 与 `KiyoriMainOrientationCoordinator` 保持门禁登记的原始布局，
  未修改 `config/architecture` 下的两个哈希快照；`check_architecture_boundaries.py` 仍为
  `phase=m03`、`errors=[]`。
- 应用单测全集 862 类、5362 项：0 失败、0 错误、14 项跳过。文档检查 613 个文件 0 个问题；
  `check_localizations.py` 为 errors=0、warnings=0；正式开发准备检查 PASS。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1 分 48 秒）。标准产物
  `build/android/app/outputs/apk/debug/app-debug.apk` 为 695,661,802 字节，SHA-256
  `37262bdf23f951db03314c153afe4acc22ea07c1077bc7861d786bb6a3854e48`，
  `com.kiyori / 0.1.0 / 1`、targetSdk 36、arm64-v8a、唯一 launcher；实包内已核到新增字符串资源
  `string/kiyori_dialog_copied` 与本轮新增组件类。
- 提交与远端 ref：源码提交 `bc12cecf61f34a9a2527116e4f4799000dc2e8a1` 已推送 `origin/main`，
  推送后本地 HEAD、tracking ref 与远端 `refs/heads/main` 一致，工作树干净；该候选的仓库卫生与
  Markdown 链接检查均为 0 错误、0 警告。设备、IME、TalkBack、OEM 系统栏、真实模型/媒体/账号服务
  仍未验收，继续 `verification_pending`，不把构建或实包成功当作界面验收。

## 2026-11-22 负一屏、文件导航与默认对话分组续做

接手 `main@3b86387c989f34e2a548d15973b7c1b6697d2284`，已有 323 个跟踪文件修改、17 个未跟踪文件，
无暂存改动。保留上一轮全部实现；设置/扩展末批仍欠最终 Debug 构建，不把此前 APK 计为其产物。
继续使用同一专项和恢复日记，设备、在线服务、IME、TalkBack 与系统栏现场仍为 `verification_pending`。

本轮目标及验收：

| 阶段 | 影响范围与行为 | 验收状态 |
| --- | --- | --- |
| 1 | 负一屏“我的数据”与“快捷工具”同用 bodyLarge、SemiBold、主文字色；八项复用动作目录及共享主题徽章 | 实现，待验证 |
| 2 | 文件顶栏搜索、筛选、排序、上一级、刷新；复用活动窗格导航，窄屏五项保持独立48dp目标 | 实现，待布局及导航回归 |
| 3 | 普通新建默认为“AI对话”，不继承拍题专用分组；用户自建分组仍可继承，显式指定优先 | 实现，待行为回归 |
| 4 | 默认历史分组置首，旧未分组记录仅投影、不批量改库；分组头与聊天共用拖拽序列 | 实现，待排序/折叠回归 |
| 5 | 上轮历史管理/MCP失败重试联合回归、文档与清单、串行Debug及实包审计 | 进行中 |

不改版本、依赖、包名、偏好键、数据库schema、终端子模块和阅读库内部。只有全部范围完成后才提交推送；
当前广域 UI 任务仍为部分完成。回滚按本轮精确增量，不覆盖接手前工作树。

风险：普通新建与专用拍题的来源必须区分；已有专用组记录不能仅凭标题推测成普通聊天并迁移。
默认组与旧null分组同桶展示时，组内重排必须保留原始分组字段；空组提示不能在扁平序列之外插入而使拖拽索引偏移。
五项动作在窄屏换行，不压缩点击区；真实设备表现需后续现场验收。

## 2026-11-22 全应用 UI 与功能续做核验

本轮接手基线：`main@3b86387c989f34e2a548d15973b7c1b6697d2284`，已有 299 个跟踪文件修改及
12 个未跟踪文件，并非干净起点。下节“第二轮”的干净起点属于此前实施记录；本轮保留其全部实现，
重新验证最终树，不把旧测试记录视为当前通过。用户明确本轮不操作设备，现场统一为 `verification_pending`。

任务契约：确认真实进度，继续全应用组件一致性与逐模块功能走查；修复可复现问题，保留原状态 owner、
稳定标识、用户配置及数据。不升级依赖或版本，不改终端子模块和阅读内部，不新增回退或静默替代。
全部范围完成后再按授权提交推送 `main`，不得将机械替换计数当作功能验收。

| 阶段 | 内容与影响面 | 验收与状态 |
| --- | --- | --- |
| 1 | 现有差异与共享弹窗/输入/反馈组件审查 | 本批忙碌态关闭、草稿/选区恢复、提交与最新反馈回归已通过；现场 pending |
| 2 | 工具箱目录及每个工具 UI、校验、执行/取消、输出与错误路径 | 沿用已有 FFmpeg、日志、命令输出增量，逐项复核中 |
| 3 | Shell/设置/文件/浏览器/对话/扩展及其他模块 | 清理、密码、控制台、角色菜单、模型标签已复核；其余逐模块功能复核 pending |
| 4 | 全局统计、例外审查、合同与文档检查 | 静态盘点和文档已通过；例外逐项审查 pending |
| 5 | 定向回归、串行 Debug、实际 APK 与精确 Git 交付 | 本批最终 29 项回归、Debug 与实包审计通过；全范围完成后再交付 Git |

风险与回滚：共享控件影响全仓，先运行真实生产组件的交互/状态恢复回归；每次只对明确文件应用补丁，
保留接手前工作树。任务 owner 与执行器不变，错误不能通过隐藏或自动重试消除。

### 本轮实现增量与证据边界

- 共享弹窗：忙碌时禁用取消与外部关闭；普通输入保存草稿和选区，焦点请求归 Dialog 实际组合，
  长说明与字段共用有界滚动正文，多行字段限制可见行数。详情复制状态绑定正文；不把密码编辑草稿加入可保存状态。
- 页内反馈：`KiyoriSnackbarFeedback` 取消前一请求而非只关闭可见条目，连续操作不会留下旧消息队列。
- 日志控制台：按快照内容而非条数触发跟随；记录真实滚动位置以覆盖无动画、无障碍滚动，
  容量不变仍跟随，回看旧记录时不跳转。该行为已用生产列表组件加入回归，最终结果待回填。
- 网站密码设置：更新/删除失败留在原弹窗，保留输入和显式重试；成功用页内反馈，复制在详情中提示。
  删除确认和工具分组删除接入共享危险确认；仍由原凭据及偏好 owner 执行。
- 负一屏清理：共享确认、页内反馈、逐类别保留本次结果；设置搜索计数读取失败显示未知而非零条。
- 文本转语音与语音转文字：清空/取消任务确认复用共享组件；清空时使用原任务 busy 条件，
  显式取消继续由原任务 owner 处理，导出成功反馈接入页面最新消息策略。
- 图标清单曾因未登记字形失败，已在唯一 `KiyoriIconColors` owner 显式补齐，派生 WebChat 色板同步；
  盘点通过：450 种 Material 字形、3803 处引用。没有增加未知图标的通用回退或修改色值。
- 正式开发准备已 PASS；文档检查 613 文件、0 问题。新回归迭代发现并修正日志滚动缺陷；
  输入 Dialog 的 Espresso 全局 idle 无法稳定，改用既有手动帧时钟验证真实字段与保存注册表，
  草稿和选区重建、busy 与 IME 提交均已通过。94 项定向回归中的禁用字段定位错误已修正。
  固定 Node 的 WebChat `typecheck`、Vite 构建和 Android 资产同步通过；本批 Debug 与实包见下。

### 当前静态覆盖（2026-11-22 续做）

同口径统计 `apps/android/src/main/java/com/kiyori` 的 Kotlin 源码，包含声明与注释，
不作为运行可达性、视觉、可用性或例外全部审查通过的证明。

| 模式 | 当前命中 / 文件 | 审查边界 |
| --- | --- | --- |
| 直接 `AlertDialog` | 1 / 1 | 仅共享骨架调用 Material |
| 直接 `OutlinedTextField` | 9 / 5 | 共享重载、状态编辑器、DSL 与相机既定例外 |
| `RoundedCornerShape` | 169 / 70 | 含主题、媒体、图谱及自定义内容；仍需逐项审查 |
| `Color(0x` | 521 / 35 | 专业内容与主题 owner 不能机械替换 |
| `fontSize =` / `N.sp` | 230 / 74、247 / 58 | 仍需区分正文、代码、字幕与业务界面 |
| `Toast.makeText` | 225 / 73 | 密码、清理、历史管理与 MCP 配置反馈已迁移；其余按窗口宿主审查 |
| `CustomScaffold` | 11 / 11 | 包含声明和内容编辑器；迁移须保留窗口 inset 所有权 |
| `KiyoriStateMessage` | 9 / 7 | 共享状态增量，不代表全部空态完成 |

最新自动清单为 880 个声明候选、538 个源码文件及 252 个入口；字形清单为 450 种。
未发现宿主页面直接调用 `ModalBottomSheet`。WebChat 真实主题适配器对比度检查 20 组通过，
检查入口改用固定 Node 的类型剥离能力，以适配现有 TypeScript 包，不升级依赖。

### 本批回归证据（2026-11-22）

应用单测全集执行 856 类、5340 项：5323 通过、14 跳过、3 失败，耗时 13 分 22 秒。
失败分别为控制台编辑语义未随测试帧重组、角色菜单及模型操作形状的旧源码断言。
控制台测试接入显式帧时钟和 Recomposer，保留全部编辑、超长粘贴、边界与筛选断言；
两个形状合同同时验证共享令牌和实际形状/对象身份，不将断言移除或改为无条件通过。
修正后重跑上述三类及新输入 Dialog，共 4 类、11 项，0 失败、0 错误、0 跳过。
没有再完整重跑全集，不将首轮失败记录改写为整条全集命令成功；14 项跳过不计通过。

完整汇总保存在忽略的 `work/ui-continuation-full-tests-summary.json`，修正回归为
`work/ui-continuation-fixes-summary.json`。控制台离线渲染覆盖 280/360/640dp、短屏及 2 倍字号，
实际查看本轮 280dp / 2 倍字号的输入和日志图；这不代表设备像素、系统 IME 或 TalkBack 验收。

首轮标准 Debug 已通过（5 分 12 秒）。收尾追加输入 Dialog 的 280×280dp / 2 倍字号 /
80 行说明回归，最初观测字段可见区域为零；正文改为说明与字段共用有界滚动，并补齐测试的
强制测量、布局和绘制。最终回归验证字段至少露出 48dp、确认可见、草稿/选区恢复及 busy/IME 提交。
首次零 bounds 不单独作为设备缺陷证据。

最终相关交互合跑 10 类、29 项，0 失败、0 错误、0 跳过；
证据 `work/ui-continuation-final-tests-summary.json`。在该修复之后串行重新执行标准
`:app:assembleDebug --no-daemon --console=plain` 成功（1 分 11 秒），
日志 `work/ui-continuation-assemble-debug-final.log`。

### 第一批实际 APK（2026-11-22）

标准 `build/android/app/outputs/apk/debug/app-debug.apk` 为 695661802 字节，SHA-256：
`728325786172e32ea27a930900290f1e0bb268d1d7273f09fdde52f751cfa515`。
独立审计验证 `com.kiyori / 0.1.0 / 1`、min SDK 26 / target SDK 36、arm64-v8a、唯一 launcher、
固定 Debug 证书、V2 签名、80 个 ELF 与 ZIP 的 16KiB 对齐、C++ 闭包与既有 JNI/运行时合同。
APK 内全部 8 份 WebChat 资产与本轮 `dist` 逐字节一致，核验后 APK 摘要未变。

报告为忽略的 `work/ui-continuation-final-apk-audit.json` 与
`work/ui-continuation-webchat-apk.json`。设备标记仍为 `false`，不证明安装、运行、性能或现场视觉。
整体仍为部分完成：其余模块逐页功能复核与静态例外审查继续保留 pending；
保留接手前改动，本轮未提交、未推送，未操作设备或远端服务。

### 设置与扩展续做（2026-11-22）

- 历史管理缺失的残留角色群重新分配弹窗已接通原仓储接口；按实际更新数反馈，失败保留目标选择。
  角色卡分配和残留聊天删除失败在原弹窗展示；批量操作等待期间禁止修改目标及重复提交。
- 无绑定工作区原先即使删除失败也会从列表移除并清空选择。现改为逐项结果，仅移除成功项，
  失败项保留在确认中并可显式重试；删除时重新读取对话绑定，核对根目录和直接子目录，
  拒绝删除仍有绑定的目录及祖先，递归不跟随内部链接。确认复用共享危险操作组件。
- MCP 配置页使用单个页面反馈宿主，加载、部署、保存成功和启停错误接入最新 Snackbar 策略。
  导入校验、ZIP 选择、JSON 合并和远程配置保存错误留在导入弹窗；不清空失败输入。
- MCP 描述生成的失败结果和抛出异常统一保留在编辑弹窗，原描述不被失败覆盖；生成期间禁止关闭与保存，
  成功仅更新待保存草稿。没有实际调用 MCP 服务或 AI 模型。
- 定向回归与本批 APK 记录在完成验证后回填；所有设备视觉继续 `verification_pending`。

## 2026-11-22 全应用 UI 统一第二轮

状态：源码实现与离线验证完成，设备现场 `verification_pending`。起点 `main@3b86387c9`，起点工作树干净。用户授权本轮全应用 UI 统一、工具箱功能完善、
bug 修复以及最终提交推送 `main`；用户明确不允许启动 MuMu 或连接真机，因此全部视觉、手势、
TalkBack、IME 与 OEM 系统栏结果保持 `verification_pending`，不得宣称像素对齐。

目标：在现有 `design.theme` / `ui.components` 上补齐统一弹窗、输入框与工具页骨架，
把全仓原生 `AlertDialog`、`OutlinedTextField`、手写圆角收敛到共享 owner，
逐个完善工具箱工具页的 UI 与可用性。不改包名、偏好键、路由 ID、持久化格式与依赖版本；
`libraries/terminal` 子模块不改；阅读模块只改注入侧；相机模块已按参考图对齐，不做批量形状迁移。

### 逐模块状态

| 顺序 | 模块 | 内容 | 状态 |
| --- | --- | --- | --- |
| 0 | 基线 | Windows 侧静态统计、本节状态表、视觉验收方式确认（不允许设备） | completed |
| 1 | 共享组件 | `KiyoriAlertDialog` 家族、`KiyoriOutlinedTextField`、形状令牌补齐、工具页正文宿主、单测与设计合同 | completed |
| 2 | 全仓机械迁移 | 弹窗/输入框改走共享组件并去除调用点圆角；圆角数值映射令牌；危险确认改 error 色；无 style 的绝对字号映射 Typography | completed（编译与定向单测通过，完整单测待回填） |
| 3 | 工具箱 | 目录与逐个工具页 UI 与功能走查 | 源码复核与定向回归通过；设备与真实服务 pending |
| 4 | 其他模块 | Shell、设置、文件、浏览器、对话、扩展、悬浮窗、工作流、记忆库、文档、媒体 | 源码复核与宿主回归通过；设备现场 pending |
| 5 | 全局复查 | 静态统计前后对照、例外说明、文档检查、assembleDebug、提交推送 | 完成，证据见页首「中断恢复与离线收尾」 |

### 基线静态统计（Windows `rg`，`apps/android/src/main/java/com/kiyori`，`*.kt`）

| 模式 | 命中 | 文件 |
| --- | --- | --- |
| `AlertDialog(` | 350 | 171 |
| `OutlinedTextField(` | 312 | 94 |
| `RoundedCornerShape(` | 675 | 183 |
| `Color(0x` | 523 | 36 |
| `fontSize =` | 348 | 92 |
| `N.sp` | 374 | 79 |
| `Toast.makeText` | 276 | 79 |
| `CustomScaffold(` | 18 | 13 |
| `KiyoriStateMessage(` | 5 | 5 |

## 2026-11-11 媒体、抽屉、文件显示与文档阅读增量

状态：实现、定向回归、标准 Debug 与同包双审计通过，进入候选提交与推送收尾；现场保持 `verification_pending`。
起点 `main@0189879841234dcbff1a8a24a2033874f561ffcb`，起点工作树干净。
用户授权本轮相关实现、验证、提交与推送；不包含安装、设备修改、部署、版本变更或依赖升级。

1. 文件显示：在原偏好 owner 迁移旧小文件布尔值，拆分图片/文档字节阈值；统一抽屉中先编辑后确认，
   取消不保存。点文件、`.nomedia` 媒体和手动隐藏各自独立，目录、分类计数、搜索及策略失效同步核对。
2. 阅读根因：启动维护异步清除 `notShelf` 书籍，与文档记录交接竞争；收窄清理边界，保留本地临时文档
   和进度，不自动加入书架。回归 TXT、EPUB 的启动清理、目录与正文，并检查失败诊断和显式书籍身份。
3. 共享 chrome：通过既有 ReaderDesign 无状态注入复用宿主抽屉与底栏，阅读库不反向依赖 app；
   保持 50dp 内容高度、五格图标下固定标签，统一 Material 按压/焦点反馈与系统安全区所有权。
4. 媒体层级：浅灰内容画布、白色媒体卡片、统一内边距及标题/元数据层次；深色按语义色板保持层次。
   哔哩下载改为模块内独立全屏目的地，来源页保活、Back 返回原位置，沿用 BrowserDownloadManager。
5. 抽屉盘点：检查宿主全部直接入口和阅读 AppModalBottomSheet 家族，统一拉柄、材质、遮罩、标题、
   动效及导航/IME inset；专业正文和事务保持原 owner，不能把静态覆盖当作逐页现场验收。
6. 验证交付：定向偏好/扫描/目录/阅读/下载导航与生产 Compose 测量触摸渲染测试 → 文档和架构检查 →
   串行标准 Debug、同一 APK 身份/native/阅读资产双审计 → 精确候选树审查、提交推送并核对远端 ref。

风险：旧偏好迁移、`.nomedia` 祖先传播、保活页 Back、阅读启动清理及双重 inset。
回滚以本轮独立提交为界，无持久数据 schema 破坏；保留旧配置读取能力。
成功条件逐条以上述行为和产物为证；OEM、TalkBack、IME、真实在线服务和设备阅读仍须单独验收。

### 本增量最终源码回归（2026-11-11）

- 应用定向回归：44 类、437 项，0 失败、0 错误、0 跳过，覆盖文件偏好迁移、分类/目录/搜索策略、
  过滤草稿与取消、全屏下载呈现、共享抽屉、底栏生产组件及来源导航。
- 阅读最终回归：4 类、32 项，0 失败、0 错误、0 跳过，覆盖真实 Room 启动清理后的 TXT/EPUB
  目录与正文、文档身份/书架隔离、主题与共享弹层动作及退出生命周期。
- `check_architecture_boundaries.py --repository . --phase auto --require-main --json` 为
  `phase=m03`、`errors=[]`；正式准备通过，工作区文档 600 文件 0 问题，`git diff --check` 通过。
- 已审阅生产媒体卡片与底栏的离线渲染：灰画布/白卡片像素、独立点击回调，阅读 280/600dp、
  1×/2×字体、五格标签及 50dp 底缘触控均有断言；浅深主题底栏沿用同套回归。
- 早期宿主编译暴露 Compose 测试依赖缺失，已补充同一版本目录中的测试依赖；架构检查发现
  已移除的四条继承边仍在清单中，审阅实际组装边界后删除失效登记。未跳过检查或降低断言。
- 本地证据保留在忽略的 `work/ui-media-tests-r3.log`、`work/ui-media-reader-final.log`、
  `work/ui-media-architecture-final.json` 与 `work/ui-media-evidence.json`；不将过程产物提交。

### 本增量构建与实包证据（2026-11-11）

- 串行标准 `:app:assembleDebug --no-daemon --console=plain` 成功，耗时 25m 5s；
  日志 `work/ui-media-assemble-final.log`。本增量最终 APK 为 786,455,499 字节，
  SHA-256 `95711bc0d8bd9debdd7cff58f45c70f9c2d4e7be0c5ef4f26d44bdcc0690b3af`。
- Android 实包审计通过：`com.kiyori / 0.1.0 / 1`、native arm64-v8a、80 个 native 库、
  固定 Debug 证书、V2 签名、ELF 与 ZIP 16KiB 对齐及 JNI 合同均符合现有检查。
- 阅读审计对照同一 APK 摘要通过：105 份原始资产字节一致、19 个必需类及 29 个阅读组件
  DEX 定义存在；额外确认本轮过滤抽屉、全屏下载适配与阅读 chrome 四个新增类已打包。
- 首轮独立审计继承的 Java 与 `toolchains.json` 不符，在内容检查前失败；仅为重试进程指定
  合同 JDK `jdk-27+35` 后通过，未修改检查器或降低断言。首轮日志与重试日志分别保留。
- 双审计与摘要记录在忽略的 `work/ui-media-android-apk.json`、`work/ui-media-reader-apk.json`
  和 `work/ui-media-apk-summary.json`。此处证据不代表设备安装、真实阅读、在线任务或交互现场验收。

## 2026-11-11 全应用与阅读重设计 Goal

当前阶段：本轮实现、稳定树回归、标准APK双审计及源码Git交付已完成；全应用逐页现场仍为`verification_pending`。
起点`main@ba93f4a33c804cb063c2886cbcb6711fe271c397`，此前21个未提交文件已纳入本轮97文件交付。
当前用户授权本专项相关全部修改、提交与推送 main；不包含安装、部署或设备状态修改。

源码提交`30c53500edb9e4490176b6f8fd506a766d408eb6`已推送`origin/main`，推送后本地HEAD、
tracking ref与远端`refs/heads/main`一致，工作树干净。该候选的卫生、Markdown链接均为
0错误/0警告，新鲜克隆及固定终端gitlink初始化通过；59个改动阅读文件的暂存blob与工作区
原始字节一致。本文后续收尾记录为纯文档补交，不改变已审计APK与生产源码。

下一验收关卡：按入口清单补齐逐页设备状态、浅深/大字体、TalkBack、IME/旋转、真实服务和
来源返回证据，优先复测工具箱/文件首页状态栏及阅读全导航；未授权设备操作前不自行安装。
GitHub在2026-11-11源码推送回执中提示110项依赖安全告警（1 critical、52 high、53 moderate、4 low）；
该回执未经本轮独立漏洞评估，不能据此判断引入时间或可利用性。本增量未升级依赖，安全项需单独评估。

1. 核对上轮配色、历史胶囊与实际工作树，复用现有页面/入口清单并补齐阅读页面族。
2. 检查全部页面的系统栏绘制、inset所有者、顶底栏材质及键盘避让；优先修复工具箱与文件首页灰色状态栏。
3. 阅读使用宿主注入的纯设计token统一Material主题、字号角色、表面、顶底栏、分组和控件；
   不在阅读子进程启动宿主数据库、网络或DataStore，不接管书架、书源、正文排版与任务。
4. 重排「我的」为阅读资料、书源与规则、设置与服务；关于删除上游开发人员、隐私协议及重复产品入口，
   保留可访问的来源、版本、开源许可与诊断。
5. 按模块逐项审阅AI、浏览器、工具箱、文件、设置与所有子页/组件，修复有证据的布局、状态和功能差异；
   静态覆盖、组件渲染与现场验收分别登记，不能批量把review_pending改为通过。
6. 定向行为/渲染回归、架构与文档检查，串行标准Debug构建及实际APK审计；精确审计候选树后提交推送并核对远端ref。

非目标：依赖升级、数据迁移、替换业务owner、改变产品版本、无关清理、安装/部署、删除许可证。
回滚：以本轮独立提交与起点SHA为界，UI变更不迁移用户数据。风险重点是嵌套inset重复消费、
阅读配置被视觉投影误写、后台页面抢占系统栏、长标题/大字体裁切和切换后的状态恢复。
验收证据必须覆盖浅深色、窄宽窗口、大字体、交互回调及来源返回；OEM系统栏、TalkBack、IME、
真实书源/模型/媒体/办公及设备性能缺少现场证据时保持verification_pending。

### 2026-11-11 阅读重设计最终树验证

#### 中断恢复与本轮收尾计划

- 恢复核对：97个相关文件，部分已暂存文件仍有后续修正；没有遗留Gradle或测试进程，未提交推送。
  `final-tests2.log`已于11:04结束，`BUILD SUCCESSFUL in 20m 14s`；实际JUnit汇总为应用808类、
  5,017项、0失败、0错误、14跳过，阅读26类、126项全通过，结果归档于本地忽略证据目录。
- 阶段一：对照最终差异审阅系统栏绘制、阅读设计注入、分组页、弹层、字体和真实点击区域；
  核对既有生产组件渲染，保留逐页现场待验证状态。
- 阶段二：串行运行标准`:app:assembleDebug --no-daemon --console=plain`，独立核验同一APK的
  身份、签名、native/JNI、16KiB对齐和阅读固定输入；核对最终文档与架构合同。
- 阶段三：审计精确允许清单及最终树，排除构建输出、过程日志、私密配置和子模块改动；
  形成候选提交后验证链接、卫生与新鲜克隆，再推送`main`并独立核对本地、tracking和远端ref。
- 本轮复用现有工具链与已通过的稳定树结果。新增源码修正才重跑受影响回归；构建与静态清单
  不替代OEM系统栏、TalkBack、IME、旋转、真实书源/模型/媒体等现场证据。

- 阅读完整初轮为463类、2,824项，1失败、1跳过；唯一失败是设置导航测试仍假定
  `LazyColumn`。重设计采用滚动分组后，测试按实际滚动语义定位，保留导航与回调断言。
  初轮期间尚在修改源码，不能作为最终树全部通过的证据。
- 稳定源码的相关阅读回归为26类、126项，0失败、0错误、0跳过；包含上述失败用例、
  主题、设置导航、书架、漫画/朗读、共享弹层与组件。新增`ReaderPresentationTest`12项全部通过，
  覆盖“我的”全部目标、关于与许可、大字体服务操作、无副作用的视觉投影、系统字体倍率、
  首开说明、搜索输入、菜单/底部弹层Typography与Shapes继承，以及48dp真实触摸回调。
- 新增触摸测试首次编译时误用当前API不存在的`size`属性，已改用`center`坐标并在上述126项中通过；
  未降低断言、关闭检查或更改测试隔离。原始失败日志与修复后JUnit XML分别保留在忽略的本地证据目录。
- 25项Python设计/清单回归通过；完整架构检查`phase=m03`零错误，正式准备与阅读固定来源审计通过。
  重新生成清单仍为248个入口、865个声明候选，接受状态保留`review_pending`。
- Compose测试渲染已检查浅色、深色及2倍字体；阅读模块使用测试设计值验证主题传播与布局，
  这些图片不充当宿主真实取色的设备截图。原生View与宿主Compose色板由资源合同核对。
- 应用最终回归5,017项零失败/零错误、14跳过；标准Debug于恢复后串行成功，同一APK的
  Android身份/签名/16KiB/native/JNI与阅读固定资产/DEX双审计通过。实际摘要、命令与
  跳过边界见[本轮最终验证](01_material_design_plan.md#2026-11-11-阅读重设计与系统栏最终验证)。
  精确候选检查与源码提交推送已完成；逐页OEM系统栏、TalkBack、IME、旋转、真实数据与服务仍为`verification_pending`。

## 2026-11-10 全应用 Material 设计升级

### 2026-11-11 主画布、导航材质与历史胶囊修复

历史阶段：设计与根因确认后留下21个待交付文件；基线为 `main@ba93f4a33c804cb063c2886cbcb6711fe271c397`。
本段记录此前针对灰色主画布、顶底栏层次与历史胶囊密度的增量；其收尾现已纳入页首全软件 Goal。

- 目标：首页、AI 对话、全屏搜索使用白色主画布，普通顶栏、设置头部与主底栏使用同一实色
  `surface`；设置、工具箱、文件首页保持浅灰分组背景和白卡，深色保留暗色层次。
- 方案：根 `background` 恢复白色；`KiyoriSurfaceColors.groupedPage` 仅投影当前色板，浅色使用
  `surfaceContainer`，深色使用 `background`，由设置颜色投影供已有分组页面消费。
- 历史标签：48dp 独立真实命中区中放置默认32dp的可视胶囊，文字垂直居中，字体放大时自然增高；
  编辑删除使用独立命中区，打开、删除、完成与清空不混用，统一收紧历史行距。
- 非目标：不改导航/历史存储/AI壁纸或透明输入偏好，不升级依赖、不操作设备、不部署、不改终端子模块。
- 顺序：共享材质和胶囊 → 真实Compose测量/触摸/像素回归与截图审查 → 文档/精确架构合同 →
  串行标准Debug构建及实包核验 → 精确审计、提交与推送 `main`。
- 风险与回滚：保留蓝色控件和黄色选中图标身份，图标镂空随底栏表面；不依赖活动路由覆盖保活页主题。
  无数据迁移，回滚以本增量独立提交为边界。宽窄屏、大字、浅深色需自动验证，OEM/手势/TalkBack仍待现场。
- 验收：组件回归必须验证文字中心、可视胶囊高度、至少48dp真实命中区及分离回调；
  根主题回归、架构/文档检查、完整Debug与APK审计、最终远端ref分别记录，不能复用上轮产物证明本轮。

### 前序全应用增量

状态：`verification_pending`。本轮源码实现、整树回归、标准Debug APK和Git交付已完成；
全部页面/状态的设备与用户现场验收尚未关闭。
用户授权安装设计 skill、先设计后实现、构建并提交推送。
2026-11-11续作：用户进一步明确最终交付包括此前未提交的有效项目改动；
因此最终验证对象为包含阅读集成的完整工作树，历史隔离候选只作阶段证据。
本轮目标、完整方案、覆盖范围、风险和验收见 [Material 设计方案](01_material_design_plan.md)，
静态入口候选见 [页面清单](page_inventory.csv)。历史验证不代表本轮完成。
全部页面族、工具分组与验收边界见 [模块覆盖矩阵](02_module_coverage.md)，
路由、设置、Activity与扩展见 [入口清单](entry_inventory.csv)。

### 2026-11-11 参考图风格与双布局续作

以 `4616af7b40c22c67229e41aa2362efbd2b075ba3` 为基线继续实施参考图风格。
应用内容采用灰底白卡、蓝色分组标题与控件；修复Shell中性主题覆盖设置强调色，
浏览器工作区与阅读正文保留自身内容边界。工具箱提供持久化的胶囊/紧凑列表切换，
共享搜索去掉图标槽外重复垂直内距，保留48dp真实动作和输入选择/composing。
69项定向回归与整应用5,013项回归通过（0失败、0错误、14项现场条件跳过），
完整架构、141项检查器、正式准备与文档检查通过。标准Debug构建、签名、16KiB与阅读实包
双审计通过，APK摘要为 `420353812addd4e67783c365494243cf869ae129a01622d709edb8f1e260116a`。
本轮形成独立UI交付候选，提交与推送结果以对应Git提交、候选检查和远端ref核对为准。
详细证据见 [参考图增量](01_material_design_plan.md#2026-11-11-参考图风格与双布局增量)。
浅深/大字体生产组件渲染已检查，逐页设备、TalkBack、IME和真实任务继续待验。

### 2026-11-11 本轮收尾

应用回归5,005项（0失败、14跳过）、构建逻辑37项、阅读集成边界33项及15项生产组件
布局回归通过；标准Debug构建成功，APK摘要为
`7531ac6bede3d1c7620585ee08e3977bd585698f606c9366127c6172efcad4b1`。
精确范围、检查命令与证据等级见 [最终验证](01_material_design_plan.md#2026-11-11-完整工作树最终验证)。
本轮包含此前未提交的有效阅读器、构建、文档与UI改动，终端子模块不变。
源码提交 `79bb92fcc59b9688b0b1d090ff397552f68e2681` 已推送 `origin/main`，
推送后本地HEAD、tracking ref与远端`refs/heads/main`一致，工作树干净。
该候选的Markdown链接检查0错误/0警告，新鲜克隆及固定终端gitlink初始化通过。
本段属于随后补交的纯文档证据，不改变上述APK或生产源码；最终ref以Git记录为准。
逐页TalkBack、IME/旋转、真实网络、模型和媒体验收继续待验证；正式Goal不标记全部完成。

## 历史实施记录

历史状态：`LOCAL SETTINGS TITLE IMPLEMENTATION VERIFIED / DEBUG APK VERIFIED / DEVICE VERIFICATION PENDING`。本专项针对 Kiyori 未发布版本，统一现有用户界面的视觉语言和高频交互表达，
不改变协议、数据格式、导航兼容标识或既有状态所有权。本轮固定底栏增量见下节。

## 2026-10-10 普通顶栏右侧图标微调

状态：`IMPLEMENTATION VERIFIED / DEBUG APK VERIFIED / DEVICE VERIFICATION PENDING`。
基线 `main@adc0fc9963b20e07c8fe235a4e564e2487dafaf9`，工作树与终端子模块干净。
本轮授权完成后提交并推送 `origin/main`。

### 范围与实施计划

- 以设置首页四个右侧动作的源码几何为基准：40dp 连续槽位、22dp 图形、8dp 右边距、垂直居中。
- 复用设计层与通用 UI 组件，迁移 AI 宿主、文件首页/双栏/分类、工具箱、设置子页、记忆与扩展、
  哔哩哔哩、文档标题栏、音乐详情、网页阅读、负一屏与 GitHub 登录的普通右侧动作。
- 搜索框顶栏继续采用 `KiyoriSearchGeometry`；市场搜索态显式标记，保留原搜索布局。
  无右侧图标的顶栏、文字/选择态操作、文档沉浸等分工具栏、媒体覆盖控件、正文和底栏按各自合同保留。
- 不改变页面高度、状态栏消费、标题样式、图标字形/颜色/顺序、回调、徽标、禁用和加载语义。
- 阶段：盘点 → 共用几何与迁移 → 实际 Compose 测量和触摸检查 → 串行 Debug APK → 精确审计与提交推送。
- 风险：Material 默认最小槽位将布局撑回 48dp、动作区外的组件被误改、搜索态布局跳变。
  定向测试覆盖 280/320/600dp、1×/2×字体与浅深主题，对照设置基准测量坐标和高度，并检查独立点击及状态。
- 回滚点为本轮独立提交；无数据或持久化变更。设备与用户现场视觉保留 `verification_pending`。

### 本轮证据

- 首次未激活环境的编译因缺少可发现的 JDK 27 停止；使用仓库 `activate.ps1 -Platform Android`
  选择受管工具链后，`:app:compileDebugKotlin` 通过。
- 3 项真实 Compose 测量/触摸测试通过：设置、普通标题栏与文件双栏右侧动作在
  280/320/600dp、1×/2×字体、浅深主题下均为 40dp 连续槽位、22dp 图形、8dp 右边距；
  标准顶栏高度 64dp 不变，选中/禁用/加载和边缘点击正确，搜索/正文保持独立几何。
- 文档检查 570 文件零问题，正式开发准备检查通过；文档/底栏回归 25 项通过。
- 完整架构检查发现基线已有 `KiyoriHistoryDrawerHost` 语义色 import 快照遗漏，源码未被本轮修改；
  联合收尾补齐真实消费者快照与准确计数，不放宽边界检查。
- 补齐后完整 `check_architecture_boundaries.py --phase m03 --base adc0fc9963b20e07c8fe235a4e564e2487dafaf9 --require-main`
  通过；对应快照的正反向回归 2 项通过。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，1分50秒，
  239 项任务（24执行、215最新）；单启动入口、脚本代理与播放器打包校验通过。
- 实际 APK：`build/android/app/outputs/apk/debug/app-debug.apk`，623,039,249 字节，
  `com.kiyori / 0.1.0 / 1 / arm64-v8a`，2026-10-10 00:33:16（Asia/Shanghai）。
  SHA-256 `0c05874b5590a53bede9795154d3baddb24f7eb5cc72162c6e7cd45f3dde9510`。
  正式导出/审计确认 V2 签名、4字节与16KiB ZIP对齐、运行时模式和内置辅助 APK 一致性；
  旁车已刷新。真实设备/OEM栏、TalkBack和用户视觉保留 `verification_pending`。
- 当前交付包含用户转交的 Windows JDK 自动选择修复，详见[跨平台专项](../kiyori_cross_platform_refactor/index.md)。

## 2026-10-08 全软件固定底栏规范统一

状态：`IMPLEMENTATION VERIFIED / DEBUG APK VERIFIED / DEVICE VERIFICATION PENDING`。
基线为 `main@6b03b03aa082803bb279db5e78773583e2d91154`，父仓库和 `libraries/terminal` 均无既有改动。
本轮用户已授权完成验证后提交并推送 `origin/main`。

### 目标、约束与实施计划

- 以软件底栏和浏览器底栏现有的 `0 + 44 + 6 = 50dp` 内容高度为基准，系统导航安全区另计。
- 共用设计层几何与固定底栏组件；保留各栏原有图标/标签显示方式、功能、顺序、选择和禁用状态。
- 带标签项缩小图标、文字与边缘间距；单行标签按真实字体度量分配空间，大字体不撑高底栏。
- 操作响应覆盖整个等分槽位，避免图标周围和槽位之间出现无效点击区；受限文档动作仍可点击说明原因。
- 不改变数据、导航来源或领域状态 owner；不修改播放器时间轴、聊天输入、抽屉表单和阅读信息行的内容语义。
- 阶段：完成入口盘点 → 共用组件与全软件迁移 → Compose 实测/源码复核 → 串行 Debug 构建 → 精确审计、提交推送。
- 风险：安全区重复消费、大字体挤压图标、禁用态丢失、纯图标栏位置变化；回滚点为本轮基线及独立提交。
- 验收：真实 Compose 测量覆盖窄屏/横屏、浅深主题及大字体；检查标签与图标不重叠、整格点击与状态语义；核验 Debug APK 与远端 ref。

### 全软件源码盘点

| 固定栏或入口 | 基线实现 | 本轮处理 |
| --- | --- | --- |
| 软件首页/工具箱/文件首页/设置主底栏 | `KiyoriBottomNavigation`，50dp，纯图标 | 共用50dp几何，保留图标视觉位置和动画，整格点击 |
| 浏览器页面 | `WebSessionBrowserBottomBar`，50dp，纯图标 | 同一固定行与动作槽 |
| 浏览器窗口总览 | `WebSessionBrowserTabOverview`，48dp加16dp | 三格纯图标50dp，保留新增/清空与Profile状态 |
| 双栏文件管理 | `FileManagerBottomBar`，50dp，纯图标 | 同一固定行与动作槽，保留同步双色箭头 |
| 哔哩哔哩五栏 | `BiliHubScreen`，Material默认导航高度 | 紧凑50dp带标签导航，保留栏目会话及子页显隐 |
| 文档预览/编辑/阅读 | `DocumentViewerBottomChrome`，72dp | 全格式五格50dp；情境/符号行仍为独立区域 |
| 文件分类/首页搜索/文档列表多选 | `FileManagerCategorySelectionBar`，62dp加6dp | 共用50dp带标签动作，保留语义色 |
| 文档已打开/最近关闭窗口 | `DocumentWindowsScreen`，48dp加16dp | 三格纯图标50dp，保留创建和清空确认 |
| 扩展市场 | `UnifiedMarketScreen`，56dp，纯图标 | 三格50dp，保留Tab状态 |
| Token配置浏览页 | `TokenConfigWebViewScreen`，60dp | 50dp带标签导航 |
| 用户脚本/网页源码编辑 | `UserscriptEditorFooter` / `PageSourceEditorFooter`，50/52dp | 同一50dp固定行，保留校验、预览和应用状态 |
| 浏览器图片查看 | 图片计数/保存操作行，按内容加32dp | 50dp固定行，保留图片手势与保存弹层 |
| 文件复制/移动目标选择 | 取消/确认操作行，按按钮加24dp | 50dp固定行，保留错误与加载禁用 |
| 音乐迷你播放栏 | `MusicBottomBar`，50dp | 已符合；几何改为共享来源，进度覆盖顶边 |
| 音乐详情最下五入口 | 桌面歌词/收藏/下载/评论/更多，50dp | 同一固定行与槽位；桌面歌词保留长按锁定和状态播报 |
| AI/音乐左抽屉图标底行 | `KiyoriDrawerFooter`，48dp加16dp | 50dp整格点击，保留46×36dp胶囊与关闭禁用 |
| 浏览器/文件菜单图标底行 | `BottomMenuAction`，36dp加上下留白 | 50dp，保持三项顺序、胶囊及2:1:2槽位比例 |
| 浏览器元素拦截操作行 | `WebSessionWebElementOverlays`，50dp | 已符合；沿用共享高度，保留六项文字操作 |

审计但不属于固定单行导航/操作栏的区域：播放器时间/进度/九控件复合控制层、音乐完整播放页、
AI及浮窗的多行输入/语音区、首启步骤确认、弹窗/抽屉表单页脚、列表内工作流选择卡、
网页阅读器底部阅读进度与小说信息行、SnackBar、图片卡片覆盖、插件Compose DSL自定义内容、
终端输入工具栏和虚拟键盘。
这些区域按自身内容或外部DSL契约测量，不将多行正文压进50dp。共享页面入口已逐一追踪，
未新增底栏导航owner或持久化来源。

### 本轮验证与交付

- 2026-10-08：共用设计几何、固定行与完整触摸槽位已迁移上述入口；移除失效菜单顶边留白常量和窗口总览禁用透明度叠加，准确更新主导航项目import快照。
- `:app:testDebugUnitTest` 定向运行 `KiyoriBottomBarLayoutTest`、`DocumentViewerChromeTest`、`BiliHubNavigationTest` 和 `WebSessionBrowserChromeLayoutTest`：33项，0失败、0错误、0跳过。
- 新增6项真实Compose/Robolectric测试，覆盖280/320/600dp宽度、1×/1.5×/2×字体、浅深主题、安全区消费、槽位边角触摸、Tab/禁用语义，以及所有文档格式×预览/编辑/阅读模式。
- 生成40张本地布局PNG（`apps/android/build/outputs/bottom-bar-layout-qa`），抽查哔哩哔哩、文档阅读和文件选择；这是本地Compose渲染证据。
- 完整架构检查 `check_architecture_boundaries.py --phase m03 --base 6b03b03aa082803bb279db5e78773583e2d91154 --require-main`、正式准备检查和差异空白检查通过；文档检查551份，0问题。
- 串行执行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：成功，239项任务（23执行、216最新）；单启动入口、脚本代理和播放器运行时打包校验通过。
- 实际APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`com.kiyori.android / 45 / 0.1.0`，584,166,290字节，构建时间2026-10-08 14:23:49（Asia/Shanghai）；V2签名、4字节及16 KiB ZIP对齐通过。
- APK SHA-256：`0b031014d11711fa546ba9756bfdfb6cb8ee1e1594d8bf0c894df511c08f007b`。
- 候选提交 `2cbb160dd506b1081d3396c736914ef001f8b1c6` 的 Markdown 链接检查为0错误/0警告，新鲜克隆检查为 `Fresh clone: PASS`；`origin/main` 推送后再核对远端ref。真实设备/OEM系统栏、手势导航、TalkBack与用户现场视觉保持 `verification_pending`。

## 目标与非目标

目标：

- 以现有“设置”页面的浅灰页面底色、白色分组卡、蓝色语义强调、紧凑层级和明确分隔线为基准，
  建立跨页面可复用的颜色、形状、间距、按钮、输入框、选择器和弹窗 token。
- 优先统一 AI Home/AI 对话顶栏、消息输入区、AI 左抽屉、设置 → AI 助手及其子页，随后覆盖
  浏览器、播放器、下载器及其设置入口和高频弹窗。
- 在统一外观的同时修复可由静态代码证据确认的 UI 缺陷：文字与徽标重叠、窄屏横向溢出、
  不一致的禁用态、缺少可访问语义、弹窗层级与安全区处理不一致。
- 维持 Material 3、现有 Compose 导航和唯一 WebView/播放器/下载状态 owner；图标继续使用
  Material/Lucide 等现有图标体系，不新增并行资源协议。

非目标：

- 不重写业务流程、Provider/网络/播放器/下载协议，不改变设置键、数据库、ToolPkg 或外部
  `operit://` 兼容标识。
- 不保留已经确认未发布且被新视觉取代的旧可见布局，不增加第二套主题或第二个状态源。
- 不通过条件切换或降级逻辑掩盖实际错误；必要的行为修复必须针对根因并有测试。
- 本轮不宣称真机视觉、手势、输入法、旋转或 OEM 系统弹窗验收已完成；这些保持
  `verification_pending`。

## 设计合同

1. `KiyoriTheme` 继续提供全局 Material 颜色；`KiyoriSettingsTheme` 作为设置风格的语义来源。
   新增的跨域 token 只从当前 `MaterialTheme.colorScheme` 派生，不复制一份可漂移的颜色表。
2. 页面背景使用 `background`，主要内容使用 `surface`/`surfaceContainer`，分组卡片最多使用
   `RoundedCornerShape(16.dp)`；按钮、输入框和菜单使用 8/12/14dp 的紧凑圆角，避免无意义的大
   胶囊化。播放器全屏控制层可以保留暗色覆盖，但其强调色与同一语义色映射一致。
3. 独立高频操作按钮继续保持至少 40dp 触摸目标；密集的横向筛选/切换条允许使用
   `28-36dp` 的紧凑高度，以释放内容空间。图标按钮提供 `contentDescription`，仅图标的陌生动作
   提供 tooltip 或可读语义；文本操作使用文字按钮，撤销、关闭、返回、搜索等使用熟悉图标。
4. 选择器和弹窗统一标题、辅助说明、内容滚动、确认/取消顺序和 `safeDrawing`，输入框统一
   focused/unfocused/disabled 边框、容器、标签和光标颜色。
5. 所有长标题、状态徽标和动态数值在窄屏、大字体、深色模式下保持可测量的最大行数与省略，
   不让右侧动作挤压正文；列表分隔线只在同组条目之间出现。

## 里程碑与影响文件

- M1 盘点与 token：`com.kiyori.design.theme`、通用 Compose UI 组件、主题测试；同步本文件和
  `docs/TODO/README.md`。
- M2 AI：`AIChatScreen`、`ChatScreenHeader`、`ChatScreenContent`、Agent/Classic 输入区、
  `KiyoriAiDrawer`、`ConversationDetailsScreen` 与 AI 助手设置页面及相关弹窗。
- M3 内容工具：浏览器 Home/设置/菜单、播放器控制层/设置、下载中心/设置及共享选择/确认
  弹窗。只修改呈现层和明确的布局/语义 bug，不触碰网络、媒体和任务 owner。
- M4 验证与交付：定向 Kotlin 编译/测试、`git diff --check`、正式开发准备门禁、串行
  `:app:assembleDebug`，核验 Debug APK；审计敏感内容、生成产物、子模块和 `main` 远端 ref，
  再提交并推送。

## 2026-08-30 本轮执行记录

- 已建立并接入 `KiyoriUiTokens.kt`：统一 `card=16dp`、`control=12dp`、`field=14dp`、
  `dialog=20dp`、`sheet=16dp` 顶部圆角和 `touchTarget=40dp`；`KiyoriTheme`、设置、浏览器、
  工具箱、浮窗以及 ToolPkg Compose DSL 均使用同一套 Material shape 映射。
- 已覆盖 AI 对话/抽屉/助手设置、设置首页及子页、浏览器与下载抽屉、播放器控制层、工具箱、
  文件工作区、扩展/市场、记忆/工作流、协议/权限、恢复页、浮窗与系统 overlay 的代码入口；
  对所有 `@Composable` 文件重新扫描并与工作树对账，共 `421` 个文件。
- 本轮额外修复实际交互容器小于 40dp 的遗漏：聊天统计详情、附件菜单行、附件标签、聊天滚动、
  Agent/Classic 权限选择、经典输入设置、待发送队列、浏览器视频徽标、搜索引擎快捷切换、下载
  后缀提取和下载行操作；图标绘制尺寸保持独立，避免无谓放大内容。
- 本轮按用户反馈恢复紧凑横向选项条密度：浏览器嗅探徽标恢复 `28dp`，搜索引擎快捷芯片/关闭按钮
  恢复 `28/22dp`，AI 对话统计球与历史/画中画控件恢复 `32dp`，AI 次栏外层保持 `2dp` 上下留白。
  历史、网络日志、插件、脚本工作台、资源格式、下载状态、播放器日志、市场、ToolPkg 环境变量、
  网络代理、文件工作区、文件管理器和设置页的横向筛选/切换条统一收紧；通用筛选芯片采用
  `36dp`，资源/下载状态采用 `32dp`，外围垂直留白由 `8-9dp` 收至 `4-5dp`；包含图标与文字的
  设置标签保留 `56dp` 的可读高度，避免裁切。独立高频动作按钮、导航状态、业务逻辑和状态 owner
  不变。
- 控件扫描基线：`AlertDialog 98`、`DropdownMenu 45`、`ExposedDropdownMenu 17`、
  `TextField 126`、`OutlinedTextField 91`、`BasicTextField 21`、`Button 239`、
  `IconButton 130`、`clickable 153`。定向 Kotlin 编译、formal readiness、fresh-clone 和
  `git diff --check` 均已通过；串行 `:app:assembleDebug --no-daemon --console=plain`、
  唯一 launcher、脚本代理 runtime 与播放器 runtime packaging 门禁以及 Debug APK 静态产物审计
  均已通过；下一关为精确暂存、提交并推送 `main`。

## 验收清单

- AI 对话顶栏按钮有一致尺寸、选中态和语义色；消息输入框、附件/工具菜单、处理中状态、
  发送/停止状态和浮动模式在浅色/深色与窄屏下不重叠。
- AI 左抽屉的状态头、快捷入口、分组行、徽标和 Settings 入口使用同一行高/图标容器/选中态；
  Back 链与当前 owner 不变。
- 设置 → AI 助手及所有子页、选择面板、输入框、开关、确认/错误弹窗与设置首页视觉一致。
- 浏览器、播放器、下载器的页面级按钮、菜单、空/加载/错误状态与设置风格具有一致层级；
  播放器全屏仍保持内容可读性和原有手势。
- 相关测试与 Debug 构建通过；设备验收单独记录为 `verification_pending`，不得用 APK 通过
  替代真实设备结论。

## 风险与回滚点

- Compose 主题边界可能影响弹窗或插件扩展页面；每个新 token 必须保留在现有主题边界内，先做
  编译和定向 UI/架构测试再扩大范围。
- AI 输入区、播放器控制层包含较多本地状态和手势；只调整 modifier/颜色/语义，不改变事件
  顺序，发现行为回归时撤销对应呈现改动，保留业务状态和事件顺序。
- 全量设备尺寸和 OEM 视觉尚未可用；最终状态即使本地验证通过仍保留 `verification_pending`。

## 2026-08-30 设置页标题与文件管理器入口增量

本增量继续沿用上一轮的 Kiyori 设置视觉合同，专项收口设置首页及“我的账号”到“更多功能”之间
全部设置子页面的顶部标题 owner。当前发现设置页同时存在折叠标题、固定工作台标题、外层通用
`TopAppBar` 和无标题 `CustomScaffold` 四种呈现，导致 AI 助手子页与浏览器/下载器的标题格式不一致。
本轮将所有旧设置页面改为显式使用设置内嵌标题；设置根页面“设置”保留原固定顶栏，
我的账号、AI助手、界面定制、数据备份、更多功能、网页浏览器、文件下载器、视频播放器及其权限/代理/协议
子页统一使用折叠标题；
`KiyoriSettingsWorkspacePage` 通过页面自身
的 `LazyColumn`/`verticalScroll` 嵌套滚动复用 `KiyoriCollapsingSettingsPage` 的真实折叠行为：初始
标题空间 128dp，随上滑收缩至 56dp，标题字号 26sp 收缩至 20sp；固定态仍使用 48dp 返回触摸目标、
20sp 半粗标题、设置页背景和细分隔线。这样模型与 API、功能模型分配、提示词、聊天历史、备份、
布局等长页面不再显示始终固定的顶栏。

设置首页的“文件管理器”仅保留展示项，不再拥有 `openFileManager()` 回调或设置路由跳转；点击
保持无动作，文件管理主页自身的“手机存储”入口仍由 Shell 文件管理状态 owner 处理。未改变协议、
设置键、数据库、唯一 WebView/播放器/下载 runtime 或返回链。

本增量的自动验收结果：设置页面标题/返回链结构测试、文件管理器空动作回归测试、Workspace 折叠位移
合同测试、`compileDebugKotlin`、
正式开发准备门禁、`git diff --check`、串行 Debug APK 构建与产物审计；真实设备的浅深色、窄屏、
大字体、旋转、输入法和系统返回仍保持 `verification_pending`。

## 2026-08-30 AI 与设置界面密度及输入交互增量

状态：`LOCAL IMPLEMENTATION AND AUTOMATED VALIDATION COMPLETE / DEBUG APK VERIFIED / DEVICE VERIFICATION PENDING`。
本增量继续按未发布版本的现有 UI 方案迭代，范围是设置根页 12 个入口、设置
子页面共享行、AI 对话次栏、AI 助手用户资料编辑器和角色卡和提示词的头像裁剪入口；不改变导航、持久化、
Provider、ToolPkg、浏览器/播放器 runtime 或兼容标识。

### 已确认的现象与根因

- AI 对话次栏由 `ChatScreenHeader` 统一承载，外层上下 `6dp` 加上 40dp 触摸控件使整栏高度偏大；
  只需收紧外层垂直 padding，保留内部控件的可操作尺寸。
- 设置根页 12 项由 `KiyoriSettingsHomeRow` 统一承载，当前每项使用 `14dp` 上下留白和 40dp 图标
  容器；该页是唯一需要保留入口图标的设置层，行高和图标容器可同时缩小而不触碰路由。
- 设置子页面共享 `KiyoriSettingsRow`，其 `icon` 参数会在所有调用处绘制 leading 图标；网页浏览器页
  已经不传图标。子页面应统一采用该无图标契约，保留参数仅为兼容已有调用点，避免逐页重复改动。
- 用户资料页当前只在自身内容列调用 `imePadding()`，主 Activity 默认是 `adjustPan`，页面没有通过
  `LocalSetScreenSoftInputMode`/`LocalSetUseScreenImePadding` 向 Shell 声明可调整窗口；键盘出现时编辑
  工作区仍按未收缩窗口测量，底部内容被 IME 覆盖。修复应把窗口模式和全局 IME inset 交给 `AppContent`
  的既有 owner，并移除局部重复 padding。
- 角色卡头像使用 CanHub `CropImageContract`。该入口只设置 toolbar 背景和标题色，没有设置返回箭头、
  菜单图标、菜单文字和裁剪页背景色；在当前主题/设备组合中确认与取消动作可能与工具栏背景混色而不可见。
  通过现有 `CropImageOptions` 的完整对比色字段修复，不新建第二个裁剪器。

### 实施与验收顺序

1. 修改 `ChatScreenHeader`、`KiyoriSettingsHomePage`、`KiyoriSettingsUi`、
   `UserPreferencesSettingsScreen` 和 `ModelPromptsSettingsScreen`，只触碰布局 modifier、共享行呈现、
   页面级 IME 声明和裁剪颜色配置。
2. 增补设置行密度、子页无图标、用户资料 IME 声明和裁剪按钮可见性的源代码合同测试；运行相关 JVM
   定向套件与 Kotlin 编译，检查 `git diff --check`。
3. 串行执行正式开发准备门禁和 `./gradlew :app:assembleDebug --no-daemon --console=plain`，核验
   `apps/android/build/outputs/apk/debug/app-debug.apk` 的存在、大小、SHA-256、application ID、版本和签名/对齐门禁。
4. 审阅最终差异、敏感/构建产物、子模块和精确暂存内容后提交 `main`，推送 `origin/main`，并独立对账本地
   HEAD、tracking ref 与远端 `refs/heads/main`。

### 非目标、风险与待验证

- 不把子页面 `KiyoriSettingsRow` 的 `icon` 参数删除，避免扩大 API/调用点变更；运行时统一不绘制 leading
  图标即可满足视觉契约。
- 不修改 `adjustPan` 的全局默认，避免影响 Browser、浮窗和其他未声明 IME 策略的页面；只让用户资料页
  通过现有屏幕级 owner 请求 `ADJUST_RESIZE`。
- 真实设备的软键盘动画、OEM insets、裁剪 Activity 的浅深色按钮以及大字体/旋转仍需用户现场复测，
  在此之前任务状态保持 `verification_pending`。

### 本增量验证结果

- `KiyoriSettingsPagesTest` 定向回归与完整 `:app:testDebugUnitTest` 均通过；完整套件为
  `1889 tests / 0 failures / 0 errors / 0 skipped`。
- `python -B ci/script/check_formal_readiness.py --repository . --require-main`、
  `python -B ci/script/check_fresh_clone.py --repository .` 和候选 Markdown 链接检查均通过；一次并发
  Gradle 的 Kotlin 缓存注册错误已通过串行重跑确认是环境竞争，不是源码回归。
- `./gradlew :app:assembleDebug --no-daemon --console=plain` 串行通过，单 launcher、脚本代理 runtime 和
  播放器 runtime packaging 门禁通过。Debug APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，
  `com.kiyori / versionCode 45 / versionName 0.1.0`，V2 单 signer；真实设备 IME、根页密度和 cropper
  按钮可见性仍待现场验收。

## 2026-10-09 设置、阅读与个人数据抽屉

- 目标：修复设置顶栏点击穿透、扫码缩放取消误报；四图标采用既有功能色；撤销三个 launcher 静态快捷项。
- 范围：TXT/EPUB 朗读、AI、界面、设置统一共享三态抽屉；紧凑设置行、滑杆和输入区；负一屏收藏与历史接通文档和音乐原 owner。
- 非目标：不改版本，不复制资料库，不改播放器/文档引擎，不操作设备或启用远端 CI。
- 计划：先修复输入与取消生命周期，再统一阅读面板，接入数据及删除/收藏/打开流程，最后定向回归、串行 Debug、Git 与 Release 核验。
- 风险：旧缩放回调覆盖新请求、关闭动画卸载过早、文档来源身份冲突、收藏随历史被误清除、加载失败覆盖数据。
- 回滚：以基线 `9f5dcb86814a7ec8b42e87226989ecfee21d0bfe` 及发布前保存的旧 Release 文案/附件为恢复依据；不回退用户资料。
- 验证：源码差异与定向 JVM 回归，文档/正式准备检查，完整 Debug APK；触控、实际相机和 launcher 更新保持 `verification_pending`。
- 当前阶段：实现、本地回归及完整 APK 核验完成；设备现场为 `verification_pending`。用户已授权本轮全部提交推送及更新 `v0.1.0-internal` 文案与安装包。

### 本轮实现与边界

- 设置顶栏建立完整触摸命中层，子按钮保留原操作；搜索蓝、扫描绿、更新橙、主题玫红复用已有语义色。
- 扫码缩放按请求序号和相机身份处理最新回调，正常取消不报错；滑杆拖动预览不被异步状态回报打断。
- 删除三个应用快捷项的 Manifest 注册及失效资源，保留外部 Intent 兼容入口；系统 launcher 的卸载/应用信息选项不受应用控制。
- 四个阅读面板统一共享三态抽屉和关闭动画，保留阅读窗口样式；设置子组返回、语音/工作台导航按关闭生命周期处理。
- 设置行最低 44dp、上下 4dp，说明间隔 2dp；界面滑杆和 AI 输入区同步收紧，窄屏/大字体的滑杆仍可分行。
- 负一屏收藏/历史直接投影文档与音乐原 owner，支持搜索、打开、长按收藏及批量管理；文档历史移除保留收藏，下一次打开恢复历史。
- 聚合 Host 与纯投影位于产品 Shell，按精确文件登记依赖，撤销旧 AI UI Host 的继承边；无第二资料库。
- 权威入口同步到产品 Shell 契约、文档工作台架构及文档/音乐用户指南；根 README 无需改动。

### 本轮自动验证（2026-10-09）

- 定向 JVM：13 类 265 项，0 failures / errors / skipped；覆盖扫码取消、资料投影、Shell、文档收藏/历史及阅读控制。
- Python：Android 共存规则 7 项、日志消费者与精确归属 2 项通过。
- `check_architecture_boundaries.py --repository . --phase auto --require-main --json`：`phase=m03`、`errors=[]`；正式开发准备通过。
- `build_android.py --foundation` 串行完整 hybrid Debug：`BUILD SUCCESSFUL in 2m 53s`；实际 Manifest 无 `android.app.shortcuts`。
- `audit_android.py`：包名 `com.kiyori`、版本 `0.1.0 / 1`、ARM64、API 26/target 36、唯一原生 launcher；73 个 native 库的 ELF/ZIP 16KB 对齐、C++/JNI/DEX、主签名及辅助 APK 审计通过。
- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，623,040,462 bytes；SHA-256 `fdea6819799c62691ddd29921288f0360d08c9ef939141eeee503b5be7e268e5`。
- 本地证据保留于忽略的 `work/ui-refinement-final-tests.log`、`work/ui-refinement-build-final.log`、`work/ui-architecture-final-pass.json`、`work/ui-apk-final-audit.json`。
- 后续现场验收：顶栏空白与按钮触控、连续缩放/切后台、OEM 桌面刷新、四抽屉拖动/系统返回/大字体/旋转、真实资料打开与覆盖安装。未操作设备，未启用远端 CI。

### 2026-10-09 配色复调

- 目标：扫一扫图标由橄榄绿调整为浅绿色；收藏抽屉采用红色强调；书签卡片增强蓝紫背景以区别历史。
- 范围：共享图标色板、设置顶栏、负一屏数据卡与收藏抽屉的颜色接线；维持布局、间距、交互、数据和版本。
- 方案：扫一扫独立功能色；收藏显式传递红色强调到标题徽标、分类选中和勾选状态，不通过标题猜色；书签只混合现有色板增强渐变。
- 验证计划：差异审阅、文档检查、串行完整 hybrid Debug 构建和实际 APK 核验；浅/深色现场为 `verification_pending`。沿用本任务提交推送及更新内测附件授权。
- 实际验证：共享功能色板回归 8 项通过、0 failures/errors/skipped；精确依赖归属 `errors=[]`、正式准备通过、文档 570 文件 0 问题；串行完整 hybrid Debug 构建 `BUILD SUCCESSFUL in 2m 13s`，实际 APK 的身份/签名/73 个 native 库及 16KB/JNI/DEX/辅助包审计通过。证据位于忽略的 `work/ui-color-refinement-build-final.log` 和 `work/ui-color-apk-audit.json`。
- 用户续调：书签左侧图标去掉独立徽标底色，保留 38dp 槽位和 20dp 图标；书签渐变混色从 12%/55% 降为 5%/25%，降低与历史的色差。重新串行构建核验后更新最终内测附件。
- 续调验证：文档 570 文件 0 问题，最终串行 hybrid Debug 构建 `BUILD SUCCESSFUL in 1m 55s`、实际 APK 审计通过；最终证据位于 `work/ui-color-bookmark-final-build.log`、`work/ui-color-bookmark-final-audit.json`。视觉现场仍为 `verification_pending`。
