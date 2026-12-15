---
status: verification_pending
baseline: 9217ecdb677e6e407a388a636b6cd440fa1816b1
last_updated: 2026-12-16
---

# DeepSeek 官方搜索插件

## 目标与边界

新增独立 ToolPkg“DeepSeek 搜索”，供 Agent/主聊天模型调用 DeepSeek 官方 Search API 获取实时网页检索结果。权威设计见 [DeepSeek 官方搜索架构](../../doc-src/architecture/deepseek_web_search.md)。本轮只做 Search API；Fetch、图片搜索、对话式 Web Tools 与账号登录不在范围。DeepSeek 账号接入结论见 [DeepSeek 账号登录可行性结论](../deepseek_account_login/index.md)。

## 固定合同

| 项 | 值 |
| --- | --- |
| 扩展目录 / ToolPkg ID | `extensions/deepseek_web_search` / `com.kiyori.deepseek_web_search` |
| 子包 / 工具 | `deepseek_web_search` / `deepseek_search` |
| 完整工具名 | `deepseek_web_search:deepseek_search` |
| 请求端点 | `POST https://api.deepseek.com/v1/tools/search`（宿主常量，用户不可改） |
| 环境变量（package + host_service） | `DEEPSEEK_WEB_SEARCH_API_KEY`（sensitive）、`DEEPSEEK_WEB_SEARCH_DEFAULT_COUNT`、`DEEPSEEK_WEB_SEARCH_NEED_CONTENT`、`DEEPSEEK_WEB_SEARCH_TIMEOUT_SECONDS` |
| 结果 schema | `schema_version = 1`、`provider = "deepseek"`、`backend = "tools_search"`，结构化 `results[]`，没有 answer/citations/usage |
| 重试 | 仅 HTTP 408/429/5xx，最多额外 2 次（总 3 次），尊重 Retry-After 且可取消；其他失败不自动重试 |
| 计费 | 官方按成功且非空的搜索请求计费；不在后台/构建/测试自动调用真实付费端点 |

## 实现范围

- 扩展：`manifest.json`、严格 TypeScript 源码、生成并提交的 `dist`、主动查询工作台与配置入口；在 `packages_whitelist.txt` 与 CI 中加入源/生成物校验。原生配置界面提供字段标签/分组。
- 宿主：`DeepSeekWebSearch*` 契约、配置编译、请求校验、固定端点 gateway（超时/响应上限/有界重试/取消/错误映射）、响应解析、证据解析、主模型 projection、XML-safe codec 与 ToolPkg 宿主 bridge。
- JS 接线：`ToolPkg.services.deepSeekWebSearch` 仅对绑定到本包的执行会话开放；请求注册/取消、活跃 call 校验与执行会话结束取消。`openConfiguration` 复用 `ToolPkgHostEnvironmentEditRequestStore` 与既有包管理路由，JS 不能传包名或变量名。
- 展示：工具箱目录“DeepSeek 搜索”；`CustomXmlRenderer` 对精确工具名渲染检索列表卡（标题/站点/日期/来源/摘要/可折叠正文，空态与失败回退），`ConversationMarkupManager` 只对精确工具名启用 XML 转义与主模型投影，`ThinkToolsXmlNodeGrouper` 只对精确工具名启用单调用 L0 分组。
- 兼容：不改 OpenAI 搜索的协议、存储 key、bridge 或结果卡行为；不改既有环境变量身份。

## 验证与证据

观察日期：2026-12-16。

- TypeScript：`node node_modules/typescript/bin/tsc -p extensions/deepseek_web_search/tsconfig.json --pretty false` 通过；`dist`（`main.js`、`shared.js`、`packages/deepseek_web_search.js`、`ui/index.ui.js`）与源码一致。无实际 Key、`dist` 不含 `getEnv`/`fetch`/XMLHttpRequest/Java 桥等绕过宿主的调用。
- 扩展/工作台：`node --test tools/compose_dsl/module_resolution.test.mjs tools/compose_dsl/toolbox_workbenches.test.mjs tools/compose_dsl/toolbox_plugin_forms.test.mjs` **24/24 通过**；`tools/compose_dsl/toolbox_workbenches.test.mjs` 的 shipped plugin 期望已含 `deepseek_web_search`，`host_runtime_support` 快速渲染工作台成功（5 个控件，含 query 输入与搜索按钮）。
- 定向 JVM：DeepSeek 核心/接线 9 个类 45 项与展示/目录/环境策略 4 个类 45 项，共 **90 项通过**；加上账号中心/设置相关测试总计 **233 项通过、0 失败/错误/跳过**。覆盖固定端点与字段白名单、401/402/429/5xx 分类、408/429/5xx 有界重试与 `Retry-After`、取消和迟到响应单终态、响应大小/解析错误、Unicode 码点边界、Key 不可由请求覆盖、owner/活跃 call/UI-only 权限、result schema 与空结果、主模型 projection 去除正文、XML-safe 编解码、结果展示策略、环境变量标签、工具箱目录与 L0 精确工具名分组。
- 打包：`./gradlew :app:assembleDebug --no-daemon --console=plain` **BUILD SUCCESSFUL**（7m 29s）。`build/android/app/outputs/apk/debug/app-debug.apk` 570,794,397 bytes，SHA-256 `6e8359e1f036b1ed9aba6f644dba1efa55ba8c3f78e8e55a52b3a9f88f5d7e44`；APK 内 `assets/packages/deepseek_web_search.toolpkg` 存在（8,777 bytes），SHA-256 `0bf3ed6be4b54dfc40a0e91571c739baa837e74ef7f9a80eef064cdfe1aa6770` 与 Gradle 生成包一致。

真实验收边界：真实 DeepSeek Search API 请求需要专用测试 Key 与实际预算确认，**本轮未执行**；没有把 Key 写入仓库、测试或日志。真机工作台/系统返回/IME、系统网络与代理、聊天流式结果卡/折叠展开、TalkBack 与真实计费观测需设备验收。以上保持 `verification_pending`，不以单元测试或构建替代；API Key 不应发到对话或提交到仓库，若后续需要真实现场验证，由用户在应用的原生服务配置中自行填写。
