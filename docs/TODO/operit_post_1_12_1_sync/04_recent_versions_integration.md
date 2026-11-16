---
status: verification_pending
observed_date: 2026-11-16
---

# Operit 近期版本与加二整合

本轮目标是完整整理最近三个正式版本 `v1.12.0`、`v1.12.1`、`v1.12.2`，
以及 `v1.12.2..7a39941ba` 的最新主线更新，逐项核对 Kiyori 当前实现，
整合所有适用内容。历史已实现能力以当前代码复核，不重复创建运行时或数据所有者。

## 任务合同与冻结基线

- Kiyori：`main@81bb35844ca260ad6c2a26214a6949c60e4c2299`，开始时工作树干净。
- Operit：`upstream/main@7a39941ba`，产品版本 `1.12.2+2`；最近正式标签为 `v1.12.2`。
- 前次审计基线：`v1.12.2@dbf71916fae9750cfdc9f9a774f5a0fee56633fb`。
- 授权：本地代码/文档、必要验证、构建、精确提交及正常推送；终端若有适用修复独立交付。
- 非目标：上游品牌、更新器、公告、签名、发行渠道、远端 Actions 设置及设备安装。
- 兼容：保留产品 `com.kiyori / 0.1.0 / 1`、数据库/偏好/备份、JNI/AIDL、插件身份，
  新能力接入现有网络路由、权限、共享浏览器、模型配置、聊天与审计所有者。
- 回滚：以本轮起点和最终精确提交为单位创建后续修复或 revert，不重置用户工作树。

## 设计与实施顺序

1. **调查**：读取完整发布正文与提交差异；按功能和当前 owner 建立决策矩阵，
   排除已撤销的中间态，区分已有等价实现、需要移植、需要适配及产品不适用项。
2. **基础可靠性**：优先闭合聊天正文读取、流修订、模型服务缓存、MCP 传输与类型、
   终端真实结果、TTS、诊断预算和文件搜索等正确性问题。
3. **能力整合**：插件悬浮窗与 API 版本门禁、市场安装兼容、绘图扩展、滚动与编辑状态等
   统一接入现有 owner；拒绝平行 registry 和静默回退。
4. **验证**：按缺陷运行真实行为回归，核对 TypeScript/JS/资产与公共契约；执行架构、
   正式准备、文档检查，再串行构建 Debug APK 并检查实际身份、签名、native 与资产。
5. **交付**：反向审查范围和失败路径，审计精确候选树，提交并验证候选链接/必要克隆，
   正常推送 `origin/main` 并核对本地、跟踪与远端 ref。

风险在于 Kiyori 已移动包结构并独立改进执行/审计/服务租约，不能整分支合并或整文件覆盖。
普通能力复用现有实现；新增公共 API 以实现和契约为准，不能先改版本号宣称兼容。
设备触控、悬浮权限、Android 8–10 PTY 与真实模型/MCP/绘图服务单独保持
`verification_pending`，自动测试与构建不替代现场验收。

## 更新清单与决策

三个正式版本的更新事项和其后全部 107 个提交已整理到
[完整版本与提交决策](05_versions_and_commit_decisions.md)。2026-11-16 恢复任务时再次
`fetch --no-recurse-submodules --prune upstream`，主线仍为完整提交
`7a39941bad80209973c535046a18195c5da9e647`。

| 功能组 | 本轮适配与现有 owner | 回归与边界 |
| --- | --- | --- |
| 聊天正文与 Hook | `ChatContentDao` 按 UTF-8 BLOB 分块读取正文/变体；`ChatHistoryManager` 读取持久绑定 | 真实 SQLite/JDBC 验证 NUL、跨字节边界和大文本；不改数据库 schema |
| 流式修订 | 三个 Provider、`TextStreamRevisionTracker`、Waifu、前台/后台聊天、HTTP 与 XML 消费者保留绝对修订坐标 | 保留已提交请求不自动重发；安全提交前重试才允许回滚；审计和历史沿用原 owner |
| 模型服务 | `MultiServiceManager` 每次取用核对配置/模型索引，替换服务继续遵循租约释放 | 旧租约不释放新实例；配置变化和失败路径有回归 |
| 子任务 | `SubtaskExecutionState` 与原工具执行管理器组合独立预算、唯一工具会话、禁止嵌套委派和真实结果证据 | 复用原权限、Hook、账本和审计；Java suspend 绑定脚本调用生命周期，取消后不向新执行交付回调 |
| 插件浮窗与 API | 原 ToolPkg/JS 引擎装配浮窗控制器、Android 窗口宿主和每窗口 UI 会话；API 支持至 `1.2.0` | 校验宿主绑定的容器身份；关闭/更新失败可见并保留可重试状态；首渲染失败释放引擎 |
| 市场 | 列表、详情与安装前统一检查 ToolPkg API，保留原产品兼容版本范围校验 | 不先下载或卸载再发现 API 不兼容；不使用 Kiyori 产品版本冒充 Operit 版本 |
| MCP | 原配置/部署/启动链增加 stdio `cwd`；显式 string 保留数字文本；桥接统一传递运行目录 | 本地配置解析、stdio、Streamable HTTP、SSE 回归；不增加协议猜测或静默替换 |
| 终端 | 子模块 nonblocking/poll 输入期限与 Android 8–10 JNI；父仓返回真实超时/非零失败及输出证据 | 保留 Kiyori 原 waitpid、定向会话、命令标记和恢复；子模块独立验证、提交后固定 gitlink |
| 绘图扩展 | 原 OpenAI/Qwen/SiliconFlow/xAI 扩展增加参考图编辑，OpenAI URL 参考图转 multipart，补充输出格式 | 保留插件 ID、配置、密钥发送端点校验；Zhipu 不支持的参数明确拒绝；真实模型调用待验证 |
| UI 与交互 | 原聊天拖动停止跟随；提示词选择/滚动状态；DSL 独立滚动身份；裸 URL；文档编辑高度 | 保留 Kiyori 页面/主题/浏览器 owner；浏览器点击增加稳定几何、iframe、遮挡和 viewport 校验 |
| 传输与诊断 | SSE 客户端断连安全收尾；BLE 完整分片写入；TTS 去内部标签后过滤；ANR 转储预算 | 失败可观察，不记录聊天正文预览；设备 BLE、语音、触控和长时行为待验证 |

已撤回的嵌套文件夹和 Antigravity 实现不移植。品牌年报、更新器、发行渠道及上游 CI
不适用。A2A、分区摘要、APK 逆向独立辅助运行时等与现有 owner 或分发合同冲突的
事项在完整决策表中明确列为不采用；没有把它们算作已整合能力。

## 2026-11-16 恢复计划与当前阶段

已核对用户粘贴记录、现有差异与本轮日记；起点仍为 `81bb35844`，没有提交。
前轮主代码编译与 TypeScript/Node/MCP 检查已有证据，但全量 JVM 首轮有 13 项失败，
后续定向修正尚不足以证明最终树通过。恢复时实施页的“尚未开始”已过时，现按实际证据收口。

1. 复核全量 JVM、终端、浮窗和 Provider 失败路径，修复真实问题后再运行受影响回归。
2. 校验脚本类型、生成资产、架构边界和文档；只更新本轮实际变化的权威契约。
3. 串行构建 Debug APK，独立核对身份、签名、ZIP/ELF 对齐和插件资产。
4. 精确审计终端提交并先推送，父仓更新 gitlink 后审计候选树与新鲜克隆，再正常推送。

终端 HTTPS 认证失败已定位为环境 Token 覆盖有效 keyring。仅在本轮 Git/gh 子进程清除
失效覆盖并调用现有凭据，未改全局配置；已读到终端远端仍为 `0bf2d1768`。

## 验证与交付

以下为 2026-11-16 对本轮最终源码执行的本地证据；日志和 XML 摘要只存于被忽略的
`work/operit_sync/`，不纳入交付树。

| 检查 | 实际结果 |
| --- | --- |
| `:app:testDebugUnitTest :terminal:testDebugUnitTest --no-daemon --console=plain` | `BUILD SUCCESSFUL in 7m 11s`；app 839 suites / 5237 tests，0 failure / 0 error / 14 skipped；terminal 20 suites / 92 tests，0 failure / 0 error / 2 skipped |
| 全部扩展与 Compose DSL Node 回归 | 334 项，318 passed / 0 failed / 16 skipped；跳过的是显式真实服务验证入口 |
| Java 生命周期、版本化 API、终端与子代理定向 Node 回归 | 79 项全部通过；属于上述完整集的相关子集加独立子代理用例，不与完整集简单相加 |
| 三组 TypeScript 检查 | `extensions/tsconfig.json --noEmit`、`tools/compose_dsl/tsconfig.contracts.json`、`extensions/subagent/tsconfig.json --noEmit` 均通过 |
| `npm --prefix tools/mcp_bridge test` | stdio、Streamable HTTP、SSE 及打包桥 4 项通过 |
| 正式准备与架构 | `check_formal_readiness.py --repository . --require-main`、`check_architecture_boundaries.py --repository . --require-main` 通过；架构行为测试 119/119 |
| Compose 生成与扩展同步 | `ci.test.test_compose_dsl_shapes ci.test.test_toolpkg_sync` 19/19；失效的终端单次调用结构断言已按真实执行包装器同步 |
| 文档 | `check_documentation.py --write-catalogs` 与 `--base 81bb35844`，610 文件 / 0 问题；仅 `docs/CATALOG.md` 增加两份专项导航，根 README 未修改 |
| 交付文件审计 | 父仓 190 路径、终端 5 路径；未发现越界路径、运行产物、私钥/Token、非 UTF-8 文件、合并标记或异常大文件；精确暂存 allowlist、Git blob、mode 和子模块引用核对通过 |
| 本地化候选树 | `check_localizations.py --base 81bb35844 --candidate <审计树>`：0 errors / 0 warnings；既有翻译覆盖欠项仅报告，不冒充本轮新增或已修复 |

JVM 跳过的 14 项属于真实 Provider、哔哩哔哩、番剧、模型/文档资产或浏览器现场测试；
终端 2 项真实 Bash/Readline 测试需要 `KIYORI_PTY_WSL_DISTRO`。本轮未设置该环境或
调用真实业务服务，这些项目不是自动通过。

完整 Node 检查曾发现宿主测试夹具缺少新 Java 桥，导致执行结束后异步清理报错；
已让夹具加载生产 Java 桥，而非为生产代码添加跳过清理的回退。修正后完整集 0 failure。

首次 Debug 构建中 `:terminal:assembleDebug` 已执行，但 app CMake 配置因固定 kissfft
归档 HTTP/2 接收中断失败。使用同一原始 URL 的 HTTP/1.1 下载后，归档 SHA-256 与上游
锁定值 `497103e664168ebe39580b757adbe616f6cf85a16572af581ca7bc42d0ab13fd` 一致；只补入
本仓 `.cxx` 缓存，没有修改源码、依赖版本、下载地址或校验规则，随后串行重建。

第二次串行构建 `:app:assembleDebug :terminal:assembleDebug --no-daemon --console=plain`
为 `BUILD SUCCESSFUL in 3m 6s`（344 tasks：35 executed / 309 up-to-date）。实际 APK：

- 标准路径：`build/android/app/outputs/apk/debug/app-debug.apk`；生成时间
  `2026-11-16 19:44:17 +08:00`，大小 `683879578` bytes。
- SHA-256：`aa80ae872403d4b852234c8c5a5dac672286762ad69c099cce9e15f707fe1ac0`。
- 身份：`com.kiyori / 0.1.0 / 1`，`minSdk 26 / targetSdk 36`，native 模式，唯一启动器
  `com.ai.assistance.operit.ui.main.MainActivity`。
- 正式 `audit_android.py` 独立审计通过：以可信历史公共证书指纹
  `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` 为签名锚点，
  V2 签名、ZIP 16 KB、80 个 ARM64 native library 的 ELF 对齐、C++ 动态符号闭合、
  搜索/运行时 JNI、DEX、辅助 APK 身份与签名及资源一致性通过。`deviceVerified=false`。
- 额外逐字节核对 APK 的 54 项生产插件白名单及 `bridge/spawn-helper.js`，与已审阅源码
  或本次确定性生成物一致；无重复 ZIP entry，无额外预置插件。

最终暂存检查发现新增浏览器校验源码末尾多出空行，已只移除该空行。随后再次串行执行
`:app:assembleDebug --no-daemon --console=plain`，为 `BUILD SUCCESSFUL in 1m 37s`
（332 tasks：26 executed / 306 up-to-date）；APK 打包保持 up-to-date，重新核对其 SHA-256
与上述独立审计值一致，没有改变已核验产物。

终端精确暂存 5 个路径，审计后的树为 `99262e1179b12334d344a77313a0d230e95c8742`。
已独立提交并正常推送 `Kiyori-CN/KiyoriTerminalCore/main`：
`e9327c2cac98762dbe3876cdd7483124c091750e`；本地、跟踪与远端 ref 相同，子模块工作树干净。
父仓固定到该 gitlink；终端仓当前为 private、`fork=false`，不改变仓库关系或可见性。

父仓以包含本记录的提交为交付候选；已核对精确 190 路径 allowlist、暂存内容与已审阅
工作文件的 Git blob、文件 mode、敏感内容与 gitlink。候选提交形成后执行
`check_fresh_clone.py --repository .`，再正常推送并独立核对本地、跟踪和远端 ref；
实际提交及最终远端结果由 Git 历史与交付回复确认，不把预期操作写成已通过证据。
没有启用远端 Actions、更新 Release 附件或安装设备。
