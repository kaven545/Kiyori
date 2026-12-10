# 网页打包内置合同

## 来源与职责

网页打包使用 `shiaho777/web-to-app@6b5a8469439360c62a9bb0851711b346b0a7400d`。
`libraries/webtoapp/upstream` 保持原始输入，`upstream.json` 保存逐文件 SHA-256；
`tools/webtoapp/integration.py` 审计后生成命名空间和兼容适配，不把修改写回原始来源。
来源许可证为 Unlicense，第三方依赖保留各自许可。阶段证据见
[内置专项](../../TODO/webtoapp_integration/index.md)。

工具箱稳定 ID 为 `toolbox.html_packager`。工具箱、AI 抽屉、快捷工具及旧导航路由均进入
同 APK 非导出的 `com.webtoapp.ui.MainActivity`。项目、编辑器、预览、签名、打包和可选运行时
仍归 WebToApp owner；不重写其业务，也不要求另装上游应用。

## 进程、存储与外观

`:webtoapp` 是打包工作台及构建 owner。原版预览信任隔离和 Node 子进程加 `webtoapp_`
前缀；宿主 Application 在这些进程只初始化模块，不启动主进程 AI、数据库、Mihomo 或播放器。
模块文件、缓存、偏好和数据库使用 `webtoapp` 命名空间；此处不构成同 UID 权限沙箱。
共享资源加 `wta_` 前缀，FileProvider 使用独立类和 `${applicationId}.webtoapp.*` authority。
上游快捷方式启动器保留导出能力，桌面重放的 payload 必须先通过原版 HMAC 校验；
普通工作台与预览 Activity 不导出，不注册第二个系统浏览器或启动器。

宿主通过 `WebToAppChrome` 注入 Kiyori 色板、Typography、Shapes 和状态栏。
外观输入由主进程已解析的 Intent 快照交接，子进程不打开宿主 DataStore。
工作台的外观设置委托主进程既有主题设置页，返回后应用新快照。
原版项目配置中面向生成应用的外观选项仍归项目模型，不改变宿主主题。
上游更新检查不接管 Kiyori 安装包。模块的可选 AI 配置独立于 Kiyori 主 AI 凭据，不自动复制密钥。

网络客户端通过非导出的主进程网络代理桥查询唯一 Kiyori 网络 owner；不创建第二个 Mihomo。
生成的应用保留自己的网络配置，不连接 Kiyori 代理桥。

## 独立模板与依赖

`:webtoapp:shell:assembleRelease` 从原版运行时子集构建唯一模板，保留原版 reduced strings、
R8、权限和 native 接线。模板通过生成资产进入宿主构建目录，源 assets 不保存生成 APK。
上游导出器只能选择此模板，禁止把 Kiyori APK 作为导出输入；模板缺失明确失败。

模板是独立 APK，保持原版 API23 兼容 Compose；内置宿主库使用 Kiyori 已有 Compose ABI。
内置库的版本常量保留上游 `2.9.9 / 93`，供备份与诊断解释来源；Kiyori 实际安装身份
仍为 `com.kiyori / 0.1.0 / 1`，模板辅助 APK 的安装版本也固定为 `0.1.0 / 1`。
宿主 Cronet 使用阅读已供应的同一制品，编译也以该制品校验。Gecko Java/资源保留，
native/omni 由上游按需供应；裁剪只作用于 Gecko AAR，不全局排除 Office 所需的同名库。
自定义构建任务类型归 `buildSrc`，protoc 使用固定工具和标准定义，避免依赖旧 AGP DSL。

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
