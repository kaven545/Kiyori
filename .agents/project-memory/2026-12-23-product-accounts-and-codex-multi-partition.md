# 2026-12-23 按产品账号中心、多分区 Codex 授权与网页隔离空间

## 学到的关键事实与决策

1. **我的账号按平台与产品直达（`ProductRegistry` / `ProductAccountUi` / `WebAccountsPage` / `CodexAccountsPage`）**：
   - 「我的账号」按 Google（Gemini 网页 / Antigravity 客户端）、OpenAI（ChatGPT 网页 / Codex 客户端）、DeepSeek（DeepSeek Chat 网页 / DeepSeek Harness 本机）组织；`ChatGptAccountDetailPage` 收敛为「ChatGPT 历史授权」，旧版 ChatGPT 套餐仅服务已绑定历史对话，模型目录与执行层禁止新建套餐会话。
   - `BrowserProfileManager` 基于 AndroidX WebKit `MULTI_PROFILE` 维护独立网页空间（加密清单 `noBackupFilesDir/accounts/web_spaces.v1`，`app_webview/` 已排除系统云备份与设备迁移），不注入宿主 JS 桥、AI 工具或 Cookie 导出，与普通浏览器和客户端授权严格隔离。
   - `BilibiliAccountRepository` 与 `BilibiliAccountStore` 升级为 schema v2 多账号按 UID 保留凭据与备注，支持切换、退出与移除。
2. **Codex 多分区隔离（目录、额度、默认账号与会话身份）**：
   - `LocalEngineLinkStore.readManagedDirectory()` 原位兼容旧单条 `managed_codex.enc` 迁移至 `ManagedCodexDirectory`；默认账号变更调用 `DefaultEnginePreference.forManagedAccount` 重置模型、强度、速度、权限与确认标志，绝不跨账号继承。
   - `CodexManagedConnectionOwner` 按 `(partitionId, grantEpoch)` 独立缓存各账号模型目录（`catalogFor(id)`）与额度快照（`rateLimitsFor(id)`），切换默认账号不会清空其他分区缓存，断连/撤销立即清除对应分区缓存；`CodexAccountsPage` 展示每账号规范额度窗口并提供带 `EXTRA_IS_SENSITIVE` 标记的一键复制设备码。
   - 对话中在 `EngineModelPanel` 切换 Codex 账号身份且已有历史/绑定时强制走内联新建分支流程，不跨身份续接原线程。
3. **多语言静态守卫**：
   - `KiyoriApplicationSettingsPages.kt` 受 `KiyoriApplicationSettingsLocalizationTest` 严格守卫，禁止出现任何原始中文字符；新增文案必须落盘 7 套 `kiyori_account.xml`（`values`、`values-en`、`values-es`、`values-id`、`values-ko`、`values-ms`、`values-pt`）。

## 适用时机

后续修改「我的账号」、Codex 多账号目录/额度、网页隔离空间、哔哩哔哩多账号或设置页本地化时遵循上述隔离边界与资源规范。
