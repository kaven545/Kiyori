# 企业级全领域安全、数据一致性与并发架构加固（2026-12-11）

## 关键不变量与架构决策

1. **工作区本地预览服务（`LocalWebServer` / `WorkspaceServerSecurity`）**：
   - 强制绑定 `127.0.0.1` loopback（含 `CloseOnExecServerSocket` 兜底拦截通配地址），每次启动、停止或切换工作区自动轮换 32 字节随机预览租约（Header `X-Kiyori-Workspace-Token` + `HttpOnly; SameSite=Strict` Cookie），仅接受同端口 `127.0.0.1` / `localhost` Origin。
   - `/api/proxy` 严禁读取全局 `CookieManager`，通过 `ExternalChatRequestBodyReader` 直接按有界字节流读取正文（禁止 NanoHTTPD `postData` 当文件路径），禁用 OkHttp 自动重定向并逐跳校验目标地址防 SSRF（屏蔽 loopback/link-local/RFC1918/ULA/metadata）。
   - 静态磁盘文件采用 `BoundedFileInputStream` + `Range` + 零正文 `HEAD` 并关闭自动 GZIP；移除未固定版本外部 CDN Eruda 自动注入；`WebViewHandler.onPermissionRequest` 默认拒绝静默设备权限。

2. **外部广播、工作流与 HTTP API 边界**：
   - `ExternalHttpApiPreferences` 持有默认关闭的 `allowLanAccess`（默认仅监听 `127.0.0.1`）、`intentIntegrationEnabled` 与 `tokenGeneration`；Bearer Token 与题库向量 API Key 均采用 AndroidKeyStore AES-GCM + `noBackupFilesDir` 密文存储并自动迁移清理旧明文。
   - `ExternalChatReceiver` 与 `WorkflowTaskerReceiver`/`WorkflowRepository` 强制授权开关 + 常量时间令牌校验 + 限流/去重/凭据剥离，取消无目标隐式结果广播（要求 `PendingIntent` 或显式 `reply_package`）。
   - `WebChatHttpBridge` 附件能力 URL 绑定 `tokenGeneration`（轮换立即撤销），对 HTML/SVG/JS/XML 等活动内容强制 `Content-Security-Policy: sandbox; default-src 'none'` + `nosniff` + `Content-Disposition: attachment`，上传解析前执行总长度与全局配额检查，文件流式输出并支持 Range/零正文 HEAD。
   - `ExternalChatHttpServer` 经 `ExternalChatAsyncJobStore` 实现 202 异步任务幂等受理、重启中断状态标记、仅重投已存结果的回调退避重试及 `GET /api/external-chat/jobs/<requestId>` 状态查询。

3. **备份恢复、配置完整性与向量索引**：
   - `RoomDatabaseBackupManager` 使用 `VACUUM INTO`（低版 SQLite 用独占事务 + 校验 `wal_checkpoint(TRUNCATE)`）生成单文件一致快照并做只读 `PRAGMA integrity_check` 后原子发布。
   - `RoomDatabaseRestoreManager` 与 `RawSnapshotBackupManager` 均在隔离目录预检、备份原代际并支持失败完整回滚，恢复后清除旧 `-wal/-shm` 且 `ChatBackupSettingsScreen` 强制重启进程。
   - `ModelConfigManager` 遇到损坏 JSON 时保留原始记录并抛出 `CorruptedModelConfigException`，禁止静默写回默认配置。
   - `QuestionBankVectorIndex` 使用归一化 endpoint + model + schema 的完整空间指纹校验构建复用与查询匹配，采用不可变代际文件 + 单指针 `active_generation.json` 原子提交；`tools/webtoapp/integration.py` 移除 App Studio 破坏性数据库迁移。

4. **聊天请求与回合身份及流式性能**：
   - `ChatHistoryDelegate` / `ChatServiceCore` 提供原子 `createNewChatAndReturnId`、`attachmentsOverride` 冻结提交与 `cancelMessage(chatId, expectedTurnId)` 冻结回合取消，消除外部新建串会话、WebChat 污染共享草稿/附件以及旧流关闭误杀新回合。
   - `WebChatHttpBridge` SSE 改为 O(1) 增量 delta + 节流结构化投影（`350ms`）；WebChat `chatApi.ts` 强制校验终态事件且不派发未闭合尾帧，`ChatViewModel.ts` 增加代际/令牌/会话守卫与 `AbortController`，`clipboard.ts` 统一处理局域网 HTTP 剪贴板能力与反馈。

## 适用场景

后续迭代工作区预览、外部 HTTP/WebChat、Tasker 集成、备份恢复、题库向量索引或日志/共享安全边界时须严格遵守上述不变量。
