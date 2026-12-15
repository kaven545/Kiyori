---
fork: https://github.com/Kiyori-CN/Kiyori
upstream: https://github.com/AAswordman/Operit
status: active
baseline: 166c941344dbcfb8317e12e6f45ff712ca80f125
legacy_design_reference: 24a2dfa91f0a4166dc58e5c4732d11861173f766
player_reference: 32f5f16988c1b2d5979eef692695bdef7232b7eb
hikerview_reference: 5de8809049e4710471f9f42642e54550ecf5dbe3
---

# 浏览器产品能力连续完善

## 2026-12-15 AI 视口与真实像素截图

- 基线 `7e69ac738`。复测 N1 为 390×844 CSS 布局成功但窗口高度不足，N2 为 360×600
  的文档视口和 390×650 的 inner 尺寸不一致。目标是让 Agent 明确区分布局、页面缩放与实际可捕获区域。
- 沿用内置 browser 扩展、同一 WebSession 和原有授权。由宿主规划后台窗口分块，维持页面尺寸、
  滚动及硬件合成。禁止改写作者布局、移动前台页面、放宽窗口边界或捕获其他应用。
- 验收覆盖尺寸判定、跨边界元素、二维末块、整页与窗口组合、预算、取消和移交，定向 JVM、
  扩展检查和 Debug 构建后用设备像素探针核对 Canvas、DOM 及恢复。每块可能来自不同帧。
  回滚使用本次提交的反向提交，无数据迁移。
- 当日 `:app:testDebugUnitTest --tests "com.kiyori.runtime.browser.browser.*"` 443 项通过，
  在线 provider 测试缺专用配置跳过 1 项。Robolectric 仅模拟 Chromium 的测量与帧边界，
  真实 FrameLayout、锚点移动、可见区域和移交复位断言通过。扩展与工具反馈 Node 测试 17 项通过。
- `check_formal_readiness.py --repository . --require-main` 与 `:app:assembleDebug` 通过。
  Debug APK 的 v2 签名通过，包内 browser.js 与编译结果一致，SHA-256（APK）
  `2fe2eae9e3e0c87623d044d96e5a9197b3f02d7570995ecafebcda3ce0b1ac09`。
- 全仓 `check_architecture_boundaries.py` 报告 20 条问题，列出的 16 个 Kotlin 文件均不在本次差异中，
  包括设置、聊天、文件管理、持久化及日志测试约束。未调整这些模块或规则。
- `verification_pending`。在 Android 14+ 真机后台运行[像素回归探针](../../../apps/android/src/androidTest/js/browser_surface_capture_probe.js)，
  核对 N1 末端蓝条、重复元素截图、N2 固定内容及恢复尺寸，另测取消与前后台交接，不以 JVM 结果替代设备像素。

## 2026-12-10 HONOR 日志根因修复

- 基线：`main@95e460d6bb8093d1ee0f581fcc3d7dd1de373ebf`，起点工作区干净。用户授权分析应用、网络代理与浏览器日志，修复、验证并提交推送。原始日志只在本机分析，不进入仓库。
- 目标与范围：修复首个 Activity 创建遗漏及计数漂移、安装后 APK 清理失败、压缩脚本导出误报、错误页被标为加载成功，以及代理取消误报与诊断缺口。保持唯一 owner、版本、用户节点、分流规则与持久化协议。
- 阶段与验收：日志时间线及调用链核实 → 状态与错误路径修复 → 生命周期、下载、浏览器、DNS 和脚本定向回归 → 串行 Debug APK 与实包审计 → 精确候选树、新鲜克隆及远端 ref 核对。
- 设计与风险：生命周期注册前移至主进程 Application，按 Activity 身份管理创建/启动集合。自动 APK 清理仅接受已证实缺失，权限、未知 provider 和存储失败保留记录。浏览器错误绑定文档 token，错误页 finished/commit 不成为成功页面；新增显式导航请求事件，避免把 WebView 回调时差误读为请求耗时。
- 网络与性能：普通取消保留原异常并按 INFO 记录，超时（含嵌套 `InterruptedIOException`）仍为真实失败；沿用脱敏边界。订阅旧 `fallback-filter.geosite` 在已有 fallback 解析器时迁至 `nameserver-policy`，已有显式策略优先，保留其余过滤器；不添加解析器、不改节点、不自动直连或重发。移除静态正则导出扫描和 presentation `NO_OP` 日志；短卡顿增加有界、限频的现场主线程栈采样。
- 日志事实：目标站点三次 WebView `ERR_CONNECTION_CLOSED` 与此前六次 Mihomo 出站 `context deadline exceeded` 对齐；核心运行健康不证明目标站点可达。13 条请求错误均标记 Call 已取消，原日志没有超时堆栈，不能认定为服务或核心故障。两次 529/559ms 延迟未达该监控器 1000ms 疑似 ANR 阈值，且缺少现场业务栈。
- 回滚与非目标：按本轮精确提交回滚，无数据迁移；不操作真机、生产服务、发布附件、依赖或终端子模块。站点当前可达性、启动性能、真实 SAF provider 与 HONOR 交互保持 `verification_pending`。
- 定向验证（2026-12-10）：九组 JVM/Robolectric 共 **81 项通过，0 失败/错误/跳过**（`work/honor-log-tests-20261210-final.log`，2m30s）；代理合同、真实网页诊断脚本与浏览器唯一运行时 Python 回归共 **21 项通过**。Node 在无联网/工具桥的沙箱中核对实际压缩包，16 个元数据工具均导出为函数；元数据解析仍保留每个工具的完整源码。正式准备 PASS，文档 620 文件零问题，差异检查通过。
- 最终串行构建：`:app:assembleDebug --no-daemon --console=plain` 成功（6m36s / 332 tasks），唯一 launcher、脚本代理与播放器打包合同通过。实际包为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，683717142 字节，SHA-256 `be5c23b56d3f80728cfa230ce40d01a98d7bf39b12cd2cb8fde08ddaf36238a4`。
- 实包审计：`tools/android/audit_android.py` 通过，V2 签名、ZIP/ELF 16 KB、JNI/动态依赖和内置能力合同通过，`deviceVerified=false`，报告 `work/honor-log-apk-audit-20261210.json`。初次使用通用 Debug keystore 锚点时明确失败；核对现有 Gradle Debug 配置实际沿用 Kiyori 签名后，从独立 signingReport 取得 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`，再完成审计，未修改签名配置。
- 交付状态：本地实现与上述检查完成；设备、目标站点出站及性能保持 `verification_pending`。按本轮 24 个文件的精确清单提交，不包含原始日志、APK、密钥、日记、工作检查点或子模块修改。候选提交形成后执行新鲜克隆与远端 ref 核对，后置 SHA 和结果由 Git 历史及本轮任务日记记录。

## 2026-12-09 外部 Intent 保存状态与崩溃报告页

从 `main@e37e993a2` 开始，修复以浏览器方式打开带 Custom Tabs 配色参数的链接后，停止
Activity 时 AndroidX 尝试序列化外部 `SparseArray` 的崩溃。同一入口合同覆盖对外图片编辑，
两个入口继续通过原路由解析 Intent，保留自有 ViewModel 状态恢复与 URI 授权。

报告页按恢复操作、诊断操作与证据组织，覆盖主应用、播放器、报告缺失和读取失败。复用原报告存储、
播放器代际与应用日志导出。交付验证包括保存与重建回归、报告页交互、Debug 构建及远端 ref。
设备验收覆盖外链进入后切后台、主应用与播放器恢复、系统文档选择器及横屏、大字号与深色模式。
如需回滚，按本轮提交回滚两处入口、报告页和契约。报告结构和磁盘数据沿用原格式。

- 2026-12-09 定向 JVM 回归 43 项通过，覆盖原始异常复现、路由保留与实例状态重建、图片编辑入口、
  报告生命周期和脱敏、缺失或读取失败、320 dp 短窗口滚动以及 900 dp 暗色双栏布局。
- `:app:assembleDebug --no-daemon --console=plain` 与实包审计通过。2026-12-09 工作区 Debug APK 为
  `com.kiyori / 0.1.0 (1) / arm64-v8a`，683,654,344 字节，签名、ZIP 和 80 个 ELF 的 16 KB
  对齐已核对。SHA-256 为 `288aced23723dbff637d9f3bacde7824e6da60db43b4b700f60526f568f6b0f2`。
  工作区构建含原有未提交番剧修改，本轮提交只含崩溃修复与相关页面。
- 现场状态为 `verification_pending`。目标设备仍需验证外链切后台、系统文件选择器和真实进程恢复。

## 2026-11-11 底部菜单、抽屉与子页完善

- 目标与基线：`main@241495fb8b5ea5716d2a9b2bfac3d05844266114`，起点工作树干净；完成源码初始左上定位、同文件管理器快速滚动、顶部与状态栏配色、控制台改名和移动，以及菜单关联界面的统一与功能纠错。用户授权构建、提交并推送 `origin/main`。
- 设计依据：`material-design-3-ui`、`md3e`，并于 2026-11-11 核对 Android 官方底部面板与默认无障碍指南。保持既有 Kiyori 中性浏览器表面、语义图标与统一三态抽屉，不升级依赖、不改变持久化数据和唯一 owner，不安装设备、不扩展阅读专项。
- 方案：控制台排在页内查找后，保存网页进入第三行；沿用历史/下载默认初始高度，执行与日志独立、编辑及结果可滚动，主操作固定。源码首次载入独立选择文首，滚动拖柄仅投影原编辑器视口，不移动光标、不修改文本。标题/元信息/系统状态栏采用同一表面层级。
- 全入口审查范围：加书签及文件夹选择、书签树/排序/导入导出/移动、历史及批量删除、下载及任务操作、扩展及脚本详情/编辑、UA、资源嗅探、网络/诊断日志及详情、工具箱及其子页、阅读、源码、广告标记、站点配置、设置来源返回。共用组件先解决触摸目标、选中语义、窄屏/大字和弹窗内容可达性，再对实际缺陷修改业务入口。
- 阶段：控制面与调用链调查 → 统一组件与明确功能修复 → 定向行为及原生布局回归 → 串行 Debug/APK 核验 → 最终差异审查、提交、新鲜克隆检查和远端 ref 核对。
- 风险与回滚：源码视口/软换行、控制台键盘与短窗口、书签排序/移动和删除范围须定向核对；按本轮提交回滚，不迁移用户数据。真实设备的状态栏、输入法、Back、TalkBack 和网页脚本兼容性分别保留 `verification_pending`。
- 实现：公共抽屉标题适配窄屏/大字，筛选使用 Material 选中语义，弹窗正文有界滚动、菜单行最小 48 dp；书签表单内联校验并固定确认区，文件备份严格 UTF-8/16 MiB 限制，同名目录移动绑定具体 ID；历史批量条目提供复选语义，UA 提供单选语义。源码独立窗口持有系统栏与 IME，默认文首及共用右侧拖柄；控制台修复超长输入后误跑旧内容和满缓冲定位新结果，增加日志跟随与时间。
- 定向验证（2026-11-11）：累计 75 个不同用例已有通过证据；主体 `work/browser-menu-tests-20261111-r4.log` 为 74 项中 72 通过、2 项新增弹窗失败，随后正式 Compose 测试时钟修正独立 Dialog 重组同步，`r5` 的 4 项通过，最终书签增量 `r6` 的 5 项全部通过（`1m51s / 239 tasks`）。未降低断言；其余 70 项涵盖生产控制台脚本、书签/历史/下载/站点策略、源码搜索、编辑器布局与工具箱几何。
- UI 证据：宿主原生渲染覆盖浅/深色、280/360 dp、双倍字号及短横屏；源码初始进度与 SetProgress、查找输入宽度、书签无效地址与修正、同名目录及短窗口确认可见性通过。截图位于 `apps/android/build/outputs/browser-menu-qa/`、`browser-console-qa/`；原生 TextureView 正文不由宿主截图完整呈现，不能据此验收设备正文、系统栏或 IME。
- 最终串行构建：`work/browser-menu-assemble-20261111-final.log`，`:app:assembleDebug --no-daemon --console=plain` 成功，`1m12s / 308 tasks`；实际包 `build/android/app/outputs/apk/debug/app-debug.apk`，`2026-11-11 22:55:13 +08:00`，`790506774` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`；SHA-256 `87fc48c4830902e13b0e98f42f463dea973ba85218bf213d4c9094822e11a20e`。
- 实包与本地检查：`work/browser-menu-apk-audit-20261111.json` 核对既有证书、V2 签名、唯一 launcher、ZIP/80 个 native ELF 的 16 KB 对齐、JNI 与辅助 APK；`deviceVerified=false`。审计最初因 shell Java 与锁定版本不同而明确失败，按仓库选择器使用 `27+35` 后通过，未改工具链或略过检查。formal readiness PASS，文档 `600` 文件零问题，`git diff --check` 通过。
- Git 验收方式：仅提交本轮浏览器、共享编辑器投影、定向测试与三份文档的精确文件清单；不包含 `work/`、APK、日记、私有配置或 terminal 子模块改动。候选提交后执行新鲜克隆及固定 gitlink 检查、推送 `origin/main` 并核对本地/跟踪/远端 ref；实际 SHA 和后置结果记录于任务日记。

## 2026-11-09 网页控制台

- 目标：在一级菜单第二行第五项“工具箱”内接入可输入 JavaScript、查看结果/错误和当前页面日志的人工控制台。
- 基线：`main@43a078dbb4c341ac6dd65344f2d95e7443dc7d95`。保留既有阅读集成、文档检查器及其他未提交修改；仅审阅、提交并推送本轮精确文件清单。
- 设计：命名“网页控制台”，第三行第三格使用 Code 图标；沿用浏览器三态模态抽屉，分执行/日志两页，提供模式、示例、历史复用、筛选、复制、面板清空和明确超时状态。
- 执行方案：比较直接执行、eval 完整 REPL 与嵌入第三方 DevTools 后，采用 WebView 直接编译的表达式/异步脚本两模式；避免 CSP unsafe-eval 依赖、第二状态 owner、第三方资产和重复执行副作用。保留现有 WebSession 的日志收集，通过文档 token 投影。
- 资料：2026-11-09 核对 [Android WebView 执行接口](https://developer.android.com/reference/android/webkit/WebView#evaluateJavascript(java.lang.String,%20android.webkit.ValueCallback))、[Chrome Console 执行说明](https://developer.chrome.com/docs/devtools/console/javascript)与[功能参考](https://developer.chrome.com/docs/devtools/console/reference)；移动端采用明确模式与单次作用域，不冒充 Chrome 完整 REPL。
- 阶段：控制面与关键调用链核实 → 生产执行协议及抽屉 → 生产 JS/页面身份/布局行为验证 → 串行 Debug 与实际 APK → 精确提交、新鲜克隆检查与远端 ref 核验。
- 范围：当前顶层网页、一次面板内存、有界输出及异步结果。非目标为完整 DevTools、断点、frame 选择、词法 REPL、持久历史、AI 新工具及设备安装。
- 风险与回滚：任意网页代码可有副作用；超时/结束等待不表示中止脚本，离页丢弃结果。按本增量提交回滚，无用户数据 schema 或依赖变化。
- 定向验证（2026-11-09）：`work/browser-console-tests-final-ui.log` 为 `4 suites / 7 tests`、零失败/错误/跳过，`4m14s / 239 tasks`。生产 JS 夹具覆盖 19 场景，包含 Promise、抛错/拒绝、循环值、Getter、截断、Map/Set/Date、禁用 eval/Function、释放与导航失效；文档日志投影和剪贴板聚合边界通过。
- UI 证据：生产 `BrowserConsoleContent` 在 `360×640`、`280×520`、`280×640 / fontScale=2`、`640×280` 下生成执行/日志八张原生内容图，核对输入、固定运行按钮、日志级别和筛选空态。公共抽屉窗口、Android 键盘、Back、严格 CSP、真实 DOM/网络和各 WebView provider 保持 `verification_pending`；本机内容渲染不代替设备验收。
- 本地检查：formal readiness PASS，文档 `597` 文件零问题，`git diff --check` 通过。
- 最终串行构建：`work/browser-console-assemble-final.log`，`:app:assembleDebug --no-daemon --console=plain` 成功，`21m16s / 308 tasks`。最终包 `build/android/app/outputs/apk/debug/app-debug.apk`，`2026-11-09 17:12:46 +08:00`，`783110919` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`；SHA-256 `fdb5ce3e0c3db3d0bbdd6af57bcad688f0b27acfd1e6c21712a606b3f64e7545`。
- 实包审计：`work/browser-console-apk-audit.json` 核对既有证书、V2 签名、唯一 launcher、ZIP/全部 ELF 的 16 KB 对齐及 native 输入；三个新增控制台实现类已核实进入 DEX，`deviceVerified=false`。APK 由当前完整工作区构建，包含原有未提交阅读集成等修改；本增量提交只包含控制台精确清单，不把完整工作区包冒充为仅候选提交产物。
- Git 验收：按本节精确文件清单提交并推送 `main`；候选提交的新鲜克隆与 terminal 固定 gitlink 检查、远端 ref 一致性在提交后核验，实际 SHA 和命令结果记录于任务日记。

## 2026-10-28 正文边缘拖选与紧凑动作菜单

- 基线：`main@099eb9675c0240bd38345d815ef00af6f0fbfccf`；保留既有下载文件名修复及一个未推送提交，用户授权最终全部审阅、提交并推送 `origin/main`。
- 目标：正文长按或拖柄到上下边缘时连续滚动并扩展选区；菜单采用截图所示白底黑字、紧凑圆角的“问AI / 复制 / 全选 / 搜索 / 翻译 / 分享”。
- 范围与非目标：只修复文本选择链及其生命周期、布局和动作边界；复用 WebSession/WebView、AI 草稿、搜索及翻译配置，不新建浏览器运行时、不改输入控件的系统编辑、不升级依赖、不操作设备。
- 阶段计划：① 核对正文助手、触摸流和动作 owner（已定位缺少滚动循环、首次长按吞移动及菜单尺寸估算）；② 实现 RAF 边缘滚动、嵌套容器、选区失效/取消与文档保护；③ 实现六动作、实测尺寸定位和选文翻译；④ 执行生产脚本行为夹具、定向 JVM/文档检查、串行 Debug 构建与实包核验；⑤ 审计全部候选文件、提交、新鲜克隆验证和远端 ref 核对。
- 风险与回滚：缩放视口、动态 DOM、嵌套滚动、拖柄反转和窄屏大字体须分别验证；按最终提交整体回滚代码，不改网页或用户持久数据。
- 验收：自动证据和最终包体在本节回填；目标 HONOR/其他 WebView 的真实网页、拖选手感、系统分享及 AI/翻译服务保持 `verification_pending`。
- 实现结果：首轮长按和拖柄共用逐帧边缘滚动，覆盖嵌套容器接续、方向反转、触摸取消、多指、失焦/后台；中央停指或滚动耗尽后停止空转。只绘制可见行，断开节点使选区失效；文档代际变更替换监听器。菜单采用已有浅色表面、13sp 字体及实测尺寸定位；六动作复用 AI 草稿、当前引擎/Profile、系统分享及加密翻译配置。选区独立于菜单显隐阻挡历史侧滑，Back/离页清除。
- 定向证据：`work/browser-selection-tests.log` 的 11 套件共 `83/83`，覆盖选择、菜单实际 Compose 渲染、原生编辑分流、Back、下载文件名、翻译批次/客户端，以及既有未推送图片生成比例/诊断/布局回归。普通字号 360/280dp 和 280dp 双倍字体渲染通过并人工查看 PNG，六动作回调与窄屏横滚通过。资源释放收口后源码冻结，`work/browser-selection-tests-final-03.log` 最终选择生命周期 `2/2`，`3m36s / 163 tasks`；中间一轮因编译快照仍为优化前脚本而触发中央停指断言，未降低断言，完整重编后通过。
- 检查边界：formal readiness PASS；文档 `591` 文件零问题，`git diff --check` 通过。额外全仓架构检查 FAIL，报告 `53` 项既有语音设置/工具箱跨层引用、持久化和路径/消费者快照漂移；根页面快照在本轮起点也已不匹配（HEAD 源码摘要 `09AB2C85F20E93C24BAA8025747B11F3AFD6810C91B168E8FBD0252101E939B7`），本轮 AI 选文装配继续改变其摘要。不更新这些历史快照来伪装全仓通过，此项仍未关闭。未执行 Lint、Release、设备或真实翻译服务测试。
- 最终串行构建：`work/browser-selection-assemble-final.log`，`:app:assembleDebug --no-daemon --console=plain` 成功，`1m57s / 241 tasks`；单 launcher、脚本代理与播放器打包检查通过。最终 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `702788278` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，SHA-256 `a3d6853e4a3ef9aa6d3742f027eb86f0b3c581cf4617ed87849356d275cc4af4`。完整实包审计 `work/browser-selection-apk-audit.json` 核对既有证书、V2 单签名、ZIP/全部 73 个 ELF 的 16 KB 对齐及 native 输入，`deviceVerified=false`；已更新同目录摘要与 build-info 旁车。
- 设备最短验收：① 在原长文网页长按后向下/向上拖至边缘并停留，确认持续滚动、选区扩展及反转，松手即停；② 拖动两端手柄、嵌套滚动区域、缩放、大字号/窄屏菜单、切页/切标签/后台/Back 分别复测；③ 逐一检查六动作，问AI确认草稿与目标对话，翻译确认语言/设置/请求/关闭取消/主动重试，分享确认选文完整。原下载 `.apk` 文件名及 SAF 保存/打开与图片生成比例/诊断沿用各自现场队列。

## 2026-10-28 下载文件后缀修复

- 基线：`main@8c22d858f01b401dc43d4f323bff5235d9a18ee6`，工作区干净，本地领先 `origin/main` 一个提交；仅修复并本地验证，不提交推送或操作设备。
- 目标与范围：修复 APK 等明确文件名被 MIME 改成 `.bin`，覆盖网络下载、媒体候选、内联默认命名、系统下载和 SAF 保存/打开；复用唯一 BrowserDownloadManager，不改下载协议、任务 schema、历史文件或用户手动命名。
- 计划：核对入口与保存链 → 统一文件名及通用 MIME 策略 → 定向跨 SDK 回归、文档检查 → 串行 Debug 构建和实际 APK 核验。
- 根因与方案：框架 `URLUtil.guessFileName` 按 MIME 修改后缀，内联 MIME 分支没有 APK 映射，SAF 沿用通用 MIME 可再次补 `.bin`。统一按 RFC 6266/5987 解析响应头并保留明确后缀，仅在缺失时补全；通用 MIME 结合后缀解析。定向回归发现现有 WebKit 1.17.0 解析器会把扩展文件名中的字面 `+` 改成 `2b`，因此不使用其错误的扩展值解码，不升级依赖。
- 依赖、风险与回滚：沿用既有 OkHttp 与系统 MIME 映射，无新增依赖。服务端没有可用名称或具体类型时不能推断 APK；不按内容猜测、不自动重命名已有文件。回滚本轮补丁即可，原数据格式保持兼容。
- 定向验证（2026-10-28）：`BrowserDownloadFileNamePolicyTest`、`BrowserDownloadPolicyTest`、`BrowserDownloadDrawerPolicyTest` 共 `69/69`，零失败、错误和跳过；新增策略在 Robolectric SDK 28/35 下各 14 项，覆盖 APK/ZIP/PDF、中文扩展响应头、加号/引号/分号、声明字符集、无效扩展字段、签名 URL、复合后缀、未知类型、安全名称及通用 MIME。该证据不等同于真实下载现场。
- 本地检查：正式开发准备 PASS，文档 `591` 文件零问题、页内导航同步，`git diff --check` 通过。测试启动时的 PowerShell 参数引用和手动下载入口所需导入已修正；未调整依赖、版本、数据库或子模块。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`（关闭 Kotlin 本地统计）成功，`3m33s / 241 tasks`；单 launcher、脚本代理和播放器打包验证通过。实际 `build/android/app/outputs/apk/debug/app-debug.apk`，`2026-10-28 09:22:09 +08:00`，`702048231` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`；身份、模式、稳定摘要和 V2 单 signer 验证通过。SHA-256：`cfd7c33b4c6ebc8aacd44ce7ec92a974b5339596fdaade9d4df50e68bda6a7f2`。
- 验收状态：实现与本地验证完成，6 个文件保留在未提交工作区，HEAD 不变；未提交推送或操作设备。目标设备原网页、系统 DownloadManager 和 SAF 文件提供器的下载文件名、保存与打开复测保持 `verification_pending`；历史 `.bin` 文件不自动改名。

## 2026-10-23 动态翻译缓存与悬浮交互续修

- 基线：`main@39a470848bee61ac40b5ef1481d340c34c51f3b5`，工作区干净；用户授权本轮实现、验证、提交并推送，不操作设备、不内置密钥。
- 目标：动态新增/显现正文自动翻译；恢复原文与翻译可来回切换且复用成功缓存；横条固定位置、语言箭头在两个等宽选项之间居中；独立紧凑语言弹窗；上下滑动页面时收为右侧图标，点击展开。
- 方案：保留同一 WebView 和独立配置 owner，增加仅存当前文档的变化监听与缓存；合并变化、串行请求、抑制自身写入，不自动重试失败请求。恢复保留缓存、暂停外发；语言/服务变化和关闭清理旧文档监听与状态。
- 阶段：文档控制器与缓存生命周期 → 自动任务/滚动事件协调 → 独立定位的横条与语言弹窗 → 生产 DOM、缓存/取消/预算回归 → 串行 Debug 和实包审计 → 精确候选提交、克隆与远端核验。
- 风险与回滚：自动翻译新增文字会继续调用用户保存的服务，沿用有界节点/字符和响应限制，达到上限或失败明确提示并停止外发；不增加 JS 原生桥、不覆盖 WebView 触摸监听。仅撤销本轮提交可回滚，配置格式不变。真实站点、触摸、键盘/Back 和视觉验收保持 `verification_pending`。
- 实现：同一文档/配置内保留原文、译文和有界片段缓存；恢复暂停、翻译复用，动态变更去抖合并且不取消已发请求，错误停止自动执行。窗口失焦时暂停新请求；语言菜单单独定位，不改变横条窗口焦点/尺寸。右侧图标保留进度或提示状态，点击展开；放大字体适当扩展操作按钮。
- 回归（2026-10-23）：最终 `7 suites / 27 tests`，零失败、错误和跳过；生产 DOM 夹具覆盖新增、隐藏后显现、自身写入抑制、暂停/恢复、晚到结果拒绝、站点改字、预算不重复计数、纵向手势与监听释放；缓存验证同文去重、再次执行无新请求、不同配置隔离及失败不缓存；弹窗几何覆盖左右边界、上方定位、固定横条和短屏/键盘。首轮显式外部配置测试因未启用而跳过，最终筛选不包含该测试；本轮未重复真实付费接口调用，上一节的真实服务证据保持原日期和范围。
- 正式开发准备通过；文档 `589` 文件零问题。轮询与模式解析失败改为脱敏提示并停止，防止异常逸出；最终保护补丁后重新回归与构建，首包不能作为交付产物。没有改动供应商接口协议、依赖或已有架构门禁规则。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain`（关闭本地 Kotlin 使用统计）成功，`48s / 240 tasks`。实际 APK 时间 `2026-10-23 23:41:45 +08:00`，`607446340` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`；SHA-256：`fef5fc5df6b1caa15f32779400916555443548b34fe2f3397c06eebe2108960b`。
- 实包配置证书/V2 单 signer、单 launcher、71 个 native 库的 ELF/ZIP 16 KiB、C++ 符号闭包、搜索/runtime JNI 及 Anima 服务合同审计通过；`5941` 文件的用户凭据值扫描无命中。候选仅本轮 `12` 文件，临时私有扫描输入不提交并在核验后清除。Android 真实触摸收起/展开、菜单视觉与固定位置、后台往返及原站动态翻译仍为 `verification_pending`。
- 候选反向审阅续修：轮播/虚拟列表移除已翻译节点后再插回，旧逻辑会遗漏离线原文恢复；现于节点回收、恢复和关闭时一并还原未被站点改写的离线节点，并增加生产 DOM 复现回归。该修正后再次执行 `27/27` 回归、串行 Debug 和实包审计，上述最终产物已包含此修正。

## 2026-10-23 翻译横条、共享抽屉与长正文修正

- 基线：`main@c6fa2046d405408771c9ed06a73cf29c6b62b7bd`，工作区干净。本轮按用户授权修改、验证、提交并推送 `origin/main`；不安装或操作设备，不内置密钥。
- 阶段：先复用下载/历史所用三态抽屉和标题；补全全屏状态栏安全区；改为默认横条并自动翻译、独立向上语言选择；修正 DeepSeek 结构化协议和正文过滤；最后回归、串行 Debug、实包审计、候选提交与远端核验。
- 交互合同：横条顺序固定为源语言/展开箭头、右箭头、目标语言/展开箭头、恢复原文、设置、关闭。首次无已保存配置时只提示进入设置；已有有效配置时打开即翻译，选语言或保存新配置后重新翻译，不再使用开始确认或新增内容按钮。
- 风险与实现：DeepSeek 显式使用官方 JSON object 输出与稳定编号，不自动重试或换服务；排除图标/私有区非语言文本，逐节点提交已完成批次，失败保留可恢复译文并显示脱敏类别/批次。语言、配置变更和关闭时取消旧任务并恢复原文，严格核对同一文档。
- 验收与回滚：生产 DOM、协议/批次/错误回归和较长固定公开文本真实服务请求；串行 `assembleDebug`、实包身份/签名/JNI/16KiB、文档及候选检查。按本增量提交回滚，配置格式兼容；视觉、系统栏、Back 与真实 WebView 保持 `verification_pending`。
- 真实接口证据（2026-10-23）：百度与 DeepSeek `deepseek-flash` 均通过生产 Kotlin client 的固定文本请求；DeepSeek 另经 UI 共用的生产分片执行器完成 `33` 节点、`4059` 字符、`4` 批请求，包含跨批次长节点；自动识别转简体中文和简体中文转英文均成功。没有自动重试，私有配置与报告不提交。
- 根因边界：已识别并修正纯图标/零宽字符进入正文、非结构化模型响应及整页最后统一提交三个失败路径；补齐截断、空内容、段落编号/数量、超时的安全诊断。缺少用户原页的失败响应和设备日志，不能断言其具体触发条件已现场复现。
- 最终定向回归：`7 suites / 25 tests`，零失败、错误和跳过，覆盖生产协议、分片长节点、后续批次失败保留、取消、生产 DOM 恢复及共享抽屉合同；最终运行未再次调用付费接口。正式开发准备通过，文档 `589` 文件零问题；未重跑前节已有失败的全仓架构门禁，也未修改其规则。
- 最终串行 Debug：`:app:assembleDebug --no-daemon --console=plain`（关闭本地 Kotlin 使用统计）成功，`2m5s / 240 tasks`。实际 APK 时间为 `2026-10-23 22:29:42 +08:00`，`607446340` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，SHA-256 为 `304af1aab8874839d7c436b1c588ffbc4a437cb79584edb981555a47e4cf64ec`。
- 实包核验：配置签名证书/V2 单 signer、单 launcher、71 个 native 库的 ELF/ZIP 16 KiB 对齐、C++ 运行时/符号闭包、搜索与 runtime JNI、Anima 服务合同均通过；扫描 `5941` 个 APK 文件未发现本轮凭据。实现与本地证据已具备，提交推送仅包含审计后的本轮 16 文件；Android 视觉、语言菜单定位、键盘/Back 和真实站点中途失败复测仍为 `verification_pending`。

## 2026-10-23 显示工具与多平台网页翻译

- 任务契约：基线 `main@d8ee962723295f1219617e6d90d831a00ce58397`。实现全屏、三档无图、夜间/日间切换和独立多供应商翻译；按当前用户授权审查并提交推送本轮及此前未提交工作。保留既有 Anima 改动，不部署、不安装或操作设备，不内置用户密钥。
- 状态：四项功能、本地回归、真实供应商调用和最终 Debug APK 审计已完成；Git 交付按本节授权执行。设备视觉、WebView provider、真实 Wi-Fi 切换和系统返回保持 `verification_pending`。此前 Anima 的 NPU、画质矩阵及设备验收边界保持原义。
- 阶段 1：核对菜单、工具箱、原设置/主题、WebSession 和文档代际。工具箱固定为用户指定的十二项顺序；一级菜单继续三行五列。
- 阶段 2：全屏只隐藏浏览器 chrome，在右下角提供退出入口并接入 Back；无图复用原设置 owner 与 Application 生命周期网络监听；主题切换复用原偏好并关闭跟随系统。
- 阶段 3：独立加密翻译配置保存每个供应商 profile，支持百度、DeepL Free/Pro、Microsoft、LibreTranslate、DeepSeek 和自定义 Chat Completions；AI 配置仅显式复制，后续独立编辑。正文通过原 WebView 的有界文本节点提取与恢复控制器处理，不创建第二 WebView。
- 阶段 4：验证请求签名、协议语种、响应计数、终止状态、取消与大小限制，测试生产 DOM 脚本的原文恢复、导航失效和网页自身更新保护；用户追加授权百度与 DeepSeek 的少量固定文本真实请求，凭据不入报告或提交。
- 阶段 5：审查既有 Anima、构建逻辑与 CI 差异；运行相应检查，串行构建 Debug 并审计实包；形成候选提交后检查 fresh clone，推送 `origin/main` 并核对远端 SHA。
- 风险与回滚：翻译为主动外发，开始前显示供应商/目标主机、字符上限和计费提示；不自动重试或切换服务，恢复原文不联网。站点自行变更的文本不被旧结果覆盖；跨域 iframe、表单、代码和不可见节点不翻译。按本增量提交回滚，不改变原会话、历史或凭据格式。
- 用户配置和供应商官方来源见[浏览器显示与翻译指南](../../user-guide/browser_page_tools.md)。验证结果在本节回填，不能把编译或模拟脚本当作设备验收。
- 本地验证（2026-10-23）：Android 定向 `14 suites / 65 tests`，零失败/错误，1 项大模型包安装测试因未提供显式外部包而跳过；生产 DOM 脚本通过 Node 夹具验证。百度和 DeepSeek `deepseek-flash` 各通过实际生产 Kotlin client 翻译两段固定文本，均返回有效中文；报告不包含凭据，测试配置不入库。
- 最终反向审阅补齐清除配置时恢复旧译文，以及站点改写已翻译节点后允许主动重新提取；相应最终翻译回归 `2 suites / 13 tests`，零失败/错误/跳过。网络与模型客户端未在此后变更，无额外真实服务重试。
- 既有改动核验：CI 回归 `164/164`、Anima 工具回归 `17/17`、Rust `102/102`、Rust JNI 构建逻辑 `1/1` 通过；补齐 Anima 的 native load 与 logger 精确登记后，架构检查器回归 `119/119`、对应定向边界通过。正式开发准备通过。
- 现有门禁问题：完整架构检查观察到 48 项失败，其中 3 项 Anima 精确登记问题已修复并定向复核；其余涉及既有 STT/TTS/模型配置跨层引用、继承依赖、根 Composable 与主题消费者快照。浏览器新增文件没有出现在失败路径中。本轮未扩大白名单或绕过规则，全仓架构门禁仍未通过；无关设置重构留待独立修复。
- 最终串行构建：`:app:assembleDebug --no-daemon --console=plain`（附加关闭 Kotlin 本地使用统计的命令行属性）成功，`1m19s / 240 tasks`。实际 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，`2026-10-23 21:30:44 +08:00`，`607446340` bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`。
- 实包审计：按构建实际选择的本机配置签名证书独立导出并核对，V2 单 signer、单 launcher、71 个 native 库的 ELF/ZIP 16 KiB 对齐、C++ 运行时/符号闭包、搜索/Responses/记忆/Anima JNI、Anima 服务进程与非导出合同均通过；扫描 5941 个 APK 文件未发现本次提供的凭据。SHA-256：`c8b6591e1e6a168355db5f158625a7e4b34df6918941782b569cd6d508f9e8af`。首轮证书审计误用了默认 Android Debug 锚点而失败，改从当前构建配置所指 keystore 导出公共证书后通过，没有更换签名或修改审计规则。

## 2026-10-18 平板小窗与 HLS 离线播放修复

- 状态：`verification_pending`；基线 `main@a75ebf2cc604f3e178296f1986718dd70076579c`，保留已有播放器、番剧、网络及 AI 未提交改动；不提交推送，不操作设备。
- 目标：修复离线清单资源路径、旧包打开与 MP4 重封装，以及平板系统小窗窗口上下文；复用唯一 PlayerSession、BrowserDownloadManager 与 FFmpeg。
- 证据：用户报告为 vivo 平板 Android 16，本地 content URI 打开后出现 `/file:` 路径及清单解析失败；示例网络清单返回 HTTP 200，包含 455 个自行携带签名参数的相对 TS 分片和 ENDLIST。完整签名地址不入库。
- 计划：规范化离线 file URI，旧包通过有界会话副本兼容；overlay 使用显示绑定 WindowContext；核对分片请求身份与合并参数，执行定向回归、文档检查、串行 Debug 构建与 APK 核验。
- 非目标：不更换内核、下载器、代理或数据 owner，不静默改变用户缓存设置，不把播放缓存当作离线下载。
- 风险与回滚：只撤销本轮补丁；旧包资源保持原位，临时清单随解析器释放；手机/平板、多窗口、Surface 交接、真实下载及 Android FFmpeg 保持独立现场验收。
- 用户补充确认：“缓存”指下载后的 m3u8 无法离线播放；本轮不调整完整播放缓存资格。
- 已实现：新包 `file:///` URI、旧包打开与合并共用有界清单副本、本地 HLS 单次 lavf 解复用；播放和合并均使用真实解码路径，音轨按编码由 muxer 选择位流过滤。原始清单不改写，失败保留源包，重命名兼容旧 URI。
- 自动验证（2026-10-18）：`BrowserDownloadPolicyTest`、`BrowserDownloadM3u8RuntimeTest`、`PlayerLocalHlsTest`、`PlayerMediaResolverLocalHlsTest`、`PlayerSurfaceLeasePolicyTest`、`PlayerFloatingLifecyclePolicyTest` 共 `57/57`，零失败/错误/跳过。新增测试 Provider 登记遗漏及测试 API 类型参数错误已修正；最后一轮整体通过。
- 宿主 FFmpeg 9.0.1 实验证据：合成 H264+AAC、H264+AC3 的离线 HLS，在含中文、空格和 `#` 的目录中，转义 file URI 无法合并；真实路径两者均生成有效 MP4，ffprobe 确认视频与对应音轨；对 AC3 强制 AAC 过滤器单独复现失败。固定 mpv 源码确认 HLS 分片也使用 libav IO，因此播放快照同样必须解码路径。它不替代 Android FFmpeg 运行时验收。
- 最终验证：路径修正后的六套回归再次 `57/57` 通过；正式准备、`git diff --check` 与文档检查（576 文件零问题）通过。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功，`1m18s / 239 tasks`；单 launcher、脚本代理与播放器打包校验通过。实际 `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-18 02:19:53 +08:00，601654369 bytes，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`。
- APK 静态审计通过：V2 单 signer 与既有 Kiyori 主包证书一致，70 个 native 库的 ELF/ZIP 16 KiB 对齐、C++ 唯一运行时与符号闭包、搜索 JNI 和 DEX 模式通过；旁车刷新，不复制历史 APK。SHA-256：`5ae2ae88a93595cca630c14c74c678c7f2608979ce62f4b5bee44de27a47b0b0`。
- 交付边界：实现、回归、宿主 FFmpeg 和 APK 静态证据具备；未操作设备，平板全屏/小窗往返、断网离线包 seek/音画同步及 Android 内置 FFmpeg 合并仍为 `verification_pending`。未提交推送，HEAD 不变，终端子模块干净。

## 2026-10-13 播放器体验与规则代理

- 目标：全屏横滑期间底栏进度同步预览，松手 seek 并隐藏控制层；弹幕按帧平滑校准；哔哩播放中可选画质并保留位置；四项播放功能默认开启。
- 网络范围：核对真实订阅规则与 DNS，修复浏览器资源直连到播放器的交接；复用唯一代理、播放器与网站设置 owner，不添加失败自动直连。
- 实施顺序：播放器手势/时钟/默认值 → 哔哩画质解析与当前会话加载 → 订阅规则及网络路由 → Kazumi Bangumi 访问研究与适配。
- 验证：风险对应 JVM 回归、文档检查、差异审阅、串行 `:app:assembleDebug` 与实际 APK 元数据。真实手势、弹幕观感、在线画质及 Android 网络保持 `verification_pending`。
- 基线：`main / 2f22694958a542b13713e2b1a784ea5484af2733`；保留已有 AI 相关未提交修改；本轮不提交、不推送、不操作设备。回滚仅撤销本轮允许清单的补丁。
- 实现：横滑预览投影底栏，松手一次提交并立即隐藏控制层及常驻进度；弹幕用连续帧时钟校准；哔哩画质保留当前媒体身份、最新位置与未完成 seek 目标；已有显式关闭的偏好保持不变。
- 代理根因：实订阅的两条 CN 直连 GEOIP 及 DNS fallback 条件曾被清洗丢弃。保留离线地理规则与解析条件，播放器复用网站资源域名直连；旧订阅必须更新一次重新导入。
- 本地证据（2026-10-13）：13 个 JVM suite 共 `150/150`，零失败/错误/跳过；同版本 Mihomo Windows 宿主 `-t` 成功解析 CN GeoIP、CN/gfw GeoSite 与逻辑规则。宿主配置校验不等同 Android 网站播放验收。
- 收尾：正式准备、文档 `574` 文件零问题、差异检查通过；串行 Debug `1m52s / 239 tasks` 成功，单 launcher、脚本代理和播放器打包校验通过。实际 APK `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-13 02:09:39 +08:00，594003554 bytes；`com.kiyori / 0.1.0 / 1 / arm64-v8a`，V2 单 signer 与 16 KiB ZIP 对齐通过，离线数据入包摘要一致。SHA-256：`5f8967130025be6a68294330baa525d12a5839172555a04b3340ac621d6a4f98`。
- 状态：本地实现及 APK 已交付；Android 手势、弹幕观感、在线画质可见停顿、真实订阅节点和目标网站媒体仍为 `verification_pending`，未提交推送。
- 本轮续修目标：缓存区间缩略图快速准确提取及有界请求调度；连续弹幕消除正常播放反向校准；哔哩详情自动悬浮播放。先核对 native 提取/IPC 和唯一 Surface owner，再做定向回归及串行 Debug；不操作设备，不提交推送，保留原补丁与 AI 修改。
- 续修实现：缩略图改为实际缓存区间提取，100ms 分桶与会话/运行时图片缓存；立即提交首个目标，后续目标合并，单 IPC 加 4 秒失败反馈。缓存片段按核心关键帧起点重基后由 Android 近邻帧解码，临时 AB 属性完整恢复，不添加远程提帧请求；Android 不支持的编码明确提示不可用。弹幕正常播放及缓冲切换不因迟到快照后退，小幅误差限于 5% 速度校准，显式 seek 允许重新定位。哔哩详情首次资源就绪自动消费一次悬浮播放，复用原会话与权限流程。
- 续修回归：9 个 JVM suite 共 `146/146`，零失败/错误/跳过；涵盖缩略图区间/分桶、弹幕迟到回报和显式 seek、番剧后台解析及 12 路完整结果、来源失败/取消及哔哩接口。Android 缓存导出/解码、AB 循环现场、弹幕帧时间、悬浮权限及首播保持 `verification_pending`。
- 续修收尾（2026-10-13 03:04 +08:00）：文档 `574` 文件零问题、正式准备和差异检查通过；串行 Debug `2m32s / 239 tasks` 成功，单 launcher、脚本代理和播放器打包校验通过。实际 APK `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-13 03:04:00 +08:00，598125312 bytes；`com.kiyori / 0.1.0 / 1 / arm64-v8a`，V2 单 signer、16 KiB ZIP 对齐通过。SHA-256：`a27cea239d3b00fc680350ead3d566206736486406169d494dc2ed07e9e35b3f`。本地实现交付、设备待验证；未提交推送，既有 AI 和前轮修改保留。

## 2026-10-12 小窗控制层统一比例

- 后续隐藏态调整：[控件隐藏时进度贴底](23_video_floating_window.md#2026-10-12-隐藏控件贴底进度)，显示时保持同比布局。

- 用户现场反馈进度偏高，按全屏的时间/进度/控制行规格统一缩放；计划与验收见[现场反馈与统一比例](23_video_floating_window.md#2026-10-12-现场反馈与统一比例)。
- 删除固定底栏高度、图标下限与窄窗尺寸断点；所有控制层组件和真实触摸槽位同一比例，保持同宽高比下相对位置/大小。
- 最终35项定向回归、同比坐标/实际渲染、架构/正式准备/文档检查及Debug APK身份/签名/16KiB对齐通过。
  同一PlayerSession片头快退负目标修复；继续提交推送授权，真实Android/桌面可读性与触控保持 `verification_pending`。

## 2026-10-12 悬浮播放器紧凑交互

- 目标与验收见[紧凑三键与全宽进度](23_video_floating_window.md#2026-10-12-紧凑三键与全宽进度)。
- 8dp 圆角、底栏三键与最右缩放手柄、按画框收小的无衬底图标、底栏上方全宽进度；修复短窗点击扩展和缓冲期间控制可用性。
- 本轮 38 项定向回归、15 组尺寸渲染、正式准备/架构/文档检查、Debug 构建及 APK 身份/签名/16 KiB 对齐通过。
  用户授权提交推送；真实 Android/桌面交互保持 `verification_pending`，最终包体证据见分项。

## 2026-10-11 AGE 兼容性调查与完整诊断

- 状态：完整诊断及网站资源域名旁路实现本地完成；新版日志与用户关闭代理对照确认 AGE 失败随应用代理路径出现，修复后的域名旁路、目标 Android provider/AGE 保持 `verification_pending`。
- 基线：`main@17cece33b5bc54c605ae90233e92739818af9329`，已有番剧、播放器与浏览器等未提交改动，全部保留；不提交、不推送、不操作设备。
- 目标：定位 AGE 登录/历史点击无反应及播放器不出现；补齐诊断报错原文、堆栈、frame/资源请求失败证据，并修复有源码证据的浏览器兼容问题。
- 非目标：不猜测根因而关闭广告拦截、更换内核、修改 UA 或放行 SSL；不改已有唯一 WebSession/PlayerSession、Cookie 与数据格式。
- 计划：审查页面/路由/注入/导航/拦截控制面，完善同一日志 owner 与复制导出，执行真实脚本合同、定向 JVM、文档/正式准备检查，再串行 Debug APK 构建与核验。
- 风险/回滚：document-start 支持与 CORS 决定早期和 iframe 异常覆盖；系统剪贴板限制可能要求文本导出；缓冲按整事件淘汰而不截断正文。回滚仅撤销本轮诊断、导航和专项文档差异，保留起点用户改动。
- 已查明：AGE 登录/历史/视频页由 Webpack 懒加载；2026-10-11 当前公开页面在桌面浏览环境的登录、历史与云播放器组件可正常呈现。用户旧日志只有 Vue-router 来源而没有错误正文，不能证明 chunk、网络、拦截或 provider 哪条链路失败。
- 已实现：console 原文、未捕获 JS/Promise、资源/CSP、子资源网络/HTTP、拦截规则进入诊断；保留多行全文、来源行列、SPA 路由、重复时间与淘汰量；抽屉展开/选择、完整范围复制和异步快照导出。`blob:`/`data:` 子框架不再误走下载或外部 Intent；顶层策略不被子框架改写。
- 最终验证（2026-10-11）：3 个 JVM suite 共 `58/58`，零失败/错误/跳过；页面监听真实 Node 合同和唯一运行时 Python 共 `6/6`。正式开发准备、`git diff --check`、七语种 XML、文档 `574` 文件零问题均通过。旧报告断言及脱敏二次处理吞掉来源行列问题均已修正并回归。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功，`239` tasks（24 executed）；实际 APK `build/android/app/outputs/apk/debug/app-debug.apk`，`589800100` bytes，时间 `2026-10-11 03:21:09 +08:00`；`com.kiyori / 0.1.0 / 1`、单 launcher、runtime packaging、单 signer V2、16 KiB ZIP 对齐通过。
  SHA-256：`AE674F6641EE7EECE960E71112FAC60A8B22598EED0E4E61345507C4C32087A1`。
- 验收缺口：未运行 Android/设备现场；桌面 AGE 页面只证明当前公开站点能够加载路由和播放器，不能验证 Kiyori。最终完整架构检查仅剩既有 `AnimeIndexFilters.kt:50` 的 ARCH005 跨模块引用；本轮新增诊断 logger 问题已移入原诊断 owner，ARCH043 定向复核通过，未修改无关番剧实现或降低检查要求。未提交、未推送，子模块保持干净。
- 最短下一步：使用本轮 APK 在原设备复现首页登录/历史及给定播放链接，立即复制当前标签完整诊断；关闭过页面则选全部会话，日志过长改用文本导出。按异常/HTTP/frame/规则证据继续修复真实失败链路。
- 后续现场证据（2026-10-11 03:22–03:24）：新版完整日志确认登录/历史 chunk `xvip.ctjy9999.com:8443` 发生 `ERR_CONNECTION_CLOSED` 后触发 `ChunkLoadError`，播放器 iframe `jx.wuzhoupai.com:8443` 同样连接关闭。用户对照关闭应用代理后三项全部正常；原其他浏览器未使用应用代理，网络路径不同。唯一拦截记录为百度统计，未发现播放器/CDN 被广告规则拦截。
- 续修计划：补齐代理 owner 状态与清空后环境快照；修复网站规则异步完成后误刷新当时活动标签的竞态、失败只留 AppLogger 的缺口；核对跨域资源与进程级 WebView 旁路能力，再实现用户选定的配置范围。禁止全局关闭代理、猜测资源白名单或悄然扩大直连域名。
- 用户选择并授权“可查看、可移除的本页资源域名直连规则”。已接入当前文档未拦截请求的精确域名列表及全部已保存直连域名管理，按需渲染、继承规则可定位、移除不改变其他功能。快速修改合并受影响文档，忽略过期回调；仅在代理完成后核对会话/文档并刷新。新资源需显式选择，同域规则跨标签共享，Android 系统 VPN/代理仍有效。
- 续修验证（2026-10-11）：网站规则/资源候选/快速修改协调、诊断、网站 UI 策略共 `29/29` JVM 回归，真实页面监听/唯一运行时 Python `6/6`；正式准备、文档 `574` 文件零问题、差异检查通过。完整架构仍仅报原有番剧 `ARCH005`；平台 logger 定向通过。
- 续修串行 Debug 构建成功，`239` tasks（27 executed）；新 APK 时间 `2026-10-11 03:40:57 +08:00`，`589800100` bytes，SHA-256 `0EFCE105BC9D128D8BA81FC193FF0712F9EB29FA801B1220AE005626DDF4B9DB`；包名/开发版本、单 launcher、runtime packaging、V2 单 signer、16 KiB 对齐均通过。原 `03:21:09` APK 属于诊断首轮，未包含资源域名管理，不能用于本次旁路复验。
- 续修验收：保持全局应用代理开启，在网站配置显式选择当前页的 `xvip.ctjy9999.com`、`jx.wuzhoupai.com` 及后续实际媒体依赖，复测登录/历史/播放、规则移除/继承、多标签和连续修改。节点/出口关闭连接的具体原因及修复后的旁路效果仍待现场证据；不以桌面或构建替代 Android 验收。未提交、未推送。

## 2026-10-01 视频自由小窗

- 2026-10-11 圆角及进度续修：[设计与本轮验收](23_video_floating_window.md#2026-10-11-圆角与可拖动进度)。
  统一 16dp 透明圆角、原 mpv 的可裁剪输出及独立 48dp 进度热区；不提交推送，现场保持 `verification_pending`。
  最终 41 项定向回归、文档与正式准备检查、Debug 构建及 APK 签名/16 KiB 对齐通过；完整架构仅原有番剧 `ARCH005`。
- 设计、分阶段计划与验收见[视频自由小窗](23_video_floating_window.md)。
- 统一所有视频来源的系统小窗、二维拖动、尺寸边界、授权与后台生命周期，复用唯一播放会话。
- 实现与 63 项定向 JVM/Compose 回归、4 项架构正反测试及完整架构检查通过；最终 Debug 产物证据见分项。手机、平板与桌面现场验收保持 `verification_pending`。
- 用户随后反馈长按微拖乱跳；[现场反馈续修](23_video_floating_window.md#现场反馈续修长按微拖与小窗控件)已改用原始触摸坐标，优化按钮分区、图标及缩放手柄；22 项定向回归通过，设备微拖复验仍为 `verification_pending`。

## 视频播放器第三轮交互精修

- 起点 `main@f12dede3e`，工作区干净；计划、参考及验证见[第三轮精修](22_video_player_experience.md#第三轮精修计划)。
- 范围：横屏同高的超分/倍速/诊断面板、两行文字倍速、同款弹幕状态图形、居中无衬底侧键、圆角传输图标、系统边缘手势隔离，以及真实缓存进度。
- 本地 41 项回归、Compose 多尺寸渲染、239 任务 Debug 构建及 APK 签名/对齐通过，观察日期 2026-10-01；按 22 个文件精确清单交付。真机系统手势、缓存与视觉验收保留 `verification_pending`。

## 2026-09-30 视频播放器深度完善

- 续作基线：`fd4ad1840cd953f40ad766d36a6384b6143f5d62`，工作区干净，上一轮布局提交尚未推送。
- 续作计划：审查下载身份与全屏/悬浮状态链路；实现同窗口紧凑深色面板、完整九项底栏、可见下载与悬浮播放器；核对设置即时生效与错误/空态；定向回归、串行 Debug 构建和候选提交审计后统一推送。
- 续作验收：面板不改变底层控制栏几何，竖屏九项不溢出；在线下载保持请求头与分离音轨，非可下载资源明确说明；悬浮模式保留同一 Surface lease 与进度。回滚单位为本轮提交；不改参考项目、播放内核和子模块，不操作设备。
- 续作本地验证：104 项定向回归通过，横竖屏弹层、九项底栏和小窗 Compose 渲染已核对；最终图标统一白色，横屏留边抽屉与竖屏紧凑弹窗遵循用户补充要求。Debug 构建及 APK 签名/16 KiB zipalign 核验通过，具体证据见专项“第二轮验证记录”；设备仍待验收。

- 状态：`verification_pending`；起点基线 `4df86870cd41b0998128f9715a5c5d4ce163052e`，起点工作区干净；实现、128 项定向 JVM 回归与 Debug APK 构建通过，交付证据见专项。
- 源码对照、原创布局、采用边界与验收：[视频播放器深度完善](22_video_player_experience.md)。
- 目标：逐项比较 `xiaomiao-player@baf5bf4273955fd2c0ea31891ae5443bf179aefb` 的设置、控制栏、字幕、弹幕、音频、更多和选集，将适合现有架构的完整能力落入 Compose/mpv。
- 非目标：不修改参考仓库，不替换播放内核、代理、下载和账号所有者，不引入 Flutter 或静默解码回退；不移植独立媒体库、投屏服务等范围外子系统。
- 阶段一：审计参考设置和全部控制入口，形成源码对照、采用及差异清单。
- 阶段二：补齐字幕导入/样式/同步、弹幕来源/解析/调度/过滤、音轨处理和可定位选集；异步结果校验播放代际。
- 阶段三：统一横屏侧面板与竖屏底部面板、48dp 触控目标、主题色和分组设置，检查空态、错误、返回、锁定及切集行为。
- 阶段四：针对解析、同步、队列与生命周期运行回归，串行 Debug 构建并核验 APK；按精确清单提交推送 main，保留设备验收边界。
- 风险：跨进程附加轨道的 descriptor 生命周期、字幕样式对 ASS 的影响、大量弹幕性能、快速切集和外部选择器迟到结果。回滚以本轮独立提交为单位，不改变原持久化键或已有媒体协议。
- 验收：无虚假可用入口；设置写入唯一 store 并生效；切集/暂停/seek 不残留旧字幕弹幕；源码/测试/构建/远端 ref 分别记录。设备视觉和真实网络服务未运行前保持 `verification_pending`。
- 用户截图反馈的底栏被超分控件撑高问题已修复，紧凑尺寸和实测顶底栏之间的辅助键区域通过 7 项测量/控制回归；最终构建见专项“控制栏测量修复”。上一轮构建通过不代表该视觉问题通过，设备复验待进行。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [2026-12-15 AI 视口与真实像素截图](#2026-12-15-ai-视口与真实像素截图)
- [2026-12-10 HONOR 日志根因修复](#2026-12-10-honor-日志根因修复)
- [2026-12-09 外部 Intent 保存状态与崩溃报告页](#2026-12-09-外部-intent-保存状态与崩溃报告页)
- [2026-11-11 底部菜单、抽屉与子页完善](#2026-11-11-底部菜单抽屉与子页完善)
- [2026-11-09 网页控制台](#2026-11-09-网页控制台)
- [2026-10-28 正文边缘拖选与紧凑动作菜单](#2026-10-28-正文边缘拖选与紧凑动作菜单)
- [2026-10-28 下载文件后缀修复](#2026-10-28-下载文件后缀修复)
- [2026-10-23 动态翻译缓存与悬浮交互续修](#2026-10-23-动态翻译缓存与悬浮交互续修)
- [2026-10-23 翻译横条、共享抽屉与长正文修正](#2026-10-23-翻译横条共享抽屉与长正文修正)
- [2026-10-23 显示工具与多平台网页翻译](#2026-10-23-显示工具与多平台网页翻译)
- [2026-10-18 平板小窗与 HLS 离线播放修复](#2026-10-18-平板小窗与-hls-离线播放修复)
- [2026-10-13 播放器体验与规则代理](#2026-10-13-播放器体验与规则代理)
- [2026-10-12 小窗控制层统一比例](#2026-10-12-小窗控制层统一比例)
- [2026-10-12 悬浮播放器紧凑交互](#2026-10-12-悬浮播放器紧凑交互)
- [2026-10-11 AGE 兼容性调查与完整诊断](#2026-10-11-age-兼容性调查与完整诊断)
- [2026-10-01 视频自由小窗](#2026-10-01-视频自由小窗)
- [视频播放器第三轮交互精修](#视频播放器第三轮交互精修)
- [2026-09-30 视频播放器深度完善](#2026-09-30-视频播放器深度完善)
- [2026-09-14 内测预发布更新](#2026-09-14-内测预发布更新)
- [2026-09-14 新建下载弹窗](#2026-09-14-新建下载弹窗)
- [2026-09-14 扩展抽屉标题补充](#2026-09-14-扩展抽屉标题补充)
- [2026-09-14 抽屉标题与扩展选项条](#2026-09-14-抽屉标题与扩展选项条)
- [2026-09-13 浏览器与文件首页补丁整合](#2026-09-13-浏览器与文件首页补丁整合)
- [2026-09-06 广告拦截初始化与悬浮窗 Compose 约束崩溃修复](#2026-09-06-广告拦截初始化与悬浮窗-compose-约束崩溃修复)
- [2026-09-05 浏览器重复刷新、触摸回吸与 UA 生效稳定性](#2026-09-05-浏览器重复刷新触摸回吸与-ua-生效稳定性)
- [2026-08-28 最新日志复核：runtime readiness 与诊断噪声](#2026-08-28-最新日志复核runtime-readiness-与诊断噪声)
- [2026-08-28 Android 16 播放器关闭与重复交接修复](#2026-08-28-android-16-播放器关闭与重复交接修复)
- [2026-08-27 日志驱动的浏览器、播放器与代理链路修复](#2026-08-27-日志驱动的浏览器播放器与代理链路修复)
- [2026-08-27 浏览器运行时诊断与菜单优化](#2026-08-27-浏览器运行时诊断与菜单优化)
- [任务定位](#任务定位)
- [用户目标](#用户目标)
- [依赖顺序](#依赖顺序)
- [里程碑门禁](#里程碑门禁)
- [全局状态所有权](#全局状态所有权)
- [全局交互合同](#全局交互合同)
- [当前优先级](#当前优先级)
- [2026-07-28 方案 A 正式实现计划](#2026-07-28-方案-a-正式实现计划)
- [2026-07-28 首轮真机 presentation 修正](#2026-07-28-首轮真机-presentation-修正)
- [2026-07-28 播放入口必现闪退纠正](#2026-07-28-播放入口必现闪退纠正)
- [2026-08-03 页面源码工作台](#2026-08-03-页面源码工作台)
- [2026-08-20 页面源码工作台交互与长源码性能增量](#2026-08-20-页面源码工作台交互与长源码性能增量)
- [完成定义](#完成定义)

</details>
<!-- doc-toc:end -->

## 2026-09-14 内测预发布更新

- 用户授权将当前本地全部改动审计后提交推送到 `main`，再替换现有 `v0.1.0-internal` 预发布；包含下方新建下载弹窗与扩展标题补充，替代这两轮原先的“不提交、不推送”交付边界。
- 顺序：审查源码、测试与文档 → 定向下载策略测试 → 形成候选提交并串行构建 Debug APK → 核验签名、包信息、对齐与 SHA-256 → 推送 `main`，同步预发布标签、说明与附件。README 同步内测下载入口；保持 `0.1.0 / 45` 开发版本和原 Debug 签名。
- 回滚依据：替换前保留原标签提交、发布说明与已校验旧 APK。远端结果以实际 ref 和附件 digest 验证，记录在发布条目及任务日记；设备与真实下载验收仍为 `verification_pending`。

## 2026-09-14 新建下载弹窗

- 基线 `main / 8257fed183dd03f131393b3064b2694d6fab4f04`；保留本轮未提交的扩展标题及文档改动。
- 目标：重整链接、文件命名、下载方式与主操作层级；完善主动粘贴、长链接、键盘、错误反馈、提交与命名校验。复用 BrowserDownloadManager、系统 DownloadManager、当前设置和 WebSession 请求身份，不增加网络探测、第二下载器或自动降级。
- 方案：公共模态容器，固定标题和底部主按钮，中间独立滚动；链接主输入区、按需展开命名、引擎说明卡片。共享手动命名校验，失败保留草稿，提交接受后关闭；系统任务不切换到内置下载中列表。
- 阶段：① 调用链和设计；② 实现、清理旧输入与完整链接二级弹窗；③ URL/命名回归与差异审查；④ 串行 Debug APK 构建。设备视觉、键盘与真实下载保持 `verification_pending`；不提交、不推送、不操作设备。
- 风险与回滚：HTTP(S) 签名参数必须原样交给下载层，长链接不得静默拼接或改写；文件名按 UTF-8 长度检查；更改扩展名不等于格式转换。无持久化格式迁移，回滚限本轮表单、手动输入策略和接线。
- 状态：本地实现与构建完成，设备 `verification_pending`。2 个定向 JVM 套件共 41 项通过（3m12s），失败/错误/跳过均为 0；覆盖无路径域名、编码文件名、非法地址、复合扩展名、路径字符及 UTF-8 文件名上限。完整架构检查 `m03` 通过，无快照调整；文档检查 521 文件、0 问题，差异审查通过。
- 最终串行 Debug 构建通过（2m24s，238 tasks），唯一 launcher、脚本代理与播放器打包检查通过。APK 生成于 `2026-09-14 06:05:02 +08:00`，488291558 bytes，`com.kiyori / 45 / 0.1.0`，V2 单 signer 与 16 KiB ZIP 对齐通过；SHA-256 `897250D95726978D0D25765D99E44577F51D68125237A2CB1B8F2AB7440BA52E`。
- 最终产物包含本轮扩展标题补充；12 个源码、测试和文档文件保留在本地，未提交推送，libraries/terminal 未改动。未运行 Lint、Release 或设备操作；待验收常规/窄屏/大字体、键盘避让、主动粘贴、旋转保留输入、失败修正、内置及系统下载和 M3U8 实际行为。

## 2026-09-14 扩展抽屉标题补充

- 基线：`main / 8257fed183dd03f131393b3064b2694d6fab4f04`，开始时工作区干净。
- 目标与方案：移除“扩展”标题区域脚本总数，加号菜单复用公共同行标题布局并靠右；仅调整展示，不改变新增、导入、搜索、分类或脚本运行逻辑。
- 阶段与验收：核对标题及加号菜单接线 → 最小修改与差异审查 → 串行 Debug APK 构建核验；本轮不提交、不推送。风险为窄屏和大字体排版，设备视觉与触控保持 `verification_pending`；回滚仅需撤回本节对应展示改动，无数据迁移。
- 本地验证：`git diff --check` 与文档检查通过（521 文件、0 问题）；串行 Debug 构建通过（1m44s，238 tasks），唯一 launcher、脚本代理和播放器打包检查通过。APK 生成于 `2026-09-14 05:48:35 +08:00`，488291558 bytes，`com.kiyori / 45 / 0.1.0`，SHA-256 `5499778104409E5485710C415D3C7BDB673709F4B8B9C586A2E69DA1A423207B`。改动保留在本地，未提交推送。

## 2026-09-14 抽屉标题与扩展选项条

- 状态：`verification_pending`；本轮实现、本地测试与 Debug APK 已完成，设备视觉与触控尚未验收。起始基线 `main / f4ad98a5a183366f314e904f637bd351c1ec2030`，父仓和 libraries/terminal 原本干净，本轮授权审计后全部提交推送。
- 目标：六类抽屉的操作固定在标题同一行；下载菜单紧邻标题；移除指定总数，统一紧凑文字按钮。脚本新增分类横向条，市场排序缩小，环境变量标题简化。
- 方案：复用公共抽屉标题、Material 按钮、现有脚本分类和环境变量分类视觉；资源清空经 Host 回到当前 WebSession，不创建第二份列表状态。
- 阶段：① 源码与调用链核对；② 公共布局和六类接入；③ 扩展筛选及边界修复；④ 定向验证、串行 Debug APK、候选树审计和提交推送。
- 风险：窄窗口、大字体、长分类名称及异步列表变化；验证覆盖空列表、筛选失效、搜索与分类组合、清空作用域。设备触控与视觉保持 `verification_pending`。
- 非目标：不重构浏览器/下载/播放器运行时、不改安装协议、不操作设备。回滚按本轮提交撤回，无持久化迁移。

本轮实现与验证：

- 六类抽屉显式使用同行标题：书签更多、历史删除、下载新增/清理、嗅探清空、网络清空、诊断三个图标靠右。下载管理菜单紧邻标题；历史/嗅探/网络/诊断总数移除，批量选择和筛选计数保留。
- 公共文字操作视觉最小高度 32 dp、统一内边距，保留 Material 最小交互面积及大字体增高；极窄窗口标题省略、操作可横向到达。市场移除排序前缀，四个选项缩小文字、图标和间距。
- 脚本分类条与环境变量共用 `PackageCategoryFilterRow`，完整目录分类与搜索取交集；选中语义、首次加载恢复、分类消失和搜索空结果已处理。环境变量标题简化。
- 嗅探清空复用当前会话 `clearMediaCandidates`；网络记录由原投影重新计算关联，播放、下载和诊断所有者不变。修复音频资源消失后仍选中音频的空列表问题，清理失效候选弹窗。
- JVM：`:app:testDebugUnitTest` 定向 `PackageCategoryFilterPolicyTest`、`PackageCategoryUiPolicyTest`、`PackageEnvironmentVariablesPolicyTest`、`BrowserMediaFormatFilterTest`、`BrowserMediaCandidatePolicyTest`、`BrowserNetworkLogPolicyTest`、`WebSessionBrowserVisualPolicyTest`，7 套件 69 项通过，零失败/错误/跳过（4m24s）。首轮发现 Compose 接收者作用域编译错误，修正后本组全部通过。
- 语义色边界正反例 2 项、完整 `check_architecture_boundaries.py --repository . --require-main`、formal readiness 和文档检查通过。分类条提取仅新增两条已有主题 import，精确快照同步，未降低断言。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 通过（1m25s，238 tasks），单 launcher、脚本代理与播放器打包验证通过。APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-14 05:28:26 +08:00，488291558 bytes；`com.kiyori / 45 / 0.1.0 / arm64-v8a`，minSdk 26、targetSdk 34，V2 单 signer 与 16 KiB ZIP 对齐通过。
- APK SHA-256：`0A1D778E9EDA60BDCABFAF67C97C474262D25FB585F310A7ED2573A3C5C2DFEF`。未执行 Lint、Release、设备安装或真实站点验收；现场需覆盖常规/窄窗口、大字体、书签菜单、历史删除、下载批量操作、嗅探清空后继续采集和分类搜索。
- 同日中断恢复：复核全部 26 个交付文件，69 项 JVM XML 结果仍为零失败/错误/跳过；重新通过文档检查（521 文件、0 问题）、formal readiness 和串行 Debug 增量构建（1m15s，238 tasks）。APK 内容与上述哈希一致，V2 签名和 16 KiB ZIP 对齐再次通过；libraries/terminal 固定 `bc4aeed3e791f0a6157496f3859f70357766f90f`，工作区干净。
- 暂存检查修正新分类组件文件的 EOF 多余空行后，最终串行 Debug 构建通过（2m20s，238 tasks）；最终 APK 生成于 `2026-09-14 05:38:27 +08:00`，488291558 bytes，SHA-256 `CECF0DD0FD5D8F7A09D688F2F882417A850787D29F2D901AEAB0656E18B47129`，V2 单 signer 和 16 KiB ZIP 对齐通过。上述较早哈希仅为历史构建证据，最终交付以本条为准。

## 2026-09-13 浏览器与文件首页补丁整合

状态：本地实现、自动验证与 Debug APK 已完成；设备 `verification_pending`。
基线 `cf0ac3130134bf133c4b5b9055f37bde7fa9c9fd`，开始时 main 与 libraries/terminal 工作区干净。

目标是审查并整合外部补丁，闭合四项用户问题：文件管理首页密度、浏览器底部抽屉操作、
本地 HTML 打开与 PC UA 桌面布局。保持唯一 WebSession、原有文件会话、站点设置与 AI 显式视口契约。
不修改无关 AI/播放器/代理实现，不安装或操作设备；本轮授权测试、Debug 构建、提交及推送 main。

1. 审查 12 文件补丁与当前调用链，修正路径编码、content URI 分流和遗漏的文件打开入口。
2. 统一可逆 viewport 控制，处理动态 meta、重复应用、开关恢复、页面加载时序及缩放限制；
   桌面布局只在未显式设置会话宽度时接管。保留强制缩放期间停用 overview 的既有契约。
3. 收紧首页纵向留白并保留触控面积；审查全部底部抽屉的计数、操作、空态、滚动与系统 Insets。
4. 执行行为回归、文档检查和串行 Debug 构建，审计候选树及固定子模块后提交推送并核对远端 ref。

风险与回滚：本地文件仍受 Android 权限和来源隔离约束；content 提供方不承诺相对资源访问；
不同 WebView provider 的页面缩放、触摸与首屏效果必须现场验收。Git 交付可通过反向提交回滚，
不迁移存储格式、不新增依赖或第二浏览器运行时。设备视觉与真实 GoTab 桌面排版保持 `verification_pending`。

2026-09-13 本地验证证据：

- 定向 JVM 8 个测试类共 `60/60` 通过，零失败、错误或跳过；覆盖地址编码、HTML Intent、
  导航身份、视口优先级、UA 以及文件会话。`BrowserDisplaySettingsPolicyTest` 通过 Node 执行
  生产脚本的 DOM 生命周期夹具，覆盖动态改写、重复应用、恢复、延迟 head、标签移除与子框架。
- 本地 Chromium 移动视口夹具观察到布局 `390 → 980 CSS px`、一栏变三栏、适屏比例
  `0.397959`；关闭覆盖后恢复作者最新 viewport。该结果不等同于 Android WebView 或真实站点验收。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功，最后一次含源码修改的构建为
  `1m 53s`、238 tasks；唯一 launcher、脚本代理与播放器 runtime packaging 验证通过。
  `apps/android/build/outputs/apk/debug/app-debug.apk` 生成于 `2026-09-13 04:35:48 +08:00`，
  `488291558` bytes，SHA-256 `E4E34FD0B75EE4031C509DFB05B1110C40845655A04343318536580B176D3C00`。
  `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 34、仅 arm64-v8a，V2 单 signer 与 16 KiB ZIP 对齐通过。
- 中断恢复审查修复用户指南断表和本地导航不可达旧分支。架构检查首次发现 MIME、Shell、
  Intent、日志脱敏和语义色消费者快照遗漏，逐项核对后同步，相关 Python 正反例 `10/10` 通过。
  快照更新原因见[架构控制面](../../../config/architecture/README.md#验证)。
- 完整 `check_architecture_boundaries.py --repository . --require-main` 复验通过（`phase=m03`），
  保留精确 Manifest、唯一所有者、消费者 import、持久化及子模块边界检查。
- 文档检查 `521` 文件、零问题，formal readiness 和差异空白检查通过。Lint、Release、设备安装、
  真实 GoTab/其他站点与远端 Actions 未作为本轮通过证据。

## 2026-09-06 广告拦截初始化与悬浮窗 Compose 约束崩溃修复

本轮处理两份 `APP_FATAL` 报告：浏览器设置页在广告规则异步初始化期间切换总开关，绕过详情页
就绪门禁并触发 `BrowserAdBlockStore.mutatePersistedState` 的 `stateReady` 检查；悬浮聊天窗口
的自定义 Compose `Layout` 直接把窗口状态尺寸传给 `Constraints.fixed`，异常 display metrics
产生 `262527px` 高度，超过 Compose 可表示的 `262143px` 上限。

修复继续使用唯一 `BrowserAdBlockStore.runtimeStatus`/`stateReady` owner：`setEnabled` 在运行时
未就绪时原子拒绝写入并由协调器显示初始化提示，READY 后保持原有持久化与 matcher 重建语义。
悬浮窗 ViewModel 的初始、同步和拖拽尺寸统一限制在 Compose 上限，自定义测量入口再次限制像素值，
避免过大尺寸进入约束编码或 WindowManager；正常设备尺寸和缩放交互不变。新增广告初始化合同测试
与尺寸边界测试。

本地状态：`LOCAL IMPLEMENTATION, AUTOMATED VALIDATION AND DEBUG APK VERIFIED / DEVICE VERIFICATION PENDING`。
定向 JVM `6/6`、Kotlin 编译、formal readiness、`git diff --check` 与 Debug APK 构建/产物审计已通过；目标设备悬浮窗拖拽、
异常 display metrics 恢复和广告规则初始化期间的真实触摸反馈仍需现场复测，保持
`verification_pending`，不以本地构建替代设备证据。

## 2026-09-05 浏览器重复刷新、触摸回吸与 UA 生效稳定性

本轮方案与证据见 [`21_browser_gesture_reload_ua_stability.md`](21_browser_gesture_reload_ua_stability.md)。
当前状态为 `LOCAL IMPLEMENTATION AND AUTOMATED VALIDATION COMPLETE / DEVICE VERIFICATION PENDING`：
重点收口高频
diagnostic/network projection 引发的 WebView 重布局、同一 document 重复 `onPageFinished` 副作用、
以及 UA 应用缺少幂等门控和生效证据。真实 WebView provider、Bilibili、滚动/双指缩放和 UA 检测
必须在目标设备完成后才能结束 `verification_pending`。

## 2026-08-28 最新日志复核：runtime readiness 与诊断噪声

状态：`LOCAL IMPLEMENTATION VERIFIED / TARGET DEVICE VERIFICATION PENDING`。

最新 Browser Diagnostics 中 7 个播放器 handoff 均使用唯一 candidate/request，没有新的重复交接、
渲染器退出或应用 FATAL；`go.itab.link` 的两条 `SSL_ERROR primaryError=3` 仍需作为独立 TLS 证据保留。
代理日志确认 generation 1/2/3 均自然退出并自动恢复，退出来源尚未定位。当前实现让自然退出立即失效
旧 WebView proxy readiness，复用相同端点与旁路策略时跳过重复 `ProxyController` 安装；诊断 console
事件允许跨 session 交错聚合并保留有界 `repeatCount`。完整方案、风险、非目标和验收矩阵见
[`19_latest_log_runtime_readiness_and_diagnostic_noise.md`](19_latest_log_runtime_readiness_and_diagnostic_noise.md)。
本地自动证据完成后，vivo Android 16 的现场复测仍保持 `verification_pending`。

## 2026-08-28 Android 16 播放器关闭与重复交接修复

播放器关闭的主线程网络回收崩溃、重复媒体 handoff 和 bridge TLS 错误投影的详细根因、合同与验证矩阵见
[`18_android16_player_close_and_handoff_repair.md`](18_android16_player_close_and_handoff_repair.md)。
本轮实现与自动化验证完成，真实设备关闭、重播、HTTPS/Range/HLS 和旋转验收仍保持
`verification_pending`。

## 2026-08-27 日志驱动的浏览器、播放器与代理链路修复

本轮根据 vivo Android 16 导出的 Browser、Player 和主进程代理日志，继续处理真实媒体交接失败。
已证实主进程 Mihomo 使用 `mixedPort=40877` 后，独立 `:player` 又创建了
`mixedPort=42071` 的第二个进程内 runtime；目标节点同时对媒体域名返回 `503`，而当前
`PlayerMediaStreamBridge` 把上游失败折叠成 mpv 的 EOF 与 `loading failed`。完整根因、唯一主进程
代理 owner、bridge 生命周期、IPC、错误投影、影响文件、风险和验收矩阵见
[`17_log_driven_browser_player_proxy_repair.md`](17_log_driven_browser_player_proxy_repair.md)。主进程唯一代理 owner、bridge 错误语义、IPC transport 边界、自动验证、Debug APK、提交与推送均已完成；目标设备真实网络复测仍待执行。

## 2026-08-27 浏览器运行时诊断与菜单优化

本轮专项方案、影响范围、风险、里程碑和验收矩阵见
[`16_browser_runtime_diagnostics_and_menu_optimization.md`](16_browser_runtime_diagnostics_and_menu_optimization.md)。
目标是保持唯一 Android System WebView/Chromium provider 边界，移除未实现的阅读模式菜单入口，
新增浏览器专用结构化诊断抽屉，并将 AndroidX WebKit 从 `1.16.0` 升级到官方稳定 `1.17.0`。
本轮实现、自动验证、正式门禁与 Debug APK 静态审计已完成；真实 provider、网页性能、菜单视觉、
系统 Back 和无痕 Profile 仍按项目规则保持 `verification_pending`。

## 任务定位

本计划承接已经完成的 [浏览器首页与 WebSession 共用计划](../kiyori_browser_home_websession/index.md)、[浏览器沉浸式 UI 重构](../kiyori_browser_ui_refactor/index.md) 和 [浏览器顶栏、全屏搜索、浏览器菜单与窗口重构](../kiyori_browser_topbar_search_toolbox_windows/index.md)。前三轮已经建立唯一 Browser Runtime、沉浸式 Browser Home、搜索与菜单框架；本轮继续解决悬浮窗口系统行为、人工窗口的 AI 接管、软件首页、真无痕、窗口缩略图、设置、下载、负一屏、菜单真实能力和播放器。

Kiyori 从未发布。本轮被替代且无继续用途的旧 UI、占位状态和伪能力直接删除，不保留并行界面、兼容开关或回退路径。`com.ai.assistance.operit`、`operit://`、ToolPkg、MCP、Intent action、数据库和持久化格式等兼容标识继续遵守 `CONTEXT.md`。

> 架构归属说明：本计划的 Browser/Player 行为合同和历史验收证据继续有效；未来源码所有权、
> 目标包路径和 Operit 兼容岛由
> [Kiyori 项目架构与 Operit 命名重构方案 v3](../kiyori_architecture_refactor/index.md)
> 接管。本文及分项文档中的历史路径不追溯改写，只有真实迁移完成的里程碑才更新当前入口。

2026-07-26 用户确认以 `GPL-3.0-or-later` 作为完整 mpv 播放器移植的分发边界。该决定只授权本地开发中的许可证与依赖设计，不授权公开发布；播放器依赖进入仓库时必须同时完成完整 GPL 正文、第三方 NOTICE、来源、版本、哈希、ABI、对应源码和动态/静态链接义务审计。旧 mpv AAR 与当前 FFmpegKit 的七个同名 `libav*.so` 不允许通过 packaging 选取规则掩盖，必须建立无重复 native 库的统一栈。

当前 Goal 只复刻 `kiyori-android@24a2dfa9` 已有的 UI 和真实运行时能力。旧项目没有消费者的入口保留空页面或不可交互状态，不在 Kiyori 另行发明实现；旧项目已有消费者的状态接入当前唯一 Browser Runtime、Download Manager 或后续唯一 PlayerSession。

### 2026-08-20 页面源码工作台交互与长源码性能优化

状态：`LOCAL DONE / TARGET DEVICE VERIFICATION PENDING`。本增量继续复用唯一
`WebSessionPageSourceEditor`、`NativeCodeEditor`、`CanvasCodeEditorView` 和 Browser Runtime。
Kiyori 尚未发布，因此默认模式与工作台按钮属于现有方案迭代；不保留旧默认模式的并行实现。

冻结的实现合同：

- “查看源码”进入时默认 `horizontal browse`，而不是 `soft wrap`
- 两种模式的初始视口均为源码左上角；模式切换也回到 `(0,0)`，不会自动跟随旧光标
- 查找栏保留循环查找，新增 `previous`；查找状态同时记录匹配起点和终点，替换后使用实际
  替换长度推进下一次查找
- 横向长行的绘制从可见 cell 附近开始，使用行内 checkpoint 映射源码 offset，避免每一帧从行首
  扫描到横向视口
- 双指缩放不在每个 scale event 中清空并重建自动换行布局；软换行布局在缩放结束时统一失效，
  视口边界由渲染线程在新布局可用后校正

执行门禁：

1. [DONE] 读取项目规则、formal readiness、源码工作台、编辑器渲染链路和历史合同
2. [DONE] 完成行为与性能方案，跑通现有源码工作台定向基线
3. [DONE] 修改工作台、Canvas 编辑器、查找测试、语言资源和相关文档
4. [DONE] 定向测试、编译、formal readiness、architecture boundaries、Debug APK
   与产物审计
5. [PENDING DEVICE] 候选树按本轮授权精确提交推送 `main`；设备现场验收保持
   `verification_pending`

### 2026-08-16 阶段 14：播放器原生依赖升级

状态：`R6 LOCAL DONE / TARGET DEVICE VERIFICATION PENDING`。阶段 13 的播放器行为、Surface、缓存、网络诊断和现有 native packaging
合同继续有效；阶段 14 专门处理 native source/build closure 与 `:ffmpeg` 运行时，不把依赖版本变化
混入播放器状态机或网络回退逻辑。

- M8：固定 mpv `2339eb727` 与 FFmpeg `n8.1.2`，将 Mbed TLS `3.6.6` 刷新为 `3.6.7` 的安全
  refresh 已完成并保留为历史可归因/构建链基线，不再是运行时选入 closure
- 双 M9：`:player` 的 namespaced mpv closure 与 `:ffmpeg` 的 normal-name FFmpegKit closure 均已固定
  FFmpeg `n9.0.1@bf1b838f2ab88b4f8fd83443325c782ea0e0f7fa` 并成对 promotion；产品 AAR
  SHA-256 分别为 `F52ACA6F35C651BE7AAB55F2EFE6B5F40180D1EBAEB1404CC446470BF8DEB6A4` 和
  `7E6B4C20A93DFB3B90BC7F3C5D724CF657B70E2469EA4F2B1110396A8D345394`。`:ffmpeg` 当前 wrapper 为
  `8.1.7-kiyori-n9.0.1-r6`，OpenH264 为 `v2.6.0`，并启用 GPL/HarfBuzz 与
  `drawtext`/`eq`/`boxblur`；r6 保留 r4 的 Binder threadpool 修复和 r5 的私有 JSON FFprobe，
  增加 capability stdout 与 AI 工具/profile 合同修复
- r6 source/thin/product qualified audit、patch-level exact-hash promotion、native input 和定向
  JVM 已通过；r5 安装包的核心真实媒体矩阵已经通过，但 r6 增量、最终 Debug APK 和全量门禁仍以
  FFmpeg 专项状态文档为准，目标设备状态保持 `verification_pending`
- 权威方案：[播放器原生依赖升级与 closure 迁移](14_player_native_dependency_upgrade.md)

## 用户目标

- 浏览器顶栏左侧返回直接回到打开 Browser Home 前的应用入口页；系统 Back 与底栏左下角返回负责
  临时界面、网页历史和每窗口主页根
- 人工创建和导航的浏览器窗口始终能被 Operit AI 发现、读取和操作
- 软件首页、全屏网页搜索、普通/无痕窗口、设置和下载形成现代、清晰、适配手机与平板的产品界面
- 浏览器窗口总览显示真实网页缩略图，普通与无痕窗口拥有真实隔离语义
- 负一屏接入书签、历史和下载；浏览器菜单以三行 `5/5/5` 工具网格加底部三动作接入真实能力
- 最后建立 Kiyori 播放器、媒体 Intent、浏览器资源嗅探和无刷新悬浮播放

## 依赖顺序

```text
kiyori_browser_product_completion/
	index.md
	01_overlay_back_insets_and_ai_adoption.md
	02_software_home_and_fullscreen_search.md
	03_incognito_profiles_and_window_thumbnails.md
	04_settings_home_and_browser_settings.md
	05_download_center_and_settings.md
	06_minus_one_browser_library.md
	07_browser_menu_capabilities.md
	08_media_intent_and_player_foundation.md
	09_browser_sniffer_and_floating_playback.md
	10_validation_build_git_and_device_acceptance.md
	11_player_runtime_ui_and_browser_completion.md
	12_player_process_crash_isolation.md
	13_player_online_playback_reliability_and_compatibility.md
	14_player_native_dependency_upgrade.md
	15_adblock_compiled_runtime_cache.md
```

实施顺序不可交换：播放器和嗅探依赖稳定的 session profile、窗口生命周期、设置 owner、下载 owner 和菜单路由；无痕必须先于缩略图和 AI tab 输出完成，以免后续再次更改窗口模型。

## 里程碑门禁

每一个编号都是独立里程碑，必须严格串行：

1. 只实施该编号的单一主题，不夹带后续功能
2. 更新对应 TODO、`CONTEXT.md` 和用户可见文档
3. 先运行最窄的定向测试，再运行正式开发门禁与 `git diff --check`
4. 成功构建 Debug APK，核对时间、大小、SHA-256、包名、版本和签名
5. 记录任务日记和 APK 证据后才进入下一编号

提交和推送不是里程碑默认动作。只有用户在当前任务中另行明确授权时，才审计 staged allowlist、提交到唯一 `main` 并核对远端 SHA；未获授权的历史里程碑状态不能替代当前任务权限。

任何构建仍在运行时不得启动第二个 Gradle 构建。Release、部署、APK 安装、ADB、MuMu 和设备自动化不在本计划授权范围内。

## 全局状态所有权

| 状态 | 唯一 owner | 人工 UI | AI |
| --- | --- | --- | --- |
| 标签、活动标签和 WebView | `StandardBrowserSessionTools` | 直接操作 | `browser_*` 操作同一实例 |
| 窗口 Profile | `WebSession.profile` | 搜索页和窗口页选择 | `browser_tabs` 读取并可显式创建 |
| 新窗口默认 Profile | Browser Runtime | 无痕按钮改变 | `browser_tabs list` 可观察 |
| 历史、书签和搜索记录 | `WebSessionHistoryStore` | 浏览器与负一屏共享抽屉，全屏搜索复用搜索记录 | 浏览器工具不复制存储 |
| 下载任务 | `BrowserDownloadManager` | 浏览器抽屉和全屏下载中心复用 | 下载事件进入浏览器结果 |
| 浏览器运行偏好 | 搜索与历史由 `WebSessionHistoryStore` 持有；Profile 由 Browser Runtime 持有；UA 与浏览器通用设置由 `WebSessionBrowserSettingsStore` 持有 | 浏览器主流程直接使用唯一 owner | 只通过明确能力读取或修改 |
| 设置导航 | `KiyoriSettingsNavigationState` + capability-level `KiyoriSettingsRoute` | 底部设置、Browser Menu 与 AI 左抽屉共用同一来源保持 route stack | Operit 设置 route 只携带同一 settings session context |
| 普通窗口启动恢复 | `BrowserSessionRecoveryStore` + Browser Runtime 的最小普通窗口投影 | 按三个启动恢复开关自动恢复或询问 | AI 不从磁盘导入旧页面，只操作当前 live runtime |
| 播放会话 | 唯一 `PlayerSession` / mpv core | 全屏、悬浮和浏览器共用同一媒体与 Surface owner 状态 | 后续 capability adapter 只能调用该 owner |

## 全局交互合同

- Browser Home、1×1 background anchor 和 AI 只转挂同一个活动 WebView，不在展示切换时调用 `loadUrl`、`reload` 或重建
- 完整浏览器 UI 只存在于 App Shell Browser Home。离开 Browser Home 必须显式选择“关闭展示”或“最小化到 indicator”：底部浏览器入口、软件首页搜索、书签和外部网址等普通入口关闭时不显示 indicator；浏览器菜单进入 AI 对话、AI 首页顶栏进入浏览器后返回，以及点击已有 indicator 恢复浏览器后再次返回时，才把同一活动 WebView 转挂到 background anchor 并显示 indicator。AI `browser_*` 在 Browser Home 未挂载时主动使用浏览器，也可按现有唯一 WebSession 路径创建 background anchor 并显示 indicator
- 浏览器顶栏左侧返回直接按 Shell 记录的入口页和 presentation 方式离开 Browser Home，不调用
  WebView Back。系统 Back、底栏左下角返回和 AI `browser_navigate_back` 共用逐级回退状态机：
  先关闭文本选择、网页弹窗、下载确认、菜单或子抽屉、搜索引擎面板和全屏搜索，再执行当前窗口
  主页根之后的 WebView 历史后退；历史耗尽且当前窗口尚未位于自定义主页时先进入主页并建立新的
  历史根，只有已经位于主页根时才按本次入口的离开方式退出 Browser Home
- 普通网页的同站、跨站、用户 `_blank` 和用户 `window.open()` 都在当前 WebSession 中导航；
  popup 只使用不注册到窗口列表的同 Profile 临时解析 WebView。只有配置主页根上的真实用户跨站
  跳转会创建同 Profile 子窗口并保留 opener 主页；子窗口历史耗尽后关闭并回到仍有效的主页窗口
- 底部设置、Browser Menu 与 AI 左抽屉共用 `KiyoriSettingsNavigationState`。详情按
  `KiyoriSettingsRoute` 栈逐级返回，Browser/AI 来源在设置首页关闭后恢复原 Browser Home/WebSession
  或原 AI 页面/路由栈；扩展中心和脚本工作台通过一次性 return token 恢复同一设置会话
- “滑屏前进后退”默认关闭，开启后只从左右边缘请求当前窗口 Back/Forward，并在抽屉、搜索、
  文本选择、广告标记、对话框和无障碍触摸探索等冲突状态下停用
- 普通窗口启动恢复只保存最小 URL 级投影。`保留多窗口`、`恢复上次的搜索结果` 和
  `询问是否恢复页面` 按多窗口、搜索候选、活动普通页的顺序组合；无痕窗口及 Cookie、请求头、
  DOM、表单、正文、截图和密码始终不落盘。搜索结果窗口离开已加载结果页后立即失去搜索恢复资格
- 系统层最小 indicator 单击时通过专用恢复 action 打开 Browser Home，长按时消费进入动作并创建球体右上角外围的透明 `28dp` 临时关闭窗口，其中只绘制 `16dp` 红色叉号。该窗口按住期间不可触摸，松手后保留 3 秒，随拖动同步且不越出屏幕，点击复用菜单 `onExitBrowser`；后台 anchor 不处理浏览器 Back、IME、cutout 或完整 chrome
- 软件首页全屏搜索创建新窗口；浏览器顶栏搜索继续导航当前窗口，两者不混用
- 普通窗口和无痕窗口不能互相转换；关闭窗口后其 Profile 语义不改变
- AI 可以操作无痕窗口，但无痕仅隔离 WebView 网站数据，不隔离本应用内已经获得授权的 AI；所有相关 UI 必须明确说明
- 不支持 AndroidX WebKit Multi-Profile 的设备明确禁用无痕，不使用共享 Cookie、手动清 Cookie或其他伪无痕实现
- 真机视觉、状态栏、系统 Back、WebView 多 Profile、输入法、窗口缩略图和播放器转场在用户验收前保持 `verification_pending`

## 当前优先级

1. [DONE] P0：悬浮浏览器系统 Back、状态栏背景和人工窗口 AI 接管；本地实现、定向测试与 Debug APK 已完成，真机验收待用户执行
2. [DONE] P0：软件首页与全屏搜索已接入共享 Browser Runtime；2026-07-28 完成搜索引擎图标、覆盖式淡蓝引擎面板、标题/网址双行操作区、自适应历史标签和显式删除提交，并按浏览器菜单基准压缩尺寸、补齐面板周围收起与当前网页区返回。历史清空现使用底部确认框且确认后立即执行，标签叉号仍由“完成”提交；此前本地定向测试、formal readiness、Kotlin 编译与 Debug APK 已验证。最新历史区放大与复制/编辑图标缩小按用户要求未运行 Gradle 或 APK 构建，真机视觉、输入法和无痕 Profile 交互继续待验收
3. [DONE] P1：真无痕 Profile、窗口逻辑与网页缩略图；本地实现、定向测试与 Debug APK 已完成，真机 WebView Multi-Profile、缩略图和交互待用户验收
4. [LOCAL DONE / VERIFICATION PENDING] P1：网页浏览器设置当前为 `2/4/3/3/2/1/5/3` 八组 23 行：“内容过滤 / 网页扩展与脚本 / 主页与导航 / 启动与窗口 / 网页显示 / 网页交互 / 网站权限与数据 / 音视频嗅探”。页面顶部明确全局能力上限；内容过滤复用唯一 `BrowserAdBlockStore` 的总开关与管理入口，网站密码总开关和管理入口职责分离。浏览器菜单第三行第五个“网站配置”已成为冻结当前 HTTP(S) 完整 host 的真实可拖动抽屉，以 `globalEnabled && !siteDisabled` 为唯一优先级，提供广告拦截、用户脚本、返回缓存、左右滑动前进后退、缩放、长按、外部应用、定位、密码、嗅探入口和自动悬浮十一项负向开关并持久化；广告继续使用原白名单 owner，其余十项由 `WebSessionBrowserSettingsStore` 精确 host 规则持有。主源码编译和定向 JVM 已通过，最终门禁与本轮 Debug APK 证据以 [历史证据索引](../history/README.md) 为准。目标设备上的布局、抽屉拖动、系统 Back、真实站点行为、重启持久化、普通/无痕和后台导航现场矩阵保持 `verification_pending`
5. [IN PROGRESS] P1：下载中心与文件下载器设置；设置页已按播放器标准重排为 `5/2/3/1` 四组 11 行，“默认保存位置”统一选择应用目录、公开目录或 SAF 自定义目录，继续复用唯一 `BrowserDownloadSettingsStore` 和 `BrowserDownloadManager`；系统下载器生效时内置引擎专属项目明确禁用。仍待下载中心双筛选/批量操作复刻及真机综合验收
6. [IN PROGRESS] P1：负一屏与四行菜单真实能力；书签/下载共享抽屉和 UA 标识直达弹窗、全局模式、域名规则已完成。2026-07-30 已完成统一历史抽屉：扩展现有 `WebSessionHistoryStore`，普通网页访问与唯一 `PlayerSession` 分别写入网页/视频记录，视频区分在线与本地，浏览器菜单与负一屏共享搜索、六分类和分时段删除抽屉；定向测试、Debug APK 和新版历史界面用户验收已通过，完整设备场景仍按第六阶段清单继续验证
7. [DONE] P2：阶段 8 媒体 Intent、唯一 PlayerSession、全屏播放器、设置页与 native 边界，以及阶段 9 candidate、浏览器嗅探、现有下载 owner、同会话悬浮/全屏入口均已完成本地实现；2026-07-28 又完成精确视频格式、被动时长、推荐排序、动态格式筛选、双开关与结果动作弹窗。人工播放固定进入横向全屏，自动推荐才进入悬浮；该里程碑保留为嗅探入口完成记录，后续在线播放 native 修复见阶段 8、10、11 的 `2026-07-29` 补充证据
8. [DONE] P0：阶段 11 的运行时、设置、浏览器候选与 native 门禁已完成；全屏播放器保留现有横竖屏结构与播放器专用图标，并统一为深色圆角菜单、半透明按钮和现代加载/错误/手势反馈。浏览器悬浮播放器为内容区全宽、固定 `16:9`、零边距，并与全屏共用唯一 session 和快进快退设置。`2026-07-28 19:18:21 +08:00` 的必现闪退纠正了播放器启动契约；`2026-07-29 14:31 +08:00` 的用户报告进一步确认 HTTPS MP4 已能进入 `ACTIVE` 并持续播放。稳定 pointer detector 统一协调单击、双击、长按升档、seek、亮度、音量、弹窗、进度拖动、三秒自动隐藏与锁定解锁；亮度提示位于右侧，音量提示位于左侧。没有真实 owner 的弹幕显示为禁用，更多菜单保留真实自动旋转开关和查看日志；阶段 11 当时的设置页为 `4/7/5/2/2/4` 六组 24 项，阶段 13 拆分“解码方式 / 渲染预设”并把在线播放缓存收敛为单一四档后当前为 `4/7/6/2/2/4` 六组 25 项真实 `PlayerSettingsStore` 配置。Anime4K 严格使用 `mpv-android-anime4k@32f5f169` 的关/A/B/C/A+/B+/C+ Balanced/M 链，并校验资产、私有缓存和 MPV 属性。播放器日志汇总主进程和独立 runtime 的有界 MPV/FFmpeg/demux、命令与错误，并使用屏幕内固定分区、最新在前结构化列表和 8 个单行横滑分类，关闭固定在标题栏，清空/复制/导出固定在底部。自动检查和 Debug APK 证据以阶段 11 最新记录为准；本地/在线视频的控制层真机交互、HLS 与更多站点仍保持 `verification_pending`
9. [LOCAL DONE] P0：阶段 12 已完成结构化崩溃报告、唯一非导出 `:player` AIDL service、串行 MPV owner、Surface ACK、Binder death、退出证据、前后台 `:crash` 展示和用户明确重启。主进程 `PlayerSession` 不再构造 engine/resolver 或同步读取 MPV，death 路径不会自动 bind、load 或刷新 WebView。自动检查和各里程碑 Debug APK 构建通过；设备安装、真实进程终止和 vivo Android 16 验收未授权，最终状态保持 `verification_pending`。详细证据见 [播放器进程崩溃隔离与诊断页](12_player_process_crash_isolation.md)
10. [LOCAL DONE / VERIFICATION PENDING] P0：阶段 13 已完成当前文档静态资源目录、图片缩略图/查看器、“资源嗅探”音视频统一、`.mp3` 伪装视频 DOM 证据、原始 URL/headers 唯一播放入口，以及在线播放快速启动、seek、header、四档缓存、横竖屏 Surface 拉伸、actual demux/track、bounded runtime capability、MediaCodec、结构化网络失败和 VPN/Private DNS/代理/IPv4/IPv6 active/effective network 观察。`2026-08-16` 六份后续 vivo Android 16 报告确认 capability 初始化修复、两条实际成功播放、VPN/静态代理下两条首次 TCP 443 refused，以及伪装 `.mp3` 的 MP4/HEVC 视频成功播放；同时证明完整缓存错误依赖固定 runtime 不保证的 `stream-start`，活动播放 Surface 转挂会产生内部 seek，媒体身份需要在稳定 `VIDEO_RECONFIG` 后刷新。最终实现把在线播放缓存收敛为唯一“省流模式 / 智能均衡 / 流畅优先 / 完整缓存”四档策略，删除未发布的独立完整缓存开关，闭环 cache-state evidence、direct VOD 资格、空间/文件门禁、会话目录清理、用户 seek 所有权和 `VIDEO_RECONFIG` 身份刷新，并保留固定 binding 生命周期。完整 App JVM `1310/1310`、项目 Python `186/186`、formal readiness、architecture、AndroidTest 编译、Debug APK 构建和播放器 packaging/native/签名/16 KiB 审计已通过；最终 APK SHA-256 为 `9A02093155A717EF5018CD6A41DE192A2497F810618F51D4F38DA8C14882CF2A`。完整 Lint 仍有无当前 diff 的 `WebSessionHistorySheet.kt:399/408/437/450` 四个既有错误，未扩 baseline 或 suppression。该阶段封板闭包为 mpv `2339eb727`、FFmpeg `n8.1.2` 和 Mbed TLS `3.6.6`；阶段 14 已把同一 mpv 快照、Mbed TLS `3.6.7` 的播放器 closure 与 FFmpegKit closure 成对升级到 FFmpeg `n9.0.1`，完成 `:ffmpeg` 进程隔离、r2 产品 promotion、最终本地 APK 构建与独立静态审计。真实缓存断网 seek、VPN 单变量、硬解和 Surface 视觉矩阵保持 `verification_pending`。详细设计与证据见 [在线播放可靠性、兼容性与快速启动方案](13_player_online_playback_reliability_and_compatibility.md)

`2026-07-29` 在线播放修正已经把 `:player` 进程切换到固定 mpv 输入自带、启用 Mbed TLS 的
`libmp*.so` FFmpeg 命名空间；主进程 FFmpegKit 工具栈保持不变。用户已于
`2026-07-29 14:31 +08:00` 确认 HTTPS MP4 真机播放成功；HLS、更多请求头站点、证书错误路径和本轮
控制层交互仍为 `verification_pending`。

### 2026-08-08 浏览器顶栏返回入口页

- Browser Home 顶栏左侧返回从逐级网页 Back 状态机中拆出，直接释放当前 App presentation，
  并通过现有 `KiyoriShellState.exitBrowser()` 回到记录的应用入口页
- Shell 返回目标覆盖负一屏、软件首页、AI 首页、微应用、文件管理和设置首页；底部浏览器入口、
  书签/历史共享抽屉和普通外部浏览器请求均从当前 Shell 状态解析来源
- `CLOSE` 仍只销毁浏览器 presentation，`MINIMIZED_INDICATOR` 仍转挂同一活动 WebView；
  WebSession、窗口顺序、Profile、网页历史、下载和用户脚本状态保持不变
- 系统 Back 与底栏左下角返回继续复用 `WebSessionBrowserHost` 的临时界面、网页历史和主页根状态机
- 本地策略与 Shell 测试 `56/56`、formal readiness、Markdown `7/7` 与 257 个工作树文件链接检查、
  `git diff --check`、规定 Debug 构建、唯一 Launcher、Player runtime packaging、V2 Debug 单签名和
  16 KB ZIP 对齐均通过。APK 为 `471581414` 字节，SHA-256
  `B274A738017A4F371A42F4003A503F7137A3964BDC4510334EF48095C802F7E3`
- 完整架构门禁只报告任务开始前已记录的 ARCH046 `UserscriptSourceExportHelper.kt` 消费者快照漂移；
  本轮触及的 ARCH020、ARCH021、ARCH023、ARCH024 均通过。目标设备交互继续保持
  `verification_pending`

### 2026-08-08 浏览器插件与负一屏入口配色调整

> 以下为当时的历史映射；2026-08-27 删除 `READER_MODE` 后，负一屏“手册”改用
> `DIAGNOSTICS`，其余历史构建与配色证据不变。

- 浏览器菜单 `PLUGINS` 从高饱和洋红改为低饱和深梅紫：浅色
  `#5E3A8A / #EEE8F4`，深色 `#CBB8E2 / #2D2238`
- 扩展中心、用户脚本“本页 / 已安装 / 更新 / 日志”、详情与编辑器的主扩展图标统一复用
  `PLUGINS`；错误、成功、警告和更新安全性继续使用独立状态色
- 负一屏“收藏 / 书签 / 历史 / 下载”分别复用浏览器菜单
  `ADD_BOOKMARK / BOOKMARKS / HISTORY / DOWNLOADS`；收藏仍为零计数和空点击，专用于未来
  小程序服务，不连接网页书签或其他当前能力
- “新版 / 手册 / 版本 / 搜索 / 工具箱 / 清理 / 备份 / 退出”八个空动作快捷工具分别复用
  `PAGE_SOURCE / READER_MODE / PLUGINS / AI_DIALOGUE / TOOLBOX / AD_MARKING / DOWNLOADS /
  EXIT_BROWSER`，颜色两两不同且不新增第二套主题 owner
- 颜色策略与负一屏结构定向 JVM 两个 suite、插件与导航相关回归合计 9 个 suite 共 `89/89`
  通过；ARCH041 消费者正反向测试 `2/2`、formal readiness、Markdown `7/7`、257 个工作树
  Markdown 文件缺失本地链接 `0` 和 `git diff --check` 通过
- 最终 `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为
  `BUILD SUCCESSFUL in 52s`，238 个任务中 28 executed / 210 up-to-date；
  `verifySingleDebugLauncher` 与 `verifyDebugPlayerRuntimePackaging` 通过
- Debug APK 为 `471581414` 字节，生成时间 `2026-08-08 20:08:41 +08:00`，SHA-256
  `B585A865CE7C349EB41897F1B568E78B8802F8FF13DC95F22DB23C3DCEDC9084`；
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`，Android Debug V2 单签名和 16 KB ZIP 对齐通过
- 完整架构门禁只报告任务开始前已记录的 ARCH046 `UserscriptSourceExportHelper.kt` 消费者快照
  漂移；目标设备视觉验收继续为 `verification_pending`

### 2026-08-08 首页返回与浏览器彩色 UI 统一

- 软件首页 Pager 拖动成为拖动期间底栏显隐的事实源；从负一屏或 AI 首页向中心页移动后，底部五入口
  按实时偏移立即进入组合与透明度变化，不等待 `softwareHomePage` 在吸附结束后才更新
- 浏览器窗口总览顶部保持同一行的普通/无痕文字标签，不绘制按钮容器；普通标签下方为蓝线，
  无痕标签下方为紫线。空态、新建按钮、活动窗口卡片、缩略图占位和身份标记继续使用对应语义色
- 配置自定义首页时，清空当前 Profile 后通过现有新建窗口链路创建同 Profile 主页并关闭总览；
  默认空白首页继续显示剩余 Profile 或空总览
- 下载抽屉使用绿色标题徽标与操作弹窗，UA 三级弹窗使用蓝色标题，媒体候选长按及链接查看使用青色
  标题；三者复用一个圆角、描边、分隔线和遮罩一致的语义弹窗容器。下载四竖线使用标题后动作槽位，
  视觉紧邻“我的下载”，新增与清理动作继续位于右侧
- 页面源码超长行信息条增加右侧关闭按钮；关闭只影响当前 session 与 Document token 的展示状态，
  重新抓取新文档后重新显示，不改变源码内容和软换行
- 本地源码已在 JDK 21 下通过 `:app:compileDebugKotlin`；上一批 7 个定向 suite 共 `99/99` 项，
  用户复核增量 5 个 suite 共 `29/29` 项，formal readiness、Markdown/差异检查和 Debug APK
  构建通过。最终 APK 为 `471581414` 字节，
  SHA-256 `8E1C37CBD651B36417DDF075741802E58FD086AD82CBA884C600F1FE866785C3`，
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`，唯一 launcher、Android Debug V2 单签名和
  16 KB ZIP 对齐通过；目标设备视觉验收继续为 `verification_pending`

### 2026-07-28 浏览器搜索与菜单追加小步

- Browser Home 文本搜索后显示 legacy Kiyori 风格的横向九引擎切换条，切换后以同一 query 重搜
- 一次性外部应用确认状态和 UI 已删除；持久权限开启时仅显式主框架手势可启动外部 Intent
- 菜单第 4 行采用 `2:1:2` 槽位，两侧按钮向内移动而中间收起按钮保持居中
- 搜索解析、外部导航与菜单布局定向测试 `15/15`、formal readiness 与 Debug APK 构建已通过；
  真机交互继续保持 `verification_pending`

### 2026-07-28 浏览器悬浮球长按关闭追加小步

- indicator 单击继续打开现有 Browser Home；长按由同一 detector 消费并创建球体右上角外围的
  透明 `28dp` 独立临时关闭窗口，其中只绘制 `16dp` 红色叉号
- 按住期间叉号不可触摸，松手后才允许点击并保留 3 秒；叉号随拖动同步并约束在屏幕内
- 点击叉号复用菜单第 4 行第 1 个按钮的 `onExitBrowser` 展示层关闭流程，临时窗口不持有 Browser Runtime
- 关联 JVM 测试 `16/16`、Kotlin 编译、formal readiness、`git diff --check` 与 Debug APK 构建通过
- APK SHA-256 为 `689A7EA123EC0107C7A29E8A82138BE6B383374EBC1365325A3F1816D6BFD463`；
  真机外围视觉、长按不中断、计时、边缘钳制、拖动同步和关闭结果保持
  `verification_pending`

### 2026-07-30 浏览器退出、AI 往返、逐级 Back 与无痕菜单收口

- Shell 同时记录浏览器返回目标和离开后的 presentation 方式，避免“返回 AI”与“是否显示 indicator”
  被一个布尔条件混在一起
- 底部第二个浏览器入口、软件首页搜索、书签和普通外部入口使用“关闭展示”；浏览器窗口和 WebSession
  保留，退出后不显示 indicator
- 浏览器菜单“AI 对话”直接进入 AI 首页并请求真实输入框焦点，同时把当前浏览器最小化为 indicator；
  AI 首页右上角浏览器按钮进入 Browser Home 后，最终返回也恢复 indicator
- indicator 使用独立恢复入口；点击已有 indicator 进入 Browser Home 后，最终返回继续恢复同一个
  indicator，不把这次恢复误当作普通底栏入口
- AI `browser_*` 在 Browser Home 未挂载时继续通过唯一 WebSession 主动请求 background anchor；
  不新增第二 WebView、第二浏览器运行时或并行悬浮球 owner
- 浏览器顶栏返回、底栏返回与系统 Back 共用 `WebSessionBrowserHost` 的逐级状态机；网页有当前
  窗口主页根之后的历史时先后退，历史耗尽且尚未位于自定义主页时先进入主页并重建该窗口历史根，
  已位于主页根后才按本次入口退出
- 上述顶栏接线是 2026-07-30 的历史合同；2026-08-08 起，顶栏左侧返回改为直接回到记录的
  App Shell 入口页，逐级状态机仅保留给系统 Back、底栏左下角返回和 AI 浏览器后退
- 菜单“无痕模式”不再打开窗口总览；它与全屏搜索右上角按钮共用默认 Profile 切换和短时提示，
  不切换当前不可变 Profile 标签，也不关闭仍在显示的菜单
- 用户实测发现首次实现从 Browser Home 切回软件 Shell 时，Pager 同步协程会先消费旧的
  `HOME` 已稳定页并覆盖显式 `AI_HOME` 请求。现已只忽略启动时未变化的旧页快照；目标 AI 页
  真正稳定后才同步状态，若 AI 页本来已经稳定则立即标记可用并继续执行输入焦点/IME 请求
- 本地验收：8 个定向 JVM suite 共 79 项测试全部通过；其中包含 AI 首页一次性输入焦点和
  已稳定目标页回归；
  Kotlin 编译、formal readiness、
  `git diff --check`、`:app:assembleDebug` 和 `verifyDebugPlayerRuntimePackaging` 通过
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`com.kiyori`，
  `versionCode=45`，`versionName=0.1.0`，大小 `482617522` 字节，SHA-256
  `8C095478ED9D5CD4F0D6D6546D20BF8404EA7D611BB0F13CFE4900BF53CC71B4`；V2 Debug 签名与
  `zipalign -c -P 16 4` 通过
- 设备上的 IME、系统 Back、indicator、WindowManager 转挂和菜单提示继续保持
  `verification_pending`

### 2026-08-03 自定义主页确认与每窗口回退根修复

- “恢复为空白页”改为确认后才把唯一 `WebSessionBrowserSettingsStore.homeUrl` 写为
  `about:blank`；取消和弹窗外关闭不修改当前自定义主页
- 每个现有 `WebSession` 记录自己的主页请求、重定向后的有效主页和待完成导航；软件首页搜索、
  书签、用户脚本、AI 与网页 popup 直接创建的目标窗口在历史耗尽后先进入当前主页
- 主页完成后只清理该窗口主页根之前的 WebView 历史，防止再次穿越旧目标页形成循环；窗口切换和
  关闭继续由 `activeSessionId` 与现有窗口顺序选择新活动 `WebSession`
- 系统 Back、底栏返回和 AI `browser_navigate_back` 复用同一每窗口页面回退函数；临时界面、
  有效历史、主页根与 Browser Home 离开方式保持明确分层。顶栏返回已在 2026-08-08 改为
  App Shell 入口页返回，不再调用该页面回退函数
- 本地相关 JVM 测试 `94/94`、主代码 Kotlin 编译、formal readiness、工作树 Markdown 链接、
  `git diff --check` 和新增代码禁用兜底扫描通过。规定 Debug 构建及唯一 launcher、Player runtime
  packaging 通过；APK 为 `465765311` 字节，SHA-256
  `7157434F8938FCB4BD4608098948086C580CC1FDCB5B8910CD7490EF1DF3A732`，包名/版本
  `com.kiyori / 45 / 0.1.0`，V2 Debug 签名、单 signer 与 16 KB ZIP 对齐通过
- 系统 Back、顶栏/底栏点击、普通/无痕多窗口切换、主页重定向和旋转恢复继续保持
  `verification_pending`

### 2026-07-28 浏览器视频嗅探抽屉优化

- 媒体候选 UI 只接收可执行视频，不展示音频、`blob:`/MSE、只有 MIME 的 API URL 或媒体分片
- “搜索栏嗅探入口”和“自动悬浮播放”在浏览器设置的“音视频嗅探”组分别控制搜索框资源嗅探入口
  与推荐候选自动悬浮；候选抽屉本身不再显示设置开关
- 横向筛选只显示“全部”和本页实际嗅探到的具体格式；每项展示原始链接、被动时长或直播/未知状态
- 候选按网页播放状态、当前视频元素、主视口、格式、分辨率、时长、直播、多来源与噪声惩罚统一排序
- 点击或长按结果显示播放、下载、复制和查看链接动作；右下角保留紧凑下载/播放按钮
- 人工播放固定进入已有 `sensorLandscape` 全屏 Activity，自动推荐才进入悬浮；`2026-07-29` 的
  原生 HTTP/HTTPS 修正沿用同一 `PlayerSession` 与候选请求上下文
- 定向 JVM 测试已通过；formal readiness、最终 Debug APK 与真机字体/交互验收见本轮任务记录

## 2026-07-28 方案 A 正式实现计划

最新 vivo Android 16 tombstone 的主链位于 RenderThread、Mali、Android System WebView Chromium `postDrawVk`
和 HWUI Vulkan。该证据没有出现 libmpv、Codec2 或 Kiyori 播放器业务帧，因此本轮以结构方式移除完整
系统 overlay 浏览器窗口，并把 Surface 交接改成可验证的唯一租约状态机；真机是否不再崩溃仍由后续同页面
复测决定。

### 里程碑 1：App Shell 浏览器 presentation

- 新增 `MainActivity` 显式 Browser Home action，冷启动和 `singleTask onNewIntent()` 使用同一一次性请求
- indicator 点击打开现有 App Shell Browser Home，不再改变 overlay 展开状态
- `WebSessionBrowserHost` 只保留共享 UI 状态、App presentation、1×1 background anchor 和 indicator
- 删除系统 overlay 中的 `BrowserContent`、悬浮播放器、expanded Back、cutout、IME 和全屏布局
- 保持 `StandardBrowserSessionTools.sessions`、`sessionOrder`、`activeSessionId`、`browserHost` 和实际 WebView
  为人工与 AI 的唯一事实源
- 通过浏览器定向 JVM 测试、Kotlin 编译、formal readiness、`git diff --check` 和独立 Debug APK 构建

本地状态：[DONE]。浏览器定向 JVM `46/46`、Kotlin 编译、formal readiness、`git diff --check`、
Debug 构建和 `verifyDebugPlayerRuntimePackaging` 均通过。里程碑 APK 时间为
`2026-07-28 17:27:04 +08:00`，大小 `468746121` 字节，SHA-256
`84D7067F361FB9A582DE649DC787B50849AC5D122B6813D2264CF6704F3C7739`；包名/版本、Android Debug v2
与 16 KB ZIP 对齐通过。真机状态保持 `verification_pending`。

### 里程碑 2：显式 Surface lease

- 增加 floating/fullscreen role、owner token、单调 generation、current/pending lease、native detach 状态和 transfer phase
- floating -> fullscreen 在旧 floating `surfaceDestroyed` 和 native detach 完成后才发出一次 Activity launch
- fullscreen -> floating 先发出一次 Activity finish，旧 fullscreen Surface 释放后才允许 Browser Home 重新组合并 attach
- config change、提前到达的新 Surface、过期 token/generation、close 和异常 Activity 退出均由同一 reducer 判定
- `MpvPlayerEngine.attachSurface()` 只连接空闲 native surface；detach 仅由 `PlayerSession` 状态机调用
- 通过纯逻辑 lease 测试、播放器定向测试、Kotlin 编译、formal readiness、`git diff --check` 和独立 Debug APK 构建

本地状态：[DONE]。`PlayerPolicyTest 12/12` 与 `PlayerSurfaceLeasePolicyTest 8/8` 共 `20/20` 通过；
Kotlin 编译、formal readiness、`git diff --check`、Debug 构建和
`verifyDebugPlayerRuntimePackaging` 均通过。里程碑 APK 时间为
`2026-07-28 17:57:39 +08:00`，大小 `468746121` 字节，SHA-256
`08A443EAB2ED4FE1F2ACE99E5107AF791EB064EF0C82D53EAA2C413855764BAE`；包名/版本、Android Debug v2
与 16 KB ZIP 对齐通过。真机状态保持 `verification_pending`。

### 里程碑 3：清理、文档与终局门禁

- 删除 expanded overlay 旧符号、测试、文档契约和未使用命名
- 更新 `CONTEXT.md`、`README.md`、正式架构文档、阶段 1、阶段 11 和本 index
- 静态确认无完整浏览器 overlay、无第二 WebView/session/player owner、无 `TextureView`、无软件层和无转挂媒体重载
- 重新执行定向测试、Kotlin 编译、formal readiness、`git diff --check`、最终 Debug 构建和 APK 元数据/签名/16 KB 对齐审计

本地状态：[DONE]。浏览器与播放器综合 JVM `66/66`、Kotlin 编译、formal readiness、
静态反向检查、`git diff --check`、Debug 构建和 `verifyDebugPlayerRuntimePackaging` 均通过。
最终 APK 时间为 `2026-07-28 18:15:33 +08:00`，大小 `468746121` 字节，SHA-256
`689A09C1DF4E23608A4E9E07A7B0E95645F9D5914E3CFB29BA0DFD1A34C2DBA0`；`com.kiyori / 45 / 0.1.0 /
min 26 / target 34`、Android Debug v2 与 16 KB ZIP 对齐通过。未执行安装或设备操作，目标 vivo
Android 16 的同页崩溃和交接现场验收仍为 `verification_pending`。

三个里程碑均不授权提交、推送、安装、ADB、MuMu 或 Release。最终状态保持 `verification_pending`，
直到用户在 vivo Android 16 上完成同一网页、同一视频的人工与 AI 共用浏览器以及悬浮/全屏转场复测。

## 2026-07-28 首轮真机 presentation 修正

首轮设备日志暴露 Browser Home 显式 release 与 Compose dispose 重复执行同一 presentation 释放：
第一次已把 WebView 转到 1×1 background anchor，第二次却再次要求它处于 detached 状态，因而触发
`Active WebView must be detached before browser presentation transfer`。

修正后的 presentation 使用一次性 lease；host 将重复当前 owner 请求解析为 no-op，并把
`APP_SHELL <-> BACKGROUND_ANCHOR` 实现为 detach、确认 null parent、移除旧 ViewRoot、等待渲染帧、
连接同一 WebView 的显式事务。Browser Home 活跃时不再保留空 anchor，窗口总览入口也不再提前制造
后台挂载。现有 WebSession、活动 WebView、网页历史和 AI `browser_*` 协议保持不变。

本地状态：[DONE]。相关 JVM 测试 `51/51`、Kotlin 编译、formal readiness、静态反向检查、
`git diff --check`、Debug 构建和 `verifyDebugPlayerRuntimePackaging` 均通过。最终 APK 时间
`2026-07-28 19:01:32 +08:00`，大小 `455956807` 字节，SHA-256
`8DD13C5D3AA81AEAF3102A341FAF485233FF50F1D14BC690C5A608FA3C96ABA6`；包名/版本、
Android Debug v2 与 16 KB ZIP 对齐通过。

同期 native `fdsan` 栈没有 Kiyori 或 mpv 业务帧，本地证据不能证明它已经根治。设备状态继续为
`verification_pending`，需要在原 vivo Android 16、同一网页和视频上复测浏览器退出、AI 往返、
indicator 恢复及 floating/fullscreen 转场。

## 2026-07-28 播放入口必现闪退纠正

`2026-07-28 19:18:21 +08:00` 的新 tombstone 证明崩溃不依赖 Browser presentation 退出。
源码复核确认所有播放入口此前共用一条错误启动序列：在 `MPVLib.init()` 前 attach Surface 并启用
`force-window`。该顺序与实际打包 mpvlibAndroid `168e0a5e` 及 legacy Kiyori 均相反。

当前实现先创建并初始化唯一 mpv core；有效 Surface 到达后由现有 lease 执行 native attach，随后才
消费 pending `loadfile`。Surface role、token、generation、identity、双向 transfer phase 和一次性
Activity request 均保留，不重建 player、WebView 或媒体 request。

本地状态：[DONE]。播放器资源门禁 `6/6`、播放器 JVM `20/20`、Kotlin 编译、formal readiness、
静态反向检查、`git diff --check`、Debug 构建和 `verifyDebugPlayerRuntimePackaging` 均通过。
APK 时间 `2026-07-28 19:39:17 +08:00`，大小 `455956807` 字节，SHA-256
`91634B63C7D5D6EDC5FF20FBBE76663F7850D8A446D52874B556353E1174FB9E`；包名/版本、
Android Debug v2 和 16 KB ZIP 对齐通过。原 vivo Android 16 复测前仍为
`verification_pending`。

## 2026-08-03 页面源码工作台

浏览器菜单第 3 行第 3 项保留现有蓝色源码图标和“查看源码”名称，旧只读源码子抽屉已经由浏览器
宿主内全屏原生源码工作台替换。工作台读取活动 WebSession 的实时 DOM，保留 doctype、过滤 Kiyori
文本选择临时节点，并把基线、编辑缓冲区、session 与 Document token 绑定。现有
`NativeCodeEditor` 提供 HTML 高亮、行号、补全、查找替换、撤销重做、格式化和输入法符号栏；
页面源码默认使用横向浏览，并可切换不修改源码字符的视觉软换行；两种模式
和模式切换均从源码左上角开始。紧凑工具条提供准确历史状态、
复制、跳转行与行列/选区信息，超长行提示显示数量和最长字符数；顶栏及底部动作区分别遵守状态栏
和导航栏 Insets。

应用源码必须经用户确认，并只允许写入捕获时的同一 session 与 Document。运行时使用
`document.open/write/close` 重建该页面，随后刷新同一 Browser Runtime 的 userscript 状态、
下载、文本选择和媒体观察助手；不创建新 WebView、历史项、网络源码仓库或持久网页副本。
`browser_page_source` 为 AI 提供 `live/editor` 两种显式读取范围，大源码进入既有浏览器临时输出
目录；人工工作台的应用确认不交给 AI 静默执行。完整 UI、状态、AI 与验收合同见
[`07_browser_menu_capabilities.md`](07_browser_menu_capabilities.md)。

本地实现已完成：定向 `22/22`、完整 Debug JVM `853/853`、Kotlin 编译、formal readiness、
七语种资源、ARCH041 契约测试和 `git diff --check` 通过；Debug APK 的 V2 签名、16 KB 对齐、
单 launcher 和 Player runtime packaging 已重新核验。APK 为 `471581414` 字节，SHA-256
`F2D7683FE6EE114B7171F635B58A0FB24EECF32DB1B0E445C6C2D4B5547FA97E`。完整架构门禁仍受
当前 HEAD 既有 ARCH046 userscript 导出路径消费者快照漂移影响。状态栏、输入法、复杂页面脚本重建、
刷新恢复、跨标签保护和 AI 协作仍需目标设备验收。

## 2026-08-20 页面源码工作台交互与长源码性能增量

状态：`LOCAL DONE / TARGET DEVICE VERIFICATION PENDING`。

本增量保持上述唯一源码工作台和编辑器 owner，完成默认横向浏览、两种模式左上角初始化、
查找栏“上一个”、替换游标修复，以及横向长行 checkpoint 和缩放期间布局延迟重建方案。
定向回归 `25/25` 覆盖查找循环/替换长度、模式起点、长行 checkpoint、Tab 和宽字符映射；
完整 Debug JVM 为 `247 suites / 1458 tests` 且零失败，Kotlin 编译、formal readiness、
architecture `phase=m03`、七语种 XML 和 `git diff --check` 通过。规定的 Debug 构建为
`232` tasks，APK 为 `472652738` bytes，SHA-256
`563E98259762B2C6F152EF02C075FEDBACB58018168289FCABD98FBB61F517CE`；包身份、唯一
launcher、Android Debug v2 单 signer、16 KB ZIP 对齐和 `52` 个 ELF64/AArch64 的
`PT_LOAD >= 0x4000` 审计通过。真机视觉、双指缩放帧率、超长网页实际触摸/输入法和应用源码
后的复杂脚本行为不由本地自动证据替代。

## 完成定义

2026-10-01 播放器轻提示与听视频增量本地实现完成、设备待验证，详见
[播放器体验](22_video_player_experience.md)。基线 `main@0b1e213e`；范围包括手势提示即时清除、
本地文件缓存投影、悬浮窗紧凑布局及复用音乐歌曲页的听视频。保持唯一 PlayerSession/mpv、
原浏览器和下载所有者。先验证状态与布局，再串行构建 Debug、审计候选提交并推送 main；
设备手势、后台音频及字幕同步保留现场验收。回滚以本增量提交为单位，不修改既有数据格式。

同日反馈修正以 `main@cb734ca68` 为基线：恢复音量/亮度长条和完整单行百分比，
听视频根返回直接露出来源页，主动返回视频成功后收起音乐宿主，防止旧音乐 Intent 重放。
实际 Compose 三档字体测量/渲染和导航回归 29 项通过；清理前轮播放器入口跨层引用并同步
已审阅的 AIDL、主题消费者和 Activity 保护快照。最终构建及 Git 证据见播放器专项；设备仍待验证。

- 十一个里程碑均有源码、文档、自动检查和 Debug APK 证据；提交、推送和远端 SHA 仅在另行授权时属于完成证据
- 所有已展示入口都有真实实现；仍受硬依赖限制的入口不伪造成功状态
- 人工和 AI 在普通与无痕窗口中共享唯一 Browser Runtime，并能从工具结果确认窗口 Profile
- 视频 `ACTION_VIEW` 不再进入 AI 附件链路
- 浏览器到播放器的全屏、悬浮、返回转场不刷新、重载或修改当前网页
- 用户醒来后只需安装最后一个 Debug APK，按真机清单完成现场验收
