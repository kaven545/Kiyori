---
status: verification_pending
last_updated: 2026-12-16
---

# DeepSeek 官方搜索架构

## 1. 职责与范围

DeepSeek 搜索是 Kiyori ToolPkg 中的独立联网检索工具，供任意主聊天模型通过工具调用获取当前网页结果与来源。它调用 DeepSeek 官方 Search & Fetch 指南中的 **Search API**：`POST https://api.deepseek.com/v1/tools/search`，使用 DeepSeek API Key 的 Bearer 认证。它不生成回答、不返回引用或模型用量，也不是对话式服务端 `deepseek_web_search` 工具。

本工具与 DeepSeek 账号登录、DeepSeek Harness 账号服务或 `deepseek-account` 模型路由无依赖关系，不读取当前聊天模型的 Key、端点或账号状态。DeepSeek 账号登录的独立结论见 [DeepSeek 账号登录可行性结论](../../TODO/deepseek_account_login/index.md)。Fetch API、图片搜索、对话式 `deepseek_web_search`、兼容中转站自动探测和后台自动联网不在本轮范围。

专项进度与验证证据由 [DeepSeek 官方搜索插件](../../TODO/deepseek_web_search/index.md) 持有。

## 2. 所有权

| 所有权 | 唯一所有者与事实 |
| --- | --- |
| 工具包与界面 | `extensions/deepseek_web_search`；显示名“DeepSeek 搜索”，ToolPkg ID `com.kiyori.deepseek_web_search` |
| 子包与工具 | 子包 `deepseek_web_search`，函数 `deepseek_search`，完整工具名 `deepseek_web_search:deepseek_search` |
| 配置 | `ToolPkgHostEnvironmentRepository` 中 `com.kiyori.deepseek_web_search` 的包级、`host_service` 环境变量；不进入当前聊天配置 |
| 凭据 | API Key 只由宿主读取；ToolPkg JavaScript 的 `getEnv()` 和工具入参都不能接触 Key |
| 请求生命周期 | 宿主 `DeepSeekWebSearch` bridge/服务持有请求、取消、HTTP 与结构化结果；ToolPkg 只传查询参数并展示宿主结果 |
| 聊天展示 | 专用 `DeepSeekWebSearch` 证据解析器、主模型 projection、ToolResult XML-safe codec 与结果卡；通用工具渲染和 OpenAI 搜索保持独立 |

ToolPkg 不保存第二份绑定或请求状态，也不直接发 HTTP。宿主不把 Key 写回 ToolPkg、聊天消息、日志或错误文本。

## 3. 配置合同

内置插件保持 `enabled_by_default = false`。配置只来自包级 `host_service` 环境变量；不提供用户可改的 endpoint、model、认证头或协议选择。

| 变量 | 类型 | 默认值与限制 | 说明 |
| --- | --- | --- | --- |
| `DEEPSEEK_WEB_SEARCH_API_KEY` | sensitive password | 无默认值，必填且不能含换行 | 仅宿主读取；缺失时搜索失败，不自动借用模型 Key |
| `DEEPSEEK_WEB_SEARCH_DEFAULT_COUNT` | number | `10`，1–50 | 工具未传 `count` 时的结果数 |
| `DEEPSEEK_WEB_SEARCH_NEED_CONTENT` | boolean | `false` | 工具未传 `need_content` 时是否请求页面正文 |
| `DEEPSEEK_WEB_SEARCH_TIMEOUT_SECONDS` | number | `60`，1–300 | 单次 HTTP 尝试的超时秒数 |

搜索工具参数只包括 `query`（必填，trim 后 1–128 个 Unicode code point，不能全为空白）、可选 `count`（1–50）、可选 `need_content` 和可选 `ori_question`（1–128 个 Unicode code point）。宿主拒绝未知请求字段与松散类型，不暴露 `localization`（用户 IP）字段，查询操作符（`site:`、`lang:`、`after:` 等）原样传给官方搜索。

Key 缺失、格式非法或配置越界都在发起 HTTP 前失败并返回结构化错误，不发送探测请求。设置界面只读取本地状态；不会因为打开工作台、切换页面或后台任务自动发起付费搜索。

## 4. 请求、重试与错误

宿主持有唯一 HTTP gateway。固定请求体只包含 `query`、`count`、`need_content`，以及可选 `ori_question`；发送 `Authorization: Bearer <Key>`、`Content-Type: application/json` 与 `Accept: application/json`。传输基线复用 `SharedHttpClient`，单次调用关闭重定向与 OkHttp 自动重试，设置连接/读取/写入/call 超时和响应正文上限（4 MiB）；错误正文有界读取。

官方指南建议对 HTTP 408、429 与 5xx 等待后重试，因此宿主对且仅对这三类状态执行有界退避重试：最多额外 2 次（总 3 次），尊重 `Retry-After`（秒或 HTTP-date，封顶 10 秒；未提供时默认 500ms、1000ms 退避），退避与 `Call` 都可被取消。其他 4xx、重定向、网络/超时/解析失败不自动重试，也不切换端点或 Key。结果与错误中的 `attempts` 记录实际尝试次数；取消或较晚到达的响应不能覆盖已领取的终态。重复搜索是只读操作，重试只发生在官方文档列为可等待重试的状态。

错误码与 HTTP 状态保持可诊断：`API_KEY_MISSING`、`API_KEY_INVALID`（401）、`INSUFFICIENT_BALANCE`（402）、`RATE_LIMITED`（429 重试耗尽）、`REQUEST_TIMEOUT`、`HTTP_FAILURE`（含重试后仍为 5xx 的状态）、`RESPONSE_TOO_LARGE`、`RESPONSE_SCHEMA_INVALID`、`NETWORK_FAILURE`、`REQUEST_CANCELLED`、`INVALID_ARGUMENT`、`PACKAGE_ENV_MISSING`、`CONFIG_SOURCE_INVALID`、`CALLER_NOT_AUTHORIZED` 与 `INTERNAL_ERROR`。错误只带安全 message、状态/尝试/字段等诊断，不含 Key、Authorization 或网页正文。

Search API 是付费接口：按成功且返回非空 `results` 的请求计费，`count` 不影响单价。插件工作台在发送前明确提示可能产生费用；真实 API 调用只由用户主动发起，不在构建、单元测试或后台探测中执行。`results: []` 是成功空结果，不转成错误。

## 5. 结果合同与聊天投影

宿主解析并返回稳定结构：

- 信封：`success`、`schema_version = 1`、`provider = "deepseek"`、`backend = "tools_search"`、`request_id`、`query`、`count`、`need_content`、`results`、`result_count`、`warnings`、`execution_diagnostics`（含 `total_elapsed_ms`、`attempts`、`http_elapsed_ms`、`retry_wait_ms`、`submission_state`、`provider_request_id`）。
- 每条结果：`rank`、`title`、`url`、`snippet`、`summary`、`content`、`site_name`、`site_icon`、`date`、`authority`、`rerank_score`。缺失的可选字段统一为 null/空值；URL 只接受 `http`/`https`；未知响应字段忽略。字段类型或必填结构错误属于 `INVALID_RESPONSE`，不崩溃，也不把部分结果冒充完整成功。

原始网页标题、摘要与正文均是**不可信的网页文本**，只作为文本或纯文本节点渲染，不拼进 HTML/XML。JSON 工具结果嵌入聊天标记前由专用 codec 将 `& < >` 转成 JSON Unicode 转义；结果卡与解析器只接受精确工具名 `deepseek_web_search:deepseek_search`，其他工具不受影响。

专用解析器只让完整 `results` 进入 UI 结果卡；后续主模型使用的 projection 仅保留 `query`、`count`、`need_content`、`warnings` 与每条检索证据的 `rank/title/url/snippet/summary/site_name/date/authority/rerank_score` 等有界字段，排除整页 `content` 与 `site_icon`，避免把大段网页正文重新塞入主模型上下文。主模型负责阅读检索结果并回答；本工具不生成 `answer`、citations 或 usage。

结果卡展示结果数量、标题、站点/日期、可点击来源（仅 http/https）、摘要与可折叠的正文；空结果为明确空态；解析失败或工具失败保留通用可复制错误展示。单次 DeepSeek 搜索调用与 OpenAI 搜索一样进入 L0 工具组，由精确工具名判定。

## 6. 接线位置与不变式

- 扩展源与生成物：`extensions/deepseek_web_search` 的 `src` 经严格 TypeScript 编译到 `dist` 并提交；Gradle 从 `packages_whitelist.txt` 打包到 APK assets，不提交本地同步的 `.toolpkg`。
- 宿主模型/解析/网关：`apps/android/src/main/java/com/kiyori/runtime/api/chat/llmprovider/DeepSeekWebSearch*.kt`。
- JS 宿主桥：`ToolPkg.services.deepSeekWebSearch` 暴露 `search`、`cancel`、`getStatus`、`validateLocalConfiguration`、`openConfiguration`；`JsEngine` 只对绑定到本 ToolPkg 容器的执行会话开放，并在执行会话结束/取消/引擎销毁时取消在途请求与关闭 bridge scope。
- 结果转义与主模型 projection 在 `ConversationMarkupManager` 中按精确工具名接入；`CustomXmlRenderer` 分流到专用结果卡；`ThinkToolsXmlNodeGrouper` 只对精确工具名增加 L0 行为。
- 工具箱展示、环境变量标签和测试清单必须与包名、完整工具名同步；不修改 `OpenAIHostedWebSearch*` 的既有协议、存储 key 或行为。

## 7. 验证边界

本地 JVM/JS 测试、TypeScript 编译、契约与 Debug APK 构建只能证明代码和打包。真实 DeepSeek Search API 调用需要用户提供测试 Key 并确认费用，真机工作台、系统网络/代理与聊天流式结果卡仍需单独验收；未完成前保持 `verification_pending`，不把静态结论称为线上验收。
