# 2026-12-21 全项目 UI 统一规范与高优视觉缺陷收口

## 关键架构与 UI 约定

- **设置顶栏多动作防裁切（`KiyoriSettingsWorkspacePage` / `KiyoriCollapsingSettingsHeader` / `KiyoriTopBarActionPill`）**：
  - `KiyoriSettingsWorkspacePage` 新增 `headerActionWidth: Dp = KiyoriTopBarGeometry.action.dp` 参数，并透传给 `KiyoriCollapsingSettingsHeader`；顶栏动作槽改用 `.widthIn(min = headerActionWidth).height(48.dp)`，防止多动作行（如「用户资料」保存+更多、「AI 用量与费用」币种+更多）被 48dp `CircleShape` 硬裁切。
  - 新增共享 `KiyoriTopBarActionPill`（外层 48dp 触控高 + 内层 34dp 胶囊视觉），供顶栏文字/图标胶囊动作统一复用；无顶栏动作的子分区（如 `KiyoriNetworkProxySettingsPage` 概览/订阅/规则/高级页）必须传 `headerAction = null`，避免渲染空药丸背景。
- **全设置入口统一无边框分组布局语法**：
  - 「AI 助手」「界面定制」「数据备份」「工具箱」与其余 8 个设置入口全面统一为无边框 `KiyoriSettingsGroupSection` 分组卡片与 `Icons.Outlined.*` 线框图标体系，消除厚重描边 Hero 双按钮大卡与重复状态药丸云造成的视觉割裂。
  - 新增 `kiyoriSettingsSwitchColors()` 统一设置域所有 `Switch` 配色；`KiyoriApplicationSettingsPages.kt` 全文件（含注释）必须遵守 `KiyoriApplicationSettingsLocalizationTest` 的无硬编码中文约束；`KiyoriSettingsUi.kt` 图标徽章保持 `32.dp / 20.dp` 契约尺寸。
- **浏览器主题加载条与全屏搜索操作条**：
  - `KiyoriBrowserTheme` 的 `primary` 为中性黑/白，浏览器内所有加载进度条（顶栏加载条、控制台、书签/历史/翻译弹窗）统一显式使用 `KiyoriSemanticTone.BLUE.resolveColors().icon`（无痕模式保留紫色），避免渲染为黑色进度条。
  - 浏览器全屏搜索页 `UrlActionButton`（「复制链接 / 编辑链接」）最小宽度提升至 `WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_WIDTH_DP = 58` 且使用 `widthIn(min = ...)` + `heightIn(min = 48.dp)`，防止四字中文左右裁切；搜索历史列表补齐 `navigationBarsPadding().imePadding()`。
- **全应用共用组件与工具箱画布规范**：
  - `KiyoriScrollHandle` 改用主题感知的 `surfaceContainerHighest` / `onSurface` + `outlineVariant`，修复暗色模式白块问题。
  - `ToolboxForm` 使用 `kiyoriSurfaceColors().groupedPage`、`ToolboxSection` 使用 `kiyoriSurfaceColors().card`，恢复十余个工具页在浅色模式下的灰画布/白卡层级。
  - 天气模块统一以 `MaterialTheme.colorScheme.background.luminance() < 0.5f` 判断深浅色，不再误用 `isSystemInDarkTheme()` 导致应用内切主题撕裂。

## 适用场景

后续新增或调整任意设置页顶栏动作、浏览器加载/搜索控件、工具箱表单工具或暗色适配组件时，直接复用上述组件与约束，并回归 `KiyoriSettingsPagesTest`、`KiyoriApplicationSettingsLocalizationTest`、`WebSessionSearchUiPolicyTest`、`KiyoriDialogAndFieldContractTest` 与 `KiyoriBottomDrawerMigrationContractTest`。
