# Android 安装、身份与数据兼容

本合同适用于原生 Android 产品，方向见 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md)。
取消 Flutter 迁移不改变应用身份、签名配置、版本、数据 schema 或当前数据 owner，也不触发数据搬迁。

## 安装身份与版本

- 主应用 application ID 为 `com.kiyori`，开发期固定 `versionName 0.1.0`、`versionCode 1`。
- 自有辅助 APK 和库继续遵守固定版本策略，具体构建按提交和 SHA-256 识别。
- launcher、namespace、Provider、JNI/AIDL、OAuth scheme 与扩展标识保持既有合同。
- 克隆、旧 Operit、历史原生与历史 Flutter 安装需按来源、签名、组件及实际数据判断，
  不仅凭应用名称或相同包名操作覆盖、卸载或清理。

2026-10-09 曾将主应用版本从 `45` 重置为 `1`，普通安装不能覆盖降级。
历史无障碍与 Desktop 辅助 APK 曾有签名重置限制。当前无障碍服务已内置，旧支持应用不再安装或更新；Desktop 仍是 Android 辅助应用。
需要重装时先验证相应备份可恢复，再由用户对明确设备操作授权。卸载会删除对应应用私有数据。
固定版本下的更新识别按内置 APK 内容摘要执行，不能仅比较版本号或认为同版本就字节相同。

## 内置无障碍迁移

2026-11-23 起仅安装主 APK 即包含 `Kiyori UI 自动化服务`，无需单独支持应用。
用户须在系统无障碍设置中启用本应用服务；旧支持应用的授权不能转移。若旧
`com.ai.assistance.operit.provider` 服务仍开启，先由用户停用，内置服务在此之前拒绝动作。
Android 13+ 受限设置在 Kiyori 自身的应用信息页处理。不自动卸载旧应用或清除其数据。
服务与主应用一起更新，原服务的安装器、内嵌 APK 和跨应用控制 IPC 已退役。
内置无障碍、Shizuku 与 Root 在“权限管理”页作为独立并存能力展示，各自授权后即自动生效，
无需互斥切换执行模式。
详细能力、验证等级和系统版本限制见[手机操作合同](../contracts/accessibility_automation.md)。

## 数据与权限

对话、Room、ObjectBox 模型 UID、执行账本、审计、DataStore、浏览器、账号、文件工作区、
阅读进度及草稿继续由原 owner 读取和写入。本次没有 Rust 导入、Flutter 数据接管或第二份数据库。
既有备份 importer 仅接受其明确支持的来源和格式，不把 Flutter 私有库视为原生备份。
历史公共目录、模型、作品、rootfs、用户文件和凭据不自动合并、重命名或删除。

权限和持久 SAF grant 以系统事实为准，备份不能伪造授权；设备绑定密钥按既有恢复限制处理。
详细历史身份见 [身份与数据迁移](../../TODO/formal_development_readiness/04_identity_and_data_migration.md)。

## 历史附件与回滚

2026-10 的内测记录包含 native/hybrid 包；这些是历史源码的产物。当前源码只构建 native。
本地退役不自动更新 GitHub Release 附件或其对应源码，下载前核对发布页和配套摘要。
恢复代码用精确修复差异或兼容构建，数据恢复须独立验证；Git 历史不能恢复已删除的设备数据。
不以自动换 owner、重发副作用请求或清库掩盖恢复失败。

## 安装与升级验收

安装前核对包名、版本、ABI、launcher、签名、摘要与 ZIP/ELF 对齐。在获授权的代表设备上
使用明确来源和可恢复样本演练覆盖安装，再核对会话、设置、账号安全引用、授权、工作区、
浏览器、下载、文档及后台恢复。本次主入口保持原生，但这不代替真实升级验收。
未执行的设备、数据恢复与覆盖安装记录为 `verification_pending`。
