# 性能监控内置合同

使用流程见[性能监控指南](../../user-guide/performance_monitor.md)。

## 来源与产品范围

性能监控参考 `helloklf/vtools@cfd05478b322ba91c315555b56fea95865efec4d` 的 Scene
5.0.0 Alpha。`libraries/scene/upstream.json` 锁定 CPU、GPU、FPS 参考文件及 GPL-3.0
许可的原始字节与 SHA-256，`tools/scene/integration.py audit` 离线核验；可用 `--apk <路径>`
继续核对实际 DEX 类定义及随包 GPL 许可。
旧 UI、独立授权、Root Shell、固定 Binder 调用号、调频和温控写入不进入运行时。
Kiyori 的解析器和探针按现行权限、取消、单位和缺测语义重新适配，来源归属保留于开源协议。

工具稳定 ID 沿用 `toolbox.runtime_performance`，显示名为「性能监控」，默认设备管理组。
已有收藏、快捷工具和用户用途分组仍按同一 ID 消费。工具箱、AI 抽屉、负一屏和旧导航路由
交接同 APK、非导出的 `PerformanceMonitorActivity`，返回原来源；不注册第二 Launcher。
工作台遵循 Kiyori Material 设计系统，提供「概览」「帧率」「记录」「诊断」四个主分区；
诊断保留原 `RuntimePerformanceScreen` 的主进程资源与 UID 流量口径。

## 所有权、权限与生命周期

`PerformanceMonitor` 是主进程唯一设备监控采样和记录 owner。Activity 在 STARTED 时租用
预览，离开后释放；后台记录或悬浮监控窗任一有效时继续采样。界面与悬浮窗只消费同一不可变状态，
不创建第二次探测。用户偏好（采样周期、悬浮窗样式/不透明度/显示项/边缘吸附）私保存在
`noBackupFilesDir/performance-monitor/prefs.json`。
状态控制串行；切换对象、模式或间隔前取消并等待上一采样结束，重新建立差分和帧时间基线。
暂停不伪造连续数据，趋势按实际采样时刻保留间断，CSV 保留实际时间。

默认普通读取，不自动请求 Root。用户显式切换特权采集后，只调用既有
`AndroidShellExecutor.executePrivilegedShellCommand`；授权按钮委托现有 Shizuku/Root owner。
它不创建 Ubuntu、su 或新的 Shizuku 会话。拒绝或失败保持可见并停止，不自动切换模式或替换数据。
批量读取由系统 `timeout` 限制为 6 秒，SurfaceFlinger/gfxinfo 自身限制为 2 秒，协程读取上限为 8 秒；
读取超时作为失败保留，父生命周期取消仍按取消处理，不把服务留在无采样的记录状态。
缺少某项节点不使其他独立设备指标消失；该项显示来源与不可读原因，不显示假零值。

用户在前台点击「开始记录」或开启「悬浮窗」时启动非导出的 `specialUse` 前台服务。
悬浮窗支持独立于记录开启（极简条、精简卡片、专业仪表盘三档样式，支持不透明度、边缘吸附、
触摸穿透锁定以及悬浮窗内直接启停记录）。通知提供打开、启停记录、锁定/解锁悬浮窗和关闭服务。
悬浮窗复用宿主既有浮窗主题投影，不调用依赖 Activity Window 的根主题副作用。
撤销悬浮窗授权关闭窗口并提示，若正在记录则继续保持记录；两项租约均关闭后服务退出并封口文件。
服务为 `START_NOT_STICKY`，不开机启动、不自动重启记录、不申请唤醒锁。休眠可能导致缺测。

## 数据口径

| 指标 | 来源与限制 |
| --- | --- |
| 整机/各核 CPU | `/proc/stat` 相邻计数；只汇总前八项，guest 不重复计算，idle+iowait 作为空闲；整机归一化到所有逻辑核容量 |
| 各核频率与集群 | `cpuN/cpufreq/{scaling_cur_freq,cpuinfo_max_freq,scaling_governor,related_cpus}` 与 `online`；静态拓扑首次缓存，离线或不可读显示缺测 |
| GPU | Scene 参考的 Adreno kgsl / Mali devfreq / MediaTek GED & gpufreqv2 / Exynos 只读路径；按来源显式归一化 Hz/kHz/MHz 与百分比；不修改节点 |
| 内存与交换空间 | 优先 `/proc/meminfo`（总/已用/可用/Cached/Buffers/Swap），不可读时回退 ActivityManager 设备已用/总内存 |
| 热区传感器 | `/sys/class/thermal/thermal_zone*` 首次发现并按 SoC/CPU/GPU/电池/机身/电源分类，自动归一化毫摄氏度并过滤哨兵值 |
| 电池与功耗 | BatteryManager 电量、状态、健康度、温度、电流及广播电压；功率为电池端 V×I，正充电负放电，不表示 CPU 温度或墙上整机功耗 |
| 整机网络吞吐 | `TrafficStats.getTotalRxBytes/TxBytes` 相邻采样差分速率 |
| 目标进程 | 明确包名或前台自动识别的同名主进程 `/proc/<pid>/stat` 与 `status`（VmRSS、Threads）；PID+starttime 验证身份；100% CPU 为一个逻辑核；不含 `:remote` 子进程，RSS 不是 PSS |
| 帧率与帧时间 | 支持双通道：`SurfaceFlinger --latency`（用户选定呈现图层 actualPresentTime，处理 127 帧缓冲覆盖）与 `dumpsys gfxinfo <pkg> framestats`（HWUI `PROFILEDATA` 增量解析）；不使用刷新率充当目标 FPS |
| 流畅度与分布 | 对实际捕获的正有限帧时间排序，计算平均 FPS、P50/P90/P95/P99、1% Low、0.1% Low、最长帧、卡顿帧（>16.67ms / >50ms）、稳帧指数（0–100）及 6 档直方图 |

## 记录与导出

记录位于 `noBackupFilesDir/performance-monitor/records`，不自动上传或进入备份。
JSONL schema 1 首行为固定配置（含可选设备型号与帧源），其后为样本、时间戳、指标来源、缺测原因、各核数据与原始帧时间。
旁车 `record-index.json` 仅缓存用户备注标题与封口摘要（加速列表展示），损坏不影响 JSONL 读取。
预览保留最近 180 点；采样可选 0.5 / 1 / 2 / 5 秒；单条最多 3600 样本，创建记录前检查 2000 文件 / 512 MiB 总容量上限。
读取上限为单文件 64 MiB / 3600 行，详情最多分析 100 万个帧时间。

写入使用 UUID 身份及 `.pending`，逐点 flush，结束时 fsync 后同文件系统原子改名为 `.jsonl`。
已追加的点在暂停前完成计数。第 3600 点、采样异常、手动停止和服务释放共用封口结果。
仅在同步、关流和改名均成功后提示自动保存。停止原因与封口失败同时显示，
缺少写入器不推断为保存成功。重复释放未持有写入器的租约不清除先前的中断提示。
异常退出保留 `.pending` 并标为中断；只容忍中断文件最后一行不完整，中部损坏明确失败。
记录期间不可更换配置、分析、导出或删除当前文件；删除单条需要确认。
支持 SAF 导出 CSV（包含空单元格、缺测原因与原始帧时间）以及复制 Markdown 性能分析摘要报告。

## 验证边界

JVM 测试覆盖 CPU 差分、进程身份、SurfaceFlinger 与 GfxInfo 帧时间解析、多厂商 GPU 归一化、
热区分类、`/proc/meminfo`、CPU 集群分组、前台包名识别、直方图与稳帧指数、Shell 参数边界、
记录封口/恢复/重命名/时间轴与报告导出，以及 Kiyori 弹窗/输入框组件合同。来源审计验证原始输入；
Debug 构建与实包核验验证接线和产物。
这些不替代 OEM 节点权限、游戏图层匹配、真实帧数据、监控自身开销、后台与悬浮窗、
主题/大字体、旋转、返回及通知停止的真机验收。现场状态见[专项计划](../../TODO/scene_performance_monitor/index.md)。
