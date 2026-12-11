# 性能优化、模块生命周期加固与首包瘦身规范（2026-12-11）

## 关键事实与架构约束

1. **按需离线模型交付（Sherpa NCNN STT，实减 ~125.6 MiB 首包）**：
   - `SherpaSttModels`（`com.kiyori.runtime.api.speech`）是本地 Sherpa NCNN 流式模型（`sherpa-ncnn-streaming-zipformer-bilingual-zh-en-2023-02-13`，7 文件、精确 `141,346,210` 字节）的唯一按需交付与生命周期所有者。
   - 支持显式用户选择的 `HF-Mirror` / `HuggingFace` Range 断点续传、逐文件 SHA-256 校验、原子发布、SAF 离线归档/多文件导入与运行租约（`acquireLease()`），已有用户磁盘已解包模型直接识别就绪，绝不静默切换云端 STT。
   - `apps/android/build.gradle.kts` 通过 `androidResources.ignoreAssetsPattern` 默认排除该模型目录，避免本地 gitignored 缓存再次误打入 APK；如需定制离线全量包可显式传 `-Pkiyori.bundleSherpaSttModel=true`。
   - 发布前若出现增量打包遗留的 ZIP 空闲区（曾观测 ~23.98 MiB），清理 `build/android/app/outputs/apk/<variant>` 与 `intermediates/apk/<variant>` 后重新打包可完全归零（实测 Debug APK 由 `669.356 MiB` 降至 `520.912 MiB`，`GAPS = 0`）。

2. **关键生命周期与并发边界（D01–D06）**：
   - `PerformanceMonitor` 使用服务代际 token（`registerServiceSession` / `releaseServiceSession`）在 `PerformanceMonitorService.onDestroy` 完整撤销 `recording` 与 `overlay` 租约而不误伤前台预览或快速重建的新服务；偏好写盘改由单写入者 `Channel.CONFLATED` + 唯一临时文件 + `fd.sync()` + 原子替换完成。
   - `UIDebuggerService` 在 `onDestroy` 显式调用单例 `UIDebuggerViewModel.onServiceStopped(owner)` 释放服务闭包引用并幂等停止后台 `dumpsys`/无障碍监听，同时追踪 `bindRequested` 防止未连接即退出时泄漏 `ServiceConnection`。
   - `TtsRelayViewModel` 试听播放移至 `Dispatchers.IO` 准备，分离 `stop()`/`release()` 异常捕获，持有 `activePreviewFile` 并在离页/切页/`ON_STOP`/取消/替换时由 `stopPreview()` 统一释放播放器与删除缓存文件，不影响系统 TTS 或 HTTP 中转服务。
   - `QuestionBankVectorIndex.searchSemantic` 在读锁与 1 MiB 分块点积循环内协作检查 `ensureActive()`；`SqlViewerViewModel` 使用 `SimpleSQLiteQuery` + `android.os.CancellationSignal` 支持中断长查询与安全大 BLOB 提示，UI 顶栏提供「取消查询」按钮。

3. **高频性能热点与内存治理**：
   - `KiyoriLogger` 采用入队前截断 + 有界批量队列（上限 2,048 条，优先保留 WARN/ERROR 并记录低优丢弃计数）合并单次跨进程锁落盘；`LogcatViewModel` 预览直接调用 `AppLogger.readApplicationLogTail` / `readExtensionLogTail` 零拷贝读取 128 KiB 尾部，消除每 2 秒复制整份日志。
   - `ImagePoolManager` 与 `MediaPoolManager` 取消冷启动全量磁盘预加载，新增 RAM 字节预算（24 MiB / 32 MiB）与仅释放内存保留磁盘的 `trimMemory()`，并接入 `KiyoriApplication.onTrimMemory`/`onLowMemory`。
   - `MemoryViewModel` 增加 `setScreenVisible` 并在 `MemoryScreen` 绑定可见性，隐藏或切走空间时仅标记脏位、返回可见后合并刷新。
   - `ImageRenderEngine.applyEdgePreservingDenoise` 改为 64 行条带滑窗 + 原始上边界行缓存 + 精确指数查表，在像素等价前提下大幅削减 32 MP 峰值内存与 CPU 耗时。
   - `BrowserDownloadSupport` 对 `publishTaskSnapshots` 实施 250ms 节流（状态终态/事件立即发布）；`UserPreferencesManager` 维护同 owner 已确认语言缓存投影减少冷启动阻塞。

## 适用场景

后续继续推进第二批按需资源（如 `apktool.toolpkg`、`windows.zip`、R8 正式收缩与 Responses 增量事务）或排查相关模块性能/生命周期回归时遵循以上约束。
