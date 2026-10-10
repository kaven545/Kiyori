# 协议正文与模块数据风险核查

观察日期：2026-10-10。基线：`main / 9e8734bc53a34bc2b3ba406b5f2b422d78510016`。
这是本轮实现、模块事实与验证边界记录，不是法律合规认证；随包正文由
`apps/android/src/main/res/values/strings_legal_documents.xml` 唯一维护，不复制另一套协议。

## 范围与实现

- 首启第五页、设置重看及更多功能的用户协议/隐私政策复用一个正文阅读器，通过既有 `KiyoriCollapsingSettingsPage` 的固定正文槽位复用标准顶栏；目录放在右上角文字动作，以 `KiyoriModalBottomDrawer` 复用浏览器历史/下载的 `KiyoriDraggableBottomDrawer` 三态、遮罩、拖动及退场动画。固定标题与关闭动作由共享 scaffold 提供，目录独立滚动；关闭动画结束才卸载和定位，系统 Back 不穿透宿主。正文独立持有一个 ScrollState，不嵌套设置 LazyColumn，不增加 feature 到壳层的依赖债务。
- 删除正文前重复摘要、版本副标题、“完整正文”和滚动复制介绍；正文右侧复用文件管理器白色 `KiyoriScrollHandle`，实际进度由唯一 ScrollState 投影，定位请求合并串行执行。按追加排版要求，正文左右边距统一 20dp，拉链靠边覆盖，不预留单独空白；每段首行两字符缩进、其余行零缩进、两端对齐，缩进作为排版属性不改变正文和复制文本。
- 完整文本保留章节、段落、版本与选择复制；受控格式有未解析内容时明确拒绝，避免扩充时静默漏章。章节标题、正文和目录条目大字体自然换行，目录独立滚动；顶栏“目录”动作随字体缩放扩宽且保持单行。目录请求定位标题，避免超高整章被误判为已经可见。
- 用户协议从 15 节扩至 34 节，隐私政策从 15 节扩至 36 节；修订提升为 `2026-10-10-r1`，旧版接受记录重新确认，不改变 `0.1.0 / 1` 产品版本。
- 用户确认暂时没有主体名称及公开隐私邮箱，正文如实注明项目维护者及现有 Issues，不伪造商业主体、私密渠道、固定响应时间或认证。反馈公开性质明确说明。
- 原有跨平台 TODO、BUILDING 与 mmd 三份工作区修改保留，不属于本轮。无新增依赖、权限、数据处理实现、远程服务或设备操作。

## 模块事实与风险矩阵

下列是对本轮文案的事实依据，不能据此宣称所有第三方已审核或所有客户端路径都安全。

| 模块/路径 | 已核对的代码或权威合同 | 主要处理与风险、正文处理 |
| --- | --- | --- |
| 首页/天气 | `KiyoriWeatherRepository.requestCurrentWeather/resolveCity` | 系统位置和 Geocoder 城市解析；经纬度提交 Open-Meteo，非完全离线；拒绝权限影响天气 |
| 浏览/主页/网站 | `browser.md`、WebSession settings | 默认 `https://web.gotab.cn/`，网站 Cookie/资源/表单/站点权限；无痕不等于网络匿名，清理对象分层 |
| 密码/扫码/分享 | product_shell 扫码合同及浏览器凭据 owner | 主动外部导航、复制、分享和系统组件有不同接收方；识别结果不等于可信或自动操作许可 |
| 下载/影音/音乐 | `media_downloads.md`、`music_player.md`、PlayerSession | URL、Header、签名链接、CDN、队列、字幕歌词及临时转换；取消/清记录不等于删除文件或远端副本 |
| 哔哩哔哩 | `BilibiliAccountApi/Store`、`bilibili_account.md` | 显式账号导入，官方登录/API；产品 Cookie Keystore 加密存于 noBackupFilesDir，移除不远端登出或退出网页 |
| 文档/文件 | `document_workbench.md`、平台与存储合同 | 文件授权、草稿、缓存、阅读进度、公共文件、云提供方/分享；隐藏元数据与导出副本须另审 |
| AI/模型/搜索 | `ai_execution.md`、模型请求编译 owner | 历史、提示、附件、记忆、工具结果、端点与中转；错误输出、提示注入、第三方训练/保留和未确认费用不能绝对保证 |
| 语音/唤醒 | SpeechServiceProfiles/ServicesPreferences、VoiceServiceFactory | 默认 Next `http://5.45.99.149:8075/tts` 将文本置于明文请求 URL；已在政策显著披露，不虚构离线或资质；本轮未改默认服务 |
| 记忆/知识/日记 | `memory_knowledge.md`、MemoryRepository | 独立保存与自动提取、云嵌入和向量；聊天删除不等于删除所有独立条目，向量不能称为匿名化 |
| 工具/工作流/自动批准 | ToolPermissionSystem、extensions_workspace | 文件、设备、账号和远端副作用；持续授权/循环/停止不回收已执行行为，技术授权不替代法律依据 |
| 终端/SSH/code_runner | platform_storage、Terminal owner | 命令、输出、历史、环境、远端及依赖；PRoot 不保证隔离，断线不证明远端停止 |
| 扩展/市场/GitHub | PackageManager/Skill/MCP registry、extensions_workspace | 文本影响及真实代码执行、环境变量、联网、依赖与公开发布；收录不构成完整安全审计 |
| HTTP/预览/FTP/SSHD | 平台存储及工作区合同 | 监听、认证、文件根、局域网与公网暴露需部署者另行核对；政策不代替对外服务运营义务 |
| 网络代理/DNS | network_proxy、KiyoriNetworkProxyModels/Store | 内嵌代理配置加密不保证远端可信；系统 VPN、订阅、测速与跨境路径分别披露，默认测试地址 cp.cloudflare.com |
| 权限/辅助组件 | Manifest、共享权限目录 | 系统、URI、站点、工具及独立组件授权分层；敏感内容和通信费用提示，确认协议不是总授权 |
| 日志/审计/删除 | ConversationAuditRepository、相关数据管理 | 可见聊天、审计、缓存、导出和副本分开；仅说明实际保护，不保证所有日志匿名或删除可恢复 |
| 系统备份/安全 | Manifest `allowBackup=true`、backup_rules/data_extraction_rules、network_security_config | 系统云备份及换机可能复制符合规则的数据；仅部分对象明确排除。允许明文 HTTP，政策不能声称全部加密或全部敏感项不备份 |
| 开源/身份/更新 | LICENSE/NOTICE、AgreementPreferences | GPL-3.0-or-later 及组件许可；产品开发阶段不免除法定责任，独立修改版不冒充项目/上游 |

## 法律来源与责任边界

2026-10-10 核对官方全文：

- [民法典](https://www.court.gov.cn/zixun/xiangqing/233181.html)：格式条款公平与提示说明义务，免责效力及依法不得排除责任。正文保留法定权利，不写“所有责任由用户承担”或“最终解释权归维护者”。
- [个人信息保护法](https://www.cac.gov.cn/2021-08/20/c_1631050028355286.htm)：按必要目的说明类别、期限、接收方和权利；总体确认不能替代敏感、第三方提供、公开、跨境及监护人场景的适用要求。主体和专用联系方式缺项如实记录，不伪装已满足正式运营要求。
- [生成式人工智能服务管理暂行办法](https://www.cac.gov.cn/2023-07/13/c_1690898327029107.htm)：是否适用取决于实际提供服务，不仅取决于开源或开发标签；正文提示对外部署另行评估，不宣称项目当然豁免。
- [Android Auto Backup](https://developer.android.com/identity/data/autobackup)：系统备份/迁移与 no-backup 边界，结合当前 Manifest 和规则核对；政策说明实际状态，不通过文案代替技术保护。

## 验证与未关闭事项

- 自动化：定向协议/首启/设置 JVM 共 79 项，失败/错误 0；覆盖完整随包正文、连续章节、格式错误拒绝、拖柄端点与非法输入、共用入口/固定顶栏/目录定位接线。首启架构夹具 14 项、完整架构、正式准备、文档 571 文件/0 问题及差异空白检查通过；既有版本相等门经源码核对，新修订必然要求旧记录重新确认。
- Debug：最终串行构建成功（1m 29s，239 任务），实包标识、唯一 launcher、预期证书、V2 签名、70 个原生库、ZIP/ELF 16 KB 对齐通过。路径、大小、观察时间与哈希见专项 index 本轮证据；构建包含保留的既有 mmd 工作区修改，不能宣称由本轮提交的干净树单独生成。
- 同款目录抽屉追加验证：79 项 JVM、14 项首启架构夹具、完整架构、正式准备及文档检查再次通过；新串行 Debug 成功（2m 35s，239 任务）并通过同等级实包审计。最新哈希为 `bd45fe4ed9416c1a6694f8571d4156e078353e39050abec7ef93c09068ece2a2`，报告 `work/legal-drawer-apk-audit.json`；此产物替代初版正文 APK，工作区及现场验证边界相同。
- 现场：四个入口的正文、目录定位、持续拖动/松手、选择复制、系统 Back、安全区、横屏和字体 100%/130%/160%/200%，明暗及 TalkBack 保持 `verification_pending`；未操作设备。
- 发布前：准确主体和适当私密权利请求渠道、默认在线语音接收方与明文路径、备份中的敏感配置排除范围、实际服务角色、单独同意/跨境/未成年人机制及第三方清单，需要依据正式运营方式单独评估。当前任务仅如实披露和完善条款，不能保证免责或作为正式合规验收。
- 回滚：精确恢复本轮阅读 UI、资源与修订号；不得在已经采用新正文后以旧修订静默扩大授权。正式交付保持新修订与正文配对，工作区无关改动原样保留。
