# APK 逆向工具运行资源

本目录定义 APK 逆向工具的 Android 运行资源布局。

本目录的四个 `.jar` **由 Git 跟踪**，是构建 APK 的必需输入：`apktool` 在
[生产预置清单](../../../../tools/example_packages/packages_whitelist.txt) 内，
`GenerateBundledToolPkgAssetsTask` 会把本目录打进 `assets/packages/apktool.toolpkg`，
2026-09-17 观察该条目在 Debug APK 中为 25.7 MiB。删除它们会直接构建失败。

它们不改为按需下载，原因是上游没有等价的可下载产物：这四个 JAR 是对上游发行版打补丁、
裁剪并重新 dex 打包后的结果，只能由 [build_runtime_android_resources.ps1](../../build_runtime_android_resources.ps1) 生成，
而该脚本依赖 Windows、本机 JDK 21 与本机 Android SDK 的 `android.jar`，无法在 CI 中复现。

## 产物来源与校验

下表记录 2026-09-17 观察到的已跟踪产物。重新生成后必须同步更新本表。

| 产物 | 字节数 | SHA-256 | 上游来源 |
| --- | --- | --- | --- |
| `apktool-runtime-android.jar` | 5190028 | `f043f4e72f3dbad65a6676814d775144654e41c58e6bc00c61e8fb1ff9eea94d` | `org.apktool:apktool-cli:3.0.1` + `runtime_patch_src/brut/**` 补丁 + `aapt2-arm64-v8a` |
| `jadx-runtime-android.jar` | 14332003 | `cda7b7c8da5d5db51703113fd096be66ec5a4aa65c6673e0b1d65c7a22e62987` | `jadx v1.5.2` release `jadx-1.5.2-all.jar` + `runtime_patch_src/jadx/**` 补丁 |
| `apk-reverse-helper-runtime-android.jar` | 3176318 | `5f9acea136d2d02a25eccb8d1541e876a07d84d73130be035e84b21b34849372` | 本仓库 `runtime_helper/` 源码 |
| `android-framework.jar` | 4488013 | `5dd984016ed5a5eb0eef866e2c6e8cd352e1427828ec23adb18005cf5648f3d7` | 本机 Android SDK `platforms/*/android.jar` |

重新打包统一使用 R8 `9.0.32`。

## 已知限制

- 生成脚本只在 Windows PowerShell 下可用，且需要 `JAVA_HOME` 指向 JDK 21、
  `local.properties` 的 `sdk.dir` 指向含 `platforms/*/android.jar` 的 Android SDK。
- 上述 SHA-256 记录的是当前已跟踪的字节，不代表脚本重跑必然逐字节可复现。

## 资源分层

| 资源 | 职责 |
| --- | --- |
| `apktool-runtime-android.jar` | `brut.androlib.*` 与 Android 专属 `prebuilt/android/aapt2` |
| `android-framework.jar` | 独立的 Android framework 资源，不重复嵌入 apktool JAR |
| `jadx-runtime-android.jar` | 无界面的 JADX APK 处理链 |
| `apk-reverse-helper-runtime-android.jar` | 稳定 helper 接口与 native 分析辅助 |

## 加载与打包契约

- 所有运行 JAR 都必须是包含 `classes.dex`、可由 Android 加载的 dex-jar。
- 使用 `ToolPkg.readResource(...)` 与 `Java.loadJar(..., { childFirstPrefixes: [...] })` 加载；JS 只负责参数、资源提取和结果组织。
- 不调用 CLI、终端子进程或 `runJar`。JADX 或 helper JAR 缺失时明确失败。
- JADX 的 `jadx.core.dex.visitors.SaveCode` 修补避开较新 JDK 专属的 `PrintWriter(File, Charset)`。
- 打包移除桌面 GUI、`jadx-script`、`java-convert`、`aab-input`、`java-input` 和 `raung`，以及 Windows/Linux/macOS 的 `aapt2`。
