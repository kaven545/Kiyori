# 3. target SDK 36 迁移

[返回总计划](index.md) · [上一步：16 KB native 依赖审计与处理](02_native_16kb_dependencies.md)

## 目标与范围

把 `app` 的 `targetSdk` 从 `34` 提升到 `36`，逐项确认 Android 15（API 35）与
Android 16（API 36）对本仓库生效的行为变更，并只改动这些行为变更真正要求的代码。

非目标：不调整 `minSdk`（保持 `26`）、不改 `compileSdk`（保持 `37`）、
不借机重构与 target SDK 无关的 UI 或服务逻辑。

## 变更依据

`targetSdk 34` 低于 Google Play 现行的应用更新门槛，且与仓库已有的 `compileSdk 37`
跨度过大，使得大量 API 35/36 行为变更长期不被触发、风险持续累积而非消失。

## 行为变更逐项核对

核对日期 2026-09-17。「结论」列区分：**无影响**（已核实不触发）、**已处理**（本轮改代码）、
**待现场验收**（构建期无法证伪，需真机）。

| API | 行为变更 | 本仓库现状 | 结论 |
| --- | --- | --- | --- |
| 35 | 强制 edge-to-edge，`android:statusBarColor` / `android:navigationBarColor` 失效 | `MainActivity`、`ToolPkgDesktopWidgetConfigActivity` 经 `KiyoriTheme` → `KiyoriApplicationSystemBars` 已调用 `enableEdgeToEdge`；`PlayerActivity` 自行 `setDecorFitsSystemWindows(false)` | 无影响 |
| 35 | 同上，对未显式适配的可见 Activity | `CrashReportActivity`、`DataRecoveryActivity` 使用 Material3 `Scaffold` + `TopAppBar`，其默认 `contentWindowInsets` 为 `WindowInsets.systemBars`，两种窗口模式下都得到正确内边距 | 无影响 |
| 35 | 同上，对不可见 Activity | `WebSessionPermissionRequestActivity`、`WebSessionDirectoryPickerActivity`、`UserscriptImportPickerActivity`、`OperitAssistActivity`、`ScreenCaptureActivity` 均为 `Theme.Translucent.NoTitleBar` 的无界面跳板 | 无影响 |
| 35 | 同上，对第三方 Activity | `com.canhub.cropper.CropImageActivity`（`Theme.Kiyori.Cropper`，带 ActionBar）与 `live.pw.renderX.LatexView` 由上游库自行处理插入边距 | 待现场验收 |
| 35 | `dataSync` 前台服务 6 小时 / 24 小时累计配额，超时回调后不退出前台即 ANR | 三个 `dataSync` 服务中 `BrowserDownloadForegroundService` 已实现 `onTimeout`；`FloatingChatService` 与 `AIForegroundService` 缺失 | 已处理 |
| 35 | `mediaProjection` 每次捕获需要重新授权 | `ScreenCaptureService` 的 `mediaProjection` 约束自 API 34 起已生效，本轮不引入新约束 | 无影响 |
| 35 | `elegantTextHeight` 默认为 `true`，View 体系文本行高变化 | 界面主体为 Compose；View 体系仅剩宿主主题与第三方 ActionBar | 待现场验收 |
| 35 | 后台启动 Activity 的限制收紧 | 仓库没有从后台无条件启动 Activity 的路径；悬浮窗走 `SYSTEM_ALERT_WINDOW` 覆盖层而非后台 Activity | 无影响 |
| 36 | `windowOptOutEdgeToEdgeEnforcement` 不再被尊重 | Manifest 与主题均未声明该属性 | 无影响 |
| 36 | 大屏上忽略方向、尺寸与可调整性限制（自适应布局） | `android:resizeableActivity="true"`，且没有任何 `android:screenOrientation` 或 `maxAspectRatio` 声明 | 无影响 |
| 36 | 预测性返回默认启用，`onBackPressed()` 重写失效 | Manifest 已声明 `android:enableOnBackInvokedCallback="true"`；仓库内 `onBackPressed()` 重写数量为 0，返回全部走 `OnBackPressedCallback` | 无影响 |
| 36 | 16 KB page size 成为硬要求 | 已在 [16 KB native 依赖审计与处理](02_native_16kb_dependencies.md) 中完成，全部 `PT_LOAD` 最小对齐 ≥ `0x4000` | 无影响 |
| 36 | JobScheduler 配额与 `getPendingJobReasons` 变化 | `BrowserDownloadJobService` 只在下载运行时被调度，不依赖长期后台配额 | 待现场验收 |
| — | `android:requestLegacyExternalStorage` | 该属性仅对 `targetSdk ≤ 29` 生效，在 `targetSdk 34` 时已是死配置 | 已处理（删除） |

## 本轮代码改动

- `apps/android/build.gradle.kts`：`targetSdk` `34` → `36`。
- `apps/android/src/main/AndroidManifest.xml`：删除早已失效的 `android:requestLegacyExternalStorage="true"`。
- `FloatingChatService.onTimeout(startId, fgsType)`：写入系统超时日志，退出前台状态后复用
  `onClose()` 这个唯一的窗口拆除与停服路径。
- `AIForegroundService.onTimeout(startId, fgsType)`：写入系统超时日志后无条件退出前台并停服。
  这里**不能**复用 `stopSelfIfIdle`：该方法在仍有唤醒词、外部 HTTP 或后台保活职责时会提前返回，
  那样就会真的触发 ANR。配额恢复后由各自的触发方重新拉起服务。

两处 `onTimeout` 都不做续命、降级或静默替代，超时如实进入日志，保持失败可见。

## 验证

- `assembleDebug` 通过，产物 `apps/android/build/outputs/apk/debug/app-debug.apk`。
- `:app:lintDebug` 结果见本轮 lint 记录。

## 未验收边界

状态 `verification_pending`。以下只能在 Android 15 / 16 真机上验收，构建期无法证伪：

- 第三方 `CropImageActivity` 与 `LatexView` 在强制 edge-to-edge 下的实际渲染
- View 体系 `elegantTextHeight` 变化对宿主主题与第三方 ActionBar 的排版影响
- `dataSync` 配额真实耗尽时两个 `onTimeout` 的实际行为与通知残留
- Android 16 JobScheduler 配额对下载任务调度时机的影响
