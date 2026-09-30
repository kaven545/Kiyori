# 哔哩番剧

## 页面与入口

逐步使用说明见[用户指南](../../user-guide/bilibili_bangumi.md)。

工具箱通过 `toolbox.bilibili` 注册“哔哩哔哩”，番剧是五栏之一，参与同一入口的常用、搜索、排序、分组和颜色设置。旧 `BilibiliBangumi` 路由定位该模块番剧栏。页面返回先退出资源详情、全部选集、详情、搜索或索引，再回到原工具箱来源。

页面结构移植自 GPL-3.0 项目 `xiaomiao-player@52c086cd5bab58cc9f10c13db5e38f299a120f95`：

| 来源 | Kiyori 行为 |
| --- | --- |
| `lib/pages/bilibili/bili_index_page.dart` | 番剧与国创合并时间表、日期胶囊、横向封面卡、三列推荐网格、下拉刷新、滚动分页 |
| `bili_bangumi_index_page.dart` | 接口返回的紧凑排序和筛选胶囊、展开/收起、三列结果网格 |
| `bili_search_page.dart` | 关键词搜索、键盘提交、封面与标题/更新/地区/类型/评分、分页 |
| `bili_season_page.dart`、`bili_episode_picker_page.dart` | 封面、评分、统计、展开简介、多季、正倒序；短季预览与全部选集，长季每 50 集分组 |
| `bili_play_launcher.dart`、`bili_video_service.dart` | 解析 DASH，复用内置播放器，切集时刷新临时播放地址 |

界面使用 Kiyori Material 主题，不引入 Flutter 运行时。番剧 ss/ep 链接与 b23.tv 短链可进入详情；短链只接受官方站点跳转，不发送账号 Cookie。普通投稿 BV/av 在“我的”解析；番剧详情资源按钮复用[资源详情](bilibili_library.md)的下载、字幕、弹幕快照和评论。账号使用[我的账号](bilibili_account.md)。与参考项目的刻意差异：时间表、刷新和分页失败明确显示并允许重试，不静默隐藏错误；筛选少于六行时全部展示；全部选集使用可滚动列表。

搜索通过 `BiliSearchTopBar` 复用文档工作台 `KiyoriFileSearchTopBar` 的输入几何，只显示返回、输入、
清空与提交，不显示账号操作或重复的输入说明。封面右下角显示服务返回的有效评分：索引顶层
`score`、搜索 `media_score`（数值或对象）、详情 `rating.score`；无评分不显示虚构分数。
多季卡片整体限宽、两行标题、单一点击区域及当前季标记；季切换重置简介和排序状态。
简介仅在溢出时提供展开；全部选集与详情分别保留滚动位置。
超过 50 集时，画质选项下显示 `1–50`、`51–100` 等横向分组；末组标注真实结束位置。
分组按服务端去重后的分集顺序切片，不从 PV/特别篇标题猜测集号；切换只改变展示区域，播放仍使用
完整队列。选集标题/画质/分组在滚动时吸顶，正倒序保留当前分组并让选中胶囊可见。
50 集以内沿用前十二集预览和全部选集入口；详情使用紧凑间隔与较小系列卡片，文字高度随字体增长。
首页与哔哩视频共用账号卡、解析框；普通顶栏对齐 AppContent 工具页，只保留关键词搜索动作。
手机（内容宽度小于 600dp）推荐/索引三列，宽屏按约 150dp 封面宽度增加列数；封面填满列宽。
时间表日期与索引共用紧凑胶囊，统计和评分直接叠加暗色渐变，无白色底条；功能图标沿用全局语义色。

## 服务、账号与请求

- `BangumiApi` 复用产品账号 owner，不创建第二份登录存储。未登录允许公开浏览；已有失效账号或加密存储损坏时明确失败，不自动切为游客。
- 首页账号卡复用设置登录面板；账号更新取消进行中的播放解析，重新加载推荐、搜索、索引、时间表和当前详情，防止旧权限结果继续显示。
- Cookie 只发送到固定 `https://api.bilibili.com`，API 使用 `APP_SERVICES` 路由，不跟随重定向、不自动重试，20 秒超时，响应上限 4 MiB。CDN 仅携带 Referer 与 User-Agent，不携带账号 Cookie。
- 推荐/索引使用 `/pgc/season/index/result`，条件使用 `/pgc/season/index/condition`，时间表合并 `/pgc/web/timeline` 的 `types=1/4`，详情使用 `/pgc/view/web/season`。
- 搜索使用 `/x/web-interface/wbi/search/type` 的 `search_type=media_bangumi`；播放使用 `/pgc/player/web/v2/playurl`。WBI 密钥从 nav 获取，最多缓存六小时并在 UTC+8 跨日或时钟倒退时更新；buvid3 从官方 spi 获取，仅保存在内存。
- `BangumiPager` 持有结果、页码与请求代际。换词/筛选取消旧请求；过时结果不能覆盖新结果；分页失败保留列表并重试同一页；刷新失败保留旧列表，重试第一页。
- 会员、付费、地区、验证码与画质限制以服务端实际响应为准，不绕过权限或替换线路。

## 播放与生命周期

`PlayerSession` 仍是唯一播放 owner，既有 `:player` 服务持有 mpv。`PlayerMediaRequest.externalAudioUri` 是可选分离音轨，`PlayerMediaTransportResolver` 为两条流使用同一次 `PLAYER` 路由决策；代理时各自使用已有 loopback bridge，由原 owner 一起关闭。无外部音轨的请求保持既有行为。

加载前清空 mpv `audio-files`，再用单项 `append` 添加音轨，避免上一次音轨残留及 URL 逗号被解析成列表分隔符。调用依据 [mpv 手册](https://mpv.io/manual/stable/#command-interface-change-list)。Binder 仅增加内部可选字段，不改变 AIDL 方法与外部 Intent。

默认请求 1080P，详情可选择 480P/720P/1080P/4K 偏好；服务端实际 `quality` 决定视频流，音频优先 192K。视频/音轨必须来自明确的哔哩哔哩媒体域名，拒绝本机、未知主机及含用户信息的 URL。缺少视频、音轨或出现风控凭证时不启动播放器。
媒体地址使用与[哔哩视频](bilibili_library.md)相同的字段解析与受限 CDN 规则，DRM 资源明确拒绝。

整季只保留选集元信息及宿主内存解析回调。上一集、下一集与自动连播在切集时解析目标地址，不预取整季签名 URL；取消、关闭和新请求按代际拒绝迟到结果。关闭播放器后返回原番剧详情。临时媒体 URL 不写浏览历史或持久化队列，账号凭据不进入播放器或插件环境变量。

## 验收边界

夹具测试覆盖 WBI、字段解析、错误、媒体域名、搜索、分页失败和取消。构建与匿名接口联通不代替真实设备画面、声音、拖动、切集、代理、深浅主题、大字体和账号权限验收；证据见[专项记录](../../TODO/bilibili_toolkit/index.md)。
