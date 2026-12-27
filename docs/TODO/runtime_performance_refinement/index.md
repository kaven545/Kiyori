---
status: verification_pending
---

# 全页面运行性能优化

## 2026-12-27 普通本地文件的补丁原文校验

- 接续 R2 文件写入。W132 提供严格读取和暂存前后复核，W012 在普通本地补丁路径接入。
  G694 / F91-01、G699 / F91-06 的边界见[平台存储契约](../../doc-src/contracts/platform_storage.md#路径与备份)。
  保留文件管理器大小限制、展示读取、显式写入和其他后端原有路径。
- V91-01、V91-06、V91-10 与 W003 联验保持 `verification_pending`。本轮只做静态审阅，
  未运行测试、构建或文档检查。主机待运行 `TextOriginGuardTest`、`LocalStagedTextWriteTest`、
  `LocalTextDocumentTest`、`LocalConfirmedReplaceTest`、`ApplyFileOverwriteTest` 和
  `FileToolResponsePolicyTest`，核对坏编码、特殊格式、同长外改、取消与正常提交。
- 如发现误写，先停用受影响的条件写入，再撤回本轮接线。保留现场文件，不从过期原文自动恢复。

## 2026-12-21 工具密集型长回答与审计导出

起点 `57c0c2c24`，与[记忆专项](../memory_knowledge_refinement/index.md)同步。
按数百次工具调用、数千事件构造本地测试，分开检查聊天展示、审计读取与导出成本。
要求保留消息与审计完整性、交互和取消语义。回滚点为本轮起点，
持续发热、实际帧时间及真机导出耗时需现场复测。

### 处理与回归

- 聊天气泡和光标样式改为按块传递文本。后台拆分，增量提交受影响节点，修订或撤回使旧任务失效。
  静态回放在后台解析并缓存稳定节点，关闭旧流不得冲掉新流。自动朗读关闭时省去额外解析。
- 工具轨迹复用未变节点的协议头与配对结果，展开后每次显示 12 步，支持向前后翻页和跟随最新。
  导出长图按完整序列渲染。`ToolCallPairingResolverTest` 以 303 次调用、606 个调用和结果节点、
  超过 728479 个 UTF-16 单元验证配对和翻页。`RenderBatchCoordinatorTest` 覆盖尾帧、等长修订与取消。
- 审计在锁内固定截止点、锁外校验，按唯一正文复用结果，超预算内容流式验证。导出支持进度与发布前取消。
  `ConversationAuditMarkdownRendererTest` 以 3157 个合成事件验证去重与记录完整性。
  `ConversationAuditPayloadStreamingTest` 覆盖长度、内容和哈希不符，相关契约见[审计说明](../../doc-src/dev-core/AI_CONVERSATION_AUDIT.md)。
- 上述规模仅为本地构造样本，不能据此推断原始对话的温升、帧耗时或导出加速倍数。
  设备复核时，在同一台设备、相同电量区间和环境温度下，分别记录首开历史、连续追加、滚动与展开步骤、
  导出诊断和签名包的耗时、峰值内存、掉帧、热状态及取消后的残留文件。
  完整包仍保留一份校验过的原始载荷，需额外观察低内存设备。

## 2026-09-25 可靠性与全模块性能轮次

起点为干净 `main` / `1e214b428f6011cdc9685a061e9615ccee06cc81`，本轮实现与本地验证完成，
整体状态 `verification_pending`；真实服务、设备性能及历史 Lint 技术债尚未闭合。
本轮优先修复长思考中断和已有文件更新重名，再审计启动、AI、浏览器、播放器、文件管理、
文档、下载、设置和共享状态热路径。用户授权最终全部提交推送；不发布、不操作设备、不升级依赖。

| 阶段 | 计划与影响范围 | 验收与风险 |
| --- | --- | --- |
| R1 AI 请求 | 追踪 Provider、SSE、超时、思考终态和取消；补充长流与心跳回归 | 不重发未知提交、不伪造成功；真实 DeepSeek/中转单独验收 |
| R2 文件写入 | 核对 apply_file 提示、操作类型、存储后端和编辑事务，消除先删再写指引 | 已有内容在失败时受保护；创建、覆盖、冲突、空文件与取消回归 |
| R3 热路径 | 核对主要模块 IO、重复计算、快照、协程与生命周期，按源码证据修复 | 保持唯一 owner、布局和外部契约；算法验证不宣称设备提速 |
| R4 质量 | 九模块全量 Lint，核查历史 baseline，修复实际诊断；相关测试和 Debug APK | 不扩 baseline 或用 suppression 隐藏问题；构建串行 |
| R5 交付 | 文档与差异审查、精确暂存、候选提交检查、新鲜克隆、推送与 ref 核对 | 起点及分项提交可回退；保留设备与真实服务 verification_pending |

依赖既有工具链与固定 libraries/terminal gitlink。每阶段完成后记录实际证据；本节不覆盖下方历史结果。

### 当前发现与实现

- 用户补充的实际错误为 `AI_CHAT_INCOMPLETE: finish_reason=length`：属于输出额度或上下文
  限制，不是超时。当前 Flash/Pro 的未设置额度思考请求补全已核实上限；用户显式额度仍优先。
  生成截断按专用错误呈现，不伪造成功或执行残缺工具。终态同块 usage 先入账。
- Chat 思考空白分片被 `ifBlank` 丢弃会造成完整快照冲突；已保留空白并补长流回归。
- `apply_file` 的“先删后写”来自工具自身提示与错误指引，已新增明确 `overwrite`，保留创建
  冲突和局部编辑边界。普通 Android 非追加写入分阶段编码/同步/提交，失败保留原文件；diff
  在后台、写入前生成。不同存储后端的原子性不能混为一谈。
- SAF 文档路径误判为待新建子路径，且树内文档被误投影为根目录；已保留文档身份，查同名
  后更新，短内容用 `wt` 截断。补充 Android URI 回归；实际 DocumentsProvider 仍需设备验收。
- 浏览器持久化字段先去重再后台解码；资源 URL 规范化保留百分号转义与签名查询。播放器
  相同快照不重复 Binder 发布，换文件/回调/生命周期重置去重。文档阅读派生位置与无装箱状态减少无效订阅。
- 启动语言在首帧前的同步读取仍是当前初始化契约；没有为追求异步而先展示错误语言。
  文件缩略图既有 Coil 缓存和两项并发限制、浏览器唯一 WebView、下载 owner、Markdown 稳定节点复用不重复实现。
- 架构检查发现 `7da070f7d` 已交付语义色与导入消费者未同步快照：逐项核对历史差异后更新
  精确 hash/颜色/导入数量及对应夹具；没有放宽所有权检查。

### 本地验证进展

- 首轮根 `lintDebug`：24 errors、127 warnings、5 hints；原 baseline 过滤 905 errors、
  1965 warnings、123 hints。23 项新增错误为 Media3 opt-in，1 项为 Compose 资源读取，均已修复待重算。
- 首批定向回归通过；随后扩展 59 suites / 574 tests，failures/errors 0、skipped 1。
- 第一轮根 `testDebugUnitTest`：615 suites / 3908 tests，5 failures、0 errors、4 skipped。
  已定位专用错误类型断言、编码器尾部校验与两个历史 UI 源码断言；修复后必须重跑，不记为最终通过。
- Python 首轮 402 tests、2 failures、2 skipped；网络代理旧文案和架构 fixture 修复后，相关
  128 tests 通过；语义色 fixture 更新后相关 114 tests 通过。完整最终检查尚未收尾。
- WebChat `typecheck`、`test:toolpkg:types`、正式准备与文档结构检查通过；539 Markdown、零问题。
- 正在生成独立 `apps/android/build/lint-baseline-current.xml`，只允许删除旧 baseline 已失效交集，不吸收新诊断。
  固定依赖、ARM64 产品范围及同步 `commit()` 返回值相关提示需解释，不能为消提示改变正确行为。
- 设备帧时间、真实 DeepSeek/网关、SAF、Shizuku/Linux 文件后端与播放触控维持 `verification_pending`。

### 稳定源码回归

- 最终根 `testDebugUnitTest` 的 XML 汇总：617 suites / 3915 tests，failures/errors 0、skipped 4。
  跳过项是实际办公 runtime 输入、Bilibili live 样本、libraries/terminal 真实 Bash PTY 与 Shell 环境。
- Python 全量 402 tests 通过、skipped 2；Node 284 tests，268 passed、16 skipped、0 failed；
  办公引擎 pytest 287 passed。WebChat 和工具包类型检查通过。
- 架构检查与正式准备通过；文档结构 539 个文件、零问题。远端 fetch 后起点 `main` 与
  `origin/main` 为 0/0；libraries/terminal gitlink 保持 `bc4aeed3e791f0a6157496f3859f70357766f90f`。
- 整文件覆盖 diff 不再执行最短编辑搜索，直接生成完整替换块；一万行旧/新正文回归保留
  所有末行与计数。测试是算法与正确性证据，不是 Android 耗时测量。
- 确认无运行时引用后移除 3 张旧文件存储图标、2 组未用 plural；其历史图标清单保留原观察记录。
- 一次 Lint 生成在源码变动期间长期停留 PSI 注释遍历，已停止且未产出 baseline；随后冻结
  源码重新全量生成。最终 Lint、APK 与 Git 交付证据必须在完成后补齐。

### 最终制品与 Lint 交集

- 冻结源码的全量 JVM + 独立 Lint 清单生成 `BUILD SUCCESSFUL in 33m 54s`；完整清单 3076 条，
  交集 retained 2993、stale 4、current-only 83。仅删除失效记录并同步校验和，未扩大 baseline。
  最后修正其中 1 条缩进、1 条 URI KTX 提示。
- 根 `lintDebug :app:assembleDebug --continue --no-daemon --console=plain` 最终
  `BUILD SUCCESSFUL in 12m 39s`，覆盖九个 Android 模块。app 为 0 个未被 baseline 过滤的错误、
  81 warnings 和 1 baseline hint；7 个其它模块零诊断，libraries/terminal 16 warnings。
  baseline 仍过滤 905 errors、1965 warnings、123 hints，不能表述为全仓零错误/零警告。
- 剩余诊断：59 条固定依赖版本建议；18 条同步 `commit()` 的 KTX 建议（必须保留返回值
  检测）；3 条 `/sdcard` 历史输入兼容别名；1 条已明确只保留 Application Context 的文档单例。
  libraries/terminal 独立报告还保留 ARM64 产品范围导致的 ChromeOS ABI 提示。本轮未升级依赖或修改 libraries/terminal。
- `apps/android/build/outputs/apk/debug/app-debug.apk`：2026-09-25 22:10:01 +08:00，585653959 字节，
  SHA-256 `71A2238DFB17B5E8112E4F7B10D4322123F7C17066904C78FD910BA034C66F99`。
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36、compileSdk 37，仅 arm64-v8a。
  单 launcher、v2 签名与 16 KB ZIP 对齐通过；68 个库及 shell launcher 共 69 个 ELF 的
  AArch64 身份、PT_LOAD 至少 0x4000 通过，无重复库名或 libsudo.so。
- APK 未安装；上述结果不替代长思考真实服务、SAF/设备文件事务、播放与帧时间验收。

### 提交与后续验收

- 实现候选 `f8504a8334cd71f185ea850aebedd0c1e4aacabb`：84 个明确审阅路径，3 张已无消费者
  图标删除；无运行产物、私密配置或新增大文件。仓库卫生、本地化和 Markdown 链接候选检查
  均 0 errors / 0 warnings，新鲜克隆通过。最终证据通过后追加本节验证记录并按授权推送 main。
- 用户报告的 `finish_reason=length` 已定位与修复默认额度、诊断和计量；仍需使用原模型名称、
  原中转与显式 token 配置复测，服务端上下文或网关上限不能由客户端保证消除。
- 下一验收是相同 ARM64 设备、相同数据下的长对话、文件创建/覆盖失败、SAF、浏览器返回、
  视频暂停/换片和文档连续阅读；记录冷启动、帧时间与真实内容完整性。历史 2993 条 baseline
  需按领域继续消减，尤其 Compose 资源读取和翻译，不能用批量 suppression 清零。

## 2026-09-18 轮次背景

本轮从 `20f0ca30b07693934dbc589f84464d17c691e820` 的干净 `main` 开始，覆盖启动、
浏览器、AI 对话、文件管理、设置与共享导航。目标是消除可证实的重复 IO、主线程大集合计算、
平方级选择处理和无效重组；设备帧时间与冷启动耗时必须另行实测，不承诺绝对无卡顿。

## 调查与实施方案

| 阶段 | 源码发现 | 实施方案 | 验收 |
| --- | --- | --- | --- |
| P1 大目录 | `FileManagerViewModel` 完成后台枚举后仍在 Main 过滤、装饰和建立全量选择索引；排序重新枚举 | 后台生成可取消的完整展示投影，按窗格和请求代际发布；排序复用目录快照 | 大目录、快速筛选、排序期间加载、导航与交换竞态回归 |
| P1 大量选择 | 区间合并与菜单全选为嵌套查找，选择少量文件也建立全量字典 | 名称集合线性合并，空选择直接退出对账；展示统计随投影计算 | 万级条目选择与身份正确性 |
| P1 大小刷新 | 每个可见文件夹更新都复制并过滤全部目录 | 合并一次可见批次，未变元数据不重复发布 | 缓存、跨栏、取消、失效与刷新回归 |
| P2 AI 渲染 | Markdown 每次批量刷新重新构造所有稳定节点，再比较是否相等 | 内容修订号与节点自身缓存，复用未变子树；等长修改仍使缓存失效 | 内容、结构、截断、等长替换与对象复用 |
| P2 设置 | 折叠标题每像素读取滚动进度并使列表容器重组 | 把高频状态读取限制在标题组合作用域 | 标题几何测试及构建；设备滚动待验收 |
| P2 启动 | 首帧后后台职责检查使用两次 `runBlocking` 读取偏好 | 应用协程挂起读取，保持前台服务启用条件与错误可见性 | 源码线程边界与启动回归 |
| P2 浏览器 | 历史检索随输入在组合中完整筛选排序 | 可取消后台投影，范围变化不复用旧选择目标 | 搜索排序回归与构建 |
| P3 交付 | 性能优化会影响时序和取消边界 | 相关 JVM 回归、正式检查、文档检查、串行 Debug 构建、候选树审计后提交推送 | 本地与远端 SHA 一致；APK 元数据和哈希 |

## 约束与风险

- 复用 Shell、WebSession、文件 ViewModel、标准文件工具、Markdown 解析器与偏好所有者。
- 不改变页面布局、文件操作事务、持久格式或外部协议；不升级依赖、不增设回退路径。
- 小目录保持即时交互；大目录计算可异步，但旧结果不得覆盖新目录、新筛选或交换后的栏位。
- 文件操作授权和对象身份不能因后台投影变弱；取消只停止读取，不伪装成成功。
- 不使用设备、模拟器或安装权限；真实网络、SAF、深层目录和触控性能保持 `verification_pending`。
- 按阶段验证，Git 起点可追溯；每项优化可独立回退，不包含无关用户文件或子模块变化。

## 验证记录

### 2026-09-18 实施与审查

- P1/P2 已实施。补充发现并修复：分类首页提前枚举隐藏双栏、批量进度反复复制已完成结果、
  Compose `key()` 对大列表执行内容哈希、后台大小更新不必要地切换加载态，以及历史空结果加载完毕后的选择对账。
- 新增 `FileManagerDirectoryProjection` 复用快照并提供名称索引；自然排序与隐藏/筛选/选择计数一次生成。
  删除旧的独立可见列表投影，相关行为测试改为验证实际运行路径。
- 本地工具的修改时间提示使用 `@Transient`，已有 JSON 与文本协议保留；测试验证提示不会序列化。
- `SmartString` 修订号和节点自身稳定缓存保留等长替换、子节点重排/移除及旧快照不可变语义。
- Application 哈希变更已逐项复核：仅异步偏好检查、挂起函数与取消传播、相应日志语义；
  同步 `m03-application-normalized-sha256.txt`，未放宽架构规则或导入允许清单。
- 正式契约见[运行性能与展示快照](../../doc-src/architecture/runtime_performance.md)，并同步文件管理、浏览器和产品壳契约。
  根 README、持久数据、依赖、Manifest、libraries/terminal gitlink 均未改动。

### 验证与交付

- 定向 JVM 首轮通过：38 个 suite、302 项、零失败。
- 全量 JVM 首轮 3164 项中仅旧源码构造字符串断言失败；已与按需启动行为契约同步。
  后续全量 521 个 suite、3165 项通过，唯一跳过项是未提供显式真实媒体输入的 `BilibiliMediaLiveTest`。
- 最终树增加大快照身份键回归后，运行
  `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --no-parallel --console=plain`：
  `BUILD SUCCESSFUL`，522 个 suite、3166 项，失败/错误 0、跳过 1；Debug APK 已生成。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-18 00:58:38 +08:00，483196541 字节，
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；v2 签名验证与 16 KB ZIP 对齐检查通过。
  SHA-256：`C37AE505FE0175295D7FADB64735AE02FE894842AE0470034913BDBF40B94B75`。
- 正式准备、完整 39 项架构检查与文档检查通过；文档检查覆盖 529 个 Markdown，零问题。
- `git fetch origin --prune` 后，本地起点与 `origin/main` 分歧为 `0/0`；子模块工作树干净。
- 设备帧时间、真实启动速度、文件系统吞吐、网络/SAF 与用户触控体验：`verification_pending`。

### 交付边界

本轮本地实现、自动回归与 APK 已完成，按用户授权提交推送 `main`。候选提交与新鲜克隆、
远端 ref 对账记录在实际交付输出中；工作日志和 APK 不进入 Git。没有安装、操作设备或更改远端 CI 设置。
