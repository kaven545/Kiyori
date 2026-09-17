# LibreOffice Android 构建输入

本目录固定文档工作台原生办公路线的源码与工具链。当前提供只读预检和显式配置入口，
尚未完成 native 构建、资源打包或 APK 接线。产品边界见
[原生办公引擎集成](../../docs/doc-src/architecture/document_engine_integration.md)。

## 固定输入

`source_lock.json` 固定 LibreOffice `libreoffice-26.2.6.3` 的完整 commit、NDK r29、ARM64、
Android API 26 与上游 Android SDK 35。这里的 SDK 35 属于 LibreOffice 源码构建，
不改变 Kiyori 的 compileSdk 37、targetSdk 36。

源码必须提前放入独立 Linux 构建目录；脚本不克隆、不安装包、不改写全局环境、不接受浮动分支。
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
不等于 configure、编译或运行成功。加入 `--configure` 后，只有预检通过才在指定源码目录运行
`autogen.sh`，写入其正常配置产物；`--jobs` 默认为 8。它不执行 `make`、安装 APK 或复制 `.so`。
构建调用使用参数数组和 WSL `--exec`，路径不会交给 shell 二次解释。

## 资源与许可证

- 源码许可证输入为 `COPYING`、`COPYING.MPL`、`COPYING.LGPL`；`instdir/LICENSE` 和
  `instdir/NOTICE` 是构建生成的分发清单，必须在未来打包阶段核验。
- `download.lst` 固定上游外部源码归档及其校验信息；后续构建需记录实际下载闭包与 hash。
- `android/Bootstrap/Makefile.shared` 的 `link-so` 定义合并核心、NSS/SQLite 和 C++ runtime 输出。
- `android/source/build.gradle` 定义字体、types/services RDB、registry/filter、断词数据和 bootstrap
  配置来源。后续 Kiyori 资源生成必须保留对应来源与许可证，不能直接复制研究 APK。
- `native_outputs` 是上游预期库清单，不是已生成、已验证或可直接打包的证明。ELF 16 KiB、
  C++ runtime 唯一性、资源隔离、source offer 和格式往返仍在原生集成验收范围内。

## 验证

```powershell
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_build
$env:KIYORI_OFFICE_TEST_WSL = 'Ubuntu-26.04'
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_office_native_build
```

默认运行无外部依赖测试；显式设置 `KIYORI_OFFICE_TEST_WSL` 后增加只读 WSL 参数传递验证。
测试覆盖错误源码、脏源码、错误 NDK、缺失工具/库/许可证、路径边界、并行度及检查失败时拒绝配置。
不会安装软件或开始 LibreOffice 编译。
