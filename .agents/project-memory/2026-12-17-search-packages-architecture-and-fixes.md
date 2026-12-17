# 搜索脚本包统一架构、端点自动适配与实测排错记录（2026-12-17）

## 核心决策与架构约束

1. **搜索分组不设工具箱独立页面**：
   - 所有 `Search` 分组的脚本包与内置 ToolPkg（含 `openai_web_search` 与 `deepseek_web_search`）均仅面向 AI 工具调用、环境变量设置页与聊天内结果卡片，不再向工具箱（`ToolboxCatalog`）注册独立 UI 页面。
   - 修改 `extensions/openai_web_search/src/main.ts` 或 `extensions/deepseek_web_search/src/main.ts` 时不要重新注册 `ToolPkg.registerToolboxUiModule`。

2. **OpenAI / DeepSeek 端点自动后缀适配**：
   - `OpenAIHostedWebSearchPolicy.normalizeResponsesEndpoint` 与 `DeepSeekWebSearchPolicy.normalizeEndpoint` 均为唯一规范化所有者；`PackageEnvironmentVariablesPolicy.previewNormalizedSearchEndpoint` 直接复用两者在设置页做实时预览。
   - 用户填写第三方站点时，无论是否带尾部斜杠、`/v1`、`/v1/response`（单数）、`/v1/responses`、`/response`、`/responses` 或 DeepSeek 的 `/v1/tools/search`，均自动规范化为对应官方目标路径；仍强制严格 HTTPS 且拒绝带认证信息、查询串、fragment 的 URL。
   - OpenAI 搜索已放开中转站点的 `allowedDomains` / `blockedDomains` 下发（实测第三方 Responses 中转可正确返回 `arxiv.org` 过滤结果），并扩展支持 GPT-5.x / GPT-6.x（如 `gpt-6.3-astra`）与 `o3`/`o4-mini`。

3. **DeepSeek 官方搜索接口与第三方中转边界**：
   - 官方 `https://api.deepseek.com/v1/tools/search` 实测支持最长 10,000 Unicode 字符 `query` 与可选 `localization`（IPv4/IPv6），已将客户端硬上限从 128 提升至 10,000。
   - 部分第三方聚合中转目前仅提供 `/v1/responses` 或 `/v1/chat/completions`，尚未暴露 `/v1/tools/search`（会返回 `404` 或 SPA HTML）；`DeepSeekWebSearchGateway` 与 `DeepSeekWebSearchHttpFailurePolicy` 已针对 HTML 响应和 404 提供明确诊断提示。

## 关键实测排错经验

1. **SerpApi HTTP 200 误杀所有 Key 的隐蔽缺陷**：
   - 旧实现在 `keyError(statusCode, content)` 中对 HTTP 200 正文全量做正则 `/rate limit/i` 匹配；当搜索结果网页摘要本身包含 `"rate limit"`（例如 OpenAI API 文档）时，会把正常 200 响应误判为配额错误并轮换烧尽所有 Key。
   - **规范**：2xx 响应只能检查顶层 JSON `error` 字段，绝对不能在搜索正文内容里做错误关键字子串匹配。

2. **智谱默认搜索引擎与协议细节**：
   - `zhipu_search.ts` 默认引擎已从 `search_std` 切换为 `search_pro_quark`（实测综合准确率与时效性最佳）。
   - `serpapi_search.ts` JSON 默认开启 `compact: true`，剥离 base64 缩略图与内部 `serpapi_*` 埋点，大幅节省上下文 Token。
   - `brave_search.ts` (`answers`) 与 `tavily_search.ts` (`create_research`) 在 `stream=true` 时支持 SSE 事件流聚合为结构化答案/正文。

3. **聊天内搜索结果卡片统一展示**：
   - `GenericWebSearchToolResultDisplay.kt` 已接入 `CustomXmlRenderer.kt`，为 `brave_search`、`serpapi_search`、`tavily_search`、`zhipu_search` 提供统一的 Material 3 Expressive 证据卡片（直接答案、耗时/条数胶囊、可点击域名链接、折叠摘要与分页），与 OpenAI/DeepSeek 卡片保持视觉语言一致。
