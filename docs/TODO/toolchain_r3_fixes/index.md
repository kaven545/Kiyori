---
status: verification_pending
baseline: 387b8c6d45bed9103f9ba71481c139c766ed2aba
report_sha256: 3ee7c428729d1dd683733f182e60bfb97201c18b91eea5889b38d53dc9481193
---

# 第 3 轮工具链缺陷修复

本专项记录用户提交的《Kiyori 工具链缺陷修复报告（第 3 轮 · 2026-12-15）》在本仓库的源码修复与验证。输入报告只包含黑盒证据与根因假设；本专项以实际源码、回归测试和构建产物为准，不把报告中的定位猜测直接当作结论。

## 目标与范围

- 基线为 `main@387b8c6d45bed9103f9ba71481c139c766ed2aba`，本轮开始时工作区干净；用户报告 SHA-256 与输入一致。
- 修复 D-01 至 D-09：`code_runner` 的模拟 DOM、点击契约、内联 Python 工作目录和多语言返回信封；代码搜索与 ZIP 默认过滤；后台拼接截图的提示与 CSS 字段；`digest_only` 的环境错误文案；终端访问共享工作区仓库时的 Git 所有权门槛。
- 同步受影响的正式契约、脚本开发文档、扩展类型、预置脚本资产与仓库文档目录。
- 不改变产品版本、协议 ID、持久化结构、根 README、终端子模块 gitlink 或既有成功路径的 `data` 语义；不提交、不推送。
- 报告中的 E-01（`pypi.org:443` 直连超时）与 E-02（GitHub 匿名 REST 限额）是环境限制，不修改产品源码。

## 处理结果

### code_runner（D-01、D-02、D-07、D-08）

- D-01：源码中原本已有 `documentElement`，实际缺少的是模拟元素上的 `dataset`。`makeElement` 现提供普通可写 `dataset`、`classList`/`className`、属性读写、父子节点、常见事件属性等最小 DOM shim；回归执行 `document.documentElement.dataset.ready = '1'` 后跑完帧且 `crashes=[]`。
- D-02：`clicks` 支持 selector-only、x/y-only 和两者并用；selector-only 按节点直接派发，x/y-only 在 CSS 视口内按最小静态布局 hit-test。事件沿 `parentElement` 祖先链冒泡，逐级检查 `stopPropagation`。报告夹具（360×600、底部按钮、第 30 帧点击）三种写法都能观察到「完成 2 / 3」且 `firstFrame=30`；只点 Canvas 不会误触按钮。非法点击项在终端调用前失败，错误包含 x/y 指引。
- D-07：`run_python` 增加可选 `cwd`，仅接受非空 Linux 绝对路径，拒绝 NUL、换行及 `.`/`..` 路径段，并在写入源码或启动解释器前验证目录可进入；默认仍为本次产物根的 `code-runner`，`run_python_file` 的 cwd 语义未变。
- D-08：执行器统一返回 `stdout`、`stderr`、`exitCode` 与 `timedOut`，并保留原有 `data`、`exit_code`、`timed_out`、`phase`、`script_preview` 等字段；新增 `durationMs`、`language`。Go/Ruby/Node.js 改用与 Python 相同的双 `tee` 流捕获并保留失败源码；ES5 返回同形 QuickJS 投影，`stderr` 承载脚本错误，`stdout` 保留日志。
- D-02 仅支持明确的静态 CSS/布局子集（块流、flex row/column、relative/absolute/fixed、transform translate、z-index 等），不是完整浏览器；未知选择器明确失败，复杂页面命中仍需真实浏览器核验。

### 搜索与打包（D-03、D-04）

- D-03：根 `.gitignore` 在存在 `.git` 的仓库中原本已生效；泄漏原因是 `hidden(false)` 会进入 VCS 隐藏目录而排除表没有 `.git`。`EXCLUDED_DIRECTORIES` 现始终剪枝 `.git`、`.hg`、`.svn`；合法隐藏源码（`.hidden/`、`.github/`、`.env.example`）与显式隐藏单文件仍保留。回归覆盖根 `.gitignore` 排除 `artifacts/`、`*.generated.py`。
- D-04：`zip_files` 工具入口在初始快照、归档写入和提交前复核中共用默认排除：`__pycache__`、`*.pyc`、`.git`、`node_modules`、`.pytest_cache`、`.hg`、`.svn`；显式源根保留。排除在目录遍历阶段 `SKIP_SUBTREE`，被排除目录中的符号链接、数量与变化不进入受管快照。`file_info`、删除与文件管理器的受管压缩不启用此默认过滤；未新增公开排除参数，因此工具桥不需更改。

### 截图与错误文案（D-05、D-06）

- D-05 警告：`backgroundRenderWarning` 现仅在后台锚点、`frameCopies==1` 且该帧采样为单色时返回；多帧拼接不再对合成图采样，前台捕获也不产生后台警告。采样逻辑抽为纯函数并以 JVM 单测固定单帧/多帧边界。
- D-05 尺寸：`BrowserViewportMetrics.visualWidth/visualHeight` 改为 `Int?`，由 `BrowserViewportPolicy.viewportMetrics` 共同取整；resize 与 screenshot 共用该 metrics owner，`matches()` 的 client 容差不变。
- D-05 与报告验收的差异：报告要求 `visualHeightCss=844` 与 client 相等，但实测 `827.7333×3.75≈3104`，正是设备显示高度，而后台锚点 WebView 的高度被请求为 `844×3.75=3165` px。这是 `visualViewport` 被宿主可见窗口裁小，不是舍入误差，也不应把实际测量伪造成 `844`；修复后为真实取整值 `390/828`，`client/inner` 仍为 `390/844`。报告所述警告误报已消除，尺寸字段已整数化，但不采用“强制等于 client”的验收字面值。
- D-06：`read_file` 的 `digest_only` 在显式给出非 Android `environment` 时返回专用提示 `digest_only is only supported for Android (environment=android); remove digest_only or use an Android artifact path.`；缺少/重复参数、非法摘要和非规范路径仍走原通用错误，Android 摘要行为不变。

### 终端 Git 所有权（D-09）

- 唯一初始化点放在父仓库 `Terminal.createSession` 的本地会话初始化命令之前，仅对 `TerminalType.LOCAL` 生效；SSH 不写本地配置，未改终端子模块。
- 实测 Git 的精确 `safe.directory` 不覆盖子目录仓库，需子树通配；`/sdcard` 与 `/storage/emulated/0` 是两次独立绑定，Git 按访问路径比较。因此仅配置两条精确根及其子树共 4 条：两拼写各自的 `/Download/Kiyori/workspace` 与 `/Download/Kiyori/workspace/*`，无全局 `*`，不放宽到 Download 其它目录。
- 初始化在子 shell 中逐条用 `git config --global --get-all safe.directory | grep -Fxq` 查重后追加；输出全部抑制、失败不改变原目录初始化或用户命令的退出码，配置未生效时 Git 仍按原错误报告。配置落在 rootfs 的 `/root/.gitconfig`。初始化文本会进入 PTY 历史/可见屏幕，这是与既有目录初始化相同的边界；修复前已存在的存量会话不会补写。

## 验证证据

- 输入核对：报告文件 `33,786 B`，SHA-256 `3ee7c428729d1dd683733f182e60bfb97201c18b91eea5889b38d53dc9481193` 与用户输入一致；起点 `main@387b8c6d45bed9103f9ba71481c139c766ed2aba`。
- TypeScript：`node node_modules/typescript/bin/tsc -p extensions/tsconfig.json --noEmit --pretty false` 通过；生成脚本与 Android assets 逐字节一致（`code_runner.js` SHA-256 `c64e38cbf52f9d5cd5a11e67f80c3b26053551a9bda9c4be6adb64572f5664a7`，`extended_file_tools.js` SHA-256 `bb148efe61d6ef9a5ef52161335e9b22167f9ad320ffacebe43ed606d53c5d89`）。
- 扩展 Node 回归：`ai_tool_feedback.test.mjs`、`code_runner_runners.test.mjs`、`terminal_input.test.mjs`、`builtin_reliability.test.mjs` 合计 `75` 项通过、`0` 失败（包含 D-01/D-02/D-08 的生产脚本、真实 Node VM ES5、D-09 既有终端测试与资产一致性）。
- Python PTY：在 `KIYORI_PTY_WSL_DISTRO=Ubuntu-26.04` 下 `code_runner_python.test.mjs` `18` 项通过、`0` 失败，覆盖真实 Bash PTY/Python、默认与显式 `cwd`、带空格/单引号目录、提前拒绝非法 cwd、既有流捕获与超时。
- Rust：`cargo test -p kiyori_search --manifest-path crates/kiyori_search/Cargo.toml` `22` 项通过；新增 VCS 剪枝、根 `.gitignore` 与显式隐藏文件语义；`cargo fmt --check` 通过。
- Android JVM：`work\r3-jvm-targeted-tests-final.log`，8 个测试类合计 `76` 项通过、`0` 失败/错误/跳过（`BrowserViewportPolicyTest` 9、`BrowserSurfaceCapturePolicyTest` 4、`BrowserScreenshotPolicyTest` 11、`LocalManagedFileActionsTest` 25、`LocalArchiveExtractionTest` 17、`ZipFilesToolExclusionsTest` 1、`ApplyFileOverwriteTest` 6、`TerminalSharedWorkspaceGitTrustTest` 3）。首次组合运行的失败来自并发 Gradle 增量状态、新测试调用未包含内置 `zip_files` 的分类 API、把 `.github` 误匹配为 `.git`、以及 Windows 目录 mtime 延迟；已分别通过串行运行与修正测试夹具排除，非产品行为豁免。
- D-09 Git 语义：协作者在 WSL Ubuntu 26.04（Git 2.53）用 `bubblewrap` 将同一目录双绑定为两种路径、以 `GIT_TEST_ASSUME_DIFFERENT_OWNER=1` 模拟 uid 不匹配：运行生产脚本后 `.gitconfig` 恰 4 条；两拼写下 workspace 根、`workspace/project`、`workspace/team/service/deep` 的 `git status`/`git add -A` 成功；`Download/Other/repo`、`workspace-other/repo` 仍以 exit 128 dubious ownership 拒绝；重复初始化 4 轮仍 4 条；HOME 不可写或 git 失败时无输出且不改变原命令退出码。
- Debug 构建：串行 `:app:assembleDebug --no-daemon --console=plain` 成功（`2m 9s`，`429` 个任务，`46` 执行）；实包 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `572,631,451` bytes、SHA-256 `4bad42802f936d45ef7381313bc4de1432c1111ccfb15506aeab997bc9c85ec0`，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`。包内 `assets/packages/code_runner.js` 与 `extended_file_tools.js` 字节均与对应 `extensions/*.js` 一致。
- 实包审计：`tools/android/audit_android.py`（JDK 27、既有签名锚点）通过，报告 `work\r3-apk-audit.json`；90 个 native 库、ELF/ZIP 16 KB 对齐、V2 签名与证书 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`、JNI/运行时合同均通过，`deviceVerified=false`。首次审计因未指定 JDK 27 报工具链版本不一致，切换环境后通过，未修改工具链或签名配置。
- 文档与门禁：`check_documentation.py --base 387b8c6d45bed9103f9ba71481c139c766ed2aba` 检查 `644` 个文件、`0` 问题；`check_formal_readiness.py --repository . --require-main` PASS；`git diff --check` 与 `cargo fmt --check` 通过。

## 验收边界

- Android 真机复测保持 `verification_pending`：共享存储 FUSE/PRoot 的 uid 0 + owner 10216:1023 现场、真实 WebView PixelCopy/后台锚点及 visualViewport 读值、ToolPkg 实际加载新 `code_runner`/扩展资产、设备上的 Go/Ruby/Node 二进制运行。
- D-08 的 Go/Ruby/Node 信封由生产 JS 的 PTY mock 覆盖正常、非零、超时、编译失败与 file 变体；本机 WSL 只有 Python，未用真实 Linux Go/Ruby/Node 二进制端到端运行。真实 Python 与 C/C++ 编译器失败路径已在 WSL 回归；Rust 和 Go/Ruby/Node 的真实二进制运行仍不能以 mock 代替 Android proot 现场。
- D-02 的静态布局无法覆盖真实页面全部 CSS（浮点、完整 grid、inline 换行、复杂 transform/层叠上下文）；真实页面仍需 `browser:screenshot` 与人工/浏览器交互。
- D-03 的 `require_git(true)` 语义保留：没有 `.git` 标记的普通目录不会因根 `.gitignore` 启用 Git 忽略；仓库内行为已验证。D-04 的 `DebuggerFileSystemTools.zipFiles` 独立 Android shell 压缩分支不在普通 `zip_files` 工具入口内；其委托分支继承修正。
- 本轮不操作设备、远端 CI、生产服务、版本号或已发布附件；未提交、未推送。
