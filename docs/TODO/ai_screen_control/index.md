# AI 控屏架构重构与验收专项

## 范围与目标

本专项记录 **AI 控屏**（双模态：**小窗接管** / **主屏接管**）的架构落地、资产校验与真机 `verification_pending` 矩阵。

- 永久退役工具箱“手机自动化”（`toolbox.auto_glm_tool` / `toolbox.auto_glm_one_click`）及旧 QuickJS 脚本包 `automatic_ui_base`，全面升级为原生内置插件 `NativeScreenControlPlugin`（暴露 `screen_control_run / window / observe / act`，字节级静态防误判系统提示词）。
- 构建单状态所有者 `PhoneAutomationCoordinator`、单调 `controlEpoch` 的 `ControlArbiter`、两阶段 `ScreenLeaseManager`、`VirtualDisplayRegistry`（智能复用含手动打开的同应用小窗、最多 3 屏并发上限、单焦点小窗、3 秒默认自动收起与 5 分钟闲置自动回收）及全量系统应用名解析。
- 升级 Shower 扩展会话服务端（`DisplayOutputPipeline` 常驻零拷贝截屏、`DisplaySemanticEngine` 逐屏语义树与零剪贴板输入、`SessionManager` 独立快速 `revoke` 与按需预览）。
- 按两种交互形态分别设计独立 UI：**小窗接管**（硬件 `ViewOutlineProvider` 四角 22dp 真圆角、零阴影、28dp 极薄一体化顶条 + 顶栏内嵌 AI 控屏微胶囊零遮挡内容、零笨重底栏、原生 `rawX/rawY` + `Choreographer` 120fps 流畅缩放/拖拽、AI 执行期外框 22dp 静态固定边缘柔光零旋转零斜线、页级/代次绑定可逆反馈层与单消费者有序触摸通道、无应用内嵌迷你启动器；顶栏第二行 4 枚图标统一无底精雕细线风格，抽屉基于 `KiyoriDrawerScaffold` 全展开零空白）与 **主屏接管**（暖琥珀体系、2dp 呼吸细框、可拖动紧凑单行急停悬浮胶囊）。
- 完成 2026-12-18 录屏与源码深度审计全量 P0/P1/P2 修复：`InputController` 强制目标屏绑定/结构化逐事件结果/可中断手势撤销/确定性坐标零负值、`SessionManager` 发前校验顺序与同窗页面重验、`DisplayOutputPipeline` 真实 `geometryRevision`、`DisplaySemanticEngine` 增强实时指纹与安全祖先边界、`PhoneAgentProgressTracker` 跨页已核验任务事实账本、`PhoneAgentLoopGuard` 进展感知 A↔B↔A 与发前拦截、`screen_control_act` 显式小窗路由及多窗消歧解析。

## 阶段进度（观察日期：2026-12-18）

| 阶段 | 内容 | 当前状态 |
| --- | --- | --- |
| 入口收口与原生插件升级 | 退役工具箱两项入口与旧 `automatic_ui_base` 脚本包、升级为 `NativeScreenControlPlugin`（4 个原生工具 + 防 `am start` 误判静态系统提示词 + 输入菜单开关）、`TARGET_CONFLICT` 校验 | 代码与单测已完成 |
| 协调器与虚拟屏生命周期治理 | `PhoneAutomationCoordinator`、`ControlArbiter`、`ScreenLeaseManager`、`VirtualDisplayRegistry`（智能复用/上限3屏/3秒自动收起/5分钟闲置回收/启动补关键帧）、`SafeAutomationEvent`、`PhoneActionPolicy`、全量桌面系统应用名解析 | 代码与单测已完成 |
| Shower 扩展引擎与服务端打包 | `DisplayOutputPipeline`、`DisplaySemanticEngine`（含复合卡片点击坐标引导）、`SessionManager`、`ShowerSessionV2Client`（修复虚拟返回键）、`ShowerNativeMirrorView`、`shower-server.jar` 重建 | 服务端编译与资产打包已完成 |
| 双模态 UI 与交互体验 | **小窗接管**（硬件四角真圆角 + 零阴影、28dp 极薄顶条、零底栏、原生 `rawX/rawY` VSYNC 120fps 流畅缩放/拖拽、内缘流光 + 悬浮接管圆球；顶栏第二行 4 图标风格统一 + 专属矢量图标、`KiyoriDrawerScaffold` 满高无空白分段式控屏抽屉）与 **主屏接管**（暖琥珀细框、紧凑单行急停胶囊）、双模式聊天卡片与只读结果卡片 | 代码与单测已完成 |
| 真机矩阵与现场验收 | 荣耀 BRT-AN00（MagicOS 11）首轮实测 3/5 通过并完成 5 项缺陷修复；二轮复测与 iQOO 机型待验收 | `verification_pending` |

## 真机验收矩阵（`verification_pending`）

以下真机场景未在当前最新构建上执行二轮实机复测，严格保持 `verification_pending`：

| 设备 | 系统 / 场景 | 验证项 | 状态 |
| --- | --- | --- | --- |
| 荣耀 BRT-AN00 / WIN RT2 | MagicOS 11 / Android 15+ | 静态固定边缘柔光零斜线与顶栏控屏微胶囊、计算器比例模式跨页核验与不重复重进（初始数值/初始比例各 5 轮核对 663）、零跨页旧波纹、1:1 可逆触摸与有序多指拖拽、接管即时中止滑动/长按、任务完成 3 秒自动收起与分段式控屏抽屉 | `verification_pending` |
| iQOO Z10 Turbo+ | OriginOS / Android 15+ | 虚拟屏高帧应用操作、旋转屏幕 `ACTION_CANCEL` 保护、收起胶囊 0% 编码功耗、后台熄屏 WakeLock 保活 | `verification_pending` |
| iQOO Pad 5 Pro | 大屏平板（`>= 840dp`） | 对话页双栏内嵌副屏与悬浮小窗严格互斥、一键弹出与还原、实验性 `ShowerNativeMirrorView` | `verification_pending` |
