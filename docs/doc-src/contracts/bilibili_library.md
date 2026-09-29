# 哔哩资源与账号内容

## 入口与所有权

工具箱 `toolbox.bilibili_library`（哔哩资源）复用产品账号、原生路由、Kiyori 主题、
`PlayerSession`、`BrowserDownloadManager` 和隔离进程 FFmpeg。用户操作见
[使用说明](../../user-guide/bilibili_library.md)。已有哔哩番剧入口保持独立。

`BiliLibraryApi` 消费同一 `BangumiApi` 官方 API 客户端和 WBI 签名。
`BiliLibraryController` 持有单页列表与游标；账号、页面变化取消旧请求并校验代际。
`BiliLibraryActions` 是 UI 到已有播放器/下载器的适配器，不属于平台数据层，不持有后台执行器。
登录弹窗直接复用设置的 `BilibiliLoginDialog`，没有第二份 Cookie 存储。

## 页面与协议

首页账号卡、资源链接输入、个人内容入口对应 bilibilias 的用户与解析页面。
支持点赞、投币、收藏夹及内容、历史、追番、追剧、稍后再看、投稿；空列表和请求错误分别呈现。
点赞/投币接口只返回近期集合，不承诺完整历史；收藏夹、追番、投稿按页码推进，历史使用服务端
`max/view_at/business` 游标。分页失败保留旧内容，重试同一游标；刷新失败重新请求第一页。

支持 BV/av、ss/ep、完整链接和 b23.tv 短链；短链跳转不携带账号，沿用官方域名白名单。
详情保留 UGC 分 P、API 返回的合集章节、PGC 正片和附加章节；播放队列仅在切集时解析下一项。
分享链接中的 `p` 参数和指定 EP 定位到实际分集，分 P Referer 保留页号。
清晰度、编码和音轨只展示当前 playurl 实际返回的 DASH 流；无资源、权限、地区或验证错误明确显示。
共享解析器兼容 `baseUrl/base_url` 和 `baseUrls/base_urls` 首项字符串或对象；有主地址时必须校验该主地址，失败不偷偷改用备用源。
DRM 明确拒绝；试看仍能辨识为试看，但不能作为完整视频加入下载，批量创建同样校验。
批量下载逐集重新解析并匹配所选质量/编码/音轨，失败停止并报告已创建数量，不静默选择较低质量。

| 内容 | API |
| --- | --- |
| 点赞 / 投币 | `/x/space/like/video`、`/x/space/coin/video` |
| 收藏 | `/x/v3/fav/folder/created/list-all`、`/x/v3/fav/resource/list` |
| 历史 / 稍后再看 | `/x/web-interface/history/cursor`、`/x/v2/history/toview` |
| 追番 / 追剧 / 投稿 | `/x/space/bangumi/follow/list`、`/x/space/wbi/arc/search` |
| 视频详情 / 媒体 / 字幕列表 | `/x/web-interface/wbi/view`、`/x/player/wbi/playurl`、`/x/player/wbi/v2` |
| 番剧详情 / 媒体 | `/pgc/view/web/season`、`/pgc/player/web/v2/playurl` |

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
| `DownloadScreen` | 原下载 manager 的任务/完成列表、文件搜索、大小/速率/百分比、暂停/继续/取消/重试/打开/位置 |

所有页面继续采用 Kiyori Material 主题；详情与下载页往返保存分集、媒体选择和滚动位置。
详情工具栏可直接登录共用账号；重复操作反馈消费后清空，加入下载的提示可直达下载页。
字幕重载优先保留所选语言；选集搜索键盘避让，批量操作可换行，“全选”在筛选时标为“选中结果”。
下载页用“任务”包含等待、暂停、失败和取消状态，避免都误称为下载中；筛选和已完成标签参与页面恢复。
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
