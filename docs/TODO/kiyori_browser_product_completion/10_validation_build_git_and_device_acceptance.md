# 验证、构建、Git 与真机验收

## 2026-12-19 第三轮 · 资料与清理验收

基线 `1d15333c5a`，状态 `verification_pending`。范围见[书签专项](../kiyori_browser_bookmarks/index.md)和[历史删除方案](07_browser_menu_capabilities.md)。

| 项目 | 覆盖内容 | 本次证据 |
| --- | --- | --- |
| `BookmarkFolderIndexTest` 9 项 | 20000 层深链、环、父级缺失、跨空间、随机森林与朴素算法比对 | 宿主通过 |
| `BookmarkMergePlanTest` 11 项 | 5000 个同名目录、同址多记录、重复导入、目标空间、顺序和 ID 边界 | 宿主通过 |
| `BookmarkArchiveIOTest` 10 项 | 文件与文本限额、UTF-8、零进展、精确读取上界和输出错误 | 宿主通过 |
| `BrowserRecordOrderTest` 9 项 | 地址、范围截止、重访时钟、拖动和 ID 冲突 | 宿主通过 |
| `BrowserLibraryTransactionTest` 17 项 | 旧字段、严格解码、子树并发变化、导入往返、重访与标题 | 已编写，未执行 |
| `BrowserModalUiTest` 新增 4 项 | 原目标消失、输入保留、失败弹窗、不可读书签 | 已编写，未执行 |
| `KiyoriDataCleanupTest` 与 `KiyoriPersonalDataProjectionTest` 各新增 2 项 | 类别变化、文档进度、歌曲更新与同地址不同分类 | 已编写，未执行 |

宿主使用 JDK 21 对五个生产 Java 文件以 Java 17 语言级别编译。测试临时副本使用等价断言和反射执行，`-Xss256k -Xmx192m` 下 39 项通过，未经过 Gradle 或 JUnit。另复跑前两轮 HLS 的 30 项宿主检查与文件名随机输入、顺序合并、冲突和回滚。临时运行器不进入仓库。

本机串行尝试下列命令，均在下载 Gradle 9.9.2 时报告 `Network is unreachable`，没有启动 Kotlin 编译、单测或 APK 打包。未生成 `build/android/app/outputs/apk/debug/app-debug.apk`，尚无真机结果。

```bash
./gradlew :app:testDebugUnitTest --tests 'com.kiyori.runtime.browser.browser.*' --tests 'com.kiyori.feature.browser.Browser*Test' --tests 'com.kiyori.app.ai.shell.Kiyori*Test' --tests 'com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*' --no-daemon --console=plain
./gradlew :app:assembleDebug --no-daemon --console=plain
```

### 合并前设备检查

使用可丢弃的测试资料，保留原文件及同级目录清单。按下表分别检查浏览器与负一屏入口，退出应用再打开复查持久结果。

| 场景 | 操作 | 失败判据 |
| --- | --- | --- |
| 备份往返 | 同级放两个同名目录，同一目录放两条同址旧书签。导出后连续导入空库两次 | 目录折叠、标题丢失、第二次条目数增加或越过选定空间 |
| 系统选择器 | 从秘密空间打开文件选择器后旋转。随后分别取消和完成导入，再在导出时重建 | 导入落在普通空间、取消产生写入、导出快照丢失却报告成功 |
| 并发确认 | 另一窗口向待删子树移入新书签，再确认删除。改为修改无关目录后重试 | 第一种删除成功或第二种错误阻断。失败后草稿及确认状态丢失 |
| 搜索与时间 | 只搜索到两条网页，选择过去一小时，在确认前重访其中一条 | 隐藏结果、同网址视频或后来的访问消失。零条范围可点击 |
| 负一屏 | 清理弹窗打开后增加搜索记录，再等未加载的类别就绪。批量移除时改动文档进度 | 扩大类别、浏览器新搜索消失或已变化的文档被移除 |
| 无效输入 | 分别使用截断 JSON、无效 UTF-8、超限文件和损坏偏好，再触发网页标题更新 | 部分合并、损坏数据被空列表替换，或日志出现原始输入与网址 |

## 2026-12-19 第二轮方案三 · HLS 合并前验收

基线 `a04f138858`，当前状态 `verification_pending`。本节验证[离线包](05_download_center_and_settings.md)和[播放会话](13_player_online_playback_reliability_and_compatibility.md)。先区分纯 JVM 逻辑、Android 连接层和设备解码，再判断能否合并。

### 本轮证据

| 范围 | 已执行的检查 | 结果与限制 |
| --- | --- | --- |
| 共享协议 | `HlsManifestTest.java` 10 项，覆盖 BOM、引号、重复属性、三种换行、UTF-8、输入与输出长度及偏移溢出 | 通过 |
| 离线计划与过滤 | `BrowserHlsPlanTest.java` 11 项，覆盖签名路径、去重、范围、增量清单、过滤后的 MAP、序号和残缺输入 | 通过 |
| 播放会话 | `PlayerHlsResourcesTest.java` 9 项，覆盖 6,000 条地址、失败回滚、身份隔离、并发关闭、相对路径和解码后的控制字符 | 通过 |
| 额外压力实验 | 固定随机种子 `20261219`，5,000 组显式与隐式范围、5,000 次精确属性替换。192 MiB 堆内登记 50,000 个资源，尝试 50,001 项并复查旧地址 | 全部匹配，超限请求被拒绝，旧地址仍逐个可读。此实验在宿主临时程序中运行 |
| 下载文件回归 | 重跑上一轮文件名边界、合并、目标冲突、失败恢复、符号链接和跨目录发布检查 | 宿主通过，未调用设备 JNI |
| Android 集成 | `BrowserDownloadM3u8RuntimeTest.kt` 新增 6 项，`PlayerMediaProxyBridgePolicyTest.kt` 新增 4 项 | Gradle Wrapper 下载 9.9.2 时网络不可达，未进入编译或测试 |

宿主使用 JDK 21 按 Java 17 源与目标级别编译 7 个生产类。因本地无 JUnit 依赖，30 项检查在临时副本中移除测试注解、替换断言导入，由独立执行器调用原测试方法。未改动生产源码和仓库内的 JUnit 测试入口。这些结果无法覆盖 Kotlin、OkHttp、Robolectric 或 Android 插件。

### 构建与文档检查记录

- 定向测试与 Debug 构建均在下载 Gradle 发行包阶段停止，错误为 `Network is unreachable`。未取得 `build/android/app/outputs/apk/debug/app-debug.apk`，安装、签名与设备联调待验。
- 当前工作区按需检出源码与文档。`.venv/bin/python -B ci/script/check_documentation.py --base a04f138858` 在缺少其余文档时报告断链和目录缺项。单独使用同一检查器复核本轮 5 份文档的格式、链接、锚点和导航均通过。合并时需在完整工作区复跑全量检查。

### 完整工程复跑

在具备仓库指定工具链与依赖的完整工作区按顺序运行。检查 XML 中实际执行数量、失败和跳过项，确认 Debug 产物来自当前提交。

```bash
./gradlew :app:testDebugUnitTest --tests 'com.kiyori.runtime.browser.browser.*' --tests 'com.kiyori.runtime.player.*' --tests 'com.kiyori.platform.protocol.*' --tests 'com.kiyori.feature.anime.AnimeHlsBridgeTest' --no-daemon --console=plain
./gradlew :app:assembleDebug --no-daemon --console=plain
```

### 设备操作与失败判据

| 场景 | 操作 | 预期结果 |
| --- | --- | --- |
| 长清单 | 打开超过 4,096 段的点播源，播放首段，拖至末段再回到首段 | 同一清单的地址持续可读，首次加载没有因会话表淘汰导致的 404 |
| 重定向与切源 | 在两个受控测试源之间跳转，使用虚构的身份字段，切换音轨后关闭播放 | 新来源不接收原身份，关闭后地址失效。记录字段是否存在，禁止记录真实值 |
| 完整与截短范围 | 分别返回整份 206 清单、残缺 206 清单和媒体分片局部 206 | 完整清单重写为 200，残缺清单失败，分片保留 Content-Range 和原字节 |
| 共享资源 | 同一资源声明两段 4 字节范围，先只提供 7 字节再提供 8 字节 | 首次失败不留清单、目录或正进度，重试成功且资源只计一次 |
| 过滤与本地播放 | 过滤中间短组，保存、改名、断网重播、合并 MP4，对照删除点前后的画面和声音 | 无额外网络请求，跳转后不重复片段，初始化段可读，合并失败时源包仍可打开 |
| 取消与恢复 | 让一个分片持续缓慢返回，另一个分片失败或主动取消，然后重试 | 工作协程全部退出后清理暂存，净进度回滚，已存在的同名文件保持原样 |

## 2026-12-19 方案三 · 下载抽屉与合并验收

适用于浏览器、负一屏、哔哩哔哩复用的下载面板。状态 `verification_pending`。
本轮仅调整确认、选择和文件名处理。入口导航、下载引擎设置、系统下载列表不变。

### 交互设计与代码定位

- `apps/android/src/main/java/com/kiyori/feature/browser/WebSessionDownloadDrawer.kt` 的 `confirmDelete`（542）原来在未显示文件选项时也会传入删除文件标记。现在“删除记录”只移除记录与未完成分片；“同时删除文件”只对已确认、已完成且可删除文件的任务生效。“返回”不执行任何写操作。
- 同文件 `DownloadConfirmationDialog`（1216）让取消下载和删除使用不同操作文案。危险操作使用错误色，保留清晰的返回按钮。操作纵向排列，最小高度 48 dp，整段内容可滚动。任务卡（950）仅在批量模式暴露复选框语义，未获资格的卡片禁用，图标不重复播报。
- `apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserDownloadDrawerPolicy.kt` 的 `confirmedBrowserDownloadTargets`（313）按任务 ID 从最新 UI 快照取值。删除前逐项比对状态、名称、位置、完成时间与文件权限；取消只要求当前仍可取消。任一项过期时整批不派发并提示重选。派发后每个任务独立处理，不承诺跨任务事务。
- 同文件 `browserDownloadDrawerActions`（196）将运行时提供的 `canResume` 映射到已取消任务。`validateBrowserManualDownload`（357）拒绝单独的点作为扩展名。`.env` 添加 `txt` 时保留主名，重命名和后缀输入遵循相同语义。

### 设备操作矩阵

| 场景 | 操作 | 应观察的结果 |
| --- | --- | --- |
| 弹窗期间下载完成 | 对下载中的任务选择批量删除，等待其中一项完成再确认 | 原选择失效，提示重选，文件和其他任务均保留 |
| 仅删除记录 | 在已下载页搜索并勾选两项，确认前先点一次返回，再选择仅删记录 | 返回时无调用；仅删除目标记录，文件管理器中两份文件仍可读 |
| 批量取消 | 混合排队、下载、失败、已取消任务，全选后等待排队项进入下载再确认 | 只对仍可取消项发取消操作，失败项不能选；恢复操作可用，无删除调用 |
| 移动与重命名 | 展示删除弹窗后，在另一个入口改变任务保存位置或名称 | 旧确认失效，新位置没有被旧选择删除 |
| 读屏和短屏 | Android 横屏、200% 字体、TalkBack，依次聚焦卡片、选项和返回 | 读出复选框状态与禁用状态，无重复图标播报，所有动作可滚动到达 |
| 存储异常 | 删除 SAF 文件前撤销授权 | 保留记录和错误说明，恢复权限后重试，或明确选择仅删除记录 |

### 本轮证据与本地合并顺序

2026-12-19 在稀疏工作区对生产 `BrowserDownloadFiles.java` 使用 JDK 21 的编译器按 Java 17
源级别和字节码目标做独立验证。1 万组随机文件名各检查 3 个编号，另测扩展名及字节边界。
真实临时目录验证了有序合并、单段和多段冲突、提交失败清理、符号链接输入、跨目录与零字节文件。
测试使用注入的文件移动函数，不代表 Android JNI 或 Android 文件系统已验收。

新增 19 个 JUnit 用例，分布在 `BrowserDownloadFilesTest`、`BrowserDownloadPolicyTest`、
`BrowserDownloadTransportTest`、`BrowserDownloadM3u8RuntimeTest`、`BrowserDownloadDrawerPolicyTest`。
定向单测与 Debug 构建都在下载 Gradle 9.9.2 时遇到 `Network is unreachable`，没有进入编译，未生成 APK。
本机缺少合同 JDK 27、Android SDK 与完整依赖。`git diff --cached --check` 通过。
全仓文档检查受稀疏检出限制，未物化的链接目标和目录条目被报告缺失。补齐本轮文档引用的目标后，
复用仓库检查器逐份复核 4 份改动文档，样式、链接、锚点和页内导航未见问题。全仓检查仍待完整工作树复验。

合并前在具备固定依赖和子模块的本地工作树依次执行下列检查。

```bash
git fetch origin codex/review-reliability-20261219
git diff --check 3dcb5ec043 origin/codex/review-reliability-20261219
git diff --stat 3dcb5ec043 origin/codex/review-reliability-20261219
```

在隔离的候选工作树中核对本地未提交内容，按分支合并后的实际版本执行下列命令。
若基线已前进，首先复审 `BrowserDownloadSupport.kt` 中的调度、目标预留和文件回收冲突。

```bash
.venv/bin/python -B ci/script/check_documentation.py --base 3dcb5ec043
./gradlew :app:testDebugUnitTest --tests 'com.kiyori.runtime.browser.browser.BrowserDownload*Test' --tests 'com.kiyori.runtime.browser.browser.Round2DownloadVerificationTest' --no-daemon --console=plain
./gradlew :app:assembleDebug --no-daemon --console=plain
test -s build/android/app/outputs/apk/debug/app-debug.apk
```

Windows 使用项目虚拟环境的 `Scripts/python.exe` 与 `gradlew.bat`。记录实际测试数量、失败报告、
APK 摘要和设备系统版本，按上表复测后再决定是否发布到主分支。若确认范围异常，停止该批量操作，
保留任务记录和原文件，并附脱敏后的状态序列。历史验收记录仅对应各自观察日期。

## 每个里程碑的本地验证

1. 受影响模块的 JVM 或纯逻辑测试
2. `\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main`
3. `git diff --check`
4. 必要的 Kotlin 编译或 Android 单元测试
5. `\.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`
6. 核对 `apps/android/build/outputs/apk/debug/app-debug.apk`

阶段 8 与阶段 9 必须分别完成以上六项。阶段 8 的 APK、native 清单和日记事件稳定后才允许开始阶段 9；
最终构建不得用阶段 8 制品冒充。

APK 证据至少记录：绝对路径、生成时间、大小、SHA-256、application ID、versionCode、versionName、minSdk、targetSdk 和 Android Debug v2 签名。涉及 native 依赖时额外记录 ABI、ZIP 16KB 对齐和每个 arm64 ELF 的 `PT_LOAD` 对齐。

播放器 native 审计还必须核对：

- APK 只包含 `arm64-v8a`，同一 SONAME/文件名只出现一次
- `libmpv.so`、`libplayer.so`、七个 `libmp*.so` 播放器 FFmpeg、FFmpegKit 的九个 native 库与唯一
  `libc++_shared.so` 均存在
- 不含旧 FFmpeg `n6.0` 库、未命名空间化的 mpv FFmpeg 依赖或旧手工 C++ runtime
- `libmpv.so`/`libplayer.so` 的 FFmpeg 未定义符号全部由 APK 内隔离的 `libmp*.so` FFmpeg `n8.1.2`
  提供；FFmpegKit 继续只解析正常 `libav*.so` 名称
- `libmpformat.so` 必须保留 `--enable-mbedtls`、Mbed TLS 3.6.6 和 HTTPS 协议证据；播放器初始化必须
  设置固定 `tls-ca-file`、`tls-verify=yes` 和 `ytdl=no`
- `libmpv.so` 所需的 C++ 未定义符号全部由 APK 内唯一 `libc++_shared.so` 提供；至少固定检查 float/double
  两个 `__from_chars_floating_point` 符号
- 固定上游输入哈希、薄 AAR 输出哈希和最终 APK 中每个 native entry 哈希可追溯
- 根 `LICENSE`、`NOTICE`、`PLAYER_NATIVE_STACK.md` 与应用开源许可证列表对同一来源/版本/许可陈述一致

## 当前最新本地制品

### 2026-07-29 原生 HTTP/HTTPS 在线播放修复

- Debug APK：`D:\10_Project\Kiyori\app\build\outputs\apk\debug\app-debug.apk`
- 时间 `2026-07-29 14:22:10 +08:00`，大小 `474822245` 字节，SHA-256
  `969C20C2FC6E1A401CFF51812EC1936AB674ECF5B2F51D0A7AB1589FBB35A6A7`
- `applicationId com.kiyori`、`versionCode 45`、`versionName 0.1.0`、min 26、target 34、compile 36；
  Android Debug v2 与证书 SHA-256
  `E72AD950D07ADBEDFB9C909C48D922FDDB3560677012DA79B686A127867AE902` 验证通过
- APK 只含 `arm64-v8a`；53 个 native entry 无重复 basename，52 个 AArch64 ELF 的全部
  `PT_LOAD >= 0x4000`，唯一非 ELF 为既有 2 字节 `libsudo.so`
- 正常名称 FFmpegKit 九库与播放器七个 `libmp*.so` FFmpeg 同时存在且文件名互斥；
  `libmpv.so` / `libplayer.so` 对正常 `libav*.so` 的 `DT_NEEDED` 为零
- `libmpv.so` 需要 251 个、`libplayer.so` 需要 34 个版本化 FFmpeg 符号，去重并集 256 个；
  namespaced mpv FFmpeg 提供全部定义，缺失 0
- `libmpv.so` / `libplayer.so` 的 99 个唯一 C++ 引用在隔离 FFmpeg 与唯一
  `libc++_shared.so` 中缺失 0；float/double `__from_chars_floating_point` 均存在
- `libmpformat.so` 包含 FFmpeg `n8.1.2`、`--enable-mbedtls`、Mbed TLS `3.6.6`、
  `mbedtls_ssl_handshake` 和 HTTPS 证据；`zipalign -c -P 16 -v 4` 为
  `Verification successful`
- `:app:assembleDebug` 为 `BUILD SUCCESSFUL in 46s`，233 个任务零失败，构建末尾
  `:app:verifyDebugPlayerRuntimePackaging` 通过
- 未安装 APK、未操作设备；真实 HTTPS MP4、HLS、Referer/Cookie、重定向、证书失败与网速/缓冲状态
  保持 `verification_pending`

### 2026-07-28 阶段 9 播放器与浏览器嗅探

阶段 9 播放器与浏览器嗅探最终制品：

- `D:\10_Project\Kiyori\app\build\outputs\apk\debug\app-debug.apk`
- 时间 `2026-07-28 10:59:29 +08:00`，大小 `468740360` 字节，SHA-256 `44642BF9A4EE713D2566B6FEF2E77865067E7CB2D030F705D139075003B1ED03`
- `applicationId com.kiyori`、`versionCode 45`、`versionName 0.1.0`、`minSdk 26`、`targetSdk 34`、`compileSdk 36`
- Android Debug v2 签名通过，证书 SHA-256 `E72AD950D07ADBEDFB9C909C48D922FDDB3560677012DA79B686A127867AE902`；`zipalign -c -P 16 -v 4` 为 `Verification successful`
- APK 只含 `arm64-v8a`；46 个 native 文件名无重复，45 个 ELF 的每个 `PT_LOAD` 最小对齐均至少 `0x4000`；既有 2 字节 `libsudo.so` 是唯一非 ELF
- `libmpv.so` 需要 251 个、`libplayer.so` 需要 34 个版本化 FFmpeg 动态符号，去重并集 256 个；APK 内唯一 `n8.1.2` 库集合全部提供，缺失 0；版本字符串为 mpv `v0.41.0-dev-g2339eb727` 与 FFmpeg `n8.1.2`
- 九个 arm64 ELF 依赖唯一 `libc++_shared.so`，共 146 个 C++ 引用、121 个唯一 C++ 符号，缺失 0；
  `libmpv.so` 与 runtime 均为 Android Clang `21.0.0` build `13989888`，现场缺失的 float/double
  `__from_chars_floating_point` 两个导出均存在
- mpv AAR 为 `29075301` 字节、SHA-256 `ECDC87102E7B4A9BB9C9D46AF863F7C32B25B9AAB7A161614AF6646FFD603F70`；
  FFmpegKit arm64 AAR 为 `29989550` 字节、SHA-256 `1A30A94226BF2157927EC6EDBB20154F9A1C1C53580F59CF55EFE46DB87A5AB3`
- 本轮 native 依赖 Python 测试 `18/18`、输入门禁、构建后 runtime 门禁和 Debug 构建通过；此前全量 JVM
  `555/555` 与播放器行为测试结论未被本轮二进制所有权修改改变
- 用户提供的 `ThreadPoolForeg` 崩溃已修正：`shouldInterceptRequest` 只读 `WebSession.appliedUserAgent`，不再从后台线程调用 `WebView.getSettings()`；该修正后的 APK 才是本节制品
- `MPV_EVENT_END_FILE` 不再把 replace/stop 误判成自然结束；`eof-reached`、JNI `LinkageError` 可见错误、浏览器悬浮后台暂停和 Android 26-28 截图保存路径均已进入本节制品
- 用户 `2026-07-28 10:06` 真机截图中的 `dlopen` 缺失 C++ 符号已在该制品的输入门禁和 APK 审计中消除；
  重新安装后的真实播放、硬件解码、Anime4K 性能、手势、悬浮/全屏往返、后台行为和站点兼容仍为
  `verification_pending`

阶段 8 播放器基础制品：

- `D:\10_Project\Kiyori\app\build\outputs\apk\debug\app-debug.apk`
- 时间 `2026-07-28 01:49:07 +08:00`，大小 `468740920` 字节，SHA-256 `E92FF610D80F9F632EEC3AE08FA857760CD8E65D9FB807DE2829AAE968C2D6C6`
- `applicationId com.kiyori`、`versionCode 45`、`versionName 0.1.0`、`minSdk 26`、`targetSdk 34`、`compileSdk 36`
- Android Debug v2 签名与 `zipalign -c -P 16 -v 4` 通过
- APK 仅含 `arm64-v8a`；46 个 native 名无重复，45 个 ELF 的最小 `PT_LOAD` 均至少 `0x4000`，既有 `libsudo.so` 为唯一非 ELF
- `libmpv.so`/`libplayer.so` 所需 254 个 FFmpeg 动态符号由统一 `n8.1.2` 栈全部提供，缺失 0；mpv 字符串为 `v0.41.0-dev-g2339eb727`
- 该制品只冻结阶段 8 证据；阶段 9 完成后必须以新的最终 APK 替换，不得直接交付此文件

- 浏览器与负一屏共享下载抽屉切片：`D:\10_Project\Kiyori\app\build\outputs\apk\debug\app-debug.apk`
- 生成时间 `2026-07-27 13:31:19 +08:00`，大小 `449493090` 字节，SHA-256 `89CADC2171FC9B07202F9CB084CBC87F2A48ECB7AA17BBA830978C38AF5C924C`
- `applicationId com.kiyori`、`versionCode 45`、`versionName 0.1.0`、`minSdk 26`、`targetSdk 34`、`compileSdk 36`
- Android Debug V2 签名通过；`zipalign -c -P 16 -v 4` 为 `Verification successful`
- 本轮 Shell 回归定向 `KiyoriShellStateTest` 为 `35/35`，覆盖抽屉显示、退出动画、完全隐藏、AI 非根路由下负一屏入口、Back 优先级和完整 Shell 保存恢复；此前下载全链路五组测试基线为 `80/80`。Formal readiness、旧拆分式 Shell 保存变量零匹配与 `git diff --check` 通过
- `:app:assembleDebug` 为 `BUILD SUCCESSFUL in 1m 35s`，231 个任务零失败，其中 31 个执行、200 个为 up-to-date。该制品保留下载抽屉切片，并新增 pnpm 完成事件检测修正、悬浮搜索页 Back dispatcher owner 和 Gradle native ripgrep 打包。软件首页与负一屏实际触摸、抽屉视觉与拖动、菜单周围点击关闭、长按动作、输入法遮挡、SAF 文件与权限、Android `DownloadManager`、真实 M3U8 remux、APK 自动清理、PNPM 卡、AI 文件搜索和悬浮搜索 Back 仍为 `verification_pending`

## Git 门禁

- 当前 Goal 默认只保留本地修改和 Debug APK，不创建提交、不推送
- 用户在当前任务中另行明确授权提交时，才再次确认 `main`、HEAD、工作树和 staged allowlist
- 禁止纳入 `work/`、APK、AAB、Gradle cache、`.venv`、凭据、运行日志和任务日记
- commit message 只描述当前里程碑
- 另行授权推送后，`git push origin main` 成功才使用 `git ls-remote origin refs/heads/main` 核对 SHA
- 已授权推送发生网络失败时，只允许有界重试同一提交；不得产生额外空提交或强制推送

## 终局真机清单

- overlay 背景覆盖状态栏，图标明暗正确，实体/手势 Back 按优先级工作
- 人工普通/无痕窗口可被 AI list、select、snapshot、click 和 type
- 普通与无痕网站数据隔离，最后一个无痕窗口关闭后数据消失
- 首页、全屏搜索、窗口缩略图、Settings Home、下载中心和负一屏在手机、平板、横屏和旋转后正常
- 下载队列、暂停、恢复、失败、重试、打开、删除和设置生效
- 阅读模式、网站配置、广告标记和工具箱不会刷新当前网页
- 视频 Intent 进入播放器，播放、seek、手势、方向变化、悬浮和全屏转场正常
- 浏览器播放器三态切换不刷新、重载、重缓存或改变网页滚动/表单状态

## 交付状态

自动检查和 Debug 构建完成后，只能声明本地实现与构建通过。状态栏、系统 Back、设备 WebView Multi-Profile、OEM overlay、硬件解码、手势和站点兼容必须由用户安装最终 APK 后验收，因此最终任务状态为 `verification_pending`，直到用户反馈关闭。
