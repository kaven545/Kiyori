# Kiyori 内置文件管理器开发

## 2026-11-21 取消应用图标长按快捷项

最新要求取代下方五入口及彩色图标方案：直接取消应用提供的全部图标长按选项。
保留归档在原顶栏、底栏及左右双栏中浏览的修正；沿用本任务提交推送授权。

- 实现：主进程启动清除全部动态快捷项，覆盖旧阅读器入口与此前五首页入口；删除专用图标资源。
  保留已由用户固定到桌面的外部入口路由，不删除用户桌面图标。系统应用信息、卸载菜单由桌面控制。
- 验收：新增真实 ShortcutManager 状态回归，覆盖两代快捷项清除与重复启动；重新构建与审计完整 APK，
  核对文档、架构、候选提交及远端引用。实际 Launcher 刷新仍为 `verification_pending`。
- 回滚：逆向本轮提交；不修改密码箱、用户归档及文件数据。
- 状态：实现、本地回归与完整 APK 核验完成；桌面现场为 `verification_pending`。
  下方旧 APK 与图标证据仅记录被替代候选，不能代表本次产物。

### 最新产物与验证

- `:app:testDebugUnitTest` 定向执行清除全部动态项、重复清除及固定入口路由兼容，共 3 项通过，
  0 失败、0 错误、0 跳过。下方归档 170 项回归后未再改归档实现。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功，3m05s、332 tasks；
  标准产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，695366778 bytes，
  SHA-256 `63fa94b49515966f48c3d9d394ff39b9ecf92029343bce2acf5bb9e7a332eb16`。
- `audit_android.py` 按独立证书锚核验通过：`com.kiyori`、`0.1.0 (1)`、arm64 Native，
  80 个原生库、ELF 与 APK 16 KB 对齐、唯一 Launcher 及配套运行时通过。
  额外检查实际 DEX 已包含清除方法、不含旧注册方法和独立归档浏览 Host；资源表不含专用快捷图标。
- 文档检查 610 文件、0 问题；正式准备检查通过；最终架构边界 `m03` 检查 `errors=[]`；
  `git diff --check` 通过。提交范围为 22 个源文件/文档路径（含删除旧图标），排除私密配置、APK 和 `work/`。
- 未安装或操作设备。新版首次启动后的 Launcher 菜单刷新、双栏触摸视觉、硬件 Keystore 与 native 格式变体
  保留现场 `verification_pending`；源码、定向测试和构建证据不替代这些验收。

## 2026-11-20 归档窗格与快捷图标纠正

状态：归档修正与定向回归有效；快捷图标方案已被 2026-11-21 最新要求替代。
基线为干净 `main@df51c774b674899e7385eb19bcad76c386cdd2e1`。
用户明确纠正：归档应在原文件管理器的被点击窗格中打开，顶栏、底栏、左右双栏保持原设计；
五个桌面快捷入口改用更小的彩色线性轮廓图标。沿用连续任务的提交推送授权。

- 实现：删除独立归档浏览页面，把每栏归档位置纳入既有导航历史与列表投影；两栏会话、
  列表选择与异步读取隔离。目录、嵌套包、返回、前进、对调和镜像沿用原操作入口。
- 边界：归档位置与真实路径明确区分，虚拟条目不送入文件写工具；复用既有安全预览、
  解压路径选择和密码箱。密码输入只使用敏感表单弹窗，不接管主页面布局。
- 图标：使用快捷方式专用彩色描边矢量，缩小可见图形并保留透明留白，不改应用内导航图标。
- 阶段：先闭合位置和异步所有权，再接回原列表/操作入口，最后验证与交付。
  风险覆盖异步串栏、虚拟路径误写、跨页面入口、历史恢复、加密包错误恢复和缓存内容打开。
- 验收：归档双栏/历史/筛选排序/只读边界定向回归，既有归档安全测试，文档与架构检查，
  串行完整 Debug APK 与实际包审计；桌面显示和设备触摸视觉保留 `verification_pending`。
- 回滚：使用本轮提交的逆向提交，不删除用户归档、密码箱或实际文件。

### 2026-11-21 验证与交付证据

- 最终源码的 14 套定向 `:app:testDebugUnitTest` 共 170 项全部通过，0 失败、0 错误、0 跳过。
  新增 `FileManagerArchivePaneTest` 的 10 项真实 ZIP/AES 场景覆盖被点击栏替换、另一栏保持、
  返回/前进、筛选排序、双栏对调/镜像、目录跳转取消、嵌套包与路径栏回外层、存储撤销、
  分类返回、跨栏旧预览不得覆盖新内容，以及错误密码后在原窗格恢复打开。
  同时回归原目录/内容/搜索/选择/任务生命周期、持久历史兼容、归档安全引擎、密码箱与五首页导航。
- 保留原 `FileManagerChrome.kt` 和 `FileManagerDualPane.kt` 字节；主页面继续使用同一顶栏、
  底栏及双栏组件。只替换归档位置和列表数据，不挂载独立归档浏览页。
- 五个专用描边矢量完成浅色、深色与小画布源文件渲染核对；实际 APK 中五个资源均存在且无重复。
  这不代替真实 Launcher 的视觉、显示上限和触摸验收。
- 测试结束后串行执行 `:app:assembleDebug --no-daemon --console=plain`，
  `BUILD SUCCESSFUL`，332 tasks，4m05s，包含唯一 Launcher、脚本代理与播放器运行时收尾检查。
- 实际产物 `build/android/app/outputs/apk/debug/app-debug.apk`，695368087 bytes，
  SHA-256 `f54b4a3719c7e1bfd55921aac82e6a2acd21a78b3f8bcb798898b9a545f6248c`。
  `audit_android.py` 按独立本机签名证书锚核验通过：`com.kiyori`、`0.1.0 (1)`、arm64、
  Native 模式、80 个原生库、ELF 与 APK 16 KB 对齐及配套运行时均通过。
- 正式准备检查通过；文档检查 610 文件、0 问题；最终架构边界 `m03` 检查 `errors=[]`；
  `git diff --check` 通过。精确允许清单为 23 个 UTF-8 普通源文件，排除 APK、私密配置和 `work/`。
- 同步权威入口：`CONTEXT.md`、文件管理架构、产品 Shell 合同与 `files_and_workspaces.md` 用户指南。
  本轮不改 README、不改版本、不操作设备；Launcher、触摸视觉、硬件 Keystore 与 native 格式变体仍待现场验证。

## 2026-11-20 桌面首页与归档工作流

状态：实现、定向回归与完整 Debug APK 核验完成；设备验收保留 `verification_pending`。基线为干净
`main@7ac8794322bb7d905cf3f040038f6b14ab02e2c9`，用户已授权本轮提交推送。

### 任务契约与方案

- 目标：替换阅读器默认长按菜单为 AI 对话、浏览器、工具箱、文件管理、设置五个首页；
  点击归档像文件夹一样浏览；压缩/解压明确选择路径；提供设备加密密码箱与已有密码自动匹配。
- 范围：Android 原生 Shell、文件管理分类/双窗口、标准本地文件后端、密码存储及相关文档。
  不改变包名、版本、存储授权、原文件格式，不部署发布、不操作设备、不扩展远程存储写能力。
- 决策：复用原 ViewModel 与标准文件工具链。ZIP 使用已有 zip4j，7z 使用已有 Commons Compress
  并显式提供必需的 XZ 解码器；其他归档使用内置阅读已经打包的 libarchive 1.1.7。
  不调用旧 ArchiveUtil 的吞错/写失败说明文件逻辑，也不把不支持的格式静默交给另一后端。
- 交互：点击浏览只读层级；源目录、另一窗口、选择路径与实际目标同时可见。
  手机与本地 Linux 目标沿用现有路径适配器分别解析环境；嵌套包保留最外层输出位置，不默认写入预览缓存。
  分类列表也接入压缩与多选解压；跨目录压缩保留共同父目录下的相对层级，允许保留不同目录中的同名文件。
  解压分为直接放入目标目录和创建新文件夹；删除源文件默认关闭，完整发布后按原指纹移至回收站。
  压缩输出 ZIP，提供可选 AES-256 密码。密码箱入口位于左抽屉“工具”中回收站下方。
- 密码：名称、密码和文件名包含条件一起设备加密，密文位于 `noBackupFilesDir`；最多 100 项。
  手输密码不进入工具参数或历史，使用进程内一次性引用；不导出密钥、不自动清空解密失败记录。
- UI：沿用 Material 3 语义色、列表与表单组件，48dp 操作目标、可滚动正文、固定确认操作；
  密码默认遮挡、显示按钮有无障碍标签，敏感窗口禁止截图；加载、空列表、格式错误和错误密码可恢复。
- 风险：路径穿越、链接和特殊文件、重复/冲突条目、截断与 CRC、压缩炸弹、目标竞争、源变化、
  错误密码、提交或回移中断、密码箱读取/写入失败、快速关闭后旧任务发布结果。
- 安全发布：最多 100000 条、128 层、8 GiB；完整暂存校验后不覆盖发布。直接解压到已有目录
  先检查全部顶层同名，逐根提交失败尝试回移，未知或残留位置明确报告，不自动重试。
- 回滚：使用本轮提交的逆向提交；密码箱新增独立记录，无现有数据迁移，回滚代码不删除密码或文件。

### 阶段与验收

1. 导航与后端：五入口冷/热启动到首页，保留旧固定快捷方式；归档安全读取与输出路径闭合。
2. UI 与状态：只读目录/搜索/返回/内容副本、压缩解压目标选择、密码箱 CRUD/匹配/失败恢复。
3. 风险验证：真实 ZIP/AES、Unicode/空目录、穿越/截断、同名与发布回移故障注入、密码匹配和目录投影。
4. 交付：同步正式架构，定向测试、文档检查、正式准备检查、串行 Debug APK 与产物核对，
   精确允许清单提交推送并核对远端 ref。设备手势、视觉、Keystore、native 多格式与系统桌面限制单列待验。

### 2026-11-20 验证结果

- 激活项目 Android 工具链后，八套定向 `:app:testDebugUnitTest` 共 118 项全部通过，
  0 失败、0 错误、0 跳过；覆盖首页复位、文件分类/任务生命周期、归档投影、安全解压与回收站、密码箱。
  ZIP/AES 和带加密头的 7z 使用真实归档还原内容；密码箱使用实际 AES-GCM/JCE 验证密文、篡改与备份恢复，
  Android Keystore 硬件现场仍未验收。源冲突、目标竞争、发布失败与回移失败使用故障注入验证。
- 最终回归完成后串行执行 `:app:assembleDebug --no-daemon --console=plain`，
  `BUILD SUCCESSFUL`，332 tasks，19m53s；执行既有 C++/Rust 运行时构建与全部 APK 收尾任务。
- 实际 APK：`build/android/app/outputs/apk/debug/app-debug.apk`，684068600 bytes，
  SHA-256 `c5e0350ce049c41ef9eee0cef9f970054cb2d68407784bf15cd5418d49cbaf52`。
  `audit_android.py` 核验 `com.kiyori / 0.1.0 / 1`、单启动器、原生运行时、V2 签名、16 KB 对齐及配套 APK。
  主 APK 签名锚点来自 Gradle 实际配置的 Kiyori keystore 公共证书，
  `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`；
  默认 Android Debug keystore 的证书不同，不用产物自身反推可信锚点。
  另核验六个新增功能类、快捷图标资源及 `libarchive-jni.so` 实际入包。
- 正式准备、完整架构边界及差异检查通过；仅登记经审阅的依赖和根摘要，没有新增包级豁免。
  文档以本轮起点 SHA 检查；未改根 README，未新增文档文件。
- 未安装或操作设备、未发布附件。桌面显示数量与冷/热启动交互、触摸/系统栏/大字体、设备 Keystore、
  RAR/TAR/压缩流的 native 格式兼容，以及真实文件发布/回收保持 `verification_pending`。
  压缩输出为 ZIP；归档浏览只读，临时副本需先另存以保留修改；不支持的格式、编码、加密或分卷明确失败。

## 2026-10-09 图片切换闪烁与分类快捷页拉链

- 目标：左右切换保持已解码图片连续呈现；六类文件与下载、相机等快捷页直接复用文件管理器右侧拉链。
- 基线：干净 `main@689c19302590c7cb70ddc706dccdb4161ea43d1d`；用户授权本轮全部提交推送。
- 计划：修正适屏解码与透明合成、复用网格滚动状态 → 回归与文档 → 串行 Debug 构建 → 精确清单提交和远端核验。
- 范围：`OriginalImageView/Pager`、`ImageViewport`、分类网格、共享拉链与定向测试；不改文件内容、索引 owner、依赖或设备状态。回滚使用新提交。
- 实现：底图等待实际视口后按统一采样规则解码，不再固定 1024 像素再叠加细节；适屏不重复解码，进入页不重置，透明细节区域与底图互斥绘制，过期视口结果不发布。原拉链接受列表或网格状态，保持 48dp 双箭头、靠右、700ms 延迟/180ms 淡出和合并拖动请求。
- 风险与验收：透明 PNG/WebP、大小图片、连续翻页和缩放回退；网格、单列、文件夹混排、首尾拖动与筛选后位置。原图像素绘制和导航/偏好由定向回归验证，真实手势和 GPU 呈现保持 `verification_pending`。
- 验证：9 套件 63 项全部通过（0 失败/错误/跳过）；`testDebugUnitTest` 定向覆盖原图视图/采样、拉链几何、工具目录/偏好、设置导航/搜索和文档宿主。透明像素用真实 PNG 与 native Canvas 验证；Robolectric 区域 decoder 仅生成空 bitmap，不能代替设备解码。最终定向回归和 `:app:assembleDebug --no-daemon --console=plain` 串行成功，245 tasks、2m42s。工具箱同轮范围见[产品壳专项](../kiyori_product_shell/index.md#2026-10-09-工具箱默认分组与文档设置入口整理)。

- 产物：`build/android/app/outputs/apk/debug/app-debug.apk`，623,039,249 bytes，SHA-256 `48674af506d4dfc7175ae15311010e61fb6f100444af17115634eddfdc104733`。独立 `audit_android.py` 核验身份、运行时、V2 签名、ELF/ZIP 16 KB 对齐与辅助 APK；`com.kiyori / 0.1.0 / 1`。未安装或操作设备。
- 文档 570 文件零问题、正式准备与差异检查通过；架构本轮增量通过，完整检查仅保留基线已有 `ARCH041`（`KiyoriHistoryDrawerHost` 的 `KiyoriSemanticTone` 消费者快照遗漏）。只更新经审阅的 Shell 路由/迁移哈希、删除的导入及采样依赖，不放宽规则。
- 交付：本轮全部代码、测试与文档形成独立提交，提交后核验新鲜克隆、固定子模块及远端 `main`；真实 GPU 切图、连续触摸、网格/单列拖柄与大字体仍为 `verification_pending`。

## 2026-10-09 图片查看器主题与连续翻页补充

状态：实现、定向测试与完整 Debug 验证完成；设备 `verification_pending`。基线 `main@cb2cc8a6addad115c10242a681bc9283dd0d1fe9`，起点干净，沿用本任务提交推送授权。

- 目标：工具栏跟随日夜主题、时间右侧显示大小、双图拼接拖动翻页、所有图片默认等比占满屏幕一边、复用长按文件的四行完整更多抽屉。
- 方案：复用分类主题与 `FileContextMenu`；三个原图视口只保留当前和相邻两张，平移坐标连续，松手后完成或退回当前页；放大和多指手势由图片视口独占。
- 范围：图库、原图视口/翻页容器、来源导航回调及相关测试/文档；不改图片文件、文件索引、Flutter、依赖或设备状态。
- 风险：缩放与翻页争抢、边界回弹、相邻图片资源释放、切图元数据、嵌套菜单和来源导航；使用几何与 Android 视图事件测试、完整 Debug 与 APK 核验。设备主题、画质、触摸和 TalkBack 仍单列验收。
- 阶段：主题/元数据与共享抽屉 → 相邻视口及手势 → 定向回归和 Debug → 精确提交推送。回滚使用本轮独立提交，不涉及存储迁移。
- 验证：`ImageViewportTest` 5 项与 `OriginalImagePagerTest` 3 项通过；后者实际派发 Android 视图触摸事件，覆盖双图边界衔接、纵向/禁用手势与进入页复用/远端页释放。两个 M-05A1 架构契约测试通过。
- 激活 Android 工具链后串行执行 `:app:testDebugUnitTest --tests 'com.kiyori.feature.files.ImageViewportTest' --tests 'com.kiyori.feature.files.OriginalImagePagerTest' :app:assembleDebug --no-daemon --console=plain`，最终 245 tasks 成功；文档 570 文件零问题、正式准备与差异检查通过。
- 精确登记四条图库依赖并移除旧 MIME helper 依赖；补齐上次设置页 `LocalKiyoriSettingsColors` 消费者及正向夹具。最终全量架构检查仅剩原有 `ARCH041`（`KiyoriHistoryDrawerHost` 的 `KiyoriSemanticTone`），不放宽规则或修改无关快照。
- 实际 APK 的身份、运行时、V2 签名、16 KB ZIP 对齐与配套 APK 审计通过；包路径仍为 `build/android/app/outputs/apk/debug/app-debug.apk`。未安装或操作设备；真实主题、连续滑动/多指触控、原图画质及 TalkBack 待设备验收。
  本轮最终包 623,039,249 bytes，SHA-256 `73dc14eda9fb20d4d330481613ac6a378b587ade5bc1eb71f431dc6523b57780`。

## 2026-10-09 小文件过滤与原图图库

状态：实现、自动回归和完整 Debug APK 验证完成；设备 `verification_pending`。
基线 `main@501200cc6133627a8f50205653edfdf835b53643`，起点干净，本轮授权提交推送。

- 目标：“设置 → 文件管理器”提供默认开启的“过滤小文件”，图片和文档分类隐藏小于 30 × 1024 字节的文件；
  原图图库提供返回、文件名、修改时间、位置、单击沉浸、双指缩放、双击原图和当前列表滑动浏览。
- 复用：偏好与分类索引只有原 owner；操作底栏复用长按态五格组件，分享、复制、移动、删除、更多委派原安全文件引擎。
- 本轮补充要求：过滤开关归属“设置 → 文件管理器 → 过滤与隐藏”，已移除设置首页入口；
  设置页从九组整理为八组，常用显示/过滤前置，目录与工作区合并，长路径独占整行，清理与重置留在末尾。
- 非目标：不修改其他媒体、Flutter、文件本体和扫描范围，不安装设备或发布附件。
- 阶段：偏好及分类投影 → 原图区域解码与手势 → 图库操作与文件变动 → 定向测试、串行 Debug、提交推送。
- 风险：EXIF 方向、区域解码生命周期、大图内存、弹窗层级、边缘切图与修改后过期文件；以行为测试及构建验证，设备交互保持 `verification_pending`。
- 回滚：本轮独立提交可逆向撤销；新增偏好字段有默认值，不更改原文件和持久化身份。
- 实现：分类投影即时过滤且不丢失全索引；图库直接复用五格底栏与原来源操作，来源页暂停重复弹窗。
  静态图片区域解码、八向 EXIF、原像素缩放、动画图片、切图取消、显式错误和修改后身份更新已接线。
- 2026-10-09 验证：激活项目 Android 工具链后执行 `:app:testDebugUnitTest --tests 'com.kiyori.feature.files.*' --tests 'com.kiyori.data.preferences.FileManagerPreferencesTest' :app:assembleDebug --no-daemon --console=plain`；29 套件、282 项，零失败/错误/跳过，245 tasks，构建成功。
  首次未激活环境导致 JDK 27 检测失败；使用项目 `activate.ps1` 解决。旧微小测试夹具显式关闭新增过滤，边界由新套件单独验证。
- 设置入口及排版修订后执行 `:app:testDebugUnitTest --tests 'com.kiyori.app.ai.shell.KiyoriSettingsPagesTest' --tests 'com.kiyori.data.preferences.FileManagerPreferencesTest' :app:assembleDebug --no-daemon --console=plain`；2 套件、37 项，零失败/错误/跳过，最终 Debug 构建成功（245 tasks）。
- `check_formal_readiness.py --repository . --require-main`、文档检查（570 文件、零问题）与 `git diff --check` 通过。
  全量架构检查仅剩起点已有的 `ARCH041`：`KiyoriHistoryDrawerHost` 的 `KiyoriSemanticTone` 导入未登记；
  已用基线 Git 对象核实，本轮不修改无关快照。图库新增的七条依赖与删除旧预览依赖逐条审阅，同步精确依赖清单，未放宽检查规则。
- 最终设置修订 APK：`build/android/app/outputs/apk/debug/app-debug.apk`，native 模式，623,039,249 bytes；SHA-256
  `3601b29e8f9e476ed67aa16ae1f01dae678da5bc1bb8af19e6d1b228a582ea64`。
  正式 APK 审计通过：`com.kiyori / 0.1.0 / 1`、arm64、原生运行时完整、单启动器、V2 签名、16 KB ZIP 对齐及配套 APK 与源码资产一致；签名锚点来自本机 Debug keystore 公共证书。
- 待现场验证：实机八向照片/长图/动态图片画质、快速切图与缩放内存、刘海及横屏系统栏、触控与 TalkBack、真实复制/移动/回收/改名。
  未安装或操作设备，不声明设备或远端 CI 通过；本轮不发布附件。

## 2026-09-19 快捷计数、媒体缩略图与工具箱配色

状态：实现与本地验证完成，设备 `verification_pending`。基线 `main@d04452bb59366a3b30296a6e5f52ade9e5f85c32`，起点干净，沿用提交推送授权。

- 目标：快捷入口副标题显示该范围真实文件项数；压缩包与文件夹分色；图片用缩略图、视频用首帧，保持原正方形图标尺寸和行高；工具箱七项颜色各异。
- 方案：计数消费同一内部存储索引，后台按父目录累计并对多根去重；公共文件缩略组件复用唯一 Coil loader，视频使用 Android 解码器的时间 0，限并发并释放资源；不新增依赖或扫描后端。
- 影响：首页、公共文件徽标、双栏/分类/搜索缩略入口、文件夹识别与工具箱动作色。保留选择、目录定位及底栏第四项原效果。
- 验证：计数边界与刷新、缓存身份与缩放策略、实际动作配色回归；相关源码合同、Debug 构建和 APK 核验；真实解码、触摸及视觉保持设备待验。
- 边界与回滚：读取失败或缺少目录配置不伪造 0；不可读取的媒体明确呈现预览失败。只预览有本地路径的文件，不新增网络下载或远程文件缓存；以本轮提交逆向回滚。
- 实际验证：六套件共 40 项，0 失败/错误/跳过，覆盖 ThumbnailPolicy、ShortcutScope、CategoryIndex、FileKind、SourceContract、BrowserMenuColorPolicy；七个实际工具箱入口浅深图标及容器颜色均不重复。完整架构检查与正式准备检查通过。
- 最终构建：定向 `:app:testDebugUnitTest` 与 `:app:assembleDebug --no-daemon --console=plain` 成功；修正透明图片透出占位图后，再串行执行 `:app:assembleDebug --no-daemon --console=plain` 成功。文档检查以本轮基线执行，537 文件、0 问题。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-19 21:53:12（Asia/Shanghai），583,685,083 bytes；SHA-256 `82D738F115F1228B28289BC08198A64256963EDAAE84E539C5EAB89C688C5DF2`。单签名 V2 与 16 KB zipalign 验证通过；`com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36、compileSdk 37、arm64-v8a。
- 待设备验收：不同编码视频首帧、旋转视频、透明图片、快速滚动/取消、无读取权限媒体、实际目录计数刷新及浅深配色。未安装或操作设备，没有远端 CI 成功声明。

## 2026-09-19 快捷访问目录与应用文件浏览

状态：实现与本地验证完成，设备 `verification_pending`。基线 `main@90eae05b70a343a3f515bd8acda04c4fe488c5bb`，起点干净，沿用本任务提交推送授权。

- 目标：快捷访问复用分类页，提供“全部文件 / 文件夹”，按关联目录递归聚合所有格式；应用入口不再启动应用。
- 方案：同一分类索引增加目录记录，按入口根目录投影；偏好、选择、搜索与滚动按入口隔离，文件操作仍由原 ViewModel 校验范围并执行。
- 应用目录：读取可访问的应用专属目录及 MediaStore 的应用归属路径，添加前确认并允许补充；旧应用入口首次打开时补充目录。无法读取的私有目录不声称已索引。
- 图标：应用使用 PackageManager 真实图标；预置下载、相机、截屏、文档尝试系统对应应用，无可用应用时使用语义图标。
- 阶段：范围与数据契约 → 分类页/导航复用 → 应用目录与图标 → 定向回归、Debug、文档、精确提交推送。
- 风险与验证：路径边界、重叠根去重、空文件夹、旧偏好兼容、入口间选择隔离、返回来源及权限受限；设备视觉、真实应用目录和触摸保持待验。
- 非目标与回滚：不新增文件后端、依赖或全盘扫描，不改存储协议，不操作设备；以本轮提交逆向回滚，新增偏好字段保持向后兼容默认值。
- 实现：快捷入口直接挂载原分类页面和文件管理会话，列表/网格、长按菜单与目录定位同源；`files:` / `quick-files:` 保留首页/管理页返回来源。原入口启动 Intent 已移除。
- 边界修复：范围按路径段匹配，合并重叠根；单根面包屑不能越界，多根中的空根目录仍可进入；原分类不显示无对应文件的空目录。刷新或索引失败时禁用旧结果批量入口。
- 定向验证：六套件共 63 项，0 失败/错误/跳过，覆盖路径逃逸与相似前缀、混合文件操作越界拒绝、目录/应用旧配置、六类分类、选择/滚动隔离、空目录、返回与恢复。首轮两个失败来自夹具默认隐藏策略与无关根顺序假设，按实际偏好契约修正后通过。
- 最终命令：`./gradlew.bat :app:testDebugUnitTest`（定向 FileManagerShortcutScopeTest、FileManagerCategoryIndexTest、FileManagerCategoryActionsTest、FileManagerCategoriesTest、FileManagerHomeLayoutTest、KiyoriFileHomeNavigationTest）与 `:app:assembleDebug --no-daemon --console=plain` 串行同进程成功，245 tasks。
- `check_architecture_boundaries.py --repository . --require-main` 与 `check_formal_readiness.py --repository . --require-main` 通过；`check_documentation.py --repository . --base 90eae05b70a343a3f515bd8acda04c4fe488c5bb`：537 文件、0 问题。Shell 状态两处恢复/返回分支经审阅后同步哈希；Manifest 和权限保持不变。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-19 21:21:58（Asia/Shanghai），583,685,083 bytes；SHA-256 `679C72EB41090DF182A158263860857106E80FBACDB319BB4370BC67535445F9`。单签名 V2 与 16 KB zipalign 验证通过；`com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36、compileSdk 37、arm64-v8a。
- 待设备验收：真实系统应用图标、MediaStore 应用归属与系统限制、添加/编辑多目录、全部文件/文件夹切换、长按与实际文件操作、设置/浏览器及实际目录返回。没有设备操作或远端 CI 成功声明。

## 2026-09-19 文件管理视觉与交互补充修正

状态：实现、源码核验与 Debug 验证完成；设备 `verification_pending`。基线 `main@eb2bca39e1d8456ef8cebeb0e0f5bfbf7d9ea28b`，起点干净；沿用本任务提交推送授权。

- 用户修正：软件底栏第四个图标恢复原黑色线条、选中填充及动画；其余文件夹按用户上传的 Windows 文件夹参考图取色。
- 取色证据：参考 PNG 为 257×232；排除白背景后，主体最常见 RGB 为 `(255, 218, 114)`，采用 `#FFDA72`，浅深主题均保持原色，不再加深成褐色。
- 实现：只撤销底栏图标绘制的两处分支，保留已验证的搜索菜单导航接线；文件夹共用颜色及桌面快捷方式资源同步，文件夹黄色不覆盖底栏显式 tint。
- 网格最终修正：目录按钮取消常驻白色圆底，放在图片/缩略图内部右下角，图标再向右/下各偏移 6 dp，48 dp 命中区保持透明且位于缩略图内；文件名保持完整宽度。用户明确纠正了此前放到整项角落并为按钮压缩文字的误解，相关留位实现已撤销，选择态仍隐藏目录按钮。
- 菜单配色补充：完整操作抽屉显式保留动作身份色，不再被文件夹参考黄色覆盖；15 个操作加关闭/收起/设置共 18 个入口在浅深主题均使用不同颜色，移动紫色、压缩靛蓝、加工作区琥珀金。目录和文件条目继续使用参考黄色。
- 搜索顶栏补充：描边与刷新使用中性黑色前景（深色主题跟随前景），搜索和文档工作台第三行四个工具关闭常驻选中底色，保留按压反馈及无障碍选中语义；分类同源的选择顶栏全选/取消采用 `#FFDA72`。
- 测试契约：此前新增的“浅色图标必须达到 3:1”断言服务于已被用户否定的加深方案，因此删除该测试；参考图颜色是当前视觉依据。已有功能与导航验证保持有效。
- 验证计划：精确差异核验底栏绘制与 `14cb3e78` 基线一致，检查统一色值；串行 Debug 构建、APK 核验、文档及候选提交检查，单独提交推送。真实视觉仍由设备验收确认。
- 实际结果：底栏绘制函数与 `14cb3e78` 逐段一致，已无文件夹颜色分支；文档检查 537 文件、0 问题；菜单专项与构建命令 `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuColorPolicyTest' :app:assembleDebug --no-daemon --console=plain` 成功，245 tasks。最新图片内部定位修正后，串行执行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，239 tasks。
- 菜单颜色专项 5 项测试全部通过；另对完整文件菜单 18 个实际入口核对浅深图标与容器颜色均不重复。没有降低原菜单配色对比度或唯一性断言。
- 最终修正版 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-19 20:40:25（Asia/Shanghai），583,685,083 bytes；SHA-256 `C87A54E02A0D3CAC60A32B3E2BB05992827EDC069680614CE6D5AD8CA74B1312`。
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36、compileSdk 37、arm64-v8a；单签名 V2 与 16 KB zipalign 验证通过。本次修正保持原文件操作和导航逻辑，不重复已通过的后端功能测试。

## 2026-09-19 搜索摘要与文件夹图标配色完善

状态：实现、定向测试与 Debug APK 验证完成；设备 `verification_pending`。基线 `main@14cb3e78ebf1ccbb5720f95b84a67f312e3dd69f`，起点干净；用户授权本轮提交推送。

- 目标：搜索摘要改为无图标、无点击、无抽屉的纯文字；搜索与文档工具栏四项分色；六类文件条目增加实际目录入口；统一应用内文件夹图形的金黄色。
- 方案：复用原目录定位及返回栈；列表与网格共用条目组件，选择模式隐藏目录入口；通过公共绘制适配统一静态与动态图标，保留禁用透明度及非文件夹配色。
- 影响：搜索、文档工具栏、分类条目、共享徽标、工作区/书签/记忆/设置/插件中的文件夹绘制入口和底栏资源；不改变文件索引、存储协议、稳定 ID 色板或后端。
- 阶段：调用链与全部文件夹图标检索 → 实现摘要/导航/配色 → 审阅动态消费者与错误路径 → 相关验证和串行 Debug 构建 → 精确提交审计、新鲜克隆、推送 ref 核验。
- 风险与验收：浅深背景的图标对比度、禁用与选择态、网格嵌套点击、分类定位返回、刷新期间旧条目；设备上的大小字号、触摸和实际路径跳转保持待验。构建与自动检查不替代设备验收。
- 回滚与边界：可逆向本轮提交；不增加依赖，不操作设备，不发布。当前请求替代下方历史记录中的搜索状态抽屉方案。
- 补充需求：搜索“更多”直接复用分类 `FileContextMenu`，完整接入跨类型操作、打开方式、原工具箱/任务抽屉和 Shell 导航；移除原搜索专用纵向菜单。
- 反向检查：首轮颜色对比度测试发现浅色图标在浅黄徽标底色仅 2.86:1；已将浅色调整为 `#AD800F`，保留深色 `#F6C85F`，重新验证正文表面和徽标背景。
- 定向验证：文件管理 22 套件、搜索选择、Shell 文件导航、文档源码合同、文件夹对比度合计 26 套件、253 项，0 失败/错误/跳过；新增浏览器返回搜索断言通过。
- 架构审阅：搜索工具箱新增 AI/浏览器导航的四行 Shell 接线触发 ARCH024；审阅真实差异后仅更新对应规范化源码哈希，不改变检查逻辑。
- 最终完整 `check_architecture_boundaries.py --repository . --require-main` 与 `check_formal_readiness.py --repository . --require-main`：PASS；`check_documentation.py --repository . --base 14cb3e78ebf1ccbb5720f95b84a67f312e3dd69f`：537 文件、0 问题。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，239 tasks；单 Launcher、脚本代理和播放器打包验证通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-19 20:14:09（Asia/Shanghai），583,685,083 bytes；SHA-256 `2794B9A69FDEFE131CE367A053252551AD11448376F213F41BFD09A3B7042ABD`。
  `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36、compileSdk 37、arm64-v8a；单签名 V2 验证和 16 KB zipalign 检查通过。无设备操作、发行发布或远端 CI 成功声明。

### 本轮设备验收队列

1. 搜索数量与格式摘要没有信息图标，点击/长按不产生抽屉；三行顶栏及大字号、键盘布局无挤压。
2. 搜索和文档工作台的选择蓝、筛选橙、排序青、视图紫可区分；浅深主题中文件夹为同一金黄色系，选中与禁用状态可识别。
3. 图片、视频、音频、文档、安装包、压缩包的列表和网格按钮进入实际父目录，返回恢复原分类；长按进入选择后不显示目录按钮。
4. 搜索长按后的“更多”与分类页五列菜单、底行与退场动画一致；单选/多选/全不选及混合类型的复制、移动、改名、分享、属性和 ZIP 解压按原确认流程执行。
5. 打开方式、隐藏文件、任务、设置、浏览器往返没有残留弹窗；刷新与读取失败时旧文件条目不可操作。真实文件操作与系统权限继续按设备范围单独验收。

## 2026-09-19 全屏搜索三行顶栏与选择交互

状态：实现、定向测试与 Debug APK 验证完成；设备 `verification_pending`。基线 `main@0b585fa82238f6d025038c14feaff41a1c18b625`，起点干净；用户授权本轮提交推送。

- 目标：浏览顶栏固定三行：返回/输入框/刷新；横滑类型标签；数量与格式摘要/选择/筛选/排序/视图。取消原顶栏下方位置与不可读提示行。
- 参考：第三行复用文档工作台 `DocumentLibraryScreen` 的 `KiyoriToolbarAction`、语义色与排列；长按复用分类页选择顶栏、条目选中标记及分享/复制/移动/删除/更多底栏。
- 状态：同一索引派生列表与四列网格，搜索条件改变清空选择和滚动；排序保留有效选择；刷新与异步重算不可对过期子集执行操作；读取异常通过统计入口详情和空态保留可见。
- 操作：复制、移动、单项/批量改名显式使用全索引范围，默认分类校验保持不变；目标选择、确认、冲突、进度、回收和内容打开继续委托原引擎。
- 阶段：核对引用页面及调用链 → 三行顶栏与公共选择组件 → 状态/操作边界回归 → 定向测试与串行 Debug 构建 → 精确提交审计、候选克隆、推送 ref 核验。
- 验收：定向覆盖跨类型操作、同名不同目录、过期整组拒绝、选择/格式摘要；文档与正式准备检查；实际 APK 元数据/签名。浅深色、横屏、大字号、键盘、触摸和真实文件操作保持设备 `verification_pending`。
- 非目标与回滚：不增加依赖或索引所有者，不改存储协议，不操作设备、不发布；以交付提交的逆向变更回滚。

### 交付结果与验证证据

- 已落实三行浏览顶栏、扫描状态详情、列表/四列切换、分类同源的选择首行/底栏/条目标记；移除原常驻位置与不可读提示。
- 更多操作闭合反选、改名、属性、打开、所在目录和传输进度；跨类型复制/移动与改名显式核验全索引，默认分类校验保持不变。
- 反向审查修复：回收站/目标目录跳转先收起原结果窗口；选择模式与集合重建时同时归零，不将大量全选路径写入 Bundle；
  刷新期间旧结果不可操作，筛选/关键词/类型改变清空选择，同名不同目录继续使用完整相对身份。
- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*' --tests 'com.ai.assistance.operit.ui.main.shell.KiyoriFileSearchSelectionTest' --tests 'com.kiyori.app.shell.KiyoriFileHomeNavigationTest' --no-daemon --console=plain`：
  24 个套件，246 项，0 失败/错误/跳过；新增混合类型传输、单项/批量改名、过期整组拒绝、同名路径与格式摘要回归。
- `.venv/Scripts/python.exe -B -m unittest ci.test.test_architecture_boundaries`：114 项通过。
  首轮完整检查发现新增语义色消费者未登记（ARCH041），审阅真实 import 后精确登记并同步数量/夹具，不放宽规则。
- `check_formal_readiness.py --repository . --require-main`：PASS；`check_documentation.py --repository . --base 0b585fa82238f6d025038c14feaff41a1c18b625`：
  537 个文件、0 问题。最终完整 `check_architecture_boundaries.py --repository . --require-main`：PASS。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL；最终源码的单 Launcher、脚本代理与播放器运行时打包检查通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-19 19:26:04（Asia/Shanghai），586,243,594 bytes；
  SHA-256 `D154007E50FEC3C39EF3F1080D8E37257ADE67274F4F13FC28C5394EA7F28647`；
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36、compileSdk 37、arm64-v8a，单 Android Debug V2 signer；
  `apksigner verify --verbose --print-certs` 与 `zipalign -c -P 16 4` 通过。
- 精确范围 13 个文件，未改子模块、依赖或发布状态；工作日志、日记和 APK 不进入提交。
  候选提交新鲜克隆与远端 ref 由 Git 交付阶段核验，不将本地检查视为远端 CI 或设备验收。
- 设备验收：三行几何、浅深色/横屏/大字号/键盘、长按触觉与底栏、大量文件性能、真实权限/刷新、分享/复制/移动/改名/回收和设置返回，均为 `verification_pending`。

## 2026-09-19 首页统计、拖拽排序与搜索精修

状态：实现与本地自动验证完成，设备 `verification_pending`。基线 `main@ba9fc366d62d8cd946507972ba401550e1d1d6f8`，起点干净，用户授权提交推送。

- 目标：内部存储同行右侧显示真实可用/总量，回收站同行显示文件夹/文件数量；三个分组的“全部”页支持长按拖拽、边缘自动滚动及持久排序。
- 搜索：对照当前浏览器 `WebSessionBrowserSearchScreen` 的紧凑描边输入框，以及 `FileManagerCategoryScreen` 的白色背景、语义图标和列表密度；保留名称/路径搜索、类型、排序、筛选、多选与真实文件操作。
- 数据与边界：容量读取共享卷，回收数量由原 ViewModel 的回收列表投影计算，不另建回收后端；加载/失败不伪装为零。返回首页、前台恢复及文件写入完成后更新。
- 交互风险：拖拽按稳定 ID 操作，松手一次保存，保留开关/隐藏及菜单排序；搜索过滤或索引变化时拒绝过期选择，键盘、返回及模态行为保持唯一所有者。
- 阶段：数据与排序模型 → 首页及管理页接线 → 紧凑搜索与反向审查 → 风险相关 JVM 测试、文档/正式准备、串行 Debug 构建 → 精确提交审计、候选克隆、推送核验。
- 非目标：不新增依赖、索引或文件后端，不改工作区路径，不安装/操作设备；真机手势、键盘、状态栏、字号验收保持 `verification_pending`。回滚以本轮提交为单位，不变更真实文件或回收记录。

### 交付结果与验证证据

- 内部存储靠右箭头显示真实容量，十进制 GB 保留最多两位小数；回收站显示顶层文件夹/文件数量，损坏、不可读或加载状态不显示虚假零值。
- 分组长按拖拽复用既有 Reorderable 组件，含拖动高亮、触觉反馈、边缘滚动、稳定 ID 排序和松手一次保存；原显示开关及菜单排序保留。
- 搜索使用分类页白色/深色主题，背景延伸至系统栏；描边输入区稳定 48 dp，类型/工具/统计行紧凑，结果使用 36 dp 语义图标、bodyMedium 文件名与 labelSmall 元信息。
- 反向审查：查询代际未就绪禁用批量动作；已选身份失效清除整组并提示；有效排序保留选择。缩略图不强制解包可空路径；回收摘要测试确认左右窗格状态不变。
- `:app:testDebugUnitTest` 定向运行 `FileManagerHomeLayoutTest`、`KiyoriFileStorageTest`、`KiyoriFileSearchSelectionTest`、`FileManagerRecyclePaneTest`、`FileManagerCategoryActionsTest`、`FileManagerCategoryIndexTest`、`KiyoriFileHomeNavigationTest`、`KiyoriFileManagerSettingsNavigationTest`：8 个套件、68 项，0 失败/错误/跳过。
- `check_documentation.py --repository . --base ba9fc366d62d8cd946507972ba401550e1d1d6f8`：537 个文件、0 问题；`check_formal_readiness.py --repository . --require-main` 与 `check_architecture_boundaries.py --repository . --require-main` 均 PASS。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL；APK 生成于 2026-09-19 17:49:28（Asia/Shanghai），586,205,751 bytes，`com.kiyori / 45 / 0.1.0`，targetSdk 36、compileSdk 37。
  SHA-256 `F986721A67FAD42F256DCD179E3B025A4BB7A36C6F3A9903C4D8D238CDAEC069`；单 Android Debug V2 signer 与 `zipalign -c -P 16 4` 均通过。
- 精确范围 14 个文件，无依赖/子模块变更；候选克隆、文档链接与远端 ref 在 Git 交付阶段核验。设备拖拽/边缘滚动、白色搜索/状态栏、键盘、大字号与真实文件操作仍待现场验收。

## 2026-09-19 首页紧凑布局与双工作区修订

状态：实现与本地自动验证完成，设备 `verification_pending`。基线 `main@ad4f22eb9de1c07a24e2ae0be1001573ec253ba4`，起点干净；用户授权提交推送。

- 目标：三组标题和“全部”移入卡片；文件类型、快捷访问恢复原版四列网格几何；存储位置改成五个逐行入口，同时显示 Android/Linux 工作区。
- 管理页：统一紧凑单行列表，保留显示开关、打开及排序；更多菜单容纳移动和自定义入口编辑/移除。顶栏表面覆盖状态栏，正文单独保留安全区。
- 兼容：原 `WORKSPACE` 布局身份迁移到此前选中的环境，新增另一工作区；旧侧栏可见性只在无首页布局时迁移。路径和文件会话保持原所有者。
- 实施顺序：存储身份与迁移 → 卡片和管理页布局 → 文档与反向审查 → 定向测试和串行 Debug 构建 → 精确清单审计、候选克隆与 main 推送。
- 风险与回滚：重点验证双环境导航、旧隐藏/排序、重复迁移以及窄屏/大字号；回滚以本轮提交为单位，不移动目录或重置偏好。
- 非目标：不修改文件后端、搜索语义或依赖，不安装/操作设备。状态栏实机效果、触控、大字号现场验收保持 `verification_pending`。
- 验证计划：存储/偏好/导航 JVM 测试，文档和正式准备检查，`./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，APK 身份/签名/对齐及远端 ref。

### 修订结果与本地证据

- 标题行已置于卡片内部，沿用工具箱标记与标题层级。网格恢复 36/16 dp 徽标与图标、5 dp 图文距、8 dp 行距、6 dp 列距、单行半粗名称；卡片间距收为 10 dp。
- 存储五项逐行，行高至少 48 dp；两个工作区分别消费原有路径和明确环境。旧 `WORKSPACE` 隐藏/排序仅迁移至原先选中的环境，重复执行不改变新配置。
- 管理页顶栏至少 48 dp、条目至少 56 dp，去除每项第二操作行；更多菜单保留排序与自建入口编辑/移除。顶栏背景覆盖顶部安全区，左右避让刘海，开关与按钮保留触控尺寸。
- 修复网格重排复用应用图标状态的问题；图标状态按目标重建。不同分组的临时菜单/弹窗状态隔离；首页保留底栏避让，不压缩可点击安全区。
- 最终定向 `:app:testDebugUnitTest`：`KiyoriFileStorageTest`、`FileManagerHomeLayoutTest`、`FileManagerPreferencesTest`、`KiyoriSettingsPagesTest`、`KiyoriFileHomeNavigationTest`、`KiyoriFileManagerSettingsNavigationTest`，6 个套件、58 项，0 失败/错误/跳过。
- `check_documentation.py --repository . --base ad4f22eb9de1c07a24e2ae0be1001573ec253ba4`：537 个文件、0 问题；`check_formal_readiness.py --repository . --require-main` 与 `check_architecture_boundaries.py --repository . --require-main` 均 PASS。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL；APK 生成于 2026-09-19 17:17:48（Asia/Shanghai），586,192,658 bytes，`com.kiyori / 45 / 0.1.0`，targetSdk 36、compileSdk 37。
  SHA-256 `DBF396734A257161D754E5918BDE032DF3F0216E7560B6A0CDE6076CC070B98A`；单 Android Debug V2 signer 与 `zipalign -c -P 16 4` 均通过。
- 本轮范围 9 个文件，权威说明同步到文件管理架构契约与文件/工作区用户指南；未修改子模块。候选提交新鲜克隆与远端 ref 在 Git 交付阶段核验；真机状态栏、横屏/大字号、触摸和 Linux 环境打开保留 `verification_pending`。

## 2026-09-19 首页、全屏搜索与快捷访问

状态：实现与本地自动验证完成，设备 `verification_pending`。基线 `main@00f1e2d5080e65f5883c05c7c54d97e3f9695f13`，起点工作区干净；用户授权本轮完整提交推送。

- 目标：首页复用工具箱固定标题组件与主题，右侧搜索和文件管理器设置；三个四列卡片依次为文件类型、快捷访问、存储位置。
- 分组：三个“全部”进入独立管理页面；显示与顺序持久化，前两组最多八个首页入口；隐藏只影响入口，不删除文件或卸载应用。
- 快捷访问：移除虚假应用数量和无效占位；内置常用目录，用户添加已安装应用或绝对目录，支持重命名、移除、显示和排序；不可用目标显式报错。
- 搜索：参考本轮截图的搜索框/取消、横向类型标签、排序/筛选、数量与列表；复用现有索引和内容引擎，后台取消过时计算，区分加载、空结果、权限和部分扫描。
- 所有权：Shell 持有首页子页呈现和底栏；FileManagerPreferences 保存布局；原 ViewModel 继续持有索引、打开和操作，不新建扫描引擎或偏好库。
- 非目标：不复制截图背景人物，不新增全文内容扫描，不更换文件后端，不安装或操作设备；触摸、软键盘、应用启动和权限现场验收保持 `verification_pending`。
- 风险与回滚：验证设置返回、索引范围扩大、旧偏好兼容及后台 Back；新字段可缺省解码，保留现有持久键；需要回滚时逆向本轮提交。
- 阶段：先实现首页与管理页，再完成搜索和调用链审查，最后运行相关 JVM 测试、文档检查与串行 Debug 构建，审计提交树、候选克隆和远端 ref。

### 已交付与反向审查

- 首页复用工具箱标题和主题，三个四列卡片、三组全屏管理、真实目录/应用入口与八项首页上限已接通。
- 搜索包含截图中的输入/取消、类型标签、排序/筛选、统计及文件列表；补齐名称高亮、缩略图、所在目录、选择、分享、删除和既有打开链。
- 同一扫描增加未归类普通文件，六类计数仍严格排除源码；显式跨类调用不放宽分类页保护，过期混合选择整体拒绝。
- 文件首页齿轮与搜索权限入口使用来源保持的设置会话；文档模态可见撤销后台搜索事件处理；筛选时间边界与滚动可恢复。
- 旧存储显示规则一次迁移到首页布局；设置覆盖首页不产生 Activity 恢复事件，返回时显式核对隐藏策略，避免统计残留旧范围。
- 删除旧占位 UI 和失效显示修改函数；真实文件引擎、侧栏、工作区、回收站、文档和播放器所有权保持不变。

### 2026-09-19 本地验证证据

- `:app:testDebugUnitTest --no-daemon --console=plain` 定向运行文件管理器、`FileManager*` 偏好、`KiyoriFile*` 导航、
  `KiyoriShellStateTest`、`KiyoriSettingsPagesTest`、`KiyoriFileStorageTest`：30 个套件，383 项，0 失败、0 错误、0 跳过。
- `.venv/Scripts/python.exe -B -m unittest ci.test.test_architecture_boundaries`：114 项通过；
  完整 `check_architecture_boundaries.py --repository . --require-main` 与最终 Shell 接线/精确哈希检查通过。
- `check_formal_readiness.py --repository . --require-main`：PASS。
  `check_documentation.py --repository . --write-catalogs` 与本轮起点 `--base` 检查：537 个文件、0 问题，目录无额外差异。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：最终 BUILD SUCCESSFUL，单 Launcher、脚本代理和播放器打包检查通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-19 16:44:16（Asia/Shanghai），586,183,606 bytes；
  SHA-256 `45BA46A512B4B19F305B23EA8AD6F7750816F0B083AF969C501318A6D0DC8586`；
  `com.kiyori / 45 / 0.1.0`，targetSdk 36、compileSdk 37；Android Debug V2 单 signer 验证和 `zipalign -c -P 16 4` 通过。
- 精确交付清单共 32 个文件；无子模块修改、凭据、私密配置、APK 或 `work/` 日志进入暂存。
  候选提交的新鲜克隆与远端 ref 由 Git 交付阶段核验，不把本地构建记作远端 CI 通过。
- 未安装或操作设备；浅深色、横屏、大字号、软键盘、权限变化、真实应用启动、系统分享/解压与大量文件性能仍需现场验收。


## 2026-09-17 六类文件页面统一

状态：实现、自动检查与 Debug APK 验证完成；设备 `verification_pending`。以任务起点 `5270ee046dfe54d43953acae2a8c7792fa8ec3cf` 的工作区图片页为标准，
保留并共同审查已有图片页、抽屉和选择操作改动。用户已授权最终全部提交推送到 `main`。

### 目标、边界与方案

- 目标：依次接通视频、音频、文档、安装包、压缩包，六类共用图片页布局、浏览、选择、操作和返回规则。
- 非目标：不改快捷访问占位项、不新增存储后端/播放器/安装器、不改变协议、不安装或操作设备。
- 所有权：Shell 保存分类路由；同一个 FileManagerViewModel 持有一次可取消扫描及六类独立浏览状态。
  首页统计和页面列表消费同一快照，不每类各扫一遍内部存储。
- 分类：文档包括 PDF、办公文档、表格、演示和已有文本类型；源码不自动纳入文档；
  安装包包含 APK/APKS/XAPK/AAB，显示不代表系统可以安装所有容器；压缩格式遵循已有文件分类策略。
- 界面：统一顶栏、全部/文件夹、路径、搜索/筛选/排序抽屉、四列/列表、长按选择、五项操作栏与工具箱；
  分类使用对应标题、格式选项、图标和打开动作。图片与视频默认网格，其余默认列表，各类偏好独立保存。
- 数据完整性：相对完整路径作为身份，跨目录同名不合并；操作重新核对当前分类索引；
  复制/移动/删除/改名/分享沿用原引擎与会话写锁，压缩包解压沿用检查和确认，不新增任意路径执行入口。
- 生命周期：隐藏策略或权限变化使旧快照失效；扫描取消和扫描期间写入须能再次加载；
  分类切换不会串选择、搜索或滚动，设置往返、最小化和打开实际目录维持原返回语义。
- 错误：扫描失败、空范围和过滤无结果分别显示；安装与外部打开失败沿用可见错误；
  文件夹操作只选择当前分类后代，不误操作其他类型。
- 风险与回滚：关注跨目录操作、扫描代际、索引一致性、旧偏好与 Shell 保存状态；
  保留现有持久键，回滚通过本次交付提交的逆向变更，不覆盖起点用户工作。

### 实施与验收清单

- [x] 提炼公共分类模型、单次扫描和独立会话/偏好，验证类别互斥、隐藏/链接/同名路径。
- [x] 依次接通视频、音频、文档、安装包、压缩包入口与真实统计，统一交互并核对图片无退化。
- [x] 闭合打开、实际目录、批量文件操作及压缩包解压，验证写锁、过期对象与导航边界。
- [x] 运行文件管理器、偏好及 Shell 定向 JVM 测试，文档/正式准备检查，串行构建并核验 Debug APK。
- [x] 审查精确暂存树、敏感内容、子模块及产物，具备提交推送条件；候选提交形成后执行新鲜克隆，推送后核对远端 SHA。
- [x] 记录设备触摸、真实权限、大目录性能、播放/系统安装与解压现场验收为 `verification_pending`。


### 2026-09-17 本地验证证据与交付边界

- `:app:testDebugUnitTest --no-daemon --console=plain`：26 个测试套件、361 项测试，0 失败、0 错误、0 跳过。
  本轮定向范围为 `com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*`、
  `com.ai.assistance.operit.data.preferences.FileManager*`、`com.kiyori.app.shell.KiyoriFileManager*`、
  `com.ai.assistance.operit.ui.main.shell.KiyoriShellStateTest`、
  `com.ai.assistance.operit.ui.main.shell.KiyoriSettingsPagesTest`。
- `.venv/Scripts/python.exe -B -m unittest ci.test.test_architecture_boundaries`：114 项通过。
  完整 `check_architecture_boundaries.py --repository . --require-main` 与
  `check_formal_readiness.py --repository . --require-main` 均 PASS。
- `check_documentation.py --repository . --write-catalogs` 及带本轮起点 `--base` 的检查：525 个文件、0 问题；
  `git diff --check` 通过。未修改根 README；产品行为维护在文件管理器架构文档。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，
  唯一 Launcher、脚本代理和播放器打包检查通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`；487,173,423 bytes；
  SHA-256 `05C25C1122CF0F0F97E31AA011B128C32939E0D8ED473265D2CED9DC71163DF8`；
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 34、compileSdk 37，Android Debug V2 单 signer；
  `apksigner verify --verbose --print-certs` 与 `zipalign -c -P 16 -v 4` 通过。
- 审查修正：多选分享按真实 MIME 聚合；文本分类复用有界 UTF-8 读取；文本另存/新建使索引失效；
  扫描中写入补扫；范围切换不显示旧范围可点击投影；历史任务结果不在重新组合时清空当前选择。
- 架构：纯分类契约进入既有 `capability/files` owner，Shell 不依赖 Operit UI 实现；精确快照与正反例同步，
  保持原文件操作、偏好、播放器和浏览器所有者。原图片实现提炼为公共分类实现，不保留第二套页面。
- 提交范围包含任务起点已有的图片选择/抽屉改动与本轮五类扩展；`libraries/terminal` 未修改；
  工作日志、日记、APK、私密配置和运行产物均不进入候选树。当前任务已授权正常提交推送 `main`，不发布 Release。

现场验收队列：六个首页计数与真实文件对应；全部/文件夹、筛选、排序、滚动、长按多选与零选择返回；
设置及其子页往返、实际目录返回、最小化恢复；撤销/恢复存储权限、隐藏项、大目录扫描；
真实视频/音频播放、办公文件外部打开、APK 系统安装和 ZIP 解压/冲突。均为 `verification_pending`。
本轮未安装 APK、未操作模拟器/设备，未将本地测试当作现场验收或远端 CI 证据。

## 2026-09-17 选择模式与浏览抽屉完善

状态：实现、215项文件管理回归、文档检查和 Debug APK 已验证；设备 `verification_pending`。
延续 `main / 5270ee046` 上一轮17个未提交文件，不覆盖已有工作，不提交推送或操作设备。
本轮目标：带文字且稍高的选择底栏；一次返回退出含零选择的选择模式；图片单个/批量重命名及工具箱；
黑色顶部返回箭头；图片和目录搜索、筛选、排序统一草稿、校验、分组、底部操作和取消语义。
全部相关“过滤”文案改为“筛选”，保持现有文件操作后端、同名不覆盖和未知结果停止规则。

计划先合并选择状态和适配现有操作，再共用筛选/排序表单并完善搜索，随后运行文件管理行为回归、
文档检查和串行 Debug APK。风险重点是跨目录同名重命名、零选择返回、关闭抽屉意外应用和双栏来源；
回滚按本轮差异，不涉及数据迁移。真实手势、视觉和存储操作保持 `verification_pending`。

本轮实现：

- 选择模式和已选集合由 `FileManagerImageCatalog` 单一不可变快照持有；有选择、全不选和逐项取消至零时，
  Back 都一次退出选择模式，保留当前目录与搜索范围。
- 底栏五等分按钮的内容区最小62dp，保留6dp底部留白；图标下方显示分享/复制/移动/删除/更多的中性黑色文字。
  顶部返回箭头恢复中性黑色，深色主题使用对应浅色。
- 单图重命名冻结真实父目录，多图复用批量模板与检查流程，每张图保留原父目录；同目录同名目标拒绝，
  已有文件不覆盖，结果未知不重试。重命名终态使图片快照失效。
- 图片与双栏共用工具箱组件，AI对话、浏览器、取消粘贴、隐藏文件、传输任务、最近任务沿用原状态所有者；
  图片页无双栏，仅禁用交换窗口。
- 搜索/筛选/排序统一位置说明、分组、固定底部操作和草稿提交；返回丢弃未应用修改。
  筛选表单共用输入校验、扩展名规范化和重置逻辑；排序方向按类型说明；确认时冻结参数，避免退出动画期间串改。
  图片时间文案纠正为文件修改时间，不误称拍摄时间。文件管理相关“过滤”界面文案全部改为“筛选”。

验证（2026-09-17）：

- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*"`：
  215项通过，0失败/错误/跳过；本轮新增7项覆盖零选择返回、跨目录单个/批量重命名、未知结果停止、
  路径穿越拒绝、同名目标边界和扩展名规范化的回归。
- `.venv/Scripts/python.exe -B ci/script/check_documentation.py --repository . --base 5270ee046dfe54d43953acae2a8c7792fa8ec3cf`：
  525个文件，0个问题；`git diff --check` 通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`，三个APK打包校验通过。
  `apps/android/build/outputs/apk/debug/app-debug.apk`，487,173,423 bytes，生成时间 `2026-09-17 02:13:35 +08:00`，
  SHA-256 `AB7EECCC2E376DFAE4559D626A84A0E6B8ECD5EF241729714280489C6270932D`，`com.kiyori / 45 / 0.1.0`。
- 工作区共保留23个修改/新增文件（含上一轮），未暂存、未提交、未推送；libraries/terminal未改动。
  未执行设备/模拟器、Lint、Release或远端验收，无候选提交，未执行新鲜克隆检查。

## 2026-09-17 图片返回与选择菜单统一

状态：实现、299 项相关 JVM 回归、文档检查和 Debug APK 已验证；设备 `verification_pending`。
基线 `main / 5270ee046dfe54d43953acae2a8c7792fa8ec3cf`，工作区起点干净；本轮未提交、未推送。
目标为图片分类、原目录及弹层逐级返回，选择顶栏不挤动内容，底栏和完整菜单复用文件管理器组件，
并统一彩色图标、收紧缩略图间距和选择框。范围不含其他分类、设备操作、提交推送或 libraries/terminal。

1. 核对 Shell、分类页、目录和模态返回所有者，补充行为回归。
2. 共用完整三行五列菜单及关闭/收起/设置底行，按能力禁用未适配项；打开方式提供原位置入口。
3. 顶栏固定同高，底栏复用既有槽位，颜色沿用菜单语义色；同步正式契约。
4. 运行相关 JVM 回归、文档检查，串行构建 Debug APK 并检查产物。

风险是跨目录选择、定位返回边界、弹层事件优先级与共享菜单兼容性；回滚只涉及本轮代码与文档，
无持久化迁移。字体栅格、手势与真实文件操作保留 `verification_pending`。

实现：Shell 在文件子页前台时不再参与根 Back 竞争；图片页消费选择、文件夹、搜索、过滤后再退首页。
定位原目录、传输目标和回收站记录来源入口，先退选择/筛选及子目录，再回图片；原目录顶部箭头与系统返回同序。
选择顶栏沿用普通顶栏高度，文字为16sp/18sp金黄色按钮与居中标题；底栏复用44dp五等分槽位及菜单彩色徽标。
更多删除独立简化实现，直接使用完整 `FileContextMenu`；不适配项禁用，单选打开方式可选择内置文件管理器原位置。
图片、目标选择器的文件夹为橙色，选择与表单控件为蓝色；网格间距及项目内边距为1dp，选择框为18dp。

验证（2026-09-17）：

- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain`，限定 `filemanager.*`、
  `com.ai.assistance.operit.ui.main.shell.KiyoriShellStateTest` 和 `KiyoriFileManagerSettingsNavigationTest`：
  299 项通过，0 失败/错误/跳过；新增6项行为测试，覆盖定位返回边界、多级目录、过滤、隐藏目录和设置→图片→首页。
  首轮旧源码合同仍断言无参数调用，已同步新接线后通过；未降低行为断言。
- `.venv/Scripts/python.exe -B ci/script/check_documentation.py --repository . --base 5270ee046dfe54d43953acae2a8c7792fa8ec3cf`：
  525 个文件，0 个问题；`git diff --check` 通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`，三个 APK 打包校验通过。
  APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，487,173,423 bytes，生成时间 `2026-09-17 01:35:00 +08:00`，
  SHA-256 `6107532FDE4920F327C71A9303972EE7E06D7952E6616E85FF37B016C28001F0`，`com.kiyori / 45 / 0.1.0`。
- 未运行设备/模拟器、Lint、Release、远端检查；无候选提交，未做新鲜克隆验证。

## 2026-09-16 图片分类体验完善

状态：实现、全量 JVM 回归和 Debug APK 已验证；设备 `verification_pending`。
起点 `main / d2feb777d41122202da90f6f3373e51a21b2a470`。本轮只完善已有图片页与首页图片数量，
其余五类不扩展，不操作设备或 libraries/terminal。

### 频繁索引的根因与修复

- 首页停留时 `KiyoriAppShell` 不再销毁文件会话 ViewModel。此前退出分类页会关闭会话、清空
  `ViewModelStore`，连同图片索引一起丢弃，于是每次进入都要重新遍历整个内部存储。
- 分类页只声明可见期（`attach` / `detach`），不再在 `onPause` 取消扫描。原先的取消会让一次
  未完成的扫描既没有结果又被当作“已请求”，回到页面时停在空列表。
- `cancel()` 重新标记为待扫描；`invalidate()` 只在页面可见时立即重扫，后台失效留到下次进入分类页
  或首页统计时付出整盘代价。写操作终态仍由 ViewModel 触发失效，界面只负责放弃失效的选择。
- 首页“图片”磁贴显示真实索引数量（`kiyoriFileCategoryItems(imageCount)`），不再显示“内部存储”。

### 浏览布局

- 顶栏右上角改为与文件管理器同源的四个语义色 `KiyoriToolbarAction`：搜索、过滤、排序、视图；
  搜索与过滤带状态角标。搜索、过滤、排序均为底部抽屉，复用 `FileManagerBrowseDrawer` 与
  `FileManagerFilterDraft` 的同一套校验。
- 删除“刷新”入口与线性进度条；扫描只通过 `FileManagerPullRefresh` 的下拉指示器表达，刷新期间保留
  原有内容。删除“N 个位置无法读取”提示。`FileManagerPullRefresh` 改为接受 `ScrollableState`，
  列表与网格共用同一手势实现。
- “全部图片 / 文件夹”上移为紧凑标签：当前项黑色、另一项灰色、蓝色圆角指示线、无点击底色与涟漪；
  下方内容与顶栏统一为 `KiyoriBrowserTheme` 的白底，原本的灰色分层取消。
- 该行右侧的排序与视图按钮删除（已移入顶栏）。路径改为分段面包屑：根“内部存储”与每一级都可点击回跳，
  末级只读并自动贴到末尾，右侧显示当前范围计数；“上一级”按钮删除，返回键承担同一语义。
  复制 / 移动的目标选择器同样改为面包屑并接管返回键。

### 多选

- 长按进入后顶栏变为“全选 · 已选择 N 项 · 取消”，三槽独立对齐使标题真正居中；未选中的图片也显示
  选择框。底部为浮动圆角操作条“分享 / 复制 / 移动 / 删除 / 更多”（按截图顺序）。
- “更多”是与文件管理器长按菜单同几何、同动画、同遮罩的底部抽屉，承载所在目录、属性、打开、反选、
  全不选，并保留收起与设置底行。全选、反选与文件夹“选择其中图片”都遵循当前文件夹、搜索与过滤范围；
  跨目录跳转不清除已选。
- 分享补齐多图 `ACTION_SEND_MULTIPLE` 与 `ClipData`；`shareIndexedImage` 单图入口合并后删除。

### 验证

- `:app:testDebugUnitTest` 全量 `3102` 项通过（含新增的缓存、失效、隐藏策略、中断重扫、选择范围
  与源码合同用例）；`:app:compileDebugKotlin` 与 `:app:assembleDebug` 均为 `BUILD SUCCESSFUL`。
- 产物 `apps/android/build/outputs/apk/debug/app-debug.apk`，`487,173,423` bytes，
  SHA-256 `7963634AA00FF643C79B39D82BE375A2119F06C94C7E99A374FA4A5F9E2E04EB`。
- 未连接目标设备：真实手势、字体栅格、缩略图解码与大目录扫描耗时仍为 `verification_pending`。

风险为旧快照与真实文件变化、跨目录同名、权限改变和模态返回；真实操作继续校验来源，不以索引授权写入。
回滚以本轮提交为单位，无数据库或协议迁移。冷启动仍需首次扫描，外部文件变化通过下拉更新。

## 2026-09-16 图片分类页

状态：实现、定向回归和 Debug APK 已验证；设备 `verification_pending`。
基线 `main / ca4a15ac6e52f51c6aaed8ba06486d3a17909fd7`，初始工作区干净。
本轮只实现首页“图片”；其余五类后续逐个开发。复用 Shell 保留的文件会话、内容预览与安全文件操作，
不改变 Linux、网络、SAF、双栏目录浏览或 libraries/terminal，不操作设备、不发布；本轮授权审计后提交推送。

1. 调研与设计：已核对首页、Shell 会话、预览、复制移动冲突和回收确认链路。
2. 索引：内部共享存储根下可取消的 IO 扫描，不跟随链接；排除回收站并沿用隐藏偏好。
   不仅依赖 MediaStore，以免遗漏未入相册或 `.nomedia` 下的图片；不可读目录明确报告索引不完整。
3. 浏览：全部图片 / 文件夹两个入口；文件夹按真实层级单列显示，仅保留含图片子树；
   文件提供详细列表 / 四列缩略图、名称/修改时间/大小排序、搜索、多选与原位置导航。
4. 操作：跨目录同名文件以相对路径作为身份，目标保留原文件名；复用现有确认、冲突、指纹和回收引擎。
   文件夹长按只选择其中图片或打开实际目录，不在过滤视图中递归删除未展示的其他文件。
5. 验证：扫描边界、目录投影、同名批次、取消与旧结果、文件操作回归、导航及文档检查；
   最后串行构建并核验 Debug APK，审计精确候选树及远端 ref 后提交推送。

风险为大存储扫描耗时、权限限制、操作期间文件变化与同名身份混淆；索引不作为写权限或文件指纹依据。
进入/恢复前台、手动刷新和操作结束更新快照，不运行每三秒全盘扫描。回滚以本轮差异为单位，
新增偏好字段保留默认读取兼容。权限、缩略图格式支持、字体缩放与真实触控保持 `verification_pending`。

本轮交付与证据（2026-09-16，Asia/Shanghai）：

- 已接通首页图片入口，默认全部图片、修改时间降序、四列缩略图；目录逐层过滤、详细列表、搜索、多选、
  复制/移动目标选择、回收删除、属性、分享、图片预览及原目录定位均复用原文件会话和工具。
- 跨目录同名图片的选择、确认、冲突与结果保持相对路径身份，目标使用原文件名；
  文件夹长按只选择图片或进入真实目录，不递归修改未展示的非图片。原目录定位选中并滚动，返回恢复分类浏览位置。
- 最终定向 `:app:testDebugUnitTest`：326 项，0 失败、错误或跳过。覆盖全部文件管理器生命周期、
  图片扫描/投影、符号链接排除、取消旧结果、跨目录同名操作、未知移动停止、回收指纹、偏好持久化及 Shell 导航。
  首次夹具缺字段和旧主题源码固定字符串断言已修复，最终矩阵重新通过。
- 完整 `check_architecture_boundaries.py --repository .`、正式开发准备、525 份文档检查与 `git diff --check` 通过。
  Shell 两份哈希只反映已审阅的图片路由和关闭/桌面入口清理，没有扩大 import 或持久化 API 清单。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 9s），唯一 Launcher、脚本代理和播放器打包检查通过。
  APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-16 20:24:22 +08:00，487173423 字节，
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`；V2 单签名通过，DEX 中已核对本轮图片页面。
  SHA-256：`6853B6F68FE79325A18DF3BC10883BBA4EF269D639B95F7684A543EB31C4011E`。
- 未执行 Lint、Release、安装或设备操作。真机需验收权限不足/授权返回、大图库耗时、格式预览、
  深浅主题/大字体/长按、跨目录同名复制移动删除及定位返回。其余五类尚未实施。
- 本轮仅交付父仓库；`libraries/terminal` 未修改，gitlink 保持 `bc4aeed3e791f0a6157496f3859f70357766f90f`。

## 2026-09-16 同名冲突与操作弹窗完善

状态：实现、定向回归与最终 Debug 构建通过；设备 `verification_pending`。
基线 `main / 498e1445b967644be6571133375c0072ac1820d2`，初始工作区干净。
目标为复制/移动的替换、跳过、自动保留两份、后续同类冲突决策，以及文件操作弹窗的文案、布局与状态一致性。
复用原 ViewModel、工具分流、Linux 映射、校验复制与原子不覆盖提交；不新增文件后端、不操作设备或 libraries/terminal。

1. 调研与设计：核对状态所有权、确认快照、替换失败恢复、批次取消、别名和父子路径。
2. 引擎：显式确认来源/目标指纹后，先校验暂存内容、隔离旧目标、再不覆盖发布；移动最后核验删源。
3. 交互：展示真实类型/时间/大小，替换需元数据完整；文件夹整项替换明确告知，不隐式合并。
   后续替换按文件/文件夹类型分别授权；保留两份自动寻找可用编号，竞争冲突仍由原子提交裁决。
4. 弹窗：梳理确认、新建、重命名、删除、压缩、属性和结果，校正陈旧文案、输入、滚动及重复点击边界。
5. 验证：数据完整性与失败注入测试、ViewModel 生命周期、文档检查、串行 Debug APK；审计后提交推送 main。

主要风险是覆盖旧内容、同一物理文件的不同环境别名、目标确认后变化和移动部分完成；
不以先删后复制或普通覆盖写处理。异常保留来源、旧目标或明确的恢复位置；不承诺进程强杀/断电事务。
回滚以本轮提交差异为单位，不涉及持久配置迁移。真实 Android/PRoot、字体缩放、触控和权限验收保持 `verification_pending`。

本轮交付与证据（2026-09-16，Asia/Shanghai）：

- 冲突弹窗包含双方属性和完整路径、三项纵向选择、本批次同类型沿用；保留两份自动编号。
  属性后台读取，跳过/保留/停止可立即响应；类型不符、属性缺失和同一项目禁止替换。
- 替换先校验暂存，保留旧目标并原子发布，异常报告恢复路径；移动发布后复核目标再按来源指纹删源。
  回归覆盖空文件、目录整项替换、硬链接身份、父子目录、确认后变化、发布失败、竞争写入和部分移动。
- 修正跨卷移动确认旧文案、Linux 永久删除结果的回收站入口、部分移动再次粘贴风险。
  新建展示固定创建位置，新建/重命名支持键盘完成，输入弹窗防外部误触；搜索结果说明与列表统一滚动，
  网络配置字段统一宽度，编辑后不保留旧连接成功结论，取消不冒充连接失败。
- 最终 `:app:testDebugUnitTest` 定向文件管理器、`Local*` 与 `ManagedLocalFileBridgeTest`：
  30 套、307 项，0 失败、错误或跳过。首次编译的两处字符串插值问题已修正；旧冲突测试夹具已区分只读属性请求与写入请求，
  未通过削弱生产检查解决测试失败。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 37s），唯一 Launcher、脚本代理和播放器打包检查通过。
  APK `apps/android/build/outputs/apk/debug/app-debug.apk`，`2026-09-16 17:56:38 +08:00`，487173423 字节；
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`，V2 单签名、16 KiB ZIP 对齐通过。
  SHA-256：`ABBB0628DBC006D8837B606F8D322445B2B3B499EB981461EBD889069B7C2F6C`。
- 文档检查 525 份、0 问题；正式开发准备和 `git diff --check` 通过。
  `libraries/terminal` gitlink 仍为 `bc4aeed3e791f0a6157496f3859f70357766f90f`；未运行 Lint、Release、安装或设备操作。
  本地回归不替代真实 Android/Linux 替换、空间不足、权限、大字体/横屏、Back 与触控验收。

## 2026-09-16 跨系统移动现场回归修复

状态：根因修复、本地回归与最终 Debug 构建通过；设备 `verification_pending`。
基线 `main / 761f9088e91fb4b300f8f6d191fd28e0332c86cc`，工作区干净。
用户反馈 Android/Linux 双向复制可用，但双向移动失败。范围为同一文件引擎的移动和相关交互错误路径，
不改工作区配置、终端 provider、设备或运行环境；保留目标不覆盖与删源前校验。

根因证据：Android libcore 的 `LinuxFileSystemProvider.getFileStore` 直接抛
`SecurityException("getFileStore")`。上一轮移动算法调用该 API 判断同卷，而复制无需调用；
原测试注入 `sameFileStore` 布尔值，未覆盖生产默认路径。
官方源码：[AOSP LinuxFileSystemProvider](https://android.googlesource.com/platform/libcore/+/refs/heads/main/ojluni/src/main/java/sun/nio/fs/LinuxFileSystemProvider.java)，
2026-09-16 读取，48–53 行。

计划与验收：

1. 先以真实 NIO 读写和 Android FileStore 拒绝行为复现旧入口失败。
2. 删除 FileStore 猜测；由原子不覆盖移动的精确 `EXDEV` 结果进入跨挂载点算法。
   冲突、权限、未知失败不复制、不删源，原子提交不支持也不换成覆盖式 rename。
3. 覆盖双向文件/嵌套目录、同卷、同路径/子目录、竞争冲突、来源变化和清理失败。
4. 更新契约，定向测试后串行 Debug 构建并核验实际 APK；真实设备保持 `verification_pending`。

风险与回滚：跨系统移动非单一事务，目标发布后的来源清理失败必须保留部分完成和恢复路径；
本轮无数据迁移，回滚到基线源码不改变磁盘文件。此前测试通过记录保留历史含义，不能替代本次现场问题复验。

实现和验证（2026-09-16，Asia/Shanghai）：

- 先运行新增 Android 平台模拟用例，旧生产默认入口确定失败：`SecurityException("getFileStore")`，
  1 项执行、1 项失败。AOSP 当前版本及 `android-8.0.0_r1` 均核对到同样的平台拒绝实现。
- 删除唯一生产 FileStore 查询和 `sameFileStore` 测试替代分支；native 仅 `EXDEV` 产生
  `CrossDeviceMoveException`。复制发布、来源指纹、隔离删除和其他错误分类保持原保护。
- 第一组移动/删除/回收/任务状态回归 84 项通过；扩展 Local 文件引擎、Linux 桥接和文件管理器
  回归 288 项通过，均为 0 失败、错误或跳过。覆盖 Android FileStore 拒绝、双向文件/嵌套空目录、
  同卷一次提交、同路径和子目录拒绝、竞争目标不覆盖、来源变化与隔离失败，以及 UI 部分完成和剪切板保留。
- 正式开发准备与文档检查通过；不修改 libraries/terminal，不操作设备。沿用本任务提交推送授权，
  候选树、Debug APK 与远端 ref 在最终交付时核对。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（4m），唯一 Launcher、脚本代理与播放器
  打包检查通过。APK `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-16 16:45:40 +08:00，
  487173423 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`；V2 单签名、16 KiB ZIP 对齐通过。
  SHA-256：`034868AF2D942B3D6C08441F0DC5B73C3E73ED7DA67A6B3E723A856FEDBFBDC2`。
- 文档 525 份、0 问题；`git diff --check` 通过。未运行 Lint、Release、安装与设备操作；
  待用户以此 APK 验证真实 Android→Linux、Linux→Android 文件及目录移动，并核对成功后来源消失和目标内容。

## 2026-09-16 Linux 互通、双工作区与路径设置

状态：实现、定向回归与最终 Debug 构建通过；设备 `verification_pending`。
基线 `main / 19c060debdc2d95c672ab684c5272c3e37bd69ee`，初始工作区干净。
目标为本地 Linux 与 Android 的安全文件操作、目录大小、固定双工作区和按用途组织的路径设置。
不迁移已有用户文件，不操作设备，不更换终端 provider，不改缓存与环境安装布局。

1. 修复严格模式仅接受 Android 的断点；复用 PRootMountMapping 和原文件引擎。
2. 跨卷移动明确执行校验复制与确认后删源；目标冲突不覆盖，部分完成可追溯。
3. 建立 Android/Linux 固定工作区，保留旧 Android 路径配置与自建工作区；首页工作区二选一。
4. 文件管理、下载、导出、工具产物设置按既有所有者接线，展示绝对位置及生效边界。
5. 定向回归覆盖跨环境、路径身份、冲突、失败与迁移；串行 Debug 构建，审计后提交推送。

风险：Linux 绝对符号链接不能按 Android 根解释；SSH 不能映射成本地；跨卷删源失败必须保留副本事实。
回滚点为本轮基线，配置扩展保持旧字段兼容；配置变更只影响未来请求，不移动已有内容。
设备权限、真实 Linux/PRoot、系统打开与触控验收保留 `verification_pending`。

### 本轮实现与验证

- Android ↔ 本地 Linux 的复制与移动分别传递来源、目标环境；双向 × 文件/文件夹 × 复制/移动
  八种提交组合通过 ViewModel 回归。同名冲突不覆盖；同卷原子提交，跨卷先校验复制再复核来源并删除。
  来源变化或清理失败报告“已复制，来源保留”，不能当作完整移动，也不自动重试。
- 本地 Linux 打开、分享、文本读写、新建、重命名、删除和 ZIP 复用原文件引擎与内容入口。
  目录大小有界、可取消且不跟随链接；Linux 删除明确为永久删除。SSH、虚拟目录和隐式符号链接
  明确拒绝；`//proc`、`/./proc` 等等价写法不能绕过虚拟文件系统保护。
- 两个默认工作区固定名称、不可删除、可设置绝对路径；旧 Android 身份和自建工作区保持。
  首页“存储位置 → 全部”单选 Android/Linux 工作区；首页与侧栏一致忽略固定工作区的旧移除标记。
- 按用户追加要求，“存储与路径”位于“设置 → 更多功能”，从子设置返回恢复真实来源。
  下载、播放器和工具产物仍由原偏好持有；主动导出根接入公共导出、审计和工作区打包。
  修改配置不搬迁旧文件，不改已有对话绑定，不把缓存或运行环境迁到输出目录。
- 最终定向 `:app:testDebugUnitTest`：369 项，0 失败、错误或跳过。覆盖文件管理器、Local 文件引擎、
  `ManagedLocalFileBridgeTest`、文件偏好、平台存储、文件存储首页、设置页和导航。
- `python -B -m unittest ci.test.test_architecture_boundaries`：114 项通过；完整架构边界检查与
  正式开发准备检查通过。快照调整包含已确认的基线 schema/语义色记录遗漏，未修改对应生产文件。
- Windows 嵌套移动测试先暴露 NTFS 目录时间枚举缓存差异，夹具固定建树时间后通过；生产指纹校验未放宽。
  入口移动后的旧回调与旧标题断言均已修正，并由最终完整定向矩阵重新验证。
- `:app:assembleDebug --no-daemon --console=plain` 串行成功（48s），唯一 Launcher、脚本代理和播放器
  打包检查通过。最终 APK `apps/android/build/outputs/apk/debug/app-debug.apk`，2026-09-16 15:25:48 +08:00，
  487173423 字节；`com.kiyori / 45 / 0.1.0 / arm64-v8a`，V2 单签名和 16 KiB ZIP 对齐通过。
  SHA-256：`C7119023E311ECD610324C1BE93101F79029D70074EF3CDC7A70F868FA91473F`。
- 文档检查 525 份、0 问题；`git diff --check` 通过。未运行 Lint、Release、安装或设备操作；
  必须现场复测真实 Android/Linux 双向复制移动、权限、符号链接拒绝、目录大小、打开分享及设置返回。
  `libraries/terminal` gitlink 保持 `bc4aeed3e791f0a6157496f3859f70357766f90f`，子模块未修改。

## 2026-09-15 首页数量文字回归修复

状态：本地实现、定向回归和最终 Debug 构建通过；设备 `verification_pending`。
基线 `main / b2663ac5a4c5a7f542bf9521accbbb67b06a2eaf`，初始工作区干净。
用户截图中的名称均可见，数量行则全部显示破折号；根因是上一轮将 `count` 改为 null 后替换为“—”，
不是字体裁切。撤回该项范围外显示改动，恢复原有 `0项` 文字及非空字段，保持图标、间距和顺序。
按用户最终更正，四个存储行名称恢复 `bodyMedium`（默认 14 sp），网格名称保持 `bodySmall`（默认 12 sp），不统一字号。
本轮只修正显示回归，不新增真实统计或扫描后端；验证已有顺序与数量回归、文档检查和串行 Debug 构建。
沿用本任务提交推送授权，精确审计后交付；设备显示复测保持 `verification_pending`。

验证（2026-09-15，Asia/Shanghai）：

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.main.shell.KiyoriSettingsPagesTest' --no-daemon --console=plain`：
  27 项通过，0 失败、错误或跳过；最后仅存储字号从 `bodySmall` 恢复 `bodyMedium`，由最终构建验证。
- 文档检查 522 份、0 问题，`git diff --check` 通过。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 38s），单启动器、脚本代理和播放器打包通过。
  APK `apps/android/build/outputs/apk/debug/app-debug.apk` 生成于 `2026-09-15 00:17:49 +08:00`，481645788 字节；
  V2 单签名、16 KiB ZIP 对齐通过。SHA-256：`727EBF38356F9F772546F0F74E68E7DA99B49F214888CF9B92A7E955A408ADB9`。
- `0项` 是恢复原有初始显示，不是已完成真实扫描；现场显示仍需使用本轮 APK 复测。

## 2026-09-14 文件首页与存储位置精修

状态：实现、定向回归和 Debug 构建完成，设备 `verification_pending`。
基线 `main / c00cf64512dc732310c4c65d71b74f95dde2cd30`，初始工作区干净。
本轮授权首页布局、选项重排、存储位置页面优化、相关问题修复、构建和提交推送。

1. 缩小网格图标及名称，统一存储行名称字号；根据主题行高重新分配三个可见间距，保持首页整体高度。
2. 分类保留图片、视频、音频、文档、安装包、压缩包；快捷访问按应用集、下载、浏览器、WPS Office、QQ、微信、截屏、蓝牙排序。
3. 将四个存储选项整理为容量概览和紧凑列表，保留独立打开、显示开关、路径和错误重试。
4. 修正未统计数量冒充零文件的问题，更新现有回归与正式契约，执行定向测试、文档检查和串行 Debug 构建。
5. 审计精确文件和候选树，提交推送并核对远端 `main`。

范围限于首页及其存储管理页，复用 Shell、文件会话和偏好；不新增分类扫描后端，不操作设备或发布 APK。
风险为字号缩小后的可读性、长路径及开关误触；保留至少 48 dp 交互目标和可滚动布局。
回滚使用本轮提交差异，不涉及数据迁移；设备视觉、字体缩放、横屏与真实目录访问保持 `verification_pending`。

本地证据（2026-09-14 至 2026-09-15，Asia/Shanghai）：

- 默认主题的静态布局核算：搜索框之后至存储行之前，新旧高度预算均为 460 dp；
  三段可见间距均约 22.67 dp。该计算不替代设备字体度量和实际像素测量。
- `:app:testDebugUnitTest` 定向覆盖 `KiyoriFileStorageTest`、`KiyoriSettingsPagesTest`、
  `FileManagerStorageManagementTest`：3 套 40 项，0 失败、错误或跳过。覆盖顺序、未知数量、
  精确路径/环境、固定入口、隐藏/移除/分类组合及容量边界。
- `check_documentation.py --repository . --base c00cf64512dc732310c4c65d71b74f95dde2cd30`：
  522 份文档、0 问题；正式开发准备与 `git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（3m 30s），单启动器、脚本代理、
  播放器打包检查通过。APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，
  生成于 `2026-09-15 00:03:38 +08:00`，481645788 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`；
  V2 单签名与 16 KiB ZIP 对齐通过。
  SHA-256：`AC42B5F7AAED3E68E2D0BE137ADC2CF005351664FC1FFCE31B5E591D888BB1A5`。
- 网格和快捷访问“全部”原本没有点击业务，本轮只调整展示；分类扫描、应用目录映射不在本轮新增。
  未运行 Lint、Release、设备安装或现场 UI 验收，远端 CI 单独验收。

## 2026-09-14 文件夹回收与永久删除修复

状态：实现、定向回归与 Debug APK 构建完成；设备 `verification_pending`。基线 `main / 0b1bc919a1f4171b0ea61e43eb676cb1379e8d5d`，初始工作区干净。
本轮授权修复、验证、Debug APK 构建、提交与推送；保留原文件后端、回收记录格式和不覆盖提交，不操作设备或 libraries/terminal。

1. 追踪确认快照、回收移动、删除隔离、失败恢复及批量结果链路，核对 Android/F2FS 属性语义。
2. 先以跨父目录移动更新时间的故障注入复现，再区分移动前完整校验和移动后根目录身份校验。
3. 回归普通文件、空目录、嵌套目录、真实变化、恢复冲突和失败保留路径，完善必要诊断。
4. 同步正式删除契约，执行定向回归、文档检查及串行 Debug 构建，核对 APK。
5. 审计本轮精确差异、候选提交和子模块，提交推送并核对远端 main。

主要风险是放宽时间比较后误接受被替换内容；只允许移动根目录的预期属性变化，子项仍完整比较，缺失身份不得放宽。
回滚使用本轮提交差异；不迁移用户文件和回收记录。目标手机真实共享存储删除、恢复及永久删除需单独复测。

根因证据（2026-09-14）：

- 截图提示唯一对应 `LocalFileRecycleBin` 移动后完整指纹不一致、成功恢复原位置的分支；
  永久删除的隔离后复核存在相同比较问题。
- [Linux v6.6 F2FS rename](https://github.com/torvalds/linux/blob/v6.6/fs/f2fs/namei.c#L1108-L1111)
  跨父目录时更新 `..`，[f2fs_set_link](https://github.com/torvalds/linux/blob/v6.6/fs/f2fs/dir.c#L447-L459)
  同时更新被移动目录的 mtime；
  [Android UnixFileAttributes](https://android.googlesource.com/platform/libcore/+/refs/heads/main/ojluni/src/main/java/sun/nio/fs/UnixFileAttributes.java)
  在不支持 birthtime 时以 mtime 返回 creationTime。该机制与截图吻合，具体设备的文件系统和属性差异尚未采集。
- 旧实现运行两个底层测试类：31 项中新增的回收、隔离删除两项均因仅修改根目录 mtime 而失败，
  其余 29 项通过，完成修改前的确定性复现。
- 新比较保留原确认指纹和完整相对路径清单；移动后仅放行有非空稳定身份的根目录时间变化。
  目录身份比较同时要求两次创建时间均为修改时间别名，避免旧判断把真实创建时间变化也放行。
  比较按索引线性遍历，不额外分配整树成对列表；没有新增目录扫描或第二状态存储。

本地验证（2026-09-14，Asia/Shanghai）：

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.core.tools.defaultTool.standard.Local*Test' --tests 'com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*' --no-daemon --console=plain`
  27 套、268 项通过，0 失败/错误/跳过；回收与受保护操作两套共 41 项。覆盖普通文件、空目录、嵌套目录、Android 时间别名、空身份保护、真实创建时间变化、
  子项增删改名和改写、回滚冲突、复核异常、原路径新项目保护，以及文件管理器批量状态与刷新。
- Windows NIO 实测 `fileKey()` 为 null；故障注入夹具仅在测试作用域统一投影 Android 稳定身份及
  创建时间别名，兼容目录流缓存属性，真实文件 IO 全部保留。生产代码不因测试平台而放宽校验。
- `check_formal_readiness.py --repository . --require-main`、`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（47s）；单启动器、脚本代理与播放器打包检查通过。
  APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，生成于 `2026-09-14 23:06:02 +08:00`，
  `481645788` 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`；V2 单签名和 16 KiB ZIP 对齐通过，
  `libkiyori_fileops.so` 已打包。
  SHA-256：`8A4DDB6F72778FE1F03A7A0DD0E78401C3CAE136AADB6E675AD6ED2697E59772`。
- 未运行 Lint、Release、设备安装或真实手机存储验收；自动化文件 IO 和 Android 属性模拟不替代
  截图设备的原目录回收、恢复及永久删除复测。远端 CI 单独验收。

## 2026-09-13 首页密度与 HTML 浏览入口

本轮与浏览器共同交付，方案、验证结果及设备边界统一记录在
[浏览器补丁整合](../kiyori_browser_product_completion/index.md#2026-09-13-浏览器与文件首页补丁整合)。
首页减少图标网格、分组标题与存储项间的纵向留白，保留存储行至少 48 dp 触控面积；末尾净空
随实际底栏尺寸与系统导航栏 Insets 调整。普通文件“打开方式”新增内置浏览器，保留唯一文件会话与 Shell 来源。

## 2026-09-13 存储位置页面完善

状态：实现、定向回归、完整架构检查与 Debug APK 构建完成；设备 `verification_pending`。
基线 `main / b8aa8ef423b052f3935e9424618fb80df3920c0c`，父仓与 libraries/terminal 初始干净。
本轮授权实现、验证、Debug APK 构建、提交与推送；不操作设备、不改文件后端或 libraries/terminal。

1. 统一首页四个位置的彩色图标，移除失效的单色手机资源。
2. 完善全屏存储位置页的系统栏、安全区、返回、用途与路径说明、容量和无障碍操作。
3. 只提供内部存储、Linux、工作区和回收站，移除添加位置入口与误导说明。
4. 复用原偏好处理隐藏、移除与工作区分类状态；显式位置点击准确导航到目标路径。
5. 定向回归、文档检查与 Debug 构建后审计候选树，提交推送并核对远端。

依赖现有 Shell 文件会话、FileManagerPreferences 和语义图标组件。风险集中在显示状态不一致、
保留会话误导航及独立 Dialog 系统栏；以对应回归和设备验收分层验证，回滚为本轮提交差异。
设备的状态栏、大字体、横屏、开关和真实目录访问保持 `verification_pending`。

本地证据（2026-09-13，Asia/Shanghai）：

- 四个内置位置采用统一语义图标；管理页保留独立打开与显示开关区域，移除添加功能及单色手机资源。
- 修复内部存储恢复到上次位置的问题；显示状态覆盖隐藏、移除及工作区分类，重新开启只调整相关标记。
- 定向 `:app:testDebugUnitTest` 覆盖 `KiyoriFileStorageTest`、`KiyoriSettingsPagesTest`、
  `KiyoriShellStateTest`、`FileManagerStorageManagementTest`：4 套 124 项，0 失败、错误或跳过。
- `test_shell_presentation_contracts.py`：11 项通过。审阅 App Shell 删除旧回调的 3 行差异后更新
  归一化哈希，将 ARCH049 与对应反向测试改为携带路径和环境的回调契约；完整架构检查 `PASS (phase=m03)`。
- 正式开发准备、521 份文档检查与 `git diff --check` 通过。
- `:app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`，唯一 Launcher、脚本代理及播放器打包检查通过。
  APK `apps/android/build/outputs/apk/debug/app-debug.apk`，488291659 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`；
  V2 单签名与 16 KiB ZIP 对齐通过。SHA-256：`79ACCD22E153BCBEE63598CE873BFC318409CE7D3A12C2C83E1C5C73F96FE260`。
- 未运行全量 Lint、Release 或设备操作；真实界面、无障碍读屏、Linux/工作区及回收站现场访问单独验收。

## 2026-09-13 根目录逐级返回与存储首页重构

状态：实现、定向回归、架构门禁与 Debug APK 构建完成；设备 `verification_pending`。
基线 `main / faf97a8f3e9c3923175a0f7c8c774ebe3a120b3b`。本轮授权应用外部补丁、验证、构建、提交并推送 main；
不安装或操作设备，不修改 libraries/terminal，不新增文件后端。

1. 放开显式“上一级”：`fileManagerCanNavigateUp()` 去掉内部存储初始目录边界参数，列表首行 `..`
   可沿 `/storage/emulated/0 → /storage/emulated → /storage → /` 继续向上；物理返回键到达初始目录
   仍退出文件管理器，`fileManagerBackAction` 未改，两种交互保持独立。
2. 首页“存储位置”改为 `内部存储 / Linux / 工作区 / 回收站`；固定入口常驻，Linux 与工作区复用
   `FileManagerPreferences.drawerHidden` 持久化显示状态，“全部”打开全屏入口管理页。
3. 新增 `KiyoriShellState.openFileManager(path, environment)` 与 Shell 一次性跳转请求；
   首页入口携带目标位置复用既有 `FileManagerViewModel` 会话，不新增第二套会话、跳转状态或 SAF 选择器。

依赖现有文件会话、`FileManagerPreferences` 与存储抽屉；风险集中在返回语义分歧与迟到跳转，
以本轮提交差异回滚，不迁移或修改实际文件。

本地证据（2026-09-13，Asia/Shanghai）：

- 外部补丁 8 个文件 `git apply` 干净应用；应用后逐文件与补丁自带 `changed-files/` 参考内容
  做 LF 归一化 SHA-256 比对，8/8 一致。
- `:app:compileDebugKotlin` 通过；定向 `:app:testDebugUnitTest` 覆盖文件策略、导航策略、存储管理、
  设置页、Shell 状态与文件管理设置导航，共 6 套 132 项，0 失败/错误。
- `:app:assembleDebug --no-daemon --console=plain` 成功，`apps/android/build/outputs/apk/debug/app-debug.apk`
  488291759 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`，V2 单签名与 16 KiB ZIP 对齐通过；
  SHA-256：`CBFB3E186C269231C20026EBED19A3342BF2FFCD3C4A856E34C264FBA2D3C3EA`。
- 审阅 Shell 状态与归一化差异后更新精确哈希，并修复上一提交遗留的语义消费者漂移；
  完整 `check_architecture_boundaries.py --repository . --ownership config/architecture/package-ownership.toml --require-main`
  通过（`phase=m03`），`ci/test` 架构回归 114 项通过。
- 未运行 Lint、Release、设备安装或真实外部连接；根目录逐级浏览、首页入口、全屏管理页与跳转
  现场保持 `verification_pending`，本地成功不代表远端 CI 或设备验收通过。

## 2026-09-13 文件管理设置深度优化与统一

状态：进行中。基线 `main / 088d9c840871985739b96c4cb60f061b19231ff7`，初始工作区干净。
本轮授权实现、验证、构建、提交及推送；不安装或操作设备，不修改 libraries/terminal，不新增文件后端。

1. 统一“文件管理器”折叠标题、分组卡片、设置行和选择抽屉，复用下载器与浏览器设置组件。
2. 按七组整理生效范围、当前值和确认文案；启动路径提供快捷填入且保存前校验。
3. 隐藏清单提供搜索、逐项及确认后批量取消隐藏，隐藏入口保留可辨识身份。
4. 历史数量来自原历史所有者；修复清理失败的内存删除标记，验证正在运行的任务保留。
5. 使用类型化面板状态和集中重置函数，检查主题、长内容、无障碍与异步操作生命周期。
6. 定向回归、文档检查、Debug APK 核验后审计精确文件清单，提交候选树并核对远端 main。

依赖为现有 `FileManagerPreferences`、`FileManagerHistoryStore` 与设置组件；保留 Shell 会话所有权。
风险集中在重置保留字段、失败写盘和长内容布局；以本轮提交差异回滚，不迁移或修改实际文件。
设备的深浅色、大字体、键盘、返回和真实存储验收保持 `verification_pending`。

## 2026-09-12 设置页重建、抽屉管理与彩色动作

状态：实现、定向回归与 Debug APK 构建完成；设备 `verification_pending`。基线 `main / 64e416a500d6970b097a443aeaa046607dab6df4`。
当前用户授权本轮完整实现、构建、全部提交并推送 main。保留初始 7 个文件的拖柄自动隐藏与目录大小稳定显示改动，纳入本轮回归。
不安装或操作设备、不更改 libraries/terminal、不新增文件后端。

1. 已核对现有设置、抽屉、ApiPreferences、FileManagerPreferences、Shell 和文件工具所有权。
2. 重建设置页六组信息架构；提供真实偏好、输入校验、清理确认和状态说明。
3. 关闭抽屉拖动；彩色图标；固定入口保护；长按小菜单、编辑、排序、隐藏与恢复。
4. 桌面快捷入口只携带记录标识，由原 Shell 文件会话解析；明确已删除与不支持状态。
5. 定向验证偏好、侧栏投影、生命周期和来源返回，审查架构差异，串行构建 Debug APK。
6. 审计精确允许清单、敏感内容和子模块，提交候选树，执行新鲜克隆检查，推送并核对远端 ref。

详细 UI、文案、默认值、状态逻辑、截图取舍和设备矩阵见[文件管理设计](../../doc-src/architecture/kiyori_file_manager.md)。
主要风险是启动位置误覆盖保留会话、SAF 别名改变后端身份、迟到目录结果和快捷入口生命周期；
分别通过构造期初始化、身份与显示分离、原代际检查和 Shell 一次性请求处理约束。
回滚按本轮提交差异处理；配置向前兼容读取旧偏好，不迁移实际文件。

本地证据（2026-09-12，Asia/Shanghai）：

- 中断恢复后复核设置消费者、入口身份、回收语义和 Shell 会话；补齐开关/单选无障碍状态、
  滚动期间目录核验、关闭会话清理快捷请求，以及旧书签编辑后快捷方式与排序不失效。
- 查证 Material3 1.4.0 的 `NavigationDrawer.kt`：关闭 `gesturesEnabled` 也会禁用遮罩关闭。
  文件左抽屉改为与 AI 同样的显式遮罩与位移动画，无拖动入口；关闭动画结束前保持触摸隔离，
  模态期间隐藏背景无障碍节点，Back 在背景处理器之后注册。
- 最终 `:app:testDebugUnitTest` 定向命令覆盖 `filemanager.*`、`FileManagerPreferencesTest`、
  `KiyoriShellStateTest`、`KiyoriMainIntentDecoderTest`、`KiyoriDesignThemeTest`，
  `--no-daemon --console=plain`：22 套、280 项，0 失败/错误/跳过，`BUILD SUCCESSFUL`（1m42s）。
- 语义消费者与存储路径边界正反例 4 项通过；审阅 Shell 及色彩消费者差异后更新精确记录，
  完整 `check_architecture_boundaries.py --repository . --ownership config/architecture/package-ownership.toml --require-main`
  通过（`phase=m03`）。正式准备检查通过；文档检查 521 文件、0 问题；`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m36s），唯一启动器、脚本代理与播放器打包检查通过。
  `apps/android/build/outputs/apk/debug/app-debug.apk` 生成于 `23:46:29 +08:00`，`488291759` 字节，
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`；V2 单签名、16 KiB ZIP 对齐通过。
  SHA-256：`5AC7D1FAC472CB366EC6BAF1B3B002EDB23391ABD515E2267C46C301EA7C55B3`。
- 交付精确清单 32 文件，包含初始目录大小与拖柄改动；敏感内容、链接/嵌套仓库、异常大文件、
  临时产物与子模块审计无异常，libraries/terminal 固定 gitlink 不变。APK、日志和私有日记不进入提交。
- 未运行 Lint、Release、设备安装或真实外部连接；本地成功不代表远端 CI、桌面快捷方式、
  SAF 权限、深浅色/大字体或触摸现场通过。候选树及远端交付结果以本轮 Git 验证为准。


## 2026-09-12 滑块自动隐藏与目录大小稳定显示

状态：实现、定向回归与 Debug APK 构建完成；设备 `verification_pending`。基线 `main / 64e416a500d6970b097a443aeaa046607dab6df4`，初始工作区干净。
本轮仅修复右侧拖柄与目录大小更新，不提交、不推送、不安装设备；复用现有列表、文件工具与 ViewModel。

1. 拖柄在滚动或拖动时显示，停止 700ms 后用 180ms 淡出；完全隐藏后移除触摸和无障碍节点。
2. 新列表快照复用已知目录大小；滚动不再因缓存时间到期重新统计，也不反复取消正在扫描的目录。
3. 已知大小由前台目录刷新驱动后台核验，单位置最多每 30 秒核验一次；内容没变时保持数值。
   不用父目录修改时间推断深层文件大小。手动刷新及文件管理写入使相关缓存待核验，期间保留上次值。
4. 复核双栏缓存共享、自动刷新不闪占位、深层大小变化、手动刷新与迟到结果；随后串行构建 Debug APK。

风险与回滚：后台核验仍需递归读取元数据，沿用单目录 2 秒超时和 256 项缓存；超时/权限失败明确显示不可用。
本轮差异集中于三处文件管理实现、生命周期回归与对应说明，可按本轮差异撤回；设备检查需覆盖隐藏后点按边缘文件行。

本地证据（2026-09-12）：

- `:app:testDebugUnitTest --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*" --no-daemon --console=plain`
  复跑通过：17 套、165 项，0 失败/错误/跳过，含本轮 4 项新增大小回归。
- 首轮 165 项中历史存储并发测试在 Windows 临时目录 `ATOMIC_MOVE` 报 `AccessDeniedException`；
  本轮未修改历史存储实现或断言，同组复跑未复现；文件占用来源未确定。
- 文档检查 521 个文件、0 问题；`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（3m04s），唯一启动器、脚本代理与播放器打包检查通过。
  APK 生成于 `19:12:45 +08:00`，`490637463` 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`，V2 单签名与 16 KiB ZIP 对齐通过。
  SHA-256：`43A33A20E2A18E1AD7B167810D290134E122DF0095C413851796FF5C00D7CFC8`。
- 最终仅 7 个本轮文件修改，未暂存、提交或推送；libraries/terminal 未变。未运行 Lint、Release、设备或远端验收。

## 2026-09-12 文件交互与全局底部抽屉统一

状态：实现与本地验证完成，设备 `verification_pending`。基线 `main / cc09319c349051012f6894eb4d32dcc2e83da74d`，初始工作区干净。
本轮授权本地实现、验证、提交与推送；不操作设备，不修改 libraries/terminal 或新增文件后端。

1. 统一 AI 与文件管理四个顶栏按钮几何及中性图标；刷新只保留图形反馈，双栏增加贴边可拖动箭头柄。
2. 统一底部抽屉的表面、拉柄、标题与可滚动内容，检查键盘、安全区、长内容和关闭行为。
3. 完善手动隐藏清单与系统隐藏开关、目录大小、工具箱顺序和离开文件页后的悬浮恢复。
4. 定向验证隐藏持久化、导航、刷新/滚动及相关文件管理行为，串行构建 Debug APK。
5. 审查最终允许清单和敏感内容，提交 main、检查候选树，推送并核验远端 ref。

复用 FileManagerViewModel、FileManagerPreferences、Shell 和共享抽屉所有者。
风险集中在触摸冲突、迟到目录结果、隐藏身份和离页生命周期；按本轮提交回滚，手动隐藏不改动文件本体。
真实触摸、主题、大字体、软键盘与存储现场验收保持 `verification_pending`。

本轮证据（2026-09-12，Asia/Shanghai）：

- 四动作槽对齐、AI 中性图标、无文字刷新与阈值触感、可拖动上下箭头柄、棕金色文件恢复球及工具箱顺序已接通。
  共享抽屉统一表面与零阴影，修复逐事件协程竞争和反向甩动方向；文件表单固定标题、正文滚动。
- 手动隐藏按环境/路径隔离并同步双栏，清除隐藏选择，可编辑/取消隐藏；可见本地目录经既有文件检查统计内容大小，
  共用限量缓存、超时和代际保护，不把失败显示为零。设置返回不会复活已关闭的文件会话，写入中不允许关闭恢复球释放会话。
- 最终定向 JVM：27 套、272 项，0 失败/错误/跳过；覆盖文件管理、偏好持久化、Shell、共享抽屉、浏览器布局与主题。
  首轮新增的设置关闭后返回测试失败，返回条件修复后最终命令 `BUILD SUCCESSFUL`（5m09s）。
- 文档检查 521 文件无问题，正式准备检查通过；两份 Shell 哈希按实际差异审阅更新后，完整架构检查 `phase=m03` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain`（6m02s）成功；唯一 Launcher、脚本代理和播放器打包检查通过。
  APK 生成于 `18:30:39 +08:00`，`488291759` 字节，`com.kiyori / 45 / 0.1.0 / arm64-v8a`；V2 单签名与 16 KiB zipalign 通过。
  SHA-256：`391635790530a9fe96cf4b42615b0b16f12836ccc4a20bf2a5757b9ed8aba050`。
- 交付允许清单为 30 个源码、测试、文档与架构记录；libraries/terminal 固定 gitlink 不变，APK/日志/私有日记不进入 Git。
  本地及提交交付与设备验收分别记录；本轮未安装设备、运行 Release 或宣称远端 CI 通过。

## 2026-09-12 顶栏、分列浏览与持久历史

状态：实现与本地验证完成，设备 `verification_pending`。基线 `main / ada31d38613cfaad5302119489b635f514cd6356`，初始工作区干净。
用户已确认方案并授权验证后提交推送；不安装设备、不修改 libraries/terminal、不更换文件后端。

1. 浏览状态：每列独立名称/格式/大小/修改时间过滤、确认应用、独立排序、完整交换与请求代际隔离。
2. 历史：保存最近 20 次搜索与结果快照、最多 100 条文件任务；应用私有原子存储，终态不明不自动重放。
3. 交互：四个顶栏按钮、三个既有底部抽屉、分列弹性下拉刷新、工具箱与进行中/最近任务面板。
4. 验证：过滤边界、窗口互换与迟到请求、历史重建及失败路径、文件管理回归、文档与架构检查，串行 Debug APK。
5. 交付：审查允许文件、敏感数据与子模块，提交 main、检查候选树、推送并核验远端 ref。

依赖原 FileManagerViewModel、目录快照、文件工具与主题，不新增文件执行所有者或依赖。
风险集中在手势冲突、目录/搜索异步发布、历史持久化与批量操作；回滚按本轮提交，保留原文件与回收数据。
真实触摸、字体/主题和设备存储验收单列 `verification_pending`。

本轮证据（2026-09-12，Asia/Shanghai）：

- 顶栏四入口与既有底部抽屉接通；确认过滤、分列排序与完整交换复用原窗格所有者。
  同路径交换额外校验呈现代际，拒绝旧滚动监听写回；手动刷新与横向滑选保持不同手势方向。
- 搜索保存条件与结果快照，打开旧结果先核对存在性；删除记录不被迟到结果恢复。
  文件任务先记录进行中、再更新终态，未知结果不重放；旧单结果回看状态已替换为统一历史。
- 最终定向 JVM：19 套、164 项，0 失败/错误/跳过，覆盖目录/搜索/文件任务生命周期、过滤边界、
  分列排序与交换、历史原子保存/重建/裁切/损坏保护、默认偏好和设置来源导航。
  首轮发现点文件扩展名误匹配及过期源码断言，均已修复；最终命令 4m01s 成功。
- 文档检查 521 文件无问题，正式准备检查与完整架构检查 `phase=m03` 通过。
- `:app:assembleDebug --no-daemon --console=plain` 1m05s 成功，唯一 Launcher、脚本代理与播放器打包校验通过。
  Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，生成于 `17:22:04 +08:00`，488291759 字节，
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`；新过滤、刷新、任务抽屉与历史类已核对进入 DEX。
  SHA-256：`c42a7c2e9417134f88a7116c8ff618a26f0ec745a130dcecf47172f898f035da`。
  APK v2 单签名与 16 KiB zipalign 检查通过。
- 32 个文件进入精确交付清单，未包含 APK、日志、私有日记或 work 检查点；libraries/terminal 不变。
  未安装设备、运行 Release 或宣称远端 CI 通过；弹性手感、键盘/大字体、真实存储和进程重启体验仍需现场验收。

## 2026-09-12 目录执行回归与设置页

状态：实现与本地验证完成，设备 `verification_pending`。基线 `main / e6549a496`，初始工作区干净。

- 截图显示 Shizuku 授权与执行器均可用，但 `LC_ALL=C` 被当作程序启动，返回 `error=2`。
  根因是 Debugger Shell 入口按少数操作符猜测命令语法；改为统一 `/system/bin/sh -c` 执行完整原文，
  清理旧参数拆分和字符串改写，沿用原权限路由、进程生命周期和并发输出读取。
- 目录错误页保留简短说明、重试和详情入口；完整错误可滚动、选择和复制，避免双栏被诊断长文本撑满。
- 设置首页的文件管理器接通专属子页，持久化隐藏项、排序方式/方向、列表大小；与双栏快捷操作共用
  `FileManagerPreferences`，设置往返保留会话，权限子页遵循来源返回，回收站规则明确可读。
- 不改变全局权限选择，不安装设备、不增加自动降级；回滚以本轮差异为边界，既有回收数据不变。
- 验证计划：模拟 Shizuku 进程的真实 argv、退出码，偏好保存/重建与双栏同步，文件管理器及设置导航回归，
  文档与架构检查，串行 Debug APK 构建；手机目录读取与视觉仍需现场验收。

本轮证据（2026-09-12，Asia/Shanghai）：

- 定向 JVM 回归 23 套、279 项，0 失败/错误/跳过；覆盖实际 Shizuku `newProcess` 参数、非零退出码、
  持久化重建、双栏同步及设置来源返回。首轮唯一失败为“文件管理器必须为空入口”的旧断言，已按新行为更新。
- 文档检查 521 文件无问题、正式准备与完整架构检查（`phase=m03`）通过；架构记录精确增加偏好存储及设置接线。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 1m42s 成功，唯一 Launcher、脚本代理与播放器打包校验通过。
  APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，生成于 `15:23:39 +08:00`，488291759 字节，
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`；新设置页、偏好存储和错误详情类已实际进入 DEX。
  SHA-256：`e55db28c41fea96a8e9abb26d11d70744eff20a6ccd5d72599b050376cad1382`。
- 29 个文件进入精确交付清单，APK、日志、日记和 work 检查点不进入 Git，libraries/terminal 未修改。
  未安装设备或运行 Release；手机共享目录读取、Shizuku 受限路径、设置持久化及浅深色/大字体效果仍待复测。

## 2026-09-12 底部操作与回收站可靠性完善

状态：本轮实现与本地验证完成，设备 `verification_pending`。基线 `main / 8842cab2cb7798205ef477a788f23112d226aaf7`，父仓库与 libraries/terminal 初始干净。
本轮授权实现、验证后提交推送；设备安装与操作不在授权范围内。

1. 删除与回收：检查 Android 文件属性、回收隔离、恢复、永久删除及损坏记录；以数据保留和明确结果为验收标准。
2. 复制、移动与粘贴：统一可用位置与目标校验，冻结批次与剪贴板身份，严格识别结果，未知状态停止后续操作。
3. 交互：保留五列菜单与现有主题，精简确认信息，明确来源/目标、进度、停止及逐项结果，接通结果与回收站导航。
4. 验证交付：定向文件操作与 ViewModel 回归、文档和差异检查、串行 Debug APK 构建；审计精确文件清单后提交并核对远端。

用户截图确认共享目录回收到 Android/data 专属目录返回跨文件系统错误；共享回收根已按卷调整。
用户追加 Shizuku 授权后看不到 data 目录：修复文件工具注册时冻结权限、普通枚举失败假空目录、
特权目录路径引用与宿主私有路径前缀误匹配。系统 `/data` 与共享 `Android/data` 的现场权限边界分别验证。

依赖原 `FileManagerViewModel`、标准文件工具与原子不覆盖原语，不新建存储后端，不升级依赖。
风险集中在部分成功、外部并发变化和 Android 文件系统差异；回滚以本轮提交为边界，既有回收记录保持兼容。
真机删除症状、深浅色/大字体/横屏、权限及存储介质验收继续标记 `verification_pending`。

本轮交付与证据（2026-09-12，Asia/Shanghai）：

- 共享回收避开 Android/data 挂载边界，保留旧回收记录；恢复核对指纹，永久删除兼容 Android 创建时间投影。
  损坏记录和不可访问存储分别可见，元数据读取限制 64 KiB，单条恢复不反复扫描全站。
- 精简删除/恢复/永久删除确认与结果页，真实错误优先、复制详情、回收站跳转及最近操作回看；批量任务支持当前项后停止。
  复制/移动提供来源目标卡片、目标预检与待粘贴条；固定来源栏和剪贴板版本，未知结果及残留内容停止后续项。
- Shizuku 权限在调用时解析，修复授权后沿用旧身份、枚举失败显示为空目录，以及目录引用和宿主路径前缀边界。
- `:app:testDebugUnitTest` 的文件管理器、本地文件操作及权限路由筛选：24 套、228 项，0 失败/错误/跳过。
  初次编译缺少导入、旧测试的字符串成功模拟和过期目标预期已修复；最终定向命令 1m41s 成功。
- 文档检查 521 文件无问题、正式准备检查、最终完整架构检查（`phase=m03`）和差异检查均通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 4m30s 成功；唯一 Launcher、脚本代理与播放器打包验证通过。
  APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，生成于 `2026-09-12 14:42:41 +08:00`，488291759 字节，
  `com.kiyori / 45 / 0.1.0 / arm64-v8a`；V2 单签名和 16 KiB zipalign 通过，包含 `libkiyori_fileops.so`。
  SHA-256：`bbc393607bc428e6c59e3ed62d0558ba6ac3879279f8bc3de42d2cca7aaedd0e`。
- 交付允许清单为 29 个源码、测试与文档文件，目标为 `main`；APK、日志与 work 检查点不纳入 Git，libraries/terminal 未修改。
  设备安装、Release 和远端 CI 未执行；手机上的删除/恢复/永久删除、Shizuku data 浏览及 UI 现场验收仍待进行。

## 2026-09-11 菜单、双栏与回收站完善

状态：`in_progress`。本轮在 `main / 934ee797` 及已有未提交改动上增量开发，保留既有选择、滑动、主题和 Shell 会话。

1. 紧凑存储抽屉：行高、图标字号对齐文件列表；路径按实际宽度左省略；补齐路径、真实容量与进度；修复遮罩事件穿透。
2. 菜单操作：固定来源窗格与对象；核对全部按钮、批量操作、目标选择、确认、重复提交、失败及结果呈现。
3. 回收站：复用既有回收存储，双栏统一浏览全部记录；普通删除进入回收站，恢复不覆盖，彻底删除单独确认。
4. 验证：文件管理器与回收站数据完整性定向测试，差异检查，串行 `:app:assembleDebug` 并核验 APK。

不提交、不推送、不操作设备、不升级依赖。数据操作必须保留不覆盖与未知结果不重试合同；设备视觉、手势和真实存储仍需现场验收。

## 当前目标：原创产品化（2026-09-10）

状态：`in_progress`。当前用户要求以专业文件管理能力为目标，完整重做 UI、按钮、文案和交互；
此前截图复刻约束被本次原创设计取代。目录名保留以维持已有链接，本文仍为唯一阶段状态源。
下文旧实现和 APK 记录属于历史证据，不能代表新方案已完成。

详细目标、用户旅程、功能清单、架构、风险与验收见[内置文件管理器设计](../../doc-src/architecture/kiyori_file_manager.md)。
开发基线：`main` / `213be2b3663749daf600af85228565669a269f8b`，初始工作区干净。

| 阶段 | 状态 | 当前范围与下一验收 |
| --- | --- | --- |
| M1 原创基础 | verification_pending | 首轮主题工具栏、位置标签、新建/搜索状态修复与实际长按动作已实现；25 项测试和 Debug APK 通过，设备 UI 待验收 |
| M2 可靠文件操作 | in_progress | 不覆盖复制、同卷移动、清单确认删除、重命名和空项目新建已实现；120项定向测试通过，跨文件系统移动、替换及持久恢复继续开发 |
| M3 浏览与发现 | in_progress | 固定双位置、排序筛选、书签与统一高级搜索已实现；整行滑动、点击反馈、滚动指示与导航等分已接线，各轮证据见下文，最近位置和现场体验待完善 |
| M4 存储访问 | in_progress | 五类折叠抽屉、根目录/内部存储/Linux、SAF 位置与网络配置已接线；各环境权限、可移动存储和真实服务待验收 |
| M5 内容与归档 | in_progress | 手机音视频、图片、UTF-8 编辑另存、属性哈希、ZIP 创建/安全解压和系统分享已接入；原地保存、多编码、大文件及更多归档格式待完善 |
| M6 批量工具 | in_progress | 本地回收站、恢复和永久删除已实现并通过定向测试；重命名预演、比较、去重和容量分析待开发 |
| M7 扩展协作 | in_progress | AI 文件入口、应用内双球共存、工作区目录和五类网络目录客户端已接入；远程读写、系统级文件悬浮球和完整会话重建待完善 |
| M8 完整收口 | planned | 性能、无障碍、全流程验收、最终提交推送 |

首轮确认问题：长按菜单业务为空；旧粘贴读取可变剪贴板且忽略源删除失败；创建完成会请求旧路径；
搜索没有取消/代际，结果跳转使用当时活动环境；名称未经路径穿越校验；固定弹窗与硬编码颜色不适配主题。
按风险先消除会导致错误位置或数据误操作的根因。文件工具仍为唯一执行入口，不增加第二后端。

本轮（M3j）已获授权：实现后审计全部累计修改，提交推送 `main`；每轮生成 APK。
设备、安装与真实网络存储服务器未获具体操作授权，现场验收保持 `verification_pending`。

### M3n 选择归零退出与独立滑动区间（2026-09-11）

- 状态：实现与本地验证完成，设备 `verification_pending`；保留 `main/934ee7978` 上全部既有工作。本轮修正 M3m 的模式退出与区间起点语义。
- 用户补充：点击取消全部选择后立即恢复打开；完成一个区间后，下一次滑动决定新区间首项。
- 方案：模式直接投影原窗格选择集合，删除独立模式状态；点击清空时释放锚点，滑动到另一项完成区间后也释放锚点。
  重复滑动同一起点保持选中；已选文件可作为新区间首项，旧区间选择保留。
- 范围与验收：ViewModel、交互回归和文档；验证归零后打开、相隔区间不误选空缺、反向/重叠区间与两栏隔离，再串行构建核验 Debug APK。
- 风险与回滚：只撤回本轮精确差异，不改视觉/文件后端、不提交推送或操作设备；设备触摸另行验收。
- 验证：文件管理器 12 套 122 项 JVM 测试通过，0 失败/错误/跳过；516 文件文档检查和差异检查通过。
  串行 `:app:assembleDebug --no-daemon --console=plain` 1m49s 成功，Launcher、脚本代理与播放器运行时打包验证通过。
- APK：`2026-09-11 02:28:32 +08:00`，488231589 字节，`com.kiyori / 45 / 0.1.0`；V2 单签名与 16 KiB zipalign 通过。
  SHA-256：`700B5DFABD3D3DD5C6D8858F21A370C35BA0099EA12598B3A8E6AB4AB059B295`。
  真机点击取消最后一项、相隔区间、已选项作为新起点及反向滑动仍待现场验收。

### M3m 滑动区间选择与点击模式（2026-09-11，退出与区间语义已由 M3n 修正）

- 状态：实现与本地验证完成，设备 `verification_pending`；基线 `main/934ee7978`，保留已有未提交界面与文档修改，不提交推送或操作设备。
- 目标：首次左右滑动进入选择模式，滑动幂等选中并按首次锚点将可见区间并入选择；点击切换，零选中仍保留模式，Back 清空两栏并恢复打开。
- 实现范围：原 ViewModel 的窗格模式与回退、Screen 点击/滑动接线、双栏语义；保留原文件工具、显式导航/菜单及手势距离。
- 阶段：核对调用链 → 修复唯一状态所有者和接线 → 回归点击、重复滑动、区间混合选中、两栏/刷新/Back → 串行 Debug APK。
- 风险与回滚：不得误打开或让旧目录选择参与操作，模式与锚点按窗格隔离；回滚仅限本轮精确差异，设备触摸另行验收。
- 验收：文件管理器定向 JVM 测试、文档检查、差异检查与 `:app:assembleDebug --no-daemon --console=plain`，核对最终 APK 元数据与哈希。
- 本地证据：`:app:testDebugUnitTest --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*" --no-daemon --console=plain`
  通过，12 套 121 项，0 失败/错误/跳过；包含 7 项新增交互回归。正式准备、516 文件文档检查及差异检查通过。
- 串行 Debug 构建 52 秒成功；唯一 Launcher、脚本代理和播放器运行时打包验证通过。APK 时间为
  `2026-09-11 02:16:22 +08:00`，488231589 字节，`com.kiyori / 45 / 0.1.0`，V2 单签名和 16 KiB zipalign 通过。
  SHA-256：`70BF03D031BAB5EF5710209BBEEBC9BFAC21F4EE822235C90FFDF16EB3CAF1E3`。
- 待验收：真机左右滑动、重复滑动、含已选项的区间、点击归零与系统 Back；未安装 APK，未运行 Release 或远端 CI。

### M3l 二级工具箱与跨页面入口（2026-09-11）

- 状态：实现与定向测试通过，真机 `verification_pending`；基线 `main/934ee7978`，保留 M3k 的 19 项未提交改动。本轮不提交推送或操作设备。
- AI 顶栏顺序为网页浏览器、文件管理器、终端、对话详情；文件入口与悬浮球使用紫色线性 Folder。
- 文件一级菜单第三行为全选/全不选、反选、打开方式、加书签、加工作区；工具箱不依赖文件选择。
  二级工具箱第一行显示 AI对话、浏览器，其余槽位留空；固定三行五列，无第四行和全屏展开锚点。
- 浏览器一级菜单第三行为无痕模式、阅读模式、查看源码、标记广告、网站配置。二级工具箱为
  AI对话、文件管理、密码管理、网页翻译、网页朗读 / 页内查找、保存网页、保存PDF、添加桌面。
- 进入二级菜单替换一级菜单，返回直接关闭二级菜单；选择状态保持，原 Shell/WebSession 继续持有导航与会话。
- 用户确认翻译本轮置灰并标明未接入；网页工具复用既有活动 WebView，正文阅读/朗读限制 120000 字符，
  MHTML 通过系统文档选择器保存，PDF 通过系统打印面板，桌面快捷方式由系统确认；真实设备能力另行验收。
- 验收：固定槽位、菜单身份色及对比度、浏览器 Back 与文件选择接线、Shell 导航定向测试；
  架构快照审阅、完整架构检查和串行 Debug 构建；回滚只针对本轮 Git 差异，不覆盖 M3k。
- 本地证据（2026-09-11）：99 项定向 JVM 测试全部通过，0 失败/错误/跳过；主题消费者四项正反例通过，
  完整架构检查 `phase=m03, errors=[]`，正式准备与文档检查通过。
- 补充修复：两行菜单文案显式使用浏览器同款 12sp 行高；MHTML 保存使用可取消回调桥，异常和晚到回调
  均清理临时文件。跨页面恢复和密码设置来源保持由新增两项 Shell 回归测试覆盖。
- 最终 `:app:assembleDebug --no-daemon --console=plain` 成功，APK 时间为 2026-09-11 00:33:58（Asia/Shanghai），
  大小 488464608 字节，SHA-256 `39BD75FCCC1F465675FBDDD3A83B07E0D058B28C2C19FDEEBD0147234F95550D`。
  包名 `com.kiyori`、版本 `45 / 0.1.0`；V2 签名、`zipalign -c -P 16 4` 和新增工具箱/网页工具 DEX 存在性通过。
  真机菜单动画、两行文字/大字体、双球恢复、WebView 导出/打印/朗读与 Launcher 验收仍待进行。

### M3k 栏几何与设置返回稳定（2026-09-10）

- 状态：实现与本地测试/构建完成，真机 `verification_pending`；基线 `main/934ee7978`，开始工作区干净；本轮不提交推送。
- 目标：第一栏与 AI 默认 TopAppBar 同高，去掉环境副标题和搜索按钮底色；上下栏使用浏览器白色主题背景。
  第二栏共用 AI 的 36dp 内容与上下各 2dp 留白、surfaceVariant 20% 叠色；底栏沿用浏览器 50dp 内容高度。
- 抽屉标题共用品牌 Text、字重和 24+6dp 顶部留白；滚动滑块固定 24dp，仅位置随进度变化，短视口内裁限。
- 根因修复：文件页退出 Shell 的通用 AnimatedVisibility 层，设置返回和最小化恢复直接呈现原工作表面。
  原 ViewModel、来源与保存状态继续复用；通用搜索页保留原动画。
- 验收：滚动固定长度/首尾/短视口、设置返回与悬浮恢复策略的定向测试；完整架构检查及 Debug 构建。
  真机几何、系统栏、字号与设置往返仍需现场核验；回滚以本轮精确 Git 差异为边界。
- 本地证据：两套 87 项 JVM 测试，0 失败/错误/跳过；主题消费者两项架构正反例通过。
  完整架构检查最终通过，`errors=[]`；Shell 哈希及共用标题/主题消费者按已审阅差异精确更新。
  正式准备与 513 文件文档检查通过；串行 Debug 构建 2m22s 成功，Launcher/脚本代理/播放器打包验证通过。
- APK：2026-09-10T23:26:14+08:00，485732000 bytes，`com.kiyori / 45 / 0.1.0`；
  SHA-256 `5A08F2A28CCDB2F05743E1B95AE365DDC5BF657E9C8D32DB16E23AA49249987A`。
  V2 单签名、16 KiB zipalign、DEX 共用标题及几何常量核验通过。未操作设备或远端。

### M3j 浏览器交互统一与存储工作区整合（2026-09-10）

- 状态：实现与本地验证完成，设备与真实网络服务保持 `verification_pending`；基线 `main/213be2b`，保留前轮 81 个修改/未跟踪路径。
- 目标：共用浏览器底栏尺寸和无文字灰黑图标；固定三行五列动作及第四行关闭/收起/设置；
  设置来源保持、文件会话最小化、AI 顶栏文件入口；存储抽屉五类折叠、工作区与网络位置。
- 方案：Shell 唯一持有文件会话生命周期，仍复用 FileManagerViewModel、AIToolHandler、ApiPreferences；
  浏览器与文件球共用绘制组件、独立会话，菜单复用浏览器全部身份色；新增归档操作通过原文件工具入口。
- 阶段：基础 UI → 导航与会话 → 抽屉/实际动作 → 定向状态与文件安全测试 → 串行 Debug → 精确暂存审计与推送。
- 风险与验收：目录选择/滚动不能被设置往返清空；网络环境不能误落到 Android 路径；解压越界、冲突、
  回收恢复与跨卷失败必须保留数据；新增状态需覆盖保存恢复；设备动效与真实协议握手另行验收。
- 回滚边界：保持现有脏树，回退仅针对本轮差异；不重置、不清理工作区，不修改 libraries/terminal 子模块。

#### M3j 本地交付证据

- 累计文件管理/本地文件安全/网络目录/壳导航 23 套 271 项测试，0 失败、错误、跳过；
  最后网络目录预算和逐项读取修正后 7 项网络测试再次通过。架构主题/存储 8 项正反例通过。
- 修复单击在已有选择时误勾选、设置嵌套覆盖返回来源、回收后源变化、截断 ZIP 接受、
  FTP 无界行读取和网络目录无总预算等边界；新增未实现网络操作的统一拒绝分流。
- 完整架构检查、正式准备、513 文件文档检查和最终暂存空白检查通过。
  架构变动与历史快照遗漏核对见[控制面说明](../../../config/architecture/README.md)。
- 最终 Debug 构建成功，唯一 Launcher、脚本代理与播放器运行时打包检查通过。
  APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，时间 `2026-09-10T22:56:04.079310+08:00`，`488444931` bytes，
  `com.kiyori / 45 / 0.1.0 / minSdk 26 / targetSdk 34 / compileSdk 37`；
  SHA-256 `2F80921D8251A0E15BCF12135EA660239FD873B3693459751BD1798FC768C423`。Android Debug V2 单 signer、16 KiB zipalign 和文件 JNI PT_LOAD 对齐通过，
  DEX 含新会话、网络目录、回收和解压实现。
- 审计允许清单 117 路径，排除 work、构建产物与凭据；libraries/terminal gitlink 未修改。
  本轮按用户授权提交推送 main，具体提交和远端核验结果以 Git 及交付回复为准。
- 现场边界：网络只支持连接/目录浏览，远程文件打开与写入未实现；文件球仅在应用内显示，
  与浏览器共享图案、几何和手势但不创建系统级窗口；配置变化/进程重建完整文件工作恢复仍待完善。
  真实设备、服务器、Release、远端 CI 未作为本地通过项。

### M3i 菜单第四行动作与底栏入口（2026-09-10）

- 目标：第四行删除文字，使用浏览器同款“关闭/收起/设置”图标按钮与2:1:2槽位；
  底栏第5项从上一级改为菜单，打开时保留当前两栏选择。
- 实现：直接复用浏览器 BottomMenuAction、图标和布局常量；关闭退出文件管理器，收起只卸载菜单，
  设置通过Shell或旧工具路由进入设置首页。关闭/设置保留文件写入中退出保护。
- 选择逻辑：底栏入口捕获活动栏已选对象，无选择时清除旧长按对象并置灰依赖文件的操作；
  全选、粘贴、传输任务和导航仍可访问，菜单开关不清除两栏选择。
- 验证：菜单选择/页面接线21项和设置导航1项定向测试通过，0失败/错误/跳过；
  Kotlin编译、正式准备、513文件文档检查和差异检查通过。串行Debug构建1m成功，Launcher和运行时打包检查通过。
- 本轮追加：用户要求移除双栏滚动条的整列阴影轨道；已只保留位置滑块，保留原淡入淡出与滚动计算。
- APK：2026-09-10 21:04:46 +08:00，488444931 bytes，`com.kiyori / 45 / 0.1.0`；
  SHA-256 `F0E77CC3CD0957A82FFB53E981BE7BE3830FB18D98C0B251BD9CD6B1943B02CC`。
  V2单签名、16 KiB对齐和DEX菜单入口核验通过。本地交付完成，设备验收 `verification_pending`。
  main/213be2b，81个累计改动路径，无暂存、未提交推送，libraries/terminal干净，未操作设备。

### M3h 点击反馈、无加载闪烁与双栏滚动指示（2026-09-10）

- 目标：统计采用英文冒号加空格，文件行点击有阴影反馈，目录进入/返回不闪现加载图标或顶部进度条，
  每栏滚动时右侧显示贯穿可视高度的轨道与位置滑块。
- 实现：行点击使用现有组合生命周期保留80 ms反馈，去重并在离开组合时取消；横滑不叠加按压阴影。
  加载不绘制空目录提示，完成后才显示空目录或错误。滚动条消费原有 LazyListState 的 ScrollIndicatorState，
  无第二位置状态、无触摸拦截；停止700 ms后淡出，滑块限制最小尺寸并在首尾吸附。
- 范围与验证：仅 UI、滚动几何计算和文档；定向验证小窗口、首尾、超大范围及未测量状态，
  然后串行构建核验Debug APK。保留后台与文件操作逻辑，不提交推送或操作设备。
- 验证：滚动几何与页面接线共2套件11项定向测试，0失败/错误/跳过；Kotlin编译、正式准备、
  513文件文档检查及差异检查通过。串行Debug构建成功（1m 1s），Launcher和运行时打包检查通过。
- APK：2026-09-10 20:36:54 +08:00，488444931 bytes，`com.kiyori / 45 / 0.1.0`；
  SHA-256 `D46D36F6E608E6A6AB9DE8B8B07A01DB5AF1559D8A1923A5D7B3B2054B2433B0`。
  V2单签名、16 KiB对齐通过，DEX已确认滚动指示组件与几何类存在。
- 状态：本地实现与验证完成，实际视觉与触摸保持 `verification_pending`。未提交推送或操作设备。

### M3g 恢复独立位置行与淡灰内阴影（2026-09-10）

- 用户纠正：M3f 不应将存储位置按钮和路径合并到顶栏。恢复原标题/环境、搜索、浏览选项，
  下方单独保留存储按钮与路径/统计区域；不恢复刷新按钮、A/B 行或选择操作条。
- 删除活动栏蓝色描边，改为仅非活动栏内侧 6 dp、6.5% 透明度的中性灰渐隐阴影；
  描绘不占布局宽度，选择、手势、文件操作与自动刷新逻辑保持。
- 范围为两个 UI 组件及对应文档；通过差异审阅和串行 Debug 构建验证，设备视觉仍待验收。
- 验证：串行 Debug 构建成功（1m 40s），唯一 Launcher、脚本代理与播放器打包检查通过；
  文档513文件0问题、差异检查通过。纯视觉修正未重跑单元测试，真实视觉仍为 `verification_pending`。
- APK：2026-09-10 20:19:32 +08:00，488444931 bytes，`com.kiyori / 45 / 0.1.0`；
  SHA-256 `D405E10A68AB6CDD39CC2EC0093AE045A9C93B8B94C0FFAFF0488683B3F57ED0`，V2 单签名与16 KiB对齐通过。
  未提交推送或操作设备，main/213be2b及既有工作保留。

### M3f 固定双栏与稳定选择布局（2026-09-10）

- 目标与范围：永久左右双栏、两行顶部、五等分底栏；删除布局选择、A/B 行和选择操作条。
  文件图标保留、文件名最多四行、秒级时间和两位小数大小同行、对称滑动、浏览器五列长按菜单。
- 方案：复用现有 ViewModel/文件工具与浏览器菜单几何；活动栏内侧描边不挤占宽度；
  剪贴板粘贴和传输记录迁入浏览选项/长按菜单，复制移动冻结批次与目标。
- 风险与验收：窄屏元数据需测量缩小字号；前台每 3 秒刷新，跳过在途加载、写入和长按菜单，
  静默加载保留布局与选择并校验代际。定向测试覆盖刷新竞争与选择批次，串行构建核验 APK。
- 授权与回滚：仅本地源码/文档/验证，保留全部既有工作，不提交推送或操作设备；
  本轮基线保存于忽略的 `work/fixed_dual_baseline.json`，按文件恢复本轮差异。
- 已交付：永久等宽双栏，活动栏内侧描边；路径操作行加统计行，选中仅改变行背景与数量。
  文件名最多四行，左侧 30 dp 图标保留，右侧秒级时间与两位小数大小同行，按实际宽度适配字号；
  滑动上限为左侧内边距加图标宽度，两侧一致。长按使用浏览器同高三行五列菜单且不能上拉展开。
- 修复：触摸激活另一栏不重启手势监听；后台刷新不触发同目录滚动恢复；
  容量读取跟随活动路径，异常显示不可用，Linux/SAF 不冒用手机容量；菜单只绘制一层遮罩。
  长按已选项目的复制/移动处理当前栏整组选择，未选项目仍单独处理；传输确认和结果入口完整保留。
- 本地验证（2026-09-10）：文件管理器定向 JVM 11 套件 / 106 项，0 失败、错误或跳过；
  Kotlin 编译、正式准备、513 文件文档检查及 `git diff --check` 通过。
  串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 1s），唯一 Launcher、
  脚本代理和播放器打包检查通过。Debug V2 单签名与 16 KiB ZIP 对齐通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，488444931 bytes，2026-09-10 20:08:55 +08:00；
  SHA-256 `35C8D47EC9B9D30A4C7DE8FE5CBB2739A3B6C6DAA2BE07C30EB93E74068F42B3`，
  `com.kiyori / 45 / 0.1.0`。DEX 已核对元数据组件、自动刷新入口、整行回弹及旧布局枚举移除。
- 状态：实现与本地验证完成，设备显示、手势与文件操作保持 `verification_pending`；
  尤其需检查窄屏元数据字号和大目录周期刷新成本。main/213be2b，累计73个改动路径，无暂存、无提交推送，libraries/terminal 干净。

### M3e 整行滑动与统一高级搜索（2026-09-10）

- 目标：整行横向滑动、第三行 A/B 全宽等分，移除独立筛选按钮；底栏五等分且新建与其他按钮同样式。
- 搜索：统一顶栏入口，默认当前目录，支持递归、名称包含/通配符/正则、大小预设/自定义、时间预设/自定义、
  文本内容、大小写和隐藏项；表单与结果继续由 FileManagerViewModel 持有，执行复用 find_files 的显式模式。
- 风险：正则耗时、UTF-8/大文件、部分权限与超限、取消后旧结果、筛选残留及双栏滑动侵入另一栏。
  本地搜索需限制扫描/结果/内容读取并公开限制；Linux/SAF 保留旧名称搜索，未实现的高级条件明确拒绝。
- 回滚参考：`work/file_manager_search_baseline.json` 保存此前源码文档；开始时 main/213be2b，64个改动路径，均保留。
- 验收：后端临时目录与正则预算、表单范围、状态代际/结果定位测试；差异和文档检查；串行 Debug APK 与产物核验。
  不提交推送、不操作设备，触摸、动画、大字体和真实权限保持 verification_pending。
- 已实现整行位移/回弹与窗格裁切，A/B 各占一半并增加活动下划线，底栏五项同宽同样式；
  统一搜索抽屉、高级条件、一次元数据结果、部分限制提示、结果类型定位和搜索图标筛选提示点。
- 主动修复原大小写参数错配、Linux 层写死递归/大小写、隐藏结果定位不可见、旧筛选入口移除后的提示文案。
- `:app:compileDebugKotlin` 通过；定向 JVM 测试 125 项通过，0 失败/错误/跳过；新增 24 项验证
  （后端12、表单5、状态6、布局接线1），最终日志 `work/file_manager_search_tests.log`。
- 正式开发准备 PASS、文档513文件0问题、差异空白检查通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（7m24s），唯一 Launcher、脚本代理和播放器打包检查通过。
  `apps/android/build/outputs/apk/debug/app-debug.apk` 为 488444931 bytes，2026-09-10 18:54:54 +08:00，SHA-256
  `757BCC64927CC93D0E5C1AB65322AC9E7B8BC758ABFDC68F49D7E6F49B01F0C7`。
  `com.kiyori / 45 / 0.1.0`、Android Debug V2 单签名及 16 KiB ZIP 对齐通过，已在 DEX 核对搜索类、表单与整行回弹标识。
- 本轮新增6个 Kotlin 文件、修改16个既有源码/文档，基线全部保留；main/213be2b，累计70个改动/未跟踪路径，
  无暂存内容、libraries/terminal 干净，未提交推送或操作设备。本轮实现与本地验证完成，设备体验保持 verification_pending。
- 后续优先搜索结果分页/增量进度、大目录真实性能与更多文本编码，以及 Linux/SAF 高级搜索。
  现场重点验证双向整行拖动与取消、两栏边界、键盘/大字体下的高级搜索、各环境权限和取消响应。

### M2d / M3d / M5b 长按九项操作（2026-09-10）

- 目标：九项真实长按动作，单/双位置统一复制移动目标选择，复用现有状态、工具和偏好存储。
- 已实现：三列主题动作网格；单位置浏览目标/双位置另一位置快捷选择，完整来源与目标确认；
  同卷原子不覆盖移动、清单复查和隔离删除、ZIP 创建、属性/流式 SHA-256、系统分享及普通持久书签。
- 风险与边界：移动跨文件系统拒绝；永久删除无回收站，失败残留可见；元数据树不是内容快照；
  ZIP 不包含解压；严格动作限手机路径，Linux/SAF 后续开发；进程恢复与真实设备权限仍待验收。
- 主动修复：属性重读失败不复用旧删除清单；无结构化压缩/移动结果不报告成功、不触发分享；
  切换目录不改变操作源，重复提交与执行中退出受保护，剪切结果不清除后来替换的剪贴板。
  首轮 120 项测试发现 NIO `fileKey()` 为空导致指纹计算异常，已修复可空语义并纳入创建时间校验；
  旧“剪切一律拒绝”合同已改为验证原子移动失败保留源、不调用复制或删除；修正测试类型引用后完整定向复测通过。
- 回滚参考：`work/file_manager_actions_baseline.json` 保留此前 57 个改动路径中的源码/文档快照，
  本轮 `ApiPreferences.kt` 原为干净文件，其变更以 Git diff 核对。不回退此前实现。
- 最终定向测试 120 项通过，0 失败/错误/跳过（文件管理器 90、管理操作后端 11、不覆盖复制 13、重命名 6），
  本轮新增 22 项行为测试；`work/file_manager_actions_tests_verified.log` 为最终通过日志。
- 正式开发准备 PASS、文档 513 文件 0 问题、`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（4m30s），唯一 Launcher、脚本代理和播放器打包检查通过。
  `apps/android/build/outputs/apk/debug/app-debug.apk` 为 488444832 bytes，2026-09-10 18:07:46 +08:00，SHA-256
  `9FE67FB45AA807253194C229813445E1C3240EB60B6E3F30C95726E647A9E4CF`。
  `com.kiyori / 45 / 0.1.0`、Android Debug V2 单签名及 16 KiB ZIP 对齐通过；DEX 中已核对本轮新增类和书签键。
- 本轮 6 个新增 Kotlin 文件，基线既有改动保留；`main / 213be2b3663749daf600af85228565669a269f8b`，
  累计 64 个改动/未跟踪路径，无暂存内容，libraries/terminal 干净。未提交、推送或操作设备。
- 设备现场密度、菜单/Back、真实文件系统、分享选择器与书签重启恢复保持 `verification_pending`。
- 本轮实现与本地验证完成，整体项目仍在进行。后续优先跨文件系统移动的持久恢复、Linux/SAF 能力边界、
  文本原地保存与归档解压；设备验收覆盖双位置目标确认、删除残留提示和取消系统分享后返回。

### M3c / M5a 截图反馈增量（2026-09-10）

- 目标：压缩标题、路径与位置栏；取消窗格外框和多余间距；双位置完整显示时间与大小。
- 存储使用限宽模态左抽屉，浏览选项与长按动作复用浏览器三态抽屉；明确关闭、Back 和选择手势。
- 普通文件点击接入已有播放器与文本编辑组件；读取、编辑状态和工具调用保留现有所有者。
- 风险：窄屏大字体换行、滑动与纵向滚动竞争、晚到读取与未保存草稿、内容打开的环境区别。
- 回滚参考：本轮前工作区快照保存在忽略的 `work/file_manager_compact_baseline.json`，不回退此前成果。
- 验收：相关行为测试、差异检查、串行 Debug APK 与产物核验；设备操作未执行，现场状态保持待验证。
- 已实现：标题与路径紧凑化、A/B 合并单行、无窗格外框与大缝隙，单/双位置行高最低 56/52 dp，
  双位置完整时间和大小分别使用整栏宽度。左右滑动切换单项，普通点击打开，选择模式内点击勾选。
- 存储侧抽屉复用 AI 宽度计算；浏览选项和上下文菜单复用浏览器三态底部抽屉，动作等待关闭动画。
- 手机文件音视频复用 PlayerSession，图片复用可缩放 WorkspaceImagePreview，文本复用 CodeEditor。
  有界严格 UTF-8 读取与另存副本经过现有工具，1 MiB 上限；原文件不覆盖，未知保存禁止重试。
- 定向测试最终 92 项通过（文件管理器 79、文本读写 8、原空项目新建 5），失败/错误/跳过均 0；
  新增 16 项行为测试。首轮源码断言与运行中修改的 Back 条件不一致，冻结代码后完整复测通过。
- 正式开发准备 PASS，文档检查 513 文件 0 问题，`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（5m19s）；APK 为
  `apps/android/build/outputs/apk/debug/app-debug.apk`，488444350 bytes，2026-09-10 17:26:02 +08:00，SHA-256
  `E536FB72BC23F50BE44524461D61F8508D222EC50B5BF284BBA742DCAA5FDA20`。
  `com.kiyori / 45 / 0.1.0`、唯一 Launcher、脚本代理及播放器打包检查、V2 单签名与 16 KiB ZIP 对齐通过。
- 本轮实现与本地验证完成；`main / 213be2b3663749daf600af85228565669a269f8b`，累计 57 个改动/未跟踪路径，
  新增 5 个 Kotlin 文件；已有改动保留，未暂存，libraries/terminal 工作区干净。
- 设备上的密度、抽屉动画/Back、横屏/大字体、真实播放与文本保存仍为 `verification_pending`。
  本轮无提交、推送、安装或设备操作；后续优先补原地编辑保存契约、Linux/SAF 打开以及存储访问恢复。

### M1 本地证据（2026-09-10）

- 顶栏、位置标签、底部文字动作、新建类型选择和长按主题弹层重新组织，不再使用截图的窗口偏移、
  禁用背景遮罩、固定弹窗高度和深色硬编码栏。长按实际支持选择、查看名称/大小/路径和复制路径；
  尚未接入的危险动作不显示空按钮。双位置分别提供加载状态和错误重试。
- 创建阻止路径穿越与重复提交，捕获打开弹窗时的位置，失败保留输入；结果不改变用户后来进入的目录。
- 搜索独立进度、取消、结果代际与原环境跳转；移除逐条元数据请求，空搜索文案不再误用“没有包”。
  文件类型元数据、结果分页和高级筛选仍待后续阶段完善。
- `:app:compileDebugKotlin`、`:app:testDebugUnitTest --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*"`
  通过；25 项测试，0 失败、0 错误、0 跳过。7 项新行为测试覆盖名称、重复提交、创建位置、失败保留、
  晚到搜索、取消和原环境跳转。原目录生命周期与导航的 13 项行为测试全部保留并通过。
- `check_formal_readiness.py --repository . --require-main`：PASS；`check_documentation.py --repository . --write-catalogs`：
  513 个文件、0 问题；`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功，唯一 Launcher、脚本代理、播放器打包检查通过。
  `apps/android/build/outputs/apk/debug/app-debug.apk` 为 `485731920` bytes，SHA-256
  `2EC9E6AC89291C1A84CB6993BACDA70A1404D9EA36F64B2CDEB7AD99B9B68B1A`；实际 APK manifest 为
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 34、compileSdk 37。
- 未操作设备；深浅色、字体放大、TalkBack、手势与实际文件权限保持 `verification_pending`。
  当前仍在 `main` 的未提交工作区持续开发；以上不是完整文件管理器完成或最终提交推送证明。

### M2a 本地证据（2026-09-10）

- 标准 Android 目录复制提取为同一后端内的 `LocalDirectoryCopy`，子目录、枚举、目标类型和链接错误
  不再被吞掉；拒绝自身与后代目标。5 项真实临时目录测试覆盖嵌套数据、空文件、Unicode、目标冲突、
  源保留以及不存在的源目录。暂保留旧同名普通文件替换行为，不宣称原子不覆盖已完成。
- `pasteFiles` 捕获批次、模式、来源与目标；重复点击不重复提交，切栏或替换剪贴板不改变进行中的任务。
  复制失败不删源，删除失败产生 `COPIED_SOURCE_RETAINED`，只从未被替换的剪贴板移除成功移动项。
  此流程尚未接入 UI；取消、源变化、未知删除终态、冲突及任务恢复仍属 M2 必须完成范围。
- 定向测试首次发现 Windows `canonicalPath` 分隔符与子目录边界比较不一致；修复后重新运行
  文件管理器全部测试及 `LocalDirectoryCopyTest`，最终 **34 项通过、0 失败、0 错误、0 跳过**。
- 第二次串行 `:app:assembleDebug --no-daemon --console=plain` 成功，唯一 Launcher、脚本代理和播放器
  运行时检查通过。最终 Debug APK 仍为 `apps/android/build/outputs/apk/debug/app-debug.apk`，`485731920` bytes，
  SHA-256 `38628E3CDB58601B320159560A443CF60291ADEED895A7ED1EA339938E3B8E27`；实际 manifest
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 34、compileSdk 37。
- 文档检查 513 文件、0 问题，差异空白检查通过。设备验收未执行，`libraries/terminal` 无改动；整体 Goal 持续进行，
  未形成最终提交或推送。后续先完善同名冲突、不覆盖和未知终态，再接通批量操作界面。

### M2b 本轮计划（2026-09-10）

- 复用 `copy_file`，新增显式 `copy_mode=no_replace`；保留未传该参数的既有工具合同。
  Android 在目标同卷暂存、校验后以 `renameat2(RENAME_NOREPLACE)` 提交；不支持的环境或文件系统
  明确失败，不退回覆盖复制。最小 JNI 只提供原子提交，不成为第二文件后端。
- 接通单项/批量复制、剪贴板来源与目标确认、逐项冲突的跳过/改名保留、停止后续项目、任务结果查看。
  UI 取消为“完成当前项后停止”，不会将已提交结果误报为撤销；退出页面前提示正在进行的任务。
- 继续固定批次与位置。失败、冲突、未开始、未知结果独立呈现，不自动重试未知写入。
  完整移动、永久删除、覆盖替换和持久任务恢复留在 M2 后续，尚不开放入口。
- 首批复制行为验证通过后，本轮追加同目录不覆盖重命名：复用同一原子提交，不允许移动到其他父目录，
  不执行复制后删源。冻结原位置、失败保留名称、结果未知禁止再次提交，成功清除旧名称选择并刷新对应窗格。
- 风险验证：真实临时目录覆盖竞争、空文件/Unicode、子树与链接、源变化、提交失败和暂存清理；
  协程验证冲突等待、停止、切栏和剪贴板替换。随后串行构建 Debug APK并核验新 native 库。
- 回滚边界为本轮精确差异；既有 24 个路径增量继续保留，不改变 `libraries/terminal`、稳定标识或存储数据。

### M2c / M3a 本轮计划（2026-09-10）

- 修复后退/前进残留旧选择、刷新未移除失效选择、根目录无效父目录项；选择始终限定当前目录可见项目。
- 增加自动/单位置/双位置布局、每栏独立目录内筛选、自然名称排序与方向选择、空目录/无匹配状态，
  保留同一 ViewModel 的两套位置、历史和滚动状态；完善行选中标识、触摸与元数据布局。
- 新建空文件不再经过拒绝空正文的旧 apply_file 链；既有工具增加显式不覆盖新建模式，同名返回冲突，
  不支持的后端可见失败。冻结创建位置，未知结果阻止原弹窗重试，退出检查覆盖全部在途写入。
- 验证真实临时目录的新建冲突、空文件与 Unicode，增加导航/刷新/筛选/异步新建测试；回归复制与
  重命名后串行构建 Debug APK。设备、移动/删除和持久恢复仍单独待完成；回滚仅限本轮精确增量。

### M2c / M3a 本地证据（2026-09-10）

- 已修复后退/前进残留旧目录选择、刷新后已删除项目仍入选、隐藏/筛选后选择不一致；错误/加载状态
  不再接受批量选择。两栏选择同时可见，活动位置决定批量操作来源，名称集合避免每行线性查找选择。
- 自动布局按宽度和字号选择单/双位置，支持显式切换。单位置有 A/B 标签、勾选控件和两行文件名；
  列表使用主题选中标识，元数据单行省略，空目录/无匹配/读取中分别呈现。根边界关闭无效上级动作。
- 自然数字名称排序支持任意长度数字段；目录保持优先，名称/大小/时间支持方向切换。
  目录内筛选只使用既有快照；按窗格与筛选词隔离滚动位置，拒绝旧筛选状态写回。
- 确认旧 `create_file` 经 `apply_file` 拒绝空正文，`make_directory` 把已存在目录报告为成功。
  新建显式进入独占创建路径，冻结目标、同名冲突、未知结果禁止原弹窗重试；退出检查覆盖所有在途写入。
- 最终定向测试 **93 项通过、0 失败、0 错误、0 跳过**（新增 23 项），覆盖全部文件管理器测试以及
  `LocalDirectoryCopyTest`、`LocalNoReplaceCopyTest`、`LocalNoReplaceRenameTest`、`LocalNoReplaceCreateTest`。
  日志为本地 `work/file_manager_m2c_tests_final.log`。首轮仅磁盘夹具的末尾空格被 Windows 路径 API
  拒绝；改为该平台可表示的中文/emoji/前导空格名称后重跑，Android 名称原样保留仍有独立策略测试。
- 正式开发准备检查 PASS；文档检查 513 文件、0 问题；`git diff --check` 通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（5m33s），唯一 Launcher、脚本代理和
  播放器打包检查通过。最终 `apps/android/build/outputs/apk/debug/app-debug.apk` 为 `488444443` bytes，
  SHA-256 `5D034AEC609FA0B0DB4A5518A2722F472A2633850C885C59F18D6C1ED62A17F6`，
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 34、compileSdk 37、arm64-v8a。
  `apksigner verify --verbose` 通过（v2），`zipalign -c -P 16 4` 通过。该检查验证 APK ZIP 对齐，
  不将其扩展为本轮未执行的全部 native ELF 审计。
- 当前 `main` / `213be2b3663749daf600af85228565669a269f8b`，累计 49 个修改/新增路径（包含前轮）；
  无暂存、无提交推送、`libraries/terminal` 干净。后续优先完成移动/删除的任务恢复和数据安全合同，
  再推进收藏最近、搜索定位和存储后端能力；最终统一提交推送仍待整体候选交付审计。
- 未操作设备，Android 独占创建、JNI 调用、触摸/横屏/大字体/TalkBack 和实际权限仍为
  `verification_pending`；没有把 M2/M3 或整个文件管理器标为完成。

### M3b 设置风格与 Material 3 精修计划（2026-09-10）

- 当前用户明确要求参考软件设置页，使用有语义色彩的现代 Material Design。复用当前
  `KiyoriSettingsTheme`、`KiyoriUiShapes` 和设置图标色板，主题边界同时覆盖页面、抽屉和全部弹层。
- 重组标题/路径、位置标签、可收起筛选、分组浏览选项、底部主次操作及复制状态；文件类型统一分类，
  以低饱和容器和有色图标替换黑色文件夹及高饱和实底；浅深色均读取已有产品 token。
- 修复“清空选择”误清另一栏、长按单项选择误用连续范围、滑动回调或选择对象携带旧元数据问题。
- 保持唯一 ViewModel、两栏历史/筛选/滚动和严格文件写入合同，回滚限本轮精确差异；不修改全局主题，
  不扩展到完整移动/删除或设备操作。定向测试与串行 APK 构建后记录静态证据，现场视觉单独待验收。

### M3b 实现与本地验证（2026-09-10）

- 页面及其全部弹层统一由 `KiyoriSettingsTheme` 提供主题；沿用设置页形状、分层背景和蓝色强调。
  类型图标使用 `resolveSettingsIconColors` 的配套浅深色容器/前景，不再硬编码黑色文件夹。
  文件类别统一驱动图标与色彩，增加 AVIF/WebP、FLAC/Opus、WebM、代码、现代归档及 APK 等展示分类；
  分类只影响展示，不推断真实文件内容或执行权限。
- 标题/路径区、圆角窗格、A/B 位置入口、默认收起的筛选、分组浏览选项、底部主次操作、复制面板与
  长按动作改用统一 Material 3 层级。新建/重命名/复制确认使用明确主按钮；复制面板显示逐项进度。
  搜索结果共用类型图标，长路径限制行数；搜索选项整行可点击，键盘提供搜索动作，页面消费 IME inset。
- “清空当前选择”只清活动栏；长按单项选择不再延伸滑动范围。手势消费最新回调，所有选择入口按
  当前快照解析元数据，避免刷新后传入旧对象；系统 Back 保留会话选择清除语义。
- 本轮相对进入时快照修改 **17 个 Kotlin 路径，增加 550 行、删除 399 行**，包含实现及测试；
  不将前轮累计差异计为本轮工作量。当前全局主题文件及文件写入后端无本轮改动。
- `:app:testDebugUnitTest` 定向文件管理器与 `KiyoriDesignThemeTest` 最终 **84 项通过、0 失败、
  0 错误、0 跳过**：71 项文件管理器测试及 13 项主题测试，新增 7 项选择行为/文件分类测试。
  浅深色设置图标对比度与主题文字配色由已有主题测试覆盖；不将其视为真实屏幕截图验收。
- 正式准备 PASS；文档检查 513 文件、0 问题；`git diff --check` 通过。设备触摸、大字体/横屏、
  弹层实际测量、无障碍与用户视觉接受度继续 `verification_pending`。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m09s）；唯一 Launcher、脚本代理及
  播放器打包检查通过。最终 APK `apps/android/build/outputs/apk/debug/app-debug.apk` 为 `488444443` bytes，
  SHA-256 `C656ED6A9BFBB52F53BC0DDB2D58D523BF302C33EC20C843E4975170246AC88A`；
  实际 manifest 为 `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 34、compileSdk 37、arm64-v8a。
  `apksigner verify --verbose` 通过（v2），`zipalign -c -P 16 4` 通过。
- 当前 `main` / `213be2b3663749daf600af85228565669a269f8b`，累计 52 个修改/新增路径；无暂存，
  未提交推送，`libraries/terminal` 干净。本轮 UI 增量完成本地验证；下一轮继续完善导航发现与可靠操作，
  设备视觉反馈用于后续调整，不能以当前构建替代真实接受度。

## 历史：手机存储框架

状态：`LOCAL IMPLEMENTATION COMPLETE / DEBUG APK VERIFIED / DEVICE VERIFICATION PENDING`。

## 目标与范围

在文件管理首页的“手机存储”入口中，把现有共享 `FileManagerScreen` 收口为 Kiyori 风格的
MT 管理器双窗格工作台。目标是保留既有 AITool/SAF 文件能力，同时把截图中已经确认的页面结构
和高频交互补齐：深色顶部路径栏、双窗格文件列表、底部五键工具栏、存储抽屉、溢出菜单、长按
文件操作、新建和跳转。本轮继续细化截图中已经确认的行级视觉和触摸语义。

本轮不复制 MT 管理器的私有实现或引入新的文件系统后端；继续使用
`FileManagerViewModel`、`AIToolHandler`、`list_files` 及现有文件操作组件作为唯一能力 owner。
云盘、iCloud、最近删除仍保持文件管理首页的既有空动作。

## 已确认基线

- `KiyoriFileManagementPage` 的“手机存储”已经进入同一个 `KiyoriShellChild.FILE_MANAGER`。
- `FileManagerScreen` 当前持有单个 `FileManagerViewModel`，默认 `/sdcard`、单列列表，顶部工具栏
  的 `onNavigateBack` 与目录向上动作分开，但页面 `BackHandler` 仍直接调用 `onBack`。
- `FileManagerViewModel` 已实现目录读取、搜索、标签、复制/剪切/粘贴、新建、重命名、压缩、解压、
  删除、分享和打开；`FileContextMenu` 已是这些操作的统一呈现入口。
- Shell 的 `KiyoriShellState`、`KiyoriAppShell` 和 `KiyoriPrimaryNavigation` 有架构哈希快照；
  本轮不改变它们的导航控制面，只让页面内部先消费系统 Back。

## 设计合同

### 页面结构

1. 根页面绘制全屏不透明 `#FAFAFA` 背景；顶栏单独消费 `statusBarsPadding` 以把 `#303030`
   延伸到状态栏，底栏单独消费 `navigationBarsPadding`，内容区不再被根级顶部 inset 推离。
2. 顶部工具栏使用 Kiyori 中性深色表面和高对比文字；左上角固定放置“退出文件管理器”图标按钮，
   点击直接调用页面 `onBack`，不读取当前目录、不改变窗格路径。
3. 顶栏路径显示活动窗格路径、文件夹/文件统计和存储占用；汉堡按钮打开存储抽屉，溢出按钮打开
   刷新、搜索、全选、隐藏文件、排序、终端、书签、设置等现有能力入口。
4. 内容区固定为左右两个等宽窗格，窗格之间不留布局间隔。每个窗格由同一个 ViewModel 的
   `FileManagerPaneState` 投影，各自持有路径、目录列表、加载/错误状态、前进/后退目录历史和滚动位置。
   点击或触碰某一栏（包括空白区域和文件项）立即将其设为活动窗格；活动窗格用阴影和更高的
   `zIndex` 叠在另一栏上方，不使用加粗边框作为选中提示。
5. 文件列表是连续的白色行：未选中行保持纯白、行之间没有间隙和卡片圆角；左向右水平滑动一个
   文件项达到触摸阈值时选中该项，已选中项显示中性灰背景，再次点击同一项取消选中。目录 `..`
   不参与多选。文件名下方只显示修改时间；普通文件在同一行追加文件大小，目录不显示“文件夹”。
   目录图标使用黑色文件夹底，常见扩展名使用稳定的类型色和对应图标（图片、音频、视频、文档、
   压缩包、代码/文本等）。
6. 底部工具栏固定为返回、前进、新建、同步路径、上级目录五个触摸目标。返回/前进/上级只作用于
   活动窗格；第四个按钮把活动窗格的路径和环境复制到另一窗格并保持当前活动窗格不变，不交换两栏
   的内容或焦点。

### 回退顺序

页面注册一个高于 Shell child 回退的 `BackHandler`。系统 Back 的顺序固定为：

1. 已打开的对话框、菜单或抽屉先由其自身 owner 消费；
2. 活动窗格存在目录历史时返回上一目录；
3. 没有历史但仍处于普通子目录时返回父目录；处于非手机存储的根路径时先回到手机存储初始目录，
   不把该根路径直接交还给 Shell；
4. 活动窗格已经回到手机存储初始目录 `/storage/emulated/0`（设备真实路径）且无目录历史时，
   调用 `onBack`，由 Shell 或 `NavController` 退出文件管理器；
5. 左上角绝对退出按钮跳过以上目录步骤，始终直接调用 `onBack`。

两侧窗格的目录历史相互独立；关闭文件管理器后由外部 Shell/Router 恢复原 Settings 会话或
Toolbox 路由，页面不创建第二个导航 owner。

### 能力映射

- 双窗格加载继续调用 `list_files`，保留 `environment` 参数和结构化错误。
- 单击目录进入当前活动窗格；单击文件保留既有选中语义；长按继续打开 `FileContextMenu`。
- 新建弹窗区分“文件”和“文件夹”：文件名原样作为路径交给 `create_file`（扩展名仅由名称决定，
  不带扩展名时保持无格式文件），文件夹交给 `make_directory`；创建成功后只刷新发起操作的窗格。
- 长按菜单暂时只复刻 MT 管理器的中间弹窗，复制、移动、删除、重命名、工具、压缩、属性、分享、
  打开方式和添加书签按钮均为空点击；后续增量再接回既有 AITool 能力，避免在 UI 复刻阶段混入旧抽屉行为。
- 搜索、排序、隐藏文件和终端入口通过页面溢出菜单进入；未实现的 MT 专有动作不伪造结果。

### 本轮细节验收矩阵

| 场景 | 必须成立的可观察结果 |
| --- | --- |
| 初始手机存储 | 左右两栏等宽；行连续贴合；未选中行和图标底色与截图一致；顶栏仍显示活动路径统计 |
| 文件项横向手势 | 仅向右滑动超过阈值触发一次选择；向左滑动不改变选择；`..` 不被选中 |
| 文件项点击 | 普通模式目录进入当前栏、文件建立单项选中；多选模式点击已选项取消，列表为空时退出多选 |
| 窗格焦点 | 点击任意栏空白或文件项立即切换活动栏；活动栏有阴影叠层，无高亮边框；滚动位置按栏和路径保持 |
| 底栏第 4 键 | 当前活动栏路径复制到另一栏，当前活动栏和两栏其他历史不被交换；复制后另一栏显示相同路径 |
| 元数据与类型 | 目录不出现“文件夹”；目录仅日期；普通文件日期后显示大小；常见扩展名有独立颜色/图标 |
| 系统返回 | 弹层/抽屉先消费；之后消费活动栏历史或父目录；只有初始手机存储且无历史时调用外部 `onBack` |
| 顶栏绝对退出 | 任意子目录、选择、多选、弹层前置状态点击左上退出都直接调用外部 `onBack` |

## 实施阶段

1. [DONE] 完成截图、入口、ViewModel、Shell Back owner、正式门禁和架构快照基线审计。
2. [DONE] 冻结单 ViewModel 双窗格状态、活动窗格、目录历史和根目录退出合同。
3. [DONE] 按截图收紧双窗格行级视觉和手势：连续白底、灰底选择、日期/大小、类型图标、
   活动栏阴影与焦点切换。
4. [DONE] 将底部第 4 键改为活动路径同步到另一栏，补齐路径跳转与选择状态合同。
5. [DONE] 增补/调整 ViewModel、源码合同和 UI 级可测试策略，运行定向验证与差异检查。
6. [DONE] 串行构建 `:app:assembleDebug --no-daemon --console=plain`，核验 APK 元数据/签名/对齐。
7. [DONE] 审计精确提交树后提交 `main` 并推送 `origin/main`；真机视觉、触摸和系统 Back 复测
   单独保持 `verification_pending`。

## 2026-09-02 新建与长按中间弹窗计划

### 目标

1. 底栏第三个“新建”以及顶栏溢出菜单的“新建”统一打开 MT 风格白色居中弹窗；单行输入框下方
   使用蓝色指示线，底部按截图顺序保留“取消 / 文件 / 文件夹”三个动作。
2. 点击“文件”调用唯一文件创建能力 `create_file`，名称中的后缀不做推断或改写；点击“文件夹”
   只调用 `make_directory`，两者不能互相替代。
3. 长按文件或文件夹统一显示中间双列五行弹窗，移除 `KiyoriModalBottomDrawer`；文件夹的分享、
   打开方式固定置灰；当源栏与目标栏路径/环境相同，文件夹的移动也置灰。
4. 复制/移动行的方向箭头由长按源窗格决定：左栏朝右，右栏朝左；按钮点击保持空动作且不关闭弹窗。

### 实施范围

- `FileManagerViewModel.kt`：新增建项状态、长按源窗格状态和 `createNewFile`，复用现有目录加载与
  `make_directory` 处理；不新增 Router 或 ViewModel。
- `FileManagerScreen.kt`：统一新建入口与弹窗参数，记录长按源栏，移除长按旧操作回调。
- `components/NewFolderDialog.kt`：改为 MT 风格文件/文件夹建项弹窗，保留文件名输入状态。
- `components/FileContextMenu.kt`：重写为居中双列菜单的纯 UI，按文件类型和双栏路径计算置灰状态及箭头方向。
- `FileManagerSourceContractTest.kt`：覆盖建项动作区分、`create_file` 参数、居中弹窗、置灰规则和左右箭头。

### 非目标与验收

- 本轮不接回长按菜单的文件操作业务，不新增复制/移动后端，不改变双窗格导航、选择、Back 或 SAF 合同。
- 定向文件管理器 JVM 源码合同、`git diff --check`、正式开发准备门禁和串行
  `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 必须通过并核验 Debug APK；不提交、不推送。
- 目标设备未连接时，弹窗宽度、字体栅格、系统 dim、长按触摸和真实文件创建仍标记为
  `verification_pending`。

## 风险与验收

- Android 设备的真实外部存储路径、权限和 `list_files` 环境必须由目标设备确认；本地 JVM 不能替代
  真机双指针/滚动/长按/系统 Back 验收。
- 现有 FileContextMenu 与 Shell child 共存时，必须保持对话框/抽屉先消费 Back，避免页面直接退出。
- 双窗格新增的状态必须全部归属于现有 ViewModel，禁止另起 `ViewModel`、平行 Router 或复制文件操作。
- 文件项手势必须与点击、长按事件保持互斥，避免一次横向滑动同时打开文件或菜单；活动栏阴影不能
  改变两栏可用宽度和列表滚动测量。
- `FileManagerViewModel` 当前接收的标准 Android `list_files` 时间字符串可能不带年份；手机存储和
  工作区优先读取真实本地文件时间，其他环境保留原始时间标签，不能把可见日期渲染成 1970 年。
- 验收证据分为源码/单元测试、Debug 构建/APK 静态审计和目标设备实测；未完成设备实测时状态为
  `verification_pending`。

## 2026-08-30 像素级 UI 对齐计划

### 证据基线

- 参考图固定为 `D:\03_Default\图片\Kiyori\Kiyori.jpg`、`MT管理器.jpg`、
  `左滑某个选项不松手.jpg`、`左滑某个选项松手后.jpg`，均为 `1260x2800`。
- `MT管理器.jpg` 的物理屏幕顶部 `0..328` 行为 `#303030`，内容与底栏主体为 `#FAFAFA`；
  列表图标外框约 `98px`，相邻行起点间隔约 `140px`。
- 当前 `Kiyori.jpg` 的状态栏为白色，顶部黑色表面从约 `134px` 才开始；当前紧凑行周期约
  `217px`、图标约 `149px`，与 MT 参考图存在可观察的密度偏差。
- 参考图的拖动中行会沿手指产生水平位移，抬手后选中行填充浅蓝色；两栏同名文件不能
  因 `FileItem` 值相等而同时显示选中。

### 本轮目标

1. 以 `#303030` 顶部表面绘制到状态栏物理顶边，并通过既有 system-bar owner 请求浅色状态栏图标；内容和底栏使用
   `#FAFAFA`，不改变 Shell 的唯一 system-bar owner。
2. 将双栏文件行收紧到参考图的物理密度：约 `40dp` 行高、`28dp` 图标、`5dp` 内边距和
   `4dp` 图标文字间距，保留完整的文件名、时间和大小排版，并让字体使用 Kiyori 现有
   Material typography。
3. 顶栏重新分配水平空间：退出键与汉堡键靠近左侧，路径/统计文本获得可用宽度，右侧
   溢出键贴近右边缘；不得因按钮槽位挤压掉路径统计的可见信息。
4. 窗格任意按下或水平滑动即激活该窗格；活动窗格使用与参考图一致的窄阴影叠层，
   不引入粗边框，也不缩小另一栏的测量宽度。
5. 文件项横向拖动保留实时位移，抬手后建立选择；再次点击取消。拖动同一窗格的另一项时，
   按列表索引选中锚点与目标之间的连续区间；普通点击不同项追加选择、点击已选项才取消；系统
   Back 清空当前会话全部选择；选择集合按窗格隔离，另一栏同名项始终保持未选中。
6. 底栏第四键显示分离的黑灰方向箭头：活动方向为灰色、另一方向为深黑；左栏活动时左箭头
   为灰、右箭头为黑，右栏活动时反向；点击只把活动栏路径/环境同步到另一栏，焦点和历史语义保持不变。

### 实施顺序与影响面

1. 先修改 `FileManagerScreen` 的 Insets/背景边界和 `FileManagerChrome` 顶/底栏几何。
2. 再修改 `FileListItem`、`FileManagerDualPane` 的行密度、拖动位移、窗格激活监听与
   阴影参数。
3. 在 `FileManagerViewModel` 中增加按窗格的选择锚点/连续范围计算，保持
   `FileContextMenu` 消费活动窗格的既有列表接口。
4. 更新源码合同与 JVM 测试，覆盖颜色、尺寸 token、范围选择、跨栏隔离、Back 清选和底栏方向色。
5. 串行执行定向测试、`compileDebugKotlin`、`git diff --check`、正式门禁和
   `:app:assembleDebug`，核验最终 APK；提交前审阅精确变更清单并推送 `main`。

### 非目标与风险边界

- 不新增文件后端、路由、ViewModel、系统栏 owner 或文件操作协议，不复制 MT 私有实现。
- 不把本地构建或截图静态分析描述为真机视觉/触摸证明；目标设备缺失时专项保持
  `verification_pending`。
- Android 字体栅格、系统密度、状态栏高度和阴影采样仍需在目标设备逐项复测；若设备实测
  与截图存在差异，只调整本轮明确的视觉 token，不改变文件导航和 Back 合同。

## 上一轮本地验收证据（基线提交）

- `./gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`：`BUILD SUCCESSFUL`。
- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*"`：`BUILD SUCCESSFUL`；包含目录回退策略和页面源码合同测试。
- `git diff --check`、`check_formal_readiness.py --require-main`、`check_fresh_clone.py`：均通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`，并通过 `verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging`。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，503,694,977 字节，SHA-256
  `DDC9E56CD80DC814AC48A653B03F2FD58FD0EFA221876483319C3AFEEE570E43`；`aapt dump badging` 报告
  `com.kiyori / 45 / 0.1.0 / compileSdk 37`，launcher 为
  `com.ai.assistance.operit.ui.main.MainActivity`。
- `apksigner verify --verbose --print-certs`：Android Debug V2、单 signer 通过；
  `zipalign -c -P 16 -v 4`：`Verification successful`。APK 共 5512 个 ZIP entry，仅
  `arm64-v8a`、53 个 `.so` 且 basename 无重复。
- 未安装 APK 或操作目标 Android 设备；双窗格视觉、触摸、滚动、长按、SAF 权限和系统 Back
  现场复测继续保持 `verification_pending`。

## 本轮细节迭代验收证据（2026-08-30）

- 参考截图逐张核对：`软件初始状态默认内部存储.jpg`、`不同格式文件图标.jpg`、`点击底栏中间按钮.jpg`、
  `长按文件夹弹出弹窗.jpg`、顶栏抽屉/溢出/路径跳转截图；确认连续白行、类型色图标、活动栏阴影和
  底栏第 4 键路径同步语义。
- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*"`：`BUILD SUCCESSFUL`；源码合同覆盖右滑阈值、灰/白行、无“文件夹”、阴影、路径镜像、非初始根返回。
- `./gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`：`BUILD SUCCESSFUL`。
- `git diff --check`、`.venv/Scripts/python.exe -B ci/script/check_formal_readiness.py --repository . --require-main`、
  `.venv/Scripts/python.exe -B ci/script/check_fresh_clone.py --repository .`：均通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`；
  `verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging` 均通过。
- 本轮 Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，503,694,977 字节，SHA-256
  `0D345FB6B0CFB7B273788FDF52342CE957C6F807EA8D82642ED12F73F429FA42`；`com.kiyori / 45 / 0.1.0 / compileSdk 37`，
  launcher 为 `com.ai.assistance.operit.ui.main.MainActivity`；Android Debug V2 单 signer、16 KiB zipalign、
  5512 ZIP entries、仅 `arm64-v8a`、53 个 `.so` 且 basename 无重复。
- `adb devices` 未发现目标设备；视觉密度、滑动/点击/长按、滚动、SAF 授权和系统 Back 仍需真机验收，状态保持
  `verification_pending`。

## 本轮像素级对齐实现证据（2026-08-30）

- 读取并逐像素抽样四张 `1260x2800` 参考图：MT 顶部 `#303030`、内容/底栏 `#FAFAFA`、
  图标外框约 `98px`、列表行周期约 `140px`、选中填充约 `#7DBEDC`、活动栏阴影在分栏边界
  形成约 `16px` 的灰度渐变。
- `FileManagerScreen` 移除根级 `safeDrawing` 顶部推移，使用全屏 `#FAFAFA` 背景；
  `FileManagerTopBar` 消费 `statusBarsPadding` 并使用 `56dp` 工具栏，同时通过
  `KiyoriStatusBarAppearanceOverride` 让统一 system-bar owner 使用浅色状态栏图标；`FileManagerBottomBar`
  消费导航栏 inset；顶栏左右槽位与路径统计宽度按截图重新分配。
- `FileListItem` 紧凑双栏固定为 `40dp` 行高、`28dp` 图标、`5dp` 内边距、`4dp` 间距和
  `4dp` 圆角；未选中 `#FAFAFA`，拖动实时平移，抬手选中 `#7DBEDC`，目录图标底色为 `#2B2B2B`。
- `FileManagerDualPane` 在栏位按下瞬间激活焦点，活动栏阴影调整为 `8dp`，移除父级整栏 ripple，
  选中判断限定在活动栏；`FileManagerViewModel` 以文件名锚点计算同栏连续滑动范围，普通点击清除锚点，
  不同文件点击追加、已选文件点击移除、系统 Back 清空两栏选择，跨栏同名项不共享选中态。
- `FileManagerScreen` 移除全屏 `LoadingOverlay`，仅保留窗格内空列表加载提示，并将
  `ModalNavigationDrawer.gesturesEnabled` 设为 `false`，抽屉只由顶栏汉堡按钮打开。
- `FileListItem` 紧凑双栏左右拖动均可建立选择，最大位移按左滑完全隐藏左侧图标的距离计算，超过约半个
  图标即选中，元数据字号收紧为 `10sp`；底栏第四键使用两个分离的 `16dp`
  方向箭头，活动方向为 `#BEBEBE`、另一方向为 `#646464`。
- `FileManagerTopBar` 左侧汉堡图标仅视觉左移 `6dp`，右侧溢出键贴齐屏幕右端；统计字号为 `10sp`，文案统一为
  `文件夹：… 文件：… 储存：已用/总量`，容量使用 `totalBytes - availableBytes` 并保留两位小数。
- 定向验证：`:app:testDebugUnitTest` 的文件管理器 suite 与 `KiyoriSettingsPagesTest` 均 `BUILD SUCCESSFUL`；
  `:app:compileDebugKotlin` 已通过。正式门禁和新鲜克隆检查均 `PASS`。
- 串行 `:app:assembleDebug --no-daemon --console=plain` `BUILD SUCCESSFUL`，并通过
  `verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、
  `verifyDebugPlayerRuntimePackaging`。最终 APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，
  `503,694,977` bytes，SHA-256 `3A39636375F933864B0EE74FB9C8686E44923C5DECFD3FDA084C7F2E50F4BCCC`；
  `com.kiyori / 45 / 0.1.0 / compileSdk 37`，唯一 launcher 为
  `com.ai.assistance.operit.ui.main.MainActivity`；Android Debug V2 单 signer、16 KiB zipalign、
  `5512` ZIP entries、`44` DEX、`arm64-v8a` 的 `53` 个 `.so` 且 basename 无重复。
- `adb devices` 当前无目标设备；状态栏图标明暗、真实密度、拖动/长按/滚动、SAF 和系统 Back 仍保持
  `verification_pending`。

## 2026-08-30 点击闪白与交互边界修正

### 本轮实现

- 移除 `FileManagerScreen` 的页面级 `LoadingOverlay`；目录加载只保留窗格内空列表提示，点击文件或切换目录不再用
  半透明层覆盖整个文件管理器，避免屏幕闪白。
- `ModalNavigationDrawer` 关闭边缘拖动，文件管理器左抽屉只由顶栏汉堡按钮打开；窗格父层移除整栏 `clickable` ripple，
  空白区域轻触只切换焦点，不绘制整栏灰色按压背景。
- 普通点击不同文件追加当前窗格选择，点击已选文件移除；系统 Back 首先清空左右两栏全部选择，底栏后退继续只处理
  目录历史；左右栏的选择集合、单项状态和连续滑动锚点彼此隔离。
- 紧凑文件行元数据字号收紧到 `10sp`，横向拖动左右均可选择，最大位移统一按左滑完全隐藏左侧图标的距离计算，
  约半个图标达到阈值后选中；活动栏阴影提升到 `8dp`，底栏路径同步按钮使用分离的 `16dp` 黑灰箭头。
- 顶栏汉堡图标视觉左移 `6dp`，溢出按钮贴右端；统计使用 `文件夹：… 文件：… 储存：已用/总量`，容量按
  `totalBytes - availableBytes` 计算并显示两位小数。

### 本轮验证

- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain --tests "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*" --tests "com.ai.assistance.operit.ui.main.shell.KiyoriSettingsPagesTest"`：通过。
- `./gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`：通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：通过，并通过单 launcher、脚本代理和播放器运行时打包检查。
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`503,694,977` bytes，SHA-256
  `299DA5B29196E1AC7F17B0E20EC5767727A1194DEEC819400A3886824405B67E`；包名 `com.kiyori`，versionCode `45`，
  唯一 launcher `com.ai.assistance.operit.ui.main.MainActivity`；Android Debug V2 单 signer、16 KiB zipalign 通过。
- 正式开发准备门禁与新鲜克隆检查通过；架构边界检查仍报告提交基线既有的 App Shell/AI Drawer/主题哈希漂移，未涉及本轮文件管理器文件。
- `adb devices` 无目标设备；真实设备密度、拖动动画、阴影采样、SAF、长按和系统 Back 现场验收继续保持 `verification_pending`。

## 2026-08-31 顶栏统计与双向滑动点击反馈增量

### 本轮实现

- `FileManagerTopBar` 保持顶栏内容总高度 `56dp`：文件夹路径与退出、汉堡、溢出按钮位于同一
  `40dp` 行并视觉下移 `2dp`；统计文案的 `16dp` 全宽居中行位置保持不变，字号收紧为 `10sp/12sp`，
  内容视觉上移 `2dp` 以缩短两行间距并增加下方留白，不再受到左右按钮槽位限制。
- 底栏第 4 个路径同步按钮保持“当前栏路径复制到另一栏”的单向来源语义，箭头间距收紧为
  `16dp` 图标配 `-9dp/+9dp` 横向偏移和上下 `4dp` 错位，恢复截图中的右上/左下图片样式；
  颜色按截图采样为当前栏浅灰 `#BEBEBE`、另一栏深灰 `#646464`。
- 文件项点击通过独立 `MutableInteractionSource` 绘制 `#E0E0E0` 灰色按压背景和 `2dp` 阴影，
  未按压时继续保持白色或已选蓝色；双栏目录点击会先保持 `80ms` 行级灰色反馈，再执行目录跳转，
  避免路径状态立即替换旧行导致按压效果不可见。
- 底栏第一、第二个按钮使用无横杆的 `KeyboardArrowLeft`/`KeyboardArrowRight` 方向箭头，第四键使用
  上下错位的 `ArrowBack`/`ArrowForward` 图片样式，保留
  原有活动栏后退/前进能力和禁用态颜色。
- 紧凑双栏左右滑动均可建立选择。两个方向统一以“左滑时左侧图标刚好完全隐藏”的位移作为最大值，
  该位移包含左侧内边距；两种方向使用相同的选择阈值与连续选择状态。

### 本轮验证

- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain --tests
  "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*"`：`BUILD SUCCESSFUL`；
  源码合同覆盖统计独占行、统计字号、居中布局、灰色按压/阴影、箭头颜色方向、箭头间距以及
  双向滑动和左侧图标隐藏边界。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`，并通过
  `verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、
  `verifyDebugPlayerRuntimePackaging`。
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`503,694,977` bytes，SHA-256
  `904C0F23A91D45D9B84F7B8044FC321F96D049682FCF03ECFE2CF0E4D3ABEDA6`；包名 `com.kiyori`，
  versionCode `45`，versionName `0.1.0`；Android Debug V2 单 signer、16 KiB zipalign 通过。
- `adb devices` 无目标设备；真实设备密度、按压动画、双向拖动边界和系统 Back 仍需现场复测，状态保持
  `verification_pending`。

## 2026-09-02 新建与长按中间弹窗实现证据

### 本轮实现

- 底栏第三个“新建”和顶栏溢出菜单统一打开 `FileManagerNewEntryDialog`；输入框使用透明容器和蓝色
  下划线，底部按截图顺序提供“取消 / 文件 / 文件夹”，空输入时按钮仍保持 MT 的蓝色视觉。
- “文件”调用 `FileManagerViewModel.createNewFile`，向 `create_file` 传入原始名称拼接的路径和空 `new`
  内容；名称是否带 `.txt` 等后缀完全由用户输入决定，不做隐式格式改写。“文件夹”继续只调用
  `make_directory`。
- `FileContextMenu` 从 `KiyoriModalBottomDrawer` 改为白色居中 `Dialog`，按参考图排列头部提示、关闭键和
  双列五行操作；所有操作行点击体为空，关闭键是唯一会关闭弹窗的动作。
- 文件夹的“分享”和“打开方式…”使用禁用灰色；文件夹在左右栏路径与环境相同的情况下“移动”也使用
  禁用灰色。复制/移动箭头由 `contextMenuPane` 决定，长按左栏朝右、长按右栏朝左。
- ViewModel 新增建项状态和长按源窗格状态，未新增导航、ViewModel 或文件系统后端；既有双窗格选择、目录
  历史、Back 和 SAF 路径保持不变。

### 本轮验证

- `./gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain --tests
  "com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.*"`：`BUILD SUCCESSFUL`，13 项文件管理器
  测试通过，新增源码合同覆盖建项动作、`create_file` 参数、居中菜单、置灰规则和左右箭头。
- `./gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`：`BUILD SUCCESSFUL`。
- `.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main`：`PASS`。
- `.venv\Scripts\python.exe -B ci/script/check_fresh_clone.py --repository .`：`PASS`（基线
  `3ec7f39fa6431bc5cb85ef44fa318d4423daf077`）。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL`；唯一 launcher、脚本代理和
  播放器运行时打包检查通过。
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，`503,705,425` bytes，SHA-256
  `6B83750E17DB0958CF183CAFA10ADBA33117F62C507802A471F4E86DC9969079`；`com.kiyori / 45 / 0.1.0 / compileSdk 37`，
  launcher 为 `com.ai.assistance.operit.ui.main.MainActivity`；Android Debug V2 单 signer、16 KiB zipalign 通过。
- `adb devices` 未发现目标设备；弹窗宽度/字体栅格、系统 dim、长按触摸、箭头方向现场效果和真实文件创建仍为
  `verification_pending`。本轮未提交、未推送。

## 2026-09-02 对比图像素级弹窗几何校正

### 本轮实现

- 新建弹窗固定为 `310dp × 151dp`，保留 `24dp` 内容边距；标题调整为 `20sp/24sp`，输入区改为
  无额外 Material 最小高度的 `BasicTextField`，以 `32dp` 编辑区和 `2dp` 蓝色下划线对齐 MT 截图。
- 新建按钮栏固定为 `48dp`：左侧“取消”，右侧“文件”和“文件夹”之间保留 `32dp` 间距，文案统一
  `14sp/20sp`；文件/文件夹创建回调和空输入校验保持上一轮状态。
- 长按菜单固定为 `320dp × 269dp`，表头 `28dp`、分隔线 `1dp`、正文 `5 × 48dp`；正文图标收紧为
  `24dp`、文案为 `16sp/20sp`，压缩使用下载箭头图标，添加书签使用集合书签图标。
- 长按菜单窗口清除系统 `FLAG_DIM_BEHIND` 并保留 `8dp` 阴影，匹配 MT2/MT3 中“背景不变暗、弹窗有阴影”
  的像素关系；新建弹窗继续使用默认 dim，匹配 MT1。
- 左栏长按显示“复制 -> • / 移动 -> •”，右栏长按显示“<- 复制 • / <- 移动 •”；蓝点始终位于
  文案末尾，文件夹禁用“移动”（同路径同环境）、“分享”和“打开方式…”的灰色规则不变，所有动作仍为空点击。

## 2026-09-02 对比图更新后的第二轮微调

- 顶栏总高度保持不变，仅将第二行“文件夹 / 文件 / 储存”统计信息的绘制偏移上移到 `-8dp`，贴近
  `/storage/emulated/0/` 路径行；路径行、状态栏和底栏布局不变。
- 长按菜单表头按更新后的 MT 截图缩小为 `12sp/16sp`，左侧内容边距调整为 `10dp`；正文五行仍为
  `16sp/20sp`，菜单底色保持 `#FAFAFA`，窗口上移 `65px` 以匹配 MT2/MT3 的居中位置。
- 本轮只改变像素几何和视觉 token，不恢复长按操作业务；源码合同、Kotlin 编译和文件管理器定向测试
  继续作为自动化验收，真实设备字体栅格、阴影和触摸仍为 `verification_pending`。

### 验收边界

- 已按 `D:\03_Default\图片\Kiyori\对比图\Kiyori1.jpg`、`MT1.jpg`、`Kiyori2.jpg`、`MT2.jpg`、
  `Kiyori3.jpg`、`MT3.jpg` 的原始 `1260×2800` 像素测得弹窗边界、行周期、图标与文字投影，并将尺寸
  token 固化到源码合同测试。
- 文件管理器定向 JVM 测试 `13/13`、Kotlin 编译、正式开发准备门禁和 `git diff --check` 均通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL`；唯一 Launcher、脚本
  代理和播放器运行时打包检查通过。最终 APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，
  `487,740,940` bytes，SHA-256 `6DBCF6ACBF7650F511473EEB721C571003A733721598F2633F1DF9E5B8C14663`；
  `com.kiyori / 45 / 0.1.0`、Android Debug V2 单 signer 和 16 KiB zipalign 均通过。
- 未连接目标 Android 设备；系统 dim、字体栅格、阴影、触摸命中、左右箭头现场效果和真实文件创建继续
  保持 `verification_pending`。本轮不提交、不推送。
