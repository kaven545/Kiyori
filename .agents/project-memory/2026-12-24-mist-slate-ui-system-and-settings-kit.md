# 2026-12-24 全软件 Mist Glass UI 规范与全设置体系收口

## 核心设计决策

- 对照 `dsh-Go` 真机视觉将 Kiyori 全软件设置与壳层统一升级为原生 Jetpack Compose **Mist Glass** 设计语言，不引入第三方 UI 组件库。
- **晨雾玻璃视觉引擎（`KiyoriSurfaceTokens.kt`）**：
  - `KiyoriMistBackdropColors` + `Modifier.kiyoriMistBackdrop`：浅色 `#EBF1FE → #F6F7FC` 竖向渐变配右上雾蓝（`#ABC3FC @ 0.42`）与左下暮紫（`#D5CBEB @ 0.38`）双光晕；深色 `#1D222C → #1B1C23` 深海石板配双光晕（单次 Canvas 绘制，零离屏模糊开销）。
  - `Modifier.kiyoriGlassCardEdge` + `KiyoriUiShapes.groupCard`（`20.dp`）：浅色 `68%` 半透白卡 / 深色 `5.5%` 烟灰玻璃卡 + `0.5dp` 冷墨/浅白发丝描边 + 顶部 45% 渐隐高光边 + `0dp` 阴影。
  - `KiyoriSemanticColors.kt`：7 组柔和低饱和水彩身份色阶（全组对比度 ≥ 8:1）。
- **无实底透明顶栏与下沉搜索胶囊**：
  - `KiyoriCollapsingSettingsPage` / `KiyoriSettingsWorkspacePage` 全屏铺设 `kiyoriMistBackdrop`，静止顶栏完全透明，返回钮与顶栏操作胶囊采用悬浮磨砂玻璃圆钮，滚动时渐显羽化晨雾顶栏遮罩。
  - `KiyoriHubSearchCapsule` 采用无描边下沉半透明胶囊（`sunkenFill`）；`AssistantSections` 采用磨砂胶囊分段轨道。
- **唯一设置组件 Kit 与全设置收口**：
  - `com.kiyori.ui.components.settings` 为唯一真源（`KiyoriSettingsGroupCard`、`KiyoriSettingsSection`、`KiyoriSettingsNavRow`、`KiyoriSettingsSwitchRow`、`KiyoriSettingsSliderRow`、`KiyoriSettingsInfoRow`、`KiyoriSettingsStatusBanner`、`KiyoriSettingsExpandableRow`、`KiyoriSettingsRowDivider`）；
  - `KiyoriSettingsGroupSection`、`KiyoriHubSettings*`、`KiyoriSettingsSectionCard` 与 `KiyoriAccountCenterUi` 全部原位对齐至外置标题 + 20dp 磨砂玻璃卡片；
  - `KiyoriSettingsHomePage` 保留 4×3 结构与 54dp 行高契约，增加顶部下沉搜索胶囊、单色玻璃顶栏操作与按组统一色相的 `CircleShape` 圆形徽章；
  - 全仓清除剩余 6 处原生 `OutlinedTextField` 与 2 处原生 `AlertDialog`，`KiyoriBottomNavigation` 在工具箱、文件管理与设置页使用晨雾玻璃底栏 + `0.5dp` 顶部发丝线。
- **跨模块收口（Wave 1–4 续做）**：
  - 下沉共享下沉搜索胶囊为 `com.kiyori.ui.components.settings.KiyoriSearchCapsuleButton`（`KiyoriHubSearchCapsule` 委托），解除 `ToolboxPage` 对 `app.ai.shell` 的跨层引用；
  - `kiyoriMistBackdropColors()` 使用 `MaterialTheme.colorScheme.surface.luminance() < 0.5f` 判断明暗极性，避免自定义 `background` 误翻转浅/深色铬层；
  - 四大引擎页镜像对齐（`CodexSettingsPage` 全面切换 `KiyoriSettingsStatusBanner` / `KiyoriSettingsSection` / `KiyoriSettingsNavRow` / `SnackbarHostState`；`KiyoriRuntimePage` 升级下沉分段胶囊与 `tnum`），并清零模型配置分区、提示词页、历史页、产物存储页、备份/主题组件等残留手写 `Card`/`OutlinedCard`/`BorderStroke`；
  - 统一负一屏、快捷工具管理、数据清理、工具箱与工作台表单、文件管理首页、底部拖动抽屉（`28dp` 顶边发丝线 + `36×4dp` 拉柄）、侧抽屉（`24dp` 尾边发丝线）、AI 输入条 `28dp` 圆角、统一模型抽屉（`RuntimeModelSheet`）、对话详情五页签、扩展/市场/插件/技能卡片以及 B 站/番剧/性能监控/题库管理/文档库与窗口外壳。
  - `KiyoriMinusOneQuickToolsPage` 与 `KiyoriDataCleanupPage` 新增的纯视觉依赖已在 `config/architecture/package-ownership.toml` 精确登记。
  - 注意：`Box` 替代全屏 `Surface` 绘制 `kiyoriMistBackdrop` 时，必须提供 `CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface)`，防止深色模式未显式设色的文本/图标落回黑色。

## 适用场景

后续新增或调整任意设置页、账号页、引擎页或壳层卡片时，一律复用 `KiyoriCollapsingSettingsPage` / `KiyoriSettingsWorkspacePage`、`KiyoriSettingsSection`、`KiyoriSettingsGroupCard`、`kiyoriMistBackdropColors()` 与 `KiyoriSettingsDesignContractTest` / `KiyoriDialogAndFieldContractTest` 门禁。
