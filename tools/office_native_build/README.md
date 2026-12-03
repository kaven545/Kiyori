# LibreOffice Android 构建输入

本目录固定文档工作台原生办公路线的源码、补丁与工具链。提供只读预检、显式补丁、配置、核心编译及
独立资源生成、ELF 闭包核验及显式候选 APK 接线。真实三格式页面与设备验收尚未完成。产品边界见
[原生办公引擎集成](../../docs/doc-src/architecture/document_engine_integration.md)。

## 固定输入

`source_lock.json` 固定 LibreOffice `libreoffice-26.2.6.3` 的完整 commit、NDK r29、ARM64、
Android API 26 与上游 Android SDK 35。这里的 SDK 35 属于 LibreOffice 源码构建，
不改变 Kiyori 的 compileSdk 37、targetSdk 36。

源码必须提前放入独立 Linux 构建目录；脚本不克隆、不安装包、不改写全局环境、不接受浮动分支。
首次在干净的固定 checkout 上显式加入 `--apply-patches` 应用仓库锁定补丁。源码版本保持上游 commit，
仅允许 `source_lock.json` 登记的工作文件差异；其他修改和文件模式变化会阻止应用及配置，不自动覆盖。
Windows 使用仓库 `.venv` 启动，再通过 `--wsl-distribution` 调用已有 WSL 环境；Linux 使用仓库
`.venv/bin/python`。只支持已核对的 Linux x86_64 主机和 Android ARM64 输出。

```powershell
.\.venv\Scripts\python.exe -B tools/office_native_build/prepare.py `
  --wsl-distribution Ubuntu-26.04 `
  --source /absolute/path/to/libreoffice-source `
  --ndk /absolute/path/to/android-ndk-r29 `
  --sdk /absolute/path/to/android-sdk
```

默认只读输出 JSON，汇总缺失项并以非零退出码拒绝不完整输入。`ready=true` 只表示预检项目通过，
不等于 configure、编译或运行成功。`--apply-patches` 在工具链预检前应用已审阅补丁，随后仍汇总缺失依赖；
此时退出码非零不代表补丁未应用，应检查 JSON 的 `facts.source_patch`。重复执行完整已应用补丁没有副作用。
加入 `--configure` 后，只有预检通过才在指定源码目录运行
`autogen.sh`，写入其正常配置产物；`--jobs` 默认为 8。单独配置不执行 `make`。
加入 `--build` 后执行顶层 `make -j8 ENABLE_ANDROID_LOK=TRUE`（并行度来自 `--jobs`），
跳过上游 Viewer APK/独立 Gradle/Lint，只生成 LOK 核心及其构建输入，不安装 APK 或复制 `.so`。
配置与编译持续输出到调用者的日志；失败以实际退出码返回。configure 失败时不继续 make。
构建调用使用参数数组和 WSL `--exec`，路径不会交给 shell 二次解释。

## 固定加载策略

上游 26.2.6.3 的 `lo_documentLoadWithOptions` 在 Android 下直接使用 `MacroExecMode::USE_CONFIG`，
不遵守 `EnableMacrosExecution=false`；`UpdateDocMode` 仅在注释里。因此不能只由 JNI 传参数声称安全。
`patches/0001-controlled-document-load.patch` 修改这一入口：强制 NEVER_EXECUTE、NO_UPDATE，并将
`ReadOnly=true` 传递给实际组件加载器，供独立导出回读使用。默认编辑加载仍保持 ReadOnly=false。

源码锁记录补丁文件、上游文件与应用后文件的 SHA-256。工具验证精确基线、改动路径和模式，拒绝
目标及父目录符号链接，以二进制 stdin 执行 `git apply --check` 后再应用；不更改 index，不使用三方合并、
部分应用或自动回滚。恢复采用审阅后的反向补丁或另一份固定 checkout，不能重置未知工作。
补丁延续上游 MPL-2.0，随分发来源一起保留。

`additional_patches` 固定 `0002-shared-cxx-runtime.patch`：上游链接命令原先显式加入
`-lc++_static -lc++abi`，会在 Kiyori 已有共享运行时以外再嵌入静态实现；改为
`-nostdlib++ -lc++_shared` 并显式要求 16 KiB LOAD 对齐。NDK 和上游源码版本不变。
多补丁入口逐文件验证完整原版/完整补丁摘要，允许旧的加载补丁已应用而新增链接补丁尚待应用；
一次性 `git apply --check` 后只应用未应用的完整补丁，拒绝部分修改与额外差异。
不能在该源码树的编译进程仍运行时应用新补丁。共享运行时是否真正满足核心所有导入，仍须用
最终 ELF 与 Kiyori APK 内唯一 `libc++_shared.so` 核验，源码补丁不能替代这项证据。

`0003-lok-argument-dispatch-completion.patch` 修复 LOK 带参数的 Sfx dispatch 完成语义：
Writer 字体、字号和表格等请求可能已经 `Done`，却没有设置返回项。仅当 LOK 活跃、请求已完成且
没有显式返回值时，补充明确成功的 `SfxBoolItem`，与无参数路径的完成判断保持一致。
显式 false 和未完成请求保持原结果；宿主依旧拒绝 DONTKNOW、缺失结果及超时，不能据此自动重放。
补丁随资源清单和 source offer 分发，必须重编核心并核对最终 ELF；主机守卫测试不能代替设备上的编辑往返。

`0004` 至 `0011` 固定 Writer 手机流式布局：SDI 声明显式 `WidthTwips`/`HeightTwips` Int32 参数，
view 持有稳定逻辑视口，浏览宽高及 240 twip 边距不再随临时瓦片/缩放设备变化；受控布局去除
200 mm 固定最小宽度，仍保留对象自身最小尺寸。LOK 布局选择不写全局用户视图偏好；显式
`.uno:KiyoriControlledLayout` 初始化恢复分页布局并保持原有 modified 状态；DOCX 导出不将受控手机视口
写成 Web 阅读偏好。全部十一份补丁逐文件锁定，
不新增 JNI 导出；新核心与完整补丁/source offer 必须一同重建并核验，设备流式输入与往返另行验收。

这些是加载属性约束；NO_UPDATE 不能替代原生进程的网络隔离，也没有证明所有格式过滤器都不加载外部
图片/嵌入资源。固定补丁已随真实核心进入显式候选 APK，但真实宏/外链样本和设备观察尚未完成，
不能将源码策略与打包证据表述为运行时隔离验收通过。

## 资源与许可证

- 源码许可证输入为 `COPYING`、`COPYING.MPL`、`COPYING.LGPL`；`instdir/LICENSE` 和
  `instdir/NOTICE` 是构建生成的分发清单，必须在未来打包阶段核验。
- `download.lst` 固定上游外部源码归档及其校验信息；后续构建需记录实际下载闭包与 hash。
- `android/Bootstrap/Makefile.shared` 的 `link-so` 定义合并核心、NSS/SQLite 和 C++ runtime 输出。
- `android/source/build.gradle` 定义字体、types/services RDB、registry/filter、断词数据和 bootstrap
  配置来源。后续 Kiyori 资源生成必须保留对应来源与许可证，不能直接复制研究 APK。
- `native_outputs` 是上游预期库清单，不是已生成、已验证或可直接打包的证明。ELF 16 KiB、
  C++ runtime 唯一性、资源隔离、source offer 和格式往返仍在原生集成验收范围内。
- 应用的 `cpp/office/upstream/manifest.json` 另行固定 C ABI 头文件原始摘要；CMake 必须与本目录
  source lock 的 commit 一致。`kiyori_office_bridge` 是已编译的调用桥，不包含 LOK 核心或字体资源。

### 生成独立资源

`resources.py` 镜像固定上游 `copyAssets` / `copyUnpackAssets` 规则，使用已校验 SHA-256 的
`android/mobile-config.py` 裁剪注册表。调用该上游脚本仍使用当前仓库 Python。
Windows 经只读 WSL UNC 读取构建文件，不在上游树中写入资源，不使用下载的第三方 APK。

```powershell
.\.venv\Scripts\python.exe -B tools/office_native_build/resources.py `
  --wsl-distribution Ubuntu-26.04 `
  --source /absolute/path/to/libreoffice-source `
  --output work/office-resources-candidate
```

输出必须是新目录。`assets/program/`、`assets/share/` 存放直接访问的资源，`assets/unpack/` 供后续
启动 owner 解包到专用数据目录。上游 `cppuhelper/source/paths.cxx` 和
`desktop/source/app/appinit.cxx` 写死 `file:///assets/program/unorc`，不能仅改 bootstrap URL
就把资源移到子目录；合并进 APK 时必须核对路径冲突。生成器核对 Android ARM64、
API 26、NDK、application ID 和编辑配置，校验必要字体/RDB/registry/filter/许可证是否完整，
逐文件记录来源、长度与 SHA-256。发布目录前复核输入与源码，失败只清理本调用创建的临时目录。
已有输出和用户文件不覆盖，构建树内部生成链接可读取，越出构建树的输入链接明确拒绝。

`assets/office/manifest.json` 记录 source commit、全部固定补丁、资源规则及输入摘要，含随包字体清单与
中文字体限制；完整 LICENSE/NOTICE/COPYING 和修改补丁在 `assets/office/licenses/` 保留。该资源产物显式标记
`native_runtime_verified=false`，不能独立当作可加载运行时。真实 native 资源、许可证完整性及
设备加载仍需验收；最终打包后还必须逐项比对清单。

上游 `sal/android/lo-bootstrap.c:lo_apkentry` 拒绝压缩 ZIP 条目，因此最终 APK 中由 LOK
直接访问的办公资源必须使用 STORE，而不是只保证文件存在。解包使用 AssetManager 的输入另行核验。
fontconfig 将 `@@APPLICATION_ID@@` 替换为 `com.kiyori`，初始化 owner 必须建立可写 fontconfig
缓存目录。随包沿用上游拉丁字体，中文来自 `/system/fonts`，不分发无授权宋体；字体替代可能改变分页。
Kiyori 的 APK `program/bootstraprc` 把 `UserInstallation` 固定在专用数据目录的 `profile`，而
`vcl/unx/generic/fontmanager/helper.cxx:psp::getFontPath` 在其后追加 `user/fonts`，因此随包字体
输出到 `unpack/profile/user/fonts`。不能照搬上游未指定独立 profile 时的 `unpack/user/fonts`。

Android JNI 调用 `hook_2(program, nullptr)`，由上述配置提供 profile。固定上游的
`desktop/source/lib/init.cxx:lo_initialize` 遇到非空 profile 参数时会同时覆盖
`BRAND_BASE_DIR=program/..`，把 registry 和 bootstraprc 查找从 APK `/assets` 错移到解包目录。
不能通过再次传入相同 profile URL 来强化配置，也不能靠复制第二份 share 目录掩盖该冲突。

固定 26.2 的断词由 ICU 与 `Library_i18npool.mk` 链接的 `OpenOffice_dat` 提供，
`breakiterator_unicode.cxx` 使用 `udata_setAppData`。上游 Android 资产规则中残留的 `*.data`
仅按“存在则复制”处理，不作为必需文件；`CustomTarget_breakiterator.mk` 当前生成 `.brk` 和 C
源码，而非这些历史 `.data`。相关三份源码摘要也纳入资源规则锁，实际中文断词仍须核心与设备验收。

## 验证

### 原生候选包与最终 APK

核心编译成功后运行 `native.py`，输入固定构建树、`resources.py` 输出目录、Kiyori 已有播放器
AAR、NDK `llvm-readelf` 与 ARM64 API 26 stub 目录。它检查全部 14 个库的 ELF64/AArch64、
SONAME、NEEDED、16 KiB LOAD、bootstrap 导出以及依赖图内的强符号与版本引用。
系统符号必须来自 API 26。弱未定义符号允许为空，不用字符串存在性替代符号表。
bootstrap 必需导出包含 `libreofficekit_set_javavm`：宿主使用 `dlopen` 不触发上游 `JNI_OnLoad`，
桥接必须在调用 `libreofficekit_initialize` 前显式注册当前 JVM。

```powershell
.\.venv\Scripts\python.exe -B tools/office_native_build/native.py `
  --wsl-distribution Ubuntu-26.04 --source /absolute/path/to/libreoffice-source `
  --resources work/office-resources-candidate --player-aar apps/android/libs/mpv-player-arm64.aar `
  --readelf D:/path/to/ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-readelf.exe `
  --api-libraries D:/path/to/ndk/toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/lib/aarch64-linux-android/26 `
  --output work/office-runtime-candidate
.\gradlew.bat :app:assembleDebug '-Pkiyori.office.runtimeDirectory=work/office-runtime-candidate' --no-daemon --console=plain
.\.venv\Scripts\python.exe -B tools/office_native_build/audit_apk.py `
  --apk build/android/app/outputs/apk/debug/app-debug.apk --runtime work/office-runtime-candidate
```

输出含 `assets` 与 13 个 `jniLibs/arm64-v8a/*.so`；第 14 个 C++ 库仅消费播放器 AAR，
不复制、不使用 `pickFirst`。`office/native-manifest.json` 绑定资源清单原始字节摘要、source commit、
播放器 AAR 和最终实际库的摘要。原始构建树 C++ 库的摘要单独保留，不冒充 APK 中选定的运行时。
此目录是忽略的本机构建产物，不提交到仓库，不构成外部发布或 source offer 已验收。

Gradle `PrepareOfficeRuntimeTask` 核对清单、文件摘要、额外输入与唯一 C++ owner 后，复制到自己的
生成目录；app 只配置任务和 Variant source 接线。办公库保留已验证字节，直接读取资源配置为 STORE。
最终 `audit_apk.py` 再核对 APK 的实际内容、两个清单、14 库、全部资源与压缩方式。
每个 Variant 必须包含办公运行时；输入优先级为 `-Pkiyori.office.runtimeDirectory`、
本机 `local.properties` 中同名键、最后 `apps/android/libs/office-runtime-arm64`。本机可设置
`kiyori.office.runtimeDirectory=work/office-runtime-candidate` 后直接运行标准 `assembleDebug`。
路径相对仓库根目录，也可使用绝对路径；本机配置与生成产物不提交。缺少产物时 Gradle 输入校验失败，
不得恢复过去“无办公核心也成功生成 APK”的行为。CI 同样需要预先准备固定源码产物，
此接线不自动下载或重新编译核心，也没有上传/发布运行时产物。
显式参数须作为单个带引号的 PowerShell
参数传递。不得把候选包、ELF 审计或 `device_verified=false` 的清单宣称为真实文档/设备验收。

设置 `KIYORI_OFFICE_TEST_APK` 为候选 APK 绝对路径后，可运行
`:app:testDebugUnitTest --tests '*DocumentOfficePackagedRuntimeTest'`，让生产资源准备代码验证实际
APK 的首次解包和再次打开；不设置时该专项显式跳过。它不执行 Android linker 或打开真实文档，
不能替代手机上的初始化、排版与格式往返。

### 可重复的真实格式验收输入

`samples.py` 创建无用户数据的 DOCX/XLSX/PPTX 输入、彩色透明图片和带摘要的 `manifest.json`，
不执行文档、不访问网络、不覆盖已有目录。它复用本机已安装的可选 SDK：本轮记录为
python-docx 1.2.0、openpyxl 3.1.5、python-pptx 1.0.2、Pillow 12.3.0；不自动安装依赖。
版本写入每次清单。ZIP 时间及文档时间固定，PPTX 图表内嵌工作簿也规范化。

```powershell
.\.venv\Scripts\python.exe -B tools/office_native_build/samples.py --output work/office-acceptance-candidate
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_samples
```

样本覆盖中英文/字体替代、页眉页脚、页码、分页、合并表格、图片、透明度、两工作表、
日期/百分比/错误公式、跨表依赖、图表、幻灯片主题/母版、形状/表格和备注。
清单中的计算值是供真实引擎核验的期望，SDK 不替引擎计算；`engine_verified` 与 `device_verified`
初始均为 false。生成器回读只能验证结构输入，真实显示、对象保真、保存往返与打印仍要单独实测。
没有 SDK 的 CI 会明确跳过这组可选样本测试；常规 native 构建检查不因此新增依赖。

### 定向回归

```powershell
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_build
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_resources
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_package
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_bridge
$env:KIYORI_OFFICE_TEST_WSL = 'Ubuntu-26.04'
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_build
```

默认运行无外部依赖测试；显式设置 `KIYORI_OFFICE_TEST_WSL` 后增加只读 WSL 参数传递验证。
测试覆盖真实临时 Git 仓库的补丁应用与幂等、无关修改保留、摘要/链接/模式错误、错误 NDK、
缺失工具/库/许可证、路径边界、并行度及检查失败时拒绝配置。
不会安装软件或开始 LibreOffice 编译。
桥接套件需要 Linux g++/JDK（Windows 使用显式 WSL）；构建并运行 C++ C API 和独立 JVM 的 JNI
错误路径检查，不启动真实 LibreOffice。源头文件/许可证摘要检查在所有平台执行。
