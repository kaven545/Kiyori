# 性能监控内置工作台架构与规范（2026-12-11）

## 关键事实与边界

1. **入口与所有权**：
   - 工具箱稳定 ID 沿用 `toolbox.runtime_performance`（展示名「性能监控」，归属 `ToolboxCategory.DEVICE`），经 `PerformanceMonitorLauncher` 交接同 APK 非导出 `PerformanceMonitorActivity`。
   - `PerformanceMonitor` 是主进程唯一采样、状态与记录 owner；前端预览（attach/detach）、后台记录与独立悬浮监控窗共享同一 `StateFlow<MonitorState>`，绝不创建第二套探针或独立 Root/Shizuku 通道（统一走 `AndroidShellExecutor.executePrivilegedShellCommand` 与既有 `ShizukuAuthorizer`/`RootAuthorizer`）。
   - `PerformanceMonitorService` 声明 `specialUse`、`START_NOT_STICKY`，当后台记录或悬浮窗任一开启时保持存活，两项租约均释放后自动退出并封口记录。

2. **数据口径与只读边界**：
   - 上游参考锁定 `helloklf/vtools@cfd05478b322ba91c315555b56fea95865efec4d`（`libraries/scene/upstream.json` + `apps/android/src/main/assets/licenses/scene-GPL-3.0.txt`），由 `tools/scene/integration.py audit --apk` 核验。
   - 仅移植只读采集与解析，绝不引入调频/温控写入；不可读节点一律保留 `null` 与原因，绝不填零或用屏幕刷新率冒充 FPS。
   - 支持 `SurfaceFlinger --latency`（显式图层）与 `dumpsys gfxinfo <pkg> framestats` 双帧率引擎，以及多厂商 GPU（Adreno/Mali/Dimensity GED/Exynos）、CPU 集群拓扑、`/proc/meminfo` 与热区传感器归一化。

3. **UI 与组件合同**：
   - 位于 `com.kiyori.feature.toolbox.screens.performance` 的文件受 `package-ownership.toml` 中 `kiyori-performance-workbench` 约束，禁止导入 `com.kiyori.app.ai`、`com.kiyori.data` 或 `com.kiyori.ui.common`（剪贴板用 Compose `LocalClipboard`）。
   - 全页弹窗与输入框严格遵守 `KiyoriDialogAndFieldContractTest`（仅用 `KiyoriAlertDialog`/`KiyoriConfirmDialog`/`KiyoriTextInputDialog`/`KiyoriSearchField`），严禁直接调用 Material `AlertDialog` 或 `OutlinedTextField`。

## 适用场景

后续迭代性能监控采样引擎、悬浮窗 HUD、记录分析器或进行真机验收时遵循以上架构与所有权约束。
