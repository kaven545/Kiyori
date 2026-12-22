# 品牌与兼容性边界

## 采用的设计

Kiyori 是用户可见的产品品牌、仓库名、Gradle 根项目名和 Android application ID。Operit 只在确有兼容、互操作或归属意义时保留。

允许保留的实现或生态标识包括：

- `com.ai.assistance.operit` 和 `com.ai.assistance.operit.terminal`
- AIDL 名称、外部兼容协议；当前自有 `kiyori://` 和 `com.kiyori.*` 调用须同步生产消费端
- 数据库、偏好、备份格式、工作区格式、插件、ToolPkg、MCP 和文件格式标识
- `OperitForge`、Operit 市场协议以及外部导入格式名称
- `.operit/config.json` 等外部格式；历史 `com.operit.*` ToolPkg ID、`remote_operit`、`operit-pc-agent` 和 `OPERIT_*` 只作为显式导入兼容输入保留
- 独立于 Kiyori 产品版本的 Operit 市场兼容版本，用于插件 `minAppVer` 和 `maxAppVer` 范围判断
- 上游作者、许可证、历史归属和源码来源
- 「Codex引擎连接」是 Kiyori 内置插件，Codex 指对应的外部引擎。保留配套应用 ID、已有账号分区和线程归属，官方登录另用独立分区。
- 内部资源 key、类名、日志标识和 native 文件名，除非它们直接出现在用户界面

必须使用 Kiyori 的位置包括：

- 应用名称、启动图标、About、帮助、反馈和项目链接
- Android 系统界面、默认角色、文件选择器根标题、通知和快捷方式的当前宿主引用
- WebChat、工作区模板展示文字以及 Kiyori 自有 companion 的界面标题
- 用户可见的终端产品名称和示例命令输出；READY 首帧不注入产品横幅
- 当前应用沙箱 `/data/data/com.kiyori`；源码 namespace 与 ToolPkg ID 保持；当前自有 action 使用 com.kiyori，provider 从宿主派生
- Kiyori 新建公共数据的 `Download/Kiyori` 根目录
- CI 产物名称、仓库工具包元数据和新建的开发文档

## 为什么不做全局替换

全局替换会破坏已存在的数据导入、插件发现、OAuth 回调、AIDL、第三方市场和工作区。它也会把上游归属改写成不准确的历史描述。任何协议级改名都必须先提供独立的版本兼容和数据迁移方案。公共数据根目录是产品所有权，不是协议 ID；Kiyori 未发布版本直接使用 `Download/Kiyori`，旧 Operit 数据只允许从显式导入入口读取。

Kiyori `versionName` 标识产品发布，不能代替 Operit 市场协议的兼容级别。
`BuildConfig.OPERIT_MARKET_COMPAT_VERSION` 以 `apps/android/build.gradle.kts` 为唯一权威来源（2026-12-11 观察值为 `1.12.2+2`），产品身份仍为 `com.kiyori / 1 / 0.1.0`。
ToolPkg API 支持集独立校验，目前为 `1.0.0/1.0.1/1.1.0/1.2.0`；新增浮窗和子任务能力
不代表与 Operit 新产品版本全功能等价，也不自动提升市场产品版本兼容承诺。
内置脚本自身使用 Kiyori 标识，历史 Operit 标识只在导入旧数据时解释。

## 门禁规则

2026-12-18 AI 控屏的核验状态、已确认按键、观察通道、步骤耗时和窗口控制提示沿用八组
`strings_agent.xml`。保留包名、四个控屏工具名、Shower Binder 事务号与产品版本。
`channel`、`confirmedKeys` 和可选的步骤回执属于增量诊断字段，旧记录缺失时不推断已生效。

Agent Workspace 2.0 的来源、草稿、进度、审核与文件提示属于用户文案，沿用八组资源目录。
保留包名、数据库标识、角色与工具协议，不引入新的对外品牌。

2026-12-13 将用户入口「项目与任务」改为「项目」。项目关联、消息定位、任务进度及审计状态提示沿用八组语言资源。
`main.projects`、`native.projects`、项目与对话 ID 以及原始审计事件类型保持兼容。原名称只作工具箱搜索别名。

对话详情的任务、步骤、协作项目和人工验收使用应用已有语言资源。有界执行的授权与核验提示
覆盖默认、英语、西班牙语、印尼语、韩语、马来语及葡萄牙语（含巴西地区）。项目与任务 ID、Room 表名与回执标识
属于内部数据，不用作品牌或外部协议名。

`ci/script/check_formal_readiness.py` 对用户可见终端文案、终端首帧 banner、Kiyori application ID、根项目名、子模块来源和敏感/运行产物路径进行检查。它不以“搜索结果中不应出现 Operit”作为通过条件；允许列表由本文件定义。

2026-12-15 的每轮请求上限、计费说明、收尾状态与无法生成正文的提示随八组语言资源维护，属于内部交互文案，不新增品牌或兼容标识。

2026-12-16 子智能体排队、审批、中止、续发冲突提示、编队页签、四档权限短标签、执行限制、停止原因、事件搜索与耗时图例由八组 `strings_subagent.xml` 资源维护。
模型设置补齐加密推理续接及必开、不支持状态的翻译，保留 `Responses` 与 `encrypted_content` 标识。
这些文案属于 Kiyori 内部交互，工具参数和响应字段保留协议标识，不参与翻译。

2026-12-17 子智能体权限收紧原因、必需能力受限提示、自定义数值的应用与范围校验、历史对话引用操作、拖放与结果提示随八组 `strings_subagent.xml` 维护。
这些属于应用内交互文案。`conversation_ref:` 与派发结果字段是内部数据标识，保持原文，不新增外部品牌或链接。

新增用户可见文案或链接时，必须同时更新本文件、`CONTEXT.md` 和对应语言资源，并说明是否为兼容标识。内部标识迁移不得混入品牌文案变更。

2026-12-13 的资料对照新增选段缺侧、人工确认、版本修订、前台有界定位、报告另存与回读核验说明，随八套 strings_agent 资源维护。
这些是 Kiyori 内部操作文案，无新增兼容标识、外部品牌或链接。

默认角色直接引用现有 Kiyori drawable，WebChat favicon 复用仓库 Kiyori logo。旧 Operit 角色图片在零引用后删除，不保留并行品牌资产。Terminal 的 Ubuntu rootfs、发行版文件、`installed-rootfs/ubuntu`、内部挂载路径和互操作命名不属于产品品牌路径，继续保持稳定。活动安装标记使用 `.kiyori_installed_ok`；`.operit_installed_ok` 只作为未发布版本迁移时的一次性历史输入，验证新标记后删除，不再新写入。

崩溃报告页的标题、恢复动作及诊断操作使用七种本地语言资源，产品名称为 Kiyori。
报告 JSON 字段、类型与进程标识保留既有兼容形式。

2026-12-21 记忆库的检索预设、审阅、工具动作和导出进度沿用 Kiyori 语言资源。
扩展名 `extended_memory_tools`、十二个工具路由名、既有角色绑定和对象数据库标识保持稳定。
仅展示名按动作与语言区分，特别区分预览和永久删除。没有新增账号、环境变量或外部链接。
