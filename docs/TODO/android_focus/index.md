# Android 专注与 Flutter 多平台退役

本专项记录 2026-11-22 的方向收缩及后续深度维护。方向收缩已完成；下文保留该轮原始
授权与证据，后续新增授权、架构欠账修复、环境更新和提交推送状态见
[深度维护轮次](#2026-11-22-深度维护轮次)。设备与覆盖升级继续待验收。
架构决策见 [ADR 0009](../../doc-src/decisions/0009_android_focus_and_flutter_retirement.md)。

## 方向收缩轮次契约

- 目标：原生 Android 成为唯一产品路线，退出 Flutter 多平台接入，保留现有 Android Rust/JNI。
- 范围：源码、Cargo、Gradle、环境激活/预检、CI、验证工具、现行合同和中英文入口。
- 非目标：业务重写、依赖升级、数据迁移、共享环境卸载、历史产物清理、设备操作和远端发布。
- 基线：干净 `main / 863206733991dd4414500aae9b952324c4fed447`，终端 gitlink 不变。
- 授权：本地实现与验证；不提交、不推送、不修改 Release 附件。

## 阶段与完成条件

| 阶段 | 内容与依赖 | 完成条件 | 状态 |
| --- | --- | --- | --- |
| S1 设计 | ADR、消费者与精确保留/移除清单 | 所有 Android owner、数据与身份边界明确 | 已完成 |
| S2 实施 | 工具迁移、Flutter/FFI 退役、Gradle/Cargo/环境/CI 接线 | 普通 Android 无 Flutter 依赖，宿主 JNI 和审计工具可用 | 已完成 |
| S3 文档 | 当前合同、README 双语、历史路线终止说明 | 文档结构/链接/目录通过，宽窄屏预览完成 | 已完成 |
| S4 验证 | 定向 Python、Rust/真实 JNI、串行 Debug 与实包审计 | 必要检查通过，报告记录实际最终产物 | 已完成；扩展架构欠账另列 |

## 清理与保留清单

- 移除：`apps/kiyori/`、`apps/flutter_module/`、三个 `packages/kiyori_*` Dart 包、
  `apps/android/foundation/`、`crates/kiyori_ffi/` 和根 Dart workspace/lock。
- 移除：Flutter 专用配置、代码生成、Windows 产品构建/安装辅助与引擎探针入口。
- 迁移：`tools/cross_platform/` 中 Android 构建、JDK 选择、环境、导出、审计、CI 准备、
  历史保留审核工具与 JNI/协议夹具到 `tools/android/`。
- 保留：四个 Android Rust crate、Cargo lock、宿主 Rust 及其 C++ 工具、既有 Android 模块、
  WebChat、远程扩展、Flutter 开发模板、签名配置和全部既有数据/权限 owner。
- 只删除已核对的跟踪源码；忽略的缓存、模型、历史 APK 和仓库外参考源码不在清理范围。

## 风险、回滚与验证计划

主要风险是误删仍用工具、JNI 夹具路径漂移、Cargo 无关升级、旧命令静默改变语义，以及
文档把历史 Release 当成当前交付。先迁移消费者并审查差异，再删除源文件；锁文件只剪除
已无消费者的依赖，不升级保留依赖。基线提交和工作区精确差异用于恢复，不重置用户数据。

验证使用项目 `.venv`：定向工程测试、正式准备检查、文档检查与目录生成；Rust 使用固定
工具链验证四个 crate 及真实 Java/JNI 夹具。最终串行运行
`./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，再独立审计实际 APK。
设备、覆盖升级、远端 CI 和 Release 附件继续分别标记 `verification_pending` 或未执行。

## README 变更说明

- 目标读者：Android 使用者和从源码构建的新贡献者。
- 变更理由：项目支持范围、目标架构与构建依赖改变，需要撤回五平台和 Flutter 迁移承诺。
- 权威来源：ADR 0009、Gradle/Cargo 实际接线、Android 工具链和运行时合同；远端历史附件不在本轮更新。
- 排版验证：已用基线 SHA 执行结构、锚点、链接和目录检查，613 个文件、0 个问题；中英文分别以 1280 px 和 390 px 预览首页与架构段落，8 张截图人工检查，页面无横向溢出。证据在忽略的 `work/android-focus/preview/`，最终记录后复核文档结构。
- 双语核对：已核对 Android 唯一产品范围、Kotlin/Compose 与 Rust/JNI 职责、历史 hybrid 附件和安装限制、工具与构建导航一致；不把未来计划或历史附件写成当前交付。

## 验证与交付证据

以下为 2026-11-22 本机观察；命令均在仓库根执行，Python 使用项目 `.venv`。

| 验证 | 命令或输入 | 结果 |
| --- | --- | --- |
| 工程回归 | `python -B -m unittest`：`test_android_toolchains`、`test_android_build_mode`、`test_android_export`、`test_android_audit`、`test_formal_readiness`、`test_pr_check` | 77 项通过 |
| JDK 与历史审核 | `test_gradle_jdk_selection`、`test_android_history` | 12 项通过；未实际清理历史 APK |
| 环境 | `tools/android/check_environment.py --report work/android-focus/environment.json` | ready，23 项检查通过；不要求 Flutter/FRB |
| Rust | `cargo test --offline --workspace --features kiyori_core/anima-tokenizer` | 117 项通过；锁文件 182→122 个包，移除 60 个，保留包无新增版本或来源 |
| 真实宿主 JNI | 构建两个 JNI crate 后，四个 Java 夹具以 `-Xcheck:jni` 加载实际 DLL | 搜索、Responses、记忆和 tokenizer 接口通过；不代表真实模型或设备性能 |
| Kotlin 调用侧 | `:app:testDebugUnitTest` 定向运行三个 parity/usage 类 | 10 项通过，0 失败、错误或跳过 |
| 夹具迁移 | 比较基线 Git 内容与新目录中的七个 Java/JSON 夹具 | 字节完全一致 |
| 退役参数负路径 | `gradlew.bat help '-Pkiyori.flutter.foundation=true'` | 明确报退役错误；辅助构建入口也拒绝 `--foundation` |
| 正式准备 | `ci/script/check_formal_readiness.py --repository . --require-main` | PASS |
| 文档 | `ci/script/check_documentation.py --write-catalogs --base 863206733991dd4414500aae9b952324c4fed447` | 613 个文件，0 个问题；目录最小差异已审阅 |
| 扩展架构检查 | `ci/script/check_architecture_boundaries.py --repository . --require-main` | FAIL，21 条基线问题，见下文；未放宽检查器 |
| 最终完整 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL，16m43s，332 tasks；31 执行、301 up-to-date |
| 主 APK 审计 | `tools/android/audit_android.py`，独立 keystore 公共证书作为签名锚点 | PASS；native、80 个 native 库、必要 JNI/DEX、唯一 launcher、V2、ZIP/ELF 16 KB 与 C++ 闭合通过；Flutter 运行时缺席 |
| 迁移消费者审计 | `tools/nightmare_mobile/audit_apk.py`、`tools/realsr_runtime/audit_apk.py` | 均 PASS；三个审计报告的 APK SHA-256 相同 |
| 旁车 | `tools/android/export_android.py` | 身份、模式、稳定字节核对成功，摘要和 `build-info.json` 与审计一致；如实记录 main、基线 HEAD 和 dirty 工作区 |

扩展检查的 21 条问题涉及七个 camera 源文件未纳入 ownership、相关跨模块导入、四个
Manifest 组件及语义快照、Software Home/theme 消费清单、旧 logger 和存储路径快照。
已核对 `config/`、检查器、Android main/compatibility 源码差异：除本轮删除 Dart 表述的
`KiyoriResponsesCore.kt` 注释外均与基线一致，相关 camera/Manifest/存储源码和快照未改。
这是当前基线的架构合同欠账；本轮不扩展修改拍照功能，也不宣称全仓架构检查通过。
原始报告和输入比对分别在忽略的 `work/android-focus/architecture-check.log`、
`architecture-baseline-evidence.json`；后续需依实际 owner 修复并重新验收，不能直接批量接受快照。

## 最终本地产物与交付

- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，695366778 bytes。
- 身份：`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，包名、版本和签名配置未改变。
- SHA-256：`052e9858f743cadb47db00789b5ae8c655a9b0bfa99947ac99acefcb47852c3d`。
- 证书 SHA-256：`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`；
  来自本机配置的 keystore 公共证书，未以待验 APK 自证。
- 摘要与构建信息在 APK 同目录；主审计及两个专项报告在忽略的 `work/android-focus/`。
- 最终源码构建后只回填文档证据；未改产品运行时。终端 gitlink 未变，未卸载共享工具、
  未删除忽略的模型/历史包/用户数据，未操作设备。
- Git 仍为 `main / 863206733991dd4414500aae9b952324c4fed447`；工作区含本轮已审查的未提交改动，
  未暂存、提交、推送、部署或更新远端附件。

设备交互、覆盖升级和数据恢复仍为 `verification_pending`；远端 CI、候选提交 fresh clone、
提交推送及 Release 附件更新未执行，不据此宣称完成。
后续优先按实际 owner 修复上述架构合同欠账，再在获授权设备上完成代表功能和覆盖升级验收。
日常开发从原生 Android 入口继续，新增 Rust 仅按具体收益决定，不恢复逐领域强制迁移。

## 2026-11-22 深度维护轮次

用户进一步授权彻底清理多平台垃圾、完善架构命名与合同、主动修复缺陷并维护开发环境。
本轮承接前述未提交改动，HEAD 不变；独立保存起点工作区 patch、现存修改文件和哈希清单，
不重置或覆盖上一轮工作。正式实现与本机验证不授权提交推送、设备操作或卸载共享工具。

| 阶段 | 范围与验收 | 状态 |
| --- | --- | --- |
| M1 清理 | 按精确清单清理退役生成态，校验真实路径、链接和进程；加退役残留回归检查 | 已完成，三批 181 个目标、2,954 个文件、4,956,427,814 bytes |
| M2 架构与缺陷 | camera 入口经 integration，历史分组归数据合同；迁移现行日志；改善源码命名与职责；修复路径校验并审阅 21 条架构欠账 | 已完成，140 项定向回归、全量架构检查与 Android 全矩阵通过 |
| M3 环境与文档 | 核对官方稳定版本、现有依赖/环境健康和必要兼容例外，修复当前合同中的退役命令；保留有效宿主工具和固定输入 | Gradle / CMake / Browserslist 更新完成，环境 ready；兼容例外见下文 |
| M4 全仓验证 | Python、Node/TypeScript、Office、Rust/JNI、架构/文档/正式准备、Android JVM/instrumentation 编译/Lint；最终串行 Debug 和实包审计 | 已完成；设备与覆盖升级仍为 `verification_pending` |

清理候选是根 `.dart_tool`、两个退役 runner、Dart 包缓存、空 FFI 与旧工具目录、
`build/windows` 和 Flutter 专用 native/test 资产。先核对 manifest 再删除；不删除有效 Android
构建缓存、模型、密钥、`.venv`、依赖输入、终端子模块、用户文件或历史验收报告。
源码回滚使用本轮起点独立备份与精确差异；退役生成态仅能从历史源码重建，不备份垃圾副本。
每个失败先定位实际根因，不放宽检查或新增兜底；远端、真实账号、设备和用户体验证据独立记录。

### 维护实现与清理证据

第一批删除 `.dart_tool`、两个退役 runner、Dart 包缓存、空 FFI、旧工具字节码目录及
Flutter/Windows 专用输出，共 3,092,526,158 bytes。第二批进一步定位 foundation 模块的
旧 Android 构建树及 41 个独属 `kiyori_ffi` / `flutter_rust_bridge` 的 Cargo artifact 根，
共 1,777,794,673 bytes。逐个预检绝对路径、祖先和子树链接、占用进程与文件清单后删除；
有效 Cargo/Android 缓存不执行全量 clean。精确清单与原工作区恢复包在私有任务记录目录，
不提交垃圾副本或机器路径清单。正式准备检查拒绝退役目录回流，保留有效 Flutter 用户模板的正向测试。

第三批按基线与现行 Cargo lock 的差集核对 57 个完全退役的包名，并用固定工具链的
`cargo metadata --locked --offline --all-features --filter-platform x86_64-pc-windows-msvc`
排除所有当前活动包和目标，继续清理其孤儿 fingerprint/build/deps 输出：129 个目标、
260 个文件、86,106,983 bytes。核对过程中未运行 Cargo 编译；保留当前依赖的其他特征/版本缓存。

首页与 AI 附件分别经 `integration/camera` 的两个无状态启动函数进入原 Activity；
会话仍由原 owner 持有。历史分组常量移至 `data/model/PhotoConversationGroups.kt`，值不变。
`KiyoriPhotoWorkbench.kt` 改名 `PhotoWorkbenchScreen.kt`，浮窗和录屏许可 Activity 独立文件，
包名、Manifest 类名和 Intent 数据不变。四个 camera 文件使用现行 `KiyoriLogger`。
图片会话目录复用统一路径段校验，并在创建失败或文件冲突时明确抛错，不覆盖原文件。
增加无效 ID 不落盘及文件冲突保真测试；未修改公共目录权限策略。

对旧 21 条架构问题逐项审阅后更新精确 owner/import 与 Manifest/theme/logger/path 快照，
修复实际跨层调用，不禁用规则或新增包级豁免。全量 `check_architecture_boundaries.py --require-main`
已 PASS。重建示例还同步了既有源码应产生的输出：Bilibili 包的严格模式，以及 editor 全局脚本
移除不适用的 `__esModule` 标记；生产白名单恢复为 normal，54 项齐全。

### 工具链、依赖与授权

- [Gradle 官方 9.9.2 说明](https://docs.gradle.org/9.9.2/release-notes.html)包含安全与构建修复。
  同步版本合同、Wrapper properties、官方 wrapper JAR 与分发 SHA-256；未覆盖自定义 JDK 选择脚本。
  本机 Java 初次下载停滞，线程栈确认尚在 Wrapper 下载阶段；停止该次下载后，以相同官方 URL
  下载并核对同一分发摘要，再交回标准 Wrapper 执行，没有换镜像、降版本或绕过摘要验证。
- [CMake 官方 4.5.1](https://cmake.org/download/)按官方 SHA-256 校验，并行安装至受管版本目录，
  保留 4.5.0 及全局默认。同步项目版本约定、Linux CI 摘要与本机 `cmake.dir`；不提交本机配置。
- JDK 27.0.1.1+4 的最新跨平台 release 没有 Windows 制品；
  [官方 Windows x64 API](https://api.adoptium.net/v3/assets/latest/27/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse)
  仍返回已安装的 27.0.1.0.2+1，保留该版本，不伪造安装新 JDK。
- [Visual Studio 发布记录](https://learn.microsoft.com/en-us/visualstudio/releases/2026/release-history)
  已有 18.12.1。本轮用户只授权 JDK/CMake 并行维护，保留通过宿主验证的 VS/MSVC/Windows SDK；
  不把该现有组合称为最新版本，不擅自升级共享 VS。
- Rust 1.100.0、Node 26.13.1、Python 3.15.2、Go 1.27.4、Kotlin 2.4.21、AGP 9.5.1
  与本轮官方稳定发行核对一致；Ninja 1.13.2 保持。Compose 预发布 ABI 例外仍按音乐专项维护。
- WebChat Browserslist 4.29.5 → 4.29.6，同步必要浏览器映射传递依赖；typecheck、构建与资产同步通过。
  根工具、MCP、WebChat、账本与 PC Agent 的 npm audit 未报告漏洞，直接依赖 outdated 均为空。
- `.venv` 的 `pip check` 无冲突。outdated 查询只作更新候选，科学计算/导出参考输入继续保留
  带哈希 requirements；例如 SymPy 明确要求 mpmath `<1.4`，不能按 latest 强升至 1.4.1。
  未变更模型计算精度、导出后端或固定 native 来源。

用户后续明确授权：最终构建和实包核验通过后，提交全部本任务变更并推送 `origin/main`。
收尾增加精确暂存清单、候选树 hygiene/链接/本地化、新鲜克隆检查与远端 ref 核对；
设备、部署、Release 附件和共享 VS 更新仍不在本轮授权范围。

### 全矩阵发现与修复

首轮主应用运行 5,317 项测试，1 失败、14 跳过。失败为既有
`FileManagerWorkLifecycleTest` 的未知新建结果用例，JUnit 堆栈指向原 156 行：
关闭弹窗会同步标记目标目录刷新中，而测试未推进调度器就尝试重新新建，
被生产 `canCreateHere` 的非加载条件正确拒绝。修正夹具，新增刷新期间仍禁止新建的断言，
等待真实目录投影后再断言新弹窗可打开和旧未知状态清除；保留原重复提交保护，生产状态机不改。
后续结果以复验记录为准，首轮失败不会整理成通过。

复验结果：`FileManagerWorkLifecycleTest` 定向运行 BUILD SUCCESSFUL。完整矩阵复跑中主应用
5,317 项测试 0 失败、14 跳过；reader 2,876 项（1 跳过）、terminal 92 项（2 跳过）、
nightmare 1,724 项（7 跳过）均 0 失败；`:buildSrc:test` 与 AndroidTest 编译通过。

同一矩阵的 `lintDebug` 报告 3 个既有错误，均不在本轮新增逻辑内，按根因修复而不写入 baseline：

- `ModelPromptsSettingsScreen.kt` 的 `TagDialog`：`AlertDialog` 缩进与上一语句不一致
  （`SuspiciousIndentation`），只修正缩进，语义不变。
- `PhotoImageEditors.kt` 的沉浸状态栏：`LocalContext` 强转 `Activity` 改用 `LocalActivity`
  （`ContextCastToActivity`），在包装 Context 下也能取得宿主 Activity。
- `message_chat_submission_unknown` 缺少 es/ko/ms/id/pt-rBR 翻译（`MissingTranslation`），
  按中英文原意补齐，未改默认与英文文案。

修复后单独运行 `gradlew.bat :app:lintDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，
1h5m6s，0 错误、2,460 警告、56 提示（baseline 过滤 700 警告、2 提示），与修复前除 3 个错误外一致，
`lint-baseline.xml` 未改。

### 维护轮次最终产物

最终串行 `gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，10m32s，
332 tasks；90 执行、242 up-to-date。

- APK：`build/android/app/outputs/apk/debug/app-debug.apk`，684360678 bytes。
- SHA-256：`5bb4513ec7cc30c6a20714576009709cbb6635f8f1dac2a3273f74dafaf39847`。
- `tools/android/audit_android.py`（证书锚点同上）、`tools/nightmare_mobile/audit_apk.py`、
  `tools/realsr_runtime/audit_apk.py` 均 PASS，报告在忽略的 `work/android-focus/final-*-20261122-1440.json`；
  三份报告均为 `deviceVerified=false`。
- 收尾 `check_documentation.py --write-catalogs --base 863206733`、`check_formal_readiness.py --require-main`、
  `check_architecture_boundaries.py --require-main` 均 PASS。
- 设备交互、覆盖升级、数据恢复与远端 CI 仍为 `verification_pending`；GitHub Actions 保持禁用。

2026-11-22 通过 GitHub API 实时核对，仓库 Actions 仍为 `enabled=false`；
单次进程排除过期环境 Token 后使用本机既有认证读取，未变更全局认证或远端设置。
Git 推送 dry-run 成功。当前授权包含提交推送，不包含启用 Actions 或消耗 CI 资源，
本轮保留禁用状态，本地验证和远端运行状态分别交付。

## 2026-11-22 负一屏快捷工具接线

- 目标：快捷工具改为实心身份色；搜索、工具箱、清理、备份、退出接入真实目的地，新版/手册/版本保留空点击；新增数据与缓存清理页。
- 范围：`KiyoriMinusOnePage`、`KiyoriShellChild.DATA_CLEANUP`、`KiyoriDataCleanupPage`、`BrowserCredentialVault.clearAll`；契约见[应用壳与导航](../../doc-src/contracts/product_shell.md#负一屏清理)。
- 顺带修复：负一屏全屏搜索提交后浏览器返回点固定为软件首页，现按 `resolveExternalBrowserReturnTarget()` 返回负一屏。
- 定向单测：`KiyoriDataCleanupTest`（5）、`KiyoriSettingsPagesTest`（27）、`KiyoriShellStateTest`（86）全部通过。
- 文档检查：`check_documentation.py --base 3ee034e20` 613 个文件 0 个问题。
- 构建（2026-11-22）：`gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，用时 2m 57s；
  `app-debug.apk` 688439971 字节，SHA-256 `2f63ed3732dc7d9639f6afbafe31904ca76d888b227cf479c8ba6f9281461dcc`。
- 设备验收：`verification_pending`（未在真机/模拟器上目视核对配色、清理结果与退出行为）。
