---
status: verification_pending
reference: xiaomiao-player@baf5bf4273955fd2c0ea31891ae5443bf179aefb
baseline: 4df86870cd41b0998128f9715a5c5d4ce163052e
---

# 视频播放器功能对照与原创界面方案

## 2026-10-01 调节条与听视频返回修正

- 基线 `main@cb734ca68`，工作区干净；沿用本轮提交推送授权。仅修正调节提示与导航，不改内核、媒体请求、依赖或设备。
- 恢复调节条 64×184dp 基准及 104dp 轨道，百分比单行完整显示；大字体允许容器按内容扩展，保留抬手立即清空。
- 听视频普通返回先关闭子弹窗，根页面直接收起音乐、露出播放视频前的来源页，音频继续；普通歌曲详情仍返回音乐列表。
- 主动“返回视频”在运行时确认并成功启动画面后收起音乐页，避免退出视频落到残留音乐页面；消费音乐入口 Intent，避免重建重复导航。
- 计划：实现 → 百分比实际 Compose 测量/渲染与导航回归 → 串行 Debug 构建 → 精确候选提交与推送核验。回滚点为上述基线；Android 返回手势、配置重建和 Surface 交接仍需设备验收。

### 修正验证记录

- 定向 JVM/Compose 4 suites / 29 tests，0 failures / errors / skipped（1m43s）：`PlayerChromeLayoutTest`、`MusicBackNavigationTest`、`KiyoriMusicNavigationTest`、`KiyoriMainIntentDecoderTest`。
- 实际测量 0/9/50/100%、1/1.5/2 倍字体；正常尺寸 64×184dp，轨道 104dp，大字体按内容扩展，文字单行无溢出。人工查看正常与 2 倍字体渲染；无资源 JVM 中仅装饰图标以矢量替代，生产继续使用原音量/亮度图案。
- 首轮文字段落宽度与实际宽度不一致导致溢出断言，已改为完整宽度居中排版；来源恢复测试修正了一次性文件入口命令不持久化的夹具假设。失败轮次不计通过。
- 追加架构检查发现前轮音乐入口跨层引用及旧快照。复用 `MainActivity` 已有入口常量；审阅后更新此前白色控件移除的语义色消费、下载委派后的 PlayerActivity、追加听视频 AIDL 与本轮 MainActivity 快照。相关架构接受/拒绝回归 6 项通过，不放宽 owner 规则。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（2m13s、239 tasks），含播放器 native 打包检查。2026-10-01 02:05:26 +08:00 APK 为 596,569,921 bytes、`com.kiyori / 0.1.0 (45)`，SHA-256 `3222565851db777ad898fdad3e2933787475dbe46250cf988c3296bcb3a9a692`；Debug v2 单 signer 与 16KB ZIP 对齐通过。
- 文档检查 549 文件、0 问题，formal readiness 通过；精确清单 18 文件，未修改 libraries/terminal gitlink，未混入私密配置与构建产物。设备返回手势、旋转重建、来源现场与音视频交接继续保留 `verification_pending`。
- 最终 `check_architecture_boundaries.py --repository . --require-main` 全量通过；主题快照记录 `PlayerOverlayTheme` 对设置页的单项语义色依赖，视频画面控件仍全白。候选提交克隆和远端 ref 核验记录于本轮交付日记。

## 第四轮：轻提示、悬浮窗与听视频

- 2026-10-01，基线 `main@0b1e213e`，起点工作区干净；用户授权本轮完成后全部提交推送。
- 手势提示：双击播放/暂停取消中心文字；长按与进度/音量/亮度滑动抬手立即清空，系统接管、锁定、弹层和换片同样清空。长按加速转滑动先恢复原速再定位。
- 本地进度：file/content/绝对路径隐藏缓存段，网络视频继续显示实际缓存范围，不创建新请求。
- 悬浮窗：白色无衬底图标、圆角主播放、紧凑 40dp 工具行、子页顶部返回，流媒体未就绪及无时长时禁用无效动作。切集重置菜单和草稿。
- 听视频：顶部耳机与小窗工具复用同一 mpv、同一 load 和媒体授权；内部命令带 generation/load，确认后由 UI 导航到原音乐歌曲页。Surface 先分离，返回原视频轨道后再获取全屏画面。
- 字幕：原选轨优先，已有轨道未开启时启用；无内嵌且有在线来源时中文优先加载。歌词页与桌面歌词消费当前 `sub-text`，随视频时钟/字幕延迟同步，不按标题搜索歌曲、不做 OCR/转录。无字幕、字幕间隙和失败有明确文案。
- 状态审查：临时音乐条目只含当前视频，单次播放，禁用音乐上下首/插队/重排，不写音乐快照；返回/关闭恢复原音乐队列为挂起状态。视频重选不复用已关闭画面的现场，通知打开现成音乐页面，改速不污染普通音乐倍速偏好。
- 子页审查覆盖字幕/音轨导入移除、同步、弹幕过滤与网络源、队列搜索/章节、下载、倍速、自定义输入、超分、诊断复制导出和设置复用；修正换片后面板路由/搜索草稿残留，没有引入新设置所有者。
- 正式语义同步 [视频指南](../../user-guide/video_player.md)、[播放器架构](../../doc-src/dev-core/PLAYER_ARCHITECTURE.md) 和[音乐架构](../../doc-src/architecture/music_player.md)。内部 Binder 末尾追加方法，同 APK 双进程更新，无持久化迁移；回滚以本轮提交为单位。
- 验收采用相关 JVM/Compose、文档检查、正式准备、串行 Debug 构建及候选提交克隆。播放器 Surface/后台焦点/真实字幕与系统边缘手势保留 `verification_pending`，不操作设备。

### 第四轮验证记录

- 最终定向 JVM/Compose 为 20 suites / 171 tests，0 failures / errors / skipped；覆盖播放器布局/策略、音乐状态/快照、运行时协议、Surface 租约及新增听视频策略。命令为 `./gradlew.bat :app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.player.*' --tests 'com.ai.assistance.operit.core.player.Music*Test' --tests 'com.ai.assistance.operit.core.player.runtime.PlayerRuntime*' --tests 'com.ai.assistance.operit.core.player.PlayerSurfaceLease*' --tests 'com.ai.assistance.operit.core.player.PlayerListening*' --no-daemon --console=plain`。随后新增的无时长入口 guard 与 mpv 轨道判空由最终编译构建检查；JVM 不验证原生切轨。
- 中间编译发现跨文件图标可见性和测试夹具多余泛型参数，均已修复，失败轮次不算通过。
- 已核对 640px 横屏和 320×180/1.5x 小窗实际 Compose 输出。字幕页增加长句/空态渲染，使用音乐 Surface 背景；输出位于 `apps/android/build/outputs/player-layout-qa/`，不提交。
- 文档检查 549 文件、0 问题，formal readiness 和空白差异检查通过；精确允许清单 34 个文件，无 APK/临时脚本/私密配置，libraries/terminal gitlink 不变。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL in 2m 20s`，239 tasks；播放器 native、唯一启动器和脚本代理打包检查通过。2026-10-01 01:39:15 +08:00 APK 为 `com.kiyori / 0.1.0 (45)`、596,569,921 bytes，SHA-256 `85ff90a4eea684f0edc0b41a424226da728edf0d3d0d3652547e1bd3dd1b6d3c`；Debug v2 单 signer 与 `zipalign -c -P 16 4` 通过。
- 设备验收仍为 `verification_pending`：长按转滑动/系统取消、真实内嵌/外挂/在线字幕、后台通知焦点、锁屏、重复听视频与返回、悬浮/全屏 Surface、无时长流，以及诊断复制导出/SAF 下载需实际设备验证。未安装 APK 或发布 Release。

## 第三轮精修计划

- 基线 `main@f12dede3e`，工作区干净；范围为全屏弹层、诊断、控件、系统边缘手势与缓存进度，继续复用唯一 PlayerSession/mpv。
- 超分、倍速、自定义倍速及诊断共用 PlayerPanelFrame，横屏同高、竖屏紧凑；倍速行压缩。按用户追加要求，倍速入口改成与超分一致的两行文字：上方“倍速”，下方当前速度。
- 按用户明确要求取用小喵同款弹幕 SVG 路径（源注释标明 Kazumi），统一白色，保留勾/关闭状态及单入口；中间五键改为圆角图形，视觉尺寸 22/28/36/28/22dp，无衬底。
- 侧键以画面中心为锚点，截图改相机，锁定与解锁共用热区和尺寸；三个侧键及解锁均为纯白无灰色衬底。时间/选集靠近进度条。
- 按 down 起点排除系统上下边缘，整段不接管；进度条显示蓝色已播放、灰蓝缓存与深色未播放，缓存只消费 mpv 实际观测，不创建网络请求。
- 风险与验收：小屏/大字体、锁定坐标、拖动草稿、无时长/异常缓存、面板 Back 和导出；执行定向 JVM/Compose 渲染、串行 Debug 构建、文档及候选提交检查。设备系统手势与真实缓存保持待验证。
- 回滚点为本轮起点提交；按精确文件清单提交推送，不改变 libraries/terminal gitlink、依赖和播放器架构。

### 第三轮本地验证

- 观察时间：2026-10-01（Asia/Shanghai）；本轮从 9 月 30 日会话跨午夜执行。
- 最终定向命令：`./gradlew.bat :app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.player.*' --tests 'com.ai.assistance.operit.core.player.runtime.PlayerRuntime*' --no-daemon --console=plain`，41 项通过，0 失败/错误/跳过；覆盖运行时代际/seek、边缘起手判定、缓存异常值和 pending seek、九项布局与锁定前后中心/尺寸。
- Compose 原生渲染核对：800×360、640×280、320×640，含大字体；超分、倍速、诊断共用面板、实际横屏控件、320px 九项底栏、小窗和锁定中心均已查看。测试图片位于构建输出，不进入 Git。
- 早期编译遗漏 Insets opt-in 和 Compose 委托导入已修复；无资源 Robolectric 环境不能加载旧字幕页的 Material 输入框字符串，因此新面板渲染限定本次超分、倍速与诊断，既有通用容器几何回归继续保留。最终全部测试通过，不把渲染当作实际 Android 验收。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，239 个任务，播放器原生打包、单启动器与脚本代理检查通过。APK 为 `com.kiyori / 0.1.0 (45)`，596,569,921 bytes；SHA-256 `315e75d66c0f3ca464ded6bb278ff6431218480bf010d81c1297830a4967572b`，Debug v2 签名与 `zipalign -c -P 16 4` 通过。
- 文档检查 549 个文件、0 问题；formal readiness 与差异空白检查通过。交付限定 22 个源码/测试/文档文件，无私密配置、构建输出、临时脚本或 gitlink 改动。
- 状态 `verification_pending`：仍需目标设备复测系统顶部/底部手势、实际媒体缓存、输入法与自定义倍速、诊断复制导出，以及横竖屏真实触控与全屏/悬浮衔接。

本轮目标是完善 Kiyori 视频播放器的真实功能与交互，参考小喵的源码能力，独立设计适合
Kiyori 的界面。用户进一步明确禁止完全照抄小喵 UI。源码、持久化、内核和网络状态继续归
Kiyori 原有所有者。本文件记录本轮选择与验收，长期合同见[播放器架构](../../doc-src/dev-core/PLAYER_ARCHITECTURE.md)。

## 基线与参考

- 2026-09-30 起点：Kiyori `main@4df86870`、小喵 `main@baf5bf42`，两个工作区均干净。
- 小喵来源：[固定提交源码](https://github.com/azxcvn/xiaomiao-player/tree/baf5bf4273955fd2c0ea31891ae5443bf179aefb)，GPL-3.0；本轮没有复制 Dart UI、图片或品牌资产。
- Kiyori 采用 Kotlin/Compose + 隔离 `:player`；参考项目采用 Flutter、media_kit、canvas_danmaku。
- mpv 参数核对：[轨道与字幕官方手册](https://mpv.io/manual/stable/)，观察日期 2026-09-30；实际设备能力仍需验证固定 AAR。

## 源码对照与采用决策

下表小喵 `views/` 相对 `lib/pages/player/`，`models/`、`services/`、`utils/`、`pages/`
相对 `lib/`；Kiyori 标识对应 app 源码的播放器域或设置域。

| 范围 | 小喵依据 | Kiyori 起点与本轮选择 |
| --- | --- | --- |
| 顶栏 | `views/player_top_bar.dart`、`models/player_action.dart` | 起点为标题、网速、电量和五个 28–32dp 按钮同排；独立设计标题/状态层与四个 48dp 入口，竖屏分行 |
| 底栏 | `views/player_bottom_bar.dart`、`portrait_player_bottom_bar.dart` | 保留原 seek 所有权；重排进度、选集、播放组、倍速和旋转，竖屏避免九个控件挤成一行 |
| 侧栏 | `views/player_right_actions.dart` | 保留真实截图、锁定、浏览器来源下载；统一触控尺寸，不保留无操作图标 |
| 字幕轨道 | `views/subtitle_panel.dart`、`services/subtitle_service.dart` | 内嵌轨道扩展为轨道信息、外部导入/移除、关闭、延迟、在线来源 |
| 字幕样式 | `services/subtitle_settings.dart`、`utils/subtitle_style_properties.dart` | 原来仅缩放；新增位置、颜色、描边、粗体、背景、字库族、ASS 覆盖与中文优先；默认保留 ASS 排版并允许缩放 |
| 字幕自动加载 | `utils/subtitle_auto_match.dart` | 复用 mpv 本地路径扫描，改为 exact 防误匹配，可关闭；content URI 无目录权限时显式导入 |
| 网络字幕 | `services/wyzie/`、`services/subtitle/custom_subtitle_api.dart` | 采用明确 HTTPS 字幕链接与现有哔哩 API；不预置新的影视搜索供应商或参考项目密钥 |
| 弹幕来源 | `views/player_danmaku_panel.dart`、`services/danmaku_service.dart` | 原来禁用占位；新增 XML/JSON 文件、HTTPS 文件、配置式兼容服务搜索/选集与哔哩原声弹幕 |
| 弹幕网络 | `services/dandan_play_api.dart`、`danmaku_network_service.dart` | 沿用已存在应用服务代理；显式配置 HTTPS 兼容服务器，不复制官方签名密钥，不静默换源 |
| 弹幕调度 | `services/danmaku_scheduler.dart`、`views/player_danmaku_layer.dart` | 采用媒体时间驱动的有界时间窗；解析/布局在后台、行占用防重叠，暂停/seek 不积累旧定时回调 |
| 弹幕显示 | `views/player_danmaku_settings_panel.dart` | 字号、透明度、区域、时长、滚动/顶部/底部、五秒去重、屏蔽词和当前视频延迟；保留原色 |
| 音轨 | `views/audio_panel.dart`、`services/audio_service.dart` | 新增本地外部轨道、移除、关闭、延迟、声道选择和响度均衡；DASH 伴随音轨继续原链路 |
| 更多 | `models/player_action.dart`、各 `views/player_*_panel.dart` | 从旋转/日志扩展为导航、画面、解码、Anime4K、连播、界面、定时暂停与诊断；使用统一面板子页 |
| 选集 | `views/player_playlist_panel.dart`、`player_bili_playlist_panel.dart` | 原来只有上一/下一；新增按集号/标题搜索、当前项定位与高亮，保持调用方队列顺序 |
| 章节 | `views/player_chapter_panel.dart`、`player_chapter_bar.dart` | 保留原章节进度标记，新增可搜索章节列表，点击走原 seek 协议 |
| 双击/长按 | `services/player_controls_settings.dart`、`views/player_gesture_layer.dart` | 保留 Kiyori 已实现的双击模式、步长与长按加速，不引入第二手势调度器 |
| 亮度/音量 | 同上 | 保留原左右垂直手势与 Android 音量所有者；新增声道/响度不改写系统全局音量 |
| 顶部信息 | `pages/settings/player_settings_page.dart` | 新增时钟、电量、网速开关；不伪造当前播放源的速率，文案明确为设备实时流量 |
| 控制隐藏 | 同上 | 新增 2–10 秒隐藏设置、常驻细进度线、按钮背景；面板开启期间不隐藏控制 |
| 连播/结尾 | 同上、`views/player_loop_panel.dart` | 保留自动下一集与末项停留/关闭/循环；修复 STAY 未向内核暂停的问题 |
| 片头片尾 | `views/player_intro_outro_panel.dart`、`services/intro_outro_tracker.dart` | 新增全局秒数；时长已知且跳过段小于半片长才执行，片头只在新视频起点触发 |
| 定时 | `views/audio_player_panels.dart` | 由 PlayerSession 定时暂停，切集保持剩余时间，关闭会话取消 |
| 解码/渲染 | `views/player_decode_panel.dart`、`services/decode_settings.dart` | 保留显式软解/硬解/复制、渲染预设、GPU Next/Vulkan 设置；不采用自动回退 |
| Anime4K | `views/player_super_resolution_panel.dart` | 保留原七档 shader 资产和记忆策略，更多中可选，横屏底栏仍有快捷入口 |
| 缩略图 | `views/player_thumbnail_preview.dart` | 保留 Kiyori 本地/完整缓存资格与有界提取；不照搬对网络媒体另开无请求头连接的方案 |
| 保存目录 | 原设置与截图服务 | 继续原 SAF 和 BrowserDownloadManager；不增加平行下载配置 |
| 诊断 | `views/player_diagnostics_panel.dart` | 复用 Kiyori 已有脱敏诊断面板，不复制日志缓存 |

小喵播放设置中其余选项也逐项核对：手势灵敏度、自定义长按倍率、Wi-Fi/移动数据类型、
双指缩放、锁定双击豁免、播放动画开关、已观看阈值、音量增强上限和退出时写回系统音量。
本轮保留 Kiyori 既有手势与锁定合同，不增加锁定后仍可触发播放的例外；媒体库“已观看”
阈值没有对应的 Kiyori 数据所有者，不在播放器设置中添加无效选项。长按加速提示与控制
过渡使用现有实现，声音沿现有系统音量入口和显式播放增益，不额外写回全局音量。
敏感度、双指缩放和自定义增益上限没有在本轮移植，不能把本轮描述为小喵全部能力的等同实现。

## 刻意差异与边界

- UI 不是小喵的像素复刻。面板使用 Kiyori 的 MaterialTheme；截图反馈后视频控制改为 20dp 图标、32dp 可见衬底和 48dp 点击目标，主播放不再额外放大。详情页、错误和空态使用清晰标题和有界正文。
- 顶栏固定保留用户点名的四个入口，不加入任意槽位编辑；选集保持来源顺序，筛选仅改变列表投影，不暗中改写连播顺序。
- 不移植独立媒体扫描库、投屏服务、网络存储客户端、更新/壁纸/隐私设置，这些属于其他产品领域。
- 本轮没有新增系统 PiP、听视频新宿主、十段均衡器、自定义字体文件管理、片源哈希自动匹配、随机渐变/海量重叠弹幕或字幕跨会话记忆；它们涉及新的窗口、持久资源或第三方服务合同。现有对应入口不伪装为可用。
- 弹幕支持普通滚动、逆向、顶/底固定；高级、代码、BAS 弹幕不执行。密集时不重叠排布，不承诺同时展示所有评论。
- 字幕链接和弹幕链接不携带产品 Cookie，不跟随重定向；B 站 API 继续通过现有账号所有者获取其有权读取的来源。
- 外部轨道临时有效。导入结果绑定 request/load，关闭与切集释放；没有目录权限的 content 视频不尝试猜测路径。

## 生命周期与错误审查

1. 新媒体使旧弹幕网络请求失效；原声 cid 来自当前分集，不从标题或网页 URL 猜测。
2. 文件选择回调核对 request ID；原生附加轨道命令再核对 loadCommandId，防止旧文件导入新视频。
3. 外部 descriptor 保留到替换媒体真正 FILE_LOADED 或内核关闭；不提前复用 fd。
4. 同一时刻只有一个面板，子页返回先回父面板；方向变化复用 PlayerSession。
5. 字幕/音频同步在新视频重置，样式由唯一设置存储持久化；样式/滤镜缓存避免无关设置触发音频重建。
6. 外部附加资源失败只显示附加资源错误，不把正常视频标成播放失败；没有成功轨道则不宣称导入成功。
7. XML 禁止 DTD/entity 声明，输入 16 MB / 20 万条上限，网络读取与协程取消联动；搜索超过 2,000 集要求缩小关键词。
8. 错误和空态可见；搜索结果分页、选集懒加载、渲染查询当前时间窗，避免逐帧扫描全量评论。
9. 音乐加载显式恢复默认声道/滤镜并取消视频定时器；运行时死亡或正常关闭取消附加资源任务。
10. 外部轨道列表刷新不冒充真实 FILE_LOADED，不能提前释放旧媒体 descriptor；新视频加载中拒绝导入并给出说明。
11. 面板方向使用设备配置，键盘改变可用高度不会把竖屏误判成横屏；同步调整限制与内核一致，开关提供 Switch 无障碍语义。

## 验证记录

- 首轮 `:app:compileDebugKotlin` 通过，4m13s，86 tasks；此时不包含后续所有修订，不能代表最终树。
- 第一轮 targeted test 编译期间新增了布局测试，生产编译与测试输入时点不一致，出现 `Unresolved reference layoutPlayerDanmaku`；已冻结生产源码后重新执行，不将该次算作通过。
- 第二次回归 95 项中 1 项失败：旧设置测试仍在 PlayerActivity 查找系统外部打开逻辑；起点源码已迁到统一文件路由。改为验证现有 FileExternalOpen 的自身排除、显式目标和 URI 读授权，未放松对应行为要求。
- 修订后的六个定向 JVM 测试类 95/95 通过，`BUILD SUCCESSFUL in 1m 56s`。新增 8 项覆盖弹幕解析/过滤/时间窗/防重叠与偏好/Binder 往返。原过滤条件 `*BangumiPolicyTest` 未命中真实测试类，另用准确类名补测。记录日期 2026-09-30。
- `BangumiTest` 12/12、`BiliLibraryTest` 21/21 通过，1m18s；补充验证分集 `aid/cid` 保留与缺省语义。两轮共 128 项、0 失败，没有执行真实账号/线上接口测试。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 通过，2m32s，239 tasks；包含 `verifyDebugPlayerRuntimePackaging`、单 launcher 与脚本代理打包检查。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，596,569,921 bytes，`com.kiyori` `0.1.0 (45)`；SHA-256 `14682d81876c0637b2dd2b8474e71b1bfa0632918bd9fc37d34260b658741524`，观察时间 2026-09-30 20:30 +08:00。
- 文档检查 549 文件、0 问题，formal readiness 通过；精确交付清单 32 文件，不包含参考仓库、libraries/terminal gitlink、私密配置或构建产物。候选提交的新鲜克隆与远端 ref 核验结果记录在交付日记和本次交付报告，设备待验收状态保持不变。
- 设备验收保持 `verification_pending`：横竖屏/大字体、系统选择器、SRT/ASS/位图字幕、外部音轨、真实网络服务、密集弹幕/seek、前后台/旋转/Surface 交接。

## 验收方法

- 选择带多字幕、多音轨与章节的本地视频，验证切换/关闭/导入/移除、同步归零与下集不串轨。
- 导入 XML 与 JSON，暂停、0.5x/3x、前后 seek、快速换片；确认无旧弹幕残留、过滤即时应用。
- 在哔哩视频和番剧分别切集，核对原声弹幕 cid、在线字幕来源和取消行为；服务失败应能手动重试。
- 测试 320dp 竖屏、短横屏、1.5x 字体与键盘；面板正文可滚动，标题与关闭可触达，选集保持来源顺序。
- 设置往返与播放器面板相互修改，核对持久值与实时生效项；GPU Next/Vulkan、缓存等延迟生效项遵从已有文案。

## 2026-09-30 第二轮：控件、面板、下载与悬浮播放

本轮起点 `main@fd4ad1840cd953f40ad766d36a6384b6143f5d62`，工作区干净。
用户授权本轮全部提交推送；上一轮未推送提交随本轮核验交付。当前处于实现与验证阶段，
下列为设计与待验收目标，不能引用前面的历史测试数量证明本轮通过。

| 范围 | 方案 | 验收证据 |
| --- | --- | --- |
| 沉浸布局 | 同一 Compose 根覆盖层；横屏右侧约 42% 宽留边抽屉，竖屏居中最多约 60% 高弹窗，保留子页返回与遮罩关闭 | 打开前后顶栏、底栏、辅助键实测坐标一致；设备系统栏复验待进行 |
| 紧凑样式 | 深色面板复用超分/倍速底色；标题 16sp、正文 12–13sp、说明 11sp，紧凑行与统一白色图标；禁用用透明度表达 | 编译、Compose 测量、人工视觉核对；设置详情共享密度但跟随软件主题 |
| 九项底栏 | 超分、弹幕、上一集、后退、播放、前进、下一集、倍速、旋转；横竖屏九等分 | 320dp 大字体和常规横屏实际测量，所有控件在视口内且热区不重叠 |
| 顶栏入口 | 字幕、章节、音轨、更多；弹幕移到底栏 | 对应真实面板，空态、返回和当前项可定位 |
| 下载 | 图标始终可见，确认放在播放器；保存当前请求身份、画质、音轨和目录 | 本地/试看明确说明，网络与历史视频可提交原下载器；DASH 使用原合并链 |
| 浏览器悬浮播放器 | 标题和核心播放控制清晰分层，其他工具收进紧凑菜单；同一会话弹幕、自动隐藏和锁定 | 保持 Surface lease、进度和已有交接；浮窗尺寸与触摸复验 |

风险审查同时覆盖：导入迟到结果、切集后草稿/面板残留、零时长 seek、错误文本遮挡、
预览片段下载、目录权限、下载错误是否可见、横竖屏菜单边界与大字体布局。

用户本轮补充明确：右上角入口不能使用近全屏页面，采用约半屏抽屉或紧凑弹窗；播放器
全部图标使用白色，不使用彩色。上述表格已按最新要求调整，早期设计中的彩色图标不再采用。

### 第二轮验证记录

- 最终定向 JVM 回归 104 项、0 失败、0 跳过，`BUILD SUCCESSFUL in 1m 42s`；覆盖九项底栏、弹层前后坐标、留边与高度、下载身份/MIME/目录/试看/文件名边界、弹幕偏好、设置页、哔哩解析和下载策略。
- 真实 Compose 渲染并人工查看 800×360、640×280/1.5x、320×640/1.5x 面板，320dp 九项底栏与 320×180/1.5x 小窗；图标全部白色。图片位于构建输出 `apps/android/build/outputs/player-layout-qa/`，不提交运行产物。
- 中间一轮小窗渲染因无资源 Robolectric 环境无法读取旧 XML 图标失败；倍速统一为 Material Speed，弹幕投影为与原 drawable 同形状的 Compose 矢量后重新通过。方向夹具已显式同步 Android Configuration，早期错误方向截图不作为横屏证据。
- 文档检查 549 文件、0 问题，formal readiness 通过；真实设备、实际下载服务器、SAF 和播放器 Surface 交接仍为 `verification_pending`。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 成功，1m57s、239 tasks，包含原生播放器打包、单 launcher 与脚本代理验证。2026-09-30 23:13 +08:00 APK 为 596,569,921 bytes，`com.kiyori / 0.1.0 (45)`；SHA-256 `6b2c97bba080bcf08bd03fe478e80b338f71682131b6cce663f888e79ef483f9`。`apksigner verify` 与 `zipalign -c -P 16 4` 通过。

## 2026-09-30 截图反馈：控制栏测量修复

- 用户提供实际横屏截图：时间、进度和选集与顶栏重叠，超分按钮位于画面中部，后续播放控件不可见；同时要求缩小图标与文字。
- 起点 `main@68186a7f37341144c89cebae2e09b0131f9e3f6d`，工作区干净。根因是 Anime4KTextControl 内部 fillMaxSize，而新调用处没有传入尺寸，底栏横排被子项撑满剩余宽高。
- 修复契约：超分控件自身固定 48dp 热区，底栏操作行独立 48dp 高；顶部显式 TopCenter、底部 BottomCenter，子控件不得反向扩大整条控制栏。
- 紧凑设计：保留 48dp 点击目标，将可见图标从 24dp 收至 20dp、衬底从 48dp 收至 32dp；标题 13sp、状态 10sp、时间和选集 11sp，主播放与其他按钮统一尺寸，减少额外行距和留白。
- 计划：修复约束并复查横竖屏 → 新增真实 Compose 测量回归（800×360、640×280/1.5x 字体、320×640/1.5x 字体）→ 串行 Debug 构建 → 精确提交推送。沿用原状态/回调，不修改内核、字幕弹幕协议或设备状态。
- 首轮三种尺寸的真实 Compose 测量与四项控制策略测试通过（7/7）；补充长中文片名与侧键测量时，测试发现系统安全区使顶栏实高超过固定预留值，侧键发生重叠。改为按实际顶底栏高度保留中间区域，剩余高度不足时横排辅助按钮；保留原测试断言。
- 测试夹具曾遗漏媒体来源必填参数而编译失败，已修复；失败轮次不记作通过。Robolectric 暂停帧时钟下尺寸重组未稳定提交，回归改为两阶段真实测量（先测栏高，再验证辅助区投影），保留所有不重叠和边界断言。
- 最终测量三项与控制策略四项 7/7 通过（43s）。在 640×280、1.5x 字体样本中，顶栏底边 77、底栏顶边 148、辅助键区域 89–137，操作行高 48；常规横屏与窄竖屏样本也未相交。这里是 Compose 几何测量证据，不是设备截图或 GPU 渲染验收。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 通过（53s、239 tasks），含播放器原生打包检查。2026-09-30 21:05 +08:00 APK 为 596,569,921 bytes，SHA-256 `5ff07ece29ffaff11f8a970e1f84c80954b553846e2095e4b61d475131715e34`，仍为 `com.kiyori 0.1.0 (45)`。
- 文档检查 549 文件、0 问题，formal readiness 通过；本轮精确交付为两个播放器 UI 文件、一个测量测试和两份专项文档。候选提交与远端核验见交付日记/报告。
- 用户截图已证实上一轮存在实际 UI 缺陷，不能把此前 JVM/构建结果作为视觉通过证据。修复后的真实设备复验继续保持 `verification_pending`。
