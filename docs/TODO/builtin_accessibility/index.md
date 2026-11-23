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
