# 企业级全领域安全、数据一致性与并发架构加固（2026-12-11）

## 关键不变量与架构决策（含第二轮深度复审闭合项）

1. **工作区本地预览服务与出站凭据边界（`LocalWebServer` / `WorkspaceServerSecurity` / `OutboundCredentialPolicy` / `WebViewHandler`）**：
   - 强制绑定 `127.0.0.1` loopback（含 `CloseOnExecServerSocket` 兜底拦截通配地址）；**彻底废弃跨端口共享的 `__kiyori_ws_lease` Cookie 授权**，只接受严格同端口宿主拦截或文档同源闭包附加的 `X-Kiyori-Workspace-Token` 请求头，且每次启动、停止或切换工作区自动轮换 32 字节随机租约。
   - `/api/proxy` 严禁读取全局 `CookieManager`，通过 `ExternalChatRequestBodyReader` 直接按有界字节流读取正文；通过 `WorkspaceServerSecurity.createPinnedValidatingDns` 将预检验证后的 IP 直接绑定到 OkHttp 连接层 DNS（拦截 RFC1918/loopback/link-local/`192.0.0.0/24`/`198.18.0.0/15`/ULA 等，并保留原始 Host 与 TLS SNI/证书校验）；通过 `OutboundCredentialPolicy` 跨源剥离 `Authorization`/`Cookie`/`X-Api-Key` 等凭据并禁止带凭据请求 HTTPS→HTTP 降级。
   - 磁盘静态文件采用 `BoundedFileInputStream` + `Range` + 零正文 `HEAD` 并关闭自动 GZIP；虚拟工作区（SAF/repo/Linux）先查 `file_info` 元数据实现零正文 `HEAD` 与体积硬上限；移除外部 CDN Eruda 自动注入；`WebViewHandler.onPermissionRequest` 默认拒绝静默设备权限。

2. **浏览器下载凭据隔离与实时取消（`BrowserDownloadTransport` / `BrowserDownloadM3u8Runtime` / `BrowserDownloadSupport`）**：
   - `BrowserDownloadTransport` 禁用 OkHttp 盲目自动重定向，改为受控逐跳重定向并经 `OutboundCredentialPolicy` 跨站剥离原站 `Cookie`/`Authorization`/`X-Api-Key`（跨站仅从当前 profile 为目标 URL 重新取合法 Cookie）；`probe` 返回 `effectiveHeaders`，主下载和 HLS/M3U8 子资源（variant/key/map/segment）均严格复用过滤后凭据头。
   - 每任务独立维护活跃 `Call` 注册表、取消观察者与可中断退避等待；暂停、取消、删除与运行时停止立即调用 `transport.cancelActiveRequests()` 主动打断阻塞中的网络读取与重试循环，绝不影响其他并发下载任务。

3. **外部广播、工作流、HTTP API 与上传配额（`ExternalChatAsyncJobStore` / `WebChatUploadQuotaStore` / `WorkflowRepository`）**：
   - `ExternalHttpApiPreferences` 默认关闭 `allowLanAccess` 与 `intentIntegrationEnabled`，Bearer Token 与题库向量 API Key 存放在 `noBackupFilesDir` 的 Keystore AES-GCM 密文文件。
   - `WorkflowRepository` 必须先无副作用完成内部 nonce / 全局或节点级 `auth_token` 认证，认证通过后才按主体/工作流隔离命名空间消费去重表与限流额度。
   - `ExternalChatAsyncJobStore` 使用 `getSharedInstance` 单一进程级 owner（HTTP 监听重建不产生竞争 store）、写前持久化（`fd.sync()` + 唯一 `.tmp` + 原子 move）失败显式抛错、损坏 JSON 保留现场不覆盖、分离活跃上限与终态历史容量（活跃及待投递 outbox 永不被淘汰）、持久化单飞回调 outbox（区分可重试与永久 4xx 失败）。
   - `WebChatUploadQuotaStore` 为进程级唯一上传配额 owner，解析前原子预留在途槽位与字节并在重启后盘点磁盘缓存。

4. **备份恢复、数据维护屏障、配置闭环与归档/分享守卫**：
   - 所有 ZIP/流写盘必须使用 `NonClosingOutputStream` 完成 `finish()/flush()` 后在仍打开的文件描述符上 `fos.fd.sync()`，杜绝关闭包装流后 sync 抛 `SyncFailedException`。
   - `DataMaintenanceCoordinator` 提供全应用维护窗口写屏障；`RoomDatabaseBackupManager` 旧 SQLite (`< 3.27.0`) 分支在维护屏障下于**事务外**执行 `wal_checkpoint(TRUNCATE)` 并检测拷贝期间 WAL 零增长；`RoomDatabaseFileSwapTransaction` 与 `RawSnapshotBackupManager` 持久化恢复日志 `RestoreTransactionRecovery`，回滚失败绝不删除 `rollbackDir`，由 `KiyoriApplication.onCreate` / `AppDatabase.getDatabase` 启动早期自动恢复。
   - `RoomDatabaseRestoreManager` 与 `RawSnapshotBackupManager` 在替换前校验 SQLite/WAL 魔数、Room `room_master_table`/核心表及隔离迁移副本；`ArchiveExtractionBudget` 通过 `CountingInputStream`、`onEntryFinished` 与 `drainSkippedEntry` 闭合流式 ZIP data-descriptor 压缩比与跳过条目预算。
   - `FileProviderShareGuard` 引用 `KiyoriPaths` 实际内部私有目录并统一覆盖文件 UI 与工具入口（`StandardFileSystemTools`、`WebViewHandler`、`BrowserDownloadSupport`）；`KiyoriLogRedactor` 使用 JSON 转义感知匹配避免转义引号泄露秘密尾部；`ModelConfigManager` + `ModelConfigScreen` 暴露 `Ready/Missing/Corrupted` 显式状态及备份原文后重置闭环。

5. **聊天回合 Receipt 与 WebChat 前端状态机**：
   - `MessageProcessingDelegate` 直接以 `ChatTurnAdmissionCoordinator` 为唯一生产受理 owner，原子受理并返回强类型 `ChatTurnSubmissionReceipt`（绑定专属 `turnId`、`streamDeferred`、`finalAssistantMessageDeferred`、`terminalStateDeferred`），在释放槽位前发布不可变终态 `ChatMessage` 快照；`WebChatHttpBridge` 只消费自身 receipt，彻底消除全局流与“最新 AI 消息”回退。
   - WebChat `chatApi.ts` 按完整帧独立于网络分块消费 SSE（单未闭合帧上限、终态立即结束并 `reader.cancel()`、严格 UTF-8 校验）；`ChatViewModel.ts` 为前后分页、消息定位 `revealMessageForCurrentChat`、发送、上传、角色同步全面实施代际/令牌/会话守卫，且全部 `handleApiFailure` 均显式传入 `activeToken`。

6. **第三轮深度审计补充不变量（R3-01–R3-18）**：
   - **恢复协议与维护状态机**：`DataMaintenanceCoordinator` 维护显式状态机（含 `RECOVERY_REQUIRED`），不完整回滚或异常中止强制锁定直至显式恢复；`AppDatabase.getDatabase`、`ObjectBoxManager`、`QuestionBankDatabase`、`ModelConfigManager` 与 `ExternalChatAsyncJobStore` 均受准入屏障约束；`RoomDatabaseFileSwapTransaction` 与 `RawSnapshotBackupManager` 先 write-ahead 落盘 `PHASE_PREPARING`（含 `originalSha256`）再移动/覆盖任何正式文件，提交后先记 `PHASE_COMMITTED` 再清理；`RestoreTransactionRecovery.recoverPendingJournalStrict` 遇到损坏日志或无摘要可证的缺备份目标时锁定 `RECOVERY_REQUIRED`；`SqliteCandidateValidator` 对全部数据库候选执行完整页头/对齐/B-tree/WAL 帧与只读 `PRAGMA integrity_check`。
   - **结果耐久交付与背压**：`ExternalChatAsyncJobStore` 在存储故障时保留 `STATUS_RESULT_PENDING_COMMIT` 原始结果并阻断新受理，`ExternalChatHttpServer` 单飞恢复循环在存储恢复后原样落盘并续投 outbox（绝不重做回合）；`tryAccept` 强制执行 outbox 条目与字节预算。
   - **代理路由、下载 Cookie、上传租约与虚拟文件上限**：`WorkspaceServerSecurity.buildPinnedHopClient` 对会绕过目标 IP pinning 的 HTTP/SOCKS 代理显式 `403` 拒放；`BrowserDownloadTransport` 逐跳更新 `currentOrigin` 消除 `A→B→A` Cookie 错配，`BrowserDownloadSupport` 仅对 `NORMAL` profile 接线 `targetCookieProvider`；`WebChatUploadQuotaStore` 提供 `UploadConsumerLease` 与 `promoteLeaseToDurableDir` 防止已提交附件被缓存 TTL 误删；`read_file_binary` 强制支持流式 `max_bytes`。
   - **配置备份、崩溃脱敏与图片 GC**：`ModelConfigManager.backupAndResetCorruptedConfig` 写 `noBackupFilesDir/kiyori_corrupted_configs` 并做 `fsync`+回读校验，失败中止重置，重置执行记录级 CAS；`KiyoriDiagnosticRedactor` 直接委托 `KiyoriLogRedactor`，`CrashReportStore` 在写盘边界先脱敏再落盘，且 `backup_rules.xml` / `data_extraction_rules.xml` / `FileProviderShareGuard` 排除 `crash-reports/`、`Kiyori/errors/` 与 `kiyori_corrupted_configs/`；`ImageDraftStore` 引用图不完整（草稿/预设/队列损坏或未知版本）时跳过破坏性素材 GC。

## 适用场景

后续迭代工作区预览、浏览器下载、外部 HTTP/WebChat、Tasker 集成、备份恢复、模型配置或日志/共享安全边界时须严格遵守上述不变量。
