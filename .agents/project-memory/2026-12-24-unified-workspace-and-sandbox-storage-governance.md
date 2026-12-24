# 2026-12-24 统一工作区契约、文件管理器工作区分组与配套沙箱存储治理

## 架构决策与关键事实

1. **双物理工作区 + 沙箱暂存区边界**：
   - 全系统（Kiyori / Codex / Antigravity / DSH）只认两类物理工作区：**Android 工作区**（默认交付与共享区）与 **Linux 工作区**（Ubuntu rootfs 高速 POSIX 开发区）；不把配套 APK 私有目录做成第 3/4 个本地工作区。
   - 新增 `RuntimeWorkspacePromptContract`（`apps/android/.../capability/engines/RuntimeWorkspacePromptContract.kt`）统一 Codex 与 Antigravity 的工作区路径注入，补齐 `AcpHostTools.instructions()` 的工作区根路径与交付规则，从源头避免 Antigravity 将交付物滞留于 `empty-workspace/` 或 `brain/`。
   - `CrossRuntimeCollaborationEnvelope` 新增 `SandboxArtifactRef`，与 `WorkspaceFileId` 一起构成未来三运行时子智能体协作的逻辑文件坐标（绝不跨 UID 传递私有绝对路径）。

2. **跨进程受控沙箱存储治理与自动 GC（IPC 1.2，向后兼容）**：
   - `libraries/agent-runtime-contract` 新增 `SandboxStorageContract.kt`（白名单桶常量、JSON 编解码、防符号链接逃逸的共享 `SandboxStorageEngine`）及 append-only 1.2 AIDL 方法（`inspectSandboxStorage` / `openSandboxFile` / `deleteSandboxFile` / `cleanupSandboxStorage`），通过 `hello.supportedCapabilities` 中的 `"sandbox_storage_v1"` 做能力位探测，完全兼容 1.0/1.1 旧组件。
   - `apps/antigravity-runtime`（`AntigravitySandboxStorage.kt`）与 `apps/codex-runtime`（`CodexSandboxStorage.kt`）严格仅管理非凭据白名单桶（绝不触碰 `codex_home/`、`antigravity_identity.json`、`official/` 凭据），对运行中会话标 `inUse` 保护，使用 `O_RDONLY | O_NOFOLLOW | O_NONBLOCK` + `fstat/lstat` inode 核对提供只读导出 FD，并在冷启动及会话结束空闲时自动执行 GC（临时缓存 24h、非活动沙箱工作区与脑区产物 7d）。

3. **主应用聚合所有者与文件管理器左侧抽屉重构**：
   - `RuntimeSandboxStorageRepository` 作为唯一宿主所有者，负责聚合查询 Codex/Antigravity 沙箱、流式 64 KiB + SHA-256 + 防覆盖导出到 `<Android工作区>/sandbox-imports/<engine>/` 及安全清理。
   - 文件管理器左侧抽屉（`FileManagerChrome.kt` / `FileManagerScreen.kt`）新增独立「工作区」一级分组（`本地 / 工作区 / 项目 / 网络 / 书签 / 工具`），保留 `default-workspace` / `linux-workspace` 原稳定 ID，按需动态展示 Codex 自定义工作区（`isRuntimeCustomWorkspace = true` 不冲突内置 ID），并在分组底部与「设置 → 存储与路径」共用同一个 `RuntimeSandboxStorageSheet`（支持导出后一键定位文件）。
