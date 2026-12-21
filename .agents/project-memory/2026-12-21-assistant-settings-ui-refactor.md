# 2026-12-21 AI 助手设置工作台深度视觉与交互重构

## 关键架构与 UI 约定

- **`AssistantWorkspace.kt` 共享原语**：
  - `AssistantSections` 使用自定义 `Layout` + `BoxWithConstraints`：所有标签可在轨道宽度内放下时自动等分撑满（消除 2~4 项标签右侧灰底留白），选项较多或大字体缩放时自动退化为平滑横向滚动并居中动画（遵守 `KiyoriMotion` 与 `rememberKiyoriReducedMotion()`）。
  - 保留 `KiyoriSettingsLayoutRegressionTest` 约束（`.selectableGroup()`、`Role.Tab`、`.heightIn(min = 48.dp)`、`.selectable(`，禁用 `.fillMaxHeight(` / `.fillMaxSize(`）。
  - `AssistantNoMatches` 必须把 `onReset: () -> Unit` 放在最后一个参数以兼容尾随 Lambda 调用，并内部复用 `KiyoriStateMessage`。
  - 复用 `AssistantStatusPill`、`AssistantScopeBanner`、`AssistantInlineBanner` 统一各 AI 设置子页的状态徽章、作用域提示和内联告警/说明。
- **卡片表面与层级统一**：
  - AI 助手总览页顶部概览卡及所有模型/参数/请求头/高级/功能/权限/标签市场/MNN/自定义表情卡片统一采用 `KiyoriUiShapes.card` + `LocalKiyoriSettingsColors.current.cardBackground` + `BorderStroke(0.6.dp, settingsColors.divider)`。
  - 一级分区使用 `AssistantSections`，次级筛选/排序（如 Token 用量时间窗与排序）使用轻量 `FilterChip`，避免多个全宽分段条上下堆叠。
- **关键交互修复**：
  - 语音唤醒总开关包裹进 `KiyoriSettingsGroupCard`，避免直接裸露在浅灰分组画布上。
  - 自定义表情分组选择器迁移至 `KiyoriModalBottomDrawer`，避免 `ExposedDropdownMenu` 内嵌搜索输入框引发 Android IME 焦点冲突。
  - API 密钥池编辑弹窗补齐 `apiKeyVisualTransformation` 显隐切换（`ON_PAUSE` 自动隐藏）与空白字符校验提示；模型连接测试结果面板增加关闭按钮与通过汇总。

## 适用场景

后续合入 `codex/kiyori-settings-reimagined` 或修改任意 AI 助手设置页面时，优先复用上述 `AssistantWorkspace.kt` 共享原语，并保持 `ModelConfigSettingsContractTest`、`KiyoriSettingsLayoutRegressionTest`、`KiyoriSettingsSearchTest`、`KiyoriSettingsPagesTest` 与 `KiyoriDialogAndFieldContractTest` 全部契约。
