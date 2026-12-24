---
document_type: architecture-spec
status: active
---

# Kiyori 视觉动效与微交互规范

本文定义原生 Android 的统一动效令牌、物理曲线与无障碍减速契约。实现入口位于
[KiyoriMotion.kt](../../../apps/android/src/main/java/com/kiyori/design/theme/KiyoriMotion.kt)，
与 [Kiyori Material 设计系统](material_design_system.md) 共用同一主题设计层，不另建平行动画库。

## 目标与非目标

- **目标**：消除各页面分散的硬编码 `tween(150/160/240)`，按 dsh-Go 时长和曲线统一抽屉、模式切换、状态反馈与按压缩放。调用方应传递系统或上层提供的减弱动效状态。
- **非目标**：不改变现有导航栈、手势 owner 或播放器/相机硬件渲染管线；不以静态单测替代真机 60/120 Hz 流畅度现场验收（现场体验保持 `verification_pending`）。

## 令牌分层

自 2026-12-24 起，时长阶梯按 `dsh-Go` 动效定标（按压 / 反馈 / 标准 / 折叠 / 转场 / 强调 / 弹层进出 / 呼吸）：

| 类别 | 入口 | 时长 / 物理参数 | 适用场景 |
| --- | --- | --- | --- |
| 按压反馈 | `KiyoriMotion.pressEffectsSpec` | `90 ms` | 按钮/卡片按下即时微缩放反馈 |
| 快速反馈 | `KiyoriMotion.fastEffectsSpec` | `160 ms`，Standard 缓动 | 选项卡切换、徽章配色、图标显隐 |
| 标准效果 | `KiyoriMotion.standardEffectsSpec` | `240 ms`，Standard 缓动 | 内联说明展开、卡片状态切换 |
| 折叠展开 | `KiyoriMotion.collapseEffectsSpec` | `280 ms`，CollapseEasing | 列表折叠组、高级选项展开收起 |
| 页面转场 | `KiyoriMotion.DURATION_PAGE_MS` | `300 ms` | 二级页面与内容路由切换 |
| 强调效果 | `KiyoriMotion.emphasizedEffectsSpec` | `340 ms`，Emphasized Decelerate | 模态侧栏、重点内容进入与状态变化 |
| 弹层进出 | `KiyoriMotion.sheetEnterSpec` / `sheetExitSpec` | 进 `380 ms` / 出 `260 ms` | 底部抽屉与弹层呈现/收起 |
| 呼吸循环 | `KiyoriMotion.DURATION_BREATH_MS` | `2400 ms` | 运行中脉冲、语音/生成态呼吸光效 |
| 触控弹簧 | `KiyoriMotion.tactileSpringSpec` | `dampingRatio = 0.78f`，`StiffnessMedium` | 胶囊按钮、功能卡片按压回弹（`kiyoriPressScale`） |
| 空间弹簧 | `KiyoriMotion.spatialSpringSpec` | `dampingRatio = 0.84f`，`StiffnessMediumLow` | 面板位移与空间层次过渡 |
| 共享轴 / 浮现 | `sharedHorizontalTransition`、`panelEnter` / `panelExit`、`badgeContentTransform` | 基于上述阶梯组合 | 认证流切换、内联状态提示条、授权胶囊更新 |

## 无障碍减速与手势约束

1. **减弱动效状态**：`rememberKiyoriReducedMotion()` 读取 `Settings.Global.ANIMATOR_DURATION_SCALE`；当值为 `0f` 或上层通过 `ProvideKiyoriReducedMotion(true)` 覆写时，消费方应向动效规格显式传递该值，使动效切换为 `snap()` 或零位移淡入。
2. **不叠加伪按压遮罩**：`Modifier.kiyoriPressScale(...)` 仅在非减速模式下通过 `graphicsLayer` 提供对齐 `dsh-Go` 的 `0.97f` 按压缩放，按压、焦点与悬停状态层继续交由 Material ripple 处理。
3. **验证边界**：[KiyoriMotionTest.kt](../../../apps/android/src/test/java/com/kiyori/design/theme/KiyoriMotionTest.kt) 校验时长阶梯与减速退化合同；真机高刷帧率与手势跟手度单独归属现场验收。
