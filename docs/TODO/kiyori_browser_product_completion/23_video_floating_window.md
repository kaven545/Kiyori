# 视频自由小窗设计与验收

## 2026-10-11 圆角与可拖动进度

- 状态：实现、定向回归与最终 Debug 构建通过；真实 Android 合成、触控及性能保持 `verification_pending`。
- 基线：`main@17cece33b5bc54c605ae90233e92739818af9329`；已有浏览器、番剧、播放器和文档改动全部保留。
  本轮不提交、不推送、不操作设备，不改变内核、媒体来源、持久化、权限或 Surface lease 协议。
- 根因：原 UI 仅画 12dp 圆角边框；黑底没有裁剪，独立合成的 `SurfaceView` 不能依靠父层 Compose
  裁剪实现透明圆角；原进度为 2dp `LinearProgressIndicator`，没有输入处理。
- 方案：窗口、Compose 覆盖层及小窗 `TextureView` 统一 16dp；窗口显式硬件加速。
  全屏继续使用原 `SurfaceView`；纹理包装为 `Surface` 交给同一 `PlayerSession`，销毁先撤销租约再释放 UI wrapper。
  不重新加载媒体，不调用隐藏 Surface 圆角 API，不增加播放 owner 或解码回退。
- 交互：控件可见时显示时间、轨道及拖动圆点，底部 48dp 进度热区与右下 48dp 缩放手柄分开；
  高度至少 256dp 才显示上移到进度上方的尺寸按钮及可用下一集，短窗优先保留关闭、恢复、播放、进度和手柄。
  隐藏控件后保留细进度线；加载、错误及无效时长不接受 seek。
- 一致性：按下立即保持控件并冻结屏幕原点、轨道宽度及时长，拖动只投影草稿，松手提交一次；
  取消、多指、移除和媒体 request/load/runtime 变化撤销草稿。旧周期播放进度不覆盖拖动目标；
  同一媒体提交继续沿用原 seek 合并及精确跳转偏好。提供无障碍 `SetProgress`，拒绝非有限值。
- 阶段：研究与设计 → 实现及触摸/布局/租约回归 → 文档与差异检查 → 串行 Debug 构建及 APK 核验。
  回滚仅撤销本轮小窗生产/测试/文档差异，不覆盖起点改动。
- 风险：`TextureView` 增加 View 合成，HDR 支持受 Android 平台限制；不能用本地布局测试证明真实解码、
  高帧率或桌面连续播放。目标设备须核对圆角透明、缩放/旋转、全屏往返、切片取消、暂停拖动及 TalkBack。
- 依据：[Android TextureView 官方契约](https://developer.android.com/reference/android/view/TextureView)，
  2026-10-11 核对其裁剪、硬件加速及 HDR 限制；本轮选择仅针对可裁剪系统小窗。

本轮验证记录（2026-10-11）：

- `:app:testDebugUnitTest` 限定 `PlayerChromeLayoutTest`（17）、`PlayerFloatingSeekViewTest`（7）、
  `PlayerFloatingTouchViewTest`（5）、`PlayerSurfaceLeasePolicyTest`（12），最终 41 项，0 失败、0 错误、0 跳过。
- 动态 Compose 测试宿主显式提供 `BroadcastFrameClock`；手工 measure/layout 不等于真实窗口 vsync，
  首次测试读取静态 composition 的问题已修正，未降低目标时间、圆点位置、一次提交及切片取消断言。
- 窗口层 MotionEvent 实测区分进度与手柄，不把拖动进度转为窗口移动/缩放；原拖窗 raw 坐标回归保留。
- 真实 Compose 测量覆盖 120–640dp 宽、112dp 短窗、竖视频及错误态；四角背景像素检查和按钮/进度热区
  互不重叠断言通过，布局图位于本机 `apps/android/build/outputs/player-layout-qa/`。这不是解码视频截图。
- 文档检查：574 文件、0 问题；正式开发准备：PASS；本轮差异检查通过。
- 完整架构检查仍失败于起点已有的番剧跨模块引用：`AnimeIndexFilters.kt:50` →
  `com.kiyori.feature.bilibili.BiliFilterExpansion`（`ARCH005`）；没有新增小窗错误，本轮不改该无关边界。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功，239 tasks（24 executed）；
  单启动器、脚本代理与播放器运行时打包检查通过。当前工作区 APK 包含起点其他未提交改动。
- 最终产物 `build/android/app/outputs/apk/debug/app-debug.apk`，593,912,524 bytes，
  生成时间 `2026-10-11 19:20:22 +08:00`；SHA-256：
  `8ADED053D3ED963F64DCEFA440E593E6C3338C79ABB5ABDAAD69D768A64C28FD`。
  `aapt2 dump badging` 确认 `com.kiyori / 1 / 0.1.0 / arm64-v8a` 与单 launcher；
  Build Tools 37.0.0 的 `apksigner verify --verbose`（V2、1 signer）和 `zipalign -c -P 16 4` 通过。
- 未执行设备安装、真实解码/桌面触控、HDR/高帧率性能及 TalkBack 现场验收；保持 `verification_pending`。
  本轮未提交、未推送，HEAD 保持起点；候选新鲜克隆检查不适用于尚未形成提交的本轮改动。

## 目标与基线

2026-10-01，干净 `main@73d7dc3780bc6d414dbfd06ca4171399dcd94184`。
参考用户提供的三张哔哩哔哩截图：自由移动、隐藏控件时保留画面和细进度条、关闭与恢复入口、桌面持续显示。
视觉沿用 Kiyori 播放器深色透明覆盖层、圆角及 Material 图标，不复制截图中的皮肤或下一条推荐。
本轮不更换 mpv，不操作设备，不改变账号、下载、音乐和浏览器运行时所有权。用户已授权最终提交推送。

## 方案与取舍

使用 `TYPE_APPLICATION_OVERLAY` 与 `mediaPlayback` 前台服务，所有视频共用一个系统小窗。
系统 PiP 的停靠与尺寸由系统控制，不能保证本次要求的任意二维位置；浏览器内 Compose 层不能在桌面显示。
窗口服务仅拥有窗口、通知和几何，媒体仍由 `PlayerSession` 与既有 `:player` 进程持有。
全屏和小窗沿用同一 Surface lease 的销毁、native detach、重新 attach 顺序，不重新 open 或 seek。

## 入口、权限与返回

- 完整播放器右上角提供“小窗播放”；覆盖本地文件、外部视频、历史、浏览器和哔哩哔哩来源。
- 未授权时在完整播放器展示用途说明，用户主动进入系统“显示在其他应用上层”设置；取消保留完整播放器。
- 授权结果绑定原 requestId，迟到结果不能把新媒体转为小窗。返回系统设置后重新读取真实权限。
- 浏览器手动小窗在无权限时进入同一完整播放器的授权流程；自动悬浮仅在已有授权时接管，避免自动跳设置或阻塞网页。
- 返回首先关闭播放器当前面板；普通全屏返回保留原设置语义，浏览器返回小窗须已有权限。
- 小窗“恢复播放器”只恢复当前媒体，不增加重复播放器实例；小窗关闭停止媒体并移除通知。
- 小窗不抢占宿主 Back、键盘和其他应用焦点；退出当前页面不等于关闭小窗。用户通过明确关闭按钮终止播放。

## 尺寸与边界

- 手机初始宽度约安全屏宽的 68%，平板约 38%；默认宽度上限分别 320dp、420dp。
- 最小宽度 200dp（安全区域更窄时以区域为限），最大宽度分别 380dp、640dp，且不得超过安全区域。
- 默认按解码后视频显示比例计算高度；元数据未就绪时用 16:9 的初始画框，极端宽高比限制画框比例，画面由播放器等比留黑。
- 高度不超过安全区域 70%，窄屏优先满足完整可见。保留状态栏、导航栏、刘海安全区及 8dp 外边距。
- 拖动不吸边、不吸角、不固定 X/Y；坐标在当前安全矩形内夹紧。横竖屏、密度或显示尺寸变化后按相对位置重新投影。
- 右下角提供可见缩放手柄，等比缩放，达到边界后停止；工具按钮提供放大/缩小，供单手及无障碍使用。
- 不跨进程恢复旧视频；同一服务会话内保持大小和相对位置，切集只按新比例重算高度。

## 小窗界面与手势

- 单击画面切换控件；画面拖动只移动窗口，移除原横向 seek 手势，防止拖窗误快进。
- 顶部左右为关闭、恢复；中间为暂停/播放、后退和前进，底部为尺寸工具和进度。可用队列才显示下一集。
- 48dp 点击目标、白色图标配渐变遮罩；控件自动隐藏遵守现有偏好，暂停、加载失败和交互中保留可操作状态。
- 横屏竖视频不足 152dp 宽时，只在中央保留播放键，隐藏快进退与底部尺寸按钮，仍提供缩放手柄和无障碍动作；避免三颗热区及留白相互挤压。
- 缓冲延迟显示，错误保留可读提示和关闭/恢复入口；未知时长或直播不显示虚假进度，不启用无意义 seek。
- 小窗不堆入完整字幕、下载和诊断弹层，恢复完整播放器即可使用原工具；减少小窗口内菜单越界和返回冲突。
- 屏幕关闭暂停视频；后台可见小窗不受全屏后台暂停设置误伤。服务异常停止时停止仍归该窗口的媒体，不留不可见声音。
- 锁屏期间从通知或切集收到播放请求也保持暂停；屏幕解锁后由用户继续。显示比例结合 mpv 的 aspect 与 rotate 元数据，旋转视频不按编码宽高误设画框。

## 实施与验证计划

1. 修复窗口所有权、权限预检、全屏恢复和后台生命周期。
2. 实现可测的尺寸/边界策略及精简小窗控件，接入真实视频比例。
3. 定向验证几何、Surface lease、来源与返回策略；检查最终差异及文档。
4. 串行 `:app:assembleDebug --no-daemon --console=plain`，核验 APK；精确审计提交与推送。

风险重点：Surface detach 迟到、快速重复点击、授权期间切换视频、启动前台服务失败、锁屏、系统撤权、横竖屏切换和极小可用区。
回滚单位为本轮提交，不迁移持久数据，不修改 libraries/terminal 子模块。
Android 限制依据：[前台服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types)、
[Android 15 悬浮权限与后台启动限制](https://developer.android.com/about/versions/15/behavior-changes-15)，核对日期 2026-10-01。
视频显示比例依据 [mpv 属性定义](https://mpv.io/manual/stable/#property-list-video-params)，同日核对。

架构审查：主题消费留在 UI 层，窗口服务不引入设计主题依赖；精确登记新服务与 UI 主题消费者，
审阅权限/交接差异后更新 Activity 与 Manifest 快照，保留原导入边界及其正反测试。

## 验收状态

### 现场反馈续修：长按微拖与小窗控件

2026-10-01 用户在 `5b2954dcf` 交付后反馈长按微拖乱跳，并要求优化小窗 UI。
该反馈说明上一轮 JVM/Compose 布局验证不足以关闭触控现场边界。本轮基线为干净
`main@5b2954dcf2c28b89d5bec0e5c4a69fb9558dd9c4`，继续原提交推送授权，不操作设备。

- 根因：旧逻辑把事件局部坐标与采样时的 `getLocationOnScreen()` 相加；系统窗口异步移动后，
  两者可能属于不同帧，坐标差反馈到下一次窗口移动，缩放手柄也有同一问题。
- 修复：画面和手柄共用原生 MotionEvent 处理器，消费同一事件的 `rawX/rawY`；按下即保持控件，
  使用系统 touch slop，起拖只应用超阈值部分。长按微动不点击；取消或第二指中断当前手势。
- UI：顶部左右保留关闭/恢复，短窗播放键严格居中；48dp 热区与圆形轻衬底分离，尺寸按钮成组；
  恢复使用全屏图标，缩放使用三条斜线拖柄，减少图标含义混淆。
- 范围与风险：只修改小窗触摸和覆盖层，不改变播放内核、来源、权限和 Surface lease；
  留意窗口移动/缩放时事件原点变化、微位移累积、边缘反向、多指取消及阈值尺寸。
- 验证计划：真实 MotionEvent 回归、窄窗/短窗/竖视频/平板热区无重叠与渲染；串行 Debug 构建、
  APK 审计、精确提交与新鲜克隆后推送。回滚单位为本轮独立提交，设备复验仍待进行。

续修本地证据：限定 `PlayerFloatingTouchViewTest`、`PlayerFloatingGeometryTest`、
`PlayerChromeLayoutTest` 的 `:app:testDebugUnitTest --no-daemon --console=plain` 成功，
共 22 项（5 + 4 + 13），0 失败、0 错误。MotionEvent 测试通过 `offsetLocation` 模拟事件局部
原点变化，验证屏幕位置不变时没有移动反馈，并覆盖长按微动、起拖阈值、取消/第二指、
贴边反向及四分之一像素累积。新增 151dp/152dp 临界尺寸热区检查；200×112、280×498、
152×168 和 120×240 的新渲染图已核对，控件完整且互不重叠。设备长按微拖仍待用户复验。

续修最终 `:app:assembleDebug --no-daemon --console=plain` 成功，239 任务，播放器运行时打包检查通过。
`apps/android/build/outputs/apk/debug/app-debug.apk` 为 594,332,902 字节，2026-10-01 14:37（Asia/Shanghai）生成；
SHA-256：`40d6793216f75f2347f17ca768efcfb04ed989b52ce604619c55e7f29bb3761d`。
`apksigner verify --verbose`、`zipalign -c -P 16 4`、正式准备检查和 550 文件文档检查均通过。

### 首轮实现的本地证据

2026-10-01 实现与本地回归已完成，状态为 `verification_pending`；尚未操作设备。

| 本地验证 | 结果 |
| --- | --- |
| `:app:testDebugUnitTest`，限定下述五个测试类，使用 `--no-daemon --console=plain` | 5 套共 63 项，0 失败、0 错误、0 跳过 |
| `PlayerFloatingGeometryTest` | 4 项，安全区、横竖屏、手机/平板、极端比例及二维拖动 |
| `PlayerFloatingLifecyclePolicyTest` | 3 项，后台策略、全部来源、旋转视频比例 |
| `PlayerSurfaceLeasePolicyTest` | 12 项，窗口切换与代际交接 |
| `PlayerChromeLayoutTest` | 13 项，真实 Compose 测量与渲染；小窗按钮完整热区、无重叠 |
| `PlayerPolicyTest` | 31 项，既有播放、来源和控制策略 |
| `ci.test.test_architecture_boundaries` 中 M05A1/M05A3 正反测试 | 4 项通过 |
| `check_architecture_boundaries.py --repository . --require-main` | PASS，phase=m03 |
| `check_formal_readiness.py --repository . --require-main` | PASS |
| `check_documentation.py --repository . --write-catalogs` | 550 文件，0 问题 |

Compose 渲染位于 `apps/android/build/outputs/player-layout-qa/`，已查看 120×240 窄窗、200×112 手机小窗、
280×498 竖视频、640×360 平板和错误态。它们验证控制层布局，不包含真实解码画面或触屏实测。
权限结果绑定原媒体请求；快速连续打开不同视频也重新投递最新窗口请求，防止旧启动 Intent 被丢弃后失去窗口。

待现场验收：手机/平板、OEM 权限页同意/拒绝/撤销、桌面二维拖动和手柄缩放、横竖屏与分屏，
快速重复进出小窗、切集及权限页期间换片、锁屏/耳机拔出/音频焦点、真实播放连续性和 TalkBack。
上述项目必须使用最终 APK，记录设备、系统版本与结果；本地构建不关闭这些边界。

最终 `:app:assembleDebug --no-daemon --console=plain` 成功，239 任务；包含单一启动器、
脚本代理及播放器运行时打包验证。产物 `apps/android/build/outputs/apk/debug/app-debug.apk`，
591,427,881 字节，`com.kiyori / 45 / 0.1.0 / debug`；构建输出时间 2026-10-01 14:16（Asia/Shanghai）。
SHA-256：`60801641f54b98b1bb3b442641bbdfe43035fea3ff1d039de9cef4eb6ca074bd`。
Android Build Tools 36.0.0 的 `apksigner verify --verbose` 与 `zipalign -c -P 16 4` 均通过，
`aapt2 dump badging` 确认 applicationId、版本及 target SDK 36；设备安装与触控未执行。
