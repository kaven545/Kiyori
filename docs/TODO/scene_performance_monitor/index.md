---
status: verification_pending
---

# Scene 性能监控内置工具

## 目标与范围

将 Scene 的设备监控经验与 Kiyori 原生工具体系深度融合，提供同 APK、非导出企业级独立工作台，
沿用工具稳定 ID `toolbox.runtime_performance`、宿主 Material 设计系统及既有 Root/Shizuku 权限 owner。
参考阅读和应用工坊的来源记录、统一外观、独立工作台与来源返回，不复制第二套应用壳。
不引入调频、温控写入、自动调度、独立账号、更新器或第二套授权栈。

## 方案与阶段

1. 来源：锁定 `helloklf/vtools@cfd05478b322ba91c315555b56fea95865efec4d`，保留所参考文件、摘要和 GPL 许可。
2. 数据：单一监控会话 owner（`PerformanceMonitor`），显式区分普通读取与已授权特权读取；支持多厂商 GPU（Adreno/Mali/GED/Exynos）、CPU 集群拓扑与频率、`/proc/meminfo`、热区传感器、电池功耗、全机网络速率、前台自动识别及 `SurfaceFlinger --latency` / `GfxInfo framestats` 双帧率引擎。
3. 生命周期：前台预览离开停止；后台记录与悬浮窗均支持独立开启并由非导出 `specialUse` 前台服务托管，支持极简条/精简卡片/专业仪表盘三档 HUD、边缘吸附与触摸穿透锁定。
4. 工作台：概览、帧率、记录、诊断四大分区；提供 240° 仪表盘、交互式拖拽探针曲线、CPU 集群核心矩阵、内存细分条、帧时间分布直方图、热区网格、会话备注/搜索、全屏时间轴回放分析器、CSV 导出与 Markdown 报告复制；保留原 `RuntimePerformanceScreen` 诊断页。
5. 验证：解析及状态边界定向 JVM 测试、`KiyoriDialogAndFieldContractTest`、来源核验、文档检查，串行 Debug 构建及实际 APK 审计。

## 关键约束与风险

- 权限拒绝、节点不可读、目标退出和帧数据不支持必须可见，不用零值或刷新率伪装成功。
- 不移植旧 `service call SurfaceFlinger 1013`；原生 GPU/CPU/热区节点及游戏图层依然需要 OEM 真机验收。
- 后台记录与悬浮窗服务声明 `specialUse`，仅由用户在前台开启；无开机自启、自动恢复记录或唤醒锁。
- 记录保存在应用私有目录，导出由用户选择目标；进程终止留下的未完成文件显示为中断记录。
- 基线 `main@128b1e80885ee52c30ded9cb11c2ddd6a65390d4`。

## 验收与证据

- [x] 企业级原生工作台、交互式图表、多档悬浮窗及全部入口接通。
- [x] 单一采样、双帧率引擎、多厂商只读解析、明确错误、停止与导出闭环（源码与 JVM 层）。
- [x] 来源、GPL 许可与权威文档同步。
- [x] 43 项定向测试（含 UI 弹窗/输入框合同测试）、文档检查和 Debug APK 核验。
- [ ] 真机：目标 CPU/GPU/热区节点、游戏图层与帧时间、后台记录、悬浮窗三档样式与穿透锁、主题/字号、返回/旋转。

## 2026-12-11 企业级重构与本地验证

- 完成性能监控彻底重构：`PerformanceModels.kt`、`SceneMetricParser.kt`、`PerformanceProbe.kt`、`PerformanceMonitor.kt`、`PerformanceRecords.kt`、`PerformanceMonitorThemeTokens.kt`、`PerformanceCharts.kt`、`MonitorOverviewTab.kt`、`MonitorAppGameTab.kt`、`MonitorRecordsTab.kt`、`PerformanceMonitorScreen.kt`、`PerformanceMonitorService.kt`。
- 界面全面遵循 Kiyori Material 设计系统与 `KiyoriDialogAndFieldContractTest`（全量使用 `KiyoriAlertDialog`/`KiyoriConfirmDialog`/`KiyoriTextInputDialog`/`KiyoriSearchField` 与 `KiyoriUiShapes`/`KiyoriSemanticTone` 令牌），修复了初版直接调用 `OutlinedTextField` 的合同违规。
- 精简顶栏与常驻控制带，消除重复表单冗余；悬浮窗支持独立于记录开启（极简条/精简卡片/专业仪表盘 + 不透明度 + 边缘吸附 + 通知栏解锁穿透锁）。
- 定向 JVM 与 UI 合同测试 **43 项通过，0 失败/错误/跳过**：Scene 解析与多厂商/双帧率/热区/集群 11、记录封口/恢复/重命名/时间轴/报告 5、原诊断 2、工具目录 18、开源许可 4、`KiyoriDialogAndFieldContractTest` 3；本轮新增 Kotlin 代码 0 编译告警。
- `tools/scene/integration.py audit --apk build/android/app/outputs/apk/debug/app-debug.apk`：5 份固定输入、7 个实际 DEX 类定义和随包 GPL 许可通过。
- `check_formal_readiness.py --repository . --require-main`：通过。
- `check_documentation.py --repository . --base 128b1e80885ee52c30ded9cb11c2ddd6a65390d4`：633 份文档，0 问题。
- 架构所有权边界检查（`package-ownership.toml`）：本轮监控路径、launcher、相关引用及原诊断继承边错误为 **0**（全仓既有 446 条非本轮引入的漂移保持未动）。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：通过；单 Launcher、脚本代理与播放器运行时打包合同通过。
- 实包：`build/android/app/outputs/apk/debug/app-debug.apk`，`com.kiyori / 0.1.0 / 1`，`701870924` 字节，native 模式。
- APK SHA-256：`999101af28ade9474a32a97c002857df303c64f440a7e5fee1a5d6badbf51548`。

### 剩余验收

设备验收保持 `verification_pending`：未安装、未操作设备，未实测 OEM 节点、目标游戏图层、
帧时间准确性、采集开销、后台存活、悬浮窗三档样式与穿透锁、主题/字号/旋转及通知停止。
下一步在目标 ARM64 设备验证上述清单；Debug 构建与静态/JVM 证据不替代现场结果。
