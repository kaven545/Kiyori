# CI 与安全门禁

## 必须通过的自动检查

现有 `pr-check.yml` 保留候选提交、仓库卫生、lint baseline、Markdown、翻译和 YAML 检查，并新增：

- `check_formal_readiness.py`：身份、子模块、品牌 allowlist、敏感/运行产物、生成式 shell launcher 与 libraries/terminal shim 源码合同检查
- `check_fresh_clone.py`：从当前候选提交重新克隆并初始化 `libraries/terminal`，验证 gitlink 可获取
- `ci/test` 中的 Python 门禁单元测试

`android-build.yml` 在构建前执行同一正式开发门禁。Debug 构建用于持续验证；release bundle、签名和商店上传仍需单独授权。

app 和内置阅读的 compile SDK 为 37.2，因此 Android Build 与 PR Check 均显式安装
`platforms;android-37.2`。target SDK 为 36，Build Tools 固定为根 `toolchains.json` 的 37.0.0；这三者是不同
合同，不能因版本号不同而把 CI 平台回退到 36。

生产 ToolPkg 不再由 workflow 同步到 `apps/android/src/main/assets/packages/`。Android 构建和完整 Android PR 检查统一由 Gradle 从生产白名单生成资产；测试专用 ToolPkg 仍可由测试同步流程准备，不能混入生产源码 assets。

## 远端状态与验证边界

2026-10-09 共享搜索纳入 Android Build 与完整 Android PR 检查：固定 Rust 工具链下执行
`kiyori_search` 行为测试，再编译宿主 JNI 库并以 `-Xcheck:jni` 调用真实 Java 夹具。
根 `Cargo.lock` 与共享 crates 进入构建缓存/路径范围；Dart/Windows 引擎仍由本机专用入口验证。
此接线不代表未启用的远端 Actions 已运行。

上述 Dart/Windows 引擎是当日路线的历史描述。2026-11-22 后产品仅为原生 Android，
现行 Rust/JNI 与工具入口见 [Android 专项](../android_focus/index.md)；不再执行退役引擎验证。

2026-07-23 核对 `Kiyori-CN/Kiyori` 时，三个 workflow 文件均为 active，但仓库级 GitHub Actions 权限为 `enabled=false`。`main` 的推送事件已经到达 GitHub，Actions run 与 commit check 仍为 0；这属于远端仓库设置问题，不是 workflow 的 branch 或 path 条件未命中。

2026-10-08 通过 GitHub API 重新核对数字 ID `1307864617`：仓库为 private、默认 `main`，
三个已提交 workflow 均为 active，仓库 Actions 仍为 `enabled=false`。本地构建不能表述为
远端 CI 通过。大型办公输入和固定 player AAR 的 runner 供应还需要配置及真实执行，见
[CI 指南](../../../ci/README.md#android-依赖)。本轮不启用 Actions 或发布制品。

包含 workflow 差异的正常推送需要相应凭据权限。环境 Token 可能优先于同账号的 keyring
凭据；诊断时只检查权限和来源，不打印 Token。可在单次 Git 进程使用本机已有的相应授权，
不通过删除工作流差异、强推或全局认证改动掩盖权限不足。

重新启用 Actions 会改变远端仓库状态并消耗 CI 资源，必须由仓库所有者明确授权。启用后应先手动运行 Android Build，再推送一个只含允许范围的候选提交，分别确认 `workflow_dispatch` 与 `push/main` 路径。

## 凭据边界

- `local.properties`、GitHub OAuth client secret、签名材料、API Key、Cookie 和令牌不得进入 Git
- GitHub 默认设备授权使用 Kiyori 自有公开 Client ID，无需上游或自有 OAuth secret；可选网页授权的 secret 仅在本机或受控环境提供，不进入源码
- Debug CI 与 PR 使用相同公开 ID，不以私密凭据是否可用作为源码构建前提；ID 存在不证明真实用户授权通过

## 运行产物边界

`build/`、`apps/android/build/`、`.gradle/`、`node_modules/`、`.venv/`、`local.properties`、生成的 `.toolpkg`、APK/AAB 和工作区 checkpoint 不得被提交。已审阅并随应用分发的 bundled APK 资源属于运行时输入，不是构建输出。检查脚本针对 Git 索引，不会删除本地文件。

## 失败处理

门禁失败时修复真实原因并重新运行对应检查。不得通过扩大 allowlist、跳过构建、提交生成文件或强制推送掩盖失败。需要改变兼容边界时，先更新本 TODO 和 `CONTEXT.md`，再修改代码。
