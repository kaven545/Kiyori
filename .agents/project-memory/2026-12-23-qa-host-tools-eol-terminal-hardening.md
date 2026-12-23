# 2026-12-23 QA 宿主工具换行符、产物导出、终端超时与扩展 Schema 全面加固

## 学到的关键事实与决策

1. **工作区文件换行符唯一所有者（C11/C12）**：
   - 新增 `WorkspaceTextLineEndings` 与 `LineEndingPolicy`（`AS_INPUT` / `PRESERVE_EXISTING` / `LF` / `CRLF`），由 `kiyori_fs_read`、`kiyori_fs_edit`、`kiyori_fs_write`、`kiyori_fs_write_begin/_commit` 与 `PatchProposalRepository` 共享。
   - `kiyori_fs_read` 始终回报 `lineEnding`（`lf`/`crlf`/`cr`/`mixed`/`none`）、`hasUtf8Bom` 与 `endsWithNewline`，并支持可选 `lineEndings="raw"` 按原始换行切片。
   - `kiyori_fs_edit` 支持精确匹配优先 + 规范化偏移映射的 EOL 兼容匹配（CRLF 文件直接复用 `kiyori_fs_read` 返回的 LF 多行片段可自动保留目标区段换行符），并支持 `expectedDigest`、`startLine`、`endLine` 与 `lineEnding`。
   - `kiyori_fs_write` 与分段写入默认采用 `LineEndingPolicy.AS_INPUT`（忠实写入调用方字节与末尾换行，不再被 `PatchProposalRepository` 静默改回旧文件 EOL 或误报 `written=true, alreadyApplied=true`）；旧选区补丁 `kiyori_propose_patch` 仍默认 `PRESERVE_EXISTING` 保持向后兼容；无实际字节变更时一律回报 `written=false, noOp=true`。
2. **产物导出/预览与视觉 `detail` 契约**：
   - 修复 `kiyori_artifact_export` 参数名错配：`ConversationTools.handleArtifactExport` 改为读取 schema 声明的 `expectedDigest`（兼容回退 `expectedTargetSha256`），打通 `replace_if_match`。
   - `kiyori_artifact_view` 与 `kiyori_fs_view_image` 统一透传 `detail`（`low` ≤ 768px / `auto` ≤ 1600px / `high` ≤ 2048px）至 `CodexImageInput.prepareWorkspaceImage`，并在 PNG 转码预览时显式返回 `degradationNotice`。
3. **终端超时、会话污染与扩展可靠性**：
   - `kiyori_terminal_exec` 新增可选 `timeoutMs`（默认 `120_000` ms，范围 `1_000..600_000` ms），避免沿用 30 分钟默认超时导致静默挂起；记录执行耗时并在超时或会话不健康时调用 `TerminalSessionBroker.markContaminated` 关闭泄露 PTY。
   - 修复 `EngineAssembly` 中 `TerminalBackendPort`：`queryPhysicalCwd` 加 10s 超时并优先读取 `TerminalCommandResultData.output`，`closeSession` 真实调用 `close_terminal_session`（不再空操作返回 `true`）。
   - `LiveCodexSession` 宿主工具未捕获异常返回结构化 `errorType` 与脱敏消息。
4. **计算器、内置 Schema、技能边界与记忆检索分数**：
   - `executeCalculation` 拒绝空白表达式及 `Infinity` / `NaN` 非有限算术结果（返回 `success=false` 与明确算术错误，与 `calculationValue` 约束一致）。
   - `ConversationTools` 补充 `convert_timezone`、`control_flashlight`、`control_volume`、`control_brightness`、`sleep`、`toast`、`send_notification`、`weather_service` 等未收录于 `SystemToolPrompts` 的可调用内置工具参数 Schema，并在 `EngineToolCatalog` 隐藏内部 `execute_sandbox_script_direct`。
   - `kiyori_list_extensions(category="skills")` 与 `kiyori_read_skill` 明确标注 `scope="kiyori_host_skills"`，区分 Kiyori 本地技能与 Codex 内置/会话技能；`kiyori_memory` 复用单次 `runSearchMemoriesWithDebug` 返回 `score`/`keywordScore`/`semanticScore`/`isPinned`/`relevanceThreshold`。

## 适用时机

后续修改工作区文件读写、补丁提议、产物导出/图片预览、终端会话代理、内置工具注册或 Codex 动态工具契约时，须保持上述不变量并通过 `WorkspaceTextLineEndingsAndQaFixesTest`。
