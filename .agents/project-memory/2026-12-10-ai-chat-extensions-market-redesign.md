# AI 对话、扩展中心、Operit Market v2 / API 2.0 兼容与设置重构记录

## 关键事实与契约

1. **双代市场兼容与 ToolPkg API 2.0.0 / 2.0.1 运行时（2026-12-10）**
   - `ToolPkgApiCompatibility` 现支持 `1.0.0 / 1.0.1 / 1.1.0 / 1.2.0 / 2.0.0 / 2.0.1`（不改变产品 `versionName = "0.1.0"` / `versionCode = 1`）。
   - 市场侧必须使用双代兼容集 `supportedMarketHostCompatVersions()`（`OPERIT_MARKET_COMPAT_VERSION = "1.12.2+2"` + `KIYORI_OPERIT2_MARKET_COMPAT_VERSION = "2.0.1"`）与 `isAnyAppVersionSupported(...)`，因为线上海量 1.x 插件写死 `maxAppVer = "1.99.99"`，而 2.x 插件写死 `minAppVer = "2.0.0"`，单版本号会误拦其中一代。
   - `ToolPkgLoadOrderResolver` 为 `com.operit.workflow`、`com.operit.character_cards`、`com.operit.memory` 提供原生宿主虚拟提供方，同时 `ToolPkg.callDependency` 将其路由至 Kiyori 原生工作流/角色卡/记忆工具，兼容 Operit2 的 `requires` + `public_api` 契约。
   - `ToolPkgApiV2DomainTools` 复用 Kiyori 单一状态所有者，桥接 `Tools.Media.registerFromPath`、`Tools.Models.listSummaries`、`Tools.Tts`、`Tools.Theme`、`Tools.Catalog.readToolSources`、`Tools.SoftwareSettings.exec`、`ToolPkg.toolPermissions`；`JsComposeDslBridge` 已补齐 `useEffect`、依赖感知 `useMemo`、`Theme`、`lazyItems` 与 API `2.0.1` Promise 化 `WebViewController`；`JsExecutionScriptBuilder` 序列化带 `__operit_toolpkg_module_path` 的函数为模块路径以支持 `XmlRenderHook` 直接返回屏幕组件函数。

2. **Compose 布局避坑（`SubcomposeLayout` 崩溃回归）**
   - 在 `ThinkToolsXmlNodeGrouper.kt` 等包裹 `RenderXmlContent` / `CanvasToolSummaryRow` / `StreamMarkdownRenderer`（含 `BoxWithConstraints` 等 `SubcomposeLayout`）的容器中，**严禁**使用 `Row(Modifier.height(IntrinsicSize.Min))`，必须使用 `Box` + `CanvasIndentedGuide(Modifier.matchParentSize())`，已由 `ThinkToolsXmlNodeGrouperTest` 回归锁定。

3. **内置扩展同步与设置测试契约**
   - `tools/example_packages/sync_example_packages.py` 会删除 `apps/android/src/main/assets/packages/` 中不在 `packages_whitelist.txt` 的文件；`media_studio.js` 与 `question_bank.js` 同步前需备份并在同步后恢复。
   - `KiyoriSettingsPagesTest` 严格断言 `kiyoriAiAssistantSettingsGroups` 的分组结构 `listOf(3, 4, 3, 2)` 与组内 `iconTone` 唯一性；`KiyoriSettingsLayoutRegressionTest` 要求 `WaifuModeSettingsScreen.kt` 保留单行 `catch (cancelled: CancellationException) { throw cancelled }` 与手势结束持久化滑块。

## 适用场景

后续维护 AI 对话折叠渲染、扩展市场协议、API 2.0/2.0.1 插件运行时、内置脚本同步或 AI 助手设置页时遵循以上架构契约与避坑规则。
