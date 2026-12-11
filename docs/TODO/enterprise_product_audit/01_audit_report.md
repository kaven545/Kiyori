---
document_type: product-audit
status: completed
observed_on: 2026-12-11
baseline: 298b3a20c34b390bcba98b07616c50de0a6d1018
---

# Kiyori 企业级产品全面审计报告

本报告面向 Kiyori 维护者与后续 Gemini 实施者。审计目标是主动寻找真实缺陷、系统性风险与
可验证的优化机会，形成能直接拆解任务、编写回归与验收的改进清单。

**核心结论：当前最需要优先解决的是工作区 HTTP 服务的信任边界、外部执行入口、备份恢复
一致性，以及 WebChat 的请求与会话身份。功能继续扩展之前，建议先完成这些基础可靠性工作。**
项目已有不少正确的基础设施，例如唯一运行时 owner、执行账本、审计加密、Rust 有界解析、
浏览器 Profile 隔离和 APK 审计。下面的建议以补齐这些体系为主，不主张整体重写。

本轮交付的是审计，未修复产品实现；报告完成不表示产品已达到企业级要求。
所有设备、真实网络利用、线上服务及用户现场验收仍按条目保留 `verification_pending`。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [一、基线、范围与结论边界](#一基线范围与结论边界)
- [二、优先级总表](#二优先级总表)
- [三、安全与信任边界详细发现](#三安全与信任边界详细发现)
- [四、数据持久化与恢复详细发现](#四数据持久化与恢复详细发现)
- [五、执行、并发与协议详细发现](#五执行并发与协议详细发现)
- [六、性能与交互详细发现](#六性能与交互详细发现)
- [七、企业级优化路线](#七企业级优化路线)
- [八、已存在的有效防护与排除的误报](#八已存在的有效防护与排除的误报)
- [九、建议实施顺序与拆分合同](#九建议实施顺序与拆分合同)
- [十、验证矩阵与故障注入清单](#十验证矩阵与故障注入清单)
- [十一、本轮执行证据](#十一本轮执行证据)
- [十二、可直接交给 Gemini 的实施要求](#十二可直接交给-gemini-的实施要求)

</details>
<!-- doc-toc:end -->

## 一、基线、范围与结论边界

### 1.1 可复核基线

| 项目 | 本轮观察 |
| --- | --- |
| 日期与时区 | 2026-12-11，Asia/Shanghai |
| 分支 | `main` |
| 起点 HEAD | `298b3a20c34b390bcba98b07616c50de0a6d1018` |
| 起点工作区 | 干净，`main...origin/main` 无本地跟踪 ref 的领先/落后提示 |
| 终端 gitlink | `bbf95230005c3e11ac142d7b9b5be4639db49f04` |
| 当前任务权限 | 源码读取、本地验证、审计文档及日记写入 |
| 未执行操作 | 产品修改、依赖升级、提交、推送、部署、设备操作、生产接口调用 |

`origin/main` 仅指本地现存跟踪 ref。本轮没有 fetch 或查询 GitHub，不能据此声称远端实时同步。
后续 Gemini 必须重新核对 HEAD、Git 差异和相关源码；本报告的行号是观察时的位置。

### 1.2 覆盖方式

| 领域 | 实际检查内容 | 证据边界 |
| --- | --- | --- |
| Android 外部边界 | 主 Manifest、导出广播、工作流、HTTP/WebChat、工作区服务、FileProvider、备份 XML | 检查调用链；未安装攻击测试 App、未触发真实广播 |
| 数据与恢复 | Room 备份/恢复、原始快照、模型配置、题库向量索引、部分迁移策略 | 静态核对事务、文件发布与错误路径；未恢复真实用户数据 |
| AI 与 WebChat | 外部发送、新建会话、共享输入、SSE 终态、前端异步加载及取消 | 执行了隔离网络的前端 SSE 探针 |
| 浏览器与下载 | SSL 错误、无痕 Profile、下载范围校验、工作区预览与代理 | 未实测网站、播放、系统下载和网络切换 |
| Rust/JNI | SSE 解析、搜索限额、取消注册表、JNI 字符串边界与 panic 隔离 | Rust SSE 定向测试；未重跑完整 JNI/真机矩阵 |
| 资源与性能 | APK ZIP 组成、WebChat 累计序列化、性能监控读写限制、大文件热点 | 大小与算法量可复核；未取得冷启动/功耗/温度实测 |
| 工程与文档 | formal readiness、CI 接线、工具链、迁移测试入口、依赖与文档合同 | 本地检查与源码审阅；未核验远端 Actions 状态 |
| 其他产品模块 | 从 CONTEXT、Manifest、构建输入及检索结果识别所有权和边界 | 文档、剪辑、图片、播放器、阅读、番剧等未逐控件/逐状态穷举 |

检索清单中，`apps/android/src`、`crates`、`apps/web-chat/src` 共出现 3,276 个 Kotlin 文件、
31 个 Rust 文件、14 个 TypeScript 文件、43 个 TSX 文件。该数值是上述目录的文件枚举，
包含测试及附带模板，不是逐文件精读量。Android 测试目录另枚举到 962 个 JVM 测试目录文件、
88 个 instrumentation 目录文件，也不能当作已执行测试数或覆盖率。

本报告采用跨领域风险抽样与重点调用链审计，不构成数学意义的“全仓无遗漏”证明，也不是
第三方渗透认证、合规认证或法律结论。

### 1.3 证据与优先级

| 标记 | 含义 |
| --- | --- |
| V | 本轮离线探针直接复现了所述局部行为，仍不等于 Android 端到端利用 |
| S | 源码存在明确控制流或数据流证据，触发后的设备表现尚未实测 |
| R | 风险条件和缺口有证据，但具体利用、影响范围或产品要求仍需进一步确认 |
| O | 工程改进建议，不将其包装成已发生故障 |
| P0 | 应首先关闭的严重信任边界，建议在任何扩大分发前处理 |
| P1 | 高影响正确性、安全或数据可靠性问题，建议紧随 P0 处理 |
| P2 | 条件性可靠性、性能或防护缺口，按影响与依赖安排 |
| P3 | 潜在、低可达性或维护性问题，可在相关模块收口时处理 |

P0 表示整改顺序，不表示已发现攻击事件。相关发现可能共享根因与修复，应按 owner 合并实施；
条目数量不能当作独立漏洞数量，更不能当作产品质量评分。

## 二、优先级总表

| ID | 优先级 | 证据 | 问题 | 建议修复归属 |
| --- | --- | --- | --- | --- |
| F01 | P0 | S | 工作区无鉴权代理继承普通浏览器 Cookie，调用者可借用站点身份 | Workspace/Browser |
| F02 | P0 | V+S | 工作区代理把原始 POST 正文当文件路径读取 | Workspace HTTP |
| F03 | P1 | S | 工作区服务通配监听且无鉴权，文件列表与正文暴露到非预期调用者 | Workspace HTTP |
| F04 | P1 | S | 外部聊天广播无调用方认证，可直接发起 AI 请求 | External Chat |
| F05 | P1 | S | 外部聊天结果默认通过无权限隐式广播发送 | External Chat |
| F06 | P1 | S | 工作流导出接收器仅按 action 匹配，没有可信调用方边界 | Workflow |
| F07 | P1 | R | 外部聊天在所有 IPv4 接口提供明文 Bearer HTTP | External HTTP |
| F08 | P1 | S | WebChat 附件链接不随令牌轮换撤销 | WebChat Asset |
| F09 | P1 | R | 活动附件与 WebChat 同源，持久令牌面临脚本内容风险 | WebChat Asset/UI |
| F10 | P1 | S | HTTP JSON 正文按声明长度直接分配，允许接近 2 GiB | HTTP Ingress |
| F11 | P2 | S | 上传大小限制在完整解析落盘之后执行 | WebChat Upload |
| F12 | P2 | S | 附件与工作区静态文件整文件进堆，HEAD 也走读取路径 | HTTP Assets |
| F13 | P1 | S | 通用模型/API 凭据明文落盘且未完整排除系统备份 | Preferences/Backup |
| F14 | P2 | S | MCP 启动日志输出令牌前缀，日志 owner 未统一脱敏 | MCP/Logging |
| F15 | P2 | S | Skill/MCP 解压有路径防护但缺少展开资源预算 | Extension Import |
| F16 | P2 | R | FileProvider 配置覆盖整个私有/缓存/外部目录 | Platform Sharing |
| F17 | P1 | S | Room 备份 checkpoint 后逐文件复制，没有数据库一致快照 | Backup |
| F18 | P1 | S | Room 恢复多文件逐个替换，无完整校验与整体回滚 | Restore |
| F19 | P1 | S | 原始快照在线覆盖多个 owner，旧 WAL/内存状态可能继续存在 | Raw Snapshot |
| F20 | P2 | S | 模型配置解析失败静默变默认，后续更新可覆盖原始配置 | Model Config |
| F21 | P1 | S | 题库向量构建/查询未验证完整嵌入空间身份 | Question Bank |
| F22 | P2 | S | 向量索引发布先删除旧文件，矩阵和清单不是一次提交 | Vector Storage |
| F23 | P2 | S | App Studio 保留破坏性数据库迁移入口 | WebToApp Database |
| F24 | P1 | S | 外部新建聊天丢弃返回身份，发送依赖全局当前会话 | External Chat |
| F25 | P1 | S | WebChat 发送先修改共享输入/附件，再无显式目标发送 | WebChat Bridge |
| F26 | P2 | S | WebChat 旧加载请求可覆盖新会话或退出后的状态 | WebChat UI |
| F27 | P2 | V | WebChat SSE 无终态 EOF 仍成功返回，未闭合事件也被派发 | WebChat Protocol |
| F28 | P2 | R | 旧 SSE 关闭/取消回调可能取消同聊天的新回合 | Chat Turn Lifetime |
| F29 | P2 | S | 异步回调先返回 202，但任务与回调投递不持久 | External HTTP |
| F30 | P2 | S | WebChat 每个增量重新解析并发送累计正文，工作量近似平方增长 | WebChat Streaming |
| F31 | P2 | S | 局域网 HTTP 下复制按钮依赖受限 Clipboard API | WebChat UI |
| F32 | P3 | S | 未发现生产消费者的 ArchiveUtil 保留越界解压实现 | Latent Utility |

## 三、安全与信任边界详细发现

### F01：工作区代理把站点登录身份交给未认证调用者

**优先级 / 证据：P0 / S。**

**证据：**[LocalWebServer.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/ui/features/chat/webview/LocalWebServer.kt)
的 404–421 行直接分流请求，694–707 行提供 `/api/proxy`，710–767 行接受任意 HTTP/HTTPS
目标、转发请求头，并在 739–741 行调用 `CookieManager.getInstance().getCookie(targetUrl)`
附加普通 WebView Cookie。833–843 行回显 Origin 并允许凭据。入口没有访问令牌、会话租约或
可信 Origin 校验。

**触发条件：**工作区服务器运行；调用者能访问端口 18093；目标站点在普通 WebView 中有可用
Cookie。目标站点自身的 CSRF、二次认证和服务器权限仍会影响实际操作范围。

**影响：**调用者可能读到用户登录态下的数据，或借应用代理发出有身份的站点请求。即使服务
仅改绑 loopback，同设备其他 App 及不可信本地网页仍需考虑；“本地端口”不能替代调用方认证。
不据此宣称能绕过任意站点的全部保护，也没有在真实账号上尝试利用。

**根因：**文件预览代理、跨域访问代理和浏览器账号身份被合并成了环境权限；请求未携带可核验
的授权来源。CORS 放行进一步扩大浏览器可读面，但 CORS 不是认证。

**建议：**将预览能力绑定到工作区会话与请求代际；服务只接受已授权宿主会话。代理应具有明确
目标策略、请求方法与请求头策略，重定向各跳重新验证。普通预览不得无条件读取全局 Cookie；
确需站点身份时由 Browser owner 授予指定 Profile、指定 origin、指定操作的短期能力。
不能新增第二份 Cookie 存储或通过禁用浏览器功能掩盖问题。

**验收：**未认证请求在接触 CookieManager 和网络前拒绝；其他工作区、旧租约、伪造 Origin、
同设备其他 App、LAN 客户端均不能借用身份；合法预览及明确授权的站点请求继续可用。

### F02：代理把原始 POST 正文解释成文件路径

**优先级 / 证据：P0 / V+S。**

**证据：**`LocalWebServer.kt:771–784` 调用 `session.parseBody(tempFiles)`，随后将
`tempFiles["postData"]` 命名为 `postDataPath` 并执行 `File(postDataPath).readBytes()`。
项目固定 NanoHTTPD 2.3.1，见 `gradle/libs.versions.toml:69,267`。

本轮直接使用本地已缓存的 NanoHTTPD 2.3.1 JAR，在内存中构造 HTTP 请求并执行其 HTTPSession，
没有打开监听端口，得到：

```text
POST application/json: postData={"probe":true}, keys=[postData]
POST text/plain: postData=/synthetic/audit/marker.txt, keys=[postData]
PUT application/json: postData=null, keys=[content]
```

**触发与影响：**普通 JSON POST 会被当成文件名，读取失败后变成空正文继续发送；PUT 的正文
也没有按 `content` 读取。更严重的是，原始 POST 若恰好为应用可读文件路径，现有代码会读取
该文件并把字节作为代理请求正文发送到调用者选择的 HTTP 目标。F01 的入口缺口使这成为严重
外发路径。路径读取与网络外发是源码确认；本轮没有读取或外发任何真实私密文件。

**建议：**按照真实 HTTP 字节流处理正文，设置大小上限、明确长度及编码规则，原样转发合法
字节。不能将客户端正文解释成本机文件路径；不应吞错后用空正文继续执行有副作用的请求。
复用现有有界正文 reader 的设计，但先修正 F10 的预算问题。

**验收：**JSON、文本、二进制、UTF-8 多字节、分块到达、空正文及不同方法保持约定；正文为
合成文件路径时只发送路径文本，不读取文件；解析失败返回明确错误，确认无上游请求发生。
NanoHTTPD 的原始正文约定可由[固定上游源码](https://raw.githubusercontent.com/NanoHttpd/nanohttpd/nanohttpd-project-2.3.1/core/src/main/java/fi/iki/elonen/NanoHTTPD.java)复核。

### F03：工作区“本地”服务实际通配监听且未认证文件请求

**优先级 / 证据：P1 / S。**

**证据：**`LocalWebServer.kt:57` 使用 `NanoHTTPD(port)`；188–221 行的自定义 socket 仍然
绑定传入地址，没有收窄到 loopback。固定依赖的该构造器等价于 hostname 为 null，并绑定
通配地址。404–421、787–825 行分别提供工作区正文和目录列表，未检查调用方权限。
`ChatViewModel.kt:2414–2434` 在工作区配置启用时启动此服务；`WorkspaceConfig.kt:92`
中的一个默认模板明确启用服务器。

**影响与限制：**服务器运行且网络允许访问时，其他可达客户端可读取所选工作区内容；远程
工作区还可能通过原文件工具读取其内容。现有路径规范化/canonical 检查能限制所选根目录，
但不能回答“谁能读这个根目录”。不应把路径防穿越误认为访问鉴权已完成。

**建议：**内部预览默认 loopback，强制绑定宿主预览租约；若用户确需 LAN 分享，应是独立且
明确启用的分享模式，有权限、过期与撤销语义。保留唯一 Workspace owner，明确多会话切换
时旧请求看到的根目录及权限代际。

**验收：**服务器开启后的监听地址、同机未认证读取、第二台设备读取、切工作区后的旧链接
均有明确预期；合法内部预览、远程工作区与关闭服务行为分别验证。

### F04：外部聊天广播可绕过 HTTP 的开关与 Bearer 边界

**优先级 / 证据：P1 / S。**

**证据：**主 Manifest 的 `ExternalChatReceiver` 为 `exported=true` 且无 permission。
[ExternalChatReceiver.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/integrations/intent/ExternalChatReceiver.kt)
的 46–78 行只核对 action，再直接调用 `ExternalChatRequestExecutor.execute`；Executor 的
118–132 行校验正文，没有外部调用开关、调用方认证或授权凭证。

**影响：**同设备其他 App 可尝试主动发起 AI 请求、创建聊天、使用当前聊天上下文并消耗服务
额度。下游工具仍受原工具权限约束，本报告不将其描述为“绕过全部工具确认”。

**建议：**为 Intent 集成建立独立可见的授权策略，与 HTTP 的启用状态清晰区分。需要兼容
不同签名的 Tasker 时，单用 signature permission 会破坏互操作，应设计用户绑定的调用凭证、
可验证回调或受控 IPC；不能信任 extras 中自报的 package。

**验收：**默认或未绑定调用者不可执行；合法授权 Tasker 可用；撤销立即生效；所有外部入口
统一受理、审计来源、限速及预算。导出接收器的访问控制原则见
[Android 官方说明](https://developer.android.com/privacy-and-security/risks/insecure-broadcast-receiver)。

### F05：AI 结果默认以隐式广播发给任何匹配接收者

**优先级 / 证据：P1 / S。**

**证据：**`ExternalChatReceiver.kt:49–50,99–123` 允许省略 `reply_package`，此时创建普通
`Intent(action)`，将 `ai_response`、chat ID、错误等写入 extras 后调用 `context.sendBroadcast(out)`，
没有 receiver permission。自报 reply package 也不构成受验证的原始调用者身份。

**影响：**其他 App 可注册接收对应 action，观察结果正文。返回内容可能包含基于既有对话上下文
生成的信息；实际内容依赖用户模型配置与请求。Android 的隐式广播投递规则可能影响静态
接收方式，但不能保护已动态注册的匹配监听者。

**建议：**将结果交给经过验证、与原请求绑定的显式接收者或用户授予的 PendingIntent/受控回调，
取消携带敏感正文的默认全局广播。兼容变更需给现有外部调用方明确迁移合同。

**验收：**两个测试 App 中，仅被授权调用者收到结果；监听 App 无法读取正文；伪造 reply package、
过期回调与请求 ID 重用均被拒绝或按明确策略处理。

### F06：工作流广播缺少调用者授权与触发预算

**优先级 / 证据：P1 / S。**

**证据：**Manifest 导出 `WorkflowTaskerReceiver` 且无 permission；接收器直接调用
`WorkflowRepository.triggerWorkflowsByIntentEvent`。`WorkflowRepository.kt:648–681` 遍历
所有启用工作流，仅比较 trigger action，将外部 extras 传给 `triggerWorkflow`。

**影响：**已配置 Intent 触发器的工作流能被其他本机调用者触发；具体副作用由工作流节点决定。
同一工作流多个匹配节点还会各自触发，需明确这是设计还是应去重的触发身份。

**建议：**由 Workflow owner 保存外部触发授权、输入 schema、触发 ID、并发与频率预算。既有
工作流启用不应自动等于向所有 App 授权。保留 Tasker 兼容 action，不通过改名规避边界。

**验收：**未授权 App、重复触发、超量输入、并发事件、撤销和禁用工作流分别覆盖；只有授权
触发器执行目标节点，执行审计中保留可信来源。

### F07：LAN 明文 HTTP 承载持久 Bearer 与私人对话

**优先级 / 证据：P1 / R。**

**证据：**`ExternalChatHttpServer.kt:48,553` 绑定 `0.0.0.0`；`startServer()` 未启用 TLS。
设置页 `ExternalHttpChatSettingsScreen.kt:123,127` 展示 `http://` 地址。接口使用 Bearer，
WebChat 的 `ConfigurationStateHolder.ts:1–30` 将其持久存入 localStorage。

**条件与影响：**用户显式开启服务器并通过普通 LAN HTTP 访问时，令牌、聊天正文和附件经过
未加密链路。攻击可行性依赖网络位置，本轮没有抓包或真实中间人验证。默认接口关闭是有效
保护，但不能保护用户已经启用的会话。

**建议：**按使用模式区分本机控制与远程访问；本机默认 loopback，远程访问需经过安全传输与
明确配对。评估短期会话令牌、撤销、设备绑定和连接预算。不能直接全面禁用产品已有 HTTP
兼容能力，也不要把“所有网络必须可信”隐藏在实现中。

**验收：**抓取合成请求确认安全模式不出现明文令牌；错误证书不能静默继续；旧客户端兼容
策略、撤销、LAN 可见性和后台启停均有验收记录。

### F08：附件 URL 是六小时能力，令牌轮换没有撤销它

**优先级 / 证据：P1 / S。**

**证据：**`WebChatHttpBridge.kt:163–172` 在 `requireBearerToken` 之前处理资产路由；
1334–1367 行仅凭 UUID 查表并返回正文，2845 行 TTL 为六小时。
`ExternalHttpApiPreferences.resetBearerToken/setBearerToken` 只更新偏好；
`AIForegroundService.kt:865` 对同端口服务复用实例，未因令牌变更清空资产表。

**影响：**已泄漏的附件 URL 在期限内可脱离 Bearer 读取；轮换聊天访问令牌并不能保证撤销
既有附件访问。UUID 的不可猜测性限制随机枚举，本报告不把它描述为“任意人可枚举全部附件”。

**建议：**明确是否有意采用 capability URL。若保留，应绑定会话/令牌代际、范围、到期和主动
撤销；或通过鉴权 fetch 获取 Blob 后提供给媒体组件。不要简单给 `<img>` 增加其无法发送的
Authorization 要求导致现有媒体全部失效。

**验收：**取得合成附件 URL 后轮换令牌/退出/撤销配对，旧 URL 立即失效；新媒体仍可正常
加载；过期、缓存、服务重启和多个客户端行为一致。

### F09：不可信活动附件与 WebChat 同源

**优先级 / 证据：P1 / R。**

**证据：**`WebChatHttpBridge.kt:2253–2266` 接受路径型附件，2512–2553 行读取原始内容，
2704–2714 行按 MIME 返回；资产响应只设置 no-store，未见下载强制、sandbox、nosniff 或
活动类型隔离。WebChat 同源 localStorage 保存 Bearer。前端部分图片点击会新窗口打开资产。

**条件与影响：**HTML 或 SVG 等活动内容被注册且用户直接打开时，可能在 WebChat origin 下
执行脚本并访问其存储。是否经过现有 UI 可达、具体 MIME 如何识别、浏览器怎样处理相关类型，
需用合成附件逐项验证；当前证据不支持直接断言所有图片都能造成 XSS。

**建议：**将可执行附件与控制 UI 的 origin 分离，或对活动类型强制下载/受 sandbox 的预览。
图片展示采用安全 MIME 与必要解码；不要为修复此处而擅自加入会破坏用户文件的格式转换。
持久 Bearer 的存储策略与 F07/F08 一并设计。

**验收：**合成 HTML/SVG 在直接访问、预览、新窗口、下载等路径中不能读到控制 UI 的测试
会话凭据；普通图像、音频、视频和下载继续可用。

### F10：HTTP 请求体大小允许直接分配接近 2 GiB

**优先级 / 证据：P1 / S。**

**证据：**`ExternalChatHttpServer.kt:445–464` 只限制长度到 `Int.MAX_VALUE`；
`ExternalChatRequestBodyReader.kt:20–35` 立即创建 `ByteArray(contentLength.toInt())`。
`WebChatHttpBridge.kt:2729–2758` 存在相同分配路径。ByteArray 在读取正文之前分配。

**影响：**已通过 Bearer 的请求仅声明过大 Content-Length 就可能触发堆分配失败；并发小于
上限的请求也可累积耗尽资源。`catch (Exception)` 不捕获 OutOfMemoryError。鉴权顺序是现有
防护，因此不把外部聊天该路径称为无凭据远程 OOM。

**建议：**按 JSON 请求的真实产品需求设字节与字符预算，读取前检查，读取中累计限制；设置
并发总预算、超时、拒绝状态与明确错误。不要靠捕获 OOM，也不要将限额缩小到合法长消息
无法使用。相同协议共用一个 reader。

**验收：**超限声明无需接收完整正文便拒绝；长度缺失、负数、溢出、截断、多字节、慢发送、
多个并发请求均受限。压测必须在受控进程和设备进行，不能在真实数据环境主动制造 OOM。

### F11：上传限额检查发生在完整 multipart 解析之后

**优先级 / 证据：P2 / S。**

**证据：**`WebChatHttpBridge.kt:1048–1068` 先 `session.parseBody(tempFiles)`，再检查
临时文件长度是否超过 25 MiB；没有入口级总正文预算。附件 TTL 是两小时，
`uploadsById` 未见总文件数与总字节配额。

**影响：**超大上传仍可能先消耗磁盘和解析资源，多次合法大小上传也可堆积。鉴权仍在入口
前执行；不是无认证上传。临时文件是否由 NanoHTTPD 清理与缓存目录增长需分别检查。

**建议：**在解析前执行总请求长度限制，在解析中计量真实字节；约束每会话/全局上传数量、
总空间与并发，清理孤儿文件。不能只依赖 Content-Length 或事后文件大小。

**验收：**声明过大、伪造长度、多个 part、单文件超限、总包超限、磁盘紧张、断开与进程重启
均不留下不可控增长；用户能获得准确的失败原因。

### F12：大附件与工作区文件一次性读入堆

**优先级 / 证据：P2 / S。**

**证据：**`WebChatHttpBridge.kt:2512–2553` 对文件、content URI 等使用 `readBytes()`；
`handleRegisteredAsset:1334–1364` 对 GET 和 HEAD 都先读取 payload。
`LocalWebServer.kt:492–518` 整文件读入字节数组，远程工作区路径还经历 Base64 和完整字节
转换。正常静态文件也走该路径。

**影响：**用户已有大视频/文档未必受上传 25 MiB 限制；多个请求、HEAD 探测和远程 Base64
转换会显著放大堆内存。缺少 Range 还会影响媒体随机访问。实际峰值未测。

**建议：**对二进制使用可关闭流、长度与 MIME 元数据；HEAD 不读正文；媒体支持正确 Range。
HTML 注入场景独立设置文本预算，避免为了注入而缓冲所有类型。注释里提到的历史 GZIP/
broken pipe 问题必须用回归复现，再设计流关闭与 gzip 策略，不能机械改流式后留下旧故障。

**验收：**并发读取合成大文件时堆占用接近固定缓冲预算，HEAD 零正文读取；范围请求、断开、
文件删除、content URI 与远程文件都关闭句柄并正确报错。

### F13：凭据落盘与系统备份边界不一致

**优先级 / 证据：P1 / S。**

**证据：**`ModelConfigManager.kt:34–40,145–150,180–184` 将完整 ModelConfigData JSON
写入普通 Preferences DataStore；模型 DTO 有 `apiKey`、`apiKeyPool` 和 `customHeaders`。
`ExternalHttpApiPreferences.kt:81–87` 保存 Bearer 为普通字符串；
`QuestionBankWorkspace.kt:1932–1936` 将向量 API Key 写入学习 SQLite 设置。
Manifest 允许备份，`backup_rules.xml` 和 `data_extraction_rules.xml` 对部分 Nightmare/GitHub/
下载任务做了排除，却未完整排除这些凭据载体。原始快照使用普通 ZIP 并复制多个配置目录。

**影响：**API 凭据与用户数据的备份/迁移策略没有分离；Android 沙箱和设备存储加密可以限制
平时访问，但不等于凭据没有进入备份。不能将其夸大为“任何 App 都能直接读取私有 DataStore”，
也不能将系统云备份描述成无传输加密。

**建议：**沿用现有账号 owner 的 Keystore + noBackupFilesDir 经验，分离可迁移配置与设备
绑定凭据；系统 cloud/device-transfer 和显式原始快照分别定义允许清单。显式导出是否包含
用户凭据必须有明确选择与保护合同，不能偷偷改变既有备份可恢复性。

**验收：**使用合成密钥枚举所有导出和系统备份输入，确认默认不含凭据；迁移后配置结构仍在，
重新认证提示准确；密钥丢失、设备迁移、撤销与旧数据迁移不静默降级。
默认备份范围及 noBackup 的语义见[Android Auto Backup](https://developer.android.com/identity/data/autobackup)。

### F14：MCP 启动日志记录令牌前十字符

**优先级 / 证据：P2 / S。**

**证据：**`MCPStarter.kt:284` 输出 `bearerToken?.take(10)` 和未经统一过滤的 endpoint。
`AppLogger.kt` 全部委托 KiyoriLogger；`KiyoriLogger.kt:157–165` 同时写文件和 Logcat，
387–402、569–570 行只格式化与截断，未在统一入口脱敏。文件日志默认开启。

**影响：**令牌前缀进入诊断/导出；短令牌可能整体暴露。URL 查询参数也可能包含敏感数据。
本报告未读取真实密钥，未声称所有日志已泄漏完整长令牌。网络代理日志的独立严格脱敏是
已有防护，但不覆盖 AppLogger 所有调用。

**建议：**立即删除令牌内容日志，改为“已配置”及与诊断目的相称的非秘密身份。对统一日志
的正文、异常消息与 URL 建立脱敏合同；保留可诊断的错误类型、请求 ID 与错误码。

**验收：**合成短/长令牌、URL 查询、Authorization、异常链同时经过文件和 Logcat，均无
原值；有界日志与诊断能力不回退。

### F15：扩展导入缺少解压资源预算

**优先级 / 证据：P2 / S。**

**证据：**`SkillManager.kt:489–520` 有 canonical 防穿越和取消检查，但循环一直写到 EOF，
未见条目数量、单文件、总展开字节或压缩比限制。`McpPluginFiles.kt:47–91` 会把目录表转
List 并逐条展开，也未见展开资源预算。MCP 已有重复路径检查和 staging 原子发布。

**影响：**用户导入的合法路径压缩包仍可造成大量文件、磁盘占满或目录表内存压力。路径安全
与资源安全是不同合同，不能因已有 Zip Slip 防护就略过此项。

**建议：**建立可取消且累计计量的归档读写预算，预检只能辅助，不能信任 ZIP 声明大小。
对真实大型插件给清楚可调整的容量策略；超限失败不能替换原安装。

**验收：**高压缩比、未知 entry size、数万小文件、重复路径、嵌套目录、取消、磁盘不足
和升级失败后原插件仍可用。

### F16：FileProvider 路径范围过宽

**优先级 / 证据：P2 / R。**

**证据：**[file_paths.xml](../../../apps/android/src/main/res/xml/file_paths.xml)
配置 `files-path path="."`、`cache-path path="."`、`external-files-path path="."`，并有
覆盖整个 external root 的 `external-path path="."`。

**影响：**配置本身不等于无权限读取整个目录；FileProvider 的 exported 与 URI grant 仍是
重要保护。但任何误授 URI 的影响面包含了比实际导出需求更广的文件，应降低错误放大半径。

**建议：**梳理真实分享与安装消费者，使用专用、受控的导出目录或明确子路径；对必须分享
任意用户文件的能力制定单文件 grant 和来源校验，而不是贸然移除根路径破坏文档/文件管理。

**验收：**合法图片、文档、APK 分享可用；内部凭据/数据库路径无法被普通分享流程生成 grant；
只读需求不授写权限。依据见[Android FileProvider 路径建议](https://developer.android.com/privacy-and-security/risks/file-providers)。

## 四、数据持久化与恢复详细发现

### F17：Room 备份没有形成一致数据库快照

**优先级 / 证据：P1 / S。**

**证据：**`RoomDatabaseBackupManager.kt:70–109,112–153` 在数据库仍开放时调用
`PRAGMA wal_checkpoint(FULL)`，未读取其 busy/checkpoint 返回值，随后依次复制 DB、WAL、SHM。
`RoomDatabaseBackupRestoreLock` 只协调备份/恢复入口，不协调所有正常 DAO writer。

**触发与影响：**checkpoint 完成后仍可有写入或新 checkpoint；逐文件拷贝可能横跨不同数据库
时刻。失败被记录后仍继续备份。是否实际损坏依赖时序，当前不能声称已有用户备份损坏。

**建议：**采用 SQLite 支持的一致快照机制，或通过唯一 DB owner 进入短暂、明确的静止窗口
完成一致复制。不要只加一个更大的备份 mutex。备份完成需只读打开、integrity 检查、逻辑
行数/关联核验，再原子发布；校验前不能覆盖最后一个有效副本。

**验收：**并发 writer、长读事务、checkpoint busy、WAL 轮换、磁盘不足与中途终止下，备份
要么有效且对应某一一致时刻，要么明确失败，不能留下被列为成功的混合副本。

### F18：Room 恢复是三个独立 rename，而不是一次恢复事务

**优先级 / 证据：P1 / S。**

**证据：**`RoomDatabaseRestoreManager.kt:110–188` 在关闭 DB 后直接解压三类文件，
仅检查 DB 条目存在及旧侧文件是否有对应条目，未见恢复前 SQLite header、integrity、schema
兼容性验证。DB/WAL/SHM 在 173–181 行逐个 `atomicallyReplaceDatabaseFile`；失败只删除
剩余 tmp，没有恢复此前已替换的文件。

**触发与影响：**DB 替换成功后 WAL 替换失败、进程终止或坏包输入，会留下混合代际数据库。
单文件 ATOMIC_MOVE 不能保证多文件事务。已有显式失败不能防止失败前的持久状态改变。

**建议：**先在隔离目录形成可打开、可检查的候选；通过 DB owner 停止所有使用者，备份旧
代际，再以可恢复的目录/指针提交或恢复日志切换。主 DB 与 WAL 必须是同一已验证快照，
SHM 应按 SQLite 约定处理，不能把它当用户内容文件机械迁移。

**验收：**在每次 rename 前后注入失败/终止；重启只能看到完整旧代际或完整新代际；坏包、
重复条目、数据库兼容性失败时原库保持可用；恢复成功才能展示成功提示。

### F19：原始快照在线覆盖存储，但运行时 owner 没有整体退场

**优先级 / 证据：P1 / S。**

**证据：**`RawSnapshotBackupManager.kt:301–342` 关闭 Room/ObjectBox 后，依次覆盖 files、
external_files、shared_prefs、datastore、databases；599–647 行只覆盖包内存在的文件，
原目录其他文件继续保留。未见跨目录 rollback，也未见停止 DataStore、SharedPreferences、
服务和其他 writer 的统一恢复租约。`ChatHistoryManager.kt:222–223` 已长期持有 DB 与 DAO。
`ChatBackupSettingsScreen.kt:1233–1256` 对 Room 恢复允许“稍后重启”。

**影响：**旧数据库侧文件可能未随候选内容清除或重建；内存中的旧配置可继续运行或写回；
持有旧 DAO 的组件可能继续使用已关闭连接。不能仅凭关闭静态 INSTANCE 认定所有消费者已
重新绑定。部分复制失败会同时留下旧/新多领域状态。

**建议：**统一恢复状态机：完整预检 → 进入维护模式 → 停止 owner/writer → 生成回滚点 →
切换完整代际 → 重新启动 owner 或安全重启 → 验证。若业务不支持在线重绑，恢复后不应继续
放用户进入正常可写界面。对不在快照中的数据，明确“保留、清除、不可恢复”的领域策略。

**验收：**活跃聊天/附件/后台任务、原库有 WAL 而备份无 WAL、跨设备快照、各目录复制失败、
用户拒绝立即重启等场景，都不能产生混合状态或静默覆盖恢复结果。

### F20：损坏模型配置会被默认对象静默覆盖

**优先级 / 证据：P2 / S。**

**证据：**`ModelConfigManager.kt:157–169` 对解析异常直接生成默认配置；187–218 行更新
逻辑再次如此处理，并把 transform 后的默认对象写回原 config key，没有保留异常或原始记录。

**触发与影响：**某个 JSON 损坏或不兼容时，UI 看起来只是默认值；之后改名称或单字段可丢失
原模型、端点及其他配置。并非所有字段缺失都会触发，宽松解析已兼容部分旧数据。

**建议：**把“没有配置”与“配置损坏/不兼容”分为不同状态。损坏记录应保留并可恢复，显示
可诊断错误；不能在读取失败后继续对默认对象执行普通更新。兼容迁移应是显式、可测试转换。

**验收：**截断 JSON、错误字段类型、旧协议配置、未知字段、单项损坏而其他项正常时，不丢
原始记录、不误连默认服务；用户确认修复/重置后才改变持久状态。

### F21：向量索引按模型名和维度复用，不足以证明同一空间

**优先级 / 证据：P1 / S。**

**证据：**`QuestionBankVectorIndex.kt:187–207` 只用 `prev.model == model` 复用旧向量，
虽然 manifest 保存 endpoint，却未用于该判断；375–409 行查询使用当前配置的模型生成查询
向量，仅检查维度是否相等，没有确认与索引模型/端点相同。
`QuestionBankWorkspace.saveVectorConfig:1939` 已清查询缓存，但未使旧矩阵失效。

**场景：**相同模型名字换了实际部署/端点，增量构建把旧新向量混用；或模型 A 索引配上同维
模型 B 查询，维度检查通过但相似度不再有可靠意义。查询请求期间索引代际变化也需一起处理。

**建议：**定义嵌入空间指纹，至少含归一化 endpoint、模型/部署身份、维度、文本预处理和
索引 schema；查询绑定所读矩阵的不可变代际。服务商若无法提供模型修订身份，应明确用户
负责何时重建，不能假定同名等价。内容版本是否需要增量重算另行核对题目稳定 ID 合同。

**验收：**A→B 同维模型、同名不同端点、修改配置后未重建、构建期间切配置和查询期间换代，
均要拒绝不兼容组合并提示重建；同指纹续建不额外消耗已确认有效的嵌入费用。

### F22：向量矩阵与清单的发布存在删除窗口

**优先级 / 证据：P2 / S。**

**证据：**`QuestionBankVectorIndex.kt:602–604` 先删除原矩阵再 rename 临时矩阵；
629–631 行先删除原 manifest 再 rename；矩阵和 manifest 又分两次操作。
已有读写锁防进程内并发，但无法保护崩溃/断电后的磁盘状态。

**影响：**删除后 rename 失败、矩阵已换而清单未换，可能导致索引不可用；需要重建的向量
还可能产生重新付费。它是派生索引损失风险，不等同题库原始数据被删除。

**建议：**用不可变代际目录加一个小型原子指针，或具备可靠替换/恢复语义的成对提交设计。
候选完整验证并持久化后再发布，旧代际回收延后；不要用“文件名叫 atomic”代替崩溃一致性。

**验收：**在删除/rename/manifest 写入/指针切换处逐点注入失败，重启可使用上一完整代际或
新完整代际，清单与矩阵永不混用；磁盘不足不会先丢掉旧索引。

### F23：App Studio 仍允许破坏性数据库迁移

**优先级 / 证据：P2 / S。**

**证据：**内置 WebToApp 的 `AppDatabase.kt:1395–1396` 调用
`fallbackToDestructiveMigrationOnDowngrade()` 与 `fallbackToDestructiveMigrationFrom(1..7)`。
该模块已有很长的显式迁移链，不能将此项误报为“完全没有迁移”。

**条件与影响：**旧 schema 或高版本数据库进入当前运行时且命中对应策略时，可能删表重建。
Kiyori 尚未发布并不表示开发用户从来没有已有项目；是否允许导入这些历史数据需核对合同。

**建议：**明确支持的数据库世代与降级策略；默认保留原库、失败可诊断，必要转换先备份。
只有确实可丢弃的派生数据才能由其 owner 明确重建，项目源码和用户配置不能静默删除。

**验收：**旧版、更新版、导入旧备份及迁移失败时保持用户项目可恢复；构建与文档同步
记录不支持的 schema，禁止仅降低 version 或删库让测试通过。

## 五、执行、并发与协议详细发现

### F24：新建外部聊天后未使用创建结果中的 chat ID

**优先级 / 证据：P1 / S。**

**证据：**`ExternalChatRequestExecutor.kt:179–189` 调用 `createNewChat` 后丢弃 ToolResult；
195–198 行仅在 `!createNewChat` 时传入 chat_id。`StandardChatManagerTool.kt:1087–1145`
用创建前后聊天列表差异识别新 ID，缺少创建操作的直接返回身份；1581–1641 行缺目标时按
当前会话发送。

**场景与影响：**新建失败仍可能继续发送；并发创建、用户切聊天或第二个外部请求交错，消息
可能发到错误会话。聊天列表差异也可能识别到另一个并发创建者的新会话。

**建议：**让唯一 Chat owner 原子返回本次创建结果的稳定 ID，显式检查成功；随后冻结目标
chat ID 并传入发送。不能再加一份“当前聊天”状态；全局 UI 选择与后台发送应解耦。

**验收：**创建失败不发送；两个并发创建分别收到不同正确 ID；创建后立即切聊天不影响发送
目标；恢复、取消、已有聊天发送均保持原行为。

### F25：WebChat 服务端通过共享输入和附件提交请求

**优先级 / 证据：P1 / S。**

**证据：**`WebChatHttpBridge.kt:1156–1175` 先切全局聊天、清空共享附件、加附件和更新输入，
1211 行调用无显式 chatId/message/attachments 的 `core.sendUserMessage`。
这些步骤没有在本桥中作为一个冻结输入的原子提交。

**影响：**Web 客户端 A/B 或手机 UI 与 Web 并发时，发送目标、正文、附件和角色选择可在
提交前被其他请求修改。服务内已有局部锁不能替代跨这整个输入快照的提交合同。

**建议：**复用 Chat owner 的显式后台发送能力，传入不可变请求对象：chat ID、文本、附件
引用、模型/角色绑定和来源。输入框草稿仍归 UI，不能作为后台请求队列。对外提供可追溯的
执行 ID，防止一个客户端取消另一个客户端的回合。

**验收：**双 Web 客户端、Web+手机、附件加入中切会话、同会话并发与不同会话并发，逐项
核对持久消息、模型请求、附件与响应所属身份。

### F26：前端旧请求可回写新会话及退出后的界面

**优先级 / 证据：P2 / S。**

**证据：**Web `ChatViewModel.ts:738–805` 的 loadBootstrap/loadConversation 在 await 后
无当前 token、chat ID 或代际校验，直接 setTheme/setMessages 等；809–854 行 useEffect
启动请求却没有取消或失效回调。1076–1086 行流结束后还会加载当时旧目标并 merge 到当前列表。

**场景：**快速 A→B 切换、请求 A 慢于 B、退出时旧请求仍在途、流式 A 结束时界面已切 B。
结果可显示错误聊天内容或将旧会话页合并进当前状态；不表示服务端持久消息一定已写错。

**建议：**以 token/session/chat/request 代际控制发布，所有成功、失败和 finally 都校验；
AbortController 用于节省资源，身份校验用于保证正确性，两者都需要。分页、主题、角色与
模型选择也应遵循同一策略。

**验收：**用可控延迟让旧请求最后完成，验证无旧状态回写；退出后旧 401 不得清掉新登录；
分页与流结束刷新不跨聊天合并，loading 状态由当前请求持有。

### F27：WebChat SSE 将无终态 EOF 当作正常结束

**优先级 / 证据：P2 / V。**

**证据：**`chatApi.ts:397–422` 在 reader.done 后正常返回，并将残余 buffer 当事件解析。
没有要求出现 assistant_done/error，也没有要求尾事件以 SSE 空行闭合。
本轮加载真实 `chatApi.ts`，仅擦除类型并以合成 fetch/Response 测试，结果如下：

| 输入 | 当前结果 | 正确合同建议 |
| --- | --- | --- |
| 完整 assistant_done | resolve，派发 done | 成功结束 |
| 只有闭合 assistant_delta 后 EOF | resolve，只有 delta | 标记中断/未知提交状态 |
| 未闭合 assistant_delta 尾帧 | resolve，并派发 delta | 不把未闭合帧当完整事件 |

**影响：**连接正常关闭也可能丢终态；当前 API 层无法区分完整完成和未确认完成。上层 finally
还会清 streaming 并尝试刷新，可能掩盖协议层缺口，不能依赖刷新一定救回。

**建议：**建立显式流状态机，校验事件结构、终态、EOF、UTF-8 和有界 buffer。中断时只
查询/续接同一执行，不自动重发有副作用的消息。Rust SSE 已有正确终态边界经验，可对齐
协议原则但不必强迫 Web 依赖 Rust。

**验收：**空流、半帧、UTF-8 分割、CRLF、无终态 EOF、重复终态、终态后事件、超长帧和
取消均有独立断言；UI 显示中断，不伪造成功、不自动重复发送。

### F28：SSE 关闭回调只携带聊天身份，没有冻结回合身份

**优先级 / 证据：P2 / R。**

**证据：**`WebChatHttpBridge.kt:1288–1318` 的断开和 FilterInputStream.close 都调用
`core.cancelMessage(chatId)`；`StandardChatManagerTool.kt:1705–1707` 的 cancelAction
也如此。`MessageProcessingDelegate.kt:813–820` 到调用取消时才读取 activeTurnId。

**场景与影响：**旧 HTTP 响应完成后，其网络关闭回调若延迟到下一回合开始，将捕获下一
回合的 activeTurnId 并取消它。内部 expectedTurnId 能保护“调用取消之后”的竞争，但不能
证明此取消源本来就属于当前回合。时序可达性仍需定向并发测试。

**建议：**开始会话时由 Chat owner 返回回合租约/操作 ID，所有断开、超时、取消、清理都只
作用于该租约；成功终态消费后的关闭只释放资源，不重复取消活跃回合。

**验收：**人为延迟旧响应 close，在新回合开始后触发；新回合继续，旧回合取消幂等；用户
主动停止和客户端断开仍能停止其自己拥有的请求。

### F29：202 异步任务与回调没有可靠投递状态

**优先级 / 证据：P2 / S。**

**证据：**`ExternalChatHttpServer.kt:224–234` 在 serviceScope.launch 后立即返回 202；
424–442 行同步投递回调，失败仅日志，没有持久 outbox、查询结果或确认状态。
入口 request_id 只在模型与响应之间传递，未见受理去重记录。

**影响：**进程退出会丢待执行或待投递任务；客户端收到 202 后不能可靠查明是否执行；
回调丢失后重发同 request_id 可能重复生成或重复工具副作用。当前未承诺 exactly-once，
不能将“没有保证”误写成“已有 exactly-once 实现损坏”。

**建议：**定义请求受理语义、幂等键和状态查询，复用已有执行账本；模型执行与回调投递分离。
持久 outbox 的重试只重投同一结果，不能再次执行原 AI 请求。回调目标须绑定授权并考虑
重定向、敏感数据、内部网络目标与用户预期，不能一刀切禁止合法局域网回调。

**验收：**202 前后终止、执行后回调前终止、回调超时/5xx、重复请求、重启恢复，均能查询
唯一受理/执行状态；结果重复投递可去重，无重新生成。

## 六、性能与交互详细发现

### F30：流式事件重复携带并解析全部已生成正文

**优先级 / 证据：P2 / S。**

**证据：**`WebChatHttpBridge.kt:1241–1258` 每个 chunk 追加 StringBuilder，然后
`assistantContent.toString()` 构建完整消息；1948–1982 行再次解析全部正文生成 contentBlocks。
事件同时包含 delta、完整 contentRaw 与结构化块。前端随后再次更新消息和渲染。

**算法影响：**固定大小 chunk、n 个事件时，累计文本处理量近似 1+2+…+n。
例如每 chunk 50 字符、2,000 个事件，最终 100,000 字符，仅累计正文就发送约
100,050,000 字符，尚未计 JSON 转义、contentBlocks 和前端解析。这是代码结构的数量推导，
不是设备网络或耗电实测。

**建议：**协议主要发送有身份的增量/修订；结构化投影采用增量解析或有上限的节奏刷新；
完整权威快照用于终态及恢复。必须保留服务商修订、工具闭合与审计一致性，不能简单拼 delta
后宣称原始文本永不回退。

**验收：**1k/10k/100k 字符和高频小 chunk 的总出站字节、解析 CPU、UI 帧耗时随文本量
近似线性；断开/重连、修订、工具调用和终态快照内容一致。

### F31：LAN HTTP 环境下复制按钮可能直接抛异常

**优先级 / 证据：P2 / S。**

**证据：**`MarkdownRenderer.tsx:5–7`、`DialogComponents.tsx:8–10`、
`ParamVisualizer.tsx:20–22` 直接访问 `navigator.clipboard.writeText(...).catch(...)`，
`AIChatScreen.tsx:66` 也直接使用该 API。产品设置页提供 LAN `http://` 入口。

**触发与影响：**普通非 loopback HTTP origin 不满足 Clipboard API 的安全上下文条件时，
clipboard 可能不可用；访问 undefined.writeText 是同步异常，后面的 catch 不能处理。
即使 API 存在，拒绝后被空 catch 吞掉，用户也没有反馈。

**建议：**集中封装可用性检测、用户操作要求与成功/失败提示；不支持时明确提示可手动选择
复制或要求安全访问方式，不能静默失败。自动采用旧 API 作为回退需单独验证并符合项目
禁止擅增回退的规则。

**验收：**localhost HTTP、LAN HTTP、HTTPS、拒绝剪贴板权限、后台页各有正确反馈。
平台约束见[MDN Clipboard.writeText](https://developer.mozilla.org/en-US/docs/Web/API/Clipboard/writeText)。

### F32：ArchiveUtil 有越界解压实现，但当前未发现生产调用方

**优先级 / 证据：P3 / S。**

**证据：**`ArchiveUtil.kt:135–167,205–230` 等 ZIP/TAR/7z/RAR 分支直接把 entry name
拼到目标目录，不做统一 canonical/链接边界校验。全仓 Kotlin/Java 调用检索没有找到该对象
外部生产消费者；其他活动导入路径已有各自防护。

**判断：**这是潜在危险实现，不应与 F01/F02 的活跃调用链等同排序。Android 14 对部分
ZipFile/ZipInputStream 路径已有系统防护，不能泛称所有 Android 都可绕过；旧平台和其他
格式仍不能靠此防护。相关版本规则见[Android 14 行为变化](https://developer.android.com/about/versions/14/behavior-changes-14#zip-path-traversal)。

**建议与验收：**确认无反射/脚本消费者后删除无用途实现，或在仍有实际用途时接入统一安全
归档原语。使用无真实敏感路径的夹具测试父级路径、绝对路径、链接、重复路径和资源预算。
不能为修此潜在文件引入第二套解压框架。

## 七、企业级优化路线

以下项目是 O 类建议。优先级应在 F01–F29 的安全与数据边界整改之后，按测量收益安排。
“企业级”需要可靠性、可恢复、可运维、可验证与清晰支持边界，不等于堆更多框架或改成微服务。

### O01：以实际 APK 组成建立体积预算

本轮收尾构建的 Debug APK 为 **569,038,971 bytes，约 542.68 MiB**；ZIP 条目 14,299 个，
展开字节合计 1,153,655,097。它是 Debug 产物，不能直接当作 Release/商店下载大小。
开始时旧磁盘包为 560,684,675 bytes（534.71 MiB）；其来源未在本轮重新证明，不能把两包
差值当成优化结果或同输入构建不确定性的证明。下表大项已按最终 APK 重新核对。

| 大项 | 压缩后约 MiB | ZIP 原始字节 | 处理方向 |
| --- | --- | --- | --- |
| `liblo-native-code.so` | 72.99 | 195,620,848 | 办公引擎是否能安全裁剪/按需供应，先测功能与启动成本 |
| Ubuntu rootfs 压缩包 | 51.31 | 53,788,140 | 评估可信按需供应与离线使用合同，保留完整性和版本固定 |
| `assets/packages/apktool.toolpkg` | 25.71 | 26,948,349 | 盘点嵌套工具重复内容与真实消费者 |
| `libkiyori_mihomo.so` | 17.71 | 46,297,256 | 分析符号、模块与可维护构建裁剪，不牺牲协议能力 |
| `libonnxruntime.so` | 14.14 | 36,307,776 | 核对真正使用的算子/provider 和多推理引擎重复成本 |
| `classes34.dex` | 11.64 | 46,063,112 | 先做类归属分析，再评估收缩与反射/JNI keep 合同 |

`apps/android/build.gradle.kts:543–545,569–571` 的 Release/nightly 未开启代码或资源收缩。
这是可研究方向，不应直接一键开启：反射、Compose DSL、JNI、ToolPkg、阅读和办公等都需要
实际回归。优先消除重复输入，再评估按需下载；不能只报“可减半”而没有对照构建。

**验收产物：**每模块压缩/展开占用、安装后私有复制量、首入耗时、离线能力、下载校验与
低存储恢复矩阵；保留前后同模式同签名同设备对照。

### O02：补齐 Room schema 历史与完整迁移回归

主 `AppDatabase.kt:50–51` 当前 version 26、`exportSchema=false`。仓库已有 20→21、
21→22、22→23、23→24 的 Android 测试和 24→25、25→26 的局部 JVM 测试，不能说没有迁移
测试；但这些不等同从支持的最低真实数据库走完整迁移并验证数据。

建议保存受控 schema 历史，建立从多个真实旧版夹具到最新的全链迁移、外键/索引/数据与
审计关联检查。不能凭新 schema 反推伪造旧版历史。
[Room 官方迁移资料](https://developer.android.com/training/data-storage/room/migrating-db-versions)
说明了 schema 导出与迁移测试的关系；应按项目实际 Room 版本采用对应 API，不照搬页面
未来版本示例做无关升级。

### O03：把“编译现场测试”与“执行现场测试”分开记账

`.github/workflows/pr-check.yml:501–537` 在需要 instrumentation 时追加的是
compileDebugAndroidTestKotlin/Java，而不是 connectedAndroidTest。现有完整 CI 会执行
JVM、Lint、构建和多项 APK 审计，是有效基础；并非完全没有质量保障。

建议将关键恢复、授权、双会话、进程重建及系统 API 用少量高价值 instrumentation 覆盖，
只在确实需要时使用受控模拟器/设备。普通文档改动无需默认启动模拟器。远端 Actions 是否
启用、最近是否绿灯、本地 runner 依赖是否齐备，本轮未知，不能复用历史状态。

### O04：为混合供应链建立可查询的最终制品清单

项目已有 Cargo.lock、npm lock、固定 native commit、归档 SHA、原生闭包审计及固定 Actions
SHA。没有在本轮检查范围中发现 Gradle verification-metadata 或 dependency lock 文件，
也未定位最终 APK 的统一 SBOM 入口；这是范围内观察，不是对所有工具的不存在证明。

另一个明确输入是 `LocalWebServer.kt:605`：每次 HTML 预览会注入未固定版本的
`https://cdn.jsdelivr.net/npm/eruda`。建议评估固定且校验的本地调试资源，或显式开发模式；
不能把运行时拉取的脚本遗漏在供应链清单中，也不能假定生产预览需要自动启用调试器。

建议以实际 APK 为终点关联 Maven/AAR、Rust、JS、嵌套 APK/ToolPkg、rootfs、模型和 native
源闭包的来源/版本/哈希/许可。依赖验证先观察收集再人工审阅，不用自动信任未知摘要。
许可证与分发义务需专业复核，本报告不作兼容性法律结论，也不盲目升级全部依赖。

### O05：把粗粒度工具允许扩展为有上下文的能力授权

`ToolPermissionSystem.kt:197–214` 以工具名的 ALLOW/ASK/FORBID 决策，默认 ASK。
已有请求 mutex、超时和旧回调身份保护，这些应保留。工具名并不能表达文件根、账号、
外发目的地、金额、删除数量、外部调用来源和单次执行代际。

建议先给高影响工具加结构化风险与目标摘要，再由现有权限 owner 发放可撤销、绑定参数与
执行身份的授权结果。外部广播、工作流、WebChat 与人工操作共享 owner，但保留来源差异。
避免第二套权限数据库，也不让提示词成为授权凭证。

### O06：建立能定位退化的指标与明确服务目标

优先测：冷启动 TTID/TTFD、主线程长任务、聊天首字时间与终态延迟、工具等待/执行时间、
WebChat 每千字网络字节、下载峰值内存、恢复成功率、崩溃/ANR、后台持有时间及耗电。
数字目标先基于代表设备基线确定，不能直接编一个“企业级阈值”。

指标只记录聚合值、稳定错误码与非敏感身份；不能为了可观测性自动上传私人对话、URL
查询或工具正文。已有性能监控应服务真实采样，不能用应用构建时间推断设备体验。

### O07：围绕 owner 拆分热点，而非按行数批量重构

本轮枚举到的高耦合候选包括 QuestionBankDatabase 4,678 行、PackageManager 4,278 行、
ChatHistoryManager 4,237 行、BrowserDownloadSupport 3,938 行，以及多份大 WebView 文件。
SystemToolPromptsInternal 的 6,213 行主要是提示词/目录内容，不宜因文件大就拆出复杂架构。

建议先为备份、外部受理、冻结输入和流发布建立可测试边界，再将纯算法/协议/存储提交分离。
每次只改一个稳定责任，保持既有 namespace、AIDL/JNI、文件格式及唯一 owner；避免为消除
“大类”新增多份状态、事件总线和接口空壳。

### O08：区分宿主 PATH 工具与合同工具链

本轮 `.venv` Python 为 3.15.2，符合当前合同；默认 PATH Node 实测 v24.22.3，而
`toolchains.json`/CI 声明 Node 26.13.1。WebChat typecheck 通过只能证明本轮本机检查通过，
不能当成严格固定宿主工具链复现。Rust 测试显式使用 `+1.100.0`。

建议由统一构建入口输出实际解析到的工具路径和版本，明确哪些宿主工具允许兼容版本，
哪些必须固定；默认开发命令与 CI 使用同一策略。本轮不安装、更换或全局修改 Node。

### O09：消除兼容版本文档漂移

`formal_development_readiness/01_brand_and_compatibility.md` 写市场兼容版本
`1.12.1+6`，而 `apps/android/build.gradle.kts:503` 是 `1.12.2+2`。这影响维护者判断市场
约束，但不是产品版本需要增加；自有 versionName/versionCode 仍按仓库规则固定。

建议文档只保留“从 BuildConfig/合同读取”的稳定入口，确需列版本时标注观察日期或自动校验。
本轮报告只指出漂移，没有借机改写产品合同或根 README。

### O10：为真实 UI 建立少量高价值验收场景

本轮没有逐页截图或 TalkBack 验收，不能凭源码断言全部 MD3、无障碍和大屏体验已达标。
建议先覆盖：大字体/显示缩放、TalkBack 顺序与按钮名称、48dp 目标区、横屏与平板、输入法、
Back 优先级、后台页面抢 Back、进程恢复及非活动页面状态。

对外部安全授权、备份覆盖和恢复失败等关键动作，同时检查可理解性、错误可恢复与用户
下一步。不要让实现类名、哈希或内部状态机词汇挤入普通产品流程。

### O11：定义设备绑定密钥与可迁移审计的恢复合同

账号安全实现已使用 Keystore、AAD、AtomicFile 与 noBackupFilesDir。对话审计 payload
采用 AES-GCM，seal 使用签名，也有缺失密钥异常。这些是正确基础。

建议以“同设备覆盖恢复、卸载重装、换设备、账号重绑”分别验证聊天正文、加密审计、签名
连续性、网站凭据和外部账号的恢复结果。原始文件备份不能自动迁移 Android Keystore。
如果某类审计不可恢复，必须让用户事先知道可用的专用导出方式，不能静默重造证据链。

### O12：先测大规模知识/题库检索，再决定新索引架构

题库向量已改为固定缓冲流式矩阵扫描，避免整表进 JVM 堆；读写锁、取消、窗口化构建和
API 自适应拆批也已存在。不应重复提出“把 readBytes 改流式”作为该模块的新工作。

后续测 1万/10万/更大规模的查询 P50/P95、磁盘吞吐、耗电与构建花费。只有线性扫描
确实超目标时，再比较量化、候选粗排、ANN 或索引分片的准确率/复杂度/取消与恢复成本。
无论采用哪种方式，先修 F21 的空间身份，避免更快返回错误结果。

## 八、已存在的有效防护与排除的误报

| 领域 | 本轮核实的保护 | 对审计结论的约束 |
| --- | --- | --- |
| 浏览器 SSL | BrowserWebViewSupport、GitHub 登录、工作区 WebView 和访问工具对 SSL 错误取消加载 | 未报告“全局忽略证书” |
| 无痕浏览 | WebSessionProfile 使用独立 AndroidX Profile、代际及不可用时明确拒绝 | 未报告“无痕只是隐藏历史” |
| Rust SSE | 严格 UTF-8、1 MiB buffer 上限、ID 上限、EOF 不派发未闭合事件 | WebChat F27 不可泛化到 Rust provider |
| JNI 搜索 | 长度上限、严格 UTF-16、局部引用回收、取消句柄、panic 隔离 | 未凭 unsafe/expect 关键字判定崩溃漏洞 |
| 下载 | Range/Content-Range、长度、If-Range、重试回滚和文本上限 | 未重复报告已有断点校验缺失 |
| 扩展导入 | MCP 路径/重复检查、staging、原安装恢复；Skill 有取消和 canonical 检查 | F15 专指资源预算，F32 专指潜在旧 util |
| 对话审计 | 生命周期锁、加密 payload、事务关联、摘要与封印 | 没有将审计存储描述成普通明文日志 |
| 性能记录 | 记录写入 64 MiB 上限；监控到 3,600 样本自动封口，读取也有上限 | 排除了“无限录制到无法读取”的初步疑点 |
| 工具权限 | 默认 ASK、串行请求、超时、旧回调身份核对与同步清理 | O05 是能力粒度提升，不是默认全允许 |
| CI 门禁 | 部分步骤 continue-on-error 后有统一 outcome 汇总并失败 | 未将 continue-on-error 单独误报为门禁失效 |
| 工程输入 | 固定 native commit/哈希、工具链合同、APK 审计和 formal readiness | 供应链改进应补齐，不推倒重来 |

## 九、建议实施顺序与拆分合同

### 9.1 根因分组

| 批次 | 目标 | 包含条目 | 完成定义 |
| --- | --- | --- | --- |
| A | 关闭未授权环境权限与路径外发 | F01–F06 | 未授权访问在读文件/Cookie/调用模型前拒绝；合法集成有兼容方案 |
| B | 统一 HTTP 会话、资源与传输边界 | F07–F16 | 安全访问、可撤销媒体、限额、日志及归档边界有行为测试 |
| C | 数据可恢复与索引身份 | F17–F23 | 失败注入保留完整代际；恢复/迁移不静默丢数据；向量空间匹配 |
| D | 冻结执行输入与回合身份 | F24–F29 | 多客户端/切会话/断开/重复受理下不串线、不重复副作用 |
| E | 性能与交互收口 | F30–F32、O01、O06、O10、O12 | 同设备对照指标与现场交互记录支撑收益 |
| F | 持续质量与运维 | O02–O05、O07–O09、O11 | 稳定契约、可复现检查与支持矩阵落入既有权威载体 |

批次可按依赖交叉推进，但不要把全部问题放入一个巨型变更。F01/F02/F03 属同一
LocalWebServer owner，宜一起解决入口、身份与正文合同；F24/F25/F28 宜共用 Chat owner
的冻结请求和回合租约设计，避免重复造状态机。

### 9.2 需要维护者作出的真实产品选择

- 工作区是否需要 LAN 分享；若需要，它与内部预览是何种显式授权关系。
- 不同签名的 Tasker/第三方调用如何配对、撤销和接收结果。
- 外部聊天是否承诺持久任务/状态查询及怎样保留旧协议兼容。
- 显式备份是否允许包含凭据，怎样保护、提示和跨设备恢复。
- 支持哪些历史 schema/备份；不支持时如何保证用户保留可恢复副本。
- 设备离线要求与 APK 按需供应的可接受取舍。

这些选择会改变产品行为与兼容性，应在具体实施前收敛；普通实现、读取和低风险验证不需要
反复询问。报告本身不授权部署、远端设置、设备安装或全局工具链更换。

### 9.3 每批交付应包含

1. 基线 SHA、现有用户差异、精确影响清单、真实 owner 与兼容不变量。
2. 能失败的回归场景及其原因，随后最小而完整的修复。
3. 正常、拒绝、取消、超时、并发、崩溃恢复的最终状态断言。
4. 与风险相称的本地测试、Debug APK、必要现场证据及待验证边界。
5. 同步对应领域合同/用户指南/专项 TODO；无必要不改根 README。
6. 如获明确提交推送授权，再审计精确清单；不混入 work/、密钥、缓存与生成产物。

## 十、验证矩阵与故障注入清单

| 测试簇 | 最小场景 | 必须断言的结果 |
| --- | --- | --- |
| 外部调用身份 | 未授权 App、授权 Tasker、撤销、重放、伪造 reply_package | 不越权、不外泄、有可信来源审计 |
| 工作区网络边界 | loopback、LAN、其他 App、伪造 Origin、DNS/重定向 | 无环境 Cookie 借用，无未授权工作区读取 |
| 代理正文 | JSON、原始文本、二进制、PUT/PATCH、路径形正文、截断 | 字节正确，不按正文读文件，错误前无外部副作用 |
| HTTP 资源预算 | 大长度声明、慢发送、并发、过量上传、大 HEAD/Range | 受控拒绝，堆/磁盘有界，句柄关闭 |
| Web 内容安全 | 合成 HTML/SVG、MIME 混淆、直接打开、令牌轮换 | 无同源控制权泄露，旧媒体能力可撤销 |
| Room 备份 | 并发写入、busy checkpoint、WAL 轮换、低磁盘 | 有效一致快照或明确失败，不替换最后有效副本 |
| 恢复提交 | 每个文件切换前后终止、坏库、旧 schema、缺失侧文件 | 完整旧代际或新代际，原数据可恢复 |
| 原始快照 | owner 活跃、跨设备、拒绝重启、配置写回 | 无混合数据，无静默重新覆盖 |
| 向量身份 | 同维异模型、同名异端点、切配置、查询期间换代 | 不兼容拒绝；同代际结果可解释 |
| 多客户端聊天 | A/B 与手机交错、新建失败、创建中切会话 | chat/text/attachment/model/response 全部身份一致 |
| SSE | 半帧、无终态 EOF、断连、重复终态、修订、旧 close | 不伪造完成、不重复生成、不误取消新回合 |
| 性能 | 长回复、多标签、大文件、大题库、后台恢复 | 同设备测量、P50/P95、资源上界和回归预算 |
| 系统现场 | Android API 26 与当前目标行为、OEM、后台限制 | 真实权限/通知/服务/进程与用户可见结果一致 |
| UI 可访问性 | TalkBack、大字体、平板、键盘、Back | 可操作、来源正确、焦点与返回无抢占 |

故障注入使用隔离临时目录、合成凭据和本地假服务；禁止以真实账号、真实付款、真实删除
或生产数据库验证负面路径。静态检查与模拟实验不能替代标记为设备/远端的验收。

## 十一、本轮执行证据

### 11.1 已完成的定向验证

| 检查 | 实际结果 | 能证明什么 |
| --- | --- | --- |
| Git 状态、分支、HEAD、最近历史 | 干净 main，基线与上述一致 | 审计起点，没有覆盖用户改动 |
| formal readiness | PASS | 身份、版本、gitlink、固定 native 等该门禁范围通过 |
| WebChat typecheck | `npm --prefix apps/web-chat run typecheck` 退出 0 | 当前本机类型检查通过；不覆盖运行时竞态 |
| 审计查询/删除 Python 测试 | 两个模块共 7 项通过 | 相关 SQL 查询与删除回归，不是全产品测试 |
| Rust SSE 定向测试 | 8 通过、0 失败、93 filtered out | 当前 Rust framing 的定向行为 |
| WebChat SSE 合成探针 | 完整流对照正常；无终态 EOF 与未闭合尾帧仍 resolve | F27 局部行为复现，无真实模型调用 |
| NanoHTTPD 2.3.1 合成探针 | 原始 POST 是文本，PUT 使用 content key | F02 的依赖正文约定，未读取真实私密文件 |
| 最终 APK ZIP 盘点 | 542.68 MiB，14,299 条目，主要项见 O01 | 最终磁盘产物组成，不代表现场性能 |
| 合并 Manifest | 两个外部执行 receiver 均 exported=true，未设 permission，application 也无统一 permission | F04/F06 在合并构建输入中仍成立；未发送真实广播 |

可复制的主要验证命令：

```powershell
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
npm --prefix apps/web-chat run typecheck
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_conversation_audit_queries ci.test.test_conversation_audit_deletion
cargo +1.100.0 test --offline --locked -p kiyori_core transport::sse
```

离线 Java 探针保留在本地忽略的 `work/audits/enterprise_20261211/NanoBodyProbe.java`，
仅构造内存 HTTP 会话；它不是产品修改，也不默认提交。Node 探针直接加载现有 chatApi.ts，
以 `node:module.stripTypeScriptTypes` 去除类型，替换 fetch 为合成 Response；没有联网。
首次尝试使用 TypeScript 包的旧 transpile API 失败，随后改用 Node 内建去类型能力后执行成功；
该首次探针失败不属于产品缺陷。

### 11.2 收尾验证

2026-12-11 完成以下收尾。报告中的产品缺陷并未因为检查通过而被关闭。

| 项目 | 本轮结果 |
| --- | --- |
| 文档目录、链接与结构 | `check_documentation.py --repository . --write-catalogs` 以及只读复核：637 文件、0 问题 |
| Debug 构建 | `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`，BUILD SUCCESSFUL，4m 39s |
| Gradle 任务 | 429 actionable tasks：49 executed、380 up-to-date；包装验证任务完成 |
| APK | `build/android/app/outputs/apk/debug/app-debug.apk`，569,038,971 bytes |
| APK SHA-256 | `30cb5088fd09368b99c62e00befecd5b760029b7987f5c6b3d7624f3a2726ead` |
| 产物身份 | aapt2 与 output-metadata 核对：`com.kiyori`、`0.1.0 / 1`、Debug、target 36、arm64-v8a |
| 最终文件范围 | 审计入口、报告与两份派生目录；产品实现无差异，未提交推送 |

构建输出包含 debugCompileClasspath/debugRuntimeClasspath 的配置期解析警告、Gradle 10
兼容性弃用提示，以及多处上游 CMake/C++ 弃用或编译警告。建议在后续构建优化中用
`--info`/`--warning-mode all` 定位 owner，再评估惰性依赖解析和兼容改造；本轮没有为消除
警告而升级依赖或抑制检查。局部依赖提示不能直接推断宿主网络、UI 或业务功能失效。
构建时不安装、不启动设备、不调用模型服务；本轮也未重新执行独立的全量 APK 审计器。

### 11.3 尚未执行的验证

- 未独立运行全量 Android JVM/Lint、全量 Rust、完整 JNI、宿主 Release 或新鲜克隆；不复用旧轮结果。Debug 所需 shell Release 子任务不代表正式发行验收。
- 未安装攻击测试 App、未发真实广播、未读取真实 Cookie 或外发私密文件。
- 未启动 MuMu、ADB、真机和外部服务；未抓取真实网络流量。
- 未测冷启动、PSS/RSS 峰值、功耗、温升、帧率、视频播放或图片生成质量。
- 未确认远端 CI、线上账号服务、模型端点和第三方站点当前行为。
- 未做完整法律、企业采购、隐私合规或行业认证审查。

### 11.4 源码导航索引

以下路径用于独立转发本报告后的定位；行号仍以各发现中的观察位置为准。

| 文中名称 | 仓库路径 |
| --- | --- |
| AIChatScreen.tsx | [apps/web-chat/src/ui/features/chat/screens/AIChatScreen.tsx](../../../apps/web-chat/src/ui/features/chat/screens/AIChatScreen.tsx) |
| AIForegroundService.kt | [apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/AIForegroundService.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/AIForegroundService.kt) |
| 主应用 AppDatabase.kt | [apps/android/src/compatibility/java/com/ai/assistance/operit/data/db/AppDatabase.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/data/db/AppDatabase.kt) |
| App Studio AppDatabase.kt | [libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/data/database/AppDatabase.kt](../../../libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/data/database/AppDatabase.kt) |
| AppLogger.kt | [apps/android/src/main/java/com/kiyori/platform/util/AppLogger.kt](../../../apps/android/src/main/java/com/kiyori/platform/util/AppLogger.kt) |
| ArchiveUtil.kt | `apps/android/src/main/java/com/kiyori/platform/util/ArchiveUtil.kt`（已按 F32 清理移除） |
| ChatBackupSettingsScreen.kt | [apps/android/src/main/java/com/kiyori/feature/settings/screens/ChatBackupSettingsScreen.kt](../../../apps/android/src/main/java/com/kiyori/feature/settings/screens/ChatBackupSettingsScreen.kt) |
| ChatHistoryManager.kt | [apps/android/src/main/java/com/kiyori/data/repository/ChatHistoryManager.kt](../../../apps/android/src/main/java/com/kiyori/data/repository/ChatHistoryManager.kt) |
| ChatViewModel.kt | [apps/android/src/main/java/com/kiyori/feature/chat/viewmodel/ChatViewModel.kt](../../../apps/android/src/main/java/com/kiyori/feature/chat/viewmodel/ChatViewModel.kt) |
| ChatViewModel.ts | [apps/web-chat/src/ui/features/chat/viewmodel/ChatViewModel.ts](../../../apps/web-chat/src/ui/features/chat/viewmodel/ChatViewModel.ts) |
| ConfigurationStateHolder.ts | [apps/web-chat/src/ui/features/chat/util/ConfigurationStateHolder.ts](../../../apps/web-chat/src/ui/features/chat/util/ConfigurationStateHolder.ts) |
| DialogComponents.tsx | [apps/web-chat/src/ui/features/chat/components/part/DialogComponents.tsx](../../../apps/web-chat/src/ui/features/chat/components/part/DialogComponents.tsx) |
| ExternalChatHttpServer.kt | [apps/android/src/main/java/com/kiyori/integration/http/ExternalChatHttpServer.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/ExternalChatHttpServer.kt) |
| ExternalChatReceiver.kt | [apps/android/src/compatibility/java/com/ai/assistance/operit/integrations/intent/ExternalChatReceiver.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/integrations/intent/ExternalChatReceiver.kt) |
| ExternalChatRequestBodyReader.kt | [apps/android/src/main/java/com/kiyori/integration/http/ExternalChatRequestBodyReader.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/ExternalChatRequestBodyReader.kt) |
| ExternalChatRequestExecutor.kt | [apps/android/src/main/java/com/kiyori/integration/externalchat/ExternalChatRequestExecutor.kt](../../../apps/android/src/main/java/com/kiyori/integration/externalchat/ExternalChatRequestExecutor.kt) |
| ExternalHttpApiPreferences.kt | [apps/android/src/main/java/com/kiyori/data/preferences/ExternalHttpApiPreferences.kt](../../../apps/android/src/main/java/com/kiyori/data/preferences/ExternalHttpApiPreferences.kt) |
| ExternalHttpChatSettingsScreen.kt | [apps/android/src/main/java/com/kiyori/feature/settings/screens/ExternalHttpChatSettingsScreen.kt](../../../apps/android/src/main/java/com/kiyori/feature/settings/screens/ExternalHttpChatSettingsScreen.kt) |
| KiyoriLogger.kt | [apps/android/src/main/java/com/kiyori/platform/logging/KiyoriLogger.kt](../../../apps/android/src/main/java/com/kiyori/platform/logging/KiyoriLogger.kt) |
| LocalWebServer.kt | [apps/android/src/compatibility/java/com/ai/assistance/operit/ui/features/chat/webview/LocalWebServer.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/ui/features/chat/webview/LocalWebServer.kt) |
| MCPStarter.kt | [apps/android/src/main/java/com/kiyori/data/mcp/plugins/MCPStarter.kt](../../../apps/android/src/main/java/com/kiyori/data/mcp/plugins/MCPStarter.kt) |
| MarkdownRenderer.tsx | [apps/web-chat/src/ui/features/chat/components/part/MarkdownRenderer.tsx](../../../apps/web-chat/src/ui/features/chat/components/part/MarkdownRenderer.tsx) |
| McpPluginFiles.kt | [apps/android/src/main/java/com/kiyori/data/mcp/McpPluginFiles.kt](../../../apps/android/src/main/java/com/kiyori/data/mcp/McpPluginFiles.kt) |
| MessageProcessingDelegate.kt | [apps/android/src/main/java/com/kiyori/platform/services/core/MessageProcessingDelegate.kt](../../../apps/android/src/main/java/com/kiyori/platform/services/core/MessageProcessingDelegate.kt) |
| ModelConfigManager.kt | [apps/android/src/main/java/com/kiyori/data/preferences/ModelConfigManager.kt](../../../apps/android/src/main/java/com/kiyori/data/preferences/ModelConfigManager.kt) |
| ParamVisualizer.tsx | [apps/web-chat/src/ui/features/chat/components/part/ParamVisualizer.tsx](../../../apps/web-chat/src/ui/features/chat/components/part/ParamVisualizer.tsx) |
| QuestionBankVectorIndex.kt | [apps/android/src/main/java/com/kiyori/feature/toolbox/screens/questionbank/QuestionBankVectorIndex.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/questionbank/QuestionBankVectorIndex.kt) |
| QuestionBankWorkspace.kt | [apps/android/src/main/java/com/kiyori/feature/toolbox/screens/questionbank/QuestionBankWorkspace.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/questionbank/QuestionBankWorkspace.kt) |
| RawSnapshotBackupManager.kt | [apps/android/src/compatibility/java/com/ai/assistance/operit/data/backup/RawSnapshotBackupManager.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/data/backup/RawSnapshotBackupManager.kt) |
| RoomDatabaseBackupManager.kt | [apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseBackupManager.kt](../../../apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseBackupManager.kt) |
| RoomDatabaseRestoreManager.kt | [apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseRestoreManager.kt](../../../apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseRestoreManager.kt) |
| SkillManager.kt | [apps/android/src/main/java/com/kiyori/runtime/tools/skill/SkillManager.kt](../../../apps/android/src/main/java/com/kiyori/runtime/tools/skill/SkillManager.kt) |
| StandardChatManagerTool.kt | [apps/android/src/main/java/com/kiyori/runtime/tools/builtin/standard/StandardChatManagerTool.kt](../../../apps/android/src/main/java/com/kiyori/runtime/tools/builtin/standard/StandardChatManagerTool.kt) |
| ToolPermissionSystem.kt | [apps/android/src/main/java/com/kiyori/feature/permissions/ToolPermissionSystem.kt](../../../apps/android/src/main/java/com/kiyori/feature/permissions/ToolPermissionSystem.kt) |
| WebChatHttpBridge.kt | [apps/android/src/main/java/com/kiyori/integration/http/WebChatHttpBridge.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/WebChatHttpBridge.kt) |
| WorkflowRepository.kt | [apps/android/src/main/java/com/kiyori/data/repository/WorkflowRepository.kt](../../../apps/android/src/main/java/com/kiyori/data/repository/WorkflowRepository.kt) |
| WorkspaceConfig.kt | [apps/android/src/compatibility/java/com/ai/assistance/operit/core/workspace/WorkspaceConfig.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/core/workspace/WorkspaceConfig.kt) |
| backup_rules.xml | [apps/android/src/main/res/xml/backup_rules.xml](../../../apps/android/src/main/res/xml/backup_rules.xml) |
| chatApi.ts | [apps/web-chat/src/ui/features/chat/util/chatApi.ts](../../../apps/web-chat/src/ui/features/chat/util/chatApi.ts) |
| check_formal_readiness.py | [ci/script/check_formal_readiness.py](../../../ci/script/check_formal_readiness.py) |
| data_extraction_rules.xml | [apps/android/src/main/res/xml/data_extraction_rules.xml](../../../apps/android/src/main/res/xml/data_extraction_rules.xml) |
| file_paths.xml | [apps/android/src/main/res/xml/file_paths.xml](../../../apps/android/src/main/res/xml/file_paths.xml) |

## 十二、可直接交给 Gemini 的实施要求

以下内容与本报告一起交接即可，不需要把私人日志、账号凭据或真实备份发给 Gemini。

```text
请以 Kiyori 当前仓库为真实依据，复核本报告后分批实施，不要机械照抄结论。

1. 先读取当前 AGENTS.md、CONTEXT.md、相关领域合同，确认 main/HEAD/已有差异。
   报告基线为 298b3a20c34b390bcba98b07616c50de0a6d1018；行号仅作导航。
2. 对每个 F 条目先给出：当前是否仍存在、真实 owner、调用链、已有防护、证据等级、
   最短复现与验收。若报告误判，说明阻断调用链的具体代码，不用主观“应该安全”。
3. 优先处理 F01/F02/F03，再处理广播身份与结果边界、备份恢复和冻结聊天请求。
   同根因合并设计，分批交付；不一次重构所有模块。
4. 项目固定单一 Browser/Player/Download/Chat/权限/存储 owner。禁止新增第二份事实，
   禁止擅加回退、静默替代、吞异常、重发模型请求、改用另一端点或自动降级。
5. 涉及 LAN 分享、第三方 Tasker 配对、历史备份兼容、凭据导出和可靠任务受理时，
   先明确产品选择和兼容设计；普通实现细节自行按证据处理。
6. 对每批至少覆盖正常、拒绝、错误、取消、并发、旧回调、进程终止及恢复。
   用合成凭据、假服务和临时目录，不拿生产数据试破坏性负面用例。
7. 回归必须能说明真实行为，不用源码字符串断言替代所有行为测试，不降低断言或门禁。
   构建成功只证明构建；设备、网络、生产和用户验收分别记账。
8. O 类优化先测量再决策；不要为了“企业级”盲加框架、微服务、接口层、缓存或依赖升级。
   APK 减小、性能提升都给同条件前后数据和兼容/回滚证据。
9. 自有版本继续 0.1.0 / 1；保留公开协议、namespace、AIDL/JNI、持久化和工具 ID。
   同步对应领域文档与专项状态，无必要不修改根 README。
10. 遵守当前用户授权；未获得明确指令不提交推送、部署、安装设备或更改远端/全局环境。
    最终逐条报告：已修复、误报、设计选择待定、verification_pending，附命令和产物。

成功标准是：关闭实际信任边界、保证数据可恢复、保证请求/回合不串线，并以行为证据验收。
不得把“完成报告”“代码写完”或“APK 可生成”写成企业级产品验收通过。
```
