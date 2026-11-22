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
