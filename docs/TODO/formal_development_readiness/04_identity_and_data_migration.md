# 身份与数据迁移

当前产品专注原生 Android，见 [ADR 0009](../../doc-src/decisions/0009_android_focus_and_flutter_retirement.md)。
以下 Flutter 独立仓身份与 2026-10 的迁移过程属于历史兼容资料；本轮不操作该仓、远端身份或设备数据。
当前安装和版本限制见 [Android 安装合同](../../doc-src/dev-core/android_installation.md)。

## 当前主次身份

2026-10-08 用户决定恢复原生 Android 为唯一 Kiyori 主项目。Flutter 暂停功能开发，
保留所有实现、Git 历史、锁文件和可构建入口，仓库不设置 archived。
本次过程与验收由[主身份迁移专项](../main_identity_migration/index.md)维护。

| 资源 | 原生 Kiyori | Kiyori Flutter |
| --- | --- | --- |
| 本机根目录 | `D:\10_Project\Kiyori` | `D:\10_Project\Kiyori-flutter` |
| GitHub / 数字 ID | `Kiyori-CN/Kiyori` / `1307864617` | `Kiyori-CN/Kiyori-flutter` / `1400228299` |
| Android 安装包 | `com.kiyori`；Clone `com.kiyori.clone` | `com.kiyori.flutter` |
| 启动器 | Kiyori | Kiyori Flutter |
| 默认新公共目录 | `Download/Kiyori`、`Pictures/Kiyori` | 已有输出投影使用 `Kiyori-flutter`；未实现写入不能视为已接入 |
| 自有协议 | `kiyori://github-oauth-callback` | `kiyori-flutter://` 为设计预留，当前不注册 |
| 对外调用 | `com.kiyori.EXTERNAL_CHAT` / `EXTERNAL_CHAT_RESULT` / `TRIGGER_WORKFLOW` | 尚无对应生产监听或路由注册 |
| 安全存储 | 当前宿主私有凭据、数据库与 WebView | Android 独立 namespace；Apple `com.kiyori.flutter.secrets.v1`；Linux 按 application ID；Windows 独立 support 根 |

Provider authority、快捷方式和终端均从当前宿主身份派生。主源码 namespace
`com.ai.assistance.operit`、终端 namespace/AIDL/JNI、内部 `com.kiyori` 分层、插件、ToolPkg/MCP、
数据库与备份格式保持稳定；它们不占用另一应用的安装身份。

## 历史安装与数据

2026-10-01 的 Android 对照版曾使用 `com.kiyori.android`、`Kiyori Android`、
`kiyori-android://` 和 `Kiyori-Android` 公共目录。历史 Flutter 曾使用 `com.kiyori`。
包名改变是新安装身份，不是私有数据库迁移。旧安装、目录、工作区和备份不自动移动或删除。

已有 `com.kiyori` 可能是历史原生或 Flutter。安装前必须结合签名证书、versionCode、
组件与实际 APK 判断来源；不能仅凭名称执行覆盖、降级、卸载或清除数据。
即使签名相同，也不能让原生接管 Flutter 的私有数据库和安全存储。
原生已支持显式导入历史 `com.kiyori`、Clone、Android 对照版/Clone 及明确的 Operit 输入，
不接受 Flutter 数据作为同格式快照。跨框架转换不在本次范围。

需要迁移时使用旧应用已有的导出入口，保留原始备份，再在明确支持的目标入口主动导入。
备份里的用户指定路径、SSH 配置、公共文件和远端端口不静默重写。
Flutter 新安全存储作用域不自动读取旧 scope；旧数据与密钥留在原安装/系统作用域，
恢复前需确认匹配的数据和凭据。不能把缺失凭据静默解释为已迁移。

## 网络、终端与共享能力

| 资源 | 当前原生边界 |
| --- | --- |
| 工作区 / HTTP API | 默认 `18093` / `18094`；保留用户配置 |
| MCP / SSH 转发 | 默认 `18752` / `18751`；同一远端仍需独立配置 |
| 终端 FTP / SSHD | `12127` / `12223`；端口冲突明确失败，不自动换端口 |
| 终端私有环境 | 唯一 TerminalManager 使用宿主 filesDir/home/tmp/rootfs；不新增状态所有者 |
| Shower | 包名决定进程、暂存 JAR 和日志；按完整 argv 边界只停止本宿主 |
| Office 固定制品 | 清单中的旧构建身份和摘要保持；缓存/profile/JNI 使用真实宿主私有目录 |

Flutter 当前没有这些生产监听服务，也不启动原生终端或 Shower。
companion `com.ai.assistance.operit.provider` 是已有外部共享服务，只有预置二进制，
本次不伪造其包名、不安装或覆盖。新宿主的无障碍授权需另行核对。
默认助手、音频焦点、VPN、无障碍和屏幕控制受 Android 系统共享/互斥规则约束；
并存验收证明独立安装、数据与不误伤，不承诺同时独占。

## 外部入口与回滚

GitHub 仓库数字 ID 与历史保持，只更名。Flutter 旧 `Kiyori` URL 被原生复用，
不能再依靠旧重定向访问 Flutter；活动引用必须使用 `Kiyori-flutter`。
2026-10-08 身份迁移时未替换 `v0.1.0-internal` 附件；2026-10-09 用户另行授权更新为
当前 `com.kiyori / 0.1.0+1` 的 Debug hybrid APK，实际附件与校验以该预发布说明为准。
旧 `45` 安装不能普通覆盖降级；卸载会删除应用私有数据，先核对来源、签名与可恢复备份。
使用者的 GitHub OAuth App 须由所有者登记 `kiyori://github-oauth-callback`，
Tasker/外部调用方须更新 action 与显式目标包。本次不修改外部 OAuth 或启用 Actions。

本地反向改名先原生 `Kiyori` → `Kiyori-Android`，再 Flutter `Kiyori-flutter` → `Kiyori`，
每步核对路径、占用与目标身份。GitHub 反向先释放原生的 Kiyori，再恢复 Flutter，
逐步核对数字 ID 和 origin。已推送内容使用新的 revert/修复提交，不重写历史。
Git bundle 保护历史，私有配置和签名分别备份；这些不包含设备数据，不能用于覆盖用户数据。

## 验收边界

merged manifest 与实际 APK 需核对包名、launcher、authority、自定义权限、路由、ABI、签名和摘要。
同设备安装、切换、设置隔离、分享/Provider 和轻量服务验证独立记录。
无专用可用设备时保持 `verification_pending`；Debug 构建不能代替真实并存。
版本、签名、商店与正式发行仍由独立发布契约约束。
