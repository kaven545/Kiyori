---
fork: https://github.com/Kiyori-CN/Kiyori
upstream: https://github.com/AAswordman/Operit
status: in_progress
baseline: 12f33da6
legacy_design_reference: 24a2dfa91f0a4166dc58e5c4732d11861173f766
---

# Kiyori 产品壳与 AI 融合计划

## 当前进度

### 2026-10-19 AI 抽屉快捷访问与记忆双入口

- 起点：`main / 86792d990ccdcf1f882cc71ad22562105f4f16f6`，工作区干净；用户要求完成实现并全部提交推送。
- 目标：记忆默认保留在 AI 助手下方且工具箱同时存在；工具箱长按添加快捷访问，AI 抽屉快捷项
  长按打开同款底部抽屉，支持移除、置顶/置底、前移/后移和配色。
- 设计：沿用 `ToolboxPreferences`，新增 `ai_drawer_shortcuts_v1` 稳定 ID 列表，缺键默认记忆，
  显式空列表尊重用户移除；快捷顺序独立于常用及分组，颜色共用原工具色板键。
  从唯一工具目录投影可用入口，停用时隐藏而不删除配置；文档/音乐委派 Shell 原 owner，
  页面型工具复用 AI 一级子栈，动作型扩展仍走原防重与权限链。
- 范围：偏好及合并、工具箱菜单、快捷列表与长按抽屉、共享行长按语义与图标颜色覆盖、Shell
  接线、定向测试和权威文档。固定三项、底栏几何、工具业务/数据、插件启停与数据库不变。
- 风险与回滚：写入在 DataStore 事务内重算，保留并发新增和停用 ID；读写失败可见，不写空值兜底；
  自身移除保存后仍等待菜单退出动画。撤销本轮代码即可，新增显示偏好键不接管任何业务事实。
- 验收计划：默认与移除持久化、并发去重、隐藏 ID 顺序、配色与常用隔离、旧引用合并、
  点击/长按语义及深浅色大字体布局、导航子栈；文档/架构检查、串行 Debug 与实际 APK 审计，
  候选提交新鲜克隆、推送并核对远端。真机触控/Back/TalkBack 保持 `verification_pending`。
- 结果：实现完成。`ToolboxPreferencesTest`、`AiDrawerShortcutsTest`、`MemoryLibraryPluginTest`、
  `OperitNavigationIntegrationTest`、`KiyoriTopBarLayoutTest` 等定向 Android 测试通过（构建任务
  `:app:testDebugUnitTest` 成功）；架构边界单测 124 项、文档检查（576 文件/0 问题）、正式准备检查
  和 `git diff --check` 通过。串行 `:app:assembleDebug` 成功，APK 已核对为 `com.kiyori`、
  `0.1.0 / 1`、`arm64-v8a`、单 signer，SHA-256 为 `A13F6C90B598C9C6EC9A5FBC0C3D5B432CE84BEA62DD3F9EDB2D43AA4CFA019A`。
  提交与 `main` 远端核对完成后，真机触控、Back、TalkBack 仍保留 `verification_pending`。

### 2026-10-09 工具箱默认分组与文档设置入口整理

- 目标：工具箱显示“文档、音乐”，初始常用仅这两项；默认用途整理为影音阅读、文本处理、AI 助手、开发调试、设备管理、未分组；移除全局文档设置入口、子路由和搜索索引。
- 基线与授权：干净 `main@689c1930`；本轮全部提交推送。复用原目录、DataStore 和文档 owner，不清除已有常用、归属、顺序、颜色和折叠。文档内部设置继续由其 Host 持有。
- 计划与风险：目录和默认配置 → 删除设置接线及旧保存栈显式迁移 → 偏好兼容/导航/搜索回归 → 文档与 Debug → 提交推送；稳定工具和组 ID 不更名，新增系统组重名不能使旧自定义布局无法读取，未知路由仍报错。回滚使用独立修复提交。
- 验证：同轮 9 套件 63 项全通过，覆盖默认值、旧自定义同名组、空常用、保存归属、旧设置栈迁移、设置搜索与返回；完整 Debug 和独立 APK 审计通过。文档、正式准备检查通过；完整架构仅剩起点已有历史抽屉 `ARCH041`，本轮增量无新增问题。产物及构建证据见[文件管理专项](../mt_file_manager_replica/index.md#2026-10-09-图片切换闪烁与分类快捷页拉链)。设备显示与返回交互保持 `verification_pending`。

### 2026-10-09 崩溃与搜索扫码页面修复

- 目标：修复 ObjectBox `DB's last entity ID 11 is higher than 6 from model`；搜索与扫码内容避让状态栏，搜索删除预设词并对齐浏览器全屏历史管理。
- 基线：`main@8330b78ab7a3aa77f627e1902a81fe6298cfd6e7`，开始时工作区干净。仅修改上述功能及必要构建、回归与契约，不清除数据库、不变更首页图标、不升级依赖。用户已授权提交推送；回滚使用新修复提交，不重写历史。
- 根因：构建目录迁移后处理器默认推断落入 `build/android/objectbox-models/default.json`，生成新的实体和属性 UID；原 `apps/android/objectbox-models/default.json` 的最后实体 ID 仍为 11。两页位于全屏 Shell overlay，原实现均未消费顶部安全区。
- 阶段：显式绑定原模型与增量输入；对齐搜索历史和扫码交互；真实 native 数据库兼容回归、搜索/导航/识别测试、文档检查；串行 Debug 构建与产物核验；审计候选提交并推送。
- 实现：kapt 显式固定原模型路径及增量输入，原 schema 文件零改动；公共 UI 层提取浏览器既有历史标签、管理动作和模态宿主，设置/浏览器/音乐共同引用，尺寸配色与浏览器原实现一致。设置历史独立 DataStore，提交/选中结果时记录、最近优先去重、50 条上限、暂存删除/完成/返回取消、清空确认与可见错误；无预设词或输入提示词。
- 扫码：页面安全区与 56dp 顶栏、结果及操作共同滚动、旋转保留结果、返回先重扫、永久拒绝和无闪光灯提示、相册返回识别互斥，以及图片选择器/缩放/灯光错误反馈；沿用原相机、离线识别及浏览器 owner。
- 回归（2026-10-09，Asia/Shanghai）：最终 9 个 JVM suite 共 62 项，0 失败/错误/跳过，包含模型全部实体/属性/关系 ID 与 UID、固定旧模型的 native 数据库重开/更新、旧记忆及关联正文/候选保留、搜索历史事务/去重/删除/真实文件重开/损坏保护，以及设置导航、扫码、浏览器/音乐搜索。Windows 的 DataStore 1.0 `File.renameTo` 不支持替换已有文件；事务语义由 DataStore 测试实现验证、文件序列化由真实 DataStore 初写/重开验证，Android 原子覆盖仍待现场验证，不通过修改生产存储绕过该主机限制。
- 正式准备检查、完整架构检查 `phase=m03`、语义主题/日志边界 4 项正反测试及文档检查（570 文件、0 问题）通过。审阅后移除音乐→浏览器的两条已消失依赖，登记公共历史组件、日志调用和设置历史存储；未扩大跨层例外。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain` 通过。2026-10-09 20:07:48 生成标准 APK，586,156,414 字节，SHA-256 `fa5b2cc302540e233b8161413df6e123054f57386dd2bb6b2d68618fb62f9f66`。独立 `audit_android.py` 核验 `com.kiyori / 0.1.0 / 1`、native/ARM64、V2 签名、70 个 native 库的 ELF/ZIP 16 KiB 对齐、唯一 C++ runtime、符号闭合、搜索 JNI/DEX 和两个辅助 APK；报告位于忽略的 `work/settings-scanner-repair-apk-audit.json`。
- 实包反编译：`apkanalyzer dex code --class com.ai.assistance.operit.data.model.MyObjectBox --method 'getModel()[B'` 确认 APK 中 `lastEntityId(11, 3712699051976894545)`、index 13、relation 10。分析工具旧启动器误判 JDK 27 时，仅设置该进程 `SKIP_JDK_VERSION_CHECK=1` 后运行同一合同 JDK，未替换工具链；实际反编译成功。
- 交付：本轮精确清单提交推送 `origin/main`，候选树卫生与新鲜克隆检查后核对远端；终端 gitlink 与工作树不变，不发布安装包。现场状态栏、键盘、大字体、相机与原设备数据库覆盖升级保持 `verification_pending`；本地构建与 native 测试不等于用户设备验收。

### 2026-10-09 设置全屏搜索与扫码

- 目标：接通设置首页第一搜索与第二扫码入口，搜索某个设置并进入原页面；扫码支持完整全屏交互与共享浏览器接线。第三更新入口保留空点击，原图标顺序、尺寸和间距保留。
- 基线与授权：实现从干净 `main@7411a0cf89e0dc5ef460338c188e95db12ae6182` 开始，初始不提交、不推送；用户在 2026-10-09 收尾时明确授权本任务全部提交推送至 `origin/main`。不发布、不操作设备；回滚按本轮独立提交处理，不涉及偏好或数据迁移。
- 阶段计划：核对现有设置/浏览器所有权与全屏搜索模式；实施目录投影、原路由与页面；实现相机/相册离线识别、权限与结果交互；行为测试、架构/文档检查及串行完整 Debug APK 验证。
- 实现：设置导航新增 `SEARCH` / `SCANNER`，全屏搜索复用 `KiyoriSearchTopBar` / `KiyoriSearchField`，设置条目由现有目录投影。扫码引入 CameraX 1.6.2 的 camera2/lifecycle/view，复用 ZXing 3.5.3；新依赖仅负责相机兼容、对焦、缩放和生命周期，不新增在线识别或浏览器 owner。
- 设计来源：当前原生全屏网页/文件搜索与共享顶栏为页面参考；扫码参照 Android 官方 CameraX 生命周期与图像分析方案，使用取景遮罩、对焦、缩放、灯光、相册及结果确认模式。官方资料核对日期为 2026-10-09；来源为 [CameraX 稳定版](https://developer.android.com/jetpack/androidx/releases/camera)及[图像分析](https://developer.android.com/media/camera/camerax/analyze)。
- 风险与现场验收：不同设备后置相机、权限拒绝/撤销、暗光/反光/细小条码、相册大图、横屏/大字体、灯光/缩放、返回与浏览器来源均保持 `verification_pending`。相机初始化失败可重试，识别正文不写日志，非网页协议不执行。
- 本地验证（2026-10-09，Asia/Shanghai）：加载 `tools/cross_platform/activate.ps1 -Platform Android` 后，`:app:testDebugUnitTest` 定向执行设置目录、搜索排序、设置会话返回、扫码识别与网址安全的 5 个 suite，共 44 项，0 失败、错误或跳过。完整 `check_architecture_boundaries.py --repository .`、主题与日志边界 4 项正反测试、`check_formal_readiness.py --repository . --require-main` 通过。首次未加载受管环境的 Gradle 入口因未发现 JDK 27 停止，随后已由上述成功验证闭合。
- 最终构建与产物（2026-10-09，Asia/Shanghai）：串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（40s，239 项任务），单启动器、脚本代理和播放器打包检查通过。标准 Debug APK 生成时间为 14:39:55，大小 578,959,479 字节，SHA-256 `bb5ff51e1f1f62267389ece36b7204dc8aa8c36cb29ed51af1cb4c10662390c3`；最终构建复用该最新产物，独立审计确认 `com.kiyori / 0.1.0 / 1`、native 模式、minSdk 26、targetSdk 36、ARM64、V2 签名、70 个 native 库的 ELF 及 ZIP 16 KiB 对齐、唯一 C++ runtime、动态符号闭合、搜索 JNI/DEX 与两个辅助 APK 的版本/签名。审计入口为 `tools/cross_platform/audit_android.py`，报告保留于忽略的 `work/settings-search-scanner-closeout-20261009/apk-audit.json`，不提交安装包或临时报告。
- 收尾状态：实现与本地验证完成，设备交互保持 `verification_pending`；本轮全部 28 个相关代码、测试、配置与文档路径纳入独立交付，`libraries/terminal` 干净且 gitlink 未变。文档检查以起点 SHA 执行，568 个文件、0 问题；提交后执行候选树卫生与新鲜克隆检查，推送后核对本地、跟踪及远端 ref。未运行全量 Lint、Release、设备或远端 CI，不更新内测 Release 附件。


### 2026-09-28 AI 与音乐左抽屉文案和行距微调

- 目标与范围：AI 抽屉品牌右侧与返回 AI 首页的列表项统一显示“AI助手”，移除“AI功能”分组标题；AI 与音乐共用的单行导航项略增高并缩小间距。
- 方案：复用已有助手标题资源，仅在 AI 抽屉投影名称；共享导航行最小高度由 40dp 增至 44dp，内部上下留白由 5dp 增至 7dp，外部上下留白由 4dp 缩至 2dp，相邻行间距由 8dp 缩至 4dp。
- 非目标与风险：不修改路由、点击行为、图标、三列快捷入口、底部动作栏和其他页面；保留大字体自适应增高。主要验收风险为设备实际观感。
- 基线与回滚：`main@72c5c0bbd402be710ecd3be1ad8b4f5c8582c152`，开始时工作区干净；可按本轮精确差异撤销，无数据迁移。未授权提交、推送或设备操作。
- 计划与验收：已核对共享组件仅由 AI 与音乐抽屉调用，完成两处文案、行距修改及契约同步。`git diff --check` 与 `.venv/Scripts/python.exe -B ci/script/check_documentation.py --repository . --base 72c5c0bbd402be710ecd3be1ad8b4f5c8582c152` 通过（542 文件，0 问题）。
- 构建证据（2026-09-28，Asia/Shanghai）：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（4m40s，239 项任务）；Debug 单启动器、脚本代理及播放器打包检查通过。`apps/android/build/outputs/apk/debug/app-debug.apk` 为 588,977,898 字节，生成时间 17:48:23，SHA-256 `7ADA5B513969FAAC01DDD9ED8C4C00191C0F2C2DA6AFE26D274F4C3E2433038F`；元数据为 `com.kiyori / 45 / 0.1.0 / debug`。
- 交付状态：本地修改与构建完成，未提交、未推送；未安装或操作设备，设备视觉、大字体及触控验收保持 `verification_pending`。

### 2026-09-19 工具箱显示偏好与插件分类实施

- 用户继续上一轮方案；基线为干净 `main@2f861679d629e4d58c0949428a38a09847406bf3`。沿用本任务最终提交推送要求，不操作设备、不改变插件执行与安装模型。
- S1：移除随机配色，默认中性灰，长按设置单项主题颜色，设置页提供确认后清除自定义颜色；复用 `ToolboxPreferences`，验证重建和成员变化后的稳定性。
- S2：单层自定义分组、归属覆盖、分组顺序、未分组，以及原分类顺序兼容；复用目录入口 ID 和同一 DataStore，覆盖重名、删除含成员组、并发更新、停用插件和搜索排序。
- S3：插件用途分类与筛选，保留技术类型 Tab 和包级安装身份；缺失元数据明确归入未分类，不从首个子脚本推断整个插件。
- 每阶段执行相关行为测试及串行 Debug 构建，再推进下一阶段；最终审查差异、文档、架构、候选提交和远端。回滚以本轮独立提交为边界，旧偏好键和身份保留，新增偏好必须兼容缺省值。
- 现场验收：默认/自选颜色在深浅主题下的对比度，长按菜单、颜色与分组抽屉返回、大字体、分组拖动/批量移动和插件导入更新，均保持 `verification_pending`。
- 阶段验证：S1 的 16 项工具箱测试与 Debug 构建通过（3m1s）；S2 的 22 项事务/目录测试与构建通过（2m59s）；S3 可选 manifest 用途字段、插件筛选与工具箱默认归属的 32 项测试及构建通过（3m24s）。三个阶段均为 245 个 Gradle tasks。
- 最终验证（2026-09-19，Asia/Shanghai）：补充并发重名创建、损坏配置保护、用途搜索、失效弹层清理及大字体按钮换行后，5 个 suite、34 项测试全通过，0 失败/错误/跳过；串行 Debug 构建通过（2m12s，245 tasks）。完整架构检查通过，M-04C 正反夹具 2 项通过；正式准备及 537 份文档检查通过。导航目录仅投影可选 category，审阅后同步源码指纹，不扩大 import 或所有者范围。
- Debug APK：`2026-09-19 14:19:15 +08:00`，583,685,083 bytes，SHA-256 `81c74d92431c52831eb517b7e2b50109bc770311004d9516f148f70244a8e746`；`com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36，V2 签名和 16KiB ZIP 对齐通过。未运行完整 Lint、Release、设备或远端 CI；现场交互继续保持 `verification_pending`。
- 交付：本轮 29 个文件组成独立提交，包含显示偏好、管理抽屉、分类投影、测试、架构指纹与文档；`libraries/terminal` 未修改。沿用用户提交推送授权，候选提交进行新鲜克隆与 Markdown 链接检查，推送后核对远端 ref。

### 2026-09-19 底部抽屉返回与工具箱布局统一

- 目标：修复系统返回不能关闭底部抽屉，恢复对话历史左右 16dp 对称边距及标准初始高度；工具箱标题对齐设置页，分组使用独立卡片和灰色展开箭头。
- 基线：干净 `main@c3ca09c0a992e9558fa33f3df7cea918473acb2e`。用户授权本轮提交推送；不操作设备、不改变数据格式和工具执行所有者。
- 调查：共享模态宿主及其调用文件共 24 个，以及包环境变量独立 Dialog、浏览器/文件管理固定三行菜单均纳入检查。三个 Dialog 宿主禁用了窗口 Back，却依赖 Activity 的 BackHandler；实际 Compose UI 1.11.4 的 `DialogWrapper` 窗口回调字节码确认禁用时只消费 Back、不调用关闭请求。历史右边距为 40dp，菜单另设 85% 高度。浏览器嵌入抽屉继续沿用 Shell 的来源返回与批量模式优先级。
- 方案：窗口 Back 交给原有关闭入口，统一保留确认、保存防重和退出动画；标准抽屉复用现有尺寸策略、圆角、表面、遮罩与安全区。历史快速滚动限定在边缘轨道内，避免扩大列表留白或覆盖更多按钮。工具箱复用设置页 Header、分组 Card 和主题颜色，分组间隔 14dp，保留搜索、常用及折叠状态所有者。
- 阶段：源码调查、实现、反向审查与本地验证完成；本轮独立提交交付 main，设备体验保持 `verification_pending`。未实施下一节的配色/分组方案。
- 验证（2026-09-19，Asia/Shanghai）：`:app:testDebugUnitTest` 的共享抽屉、环境变量策略、历史呈现、工具箱及其子工具回归共 35 个 suite、293 项，0 失败/错误/跳过（4m14s）。两项 M-05A1 架构检查器测试通过；首次完整架构检查发现工具箱新增设置主题消费者，审阅并同步精确登记及测试夹具后，完整 `check_architecture_boundaries.py --repository .` 通过。`check_formal_readiness.py --repository . --require-main`、`check_documentation.py --base c3ca09c0a992e9558fa33f3df7cea918473acb2e`（537 文件、0 问题）与差异检查通过。
- 最终构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 通过（2m43s，239 个任务）。Debug APK 为 `2026-09-19 13:45:58 +08:00`、583,685,083 bytes，SHA-256 `9490defe6a276cc4c9556bc58643b6d96402751abf35edca1a8759de90faf570`；`com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36，V2 签名及 16KiB ZIP 对齐通过，ripgrep 与 shell launcher 存在、无 `libsudo.so`。完整 Lint、Release、设备与远端 CI 未运行。
- 风险与回滚：窗口返回、嵌套确认、键盘、连续 Back、横屏及大字体需要设备复测；本轮独立提交可回退，不涉及数据迁移。设备验收保持 `verification_pending`。

### 2026-09-19 配色与分组设计依据（历史方案）

以下为上一轮仅设计时的源码快照与建议；用户随后要求继续，实施状态见本页顶部“工具箱显示偏好与插件分类实施”。历史事实不代表当前实现。

#### 配色稳定性与自定义分组后续方案

源码事实：`ToolboxPage` 使用 `rememberSaveable` 的随机会话种子；
`buildToolboxPaletteAssignments` 为常用和分类重新满足组内无重复条件，成员改变会使旧工具换色。
`ToolboxPreferences` 目前只保存常用、分类内顺序与折叠；`ToolboxCategory` 是固定枚举，
新注册工具没有内置映射时统一进入“扩展工具”。`NavigationEntrySpec` 有稳定入口 ID 和来源包，
但没有用途分类字段。扩展管理的脚本 Tab 已按 `ToolPackage.category` 分类，插件 Tab 尚无分类筛选。

建议采用以下产品规则，确认后分阶段实现：

| 事项 | 建议行为 | 原因与边界 |
| --- | --- | --- |
| 默认外观 | 中性灰胶囊底色、正常对比度的灰色图标、中性主文字；按压、焦点和禁用态各自明确 | 减少视觉噪声；可用图标不能使用禁用态低透明度 |
| 单项配色 | 长按工具增加“设置颜色”，提供“默认”及共享主题色板；选定后保存稳定颜色 ID | 同一工具在常用、分类、搜索、管理抽屉保持一致，明暗主题解析同一语义色 |
| 颜色稳定 | 启停、重排、重新进入、进程重建及安装其他工具不改变已有颜色 | 取消自动重排颜色与组内无重复强约束；允许用户主动选同色，不能为消除重复改用户选择 |
| 批量外观 | 工具箱设置提供默认中性样式及“清除自定义颜色”确认操作 | 不引入每次打开随机配色；初期不提供任意 RGB，以保证深浅主题可读性 |
| 分组模型 | 单层用途分组；常用为跨组快捷集合，一个工具仅有一个主分组 | 常用不等于分类，不重复修改工具的实际安装或运行方式 |
| 默认用途组 | 保留内容处理、AI 助手、开发调试、设备管理；增加“未分组” | “扩展”是来源，不是用途，新扩展不应永久混在一个来源组 |
| 默认归属 | 已保存用户归属优先；内置稳定映射其次；扩展明确声明且可识别的用途再次；其余进入未分组 | 不根据名称猜测，不调用模型分类，不因安装来源自动创建大量分组 |
| 元数据 | 扩展通过导航注册投影可选用途元数据；先明确可接受类别及向后兼容协议 | 当前导航模型没有用途字段，不能假装现有插件已携带分类；市场标签不能直接成为用户分组 |
| 新建与移动 | 工具箱设置管理分组，长按工具“移动到分组”，支持批量整理 | 使用稳定分组 ID；名称仅展示，避免改名破坏位置；自动追加在目标组末尾 |
| 管理分组 | 创建、改名、排序、删除自定义组；系统用途组保留稳定身份 | 删除自定义组需说明成员移入未分组，不卸载工具；显式未分组也是用户选择，后续更新不自动移走 |
| 未分组 | 无成员时不展示空卡片，有新工具时自然出现；移动面板始终可选择 | 目录保持简洁且不会丢失无法归类的入口 |
| 动态更新 | 按入口 ID 和来源包关联偏好；暂时停用或升级保留配色、分组和顺序 | 同包多个工具分别保存；只改名称不丢偏好，改变入口 ID 视为新工具，不能靠同名匹配 |
| 卸载和恢复 | 已不可用工具不显示，偏好保留到用户显式清理或重置 | 重新安装相同身份恢复布局；备份只带显示偏好，不导入插件代码、权限或凭据 |

显示偏好继续由 `ToolboxPreferences` 唯一持有：规划增加有版本的自定义分组目录、
分组顺序、工具归属覆盖和颜色覆盖，复用现有常用与排序；更新使用同一 DataStore 原子事务。
旧四个用途组的顺序和折叠保留，“扩展工具”旧顺序迁入未分组，常用顺序完全保留；
迁移须幂等，未知字段、重复 ID、损坏配置和迁移失败必须可诊断，不能用空配置覆盖原值。
搜索遍历有效工具并去重，不受组折叠影响；搜索排序按实际分组顺序，长按菜单写明所属分组。

扩展页建议保留“脚本 / 插件 / 技能 / MCP”技术类型 Tab，在插件 Tab 内增加与脚本一致的
用途筛选、数量、搜索与空态。插件仍作为完整安装包管理，分类只影响展示；不能把内部子脚本
拆成可独立卸载或启停的插件项。插件级分类和工具箱入口分组分别保存，因为一个插件可以
提供不同用途的多个工具；在工具箱移动单个工具不会改变插件分类。首期优先复用已存在的
包分类元数据，缺失时进入“未分类”，后续再考虑插件的用户分类覆盖；不把安装目录重排成分类目录。
当前 `ToolPkgContainerDetails` 没有包级 category，需先补齐可信元数据投影或明确保留未分类，
不能把第一个子脚本的分类擅自当成整个插件的用途。

实施顺序：先稳定配色与颜色偏好，再分组模型/旧数据迁移和管理 UI，最后插件 Tab 分类。
每阶段单独构建和验证，全部通过后再推进下一阶段。验收覆盖：冷启动与进程恢复颜色稳定，
增删常用/安装新插件不改旧颜色；同包多入口、停用重启、同身份重装及入口改名；重复/空分组名、
删除含成员分组、迁移重试；搜索/常用/分类一致；读屏、大字体和深浅主题。
上一轮抽屉与布局提交不包含这些新能力；本轮已按上述顺序实施，插件安装模型保持原有所有权。

### 2026-09-19 工具箱无重复配色与快捷排序

- 目标：每组可用工具不超过 12 色时随机分配且无重复；设置图标改紫色；搜索框由默认 56dp 收紧至常规 48dp；工具菜单使用主文字色和彩色图标，新增置顶、置底、前移、后移。
- 设计：统一计算分类与常用的配色约束，保持同一工具跨列表、搜索和抽屉同色；排序不换色，成员变化重新满足约束。快捷排序作用于长按来源分组，搜索来源使用所属分类，菜单明确显示作用范围；复用原顺序存储和隐藏扩展槽位合并。
- 范围：ToolboxCatalog、ToolboxPage、ToolboxGroupEditor、相关测试和工具箱契约/指南；不改 Shell、存储格式、工具运行时或办公核心，不操作设备。
- 基线：干净 `main@689e29164a1e96a1d607d8687d4722fc1a862c03`；实现与本地验证完成，设备体验保持 `verification_pending`。提交范围为工具箱源码、测试、契约/指南和本专项。
- 验证（2026-09-19，Asia/Shanghai）：`testDebugUnitTest --tests '*Toolbox*Test' --tests '*KiyoriDesignThemeTest'` 与 `assembleDebug --no-daemon --console=plain` 成功，用时 2m；5 个 suite、39 项测试，0 failures/errors/skipped。配色测试覆盖 100 个随机种子和 600 个常用数量组合，以及动态成员、排序稳定和超量均衡复用；补充搜索结果按分类已保存顺序更新、过滤不改变排序范围的回归。完整架构 `phase=m03`、正式准备、536 份文档检查通过。
- Debug APK：`2026-09-19 01:41:56 +08:00`，583,670,379 bytes，SHA-256 `cc907a481860892caaa474812284b4f918ff86a7aff0c18768312b10fe6b8439`。V2 签名、16KiB ZIP 对齐和 DEX 实现核验通过，Office 14 库/177 资源与真实 runtime 一致。未操作设备、未发布，键盘、大字体与菜单实际视觉仍待验收。
- 风险与回滚：验证常用与分类重叠、超过色板数量、动态扩展与边界排序、旧偏好和保存失败；通过独立提交回滚，不新增依赖和偏好键。根 README 无需修改，控件说明同步用户指南。

### 2026-09-19 工具箱分组拖拽管理与随机淡彩

- 目标：标题整行无灰色点击涟漪，点击折叠、长按管理；仅折叠时显示数量。取消常用标题管理按钮，所有分组支持组内长按拖拽排序，常用支持增减。
- 设计：复用共享模态抽屉及对话历史采用的 reorderable 库，选项压缩为单行；拖动预览、松手保存，保存失败恢复持久顺序。工具颜色从设计系统已有 12 组淡彩随机分配，同一页面会话保持稳定。
- 范围与依赖：ToolboxPage、分组编辑器、ToolboxCatalog、唯一 ToolboxPreferences、用户指南及产品壳契约；不新增依赖、不改变 Shell 导航和工具执行 owner、不操作设备。
- 阶段：整行交互、组内拖拽、常用增减与随机淡彩实现完成；本地验证通过，设备手势与视觉保持 `verification_pending`。
- 验证（2026-09-19，Asia/Shanghai）：`testDebugUnitTest --tests '*Toolbox*Test' --tests '*KiyoriDesignThemeTest'` 与 `assembleDebug --no-daemon --console=plain` 成功；5 个 suite、34 项测试，0 failures/errors/skipped。完整架构 `phase=m03`、2 项语义边界夹具测试、正式准备及 536 份文档检查通过。
- 补充测试覆盖旧偏好、分类独立性、清空常用、成功保存回流和失败保留旧值。Windows JVM 上 DataStore 1.0 的重复文件 `renameTo` 失败；采用仓库既有内存 DataStore 模式验证连续事务，保留单次真实文件兼容测试，并模拟 Android Log；不改 Android 持久化实现。
- Debug APK：生成于 `2026-09-19 01:12:24 +08:00`，583,670,379 bytes，SHA-256 `11e351bb0d5c94d060ae9a6d6a1dba2ced06f804508f0a1d5c434360b1672ff7`；V2 签名及 16KiB ZIP 对齐通过，DEX 包含分组编辑器和分类排序实现。Office 14 个原生库、177 份资源与已有真实 runtime 一致，未操作设备或发布。
- 风险：拖拽与抽屉手势竞争、异步保存回流、动态扩展增减、隐藏 ID 顺序、大字体与无障碍；相关纯逻辑测试及构建作为本地证据，设备手势保持 `verification_pending`。
- 基线与回滚：干净 `main@5561cf3d5e768eb3078f52db47977eef97aaf995`；以独立提交回滚，新增可选分类顺序键不修改已有常用与折叠格式。根 README 不变，逐控件说明更新用户指南。

### 2026-09-18 工具箱彩色界面与全屏导航优化

- 目标：紧凑彩色 Material 工具箱，按可用宽度换行；AI 来源及搜索隐藏软件底栏；文档背景延伸状态栏；浏览器功能弹层保持彩色。
- 基线：`b0d0bc15`，main 工作区干净；保留原工具路由、常用偏好、文档 Workspace 与真实办公产物。
- 设计：入口按稳定 ID 使用共享语义色，视觉胶囊约 38dp、触控区域至少 48dp；Shell 保存搜索呈现与来源，搜索词和滚动由页面保存；长按菜单等待退场再打开后续内容。
- 阶段：实现与本地验证完成，范围内 24 个文件作为独立提交交付 main；设备体验保持 `verification_pending`。
- 实现细节：共享功能弹层恢复彩色按钮、开关和焦点；保存失败保留菜单，保存中禁止提前关闭；动态入口失效清理菜单；工具返回只在搜索词改变时重置滚动；下载锁定期间保留进行中配色与可读进度圈。
- 验证（2026-09-19，Asia/Shanghai）：`testDebugUnitTest` 定向覆盖 `*Toolbox*Test`、`*KiyoriShellStateTest`、`*KiyoriDesignThemeTest`、`*DocumentWorkbenchSourceContractTest`，6 个 suite、115 项全部通过；随后 `assembleDebug --no-daemon --console=plain` 成功，最终命令用时 2m05s。完整架构检查 `phase=m03`、4 项主题边界测试、正式准备、536 份文档检查通过。
- 产物：APK 生成于 2026-09-19 00:03:47，583,670,379 bytes，SHA-256 `95618f0eb8611959c9b4c356316db80c9fc2d74b7cc2e80e3cebfeecc58006d0`；V2 签名、16 KiB ZIP 对齐及 14 个办公原生库、177 项资源审计通过。DEX 包含彩色主题与搜索呈现字段；未安装设备、未发布 APK。
- 风险与验证：重点检查 AI → 工具箱 → 搜索 → 工具 → 返回、设置往返、旧状态恢复、动态工具停用和暗色可读性；设备操作未授权，现场验收保持 `verification_pending`。
- 回滚：以独立提交恢复；不更改持久化标识、Office 核心、下载执行和扩展运行时。不修改根 README，本轮控件说明更新工具箱用户指南。

### 2026-09-18 统一工具箱

- 目标：底栏第三项和 AI 抽屉共用工具箱；自有“小程序”文案统一为“工具箱”，入口只显示图标与名称。
- 方案：常用工具、用途分类、自动换行胶囊、关键词搜索、长按操作与可访问的常用排序；复用工具路由和文档 Workspace。
- 导航：Shell 保存 AI 来源，工具子页由既有 Router 持有；返回恢复目录位置，主动切换底栏清除临时来源。
- 范围：应用壳、工具目录、展示偏好、设置和引导文案、相关契约；不修改办公引擎、原生资源与工具执行实现。
- 阶段：实现与本地验证完成，设备体验保持 `verification_pending`。基线 `5b5910a3`；本轮作为独立提交交付 main。
- 验证：最终 8 个 JVM suite、138 项测试全部通过，覆盖目录去重、搜索、常用排序、动态入口参数、AI 来源、设置与工具子栈返回；四项主题边界测试通过；完整架构检查 `phase=m03` 与正式准备检查通过。
- 构建：`testDebugUnitTest` 定向测试与 `assembleDebug --no-daemon --console=plain` 串行成功；APK 生成于 2026-09-18 23:18:30（Asia/Shanghai），583,670,379 bytes，SHA-256 `0f632e22ebf59f4b038331e1c4ff34a62fb598111482a2a8f68b55ff0367a130`。V2 签名与 16 KiB ZIP 对齐通过，保留 14 个办公原生库和 177 项资源。
- 交付检查：候选文件卫生、Markdown 链接与新鲜克隆按本轮提交核验；不包含 APK、运行日志、私密配置或 libraries/terminal 改动。
- 回滚：以本轮独立提交为单位恢复；既有路由 ID 与持久化标识保持兼容。设备视觉、触摸与横屏保持 `verification_pending`。

#### README 变更说明

- 目标读者：通过底栏或 AI 抽屉寻找工具的新用户。
- 变更理由：合并两个工具入口并统一为工具箱，根导航图与原小程序平台说明已不符合实际产品。
- 权威来源：`ToolboxPage`、`ToolboxCatalog`、`KiyoriAppShell` 和应用壳导航契约。
- 排版验证：`check_documentation.py --base 5b5910a3` 检查 536 份文档无问题；中英 README 使用本地 Markdown 渲染，在 390px 与 1200px 下检查导航、表格和链接，页面无横向溢出。
- 双语核对：中英文工具箱入口、共用页面、设置归属与设备验收边界一致；安装渠道和模型配置说明保持原义。

- App Shell 首个切片已实现五个根目的地、三页首页 Pager、底栏可见性和 Shell Back 状态；模态 AI 左抽屉已经取代全屏 AI Center
- AI 对话宿主保持单实例挂载，Terminal 与对话历史入口继续留在 AI 首页
- 旧顶层抽屉、平板旧侧栏、透视变换、边缘拖动、全局手势持有者及抽屉专属主题设置已删除
- 浏览器首页已接入 WebSession 共用宿主、全屏搜索、普通/无痕窗口和四行菜单；专用浏览器设置页已删除，菜单第四行设置按钮原样保留为空占位
- 负一屏、文件管理首页和设置首页已按固定旧版参考实现；文件分类仍为零计数，手机存储显示实际数据卷容量并打开唯一文件管理器 owner，设置首页“文件管理器”进入同一 Shell child，工具箱根页面统一文档工作台、内置工具与扩展入口
- 模态 AI 左抽屉的无手势容器、一级页面状态、AI 设置双来源返回和原版信息密度已实现；高频入口为“扩展 / 工具箱 / 工作流”，工具箱不再显示文件管理器与协议 host entry；“设置 - 更多功能”现在按“权限 / 网络代理 / 开源协议 / 用户协议 / 隐私政策”进入各自 owner
- 设备回归已推动页面层级继续收口：法律文档和共享文件管理器拥有不透明全尺寸背景与
  `safeDrawing` 内容边界；Settings-owned 权限 route 直接替换时，保活 AI Home 和内部对话
  历史抽屉保持组合但强制不可见，不再参与目标页首帧
- 首页三页继续共享唯一 `PagerState` 和同一产品吸附合同。负一屏与软件首页保留原生
  HorizontalPager；永久 AI 根已接入当前手势会话 bridge，祖先 `scrollable` 在子内容手势期间
  保持稳定，只有完整真实首页会话进入吸附。Shell 直接持有表格、代码、公式、Mermaid/HTML/XML
  图表等内容的多 owner 占用；宽表格使用标准 Compose 横向滚动，Mermaid 按最终 SVG 尺寸建立
  内部二维滚动和缩放范围。专项实现、测试和设备验收见
  [三页首页横向手势一致性修复](../home_pager_gesture_consistency/index.md)。抽屉面板从状态栏底部
  开始且保留全屏遮罩；ToolPkg 一级根继续严格服从自身 `keepAlive` 合同
- 2026-07-23 累积自动验证通过：Debug Kotlin 编译、定向 Shell 测试 `23/23`、完整 Debug JVM 测试 `394/394`、47 项 CI Python 测试、正式开发准备门禁、Android lint、`git diff --check` 和 `assembleDebug`
- 2026-07-24 浏览器首页首期通过正式准备门禁、源码审计、`git diff --check` 与 Debug APK 构建；本轮未运行 JVM、UI、设备或联网测试
- 当前告警复采完成：Kotlin 告警从 453 降至 436，lint 从 59 warning 降至 52 warning；本轮新增和高风险候选已消失，CMake 仅保留第三方 OpenFST 与本机工具链告警
- 最新 Debug APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，生成于 `2026-07-26 03:39:17 +08:00`，大小 `449485670` 字节，包名 `com.kiyori`，版本 `45 / 0.1.0`，SHA-256 `F33D327D840F4D45BDE5167A1A2FCCC8E4F393A3CCE643D004C5AA1DFF3C6B9E`
- 2026-08-18 首页手势/全屏搜索维护的当前 Debug APK 为 `467107608` bytes，SHA-256
  `67F8F4D73367981591A2C0C73C25CB4F3B698C658238C682DA040E8E4533B16D`；完整 App JVM
  `239 suites / 1404 tests`、AndroidTest Kotlin/Java 编译、architecture `phase=m03`、formal
  readiness、唯一 launcher、V2 Debug signer 和 16 KB ZIP 对齐通过
- 2026-08-19 AI 对话崩溃与内容滚动维护完成本地封板：完整 App JVM
  `241 suites / 1414 tests`，AndroidTest Kotlin/Java 编译、formal readiness、architecture
  `phase=m03`、工作树 Markdown 链接和 `git diff --check` 通过；Debug APK 为
  `467107608` bytes，SHA-256
  `12EF31588AA26E0B2CD0863958A9FAB97EE6FD6B74642A5813F180543F8E43C1`，唯一 launcher、
  arm64-only、V2 Debug signer、52 个 AArch64 ELF64 的 16 KB `PT_LOAD` 与 ZIP 对齐通过
- 自动编译和 JVM 状态测试不替代真机手势、Back、旋转、折叠屏及流式对话持续性验收

## 目标

把当前由 Operit UI 拥有的应用壳迁移为 Kiyori 产品壳，建立软件首页三页空间、五个顶层入口、模态 AI 左抽屉、独立网页搜索和自适应布局，并为后续内容域接入 AI 准备能力与授权边界。

## 已确认设计

- Kiyori 是由 Operit AI 驱动的全能型浏览器
- Operit AI 是 Kiyori 的 AI 子模块
- 新页面视觉向 Operit 原版 UI 看齐，Kiyori 自有页面结构与浏览器行为参考旧 `kiyori-android`
- 项目从未面向用户发布，不保留旧 Operit 抽屉入口
- 启动进入软件首页
- 软件首页左侧为负一屏，右侧为全屏 AI 首页
- 负一屏和 AI 首页隐藏底部五入口
- AI 首页及 AI 一级页面的三横线按钮打开模态 AI 左抽屉，不提供边缘或拖动手势
- AI 设置是抽屉一级目标；设置首页第一项进入同一 AI 设置页，入口来源只决定根页面 Back 返回位置
- 抽屉高频入口固定为“扩展 / 工具箱 / 工作流”；工具箱数量来自唯一 `AppNavigationModel` 的 `NavigationSurface.TOOLBOX` 条目
- 工具箱目录不再承载文件管理器和用户协议；动态 ToolPkg 工具条目继续由同一导航注册表投影
- 文件管理首页“手机存储”和设置首页“文件管理器”进入同一个 `FILE_MANAGER` Shell child，复用原文件管理状态与操作 owner
- “设置 - 更多功能”五项入口分别进入权限、网络代理、开源协议、用户协议和隐私政策；两份法律文档只读复用现行版本源，Back 先回更多功能
- 文件管理器与法律文档页面背景绘制到全屏，内容统一避让 `WindowInsets.safeDrawing`
- 设备权限中心与 AI 工具授权严格分域，使用各领域唯一 owner，不新建状态副本
- 权限中心首页展示真实状态总览、逐项动作和批量处理，不放置伪装成普通开关的系统授权
- 权限入口已退出 AI 抽屉；“设置 - 更多功能 - 权限”进入
  `KiyoriSettingsRoute.PERMISSIONS`，与首次启动共享 21 项设备权限事实和动作，Back 先回更多功能再回设置首页
- 高影响操作确认与 AI 操作记录不混入当前设备权限页，完整领域 owner 建立前不显示入口
- AI 操作采用 R0-R3 四级风险模型；`ALLOW` 只能直接放行 R0/R1，R2 默认单次确认，R3 每次确认且不能长期免确认
- 对话历史、新建和删除对话保留在 AI 首页，不进入抽屉
- 抽屉保留“AI助手”入口，用于返回现有 AI Home，不创建会话或清空草稿
- 打开抽屉时不对底层页面施加位移、缩放、倾斜、动态圆角、阴影或透明度
- 帮助、关于、使用手册和应用语言不进入抽屉
- Terminal 第一阶段保留 AI 首页右上角入口，不新增第二入口
- 软件首页搜索卡保留“搜索”和“AI”按钮
- “搜索”进入只负责网页搜索的全屏页，“AI”进入 AI 首页
- 历史、书签、文件和工具箱在各自页面中搜索
- 底部五入口只在五个根页面显示
- 模态抽屉、AI 一级页面、AI 首页、负一屏、子页和沉浸页面使用已确认的 Back 规则
- 每个顶层入口保留自己的子栈和滚动状态
- 负一屏静态复刻包含收藏、书签、历史、下载四张零计数卡和八个空动作快捷工具
- 手机、平板和折叠屏共享导航状态并使用自适应布局
- 高影响 AI 操作需要显式授权和可查看操作记录

## 非目标

- 不在本计划中实现所有视频、音乐、阅读、下载、文件和广告拦截功能
- 不迁移兼容 namespace、协议、数据库、备份或插件标识
- 不重写 Operit AI runtime
- 不把旧 `kiyori-android` 作为源码依赖
- 不在未达成共识前决定权限总览最终分组和搜索窗口策略

## 工作分解

```text
kiyori_product_shell/
├── index.md
├── 01_app_shell_and_home_navigation.md
├── 02_modal_ai_drawer_and_settings_ownership.md
├── 03_web_search_and_adaptive_layout.md
├── 04_capability_authorization_and_audit.md
└── 05_browser_source_port.md
```

1. [Kiyori App Shell 与首页导航](01_app_shell_and_home_navigation.md)
2. [模态 AI 左抽屉与设置归属](02_modal_ai_drawer_and_settings_ownership.md)
3. [网页搜索与自适应布局](03_web_search_and_adaptive_layout.md)
4. [AI 能力授权与操作记录](04_capability_authorization_and_audit.md)
5. [浏览器 source-port](05_browser_source_port.md)

浏览器首页首期共享运行时与 App Shell 适配见 [浏览器首页与 WebSession 共用计划](../kiyori_browser_home_websession/index.md)。

## 决策队列

- R2 与 R3 结构化确认页必须展示的事实、按钮和关闭语义
- 预测性返回、输入法展开时的横滑和浏览器网页历史规则
- 是否保留旧搜索窗口语义：进程首次进入浏览器时创建窗口，同一进程已有活动窗口时复用该窗口
- 网页搜索建议与搜索记录展示
- Terminal 是否在未来增加第二入口
- 高影响操作分级、授权期限、撤销语义和记录保留周期

## 总体验收

- Kiyori App Shell 成为唯一顶层导航 owner
- 手机端不存在从 AI 首页左边缘打开旧抽屉的路径
- 软件首页三页、底栏显示规则和 AI 页面状态保持符合架构文档
- AI 设置从模态 AI 抽屉进入时返回 AI Home，从设置首页进入时使用 `KIYORI_SETTINGS` 来源返回设置首页；跨来源进入从 AI 设置根页开始
- 对话历史只由 AI 首页原有历史选择器维护
- 全屏网页搜索不返回其他领域结果
- 首页搜索卡的 AI 按钮只进入 AI 首页
- Compact、Medium、Expanded 和分隔铰链布局均有自动检查和设备验收记录
- 新页面通过 Operit 视觉来源与旧 Kiyori 功能来源对照
- 高影响 AI 操作在授权前不执行，并产生可核查记录
- Operit AI 对话、工具、记忆、工作流和兼容标识保持可用

权威设计见 [Kiyori 产品壳与导航架构](../../doc-src/architecture/kiyori_product_shell_and_navigation.md)。
