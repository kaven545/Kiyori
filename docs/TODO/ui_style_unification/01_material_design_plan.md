# 全应用 Material 设计方案与验收

## 2026-11-11 继续实施与完整工作树交付

当前用户明确要求继续全软件深度优化，并将此前未提交的改动全部审查、提交和推送。
本段取代下文历史阶段的“排除阅读器候选”交付边界；历史证据仍只证明当时隔离候选。
本轮基线仍为 `main@f971c31792915101e314dbaa0980c0534c440d90`，起点无暂存，
包含128个已跟踪修改文件及未跟踪阅读器、设计组件、工具和文档。终端gitlink不变。

执行计划：

1. 对照声明、路由、设置、Activity和扩展清单，审查公共设计层及全部页面族；
   检查控件真实触控范围、大字体、短屏/键盘、宽屏、状态与恢复动作。
2. 修复确认的布局与交互根因，复用现有组件和owner。优先检查工具正文、
   媒体列表操作、模型/扩展配置和浮窗；内容画布、终端和阅读正文保留专用排版。
3. 审查起点未提交的阅读器与构建/文档改动，纳入同一最终树。
   阅读器原版UI、进程与数据隔离继续沿用原专项，不将宿主主题强加到阅读器。
4. 完成整树定向/必要全量回归、架构和文档检查，再串行构建标准Debug APK；
   核对身份、签名、ABI、阅读资源与摘要。按精确清单审计并提交推送 `origin/main`。

依赖与风险：保留已有Compose ABI锁定，不升级依赖。扩大操作目标必须连同父容器审查，
避免挤压标题、误触或短屏不可达；表单限宽不限制日志、媒体与画布。
回滚以各独立提交的revert进行，不改用户数据或终端子模块。
设备安装、真实网络/模型/录音、OEM overlay、TalkBack和现场视觉没有本轮授权或证据，
保持 `verification_pending`。提交推送不等于关闭这些验收项。

2026-11-10，基线 `main@f971c31792915101e314dbaa0980c0534c440d90`，状态 `in_progress`。
本文件是本轮方案与验收入口；用户授权安装 skill、设计、实现、构建、提交与推送。
不操作设备、账号或发布。原有 30 个修改文件及未跟踪的 Legado 集成保留，
差异保存在忽略的 `work/ui-design-20261110/baseline/`，不混入本轮提交。

## 目标与边界

统一全部现有 Android 页面、工具箱及共用组件的 Material 3 视觉与交互，改善用途发现、
信息层次、字体缩放、触控与错误恢复。保留数据、导航来源、用户配色与分组、插件协议、
任务生命周期和状态 owner。以逐项证据代替“极致”这一主观完成标准。
独立阅读器的原版 UI 与未提交实现列为兼容边界，不恢复该开发任务或改写其待验收状态。
终端子模块独立，不修改 gitlink 或运行时。

## Skill 选择与源码结论

| 来源 | 固定提交 | 用途与限制 |
| --- | --- | --- |
| [skydashnet/material-design-3-ui-skill](https://github.com/skydashnet/material-design-3-ui-skill/tree/82783f76de4a5b08a60421cae935cf8de7ca1ee8) / MIT | `82783f76de4a5b08a60421cae935cf8de7ca1ee8` | 决策流程与 13 份主题参考；验证器只验证结构与规则存在，不能证明产品 UI 正确 |
| [mfskys/md3e-skill](https://github.com/mfskys/md3e-skill/tree/68033a55fa480943736d325539b009ef223b0e30) / Apache-2.0 | `68033a55fa480943736d325539b009ef223b0e30` | Compose recipes、token、API 与官方 samples 索引；稳定版 API 快照和 1.5 签名必须按当前依赖区分 |

使用 `skill-installer` 按固定提交安装至个人 skills 目录，不执行第三方安装器、不上传项目源码。
已读取两个完整入口及相关参考、验证器和主题生成器。`generate_theme.py` 有 MCU 0.2、
旧 MCU 与 HSL 三条路径，旧路径可能替换 variant 或近似生成；本轮不运行它覆盖品牌色。
自动发现从下一轮生效，本轮已通过读取应用规则。

官方依据，核对日期 2026-11-10：

- [Material 3 设计系统](https://developer.android.com/develop/ui/compose/designsystems/material3)
- [Material 3 发布记录](https://developer.android.com/jetpack/androidx/releases/compose-material3)
- [无障碍默认行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)
- [窗口尺寸分类](https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes)

仓库 Material 3 `1.5.0-beta01` / Compose train `1.13.0-beta01` / Kotlin `2.4.21`，
min SDK 26 / target 36 / compile 37.1；近期 Slider ABI 修复要求保留组合。
官方最新稳定 Material 3 为 1.4.0、最新 RC 为 1.5.0-rc01；不为设计改造无关升级依赖。

## 证据与设计决策

| 当前证据 | 影响 | 方案 |
| --- | --- | --- |
| Settings/Toolbox 域主题重复指定颜色与绝对字号 | 跨页漂移，覆盖用户字号 | 一个根 Typography；域主题投影语义角色 |
| `KiyoriTopBarGeometry.action = 40` | 连续顶栏动作难点中 | 48dp 点击槽、22dp 图案，核对窄屏标题与动作预算 |
| `ToolboxChips` 将导航做成胶囊，更多操作只在长按 | 用途与管理发现困难 | 统一名称、用途、图标与显式更多按钮，宽屏自适应列 |
| `AppContent` 以 `navItem == Toolbox` 启用工具主题，但图片三工具没有该归属 | 同目录表单上下文不一致 | 按实际目录识别呈现；保留稳定路由和专用正文排版 |
| 字段、设置行、弹层有局部尺寸 | 新页面继续漂移 | 扩展既有 token 与组件，逐模块修复，不机械替换全部尺寸 |

## 设计规范

1. 沿用 Kiyori 蓝色主操作、中性浅深表面与功能图标色。页面 `surface`、分组
   `surfaceContainerLow`、弹层 `surfaceContainerHigh`；前景与背景角色成对。
   浏览器中性 chrome、终端/代码正文保持内容语义差异。
2. 根字体和用户设置是唯一来源；标题、正文、标签各用对应角色。用最小高度和换行承接
   大字体，不能压缩字体解决布局。系统字体缩放继续生效。
3. 4dp 间距节奏、16dp 页面边距、24dp 分组间距、普通内容内距 16dp，密集工具可用 12dp。
   单列表单限制可读宽度，宽屏目录增加列数，列表详情保留上下文与原状态。
4. 形状：控件/字段 12dp、内容容器 16dp、模态 28dp；官方组件形状优先。用间距与表面
   建立层次，不把每一行卡片化，不用装饰渐变或阴影替代信息架构。
5. 图标 20–24dp、触控至少 48dp；主要 Filled Button，次要 Outlined/Text，删除有明确
   名称与确认。开关整行唯一动作，避免重复读屏。每个纯图标操作具备名称。
6. 加载说明任务、空态说明下一步、错误保留输入与结果；取消/重试来自原任务 owner。
   UI 不自动换模型、端点或后端。状态不能仅依赖颜色或动画。
7. Insets 只消费一次；IME 不遮挡提交；Back 先退弹层再退原来源；后台页面不抢占。
   调整窗口只改布局，保留输入、选择、滚动与任务。
8. Expressive 用于主要操作与反馈，密集列表、设置和阅读保持克制。按实际库核对 API，
   动画遵守系统设置，不引入第二主题或业务 owner。

## 覆盖清单与阶段

[页面候选清单](page_inventory.csv) 由 `tools/design/page_inventory.py` 生成，覆盖主源码的
Screen/Page/Dialog/Drawer/Sheet/Panel/Popup/Overlay 函数。它不是可达性或验收证明；
路由注册、动态插件、外部 Activity、WebView 与深层控件需要人工追踪。

完整的模块、工具分组、状态 owner、实现与现场验收边界见 [模块覆盖矩阵](02_module_coverage.md)。
完整工作树的入口清单包含82个原生路由、29个设置路由、9个Shell表面、15个宿主Activity与21份扩展UI。
另由阅读模块清单与集成审计覆盖29个阅读组件；二者不混为宿主Activity数量。

| 阶段 | 范围 | 验收重点 | 状态 |
| --- | --- | --- | --- |
| A | skill、依赖、清单与设计方案 | 固定来源、原差异保留、入口映射 | source_verified |
| B | 全局主题、栏、字段、弹层与状态 | 字号、对比度、触控、窄屏 | host_verified / device_pending |
| C | 工具目录、全部原生工具、DSL | 参数、结果、取消、错误、分组与快捷 | shared_ui_implemented / verification_pending |
| D | 首页/负一屏、AI/浮窗/工作流/记忆、扩展/市场 | 层次、主操作、会话恢复、子页 | shared_ui_implemented / verification_pending |
| E | 浏览器/阅读、文件/文档、音乐/视频/番剧/哔哩哔哩 | 内容密度、列表详情、窗口/IME/返回 | shared_ui_implemented / verification_pending |
| F | 全部设置、首启/许可/关于/帮助/系统入口 | 配置读写、全局主题与状态 | shared_ui_implemented / verification_pending |
| G | 回归、Debug APK、精确提交推送 | 测试、产物、候选树与远端 ref | host_verified / git_delivered / device_pending |

## 实施与当前证据

2026-11-10至11-11（Asia/Shanghai）：

- 根主题采用当前制品真实提供的 `MaterialExpressiveTheme` 与 `MotionScheme.expressive`；
  根内容前景显式跟随 `onBackground`，修复无Scaffold的深色页面黑字问题。
  设置/工具主题继承根字体与颜色，浮窗保留传入字体快照，播放器保留内容色并继承字体。
- 工具目录替换胶囊列表，显示用途与独立更多操作；主操作、分组、配色、稳定ID和持久化不变。
  图片三工具补齐工具域归属，表单/字段/分组/空态和图片生成底栏复用共享组件。
- 插件名称与状态使用换行布局；设置/角色卡/浏览器/音乐/B站普通文字采用根角色。
  权限详情可滚动、按钮独立且至少48dp；权限结果、网络、任务执行和状态owner不变。
- 设置首页保留54dp默认高度但允许大字体增高，替代原先固定行高；相应回归合同已更新。
  浏览器控制台沿用现有 `KiyoriLogger` owner，补齐基线遗漏的主题消费者快照。
- 局部图片底栏对共用导航组件的两条精确依赖写入既有依赖清单，不放宽整个UI包的依赖边界。
- 22项主题架构回归与4项架构边界回归通过。隔离候选的完整M03架构检查通过；
  主工作区额外阅读器结构仍由原专项负责，不能在本轮关闭其检查失败。
- 设置/角色卡保存/扩展环境/主题与共享布局定向回归77项通过；权限语义5项与当时7项共享布局通过。
  另一次Material布局回归42项中41通过，唯一失败是空态动作40dp，修复到48dp后相关布局回归通过。
  测试间有重叠，不把各轮数量相加成独立总数。
- 浏览器/媒体/共享布局回归62项通过，与前述轮次有重叠。隔离候选的主题/架构检查器完整回归141项通过，
  正式准备检查通过，候选文档检查598文件零问题。新增材质合同同步后需再刷新目录和检查。
- 隔离完整构建先后发现缺少本项目`.venv`、未激活的Ninja版本、Qualcomm SDK下载HTTP403。
  按既有环境入口激活工具链，并复用本机缓存中294项经锁文件逐项核验大小和SHA-256的公开SDK/源码输入，
  不更换端点、SDK、模型或后端；这些环境准备不进入产品提交。最终APK与Git核验仍进行中。
  所有未测现场仍待验证。

## 风险、回滚与验证

### 2026-11-11 完整工作树最终验证

本节是包含此前未提交阅读器集成的最终工作树证据，取代上文隔离候选的交付范围。
它不把公共组件验证扩展成全部页面或业务流程已经通过现场验收。

| 验证层级 | 命令或证据 | 实际结果 |
| --- | --- | --- |
| 应用 JVM / Robolectric | `:app:testDebugUnitTest`，`full-app-final-r2.log` | 5,005项、0失败、0错误、14跳过；跳过不计作通过 |
| 构建逻辑 | `:buildSrc:test`，同轮JUnit报告 | 37项、0失败、0错误、0跳过 |
| 生产组件测量 | `layout-final-r8.log` | 15项、0失败、0错误、0跳过；尺寸/主题/字体组合限于下节所列组件 |
| 阅读集成边界 | `:reader:testDebugUnitTest` 的11类定向选择，`reader-boundaries-final.log` | 33项、0失败、0错误、0跳过；原版全量2,818项仍为2026-11-06历史证据 |
| Python检查器回归 | 架构、主题与文档检查器，`final-checker-unit.log` | 161项通过 |
| 架构与源码合同 | `check_architecture_boundaries.py --phase m03 --base f971c31792915101e314dbaa0980c0534c440d90 --require-main`；`check_formal_readiness.py --repository . --require-main` | 完整工作树通过，未放宽feature互调或唯一owner边界 |
| 文档 | `check_documentation.py --repository . --base f971c31792915101e314dbaa0980c0534c440d90` | 600份文档、0问题；收尾证据补齐后再次核验 |
| 标准Debug构建 | `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，`assemble-debug-final.log` | 成功，6分1秒；308项任务，27执行、281最新 |
| 实包与固定阅读输入 | `audit_android.py`、`audit_integration.py`，`android-apk-final-r2.json`、`reader-apk-final.json` | 同一APK摘要、单Launcher、签名V2、16KiB对齐和阅读资产/组件审计通过 |

日志和完整本地报告保留于忽略的 `work/ui-design-20261110/`；它们不进入提交。
静态清单为313份文件中的488个声明候选、82个原生路由、29个设置路由、9个Shell表面、
15个宿主Activity和21份扩展UI源码。`review_pending`继续表示需要逐入口/状态实测，
不能由数量、主题继承、构建或测试总数自动改成已验收。

标准产物：`build/android/app/outputs/apk/debug/app-debug.apk`，786,452,275字节；
身份 `com.kiyori / 0.1.0 / 1`，minSdk26、targetSdk36、arm64-v8a、native模式。
SHA-256：`7531ac6bede3d1c7620585ee08e3977bd585698f606c9366127c6172efcad4b1`。
Android审计中的设备能力项仍明确为未验证，不把可打包解释为模型或推理现场成功。

提交前审计覆盖3,569个变更文件：未发现凭据候选、私密运行目录、链接或嵌套Git元数据。
唯一超过2MB的新增文件为来源锁中的漫画检测模型（11,120,765字节）；不是构建输出。
`libraries/terminal`工作树及gitlink保持不变。源码提交
`79bb92fcc59b9688b0b1d090ff397552f68e2681` 的候选链接检查为0错误/0警告，
`check_fresh_clone.py --repository .`通过；已推送`origin/main`并核对远端ref。
收尾文档记录随后单独补交；设备、真实服务与逐页现场不因Git交付自动通过。

### 本轮补充源码与布局审查

对广告规则动作、网页字号调节、设置与文件搜索、模型参数操作、图片提示词、
扩展搜索、历史提示关闭和消息定位器收藏补齐独立48dp区域。
消息定位器序号列由固定宽度改为最小宽度，允许长序号和用户大字体自然占宽，
保留原收藏/跳转回调；提示词折叠保留原内容和展开状态owner。

生产组件布局套件共15项，通过窗口配置与真实测量同步，验证280/320/600/840dp、
1/1.5/2倍字体、浅深主题的适用组合。番剧选集按纵向Lazy列表逐行滚动验证，
横向线路列表不被误选为选集滚动容器；解析动作按按钮角色定位，避免把输入框焦点动作计入。
断言保留真实尺寸、边界、相邻区域不重叠及原回调，未以减少项目或放宽尺寸解决失败。
实际渲染已检查工具目录、大字体提示词、选集分列、消息定位器与扩展搜索。

设计skill自审仅对应本合同与已测组件，不代表488个声明全部现场通过：

| 类别 | 结果 | 证据或未关闭边界 |
| --- | --- | --- |
| 任务与信息层次 | 2 | 工具名称/用途/更多动作分离，表单与结果保持原任务owner |
| 组件语义 | 2 | 按钮、独立管理动作、选择状态与原回调的宿主验证 |
| 语义token | 2 | 根主题/用户字体、主题消费者和架构检查 |
| 自适应 | 1 | 已测公共组件通过；全页面旋转、折叠与OEM窗口待验证 |
| 状态与恢复 | 1 | 本地回调与内容保留通过；真实网络/模型/媒体终态待验证 |
| 无障碍 | 1 | 已测触控区域与文字缩放通过；TalkBack/键盘/OEM触控现场待验证 |
| Expressive克制 | 2 | 统一动效与操作层次，保留正文/终端/媒体和原版阅读器的内容排版 |

### 回滚与现场矩阵

完整导入的暂存检查发现77个上游文件保留原有尾空白等格式，以及Git默认规则会转换
`libraries/reader/modules/web/index.html`的CRLF。沿用本仓已有固定第三方素材的字节保真政策，
仅在`libraries/reader/**`关闭自动换行转换与原版空白诊断，宿主自写的`embedded`适配和测试
显式恢复正常空白检查；本轮UI、构建逻辑与其他宿主代码继续执行完整检查。
不批量重排第三方源码、Markdown或运行时素材。最终暂存blob还需与全部工作区阅读文件逐字节
核对，确保同一源码在新鲜克隆后不会因Git过滤改变内容。

风险包括动作挤压标题、固定高度裁字、嵌套主题覆盖设置、窗口切换重建任务、重复安全区，
以及工作区 APK 含原有阅读器而候选提交不含该实现。分别通过生产组件测量、行为回归、
源码与最终树核验；回滚使用独立 revert，不回退用户资料和起点未提交改动。

矩阵：320/360/600/840dp 与断点邻近值，浅/深主题，字号 1/1.5/2，长标题、空/加载/错误/
成功/禁用、多选、滚动与 IME。宿主截图只证明所测状态，真实触摸、TalkBack、OEM 系统栏、
折叠姿态、真实网络/相机/模型/媒体现场保持 `verification_pending`。

先定向验证，再串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，
核验标准 APK 身份、版本、ABI、SHA-256 与打包规则，运行文档检查和目录更新。
只提交本轮允许清单并核对 `origin/main`；未满足项不得因全局主题改变自动标为完成。
