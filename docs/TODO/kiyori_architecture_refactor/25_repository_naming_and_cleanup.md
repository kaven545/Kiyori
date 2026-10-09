# 第二轮目录与命名整理

## 契约与基线

2026-10-09 基线 `56137e9600a587db5b1176a85972e0c017e0b6e2`，main 干净，terminal
固定 `3563bb08` 且工作树干净。用户授权分析、实现、安全清理、全部提交推送。
稳定数据、组件、JNI/AIDL、第三方来源与许可证保留；没有设备或发布操作。

## 全目录分析

第二轮清理前的正式 inventory 递归覆盖 38,981 目录、401,048 文件，35.567 GiB，隔离 64 链接，
零读取错误；不统计 Git 对象。仓库外完整 JSON 保存每个目录的累计大小与文件数。
目录不能按名称判断可删；父仓跟踪统计也不能代表子模块内容没有源码。

| 根职责 | 当前实现与处理 |
| --- | --- |
| apps | Android 主宿主、Flutter 产品 runner、Add-to-app 薄入口、独立 WebChat；保持单一业务 owner |
| libraries | 八个真实 Android/JNI 库；终端固定子模块，旧模块 .cxx 与当前源码分开审查 |
| crates / packages | Rust 算法/核心/FFI/JNI 与 Dart 展示/FFI/平台协议；根 workspace/lock 唯一 |
| build / .cxx / target | 当前平台输出、AGP 持久 staging、Cargo 标准缓存；明确工具所有权，不强改生态保留目录 |
| tools / buildSrc / ci / config | 开发入口、Gradle任务实现、验证编排、机器合同；去掉无人消费的旧发布链 |
| extensions | 实际分发的脚本与 ToolPkg；dist 中的已跟踪分发输入不能按名称删除 |
| docs | 正式契约、开发/用户说明、专项状态与历史证据；孤立旧包目录的说明迁往实际实现旁 |
| work | 10.554 GiB 临时实验；重复输入、历史APK与下载可清理，独有实验源码先保存和核对 |
| 工具缓存与本机输入 | .venv、node_modules、模型、AAR、办公运行时有实际消费者，保持有效开发环境 |

每个跟踪子目录由 Git 路径树核对；生成树由 inventory 全量覆盖。源码布局沿用九层
`com.kiyori`、标准 Flutter 五平台 runner、Dart packages 与 Rust crates，不创建空占位模块。
Android 最终包继续使用 `build/android/app/outputs/apk/debug/app-debug.apk`，
Windows 使用 `build/windows/x64`；Apple/Linux 尚需对应宿主，不写成已构建。

源码路径清单另覆盖父仓候选 5,231 文件和 1,523 目录（观察时数字，新增测试另计）。
剩余 278 个带 Operit 的文件路径逐类核对：228 个 Android compatibility、27 个设备测试
脚本、10 个上游集成历史专项、8 个 APK helper Java 桥、4 个 QuickJS JNI、1 个工作区格式。
QuickJS 的 native 导出与 APK helper 的 `Java.type` 是实际消费者；不能仅改文件夹抹掉稳定身份。
设备脚本路径需要与 ADB runner 合同一同迁移，历史专项保存真实来源，不伪造为 Kiyori 原创。

## 问题与实施计划

1. Java/Go/Node/TypeScript/Flutter 新建模板仍生成 Operit 项目名，改为 Kiyori，闭合
   包声明、源码目录、测试导入、五平台产品名与文档；`.operit` 工作区格式保持兼容。
2. 四份源码说明遗留在已无实现的旧包树，移动到实际 Kiyori 实现旁，纠正 LazyColumn
   说明和链接；脚本指南的稳定 Java 桥示例保留。
3. WebChat 私有 npm 名称与本机工具临时目录改用 Kiyori；浏览器已有 token 存储 key 保留。
4. 旧 hotbuild 自动链默认指向外部 OperitNightlyRelease、按旧版本补丁号发布且复制 APK
   到源码目录，与 Kiyori 固定版本/原位产物契约冲突；无当前构建/运行时消费者，退役工具
   与未初始化 gitlink。Git 保留历史，不修改外部仓库。
5. 清理精确已核实目标；根当前缓存与有独有修改的播放器实验不混入泛化删除。
6. 调试 ToolPkg 打包存在已确认的路径问题：剥离绝对路径前导斜线、允许 `..`、跟随文件
   链接，以及创建 ZIP 失败时泄漏临时目录。改为验证包内路径、根 manifest、拒绝链接，
   在异常时清理本次临时目录；离线测试覆盖正常嵌套 main 和各错误分支。
7. 图标/颜色盘点工具仍从已不存在的根 `terminal` 读取子模块，导致静默漏算；修复为
   `libraries/terminal`。全目录 inventory 原先只使用父仓索引，误把子模块源码列为
   非跟踪文件；改为递归读取已初始化子模块索引，缓存与源码的判断保持可复核。

稳定字符串快照的 `com.operit.` 计数从 19 到 13，精确对应 Java 模板三个包声明及
Gradle 的 group/mainClass/Main-Class，均已同步目录与消费者；未放宽其他稳定身份断言。
首个交付提交 `85d5188f2` 的图标全量 CLI 另发现既有色板缺少 31 个 Material glyph
分类，明确报错；目录修复的离线夹具通过，颜色实际扫描恢复 59 个 terminal 引用。
续轮按实际音乐、视频、哔哩与扫码用途补齐唯一语义角色表，并重建三份历史 CSV；
345 种 Material 图形、424 个源文件全部可分类，两个盘点入口无写入复核通过。
没有新增色值或改动布局；Leaderboard 的非 authoritative 备用色由统一统计类身份接管，
显式白色、状态色及 authoritative 领域色保持。详见[图标专项](../icon_color_refinement/index.md)。

## 清理执行边界

### 续轮：第三方播放器 checkout 契约

基线 `75a011be5`，工作树干净。进一步检查播放器与 FFmpegKit 实验目录中的 65 个
嵌套 checkout，发现正式播放器构建器错误套用了自有 `apps/android/` 路径。
固定上游 `168e0a5e43b37c85509050cddcb5eaddc2e313c0` 实际使用 `app/`，影响
Gradle/JNI 输入、Windows NDK 补丁匹配与最终 AAR 获取。恢复第三方原布局，不移动
Kiyori 自有 Android 模块，不改依赖、版本或业务 owner。

计划：固定上游源码离线复现 → 修复 8 处路径 → 真实源码临时副本物化与幂等核对 →
产物获取回归测试 → 完整 Debug/实包审计 → 精确提交推送。实验 checkout 保持原状，
修改可按本轮提交逆向回滚；完整播放器源码重编和设备验收不纳入本次路径修复证据。

验证：固定上游提交提取 30 个真实文件到临时副本，全部 Windows 补丁成功应用，
重复执行的文件摘要完全一致；38 项 Android 依赖测试通过。新增回归在两个目录同时
放置不同 AAR，确认获取上游 `app/` 产物并核对复制内容、审计输入和 SHA-256 旁车。
完整 native Debug 39s / 239 tasks（20 executed、219 up-to-date）与实包审计通过，
APK 摘要保持 `a382b221f6e24deabafe7e4a72e54f935bdc8eb19e08fc39196734a2e2a6566c`。

实验状态取证 65 个 checkout：54 个干净、11 个有修改或未跟踪文件，命令零错误。
`Utils.kt` 的版本填充、构建脚本和依赖补丁属于实验/物化内容，未将其直接删除。
60 个先前核实的垃圾目标本轮仍存在；用户已要求提供手动 PowerShell 清理指令，
清理脚本与清单保存在仓库外，默认只预览。实际删除与释放空间须以用户执行后核验为准。

本轮对七个无链接旧 native 目录进行了带仓库范围、跟踪/忽略和链接检查的 PowerShell
删除尝试，执行平台在创建进程前以 `blocked by policy` 拒绝。没有改用其他工具绕过，
这些旧缓存本轮已删除字节为 0；此前用户完成的首批清理仍是独立历史事实。
链接缓存、历史 APK/媒体与实验源码同样保持待清理，不能将 Git 的删除提交解释为磁盘
缓存已清空。已退役的跟踪工具可从本轮基线 Git 恢复。

重新逐项核验第二批 60 目标仍全部存在，合计 11,992,319,717 bytes（11.169 GiB），
文件项补充 SHA-256，目录项保留字节/链接清单。办公正式输入与迁移源 192 文件逐个
SHA-256 一致。构建期间第二次 inventory 为 35.617 GiB、401,156 文件，零读取错误；
新增构建缓存解释占用变化，不能报告为已释放空间。

## 验证与交付

- 32 项定向 Python 测试通过，覆盖 ToolPkg 路径/链接/失败清理、目录统计、终端盘点、
  同步和源码归属；Node hook runner 语法检查通过。
- WebChat `typecheck` 与 Vite 生产构建通过。Java 模板真实 javac/java 通过；Flutter
  模板临时副本的 analyze 和 widget smoke test 通过，模板源目录没有生成依赖或缓存。
- 文档结构/链接/目录 570 文件零问题；完整 architecture `phase=m03`、formal readiness
  通过。根 README 未改，不需要用内部整理扩大用户上手说明。
- hybrid 完整 Debug 5m18s / 292 tasks（44 executed、13 from cache、235 up-to-date）
  通过，622,165,115 bytes，SHA-256
  `de5ccd54030c4677db4666d924d099d6fdde3674007783f11c545e671c981a16`。
  实际 audit 验证身份、唯一 launcher、独立可信证书、V2、ARM64、ELF/ZIP 16 KB、
  C++/JNI/DEX 与辅助 APK，通过后串行恢复 native。
- native 完整 Debug 9m52s / 239 tasks（36 executed、8 from cache、195 up-to-date）
  通过；首个交付时 `build/android/app/outputs/apk/debug/app-debug.apk` 为 579,358,723 bytes，
  SHA-256 `d30068800f46f3ecce42b881ce061390fb93ca3e731cac5b4474626edbf265fb`。
- native 实包 audit 同样通过：70 个 native 库、独立可信 V2 单 signer、ELF/ZIP 16 KB、
  搜索 JNI、唯一 C++ runtime、DEX 模式及辅助 APK，旁车字节/摘要与当前包一致。
  hybrid 的 73 个 native 库是观察值，不是固定数量断言。
- 候选审计 65 个变更文件，58 个新增/修改内容项，无凭据、异常大文件、构建产物或
  子模块内容混入；terminal gitlink 不变且工作树干净。候选提交后执行 hygiene、
  Markdown Git 树链接与 fresh clone，再正常推送并核对 main；结果以 Git 与本轮日记记录。
- 本地证据不替代其他专项 `verification_pending`；
  本轮未执行设备、Windows runner、Apple/Linux 构建、远端 CI 或发布。
- 图标续轮 8 项 JVM 测试通过；完整 native Debug 2m7s / 239 tasks 与实包审计通过。
  最终 APK 更新为 580,128,722 bytes，SHA-256
  `a382b221f6e24deabafe7e4a72e54f935bdc8eb19e08fc39196734a2e2a6566c`。
  盘点无写入复核通过；文档 570 文件零问题，现场视觉仍待验收。

该阶段源码整理与本地验收已收束，当时整体仍为**部分完成**：约 11.17 GiB 垃圾删除受平台
策略阻止；随后用户已完成删除，新的现场结果见下节。播放器独有实验与其余小文件的最终
清理另有明确边界，图标分类缺项已于续轮修复。
不能宣称全项目无缺陷或完全脱离所有稳定 Operit 协议。后续继续本清单和迁移阶段，
不靠批量替换稳定接口或清空不明源码把进度写成完成。

## 清理验收与实验归位续轮

2026-10-09 基线 `6984b294e7cf29a99995e7f45b5842fdc132df01`，main 与 terminal 干净。
用户完成第二批 60 项清理后，本轮再次逐项确认全部不存在；清理后统计、有效输入和
净变化口径见 [24 号现场验收](24_repository_layout_and_cleanup.md#2026-10-09-第二批用户清理后的现场验收)。
历史阻塞与原观察值保留，不以旧日记状态覆盖新现场。

1. 审查 65 个实验 checkout 的固定身份、diff、未跟踪文件和生成树；与正式物化函数核对，
   独有源码先归位或保存精确恢复证据，再清理无活动消费者的旧树。
2. `work/ffmpegkit-host-repro` 的 C harness 与 scheduler sanitizer 脚本是独有有效工具，
   迁入 `tools/ffmpegkit_native_build`，同步工具索引与 native 契约，不将它们作为垃圾删除。
3. 设备 JS 测试资产按 runtime/platform 领域归位，闭合相对 harness、ADB 示例与真实 Java
   类型；修复已经迁移的类引用和把 namespace 误当 application ID 的断言。
4. 纠正构建指南残留的退役夜间 gitlink 警告、默认工具架构的旧实现路径与 native 栈旧 NDK
   描述；第三方布局、稳定桥类、历史证据继续保持真实。
5. 验证 JS bundling/实际类可用性、宿主复现入口离线错误分支、必要 Python/架构/文档检查，
   串行 native Debug 与实包审计，再审阅精确允许清单提交推送 main。

本轮设备执行、Android/JNI 现场、完整播放器源码重建及 Apple/Linux/Windows 现场均不纳入
本地通过声明；根 README 与跨平台业务状态不因工程整理扩大。

### 实施与实验分类

- 26 个 JS 资产迁入 `runtime/browser`、`runtime/ffmpeg`、`runtime/javascript`、
  `platform/tts_cleaner` 和 `platform/waifu_splitter`，共享 harness 的相对导入全部闭合。
  TTS、Shell、ActionListener、StreamBuilders 指向当前 Kiyori 实现；WaifuMessageProcessor
  及其 StreamingSession 保持实际兼容身份。ADB 文档与批处理/Bash 示例同步，两个不存在
  或执行模式不符的 `bridge_contract_runner.js` / `return_object.js` 示例改为真实模块入口。
- 三处 JS application Context 断言纠正为 ADB runner 实际选择的 `com.kiyori`；原 Android
  示例测试归位为 `KiyoriApplicationIdentityAndroidTest`，通过 Variant 的
  `BuildConfig.APPLICATION_ID` 验证目标 Context，不把 namespace 当安装身份，Clone 同样适用。
- 独有 `ffmpegkit_host_main.c` / `run_repro.sh` 归入正式工具目录为
  `host_scheduler_main.c` / `run_host_scheduler_sanitizer.sh`。脚本在改变 cwd 前拒绝相对路径，
  避免复制输入与运行输入指向不同目录；保留 r3 复现条件，不改当前 overlay/native 产品。
- 65 个嵌套 checkout 实地重核：54 干净、11 有差异，Git 命令零错误。33 处上游绑定修改
  中 29 处与正式物化一致；4 处历史差异是 build3 的 buildall、M8 的 FFmpeg 宿主参数，以及
  M8/M9 的 Utils 构建版本填充。另有 FFmpeg library.mak 的正式 Windows 补丁及生成树。
  所有修改文件、精确 binary diff、独有包装文件和 source-lock 已保存到仓库外恢复目录，
  不把 dirty 状态直接判为垃圾。
- build/build2/build3 每个普通非 Git 文件与保留的 build4 逐字节比较：58,121 文件完全相同，
  107 个不同文件另外保存并核对 SHA-256。预览后实际移除三树及其中四个 SDK junction 本身，
  文件逻辑长度减少 1,088,207,226 bytes（1.014 GiB）；没有遍历或删除外部 SDK。
- `work/player-native-build4` 继续保存选定 M9 与历史 M8 的固定源码、已审计来源和隔离编译树；
  `work/ffmpeg-kit-native-build` 的干净 framework checkout 为固定第三方源码，
  `work/ffmpegkit-native-outputs` / `work/player-native-outputs` 保留 source/candidate 及摘要。
  它们不由应用 Gradle直接消费，也未被宣称为垃圾；后续完整 native 重建与候选恢复契约
  确认后才能进一步收束，不为本轮表面清空而删除唯一基线。

### 本轮验证与剩余边界

- 42 项 Python（inventory 与 Android 依赖）通过；已选 mpv/FFmpegKit AAR 的实际闭包校验
  通过，SHA-256 分别为 `f52aca6f35c651be7aab55f2efe6b5f40180d1ebaeb1404cc446470bf8deb6a4`、
  `7e6b4c20a93dfb3b90bc7f3c5d724cf657b70e2469ea4f2b1110396a8d345394`。
- 29 个 JS 文件中 18 个模块实际 esbuild bundle 并通过 Node 语法检查，11 个 script-mode
  入口在异步包装中语法通过；7 个真实 Java 类身份在 APK DEX 全部存在。
- 宿主复现工具与 ADB Bash 语法通过；控制命令夹具验证隔离副本、输出和原输入保留、
  相对路径拒绝、已存在输出拒绝、缺失输入拒绝，共 4 项。未运行真实 FFmpeg sanitizer，
  不能把夹具生成的输出当 native/media 通过。
- 架构 `phase=m03`、formal readiness、文档 570 文件零问题通过。根 README 未改，
  catalogs 及自动页内导航已刷新审阅；保护快照、依赖版本、terminal gitlink 均未修改。
- 三份旧实验树实际删除后，inventory 为 22,946 目录、222,150 文件、25,459,232,990 bytes
  （23.711 GiB），27 链接、零错误。相较本轮起点 work 恰好减少 1,088,207,226 bytes；
  全仓净减少 1,088,198,475 bytes，差异是期间工具/源码生成变化。该观察与 AndroidTest
  编译并行，最终构建后统计另行回填，不解释为磁盘可用空间。
- 有效 AAR/模型/subpack/jniLibs/办公输入共 211 文件、523,741,704 bytes，清理前后逐个
  SHA-256 完全一致；办公为 192 文件，local.properties 指向正式 libs 目录。
- 移除迁移后的空测试包树及两份 `work/ffmpegkit-host-repro` 旧副本的独立命令被执行平台
  `blocked by policy` 拒绝，未执行、不绕过。旧副本合计 5,135 bytes；小目标的手动 PowerShell
  脚本保存在仓库外，默认预览，等待用户操作。三份已经删除的实验树不会重新列为待删。
- `:app:compileDebugAndroidTestKotlin` 2m46s / 149 tasks（8 executed、3 from cache、
  138 up-to-date）通过；规定完整 native Debug 1m58s / 239 tasks（20 executed、
  219 up-to-date）通过。最终 APK 580,128,722 bytes，SHA-256
  `a382b221f6e24deabafe7e4a72e54f935bdc8eb19e08fc39196734a2e2a6566c`。
  实际 audit 验证 `com.kiyori / 0.1.0 / 1`、native 模式、唯一 launcher、70 native、可信
  V2 单 signer、ELF/ZIP 16 KB、C++/搜索 JNI/DEX 与两个辅助 APK；办公实际包审计验证
  14 native 库与 177 资源逐个摘要。AndroidTest 只是编译，没有设备测试结果。
- 构建后的最终 inventory 数字与准确净变化记录在 24 号清理账目；当前构建不读取已删除的
  三份实验或第二批 60 项。69 个精确 Git 路径审阅通过，26 JS 文件的迁移差异逐一证明只含
  批准的路径、harness 与身份修正；无新链接、异常大文件、私密配置或子模块改动。
  既有 FFmpeg probe 的 BOM 保留，不进行范围外格式化；根 README 保持不变。
  候选树 hygiene、Markdown links、新鲜克隆与正常 push/ref 核对在形成提交后执行，
  最终提交身份由 Git 与日记记录，避免提交自身 SHA 循环写回树。

本轮工程实现、构建和实包验收已完成；全项目整理仍为**部分完成**。剩余小清理受策略拒绝，
build4/固定框架和候选输出有明确恢复/重建用途，其他 `work` 材料还需按消费者继续审查；
不能从已扫描全部目录推导全部实验已经退役，也不进入跨平台业务 owner 接管。
