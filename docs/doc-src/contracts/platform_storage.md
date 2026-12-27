# 平台、存储与服务生命周期契约

本页定义跨产品基础能力。依赖构建见 [构建指南](../dev-core/BUILDING.md)，设备状态以各专项实际验收为准。

ANR 看门狗报告中的计数表示延迟采样及疑似 ANR 采样，不等同于系统确认的 ANR 事件。
堆内空闲值为 `Runtime.freeMemory`，只表示已分配堆内余量，不代表总剩余容量或 OOM 判据。
业务栈分析同时保留 `com.kiyori` 与仍使用的 `com.ai.assistance.operit` 代码命名空间；
没有业务帧的系统空闲栈不据此推断业务根因，报告时间必须与失败事件对照。

## 生命周期与延迟诊断

主进程在 Application 创建结束前注册唯一 `KiyoriActivityLifecycle`，不能延后到首个 Activity
的 `super.onCreate` 之后。创建/启动集合按 Activity 身份统计，重复或未匹配回调不抵扣其他实例，
计数不得为负。500–1000ms 延迟采样由看门狗线程读取当场主线程栈，最多 16 帧/4000 字符，
五秒最多一次；诊断不证明具体启动性能已经优化或设备验收通过。

## 路径与备份

- 备份/恢复由原 Room/RawSnapshot owner 编排，维护入口先原子占用并阻止并发重入；已要求重启或
  仍需恢复时不得再次进入数据替换。模型配置写入、主要数据库打开及异步任务写入接入维护屏障，
  运行期全部 owner 与真实多进程静默仍须按专项现场验收，不能仅以进程内锁宣称完整覆盖。
- 修改正式文件前先耐久记录恢复意图与原文件摘要；保留回滚副本，提交确认后才清理。启动恢复
  对坏日志、缺副本且无法证明目标身份等状态明确拒绝正常开库；文件格式和隔离校验先于替换。
- Room、RawSnapshot 的即时回滚与启动重放共用整批预检。原件摘要及已记录的长度匹配则原地保留。
  其余原件须有与日志吻合的副本。缺少原件摘要的旧记录保持锁定。全部所需副本在目标卷暂存、
  同步并回读通过后，才能逐件原子替换并删除日志确认的新增文件。预检或暂存失败时不改正式文件。
  逐件替换中断时保留日志和原代副本，重启复核。已提交阶段只补清理，未知阶段保留原日志并拒绝重放。
  恢复日志名、事务类型和同级回滚目录名必须匹配同一事务。回滚目录只清理一层普通文件，
  遇到子目录、链接或清理失败时保留已提交日志供复核。
- 工作区单文件恢复先核对归档摘要，再对照会话清单检查当前目标的存在状态和字节摘要。
  已检测到的外部新增、改写或删除均阻止覆盖。写后回读成功才更新清单并通知预览。
  文件提供者的最后一次检查与写入之间仍有并发窗口，不能视为原子条件写入。
- 新增和覆盖都先从受控来源计算摘要和长度，投放后回读一致才记入内部恢复日志的可选字段
  `placedSha256`、`placedSizeBytes`。Room 逐件持久化，RawSnapshot 在目标卷暂存并按目录批次持久化。
  预检、整批暂存结束及覆盖或删除前须核对投放证据。原位保留的原件在暂存结束时也须重验。
  旧日志可保留匹配原件、按已核验副本补回缺失原件，并跳过仍不存在的新增目标。
  原件移走后迟到的 WAL、SHM，以及缺投放证明或已被外部改写的异件均保留并锁定。
  文件比对与替换之间仍依赖维护窗口内所有写者停写。
- 损坏模型配置的显式重置先把原文写入 no-backup 目录、同步并回读核对，再按记录级 CAS 重置；
  保存失败或原文已改变时保留当前记录并报告错误。设备绑定凭据、错误副本和导出分别定义出口，
  不把系统备份排除等同于原始快照或分享也已排除。
- 拍照会话原件仍位于 `filesDir/Kiyori/photo-conversations/<chatId>`。`chatId` 必须为单个
  非空路径段，拒绝首尾空白、`.`、`..`、斜杠及 U+0000–U+001F 控制字符；校验失败前不创建目录。
  目录创建失败或同名文件阻挡时抛出 `IOException`，保留原文件，由调用方呈现实际失败。
  该私有目录由 `KiyoriPaths` 唯一计算，不改变公共媒体目录的授权与创建时机。
- AI `create_file` 仅新建，空文件也须显式提供 `new`。`edit_file` 仅替换精确且唯一的非空片段，
  允许行内或多行，匹配时统一 LF 与 CRLF，未编辑区保留原换行。重复（包括重叠）或缺失时拒绝，
  不做近似替换。标准本地 `zip_files` 复用受管目录快照与同卷暂存，拒绝输出到源内、原文件或符号链接，
  提交前检查取消及源变化；保留原覆盖语义，`include_root_directory=false` 只省略顶层目录名。
  `zip_files` 工具入口在扫描、归档和提交前复核中共用默认排除：`__pycache__/`、`*.pyc`、`.git/`、
  `node_modules/`、`.pytest_cache/`、`.hg/`、`.svn/`；显式传入的源根仍保留。`file_info`、删除和
  文件管理器的受管压缩不启用这套工具级默认过滤，仍按完整目录树处理。
- AI `apply_file` 区分 `create`、局部 `replace/delete` 与整文件 `overwrite`。整文件更新无需
  删除原文件；`overwrite` 要求目标已存在和完整 `new`，允许空内容，可选完整 `old` 必须精确匹配。
  文件存在性读取失败不等于不存在，非文本结果不能作为空正文编辑。生成大文件前先读取或检查目标。
- 普通 Android 本地文件的 `edit_file` 和 `apply_file` 在修改已有文件前，按严格 UTF-8
  读取完整原文，保留 BOM、合法 U+FFFD、原始换行与末行。特殊格式提取结果、非文本文件、
  含 NUL 或非法编码的原件不得进入补丁写入。此处不套用文件管理器编辑器的 1 MiB 限制。
  携带预期原文的非追加暂存写入在暂存前及提交前分别严格重编码原文，与目标逐字节比对，
  即使文件身份、长度和修改时间都未变也拒绝覆盖不同内容。
- Android 普通身份的非追加文本写入先在同目录完成 UTF-8 编码、同步与身份复核，再原子替换；
  写入、编码或提交前取消失败保留原目标，临时文件由本次操作清理。不支持原子提交时明确失败。
  此路径不能保证阻止外部进程在最后复核与提交间写入；Linux/SSH、Shizuku 与 SAF 沿用各自后端，
  不宣称具有同一原子性。SAF 标准 document URI 保留真实 document ID，合成子路径查找同名文件后写入，
  歧义名称和查询失败明确失败；非追加写入使用 `wt` 截断旧尾部，不先删除文档。

启动后的 `cleanOnExit` 清理由应用的 IO scope 发起，`TemporaryDirectoryCleaner` 不跟随
目录内符号链接，拒绝作为根的符号链接，保留根目录及按需保留根 `.nomedia`。枚举、删除
失败向日志调用方传播；不能把部分清理写为全部成功。它不提供与外部并发写入共同的文件系统事务。

文件管理器由既有 `FileManagerViewModel` 持有双位置会话，Shell 保留其设置往返和应用内最小化生命周期；文件执行仍经 `AIToolHandler`。
ApiPreferences 持有书签、目录工作区、网络分组及加密网络配置；网络文件工具只支持原生目录浏览，其他操作明确拒绝。
文件管理器删除默认同卷移至回收站，恢复不覆盖并复核确认指纹。共享卷使用 `.kiyori-recycle-bin/<applicationId>`，
避开共享目录到 `Android/data` 的跨挂载移动；内部与旧外部专属回收记录继续读取。共享回收内容需手动清理，
内部与旧专属回收内容受应用数据清理影响。未加密 ZIP 可经暂存校验后解压发布，详细限制见文件管理器设计。
文件工具每次执行解析当前权限，Shizuku 授权后不继续使用注册时的普通身份；普通目录枚举失败保持错误，
不能显示为空目录。特权目录读取使用真实 Shizuku/Root Shell，严格写入仍限应用身份可访问路径。
Codex 和 Antigravity 沙箱共用目录回复编码。普通 AIDL 字符串回复按转义后 JSON 的 UTF-16 长度、
状态和长度字段、终止符及四字节对齐合计，预算为 128 KiB。超出时整批返回 `accepted=false`、
空条目及已有的 `SANDBOX_FILE_TOO_LARGE`，不把部分目录交给复制流程。目录的 2,000 项计数上限、
`truncated` 含义及文件描述符的单文件限制保持独立。原有会话与路径错误保留原码，超长回显路径改用根路径。
Linux 文件操作在本次调用内固定同一 provider，完整读取委托与跨环境目录复制的递归子项共用该实例。
Linux `grep_code` / `grep_context` 在搜索开始时确认本地 provider，并固定映射目标；三轮扫描及模型
等待后的片段扩读共用该搜索会话，不随活动 Ubuntu/SSH 切换。下一次新调用重新解析活动后端，
活动 SSH 仍明确拒绝 native 代码搜索。Android 的目标准备与片段读取沿用原入口。
标准、Linux 与 Debugger 文件工具及各自的辅助捕获逻辑在报告普通错误前继续抛出
`CancellationException`，由原工具执行与账本 owner 处理取消；取消不构造普通失败结果，也不重试操作。
标准与 Debugger 命令入口统一使用 `/system/bin/sh -c` 解释完整命令，不自行拆分 argv 或修改引号内文本；
环境变量赋值不能作为程序名执行。标准命令关闭非交互 stdin，同时排空 stdout/stderr 后按真实退出码返回，
超时与取消终止当前进程，取消继续向上传播；不承诺终止自行脱离的后台进程树。
标准与 Shizuku 行流使用背压保留输出，搜索在进程退出后等待读取结束；Shell 路径通过统一单引号转义。
Shell 写入失败保留实际错误，不更换写入方法重发，追加或分块写入失败可能已产生部分内容。
文件管理器隐藏项与列表大小由 `FileManagerPreferences` 持有，设置页与双栏共用；默认排序只在新会话初始化，当前排序与过滤按栏持有。
搜索结果与文件任务记录存入不参与备份的私有历史目录，结果未知不重放；详见文件管理器设计。
固定左右双栏消费同一窗格状态，非活动栏由淡灰内阴影衬托；存储位置、路径和统计位于顶栏下方的独立行。目录内筛选只投影已加载条目；选择随成功快照核对，
历史导航清除旧目录选择，已隐藏或被筛掉的项目不得继续参与批量操作。根边界不提供无效上级动作。
新建通过 `create_file` / `make_directory` 的显式 `create_mode=no_replace` 原子创建空项目；仅支持
应用可访问的 Android 普通路径，同名返回冲突，既有未传模式的工具行为保持兼容。不支持的环境
明确拒绝，不能忽略模式退回旧创建链；未知结果阻止原弹窗再次提交。
新建结果未知时保留输入；关闭后刷新目标目录，刷新期间新建入口继续禁用，
完成读取后由用户显式重新打开新建。原任务记录保留未知终态，目录刷新不改写该操作结果。
创建捕获弹窗打开时的位置，结果只刷新仍显示该位置的窗格；搜索独立持有取消和结果代际，
搜索结果跳转保留原环境和窗格。名称只允许单个目录项。产品与后续数据安全目标见
[内置文件管理器设计](../architecture/kiyori_file_manager.md)，阶段证据见对应专项。

顶栏统一搜索消费同一 ViewModel 表单，Android `find_files search_mode=manager` 支持当前目录/递归、
名称/大小/时间/UTF-8内容/大小写/正则/隐藏项，元数据随结果一次返回。扫描、结果、读取和匹配预算必须可观察，
取消与代际阻止晚到发布；条件错误不能执行。Linux/SAF 名称搜索保持原工具路径，未实现的高级条件显式拒绝。
文件结果定位筛选与书签共用现有窗格投影；删除 A/B 第三行，筛选调整/清除进入顶栏搜索。

文本编辑复用现有 `CodeEditor`，草稿、读取代际及保存状态属于 `FileManagerViewModel`。
HTML 默认点击仍按源码文本处理；用户可在“打开方式”明确选择“内置浏览器”，通过 Shell 最小化
文件会话并打开同一 Browser Runtime。该入口只读取应用有权访问的 Android 普通文件，保留原始
file 基址以访问同目录资源；本地 Linux 通过既有挂载映射交付同一内容入口；网络与 SSH 不映射成本机文件，不新增副本所有者。
`read_file_full` 的显式 `read_mode=bounded_utf8` 限制为应用身份可读的 Android 普通路径，
最多读取 1 MiB 加一字节判断超限，严格 UTF-8 解码，拒绝直接链接、二进制和观察到的读取中变化；
本地 Linux 适配后复用此模式；SAF 与 SSH 明确拒绝。未传模式的旧工具调用保持兼容。
该本地 reader 已委派 `com.kiyori.platform.files` 的共享严格 UTF-8 reader，大小/编码/正文规则
保持一致，零字节无进展输入明确失败。Flutter SAF 与 Windows 文件探针随产品路线退役，
不改变原工具 `bounded_utf8` 对 SAF/SSH 的限制，也不改变持久授权和工作区所有权。
文本另存使用 `create_file` 的 `create_mode=no_replace_text`，只接受同一大小上限的 UTF-8 内容，
写入目标父目录的 `.kiyori-text-*` 暂存并刷盘，再复用原子不覆盖提交；原文件不写入。
同名、清理失败与未知结果必须可见，不自动重试。该增量不承诺断电事务、进程恢复或原地编辑保存。

Android 标准文件工具的递归复制统一调用 `copyLocalDirectory`：枚举失败、子目录失败和类型冲突
向上传播，拒绝源等于目标、目标位于源树内以及直接遇到的符号链接。既有同名普通文件替换语义
暂时保留；这不构成跨进程原子不覆盖保证，也不覆盖 Linux/SAF/特权 Shell 的其他实现。
文件管理器复制显式使用 `copy_mode=no_replace`，Android 与本地 Linux 应用可访问路径通过同卷暂存、内容校验和
`renameat2(RENAME_NOREPLACE)` 提交；其余后端拒绝不支持模式，不进入旧覆盖分支。传输会话捕获
确认时的批次与位置，提供替换/跳过/自动编号保留两份、仅本批次同类型沿用决策、完成当前项后停止及逐项结果；未知结果不自动重试。
替换显式使用 `copy_mode=replace_confirmed` / `move_mode=replace_confirmed`，同时携带
`source_fingerprint` 与 `destination_fingerprint`。映射后在同一引擎拒绝同一物理文件、父子目录、链接、
特殊文件及类型不同的覆盖。先复用校验复制暂存新内容，再复核双方指纹、隔离旧目标至
`.kiyori-replace-*/previous`，经同一原子不覆盖原语发布新内容；文件夹整项替换，不合并。
发布失败以不覆盖方式恢复旧目标，竞争项目不得删除；恢复或清理失败报告实际保留位置。
发布后再次核验新目标，再按旧目标清单删除备份；移动在新目标复核与来源指纹校验通过后隔离删源。
需要容纳新副本的额外空间；不承诺恶意并发、最终复核后的外部变更、进程强杀和断电事务。
同目录重命名通过 `move_mode=rename_no_replace` 复用原子提交，失败不会执行复制后删源；名称与位置
固定、未知结果禁止原弹窗重复提交。跨目录移动使用 `move_mode=move_no_replace`，同文件系统内原子不覆盖移动；
跨卷明确执行复制校验、源指纹复核与隔离删源。删源失败返回 `copied_source_retained`，保留目标及恢复位置。双栏传输统一捕获来源、目标和批次，未知或已复制但删源未完成的移动项不继续保留在待执行剪切列表。
`delete_mode=checked` 按确认的元数据树指纹复核，原子隔离至同目录暂存后再核对并删除；部分失败保留确切隔离位置，
不自动删除或覆盖原路径后来出现的项目。`zip_mode=no_replace` 校验源树、保留根项目和空目录、同卷暂存刷盘后原子提交。
`info_mode=manager/manager_sha256` 返回有界树统计或普通文件 SHA-256；上述新模式支持应用可访问的 Android 与本地 Linux 普通路径，
不支持的后端明确失败。树检查拒绝链接/特殊文件，最多 100000 项和 128 层；元数据指纹不是内容快照或恶意并发事务保证。
普通书签复用 `ApiPreferences` 的独立 DataStore 键，与 SAF 授权分离；分享复用 FileProvider 只读 URI 与系统选择器。
覆盖替换与任务持久恢复尚未开放，回收站支持恢复及永久删除，完整限制与错误码见
[文件管理器设计](../architecture/kiyori_file_manager.md)。

- `com.kiyori.platform.storage.KiyoriPaths` 持有公开 Downloads/Pictures、内部/cache/files/backup、Browser 下载、ToolPkg 私有 generation、构建事务、内容寻址运行目录和创建/校验逻辑。
- `KiyoriPublicStore` 是 MediaStore 与 Android 8/9 公共文件唯一写入者，`KiyoriStorageService` 暴露该能力及 host-bound ToolPkg 存储。
- ToolPkg 私有/cache 操作不接受任意调用方 package ID，不返回内部绝对路径。显式 SAF 导入经过包专属 migrator 和原子 generation 激活。
- scanner、确定性 builder、content-addressed artifacts、审计和 active record 共同持有制品安装事务；页面不能另建安装状态源。
- `KiyoriBackupPaths` 是无状态投影，`OperitPaths / OperitBackupDirs` 保持 JVM 兼容门面，不重复计算路径。
- 不自动读取、合并或删除 `Download/Operit`；旧公共 ToolPkg 数据只在用户选择 SAF 输入并通过包专属验证后导入。

### Android 系统备份排除

旧版自动备份、云备份及设备迁移使用相同的排除清单。`EnvPreferences` 在一个共享偏好文件中保存应用
环境变量和用户配置的天气密钥，因此整份 `env_preferences.xml` 与其备份副本留在本机。
番剧同步凭据 `anime/sync-secrets.bin` 及其 `.new`、`.bak` 伴随件同样排除，普通番剧资料保留。
浏览器下载任务文件 `browser_download_tasks.json` 及其 `.new`、`.bak` 副本也仅留在本机。
旧 GitHub、外部 HTTP 及模型凭据继续按两个 DataStore 根排除。Room 的固定恢复日志不随系统迁移，
主数据库和备份偏好不在此次排除范围内。

这些规则只覆盖系统备份。Room 按事务生成的暂存目录、回滚目录和带随机后缀的临时日志无法用固定路径逐一匹配，
需待事务文件集中到固定私有目录后再同步规则。应用原始快照及旧凭据迁移另行核验。

### Linux 文件适配与路径设置

`ManagedLocalFileBridge` 将严格工具的来源与目标分别解析后委派原引擎；唯一 Linux 挂载事实来自
`PRootMountMapping`。映射前确认实际 provider 为本地且 rootfs 已安装，SSH 不映射到手机同名路径。
路径拒绝上级跳转、虚拟系统目录和隐式符号链接；结果的主要路径与环境还原为调用方视图，
隔离/暂存位置保留真实可恢复路径。打开与分享沿用 FileProvider、CodeEditor 和 PlayerSession。
`info_mode=manager_size` 只计算展示大小，不跟随链接，不生成可用于删除确认的指纹；
严格检查 `manager` 继续拒绝链接和特殊文件，不能用展示统计替代写入前检查。
Linux 默认删除使用 `checked` 永久删除，并在 UI 明确告知；Android 回收契约保持。

移动不调用 `Files.getFileStore`：Android libcore 会拒绝该 API，物理设备号也不能可靠表达 FUSE/绑定挂载的
rename 边界。先执行原子不覆盖移动，成功即结束；只将 native `EXDEV` 映射成专用异常后进入
“目标卷暂存复制与校验 → 原子发布 → 来源指纹复核 → 来源卷隔离删除”。冲突、权限、原子提交不支持及
未知异常均直接停止，不靠错误文案判断跨卷，不执行覆盖式 rename。目标发布后的来源清理失败保留
`copied_source_retained` 终态与实际隔离路径；不自动重复提交。

`FileManagerPreferences` 持有双默认工作区与首页工作区环境。旧 `defaultWorkspacePath`、
`default-workspace` 身份保留为 Android 配置，新增 `linuxWorkspacePath` 与 `linux-workspace`。
两者不允许删除或更名；自建工作区仍由 ApiPreferences 持有。首页二选一仅改变入口投影，
当前文件会话和 AI 对话绑定不变。只有用户主动打开内置工作区时才创建缺失目录。

设置的“更多功能”新增“存储与路径”聚合入口：复用文件管理、下载、播放器与 AI 产物各自所有者。
`KiyoriExportPreferences` 只持有主动导出根，限定公共 Download 专用子目录以兼容 MediaStore；
`KiyoriPublicStore`、审计导出和工作区打包消费该设置。保存失败后尝试恢复旧值，并检查恢复
提交结果；恢复也失败时明确报告磁盘状态未确认，不宣称已恢复。
图片、下载、AI 产物、依赖缓存与私有运行时不被导出设置改写，不迁移旧文件。

### 代码搜索的路径空间

- `grep_code` 与 `grep_context` 默认使用 Android 路径。本地 Ubuntu 的 `/root/...`、`/home/...`、`~/...` 必须显式传 `environment=linux`；不根据文件是否存在自动切换环境。
- `grep_code` 保留合法隐藏源码，但始终剪枝 `.git`、`.hg`、`.svn` 元数据目录，不把 VCS 日志当源码；
  walker 继续应用根、全局与本地 exclusions 的 Git ignore 规则，例如被 `.gitignore` 排除的 `artifacts/`。
- Linux native 搜索复用 `PRootMountMapping` 的 rootfs 与挂载映射，先在 guest 空间规范化路径，再交给 Android JNI ripgrep。结果文件路径还原为 Linux 路径，`env=linux`，可直接用于同环境的 `read_file` / `read_file_part`；不返回宿主 rootfs 前缀作为文件路径。
- Android 和 Linux 的单文件 `grep_context` 直接搜索指定文件，`file_pattern` 用于目录下的文件过滤。
  并行查询共用本轮验证后的搜索根。模型显式选段只接受当前摘要中显示的候选 ID，
  保留模型选择顺序，去重后计入上限。模型未返回选择时沿用已有候选顺序。
- native 搜索只支持 Android 与本地 Ubuntu。当前文件提供者为 SSH 时明确失败并建议同环境读取或在对应 SSH 终端运行 `grep`；不搜索本机同名文件，不安装远端依赖，不静默替换搜索引擎。
- 未知环境、未安装 Ubuntu、无效路径、路径不存在或不可读均提供原因与下一步。路径失败后 AI 应先用同环境的 `file_exists` / `list_files` 核实；真实错误仍保持失败，不能把不可访问当成零命中。设备上的 PRoot、挂载和符号链接行为需单独验收。

## 生命周期与日志

- “设置 → 更多功能 → 存储与路径 → 日志与自动备份”集中投影两个独立偏好：扩展诊断日志由
  `KiyoriLogger` 持有，数据库每日备份复用 `RoomDatabaseBackupPreferences`。两者缺省关闭，
  已明确保存的备份选择保持；备份页面与聚合页消费同一 DataStore，读取完成前不允许操作。
- 扩展日志开启后仅把 `ToolPkg` 日志额外写入 `Download/Kiyori/logs/packages`，按 UTF-8 字节
  轮转，最多 5 份、每份 2 MiB。开关保存与文件写入共用日志队列；关闭成功返回后不继续写公共
  副本。旧 `Download/Kiyori/packageLogs` 不迁移、不删除，内部应用日志及对话详情审计保持独立。
- 数据库自动和手动 ZIP 继续使用 `Download/Kiyori/backup/room_db`，不跟随主动导出根。
  自动开关不影响“立即备份”或从文件恢复；默认保留 10 份，沿用原 1–100 份设置。设置与启动
  调度同步和备份写入使用同一互斥锁；关闭等待已开始的写入结束并取消后续周期任务，不删除备份。
  路径展示与数据库备份扫描不创建目标目录。公共文件可能包含对话和扩展运行内容，设置页说明
  分享前需检查；这些 ZIP 是数据库恢复文件，不是完整应用或跨设备审计迁移包。
- `KiyoriActivityLifecycle` 通过一个 facts 实例持有 Activity 弱引用、created/started 计数与前台状态，唯一注册 Android 回调。
- `OperitActivityLifecycleIntegration` 消费这些事实执行保持亮屏、插件回调、前台聊天/麦克风、PlayerCrash 与 VirtualDisplay/Shower 清理；旧 ActivityLifecycleManager 是兼容门面。
- `KiyoriLogger` 持有执行器、日志根和写文件状态，路径为 `files/logs/kiyori.log`；`KiyoriLogTextFormatter` 处理有界消息/Throwable，旧 AppLogger 保持无状态兼容。
- 工具箱的显式清除与导出快照排入同一日志写入队列；清除失败传播给页面，不复用启动容错重置作为成功证据。只清当前应用日志，已导出文件及独立插件日志保留。快照完成后释放日志队列，公开导出继续由 `KiyoriPublicStore` 持有；计数与正文读取同一快照，临时快照随操作清理。
- 同目录 `operit.log` 一次性完整迁移，写后核验才删除旧文件；失败保留旧文件并记录。namespace、URI、AIDL、ToolPkg/MCP、native 与历史数据标识不随日志名称改变。

### 崩溃报告

主应用崩溃由 `:crash` 进程显示报告，播放器崩溃保留在自己的恢复路径。报告存于
`files/crash-reports`，继续使用结构化记录和现有保留规则。报告页展示本地时间、进程标识和状态，
异常堆栈、系统退出信息、播放器日志及附件名称按实际证据提供。播放器仅在报告含有效运行时代际时
提供重启，最终由现有播放器会话检查该代际是否仍可恢复。返回应用可结束播放器报告流程。

复制、系统分享和系统文档选择器保存使用同一份脱敏纯文本。应用日志单独走现有工具箱日志快照及
公开导出路径。报告不可用时仍可导出日志和执行对应的恢复操作。用户主动选择诊断操作才会输出内容。

报告统一写边界在编码前对异常、播放器证据和系统退出字段脱敏；诊断展示/导出复用同一密钥识别
策略并正确处理 JSON 转义，不维护较弱的并行规则。崩溃报告和损坏配置原文副本从系统备份与普通
FileProvider 分享中排除，附件外部打开也执行统一文件分享守卫；不因此承诺识别任意无上下文秘密。

## Android 特权与权限

Shell 输出读取保持背压与退出后排空。取消与关闭管道竞争产生的 I/O 异常重新检查协程取消状态，
已取消任务保持取消语义，仍活跃任务的读取错误继续报告失败，不作为正常 EOF。
Shizuku UI 事件监控由同一结构化会话拥有 stdout、stderr 和进程；停止时等待两个读者退出后再销毁进程，
运行期错误在监听会话边界记录并结束本次监听，不自动重启或切换权限路线。

- `super_admin:shell` 是 Android Shell/Root 能力，区别于 Ubuntu/proot 的 `super_admin:terminal`。显式 Root 选 Root、Debugger 选 Debugger，无偏好时需要真实 Shizuku 授权的 Debugger。
- 权限不足明确失败，普通 application UID 不冒充 Shell/Root；报告配置级别、执行器、Binder/service、Shizuku UID、授权、可用性、exit code 和有界原因。
- 权限中心和首启共用真实快照；成功授权保存 `AndroidPermissionLevel.DEBUGGER` 并清执行器选择缓存。系统工具每次调用时解析执行器，权限变化无需重启。
- Intent/广播特权路径编译安全引用的结构化 `am` 参数，同时核对退出码和输出；不支持 extras 或受保护操作错误明确失败，非特权 Context API 独立保持。
- 当前 23 项目录中，“读取已安装应用列表”使用 Android 11+ 的真实 `QUERY_ALL_PACKAGES` 状态，不弹运行时授权；Android 10 以下视为系统已有。
- “解除设置限制”在 Android 13+ 打开应用详情，是否出现按钮及身份验证由系统/OEM 决定；低版本不适用，不伪造授权。

## Ubuntu 与代码执行

- libraries/terminal 子模块保留唯一会话与 CommandEnvelope。UTF-8 payload 在 Readline 前编码，由同一 Bash session 解码执行；TAB、引号、Unicode、CR、尾部 LF 保真，NUL 入队前拒绝。
- cwd 物理失效时先显式恢复到 `$HOME`，失败不执行用户命令；正常 cwd/export/jobs 与原始键盘 TAB/Ctrl+C 语义保持。code_runner 源文件仍按 LF 约定写入。
- `code_runner` 通过既有 Linux 文件提供者直接写入 UTF-8 源码，`$HOME/` 内部路径投影为该
  提供者支持的 `~/` 路径；PTY 只承载执行命令与输出，避免大段中文源码经命令包装膨胀后截断。
  文件写入失败明确终止，不执行残缺源码；环境和默认产物目录继续由原所有者解析。
- `code_runner_session` 是可见 PTY。Python/pip 新环境使用 `~/.local/share/kiyori/venvs/code-runner/current/bin/python`。尚未迁移时继续使用已有 `~/.code_runner/py/bin/python`。缺失时引导到环境配置，不在运行用户代码时初始化。Node 安装位于 `~/.code_runner/node`；环境信息工具报告实际会话、cwd、解释器、包路径与 rootfs。
- `run_python` 接收原始 Python 源码并以临时文件执行，无需调用方进行 Shell 转义。它与 `run_python_file` 都是非交互批处理：stdin 为 EOF、输出默认 `-u` 无缓冲；需要按键输入或 REPL 时使用 `super_admin:terminal` / `terminal_input`。
- `run_python` 支持可选 `cwd`，只接受非空 Linux 绝对目录路径，拒绝 NUL、换行及 `.`/`..` 路径段，
  并在写入源码或启动解释器前确认目录存在且可读、可进入；路径按字面量引用。省略时仍使用本次产物根的
  `code-runner` 子目录，`run_python_file` 继续保留调用方 cwd 语义。
- `python_flags` 按空白、引号及反斜杠解析为独立参数，再逐项 Shell 引用，不展开变量、命令替换或重定向。接受脚本解释器开关及 `-W`、`-X`、`--check-hash-based-pycs` 的值；交互、`-c`、`-m`、帮助/版本模式、位置参数、缺值、未闭合引号和 NUL 在终端调用前失败。
- Python 文件路径保留 cwd 语义，前导 `-` 按文件处理；结果以真实退出码及 `timedOut` 判断，普通输出中的 Shell 错误示例不改变成功状态。每条命令默认限时 120000 ms，执行超时明确报告并保留已捕获输出；不把本地测试的中断/复用等同于 Android 现场验收。
- venv/探针在稳定 `$HOME` 子 shell 执行；用户相对文件路径保持调用方 cwd 语义。Go/Rust 临时构建使用每调用唯一目录；带引号 here-document 在独立 LF 行关闭。
- 文件型工具共享 Ubuntu 文件系统，Android 文件必须先复制或挂载；ES5 最终表达式与显式 return 继续按各自执行语义处理。
- 随机 OSC 命令 marker 解析真实退出码，FIFO 事件派发保证输出先于完成；超时作用于目标 session，不切用户标签；writer 失败清状态。
- 原终端工具委派共用 `TerminalCommandRunner`，只投影本操作输出，不复制会话 owner。
  runner 按 session/command 身份过滤事件；超时继续收集真实取消完成，调用方取消、流错误或
  消费者关闭则先停止提交流，再向原 owner 取消精确命令。清理在有界 NonCancellable 阶段执行，
  清理失败附加到原错误，不把首错替换成成功或普通取消；实际 PTY/SSH 现场仍单独验收。
- hidden executor 是独立无 PTY 诊断面，限制输出并在超时清理进程组；环境安装捕获一个可见目标 PTY，逐步执行，失败停止，重复确认不重复提交。
- 环境配置展示实际本地/SSH provider、目标身份及工具路径/诊断，分批独立限时检查，缺失、需配置与未知分开；单项超时不会覆盖其他有效结果，用户可以重新检测。
- 环境管理重新检测时清空旧选择和待确认计划，再按入口请求选中仍可操作的项目。组件详情、变更计划与存储记录由聊天和工具箱入口注入的共享抽屉展示，沿用宿主默认高度与手势，正文独立滚动，操作区固定。确认动作在抽屉关闭后执行。
- SSH hidden probe 读取目标登录交互 Bash 初始化，不复制当前 PTY 临时 export 或虚拟环境。自动安装只支持 APT Linux arm64/x64 和 root/免交互 sudo；每一步比对目标系统、架构、UID、HOME、主机和 machine-id 指纹，SSH 断线不得进入本地 Shell，远端负责发出就绪标记。
- Node 官方归档按架构及 SHA-256 固定，已可执行的兼容 Node 和独立升级 npm 不因随附版本差异重装。安装器按 Node 报告的 Linux 架构显式请求 pnpm、TypeScript 及各自的固定版原生包，禁用 npm 自动生命周期脚本，单独执行 pnpm 安装脚本。通过 pnpm 配置接口设置全局 copy 导入方式，确认框说明持久变更和空间代价。项目配置仍可覆盖此项。就绪要求各命令成功退出，含实际编译与 Node 运行。
- 后台任务使用独立递增命名会话并返回 ID；显式后台 timeout 先验证再按协议忽略，省略时不设置限时。
- 新建本地终端会话在用户初始化命令前幂等配置仅属于 Kiyori 公共工作区的 Git 所有权信任：
  `/sdcard/Download/Kiyori/workspace` 与 `/storage/emulated/0/Download/Kiyori/workspace` 两种挂载拼写
  及其 `/*` 子树，不配置全局 `*`、不放宽到其它共享目录，SSH 会话不写本地配置。初始化输出被抑制，
  失败不改变调用方命令或原工作目录初始化的退出状态；git 配置未生效时仍按原错误报告，不伪装成功。

## Rootfs 与工具链

- 新 APK 只包含 Resolute rootfs，Noble 保留在 `libraries/terminal/tools/rootfs/legacy`，不打包。安装路径仍为 `installed-rootfs/ubuntu`，活动 marker 为 `.kiyori_installed_ok`，旧 marker 仅用于一次迁移。
- staging 先验证 release、目录、链接和 executable mode，失败保留旧 rootfs。使用 BusyBox stat 位，不能用 Android host 的 access 检查替代；真实执行另做 PRoot 验收。
- 解包隔离 `umask 022`，防止 app 的 `077` 改写归档模式；这只能证明文件模式保留，不能证明设备执行。
- `SetupScreen` 统一管理 Linux 工具。宿主只在 `KiyoriEnvironmentCatalog` 注入业务配方。`TerminalManager` 共享操作与维护边界，安装记录按真实目标指纹隔离，身份或软件源变化需重新确认。
- Ubuntu 系统包归 dpkg 管理。随包清单及既有外部安装受保护。仅对可证实的本地托管项执行定向升级或移除，APT 再模拟与原计划不符时停止，不执行全局升级或自动清理依赖。
- Node、Gradle 发行包在 `~/.local/opt`，入口在 `~/.local/bin`。模板 Wrapper 持久 ZIP 在 `~/.local/share/kiyori/distributions/gradle`。虚拟环境在 `~/.local/share/kiyori/venvs/<id>/releases/<uuid>` 验证后切换 `current`。根文件系统迁移不复制这些解释器，迁移前单独记录项目依赖。
- 可清理范围为有凭据的旧发行目录与 `~/.cache/kiyori/pip` 下载缓存。用户工作区、办公产物、项目包、外部安装和个人配置不纳入清理。
- `TerminalEnvironmentContract` 固定 Node.js、pnpm、TypeScript 和 Gradle 的安装版本。运行探测按三段数字比较稳定版，达到基线且通过对应功能验证即可使用。OpenJDK 25 仍独立检测。详情分别展示实测版本和内置基线，安装记录不代表当前运行版本。
- 对本地托管工具，稳定版本低于基线且可整体向上更新、依赖已就绪时显示可更新。已有更高版本或无法确认已有版本时，禁止以固定配方覆盖。计划提交时重新检测，写入前再核对各命令的版本或缺失状态，发生变化需重新确认。
- Android 主仓构建、Ubuntu 开发工具、通用 Android/Java 工作区及 Flutter 模板是不同版本合同，不机械统一 Gradle/JDK/Node 版本。
- Ubuntu/chroot/proot 的 `env -i` 入口携带 Android IANA 时区；静态 fake `/proc` fixture 不表示当前启动时刻。
- PRoot 在本地可见、隐藏和 SSH 引导会话中逐项试启动 `/dev`、`/proc` 绑定；不绑定 `/proc/self/fd*`，避免把 tracer 描述符表带入 guest，描述符链接由已接受的 `/dev` 绑定或 rootfs 提供。未通过的参数不加入后续组合，拒绝设备或进程绑定时输出对应诊断。登录握手不读取 `/proc/self/stat`，单个内核接口受限不阻止 Bash 启动。终端就绪不保证全部 procfs 能力。共享启动脚本先按模板去缩进再注入生成的 shell 片段，保证 heredoc 终止符合法；完整启动块经 Bash 语法回归。
- 共享启动脚本在同目录写完并强制刷盘后原子替换；测试不得只验证独立片段而遗漏模板组装，须覆盖登录块语法、heredoc 终止及替换后旧文件内容保持完整。

## 语音服务

- `SpeechServiceFactory` / `VoiceServiceFactory` 各自通过 `SpeechProfileServiceOwner` 持有唯一配置与实例缓存。读配置、替换和 reset 串行，key 包括 profile ID 与构造参数。
- 替换先摘缓存再关闭旧实例，异常记录并传播，不返回已关闭实例、不切供应商；直接 create 的实例由调用方释放，本地 STT lease 和唤醒边界保持。
- `SpeechServiceProfilesPreferences` 初次建立时，仅在旧 TTS DataStore 没有已保存 key 的情况下建立“默认配置”/系统 TTS；已有配置迁为 `legacy-tts-profile` 并保留端点、音色、规则、速率和音高，不覆盖 profile 列表。
- Next 原公共服务无法连通，已删除新建预设；已有 HTTP profile 不重写。HTTP `DIRECT` / `OFFSET_PERCENT` 模板语义保持，`1.0x` 在后者编码为 0。
- 豆包账号由 `DoubaoAccountRepository` 唯一持有，以 AndroidKeyStore AES-GCM 加密写入 no-backup 目录；浏览器导入需用户主动触发，不读取系统外部浏览器。STT 与网页 TTS 共用该 owner，详见[文字转语音](speech_synthesis.md)。

## 记忆图谱

`com.kiyori.capability.ai.memory` 持有 UUID、标题、文档/主标签分类与边的 ID/端点/权重/跨文件夹事实。
MemoryRepository 继续持有 ObjectBox、记忆/知识分类、归档、检索与派生向量；UI 后台映射颜色，
只在关系视图构建前 200 项图谱。空间和角色绑定不变，默认列表便于审阅与整理。
新增 ObjectBox 元数据保持旧 ID；JSON v2 备份保留文档块和归档并接受 v1 输入，不携带向量或凭据。
模型与内容指纹定义向量有效性，不能仅比较维度；详见[记忆与知识架构](../architecture/memory_knowledge.md)。
