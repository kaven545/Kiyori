# 2026-12-23 统一账号中心重构、多分区 Codex 授权与视觉规范

## 学到的关键事实与决策

1. **「我的账号」仅保留真实接入服务，移除空壳与伪登录**：
   - 根页（`KiyoriAccountConnectionsSettingsPage`）采用 1 张 `KiyoriAccountCompactIdentityCard` + 2 组统一 `KiyoriAccountDirectoryGroup`（`KiyoriAccountDirectoryRow` + `KiyoriAccountDirectoryDivider`）：
     - **AI 与引擎**：Codex（`ic_account_openai` 语义徽标）、DeepSeek Harness（`ic_account_deepseek` 语义徽标）、豆包
     - **应用服务**：GitHub、哔哩哔哩、Bangumi
   - 彻底移除了零消费者的 Google 身份（`GoogleConnectionOwner` / `GoogleAccountDetailPage`）、隔离 WebView 伪登录（`WebAccountsPage` / `BrowserProfileManager` / `ProductRegistry` 中的 Gemini / ChatGPT / DeepSeek Chat 网页空间与 Antigravity 占位）以及根页重复的「对话引擎」入口。
   - 「旧版 ChatGPT 套餐授权」从根页移除，仅在本机存在历史 `chatgpt_plan` 记录时条件收敛于 `CodexAccountsPage` 与 `KiyoriRuntimePage` 底部。
2. **全账号详情页统一设计系统与对齐边界**：
   - 所有账号详情页（Codex、DeepSeek Harness、ChatGPT 历史授权、GitHub、哔哩哔哩、豆包、Bangumi）统一使用 `ConnectedAccountDetailHero`（支持 `ImageVector` 与 `Painter` 双重载）+ `KiyoriSettingsGroupSection` + `KiyoriSettingsActionRow`；修复了 `ConnectedAccountScreens.kt` 与 `GitHubAccountScreen.kt` 外层 `16.dp` 与分组卡 `16.dp` 叠加导致的 `32.dp` 双重内边距错位。
3. **Codex 多分区隔离（目录、额度、默认账号与会话身份）**：
   - `LocalEngineLinkStore.readManagedDirectory()` 原位兼容旧单条 `managed_codex.enc` 迁移至 `ManagedCodexDirectory`；默认账号变更调用 `DefaultEnginePreference.forManagedAccount` 重置模型、强度、速度、权限与确认标志，绝不跨账号继承。
   - `CodexManagedConnectionOwner` 按 `(partitionId, grantEpoch)` 独立缓存各账号模型目录（`catalogFor(id)`）与额度快照（`rateLimitsFor(id)`），切换默认账号不会清空其他分区缓存，断连/撤销立即清除对应分区缓存；`CodexAccountsPage` 展示每账号额度与带 `EXTRA_IS_SENSITIVE` 标记的一键复制设备码。
4. **多语言静态守卫**：
   - `KiyoriApplicationSettingsPages.kt`、`KiyoriAccountCenterUi.kt`、`KiyoriAccountCenterPages.kt`、`ConnectedAccountScreens.kt` 受 `KiyoriApplicationSettingsLocalizationTest` 严格守卫，禁止出现任何原始中文字符；新增文案必须落盘 7 套 `kiyori_account.xml`（`values`、`values-en`、`values-es`、`values-id`、`values-ko`、`values-ms`、`values-pt`）。

## 适用时机

后续修改「我的账号」、Codex 多账号目录/额度、哔哩哔哩多账号或设置页本地化时遵循上述视觉统一标准、功能准入边界与资源规范。
