# 哔哩哔哩模块与账号内容

## 入口与所有权

工具箱只展示 `toolbox.bilibili`（哔哩哔哩），复用产品账号、原生路由、Kiyori 主题、
`PlayerSession`、`BrowserDownloadManager` 和隔离进程 FFmpeg。用户操作见
[使用说明](../../user-guide/bilibili_library.md)。

`BiliLibraryApi` 消费同一 `BangumiApi` 官方 API 客户端和 WBI 签名。
`BiliLibraryController` 持有单页列表与游标；账号、页面变化取消旧请求并校验代际。
`BiliLibraryActions` 是 UI 到已有播放器/下载器的适配器，不属于平台数据层，不持有后台执行器。
登录弹窗直接复用设置的 `BilibiliLoginDialog`，没有第二份 Cookie 存储。

## 五栏、会话与兼容

五栏共用宿主的晨雾背景。我的内容区按宽度和字体缩放使用 2–4 列，所有入口仍走原账号校验。
视频和番剧的编号格式在输入聚焦时提示，可用音质和清晰度在资源选择处说明。

`BiliHubScreen` 的底栏依次为推荐、热门、番剧、影视、我的；默认推荐，模块存活期间保持选中栏目。
五栏保留图标下文字，复用[全软件固定底栏](product_shell.md#主题与系统栏)的50dp内容高度与紧凑图文几何，
系统安全区只消费一次；栏目为Tab语义，整格可点击，选中态沿用主题强调色。
访问过的页面保留组合状态，隐藏页面不测量/放置，不参与触摸和无障碍树；栏目活动信号与
`LocalIsCurrentScreen` 合并，后台不处理 Back、焦点或自动分页。列表、筛选和位置保留在会话内存，
不把私人列表或签名 URL 写入 SavedState；进程重建按保存的栏目/关键词重新请求。
搜索、详情、评论、个人内容子页与索引隐藏模块底栏，逐级返回原来源；根页退出交给 Shell，
不把切栏记录变成返回栈。视频/影视详情直接复用资源详情与评论，番剧详情的资源按钮进入同一能力。

旧 `BilibiliBangumi` / `BilibiliLibrary` Screen 继续解析，但不作为目录独立入口，分别定位番剧/我的。
`ToolboxPreferences` 在首次发出数据前原子合并旧工具 ID 的常用、排序、归属与颜色；映射幂等，
冲突优先新入口、旧视频、旧番剧，保留其他工具与用户分组。账号、下载和媒体文件不迁移。

| 栏目 | 数据与行为 |
| --- | --- |
| 推荐 | WBI `/x/web-interface/wbi/index/top/feed/rcmd`；刷新重开批次，继续加载推进 `fresh_idx/fresh_idx_1h`；仅展示支持的视频卡片，按视频身份去重 |
| 热门 | `/x/web-interface/popular`，`pn/ps` 分页，`no_more` 结束；与推荐来源独立 |
| 番剧 | 保留时间表、推荐、索引、搜索与选集，见番剧契约 |
| 影视 | 电影 2、电视剧 5、纪录片 3、综艺 7；`/pgc/season/index/result` 与 `/pgc/season/index/condition`，每类独立筛选与位置；WBI `media_ft` 搜索 |
| 我的 | 账号、链接解析和八类个人内容，复用原资源页 |

`BiliBrowseController` 持有新浏览列表的批次、加载、错误、代际和暂停状态。隐藏时取消读取，
恢复时仅续接未完成请求，不刷新已加载列表；账号验证版本变化丢弃旧结果。刷新失败保留内容并重试
第一页，分页失败重试同一页。推荐没有明确结束游标，空的原始批次结束；过滤或去重后没有新增内容时
暂停自动加载并显示“继续加载”，不无限自动补请求。每个新浏览会话最多保留 600 张卡片，达到上限
明确提示刷新，不滑动删除已经浏览的卡片；单条正文不截断。影视条件由服务端提供，不复制番剧条件。

推荐与热门的关键词搜索复用 `search_type=video`；影视搜索为四类内容联合检索。新影视详情支持
服务返回的系列作品、正片和附加分集。可发现不表示可完整播放；会员/地区/试看/DRM 边界保持原义。
模块只读取推荐和账号内容，不自动提交曝光、观看心跳或历史，不承诺 Kiyori 内观看同步改变官方推荐。

## 页面与协议

首页账号卡、资源链接输入、个人内容入口对应 bilibilias 的用户与解析页面。
“我的”复用原哔哩视频页面。首页与番剧共用 `BiliAccountCard`、
`BiliParseField`；链接解析与顶栏关键词搜索是不同操作。搜索通过同一 WBI 客户端调用
`/x/web-interface/wbi/search/type?search_type=video`；`BiliVideoSearchController` 持有页码、代际及结果，
取消和换词拒绝旧响应，分页错误保留列表并重试原页；账号更新重新搜索，不沿用旧账号结果。
搜索顶栏共用 `BiliSearchTopBar`，内部直接使用文档工作台的 `KiyoriFileSearchTopBar` 与相同输入几何，
清空按钮始终预留 32dp 槽位，空值/输入不会改变顶栏高度；系统大字体仍可按文字高度伸展。
页面普通顶栏按 AppContent 工具页的 14sp 半粗标题、返回键与分隔线呈现。五个栏目根页共用下载、搜索两个操作，顺序、图标尺寸与48dp触摸槽位统一。

个人视频列表与搜索结果共用 `BiliVideoCard`：手机两列、宽屏增加列数，4:3 封面、6dp 网格间距，
两行标题与作者行。视频及番剧封面卡片以白色 `surface` 置于浅灰 `groupedPage` 画布，
深色使用同一语义角色；卡片内标题与元数据分层，点击反馈使用 Material 组件。
封面底部在暗色渐变上显示实际播放量/弹幕量/时长，无数据则省略，不伪造直播、
关注状态或统计。更多菜单只提供已实现的详情和复制链接操作；搜索 HTML 高亮按纯文本解析。
支持点赞、投币、收藏夹及内容、历史、追番、追剧、稍后再看、投稿；空列表和请求错误分别呈现。
点赞/投币接口只返回近期集合，不承诺完整历史；收藏夹、追番、投稿按页码推进，历史使用服务端
`max/view_at/business` 游标。分页失败保留旧内容，重试同一游标；刷新失败重新请求第一页。
个人列表与视频搜索接近底部自动请求下一页，加载中/错误/结束不自动重复请求。
个人列表使用共享紧凑搜索框筛选已加载内容；筛选时暂停自动分页，避免为了本地筛选遍历整个账号。
清空筛选后恢复滚动加载；点赞/投币仍受服务端近期集合边界约束。

支持 BV/av、ss/ep、完整链接和 b23.tv 短链；短链跳转不携带账号，沿用官方域名白名单。
详情保留 UGC 分 P、API 返回的合集章节、PGC 正片和附加章节；播放队列仅在切集时解析下一项。
分享链接中的 `p` 参数和指定 EP 定位到实际分集，分 P Referer 保留页号。
清晰度、编码和音轨只展示当前 playurl 实际返回的 DASH 流；无资源、权限、地区或验证错误明确显示。
播放中的“画质”入口同样只展示实际视频流，按画质 ID 合并编码；切换时重新解析带时效的 URL，优先保留编码与音轨。指定画质未返回时明确失败，不将较低画质当作成功。
点击封面进入资源详情后，首个可播放流自动交给同一 `PlayerSession` 的悬浮展示；同一次详情的账号刷新、评论返回和编码选择不重复自动播放，选择新分集则播放新分集。缺少悬浮权限时沿用原播放器授权流程；解析或启动失败明确提示。
切换委托同一 `PlayerSession`，解析期间旧视频继续播放，提交时使用最新位置、原暂停和倍速；不重建页面、队列、弹幕或 Surface。切集、关闭与新加载取消旧解析，迟到结果不能覆盖后来的视频。网络及解码切换的可见停顿单独现场验收。
共享解析器兼容 `baseUrl/base_url` 和 `baseUrls/base_urls` 首项字符串或对象；有主地址时必须校验该主地址，失败不偷偷改用备用源。
DRM 明确拒绝；试看仍能辨识为试看，但不能作为完整视频加入下载，批量创建同样校验。
批量下载逐集重新解析并匹配所选质量/编码/音轨，失败停止并报告已创建数量，不静默选择较低质量。
详情以紧凑封面、标题/作者/统计、分集、播放下载、字幕和附加资源排序；媒体选项使用 44dp 最小高度
的选择行，长文字可换行，不以固定高度裁切大字。短简介不显示多余展开按钮，单集不显示批量选集。
下载记录入口只保留顶栏图标与任务成功提示，移除详情底部重复入口。

| 内容 | API |
| --- | --- |
| 点赞 / 投币 | `/x/space/like/video`、`/x/space/coin/video` |
| 收藏 | `/x/v3/fav/folder/created/list-all`、`/x/v3/fav/resource/list` |
| 历史 / 稍后再看 | `/x/web-interface/history/cursor`、`/x/v2/history/toview` |
| 追番 / 追剧 / 投稿 | `/x/space/bangumi/follow/list`、`/x/space/wbi/arc/search` |
| 视频详情 / 媒体 / 字幕列表 | `/x/web-interface/wbi/view`、`/x/player/wbi/playurl`、`/x/player/wbi/v2` |
| 番剧详情 / 媒体 | `/pgc/view/web/season`、`/pgc/player/web/v2/playurl` |

## 评论区

详情评论入口以当前 `BiliPart.aid` 绑定普通视频、合集视频或番剧分集；没有有效 aid 时说明原因。
主列表使用 `/x/v2/reply/wbi/main`，热门 `mode=3`、最新 `mode=2`，`pagination_str.offset` 原样
传递服务端不透明游标；楼中楼使用 `/x/v2/reply/reply`、`root/pn/ps`，不预先抓取所有回复。
`BiliCommentsController` 保存独立列表、游标、错误和请求代际；切换视频/排序取消旧任务，账号变更
关闭旧评论页，迟到响应不能覆盖新结果。网络分页失败保留内容、重试原游标；热门会话可以用相同游标返回新评论，因此不能只按游标相等判断停滞。只有游标缺失，或游标重复/循环且去重后没有新增评论时，才保留内容并停止翻页，显式提示刷新会话。

游标原样传递，包括 Base64 中的斜杠和等号，`seek_rpid` 只用于首页；空批次以服务端 `is_end` 判断结束，有后续游标但无新增内容时暂停自动加载、允许手动继续。新会话、排序和成功刷新定位顶部；首屏顶部锚点与底部状态项分离，离开顶部后才自动分页。隐藏列表取消并恢复未完成请求，已加载会话不因前后台切换重新读取。

详情与评论、主评论与楼中楼逐级返回。列表展示置顶、昵称、头像、发布时间、平台位置文字、点赞数、
回复预览，长文可展开与选择复制；评论配图只允许 HTTPS hdslb.com 及其子域，点击查看原图。
图片请求不携带产品 Cookie，评论正文按纯文本显示，不执行 HTML、外部链接或脚本。评论列表只留在
会话内存；错误/关闭/空列表分别呈现。只读浏览不提供发送、点赞、举报、关注等账号写操作。

## 下载与恢复

任务 `sessionId=bilibili:<part identity>` 仅用于筛选同一 manager 的任务。视频 MP4、音频 M4A
直接下载对应 DASH 流；音视频模式为一个视频主任务附带 `companionAudioUrl`。
主视频按原分片机制下载，完整后记录 `mediaPayloadReady`；音轨由同一任务 transport 下载，
随后 FFmpeg 以两个本地输入和明确 stream map 无损重封装 MP4。FFmpeg 不接收网络 URL 或 Cookie。
哔哩任务显式使用 GET Range 探测大小及续传能力；已实测部分签名 CDN 对 HEAD 返回 404，
不能用 HEAD 失败判断资源不可下载。通用下载任务原探测策略保持不变。

音轨下载和合并阶段显示不确定进度，不能用已完成的视频百分比代表整个任务完成。
暂停、取消、后台网络限制和并发仍归原下载 owner。音轨或合并失败保留原视频分片；重试重用视频，
重新下载音轨。临时合并目录仅用内部 UUID 构造；成功发布后删除原分片，失败不报告完成。
下载状态 JSON 增加可选音轨 URL 和主视频完成标记；旧任务默认无伴随音轨，音乐后处理不变。

字幕列表与 playurl 独立请求；可按语言导出 SRT、ASS 或原 JSON。转换在宿主完成后以 inline
任务写入同一下载器、目录和 SAF 流程。尚未落盘的 inline 任务不能跨进程恢复，重启后明确失败，
需回到详情重新下载。字幕不会自动嵌入视频。
封面为独立 HTTP 下载；弹幕为固定 `comment.bilibili.com/<cid>.xml` 端点的当前快照，
通过同一 inline 下载保存，不承诺完整历史。字幕和弹幕响应上限均为 4 MB，超过时明确失败。
公开资源按 `Content-Encoding` 解码；deflate 根据头部区分 zlib 封装与 raw deflate，
解压前后均受上限约束，不将压缩数据直接当作 XML。

## 参考页面与交互映射

| bilibilias 来源 | Kiyori 落点与行为 |
| --- | --- |
| `UserScreen`、账号内容子页 | `BiliLibraryScreen` 的账号卡、八类内容和收藏夹；已加载内容可筛选，详情往返保留列表位置 |
| `DownloadInfoScreen` | 清晰度、编码、音质独立选择；用 AVC/HEVC/AV1 和音质名称替代裸编号，展示分辨率、帧率、码率 |
| `VideoDownloadScreen`、`ASEpisodeSelection` | `BiliPartSheet` 单选/批量、合集名称、分集搜索、全选/反选/清空和正倒序；LazyColumn 组合可见行 |
| `AnalysisScreen` | 作者、统计、可选中简介、复制编号/分集链接、预计大小、三种媒体模式、全部语言字幕、独立封面与弹幕 |
| `DownloadScreen` | 模块内 `LocalBiliOpenDownloads` 打开独立全屏“哔哩哔哩 · 下载”页，`BiliFeatureHost` 注入 `KiyoriDownloadDrawerHost` 的任务面板和操作，不打开全局底部抽屉 |

所有页面继续采用 Kiyori Material 主题；详情与下载页往返保存分集、媒体选择和滚动位置。
账号登录由首页账号卡进入；重复操作反馈消费后清空，加入下载的提示进入同一全屏下载页。
下载页显示原下载 owner 的全部来源任务，提供原查询、过滤、管理与设置操作；没有第二下载数据库。
来源页保留组合与滚动状态但不测量、不进入触摸/无障碍树，暂停后台分页及 Back；
全屏页不显示模块底栏，返回恢复原栏目、详情和选择状态。浏览器、负一屏仍使用原全局下载抽屉。
字幕重载优先保留所选语言；选集搜索键盘避让，批量操作可换行，“全选”在筛选时标为“选中结果”。
分集选择使用 `KiyoriModalBottomDrawer` / `KiyoriDrawerScaffold`，与下载抽屉共用底层三态拖拽组件，
固定标题/确认区，正文列表占用剩余视口，不重复添加系统栏和键盘避让。全局下载抽屉显示所有来源的任务。
预计大小由服务端码率与时长计算，不能代表最终文件字节数。文件名包含所选流编号和编码，
最终冲突处理由原下载 manager 负责。

## 隐私、限制与来源

- 产品凭据仅发送到固定 `https://api.bilibili.com`；字幕仅接受 HTTPS 的 hdslb.com/bilibili.com
  域及子域，不附带 Cookie，不跟随重定向；媒体沿用 bilivideo/bilibili 域白名单。
  常规端口为 80/443；8082 仅允许 `*.mcdn.bilivideo.cn` 且路径为 `/v1/resource/upgcxcode/`。
  官方 playurl 实测边缘节点额外允许 `https://*.edge.mountaintoys.cn:4483/upgcxcode/`，不允许其 HTTP、其他端口、其他路径或相似域名。
  拒绝用户信息、fragment、未知端口和相似域名；无效 URI 不把原始签名地址带入错误。
  账号已有 `buvid3` 时不重复追加匿名会话 Cookie。
- 页面不持久化账号内容列表。切换账号或验证版本更新使旧结果失效；凭据不进入 SavedState。
- 下载器为了恢复任务在应用私有任务文件中保留媒体 URL（可能含短期签名），不写产品 Cookie；
  URL 从错误和日志脱敏。删除下载记录使用原下载管理的规则。
- 参考 `bilibilias@c8881c1bfc9a4368047a4c4e4000fb2ca8da8cac`（Apache-2.0）：
  `UserScreen`、`LikeVideoViewModel`、`UserFolderScreen`、`UserPlayHistoryViewModel`、
  `BangumiFollowViewModel`、`BILIBILIWebAPIService`、`VideoDownloadScreen`、`DownloadInfoScreen`、
  `SubtitleDownloader`；Kiyori 改写为既有 Compose、OkHttp、账号和下载 owner 的适配实现。
- 刻意差异：不移植参考应用统计、冻结视频、TV 解析通道、独立下载库与设置；不提供互动视频图遍历、
  FLV 多段下载、内嵌字幕/封面/弹幕、MP3 转码或 AI 原声翻译。分 P、UGC 合集、PGC 分集、
  三种字幕导出、封面和当前弹幕 XML 可用；下载记录编辑继续使用全局下载管理。

## 验收边界

JVM 夹具覆盖字段、分页、代际、Cookie 隔离、字幕转换、下载恢复字段和 FFmpeg 参数。
`BiliLibraryLiveTest` 只在显式设置 `KIYORI_BILI_LIVE_CONFIG` 时联网，配置指定私有 Cookie 文件、
目标、输出目录和桌面 FFmpeg；执行生产 API、原下载 transport Range/完整下载、合并及字幕转换。
仅配置 `include_danmaku=true` 时额外读取当前弹幕；任何 HTTP 412/429 或业务风控必须停止后续联网。
默认 CI 跳过该测试，凭据、配置、媒体 URL 与输出不能提交。桌面 FFmpeg 不代表 Android runtime 验收。
配置 `probe_only=true` 时只执行六个问题样本的生产解析与有界 Range 读取，每种域族最多一条视频及一条音轨，并验证三个 EP 的番剧解析；不读账号列表、不执行完整媒体下载。
完整测试可用 `include_account_lists=false` 限定为媒体验证，`quality` 控制请求档位（默认 127）；实际完整下载仍只取 360P AVC 与标准高品质音轨，并限制每条资源不超过 40 MB。
构建不能代替账号列表实时风控、会员地区权限、设备播放、长下载、SAF、暂停恢复、进程重启和
深浅主题/大字体验收；专项继续保持 `verification_pending`，见[开发记录](../../TODO/bilibili_toolkit/index.md)。
