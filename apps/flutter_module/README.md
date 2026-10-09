# Kiyori 过渡 Flutter module

本目录只用于将共享 `kiyori_app` 嵌入现有 Android 宿主。
`.android` 与 `.ios` 由 Flutter 生成并忽略，不手工编辑、不作为正式源码提交。
没有独立页面、业务数据库、设置或 Runtime owner；最终宿主接管后删除此薄层。

接入规则见[ADR 0008](../../docs/doc-src/decisions/0008_kiyori_flutter_rust_migration.md)
与[跨平台实施计划](../../docs/TODO/kiyori_cross_platform_refactor/index.md)。
