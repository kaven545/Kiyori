# 2026-12-21 工具箱、界面定制、主题方案库与数据治理全面重构收尾

## 关键架构与不变量

- **语言偏好区分（`LocaleUtils`）**：
  - `LocaleUtils.getPreferredLanguageCode(context)` 返回保存的偏好（`LanguageCodes.AUTO = "system"` 表示跟随系统），与 `getCurrentLanguage(context)`（解析后的实际生效语言）严格区分。
  - Android 13+ 切换至 `LanguageCodes.AUTO` 时必须调用 `AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())`，不能写入固定解析后的 Locale，否则无法跟随系统语言动态变更。
- **便携主题方案库（`ThemeSchemeStore.kt` & `ThemeSchemesTab.kt`）**：
  - `PortableThemeScheme` 仅允许保存与交换纯视觉样式字段，持久化上限 `MAX_CUSTOM_SCHEMES = 24`（保存在 `UserPreferencesManager` 的 `custom_theme_schemes_json`）。
  - `ThemeSchemeCatalog.decodePortableJson` 严格拒绝任何包含 `uri`/`path`/`file`/`avatar`/`background`/`apiKey`/`token`/`secret`/`password`/`cookie` 键或 `file://`/`content://`/`/storage/`/`/data/`/`http(s)://` 值的输入。
  - 方案库遵循「浏览预览 ≠ 立即应用」：点击方案仅切换顶部 `ThemeSnapshotPreview` 渲染，只有显式点击「应用此方案」才写入主题偏好，且 `applyPortableThemeScheme` 保留用户既有的本机背景图、头像与字体文件。
- **对话历史与子会话治理（`ChatHistoryGovernance.kt`）**：
  - `partitionPrimaryAndSubagentChats` 严格隔离 `!isSubagent` 主会话与 `isSubagent` 子会话：统计与批量操作仅针对主会话，而 `allBoundWorkspaceCanonicalPaths` 覆盖全部会话（含子会话），确保子会话工作区不会被误判为无绑定目录而删除。
  - 批量操作始终经过 `reconcileChatSelection`，仅提交有效且当前筛选可见的 ID，并提示被当前筛选隐藏的已选项数量。
- **全设置页共享组件约定**：
  - 分区切换（TTS、GlobalDisplay、Backup、ChatHistory、AI 助手各页）统一复用 `AssistantSections`（`heightIn(min = 48.dp)`、可容纳时等分撑满轨道、溢出时平滑横向滚动），状态徽章与告警统一使用 `AssistantStatusPill` 与 `AssistantInlineBanner`。

## 适用场景

后续迭代设置模块（工具箱、语音、语言、主题/方案库、排版、全局显示、数据备份、对话历史）时，直接沿用上述纯逻辑契约与双语资源 `strings_settings_reimagined.xml`，避免重新引入硬编码中文、子会话混入统计或主题方案携带本地路径。
