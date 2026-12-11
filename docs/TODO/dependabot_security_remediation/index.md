# Dependabot 安全告警修复

## 2026-12-11 全仓质量与模板依赖修复（主机侧完成，设备待验收）

基线：`main` / `d14cef591518454635f275a02c11492d50fc894b`，开始时工作区干净。
本轮已获完整测试、问题修复、提交与推送授权；不包含设备安装或生产部署。

任务契约与实施计划：

1. 完整执行仓库质量合同中的 Python、Node、Rust、办公运行时、Android 全模块单测、测试代码编译与 Lint；记录失败和跳过原因。
2. 核对用户提供的两份运行日志，修复有证据的错误与重复工作，保留原有功能、数据、版本策略和状态所有权。
3. 逐项核对 GitHub 的 270 条开放告警：涉及 WebToApp 的 18 份模板清单，覆盖 Django、Flask、Echo、Fiber、Laravel 和三个 Vite 示例。
   按官方修复范围更新必要依赖，生成真实锁文件并验证模板；不 dismiss、忽略或删除清单来隐藏告警。
4. 保留导入上游的原始来源哈希，为经过审阅的模板安全修复建立显式补丁记录和篡改回归，确保构建暂存与 GitHub 扫描使用同一实际输入。
5. 修复检查暴露的根因后回归，串行构建最终 Debug APK，核验实际打包内容；审计精确提交清单并核对推送后的远端 ref 与告警状态。

风险与回滚：模板框架升级可能改变运行时最低版本、API 和传递依赖；必须同步消费者和运行说明。
原始快照、补丁来源及 Git 提交保留可追踪性，回滚使用本轮精确提交的 revert。
已有 Lint 历史项只在实际问题解决后裁剪，不新增基线或降低检查标准。
设备、账号、真实网络与生产验收没有执行时保持 `verification_pending`。

### 首轮检查发现

- Python CI 原始 558 项有 4 项失败；Android 主应用原始 5,830 项中有 138 项失败，
  其中 127 项来自同 JVM 中生命周期单例没有释放。以上是首轮失败证据，不代表最终状态。
- 原始 Lint 包含 397 项翻译缺失，以及旧 Android API、权限、线程和资源观察错误。
- 两份日志未出现崩溃、ANR 或错误级别记录。更多功能页首次组合与恢复重复探测 Root/Shizuku，
  现改为仅由 `ON_RESUME` 触发；天气 `CITY_UNAVAILABLE` 来自系统 Geocoder 无结果或异常，
  没有设备现场证据证明已解决，保留 `verification_pending`，不新增备用定位/天气服务。

### 实施与已核验范围

- `KiyoriActivityLifecycle` 只允许当前 Application 注销自己的回调、清空事实与监听器，
  后续 Application 才能注册；同时修正数据库单例测试清理、图片生成任务释放及账号授权夹具。
  浏览器、题库、崩溃脱敏等测试按实际 UI/状态契约修复，保留原有行为断言。
- ToolPkg API 明确拒绝重复的规范化版本范围，防止实现被声明顺序覆盖。
  已有模型记录直接解码，只有缺失/损坏时才构造缺省展示数据，避免无用的资源读取。
- 示例重建实际发现媒体工作台、题库、应用工坊脚本没有同步源码和生产白名单，
  会被正式同步入口当作未规划产物删除。现将原脚本逐字节纳入 `extensions/` 及唯一白名单，
  保持 APK 内脚本原值，并验证 normal/test 两种同步都保留这三个入口。
- 修正 API 26/27 的 socket 关闭、截图 API 版本分支、字节缓冲区、完整版本号、Base64、
  集合及 TLS ALPN 兼容接线；定位/通知权限被撤销时明确返回失败。
  网页截图保留主线程绘制，压缩和写盘移至 IO，并在取消时释放位图。
- 搜索历史项使用完整的 48 dp 点击目标；组合中的资源随语言配置更新，补齐缺失语言资源。
  删除没有生产调用者的 `BrowserSurface.addJavascriptInterface(Any, ...)` 包装，
  具体业务桥继续由原 WebView 入口注册。VPN 服务依据 Android 官方对已配置 VPN 的
  `systemExempted` 资格，局部标注 `ForegroundServicePermission` 例外；保留类型权限声明，
  没有扩大 baseline。该例外的系统运行资格仍需目标设备验收。
- 日志调用统一进入 `KiyoriLogger`，异常进入 Logcat 前也复用既有脱敏器及有界格式化器，
  避免 Android 自动打印原始异常中的凭据。新增真实 Logcat 捕获回归覆盖全部异常重载。
- 架构控制面补记经过审阅的精确依赖与消费者，移除失效登记；同步身份集合、批量日志队列、
  外部 Intent 基类等现有合同。`PendingIntent.getService` 的系统工厂不再被误判为 Service Locator，
  错误导入和未限定调用仍被拒绝。完整 40 项架构检查已通过。

### 模板依赖安全

- Django 使用 `5.2.20`，Gunicorn `27.0.1`；Flask `3.1.3`，Jinja2 最低 `3.1.6`。
  Django 对应的修复范围见 [5.2.20 官方安全说明](https://docs.djangoproject.com/en/5.2/releases/5.2.20/)。
- Echo 使用 `4.16.4`，包括 [重定向漏洞修复](https://github.com/labstack/echo/releases/tag/v4.16.4)；
  Fiber 保持 v2 API 并更新到 `2.52.16`，同步所需传递依赖和真实 `go.sum`。
  Go 模板、下载器及 Mihomo 构建输入统一到带安全修订的 `1.26.12`，
  归档大小与 SHA-256 对照[官方发布记录](https://go.dev/doc/devel/release#go1.26.12)核验。
- Laravel 使用 `12.77.0` 的真实 Composer 锁定结果，PHP 下限同步到 8.2；
  三个 Vite 示例使用修复分支 `6.4.6`，补上原先缺失的根 HTML 入口并实际构建。
  中文、英文、阿拉伯文模板保持依赖一致，说明文字保留各自语言。
- Django/Flask/Echo/Fiber 撤销与新清单不匹配的共享依赖包登记，按原安装 owner 解析新清单，
  不再把旧归档标记为新依赖。原始 `upstream.json` 不变，69 项审阅补丁独立登记来源与结果哈希。
- npm、pip-audit、Composer 本机审计均没有报告漏洞；Go `govulncheck` 没有命中可达漏洞，
  但保留标准库模块级 `GO-2026-7038` 提示（实验性 `encoding/json/v2`，当前模板没有导入/调用）。
  不能把这个结果描述为所有层级告警为零。GitHub 的 270 条原始告警需推送后另行复核。
- 实际页面夹具通过：Django HTML/JSON、Flask HTML、Echo/Fiber handler，
  Laravel 依赖自动加载与 PHP 模板 HTTP 响应。Windows 本机检查不代表 Android 可选运行时现场。
  三种语言的 Go 模板均完成 `GOOS=android GOARCH=arm64 CGO_ENABLED=0` 编译，
  两个 Go 依赖图另按 Android arm64 完成 `govulncheck`，仍只有上述未导入包的模块级提示。
  Django/Flask 英文与阿拉伯文页面也完成实际响应检查。

### 回归进度

本轮证据采集时间为 2026-12-11 至 2026-12-12（Asia/Shanghai）。

- Python CI：560 项通过，10 项按平台/环境条件跳过；办公运行时 287 项通过，Rust 工作区 126 项通过。
- Node：启用实际 `Ubuntu-26.04` WSL 后 373 项中 372 项通过，只跳过需要真实账号的一项。
  ToolPkg 类型检查、MCP 三种传输的 4 项测试和 WebChat 类型检查通过。
- WebToApp 来源、篡改、模板语言锁定及旧共享包退役检查：9 项通过。
- WebChat、扩展示例重建及生产资源同步通过；修复遗漏后 normal 同步解析 56 项，缺失 0。
- 全模块 Android 回归、最终 Debug APK、候选提交与远端核验仍在执行，完成后补充实际结果。

## 2026-11-13 后续修复

基线为 `main` / `9600baee528cea13078baf7130baffce81394d8f`，工作区干净。
用户要求继续修复上一轮暴露的告警和错误，沿用本任务最终提交推送授权。

任务契约：

- GitHub API 实际返回 110 条开放告警：1 critical、52 high、53 medium、4 low，
  全部属于 `libraries/reader/modules/web/package.json` 与 `pnpm-lock.yaml` 的 23 个依赖包。
- 更新必要的直接依赖和传递锁定版本，采用官方公告的修复范围；不通过忽略、dismiss 或删除功能隐藏告警。
- 保留阅读器服务、路径、接口和持久化 owner；重新生成并同步 APK 内 Web 资源，不能只改锁文件。
- 复核本轮 Compose API 弃用及测试 JVM native-access 告警；Anima QNN 诊断必须按实际来源判断，
  不修改封闭后端、不改模型精度/画布/步数，也不把一次成功运行解释为设备稳定性证明。
- 风险为前端依赖兼容、构建输出与打包输入漂移、异步测试时序和上游来源追踪；
  保留原始 provenance，后续修改由 Git 追踪，回滚采用本轮精确 revert。

实施顺序：

1. 核对 GitHub 逐条告警、官方公告和 npm 元数据，定位实际依赖链与打包消费者。
2. 在现有 API/浏览器兼容约束内更新修复版本，重新生成锁文件，处理剩余传递依赖。
3. 运行前端测试、类型检查、生产构建与资源同步；修复自有适配层中可验证的构建告警。
4. 执行相关回归、文档与来源检查，串行标准 Debug APK 构建及两套实包审计。
5. 审阅精确差异后提交推送，复核远端 ref 与开放告警；设备、现场网络及无法当场关闭的问题明确保留待验收。

### 实施与定向证据

- 阅读器前端的 Axios 更新到 `1.21.1`、Vue 到 `3.5.45`、Element Plus 到 `2.14.8`；
  传递依赖同步重锁。Vite 使用原 API 兼容的修复维护分支 `6.4.6`，不引入 Vite 8 的
  Rolldown/Oxc 与默认浏览器基线迁移。TypeScript 保持原 `5.5` 兼容范围。
- ESLint 更新到 `10.14.0`，同步 Vue 插件；对受 GHSA-g3hv-75wg-m249 影响的
  minimatch 7–10 范围定向覆盖到 `11.0.8`，不替换未受该公告影响的 3.x 消费者。
  实际 ESLint 配置加载通过。`pnpm-workspace.yaml` 仅批准已核对的三个安装脚本，
  `packageManager` 固定 `pnpm@12.4.2`，Node engines 与 ESLint 的实际支持范围一致。
- 2026-11-13 的 `pnpm audit --json` 返回全部严重级别 0，394 个依赖的 advisories 为空；
  `pnpm install --frozen-lockfile` 通过。原始 110 条告警快照与审计 JSON 保留在忽略的 `work/`，
  远端告警必须在推送后另行复核，不能用本地审计代替 GitHub 状态。
- `pnpm build` 中的 4 项 Node 测试、Vue 类型检查、Vite 生产构建与实际资源同步通过。
  保留路由懒加载并单独拆分 HTTP 客户端，最大 JS chunk 为 461.19 kB，未提高警告阈值。
  同步脚本已修复“本地构建不复制资源”的旧行为，并测试入口缺失保留旧包、拒绝目录链接、
  替换旧哈希资源及保留同级帮助文件。详细构建合同见
  [阅读器合同](../../doc-src/contracts/legado_md3_reading.md#web-前端构建与打包)。
- Nightmare 自有适配层使用 `LocalClipboard` 的协程剪贴板入口，移除 Kotlin 已证明为真的冗余判定；
  两个本轮 Compose 测试类迁移到 v2 测试调度 API，宿主测试 JVM 显式授权真实 JNI native access。
  来源审计的 1010 个固定文件与 7 项集成脚本测试通过，不修改上游来源锁或封闭后端。

### 保留诊断与现场边界

- 带堆栈的 `work/security-compose-regression-r2-20261113.log` 定位到
  `KspConfigurations` / `KspSubpluginKt.markResolvable` 调用已弃用的 `Configuration.setVisible`；
  AboutLibraries `BaseAboutLibrariesTask.configure` 的 provider 在任务依赖发现阶段读取解析结果，
  触发 AGP 的 `debugCompileClasspath` / `debugRuntimeClasspath` 提前解析提示。
  AboutLibraries 已是当日最新 `15.3.0`。KSP 当前 `2.3.12`，虽然 `2.3.13` 源码删除该调用，
  其[官方发行说明](https://github.com/google/ksp/releases/tag/2.3.13)明确标注并发执行回归，
  因而保留当前版本和可见诊断；不屏蔽警告、不修改插件二进制、不删除许可生成。
- 用户 Anima 日志任务最终成功：FastRPC 域查询回到静态 CDSP，以及 QNN Provider/架构 bucket/
  CFB callback/HTP extension 的能力提示，没有伴随 context、execute 或资源释放失败。
  封闭 SDK 的这些诊断没有经本轮修改消除，也不能据此宣称设备异常已修复。
  新增采样仍需同设备、同 BF16 模型、同 1152×2048、10 步、CFG 1 及相同后处理参数的
  冷/热运行和连续任务证据，才能判断内存、热状态或速度收益。

### Android 回归与交付

- `work/security-compose-regression-r3-20261113.log` 的定向回归成功（4m39s）：
  日志存储 10 项、2×/4× 像素位移与真实剪贴板 1 项、独立全屏 1 项、宿主日志抽屉 11 项，
  共 23 项，0 失败/错误/跳过。v2 测试调度与 native access 变更由本轮实际执行覆盖。
- `check_documentation.py --base 9600baee528cea13078baf7130baffce81394d8f`：608 文件、0 问题；
  正式开发准备检查 PASS，差异空白检查通过。

- 串行标准 `:app:assembleDebug --no-daemon --console=plain` 成功（2m57s，331 个 actionable tasks），
  日志为 `work/security-final-assemble-20261113.log`。产品版本保持 `0.1.0 (1)`，
  标准 APK 大小 693429975 bytes，SHA-256 为
  `81c084577e3ca0df14571af02687864a60b8a8a45046f17b6983106bd777bd5f`。
- `security-nightmare-20261113-audit.json` 与 `security-host-20261113-audit.json`
  实包审计通过：包身份、固定签名、80 个 ARM64 原生库、ELF/ZIP 16KB 对齐、C++ 闭合、
  独立组件和原始 native 字节均核对。宿主审计先显式选择固定 JDK `27+35`。
- `build/reports/android/security-reader-web-20261113-audit.json` 对 APK 中全部 14 个
  `assets/web/vue/` 文件逐一核对源目录及 SHA-256：0 缺失、0 旧包残留、0 字节不符。
  以上报告、测试 XML 归档和 APK 均为本地产物，不进入提交。

2026-11-13 推送实现提交 `2c89115688f694e4c171c003a77ecf0405729a7b` 后，
GitHub 告警 API 重算为开放 0 条，原始 110 条逐条比对均已 `fixed`，未执行 dismiss。
远端 SBOM 中 22 个原受影响依赖包已显示新版本，`js-yaml` 随新依赖树退出，
本地锁文件也不再包含该包；没有通过删除依赖清单或停止扫描消除告警。
远端分支与本地、跟踪 ref 一致，修复与打包证据分开保留。

本轮真实设备与 Web 服务端到端交互仍为 `verification_pending`，未安装 APK、未操作设备、未发布附件。

### 2026-12-12 主机侧收尾验证

- 完整 Android 矩阵最后一轮记录主应用 5,832 项中 3 项失败；根因分别为题库脚本被误归入
  `Academic`、应用工坊 `description.zh` 超过 160 字、以及取消路径在 JVM 单元测试中调用未
  mock 的 `android.util.Log` 造成跨用例串扰。三处已在源码修复。
- 修复后定向复跑 `AcademicPackageContractTest`、`BuiltInPackageMetadataContractTest`、
  `JsJavaBridgeSuspendLifecycleTest`、`JsBridgeErrorAndCancellationTest` 共 16 项，0 失败、
  0 错误。按本轮要求未再重跑完整矩阵与全量 Lint。
- App Studio 打包描述同时收敛到长度上限，题库分类改为 `Utility`，与
  “Academic 只包含五个学术检索包”的既有契约保持一致。
- Nightmare 自有 `kiyori_*` 字符串已核对 `values`、`values-zh/ru/es/ko/ms/id/pt`
  全部对齐（图片生成 17 项、账号 1 项）；`libraries/nightmare/lint.xml` 只对随上游发布的
  第三方资源关闭 `MissingTranslation`，不覆盖宿主自有资源，也不为第三方字符串补造译文。
- `:app:assembleDebug` 通过。实包 `build/android/app/outputs/apk/debug/app-debug.apk`
  大小 546,731,563 字节，SHA-256 `BF908644703CF8B2197EC701930D0ACFBF3AF516CE16F89EEE72351C95622111`；
  `com.kiyori`、`versionName=0.1.0`、`versionCode=1`、minSdk 26、targetSdk 36，
  V2 签名证书 SHA-256 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`。
- 真实设备上的天气/定位、VPN 系统资格与网络现场仍未执行；推送后仍需重新查询 Dependabot
  开放告警数量。以上保持 `verification_pending`。

## 历史修复计划

以下为既有记录，本轮不据此认定其历史验收完成。

- 修复 `apps/web-chat/package-lock.json` 中 `browserslist` 与 `postcss` 的传递依赖告警。
- 将 `tools/mcp_bridge` 的直接 `uuid` 依赖升级到首个修复版本，并重新生成 Android bridge bundle。
- 不修改引导页、libraries/terminal 子模块或无关依赖。

### 历史验收清单

- [ ] 依赖树中不存在受影响版本。
- [ ] WebChat typecheck/build 通过。
- [ ] MCP bridge 编译、ncc 打包及 Android assets 复制通过。
- [ ] Debug APK 构建并审查产物。
- [ ] 提交推送后复核三个 GitHub Dependabot 告警状态。
