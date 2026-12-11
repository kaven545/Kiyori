# 运行时契约索引

这里承接原 CONTEXT 中需要按领域查阅的稳定行为。根 [CONTEXT](../../../CONTEXT.md) 只保留高频不变量；本目录说明边界和关键符号，正式架构继续负责详细设计，专项 TODO 负责执行状态。

## 按任务选择

| 任务涉及 | 先读 | 继续阅读 |
| --- | --- | --- |
| 设备/应用性能、图层帧时间、监控记录与悬浮窗 | [性能监控](performance_monitor.md) | [Scene 内置专项](../../TODO/scene_performance_monitor/index.md) |
| Android Rust/JNI、流提交、工具协调与算法 | [Android Rust 边界](android_rust_runtime_boundary.md) | [Android 专注决策](../decisions/0009_android_focus_and_flutter_retirement.md) |
| 首页、首启、抽屉、设置、Back、主题 | [应用壳与导航](product_shell.md) | [产品壳架构](../architecture/kiyori_product_shell_and_navigation.md) |
| GitHub 登录、账号验证、切换、加密凭据与回调 | [GitHub 账号](github_account.md) | [设置专项](../../TODO/kiyori_settings_information_architecture/index.md) |
| Kiyori 账号、设备和卡密、离线票据与模型工具授权 | [Kiyori 账号与权益](kiyori_account.md) | [账号授权专项](../../TODO/kiyori_account_license/index.md) |
| 哔哩哔哩扫码、Cookie、浏览器账号导入 | [产品账号](bilibili_account.md) | [账号与工具包专项](../../TODO/bilibili_toolkit/index.md) |
| 哔哩番剧、搜索、索引、选集播放 | [哔哩番剧](bilibili_bangumi.md) | [播放器架构](../dev-core/PLAYER_ARCHITECTURE.md) |
| 哔哩哔哩五栏、账号列表、资源解析和下载 | [哔哩哔哩模块](bilibili_library.md) | [媒体与下载](media_downloads.md) |
| 独立番剧、Kazumi 规则、Bangumi 资料和内置播放器 | [Kazumi 番剧](kazumi_anime.md) | [番剧专项](../../TODO/kazumi_anime/index.md) |
| 工具箱阅读、MD3 原版界面、书源与文档 TXT/EPUB 交接 | [内置 MD3 阅读](legado_md3_reading.md) | [阅读专项](../../TODO/legado_md3_reading/index.md) |
| 网页、窗口、用户脚本、广告、密码 | [浏览器](browser.md) | [浏览器扩展平台](../architecture/browser_plugin_platform.md) |
| 网络代理、进程就绪、路由与故障 | [网络路由](network_proxy.md) | [代理专项](../../TODO/application_network_proxy/index.md) |
| 下载、播放、媒体候选、缓存 | [媒体与下载](media_downloads.md) | [播放器架构](../dev-core/PLAYER_ARCHITECTURE.md) |
| 模型请求、流、取消、工具闭合、恢复 | [AI 请求与执行](ai_execution.md) | [执行架构](../architecture/model_capability_and_resumable_execution.md) |
| AI 输入、消息选择、分享、历史与小窗 | [AI 对话交互](ai_interaction.md) | [体验专项](../../TODO/ai_chat_experience_refinement/index.md) |
| MCP、ToolPkg、Skill、工作区与检索 | [扩展与工作区](extensions_workspace.md) | [脚本开发](../../SCRIPT_DEV_GUIDE.md) |
| 路径、日志、权限、终端与语音服务 | [平台与存储](platform_storage.md) | [仓库布局](../dev-core/REPOSITORY_LAYOUT.md) |
| AI 生成、导出、下载与脚手架文件 | [AI 产物存储](artifact_storage.md) | [平台与存储](platform_storage.md) |
| 对话详情、修订、审计与导出 | [完整审计](../dev-core/AI_CONVERSATION_AUDIT.md) | [对话审计专项](../../TODO/ai_conversation_audit/index.md) |

## 阅读与维护边界

- 中文解释行为，类名、枚举、协议字段和 wire 值保持源码拼写。
- “当前”必须有源码依据；日期、提交、测试数量、APK 哈希留在专项验证记录。
- 运行时边界与开发规则分开，禁止将产品 R0–R3 授权模型误当成 Agent 的操作授权。
- 修改契约时先定位真实状态所有者，更新这一领域及受影响的调用方文档，不把细节追加回根 CONTEXT。
- 本次分层以 `145f378900d663b812d9df3c73de15fbad56139c` 的原 CONTEXT 为迁移基线；已被新首启替代的通知协调器与过期构建数字不再作为当前定义。完整原文保存在 Git 历史，历史验收仍留在 [TODO 历史](../../TODO/history/README.md) 和原专项中。

手机无障碍服务、节点与视觉执行、完成证据和旧支持应用迁移见[无障碍与手机操作](accessibility_automation.md)。
