# 2026-12-22 Codex 长任务可靠性、分段写入事务、统一来源与三生态市场边界

## 关键事实与永久约束

1. **文件事务安全与禁止静默覆盖**：
   - `ConversationTools.commitWorkspaceFileWrite` 已彻底删除提案失败/冲突后的 `tmp.renameTo` / `target.writeText` 静默回退路径与 0 字节占位创建。所有工作区写入统一经 `WorkspaceGrantStore.createWriteGrant`（冻结 `baseDigest` 或 `ABSENT`、无磁盘副作用）+ `PatchProposalRepository.createProposal` + `approveAndApply`（内部切 `Dispatchers.IO`）。
   - 新建文件使用 `CREATE_NEW` / 硬链防覆盖语义，撤销创建时删除该次创建且摘要未变的新文件；覆盖撤销恢复 `baseBytes`。读写统一 1 MiB 上限并严格校验 UTF-8。

2. **RPC 生命周期、一次性回包与真实协议恢复**：
   - `CodexRpcPeer` 为出站帧绑定 `flushed` 完成信号，将 `pendingResponses` 注册/编码/入队/等待纳入同一 `withTimeout` 生命周期，reader/writer/EOF/close 共用单次终止仲裁（先关流唤醒阻塞 I/O、排空挂起等待、仅发一次 `onDisconnected`）。
   - `LiveCodexSession` 每个 `item/tool/call` 绑定一次性答复协调器，展示层异常不会丢失已落盘结果的回包或重复执行；`StdioPump` 不再空吞管道异常并执行有界进程清理。
   - `CodexRecovery` 对齐锁定版 `rust-v0.178.0` 的 `data[].turnId` + `data[].item` 结构，分页失败立即终止并返回 `UNCERTAIN_MANUAL_CHECK`（绝不重复 32 次或重发 `turn/start`），已接入 `EngineAssembly.reconcileChatStatus` / `reconcilePendingStoredRuns`。

3. **真实活动状态条与分段长文件写入**：
   - `ConversationToolsPanel` 仅选取非终态活动项（绝不把已完成写入当作活动工具），按 7 级优先级展示停止/待核对/审批/排队/活动工具/正文流/已保存待继续，并提供 15s/45s/90s 非阻塞进展提示与「检查状态」入口；`ExternalEngineTurnRunner` 保留 item 首次出现顺序并禁止迟到 `IN_PROGRESS` 覆写终态。
   - 新增 `StagedWorkspaceWriteStore` 与 `kiyori_fs_write_begin/_chunk/_status/_commit/_abort`（单轮最多 2 草稿 / 2 MiB、单段 ≤ 32,768 UTF-16 且 ≤ 64 KiB UTF-8、顺序校验与同序号幂等重放、单轮 48 次配额原子预留 2 槽位给 commit/status），以及多工作区稳定 `rootId`、有界 JSON 分页和只读 `kiyori_fs_view_image`（`EngineItemKind.IMAGE_VIEW` 与 `IMAGE_GENERATION` 分离）。

4. **账号来源、三生态归属与安全隔离**：
   - `FundingRef.CodexManaged` 与 `FundingRef.ChatGptPlan` 显式区分（托管来源仅限 Codex），原生绘图与宿主工具桥解耦；`ManagedCodexLogin.LoginCompletionMatcher` 正确处理早到 `account/login/completed` 并按 `loginId` 匹配。
   - `CodexConnectionPlugin` 归属 `PluginEngineFilter.KIYORI`（副标题「提供给 Codex」）；`kiyori_list_extensions` 覆盖四类扩展并新增只读 `kiyori_read_skill`；`CodexPluginMarketClient` 强制 `plugin/list` 传 `marketplaceKinds:["local"]`；`DshPublicMarketClient` 独立于配对只读浏览并严守审计状态；`:codex-runtime` `RuntimePolicy` 按分区持久化白名单插件启停且安全策略始终优先生效；`LocalDshClient` 提供受限 `DshPluginTransport`。

## 适用场景

后续修改 Codex/DSH 运行时、动态工具、工作区写回、断线恢复、账号来源或三生态插件市场时，必须保持以上不变量并通过 `CodexRpcTranscriptTest`、`ExternalEngineTurnRunnerTest`、`EngineWorkspacePatchTest`、`StagedWorkspaceWriteStoreTest`、`CodexDynamicToolsTest`、`EngineToolCatalogTest`、`PackageCategoryFilterPolicyTest`、`ExternalEcosystemMarketsTest` 与 `RuntimePolicyTest`。
