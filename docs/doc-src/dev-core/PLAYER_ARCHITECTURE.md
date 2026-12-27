# 播放器架构

全屏画面横向滑动将临时目标投影到底栏进度与时间，不提前 seek；正常松手立即提交并同时隐藏控制层、反馈及常驻进度线。取消、多指接管、锁定或换片清除预览而不提交。
弹幕使用逐帧媒体时钟，正常播放只以至多 5% 的速度变化消化采样误差；迟到快照、暂停和缓冲不向后重置绘制位置，明确 seek 和新加载才能重定位。播放快照停更一秒时冻结。
长按加速、精确定位、章节进度和进度条缩略图默认开启；已有用户显式设置保留。缩略图仍受同一 demuxer 缓存和本地安全提取条件限制。
哔哩画质选择由请求提供实际可用选项及解析闭包，`PlayerSession` 串行替换当前加载：解析期间继续旧视频，提交时取最新位置并保留暂停、倍速、队列、弹幕与 Surface。切换仍受网络和解码首帧耗时影响，无可见停顿须现场验收。

Kiyori 只有一套播放器运行时。全屏、Browser 悬浮、外部视频、设置、媒体候选与下载动作都调用既有所有者，不创建第二个 Browser、播放器内核或下载数据库。

听视频沿用当前加载，只关闭视频输出并交接到现有音乐页，字幕按原时钟投影；内部协议、临时队列
与返回行为见[音乐收听契约](../architecture/music_player.md#视频收听与字幕投影)。本地文件进度条不投影
demuxer 预读缓存；拖动和长按反馈在抬手/取消/换片立即清空，双击播放切换不显示中心提示。

## 参考来源与取舍

| 固定参考 | 采用内容 | 不采用内容 |
| --- | --- | --- |
| `kiyori-android@24a2dfa91f0a4166dc58e5c4732d11861173f766` | 视觉与候选展示 | 在多个所有者间转移可变引擎、重新加载远程媒体、页面暂停/恢复钩子 |
| `mpv-android-anime4k@32f5f16988c1b2d5979eef692695bdef7232b7eb` | 经验证的 mpv 选项、着色器、精确 seek 与有界缓存 | 关闭 TLS 验证、静默尝试多个解码策略、第二媒体库或下载存储 |
| `hikerView@5de8809049e4710471f9f42642e54550ecf5dbe3` | 原 URL、请求头、Range 与 HLS 证据 | 独立代理/缓存体系；Browser 已有下载所有者，mpv 已有缓存所有者 |

捕获的 Range 是某次浏览器传输证据，不是可以重放到播放器的固定请求身份。Kiyori 自己的应用代理桥接见 [网络路由](../contracts/network_proxy.md)。

## 进程与所有权

| 所有者 | 职责 |
| --- | --- |
| 主进程 `PlayerSession` | 活动请求、展示状态、播放快照、显式队列、章节、预览、Surface lease、附加资源与定时暂停；不构造 mpv、不打开媒体 descriptor |
| 主进程 transport resolver / `PlayerMediaStreamBridge` | HTTP(S) 路由与 loopback 传输 |
| 非导出 `:player` 的 `PlayerRuntimeService` | 一个 HandlerThread、MpvPlayerEngine、PlayerMediaResolver、content descriptor 与远端 Surface wrapper |
| `MpvPlayerEngine` | 唯一可导入 `MPVLib / MPVNode` 的生产源文件，管理所有 mpv/JNI 调用 |
| `PlayerSettingsStore` | 播放器偏好，不由设置页面直接写 mpv property |

oneway AIDL 消息携带 runtime generation、command ID 与单调 event sequence。`FILE_LOADED` 发布轨道/容器 metadata，只有 `PLAYBACK_RESTART` 才标记实际输出就绪。

### 预览提取

番剧复用同一 owner，通过可选 `PlayerMediaRequest.externalAudioUri` 携带分离音轨。音视频
共用一次 PLAYER 路由决策，代理时分别使用已有 bridge；load 清空旧外部音轨后追加新音轨。
在线选集的内存解析回调由 PlayerSession 在切集时执行，关闭、新播放与运行时异常按代际取消。
详情见[哔哩番剧](../contracts/bilibili_bangumi.md)。

独立单线程 thumbnail executor 对本地文件或 SAF 复制句柄使用 `MediaMetadataRetriever.OPTION_CLOSEST` 提取目标帧，并限制输出大小；设备不支持的解码明确返回失败，不静默换提取器。网络视频按唯一 demuxer 的实际 `seekable-ranges` 核对目标，部分缓存也可通过 `dump-cache` 导出小片段到 `cacheDir/player-seek-preview`，不另开远程连接。
片段起点先用 mpv 缓存关键帧探针对齐，避免把请求起点误作重基起点；探针临时禁用 AB 循环并在 `finally` 恢复全部属性，保留播放位置。主进程使用 100ms 分桶、有界图片缓存、单个 IPC 与最新目标合并；拖动首次立即请求，正常超时/不可用明确结束加载。片段仅在实际解码前准备，解码后释放。

最多保留一个活动提取和一个最新 pending，每秒两个位置桶，AIDL 返回最大 320px Bitmap。过期、活动、关闭及异常退出残留都按规范私有目录清理。

## 设置应用与目录

音乐沿用同一 PlayerSession/mpv，增加 `AUDIO_ONLY` 无 Surface 路径；主进程媒体前台服务与 Android MediaSession 负责系统控制。音乐队列、音量、循环与视频偏好独立，视频占用后保留音乐现场并要求手动恢复。`music_*` AI 工具同样委托此 owner；详细边界见[音乐架构](../architecture/music_player.md)。

- 初始化与 load 先应用 broad rendering profile，再应用独立解码、seek 等属性，使专用设置保持最终所有权。
- 初始化记录已应用值，首 load 不重复写相同属性。更换 profile 使包括 shaders 的属性缓存失效，再应用专用值。
- 活跃设置可更新渲染、解码、seek、字幕、音量、shader；网络缓存按请求快照，播放中不能替换缓存所有者。
- 视频设置按播放/队列、手势/进度、画面/Anime4K、网络/缓存、保存/下载、窗口/后台分组，
  “播放体验”提供字幕、声音、弹幕、界面四个详情入口。详情采用应用设置主题与分组卡片；播放面板
  保留原面板容器，两者共用同一内容和 store。详情不重复根页连播选项，不维护第二份偏好。
  根列表和详情分别持有滚动位置，打开另一详情从顶部开始，返回恢复根列表位置。
- 截图与视频目录是可选 SAF tree。未单独配置时，动作执行时解析实际 Browser 下载目录，不复制第二份设置。
- 单独视频 tree 冻结到请求并使用既有内部引擎，因为系统 DownloadManager 不支持任意 SAF tree；直链 staging 完成后移动，M3U8 包留在应用下载目录。
- 释放持久 tree 权限前同时检查 Browser 设置、两个播放器目录与所有保留任务。
- 重力旋转使用 `FULL_SENSOR`，关闭后恢复默认 sensor-landscape；开启时手动旋转禁用并提供对应无障碍说明。横竖屏底栏保留九项独立等分槽位，左侧两项固定为超分与插帧，弹幕入口置于顶栏；竖屏顶栏按可用宽度自适应图标槽宽（最小 36dp、高度固定 48dp）避免窄屏溢出。
- 全屏错误态使用错误卡片提供「重试」「诊断日志」「返回」明确恢复路径；顶栏网速与电量 1 Hz 采样仅在控制栏可见且生命周期处于 `STARTED` 时在 `Dispatchers.IO` 执行，控制栏隐藏或后台时零采样。

### 超分体系与 GPU 光流插帧

- 内置超分着色器统一位于 `apps/android/src/main/assets/shaders/`，涵盖经典 Anime4K（A/B/C 及 A+/B+/C+）与 Kiyori 自研全场景旗舰套件（`Kiyori_Chroma_Guided_Edge.glsl`、`Kiyori_Deband_Dering.glsl`、`Kiyori_FSR_EASU.glsl`、`Kiyori_FSR_RCAS.glsl`、`Kiyori_SSim_Cinema.glsl`、`Kiyori_CAS_Detail.glsl`），所有着色器哈希与许可证标记受 `ci/test/test_player_assets.py` 锁定校验。
- GPU 光流插帧（`libkiyori_vfi.so`，VFI v3 防撕裂管线：4×4 抗混叠共享内存 Scharr 乒乓金字塔、9 点结构双向光流与时间惯性预测、两轮矢量中值/边缘屏障滤波、逐相位精准流场投影、全分辨率 2×2 边界吸附合成、异步零阻塞 SSBO 统计回读与超分协同降载/防二次过锐化）在 `:player` 进程由 `PlayerFrameInterpolationPipeline` 承载，mpv 零拷贝输出至内部 `SurfaceTexture`（结合 `getTimestamp()` 锁定节拍），插帧后呈现至展示 `Surface`；可与超分着色器并行工作，热切换档位保留帧缓冲不黑屏。
- 播放器同时提供统一 `PlayerSettingsStore` 持有的画面调色均衡器（亮度/对比度/饱和度/伽马与预设）以及会话级 A-B 区间循环与逐帧步进（`frame-step`/`frame-back-step`），新加载媒体自动清理 A-B 循环。
- 关闭管线时必须按顺序：置原子关闭标记 → 注销 `OnFrameAvailableListener` → 终止并 `join` 帧信号 `HandlerThread` → 调用 `nativeDestroy` 释放 C++ `VfiEngine` → 释放 `Surface` 与 `SurfaceTexture`，防止排队回调在析构后访问悬垂指针触发 `SIGSEGV`。

## 展示与 Surface 状态机

### 字幕、音轨与弹幕

功能参考 `xiaomiao-player@baf5bf42`，Compose 布局独立设计；采用与差异见
[源码对照](../../TODO/kiyori_browser_product_completion/22_video_player_experience.md)。

- `PlayerSubtitleStyle` / `PlayerAudioOptions` 经既有 Parcelable config 到 mpv；ASS 默认 `scale`，显式覆盖使用 `force`，同名加载为 `exact`。
- 外部轨道通过新增的有类型 AIDL 操作加载、移除、调延迟，携带 loadCommandId；`:player` 独立持有 descriptor，旧 fd 到新媒体 FILE_LOADED 后释放。新媒体归零延迟与 aid/sid 选择。
- `PlayerSession` 持有 `PlayerCompanions`，它只管理弹幕数据、来源、加载代际与延迟。`PlayerDanmakuLayer` 消费同一进度，不创建第二播放器。
- 本地 XML/JSON 与网络读取有容量上限；后台解析和排版，渲染仅查询当前时间窗。普通行独占可用时间，暂停/seek/倍速按媒体时钟投影。
- 弹幕设置与番剧入口共享 `PlayerDanmakuSettingsUi` 和原设置 owner，按来源、显示、样式、屏蔽分组。
  JSON 关联来源保留 BiliBili/Gamer 标记，B 站 XML 具有明确来源；来源开关、类型、去重和屏蔽在排版前过滤。
  字重、描边、彩色与透明度参与真实 Canvas 绘制，区域 0% 不绘制；字号 10–48sp、持续 2–16 秒、行距 0–200%。
  关闭倍速跟随后按当前速度换算媒体窗口，保持实际显示时长；海量模式允许重用占用行，逐帧最多 256 条，普通模式 128 条。
  样式预览使用同一绘制层的本地样本。屏蔽编辑器逐条校验正则后更新原同步账本，恢复默认确认后保留屏蔽词与服务器/凭据。
- 哔哩请求携带 cid 与在线字幕 loader；切集重新解析对应来源。网络字幕在私有缓存中临时物化为 SRT，关闭会话清理；没有新增下载库或凭据存储。
- 字幕/音轨导入失败单独发布 companionError，不把播放中视频标记为失败。文件选择和网络结果在主进程核对 request ID，内核操作再次核对 load ID。
- 所有面板只投影状态。横屏约 42% 宽的留边侧抽屉、竖屏最多约 60% 高的居中弹窗共用同窗口覆盖容器，不以独立 Dialog 改变沉浸式窗口安全区；子页 Back 优先，开启期间禁止控制栏自动隐藏。标题和关闭固定，正文独立滚动；面板使用超分/倍速暗色体系，设置详情使用完整设置字体、分组和应用主题。
- 下载由播放器自身确认当前请求，再经 `PlayerDownload` 将原 URL、请求头、MIME、目录与伴随音轨交给原下载派发器；系统引擎保持自身所有权，SAF 与分离音轨明确使用内部引擎。来源提供的试看限制随请求保留。
- 系统小窗由 `PlayerFloatingService` 唯一承载，覆盖所有内置播放器支持的视频来源；复用同一弹幕、请求与 Surface lease。窗口只放关闭、恢复、播放、seek、可用下一集及缩放，完整工具通过恢复播放器使用。画面二维拖动只移动，不执行 seek。
- 小窗窗口、黑底、覆盖层与视频输出统一 8dp 圆角；硬件加速窗口内的 `TextureView` 投影原 mpv 输出，
  全屏保留 `SurfaceView`。纹理的 UI Surface wrapper 仍按原租约注册/更新/撤销，销毁后释放，不重新打开媒体。
  小窗控制层参考全屏的时间行、进度行、底栏顺序，复用 `PlayerControlGeometry` 的 28/24/48dp 行高及 36/28dp 播放/快进图标规格。
  以 360×202.5dp 为参考画框，所有控件、间距、文字、轨道/圆点、手柄与底部4dp留白使用
  `min(width/360, height/202.5)` 同比投影；不使用固定48dp底栏、图标下限或窄窗隐藏侧键断点。
  三键在底栏对称排列且播放水平居中，进度在其上方贯穿宽度，缩放手柄在最右；同一宽高比下相对位置/大小不变。
  触摸槽位随比例缩放，显式限制 Compose 最小触摸扩展，防止跨区抢事件；下一集在顶栏中央，缩放另有无障碍动作。
  控件隐藏时仅保留贴底细进度线，不留底栏占位或seek热区；显示控件后恢复底栏上方的同比轨道。
  按下冻结轨道屏幕几何及时长，草稿抵抗周期进度更新，松手一次 seek，
  取消/多指/销毁/媒体代际变化不提交。隐藏时仅显示细线；未知时长、加载与错误不接受 seek。
- 视频覆盖控件、弹层与小播放器统一白色图标，禁用状态降低透明度；选中状态使用背景与勾选，不依赖彩色图标表达。
- 倍速与超分使用相同两行文字规格，下面显示当前值；侧边三键及解锁固定无衬底，按钮背景偏好仅控制全屏返回与旋转。
- 全屏 Anime4K、倍速、自定义倍速及播放诊断复用 PlayerPanelFrame；没有独立窗口改变 Insets。侧键中心锚定完整画面，锁定前后使用相同 48dp 热区与 26dp 图形；短横屏底栏预留侧边空间。传输控件视觉尺寸为 22/28/36/28/22dp，九个槽位仍等分。
- 弹幕图形取用 `xiaomiao-player@baf5bf42` 的 `player_danmaku_buttons.dart` 与 `danmaku_off.svg` 路径，上游注明 Kazumi 来源（GPL-3.0）；Kiyori 改为全白、单入口打开设置，不复制其双按钮布局。

展示状态只有 `BROWSER_ONLY / FLOATING_PLAYER / FULLSCREEN_PLAYER`。

小窗使用系统 overlay 与 mediaPlayback 前台服务；权限成功后才从全屏交接，自动浏览器接管须已有授权。
全屏启动请求由 PlayerSession 集中消费，不能依赖浏览器是否挂载。后台小窗继续播放，锁屏、耳机拔出与
音频焦点丢失暂停；关闭、系统撤权及服务异常销毁清理当前小窗播放。普通全屏后台策略保持原义。
尺寸策略使用系统安全区、媒体显示比例、手机/平板宽度约束；自由位置不吸边，旋转按相对位置重投影。
详细设计及现场验收见[视频自由小窗](../../TODO/kiyori_browser_product_completion/23_video_floating_window.md)。

一个新 request ID 最多执行一次 `loadfile`。悬浮与全屏切换保留同一请求、进度、时长、pending seek、暂停/速度、完整缓存状态、load/runtime generation、PID、内核和 demuxer 缓存；只解绑旧 Surface 并绑定新代际。owner token 防止旧 Surface 的迟到销毁影响新 Surface。

悬浮 → 全屏 → 悬浮 → 关闭不调用 WebView loadUrl/reload、页面重建、重新嗅探或 JavaScript 媒体控制。网页自己的媒体继续独立运行。关闭立即投影 `BROWSER_ONLY`，原生解绑和关闭随后结束。

### 自动悬浮的文档身份

WebSession 持有 credentialDocumentToken、应用导航 pending-start token、最近 onPageStarted URL 与自动悬浮 consumption token。接受候选时记录文档身份与手动/自动来源；自动启动要求页面完全加载且候选属于同一 token。

关闭、自然完成或全屏 CLOSE 不重新消费旧文档候选；手动播放仍可用。导航前轮换 token 并清候选，匹配的 onPageStarted 消费 pending 后才接受完成回调，后续回调还需匹配最近 URL。

`onReceivedSslError` 没有主帧身份，可能早于 onPageStarted，只负责取消无效证书；文档 SSL/loading 状态由匹配主帧的 onReceivedError 持有。

### Surface 与适配

固定 mpvlibAndroid 生命周期：detach 写 `vo=null / force-window=no` 并释放 native window，attach 恢复 VO 与 `force-window=yes`。没有可复现 native 源码制品证据时不替换该顺序。

FIT 重置 aspect override 与 panscan，CROP 使用 panscan，STRETCH 使用当前已接受 Surface 的宽高比；resize 重应用 STRETCH，不用显示器尺寸猜测实际窗口。

### Seek 与反馈

相对快进/快退统一经过 `PlayerSession.seekBy()`，片头负目标先夹紧为0，非有限当前位置不下发；
绝对 `seekTo()` 继续校验有限非负目标并按当前时长夹紧片尾，不能因片头快退触发参数异常。

拖动在 UI 保留草稿，抬起提交一次，取消不提交。当前 runtime/load 接受命令后 PlayerSession 立即投影目标，旧周期进度不能覆盖。

进度条的蓝色已播放段与灰蓝缓存段分开投影。`bufferedPositionSeconds` 由唯一 mpv 的
`demuxer-cache-time` 经周期 Parcelable 快照传递，普通缓存只画真实当前位置到观测末端；
已证明完整缓存使用原完整缓存范围。无数据、非有限值、无时长和 pending seek 不画缓存，
拖动草稿不改变真实缓存起点；不增加网络请求或下载任务。属性语义见 [mpv 官方手册](https://mpv.io/manual/stable/#command-interface-demuxer-cache-time)。

手势在首次按下时排除顶部与底部保护区，保护区取 24dp、系统手势 Insets 和忽略可见性的
状态栏/导航栏 Insets 的较大值；边缘起手整段不消费，也不创建长按/双击任务。已被其他
控件消费的手势取消，不提交残留 seek。

一个 load 最多一个 seek 在途。后续动作合并为最新目标，匹配 `MPV_EVENT_SEEK → MPV_EVENT_PLAYBACK_RESTART` 完成后再提交；Surface/VO 内部 seek 只记录诊断，不进入用户 seeking 或消费未来目标。新媒体、关闭、死亡和错误清理 pending。

长按加速与恢复反馈各显示一秒，不写速度记忆。准备指示延迟 160ms，避免快速首帧闪烁。完整手势契约见 [媒体与下载](../contracts/media_downloads.md)。

## 媒体请求

- 保留原网络 URL 和观察身份；`:player` 写 `http-header-fields` 前不区分大小写移除 Range、Accept-Encoding、hop-by-hop、Sec-CH-UA 与 Sec-Fetch-*。
- Origin、UA、Referer、Cookie、Accept 和未知 end-to-end 认证字段存在时保留；活动 byte offset、编码、连接 framing 与 seek Range 由 mpv/FFmpeg 管理。
- content URI 只打开一个只读 ParcelFileDescriptor，生命周期与请求一致；file URI 解析原路径。
- 外部 ACTION_VIEW 创建新请求，Activity 重建复用原 ID。本地视频仅对同目录、规范化系列名一致的条目建立自然数字排序队列；网络默认单项，除非调用方明确给出有序队列。
- MIME、后缀是证据，真实 video DOM 高于误导音频后缀。blob、MSE、WebRTC、DRM 仅为不可执行线索。
- FILE_LOADED 发布格式、视频/音频 codec、视频轨数、hwdec、像素格式和所选 codec-profile。稳定 VIDEO_RECONFIG 只刷新轻量身份，相同快照不重发，不重建轨列表或重做缓存资格。
- 空白、no、none 的 hwdec-current 表示无活动硬解。实际 demux/轨道是诊断权威，不能由 URL 推断。

## 诊断

`PlayerDebugLogBuffer` 是唯一全屏日志视图所有者。新媒体清旧段，主进程记录 session/command/Surface；引擎在初始化前设置 `msg-level=all=warn,ffmpeg=info,demux=info`，原生日志经有序 AIDL 返回，不逐 250ms 记录进度。

- 上限 2,000 条，记录丢弃数量；追加时赋 sequence 与 topics，UI 有界采样 revision、倒序懒加载，过滤不重分类全缓存。
- 诊断共用暗色紧凑面板，固定头、分类过滤与操作底栏；可展开概况与日志共享剩余滚动区。Back 回到播放工具，关闭收起覆盖层。清空二次点击确认，复制/导出按时间正序，输出到 `Download/Kiyori/exports`。
- 保留所需 scheme、host、port、path shape；移除 query 值、header 值、Cookie、Authorization、标题与私有本地路径。
- 报告包含应用/设备版本、generation/PID、展示、Surface lease、解码、Anime4K、轨道与可见错误。
- 播放器在串行 Handler 注册一次网络回调，250ms 合并突发，只发布变化事实；每 load 记录请求开始快照，导出记录主进程当前快照。
- 区分 active 与 process-bound/effective 网络，记录 transport 类型、验证/计费/门户/后台限制、Private DNS 有无、IPv4/IPv6 DNS 与路由数量、absent/static/PAC 类型；不记录 IP、DNS 名、代理地址、接口名或 network handle，也不绕过 VPN。
- 请求诊断记录头数量、字段名及 Range 是否交给 mpv，不记录值。DNS/TCP/TLS/HTTP 原生证据优先于泛化 loading failed；END_FILE 使用字符串 reason 与可选 file_error。

### 能力探测

初始化成功后只查询一次必需的 mpv-version、ffmpeg-version、protocol-list、demuxer-lavf-list、decoder-list。hwdec 从 `option-info/hwdec` Node 读取，choices 可选；缺失时如实表示 unknown，结构错误额外告警，不把未知解释为已确认空列表。摘要保留该证据，完整列表不经 Binder 传输。

## 在线缓存

所有策略显式使用 `cache=yes / cache-pause-initial=no / cache-pause=yes / cache-pause-wait=1.0`。

| 策略 | 前向 | 后向 | 时间 | 会话磁盘缓存 |
| --- | ---: | ---: | ---: | --- |
| COMPACT / 省流模式 | 64 MiB | 32 MiB | 60s | 无 |
| BALANCED / 智能均衡 | 128 MiB | 64 MiB | 180s | 无，新安装默认 |
| LARGE / 流畅优先 | 256 MiB | 128 MiB | 300s | 无 |
| FULL_VIDEO / 完整缓存 | 256 MiB | 128 MiB | 初始 300s | loadfile 前准备 |

### 完整缓存资格与完成

同一 mpv 请求使用私有、打开即 unlink 的会话缓存。FILE_LOADED 后须同时满足：网络 demuxer、有真实视频轨、实际格式非 HLS/DASH、有限时长不超过四小时、完全可 seek、file-size 为正且不超过 20 GiB、可用空间至少 `file-size + max(1 GiB, ceil(file-size * 0.15))`。

资格不读取 stream-start/end、URL 后缀或 demuxer-cache-state。不合格时关闭磁盘缓存、只清理已验证会话目录并记录原因；保留该策略自身 256/128 MiB、300s 基础缓冲，不更换策略。

激活后 cache-secs 为时长加 60s，packet metadata 预算按时长限制在 128..256 MiB 且不缩减原基础值。demuxer-cache-state 最多 1Hz，区分 AVAILABLE/UNAVAILABLE/MALFORMED，后两者不是完成证据。

实际 file-cache-bytes 独立受 20 GiB 上限约束；剩余空间最多每五秒检查一次，512 MiB 为硬停止条件。只有 `bof-cached=yes + eof-cached=yes + 恰好一个 seekable range` 能首次证明 COMPLETE；同会话后续短暂未知或不完整快照不能撤销已成立事实。

替换、关闭、销毁和下次初始化只清理规范 `noBackupFilesDir/player/mpv-session-cache`，拒绝越界或 symlink；预览片段同样限制在 `cacheDir/player-seek-preview`。缓存不是离线库。

## Native 与错误传播

mpv AAR 是显式 Gradle 输入，构建前验证 classes.jar 与完整 native 集，构建后扫描 DEX 中的 binding 与 engine。精确成员与符号见 [native 栈](PLAYER_NATIVE_STACK.md)。

每个 JNI 入口将 LinkageError 转为 MpvRuntimeException 并显示命令失败；native 信号退出由 Binder death 与 ApplicationExitInfo 诊断。主进程和 WebView 不在播放器进程内，不自动换内核或重连。

每次显式连接独立持有绑定、死亡通知、命令和事件序号。断开时主线程先移除当前连接，再注销死亡通知、
归还该次绑定。迟到的绑定结果只释放自己的注册，旧连接的就绪和断开通知不能影响下一次连接。
服务在首次网络采样前登记观察者。同一网络复用一次能力查询，首次采样失败会注销回调并保留原始错误。
销毁期间不再发布就绪，网络观察只记录脱敏诊断，不改变进程网络绑定。

自然完成读取 eof-reached，loop-file 保持关闭，由 PlayerSession 决定队列下一项与末项动作。END_FILE 也可能因替换/停止产生，不能直接视为自然完成。
