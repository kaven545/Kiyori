---
status: verification_pending
observed_date: 2026-09-19
---

# Operit v1.12.2 对照适配与主动修复

本轮从干净的 `main@02a65637d17c579be579ca5d1a693fc034b87bad` 开始，用户授权研究、
本地实现、验证及提交推送。交付目标是闭合已确认的适配缺口，保留 Kiyori 唯一状态所有者、
审计与执行账本、数据及公开协议。设备、真实服务、发布和远端配置不由此自动授权。

## 导航

- [上游证据与研究方法](#上游证据与研究方法)
- [实施方案与适配矩阵](#实施方案与适配矩阵)
- [此前版本遗漏复核](#此前版本遗漏复核)
- [不采纳项目与兼容边界](#不采纳项目与兼容边界)
- [验证与交付记录](#验证与交付记录)
- [现场验收与回滚](#现场验收与回滚)

## 上游证据与研究方法

- [v1.12.2 发布页](https://github.com/AAswordman/Operit/releases/tag/v1.12.2)，发布时间
  `2026-09-18T04:20:29Z`；通过 `gh release view` 读取完整正文。
- 固定标签 `dbf71916fae9750cfdc9f9a774f5a0fee56633fb`，前次已审计基线
  `b2c76100e5960a82ec154b62f201d89db099fadc`；新增差异涉及 74 路径。
- 回查 [v1.12.0](https://github.com/AAswordman/Operit/releases/tag/v1.12.0)、
  [v1.12.1](https://github.com/AAswordman/Operit/releases/tag/v1.12.1)、前两轮记录与当前
  源码。按行为、所有权与失败路径核验；Git 拓扑未合并不代表功能缺失。
- 上游 libraries/terminal `e4442bc6a..045868988` 独立 API 比对只有公开 PTY pid 的变化，服务于上游
  进程监控；Kiyori 子模块远端不含该上游 gitlink，因此没有替换已固定的 Kiyori libraries/terminal。
- 本轮不是整分支合并，也不声明与 Operit v1.12.2 全功能等价。应用身份及市场兼容版本
  `1.12.1+6` 保持原值，避免把研究版本误当作公共运行时完整兼容承诺。

## 实施方案与适配矩阵

实施按输入与工具执行、服务生命周期、记忆与诊断、最终验证四组展开；新增纯逻辑组件
只承载边界计算，运行时仍由既有聊天、服务、记忆、导航 owner 调用。

| 更新与上游线索 | Kiyori 实现及选择理由 | 自动验证与主要边界 |
| --- | --- | --- |
| 工具结果顺序 `1ee5dbb48` | `ToolResultPublication` 以批次位置区分同值调用；权限拒绝、Hook、执行与账本复用统一发布已完成前缀；执行审计和账本先于终态流输出 | 乱序、并发、同值、即时拒绝、缺失/重复完成、部分发布失败；失败后禁止后续完成者隐式重试 |
| 分段工具输出 | 保留即时中间结果及 `provider_result_terminal=false`，最终聚合按调用顺序；Provider call ID、协议工具名与 UI 展示名分别保留 | 原 replay projector、媒体投影、字符预算和 at-most-once 执行契约不变 |
| 群组输入 `567f245ad` | 首位实际发言者复用已落库 `ChatMessage` 正文与时间，不重复 input Hook；按 sender/timestamp/content 从请求历史精确排除当前输入 | 不盲删末条，保留异步消息；静默/失效成员不提前消费输入 |
| 长粘贴 `45d633312` | 仅功能开启、有活动聊天、非 IME composition 且长插入成立时读取剪贴板 | 普通输入/删除/选区移动不读；反向选区、阈值、换行、不匹配内容回归 |
| 思考清理 `43858cdf5` | 共享编译模式和无标签快路径，保持大小写、未闭合 think 语义，识别 search 属性 | 长文本、未闭合块、混合大小写；避免逐片段重新编译 |
| 复制预览 `727316839` 等 | `BasicTextField(readOnly=true)` 统一选择和滚动，保留双复制模式及 Kiyori 抽屉 | 编译及原复制回归；选区自动滚动和 IME 设备待验证 |
| Web MIME `38e1967a4` | `WebResourceMimeTypes` 显式处理 JS/MJS/CJS、JSON/MAP、WASM、CSS、SVG/HTML；先去 query/fragment | 大小写、query 中路径/后缀、未知类型；不替换 WebSession |
| Responses 视频 `7f33302d3` | `video_url` 和 `input_video` 都明确拒绝，防未知块静默丢弃；维持统一媒体能力限制 | 两种输入回归；不虚构所有 Responses 端点的标准视频支持 |
| 悬浮窗 `6d5e8ae82` | 保存前校验完整有限尺寸，小屏上下界合法；初始化成功才发布 instance/started/Binder；失败停服 | NaN/Infinity/非正值、小屏、scale、崩溃窗口；实际生命周期另验 |
| 悬浮服务主动修复 | 绑定返回值、null/dead/disconnected、失败通知统一解绑；恢复已有服务同步 UI；各项独立清理 | 保存失败不阻断窗口清理；移除 Activity 任务不重复启动服务 |
| 跨进程崩溃保护 | 60 秒内第四次崩溃同步提交禁用标记；交回原 handler，不在异常线程重启 | 计数封顶、时间回退和窗口过期；仅人工入口解除保护 |
| 记忆日期 `664d87e17` | 复用原 manager；按选择时区转换半开区间，先筛选再规划窗口 | UTC picker、DST 23 小时日、边界、孤立回答；不补入范围外用户消息 |
| 性能诊断 `62ea0c3ed/4e6ae68ae` | 工具箱页面用 Android 公共计数，当前页且 STARTED 时每秒 IO 采样，120 点 | 首次/长间隔/重置/unsupported 不伪零；单核心 100%，各内存口径不相加，流量按 UID |
| xAI 地址 `5ffa0cf40/37696251c` | 可选 `XAI_API_BASE_URL`，默认官方 `/v1`，禁凭据/query/fragment，不隐式补路径或切换服务 | 提交与轮询冻结端点和密钥；非法地址不发网；TS/生成 JS/assets 同步 |
| API Key 文案 `2f3184488` | 七种现有语言提示输入密钥或配置密钥池，消除空值意味着默认密钥的暗示 | 资源编译和本地化；凭据 owner 不变 |
| JavaScript 日志 | `console.warn` 保持 warn 级别，经原 call listener 与 AppLogger 输出 | 原调用身份不变，不引入另一日志仓库 |

全量回归还暴露了三处已有不一致：文档 AI 面板漏用统一底部抽屉、首次引导重复“工具箱”
名称、角色选择器测试仍匹配旧计数实现。前两处已修复；第三处更新结构断言，原有
`KiyoriShellStateTest` 的实际工具箱计数行为验证继续保留，没有降低行为断言。

Lint 审查发现导出目录保存失败后的恢复提交未检查返回值，可能错误提示“已恢复”。已修正
`KiyoriExportPreferences`，并覆盖成功保存、恢复成功和恢复失败三条路径。`DocumentWorkspace`
只静态持有 application context；`/sdcard` 字面量用于旧输入兼容，未为清除提示改写这些语义。

## 此前版本遗漏复核

复核继承 [九月修复审计](01_september_bugfix_audit.md) 和 [加六交付](02_plus6_delivery.md)
的固定源码线索，同时检查当前实现。“已有”表示对应代码存在，不能代替真实服务验收。

| 发布能力簇 | 当前所有权与处理 |
| --- | --- |
| 1.12.0 市场、音乐/蓝牙/系统工具、语音与附件 | 保留市场客户端、工具 registry、SpeechService 与 AttachmentDelegate；不覆盖品牌/OAuth broker/发布渠道 |
| 1.12.1 Markdown 档案、角色主题、标题生成 | `UserProfileDocumentRepository`、角色主题和功能模型配置持有；不重新迁移数据或创建偏好源 |
| 超大消息、导出、取消指标、待发队列、流式表格/LaTeX | 已有长消息 DAO、流式导出、聊天归属队列和原生渲染合同；全量 JVM 重验，历史数字不作本轮证据 |
| ToolPkg WASM、message_persisted、API、依赖/排序 | 保留 `ToolPkgApiCompatibility`、`JsToolPkgApiRuntime` 与确定性加载；1.0.0/1.0.1 和市场元数据已在加六闭合 |
| Compose picker、AiChat、AdaptiveSidePanel、Dialog、消息菜单 | 原 renderer 和共享聊天/导航 owner 提供；保留六种 picker 模式及 URI 所有权，不覆盖生成接口 |
| MCP、权限、媒体能力、模型列表 | 保留扫描代际/就绪即注册、并发 registry、三态 `MediaCapabilityProbe`、DataStore 快照流 |
| Token、价格、缓存、速度、TTS/STT 档案 | 原数据库及 `ProviderUsageAggregate`、`GenerationSpeedMonitor`、`SpeechServiceProfilesPreferences` 持有，不加第二 ledger |
| Provider 思考、工具历史、Responses | `ModelRequestCompiler`、显式协议能力和 `AssistantReplayHistoryProjector` 持有；未知提交不自动重发，未配对不伪装取消 |
| bind 上限、备份、manifest、Plan mode | 保留 chunked(998)、审计一致性备份、确定性 manifest、`PlanSubmissionCoordinator` |
| 浏览器 viewport、截图和历史媒体 | 保留 `BrowserWebViewSupport` 与共享 WebSession；网站/设备实际表现另验 |
| 选中聊天导出、离线图标、logo、市场修订 | 保留批量导出、完整离线图标、logo/来源元数据及市场流程；不进行真实账号写入 |

## 不采纳项目与兼容边界

- **DataStore/数据库破坏性修复**：上游按字符串首字符 `{`/`[` 判断 JSON 可能误判普通提示词，
  整 store 重置也不能保证 Kiyori 执行记录与审计 seal 一致。保留当前恢复路径。后续领域修复
  必须基于已知 key/schema、原件备份、变更前指纹与精确引用闭包，不能广泛重置。
- **QuickJS/终端归因监控**：上游使用 `JS_NewRuntime2` 自定义分配器并扫描 PTY 进程树。
  本轮提供主进程/UID/设备公共指标，不冒充插件堆或终端 RSS；不为诊断页改写 native
  分配器或 gitlink。页面明确范围，退出取消，没有后台服务或持久采样库。
- **Responses 视频**：2026-09-19 核查
  [OpenAI Create response](https://developers.openai.com/api/reference/resources/responses/methods/create)，
  提取内容列出 `input_text/input_image/input_file`，不足以确认 `input_video` 标准合同。
  供应商私有支持应作为明确能力单独实现，不能让不支持的端点静默丢媒体或盲目提交。
- **APK 逆向 1.1.0**：`extensions/apktool` 仍为 1.0.0、JADX 1.5.2；上游隔离运行时涉及独立
  dex-jar 产物和 Android 进程行为。本轮没有替换依赖，也不声称已完成 1.1.0 适配。
- **A2A、Codex/OpenCode OAuth/配额、上游预设、DeepSeek 专用 Harness**：不把独立远程
  协议、账号生命周期或专用 runtime 当作通用 bugfix 引入；保留显式 Provider/协议及现有
  ToolPkg 能力。新增完整产品支持需各自协议和真实服务验收。
- **摘要分区/对话回顾、日语/罗马尼亚语、README/CI/签名/Nightly**：属于产品设计、完整
  翻译或发布链选择，保持 Kiyori 合同；不靠替换提示词、语言回退或版本数字虚构完成。

以上是适配边界，不是推迟已确认的本轮缺陷。上游全部功能等价需要逐域定义能力与验收，
本轮不作此兼容承诺，也未进行无关依赖升级、Release 发布或线上配置变更。

## 验证与交付记录

2026-09-19：本轮实现、反向审查与本地自动验证完成；设备及真实服务保持待验证。

- 输入/正则/MIME 定向 JVM 和工具/服务定向 JVM 通过。
- 首轮全量 JVM 3523 tests 中 3 failures、2 skipped；三项已修正。最终源码测试结果为
  557 suites / 3525 tests，0 failure/error、2 skipped。跳过项分别要求显式真实 APK 和
  外部 Bilibili 媒体样本；本轮未把它们当作通过。
- `node --test tools/example_packages/builtin_reliability.test.mjs`：22/22 通过，包含 xAI
  端点及密钥冻结；examples TypeScript 全项目类型检查通过，只生成 xAI JS 并同步资产。
- 架构边界、正式准备通过；Python CI 402 tests，0 failure/error、2 skipped。
- 未修改 Lint baseline、架构快照或持久化白名单来绕过检查。
- 最终 `:app:testDebugUnitTest :app:lintDebug --no-daemon --console=plain`：
  `BUILD SUCCESSFUL in 12m 19s`。Lint 可见 0 errors / 88 warnings / 6 hints；原 baseline
  过滤 905 errors / 1967 warnings / 123 hints，并报告 2 项失配旧条目。没有扩 baseline。
  可见诊断主要是依赖更新/KTX 建议、旧 UI 规范与资源提示；不声明全仓零警告或零技术债。
- 文档检查 537 文件、0 问题；暂存树 Markdown 链接与本地化检查 0 errors/warnings。
  本地化仍报告既有 700 项缺翻译、577 项与中文相同，不把增量检查通过称为全语言质量验收。
- 串行 `:app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 1m 46s`，
  239 tasks（34 executed / 205 up-to-date），播放器及脚本代理打包检查通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`2026-09-19 04:22:55 +08:00`，
  583680523 bytes；SHA-256 为
  `E19E9E1CB83AC246D7A4CCE0BEE6BEC681D0C22D48F683D788E491ACBCF10FAB`。
- 身份 `com.kiyori / 45 / 0.1.0 / minSdk 26 / targetSdk 36 / compileSdk 37`；唯一 launcher，
  Android Debug 签名验证及 16 KiB ZIP 对齐通过。68 个 arm64 native 库加 shell launcher
  共 69 个 ELF，206 个 `PT_LOAD` 全部至少 16 KiB 对齐；5850 ZIP entries 无重复。
- APK 内 xAI JS 与本轮生成文件、源码资产逐字节一致。64 个精确交付路径无凭据模式、
  异常大文件、二进制或 reparse point；临时日志/脚本在忽略的 `work/`，未进入提交。
- `libraries/terminal@bc4aeed3e791f0a6157496f3859f70357766f90f` 未修改且工作树干净；未初始化的
  Nightly 固定 gitlink 不改动。交付保持 `main`，候选形成后运行 hygiene/fresh-clone，再核对
  推送后的 local/tracking/remote ref；最终提交身份和远端结果保留在任务交付记录及私有日记。

## 现场验收与回滚

自动验证不包含设备安装、真实模型/市场/MCP 调用或 Release。以下保留
`verification_pending`，不写成“没有任何问题”或已经通过：

1. 中文 IME 长粘贴、选区替换、复制预览拖拽选区及长内容滚动。
2. 群组首位静默/失效成员、附件/回复输入、异步消息及取消后的历史。
3. 悬浮权限撤销、初始化失败、旋转/小屏、多次启停、任务移除、进程死亡与崩溃保护。
4. 记忆日期选择、真实模型请求、跨时区及取消后的记忆空间归属。
5. 性能页前后台/导航/暂停恢复，以及设备实际提供的 Android UID 计数。
6. xAI 自定义端点的图片/视频/轮询/鉴权；WebChat 模块在真实浏览器加载。

回滚参考起点和精确提交差异，使用审阅后的反向提交；本轮无数据库 schema/包名/协议迁移，
不需要重建数据。禁止用 reset/clean 覆盖之后的用户工作。
