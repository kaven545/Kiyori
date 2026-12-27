# Android 开发与交付工具

本目录服务唯一原生 Android 产品，合同见 [Android 工具链](../../docs/doc-src/dev-core/android_toolchains.md)、
[Rust/JNI 边界](../../docs/doc-src/contracts/android_rust_runtime_boundary.md)与
[验证矩阵](../../docs/doc-src/dev-core/android_validation.md)。Flutter 产品、FRB 与 Windows runner 已退役。
本目录不安装设备、不变更全局工具选择、不接管业务数据，也不自动提交推送或更新远端附件。

## 环境选择与预检

Windows 在仓库根执行：

```powershell
. .\tools\android\activate.ps1
.\.venv\Scripts\python.exe -B tools/android/check_environment.py
```

激活只影响当前进程，保留机器统一缓存与代理策略；准确版本以根 `toolchains.json` 为准。
默认受管根为 `D:\01_Environment`，可由 `KIYORI_ENVIRONMENT_ROOT` 或 `-EnvironmentRoot` 指定。
预检还接受 `--environment-root`。Flutter、Dart 和 FRB 不参加 Android 缺项检查。

宿主 Rust 与真实 JVM/JNI 测试需要 Windows C++ 环境时：

```powershell
. .\tools\android\activate.ps1 -HostTests
.\.venv\Scripts\python.exe -B tools/android/check_environment.py --host-tests
cargo test --locked --workspace --features kiyori_core/anima-tokenizer
cargo build --locked -p kiyori_search_jni -p kiyori_runtime_jni
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_search/com/kiyori/platform/search/KiyoriNativeSearch.java target/debug/kiyori_search_jni.dll
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_runtime/com/kiyori/platform/ai/KiyoriResponsesCore.java target/debug/kiyori_runtime_jni.dll
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_runtime/com/kiyori/platform/memory/KiyoriMemoryCore.java target/debug/kiyori_runtime_jni.dll
& "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni tools/android/test/jni_runtime/com/kiyori/platform/anima/AnimaTokenizerBridge.java target/debug/kiyori_runtime_jni.dll
```

宿主编译不是桌面产品适配。Java 夹具只使用自身测试输入；tokenizer 的真实模型数据仍有单独边界。
Linux CI 使用宿主 `.so`，Android APK 使用 NDK 构建的 ARM64 `.so`，三者不得混用。

## 本地定向回归

在仓库根目录激活项目 Python 环境。Android 工程工具 `select_targeted_tests.py` 只读路径、测试源码和 Git，逐行打印可复制命令，不执行测试或修改索引。

```powershell
python -B tools/android/select_targeted_tests.py
python -B tools/android/select_targeted_tests.py --base HEAD~1
python -B tools/android/select_targeted_tests.py apps/android/src/main/java/com/kiyori/runtime/api/chat/enhance/MultiServiceManager.kt
python -B tools/android/select_targeted_tests.py libraries/reader/app/src/test/java/io/legado/app/ui/theme/ReaderPresentationTest.kt tools/android/check_android_mode.py
python -B -m unittest ci.test.test_select_targeted_tests ci.test.test_android_build_mode
```

默认取相对 HEAD 的暂存及未暂存差异和未忽略的新文件。重命名按新旧路径分别路由，也可直接传路径列表。
测试文件取实际包名和类名，生产源码按文件名匹配同模块同前缀的测试，含阅读漫画源码集。
没有可靠匹配、删除测试、资源或模块配置改动时覆盖该模块全量。根构建配置覆盖
`app`、`reader`、`webtoapp`、`codex-runtime`、`antigravity-runtime`、`nightmare` 及 Python 门禁。
共享运行时协议同时选宿主和两个配套应用，Nightmare 上游资源同时选宿主和 Nightmare。
工具箱目录构建函数额外覆盖页面和直接消费者，阅读设计变更同时选择阅读模块及宿主主题契约。
显式登记的测试类失效时在标准错误中提示并扩大到对应模块全量。其余间接依赖仍需人工复核。
需要追溯 JVM 选择依据时，`targets_for(Path(...))` 接收仓库相对路径，返回带有模块、类名和理由的目标集合。
类名为 `None` 表示该模块全量。命令行标准输出只含建议命令。

Python 优先选 `ci/test` 对应单测，未知工具用 discovery。修改 `tools` 下 Anima、示例包、
本地图像生成 native 和 QNN、Nightmare 移动端及 WebToApp 的 `test_*.py` 时，额外打印
对应目录的 unittest 发现命令。删除或文件名不适合作为参数时建议该目录全量发现。
其他未识别路径按宿主全量处理。

阅读全量入口为 `./gradlew :reader:testDebugUnitTest --no-daemon --console=plain`。可复用沙箱的用例和纯 JVM 用例共用热池，修改进程级状态的套件逐类隔离。
统计全量时合并 `build/android/reader/test-results/` 下的 `testDebugPureJvmUnitTest` 和 `testDebugUnitTest`，按套件及用例名核对。
显式 `--tests` 只运行后者，不要计入上次全量留下的热池 XML。Windows 可用 `.\gradlew.bat`。

## APK 空洞定位

```powershell
python -B tools/android/check_android_mode.py build/android/app/outputs/apk/debug/app-debug.apk --show-gaps --max-gap-bytes 1048576
```

`--show-gaps` 按偏移列出空隙起点、长度与紧随记录。ZIP 局部头内对齐字段、数据描述符、APK 签名块与中央目录分别核算。
`--max-gap-bytes` 可选，累计空隙超过指定字节数时输出报告并返回 1，示例的 1 MiB 仅用于本地诊断。
外部填充也可能形成空隙，不能把总数直接当成可回收空间。与相同输入的新打包结果对照定位增量残留，禁止对已签名 APK 原位重写或截断。

## 构建与核验信息

```powershell
. .\tools\android\activate.ps1
.\.venv\Scripts\python.exe -B tools/android/build_android.py
```

也可直接执行标准 Gradle；收尾始终串行完整构建：

```powershell
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B tools/android/check_android_mode.py build/android/app/outputs/apk/debug/app-debug.apk
.\.venv\Scripts\python.exe -B tools/android/export_android.py
```

标准 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`。导出只更新同目录摘要与
`build-info.json`，记录实际身份、辅助包、Git dirty 状态与包体摘要，不复制历史 APK。
旁车不验证签名或设备，直接 Gradle 重建后必须重新核验。旧 `--foundation` 和 Gradle 混合
参数明确失败；当前只支持 `native`。开发模板里的 Flutter 代码不等于应用 Flutter 引擎。

## APK 审计与历史保留

```powershell
.\.venv\Scripts\python.exe -B tools/android/audit_android.py <apk> `
  --expected-certificate-sha256 <独立可信证书摘要> --report <新报告路径>
```

独立审计实际身份、唯一 launcher、SDK/ABI、V2 签名、ZIP/ELF 16 KB、C++ 符号闭合、
必要 JNI/DEX、辅助 APK 及既有 native 运行时。拒绝 Flutter runtime assets、引擎、Dart AOT、
专用 FFI 库和退役探针类；报告不能覆盖已有证据。它不证明真机体验或正式发行。

`prune_android_history.ps1` 保留历史逐文件审核功能，只按明确 manifest 检查旧
`work/cross_platform/*.apk`；默认只显示计划，`-Apply` 必须具备当前精确清理授权。
方向调整不自动执行该工具，不删除历史包、缓存、模型、用户数据或共享环境。

`prepare_ci_native.py` 供 Linux GitHub Actions 选择校验过摘要的 CMake/Ninja；
本地脚本与远端 Actions 成功分别提供证据，不能互相代替。
