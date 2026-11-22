# 跨平台重构验证与交付矩阵

> 历史文档：2026-11-22 被 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [证据等级](#证据等级)
- [阶段验证](#阶段验证)
- [Android APK 审计](#android-apk-审计)
- [产物模式与命名](#产物模式与命名)
- [Windows 运行与包体](#windows-运行与包体)
- [行为与性能基线](#行为与性能基线)
- [规则与检查入口](#规则与检查入口)
- [失败与删除条件](#失败与删除条件)

</details>
<!-- doc-toc:end -->

## 证据等级

每项结论标记静态、单元/进程测试、构建、引擎运行、设备、远端或用户验收。
Rust 返回测试通过、Flutter Widget 测试通过和 APK 打包成功不能代替移动设备原生桥接运行。
阶段结果记录在[专项](../../TODO/kiyori_cross_platform_refactor/index.md)。

## 阶段验证

| 阶段 | 高信号验证 | 阶段退出条件 |
| --- | --- | --- |
| 工具准备 | 官方稳定版本、实际 executable、锁文件、Gradle JVM、SDK/NDK/CMake/MSVC | 版本一致、缺项可见、没有全局漂移/隐式下载预览版 |
| 最小混合接入 | Rust 真实编译、生成绑定、同一 Dart 展示、Android 完整 APK 与 Windows bundle | 绑定/ABI/依赖正确；实际引擎调用与原入口现场仍单独确认 |
| 首个 UI/业务领域 | 现有行为夹具、旧 owner 委托/新 owner 接管、负路径 | 用户/AI 同一事实，相关旧功能与取消/恢复无退化 |
| 数据接管 | 代表性导出/导入、数量/关系/摘要、事务与崩溃恢复 | 无丢失、无重复执行、升级/恢复演练通过 |
| 最终宿主 | 全 Manifest 与外部调用、后台、签名、平台视图与 native | 完整覆盖升级与关键现场能力验收 |
| 其他平台 | 对应 OS 原生构建与实际运行，能力差异公开 | 不能用 Windows 或 Rust target 安装替代平台证明 |

## Android APK 审计

正式入口为 `tools/cross_platform/audit_android.py <apk> --expected-certificate-sha256 <trusted-sha256>`，
hybrid 加 `--foundation`，可用 `--report <新路径>` 保存审计，已有报告不覆盖。
工具按根 `toolchains.json` 和已激活的 SDK/JDK 选择精确版本；身份/版本/min/target 从当前
Gradle 源码声明读取。证书锚点须来自可信基线或 keystore 公钥，不能从待审计包自证。
静态身份、单 signer/V2、ABI、ZIP/ELF、C++ 闭合与关键 DEX/JNI/模式在同一入口核验；
库数量和版本是实际观察，签名和设备为不同证据。CI native lane 复用此工具。
完整命令与历史清理入口见[跨平台工具](../../../tools/android/README.md#apk-审计与历史保留)。

- 串行执行 `gradlew.bat :app:assembleDebug --no-daemon --console=plain`，等待原进程完成，
  不能在超时后重开并发 Gradle。
- 核对标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 的时间、大小、SHA-256。
- `aapt dump badging` / `apkanalyzer` 核对应用 ID、版本、min/target SDK、ABI 和 Manifest。
- `apksigner verify --verbose --print-certs` 检查实际签名，只记录公开证书摘要。
- `zipalign -c -P 16 -v 4` 检查最终 APK；对全部 `.so` 使用 NDK `llvm-readelf` 检查 LOAD 对齐。
- 验证 Flutter Engine、唯一 Rust FFI 库、所有原有引擎与唯一 `libc++_shared.so` 提供者。
  禁止用 `pickFirst` 随机掩盖 C++ runtime 或同名 native 库冲突。
- 检查依赖的 JNI 注册、缺失符号、设备 ABI 与 engine 插件注册。
  预编译库未满足要求时必须记录来源并修复制品，不能仅以新 NDK 版本证明它正确。
- 使用 `tools/cross_platform/check_android_mode.py <apk> [--foundation]` 核对实际 runtime 模式：
  标准包拒绝 Flutter 资产/库，混合包检查 kernel/snapshot 与唯一 Android ARM64 Native Assets
  清单。构建包装入口已接入；直接 Gradle 收尾后单独运行。产品 Flutter 项目模板不计入 runtime。

NDK 新版本默认对齐不能代替预编译输入和最终包检查。
[Android 16 KB 官方说明](https://developer.android.com/guide/practices/page-sizes)

## 产物模式与命名

Android 当前只有一个产品安装身份 `com.kiyori`。标准原生模式与显式 foundation 混合模式
使用同一版本、签名和应用数据；两者是覆盖安装关系，不能作为两个独立应用同时安装。
混合模式包含当前完整 Kotlin 应用及 Flutter/Rust 内部接入，尚未成为完整业务迁移完成的产品。
标准模式用于验证未迁移功能与默认构建入口；双模式检查只在影响混合接线的开发阶段保留。
最终 Android 主入口接管后收敛为单一产品构建，删除失效的过渡模块与模式。

当前 Gradle 标准输出统一为 `build/android/app/outputs/apk/debug/app-debug.apk`。
两种模式串行构建时后者覆盖前者；正在验收的 `work/cross_platform/` 基线是临时迁移/升级证据，
不参与正式构建输入，也不是不同发布渠道。中间历史 APK 按已审阅路径/摘要清单清理，
保留摘要和原观察，不将被清理历史链接宣称仍存在。收尾将默认输出恢复为标准原生模式。
Windows 当前输出为 `build/windows/x64/runner/Debug/`，需保留 exe、DLL 与 data
整个 bundle；尚无正式安装器，也不以单个 exe 作为可移植发行包。

`build_android.py [--foundation]` 成功后调用 `export_android.py` 核验原位 APK，
不复制包、不建立版本/日期/摘要归档、也不写 `latest.json`。
`app-debug.apk.sha256` 与 `build-info.json` 位于 APK 旁，记录实际 aapt 身份、ABI、runtime 模式、
完整 SHA-256、字节数、HEAD/dirty 和构建命令/时间。两模式共用固定路径，后构建覆盖前构建。
失败不更新核验信息；直接 Gradle 重建后旁车可能过期，必须重新生成并核对摘要。
签名/16 KB/设备验收由独立审计负责，metadata 明确标记 exporter 不验证签名或设备。
开发安装包采用工具链固定名称；正式发布命名在发布合同中单独确定。
工作区存在未提交修改时，摘要与导出 metadata 必须记录 dirty 状态和实际 APK SHA-256，
不能只用 HEAD 命名而暗示该提交已完全覆盖构建输入。

各平台遵循同一根输出布局，尚未具备构建入口的平台不创建空占位目录：

| 平台 | 安装包或完整运行目录 | 接线状态 |
| --- | --- | --- |
| Android | `build/android/app/outputs/apk/<variant>/`；AAB 为 `outputs/bundle/<variant>/` | 根 Gradle、受管包装、核验和 CI 均使用该路径；AAB 发布未验收 |
| Windows | `build/windows/x64/runner/<configuration>/` | 受管 CMake 构建；exe、DLL、data 组成完整 bundle，尚无安装器 |
| Linux | `build/linux/<arch>/<configuration>/bundle/` | 路径合同，正式构建入口待接线 |
| macOS | `build/macos/Build/Products/<configuration>/` | 路径合同，需 macOS 宿主接线与验收 |
| iOS | `build/ios/ipa/` | 路径合同，需 macOS、签名及 IPA 导出接线与验收 |

每个变体/配置/架构只保留当前产物；这些维度用于区分实际构建目标，不是历史版本目录。
Android 各 library 的 AAR/中间产物保留在 `build/android/<module>/`，不能混入主安装包目录。
Gradle `clean` 清理根 `build/`。`buildSrc/build`、native `.cxx`、Cargo `target`、Flutter
`apps/kiyori/build` 的内部资产与工具缓存仍遵循各生态契约；Windows 可运行 bundle 已移入根目录。
缓存不作为安装包交付入口，普通构建不清空缓存。已审阅的迁移恢复基线保留独立用途，
旧 `build/artifacts/android` 的复制归档退出当前构建链。

## Windows 运行与包体

使用同一 Dart/Rust 锁文件与 workspace，生成 x64 bundle。
检查 `.exe`、Flutter Engine、FFI DLL、data/assets、插件 DLL 和必要运行库的真实依赖。
在不依赖源码目录/开发 PATH 的进程中初始化引擎并执行 Rust 调用，
验证关闭、日志与句柄释放。Debug 调试运行不能替代 Release/分发包的部署测试。
WebView2 runtime、MSVC redistributable、GPU/编解码与引擎许可证在各能力接入时补充发行合同。

Windows ConPTY 增量使用独立原生测试目标 `kiyori_pty_tests` 与 `--pty-probe-report` /
`run_windows_probe.py --pty` 引擎入口；命令见[跨平台工具](../../../tools/android/README.md)。
原生验证 Unicode、尺寸、自然退出、输出背压与并发关闭；引擎验证真实 channel 的版本拒绝、
并发输入顺序、UTF-8、退出码与 binding settled。输入法、剪贴板、真实键盘及窗口调整
是额外现场层；这些自动证据不能代替 AI 命令批准/账本或 SSH 接管。

## 行为与性能基线

| 领域 | 必须覆盖的边界 |
| --- | --- |
| 壳/UI | 来源 Back、深层/模态、触控与键鼠、字体、明暗、焦点、无障碍 |
| AI/执行 | 流取消、工具闭合、超时/unknown、重启、授权撤销、审计脱敏 |
| 浏览器/文件 | 真实共享实例、导航/弹窗、上传下载、SAF/软链接、路径冲突、恢复 |
| 终端 | 会话复用、尺寸、UTF-8、输出背压、进程树、PTY 关闭、未知结果 |
| 媒体/文档 | Surface/texture lease、后台/音频焦点、保存 unknown、整行翻页、长文内存 |
| 数据 | 旧版本代表性 schema、密钥、损坏/低空间、中断、重复导入、恢复 |

性能先记录同硬件、同数据、同网络的原生基线，再测 Flutter Profile/Release。
采集冷启动、首帧、p95/p99 帧耗时、内存、native/FFI 数据量、文档加载和关闭后资源。
在基线数据缺失前不承诺数值改善，不以 Debug 开销评价最终性能。

## 规则与检查入口

只运行与变化风险有关的检查；新桥接、版本选择与数据迁移需要负路径测试。
不为目录规划编写镜像实现的测试，不机械触发所有 Lint/Release/设备任务。

```powershell
# 文档新增、移动与目录更新
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --write-catalogs
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --base <本轮起点SHA>

# 当前正式准备要求保持有效
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main

# 所有项目修改的收尾：串行完整 APK
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain

# R1 source Add-to-app：同一个主产品完整 Debug APK，仅显式接入内部探针
.\.venv\Scripts\python.exe -B tools/cross_platform/build_android.py --foundation

# Windows：显式新 VS/CMake/SDK，探针与普通 runner 分开构建
. .\tools\cross_platform\activate.ps1 -Platform Windows
.\.venv\Scripts\python.exe -B tools/cross_platform/build_windows.py --probe-report work/cross_platform/windows_core_probe.json
.\.venv\Scripts\python.exe -B tools/cross_platform/run_windows_probe.py --report work/cross_platform/windows_core_probe.json
.\.venv\Scripts\python.exe -B tools/cross_platform/build_windows.py
```

新鲜克隆检查只检查已形成的候选提交；没有提交授权时不把它冒充未提交工作区验证。
本地与 CI 调用同一核心脚本，CI 仅负责对应宿主、缓存与凭据注入。
没有启用或运行远端 CI 前不能宣称远端验收通过。

## 失败与删除条件

构建失败保留首个有效错误、工具路径和版本；已有进程先完成或明确停止后再尝试。
环境/插件不兼容时修复兼容问题，记录不能采用最新稳定版的具体阻塞，禁止静默降低版本。
旧实现删除必须依据调用者已接管、数据恢复点、相关行为和平台验收，
不能依据文件已改名或新页面已显示。
