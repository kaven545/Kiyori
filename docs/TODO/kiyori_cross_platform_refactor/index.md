# Kiyori 跨平台重构实施与验收

本专项是跨平台阶段状态与恢复的唯一入口。整体重构为**部分完成**：同仓基础链、搜索和
类型化平台端口、Rust AI 编译/投影已有实现；真实 HTTP、Room writer、工具执行账本、主 UI
parity 与旧数据覆盖升级尚未接管。双 APK 构建通过只证明本机工程基线。

本轮限定工程整理与主代码交付已完成：`a23d914152ca1f513924362b04a4fe7bf3fc9cce`
经候选树/仓库卫生/新鲜克隆验证后已推送 main，观察时本地/跟踪/远端一致、工作区干净。
本页随后归档收尾结果，不改变已审计构建输入；后续业务重构须新请求。

2026-10-09 新增内测交付：用户要求当前 Android `versionCode` 从 `45` 重置为 `1`，
重建 hybrid Debug APK、提交推送，并更新 `v0.1.0-internal` 文案及安装包。
本轮基线为干净 `main` / `e14dda2beb82effe2221cb9fa2ccac2f4d720f57`；
范围限版本声明、有效文档/测试夹具及本次内测交付，不改写历史构建证据，不操作设备。
计划依次完成版本同步、定向测试、串行完整构建/实际包审计、候选提交检查与推送、远端附件核验。
风险为旧 `45` 安装不能普通覆盖降级；包名和签名保持，回滚用修复提交及保留的旧附件，
不能将卸载重装表述为升级通过。验收要求版本/模式/签名/摘要一致、远端 ref 和附件核验成功；
设备、数据恢复和远端 CI 继续 `verification_pending`。结果记录在[工程交付](04_engineering_delivery.md)。
本次版本重置和内测更新已完成：`8579763d3` 已推送，hybrid APK 正式审计通过，
Release 的新 APK/校验文件、标题与文案读回核验成功，旧附件已替换；本页仅补充交付证据。

2026-10-09 后续用户明确要求全部自有产品版本重置并保持不变，完成构建、提交推送及更新同一内测
Release。本轮基线为干净 `main / f180c70ac4e322bee21cd16ac963f942a4c13803`，terminal 固定
`3563bb08` 不变。范围为无障碍/Desktop 的真实 APK 清单、Shower、自有应用版本策略、安装器内容
比较、构建导出审计和必要文档；第三方软件、Ubuntu、协议/API/schema 与历史证据不重置。
阶段计划：辅助 APK 版本及签名核验 → 更新判断/固定版本负路径 → 定向测试与串行 hybrid 构建 →
实际包审计与候选检查 → 提交推送及 Release 摘要核验。旧辅助签名不具备本机原密钥，使用当前宿主
Debug 密钥重新签名，需重装旧辅助应用；回滚采用修复提交和忽略目录中的原 APK/旧 Release 备份。
现场安装、数据恢复与外部服务保留 `verification_pending`。本轮版本固定与辅助重置、本地测试、完整
架构检查、hybrid/Shower 构建、实际 APK 审计及远端内测交付已完成：源码提交 `62cfda0ef` 已推送，
候选树/新鲜克隆验证通过；Release 同名 APK 与校验文件已替换，服务端大小/SHA-256、下载校验文件和
文案均读回核验一致。证据见[工程交付](04_engineering_delivery.md)。

## 本轮 README 变更说明

- 目标读者：下载内测 APK 或从源码构建的用户，尤其已经安装旧主应用或辅助 APK 的用户。
- 变更理由：版本固定策略及辅助 APK 签名改变影响安装路径，需要在中英文上手入口提示重装限制。
- 权威来源：实际辅助 APK 清单/签名、`AccessibilityProviderInstaller`、构建导出审计与 Android 安装合同。
- 排版验证：以本轮基线 SHA 执行文档检查，568 文件零问题；GitHub GFM 的中英文 HTML 已在 1280 与 390 像素视口预览，版本/安装提示换行正常，候选树链接将在提交后核对。
- 双语核对：两种语言均说明固定版本、SHA-256 构建识别、主应用旧 45 降级与辅助重装限制，并导航同一安装合同和内测入口。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [本轮 README 变更说明](#本轮-readme-变更说明)
- [当前事实与授权](#当前事实与授权)
- [本轮目标、计划与验收](#本轮目标计划与验收)
- [2026-10-10 原生 Release 构建验证](#2026-10-10-原生-release-构建验证)
- [正式权威文档](#正式权威文档)
- [阶段与进入条件](#阶段与进入条件)
- [历史证据与恢复路径](#历史证据与恢复路径)
- [后续接管与停止条件](#后续接管与停止条件)

</details>
<!-- doc-toc:end -->

## 当前事实与授权

2026-10-10 新增 Windows Gradle JDK 自动选择修复，基线
`main / adc0fc9963b20e07c8fe235a4e564e2487dafaf9`。用户要求消除新终端未激活 JDK 导致的首次构建
停止。范围为根 `gradlew.bat`、共用 JDK 选择/激活脚本、入口回归和构建说明；已有 UI 改动保留，
不修改全局 Java、工具版本、产品运行时。用户随后终止另一会话并授权由顶栏任务接管，
本轮完成验证后与顶栏修改一起提交推送；该当前授权取代原会话“不提交推送”的范围。
计划：按唯一版本合同选择准确 JDK → 新进程和错误路径回归 → 等待已有 Gradle 后串行 Debug 构建
并核验 APK。准确 JDK 缺失仍明确失败；Linux/macOS 与 IDE JVM 配置不在本次 Windows 入口范围。
回滚只撤回本轮入口/文档差异，不触及已有 UI 工作。

- 2026-10-10 接管复核：9 项真实 JVM/批处理入口回归与 5 项工具链合同测试通过（14 项、0失败）。
  覆盖缺失/错误/带引号 `JAVA_HOME`、路径空格、准确版本与 build、不依赖 PATH 旧 Java、缺失合同/入口、
  Gradle 参数/失败码保真，以及调用进程环境保持。
- 原会话直接构建已成功自动选择 JDK，随后因未选择完整 Android 环境而缺少 CMake 4.4.4 停止。
  JDK 自动选择不替代 Flutter/Rust/SDK/CMake 的完整环境激活，后者继续由既有 `activate.ps1` 管理。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功，239项任务，
  JDK、native CMake、单启动入口、脚本代理与播放器打包校验通过。
  实际 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，`com.kiyori / 0.1.0 / 1`，
  SHA-256 `0c05874b5590a53bede9795154d3baddb24f7eb5cc72162c6e7cd45f3dde9510`；
  V2签名、4字节/16KiB ZIP对齐与内置辅助 APK 一致性通过。
  [联合顶栏专项](../ui_style_unification/index.md#2026-10-10-普通顶栏右侧图标微调)记录完整本地产物证据；
  设备、IDE/Linux/macOS JVM 和远端 Actions 未以本次 Windows 入口验证替代。

2026-10-09 本轮接手基线：`main` / `854662b42a4d8cbefefdab4b92c50a84b9b7c098`，
已有跨平台重构代码、工具链与文档未提交。用户本轮明确授权工程整理、清理、双模式完整
构建，验收后**全部提交推送**；此授权覆盖附件旧“不提交推送”文字。
历史 Goal 与无人监管持续开发记录不能授权进入下一阶段。本轮结束后停止。

- 原生 Android 仍是唯一主产品，当前安装身份 `com.kiyori / 0.1.0 / 1`，ARM64；历史 `45` 证据保留。
- 默认 launcher 仍为 `com.ai.assistance.operit.ui.main.MainActivity`；稳定 namespace/JNI/AIDL、
  数据格式和签名保持兼容，不全局替换旧命名。
- 显式 hybrid 将 Flutter/Rust 内部探针接入同一个完整宿主；native/hybrid 是覆盖关系。
- Windows 是真实 Flutter 引擎、Rust FFI 和平台基础入口，尚非完整产品桌面 parity。
- `libraries/terminal` 固定 gitlink 与 `D:\10_Project\Kiyori-flutter` 只读参考保持不变。
- Android 首帧/返回/销毁、真实授权/PTY/WebView、旧数据、真实模型/Room 和远端 CI
  保持 `verification_pending`；不因本机验证清除这些边界。

## 本轮目标、计划与验收

| 阶段 | 具体交付 | 验收与风险控制 | 状态 |
| --- | --- | --- | --- |
| 恢复 | 当前 Git、进程、目录与既有改动分类 | 不覆盖已有工作，不并发 Gradle | 已核实 |
| 正式工具 | APK 审计由 work 迁入 tools；CI 复用 | 明确信任证书、身份/模式/ABI/16 KB/符号与错误负路径 | 本地实现/实际审计通过 |
| 产物与目录 | 保留真实迁移基线、清理中间 APK/空 src | 精确路径/摘要清单先存档，干运行与可重复删除 | 已清理并重复验证 |
| 文档 | 本页当前事实，分阶段保留历史来源/失败/摘要 | 同步 catalog/链接，不新增第二状态源 | 已整理，结构/链接通过 |
| 验证构建 | 定向/架构/正式准备，hybrid→native 完整构建与导出审计 | 标准 APK 最后恢复 native；metadata/checksum/latest 一致 | 通过，hybrid→native 已恢复 |
| Git 交付 | 审计全部候选、提交 main、fresh-clone、推送 | 子模块不变，凭据/产物排除，远端 refs 相等、工作区干净 | 主交付已推送并核对 0/0 |

限定影响 `tools/cross_platform`、定向测试/CI、正式构建/验证文档及本专项；保留已完成的
workspace、共享 crates/packages 与原生适配改动，一并验证后提交。不继续 HTTP/Room/tool
接管、主要 Flutter UI、launcher 切换、顶层搬家、依赖升级、安装/设备/部署。
回滚点是本轮起点提交与保留的 R0/R1 APK；已推送修复用新提交，不重写历史。
实际结果、精确清理账目与最终包见[工程整理与交付证据](04_engineering_delivery.md)。

## 2026-10-10 原生 Release 构建验证

- 目标：沿用 `build/android/app/outputs/apk/release/` 生成完整原生 Release，核验身份、签名、ABI 与 16 KB 对齐；版本保持 `0.1.0 / 1`。
- 范围：用户授权准备专用签名密钥，本机私有材料只进入仓库外目录与忽略的 `local.properties`；不提交、推送、发布或操作设备。
- 首次结果：`:app:assembleRelease` 在 Bullet 源码归档校验失败。`master` 已解析到另一提交，而固定 SHA-256 对应 `63c4d67e337017f9d8b298c900e9aabdb69296e7`；本机旧归档哈希独立核对一致。
- 修复：将 Bullet 引用固定到该提交并保留原哈希，不更新依赖。回滚仅需恢复该声明，不清理源码缓存或密钥。
- 2026-10-10 本地证据：CMake 源码缓存测试 2 项通过，正式准备检查 PASS；签名 `:app:assembleRelease` 用时 11m 51s，378 项任务，输出 `app-release.apk`，530,062,927 字节，SHA-256 `c4ee7e8fde48aecf22e912db08aa2e37b6e1fab34dc17d9648df761e13f18f3c`。
- Release 实包核验通过：`com.kiyori / 0.1.0 / 1`、唯一原生 launcher、非 debuggable、ARM64、70 个 native 库、单 signer/V2、ZIP/ELF 16 KB、唯一 C++ runtime、C++ 符号闭合、共享搜索 JNI 与两份预置辅助 APK。证书锚点从 keystore 公共证书独立取得，报告在标准 APK 旁保存 `.audit.json` / `.apk.sha256`。
- 串行 Debug 构建通过：4m 59s，239 项任务；正式 `audit_android.py` 以同一独立公钥锚点核验通过，SHA-256 `1cc58e99cc91e7838bd7451c85dd306ee2d262e43238d0edf57abfcfc6700faa`。文档检查更新页内导航后 570 个文件、0 个问题，两个总目录无变化。
- 验证边界：现有正式审计 CLI 要求 Debug，本轮 Release 使用忽略的局部入口复用其签名/native 检查并严格检查 Release 身份，不修改正式工具的 Debug 断言。设备安装、覆盖升级及正式发行保留 `verification_pending`；本轮未提交推送。

## 正式权威文档

| 主题 | 权威入口 |
| --- | --- |
| 路线与取舍 | [ADR 0008](../../doc-src/decisions/0008_kiyori_flutter_rust_migration.md) |
| 层、领域和平台职责 | [目标架构](../../doc-src/architecture/kiyori_cross_platform_architecture.md) |
| 文件夹、依赖、生成物与命名 | [目录设计](../../doc-src/dev-core/cross_platform_repository_layout.md) |
| 最新稳定版本、环境与宿主 | [工具链准备](../../doc-src/dev-core/cross_platform_toolchains.md) |
| owner、事件、取消、错误、资源 | [运行时边界](../../doc-src/contracts/cross_platform_runtime_boundary.md) |
| 覆盖安装、数据接管、恢复 | [Android 升级](../../doc-src/dev-core/cross_platform_android_upgrade.md) |
| 产物、性能与证据等级 | [验证矩阵](../../doc-src/dev-core/cross_platform_validation.md) |

现有[原生架构专项](../kiyori_architecture_refactor/index.md)保存既有迁移证据，
不与本专项维护第二份跨平台状态。各领域已有 TODO 继续保存其历史现场边界。

## 阶段与进入条件

| 阶段 | 工作与影响范围 | 退出证据 | 当前状态 |
| --- | --- | --- | --- |
| R0 设计与环境 | 正式文档、toolchains、项目激活/预检；最新稳定组合 | 来源/版本/路径准确；原生基线、环境缺项与组合验证可复核 | `completed_local_scope` |
| R1 基础链 | workspace、core/FFI、共享 Dart、Android module、Windows runner、构建入口 | 完整混合 APK，Windows 实际引擎/Rust 调用；Android 桥接现场单列 | `verification_pending_android`；本机构建/引擎通过 |
| R2 原生能力探针 | 文件授权、共享 browser、可见 terminal、资源生命周期 | 人工与桥接/AI 操作同一真实实例；错误、取消、关闭与恢复 | `in_progress`；共享搜索、人工文本端口与平台测试通过，真实 AI 授权命令未接管 |
| R3 首条完整流程 | AI/模型/会话/审计、工具授权、资源与执行账本 | 对话→授权→真实工具→可观察产物；旧数据导入与 unknown 恢复 | `in_progress`；Rust 请求编译/投影/提交确认及原 Kotlin 提交边界已验证，真实 HTTP/Room/工具账本未接管 |
| R4 逐领域接管 | 浏览器/下载、文件/终端、媒体/文档、知识、扩展、账号/自动化 | 每领域 parity、数据、性能、负路径和旧消费者接管 | `planned` |
| R5 Android 主入口 | Flutter runner 接管 Manifest/后台/分享/深链等，移除过渡宿主 | 完整覆盖升级、原生适配归位、失效实现无活动引用 | `planned` |
| R6 其余平台 | Apple/Linux 当日稳定工具准备、实际平台适配与分发 | 对应原生构建/运行、平台能力与限制明确 | `planned` |

R1 的基础探针不能打开或接管现有业务数据库。R2/R3 业务切换必须在对应平台真实能力、
完整 APK 与必要升级演练具备后执行；设备缺失不阻止文档/旁装/静态/本机基础构建。
没有现场证据的业务 owner 不进入生产默认。阶段选择显式固定，不依据失败自动回退。
2026-10-09 用户要求非必要不用 MuMu；现场待验收不阻止独立代码、明确内部接入和本机构建。
使用定向分析与风险相称测试，避免为保持状态而重复运行无新增信号的检查。

## 历史证据与恢复路径

| 阶段 | 证据入口 | 用途 |
| --- | --- | --- |
| R0/R1 | [环境与基础链](01_r0_r1_evidence.md) | 工具链来源、构建兼容修复、最初双包与 Windows 引擎 |
| R2 | [原生能力](02_r2_evidence.md) | 搜索/文件/终端/浏览器/取消/ConPTY 的行为、失败根因及待现场边界 |
| R3 | [AI 核心与导出](03_r3_evidence.md) | SSE/Responses 编译/提交/恢复、原 Kotlin 修复和导出闭合 |
| 本轮 | [工程整理与交付](04_engineering_delivery.md) | 当前审计工具、产物保留、最终验收与提交交付 |

恢复最短顺序：本页 → 本轮证据 → `toolchains.json` 与跨平台工具 README → 目标领域合同。
先核对 Git、进程与模式 `latest.json` 的实际文件，禁止在活构建存在时重开 Gradle。
需要追溯根因才打开对应历史页；其中“正在运行”、Goal active、未提交等是观察时状态。

## 后续接管与停止条件

后续需用户新请求后选择一个完整领域：优先连接真实模型 HTTP、同 response 恢复和
唯一 Room writer 的提交回执，覆盖写前/写后 unknown、取消、进程重启、重复确认和错误持久化；
再接工具权限/CAS 执行账本，最后推进逐领域 UI parity 与 Android 主入口。
首个业务 owner 切换必须有数据恢复点、全部消费者与现场验收，不以内部身份页代替首页。
旧持久化、JNI/AIDL 与 launcher 逐契约退出；Apple/Linux 等到对应宿主与准确工具准备后进入。
本轮工程整理、双包审计与提交推送完成后关闭本轮 Goal，整体专项保持部分完成。
