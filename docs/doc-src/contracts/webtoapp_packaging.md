# 网页打包内置合同

## 来源与职责

网页打包使用 `shiaho777/web-to-app@6b5a8469439360c62a9bb0851711b346b0a7400d`。
`upstream.json` 保留导入时逐文件 SHA-256，不把本地修复伪装成上游原文。
`libraries/webtoapp/upstream` 的已审阅安全修复由 `source-patches.json` 逐文件记录原始哈希、
修复后哈希与理由，且必须匹配固定的上游 revision；未登记的增删改或补丁来源不匹配一律拒绝。
`tools/webtoapp/integration.py` 审计实际输入后生成命名空间和兼容适配。
来源许可证为 Unlicense，第三方依赖保留各自许可。阶段证据见
[内置专项](../../TODO/webtoapp_integration/index.md)。

工具箱稳定 ID 为 `toolbox.html_packager`，对外呈现名称为「应用工坊」（英文 `App Studio`，检索关键词保留「网页打包」与 `WebToApp`）。
工具箱、AI 抽屉、快捷工具及旧导航路由均进入同 APK 非导出的 `com.webtoapp.ui.MainActivity`。
项目、编辑器、预览、签名、打包和可选运行时仍归 WebToApp owner；不重写其业务，也不要求另装上游应用。

## 进程、存储与外观

`:webtoapp` 是打包工作台及构建 owner。原版预览信任隔离和 Node 子进程加 `webtoapp_`
前缀；宿主 Application 在这些进程只初始化模块，不启动主进程 AI、数据库、Mihomo 或播放器。
模块文件、缓存、偏好和数据库使用 `webtoapp` 命名空间；此处不构成同 UID 权限沙箱。
共享资源加 `wta_` 前缀，FileProvider 使用独立类和 `${applicationId}.webtoapp.*` authority。
上游快捷方式启动器保留导出能力，桌面重放的 payload 必须先通过原版 HMAC 校验；
普通工作台与预览 Activity 不导出，不注册第二个系统浏览器或启动器。

宿主通过 `WebToAppChrome`（`KiyoriWebToAppChrome`）向 `:webtoapp` 注入 Kiyori 唯一设计系统：
色板、Typography、Shapes、动效与减弱动效偏好、`KiyoriAlertDialog`、`KiyoriModalBottomDrawer`、
`KiyoriSearchField`、`KiyoriBottomBarRow/Item`、`KiyoriTopBarIconButton/Actions`、`KiyoriSettingsGroupCard`
与 `KiyoriSettingsIconBadge`。外观与语言快照由主进程 `WebToAppLauncher` 经 Intent 交接，
子进程不打开宿主 DataStore；首次进入直接同步 Kiyori 语言并进入三栏工作台（项目 / 工具 / 设置），
不再展示独立语言选择、三页产品引导、启动权限弹窗、上游“关于”宣传页、重复的外观/语言入口或独立 AI Key 配置页。
全工作台取消所有向内收起/缩放回退动画（替代上游 `WtaSwipeBack` / `WtaTransitions` 并为 `:webtoapp` 及桥接 Activity 关闭系统预测性缩放回退），
统一采用水平滑动逐级回退，并由 `BackNavigationGuard` 与 `BackHandler` 保障搜索、标签页与多级子页准确逐级退栈。

通用能力经非导出主进程桥接窗口复用 Kiyori 唯一 owner，并保留 `:webtoapp` 返回栈：
外观设置委托 `WebToAppAppearanceActivity`，AI 协作委托 `WebToAppHostAiChatActivity`（复用
`AIChatScreen` / `ModelConfigScreen`），文件浏览委托 `WebToAppHostFilesActivity`（复用
`FileManagerSessionStore`），系统权限与开源协议委托 `WebToAppHostUtilitiesActivity`，
Windows 导出委托 `WindowsWebExportActivity`（HTML/前端项目直接交接本地目录，无需二次导入）。
APK 构建由进程级 `WebToAppBuildSessionManager` 持有可取消、可重入会话，支持原子发布到
`Download/Kiyori/WebApps/`。

网络客户端通过非导出的主进程网络代理桥查询唯一 Kiyori 网络 owner；不创建第二个 Mihomo。
生成的应用保留自己的网络配置，不连接 Kiyori 代理桥。

## AI 协作与 `web_packager` 工具

主进程注册内置工具 `web_packager`（`StandardWebPackagerTools` + `assets/packages/web_packager.js` +
`Tools.System.webPackager`），通过非导出同 UID 跨进程服务 `WebToAppAgentService`（`:webtoapp`）
经 `Message.replyTo = Messenger(...)`（超过 48 KB 自动走文件交接规避 Binder 限制）全程后台直接操作唯一
`WebAppRepository`、`AppCategoryRepository`、`ApkExportPreflight` 与 `ApkBuilder`，无需先打开工坊界面：
支持 `diagnose` 连接自检、一步到位 `pack_apk`（支持相对工作区路径如 `workspace/my-app`、单文件/内联 HTML 与网址自动建项/复用并签名构建、原子导出至 `Download/Kiyori/WebApps/`），
以及完整细粒度项目增删改查、构建历史查询、分类管理、缓存清理、Windows 桌面应用导出与可选拉起工坊界面。

## 独立模板与依赖

`:webtoapp:shell:assembleRelease` 从原版运行时子集构建唯一模板，保留原版 reduced strings、
R8、权限和 native 接线。模板通过生成资产进入宿主构建目录，源 assets 不保存生成 APK。
上游导出器只能选择此模板，禁止把 Kiyori APK 作为导出输入；模板缺失明确失败。

独立壳在配置 `generateShellStrings` 时从仓库根目录选择 `.venv` 的 Python 路径并声明为任务输入。
生成动作只通过 Gradle 注入的 `ExecOperations` 调用指定解释器，读取已同步的运行时源码、壳覆盖目录
及上游翻译，写入壳构建目录下的 `generated/shellStrings`。解释器不可用或脚本非零退出时构建失败。
适配规则由 `tools/webtoapp/configure_build.py` 维护，须与壳脚本和 `GenerateShellStringsTask` 同步。

模板是独立 APK，保持原版 API23 兼容 Compose；内置宿主库使用 Kiyori 已有 Compose ABI。
内置库的版本常量保留上游 `2.9.9 / 93`，供备份与诊断解释来源；Kiyori 实际安装身份
仍为 `com.kiyori / 0.1.0 / 1`，模板辅助 APK 的安装版本也固定为 `0.1.0 / 1`。
宿主 Cronet 使用阅读已供应的同一制品，编译也以该制品校验。Gecko Java/资源保留，
native/omni 由上游按需供应；裁剪只作用于 Gecko AAR，不全局排除 Office 所需的同名库。
自定义构建任务类型归 `buildSrc`，protoc 使用固定工具和标准定义，避免依赖旧 AGP DSL。

宿主和独立壳从各自的 NDK 过滤集取得原生目标 ABI。宿主只取 `arm64-v8a`，壳另含
`armeabi-v7a`、`x86`、`x86_64`。每个变体依赖对应的 CMake 构建任务，在该配置目录的
`<hash>/obj/<ABI>/` 下分别核对 `node_launcher` 和 `go_exec_loader`。同一目标的全部 ABI
必须来自同一个配置散列目录，且每个 ABI 恰好有一个非空普通文件。层级异常、缺项、额外 ABI、
链接或同名多候选均阻止该目标同步。核对后才将
文件按 `lib<目标名>.so` 同步到该变体独占的目标目录，保留原生可执行权限。

示例项目的依赖清单属于实际打包输入：Go 与 Composer 模板携带对应锁文件，三个 Vite 示例
保留根 HTML 入口。修改清单后必须同步中文、英文、阿拉伯文副本、内容修订标识和来源补丁；
不能将旧共享依赖归档标记为已经安装新清单。更新后的示例由原依赖管理器按清单安装。
Echo 模板要求 Go 1.26.12，Go 下载器固定同版官方归档大小和 SHA-256；Laravel 12 模板
要求 PHP 8.2+，Django 5.2 要求 Python 3.10+，内置运行时满足这些下限。
维护时分别验证实际页面、依赖锁定结果及公开漏洞公告；本机夹具不代替 Android 可选运行时验收。

## 工作区直接导出与兼容

AI 工作区 Android 导出保持原有设置和完成回调，由 `WebToAppBuildClient` 将源目录复制为
一次性快照，通过 Messenger 绑定非导出构建服务，调用同一个上游 `ApkBuilder`。
进度回到主线程；取消发送任务 ID，构建终态后由服务清理其输入快照。
只有实际得到完整签名 APK 后，宿主才原子发布到既有主动导出目录。
服务断连和构建错误必须作为失败返回，不能把“打开工作台”报告成“导出成功”。

首次构建检查旧网页导出的签名文件；存在时导入到模块签名 owner，成功后记录迁移。
迁移失败明确报错，不换签名继续导出。原始签名文件保持可恢复，不记录密码或私钥。

Windows 导出沿用既有 owner 和模板，由网页打包工作台的 Windows 动作打开。
它与 AI 工作区 Windows 导出共用原实现，不因引入 Android 工作台移除能力。

## 验证边界

静态验证覆盖逐文件来源、资源前缀、非导出入口、进程/Provider 隔离及模板选择。
Context JVM 测试覆盖文件、偏好和数据库命名空间；APK 审计须同时检查宿主和内嵌模板。
最终验收还需在真实设备创建 URL/HTML/前端项目、预览、取消导出、生成签名 APK、
独立安装运行、用旧签名覆盖升级，以及 Back/配置重建/主题切换。
构建与静态通过不代替这些现场证据。
