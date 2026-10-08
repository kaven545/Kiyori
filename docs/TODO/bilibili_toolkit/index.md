---
document_type: implementation-plan
status: verification_pending
---

# 哔哩哔哩工具包内置 ToolPkg

## 2026-10-01 番剧详情与评论交互优化

- 基线 `main@26c72de0b6dd1f53a6737cedf6fb8ecd8c2e507c`，工作区干净；用户授权实现、验证、提交推送 `origin/main`。
- 目标：番剧根页移除账号卡及解析输入，顶栏下直接显示时间表；所有番剧封面直接进入共享详情，补齐播放、下载、字幕、弹幕、评论；选集与批量抽屉缩小文字并提高密度；评论新会话从顶部开始，修复游标未推进问题。
- 方案：复用 `BiliResourceScreen/BiliDetailContent`，清理失效独立番剧详情与播放 UI；共享详情保留番剧元数据、评分、竖封面、系列切换，评论绑定实际分集；抽屉使用紧凑单一点击行、当前集定位、搜索、正倒序与长列表分组。首屏加载与列表底部状态不共享滚动锚点，后台不刷新用户阅读位置。
- 调查：现有评论首屏唯一元素为稳定 key 的底部状态项，数据在它前面插入可能保留底部锚点；游标解析同时把缺失与重复视作异常，需要真实响应核实协议，不能只删除校验或伪造下一页。
- 阶段：调查及协议复现 → 共享详情与抽屉 → 评论状态/协议修复与回归 → 文档、架构和 Debug/APK → 精确提交审计、新鲜克隆及推送核验。
- 验收：覆盖首屏/刷新/排序/楼中楼/后台返回、游标终止/停滞/循环、取消与迟到响应，保留原下载权限和试看限制；执行相关 JVM 测试与串行 Debug 构建，核验实际 APK。未获设备操作授权，主题、大字、触摸、实际播放保持 `verification_pending`。
- 非目标与回滚：不新增账号、播放器、下载 owner，不更换接口兜底、不写账号、不升级依赖；以本轮基线为代码回滚点，不变更持久格式或已有下载。
- 追加要求：五个栏目根页顶栏右上角统一“下载、搜索”；共用 `BiliBrowseActions`，48dp 触摸槽位、统一图标大小和顺序，不逐页维护独立几何。
- 已实现：根页直达时间表；封面直接复用共享详情，时间表 EP 定位实际分集；保留番剧竖封面/评分/元数据，下载/评论与视频同页。抽屉正文 13sp、辅助 11sp、行最小 48dp、长文字换行、当前集定位与50集分组；搜索跨全部分集，跨组选择保留，批量下载按原序列提交。
- 评论修复：首屏固定顶部锚点与独立加载/底部 key，首屏成功和主动刷新后归顶；前后台和楼中楼返回保留会话。热门会话允许重复游标并以新增评论判断进展；游标缺失，或循环且无新增内容时保留内容、明确暂停并刷新会话。空批次仍尊重 `is_end`，新游标无新评论时停止自动翻页、允许用户继续。首屏未离开顶部不自动分页。保留不透明游标、去重、取消代际和错误可见性，没有改换接口或猜测下一游标。
- 主动修复：共享详情暂时失活不再关闭评论或重新加载已完成详情；操作取消增加代际及协程检查，防止旧回调影响新任务；试看/无有效媒体时批量下载与单集下载采用相同禁用条件。
- 首轮定向 JVM 58/58 通过；追加用户信息为“所有视频热门”。登录生产客户端在 `ep321808` 热门第二页复现旧断言失败；进一步按评论 ID 核对，连续四页每页新增20条、第二页起游标相同。这是服务端会话推进，不是内容停滞，原先仅依据游标字符串相等的断言错误，已修复解析器和控制器，并增加同游标连续新增内容回归。
- 协议证据（2026-10-01）：[官方评论组件](https://s1.hdslb.com/bfs/seed/jinkela/commentpc/comment-pc-vue.next.js) 原样传递 `next_offset`；不对游标做数值递增。独立 Python 探测与生产 Kotlin 客户端交叉核对，不记录评论正文、用户身份或会话游标原值。首次诊断把相同游标误判成同页，后续以去重后的实际新增条数纠正。
- 最终定向验证：`:app:testDebugUnitTest` 选取 `BiliComments*`、`BiliLibraryTest`、`Bangumi*`、`BiliModule*`，49 项全部通过，0 失败/错误/跳过。生产客户端使用用户授权账号读取 UGC/PGC、热门/最新各三页共12页，均有新评论；PGC 热门第二、三页保持相同游标且各新增20条，根因回归通过。只读 GET，无账号写入或媒体下载。
- 凭据与现场边界：仓库外临时凭据已删除并确认不存在。未安装/操作设备；深浅主题、大字体、触摸、实际播放下载和设备生命周期继续保持 `verification_pending`。
- 最终 Debug：`:app:assembleDebug --no-daemon --console=plain` 成功（1m21s，239 tasks）；APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-10-01 04:14:53（Asia/Shanghai），591,427,881 bytes，`com.kiyori / 45 / 0.1.0`，SHA-256 `2748ce2dda568a025039c8e3002d3405ee15682c22cc9f70425a7064221cbcc9`；v2 单 signer 与 16 KiB zipalign 通过。APK 不进入 Git。
- 静态与交付清单：文档549文件零问题、formal readiness、架构边界（m03）、差异空白检查通过。精确21文件允许清单通过普通文件/体积/凭据/运行产物审计，libraries/terminal 无改动；候选提交的新鲜克隆与最终远端 ref 结果写入交付日记，设备边界不因提交推送关闭。

## 2026-10-01 哔哩哔哩五栏统一模块

### 任务契约与方案

- 基线：`main@fd138206078fbc4bd28cccab6743b4bdd09fc42c`，工作区干净；用户明确授权完整实现、验证、全部提交与推送 `origin/main`。
- 目标：工具箱只展示“哔哩哔哩”，模块底栏依次为推荐、热门、番剧、影视、我的。保留番剧及个人内容主体布局；新增真实推荐流、热门列表、四类影视浏览与搜索。
- 非目标：不新增账号、播放器、下载器、浏览器或持久内容库；不改包名、媒体协议或依赖；不自动上报观看、点赞、投币或追番，不静默替换失败数据源，不操作未授权设备。
- 数据边界：推荐使用 WBI feed；热门使用 popular；影视为电影/电视剧/纪录片/综艺的 PGC 索引、动态条件及 `media_ft` 搜索；索引成功不代表资源完整可播，保留 DRM、试看、会员与地区错误。
- 页面方案：单一模块宿主持有选中栏目与访问生命周期；访问过的栏目保留会话，隐藏页不放置、不参与无障碍与返回、不自动分页。搜索与详情隐藏模块底栏，逐级返回来源；退出模块委托 Shell 原工具箱返回。
- 复用边界：视频卡片、资源详情、评论、分集、字幕和下载共享既有组件；影视复用 PGC 卡片及资源详情，多季导航保持来源；番剧保留现有时间表与选集。共享 API 与账号仍是唯一所有者。
- 状态边界：刷新失败保留内容并重试原请求；切栏取消进行中读取、恢复时续接未完成请求；账号身份/验证版本变化使旧结果失效；推荐去重与无新增结果停止自动加载，明确提供用户继续动作；会话列表有界且不截断单条内容。
- 兼容方案：新稳定入口 `toolbox.bilibili`；两个旧 Screen 路由作为显式兼容输入，分别定位番剧/我的。原 DataStore 一次性迁移常用、顺序、分组归属与颜色，去重且不丢失无关工具；冲突优先新 ID、旧视频 ID、旧番剧 ID。
- 回滚：以本轮基线为界审阅回退代码；迁移不动账号、下载或媒体文件。旧版本不认识新工具 ID，代码回退时需同步反向迁移工具偏好，禁止清空整个 DataStore。

### 阶段与验收

| 阶段 | 范围与主要文件 | 完成信号 | 状态 |
| --- | --- | --- | --- |
| M1 研究与设计 | 原页面/API/账号/路由/工具偏好，本专项 | 明确数据、所有权、兼容与返回契约 | 已完成 |
| M2 数据与控制器 | `platform/bilibili`，对应 JVM 测试 | 推荐/热门/影视字段、分页、重试、取消、代际及边界测试通过 | 已完成 |
| M3 模块与页面 | `ui/features/toolbox/bilibili`、番剧页 | 五栏真实内容；搜索/详情/评论/选集/播放/下载完整接线 | 实现完成，设备待验证 |
| M4 入口与兼容 | Screen 注册、ToolboxCatalog、ToolboxPreferences、资源 | 目录唯一入口，旧路由可达，偏好迁移幂等 | 已完成 |
| M5 验证与文档 | 契约、用户指南、CONTEXT、定向 JVM、架构/文档检查、Debug | 检查通过、APK 实际核验，明确设备/账号未测边界 | 本地完成，现场待验证 |
| M6 审计交付 | 精确暂存清单、候选提交与远端 ref | 提交、fresh-clone 检查及正常推送成功，工作区干净 | 清单审计通过；提交与远端结果记于 Git 历史及任务日记 |

### 验证计划与发现证据

- 离线：推荐混合类型/重复/空批次/无结束游标；热门 `no_more`；PGC 分类条件及搜索字段；取消后迟到结果、刷新失败同页重试、账号变化；旧入口合并冲突与幂等。
- 页面接线：底栏仅根页可见、五栏顺序、后台活动门控、详情/评论/搜索返回、下载抽屉仍是原 owner；对关键导航策略增加可执行测试。
- 构建：定向 `:app:testDebugUnitTest` 后串行 `:app:assembleDebug --no-daemon --console=plain`；核对实际 APK 的路径、时间、哈希、application ID、签名和对齐。
- 仓库：文档、架构边界、formal readiness、`git diff --check`；候选提交形成后 fresh-clone。仅审计本任务精确文件，不提交 APK、私有配置、日志或日记。
- 匿名研究实测（2026-10-01）：热门一页 2 条；推荐两批各 4 条，批间无重复，响应无明确结束字段；影视四类索引各 2 条且均有下一页，四类条件成功但字段不同；电影与电视剧样本详情及按目录标题的 `media_ft` 搜索成功。该探测未调用产品生产代码或媒体 CDN。
- 现场边界：本轮未获具体设备操作授权；会员/地区播放、触摸/深浅色/大字体、播放器与听视频返回、进程恢复保留 `verification_pending`，不以 JVM 或 Debug 成功替代。真实账号推荐接口已另行完成下述只读测试。

### 本轮实现与验证记录

- 实现：新增五栏宿主、推荐/热门会话控制器、四类影视页面与共享资源详情。旧页面主体复用，后台暂停/恢复列表请求；番剧时间表保留缓存，资源详情保留返回位置；模块底栏统一消费系统底部 inset。影视和原资源详情可切换系列作品；番剧详情提供共享资源/评论入口。
- 偏好修复：首轮 77 项测试中旧写失败测试暴露迁移无条件写事务；改为检测旧 ID 后才进入原子事务，新增真实 DataStore 迁移与幂等回归。第二轮 78 项全部通过。
- 扩大测试（2026-10-01）：112 项，110 通过、0 失败/错误、2 跳过；跳过的是未授权配置的旧完整下载/六样本 live 测试。新增账号浏览 live 测试实际执行并通过。
- 真实账号生产 API（2026-10-01）：用户主动提供 Cookie 并授权测试；账号有效，推荐/热门各两页每页 20，四类影视各 21 条且筛选组为 5/5/5/3；电影详情与 `media_ft` 搜索通过；番剧列表与八类个人内容均成功；UGC 样本实际解析 15 条视频和 3 条音轨。测试只读 GET、不下载媒体、不写账号，不记录身份/原始响应/签名地址；私有凭据位于仓库外并在交付前清理。
- 最终导航及控制器回归：17/17，零失败/错误/跳过，覆盖五栏次序、唯一可见入口、旧路由解析、Shell 导航与分页生命周期。
- 静态证据：formal readiness、架构边界通过；文档目录/页内导航生成后 549 文件零问题，`git diff --check` 通过。
- 最终 Debug：`:app:assembleDebug --no-daemon --console=plain` 成功（2m55s，239 tasks）。APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-10-01 03:13:56（Asia/Shanghai），591,427,881 bytes；`com.kiyori / 45 / 0.1.0`，SHA-256 `f92189e5f68e1b330dc1f03dc51eb27be8a26c0f5ebb69fcc53a6725caff2cc0`；v2 单 signer、16 KiB zipalign 通过。产物不提交 Git。
- 交付审计：精确清单 36 文件，无异常体积、符号链接、私密配置、运行产物或凭据；libraries/terminal 无改动；仅推送 `origin/main`，不发布、不部署。新鲜克隆必须针对形成后的候选提交执行，其结果与最终远端 SHA 记录在本轮交付日记中。
- 凭据清理：本轮账号测试临时文件已从仓库外私有目录删除并确认不存在；凭据未写入源码、文档或 Git。
- 真实账号接口通过不代表个性化质量、付费影视播放覆盖或设备交互通过；上述现场边界继续保持待验收。

## 2026-09-30 视频搜索与界面统一

- 基线：`main@40248659a95a9392009613aa8edafa0b0680cb21`，工作区干净；授权本轮实现、验证、提交与推送。
- 目标：展示名改为“哔哩视频”；视频关键词分页搜索与链接解析分离；番剧/视频共用账号卡、解析框、搜索顶栏；下载按钮打开 Shell 唯一下载抽屉。
- 布局：手机番剧三列且封面随可用宽度伸缩，宽屏增加列数；时间表紧凑胶囊、透明底封面统计；视频列表按用户截图采用手机双列、4:3 大封面、窄间距、封面统计、两行标题与作者行。
- 一致性：核对全局顶栏与抽屉；对齐语音转文本的 14sp 半粗标题与返回键；分集选择改用共享可拖拽抽屉。功能图标复用现有语义色。
- 追加范围：修复搜索输入引发顶栏增高、下载抽屉系统返回穿透；个人列表紧凑筛选与滚动自动分页；精简详情、删除重复下载入口；长篇番剧每 50 集分组。
- 方案：搜索直接复用文档工作台 `KiyoriFileSearchTopBar` 的 bodySmall 输入和固定清空槽位；抽屉 Host 消费返回直到退出动画结束；分页沿用唯一控制器，错误停止并可重试，筛选仅处理已加载内容；详情采用紧凑 Material 选择行、语义色图标与自适应文字高度。
- 长篇番剧：超过 50 集显示实际顺序范围，末组按真实数量结束；分组条位于画质下方并随选集标题吸顶，正倒序只改变展示，播放队列保持整季。
- 后续追加评论区：每个可解析视频详情提供评论入口，按当前分集 aid 查询；热门/最新、楼中楼、自动分页、头像/昵称/时间/点赞数/置顶、长文展开复制和 CDN 配图查看；只读浏览，不写账号操作。协议复用既有 AI 工具包评论路径，控制器验证代际及不透明游标，分页错误保留旧结果。
- 阶段：实现与本地验证完成；设备视觉、触摸和真实账号生命周期保持 `verification_pending`。
- 范围与回滚：不改账号持久化、下载任务格式、播放器 owner 或依赖；以本轮基线作为代码回滚点，不触碰已有下载；设备与真实账号现场交互保留 `verification_pending`。
- 最终本地证据（2026-09-30，Asia/Shanghai）：143 项定向 JVM 全部通过、零失败/错误/跳过，覆盖搜索、分页/刷新重试/代际、评论不透明游标与图片边界、50 集分组、Shell 和共享抽屉合同；547 文件文档检查、formal readiness、架构边界与 `git diff --check` 通过。
- `:app:assembleDebug --no-daemon --console=plain` 通过（2m30s，239 tasks）；最终 APK `com.kiyori / 45 / 0.1.0`，596,569,921 bytes，SHA-256 `cfd119706e1457ef32e070977fe580f3328e03c8d81d6dde1ece9d8c30fcd880`。v2 单 signer、16 KiB zipalign 与包内 ToolPkg manifest 一致性核验通过。
- 评论在线核对：Bilibili skill 对 `BV1SgaY64EG5` 有界读取一页、两条热门评论成功；首次输出路径不符合 canonical library 约束，修正路径后成功。此为 CLI 协议联通证据，不是 Android 评论页面验收。未发布评论、点赞或其他账号写操作。
- 精确清单 43 文件审计通过，libraries/terminal 干净；未提交 Cookie、私有响应、临时日志或 APK。未安装或操作设备，未执行 Release、完整 Lint、远端 CI；搜索高度、抽屉 Back、分页触发、分组切换、详情及评论大字体/深浅主题需现场复测。

## 2026-09-29 哔哩资源与媒体下载

### 现场解析修复与界面完善

- 基线 `main@3701d823bd064c5ba3bff1aac4a924a5b89872ef`，工作区干净；用户授权账号只读测试、样本下载及本轮提交推送。
- 复现：截图视频 `BV1P5hC6rEzk` 的合法媒体返回 `*.mcdn.bilivideo.cn:8082/v1/resource/upgcxcode/`，原校验仅允许 80/443，导致一条流失败中断整个 DASH 列表。
- 计划：修复受限 MCDN 端口规则并增加边界回归 → 对照参考页面完善质量/编码、分集、详情与下载交互 → 使用真实账号进行有界 API/媒体测试 → 定向 JVM、Debug 与文档检查 → 审计并提交推送。
- 范围：复用同一账号、播放器、下载 owner；不移植统计、冻结、TV 通道或账号写操作；不操作未获明确授权的设备。Cookie 与短期媒体地址只存放本机私有临时目录，测试完成清理。
- 回滚点为本轮基线；不删除用户下载。真实 CDN、权限、Android FFmpeg/SAF/恢复是分层验证项目，尚未验证的层级继续保持 `verification_pending`。
- 第二根因：原下载器 HEAD 探测同一 CDN 返回 404，但 GET Range 200/206 正常。哔哩任务现显式采用 GET Range；已增加 HEAD 拒绝而 GET 成功的回归夹具，不改写 CDN 或更改代理。
- 参考对照：`UserScreen`、`AnalysisScreen`、`VideoDownloadScreen`、`DownloadInfoScreen`、`DownloadScreen` 已逐项映射至[资源契约](../../doc-src/contracts/bilibili_library.md#参考页面与交互映射)。新增质量/编码/音质独立选择、分集搜索与正倒序/反选、作者统计、预计大小、文件名质量标记、全部语言字幕、封面、弹幕 XML、下载搜索与速率；详情与下载往返保留选择。
- 真实网络（2026-09-29）：授权账号有效；生产 `BiliLibraryApi` 的八类列表及收藏夹内容通过。目标视频返回 15 条视频、3 条普通音轨、实际质量 112；18 条生产 transport Range 各读取 1024 bytes。GET 探测后完整下载视频 13,016,587 bytes、音轨 5,515,235 bytes，复用生产 mux 参数合并 18,675,055 bytes；桌面 ffprobe 确认 H.264 640×360 / AAC，时长 216.967 / 216.981 秒。
- 字幕实测：生产 API 返回 69 条中文字幕，SRT/ASS/JSON 三种转换均成功。独立 skill 完整下载及媒体检查也通过，但不代替原生生产代码证据。
- 失败与保留边界：整套 live 测试在上述步骤成功后，于新增弹幕 XML 验证失败；诊断请求返回 HTTP 412，停止本轮所有 B 站联网。参考已有工具补充 deflate raw/zlib 解码与解压大小上限，采用离线夹具验证；不得将此轮 live suite 记为全绿，弹幕修正后的在线验证仍待后续。未操作 Android 设备，FFmpeg runtime、UI/触摸、SAF、长下载与进程恢复仍待验收。
- 构建过程：一次误并发启动造成编译目录锁冲突，已停止 daemon 后改为串行；新增封面调用缺少必填 `mimeType` 的编译错误已修正。最终验证结果另见本节后续记录，不使用中间构建作为最终证据。
- 最终本地验收（2026-09-29）：65 项定向 JVM 全部通过，覆盖资源/番剧解析、GET 探测、下载恢复字段、播放器外部音轨、工具箱、Cookie 去重、分集定位和 deflate 大小约束；`:app:assembleDebug` 成功，245 tasks，2m21s。架构、formal readiness、547 文件文档、差异空白和精确 18 文件审计通过。
- 最终 Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，596,569,921 bytes；SHA-256 `8F536D982E52F766414011257887A17DAD8A013D92B953776A8CE7E7041B8611`。`com.kiyori / 45 / 0.1.0`，V2 签名和 16 KiB zipalign 通过；不代表设备验收。临时账号凭据、签名响应与 live 配置已清理，未进入 Git。

- 目标：参考 `bilibilias@c8881c1bfc9a4368047a4c4e4000fb2ca8da8cac` 的登录后用户页、列表、解析与下载选择，新增原生工具箱入口；本轮明确授权提交推送。
- 基线：`main@2b79e932430db9f2bf49053de075d8e094804dc1`；已有同线程番剧未提交改动保留，作为本轮共享账号/播放器依赖一并审计交付。
- 计划：参考对照与 owner 调查 → 账号内容/API/列表状态 → 页面与播放器适配 → 既有下载器 DASH 合并与字幕写入 → JVM、Debug、文档、候选提交检查 → 推送并核对远端。
- 实现范围：点赞、投币、收藏夹/内容、历史、追番/追剧、稍后再看、投稿；BV/av/ss/ep/短链解析、选集、实际清晰度/编码/音轨、播放、批量媒体和 SRT/ASS/JSON 字幕下载。
- 架构：不引入参考项目的 Ktor/Koin/Room 或第二个下载/播放 owner；API、状态模型归平台，执行适配器归工具箱 UI 层。初次架构检查发现执行适配器放错平台层，已移动到实际集成层，未放宽规则。
- 风险及回滚：第三方接口、账号权限、DASH 合并、任务恢复与 SAF 需要设备验证；新增下载字段均可选，旧普通/音乐任务保持兼容。回滚以本轮基线为界，经审阅撤回功能提交，不删除已有用户下载。
- 范围差异与用户说明：[资源契约](../../doc-src/contracts/bilibili_library.md)、[用户指南](../../user-guide/bilibili_library.md)。本轮不安装设备、不读真实私人账号配置、不修改参考仓库或远端账号内容。
- 状态：实现和本地验证完成；账号与设备验收保持 `verification_pending`。
- 本地证据（2026-09-29，Asia/Shanghai）：最终定向 JVM 316 项、零失败/错误/跳过；覆盖账号、番剧/资源 API、列表并发、字幕、下载/播放器回归和工具箱目录。`:app:testDebugUnitTest` 定向上述 suite 与 `:app:assembleDebug --no-daemon --console=plain` 串行执行成功，2m33s、245 tasks。架构、formal readiness、547 文件文档和 `git diff --check` 通过。
- 在线证据：匿名 UGC WBI view/playurl/player v2 字幕列表 HTTP 200、业务码 0，返回六条视频和三条音轨，实际质量 64；视频与音频 CDN 无 Cookie 各读 16 bytes，均为 HTTP 206。样本字幕数为 0，字幕转换用离线夹具验证；没有读取真实账号凭据或完成登录后列表实测。
- 收尾修正：详情加载等待账号初始化，避免恢复页面时账号 effect 清空已完成的详情；只调整 Compose effect 时序，补跑 `:app:assembleDebug` 成功（1m41s，239 tasks）。
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-29 21:45:18 +08:00，596,569,921 bytes，SHA-256 `F468FA7D5AA5F63AFA4D1FA08A3FA8D63F74CD831C5AF08798057BC774613B8F`。aapt 确认 `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36；V2 单 signer、16 KiB zipalign 通过，DEX 存在资源页/API/下载合并和番剧类，Apache-2.0 许可证已入包。
- 未运行：设备安装、真实账号内容、会员/地区资源、长下载、Android FFmpeg 合并/音画同步、SAF、进程恢复、深浅主题、大字体、完整 Lint、Release 和远端 CI；不将本地成功描述为现场验收。

## 2026-09-29 工具箱哔哩番剧

- 目标：对照 `xiaomiao-player@52c086cd5bab58cc9f10c13db5e38f299a120f95` 的 `bili_index_page.dart`、`bili_bangumi_index_page.dart`、`bili_search_page.dart`、`bili_season_page.dart`，移植时间表、推荐、筛选、搜索、详情、多季和选集播放。
- 基线：干净 `main@2b79e932430db9f2bf49053de075d8e094804dc1`。
- 计划：协议与状态模型 → 工具箱注册及 Compose 页面 → 既有播放器分离音轨接入 → 协议/并发测试、架构检查与串行 Debug 构建。
- 约束：复用产品账号与 PlayerSession；不复制账号、浏览器、播放器，不实现下载及普通投稿工具；API 失败明确显示，会员/地区权限以服务端为准。
- 风险及回滚：第三方接口、WBI、DASH 和播放器生命周期需要专项验证；改动局限新增番剧目录、注册入口与可选音轨参数，可整体撤回本轮差异。
- 验收：本地测试、构建及 APK 核验；真实账号、设备画面声音、返回、深浅主题及大字体保持 `verification_pending`，不操作设备。
- 实现：新增 `com.kiyori.platform.bilibili` 的模型、WBI/PGC API 与分页状态；工具箱 `toolbox.bilibili_bangumi` 原生 Compose 页面；`PlayerSession` 可选分离音轨与按需切集解析；账号 owner 提供内部只读凭据入口。
- 证据（2026-09-29）：`BangumiTest`、账号测试、播放器测试与工具箱目录测试合计 224 项通过；`check_architecture_boundaries.py`、`check_documentation.py --base 2b79e932430db9f2bf49053de075d8e094804dc1`、`git diff --check` 通过；匿名官方接口条件/推荐/时间表/详情/WBI 搜索/PGC playurl 均 HTTP 200，视频与音频 Range 均 HTTP 206。
- Debug 产物：`apps/android/build/outputs/apk/debug/app-debug.apk`，`com.kiyori` `versionCode 45`，596,568,929 bytes，SHA-256 `92DF43EF9CF9DDBC3487013626FD178F48206A282E9FF811F8770CEC468EAA51`；aapt、apksigner V2、zipalign 与 DEX 类名检查通过。
- 未完成验收：未安装或操作 Android 设备，未使用真实账号确认登录后会员/地区内容，音画同步、拖动、切集、代理、深浅主题、大字体与返回链仍为 `verification_pending`。

## 2026-09-29 产品账号登录

- 目标：设置首页 → 我的账号新增哔哩哔哩扫码、手动 Cookie、Kiyori 普通浏览器一键导入；为后续原生工具建立唯一账号 owner。
- 基线：干净 `main@637355c689cc08f77b6a80534fe6782bf77aedb4`；本轮授权提交推送。
- 参考：`xiaomiao-player@52c086cd5bab58cc9f10c13db5e38f299a120f95` 的 `bili_auth_service.dart`、`bili_account.dart`、`bili_credential_store.dart`、`bili_login_page.dart` 与 `bili_app_sign.dart`；`bilibilias@c8881c1bfc9a4368047a4c4e4000fb2ca8da8cac` 的 `QRCodeLoginViewModel`、`CookieLoginViewModel`、`BILIBILITVAPIService`。用户已更正参考项目，`mpv-android` 不属于最终依据。
- 协议决策：采用 TV 扫码响应 JSON 中的 `cookie_info.cookies`，随后使用 `nav` 验证；不依赖网页通道的跨域 ticket 或 `Set-Cookie`。UI 采用 Kiyori 现有设置组件与语义颜色，二维码由已有 ZXing 本地编码。
- 非目标：不开发后续工具箱工具、不改变现有 AI ToolPkg 的私密环境变量授权来源、不修改参考仓库、不操作真实账号或设备、不发布 Release。
- 阶段：参考调查、实现、边界测试与 Debug APK 核验完成；以独立提交交付 `main`。设备扫码确认、同机唤起、浏览器导入与 Keystore 重启恢复保持 `verification_pending`。
- 风险与回滚：平台接口及客户端扫码支持可能变化；风控/网络失败明确停止，不自动换通道。登录先验证后原子写入，失败保留旧账号。独立提交可回退；新增 no-backup 加密文件不会修改浏览器和已有插件配置。
- 验证计划：Cookie 注入/编码、TV 签名与状态、取消/并发、失败不覆盖、退出持久化；定向 JVM 测试、文档与架构检查、串行 Debug APK、新鲜候选克隆及远端 ref 核对。
- 长期契约与用户说明见 [哔哩哔哩产品账号](../../doc-src/contracts/bilibili_account.md)。下文关于“只配置环境变量”的说明仅适用于已有 AI ToolPkg。
- 本地验证（2026-09-29，Asia/Shanghai）：`:app:testDebugUnitTest --tests 'com.kiyori.platform.accounts.bilibili.*' :app:assembleDebug --no-daemon --console=plain` 成功（1m43s，245 tasks）；三个 suite 共 18 项，零失败/错误/跳过。主题消费者正反夹具两项通过；完整架构检查、正式准备检查、543 文件文档检查与 `git diff --check` 通过。错误命令参数及首次缺失消费登记已纠正，未禁用检查。
- 在线协议证据：不带账号 Cookie 的 TV `auth_code` 请求返回 HTTP 200、业务码 0、存在 auth_code，二维码域名为 `passport.bilibili.com`。未扫描、登录或操作真实账号；该证据不能替代确认后 Cookie 下发及 `nav` 实测。
- 最终 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-29 20:14:18 +08:00，588,968,074 bytes；SHA-256 `0a5a425b83b9d34e1e51ad9ca38a299d8eb594a9b1973f0e8018712ad8a2d417`。`com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36，V2 签名与 16 KiB ZIP 对齐通过；DEX 包含新增账号 owner、UI 与控制器，ripgrep/shell launcher 存在，无 `libsudo.so`。
- 现场验收队列：普通浏览器已有登录一键导入、失效 Cookie 不覆盖原账号、扫码等待/确认/过期、同机确认后返回、关闭面板取消、横竖屏/大字体/深浅色、进程重启读取加密账号、移除后重启不恢复。未运行设备、完整 Lint、Release 或远端 CI。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [2026-10-01 番剧详情与评论交互优化](#2026-10-01-番剧详情与评论交互优化)
- [2026-10-01 哔哩哔哩五栏统一模块](#2026-10-01-哔哩哔哩五栏统一模块)
- [2026-09-30 视频搜索与界面统一](#2026-09-30-视频搜索与界面统一)
- [2026-09-29 哔哩资源与媒体下载](#2026-09-29-哔哩资源与媒体下载)
- [2026-09-29 工具箱哔哩番剧](#2026-09-29-工具箱哔哩番剧)
- [2026-09-29 产品账号登录](#2026-09-29-产品账号登录)
- [目标与权威边界](#目标与权威边界)
- [产品状态与非目标](#产品状态与非目标)
- [已核对事实](#已核对事实)
- [用户与 Agent 使用模型](#用户与-agent-使用模型)
- [架构决策](#架构决策)
- [宿主网络合同](#宿主网络合同)
- [目标与协议合同](#目标与协议合同)
- [媒体合同](#媒体合同)
- [脚本实现与产物](#脚本实现与产物)
- [实施阶段](#实施阶段)
- [验收标准](#验收标准)
- [2026-09-05 系统缺陷修复计划](#2026-09-05-系统缺陷修复计划)
- [本轮验证记录（2026-09-05，Asia/Shanghai）](#本轮验证记录2026-09-05asiashanghai)
- [宿主 not a function 复现与修复（2026-09-05）](#宿主-not-a-function-复现与修复2026-09-05)
- [最新现场报告优化（2026-09-05）](#最新现场报告优化2026-09-05)
- [六样本与跨模块协同（2026-09-29）](#六样本与跨模块协同2026-09-29)
- [番剧界面与脚本配置优化（2026-09-30）](#番剧界面与脚本配置优化2026-09-30)
- [尚需现场验收](#尚需现场验收)

</details>
<!-- doc-toc:end -->

## 目标与权威边界

本专项把本机 `bilibili` Codex skill 的可移植、只读能力改造成 Kiyori 内置 ToolPkg：

- 插件显示名固定为“哔哩哔哩工具包”，`toolpkg_id` 固定为
  `com.kiyori.bilibili_toolkit`
- 插件内只有一个脚本子包，`id` 与脚本 `name` 均为 `bilibili`
- 脚本归入 AI 对话左抽屉的 `Media` 分组
- 不打包、不下载、不调用 `yt-dlp`，也不增加 FFmpeg、Python、Node 或其他可执行文件
- 媒体后处理只调用 Kiyori 已有 `Tools.FFmpeg`，即 Android
  `com.kiyori:ffmpeg` 中的 FFmpegKit/FFprobe
- 只声明一个环境变量 `BILIBILI_COOKIE`；它由宿主私密读取，不向 ToolPkg JavaScript
  暴露明文
- 保持安装包体积几乎不变：新增内容仅允许 Kotlin/DEX、manifest 与压缩 JavaScript

本文是本轮设计、实施阶段和验收状态的唯一 TODO 权威来源。长期模块与不变量在实现后同步到
`CONTEXT.md`，用户安装与使用入口同步到根 `README.md`。

## 产品状态与非目标

Kiyori 当前版本尚未正式发布。本轮保持既有 16 个工具名称与参数兼容，新增参数均可选。
`extensions/bilibili_tools.ts/js` 是未打包的历史示例，不参与本 ToolPkg 执行；本轮不改变其接口。

以下能力明确不属于本轮：

- 浏览器 Cookie 自动解密或导入；用户只在插件环境变量页面粘贴自己的 Cookie
- 点赞、投币、收藏、追番、评论、发消息等账号写操作
- CAPTCHA、`412`、`-352` 等风控的重试、绕过、代理轮换或设备伪装
- 大会员、付费、区域限制、DRM 或已下架内容的权限绕过
- 历史弹幕抓取；只导出当前可播放 protobuf 分段或显式 XML 快照
- 另建播放器、下载器、网络代理或 FFmpeg runtime
- Release、发布、商店元数据与真机自动登录

## 已核对事实

- 生产 ToolPkg 由 Gradle 按
  `tools/example_packages/packages_whitelist.txt` 从 `extensions/` 确定性生成，不把 TypeScript
  源码、测试或构建脚本装入 APK。
- `ToolPkgHostEnvironmentRepository` 已提供按容器身份隔离、JavaScript 不可读的宿主配置。
- `JsEngine` 已有“绑定容器身份 + 活动执行 call + Promise 回调 + owner 结束取消”的宿主服务
  模式，可沿用而不新增第二套插件运行时。
- `Tools.Files.download` 已提供 Android 公共目录下载与 Kiyori 脚本网络路由；播放地址中的授权
  查询参数足以完成媒体分片下载，Cookie 不必交给该工具。
- `Tools.FFmpeg.execute/probe` 已由宿主限制为 Android FFmpegKit，不是 shell，不能接受管道、
  重定向或命令链。
- 当前上游 `yt-dlp` 的 Bilibili extractor 同样以 Bilibili `playurl`/DASH 数据为媒体来源，再交给
  FFmpeg 合并；因此替代 `yt-dlp` 的核心是明确实现目标解析、播放格式解析与下载编排，而不是引入
  另一份下载器二进制。

## 用户与 Agent 使用模型

### 首次使用

1. 用户在“扩展 → 插件”确认“哔哩哔哩工具包”存在。
2. 需要登录态、私人列表或高画质时，只配置 `BILIBILI_COOKIE`；公开搜索和公开信息允许匿名使用。
3. 用户在 AI 对话左抽屉的 `Media` 分组启用 `bilibili`。
4. Agent 先调用 `bilibili_doctor`，只得到 Cookie 是否配置、是否登录、账号概要和宿主能力，不得到
   Cookie 内容。

### 信息检索

Agent 对 BV/av、Bilibili URL、`b23.tv`、EP/SS/MD 输入先调用 `bilibili_resolve`，再按目的调用
信息、字幕、弹幕、评论、用户、账号列表、互动图或 AI 摘要工具。列表调用必须显式给定页数或条数，
宿主与脚本共同执行上限。

### 下载与一次性抓取

Agent 先用 `bilibili_formats` 返回可用清晰度、编码、音轨与会员/预览状态；获得用户对目标、分P、
质量、容器和输出范围的明确意图后调用 `bilibili_download`。`bilibili_capture` 面向单个视频/分P，
一次生成信息、字幕、当前弹幕、限量评论、站内 AI 摘要、可选媒体和可选关键帧，并写出步骤清单。

下载文件使用身份稳定、标题无关的布局，避免标题修改导致重复目录：

```text
Download/Kiyori/Bilibili/library/<BVID-or-EPID>/pNN/
|-- metadata/
|-- subtitles/
|-- danmaku/
|-- comments/
|-- summary/
|-- media/
|-- frames/
`-- manifest.json
```

工具返回紧凑结构化摘要和产物路径；大段字幕、弹幕、评论与图数据写文件，不把完整载荷塞进聊天
上下文。

## 架构决策

| 层 | 唯一职责 | 关键约束 |
| --- | --- | --- |
| ToolPkg manifest | 插件身份、一个私密环境变量、一个子包 | `enabled_by_default=false`；无额外依赖 |
| `bilibili` TypeScript 子包 | 参数验证、目标解析、WBI 签名、API 编排、格式选择、文本导出、下载与 FFmpeg 编排 | 严格类型；无 Cookie 读取；无 shell |
| `ToolPkg.services.bilibili` | 读取私密 Cookie、只读 HTTP、重定向与风控边界 | 只允许绑定容器和活动 call；GET-only；严格 allowlist |
| 现有 `Tools.Files` | 公共媒体 URL 下载、目录与文件写入 | 不传 Cookie；显式 User-Agent/Referer |
| 现有 `Tools.FFmpeg` | DASH 合并、音频转换、片段裁剪、抽帧与探测 | 原样参数，不带 `ffmpeg` 前缀；检查 return code |
| Gradle ToolPkg 生成器 | 从生产白名单生成 `.toolpkg` 并打入 APK | 只打包 manifest 与 `dist` |

不把 Cookie 放进 URL、日志、异常、工具返回、缓存、manifest 或下载 header 参数。宿主响应只返回
状态码、最终 URL、内容类型和响应体，不返回 `Set-Cookie`、请求 header 或 Cookie 修订值。

## 宿主网络合同

### 调用身份与生命周期

- 只有 `boundToolPkgContainerName == com.kiyori.bilibili_toolkit` 能创建 Bilibili bridge。
- 每个请求必须携带仍然活动的 ToolPkg execution call ID。
- 异步请求登记到所属 call；工具完成、超时、取消或引擎关闭时取消 OkHttp `Call`，不允许悬空请求。
- 同一 bridge 的请求最小间隔为 350 ms；不并发冲击 Bilibili 接口。

### URL、重定向与 Cookie

- 只允许 HTTPS 和 GET。
- API 请求的 host 固定为 `api.bilibili.com`，path 必须在只读 allowlist 中。
- `b23.tv` 只用于短链解析且绝不附加 Cookie。
- 允许的公开资源 host 仅覆盖 Bilibili 官方字幕/弹幕/CDN 返回域，公开资源请求也不附加 Cookie。
- 禁用 OkHttp 自动重定向，每一跳重新校验 scheme、host、port、path 和 Cookie 资格，最多 5 跳。
- Cookie 只附加到 `api.bilibili.com` 的获准 API 请求；跳转到 `hdslb.com`、
  `bilivideo.com` 或其他资源域时不继承。
- 禁止调用方自定义 `Cookie`、`Authorization`、`Host`、代理或 TLS 选项。

### 错误与风控

宿主错误包括 `INVALID_ARGUMENT`、`CALLER_NOT_AUTHORIZED`、`NOT_LOGGED_IN`、
`RISK_CONTROL`、`HTTP_ERROR`、`API_ERROR`、`NOT_FOUND`、`ACCESS_RESTRICTED`、
`RESPONSE_TOO_LARGE`、`CANCELLED` 和 `INTERNAL_ERROR`；本地文件冲突返回 `OUTPUT_EXISTS`。
宿主诊断保留 `http_status/api_code/api_message/url/attempts/cause_type`，不打印 Cookie、header
或签名查询串。只有超时和 HTTP 500/502/503/504 最多重试两次，等待 350/700 ms。

HTTP `412/429`、API `-352/-412` 及已知验证码信号统一映射为 `RISK_CONTROL` 并停止当前抓取后续联网。媒体无格式时根据
PGC/UGC 响应明确区分预览、会员、区域限制、下架或无可用流；禁止把空列表当成功，也禁止静默改用
另一条网络路径。

## 目标与协议合同

### 目标解析

- 支持 BV、av/aid、纯 aid、标准视频 URL 和 `?p=N`
- 支持 `b23.tv`，解析后再次走完整 URL 校验
- 支持 EP、SS、MD 与对应番剧/影视 URL
- 支持空间主页与收藏夹 URL 的只读分类
- 拒绝非 Bilibili host、非默认 HTTPS 端口、URL 中的凭据和未知 target
- multipart 默认只处理第 1 分P；选择其他分P必须显式提供 `part`，不支持自动批量下载

### WBI

通过 `/x/web-interface/nav` 获取 `img_url` 与 `sub_url`，按固定 mixin 表生成 key；参数按 UTF-16
之外的普通 URL 编码规则排序并加入当前秒级 `wts`，使用内置纯 TypeScript MD5 生成 `w_rid`。
WBI key 仅放在单次工具执行内存中，不落盘，5 分钟后重新读取。nav 的 `-101` 只有同时包含
`isLogin=false` 和两枚有效图像 key 时才作为未登录数据返回；其他端点的 `-101` 仍为真实错误。

### API 能力

| 工具 | 主要端点/实现 | 上限与输出 |
| --- | --- | --- |
| `bilibili_doctor` | `/x/web-interface/nav` + FFmpeg info | 脱敏状态 |
| `bilibili_resolve` | 本地解析、`b23.tv`、PGC season | 单目标 |
| `bilibili_search` | `/x/web-interface/wbi/search/type` | 1–5 页、最多 100 项 |
| `bilibili_info` | `/x/web-interface/view`、PGC season | 单视频/分P |
| `bilibili_season` | `/pgc/review/user`、`/pgc/view/web/season` | 最多 200 集摘要 |
| `bilibili_subtitles` | `/x/player/wbi/v2` + 字幕资源 | JSON/SRT/VTT/TXT/ASS |
| `bilibili_danmaku` | `/x/v2/dm/web/seg.so`；显式 `source=xml` 使用 XML | XML/JSON/TXT/ASS；最多 5000 条、50 段 |
| `bilibili_comments` | `/x/v2/reply/wbi/main`、`/x/v2/reply/reply` | 1–5 页；回复深度 0/1 |
| `bilibili_user` | space profile/card/relation endpoints | 单 UID |
| `bilibili_account` | 历史、稍后再看、收藏、点赞、投币、追番/影视、投稿 | 登录必需；最多 5 页 |
| `bilibili_interactive` | `/x/stein/edgeinfo_v2` | BFS，最多 100 节点 |
| `bilibili_summary` | `/x/web-interface/view/conclusion/get` | 单分P |
| `bilibili_formats` | UGC/PGC playurl | 只列出，不下载 |
| `bilibili_download` | playurl + Files + FFmpeg | 单视频/分P；明确质量与容器 |
| `bilibili_capture` | 上述单目标编排 | 步骤级结果与 manifest |
| `bilibili_frames` | FFprobe + FFmpegKit | 本地文件；最多 30 帧 |

账号列表类型固定为 `history`、`watch_later`、`favorites`、`favorite_items`、`liked`、`coins`、
`followed_bangumi`、`followed_cinema` 和 `submissions`。公开数据不要求 Cookie；需要登录态的类型若
Cookie 缺失或未登录则明确失败。

## 媒体合同

- UGC 使用 `/x/player/wbi/playurl`；PGC 使用当前 web playurl 接口。
- 请求 DASH 所需 `fnval`、`fnver`、`fourk` 和目标 `qn`，保留返回的实际质量、编码、帧率、
  HDR/Dolby/Hi-Res/预览标志。
- `bilibili_formats` 返回经过脱敏的格式描述，不返回带授权查询参数的完整 CDN URL。
- 下载器按用户指定 `quality` 和 `video_codec` 精确选择一路视频及一路音频。请求的清晰度不可用时
  返回可用清单并失败，不暗中改选其他质量。
- DASH 分别下载到唯一临时路径，再以 `-map 0:v:0 -map 1:a:0 -c copy` 合并；音频提取按用户指定
  `m4a/mp3/opus/flac/wav` 复制或转换。
- progressive `durl` 按服务端返回顺序下载；多段使用 FFmpeg concat demuxer重新封装，禁止二进制
  直接拼接。
- `clip_start`/`clip_end` 在完成源媒体后由 FFmpeg 生成独立目标；不在远端请求中伪造范围。
  当前使用无重编码、关键帧对齐剪辑，不承诺逐帧精确；返回请求区间和 FFprobe 实测时长。
  试看媒体、DRM、不可用清晰度和越界剪辑均返回明确业务错误，不把试看当作完整视频。
- 所有临时媒体位于本次目标目录的 `.work-<id>`，成功或失败均清理；媒体处理通过后才移动至
  正式路径，下载失败不提前删除用户已有媒体。清理失败会记录错误，不伪装成功清理。
- 正式产物默认拒绝覆盖；`overwrite=true` 必须由调用方显式提供。

## 脚本实现与产物

源目录为 `extensions/bilibili_toolkit/`：

```text
manifest.json
build.mjs
tsconfig.json
src/main.ts
src/packages/bilibili.ts
src/lib/*.ts
dist/main.js
dist/packages/bilibili.js
```

`build.mjs` 使用仓库已有 `esbuild` 分别生成两个无 runtime 依赖的 CommonJS bundle，保留子包的
`METADATA` banner。`dist` 必须提交以供 Android/Gradle 无 Node 场景构建；CI 重建后执行
`git diff --exit-code` 防止漂移。

回归与真实网络入口位于 `tools/example_packages/bilibili_toolkit.test.mjs` 和
`tools/example_packages/bilibili_toolkit.live.mjs`，不进入生产 ToolPkg。

## 实施阶段

1. **DONE — 研究与设计**
   - 核对仓库、Git、正式开发门禁、ToolPkg、环境变量、网络路由、文件和 FFmpeg 调用链
   - 对照原 skill 命令、测试、安全文档和当前上游 Bilibili extractor
   - 建立本能力矩阵、身份与安全合同
2. **DONE — 宿主服务**
   - 新增 Bilibili bridge policy、HTTP gateway、Cookie binding、错误 envelope 和生命周期取消
   - 接入 `JsEngine` 与 `ToolPkg.services.bilibili`
   - 补充 TypeScript 公共类型和 JVM policy/gateway 测试
3. **DONE — ToolPkg 与脚本**
   - 新增 manifest、严格 TypeScript 源、确定性 build 和单元测试
   - 实现目标/API/导出/媒体/capture/frames 能力
   - 加入生产白名单并删除旧示例
4. **DONE — 文档与 CI**
   - 更新 README、CONTEXT、workflow/package scripts、Markdown 与 ToolPkg 合同测试
   - 审计源码、dist、APK 均不包含 `yt-dlp` 可执行文件或 Cookie
5. **DONE — 验证与交付**
   - TypeScript 类型检查、确定性构建与 Node 单元测试
   - JVM 定向测试、正式门禁、Markdown 链接、`git diff --check`
   - 串行 `:app:assembleDebug`，核对 `.toolpkg`、APK 身份、体积、SHA-256 与基线差值
   - 审计允许清单、敏感内容、异常大文件、生成物和远端竞争状态
   - 提交 `main`、推送 `origin/main`，核对本地/tracking/远端 ref 一致

## 验收标准

- 插件和子包身份、显示名、`Media` 分组、默认启用语义符合本页固定值。
- manifest 只有 `BILIBILI_COOKIE` 一个环境变量，且为
  `package/host_service/sensitive/password`；JS 源与 dist 不出现读取环境变量或 Cookie 明文接口。
- 除已存在的文档历史外，本轮新增 APK 资产、源码调用和生成 ToolPkg 中不存在 `yt-dlp`、
  `yt-dlp.exe` 或新可执行文件；媒体流程可追溯到 `Tools.FFmpeg`。
- 未授权容器、伪造/结束的 call、非 HTTPS、未知 host/path/port、非 GET、重定向越界和敏感 header
  注入均被测试拒绝。
- 目标/WBI/字幕/弹幕/评论/格式选择/路径与 FFmpeg 参数通过无凭据单元测试。
- 匿名公开 API smoke test 可在网络允许时运行；登录、会员和高画质只以用户自己的 Cookie 与权限
  验证，不在自动测试中保存 Cookie。
- 生成 `.toolpkg` 的压缩体积与最终 APK 增量有精确字节证据；APK 增量不得包含新的 native library。
- Debug APK 构建通过并给出绝对路径、大小、SHA-256、基线差值。
- 提交与推送前后工作树和三方 ref 完成核对。

## 2026-09-05 系统缺陷修复计划

- 基线：`main@40fdd6aee`，工作树干净；范围为本工具包、专用宿主桥、模块工厂作用域修复、相关测试/CI与文档。
- 已复现：匿名 nav 的 HTTP 200 / code -101 同时携带 `isLogin=false` 和 `wbi_img`；
  当前宿主在读取签名密钥前拒绝该响应，七类签名工具尚未请求业务接口便失败。
- 阶段一（DONE）：限定 nav 的未登录数据合同；补齐安全 URL、状态码、服务端消息、
  异常类型与有界瞬态重试，不重试登录、权限或风控错误。
- 阶段二（DONE）：补齐可选参数 schema、capture 的 message/data 失败合同、逐步明细与
  overwrite 重跑；复用上下文，修正评论游标、弹幕覆盖、媒体输出验证及发现的边界问题。
- 阶段三（本地/网络 DONE，Android 待验证）：无凭据 Node 回归、JVM 桥回归、真实账号只读与单视频下载；
  不执行账号写操作，不新增 runtime，不修改本机 skill，本地验证不替代 Android 现场验证。
- 阶段四（构建 DONE）：文档、串行 Debug 构建与 APK 核验；提交推送 main 前审阅精确提交树、
  敏感内容与远端变化，最终 Git/远端 ref 以交付报告记录为准。
- 风险：排序、字幕与画质由平台和账号权限决定，旧计数不是断言；风控即停止该路径。
  回滚点为基线提交，本轮不自动回滚，不引入匿名重试、备用 API 或静默降级。

## 本轮验证记录（2026-09-05，Asia/Shanghai）

- Node 专项回归 **18/18**：16 工具参数 schema 与接口逐项一致、capture 首次/覆盖/冲突、部分失败
  和 manifest 写失败、共享上下文、风控停止、评论游标与去重、投币数组、收藏下一页、protobuf
  64 位 ID/UTF-8/截断/界限、五种字幕格式、媒体暂存保护、DRM/清晰度拒绝、抽帧核验和分P参数。
- JVM 宿主桥 **13/13**：调用身份、Cookie 隔离、重定向、精确 nav 例外、其他接口真实 -101、
  503/502 有界重试、超时诊断脱敏、风控、二进制编码和退避期间取消。
- TypeScript `--noEmit`、正式准备检查与 Debug APK 构建通过；生产 APK 中仅包含 manifest 和
  两份 dist JS，脚本字节与源码构建产物相等，工具数为 16，capture 的 overwrite 为可选布尔参数。
- 最终真实网络回归 70 次请求、扩展回归 26 次请求，均无非预期失败；使用用户明确提供的私密
  Cookie，仅在进程内用于获准 API，日志不含 Cookie、请求头或签名 URL，报告与导出均在忽略的
  `work/bilibili-live-*` 下。本轮未调用或打包 yt-dlp。
- `BV1Bxtf6qEmz`：info 连续 10 次成功；搜索命中目标；评论两页去重后导出 30 条；当前分段
  弹幕 50 条；画质返回 360P/480P/720P/1080P/1080P+；字幕真实可用，capture 导出 6 个语言轨的
  5 种格式，不能沿用早期“无字幕”的假设；无字幕分支另有离线回归。
- 360P 媒体 **12,847,551 bytes**，FFprobe 确认为 HEVC 640×360 + AAC、322.466625 秒；
  抽帧 8 张均非空。M4A 为 **8,568,668 bytes**；请求 2–6 秒剪辑实测为 **4.633 秒**，属于已明确
  标识的关键帧无重编码边界，不声称逐帧精确。
- capture 在独立目录首次执行与 overwrite 重跑均 **5/5**；不覆盖重跑返回可操作的
  `OUTPUT_EXISTS`。非互动视频返回 `available=false / NOT_INTERACTIVE`。
- UID/空间 URL 两种 user 输入、短链、doctor、season、9 种账号列表均通过。扩展回归发现的
  coins data 数组解析缺陷已修复后复测通过。
- APK 为 `com.kiyori / 45 / 0.1.0`，v2 签名验证通过；大小 **483,709,823 bytes**，其中本工具包
  **26,577 bytes**。APK 内使用新脚本；预置缓存由资产 SHA-256 持有，不依赖提升插件版本绕过缓存。
- 证据等级：真实 Bilibili 网络 + 桌面 Files/FFmpeg 适配器、JVM 模拟宿主、APK 构建与包内核验。
  **未安装设备、未改变账号数据、未完成 Android 真机端到端验收**，状态保持 `verification_pending`。

### 可复核入口

```text
node --test tools/example_packages/bilibili_toolkit.test.mjs
node node_modules/typescript/bin/tsc --noEmit -p extensions/bilibili_toolkit/tsconfig.json --pretty false
node extensions/bilibili_toolkit/build.mjs
./gradlew :app:testDebugUnitTest --tests '*ToolPkgBilibiliBridgeTest' --no-daemon --console=plain
./gradlew :app:assembleDebug --no-daemon --console=plain
```

真实网络入口只在得到账号和下载授权后使用：向 `bilibili_toolkit.live.mjs` 显式提供
`--cookie-env`、`--ffmpeg`、`--ffprobe` 的本机既有路径；`--extended-only` 单独检查其他账号
列表、音频和剪辑。脚本遇到风控停止后续联网，预期覆盖冲突单独判定，任何非预期失败返回非零退出码。
它不安装工具，也不模拟 Android 私密变量的真实注入，因此不能代替设备验收。

## 宿主 not a function 复现与修复（2026-09-05）

- 用户补充报告：仅 resolve 可用，其余 15 个工具稳定报 `not a function`。这不是缺少导出：
  16 个导出均存在，宿主缺失导出的错误为 `Function '...' not found in script`。
- 根因已在生产压缩 JS + 实际宿主 JS 片段中复现：esbuild 将 `recordAt` 压缩为函数 `_`，
  `JsExecutionScriptBuilder.createFactory` 把前导代码与包代码拼到同一作用域，前导代码的
  `var _ = globalThis._` 覆盖了提升后的函数声明。此前直接注入模拟服务的源码测试遗漏此路径。
- 修复保持公共接口不变：宿主别名位于外层词法作用域，包源码位于独立 CommonJS 函数作用域；
  主脚本和 require 模块共用修复，保留 exports、模块缓存与调用上下文，恢复源码自身的 strict 指令。
  不关闭压缩、不维护保留变量名清单、不新增运行时或备用业务 API。
- 同时修正文件工具普通对象异常的消息提取，权限错误不再变成不含原始消息的“非标准异常”。
- Node 共 **24/24**：原 18 项 + 6 项宿主集成，覆盖所有 16 个压缩导出、命名冲突、严格模式、
  缓存后的调用上下文、相对 require/JSON、缺失导出、异步拒绝、API 诊断和文件权限错误。
  测试提取实际 Kotlin 中的 JS，不在测试中复制实现；NativeInterface 网络/文件/媒体边界使用适配器。
- 真实网络主回归 **70** 次请求、扩展 **26** 次请求均通过。此次执行的是打包 dist，经实际
  bootstrap/模块工厂/ToolPkg/Tools/NativeInterface 回调链路，在 Node VM 中使用桌面网络与媒体适配器。
  16 工具、9 类账号列表、下载/抽帧、音频/剪辑、capture 首次/覆盖/冲突均完成；不是 Android 真机证据。
- 无凭据专项已加入 PR 与 Android 构建工作流：类型检查、重建 dist 并检查漂移、运行 24 项回归。
  真实 Cookie、联网测试和媒体下载不会进入 CI。
- 作用域修复后的 Debug APK 已重新构建：**483,709,823 bytes**，SHA-256
  `F6E12A6890C4DA7341F1C04776357E0DD7DA56C91BC65EDA2833B561FE72B600`；
  `com.kiyori / 45 / 0.1.0`，v2 签名及 16 KiB zipalign 检查通过。
  包内 ToolPkg **26,603 bytes**，仅 manifest 和两份 dist JS；脚本与当前 dist 字节相等，
  `classes18.dex` 中确认含独立 CommonJS 函数作用域实现。此前 APK 哈希不代表最终产物。

```text
node --test tools/example_packages/bilibili_toolkit.test.mjs tools/example_packages/bilibili_host_runtime.test.mjs
```

## 最新现场报告优化（2026-09-05）

- 基线 `main@fe8e5c1a5`，工作树干净；已有宿主作用域修复和 16 工具接口保持不变。
- 调查 DONE：同一未过期媒体 URL、相同 Referer，移动 UA 得到 403，桌面 Web UA 得到 206；
  添加 Origin 或只删除 UA 的 Kiyori 标记仍是 403。旧 UGC 的 mcdn 对两种 UA 均返回 206。
  根因是媒体请求身份与 Web playurl 合同不匹配，不是未携带 Referer。
- 实施 DONE：API 与媒体使用一致的桌面 Web UA。下载器使用 GET Range 探测，检查 Content-Range
  与实际字节数，传播 HTTP/TLS/连接阶段和失败分类，移除隐藏原始错误的 multipart 泛化报错；
  修复小文件分段计数等待、重试进度重复计入以及取消后分段线程仍写文件的问题。
- 重试边界：仅明确的连接中断、超时、EOF 和 HTTP 500/502/503/504，最多三次，间隔 350/700 ms；
  URL、Range、请求头与路由不变。403、412/429、证书错误以及未明确为瞬时故障的 TLS 握手失败不重试。
  不向媒体 CDN 发送 Cookie、不替换 CDN 域名、不绕过证书或风控、不自动更改代理路由。
- 资料合同：`full=true` 原本已调用 WBI 资料接口，但未输出扩展 payload；现返回 `profile`、
  `full_requested`、`profile_source`，保留原有 `user` 摘要。公开字段缺失或为空不表示工具漏抓，
  不承诺上游不公开的注册时间等数据；额外接口错误保持可见，不伪装为完整资料。
- XML 是当前快照，不是完整历史。`media=false` 在新根目录不创建 media 目录；已有目录保留，
  不删除用户之前的下载，也不生成说明占位文件。
- 授权交付范围：本轮源码、dist、测试与合同文档；回滚点为基线提交。
  本轮不自动回滚、不安装设备、不清理用户已有设备产物；现场验收状态仍为 `verification_pending`。

### 真实网络回归

生产压缩 dist 经过实际宿主 JS bootstrap、模块工厂、Tools/NativeInterface 回调，在桌面 Files 和
FFmpeg 适配器运行。使用用户明确指定的私密配置，仅执行只读请求与授权样本下载。

| 样本 | 完整下载 | 0-8 秒剪辑 | MP3 | 抽帧与覆盖保护 |
| --- | --- | --- | --- | --- |
| BV1GJ411x7h7 | 360p，9,540,397 B | 342,296 B | 5,206,525 B | 4 张，重复写入拒绝 |
| BV1dS421Q7mS | 360p，162,592,013 B | 471,300 B | 59,741,007 B | 4 张，重复写入拒绝 |
| BV1mfuV6kE4U | 360p，7,372,156 B | 589,910 B | 2,327,246 B | 4 张，重复写入拒绝 |
| ep5137672 | 480p，80,506,457 B | 813,061 B | 29,542,187 B | 4 张，重复写入拒绝 |

- 首轮矩阵的 PGC 被测试适配器固定 CDN 域名清单拒绝，不是生产下载错误。适配器现验证获准
  playurl 返回的精确 URL 集合，支持真实返回的 `/upgcxcode/` 与 `/v1/resource/upgcxcode/` 路径，
  不改写地址、不附 Cookie；PGC 单独复跑全部通过。首轮报告仍保留失败事实，没有改写历史报告。
- 另用一致的桌面 Web API UA 验证 doctor、基础/完整用户资料、XML 快照、禁用所有附加项的
  capture，共 10 次请求通过；仅记录扩展字段名称，不提交账户资料或登录态。
- 最终以一致的桌面 Web API UA 重新执行完整四样本矩阵：45 次 API/资源请求、21 项结果判定
  全部通过，其中包含 doctor 和 4 次预期 `OUTPUT_EXISTS`。上述表格是最终复跑的产物大小。
- `--media-matrix` 执行上述四样本矩阵；`--target` 可限定单样本；`--diagnostics-only` 执行轻量语义检查。
  `--native-samples` 在忽略的输出目录保存短期签名 URL，仅供显式设置 `KIYORI_BILIBILI_MEDIA_INPUT`
  后运行 `BilibiliMediaLiveTest`，每个不同 URL 只读前 1024 bytes；默认离线 CI 跳过该项。
  这些输入、报告与下载均不进入 Git。Android 代理开关、存储权限与内置 FFmpeg 仍需新 APK 现场复测。

### 本地验收证据

- TypeScript 类型检查、dist 重建和 Node **28/28** 通过，含全部 16 个压缩导出经宿主 JS 调用、
  实际下载工具的桌面 UA/Referer/Cookie 隔离断言、full 字段、按需目录与敏感查询串移除。
- JVM **27/27**：bridge 14、通用下载器 10、传输分类 2、显式真实 CDN 测试 1；后者以两套
  私有样本先后执行，验证 22 条不同签名 URL 的前 1024 bytes，覆盖 UGC、PGC 视频和音频。
  确定性测试覆盖小文件、零字节、非 Range 服务、截断重试、追加去重、进度回收、取消清理、
  Content-Range 错位、403 不重试、TLS 证书错误和诊断脱敏；不以桌面 JVM 替代 Android 代理实测。
- `:app:assembleDebug --no-daemon --console=plain` 为 **BUILD SUCCESSFUL in 46s**，235 tasks。
  APK 为 `com.kiyori / 45 / 0.1.0`、**483,709,823 bytes**；SHA-256：
  `DD7E4327D0C3F969FC0B04E93D21B89BBA0E6B0571C0A3CB42E203F701C7EB2D`。
  v2 单 signer、16 KiB zipalign 通过；包内 Bilibili ToolPkg **26,883 bytes**，只含 manifest 与
  两份 dist，脚本与当前 dist 字节一致，DEX 包含新增传输诊断类。构建产物不提交 Git。

## 六样本与跨模块协同（2026-09-29）

- 基线 `main@b0837d1de`，工作树干净；目标为六个指定 BV/EP 的解析下载、产品账号与 AI 插件协同、番剧和资源页面交互。
- 已复现：官方 playurl 返回 `https://*.edge.mountaintoys.cn:4483/upgcxcode/`，固定域名校验拒绝其中任意流会使整个解析失败。诊断仅记录域名、端口、路径类型和流数量。
- 实施顺序：受限媒体地址兼容与回归；宿主账号来源选择；设置、浏览器导入、番剧和资源的状态与交互；文档、相关 JVM/Node 测试和串行 Debug 构建；审计并提交推送 main。
- 账号设计：默认读取设置中的产品账号，允许明确选择独立 Cookie 或游客；失效账号明确报错，凭据只在宿主读取并发送至既有官方 API 白名单。浏览器导入仍为显式操作。
- 风险与边界：不添加无关运行时、不绕过会员/地区/DRM 权限、不进行账号远端写操作或设备安装；修改按本轮提交可回退，保留现有数据格式。生产 API 和有界媒体读取单独验证，设备 UI、播放与后台长下载仍为 `verification_pending`。
- 实现：官方边缘节点受限校验、DASH 数组主地址、DRM/试看区分；插件三种账号来源、设置账号状态与登录入口；浏览器登录导航与显式导入说明；番剧账号变更刷新、自适应封面网格；资源详情登录、下载提示直达、字幕选择保持、选集键盘避让和下载页状态文案。
- 生产链路验证：六样本均通过 `BiliLibraryApi` 解析，合计 108 条视频流、19 条音轨；19 次代表性 Range 读取均为 1024 bytes，三个 EP 另经 `BangumiApi.playback` 解析通过。

| 样本 | 视频流 | 音轨 | Range 样本 |
| --- | --- | --- | --- |
| BV1SgaY64EG5 | 18 | 4 | 3 |
| BV1yaaN6BEkn | 18 | 3 | 4 |
| BV1P3eE67EE5 | 18 | 3 | 4 |
| ep321808 | 16 | 3 | 2 |
| ep1809188 | 19 | 3 | 3 |
| ep3992697 | 19 | 3 | 3 |

- `BV1SgaY64EG5` 另做完整 360P 下载：22 条流的 Range 均通过，视频 14,676,060 bytes、音轨 5,624,727 bytes，使用原 mux 参数合并为 20,452,904 bytes。FFprobe 确认为 H.264 640×360 + AAC、216.933313 秒；这是桌面 JVM 生产 transport 和桌面 FFmpeg 证据。
- 最终核心 JVM 46/46（Bangumi 11、Library 19、Bridge 16）与显式完整下载 1 项通过；账号、登录控制器及环境变量策略的关联测试另通过。Node 31/31、TypeScript、文档 547 文件检查与正式准备检查通过。UI 编译曾缺少 `collectAsState` 导入，修正后重跑通过。
- `:app:assembleDebug --no-daemon --console=plain` 通过（3m 8s，239 tasks）；架构边界检查通过。最终 APK 为 `com.kiyori / 45 / 0.1.0`、596,569,921 bytes，SHA-256 `fac387beab3f9093da43f59d8b040ef0df95c4e3c472e9e5d76881399fc58f2b`；v2 单 signer 与 16 KiB zipalign 检查通过。包内 ToolPkg 27,330 bytes，manifest 和两份 dist 与当前源文件逐字节一致。
- 临时 Cookie/配置在进程结束后删除；只读参考项目未修改。真实设备扫码、网页登录导入、深浅主题、大字、内置播放器和长下载生命周期仍为 `verification_pending`，没有将本地测试写成设备验收。

## 番剧界面与脚本配置优化（2026-09-30）

- 基线 `main@da9fd9db2`，工作树干净；用户授权本轮实现、验证与提交推送。
- 顺序：统一环境枚举排版；取消搜索供应商手选并按地址识别；番剧三列封面与评分、紧凑筛选、共用搜索顶栏、详情重排；专项回归与串行 Debug 构建；精确清单审计和推送。
- 复用 `KiyoriSearchTopBar`、`KiyoriSearchField`、Material 字体与语义颜色；多季卡片只有一个点击所有者，标题保持有界宽度并允许两行。
- 不改账号、播放器、下载所有权，不操作设备，不调用私密搜索端点。联网搜索仍需要端点支持 Responses 与 `web_search`，不添加自动换端点或重发。
- 风险：大字体文字高度、季切换滚动和输入法返回；使用可增长最小高度、独立滚动状态和明确取消处理。回滚单位为本轮提交，保留既有账号及环境存储。
- 验证计划：配置编译/manifest 与番剧模型回归、文档与正式准备检查、Debug APK、候选提交新鲜克隆；视觉和触摸保留 `verification_pending`。
- 实现结果：枚举与布尔选项 40dp 最小高度、13sp 文字垂直居中；推荐/索引固定三列，筛选改为 30dp 最小高度与 4dp 水平间隔；搜索复用公共顶栏，移除账号按钮及重复提示；多季单击 owner、两行标题与当前季标记，简介溢出才提供展开，全部选集保持独立滚动。
- 评分根因：公开索引实测返回顶层 `score`，原来仅读取搜索的 `media_score.score`。新增统一解析覆盖顶层、数值/对象 media_score 与详情 rating，只展示 0–10 范围内的正数，封面右下角使用一位小数；多季标题读取 season_title/title 并去重。
- JVM 最终 **126/126**、18 suites 通过：`OpenAIHostedWebSearch*`、`OpenAIWebSearchToolPkgContractTest`、`BangumiTest`、`PackageEnvironmentVariablesPolicyTest`。首轮一项旧状态断言失败，改为无网址时待配置后重跑全组通过。`npx tsc -p extensions/openai_web_search/tsconfig.json --pretty false` 通过，dist 无差异；文档 547 文件 0 问题、正式准备检查通过。
- `:app:assembleDebug --no-daemon --console=plain` **BUILD SUCCESSFUL in 1m 23s**，239 tasks。APK `com.kiyori / 45 / 0.1.0`，596,569,921 bytes；SHA-256 `52e53776d62d28bd2e3b0912473675fbb6baa856d6428a34cdf12f13ea14aeff`。v2 单 signer、16 KiB ZIP 对齐通过；包内 OpenAI 搜索 ToolPkg 9,881 bytes，manifest/dist 与源码逐字节一致，19 个环境变量不含旧供应商选择。
- 精确清单 18 文件，敏感值/符号链接/异常体积审计通过；libraries/terminal 干净。未操作 Android 设备、未调用真实 OpenAI/中转服务。字体、主题、键盘、触摸和真实搜索兼容性仍为 `verification_pending`。
- 架构边界检查 `check_architecture_boundaries.py --repository . --phase auto --require-main` 通过（m03，39 项检查）；未修改任何架构快照或允许清单。

## 尚需现场验收

自动化与 Debug 构建不能证明真实账号、不同权限视频、Bilibili 实时风控、运营商/CDN、Android
存储授权、长下载、FFmpeg 处理耗时和 AI 左抽屉交互全部正确。代码、测试、构建、提交与推送完成后，
本专项保持 `verification_pending`，直到至少一台 ARM64 Android 设备完成匿名与登录两套流程、
UGC/PGC、字幕/弹幕/评论、DASH 合并、音频转换、capture、取消和断网复测。
