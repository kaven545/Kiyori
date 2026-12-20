# 文档工作台专业化与发布准备

## 2026-12-19 第四轮方案二 · 可撤销的文本替换

源码位于 `apps/android/src/main/java/com/kiyori/feature/documents/`。本轮只调整工作台文本编辑，原生 Office 命令与撤销栈保持独立。

| 风险 | 实施位置 | 必须保持的行为 |
| --- | --- | --- |
| A、B 两个窗口修订号相同，迟到的操作写错文档 | `DocumentFindPage.belongsTo`、`DocumentWorkspace.kt` 第 2014 行 `replaceMatches` | 同时核对文档 ID、修订号和原始缓冲引用，异步规划完成后再次核对 |
| 超限时弹出成功提示，或者无变化时丢失重做 | `DocumentEditBatch.plan`、`commitText` | 按真实变更数计数。失败和零变化不写草稿、不递增修订、不清重做。Code/Markdown 按实际 UTF-8 字节判断 |
| 书头与书尾各替换一字，撤销预算被中间未改动内容占满 | `DocumentEditBatch.java`、`DocumentTextEdit.kt` | 记录新旧位置和变化片段，一组替换只占一个撤销步骤。应用时先核对来源长度与预期片段，正向与逆向都保持相邻替换顺序 |
| 不完整字符进入导出或片段替换 | `DocumentTextRules.java`、`DocumentRevision.applyTo` | 拒绝 NUL、孤立代理项和截断字符的编辑区间。行号支持 LF、CRLF 及单独 CR，摘要边界向外保留完整字符 |
| AI 建议在编辑器拒绝写入后消失 | `DocumentWorkspace.kt` 第 2335 行 `applyProposal` | 再次核对原文、选区、修订和容量，通过后再消费建议。失败时仍可查看或拒绝 |

规划阶段先计算目标长度、编码预算和撤销成本。批量操作超过 4 Mi UTF-16 单元的撤销预算时，提示缩小范围，不分批静默提交。TXT 没有新增整书字节门槛。全文编辑仍需要内存容纳编辑缓冲与输出。测试使用 500 万字符间隔的两处修改验证撤销成本只包含变化文本。

## 2026-12-19 第四轮方案三 · 草稿与外部保存

### 恢复格式

- `DocumentDraftCodec.java` 复用 `KIYORI2` 魔数、UTF-8 元数据和两段带长度的 UTF-16BE 正文。以实际读到的字节增长缓冲。拒绝负长度、未成对代理项、停滞读取和异常尾部。旧版 JSON 走原有 14 MiB 历史预算，版本 2 的大 TXT 不套用该限制。
- `DocumentTextDraft.kt` 第 26 行写入单次提交 ID。`AtomicFile.finishWrite` 返回后比对记录长度与元数据，避免把等长旧记录当作本次写入。此检查不证明整个文件绝无介质损坏。第 70 行恢复时严格解析记录字段，不把缺失或非文本值自动转换成正文。
- 工作台识别可恢复的 `.bak`，由平台 `openRead` 执行恢复。孤立的 `.new` 不作为成功提交。历史偏好读取也拒绝无效 UTF-8 和多余内容，写入前核对与读取相同的容量上限。

### 外部写入的状态转换

| 阶段 | 控制点 | 失败与后续操作 |
| --- | --- | --- |
| 选择 | `DocumentCopyTarget.java`、`DocumentSettingsScreen.kt`、`DocumentWorkbenchHost.kt` | 拒绝目录跳转、同目录同名副本和同一提供方可识别的同文档 URI。选择器启动失败释放请求。不同提供方之间没有通用的同文件判据 |
| 准备 | `DocumentWorkspace.flushDraft` 第 2111 行 | 取消并等待延迟保存，确认当前修订的恢复标记。失败不调用文件工具或提供方，可修复存储后手动重试 |
| 提交 | `submitTextCopy` 第 2240 行 | 同目录调用 `no_replace_text`，系统导出以提供方关闭输出流为完成边界。失败保留未知标记，当前会话不能重复提交，用户须检查目标 |
| 收尾 | `writeDraft` 与 `removeDocumentDraft` | 确认成功后更新已保存基线并立即清理恢复记录。删除失败告知副本已保存和本地残留两个事实，离开前重新核实清理，不重放外部操作 |
| 重启 | `restoreDraft` 第 2133 行 | 拒绝覆盖现有文档。非法记录保留原件，失败时清理新建快照。未确认的外部结果跨重启保留，禁止自动重试 |

已确认保存与私有记录清理之间仍存在进程退出窗口。如果此时中断，下一次启动可能看到待确认记录，需要先核对已保存的副本。代码回退不撤销已经交付的外部文件。

## 当前合同

2026-09-18，用户要求长时间自主完善 UI、交互、阅读、编辑、办公与 AI，主动发现缺陷，
最终提交推送。基线 `main / a260896b0861f9e63dbf4b25bf885ef83350a1e1`，工作区干净。
本页是现有专项的续期计划；首版观察保留在 [index](index.md)，不把历史测试当作本轮证据。

目标是可验证的统一专业工作环境。WPS 和 VS Code 提供质量与交互参照，但其完整能力包括
版式引擎、公式计算、打印、批注、协作、语言服务器、调试器、扩展生态等独立子系统。
这些差距必须逐项保留，不因首版合同排除过它们就视为用户本轮目标已经完成。
正式 Goal 不设置 token 预算。构建、现场体验、外部模型、发行签名分别记录。

## 源码审计与自我质询

| 质询 | 当前事实/问题 | 决策与验收 |
| --- | --- | --- |
| 用户第一次进来能知道做什么吗 | 简单按钮与说明堆叠，无任务层次 | 开始页提供继续阅读、打开、模板、最近/收藏、筛选和空态 |
| 手机与平板是否同一排按钮 | 固定 Row，大字号易挤压 | 主动作图标化，次动作溢出菜单，窄屏抽屉/宽屏辅助栏 |
| 顶栏、系统栏和键盘谁持有 | Dialog 没有完整窗口栏适配 | 窗口画满背景，单一安全区消费，显式浅深色系统图标 |
| 文档关闭等于退出工具吗 | 返回与关闭混杂、修改确认只有两项 | 区分退出工作台/关闭文档；保留、丢弃、取消，写入中不可退出 |
| 文件选择返回时还是同一份内容吗 | 导出回调读取当时的 current document | 捕获身份与修订；变化则拒绝导出，禁止保存错文档 |
| 搜索是否完整 | 只定位首个匹配，编辑无替换 | 大小写/整词、匹配计数、循环上下项、单次/全部替换、行号定位 |
| 操作能否撤销 | UI 与 Native Editor 各有历史 | 复用正文 owner；检查键盘与外部修订后的历史一致性 |
| 阅读偏好与编辑偏好混用吗 | 只有阅读字号和换行 | 分组持久偏好，编辑字号/行号/符号栏，阅读行距/宽度 |
| 最近记录清理会删文件吗 | 没有清理与收藏 | 仅清引用，明确文字，收藏与书签独立于磁盘源 |
| AI 可以修改选中的函数吗 | 仅全文修订 | 支持确切选区；身份/修订/区间/原文共同校验，应用为可撤销事务 |
| AI 面板打开后选区漂移吗 | 范围从实时 UI 派生 | 面板显示实际发送范围，发送时冻结，版本变化拒绝旧结果 |
| PDF 页码在加载时一致吗 | 页码渲染后才发布 | 发起翻页即更新逻辑页，清旧页文字，防止提取前一页 |
| Markdown 是展示还是执行 | 只基础着色，复用聊天渲染器可能带工具/远程媒体 | 文档专用安全投影；HTML/工具不执行，外链需显式动作 |
| EPUB 是否能作完整阅读器 | 无图片/CSS/导航元数据 | 解析导航与资源的扩展须有预算和兼容样本，不能冒充全文格式兼容 |
| 办公能直接操作当前文件吗 | 过去跳转控制台重新选文件，容易产生第二份文件事实 | Workspace 生成有界处理副本并携带 identity/revision；Router routeArgs 只读传递给 Compose DSL，执行仍归既有引擎 |
| 能否宣称 WPS 排版保真 | 原生仅结构抽取，真实布局依赖 LibreOffice 等 | 单列引擎可用性、许可证、格式往返与页面验收，不静默文本替代 |
| 写失败是否可能已写入 | 首版已保持未知状态 | 保留不可重放语义；所有新写入口也绑定事务恢复与可见错误 |
| 存储写任务是否可能倒序 | 多个 persistState 协程竞争锁 | 写入版本校验，旧快照不得覆盖新偏好；模拟调度测试 |
| 可访问性是否只是图标描述 | 原版按钮文字拥挤 | 48dp 触控、选中语义、内容描述、可滚动大字号、键盘动作验证 |
| 为什么不能现在标记发布完成 | 无真实设备/引擎/模型验收或发布签名证据 | 缺口保持开放，完成代码后提出具体可复核的设备验收范围 |

## 阶段计划与顺序

### 用户截图补充后的办公硬性验收

2026-09-18 用户提供四张 WPS 实际界面截图，并明确要求内置原生 WPS 水平的办公工具。
该要求扩大本轮完成标准，不能用原首版的结构阅读、跳转套件或外观接近抵消。

- Word：真实纸张和分页、页边距、页眉页脚、页码、段落与文字样式、列表、表格、图片，
  原位选取/光标/键盘编辑、排版重新计算、撤销与保存回读。
- Excel：可滚动缩放的二维虚拟网格、行列标题、单元格/范围选择、工作表标签、值和公式编辑、
  数字/日期格式、列宽行高、样式、合并、计算依赖与错误、图表、查找替换、保存回读。
- PowerPoint：真实页面比例、主题、文本框/图形/图片/表格/图表、对象选取编辑、幻灯片导航、
  备注、放映、撤销、保存回读；不把提取的文字列表当幻灯片。
- PDF：页面、缩放、搜索、选取、批注与导出；扫描件 OCR 必须区分可用环境和授权动作。
- 共用：精简顶栏、底部情境工具栏、正文优先、内嵌 AI 范围与操作审阅；保持 Kiyori Material 风格，
  不照搬截图中的推广浮层、云账号图标或不存在的服务。
- 兼容性：复杂样本保存前后验证结构、页面、字体和对象；不支持的对象必须保留且明确限制，
  不允许静默删除。真实引擎集成、许可证及设备验收是发布必需项。

新增 P4a 引擎选型/授权与构建可行性、P4b 原生宿主集成、P4c 三类办公编辑/保存兼容样本；
上述阶段未完成时，正式 Goal 仍为 active，不能以 UI 美化或可编译结束任务。

| 阶段 | 范围 | 验收信号 | 状态 |
| --- | --- | --- | --- |
| P0 调查/设计 | 上述调用链、Material/格式官方资料、能力矩阵与风险 | 每个关键取舍有源码/规范依据 | 已完成（研究与方案） |
| P1 状态与编辑基础 | 查找替换、定位、选区修订、导出身份、偏好/收藏/书签 | 纯逻辑与会话错误/并发回归通过 | 已完成（本地验证） |
| P2 Material 工作界面 | 开始页、顶栏、响应布局、目录/搜索/AI面板、分组设置、空错误加载态 | 构建通过；窄宽屏、浅深色和可访问性现场验收待进行 | 已完成（代码/编译） |
| P3 阅读与代码体验 | Markdown 安全预览、阅读导航、PDF 页码与资源、编辑器键盘/历史 | 样本与边界回归通过；输入法/页面实际验收待进行 | 进行中 |
| P4 办公闭环与能力差距 | 当前文件传递、原套件操作、结果回读/原件保护；评估完整对象编辑引擎 | 交接与 Kotlin 宿主合同已通过逻辑测试；真实 Office 样本往返、版面差异和 JNI 后端待实施 | 交接与宿主合同已实现，原生引擎待实施 |
| P5 发布准备与交付 | 完整 UI 流程、针对性 Lint/测试、Debug/必要发行构建、文档与精确审计 | 候选提交可复现、refs一致，必要发布验收逐项签收 | 待实施 |

每阶段只把已实现且验证过的内容标为完成，串行构建后再扩大到下一阶段。
不能为追求进度降级断言、静默替代格式或新增平行文件/模型/办公运行时。

## 页面与操作层级

- 开始页：返回来源、名称、设置；新建/打开主动作；继续当前文档；最近、收藏、按类型筛选。
- 文档页：返回、名称与修改状态、保存、更多；阅读/编辑切换；目录、查找、AI 辅助入口。
- 紧凑窗口：抽屉承载目录；搜索在内容上方；AI 独立可滚动面板。宽窗口提供并列辅助面板。
- 阅读：内容居中且限制行宽，字号/行距可调；章节前后、进度、书签；不让技术限制常驻占正文。
- 编辑：行列与选择状态、撤销/重做、查找替换/跳行；键盘出现时正文仍可见，非必要操作收起。
- 设置：阅读显示 → 编辑器 → 最近记录与隐私 → AI 与办公 → 格式说明。危险清理有独立确认。
- 办公交接：从工作台进入办公控制台时，先复制 Workspace 快照到私有 `office-handoff/<token>/`，
  控制台自动填入副本路径并明确“原文不会被覆盖”；副本不回写原文，结果必须另存后再回到工作台。
- 反馈：可恢复错误带下一步，非错误消息短暂展示；加载可取消则提供取消，提交中禁用重复动作。

## 验证、回滚与外部依赖

- 回滚按本轮精确代码/文档差异反向提交，私有偏好新增字段有缺省值，旧草稿可恢复。
- 不变更 application ID、协议、原文件，不替换文件管理、AI、Terminal 或 Office 的状态 owner。
- 文件操作、AI 请求、解析超限与版本冲突用可控 JVM 测试；格式用真实生成的有界文件样本。
- 标准命令为 `:app:testDebugUnitTest` 定向套件、`:app:assembleDebug`、文档/架构/正式准备检查。
- 实际 UI、SAF、真实模型、Linux Office、正式签名及许可证审阅未完成时不能宣称可正式发布。
- 设备安装/控制和外部付费服务需符合本项目已有授权边界；先准备可审阅产物及确切验收步骤。

## 研究依据

2026-09-18 核对官方入口：

- [Compose list-detail 自适应布局](https://developer.android.com/develop/ui/compose/layouts/adaptive/list-detail)
- [Compose 抽屉](https://developer.android.com/develop/ui/compose/components/drawer)
- [Compose 可访问性默认行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)
- [EPUB 3.3](https://www.w3.org/TR/epub-33/)

现有 `KiyoriSettingsTheme`、`KiyoriSettingsUi`、`CodeEditor`、`CanvasCodeEditorView`、
`EditorInteractionState` 与 `extensions/office_suite` 是具体复用依据；不新增未经验证的商用 SDK。

## 当前文件办公交接契约（P4 增量）

`DocumentWorkspace.prepareOfficeHandoff` 是唯一创建者。它只在文档没有未保存修改或未知写入结果时运行，
校验快照为普通文件并限制在 64 MiB 内，在应用私有目录建立随机 token 子目录，复制后比较字节数；旧交接目录
超过 24 小时才清理。`DocumentOfficeHandoff.routeArgs` 只包含副本路径、显示名、格式、原始 source、
identity、revision 和 `read_only=true`，不包含正文，也不授权 ToolPkg 回写。

Router 将这些参数传给 `Screen.ToolPkgComposeDsl`，宿主通过 `ComposeDslContext.routeArgs` 暴露只读对象。
办公控制台用 token/path/name 预填文件来源并给出原文保护文案；用户仍可手动改用其他路径。当前逻辑只证明
“交接与原件保护”成立，不证明 LibreOffice、Android Ubuntu、复杂 DOCX/XLSX/PPTX 对象或页面布局已经可用。

## P4b Kotlin 宿主合同增量

2026-09-18，从 `9761ee6c4bd95458d05557068aba12b2ec123379` 继续实现 `DocumentOfficeEngine`，
保留 Workspace 的文件所有权，不接入 UI 或伪造 native 后端。正式边界见
[原生办公引擎集成](../../doc-src/architecture/document_engine_integration.md#kotlin-宿主合同)。

- 显式办公线程、串行通道、锁后代际校验、不可中断 native 调用的生命周期等待、旧结果隔离。
- 瓦片 part/坐标/尺寸/缩放/缓冲区预算校验；命令能力限制；保存状态的原子占用与重复提交保护。
- 取消分为排队取消和已提交取消；已提交后未知结果保持 FAILED/UNKNOWN，禁止自动重放。
- 反向测试发现并修复同 dispatcher 下 `withContext` 返回未检查取消的问题；线程测试直接比较
  `Thread` 身份，避免协程调试名称影响判断。

本轮验证：`gradlew.bat :app:testDebugUnitTest --tests '*Document*Test' :app:assembleDebug --no-daemon --console=plain`
通过。XML 实际统计为 74 项、0 失败、0 错误，其中宿主 21 项；Debug APK 为 488,884,898 字节，
SHA-256 `ECC327ED4529B296DDA4781131283B981CD889D8F41E42AAFDD4225E6AEBE726`，
`com.kiyori / 45 / 0.1.0`，APK v2 签名验证与 `zipalign -c -P 16 4` 通过。

仍未完成：LOK 构建、JNI/回调、视口与瓦片缓存、输入法/选区、UNO 类型与状态、可靠私有输出事务、
Writer/Calc/Impress 实际页面和格式往返。fake backend 不代表 native 或设备证据，P4b 整体仍在进行中。
已发现开发机有 WSL Ubuntu 和足够构建空间；Windows NDK 不可直接在 WSL 使用，下一步核对 Linux
NDK/SDK 与宿主依赖，再建立固定源码构建入口。原生/设备/Release 保持 `verification_pending`。

## P4a 固定源码与构建预检

2026-09-18，宿主合同已提交推送为 `4255b5985da901e918eddcd3c09f67eb9a52c0e9`。继续调查后发现
WSL 已有可执行的 Linux NDK `29.0.14206865`、SDK 35 和 Build Tools 35，可复用且无需重复安装。
独立目录的完整 LibreOffice checkout 已核对为 `8221e31b3ac356a1623c672912a3d2b492f7e3d1`。

实际 `autogen.sh` 探测在 `CONF-FOR-BUILD` 因缺少 `fontconfig >= 2.12.0` 失败。新增
`tools/office_native_build/prepare.py` 与 source lock 汇总验证 commit、脏源码、许可证输入、NDK/SDK、
宿主命令/库，并在预检失败时禁止配置。实际预检还发现 flex、ant、xmllint、libxslt、nss、krb5 缺失。
上游 `COPYING.*` 与生成的 `instdir/LICENSE/NOTICE` 已明确区分；不将预期库清单当作构建成功证据。

宿主依赖安装已完成 apt 模拟：指定 10 个构建包，含依赖新增 29 个，不升级、不删除现有包。
根据当前安装授权边界已提交明确的授权问题，答复前不安装；源码锁定、预检、测试与文档继续进行。
原生核心尚未编译，P4a/后续 JNI、资源打包、真实格式与设备验收均保持开放。

本轮预检测试：`KIYORI_OFFICE_TEST_WSL=Ubuntu-26.04` 下
`python -B -m unittest ci.test.test_office_native_build` 共 11 项通过，包含只读真实 WSL 参数传递；
未设置该变量时 WSL 集成项跳过，其余 10 项可离线运行。实际缺依赖预检以退出码 1 明确失败，
没有把预期失败写成环境准备完成。文档目录更新后为 535 个 Markdown、0 问题。

## P4b LOK 绘制与命令协议

2026-09-18，从干净的 `3716de14a38fa76b9d979874c15753f0234eca2e` 继续。安装授权尚未答复，
本轮独立完成宿主协议对齐，不执行软件安装或设备操作。

- 固定 LOK `Document.java`/`LibreOfficeKitEnums.h` 明确区分 twips 与位图像素、RGBA 与 BGRA；
  瓦片请求已改为显式单位，并校验坐标端点溢出和缓冲区长度。
- 增加同一文档内的 renderRevision；加载时、绘制中和排队期间的失效回调均参与校验，旧文档回调被丢弃。
  changed 命令在释放办公通道前推进修订。该修订只标识渲染失效，不冒充文件已修改或已保存事实。
- descriptor 显式标识 Writer/Calc/Impress/Draw；未知纸张页数保留 null，工作表数量不伪装成页数。
- UNO 参数采用结构化类型与 JSON 编码，限制数量和输入/输出预算。核对固定源码
  `comphelper/source/misc/sequenceashashmap.cxx` 后确认 long 是 32 位，double 必须通过 any 包装。
- 新增跨线程回调测试稳定复现即时 launch 持有状态锁导致打开失败；改为锁内登记 LAZY、锁外启动，
  同时保留父 scope 取消与代际隔离语义。没有通过延长超时或吞掉回调来掩盖问题。

本轮仍不包含真实 JNI callback 解析、缓存/视口、颜色转换、格式往返或设备证据。原生构建依赖的
授权问题继续保持待答复，整体 P4 与 Goal 不关闭。

本轮最终验证：`DocumentOffice*Test` 共 37 项（Engine 29、Command 8），零失败；架构边界检查通过。
同一次串行 Gradle 调用完成 Debug 构建，耗时 5m 53s。APK 为 488884898 字节，SHA-256
`684BFA1D345CBBB7FA701C34DD07A2BFA5ABC78F9D18C2316AAD63586FC98BE0`，
签名与 `zipalign -c -P 16 4` 验证通过，身份仍为 `com.kiyori / 45 / 0.1.0`。

## P3 EPUB 目录与章节内定位

2026-09-18，从 `2c8271d358a02ff01f68f82523e4aca42d0e96d4` 继续；该办公宿主提交已通过
新鲜克隆检查并推送，远端 ref 一致。原生依赖安装问题仍待答复，本阶段推进独立的阅读能力。

目标：保留 EPUB 正式目录标题、分组、嵌套层级和同一文件内的锚点；解决查找只切换分段、
未把屏幕外匹配文字滚入视口的问题。参考 W3C [EPUB 3.3 导航合同](https://www.w3.org/TR/epub-33/#sec-nav-toc)，
于本日核对 toc、page-list、landmarks 的区别与 spine 顺序要求。

设计与反向审查：

- 不按 NCX playOrder 或文件名重新排列正文；EPUB 3 只读 toc，EPUB 2 由 spine@toc 定位 NCX。
- 锚点映射到已有分段和文字偏移，避免重新切章破坏旧进度与书签。新增目录不替代正文事实。
- 目录节点、层级、引用长度有界；仅记录实际引用锚点。外链、包外路径、缺失/重复目标明确失败。
- 标准 NCX 常带公共 DOCTYPE；使用不会取回 DTD 的 Jsoup 字符串解析，继续拒绝实体声明。
- Workspace 持有导航意图，递增序号避免连续点击时旧滚动完成回调清除新请求。
- 回滚点为本阶段精确差异；不迁移持久化格式，不写回 EPUB，不安装运行时或操作设备。

影响范围为 ArchiveReader、EPUB 导航解析器、内容模型、Workspace、阅读正文与目录 UI，
以及对应 JVM 测试和用户指南。验证计划为 EPUB 格式/恶意输入、旧正文投影一致性、导航并发测试，
文档检查和串行 Debug 构建。窄宽屏实际目录、滚动动画与字体变化仍需现场验收。

本阶段不包含图片、CSS、固定版式或 EPUB 全文搜索；真实 Office 引擎与格式往返仍待实施，
不能以这项阅读改进关闭 P4 或整个 Goal。

最终验证：全部 `*Document*Test` 共 101 项，零失败/错误（其中 EPUB 9、Workspace 24、Office 37）。
修改/撤销正文清除旧定位请求已纳入测试；先前 43 项定向结果不替代这次最终树验证。
Debug 构建 4m 15s 成功，正式准备与文档检查通过（535 个 Markdown，0 问题）。
APK 为 488884898 字节，SHA-256
`91F149D23CBA5BBD3C91B642BE69BDAE2601A7B5F3919D8FCF8F638A1E789F7F`，
`com.kiyori / 45 / 0.1.0`，签名和 `zipalign -c -P 16 4` 均通过。未安装 APK 或进行设备操作。

## P3 PDF 视口与取消资源

2026-09-18，EPUB 阶段提交 `c39ee7f6eb268523a1b83d21e235aaa2071f8236` 已通过架构边界、
新鲜克隆检查并推送，远端一致。继续修复 PDF 阅读的实际交互缺口：

- 原平移上限按整个视口乘缩放比例计算，可把纸张完全拖出视野；改为适页后纸张边缘的约束，
  缩回 1 倍时位移归零，横长页和纵长页分别按实际尺寸计算。
- 双指缩放保持触点下的纸张坐标；双击切换放大/适页，增加显式放大、缩小和适页按钮，
  视口裁剪阻止页面越过正文区域覆盖工具栏。窗口尺寸变化后重新约束位移。
- 加载、错误和位图按文件/页码隔离。同一文件的原生渲染串行，排队任务可取消；已分配但尚未
  交付 UI 的位图在失败/取消时回收，避免 withContext 取消交付后失去资源所有者。
  已发布位图由 Compose/GC 管理，不在可能仍被绘制时主动 recycle。

影响范围为 PDF Reader、纯几何模型及测试；不修改 PDF 文件或新增解析依赖，不操作设备。
回滚使用本阶段精确差异。验收采用几何不变量回归、代码生命周期审查和串行 Debug 构建，
实际 PDF 原生渲染、快速翻页、缩放手势与旋转屏幕继续标为 `verification_pending`。

本阶段最终验证：`DocumentPageViewportTest` 7 项通过，Debug 构建 5m 33s 成功；正式准备、
535 文件文档检查、APK 签名及 16 KiB zipalign 均通过。最终 APK 为 488884898 字节，SHA-256
`814209E41847064AD3F492910D089A205A0D65606553B997ABC01BBD5BC3AB8B`。
上阶段 101 项完整文档测试与本阶段 7 项定向几何测试是两次不同的验证，不合并冒充最终全量结果。

## P3 目录关闭与书签定位

2026-09-18，从已推送且干净的 `abaca45490a0762248bb253f779fb51def8b13e1` 继续。源码反向审查确认：

- 抽屉手势/Scrim 关闭只改变 DrawerState，没有收回 outline 呈现意图，下次点击目录会先执行一次无效关闭。
- 同章节书签只修改 readingOffset，没有驱动已存在的 ScrollState；在编辑模式点书签也不切回阅读。
- PDF 提取出的页内 AI 文本被普通章节目录消费，分段索引 0 可能被当成文档第 1 页。

本阶段复用现有导航序号机制，明确字符与像素坐标。导航完成前不保存过期的滚动采样，完成时提交
实际滚动位置；书签无效时明确提示。目录关闭回调同步窄屏意图，宽屏侧栏与其他面板不受误清除。
书签操作切入阅读；UI 不把 PDF 提取文本列作目录，Workspace 同时拒绝用普通章节入口改变 PDF 页码。

影响文件为 Workspace、EditorScreen、会话回归测试和架构契约；不改变书签 JSON 格式。
回滚按本阶段精确差异进行。验收覆盖同章节/连续书签、旧采样、位置夹限、非法位置及 PDF 导航隔离，
并执行串行 Debug 构建。Scrim/拖动关闭、宽窄屏转换、真实书签滚动保持待设备验证。

首轮本地验证：Workspace 27 项、来源合同 3 项均通过；Debug 构建 6m 2s 成功。
文档检查为 535 文件、0 问题，APK 签名与 16 KiB zipalign 通过；APK 为 488884898 字节，SHA-256
`1B3E8BA05544C361C41BD38FF19664B4BE7AAF064A8FD751935E8B23B800892C`。
本轮重新执行 Office 只读预检，源码/NDK 固定输入正确，但仍缺 flex、ant、xmllint、fontconfig、
libxslt、nss、krb5，`ready=false`；未执行安装或配置，不把该依赖缺口写为完成。

收尾审查补充：手动拖动取消自动定位时，也必须结束匹配的导航意图，否则后续进度采样会永久被
pending 状态拦截。字符定位改为按请求等待文字布局，像素/字符定位均在 finally 中收尾；
未测量时不提交虚构的实际位置，旧请求取消不能清除新请求。补充回归后重新验证最终树。

最终树验证：Workspace 28 项、来源合同 3 项，共 31 项零失败；Debug 构建 6m 24s 成功。
正式准备和文档检查通过，最终 APK 签名、16 KiB 对齐通过，包含新的阅读坐标类型。
APK 为 488884898 字节，SHA-256
`8505B10F83E182F0F78C14A260EE14ADD861ACFAD0090094E9FD04F90C2F95E9`。

## P3 Markdown 结构与阅读定位

2026-09-18，从已推送的 `ba21aa5b186af78fb5284e4f0b1620336c0ce240` 继续。当前渲染器按任意
三连反引号/波浪号切换代码状态，跨分段丢失状态，目录还会展示代码中的假标题。本阶段从完整原文
派生有界的块样式与真实 ATX 标题目录，保留原有物理分段、正文字符和书签索引；不改变保存格式。

围栏按 CommonMark 0.31.2 的同类标记、开闭长度、最多三个前导空格及尾部空白规则处理；
实现范围先闭合顶层围栏、ATX 标题、引用和列表的基础投影，嵌套容器、行内格式、表格和公式
仍另行实现。阅读投影提供 UTF-16 原文到显示位置映射，用于标题/搜索精确滚动与高亮。
投影不得执行 HTML/工具卡或请求图片资源；解析超限明确报错并保留可编辑正文。

影响范围为 DocumentModel、Markdown 结构/投影、EditorScreen、Workspace 和对应回归测试。
验证覆盖错误关闭围栏、长代码跨片段、假标题、CRLF/代理对、映射边界、目录刷新和资源预算，
然后串行执行 Debug 构建。回滚按本阶段差异进行，不迁移已有书签；实际排版、选区、手势和
原生 Office 保持待验收，不能用本阶段完成关闭总 Goal。

反向审查同时修复超长标题在续读分段中反复复制的内存放大；展示标题限制为摘要，正文不变。
标题尾部采用线性倒序扫描，避免长空白的正则回溯；标题行距随字号调整。新修订排版期间不向
目录、查找和 AI 当前段提供旧正文投影，只读格式直接消费当前内容所有者。

本阶段最终验证：全部 `*Document*Test` 126 项，零失败/错误，其中 Markdown 结构 13 项、Workspace
29 项；Debug 构建 5m 14s 成功。架构边界、正式准备、文档检查（535 文件、0 问题）通过。
APK 为 488884898 字节，`com.kiyori / 45 / 0.1.0`，签名及 16 KiB zipalign 通过，新投影/结构类
已在 `classes27.dex` 中核实。SHA-256：
`6FA4CF632945F99AC6DB045D76E1043AC886AA3ABD788FE5FAE1E364B06CA7A7`。
未安装 APK、操作设备或调用真实模型；阅读排版、选区、滚动与真实原生 Office 仍待现场验收。

## P4b 原生办公工作副本与私有输出事务

2026-09-18，从干净且已推送的 `f42f216c6e24d2f82cf1a536a8a8dbb24659bce3` 继续。
现有宿主接受任意绝对输出路径，仅比较字符串排除输入路径；后端报告成功后不检查实际文件。
该边界不能用于真实 Office 编辑。本阶段将文件准备/输出校验接入宿主，不提供伪办公页面。

- 后端只打开私有工作副本。宿主保存请求只选择格式，路径由私有目录所有者生成；不接受用户路径。
- 输入、输出均有大小和包结构预算；公共 ZIP 读取保护复用同一实现，校验实际解压长度与 CRC。
- 后端保存成功后复制为独立候选，验证 OOXML 主内容类型与关系，要求后端重新打开并返回类型、
  part/页面计数；校验通过后生成绑定来源身份/修订、文件大小与 SHA-256 的结果记录。
- 未确认输出保持隔离，取消不能证明 native 停止；进入后端后的失败不自动重试。进程重建只恢复
  已完成且指纹一致的记录，不把残留文件推断成成功。交付到 SAF/Linux 继续使用既有文件工具。
- 私有输出与原文保护不等于完整格式保真，未知对象、公式、字体和真实页面仍需 P4c 样本验收。

影响范围为 OfficeEngine、私有文件事务、共享 ZIP 读取与 OOXML 包验证及相应测试。先验证真实临时
文件、包格式、取消/未知结果/旧代际和记录恢复，再串行构建 Debug；回滚采用本阶段精确差异，
不改变现有用户数据格式，不安装依赖或操作设备。原生引擎编译、JNI 与 UI 接线仍未完成。

验证中新增的“查询 descriptor 期间切换文档”竞态用例首轮失败，已在分配目录和提交 native 保存前
再次核对代际。冻结源码后的 `*Document*Test` 共 150 项，零失败/错误/跳过；其中 OfficeEngine
40 项、OfficeFiles 13 项。覆盖工作副本独立性、无实际输出、类型错误、回读 part/页面变化、
密封文件变化、取消/旧代际、记录恢复、CRC 损坏、路径链接及 XML 声明/深度限制。

另外用编译后的 `DocumentOfficePackageKt` 在宿主 JVM 检查固定 LibreOffice commit
`8221e31b3ac356a1623c672912a3d2b492f7e3d1` 的六个真实 QA 样本，全部通过：

- `sw/qa/extras/ooxmlexport/data/1-table-1-page.docx` 与 `EmbeddedExcelChart.docx`；
- `sc/qa/unit/data/xlsx/PivotTable_CachedDefinitionAndDataInSync.xlsx` 与 `chart_hyperlink.xlsx`；
- `sd/qa/unit/data/pptx/chart_pt_color_bg1.pptx` 与 `predefined-table-style.pptx`。

样本、源 blob 提取记录、SHA-256 与探针保留在忽略的 `work/office-package-probe-f42/`，没有提交第三方
二进制。这是 OPC/ZIP 兼容证据，不是实际 LOK 打开、图表渲染、公式重算或保存往返证据。

Debug 构建 3m 21s 成功，架构边界、正式准备、文档检查（535 文件、0 问题）通过。APK 为
488884898 字节，`com.kiyori / 45 / 0.1.0`，签名及 16 KiB zipalign 通过；SHA-256：
`34523A75F77F02D3A4E3229852A0B0B82CE4237EAEC7D721955CF7995C981EA1`。
本阶段未安装依赖、APK 或运行设备；总 Goal 仍在进行中，原生后端与用户交付通路仍需继续实施。

## P4b 编辑与保存顺序、打开预备阶段

2026-09-18，从已推送的 `68e03c05cd30490d4f30920e4ef40fd9d7c1b365` 继续。先验证两项源码风险：
保存立即预约 SAVING，可能拒绝此前已经接收但正在等待瓦片绘制的编辑；新文档准备失败前已关闭
旧后端，工作副本的准备错误不应提前销毁旧资源。元数据校验也应先于改变活动代际。

计划为每个已接收编辑登记有界的完成凭据。编辑按接收顺序等待此前的编辑；保存预约后拒绝新编辑，
但等待此前编辑真实结束再进入文件事务，且等待时不占用 OfficeThread 通道。取消必须区分未提交、
已执行和结果未知；旧代际完成不能覆盖新文档。输入文件先准备验证，再关闭旧后端并转交副本所有权。

影响范围限于 OfficeEngine、来源校验、相关回归和引擎合同。验证包含已排队/取消/失败/并发保存、
已进入 native 后的取消、队列上限、代际切换与预备失败的资源归属，再串行构建 Debug。回滚采用
本阶段精确差异；不接入假 UI，不改变用户存储格式，不安装原生依赖或操作设备。

已完成上述宿主修复。基线 43 项 OfficeEngine 测试中的 3 项新复现均失败；修复后加上顺序、取消、
未知结果、槽位释放和资源转交回归，OfficeEngine 55 项全部通过。最终 `*Document*Test` 共 165 项，
0 失败、0 错误、0 跳过（3m 19s）。编辑队列上限为 64；保存等待发生在 native 通道外，已取消但
确定未执行的编辑使本次保存明确未开始，已确定执行完的编辑即使调用方取消也会纳入保存。

源文校验收敛到 `DocumentOfficeSource.validate`；准备新包失败不关闭旧后端，转交前失败清理新副本，
开始 native load 后的失败则保留副本直到真实 close。测试验证关闭期间取消不会提前删除仍被持有的文件。
架构边界、正式准备与文档检查（535 文件、0 问题）通过。Debug 构建 3m 13s 成功，APK 为
488884898 字节，`com.kiyori / 45 / 0.1.0`，minSdk 26、target 36；签名与 16 KiB zipalign 通过。
新 EditAdmission、EditOutcome、SaveNotStarted 已在 classes27.dex 核实。SHA-256：
`85A06C408071172531F8558A1498DC635FFD6AC094155305F7BE0075547746BB`。

进一步核对固定 LibreOffice 源码 `desktop/source/lib/init.cxx` 的 `DispatchResultListener` 和
`doc_postUnoCommand`：DONTKNOW 结果省略 success，普通通知没有宿主操作 ID，部分专用分支提前返回。
这些属于待接入 bridge 必须处理的真实约束，不能把 postUnoCommand 返回当成编辑完成；尚无 native
命令、页面编辑、格式往返或设备证据。原生构建依赖安装仍待已提出的授权问题答复，总目标继续开放。

## P3 Markdown 行内排版与链接

2026-09-18，从已推送的 `6a39241519f68eed67fa782e7bad7770305f8db1` 继续。真实 C++ 宿主探针确认
现有静态入口会将 `*`、`plain **`、`<br` 的尾部吞掉，`**unclosed` 的开头标记也已提前隐藏。
因此不直接复用聊天流式解析器；聊天结束收尾缺陷保留为独立修复项，不把它视为静态文件解析合同。

采用固定 `org.commonmark:commonmark:0.30.0` 的 AST 和 UTF-16 SourceSpan 派生行内视觉与原文映射，
复用现有 Material Text、完整原文所有者、物理分段和书签。官方 Maven 元数据、源码包与许可证已核对，
核心库无运行时传递依赖，Java 11/API 19 基线符合本项目；BSD-2-Clause 许可证随 APK assets 保留。
相较另写分隔符解析器，这一路径能复用成熟的嵌套、转义、实体与未闭合语法规则。

计划覆盖粗体、斜体、行内代码、链接标签与目标、转义/实体、跨分段样式和搜索定位。图片与 HTML
保持静态源文字，不自动访问资源。链接需显式检查目标后交给既有浏览器，离开前保留未保存草稿。
解析与投影限制结构复杂度和嵌套，超限明确报错；不截断后保存。验证真实 parser AST、恶意输入、
源文映射与跳转事务，再串行 Debug 和 APK 依赖/许可证核验。回滚只撤销本阶段差异，不迁移用户数据。

研究来源（2026-09-18）：[固定源码与 Android/Java 要求](https://github.com/commonmark/commonmark-java/tree/commonmark-parent-0.30.0)、
[Maven 0.30.0 POM](https://repo.maven.apache.org/maven2/org/commonmark/commonmark/0.30.0/commonmark-0.30.0.pom)。
官方 JAR SHA-256 为 `090F0A758AC2F4F51AA86DFF9DFF0FDF7403666D0EFD29F59886DC8E8B1EAC53`。

本阶段 `*Document*Test` 最终 179 项，0 失败、0 错误、0 跳过（3m 22s）；其中新增行内解析 12 项，
Workspace 31 项。覆盖真实 AST、600 组固定随机标点输入、未闭合语法、跨分段、数字实体、NUL、
嵌套限制、地址策略与草稿失败不得导航。完整架构边界、正式准备、文档检查（535 文件、0 问题）通过。

Debug 构建与依赖解析 2m 51s 成功，实际解析 CommonMark 0.30.0。2026-09-18 10:18:33 的 APK 为
479405333 字节，`com.kiyori / 45 / 0.1.0`，minSdk 26、target 36；V2 签名与 16 KiB zipalign 通过。
APK 中核实解析器 DEX、`org/commonmark/internal/util/entities.txt` 和 `assets/licenses/commonmark.LICENSE.txt`。
SHA-256：`D39BF7C414A5F587CAEA1230F3967F40F79E07DB92725C50EB5450E409E6E0AC`。

搜索仍匹配源文后投影高亮，未实现跨隐藏标记的可视文本检索。表格、公式、完整嵌套块、图片与书内
锚点仍待后续；本阶段不是完整 Markdown 排版引擎。未安装 APK、操作设备或调用真实模型，触控选区、
链接弹窗布局与跨页面返回仍待现场验收。原生 Office 后端及总 Goal 保持进行中。

## P4a 原生加载策略补丁

2026-09-18，从已推送且新鲜克隆通过的 `62421c995117a136c5990d53bd931c703de5a2b5` 继续。
固定上游 `desktop/source/lib/init.cxx` 的 Android 分支无视 `EnableMacrosExecution=false`，直接采用
`MacroExecMode::USE_CONFIG`；`UpdateDocMode` 仅存在于注释 TODO。故仅由 JNI 传选项不能证明禁用宏
和文档更新。必须将所需策略落实到 Kiyori 的固定源码补丁，并保留 MPL 来源与可重建输入。

本阶段为加载入口固定 NEVER_EXECUTE 和 NO_UPDATE，增加真正传递给加载器的 ReadOnly 选项供导出回读。
构建工具锁定补丁摘要、原文件和修改后摘要；默认检查保持只读，显式应用只接受指定基线或完整已应用
状态，拒绝额外改动、部分补丁、错误摘要及符号链接，不重置源码。没有构建依赖时仍可验证补丁应用，
但禁止继续 configure。验证包括真实临时 Git 仓库、固定上游源码补丁及串行 Debug 构建。

影响限于 native 构建工具、源码补丁、专项测试与引擎文档。回滚用单个已审阅补丁反向应用或新的干净
固定 checkout；工具不自动反向或清理源码。NO_UPDATE 不是禁止所有网络请求的证明，外部图片、嵌入对象
和引擎进程网络隔离仍需独立验收；未编译的补丁不能标成已在 APK 生效。

实际 WSL checkout 已应用且重复运行返回 applied，唯一差异为 `desktop/source/lib/init.cxx` 的
9 行新增、13 行删除，修改后 SHA-256 为 `bcc33a25c104c500ed03c14122a325123ad39dd9028eebf3c26b738110cc7374`。
真实预检仍因 flex、ant、xmllint、fontconfig、libxslt、nss、krb5 缺失返回 ready=false；未执行 configure，
未安装依赖，安装授权问题仍待答复。`KIYORI_OFFICE_TEST_WSL=Ubuntu-26.04` 下 16 项 Python 测试通过，
含真实临时 Git 应用/幂等/保留用户修改与真实 WSL 字面参数验证；PR CI 已通过 unittest discover 包含本套件。

正式准备、文档检查（535 文件、0 问题）通过，Debug 1m 32s 成功。APK 的 479405333 字节及
`D39BF7C414A5F587CAEA1230F3967F40F79E07DB92725C50EB5450E409E6E0AC` 摘要保持上一阶段一致；
本轮未改变 Android 运行时代码，不能将不变 APK 当作 LibreOffice 补丁已经集成的证据。

## P5 构建依赖已知漏洞

2026-09-18，原生加载策略候选 `4f4d8622ecb8f520c14271a74241a7d79a23b843` 新鲜克隆和卫生检查通过。
继续发布准备，GitHub Dependabot #3 当前仍开放，指向 WebChat 开发期间接依赖 nanoid 3.3.16。
官方 [GHSA-2v37-7h3g-55p8](https://github.com/advisories/GHSA-2v37-7h3g-55p8) 说明 customAlphabet /
customRandom 接收 size=0 会无限循环，3.x 修复版为 3.3.18。现有 PostCSS 的 `^3.3.16` 已允许修复版本。

继续核对官方 3.3.19 发布及 3.3.18...3.3.19 源码差异，发现后者还同步 ESM/CJS 的过大长度拒绝和
随机池失败清理，因此最终采用 3.3.19。计划仅更新锁文件中的 nanoid，不升级其他依赖、不新增 override 或运行时 API；使用干净依赖
安装、TypeScript/Vite 构建及受超时限制的真实零长度调用验证，再同步生成 WebChat assets 并串行 Debug。
检查候选树、普通推送后核对远端告警状态；若远端尚未重新评估，保留这一边界，不手动 dismiss 告警。
回滚为本阶段精确锁文件差异；生成文件保持忽略，依赖元数据和漏洞来源不包含项目私有正文。

已完成 `npm ci --ignore-scripts --no-audit --no-fund` 的 167 包干净安装；实际依赖链为
PostCSS 8.5.23 → nanoid 3.3.19。TypeScript 检查与 Vite 构建通过（331 modules），CJS/ESM 两个真实
入口各 9 项断言通过，包含默认/调用时零长度、拒绝 1025 长度、失败后恢复正常输出；每进程 5s 超时防挂死。
探针保留于忽略的 `work/probe_nanoid_security.cjs`，锁文件只有版本/官方下载地址/integrity 三行变化。
WebChat 生成 assets 同步后 Debug 35s 成功，正式准备及文档检查（535 文件、0 问题）通过。
APK 内 7 个 WebChat 文件与 dist 逐字节一致，V2 验签与 16 KiB zipalign 通过；APK 大小和 SHA-256
保持前阶段一致，证明这次开发依赖修复没有改变打包页面。远端告警状态以推送后读取为准。

## P4b 实际 LOK C API 与 JNI 通路

2026-09-18，从已推送的 `2d408a5ab1733031cb7b862559139914499e8e3e` 继续，工作区干净；远端
Dependabot #3 已于 `2026-09-18T03:56:39Z` 自动标记 fixed。原生系统依赖安装问题仍待答复。

下一增量实现固定 LOK C ABI 的真实调用与 JNI 边界：显式初始化返回核验、单办公线程、打开/关闭、
页面与 part 元数据、RGBA/BGRA 瓦片、同格式保存和独立 ReadOnly 回读。固定头文件来自锁定上游 commit，
保留 MPL 原文并核对摘要。上游 Java initializeNative 忽略 bootstrap 的 false 返回，本桥直接核验。
源路径使用 UTF-8 字节和百分号编码 file URL，不能用 JNI modified UTF-8 损坏中文/非 BMP 文件名。

该增量不在 UI 开放原生入口；库/资源打包与真实执行尚不具备。JNI 的可编译性和注入式 C API 测试
只证明宿主协议与内存边界，不能证明 LOK 格式兼容。未验证的 UNO 完成协议不公布编辑能力。先完成
核心 C API 的实际行为与错误路径，再接 JNI，最后按串行 Debug/ELF/符号及样本证据逐层验证。

已实现 C API 核心、JNI 原语和 Kotlin 声明；没有新增 UI 原生入口。固定头文件摘要与 MPL 已纳入
CMake 校验及 APK 许可证。真实 Linux 编译的 C API 套件 81 项断言在 ASan/UBSan 下通过；独立 JVM
以 `-Xcheck:jni` 验证 11 项边界断言（包括失败 bootstrap 后禁止 hook 与禁止重试）。与构建输入套件
合计 18 项 Python 测试通过。测试替身不等同于真实 LOK 或文档格式证据。

反向产物检查发现父 CMake 默认静态 STL，已只对办公桥改为复用 APK 唯一 libc++_shared，并以
version script 限制 8 个 JNI 导出。最终桥的 37 个 C++ 导入在实际打包运行时找到，两个退出注册
符号由 API 26 libc 提供；3 个 LOAD 段均为 0x4000 对齐。桥 SHA-256：
`DBFCD3F61E9CD8B9E60FE1C21992A0995F98527E382AC87757643EE16BB8CB02`。

最终串行 Debug 51s 成功，APK 为 479847879 字节；SHA-256：
`A12609F5EAE2EC5AD03E9B8A193638138BFE4554464D04D51B94E898661E1EED`。
V2 验签、16 KiB zipalign、MPL 字节核对通过。新增 JNI 宏和 loadLibrary 经源码审阅后同步稳定计数，
完整架构检查通过；正式准备与文档检查（535 文件、0 问题）通过。未执行原生 Office 核心编译、
设备加载、输入法、实时视口和保存往返，发布状态仍未达成。

## P4b 原生后端适配与失效同步

2026-09-18，从已推送的 `68d7ae75a6f724ef32e4721ca8dfab48e4c5515d` 继续，工作区干净。
本阶段把现有 JNI 原语适配到 `DocumentOfficeEngineBackend`：验证描述数组的类型/part/页框与边界，
核验像素模式和长度，按 native 单调失效计数通知 Engine，绘制途中变化不能发布旧瓦片。
poll 走现有串行通道，不创建后台线程或第二定时器；后续可见视口驱动此入口。关闭成功后清回调，
打开失败保留明确关闭责任。JNI 文件路径拒绝不可往返的 UTF-16，不用替换字符打开另一个文件。

构造和调用限定同一办公线程；生产适配从显式初始化成功的桥取得，测试使用替身 raw port，不能将替身
结果视为真实 LOK。未验证的编辑能力保持空集，宿主拒绝命令；没有原生 UI 入口。保留后续完整编辑目标。
验证包含畸形元数据、未知颜色、修订倒退/失效、关闭失败、跨线程、恢复视图和文件事务的集成回归。

## P4b 几何合同修正与失效轮询回归

2026-09-18，从 `68d7ae75a6f724ef32e4721ca8dfab48e4c5515d` 继续，接手上一轮未提交的后端适配。
先复核唯一失败项 `malformed type part dimensions page count and rectangles are rejected
without integer truncation`，结论是生产合同有误，不是夹具问题，按固定源码 `8221e31b3` 核实：

- `SwXTextDocument::getParts` 返回 `GetPageCnt()`，即 `SwRootFrame::GetPageNum()` 维护的
  `mnPhyPageNums` 物理页框数；`getPageRectangles` 遍历同一批 root frame 下级页框。因此 Writer
  的 part 数恒等于页框数。原实现要求 `parts == 1`，会拒绝一切真实多页 DOCX，属于关键路径缺陷。
- `SwRootFrame::MakeAll` 把 root frame 定位在 `(DOCUMENTBORDER, DOCUMENTBORDER)`（284 twips），
  `SwXTextDocument::getDocumentSize` 再加 `2 * DOCUMENTBORDER`，所以真实页框必然落在画布内。
  原实现只检查 `x + width <= INT_MAX`，放过了整页尺寸异常的元数据。

据此强化生产校验而不是放宽测试：页框改为必须落在 `values[3] / values[4]` 画布内（同时蕴含原
溢出检查），Writer 的 part 合同改为与页框数一致。绘制侧仍按单坐标系处理——上游
`desktop/source/lib/init.cxx` 明确 “Text documents have a single coordinate system; don't change
part”，`paintPartTile` 对 text 不切换 part。夹具同步改为 `parts = 2` 的真实形状，并新增页框
纵向越界用例。

`DocumentOfficeEngine.pollInvalidations` 补齐集成回归：串行通道排队（瓦片进行中不得进入后端）、
旧代际拒绝且不触达后端、保存事务期间不交错而是排队、关闭后拒绝、失效推进 `renderRevision`
使旧修订瓦片被拒。失效同步失败改为标记 `FAILED` 并停止渲染——无法证明瓦片新鲜度时继续绘制
会把陈旧内容当作当前内容发布；随后关闭仍须真实到达后端。

本轮验证：`:app:testDebugUnitTest --tests '*DocumentOffice*Test'` 共 95 项、0 失败 0 错误
（Engine 60、NativeBackend 14、Files 13、Command 8），日志 `work/document-office-backend-tests.log`。
此前同一命令为 90 项 1 失败。

## P4a 原生构建入口修复与首次成功配置

同日取得系统依赖安装授权（限 WSL `Ubuntu-26.04` 内的 10 个 apt 包及其依赖，0 升级 0 删除；
不涉及 Windows 宿主、APK 安装或设备操作）。安装后 `prepare.py` 预检首次
`ready=true`、`errors=[]`，commit `8221e31b3ac356a1623c672912a3d2b492f7e3d1`，
`source_patch=applied`，NDK `29.0.14206865`。

随后实际执行暴露两个真实阻断，均已在构建入口修复而非绕过：

- `autogen.sh` 没有 shebang：文件以 `:` 开头，再用 `eval 'exec perl -S $0' if 0;` 转交 perl。
  交互 shell 依赖 ENOEXEC 回退到 `/bin/sh` 才能运行，而 `wsl --exec` 直接 `execvpe` 会报
  `Exec format error`。改为显式 `/bin/sh` 解释器，参数仍是数组，不引入 shell 字符串解释。
- `configure.ac:341-346` 在 `WSL_DISTRO_NAME` 存在且 `PATH` 含 `mingw64`/`clangarm64` 时置
  `WSL_ONLY_AS_HELPER`，转为 Windows 构建路径并强制要求 `strawberry-perl-portable`。WSL 默认
  继承整个 Windows `PATH`（实测 56 条），其中 Git 附带的 `mingw64/bin` 触发该分支。构建输入
  不能取决于调用方所在的 Windows shell，因此 WSL 调用固定 Linux `PATH`；NDK/SDK 仍按绝对路径传参。

修复后 `--configure` 实际成功（退出码 0），生成 `config_host.mk` 与顶层 `Makefile`，
关键项为 `OS=ANDROID`、`CPUNAME=AARCH64`、`ANDROID_API_LEVEL=26`、`ENABLE_ANDROID_EDITING=TRUE`。
这是本项目首次真实完成 LibreOffice Android ARM64 配置；配置成功不等于编译成功或格式兼容。

新增 `--build` 入口只调用 configure 生成的顶层 Makefile 并限制并行度，不重复定义上游目标、
不打包、不复制产物；configure 失败时不得继续 make，避免在陈旧配置上产出无法追溯的产物。
构建工具测试由 11 项增至 19 项通过，新增解释器、固定 PATH 与构建入口三项回归。

原生核心编译、资源与字体生成、ELF/符号/16 KiB 核验、三格式真实显示与设备验收仍未完成，
`packaging_status` 保持 `not_integrated`。

## P4a 资源生成与共享运行时续接

2026-09-18，从干净的 `f6df70ce3` 继续，三方 main 与 libraries/terminal gitlink 已现场核对。
恢复的唯一 Linux make 先结束约 600 MiB 依赖下载，进入真实 ARM64 编译；核心 `.so` 尚未生成。
随后发现上游 `android/Bootstrap/Makefile.shared` 的合并核心命令显式使用
`-lc++_static -lc++abi`，与最终共享运行时合同不符。受控停止原进程并确认其所有编译子进程退出，
保留已生成中间文件后，应用锁定的 `0002-shared-cxx-runtime.patch`；真实 WSL 预检再次
`ready=true`、补丁状态 `applied`、无错误。该补丁仍为 MPL-2.0 修改，随资源来源提供。

- 核心链接使用 `-nostdlib++ -lc++_shared` 和显式 16 KiB LOAD 对齐。`--build` 传入
  `ENABLE_ANDROID_LOK=TRUE`，避开不由 Kiyori 使用的上游 Viewer APK、独立 Gradle 和 Lint。
  最终共享运行时的符号闭包仍需真实核心产物证明，当前不能宣称已完成。
- 构建入口支持多份逐文件锁定补丁，仅应用尚未应用的完整补丁；已有加载补丁不重放，部分补丁、
  额外差异、模式变化与链接仍拒绝。长构建改为持续输出日志，避免结束时才看到编译错误。
- 新增 `resources.py`，按固定上游资产规则生成直接访问/待解包两类资源及 bootstrap，
  记录输入/输出 SHA-256、尺寸、配置、字体与许可证；缺项和输入变化明确失败。
  第一次读取实际构建树时字体尚未生成，脚本明确拒绝且未产生输出目录。
- 上游 `lo_apkentry` 拒绝压缩条目，确定后续直接访问资源必须以 ZIP STORE 打入 APK；
  该要求已进入正式集成合同，尚未接入 Gradle 资源打包或生产初始化。
- 四张 WPS 截图已实际查看，仍作为真实纸张、网格、幻灯片和触控编辑的验收参照；没有将资源
  生成器或测试夹具计入 DOCX/XLSX/PPTX 的显示、编辑、保存或打印能力。

本增量定向 `ci.test.test_office_native_build` 与 `ci.test.test_office_resources` 合计 34 项通过，
显式 `KIYORI_OFFICE_TEST_WSL=Ubuntu-26.04`，无跳过。资源的 11 项测试使用真实临时文件和 Python
子进程，覆盖确定性清单、摘要、字体/许可证缺失、配置错误、生成中输入变化、输出保护、内部/越界链接
与失败清理；不构成真实 LOK 打开文档的证据。文档 535 个文件 0 问题，正式准备 PASS。
完整核心、最终资源包、ELF/符号、生产初始化、三格式视图、编辑和打印均保持待完成。

串行 `:app:assembleDebug --no-daemon --console=plain` 用时 1m39s 成功；重新配置 CMake 后 APK
保持原 482148493 字节、SHA-256 `C35DDA01B952D40112955BF2AB33B4256D388DAEAFB713154D820442398A8E5D`，
本轮核验 `com.kiyori / 45 / 0.1.0`、V2 签名与 16 KiB ZIP 对齐通过。相同 APK 说明本增量没有
新增运行时能力，不能作为资源已接入证据。办公构建目录已补入 CI full Android 范围，覆盖源码锁、
资源脚本和链接补丁变化；相关分类回归单独验证。随后从既有中间产物按新规则续编核心，日志位于
忽略的 `work/office-build-shared-20260918.log`，不与 Gradle 并行重编译。

候选审阅时修正了链接补丁的末尾上下文表示，避免 Git 把非 EOF hunk 当作文件结尾。
真实 WSL 的反向 `git apply --check` 通过，新增真实临时 Git 正反向应用回归；补丁后的源码摘要
没有变化，不影响正在编译的源文件。Windows 回归显式固定 `core.autocrlf=false`，按字节核验。

进一步追踪初始化发现 `cppuhelper/source/paths.cxx` 和 `desktop/source/app/appinit.cxx` 写死
`file:///assets/program/unorc`，因此在推送前纠正了最初把全部资产放入 `office/` 的设计。
生产资源保持 `program/share/unpack`，只有清单与许可证放在 `office/`；当前源码 assets 不占用
这些路径，最终 APK 合并仍须核对第三方资产。修订后资源回归通过。

真实构建树第二次探测报缺 breakiterator `.data`，后续源码核验确认该项是生成器的新缺陷：
当前 `CustomTarget_breakiterator.mk` 只生成 `.brk` 和 `OpenOffice_dat.c`，后者由
`Library_i18npool.mk` 链接，运行时 `udata_setAppData` 和 ICU 提供断词；Android Gradle 仍残留
历史通配复制项。已改为上游“存在则复制”语义并锁定三份依据源码，新增无历史 `.data` 回归。
再次探测进入真实必需项检查，当前尚缺 `instdir/program/services/services.rdb`，未生成输出目录。
进一步对齐现有 JNI 独立 profile：上游 `psp::getFontPath` 使用 `UserInstallation/user/fonts`，
故生成器将随包字体放入 `unpack/profile/user/fonts`，与 `hook_2(data/profile)` 及 bootstrap 一致；
回归同时验证旧路径不存在，避免资源有字节但运行时找不到字体。
