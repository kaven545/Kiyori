---
status: verification_pending
---

# 内置无障碍与可靠手机操作

本专项由 2026-11-23 用户授权实施、验证并提交推送到 `origin/main`。起点为
`812ceb37f1f59fb2b151c7dd0b61dea819cc0f6f`，工作区干净。此处是本任务阶段与证据的唯一入口。

## 目标与边界

- 主 APK 源码内置无障碍服务，用户不再安装支持 APK；启用仍由 Android 系统和用户决定。
- 保留既有工具 ID、应用数据、主屏幕与高级虚拟屏幕的权限边界。
- 节点引用具有快照代际，节点动作与显式坐标手势分别执行，不静默切换后端。
- 接通事件、手势完成和失败结果；手机 agent 使用结构与视觉观察，并单独检查完成证据。
- 复用现有执行与授权 owner，不改变 Shizuku、Root、模型配置、数据库或产品版本。
- 不安装、操作设备，不发布或更新远端附件；真机交互与覆盖升级保留 `verification_pending`。

## 方案与取舍

主进程内置 `KiyoriAccessibilityService`，系统持有生命周期；`UIHierarchyManager` 只消费
当前已连接服务。服务不暴露自定义跨应用命令 Binder，系统绑定入口受
`BIND_ACCESSIBILITY_SERVICE` 保护。不新增 `:automation` 进程：当前操作消费者都在主进程，
独立进程需要额外 IPC、取消与初始化合同，收益尚无现场证据。

旧 `com.ai.assistance.operit.provider` 仅作为迁移检测输入。新服务启用前要求用户停用旧服务，
避免两个服务争用；不自动卸载、变更授权或读取其私有数据。原跨应用 AIDL、绑定状态机、安装器
和 APK 资产随消费者迁移完整退役，不修改其他仍有效 AIDL/JNI。

服务对页面采集和动作建立统一生命周期、序列化及有界等待。节点句柄随连接、窗口或内容变化
失效，执行前检查窗口、有效期和节点状态；截图与节点采集跨事件时标记不一致。
截图仅用系统公开 API，Android 11 以下明确返回无障碍截图不支持，不静默改用其他授权通道。
受保护窗口不绕过。所有动作成功只表示 API/手势完成，业务目标由额外证据检查判断。

收尾调用链复核发现，系统授权不会选择 `ACCESSIBILITY` 执行偏好，且 UI 工具注册缓存了
注册时的控制器。权限页现增加用户明确选择内置无障碍/标准模式的入口，沿用原偏好 owner；
无障碍选用前检查实际就绪，原偏好不自动迁移。UI 注册改为每次调用解析当前偏好，一次 agent
运行仍固定其本次控制器。该接线已纳入最终71项 JVM 回归与实际 APK 核验。

## 阶段计划

| 阶段 | 状态 | 交付与验收 |
| --- | --- | --- |
| P1 深度分析 | completed | 已核对服务、首启、工具、agent、检查器和导出消费者；确定主进程内置与旧服务停用迁移 |
| P2 内置与迁移 | locally_verified | 服务/配置、唯一入口、节点与手势、截图、事件已落地；安装器和跨应用绑定退役，本地回归与打包核验通过 |
| P3 Agent 可靠性 | locally_verified | 结构/视觉观察、失效检测、事件同步、独立完成核验、取消与接管、严格动作解析通过定向回归；真实成功率待设备验收 |
| P4 文档与验证 | locally_verified | Python 174项、JVM 71项、架构检查、串行 Debug 构建及实际 APK 审计通过；设备项目待验证 |
| P5 提交推送 | Git 记录 | 本轮精确76路径交付，候选提交与远端 ref 为 Git 事实；交付后的实际提交、克隆检查和推送证据见任务日记及交付报告，不在候选树预写成功 |

## 风险与回滚

OEM 无障碍启用、Android 13+ 受限设置、服务恢复、节点缺失及截图能力均需真机验收。
模型独立检查只证明其对当前屏幕证据的判断，不能证明不可见的远端业务事实。
Google Play 对自主无障碍自动化的分发限制单独评估，不以打包方式规避。
源码通过起点和精确差异恢复；已推送后用正常修复或 revert 提交，不重写历史。

## 验证记录

2026-11-23 本地验证：

- `.venv/Scripts/python.exe -B -m unittest` 的内置服务、导出、正式准备、架构与 APK 审计检查器共174项通过。
- `:app:testDebugUnitTest` 定向执行 `com.kiyori.platform.accessibility.*`、`com.kiyori.runtime.tools.agent.PhoneAgent*Test`、`com.kiyori.integration.ai.onboarding.*`，10个测试类共71项，失败/错误/跳过均为0。
- `check_architecture_boundaries.py --require-main --json` 返回 `phase=m03`、`errors=[]`。
- `:app:assembleDebug --no-daemon --console=plain` 成功；实际包为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，695637384字节，位于标准 `build/android/app/outputs/apk/debug/app-debug.apk`。
- APK SHA-256：`f4b546a8490287ee4c7af65d89b8d22cc93ff98eb596384fc44f6ccb7c80c03b`。
- `audit_android.py` 以独立 `signingReport` 的证书指纹为锚，实际签名、ZIP/ELF 16 KB 对齐、服务 DEX、系统绑定权限、引用的 XML 能力配置及旧资产/绑定类缺席均通过。Desktop 资产仍保留。
- README 中英文修改段落在1280px和390px下本地渲染均无横向溢出；文档结构和最终候选树检查使用本轮起点 SHA。

关键验证日志保存在本地 `work/builtin-accessibility-{python-delivery,jvm-delivery,build}.log`、
`work/builtin-accessibility-architecture-delivery.json`、`work/builtin-accessibility-apk-audit.json`，不进入提交。
首次实际 APK 审计揭示 `aapt` 的资源引用输出为 `@0x…`，检查器已同时严格支持该写法及
`TYPE_REFERENCE`，并补测错误资源 ID 和错误类型；重跑审计通过。
编译仅有弃用项等警告，构建与测试未发现失败；未运行无关全量测试、Lint 或 Release 构建。

待获授权设备验收：旧服务停用与系统启用、显式执行模式切换、覆盖升级、断连恢复、
横竖屏与键盘、真实应用节点/坐标动作、用户干预、截图限制及完成判定效果。构建不代替设备验收。

## README 变更说明

- 目标读者：安装 Kiyori 并配置手机操作能力的用户。
- 变更理由：取消单独支持应用安装，原安装限制与首次配置提示需纠正。
- 权威来源：本轮服务 Manifest、权限目录、安装合同及内置无障碍正式合同。
- 排版验证：本轮起点的文档检查615文件、0问题；两份 README 已在1280px与390px宽度本地渲染并检查修改段落，均无横向溢出。外部图片未加载；不把本地预览视为 GitHub 平台完整渲染验收。
- 双语核对：中英文均已明确内置服务、无需安装支持应用、停用旧服务、启用 Kiyori 服务并在权限管理选择内置无障碍模式；历史 Desktop 和数据备份限制保留。

## 真实 Agent 观察链修复（2026-11-23）

本轮基线 `ac8ba440f18a660d8f5466c96679d7f1731fb7f0`，起点工作区干净；用户报告
无障碍模式截图误走 shell、子代理第一步无法观察、启动后仍读到自身窗口及参数/断线问题。
本轮目标是修复真实脚本包到宿主的完整调用链，不切换用户执行偏好、不操作设备、不以
业务深链替代通用操作能力。保持工具 ID、返回字段、版本和其他权限后端契约。

| 阶段 | 状态 | 交付与验收 |
| --- | --- | --- |
| R1 调用链定位 | completed | 已追踪脚本包 → JS bridge → 注册器 → 执行器 → 服务 → 模型观察/重连，对照现场错误 |
| R2 入口与观察修复 | locally_verified | 统一截图入口；主屏目标启动；默认显示应用窗口选择、启动确认；失效保护与观察诊断通过定向回归 |
| R3 参数与错误语义 | locally_verified | 脚本及宿主数值验证一致；图片注册失败不包装成功；流在正常完成/应用修订后解析，边界回归通过 |
| R4 验证与交付 | locally_verified | 脚本12项、JVM97项、Python126项及架构检查通过；串行Debug与实际APK审计通过；提交/克隆/远端证据由Git与任务日记记录 |

风险：OEM 后台启动限制、第三方窗口/截图能力和动态页面需真机复测；本地通过仅关闭代码
与打包验收。回滚使用正常修复/revert 提交，不改变设备数据或历史。现场保持 `verification_pending`。

已确认的根因：基础脚本直接调用 shell；子代理在页面未安静时提前返回、在截图前采集节点；
主屏 `target_app` 受 Shower 条件误限；标准 Intent 返回只表示请求提交；活动根窗口可能属于
自有浮层或旧焦点；窗口事件类名被误标为 Activity。原先 Bitmap 路径还依赖公共存储中转。

脚本源码、编译后的扩展 JS 与 APK 生产资产同步，只更新两个 UI 包；回归同时执行源码与生产
资产。CI 已接入脚本回归。实际 APK 将逐字节核对这两个包，避免修复仅停留在开发源码。
网络断线本身缺少现场请求跟踪，不能宣称已修复；本轮验证已存在的断流不提交残留动作与修订回滚边界。

本轮最终本地验证（2026-11-23）：

- `tsc -p extensions/tsconfig.json --pretty false` 通过；`node --test tools/example_packages/plugin_execution.test.mjs` 12项通过，覆盖源码及实际生产资产。
- `:app:testDebugUnitTest` 定向执行无障碍、PhoneAgent、首启、流修订和Provider重试回滚，15类97项，失败/错误/跳过均为0。
- 内置服务与APK审计检查器8项、架构检查器118项通过；完整架构检查 `phase=m03`、`errors=[]`。
- 文档检查615文件、0问题；正式准备检查通过。最终候选提交的新鲜克隆结果及远端确认保存在任务日记。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 通过；实际APK为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，695637384字节。
- APK SHA-256：`e3094d6a1eb70c73b626cdf2d006d939209ab2fac0c3f9da68123f3729bab6a5`。
- 独立 `signingReport` 证书锚的签名、ZIP/ELF 16KB对齐、内置服务能力及旧绑定缺席审计通过；两个UI脚本与编译扩展逐字节一致，新增观察/启动/参数/坐标保护代码已在DEX中核实。

本轮日志位于本地 `work/agent-observation-*`，不进入提交。早期回归发现测试桩嵌套调用错误及
缺少导入，已纠正；最终结果以上述完整重跑为准。未执行设备安装、模式切换或实际应用操作，
不将本地97项或构建结果视为真实任务成功率。第三方应用启动/读树、动画页面、OEM截图、
用户干预及网络断线复现继续保持 `verification_pending`。
