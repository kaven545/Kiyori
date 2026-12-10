---
document_type: architecture-spec
status: active
---

# Kiyori 视觉动效与微交互规范

本文定义原生 Android 的统一动效令牌、物理曲线与无障碍减速契约。实现入口位于
[KiyoriMotion.kt](../../../apps/android/src/main/java/com/kiyori/design/theme/KiyoriMotion.kt)，
与 [Kiyori Material 设计系统](material_design_system.md) 共用同一主题设计层，不另建平行动画库。

## 目标与非目标

- **目标**：消除各页面分散的硬编码 `tween(150/160/240)`，以 Material 3 Expressive 物理曲线统一抽屉、模式切换、状态反馈横幅与卡片微缩放；所有动效自动服从系统「减弱动效 / 关闭动画」设置。
- **非目标**：不改变现有导航栈、手势 owner 或播放器/相机硬件渲染管线；不以静态单测替代真机 60/120 Hz 流畅度现场验收（现场体验保持 `verification_pending`）。

## 令牌分层

| 类别 | 入口 | 时长 / 物理参数 | 适用场景 |
| --- | --- | --- | --- |
| 快速效果 | `KiyoriMotion.fastEffectsSpec` | `150 ms`，Standard 缓动 | 选项卡切换、徽章配色、图标显隐 |
| 标准效果 | `KiyoriMotion.standardEffectsSpec` | `220 ms`，Standard 缓动 | 内联说明展开、卡片状态切换 |
| 强调效果 | `KiyoriMotion.emphasizedEffectsSpec` | `320 ms`，Emphasized Decelerate | 模态侧栏与导航抽屉展开/收起 |
| 触控弹簧 | `KiyoriMotion.tactileSpringSpec` | `dampingRatio = 0.78f`，`StiffnessMedium` | 胶囊按钮、功能卡片按压回弹（`kiyoriPressScale`） |
| 空间弹簧 | `KiyoriMotion.spatialSpringSpec` | `dampingRatio = 0.84f`，`StiffnessMediumLow` | 面板位移与空间层次过渡 |
| 共享轴 / 浮现 | `sharedHorizontalTransition`、`panelEnter` / `panelExit`、`badgeContentTransform` | 基于上述阶梯组合 | 认证流切换、内联状态提示条、授权胶囊更新 |

## 无障碍减速与手势约束

1. **自动响应系统设置**：`rememberKiyoriReducedMotion()` 读取 `Settings.Global.ANIMATOR_DURATION_SCALE`；当值为 `0f` 或上层通过 `ProvideKiyoriReducedMotion(true)` 覆写时，所有令牌自动退化为 `snap()` 或零位移淡入。
2. **不叠加伪按压遮罩**：`Modifier.kiyoriPressScale(...)` 仅在非减速模式下通过 `graphicsLayer` 提供克制的 `0.982f` 按压缩放，按压、焦点与悬停状态层继续交由 Material ripple 处理。
3. **验证边界**：[KiyoriMotionTest.kt](../../../apps/android/src/test/java/com/kiyori/design/theme/KiyoriMotionTest.kt) 校验时长阶梯与减速退化合同；真机高刷帧率与手势跟手度单独归属现场验收。
