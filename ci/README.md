# CI 检查与验证指南

`script/` 保存可复现的检查入口，`test/` 保存门禁逻辑的标准库单元测试。GitHub Actions 负责准备 runner，并按变更范围调用这些入口。

宿主工具按职责放在 [`tools/`](../tools/README.md)，Gradle 任务实现在
[`buildSrc/`](../buildSrc/README.md)。不为未实施流水线预建空的 `build_apps`、`debug_test`
或 `ci/tools` 目录；草稿目标结构不代表已有命令。

## 候选提交契约

PR 技术预审只运行在 GitHub 为当前 PR 和最新目标分支生成的 merge candidate 上：

```text
base = candidate^1
head = candidate^2
changed paths = git diff base..candidate
workspace = candidate
```

`ci/script/pr_check.py` 会验证两个父提交与 PR 事件中的 base/head 完全一致。路径分类、静态检查、测试和构建都使用同一个 candidate，不检出贡献者 head，也不比较 base tip 与过时 head。

## 本地检查

小说排版回归 `DocumentNovelTypesettingTest` 使用仅测试依赖 Robolectric 4.16.1 的 Android
native 字体测量，覆盖段距与中文实际行宽；首次运行需要解析测试 SDK/native 制品。
普通 JVM 的 Android 桩不产生可用字体度量，不能替代该测试。它随现有 `:app:testDebugUnitTest`
进入 JVM/full lane；主机测量结果仍不替代设备视觉、触摸与帧时验收。

需要全仓审查时使用 [完整验证矩阵](../docs/doc-src/dev-core/QUALITY_VALIDATION.md)，覆盖
Python、Node、办公引擎、示例、九个 Android 模块和最终 APK。本页负责候选树、CI 路由与基线维护。

本地检查需要显式指定比较边界。Kiyori 持续开发使用 `main`；提交前记录本轮起点 SHA，候选提交形成后在干净工作区检查。`upstream` 指向 Operit，不能把它当作 Kiyori 本轮交付基线；推送后才计算 `origin/main...HEAD` 也可能把比较范围缩成空集。

以下为 Linux/macOS 命令目录，替换起点 SHA，并按当前任务影响面选择检查项：

```bash
BASE_SHA="<本轮开始时记录的Kiyori提交SHA>"
CANDIDATE_SHA="HEAD"

.venv/bin/python -B -m unittest discover -s ci/test -p 'test_*.py'
.venv/bin/python -B ci/script/check_architecture_boundaries.py --repository . --require-main
.venv/bin/python -B ci/script/check_repo_hygiene.py --base "$BASE_SHA" --candidate "$CANDIDATE_SHA"
.venv/bin/python -B ci/script/check_markdown_links.py --base "$BASE_SHA" --candidate "$CANDIDATE_SHA"
.venv/bin/python -B ci/script/check_localizations.py --base "$BASE_SHA" --candidate "$CANDIDATE_SHA"
.venv/bin/python -B ci/script/normalize_lint_baseline.py --check
```

Windows PowerShell 使用 `.\.venv\Scripts\python.exe` 和 `$baseSha`、`$candidateSha` 变量。尚未提交的文档先使用工作区检查，不以它代替候选树检查：

```powershell
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository .
```

新增或移动文档后添加 `--write-catalogs` 更新两份目录与已标记的页内导航，不重写正文。
结构检查覆盖编码、标题、列表、表格、围栏、常用锚点和 HTML 本地资源，回归见 `ci.test.test_documentation`。
根 README 变动时追加 `--base <本轮起点SHA>`，在专项新增读者、理由、来源、排版与双语说明；
PR 的 Markdown 步骤使用同一个 base 执行结构及说明检查，规则见 [文档维护规范](../docs/doc-src/documentation_guide.md)。

架构门禁默认只输出最终结论。诊断本地运行时间异常时可追加 `--timings`，逐项输出
全部已注册检查的开始、结束与耗时；该选项不改变断言、扫描范围或退出码。源码枚举会跳过
`apps/android/src/main` 下的 `.cxx`/`build` 生成目录，同一次进程内还会复用相同源码快照的
注释与字符串掩码，避免 native 构建缓存和重复符号搜索把门禁放大为非源码工作量。
使用 `declaration_owners` 的声明检查按组读取源码，每组每个文件只读一次。
规则键必须是声明正则中必需的完整标识符，不能使用可选名称或多个名称的交替匹配。
新增规则时验证重复声明、注释与字符串误判，以及下一轮读取已更新文件的行为。

本地分支不是 GitHub merge candidate，因此本地结果用于提交前检查；PR 页面上的 `Candidate checks` 才验证与当前 `main` 合并后的实际树。
`ci/test` 只读取 Git tree 中可复现的源码与固定测试夹具，因此可在未物化 Android
依赖的 fresh clone 中运行。被 `.gitignore` 排除的 player AAR 由
`prepare_android_dependencies.py` 生成，并由 Gradle `verifyPlayerNativeInputs`
在 Android JVM/full lane 中严格核对哈希、成员、ABI、native 所有权、TLS 和 C++ 符号。
两条工作流在原检出目录先用 `prepare_terminal.py` 核对事件提交、子模块声明及 gitlink，
非递归检出固定的 `libraries/terminal` 并确认来源、HEAD 和干净状态，再执行完整 readiness。
PR 还要求候选的声明和 gitlink 与事件基准一致。缺少访问权限、对象或必需源码时阻断后续交付。
独立的新鲜克隆检查和 Android 构建阶段的递归初始化仍各自保留。
正式 readiness 还锁定 llama.cpp 与 MNN 的精确 commit；`test_cmake_git_source.py`
使用 CMake 自身验证 40 位十六进制 SHA 的识别边界，避免固定 commit 被错误地当作移动
远端 ref 解析。

QuickJS 的 `ci.test.test_quickjs_header` 使用离线夹具检查生成头只排除 Android 的 47 位
指针压缩、保持下载缓存不变，并拒绝未知布局。真实引擎回归使用已下载的固定源码：

```bash
cmake -S libraries/quickjs/src/test/cpp -B work/quickjs-host \
  -DQUICKJS_SOURCE_DIR=/absolute/path/to/quickjs-2833510432045f72915919cef680ba59e5153b16-src
cmake --build work/quickjs-host
ctest --test-dir work/quickjs-host --output-on-failure
```

该 Linux 宿主回归覆盖 C/C++ 的完整指针表示、JSON、BigInt、GC、Promise、内存限制、中断与恢复；
可给生成的 `quickjs_pointer_regression` 传入生产兼容层 JS 文件验证启动脚本。它模拟 Android
头文件选择，不替代 Android ARM64 覆盖安装和启动验收。

## PR 检查分层

每个 PR 只产生一个 `Candidate checks` 技术状态。快速检查会先收集全部诊断，失败后不启动耗时阶段。

- 所有改动：空白、冲突标记、JSON/XML 语法和门禁单元测试；变更 YAML 时使用 Psych AST 与 actionlint 1.7.12 检查
- 所有改动：按 `config/architecture/` 的机器可读清单检查源码 owner、Kiyori/Operit
  import 与完全限定项目引用的依赖方向、Manifest 组件/Intent/authority/process 合同、
  持久化与 native/IPC 稳定标识、AIDL/Room/ObjectBox 关键文件哈希及 libraries/terminal/制品边界；
  M-01 额外核对精确文件集、49 次符号映射和规范化纯改名
- 所有改动：比较 base/candidate 两棵 Git tree，只阻断 candidate 新增的本地断链；删除被文档引用的非 Markdown 文件也会检查
- 跨子模块的本地链接按对应父树记录的 gitlink 提交验证，可递归读取嵌套 gitlink；子模块当前 HEAD 不参与判断。只检查父仓库自身的 Markdown，且仅在链接实际跨入子模块时要求其对象可读。缺少所需子模块或提交会明确报出 `markdown-submodule`，不会按目录前缀放行，也不会由检查器联网初始化。
- PR 的 Markdown 步骤复用准备好的 libraries/terminal，补取 base/candidate 各自记录的提交，再验证两棵确定的树。其他可选子模块不在该准备步骤内。
- 本地化：按 locale、资源类型和 key 比较，只阻断 candidate 引入或实际触碰的错误
- 翻译资源：运行 AAPT2 resource compile 检查资源语法，不执行 resource link 或完整 Android 构建
- Kotlin/Java 和普通 Android 资源：运行 JVM unit tests 与 Android lint
- Native、Gradle 和构建输入：运行 assemble、JVM unit tests 与 Android lint
- `tools/shell_identity_launcher/**` 与 `tools/mihomo_parent_launcher/**` 分别生成 APK 的
  `assets/operit_shell_exec` 和 `lib/arm64-v8a/libkiyori_mihomo_launcher.so`。两个目录的变更
  都选择 PR 完整 Android 检查和已有的 main push Debug 构建。用项目虚拟环境运行
  `python -B -m unittest ci.test.test_pr_check ci.test.test_route_coverage`，对照
  [真实输入与待核路径](../config/ci/routes.toml)、工作流任务和 Gradle 接线。
  离线检查不执行 Actions 或 Gradle，真实触发、构建结果和 APK 内容仍需分别验收。
- 阅读模块与共享 Gradle 输入变更时，完整 PR 检查追加 `:reader:testDebugUnitTest`。Android Build 的 JVM 步骤也覆盖阅读模块。全量结果需合并 `testDebugPureJvmUnitTest` 与 `testDebugUnitTest` 两份 XML 目录，定向 `--tests` 只读后者。
- `buildSrc/**`：进入完整 Android lane；任务行为测试由 `:buildSrc:test` 执行，应用注册和 Variant 接线由 APK 构建验证
- `tools/mcp_bridge/**`：进入完整 Android lane；先按 lockfile 构建并同步 bridge 资产，运行本地
  stdio/Streamable HTTP/SSE 行为测试，再核对已提交资产无生成漂移。Android Build 使用相同入口。
- `tools/office_native_build/**`：进入完整 Android lane，源码锁影响办公桥 CMake 输入；Python 测试验证
  构建入口和资源事务。所有 Variant 都要求预先准备经清单核验的办公产物，使用
  `kiyori.office.runtimeDirectory` 或约定的 `apps/android/libs/office-runtime-arm64` 目录；具体生成入口见
  [办公原生构建](../tools/office_native_build/README.md)。缺少输入必须阻断 APK 构建，不能发布缺组件的包。
  远端 runner 的大型办公产物供应尚待配置和实跑；本地构建不等于远端 CI 或真实 LOK 设备验收。
- `tools/localization/**`：进入本地化检查；环境软链接检查在 `tools/environment`，不自动修复 checkout
- player dependency preparer：进入 full Android lane，物化 AAR 后执行
  `verifyPlayerNativeInputs`
- WebChat：运行 TypeScript typecheck 与 Vite build
- ToolPkg：重建并核对 GitHub 示例，按独立锁文件编译 WASM 示例，再构建测试集合和生产白名单集合；JSON manifest 声明的入口与 WASM 文件必须存在且进入归档

根项目、`web-chat` 和独立的 `extensions/toolpkg_wasm_demo` 分别提交 `package-lock.json`，CI 使用 `npm ci` 安装确定的依赖树。

`tools/example_packages/sync_example_packages.py` 复用根 `package-lock.json` 对应的 npm 安装树。
Windows 从 Python 子进程调用 `npm.cmd`，其他平台调用 `npm`；TypeScript 预构建使用
`npm exec -- tsc`，避免混用包管理器改写 `node_modules` 或生成未受控 lockfile。

示例同步先核对来源、同名冲突和输出目录，再分区暂存。只有不带 `--include`、`--whitelist`
的 `--mode normal` 会把默认清单中的普通 JS 同步到 `apps/android/src/main/assets/packages/`。
本地归档留在 `build/example_packages/normal/packages/`，正式归档由 Gradle 生成。
测试作业使用 `--mode test --no-hot-reload`，结果在 `build/example_packages/test/packages/`；
额外包含和自定义清单使用独立子目录。缓存与删除范围按选择隔离，遇到来源不明的包、
已改动的暂存文件或正式目录中的额外包时停下核对，旧的 `--delete-extra` 不扩大清理范围。
验证入口为 `python -B -m unittest ci.test.test_toolpkg_sync ci.test.test_pr_check`。

PR workflow 只有 `contents: read` 权限，不读取仓库 secret，也不上传 APK/AAB。`Android Build` 是独立的可信 main/手工构建 workflow。

## 诊断

检查器在日志中按规则汇总错误，并通过 GitHub annotation 标记首批文件位置。Step summary 会记录 base、head、candidate、路径作用域及快速检查结果。历史问题只显示计数，不归责给未触碰它们的 PR。

## Android 依赖

JVM lane 只准备 `libs.zip`，完整 Android lane 另需 `models.zip`、`subpack.zip` 和
`jniLibs.zip`。`download_android_dependencies.sh` 委托 Python 用固定 Google Drive ID
下载到新建暂存目录，整组通过成员预检后才创建下载缓存。已有缓存仅供准备脚本读取，禁止覆盖。
缓存命中和新下载都检查路径、链接、重复成员、文件与目录冲突、文件类型、数量、解压大小和压缩比。

请使用全新检出的隔离构建工作区。已有输出根会阻止准备，包括预置 Office、本机 AAR 或模型的目录。
唯一例外是仅有原始换行占位文件的 `apps/android/libs/.keep`，该文件保留。独立办公输入仍可用
`kiyori.office.runtimeDirectory` 指定。完整 lane 先核对 NDK 的 `source.properties` 与
`toolchains.json`。旧 GIF 和 C++ 运行库副本的移除及两份播放器 AAR 的校验都在同卷暂存区执行。
验证完成后用硬链接逐件独占创建，工作区文件系统须支持硬链接。写入异常时只撤回仍指向本轮
暂存文件的链接及本轮新建且身份未变的空目录。单项清理失败时继续检查其余路径，最初的写入
错误保留，附注逐件列出残留路径及原因。进程被强制终止后应检查并保留现场，另用新工作区准备。

**归档身份仍待核准。** 准备前后的 SHA-256 比对只能发现同次处理期间的文件变化。
四个外层 ZIP 仍缺独立审阅的内容摘要，缓存键、Drive ID 和内部播放器 AAR 摘要均不能证明整包身份。
真实归档的锁定、缓存键接线和许可证仍由[外部制品清单计划](../docs/TODO/refactor_building_sys/03_external_artifact_manifest.md)跟踪。

正式准备检查会拒绝任意层级已跟踪的 `__pycache__`、`.pyc` 与 `.pyo`；`.gitignore` 只阻止
新文件被普通添加，已经跟踪的缓存必须从索引中移除。检查本身不删除本机文件。

## 第三方 JAR 净化

`:app:sanitizePoiOoxml`、`:app:sanitizeBcpkix` 和 `:terminal:sanitizeMinaCore` 从固定的
非传递 Maven 输入生成 `build/android/<Gradle模块ID>/generated/sanitized-dependencies/`
下的本地 JAR；模块物理路径与 Gradle ID 是不同合同。每个任务
都必须：

- 先确认输入与上游安全合同一致：POI 和 BouncyCastle 仍需移除的入口必须完整匹配；
  MINA 2.2.10 已移除 `BogusTrustManagerFactory*`，重新出现时直接失败
- 扫描保留 class 的字节码，拒绝对待删除或上游已移除能力的引用
- 只删除经源码使用面证明封闭且无消费者的 trust-all 包/类，以及失效的 JPMS
  descriptor 和 JAR 签名元数据
- 使用可复现成员顺序和固定时间戳，并在输出端再次断言目标入口为 0
- 保留上游许可证与 NOTICE；生成 JAR 只存在于忽略的 `build/`，不得提交

POI 与 BouncyCastle 由 app 直接持有；MINA 由直接使用 FTPServer 的 libraries/terminal 持有，
父 app 只通过 `project(":terminal")` 消费 libraries/terminal AAR。不得重新引入原始 MINA
传递依赖、复制第二个 sanitizer owner、关闭 dependency lint 或以 suppress 代替任务断言。

## Android Lint 基线

Android lint 使用 `apps/android/lint-baseline.xml` 记录启用 PR 检查前已有的问题。新增 error 仍会使 `:app:lintDebug` 失败；新增 warning 按 Android lint 默认策略报告。

历史生成基准、条目数和摘要见 [基线历史](../docs/TODO/documentation_system_refinement/02_lint_baseline_history.md)。
当前 baseline 与归一化脚本中的摘要共同定义已审阅输入；实际新增诊断以本轮 Lint 报告为准。

baseline 维护必须把完整结果和交集审查稿分别写入 `build/android/app/`。审查稿路径应为新文件。

```powershell
.\gradlew.bat ":app:updateLintBaseline" "-Pkiyori.lintBaseline=../../build/android/app/lint-baseline-current.xml" --no-daemon --console=plain
.\.venv\Scripts\python.exe -B ci\script\normalize_lint_baseline.py --prune-against build\android\app\lint-baseline-current.xml --output build\android\app\lint-intersection-review.xml
.\.venv\Scripts\python.exe -B ci\script\normalize_lint_baseline.py --check --prune-against build\android\app\lint-baseline-current.xml
```

交集按 ID、消息和所有位置路径逐次匹配，先保留坐标、源行和标记完全相同的实例，再按原顺序保留其余旧块。
当前独有项不会写入审查稿。`--check --prune-against` 遇到当前独有项或失效项均失败。
正式缩减须单独审核原块、迁移证据、生成环境与 `EXPECTED_SHA256`，不得把临时文件直接复制回仓。

### 未过滤诊断的只读对照

`ci/script/check_lint_delta.py` 需由受信运行器从已审阅副本调用。现有 Actions 仍只校验基线和运行常规
Lint，尚未接入受信报告采集与增量检查。验证入口为
`python -B -m unittest ci.test.test_normalize_lint_baseline ci.test.test_check_lint_delta`。

1. 由事件提供 `--base` 与 `--candidate` 两个完整提交 ID。检查器在 `--repository` 中读取 Git 对象，
   核对候选的第一父提交、旧树脚本中的摘要与旧 XML。候选只能保留原文不变且顺序相同的旧块。
   若有删减，另传受信方从候选生成的 `--full-baseline` 和 `--full-baseline-sha256`。
   同次采集的每份候选 `:app` 报告 JSON 须含一致的 `full_baseline_sha256`，并绑定当前提交和环境。
   完整快照须覆盖每个候选应用变体的规则、消息及位置路径多重集。应用基线使用模块相对路径，
   对照时允许诊断路径带有 `apps/android/` 前缀。快照缺项或生成器与本次诊断不符时拒绝核销。
   生成器、范围变化，或重复、位置缺失、仍在报告中、存在未映射迁移的条目均需另审。
2. 由受信方逐模块和变体重复提供 `--scope :app@debug`、`--base-report base.xml`、
   `--candidate-report candidate.xml`。两侧在隔离工作区使用相同离线输入和只读空基线，
   分别执行两次全量诊断。每个 `name.xml` 旁须有独立且字节一致的 `name.repeat.xml` 与
   `name.json`。空壳、缺项、覆盖变化或扫描不稳定均拒绝。XML 中如有模块或变体，须与
   `scope` 一致。禁用依赖诊断、两侧生成器或 XML 环境声明不一致时拒绝。
3. JSON 由受信采集方生成。字段为 `schema=1`、`revision`、`scope`、`report_sha256`，
   `complete`、`unfiltered`、`offline` 均为 true。可用 `root` 指定绝对路径的检出根。
   `toolchain`、`rules`、`dependencies`、`policy` 为对应输入的小写 SHA-256。
   `policy` 应覆盖源码抑制、Lint 配置、任务和模块范围。按 XML 顺序逐条写入 `anchors` 数组，
   每项的 `owner` 和 `structure` 分别是资源类型与键或限定符号、局部结构的 SHA-256。
   比较器不自行提取符号或证明采集过程可信，禁止用候选提供的元数据替代独立采集。
4. 同一检查范围按规则、所有相对路径、消息、上下文及上述标识比较出现次数。唯一实例允许纯迁行，
   两侧均无行列的唯一目录诊断亦可比较。坐标有无或列发生变化，或重复实例缺少主位置行号时，
   返回 2 并标记 `UnresolvedIdentity`，留待人工复核。重复实例逐处比较坐标，同位置先保留
   严重度未变的次数。新增或严重度上升返回 1，证据不足返回 2，满足对照条件且无正差返回 0。
   原始 XML 可能包含源码，保留在受控工作区，只对外提供脱敏计数和定位信息。
