# 本地图片生成运行合同

> 2026-11-12 起，工具箱现有“图片生成”入口改由固定 Nightmare Mobile 内置模块接管，
> 当前合同见 [Nightmare 内置合同](nightmare_mobile.md)，进度见[替换专项](../../TODO/nightmare_mobile_integration/index.md)。
> 下文保留旧工作台、模型/作品格式及转换运行时的兼容依据，不表示旧 UI 仍作为工具入口。

本文定义 Android 本地图片生成工作台、Anima 与 Local Dream 引擎、目录模型和兼容安装包的所有权。阶段结果与待验收项见
[专项计划](../../TODO/anima_local_generation/index.md)，工具入口见
[转换工具链](../../../tools/anima/README.md)。组件实现不等同于完整产品交付。

## 多模型工作台

工具名称为“本地图片生成”，原 `anima_local_generation` 工具 ID、路由、设置来源返回继续稳定。
`LocalImageGenerationScreen` 提供生图、历史、模型、日志、设置五个底栏入口。
`LocalImageBottomBar` 对照哔哩哔哩的50dp内容行、22dp图标、11sp标签及16dp横边距，
使用Material颜色、Tab语义与选中色；文字按真实字体高度测量，系统导航安全区只消费一次。
单一 `LocalImageTab` 持有导航，模型草稿由 SaveableStateHolder 保留；Harem 详情仍委托原页面。
设置复用软件设置的主题与分组导航，详情仍委托原保存/资源/诊断 owner。作品查看复用文件管理的 OriginalImagePager 与区域解码，翻页保持视口生命周期，参数异步读取不重建 Dialog；导出、分享、删除、复用仍归原作品 owner。生成入口仍经原 Coordinator，
不新增并行任务 owner。当前只在 Android 15+ 开启生成。

| 执行档 | 模型格式 | 设备边界 | 画布与输入 |
| --- | --- | --- | --- |
| Harem / Neuron | 现有固定 Harem 目录 | MT6991、Neuron 8，旧设备校验不放宽 | 五个既有约 1MP 编译桶、文生图、固定 CFG=1 |
| MNN CPU / OpenCL | SD1.5、SDXL 完整 MNN 包 | Arm64 Android，OpenCL 还依赖厂商驱动 | SD1.5 可变 8 倍数；SDXL 固定 1024；带 encoder 可图生图/蒙版 |
| QNN HTP | SD1.5、SDXL、Anima 完整 QNN 包 | 明确芯片白名单，另要求模型编译目标与设备匹配 | SD1.5 使用 512 或包内 patch；其余固定包为 1024；Anima 全局模型按清单的真实编译尺寸执行，固定包带 encoder 可比例区域生成及图生图/蒙版 |
| DiT / Hexagon | Z-Image、Klein、Qwen Image 2.1、Krea 2 Turbo | SM8750 / SM8850 / SM8950 / SM8975，固定运行时含对应 DSP 组件 | 128 倍数画布；Klein/Qwen 参考图编辑，Z-Image 图生图/蒙版；Krea 仅文生图 |

SM8850 是骁龙 8 Elite Gen 5 执行档，运行时包含 v81；矩阵表示已接线和前置校验，
不表示当前 APK 已通过全部设备、模型或驱动现场验收。未知芯片不按数字大小自动放行。
CPU/OpenCL 由用户选择；失败不自动切换后端，不更换模型或变换请求尺寸。
Harem 模型不能作为 QNN 包导入，单个原始 safetensors 也不等于完整可运行模型。

### 模型、请求与持久化

`LocalImageLibrary` 为主进程模型目录投影；非导出的 `LocalImageImportService` 维持用户发起的下载或导入的
前台传输。`LocalImageModelStore` 在临时目录解包、逐文件计算摘要、验证必需文件后原子发布。
拒绝越界路径、链接、重复文件名、脚本/动态库和过量内容；取消不改变已安装模型。
生成前重新逐文件校验 SHA-256；跨进程文件锁覆盖校验、执行与退出，管理侧无法删除在用模型。
删除前验证整个缓存子树不含链接，不按扩展名批量删除其他目录。

包内可选 `config.json` 的 `default_prompt`、`default_negative_prompt`、`default_steps`、`default_cfg`、
`default_scheduler` 由 `LocalImageModelDefaults` 在导入时读取并保存到本地清单；旧清单缺该字段时
保持原格式默认值，不在普通读取中重新解释旧辅助文件或改写既有清单。
步数舍入并限制1–50、CFG限制1–30，非数值字段和未知采样器不成为默认值；已有草稿和显式预设优先。
配置文件同样受逐文件摘要、路径和大小核验。统一Anima始终使用其实际支持的Euler。
Anima新草稿统一默认6步；历史和显式预设保留具体步数。目录多文件包的代码默认值取自固定Local Dream源码，
导入时持久化至同一模型清单：Klein4步、Qwen基础20步，其余DiT8步，CFG1、Euler。

### 在线模型目录与多文件安装

`assets/local_image_catalog.json` 与原有Anima条目组成37项固定目录：5套SD1.5 MNN、20套SD1.5 QNN、
6套SDXL QNN、5套DiT及1套Anima。资源来源为作者的真实仓库、固定40位revision、字节数与SHA-256；
ZIP目录已以HTTP Range读取中心目录核验，完整下载后仍再次检查摘要与文件集合，不跟随main自动变更。
目录参考Local Dream `770edfca979306471d37cb72e2ff1727534bf5ac`，执行引擎固定版本不变。
SD1.5 QNN目录采用作者8gen2档，8gen1设备不得下载该档；其他SoC仍受既有格式和模型目标校验约束。

大型DiT采用上游多文件包布局，每个资源分别断点续传、检查长度和摘要。校验缓存通过后，
`LocalImageModelStore.importFilesWithId` 在持有同一模型锁时复制并再次核验文件，复用与ZIP相同的临时目录、
必需文件核验、清单写入和原子发布事务；全部成功后才可见。取消、错误及进程结束保留可验证断点，
不在后台自动换源或重启。小于等于16MiB的多文件资源可接受完整200响应，续传先逐字节核对已有前缀；
大权重和ZIP仍要求精确206。所有响应仍检查长度、HTTPS、编码和最终完整摘要。
下载源由用户显式选择，共用应用下载网络模块；不把权重打进APK。
传输目录仅在首次使用时创建，空间预检覆盖下载和安装副本。单个模型清理只作用于自身固定缓存文件。

### 性能策略与观测

`LocalImageWorkspaceStore` 是性能偏好的唯一持久化入口；UI在提交时应用 `LocalImagePerformance`，
请求快照连同历史记录保存生效配置，worker启动前重新检查实际可用内存。
SDXL与Anima分别默认低内存，关闭中间预览；不以更少步数、变换尺寸或精度替代执行优化。
大内存与DiT加速均允许12GB设备主动选择，不按标称物理容量禁用。大内存覆盖低内存开关；
旧固定图在本次任务内保持模型，统一Anima仅在去噪阶段保留图，进入VAE前释放。
任务结束仍释放原生进程，不在页面空闲时预载全部权重。

统一Anima低内存关闭后，`PhaseGraphCache` 保留31个重复辅助context，源二进制预算384MiB；
单开DiT加速对通用Anima选择 `bounded`，覆盖其低内存设置，保留部分主图及辅助图。
预算为 `min(4GiB, (MemAvailable - 1GiB) / 2)`；第一步按预算和实际余量确定固定常驻集合，
其余图按需加载，不在后续步骤反复尝试改变集合。大内存模式选择 `adaptive`，源文件预算上限4GiB；
每个新采样步允许此前未准入的图重新检查实际余量并加入缓存，已常驻图不驱逐。两者同时开启以adaptive为准，
共用一份缓存；每次新增仍保留1GiB加当前二进制两倍的余量。文本及VAE图不缓存，不采用顺序扫描会抖动的LRU。
缓存预算不是实际RAM/DSP总占用：辅助及有界档开始前至少2GiB可用，每次新增context仍检查
1GiB系统余量及当前二进制的两倍余量。选中的图加载失败仍中止，不吞错或重启生成。
旧请求的显式 `denoise` 整组策略保持7GiB准入；固定模型与普通DiT整组常驻需6GiB。
引用存活期间保留映射，失败和取消统一释放；原生进程结束不保留常驻权重。

QNN适配器声明在execute内已完整检查所有输出；DiT调用侧不再对同一输出重复扫描。
其他Graph实现默认仍由DiT检查，输入、注意力及最终输出有限值保护保留，未改变推理数学或精度。

通用DiT在一次请求内复用时间嵌入、图块、调制、全图Q/K/V及注意力缓冲；CFG正负分支严格串行，
共享同一个工作区，各自保留独立文本KV及RoPE缓存。每次使用前完整覆盖工作区，去噪结束与取消时
随两个DiT实例释放，不与VAE重叠，不跨模型或任务保留。宿主测试以NaN污染旧工作区，验证后续完整预测、
分支文本隔离、指针复用及取消；这类mock调度证据不代表学习权重的手机数值和性能验收。

固定1024执行图每分支每步只执行两个UNet分区；通用512-token图在1024×1024时有4096个token，
每分支每步执行493次图：时间1、输入8、调制28、QKV224、后处理224、输出8，另有28次全局注意力。
默认不缓存时每步打开87个context；文本准备的28次context另计一次。Turbo不能消除这些调度差异。
这些是源码调用计数，不可直接换算为提速倍数；恢复旧模型约60秒的目标仍须相同手机与参数实测。

统一QNN运行时建立并持有一个性能配置ID，使用驱动DCVS性能请求与RPC控制延迟，
退出时显式销毁再释放device/backend；不修改温控或系统频率。该API语义见
[Qualcomm HTP文档](https://docs.qualcomm.com/bundle/publicresource/topics/80-63442-10/htp_backend.html)。
数值诊断增加 `flexible_load`、`flexible_execute`、`flexible_release`、`flexible_attention`、`flexible_cache_hit`，
按文本阶段、去噪步、VAE阶段聚合，携带推理子进程RSS/峰值RSS。缓存命中的bytes表示避免重复装载的源字节数。
另增加 `flexible_io_validation`、`flexible_cache_budget`、`flexible_cache_resident`，
记录IO绑定及有限值检查耗时、源文件预算和当前常驻源文件字节。有限值检查按批归约以允许向量化，
仍拒绝所有位置的NaN与Inf，包括不足整批的尾部。
HMX注意力通过 `FASTRPC_RESERVE_NEW_SESSION` 预留独立CDSP会话，使用返回的effective domain
设置unsigned模块权限，通过 `FASTRPC_GET_URI` 获取带session的模块URI；不再与QNN默认session 0共用PD。
会话结构与API依据固定SDK头文件及[Qualcomm FastRPC源码](https://github.com/qualcomm/fastrpc/blob/a56e9d4de3614a8d8f4b0e15ff561350c4b686e3/inc/remote.h)。
最后一个RPC句柄通过FastRPC `remote_handle64_close` 自动结束并解除预留会话；成功后禁止再发送
`FASTRPC_SESSION_CLOSE`。仅尚未获得RPC句柄的初始化失败显式关闭自有预留会话，绝不关闭默认或所有domain。
生命周期依据[Qualcomm FastRPC实现](https://github.com/qualcomm/fastrpc/blob/a56e9d4de3614a8d8f4b0e15ff561350c4b686e3/src/fastrpc_apps_user.c)；
测试必须模拟最后句柄关闭后的自动销毁，拒绝二次关闭，而不是假设会话一直存活到显式关闭。
DSP内核、注意力ABI、模型权重和数学路径保持一致。该隔离用于消除默认会话共用造成的干扰来源，
不能在缺少设备复测时宣称已解决所有驱动忙状态。
`flexible_attention_open/execute/close` 数值事件保留完整32位FastRPC状态；其值是公开整数，
与QNN opaque handle仅公开低16位的规则区分。`0x80000583`映射为固定错误码
`ANIMA_FLEXIBLE_HMX_RPC_BUSY`，其他RPC失败保留固定阶段码及原始消息摘要，不导出任意错误文本。
统一Anima的构建身份另记录可选的 `attentionClientSha256`，只接受64位十六进制摘要；
使只修改注意力客户端、核心摘要不变的修复也可从诊断区分。既有不含此字段的报告仍可读取。
失败路径释放阶段资源后也刷新已有聚合计数；不重试失败注意力，不重新启动生成或切换后端。
这些计时不包含全部宿主张量整理，也不代表DSP硬件忙碌率；实测加速仍须同参数手机对比。

普通DiT加速保持原HTP计算，仅将 `params_backend` 从 `all=disk` 改为
`diffusion=CPU,te=disk,vae=disk`，由固定DitEngine ABI传给其模型管理器；开始前至少6GiB可用内存。
SDXL QNN可选1–3档Lab黑位/色度/色相校正，原PNG先发布，校正结果带父作品身份另存。
它是显式观感变换，尚无与用户PC参考图的色彩匹配证明；其他模型不应用。后处理失败保留原图。

### 前台局域网工作台

局域网默认关闭。显式开启后 `LocalImageLanServer` 在0.0.0.0:8081提供浏览器页面，
所有模型/状态/生成/取消/结果接口须本次会话Bearer密钥；公共页面不含密钥，拒绝跨Origin调用，
限制请求长度、连接线程和排队数量，不接受路径或执行参数。仅允许局域网/回环客户端。
HTTP入口调用原Coordinator，不暴露原生随机端口；一次只运行原协调器的单个任务，
结果接口仅返回本LAN会话提交的当前结果，不能按任意作品ID枚举历史。

服务器随工作台 `Lifecycle.STARTED` 运行，离开应用或工作台、关闭开关、重建会话时停止并更换密钥；
已开始的生成仍由worker持有。开启状态可保存，密钥不持久化或写日志；再次进入前台建立新会话。
当前targetSdk36按Android官方规则由INTERNET提供局域网权限，不提前请求target37专用权限；
将来升级targetSdk37需同时接入ACCESS_LOCAL_NETWORK运行时授权，见
[Android局域网权限](https://developer.android.com/privacy-and-security/local-network-permission)。

#### SM8850 Anima 固定下载

Android 15+ 的 SM8850 系列在创作空页和模型页提供一键安装。`LocalImageDownloadCatalog` 固定作者
`xororz/anima-qnn@69016e97f681a6de9aa34e55222c2ba697b7ec8e` 的
`anima_base_v1_turbo_qnn2.28_8gen3.zip`，4290828128 字节，SHA-256 为
`c9e21f7bd437581502088af62cdd0eb3c15c51d317a81e60ee2207b6f664b942`。
上游声明骁龙 8 Gen 3 及更新设备，本入口限定 SM8850，执行时使用固定 QNN v81；这不是设备验收结论。
稳定模型 ID 为 `localdream-9fc7c592-ddf5-5587-bb6d-ac3d9a8586f7`，已安装时复核后复用，禁止覆盖。

`LocalImageModelDownload` 只操作 ModelStore 下 `.downloads/<model-id>/<sha256>.zip.part/.zip`。
路径检查使用规范化父子边界并拒绝缓存层级本身的链接，允许 Android `/data/user/0` 到 `/data/data`
等系统私有根别名；不能用整个路径 absolute/canonical 不同来拒绝正常手机。
用户明确选择 Hugging Face 或 HF-Mirror，来源保存在原 WorkspaceStore；使用应用 DOWNLOADS
代理连接工厂，不依赖历史运行时下载器；不自动切换来源或重试。`LocalImageModelTransfer` 要求 HTTPS、
206、与固定目录完全一致的 Content-Range 总长及范围、identity 编码，按字节上限流式写入。
协议错误不打开输出，截断或取消保留真实已写入断点。完整长度和 SHA 通过后核对 ZIP 的十个
文件及长度，再调用原导入事务。支持嵌套外目录与零字节 `ANIMA` 标记；权重仍须非空。
固定 ID 的遗留 staging 仅在持有同一模型锁且内容为已知平铺文件时回收；发布目录不被替换。

下载与解压共需模型 5733890440 字节、尚未下载的归档部分和 512 MiB 余量。取消保留下载用于
显式续传；摘要错误删除该份无效包；清理仅针对这两个缓存文件。安装成功先更新可用模型，
缓存清理失败单独报告，不能抹去成功安装。前台通知显示下载/摘要/安装阶段和字节进度、支持取消，
持有限时 partial wake lock；系统超时或进程死亡不自动重启。真实息屏与厂商后台策略仍待验收。

安装完成事件由同一 Library 一次性消费，持久化选用模型并进入创作；不自动提交生成任务。
预置可编辑示例提示词，默认采用 1024×1024、6 步、CFG 1、Euler。
Anima 原生采样仅区分 Euler 与 Euler ancestral，界面只列出这两个选项；历史参数保持可读并解释
其实际语义。`low_ram` 控制按阶段卸载，默认开启；`anima_sequential` 独立控制逐步重载两份 DiT，
普通固定包默认关闭，新全局画布模型默认明确开启以减少峰值内存，可在高级参数主动更改；旧预设保持所存值。旧请求缺字段按关闭读取，不改变旧持久化 schema。

新私有路径由 `KiyoriPaths` 计算，既有 Harem 模型和 `anima-results` 不移动、不重建。
新增作品参数 schema 3 保存完整 `LocalImageRequest`、运行时来源、实际尺寸和派生作品父 ID；
历史 schema 1/2 继续由原读取器处理。新旧作品共用发布、列表、删除与 SAF 副本 owner。
历史参数不能把另一套执行档静默转为 Harem；模型已删除时复用应提示选择/导入。

请求冻结模型、提示词、负面词、种子、尺寸、步数、CFG、采样器、OpenCL、低内存选项、
底图/蒙版私有 ID、重绘强度和超分选项。Local Dream 种子是 unsigned 32 位；Harem 保留原种子合同。

`LocalImageCanvas` 统一原生尺寸的对齐与预设；SDXL 仅列出 1024 方图，Anima 默认 1024，
全局模型仅列出其清单绑定的编译尺寸，旧局部分块入口已停用；
SD1.5 QNN 只列出编译尺寸，动态 MNN/DiT 提供严格对齐的自定义画布和高分辨率预设。
请求、页面与模型前置校验消费同一尺寸规则，错误输入不取整。当前 DiT 最大边长 2048，
因此原生 2560×1440 不在此合同范围。高分辨率执行、画质、内存与热稳定性需按模型/设备验收。

`aspect_ratio`追加到请求，缺省1:1。`LocalImageAspectRatio`只接受七个已列出比例，按固定版本
RequestParser的1024最长边、短边向下对齐8像素计算实际输出；不改变QNN图宽高。
Anima/SDXL QNN仅在包内有对应VAE encoder时开放比例区域生成；runner启动前通过模型校验，
不能依赖上游缺encoder时静默忽略比例的行为。引擎在目标区域使用遮罩生成并解码后输出该区域，
包含解码后裁剪，不是原生长方形生成。此旧模式默认折叠且明确标注含裁剪，历史非方形参数
载入时保留原值并展示执行语义；不更改旧作品或 schema。MNN/DiT与Harem不混用该比例字段。
`outputWidth/outputHeight`用于流complete、PNG IHDR、原作品发布及4×派生尺寸，
`width/height`保留计算尺寸；schema3继续保存原请求及实际结果尺寸，旧作品不改写。
固定来源的 [RequestParser](https://github.com/xororz/local-dream/blob/db162df4d9bb6efc6595250423d8df26241f4c27/app/src/main/cpp/src/RequestParser.hpp)
强制 Anima 图为 1024，并明确没有 Anima UltraFix 路径；
[PipelineAnima](https://github.com/xororz/local-dream/blob/db162df4d9bb6efc6595250423d8df26241f4c27/app/src/main/cpp/src/PipelineAnima.hpp)
使用固定 QNN context。当前 Base v1 Turbo 包不包含其他分辨率编译图。
原发行版没有原生高分辨率路径。Kiyori 的全局执行档要求另外导出并编译完整 DiT，
不能把旧固定 1024 图的局部窗口采样当成可靠的大画布构图方案。

#### Anima 全局原生画布执行档

用户提出的宽高均不超过2048、同一模型任意比例目标，见[统一多比例画布设计](anima_qnn_flexible_canvas.md)。
该方案尚未实现新的生产执行图；下述固定尺寸合同继续有效，不能据设计文档放开旧模型的宽高。

旧 `anima_native_tiled` 保留历史参数和作品读取，ModelStore 请求前置检查与原生 parser
均拒绝再次执行；该方案已在用户 1920×1080 实测中出现重复主体，不能只标为待验收。
新 `anima_native_global` 默认为 false；仅带 `anima-global.json` 的 ANIMA_QNN 模型可使用。
模型身份、作品 schema 3、已有目录和固定 1024 下载 ID 不变，不自动转换旧模型或参数。

全局模型清单 schema 1 固定 profile `kiyori.anima.global.v1`、SM8850 / v81 / QAIRT 2.51，
以及 width、height 和七项必需组件的 SHA-256。导入事务核对清单与实际解包摘要，保存
`native_width/native_height`；请求必须匹配这两个值。清单只能描述已编译尺寸，
自定义一个新数值仍须重新导出相应模型，不能在运行时静默缩放、取景或换执行档。
宽高各 1024–4096、8 对齐、面积不超过 4194304 是外部边界，不代表每个尺寸已有模型。

完整 DiT 按 14+14 层分成两个 QNN context，每个 context 含七个双层图，
图名为 `unet_part1_g00` 至 `unet_part1_g06` 及相应 part2 名称。
执行器按名称查找顺序，不依赖 SDK 元数据排列；切换图时释放上一图 IO，按实际图重建。
首图由 sample 生成 hidden/emb，中间图只更新 hidden，末图还原 out_sample；
每层的 query 都访问目标画布的全部 K/V。此分区降低单图调度规模，不切割画布视野。
query 分批仅减少注意力中间缓冲，不改变全局位置或视野，不独立重启各区域构图。
两段保持既有 sample/timestamp/context/hidden/emb 命名与 FP32 IO；内部精度由显式
转换配方记录，不承诺量化或半精度模型与 FP32 像素逐字节一致。
数值修订 `fp16_scaled_residual_128_stable_norm_v1` 将所有图间hidden保存为原残差/128，
首图投影和各残差分支在溢出前换算单位；最终归一化恢复对应epsilon单位，输出仍为原速度值。
Q/K RMSNorm与残差LayerNorm先按每行幅值归一化再平方；全零行仍保留有效epsilon，
不截断激活或替换NaN。注意力缩放放在QK乘法前，各query仍访问全部K/V。
这需要重新导出、编译和导入配套模型包，单独更新APK不能改变旧context中的FP16计算。
原 FlowMatchScheduler、16 通道 Wan 仿射与原种子噪声继续使用。非整 DiT patch 的
latent 采用与上游一致的 circular padding，在速度输出时移除补齐边界；例如
1920×1080 的真实 latent 为 240×135，不先生成 1920×1088 图片再裁剪。

VAE 复用固定组件做重叠卷积解码并融合到精确目标像素，不放大底图或潜空间，
不裁剪成品。此档仅文生图、aspect_ratio=1:1（表示不使用旧区域变换），
关闭 preview/upscale。全局去噪不等于模型在训练范围外必然保持单一人物或更高画质；
尤其 2048 方图需单独对照验收。模型制作工具与固定输入见
[来源与构建](../../../tools/local_image_generation/README.md)。

`LocalDreamRunner` 只为全局请求选择独立 `libkiyori_anima_core.so`，核验 health 的
`kiyori.anima.native_global.v1`；普通模型仍使用原固定程序。原始单图 Anima DiT 的 sample
与最终输出严格为 `[1,16,1,H,W]` 单帧 NCTHW；另行编译的全局多图模型使用
`[1,16,H,W]` NCHW，VAE 继续使用四维输入。只接受所属执行档的真实布局，不以元素数量
相同放行帧数、轴序或画布错配。输入缺失或缓冲区/类型不符报告
`ANIMA_QNN_INPUT_BINDING_FAILED`，sample 布局不符报告 `ANIMA_QNN_TENSOR_SHAPE_INVALID`，
不将尚未进入 QNN 执行的绑定失败归为 `ANIMA_QNN_GRAPH_EXECUTE_FAILED`。
新执行器在实际 QNN IO
复制前校验完整 rank、每个维度及其顺序、FP32 类型和缓冲字节，不能信任清单而越界读取旧固定图。
七图桥接、最终 latent 和 VAE 输入/输出均执行该校验；像素数相同的横竖画布或不同布局不能互换。
独立程序静态持有合同 NDK 的 C++ 并附许可，APK 按自身符号闭包、来源、16KB 和
许可摘要审计。作品来源为 `kiyori-anima-native-global-v1`；旧分块与派生超分分别保留标记。

独立执行器通过受控的只读 `mmap` 加载 context：普通文件、拒绝符号链接、64 位长度、
上限 16GiB。七图原生 DiT context 使用 QAIRT 2.51 的 Graph Switching：持久二进制、
非零 memory hint、有序的 `g00`–`g06` 图列表，以及 25MB 文件读取预算。
memory hint 的非零值是低内存模式开关，不是实际可用内存上限；读取预算也不是整个模型的内存上限。
执行时由 QNN 切换当前驻留图，仍按顺序完成全部 28 层和全图注意力，禁止并发执行切换图。
这两个 context 不加入旧固定图的共享 scratch 组，也不使用与切换不兼容的 `SHARE_RESOURCES`。
配置与图名由同一 QnnModel 持有，先核对 SDK 三项能力；不支持或配置冲突明确失败，不回退全驻留。
模型映射覆盖整个 context 生命周期，在 `contextFree` 调用后才能解除；创建完成后通过
`madvise(MADV_DONTNEED)` 提示回收文件驻留页，仍保留有效映射供后续图装载。
页回收提示失败记录数值状态，不使已创建的 context 失效；普通非切换图在加载调用结束后解除映射。
禁止再用与完整模型同大的匿名堆缓冲读取文件，也不在映射失败时静默换用整文件复制。
这是移除宿主加载副本；QNN context、权重、scratch 和设备内存仍可能需要额外空间，
不能把它解释为模型运行内存降至零或手机失败已经验收修复。
该 SDK 功能为 Beta，切换后首次执行可能更慢，实际内存、兼容性及完整出图仍需目标设备验证。
合同见 [高通 HTP Graph Switching](https://docs.qualcomm.com/bundle/publicresource/topics/80-63442-10/htp_backend.html)。

原生诊断通过同一请求的 SSE `diagnostic` 事件传给 worker，schema 1 仅包含固定操作/
组件枚举、图号、实际采样步、开始/成功/失败状态、受限数值状态、耗时、文件字节数和
子进程 RSS/峰值 RSS。子进程 RSS 不等于 worker PSS，也不包含全部 DSP 分配。
七图载入另记录 `graph_switch_policy`（持久映射、图数量、读取预算、能力检查及共享组移除）
和 `mapped_page_reclaim` 数值事件；QNN context 的内存分配失败保留独立错误码。
`tensor_finite` 在每个图的FP32输入/输出边界检查有限值，首个坏图立即报
`ANIMA_QNN_NONFINITE_INPUT/OUTPUT`，保留图号及采样步；不导出张量内容或坏值位置。
VAE前后检查保留 `ANIMA_NATIVE_NONFINITE_INPUT/OUTPUT`，不再折叠为统一推理错误。
禁止传入提示词、token、tensor 值、原始 stderr、模型名和路径。
worker 复用 `KiyoriLogger`，在终态补记最近各操作/组件/图的快照与配置；快照明确标记，
导出按这些键保留最新值，完整报告限长 65536 字符。阶段耗时为单次调用，不能与子步骤重复求和。
构建身份来自包内来源声明，包含固定 profile、SDK 版本、source key 和 ELF SHA-256，
用于区分实际交付的构建，不记录源码路径或模型目录。异常退出可附子进程退出状态。
SSE 错误仅保留固定允许清单原因；未知原因在本地计算 SHA-256 后丢弃原文，
不再对统一错误码计算相同指纹。取消、EOF 和缺少合法 complete 仍不算成功。

全局档 HTTP 不设置总时限/读取静默时限，仍保留连接、启动、取消和系统生命周期边界。
完成事件计时允许 0–86400000 毫秒整数；有界 partial wake lock 最多六小时、终态立即释放，
不承诺绕过 Android 前台服务时限。实际编译状态见专项，编译和宿主数值通过仍不表示
SM8850 真机完整出图、画质、速度、内存及长时运行已验收。

`preview_enabled`新请求默认false，转换为原生`show_diffusion_process`；读取缺字段旧请求时为true，
保留此前执行语义。关闭仅跳过过程预览，不改变完整结果、模型精度或采样设置。
底图最长边不超过 2048，先查尺寸再解码，不发送外部 URI 或大 Bitmap 到 Binder。
蒙版以底图归一化坐标保存，白色重绘、黑色保留；参考图编辑不混用局部重绘。
模型输入阶段按原生算法匹配画布，界面明确说明其变换；原底图和已有作品保留。

### 运行、取消与成功边界

固定原生制品由[构建任务](../../../tools/local_image_generation/README.md)准备；native 不与当前 MNNWrapper
链接。`:anima` worker 的同步线程使用已有 parent-death launcher，子进程只监听 127.0.0.1 随机端口，
不开放 LAN、不提供远程控制 API。模型每任务加载、结束后卸载，lease 保持至确认进程退出。
退出页面不重发任务；取消关闭 HTTP、停止子进程。热状态仅作诊断，不再参与 worker 启动拒绝或主动取消。
用户取消、客户端死亡、系统超时/停止和资源释放继续沿用同一生命周期；不修改 Android/芯片自身的温控。
此处环回 HTTP 没有鉴权，不作为可暴露到局域网的服务；客户端禁用代理、重定向及自动重试。

`LocalDreamStream` 有界解析 SSE。EOF、HTTP 200、进度满格均不构成成功；必须收到唯一 `complete`，
检查 PNG 签名、实际尺寸和请求种子。上游使用 complete 后 EOF，不强求不存在的 `[DONE]`。
原生错误正文和 stdout 可能含提示词，仅排空并丢弃；日志保留固定错误码和类型。
预览带请求身份和单调修订，终态清理缓存。取消/异常不发布半成品。

Local Dream诊断使用独立封闭`local_configuration`，只导出格式/采样器/比例枚举、计算与输出尺寸、
步数、CFG乘100整数及执行开关，不记录模型私有名称/路径、prompt、seed或input ID。
runner阶段回调覆盖模型校验、运行时准备、引擎就绪和本地推理；`phase.elapsed_ms`为结束阶段耗时，
`progress.elapsed_ms`为本地推理内累计时间，重复进度预览只更新UI而不重复记录进度事件。
资源在阶段切换和至少5秒的进度间隔采样；worker heap/PSS不包含独立native子进程。
complete可附`generation_time_ms/first_step_time_ms`，仅接受0–86400000整数，转换为固定微秒指标
`local_engine_total/local_first_step`，缺字段不伪造0或设备kernel计时。

生成原始 PNG 与参数先由原 ResultStore 原子发布，再保存默认目录副本，再做可选 4× 模型超分。
超分从最多 1MP 输入另存派生 PNG；上游超分响应为 JPEG，再编码 PNG 不代表它无损于扩散原图。
超分、外部副本与生图成功分开报告；后处理失败或取消仍保留原图，不能覆盖原作品。
普通导出缩放与模型超分也必须明确区分。

### 交互与参考差异

创作页使用 Material 3 语义颜色与卡片层级分开提示词、原生画布、采样、高级执行。
提示词胶囊采用工具箱首页的单行视觉和独立 48dp 触控边界，长按菜单及无障碍自定义动作
提供双语、减权和移除；不再内嵌第二个小按钮。采样滑条按最近整数取值，避免浮点截断导致
12/14 步跳回前一步，并提供 1–50 整数草稿、加减及快捷值；无效草稿不发起请求。
原生请求发布前进一步核对 PNG 的 IHDR 块类型与长度，不能只按固定字节偏移接受尺寸。
原图发布尺寸必须匹配请求；其他尺寸必须显式携带合法父作品身份。作品详情区分原生、区域裁出
和派生放大，不能只展示图片像素数就推定其为原生扩散尺寸。

提示词编辑复用 Solium 的双语词库与标签权重结构，保留括号分组，支持分类搜索、词库导入、
删除标签与完整提示词收藏。每模型参数预设保留完整请求。作品页虚拟网格显示最近 100 张，
支持缩放、参数复用、送往图生图、多选保存原始 PNG 和精确删除确认快照。
设备、许可与默认保存位置集中在设置，既有 Harem 下载、续传、校验与旧文件管理继续保留。

本轮采用参考项目的本机创作功能；不把 Solium 的外部手机连接、Shizuku 启动宿主、
WebUI/A1111 服务或 Local Dream 的开发者转换入口嵌入 Kiyori。任务开始/结束直接控制本应用引擎，
无需再要求用户启动另一个 APK。完整对照和来源证据见[研究记录](../../TODO/anima_local_generation/reference_research.md)。

## Harem 范围与阶段

默认目录合同`kiyori.anima.directory` schema 2 / `anima_harem_fourgraph_v1`固定MT6991、
Neuron主版本8、连续shift=3 Euler、CFG=1。Neuron执行档仅提供Harem一个主模型；一次安装包含6/8/10/12步。
旧基础安装的8/12步继续可用，用户可只补全两份新增配方。
五个约1MP编译桶默认896×1152，
实际像素宽高贯穿草稿、请求、IPC、worker、JNI、噪声、PNG和作品参数。文本使用原始ATXW
权重在MNN CPU计算，四图去噪与VAE调用独立编译DLA，不读取固定提示词的ctx.bin。
完整原生数值/生命周期验证使用真实文本与明确mock图；Android接线及APK构建不等于真机NPU验收。

兼容合同 `anima2b_host_qk_v1` 固定 MT6991、Neuron 主版本 8、512×512、batch=1，
8/12 步 Euler、simple 1000 网格、shift=3、CFG=1。配方只接受来源锁中的完整 Turbo
v1.1 或 Base v1.0 与 Turbo LoRA v0.2 预合并；完整 Turbo 不再叠加 Turbo LoRA。
手机动态导入 LoRA/调整强度仍待独立实现与验收。

执行顺序为分词、Qwen、Adapter、DiT/Flow、VAE、产物发布。文本阶段使用真实 token
长度，Adapter 输出乘 T5 权重后补零至 `[1,512,1024]`。DiT 每层具有 self.pre、
self.post、cross.pre、cross.post、mlp 五图；FP32 Q/K norm、self RoPE、modulation、
gate 和 residual 在主机执行，其余明确图在 Neuron 执行。线性权重 W8、激活 A16；
Qwen、Adapter、VAE 明确采用 MNN FP32 CPU，并非全链 NPU。

QKV 前半图 r2 外部输出为连续 FP32 三维张量：self.pre `[1,3072,2048]`，
cross.pre `[1,2048,2048]`。顺序仍为Q、K、V；host按相同元素偏移拆分，不改数值。
原r1一维输出在锁定SDK中可出现padded-size查询成功但返回0；编译器现在在存储DLA前
核对全部输入/输出的FP32逻辑字节数与驱动要求字节数，任何差异均拒绝，运行时同样严格检查。
边界错误仅携带方向、索引、expected/actual字节数、block/graph编号；Java必须严格解析后
才允许进入共享日志、IPC和用户导出，不原样转发未知异常。

模型目录继续保留旧身份供检查和显式删除，历史与预设的旧参数仍可读取；兼容执行器的
Coordinator和worker各自拒绝r1。当前产品页面不再提供旧包安装与选择入口，仅在设置管理已安装旧文件。
复用旧参数时明确提示描述/种子/步数载入当前Harem草稿及画布切换，不改写旧作品和预设。
`repair_output_layout.py` 只接受显式固定清单摘要与匹配的开发图证据，逐文件校验原包、
对照ANIMANG2二进制与JSON后追加reshape、重编译56图，保留原量化尺度和其余文件。
该修复合同不授予模型真机或质量放行；编译阶段查询与Android恢复/执行分别验收。

禁止静默修改 shape、步数、精度、模型或设备。Neuron 恢复/执行失败直接报告，不切换
CPU/GPU 继续生成。CPU 阶段只接纳固定 MNN 定义的 CPU 或内部 CPU_EXTENSION。
Adapter 保留精确 ERF GELU，转换参数 `--useGeluApproximation 0`；DiT 的 TANH
GELU 属于其单独冻结的量化合同。

## Android 所有权

- `PluginRegistry` 声明入口，Screen/路由和来源返回由原宿主负责；注册不加载模型。
- 模型仓库持有安装清单、事务、删除和 lease；目录只由 `KiyoriPaths` 计算。
- Coordinator 冻结请求并串行调度，持有任务状态；页面重建不重新启动任务。
- 非导出 worker 在独立应用进程持有 native 生命周期。JNI 接受有界数据，不接管配置、
  网络或数据库；共享 Rust 核心仅实现分词算法。
- 下载复用原网络/代理/传输 owner，完整校验后才安装；生成不联网。
- Native 读取调用方已验证且持有 lease 的文件，按阶段/层释放资源；同步执行返回前不
  释放借入缓冲区。取消只在安全边界生效，不发布部分 hidden、latent 或图片。

模型库位于应用私有目录；当前目录固定绑定已审计包的归档与 manifest SHA-256。
`AnimaModelRepository`仍是唯一传输和事务owner。主进程非导出的
`AnimaModelTransferService`以`dataSync`类型建立通知、有限时唤醒锁及生命周期；
不持有地址、URI或第二份任务清单。仓库先等待本次session的前台就绪信号，再打开输入，
等待超过10秒或服务启动失败即终止。通知取消按session身份匹配；系统超时立即停止服务，
仓库在下一取消边界退出。旧完成回调不结束新session；不自动重启
或在终态后自动重发整个任务。网络读取仍遵循原`HttpMultiPartDownloader`的最多三次
可重试I/O错误尝试，不新增另一套重试或绕过网络owner。
进程结束后的事务恢复沿用模型仓库；后台/息屏运行继续`verification_pending`。
下载复用 `HttpMultiPartDownloader` 和 `DOWNLOADS` 代理快照。本工程两个实验包当前没有
公开托管地址。模型仓库通过 `anima_models` 私有偏好保存 `download_source` 与 `selected_model`，
并以独立 `settings` StateFlow 发布；不创建第二份安装状态。公开目录只接受 HTTPS，
拒绝用户信息、查询参数、片段和路径跳转，拼接目录中冻结的归档文件名；
旧归档导入/下载API继续保留内部兼容性，当前页面不再提供单次归档URL入口。设置入口和工具页复用同一仓库。

默认源为用户指定ModelScope目录。独立Harem目录清单固定26份远端文件和8份APK配套资源，
下载3429891045字节，安装3444000398字节，另预留512MiB。两份tokenizer JSON及许可无损gzip
打包，构建脚本核对固定原文和摘要；APK审计再核对实际打包字节，不在手机转换tokenizer。
gzip资源必须使用`.gzip`后缀，避免AAPT2对`.gz`自动解压并改名；仓库在下载远端文件前
预检资源存在及gzip魔数，完整解压后仍由store核对原文件SHA。
下载目录可填仓库根或`/models`，规范化后拼接同级`aot/`与`models/`，每个文件SHA固定。
当前一键安装在同一前台session内先恢复原34文件下载事务，再追加两份6/10步AMOD；完整下载
3446537229字节、安装3460646582字节。不能直接替换未完成基础事务的manifest。
追加失败/取消保留已发布的8/12步；用户重新发起只补全新增配方，不重下基础模型。
页面从同一仓库投影未安装、分片字节数、缓存异常、损坏与就绪状态；缓存异常不伪装成已安装模型损坏。
缓存状态查询只读取有界清单并校验允许的路径、文件长度和总量，不重复哈希数GB权重；恢复下载时
仍执行实际文件校验。所有传输阶段及缓存读取阶段均须进入封闭的诊断白名单，避免日志记录阻断收尾。
安装成功且没有错误时回到生成页（用户已切换到设置则不强制切页），不自动提交生成任务。
`AnimaModelStore.installDirectory`复用唯一store，先原子建立`.download-<id>`事务身份，
文件写入`.part`，完整长度/SHA通过才原子改名；全部文件完成才发布模型目录。
中断保留事务，用户重新发起后复核已完成文件并按实际分片长度发Range；服务器不支持或返回
错误Content-Range则明确失败，不静默重下。错误完整分片移除后报错，用户重试才重新下载该文件。
模型库可显式清理该事务；未知文件、链接、超长分片和伪造DTO拒绝安装。兼容ZIP仍保持原有
非续传合同，不放宽schema 1。来源地址不能替换固定内容身份。

配套资源构建要求新的输出目录，固定来源与tokenizer导出报告，独立重建后再与APK资源逐字节比较：

```text
.venv/Scripts/python.exe -B tools/anima/build_harem_android_assets.py --fixtures <冻结分词语料目录> --model-licenses <冻结Anima许可目录> --tokenizer-licenses <冻结Qwen和T5许可目录> --output <新输出目录>
.venv/Scripts/python.exe -B tools/anima/build_harem_android_assets.py --verify --output apps/android/src/main/assets/anima/harem1mp
```

模型库只有Harem一张安装卡，五个画布共用该模型；其他未适配参考桶不作为可下载产品展示。
不能通过近似比例或相同面积复用不同编译桶。旧Turbo/Base文件不自动删除，仅在设置提供清理。
生成页固定主模型，不再让旧的selected_model偏好或兼容筛选重新暴露旧引擎。
初始化恢复由模型仓库先完成；重建期间返回的 SAF 命令在同一 owner 等待就绪，并保留
发起时的模型身份。恢复阶段不提供取消按钮，下载、导入和安装的可取消状态显式发布，
避免把尚未执行的回执当作普通忙碌请求丢弃。

worker 为非导出的 `:anima` 应用进程，使用 `mediaProcessing` 前台服务。主进程先建立
Binder，再发送冻结请求；不因页面重建或进程重启自动重提。主进程死亡触发取消，
worker 死亡形成明确失败。取消在同步计算边界生效，通知和页面均可取消。媒体处理
前台服务采用 Android 15 的图像处理语义，超时回调停止前台服务；后台/系统现场仍需
设备验证。[Android 前台媒体处理服务](https://developer.android.com/about/versions/15/changes/foreground-service-types)。

共享 FP32 内核和 Neuron 适配代码保留单一实现，宿主验证器与 `MNNWrapper` 编译同一
源码；`libraries/mnn/anima.cmake` 增加接线，不引入第二份 MNN。固定 SDK 头文件只作为
构建输入，按来源锁下载和校验或由显式 Gradle 参数提供；不打包厂商 SDK 运行库。
应用以 API 36 为目标，Manifest 显式声明可选
`libneuronusdk_adapter.mtk.so`，满足 Android 12 起的厂商原生库依赖声明要求。
该声明不能使厂商私有库变成公开库，也不能替代目标固件的 linker namespace 与实际
`dlopen` 验证；库不可访问时生成明确失败，不尝试私有设备节点或另一后端。
[Android 厂商原生库声明](https://developer.android.com/guide/topics/manifest/uses-native-library-element)。

种子合同为 `splitmix64_box_muller_52_v1`，生成 65536 个 FP32 标准正态样本；同号种子
不等同 PyTorch 的 RNG。保存结果时连同提示词、种子、步数、CPU 线程与模型身份一起
原子发布，页面可恢复最近一次作品并通过系统文档选择器导出 PNG。各实现实际验证
状态由专项计划记录。
导出文件选择器保存发起时的结果 ID，回执按该 ID 重新读取已发布产物；不使用回执时的
最新作品，避免后台生成完成或页面重建改变导出内容。

`AnimaOutputSettingsStore`是主进程唯一默认输出设置owner，持久化SAF目录及显示名，不迁移
`AnimaResultStore`的历史schema。UI通过`ACTION_OPEN_DOCUMENT_TREE`选择设备本地目录并取得
持久读写授权；可用性检查在IO执行，恢复页面时重新检查。共享授权释放沿用下载owner的用途判断，
加入Anima当前目录及任务的目录引用，仍被任一功能或任务使用时不撤销。
目录快照与任务引用在设置owner内同步取得；coordinator在所有终态解除引用并在IO中触发既有授权清理，
避免切页或修改设置后过早释放仍用于副本写入的目录。文件服务查询不持有该短锁。
主进程构造START时冻结目录快照，worker不读取跨进程SharedPreferences缓存。内部作品先按原合同
发布，再用`AnimaOutputCopies`原样复制PNG到新文档；文件名含作品身份及随机后缀，不打开同名文件覆盖。
副本不包含参数JSON，不缩放或重编码，不搬迁或删除历史。修改设置、停用副本不删除既有外部文件。
输出错误通过独立受限`output_error` IPC字段反馈，成功结果ID和生成成功状态保留；仅副本失败不走
生成失败路径。取消副本会清理本次文档；清理失败报告`ANIMA_OUTPUT_CLEANUP_FAILED`，不能假定文件已删除。
生成期耗时写入作品参数，不含随后外部复制；worker总耗时可以包含副本阶段。URI只在私有偏好和
内部START快照传递，不进入状态错误、诊断、导出报告或参数历史。

诊断`configuration`事件仅接受宽、高、步数、CPU线程固定数值；资源采样可附热状态0–6与省电0/1，
旧五字段资源事件仍可读取。native计数追加四项`dit_graph_0`至`dit_graph_3`，仅覆盖对应compute调用，
不改变图、精度、boost或输出验证；这些值已包含在`graph_compute`内，不能重复求和。
导出报告按请求/metric保留最新累计性能快照，再执行行数/字符上限，减少重复快照挤掉配置和阶段。
JNI只发布发生变化的累计计数，减少重复回调及日志入队；这不改变NPU kernel时间，实际收益需设备测量。

## 模型包 schema 1

`manifest.json` 为 ZIP64 第一项，UTF-8、不超过 256 KiB。封闭文件集合由
`tools/anima/package_contract.py` 生成。完整 Turbo 为 215 个模型/许可文件，Base +
Turbo LoRA 为 217 个文件，最多 8 GiB。每项包含
相对路径、精确字节数和 SHA-256；拒绝未知文件、重复路径、大小写别名、父目录跳转、
链接、加密项或压缩项。ZIP_STORED 避免压缩炸弹及大型解压峰值。

| 路径 | 内容 |
| --- | --- |
| `dit/outer.bin` | 七组固定顺序 FP32 外层权重 |
| `dit/block-NN/host.bin` | 三分支 modulation 权重与四组 Q/K norm |
| `dit/block-NN/*.dla` | 每层五个分区图，共 140 图 |
| `qwen/` | BF16 embedding、FP32 final norm、28 个 MNN 层 |
| `adapter/` | BF16 embedding、六层与末端 MNN 图 |
| `vae/vae.mnn` | 固定 `[1,16,1,64,64]` 至 `[1,3,1,512,512]` 解码器 |
| `tokenizers/` | 保留原始规范化规则的 Qwen/T5 JSON |
| `source-lock.json` | 上游 revision、模型/SDK/参考代码来源锁 |
| `licenses/`、`NOTICE.txt` | 模型许可、模型卡、NVIDIA 许可和修改说明 |

安装先核对归档大小与 SHA-256，再读取有界 manifest 并核对固定目录摘要、引擎、芯片、
来源、配方及空间，流式写临时目录并计算逐文件摘要，核对完整集合后保存原始 manifest，
最后同文件系统原子改名发布。manifest 为安装后的身份凭证；生成前重新完整核对内容。
失败/取消不产生可选模型。删除只允许仓库拥有的已解析路径；每个模型在目录外保留
不被 unlink 的锁文件，worker 共享锁和删除独占锁互斥，且 Windows 也可持锁原子改名。
损坏清单仍可删除；中断安装/删除事务只在主进程 owner 初始化时清理。用户原始导入
文档不删除，导入 URI 与镜像地址不写入安装清单；摘要不等同于发布者认证。

schema 1 当前仅承载 `experimental`，`device_executed=false`、`quality_accepted=false`。
宿主数值对照、芯片编译、真实设备执行和图像质量是独立证据；安装完成不能自动升级
验收状态。宿主 Neuron 8.2.30 与手机 8.2.26 的恢复兼容性须实测。
2026-10-23 补查的 [MediaTek Adapter 工具链说明](https://developer.mediatek.com/ai/64254ccbf55b040d6989a99a.html)
明确说明恢复编译网络时检查缓存版本，不匹配会返回 `NEURON_BAD_DATA`。该公开文档含
较早 SDK 示例，没有给出这两个8.2补丁版本的兼容保证；因此 major=8 只作为运行时
预检，不能替代在目标固件恢复实际包，也不据此自动更换模型或在线重编译。

## 资源与性能验收边界

当前每层载入五个DLA原始文件和25,167,872字节主机权重，分区依次恢复、同步执行、
释放设备句柄。成功执行完整28层时，每步恢复140图，8步共1,120次、12步共1,680次。
这避免全部图同时驻留，也使恢复开销可能成为瓶颈；尚无手机数据证明该取舍已满足
速度目标。不能以芯片编译通过或NPU名称代替性能测量。

2026-10-23对两份固定manifest的文件统计显示，单层DLA原始数据最多63,434,606字节，
单个DLA最多33,726,998字节；outer为74,489,856字节，并在VAE创建前结束生存期。
全部DLA原始文件约1.78GB，8步的逻辑文件读取量约14.21GB。后者不等于物理存储流量，
系统页缓存、驱动复制和设备分配仍未知。以上数字不含激活、MNN会话、厂商运行库、
应用进程和分配器开销，不能与用户报告的可用内存直接相减来推定峰值或是否会OOM。
逐包、逐层统计见专项证据 `package-residency-audit-01.json`。

设备验收应分别记录冷/热加载、文本编码、Adapter、图恢复/执行、VAE和总耗时，以及
主进程/worker峰值、可用内存、热状态、连续运行及取消后的释放。先核实恢复兼容性与
同输入数值，再按实际瓶颈决定是否引入有界图驻留或改变读取策略；当前不实施未经
测量的缓存、精度替换或后端回退。

worker经既有 `KiyoriLogger`以 `AnimaTiming`记录阶段切换时的 `elapsed_ms`及退出时的
`worker_elapsed_ms`、`published`、`cancelled`。同阶段进度不会重置起点或逐block刷日志；
最后阶段在成功/错误/取消后的资源收尾路径记录。时间从worker执行开始计算，不涵盖
主进程排队、绑定和前台服务启动；“NPU 去噪”包含主机边界、DLA读取/恢复与执行，
不能解读为纯NPU kernel时间。仅记录固定阶段名、单调时钟与终态，不写prompt、token、
URI或私有路径，不增加另一份任务/结果状态；实际手机日志仍待授权设备验证。

取消标记在资源收尾开始时冻结，避免正常 `onDestroy` 设置标记后误记取消；此标记
仍表示观测到取消请求，可与已完成的原子发布竞争。离线
[`analyze_worker_timings.py`](../../../tools/anima/analyze_worker_timings.py)按固定顺序和
阶段求和核对应用导出的日志，保留失败/取消/缺少终态样本，只汇总完整发布且未取消
的worker与阶段墙钟时长，P50/P95使用nearest-rank。工具不访问设备或联网，输入摘要
仅绑定所分析字节；模型/步数/线程是人工声明，不是日志验证的身份。它不授予真实性、
执行设备、峰值资源或性能验收，具体命令与限制见[工具说明](../../../tools/anima/README.md#设备阶段耗时的离线汇总)。

宿主质量矩阵的覆盖与校准独立性分开记录。不同报告SHA、seed或`.pt`容器摘要不能
单独证明留出；只有冻结原校准报告/夹具身份并逐项比较实际noise/context后，才排除
输入重合。元数据确认重合为true，完整实际对照排除为false，其余为null；未知不能
当作留出。报告中的36项完成仅说明所选数学与解码阶段完成，画质、硬件执行及性能
仍分别验收，原始历史报告不追写新规则。命令见[矩阵说明](../../../tools/anima/README.md#成对质量矩阵)。

批次中断后的完整图像对可由`aggregate_quality.py`通过显式清单重新核验，不能仅按
目录、父批次状态或已有累计数字相加。聚合重算完整轨迹/解码误差，核对实际seed噪声、
提示词及条件来源，并重新判定原校准输入重合；缺失与重复项明确拒绝。它不认证原始
执行现场，也不把完整数学覆盖升级为人工语义或设备通过，历史批次状态保持原样。

## Harem 完整原生请求链

`HaremAssets`是已有模型lease的只读视图，固定目录路径与文件尺寸对应`harem_1mp_source.json`，
不维护安装状态、下载地址或另一个模型目录。调用者先核验完整SHA并保护私有父目录；
路径每段拒绝链接，普通文件必须精确长度。原始ATXW按需读取，AMOD与RoPE有界读取，
四张DiT和当前桶VAE通过`NeuronCompiledSource`显式只读映射；`ctx.bin`不用于提示词编码。

`parseHaremGraphStub`只接受2MiB以内完整NPUG v1 stub：操作数/操作计数、rank/维度、
存储宽度、量化、常量范围和重叠、拓扑可用性、重复写入、外部IO身份及最终长度均检查。
它从已经核验身份的stub提取IO形状和尺度，不解释或执行NPUG算子。
四图合同验证68/68/68/70输入、单输出、各项INT16对称量化、4032-token布局，
邻接输出与输入尺度完全相同，共享context/辅助/RoPE尺度一致；AMOD保持各输入原尺度。
五桶VAE输入NHWC16、输出8倍NHWC3，不能用同面积或相近比例替代已编译画布。

`generateHaremImage`先验证请求与指定adapter，随后通过`encodeHaremCondition`执行原始
Qwen→Adapter，再执行四图Flow采样，最后NPU VAE。文本网络/权重读取器在返回context前释放，
四图句柄、DLA映射、桥接缓冲、AMOD/RoPE在创建VAE前退出作用域，context也先释放。
请求缺省latent144×112，对应896×1152像素（实际7:9）；仅允许五桶和已安装的6/8/10/12步配方。
阶段复用既有TextEncoder/Adapter/Diffusion/Vae，图进度为steps×4；
取消在每个同步边界生效，最终观察者返回后再核对取消，不返回部分RGB。
异常原样传播，不切换模型、图格式或执行设备；最终尺寸明确来自当前桶。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_graph_metadata.py --assets <冻结stub目录> --sdk <固定SDK根目录> --wsl-distribution <发行版> --output <新目录>
.venv/Scripts/python.exe -B tools/anima/verify_harem_generation_pipeline.py --assets <冻结stub及AMOD及RoPE目录> --weights <完整text.bin> --reference <冻结文本参考> --host-build <固定MNN宿主目录> --sdk <固定SDK根目录> --wsl-distribution <发行版> --output <新目录>
```

前者逐字节比较原生IO与独立Python完整解析，并覆盖坏元数据和合同。
后者实际执行原始文本权重，使用真实AMOD/RoPE和stub，明确以合成ANIM文件及mock图验证
完整请求的阶段顺序、图复用、字节传递、取消与异常释放；mock输出不是模型生成图片。
原生链编入Android不等于JNI/worker及目录下载已接通，不能用这些证据宣称手机1MP生图、
60秒性能目标、真实内存峰值或2K/4K细节生成已验收。

## Harem 编译源的只读映射

`NeuronCompiledSource`只持有不可悬空的字节所有权：既有vector通过共享alias保留，
或由调用方显式`mapFile`选择只读`MAP_PRIVATE`文件映射。两种方式不自动切换。
映射要求精确长度（1..512MiB）、普通文件、最终路径不为符号链接；非阻塞打开避免FIFO挂住。
fd与映射共享寿命，构造失败关闭资源，最后引用释放时先unmap再close。
ByteGraph先释放compilation/model，随后才释放源；恢复和同步执行边界检查路径/fd的
device、inode、长度、mtime、ctime。模型store仍负责来源完整SHA、私有父目录与跨进程lease，
这些stat检查不能抵抗root并发改写，不能允许模型owner在驱动仍使用时截断文件。

`NeuronByteGraph`保留vector构造入口，新增显式源对象入口；`NeuronHaremBackend`及
`NeuronHaremVae`保留vector loader，新增`HaremSourceLoader`/`HaremVaeSourceLoader`。
四图缓存或VAE缓存持有源直到句柄释放；文件变化和驱动错误原样上报，后端失败实例不再重试。
限额累计源逻辑字节，映射长度不是同等私有堆分配或PSS，vendor句柄实际分配另行测量。
这可避免在Harem装载路径中额外复制四DLA的1795195773字节到vector，
不代表手机峰值已下降同样数量或速度目标已达成；Android完整请求尚待接入此显式装载路径。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_neuron_compiled_source.py --assets <冻结Harem资产目录> --sdk <固定SDK目录> --wsl-distribution <发行版> --output <新目录>
```

该工具用`/proc/self/maps`确认只读文件映射，验证fd、源引用与模型/compilation/execution的寿命，
覆盖文件改变、边界错误、四图/VAE复用及取消。完整真实首DLA只映射读取9个64KiB窗口，
与独立读取逐字节对照并核对完整SHA；mock只执行受限ABI，不能作为真实DLA/NPU推理证据。

## Harem 目录源接入顺序与验收设计

以下是后续实现方案，不是已支持的后端。目标是直接使用用户指定来源中与 MT6991、
Neuron 8 匹配的量化产物，避免再次反量化、重新量化改变已有质量；不能复用当前
140 图执行代码后仅替换文件名。已有 schema 1 和两个离线预合并配方继续保持原身份。

H1 已有宿主有界容器读取和审计工具，解析 NPUG/ATXW/AMOD/ACTX；512 档四张图的
元数据边界与 Neuron 8 manifest 的 stub 一致。此证据不含 DLA 的实际恢复和 IO 查询。
`NeuronByteGraph` 已提供独立原始字节、多输入/输出接口，仍由同一 runtime loader
持有系统 adapter；驱动 padded size 必须逐项与已审计字节数相等，执行借用缓冲区
不得重叠，返回或异常时先释放 execution，再允许 owner 释放缓冲区。其 70 输入 int16
与多输出宿主测试使用显式 mock，不视为 Harem 数值或设备通过；原 FP32 接口不改变。
完整 Harem 模型仍不进入支持目录；后续必须把来源、解析、采样与 Android worker 接成
同一执行合同，不能以底层字节接口代替完整适配。

H2 已有读取实际 ATXW 权重的宿主 FP32 文本参考：固定全部 428 个张量的名称、形状
与完整文件摘要，按实际 ID/单层有界读取 FP16 数据。Qwen 使用独立上游条件对照，
Adapter 使用 Harem 实际权重做独立数学实现交叉对照；两者的证据等级不同。
Harem Adapter 与官方 Turbo 的权重不同，不能仅凭形状复用后者。
文本输出按 T5 权重相乘再补零至 256 token；Qwen 非 padding ID 长度为 1..512，
T5 目标长度为 1..256，终端 EOS 权重为 1，超长拒绝而非裁剪。

原生文本文件合同明确 `EmbeddingStorage` 与 `AdapterModelFiles.contextTokens`；
同为 16 位的 BF16/FP16 禁止按字节数猜测，解码拒绝非有限值，context 只接受 256/512。
默认 BF16/512 保留既有 schema 1 行为；新增字段不构成 Harem 安装合同，
也不构成完整 Harem 手机执行链。实际 Harem 文本导出使用以下独立入口，
不能复用仅接受官方 BF16 权重及另一固定 Python 版本的旧导出器：

```powershell
.venv/Scripts/python.exe -m pip install --require-hashes -r tools/anima/requirements-harem-export-windows.txt
.venv/Scripts/python.exe -B tools/anima/export_harem_text.py --text <完整text.bin> --reference <本轮Harem参考目录> --output <新ONNX目录>
.venv/Scripts/python.exe -B tools/anima/verify_harem_text_mnn.py --export <ONNX目录> --host-build <固定MNN宿主构建> --wsl-distribution Ubuntu-26.04 --output <新MNN验证目录>
```

导出器保留两张原始FP16 embedding，展开实际权重为FP32，导出28张Qwen与7张Adapter图，
声明动态维度并逐图核验ONNX边界及内嵌权重，绑定完整来源、源码、参考及产物摘要。
`harem_text_onnx_exported`只表示结构与导出时数学通过，不表示ONNX已经数值执行。
MNN验证器使用项目固定converter及实际native代码，分别验证Qwen、独立源Adapter和端到端
Adapter/256-token条件；检查实际CPU后端、FP16声明、精确零填充、错误及取消不发布。
它不调用封闭参考引擎。实际数值覆盖的token长度与取消/拒绝数量记入专项证据，
不能用动态维度声明代替全长度验收。

宿主数学、实际文本转换、原生存储回归、Android构建和真实NPU执行分别记录，不相互替代。

手机直接消费原始ATXW的权重入口为`HaremTextWeights`，固定当前Harem v1的428项名称/形状、
10880字节头和1461438080字节完整文件长度；不通过条目顺序推断用途。
元数据拒绝重复/未知名称、形状/版本变化、越界、重叠、非零填充和错误末端。
底层持有只读、禁止最终路径符号链接的文件描述符，每次读取前后检查设备/inode、长度、mtime、ctime
以及当前路径身份，构造失败和析构均关闭描述符。模型store仍负责完整SHA和安装lease，
该读取器不新增安装状态，也不替代来源验证或父目录保护。

普通权重按项FP16转FP32，单项原始读取上限8MiB、解码输出上限16MiB；
embedding禁止整表展开，Qwen最多512行、Adapter最多256行，重复token在一次调用内复用。
这些是读取分配上限，不能作为完整文本网络或应用的内存峰值。
FP16使用既有显式存储转换，拒绝NaN/Inf，保留既有BF16文本路径。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_text_weights.py --weights <完整text.bin> --wsl-distribution <发行版> --output <新目录>
```

验证使用完整来源SHA、独立NumPy FP16解码：426项非embedding权重逐项比较两个整数数值指纹，
9项选定权重及2组embedding行另做逐字节FP32比较。整数指纹不是密码学摘要，来源身份另用SHA-256。
O2及ASan/UBSan还覆盖60种拒绝路径，包含坏头、截断、替换、删除、写入、符号链接和非有限值。
非阻塞打开后才确认regular类型，避免错误路径指向FIFO时在open阶段挂住。
这只证明原始权重读取；其上Qwen/Adapter、完整请求和Android接线分别验证，
不能单凭此组件将Harem声明为已通过手机生图验收。

`encodeHaremQwen`与`encodeHaremAdapter`直接消费上述只读权重对象，复用现有固定MNN表达式CPU API，
无需电脑转换后的35张文本图。每个调用建立私有`ExecutorScope`（CPU、Precision_High、Memory_Low，
1..8线程），结束、取消和异常退出恢复调用者；不改全局executor配置，不选择其他后端。
Qwen固定28层GQA，KV头按相邻两个Q头重复，split-half RoPE、RMSNorm、SiLU及最终norm；
Adapter固定6层self/cross attention、erf精确GELU和最终投影/norm。
不复用与Harem权重不同的官方Turbo Adapter。

图与本层权重在每层末退出作用域并执行私有executor的完整缓存回收后再报告进度，
上一层只保留FP32 hidden，不把全部权重展开驻留。同步计算边界检查取消，返回空optional，
观察者异常原样传播；成功输出先乘T5 token权重再补零至256，不能裁剪掩盖长提示词。
原有BF16/MNN图文件入口保持独立的旧模型兼容合同，不能静默切换两条文本路径。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_text_encoder.py --weights <完整text.bin> --reference <冻结Harem参考目录> --host-build <固定MNN宿主目录> --wsl-distribution <发行版> --output <新目录>
```

该验证器核对完整权重SHA、参考生产者、固定MNN库/头文件和输出身份，比较完整Qwen、Adapter及context，
除冻结提示词外，独立Python数学还生成1/1及512/256 token边界参考；
并检查20种非法请求、6个取消位置、2个观察者异常位置的无输出与caller恢复。
ASan/UBSan覆盖本项目新增代码；固定上游静态库未重新插桩，且其`-fno-rtti`合同使跨库vptr检查不可用，
宿主验证按相同ABI构建，保留其他ASan/UBSan检查。加载/图构建和求值耗时不是纯文件IO、
手机吞吐或完整进程内存峰值；Android安装、模型路由和完整NPU出图仍须另行连接和验收。

| 阶段 | 实施边界 | 进入下一阶段的证据 |
| --- | --- | --- |
| H0 来源冻结 | 绑定仓库 revision、runtime major、档位、图与配套文件尺寸/哈希；核对模型来源和许可，区分 Neuron 8/9 清单 | 每个档位有完整文件集合；服务器存在不升级为可运行；引用缺失或哈希变化明确失败 |
| H1 容器与边界 | 独立实现有界 NPUG/ATXW/AMOD/ACTX 读取；逐项确定类型、布局、尺度、零点、tensor 位置、输出与跨图路由；不加载参考 APK 的封闭引擎 | 小夹具覆盖坏头、溢出、截断、重复与未知版本；真实容器与目标 DLA 输入输出逐项一致 |
| H2 数值与采样 | 核对文本/Adapter、256 context 与当前 512 context 的差异；调制步数、Euler 噪声、RoPE、canvas/VAE 的绑定和量化边界 | 保留独立参考和中间 tensor；比较转换/布局与有限数值，不把文件头或最终 PNG 当作数学证明 |
| H3 真机最小闭环 | 在已授权 MT6991/Neuron 8.2.26 上从最小档位执行；按图恢复、输入、执行、输出、释放保留阶段和错误码 | 实际成功发布 PNG、输入输出 hash 和运行时身份；核实实际加速设备，失败不切换 GPU/CPU 或其他模型 |
| H4 模型管理接入 | 扩展显式后端类型；目录源按文件校验、原子发布，配套资源共享必须有明确引用关系；复用仓库、下载代理、传输服务和 worker lease | 安装完整才可选择生成；取消/进程终止/坏文件/空间不足不形成可用模型；删除一个档位不破坏其他档位 |
| H5 多档位与质量 | 按 512、576×1024、768、768×1024、1MP 顺序开放，固定图桶与可用 canvas 分别列出；不据“任意比例”名称承诺任意尺寸 | 每档真实输出尺寸、语义与量化误差、冷/热耗时、峰值 PSS、系统热状态；较小档通过不代表 1MP 通过 |
| H6 稳定性收尾 | 重复运行、取消、切后台/息屏、worker 死亡、传输中断与恢复、持有 lease 时删除；比较生成和导出绑定身份 | 每项结果与现场条件独立记录；连续输出成功和退出后的资源回落均成立，才能标记稳定性已验收 |

性能测量分开记录下载/校验、文本编码、图装载、去噪、VAE、保存与总耗时，
同时记录步数、分辨率、seed、可用内存、峰值 PSS 和热状态；冷启动与已有文件缓存分开。
不在缺少真机测量时承诺秒数、最低内存或质量阈值。优化须从这些阶段的实际瓶颈出发，
图驻留和资源共享必须受内存预算约束，不能通过吞错或减少已声明步骤换取表面速度。

### CPU 热路径与性能诊断

Anima源码在Debug与Release都单独使用`-O2 -fno-fast-math -ffp-contract=off`，
不改变其他MNNWrapper源码的编译策略，不关闭有限值、形状、量化或padded-size校验。
`HostParallelScope`只在同步DiT阶段创建至多7个辅助线程，结合调用线程形成请求指定的
1..8线程数；矩阵乘法按独立输出分块，LayerNorm按独立行分块，每个元素的求和顺序保留。
输入在派发前核验，输出在所有线程汇合后核验；异常传播且线程仍可正确收尾，
取消在既有kernel/分支边界观察，不宣称驱动或CPU内循环可被立即打断。
该作用域在VAE前释放，不与编码/解码的MNN线程池并行占用CPU。

`PerformanceCounters`只在当前同步生成线程启用，不保存任务、提示词或模型内容。
JNI每步及终态通过固定`onPerformance(Int,Long,Long,Long)`回调发送请求内累计的
微秒、调用次数与已读取字节数，复用`AnimaDiagnostics`记录/导出：

| metric | 含义 |
| --- | --- |
| `asset_read` | outer/block的文件定位、读取与有限值校验，字节数为权重和DLA读取量 |
| `graph_restore` | FP32图恢复、句柄与IO边界查询 |
| `graph_compute` | 同步Neuron compute API墙钟，包括驱动可能的调度与搬运，不等于芯片kernel时间 |
| `host_math` | DiT前后处理、分支调制、归一化和残差；包含CPU线程汇合 |
| `attention_qk` | 主机Q/K归一化、布局及RoPE，不含前后图执行 |
| `graph_release` | compilation/model释放；不含compiled vector析构 |
| `graph_execute_total` | 输入有限值检查、execution创建、绑定、compute、输出检查及execution释放，包含`graph_compute` |
| `vae_load` / `vae_compute` | CPU VAE会话加载/输入准备与forward分别累计 |

累计值不能逐行相加；`graph_execute_total`与`graph_compute`重叠。
每步最后一次进度回调早于最后分支session析构及该步final projection，完整计数以终态快照为准。
恢复/执行失败也累计已进入的调用，不把它解释为成功图数。CPU与Neuron路径之外的复制、
采样更新、Kotlin日志/内存采样等仍可能留在总墙钟差额中。

worker在去噪前、每步完成和解码前采集Java已用heap及其上限、native heap分配量、
当前进程PSS与系统可用内存。它们是离散采样，不能相加，也不是所有驱动/NPU内存的完整计量或真实峰值。
Java heap上限不等于native进程总量上限；应用已有`largeHeap=true`，
不据系统MemAvail或约4GB占用调整该设置、Root调参或无界驻留。

### 1MP 专用合同审计

#### 请求局部NPU VAE解码

`NeuronHaremVae`只接收扩散域NCHW latent，在`haremVaeInput`中执行一次规范Wan mean/std仿射、
NHWC排列及该桶INT16量化。输入和输出尺度必须来自已经验证的对应VAE元数据，
五桶均使用真实原生尺寸，不能把旧512解码器改个输出宽高代替。
配置阶段先验证画布、尺度及显式源驻留限额；不靠虚假tensor或一次试算来探测参数是否有效。

源驻留限额最多64MiB，当前五份冻结MT6991 VAE DLA约27MB。加载器必须由模型lease owner提供，
负责完整身份及不可变文件合同。图按需恢复并在请求内复用，执行器仍每次创建/释放；
图解码返回NHWC INT16，使用同一处`haremVaeRgb`转换规范[-1,1]域为RGB888。
VaeLoad包含源加载及恢复，VaeCompute包含同步execute，和内部Restore/Compute统计有重叠，不能相加。

取消在准备前、量化后、加载后、恢复后、compute后和RGB转换后检查；不声称中断驱动，
取消时不返回RGB。任何异常隔离该解码器实例，禁止自动重试或换设备。
调用者须先销毁四图去噪后端再进入此阶段，整体Android内存准入仍需结合vendor占用验证。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_vae_pipeline.py --assets <完整stub目录> --sdk <固定SDK目录> --wsl-distribution Ubuntu-26.04 --output <新验证目录>
```

验证对照实际动态ABI传入的完整VAE输入和RGB，使用独立Torch仿射/排列/舍入，
并在五个真实桶尺度下分别运行O2和同时插桩的ASan/UBSan mock及封装。
mock只用于字节接口和资源/错误/取消合同，固定输出不代表VAE模型预测。
首层权重证据、整图数学、真实DLA/NPU执行及手机画质/速度是不同证据层，不能互相替代。
该组件已进入Android原生构建及完整Harem请求；模型安装、worker和五画布入口使用上文独立合同。

#### 四图采样与请求局部后端

`sampleHarem`连接显式五桶主机内核和`HaremBackend`同步接口。调用者冻结noise、256-token context、
指定canvas的RoPE和对应6/8/10/12步AMOD，模型lease owner负责完整来源/身份校验。
每步严格执行图0→1→2→3，末图预测解包后调用唯一Flow Euler实现；只在全部成功时返回扩散域latent。
VAE仿射不在此提前做，避免后续解码入口重复变换。

context仅在准备阶段量化一次，AMOD始终借用原字节；两块4032×2048的INT16桥接缓冲交替写入，
邻接图直接借用上一图输出，不复制、不重新量化，也不就地覆盖设备仍借用的输入。
取消在同步执行前后检查，不能声称打断仍在运行的驱动；回调异常、图错误直接抛出，取消不返回部分latent。
进度统计完成的图调用，当前步Euler尚未执行时取消不会计入`completedSteps`。

`NeuronHaremBackend`按需恢复并在请求内驻留四个`NeuronByteGraph`，重复步骤只创建新的execution。
源字节限额必须显式给出且不超过2GiB；加载者仍需验证模型来源、文件和lease。
该限额不包括vendor compilation/model的真实占用，也不代替Android内存准入。
超限、padding差异或执行错误均失败，失败实例不能再次执行，不自动重载或切换设备。
调用者必须先析构去噪后端，释放全部源字节和图句柄，再开始NPU VAE。

字节运行时与既有FP32路径共用Restore、Compute、execute_total及Release性能累计字段，
持续/快速/Turbo偏好仍只查询，boost=100不绕过系统热管理。完整worker接入后才能取得手机性能数据。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_sampling.py --assets <完整stub及AMOD及RoPE目录> --wsl-distribution Ubuntu-26.04 --output <新验证目录>
.venv/Scripts/python.exe -B tools/anima/native_runtime_verification.py --sdk <固定SDK目录> --wsl-distribution Ubuntu-26.04 --output <新ABI验证目录>
```

采样验证使用真实来源AMOD/RoPE及独立Torch逐步输入，显式合成图输出只用于验证调度、
字节绑定、缓冲复用、Euler和取消/异常边界。动态ABI mock另行核验四图只恢复一次、
execution不驻留、源限额、失败实例和析构回收。这两层都不证明Harem模型数学、真实DLA/NPU执行或手机耗时。
当前组件已编入Android原生库并由完整原生请求链及Android JNI/worker调用；真实DLA执行另待手机验收。

#### 五画布主机布局、采样与量化

`harem_host_kernels`实现五个冻结4032-token画布的数据边界。`FlowGridContract::Harem1MP`
只接受112×144、144×112、168×96、96×168和126×128 latent；交换末桶H/W或同面积其他比例
均不自动放行。旧Flow API仍使用`Legacy`合同和64格边界，已有512包不改变配方。

Harem输入将NCHW16通道按channel-major 2×2 patch排列为4032×68，末4元素是全零mask。
输出4032×64则按(dy,dx,channel)解包成NCHW速度，两者不是同一个reshape。
context固定256×1024；四图的256元素辅助输入实际参与ADD，当前绑定显式提供256个INT16零，
不会因其尺度很小而删除输入。来源证据包括真实图中各112个ADD消费者以及授权参考APK的补零打包。

FP32数据先乘FP32尺度倒数，按最近整数且中点远离0舍入，再饱和至INT16；
拒绝非有限输入、非正/溢出的尺度和错误尺寸。有限极值可饱和，不能在转整数时触发未定义行为。
尺度来自已经验证身份的各图/各桶元数据，不从模型名称猜测。
这是明确的本产品舍入合同，不宣称与封闭引擎所有半整数边界逐位相同。

`haremSigmas`仅接受8或12步，连续shift3时间点在double计算后写FP32，
独立参考由有理数推导。它不能复用旧512配方的1000点离散表，尤其12步不同。
Euler仍复用`flow_host_kernels`的CONST→to_d→Euler运算次序，禁止隐式FMA/fast-math。
VAE复用同一处Wan mean/std进行latent仿射，随后转NHWC并按指定桶的输入尺度量化；
原始VAE输出按NHWC RGB、规范[-1,1]域钳制、舍入为RGB888。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_host.py --assets <九份完整stub目录> --wsl-distribution Ubuntu-26.04 --output <新验证目录>
.venv/Scripts/python.exe -B -m unittest discover -s tools/anima -p 'test_harem_host_reference.py'
```

验证器冻结真实stub身份与尺度，使用独立Torch张量排列、VAE数学和有理sigma，
对O2与ASan/UBSan下全部五桶及8/12步输出逐字节比较，并运行旧Flow回归。
结构化输入只验证主机数据和采样内核，不是真实融合去噪预测；AMOD时间语义、噪声来源、
整VAE、DLA执行、内存/速度/图像质量仍需完整执行链和设备证据。
这些内核已进入Android原生请求链和五画布实验入口；2K/4K生成不在固定4032-token合同内。

#### AMOD原生输入视图

当前4032-token Harem的AMOD v1为20字节小端头，随后是6、8、10或12步数据；
每步254条、每条2048个已量化INT16值，依次为28层各9条向量，再加2条最终投影向量。
四图分别取层0–6、7–13、14–20、21–27；前三图63条，末图65条，依次对应输入3开始的
调制项，最后两项RoPE另行绑定。每条4096字节，按目标输入的冻结尺度解释，不能按FP16读取或再量化。

`HaremModulations`独占传入字节，禁止复制/移动，校验魔数、版本、6/8/10/12步、2048维、28层及精确总长。
`graph(step, graph)`只返回借用原始数据的`NeuronInputBytes`视图；owner必须活到同步执行返回，
模型资产owner仍负责来源SHA校验。完整原生请求链与Android安装/JNI/worker均使用同一合同。

额外来源由`harem_extra_steps_source.json`固定，不修改基础27文件来源身份。公开API未给出Git修订，
因此明确按完整SHA固定观察到的文件。6/10步分别6242324/10403860字节，不叠加额外Turbo LoRA。
基础34文件清单身份仍接受；扩展36文件清单SHA为
`b66d470ecd639ed97d875431c6ee1b16f88e26aa2062c4a2ca59c5364171403e`。
扩展清单通过独立构建器从基础清单派生，原34个记录完全不变，仅追加两份AMOD。

用户在模型卡显式安装额外步数，传输复用既有前台/代理owner。store持独占跨进程锁，
逐份校验新增文件并持久化后，最后原子替换清单；旧文件始终不改写。
取消/失败保留旧清单，已完整核验并落盘的新增文件可在重试时复用；当前文件中断后重新下载。
崩溃暂存按既有`.install-*`恢复规则清理，不删除基础模型或作品。
UI从已安装清单投影步数，worker也在分词和创建NPU任务前验证配方已安装。
共享lease覆盖清单读取与资产复核，更新/删除不能在生成持锁期间执行。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_modulations.py --assets <完整stub及AMOD目录> --wsl-distribution Ubuntu-26.04 --output <新验证目录>
.venv/Scripts/python.exe -B -m unittest discover -s tools/anima -p 'test_harem_modulation_contract.py'
```

验证器核验四图元数据与两份完整AMOD来源，使用独立Python逐层路由和实际C++输入视图逐字节对照；
优化版及ASan/UBSan版分别执行完整真实资产与结构/越界拒绝测试。
这项合同不证明sigma与AMOD步的语义一致、融合图NPU执行、质量或手机耗时。
原有元数据审计器中的未闭合列表只反映其自身覆盖范围，组件验证须另读本报告，不能据此直接启用生成。

#### VAE首层及整图元数据

`harem_vae_contract.py`另行核对一份完整公开 `vaedec_112x144.npug` 与固定官方VAE，
检查第一项操作直接接收外部latent，且其16×16卷积的INT8权重/INT32偏置与原始
`conv2` BF16展开值分别相差不超过0.5001个各自量化单位。
这项证据表明latent仿射变换没有折入该首层；调用者需要提供规范VAE域latent，
不能省略或重复变换。它不证明完整VAE质量、其他四桶原始权重、输出映射或NPU执行。

```powershell
.venv/Scripts/python.exe -B tools/anima/harem_vae_contract.py --raw-vae <完整vaedec_112x144.npug> --canonical-vae <固定qwen_image_vae.safetensors> --report <新报告.json>
```

[`harem_1mp_source.json`](../../../tools/anima/harem_1mp_source.json)冻结27个公开来源文件的
路径、各自revision、尺寸和SHA-256，总量3430939637字节；这是研究输入，尚非Android可安装模型清单。
`harem_1mp_contract.py`离线检查9份完整stub的身份、INT16尺度、四图桥接和五个VAE的原生尺寸：

```powershell
.venv/Scripts/python.exe -B tools/anima/harem_1mp_contract.py --stubs <stub目录> --report <新报告.json>
.venv/Scripts/python.exe -B tools/anima/harem_1mp_contract.py --stubs <stub目录> --bindings <完整RoPE目录> --report <新报告.json>
.venv/Scripts/python.exe -B tools/anima/verify_host_optimization.py --sdk <固定SDK目录> --wsl-distribution Ubuntu-26.04 --output <新目录>
```

显式`stub_only=True`只接受刚好结束于元数据边界的NPUG文件，推导原图extent但绝不标记完整权重。
四张图每张覆盖7层，8步共32次图调用；三处16515072字节INT16桥接尺度一致，允许同布局字节传递，
仍需核对真实DLA padded-size。4032 token对应896×1152、1152×896、768×1344、1344×768、
1024×1008五个原生canvas；不能从名称推断1024×1024或任意宽高直接可运行。
`--bindings`另外对五份完整RoPE表逐一验证冻结SHA-256及独立数学：little-endian INT16，
整个cos平面后接整个sin平面，每token的64频率复制成两个半区，T/H/W频率数22/21/21。
公式与Cosmos位置编码一致；公开FP32表对双精度参考最大相差1个量化整数单位，
容差仅解释数值舍入，不能代替摘要。四图的cos/sin输入尺度也须完全一致。
未传此参数的报告保留“RoPE table packing”未闭合；通过完整表审计后才从该报告移除。
256元素辅助输入、AMOD顺序和尺度、sigma/噪声约定、VAE latent变换、许可及完整执行
仍未闭合，审计明确`execution_compatible=false`。辅助输入真实参与输出依赖，不能擅自当作未使用张量。
不以元数据匹配替代执行和画质证据，
也不据图调用数的35倍差异承诺相同的速度差异。

`verify_harem_dla.py`可对冻结的单张DLA与stub做整文件身份校验，使用锁定SDK恢复并查询所有IO，
不调用compute。2026-10-25首张1MP图在Linux x86_64 / SDK8.2.30因`APUSYS_2_0`目标不可用
于恢复时返回status4；这是宿主能力限制，不能代替或反证手机Neuron8.2.26的兼容性。
该工具不会自动换SDK/设备/图，失败保留日志且不发布通过报告：

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_harem_dla.py --sdk <固定SDK目录> --assets <已核验文件目录> --graph dva1_w8_w16L4032s4 --wsl-distribution Ubuntu-26.04 --output <新目录>
```

Harem 的实际蒸馏/LoRA 配方独立核对，不从名称推断它可以再次叠加官方 Turbo LoRA。
若已有量化图不提供可验证的 LoRA 权重输入，手机动态叠加仍不开放；离线预合并配方
继续以独立模型身份表达，不修改已校验的封闭编译权重。

### 自适应原生画布与2K/4K生成设计

本节包含原生算法和后续Android接线合同，不表示当前UI已支持高分辨率细化。用户要求的是可改变原生生成画布和高分辨率细节，
固定512后缩放不足以验收。只放宽Kotlin尺寸字段、修改PNG头或把图像导出尺寸写为生成尺寸都会违反合同。

第一阶段采用已核验的1MP融合图与NPU VAE。原生画布由模型清单持有，UI选择、请求、
初始噪声、RoPE、VAE、JNI输出和作品参数必须引用同一个不可变画布身份：

| 方向 | 原生宽×高 | 像素数 | 位置网格 |
| --- | --- | --- | --- |
| 竖图，新模型默认 | 896×1152 | 1032192 | 72×56 |
| 横图 | 1152×896 | 1032192 | 56×72 |
| 长竖图 | 768×1344 | 1032192 | 84×48 |
| 宽横图 | 1344×768 | 1032192 | 48×84 |
| 近方图 | 1024×1008 | 1032192 | 63×64 |

位置网格按高×宽表示。默认选择竖图是动漫人物工作流的初始产品选择，用户可显式更改，
不通过提示词关键词猜测并覆盖比例。以上比例按实际宽高展示，不冒称精确3:4、9:16或1:1。
任意目标比例选择最接近的可执行画布，若需裁切，须在运行前显示原生尺寸与最终裁切尺寸；
未经裁切同意不自动改变构图。512实验包继续按其固定合同执行，不伪装成新模型能力。

第二阶段评估真正的高分辨率细化：先完成约1MP全局构图，在统一latent上扩展尺寸，
使用已验证sigma的尾段加噪与去噪，重叠分块执行1MP图，将每块预测按权重合成为全局预测，
每个sigma只更新一次全局latent；随后使用有重叠边界的NPU VAE解码。
目标包括1536×2048、2048×1536和3840×2160、2160×3840等，尺寸与patch/latent对齐约束
必须由计划器明确处理，不能静默改变用户输入。

候选融合原则参考[MultiDiffusion论文与官方工程](https://multidiffusion.github.io/)，
其原论文实验使用Stable Diffusion，不能直接证明Harem的流匹配采样、固定AMOD或RoPE兼容。
实现必须独立验证加权融合与全局更新，不复制未核实许可的源码；论文中的任意比例结果不构成
本应用可用能力或MT6991耗时证据。

分块方案须先证明调制时间点、全局/局部RoPE、重叠权重、图边缘上下文、VAE感受野、
取消和内存上界；固定步数调制文件不能改名或插值成其他步数、任意sigma文件。
没有这些证据前，不接入面向用户的细化开关，也不以插值输出宣称增加真实细节。

当前算法基础`harem_tiling.h/.cpp`提供无状态计划、全局位置编码和预测融合。
计划只使用五种真实编译桶，latent原点/尺寸为偶数、全局边长不超过512（像素4096），
端点均匀分布且完整覆盖边界；优先最少块数，同数时按固定桶序确定，不隐式填充或裁剪请求。
重叠权重为两个轴的正整数边缘斜坡乘积，每个坐标归一化；FP64累积后一次转回FP32。
所有块从同一份const全局latent取输入，回调只返回速度预测，融合函数不拥有或推进sigma。
原生1MP单块为恒等融合。4K横竖计划各10块，4096方图24块，这只是图调用成本计划，不能外推耗时。

RoPE复用已核对的Cosmos频率合同，以全局patch坐标生成，T维为0，不在每块重置H/W原点；
只缓存当前块轴频率值及两个INT16平面。融合时最多保留当前一块输入/预测和全局累积/权重，
输出只在全部块完成后分配；取消、坏尺寸、非有限值、回调异常不返回部分预测。
按张量尺寸推导，4096方图包含调用方latent、FP64累积/权重及最终FP32预测共69206016字节；
这不包含分配器保留、图/驱动、RoPE、VAE和其他阶段，也不是PSS实测。
`verify_harem_tiling.py`使用独立NumPy全局融合和五份完整SHA固定RoPE，在O2/ASan/UBSan下
核对十种尺寸、边界/取消以及全部预测字节。合成块预测故意包含局部边缘项，避免以相同常量预测
掩盖融合错误。合成预测验证不能证明真实模型图像质量。

`harem_tiled_sampler`复用唯一Flow owner中的Euler运算次序，显式使用有界`HaremTiled`网格，
不放宽旧512或五种原生画布入口。先以`align_corners=false`的双线性扩展扩散域latent，
再按同一AMOD配方的真实尾段sigma执行`signal*(1-sigma)+noise*sigma`；
不在扩展时应用Wan仿射，也不将尾段索引从0重新编号。每个sigma所有块读取相同的全局状态，
融合后只更新一次全局Euler。context/辅助输入和两份INT16桥接缓冲在请求内复用，
全局RoPE按当前块生成，四个DiT图由同一请求缓存，不逐块恢复模型。

`harem_tiled_decode`裁切扩散域latent，回调复用一个真实编译桶的`NeuronHaremVae`。
Wan仿射由该解码器每块执行一次；像素域边缘权重的重叠宽度为latent重叠的8倍。
RGB采用uint32加权累积与uint32权重，最终用uint64计算半值向上舍入，避免三通道FP64常驻。
计划和权重乘积先验证上界，规范计划最多64块、最大62格重叠，最坏RGB累积仍低于uint32上限。
4096方图的RGB累积、权重、输出与调用方16通道latent合计335544320字节，
另有单块VAE输入/输出、分配器及驱动内存；这是张量推导，不是手机峰值内存实测。

原生`generateHaremHighResolutionImage`串行连接真实文本编码、1MP构图、全局尾段细化和分块VAE。
第二桶视图由同一已租用目录派生，不新增模型/任务owner；文本、AMOD和四图后端只建立一次。
完成细化后先释放四个DiT的驱动句柄/文件映射、AMOD/RoPE/桥接和context，再建立VAE，
VAE跨全部块只恢复一次。Diffusion进度按完整图调用计数且不在切换尾段时回退，
VAE按块计数；取消、观察者异常或图错误均不发布部分RGB。
此原生入口尚未接入Android高分辨率IPC、生成参数持久化及UI；当前2K/4K导出仍仅为图像缩放。
真实Harem去噪/VAE的接缝、边缘上下文、主体一致性及新增细节尚无真机证据。

用户2026-10-26日志发现末图的`getOutputPaddedSize`查询为2080899072，而冻结NPUG的外部输出
是`[4032,64]` INT16共516096字节。不能将内部对齐大小直接当作外部逻辑tensor，
也不能按巨大值扩容、裁切未知布局或忽略执行错误。`NeuronByteGraph`因此提供显式逻辑输出合同：
每轴尺寸、元素字节数和有界乘积先匹配已审计输出字节；仅Harem末图启用，其他调用保持严格原行为。
逻辑合同通过`NeuronExecution_setOutput`注册固定长度缓冲并检查返回状态；执行成功后，
只在completed状态调用`getOutputOperandRank/Dimensions`，rank先精确匹配再分配有界维度数组，
逐轴精确比较。任一步失败均丢弃结果，不从内部大小推测布局或自动回退。
参见[MediaTek API参考](https://developer.mediatek.com/AI/6423c95ac612745b3a4baa2e.html)。
此适配仍须用该手机确认是否接受绑定、返回正确逻辑形状和图像，不将宿主mock视为驱动行为证据。

验收至少包括同种子完整画面/重叠区域数值对照、接缝和重复主体检查、原始尺寸记录、
连续生成/取消/重试，以及目标MT6991上的总耗时、各阶段、PSS与热状态。
2K/4K增加块数和解码量，须独立测量；768×1024十步约60秒是用户提供的参考目标，
不能外推为4K相同耗时或用512八步结果代替。

## 工作台、预设与作品历史

工作台 UI 只持有可恢复的编辑草稿；`AnimaWorkspacePresets` 是显式单预设的私有配置 owner，
独立于模型目录配置和运行任务，新增版本2 JSON记录实际宽高；版本1继续按原512方形读取。
读取时验证类型、长度、模型、画布、步数与线程；作品Harem使用schema 2，旧512作品schema 1不变。
存取预设不会启动推理；生成按钮将种子模式解析成实际 seed 后创建不可变请求。
作品历史继续由 `AnimaResultStore` 持有，最多列出最近50项（内部查询上限100），
忽略未发布 `.save` 事务；参数读取先校验作品路径、文件大小和版本，再校验请求合同。
预览异步参数显式绑定作品 ID，图片选择、参数复用和 PNG 导出不能串用后来出现的作品。
历史读取失败明确提示，不删除作品；不会复制参考 APK 的二进制、资产或闭源实现。

### 请求内驻留与设备调度

生成请求的`cacheEnabled`贯穿草稿、显式预设、Intent、worker、JNI和native；新请求默认开启。
旧作品/预设缺此字段按关闭读取，保留其原执行方式；字段存在时必须为Boolean。
开启缓存先检查系统可用内存至少3 GiB，未满足明确失败。兼容512可手动关闭，Harem必须复用四图，
不提供与实现不一致的关闭开关，不静默切换模式。
`NeuronBlockBackend`按首次访问固定保留不超过512 MiB的模型源数据、最多20个graph句柄；
完整源字节覆盖vendor model/compilation存活期，仍不能推断vendor实际分配量。
未准入的资产和图按原同步流式生命周期释放，Session的分支次序不跨步复用。
不保留借用输入/输出的execution，不把缓存变成全局owner，全部在VAE前释放。
当前Turbo固定文件尺寸可容纳前6层531618420字节；8步时理论读取调用225→183，
恢复调用1120→980，compute调用仍为1120。实际日志另验，不能把调用数比例当成加速倍数。

编译器在finish前已设置`SUSTAINED_SPEED`；restore得到的compilation已经完成，不能再次setPreference。
运行时使用官方adapter 8 API `NeuronCompilation_getPreference`核对其为sustained/fast/turbo，
拒绝低功耗或未知值；每次execution调用`NeuronExecution_setBoostHint(100)`并检查状态。
固定原因诊断允许偏好查询、性能提示及旧候选setPreference操作名；错误返回不会丢失阶段。
性能提示不是锁定频率或温控豁免。按用户要求，worker 不再根据热状态主动取消；
诊断仍保留热状态，实际降频、进程终止与设备温控由系统管理。
QK按token/head、调制与残差按独立输出区域并行，完整有限值检查也可分块。
每个元素的归一化累加及FP32运算顺序保持不变；NaN哨兵与所有IO边界检查保留。
新增累计数值指标`asset_cache_hit`、`graph_cache_hit`只记录命中次数，不记录私有内容。

### 作品删除与导出尺寸

作品单删/清空由`AnimaResultStore`继续持有。清空冻结所有已发布ID，不限于最近50项显示，
忽略`.save`并排除后续发布。删除前检查直接子目录、无符号链接且只有`image.png`/`parameters.json`，
损坏作品也可删除；原子移到严格命名的`.delete`目录后精确清理，不递归删除未知文件。
失败清理目录纳入下次清空快照，已移出的ID通过专有异常同步清除预览/Coordinator引用；
部分清理必须报告未完成磁盘释放。导出的外部副本和模型不属于删除范围。

`AnimaImageExport`只实现用户明确选择的PNG导出变换：宽高各64–4096，最多16777216像素；
先核对PNG真实尺寸为已支持画布，与目标一致时直接复制字节，自定义尺寸居中裁切并过滤缩放，
目标Bitmap和解码输入在finally释放。2K/4K导出不改变原始作品、生成参数和模型能力，
不产生高分辨率扩散细节。文件选择器冻结作品ID、原尺寸与目标宽高，不能借用后来选中的作品。
原生1MP已接入实验引擎，真机验证待完成；2K/4K细节生成仍须独立算法及验收。

## 诊断状态与日志边界

Worker 终态通过 `failure_phase` / `failure_detail` 保留失败前阶段及受限原因，
Coordinator 按请求身份接收并过滤详情；不会因页面重建重提任务。
异常分类保留含数字的 `ANIMA_*` 码及固定 Neuron 操作的数值状态，沿最多5层 cause
识别原因；固定原生检查文案可以展示，未知消息仅记录 SHA-256 摘要与异常类型。

`AnimaDiagnostics` 只投影结构化事件，不持有第二份任务状态或日志文件。
选择性清空只移除`AnimaDiagnostic`和`AnimaTiming`的固定格式单行事件，由KiyoriLogger原队列执行。
独立锁文件协调主进程和生成子进程的追加、快照、清空及冷启动重置；原子替换不更换锁inode。
过滤流式检查有界行首，逐字节保留其他日志，失败不替换原文件。后续或子进程已排队的事件
可以继续出现；不会清除logcat或用户已经复制/导出的副本。
日志继续由 `KiyoriLogger` 和既有文件开关管理；其队列内的尾读最多读取1 MiB，
过滤并合并为最近256条 Anima 事件、完整报告最多65536字符。写入和导出均限制字段、阶段、
模型身份、运行时及错误详情，不原样导出全局日志，也不记录提示词、token、URI 或私有路径。
UI 复制当前报告，SAF 导出绑定点击时快照，页面刷新不能改变正在导出的内容；不清理全局日志。
此协议改进不能恢复旧版本丢失的异常，也不构成真机故障根因或执行成功证据。

## 许可与可见信息

冻结 Base/Turbo 仓库采用 CircleStone Labs Non-Commercial License v1.2。Turbo LoRA
所在独立仓库固定修订 `218b5466a07e8a79328dd8b73ff810706d73cb86` 采用 v1.0；
Base + LoRA 包必须同时保留两份许可证和各自模型卡，清单明确标识这两项许可。
包构建与 ZIP 审计按配方封闭文件集合，并核对许可原文件的固定尺寸和 SHA-256。
模型包保留原文、模型卡、
修改声明与 NVIDIA Open Model License。模型使用条款与图片输出条款分别展示，不给
本工程源码重新套用模型许可。详情显示来源 revision、量化、尺寸、大小、实验状态、
许可入口及 Built on NVIDIA Cosmos 归属。

本文记录已核对的上游文件与工程行为；后续公开分发、商业用途或服务发布按实际授权
和适用条款处理，不由本地构建推定授权。

### 日志视图与紧凑表单

图片生成工作台使用局部浅蓝语义色与圆角卡片，深色模式沿用宿主语义色；不会改变其他页面的主题。
页面自行显示带当前标签的单一顶栏，原应用壳不重复显示工具栏，返回仍委托来源回调。
画布、采样和高级参数使用三列入口，同一时刻展开一组；状态可保存，读屏提供展开状态。
图生图关闭时其控件在高级参数内，已有底图或已开启图生图时保持可见。
提示词收藏、收藏夹与负面提示词/负面标签开关位于提示词操作菜单，标签库仍为直接入口。
负面标签默认收起，展开时复用原`PromptChips`权重和移除动作；标题同时提供对应读屏自定义动作。
生成/取消按钮属于同一滚动表单。底部五栏维持50dp内容高度，系统导航安全区另计。
历史按本地日期分组展示真实原图；全部与成功均消费已发布作品，失败入口显示当前失败状态并导航原诊断，
不建立另一份失败任务账本。收藏作品ID由`LocalImageWorkspaceStore`的同一偏好持有，不改写原图/参数schema。
收藏筛选限制在最近100张作品，作品详情可收藏/取消；顶栏提供编号/本地日期搜索与历史操作菜单。
排序、刷新和当前筛选结果全选位于菜单，长按多选保持可用，关闭搜索或Back先退出搜索状态。
日志页复用原诊断owner读取、复制、冻结导出与确认清空，提供任务选择、概览、逐步、错误和原始视图。
`local_engine`按request/operation/component/graph/sampling_step去重，保留各步并去除完成快照重复，
服务最终快照最多保留512个键；导出仍最多256事件和64KiB。长任务可能部分保留，视图明确标示覆盖步骤，
不能把末步乘步数冒充整次耗时。图执行、注意力、校验等存在包含关系，不相加当作墙钟总时间。
性能配置白名单接受bounded及adaptive，小画布尺寸与8像素运行边界一致；报告仍不包含提示词、种子或凭据。
