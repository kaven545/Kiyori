# Android 专注与 Flutter 多平台退役

## 2026-12-02 Android 文件工具代码搜索归位

- 基线为 `main / a9fa9864f1d4808729d2d8c6f40ab075a6e12a30`，本地跟踪与远端一致，工作区、索引和终端子模块干净。
- `ToolRegistration` 的搜索执行器从流调用进入独立的 `runBlocking`；Android `grep_context` 的外层又把取消转换为失败结果。模型最终选段使用整轮候选索引，而提示仅展示前 60 项，重复和未展示的 ID 可能占用返回额度或带入未选段落。
- 在 `runtime.tools.builtin.standard.search` 集中代码搜索的 native 调用、结果投影、模型编排与路径类型。将内部 `NativeGrepTarget` 及对应 JVM 测试移出 compatibility／平台测试目录，统一命名为 `CodeSearchTarget`。标准和 Linux 文件工具保留入口、现有权限与后端决策，终端 provider、挂载映射及正文读取仍委托原所有者。
- 核对注册 ID、参数、结果 DTO、稳定包名和 JNI，覆盖 Android/Linux 结果路径、普通错误、取消及模型选段回归。本轮以本节精确差异为回滚边界，推送后用普通 revert。结束前执行定向 JVM、架构基线对照、正式准备、文档、串行 Debug 与实包装配审计。设备取消延迟、Ubuntu/SSH 实机切换及真实模型保留 `verification_pending`。

### 实现与回归

- `grep_code` 和 `grep_context` 的注册执行器共用同步与可取消的流执行入口。流收集取消可以到达 JNI；Android 上下文搜索把取消继续抛给调用者，普通失败沿工具结果反馈。旧源码下 Android 外层取消定向回归失败，修复后通过。
- 两后端共用参数校验、搜索和结果投影。每轮并行查询只准备一次搜索根；native 结果解析时直接生成显示路径，去掉中间的宿主路径结果副本。Linux 单文件上下文搜索与 Android 一样以该文件为准，因此附带不匹配的目录 glob 也能搜索。
- 模型显式选段按提示展示的前 60 项解析，去掉重复 ID 后再限制数量；候选的模型排序、失败提示和结果 DTO 仍经原工具接口返回。
- 2026-12-02 本机定向 JVM 8 套件共 41 项通过，0 失败、错误和跳过。搜索 Rust/JNI 两 crate 共 18 项通过，同范围 Clippy 通过；独立 Java `-Xcheck:jni` 夹具验证 12 个搜索场景和取消生命周期。正式开发准备、文档检查和 3 项架构日志规则夹具通过。
- 完整 `check_architecture_boundaries.py --repository . --require-main` 在干净基线和本轮均报告 389 条。逐条对比时，将日志消费者诊断化为期望与实际路径的差集，两侧差集一致，新增和消除问题均为 0。路径清单同步这两处重命名，日志清单精确登记新消费者。

### 本机产物

- `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 串行构建成功，耗时 9m26s，共 332 个任务。
- `build/android/app/outputs/apk/debug/app-debug.apk` 为
  `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，691,072,954 字节。
  SHA-256 为 `dd704ae3f340d66b78c8890b2f085d8e9325595a6d76b4d7636dd22f31b8fb20`。
- `audit_android.py` 使用固定 JDK 和本专项前次记录的独立可信证书摘要核验实包，V2、搜索与运行时 JNI、
  DEX、ZIP/ELF 16 KB 和 C++ 运行时闭合检查通过。`export_android.py` 写入的旁车摘要一致。
  旁车记录构建时的基线 HEAD 与待提交源码；候选提交、克隆与远端证据记入任务日记。

后续优先追踪 Linux 上下文扩读的 provider 一致性。长搜索期间，当前 provider 可能在模型选段等待中切换，现有 `read_file_part` 仍动态取得 provider。后续用可控的本地/SSH 切换夹具验证，确保扩读与命中使用同一路径提供者，并在设备上量化取消延迟。

## 2026-12-02 搜索取消与文件历史提交

- 基线为干净的 `main / 25f2acc885b1487c90d84df19485a0bbd662f87d`，与 `origin/main` 和远端 `main` 一致。
- 文件工具的 IO 调度无法停止在途原生扫描。把 Android 协程取消传给 Rust 已有的取消信号，
  保证单次搜索独立释放，取消后不交付部分结果。保留旧 JNI 入口、搜索结果及路径授权规则。
- 非零上下文会给滑动窗口中的每一行分配预览字符串。复用窗口淘汰项的容量，用字节精确回归
  核对 Unicode 截断、重叠上下文、4000 字符摘要和匹配计数。
- 文件历史的只读或无变化操作重复全量写盘，首次恢复失败还可能提前发布恢复状态。
  让没有变化的操作跳过写盘，有变化时等原子提交后再发布，维持现有文件格式和迟到结果规则。
- 先验证历史负路径，再接通 Rust、JNI、Android 和实包导出检查；按风险补充回归。
  尾段串行构建 Debug，核验签名和 ARM64 导出后形成候选提交，检查新鲜克隆再推送。
- 回滚以本轮基线和精确差异为准。设备取消延迟、真实服务、覆盖升级及真机性能保持
  `verification_pending`。协议、版本、子模块和发布附件不在本轮变更范围。

### 实现与回归

- 普通代码搜索和并行代码上下文搜索经 `StandardFileSystemTools`、Kotlin 协程和 JNI，
  共用 Rust 搜索的取消检查。通知线程只发信号，IO 线程退出后在 `finally` 释放句柄。
  真实 JNI 夹具覆盖跨线程发信号、关闭与失效句柄、并发搜索隔离。原 Rust 读中取消回归
  验证没有部分结果，Android JVM 夹具运行实际 Kotlin JNI 入口。已阻塞的系统调用返回后才响应。
- 文件历史在同一锁内比较已保存和下一状态，仅发生变化时写入。首次恢复写入失败时，
  原文件和已发布状态保持一致，后续可重试。旧实现的两条故障回归均失败，修复后通过；
  同时覆盖历史缺失、损坏、记录删除后的迟到结果及既有并发写入。
- 2026-12-02 宿主微基准使用固定 Rust 工具链编译的 Windows Debug DLL，同步 JNI 入口、
  34.2 MB 合成文本、60 万行后首次命中，每组预热一次并取五次中位数。3 行上下文
  从 1261.967 ms 降至 408.476 ms，零上下文对照为 362.718 ms 与 365.303 ms。
  两组的前后 JSON SHA-256 分别完全一致。该数据只描述宿主合成样本。

### 本机验证与产物

| 检查 | 2026-12-02 本机结果 |
| --- | --- |
| Rust | `cargo test --locked --offline --workspace --features kiyori_core/anima-tokenizer` 共 125 项通过，同范围 Clippy 与涉及 crate 的格式检查通过 |
| 真实宿主 JNI | 固定 JDK 加 `-Xcheck:jni` 加载实际 Windows DLL，搜索、Responses、记忆、Anima tokenizer 四组夹具通过 |
| Android JVM | `:app:testDebugUnitTest` 定向执行搜索 JNI、文件历史和文件搜索生命周期共 16 项，零失败、错误和跳过 |
| 工程检查 | 正式准备、文档结构和链接通过，16 项 APK 审计 Python 测试通过 |
| 最终 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，6m52s，332 个任务，重编译 ARM64 搜索 JNI |
| 实包与旁车 | 独立证书摘要、V2 单签名、ARM64 导出、ZIP/ELF 16 KB 和 C++ 闭合通过，旁车与审计摘要一致 |

实际 APK 位于 `build/android/app/outputs/apk/debug/app-debug.apk`，身份为
`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，大小 691,072,954 字节。
APK SHA-256 为 `71cb99439a71da5f0ae755669f44a31fa37354cb94a0db48d3b7d7b82fc69954`。
证书锚点来自本专项已有的独立证书基线
`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`。
审计、微基准样本和构建日志位于忽略的 `work/rust-search-maintenance-*`。
构建时的旁车记录基线 HEAD 和待提交工作区；此后仅回填本节文档，候选和远端 ref 核对记录在本轮任务日记中。

后续用本节 APK 摘要标记真机验收，记录大目录搜索取消到 IO worker 退出的用时，
并验证单次取消期间其他搜索仍可完成。真实供应商恢复、真实工具取消和覆盖升级继续分别验收。

## 2026-12-02 核心 Rust 可靠性与热路径完善

- 目标：主动修复核心 Rust/JNI 中可复核的缺陷，完善既有算法，验证后提交推送 `main`。
- 基线：干净 `main / c261ca7559f48d139e7cfa0c996547bf12b81164`；没有既有工作区改动。
- 范围：Responses 双重身份校验与提交重放、搜索排除目录遍历、工具参数规范化和记忆图扩展。
- 非目标：依赖升级、UI 重写、网络/数据库/授权 owner 迁移、设备操作、正式发布和子模块变更。
- 依赖与风险：保持现有 JNI/JSON/持久化身份；双身份矛盾必须明确失败；算法优化不得改变
  UTF-16 键序、数字精度、种子排序、浮点累加顺序或错误检测。以基线和精确差异作为回滚点。
- 计划：先补负路径与算法等价回归，再实施；运行 Rust、真实宿主 JNI、必要 Android 调用侧检查、
  文档和正式准备检查，最后串行构建 Debug APK 并审计，核对候选提交和远端 ref。
- 当前状态：本轮实现与本机验证完成；设备、真实供应商、性能与覆盖升级保持
  `verification_pending`，Git 交付以本轮提交及远端 ref 为准。

### 本轮实现与验证

- Responses：正常流、重复事件和失败终态共用双身份校验；坏类型、超限或矛盾身份明确失败，
  不产生待提交消息或推进已提交游标。修复前新增的两项回归均失败，修复后通过。
- 搜索：共用排除目录清单，在递归下降前剪枝；保留显式根、同名文件和相似目录名的原语义。
- 工具协调：canonical JSON 使用单个输出缓冲，避免逐层子树字符串及 `join` 列表；
  回归覆盖 UTF-16 键序、补充字符、NUL/转义、精确整数、指数数字原文和账本往返。
- 记忆：种子排序缓冲只保留十个候选，只复制并排序实际参与扩展的边；仍验证全部分数/关系。
  用 4,000 个分数、12,000 条关系与原全量排序对照，覆盖权重关闭、范围过滤和反向输入顺序。

以下结果为 2026-12-02 本机观察，不代表真机性能或真实供应商验收：

| 检查 | 命令或输入 | 结果 |
| --- | --- | --- |
| Rust | `cargo test --locked --offline --workspace --features kiyori_core/anima-tokenizer` | 125 项通过；后续扩充身份终态用例的定向测试通过 |
| Rust 静态 | `cargo clippy --locked --offline --workspace --all-targets --features kiyori_core/anima-tokenizer` | 通过，无 Clippy 诊断 |
| 真实 JVM/JNI | 三个 Java 夹具以 `-Xcheck:jni` 加载本轮 DLL | 运行时、记忆与搜索通过；包含新增正常/重复事件身份冲突测试，搜索 12 个场景 |
| Android 调用侧 | `:app:testDebugUnitTest` 定向执行 `RustResponsesRoomToolIntegrationTest` 与 `KiyoriMemoryCoreTest` | 12 项通过，0 失败、错误或跳过；真实 loopback HTTP/JNI/Room 集成不代表真实供应商 |
| 正式准备 | `check_formal_readiness.py --repository . --require-main` | PASS |
| 文档 | `check_documentation.py --repository . --write-catalogs --base c261ca7559f48d139e7cfa0c996547bf12b81164` | 617 个文件、0 个问题；未改根 README |
| 最终完整 Debug | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL，7m18s；332 tasks，30 执行、302 up-to-date；两个 Rust/JNI 库重新编译 |
| 实包与旁车 | `audit_android.py` 使用既有可信证书摘要；`export_android.py` | PASS；身份、签名、JNI/DEX、ZIP/ELF 16 KB、C++ 闭合与 native 模式通过；设备未验证 |

最终 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，691,072,954 bytes，
SHA-256 为 `cecac9fd7dc420cbdd6f12e00259f292376c7a4acd318736fdab16decf7b4e49`。
证书锚点沿用本专项既有独立可信基线
`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`，未从待验 APK 反推。
构建、审计与导出记录位于忽略的 `work/rust-core-20261202-*`，APK 同目录旁车如实记录
构建时的起点 HEAD 与 dirty 工作区；此后只回填文档，运行时代码不变。
没有设备或真实供应商性能数据，不以算法结构变化推断提速比例；后续优先验证真实流恢复、
工具提交/取消与大目录搜索、记忆检索的延迟和内存。没有新增阻塞。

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

## 2026-11-27 全项目深度优化与收口轮次

基于干净 `main / 4f554954a`（终端子模块 `libraries/terminal` gitlink 未改），完成一轮跨 Rust/JNI、Android 运行时稳定性、安装包体积、Material 3 界面与无障碍/本地化、CI 合约及权威文档的深度优化；用户已明确授权本轮提交并推送至 `origin/main`。

### 关键优化摘要

- **Rust 与 JNI 瘦身与加固**：
  - 根 `Cargo.toml` 启用 `[profile.release]`（保留 `panic = "unwind"` 以保障 JNI `catch_unwind` 边界，`opt-level = "z"`、`lto = "fat"`、`codegen-units = 1`、`strip = "symbols"`；`kiyori_search` 采用 `opt-level = "s"`），并在 `BuildRustJniTask` 追加 Android 链接参数（`--pack-dyn-relocs=android`、`--icf=safe`、`-z,max-page-size=16384`）。
  - `kiyori_core` 关闭 `regex` 默认 Unicode 巨表并改用显式 ASCII 类；重构 `prompt_cache`、`responses_request`、`execution_projection`、`committed_responses`、`memory` 热点消除无谓克隆与潜在 `.unwrap()`。
  - `kiyori_search` 缓存排除 glob 并复用行缓冲与 32 KiB `BufReader`；`kiyori_search_jni` 与 `kiyori_runtime_jni` 使用 `GetStringLength` 预检及严格 CESU-8 解码，拒绝孤立 UTF-16 代理项并扩充宿主 `-Xcheck:jni` 夹具。
- **Android P0/P1 缺陷、并发与资源泄漏修复**：
  - `PlayerFrameInterpolationPipeline` 修复关闭时的原生 UAF 竞态（原子关闭标志 + 先停止回调线程并 `join` 再 `nativeDestroy`）。
  - `QuestionBankVectorIndex` 与 `ImageFiles` 移除 Android 8–12（API < 33）会触发 `NoSuchMethodError` 的 `compareAndExchange` / `readNBytes` 调用；题库向量检索改用读写锁并增加构建代次与有界 16 MiB 图片缓存。
  - `ImageRenderEngine` 修复 >32MP/EXIF 旋转降级裁剪错误；`ImageEditorViewModel` 修复 CAS 重试分支错误回收新位图；`KiyoriNetworkProxyManager.testActiveProxyConnection` 移出锁外执行最长 20 秒的 HTTP 探测，消除全局路由阻塞。
  - 闭合 `MemoryRepository`（5 处 ObjectBox `Query`）、`DocumentConversionUtil`（`PdfRenderer`/`ParcelFileDescriptor`/`Page`，并移除 `itextg` 改用 `pdfbox-android`）、`RealSrRunner`、`AdminShellExecutor`、`MessageProcessingDelegate`、`DebuggerActionListener`、`SherpaSpeechProvider`、`SherpaMnnSpeechProvider`、`Terminal`、`BrowserImageMode` 与 `BubbleImageBackgroundSurface` 的资源与协程泄漏；`MainActivity` 补充 `smallestScreenSize`；清理 `BackgroundAppTaskManager` 与 `PooledImageRenderer` 遗留 `AppLogger`。
- **APK 瘦身与构建提速**：
  - 从 `:app` 移除 9 组确认无消费者的依赖与重复声明（`mcp-sdk`/`jackson-bom`、`security-crypto`、`mlkit-text-devanagari`、`retrofit`/`moshi`/`okhttp-logging`、`android-gif`、`kotlin-logging`、`accompanist-systemuicontroller`、`uuid`、`itextg`、重复 `commons-compress` 与未使用 `glide`），保留 `libraries/terminal` 依赖的目录别名。
  - 启用 `androidResources.localeFilters` 仅保留 Kiyori 支持的 13 个区域设置，移除源码重建库 `libnmjs.so` / `libnmqnn.so` 的 `keepDebugSymbols`，排除无关打包元数据，并为 `verifyPlayerNativeInputs` 增加增量输出标记、移除 `settings.gradle.kts` 失效 Maven 仓库。
- **Material 3、暗色模式、无障碍与 i18n**：
  - `QbSemanticPalette` 全量支持浅/深色高对比度语义色；题库练习页隔离 1 Hz 计时器并绑定 `repeatOnLifecycle(STARTED)`；补齐搜索/弹窗 `imePadding()` / `navigationBarsPadding()` 与 `KiyoriUiShapes` 统一。
  - `PlayerScreen` 错误卡片新增显式恢复入口（重试/诊断日志/返回），并将 1 Hz 流量与电量采集绑定至控制栏可见与生命周期活跃态并迁至 `Dispatchers.IO`。
  - 补齐多处 `contentDescription` 与过小触控目标（提升至 40–48 dp），补齐 21 条英文缺失词条并修正 es/id/ms/pt-rBR 中的 10 处中文泄漏，合并 `values-pt/`（`anime_strings.xml`、`strings_toolbox_layout.xml`）至 `values-pt-rBR/`。
- **CI 合约与权威文档同步**：
  - 修复 6 项漂移的 CI Python 合约测试（主题过渡、状态栏锚点、播放器 6 枚旗舰着色器哈希与顶栏高度、代理脱敏日志、Media Studio 路径）。
  - 同步更新 `PLAYER_ARCHITECTURE.md`、`toolbox_workbench.md`、`network_proxy.md`、`kiyori_material_surfaces.md` 与 `docs/user-guide/toolbox.md`。

### 体积与验证证据（2026-11-27 本机观察）

| 指标 | 优化前（`4f554954a`） | 优化后（本轮） | 变化 |
| --- | --- | --- | --- |
| Debug APK 总大小 | `702,065,436` bytes（669.54 MiB） | `672,318,219` bytes（641.17 MiB） | **-28.37 MiB（-29.75 MB）** |
| DEX 压缩 / 原始 | 127.34 / 352.64 MiB | 122.76 / 341.60 MiB | -4.58 / -11.04 MiB |
| `resources.arsc`（STORED） | 10.80 MiB（94 locales） | 5.72 MiB（13 支持 locales + 默认） | **-5.08 MiB** |
| `libkiyori_runtime_jni.so` 原始 / 压缩 | 4.45 / 1.80 MiB | 2.79 / 1.31 MiB | **-37.3% 原始** |
| `libkiyori_search_jni.so` 原始 / 压缩 | 2.41 / 1.00 MiB | 1.44 / 0.69 MiB | **-40.2% 原始** |
| `libnmjs.so` + `libnmqnn.so` 原始 | 9.01 MiB | 1.35 MiB（1.03 + 0.32 MiB） | **-85.0% 原始** |

| 验证项 | 命令或范围 | 结果 |
| --- | --- | --- |
| Rust 测试与 Clippy | `cargo +1.100.0 test --offline --workspace --features kiyori_core/anima-tokenizer` 与 `clippy -- -D warnings` | 118 项通过、0 失败；Clippy 0 警告 |
| 真实宿主 JNI | `KiyoriNativeSearch`、`KiyoriResponsesCore`、`KiyoriMemoryCore`（`-Xcheck:jni`） | 全部 PASS |
| Python CI 与构建逻辑 | `unittest discover -s ci/test`、`:buildSrc:test`、`check_formal_readiness.py`、`normalize_lint_baseline.py`、`check_environment.py` | 552 项 Python 测试通过（10 跳过）；`:buildSrc:test`、正式准备、Lint 基线与 23 项环境检查均 PASS |
| 定向 Android JVM 单测 | `:app:testDebugUnitTest`（覆盖题库、图片编辑、播放器、代理、Responses、记忆/ObjectBox、文档转换、语音、Shell、首页、剪辑） | 100 套件、619 项通过，0 失败、0 错误、0 跳过 |
| 最终串行 Debug APK | `gradlew.bat :app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL；SHA-256 `6f2643debc3f9ea6b1019042724f71e87a84cb2f8488624d1b8e028d7b0d1583` |
| 实包审计 | `tools/android/audit_android.py`（证书锚点 `d6c7f391...`）、`nightmare_mobile/audit_apk.py`、`realsr_runtime/audit_apk.py` | 全部 PASS；`com.kiyori / 0.1.0 / 1 / arm64-v8a`、80 个 native 库全部 16 KB ELF/ZIP 对齐、V2 签名与 C++ 闭合通过 |
| 架构边界基线说明 | `check_architecture_boundaries.py --repository . --require-main` | 基线 `4f554954a` 存在 368 条既有快照欠账（近期新模块未批量改写快照）；本轮已修复 `ARCH043` 遗留 `AppLogger` 违规，其余基线快照按模块 owner 单独治理 |

设备端交互、暗色模式目视对比度、播放器 VFI/着色器实机表现、覆盖升级与远端 CI 保持 `verification_pending`。
