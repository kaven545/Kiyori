# 身份与数据迁移

## Android 对照版并存契约

自 2026-10-01 起，旧 Android 工程为 `Kiyori-Android`，安装身份为 `com.kiyori.android`，
启动器显示 `Kiyori Android`。新跨平台工程保留 `Kiyori` / `com.kiyori`。
这次变化产生全新安装，原 `com.kiyori` 安装与私有数据保留，不能通过 APK 覆盖升级。
原始备份格式继续兼容原 Kiyori、当前 Android 版及两者的 Clone，还有明确支持的 Operit 输入。
导入必须用户主动执行；备份中用户指定的外部路径/SSH 配置不会被悄悄改写，导入后应检查共享目录与端口。

| 资源 | Android 对照版边界 |
| --- | --- |
| 安装包 | `com.kiyori.android`，Clone 为 `com.kiyori.android.clone` |
| Provider、组件、私有数据 | Provider 使用实际 application ID；终端在主 APK 中，`filesDir`、rootfs、会话与服务属于当前宿主 |
| 源码 namespace | 保留 `com.kiyori`、`com.ai.assistance.operit`、终端 AIDL/JNI 名称；不会造成包安装冲突 |
| 公共目录 | 默认 `Download/Kiyori-Android`、`Pictures/Kiyori-Android`；不自动扫描、合并或删除旧 `Kiyori` 目录 |
| OAuth 回调 | `kiyori-android://github-oauth-callback`；使用者配置的 GitHub OAuth App 必须登记同一回调，本轮不修改外部账号配置 |
| 对外聊天与工作流 | `com.kiyori.android.EXTERNAL_CHAT` / `EXTERNAL_CHAT_RESULT` / `TRIGGER_WORKFLOW`；Tasker 与外部调用方应更新 action 并明确目标包 |
| 工作区 / HTTP API | 默认 `18093` / `18094`；HTTP API 的用户配置继续有效 |
| MCP / SSH 转发 | 默认桥接端口 `18752`、本地转发 `18751`；同一远端上的服务仍需独立配置 |
| 终端 FTP / 本地 SSHD | `12127` / `12223`；系统端口不受 Android UID 沙箱隔离，显式自定义冲突应报告失败 |
| Shower shell 服务 | 宿主包名决定进程名、暂存 JAR 和日志；只停止本宿主服务，不按公共 Main 类名清理 |
| Office 制品 | 清单中的 `com.kiyori` 是固定制品构建身份，继续核对完整摘要；字体缓存、用户 profile 和 JNI 初始化均使用当前宿主私有目录 |

无障碍 companion `com.ai.assistance.operit.provider` 是已有外部共享服务，不是终端 APK。
本仓库只有随包二进制，没有其源码构建入口；保留其 AIDL 与安装身份，不伪造二进制包名。
新项目若需要独立 companion，应从其源码建立自己的包名与契约；不能把同包 APK 当作另一套独立服务安装。
默认助手、音频焦点、屏幕控制、用户选择的公共文件和远端环境属于系统或外部共享资源；
并存不代表可同时独占这些资源。新项目尚为空工程，真实两产品并存仍需在其 APK 形成后验收。

## Android 应用身份

当前 application ID 为 `com.kiyori.android`，而历史 Operit 安装使用 `com.ai.assistance.operit`。Android 将它们视为两个独立应用，因此 Kiyori APK 不能直接覆盖旧 Operit 安装，也不会自动接管旧应用数据。

这不是需要隐藏的实现细节，而是安装和支持流程的公开前提：

1. 在旧应用中通过备份功能导出数据
2. 安装 Kiyori 开发版或后续正式版
3. 在 Kiyori 中通过备份导入流程恢复数据
4. 保留原始备份，直到聊天、角色卡、设置和工作区确认完整

Kiyori 新建的公共数据统一写入 `Download/Kiyori-Android`。旧 Operit 数据不由 Kiyori 自动扫描、复制、合并或删除；需要迁移时，用户从备份或文件选择入口明确指定输入。既有备份格式、数据库格式、市场 wire type、插件、ToolPkg 和 MCP 标识继续保留，以便显式导入和生态互操作。

## 版本所有权

- `versionCode` 必须单调递增并由发布负责人维护
- `versionName` 使用项目约定的语义版本格式
- application ID、签名密钥、版本号和发布渠道必须在发布记录中一起锁定
- 新的更新通道未建立前，不在应用内添加自动更新检查

任何未来的包名迁移都必须另立兼容设计，包含双包并行期、数据导入、回滚边界和用户提示；不能通过一次全局重命名解决。
