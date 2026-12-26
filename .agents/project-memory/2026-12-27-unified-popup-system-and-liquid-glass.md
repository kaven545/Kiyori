# 全软件统一弹窗规范与三级液态玻璃体系（2026-12-27）

## 核心决策与架构事实

- **五类弹层（A–E）唯一宿主**：
  - **A 类轻量锚点菜单 / 表单下拉**：`KiyoriPopupMenu` + `KiyoriMenuItem`、`KiyoriExposedDropdownMenu`（`22dp` 圆角、`6dp` 内边距、`48dp` 行高、默认最大高度 `360dp`；超过 6–7 项的重管理操作改用带图标分组底部动作抽屉）。
  - **B 类轻量悬浮面板**：`KiyoriFloatingPanel`（`24dp` 圆角、轻遮罩浅色 `10%` / 深色 `22%`，用于 `CharacterSelectorPanel` 等）。
  - **C 类标准确认/输入/单选/详情弹窗**：`KiyoriAlertDialog` 家族（`28dp` 圆角、`kiyoriModalDialogSurface` L2 晨雾实润浮层 + 发丝描边 + 顶缘高光 + `imePadding()` + 胶囊确认/语义危险按钮）。
  - **D 类表单与复合模态弹窗**：`KiyoriFormDialog` / `KiyoriFormDialogSurface` 及 `kiyoriModalDialogSurface`（取代 `WebSessionBrowserDialogSurface` 的局部主题覆写与手写卡片 `Dialog`；图标徽章保留语义提示色，禁止覆写全局 `MaterialTheme.colorScheme`）。
  - **E 类底部三态抽屉**：`KiyoriModalBottomDrawer` / `KiyoriDraggableBottomDrawer`。
- **三级自适应液态玻璃策略（解决跨窗假玻璃透字重影）**：
  - **L1 真液态玻璃**：通过同窗浮层宿主 `LocalKiyoriOverlayHost` + `KiyoriOverlayHostLayer`（挂载于页面 `layerBackdrop` 兄弟顶层，避免循环采样）让 A/B 类浮层直接采样真实 `LocalLiquidGlassBackdrop`。
  - **L2 晨雾实润浮层**：跨窗 `Popup` / WebView / 视频 / C&D 类居中模态弹窗使用高实度 `mist.sheetFallbackFill` + 雾光渐变 + `0.5dp` 发丝描边 + `0.9dp` 顶缘高光（杜绝无模糊低透明透字）；独立模态窗口在 Android 12+ 启用实时玻璃时通过 `KiyoriDialogOwnsScrim(enableBlurBehind = true)` 叠加克制窗口背景模糊。
  - **L3 实体高对比表面**：降低透明度、关闭液态玻璃或非 `KiyoriThemeSurfacePreset.GLASS` 主题包预设时自动降级。

## 何时应用

- 新增或修改任何菜单、悬浮选择器、确认/输入/表单弹窗时，必须复用上述 A–E 共享组件与 `KiyoriUnifiedPopupSystemTest` / `KiyoriDialogAndFieldContractTest` 守卫，不得手写裸 `AlertDialog`、`ExposedDropdownMenu` 或局部覆写 `MaterialTheme.colorScheme.primary`。
- `libraries/terminal` 属独立子模块，其内部 13 处 `AlertDialog` 应在子模块独立审查轮次中统一，不混入父仓修改。
