# R0/R1 环境与基础链历史证据

本页保存 2026-10-09 工程整理前的原始观察、失败根因与阶段验收。
当前状态以[专项入口](index.md)为准；正文中的“正在运行”、Goal active、停止与未提交描述均为历史，
不代表当前进程或持续授权。work 中历史 APK 的保留/清理见[本轮整理](04_engineering_delivery.md)，
被清理路径仅用于追溯原摘要，不表示制品仍存在。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [2026-10-09 持续重构增量](#2026-10-09-持续重构增量)
- [R0 检查清单](#r0-检查清单)
- [R1 实施颗粒度](#r1-实施颗粒度)
- [复用审查与领域顺序](#复用审查与领域顺序)
- [关键风险与解决条件](#关键风险与解决条件)
- [2026-10-09 基线证据](#2026-10-09-基线证据)
- [本轮实际验证与交付](#本轮实际验证与交付)

</details>
<!-- doc-toc:end -->

## 2026-10-09 持续重构增量

- 目标读者：从主仓构建 Android 完整宿主、明确混合验证范围和 Windows 当前可用程度的开发者。
- 变更理由：README 未说明已接受的 Flutter/Dart/Rust 路线及实际构建入口；本次按用户要求纠正。
- 权威来源：ADR 0008、跨平台架构/目录/工具链/验证合同，以及实际构建输入与本专项证据。
- 排版验证：文档结构与链接检查 564 个文件零问题；本地 Edge 离线核对中英文 390 px / 1200 px 构建与架构段落，代码可横向滚动，未溢出正文。
- 双语核对：已核对唯一主仓、Android/Windows 优先、Kotlin 过渡宿主和 Windows 基础入口限制，两种语言的目录归属与未完成范围一致。

- 已建立无 token 限制的正式 Goal，私有日记 ID `bd3d46a5-40a4-412a-a9cb-ffc20d90e923`；
  当前分支和 HEAD 保持起点，参考仓和 terminal 工作树干净。
- 原有标准/混合 APK 摘要复核与前轮记录一致；本次 Android 环境检查 `ready=true`。
- 在用户追加非必要不用 MuMu之前，核实唯一实例中原生 `com.kiyori / 45` 与候选同签名，
  保留原 APK 并 replace 安装混合包，没有清数据；首帧、返回和数据完整性未证明，保持待验证。
  不继续模拟器操作；已把效率与 MuMu 限制写入 AGENTS。
- `kiyori_platform` 新包已接入 workspace 与共享页面；类型化只读快照报告实际文件授权、已有
  Browser Runtime 和 Terminal 的会话身份。未绑定的 owner 明确标观察不可用，观察不创建真实会话。
- 内部 Activity 源码在显式混合构建的 app Debug source set 编译，直接委派现有 owner；
  foundation 的 Gradle 子模块只承载合并 Manifest 与 Flutter 依赖，不覆盖原 Debug receivers。
  默认 APK 不编译 Flutter 接入。
- 桥接绑定代际、递增采样序号、关闭中回调、协议/类型漂移、失效会话和缺失宿主保持可观察失败。
  Dart 定向分析通过，8 项定向测试全部通过；最终混合构建通过，5m 58s、292 个任务。
- 反向审阅修正两处边界：探针 Manifest 改为 library 标准目录合并，保留原 Debug receivers；
  观察未绑定报告未知，不推断底层引擎未初始化。首次与最终混合编译均通过。
  library sourceSets 在 AGP 新旧 DSL 下的类型转换错误已改用标准布局修复，不降低工具版本。
- Windows 普通 runner 重新构建通过，共享包与 FFI DLL 已打包；本次未重跑不受变化影响的
  R1 Rust 身份引擎探针，不将历史运行证据记为本次新验证。
- architecture `phase=m03` 与正式准备检查通过，未更新或放宽 protected snapshots；
  文档、差异检查通过。标准完整 APK 串行收尾通过，7m 8s、239 个任务。
- 最终混合包保留为 `work/cross_platform/r2-hybrid-debug.apk`，619904586 bytes，SHA-256
  `a334d00741486171b9e84d0f02f43f86c7fbd09a1c29579505d267f4cb04a167`；
  `com.kiyori / 45 / 0.1.0` 与 Debug V2 证书保持一致。71 个 ARM64 native 库的 ELF/ZIP
  16 KB 对齐、唯一 C++ runtime 与 C++ 符号闭合通过；Manifest 中探针与原 4 个 Debug receivers 均存在。
  现场运行、升级数据完整性仍为 `verification_pending`。
- 标准 APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，604665660 bytes，SHA-256
  `2fad4a9cfc48cfb7d162abf8c197f54f01907d810c1cc511a682718f14f4bbd3`；68 个 ARM64 native 库
  ELF/ZIP 16 KB、唯一 C++ runtime 与 C++ 符号闭合通过，安装身份/Debug V2 证书一致。
  实际 DEX 不含 Flutter Engine、探针 Activity 或 channel；原 Debug receivers 保留。
  与本机保留的 `native-latest-debug.apk` 比较，无条目新增/移除，最大压缩大小差为单个 DEX 的 210 bytes。

## R0 检查清单

- [x] 读取项目合同、CONTEXT、现有目录与五份正式准备清单。
- [x] 核对主仓、参考仓、子模块与已有修改；建立可恢复日记。
- [x] 核对官方 Flutter/Dart、Rust、Gradle、Kotlin、AGP、JDK、NDK、Python、CMake/Ninja 稳定来源。
- [x] 完成旧原生基线的串行 Debug 构建与包身份核对。
- [x] 落目标架构、目录、边界、升级、工具链、验证方案与实施顺序。
- [x] 建立准确机器版本合同与实际执行输入一致性检查。
- [x] 最新稳定缺项旁装并验证；保持全局 current/用户环境策略不变。
- [x] Gradle/AGP/Kotlin/JVM、Rust/native、NDK/CMake 和子模块版本统一验证。
- [x] 同一核心的 Android 混合打包与 Windows 引擎调用通过。
- [x] 混合 APK 全部 native、签名与 16 KB 审计通过；标准 APK 收尾记录见下文。
- [ ] 在授权设备验证原入口、混合页返回、覆盖升级与代表性数据。

## R1 实施颗粒度

1. 固定最新稳定 SDK 与机器合同，预检报告真实缺项；不触碰产品数据。
2. 建立最少且有实际消费者的 Cargo/pub workspace、core 与 FFI；复用经审查的参考 hook/模式。
3. 共享 Flutter 基础页从真实 Rust 调用取得结果；Android module/Windows runner 只有启动层。
4. 生成 FFI 并检查版本、输入、确定性；Cargo `--locked` 和单一 pub lock。
5. source Add-to-app 与 Native Assets 实际验证；必要时依据可复现差异评估 AAR。
6. 保留原 launcher 和业务入口，混合页先作为明确的内部验证入口。
7. 完整 APK 与 Windows bundle审计；相应现场通过后才选择首个真实领域迁移。

首个真实 UI 建议选择无复杂引擎、可完整复现的设置/信息领域，先委托原 owner；
最终选择以 R2 的实际依赖与数据核对为依据。不会先将用户首页替换为空壳。

## 复用审查与领域顺序

| 领域/素材 | 参考实现可复用点 | 仍需完整实现/验证 | 依赖 |
| --- | --- | --- | --- |
| Flutter 壳/UI | 页面、主题与输入处理 | 原生来源 Back、首启与全部动作；桌面交互 | R1 与现有 UI 来源契约 |
| Rust 模型/会话 | Runtime/AppStore、流式传输、模型配置 | 旧数据、工具闭合、完整审计/恢复 | 文件与授权端口、存储迁移 |
| 知识/记忆 | 部分知识、关系、索引 | 日记/原文保全、空间/嵌入授权、基线行为 | 核心存储与执行 |
| 扩展/推理/脚本 | adapter、registry 与部分 FFI | 全宿主能力、卸载、权限、任务账本与平台引擎 | 能力端口、执行、native 制品 |
| 浏览器/终端/文件 | 主要复用原生行为、修复、测试 | Windows 引擎、共享实例、真实授权与生命周期 | R2 真实边界 |
| 媒体/文档 | 当前引擎、会话与阅读/办公契约 | 跨平台视图、线程、保存、后台与制品 | 资源模型、引擎与平台插件 |

每次迁入记录来源 HEAD/文件/许可证、保留行为、适配点、锁文件和新测试。
不能把参考仓 status 的历史数字复制为主仓验收，不能迁入私有配置、机器路径、缓存或旧制品。

## 关键风险与解决条件

| 风险 | 发现方式 | 处理与恢复条件 |
| --- | --- | --- |
| 最新版本分别稳定但组合不兼容 | 真实 Gradle/Flutter/Native Assets 构建与生成器调用 | 保留首错和版本；修兼容，阶段不宣称完成，不静默降级 |
| 两个 owner/数据库/真实引擎 | 调用链与资源标识测试 | 强制单一装配；旧客户端同步接管后关闭旧 writer |
| 覆盖安装成功但数据丢失 | 签名/版本/旧数据样本演练 | 事务候选、校验、恢复点与同身份修复包 |
| JNI/namespace/旧标识改名破坏 ABI | exact consumers、Manifest、符号与测试 | 按边界迁移；导入例外明确退出，保留合法来源 |
| Flutter 平台视图/流影响帧时和内存 | 同设备 Profile 与资源释放测量 | 有界更新、原生线程/进程 lease，按测量修根因 |
| 五平台插件范围不足 | 平台能力矩阵与各 OS 实测 | 明确不支持项；Windows/Android 独立 adapter，Apple/Linux按阶段验收 |
| 构建依赖工作区/未记录子模块 | 构建输入与 Git tree 审查 | 禁止 work 作为隐式正式输入，子模块独立交付再固定 gitlink |

## 2026-10-09 基线证据

- 主仓已有文档内容 SHA-256：`885E1673CBA343CE61FEB70A30C5B03154509E806783B3895C0F5A883625E7E4`。
- terminal gitlink：`3563bb08d35667b39f7cb04231f91d87f3e97bb7`；参考仓无修改。
- 原生基线命令：`gradlew.bat :app:assembleDebug --no-daemon --console=plain`，JDK 21、原有 Wrapper，
  `BUILD SUCCESSFUL in 33s`，239 actionable tasks。此记录仅为迁移前比较证据。
- 标准 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`；
  SHA-256 `4d30fa0c52d1d941a273de5e7f478a5336e82a7640476f80f1a95f2595a11159`。
- `aapt dump badging`：`com.kiyori`、`versionCode=45`、`versionName=0.1.0`、min 26、target 36、compile 37。
- 当前风险：Gradle 报弃用特性会影响 Gradle 10；只记录，不升级到未发布主版本。
- 本机受管 `KiyoriAndroid` profile 仍指向旧 `Kiyori-Android` 路径；本轮入口从真实主仓定位，
  不依赖该 profile 构建，也不擅自修改全局 profile。

## 本轮实际验证与交付

本轮正式方案和本机基础接入已验证。阶段状态区分本机证据与 Android 现场；不把探针当成业务迁移。

- Cargo/pub workspace、`kiyori_core`、`kiyori_ffi`、共享 Dart app/bridge、五平台 runner 与过渡 module 已建立。
  当前 Rust 只有无数据副作用的基础身份/协议探针，不是完整业务 Runtime。
- 固定 FRB `2.13.0` 已生成绑定；Rust 核心 2 个测试与 Dart 静态分析通过。
- 用户已完成 Build Tools `18.10.3` 旁装；vswhere 确认正式频道、完整 C++ 组件，MSVC `14.51.36231`。
- 最新 Windows SDK `10.0.28000.2957` 安装在经用户确认的既有 SDK 根目录；安装返回零且未请求重启，
  `rc.exe` 实际版本正确，旧 `10.0.26100.0` 仍在。Windows 实际构建结果另行回填。
- AGP/Wrapper/Kotlin/NDK/CMake/Rust 实际声明已统一为新快照；固定 terminal 通过根公共 DSL
  约束 CMake/NDK，不修改 gitlink 或生成 module 源码。
- 新 NDK 首次暴露 DragonBones 所带 RapidJSON 的 const 成员赋值错误；
  按 [RapidJSON 上游](https://github.com/Tencent/rapidjson/blob/master/include/rapidjson/document.h)
  回补不可变类型禁止赋值的声明，不整包替换 vendor 树或关闭诊断。
- Gradle 官方重定向下载超时后改用官方 direct CDN；同版 `9.8.1` ZIP 的 SHA-256 已核对。
  进程结束后串行继续；不改旧工具全局选择。
- 新 NDK 的 Mihomo parent launcher 源码保持不变，新产物 SHA-256
  `9fa0461cea1b28d0e8492b98489e90993caf91e8f62197efa328c7e80f4a7f8c`
  与 16 KB LOAD 已核验；更新原固定哈希，未删除、降低或跳过打包校验。
- 稳定 Flutter 的 Add-to-app 插件仍调用旧 AGP DSL。使用 AGP 9.4 公开的模块 opt-out，
  仅覆盖 `:app,:flutter`；built-in Kotlin 和其余模块保持默认，不降级版本，不手改生成目录或 SDK。
- Native Assets 使用 crate 内工具链镜像，预检约束与根声明一致；Android 链接器按请求的 API 24
  选择 NDK 30 编译器，与主宿主 minSdk 26 兼容；Windows hook 显式选择新 MSVC/SDK。
- 绑定生成器 `2.13.0` 连续两次输出一致，4 个生成文件的摘要保留在忽略的
  `work/cross_platform/codegen_audit.json`；Dart analyze 为 `No issues found!`。
- Rust 核心 2 个测试通过；工具链/CI 分流定向测试 26 个通过。两份 workflow 由 PyYAML 6.0.3
  解析通过，JDK/Node/Go/Python/Rust/SDK 输入已同步；CMake/Ninja Linux 归档 SHA 已固定。
  远端 CI 未运行；已锁定的播放器 AAR 保留历史来源，其重建 profile 迁入最新 SDK 后须另行验收。
- 最新完整原生构建通过，239 个任务；最后一次 source Add-to-app 混合构建
  `BUILD SUCCESSFUL in 44s`，294 个任务。原 launcher、完整主宿主与业务资源仍在。
- 混合 APK：`work/cross_platform/kiyori-hybrid-debug.apk`，618051789 bytes，SHA-256
  `1de6003bdc1cbff1205b8b1d9baa04f166167348c053bc42323885d11088f973`。
  `com.kiyori / 45 / 0.1.0 / min26 / target36 / compile37`；71 个 ARM64 `.so` 的 ELF/ZIP 16 KB
  检查通过，C++ runtime 唯一且 std C++ 未定义符号在包内闭合。
- 原生和混合 APK 均为 Debug V2 单 signer，公开证书 SHA-256
  `e72ad950d07adbedfb9c909c48d922fddb3560677012da79b686a127867ae902`，与迁移前基线一致。
  静态身份/证书证据满足本机覆盖升级的必要条件；真实安装与数据完整性仍未验收。
- 最终标准收尾 `:app:assembleDebug --no-daemon --console=plain`：
  `BUILD SUCCESSFUL in 1m 57s`，239 个任务；标准 APK 576695590 bytes，SHA-256
  `4f7f20b47f9d6ceff4541e05084bafc516225b3073c4b7630eca938b48a9ba48`。
  身份与证书同上；68 个 native 库、ELF/ZIP 16 KB、单 C++ owner 与 std C++ 符号闭合通过，
  默认包不含 Flutter/Rust 基础验证页。混合包另保留到上述 work 路径。
- Windows 最终引擎报告 `work/cross_platform/windows_core_probe_final.json`：真实 Flutter 首帧、
  `Kiyori / windows / x86_64 / protocol1`、不匹配协议拒绝全部通过；随后已重新构建普通入口。
  使用新 Build Tools 18.10.3、MSVC 14.51.36231、SDK 10.0.28000.0、CMake 4.4.4 的实际路径。
- README 中英文各纠正一处 JDK 要求为 27，宽屏/窄屏构建段落渲染已核对；文档结构和目录检查通过。
- 正式准备 `PASS`、架构 `PASS (phase=m03)`；原有 Manifest、持久化/native/protocol 与
  关键 AIDL/Room/ObjectBox/WorkManager/备份快照未更新或放宽。
- 按当前本机显式选定的 `work/office-runtime-20260918-vm` 输入执行办公 APK 审计：
  14 个办公库、177 个资源及其来源/大小/摘要全部符合清单；不修改该既有输入。

APK 现场、覆盖升级、发行签名、Apple/Linux 与远端 CI 均不能由本机基线代替。
不提交、不推送；已有用户文档修改保持独立。
