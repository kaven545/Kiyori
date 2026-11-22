---
status: verification_pending
---

# 工具箱 UI 与功能完善

## 2026-11-22 UI 续做与功能回归

沿用 `main@3b86387c9` 的既有未提交 UI 实现，完整续做合同和全应用进度见
[UI 统一专项](../ui_style_unification/index.md)。本轮不操作设备、不连接真实业务服务。

| 入口或共享层 | 本轮实际增量 | 验收状态 |
| --- | --- | --- |
| 分组管理 | 删除接入共享危险确认，保存互斥和错误仍由偏好 owner 持有 | 共享交互、偏好回归与本批 Debug 实包通过；现场 pending |
| 日志控制台 | 容量不变仍跟随新记录；真实滚动回看时停止跟随，清空和筛选不修改原始日志 | 四项真实列表回归通过；现场 pending |
| 命令执行 / FFmpeg | 保留接手时的输出、预设和手动路径增量；复核执行 guard、原取消链与输出分块 | 状态、命令和输出回归通过；真实命令/编解码 pending |
| 文本转语音 | 清空和取消退出确认复用共享组件，保留导出/配置保存的返回保护 | 宿主回归覆盖任务状态，真实合成和 IME 待现场验证 |
| 语音转文字 | 清空和取消确认复用共享组件，导出反馈只显示页面最新消息。返回确认等待期间识别自然完成时保留在工作台 | ViewModel、真实页面交互和权限、语音服务分别取证 |
| SQL | 复核原始查询、非只读确认与结果呈现，未改数据库执行 owner | 查询计划、执行及 SQLite JVM 回归通过；设备现场 pending |
| 图片处理 / 网页打包 / 界面调试 | 核对图片任务状态、网页打包输入与导出入口和调试布局，保留专业内容和系统权限 owner | 文件 Provider、封装实际页面与现场调试待验证 |
| 文档 / 音乐 / 阅读 / 番剧 / 哔哩哔哩 | 核对宿主导航和共享组件，复核内容工作台的归属 | 文档和媒体专项宿主测试，文件、账号、播放与阅读现场待验证 |
| 自动化 / 权限 / 诊断 / 工具测试 | 核对表单校验、状态投影、授权交接和停止入口 | 宿主策略回归，系统交互和真实诊断待验证 |
| 终端 / 模型服务商 / 插件 | 核对路由、WebView 配置和 DSL 宿主，兼容入口仍按注册表可见性投影 | 终端会话、真实网站和插件运行现场待验证 |

共享输入弹窗的 Espresso 测试曾持续布局而无法 idle，Native/Legacy 与平台 IME 拦截均未解决；
改为沿用仓库已有手动帧时钟驱动生产 Dialog/字段和保存注册表，保留草稿、选区、重建、
busy、提交断言，不以源码合同替代交互证据。追加短屏长说明布局回归后，
最终相关交互合跑 10 类、29 项零失败；应用全集及三项旧测试修正后的具体结果保留在 UI 专项。
修复后标准 Debug 与独立 APK 审计通过，版本、签名和 ABI 保持原合同；
不能将该结果扩大为所有工具已完成现场验收。

## 2026-11-14 全仓维护与工具箱一致性

起点为 `main@f39960acd2ec1e4c3cf104616e761fb43abd2ca5`，父仓和终端子模块均干净。
本轮授权包含全面检查、稳定依赖与工具链升级、架构和清理、工具箱 UI/功能修复及提交推送。
不操作真实账号、设备或生产服务，不改变应用身份、数据格式和唯一状态所有权。

| 阶段 | 工作与验收 | 状态 |
| --- | --- | --- |
| 基线 | 已取得全仓测试与十二个模块 Lint 诊断；主应用完整 Lint 随最终矩阵完成 | completed |
| 稳定输入 | 官方元数据、精确摘要和本机版本已核对；保持已有 Compose/native 兼容例外 | completed |
| 工具与结构 | 音乐呈现归入独立子包；FFmpeg 共享表单与不覆盖策略；修复隔离启动和图片保存 | completed |
| 清理与验证 | 仅处理已确认可再生垃圾；回归、全量 Lint、最终 Debug APK 和独立审计 | completed |
| 工程交付候选 | 精确清单、完整 Debug APK 及四类审计齐备；提交后核验候选树/新鲜克隆与远端 ref | prepared |

风险与回滚：依赖升级可能影响 Compose/native ABI、构建插件和隔离引擎；保持固定上游输入，
逐族验证，不以扩张 baseline、禁用规则、降低断言或隐式回退消除诊断。结构迁移必须同步消费者，
保留公开 ID、偏好和用户分组。基线提交为恢复点，交付后通过普通修复或 revert 恢复。
保留 `.venv`、固定 native/办公输入、模型、ObjectBox UID 备份、子模块和历史恢复证据。
设备触控、读屏、权限、媒体编解码、推理和真实性能必须独立验收，保持 `verification_pending`。
本轮全仓证据集中于此，日志位于忽略的 `work/maintenance-*`。

### 已实施与验收边界

- 音乐的二十个呈现文件与三个测试归入 `feature/toolbox/music`，同步 Shell、设计清单、
  架构精确路径和 import 消费者；播放、偏好、备份和下载 owner 不变。
  自动分页逐页要求实际滚动触底，短列表保留显式“加载更多”，避免一次历史滚动触发短页连续请求；
  页脚与空态计入实际布局数量；
  本地资料匹配的操作区允许换行，避免窄屏和大字体挤压。
- FFmpeg 工作台复用 `ToolboxForm`；五类预设与表单生成均采用 `-nostdin -n`，
  避免已有输出触发无人可答的覆盖提示。手工高级命令继续由用户明确审阅。
- 隔离脚本 UID 在读取包名与进程信息前早退；图片生成声明真实 API31 下限，
  主应用仅对该引擎显式 override，沿用低版本组件禁用与启动守卫保持 API26 安装边界。
- 阅读器图片压缩与写入移出 UI 线程；null 输出流、发布失败回收 MediaStore 条目；
  内存命中的图片也注册长按保存。默认英文、简中与繁中资源保留真实语言归属，
  不以复制中文、扩展 baseline 或关闭缺译诊断解决问题。
  排行来源选择改为不可变 Map 快照；封面相册仅持有应用 Context；数值格式显式遵循系统语言，
  翻译进度的中文参数与默认资源一致，漫画裁剪显式校验页内交集。
- Rhino 稳定版升级同步适配 `TypeInfo`、对象属性键与已编译执行接口；协程继续转移引擎
  实际的线程上下文并在恢复绑定后释放。新增跨线程与宿主能力边界回归，未通过前不记为验收。
- 修正配置变化感知的资源读取、平台常量、动画状态和公共 View API 使用；
  Nightmare 变更在固定上游输入的适配脚本中维护，不改写原版输入。
- 工具链升级为 Flutter/Dart `3.50.0/3.14.0`、Rust `1.100.0`、Gradle `9.9.1`、
  AGP `9.5.1`、Temurin `27.0.1.0.2+1`、CMake `4.5.0`、Node/npm `26.13.1/12.2.2`、
  Go `1.27.4`；其他准确版本见根 `toolchains.json`。同步 CI、JNI 构建入口和版本校验。
  Flutter 共享展示按官方迁移改用 `material_ui`，不强行覆盖 SDK 传递依赖。
- Android、WebChat 与 Dart 可兼容稳定依赖及 lockfile 已升级；上游固定引擎、
  阅读器 jsoup/Hutool 与已记录的 Compose ABI 例外保留，不把预发布版本冒充稳定版。
- 内置扩展补齐稳定输入：账本 Express 5 的命名通配符保持根页和深链可达，新增隔离真实
  HTTP 增删改查回归并接入两条 CI；PC Agent 升级 headless 终端，锁文件恢复官方 npm 地址；
  使用生产会话投影和真实 xterm 验证 ANSI、中文、备用缓冲区和缩放，只替换 PTY 边界。
  WASM 示例统一构建依赖并重新打包，实际导出函数的十二条边界断言通过；生成结果与
  Gradle 的生产清单分别核对。依赖下载保留官方 registry、Content-Range 和完整 integrity 校验。
- `tools/shower` 独立辅助工程同步稳定 Gradle、AGP、Kotlin、AndroidX 和 compile SDK，
  移除没有消费者的旧仓库地址，保留应用身份、最低 API 和未发布版本；独立构建验证另列。
  独立 Lint 的两个错误已定位：广播重复获取受限 `Stub.asInterface`，以及普通 SDK 的显示标志子集
  与既有 shell 特权标志不一致。广播改为复用 ActivityManager owner（API26 起使用框架单例入口，
  旧版本保留对应入口）；特权显示调用集中到现有包装层，原始标志、系统权限检查与异常传播不变，
  不添加 Lint 抑制或低权限回退。反射协议仍需目标设备验收。
  重建脚本的复制目标修正为迁移后的 `libraries/shower/src/main/assets`，避免新服务端
  留在旧目录而宿主继续携带旧包；脚本支持透传 Gradle 参数，随包 JAR 必须与本轮 Release APK 核对。
  构建指南同步本轮准确工具链与 SDK 安装入口。
  独立单元测试 1 项通过，Lint 零错误、16 个警告，Debug 与经过压缩优化的 Release 均构建通过。
  三项真实批处理边界回归验证成功复制、缺少产物及负数构建退出码；失败时保留原资产。
  最终宿主 APK 已核对 Release、源码资产与随包资产逐字节一致，四个 IPC 入口类定义存在。
- 续接核对官方发布页、Git tag 目标和该提交的 `action.yml` 后，九个 CI Action
  全部固定到核对时的稳定提交；三个工作流的 YAML、不可变 pin 和现有输入参数已校验。
  不启用远端 Actions，不改变工作流权限或业务操作。准确版本由工作流中的 SHA 与 tag 注释维护。
- 续接实测修复环境检查器混合 Flutter stdout/stderr 后解析机器 JSON 的问题；
  提示独立保留，stderr 中出现目标版本不能作为通过证据。八项工具链回归及本机 Android
  环境检查通过，环境证据仍只代表工具与声明，不代表设备运行。
- 续接完整矩阵发现 PC Agent 的本机 `node_modules` 被生产资产检查拒绝；修复测试准备路线，
  从运行时的唯一 manifest/lock 将依赖安装至 `build/tooling/runtime-tests/`，同步两条 CI 和
  本地入口。原目录依赖可恢复地移入该构建目录，保留打包器全部拒绝规则；Node 全集复跑
  308 项通过、16 项条件跳过，资产生成及依赖它的主应用检查另行复跑。
- Native 重编译发现 DragonBones 的越界字符串分支把 `0` 传给 `std::string`；
  改为返回空字符串，保留有效索引结果。真实源码的宿主 C++ 边界探针覆盖空列表、有效字符串、
  空字符串、越界及最大无符号索引五项；NDK 重编译与最终实包检查通过。
- CMake 4.5 新构建目录重新取固定源时遇到官方归档传输中断，未采用部分 gzip。
  sherpa-ncnn、ufbx、saba 的完整官方归档经解压和逐文件摘要核对后，使用原有 CMake
  提取流程导入缓存。llama.cpp 的 curl/Schannel 与 Python/OpenSSL 均出现不完整传输；
  改从官方 Git 取得相同固定提交 `885c5bbe8e04dc78db25beb911a2715312ad7b54` 的树对象，
  缓存的 3419 个文件均匹配 Git blob 哈希，再制作本地解压包并逐文件核对 CMake 提取结果。
  本地包不宣称与官方 gzip 字节相同；生成下载脚本仅临时使用包摘要门禁，随后恢复原字节和 mtime。
  恢复缓存未另改项目 CMake、固定源版本、TLS 校验或产品行为，完整证据保存在本轮 `work/` 记录。
  AGP 重试会重建下载 stamp，导致重新请求归档；最终构建改用本机临时 Gradle init
  接线，向 CMake 标准 `FETCHCONTENT_SOURCE_DIR_*` 入口提供这四份已验证目录。
  构建前核对全部文件及归档链接目标（sherpa-ncnn 513、ufbx 3157、llama.cpp 3419、saba 796），
  不设置全局 disconnected、不使用未验证目录，恢复缓存时未改写仓库构建配置或默认联网路线。
  这属于本次构建的显式缓存条件，不等于已验证无缓存环境的 native 联网构建。

本轮已取得 Python 全集 540 项（9 项条件跳过，包含工具链及 Shower 构建入口回归）、
Node 308 项通过（16 项条件跳过）、办公 287 项、
Flutter 平台协议 45 项、Rust workspace test/Clippy、WebChat 类型检查与构建、MCP 本机握手测试、
Windows Debug 构建及架构门禁通过的证据。跳过、构建和真实运行各自独立。
Android 首轮曾有既有测试/资源错误，升级后又遇到 Maven Central ICU4J TLS 握手失败；
已从官方源取回并核对摘要。最终主应用 5035 项测试零失败、零错误、14 项条件跳过，
包含共享设置图标后的尺寸断言修正；新增测试代码的定向 Lint 检查也通过。
续接新增 API26/27/35 的浅深色主题资源回归后，发现 Robolectric 4.18 的旧 API
`_FileAsset.close` 未实现，读取不压缩的 Manifest 时先于断言失败。测试专用 runner
只将 Manifest 重压缩为 DEFLATED，核对字节、目录、大小与 CRC，其他资源保留原始压缩流；
不改生产资源策略、不跳过旧系统、不降低颜色、导航栏与版本限定断言；三个 SDK 的回归均通过。

续接矩阵的库回归为阅读器 2876 项（1 项跳过）、Nightmare 1724 项及全屏专项 1 项（7 项跳过）、
终端 92 项（2 项跳过）、buildSrc 37 项，均为零失败、零错误。
十三个 Android 模块的完整 `lintDebug` 已完成，零错误；主应用汇总为 2437 个警告、57 个提示，
XML 另含 1 条 baseline 应用说明，原 baseline 过滤 700 个警告和 2 个提示，未扩大 baseline。
主应用报告包含依赖库，不能与各库报告相加；其中 `UnusedResources` 1482 条（1402 条来自阅读器）、
`UseKtx` 350 条、`PluralsCandidate` 145 条。资源的动态访问及固定上游资产需逐项确认，
本轮不凭静态建议批量删除。
Android 库的条件跳过包含真实模型/照片夹具、Unix FileProvider、未配置 WSL 的真实 PTY/Bash，
以及不适用于当前 reader 变体的测试；不计为通过。JDK 27 下 Gson 的 final-field 反射和
DataStore/protobuf 的 `Unsafe` 兼容性警告仍可见，不以测试 JVM 参数隐藏。
固定上游阅读器逐字节审计仍因 `assets/web/vue/index.html` 的既有安全更新不一致而失败；
该文件相对本轮基线未变，不回退已交付的安全更新。最终改为单独核验当前源码资产、组件与实包一致性，
两项审计目的不同，不将后者记为固定上游审计通过。

清理采用精确普通文件清单：移除旧 Clone APK 和已结束的 pytest 缓存文件，共
`682431385` 字节；保留最终 Debug 产物位置、固定输入、模型和历史恢复记录。
续接另按精确普通文件清单移除本次生成的六份不完整下载，共 `86875822` 字节；
删除前逐份确认 gzip 提前结束、绝对路径和下载进程已停止，删除后确认路径不存在。
保留完整固定版本归档、源码验证报告、构建日志和恢复脚本。
608 份文档结构检查及现有 Lint baseline 路径规范检查通过，未扩大 baseline。

### 最终本地验收（2026-11-15）

串行 `:app:assembleDebug --no-daemon --console=plain` 在上述显式源码缓存条件下通过，
耗时 8 分 58 秒；构建后四份固定源码目录的全部文件与链接目标再次核验通过。
未设置隐藏 JDK、CMake 或第三方源码警告的参数；既有第三方弃用及未使用参数警告仍可见。

标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `683740878` 字节，
SHA-256 为 `3c93ee87cee13507af6b907ec4087aebeb0a861f37855f4c7f3c9ab0d599caf9`。
应用身份 `com.kiyori`、版本 `0.1.0 / 1`、ABI `arm64-v8a`、min SDK 26、target SDK 36 保持不变。

| 实包核验 | 本轮结果 | 证据边界 |
| --- | --- | --- |
| 通用 Android APK | 固定证书指纹、签名 v2、ZIP/80 个 ELF 的 16KB 页对齐、C++ 闭包及 native/runtime 打包检查通过 | 不代表设备可启动或性能通过 |
| Nightmare | 固定原版制品、实际类定义、隔离组件与重链接 JNI 核验通过 | 核心引擎仍为固定输入；未执行生成 |
| 当前阅读器 | 104 个资产字节一致，29 个组件、54 个所需类定义及文件页非导出/主进程接线通过 | 不替代上述固定上游审计；未实机阅读 |
| Shower | 本轮 Release、源码 JAR 与宿主随包字节一致，包名/版本/SDK 与四个 IPC 类定义通过 | shell 权限、反射与显示功能待设备验收 |

四类实包报告位于 `work/maintenance-resume-{apk-audit,nightmare-apk,reader-apk,shower-apk}.json`。
Shower 负载为 `1273440` 字节，SHA-256 为
`ebd38eabfcf47747f2897ad1ddc1371b615e4dbf27b10c965c898be3aac0242b`。
未安装 APK、操作模拟器或设备、启用远端 Actions 或部署服务；本专项现场状态继续为 `verification_pending`。

## 第六轮：图片处理全工具完善与交付

2026-10-28，沿用 `main@94b110aa3` 上第五轮未提交实现；用户授权本轮完善后全部提交推送。
图片生成、拼接、缩小、放大均纳入检查，保留稳定入口、模型、作品与用户分组配置。

1. 核对第五轮代码与真实构建结果，修复尚未验收的依赖打包；不以旧测试记录代替最终产物。
2. 拼接／缩小／放大统一提前校验全部输入与输出，补充按各原图百分比批量缩放、明确错误和结果摘要。
3. 完善处理进度、结果可达性、透明预览、模型筛选和下载状态；关闭、取消与文件选择器返回保持会话一致。
4. 检查图片生成的创作、模型、作品和设置子页，补齐无效参数反馈、导出与窄屏交互。
5. 增加针对真实边界和错误路径的回归，审阅生产页面离线截图；串行构建 Debug 并核验 APK，
   审计精确文件清单后提交、检查候选树与克隆、推送并核对远端 main。

风险和回滚：大图内存、原生推理与驱动依然需要设备验收；保持固定运行时、模型校验与显式后端，
不增加自动回退。不操作设备，不修改无关历史架构漂移；回滚使用独立修复或 revert 提交，保留用户数据。
本轮实现与定向验证已具备，最终 APK 构建和交付核验进行中：

- 102 项 JVM 回归通过（16 suites，0 failures／errors／skipped）；包括真实 Bitmap、
  批量预检与旧结果保留、Range／断点／摘要、偏好迁移、生成模型契约及生产页面交互。
- 最后调整错误反馈、模型选择卡片和截图采样后，7 项页面／会话回归再次通过。
- 32 项 `:buildSrc:test` 通过；143 项 Python 回归通过，覆盖架构检查夹具、PR 范围和实包审计。
  首次 Python 运行因缺失依赖的明确拒绝从 KeyError 改为 ValueError 而有 1 处夹具错误，
  已改为断言准确错误消息，保留缺失依赖必须拒绝的要求，重跑通过。
- 首轮 101 项 JVM 中 1 项失败：窄屏大字体的模型说明遮住首屏导图入口；移动导图区域后复测通过。
  离线截图覆盖三工作台及图片生成四页、作品导出操作，320／360／800 宽度和 1–1.5 字体缩放；
  已检查实际布局和交互边界，不能据此认定设备触摸、动态主题、读屏或 GPU 推理通过。
- 文档检查 593 文件、0 问题；正式开发准备与 `git diff --check` 通过。
- 完整架构检查仍为 53 项历史问题；对比第五轮报告，消除行号变化后集合完全一致，0 新增。
  本轮新增包没有导入越界，不修改无关语音边界、既有日志／路径及壳快照漂移。
- 首次完整 Debug 构建在两项 native 打包门禁失败：AGP 会自动解压 `.gz` assets 并去掉后缀，
  使宿主与隔离引擎的 MNN／C++／OpenMP 依赖再次重名。合并清单中的 `.so` 名称与 `.gz`
  源路径及实际 APK 共同定位根因；改用 `.gzip` 数据后缀，同步 worker、审计与测试，
  不放宽打包规则。修正后 27 项运行时／迁移、32 项构建逻辑及 143 项 Python 回归通过。
- 完整实包审计原先把独立 CLI 误归入宿主 JNI 符号组；改为先验证完整私有组及其 APK 摘要，
  再独立验证宿主，完整入口拒绝缺少私有组的包。负向回归确认两组不能互相借用符号、
  私有校验失败不被隐藏，155 项 Python 回归通过；未关闭任何 C++、对齐或权重检查。

当前没有新增阻塞。真机方向、图片质量、NCNN／MNN／GPU 驱动、相册／SAF／分享与后台取消、
温度和性能保持 `verification_pending`；本轮不安装 APK，不运行设备，不启用远端 Actions。

最终 Debug 产物（2026-10-28）：

- `build/android/app/outputs/apk/debug/app-debug.apk`，原生 Android，`com.kiyori / 0.1.0 / 1`。
- 716031859 bytes；SHA-256 `c0aeea908a7bf793532808c4e8773e65ca28b78993811c9f1550e0da89485537`。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 通过，两项 native 包装门禁与唯一 launcher 通过。
- `tools/cross_platform/audit_android.py` 通过：既有证书锚点匹配、签名 v2、ZIP／ELF 16 KB、
  宿主 C++ 唯一与符号闭合、JNI／DEX、Harem 资产及两个辅助 APK 核验。
- `tools/realsr_runtime/audit_apk.py` 通过：30 个模型预设，未打包权重，13 个隔离 ELF，
  10 份压缩依赖保持 `.gzip`，摘要及独立 C++ 符号闭合通过。APK 摘要与完整审计一致。
- 报告在忽略的 `build/image-processing-delivery-apk-audit.json` 与
  `build/image-processing-delivery-realsr-audit.json`，不纳入 Git。

提交允许清单为 70 个源码、资源、测试、构建／CI 和文档文件；包含第五轮全部未提交工作，
已排除权重、APK、缓存、私有配置、日记、链接和子模块变更。
候选树卫生检查覆盖 70 文件，Markdown 链接与本地化结构检查均为 0 错误、0 警告。
新鲜克隆、提交和推送使用最终定稿提交执行，具体 SHA、远端 main 与命令结果由交付报告及 Git 记录核对。

## 第五轮：图片处理工作台

2026-10-28，基线 `main@94b110aa3cd1ea61943edd6f9dac1ac78258d67e`，工作区干净。
用户授权实现、验证、全部提交推送 main；不操作设备、不发布。后续确认将压缩／超分入口
分别命名为“图片缩小／图片放大”，两者支持直接修改像素；缩小保留文件压缩，放大提供 AI 模型。

计划、边界与验收：

1. 在文本处理与 AI 助手间加入图片处理组；生成入口改名，保留 Anima 稳定 ID、模型及作品。
   旧系统顺序补插分组，保留用户自定义归属、颜色、常用与抽屉快捷。
2. 拼接支持横纵方向、顺序、比例对齐、边距、间距和底色；缩小支持原始尺寸读取、锁定比例、
   像素编辑、品质和 JPEG／PNG／WebP；放大支持直接像素和按需下载模型的 AI 两种方式。
3. 参考 `tumuyan/RealSR-NCNN-Android@0eb16763761e46f55c6223439ca1ad20216bc4ab` 的 CLI、
   模型选择、倍率、降噪、分块、后端、TTA、预览及导出。Material 视觉复用 Kiyori 主题，
   原项目不成为磁盘运行依赖。30 个模型预设全部按需下载，不打包权重。
4. 新处理会话由路由 ViewModel 持有；原图仅导入副本，冻结任务参数，取消等待真实退出；
   输出先预览，失败保留上次结果；MediaStore 事务保存、SAF 另存与临时授权分享分别处理。
5. 定向测试覆盖几何与资源边界、迁移、模型清单、分段下载、校验与 CLI 参数；验证构建任务、
   文档和正式准备，串行构建 Debug APK，核验实际模型排除、ELF、身份与哈希后提交推送。

风险与恢复：大图受总像素、单边、堆内存和存储限制；Vulkan／OpenCL 设备支持独立验收。
新增固定运行时只提取白名单；模型元数据固定 ZIP 数据段、长度和 SHA-256，禁止静默切换后端。
回滚点为起点提交；不删除生成模型、作品或用户原图。设备视觉、方向、图片质量、模型推理、
SAF／相册、生命周期与性能保留 `verification_pending`。

AI 缩小调查：作者官方 [CAR](https://github.com/sunwj/CAR) 提供学习式 2×／4× 缩小，
但当前实现依赖 PyTorch、NVIDIA CUDA 和自定义采样算子，未核验 Android 兼容模型。
本轮不把普通插值或 de-nearest 标成 AI 缩小，也不放置无实现入口；待取得可核验端侧制品后另行接入。

本轮验证（2026-10-28）：

- 定向 `:app:testDebugUnitTest`：53 项通过，覆盖真实 Bitmap 拼接、缩放、透明度、
  原图保留、几何、模型 Range／断点／SHA-256、argv、分组迁移、偏好与路由。
- `:buildSrc:test`：32 项通过，含新运行时白名单、模型排除、依赖隔离与损坏归档拒绝。
- Python 的架构检查器夹具、布局、PR 路由及超分 APK 审计测试：148 项通过。
- 三工作台 320／360／800 宽度、最高 1.5 字体缩放共 9 张离线截图，实际生产布局测量和
  交互区域边界通过；截图已审阅。这不替代设备 Material 主题、读屏和触摸验收。
- 官方固定包 58 个模型文件的压缩偏移、长度与解压 SHA-256 全部核对；
  `Real-ESRGANv3-anime x2` 的权重与参数另经真实 HTTPS 206 Range 下载及哈希验证。
- 正式准备、`git diff --check` 与文档结构检查通过；最终 Debug APK 构建及制品审计进行中。

全仓架构检查的历史规则／快照有漂移，已用起点源码作独立对照；本轮新增包按独立 owner 接线，
同步审阅新日志与路径消费者，不禁用规则。最终对照结论与 APK／Git 证据在收尾回填。
现场图片质量、设备推理、GPU 后端、SAF／相册、分享和生命周期保持 `verification_pending`。

架构对照说明：完整检查仍有 53 项失败，不能标为通过；新增图片处理包的导入检查没有越界。
日志快照额外消费者 `AnimaDiagnostics`、`AnimaDiagnosticsPanel`，路径快照额外消费者
`AnimaWorkspacePanels`，以及 SharedPreferences 差异所在源码，均与起点字节一致；
App Shell 的冻结哈希在起点已不匹配。本轮只同步经审阅的新消费者和路径哈希，
保留全仓语音边界、既有诊断／工作台快照等历史问题，不扩展本轮功能范围。

## 第四轮：圆角、标题、返回与默认角色

2026-10-20，基线 `main@6f3e91764ded735a5a4fc1c51536f4a2874eecc1`，工作区干净。
授权包含本地实现、测试、Debug 构建、提交与推送；不安装、不发布、不操作账号或设备。

1. 修复 DSL 选项芯片的直角默认与类型缺失，使搜索页和配置页使用统一圆角。
2. 顶栏消费工具目录的同一展示名，复核数据库抽屉、网页导出子流程与返回保护。
3. 权限页将系统应用筛选放回搜索右侧，压缩外间距，保留单行与大字体自然增高。
4. 重写中英文语音默认设定；只迁移默认角色中精确匹配旧内置文本的字段，保护自定义内容。
5. 定向行为回归、文档检查、串行完整 Debug APK 与产物审计，精确清单提交后验证克隆和远端 main。

保持原路由、状态 owner、角色 ID 和偏好键不变；回滚点为基线提交。
设备视觉、Back 手势与角色升级现场保持 `verification_pending`，不以离线测试替代。

### 第四轮实现与本地回归

- OpenAI 搜索的查询、来源筛选和服务配置中的字段、选项与按钮统一使用 12dp 圆角；
  修复 DSL 芯片原生渲染忽略 `shape`、输入框未透传 `shape` 的根因，并同步生成器和类型绑定。
- 原生工具页顶栏从工具目录读取展示名，数据库抽屉标题同步为“数据库工具”。
  数据库抽屉底部动作可换行，运行中不能清空查询；顶栏与系统返回先关闭单元格、确认框或抽屉。
- 网页打包移除重复步骤标题，目录仍在扫描或失败时禁止导出；返回先处理当前弹窗/选择层，
  导出中的取消确认及等待任务结束仍复用原任务 owner。
- 权限搜索与“系统应用”同行，上下外间距缩为 4dp；复选区域只有一个点击及读屏目标。
- 中英文默认语音设定改为可靠、友善、诚实的 AI 助手。已存在的默认角色只在字段精确匹配
  两份旧内置文本时更新；自定义内容、显式空值、其他角色及模型绑定不变。

2026-10-20 定向 JVM 回归为 32 个 suite、123 项测试，全部通过，无跳过。
首次组合运行发现原焦点测试宿主缺少稳定窗口帧；补齐窗口焦点、帧时钟及 native graphics 后
保留原断言重跑，验证权限栏在 280dp、1/2 倍字体下仍保留编辑宽度、右侧筛选和完整文字。
角色迁移覆盖中英文原文、重复执行、CRLF、自定义及空值保护。

Node 生产宿主/表单/工作台回归 23 项全部通过；生成器回归 2 项全部通过，
插件 TypeScript 编译与类型合同检查通过。文档检查为 583 文件、0 问题。
以上为静态、离线行为及 Compose 测量/绘制证据，设备视觉、真实 QuickJS 与覆盖升级仍待验证。

完整 `:app:assembleDebug --no-daemon --console=plain` 成功，包含单一启动器、脚本代理与播放器打包检查。
实际 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，603465069 字节，
SHA-256 为 `5eebb1362a4f6312a49f8d0ec230b69d247356db9c1cfd42fced5dc857cd623d`。
产物审计确认 `com.kiyori`、`0.1.0/1`、`arm64-v8a`、native 模式，
签名锚点一致，16KB ELF/ZIP 对齐、C++ 闭包与 JNI/Dex 合同通过；`deviceVerified=false`。
APK 内 OpenAI 搜索包的 5 份 JavaScript 与本轮 `dist` 逐字节一致。
正式准备检查通过；提交前允许清单为 32 个代码、测试、资源和文档文件，不含产物或临时记录。

## 第三轮：逐项深度完善与 OpenAI 搜索

2026-10-20，基线 `main@61006764398c68499ba4d44c36d3c05a9f24d353`，工作区干净。
本轮授权包含代码与文档完善、指定搜索服务实测、全部完成后提交推送；不发布或安装。

计划与验收：

1. 沿原目录逐项检查 26 个随仓入口及其子页面，重点检查操作可达性、窄屏、大字体、
   加载/失败/空状态、取消与异步覆盖。共享组件保持 Material 语义、原 owner 和稳定 ID。
2. 将联网搜索统一命名为 OpenAI 搜索，重做查询、参数、结果、来源、历史和配置说明；
   保持搜索密钥由宿主持有，单次参数不得扩大已保存的域名或位置授权。
3. 服务商按身份消除旧默认与新预设的重复；权限页使用统一单行紧凑输入。
4. 按检查到的根因完善各工具与子页，不升级依赖、不重建领域状态，不加入静默回退。
5. 定向行为测试、文档检查、真实搜索请求、串行 Debug APK 构建和实际产物检查；
   审计精确清单后提交推送 main，核对远端 ref。基线是可恢复回滚点。

验收边界：离线与网络证据分别记录；未执行的设备视觉、账号、权限、音视频和自动化现场
保留 `verification_pending`。测试凭据只用于授权请求，不进入代码、日志、日记或提交。

### 26 个入口逐项复核与本轮结果

下表只记录本轮实际检查和改动，不表示所有真实账号、设备或远端路径已经验收。
未发现需重建的问题沿用前两轮实现；不为了产生差异改写成熟业务或删除仍有用途的工具。
共享 `ToolboxSection` 增加读屏标题语义，语音配置卡、选择器及插件卡片向同一 Material 分区收敛。

| 工具 | 本轮检查与结果 |
| --- | --- |
| 文档 | 复核库、搜索、窗口恢复入口，沿用原文档 owner 和现有工作台；不建立第二套文档 UI |
| 音乐 | 备份导入预览改为有界懒加载，长列表仍可完整访问；导入操作换行适配窄屏 |
| 哔哩哔哩 | 首页、影视、媒体库、搜索及番剧页分页先要求用户滚动，防止首屏页脚触发连续请求；保留手动加载 |
| 番剧 | 列表与评论续页加入滚动门槛、显式加载按钮；空/去重后的短页仍可继续；大字体页脚自然增高 |
| 音视频处理 | 复核 FFmpeg 执行、模板、输出与原取消 owner，沿用现有实现；编码器现场待验证 |
| 文本转语音 | 统一显示名，取消等待实际任务退出再导航；导出/配置保存期间保护返回，输入页适配键盘 |
| 语音转文字 | 共享工具箱配置分区和统一选择器；导出/保存期间保护设置入口及系统返回，适配键盘 |
| 记忆库 | 搜索模拟支持多行问题，空内容不能执行，运行中冻结问题，避免结果与输入错配 |
| 模型服务商 | 选择器按官网源身份去重；旧默认与新预设只显示一个 DeepSeek，保留自定义栏目与持久化选择 |
| 手机自动化 | 复核任务、取消、配置互斥与返回链，保留已验证的原任务 owner；设备执行待验证 |
| 工具测试 | 多词筛选名称/ID/说明、结果计数和清空；明确批量测试仍使用原完整范围，多行参数和键盘适配 |
| 命令终端 | 复核工具箱路由与原终端会话入口，不修改子模块或创建平行会话 |
| 界面调试 | 复核原服务/悬浮窗状态和返回恢复，未改变设备权限与服务 owner |
| 日志控制台 | 紧凑搜索；Android 生命周期低于 STARTED 停止刷新，避免留在后台继续读取日志 |
| 性能诊断 | 新增发送流量趋势，与其他指标共用有界采样、暂停断点及清空；指标选择可换行 |
| 数据库工具 | 初始查询读取实际 sqlite_master，移除假设 chats 表的快捷项；增加表名筛选和加载失败重试 |
| 网页打包 | 复核入口、目录扫描、导出取消和原页面 owner，保留前两轮的非破坏性导出实现 |
| 应用权限管理 | 顶部改为统一单行紧凑字段，搜索 IME 释放焦点；系统应用选项独立成行，避免挤压 |
| 幻象进程限制 | 复核原串行读取、确认和部分失败反馈，不改变实际系统操作边界 |
| OpenAI 搜索 | 查询/高级参数、回答/来源、会话历史、执行详情与服务配置重做；原宿主设置按五类分组 |
| 对话上下文 | 配置卡统一 12dp 形状、描边、低层级容器与内边距，保留原插入规则 |
| QQ 机器人 | 复核数值校验、保存/刷新失败和互斥，现有行为回归通过；不连接账号 |
| 世界书 | 条目卡统一形状、描边和零阴影；复核优先级 0、深度校验、导入/删除及保存锁 |
| SSH 连接 | tmux 预览行数必须为 1–5000 整数，在远程命令前验证，避免静默取整和先改后错 |
| 连接电脑 | 复核配置、导入、显式连接测试与错误提示，保留现有连接 owner；未连接电脑 |
| 连接 Kiyori | 复核初始检查、保存/连接互斥及原配置，现有回归通过；未连接远端实例 |

### 指定搜索服务 HTTP 实测

2026-10-20 使用用户指定地址和精确模型 `gpt-6.1-sol`，对 `/v1/responses` 发出一次公开问题请求，
设置 `store=false`、`stream=false`、`web_search`、中等上下文、required tool choice，
只允许 `developers.openai.com`，请求 action sources。临时进程内使用凭据，无磁盘保存。

结果为 HTTP 200、`completed`、返回模型一致；耗时 41.78 秒，1 个搜索动作、12 个 action sources、
1 个 URL citation，来源 host 均属于指定官方域名。用量 input 8604、output 123、total 8727 token。
这是外部 HTTP/搜索证据，不代表 APK 内宿主、配置持久化或设备 UI 链路通过。
参数参照 [OpenAI 官方 web search 文档](https://developers.openai.com/api/docs/guides/tools-web-search)。

### 本轮验收记录

插件 TypeScript 已编译，随仓 `dist` 与源码一起交付；Node 生产桥/表单/工作台测试 23 项全部通过。
新增大字体回归首次发现番剧加载页脚固定 48dp 裁切，已改为最小高度，保留回归并重跑。
最终定向 JVM 报告为 37 个 suite、174 个测试、170 通过、4 跳过、0 失败/错误。
四项跳过为 B站 browse/comments/library 真实服务测试，未提供对应现场授权配置，不能计为通过。
包含真实 Compose 番剧窄屏/两倍字体/浅深色渲染、大字体手动分页、服务商持久化、
工具箱状态、环境变量及紧凑字段行为测试；离线渲染不能替代设备验收。

执行入口：

```powershell
node --test tools/compose_dsl/module_resolution.test.mjs tools/compose_dsl/toolbox_plugin_forms.test.mjs tools/compose_dsl/toolbox_workbenches.test.mjs
.\gradlew.bat :app:testDebugUnitTest --tests 'com.kiyori.feature.toolbox.*' --tests 'com.kiyori.feature.token.*' --tests 'com.kiyori.feature.extensions.PackageEnvironmentVariablesPolicyTest' --tests 'com.kiyori.ui.components.KiyoriCompactTextFieldTest' --tests 'com.kiyori.platform.bilibili.*' --tests 'com.kiyori.feature.anime.AnimeScreenTest.shortSubjectListsDoNotAutoDrainPagesAndOfferManualPaginationAtLargeFont' --tests 'com.kiyori.feature.anime.AnimeScreenTest.renderRealPagesAtNarrowLargeTextAndLightDark' --no-daemon --console=plain
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --write-catalogs --base 61006764398c68499ba4d44c36d3c05a9f24d353
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B tools/cross_platform/audit_android.py build/android/app/outputs/apk/debug/app-debug.apk --expected-certificate-sha256 d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e --report work/toolbox-third-apk-audit.json
```

JVM 与 Debug 构建串行完成，均为 BUILD SUCCESSFUL；正式准备检查通过，文档 583 文件零问题。
Debug APK 601109241 bytes，`com.kiyori`、`0.1.0 (1)`、`arm64-v8a`、native mode。
SHA-256：`ec17b9b189e1cb29efede7fe54a12c2de018d31cfa2002a421b4dfc327c2aa34`。
实际 APK 的签名、16 KB 对齐、71 个原生库、JNI、DEX mode、两个辅助 APK 均通过审计；
四个修改插件的包内编译文件逐字节比对源码树 dist 一致，排除只改源码却交付旧插件。
详细日志和产物留在忽略的 `work/` 与 `build/`，不提交。终端子模块 gitlink 保持不变。

用户指南、搜索架构、工具箱工作台合同与 CONTEXT 名称同步，README 无需修改。
交付范围为本轮精确变更清单；候选提交形成后执行 fresh-clone 检查并核对远端 main，
实际提交及 ref 记录在 Git 和收尾日记。未安装 APK、未操作设备、未发布；设备现场保持 `verification_pending`。

## 现场修复：联网搜索模块加载与失败恢复

2026-10-20，基线 `main@7557bf45f245e516e7f828365defcaaf97695e4a`，本轮起点工作区干净。
用户提供设备截图与应用日志，授权修复并继续优化；沿用连续任务的提交推送授权。
不安装 APK、不操作设备、不触发真实搜索/兼容探测，也不提交或外发原始日志。

日志当前时段三次出现 `Cannot resolve module "./configuration.ui"`，
实际插件包含 `configuration.ui.js`；宿主错误地将 `.ui` 视作完整扩展名。
上轮 Node 测试借用 Node 模块解析，未覆盖 Android 候选规则，是本次漏测边界。
回归先重现带点模块及真实搜索页面两项失败，再修正通用解析器，保留显式 JS/JSON 精确解析与错误传播。

计划与实现：

1. 修正宿主模块候选规则，用生产执行/Compose 桥脚本验证真实 dist，不通过改写 import 绕过根因。
2. 核对根节点生命周期；合页配置初始化委派同一函数，成功幂等、失败允许显式重试，
   同步锁阻止重复初始化及搜索中的迟到切页。配置值改为上下排版，适应窄屏与长地址。
3. 页面错误改为紧凑说明、折叠完整诊断、独立滚动与常驻操作；显示/复制采用现有公共凭据脱敏。
4. 补生产宿主脚本回归、Robolectric 小屏/大字体/复制/重试验证，接入现有 CI 与路径分类。
5. 定向检查、完整 Debug APK 审计、候选树审计后提交推送 main；回滚可 revert 本轮提交。

### 现场修复验证

2026-10-20，生产宿主 JS 在 Node VM 中的回归 8/8 通过，覆盖带点模块、缓存身份、
明确扩展名、语法/执行错误传播，以及真实搜索 dist 的页面、生命周期、失败重试和迟到动作。
这没有运行 Android QuickJS 原生引擎。Node 组合共 102 项，100 通过、0 失败、2 项真实 SSH 环境跳过。
搜索插件 TypeScript 编译及源/制品同步通过；CI 路径分类回归 22/22 通过。

定向 JVM 9 suites / 41 tests / 0 failures / 0 errors / 0 skipped。
错误页在 Robolectric 的 280×400、2 倍字体宿主中验证操作区域、折叠/展开滚动、
完整脱敏复制的剪贴板接口回执、重试和换错后折叠；不等同于真机剪贴板或触摸验收。
测试宿主沿用可控帧时钟与实际 draw，避免只测量导致 Lazy 语义尚未生成。

```powershell
node --test tools/compose_dsl/module_resolution.test.mjs tools/compose_dsl/toolbox_workbenches.test.mjs tools/compose_dsl/toolbox_plugin_forms.test.mjs tools/example_packages/office_console.test.mjs tools/example_packages/windows_control.test.mjs tools/example_packages/linux_ssh.test.mjs tools/example_packages/remote_kiyori.test.mjs
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_pr_check
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:testDebugUnitTest --tests 'com.kiyori.ui.common.composedsl.*' --tests 'com.kiyori.runtime.tools.javascript.*' --no-daemon --console=plain
```

完整架构检查仍为基线 41 条，规范化 Kotlin 行号后新增 0、移除 0；没有放宽规则。
正式开发准备通过，文档检查 583 文件/0问题。
设备复测、真实服务仍为 `verification_pending`。
日志另有本地服务拒绝连接及一次主线程停顿采样，不能证明与本次模块解析同因，未新增网络兜底。

### 现场修复 APK 与交付边界

串行 `:app:assembleDebug --no-daemon --console=plain` 成功，产物为
`build/android/app/outputs/apk/debug/app-debug.apk`，603453905 bytes，
SHA-256：`a56b3f0ce3dc3686678b4e787ca01717de10f995ccb5ae837ac493cff9b3c839`。
应用保持 `com.kiyori`、`0.1.0` / `1`、`arm64-v8a`；单启动入口、播放器和脚本代理打包验证通过。
APK 审计确认 v2 签名及既定证书、71 个 native 库、16 KB ELF/ZIP 对齐与 JNI 合同；
14 个随包 ToolPkg 的 128 个 JavaScript 文件与当前仓库逐字节一致，包含搜索查询/配置模块。

本轮交付清单为 21 个源码、测试、CI 和文档文件；原始日志、截图、构建产物、真实配置、
`work/` 记录与子模块不在提交范围。最终候选须执行卫生、本地化、链接及新鲜克隆检查，
提交推送后核对本地与远端 `main`。没有安装、覆盖升级、运行真实服务或发布附件。

## 第二轮任务：全插件与面向用户的工作台

2026-10-20，基线 `main@d4565b65ad7023d9bd4cd007ca2479a246759fc5`，工作区干净。
用户授权全面重组工具入口、扩展功能及提交推送；不安装、不部署、不改变真实账号或系统状态。

本轮计划：

1. 依据原生 registry、所有随仓 ToolPkg 的 main 注册和子路由建立全入口清单，覆盖未分组。
2. 清理重复的办公文档、默认助手、命令执行器目录入口；保留可消费的能力和兼容路由。
   AutoGLM 组合任务与配置；搜索变为有实际结果及引用的工作台。
3. 多平台模型控制台、日志控制台、性能趋势、数据库浏览与网页打包形成完整用户流程。
4. 完善插件表单、保存/异步/错误边界，共用紧凑 Material 组件，保留系统字体与触摸语义。
5. 逐项审阅、定向行为测试、文档与 Debug APK 验证，审计后提交推送 main。

复用现有 owner、主题和工具链，不升级依赖、不新增静默回退；不删除用户文档、插件配置或历史。
回滚点为上述基线，代码可由后续 revert 回退。现场交互与业务服务维持 `verification_pending`。

### 第二轮逐入口与子页覆盖

目录数量由 `ScreenRouteRegistry.toolboxEntries` 与所有随仓插件的真实 main 注册函数交叉验证：
16 个原生 TOOLBOX 路由、文档/音乐/记忆库 3 个宿主入口、7 个动态插件入口，共 26 个。
下表覆盖当前随仓全启用结果；未知第三方插件由局部紧凑 DSL 主题覆盖，不能宣称审查了尚未提供的源码。
“复核”表示保留成熟实现并检查本轮影响，不等于本轮重写，也不代替现场验收。

| 入口 | 主要子页、状态与本轮结果 |
| --- | --- |
| 文档 | 复核库/搜索/窗口/阅读/内部设置；办公插件从现有交接动作进入，导航层只投影已启用且 owner 匹配的 DSL route，不新增目录入口或文档 owner |
| 音乐 | 复核本地/搜索/歌单/队列/歌词/详情/下载/音源/设置；沿用上一轮紧凑表单，不改变 PlayerSession |
| 哔哩哔哩 | 复核推荐/热门/番剧/影视/我的及搜索/详情/评论/资源/账号子页的可见性与原播放器委派 |
| 番剧 | 复核索引/时间表/追番/规则/我的、详情/下载/同步/设置的独立返回与原 repo owner |
| 音视频处理 | 新增转换、压缩、截取、音频、GIF 表单；先生成再执行，禁止覆盖输出；沿用真实 OpenH264 能力，高级命令/模板/帮助与完整结果保留 |
| 文本转语音 | 复核配置/导入/合成/试听/导出，保留原 TTS owner、输入缩放及取消链；本轮不触发真实语音服务 |
| 语音转文字 | 复核录音/文件/正文/保存/配置互通和后台取消；保留上一轮实现及共享 profile |
| 记忆库 | 复核图谱/列表/关系/文件夹/文档/日记/搜索/批量操作与设置；保留原保存互斥及数据 owner |
| 模型服务商 | 九平台快捷切换，栏目/设置/刷新/外部打开；自定义配置独立保存，切换不覆盖，单 snapshot 投影，旧网页回调与返回栈隔离 |
| 手机自动化 | 原 AutoGLM 任务/配置合页，执行/取消锁配置，保存锁任务与返回；任务页保留取消确认，旧配置常用/颜色/排序幂等迁移 |
| 工具测试 | 复核参数/单项/批量/停止/结果；保留原执行 owner 与上一轮完整输出 |
| 命令终端 | 复核运行/环境设置及旧配置路由；保留真实终端入口，不改 terminal 子模块 |
| 界面调试 | 复核启动/停止/权限返回/控件详情；沿用服务状态与前台恢复刷新 |
| 日志控制台 | 应用/扩展来源、模块/级别/多词搜索、完整记录、2 秒可选刷新、开关/导出/清理；原单队列快照，常见凭据在显示/导出脱敏 |
| 性能诊断 | 原采样 owner 上增加 CPU/PSS/接收流量趋势、120 样本、区间统计、CSV、清趋势、设备内存余量；暂停/后台恢复以断点分隔 |
| 数据库工具 | 表清单/schema、会话历史、写语句确认、分页、全文单元格、CSV及可访问列表；累计 5000 行/400万字符上限，超量失败保留已有结果，不截断伪装成功 |
| 网页打包 | 三阶段紧凑表单、扫描/参数/导出/返回取消与隐藏清理；临时副本保留原入口名再生成 index.html，调度前取消也释放 busy |
| 应用权限管理 | 复核搜索/系统应用/详情/权限清单及取消；保留上一轮明确错误与详情加载保护 |
| 幻象进程限制 | 复核状态/确认/刷新/帮助/操作记录；沿用真实读值、串行及首步失败停止，不执行系统修改 |
| 联网搜索 | 主动查询、范围/域名、结果回答/来源链接、分段选取、服务设置；无打开即联网，双击互斥、取消代际、长回答完整分段、结构化错误 |
| 对话上下文 | 原时间/天气/通知/记忆开关统一紧凑层级；去掉整容器低透明度，记忆数拒绝小数及非法整数 |
| QQ 机器人 | 连接/监听/自动回复/状态表单紧凑统一；刷新/保存/服务共用锁，参数错误进入可见边界，状态刷新失败不显示保存成功 |
| 世界书 | 列表/筛选/编辑/创建/导入/删除统一密度；读取/保存/导入/切换互斥，优先级 0 保留，整数校验，删除先确认且不能重复提交 |
| SSH 连接 | 连接参数/状态/会话子页统一局部字号与边距；沿用原端点校验、互斥和会话 owner |
| 连接电脑 | 连接/授权/状态/高级参数统一密度；保留原校验、发现与 Windows Agent 协议 |
| 连接 Kiyori | 连接/保存/初次状态检查统一密度；初次检查与保存共用同步锁，错误释放 checking，禁止迟到状态覆盖 |

额外路径：办公操作页面仍由 `office_suite` 提供，紧凑表单从文档内部可达；默认助手、
命令执行器、旧 AutoGLM 配置三个目录入口退出 TOOLBOX，原稳定路由保留。
保留仍有消费者的执行能力、用户数据和插件配置，不用删除业务能力代替入口整理。

### 第二轮设计与实现依据

- 沿用项目现有 Material 3、语义配色、圆角和状态 owner，不升级依赖或全局缩小字体。
  `ToolboxAwareTextField` 只在工具 DSL 页面启用，保留 selection/composing、password、readOnly、disabled、error 与大字体自然增高。
- 所有随仓 main 都由 Node 测试实际执行注册，验证全启用入口而非只搜索源码字符串；8 包源文件与已跟踪 dist 同步编译。
- 日志新增能力仍委派原 `KiyoriLogger`，UI 使用无状态 `AppLogger` facade；只更新两个实际变更源文件的日志 hash。
  架构继承依赖仅删除失效项并收紧 HTML 引用计数，不新增例外、不放宽门禁。
- 参考官方 [Material 3](https://developer.android.com/develop/ui/compose/designsystems/material3)
  与[自适应布局](https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes)；
  平台地址以各家公开控制台/官方文档为来源。网站登录与页面兼容性仍待实际 WebView 验收。

### 第二轮验证记录

2026-10-20，本轮最终定向 JVM：34 suites / 129 tests / 0 failures / 0 errors / 0 skipped。
范围为 toolbox、token、紧凑输入、Compose DSL、导航、Shell 工具箱和文档交接源码合同。
真实 SQLite 覆盖累计容量、分页失败后保留原结果，配置测试覆盖序列化和 DataStore 事务投影，
不将 JVM 内存 Store 说成 Android 文件原子替换验证。

Node 组合检查 94 tests / 92 pass / 0 fail / 2 skipped；跳过项依赖真实 SSH 环境。
新增搜索/全插件注册、QQ/世界书表单及删除确认、Remote Kiyori 首次检查互斥均有行为测试。
8 个受影响插件 TypeScript 编译与最终 `--noEmit` 检查通过，src/dist 同步。

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:testDebugUnitTest --tests 'com.kiyori.feature.toolbox.*' --tests 'com.kiyori.feature.token.*' --tests 'com.kiyori.ui.components.KiyoriCompactTextFieldTest' --tests 'com.kiyori.ui.common.composedsl.*' --tests 'com.kiyori.app.ai.navigation.*' --tests 'com.kiyori.app.shell.KiyoriToolboxNavigationTest' --tests 'com.kiyori.feature.documents.DocumentWorkbenchSourceContractTest' --no-daemon --console=plain
node --test tools/compose_dsl/toolbox_workbenches.test.mjs tools/compose_dsl/toolbox_plugin_forms.test.mjs tools/example_packages/office_console.test.mjs tools/example_packages/windows_control.test.mjs tools/example_packages/linux_ssh.test.mjs tools/example_packages/remote_kiyori.test.mjs
```

完整架构检查仍为基线的 41 个既有错误，规范化 Kotlin 行号后错误集合完全相同：新增 0、移除 0。
主要涉及既有语音/豆包依赖与过期架构快照；本轮没有扩大白名单或禁用规则。
日志单 owner/facade 的正反架构回归 2 项通过，正式开发准备通过，文档检查 583 文件/0问题。
以上门禁结果分别报告，不把完整架构失败说成全仓检查通过。

完整 Debug APK 的构建和产物核验在下方记录。设备、真实账号/网络、WebView、大字体/读屏、
编解码及自动化仍为 `verification_pending`，没有安装 APK、操作设备或发布附件。

### 第二轮完整 APK 与交付审计

串行 `:app:assembleDebug --no-daemon --console=plain` 成功（2m41s）。
标准产物：`build/android/app/outputs/apk/debug/app-debug.apk`，599391777 字节。
SHA-256：`b78ce403a0ae8ee35796874c00e03c2bf9bb84bba3b13896b2a27c7d22e93634`。

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe tools/cross_platform/audit_android.py build/android/app/outputs/apk/debug/app-debug.apk --expected-certificate-sha256 d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e --report work/toolbox2-apk-audit.json
```

产物核验通过：`com.kiyori`、`0.1.0`/1、native、arm64-v8a、单一 launcher、既定签名证书、
V2 签名、71 个 native 库的 ELF LOAD 与 ZIP 16 KiB 对齐、唯一 C++ runtime/未定义符号闭包、
Search/Runtime JNI、Dex 模式和辅助 APK。`deviceVerified=false`；不据此宣称安装或现场验收通过。
另逐字节比对 APK 内 8 个受影响 ToolPkg 的 62 个 JavaScript 文件，与最终 dist 全部一致，
包含新增联网搜索配置子模块，排除只改源码而遗漏包内更新的情况。

交付清单只包含本轮源码、资源、已跟踪插件 dist、行为测试与权威文档，排除工作日记、
work 检查点、构建产物和真实配置。终端子模块 gitlink 保持 `3563bb08d35667b39f7cb04231f91d87f3e97bb7`。
提交后的仓库卫生、Markdown 链接、本地化和新鲜克隆结果由对应检查输出与 Git 提交记录核对。

## 第一轮历史记录

以下记录的基线、测试数量和 APK 哈希均属于第一轮，不作为第二轮交付证据。

## 任务契约

2026-10-20，基线 `main@8e10047073778866de2a3774696f084ce1e681f9`，工作区干净。
目标是逐项审查工具箱全部内置工具、配置页与可达子页面，参考现有文档、音乐、哔哩哔哩、
番剧的紧凑 Material 设计，统一信息层级、输入、操作与反馈，并修复有证据的问题。
本轮用户授权完成后提交推送 `main`；不发布附件、不部署、不安装或操作设备。

## 约束与设计

- 复用现有 Material 主题、语义颜色、圆角与共享顶栏/抽屉；成熟影音页面作为来源。
- 缩小工具表单的视觉密度，同时保留系统字体缩放、键盘操作和控件语义。
- 工具稳定 ID、常用/分组/颜色、自定义扩展入口及各领域唯一 owner 保持兼容。
- 合并或删除须以实际重复、无消费者或不可用入口为证据，不按名字猜测用途。
- 不改全局字号、播放器、浏览器或终端子模块协议，不引入服务回退或替代执行路径。
- 回滚通过反向补丁或后续 revert 提交，保留源文件及用户数据。

## 执行计划

1. 核对注册目录、所有页面及子页面，建立来源与问题矩阵。
2. 提取工具专用紧凑表单与排版，逐页应用并修复任务生命周期、输入和反馈问题。
3. 核对参考工具、配置/权限/管理抽屉及动态扩展边界，同步产品契约和用户指南。
4. 定向行为验证、文档检查、串行 Debug 构建、APK 核验、差异及提交树审计。
5. 提交推送并核对远端 SHA；设备、真实服务及用户视觉验收独立标记 `verification_pending`。

## 审查与实现矩阵

本轮静态核对 19 个固定 TOOLBOX 路由，加文档、音乐和内置记忆库，共 22 个入口。
动态扩展数量由实际注册目录决定，不把用户尚未安装的插件算作固定工具。
以下是逐入口及主要可达子页的调用链、状态与布局审查，不代表逐行审完全部领域源码，
也不代表所有网络、权限、解码和设备场景已运行。

### 成熟参考与子页面

| 工具 | 核对的页面/状态边界 | 本轮处理与依据 |
| --- | --- | --- |
| 文档 | 工作台、库、搜索、窗口/最近关闭、阅读器、内部设置；`DocumentWorkbenchHost` 与 Workspace 的未保存/待恢复/导出保护 | 作为共享圆角、紧凑层级与抽屉的参考；保留原文档正文、连续画布和唯一数据 owner，不把普通表单字号应用到正文 |
| 音乐 | 本地、搜索/歌单/排行榜、收藏列表、历史、下载、歌曲详情/歌词、队列、评论、音源、本地匹配、设置/备份；`MusicPlayerPage` 返回优先级 | 列表管理、链接、音源与本地匹配表单改用紧凑输入；保留原 MusicWorkspace、PlayerSession、下载与返回规则 |
| 哔哩哔哩 | 推荐、热门、番剧、影视、我的；搜索、详情/选集、字幕、评论、资源、账号/收藏/历史 | 核对 `BiliHubScreen` 保留页、`LocalIsCurrentScreen`、播放器与下载委派；保留已成熟顶栏、五栏和卡片，无依据不重建业务链 |
| 番剧 | 索引、时间表、追番、规则、我的；搜索、以图搜番、详情/来源/人物、历史、下载、规则管理、追番同步、多设备同步、存储、设置 | 核对 `AnimeScreen` 代际、取消、UtilityPage 分发与 repo owner；作为紧凑卡片、状态反馈来源，保留独立底栏与子页返回 |
| 记忆库 | 图谱/列表、文件夹、记忆/关系编辑、文档、日记、关联、批量删除、模拟搜索、设置和工具测试抽屉 | 七组表单统一紧凑输入；自动保存开关增加写入互斥与可见错误，不乐观伪造落盘值，保存中阻止抽屉退场 |

### 其余工具与子页面

| 工具 | 核对与完善 | 关键证据入口 |
| --- | --- | --- |
| 工具测试 | 参数、单项/批量执行、停止、结果全文；统一输入密度，沿用原互斥与结果 owner | `ToolTesterScreen` / `ToolTesterViewModelTest` |
| 文本转语音 | 配置卡、正文、导入/合成/试听/导出、设置互通；表单缩小，正文有界多行，动作可换行 | `TtsWorkbenchScreen` / `SpeechUiComponents` |
| 语音转文字 | 录音/文件、正文、复制/分享/保存、配置齿轮；共享紧凑卡片，保留原采集取消与 profile | `SpeechToTextScreen` / `SpeechToTextViewModelTest` |
| 应用权限管理 | 搜索、系统应用、详情/权限清单、返回和加载；纠正文案，保留筛选，关闭详情取消加载，列表错误可见 | `AppPermissionsScreen` |
| 默认助手 | 介绍、设置入口和系统导航；缩小巨型展示区，系统导航失败有日志和反馈 | `DefaultAssistantGuideScreen` |
| 命令终端 | 运行、环境安装/修复、旧自动配置入口；旧路由直接委托真实设置，删除建设中壳 | `AiScreens` / `TerminalToolScreen`；`libraries/terminal` 未修改 |
| 界面调试 | 工具主页、悬浮控件树/属性入口、授权返回；明确启动/停止，恢复页面时刷新悬浮窗权限，复用服务运行事实 | `UIDebuggerScreen` / `UIDebuggerComponents` |
| 音视频处理 | 命令、五类模板、运行时信息、帮助、成功/失败/复制；任务迁入 ViewModel、调度前占位、模板匹配实际 OpenH264 制品 | `FFmpegWorkbenchViewModel` / `closure_manifest.json` |
| 命令执行器 | 输入建议、预设分类、结果详情、重执行、历史清空；标准锚定菜单、有界完整输出、矮视口上部滚动 | `ShellExecutorScreen` / `ShellExecutorViewModelTest` |
| 应用日志 | 新增尾部预览/筛选/刷新、完整导出、清空确认；有界读取、UTF-8 首行边界、迟到读取代际和临时快照回收 | `LogcatPreview` / `LogcatViewModel` |
| 性能诊断 | 指标、暂停、错误/重试、指标说明；保留暂停状态，窄屏标签和值上下排列，显式重试采样 | `RuntimePerformanceScreen` |
| 数据库工具 | 参数抽屉、读写结果、表格、统计；紧凑输入，成功关闭抽屉/失败保留，写入反馈可见，按布局测量的底栏高度留空 | `SqlViewerScreen` / `SqlViewerOperationTest` |
| 模型服务商 | 官网 WebView、栏目、地址配置/保存/错误；名称对齐真实用途，URL/同源边界校验，损坏配置明确失败，旧完成回调过滤 | `TokenConfigWebViewScreen` / `ServiceWebsitePolicy` |
| 幻象进程限制 | 实际状态、修改确认、刷新、帮助、操作记录详情；串行任务、首步失败停止、部分失败保留、操作后读实值 | `ProcessLimitViewModel` / `ProcessLimitRemoverScreen` |
| 网页打包 | 目录/入口扫描、图标/导出参数、Android/Windows 导出；IO 读取、加载/空/错区分、目录代际、导出冻结来源 | `HtmlPackagerScreen` |
| AutoGLM 配置 | 准备、密钥、推荐/高级连接、保存、恢复原脚本；密码输入、冻结参数、端点校验、阶段失败反馈与立即互斥 | `AutoGlmOneClickToolScreen` |
| AutoGLM 执行 | 任务、虚拟屏、执行/取消、日志、离开确认；取消不重启、旧回调失效、等待退出、有界完整日志 | `AutoGlmViewModel` / `AutoGlmToolScreen` |

### 规范化取舍

- 采用局部 `KiyoriToolboxTheme`、`KiyoriCompactTextField`、`ToolboxSection` 与完整输出分块；
  不改变全局主题、系统密度、阅读正文或终端字号。保留焦点/密码/禁用/错误与系统字体缩放。
- 网页打包、应用日志、模型服务商更名保留原稳定 ID；默认助手归设备管理，用户覆盖优先。
- AutoGLM 配置与执行、Shell 与完整终端职责不同，保留入口。
- 删除未消费的 FFmpeg/工具测试包装函数；旧终端自动配置复用真实设置。
  不删除任何仍有实际用途的工具或原数据。
- 产品契约见[工具工作台](../../doc-src/contracts/toolbox_workbench.md)，
  使用路径见[工具箱指南](../../user-guide/toolbox.md)。根 README 无改动。
- 通用 section、输出与页面生命周期放入 `ui.components`；app 保留同对象兼容入口，
  URL 解析边界在 platform 层。移除三条已不再使用的历史依赖记录，语义色快照只移除
  进程限制页不再消费的两个 import；不新增白名单、扩大例外或禁用规则。

## 验证与交付

2026-10-20 的中间证据：首次 Kotlin 编译发现资源名和 Job 接线错误，修正后编译通过；
第一组定向测试 22 suites / 100 tests / 0 failures / 0 errors / 0 skipped。
新增真实紧凑输入布局测试后，发现测试宿主强制单根占满高度，修正宿主约束后继续验证；
不得将该失败隐藏为已通过。最终结果、APK 与提交在下方回填。

现场待验收 `verification_pending`：小屏/横屏/浅深色/系统大字体/IME/读屏、真实账号和网络、
语音录制与播放、WebView、FFmpeg 设备解码、Android 权限和自动化。
本轮未安装 APK、未启动模拟器、未执行真实系统修改、未调用外部业务服务或发布附件。

### 架构基线与检查

`check_formal_readiness.py --repository . --require-main` 通过；
`check_documentation.py --repository . --base 8e10047073778866de2a3774696f084ce1e681f9`
检查 583 个文档、0 问题。架构快照相关的两项 Python 回归通过。

完整 `check_architecture_boundaries.py --repository . --require-main --json` 仍失败 41 条。
在忽略目录中的干净起点克隆重跑，起点同样失败 41 条：语音页面/豆包依赖、过期语音
依赖记录、根 Composable 历史 hash 和设计消费快照未同步。本轮结果逐条消除行号差异后，
除了语义色实际移除项的预期集合变化外与起点一致；该快照剩余集合差异也与起点一致。
因此本轮无新增架构违规，但不能将完整架构门禁宣称为通过。

### 最终自动验证

以下命令均在仓库根执行，Android 命令先激活受管环境：

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:testDebugUnitTest --tests 'com.kiyori.feature.toolbox.*' --tests 'com.kiyori.feature.token.*' --tests 'com.kiyori.feature.knowledge.*' --tests 'com.kiyori.ui.components.KiyoriCompactTextFieldTest' --tests 'com.kiyori.app.ai.navigation.*' --tests 'com.kiyori.app.shell.KiyoriToolboxNavigationTest' --tests 'com.kiyori.feature.documents.DocumentWorkbenchSourceContractTest' --no-daemon --console=plain
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_architecture_boundaries.ArchitectureBoundaryTest.test_m05a2_semantic_design_accepts_split_owner ci.test.test_architecture_boundaries.ArchitectureBoundaryTest.test_m05a2_semantic_design_rejects_contract_or_consumer_drift
```

- 最终 JVM：26 suites、114 tests，0 failures、0 errors、0 skipped，`BUILD SUCCESSFUL`。
- Python 架构快照回归：2 tests，`OK`；断言与规则保留。
- 输入框测试实际测量生产组件，覆盖调用方焦点、可编辑动作、密码/错误/禁用语义与双倍字体增高。
- 新任务测试覆盖提交冻结/互斥、失败重试、owner 清理、取消与迟到回调、日志清空代际、
  UTF-8 尾部边界、emoji/CRLF 完整分段以及 URL 同源与路径边界。
- `git diff --check` 通过，未运行全仓 Lint、Release 或设备 instrumentation。

### APK 与交付边界

2026-10-20 串行执行 `:app:assembleDebug --no-daemon --console=plain`，
`BUILD SUCCESSFUL in 5m 42s`，240 tasks；核验标准目录实际产物：

- 路径：`build/android/app/outputs/apk/debug/app-debug.apk`。
- 身份：`com.kiyori`，`0.1.0 / 1`，native Debug，唯一 launcher，`arm64-v8a`。
- 大小：594879377 bytes。
- SHA-256：`130bd20dd7862d4696c72d33638fb2468bd7ed14f82230477a266ec69ffa3c77`。
- 独立 `audit_android.py` 通过：历史可信证书锚点匹配、签名 v2、ZIP/ELF 16 KiB 对齐、
  C++ runtime 唯一性/未定义闭包、JNI 和 native/dex 模式及两个辅助 APK 身份与签名。
- 审计报告位于忽略的 `work/toolbox-apk-audit.json`，不把产物或私有运行状态提交到仓库。

最终交付允许清单为 68 个源码、测试、资源、CI 快照和文档文件，已审计凭据、
异常产物、大小、链接与 gitlink。`libraries/terminal` 干净且固定提交未变；
fetch 后 `origin/main` 与起点一致。提交后继续运行候选树卫生、链接、本地化和新鲜克隆检查，
推送与最终 ref 以 Git 记录和最终交付报告为准。

本轮代码与本地验证已形成交付，整体状态为 `verification_pending`。
下一验收先在目标 Android 设备检查小屏/横屏/IME/字体缩放及返回，再按工具检查真实权限、
账号、语音、编码与自动化；另行处理基线已有的 41 条架构问题。
