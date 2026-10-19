---
status: verification_pending
---

# 工具箱 UI 与功能完善

## 任务契约

2026-10-20，基线 `main@8e10047073778866de2a3774696f084ce1e681f9`，工作区干净。
目标是逐项审查工具箱全部内置工具、配置页与可达子页面，参考现有文档、音乐、哔哩哔哩、
番剧的紧凑 Material 设计，统一信息层级、输入、操作与反馈，并修复有证据的问题。
本轮用户授权完成后提交推送 `main`；不发布附件、不部署、不安装或操作设备。

## 约束与设计

- 复用现有 Material 主题、语义颜色、圆角与共享顶栏/抽屉；成熟影音页面作为来源。
- 缩小工具表单的视觉密度，同时保留系统字体缩放、键盘操作和控件语义。
- 工具稳定 ID、常用/分组/颜色、自定义扩展入口及各领域唯一 owner 保持兼容。
- 合并或删除须以实际重复、无消费者或不可用入口为证据，不按名字猜测用途。
- 不改全局字号、播放器、浏览器或终端子模块协议，不引入服务回退或替代执行路径。
- 回滚通过反向补丁或后续 revert 提交，保留源文件及用户数据。

## 执行计划

1. 核对注册目录、所有页面及子页面，建立来源与问题矩阵。
2. 提取工具专用紧凑表单与排版，逐页应用并修复任务生命周期、输入和反馈问题。
3. 核对参考工具、配置/权限/管理抽屉及动态扩展边界，同步产品契约和用户指南。
4. 定向行为验证、文档检查、串行 Debug 构建、APK 核验、差异及提交树审计。
5. 提交推送并核对远端 SHA；设备、真实服务及用户视觉验收独立标记 `verification_pending`。

## 审查与实现矩阵

本轮静态核对 19 个固定 TOOLBOX 路由，加文档、音乐和内置记忆库，共 22 个入口。
动态扩展数量由实际注册目录决定，不把用户尚未安装的插件算作固定工具。
以下是逐入口及主要可达子页的调用链、状态与布局审查，不代表逐行审完全部领域源码，
也不代表所有网络、权限、解码和设备场景已运行。

### 成熟参考与子页面

| 工具 | 核对的页面/状态边界 | 本轮处理与依据 |
| --- | --- | --- |
| 文档 | 工作台、库、搜索、窗口/最近关闭、阅读器、内部设置；`DocumentWorkbenchHost` 与 Workspace 的未保存/待恢复/导出保护 | 作为共享圆角、紧凑层级与抽屉的参考；保留原文档正文、连续画布和唯一数据 owner，不把普通表单字号应用到正文 |
| 音乐 | 本地、搜索/歌单/排行榜、收藏列表、历史、下载、歌曲详情/歌词、队列、评论、音源、本地匹配、设置/备份；`MusicPlayerPage` 返回优先级 | 列表管理、链接、音源与本地匹配表单改用紧凑输入；保留原 MusicWorkspace、PlayerSession、下载与返回规则 |
| 哔哩哔哩 | 推荐、热门、番剧、影视、我的；搜索、详情/选集、字幕、评论、资源、账号/收藏/历史 | 核对 `BiliHubScreen` 保留页、`LocalIsCurrentScreen`、播放器与下载委派；保留已成熟顶栏、五栏和卡片，无依据不重建业务链 |
| 番剧 | 索引、时间表、追番、规则、我的；搜索、以图搜番、详情/来源/人物、历史、下载、规则管理、追番同步、多设备同步、存储、设置 | 核对 `AnimeScreen` 代际、取消、UtilityPage 分发与 repo owner；作为紧凑卡片、状态反馈来源，保留独立底栏与子页返回 |
| 记忆库 | 图谱/列表、文件夹、记忆/关系编辑、文档、日记、关联、批量删除、模拟搜索、设置和工具测试抽屉 | 七组表单统一紧凑输入；自动保存开关增加写入互斥与可见错误，不乐观伪造落盘值，保存中阻止抽屉退场 |

### 其余工具与子页面

| 工具 | 核对与完善 | 关键证据入口 |
| --- | --- | --- |
| 工具测试 | 参数、单项/批量执行、停止、结果全文；统一输入密度，沿用原互斥与结果 owner | `ToolTesterScreen` / `ToolTesterViewModelTest` |
| 文本转语音 | 配置卡、正文、导入/合成/试听/导出、设置互通；表单缩小，正文有界多行，动作可换行 | `TtsWorkbenchScreen` / `SpeechUiComponents` |
| 语音转文字 | 录音/文件、正文、复制/分享/保存、配置齿轮；共享紧凑卡片，保留原采集取消与 profile | `SpeechToTextScreen` / `SpeechToTextViewModelTest` |
| 应用权限管理 | 搜索、系统应用、详情/权限清单、返回和加载；纠正文案，保留筛选，关闭详情取消加载，列表错误可见 | `AppPermissionsScreen` |
| 默认助手 | 介绍、设置入口和系统导航；缩小巨型展示区，系统导航失败有日志和反馈 | `DefaultAssistantGuideScreen` |
| 命令终端 | 运行、环境安装/修复、旧自动配置入口；旧路由直接委托真实设置，删除建设中壳 | `AiScreens` / `TerminalToolScreen`；`libraries/terminal` 未修改 |
| 界面调试 | 工具主页、悬浮控件树/属性入口、授权返回；明确启动/停止，恢复页面时刷新悬浮窗权限，复用服务运行事实 | `UIDebuggerScreen` / `UIDebuggerComponents` |
| 音视频处理 | 命令、五类模板、运行时信息、帮助、成功/失败/复制；任务迁入 ViewModel、调度前占位、模板匹配实际 OpenH264 制品 | `FFmpegWorkbenchViewModel` / `closure_manifest.json` |
| 命令执行器 | 输入建议、预设分类、结果详情、重执行、历史清空；标准锚定菜单、有界完整输出、矮视口上部滚动 | `ShellExecutorScreen` / `ShellExecutorViewModelTest` |
| 应用日志 | 新增尾部预览/筛选/刷新、完整导出、清空确认；有界读取、UTF-8 首行边界、迟到读取代际和临时快照回收 | `LogcatPreview` / `LogcatViewModel` |
| 性能诊断 | 指标、暂停、错误/重试、指标说明；保留暂停状态，窄屏标签和值上下排列，显式重试采样 | `RuntimePerformanceScreen` |
| 数据库工具 | 参数抽屉、读写结果、表格、统计；紧凑输入，成功关闭抽屉/失败保留，写入反馈可见，按布局测量的底栏高度留空 | `SqlViewerScreen` / `SqlViewerOperationTest` |
| 模型服务商 | 官网 WebView、栏目、地址配置/保存/错误；名称对齐真实用途，URL/同源边界校验，损坏配置明确失败，旧完成回调过滤 | `TokenConfigWebViewScreen` / `ServiceWebsitePolicy` |
| 幻象进程限制 | 实际状态、修改确认、刷新、帮助、操作记录详情；串行任务、首步失败停止、部分失败保留、操作后读实值 | `ProcessLimitViewModel` / `ProcessLimitRemoverScreen` |
| 网页打包 | 目录/入口扫描、图标/导出参数、Android/Windows 导出；IO 读取、加载/空/错区分、目录代际、导出冻结来源 | `HtmlPackagerScreen` |
| AutoGLM 配置 | 准备、密钥、推荐/高级连接、保存、恢复原脚本；密码输入、冻结参数、端点校验、阶段失败反馈与立即互斥 | `AutoGlmOneClickToolScreen` |
| AutoGLM 执行 | 任务、虚拟屏、执行/取消、日志、离开确认；取消不重启、旧回调失效、等待退出、有界完整日志 | `AutoGlmViewModel` / `AutoGlmToolScreen` |

### 规范化取舍

- 采用局部 `KiyoriToolboxTheme`、`KiyoriCompactTextField`、`ToolboxSection` 与完整输出分块；
  不改变全局主题、系统密度、阅读正文或终端字号。保留焦点/密码/禁用/错误与系统字体缩放。
- 网页打包、应用日志、模型服务商更名保留原稳定 ID；默认助手归设备管理，用户覆盖优先。
- AutoGLM 配置与执行、Shell 与完整终端职责不同，保留入口。
- 删除未消费的 FFmpeg/工具测试包装函数；旧终端自动配置复用真实设置。
  不删除任何仍有实际用途的工具或原数据。
- 产品契约见[工具工作台](../../doc-src/contracts/toolbox_workbench.md)，
  使用路径见[工具箱指南](../../user-guide/toolbox.md)。根 README 无改动。
- 通用 section、输出与页面生命周期放入 `ui.components`；app 保留同对象兼容入口，
  URL 解析边界在 platform 层。移除三条已不再使用的历史依赖记录，语义色快照只移除
  进程限制页不再消费的两个 import；不新增白名单、扩大例外或禁用规则。

## 验证与交付

2026-10-20 的中间证据：首次 Kotlin 编译发现资源名和 Job 接线错误，修正后编译通过；
第一组定向测试 22 suites / 100 tests / 0 failures / 0 errors / 0 skipped。
新增真实紧凑输入布局测试后，发现测试宿主强制单根占满高度，修正宿主约束后继续验证；
不得将该失败隐藏为已通过。最终结果、APK 与提交在下方回填。

现场待验收 `verification_pending`：小屏/横屏/浅深色/系统大字体/IME/读屏、真实账号和网络、
语音录制与播放、WebView、FFmpeg 设备解码、Android 权限和自动化。
本轮未安装 APK、未启动模拟器、未执行真实系统修改、未调用外部业务服务或发布附件。

### 架构基线与检查

`check_formal_readiness.py --repository . --require-main` 通过；
`check_documentation.py --repository . --base 8e10047073778866de2a3774696f084ce1e681f9`
检查 583 个文档、0 问题。架构快照相关的两项 Python 回归通过。

完整 `check_architecture_boundaries.py --repository . --require-main --json` 仍失败 41 条。
在忽略目录中的干净起点克隆重跑，起点同样失败 41 条：语音页面/豆包依赖、过期语音
依赖记录、根 Composable 历史 hash 和设计消费快照未同步。本轮结果逐条消除行号差异后，
除了语义色实际移除项的预期集合变化外与起点一致；该快照剩余集合差异也与起点一致。
因此本轮无新增架构违规，但不能将完整架构门禁宣称为通过。

### 最终自动验证

以下命令均在仓库根执行，Android 命令先激活受管环境：

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:testDebugUnitTest --tests 'com.kiyori.feature.toolbox.*' --tests 'com.kiyori.feature.token.*' --tests 'com.kiyori.feature.knowledge.*' --tests 'com.kiyori.ui.components.KiyoriCompactTextFieldTest' --tests 'com.kiyori.app.ai.navigation.*' --tests 'com.kiyori.app.shell.KiyoriToolboxNavigationTest' --tests 'com.kiyori.feature.documents.DocumentWorkbenchSourceContractTest' --no-daemon --console=plain
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_architecture_boundaries.ArchitectureBoundaryTest.test_m05a2_semantic_design_accepts_split_owner ci.test.test_architecture_boundaries.ArchitectureBoundaryTest.test_m05a2_semantic_design_rejects_contract_or_consumer_drift
```

- 最终 JVM：26 suites、114 tests，0 failures、0 errors、0 skipped，`BUILD SUCCESSFUL`。
- Python 架构快照回归：2 tests，`OK`；断言与规则保留。
- 输入框测试实际测量生产组件，覆盖调用方焦点、可编辑动作、密码/错误/禁用语义与双倍字体增高。
- 新任务测试覆盖提交冻结/互斥、失败重试、owner 清理、取消与迟到回调、日志清空代际、
  UTF-8 尾部边界、emoji/CRLF 完整分段以及 URL 同源与路径边界。
- `git diff --check` 通过，未运行全仓 Lint、Release 或设备 instrumentation。

### APK 与交付边界

2026-10-20 串行执行 `:app:assembleDebug --no-daemon --console=plain`，
`BUILD SUCCESSFUL in 5m 42s`，240 tasks；核验标准目录实际产物：

- 路径：`build/android/app/outputs/apk/debug/app-debug.apk`。
- 身份：`com.kiyori`，`0.1.0 / 1`，native Debug，唯一 launcher，`arm64-v8a`。
- 大小：594879377 bytes。
- SHA-256：`130bd20dd7862d4696c72d33638fb2468bd7ed14f82230477a266ec69ffa3c77`。
- 独立 `audit_android.py` 通过：历史可信证书锚点匹配、签名 v2、ZIP/ELF 16 KiB 对齐、
  C++ runtime 唯一性/未定义闭包、JNI 和 native/dex 模式及两个辅助 APK 身份与签名。
- 审计报告位于忽略的 `work/toolbox-apk-audit.json`，不把产物或私有运行状态提交到仓库。

最终交付允许清单为 68 个源码、测试、资源、CI 快照和文档文件，已审计凭据、
异常产物、大小、链接与 gitlink。`libraries/terminal` 干净且固定提交未变；
fetch 后 `origin/main` 与起点一致。提交后继续运行候选树卫生、链接、本地化和新鲜克隆检查，
推送与最终 ref 以 Git 记录和最终交付报告为准。

本轮代码与本地验证已形成交付，整体状态为 `verification_pending`。
下一验收先在目标 Android 设备检查小屏/横屏/IME/字体缩放及返回，再按工具检查真实权限、
账号、语音、编码与自动化；另行处理基线已有的 41 条架构问题。
