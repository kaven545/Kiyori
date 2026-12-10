# WebToApp 网页打包重构、AI 工具与激活码策略（2026-12-11）

## 关键事实与架构契约

1. **账户激活码限制当前全部关闭**：
   - `KiyoriEntitlementCatalog` 中 `toolbox.model` 的 `enforcedLocally = false`；`KiyoriAccountRepository.requireEntitlement`、`KiyoriEntitlementProvider` 与 `AnimaGenerationRoute` 在未启用本地强制门禁时直接放行，不限制任何模块或功能。
   - 账号登录、激活码兑换、设备绑定与 ES256 票据校验基础设施完整保留，未来需按模块启用时只需调整目录配置。

2. **WebToApp 上游只读与 Kiyori 原生替换机制**：
   - `libraries/webtoapp/upstream/` 与 `upstream.json` 保持 100% 原始不可修改。
   - `tools/webtoapp/integration.py` 通过 `REPLACED_UPSTREAM_SOURCES` 跳过已被 `libraries/webtoapp/src/main/java/com/webtoapp/...` 完整重写的 14 份上游 UI/设计/入口文件（`MainActivity`、`WtaTokens/Motion/Dialog/Scaffold/Card/Shapes`、`NavigationTransitions`、`HomeScreen`、`BuildApkScreen`、`SettingsScreen`、`AboutScreen`、`AboutLegalSheets`、`AiSettingsScreen`），使重写代码成为原生可维护 Kotlin 源码且通过 `test_integration.py` 与 `audit_apk.py`。
   - 宿主通过 `KiyoriWebToAppChrome` 注入主题/语言快照、弹窗、底抽屉、底栏、搜索框与设置卡片，并通过非导出主进程窗口（`WebToAppHostAiChatActivity`、`WebToAppHostFilesActivity`、`WebToAppHostUtilitiesActivity`、`WindowsWebExportActivity`）复用 Kiyori 唯一 AI、文件、权限、开源协议与 Windows 导出 owner。

3. **`web_packager` AI Agent 工具**：
   - 主进程注册 `web_packager`（`StandardWebPackagerTools` + `Tools.System.webPackager` + `assets/packages/web_packager.js`），通过非导出同 UID 跨进程服务 `WebToAppAgentService`（`:webtoapp`）访问唯一 `WebAppRepository` / `ApkBuilder`，不打开第二个 Room 数据库实例；`build_apk` 默认同时原子导出至 `Download/Kiyori/WebApps/`。
   - 修改内置工具注册清单时必须同步更新 `ToolRegistrationInventoryTest.kt` 的 `baselineInventory`。

## 适用场景

后续迭代网页打包工作台 UI、扩展 `web_packager` AI 工具动作、升级 WebToApp 上游基线，或未来重新开启按模块激活码授权时遵循以上边界。
