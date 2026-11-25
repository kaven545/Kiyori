---
document_type: todo
status: verification_pending
---

# 统一专业图片编辑器（Image Editor）

本专项记录工具箱“图片拼接、图片缩小、图片放大”合并为统一原生“图片编辑”（`toolbox.image_editor`）的设计、分阶段实施、验证证据与交付边界。长期运行时语义同步维护于 [图片处理合同](../../doc-src/contracts/image_processing.md) 与 [CONTEXT](../../../CONTEXT.md)。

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

- Android 真机系统相册通过 `ACTION_EDIT` 唤起 `ImageEditorActivity` 及不同 OEM 相册对返回只读 URI / `EXTRA_OUTPUT` 的实际兼容表现。
- 真机触控单指涂鸦与双指缩放仲裁、IME 软键盘弹出遮挡、TalkBack 读屏焦点回流、宽屏/折叠屏铰链安全区实测。
- 超大分辨率图片（接近 32MP）在真机上的实际峰值堆内存、渲染帧率与温控表现。
- RealSR NCNN/MNN 在真机 Vulkan/OpenCL/CPU 后端的推理速度、画质与透明图合并质量，以及相册/SAF/第三方应用延迟读取分享副本表现。
