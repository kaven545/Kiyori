# AI 控屏架构重构与验收专项

## 范围与目标

本专项记录 **AI 控屏**（双模态：**小窗接管** / **主屏接管**）的架构落地、资产校验与真机 `verification_pending` 矩阵。

- 永久退役工具箱“手机自动化”（`toolbox.auto_glm_tool` / `toolbox.auto_glm_one_click`），收敛至 AI 对话唯一入口。
- 构建单状态所有者 `PhoneAutomationCoordinator`、单调 `controlEpoch` 的 `ControlArbiter`、两阶段 `ScreenLeaseManager`、`VirtualDisplayRegistry`（`agentId` 复用、最多 3 屏并发上限、单焦点小窗与 5 分钟闲置自动回收）及全量系统应用名解析。
- 升级 Shower 扩展会话服务端（`DisplayOutputPipeline` 常驻零拷贝截屏、`DisplaySemanticEngine` 逐屏语义树与零剪贴板输入、`SessionManager` 独立快速 `revoke` 与按需预览）。
- 按两种交互形态分别设计独立 UI：**小窗接管**（类系统自由小窗 28dp 极薄一体化顶条、零笨重底栏、Kiyori 原生清透色系、AI 运行内缘柔和呼吸流光 + 悬浮接管圆球、完成后默认 3 秒自动收起、无应用内嵌迷你启动器，以及 AI 对话顶栏第二行分段式「AI 控屏」控制中心抽屉）与 **主屏接管**（暖琥珀体系、2dp 呼吸细框、可拖动紧凑单行急停悬浮胶囊）。

## 阶段进度（观察日期：2026-12-18）

| 阶段 | 内容 | 当前状态 |
| --- | --- | --- |
| 入口收口与参数校验 | 退役工具箱两项入口与路由、迁移清理偏好、功能模型页补齐 `UI_CONTROLLER` 识图提示、双端 `TARGET_CONFLICT` 校验 | 代码与单测已完成 |
| 协调器与虚拟屏生命周期治理 | `PhoneAutomationCoordinator`、`ControlArbiter`、`ScreenLeaseManager`、`VirtualDisplayRegistry`（复用/上限3屏/5分钟闲置回收）、`SafeAutomationEvent`、`PhoneActionPolicy`、全量桌面系统应用名解析 | 代码与单测已完成 |
| Shower 扩展引擎与服务端打包 | `DisplayOutputPipeline`、`DisplaySemanticEngine`（含复合卡片点击坐标引导）、`SessionManager`、`ShowerSessionV2Client`（修复虚拟返回键）、`ShowerNativeMirrorView`、`shower-server.jar` 重建 | 服务端编译与资产打包已完成 |
| 双模态 UI 与交互体验 | **小窗接管**（类系统 28dp 极薄一体化顶条、零底栏 92%+ 画面占比、Kiyori 清透配色、AI 执行内缘流光 + 悬浮接管圆球、3 秒默认自动收起与可取消倒计时、分段式「AI 控屏」控制中心抽屉含真实图标应用启动器/可点击权限诊断/偏好/可展开历史）与 **主屏接管**（暖琥珀细框、紧凑单行急停胶囊）、双模式聊天卡片与只读结果卡片 | 代码与单测已完成 |
| 真机矩阵与现场验收 | 荣耀 BRT-AN00（MagicOS 11）首轮实测 3/5 通过并完成 5 项缺陷修复；二轮复测与 iQOO 机型待验收 | `verification_pending` |

## 真机验收矩阵（`verification_pending`）

以下真机场景未在当前最新构建上执行二轮实机复测，严格保持 `verification_pending`：

| 设备 | 系统 / 场景 | 验证项 | 状态 |
| --- | --- | --- | --- |
| 荣耀 BRT-AN00 / WIN RT2 | MagicOS 11 / Android 15+ | 小窗类系统 28dp 极薄壳与内缘流光、1:1 触摸精度、任务完成 3 秒自动收起/「保持」取消、分段式「AI 控屏」抽屉（真实图标应用启动器/换应用/一键权限与服务重启/偏好/展开记录）、`agent_id` 复用续跑、中文系统应用名与主屏接管暖琥珀急停胶囊 | `verification_pending` |
| iQOO Z10 Turbo+ | OriginOS / Android 15+ | 虚拟屏高帧应用操作、旋转屏幕 `ACTION_CANCEL` 保护、收起胶囊 0% 编码功耗、后台熄屏 WakeLock 保活 | `verification_pending` |
| iQOO Pad 5 Pro | 大屏平板（`>= 840dp`） | 对话页双栏内嵌副屏与悬浮小窗严格互斥、一键弹出与还原、实验性 `ShowerNativeMirrorView` | `verification_pending` |
