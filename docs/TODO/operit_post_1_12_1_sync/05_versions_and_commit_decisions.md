# Operit 近期版本完整更新事项与主线决策

观察日期：2026-11-16。范围为最近三个正式版本及其后主线，不把上游版本号用作 Kiyori 产品版本。

## 正式版本事项

以下保留官方发布的事实分组并去掉重复英文和致谢；各项采用关系见本专项的实施记录。
既有能力以当前源码为准，发布说明不是 Kiyori 设备验收证据。

## v1.12.0（2026-07-01）

来源：[官方发布说明](https://github.com/AAswordman/Operit/releases/tag/v1.12.0)；以下为该发布的更新事项。

本次更新重点围绕新市场、工具能力、聊天体验和稳定性展开。统一市场继续重构，新增音乐、蓝牙、系统操作和语音相关工具，聊天附件、滚动导航和历史加载更稳定，同时补充多语言、崩溃恢复、安全配置和模型兼容性修复。

### 增加

- 新增统一市场的浏览、详情、作者、管理和发布流程，市场项目、安装状态、统计、审核状态和 GitHub 发布链路更完整
- 新增音乐播放工具和播放队列工具，支持通过工具调用控制音乐播放，并同步补充 JS/TypeScript 类型声明
- 新增蓝牙设备工具和更多系统操作工具，扩展 `system_tools` 示例包和工具开发文档
- 新增 Mimo 语音、Doubao TTS、MIMO TTS 声音克隆和 TTS 排队播放能力
- 新增工具 Hook 拦截能力，工具包可以参与工具生命周期处理
- 新增长 MCP 结果保存为文件的能力，避免超长工具结果直接挤占聊天内容
- 新增崩溃后的数据恢复流程和启动隔离机制，异常后更容易进入修复界面
- 新增自定义总结提示词设置，并支持在设置页中自动保存
- 新增 HTTP/WebUI 自定义 bearer token 设置，方便外部访问时配置鉴权
- 新增 Claude 1 小时 prompt cache 配置、群组编排模式和基于时间戳的聊天历史加载
- 新增韩语本地化，并继续补充西班牙语、葡萄牙语等语言资源

### 修复

- 修复 `grep_code` 在复杂目录中过度处理 ripgrep 结果的问题
- 修复 Claude Opus 4.8/4.7 thinking 参数不兼容导致请求失败的问题
- 修复云端 embedding endpoint 校验不准确的问题
- 修复 DashScope 兼容模式音频识别可能返回 400 的问题
- 修复自定义总结提示词不会自动保存的问题
- 修复默认配置中硬编码 DeepSeek API Key 的安全问题
- 修复进程限制页面按钮文字可能溢出的问题
- 修复模型提供商显示名称不一致的问题
- 修复中文文案中重复出现“未”的问题
- 修复新市场发布、统计、审核状态、详情页和多语言文案中的多处问题

### 优化

- 聊天滚动到底部功能整合进滚动导航器，Android 和 Web Chat 的长历史浏览体验更一致
- 附件状态管理重构，重复附件文件名会被去重，图片附件处理也更稳定
- 默认显示角色名和用户名，多角色聊天、群组编排和历史定位更清晰
- 主题设置页拆分为多个 Tab，背景、基础、聊天、输入和界面设置更容易维护
- 工具选择弹窗增加工具描述，管理员更容易理解每个工具的用途
- Markdown、表格、代码块和文本选择体验继续改进，长内容展示更稳定
- 工具包运行时管理拆分为加载器和管理器，工作区变更追踪与附件处理更清晰
- 模型服务、OpenAI/Qwen/Claude 调用、结构化工具调用和消息编辑流程继续调整
- 构建文档补充 JDK 21、pnpm workspace 和 clone 构建类型等说明

## v1.12.1（2026-08-08）

来源：[官方发布说明](https://github.com/AAswordman/Operit/releases/tag/v1.12.1)；以下为该发布的更新事项。

本次更新重点围绕角色与记忆、插件开发、远程协议、市场发布和聊天稳定性展开。用户资料升级为 Markdown 档案，角色主题可以独立管理；ToolPkg 新增 WASM 与消息 Hook，远程 MCP 和 A2A 接入；同时修复长消息、流式渲染、取消生成、待发队列和市场修订等问题。

### 增加

- 用户资料升级为可自由编辑和预览的 Markdown 档案，并支持自动更新开关、锁定和自定义记忆提取规则
- 角色卡和角色组可以分别保存主题；主题编辑支持草稿、目标切换确认和未保存修改保护
- 新增独立的聊天标题生成模型配置，可根据第一条消息自动生成标题
- 工具提示、ToolPkg 和 Skill 支持拖拽排序；长粘贴文本可以自动转换为文本附件
- 消息复制新增“纯文本 / Markdown 源码”模式，表格、代码块、链接和公式可以转换为可读文本
- 远程 MCP 支持 Streamable HTTP、SSE、Bearer Token、自定义 Header、工具分页和结构化结果
- 外部 HTTP 服务新增 A2A 1.0，支持消息发送、流式输出、任务查询、取消和订阅
- ToolPkg 新增 `wasm_modules` 和 `ToolPkg.wasm.call()`，支持 `i32`、`i64`、`f32`、`f64` 参数及多返回值，并支持 AssemblyScript `abort`
- ToolPkg 新增 `message_persisted` 消息持久化 Hook；聊天输入、Prompt 和 Summary 前置 Hook 增加整轮时间限制，默认 10 秒，可配置为 1–60 秒
- 新增角色卡管理工具，以及截图、聊天消息范围读取、指定终端会话操作和带地址的定位接口
- 市场发布支持直接上传文件或选择已有 GitHub Release 文件，并支持审核退回后的修订发布
- Worldbook 示例新增分组管理、条目复制、角色卡多绑定和分组删除处理
- 新增罗马尼亚语，并补充多种既有语言中的市场、工作流和设置文本

### 修复

- 修复多个模型服务中思考内容丢失、工具调用 ID 不稳定、历史工具调用无法正确重放等问题
- 修复五档思考深度在 Claude、DeepSeek、Gemini、NVIDIA、OpenRouter、Qwen 等服务中的映射问题
- 修复切换角色卡后，发送、重新生成或记忆处理仍可能使用错误角色的问题
- 修复取消生成时部分回复、Token 和耗时信息丢失，以及旧任务干扰新一轮生成的问题
- 修复切换聊天或页面重组后待发送消息丢失、错发到其他聊天的问题
- 修复超大消息和消息分支无法正常读取、导出或参与记忆处理的问题
- 修复流式工具调用被截断、末尾内容不刷新、Markdown 节点错误复用和表格滚动位置重置的问题
- 修复自动续写误用输入框草稿、附件和回复目标的问题
- 修复消息图片、LaTeX 公式、小屏弹窗和暗色主题市场文字的显示问题
- 修复 API Key 轮换、模型首次配置、语言重启恢复和损坏头像配置导致的异常
- 修复插件导入后列表不立即刷新、市场评论权限不准确和审核状态操作混乱的问题
- 修复终端退出后旧会话被再次复用、网页访问超时处理不明确等问题

### 优化

- 提升超长对话下的 Token 统计、上下文判断和摘要触发稳定性
- 文件内容搜索改为应用内置实现，不再依赖终端环境预装 `rg`
- 优化流式消息渲染、自动滚动、长历史浏览和中断消息保存
- ToolPkg 发布支持 JavaScript AST 压缩、变量改名和可达模块裁剪，并增加市场来源与作者信息
- ToolPkg 导入增加远程阻止名单检查，QuickJS 的超时、中断、容器隔离和销毁流程更加稳定
- 远程 MCP 的工具发现、连接复用、超时处理和损坏文本拦截更加可靠
- GitHub 登录改用 Operit OAuth broker，并支持内嵌页面和系统浏览器两种方式
- 市场完善版本兼容提示、作者与来源展示、审核详情和发布权限控制
- 工作流会提前准备所需工具和插件环境，并显示更明确的失败阶段与原因
- 原生依赖、STT 模型和外部原生库增加固定版本与完整性检查
- Release 和 Nightly APK 支持 Android V3 签名轮换，Debug 使用独立包名和签名
- CI 改为按修改范围选择检查任务，并更新 WebChat、ToolPkg、文档和协作流程
- 全面更新中英文 README 与产品展示图片

## v1.12.2（2026-09-18）

来源：[官方发布说明](https://github.com/AAswordman/Operit/releases/tag/v1.12.2)；以下为该发布的更新事项。

本次更新重点围绕模型兼容性、工具调用、聊天稳定性和数据管理展开，同时补充 ToolPkg、统计、恢复与性能监控能力。

### 增加

- 新增 Token 用量账本、统计看板、活动视图、价格覆盖、缓存命中率、生成速度和安全删除能力
- 新增独立 TTS/STT 服务档案，支持创建、复制、切换、删除和旧配置迁移
- 新增按窗口或指定日期范围重建聊天记忆
- Compose DSL 文件选择器新增文档、图片、视频、媒体、目录和相机模式
- 新增 `AiChat`、`AdaptiveSidePanel`、Compose DSL 对话框和聊天消息长按菜单
- 新增 DeepSeek Harness 运行时侧栏和完整 ToolPkg 运行时支持
- 新增 MiniMax、OpenCode Zen/Go、xAI Grok 和 OpenAI Codex OAuth 提供商，并支持 Codex 配额查询和 PDF 输入
- 新增按提供商和模型动态配置思考深度，补充 DeepSeek Responses、Qwen、Gemini 等端点规则
- 新增 DeepSeek Responses Web Search、服务端工具记录和 reasoning 回放
- ToolPkg 新增版本化 API、包依赖、加载顺序、运行态 Hook、消息持久化 Hook 和聊天消息菜单
- 新增数据库、DataStore 配置健康检查和手动修复流程，并在修复前归档原始文件
- 新增主进程、插件 QuickJS、终端和设备 CPU/内存/网络性能监控
- 新增日语本地化、xAI 绘图自定义 API 地址、ToolPkg Logo 和已选聊天记录导出

### 修复

- 修复并行或分段工具结果在流式展示、历史记录和下一轮请求中的顺序不一致问题
- 修复 Claude、DeepSeek、Gemini、Kimi、OpenAI 等 Provider 的工具调用与结果配对问题
- 修复未匹配工具结果被误报为“用户取消”，并补充缺失结果的诊断信息
- 修复 DeepSeek Responses commentary/reasoning 回放、工具历史和正文流式输出问题
- 修复 OpenAI Responses 中 `video_url`/`input_video` 内容丢失问题
- 修复长工具结果、超大聊天导出、被中断的流式回复和多工具结果被提前丢弃的问题
- 修复群聊编排重复发送用户消息，以及消息变体事件使用旧快照的问题
- 修复 Compose DSL 文本框光标跳动、复制预览回弹、输入法遮挡和 Markdown 表格链接点击问题
- 修复 MCP 工具发现成功后未及时注册，以及并发权限描述注册的数据竞争
- 修复媒体能力测试把“已连通”误判为“能力已验证”的问题
- 修复浏览器桌面 viewport、截图尺寸、Provider 历史图片和模型列表刷新问题
- 修复悬浮窗非法尺寸、初始化竞态和连续崩溃保护问题
- 修复 Web Chat JavaScript 模块 MIME 类型错误
- 修复备份恢复、SQLite 参数数量限制、偏好迁移和 ToolPkg manifest 解析问题
- 修复 OpenCode、Codex、DeepSeek 和 OpenAI 的思考参数映射与历史兼容问题

### 优化

- ToolPkg 发布、API 版本展示、依赖检查、包排序、manifest 选择和隐藏目录排除更加可靠
- 摘要支持分区配置、独立标题、启用状态和对话回顾设置
- Token 统计的迁移、恢复、重试、价格计算和长时间运行稳定性得到提升
- 状态卡片改用内置完整 Material Symbols 字体，离线环境下也能正常显示
- APK 逆向工具升级至 1.1.0，JADX 支持隔离进程、串行任务和更完整的错误诊断
- 改进聊天复制、长历史浏览、流式滚动、LaTeX 渲染和大消息处理
- CI 拆分 Android/JVM 检查并优化缓存、原生依赖和 Nightly 构建流程
- 市场贡献者内容、Logo、包来源、版本信息和审核流程更加完整
- README 默认切换为英文，并保留 `README.zh-CN.md` 中文版本
- 补充日语及多种语言的模型、市场、ToolPkg、统计和设置文案

## v1.12.2 之后的 107 个提交

冻结终点：`7a39941ba`。按最终树选择，已被撤销的中间实现不再移植；合并提交只记录来源。

| 提交 | 上游事项 | Kiyori 决策 |
| --- | --- | --- |
| [`7a39941ba`](https://github.com/AAswordman/Operit/commit/7a39941ba) | Merge pull request #1493 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`aeb569bfb`](https://github.com/AAswordman/Operit/commit/aeb569bfb) | chore(release): bump version to 1.12.2+2 | 不采用：遵守 Kiyori 固定产品版本策略 |
| [`333c3eb30`](https://github.com/AAswordman/Operit/commit/333c3eb30) | fix(terminal): update core for Android 8-10 PTY compatibility | 适配：终端 nonblocking/poll 与 Android 8–10 兼容，保留真实 waitpid owner |
| [`cc0f33ac5`](https://github.com/AAswordman/Operit/commit/cc0f33ac5) | Merge pull request #1492 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`9f1e53845`](https://github.com/AAswordman/Operit/commit/9f1e53845) | Merge pull request #1491 from luojiaping/fix/release-version-1.12.2-patch-1 | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`dd8829182`](https://github.com/AAswordman/Operit/commit/dd8829182) | chore(release): bump version to 1.12.2+1 | 不采用：遵守 Kiyori 固定产品版本策略 |
| [`16cffb98f`](https://github.com/AAswordman/Operit/commit/16cffb98f) | Merge pull request #1479 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`ca968ce95`](https://github.com/AAswordman/Operit/commit/ca968ce95) | Merge pull request #1478 from luojiaping/fix/revert-nested-chat-folders | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`de01cd35a`](https://github.com/AAswordman/Operit/commit/de01cd35a) | revert(chat): restore Room v21 for Operit2 imports | 采用最终取舍：保留现有数据库版本/导入合同，不引入已撤销嵌套文件夹 |
| [`03ca58ec3`](https://github.com/AAswordman/Operit/commit/03ca58ec3) | Merge pull request #1476 from luojiaping/feat/gpt-image-26-market-upstream | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`79db185a6`](https://github.com/AAswordman/Operit/commit/79db185a6) | fix(chat): read persisted bindings for prompt hook metadata | 采用：Prompt Hook 从持久化绑定快照读取 |
| [`66be5a9c4`](https://github.com/AAswordman/Operit/commit/66be5a9c4) | docs(chat): record accepted sidebar verification | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`7fc3da9c6`](https://github.com/AAswordman/Operit/commit/7fc3da9c6) | fix(chat): compact the history tree sidebar layout | 已有独立设计：Kiyori 历史抽屉/筛选/导航布局 |
| [`8b9d85393`](https://github.com/AAswordman/Operit/commit/8b9d85393) | test(chat): align entity conversion checks with folder identity | 不适用：对应已撤销的嵌套文件夹实体测试 |
| [`30aee703b`](https://github.com/AAswordman/Operit/commit/30aee703b) | fix(chat): fill history viewport during short-list dragging | 已有独立设计：Kiyori 历史列表与拖动合同 |
| [`614b022a2`](https://github.com/AAswordman/Operit/commit/614b022a2) | feat(chat): add nested conversation folders and independent ordering | 不采用：随后被 de01cd35a 撤回；不引入中间 Room 升级 |
| [`1957624df`](https://github.com/AAswordman/Operit/commit/1957624df) | feat(draw): support GPT Image 2.6 animated GIF output | 采用：OpenAI 绘图/GIF 输出与模型参数 |
| [`b1708fcf3`](https://github.com/AAswordman/Operit/commit/b1708fcf3) | fix(market): place featured filter after sort label and default it off | 采用：精选筛选默认关闭；保留 Kiyori 筛选布局 |
| [`c6b65b1ad`](https://github.com/AAswordman/Operit/commit/c6b65b1ad) | fix(draw): support GPT Image models in OpenAI draw | 采用：OpenAI 图像模型、格式与参考图请求 |
| [`b078c7424`](https://github.com/AAswordman/Operit/commit/b078c7424) | fix: gate market installation by ToolPkg API compatibility (#1474) | 采用：加载器与市场共用 ToolPkg API 支持集合 |
| [`fd931441a`](https://github.com/AAswordman/Operit/commit/fd931441a) | Merge pull request #1471 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`927d6ce41`](https://github.com/AAswordman/Operit/commit/927d6ce41) | Merge pull request #1469 from luojiaping/fix/pr-batch3-stability | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`1124d1736`](https://github.com/AAswordman/Operit/commit/1124d1736) | fix: complete terminal and subagent feedback corrections | 适配：终端失败证据、子任务真实调用预算、作用域与取消 |
| [`0b21ef923`](https://github.com/AAswordman/Operit/commit/0b21ef923) | docs: coordinate PR and device validation for the third batch | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`e80c6d8ab`](https://github.com/AAswordman/Operit/commit/e80c6d8ab) | docs: record third PR batch scope and device checks | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`89eaa85a7`](https://github.com/AAswordman/Operit/commit/89eaa85a7) | fix: align integrated UI and subagent boundary behavior | 适配：编辑状态、ToolPkg/子任务边界；复用现有 UI 与权限 owner |
| [`df35a53e8`](https://github.com/AAswordman/Operit/commit/df35a53e8) | docs: 新增 DataStore 偏好文件损坏恢复指南 | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`3ef4cfc8f`](https://github.com/AAswordman/Operit/commit/3ef4cfc8f) | fix(subagent): align tool tag matching with host random suffix | 采用：随机后缀工具标签识别 |
| [`4422bd0f1`](https://github.com/AAswordman/Operit/commit/4422bd0f1) | fix(subagent): resolve toolpkg module resolution and modernize i18n/UI | 采用：子代理模块解析、国际化和状态界面 |
| [`d2e6584ba`](https://github.com/AAswordman/Operit/commit/d2e6584ba) | fix(web): guard the external chat SSE writer close the same way | 采用：外部 SSE 关闭时处理断连 |
| [`fcd9b55ad`](https://github.com/AAswordman/Operit/commit/fcd9b55ad) | fix(web): stop SSE client disconnect from crashing the app | 采用：Web SSE 关闭时处理断连 |
| [`22319590e`](https://github.com/AAswordman/Operit/commit/22319590e) | fix(packages): clear the env var warning once a required value is set | 已有等价：环境变量抽屉按编辑值计算缺失必填项 |
| [`720ea9d1d`](https://github.com/AAswordman/Operit/commit/720ea9d1d) | feat(ui): localize Thinking Configuration editor hardcoded strings | 已有等价：Kiyori 模型设置使用现有资源与独立编辑器 |
| [`30fffec51`](https://github.com/AAswordman/Operit/commit/30fffec51) | fix(chat): stop streaming auto-follow from snapping back after user drag | 采用：用户拖动停止流式自动跟随 |
| [`b3069485f`](https://github.com/AAswordman/Operit/commit/b3069485f) | fix(l10n): remove orphaned ja string breaking lintVitalRelease | 不适用：Kiyori 未引入该上游孤立日语资源 |
| [`b32531b98`](https://github.com/AAswordman/Operit/commit/b32531b98) | fix(toolpkg): honor floating window close result and isolation contract | 采用并加固：浮窗隔离、关闭结果与失败传播 |
| [`0e2e19114`](https://github.com/AAswordman/Operit/commit/0e2e19114) | fix(tools): carry real line numbers through grep match context (#1346) | 已有等价：grep 真实行号与上下文结果 |
| [`611ffa088`](https://github.com/AAswordman/Operit/commit/611ffa088) | fix(terminal): report a timed-out command as a failure, not a success | 采用：终端超时向宿主及模型报告失败 |
| [`217a7df8d`](https://github.com/AAswordman/Operit/commit/217a7df8d) | fix(mcp): smartConvert 尊重显式声明的 string 类型，不再把纯数字字符串强转为 number | 采用：MCP 显式 string 不作数字转换 |
| [`162e8c28d`](https://github.com/AAswordman/Operit/commit/162e8c28d) | docs: plan third PR fix integration | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`d16211b5c`](https://github.com/AAswordman/Operit/commit/d16211b5c) | Merge pull request #1468 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`bf2f425b6`](https://github.com/AAswordman/Operit/commit/bf2f425b6) | Merge pull request #1467 from luojiaping/ci/fix-pr-android-sdk-setup | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`f314afcc5`](https://github.com/AAswordman/Operit/commit/f314afcc5) | ci: avoid installing the removed Android tools package | 保留 Kiyori 自有 CI 与固定工具链，不移入上游发布接线 |
| [`d4dccf170`](https://github.com/AAswordman/Operit/commit/d4dccf170) | Merge pull request #1466 from luojiaping/fix/pr-stability-and-review-fixes | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`728cef62d`](https://github.com/AAswordman/Operit/commit/728cef62d) | docs: record verified stability integration and terminal dependency | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`0a9326924`](https://github.com/AAswordman/Operit/commit/0a9326924) | fix: reconcile web history, functional service leases and A2A output | 适配：模型服务租约；Web 历史同步由现有持久化 owner 保留；A2A 不适用 |
| [`e0aac27d3`](https://github.com/AAswordman/Operit/commit/e0aac27d3) | fix(markdown): preserve Unicode URLs and IPv6 hosts | 采用：Unicode URL 与 IPv6 裸链接 |
| [`428bf086f`](https://github.com/AAswordman/Operit/commit/428bf086f) | fix(markdown): linkify bare http and https URLs in chat text | 采用：正文裸 HTTP(S) 链接，不干扰代码及显式链接 |
| [`d5313b3a8`](https://github.com/AAswordman/Operit/commit/d5313b3a8) | fix(terminal): keep target-session writes off the main thread | 已有等价：目标终端写入在后台执行 |
| [`2e2215ba1`](https://github.com/AAswordman/Operit/commit/2e2215ba1) | fix(terminal): interrupt the requested session without switching the active one | 适配：定向中断不切换活动会话，保留 Kiyori 恢复与退出状态 |
| [`8b60f191f`](https://github.com/AAswordman/Operit/commit/8b60f191f) | fix(a2a): drop the schema-external final member from streaming status updates | 不适用：Kiyori 无该 A2A 服务端运行时 |
| [`51d2429a9`](https://github.com/AAswordman/Operit/commit/51d2429a9) | fix(a2a): identify text parts by the Part content member | 不适用：Kiyori 无该 A2A Part 模型 |
| [`64b6d6c54`](https://github.com/AAswordman/Operit/commit/64b6d6c54) | fix(tts): read only the reply body when the XML tag filter is on | 采用：TTS 去内部标签和元数据后再做用户过滤 |
| [`49be9a0fb`](https://github.com/AAswordman/Operit/commit/49be9a0fb) | fix(anr): bound thread dump memory and capture rate | 采用：ANR 栈/转储/采样频率预算，保留现有观测统计 |
| [`783ee301d`](https://github.com/AAswordman/Operit/commit/783ee301d) | Merge pull request #1464 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`5a8f293fb`](https://github.com/AAswordman/Operit/commit/5a8f293fb) | Merge pull request #1463 from luojiaping/docs/readme-trendshift-badges | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`7d83ae2e0`](https://github.com/AAswordman/Operit/commit/7d83ae2e0) | docs: add missing Trendshift badges | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`b83f5844d`](https://github.com/AAswordman/Operit/commit/b83f5844d) | Merge pull request #1462 from AAswordman/dev | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`195b8629c`](https://github.com/AAswordman/Operit/commit/195b8629c) | Merge pull request #1461 from luojiaping/feat/pr-and-local-fixes | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`959b1afb6`](https://github.com/AAswordman/Operit/commit/959b1afb6) | ci: preserve LF for shell scripts and container definitions | 已有等价：仓库 LF 合同与独立 CI |
| [`f1a57f7f5`](https://github.com/AAswordman/Operit/commit/f1a57f7f5) | fix(settings): preserve prompt editor text selection and scroll state | 采用：提示词文本选择、展开编辑与滚动状态 |
| [`abfa5fe2b`](https://github.com/AAswordman/Operit/commit/abfa5fe2b) | docs(annual-report): document unlock timing and release handover | 不适用：Operit 品牌年报、其解锁日期及 GitHub 数据来源 |
| [`1afb42c8b`](https://github.com/AAswordman/Operit/commit/1afb42c8b) | feat(annual-report): lock the drawer entry until 2027-01-03 and add a hidden dev entry | 不适用：Operit 品牌年报、其解锁日期及 GitHub 数据来源 |
| [`7d69c1ec1`](https://github.com/AAswordman/Operit/commit/7d69c1ec1) | docs(annual-report): document report data and build workflow | 不适用：Operit 品牌年报、其解锁日期及 GitHub 数据来源 |
| [`c29a855af`](https://github.com/AAswordman/Operit/commit/c29a855af) | ci: build the annual report assets in GitHub workflows | 保留 Kiyori 自有 CI 与固定工具链，不移入上游发布接线 |
| [`331a687ae`](https://github.com/AAswordman/Operit/commit/331a687ae) | feat(annual-report): add the hand-drawn entry badge to the drawer header | 不适用：Operit 品牌年报、其解锁日期及 GitHub 数据来源 |
| [`8e6267c46`](https://github.com/AAswordman/Operit/commit/8e6267c46) | feat(annual-report): read local usage data and host the report in a WebView | 不适用：Operit 品牌年报、其解锁日期及 GitHub 数据来源 |
| [`c808efbf8`](https://github.com/AAswordman/Operit/commit/c808efbf8) | feat(annual-report): add the hand-drawn annual report frontend | 不适用：Operit 品牌年报、其解锁日期及 GitHub 数据来源 |
| [`41d882b49`](https://github.com/AAswordman/Operit/commit/41d882b49) | fix(ui): preserve scroll state across list updates | 适配：DSL 列表、角色/标签页、世界书独立滚动身份 |
| [`7dbab5344`](https://github.com/AAswordman/Operit/commit/7dbab5344) | fix(functional): validate cached service against persisted config on every lookup | 采用：每次获取功能模型服务时核对持久化配置与模型索引 |
| [`375ce5ff4`](https://github.com/AAswordman/Operit/commit/375ce5ff4) | fix(standard): honor BLE write properties and transfer complete payloads | 采用：BLE 写属性与完整载荷分片 |
| [`7fbc7cdde`](https://github.com/AAswordman/Operit/commit/7fbc7cdde) | fix(update): keep trying other sources and verify the downloaded package | 不适用：Kiyori 独立发行渠道；不引入多源更新回退 |
| [`20da8d7d1`](https://github.com/AAswordman/Operit/commit/20da8d7d1) | fix(examples): 修正 floating_window_demo 的类型导入相对路径 | 采用：类型声明与作者文档；演示不默认安装 |
| [`a157f86d9`](https://github.com/AAswordman/Operit/commit/a157f86d9) | fix(examples): floating_window_demo 加入示例包同步白名单 | 不采用默认启用：浮窗由作者按需调用，不将演示加入用户内置包 |
| [`97d80ad94`](https://github.com/AAswordman/Operit/commit/97d80ad94) | docs(toolpkg): 补悬浮窗 API 完整文档与可运行示例包 | 适配：正式 ToolPkg 格式/API 文档 |
| [`712aa3ae7`](https://github.com/AAswordman/Operit/commit/712aa3ae7) | test+docs(toolpkg): 悬浮窗单测、开发者文档与冒烟示例 | 采用：浮窗控制器/选项测试与公开契约 |
| [`57ba6c4ac`](https://github.com/AAswordman/Operit/commit/57ba6c4ac) | fix: integrate memory, chat, browser and MCP fixes (#1459) | 适配：文档编辑、流修订、浏览器目标和 MCP 工作目录 |
| [`271e733be`](https://github.com/AAswordman/Operit/commit/271e733be) | fix(chat): reconcile retry revisions for Waifu and final responses | 采用：Waifu 分段回撤与最终响应修订 |
| [`2541e5cec`](https://github.com/AAswordman/Operit/commit/2541e5cec) | fix(browser): validate click targets and navigation outcomes | 适配：稳定几何、遮挡、iframe 与可视 viewport；保留已有导航诊断和策略 |
| [`4bb740d67`](https://github.com/AAswordman/Operit/commit/4bb740d67) | fix(mcp): honor stdio cwd and surface local startup failures | 采用：stdio cwd、自包含运行目录与本地启动失败详情 |
| [`3ca9a8abb`](https://github.com/AAswordman/Operit/commit/3ca9a8abb) | fix(chat): keep streamed revisions aligned across retries and consumers | 采用：生产者绝对修订坐标、转发与消费者最终正文 |
| [`5c6670905`](https://github.com/AAswordman/Operit/commit/5c6670905) | fix(browser): read WebView metrics on the main thread for ref taps | 采用：主线程读取 WebView 几何 |
| [`84a6b6fd5`](https://github.com/AAswordman/Operit/commit/84a6b6fd5) | fix(chat): 保留已注册 XML 渲染标签并修复发送卡死 | 采用：保留注册 XML 标签并复用现有发送清理 owner |
| [`d6c22c9f2`](https://github.com/AAswordman/Operit/commit/d6c22c9f2) | fix(chat): read NUL message content without truncation | 采用：按 BLOB 分块读取 NUL 与 UTF-8 正文/变体 |
| [`d431f9be3`](https://github.com/AAswordman/Operit/commit/d431f9be3) | fix(memory): bound document block editors to prevent constraint overflow | 采用：文档块编辑器高度上限 |
| [`07523fafb`](https://github.com/AAswordman/Operit/commit/07523fafb) | fix(notification): open originating chat when notification is tapped (#1427) | 适配：通知携带来源聊天身份，经唯一待处理请求 owner 消费 |
| [`c2e6487c8`](https://github.com/AAswordman/Operit/commit/c2e6487c8) | fix(gemini): stop serializing empty parts into request contents (#1428) | 已有等价：Gemini 内容过滤与当前 Provider 请求合同 |
| [`f73cca99d`](https://github.com/AAswordman/Operit/commit/f73cca99d) | ci: run PR Check for pull requests into dev (#1392) | 保留 Kiyori 自有 CI 与固定工具链，不移入上游发布接线 |
| [`4a3373a5d`](https://github.com/AAswordman/Operit/commit/4a3373a5d) | Merge pull request #1452 from luojiaping/feat/toolpkg-floating-window-api | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`460f73f2b`](https://github.com/AAswordman/Operit/commit/460f73f2b) | docs(toolpkg): 补悬浮窗 API 完整文档 | 适配：ToolPkg API 文档 |
| [`a6dfd0655`](https://github.com/AAswordman/Operit/commit/a6dfd0655) | test+docs(toolpkg): 悬浮窗单测与开发者文档 | 采用：浮窗控制器/选项单测 |
| [`4ac0f8af6`](https://github.com/AAswordman/Operit/commit/4ac0f8af6) | fix(toolpkg): 补 ServiceLifecycleOwner 跨包 import | 适配：现有 ServiceLifecycleOwner |
| [`0a9bf73ad`](https://github.com/AAswordman/Operit/commit/0a9bf73ad) | fix(toolpkg): 首渲染失败时关闭已添加的悬浮窗宿主 | 采用并加固：首渲染及宿主创建失败释放窗口/引擎 |
| [`f9d604ce2`](https://github.com/AAswordman/Operit/commit/f9d604ce2) | feat(toolpkg): 悬浮窗 JS 桥接与权限能力 | 采用：浮窗桥接、权限查询与授权页 |
| [`bd7ef735a`](https://github.com/AAswordman/Operit/commit/bd7ef735a) | feat(toolpkg): 悬浮窗 route 渲染会话与生产装配 | 采用：route 渲染与每窗口引擎上下文 |
| [`15872226d`](https://github.com/AAswordman/Operit/commit/15872226d) | feat(toolpkg): 插件悬浮窗宿主与控制器 | 采用：窗口宿主、控制器与生命周期 |
| [`e480df7d5`](https://github.com/AAswordman/Operit/commit/e480df7d5) | feat(toolpkg): 同步悬浮窗接口类型与 1.1.0 版本门禁 | 采用：1.1 API 声明与运行门禁 |
| [`07c81250a`](https://github.com/AAswordman/Operit/commit/07c81250a) | docs(todo): 规划 ToolPkg 插件悬浮窗 API 对齐 Operit2 | 来源/审计记录：结论写入本专项，不复制上游临时工作记录 |
| [`27d3a458e`](https://github.com/AAswordman/Operit/commit/27d3a458e) | chore: sync dev to main (#1451) | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`0502ac685`](https://github.com/AAswordman/Operit/commit/0502ac685) | chore: sync dev to main | 来源记录：子提交逐项审计，合并本身不重复移植 |
| [`b6dc07d31`](https://github.com/AAswordman/Operit/commit/b6dc07d31) | Revert "feat(provider): add Antigravity OAuth login and fingerprint spoofing (#1257)" (#1450) | 采用最终取舍：不引入被撤回的 Antigravity 实现 |
| [`f1bbcd80b`](https://github.com/AAswordman/Operit/commit/f1bbcd80b) | feat(docs): 完善 ToolPkg 开发者文档并更新 SandboxPackage_DEV | 适配：现有开发包生成链与正式 API 文档 |
| [`a7676fa35`](https://github.com/AAswordman/Operit/commit/a7676fa35) | feat(provider): add Antigravity OAuth login and fingerprint spoofing (#1257) | 不采用：上游随后撤回的 OAuth/指纹伪装方案 |
| [`08b34ad93`](https://github.com/AAswordman/Operit/commit/08b34ad93) | 修复 DeepSeek/XAI 单元测试工作流失败 (#1282) | 保留现有测试入口；本轮新增 Provider 回撤行为回归 |
| [`29d678120`](https://github.com/AAswordman/Operit/commit/29d678120) | fix(draw): upload OpenAI URL references as multipart | 采用：OpenAI URL 参考图转 multipart 上传 |
| [`ef1bf4b6c`](https://github.com/AAswordman/Operit/commit/ef1bf4b6c) | feat(draw): add image-to-image to bundled image packages | 采用：OpenAI/Qwen/SiliconFlow/xAI 图生图，Zhipu 明确能力限制 |
| [`14c8afdc3`](https://github.com/AAswordman/Operit/commit/14c8afdc3) | feat(draw): modernize SpaceXAI and prompt inputs | 适配：保留 xai_draw 身份与严格端点解析；脚本参数支持多行 |

## 正式版本采用关系

- `v1.12.0` / `v1.12.1`：市场、音乐、蓝牙、语音、Hook、Markdown 用户档案、独立标题模型、角色主题、MCP 多传输、WASM、复制与长文本处理已由当前仓库对应模块持有。本轮保留其唯一 owner 并补入最新修复。
- `v1.12.2`：Token 账本、TTS/STT 档案、日期记忆、文件选择器、ToolPkg 依赖/API/Hook、Provider 原生工具历史与统计等采用关系见 [前轮逐项集成](03_v1_12_2_integration.md)；本轮在这些实现上继续整合。
- 数据修复保留“先归档、手动确认”的现有方案，不吸收按启动失败次数自动清空偏好的逻辑。
- A2A、DeepSeek Harness 专属运行时与 APK 逆向 1.1 隔离 dex 入口未被选入：前两者不是现有 Kiyori 协议 owner；后者依赖独立辅助运行时与分发输入，不能通过只替换脚本宣称交付。继续使用已有 APK 工具链，未宣称它已升级。
- 分区摘要/对话回顾未覆盖当前结构化总结 owner：其持久化、回放与审计合同不同；不并存第二总结源，不以 UI 设置替换数据迁移。
- Responses 视频请求维持当前明确的端点能力合同，不根据上游自定义字段推断所有 OpenAI 端点支持视频。
- 上游 README 默认语言、品牌年报、发行地址/签名、更新回退、Actions 与已撤回功能不改变 Kiyori 产品契约。

这些属于明确的选择边界，不作为已合并能力。真实服务、设备与 UI 验收仍见实施记录的 `verification_pending`。
