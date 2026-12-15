---
status: verification_pending
baseline: 9217ecdb677e6e407a388a636b6cd440fa1816b1
last_updated: 2026-12-16
---

# 账号中心重设计

## 目标与范围

“设置 → 我的账号”从在一个根页面内联所有账号能力，重构为可扩展的账号中心：根页只保留 Kiyori 身份概览和统一的服务卡片，点击卡片进入真实 Router 子页。Kiyori 卡片的下一级页面是账号详情，再由“设备与授权”和“资料与安全”进入两个二级目录；GitHub、哔哩哔哩、豆包、Bangumi 各自进入详情页，根页不再内联重新验证、移除、Cookie 输入等操作。

本轮保留现有五个持久状态所有者与安全逻辑：`KiyoriAccountRepository`、`GitHubAuthPreferences`、`BilibiliAccountRepository`、`DoubaoAccountRepository`、`AnimeBangumiAccount`。不改凭据格式、接口、版本号、终端子模块或无关页面；DeepSeek 账号登录不在本轮实现，依据见 [DeepSeek 账号登录可行性结论](../deepseek_account_login/index.md)，DeepSeek 搜索见 [DeepSeek 官方搜索插件](../deepseek_web_search/index.md)。

## 页面与路由

| 页面 | 路由 | 内容 |
| --- | --- | --- |
| 我的账号 | `Screen.AccountConnectionsSettings`（保留既有身份） | Kiyori 摘要卡；GitHub、哔哩哔哩、豆包、Bangumi 统一卡片 |
| Kiyori 账号详情 | `Screen.KiyoriAccountDetail` | 未登录认证入口；已登录身份卡、UID 复制与两张二级导航卡 |
| 设备与授权 | `Screen.KiyoriAccountAccess` | 卡密激活、授权详情、设备管理、活跃会话（capability）与刷新授权 |
| 资料与安全 | `Screen.KiyoriAccountSecurity` | 昵称、用户名、邮箱、密码、安全动态（capability）、网页账号中心与退出登录 |
| GitHub 账号详情 | `Screen.GitHubAccount`（保留既有身份） | 身份、授权信息、重新验证、切换/重新授权、移除与外部链接 |
| 哔哩哔哩账号详情 | `Screen.BilibiliAccount` | 账号身份、登录/切换、重新验证、移除与登录弹窗 |
| 豆包账号详情 | `Screen.DoubaoAccount` | 账号身份、登录/更新、重新验证、移除与登录弹窗 |
| Bangumi 账号详情 | `Screen.BangumiAccount` | 账号身份、共享登录入口与验证状态 |

所有新页面使用 `usesEmbeddedSettingsTopBar = true`、`navItem = NavItem.Settings` 并保留既有设置会话；根页和子页通过 `Screen.Content` 的 `navigateTo` 推栈，系统 Back 与顶部返回遵循真实 Router 栈。`Screen.AccountConnectionsSettings`、`Screen.GitHubAccount` 和 `openKiyoriSettingsRoot` 的既有身份、入口及 `rootId` 约定不改。

四个大列表抽屉（授权详情、设备管理、活跃会话、安全动态）本轮仍作为对应二级目录的底部抽屉，保持原 owner 列表读取与失败重试；短表单、绑定确认、设备撤销确认和卡密兑换继续使用原 Dialog。抽屉改为叶子页面不属于本轮验收。

## 视觉与交互合同

- 根页只承担“身份概览 + 目录”。Kiyori 摘要卡是唯一强视觉焦点；它只读取本地账号状态与 `initialize()`，不在根页触发资料/权益刷新网络请求。整卡可点进入 Kiyori 详情。
- 第三方账号在根页只展示统一摘要卡：服务图标与语义色、名称/身份、简短状态说明、连接状态药丸与进入箭头；每张卡唯一主动作为进入详情。卡片状态映射保留各 owner 的加载、等待授权、需重授权、读取失败、过期/待验证等语义，不压平成单一布尔值。
- 关键文案使用 `KiyoriSettingsTheme` 的 Material 语义色、`KiyoriUiShapes` 卡片/控件/药丸形状、`KiyoriSemanticIconBadge` 与 `AccountStatusPill`。不新增账号专用色板或平行组件主题。
- 卡片文案支持长昵称、长套餐名和系统字体放大；不固定裁切文字，触控目标至少 48dp。加载/错误/空态都可见，失败保留可恢复动作。
- 详情页的主动作与危险动作分组展示；移除本地账号、退出登录、撤销设备等继续需要确认并根据 `busy` 禁止重复操作与误关闭。权限与能力门控沿用原实现，不为视觉统一放宽。
- 凭据、密码、验证码、卡密与 Cookie 不进入路由参数、`SavedState`、日志或新持久化；UI 只收集/展示，写入仍由原 owner 执行。豆包账号所有写动作继续经 `mutateDoubaoAccount`，Bangumi 继续复用共享登录弹窗，Bilibili 登录控制器生命周期仍在登录弹窗内部。

## 搜索与兼容入口

- 账号搜索目录直接定位到对应详情或二级目录，不再全部指向根页：`account.kiyori`、`account.github`、`account.bilibili`、`account.doubao`、`account.bangumi`，以及 `account.kiyori.access`、`account.kiyori.security` 与必要的设备/会话/邮箱/密码/活动关键词。
- 搜索路径由资源标题拼接，实际层级与 Router 页面一致；`KiyoriSettingsDetail` 新增的类型化目标由 `resolveKiyoriSettingsSearchDetail` 映射到同一 Screen owner。
- 设置首页、负一屏“我的账号”、设置搜索、`前往我的账号` 等入口继续进入 `Screen.AccountConnectionsSettings`。`KiyoriGitHubAccountSection()` 与 `KiyoriBangumiAccountSection()` 的兼容调用方（既有 GitHub 详情包装、番剧测试）保留可用行为；`AnimaGenerationRoute` 对 `KiyoriAccountSection` 的调用同步适配，不留悬空调用。

## 实现落点

- 根页与统一组件：`KiyoriApplicationSettingsPages.kt` 只渲染 Kiyori 紧凑身份卡、`KiyoriConnectedServicesSectionHeader` 与四张 `KiyoriConnectedAccountSummaryCard`；共享视觉在 `KiyoriAccountCenterUi.kt`（不持有账号状态）。根页启动只 `initialize()` 读取本地会话并显示“读取中”，不触发资料/权益刷新。
- Kiyori 页面：`KiyoriAccountSection.kt` 增加 `FULL / DETAIL / ACCESS / SECURITY` 模式；`KiyoriAccountCenterPages.kt` 提供三个真实设置的 `KiyoriCollapsingSettingsPage` 宿主。原认证 Dialog、短表单、确认框与四个 Bottom Drawer 复用，capability 门控与 `perform()` 忙碌去重保留。`FULL` 供 `AnimaGenerationRoute` 继续内嵌原完整组合。
- 第三方详情：`Screen.GitHubAccount` 仍指向 `GitHubAccountScreen`，内容改为统一 Hero + 账号操作 + 说明与来源，保留 `ON_RESUME load` 与全部原动作；`KiyoriGitHubAccountSection.kt` 同时提供根页摘要卡。`KiyoriBilibiliAccountSection.kt`、`KiyoriDoubaoAccountSection.kt`、`KiyoriBangumiAccountSection.kt` 新增根摘要卡并改为详情内容，继续使用原 Repository、登录 Dialog 与 `mutateDoubaoAccount`；`ConnectedAccountScreens.kt` 提供 Bilibili/Doubao/Bangumi 的 `KiyoriSettingsWorkspacePage` 包装。Bangumi 详情继续复用共享 `AnimeBangumiLoginDialog`，`KiyoriBangumiAccountSection()` 兼容名对 `AnimeScreenTest` 保留。
- 路由与搜索：`AiScreens.kt` 新增 `KiyoriAccountDetail`、`KiyoriAccountAccess`、`KiyoriAccountSecurity`、`BilibiliAccount`、`DoubaoAccount`、`BangumiAccount`（均 `usesEmbeddedSettingsTopBar = true`、`participatesInCrossfadeTransition = false`）；`KiyoriApp.kt` 与 `KiyoriSettingsDetail.kt` 新增七个细粒度搜索目标映射；`KiyoriSettingsSearchCatalog.kt` 让五个账号直达各自详情，并新增 Kiyori 授权、设备、会话、卡密、安全动态、邮箱、密码、用户名、昵称、退出等关键词条目到对应二级页或详情。所有路径由资源标题拼接。
- 本地化：7 套 `kiyori_account.xml` 各新增 35 个 key，覆盖新卡片、状态、详情标题/说明与登录按钮；新根页/页面/包装组件无硬编码中文。既有 GitHub/Bilibili/Doubao/Bangumi 详情中的历史操作与错误说明仍保留部分硬编码中文，不宣称整页全部本地化。

## 验证与状态

观察日期：2026-12-16。

- 定向 JVM：21 个相关测试类共 **233 项通过、0 失败/错误/跳过**，其中账号中心、设置页、搜索、本地化、Shell 返回与账号输入相关 8 个类 143 项；新增 `KiyoriAccountCenterNavigationTest`（3 项）覆盖七个搜索目标映射、根→详情→设备页逐级返回以及结束设置会话清空全部子路由；`KiyoriAccountCenterUiTest`（2 项，Robolectric + Compose 原生图形）覆盖 320dp、1.5× 字号的账号根卡片与暗色详情导航卡，验证关键文案显示、整卡点击与截图非空。
- 离线视觉预览：测试在 `apps/android/build/account-center-preview/` 生成根页与详情页 PNG（构建产物，未提交）；已人工查看，根页为 Kiyori 身份卡 + 统一服务卡列表，详情为图标语义色 Hero + 两条二级导航卡，未发现截断/重叠。
- Debug APK：`./gradlew :app:assembleDebug --no-daemon --console=plain` **BUILD SUCCESSFUL**（7m 29s，429 tasks，44 executed，14 from cache）；`build/android/app/outputs/apk/debug/app-debug.apk` 570,794,397 bytes，SHA-256 `6e8359e1f036b1ed9aba6f644dba1efa55ba8c3f78e8e55a52b3a9f88f5d7e44`。
- 未验证：真实 Android 设备/模拟器上的触摸、系统返回手势、IME、TalkBack、OEM 字体放大与动画观感，以及四个抽屉和登录 Dialog 的完整现场流程。保持 `verification_pending`，不以 Robolectric 静态预览或 APK 构建代替真机验收。
- 范围边界：四个大列表仍为抽屉，不改成叶子页面；既有 provider 历史硬编码文案未全量迁移；`check_architecture_boundaries.py` 在本基线仍报告既有快照漂移（本轮新增跨包路由与语义色消费者也需后续按仓库流程同步精确快照），不是本轮已通过的验证项。
