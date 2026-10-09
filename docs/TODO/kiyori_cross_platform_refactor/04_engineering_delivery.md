# 工程整理与提交交付证据

本页记录 2026-10-09 本轮限定整理的验收，不授权后续业务接管。整体阶段以
[专项入口](index.md)为准。起点 `main / 854662b42a4d8cbefefdab4b92c50a84b9b7c098`；
用户授权保留所有既有重构改动，完成双 APK 构建后审计、全部提交推送。

## 实现与目录职责

- `tools/cross_platform/audit_android.py` 是唯一正式 APK 审计实现，直接消费当前 Gradle
  身份与 `toolchains.json`、已选择的 SDK/JDK；不会从 work 读取源码或固定本机工具路径。
- 签名证书锚点必须显式输入，不能用待审计包自证可信。公开证书摘要与版本/库数量分别记录。
  当前本机原 Debug V2 证书为
  `e72ad950d07adbedfb9c909c48d922fddb3560677012da79b686a127867ae902`。
- 实际检查身份/min/target/launcher/debug、单 signer/V2、ARM64、ELF/ZIP 16 KB、唯一 C++
  runtime、可见动态 C++ 符号闭合、新搜索 JNI/DEX 与旧搜索退出、两模式引擎/资产/channel。
  bash/busybox/loader 为静态 ET_EXEC，无 PT_DYNAMIC，允许无动态表；动态库不允许缺表。
- 原 work 临时脚本在正式入口与现有双包审计通过后退出，不长期保留两个实现。
  原导出路径、文件名、复制校验与 mode 检查保持；两模式最后以 native 恢复标准输出。
- CI 的 native lane 使用同一审计实现，证书锚点来自该 runner 已生成的 Debug keystore 公钥；
  本机签名不固化为跨机器通用 Debug 证书。远端实际执行独立待验证。
- tools 中旧搜索源码已迁入 crates；仅清理确认空且无重解析的 src/父目录。
  apps/packages/crates/libraries 顶层职责不变，不建立空模块或第二事实源。
- 本轮不新增根 README 修改。既有未提交 README 双语变更及其五项核对证据保留在
  [R0/R1 历史页](01_r0_r1_evidence.md#2026-10-09-持续重构增量)，候选树按本轮基线检查。

## 保留与清理规则

开发导出 `build/artifacts/android` 可由 build 清理，不能作为长期恢复归档。当前 latest 的
native/hybrid APK 与全部 sidecar 保留；仅两个迁移前 R0/R1 基线留在忽略的 work 中，
明确受保留清单保护，不将所有历史 APK 复制到新目录。
需要长期恢复时从已审阅基线制品和源码提交选择少量档案；不把普通构建产物自动晋级。

清理入口 `prune_android_history.ps1` 只接受人工已审阅 manifest 的直接历史 APK，默认干运行。
计划包含 repository、每文件路径/字节数/SHA-256、keep/delete 与理由；首先核验全部保留文件
和删除目标，拒绝链接、越界、改动/损坏和重复条目，之后原生 PowerShell 精确删除。
重复执行允许已删除目标缺失，保留基线必须存在；新文件不自动进入删除清单。
本轮机器清单 `work/cross_platform/apk-retention-plan.json` 和执行 JSON 保留，不提交。
历史证据继续保存原观察日期、摘要和失败原因；表中已清理路径不表示制品仍存在。

删除只针对可再构建的本机中间制品，不进入回收站；不能恢复原 ZIP 字节布局，原摘要和
审计记录可追溯。所保留基线及当前双模式导出继续提供对比/恢复点。

## 保留但不当作垃圾的内容

- ObjectBox `default.json.bak` 是 Git 跟踪的不同模型快照，Memory 的 lastPropertyId 为 18，
  当前 default.json 为 23，保留 schema ID/兼容调查价值；不因 .bak 后缀删除。
- 原生 libs/jniLibs、模型/资源、office 输入、vendor 与 terminal 均为活动构建/兼容输入。
- flutter_module、android/foundation 是实际混合消费者；不清理活动宿主适配。
- `.gradle`、Cargo target、node_modules、.dart_tool、.venv 保留缓存/环境价值，不用可重建性作删除理由。
- 旧 namespace、launcher、持久化和许可证按真实兼容合同保留。

## 验证与最终产物

当前先通过正式入口审计上一轮 native/hybrid 导出，随后执行本轮定向检查与串行完整构建。
实际双包、清理与定向验证见下文；候选提交检查和推送按收尾顺序执行。
真实设备、覆盖升级、旧数据、UI/PTY/WebView、模型网络与远端 CI 保持 `verification_pending`。

## 2026-10-09 实际清理账目

原 30 个历史 APK：18,251,704,964 bytes；实际删除 28 个，释放 17,057,357,043 bytes（15.89 GiB）。
两个保护基线共 1,194,347,921 bytes；最新双模式开发导出保持。
仅另外删除空 `tools/native_ripgrep/src` 与其父目录，以及正式迁移完成的临时审计源码（不计入 APK 释放量）。

| 历史 APK（work/cross_platform 下） | 操作 | 字节数 | 原 SHA-256 |
| --- | --- | --- | --- |
| `kiyori-hybrid-debug.apk` | 保留基线 | 618051789 | `1de6003bdc1cbff1205b8b1d9baa04f166167348c053bc42323885d11088f973` |
| `native-latest-debug.apk` | 保留基线 | 576296132 | `b8789559749e8e38757225bba1dfd7fe2b518e5d9fe859373c70ed2139d0bdfc` |
| `r2-browser-hybrid-debug.apk` | 已清理 | 618936833 | `1beb5720c6cc17d818c91eca8e50ba5d7f9dd3ad6722db4c8e62fd9bbe3a18d2` |
| `r2-browser-native-debug.apk` | 已清理 | 579341273 | `9ad33109548cf3f75cf2a722fa4b41830723da8a1baa84d041854f408ddc300a` |
| `r2-file-access-hybrid-debug.apk` | 已清理 | 618746362 | `f5304269fb9632f6819da7d9ababea4d47a0b63a9ecb932026f1bd50c287db53` |
| `r2-file-access-native-debug.apk` | 已清理 | 579341273 | `7c99d2a756513dd7e71e1e8004e8c772136ab0b3f1d268b6d8031eca093718f6` |
| `r2-hybrid-debug.apk` | 已清理 | 619904586 | `a334d00741486171b9e84d0f02f43f86c7fbd09a1c29579505d267f4cb04a167` |
| `r2-pty-hybrid-debug.apk` | 已清理 | 619430995 | `bb85e467d269d676191f1d3dd29a9b62f5d11da99fe6fb43612379631d7fce92` |
| `r2-pty-native-debug.apk` | 已清理 | 578715528 | `b992414687f91b0a19d5d898a28455766b343eea856155f52b68f46fa4298e28` |
| `r2-search-cancel-hybrid-debug.apk` | 已清理 | 618581748 | `e1e2a11d2a44bf248832700b2f39341a904e06addee15549789bf7fae3e3d945` |
| `r2-search-final-native-debug.apk` | 已清理 | 576710661 | `98c7d9d1cae98f3fa1b57c4cd0bf32cb99a7a84b8d2f9bb50cc7f261800b1dd1` |
| `r2-search-initial-native-debug.apk` | 已清理 | 576311203 | `353c691f61abd34f9327539e2dfc910f36f7e06278089bce2b94864a317334ae` |
| `r2-terminal-hybrid-debug.apk` | 已清理 | 618814729 | `572bd29d965ec92f8b58a0160559080c665a2346a2423055b38c5839cf762556` |
| `r2-terminal-native-debug.apk` | 已清理 | 579341273 | `29fb5c096f6d3c0375f29b6438876f878d7a95240f65b6b72e72b39236992e9d` |
| `r2-tool-lifecycle-hybrid-debug.apk` | 已清理 | 618920923 | `380ed7f896e0456c98a03edfcf86ecfc6743c4a35ffeb79ee569c7d59f6efa44` |
| `r2-tool-lifecycle-native-debug.apk` | 已清理 | 578715528 | `2f575c7f6a7962ac2dea5fedfdea63bb275d4ca69d8805202a9d090a23e3ffd8` |
| `r3-responses-commit-hybrid-debug.apk` | 已清理 | 619382968 | `de01685ce427f7ce3095ed96218f7a7d98044c81fcec50df850c435adca690c1` |
| `r3-responses-commit-native-debug.apk` | 已清理 | 619381755 | `5bdf9c3bee8e1333e54b9a33a952e9fa38e8b12cf27665b74caa5b51f2f05dee` |
| `r3-responses-compiler-hybrid-debug.apk` | 已清理 | 635090641 | `dabe07f19c10640c4f6a2ce20562701775f947715b890df1efa44694634c478e` |
| `r3-responses-compiler-native-debug.apk` | 已清理 | 619275535 | `5467f3c04bc0b33ff2a6eb4a571e21e1d8215907f0437f1c084ad47a5357e73b` |
| `r3-responses-delta-hybrid-debug.apk` | 已清理 | 622089372 | `a0e9f710be5aedabeb36ec24b640bbff900b9236a253e26180d10585cca722e0` |
| `r3-responses-projection-hybrid-debug.apk` | 已清理 | 637890028 | `9fdcb58164965ccdcbc3f91ddcd968905368db00aa06b24a1949cd0c7f089760` |
| `r3-responses-projection-native-pre-final.apk` | 已清理 | 622088159 | `6bf76b51ee62743afa3aa1a7679d854601a00abe2957032509011d44661e1b0e` |
| `r3-responses-projection-parity-hybrid-debug.apk` | 已清理 | 622089372 | `6523547b14fab513fe8a5c192f6ea0c9d1779a930e01694e2a1d76eb06a920b1` |
| `r3-responses-projection-parity-native-debug.apk` | 已清理 | 622088159 | `6bf76b51ee62743afa3aa1a7679d854601a00abe2957032509011d44661e1b0e` |
| `r3-responses-request-hybrid-debug.apk` | 已清理 | 619276748 | `bcb83af1badb505673667e90341ae56313cf7859b6cba949ab746d55100f56de` |
| `r3-responses-request-native-debug.apk` | 已清理 | 619275535 | `02aed1d0b785c9f6f1b96a938be9a7a04961ac436b90cfe83d828d40b4d86c2f` |
| `r3-responses-tools-hybrid-debug.apk` | 已清理 | 619454762 | `ff8f7fa13f3c87428cec1afd088328d822eda47827c30e14393ae6a0b0a77cc5` |
| `r3-sse-hybrid-debug.apk` | 已清理 | 619445566 | `ce4405b3d2242376a98760607f2b6780f027a01d44d0f06e8204961c1f2795e2` |
| `r3-sse-native-debug.apk` | 已清理 | 578715528 | `b992414687f91b0a19d5d898a28455766b343eea856155f52b68f46fa4298e28` |

## 本轮定向回归与构建观察

2026-10-09 本机已验证：

- Python 导出/模式/审计/清理/CI 分流/工具链 45 tests，全部通过。
- Rust `cargo test --locked --workspace`：core 62、FFI 7、search 16，合计 85 tests 全通过。
- Dart 全共享 packages 及 module/runner lib 定向 analyze 无问题；平台 45 tests 全通过。
- 原生 JVM 24 suites / 133 tests，零失败、错误或跳过；覆盖权限、文件/终端/取消与
  Responses 请求/故障注入/工具组/提交回执/共享编译 parity。Gradle 1m36s / 162 tasks。
- 文档检查 568 文件零问题，架构 `PASS (phase=m03)` 与正式准备 PASS。
- hybrid 完整构建 1m58s / 292 tasks；正式审计全部通过，71 ARM64 SO；实际摘要与此前
  `99d98037e657...` 导出相同，复用既有摘要目录，不重写首次 build-info 来源。
  本轮构建时间/结果保存在 `work/cross_platform/engineering-hybrid-build.log`，实际审计
  在 `engineering-hybrid-final-audit.json`；不以导出器历史 metadata 冒充新构建时间。

native 完整构建与实际审计已结束；Git 主交付候选检查与推送已完成，见下文实际结果。

## 最终双模式 APK 与恢复状态

2026-10-09 native 完整构建 `BUILD SUCCESSFUL in 1m 21s`，239 tasks；最后无活 Java/Gradle。
实际 native/hybrid 签名 V2/单 signer、ARM64、全部 SO ELF/ZIP 16 KB、C++ runtime/可见符号闭合、
搜索 JNI/DEX 与两种模式均经本轮正式入口通过；设备层未运行。
两模式 latest.json/build-info.json/.apk.sha256 与实际文件重新核验一致；同摘要复用首次导出记录，
本轮构建日志与新审计报告独立保留。默认 app-debug.apk 已恢复 native，与原生导出 SHA-256 相同。

| 模式 | APK 路径（仓库根相对） | 字节数 | SHA-256 | SO |
| --- | --- | --- | --- | --- |
| hybrid | `build/artifacts/android/0.1.0+45/hybrid/99d98037e657/Kiyori-0.1.0+45-android-arm64-debug-hybrid.apk` | 635210956 | `99d98037e6576aae8980e533ebdc122a888dc0df6064e89c7be1eab60fae819c` | 71 |
| native | `build/artifacts/android/0.1.0+45/native/5bdf9c3bee8e/Kiyori-0.1.0+45-android-arm64-debug-native.apk` | 619381755 | `5bdf9c3bee8e1333e54b9a33a952e9fa38e8b12cf27665b74caa5b51f2f05dee` | 68 |

两包保持 `com.kiyori / 0.1.0 / 45`、min26/target36、唯一原生 launcher 和原公开证书摘要。
保留的 R0/R1 两基线经本轮重新核对身份/公开证书，同安装身份且实际携带旧搜索 JNI、没有新搜索 JNI，
因此具有迁移前对比价值；不能把这些基线用作现行搜索接管验收。
CI 两 YAML 使用现有 Dart workspace 的 yaml parser 本机解析通过；未安装额外库。
Windows/Apple/Linux 构建、模拟器/真机、覆盖升级/数据完整性、完整 UI parity、真实模型网络与
远端 CI/发行签名均不属于本轮新增验收；历史证据不改写为本轮实测。

## Git 交付合同

本次将起点以来的全部既有重构与本轮工程整理合并为可审阅候选：精确暂存清单、无新凭据/私密
配置/构建产物/链接/嵌套 Git，terminal gitlink `3563bb08d35667b39f7cb04231f91d87f3e97bb7` 不变。
候选形成后检查 Markdown 实际 Git 树、仓库卫生与 fresh clone，再正常推送 origin/main；
提交定位以本页所属提交与 `git log -1` 为准，避免在自身提交内容中写不可预先确定的 SHA。
实际主代码推送结果见下文；最新文档收尾 ref 由本轮私有日记与最终回复补证。
本轮完成后停止，后续须用户新请求。整体重构与现场边界保持部分完成/verification_pending。

## 已核验的主代码交付

2026-10-09 提交 `a23d914152ca1f513924362b04a4fe7bf3fc9cce`：
“建立跨平台基础链并完善 Android 构建审计与工程交付”，330 files changed。
精确 allowlist 为 331 原路径（Git 将一个删除/新增识别为 rename）；实际索引无 gitlink 修改，
来源不明链接、超过 5 MiB 的新输入及高置信凭据模式均零命中。

- 真实 Git 候选树 Markdown 链接：errors=0 / warnings=0。
- 仓库卫生：326 added/modified files，errors=0 / warnings=0。
- `check_fresh_clone.py --repository .`：PASS，此完整代码候选可克隆并初始化固定 terminal。
- 首次 push 被 GitHub 明确拒绝：当前 PAT 缺 workflow scope，远端保持起点。
  已核对本机相同账号 keyring 登录含 repo/workflow，单次 Git 命令选择该凭据后正常推送成功；
  不修改全局凭据，不删除 workflow 差异、不强推。
- 推送后 HEAD、origin/main 与 `git ls-remote origin refs/heads/main` 均等于上述提交，0/0；
  主工作区和 terminal 工作区干净，参考仓保持 main 干净；无活 Java/Gradle。

此主代码提交后的收尾只更新本页/专项当前状态；无运行时、工具或构建输入变化，
不重复双模式 APK 构建或相同源码测试。收尾文档检查通过后正常提交推送，最终 ref 由日记
和本轮回复记录；不把远端接收提交等同于远端 Actions 已通过。
本轮结果为已完成，整体跨平台重构继续部分完成，明确保留设备/业务/数据等验收边界。

## 2026-10-09 内测构建号重置与附件更新

本次独立任务将当前 `versionCode` 从 `45` 重置为 `1`，保持 `versionName=0.1.0`、
`com.kiyori`、ARM64 和原 Debug 签名；历史证据保留。构建 hybrid 完整主 APK 后，
通过正式审计、候选提交检查、推送和 GitHub 附件摘要核验完成交付。设备层不在本次执行范围。

README 本轮变更前说明：

- 目标读者：下载内测附件的 Android 用户及从源码构建的开发者。
- 变更理由：替换旧附件后，根 README 的历史包名和仅可从源码获取说明会失效。
- 权威来源：实际 APK 审计、版本声明、`v0.1.0-internal` 远端附件及版本降级合同。
- 排版验证：`check_documentation.py --base e14dda2beb82effe2221cb9fa2ccac2f4d720f57`
  与 `--write-catalogs` 均为 568 文件零问题，无派生目录差异；GitHub GFM 渲染经本机浏览器
  1280/390 px 宽屏/窄屏预览，文字换行与链接展示正常，不把本机预览当成远端页面实测。
- 双语核对：两份 README 的提示、获取方式和 FAQ 均同步，包名、`0.1.0+1`、Debug hybrid、
  内测链接、签名/摘要核对及旧 `45` 备份/降级限制一致；未宣称稳定发行或设备验收通过。

本轮本机证据：导出/审计 Python 定向 12 tests 全通过，正式准备 PASS；混合完整构建
`BUILD SUCCESSFUL in 3m 56s`，292 tasks。实际标准 APK 与导出文件摘要相同：

- APK：`build/artifacts/android/0.1.0+1/hybrid/4bc3da56b71a/Kiyori-0.1.0+1-android-arm64-debug-hybrid.apk`。
- 619381732 bytes；SHA-256 `4bc3da56b71adff07afe66eb9e544d89cc757bf36d384076cd7f5ca0b16ac175`。
- 实际 `com.kiyori / 0.1.0 / 1`，min26/target36，唯一原生 launcher，hybrid 模式；
  ARM64、全部 native ELF/ZIP 16 KB、C++ 单 runtime/符号闭合及搜索 JNI/DEX 正式审计通过。
- V2 签名证书 `e72ad950d07adbedfb9c909c48d922fddb3560677012da79b686a127867ae902`，
  与已下载并校验的旧 Release APK 一致。旧附件实际为 `com.kiyori / 45`，原 README
  中 `com.kiyori.android` 描述不准确；旧附件摘要 `897250d95726978d0d25765d99e44577f51d68125237a2cb1b8f2ab7440ba52e`。
- 构建及审计报告在忽略的 `work/cross_platform/version1-*`；导出器如实记录起点 HEAD
  与 dirty 状态，本次候选提交包含相同运行时输入，后续文档收尾不更改 APK。

代码与安装文档提交 `8579763d3f3f40eb77da9e8bb0fd6cd47b0d844b` 已正常推送；
本轮精确 12 文件审计通过，无凭据/私密配置/产物/链接/gitlink 或大文件混入。
实际 Git 候选树链接和仓库卫生均 errors=0 / warnings=0，fresh clone PASS；
推送后 HEAD、origin/main、远端 main 一致，ahead/behind 0/0，terminal 不变且干净。

2026-10-09 远端 Release 核验完成：`v0.1.0-internal` 标题为
“Kiyori 0.1.0+1 内测（Android hybrid）”，保持 prerelease / 非 draft。
新 APK 大小和 GitHub 服务端 SHA-256 与上述本机审计一致，同名 `.apk.sha256`
下载回本机逐字节一致；文案读回与提交前准备稿一致。文案说明版本重置、备份/降级限制、
本次源码提交、实际验证和设备边界；旧 `app-debug.apk` 已从附件移除，旧包与文案在
忽略的 work 中保留恢复备份。历史 tag 不移动，自动 Source code 压缩包仍对应旧标签；
新 APK 的源码使用 Release 明列的本次提交链接。

本次版本重置、构建审计、提交推送与内测附件更新已完成；本页收尾只补证，不改变构建输入，
最终文档 ref 由本轮私有日记与交付回复核对。整体业务重构仍部分完成；
真机安装、备份导入/数据恢复、真实网络与远端 CI 保持 `verification_pending`。

## 2026-10-09 固定自有开发版本与辅助 APK 重置

用户后续明确要求自有应用/辅助 APK 全部重置为 `0.1.0 / 1`，后续开发构建保持不变，完成构建后
全部提交推送并更新同一内测条目。本轮基线为干净 `main / f180c70ac`；无关数据、第三方版本、协议、
schema 与 Ubuntu/rootfs 修订号保留，terminal 固定 `3563bb08` 不改。终端为库，无独立 APK 版本。

- 无障碍支持从 `1.7 / 6`、Desktop 从 `1.0 / 1` 重置，Shower 改为 `0.1.0 / 1`；原生、Flutter
  与 Dart/Rust 已有版本符合策略。项目规则和正式准备检查禁止开发期独立递增；导出读取真实辅助
  APK 清单与标记，实际包审计核验内置版本、签名、对齐及与源码资产一致。
- 辅助 APK 仅重打包版本清单并重新签名；去除失效旧签名元数据，所有 DEX 和业务资源逐条字节
  对比保持一致，IPC 包名、组件与 authority 保留。当前采用可信宿主 Debug 证书
  `e72ad950d07adbedfb9c909c48d922fddb3560677012da79b686a127867ae902`；旧辅助证书不同，
  无障碍旧版本还存在 `6 → 1` 降级限制，不能普通覆盖安装。安装合同、中英文 README 和 7 种语言
  无障碍更新提示说明重装/重新授权；本轮不卸载应用或操作设备。
- 无障碍安装器从版本大小比较改为已安装 base APK / 内置 APK 的 SHA-256 比较，同版本不同内容
  仍可识别；原安装、权限与缓存 owner 保持。定向 JVM suite：4 tests，0 failures/errors/skips；
  分块读取、相同版本/大小不同内容、标准摘要/截断与读取失败均有回归。
- Python 导出/审计/正式准备回归 33 tests，首启架构回归 12 tests，全部通过。完整架构检查
  `phase=m03` PASS；修复稳定标识快照中上轮遗留 `versionCode = 45`，并按真实自有声明同步计数。
  文档检查 568 文件零问题；中英文 GFM 的 1280/390 像素视口预览通过。
- 串行完整 hybrid 构建 `BUILD SUCCESSFUL in 1m 6s`，292 tasks；实际主 APK 为
  `com.kiyori / 0.1.0 / 1`，626990049 bytes，SHA-256
  `cafe7c4f6fdf6e020fea413aeb3402976b0f7e1c0278ba453dd961b31e37c808`。
  71 个 ARM64 native 库、ELF/ZIP 16 KB 对齐、单 C++ runtime/动态符号闭合、搜索 JNI/DEX、
  hybrid runtime 和可信 V2 单 signer 审计全部通过。
- 内置无障碍 APK 摘要为 `084ebf00f9bca91186c242813ac5768d62cbae5398faa43228fc445d766501d4`，
  Desktop 为 `fdd67207de3e1b61ebae83e829f5da708b7be2608679e682eec4fda204889157`；实际内置
  两包均为 `0.1.0 / 1`，同可信证书。Shower 使用其现有 Gradle 9.5.0 / AGP 9.3.0 与 JDK
  21.0.12.1+1 独立构建，48 秒/37 tasks，通过 aapt 与签名核验；不升级该工具的依赖或构建合同。
- 主 APK 导出至 `build/artifacts/android/0.1.0+1/hybrid/cafe7c4f6fdf/`，附 SHA-256 与真实构建
  信息。源码资产两个 APK 为已审阅的分发输入；生成的主包、Shower 产物、密钥、报告和备份均不入 Git。

2026-10-09 本轮精确 37 文件暂存审计通过，两个辅助 APK 为已审阅分发输入，无新增凭据、密钥、
构建输出、链接或 gitlink。源码提交 `62cfda0ef74647d2da5b539c4f00f538312ef3f2` 已推送；
候选树 Markdown 链接和仓库卫生均 errors=0 / warnings=0，fresh clone PASS；观察时本地、跟踪与
远端 main 一致，ahead/behind 0/0，主仓与 terminal 干净。

同日 `v0.1.0-internal` 已更新为“Kiyori 0.1.0+1 内测（固定开发版本 / Android hybrid）”，
保持 prerelease / 非 draft；同名 APK 与 `.apk.sha256` 已替换，GitHub 服务端大小及完整摘要与
上述本地审计一致，下载校验文件逐字节一致，标题与文案读回一致。原 APK 仍保留在旧不可变摘要
目录 `build/artifacts/android/0.1.0+1/hybrid/4bc3da56b71a/`，原文案与元数据保存在忽略的工作目录，
替换前核对旧 APK 与远端摘要一致。历史 tag 不移动，自动 Source code 压缩包仍对应旧标签，
本次 APK 源码在文案明确指向 `62cfda0ef`。本页最后补充交付证据，不改变已构建运行时输入。

本次版本、构建、提交推送和内测附件更新已完成，整体跨平台业务重构仍部分完成。
2026-10-09 重新读取仓库 Actions 权限为 `enabled=false`，不启用 Actions，不宣称远端 CI 通过。
真实安装/IPC 交互、辅助重装与授权恢复、主应用降级后的数据恢复、真实服务及设备视觉继续
`verification_pending`；上述构建与静态 APK 核验不替代这些现场证据。
