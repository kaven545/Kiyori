# LibreOffice Android 构建输入

本目录固定文档工作台原生办公路线的源码、加载策略补丁与工具链。当前提供只读预检、显式补丁与配置入口，
尚未完成 native 构建、资源打包或 APK 接线。产品边界见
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
`autogen.sh`，写入其正常配置产物；`--jobs` 默认为 8。它不执行 `make`、安装 APK 或复制 `.so`。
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

这些是加载属性约束；NO_UPDATE 不能替代原生进程的网络隔离，也没有证明所有格式过滤器都不加载外部
图片/嵌入资源。native 编译、真实宏/外链样本和设备观察未完成前，不将源码补丁标记为 APK 已生效。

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

## 验证

```powershell
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_build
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
