# Dependabot 安全告警修复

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
