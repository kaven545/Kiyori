# 跨平台开发入口

本目录实现[工具链准备合同](../../docs/doc-src/dev-core/cross_platform_toolchains.md)。
版本快照在根 `toolchains.json`，实施状态在[专项](../../docs/TODO/kiyori_cross_platform_refactor/index.md)。

## 选择与检查

```powershell
# 只选择当前进程，Shared 不要求尚未完成准备的 Android/Windows 原生工具
. .\tools\cross_platform\activate.ps1 -Platform Shared
.\.venv\Scripts\python.exe -B tools/cross_platform/check_environment.py --platform shared

# 明确报告缺失版本以及真实宿主输入仍使用旧版本的情况
.\.venv\Scripts\python.exe -B tools/cross_platform/check_environment.py --platform android --report work/cross_platform/android_environment.json
.\.venv\Scripts\python.exe -B tools/cross_platform/check_environment.py --platform windows --report work/cross_platform/windows_environment.json
```

检查不安装、不改文件/注册表、不改变设备；只有显式 `--report` 写入指定报告。
`ready` 仅代表此项本机工具/声明检查，不表示真实引擎、覆盖升级或平台功能通过。
缺准确版本返回非零，不能从 PATH 选旧版本代替。报告保留到 `work/`，不提交。
完整主产品仍使用根 Gradle 的 `:app:assembleDebug`，不能把独立 Flutter runner 的包冒充主 APK。

## 基础构建

Windows 根 `gradlew.bat` 会通过 `select_gradle_jdk.ps1` 在每次启动前校验并选择
`toolchains.json` 的准确 JDK，不要求先在新终端激活。已符合合同的显式 `JAVA_HOME` 可直接使用；
未设置或版本不符时选择受管目录。受管根默认 `D:\01_Environment`，可用
`KIYORI_ENVIRONMENT_ROOT` 指定；`activate.ps1` 的显式 `-EnvironmentRoot` 优先。
选择只传给 Gradle 进程树，不改变调用终端和全局 Java。缺准确版本明确失败，不使用 PATH 旧 Java。
`activate.ps1 -Platform Android` 复用同一 JDK 校验，继续负责完整 Flutter/Rust/SDK 等环境选择。

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Android
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
# 标准原生构建并自动导出 Kiyori 命名的 APK、摘要与构建信息
.\.venv\Scripts\python.exe -B tools/cross_platform/build_android.py
# R1 验证构建增加内部 Flutter/Rust 探针，主产品身份与原生 launcher 保留
.\.venv\Scripts\python.exe -B tools/cross_platform/build_android.py --foundation

. .\tools\cross_platform\activate.ps1 -Platform Windows
.\.venv\Scripts\python.exe -B tools/cross_platform/build_windows.py --probe-report work/cross_platform/windows_core_probe.json
.\.venv\Scripts\python.exe -B tools/cross_platform/run_windows_probe.py --report work/cross_platform/windows_core_probe.json
# 报告路径必须是新路径，保留先前证据；普通 runner 用下列命令重新构建。
.\.venv\Scripts\python.exe -B tools/cross_platform/build_windows.py
```

Windows JDK 入口回归通过实际 JVM 与隔离的参数探针运行，覆盖未激活进程、准确版本缺失、
参数与路径空格、失败退出及调用终端隔离；不运行产品 Gradle 任务：

```powershell
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_gradle_jdk_selection ci.test.test_cross_platform_toolchains
```

Windows 构建显式选择新 Build Tools、SDK 和独立 CMake，避免 Flutter 默认优先旧 IDE/旧 CMake。
构建入口在 bridge 的忽略目录 `.dart_tool` 写入经预检的编译器/SDK 选择，hook 将其作为缓存依赖；
只传递构建所需变量，不复制进程完整环境。Native Assets 要求 FFI crate 内工具链声明，预检核对它与根声明完全一致。
Android 混合入口显式附加 `-Pandroid.newDsl.optOut=:app,:flutter`；当前稳定 Flutter 插件仍需要这两个模块的
旧 DSL 接口，其他模块与 built-in Kotlin 保持默认。升级 Flutter 后依据实际插件和构建结果移除此设置。
`build_android.py` 构建成功后核验最终 APK 模式：标准包不含 Flutter runtime 资产，混合包必须携带
完整 Debug kernel/snapshot 与仅 Android ARM64 的 Native Assets 清单。可单独执行
`check_android_mode.py <apk> [--foundation]`；产品内 Flutter 项目模板不属于 runtime。
增量 ZIP 空隙会影响文件大小，核验同时报告实际压缩条目字节数，不能由包体大小猜测 runtime。
两个 `build_android.py` 模式成功后均原位核验
`build/android/app/outputs/apk/debug/app-debug.apk`，旁边保存 `.apk.sha256` 与
`build-info.json`。不复制安装包，不创建版本/摘要历史目录；后续同变体构建覆盖当前包。
未发布开发期的自有产品版本固定为 `0.1.0 / 1`，不因构建、导出或更新内测附件递增；
导出器读取主 APK 和内置无障碍/Desktop APK 的真实清单，拒绝版本偏离或标记不一致。
以完整 SHA-256 与源码提交识别同名构建；详细安装限制见[安装合同](../../docs/doc-src/dev-core/cross_platform_android_upgrade.md)。
所有 Android 模块集中在根 `build/android/<模块ID>/`；目录由 `build/` 忽略规则排除。
核验从实际 aapt 身份核对 Gradle 元数据、ARM64 ABI 和实际 runtime 模式，再检查包体稳定摘要；
metadata 记录 Git HEAD/dirty、构建命令与时间，签名/设备验收仍需独立执行。
已完成的标准 Gradle 构建也可用 `export_android.py [--foundation]` 单独记录核验信息；该入口不构建，
metadata 的 build 为 null，不把记录时间冒充构建时间。须先激活 Android 环境；直接重建后
旧旁车可能过期，重新核验后才使用。各平台目录见[布局合同](../../docs/doc-src/dev-core/cross_platform_validation.md#产物模式与命名)。

## APK 审计与历史保留

完整构建/导出后使用正式审计入口，签名锚点来自已可信的基线或 keystore 公共证书，
不能取待审计包本身的证书代替。工具读取 `toolchains.json` 和已选择的 `ANDROID_HOME` /
`JAVA_HOME`，不会从 PATH 猜测旧版本，不依赖 work 中的源码。
审计还核对无障碍/Desktop 的实际版本、版本标记、签名、ZIP 对齐及与源码资产的字节一致性。
预置辅助 APK 使用已审阅的固定公共证书锚点；主 APK 的证书由参数指定，两者独立核验，
不会要求其他开发机新生成的主应用 Debug 密钥等于仓库预置辅助 APK 的密钥。

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Android
# 使用当前开发机已核实的可信证书摘要；其他机器应换成其已信任的公共证书摘要。
$trustedSigner = '<完整64位SHA-256>'
.\.venv\Scripts\python.exe -B tools/cross_platform/audit_android.py <native-apk> --expected-certificate-sha256 $trustedSigner --report <new-native-report.json>
.\.venv\Scripts\python.exe -B tools/cross_platform/audit_android.py <hybrid-apk> --foundation --expected-certificate-sha256 $trustedSigner --report <new-hybrid-report.json>
```

审计核对实际身份/版本/SDK/launcher、单 signer 的 V2 签名、ARM64、ELF/ZIP 16 KB、唯一
C++ runtime/可见动态符号闭合、搜索及 AI 运行时 JNI/DEX、两模式 runtime 与 channel。库数量、包体与
完整摘要是观察值，不设硬编码数量。已有报告拒绝覆盖；错误非零退出，不冒充设备验收。
原 work 审计脚本已退出；CI 的 native 完整构建复用相同入口，签名锚点从 runner keystore 公钥读取。

当前开发安装包仅在 `build/android/app/outputs/apk`，build 清理后不保证存在。
旧安装包只有正在执行、具备明确验收用途的实验才临时保留；实验关闭后清理，
正式历史证据进入专项文档与 Git，不把所有构建包长期归档到 work。
历史清理只处理已逐文件审阅的 manifest，不扫描或清理 libs、资源、缓存、子模块和导出：

```powershell
# schemaVersion=1，repository 为真实根，entries 每项含 path/bytes/sha256/action/reason。
# path 仅可为 work/cross_platform 下直接 APK；action 为 keep 或 delete。
./tools/cross_platform/prune_android_history.ps1 -Manifest work/cross_platform/apk-retention-plan.json
./tools/cross_platform/prune_android_history.ps1 -Manifest work/cross_platform/apk-retention-plan.json -Apply
```

无 Apply 时只核验；执行前先完整预检，保留项缺失/损坏、链接、越界或删除目标变化均失败。
重复执行跳过已删除项，新制品必须另行审阅，不按文件年龄自动删除。
本机清单/审计报告保留到 work；正式观察与精确清理摘要见跨平台专项。

## 平台消费者与定向验证

Android Responses 实际 provider 的完整请求编译与能力解析由 `crates/kiyori_runtime_jni`
调用共享 `kiyori_core`，Flutter 类型化端口复用同一能力/历史/工具/缓存规则；
`buildNativeRuntime` 将 ARM64 库加入每个 APK 变体，`buildHostRuntime` 为 JVM 回归生成宿主库。
两者输出分别在 `build/android/app/native-runtime/`，不提交，也不依赖手工复制库。

`kiyori_runtime_jni` 同时承载 `AnimaTokenizerBridge`：共享核心可选 feature
`anima-tokenizer` 使用固定 `tokenizers 0.22.2` 的原始 JSON 规范化，默认/HTTP 功能关闭。
Android Rust 任务为 cc-rs 的 C 依赖显式配置同一 NDK/API 的 CC/CXX/AR，避免误用宿主
编译器。APK 审计核对该 JNI 符号与 DEX 类；分词模型由 Android 模型 owner 提供，JNI
只执行有界文本算法。独立 JVM 边界夹具为
`test/jni_runtime/com/kiyori/platform/anima/AnimaTokenizerBridge.java`，在宿主库构建后运行，
可附加锁定 Qwen/T5 JSON 路径验证真实 Unicode ID；38 条完整对照见 Anima 工具链。
完整 APK 审计还要求 `MNNWrapper` 的五个 Anima 生成 JNI、worker/模型传输服务/页面类，
以及二进制 Manifest 中的可选 `libneuronusdk_adapter.mtk.so` 依赖。审计要求生成服务
非导出、独立`:anima`进程且类型为`mediaProcessing`；模型传输服务非导出、默认主进程
且类型为`dataSync`，拒绝重复、缺失或错误类型的声明。声明、符号和构建通过仍不证明
目标手机的库可访问、DLA 可恢复或 NPU 实际计算成功。
请求编译发生在提交前，协议失败明确终止；HTTP/代理和数据库仍使用原 owner。
共享夹具 `responses_request_parity.json` 与 `responses_compiler_parity.json` 同时由 Rust、
Android JVM 和真实 Windows 引擎消费；新增用例时同步对应覆盖数量断言。
`usage_parity.json` 同时覆盖 Rust、生产 JNI/Kotlin DTO 与 Windows 类型化流端口的用量投影；
累计序列由 Rust 与 Android 的生产请求快照适配器消费。用量规则统一由 `assistant::usage` 持有，
非空坏 details 不得保留上一块的有效命中/推理上报，`clear` 仍由宿主单请求生命周期调用。
实际 JNI ABI 检查可在构建宿主库后运行：

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Windows
cargo build --locked -p kiyori_runtime_jni
# Windows 使用 dll；Linux/macOS 使用对应宿主动态库文件。
$jniTestJavaRoot = & .\tools\cross_platform\select_gradle_jdk.ps1 -ManagedOnly
& (Join-Path $jniTestJavaRoot 'bin/java.exe') --enable-native-access=ALL-UNNAMED -Xcheck:jni tools/cross_platform/test/jni_runtime/com/kiyori/platform/ai/KiyoriResponsesCore.java target/debug/kiyori_runtime_jni.dll
```

内部 Activity 在 app 的显式混合 Debug source set 编译，`foundation/manifest` library 只合并声明与
Flutter 依赖，保留原 Debug receivers。内部页的 Android 宿主观察经 `kiyori_platform` 委派已有 owner；
不会创建真实会话，绑定未建立显示未知，不授予文件/工具操作权。普通 Windows 页不调用 Android channel。

平台边界改动的定向检查：

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Shared
flutter analyze --no-pub packages/kiyori_platform packages/kiyori_app
flutter test --no-pub packages/kiyori_platform/test
```

内部 Android 混合页提供人工“选择并读取文本文件”入口：调用系统选择器，读取所选 URI 的
完整严格 UTF-8 文本（最多 1 MiB），仅展示文件名/读取字节数。关闭时释放绑定内的临时引用，
不修改产品工作区或持久 SAF 权限。正文通过字节数组保持 BOM/CRLF，损坏编码和超限明确失败。
此入口不自动弹出选择器，原产品 UI 不变。Windows 基础页通过同一 Dart 端口调用
系统 `IFileOpenDialog`，原生保持临时文件句柄；本机普通文本完整有界读取，网络/重解析
资源明确拒绝。选择器与 provider 现场证据不能由构建或下列测试替代。

Android 内部混合页还提供人工终端端口消费者：列举已注册的现有逻辑会话，选择后输入
显式命令，提交到原工具权限 owner，并用同一个命令 runner 收束输出/超时/取消。
它不自动建会话或切换标签，页面关闭只取消自己的在途命令并释放引用。
桥未装配、权限拒绝、session 失效及取消未确认均明确失败；Windows 尚未装配此命令协议。

Windows 内部页可人工创建真实 ConPTY 并显示 VT 屏幕，通过独立 `kiyori/pty/v1` 输入按键、
调整尺寸和关闭进程树。输入确认不代表命令完成，Ctrl-C 不代表取消收束；AI/SSH 尚未接管。
不自动启动 shell，输出严格增量 UTF-8，原生队列与屏幕历史有界。定向原生/引擎验证：

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Windows
& $env:KIYORI_CMAKE --build build/windows/x64 --config Debug --target kiyori_pty_tests
& build/windows/x64/runner/Debug/kiyori_pty_tests.exe
.venv/Scripts/python.exe tools/cross_platform/build_windows.py --pty-probe-report work/cross_platform/windows_pty_protocol.json
.venv/Scripts/python.exe tools/cross_platform/run_windows_probe.py --pty --report work/cross_platform/windows_pty_protocol.json
# 引擎验证后恢复普通内部入口。
.venv/Scripts/python.exe tools/cross_platform/build_windows.py
```

验证只创建测试自身的 shell，不操作产品数据。键盘/输入法/复制/窗口尺寸仍需现场验收。

Android 内部混合页的浏览器端口先列举/附着已有会话，再观察当前文档；人工提交明确
HTTP(S) 或 `about:blank` 导航时走原工具权限 owner，批准后核对同一会话、WebView、
文档 token 和导航 generation。受理不代表代理已就绪或网页加载完成；必须再次观察。
桥不创建/激活/关闭窗口，不执行 JavaScript 或读取 Cookie；关闭只撤销未提交请求。
Windows 未装配此端口，不用第二个 WebView 替代共享浏览器。

Windows 文件端口定向验证（在已激活的 Windows 工具环境中执行）：

```powershell
# 只测试真实 channel 的协议/绑定/负路径，不弹选择器或访问用户文件。
.venv/Scripts/python.exe tools/cross_platform/build_windows.py --file-access-probe-report work/cross_platform/windows_file_protocol.json
.venv/Scripts/python.exe tools/cross_platform/run_windows_probe.py --report work/cross_platform/windows_file_protocol.json --file-access
# 真实 Win32 reader 使用测试自身的临时文件；目标不进入产品安装包。
& 'D:/01_Environment/Toolchains/CMake/4.4.4/cmake-4.4.4-windows-x86_64/bin/cmake.exe' --build build/windows/x64 --config Debug --target kiyori_file_access_tests
& build/windows/x64/runner/Debug/kiyori_file_access_tests.exe
# 验证后恢复普通入口。
.venv/Scripts/python.exe tools/cross_platform/build_windows.py
```

共享搜索的算法与真实 JNI 验证：

```powershell
. .\tools\cross_platform\activate.ps1 -Platform Windows
cargo fmt --all --check
cargo test --locked -p kiyori_search
cargo build --locked -p kiyori_search_jni
# 使用 toolchains.json 对应的精确 JDK；只创建并搜索测试自身的临时夹具。
& 'D:\01_Environment\Toolchains\Java\jdk-27+35\bin\java.exe' -Xcheck:jni tools/cross_platform/test/jni_search/com/kiyori/platform/search/KiyoriNativeSearch.java target/debug/kiyori_search_jni.dll
```

JNI 验证覆盖 literal/regex、上下文、缺失路径、无效正则、1024 个模式的局部引用生命周期、
上下文超限及模式数量/UTF-8 字节超限。Windows 引擎探针同时验证 Dart 异步 FFI 共享搜索；
它只操作自身创建的临时夹具，不授予产品工作区权限。

直接 PowerShell 调用 Gradle 时带点号的 `-P` 参数必须整体加引号，避免被拆成任务名称。
安装脚本无参数时只显示计划；`-Install` 涉及已授权的机器安装，不是普通构建的自动步骤。
本机 SDK 使用微软要求的既有 `D:\Windows Kits\10` 根，保留旧版本目录。
