---
status: completed
observed_on: 2026-12-11
---

# 企业级产品全面审计

本专项交付基于源码与本地检查的审计报告，供维护者及 Gemini 复核、排序和实施。
审计起点为 `main` / `298b3a20c34b390bcba98b07616c50de0a6d1018`，开始时工作区干净。

## 任务契约

- 目标：主动发现缺陷、可靠性风险与有证据的优化机会，并给出可执行修复与验收标准。
- 范围：原生 Android、现有 Rust/JNI、WebChat、扩展与外部入口、数据与备份、浏览器、下载、资源管理及工程交付。
- 非目标：本轮不修产品代码、不升级依赖、不提交推送、不部署、不操作设备或远端服务。
- 交付物：详细中文报告，含证据等级、优先级、触发条件、影响、根因、建议、验证矩阵与 Gemini 交接要求。
- 验收：逐项核对源码调用链；对适合安全本地复核的问题执行定向实验；检查报告链接与结构；按仓库规则构建并核验 Debug APK。
- 授权：仅项目读取、本地验证、审计文档和控制面日记写入；任何后续实现独立授权。

## 阶段与风险

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| 发现 | 读取项目合同，确认 Git 基线与模块边界 | DONE |
| 审计 | 检查高影响入口、数据链、并发、性能与交付体系 | DONE |
| 复核 | 排除已有防护、错误推断与重复发现，执行定向检查 | DONE |
| 交付 | 生成报告、目录、文档检查及 Debug 构建 | DONE |
| 整改实施 | 完成 F01–F32 全部 32 项与 O04/O09 代码、UI 与构建验证 | DONE |
| 现场验收 | 真机多 App 广播、真实网络抓包、大题库/长流性能实测 | verification_pending |

源码证据不能代替设备复现或线上验收。涉及系统广播、OEM 生命周期、实际吞吐、内存峰值和
外部服务的项目必须保留 `verification_pending`，不能将构建与本地测试通过写成设备/线上已验收。

## 交付入口

详见 [完整审计报告](01_audit_report.md)。报告含 32 项发现（P0 2 项、P1 15 项、P2 14 项、
P3 1 项）、12 项改进建议、42 个源码导航入口、分批实施方案、验收矩阵与 Gemini 交接要求。

## 本轮验收

### 审计阶段（2026-12-11）

- formal readiness：PASS；WebChat typecheck：PASS。
- 审计查询/删除 Python 测试：7 项通过；Rust SSE：8 项通过。
- 离线探针：确认 NanoHTTPD 正文约定；复现 WebChat 无终态 EOF/未闭合尾帧行为。
- 文档检查：637 文件、0 问题，派生目录仅增加本专项导航。
- Debug：BUILD SUCCESSFUL，4m 39s；429 项任务，49 执行、380 复用。
- 最终 APK：569,038,971 bytes；`com.kiyori / 0.1.0 / 1`，arm64-v8a；SHA-256：`30cb5088fd09368b99c62e00befecd5b760029b7987f5c6b3d7624f3a2726ead`。

### 全面企业级整改阶段（2026-12-11）

- **F01–F03 / F12(工作区) / O04(Eruda)**：`LocalWebServer` 收敛至 `127.0.0.1` loopback、引入切换工作区自动轮换的随机预览租约（Header + `HttpOnly; SameSite=Strict` Cookie）与可信 Origin 校验；移除 `/api/proxy` 无条件附加全局 `CookieManager`、改为有界原始字节流转发（杜绝 `postData` 当本机文件路径读取）并增加逐跳重定向 SSRF 防护；静默文件改为有界流式 + Range + 零正文 `HEAD`；移除外部未固定 CDN Eruda 自动注入；同步修复 `WebViewHandler` 静默授予 WebView 权限与 `WorkspaceManager` 租约加载。
- **F04–F12 / F29**：`ExternalHttpApiPreferences` 新增默认关闭的 `allowLanAccess`（默认 `127.0.0.1` 回环）与 `intentIntegrationEnabled` 开关、`tokenGeneration` 轮换计数，并将 Bearer Token 迁入 `noBackupFilesDir` 的 AndroidKeyStore AES-GCM 密文文件；`ExternalChatReceiver` 与 `WorkflowTaskerReceiver` / `WorkflowRepository` 强制外部调用开关 + 常量时间令牌认证 + 限流/去重/凭据剥离，取消无目标隐式结果广播；`WebChatHttpBridge` 绑定令牌代际撤销附件 URL、对 HTML/SVG 等活动附件施加 `sandbox` CSP + `nosniff` + `Content-Disposition: attachment`、上传前检查总长度与全局配额并流式输出附件；`ExternalChatHttpServer` 落地 `ExternalChatAsyncJobStore` 幂等受理、重启中断恢复、退避回调重试与状态查询接口 `GET /api/external-chat/jobs/<requestId>`。
- **F13–F16 / F32**：更新 `backup_rules.xml` / `data_extraction_rules.xml` 排除模型与外部 HTTP 凭据 DataStore；题库向量 API Key 迁入 `noBackupFilesDir` 的 Keystore 密文库；新增全局 `KiyoriLogRedactor` 接入 `KiyoriLogger` 与 `MCPStarter`；`SkillManager` 与 `McpPluginFiles` 统一接入 `ArchiveExtractionBudget` 防 ZIP 炸弹；新增 `FileProviderShareGuard` 拦截内部敏感目录共享；清理零引用的 `ArchiveUtil.kt`。
- **F17–F23**：`RoomDatabaseBackupManager` 改为 `VACUUM INTO` / 校验 `wal_checkpoint(TRUNCATE)` 一致性快照 + 只读 `PRAGMA integrity_check` 后原子发布；`RoomDatabaseRestoreManager` 与 `RawSnapshotBackupManager` 增加恢复前完整性与版本校验、旧 `-wal/-shm` 清理、失败完整回滚及 `ChatBackupSettingsScreen` 强制重启；`ModelConfigManager` 损坏配置拒绝静默覆盖并保留原记录；`QuestionBankVectorIndex` 引入完整嵌入空间指纹（归一化 endpoint + model + schema）与不可变代际文件 + 单指针原子提交；`tools/webtoapp/integration.py` 移除 App Studio 破坏性数据库迁移。
- **F24–F28 / F30–F31 / O09**：`ChatHistoryDelegate` / `ChatServiceCore` 新增原子 `createNewChatAndReturnId`、`attachmentsOverride` 冻结请求与 `cancelMessage(chatId, expectedTurnId)` 冻结回合取消；`ExternalChatRequestExecutor`、`StandardChatManagerTool`、`WebChatHttpBridge` 全链路消除串会话、共享草稿污染与旧流误杀新回合，并将 WebChat 流式推送优化为 O(1) 增量 delta + 节流结构化投影；WebChat `chatApi.ts` 实现严格 SSE 终态状态机，`ChatViewModel.ts` 增加代际/令牌/会话守卫与 `AbortController`，新增 `clipboard.ts` 解决局域网 HTTP 复制异常并提供明确反馈；同步重构 WebChat 静态资源与 `ExternalHttpChatSettingsScreen` 安全配置 UI，修正 `01_brand_and_compatibility.md` 版本漂移。
- **本轮验证结果**：
  - WebChat `typecheck` + `build` + `sync:android-assets`：PASS。
  - WebChat SSE F27 行为探针（完整终态、无终态 EOF、未闭合尾帧、终态后事件）：3/3 项 PASS。
  - Android 定向 JVM 行为测试（`WorkspaceServerSecurityTest`、`EnterpriseSecurityHardeningTest`、`ExternalChatRequestBodyReaderTest`）：19/19 项 PASS。
  - `check_formal_readiness.py --require-main`：PASS；`check_documentation.py`：637 文件、0 问题。
  - 串行 Debug APK 构建（`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`）：BUILD SUCCESSFUL（2m 49s，429 项任务：44 执行、385 复用）。
  - 最终 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，569,038,971 bytes，`com.kiyori / 0.1.0 / 1`，SHA-256：`1446e30db792eadd65d3f6a2d4a1a8fed6886c5baff034b0f1b7b9b660b5c8e5`。
  - 真机多 App 广播、真实网络与线上服务验收仍保留 `verification_pending`。
