# Kiyori Multi-Runtime & Conversation Delivery Refactor (2026-12-23)

## What was learned / established

- **Authoritative file & Git pipeline**: All workspace file writes/edits/staged commits/deletes share per-file locking (`WorkspaceMutationCoordinator`), strict typed `FileRead` (`Text`/`ExpectedAbsent`/`Binary`/`TooLarge`/`Unavailable`), BOM/CRLF preservation, and lossless `-z` Git parsing (`parseGitPorcelainStatusZ` / `parseGitNumstatZ`, base64-framed over Linux PTY).
- **48-call F/Q/E budget & settlement invariants**: `HostCallBudget` maintains `used + reserved + ordinaryRemaining == limit` across `kiyori_fs_write_begin` (reserves F/Q/E), `chunk`, `status`, `commit`, and `abort`. `RunSettlementCoordinator` + `RunJournal` arbitrate live notifications, manual reconcile, and pipe disconnects into at most one terminal settlement while allowing `UNCERTAIN -> COMPLETED/FAILED/INTERRUPTED` upgrade via manual reconcile.
- **Process-owned accounts & decoupled runtimes**:
  - `CodexManagedConnectionOwner` holds Codex Official Login (`codex_managed`) state, catalog, and v2 rate limits (`bucketsByLimitId`, three-state `ordinaryUsageAllowed`), independent of ChatGPT Plan OAuth (`chatgpt_plan`).
  - Kiyori supports `ExecutionRoute.BuiltInPlan` (direct ChatGPT Plan without requiring the Codex companion, `enableSummary = false`).
  - `CodexSettingsPage` owns Codex native web search & native image generation (explicit billing consent dialog) and `serviceTierForTurn` (`default` vs `priority`); `EngineToolConnectionPage` (`Codex 工具连接`) owns ONLY the Kiyori host-tool bridge.
  - `EngineManagementPage` (`智能体运行时`) is a pure directory driven from `TrustedEngineRegistry.visibleDescriptors()` with dedicated `KiyoriRuntimePage`, `CodexSettingsPage`, and `DshRuntimePage`.
- **Single status row & message-anchored file delivery**: `ConversationStatusProjection` produces one unified status strip (never selecting completed tools, monotonic `elapsedRealtime` stall clock pausing in queue/approval/background) and suppresses legacy Kiyori progress only when an external runtime owns progress. Delivered files render directly on assistant messages (`MessageArtifactDeliveryStrip`) instead of a persistent bottom stack, routing through `WorkspaceOpenCoordinator`.
- **DSH Native Host & Generic ACP v1**: DSH aligns to `models/catalog`, `session/create`, `session/selectModel`, `session/follow` (with gap backfill + `DSH_SEQ_CONTENT_CONFLICT` digest check), `session/prompt` (explicit `accepted`), `session/cancel`, and journal-backed `reconcile`. Generic ACP v1 client (`AcpStdioTransport`, `AcpConnection`, `AcpSessionClient`, `AcpEngineAdapter`) keeps `productionVisible = false` and default NO phone fs/terminal until a real trusted host + CLI exist.

## Why it matters & when to apply

- Prevents silent overwrites, double progress bars, false "writing file stuck" UI, split-brain composer state, protocol race conditions, and unauthorized reverse-tool exposure across all multi-runtime work.
- Remember: JVM unit tests, Rust unit tests, and Debug APK builds do NOT constitute real Android device, real OAuth/billing, or real ARM64 companion CLI acceptance — keep those explicitly marked `verification_pending`.
