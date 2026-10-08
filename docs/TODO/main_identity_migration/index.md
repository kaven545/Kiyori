# 原生主项目与 Flutter 身份迁移

2026-10-08（Asia/Shanghai）；状态：本地实现/构建与三仓 Git 交付已验证，现场验收待验证。
此专项是本次迁移的进度与证据入口。
原生恢复唯一主项目；Flutter 暂停功能开发，保留全部实现、历史、锁文件与构建能力。
本轮不进行业务重构、依赖升级、UI 改版、正式发布或跨框架数据转换。

## 基线与计划

| 仓库 | 起点 main | GitHub 数字 ID | 目标 |
| --- | --- | --- | --- |
| 原生 | `6a6af6426c4b11a4fb63eb184a178b452aced49b` | `1307864617` | `Kiyori-CN/Kiyori`、本地 `D:\10_Project\Kiyori` |
| Flutter | `dd90fb4ee8e9652a30a481354d69d7d4ed2cfe9b` | `1400228299` | `Kiyori-CN/Kiyori-flutter`、本地 `D:\10_Project\Kiyori-flutter` |
| terminal | `f260df669cda10d3ae09e60148dd128ebf808db3` | `1359027870` | 保持 `KiyoriTerminalCore`、`libraries/terminal`、`:terminal` |

起点三仓工作区干净、远端 main 同 SHA，private、非 fork、未 archived。
原生仓库 Actions 禁用；Flutter 与 terminal 未配置 workflow。现有 Release 不替换、不新发布。

1. 完成精确身份、调用链、配置与进程调查，仓库外备份 Git 与必要非跟踪输入。
2. 先将 Flutter 根目录改名，再由原生接手 Kiyori；在最终路径完成身份与文档修改。
3. 串行构建原生 APK、Flutter APK/Windows bundle，核对运行身份、数据边界与生成资产。
4. terminal 先提交推送；父仓形成候选提交并验证新鲜克隆。
5. GitHub 先释放 Flutter 的 Kiyori 名称，再由原生接手；每步核验数字 ID，更新 origin 后正常推送。

## 身份映射与验收

| 所有者 | 旧值 → 新值 | 影响文件或所有者 | 验证与回滚边界 |
| --- | --- | --- | --- |
| 原生 | `com.kiyori.android` → `com.kiyori`；Clone → `com.kiyori.clone` | Gradle、host_application_id、Manifest、shortcuts、工具目标 | merged manifest、APK、回归；旧安装数据不覆盖 |
| 原生 | Kiyori Android → Kiyori | 资源、About/help、当前文档 | APK label、多语言资源；Git 修复提交可恢复 |
| 原生 | `kiyori-android://` → `kiyori://` | Manifest、GitHubAuthPreferences、OAuth 说明 | 生产消费一致；外部 OAuth App 由所有者另行登记 |
| 原生 | `com.kiyori.android.*` → `com.kiyori.*` | Intent/Tasker/广播/工作流及示例 | 无错误双注册；外部调用方同步迁移 |
| 原生 | `Download/Pictures/Kiyori-Android` → `Kiyori` | KiyoriPaths、工作区、下载、扩展资产 | 默认值测试；用户指定目录与旧公共文件不搬移 |
| Flutter | `com.kiyori` → `com.kiyori.flutter` | Android namespace/Kotlin/JNI、Apple bundle/test、Linux ID | Android 构建；Apple/Linux 仅静态核对 |
| Flutter | Kiyori → Kiyori Flutter | launcher、窗口、产品元数据 | `KiyoriFlutter.exe`、`Kiyori Flutter.app`、`kiyori-flutter` |
| Flutter | 原私有根与凭据作用域 → 独立产品身份 | OS support directory、Keychain、系统安全存储 | 不自动读取、删除或接管旧作用域 |
| Flutter | 预留 `kiyori://` → `kiyori-flutter://` | 命名设计 | 不额外实现未注册的协议功能 |
| 两父仓 | 原路径和 GitHub 名称 → 表中目标 | 当前脚本、说明、origin、CI/反馈链接 | 最终路径构建与仓库 ID 不变；禁止交换 URL 冒充改名 |
| terminal | 旧父宿主链接与身份 → Kiyori | AGENTS/CONTEXT/README、project_name、SettingsScreen | library 集成构建与可获取 gitlink |

## 兼容与数据边界

- 保留主 `com.ai.assistance.operit` 和终端 `com.ai.assistance.operit.terminal` namespace、
  AIDL/JNI、compatibility 源码、第三方桥、数据库/备份格式、ToolPkg/MCP 与 `.operit/config.json`。
- 原生显式备份导入继续接受历史 `com.kiyori.android` 及 Clone；这些不是当前安装或路由注册。
- Flutter 的 Dart package、Rust crate、内部 FFI 和平台通道保持稳定；它们不占用全局安装身份。
- 终端 files/rootfs/home/tmp 取真实宿主 Context；Shower 的进程、JAR、日志和精确停止边界取宿主包名。
- 原生默认端口 `18093/18094`、`18752/18751`、`12127/12223` 保留；Flutter 当前无生产监听服务。
- companion `com.ai.assistance.operit.provider` 是外部共享服务，只有预置二进制，不伪造包名或安装。
- 包名变化产生新安装。已有 `com.kiyori` 可能是历史原生或 Flutter，必须结合签名、版本、组件和
  APK 判定来源；不得盲目覆盖。旧私有数据、公共文件与用户显式目录不自动搬移。

## README 变更说明

- 目标读者：安装用户及新贡献者，需要辨认唯一主项目、暂停的 Flutter、正确源码与安装入口。
- 变更理由：主次身份、安装包名、公共目录及仓库地址改变，原入口会误导安装与反馈操作。
- 权威来源：本专项用户决策、Gradle/Manifest、KiyoriPaths、GitHub 数字 ID 与身份迁移契约。
- 排版验证：本机 Chromium 本地预览完成 1280 px 与 390 px 的中英文截图审阅；页面无横向
  溢出，所有原生页内目录目标可点击，表格/代码块在自身容器内滚动。远程 badge 未请求；
  此为本地 GFM 等价内容预览，不把自制 CSS 当作 GitHub 线上视觉验收。基线文档检查待候选树复验。
- 双语核对：README.md/README.en.md 的主次定位、两个包名、默认公共根、旧安装来源限制、
  历史附件未替换、构建渠道、导航与反馈 URL 含义一致，未追加业务能力承诺。

## 当前证据与下一门槛

- 三份完整 Git bundle 已在仓库外通过 verify；本地配置、受管理 Debug keystore、固定 Android
  libs/jniLibs/models/subpack/pets 输入分别保全。没有修改设备数据。
- 首次目录改名被旧会话占用拒绝；新会话恢复时占用已释放。没有结束未知进程，已按顺序将
  Flutter 改至 `D:\10_Project\Kiyori-flutter`，原生改至 `D:\10_Project\Kiyori`。
  目录切换时三仓 HEAD 未变，terminal gitdir、gitlink 可用；GitHub 已在候选验收后按 ID 切换。
- 原生 formal readiness、架构 m03 全量检查通过；身份/检查器/FFmpeg 38 项、架构回归 116 项、
  资产同步与文档回归 35 项通过，文档检查 552 文件、0 问题。
- 活动身份、路径、OAuth/action、五平台 Flutter 配置与凭据边界已修改；桥接 5 文件生成检查一致。
  派生 CMake/Flutter 缓存移至仓库外备份重建；锁文件和固定第三方制品保持原值。
- Flutter 首轮完整验证发现长标题布局和测试时序问题，已完成 20 项定向复验；完整
  `verify.ps1 -WindowsIntegration` 退出 0：Rust 236 通过/3 忽略，应用 692 通过/17 跳过，
  平台 18 通过，桥接 22 通过/1 跳过，Windows 引擎 5 通过；fmt/Clippy/analyze 通过。
  记忆工具 TS 与生成 JS 的历史漂移已闭合，
  重新生成的 JS 和预置资产与迁移前 blob 完全相同，没有删减已有能力。
- 原生最终路径 `:app:assembleDebug` 退出 0（13m35s）；`:terminal:assembleDebug` 通过。
  14 类受影响 JVM 共 157 项通过，0 失败/错误/跳过。首轮测试查询被迁移成重复输入，
  已恢复两条不同查询的原场景后完整复跑，未改变解析器行为或降低断言。
- 原生实际 APK 与 merged manifest 的包、组件、authority、权限、action、scheme 和进程一致；
  Kiyori / `com.kiyori`，0.1.0(45)，minSdk 26 / targetSdk 36，arm64-v8a，V2 签名，
  ZIP 与全部 native PT_LOAD 的 16 KiB 检查通过。Clone merged manifest 为
  `com.kiyori.clone`；测试包为 `com.kiyori.test`，instrumentation 指向 `com.kiyori`。
- Flutter 普通 Android（317.6s）与 Windows（18.2s）构建均退出 0；实际 APK 为
  Kiyori Flutter / `com.kiyori.flutter`，0.1.0(1)，minSdk 24 / targetSdk 37，arm64-v8a。
  两 APK authority、permission 无交叉，Flutter 未注册原生/预留 scheme；JNI 新入口存在。
- 两 APK 为 V2 Debug 签名，证书 SHA-256 均为
  `e72ad950d07adbedfb9c909c48d922fddb3560677012da79b686a127867ae902`；签名相同不授权覆盖旧安装。

| 本轮最终产物 | 字节数 / 文件数 | SHA-256 |
| --- | --- | --- |
| 原生 `apps/android/build/outputs/apk/debug/app-debug.apk` | 579786224 bytes | `11fa5334b7dc0a512f1a1be13fa2f539a2216286146fbc59228c43756d772221` |
| Flutter `apps/kiyori/build/app/outputs/flutter-apk/app-debug.apk` | 115386583 bytes | `7ac9ad9a3d64f894000a80f74515ccefa99e06eeab1977f4e9d579efb52dd74f` |
| Flutter `apps/kiyori/build/windows/x64/runner/Debug/KiyoriFlutter.exe` | 完整 bundle 100 文件 | `9c9da69ae28913db30e19bd9cf494caf94e072703d695b6278804d4d64090885` |

- Windows 普通 Dart 入口为 `package:kiyori/main.dart`；DLL/data/kernel 齐全，实际启动显示
  Kiyori Flutter 正常主页并关闭本任务窗口。独立 support 根为
  `C:\Users\admin\AppData\Roaming\Kiyori\Kiyori Flutter`，旧 `Kiyori\Kiyori` 的 4 文件
  字节、摘要与修改时间未变。Apple 17 XML 与 iOS/macOS/Linux 身份配置静态核对通过，未编译。
- README 本轮起点检查 552 文件、0 问题；宽窄屏及双语证据已回填。
- MuMu 只读发现 vmIndex 1 未启动，没有可用 serial；同设备并存为 verification_pending。
- terminal 已提交并正常推送 `3563bb08d35667b39f7cb04231f91d87f3e97bb7`；数字 ID
  `1359027870` 不变，HEAD/origin/main/远端一致、0/0、工作区干净。
- 原生候选 `bf333a20dc7ddeb3579654ccfbfde40ebca26852` 的 hygiene、Markdown 与
  localization 检查均 0 errors/0 warnings，新鲜克隆通过，terminal 按远端固定提交初始化。
  Flutter 候选 `51447fba9853acbc72d96891d3472f8b03e0b449` 的新鲜克隆 foundation 通过。
- GitHub 先将 ID `1400228299` 改为 `Kiyori-flutter`，再将 ID `1307864617` 改为 `Kiyori`；
  两 origin 随即更新并经数字 ID/节点 ID/名称交叉复验，private/nonfork/main/未 archived 保持。
  Flutter 迁移提交已正常推送并同步；原生远端 main 仍为本轮起点 `6a6af6426c4b11a4fb63eb184a178b452aced49b`。
- 原生两次普通 push 被 GitHub 拒绝，精确原因：当前 PAT 没有 workflow scope，不能修改
  `.github/workflows/android-build.yml`。CLI/Git 使用同一既有 repo-scope 凭据；本机无默认 SSH
  私钥或可用 agent，严格 SSH host 校验也未建立。没有丢弃工作流改名、绕过权限、改全局认证、
  启用 Actions 或强推。需要用户在本机补齐 workflow 权限或配置既有相应凭据后再核验和推送。
- 上述为迁移阶段当时的失败记录；原生推送已在同日深度审查中闭合，接续结果见下一节。

## 2026-10-08 深度审查接续交付

深度审查找到同账号既有 keyring 的 workflow 权限；环境 `GITHUB_TOKEN` 的 repo-only
权限曾遮蔽它。本轮只在单次 Git 进程使用现有 keyring，不更改全局认证或增加新凭据。
原生身份提交 `bf333a20dc7ddeb3579654ccfbfde40ebca26852`、迁移记录 `128232a162ed288e10b28158c5af8f2c2652ad5b`
及审查主体 `037da0c3e17e2c4780179812e8cfd804634592f4` 已正常推送 `origin/main`。

观察时原生 HEAD、origin/main 与远端 refs/heads/main 均为 `037da0c3e17e2c4780179812e8cfd804634592f4`，
领先/落后为 0/0、工作区干净；terminal 为 `3563bb08d35667b39f7cb04231f91d87f3e97bb7`，
Flutter 为 `825b43c7101bf2827724f8c141bfd8f52492a74f`，本地与远端一致、tracked 工作区干净。
原生候选的仓库卫生、本地化、Markdown 链接均 0 errors / 0 warnings，新鲜克隆通过。
后续安全修复与收尾提交的最终 ref 见 [深度审查专项](../documentation_system_refinement/index.md#2026-10-08-架构文档与开发状态深度审查)。

本轮保留两仓 private、默认 main、未 archived；更新简介、主页和主题，Flutter 明确暂停。
Actions 仍禁用、历史 Release 没有替换；设备并存、外部 OAuth 登记、Apple/Linux 仍待验证。
迁移备份的 Git 对象、固定输入、本地配置和签名没有唯一副本；正常推送闭合了最后一个 Git
保全条件。实际删除受到执行平台审批拒绝，当前删除数为 0；不能把可删除审核写成已释放空间。

## 回滚

本地反向先将原生 `Kiyori` 改回 `Kiyori-Android`，再把 `Kiyori-flutter` 改回 `Kiyori`；
每步先核对 HEAD、解析路径、目标空闲和进程占用。GitHub 反向同样先释放 Kiyori，再恢复 Flutter
原名，逐步核验数字 ID 并更新各 origin。已推送代码通过新的修复或 revert 提交处理，不重写历史。
Git bundle 仅用于隔离恢复；配置与签名单独保全。设备数据不在 Git 备份范围，不执行自动全局回滚。
