# 2026-12-20 多分支深度整合、审计修复与全量测试清零

## 核心结论与架构归口

本轮将 `origin` 除 `main`（`3dcb5ec04`）外的 7 条远端分支（实际构成 Track A / Track B / Track C 三条并行演进线）统一审计、重构融合并推送至 `main`，同时删除其余 7 条远端分支，恢复单主干开发基线：

1. **统一单一状态/规则所有者**：
   - 下载与音乐文件名边界统一归口至 `FileNameBounds` / `BrowserDownloadNameBounds`（保留 180 UTF-16 与 239 UTF-8 字节上限，为遗留 `.part.2147483647` 预留 16 字节），`BrowserDownloadFiles.java` 专注独占分片合并与原子不覆盖提交并补齐 `Files.createDirectories`。
   - 可视化回答统一采用 Track C 的 `VisualSliderScale`（`BigDecimal` 刻度）+ `VisualTimelineModel`（按条目位置独立调整）+ `VisualAnswerTextExtractor`（围栏与等宽行内代码占位保护），叠加 Track A 的 `ReviewPrototypeView` 无障碍分组标签（4 标签采用 2×2 平衡栅格、底栏折叠条件不随按钮文案跳动、48dp 触控区）与对照条目 Markdown 复制输出。
   - 文档工作台采用 Track B 的分片流式 KMP 查找（`DocumentFindPage` / `DocumentLiteralSearch`）、稀疏撤销（`DocumentEditBatch`）、v2 草稿回执核验（`DocumentDraftCodec`）与三阶段副本保存，结合 Track A 的 `DocumentAiPanel` 过期/无变更修订交互并加固 `WorkspaceDocument.editable` 重组期防异常。

2. **关键根因修复（供后续维护复用）**：
   - **对话草稿与群聊**：自动新建对话时在 `submitUserMessage` 同步调用 `setActiveDraftChat(createdChatId)`，避免异步 `currentChatId` 收集器滞后丢失未绑定草稿；`ChatComposerDrafts.consume` 使用 `drafts[chatId]?.text.orEmpty() != expectedText` 支持纯附件发送；群聊异常/取消先释放 `GroupOrchestrationJobs` 槽位再完成 `submissionDeferred`，文本群发同步重置附件面板；Waifu 合并发送按 `currentChatId == submittedChatId` 触发自动滚底。
   - **审计烟测与小组件**：`SmokeAssessment.matchesAuditSummary` 同时匹配 `：code_runner:webapp_smoke` 与带 `（输出附件未完整保留）` 后缀的摘要；`VisualWidgetRuntime` 对 `event.target?.closest?.(...)` 判空，防止焦点在 `document`/`Text` 节点触发误报错误态。
   - **下载 / HLS / 书签**：`BrowserDownloadManager.deleteTask` 将 `control?.job?.join()` 纳入 `try/finally` 保证释放 `pendingDeletionIds`；`BrowserHlsPlan` 放行 RFC 8216 仅含内联 `VALUE` 的 `#EXT-X-SESSION-DATA`；`PlayerHlsLocalReference` 使用 `resolved.normalize().getPath()` 保持 POSIX 路径语义跨平台一致；`WebSessionBookmarkSheet` 将 `rememberSaveable` 与 `rememberBrowserBookmarkFiles` 提升至 `collection == null` 早退之前以保活 SAF 结果回传；`WebSessionHistoryStore.removeSearchSnapshot` 包裹 `NonCancellable`。
   - **天气与内置包**：`StandardWeatherTools.weatherInteger` 对显式 JSON `null` 回落默认值；`WeatherCharts` 与 `WeatherCityManageScreen` 恢复次级轴标签对比度、禁用态灰显与错误卡片样式；收紧 `daily_life` 中英文描述与 `kiyori_editor` 宣传词以通过 `BuiltInPackageMetadataContractTest`。
   - **测试隔离**：`RustResponsesRoomToolIntegrationTest.withLedger` 需同步重置 `SubagentRuntimeCoordinator.INSTANCE` 防止复用已关闭内存数据库；Robolectric 中文界面断言测试需声明 `qualifiers = "zh-rCN"`。

## 何时应用

- 后续新增内置包或原生工具时，同步核查 `BuiltInPackageMetadataContractTest`（中文 <= 160 字、英文 <= 280 字、无宣传词、必填 `env` 须默认关闭）及 `ToolRegistrationInventoryTest`。
- 任何需要替换 `AppDatabase.INSTANCE` 的 Room 集成测试，均须同步隔离/恢复 `SubagentRuntimeCoordinator.INSTANCE`。
