# Android 独立身份与双应用并存

## 任务契约

- 日期：2026-10-01；基线：`b9aed877a8e9b5aa5808c6a2c73f3e7ef66676f1`，`main`，父仓库与 libraries/terminal 工作区干净。
- 目标：旧 Android 产品使用 `com.kiyori.android`，新跨平台产品保留 `com.kiyori`；独立安装、私有数据、终端及默认公共目录，便于设备对照。
- 范围：安装身份、显示名称、Provider/快捷方式、宿主绑定、共享路径、内置服务端口、项目链接、备份兼容、开发工具及文档。
- 非目标：不修改新项目，不自动迁移/删除设备数据，不更改 AIDL/JNI 源码 namespace，不安装设备、不发布 Release。
- 授权：用户要求修改、构建、提交和推送；libraries/terminal 先独立交付，父仓库再记录 gitlink。
- 回滚：保留 Git 历史及原 `com.kiyori` 安装；新包卸载不应删除旧包数据。公共文件迁移必须用户主动选择。

## 阶段与验收

1. 审计全局身份与平台共享资源，区分 Android 沙箱隔离和设备全局资源。
2. 修改身份与默认资源归属，保留格式和显式导入兼容；补充相关回归。
3. 执行身份/存储/终端专项检查与 Debug 构建，解析实际 APK 的包名、Provider、标签和终端组件。
4. 精确暂存审计、子模块与父仓库提交推送，核对新鲜克隆及远端 ref。

## 兼容与现场边界

- 包名改变产生新安装，不能覆盖或自动读取旧 `com.kiyori` 私有数据；备份由用户显式导入。
- 源码包名、AIDL/JNI、数据库与 ToolPkg ID 不等同于安装包名，不机械替换。
- 设备端双安装、权限授权、终端命令及原生 Office 启动必须独立验收，保持 `verification_pending`。
- 用户显式选择同一个公共文件/目录或远端 SSH 工作区时仍会共享该资源，应用身份隔离不提供外部资源副本。

## README 本轮说明

- 目标读者：安装对照版本的使用者和克隆旧 Android 工程的开发者。
- 变更理由：仓库已改名，包名和默认公共目录改变，需要正确的安装与迁移入口。
- 权威来源：Gradle application ID、Android Manifest、KiyoriPaths、libraries/terminal 宿主契约及实际 APK。
- 排版验证：已通过文档检查；中英文 README 在 1280px / 390px 本地预览，正文无横向溢出、断链或表格异常；外部徽章未联网加载。
- 双语核对：已核对 README.md / README.en.md 的仓库、应用标识、并存与显式数据迁移说明一致。

## 当前状态

`verification_pending`：实现、专项测试及 Debug 构建完成；设备双安装、终端/Office/Shower 现场验收待执行。

## 已确认设计

- 终端是主 APK 的 library；无需另造 `com.kiyori.android.terminal` 安装包，保留源码与 AIDL/JNI。
- Shower 曾按公共 Main 类杀进程，已改为宿主进程身份；公共服务默认端口与公共目录分离。
- Office 固定资源清单身份保留，宿主运行路径动态投影；本轮不重编 LibreOffice 原生核心。
- OAuth 独立 scheme 需要外部 OAuth App 配置匹配；无障碍 companion 是已有共享服务，源码不在本仓库。
- 新 Kiyori 尚无 APK；本轮产物与原 com.kiyori APK 可静态比较，实际设备验收另行执行。

## 验证与交付证据（2026-10-02）

- 应用 JVM 回归：8 个测试类、85 项全部通过，覆盖路径、显式旧路径保留、导出、备份、浏览器下载、FFmpeg/JS 与设置。
- libraries/terminal：`:terminal:testDebugUnitTest` 共 92 项，90 通过，2 项因未配置 `KIYORI_PTY_WSL_DISTRO` 跳过；`:terminal:assembleDebug` 通过。
- Python：`python -B -m unittest ci.test.test_android_coexistence ci.test.test_ffmpeg_runtime`，15 项通过。
- 架构：`check_architecture_boundaries.py --repository .`，phase=m03 通过；正式准备检查通过。
- 文档：`check_documentation.py --write-catalogs --base b9aed877a8e9b5aa5808c6a2c73f3e7ef66676f1`，551 文件、0 问题。
- MCP：TypeScript 类型检查和 `npm run build` 通过；随包脚本由实际源代码重建。
- Shower：使用父 Gradle Wrapper `-p tools/shower :app:assembleRelease --no-daemon --console=plain` 重建随包 JAR；DEX 包含宿主日志参数，APK 内字节与重建输入一致。没有发布 Release 产品。
- 首次 Debug 构建遇到目录改名前的 Shower DEX 增量缓存绝对路径；执行 `:showerclient:clean :app:assembleDebug --no-daemon --console=plain` 后通过（240 tasks）。仅清理生成目录。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，579720920 字节，`com.kiyori.android`，label `Kiyori Android`，versionCode 45 / versionName 0.1.0，arm64-v8a。
- APK SHA-256：`7078A10EDC49F18CF7C7D3A8BFA7A31A22A8DE05D5F652B2E81CBF2CFF851F25`。
- `aapt` 确认 10 个 Provider authority 全部归属新包，与先前 com.kiyori APK 无交集；终端 Service 存在。`apksigner` Debug V2 签名与 `zipalign -c -P 16 4` 均通过。
- libraries/terminal 已推送 `f260df669cda10d3ae09e60148dd128ebf808db3`；父仓库以本提交 gitlink 锁定。两仓库均为 private、独立维护。
- 未执行设备安装、真实终端/原生 Office/权限/OAuth 现场验收；新跨平台工程仍为空，尚无 APK 可进行最终两产品对照。保留 `verification_pending`。
