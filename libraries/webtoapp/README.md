# WebToApp 内置模块

固定来源为 `shiaho777/web-to-app@6b5a8469439360c62a9bb0851711b346b0a7400d`，
许可证原文为 [Unlicense](upstream/LICENSE)。来源、所有权和兼容边界见
[正式合同](../../docs/doc-src/contracts/webtoapp_packaging.md)，阶段状态见
[专项](../../docs/TODO/webtoapp_integration/index.md)。

## 维护入口

- `upstream/` 与 `upstream.json`：原始源码及逐文件 SHA-256，不直接编辑。
- `src/main/java/com/webtoapp/embedded/`：独立存储、宿主设计接口和工作区构建 IPC。
- `tools/webtoapp/integration.py`：构建前审计和生成式适配。
- `tools/webtoapp/configure_build.py`：显式物化 Gradle 适配与上游任务类型，更新后审阅差异。
- `:webtoapp:shell`：保留上游 runtime-only 模板构建，不依赖 Kiyori 产品源码。

## 本地验证

在仓库根目录使用项目 Python 和 Gradle：

```powershell
.\.venv\Scripts\python.exe -B tools/webtoapp/integration.py audit
.\.venv\Scripts\python.exe -B tools/webtoapp/test_integration.py
.\gradlew.bat :webtoapp:testDebugUnitTest --no-daemon --console=plain
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

生成目录在根 `build/android/webtoapp`；内嵌模板和最终 APK 不提交到源码。
上游升级必须明确调整固定 revision 和文件锁，再核对适配补丁、模板及实际生成应用。
