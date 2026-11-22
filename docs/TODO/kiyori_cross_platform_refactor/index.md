# Kiyori 跨平台重构实施与验收

> 2026-11-22：用户取消多平台方向，本专项停止后续接管。以下为历史计划与观察证据，
> 不再授权或要求 Flutter 主入口与其他平台开发。现行决策见
> [ADR 0009](../../doc-src/decisions/0009_android_focus_and_flutter_retirement.md)，实施见
> [Android 专注专项](../android_focus/index.md)。保留的 Android Rust 能力继续由现行合同约束。

## 2026-11-22 方向调整与 README 修改依据

- 目标读者：Android 用户与源码贡献者。
- 变更理由：撤回五平台和 Flutter 迁移方向，明确唯一 Android 产品及新的构建入口。
- 权威来源：ADR 0009、本轮 Gradle/Cargo/环境工具实际变更与 Android 专注专项。
- 排版验证：本轮已以起点 SHA 执行文档检查及中英文宽窄屏预览，实际结果在 Android 专注专项记录。
- 双语核对：本轮已核对两版 Android 范围、Rust 保留、历史 hybrid 和安装限制，实际结果在 Android 专注专项记录。

本专项是跨平台阶段状态与恢复的唯一入口。整体重构为**部分完成**：同仓基础链、搜索和
类型化平台端口已有实现。2026-10-18 Android background Responses 已接通共享 Rust 请求编译、
原 HTTP 客户端、Room 提交回执、Rust 流投影及原工具权限/CAS 账本，本地真实 HTTP/Room/工具
集成通过；真实 Android 模型请求与现场仍待验收（DeepSeek 端点协议探针已通过）。数据库和工具执行仍由原唯一 owner 持有，
主 UI parity、其余领域与旧数据覆盖升级没有据此完成。构建成功只证明本机工程基线。

2026-10-09 限定工程整理与主代码交付已完成：`a23d914152ca1f513924362b04a4fe7bf3fc9cce`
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

- [2026-11-22 方向调整与 README 修改依据](#2026-11-22-方向调整与-readme-修改依据)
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

### 2026-10-19 共享用量解析与累计快照接管

- 基线：干净 `main / d7bee36a57b1296c249c6f314cf496b9f5a87879`；上轮拒答与终态修复已提交，
  用量规则迁移尚未实现。本轮继续重构，不提交推送、不操作设备，不改只读参考仓。
- 目标：Android 的 Chat/Responses 实际用量解析与累计合并统一委托 Rust；宿主只保留单请求
  快照与 DTO，Flutter 的已有流投影复用同一解析。不新增数据库、句柄注册表或备用计算器。
- 计划：共享纯投影与快照合并 → JNI/Kotlin 薄适配与坏 details 修复 → 共享夹具与真实 Provider、
  JNI/Windows 回归 → 串行完整 Debug/实包审计 → 回填证据与剩余领域。
- 风险：累计值不能相加，缺失/null 不撤销已上报字段，非空坏值必须覆盖旧值；缓存读写与
  输入总数、推理与输出子集保持一致。空桶不能遮挡另一协议的 details，无效桶不能延续旧命中。
- 回滚点：本轮基线；只回退本轮差异，不改变数据 schema、签名、安装身份或原 Room/权限 owner。
- 验收：精确十进制/上限/别名/零值/拆分与坏块共享回归，真实 HTTP 用量与失败终态，JNI 导出及
  最终 Debug APK。设备、升级、完整 UI 和其余业务领域仍为 `verification_pending`。
- 当前状态：本增量实现与本地验证完成。Rust 122、Android 69、真实 JNI、Windows engine 与
  普通 runner 恢复、Dart analyze、严格 Clippy、审计工具 7 项、架构 m03、正式准备与文档检查
  通过；串行完整 Debug 2m 16s / 240 项任务及实包审计通过。完整摘要和边界见
  [R3 本轮证据](03_r3_evidence.md#2026-10-19-共享用量与累计快照接管)。18 个范围内文件保留为
  原先未提交的改动已纳入语音重做轮次的独立审查和提交交付。2026-10-19 再次通过 Rust 122 项、
  真实 JNI、用量/Room 集成定向 JVM 和 Dart analyze；整体迁移仍部分完成，后续优先推进实际会话恢复与非 background 消费者接管。

### 2026-10-19 Responses 拒答文本显示闭环

- 基线：干净 `main / edf238b1cf96b0d583e582981be80af56ec9e206`，候选卫生/新鲜克隆通过，
  本地、跟踪与远端 ref 一致。整体 Goal 继续 active。
- 缺陷：Rust 可见投影与 Kotlin 非 background/非流式解析未处理 refusal，虽然 Room 已保存，
  对用户可能显示空白。已读取官方 Responses streaming events（2026-10-19），确认 delta
  使用 `delta`，done 使用 `refusal`，不能按普通 text 字段读取或当作 reasoning/工具。
- 方案：在既有投影/兼容解析中呈现供应商拒答原文，处理 part/item/终态完整快照与严格追加，
  保持 writer 确认后才发布、重复不重发、冲突拒绝、失败不执行工具，不新增状态 owner。
- 验收：核心增量/快照/冲突、实际 HTTP→Rust→Room 的可见与落库结果、非流式兼容解析、
  Windows/Dart 消费与最终串行 Debug/实包。回滚用后续修复提交；设备和全量 UI 仍待验。
- 结果：Rust 120 与严格 Clippy、Android 首轮 54 项及混合内容修复后 48 项、Windows 引擎、
  Dart analyze、m03、正式准备均通过；最终串行 Debug 与实包审计通过，拒答与普通正文混合
  时也完整呈现，非流式 incomplete 不会因已呈现内容而跳过失败校验。具体产物和边界见
  [R3 本轮记录](03_r3_evidence.md#2026-10-19-拒答文本可见与持久化闭环)，整体迁移继续进行。

### 2026-10-19 提交热路径重复 JSON 解析收敛

- 基线：干净 `main / ea64cc8b070eba05bb181c4e151495bb6ffa34c6`，本地/跟踪/远端已核对一致。
  持久消息投影增量的新鲜克隆与候选卫生通过，整体 Goal 继续 active。
- 事实与方案：提交层已解析原始事件以检查身份/SHA/序号，却再次把字符串交给协议层解析。
  增加仅供同模块使用的已解析入口，复用同一 Value，保留公开字符串入口、体积预算、顺序、
  终态、错误后关闭和 writer 确认边界，不改变 JNI/FFI/schema 或增加第二状态 owner。
- 验收：两入口完整输出/错误/关闭行为对照、核心回归、实际 Room 链路和最终串行 Debug 实包。
  仅移除重复解析，不引入事件缓存；回滚为后续修复提交。设备和 UI 迁移仍独立待验。
- 结果：Rust 117、严格 Clippy、真实 Room/提交边界 14、Windows 引擎与普通 runner、最终
  串行 Debug/正式 APK 审计通过。具体摘要和验证边界见 [R3 本轮记录](03_r3_evidence.md#2026-10-19-同一提交事件只解析一次-json)。

### 2026-10-19 持久事件投影与提交会话接管

- 基线：干净 `main / 65eafb542de8e2a8a9606fa606255f557c53501e`，上一轮已提交推送，
  本轮继续同一 Goal，保留全部软件逐领域重构范围与最终提交推送授权。
- 源码事实：生产 `persistResponsesEventBeforeEmission` 先让 Rust prepare，再让 Kotlin
  `OpenAIResponsesExecutionState` 独立计算 Room 状态，形成两处事件/生命周期规则；后者只
  持久化 item 快照和工具参数增量，正文/reasoning 的中间增量没有进入 outputItems 投影。
- 实施：将完整持久投影并入既有 `CommittedResponsesStream`，prepare 返回待写快照，
  confirm 只凭唯一 Room writer 的实际回执推进状态；Kotlin 仅保留身份、DTO、事务回调与生命周期。
  Flutter 通过同一 FFI 提交会话读取同一待写快照，不新增数据库、账本或执行 owner。
- 约束与风险：原始 payload/SHA/序号、失败终态先提交、重复不重发、取消/unknown 不推进保持；
  text/tool/reasoning 分段、加密 item、用量与 sparse output index 必须完整保留。
  候选只供 writer，不授予 UI/工具执行权；写失败必须关闭并从已提交账本重建，不继续使用污染的 decoder。
- 验收：核心投影/提交故障、JNI、原 JVM 序列与 Room/HTTP/工具集成、真实 Windows FFI，
  最后串行 Debug 与实际 APK 审计、文档和候选检查、提交推送。实际设备/升级仍独立待验。
- 回滚：以本轮基线和后续修复提交回退，不更改 schema、原数据、安装身份或签名；不保留备用 Kotlin 编译器。
- 当前状态：该增量实现与本地验证完成：Rust 115、JVM 40、androidTest 编译、JNI/Windows 引擎、串行标准 Debug 与正式实包审计均通过；提交 `ea64cc8b0` 已经候选卫生/新鲜克隆验证并推送，观察时 refs 一致、工作区干净。整体迁移仍为部分完成，详细证据见 [R3 本轮记录](03_r3_evidence.md#2026-10-19-持久消息投影接管)。

### 2026-10-19 深度审计与生产编译链收敛

- 基线：`main / d67af2254f3618e0091398d1b4b0b5cff0533726`；接手时 18 个已跟踪文件修改及
  5 个新 Dart 端口全部保留并纳入复核。当前用户授权继续重构和最后全部提交推送；旧阶段的
  “不提交推送”和限定收尾范围仅描述历史。本任务不部署、不操作设备、不改只读参考仓。
- 事实：Flutter 产品入口仍为 `KiyoriFoundationApp`，现有 typed ports/engine probes 并非
  完整业务迁移。Android Responses 仍分段运行 Kotlin feature/prefix 和 Rust 历史/工具/缓存；
  Rust resolver 未包含 Kotlin 已支持的 `gpt-6.1-sol`，统一编译器与生产能力存在漂移。
- 阶段一（审计完成）：保留并复核既有差异与关键调用链，发现 Sol 6.1 能力漂移、双额度参数
  和按参数顺序覆盖显式额度；新增共享回归，未发现可据此宣布整个 UI/领域已迁移的证据。
- 阶段二（实现完成）：Android 实际 Responses 请求一次性交给 Rust 统一编译，Responses 能力
  解析也委托同一 resolver；保留宿主历史装配、工具 schema、配置、HTTP、Room 和权限 owner，
  退出失效的 Kotlin feature/prefix 生产分支；Chat 请求保持兼容。统一编译不再反复编解码整段历史。
- 阶段三（本地通过）：Rust fmt/严格 Clippy/workspace 108 项、共享 Kotlin parity/生产请求、
  真实 JNI、13 类 Android 定向回归（96 通过，1 项真实供应商凭据测试跳过），Flutter analyzer/
  真实 Windows engine 全字段通过且普通 runner 已恢复；详细证据见 R3 本轮收敛记录。
- 阶段四（本地实现与实包闭环）：串行标准 Debug 1m 29s / 240 项任务通过，实际
  APK/旁车/签名/native 审计通过，文档 576 文件零问题、正式准备 PASS。精确 43 文件审查
  排除凭据/产物/检查点；主实现提交 `8eed45514`，日志测试 owner 修正随后提交。候选卫生、
  架构、新鲜克隆与 main 远端 ref 按交付流程核对，最终 refs 以本轮交付回报为准。外部现场继续单列。
- 风险与回滚：统一编译前必须证明模型 profile、用户参数、工具历史、缓存键及 thinking 意图
  一致；失败显式阻止发送，不保留备用编译器。回滚采用本次差异的修复提交，不覆盖既有工作。
  数据 schema、安装身份与签名策略不变；R4 完整领域、主 UI 和其余平台继续按下表逐项推进。
- 恢复：正式 Goal 与私有日记保存基线、决策、文件、命令和下一步；上下文压缩后先读取本节、
  最新 checkpoint 和实时 Git 状态，不以历史构建或日记中的授权代替当前事实。

### 2026-10-18 Rust 工具协调与 R3 可靠性续接

- 目标与范围：保留 `main / a75ebf2cc604f3e178296f1986718dd70076579c` 的全部已有改动，先审计 R3 提交、恢复、取消和 unknown，再实现共享 Rust 工具协调规则和 Android 薄适配；不迁移 UI、真实 handler、权限系统、Keystore 或 Room writer，不提交、不推送、不操作设备。
- 实施阶段：核对唯一 owner → Rust typed 状态与身份规则 → JNI 和原 Room 事务接线 → 拒绝/批准/并发/取消/重启/失败提交回归 → 串行 Debug 构建和实际包审计。影响 `kiyori_core`、`kiyori_runtime_jni`、原执行仓储/工具管理器、原账本 schema 及对应合同/测试。
- 已实现：Rust 纯转换器校验 provider/response/call、canonical 参数及 SHA-256、operation/resource/generation/attempt；原 Room 事务仍是唯一 CAS，提交前的 `execute` 候选不能交给 handler。拒绝权限入原账本；终态重放复用结果；旧 owner 的 running 恢复为 unknown，已完成结果不重跑。JSON 是现有 JNI ABI，Kotlin 边界收窄为固定 Action/Decision/Receipt。
- R3 根因修复：原取消接口仅检查 HTTP 2xx；现在共享核心核对匹配 response 的 `cancelled` 回执，受理或未终结响应保留 `CANCELLING`。工具结果提交失败保留 `UNKNOWN` 与 operationId，完成通知在 Room 成功后发布。
- 数据与回滚：原 `tool_invocation_ledger` schema 25→26 仅加协调元数据；旧 `RUNNING` 转 `UNKNOWN`，其余主键和结果保留。元数据在原事务内惰性补齐；不新增数据库、账本或执行 owner。安装前仍需原备份；回滚采用后续修复及兼容迁移，不能将旧版本程序直接打开 schema 26 当作已支持路径。
- 验收与当前状态：`verification_pending`。Rust workspace 最终 99 项、Android/JNI/Room 定向 76 项、APK 审计工具 7 项通过；JNI 严格 Clippy 通过，core 严格 Clippy 被 9 处既有 lint 阻止，未扩大修改范围。最终 Debug APK 与完整静态审计通过，扩展矩阵、摘要、DeepSeek 实测差异和完整结果见 [R3 证据](03_r3_evidence.md#2026-10-18-工具调用协调器与取消回执)。Android 权限 UI、Keystore、实际进程终止重启、覆盖升级、真实模型在 Android 的整链与远端 CI 单列待验收。

### 2026-10-19 Rust 严格质量收口

- 目标与范围：在不改变请求、Responses 流、工具组或唯一 Room/权限 owner 语义的前提下，清除 Rust workspace 严格 Clippy 的剩余既有诊断；同时复核 Android R3 的 Room 提交屏障与 JNI 主机 ABI。
- 实现：`request_compiler`、`responses`、`responses_request` 和 `responses_tools` 仅做等价 Rust 2024 let-chain、`strip_prefix`、`derive(Default)` 与结构整理；搜索测试夹具使用固定数组分块 API，避免依赖已弃用的常量 `chunks_exact_mut` 建议。新增 `kiyori_ffi::coordinate_tool_invocation` 与重新生成的 FRB/Dart 绑定，Flutter 以 `ToolInvocationPort` 和 `ToolInvocationAction` 通过类型化方法复用同一无状态工具调用规则，仍不接管权限 UI、Room 或真实 handler。未新增依赖、未放宽 lint、未改变 schema 或运行时 owner。
- 追加 `ResponsesRequestPort` 类型化 Flutter 编译端口，覆盖 provider contract、模型能力投影、deferred tool count、tool search 标记和协议版本拒绝；生成 FRB API 保持兼容导出，Rust 仍是请求规则唯一 owner。
- 本地证据：`cargo fmt --all --check`、`cargo clippy --locked --workspace --all-targets -- -D warnings` 通过；`cargo test --locked --workspace` 为 core 80、FFI 8、runtime JNI 1、search 16，共 105 项通过。Android 定向 `:app:testDebugUnitTest`（RustResponsesRoomToolIntegrationTest、OpenAIResponsesSubmissionFaultInjectionTest、ResponsesCompilerSharedParityTest、ProviderExecutionSequenceTest、AppDatabaseToolCoordinatorMigrationTest）成功；真实 JVM JNI `-Xcheck:jni` Unicode/NUL/孤立代理项/长度/HTTP/工具发现/缓存/提交句柄回归成功。
- 当前状态：Rust 本地质量门槛、Flutter FRB 工具协调桥、串行 Debug APK 构建、旁车刷新、正式静态审计与正式准备检查均已完成；R3 真实 Android 权限 UI、Keystore、kill/relaunch、覆盖升级、真实供应商现场与远端 CI 仍为 `verification_pending`。下一步继续推进 R2/R3 的逐消费者接管与 R4 领域切片，保持原权限/Room/handler owner。

### 2026-10-19 R4 记忆算法 Flutter 端口切片

- 目标与范围：把现有 `kiyori_core::memory` 文档分块和图扩展算法接入 Flutter 类型化桥，闭合 UTF-16 偏移、64 位 ID、有限浮点和协议失败边界；不迁移 ObjectBox、MemoryRepository、嵌入、空间权限或记忆 UI。
- 实现：新增 `packages/kiyori_bridge/lib/src/memory.dart`，提供 `MemoryPort`、`MemoryDocumentPlan`、`MemoryGraphRequest`、`MemoryGraphProjection` 等 DTO。图请求使用手工 i64 JSON 编码保留大于 JavaScript 安全整数的 ID；端口只调用既有 `planMemoryDocument`/`projectMemoryGraph`，不缓存事实或建立第二数据源。
- 本地证据：Windows 真实 Flutter engine 报告 `work/cross_platform/windows_core_probe_r4_memory_typed_20261019.json` 通过，`memoryPassed:true`，覆盖中文/emoji UTF-16 `[0,4)`、`9007199254740993` 图 ID、稳定 seed/boost/traversed 结果和协议版本拒绝；探针后恢复普通 runner。Flutter analyzer、文档检查和标准 Android Debug/APK 静态审计继续通过。
- 当前状态：该切片完成本地算法/桥接闭环，但不代表 Android 记忆 UI、ObjectBox 写入、嵌入网络或跨空间授权已迁移；这些仍为 `verification_pending`。下一步继续按完整领域 owner 推进 R4，保持 `MemoryRepository` 为事实与索引唯一 owner。

### 2026-10-19 Flutter Responses 投影端口

- 目标与范围：将已有 Rust Responses 正文/reasoning/usage/tool candidate 投影通过 Flutter 类型化端口暴露；不改 Android HTTP、Room、权限、handler 或持久化事实 owner。
- 实现：新增 `ResponsesStreamPort`、`ResponsesToolStreamPort` 及独立 DTO/枚举；生成 FRB 类型只在适配层内部使用，完成工具列表仍是候选，不授予执行权。`run_windows_probe.py` 的严格报告 schema 同步新增 `responsesProjectionPortPassed`。
- 本地证据：`flutter analyze --no-pub apps/kiyori packages/kiyori_app packages/kiyori_bridge` 无问题；真实 Windows engine 报告 `work/cross_platform/windows_core_probe_r3_responses_projection_port_20261019b.json`（最终复核报告为带 `b` 后缀的新路径）所有字段通过，普通 runner 已恢复。
- 当前状态：Flutter 投影端口本地闭环完成；Android 真实 provider/Room/权限/handler、真实设备、覆盖升级、远端 CI、R4 持久化与 UI 仍为 `verification_pending`。

### 2026-10-19 Flutter Responses 工具投影端口

- 实现：`ResponsesToolStreamPort` 将生成 FRB 的工具候选转换为独立 DTO，并在真实 engine probe 中校验稳定 `outputIndex`、`callId`、名称和参数；端口不授予执行权限。
- 证据：`work/cross_platform/windows_core_probe_r3_responses_tool_projection_port_20261019.json` 的 `responsesToolProjectionPortPassed:true`；探针后普通 Windows runner 已恢复，Flutter analyzer 无问题。
- 边界：工具候选仍需 Android 原权限 UI、operation identity、Room/CAS 账本和真实 handler；设备、升级和远端 CI 继续为 `verification_pending`。

### 2026-10-18 继续 Rust 运行时接入

- 目标：用户已明确本轮以 Android 实际 AI 请求、流式响应、Room 提交和工具执行整条链路为验收范围；Windows 主 UI 和全部领域迁移不属于本轮。先使实际请求复用共享 Rust 编译器，再闭合原网络/提交/工具链路。
- 基线：`main / a75ebf2cc604f3e178296f1986718dd70076579c`，已有模型用量、播放器、番剧、网络与文档等未提交修改全部保留；不提交、不推送、不安装或改变设备。
- 实现：独立 `kiyori_runtime_jni` 薄适配，请求转换、工具发现、缓存键和 HTTP 失败分类委托共享核心；background 请求通过原 Room writer 回执解锁 Rust 流投影，再进入原工具权限/CAS 账本。删除旧 Kotlin 请求转换与缓存 canonical/hash 实现，保留仍服务非 background 端点的响应解析与用量 owner。复用通用 `BuildRustJniTask`，闭合 native/hybrid 打包、宿主 JVM 测试、CI 和实际 APK 审计。
- 验收：Rust core/FFI、真实 JVM/JNI Unicode 与错误边界、全部共享请求夹具与受影响 Kotlin 回归；最后串行 Debug 构建与实际库/签名/身份/16 KB 审计。
- 风险与回滚：严格坏 metadata/超限等请求在提交前明确拒绝，禁止静默回到旧编译器。回滚限于本次代码差异；HTTP、代理、Room、授权与工具账本继续由原 owner 持有，旧数据与设备现场独立验收。
- 状态：`verification_pending`；本地完整链路测试及最终 APK 审计通过，真实模型/Android 现场待验收。原网络、Room writer 与工具账本保持唯一 owner，不将接线表述为数据库或所有平台已迁移。
- 本地证据：补齐零序号后 Rust workspace 89 项测试通过；新增 JNI crate 严格 Clippy（`--no-deps`）通过；真实 JVM/JNI 验证中文、emoji、NUL、null/孤立 UTF-16 代理项拒绝、输入限制、HTTP unknown/重试/过期、工具发现、缓存和会话关闭。最终合并回归 XML 为 36 个 suite、149 项应用测试、0 失败/错误/跳过，另有 1 项构建任务测试通过；APK 审计工具和 CI 路由 28 项测试通过。
- 完整链路：`RustResponsesRoomToolIntegrationTest` 使用真实 loopback HTTP、JNI/Rust、Room、审计事务及原 `ToolExecutionManager`；5 个 provider 事件和游标持久化后输出正文/工具，拒绝权限时不执行，允许后真实计算 `6*7=42`，再次提交同一调用复用账本结果，实际执行总数为 1。模型事件由本地夹具提供，权限决定、handler 注册表和插件目录使用测试替身；执行管理器、Room/审计、CAS 账本及计算器为真实实现，Android Keystore 使用独立临时 JCE 密钥隔离。此证据不包含权限界面、真实密钥或模型供应商验收。
- 修复记录：保留原工具历史/Responses 协议异常类型；Robolectric 首次 SQLite 加载被 JDK 文件系统 SPI 的 SSHD 安全 registrar 跨 classloader 错误遮蔽，测试配置统一 SSHD 的父加载器后真实 SQLite 集成通过。未替换数据库或降低断言。首次错误合并 Gradle 过滤导致测试范围扩大，已取消该次执行，最终使用逐任务过滤范围。
- 协议边界：官方完整 SSE 示例的 `response.created` 从 0 开始，事件参考单例也存在从 1 开始的示例；Rust/Room/恢复 URL 统一允许首条原序号 0 或既有 1，之后严格连续，`-1` 仍仅表示尚未提交。不重编号、不修改 schema。集成夹具使用 0 起始且中间 delta 不携带额外 `response_id`，并阻塞真实 writer 验证提交前无可见输出；顶层错误的有序终态也必须先入 Room 才抛出失败。
- 范围外检查：含依赖的严格 Clippy 报告既有核心 9 处 lint；JNI crate 的独立严格检查通过，没有为此批量改写核心。原生标识清单只适配新增 JNI 装载点和通用构建任务的两个精确库名配置，实际 APK 审计继续检查对应库和符号，不放宽无关架构边界。
- 架构复核：最终检查仅剩既有番剧/设置改动的 4 项依赖错误（`KiyoriBangumiAccountSection` 两项、`AnimeMinePage` 与 `AnimeStoragePage` 各一项）；本轮 JNI 标识错误已消除，没有加入豁免或改写无关功能。新增失败集成用例曾因 `Config.NONE` 缺少产品本地化资源失败，测试仅隔离错误字符串格式后全部断言通过。
- 最终构建：串行 `:app:assembleDebug --no-daemon --console=plain` 成功，3m 7s、240 项任务（27 执行、213 up-to-date）。实际 native Debug 包 `build/android/app/outputs/apk/debug/app-debug.apk` 为 `com.kiyori / 0.1.0 / 1`、591,314,709 字节，SHA-256 `e450b6a637634b7f088caa6270d5a9c08bc09274f4f8c35bf8c084570a454534`；导出旁车已刷新，来源为本节基线加未提交工作区，不能视为已形成候选提交。
- 实包审计：独立 keystore 公共证书锚点 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` 核验成功；71 个 native 库、AI 运行时 7 个 JNI 导出、搜索 JNI/DEX、单 signer/V2、ZIP/ELF 16 KB、唯一 C++ runtime 与动态符号闭合、两份辅助 APK 身份/签名/字节一致性全部通过。报告位于忽略的 `work/rust-refactor-final-apk-audit.json`，`deviceVerified=false`。
- 现场边界：只读 `adb devices -l` 当前无连接目标；未通过 ADB 安装、启动或修改设备。用户反馈该 Debug APK 已在手机安装并使用无明显问题，但电脑端尚未取得设备日志或 UI 现场证据。
- 2026-10-18 真实供应商探针：使用用户临时提供的 DeepSeek 凭据，仅在当前进程内请求 `https://api.deepseek.com/v1/models` 与 `/v1/responses`，未写入仓库、日志或专项记录。模型列表返回 HTTP 200（`deepseek-flash`、`deepseek-v4-pro`）；`deepseek-flash` 的 Responses 非流式请求返回 `completed` 与 `42`，SSE 请求返回 `response.created`、reasoning 增量、`function_call`（参数 `a=6,b=7`）和 `response.completed`；带原始 reasoning item、function call 与 `function_call_output=42` 的续答返回 HTTP 200 和最终 `42`。省略 reasoning replay 时服务端明确返回 HTTP 400，证明真实 DeepSeek thinking 工具回合必须回放 reasoning item；该探针证明供应商协议可用及当前回放合同有真实端点依据，不替代 Android UI、权限界面、Room 现场、Keystore、取消/重启和覆盖升级验收。凭据不在记录中保留。

| 阶段 | 工作与影响范围 | 退出证据 | 当前状态 |
| --- | --- | --- | --- |
| R0 设计与环境 | 正式文档、toolchains、项目激活/预检；最新稳定组合 | 来源/版本/路径准确；原生基线、环境缺项与组合验证可复核 | `completed_local_scope` |
| R1 基础链 | workspace、core/FFI、共享 Dart、Android module、Windows runner、构建入口 | 完整混合 APK，Windows 实际引擎/Rust 调用；Android 桥接现场单列 | `verification_pending_android`；本机构建/引擎通过 |
| R2 原生能力探针 | 文件授权、共享 browser、可见 terminal、资源生命周期 | 人工与桥接/AI 操作同一真实实例；错误、取消、关闭与恢复 | `in_progress`；共享搜索（含 Flutter 类型化 `CodeSearchPort`）、文件/终端/浏览器端口与 Flutter/Rust 工具协调探针通过，真实 AI 授权命令与工作区接管未完成 |
| R3 首条完整流程 | AI/模型/会话/审计、工具授权、资源与执行账本 | 对话→授权→真实工具→可观察产物；旧数据导入与 unknown 恢复 | `in_progress`；Android background HTTP→Rust→Room→原授权/工具账本本地集成通过，DeepSeek Responses 真实协议探针通过；Android 现场和旧数据验收仍 pending |
| R4 逐领域接管 | 浏览器/下载、文件/终端、媒体/文档、知识、扩展、账号/自动化 | 每领域 parity、数据、性能、负路径和旧消费者接管 | `in_progress`；记忆算法/Flutter typed port 已本地闭环，ObjectBox/UI/嵌入与其余领域仍 pending |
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

2026-10-18 用户已恢复开发，并限定先跑通 Android AI→流→Room→工具链路。
当前首要完成该接线的最终包、真实模型端点与 Android 现场验收；同 response 恢复、
写前/写后 unknown、取消、进程重启、重复确认与错误持久化仍须按各自证据等级记录，
不能以本地成功计算替代全部现场故障演练。后续再按用户范围推进逐领域 UI parity 与 Android 主入口。
首个业务 owner 切换必须有数据恢复点、全部消费者与现场验收，不以内部身份页代替首页。
旧持久化、JNI/AIDL 与 launcher 逐契约退出；Apple/Linux 等到对应宿主与准确工具准备后进入。
此前工程整理、双包审计与提交推送轮次已经关闭；当前 Android 链路验收与整体专项分别记录状态。
