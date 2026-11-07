# 内置音乐播放器移植

## 音乐设置 Slider 链接崩溃（2026-11-07）

目标：修复报告 `6101b088-d6bc-4ba7-8533-671a0a908185` 中进入音乐设置时的
`MusicThinSlider` / `SliderKt.Slider` `NoSuchMethodError`，保留原有控件外观、交互和数据。
基线为 `main@cfdc6b6836396abed7e350204b55a636ac604005`，工作区已有阅读集成等改动；
本轮仅提交崩溃修复所需的依赖、API、SDK/CI 配套、定向回归与文档，不提交阅读功能，
不安装或操作设备。2026-11-07 用户明确选择完整修复并让提交独立可构建。

已核实：修复前 `debugCompileClasspath` 解析 Material3 `1.4.0`，
`debugRuntimeClasspath` 经阅读模块的 `implementation` 依赖解析为 `1.5.0-beta01`。
宿主调用按旧 API 编译，而 APK 打包新 API；只调整 Slider 的绘制或捕获异常不能修复依赖图根因。

计划与验收：

1. 在实际运行时依赖上组合生产 `MusicThinSlider`，重现链接失败并检查值域、无障碍调节及禁用状态。
2. 通过公开 Variant API，让各宿主变体的编译配置与对应运行时配置一致解析；
   根版本目录固定当前 APK 已使用的 Compose 整线与 Material3，不降级依赖。
3. 运行定向回归、依赖图核对和串行 `:app:assembleDebug --no-daemon --console=plain`，检查 APK 实物与 API。
4. 审计精确暂存清单并提交推送 `origin/main`，保留设备复测 `verification_pending`。

风险与回滚：一致解析可能暴露其他旧 API 调用，必须修正编译错误并按影响面验证；
以本轮独立提交的逆向差异回滚，不清理或覆盖既有阅读工作。
当前状态：依赖图与 API 修复、定向回归、最终 Debug APK 构建及包内链接核验通过；
设备复测保持 `verification_pending`。本轮 22 文件候选独立于未提交的阅读功能。

稳定版本例外：Compose `1.13.0-beta01` / Material3 `1.5.0-beta01` 是当前 APK
中阅读上游 ABI 所需的既有版本，不代表常规依赖升级策略改成预发布优先。
整线约束与 compile SDK `37.1` 必须同时存在，target SDK 保持 `36`。
旧的自定义 Slider 重载已移除，改用 `SliderState` 与显式回调并继续同步外部值；
下拉菜单改为显式导入同名扩展；聊天预取沿用上游可暂停组合路径并移除失效实验开关及同步分支。
基础路径对照 [AndroidX 上游实现](https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/layout/LazyLayoutPrefetchState.kt)。
退出条件：未来稳定 Compose/Material3 提供这组 API 后，整线更新、移除例外并重新通过
滑块/菜单/聊天回归、编译打包依赖图一致性及 APK 验证；不得单独压低其中一个构件。

本轮验证（2026-11-07，Asia/Shanghai）：

- 修复前新增两项生产音乐滑块组合测试均重现报告中的同一 `NoSuchMethodError`。
- 使用 `tools/cross_platform/activate.ps1 -Platform Android` 后运行
  `:app:testDebugUnitTest --tests com.kiyori.feature.toolbox.MusicThinSliderTest --tests com.kiyori.feature.toolbox.AiDrawerShortcutsTest --tests com.kiyori.feature.chat.components.lazy.LazyLayoutPrefetchStateTest --no-daemon --console=plain`：
  3 套件、9 项，0 失败/错误/跳过。滑块 6 项、抽屉 2 项、真实聊天列表预组合 1 项。
  动态状态用例显式驱动快照及 Compose 帧；抽屉保留原两项及全部交互断言，输入明确为文档/音乐，
  避免额外工具改变用例夹具。未通过降低断言或跳过失败取得成功。
- 工作区和不含阅读功能的隔离候选均核对 Debug/Release：329 / 322 个共有模块版本一致，
  Material3 为 `1.5.0-beta01`、Compose UI 为 `1.13.0-beta01`。候选只应用本轮允许清单，
  不含 `:reader` 接线、desugar NIO 或 MNN 等无关变更。
- `python -B -m unittest ci.test.test_formal_readiness`：19 项通过；工作区正式准备检查通过；
  隔离候选正式准备与文档检查通过（595 文件、0 问题）。
- 一次验证因未激活环境选到错误 Ninja 而中断；使用正式激活入口选择已安装的 Ninja `1.13.2`
  后原生任务通过。未修改工具链版本、跳过任务或降低校验。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：3m 32s 成功，308 任务，
  82 执行；单 launcher、脚本代理与播放器包体验证通过。
- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，776,082,448 字节，
  生成于 22:25:34；`com.kiyori / 1 / 0.1.0`，minSdk `26`、targetSdk `36`。
  SHA-256：`ce49ba6b4d972dbbb29f77ea4142b122e3c8cfb794003357a2d0999ce838a798`。
  `apksigner verify --verbose` 的 v2 签名、`zipalign -c -P 16 4` 均通过；
  `apkanalyzer dex code` 核对生产 `MusicThinSlider` 的实际调用描述符与 APK 中
  `SliderKt` 的 `Slider(SliderState, …)` 定义完全一致。
- 本轮没有设备安装、真机操作、完整 Lint、Release 构建或远端 CI 验收；设备触摸、菜单与聊天滚动
  仍需复测。最终 APK 来自保留既有阅读集成的工作区，与仅含本轮修复的 Git 候选明确区分。

## 第十八轮：AI 音乐脚本与宿主能力（2026-09-29）

起点：干净 `main@fdfae4981`；用户授权实现、音源联调、验证、全部提交推送。
状态：实现、自动化回归、主机音源联调与 Debug APK 实物核验通过；Git 候选交付核验中。
设备实际出声、后台通知和 AI 对话端到端保持 `verification_pending`。

任务契约与阶段：

1. 复用 `MusicWorkspace` 与 `PlayerSession`，以原生能力桥承接内置 `music` 脚本。
2. 提供能力发现、五平台歌曲搜索、收藏/历史/列表读取、播放/追加、状态/队列、分页歌词与控制。
3. AI 使用短期 `track_ref`，不传递音源脚本、密钥、临时媒体 URL 或平台内部资料；队列修改校验条目身份。
4. 严格验证参数，取消向上传播；查询不抢占 UI 搜索；播放受理不等于出声，失败可查询，不自动换源或换歌。
5. 完成纯策略/JVM 与脚本契约验证、用户音源有界联调、文档检查及串行 Debug 构建；审计精确清单、候选提交与远端 ref。

非目标：不更改音乐 UI、账户、音源配置或下载/播放器所有权，不新增依赖，不提交测试凭据。
风险：平台可用性、设备音频焦点和异步切歌需分层验证；回滚采用本轮独立提交的逆向差异，保留加密曲库格式。
影响：音乐工具/桥、工作区短期引用、脚本/类型/白名单、架构与用户指南；根 README 现有概览无需复制工具明细。

验证证据（2026-09-29，Asia/Shanghai）：

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.player.Music*Test' --tests 'com.ai.assistance.operit.core.tools.defaultTool.standard.MusicLibraryToolInputTest' --no-daemon --console=plain`：15 套件、112 项，0 失败/错误/跳过；包含引用过期/逐出、曲目隐私、严格参数、歌词完整分页、快照容量、队列身份和播放器状态隔离。
- `node --test tools/example_packages/music.test.mjs`：6 项通过；真实 `JsTools` 桥片段与已发货脚本联合验证，确认无自动重试、保留零值/布尔值、剥离宿主执行身份、编译产物一致。两份 CI 已接入严格 TypeScript 检查与该测试。
- 两个用户音源均 HTTP 200，脚本分别为 8662/3824 bytes，在无文件/网络权限的 Node 子进程中使用仓库 `lx_bridge.js` 初始化成功；父进程经既定代理提供有界网络桥，分别完成 `wy/320k` 地址解析。两份音频均返回 HTTP 206、1024 bytes、`audio/mpeg`，未下载整首。
- 同一主机探测使用应用 EAPI 算法查询网易云返回 20 项；测试曲目为平台返回的“晴天(深情版) / Lucky小爱”，歌词 HTTP/业务码均 200，原文 970 字符，无翻译。它不是周杰伦原唱，验证时没有按同名冒充目标版本。
- 音源脚本 SHA-256：`944c47e9af28d82ca2068de287f73110284662490dad402b947499532bff5679`（源 1）；`00e7e5ad0c91dbd0c4fdf974166481251a0bd125bdc6908b62c8de185b95a40d`（源 2）。测试链接与密钥未进入 Git，临时凭据文件已删除。
- 正式开发准备 PASS；文档以起点 SHA 检查，542 文件、0 问题。完整架构及最终树复核 PASS；22 文件精确允许清单完成凭据/产物/符号链接审计，libraries/terminal gitlink 不变。
- 主机协议探测不代表 Android QuickJS/isolatedProcess、后台焦点、通知、视频切换或实际出声验收。未操作设备，未执行 Release、完整 Lint 或远端 CI。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：6m 5s 成功，239 任务 / 27 执行；单 launcher、脚本代理运行时与播放器运行时包体验证均通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，588,968,074 字节，生成于 19:01:15；SHA-256 `ef30ffbc6a07e9568df2a000408542406e44d10ac6902d022e75fd0465ddaa84`。V2 签名、16 KiB zipalign 通过；预置 `music.js` 与源码资产逐字节一致，DEX 包含能力桥、引用表及 `music_library` 注册标识。
- 保留既有 Gradle 10 弃用提示；本轮未新增依赖或放宽架构边界。

## 第十七轮：下载与本地歌曲统一（2026-09-29）

起点：干净 `main@12486ef1f2cda0319dcc20b9be06ab36d972a221`；本轮已授权实现、验证、提交推送。
状态：实现、定向测试与 Debug 构建通过；设备视觉、SAF 和真实文件验收保持 `verification_pending`。

计划与验收：

1. 下载与本地音乐复用收藏/历史的 `MusicTrackRow`，统一封面、标题、副标题、时长和更多操作。
2. 原下载任务 `musicOptions` 按最终 URI 精确关联歌曲；区分已完成音频、歌词与未完成任务，不按同名猜测。
3. 本地音乐消费原文件索引及可读取的完成下载；后台分批读取标签，可见行读取内嵌封面，不批量联网搜索。
4. 下载按已下载/下载任务分类，统一底部操作抽屉，保留暂停、继续、重试、取消与仅删除记录；本地播放前检查可访问性。
5. 定向元数据/关联/下载持久化测试、文档检查、串行 Debug 构建；审阅精确差异，提交后新鲜克隆及远端 ref 核验。

边界：不新增下载器、播放器或持久曲库；不扫描第二套目录、不上传音频、不自动处理同名歧义、不修改原音频。
风险与回滚：目录授权、删除/移动、长列表封面和深浅色需设备验收；回滚使用本轮提交的逆向差异，不覆盖其他工作。

本地证据（2026-09-29，Asia/Shanghai）：

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.player.MusicLocal*Test' --tests 'com.ai.assistance.operit.core.tools.defaultTool.websession.browser.MusicDownloadTaskPersistenceTest' --no-daemon --console=plain`：25 项、0 失败/错误/跳过。
- 语义色消费者正反夹具 2 项通过；新下载页精确登记 `KiyoriSemanticTone`，生产消费者 83、import 142，不扩大允许范围。
- 完整架构与正式准备检查 PASS；文档检查使用本轮起点 SHA，542 文件、0 问题。
- 最终 `:app:assembleDebug --no-daemon --console=plain`：6m 20s，239 任务 / 28 执行；APK 生成于 17:12:21，588,968,004 字节，V2 签名与 16 KiB zipalign 通过。
- APK SHA-256：`6676cbee1f6f7210517e095245f493bce70fdfc6009ec6fedbe6c5e5c6a35457`；DEX 确认包含下载页、本地标签 UI 和关联策略类。
- 未操作设备，SAF 授权、目录移动/删除、离线封面、长列表性能、窄屏/大字体及真实播放仍需现场验证。保留现有 Gradle 10 与 Clipboard 弃用提示。

## 第十六轮：触底分页与列表拉链（2026-09-29）

基线为干净 `main@a3738b1cee66d541cabc87874c0e3ac5ac9a6aea`。延续本任务提交推送授权。
目标：搜索和目录曲目列表移除“加载更多”，触底自动分页；复用文件管理器右侧拉链，追加结果后更新可滚动总范围。
计划：接入原 LazyListState 与分页 owner；按搜索身份/已加载数量防重，等待新列表测量同步；
失败、部分失败、重复空页暂停自动续页并显示重试；回归边界策略并串行构建、审计提交推送。
筛选及多选期间暂停自动分页，关闭后恢复；后台和弹层期间不自动请求。无第二份列表或进度状态。
风险：服务端分页、触摸拖动及加载时拉链位置需设备验收；回滚以本轮提交逆向变更，不改变存储协议。
状态：实现与本地验证通过；真实网络和设备验收保留 `verification_pending`。

验证证据（2026-09-29，Asia/Shanghai）：

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.toolbox.MusicPageEdgeGateTest' --tests 'com.ai.assistance.operit.core.player.MusicSearchPolicyTest' --no-daemon --console=plain`：15 项，0 失败。
- 完整架构、正式准备检查通过；文档以本轮起点 SHA 检查，542 文件、0 问题。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 成功，1m 42s，239 任务 / 24 执行；APK 生成于 16:38:22，588,968,004 字节，V2 签名及 16 KiB zipalign 通过。
- APK SHA-256：`b7d228bf9b669fbb40a8007044cae84a8e9229057c7bcdcac20ce0c0533ddfe8`。
- 不操作设备；真实平台连续翻页、错误重试、旋转/大字号和拖柄加载后位置仍待现场验证。

## 第十五轮：设置崩溃与进度绘制修复（2026-09-29）

起点：干净 `main@8d6b65f6cf0a37517bea0f78b6ccf74909daa5ce`；用户授权修复、验证、提交推送。
状态：实现、定向回归与最终 Debug 构建通过，设备验收保持 `verification_pending`。

计划与验收：

1. 根据用户崩溃报告修复 `MusicDesktopLyricSettings` 缺少 `KiyoriSettingsTheme` 的调用路径；共享入口提供主题，覆盖设置页与播放器抽屉。
2. 滑块轨道与圆点在同一个 Canvas 中绘制，保留标准 Slider 的触摸与无障碍；歌曲进度暂不可拖动时仍保留主题主色。
3. 播放、暂停及前后切歌采用 Rounded 实心图标；歌词定位时间从 8dp 右移至 16dp，中线左右留白改为 56/52dp。
4. mini bar 移除 Material 末端 stop indicator，加载态与播放态统一 2dp 高度，避免末端孤立像素和缓冲时布局跳动。
5. 定向音乐回归、正式准备与文档检查，串行 Debug 构建；审阅精确差异，候选提交新鲜克隆后推送核对远端。

追加范围：搜索、歌单、收藏、历史、本地曲目共用歌曲行，标题/歌手缩为 13/11sp，
封面 40dp、左边距 8dp、封面至标题 8dp、标题至时长 4dp，更多按钮贴右并保留 48dp 触摸区域。
队列缩小左留白与序号间距，长序号可扩展，保持既有队列操作。

追加搜索历史修复：固定标题操作行高度，标签提前预留删除角标空间，切换编辑不改变尺寸。
标题右侧采用浏览器同款睁眼/闭眼无痕开关，复用 `search.history`：开启时不记录搜索并隐藏旧记录，
头部开关始终可达，关闭后恢复旧记录；不自动删除数据。

追加 mini bar：复用软件/浏览器底栏 16dp 横向留白、44dp 按钮及 6dp 下留白，总内容高度 50dp；
2dp 进度叠加顶边，浅色背景为同一白色主题 token、无色调叠加，深色跟随软件主题。
歌名/歌手 12/10sp、封面 36dp，右侧依次播放或暂停、下一首、队列；下一首复用原队列模式策略。

验证边界：尝试 Robolectric Compose/Canvas 渲染测试，运行环境出现 SSH FileSystemProvider
类加载冲突和 `RenderNode` native binding 缺失，三项未执行到产品断言；该临时测试已移除，
未更改依赖或禁用检查。实际像素及崩溃入口设备复测仍待验收，不能以 JVM 测试替代。

边界：不变更播放、偏好、下载状态所有者，不升级依赖，不执行设备安装或操控。
风险与回滚：触摸端点、深浅主题、大字体和原崩溃入口需目标设备复测；可逆向本轮独立提交回到上述基线。

本地验证证据（2026-09-29，Asia/Shanghai）：

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.player.Music*Test' --no-daemon --console=plain`：12 套件、92 项，0 失败/错误。
- `.venv/Scripts/python.exe -B -m unittest ci.test.test_architecture_boundaries`：116 项通过；完整架构边界检查 PASS。
- `check_formal_readiness.py --repository . --require-main` PASS；`check_documentation.py --base 8d6b65f6cf0a37517bea0f78b6ccf74909daa5ce`：542 文件、0 问题。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：5m 15s 成功，239 任务 / 27 执行。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，588,968,004 字节，生成于 16:18:51；`com.kiyori / 45 / 0.1.0`，minSdk 26 / targetSdk 36，V2 签名及 16 KiB zipalign 通过。
- SHA-256：`56c7abb6ca684a632368ca5771bfd747c4663daea5db5724339a03df9c16fbdc`。
- 精确交付 13 文件，不含 APK、私有报告、work 日志或 libraries/terminal gitlink；新鲜克隆与最终远端 ref 在候选提交形成后核验。
- 未执行设备安装/现场复测、Release、完整 Lint 或远端 CI；搜索编辑/无痕开关、窄屏/大字号及新底栏三按钮仍待现场验收。

## 第十四轮：截图对齐与歌词中线交互（2026-09-29）

状态：实现、定向回归与 Debug 交付构建通过；设备视觉与手势验收保持 `verification_pending`。
起点为干净 `main@6a2d02fb1992f86301142091b6b3a89c7dd7e40a`。
参考用户提供的两张歌曲页截图，授权本轮修改、验证、提交与推送。

实施计划与验收：

1. 顶栏 14sp，长标题持续向左滚动；播放/暂停/前后切歌采用实心主题色，无圆形外框；收藏使用语义红色。
2. 音乐页面和设置抽屉统一圆点与轨道中心坐标，保留标准 Slider 的触控/键盘/无障碍；进度稍下移，时间中间显示本次播放音质。
3. 播放模式直接轮换五种状态，独立图标与底部短提示；清理旧模式抽屉。
4. 歌词默认 18sp，保留已设字号；中线透明跳转条不占列表高度，正确计算首尾行与多行歌词中心；停止滚动 5 秒自动恢复跟随。
5. 审阅切歌、暂停、歌词偏移、惯性滚动、设置往返和错误路径；运行定向音乐测试、文档/正式准备、最终串行 Debug，核验产物并精确提交推送。

追加范围：用户要求 LRC 字形与底栏描线一致，关闭态显示左上至右下斜杠；
参考 LX `LyricDesktop` 设置，补齐实际窗口的位置、字号/字体/粗细、颜色/透明度、宽度、行数、翻译与锁定。
拖动后位置写回原 MusicWorkspace，设置即时应用；不新增偏好存储或权限 owner。

范围：沿用 PlayerSession / MusicWorkspace 状态，不变更音源、账户、下载协议及设备状态。
风险：主题、大字体、横屏和真实触摸效果必须现场验收；播放音质记录请求档位，第三方返回音频真实性不由 UI 推断。
回滚：本轮独立提交可逆向撤销；新增播放现场字段可缺省，既有持久化和用户字号保持兼容。

实现与验证记录：

- 底栏复用软件/浏览器 16dp 边距、五等分槽位、44dp 控件与 26dp 图标；LRC 为 2 单位矢量描线，
  开启使用主题色，关闭带左上至右下斜杠。收藏显示语义红色实心爱心，主控为实心主题色且无圆框。
- 模式直接轮换并显示 2 秒提示；歌词取消右上跟随按钮，以可视区中线和行测量高度定位。
  手动滑动/滚轮暂停跟随，惯性停止后 5 秒恢复；暂停、后台和弹层可见期间暂停计时。
- 桌面歌词配置接入音乐设置和播放器设置抽屉；字号、字体、字重、九色、阴影、文字/背景透明度、
  对齐、行数、翻译、宽度、坐标和锁定实际更新同一个窗口；拖动松手一次写回，旋转后限制屏内。
  修复原 LRC 直接引用首启实现层、权限撤销后开关仍开启、拖动位置不保存及频繁重复窗口布局。
- 音乐 JVM：12 套件 / 92 测试，0 失败、错误或跳过；包含五模式轮换、当前请求音质、桌面歌词
  配置边界、旧开关兼容、拖动坐标和旋转换算。最后命令 `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.player.Music*Test' --no-daemon --console=plain`。
- 架构回归 116 项、完整架构、正式准备及文档检查通过；文档 542 文件 / 0 问题。
  新增歌曲页 RED 消费登记，计数 81 → 82、import 139 → 141，权限依赖问题通过实现修复。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`：3m 23s 成功，239 任务 / 28 执行。
  APK 生成于 2026-09-29 15:15:51（Asia/Shanghai），585,655,135 字节，`com.kiyori / 45 / 0.1.0`；
  V2 签名与 16 KiB zipalign 通过，最小 SDK 26 / target 36。
  SHA-256：`0a20bc1fd4a11f9d61abf6770ffb4756b1fa3d1030ef097fd33ccf309679ee17`。
- 无设备安装/操控、Release、完整 Lint 或远端 CI；长标题、歌词/进度手势、深浅色、横屏/大字体、
  LRC 授权往返/拖动保存/锁定穿透及不同系统字体效果待设备验收。

## 第十三轮：LX 歌曲页与统一抽屉（2026-09-29）

状态：本地实现、回归与 Debug 交付构建通过；设备层保持 `verification_pending`。
起点 `main@a36d472578dd0fe5909ba0098f5d2305a392fcc9`，工作树干净。
参考本地 LX `e8c7ec1417a1bd5d302964903973f70cc1fd97e8` 的 PlayDetail、SettingPopup、
MusicDownloadModal 与 musicSdk，以及浏览器历史/下载的共享三态底部抽屉。

目标：音乐底部抽屉统一为浏览器样式，收紧内容密度；歌曲页小标题、细进度条、灰色线性图标、
评论/LRC/模式入口及播放器设置闭环；下载时显式选择可用音质及真实大小。
非目标：账号登录、评论写入、云同步、OneDrive、发布与设备操作；不新建播放器、下载器或偏好 owner。
用户已授权本轮最终全部提交推送，设备与真实在线平台仍需独立验收。

实施顺序：

1. 对照源码盘点弹层与设置/播放/下载调用链，统一 `KiyoriModalBottomDrawer`，保持关闭动画及 Back。
2. 音质元数据保留，按活动音源能力选择，下载快照冻结音质；大小缺失明确显示，不编造或自动降级。
3. 歌曲页重排顶/底栏、歌词拖动定位、左右中对齐和字号、音量、倍速重置、封面旋转；播放模式补齐。
4. 评论读取与 LRC 入口接入实际功能，切歌/取消/失去播放器所有权时阻止旧请求发布。
5. 核对边界与差异，执行相关 JVM 回归/文档/正式准备和串行 Debug；精确审计提交、克隆及远端 ref。

风险与回滚：公开平台大小/评论可能不可用，界面须展示原因及重试；本轮提交可逆向回滚，
新增字段保持旧记录可读。深浅色、大字体、拖动、后台和悬浮权限不能用构建成功替代设备验收。

本轮交付与验证：

- 音乐菜单、队列、添加列表、音质选择、播放器设置、模式、定时和评论统一共享底部抽屉；
  菜单 14sp/48dp、队列主/副文字 13sp/11sp，保留可触达滚动及共享关闭动画。
- 歌曲页 16sp 标题、2dp 轨道、真正描边的播放/暂停/切歌图标及灰色底栏；下载直达音质选择。
  设置包含音量、0.60–2.00x 倍速与重置、歌词拖动定位、字号、三向对齐、旋转、翻译、常亮与偏移。
  倍速以 0.01x 取整，避免原引擎精度校验异常；歌曲页与全局设置共用原偏好。
- 新增单曲播放，自然 EOF 停止，手动切歌仍正常；AI loop 投影与新模式一致。
  下载音质随任务冻结，五源元数据保留真实大小；未知大小明确标记，不估算或自动改音质。
- 五源评论公开读取、最新/热门、分页和重试；网易歌手/专辑和复制歌曲信息接入原菜单。
  LRC 为桌面歌词，复用音乐服务和原权限入口，可拖动、长按锁定，权限拒绝有反馈。
- 最终定向 JVM：13 套件、90 测试，0 失败/错误/跳过；覆盖单曲 EOF、五源大小字段、未知/负值/
  超 Int 大小、音源能力、下载快照兼容。命令 `:app:testDebugUnitTest --tests '*Music*Test'` 按音乐包及下载持久化类筛选。
- `python -B -m unittest ci.test.test_architecture_boundaries`：116 项通过；完整架构、正式准备及文档检查通过。
  仅登记两处新语义色消费者：生产数 79 → 81、import 136 → 139；不放宽边界。
- 2026-09-29 公开接口实测：网易音质详情、最新评论、热门评论均 HTTP 200 / code 200。
  其他平台、本机音源返回内容及手机下载文件尚未实测，不把协议接线作为在线成功证据。
- 最终 `:app:assembleDebug --no-daemon --console=plain`：2m 30s 成功，239 任务，28 执行。
  APK 于 2026-09-29 13:51:48（Asia/Shanghai）生成，585,655,135 字节，`com.kiyori / 45 / 0.1.0`。
  V2 签名与 16 KiB zipalign 验证通过，APK DEX 包含新增抽屉/设置/评论/桌面歌词类。
  SHA-256：`ee0c0b06354c5ee4c1eddbeb25f011de15b80558c57c7c59741874754ba45830`。
- 没有安装/操作设备、运行 Release、完整 Lint 或远端 CI；深浅色、横屏、大字体、歌词与抽屉手势、
  悬浮授权/锁定、后台切歌、真实下载和评论平台可用性保留设备验收。账号写入、MV、心动推荐、
  云端同步和桌面组件不在本轮，未声称完整复制 LX 全部产品。

## 第十二轮：本地音乐资料与统一文件打开（2026-09-29）

状态：本地实现、回归与 Debug 交付构建完成；设备层保持 `verification_pending`。起点 `main@0acb457a9d12d54fd667788304e15168e6ca0a03`，父仓库干净。

本轮目标：已下载和本地音频默认使用音乐界面；缺少封面、歌词时自动匹配资料；
文件管理、分类、搜索、文档记录、下载和系统 VIEW 共用打开规则，并支持按格式自定义。
用户已授权最终提交推送；不安装或控制设备、不新增播放器或下载 owner、不改账号/云同步。

实施计划及验收：

1. 统一格式/MIME 分类与选择弹窗，规则写入既有 `FileManagerPreferences`；
   保留文本源码、文档、图片、浏览器与其他应用入口，未知格式询问，不作为 AI 附件。
2. 系统 VIEW 经 Main 待处理请求传递至 Shell；SEND/SEND_MULTIPLE 保留分享合同。
   旧 PlayerActivity 的外部显式调用转交同一路由，其他应用选择排除自身，避免默认应用递归。
3. 复用下载记录身份、`MusicWorkspace` 加密资料和 `PlayerSession`；标签/LRC/内嵌歌词优先，
   在线关联只补全缺失资料，绝不替换本地 URI。按标题、歌手、时长保守匹配，提供人工改配和仅用本地。
4. 回归覆盖格式、偏好持久化、VIEW/SEND 分离、匹配歧义及损坏/超大标签；
   串行 Debug 构建、架构/文档检查、精确提交与新鲜克隆、远端 ref 核对。

风险与回滚：提供方的临时 URI 授权、不同容器标签和真实在线平台须单独设备验收；
失败须显示原因且不阻断已可读音频。通过本轮提交的逆向修改回滚；新增偏好字段保持可忽略兼容。

验证证据：

- 51 个 JVM 套件、415 项测试通过，0 失败/错误/跳过；包含格式路由、偏好持久化、
  VIEW/SEND 分离、精确请求消费、匹配歧义、原 URI 保留及四类内嵌歌词标签读取。
- 首次编译的参数位置兼容问题已修复；旧分类音频预期与抽屉共享组件测试定位已修正，最终回归通过。
- `python -B -m unittest ci.test.test_architecture_boundaries`：115 项正反测试通过；
  完整架构检查、正式开发准备、文档检查通过；只同步已审阅源文件及 Manifest 精确快照。
- `:app:assembleDebug --no-daemon --console=plain`：3 分 28 秒成功，239 个任务；
  APK V2 签名和 16 KiB ZIP 对齐通过，包内核对新类和注册类型，私有音源密钥扫描未发现泄漏。
- APK `com.kiyori / 45 / 0.1.0`，构建于 `2026-09-29T01:31:23.672246`（Asia/Shanghai），
  596,577,691 字节，SHA-256 `1c29d5e79ade9aa3e59d6b036d3cb1bf53a281c1c79783837d1a0e632ee15cf1`。
- 没有安装/操作设备、Release、完整 Lint 或远端 CI。系统默认打开、临时 URI 授权、
  深浅色/大字体弹窗、真实在线匹配、切歌与后台播放独立保持 `verification_pending`。

最短设备验收：从下载、本地列表和系统文件管理分别打开 MP3/FLAC/M4A/视频/PDF/图片；
测试有无内嵌资料、手动关联与仅用本地、格式默认及恢复、分享仍进入附件、未知格式明确选择。


## 目标与边界

参考 LX-N Music 的功能与操作逻辑，以 Kiyori 原生 Compose 和唯一 PlayerSession/mpv 分阶段实现。[完整方案与来源](../../doc-src/architecture/music_player.md)为架构权威；本页保存进度和证据。

2026-09-26 用户批准代码实施，并将默认入口从软件首页改到工具箱。保留五个底栏和现有首页布局；同日追加授权最终构建后提交推送本阶段全部变更。不操作设备、不访问账号或云端写接口。

基线：Kiyori `main` / `5f59529b49ac987a9e4f51a2aac79d887b5753b2`，LX `main` / `e8c7ec1417a1bd5d302964903973f70cc1fd97e8`。实施起点工作区均干净；续接时保留同一任务的未提交改动。2026-09-26 已执行 `git fetch --prune origin`，起点相对 `origin/main` 为 `0 / 0`，`libraries/terminal` 无改动。

## 阶段

### 2026-09-29 第十一轮：音乐设置、多音源与下载附加选项

起点 `0dfdf0bbfc0eb144cf12489066d4fe688908fa55`，`main` 与工作区干净；LX 参考仍为
`e8c7ec1417a1bd5d302964903973f70cc1fd97e8`。用户已确认上一版音源可以成功导入并使用；
该反馈关闭此前导入现场问题，不延伸为本轮下载和设置的设备验收。用户明确授权本轮实现、验证后提交推送。

实施方案与验收范围：

1. 对照 LX `core/userApi.ts`、`Setting/settings/Basic/UserApiEditModal`，将单槽位迁移为最多 20 个
   加密音源记录，保留旧脚本和启用状态；首次导入即启用，支持切换、停用、按链接/文件更新、详情和移除。
2. 导入链接与脚本同属加密资料；详情主动展开链接。下载/初始化/持久化成功后才发布新版本，失败保留旧源；
   不静默换源，当前播放不被切换打断，但旧的在途地址解析失效。
3. 对照 LX `Setting/settings/Download`、`core/download.ts` 的六项附加选项及三种命名格式，复用
   `BrowserDownloadManager`、其目录授权生命周期及任务快照。下载目录可独立选择 SAF 文件夹或跟随应用。
4. 元数据使用已有 `FFmpegRuntimeClient`，音频流复制不重编码；歌词按时间对齐原文、翻译与可用罗马音。
   原分片保留到保存成功，失败可见并支持重试；不创建第二下载队列或引擎。
5. 设置采用现有主题、分组和选择弹层，整理音源、下载文件、附加选项、播放、歌词、列表、历史与备份。
   完成迁移/快照/歌词/元数据策略测试、文件容器验证、架构检查、文档检查、串行 Debug 和精确 Git 交付。

非目标：账号和远端歌单写入、云同步、OneDrive、MV/评论、桌面歌词；不安装或控制设备。
风险：SAF 提供器权限/空间、容器元数据差异、平台未提供歌词或封面均需明确失败，不能伪造写入成功。
回滚：使用本轮提交逆向修复；新多音源格式不可直接交给只认识单槽位的旧版，降级前需保留加密资料。
当前状态：实现、本地回归与 Debug 交付构建完成；设备视觉、目录授权、下载产物和真实播放回归独立保持待验证。

本轮验证记录：

- 音乐策略与下载策略回归：16 个 JVM 测试套件、145 项测试，0 失败/错误/跳过。
  新增 16 项覆盖旧源迁移、多源信息、存储失败、提交期间取消、歌词对齐、标签转义、别名备份和任务恢复。
- 第一次测试编译期间继续修改了生产/测试输入，导致新增符号未进入该次编译；已停止并行修改，重新串行验证通过。
  最终测试命令 `:app:testDebugUnitTest` 对音乐与下载测试定向筛选，耗时 3m 15s。
- 桌面 FFmpeg 9.0.1 合成样本验证 MP3、FLAC、M4A、Ogg、Opus：新标题/歌手/歌词/封面读回正确，
  未修改备注和已有封面保留，音频包 SHA-256 不变。修复了 FFmetadata 合并顺序覆盖新标题，以及
  Ogg/Opus 原封面被直接当作视频流映射时失败的问题。此项不等于 Android FFmpeg/SAF 实测。
- 完整架构、正式准备检查通过；最终新增文件进入候选清单后再次验证结构边界。文档检查 542 文件、0 问题。
- 修复音乐页取消任务错误调用 RETRY 的入口；已完整下载的音乐重试后处理时使用原分片，不请求已过期音频地址。
- 本轮使用 LX `e8c7ec14` 的设置与元数据语义，不新增依赖、不修改脚本桥/隔离进程、不操作设备或账号。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 成功，4m 22s，239 任务/28 执行。
  2026-09-29 00:33（Asia/Shanghai）APK 为 596,577,691 字节，`com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36。
  V2 签名、16 KiB zipalign、新设置/后处理 DEX、原桥一致性与私有输入排除检查通过；旧导入确认文案不存在。
  SHA-256：`f9d83eeef305212e6bfc2d3bae5c7400041e3114c65740f3629fa9dc9539bce2`。
  无 Lint、Release、远端 CI 或设备操作；本轮精确范围 19 文件，libraries/terminal gitlink 保持原值。

### 2026-09-28 第十轮：音源导入与搜索空间修复

基线 `454aded687`，main，起点工作区干净。本轮只修复用户报告的导入失败和在线搜索选项留白，
沿用本任务提交推送授权；不安装或操作设备，不变更账号、曲库格式或播放 owner。

1. 搜索选项按内容占宽，收紧左内边距和输入间距，保留共享搜索框其他调用者的默认布局。
2. 下载两个授权音源到仓库外私有目录，分段核对下载、QuickJS/JNI、初始化、IPC 与保存链路。
3. 修复已复现根因，提供脱敏的阶段错误；补充能复现该缺陷的回归，不用 Node 结果代替原生执行。
4. 运行相关回归、文档与正式准备检查，串行 Debug；审计精确候选树后提交、核对远端。

风险和回滚：脚本密钥不进入 Git、文档、日志或 APK；原生桌面执行与 Android 隔离进程分层记录。
以本轮提交逆向修复，不覆盖现有曲库；设备导入、键盘和视觉保留 `verification_pending`。

本轮已验证事实：

- 用户报告点击导入后约 30–40 秒失败，吻合原 35 秒总超时。源码确认隔离进程在
  `attachBaseContext` 仍进入 `LocaleUtils` → `UserPreferencesManager.getCurrentLanguage()` →
  `runBlocking { appLanguage.first() }`，早于原 `onCreate` 进程保护；现改为两个生命周期均按 UID 早退。
  这是已修复的宿主初始化缺陷；未取得该手机日志，不把它宣称为现场全部原因的最终证明。
- 两个授权链接均 HTTP 200，脚本分别 3824/8662 字节；仓库同一 QuickJS `04be2460` 与原 JNI 源码
  在 Linux/JVM 测试宿主、32 MiB 内存/512 KiB 栈下初始化通过。此测试不经过 Android Binder。
- 生产 JS 桥的 Node HTTP 探针：两源对实时网易搜索样本均返回 HTTP 200、业务码 200 和播放地址，
  覆盖第一源 POST JSON 与第二源 GET。一个早期固定歌曲 ID 两源返回业务 500，未掩盖为导入错误。
- 定向 JVM/Robolectric 共 12 项通过（协议 5、超时/脱敏 5、API 26/28 隔离 UID 启动 2），
  Node 桥 5 项通过；取消仍传播，原生加载失败仅回传固定错误码，连接/IPC 各自有界等待。
- 在线搜索槽位按内容占宽，左内边距从 11dp 改为 6dp，输入间距从 8dp 改为 4dp；
  共享组件其他调用者沿用原默认布局。最终构建、候选提交与设备验收分别记录。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 成功，2m 47s，239 任务/25 执行；
  2026-09-28 23:27（Asia/Shanghai）APK 为 596,577,691 字节，`com.kiyori / 45 / 0.1.0`，
  minSdk 26、targetSdk 36。V2 签名、16 KiB zipalign、桥文件一致性和私有输入排除检查通过。
  SHA-256：`9e9383b7d71e03e9ad50bac5206b13dca0cb563c35607c9cc4521fee048d621a`。
- 完整架构与正式准备通过；文档 542 文件、0 问题。原有两条 Kotlin 警告与 Gradle 弃用提示没有阻断构建。
  未操作设备、未执行 Lint/Release/远端 CI；导入现场、UI 视觉与真实播放继续待验证。

### 2026-09-28 第九轮：在线检索与工作台布局

基线 `3867b7fa1`，main；保留起点已有的 AI 抽屉、共享导航行与三份文档改动。参考 LX
`e8c7ec14` 的 SearchTypeSelector、SearchResultList、core/search 和五平台 musicSdk。

1. 所有音乐导航页采用 AI 对话同尺寸菜单图标和图片分类页 14sp 标题；只消费一次状态栏 inset。
2. 底部播放条与输入内容分离，键盘遮住底栏而不将其顶起；搜索内容继续避让输入法。
3. 顶栏四类检索，输入框左侧六源弹窗；歌曲/歌单支持五源及显式聚合，专辑/歌手按 LX 的网易云能力。
4. 类型化结果可进入歌曲详情列表，保留检索列表与返回位置；分页绑定查询、类型、来源与请求代际。
5. 历史使用浏览器同款标签、暂存删除、完成提交、返回取消和清空确认；修复旧结果回填、空态和重试。
6. 定向策略/异步/解析测试、文档与正式准备检查、串行 Debug；审计精确差异后提交推送 main。

风险：公开平台可能限流或要求登录，失败明确展示，不自动换源；设备键盘动画、横屏、大字体、
TalkBack 与真实音源播放须现场验收。无账号/云写、设备或发布操作。回滚以本轮提交逆向修复，
不变更资料格式或唯一 PlayerSession。各长期阶段未实现功能继续保留原状态。

本轮实现与验证（2026-09-28，Asia/Shanghai）：

- UI：四类顶栏、六源弹窗、14sp 标题、统一菜单图标；底栏分离 IME，历史复用浏览器标签/确认弹窗，
  草稿删除在完成时落盘，返回取消；检索和详情分别保存滚动位置，清空与编辑取消旧代际。
- 检索：五平台歌曲/歌单与网易专辑/歌手；聚合交错排列、每源独立页码、部分失败可见且原页重试。
  真实目录核对修复网易旧专辑 GET 的 `-462`（采用 LX `/api/v1/album/` 加密请求）、咪咕大页钳制
  （固定 30 条，实测第 1/2 页各 30 条）、酷狗 HTTPS 旧域名不可达（沿用 LX HTTP 无凭据目录）。
  酷狗解析 JSON 数组而非执行脚本，包含 `];` 的歌名不会截断数据；数值目录 ID 统一为稳定字符串。
- 脚本：修复初始化请求被 action 覆盖、跨 poll 重置请求预算；整个执行会话最多 64 个网络请求，
  取消传播、回调可诊断且不泄漏服务端错误。补齐 24bit FLAC、atmos、atmos_plus 音质选项。
- 定向 JVM：34 项、0 失败/错误/跳过，包含 MusicSearchPolicy、MusicSourceProtocol、MusicSourcePolicy、
  MusicLibraryPolicy、MusicListPolicy、KiyoriMusicNavigation。首轮数字 ID 用例暴露解析兼容后已修复；
  中途一次构建读到编译后新增的测试 API，等待原进程结束后以冻结代码重跑，最终通过。
- 脚本桥 Node：5 项通过；架构主题正反夹具：2 项通过。完整架构、正式准备、542 文件文档检查通过。
  ARCH040 查出 `3867b7fa1` 的六个主题消费者遗漏，核对该提交后补精确清单及夹具，没有放宽规则。
- 用户授权音源：原始脚本仅保存在私有工作目录，生产 `lx_bridge.js` 在 Node VM 初始化成功；五平台
  各一首、请求 128k/320k 共 10 次解析均为业务码 200，音频范围请求均返回 HTTP 206；五份片段
  经 ffprobe 确认为 MP3 / 44100 Hz / 双声道。不将声明音质等同于全部曲目实际音质保证。
  五平台歌曲搜索、网易三类目录、其他平台歌单搜索/详情取得当前响应；酷我单引号对象以 JSONObject
  的数据解析测试覆盖。未将 Node VM/公开 HTTP 结果写成 Android QuickJS、代理或设备播放验收。
- 起点五文件改动已逐项审阅并保留，由用户本次“全部提交推送”授权纳入交付；参考仓库与 libraries/terminal
  均未修改。设备键盘动画、深浅色、大字体、横屏、TalkBack、实际音源隔离/播放仍为 `verification_pending`。
- 最终 Debug：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，1m39s、239 任务
  （26 执行）；`apps/android/build/outputs/apk/debug/app-debug.apk` 为 596,577,691 字节，22:44:22 生成。
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；V2 签名与 16KB zipalign 通过，DEX 存在
  MusicCatalogSearch、MusicSearchUiKt、MusicSourceProtocolKt，APK 归属 NOTICE 与源码一致。
  SHA-256：`ce692d49e622d7e3e871ee43d7fb00cdda8bbbfa3aee0e2f0febcc7a23003521`。
  未执行设备安装、Release、Lint 或账号/云写；保留既有 Gradle 10 弃用提示。

### 2026-09-28 第八轮：抽屉底部三图标与音乐顶栏精简

基线 `06c754976`，main 工作区干净。按用户最新要求，AI/音乐抽屉底部改为收起、关闭、设置三个
纯图标；音乐所有选项页右上角移除直链与最小化按钮。本轮不改播放协议或设备，不扩展其他业务。

1. 复用浏览器第四行图标资源、46×36 dp 胶囊和 22 dp 图标，分别使用 NEUTRAL/EXIT/SETTINGS 身份色；
   收起使用无横线左向折线。触摸区至少 48×48 dp，保留无障碍名称，退出动画期间禁用动作。
2. AI 关闭保存一级路由，重置到 AI 根再返回软件首页；音乐关闭调用唯一 Session 停止音乐并关闭 Shell
   可见/会话标记；设置返回链不变，收起只关抽屉。系统 Back 继续支持音乐最小化。
3. 删除不可达的直链弹窗状态和 UI；审查导航接线、精确架构快照，执行定向 JVM、Debug 与交付检查。

风险与回滚：重点验收“收起”和“关闭”不混淆、关闭音乐后不残留悬浮球、AI 插件页不遮盖软件首页。
回滚本轮精确提交；浅深色、点击、TalkBack 和系统返回现场仍为 `verification_pending`。

2026-09-28 验证：94 项 JVM 回归（Shell 86、音乐导航 4、AI 外观 4）通过，11 项 Shell 展示契约
通过，包含收起/关闭/设置错误接线的反向用例。首轮 ARCH049 仍匹配旧设置行回调，已同步共享底栏
合同，保持设置入口来自原导航注册表；完整架构边界复检通过。正式准备、542 文件文档检查及差异空白检查通过。
Debug `assembleDebug` 1m 23s、239 任务（24 执行）成功；APK 2026-09-28 17:14:18、588,977,898 字节，
`com.kiyori / 45 / 0.1.0`，v2 签名、16 KB zipalign 及新 Footer DEX 符号通过。
SHA-256：`0ae85eae3e8b0a1b4e67fc926f037322aedd4449a5dbf7a52490fe12db1df9d6`。
未运行 Lint、Release 或设备操作，保留既有 Gradle 弃用提示。

### 2026-09-28 第七轮：音乐抽屉与共享品牌头部

起点 `0ceda83b9`，`main` 工作区干净。按用户最新明确布局重做音乐左抽屉；本轮不扩展歌词、
账号或同步能力，不操作设备。沿用 AI 抽屉与浏览器菜单的语义图标色，复用现有状态所有者。

1. 从 AI 抽屉提取共享标题/网络状态、快捷卡片与导航行；AI、文件、音乐标题右侧分别显示模块名。
2. 音乐顶部一行“收藏 / 历史 / 下载”并显示实际数量，下方依次为“在线音乐 / 本地音乐 / 排行榜 / 歌单”；
   设置固定在最下方。收藏回到收藏列表，自建列表仍从其页内标签进入，下载计数只含音乐任务。
3. 抽屉面板从系统状态栏下沿开始，右侧两角 16 dp；关闭只通过遮罩或 Back，不注册横向收起手势。
   收起后的音乐球使用主题适配的绿色，保留拖动、恢复与长按关闭行为。
4. 复核共享组件对 AI/文件管理器的影响；运行既有导航/外观回归、架构/文档/正式准备检查、串行 Debug，
   审计候选树后提交推送并核对远端。

风险与回滚：共享组件变更影响三个抽屉；不更改播放、列表或下载持久化。回滚本轮精确提交即可。
浅深色、大字体、短屏、状态栏与手势的现场效果仍需设备验收，保留 `verification_pending`。

2026-09-28 验证：94 项 JVM（Shell 86、音乐导航 4、AI 外观 4）通过；6 项主题/架构正反测试通过。
首轮架构检查定位到共享提取后的 import/根哈希差异；按精确差异同步快照，完整架构检查通过。
首轮主题夹具保留旧音乐标题包装而失败 1 项，已同步实际消费者并重新通过全部 6 项。
正式准备、542 文件文档检查、`git diff --check` 通过。
最终 `assembleDebug` 2m 53s、239 任务（28 执行）成功；APK 2026-09-28 16:12:09、588,977,898 字节，
`com.kiyori / 45 / 0.1.0`，v2 签名及 16 KB zipalign 通过，DEX 包含音乐抽屉、共享头部和网络投影符号。
SHA-256：`7ef10f38d75d0195def2ecc33f18530cb35a825a333b7434735523cd01d62fbc`。
未运行 Lint、Release 或设备；保留 Gradle 既有弃用提示。原抽屉“停止播放并返回”随布局重做移除，
停止音乐仍可通过最小化球长按关闭或清空队列；未改变播放生命周期。

### 2026-09-28 第六轮：LX 在线列表迁移

起点 `379fcd986`，main 干净且已推送。对照 LX `Backup/actions.ts`、`utils/tools.ts`、
`types/config_files.d.ts`、`utils/index.ts`：.lxmc 是 gzip JSON，新旧列表信封与双重序列化需区分处理。

1. 实现有界格式解析、五平台字段白名单及在线列表导出，预览版本/数量/冲突/省略项。
2. 音乐设置接入 SAF 导入导出；合并或替换仅影响同 ID 列表。容量整批校验，原子落盘后发布内存，
   保留本次会话撤销；新增资料修改使撤销失效。不导入账号、脚本、下载状态或其他设备权限。
3. 覆盖新旧格式、gzip、双重序列化、身份顺序、容量、未知版本与敏感字段排除；串行测试及 Debug，审计后提交推送。

风险与回滚：只实现在线列表兼容子集，不代表完整 P6；本地曲目在导入预览明确计数排除，导出含本地或直链时拒绝。
未知平台和重复歌曲不静默丢弃；原备份只读。回滚本轮提交，SAF 实际设备交互与 LX 客户端双向导入仍待验收。

2026-09-28 验证：首轮 19 项测试有 1 项发现合并置顶顺序错误，已修正为本机优先且保留同 ID 名称；
最终 20 项 JVM 全部通过（备份 9、列表策略 5、曲库策略 6）。架构、正式准备与 542 文件文档检查通过。
Debug `assembleDebug` 1m 29s、239 任务（24 执行）成功；APK 2026-09-28 15:16:52、588,977,898 字节，
SHA-256 `082d4ce67cbaf425ad19d2e159ffa5808e5188549eda9a7dd82176641bfe638e`。
v2 签名、16 KB zipalign 与解析器/设置入口/撤销 DEX 符号通过。未运行 Lint、Release 或设备；
仍为 `verification_pending`，不把策略往返测试当作 LX 客户端或文件提供器实测。

### 2026-09-28 第五轮：歌曲页状态与恢复容量

起点 `f8fe3afee`，已推送且工作树干净。复核发现歌曲页、底部播放条独立判断来源，解析中播放图标
与取消动作不一致；挂起/错误仍可能借用旧曲进度并开放歌词跳转。快照读取上限 8 MiB，但写入未校验。

1. 复用纯系统投影的运行时归属和控制可用性，保持暂停时的正常进度显示与跳转；解析中标明取消。
2. 保存前按 UTF-8 字节与 GCM 开销校验，超限保留原子文件中的旧快照；不改变版本和已有字段。
3. 测试正常暂停、挂起与编码容量边界，串行测试/Debug，核验 APK 并提交推送。

风险与回滚：不新增 owner 或持久化格式；回滚本轮精确差异。触控、横屏和设备恢复仍待现场验证。

2026-09-28 第五轮验证：定向 JVM 17 项（播放投影 8、快照编码 2、播放策略 3、音乐导航 4）通过；
架构边界、正式准备和文档检查通过。Debug 构建 `assembleDebug` 6m 39s、239 任务（26 执行）；
APK 2026-09-28 14:53:44、588,977,898 字节，SHA-256
`e85d73ee75f9c401d033dc66dc36c357407aae81d95a4ad3705f0f47bd1d9f50`，v2 签名、16 KB 对齐、
`MusicSnapshotEncodingKt`/`ownsRuntime` DEX 符号通过。保留 Gradle 既有弃用提示；未运行 Lint、Release 或设备。

### 2026-09-28 第四轮：通知与系统媒体控制

起点 `02741ba5d`，工作树干净。对照 LX `plugins/player/service.ts` 的远程播放/暂停/上下首调用链，
结合 Android PlaybackState 官方合同审阅 Kiyori 服务。发现仅监听播放器 state 会漏掉音乐解析失败，
通知可能沿用上一首；倍速固定上报 1，所有动作无条件开放，进度刷新重建完整通知。

1. 建立不持有事实的纯通知投影，合并 PlayerSession state/music，区分解析、缓冲、暂停、错误和视频占用。
2. MediaSession 使用实际倍速/错误和动作可用性，解析暂停撤销音乐请求；通知和元数据只在内容变化时重建。
3. 测试解析失败、旧歌曲状态、倍速、队尾/循环、空队列和视频占用；运行 Debug 和必要检查后审计提交推送。

风险与回滚：保持一个 PlayerSession，不新增服务、权限、账号接口或网络端点；不将桌面策略测试当作
蓝牙/锁屏实测。回滚为本轮精确提交逆向差异，设备控制仍待授权。

实现检查点：新增 `MusicSystemProjection` 合并既有运行时/音乐状态，系统通知不继承旧歌曲的解析错误、
标题或位置；实际倍速、暂停/缓冲速度零、动作可用性与当前队列一致。位置 tick 不重建通知和元数据。
同源解析取消后恢复重新装载保存现场，同时校验来源类型，防止错误复用旧运行时并遗留挂起状态。

2026-09-28 第四轮定向 JVM：`MusicSystemProjectionTest` 8 项，音乐播放/音源/列表/导航 15 项，
共 23 项通过，0 失败、0 错误、0 跳过；架构边界和正式准备检查通过。
完整 LX 功能与设备验收仍未完成，维持 `verification_pending`。

最终 Debug：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，7m 38s，239 任务，
28 执行；APK 2026-09-28 14:30:34、588,977,898 字节，com.kiyori / 45 / 0.1.0，
v2 签名、16 KB zipalign、新投影/恢复策略 DEX 符号通过。
SHA-256：`5a078bfb77bbcdd5bf1f022245053e556eab6db3cccfa58b5a6067fe282bda09`。
文档 542 文件、0 问题；保留现有 Gradle 弃用提示及一处冗余安全调用警告，均不影响构建。
本轮精确范围 8 文件，未改 libraries/terminal、音源桥或平台网络接口；未运行 Lint、Release 或设备操作。

### 2026-09-28 第三轮：列表管理与队列操作

起点 `ec461e48f`，main 与 origin/main 一致、工作树干净。继续使用 LX `e8c7ec14` 的
`MyList/MusicList/List.tsx`、`MultipleModeBar.tsx`、`listAction.ts` 对照多选、入队、移除与位置操作。

1. 列表内搜索和排序只改变显示投影；多选按稳定歌曲身份，不跨 tab/自建列表串用。
2. 收藏/自建列表批量添加先去重检查容量，一次性修改；批量移除需确认，只移除记录不删音频。
3. 批量播放、下一首/追加队列明确 2000 首限制；队列上移下移保持当前歌曲、进度和解析身份。
4. 完成策略/导航回归、Debug、文档/架构/正式准备、精确审计后提交推送；设备授权仍待答复。

风险与回滚：继续由 MusicWorkspace/PlayerSession 持有事实，投影不能重写收藏或播放队列；
批量操作按同一来源快照执行，失败不得部分写入。回滚使用本轮精确提交的逆向变更。

实现检查点：列表内查找覆盖歌名/歌手/专辑；排序支持原顺序、歌名、歌手、专辑、时长；
长按和多选入口支持全选、批量播放、下一首播放、追加队列、收藏、添加到列表、确认移除；
收藏/列表支持移至顶部或末尾；队列支持上移/下移，重复 URI 仍按 occurrence 保持当前歌曲。

2026-09-28 第三轮验证：

| 检查 | 结果 |
| --- | --- |
| 定向 JVM | `MusicListPolicyTest`、`MusicLibraryPolicyTest`、`MusicPlaybackPolicyTest`、`MusicSourcePolicyTest`、`KiyoriMusicNavigationTest`，21 项通过，0 失败/错误/跳过；重排测试遍历 64 组当前项与移动位置 |
| 架构/正式准备 | 项目 `.venv` 的完整架构边界与正式开发准备检查通过 |
| 文档 | `check_documentation.py --repository . --base ec461e48f9b9b9c45d6414dcae97a8dcdee0ba45`，542 文件、0 问题 |
| 最终 Debug | `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，4m 55s，239 任务（27 执行）；构建与包体检查通过 |
| APK | 2026-09-28 14:02:28，588,977,898 字节；com.kiyori / 45 / 0.1.0；v2 签名、16 KB zipalign、DEX 新策略/工具栏/重排符号通过 |

APK SHA-256：`2ceed3c0896ed86d04bdebde461ab7d283f89b74059f5306cdda8c0442b02dd8`。
本轮范围 11 文件；libraries/terminal、网络平台接口和音源桥未改，不重跑上一轮真实联网证据。
未安装设备或运行 Lint/Release；多选触控、排序大列表性能、实际队列重排仍需现场验收。
新鲜克隆、候选链接与远端提交一致性由本轮交付报告核验。

### 2026-09-28 第二轮：统一页面风格与交互

用户追加全自动持续开发，要求音乐左抽屉与 AI/文件管理一致，设置页与其他设置子页一致，
修复设置首页透视，并逐页完善顶栏、底栏、歌曲页、子页面与功能。起点 `a1ce29ddf`，main 干净。

1. 复用已有模态抽屉承载、宽度、品牌标题与紧凑菜单；屏蔽背景无障碍和点击，Back 优先关闭抽屉。
2. 音乐设置改用统一折叠标题、不透明背景、分组卡片和设置行/选择弹层；音乐内外入口共用实现。
3. 设置呈现独立于业务 tab，返回保留原列表/歌曲详情；审查底栏、歌词、横屏短屏和弹窗的布局与错误呈现。
4. 深查列表变更、加载竞争、保存失败、音源导入/取消和下载任务控制；对照 LX 增补可实际支持的功能。
5. 对实际改动执行定向回归与 Debug 构建、核验 APK；审计提交推送。完整功能矩阵与必要设备证据未齐前不关闭目标。

风险与回滚：现有业务数据和唯一播放器/索引/下载 owner 保持；回滚使用本轮精确提交逆向差异。
不修改参考仓库或账号云数据；设备操作需要明确目标和操作范围。

本轮实现检查点：统一抽屉容器/品牌标题/宽度；设置不透明表面、折叠标题、分组行、选择弹层；
设置独立覆盖并保留业务 tab 与详情；短屏详情和纯文本歌词滚动；拖动歌词暂停跟随；
设置前台时释放歌词常亮；资料未就绪禁止修改；收藏满额不丢旧记录；严格歌单 ID 解析；
直链弹窗原位错误；下载取消、删除记录、打开失败提示与前台刷新。
另外修复音源自身超时被当作协程取消而遗留“解析中”、解析时取消音乐误暂停视频的问题；
设置展示音源声明的平台/音质，歌曲详情直接展示下载和资料操作反馈。

2026-09-28 本轮本地验证通过，现场保持 `verification_pending`；账户、同步、桌面歌词等完整迁移差距仍按下方矩阵保留。

| 本轮检查 | 结果 |
| --- | --- |
| 定向 JVM | 音乐策略、音源超时/取消、歌单身份、音乐导航、设置导航、Shell 恢复，共 107 项，0 失败/错误/跳过 |
| 音源桥 | `node --test ci/test/music_source_bridge.test.cjs`，5 项通过 |
| 主题边界 | 两项正反 Python 测试通过；完整 `check_architecture_boundaries.py --repository . --ownership config/architecture/package-ownership.toml --require-main` 通过 |
| 正式准备与文档 | `check_formal_readiness.py --repository . --require-main` 通过；`check_documentation.py --repository . --base a1ce29ddf5a2fbaf47dfce77c8152e2f020a2c1f`，542 文件、0 问题；均使用项目 `.venv` |
| Debug | `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，6m 42s，239 任务（26 执行）；launcher/script proxy/player packaging 检查通过 |
| APK | 2026-09-28 13:29:34，588,977,898 字节；com.kiyori / 45 / 0.1.0，minSdk 26、targetSdk 36；v2 签名与 16 KB zipalign 通过；DEX 包含本轮新符号 |

APK SHA-256：`030b558525ec777764b0ba7cdeaf82a19dcc33da57d7520c23c6ea29f39f1a88`。
本轮没有重新声称上一轮五平台联网测试为新证据；未执行设备安装、视觉/手势/实播、Lint 或 Release。
提交范围 19 文件，固定 libraries/terminal gitlink 不变；work 日志、脚本、音频和 APK 不入库。
候选提交的新鲜克隆、链接与最终远端 ref 由交付报告核验。

### 2026-09-28 完整音乐工作台计划

本轮基线 `443db4fec54e8438c23ef69d996e345e2027ec83`，`main` 工作区干净；参考 LX
`e8c7ec1417a1bd5d302964903973f70cc1fd97e8`。用户授权真实音源联网验证及最终提交推送。

1. 对照 LX Home/Vertical、PlayerBar、PlayDetail、Setting 与 musicSdk，落实顶栏、左抽屉、底部播放条、封面/歌词歌曲页。
2. 本地曲库消费 Shell 同一 FileManagerCategoryCatalog；多平台搜索与歌词各自保留平台身份、分页、取消和明确错误。
3. 导入音源加密保存、显式启用，专属受限 QuickJS 执行，不向脚本暴露 AI 工具/文件/账户；复用统一网络路由与下载 owner。
4. 音乐专属设置接入设置首页；退出后复用浏览器球体与长按关闭手势，保持来源导航和播放现场。
5. 定向测试解析、歌词、异步代际与来源返回；真实联网检查；串行 Debug 构建；精确文件审计、提交、新鲜克隆与推送 ref 核验。

非目标：账户登录和云端写操作、WebDAV/OneDrive 同步、发布及修改参考仓库。不得用无效开关冒充引擎不具备的 offload/无缝能力。
风险：服务限流/权限、临时 URL、脚本无限执行与凭据泄漏、歌词错位、快速切歌和后台回调。回滚以本轮提交逆向差异为单位；不更改已有文件索引或下载库所有权。
当前状态：主要音乐工作台实现、本地回归与 Debug APK 核验通过；完整 LX 等价范围仍部分完成，设备视觉、后台音频与交互仍需 `verification_pending`。

### 2026-09-28 续接实现与对照

本次保留基线上的全部音乐未提交改动，继续使用 LX `e8c7ec14`。对应文件与实际范围如下：

| LX 参考 | Kiyori 实现 | 当前结果 |
| --- | --- | --- |
| Home/Vertical/Content、Header、DrawerNav、PlayerBar | MusicPlayerPage、MusicBottomBar | 顶栏、左抽屉、底栏、最小化；复用 Kiyori Compose 主题 |
| PlayDetail/Vertical、Pic、Lyric、Player | MusicSongPage | 封面旋转/单行歌词、双页切换、歌词点击 seek、翻译、时间偏移、队列及定时暂停 |
| config/defaultSetting、Setting/settings | MusicSettingsContent | 音源、音质、模式、音量、当前曲速、歌词、列表显示、搜索历史、下载设置真实接线 |
| musicSdk/wy、tx、kg、kw、mg | MusicCatalogApi | 五平台搜索、基础歌词；网易云排行榜与公开歌单 |
| userApi request/inited | lx_bridge、MusicSourceClient/Service | 受限 musicUrl ABI、加密导入后手动启用、资源限制与取消 |
| 本地与列表 | 原 FileManagerCategoryCatalog、MusicWorkspace | 共享本地索引、文件选择、自建列表/收藏/历史、下一首/追加/移除队列 |
| 下载 | 原 BrowserDownloadManager | 音频/LRC/翻译歌词独立任务；独立下载音质与命名 |
| 退出恢复（用户追加要求） | Shell、KiyoriMusicMinimizedIndicator | 可拖动悬浮球、长按右上角关闭，替换退出后的长条 |

修复：清空搜索词和分页查询变更的旧结果覆盖；图表/搜索共用结果串页；QQ LRC 换行损坏；
解析中取消、队列编辑及通知切歌使用旧队列；队尾恢复位置；超过 2000 首列表点击越界；
读取失败覆盖加密资料；音源假 200、重定向内网与 IPv6 ULA/CGNAT；旧解绑释放新运行时。
脚本无需读取宿主凭据；示例源及测试音频仅保留在被忽略的 `work/music-source-test/`。

2026-09-28 实际桌面联网证据：五平台检索有曲目返回（网易云 20 条/页、QQ 30 条/页）；
用户示例源对五平台测试曲均解析成功且下载 HTTP 200、有效 ID3：网易云 4,464,684 字节，
QQ/酷狗/酷我各 4,317,292 字节，咪咕 4,317,311 字节。此为 Node VM 脚本加真实网络结果，
不冒充 Android Binder/QuickJS 设备验证，也不代表每个平台返回不同音频版本或所有音质可用。
四平台歌词正文有效：网易云 43 行、QQ 68 行、酷我 63 行、酷狗 68 行；咪咕搜索所给
`tyqk.migu.cn` 歌词地址 TLS 校验失败，未关闭证书验证或自动换端点。

仍未等价：账户登录/账户歌单、MV/评论、桌面歌词、LX 备份、云同步/OneDrive、下载标签与内嵌附件、
全部 LX 主题及设置选项；属于后续阶段，不使用空控件伪装实现。设备视觉/横屏/大字体、音源隔离进程、
锁屏/通知/耳机和后台播放继续 `verification_pending`。操作入口见[用户指南](../../user-guide/music_player.md)。

### 2026-09-28 本地交付证据

| 检查 | 结果 |
| --- | --- |
| 定向 JVM | 140 项、0 失败/错误/跳过；MusicLibraryPolicy、MusicPlaybackPolicy、KiyoriMusicNavigation、KiyoriShellState、PlayerPolicy、PlayerSurfaceLeasePolicy |
| 脚本桥 | `node --test ci/test/music_source_bridge.test.cjs`：5 项通过；宿主隔离、回调/取消、异步请求、错误脱敏和资源限额；当前为手动运行命令 |
| 主题边界夹具 | `test_m05a1_design_theme_accepts_pure_owner` 与 `test_m05a1_design_theme_rejects_owner_or_dependency_drift`：2 项通过 |
| 架构与正式准备 | 项目 `.venv` 执行 `check_architecture_boundaries.py --require-main`、`check_formal_readiness.py --require-main`：PASS |
| 文档 | `check_documentation.py --base 443db4fec54e8438c23ef69d996e345e2027ec83`：542 文件、0 问题；目录仅新增音乐指南入口 |
| 最终 Debug | `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，1m 37s，239 任务，32 执行 |
| APK | `apps/android/build/outputs/apk/debug/app-debug.apk`，588,977,898 字节，2026-09-28 12:28:44；com.kiyori / 45 / 0.1.0，minSdk 26、targetSdk 36 |
| 包体 | `aapt` 确认非导出 `:music_script` isolatedProcess；`apksigner verify --verbose` v2 有效；`zipalign -c -P 16 4` 通过，QuickJS 三个 PT_LOAD 为 16384；桥及归属许可证与源码一致 |
| 真实音频样本 | 五份 `ffprobe` 均成功，MP3 / 44100 Hz / 双声道，时长约 269.75–278.96 秒；仅说明音频有效，不代表 Android 实播 |

APK SHA-256：`ae4a4e214c556ae30bab68dc6ab3ec2d89241761997d7639bfde80d151609203`。
未执行 Lint、Release、设备安装/实播、账号云写或远端 CI；Gradle 10 弃用提示仍为现有工程提示。
提交前父仓库与 origin/main 均在起点，libraries/terminal 干净；最终精确审计 42 文件，未混入私有脚本、音源密钥、
测试下载音频或 work 日志。新鲜克隆针对候选提交执行，Git 最终 ref 由交付报告核验。
首次推送被 GitHub 以 PAT 缺少 workflow scope 拒绝；撤回可选 PR Check 接线，保留测试文件与本地证据，
不修改凭据权限。生产代码和 APK 不受这次交付范围调整影响。

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| P0/P1 | 无 Surface 音频、统一工具、系统媒体控制、音乐视频现场、工具箱音乐页、mini bar、加密恢复 | 实现与本地验证完成；`verification_pending`，设备验收待进行 |
| P2 | 网易云只读在线、账号隔离、搜索/歌单/URL/歌词 | 未开始 |
| P3 | 账号写操作、收藏歌单、历史及独立远端上报开关 | 未开始 |
| P4 | 本地曲库扫描、下载、标签及附件 | 未开始 |
| P5 | 其他平台、受限 LX 脚本兼容 | 未开始 |
| P6 | LX 导入导出、独立 WebDAV、OneDrive | 未开始 |
| P7 | 完整 UI、歌词、无障碍及性能收口 | 未开始 |
| P8 | 原 LX 客户端持续双向同步兼容 | 独立后续阶段 |

上述 P2–P7 是完整长期迁移阶段。2026-09-28 已提前实现各阶段中的匿名搜索、公开歌单、
本地索引、列表历史、下载、五源 musicUrl 与原生详情页子集；整阶段仍未完成，不能因部分交付改成 DONE。

## 2026-09-26 实现与验收（历史）

- 播放 owner 保持 PlayerSession；删除 AI 音乐专用 ExoPlayer。音乐队列与挂起现场由同一 owner 保存。
- 音乐加载经过后台服务/焦点和 Surface 脱离确认；快照与自然结束事件增加加载身份检查。
- 工具箱目录注册内置音乐入口；页面通过 Shell 保存来源，Dialog 隔离系统返回。mini bar 位于有底栏页面上方，收起不停止播放。
- 恢复快照使用 Keystore 加密、原子替换、应用私有 no-backup 路径；损坏和授权失效显式报告。
- 不自动换源、降音质、替换歌曲或远端上报；本轮无网易云接口，也不假设第三方源已能播放。
- 续接审查修正音乐异步服务许可、旧暂停快照、焦点 duck 策略、停止后的 EOF、崩溃恢复焦点、全屏视频 Activity 退出与队尾结束快照。服务启动拒绝显示错误，不切换其他引擎；准备失败后阻止服务申请和迟到回调清除错误，防止旧媒体误恢复。
- 工具箱分组测试按稳定 ID 定位工具，并保留新增音乐项；首轮 167 项中的 1 项遗留失败已修复。当前回归结果和最终构建证据见下节。

## 2026-09-26 收尾计划与证据（历史）

1. 审阅唯一播放 owner、AIDL 加载身份、Surface 释放、系统服务和 AI 参数兼容；保留已有音乐实现及参考仓库原状。
2. 执行播放器、Surface、协议、音乐许可、Shell 来源和工具箱定向回归；不扩大到无关单元、Lint 或 Release。
3. 检查文档、架构边界与正式准备；架构快照仅接受本轮明确新增的音乐服务、AIDL 命令和 Shell 入口。
4. 串行执行最终 `assembleDebug`，核验 APK 时间、哈希、包标识及媒体服务。
5. 审计精确文件、敏感内容、产物和固定子模块；提交后检查候选树链接与新鲜克隆，再推送 `origin/main` 并核对远端 ref。

风险与回滚：缺少真机音频/生命周期证据，保留 `verification_pending`；没有账号或云端依赖。回滚以本阶段提交的逆向变更为单位，不覆盖其他工作。

2026-09-26（Asia/Shanghai）本地验证结果：

| 检查 | 结果与证据级别 |
| --- | --- |
| 定向 JVM 回归 | `:app:testDebugUnitTest`，168 项，0 失败、0 错误、0 跳过；播放器策略、Surface lease、运行时协议、音乐许可、音乐导航、Shell 状态、工具箱目录七个测试类 |
| 架构边界 | `.venv/Scripts/python.exe -B ci/script/check_architecture_boundaries.py --repository . --ownership config/architecture/package-ownership.toml --require-main`：PASS |
| 文档 | `check_documentation.py --repository . --base 5f59529b49ac987a9e4f51a2aac79d887b5753b2`：541 文件、0 问题；已生成并审阅目录的最小差异 |
| 正式准备 | `check_formal_readiness.py --repository . --require-main`：PASS；项目 `.venv` 执行 |
| 最终构建 | `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，59s，239 个任务（23 执行、216 up-to-date）；包含 launcher、script proxy、player runtime 包体检查 |
| APK 元数据 | `apps/android/build/outputs/apk/debug/app-debug.apk`，588,977,682 字节，2026-09-26 23:23:39；`com.kiyori` / 45 / 0.1.0，minSdk 26、targetSdk 36；媒体服务非导出且声明 mediaPlayback 类型 |
| APK 签名与布局 | `aapt dump badging/xmltree`、`apksigner verify --verbose --print-certs`、`zipalign -c -P 16 -v 4` 通过；v2 签名有效，68 个 ARM64 共享库与 shell launcher 的 ELF PT_LOAD 均至少 16 KB，库 basename 无重复 |

APK SHA-256：`2ed074a66218adbf301304b98d1feb5a7fe6e9cff41b1bb58e04bfafb3524e4b`。

构建仅报告既有 Gradle 10 兼容弃用提示，不包含失败；本轮未运行 Lint、Release、设备安装或账号接口。提交范围为本阶段 37 个源码、测试、架构配置及文档文件，APK 与 `work/` 日志不入库。候选提交的新鲜克隆与远端 ref 结果由最终交付记录核验。

## 必需设备验收

状态 `verification_pending`：MP3/FLAC/M4A 和含封面音频的无画面输出；锁屏 60 分钟；通知与蓝牙/耳机控制；焦点、来电、TTS、录音；音乐→视频→手动恢复；快速切曲/加载时暂停；进程死亡恢复；无权限/损坏文件/过期直链；代理与 VPN；深浅主题、长标题、大字体、横屏、TalkBack、Back 和键盘遮挡。构建和 JVM 测试不能替代这些证据。

## 回滚与下一步

以本轮精确差异逆向回滚，不清理用户工作区。音乐恢复格式独立，不改 LX 数据、视频设置和账号。
2026-09-28 用户已授权推进 UI、多平台、本地与脚本；这些增量的设备验收仍须与 P0/P1 一并闭环。
