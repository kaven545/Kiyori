---
document_type: todo
status: verification_pending
---

# 统一专业图片编辑器（Image Editor）

本专项记录工具箱“图片拼接、图片缩小、图片放大”合并为统一原生“图片编辑”（`toolbox.image_editor`）的设计、分阶段实施、验证证据与交付边界。长期运行时语义同步维护于 [图片处理合同](../../doc-src/contracts/image_processing.md) 与 [CONTEXT](../../../CONTEXT.md)。

## 2026-12-10 抽屉收起负 padding 崩溃

- **目标与范围**：修复报告 `dc31efeb-2b07-4caa-a39a-b85165a6832b` 对应的画布留白动画崩溃；仅调整 UI 布局值边界、动态回归及本专项记录，不改变全局动效、文档模型、草稿或导出。
- **基线与授权**：`main` @ `918206f9d527d1b52adebbdad974cb77fe8d058c`，本轮起点工作区干净；用户授权修复完成后全部提交并推送 `origin/main`，不操作设备。
- **根因**：`701141a2e` 为 `drawerCanvasClearance` 引入阻尼比 `0.84` 的空间弹簧；目标虽已非负，回零的中间帧仍可负向过冲。`ImageEditorScreen` 将当前帧直接传给 `padding`，重组时抛出 `Padding must be non-negative`。真实 Compose `1.13.0-beta01` 库级采样中，`240dp → 0dp` 在约 `250ms` 出现负值，最低约 `-1.837dp`；此数值不代表设备当时的实际帧。
- **实现**：在 padding 消费边界约束动画当前值非负，保留目标端约束及现有空间动效；用生产 Composable 的受控逐帧测试覆盖返回收起、吸色、快速中断重开、两种抽屉比例、360/600dp 与减弱动效。离线宿主每帧强制重测布局，并将重组协程异常传回测试线程，防止错误只进入 stderr 或旧几何掩盖结果。
- **风险与回滚**：约束仅作用于负向过冲的布局留白；回滚限于本轮精确差异。实际设备关闭路径、手势及草稿恢复保持 `verification_pending`，构建和宿主测试不替代现场验收。
- **回归证据**：修复前新增动态测试失败，stderr 捕获与报告一致的 `Padding must be non-negative` 及 `ImageEditorScreen.kt:717`；修复后整个 `ImageEditorLayoutTest` **2 / 2 PASS**（0 失败、0 错误、0 跳过，stderr 为空），同时保留原有多断点/主题/字体/语言场景。
- **验证命令**：`.\gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.feature.toolbox.screens.imageprocessing.ImageEditorLayoutTest" --no-daemon --console=plain`；正式准备检查 `check_formal_readiness.py --repository . --require-main` 已通过，文档检查 `check_documentation.py --repository . --base 918206f9d527d1b52adebbdad974cb77fe8d058c` 已通过（628 文件、0 问题），`git diff --check` 通过。
- **构建与实包**：串行 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` **BUILD SUCCESSFUL**（1m 18s）；单一启动入口、脚本代理与播放器打包检查通过。标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `691,900,741` bytes，`aapt2 dump badging` 核对 `com.kiyori / 0.1.0 / 1`、`arm64-v8a`，SHA-256：`1ea58956dc74b9f7c124403ded676ecc68c66b9d58c62e1d71eac6bd657fcb11`。
- **交付边界**：本次代码、宿主回归与 APK 已完成；真机下拉、点外关闭、输入法、快速手势及崩溃后草稿恢复未实测，保持 `verification_pending`。用户授权提交推送本轮全部变更，构建产物与私有任务日记不进入 Git。

## 任务契约

- **目标**：建立唯一工具箱入口 `toolbox.image_editor`（默认 `IMAGE` 分组仅保留“图片生成”与“图片编辑”），迁移旧三工具偏好与兼容路由，打通工具箱、内置图库、系统 `ACTION_EDIT` 与显式分享入口，实现非破坏文档模型、统一坐标与渲染计划、完整专业编辑能力、本地草稿持久化、批量处理、AI 超分与可靠导出。
- **基线**：`main` @ `275d4fd11dcb275ad265f255c2b92e76f8701bb2`（2026-11-25），工作区干净。
- **非目标**：不宣称 PSD/PSB/RAW/CMYK/印前、生成式填充或云端修图；不改变 `versionName = "0.1.0"` / `versionCode = 1`；不迁移到 Rust 或重新引入 Flutter；不改动 `libraries/terminal` 子模块或 Nightmare Mobile 原版源码；不抢占 `MainActivity` 现有 AI 附件分享。
- **授权**：修改相关 Android 源码、资源、测试、架构快照与文档；执行定向测试、文档/正式检查、串行 Debug 构建、实包核验、新鲜克隆检查，并提交推送至 `origin/main`（不推送 `upstream`，不强推，不操作真机或启用 Actions）。

## 关键设计判断

1. **自研原生 Compose + CPU 参考渲染引擎**：复用现有 `ImageFiles`、`ImageGeometry`、`RealSrModels`、`RealSrRunner` 与 `KiyoriPaths`，避免引入高耦合第三方 UI SDK 或 API 31/33 才可用的 `RenderEffect`/`RuntimeShader` 作为唯一后端，确保 API 26–36 预览与导出完全一致且支持真实像素回归。
2. **唯一状态所有者**：由 `ImageEditorViewModel` 持有唯一文档、撤销/重做栈、工具草案事务、latest-wins 预览与冻结导出任务；工具箱路由、旧三工具兼容路由与独立 `ImageEditorActivity`（承接系统 `ACTION_EDIT`、显式图片编辑分享及内置图库编辑）全部挂载同一领域 UI 与 owner。
3. **单一渲染计划（`ImageRenderPlan`）**：预览、缩略图、对比、批量与最终导出共用同一不可变渲染计划与正/逆坐标矩阵；空间算法（模糊/锐化/清晰度/马赛克）采用带 halo 邻域和预乘 alpha 边界保护实现，拒绝以单个 4×5 `ColorMatrix` 冒充阴影/高光/曲线/锐化/降噪。
4. **持久草稿与安全归属**：草稿与私有素材写入 `KiyoriPaths.imageEditorDraftsDir` / `imageEditorAssetsDir` / `imageEditorPresetsDir`（`filesDir`），采用 `.tmp` + `fsync` + `.json.bak` + 原子移动、修订单调保护与墓碑拒绝，离开选图/分享触发 `ON_STOP` 不销毁编辑状态；分享副本独立存放在分享缓存并按过期策略清理。
5. **外部协议边界**：`ImageEditorActivity` 仅注册 `image/*` 的 `ACTION_EDIT` 与独立标签的 `ACTION_SEND`/`ACTION_SEND_MULTIPLE`，保留 `MainActivity` 的 AI 附件分享；默认保存副本并返回只读 `FileProvider` URI，不静默覆盖原图，失败时绝不删除非本次新建的外部文档。

## 分阶段状态

| 阶段 | 范围与产物 | 验收标准 | 状态 |
| --- | --- | --- | --- |
| P1 架构与底座 | `KiyoriPaths` 目录、偏好合并迁移 `ToolboxImageEditorMigration`、版本化 `ImageEditorDocument`、统一坐标 `EditorCoordinateSpace` | 纯模型与迁移单测全通过 | 已完成 |
| P2 渲染引擎 | `ImageRenderPlan`、`ImageRenderEngine`（15 项非线性调色、曲线、HSL、10 滤镜、裁剪/拉直/透视、画笔/形状/文字、马赛克/虚化/遮挡、局部调节、水印、长图/网格拼图、双向缩放、目标体积编码） | Robolectric NATIVE 真实像素/边界/编码测试通过 | 已完成 |
| P3 草稿/AI/状态 | `ImageDraftStore`（原子写、备份恢复、墓碑、路径安全、lease GC）、RealSR 透明通道处理与派生素材接入、`ImageEditorViewModel`（事务、撤销重做、latest-wins、冻结导出、批量记账） | 状态/取消/故障注入/草稿恢复测试通过 | 已完成 |
| P4 UI 与多入口 | 统一 Material 3 响应式编辑器（竖屏/宽屏/横屏、工具面板、画布交互、导出抽屉）、`ImageEditorActivity`、内置图库“编辑”入口、旧三工具路由收敛与废弃代码清理 | 生产 Composable 多断点/深浅/大字体截图与语义测试通过 | 已完成 |
| P5 文档与交付 | `package-ownership.toml`、`CONTEXT.md`、`image_processing.md`、`toolbox.md`、定向测试、正式/文档检查、串行 Debug APK 与实包审计、提交、新鲜克隆与推送 `origin/main` | 所有自动检查与构建通过；真机项标 `verification_pending` | 已完成（待真机验收） |

## 验收与证据（2026-11-25 本机宿主观察）

| 验证项 | 命令或产物 | 结果 |
| --- | --- | --- |
| 定向 JVM / 像素 / 状态 / UI 布局测试 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.data.imageprocessing.*" --tests "com.kiyori.feature.toolbox.screens.imageprocessing.*" --tests "com.kiyori.feature.toolbox.ToolboxImageMigrationTest" --tests "com.kiyori.feature.toolbox.ToolboxRouteRegistryTest" --tests "com.kiyori.feature.toolbox.ToolboxCatalogTest" --tests "com.kiyori.feature.toolbox.ToolboxPreferencesTest" --tests "com.kiyori.ui.components.KiyoriBottomDrawerMigrationContractTest" --no-daemon --console=plain` | **86 / 86 PASS**（0 失败，0 跳过；含 9 组多断点/深浅/大字体/横屏 UI 截图并人工复核修正画布对齐） |
| 文档与目录检查 | `.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --write-catalogs --base 275d4fd11dcb275ad265f255c2b92e76f8701bb2` | **617 个文件，0 个问题** |
| 正式开发准备检查 | `.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main` | **PASS** |
| 串行 Debug APK 构建 | `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` | **BUILD SUCCESSFUL**（1m 56s，唯一 launcher 验证通过） |
| 实际 Debug APK | `build/android/app/outputs/apk/debug/app-debug.apk` | `709,864,667` bytes，`com.kiyori / 0.1.0 / 1`，SHA-256 `05c819aab75d74962d8f018f667f389bb3a3c79093c6b221f692825c093d1ee4` |
| RealSR 实包审计 | `.\.venv\Scripts\python.exe -B tools/realsr_runtime/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk` | **PASS**（30 模型预设、权重未打包、13 个隔离 ELF 全部 16 KB 对齐、C++ 闭合与校验和通过、`deviceVerified=false`） |

## 未验证边界（`verification_pending`）

- Android 真机系统相册通过 `ACTION_EDIT` 唤起 `ImageEditorActivity` 及不同 OEM 相册（截断型 `EXTRA_OUTPUT` provider、只读 URI 返回权限）的实际兼容表现。
- Android 8–9（API 26–28）真机通过 SAF `OpenDocumentTree` 选择目标文件夹批量导出与逐项 `CreateDocument` 的真实权限与往返表现。
- 真机触控单指涂鸦与双指缩放仲裁、IME 软键盘弹出/收起高度变化与焦点保持、系统预测返回（Predictive Back）、TalkBack 读屏焦点回流、宽屏/折叠屏铰链安全区实测。
- 超大分辨率图片（48MP–128MP 区域解码与接近 32MP 导出）在真机上的实际峰值堆内存、渲染帧率与温控表现。
- RealSR NCNN/MNN 在真机 Vulkan/OpenCL/CPU 后端的推理速度、画质与透明图合并质量，以及相册/SAF/第三方应用延迟读取分享副本表现。

## 第二轮深度优化与 F01–F43 闭环（2026-11-25）

- **基线**：`main` @ `7ce1ec5ea1ed9a6f51b78c73521524fc997df9f2`（2026-11-25），工作区干净。
- **范围**：逐项修复深度源码审查确认的 F01–F43 全部 43 项缺陷与 UI/交互/返回/性能/可靠性缺口，不改动 `versionName = "0.1.0"` / `versionCode = 1`，不改动根 `README.md` / `README.en.md`，不改动 `libraries/terminal` 或 Nightmare Mobile 原版源码。

### 布局预算、工具层级与统一返回规则

- **响应式布局预算（`EditorNavigationAndLayoutRules.resolveEditorLayoutBudget`）**：
  - 窄屏与中等窗口（`< 840dp` 竖屏及 600dp 窗口，且窄窗弹出 IME 导致可用高度 `< 440dp` 时强制锁定 `COMPACT_PORTRAIT`）采用主画布 + 底部 6 分组工具栏 + 可折叠二级抽屉面板，600dp 画布宽度占满主区域（离线实测 `>= 540dp`）；
  - 手机横屏（`width >= 600dp && height < 440dp`）采用 `COMPACT_LANDSCAPE`（画布居中 + 右侧紧凑面板）；
  - 宽屏（`width >= 840dp && height >= 480dp`）采用 `EXPANDED_THREE_PANE`（左侧分组导轨 + 中央画布 + 右侧检查器）；
  - `EditorViewportState` 提升至自适应布局壳外，旋转/切断点保留缩放平移。
- **6 分组工具层级（`EditorToolGroup`）**：`基础`（裁剪/几何/尺寸/画布）、`色彩`（调节/曲线/滤镜）、`标注`（文字/涂鸦/形状）、`隐私`（马赛克/虚化）、`组合`（图层/水印/拼图）、`增强`（AI 超分/批量）；二级面板固定顶栏（`取消`/`应用` 占位稳定、展开/收起、关闭），Snackbar 锚定顶部安全区；导出抽屉采用固定头部 + 独立滚动表单 + 固定底部主操作栏并统一关闭后延迟启动系统选择器/分享。
- **统一九层返回协议（`resolveEditorBackDecision`）**：忙碌任务确认取消 -> 关闭导出抽屉/系统弹窗 -> 退出吸色 -> 未应用工具草案三选一确认（应用并继续 / 放弃更改 / 继续编辑）-> 关闭已展开无草案面板 -> 批量模式先回启动页 -> 未导出主画布离开确认 -> 安全退出路由。

### F01–F43 逐项闭环台账

| 编号 | 关键修复与涉及源码 | 宿主验证证据 | 状态 |
| --- | --- | --- | --- |
| F01 | `ImageEditorActivity.checkUriWritableWithoutOpening` 移除 `"w"` 描述符探针，改用 Intent 标志与只读 `DocumentsContract` 查询 | `f01_actionEditWithExtraOutputNeverOpensWriteDescriptorOnEntryOrCancel`（截断型 Provider 0 次写打开、字节零变化） | 宿主通过（真机 OEM 待验） |
| F02 | 新增非导出 `InternalGalleryImageEditorActivity`；导出 `ImageEditorActivity` 拒绝伪造内部 Action、`EXTRA_INTERNAL_FILE_PATH` 与 `file://` | `f02_exportedActivityRejectsForgedInternalGalleryActionAndFilePath` | 宿主通过 |
| F03 | `ImageEditorViewModel.saveCurrentDraftNow` / `onHostStopped` / `onCleared` 均保存屏幕可见的 `effectiveDocument` | `f03_manualSaveDraftPreservesVisibleUnappliedToolDraft` | 宿主通过 |
| F04 | `ImageEditorDocument.persistGeneration`（排除于 `contentHash`）+ `ImageDraftStore` 磁盘头与单调版本保护 | `f04_sameRevisionConflictRejectedWhileHigherPersistGenerationSucceeds` | 宿主通过 |
| F05 | `ImageDraftStore` 同规范目录进程内共享 `StoreCoordinator` 与会话级 lease ID | `f05_twoStoreInstancesShareDirectoryCoordinatorAndRespectLeases` | 宿主通过 |
| F06 | 独立图片水印导入 `importWatermarkImage` + `WatermarkPreset.imageAsset` 跨文档复用与 GC 保护 | `f06_f24_imageWatermarkImportPresetGcProtectionAndCrossDocReuse` | 宿主通过 |
| F07 | `ExportSettings.explicitResize` 区分自然裁剪尺寸与用户显式缩放 | `f07_cropFollowsNaturalSizeUnlessUserExplicitlyResizes` | 宿主通过 |
| F08 | `ImageRenderPlan` 放开 128MP 输入预检，32MP 上限仅约束最终输出 | `f08_f09_48MpSupportsPreviewDownsizeAndRegionCropPlan` | 宿主通过 |
| F09 | `ImageRenderPlan.sourceCropRegion` + `ImageFiles.decodeRegionIfSupported` 支持超大图小区域 1:1 区域解码 | `f08_f09_48MpSupportsPreviewDownsizeAndRegionCropPlan` | 宿主通过（真机大图内存待验） |
| F10 | `BaseImageLayer` 内容尺寸/偏移 + `ArtboardAnchor` 9 点锚点 + `shiftArtboardContent` 非重采样扩展画板 | `f10_expandingArtboardKeepsOriginalPixelsUnstretchedAndShiftsAnnotations` | 宿主通过 |
| F11 | `EditorCoordinateMath.buildDocumentToOutputMatrix` 统一纳入透视单应矩阵 + 画布四角手柄与数值面板 | `f11_f13_perspectiveInUnifiedMatrixAndLockedAspectCropDrag` | 宿主通过 |
| F12 | 裁剪态使用 `ignoreCrop=true` 未裁剪旋转底图空间与完整蒙版参照 | `ImageEditorLayoutTest`（`05-crop-16x9-360-1.0x-dark`）+ 单测 | 宿主通过 |
| F13 | `EditorCoordinateMath.resolveLockedAspectRatio` + `dragCropHandle` 锁定真实像素比例拖拽 | `f11_f13_perspectiveInUnifiedMatrixAndLockedAspectCropDrag` | 宿主通过 |
| F14 | `measureTextLayerDocBounds` 使用真实 `StaticLayout` 度量，图层命中/拖拽统一走逆透视矩阵 | `ImageEditorCoordinateAndModelTest` + `f11_f13` | 宿主通过（真机触控待验） |
| F15 | `commitDirect` 在存在未应用草案时先原子提交草案再执行离散命令，消除撤销断层 | `f15_discreteActionAfterLiveDraftLeavesCompleteUndoChain` | 宿主通过 |
| F16 | 切工具与返回共用未应用草案三选一确认（应用并继续 / 放弃更改 / 继续编辑） | `f16_f17_unifiedBackStateMachineAndToolSwitchDraftPrompt` | 宿主通过 |
| F17 | 批量模式（无文档或有文档）按统一返回状态机先回启动页或画布，不直接退出路由 | `f16_f17_unifiedBackStateMachineAndToolSwitchDraftPrompt` | 宿主通过 |
| F18 | `EditorCanvasStage` 使用稳定 `pointerInput(doc?.documentId)` + `rememberUpdatedState` + `try/finally` + `mutableStateListOf` | 源码审查 + `ImageEditorLayoutTest` | 宿主通过（真机触控待验） |
| F19 | `ImageEditorActivity` 经 `onSaveInstanceState` 保存/恢复请求，`ImageEditorViewModel` 接入 `SavedStateHandle` 恢复会话草稿 | 源码审查 + `ImageEditorStateTest` | 宿主通过（进程强杀待验） |
| F20 | `resolveExternalConflict("save_and_open")` 同步等待原草稿落盘后再打开新请求 | `ImageEditorStateTest.externalRequestConflictProtectsUnsavedDraftAndConsumesRequestOnce` | 宿主通过 |
| F21 | 忙碌期间拒绝外部离散/草案修改；独占任务内部统一经 `commitDirectInternal` / `updateToolDraftInternal` 落状态 | `ImageEditorStateTest` + `ImageEditorDeepRegressionTest` | 宿主通过 |
| F22 | 预览与后台结果在 `mutable.update` 内原子校验 latest-wins 代际，丢弃过期帧并回收位图 | 源码审查 + `ImageEditorStateTest` | 宿主通过 |
| F23 | 拆分 `statusMessageId` / `errorMessageId` 防互相覆盖；`ON_RESUME` 重置 `activeLauncherToken` | `f23_f25_independentErrorMessageAndAtomicEyedropperDelivery` | 宿主通过 |
| F24 | 跨文档复用图片水印预设自动将预设素材注入目标文档 `assets` | `f06_f24_imageWatermarkImportPresetGcProtectionAndCrossDocReuse` | 宿主通过 |
| F25 | 原子 `EyedropperSampleEvent(seq, target, colorArgb)` 投递给涂鸦/形状/文字/隐私工具 | `f23_f25_independentErrorMessageAndAtomicEyedropperDelivery` | 宿主通过 |
| F26 | 已有文档多图导入弹出 `pendingMultiImageImport` 去向确认 + 拼图 `appendCollageAssets` + 失败清理 | `f26_multiImageImportWithOpenDocPromptsIntentInsteadOfDroppingExtras` | 宿主通过 |
| F27 | `applyAiUpscaleResultOnMain` 仅超分底图时按倍率同步缩放文字/形状/涂鸦/隐私/局部调节坐标与字号 | `f27_f28_aiUpscaleScalesAnnotationsAndCompositeDoesNotDoubleWatermark` | 宿主通过 |
| F28 | 合成画面超分后自动关闭独立水印开关，避免二次叠加烤入 | `f27_f28_aiUpscaleScalesAnnotationsAndCompositeDoesNotDoubleWatermark` | 宿主通过 |
| F29 | `findMissingAssets` 导出前置校验 + `ImageRenderEngine` 正式导出抛错 / 预览显式占位 + `ImageFiles` 流 `use {}` 确定关闭 | `f29_missingBaseAssetFailsExportExplicitly` | 宿主通过 |
| F30 | 底图锁定底层不可上移、锁定图层受保护、补齐局部调色/文字混合模式/图层变换渲染 | `f30_f33_f35_layerGuardsFormatSwitchAndPrivacyBrushIsolation` | 宿主通过 |
| F31 | 批量导出补齐 Android 26–28 SAF 目标目录树 `writeToDocumentTree`、逐项另存与一键分享 | 源码审查 + `EditorToolPanels` + `ImageFiles` | 宿主通过（API 26–28 真机 SAF 待验） |
| F32 | 批量记账纳入 `paramsFingerprint` 与 `inFlightItemId`，崩溃窗口标 `PENDING_VERIFICATION`，参数变化重置身份 | `f32_batchParameterChangeResetsBatchIdentity` | 宿主通过 |
| F33 | 切换无损格式（PNG / 无损 WebP）自动清空隐藏 `targetMaxBytes`，输入控件补齐内联范围提示与焦点保护 | `f30_f33_f35_layerGuardsFormatSwitchAndPrivacyBrushIsolation` | 宿主通过 |
| F34 | 画布实现真实 100% 像素缩放、按住原图对比与统一视口分屏对比分割线 | `EditorCanvasStage` + `ImageEditorLayoutTest` | 宿主通过（真机手势待验） |
| F35 | 每次新建纯色/隐私遮挡区域独立保存颜色与参数，不反向修改旧隐私层 | `f30_f33_f35_layerGuardsFormatSwitchAndPrivacyBrushIsolation` | 宿主通过 |
| F36 | 外部 `ACTION_EDIT` 结果交付严格安排在本地状态与草稿落盘之后执行 | `ImageEditorViewModel.exportCopyForCallerResult` / `exportToCallerOutput` | 宿主通过 |
| F37 | `resolveEditorLayoutBudget` 修复 600dp 挤压与窄窗 IME 误切三栏，提升 `EditorViewportState` | `f37_adaptiveLayoutBudgetRespectsCanvasSpaceAndImeSafety` + `13-upscale-600-1.0x-dark` | 宿主通过 |
| F38 | 15 工具收拢为 6 分组底栏与分组导轨，统一工具切换与二级子工具栏 | `ImageEditorLayoutTest`（中/英文 6 分组断言） | 宿主通过 |
| F39 | 二级面板固定操作顶栏（`取消`/`应用`、折叠/展开、关闭）消除空间跳动 | `ImageEditorLayoutTest`（`03`/`04`/`05`/`06`/`07`/`08`/`09`/`15`） | 宿主通过 |
| F40 | `EditorExportSheet` 固定顶栏 + 滚动正文（移除重复 `imePadding`）+ 固定底栏 + `onHidden` 延迟外部启动 + `confirmDismiss` | `ImageEditorLayoutTest`（`10-export-sheet-360-1.0x-light`）+ `KiyoriBottomDrawerMigrationContractTest` | 宿主通过 |
| F41 | `ImageEditorActivity` 接入宿主 `KiyoriTheme`（主题、自定义字体/字号、状态栏外观与系统栏） | 源码审查 + 编译/实包通过 | 宿主通过（真机外观待验） |
| F42 | 中英文字符串资源补全、48dp 色块勾选态与删除触控区、`focusable()` 快捷键支持 | `15-english-locale-360-1.0x-light` + 资源编译 | 宿主通过（TalkBack/外接键盘待验） |
| F43 | Snackbar 锚定顶部不遮底栏；启动页宽屏两栏与 320dp+2.0x `FlowRow` 折行防截断；全链路像素热循环零每像素装箱分配 | `01a-hub-empty-320-2.0x-light`（人工复核零截断）+ 15 组离线截图 | 宿主通过 |

### 第二轮验收与证据（2026-11-25 本机宿主观察）

| 验证项 | 命令或产物 | 结果 |
| --- | --- | --- |
| 定向 JVM / 像素 / 状态 / 深度回归 / 多断点布局测试 | `.\gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.data.imageprocessing.*" --tests "com.kiyori.feature.toolbox.screens.imageprocessing.*" --tests "com.kiyori.feature.toolbox.ToolboxImageMigrationTest" --tests "com.kiyori.feature.toolbox.ToolboxRouteRegistryTest" --tests "com.kiyori.feature.toolbox.ToolboxCatalogTest" --tests "com.kiyori.feature.toolbox.ToolboxPreferencesTest" --tests "com.kiyori.ui.components.KiyoriBottomDrawerMigrationContractTest" --no-daemon --console=plain` | **105 / 105 PASS**（0 失败，0 错误，0 跳过；含新增 19 项 `ImageEditorDeepRegressionTest` 与 16 组 `ImageEditorLayoutTest` 生产 Composable 离线场景及人工复核 PNG 截图） |
| 串行 Debug APK 构建 | `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` | **BUILD SUCCESSFUL**（2m 19s，唯一 launcher 与脚本代理/播放器运行时打包核验通过） |
| 实际 Debug APK | `build/android/app/outputs/apk/debug/app-debug.apk` | `709,885,935` bytes（2026-11-25 15:18:13 +08:00），`com.kiyori / 0.1.0 / 1`，SHA-256 `65598a8c934cb1bb4214d16aa119850dcfd9928cbe14b3f90e0f6162e44891aa` |
| RealSR 实包审计 | `.\.venv\Scripts\python.exe -B tools/realsr_runtime/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk` | **PASS**（30 模型预设、权重未打包、13 个隔离 ELF 全部 16 KB 对齐、C++ 闭合与校验和通过、`deviceVerified=false`） |
| 正式开发准备检查 | `.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main` | **PASS** |
| 文档检查 | `.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --base 7ce1ec5ea1ed9a6f51b78c73521524fc997df9f2` | **617 个文件，0 个问题** |
| 空白/格式检查 | `git diff --check` | **0 个问题** |
