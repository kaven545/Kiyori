---
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
last_updated: 2026-12-22
---

# 统一账号与智能体引擎融合专项

本专项实施 Kiyori 的统一账号目录（仅新增 Google、ChatGPT、DeepSeek 三项连接，保留既有五账号与原数据）与双执行引擎架构（内置 Kiyori 引擎 + 独立 UID 配套应用内运行真实 `codex app-server` 的 Codex 引擎）。长期契约见 [统一账号与智能体引擎契约](../../doc-src/contracts/unified_accounts_and_engines.md)。

## 范围与边界

- **产品范围**：只新增 Google、ChatGPT、DeepSeek 三项连接；保留 Kiyori、GitHub、哔哩哔哩、豆包、Bangumi 现有入口、顺序与持久化存储。
- **必做引擎**：内置 Kiyori 引擎（含 ChatGPT 套餐受限 Responses 直连）与独立 UID 配套组件 `:codex-runtime` 驱动的 Codex 引擎；未来 DeepSeek Harness 引擎通过 `fake-dsh` 测试适配器验证契约扩展性，不提前展示未实现入口。
- **版本合同**：`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持未发布开发期 `versionName = "0.1.0"`、`versionCode = 1`。
- **证据边界**：本地 JVM 单测、Rust 单测、静态协议锁与 Debug APK 构建结果均单独记录；真实付费 OAuth 授权、GMS 真机登录、Android aarch64 Codex 二进制打包及真机跨进程隔离均保留 `verification_pending`。

## 批次实施状态（B0–B7）

| 批次 | 内容 | 状态 | 备注 |
| --- | --- | --- | --- |
| B0 基线 | 核对基线 `6f76a3a2`、既有账号与 DeepSeek 调研文档、创建专项索引与契约 | verified | 仓库与工具链核对完成 |
| B1 风险验证 | 采集宿主机真实 `codex-cli 0.178.0` JSON Schema（v2 SHA-256 `7ff933f0...`），锁定 `config/agent-runtimes/codex.lock.json`，建立 `:agent-runtime-contract` 与 `:codex-runtime` | partial | 协议锁与模块构建完成；Android aarch64 ELF 打包保持 `verification_pending` |
| B2 领域与迁移 | 纯 Kotlin `capability/accounts` 与 `capability/engines`（含纯函数 `ResolveTurnPlan`）、Android Keystore AES-GCM `DeviceRegistrationStore`、`GrantCoordinator`、Room 35 `MIGRATION_34_35` 四表、`LocalEngineLinkStore`、数据库恢复代际失效与 `package-ownership.toml` | implemented | 待真机 Room 迁移与覆盖升级实测 |
| B3 三个账号 | `GoogleConnectionOwner`、`ChatGptConnectionOwner`（动态注册回环 + `models[]` 目录）、`DeepSeekAccountBridge`（Host 脱敏桥）与 `DeepSeekApiProjection`（单密钥查余额）、账号中心 UI、引擎管理页、路由搜索与 7 套语言资源 | implemented | 真实 OAuth 与 GMS/DSH 真机现场保持 `verification_pending` |
| B4 套餐直连 | Rust `chatgpt_plan.rs` + `RequestConfiguration.access_profile`、Kotlin `AccountInferenceProfile` / `ChatGptPlanTransport` / `ModelCapabilityProfile` 认证模式隔离 / `AIServiceFactory.createAccountService` / `MultiServiceManager.acquireServiceForPlan` / 非恢复型执行账本过滤 | implemented | Rust 与 Kotlin 合同单测覆盖；真账号端到端保持 `verification_pending` |
| B5 Codex 融合 | `RuntimeConnector`（签名校验 + Binder + 管道）、`CodexRpcPeer`、`CodexEventReducer`、`CodexRecovery`、`CodexEngineAdapter`、`PrepareTurnUseCase`、`TurnPublicationPort`、`ExternalEngineTurnRunner`、`EngineAssembly` 与共享准入槽位接入 | implemented | JSONL/分片/恢复/fake-dsh 单测覆盖；真机 CLI 运行保持 `verification_pending` |
| B6 代码工作流 | `EngineToolBroker`（严格四工具白名单）、`WorkspaceGrantStore`（敏感文件/软链/穿越排除）、`PatchProposalRepository`（基线校验、原子写回、冲突与撤销）、`EngineSelectionSheet`、`EngineActivityPanel`、`EngineApprovalSheet` 与 `ConversationChangesTab` 候选补丁审阅区 | implemented | 样本 B 工作流单测覆盖；真机 UI/大字体/TalkBack 保持 `verification_pending` |
| B7 集成验证 | Rust 单测、定向 Android JVM 单测、文档目录检查、`:codex-runtime:assembleDebug` 与串行 `:app:assembleDebug` | verified | 本地静态、单测与双 APK 构建均于 2026-12-22 实测通过；真机 OAuth/GMS/DSH 与 aarch64 二进制保持 `verification_pending` |

## 关键验证与待验收记录

```yaml
case: B1-Codex-Schema
status: verified
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
observed_date: 2026-12-22
evidence_kind: host_real_cli_schema
runtime_version_and_schema_digest: "codex-cli 0.178.0 / v2=7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224"
expected: "生成真实 app-server JSON Schema 并锁定方法集与摘要"
observed: "成功生成 36+ schema 文件并登记至 config/agent-runtimes/codex.lock.json 与 tools/android/test/codex/"
```

```yaml
case: B7-Local-Tests-And-APK-Builds
status: verified
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
observed_date: 2026-12-22
evidence_kind: local_unit_static_and_debug_apk_build
expected: "Rust 单测、16 个定向 Android JVM 测试类、文档与正式准备检查、:codex-runtime:assembleDebug 与串行 :app:assembleDebug 全部通过"
observed:
  rust_tests: "cargo test --locked -p kiyori_core -> 142 passed, 0 failed"
  android_jvm_tests: "16 test classes, 85 tests, 0 failures, 0 errors"
  docs_and_readiness: "check_documentation.py (801 files, 0 issues) + check_formal_readiness.py PASS"
  codex_runtime_debug_apk:
    path: "build/android/codex-runtime/outputs/apk/debug/codex-runtime-debug.apk"
    size_bytes: 2622104
    sha256: "ecc39278402027c8c42d95dc4cf7cb9b560c46279eeaaecd54a86ab16ab42406"
  app_debug_apk:
    path: "build/android/app/outputs/apk/debug/app-debug.apk"
    size_bytes: 554761370
    sha256: "85824926fd5be29c0c3b43153f14037ae3b93367e622b12499149a6efca9fb3b"
```

```yaml
case: EN03-Android-Real-CLI
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
evidence_kind: android_real_cli
expected: "独立 UID 配套应用在 Android 真机启动真实 codex app-server 并完成多轮 thread/resume"
observed: null
blocking_reason: "尚未打包经可复现验证的 Android arm64-v8a libcodex_cli.so 及真机授权现场"
```

```yaml
case: AC03-AC08-AC10-Live-OAuth
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
evidence_kind: device_live_oauth
expected: "真实 Google Credential Manager、ChatGPT 套餐 OAuth 授权与 DSH Host 账号登录真机验收"
observed: null
blocking_reason: "本地构建环境无真实第三方 OAuth 凭据与真机 GMS/DSH 运行现场"
```
