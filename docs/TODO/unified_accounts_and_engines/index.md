---
status: verification_pending
baseline: 6f76a3a2a9ee2191b9b1998ea5e585d9fa4aca11
last_updated: 2026-12-22
---

# 统一账号与智能体引擎融合专项

本专项实施 Kiyori 的统一账号目录（仅新增 Google、ChatGPT、DeepSeek 三项连接，保留既有五账号与原数据）与双执行引擎架构（内置 Kiyori 引擎 + 独立 UID 配套应用内运行真实 `codex app-server` 的 Codex 引擎）。长期契约见 [统一账号与智能体引擎契约](../../doc-src/contracts/unified_accounts_and_engines.md)。

## 2026-12-22 接续计划

从干净的 main@3f6c596dd 接续。按实际用户操作复核上轮记录。先闭合 Google 选择器、两家 OIDC 验签和 ChatGPT 单次回环，再配对本机 DSH，最后核验 Codex 可执行输入、组件协议和对话入口。界面只显示当前可用操作，费用与文件访问须在发送前明确。

验收覆盖错误回调后正确回调、取消和重登、签名与主体、Host 状态和真实 CLI 协议、双 APK 内容与签名。执行定向 JVM、文档、正式准备和串行构建检查。保留旧数据和现有模型配置，禁止隐式切换付费来源。真机与账号现场单列，未授权安装、外部账号操作及发布。回滚用反向提交恢复该基线，保持 Room 35。

### 接续结果与验收边界

- 2026-12-22 核查时，上轮浏览器等待没有闭合真实回调，Google 缺少选择器和实际验签，DeepSeek 没有可用的本机传输，旧配套包只有约 2.6 MB。账号页现在区分身份、套餐、API 配置和 DSH 配对。引擎页按状态显示下一步，移除了没有执行逻辑的停止、清理和默认切换操作。
- Android 端接入 Credential Manager、固定公钥来源的 OIDC 验签、进程持有的 ChatGPT 回环事务及 DSH 本机配对协议。Google Web 客户端 ID 由构建者本地提供，不进入仓库。第三方客户端密钥不属于移动端配置。
- 前台空白对话可显式选择 Codex，复用统一受理槽、Room 绑定和加密线程映射。仅开放 L1 文字。项目工具、代码写回、原生引擎套餐直连未开放。引擎选择、续聊、取消及计费边界见[正式契约](../../doc-src/contracts/unified_accounts_and_engines.md)。
- 通过项目 Python 执行 tools/android/test/codex/smoke_local_app_server.py 并传入锁定版本的桌面 CLI 路径。真实子进程使用配套策略及本机 Responses 夹具。首轮和重启恢复各发一次请求，输入历史从 4 项增长至 6 项。检查流式响应、关闭存储、关闭读图、子智能体及自动目标工具。此证据不覆盖真实 API 计费或 Android 进程。
- 架构检查通过独立起点副本对照。check_architecture_boundaries.py 在起点与暂存候选各报 399 项，忽略行号后仅原有 ARCH008 记录的实际摘要变化，对应 Google Play 服务 package 查询。未更新全仓历史快照。CI 分类测试 23 例、文档检查 801 文件及正式准备检查通过。
- 设备验收保持 verification_pending。分别需要登记过包名及签名的 Google Play 服务设备、实际 ChatGPT 账户与同一设备上的可信 DSH Host。验证浏览器取消、错误回调、切工作区、退出和重登。另需在同签名双包的 ARM64 设备核对握手、文本首轮、停止、重启续聊、断线不重发，并以窄屏、大字体和 TalkBack 检查布局。未安装应用，未使用真实账号，未产生付费请求。

### 2026-12-22 接续候选产物

- 首次编译修正 Row 布局与资源。首次执行刷新取消测试时，编译器已读入旧实现，新增测试复现失败。重新编译后通过字节码核对清理逻辑并复跑同一断言。主应用 15 类 72 例、配套应用 2 例、构建逻辑 1 例均通过，0 失败、0 错误、0 跳过。最终串行 :app:assembleDebug 通过。
- apksigner 校验两个 Debug APK 同签名。aapt2 核对包名和版本。主包 DEX 核验公开 Web 客户端 ID，未发现客户端密钥前缀。仅配套包携带锁定的 ARM64 可执行文件，包内 SHA-256 以及策略、许可和声明均与输入相符。

| Debug APK | 字节 | SHA-256 |
| --- | ---: | --- |
| com.kiyori | 555114178 | a0548a72fc3ce9718403f6e58cd8a16e1db904c5f9674e917a18695a1928a1a4 |
| com.kiyori.codexruntime | 137504364 | 91f309123284f1c377365d85b447cb4a77aab480c87f02953d50c6d2d9827cdb |

## 上轮范围与边界

- **产品范围**：只新增 Google、ChatGPT、DeepSeek 三项连接；保留 Kiyori、GitHub、哔哩哔哩、豆包、Bangumi 现有入口、顺序与持久化存储。
- **必做引擎**：内置 Kiyori 引擎（含 ChatGPT 套餐受限 Responses 直连）与独立 UID 配套组件 `:codex-runtime` 驱动的 Codex 引擎；未来 DeepSeek Harness 引擎通过 `fake-dsh` 测试适配器验证契约扩展性，不提前展示未实现入口。
- **版本合同**：`:app`、`:agent-runtime-contract` 与 `:codex-runtime` 均保持未发布开发期 `versionName = "0.1.0"`、`versionCode = 1`。
- **证据边界**：本地 JVM 单测、Rust 单测、静态协议锁与 Debug APK 构建结果均单独记录；当时真实付费 OAuth 授权、GMS 真机登录、Android aarch64 Codex 二进制打包及真机跨进程隔离均保留 `verification_pending`。

## 上轮批次实施状态（B0–B7）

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

## 上轮关键验证与待验收记录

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
