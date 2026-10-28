# RealSR 固定运行时

`source.properties` 固定 RealSR-NCNN-Android 1.13.2 的来源、长度与 SHA-256。
Gradle `PrepareRealSrRuntimeTask` 下载官方 APK 到 `.cxx/android/app/sources/`，
仅提取程序与依赖白名单到 `build/android/app/generated/realSr/`，检查 arm64 和 16 KB 段对齐。
运行依赖以 `.gzip` 后缀的 gzip 数据打包，在使用前有界解压、校验摘要并隔离于私有目录；
不能使用 `.gz` 后缀：AGP 合并 assets 时会自动解压并去掉该后缀，破坏依赖隔离。
程序从 nativeLibraryDir 执行，不替换 Kiyori MNN，也不在安装包中产生可直接加载的同名依赖。

本目录不包含模型权重或 APK。模型元数据固定 ZIP 压缩数据范围和解压 SHA-256，
用户只下载选中的模型，支持断点继续，无需完整下载发布包。
用已核验的官方发布包重建清单：

```powershell
.\.venv\Scripts\python.exe tools/realsr_runtime/generate_catalog.py --apk .cxx/android/app/sources/realsr-1.13.2.apk
```

生成器拒绝不匹配的 SHA-256，不复制权重。更新时核对模型 CLI 参数、元数据、许可、
构建白名单和[图片处理合同](../../docs/doc-src/contracts/image_processing.md)。
`:buildSrc:test` 覆盖模型排除、依赖隔离与摘要失败；实际设备和质量需另行验收。
CI 在完整 APK 审计后执行 `audit_apk.py`，对实际制品检查 30 个模型元数据、
模型权重排除、13 个隔离 ELF、依赖摘要与独立 C++ 符号闭合。
完整 Android 审计也调用该独立入口，并将证明绑定实际 APK 摘要；宿主 JNI 与独立 CLI
分别检查符号闭合，不允许跨进程借用导出来掩盖任一组的缺失。
