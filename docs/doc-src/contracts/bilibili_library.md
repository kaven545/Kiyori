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
清晰度、编码和音轨只展示当前 playurl 实际返回的 DASH 流；无资源、权限、地区或验证错误明确显示。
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

音轨下载和合并阶段显示不确定进度，不能用已完成的视频百分比代表整个任务完成。
暂停、取消、后台网络限制和并发仍归原下载 owner。音轨或合并失败保留原视频分片；重试重用视频，
重新下载音轨。临时合并目录仅用内部 UUID 构造；成功发布后删除原分片，失败不报告完成。
下载状态 JSON 增加可选音轨 URL 和主视频完成标记；旧任务默认无伴随音轨，音乐后处理不变。

字幕列表与 playurl 独立请求；可按语言导出 SRT、ASS 或原 JSON。转换在宿主完成后以 inline
任务写入同一下载器、目录和 SAF 流程。尚未落盘的 inline 任务不能跨进程恢复，重启后明确失败，
需回到详情重新下载。字幕不会自动嵌入视频。

## 隐私、限制与来源

- 产品凭据仅发送到固定 `https://api.bilibili.com`；字幕仅接受 HTTPS 的 hdslb.com/bilibili.com
  域及子域，不附带 Cookie，不跟随重定向；媒体沿用 bilivideo/bilibili 域白名单。
- 页面不持久化账号内容列表。切换账号或验证版本更新使旧结果失效；凭据不进入 SavedState。
- 下载器为了恢复任务在应用私有任务文件中保留媒体 URL（可能含短期签名），不写产品 Cookie；
  URL 从错误和日志脱敏。删除下载记录使用原下载管理的规则。
- 参考 `bilibilias@c8881c1bfc9a4368047a4c4e4000fb2ca8da8cac`（Apache-2.0）：
  `UserScreen`、`LikeVideoViewModel`、`UserFolderScreen`、`UserPlayHistoryViewModel`、
  `BangumiFollowViewModel`、`BILIBILIWebAPIService`、`VideoDownloadScreen`、`DownloadInfoScreen`、
  `SubtitleDownloader`；Kiyori 改写为既有 Compose、OkHttp、账号和下载 owner 的适配实现。
- 刻意差异：不移植参考应用统计、冻结视频、TV 解析通道、独立下载库与设置；不提供互动视频图遍历、
  FLV 多段下载、内嵌字幕、MP3 转码或弹幕下载。分 P、UGC 合集、PGC 分集与三种字幕导出可用。

## 验收边界

JVM 夹具覆盖字段、分页、代际、Cookie 隔离、字幕转换、下载恢复字段和 FFmpeg 参数。
构建不能代替账号列表实时风控、会员地区权限、设备播放、长下载、SAF、暂停恢复、进程重启和
深浅主题/大字体验收；专项继续保持 `verification_pending`，见[开发记录](../../TODO/bilibili_toolkit/index.md)。
