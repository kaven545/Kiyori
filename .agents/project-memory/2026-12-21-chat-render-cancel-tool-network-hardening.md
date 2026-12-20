# 2026-12-21 对话渲染卡死、停止失效、OkHttp 代理崩溃与工具/记忆库深度加固

## 关键根因与永久约束

1. **OkHttp 异步拦截器异常必须继承 `IOException`（修复 `APP_FATAL` 崩溃 `8bee1eff-c555-4220-aeb1-ee7fc7df35ad`）**
   - **根因**：`KiyoriNetworkException` 此前继承 `IllegalStateException`（`RuntimeException`），而 `KiyoriNetworkProxyManager.installFailureMapping` 在 OkHttp `Interceptor` 中抛出该异常。OkHttp `RealCall.AsyncCall.run()` 仅捕获 `IOException` 并转发给 `Callback.onFailure`，非 `IOException` 会直接逃逸到 `OkHttp Dispatcher` 线程池触发 `APP_FATAL`。
   - **约束**：`KiyoriNetworkException` 永久继承 `java.io.IOException`；`installFailureMapping` 将建连后的 HTTP/2 `StreamResetException` / `ProtocolException` 归类为 `HTTP_FAILED` 而非 `PROXY_CONNECT_FAILED`，并附带精简根因详情。

2. **长流式消息（100+ 工具调用 / 180KB+）主线程防卡死与无白屏交接**
   - **根因**：`StreamMarkdownRenderer` 此前在主线程执行分块与 `List<MarkdownNodeStable>` 结构深度比较（每 200ms 一次），`RevisableTextStreamRemember` 在流结束 `finally` 提前置空 `displayStream` 并清空 `replayCache` 导致静态重解期间空白闪屏，`ThinkToolsXmlNodeGrouper` 的 `produceState(null, slice, ...)` 在每 200ms 重置或取消解析，`ChatArea` 的 `first_chunk` 监听器持续收集整轮全量 chunk 且 `MessageItem` 组合期同步跑大正则，`EnhancedAIService` 在每次 token/工具状态更新时以 `withContext(Dispatchers.Main)` 阻塞排队，`MessageProcessingDelegate` 取消落库在 `Dispatchers.Main` 写 Room 且无 join 超时，`ChatStatisticsSheet` 触发 162 次 `ToolPromptComposeHook` 审计事件。
   - **约束**：
     - `StreamMarkdownRendererState` 使用 `renderVersion` 作为 `O(1)` 记忆化键，流式解析全部下沉至 `Dispatchers.Default` 并在 `Dispatchers.Main.immediate` 以 `publishMutex` 原子提交；静态重载用 `detachForStaticReload` + `commitStaticNodes` 保留旧节点直到后台解析完成原子切换（保留 `prepareStatic` 兼容 `RenderBatchCoordinatorTest`）。
     - `MessageProcessingDelegate` 取消落库全部在 `Dispatchers.IO` 执行，对 `sendJob`/`stateCollectionJob`/`streamCollectionJob` 的 join 增加 `5_000L` 超时保护，并在无活跃 `turnId` 时提供 `recoverStaleProcessingState` 自愈；`ChatViewModel` 监听状态流时拦截非加载态的迟到活跃状态回写；`ChatStatisticsSheet` 估算上下文时传 `dispatchToolPromptComposeHooks = { it }`。

3. **工具调用隔离与执行耗时可观测性**
   - `ToolExecutionManager.executeToolSafely` 将 `validateParameters` 与 `invokeAndStream` 统一包入 `flow { ... }.catch { ... }`（始终重抛 `CancellationException`），防止第三方插件/脚本同步异常击穿整轮对话；`getToolExecutorOrActivate` 下沉 `Dispatchers.IO`。
   - `ConversationMarkupManager.formatToolResultForMessage` 仅在界面/历史消息 XML（`!useMainModelProjection`）中附带可选 `duration_ms` 属性，模型上下文投影永不注入该属性（零额外 token）。
   - `ToolExecutionInspectorDrawer` 在后台 `Dispatchers.Default` 完成 JSON 格式化、分行与分块，支持大文本关键词搜索过滤、入参逐项一键复制与耗时/体量徽标；`LazyColumn` 全部项显式声明稳定 `key` 与 `contentType`。

4. **记忆库检索底噪与游标/统计一致性**
   - `MemoryRepository` 增加 `MIN_SEMANTIC_COSINE_SIMILARITY = 0.28f` 底噪过滤，消除零词法命中时低相似度向量泛滥。
   - `MemoryQueryCursors` + `MemoryToolArguments` + `MemoryQueryToolExecutor` 支持仅传已签发 `mq1_` `snapshot_id` 续查并自动继承原 `Selection`（显式传不同条件仍返回 `SNAPSHOT_MISMATCH`）。
   - `aiLibraryStatistics` 统一用 `(root)` 报告根目录；`create_memory` 针对新日记 `phase="closed"` 与空内容给出精准错误说明。
   - `MemoryLibraryContent` 顶部新增紧凑认知快捷治理条（空间健康分/待治理直达 + 置顶/停用 AI/归档一键切换），卡片补齐激活度视觉指示。
