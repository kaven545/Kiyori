# AI 控屏（小窗接管 / 主屏接管）架构与偏好记录

## 核心产品与命名共识

- **不带版本号**：未发布开发期内，对外名称、UI 文案、日志标签与正式文档统一使用不带 `2.0`/`V2` 的名称：**AI 控屏**，分为两种独立操作模态：**小窗接管**（类系统自由小窗 + Kiyori 清透色系）与 **主屏接管**（暖琥珀真实屏幕直控体系）。
- **原生插件化（彻底退役旧脚本包）**：
  - 已彻底删除旧 `automatic_ui_base` / `automatic_ui_subagent` QuickJS 脚本包及工具箱“手机自动化”入口；
  - 升级为与 `NativePlanModePlugin`、`NativeSubagentPlugin` 同级的原生内置插件 `NativeScreenControlPlugin`（`PluginRegistry` + `InputMenuTogglePluginRegistry` + 字节级静态 `SystemPromptComposeHook` + `ToolPromptComposeHook`），原生暴露 4 个高内聚工具：`screen_control_run`、`screen_control_window`、`screen_control_observe`、`screen_control_act`；
  - `screen_control_act` 支持显式 `target="main_screen"|"small_window"`、`agent_id`、`snapshot_id`、`node_id` 路由，绝不隐式回退主屏；多窗无唯一焦点时 `resolveTargetWindowStrict` 返回 `AMBIGUOUS_TARGET_WINDOW` 候选列表拒绝猜测。

## P0 底层可靠性与防循环定版（2026-12-18 录屏审计修复）

- **Shower 服务端硬性红线**（修改 `tools/shower/` 后必须跑 `.\tools\shower\build_server.bat` 同步 `libraries/shower/src/main/assets/shower-server.jar`）：
  - `InputController` 对虚拟屏强制校验 `setDisplayId` 目标绑定（缺失/抛错在 `injectInputEvent` 前即拒发，零误屏注入）；AI 会话关闭坐标随机扰动且严格边界钳制（边角零负坐标）；逐事件返回 `InjectionOutcome`（`DOWN` 拒即止，部分发送失败尽力发 `ACTION_CANCEL` 报 `OUTCOME_UNKNOWN`）；合成点击/长按/滑动通过无阻塞 `RevokeToken` + 细粒度 `pointerStateLock` 实现即时中断且至多一次 `ACTION_CANCEL`。
  - `SessionManager` 先验存活/身份/服务端代次再按 `requestId + payloadDigest` 去重，发前重验真实递增的 `geometryRevision` 及实时窗口/页面身份；`DisplaySemanticEngine` 实时指纹纳入文本/描述/选中态，返回实际执行控件边界。
- **客户端防循环与跨页事实**：
  - `PhoneAgentProgressTracker` 将页面身份与可变进度解耦，自动关联同行单选/开关与兄弟标签，维护带 `snapshotId` 的跨页已核验任务事实账本（供给规划器与最终核验器），人工接管或冷启自动失效；`PhoneAgentLoopGuard` 捕获所有返回方式 A↔B↔A 往返并发前拦截重进已完成子页，同时保护连打数字与逐层返回等真实推进动作。
  - `HostedShowerSession` 严禁在 `perform` 发回执前人工 `delay(320ms)`，将稳定等待移至 `observe`；严格核验 `requestId / sessionHandle / protocolVersion / status`；`PhoneActionPolicy` 提供双向可逆的 `W-1 / H-1` 预览↔显示映射，并对坐标 `Tap/LongPress` 做节点命中反查，与 `ClickNode` 一致拦截只读开关与敏感操作。

## 视觉、手势与架构门禁守则

- **小窗静态固定边缘柔光**：严禁 `rotate(...)` 包裹 `drawRoundRect` 或使用无限角度动画/`35°` 常量；必须沿含顶栏的完整 22dp 外壳使用 `Modifier.drawWithCache` 绘制静态多段边缘柔光（主边线 1.35dp + 轻柔内缘 4.8dp），零内容区斜线、零双层边线；AI 控屏状态/接管胶囊内嵌于 28dp 顶栏右侧，绝不遮挡目标应用右上角菜单或单选圈。
- **硬件真圆角与流畅交互**：根 `ComposeView` 与 `ShowerTextureView`/`ShowerNativeMirrorView` 均配置 `ViewOutlineProvider` + `clipToOutline = true` + 零阴影；顶栏拖拽与双底角缩放采用原生 `MotionEvent.rawX/rawY` + `Choreographer` VSYNC；人工接管触摸走单消费者有序 `Channel`（只合并背靠背同指数 `MOVE`）；动作反馈按 `sourcePageKey / controlEpoch / previewEpoch / 750ms` 严格过滤，节点动作高亮边界、坐标动作绘实发落点。
- **架构门禁**：遵守 `ARCH002`、`ARCH018`（不改 `KiyoriApplication.kt`）、`ARCH040`（独立 `kiyoriOverlayColorScheme`）、`ARCH041`（新 UI 不用 `KiyoriSemanticTone`）、`ARCH043`（新文件不引 `KiyoriLogger`）、`ARCH044`（不改 `ActivityLifecycleIntegration.kt`）。
