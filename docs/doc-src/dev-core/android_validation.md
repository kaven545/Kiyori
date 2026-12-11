# Android 构建验证与交付

本合同适用于唯一原生 Android 产品。方向见
[ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md)，准备见
[Android 工具链](android_toolchains.md)，阶段证据见 [Android 专注专项](../../TODO/android_focus/index.md)。

## 证据等级

静态检查、算法单测、宿主 JNI、Gradle 构建、实际 APK、设备、远端 CI 和发布分别验收。
宿主真实 JNI 能验证跨语言协议，不证明 Android 生命周期、权限和设备安装已通过。
不因取消其他平台清除已有现场待验收项，也不以语言或包大小推断性能改善。

## 产物模式与命名

唯一产品模式为 `native`，标准 Debug APK 是
`build/android/app/outputs/apk/debug/app-debug.apk`。同一变体原位覆盖，
核验工具只在旁边写 `app-debug.apk.sha256` 与 `build-info.json`，不复制历史包。
身份为 `com.kiyori / 0.1.0 / 1`，签名配置、launcher 与兼容 namespace 不因退役改变。

Flutter/hybrid 构建入口已退出；旧参数明确失败。历史 Release 附件必须按其对应提交和摘要
判断，不能当作本轮源码产物。已有模板目录中的 Dart/Flutter 源码是用户开发模板，不是引擎资产。

## 验证入口

```powershell
. .\tools\android\activate.ps1 -HostTests
.\.venv\Scripts\python.exe -B tools/android/check_environment.py --host-tests
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
cargo test --locked --workspace --features kiyori_core/anima-tokenizer
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B tools/android/check_android_mode.py build/android/app/outputs/apk/debug/app-debug.apk
.\.venv\Scripts\python.exe -B tools/android/export_android.py
```

检查与改动风险相称。正式收尾串行执行完整 Debug 构建；定向工程、Rust 和 JNI 测试不能
代替最终包。候选提交形成后再验证 fresh clone，本轮未提交工作区不宣称通过候选提交检查。

## Android APK 审计

```powershell
.\.venv\Scripts\python.exe -B tools/android/audit_android.py <apk> `
  --expected-certificate-sha256 <可信证书摘要> --report <新的报告路径>
```

证书锚点从独立可信基线或 keystore 公共证书取得，不能仅以待验 APK 自证。
审计检查实际身份、唯一 launcher、SDK/ABI、Debug 属性、V2 单签名、辅助 APK 来源、
ZIP/ELF 16 KB、唯一 C++ runtime、动态符号闭合、搜索/协议 JNI 和既有图片运行时合同。
包中不允许 Flutter 引擎、Dart AOT 库、`kiyori_ffi`、Flutter runtime assets 或已退役探针类。
Release 的非 debuggable 与签名条件独立审查，不能直接套用 Debug 审计入口。

## R8 与 JNI 的独立检查

仅 `kiyori.nightly.r8=true` 开启 Nightly 代码压缩与优化。缺省或 `false` 保留
`app-nightly.apk`，其他值拒绝配置。两种 Nightly 均沿用 debug 签名与现有应用 ID，
关闭资源裁剪。Release、Debug 和 Clone 不读取此值决定优化或产物名称。
在独立检出目录使用命令行参数，避免持久化开关。每步检查退出码，不得使用旧产物补齐失败的构建。

```powershell
. .\tools\android\activate.ps1
.\gradlew.bat :buildSrc:test --tests "*NightlyOptimizationTest" --no-daemon --console=plain
.\gradlew.bat :app:assembleNightly "-Pkiyori.nightly.r8=true" --no-daemon --console=plain
$optimizedApk = 'build/android/app/outputs/apk/nightly/app-nightly-r8.apk'
$mapping = 'build/android/app/outputs/mapping/nightly/mapping.txt'
.\.venv\Scripts\python.exe -B ci/script/check_android_r8.py --apk $optimizedApk --mapping $mapping --apkanalyzer (Get-Command apkanalyzer.bat).Source
```

入口按字节核对 mapping 正文的 SHA-256 和映射 ID，再匹配 DEX 中的 release 模式 R8 标记。
直接读取未反混淆的 DEX，逐项检查 Responses、搜索、记忆、Anima 的静态 native 方法和
Observer 回调的真实描述符。缺失、重命名、重载歧义和签名改变均失败。输出归档摘要和 ID，
不输出 mapping 正文。若工具链更换映射格式，先复核实际产物，不能跳过配对检查。
这项检查不验证签名、ELF、反射全覆盖或设备行为，仍须分别取证。

核对 R8 诊断、缺失类、QuickJS 公开方法名与参数个数、序列化、动态资源、启动和中断恢复。
确认以上结果和映射 ID 后，去掉参数重新执行 `.\gradlew.bat :app:assembleNightly --no-daemon --console=plain`，
核验普通文件名及非优化任务图。两种构建共享变体目录，记录每次实际哈希，禁止按时间挑选 APK。
Nightly 不能直接覆盖不同证书签名的现有安装，设备测试遵循安装合同。

## 设备与回滚

真实启动、Back/手势、权限、浏览器/PTY、模型/工具、取消与重启、安装和旧数据升级需现场证据。
本轮不自动安装、清数据或更新远端附件。代码回滚、固定版本安装限制和数据恢复分别按
[安装合同](android_installation.md)处理。
