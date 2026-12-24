# 2026-12-24 扩展归属统一、模型与运行时三卡胶囊抽屉及沙箱目录文件系统 IPC 1.3

## 学到的关键事实与决策

1. **扩展 → 插件分组与共享胶囊条**：
   - `CodexConnectionPlugin` 与 `AntigravityConnectionPlugin` 均作为 Kiyori 宿主能力桥接插件严格归属 `PluginEngineFilter.KIYORI`（移除 `PluginEngineFilter.includes` 对 `AntigravityConnectionPlugin` 的特判）；`Codex` / `Antigravity` / `DSH` 分组仅呈现各自原生插件。
   - 新增共享组件 `KiyoriRuntimePillStrip` 与 `KiyoriActiveRuntimeChip`（`ui/components/KiyoriRuntimePillStrip.kt`），消费单一权威 `RuntimeProfiles` 语义色（Kiyori 蓝 / Codex 绿 / Antigravity 紫 / DSH 青），统一扩展插件分组、模型与运行时底部抽屉及对话左抽屉的视觉语言。
2. **模型与运行时抽屉三卡规范与一步切换语义**：
   - 抽屉顶栏右侧常驻 `KiyoriActiveRuntimeChip` 展示当前对话锚定运行时；四大运行时（Kiyori / Codex / Antigravity / DSH）全部统一为「卡片 1：运行时状态与控制卡 + 卡片 2：可用模型卡 (`RuntimeSectionCard`) + 卡片 3：推理与运行参数卡」规范布局。
   - 解除已绑定外部运行时屏蔽 Kiyori 模型列表的限制：只要运行时就绪，所有模型常驻可见；取消常规选模型/切运行时的二次确认页（仅保留 Codex 高倍率「快速模式」确认；另留不打扰主路径的「带摘要新建」轻入口）。
   - `ConversationExecution.native` 与 `ConversationExecution.commitModelSelection` 统一落地：空白新对话点选任意运行时模型一步生效；已有对话点选同运行时模型原地无缝换模；点选异运行时（或异 Codex 账号分区）模型一步自动新建目标运行时对话并保留原对话（即使原对话运行中亦不阻塞），`ChatViewModel.createExecutionBranch` 同步目标 Kiyori 映射并弹出保留提示 Toast。
3. **文件管理器直连 Codex / Antigravity 沙箱目录文件系统（IPC 1.3 `sandbox_fs_v2`）**：
   - 取消文件管理器左抽屉底部的「运行时沙箱存储」底部抽屉入口，直接在「本地」分组 `Linux` 下方新增 `Codex`（`environment = "sandbox:codex"`）和 `Antigravity`（`environment = "sandbox:antigravity"`），点击即进入逻辑根目录 `/` 逐级浏览与操作。
   - `:agent-runtime-contract` 新增 `SandboxFilesystemContract.kt`（`SandboxFilesystemEngine`）与 append-only IPC 1.3 方法（`listSandboxDir` / `statSandboxPath` / `openSandboxPath` / `mkdirSandboxDir` / `renameSandboxPath` / `deleteSandboxPath`），严格采用白名单逻辑根（屏蔽凭据目录与符号链接逃逸，保护运行中 `inUse` 会话目录只读）。
   - 主应用新增 `SandboxFileSystemTools` 并接入 `FileSystemToolRegistrations` 与 `FileManagerContentHost`（支持预览暂存、DocumentWorkspace 在线编辑保存、双栏跨 Android/Linux/沙箱互传、新建/重命名/删除与目录搜索）。

## 适用时机

后续扩展第五运行时、调整模型抽屉交互或维护配套 APK 跨进程沙箱目录浏览能力时遵循上述架构边界与安全不变量。
