# ADR 0009：专注原生 Android 与退役 Flutter 接入

- 状态：接受，2026-11-22。
- 决策来源：用户明确取消多平台产品方向，并授权正式实施。
- 取代：[ADR 0008](0008_kiyori_flutter_rust_migration.md) 的五平台目标、Flutter 主入口迁移和逐领域 Rust 接管计划。
- 实施与证据：[Android 专注专项](../../TODO/android_focus/index.md)。

## 问题与选择

Kiyori 的完整产品仍由原生 Android 提供。Flutter 为显式启用的过渡入口，Rust 已通过
JNI 服务于普通 Android 构建中的搜索、AI 协议、用量、工具协调和记忆算法。
取消多平台后，继续维护 Flutter 展示和桌面 runner 缺少产品目标；同时删除 Rust 则会迫使
重写已有 Android 行为，扩大协议和数据一致性风险。

采用原生 Android 加已有 Rust/JNI 的方案。保留 Flutter 会持续增加环境、桥接和双模式
交付成本；全面回写 Kotlin 会引入与方向收缩无关的业务重写。两者均不进入本次方案。

## 长期职责

- Kotlin / Jetpack Compose 持有 Android UI、导航、生命周期、权限、业务编排和现有数据 owner。
- Rust 保留 `kiyori_core`、`kiyori_search` 以及两个 Android JNI crate 的现有实际职责。
  新增 Rust 能力须有具体收益、清晰边界和相称的验证；不再要求业务逐领域迁往 Rust。
- HTTP、Room、ObjectBox、凭据、工作区、审计、工具授权和真实副作用继续由原 owner 持有。
- 手机、平板、折叠屏、窗口尺寸与横竖屏适配继续属于 Android 产品体验。
- WebChat、远程控制扩展、Android 辅助 APK、终端及开发模板依照实际用途保留。

## 退役范围

移除 Flutter runner、Add-to-app 模块、Dart 共享包、Android foundation 探针、Flutter
Rust Bridge、仅供 Dart 的 `kiyori_ffi`、专用代码生成和桌面产品构建/探针入口。
Android 保留工具归入 `tools/android/`，JNI 夹具与协议样例随消费者迁移；环境激活和
预检不再要求 Flutter、Dart 或 FRB。过期混合构建参数明确拒绝，避免误把原生构建当成混合包。

Windows、Linux 和 macOS 是开发宿主，继续允许构建 Android。Windows Rust 宿主编译和
JVM/JNI 测试所需 MSVC / Windows SDK 不属于桌面产品适配，按宿主用途保留。
不卸载机器共享工具、不删除仓库外参考项目、不清理忽略的历史产物或用户数据。

## 兼容与验证

application ID、launcher、namespace、JNI/AIDL、签名配置、版本策略、数据库、偏好、备份、
工作区和扩展协议保持现有合同。本次不引入数据迁移、替代实现或运行失败后的回退。
旧 hybrid 包与版本重置的安装限制保留日期和来源，不把历史附件描述成当前源码产物。

验收包括工具链/CI/文档引用、Rust 算法与真实宿主 JNI、串行完整 Debug 构建及实际 APK
身份、证书、必要 JNI、ZIP/ELF 16 KB 和 Flutter 运行时缺席检查。设备交互、覆盖升级、
远端 Actions 和发布附件分别验收，不由本机构建替代。
回滚以基线提交和精确差异恢复本轮文件；不重写 Git 历史、不清除应用数据。
