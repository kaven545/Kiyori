# DeepSeek 账号登录可行性结论

观察日期：2026-12-16。状态：只读调研与专项结论已记录，登录实现未开始，真实登录与运行时 PoC 均未执行。

> 2026-12-22 交叉衔接：统一账号目录、DeepSeek API 密钥只读投影与 DSH Host 脱敏桥接口（基于上游 `0.3.0-rc.4` 基线）已登记在 [统一账号与智能体引擎融合专项](../unified_accounts_and_engines/index.md)；以下保留 2026-12-16 基于 `0.3.0-rc.1` 的原始调研证据，不改写历史结论，真实 DSH Host 运行时 PoC 与真机登录仍保持 `verification_pending`。

本文记录 Kiyori 在账号中心评估新增“DeepSeek 账号”登录时的可行性、所有权与实施边界。范围是 Kiyori 当前 Android 架构、dsh-Go 对 DSH Host 账号能力的复用方式，以及 DeepSeek Harness 0.3.0-rc.1 的官方包契约；非目标是交付登录 UI、OAuth 客户端、Node/DSH Host、模型路由或搜索行为变更。

## 1. 本轮决策

- 本轮不实现 DeepSeek 账号登录，不新增登录入口、账号状态或凭据处理代码。
- 本轮不引入 Node、DSH Host、Cordis、DeepSeek Harness 相关依赖或运行时。
- 本轮不碰 OAuth：不注册 OAuth 客户端或回调，不接入或模拟 `auth_init`、PKCE 兑换、授权页面和令牌接口。
- Kiyori 现有 DeepSeek 模型接入继续使用 API Key；不能把本结论表述为账号登录已经可用。
- 后续若重启此方向，必须先完成架构决策并满足第 7 节的准入门槛与验证清单。仅凭官方文档的静态结论不得直接进入实现。

## 2. 账号所有权与登录流程

### 2.1 真正所有者

账号能力的真正所有者是 DSH Host 中的具体服务 `DeepSeekAccount`，对应 `@deepseek-ai/dsh-deepseek-account`。它拥有浏览器登录、凭据、`account` Remote 操作以及凭据的生命周期；DeepSeek Platform 是签发授权的服务方。UI 客户端只能发起、取消或加入登录尝试，观察状态流，并读取脱敏资料、余额等展示数据，不能把账号 token 当作普通 Remote 返回值。

官方 README 明确 `resolveRequestCredential`、`getPlatformSession`、`getDeviceIdentity` 仅限 Host；凭据相关方法不会成为公开 Remote 操作。dsh-Go 的实现也注明：PKCE、Host WebServer 上的 `/oauth/callback`、授权兑换、凭据存储和 `deepseek-account` 模型路由都归 Host，token 不进入 App。

Kiyori 已有的“Kiyori 账号与权益”是独立的设备绑定与模块权益体系，与 DeepSeek 账号登录不是同一个所有者，也不能互相替代或据此自动开通权益。

### 2.2 dsh-Go 所复用的流程

1. 客户端确认本机 DSH 引擎已安装并启动。dsh-Go 只为本地连接且能提供合法回环回调来源的 Host 构造账号 API，远程 Host 的 loopback 地址对手机浏览器不可达。
2. App 调用 `account/startSignIn`，传入客户端版本、语言、时区偏移，`callbackOrigin=http://127.0.0.1:<port>`，以及 `loginSource=web`。手机使用系统 Custom Tab 时需要可见的完成页，因此不声明为 `desktop`。
3. Host 在自身 WebServer 注册临时 `/oauth/callback`，完成初始化后通过 `account/watch` 发布 `waiting-browser` 与 `authorizeUrl`。App 使用系统浏览器或 Custom Tab 打开授权页，不嵌入 WebView。
4. 用户同意后，浏览器跳到本机回环地址的回调端点。Host 校验 `state`，以一次性 S256 PKCE 兑换授权，并在跳转完成页之前提交本地授权记录。
5. App 从状态流观察到兑换、提交和 `credential-stored`，随后读取资料、余额等脱敏投影；仅在没有 API Key 配置时，才初始化可用的账号模型作为默认模型。
6. 主动退出先删除本地授权，再在后台请求 Platform 撤销；API Key 保持不变。`credential-stored` 只代表本地保存了授权，不代表 Platform 此刻仍接受它；凭据失效或 HTTP 401、业务码 `40003` 等会使 Host 清理被拒绝的授权。

参考 DSH 0.3.0-rc.1 的[账号包 README](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/packages/account/deepseek-account/README.zh.md)，以及 dsh-Go 的 `account_api.dart`（第 1–20、259–291 行）和 `account_state.dart`（第 1–10、33–43、614–683 行）；本地路径见 8.3 节。

## 3. 版本事实与依赖边界

本轮固定参照 dsh-Go 的 `runtime/locks/dsh-0.3.0-rc.1/package-lock.json` 与官方仓库标签 `dsh-v0.3.0-rc.1`。官方 master 可以继续演进，不能把其新增行为反推成 0.3.0-rc.1 已具备。

| 对象 | 0.3.0-rc.1 参照事实 | 对 Kiyori 的含义 |
| --- | --- | --- |
| `@deepseek-ai/dsh` | 根依赖锁定 `0.3.0-rc.1`；官方 CLI manifest 要求 Node `^24.22.3` 或 `>=26.13.1` | 不能由现有低版本 Node 线索推定可承载 |
| `@deepseek-ai/dsh-deepseek-account` | 已锁定 `0.3.0-rc.1`；peer 依赖包括 `dsh-authorization`、`dsh-credentials`、`dsh-host-webserver`、`dsh-typert-protocol` | 账号能力依附完整 Host，不是可单独拷出的原生登录 SDK |
| `@deepseek-ai/dsh-deepseek-account-platform` | 不在锁文件中；官方 v0.2.2-rc.1 迁移指南记录其已被移除 | 旧 platform 包 README 已过时，只能作历史沿革参考 |
| `@deepseek-ai/dsh-deepseek-auth`、`@deepseek-ai/dsh-llm-deepseek-account` | 均锁定 `0.3.0-rc.1` | 账号凭据由 Host 的认证服务释放给账号模型路由 |
| `@deepseek-ai/dsh-web-search-deepseek` | 锁定 `0.3.0-rc.1` | 旧版 Messages 原生搜索提供方 |
| `@deepseek-ai/dsh-web-deepseek-api` | 锁定 `0.3.0-rc.1` | 独立的 DeepSeek Search/Fetch API 提供方 |

版本依据：

- dsh-Go 锁定文件声明 `@deepseek-ai/dsh` 为 `0.3.0-rc.1`，并锁定上述账号、认证、模型与搜索包。
- [官方 v0.2.2-rc.1 迁移指南](https://github.com/deepseek-ai/deepseek-harness/blob/master/docs/upgrade-guide/v0.2.2-rc.1/account-remote-provider/guide.zh.md)说明 `DeepSeekAccount` 接管登录、已存凭据和 `account` Remote，旧的抽象账号类、`@deepseek-ai/dsh-deepseek-account-platform` 与 `@deepseek-ai/dsh-api-account-controller` 被移除。
- [官方 0.3.0-rc.1 CLI manifest](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/apps/cli/package.json)给出 Node `engines`；dsh-Go 的 `runtime/locks/dsh-0.3.0-rc.1/package.json` 只声明 npm 依赖，不提供 Node 可执行文件。

## 4. 凭据、模型与搜索边界

### 4.1 账号与 API Key

- **账号路线**：`deepseek-account` 模型路由由 Host 保存的授权驱动，请求使用 `x-dsh-auth-token` 及 DSH 客户端身份头，由 `ctx.deepseekAuth` 释放凭据；没有有效账号时该路线不可用。
- **API Key 路线**：`deepseek-official` 模型路由使用用户配置的 `DEEPSEEK_API_KEY` 等密钥，不读取账号 token。账号登录可在没有 API Key 时使用账号模型，但不是把账号 token 填入 API Key 字段。
- **独立生命周期**：主动退出只删除本地账号授权，API Key 仍保留；退出后可继续用 Key。API Key 的失败或 HTTP 403 不影响账号登录态。
- **不可借用登录态**：dsh-Go FAQ 明确其 headless profile 默认不启用交互凭据存储和账号服务，不会自动复用 App 登录；需要另行配置 API Key，账号登录令牌不能填进 `DEEPSEEK_API_KEY`。
- **有效期边界**：0.3.0-rc.1 README 记载账号 token 没有过期或刷新流程；由显式退出、被拒绝的凭据或服务端失效结束授权。这使直接复制 token 到独立原生客户端具有更高的长期暴露风险。

### 4.2 旧版 Messages 搜索

`@deepseek-ai/dsh-web-search-deepseek` 通过 Anthropic 兼容 Messages 接口运行 DeepSeek 原生服务端搜索，一次搜索需要一次完整辅助模型请求，耗时与生成 token 的成本都高于专用检索端点。

只有同时满足以下条件才使用账号凭据：发起会话最近的请求上下文指向 `deepseek-account` 模型路由；搜索端点与该路由基础地址同源；`ctx.deepseekAuth` 能为搜索端点释放 Host 的账号凭据。满足时使用账号凭据且不发送 API Key；其他搜索使用配置的 API Key，并同时作为 `x-api-key` 与 `Authorization: Bearer` 发送。不能仅因“已经登录”就认为任意搜索请求都会携带账号 token。

### 4.3 专用 Search/Fetch API

`@deepseek-ai/dsh-web-deepseek-api` 注册 `deepseek-search-api` 与 `deepseek-fetch-api`，每次操作直接请求 `/v1/tools/search` 或 `/v1/tools/fetch`，不消耗辅助模型轮次。其凭据由 `searchBilling`、`fetchBilling` 决定，可选 `auto`、`account`、`api-key`：

- `auto` 跟随发起会话的模型路由：`deepseek-account` 路由先账号、无账号凭据时用 API Key；`deepseek-official` 路由只用 API Key；其他路由、路由插件未挂载或会话之外，先 API Key、无 Key 时再用账号凭据。
- `account` 只用账号凭据；`api-key` 只用 API Key，二者都不自动切换为另一种凭据。凭据读取失败或所选模式没有凭据时直接失败，不会把错误当作缺失后悄悄换凭据。
- 单独配置了非空 `*BaseURL` 或 `*ApiKeyEnv` 时，只把该引用（如 `DEEPSEEK_SEARCH_API_KEY`，未设置时为 `DEEPSEEK_API_KEY`）作为 API Key 发送，从不发送账号令牌。
- 账号鉴权请求使用 Host 为端点释放的 `x-dsh-auth-token`；HTTP 401 只作废该请求实际发送的且仍匹配的凭据，API Key 的 401 不影响账号状态。退出时在途账号请求通过 `revoked` 信号终止。
- 0.3.0-rc.1 README 记载公网 Search/Fetch 路由已于 2026-10-16 接受该账号凭据。这是官方文档记录，本轮未做网络复测。

因此，Search API 不是第三种登录方式，账号登录也不能被 Kiyori 当成一把可直接复制的通用 Search API Key。上述账号计费与凭据解析是 DSH Host 内 `ctx.deepseekAccount`、`ctx.deepseekAuth`、认证和 Web 提供方协同的结果，不是任意第三方原生客户端调用 DeepSeek 接口的通用授权契约。Kiyori 若自研原生搜索插件并直接联网，不会自动继承另一套 DSH 登录的凭据。

参考 [0.3.0-rc.1 web-search-deepseek README](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/packages/web/web-search-deepseek/README.zh.md)、[0.3.0-rc.1 web-deepseek-api README](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/packages/web/web-deepseek-api/README.zh.md)，以及 dsh-Go 的 `02-models.md` 第 75–80 行和 `11-faq.md` 第 48–54 行；本地路径见 8.3 节。

## 5. Kiyori 现状与复用 DSH Host 的前置条件

### 5.1 当前边界与运行时缺口

- Kiyori 当前采用原生 Kotlin/Jetpack Compose，保留 Android 已用的 Rust/JNI；网络、凭据、AI 执行仓库等继续由原唯一所有者持有，不存在 DSH Host 对应的既有状态所有者。
- Kiyori 当前 DeepSeek 路线是原生 API Key 直连：`AIServiceFactory` 从模型配置的单 Key 或 Key 池构造 `ApiKeyProvider`，把 Key 传给继承 `OpenAIProvider` 的 `DeepseekProvider`；父类将 Key 作为 `Authorization: Bearer` 发送。它对接到的是模型 API，不是 Host 的 `account/*` 服务。
- 截至观察日，对 Kiyori 主应用源码与构建配置的定向检索未见 DSH Host、`x-dsh-auth-token`、`account/startSignIn` 或 DeepSeek 账号登录接入。Kiyori 的账号与权益由独立服务端和 Android 所有者管理，与 DSH 无关。
- 仓库内可见的 Node 运行时线索属于 WebToApp：它按需使用 `nodejs-mobile 18.20.4` 的 `libnode` 支撑导出网页应用的后端预览与运行。该版本不在 DSH 官方支持范围内，且运行时用途和所有者都不同，不能直接当作 DSH Host。
- 既往同步结论已明确：“DeepSeek Harness 专属运行时”不是现有 Kiyori 协议所有者，未被选入。重新引入它不能当作一次无关依赖升级。

当前源码依据：[CONTEXT.md](../../../CONTEXT.md)、[AIServiceFactory.kt](../../../apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/AIServiceFactory.kt)、[DeepseekProvider.kt](../../../apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/DeepseekProvider.kt)、[OpenAIProvider.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/llmprovider/OpenAIProvider.kt)、[NodeDependencyManager.kt](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/nodejs/NodeDependencyManager.kt) 和[版本与提交决策](../operit_post_1_12_1_sync/05_versions_and_commit_decisions.md)。

### 5.2 若复用 DSH Host，必须具备的前置组件

1. **Android 可用的受支持 Node**：必须运行 0.3.0-rc.1 官方声明支持的 Node 版本，并证明目标 ABI 上的进程启动、模块加载、内存、耗电与后台存活。升级或替换 WebToApp 的 Node 18 不在默认方案内，也没有证据证明它可运行 DSH。
2. **完整可信的 DSH Host 组合**：包含 Cordis Host、WebServer、授权、凭据服务、协议层、账号服务、凭据释放服务及账号模型路由。只安装 `dsh-deepseek-account` 不够；Host 还需承载 RPC/多路复用状态流、profile、进程监管与故障恢复。其安装闭合、原生模块兼容与包体积需要另行验证。
3. **手机可达的回环回调**：Host 必须在运行本机实例的同一手机上提供显式端口回环 HTTP `/oauth/callback`，授权页默认只允许配置的 Platform 来源及固定 `/dsh/authorize`、`/dsh/authorized` 路径。远程 DSH Host 的 loopback 不是手机 loopback；README 只支持本机访问或 SSH 本地转发，不支持非回环反向代理，也没有 `kiyori://` 或现成 Android 原生回调契约。
4. **在 Host 内消费凭据**：`account/*` Remote 不返回 token。Kiyori 原生 OkHttp 提供方不能直接从账号 Remote 取 token 后沿用旧链路。合理边界是由 DSH Host 实际承担 `deepseek-account` 模型调用，或由运行在可信 DSH Host 内的插件通过 `resolveRequestCredential`、`ctx.deepseekAuth` 使用凭据；把这些 Host 专用能力暴露给普通 UI 会破坏官方隔离，不应作为捷径。
5. **Android 凭据与生命周期合同**：需要明确 DSH 凭据存储的加密、备份排除、迁移与恢复；处理进程死亡、应用重启、授权失效、并发登录/取消、退出时取消在途模型任务及后台撤销。Kiyori 现有模型与 Key 由 `ModelConfigManager` 的 DataStore 持有；若同时保留原生提供方和 DSH Host，会出现两套模型、Key、默认模型与账号状态所有者，除非先划定唯一所有者或完成迁移。
6. **版本与依赖风险**：锁定的是预发布版本，账号服务刚经历包合并与旧包移除，Remote 与认证协议仍可能演进。必须固定版本、核对锁与 ABI，并设计升级/回滚与兼容测试；不能跟随官方 master 的文档自动漂移。

当前模型配置依据：[ModelConfigManager.kt](../../../apps/android/src/main/java/com/kiyori/data/preferences/ModelConfigManager.kt) 第 91–97 行；dsh-Go 的客户端边界依据为 `account_api.dart` 第 1–20 行与 `account_state.dart` 第 33–43 行。

## 6. 原生 OAuth 的边界

在已核对的 0.3.0-rc.1 官方材料中，登录是 DSH Host 内建的浏览器授权流程，`loginSource` 只区分 `web` 与 `desktop`；已鉴权客户端向 Host 提供浏览器可达的回调来源。官方 README 没有给出面向第三方 Android 应用的公开 OAuth 客户端登记、scope、回调 scheme、令牌端点或独立 SDK 合同。

因此，“原生 OAuth”不能从这些材料直接推出可行：自行实现 PKCE 或照搬 `auth_init`、授权兑换、客户端身份头和设备登记，属于依赖非公开客户端契约的内部协议复刻，版本变化时会破坏登录与凭据语义。账号 token 又没有过期/刷新流程，若脱离 Host 存入原生 App，泄露后的长期风险更高。除非官方另行提供明确的公开原生客户端或 OAuth 合同，本轮不把原生 OAuth 列入实现范围。

## 7. 未来重启条件与验证清单

### 7.1 准入条件

实现开始前必须同时满足：

- 由架构决策明确选择路线：为复用 DSH Host 而接受第二套运行时与清晰的所有权边界，或取得官方公开的原生 OAuth/客户端合同；不得同时悄悄推进两套账号体系。
- 若选择复用 Host，先完成时间盒运行时 PoC 和 Android 打包可行性验证，确认不是“为了登录 UI 引入无法交付的整套运行时”。
- 明确账号范围只影响哪些模型与搜索能力：Kiyori 账号权益不自动变化，API Key 不被删除，默认模型与在途任务由哪个所有者管理保持不变式。
- 更新本专项状态、依赖清单、风险与回滚方案后，才允许拆解登录 UI、账号资料或搜索接入实现任务。

### 7.2 验证清单（本轮全部未执行）

- [ ] **运行时**：在受测 Android ABI 与系统上启动受支持的 Node 和 DSH 0.3.0-rc.1，记录冷启动、内存、后台/前台切换、进程被杀后的恢复；确认 WebToApp 的 Node 18 未被误用。
- [ ] **Host 组合**：验证所需 Cordis 插件、Host WebServer、凭据服务、账号 Remote 与状态流可共同加载；核验固定包版本、安装闭合与升级差异。
- [ ] **真实本地登录**：在同一手机上通过系统浏览器完成真实授权并回到本机 Host 的 `/oauth/callback`，记录状态从初始化到成功、资料读取与授权持久化；不把模拟或静态阅读写成真实验收。
- [ ] **失败与取消**：覆盖取消、超时、拒绝授权、兑换失败、重复/迟到回调、重连补齐快照、并发加入尝试及退出竞争；确认迟到结果不会重新登录或覆盖更新的授权。
- [ ] **凭据安全**：确认 token 只在预期 Host 边界内，不进入日志、崩溃报告、普通 UI 状态或备份；验证持久化与恢复、401/业务码失效清理、本地退出先删、API Key 保留与后台撤销。
- [ ] **模型路由**：在没有 API Key 时由 `deepseek-account` 完成真实模型请求；明确默认模型、Key 与账号并存时的优先级，退出时取消账号在途任务且不影响原生 API Key 链路。
- [ ] **搜索路由**：分别验证旧版 Messages 搜索与专用 Search/Fetch API 的路由、同源、`auto` 与固定计费；验证自配 `*BaseURL`/`*ApiKeyEnv` 只用 API Key；验证账号退出中止在途请求、401 只失效实际发送的凭据。
- [ ] **运行保障**：验证回环端口分配与释放、代理与网络切换下的本机可达性、离线行为、升级/回滚、诊断脱敏和卸载清理；远端 Host 不得被描述为支持本机回环登录。
- [ ] **原生 OAuth 分支（仅当获官方合同时）**：核对公开客户端登记、scope、回调校验、PKCE、令牌有效期/刷新/撤销和隐私条款；未取得合同则保持不实现并记录原因。

## 8. 证据与未验证边界

### 8.1 已完成的静态核对

- 阅读 Kiyori 的文档维护规范、项目上下文、DeepSeek 原生提供方与模型配置源码，并定向检索主应用中的 DSH、账号 Remote 与 Node 线索。
- 阅读 dsh-Go 的账号 API、账号状态、模型与 FAQ 文档，以及 `runtime/locks/dsh-0.3.0-rc.1` 的依赖声明。
- 核对 DeepSeek Harness 官方仓库标签 `dsh-v0.3.0-rc.1` 的账号、认证消费、旧版搜索、专用 Search/Fetch API README 与 CLI manifest，并核对导致旧账号包移除的官方迁移指南。

### 8.2 本轮未验证

- 未执行真实 DeepSeek 登录、真实模型请求或真实 Search/Fetch API 请求；未验证官方 README 所述公网路由接受账号凭据的线上现状。
- 未在 Android 上安装或启动 DSH Host、Node 24+ 或任何新增依赖，未做 ABI、包体积、性能、内存、耗电或后台保活测试。
- 未验证 Kiyori 的代理与本地回环组合、系统浏览器回调路径、Android 凭据存储方案，也未进行安全审计或法律/服务条款评估。
- 未确认 DeepSeek 是否为第三方 Android 客户端提供公开 OAuth 或原生 SDK；没有该合同时不作“可实现”承诺。

### 8.3 本地参照位置（外部仓库）

以下为调研时读取的本地 dsh-Go 参照，不属于 Kiyori 运行时依赖：

- `D:\10_Project\dsh-Go\app\lib\state\account_api.dart`
- `D:\10_Project\dsh-Go\app\lib\state\account_state.dart`
- `D:\10_Project\dsh-Go\docs\guide\zh\02-models.md`
- `D:\10_Project\dsh-Go\docs\guide\zh\11-faq.md`
- `D:\10_Project\dsh-Go\runtime\locks\dsh-0.3.0-rc.1\package.json`
- `D:\10_Project\dsh-Go\runtime\locks\dsh-0.3.0-rc.1\package-lock.json`

### 8.4 官方资料

- [DeepSeek Harness 0.3.0-rc.1：`@deepseek-ai/dsh-deepseek-account`](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/packages/account/deepseek-account/README.zh.md)
- [DeepSeek Harness 0.3.0-rc.1：`@deepseek-ai/dsh-web-search-deepseek`](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/packages/web/web-search-deepseek/README.zh.md)
- [DeepSeek Harness 0.3.0-rc.1：`@deepseek-ai/dsh-web-deepseek-api`](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/packages/web/web-deepseek-api/README.zh.md)
- [DeepSeek Harness 0.3.0-rc.1：CLI package manifest](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.1/apps/cli/package.json)
- [DeepSeek Harness：v0.2.2-rc.1 账号服务与 Remote 导入迁移指南](https://github.com/deepseek-ai/deepseek-harness/blob/master/docs/upgrade-guide/v0.2.2-rc.1/account-remote-provider/guide.zh.md)
