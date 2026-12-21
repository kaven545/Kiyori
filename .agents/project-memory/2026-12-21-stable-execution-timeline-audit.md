# 2026-12-21 稳定执行轨迹合并审计、渲染性能与详情交互加固

## 关键发现与永久约束

1. **流转静态零闪屏交接（`TraceReaderSession` 缓存）**
   - `StreamMarkdownChunks`（`renderer-<id>`）与 `StreamMarkdownRenderer`（`static-renderer-<hash>`）在流结束时切换分支与 `groupKey`，若 `TraceIndex` 和 `ExecutionTimeline` 仅挂在 `RenderGroup` 内部，会导致交接瞬间重置为 `null` 并闪现“加载中”。
   - 约束：`TraceReaderSession` 挂在消息顶层（按 `chatId + messageId + occurrence + revision` 隔离，不因 `showThinking` / `mode` 变更重建），在单消息生命周期内缓存各组 `TraceIndex` 与最近发布的 `ExecutionTimeline`，彻底消除交接冷加载闪屏。

2. **详情查看与手动开合偏好解耦**
   - 点击“执行详情”只把组键加入 `session.interacted`（固定临时单工具组以防抽屉在交接时卸载），不得调用 `setExpanded` 写入 `TraceGroupExpansionStore`，避免用户仅查看详情就阻断回合结束时的默认收起。

3. **步骤卡与检查器状态口径统一**
   - `PairedToolStepCard` 打开 `ToolExecutionInspectorDrawer` 必须传 `status = step.indicator()` 与后台已解析的 `assessment = step.assessment`，防止 `webapp_smoke` 等检查失败因传输层 `status="ok"` 在检查器中误显绿色“成功”或在主线程重复解析 JSON。
   - `ExecutionTimeline.pendingCount` 基于 `step.indicator() == ToolStepStatus.UNKNOWN` 一次统计，避免 `hasConflict` 且 `status == UNKNOWN` 的步骤被 `unknownCount + reviewCount` 双重计数。

4. **消息流式动画绘制期下沉与自动跟随防抢甩**
   - `AiMessageComposable` 的流式徽标脉冲必须隔离在独立 `StreamingAiBadgeIcon` 内并在 `Modifier.graphicsLayer` 读取动画值，杜绝流式期间 60–120 fps 触发整条消息重组；`BubbleAiMessageComposable` 的 `alpha` 同样必须使用 `graphicsLayer`。
   - `ChatArea` 自动跟随通过 `isAutoFollowScrollActive` 区分自身 `animateScrollTo` 与用户惯性滑动，在 `scrollState.isScrollInProgress && !isAutoFollowScrollActive` 时主动放弃自动跟随，不打断用户上滑甩动。

5. **等高容器与抽屉交互规范**
   - `ExecutionTracePanel` 保持 `52 + 28*3 + 48 = 184 dp * scale` 的 0 px 布局等高，分隔线与分段纵轴统一在 `drawBehind` 绘制，预览区与底栏合并为单一点击目标。
   - `TraceTimelineDrawer` 维持无 `count` 自动抢滚原则，仅在冷加载打开抽屉时单次定位末项，保留真实步序 `#ordinal`、失败空态一键返回全部与 `KiyoriLazyListScrollHandle` 快速滚动条。
