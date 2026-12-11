# 图片生成 Nightmare 内置合同

## 入口与所有权

“图片生成”沿用 `toolbox.anima_local_generation` / `native.anima_local_generation`，替换原工作台。
工具箱直接启动同 APK 非导出的 `com.abrah.nightmare.MainActivity`；旧 Compose 路由与设置入口通过
Activity Result 交接并返回原来源。Android 12 以下入口说明系统门槛，宿主最低安装版本仍为 API26。
启动 Intent 显式禁用 Activity 侧滑，与工具箱其他直接进入的工作区保持一致。
宿主包名与自有版本不改变，原版 BuildConfig 版本仅供其内部协议和诊断。

`:nightmare` 模块保留固定来源的业务视图模型、执行器和存储；界面由宿主统一呈现，不把原工作流转换为旧
Kiyori Anima 请求。宿主在 `:nightmare` 应用初始化时只建立必要上下文和纯 UI 适配，不启动主进程
数据库、AI、代理核心或播放器。该进程不继承宿主网络代理单例；`NightmareProxyBridge`
通过主进程的非导出代理桥查询下载、应用服务和 AI 请求路由，不创建第二个 Mihomo。
镜像设置仍由图片生成的 `Prefs` 决定下载地址，网络链路遵循宿主路由，本地回环连接直达；
实际设备网络与目标服务连通性仍单独验收。同 UID 的独立进程不构成权限沙箱。

## 来源与兼容变换

`libraries/nightmare/upstream.json` 固定源码提交、原文件集合/摘要、Foxlet 提交与 native 制品。
`upstream/` 和 `foxlet/` 是只读来源，原测试也保留。`tools/nightmare_mobile/integration.py`
审计后生成 `build/android/nightmare/generated/`；兼容和 UI 修改不回写来源快照。

## 宿主外观与首帧

`ui_adaptation.py` 在来源审计后执行唯一锚点变换，Gradle 单独跟踪脚本输入。
`ImageGenerationChrome` 由 Application 隔离进程入口安装：主题复用 Kiyori 颜色、字体、
形状和系统栏；主进程根主题通过 Intent 交接外观快照，隔离进程不打开宿主 DataStore。
外观在每次打开时重新交接，不是跨进程第二份可写偏好。模型和工作流状态始终归生成 ViewModel。

AI 与图片生成侧抽屉共用 `KiyoriModalSideDrawer`、导航行、快捷操作、标题与 footer。
底部面板共用浏览器的 `KiyoriModalBottomDrawer`，同窗 overlay 将侧导航放在面板之上；
Back、关闭按钮、遮罩和拖动由同一底抽屉动画 owner 处理，隐藏完成后卸载业务内容。
菜单和对话框继承同一 Material token，按钮采用紧凑视觉并保留 Material 最小触摸区域。
移除产品字标、上游版本展示和赞助/推广入口；来源、许可和真实存储路径继续保留。

模型、工作流、作品和设置是独立全屏管理页；前三者与首页使用同一 `ImageGenerationChrome.TopBar`，设置使用 `KiyoriSettingsWorkspacePage`。同一 Activity
内的全屏窗口隔离焦点与返回，保留底下画布的组合身份，不创建第二份 ViewModel。设置使用分组首页，
分类详情复用原选项与回调；顶栏返回和系统返回先退出分类。侧导航优先于其下页面消费返回。
原模型/工作流间的大型切换卡片退出，三个入口通过侧栏独立进入。
管理页标题不参与列表嵌套滚动；模型与工作流的原导入动作直接传给顶栏插槽，作品不增加导入入口。
三个管理页的左侧菜单打开当前窗口内同一侧抽屉，系统返回先收起抽屉再关闭管理页。
快捷项下方的单行“图片生成”调用 `openImageGenerationHome`，仅关闭管理目的地/设备层并回到原工作台；
`currentView` 消费原 ViewModel 目的地投影选中态，不新增导航状态所有者。
原 Activity 继续持有导入 launcher，正文只处理列表布局；中文导航统一为“模型 / 工作流 / 作品”。
模型管理页在列表外固定搜索、用途、系列三行，搜索也覆盖系列与工具分类；错误和导入进度位于筛选区下方。
工作台第二行的模型按钮只展开锚定菜单，消费原 ViewModel 的安装快照；选中标记按当前图的模型键投影，
不在组合中扫描磁盘。快捷切换拒绝未安装/运行中状态，调用原 retarget 逻辑，不打开或替换工作流。
作品预览使用独立 edge-to-edge 黑色窗口与浅色系统图标，内容安全区仍归原作品控件；退出不修改下层窗口。

侧栏徽标来自原 owner 的安装列表、保存流程和保留作品列表。首次打开异步读取后两者，未知时显示省略号；
同一 owner 的修订号阻止延迟 IO 快照覆盖保存/删除后已刷新的状态，不增加第二个数据源。
已保存工作流可长按打开 AI 快捷项同款底抽屉，提供打开、改名、置顶/底、前/后移及确认删除。
顺序由 `WorkflowStore` 消费 `.kiyori-workflow-order` UTF-8 旁车，原图 JSON、保存时间与导入导出协议不变；
未排序时仍按原保存时间，新项目追加到自定顺序后。旁车同目录原子替换，写入失败可见；改名失败回滚文件名，
删除失败不清除草稿和当前名称。原名/新名更新由原 ViewModel 完成，当前画布及已有作品不因删除保存文件被丢弃。
没有自定顺序时，重命名和删除不创建旁车，草稿复用 `WorkflowStore` 也不会因此增加同步排序写盘。
设备抽屉替代原能力弹窗与视图帮助弹窗；保留 NPU 实测/估算和兼容性解释，额外公开系统统计仅在
组合存活且 lifecycle STARTED 时每两秒读取。系统内存与当前 UI 进程 PSS/Java/native 堆分别标明，
不将进程 PSS 当作独立后端总占用，不将电池温度当作 CPU 温度；系统缺失读数明确标为不可用。

Activity 先显示宿主准备页，原模型目录/偏好初始化按既有依赖顺序在 IO 线程执行，
完成后才建立 NODE_TYPES / ViewModel 和画布。失败显示重试，取消不提交就绪状态。
启动窗口使用明亮背景，避免原暗色启动窗在 Kiyori 亮色页面之间造成黑屏。

崩溃恢复读取系统保留的完整退出历史后，仅匹配 `${applicationId}:nightmare` 的记录；
同 APK 主进程、阅读器、网页打包等历史退出不得触发图片生成的异常弹窗，也不能消耗其已报告时间戳。
图片生成自身的 Java/native/ANR 继续报告一次；低内存回收或信号退出仍需未完成任务证据。
系统描述与可用堆栈继续保留，常见原因使用本地化说明，不重复拼接通用 `crash` 描述。

设置分类按稳定身份保存选择；可选分类增减不使其他分类错位，当前分类消失时返回设置首页。
每个分类分别保存滚动位置和可保存草稿；返回分类列表不会提交尚未保存的自定义下载源。
独立语言适用于 Android 12+，只修改原命名空间内的 `NightmareLocales`，不改变宿主或其他工具。
默认视图和语言使用整行单选语义，设置正文限制可读宽度，长说明随字号换行。

模型自定义下载源经完整 HTTP(S) URL 校验后明确保存，允许路径前缀，拒绝用户凭据、查询、
片段、缺失主机和无效端口；保留路径转义字节，不改写模型地址的含义。字段失焦和返回不触发保存，
预设源选择不会被旧草稿覆盖；页面分别显示当前生效地址与未保存提示。
仍由 `Prefs` 持久化、原下载器执行替换，新地址从后续下载生效，不重启或重提当前下载。
模型用途入口包含所有工具类模型；查询和子筛选变化重置列表位置，Anima 两个运行时分组共同判断空结果。
临时文件扫描在 IO 执行，异常恢复按钮并显示失败，不把未扫描成功当作可清理或已清理。

## 隔离与兼容不变量

- Kotlin 包名与 JNI 类名保留原值；原版资源名与引用增加 `nightmare_`，避免宿主资源合并覆盖。
- 原生执行文件改名 `libnightmare_diffusion_core.so`，原协议不变；nmjs、nmqnn 和 Foxlet 保持原 JNI。
- Activity、三个服务运行于 `:nightmare`。原开发 Harness/OpService 保留 DUMP 权限要求，普通入口非导出。
- 分享 Provider 使用专属类与 `${applicationId}.nightmare.share`，只开放专属分享缓存。
- 同 UID 的通知也共享身份；4 个原通知 channel 增加 `nightmare.`，通知 ID 使用
  `0x4E4D0001` 至 `0x4E4D0004`，避免覆盖或取消宿主通知。工具名称按用户要求显示“图片生成”。
- `NightmareContext` 将 files/cache/noBackup/codeCache/externalFiles/externalCache 加入 `nightmare/`，
  `getDir` 与 SharedPreferences 增加前缀；Application、Activity、服务使用一致上下文。原 schema 不改。
- 原语言卡片改接 `NightmareLocales`：保留语言选项与重建行为，使用专属偏好和资源配置；
  不调用同 APK 全局 LocaleManager，不改变宿主语言。语言资源缓存随基础配置、语言、字体与方向失效。
- AndroidX/Compose/ONNX 采用宿主既有解析版本；需要实际渲染和数值对照，不能推导为零差异。

原生库来自官方 `v1.6.293` APK，UI 源为 `1.6.294`；官方差异中未变更 production native。
核心引擎、Foxlet 与 DSP/canary 共 11 个条目逐字节核验。官方 nmjs/nmqnn 只有 4KB 对齐，
改由原版源码、原 CMake、固定 QuickJS v0.16.2 和 QAIRT2.49 头文件用宿主 NDK 重建为 16KB，
核验全部 17 个原 JNI 导出、ELF 对齐和 C++ 闭合。输入摘要见 `tools/nightmare_mobile/native-inputs.json`。
核心引擎仍未从源码重建，需要补齐 backend 等输入。DiT 引擎、QAIRT 和模型权重保留原版按需安装行为，不用宿主库静默替代。

## 生图诊断与模型规格

`GenerationLogStore` 是原执行 owner 的诊断旁车，不持有生成任务状态。适配脚本在
`HarnessViewModel.say`、`runLog` 每次赋值和 `BackendProcess.say` 缓冲截断前记录事件；
`HarnessOps.runRolled` 在尺寸派生、空输入裁决及随机种子解析后记录真实执行图。
原工作流、模型格式、请求画布与推理算法不改变。诊断采集失败可见，不能阻止执行器释放 busy/锁。

每次接受的操作单独保存 UTF-8 JSONL，设备/版本、模型规格、草稿、执行图、节点/进度、耗时、
应用/后端输出和成功/失败/取消终态按同一 IO 队列排序；时间是事件入队时的设备墙钟并含时区，
原生成耗时继续使用 monotonic clock。目录为隔离上下文的 `noBackupFilesDir/generation-logs`，
不自动外发、不参与备份、不按行数截断；不补录更新前已丢弃的日志。进程退出可能缺少终态，
损坏行显式投影为记录错误，不能被当成成功或完整记录。此旁车不采集系统全量 Logcat/native tombstone。

`GenerationLogRedactor` 在落盘前处理常见凭据，导出再次处理；提示词与普通工作流参数保留，
页面提示用户检查后分享。日志使用 Article 图标，在原 `CanvasScreen` 顶栏下方投影内容面板，
共享首页顶栏并标记选中，日志可见时隐藏模型/视图/设备第二行；右上角作品动作退出，作品保留侧抽屉入口。
面板保留底下画布组合身份，通过 Material Surface 的兄弟命中隔离阻断触摸穿透并暂停画布视频刷新；
不能在父层 Final 阶段消费全部事件，否则会取消按钮、选择和滚动子手势。返回/再次点击日志收起面板，
侧抽屉打开时仍优先消费返回。从抽屉进入首页/管理页/设置或更换视图时关闭日志呈现，任务继续归原 owner。
三个视图共用同一日志源；搜索通过宿主 chrome 复用 `KiyoriSearchField`，保留 48dp 触摸空间。
任务、视图和筛选变化重置页内容及阅读位置；分页、实时追加保留稳定条目 key。长条目只折叠呈现，
单条复制保留完整正文与诊断上下文；复制全部和导出不受折叠、搜索或筛选影响。
长条目收起时重设可见锚点；复制等反馈按实测高度为正文和浮动定位按钮让位，避免遮住底部操作。
记录选择复用宿主可展开到顶部的三态底部抽屉，列表按实际视口滚动。单条删除与清空归档先确认，
操作与追加共用 IO 队列，禁止删除正在运行的记录；清空保留该记录，归档删除后及时切换选择，
不删除作品、模型或工作流。保存文档选择器尚未返回时禁用重复导出，快照绑定点击时所选任务。
搜索扫描所选任务全部内容，分页只限制当前 UI 条目。详情读盘随 STARTED 生命周期停止/恢复。
复制与文件导出在 IO 队列建立固定快照，不受 UI 搜索/分页影响；超出剪贴板容量明确提示文件导出。
Markdown/JSONL 保存走 SAF，分享通过既有 `.nightmare.share` Provider 与一次性读授权。

新写入跳过空白事件并清除终端控制码；旧记录读取采用相同投影，损坏行继续显式显示。
显式 ERROR/FATAL 与 WARNING/WARN 标记分别记录，告警不自动升级为任务失败。
“参数与环境”页可展开运行摘要，保留时间线的横屏阅读空间。摘要扫描所选任务全部事件，不受筛选/分页影响；
阶段耗时注明采样包括准备，后端超分中间尺寸与节点输出分开显示。
Markdown 以动态代码围栏保留参数/日志格式，避免工作流或提示词中的 Markdown 破坏结构。
原任务每 5 秒记录系统总/可用内存、低内存阈值与标记、界面进程 PSS、系统温控级别及省电状态，
任务结束先取消并等待采样协程退出，不随日志页关闭而停止后台任务诊断。PSS 明确不包含独立后端/DSP，
采样最低可用内存不能冒充精确峰值。后端启动仅记录六个允许的性能环境开关，不读取/导出环境全集与令牌。

作品网格固定四列、横纵间距 2dp，高度计算使用相同列数和间隔。作品预览手势在缩放绘制层外计算，
放大后的拖动保持屏幕位移 1:1；原分页、缩放范围与双击行为继续由同一 viewerZoom 持有。

`ModelPresentation` 只投影原 `ModelSpec` 和安装快照：可变 DiT 显示执行器的最大尺寸与“可变”，
固定尺寸保持自身事实，多尺寸注明数量；快捷菜单第二行追加实际占用 GiB。
`native` 仍是默认/上下文起点，不能被 UI 当成可变模型的能力上限，也不因显示修复改写画布。

## 旧数据与回滚

旧模型、作品、偏好和转换工具保持原路径，不自动迁移、删除或扫描接管。重用模型通过原版显式导入，
复用旧文件格式前应核对完整性与原版解析要求。已退出旧 UI、Coordinator/LAN/worker/LocalDream 执行链及其 APK 原生资产；
保留旧格式、模型传输和显式转换工具。共享 MNN/Rust JNI ABI 仍由宿主现有构建持有，不作为新工作台后端。旧格式依据见[旧合同](anima_local_generation.md)。

Anima Turbo 1.1 的新离线制作入口为 `tools/nightmare_mobile/package_anima.py`，输入由
`anima-model-inputs.json` 锁定；`--precision bf16` 叠加 `anima-bf16-model-inputs.json`，保留原始
BF16 `dit.safetensors` 并采用未量化 F16/F32 编码器。Q8 路线复用原版 GGUF 转换器，两者均经
生产导入器核验并打包自身编码器、VAE、分词器、参数与来源，不接回旧 flexible 执行档。
BF16 为 DiT 权重保存精度，实际算子计算类型由引擎决定。2048 是当前 DiT 执行上限，质量、内存、速度与
连续生成须逐项设备验收；具体契约与证据见[2048 模型制作专项](../../TODO/nightmare_mobile_integration/05_anima_2048_model.md)。

回滚按精确差异同步撤回模块、Application 进程接线和入口；不要把新 UI 接到旧后端。新旧数据各自
保留，不以覆盖恢复 UI。提交、推送、发布与设备操作均需当前授权。

## 验收边界

来源审计、兼容生成测试、原版 JVM 测试、完整 Debug APK 构建及打包审计分别提供证据。
真实 UI、下载、导入导出、分享、前后台、模型出图、视频、性能/热稳定与原版一致性必须现场验收。
当前状态只由[专项](../../TODO/nightmare_mobile_integration/index.md)维护；未完成项为 `verification_pending`。

保留原 CC BY-NC 4.0、NOTICE 与 Foxlet 许可证。公开合并分发的许可兼容尚未解决，进程与模块隔离
不能代替许可授权；本地技术准备不表示可以公开发布。
