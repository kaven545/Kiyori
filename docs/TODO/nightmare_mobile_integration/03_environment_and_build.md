# 环境、依赖与构建准备

## 已选择的集成构建路线

使用宿主现有工具链编译原版 Kotlin/Compose 与固定 Foxlet API，核心引擎与 Foxlet 使用官方固定
APK 二进制，nmjs/nmqnn 由原版源码构建为 16KB 对齐。该路线已具备输入，不要求开发者在同级目录维持原作者的 LocalDream、
Neodragon、backend-src 或私有 SDK 布局。原始代码与测试放在只读来源区，兼容文件在 build 生成。

| 项目 | 原版基线 | 本次内置路线与事实 |
| --- | --- | --- |
| UI 源 | Nightmare `8e6f9a7d` / 1.6.294 | 1010 个固定文件，含 258 个 main 文件和 454 个测试文件；来源锁逐项审计 |
| Gradle / AGP / Kotlin | 8.13 / 8.7.3 / 2.0.21 | 采用宿主 9.8.2 / 9.5.0 / 2.4.21，不降级宿主 |
| Java | 字节码 JVM17 | 宿主 Wrapper 选择 JDK27+35，字节码仍 JVM17；本机 JDK17 可供独立参考构建 |
| Android | compile35 / target35 / min31 | compile37.1 / 宿主 target36 / 宿主 min26；原组件由资源门槛仅在 API31+ 启用 |
| Compose | BOM2024.10.01 / Material3 1.3.1 | 宿主 BOM2026.09、Compose 1.13.0-beta01 / Material3 1.5.0-beta01 既有 ABI 例外；不新增统一 UI |
| ONNX | 1.29.0 | 使用宿主 1.31.1；需真机辅助模型数值/结果对照，不能因源码一致推导数值一致 |
| SDK / NDK / CMake | 原脚本有作者机器布局 | 宿主 SDK35/37.1、NDK30.0.16248370、CMake4.4.5 已存在；仅重建原 nmjs/nmqnn JNI |
| Foxlet | `3e6b7b006ff3837e45338eeac16698a504a51d02` | 36 个 API/构建/许可文件锁定；JNI 使用匹配原 APK 的 libfoxlet |
| 原生及 DSP 资产 | 官方 v1.6.293 APK | 13 条目保留原始来源锁；11 项字节原样打包，4KB 对齐的 nmjs/nmqnn 用原源码重建并核验全部 JNI 导出 |
| QuickJS / QNN | QuickJS-ng v0.16.2，头文件2.49，运行时 QAIRT2.51 | 构建遵守原 fetch 脚本的固定版本；QuickJS 归档摘要及 216 个 QAIRT 头文件/许可逐项锁定在 native-inputs.json，保留原版运行时下载行为 |
| Python / GitHub CLI | 原脚本各自布局 | 仓库 `.venv` 和 `gh` 负责准备；构建不依赖其他项目 Python 或生图 skill |

原版 1.6.294 源与 1.6.293 native 分开记录。官方 compare 的变化未涉及 production native；
这构成采用该发布制品的依据，不构成 1.6.294 独立发布包或 native 源码重建证据。

## 可重复入口

Windows 在仓库根目录执行；Linux/macOS 将 `.venv/Scripts/python.exe` 改为 `.venv/bin/python`，
`gradlew.bat` 改为 `./gradlew`。下载失败或摘要不符直接报错，不改源、不换版本。
旧 Local Dream/Anima QNN 的 APK 生成任务与资产接线已经退出，不再要求为新工作台编译旧引擎。
历史转换与独立构建工具仍保留，使用时遵守各自固定工具链；本机 Ninja 的历史排查不再是
本次标准 APK 构建的额外环境步骤。

```powershell
.venv/Scripts/python.exe -B tools/nightmare_mobile/integration.py prepare
.venv/Scripts/python.exe -B tools/nightmare_mobile/integration.py audit
.venv/Scripts/python.exe -B -m unittest discover -s tools/nightmare_mobile -p 'test_*.py'
./gradlew.bat :nightmare:testDebugUnitTest --no-daemon --console=plain
./gradlew.bat :app:assembleDebug --no-daemon --console=plain
.venv/Scripts/python.exe -B tools/nightmare_mobile/audit_apk.py build/android/app/outputs/apk/debug/app-debug.apk
```

APK 审计从 `ANDROID_HOME` 和 `toolchains.json` 选择 aapt；也可显式传 `--aapt <绝对路径>`。
CI 的 Android full/JVM lane 在依赖编译前准备固定输入，full lane 核验实际 APK。上述环境命令本身不授权
安装到设备、替换设备数据、提交或推送；本轮提交推送范围以专项当前用户授权为准。完整构建的其余办公/播放器/Rust 输入沿用[宿主构建指南](../../doc-src/dev-core/BUILDING.md)。

## JVM 兼容与证据限制

- AGP9 测试资源配置固定相对模块目录；保留该工作目录，仅将原截图/可选转换输出重定向到
  `build/android/nightmare/test-workspace/`，源码卫生检查读取真实生成的全部原测试。
- Robolectric 在 JDK27 访问 FileDescriptor 需要导出 `jdk.internal.access`，只给测试 JVM 配置；
  原版全屏作品测试保留独立 JVM，避免影响后续 Compose 空闲检测。
- AndroidX FileProvider 的根校验硬编码 Unix `/`。Windows 运行根映射与隔离断言，URI 打开/拒绝
  测试在 Unix JVM 执行；Windows 的对应跳过不能被写成设备分享已通过。
- 原截图输出为本次 JVM 渲染，原参考截图仍在来源区；未启用明确对照并检查差异前，不宣称像素一致。
- 真实 LoRA/Anima 大文件对照依照原版环境变量显式开启，夹具不存在时保留跳过，不下载多 GB 权重填充测试。

## JNI 的 16KB 兼容构建

原发布包的 nmjs/nmqnn PT_LOAD 对齐为 `0x1000`，核心引擎与 Foxlet 为 `0x4000`。
因此不能把四个发布库原样接入后宣称宿主满足 16KB 合同。`native_build.py` 将锁定的原版 C/C++、
原 CMakeLists、QuickJS v0.16.2 与 QAIRT 2.49 头文件生成到模块 build；AGP 使用宿主 NDK/CMake
和原版 `c++_static` 构建两个 JNI，显式要求 max-page-size=16384。原源码及算法不修改。

构建时头文件2.49与运行时2.51是原项目的现有组合，不能擅自替换头文件版本。APK 审计分别检查
11 项原始字节、两个重链接库的全部 17 个 JNI 导出、16KB ELF/ZIP 对齐及 C++ 符号闭合；
此证据仍不代表辅助模型数值或真实设备行为已经相同。QuickJS/QAIRT 许可随包保留。

## 尚未完成的核心引擎源码重建路线

原检出中不存在 `backend-src/` 或 JNI 编译制品；stage_backend.ps1 依赖其预先构建的 executable，
DiT 依赖另一个工程的完整 ABI111 engine/skel，stage_neodragon.ps1 依赖同批 canary。直接运行这些
脚本不能构成环境准备完成，还可能改写原作者目录。本次不运行它们。

若后续要求从零重建 native，应另行固定完整 backend Git 树、对应 patch 顺序、QuickJS 归档、
匹配的 QAIRT 头文件、Hexagon/DiT 工具链和转换输入，建立独立输出并与已接受发布库做 ABI、
协议、算子和真实出图对照。可复用本机已固定 QAIRT2.51 构建输入，但不能仅因头文件存在就宣称
符合原 JNI 的构建来源。核心引擎继续明确标记为“发布二进制集成”，不与两个已具备完整输入的 JNI 重建混称。

模型、翻译、SAM/Parser、视频等权重以及 DiT/QAIRT 运行时继续由原 UI 按需安装。
构建依赖已准备与所有模型已下载是不同事实；没有用空库、空模型、替换后端或降低画布填补缺项。
