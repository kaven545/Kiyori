# 原生办公引擎集成边界

本文记录专业原生办公的技术与交付边界。三格式已接入真实引擎瓦片画布，Writer 已接入原生正文输入与受限编辑命令，
源码接线不构成本文的完成条件；仍须通过真实显示、编辑、格式回读、打印与真机验收。

## 参照截图转成可验证能力

用户提供的 WPS 截图展示了四种不同的文档表面：

- Writer 页面需要纸张、页边距、分页、页眉页脚、页码、文字/段落样式、表格、图片与底部情境工具栏。
- Calc 需要行列坐标、虚拟网格、单元格选择、工作表切换、公式与格式编辑、查找替换和填充。
- Impress 需要页面比例、真实对象布局、幻灯片导航、图表/图片/文字框、备注和放映。
- PDF 阅读需要分页、缩放、搜索、选择、批注和转换入口。

这些截图是产品验收参考，不是需要复制的品牌图标、云服务、推广横幅或 AI 供应商文案。
Kiyori 必须使用自己的设置主题、状态栏、权限和存储合同。

## 研究结论

### 文档工作台到现有办公 ToolPkg 的交接

在原生引擎接入前，工作台仍可把当前已打开的办公文件交给既有 `office_suite` 控制台处理。交接由
`DocumentWorkspace.prepareOfficeHandoff` 独占：它复制 Workspace 的只读快照到应用私有的
`document_workbench/office-handoff/<随机 token>/`，只在没有 `needsRecovery` 时允许执行，并把
`document_handoff_token`、`document_handoff_path`、`document_handoff_name`、`document_handoff_kind`、
`document_handoff_identity`、`document_handoff_revision`、`document_handoff_source`、
`document_handoff_environment` 与 `document_handoff_read_only=true` 作为 Router `routeArgs` 传入。

`ComposeDslContext.routeArgs` 是只读脚本输入；办公控制台只自动填入处理副本并显示原文保护提示。
控制台的结果仍需另存，交接副本不回写 Workspace 的正文或原始 URI。该路径解决“必须重新选文件”的
入口缺陷，但不改变现有 ToolPkg 依赖 Ubuntu/LibreOffice 的能力边界，也不等于原生 WPS 编辑。

2026-09-18 在线核对 LibreOffice 核心源码 `libreoffice-26.2.6.3`、LibreOfficeKit 文档、
F-Droid 当前 `org.documentfoundation.libreoffice` 元数据，并下载对应 ARM64 构建作静态检查。

LibreOfficeKit 的 Android API 已覆盖：

- `Office.documentLoad`、文档类型与 part/slide 切换；
- `getPartPageRectangles`、`setClientZoom`、`paintTile` 的分页瓦片渲染；
- `postKeyEvent`、`postMouseEvent`、文字/图形选区；
- `postUnoCommand`、`getCommandValues`、状态/选择/瓦片失效回调；
- `getTextSelection` 和 `saveAs`。

这条路线比在 Compose 中重新实现 OOXML 布局和公式引擎可靠，能够让 Writer、Calc、Impress
继续由同一文档核心计算布局和对象关系。它仍然需要 Kiyori 自己实现 Android 表面、输入法、
选择柄、工具栏、手势、生命周期和保存事务；LOK API 本身不是完整产品 UI。

## 不可绕过的集成约束

1. **不能复制下载 APK 或私有二进制。** F-Droid APK 只用于研究。发布构建必须由固定源码、
   Android NDK/SDK、外部源代码和明确的构建脚本生成，并保存对应 source offer、NOTICE 和许可证。
2. **许可证先行。** LibreOffice 核心与随包组件的许可、修改后的源代码提供方式、品牌/商标文字、
   第三方字体和 NSS/SQLite 组件必须由发布前清单逐项审阅。仓库现有 GPL 产品代码不能把
   MPL/LGPL/GPL 依赖混成一个未审计的 `liboffice.so`。
3. **资源完整。** LOK 初始化需要 `liblo-native-code.so`、`libc++_shared.so`、NSS 依赖、
   `share/` 配置、字体、registry/filter 数据和 bootstrap 资源。资源必须进入独立生成目录，
   不从用户可写路径加载，不覆盖 Kiyori 其他运行时。
4. **唯一线程所有者。** LOK 文档调用不能在 Compose 主线程执行。进程级运行时拥有一个受控
   `OfficeThread`，所有文档会话共用它串行化 load、paint、input、UNO、save 和 destroy；回调以 document generation
   发布，旧文档销毁后不能触碰新文档。
5. **瓦片而非整页位图。** 页面依照 viewport 计算 tile，限制 tile 像素、缓存数量和总内存；
   只在 UI 线程上传当前 generation 的 Bitmap。保存、切页和窗口旋转都要取消或丢弃旧瓦片。
6. **保存是另存事务。** LOK `saveAs` 写入工作台私有临时输出，校验目标格式、文件存在、大小、
   可重新打开和基本页面/part 数后，再用已有 no-replace 文件工具交付；未知结果禁止自动重放。
7. **格式能力不能互相冒充。** Writer/Calc/Impress 的原生引擎视图和当前简化结构阅读是两个明确
   模式。引擎未准备好时显示安装/启用说明，不自动改用文本列表称为 WPS 视图。

## P4a–P4c 实施门槛

### P4a：源码与构建

- 输入入口为 [office_native_build](../../../tools/office_native_build/README.md)，固定 commit、NDK r29、
  API 26 和上游 SDK 35；默认只读预检，显式配置仍需所有输入通过。核心已取得真实构建产物，
  具体日期与验证边界见专项 TODO；只读预检本身不代表构建或设备初始化通过。
- 固定 LibreOffice commit、NDK、API、ABI 和裁剪模块；建立可重复的 Gradle/CMake 生成任务。
- 核对 `liblo-native-code.so` 和所有依赖的 ELF `PT_LOAD` 至少 16 KiB 对齐、符号加载和 APK 资源。
- 将许可证、NOTICE、source offer、版本、补丁和构建 hash 纳入架构控制面；失败时不打包残缺引擎。

Kiyori 的固定源码加载补丁随 `source_lock.json` 锁定，必须先显式应用后才允许配置。上游 Android
分支使用 USE_CONFIG 而非解释 EnableMacrosExecution；UpdateDocMode 没有实际加入加载属性。
补丁在加载入口强制 NEVER_EXECUTE、NO_UPDATE，并支持 ReadOnly=true 的独立输出回读。
构建预检仅接受基线 commit 加完整已锁定补丁的精确文件摘要，拒绝额外源码/模式变化、部分补丁和链接。
补丁仍属 MPL-2.0 修改，源 offer 必须包含它。此处是源码策略，不证明 native 编译和实际过滤器行为；
自动更新禁用也不是网络隔离，嵌入资源/外部图像、回调和进程权限仍需独立验收。

### P4b：Kiyori 原生宿主

- Kotlin `DocumentOfficeEngine` 只负责会话、代际、临时目录和 Compose 状态；JNI/C++ bridge 只负责
  LOK 类型转换、回调和资源释放，不持有导航或 AI 状态。
- Writer、Calc、Impress 共用 tiled surface 与 input bridge；不同文档只由 LOK 类型和 part 模型决定。
- 工具栏命令由能力探测驱动：按钮没有对应 `.uno:` 命令或 `getCommandValues` 不支持时隐藏/禁用，
  不显示无效按钮。所有命令结果和错误在面板可见。

### P4c：兼容样本与发布验收

- DOCX/XLSX/PPTX 各准备包含中文字体、分页、表格、图片、公式、合并、图表、备注和未知对象的样本。
- 原文件、引擎导出文件、重新打开后的页面/part/对象/公式结果逐项对比；未知对象不能静默丢失。
- 至少在一台 ARM64 Android 8+ 设备验证冷启动、OOM、输入法、旋转、Back、长文档、取消、保存失败、
  进程死亡恢复和返回文件工作台。

## Kotlin 宿主合同

`DocumentOfficeEngine` 是原生后端宿主，`DocumentOfficeNativeBackend` 适配 JNI 原语；
Workspace 打开三格式时通过 `DocumentOfficeRuntime` 准备唯一 Engine，等待真实 load 返回。
`DocumentOfficeReader` 消费其几何与瓦片，不读取结构文字作为替代画布。
三格式提供预览与 part 导航，Writer 提供原生光标、组合输入与工具面板；设备可用性、编辑保真和打印仍未验收。

- 宿主必须显式注入专用 `OfficeThread` dispatcher。互斥通道串行执行后端操作，不能用通用 IO 池
  替代 LOK 的线程亲和性。调用方必须在取消宿主 scope、释放 dispatcher 之前等待 `close()` 完成。
  生命周期任务在状态锁内登记为 LAZY，释放锁后才启动，避免即时 dispatcher 与 native 跨线程回调互等。
- 打开/关闭递增 generation；拿到通道后再次验证 generation 和操作状态。旧操作即使晚到也不发布
  到新文档。已进入后端的操作持有通道直到真实返回，再允许销毁或打开下一份文档；协程取消不证明
  native 已停止。后端如果永久卡住会阻塞通道，进程隔离和失效恢复仍是后续原生集成验收项。
- 瓦片明确分开 `left/top/width/heightTwips` 与 `pixelWidth/pixelHeight`，前者是 LOK 文档单位，
  后者是位图尺寸。像素限制单边 2048、总数 2048×2048；twips 端点以 Long 校验后限制在 LOK Int 范围。
  part 必须在当前文档范围内，返回请求必须匹配。像素格式显式区分 RGBA/BGRA，不把 native 字节直接
  当作 Android ARGB；缓冲区验证精确长度。画布只交换 BGRA 的红蓝通道，再以预乘 RGBA 原始字节
  上传 Bitmap，不通过 `setPixels` 重复预乘透明对象。
- generation 标识文档生命周期，`renderRevision` 标识同文档内的图像失效。后端每次打开获得绑定代际
  的失效回调，加载时回调也保留；回调不等待 OfficeThread。瓦片入队、获得通道和返回时均核对修订。
  已修改的命令在释放通道前推进修订。当前按整份文档失效处理，区域缓存优化需在实际视口集成时完成。
- descriptor 明确区分 Writer、Calc、Impress、Draw；未知纸张页数使用 null，不能把 Calc sheet 数
  当作打印页数。`refreshView` 在既有办公通道先同步失效，再查询真实几何，以相同 generation /
  renderRevision 原子发布 `DocumentOfficeView` 与 descriptor；UI 应消费当前 state 中的 view。
  查询期间修订变化或会话已切换则返回 null，不把旧几何标成新修订；下一次视口更新可重新查询。
  失效、关闭、失败和保存后的描述刷新会清除旧 view。Calc/Impress 的 `setPart` 已通过同一通道
  切换并重新发布几何；Writer 明确拒绝把物理页框当作可切换 part。名称来自 `getPartName`，
  以标准 UTF-8 字节跨 JNI 传递并严格解码；每项 4096 字节、总量 1 MiB，数量与 descriptor 一致。
  切换前显式推进渲染修订并清空 view，不依赖上游是否发出回调；随后同步失效，再查询几何。
  查询期间失效则丢弃结果。native 未实际选中请求 part 时明确失败，不保留陈旧画布继续渲染。
- 命令只接受当前 descriptor 公布的能力，参数在排队前复制；切换文档后丢弃旧命令结果。
  接收命令与保存预约共用状态锁，最多保留 64 个尚未完成的编辑（包括旧代际）。每条编辑等待此前
  同代际的全部完成凭据，不在 native 通道内等待；取消中间编辑不能使后继越过更早的操作。
  已接收编辑可在 READY/SAVING 执行，保存预约后的新编辑明确拒绝。native 执行抛错即结果未知，
  本代际进入 FAILED，后续编辑与保存禁止继续；不能自动重试命令。
  `DocumentOfficeArgument` 编码 UNO `type/value`，保留 string、boolean、short、long、float、double，
  其中 UNO long 对应 32 位 Int；固定源码不直接处理顶层 double，使用 `any` 包装交给反射解析。
  拒绝非有限浮点、无效命令/参数名及超限输入，最终 JSON 限制为 64 KiB。
  已审阅的 Writer 命令由 descriptor 公布；撤销可用状态与光标/选区投影仍待接入。bridge 的 execute
  等待带调用身份的命令完成结果，不能把仅已调用 postUnoCommand 当成编辑完成。
  固定源码的 `DispatchResultListener::dispatchFinished` 在 DONTKNOW 时省略 `success`；该字段缺失
  必须保持未知，不能推断成功。宿主把随机身份附在类型化 URI query 中；标准 Sfx dispatch 按 URL Path
  分发，结果保留完整 commandName。迟到的同名结果不能完成新调用。Session 回调队列最多 64 项、
  每项 64 KiB、总计 256 KiB；丢失/溢出标记保持到关闭。15 秒无结果表示未知，不是成功或允许重放。
  部分图表/公式上下文在专用分支提前返回，仍会明确停写，不能承诺所有上下文都可编辑。
  固定源码补丁 `0003-lok-argument-dispatch-completion.patch` 使 LOK 带参数路径中已 `Done` 且
  无显式返回项的 Sfx 请求回报明确成功，与无参数路径一致；显式 false 和未完成请求保持原语义。
  这修复字体、字号、表格等已执行却没有返回项的根因，不放宽宿主的结果身份或未知状态检查。
  字体族仅开放资源中已有的 Liberation Sans/Serif/Mono、Carlito、Caladea；不伪造当前选区字体状态。
  空表格使用 `Columns`/`Rows` 的 short 与 `Flags` 的 long，限 20 列、50 行，固定边框及跨页选项，
  可选标题行；原生会替换选中文字，UI 必须提示，内容及撤销由 Writer 持有。双端拒绝额外参数和未定义选项。
- 保存先原子进入 SAVING，禁止重复保存和新编辑，等待预约前已接收编辑的完成凭据再开始文件事务。
  `contentRevision` 只随已确认且可能改变内容的编辑单调推进；渲染失效、选区操作不推进该计数。
  未知编辑设置 `editOutcomeUnknown`，不能猜测操作是否修改正文。保存等先行编辑后冻结内容修订，
  与来源身份、来源快照修订、会话代际一起写入输出记录。`lastSealedRevision` 只代表已密封私有输出，
  不能据此宣称原文件或用户选择的位置已经保存。
  等待的编辑在进入 native 前取消时，本次保存明确未开始并保留 READY，用户可核对内容后重新保存；
  native 编辑已经返回确定结果时，即使调用方随后取消，该结果仍纳入保存。编辑结果未知时，保存不得
  继续或通过取消恢复 READY。保存自身在提交前取消仅能把仍为 SAVING 的状态恢复 READY；进入后端后异常或取消
  保留 UNKNOWN 并进入 FAILED，不允许直接重试。后端明确失败也保持可见，只有成功返回 READY。
  `DocumentOfficeSaveRequest` 只接受代际与 DOCX/XLSX/PPTX 枚举，不接受调用方提供的路径；
  当前只支持同格式另存。LOK `saveAs` 不得使用 `TakeOwnership`，保持活动文档身份。
- 关闭失败和取消不会被报告成 CLOSED；已取消的生命周期任务不会永久留在 LOADING/CLOSING。

### 工作副本与输出记录

宿主强制注入 `DocumentOfficeFiles`，其根目录必须由工作台的 noBackupFilesDir 私有目录派生。每次打开生成独立
工作副本，后端不接触原快照路径；只有真实 `backend.close` 返回后才释放该工作副本。私有根目录
最多保留 16 个输入/输出记录，超过时明确拒绝，不自动删除未确认输出。

来源路径、格式、非空身份和非负修订在改变会话代际前同步校验；文件复制和包校验仍在 OfficeThread
完成。新副本准备成功后才关闭旧后端；准备失败保留旧后端资源，但状态明确 FAILED，不隐式返回旧
文档 READY。转交 native 前失败会清理新副本；一旦开始 native load，即使 load 失败也保留副本直到
真实 close。预备失败不代表旧文档未保存的编辑已经持久化，关闭确认与恢复 UI 仍需在宿主接线时完成。

保存前重新查询当前 native descriptor，避免插入工作表后仍按打开时的 part 数校验。保存事务如下：

1. 重新核对代际，生成随机私有目录并以 CREATE_NEW 写入来源身份、修订、代际和格式意图。
2. 后端只写该目录下的候选路径；后端 SUCCESS 只表示 native 自述写入成功。
3. 将候选复制成独立密封文件，流式限制 64 MiB、复核文件身份/长度/时间并计算 SHA-256，文件 fsync。
4. 检查 OOXML 包的唯一主文档关系、实际主内容类型、元数据合法性，以及所有 ZIP 条目的长度与 CRC。
5. 强制调用后端 `inspectSavedDocument`，独立只读加载密封结果并关闭，比较类型、当前 part 数和
   已知页面数；该调用不得替换活动文档、执行宏或更新外链。JNI 已实现独立回读原语，
   真实格式保真仍须样本验收。
6. 再验密封文件摘要，CREATE_NEW 写入完成记录，绑定意图摘要、文件摘要、大小及回读计数。
   只有此时宿主返回带 `DocumentOfficeExport` 的 SUCCESS。

恢复或交付前调用 `verifiedExport`，完整记录和两个摘要都必须一致。没有完成记录、记录损坏或
文件改变时明确失败，不根据候选文件存在推断成功，也不重放 native 保存。进入 native 后取消仍为
UNKNOWN；残留文件保持隔离，显式检查/清理通过记录 token 操作。进程死亡后遗留工作副本的清理 UI、
Linux 交付和原生服务恢复仍待接入，不把私有导出记录视为已经保存到用户选择的位置。

新意图与完成记录使用 schema 2，意图包含非负整数 `contentRevision`，完成记录绑定整个意图摘要。
schema 1 继续只读验证，缺失的内容修订返回 null，不迁移原记录、不默认补为零；旧记录不能直接
作为同修订打印证明。Engine 暴露重验已有输出的入口，沿用同一 Files owner，不重放 native 保存。

### 系统位置的副本交付

Workspace 先取得 Engine 的同格式已密封输出，再发出绑定 token、文档身份、代际、内容修订与格式的
选择器票据。Host 使用 `ACTION_CREATE_DOCUMENT` 和对应 OOXML MIME；UI 不持有私有文件路径。
返回时重新核对当前文档和内容修订，拒绝过期、重复票据以及已知原文件 URI，取消不会触发目标写入。

Engine 复用唯一办公通道执行 `deliverExport`：Files 先重验密封输出，再以 CREATE_NEW 写入
`delivery-intent.json`，之后才打开外部流。`DocumentOfficeTransfer` 有界流式复制并核对来源摘要，
输出流关闭后回读 provider 目标，长度和 SHA-256 必须一致；最后 Files 重新核对输出与意图并写入
`delivered.json`。意图已存在则拒绝重复提交，未完成交付保留为未知；不重新调用 native saveAs。
事务进入后不会因 UI 协程取消而释放通道并开始另一次交付。Workspace 失败后禁止本会话重复写入，
只提示已脱敏的异常类别。provider 的关闭和回读证据不证明掉电、远端同步或对象格式保真。

Reader 的私有副本管理弹层只消费 Workspace 从同一 Files owner 查询的投影。逐项验证密封输出和
交付记录，将 READY/UNCONFIRMED/DELIVERED/INVALID 分开呈现；历史 DELIVERED 不代表重新检查目标。
未完成或损坏记录不能当作不存在或成功。删除必须由用户逐项确认，仅允许 `export-` token，
保留 native 的 `input-` 工作副本；待选择器返回的 token 禁止清理。未确认交付不自动删除或重放。

NIO 以 NOFOLLOW_LINKS 检查真实文件/目录，输出文件采用 CREATE_NEW；清理不跟随目录链接。
该边界保护正常应用流程和不可信文件输入，不宣称防御同 UID 恶意代码并发替换私有目录；原生进程隔离
与网络/宏/外链约束仍是独立验收项。文件 fsync 不构成所有设备上目录项掉电持久性的证明，恢复仍验证记录。

`DocumentZipArchive` 为结构阅读与原生办公共用 ZIP 读取所有者。原生包最多 10000 条目、单条目
64 MiB、累计实际解压读取 256 MiB；两份 OPC 元数据各最多 1 MiB，仅流式接受根与直接声明、
最多 10000 元素、32 个属性/元素及 4096 字符/属性，拒绝 DTD/实体和外部主关系。文本阅读沿用
原有单条目 16 MiB、累计 64 MiB 预算，也增加读取条目的长度/CRC 校验。整个流程不解压到文件路径。

JVM 测试使用真实临时文件证明副本、记录与指纹流程；fake backend 的回读计数只证明宿主正确校验
该合同，不证明真实 LOK 可打开、native 线程、设备文件系统持久性或 Office 对象格式保真。

## 当前状态

### 已编译的 C API 与 JNI 原语

`apps/android/src/main/cpp/office/office_session` 使用固定上游 C ABI，`office_jni` 编译为
`libkiyori_office_bridge.so`；`DocumentOfficeNativeBridge` 只声明这些原语，UI 经 Workspace 与 Engine 调用，
`DocumentOfficeNativeBackend` 已实现打开、描述、绘制、失效同步、保存和回读适配。
真实 LOK 核心已进入显式候选包；桥接编译与候选打包不证明设备可用。

- `upstream/manifest.json` 记录三个原始头文件与 MPL 许可证的来源路径、固定 commit 和 SHA-256。
  CMake 对照原生 source lock 检查版本及每个文件摘要；文件变化会重新配置，不能以增量构建绕过校验。
  MPL 许可证随 APK 的 `assets/licenses/libreofficekit.MPL-2.0.txt` 保留。
  桥仅导出 16 个 JNI 符号，单目标使用 APK 已核验的 libc++_shared，不静态携带第二份办公 C++ 运行时；
  LOK 后续打包仍须核对共享运行时符号兼容，不能通过 pickFirst 随机选择另一版本。
- bootstrap 直接调用 `libreofficekit_initialize`，false 或 JNI 异常阻止后续 hook；不用忽略该返回值
  的上游 Java wrapper。原生库加载/初始化进入后只允许一次尝试，失败需要重启所属进程。进程级 Office
  与库句柄保持生命周期，不执行 dlclose/reinitialize；进程宿主和资源清单验证见下文生产初始化合同。
- 原语在 JNI 入口互斥；Session 的打开/元数据/绘制/保存/回读/关闭必须来自创建它的同一线程。
  标准 UTF-8 路径逐字节百分号编码为 file URL，拒绝 NUL、路径跳转、非规范 UTF-8 和超长输入，
  不使用 JNI modified UTF-8 编码用户文件名。bootstrap 只接受 Android 私有运行时的 ASCII 路径。
- Writer 页数来自有界页框，Calc 页数保持未知；part、几何与像素格式明确验证。使用 paintPartTile
  保留活动 part/view，避免后台预览切换用户选区；瓦片记录绘制开始时的失效修订。native callback 只
  原子增加修订，并将命令结果放入独立有界队列，不回调 JNI 或等待 UI；后端通过 Engine 串行通道
  适配主动失效轮询，已由可见 STARTED 画布驱动。
- 同格式 saveAs 不带 TakeOwnership，拒绝同工作路径；独立回读带 ReadOnly=true，完成或失败都释放
  回读文档并恢复活动 view。原生打开后验证失败仍保留句柄，直到明确 close，不能提前释放工作副本。
  JNI 原语返回不替代 DocumentOfficeFiles 的密封、格式校验和最终目录交付。
- 已开放的 Writer 格式命令使用 Kotlin/C++ 一致的白名单，包括字符/段落格式、清除格式（`.uno:ResetAttributes`）、
  软换行/分栏符/分页符、撤销/重做、选择、文字批注、HTTP(S) 超链接（`.uno:SetHyperlink`）和私有图片插入；
  带参数命令逐项限制键、类型与数值。每次 URI
  带随机 `KiyoriInvocation` 身份并等待完整 UNO_RESULT。`InsertText` 明确未开放：固定上游的
  `FN_INSERT_STRING` 不设置返回值，不能把失败回调解释成文字已经写入。
- 已新增独立 `commitText` 原语：宿主先将已确认的 UTF-8 文本写入当前 LOK 私有 clipboard，再以带身份的
  `.uno:Paste` dispatch 提交并等待完成；不使用 Android 系统剪贴板，不接受 NUL/孤立代理/超长文本。
  组合输入、光标选择与撤销栈已接入原生输入连接和工具栏，真实设备输入法与内容往返仍待验收。资源生成已提供独立入口。
  原生返回错误只上报固定操作名，不将可能含私有正文/路径的 LOK 错误字符串写入日志。

`ci/test/test_office_native_bridge.py` 在 Linux g++/JDK 或显式 WSL 上编译真实 C++ 与 JNI，使用 LOK C
函数表替身验证内存和调用合同，并以 `-Xcheck:jni` 验证符号与 bootstrap 失败传播。测试不会打开真实
Office 文件，不证明字体、格式往返、Android linker namespace、资源初始化或设备可用性。

### 页面几何与瓦片调度合同

几何解码按固定源码 `8221e31b3` 对齐真实 LOK 语义，不按方便实现的假设收紧：

- Writer 的 `getParts` 是 `SwXTextDocument::getParts` → `GetPageCnt()` → `SwRootFrame::GetPageNum()`
  维护的 `mnPhyPageNums`，即物理页框数；`getPartPageRectangles` 遍历同一批 root frame 下级页框。
  因此 Writer 的 part 数必须等于页框数，不能按 1 处理，否则一切多页文档都会被拒绝。
- 绘制侧仍按单坐标系处理：上游 `desktop/source/lib/init.cxx` 注明
  “Text documents have a single coordinate system; don't change part”，`paintPartTile` 对 text 不切换 part。
  因此 part 数只是元数据，不代表 Writer 有多个独立画布。
- `SwRootFrame::MakeAll` 把 root frame 定位在 `(DOCUMENTBORDER, DOCUMENTBORDER)`，
  `getDocumentSize` 再加 `2 * DOCUMENTBORDER`，故真实页框恒落在画布内。页框校验按画布范围执行，
  它同时蕴含原有的 Int 溢出检查；只检查溢出会放过整页尺寸异常的元数据。
- Calc 保持页数未知，Impress/Draw 的页数与 part 一致；工作表数量不冒充打印页数。

`DocumentOfficeTileGrid` 与 `DocumentOfficeTileCache` 只做纯几何与预算计算，不持有位图、不调用后端、
不决定线程，因此可在 JVM 回归中验证：

- 网格固定在 twips 空间对齐，缩放只改变每块覆盖的 twips，输出像素恒定。同一缩放档位的瓦片整块复用，
  不同档位各自成组而不互相污染。
- 文档边缘的块按剩余 twips 裁剪，像素数同比缩小，既不向 native 请求画布外区域，也不拉伸内容。
- 请求按距视口中心由近及远排序并受预算上限约束：用户先看到正在注视的位置，一次长滚动不会把整份
  文档排进渲染队列。从最近格子按四邻域及距离堆逐步展开，中间访问集合也最多为
  `1 + 4 * maxTiles`，不先全量枚举后截断。距离相同时按固定行列次序，保证同一视口重复调度产生一致顺序。
- 视口完全滚出画布时返回空集，不夹取到最后一块而重复请求文档末尾。
- 缓存键只含几何与缩放档位；代际和渲染修订的变化由 `retain` 整批作废并交回调用方释放，
  避免旧文档的瓦片按坐标命中新文档。超过预算的单块直接交回，不清空整个缓存。

`DocumentOfficeEngine.pollInvalidations` 是可见视口主动同步 native 失效的唯一入口，走既有串行通道，
不创建第二个定时器或后台线程：瓦片进行中它排队，保存事务期间它排队而非交错，旧代际与关闭后被拒绝。
失效同步失败标记 `FAILED` 并停止渲染——无法证明瓦片新鲜度时继续绘制，等于把陈旧内容当作当前内容发布。

### 生产资源初始化与候选打包

Writer 文字定位通过同步 `setTextSelection` 完成，普通异步鼠标事件不作为已定位证明。
Session 将光标、选择矩形、起终点和可见性五类回调合并为最新快照，保留独立递增序号；
光标/选区单项上限 512 KiB、端点/布尔上限 4 KiB，整体 1 MiB 并预留元数据空间。
越界/丢失会保持错误至 close；NativeBackend 校验 view 身份、序号不倒退和同序号内容一致。
固定上游的 JSON 光标 `viewId` 是十进制字符串，解析后核对身份，丢弃 hyperlink 等非几何信息。
Engine 复用有界编辑准入，在入队与实际执行前两次校验当前画布修订及坐标；选择不推进内容修订。
UI 的“浏览／定位光标／选区起点／选区终点”复用同一视口和瓦片，仅用回调矩形绘制光标、高亮和端点，
不根据点击位置猜字形边界。每次只提交一个点击，连续点击不产生无界任务；正文确认后经独立 `commitText` 原语写入。

`DocumentOfficeRuntime` 是进程级初始化 owner，持有唯一 `KiyoriOfficeThread` 和既有
`DocumentOfficeEngine`。资源准备、native 初始化、后续 Engine 后端调用位于同一专用线程。
初始化已进入后不因调用者取消重试，也不卸载核心；失败要求重启进程。文档身份、修订、
临时副本、保存事务仍由 Workspace / Engine / Files 的原有职责持有。
初始化内部通过 `DocumentOfficeInitialization` 串行化并保留首次失败；`O01` 至 `O07` 分别定位
清单、组件文件、APK 资源、私有目录、桥加载、核心启动和后端连接。界面只显示阶段及固定错误类别，
不泄漏 linker 原始路径或文档正文；同进程再次请求返回原失败，不能静默重试。
`O06-N1` 至 `N9` 进一步区分路径、目录、核心装载、导出符号、VM、参数分配、资源 bootstrap、
hook 初始化和返回接口验证。原生只保存固定阶段号；再次初始化的拒绝不能覆盖首次阶段。
旧的 `O06-FAILED` 不能单独证明其中哪步失败；新阶段码仍需真实现场证据，不可推断实测成功。
Workspace 将打开错误绑定当前文档，Reader 在失败画布持续提供可选择复制的错误信息，
关闭瞬时提示不清除该错误；初始化过程显示真实阶段。
显式设置 `KIYORI_OFFICE_TEST_APK` 可让 `DocumentOfficePackagedRuntimeTest` 使用生产资源准备代码
核对真实 APK 解包与再次打开；这仍是宿主资源验证，不执行 Android linker 或真实文档排版。
桥接通过 `dlopen` 加载核心，不会触发上游 `JNI_OnLoad`。因此在资源初始化之前取得当前
`JavaVM` 并调用 `libreofficekit_set_javavm`；该导出也是 ELF 审计必需项。独立 JVM probe
验证注册的 VM 身份、顺序和只调用一次，但不代表 Android 初始化已验收。

`DocumentOfficeRuntimeResources` 消费 APK 内互相绑定的 `office/manifest.json` 和
`office/native-manifest.json`，检查 source commit、资源清单摘要、全部库的实际长度/摘要、
直接读取资源的唯一条目和 STORE。解包采用私有目录锁、独占 staging、写入同步和原子发布；
已有 bundle 必须重新通过校验，损坏不自动覆盖。失败只删除本调用创建的 staging。
目录在 `noBackupFilesDir/document_workbench/office-runtime`，不是文档正文仓库。
版本路径由两份清单原始字节摘要决定；字体缓存配置改为该版本真实可写路径以兼容多用户安装。
随包字体仍位于 `profile/user/fonts`；profile 与缓存不随 Compose 重组或文档关闭销毁。

`tools/office_native_build/native.py` 校验 ARM64/SONAME/NEEDED/16 KiB LOAD、bootstrap
导出、实际依赖图的强符号与符号版本，以及 Android API 26 系统 stub。唯一 C++ runtime
来自现有播放器 AAR，办公包不复制第二份。Gradle `PrepareOfficeRuntimeTask` 再校验清单、
固定补丁、摘要与额外文件，只向其生成目录发布输入。全部 Variant 必须消费该任务，运行时目录依次读取
`-Pkiyori.office.runtimeDirectory=<目录>`、本机 `local.properties` 中同名键和约定路径
`apps/android/libs/office-runtime-arm64`。缺失或损坏在构建时失败，不再生成缺少核心与资源的候选包；
不会自动下载、换引擎或重编核心。本机和 CI 必须预先按原生构建入口准备同一锁定版本的产物。
最终 APK 必须运行 `audit_apk.py` 核对实际库、资源、清单与压缩方式。具体入口见原生构建 README。

这些初始化与打包检查不证明引擎已在 Android 设备打开文件，不能代替三格式实际显示、输入、
格式往返或打印一致性。2026-09-18 首次真实核心编译和 ELF 闭包已通过，产物记录见专项 TODO。

### 剩余引擎验收

资源生成入口为 `tools/office_native_build/resources.py`：按锁定上游规则生成 `assets/program/`、
`assets/share/` 与待解包的 `assets/unpack/`；清单和许可证单独位于 `assets/office/`。
`cppuhelper/source/paths.cxx` 与 `desktop/source/app/appinit.cxx` 写死 `/assets/program/unorc`，
因此保留上游目录是初始化要求，不能仅改 bootstrap URL 把全部资源移到子目录。最终 APK 合并必须核对冲突。
生成清单绑定源码、补丁、构建配置、来源摘要、长度及字体策略；缺少必要字体、RDB、过滤器、
注册表或分发许可证时拒绝发布输出。固定版本的断词依赖 ICU 与链接的 `OpenOffice_dat`，上游
资产列表残留的 `*.data` 按“存在则复制”处理，不能当作必需条件。它是资源产物，不构成可用引擎，
`native_runtime_verified` 保持 false；生产初始化代码已有单元验证，实际设备初始化仍须完成。

上游 `sal/android/lo-bootstrap.c:lo_apkentry` 直接读取 ZIP STORE 条目，压缩资源会被拒绝；
APK 打包必须核对所有直接访问的办公条目的压缩方式，不能只核对其名称。解包前后的摘要、
fontconfig 可写缓存与系统 CJK 字体来源由初始化 owner 验证；宋体等缺少 metric 兼容字体
可能改变分页，不能用上游拉丁字体包宣称中文版式无差异。
APK `program/bootstraprc` 指定 `UserInstallation=file://$APP_DATA_DIR/profile`，上游 `psp::getFontPath` 从它拼接
`user/fonts`，所以随包字体必须解包到 `data/profile/user/fonts`；仅放在 `data/user/fonts` 会被漏读。
JNI 调用 `hook_2(data/program, nullptr)`：固定上游 `lo_initialize` 对非空 profile 参数还会设置
`BRAND_BASE_DIR=program/..`，这与 APK 内的 `/assets/share/registry` 和 `/assets/program/bootstraprc`
冲突。保留 fundamentalrc 的 `BRAND_BASE_DIR=file:///assets`，由 bootstraprc 提供 profile，
与上游 Android wrapper 不传 profile override 的路径一致。原生探针覆盖参数、成功和 hook 异常；
这些验证不能代替 Android 核心初始化的现场复测。

固定链接补丁将上游显式 `-lc++_static/-lc++abi` 改为共享运行时并要求 16 KiB 对齐；
核心编译入口使用 `ENABLE_ANDROID_LOK=TRUE` 跳过 Viewer APK。最终 ELF 导入与 APK 实际共享
运行时必须再核对，不能因为只有一个同名 `.so` 就忽略核心内部嵌入的静态运行时。

P4a 研究已完成一部分：源码、API、资源规模、MPL-2.0 和 ARM64 APK 静态证据已保存到忽略的
`work/document-engine-research/`，没有安装或运行第三方 APK。P4b 已增加 Kotlin 宿主合同和 fake backend
回归套件及 JNI/LOK 后端适配；P4a 默认产品打包、P4b 真实页面与编辑、P4c 真实样本和设备验收尚未完成，因此不能把当前
文档工作台或 Office ToolPkg 宣称为原生 WPS。固定源码核心已经编译成功，真实设备初始化、
页面显示、编辑、保存重开和打印一致性仍缺少验收证据。

## 依据

- [LibreOfficeKit README](https://github.com/LibreOffice/core/blob/libreoffice-26.2.6.3/libreofficekit/README.md)
- [LibreOffice Android Bootstrap](https://github.com/LibreOffice/core/tree/libreoffice-26.2.6.3/android/Bootstrap)
- [LibreOfficeKit Java Document API](https://github.com/LibreOffice/core/blob/libreoffice-26.2.6.3/android/Bootstrap/src/org/libreoffice/kit/Document.java)
- [F-Droid LibreOffice metadata](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/org.documentfoundation.libreoffice.yml)
