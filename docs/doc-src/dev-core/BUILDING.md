# Kiyori 构建指南

本文说明如何从干净源码准备 Kiyori 的本地开发环境、可复现依赖和 Debug APK。它面向
Windows、Linux 与 macOS 开发者；仓库当前不提供公开 Release/AAB 发布流程。

> [!IMPORTANT]
> 当前唯一固定子模块是 `libraries/terminal`，按下文显式初始化即可。
> 旧夜间发布工具及其私有 gitlink 已退役，当前构建不读取上游发布仓库。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [构建输出](#构建输出)
- [工具链基线](#工具链基线)
- [1. 克隆源码](#1-克隆源码)
- [2. 安装基础工具](#2-安装基础工具)
- [3. 安装 Android SDK、NDK 与 CMake](#3-安装-android-sdkndk-与-cmake)
- [4. 配置本地属性](#4-配置本地属性)
- [5. 准备大型 Android 输入](#5-准备大型-android-输入)
- [6. 生成 WebChat 与示例输入](#6-生成-webchat-与示例输入)
- [7. 运行开发门禁](#7-运行开发门禁)
- [8. 构建 Debug APK](#8-构建-debug-apk)
- [9. 独立核验 APK](#9-独立核验-apk)
- [10. 本机 Release APK 与签名](#10-本机-release-apk-与签名)
- [常见问题](#常见问题)

</details>
<!-- doc-toc:end -->

## 构建输出

根目录、运行时包与构建代码职责分别见 [仓库布局](REPOSITORY_LAYOUT.md)、
[仓库与源码架构](../architecture/repository_architecture.md) 和
[`buildSrc`](../../../buildSrc/README.md)。Gradle 会自动构建 `buildSrc`，无须单独安装或手动
复制任务类。构建命令保持不变，平台产物统一进入根 `build/<平台>/`。
Android 模块按完整 Gradle ID 隔离，主模块为 `build/android/app/`。
native staging 与下载源码独立归根 `.cxx/android/<模块ID>/`，避免生成文件进入源码树；
依赖编译目录跟随配置与 ABI，不能与共享下载目录混用。Gradle `clean` 清理 `build`，
不删除 `.cxx`、受保护输入或本机配置。

`tools/cmake/kiyori-git-source.cmake` 按固定 Git ref 获取归档；`FetchContent_MakeAvailable`
配合 `SOURCE_SUBDIR` 保持仅获取源码，具体模块继续持有选项设置和 `add_subdirectory` 时机。
支持 CMP0135 的 CMake 使用 NEW 时间戳策略，避免归档旧时间戳导致依赖重编译遗漏；
源码缓存可复用，编译目录仍随配置与 ABI 隔离。该合同由 `ci/test/test_cmake_git_source.py` 验证。

原生来源默认使用固定提交，避免仅重配置就更换运行时或推理后端。此前浮动来源固定为
helper 调整前首份完整 Debug 构建实际使用的输入：

| 来源 | 固定提交 | 迁移的旧默认 |
| --- | --- | --- |
| ToolPkg WAMR | `48381c35ebebc5349b52b362f464874672cd38bb` | `main` |
| Sherpa NCNN | `c61e50d61e9fbed5972afa4d95bc560e168affe2` | `master` |
| NCNN | `45cfde20a5acc711a86a8ddde34941b9634fc0a6` | `master` |
| Saba | `29b8efa8b31c8e746f9a88020fb0ad9dcdcf3332` | `master` |
| UFBX | `5955c5c0b042ac2dc6f32955ab206aaec0620cfc` | `main` |

对应 `OPERIT_<来源>_GIT_REF` 旧默认缓存会输出明确迁移信息后更新；其他显式候选 ref 保留。
依赖升级仍需显式调整固定提交并独立验证，不以重新配置触发隐式升级。

| 变体 | 命令 | 输出 |
| --- | --- | --- |
| Debug | `:app:assembleDebug` | `build/android/app/outputs/apk/debug/app-debug.apk` |
| Clone | `assembleDebugClone` | `build/android/app/outputs/apk/clone/app-clone.apk` |

做包体比较时，先固定源码、原生来源和资源输入。增量 APK 可能保留已替换条目的 ZIP 空洞；
可执行 `./gradlew :app:packageDebug --rerun :app:assembleDebug --no-daemon --console=plain`，
只强制重新打包任务，再完成 assemble 的打包契约核验。Windows 使用 `gradlew.bat`。
比较压缩内容字节与 ZIP/签名/对齐开销，重新核对实际 APK 的签名和 16 KB 对齐；
不要把清理打包空洞的收益当成运行时性能收益，也不需要为此清理原生编译缓存。

当前应用 APK 只打包 `arm64-v8a`。Debug 构建、静态 APK 审计和自动化测试不能替代真机、
Release 签名、商店发布或用户验收。

图片生成内置模块还需要固定原版的 native 制品。安装 GitHub CLI `gh` 后，在首次构建前执行
`.venv/Scripts/python.exe -B tools/nightmare_mobile/integration.py prepare`（Linux/macOS 改用
`.venv/bin/python`）。命令按来源锁准备官方 `v1.6.293` APK 与固定 Foxlet 源码，逐项核对摘要；
APK 缓存归 `.cxx/android/nightmare/inputs/`，不提交。Gradle 生成资源命名空间及接线副本，
不依赖同级 `nightmare-mobile` 检出。准备还固定 QuickJS v0.16.2、QAIRT2.49 头文件与许可；
两个原版 JNI 由 AGP/宿主 NDK 构建为 16KB，对应缓存归 `.cxx/android/nightmare/jni-inputs/`。
核心引擎与 Foxlet 使用原版发布二进制，不宣称核心引擎源码重建。模型与 DiT/QAIRT 运行时依照原 UI 按需下载；准备范围及验收见[内置合同](../architecture/nightmare_mobile.md)。

Windows 受管构建入口 `tools/android/build_android.py` 在完整原生构建后核验标准 APK，
并在同一目录写 `app-debug.apk.sha256` 与 `build-info.json`。不复制第二份包；同变体原位覆盖。
直接 Gradle 构建后可用 `tools/android/export_android.py` 更新核验信息，旧旁车不能证明新包。
唯一产品模式与产物布局见[Android 验证合同](android_validation.md#产物模式与命名)。

办公运行时是所有 Variant 的必需本地输入。按 [原生办公构建入口](../../../tools/office_native_build/README.md)
准备固定源码与资源产物，使用 `-Pkiyori.office.runtimeDirectory=<目录>` 或在本机 `local.properties`
设置同名键；未设置时读取 `apps/android/libs/office-runtime-arm64`。缺失或不符清单会阻止构建，
不再生成缺少办公组件的 APK。本地与 CI 均须准备该产物，Gradle 不自动下载或重新编译核心。

Java 文档转换依赖 POI 6.0.0 的官方 `poi-ooxml-full` schema，与净化后的 `poi-ooxml`
使用同一版本。该版 lite 制品包含缺少 NestHost 的嵌套枚举，无法通过 Android D8；不能
靠删除 schema 类或禁用 desugaring 绕过。保留现有数字签名不安全实现净化规则，升级时
同时验证嵌套类闭包、DOCX/XLSX 实际转换和完整 APK 打包。

Neuron SDK 默认按固定摘要隔离在 `.cxx/android/mnn/sources/anima-neuron-<摘要前缀>/`
输入缓存中，不能放在 AGP 会重建的 ABI 编译树内。整包下载与头文件仍按
`tools/anima/source_lock.json` 校验；已有头文件损坏直接失败，不静默重下或换 SDK。
显式 `-Pkiyori.anima.neuronSdkRoot=<固定 SDK 根目录>` 仍遵循同一头文件摘要合同。

`apps/android/src/main/cpp/fileops/` 的最小文件提交 JNI 通过既有 CMake 入口生成 `libkiyori_fileops.so`，
跟随 APK 打包并使用 16 KB ELF 页面对齐；不需要手动物化预编译库。它只提供原子不覆盖提交，
具体文件系统支持与行为必须在 Android 现场验收。

## 工具链基线

项目和 CI 使用以下受控基线：

| 工具 | 版本或约束 |
| --- | --- |
| JDK | Temurin 27.0.1.0.2+1；Java/Kotlin 字节码目标为 JVM 17 |
| Gradle / AGP / Kotlin | Wrapper 9.9.2 / 9.5.1 / 2.4.21 |
| Android SDK | Platform 37.2；target SDK 36 |
| Android Build Tools | 37.0.0 |
| Android NDK | 30.0.16248370 |
| CMake / Ninja | 4.5.1 / 1.13.2；Kitware / Ninja 官方发行包 |
| Rust | 1.100.0；target `aarch64-linux-android` |
| Node.js / Go | 26.13.1 / 1.27.4 |
| npm | 12.2.2；依赖由已提交的 `package-lock.json` 冻结 |
| Python | 3.15.2；仓库脚本使用项目 `.venv` |

版本快照的权威入口为根 `toolchains.json` 与 [Android 工具链合同](android_toolchains.md)。实际声明在 `.github/workflows/`、`gradle/libs.versions.toml`、
`gradle/wrapper/gradle-wrapper.properties` 和 `gradle.properties`。本文件不应独立漂移。

## 1. 克隆源码

直接克隆 Kiyori 并只初始化公开构建依赖 `libraries/terminal`：

```bash
git clone https://github.com/Kiyori-CN/Kiyori.git
cd Kiyori
git switch main
git submodule sync -- libraries/terminal
git submodule update --init --recursive libraries/terminal
```

贡献者使用个人 Fork 时，把第一条命令替换为自己的仓库地址，并把 Kiyori 主仓添加为
`upstream`：

```bash
git remote add upstream https://github.com/Kiyori-CN/Kiyori.git
git fetch upstream
```

## 2. 安装基础工具

### Windows

安装合同中的 JDK 27.0.1.0.2+1、Android SDK、Node.js 26.13.1、Python 3.15.2、Go 1.27.4、Git 和 Rust 1.100.0。确保以下命令可用：

```powershell
java -version
node --version
npm --version
python --version
rustup --version
```

设置 `JAVA_HOME`、`ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，并把 Java、Android
Command-line Tools、Platform Tools、Node.js、Python 和 Rust 加入 `PATH`。

### Linux / macOS

先安装 Git 与解压工具，再从各工具官方稳定发行渠道安装合同中的 JDK、Node.js、Python、Go 与 Rust。系统仓库版本可能滞后，不能把旧版本当成当前构建基线。Linux 基础工具示例：

```bash
sudo apt update
sudo apt install -y git unzip
```

不同发行版和 macOS 的 JDK 路径不同；请把 `JAVA_HOME` 指向实际安装的 JDK 27，不要复制
与本机不匹配的固定路径。

### Node.js 与 npm

根工具、WebChat 和 WASM ToolPkg 示例各自使用已提交的 npm lockfile。ToolPkg 同步脚本复用
根安装树执行 TypeScript 预构建，不会切换包管理器：

```bash
npm ci --no-audit --no-fund
npm --prefix apps/web-chat ci --no-audit --no-fund
npm --prefix extensions/toolpkg_wasm_demo ci --no-audit --no-fund
```

根 `package.json` 是私有开发工具包，不用于发布到 npm。

### Python 虚拟环境

仓库 Python 检查只依赖标准库，但仍使用项目 `.venv` 隔离运行时。

这仅适用于 `ci/script` 的标准库检查；[开发工具](../../../tools/README.md) 中的联网、翻译、
设备与独立工程入口应按各自依赖和权限执行。Windows 子模块软链接诊断入口为
`tools/environment/sync_submodule_symlinks.py`，默认只读，明确加 `--apply` 才修改链接。

Windows：

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe --version
```

Linux / macOS：

```bash
python3 -m venv .venv
.venv/bin/python --version
```

### Rust target

native ripgrep 构建锁定 Rust 1.100.0 和 Android arm64 target：

```bash
rustup toolchain install 1.100.0
rustup target add aarch64-linux-android --toolchain 1.100.0
```

### Native 源码快照

直接与 Kiyori JNI 代码共同编译的 llama.cpp 与 MNN 使用精确上游 commit：

```text
llama.cpp  885c5bbe8e04dc78db25beb911a2715312ad7b54
MNN        ea44a3ebd5dd6348eea501047b17c43aa3ecccb6
```

不要把它们改回 `master` 或 `main`。移动 ref 会让同一 Kiyori commit 在不同日期解析到不同
native API 和产物。更新 snapshot 时必须在同一变更中完成 JNI/CMake 兼容性检查、定向
arm64 构建、完整 `assembleDebug`、ELF 审计和正式 readiness 更新。

## 3. 安装 Android SDK、NDK 与 CMake

可使用 Android Studio SDK Manager，也可使用 `sdkmanager`：

```bash
sdkmanager \
  "platform-tools" \
  "platforms;android-37.2" \
  "build-tools;37.0.0" \
  "cmdline-tools;23.0" \
  "ndk;30.0.16248370"
```

CMake 4.5.1 与 Ninja 1.13.2 使用各自官方发行包，不向 sdkmanager 请求不存在的 CMake 包。把准确 CMake 根写入本机 `local.properties` 的 `cmake.dir`，并将其 bin 和 Ninja 加入当前构建进程 PATH。Linux CI 由 `tools/android/prepare_ci_native.py` 校验哈希并选择准确版本。

本机受管 Windows 环境先执行 `. .\tools\android\activate.ps1`，无需改变全局 PATH；宿主 JNI 测试另加 `-HostTests`。

首次安装后接受 Android SDK 许可证：

```bash
yes | sdkmanager --licenses
```

Windows PowerShell 可直接运行 `sdkmanager.bat`，或在 Android Studio 中完成同样操作。

## 4. 配置本地属性

复制模板：

Windows：

```powershell
Copy-Item local.properties.example local.properties
```

Linux / macOS：

```bash
cp local.properties.example local.properties
```

标准构建内置 Kiyori 的公开 OAuth Client ID，使用 **Device Flow 验证码授权**，无需 Client Secret。
用户获取验证码，在 GitHub 官方页面确认后返回应用等待结果，不用各自创建 PAT。
自定义应用身份可在 `local.properties` 或环境中设置 `GITHUB_CLIENT_ID`，并在 OAuth App 开启 Enable Device Flow。
环境覆盖不与本机文件混用，值不加引号；显式空 ID 禁用设备授权。
可选网页回调授权另需同一 App 的 `GITHUB_CLIENT_SECRET`，稳定回调协议是：

```text
kiyori://github-oauth-callback
```

`local.properties` 已被 Git 忽略，不得把 Client Secret、签名材料或本机路径提交到仓库。
公开 Client ID 是应用标识，不是凭据；安装包中的 secret 不能视为服务端秘密。

交付需要 GitHub 设备授权的 APK 前执行
`./gradlew :app:verifyGitHubOAuthConfiguration :app:assembleDebug --no-daemon --console=plain`。
该检查验证 ID 存在，不证明真实授权成功或可选网页回调已配置；不能用 CLI/API 令牌替代应用身份。
GitHub Actions 的 Android Build 和 PR 使用同一公开默认 ID，不依赖 OAuth 仓库 secrets。
完整配置与排障见 [GitHub 账号契约](../contracts/github_account.md#构建-oauth-配置与排障)。

## 5. 准备大型 Android 输入

仓库不会提交全部 AAR、模型、subpack 和 JNI 输入。完整构建需要以下四个归档：

| 归档 | 目标 |
| --- | --- |
| `libs.zip` | `apps/android/libs/` |
| `models.zip` | `apps/android/src/main/assets/models/` |
| `subpack.zip` | `apps/android/src/main/assets/subpack/` |
| `jniLibs.zip` | `apps/android/src/main/jniLibs/` |

这些目录是本机准备的构建输入，不是普通缓存。不要使用 `git clean -X` 或无差别删除命令清理
它们。

### 在 Bash 环境下载固定归档

CI 使用受控下载脚本。把归档写入已忽略的 `work/manual-deps`：

```bash
export RUNNER_TEMP="${RUNNER_TEMP:-/tmp}"
bash ci/script/download_android_dependencies.sh full "$PWD/work/manual-deps"
```

### 解包、净化并验证输入

Windows：

```powershell
.\.venv\Scripts\python.exe -B ci\script\prepare_android_dependencies.py `
  --profile full `
  --archives work\manual-deps `
  --repository . `
  --android-ndk "$env:ANDROID_HOME\ndk\30.0.16248370"
```

Linux / macOS：

```bash
.venv/bin/python -B ci/script/prepare_android_dependencies.py \
  --profile full \
  --archives "$PWD/work/manual-deps" \
  --repository "$PWD" \
  --android-ndk "$ANDROID_HOME/ndk/30.0.16248370"
```

准备脚本限制归档成员、解压大小、压缩比、文件类型、符号链接和越界路径，并生成经过哈希、
ABI、native owner、TLS 与 C++ 符号检查的播放器 AAR。详细合同见
[Player native stack](PLAYER_NATIVE_STACK.md)。

只验证当前已选播放器输入时：

Windows：

```powershell
.\.venv\Scripts\python.exe -B ci\script\prepare_mpv_player_dependency.py --repository .
```

Linux / macOS：

```bash
.venv/bin/python -B ci/script/prepare_mpv_player_dependency.py --repository .
```

所选 M9 双播放器 native 依赖闭合验证：

```powershell
.\.venv\Scripts\python.exe -B ci\script\build_player_native_closure.py `
  --repository . `
  --profile m9_ffmpeg_major_candidate `
  --work-root <isolated-work-root> `
  --android-ndk <isolated-r29-path> `
  --android-sdk <android-sdk-path> `
  --bash <msys2-bash-path> `
  --build-tools <python-build-tools-path> `
  --host-toolchain <winlibs-root> `
  --jobs 8

.\.venv\Scripts\python.exe -B ci\script\prepare_mpv_player_dependency.py `
  --repository . `
  --source-closure-aar <source-aar> `
  --source-closure-profile m9_ffmpeg_major_candidate `
  --native-readelf <windows-host-ndk-llvm-readelf.exe>

.\.venv\Scripts\python.exe -B ci\script\build_ffmpegkit_native_closure.py `
  --repository . `
  --distribution "<verified-wsl-distribution>" `
  --linux-user <wsl-user> `
  --work-root <wsl-work-root> `
  --android-ndk <wsl-ndk-r29-path> `
  --android-sdk <wsl-android-sdk-path> `
  --native-readelf <windows-host-ndk-llvm-readelf.exe> `
  --jobs 12 `
  --candidate-output

.\.venv\Scripts\python.exe -B ci\script\prepare_mpv_player_dependency.py `
  --repository . `
  --promote-m9-mpv-candidate <m9-player-thin-candidate> `
  --promote-m9-ffmpegkit-candidate <m9-ffmpegkit-thin-candidate> `
  --source-closure-profile m9_ffmpeg_major_candidate `
  --native-readelf <windows-host-ndk-llvm-readelf.exe> `
  --expected-mpv-sha256 f52aca6f35c651be7aab55f2efe6b5f40180d1ebaeb1404cc446470bf8deb6a4 `
  --expected-ffmpegkit-sha256 7e6b4c20a93dfb3b90bc7f3c5d724cf657b70e2469ea4f2b1110396a8d345394
```

WSL 发行版先通过 `wsl --list --quiet` 实时核对，再替换上述参数；该环境还需按 native closure
合同准备 Linux 工具链与输入，不能只复制历史机器上的发行版名称。

若 mpv 产品 AAR 保持固定哈希、只晋级经过审计的 FFmpegKit patch-level closure：

```powershell
.\.venv\Scripts\python.exe -B ci\script\prepare_mpv_player_dependency.py `
  --repository . `
  --promote-m9-ffmpegkit-patch-candidate <m9-ffmpegkit-thin-candidate> `
  --source-closure-profile m9_ffmpeg_major_candidate `
  --native-readelf <windows-host-ndk-llvm-readelf.exe> `
  --expected-ffmpegkit-sha256 7e6b4c20a93dfb3b90bc7f3c5d724cf657b70e2469ea4f2b1110396a8d345394
```

默认准备命令只验证当前选定的产品 AAR 和固定 FFmpegKit AAR；缺少所选 AAR 时，不会下载或
重建历史 mpv 产品。显式旧版 `--mpv-input-aar` 模式只在 `work/` 下生成基线输入。

所选播放器的源码构建与候选验证使用 `--profile m9_ffmpeg_major_candidate`。成对晋级只接受
该 profile 与两个固定产品哈希，并审计两个候选、产品目录中的两个临时文件及最终两个 AAR。
源码构建器把来源锁定记录写入忽略的 `work/player-native-build/<profile>/source-lock.json`。

以下是已锁定播放器 AAR 的历史重建 profile，保留其来源与产物证据，不作为本轮最新稳定
开发环境入口。当前主 APK 直接编译的 native 模块使用 NDK 30；已锁定 AAR 的原始编译器
版本不会因旁装新版 SDK 自动改变。重新生成播放器制品前须将该 profile 迁入当日最新稳定
NDK/宿主工具并重新验收完整闭合，不以历史 r29 命令声明新环境准备完成。

历史 Windows profile 需要带 Autotools 的 MSYS2 Bash、隔离的 NDK r29 / SDK 路径和完整的固定 WinLibs
宿主工具链。编译前检查 `x86_64-w64-mingw32/include/assert.h`、`stdint.h` 与 `stdio.h`；
归档未完整解压时，在 FFmpeg 宿主代码生成器运行前拒绝构建。NDK 28.2 仅用于冒烟检查，
不能作为 M8/M9 最终选型验收证据。

FFmpegKit 编译使用固定的 WSL NDK r29。`--native-readelf` 指定的是另一用途的工具：
依赖闭合审计由 Windows Python 运行，因此必须传入 Windows `llvm-readelf.exe`；
`/home/...` 等 WSL 可执行文件路径会在修改工作区前被拒绝。兼容的 Windows NDK 工具可以检查
生成的 AArch64 ELF，但不会改变构建记录中的 NDK 版本。

## 6. 生成 WebChat 与示例输入

先执行 TypeScript 检查并生成 WebChat：

```bash
npm --prefix apps/web-chat run typecheck
npm run build:webchat
```

`build:webchat` 会构建 Vite 产物并同步到忽略的
`apps/android/src/main/assets/web-chat/`。该目录可重新生成，不应提交。

验证 GitHub 示例和 WASM ToolPkg：

```bash
npm run build:examples:github
git diff --exit-code -- extensions/github.js
npm --prefix extensions/toolpkg_wasm_demo ci --no-audit --no-fund
npm --prefix extensions/toolpkg_wasm_demo run pack:toolpkg
```

Android 构建会从生产白名单生成目录型 ToolPkg 到 `build/android/app/generated/`，不把生成的
`.toolpkg` 写回源码目录。需要核对生产脚本包同步时运行：

Windows：

```powershell
.\.venv\Scripts\python.exe -B tools\example_packages\sync_example_packages.py `
  --mode normal `
  --no-hot-reload
```

Linux / macOS：

```bash
.venv/bin/python -B tools/example_packages/sync_example_packages.py \
  --mode normal \
  --no-hot-reload
```

## 7. 运行开发门禁

修改前后至少运行与改动相关的检查。完整仓库验证使用根聚合任务，而不是只检查 `:app`。

Windows：

```powershell
.\.venv\Scripts\python.exe -B -m unittest discover -s ci\test -p "test_*.py"
.\.venv\Scripts\python.exe -B ci\script\check_formal_readiness.py --repository . --require-main
.\.venv\Scripts\python.exe -B ci\script\check_architecture_boundaries.py --repository . --require-main
.\.venv\Scripts\python.exe -B ci\script\normalize_lint_baseline.py --check
.\gradlew.bat testDebugUnitTest compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac lintDebug `
  --stacktrace --no-build-cache --no-daemon --console=plain
```

Linux / macOS：

```bash
.venv/bin/python -B -m unittest discover -s ci/test -p "test_*.py"
.venv/bin/python -B ci/script/check_formal_readiness.py --repository . --require-main
.venv/bin/python -B ci/script/check_architecture_boundaries.py --repository . --require-main
.venv/bin/python -B ci/script/normalize_lint_baseline.py --check
./gradlew testDebugUnitTest compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac lintDebug \
  --stacktrace --no-build-cache --no-daemon --console=plain
```

候选提交的 Markdown、本地化、仓库卫生和 fresh-clone 检查见 [`ci/README.md`](../../../ci/README.md)。

## 8. 构建 Debug APK

ObjectBox 的持久化身份只来自 `apps/android/objectbox-models/default.json`。app 的 kapt 参数
显式绑定该文件，并声明为增量输入；不能依赖处理器从构建目录反推模块路径。平台产物
迁入 `build/android/app` 后，默认推断曾在 `build/android/objectbox-models` 新建另一套 UID，
导致已有数据库报 `DB's last entity ID 11 is higher than 6 from model`。禁止以清库、重置
模型或吞异常修复；`ObjectBoxModelIdentityTest` 用迁移前固定模型验证所有身份，并经 native
库写入、重开和更新记忆、关联正文及候选记录。参数依据 [ObjectBox 官方处理器选项](https://docs.objectbox.io/advanced/advanced-setup)。

主库仍用原 kapt 处理器。首次冻结结构时，在干净的独立工作树串行运行
`./gradlew :app:kaptDebugKotlin --rerun-tasks --no-build-cache`，
核对 `build/android/app/generated/roomSchemas/com.ai.assistance.operit.data.db.AppDatabase/37.json`
的实体、索引、外键、默认值和 `identityHash`，确认 ObjectBox 模型及 UID 无差异。
各变体共享导出目录，采集期间不要并行启动其他变体。经独立审阅后将处理器生成的原文件
逐字节归档到 `apps/android/schemas/com.ai.assistance.operit.data.db.AppDatabase/37.json` 并核对摘要。
已有同版归档时只比较，出现差异即停止。不要手写、从当前版本推导历史快照或用候选输出覆盖已核准的原件。

`apps/android/schemas` 仅作为 androidTest 资产，构建不会将新导出自动写回。先完成快照归档，再单独运行
`./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.kiyori.data.db.AppRoomChainTest`。
复核运行前后的快照差异。该用例核对新建和同版重开时的身份、实体表存在性、聊天读写与外键检查结果。
历史逐边升级、默认值兼容和完整结构对照仍需可信旧库及独立验证，冻结前保持迁移 SQL 与处理器不变。

Windows：

```powershell
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

Windows 根 `gradlew.bat` 在启动 JVM 前按 `toolchains.json` 校验 `JAVA_HOME` 的实际
`java.runtime.version` 和 JDK 编译器。若准确版本已选中则直接使用；否则自动选择
`D:\01_Environment\Toolchains\Java\<jdk.directory>`，无需每次在新终端手动激活。
受管根目录可通过 `KIYORI_ENVIRONMENT_ROOT` 指定。选择仅作用于本次 Gradle 及其子进程，
不改调用终端、注册表或全局 `current`。准确 JDK 缺失或版本不符时明确失败，不从 PATH
启动旧 Java。完整 Rust/Android SDK 环境选择使用
`tools/android/activate.ps1`；IDE 直接启动 Gradle 的 JVM 需在 IDE 中配置。

Linux / macOS：

```bash
./gradlew :app:assembleDebug --no-daemon --console=plain
```

构建会同时验证：

- 唯一 Debug launcher
- 受控 player AAR 输入与 native owner
- 精确 commit 的 llama.cpp 与 MNN 产品 JNI 目标
- arm64 native ripgrep
- 16 KB 对齐的 shell identity launcher
- 生产 ToolPkg 生成输入

## 9. 独立核验 APK

激活准确 Android 环境后，统一使用
`tools/android/audit_android.py <apk> --expected-certificate-sha256 <可信证书摘要>`；
工具消费当前源码身份与 `toolchains.json`，核验下述完整边界，并拒绝已退役 Flutter 运行时，
签名锚点从可信历史基线或 keystore 公钥独立取得，报告可用 `--report <新路径>` 保存。
详见[Android 审计入口](../../../tools/android/README.md#apk-审计与历史保留)。

不能只凭 Gradle 退出码判断产物正确。至少检查：

```text
aapt dump badging build/android/app/outputs/apk/debug/app-debug.apk
apksigner verify --verbose --print-certs build/android/app/outputs/apk/debug/app-debug.apk
zipalign -c -P 16 -v 4 build/android/app/outputs/apk/debug/app-debug.apk
```

16 KB ZIP alignment 不等于 ELF segment alignment。native 产物还需要使用 NDK
`llvm-readelf -lW` 核对所有 `PT_LOAD` 不低于 `0x4000`。

APK 还应只包含 `arm64-v8a`、零重复 `.so` basename、一份共享模板 AAPT2，并包含
`libkiyori_search_jni.so` 与 `assets/operit_shell_exec`，同时不包含 `libsudo.so`。

## 10. 本机 Release APK 与签名

完整原生 Android Release 使用同一受管工具链：

```powershell
. .\tools\android\activate.ps1
.\gradlew.bat :app:assembleRelease --no-daemon --console=plain
```

标准目录为 `build/android/app/outputs/apk/release/`。未配置签名时生成
`app-release-unsigned.apk`，不能直接安装；配置签名后生成 `app-release.apk`。
当前 Release 关闭代码混淆与资源裁剪，构建通过不代表 R8 优化、设备安装或正式发行已验收。
代码优化实验仅使用 [Nightly 独立验收](android_validation.md#r8-与-jni-的独立检查)，
不要将实验开关写入共享配置或把 Nightly 当作签名 Release。

签名配置只从根目录已忽略的 `local.properties` 读取以下四项：

| 属性 | 内容 |
| --- | --- |
| `RELEASE_STORE_FILE` | 仓库外 keystore 的绝对路径；Windows 使用 `/`，并将驱动器冒号写为 `\:`，例如 `C\:/Keys/kiyori-release.keystore`，满足 properties 与 Lint 的转义要求 |
| `RELEASE_STORE_PASSWORD` | keystore 密码，只在本机填写 |
| `RELEASE_KEY_ALIAS` | 私钥 alias |
| `RELEASE_KEY_PASSWORD` | 私钥密码，只在本机填写 |

保护并备份 keystore 与密码，密钥不放进可清理的 `build/`、`work/` 或源码树。
当前 Debug/clone 也使用已配置的 Release 签名；与旧安装证书不同时，普通覆盖安装会被拒绝。
产品版本仍遵守未发布的 `0.1.0 / 1` 策略，旧高版本包的升级限制见
[Android 升级合同](android_installation.md)。

独立核验 Release 的 application ID、版本、唯一 launcher、非 debuggable、证书摘要和
ZIP/ELF 16 KB 对齐；证书锚点从 keystore 公共证书取得。现有 `audit_android.py` 完整入口
限定 Debug，不能把其 debuggable 条件直接用于 Release，也不能用构建成功替代签名验证。

## 常见问题

| 现象 | 检查方向 |
| --- | --- |
| Windows `Pinned JDK ... is missing or mismatched` | 按 `toolchains.json` 准备准确 JDK；核对 `KIYORI_ENVIRONMENT_ROOT` 或显式 `JAVA_HOME`，无需重复激活终端 |
| Linux/macOS 或 IDE 的 Java 版本错误 | 确认实际 Gradle JVM 与 `toolchains.json` 一致；IDE 直接启动 JVM 不经过 Windows wrapper |
| `sdkmanager` 不存在 | 把 Android Command-line Tools 的 `latest/bin` 加入 `PATH` |
| Android 许可证错误 | 重新运行 `sdkmanager --licenses` |
| NDK/CMake 不存在 | 安装本文件锁定版本，并核对 `ANDROID_HOME` |
| `npm ci` 报 lockfile 不一致 | 不要手工改 `node_modules`；同步更新对应 `package.json` 与 `package-lock.json` |
| WebChat 产物缺失 | 先执行 `npm --prefix apps/web-chat ci` 和 `npm run build:webchat` |
| AAR、模型或 subpack 缺失 | 重新下载四个归档并运行依赖准备脚本 |
| player input hash 或 native owner 失败 | 不要手工替换 AAR；重新运行受控准备脚本 |
| `libraries/terminal` 类或资源缺失 | 运行 `git submodule update --init --recursive libraries/terminal` |
| Gradle 内存不足 | 先关闭并发构建，再按本机内存审慎调整 `org.gradle.jvmargs` |

如问题仍未解决，请在 Issue 中提供完整命令、首个根因错误、操作系统、JDK/SDK/NDK 版本和经过
脱敏的必要日志；不要只提交最终的级联异常。
