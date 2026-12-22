# Kiyori 开发任务索引

本页只提供开发入口与协作约定。每个专项的 `index.md` 是该专项状态、范围和验收证据的唯一入口；历史日志不再追加到本页。

## 最近整理

2026-12-22 [统一账号与智能体引擎融合专项](unified_accounts_and_engines/index.md)：
完成 Google、ChatGPT、DeepSeek 三项账号目录与加密凭据底座、Room 35 引擎执行四表、Rust/Kotlin ChatGPT 套餐受限 Responses 合同、独立 UID `:agent-runtime-contract` + `:codex-runtime` 模块、Codex App Server JSONL/恢复/受控四工具补丁审阅与 7 语种设置/对话 UI；真机 OAuth、GMS/DSH 现场与 Android arm64 Codex 二进制打包保持 `verification_pending`。

2026-12-11 [Scene 性能监控内置工具](scene_performance_monitor/index.md)：
原生工作台、设备与应用采样、目标图层帧时间、后台记录和悬浮窗融合；实现与验收状态由专项维护。

2026-12-10 [全项目架构整理、模块化权益底座、动效与文档优化](documentation_system_refinement/index.md#2026-12-10-全项目架构整理模块化权益与文档优化)
与 [Kiyori 账号、卡密和模型授权](kiyori_account_license/index.md)：
打通双端动态模块目录与 `/admin/plans` 可视化模块配置，建立 Android `capability/entitlement` 模块化权益与智能激活码组件，新增 `KiyoriMotion` 统一动效与减弱动效体系，清理 9 个已退役空包目录、修复弹窗合同测试、收口题库/语音 41 处手写圆角、补齐 7 语种全部缺失翻译（0 告警）并同步权威文档与双语 README。

2026-12-09 [系统 VPN](application_network_proxy/index.md#2026-12-09-系统-vpn-与工具箱入口)
与 [Kiyori 账号、卡密和模型授权](kiyori_account_license/index.md) 的开发及验收。

2026-11-27 [全项目深度优化与收口轮次](android_focus/index.md#2026-11-27-全项目深度优化与收口轮次)：
完成跨 Rust/JNI 瘦身与安全加固、Android 运行时 P0/P1 缺陷与并发/泄漏修复、9 组未使用依赖与区域资源裁剪（Debug APK 净减 **28.37 MiB**）、Material 3 暗色对比度/无障碍/多语言修正、6 项 CI 合约修复及权威文档同步，并通过 Rust/JNI、552 项 CI Python、619 项定向 Android JVM 单测与三项实包审计；真机与覆盖升级验收保持 `verification_pending`。

2026-11-25 [统一专业图片编辑器](image_editor/index.md)：
将工具箱“图片拼接、图片缩小、图片放大”完整合并为统一原生“图片编辑”（`toolbox.image_editor`），默认 `IMAGE` 组仅展示“图片生成、图片编辑”，迁移旧三工具偏好与兼容路由；实现非破坏版本化文档、统一坐标与单一 CPU 渲染计划、15 项非线性调色/曲线/HSL/10 套滤镜/画笔/形状/文字/马赛克/虚化/水印/图层/拼图/双向缩放/目标体积压缩/批量/AI 超分透明通道保护、本地原子草稿及内置图库与独立 `ACTION_EDIT` 入口；真机现场验收保持 `verification_pending`。

2026-11-25 [工具箱剪辑深度优化与专业化重构](media_studio_refinement/index.md)：
统一 `MediaRenderPlan` 时间轴/预览/导出真源，修复 F01–F26 全部导出滤镜图、时长、构图、持久化竞态与 AI 事务缺陷，
补齐双通道转场预览、视口虚拟化时间轴、关键帧、变速曲线、蒙版混合与侧链闪避，并通过 JVM 与宿主 FFmpeg 9.0.2 实际渲染回归；
真机编码、性能、触控与发热验收保持 `verification_pending`。

2026-11-23 [内置无障碍与可靠手机操作](builtin_accessibility/index.md)：
主 APK 源码内置服务，取消单独支持应用安装；节点、视觉、事件与完成证据共同验收。

2026-11-22 [Android 专注与 Flutter 多平台退役](android_focus/index.md)：
原生 Kotlin/Compose 与已有 Android Rust/JNI 持续维护；旧跨平台专项停止后续接管。
工具链、CI、文档与最终 APK 的本轮证据在新专项记录；后续深度维护包含退役缓存精确清理、
拍照边界修复、完整质量矩阵和候选提交交付。

2026-10-11 [全仓整理、遗留修复与交付](documentation_system_refinement/index.md#2026-10-11-全仓整理遗留修复与交付)：
审查并保留现有番剧、浏览器与播放器改动，修复检查发现的问题，完善双语 README、工作规则、
精简上下文与用户导航；缓存清理、最终验证及提交推送证据在专项维护。

2026-10-09 [Flutter/Dart/Rust 跨平台重构](kiyori_cross_platform_refactor/index.md)：
保留当时的方案、工具链、基础接入及验收证据；该路线已于 2026-11-22 退役，
后续开发进入上面的 Android 专项，不再执行原多平台接管计划。

2026-10-08 [架构、文档与开发状态深度审查](documentation_system_refinement/index.md#2026-10-08-架构文档与开发状态深度审查)：
核对主项目身份迁移后的架构与路径，修复媒体提交、测试/工具迁移遗漏及 README 双语和指南漂移，
闭合六条 GitHub 安全告警并提交推送。Flutter/备份清理审核和默认预览完成，实际删除受执行平台阻塞；
详细方案、本地验证与交付边界见专项。

2026-09-17 [环境、依赖与文档维护轮次](documentation_system_refinement/index.md#2026-09-17-优化轮次接续验收)：
接续依赖与工具链升级、npm 统一和 targetSdk 36 迁移，核对资源与翻译清理、重建可信 Lint 交集，
补齐 README 双语与构建文档；验证证据和设备、翻译审校、远端边界见专项。

2026-09-14 [全仓文档治理与排版完善](documentation_system_refinement/index.md#2026-09-14-全仓文档治理与排版完善)：
已完成专项命名与引用、README 修改说明、结构检查、长文导航及安装/Intent/授权/渲染纠错。
文档验证、Debug APK、候选树与新鲜克隆通过，主体已提交推送；完整证据和未验收边界见专项。

2026-09-12 [文档深度整理与全仓质量审查](documentation_system_refinement/index.md)本地维护与交付已完成：
整理现行入口与历史证据，修复运行时和验证缺陷，完成全仓测试/Lint、Debug APK 与候选树检查，
父仓和 libraries/terminal 已提交推送；设备、真实服务和远端 Actions 仍分别验收。

2026-09-06 [仓库结构与构建职责整理](kiyori_architecture_refactor/23_repository_structure_and_build_logic.md)
已完成：构建任务独立到 `buildSrc`，工具按职责归位，修复首启旧架构断言，完善目录与命名规则，并通过全量 Python 回归与 Debug APK 审计。

2026-09-06 [文档体系整理与开发入口优化](documentation_system_refinement/index.md)已完成：统一中文开发文档、压缩上下文、分离用户指南与详细契约、保留历史证据，并交付许可修复、验证结果与 Debug APK。其他专项的待验收状态保持原义。

## 按领域继续开发

| 领域 | 专项入口 | 关注点 |
| --- | --- | --- |
| 主项目身份 | [原生与 Flutter 身份迁移](main_identity_migration/index.md) | 主次定位、独立安装身份、路径、GitHub 与构建交付 |
| 双应用并存 | [Android 独立身份](android_coexistence/index.md) | 包名、终端、公共目录、服务与迁移验收 |
| 工程基线 | [正式开发准备](formal_development_readiness/index.md) | 五份准备清单、构建、设备和发行边界 |
| AI 控屏 | [双模式控屏与验收](ai_screen_control/index.md) | 主屏与小窗的动作可靠性、对话反馈和控制中心 |
| 工具箱 | [全部工具 UI 与功能完善](toolbox_refinement/index.md) | 紧凑 Material 设计、子页面审查、任务生命周期与功能修复 |
| 网页打包 | [WebToApp 内置](webtoapp_integration/index.md) | 固定上游工作台、独立进程与模板、统一主题及工作区导出 |
| 本地图片生成 | [多模型与设备适配](anima_local_generation/index.md) | MT6991 Harem / Neuron、MNN、骁龙 QNN / DiT、模型管理、统一创作与分阶段设备验收 |
| 图片生成重做 | [Nightmare Mobile 原样内置](nightmare_mobile_integration/index.md) | 固定原版 UI/功能、独立模块与进程、环境准备、原入口替换和逐项一致性验收 |
| 图片编辑 | [统一专业图片编辑器](image_editor/index.md) | 统一工具入口与迁移、非破坏文档/渲染真源、全套修图/拼图/批量/超分、草稿与多入口闭环 |
| 音乐 | [内置音乐播放器移植](music_player_migration/index.md) | 统一播放底座、网易云、多源、本地音乐与同步分阶段实施 |
| 番剧 | [Kazumi 番剧模块](kazumi_anime/index.md) | Bangumi 数据、Kazumi 规则、追番历史与原播放器/下载接入 |
| 图标与色彩 | [全软件图标配色](icon_color_refinement/index.md) | 图标/颜色/资源清单、全局对比度与状态色；保留布局和空点击入口 |
| 固定底栏 | [UI风格统一](ui_style_unification/index.md#2026-10-08-全软件固定底栏规范统一) | 全软件50dp高度、图文密度、整格点击与现场验收 |
| 运行性能 | [全页面运行性能优化](runtime_performance_refinement/index.md) | 大目录、启动、AI 渲染、浏览器与设置热路径 |
| 文件管理 | [内置文件管理器](mt_file_manager_replica/index.md) | 原创交互、可靠操作、存储与专业工具 |
| 文档 | [统一文档工作台](document_workbench/index.md) | 文本/代码编辑、阅读、AI 修订与办公衔接 |
| 阅读 | [内置 Legado MD3 阅读](legado_md3_reading/index.md) | 原版 MD3 界面和阅读能力、文档 TXT/EPUB 阅读交接 |
| 架构 | [全项目架构重构](kiyori_architecture_refactor/index.md) | 真实状态所有者、包方向和阶段验收 |
| 浏览器 | [产品能力收口](kiyori_browser_product_completion/index.md) | 搜索、广告、媒体与交互 |
| 窗口与设置返回 | [导航及会话恢复](kiyori_browser_navigation_and_session_restoration/index.md) | 历史、来源、Back 与恢复 |
| 网络 | [应用代理](application_network_proxy/index.md) | 路由、就绪、故障及真实网络 |
| AI 运行 | [中断恢复](ai_interrupted_turn_recovery/index.md) · [模型能力](unified_model_capability_and_resumable_execution/index.md) | 提交、取消、重放和工具闭合 |
| AI 协作 | [自主任务与项目](agent_task_and_project_workspace/index.md) | 任务计划、执行证据、项目关联和上下文 |
| AI 渲染 | [渲染可靠性](ai_chat_rendering_reliability/index.md) | Markdown、公式和工具内容边界 |
| AI 体验 | [对话全界面与交互优化](ai_chat_experience_refinement/index.md) | 输入、消息、历史、小窗、语音与可达子页 |
| 记忆与知识 | [记忆与知识库重构](memory_knowledge_refinement/index.md) | 分层阅读、整理、来源、检索与索引生命周期 |
| AI 配置 | [供应商与协议](api_provider_configuration_redesign/index.md) | 配置来源、请求编译与 UI |
| 扩展 | [内置脚本契约](kiyori_extension_script_brand_migration/index.md) · [Bilibili](bilibili_toolkit/index.md) · [Windows 工具包](windows_toolkit_refinement/index.md) | 品牌、宿主变量与远程连接 |
| 办公 | [办公文档套件](office_document_suite/index.md) | 多模态页图、原生对象、增量编辑与放映验收 |
| 账号 | [账号中心重设计](account_center_redesign/index.md) · [DeepSeek 账号登录](deepseek_account_login/index.md) · [统一账号与智能体引擎](unified_accounts_and_engines/index.md) | 我的账号信息架构、统一卡片、原 owner、三项新连接与双引擎融合边界 |
| 搜索 | [OpenAI 搜索](openai_hosted_web_search/index.md) · [DeepSeek 官方搜索](deepseek_web_search/index.md) | 独立工具配置、证据与请求边界 |
| 终端 | [代码运行与环境](code_runner_terminal_toolchain/index.md) · [Ubuntu rootfs](kiyori_ubuntu_26_rootfs_upgrade/index.md) · [第 3 轮工具链缺陷修复](toolchain_r3_fixes/index.md) | PTY、工具链、安装和设备执行 |
| 平台 | [Shizuku 与日志](kiyori_shizuku_privileged_execution_and_log_migration/index.md) | 权限、执行身份和诊断 |
| 媒体 | [工具箱剪辑优化](media_studio_refinement/index.md) · [FFmpeg 运行时](ffmpeg_runtime_completion/index.md) · [native 与 16 KB](android_toolchain_16kb_native/index.md) | 统一渲染计划、双通道预览、虚拟化时间轴、专业剪辑与打包 |

完整专项见 [专项目录](catalog.md)。上表是阅读路径，不代表这些专项已经完成或正在由本轮修改。

## 证据与状态

语音工具当前专项：[语音转文字工作台重做](speech_transcription_rework/index.md)，覆盖工具箱、设置与在线转写同一配置闭环。

| 状态 | 含义 |
| --- | --- |
| 待实施 / planned | 方案已记录，尚无实现证据 |
| 进行中 / in_progress | 当前范围仍有未完成工作 |
| 部分完成 / partial | 已交付部分成果，剩余范围明确记录 |
| 待验证 / verification_pending | 实现或本地验证已具备，仍缺必要设备、远端或用户验收 |
| 已完成 / completed | 本次范围和所需验收全部满足 |
| 受阻 / blocked | 无法继续的依赖、原因与最短下一步已记录 |

旧任务中的 `DONE`、`complete` 等历史标记保留原义。检查框只表示对应条目，不会自动覆盖专项的设备或发行状态。

## 新增与恢复任务

1. 先查找现有专项，避免同一目标出现多个状态源。
2. 在专项 index 中记录目标、范围、非目标、依赖、风险、计划和验收。
3. 分阶段更新当前事实与证据；把长期契约同步到 [正式文档](../doc-src/README.md)。
4. 历史结果标明日期及提交或产物，不把旧 APK 哈希和测试数量复制成当前结果。
5. 结束时明确已交付、待验收和下一步。不要把全部源码、日志、一次性提示词或工作区恢复数据写入正式文档。

## 历史查询

旧总索引逐节保存在 [历史记录](history/README.md)，原计划、检查结果和未完成验收仍可追溯。历史内容用于理解当时决策，恢复前重新核对源码、Git 和设备状态。

文档命名、分层与验证方式见 [文档维护规范](../doc-src/documentation_guide.md)。
