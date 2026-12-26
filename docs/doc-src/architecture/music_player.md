# Kiyori 内置音乐播放器架构与移植方案

封面与歌词共用同一层晨雾和封面取色背景，顶栏与底部五键胶囊只采样背景。歌词、进度和播放控件在采样层外。
关闭动态取色时保留晨雾。液态玻璃、降低透明度和省电回退沿用全局外观配置。

## 音乐 2.0 协议、发现广场、沉浸播放与 AI 工具升级（2026-12-17）

- **LX Music 2.0.0 完整 ABI 与持久化隔离会话**：`assets/music/lx_bridge.js` 与 `:music_script` 隔离进程 `MusicSourceService` 补齐标准 `lx.utils`（纯计算加密/编码/压缩原语：`buffer.{from,bufToString}`、`crypto.{md5,randomBytes,aesEncrypt,rsaEncrypt}`、`zlib.{inflate,deflate}`，严格白名单且零 IO/宿主权限）、`lx.currentScriptInfo` 及 LX 沙箱防篡改锁死（`__musicConfigure` / `__musicLockdown`）；单脚本上限提升至 512 KiB。跨进程 IPC 经 `MusicSourceIpc` 采用 64 KiB UTF-8 字节分片与逐片确认（双向覆盖脚本、请求响应与轮询状态），避免 Android `Messenger` oneway Binder 异步缓冲区（~508 KiB）和 UTF-16 膨胀触发 `TransactionTooLargeException`；单步执行 watchdog 为 12 秒，QuickJS 入口通过 `callFunction`（`JS_ParseJSON`）直传结构化参数。`MusicSourceClient` 按脚本 SHA-256 指纹复用已初始化的常驻隔离会话，保留握手态（如 `/lx/init`）并减少切歌延迟；音源切换/更新/移除立即失效旧会话。`MusicHttp.sourceResponse` 支持遵循 `follow_max`（上限 5）的公开 HTTPS 重定向并每跳校验公网地址、跨域剥离鉴权头；`MusicWorkspace.resolve` 补齐 LX v1/v2 双规范 `musicInfo`（含 `id`/`songmid`/`hash`/`copyrightId`/`strMediaMid`/`interval`/`meta`），音源设置新增一键脱敏连通性测试。
- **网易云协议修复与多平台发现/排行榜**：新增 `MusicNeteaseCrypto` 实现标准 EAPI（真路径 `interface.music.163.com/eapi/...` + 规范客户端 `header`/Cookie）与 WEAPI（双层 AES-CBC + 1024-bit RSA）。网易云歌曲搜索由已失效的 `/api/search/song/list/page` 切换至 EAPI `/api/cloudsearch/pc`；网易云歌单/榜单优先走 `eapi /api/v6/playlist/detail` + `weapi /api/v3/song/detail` 分页加载完整曲目。新增 `MusicDiscoveryApi` 提供网易云/QQ/酷狗/酷我四平台发现歌单广场、70+ 官方排行榜目录与榜单分页曲目、实时热搜榜与输入防抖搜索联想；歌单导入页支持识别四平台分享链接与纯 ID。
- **默认搜索音源与 UI 美学升级**：`MusicWorkspace` 在原加密设置中新增 `search.defaultPlatform`（可选 `all/wy/tx/kg/kw/mg`），可在设置页与搜索框音源下拉菜单一键设置；浏览顶栏新增单点快捷频道胶囊栏（搜索/发现/榜单/我的/历史/导入/本地/下载），歌单导入页新增一键剪贴板粘贴解析，发现广场支持骨架屏与触底自动翻页，排行榜新增当前榜单概览卡片与随机播放，「我的列表」新增时长统计与重复曲目扫描去重（`MusicPlaylistDuplicates`），列表行新增 `HR`/`SQ`/`HQ` 音质能力徽章与收藏标记。歌曲页升级专辑封面动态取色（`MusicCoverPalette`）驱动的流体氛围渐变背景、逼真黑胶唱盘与联动唱臂、圆角封面双击播/停与下拉收起、宽屏/横屏双栏歌词布局、带前奏呼吸脉冲与距离层次渐隐的三轨歌词、以及迷你底栏左右滑手势切歌。
- **歌词交互**　歌词与播放控制共用背景，文字在视口上下边缘逐渐淡出。长按歌词可预选该行并打开摘录抽屉，也可从「更多」进入摘录。点按定位沿用播放设置，关闭点按定位后仍可长按。调轴、翻译与罗马音使用播放设置，歌词下方不再常驻工具条。
- **同窗口零闪烁底部抽屉**：`MusicPlayerPage` 内置 `MusicOverlaySheetHost`（基于共享 `KiyoriDraggableBottomDrawer` 在同一 Window 渲染队列、菜单、下载、评论、音质、定时、设置、词句摘录与去重抽屉），支持返回键拦截与 `closeThen` 抽屉衔接，`MusicPlayerSettingsDrawer` 内部子页（桌面歌词）通过单抽屉 `AnimatedContent` 切换；同时 `KiyoriDialogOwnsScrim` 清除系统 `FLAG_DIM_BEHIND` 并关闭默认窗口淡入淡出动画，彻底消除底部抽屉唤起与回退时的页面闪烁。
- **AI `music` 工具包 2.0**：`extensions/music.ts` 保持既有全部动作向后兼容，`capabilities` 暴露默认搜索音源、当前倍速、睡眠定时与曲库计数；`search` 省略 `platform` 时遵循用户默认搜索音源并支持 `all` 聚合及 `song/playlist/album/artist` 四类型；新增 `discover`（榜单/榜单曲目/发现歌单/热搜/展开有界 `catalog_ref`）、`comments`（公开热评/最新评论）与受控 `manage_library`（收藏/取消收藏、新建/重命名歌单、增删歌单曲目，不删除本地文件或歌单）；`lyrics` 新增 `romanized` 轨道；`control` 新增 `speed`、`sleep_timer`、`move` 命令。设备端出声、真实音源解析与全交互视觉仍需真机验收。

## 视频收听与字幕投影

视频耳机入口复用 `PlayerSession` 和 `MusicSongPage`，不创建第二播放器或音乐曲库记录。
`isVideoListening` 标识临时条目：原媒体请求保留 headers、WebSession、独立音轨、load 身份，
mpv 命令确认 `vid=no` 后才进入 `AUDIO_ONLY` 并由 UI 导航至原音乐宿主。
Surface 沿原 lease 分离，返回视频必须等待分离完成；恢复原视频轨道后重新获取全屏 Surface。
普通视频重选必须重新加载，不能把相同 requestId 的听视频现场误当成普通画面复用。

听视频的根 Back 收起音乐模态页，复用 Shell 保留的来源页面状态；不新建来源栈，也不停止音频。
队列、设置和导航抽屉优先关闭；普通音乐歌曲页仍先返回音乐列表。主动返回视频在运行时 ACK
且 Activity 成功启动后直接收起音乐模态页，不能根据已恢复的旧音乐队列重新计算 Back。
MainActivity 消费一次性音乐入口 action，避免配置重建重放已经返回的导航。

听视频保留原视频队列，音乐投影只有当前一项、单次播放；之前的音乐队列保存为挂起状态，
返回/关闭时恢复。临时条目不能进入音乐快照编码，也不能插队或重排，不能被普通 `playMusic`
重新解释为缺少授权的直链；重新选择真实音乐仍沿原解析链。听视频改速不写入独立音乐倍速偏好。

歌词消费 mpv `sub-text`，通过原 250ms 播放快照传输，仅收听期间读取，最多 16 Ki 字符/当前句。
当前字幕随 mpv 的暂停、seek 和字幕延迟更新，seek 待确认时清空旧句。歌曲页和桌面歌词共用这一事实，
不复制完整字幕库；图片字幕/烧录文字没有文本转换能力。无内嵌字幕且请求含在线来源时，沿原字幕
下载/导入生命周期选择中文优先轨道；取消与 requestId 校验阻止迟到结果污染下个媒体。
通知点击进入现有音乐宿主，音频焦点、停止、暂停仍归 `MusicPlaybackService`。

本次内部 Binder 接口在原 AIDL 末尾追加切换命令，携带 runtime generation 和 loadCommandId；
前后台进程同 APK 更新，无外部公开调用者，不改变持久格式。设备上的字幕解码、焦点与 Surface
交接仍须独立验证，详见[视频专项](../../TODO/kiyori_browser_product_completion/22_video_player_experience.md)。

## AI 音乐脚本与能力桥

`extensions/music.ts` 是内置 `music` 脚本的源码，编译后的 `extensions/music.js` 与
`apps/android/src/main/assets/packages/music.js` 保持一致，并进入生产白名单。默认启用，沿用扩展的
工具授权与停用机制。脚本只有协议说明和转发；`Tools.System.music.request` 调用原生
`music_library`，由 `StandardMusicLibraryTools` 适配既有 `MusicWorkspace` / `PlayerSession`。
脚本不请求音源网络、不持有密钥、不创建播放器或持久曲库。

| 操作 | 契约 |
| --- | --- |
| `help` / `capabilities` | 说明工作流，读取五平台与当前音源支持的动作/音质；不返回原始脚本、音源链接或作者元数据 |
| `search` | 单一明确平台，默认 `wy`；其余 `tx/kg/kw/mg`，关键词 1–200 字符，页码 1–1000；使用原目录服务，不自动聚合或跨平台替换 |
| `library` | 分页读取收藏、历史、自建列表与其中歌曲；不扫描第二份本地曲库，不修改列表 |
| `play` / `enqueue` | 使用查询返回的 1–50 个 `track_ref`，替换或追加同一音乐队列；保留音量/循环模式和全局音质，播放前核对音源能力，不自动降质 |
| `status` / `queue` | 当前状态与有界队列投影，列表每页 1–50 项，`entry_id` 标识具体条目；不返回原始媒体地址或平台内部 JSON |
| `lyrics` | 读取原文/翻译，首次可省略曲目以读取当前歌；UTF-16 偏移分页，默认 4000、最多 8000 字符；后续使用 `lyric_ref` 与 `next_offset` |
| `control` | 暂停/恢复/停止/上下首、按条目 ID 选曲/移除、定位、音量和五种循环模式；无下载、账号、源管理或曲库写入口 |

引用表归 `MusicWorkspace`：最多 256 个歌曲引用、总计 2 Mi 字符元数据、每曲最多 32 Ki 字符，
30 分钟或进程退出后失效。每页最多 50 首与当前歌曲可同时容纳；不返回因本页发布而立即失效的引用。
歌词快照最多 8 份、合计 2 Mi 字符、5 分钟；原文不截断，超容量明确失败。
分页切点避开 UTF-16 代理对；返回 `complete/next_offset/total_chars`，无歌词返回 `available=false`。
歌词首次读取捕获具体曲目，后续沿同一快照分页，用户切歌不会改变正文；翻译缺失不自动生成。
查询失败不覆盖用户搜索页；搜索历史仍遵循原 `search.history` 偏好。

队列项使用 `PlayerMediaRequest.requestId`，即使重复加入同一歌曲也可区分。
`select/remove` 必须提供 `entry_id`；位置敏感操作可携带 `expected_entry_id`，在主线程提交前
与当前项核对，冲突返回 `CURRENT_TRACK_CHANGED`。上下首直接沿音乐队列操作，不能调用视频队列；
暂停/停止不操作视频，恢复/选曲/切歌代表显式恢复音乐。曲库读取失败不能阻止状态查询、暂停或停止。

播放立即返回 `accepted=true`、`playback_confirmed=false`，后续 `status` 区分
`resolving/buffering/playing/paused/suspended/ended/stopped/error`。解析中的新歌不借用旧歌或视频的
时间、时长、错误和 seek 能力；运行时原始异常不能进入对话。旧 `music_status` 兼容入口复用此投影，
将解析/缓冲映射为 `preparing`、挂起映射为 `paused`，歌曲资料只返回平台身份；旧暂停入口也调用 `pauseMusic`。

原生参数严格校验类型、枚举、边界和未知字段；脚本仅剥离宿主注入的 `__operit_*` 控制字段。
单次查询 25 秒超时，外层取消向上传播。失败保留稳定错误码，例如 `STALE_TRACK_REF`、
`STALE_LYRIC_REF`、`SOURCE_REQUIRED`、`PLATFORM_UNSUPPORTED`、`QUALITY_UNSUPPORTED`、
`STALE_QUEUE_ENTRY`、`SEEK_UNAVAILABLE`、`TIMEOUT`；网络或脚本的原始错误统一脱敏。
不自动重试、换歌、换源或重复播放；AI 必须根据状态和用户意图决定下一次操作。

脚本构建与专项验证入口：

```powershell
node node_modules/typescript/bin/tsc extensions/music.ts extensions/types/index.d.ts --target es2020 --module commonjs --strict --alwaysStrict false --skipLibCheck --outDir work/music-compiled --pretty false
Copy-Item work/music-compiled/music.js extensions/music.js
Copy-Item work/music-compiled/music.js apps/android/src/main/assets/packages/music.js
node --test tools/example_packages/music.test.mjs
.\gradlew.bat :app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.player.Music*Test' --no-daemon --console=plain
```

设备出声、音频焦点、隔离服务和 AI 对话端到端必须独立验收；主机协议探测、脚本测试与 Debug 构建
不能替代它们。本轮状态与具体证据见[音乐专项](../../TODO/music_player_migration/index.md)。

## 歌曲页与抽屉契约（2026-09-29）

音乐结果列表复用 `FileManagerScrollIndicator` 与原 `LazyListState`，拉链范围随已加载内容重测量更新，
不使用未加载平台总数伪造滚动范围。触底调用原 `MusicWorkspace` 分页，每个搜索身份/已加载边界仅自动请求一次，
待新列表总条目完成测量后才判断下一次触底。生命周期非 RESUMED、弹层、筛选及多选期间暂停。
失败、聚合部分失败或没有新增条目的搜索页停止自动续页，显示显式重试；不后台无限重试。

音乐业务弹层统一由 `MusicDrawer` 委托 `KiyoriModalBottomDrawer`，消费浏览器共享的三态、
安全区、遮罩、退出动画和内容视口；业务仅保存路由/选中曲目，不复制抽屉手势 owner。
`MusicSongPage` 保持唯一 `PlayerSession` 的播放事实；全局音乐设置与歌曲页设置共用
`MusicWorkspace` 偏好，旧 `lyric.center` 只在新 `lyric.align` 不存在时解释。
`lyric.seek` 控制歌词点击/拖动定位入口，浏览滚动不直接执行 seek。

歌曲页以用户 2026-09-29 的网易云截图作为本轮布局参考：14sp 标题使用持续 marquee，
播放主控为主题色实心图标，收藏使用既有 RED 语义色；底部五个入口共用软件/浏览器底栏几何常量。
五入口使用50dp固定行和完整等分触摸槽位；桌面歌词的长按锁定/解锁及状态播报保持在原组件中。
模式按钮通过 `MusicRepeatMode.next()` 直接轮换，不再使用模式抽屉；旧枚举序号保持不变。
`MusicLyricsView` 以实际视口和歌词行测量中心定位，首尾半视口留白；中线跳转条是透明叠层。
手动滚动撤销跟随，播放且页面可见时，手势和惯性滚动结束 5 秒后恢复；新滚动会取消旧计时。
默认字号 18sp，仅影响未设偏好的用户。`MusicThinSlider` 保留标准 Slider 交互和语义，
2dp 轨道与 10dp 圆点在同一个 Canvas 中共用圆心坐标，避免独立槽位布局偏移。
歌曲进度条下移 6dp，暂不可拖动时仍保留主题主色；音乐设置两处入口使用同一组件。
mini bar 不绘制末端 stop indicator，加载态与播放态均为 2dp，避免右端孤立标记及布局跳动。
mini bar 背景使用软件/浏览器底栏相同的 background token（浅色白色），取消 tonal elevation。
内容高度共用 44dp 控件及 6dp 下留白，进度叠加顶边；父容器统一消费系统安全区。
标题/歌手为 12/10sp，36dp 封面，右侧依次播放/暂停、下一首和队列；切歌复用 `nextMusicIndex`。
歌曲播放、暂停和切歌采用 Rounded 实心图标。
搜索、歌单、收藏、历史与本地音乐共用紧凑 `MusicTrackRow`：标题/副标题为 13/11sp，
40dp 封面靠左，时长及更多按钮靠右，标题占据剩余空间；更多按钮保留 48dp 触摸区域。
音乐搜索历史头部固定为 48dp，标签始终预留删除角标空间，切换编辑不改变测量尺寸。
标题右侧眼睛开关参考浏览器全屏搜索，反向投影原 `search.history` 偏好，不新增隐私状态所有者。
关闭记录时保留头部开关、隐藏已有标签；`MusicWorkspace.search` 继续在发起搜索时检查该偏好，
不追加、排序或回填无痕搜索词，关闭无痕后原有记录仍在。
`MusicPlaybackState.requestedQuality` 记录本次解析请求档位；成功加载才发布，切换全局设置不修改它，
进程恢复时由重新解析再赋值。UI 不以平台资料、文件扩展名或当前全局偏好推断实际编码质量。


`MusicRepeatMode.SINGLE` 追加到旧枚举末尾，自然 EOF 返回空下一曲；手动下一曲仍沿队列操作。
音乐倍速写入原加密设置的 `player.speed`，歌曲加载使用该值，与视频的倍速偏好隔离。
下载使用显式 `requestedQuality`，连同附加选项固化到 `MusicDownloadOptions.quality`；旧任务缺少该字段
仍可恢复。`MusicQuality` 只解析真实平台大小，不推算文件大小；音源能力与平台资料分开解释。

`MusicComments` 参考 LX `e8c7ec14/src/utils/musicSdk/*/comment.js`，提供五源公开读取，
不发送账号 Cookie、不调用评论写接口。弹层关闭/切换排序取消旧协程；分页游标只属于当前曲目/排序。
本地评论使用已有资料关联的 `online` 身份，不改变本地音频 URI。
`MusicPlaybackService` 持有 `MusicDesktopLyrics` 窗口，复用原播放状态和歌词资料；
LRC 开关及锁定保存于原设置。按钮使用 Android 系统悬浮窗授权 Intent，恢复时读取系统授权事实，
不直接依赖首启实现层；窗口不持有第二播放器。

`MusicDesktopLyricStyle` 是原设置 JSON 的有界投影，不持久化第二份设置。
新增字体、字号、字重、文字颜色/不透明度、背景、阴影、对齐、行数、翻译、宽度及归一化 x/y。
拖动结束通过 MusicWorkspace 联动设置一次保存位置；窗口按实测文本高度限制移动范围，
配置变化重新计算屏内坐标。Android 12+ 锁定时遵守系统最大遮挡不透明度，避免触摸穿透被系统阻止。
原有 enabled/locked 偏好保持兼容，新增值缺省解析；UI 两个设置入口和 LRC 按钮共享权限请求处理。
共享 `MusicDesktopLyricSettings` 入口提供 `KiyoriSettingsTheme`，不依赖调用者恰好位于设置页，
确保播放器抽屉中的设置行、选择弹层都能读取同一个设置主题。

参考布局来自 LX `PlayDetail/Vertical`、`SettingPopup`、`MusicDownloadModal`；组件、色彩及抽屉动作
保持 Kiyori 共享设计。心动推荐、账号写入与云功能不属于本次实现，设备视觉和权限仍需独立验收。

## 本地播放与在线资料关联

下载和本地列表复用收藏/历史的 `MusicTrackRow`，下载状态是可选第三行，不另建歌曲行样式。
`MusicLocalLibrary` 将完成任务的 `musicOptions.track` 按最终保存 URI 投影到本地身份；
file URI 编码统一、路径区分大小写，SAF 只认最终文档 URI，不把暂存路径当成最终文件。
同名、同歌手但不同文件不合并；未完成任务、独立歌词、损坏的任务资料不参与音频关联。
`MusicWorkspace` 仍持有手动关联及“仅用本地”选择；列表投影不抢占播放资料解析协程。
原曲标题、歌手、专辑来自下载快照，本地实测时长及内嵌封面优先，关闭标签写入也能展示原曲资料。

列表消费同一文件管理索引，并合入可读取的完成下载（含授权目录），按精确位置去重。
标签在 IO 线程逐项读取、每 16 首发布；查询仅过滤已读数据，不重新扫描或批量联网匹配。
内嵌封面只在歌曲行可见时读取，沿用有界封面缓存；普通文件缺少标签时显示文件名。
列表加载受前台生命周期约束，退出相关页面取消扫描；手动刷新重读标签和索引。
下载快照仍来自 `BrowserDownloadManager`，相关页面前台每秒刷新，所有动作调用原 owner。
已完成音频在音乐会话内直接播放，检查文件可访问性，不依赖 ACTION_VIEW 再打开 Activity；
歌词保留文件打开入口。下载抽屉展示完整状态和错误，删除记录需确认并保留文件。
外部移动或删除不会按名称重绑定；刷新、重新选择文件及原资料匹配入口承担恢复。
没有内嵌封面且远端封面不可用时显示音符占位，不保证远端图片永久离线可用。

本地文件、下载完成入口和系统音频 VIEW 均使用 `PlayerSession` 的音乐队列与歌曲页。
`MusicWorkspace` 持有资料解析与关联，播放请求保留本地身份、URI、队列和进度。
下载记录的原曲身份优先，不再将已知歌曲按文件名重新猜测；音频不重新下载或换源。

本地标签、内嵌封面、可访问的同名 LRC 和内嵌歌词先读取；有界标签解析覆盖
ID3 USLT、FLAC/Vorbis/Opus comments、MP4 ©lyr。自动匹配只向选定平台搜索，
严格核对歌名、歌手及可用时长，保留 live/remix 等版本差异；歧义交给用户选择。
匹配只补缺失资料，失败提示原因且不影响本地播放。用户可关闭自动匹配、改选平台、手动关联或仅使用本地资料。

关联与少量歌词缓存存入原加密曲库，最多 32 条；超过 64 KiB 的歌词仅跳过缓存，不截断显示。
标签封面在应用缓存目录内按内容哈希复用，最多保留 100 项。关联更新不写回原始文件。
资料发布检查当前队列身份，避免切歌后的异步结果覆盖新歌。
设备读取、ContentProvider 授权、后台音频与真实平台结果需要单独验收。

日期：2026-09-26，Asia/Shanghai。用户已批准实施；P0/P1 开发与验证状态见[音乐移植专项](../../TODO/music_player_migration/index.md)。

本文保留完整分阶段设计和调研基线。第 2–3 节描述基线事实；后续阶段为设计目标，不能解释为已经实现。当前实现契约见下一节。

## 当前 P0/P1 实现契约

### 音源与下载设置（2026-09-29）

- `MusicWorkspace` 在原加密 `MusicLibraryStore` 中持有 `MusicSourceLibrary`：最多 20 个脚本、唯一
  `activeSourceId`、元数据、导入/更新时间和原始 HTTPS 链接。旧单源记录按原启用状态迁移；旧记录没有
  导入链接，需用户在详情补充或从文件更新。列表备份不包含脚本或链接。
- 新增音源且无活动源时直接启用，有活动源时保留当前选择；本地导入支持多选并分别报告失败。
  同链接/同脚本导入更新原项，指定更新保留稳定 ID
  和导入时间。下载、隔离进程初始化和加密原子保存成功后才发布新状态；失败保留原源。更新/切换/移除
  增加解析代际，撤销旧在途结果，不打断已取得地址的当前播放；移除当前源不会自动切到其他源。
- 详情显示名称、版本、作者、说明、平台/音质、时间与 SHA-256；链接默认隐藏，用户主动展开才显示完整值。
  链接和脚本不进入日志、普通偏好、下载任务或导出备份。
- 音乐下载目录由原 `BrowserDownloadSettingsStore` 管理独立 SAF 偏好，也可跟随全局下载目录。
  `releasePersistedDirectoryPermissionIfUnused` 同时考虑音乐目录、全局目录、播放器目录和任务引用。
- 下载音质、命名与 `MusicDownloadOptions` 在提交前冻结，目录随任务创建冻结。沿用唯一
  `BrowserDownloadManager` 的队列、网络限制、前台生命周期和持久任务；不额外启动后台轮询下载器。
- 六项附加选项对应标签、标题别名、同名 LRC、可用罗马音、内嵌歌词与封面。默认跟随 LX：标签、内嵌
  歌词和封面开启，别名/LRC/罗马音关闭；已有 LRC 偏好保留。别名依赖标签，罗马音依赖至少一种歌词输出。
  网易云曲目保留平台别名；罗马音当前读取网易云 `romalrc`，不生成或翻译平台未提供的内容。
- `MusicDownloadProcessor` 由下载 owner 在发布成功前调用，复用现有隔离 FFmpeg 运行时，用流复制写入
  MP3/FLAC/M4A/Ogg/Opus 元数据。Ogg/Opus 封面采用 `METADATA_BLOCK_PICTURE`；新标签优先于旧标签，
  保留未修改字段。Ogg/Opus 已有封面通过提取原图再写回 PICTURE 块保留，避免按视频流映射被 muxer 拒绝。
  WAV 仅基础标签，拒绝不能写入的封面和内嵌歌词；其他容器及 HLS 明确报错。
- 原始分片保留至后处理与文件保存全部完成；下载负载就绪事实随任务持久化，后处理失败重试不再次请求
  已过期的音频 URL。LRC 随音频成对命名，旧文件不覆盖；写入失败清理本轮不完整输出并保留原分片。
  完成记录拥有音频和歌词位置，删除文件时同时处理二者；全局下载页的单文件移动/重命名对带 LRC 的任务
  明确拒绝并指向文件管理器，避免移动一半后丢失歌词引用。
- UI 分为音源管理、下载与文件、下载附加选项、播放、歌词、列表、搜索/历史和备份；仍使用统一设置主题、
  行、分组、选择弹层。下载页显示附加信息处理阶段，取消后的任务通过 RESUME 恢复。

以下保留早期 P0/P1 基线说明；后续扩展以本节和专项最新轮次为准。

- 音源脚本保持 `:music_script` isolatedProcess；Application 在 `attachBaseContext` 与 `onCreate`
  通过 API 24 起可用的应用 UID 判定跳过宿主语言 DataStore、日志和后台初始化，不访问宿主私有资料。
  连接阶段 10 秒、单次 IPC 回复 5 秒、执行总计 35 秒有界等待；取消仍向上传播。
  失败仅传递固定枚举码，由 UI 显示下载、连接、运行时、脚本或初始化阶段，不透传脚本异常和原始链接。
- 在线搜索框的音源槽位按内容占宽，左内边距 6dp、与关键词间距 4dp；共享搜索框其他调用者保留默认值。

- 音乐抽屉共用 AI 的 `KiyoriDrawerStatusHeader`、`KiyoriDrawerQuickAction` 与 `KiyoriDrawerNavigationRow`；
  单行选项高度和间距遵循[共享抽屉契约](../contracts/product_shell.md#模态-ai-抽屉)，三列快捷入口保持原尺寸。
  品牌右侧显示模块名，网络状态消费 App 原快照。收藏/历史计数来自 `MusicWorkspace`，下载计数来自
  `BrowserDownloadManager` 的 `kiyori.music` 任务，抽屉关闭或宿主暂停后停止计数轮询。
  顶部三快捷入口、四个导航行与固定底部动作栏不改变已有业务 tab 身份；“在线音乐”映射原搜索页，
  收藏入口清除自建列表选择和旧多选状态。面板从状态栏下沿开始、右侧 16 dp 圆角，仅遮罩和 Back 关闭。
  音乐最小化球复用浏览器球体与手势，通过绿色语义 token 区分音乐。
- `KiyoriDrawerFooter` 按“收起 / 关闭 / 设置”提供无文字图标，复用浏览器菜单的胶囊、图标与身份色。
  收起只关闭抽屉；关闭经 Shell 调用 `PlayerSession.stopMusic()` 并同时清除可见和会话打开标记，
  不遗留悬浮球；设置维持原返回来源。选项页顶栏取消直链与最小化按钮，直链弹窗及其局部状态删除；
  原音乐请求协议和 AI 工具不变。系统 Back 仍可逐层返回及最小化。
- 默认入口位于工具箱，稳定 ID `kiyori.music`，属于内容处理组。此为用户在实施时对原首页方案的修订；首页和五个底栏不增加入口。
- `PlayerSession` 仍是唯一播放事实所有者；`MusicPlaybackState` 保留音乐队列、当前索引、循环、音量和视频占用时的恢复位置。不是第二个引擎。
- `AUDIO_ONLY` 等待运行时就绪与旧 Surface detach ACK，无隐藏 Surface；音频请求关闭视频轨道，以 1x、无 Anime4K、独立音量播放。
- 主进程 `MusicPlaybackService` 使用 Android 自带 `MediaSession` 和 mediaPlayback 前台通知。这里取代原设计中推荐的 Media3 Session 适配器，原因是现有 mpv/AIDL 已持有全部播放能力，无需新增 Player 接口适配或播放依赖。平台 session 只投影、转发控制。
- 系统媒体投影同时消费播放运行时与音乐队列：解析、缓冲、暂停、失败各自上报，标题与错误属于当前音乐项；解析或挂起现场不借用旧运行时进度。仅播放中上报实际倍速，其余状态速度为零；跳转和上下首按当前可用性开放。通知与元数据只在内容变化时更新，位置 tick 仅更新 PlaybackState。取消解析后恢复必须重新装载现场，即使旧运行时保留同名来源。
- 前台服务完成启动并取得焦点之后才允许开始音乐。焦点丢失（含 duck）和耳机断开暂停；不自动恢复。启动请求带代际，迟到请求不能覆盖用户暂停、停止或视频切换。
- 音乐暂停状态以播放许可为准，旧 mpv 周期快照不能撤销用户暂停；失去焦点后迟到的 EOF 不触发下一曲。原生运行时死亡会撤销许可，手动恢复重新经过前台服务与焦点申请。AI 从全屏视频切入音乐时关闭旧视频 Activity，继续等待 Surface 脱离确认。
- 音乐→视频保存现场并暂停；视频关闭不自动恢复。用户在音乐页或 mini bar 明确恢复。单曲、列表循环独立于视频队列设置；顺序播放到末尾暂停。
- 八个 `music_*` 工具保留参数与结果字段，统一委托 Session。异步加载如实返回 preparing；视频占用期间音乐 status 不投影视频，pause/seek 拒绝操作视频，stop 只清音乐。
- 本地使用 SAF 多文件选择及持久读授权；直链只接受 HTTP(S)。当前是所选文件队列，不是全盘扫描曲库。网易云、在线歌单、歌词、下载、LX 脚本、同步均属后续阶段。
- 恢复快照存放 `noBackupFilesDir/music-session.enc`，Android Keystore AES-GCM 加密并原子替换；仅显式恢复，不启动自动播放。版本 1 上限 2000 条，损坏/授权失效显示错误，不静默丢弃或另换曲目。无 headers/cookie 导入。
- 快照保存队尾结束标记，已结束队列手动恢复从当前曲目开头播放；早期版本 1 缺少此字段时按未结束读取。
- 恢复快照写入前按 UTF-8 字节数校验 8 MiB 文件上限，并预留 AES-GCM 的 12 字节 IV 与 16 字节 tag；超限在原子替换之前失败，保留旧记录。歌曲页和底部播放条复用系统媒体投影的运行时归属和控制可用性，解析中明确提供取消，普通暂停仍允许跳转。
- 音乐页采用全屏 Dialog 隔离 Back，显示状态保留在 Shell saveable owner，关闭后回到原来源及原搜索条件。mini bar 单次挂在有底栏的页面上方，可收起；视频、文档工作台和键盘出现时隐藏，其他无底栏页面的紧凑展示列为后续 UI 扩展。
- 当前代码沿用既有 `core.player` owner，UI 集中在工具箱 feature；没有为本阶段批量迁包或增加依赖。AIDL 增加音量命令、结束事件加载身份，APK 两端同步更新。
- 回滚使用本轮精确文件差异的逆向修改；旧版不会读取加密音乐快照，不触碰原 LX 数据、视频偏好、浏览器资料或下载数据库。

公开依据：[Android 音频焦点](https://developer.android.com/media/optimize/audio-focus)、[媒体后台播放](https://developer.android.com/media/media3/session/background-playback)。截至 2026-09-26，面向 Android 15+ 的焦点申请要求前台可见或已运行前台服务；设备行为仍须实测。

## 1. 任务契约与已确认决策

目标：深入参考 LX-N Music 的功能和操作逻辑，在 Kiyori 中建设原生 Compose 音乐产品体验，完整规划、分阶段实施。成功标准是形成可追溯到源码的功能清单、宿主缺口、状态所有权、接口与数据方案、阶段依赖和验收条件。

实施边界：允许本地代码、文档与构建验证；2026-09-26 用户追加授权，最终构建完成后提交推送本阶段全部变更至 Kiyori `main`。设备、音乐账号、云端与同步服务仍不在本轮操作范围。

用户已逐项确认：

1. 完整覆盖网易云在线功能、歌单、歌词、下载、本地音乐和同步等，分阶段落地。
2. 保留参考项目的功能与操作逻辑，采用 Kiyori 原生 Compose 和现有设计体系。
3. 酷我、酷狗、QQ、咪咕、Gitcode 及 LX 用户音源脚本全部纳入；网易云优先。
4. 共用一个播放器；明确打开视频/MV 时保存音乐队列与进度，视频结束后手动恢复音乐。
5. 工具箱页面提供音乐默认入口；其他页面底栏上方显示可收起迷你播放条。
6. 提供 LX 备份导入导出；Kiyori 使用独立安全同步空间；原 LX 客户端持续双向同步另列后续兼容阶段。
7. 不自动换源、不自动降音质、不自动替换歌曲；显示原因并让用户选择。远端听歌上报独立开关，默认关闭。

本方案不能替代真实服务和设备验证。开工前可冻结设计；音频生命周期、账号接口与脚本兼容等仍须在获准实施后的早期验证阶段取得证据，不能宣称“绝对不会出问题”。

## 2. 固定调研基线

| 对象 | 本地路径 | 分支及提交 | 本轮观察 |
| --- | --- | --- | --- |
| Kiyori | `D:/10_Project/Kiyori` | `main`，`5f59529b49ac987a9e4f51a2aac79d887b5753b2` | 起点工作区干净；未 fetch，未核验远端实时 ref |
| LX-N Music | `D:/10_Project/lx-netease-music-mobile` | `main`，`e8c7ec1417a1bd5d302964903973f70cc1fd97e8` | 起点工作区干净；package 版本 `1.8.85`、versionCode `70` |

参考项目为 React Native `0.73.11`、React `18.2.0`，包含 JS/TS 业务层、React Native 页面、Track Player fork、react-native-video、Android 桌面歌词/组件及 QuickJS 桥。不能将整个 RN 宿主作为本次原生移植的捷径。

已读取 Kiyori 的 AGENTS、CONTEXT、正式准备索引和五项清单，重点对照播放器、网络代理、下载、产品壳、存储及 UI 来源契约。历史记忆只用于定位，关键结论已用当前源码复核；发现 AI 音乐播放与统一运行时文档不一致时，以源码记录差异。

## 3. 源码核查得到的关键结论

| 结论 | 源码证据 | 移植影响 |
| --- | --- | --- |
| 音乐业务与 RN 原生插件耦合，非独立 Android 音乐 SDK | LX `package.json`、`src/plugins/player/index.ts`、`src/plugins/player/service.ts` | 重建 Kotlin 业务与 Compose 页面；保留逻辑来源清单，不引入 RN/Hermes/Track Player fork |
| Kiyori 当前 mpv 新媒体加载等待 Surface | Kiyori `core/player/PlayerSession.kt:1606` 的 `startPendingMediaLoad`，`PlayerModels.kt` 的加载与展示约束 | 音频必须有无 Surface 加载路径；不能创建隐藏 Surface 掩盖限制 |
| 当前播放器服务是普通非导出绑定服务，后台设置默认暂停 | Kiyori `AndroidManifest.xml:345`、`PlayerSession.onHostBackgrounded`、`PlayerModels.PlayerSettings` | 补齐媒体前台服务、MediaSession、焦点、耳机与锁屏生命周期 |
| AI 音乐工具仍独立创建 ExoPlayer | Kiyori `StandardMusicPlaybackTools.kt:328/503/508`，`ToolRegistration.kt:419` 起 | 保留既有工具接口，内部统一委托 PlayerSession，清理这个音乐专用引擎；不因本任务删除其他 ExoPlayer 合法用途 |
| 搜索目录能力不等于可获得播放 URL | LX `src/utils/musicSdk/api-source.js` 的空内建 `apiList` 和用户脚本分流；`wy/api-cookie.js` | 平台能力分别声明搜索、歌词、URL、下载和账号写操作；不承诺六平台安装即可全部播放 |
| 网易云主要直接请求 weapi/eapi | LX `wy/user.js`、`wy/api-cookie.js`、`wy/lyric.js` | 可规划本地适配器，不需要凭空新增自建后端；接口当前可用性尚未实测 |
| 自动换源、音质降级和无版权替代歌曲确实存在 | LX `src/core/music/utils.ts`、`wy/api-cookie.js:85` 起 | 按用户决定改为显式操作，记录请求歌曲与实际选择歌曲，不伪装同一曲 |
| 登录实现会输出收到的 Cookie 消息，并清空共享 Cookie | LX `WebLoginModal.tsx:78`、`WyCookie.tsx:17` | 不移植日志和全局清理行为；账号凭据隔离、加密、严格域名检查 |
| 创建歌单等远端写操作遇异常递归重试 | LX `wy/user.js` 的 `createPlaylist` | 响应丢失可能重复创建；需要“提交结果未知”状态与查询核对，不自动重发写入 |
| WebDAV 覆盖上传没有条件写入，上传后清整个操作队列 | LX `src/utils/webdav.ts` 的 `putFileContents(overwrite:true)`；`webdavSync.ts`；`opQueue.ts` | 并发丢更新风险是代码推断，未做现场复现；新同步必须有 revision/ETag、持久操作身份和按批确认 |
| 普通存储先删除旧值再写入分片；凭据也走该存储 | LX `src/plugins/storage.ts`、`src/core/oneDrive/auth.ts` | 不移植这套持久层；采用事务数据与加密凭据，各有唯一 owner |
| 继续下载会删除旧文件并清零进度 | LX `src/core/download.ts` 的 `resumeTask` | UI 不把重新下载称为续传；复用 Kiyori 的 Range/资源身份校验 |
| 本地播放历史按当前进度判断 120 秒/50%，远端打点另有累计规则 | LX `core/init/player/playHistory.ts`、`core/player/scrobble.ts` | 重建统一实际播放累计器；seek 不累计；本地历史与远端上报分别保存状态 |
| OneDrive 不只是远程播放，还包括下载后上传 | LX `core/oneDrive/drive.ts`、`core/download.ts` | 云端读与写权限分开；上传是用户显式动作，不随播放启用 |
| 主项目版本目录已使用 Media3，且有 QuickJS JNI 模块 | Kiyori `apps/android/build.gradle.kts:1233/1296`、`gradle/libs.versions.toml:29`、`libraries/quickjs/` | 复用现有依赖版本；补 session 组件不等于采用第二播放内核 |

路径说明：表中 Kiyori 的 `core/` 均位于 `apps/android/src/main/java/com/ai/assistance/operit/`。LX 路径相对于其仓库根。

局部文档存在漂移：`libraries/quickjs/README.md` 仍写“尚未接入 app”，但当前 `apps/android/build.gradle.kts` 已依赖 `:quickjs`，`JsEngine` 也使用当前运行时。因此不能依据该 README 再引入第二 QuickJS 库。

## 4. 完整功能覆盖矩阵

“纳入”表示计划范围，不表示当前已实现或服务可用。

| 功能域 | 参考入口 | 目标行为 | 阶段 |
| --- | --- | --- | --- |
| 音乐首页与导航 | `screens/Home/Views`、`components/player/PlayerBar` | 推荐、搜索、我的音乐、本地、历史、下载、云盘和设置；统一 Shell 来源返回 | P1–P3 |
| 网易云搜索 | `wy/musicSearch.js`、hotSearch、tipSearch | 歌曲/歌单/歌手/专辑、分页、热搜、历史；响应代际防串页 | P2 |
| 搜索补充 | `wy/musicSearch.js:59` | SerpApi 为可选、独立开关、自备配置，明确查询发往第三方；不静默替代标准搜索 | P7 |
| 歌单、排行榜、详情 | `songList`、`leaderboard`、`artist`、`album` | 分类、详情、分页、相似歌曲/歌手、批量加入；能力以各源实际实现区分 | P2–P3、P5 |
| 登录与账户 | `WebLoginModal`、`WyCookie`、`wy/user.js` | 网页登录、手动 Cookie 输入、校验身份、退出、过期和账号切换 | P2 |
| 个性化功能 | `dailyRec`、`DailyRec`、`MyPlaylist` 等 | 日推歌曲/歌单、风格推荐、心动模式、喜欢、关注、收藏、在线歌单管理 | P3 |
| 评论和 MV | `wy/comment.js`、`wy/mv.js`、`VideoPlayerModal` | 评论阅读/发送/明确支持的交互；MV 委托同一视频运行时；发送不自动重复 | P3 |
| 队列 | `core/player/player.ts`、`tempPlayList`、`playedList` | 顺序、列表循环、单曲循环、随机、播完停止、下一首/稍后播放、重排删除、不喜欢规则 | P1、P3 |
| 详情播放页 | `screens/PlayDetail`、`core/lyric.ts` | 封面、歌手/专辑跳转、进度、歌词点击 seek、队列、音质与来源、更多操作 | P1–P3 |
| 歌词 | `wy/lyric.js`、`plugins/lyric.ts`、其他源歌词转换 | LRC、逐字歌词、翻译、罗马音、偏移、字体/手势、原文保留；本地歌词编辑/导入按参考能力核对 | P3 |
| 后台与系统控制 | `plugins/player/service.ts`、Android widget/lyric | 锁屏、通知、蓝牙/耳机、音频焦点、睡眠定时、桌面组件、桌面歌词 | P1、P7 |
| 本地曲库 | `core/music/local.ts`、`utils/localMediaMetadata` | 文件入口、授权目录、歌曲/歌手/专辑/文件夹视图、增量元数据、缺失文件提示 | P4 |
| 下载 | `core/download.ts`、`DownloadManager` | 批量任务、真实续传条件、取消/删除、音质校验、目录、命名、封面/标签/内嵌和旁路歌词 | P4 |
| 历史与缓存 | `core/player/playHistory.ts`、`core/cache.ts` | 真正播放累计、本地历史、搜索历史、受限缓存、各类清理互不误删 | P3–P4 |
| 其他音源 | `musicSdk/{kw,kg,tx,mg,git}` | 各源已有目录能力和解析能力按能力表显示，不虚构所有源都支持账号、歌手或专辑搜索 | P5 |
| LX 脚本 | `user-api-preload.js`、`types/user_api.d.ts` | 导入/启停/日志/更新提示，兼容 `musicUrl/lyric/pic`、声明音质和请求 ABI | P5 |
| 备份 | `Backup/actions.ts`、`types/config_files.d.ts` | LX 新旧格式导入、明确支持子集的导出、预览、冲突处理、事务与回滚 | P6 |
| WebDAV | `core/sync/*`、`utils/webdav.ts` | Kiyori 独立空间，列表/历史/设置白名单；脚本单独选入；禁止同步凭据与临时 URL | P6 |
| LX 同步服务器 | `plugins/sync/client/*` | 现有握手、版本、加密消息、列表/不喜欢同步协议的独立兼容评审 | P8 |
| OneDrive | `core/oneDrive/*` | OAuth、目录选择、分页扫描、远程播放、用户指定目录上传、token 更新和撤销 | P6 |
| AI 协作 | Kiyori `StandardMusicPlaybackTools` | 既有八个工具保持兼容并统一控制；新增检索/选曲等能力单独注册权限 | P1、P7 |
| 导入链接与分享 | LX `core/init/deeplink/*` | 解析来源歌单/歌曲，导入需用户触发；不抢注册原应用全部链接协议 | P7 |
| 偏好与主题 | LX `config/defaultSetting.ts`、Setting | 音乐专属偏好保留；通用颜色、字号体系、权限、代理、文件选择沿用 Kiyori | 全阶段 |

参考代码中的 YouTube source 被注释，未作为已启用源；本次不把它擅自扩大为承诺支持项。参考应用更新、退出整个 app、品牌页、车机启动选项不能机械复制到 Kiyori；通用媒体键与车载控制纳入系统适配，完整 Android Auto 浏览服务另行定义验收。

## 5. 架构选择与所有权

选定方向：Kotlin 业务 + Compose UI + 唯一 PlayerSession/mpv + 现有 BrowserDownloadManager + 统一应用网络路由。相比嵌 RN 或新增独立音频内核，这一方案需要先补足宿主音频能力，但能满足用户确认的单一播放器和人工/AI 一致性。

拟议组件名称用于说明边界，实际命名在实施时服从仓库布局。

| 所有者/适配层 | 拥有的事实 | 不拥有的事实 |
| --- | --- | --- |
| `PlayerSession` | 活动媒体、活动队列、位置、播放状态、加载代际、暂停原因、音乐挂起快照、音乐播放模式 | 在线歌单内容、账号密码 |
| `MpvPlayerEngine`（`:player`） | 唯一解码与输出，按命令上报事实 | UI 栈、账号、代理管理器 |
| 主进程媒体服务 + Session adapter | 前台服务/通知生命周期、MediaSession 接入、系统命令授权；投影同一 PlayerSession | 独立队列、独立计时器或第二引擎 |
| `MusicLibraryRepository` | 歌曲身份、歌单关系、本地元数据、听歌历史、同步操作；拟采用现有 Room 技术的音乐领域数据库 | 文件目录索引、下载任务状态、活动播放状态 |
| `MusicAccountStore` | 账号身份与 Keystore 加密凭据、凭据代际 | 浏览器全局 Cookie jar |
| `MusicProviderRegistry` + providers | 按源声明能力；搜索、详情、歌词、请求地址和结果解析 | 活动播放与队列 |
| `MusicWorkspace` / 页面 ViewModel | 音乐子路由、查询、滚动、选择、UI 草稿 | 当前曲目的第二份事实 |
| `BrowserDownloadManager` | 传输任务、下载文件和最终任务记录、续传与路由快照 | 第二套音乐下载状态库 |
| 音乐下载扩展 | 通过 taskId 关联曲目、音质、标签处理、上传动作 | 自行传输或复制进度 |
| `MusicSyncCoordinator` | outbox 批次、revision、同步冲突和确认边界 | 另一份曲库或自动覆盖活动队列 |
| LX script adapter | 在现有 QuickJS 库上创建受限上下文，持有选中脚本与请求代际 | Operit 全部工具权限、其他账号凭据 |

音乐领域库是新增业务数据的唯一持久 owner，不是第二下载库或第二播放器。账号凭据、下载文件与公开索引不进入该库的通用备份。最终选择独立音乐库还是现有数据库新增表须在 P0 结合备份接口复核；优先领域独立库，减少聊天数据库迁移风险。

```mermaid
flowchart TD
  UI[音乐页面 / 全局播放条 / 文件入口 / AI 工具] --> CAP[音乐能力与命令入口]
  SYS[通知 / 锁屏 / 耳机 / 桌面组件] --> ADAPTER[媒体服务与 Session 适配]
  ADAPTER --> PS[唯一 PlayerSession]
  CAP --> PS
  CAP --> LIB[MusicLibraryRepository]
  PS --> RESOLVE[按当前条目解析地址与音质]
  RESOLVE --> PROVIDER[网易云 / 其他源 / LX 脚本 / 本地 / OneDrive]
  PS --> BRIDGE[主进程媒体传输桥]
  BRIDGE --> MPV[:player 中唯一 mpv]
  CAP --> DL[唯一 BrowserDownloadManager]
  LIB --> SYNC[事务 outbox 与同步协调]
```

## 6. 播放、队列与后台契约

### 6.1 无 Surface 音频与媒体服务

- 在请求中明确音频/视频用途；增加音频展示状态。音频加载要求运行时就绪，不要求 Surface；视频保持现有 Surface lease 检查。
- 音频路径明确关闭视频输出/封面视频轨处理及不适用的 Anime4K 配置，实际 mpv 选项按已有 native 版本验证。禁止隐藏 Surface 或第二引擎替代。
- 活动请求携带用途与其偏好快照：音乐默认后台继续、速度 1x；视频继续沿用原设置。音乐偏好不能改写用户视频设置。
- 主进程媒体前台服务保持 PlayerSession 与网络桥生命周期，绑定现有 `:player` 服务。Session adapter 把命令交给同一 owner；后者向 MediaSession 投影真实加载/暂停/错误状态。
- 建议增加与现有版本对齐的 `androidx.media3:media3-session`，实现 mpv-backed Player adapter，不通过它创建 ExoPlayer。所有适配命令、timeline 和完成回调均需有真实状态依据。
- Manifest 补 `FOREGROUND_SERVICE_MEDIA_PLAYBACK` 和媒体服务类型。官方推荐以 MediaSessionService 支持后台播放和媒体通知，依据见 [Android 后台播放文档](https://developer.android.com/media/media3/session/background-playback)。外部 controller 在连接时校验权限，不能任意导入脚本或执行账户写操作，依据见 [MediaSession 控制文档](https://developer.android.com/media/media3/session/control-playback)。
- 焦点 LOSS/TRANSIENT/DUCK、拔耳机、用户暂停、视频接管、TTS/语音输入分别记录原因；焦点恢复只恢复符合既定规则的临时暂停，不覆盖用户暂停。TTS/录音的实际 owner 在 P0 做最后一轮调用链核对。
- 服务 Stop 停止播放和释放前台状态，不退出 Kiyori 整个进程。强制停止/系统杀进程后不擅自发声；保存可恢复快照并由用户恢复。

### 6.2 队列身份与临时地址

- 每个条目有独立 `entryId`，曲目稳定键为 provider + providerTrackId，本地用规范 URI/文件身份，OneDrive 用 account/drive/item ID。不要用 URL 或标题作稳定主键。
- 同一首歌可在队列重复出现；entryId 与 trackKey 分离。显示顺序、随机遍历序列、手动上一首历史、稍后播放优先队列均由 PlayerSession 的队列组件持有。
- 队列存曲目引用，不提前保存整张歌单的临时 URL；将要播放时解析，最多有界预取下一项元数据/地址，不启第二播放器。
- `ResolvedAudioSource` 区分请求音质、实际返回音质、URL 到期信息、必要请求头、账号代际、来源。返回低音质时显示不匹配并提供用户选择，不能按请求值贴高音质标签。
- `queueRevision + entryId + loadGeneration + accountGeneration` 联合约束异步发布；快速 A→B→C、换账号、换脚本、清队列后，旧响应不能装载。
- 临时地址自然过期可在明确的新播放动作中重新解析同一歌曲；发生播放失败后提供刷新/重试，不能自动跨源、换歌、降质。
- 随机模式保存当轮遍历状态；上/下一首、单曲循环自然结束与手动下一首语义用参考逻辑形成表驱动契约测试。空队列、重复条目、删除当前条目、重排与列表修改均有确定结果。

### 6.3 视频接管与恢复

明确打开视频或 MV：保存音乐队列、当前 entryId、位置、循环/随机上下文、速度和原暂停状态；同一 PlayerSession 切到视频。不能只保存一个临时 URL。

视频结束或关闭：出现“继续音乐”，用户点击后按保存的曲目身份重新解析并恢复。多个视频连续播放仅保留一份音乐挂起快照；用户主动选新音乐会替换该快照。浏览器自动媒体接管不得在音乐播放时自行替换音乐，仍允许用户明确打开候选。

网页自身 WebView 音频属于网页运行时，不能许诺这个设计自动阻止所有网页发声；需验证浏览器音频焦点策略，不注入静默暂停脚本制造第二控制所有者。

## 7. 账号、网络与音源

- 网易云适配原源码 weapi/eapi 的参数、编码与响应映射，先以固定输入做 Kotlin/原算法对照，再做获授权的真实服务验证。标为“已实现的非公开客户端接口适配”，不宣称官方稳定 SDK。
- 网页登录沿用唯一 Browser Runtime 的认证会话，在现有 Profile owner 内增加认证用途隔离能力；现有 NORMAL/INCOGNITO 不是直接可用的音乐独立 profile。
- 平台不支持所需 Profile 能力时明确标识网页登录不可用，并保留用户显式选择的 Cookie 输入入口；不静默退回普通浏览器共享 Cookie。
- 校验精确 HTTPS host、跳转与账号身份，不用 `url.includes('music.163.com')` 判断可信来源。只获取音乐认证域需要的 Cookie，不清全局 Cookie、不输出 Cookie，不把 HttpOnly 凭据交 JS。
- 手动 Cookie、网页登录采集、退出、刷新统一经 MusicAccountStore；切换账号取消旧请求并隔离喜欢/推荐/远端歌单缓存。凭据加密、no-backup；导出、日志、审计、脚本均不得读取。
- 音乐元数据请求走现有 `APP_SERVICES`；播放字节走 `PLAYER`；下载字节走 `DOWNLOADS`；LX 脚本宿主请求接入已有脚本路由身份并核对现有配置契约。不开旁路代理、自己的直连客户端或第二 Mihomo。
- 封面请求也使用受控网络客户端；任何跨域重定向都按目标域重新选择可携带的凭据。CDN URL 不附加主站全部 Cookie；OneDrive bearer 不转发给下载地址。
- 平台能力明确列出：匿名搜索、账户搜索、详情、歌词、解析、音质、下载、账号写入；没有能力时禁用并说明原因，不把空白数据视为成功。
- 收藏/建删歌单/评论/上传等写入请求有 operationId；响应未知则标记待核对并查询结果，不能沿用通用递归重试。恢复查询不足以消歧时由用户处理。
- 听歌上报默认关闭；开启后依真实播放累计、曲目身份与播放事件 ID 上报，失败可见、不可无限自动补发。音乐登录不意味着允许 AI 任意修改远端歌单。

## 8. 数据、本地曲库、下载与歌词

### 8.1 数据模型与持久化

建议实体：Track、Artist、Album、Playlist、PlaylistEntry、LocalTrackLocation、PlayEvent、LyricDocument、MusicPreference、SyncOperation、SyncRevision。播放快照由 PlayerSession 专属存储维护；下载映射只记录 manager taskId 与业务附件，不复制传输状态。

所有外部 ID 在边界规范为字符串，时间内部用整数毫秒。保留 provider 原身份和受控扩展字段，展示歌手名不替代歌手 ID。来源歌曲、用户手动选择的匹配歌曲和本地文件各自有身份。

保存歌单重排、导入和同步合并使用事务；数据库 schema 显式版本迁移，禁止 destructive migration。数据失败保持原库，不能以清空曲库“恢复”。

### 8.2 本地音乐

复用文件管理的存储访问与目录事实，在音乐层增加元数据索引投影；不能每个页面重新全盘扫描。系统媒体库及 SAF 目录的整合在 P4 明确身份去重。扫描可取消、分批、增量、尊重授权和符号链接边界。

支持 MP3/AAC/M4A/FLAC/WAV/OGG 等候选格式，实际可播范围以当前 mpv 与样本验收为准；不依据后缀承诺编解码支持。本地文件丢失时提示重新定位，不自动换成网络同名歌曲。

### 8.3 下载与元数据

扩展现有下载任务以携带音乐来源引用与处理状态，音乐页只是过滤视图。下载地址在开始任务时解析；到期后重试先核对同一资源身份，跨资源不能拼接已有字节。Range 返回 200/206、ETag 变化、未知长度和低磁盘分别处理。

阶段状态区分地址解析、传输、媒体校验、标签/封面/歌词处理、公开保存、可选云上传。下载字节成功但封面失败，显示“音频已保存，封面失败”，允许只重做附件，不伪造全部成功或重下音频。

默认按 Kiyori 公共保存规则进入 `Download/Kiyori` 下音乐目录，用户可显式选择 SAF 目录。统一存储 owner 保存目录设置和权限引用，音乐设置页不复制浏览器目录事实。

不以音质字符串直接确定容器后缀；以实际响应和本地媒体探测确认。不转码冒充高音质。标签写入先在任务专属 staging 文件完成并验证，再提交目标；保留可恢复原文件，不直接覆盖用户既有文件。优先评估已有 FFmpeg 进程和 metadata 工具对 MP3/FLAC/M4A 的无重编码能力，再决定是否有必要引入额外标签库。

OneDrive 上传是下载后的明确可选工作流，文件上传失败保留本地结果；重试前查询远端 item 身份/冲突，不能产生多个同名副本而报成功。

### 8.4 歌词与历史

统一保存原文、格式、语言、来源曲目 ID、解析版本与偏移；LRC/YRC/参考逐字格式的解析结果只缓存。翻译和罗马音按时间对齐，不按行号强配；纯音乐、空歌词、重复时间戳、负 offset、超长行、异体字、后台暂停都必须有夹具。

歌词只消费 PlayerSession 的位置、速度、暂停、seek 与单调时间快照；可见时平滑插值，后台停绘制，无第二音频时钟。用户滚动暂时脱离跟随，点击明确提交一次 seek；封面/标题/歌词加载失败不导致正在播放的音频被替换。

本地听歌历史门槛建议保留 120 秒或总时长 50%，改为累计真实播放时长，seek 不计入；每次播放只入账一次。参考的 5000 条/31 天保留策略可作为初始默认，界面明确可清理；OneDrive 与本地曲目应统一参与本地历史。远端上报单独记录，关闭开关不影响本地历史。

## 9. LX 脚本兼容与权限

参考 ABI 为 `lx.version = '2.0.0'`、`env = 'mobile'`、EVENT_NAMES、request、send/on、crypto/buffer 工具，业务 action 为 musicUrl/lyric/pic；必须形成逐项兼容清单，而非只验证一个脚本能返回 URL。

复用 Kiyori QuickJS JNI 库，建立音乐脚本专属 HostBridge 与上下文，不直接实例化拥有文件、终端、Java 反射与全部 AI 工具能力的 JsEngine。

计划实现：导入前解析元信息，初始禁用；显式启用；脚本哈希与版本身份；脚本请求取消、超时、返回大小限制、并发限额；执行 CPU 中断、内存与堆栈上限；禁用/切换后旧回调失效；日志脱敏。当前 JNI 已有 interrupt，但检查范围内未见内存/栈限制配置，属于 P5 需要补齐的真实缺口。

接口限制不是进程级安全隔离。P5 应评估在受限服务进程运行音乐脚本、由主进程受控网络桥执行请求；它使用同一 QuickJS 库，不引入第二脚本技术栈。原生崩溃/超时不允许拖垮主播放器或泄露宿主凭据。

来源不可信的脚本不得读取音乐账号 Cookie、其他插件环境、私有文件或执行终端。网络权限/域名范围和脚本更新由用户显式确认，不能把 updateAlert 自动执行为下载并运行新代码。兼容脚本样本必须去密钥，并由用户明确提供可测试版本。

## 10. 备份、同步与 OneDrive

### 10.1 LX 备份

当前在线列表实现：`MusicListBackups` 解码 JSON/gzip 与已知双重序列化，读取下述新旧信封；
压缩输入和展开内容最多 12 MiB，展开额外限制 200 倍（小文件允许 1 MiB），JSON 深度最多 40。
列表最多 100 个自建列表及收藏，每列表 2000 首；未知版本/平台、重复身份、损坏字段整批失败。
字段白名单保留五平台重新解析所需身份及基本展示信息，丢弃任意扩展字段、带参数地址、账户/脚本/下载信息。
本地记录仅在预览计数，不恢复路径权限；默认列表映射到 `lx:default`，收藏映射到 Kiyori favorites。
设置入口通过 SAF 预览并选择合并或替换同 ID 内容，其他列表保留；使用 MusicWorkspace 原写入锁及
MusicLibraryStore 原子加密写入，落盘成功才发布内存。短暂提交区不可取消；其他资料编辑等待或禁止。
本次会话保留旧列表供撤销，之后任何持久资料修改使撤销失效，不声称跨进程撤销。
导出为 `playList_v2` JSON 在线列表子集，预览明确不含歌词附件、音质缓存、列表云关联及其他业务域；
含本地文件/直链时整批拒绝，编码后用同解析器验证再交给文档提供器。完整业务备份和持久撤销仍属后续。

读取 `playList_v2`、`playListPart_v2`、`allData_v3` 及源码已有 legacy 分支；根据真实格式解码，不仅按 `.lxmc` 扩展名猜测。解析层限制输入大小、嵌套、解压比和条目数，拒绝路径穿越；先预览版本、列表/曲目数量、冲突和不支持字段，再按用户选择合并或替换。

保留来源文件不变；事务导入，提前形成可恢复快照；不导入 Cookie/token/password、过期播放地址、别的设备文件权限与“已下载成功”的虚假事实。脚本可以作为待启用内容导入，不能随数据恢复立即执行。

导出分为 Kiyori 完整业务备份和 LX 兼容子集。导出前展示被省略的字段与原因，未知版本不能静默丢数据；往返测试比较曲目身份、重复项、顺序和歌词，而不只比较总数量。

### 10.2 Kiyori WebDAV

使用用户指定端点下的独立空间，例如 `/Kiyori/Music/v1/`，不覆盖 `/LX_Music/`。采用不可变版本文件 + manifest 指针或等效的可原子提交布局，manifest 使用 ETag/If-Match 条件更新；初建使用防并发条件。服务器不支持必要条件写入时，明确禁止自动双向同步，可由用户选手动备份模式，不静默覆盖。

本地 mutation 与 outbox 在同一数据库事务产生，每项有稳定 operationId。每批同步冻结 revision 与 op IDs，服务端确认后只删除这一批，过程中产生的新操作继续留存；失败保留 pending。远端 revision 变化先拉取合并，再显示无法自动解决的冲突。

重命名、重排、删除采用稳定列表/条目 ID、版本与 tombstone；不能用手机时间戳“谁晚谁赢”代替冲突协议。列表身份不变的独立增量可合并，删除与编辑、并发重排等冲突必须有确定策略或用户决议。

同步白名单为业务列表、可选听歌历史、不敏感音乐偏好；下载记录只能作为历史引用，不恢复本机传输队列或文件存在状态。脚本备份单独 opt-in，内容可能带用户自填密钥，不能仅删除几个设置 key 就声称已完全脱敏。是否增加端到端备份加密留作独立选项，不把 HTTPS 宣称为服务端不可见。

### 10.3 OneDrive

采用 OAuth 授权，应用不接收微软账号密码；凭据加密保存，刷新 single-flight，退出使在途请求代际失效。参考使用用户填 Client ID、设备码/授权码等路径；Kiyori 需明确自己的 app registration 与回调方案，不能照搬上游身份。

只读云盘能力优先最小读取权限；用户选择上传时单独请求相应写权限。目录分页和取消有界；只保存 account/drive/item 身份，临时下载 URL 按需解析，不进入通用备份。预授权下载 URL 不带 Graph bearer 跨域发送。

原 LX WebSocket 同步服务器另为 P8：核对 hello/version/auth 与加密格式，建立独立协议夹具，并在用户提供测试服务器后验收。当前不承诺与原客户端 WebDAV 多写者强一致互通。

## 11. UI 与交互边界

- 工具箱音乐入口由 Shell 注册，不增加第六底栏；进入音乐保留来源返回。音乐子页关闭回到真实来源，后台音乐页面不抢 Back。
- 推荐、搜索、曲库使用 Kiyori typography、颜色、图标、卡片、底部抽屉；参考项目的自定义全局主题不另建体系。
- 2026-09-28 用户修改退出合同：底部播放条只在音乐工作台内显示；点击进入封面/歌词详情。退出后由 Shell 挂载可拖动音乐悬浮球，长按显示右上角关闭入口，关闭停止音乐并撤销会话；不再在主底栏上方挂长条。
- 悬浮球与浏览器复用球体和长按关闭策略，独立保存位置与会话。文档沉浸界面不显示；无底栏页面仍可恢复，不新增主底栏。
- 音乐设置保持来源返回；通用通知、权限、下载、代理设置跳原 owner，音乐专属音质/歌词/播放模式留在音乐分组。
- 列表支持稳定 key、懒加载、分页、局部状态更新；播放位置高频流只驱动进度/歌词组件，不使整个 Shell、歌曲列表反复重组。
- TalkBack、48dp 触控目标、长标题、深浅主题、大字体、横屏/分屏、左右滑与 Shell Pager 手势冲突列入验收。不要把桌面歌词 overlay 默认开启；首次启用走现有权限中心。

## 12. 分阶段实施及退出条件

| 阶段 | 范围与主要落点 | 依赖与完成条件 |
| --- | --- | --- |
| P0 方案冻结与技术验证 | 正式 `docs/TODO/music_player_migration/index.md`、音乐架构契约；无 Surface/后台原型、账号请求夹具、UI 草图、TTS/录音焦点核对 | 已批准实施；每项未知有证据或明确限制，未通过不扩展 UI 功能 |
| P1 播放底座闭环 | PlayerSession/Models/runtime/AIDL/Manifest、主进程媒体服务、Session adapter、基础音乐领域库与播放快照、AI 旧入口、工具箱与基础 mini bar | 本地样本可后台播放；系统控制一致；音乐→视频→手动恢复；旧视频行为与 AI 工具兼容通过 |
| P2 网易云只读在线闭环 | provider、账号 owner、Browser Profile 认证、搜索/详情/URL/基础歌词 | 搜索→选曲→播放→下一曲；匿名/登录/过期/音质不符状态清楚；快速切歌不串流 |
| P3 完整音乐体验 | 原生详情页、歌词、队列模式、历史、推荐、账户歌单、评论、MV | 对照功能矩阵验收；真实账号写操作在用户授权测试数据上验证；重复提交可控 |
| P4 本地与离线 | 文件索引投影、本地元数据实体扩展、现有下载扩展、FFmpeg 元数据处理、SAF | 本地/在线身份清晰；弱网续传条件正确；任务/附件失败可恢复；无第二下载库 |
| P5 多源与 LX 脚本 | 平台 providers、QuickJS 限制/适配、脚本管理 | 各源能力按实测表验收；脚本超时/取消/禁用/更新/隔离测试；不开默认自动换源 |
| P6 数据迁移与云端 | LX import/export、事务 outbox、独立 WebDAV、OneDrive | 格式往返、冲突、并发编辑、断网、账号切换、传输恢复和凭据排除通过 |
| P7 系统完善 | 桌面歌词、组件、定时停止、链接导入、可选搜索补充、AI 新能力、性能优化 | 设备交互与耗电证据；权限拒绝可恢复；新增外部动作遵守权限合同 |
| P8 LX 持续互通 | 原服务器协议和受限制的旧 WebDAV 互通评估 | 独立测试端与多设备验证；不能降低 Kiyori 自身同步的数据安全性 |

关键路径：P0 → P1 → P2 → P3；P4 为离线、备份和云上传基础；P5 依赖统一 provider/网络/播放契约；P6 依赖稳定数据模型与凭据边界。每阶段交付可用闭环，但整项迁移只有矩阵内承诺的阶段均验收后才能称为完成。暂不提供无依据的固定工期；P0 后按实测缺口估算。

预计新增生产目录以 `com.kiyori.capability.music`、`com.kiyori.feature.music`、`com.kiyori.integration.operit` 为边界候选；后续业务扩展前按仓库正式布局校准。旧播放器、BrowserDownloadSupport、文件索引、Profile owner、QuickJS JNI 只做本功能所需扩展，不批量搬包或重构。

## 13. 验证计划与失败反查

下表为未来验收，不是本轮执行结果。

| 风险 | 必须取得的证据 |
| --- | --- |
| 无 Surface 音频/切换 | 音频加载不依赖 Surface；MP3/FLAC/M4A/长音频；封面不生成视频窗口；视频 lease 回归；单引擎与 PID/代际证据 |
| 生命周期 | 锁屏持续 60 分钟，后台切 app、回到页面、划掉任务、通知暂停/停止、进程死亡、强制停止；不异常自启发声 |
| 系统音频 | 蓝牙/有线耳机、断连、来电、其他播放器焦点、TTS 和麦克风录音；用户暂停后不因焦点恢复自动播放 |
| 队列竞争 | 连点至少 100 次、A/B/C 响应逆序、取消、重复曲目、清空/删除/重排、循环与随机轮次；唯一实际输出 |
| 音频来源 | HTTP/HTTPS、Range、过期 URL、错误 MIME、付费/地区/无权限、真实返回低音质、代理 RULE/GLOBAL/DIRECT 与系统 VPN |
| 账号隔离 | 登录/退出/换号时旧请求不能覆盖；普通浏览器 Cookie 不被清；Cookie/token 不进入日志、备份或脚本 |
| 歌词与历史 | seek/倍速/暂停/缓冲同步；翻译错位夹具；实际累计而非进度跳转触发；上报关闭时零远端打点 |
| 本地与下载 | 1 万曲目候选曲库的分页/扫描性能记录、重复目录、失效 SAF、外部文件改名、低空间；中断/重启；206/ETag；标签失败只重做附件 |
| 脚本 | ABI 固定夹具、真实用户授权脚本、死循环/内存过量/超大响应/跨域凭据/禁用后回调；native 崩溃隔离 |
| 同步 | 两客户端同增同删、重排冲突、时钟不同步、弱网、远端 412、上传成功但响应丢失、同步期间继续编辑、坏备份、事务回滚 |
| UI | 典型手机/平板宽度、深浅主题、大字体、TalkBack、键盘遮挡、全屏/Back/手势、mini bar 不遮 AI 输入和文件操作 |
| 回归 | 既有 Browser、mpv 视频、下载、文件管理、代理和八个 music_* AI 工具 |

单元/策略测试重点复用现有 PlayerPolicyTest、PlayerSurfaceLeasePolicyTest、PlayerRuntimeProtocolPolicyTest、PlayerMediaProxyBridgePolicyTest、BrowserDownload*Test、WebSessionProfilePolicyTest；新增测试覆盖真正的契约和竞态，不用逐行镜像实现测试凑数。

每个实际修改阶段串行执行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 并核验 APK 路径、时间、元数据；相关单元和专项检查依据风险执行。最终按项目 `.venv` 运行正式准备检查；仅形成候选提交后才运行 fresh-clone。涉及 JNI 时验证 ABI/16KB；不因音乐功能顺带升级全部依赖。

真机至少覆盖项目最低支持版本附近与新 Android 版本的 ARM64 设备，并记录型号、系统、APK SHA-256 与结果。音质实际回包、锁屏续播、蓝牙、服务限制和耗电都不能由构建成功替代。性能阈值在 P0 使用现有 APK 与目标设备确定，不无依据承诺功耗/无缝时长。

## 14. 迁移回滚与来源

- 各阶段在当前 main 上形成最小可审查差异；提交推送需用户另行明确授权。回滚使用对应变更的可审阅逆向修复，不清理未知工作区。
- 数据迁移前保留版本化快照；导入失败事务回滚；新数据格式不得被旧代码误读，回退 app 前检查 schema 兼容。同步新 namespace 避免污染用户原 LX 数据。
- 音乐功能不可用时保留曲库，显示明确原因；不自动调用外部播放器或切引擎。P0 原型不得长期成为生产回退路径。
- LX 仓库 LICENSE 为 Apache-2.0，Kiyori LICENSE 为 GPLv3 文本；逐文件记录原作者、来源 SHA、许可证、修改说明和实际复制内容。分发时保留许可证及适用归属，具体要求见 [Apache-2.0 原文](https://www.apache.org/licenses/LICENSE-2.0)。不能从顶层许可证推断所有图标、字体、内嵌 vendor 代码或服务内容具有相同许可。
- 原项目品牌 logo/font 不直接当作 Kiyori 新资产；优先现有图标系统。网络音乐服务的账号权限、内容可播放/可下载状态与代码许可证分别处理，本方案不承诺跨账号获得不可用内容。

## 15. 当前未知项及开工前后的边界

已完成方案级澄清；以下不是要求用户现在交出密码或立即操作设备：

1. 无 Surface mpv 输出、音频→视频→音频以及后台服务的现有 native 实际行为：P0/P1 验证。
2. 网易云真实接口、验证码登录、账户音质权限、第三方源和脚本端点当前可用性：尚未登录/请求服务；P2/P5 用获授权账号/样本验证。
3. 现有音乐 AI 返回格式的全部边界与新 Player adapter 对齐：保留八个既有工具，P1 兼容测试。
4. QuickJS 受限进程、内存限制与 Promise/timer/request ABI 的实际开销：P5 技术验证；不承诺任意未知脚本全兼容。
5. OneDrive app registration/client ID 与可使用账号类型，用户实际 WebDAV 条件写入支持：P6 配置前核对。
6. 具体 UI 草图、无底栏/键盘时 mini bar 的尺寸和动效：P0 用 Kiyori 当前页面证据评审。
7. 严格无缝播放、crossfade、系统音频 offload、bit-perfect 输出不是本轮已确认能力；不能把参考 Track Player 的开关直接宣称 mpv 可等价支持。若要纳入硬性验收，须在实施前单列。

建议默认：关闭启动自动播放、关闭远端听歌上报、关闭自动启用脚本与同步、关闭桌面歌词；用户主动播放后音乐支持后台继续；不要求音乐首页依赖账号或同步配置才能打开。

实施已于 2026-09-26 获得批准。本地阶段完成不等于账号、云端、设备或提交推送授权。

## 16. 证据与交付入口

静态调研已完成；实现、验证结果、APK 与待验收边界统一记录在[音乐移植专项](../../TODO/music_player_migration/index.md)，不在此复制阶段测试数字。

### 2026-09-28 已实现的业务边界

`MusicWorkspace` 只持有曲库、收藏/自建列表、搜索会话、音乐设置和音源资料；播放队列、进度、
运行时和系统控制仍由 `PlayerSession` 持有。`MusicLibraryStore` 在 no-backup 目录使用
Keystore AES-GCM 与 AtomicFile，读取失败禁止覆盖原文件。无账户或云写操作。

`MusicCatalogApi` 与 `MusicCatalogSearch` 依据 LX `e8c7ec14` 的 musicSdk 实现五平台匿名歌曲、
歌单检索/详情与基础歌词；专辑、歌手按参考 SearchResultList 仅支持网易云。曲目身份独立于临时
URL，酷狗以 hash 区分版本。显式聚合按来源交错排列，不按歌名合并版本；每源独立页码，失败保持
原页重试、结束源不再请求，错误不能伪装为空结果。搜索代际绑定查询/类型/平台，编辑、清空和切页
使旧结果失效。目录详情独立代际与分页，返回保留搜索状态；歌手与咪咕/酷我歌单支持续页。
咪咕单页固定 30 首，网易专辑使用 `/api/v1/album/` 加密请求；酷狗公开歌单沿用 LX 的 HTTP
目录端点，不携带凭据或脚本密钥，不执行页面 JavaScript，只解析数据数组。
左抽屉排行榜与按链接打开歌单仍为网易云。音源解析选择指定音质，不提供自动换源/降级。

所有音乐导航页顶栏使用 AI 对话的 `KiyoriSearchGeometry.icon`、标准工具栏高度与单次状态栏
inset，标题沿用图片分类页的 14sp SemiBold。在线页右侧四类检索、输入框左侧六源菜单；小屏类型
可横向滚动。底栏只避让系统栏，Dialog 使用局部 ADJUST_NOTHING，内容单独消费键盘 inset 并扣除
底栏已占高度，输入不顶起播放条；不修改宿主 Activity 的输入法策略。
音乐历史复用浏览器 SearchHistoryTag 与清空确认组件，独立资料仍由 MusicWorkspace 保存；暂存
删除在“完成”提交，Back 丢弃草稿，设置/抽屉覆盖时不拦截返回。

`MusicSourceService` 是非导出 `:music_script` isolatedProcess，宿主应用跳过该进程的业务初始化。
QuickJS opt-in 限制为 32 MiB 内存、512 KiB 栈，每次执行 3 秒 watchdog；宿主完整调用限时 35 秒。
脚本与单次网络响应各不超过 256 KiB；桥只提供事件、Promise、有限 timer/request，拒绝通用 HostBridge。
`driveMusicSource` 保留初始化、动作及回复产生的全部待发请求，64 次网络预算覆盖整个执行会话；
取消传播，网络失败向脚本回复脱敏错误。导入仅验证初始化，不执行可选更新请求，不自动更新脚本。
请求经 PLAYER 统一路由；无共享账户/Cookie，公开 HTTPS 目标，拒绝跳转与私有地址；保留真实状态码。
代理模式由用户配置的代理执行目标 DNS，直连额外校验实际连接地址。任意第三方脚本兼容和设备隔离效果尚待实测。

本地音乐投影同一 `FileManagerCategoryCatalog`，音频/歌词下载交给同一 `BrowserDownloadManager`。
用户资料和临时音频样本不入库；平台算法移植归属与 Apache-2.0 文本打包于 `assets/music/`。
操作说明见[音乐播放器指南](../../user-guide/music_player.md)。这些事实不将账户、同步、桌面歌词或完整 LX 设置矩阵标为完成。

音乐设置的两个入口共用 `MusicSettingsContent`，建立 `KiyoriSettingsTheme`、不透明 Surface、
折叠标题与系统返回处理。工作台内设置是局部覆盖状态，不改写 `MusicWorkspace.tab`，不压入主设置栈；
底层业务页面保留组合和滚动状态，在设置显示时隐藏无障碍背景、释放歌词常亮。

设置根按音源、本地资料、播放、歌曲歌词、桌面歌词、列表、历史、下载、备份组织。桌面歌词进入
同页详情，按显示与锁定、文字样式、窗口位置分组；根列表与歌词详情分别保存滚动位置，Back 先返回根。
音质摘要与选择面板使用相同名称；下载歌词附加选项按依赖排列。曲库导入期间禁用资料偏好修改，
即时播放模式与音量仍由 PlayerSession 控制。滑块保留拖动草稿并在松手保存，导入、导出和音源操作
在启动协程前锁定动作，失败保留当前确认/输入并显示错误。
音乐与文件管理复用 `KiyoriModalNavigationDrawer` 的遮罩、动画和 Back 合同；抽屉宽度与品牌标题
消费 AI/文件管理已有设计组件。该容器不持有业务导航状态。

`MusicWorkspace.canEdit` 区分资料已读取和实际可写；加载或解密失败时禁止内存编辑与文件覆盖。
播放历史等待资料读取后合并；收藏/列表达到上限明确失败，不静默挤出旧收藏。
下载管理仅投影原下载 owner，前台周期刷新，取消与删除记录均调用其既有动作。
音源自身 35 秒超时转换为可见失败，外层取消保持传播；音乐专属暂停由 `PlayerSession.pauseMusic`
处理，解析期间取消音乐不暂停仍持有引擎的视频。

`MusicListPolicy` 提供列表显示投影、批量去重容量检查和位置调整。多选存储稳定 `MusicTrack.key`，
按 tab/列表/平台隔离，结果更新后与可见歌曲求交；弹层操作捕获目标列表和曲目身份快照。
批量收藏和列表更新仅由 MusicWorkspace 发布一次资料快照，容量失败不发布部分结果。
显示排序不写入原列表；用户明确位置调整则保留批次内部原顺序并回到原顺序显示。
`PlayerSession.moveMusicItem` 按队列位置保留当前 occurrence，重复 URI 不合并；重排保留进度、模式、
音量与解析状态，待返回的音源只更新最新队列中的同一当前条目。
