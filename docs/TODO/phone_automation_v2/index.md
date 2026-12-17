# 手机自动化 2.0 架构重构与验收专项

## 范围与目标

本专项记录手机自动化 2.0 彻底重构的阶段完成状态、资产校验与真机 `verification_pending` 矩阵。

- 永久退役工具箱“手机自动化”（`toolbox.auto_glm_tool` / `toolbox.auto_glm_one_click`），收敛至 AI 对话唯一入口。
- 构建单状态所有者 `PhoneAutomationCoordinator`、单调 `controlEpoch` 的 `ControlArbiter`、两阶段 `ScreenLeaseManager`、强类型 `PhoneExecutionSession` 与风控 `PhoneActionPolicy`。
- 升级 Shower V2（`IShowerSessionV2`）服务端常驻零拷贝截屏、逐屏语义引擎 `DisplaySemanticEngine`、零剪贴板输入、按需 H.264 与实验性原生 Surface 镜像。
- 重构聊天实时卡片、跨对话状态条、平板双栏内嵌预览、只读终态结果卡片与模块化 `VirtualDisplayOverlay`。

## 阶段进度（观察日期：2026-12-17）

| 里程碑 | 内容 | 当前状态 |
| --- | --- | --- |
| M0 入口收口与参数冲突校验 | 退役工具箱两项入口与路由、迁移清理偏好、功能模型页补齐 `UI_CONTROLLER` 识图提示、双端 `TARGET_CONFLICT` 校验 | 代码与单测已完成 |
| M1 协调器与会话治理 | `PhoneAutomationCoordinator`、`ControlArbiter`、`ScreenLeaseManager`、`SafeAutomationEvent`、`PhoneActionPolicy`、主屏无障碍离线序列化与光标恢复 | 代码与单测已完成 |
| M2/M3/M5 Shower V2 引擎 | `IShowerSessionV2`、`DisplayOutputPipeline`、`DisplaySemanticEngine`、`SessionManager`、`ShowerSessionV2Client`、`ShowerNativeMirrorView`、`shower-server.jar` 重建 | 服务端编译与资产打包已完成 |
| M4 旗舰 UI 与交互体验 | 聊天实时卡片/全局条/平板 `>= 840dp` 双栏内嵌预览、只读结果卡片、模块化虚拟屏小窗与精确多点触控映射 | 代码与编译验证已完成 |
| M6 真机矩阵与现场验收 | 多机型实测（主屏/虚拟屏/转屏/接管/移回主屏/原生镜像） | `verification_pending` |

## 真机验收矩阵（`verification_pending`）

以下真机场景未执行真实设备操作，严格保持 `verification_pending`，不以构建或 JVM 单测替代：

| 设备 | 系统 / 场景 | 验证项 | 状态 |
| --- | --- | --- | --- |
| 荣耀 WIN RT2 | MagicOS / Android 15+ | 主屏无障碍连续操作、Shower V2 独立虚拟屏语义定位、零抖动静态截屏、接管多点触控与精确移回主屏 | `verification_pending` |
| iQOO Z10 Turbo+ | OriginOS / Android 15+ | 虚拟屏高帧应用操作、旋转屏幕 `ACTION_CANCEL` 保护、收起胶囊 0% 编码功耗、后台熄屏 WakeLock 保活 | `verification_pending` |
| iQOO Pad 5 Pro | 大屏平板（`>= 840dp`） | 对话页双栏内嵌预览与悬浮小窗严格互斥、一键弹出与还原、大屏多点手势与实验性 `ShowerNativeMirrorView` | `verification_pending` |
