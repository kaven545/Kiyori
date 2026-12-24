---
status: accepted
date: 2026-12-24
---

# ADR 0010：`dsh-Go` 作为 Kiyori 第一视觉与交互标准

## 背景

Kiyori 先前已建立 Mist Glass 晨雾玻璃视觉基础，并在 [ADR 0003](0003_ui_design_source_hierarchy.md) 中以 Material 3 与既有参考来源共同约束界面。但在全应用审计中，现有实现与 `dsh-Go` 在圆角阶梯（`4/8/12/16/20/28dp` vs `6/10/14/20/28dp + 连续胶囊`）、玻璃卡片透明度（`68% / 5.5%` vs `62% / 5%`）、悬浮铬层透明度（`78% / 82%` vs `70% / 72%`）、标准列表高度（`54dp` 等混用 vs 单行 `52dp` / 双行 `64dp`）、动效时长分档以及深浅表面极性判定上仍存在不一致，容易导致新增页面再次分裂出多套视觉方言。

## 决策

自 2026-12-24 起，确立 **`dsh-Go` 视觉与交互体系为 Kiyori 原生 Android 的第一视觉与交互标准**，在视觉优先级上取代 [ADR 0003](0003_ui_design_source_hierarchy.md) 中的旧视觉来源排序（ADR 0003 中的历史来源存档节继续保留）：

1. **统一视觉令牌（唯一真源位于 `com.kiyori.design.theme`）**：
   - **圆角体系**：`KiyoriUiShapes` 统一为 `extraSmall = 6dp`、`small = 10dp`、`control / field / card = 14dp`、`groupCard = 20dp`、`dialog / sheet = 28dp` 与 `pill = 50%` 胶囊。Compose 通过 RoundedCornerShape 近似参考端轮廓，曲率差异以截图评估。
   - **玻璃与表面材质**：`KiyoriMistBackdropColors` 普通玻璃卡为浅色 `62%` / 深色 `5%`，发丝描边浅色 `6%` / 深色 `7%`，顶部高光浅色 `70%` / 深色 `6%`；悬浮控件铬层浅色 `70%` / 深色 `72%`；弹层浅色 `82%` / 深色 `86%`；下沉搜索槽浅色 `5%` / 深色 `7%`；模态遮罩浅色 `32%` / 深色 `48%`。同主题下切换页面保持晨雾背景连续，顶栏统一采用透明背景、悬浮玻璃圆钮、滚动标题与羽化遮罩。
   - **极性判定唯一化**：全局明暗表面判定统一调用 `resolveKiyoriIsDarkSurface(colorScheme)`，禁止业务页面直接手写 `.luminance() < 0.5f`。
   - **列表与触控度量**：标准列表单行最低 `52dp`、双行最低 `64dp`；严格保留 Android `>= 48dp` 触控目标、TalkBack 无障碍语义、系统返回、IME 避让与大字号/窄屏自适应。
   - **动效定标**：`KiyoriMotion` 按按压 `90ms`、快速反馈 `160ms`、标准 `240ms`、折叠 `280ms`、转场 `300ms`、强调 `340ms`、弹层进 `380ms` / 出 `260ms`、呼吸 `2400ms` 分档，按压缩放统一为 `0.97f`，由调用方传入减弱动效状态。
2. **保持产品与运行时边界**：
   - 不得引入 Flutter 依赖或改动 `dsh-Go` 参考仓；
   - 不改版本号（`0.1.0 / 1`）、包名、路由 ID、持久化 Key、Room/ObjectBox Schema、AIDL/JNI 与既有业务状态所有者；
   - 浏览器中性画布、代码/终端等宽正文、媒体/阅读/图片专业内容区继续保留内容语义与既有用户个性化偏好。

## 影响

- [Kiyori Material 设计系统](../architecture/material_design_system.md) 与 [Kiyori 视觉动效与微交互规范](../architecture/kiyori_motion_system.md) 已同步更新为本决策的现行规范。
- 后续所有新增或改版页面、组件及随仓扩展 UI 必须消费 `KiyoriUiShapes`、`KiyoriSurfaceTokens`、`KiyoriMotion` 与 `com.kiyori.ui.components` / `com.kiyori.ui.components.settings` 共享原语，不得回退到旧 `4/8/12/16dp` 阶梯或私建平行样式。
- 真机像素、高刷流畅度、TalkBack、系统栏与 IME 表现由 [UI 专项](../../TODO/ui_style_unification/index.md) 持续跟踪验收，未取得现场证据前保持 `verification_pending`。
