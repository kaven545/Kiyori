# 2026-12-24 运行时启动预热、模型抽屉一键启动校验、Codex 底部抽屉与 ACP/文件链接修复

## 学到的关键事实与决策

1. **Antigravity MCP 并发与链接边界**：
   - `AcpHostTools` 采用有界守护线程池 + 60s socket 超时 + 每次响应显式 `closeConnection(true)` + 有界 `Transfer-Encoding: chunked` 读取（上限 512 KiB），根除 Go `net/http` Keep-Alive 复用连接在 NanoHTTPD 上串行排队或 10s 边界半开挂起。
   - `AcpTools.completedRead` / `observe` 与 `AcpEngineAdapter.handleServerRequest` 需识别 Antigravity `read_file` 的首字母大写 `"Path"` 字段及 `brain/<relative>` 相对路径，否则本轮刚生成的图片无法实时导入并进入 `kiyori_artifact_list(scope="current_turn")`。
   - `AcpImageLinks.append` 接收 `preserveLink` 判定：指向已授权工作区的 `file:///` 图片链接（如导出到工作区的 `test_robot.jpg`）原样保留，不再被误判为不可读配套私有路径并替换为 `〔图片引用无法读取〕`。
2. **本地 `file:///` 链接安全打开与前导 `/` 保护**：
   - `LinkPreviewDialog` 与 `BubbleAiMessageComposable` / `AiMessageComposable` 统一经 `openChatLinkSafely` 打开链接：本地文件支持内置 `DocumentWorkspace` 直接打开，外部应用打开经 `FileProviderShareGuard.getGuardedUriForFile` + `FLAG_GRANT_READ_URI_PERMISSION`，彻底杜绝 `FileUriExposedException`。
   - `WorkspaceOpenCoordinator.submit` 与 `FileManagerViewModel.navigateToPath` 规范化 `file:///` 与无根绝对路径，避免前导 `/` 丢失触发 `PathValidator` 的 `Invalid path: 'storage/emulated/0/...'` 报错。
3. **运行中追问能力感知与脱敏正则**：
   - `EngineSession.supportsSteer`（仅 `LiveCodexSession` 为 `true`）结合 `ConversationSubmitCoordinator.resolveInTurnAction(..., supportsLiveSteer)`，让不支持实时引导的运行时（如 Antigravity）在运行中自动排入下一轮发送队列并中文提示，不再暴露 `STEER_UNSUPPORTED`。
   - `ConversationAuditExternalShareRedactor` 路径正则排除 `()[]{}`，避免脱敏吞掉 Markdown 链接右括号。
4. **启动预热、模型抽屉快捷控制与 Codex 设置底部抽屉化**：
   - `EngineAssembly.warmupInstalledCompanionRuntimes` 在 `KiyoriApplication` 首帧后异步静默探测并预热已安装的 Codex / Antigravity 配套运行时，不阻塞冷启动且不修改会话选模。
   - `EngineModelPanel` 为 Codex 与 Antigravity 接入 `RuntimeQuickControlCard`，在「模型与运行时」底部抽屉内直接提供状态胶囊、一键启动、一键校验与账号/设置入口。
   - `CodexSettingsPage` 所有偏好项全面重构为 `KiyoriModalBottomDrawer` 底部抽屉交互，与 `AntigravitySettings` 和 `PermissionPolicyDrawer` 保持统一 Material 3 设计语言。

## 适用时机

后续维护 Antigravity ACP/MCP 通道、对话内本地文件链接打开、运行中追问、模型抽屉运行时状态或 Codex 设置页时遵循上述不变量。
