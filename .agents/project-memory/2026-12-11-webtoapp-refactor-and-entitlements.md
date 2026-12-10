# 应用工坊（WebToApp）重构、IPC 契约、动效与激活码策略（2026-12-11）

## 关键事实与架构契约

1. **账户激活码限制当前全部关闭**：
   - `KiyoriEntitlementCatalog` 中 `toolbox.model` 的 `enforcedLocally = false`；`KiyoriAccountRepository.requireEntitlement`、`KiyoriEntitlementProvider` 与 `AnimaGenerationRoute` 在未启用本地强制门禁时直接放行，不限制任何模块或功能。
   - 账号登录、激活码兑换、设备绑定与 ES256 票据校验基础设施完整保留，未来需按模块启用时只需调整目录配置。

2. **工具名称与上游只读边界**：
   - 稳定 ID 保持 `toolbox.html_packager`，稳定 AI 工具名保持 `web_packager`；用户可见名称已升级为 **「应用工坊」**（英文 `App Studio`，搜索关键词保留「网页打包」与 `WebToApp`）。
   - `libraries/webtoapp/upstream/` 与 `upstream.json` 保持 100% 原始不可修改；`tools/webtoapp/integration.py` 通过 `REPLACED_UPSTREAM_SOURCES`（共 18 份）跳过由 `libraries/webtoapp/src/main/java/` 原生替代的文件（含 `MainActivity`、`WtaTokens/Motion/Dialog/Scaffold/SwipeBack/Transitions/Card/Shapes`、`NavigationTransitions`、`AppNavigation`、`HomeScreen`、`BuildApkScreen`、`PluginManagerScreen`、`SettingsScreen`、`AboutScreen`、`AboutLegalSheets`、`AiSettingsScreen`）。

3. **IPC 绝不在 Bundle 中传匿名 `ResultReceiver`**：
   - 跨进程 `WebToAppAgentBridge` 与 `WebToAppBuildBridge` 必须使用 `Message.replyTo = Messenger(...)`（纯框架 `final Parcelable`），并校验 `message.sendingUid == Process.myUid()` 与全局异常捕获；切勿把匿名 `ResultReceiver` 放入 `Bundle` 并设置 `ResultReceiver::class.java.classLoader`（`BootClassLoader`），否则反序列化会抛出 `BadParcelableException` 直接崩溃 `:webtoapp` 进程并中断前台工作台。
   - 超过 48 KB 的请求/响应自动通过 `<dataDir>/cache/webtoapp-agent-handoff` / `webtoapp-agent-replies` 溢写文件传输，规避 Binder 1 MB 事务上限。
   - `StandardWebPackagerTools` 支持一步到位 `pack_apk`、`diagnose` 与相对工作区路径自动解析（如 `workspace/touhou-bullet`）。

4. **统一回退动效与内边距陷阱**：
   - 全工作台取消一切向内收起/缩放回退动画（`WtaSwipeBack` 去缩放直通、`WtaTransitions` 去 `scaleIn/scaleOut`、`NavigationTransitions` 纯水平滑动、`:webtoapp` 与 5 个桥接 Activity 设置 `android:enableOnBackInvokedCallback="false"`）。
   - `WtaScreen` 外层 `Box` 已消费 `Scaffold` 内边距，必须向子 `content` 传 `PaddingValues(0.dp)`，防止上游页面再次 `.padding(padding)` 造成顶栏下方出现大片空白。
   - `AppNavigation` 使用 `BackNavigationGuard` 替代 `popBackStackSafely()`（避免 `onActivityResult` 在 `ON_RESUME` 前静默丢弃退栈造成全屏空白页）；工坊设置页不保留重复的外观/语言入口（自动跟随 Kiyori）。

## 适用场景

后续迭代应用工坊 UI、扩展 `web_packager` AI 工具、编写跨进程 IPC 服务或升级 WebToApp 上游基线时必须遵循上述约束。
