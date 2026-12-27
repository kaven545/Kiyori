package com.kiyori.integration.ai.engines

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.terminal.provider.filesystem.PRootMountMapping
import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.CodexWorkspaceRoot
import com.kiyori.capability.engines.FileRead
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RunSettlement
import com.kiyori.capability.engines.WorkspaceArtifactAction
import com.kiyori.capability.engines.WorkspaceArtifactReceipt
import com.kiyori.capability.engines.WorkspaceMutationOutcome
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.data.agent.PlanTaskMutation
import com.kiyori.data.engines.BomPolicy
import com.kiyori.data.engines.LineEndingPolicy
import com.kiyori.data.engines.PatchProposalRepository
import com.kiyori.data.engines.StagedAbortResult
import com.kiyori.data.engines.StagedBeginResult
import com.kiyori.data.engines.StagedChunkResult
import com.kiyori.data.engines.StagedCommitFreezeResult
import com.kiyori.data.engines.StagedWorkspaceWriteStore
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.data.engines.WorkspaceMutationCoordinator
import com.kiyori.data.engines.WorkspaceTextLineEndings
import com.kiyori.data.engines.WritebackResult
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.runtime.config.SystemToolPrompts
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.engines.codex.CodexToolHandler
import com.kiyori.runtime.engines.tools.EngineToolBroker
import com.kiyori.runtime.tools.AIToolHandler
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

enum class ToolDecisionChoice {
    ALLOW_ONCE,
    ALLOW_SESSION,
    DENY,
}

data class ToolConfirmation(
    val id: String,
    val chatId: String,
    val name: String,
    val title: String,
    val category: String,
    val preview: String,
    val targetPath: String? = null,
    val billing: String? = null,
    val allowSessionApprove: Boolean = true,
)

/** 清理草稿和回收工具去重记录相互独立。关闭路径只记录失败阶段，不带调用参数。 */
internal suspend fun settleConversationRun(
    runId: RunId,
    cleanup: suspend (RunId) -> Unit,
    settle: (RunId) -> Unit,
    warn: (String) -> Unit = { com.kiyori.platform.logging.KiyoriLogger.w("ConversationTools", it) },
) {
    runCatching { cleanup(runId) }.onFailure {
        runCatching { warn("Staged write cleanup failed") }
    }
    runCatching { settle(runId) }.onFailure {
        runCatching { warn("Tool call settlement failed") }
    }
}

/**
 * Unified Kiyori capability bridge for Codex dynamic tools.
 *
 * Enforces:
 * - Single state ownership: delegates files, terminal, web/browser, memory, plans, images,
 *   MCP/Skills/ToolPkg/subagents directly to Kiyori's sole owners.
 * - Hard security boundaries: sensitive credential directories and explicit `FORBID` overrides
 *   in `ToolPermissionSystem` can never be bypassed, even in `FULL_ACCESS`.
 * - Three-tier session governance (`ASK`, `AUTO_REVIEW`, `FULL_ACCESS`, `READ_ONLY`) with
 *   in-chat confirmation cards and optional per-session approval memory.
 */
class ConversationTools internal constructor(
    private val context: Context,
    private val broker: EngineToolBroker,
    private val grants: WorkspaceGrantStore,
    private val patchProposals: PatchProposalRepository,
    private val connection: () -> com.kiyori.platform.engines.DefaultEnginePreference,
    private val authorized: (FundingRef) -> Boolean,
    private val antigravityConnection: (() -> com.kiyori.platform.engines.DefaultEnginePreference)? = null,
    private val workspaceRootRepository: com.kiyori.data.engines.WorkspaceRootRepository? = null,
    private val workspaceAccessResolver: com.kiyori.platform.storage.WorkspaceAccessResolver? = null,
    private val artifactIndex: com.kiyori.data.engines.ArtifactIndex? = null,
    private val artifactTransferService: ArtifactTransferService? = null,
    private val terminalSessionBroker: TerminalSessionBroker? = null,
) : CodexToolHandler, RunSettlement {
    internal data class HostAuthContext(
        val funding: FundingRef,
        val grantEpoch: Long,
    )

    private fun extractHostAuthContext(funding: FundingRef): HostAuthContext? =
        when (funding) {
            is FundingRef.HostAccount -> if (funding.runtime == com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY) {
                HostAuthContext(funding, funding.grantEpoch)
            } else null
            is FundingRef.ChatGptPlan -> HostAuthContext(funding, funding.grantEpoch)
            is FundingRef.CodexManaged -> HostAuthContext(funding, funding.grantEpoch)
            else -> null
        }
    private class Pending(val prompt: ToolConfirmation, val decision: CompletableDeferred<ToolDecisionChoice>)
    private class CallDedupEntry(
        val runId: String,
        val argsDigest: String,
        val deferred: CompletableDeferred<JSONObject>,
        val createdAtMillis: Long,
    )

    private val appContext = context.applicationContext
    private val approvalMutex = Mutex()
    private val terminalCommands = TerminalCommandGate()
    private val callDedupLock = Any()
    private val callEntries = LinkedHashMap<String, CallDedupEntry>()
    private val _artifactReceipts = MutableStateFlow<List<WorkspaceArtifactReceipt>>(emptyList())
    val artifactReceipts = _artifactReceipts.asStateFlow()
    private val artifactLock = Any()
    @Volatile
    var onArtifactCommitted: ((WorkspaceArtifactReceipt) -> Unit)? = null
    val stagedWrites = StagedWorkspaceWriteStore(File(appContext.noBackupFilesDir, "staged_writes"))
    private val outstanding = MutableStateFlow<ToolConfirmation?>(null)
    val confirmation = outstanding.asStateFlow()
    @Volatile private var pending: Pending? = null
    private val sessionApprovals = ConcurrentHashMap<String, MutableSet<String>>()
    private val sessionPolicyEpoch = ConcurrentHashMap<String, Long>()

    fun artifactReceiptsForChat(chatId: String): List<WorkspaceArtifactReceipt> =
        _artifactReceipts.value.filter { it.chatId == chatId }

    fun artifactReceiptsForRun(runId: RunId): List<WorkspaceArtifactReceipt> =
        _artifactReceipts.value.filter { it.runId == runId }

    override suspend fun settleRun(runId: RunId) {
        settleConversationRun(runId, stagedWrites::cleanupRun, ::onRunSettled)
    }

    fun onRunSettled(runId: RunId) {
        synchronized(callDedupLock) {
            // Only evict settled call caches for finished runs beyond retention cap;
            // never clear active runs' deduplication state.
            val keysToDrop = callEntries.entries
                .filter { it.value.runId == runId.value && it.value.deferred.isCompleted }
                .map { it.key }
            if (callEntries.size > 256) {
                keysToDrop.forEach { callEntries.remove(it) }
            }
        }
    }

    private fun recordArtifactReceipt(receipt: WorkspaceArtifactReceipt) {
        synchronized(artifactLock) {
            val next = (_artifactReceipts.value + receipt).takeLast(MAX_RETAINED_RECEIPTS)
            _artifactReceipts.value = next
        }
        runCatching { onArtifactCommitted?.invoke(receipt) }
    }

    val images = CodexImageGeneration(appContext)
    private val configs by lazy { ModelConfigManager(appContext) }
    private val toolHandler by lazy { AIToolHandler.getInstance(appContext) }
    private val permissionSystem by lazy { ToolPermissionSystem.getInstance(appContext) }
    private val workspaceRepo by lazy { ConversationWorkspaceRepository(AppDatabase.getDatabase(appContext)) }
    private val envPreferences by lazy { com.kiyori.data.preferences.EnvPreferences.getInstance(appContext) }
    private val toolPkgEnvRepo by lazy { com.kiyori.data.preferences.ToolPkgHostEnvironmentRepository.getInstance(appContext) }
    private val skillRepository by lazy { com.kiyori.data.skill.SkillRepository.getInstance(appContext) }

    fun decide(id: String, allow: Boolean) {
        decideChoice(id, if (allow) ToolDecisionChoice.ALLOW_ONCE else ToolDecisionChoice.DENY)
    }

    fun decideChoice(id: String, choice: ToolDecisionChoice) {
        pending?.takeIf { it.prompt.id == id }?.decision?.complete(choice)
    }

    fun clearSessionApprovals(chatId: String) {
        sessionApprovals.remove(chatId)
        sessionPolicyEpoch.compute(chatId) { _, prev -> (prev ?: 0L) + 1L }
        pending?.takeIf { it.prompt.chatId == chatId }?.decision?.complete(ToolDecisionChoice.DENY)
    }

    fun invalidatePendingForChat(chatId: String) {
        clearSessionApprovals(chatId)
    }

    private fun accepts(plan: com.kiyori.capability.engines.TurnPlan, name: String): Boolean =
        if (plan.engine == com.kiyori.capability.engines.EngineId.ANTIGRAVITY) {
            antigravityConnection?.invoke()?.let { AntigravityConnectionPlugin.accepts(it, plan, name) } == true
        } else plan.funding !is FundingRef.HostAccount && CodexConnectionPlugin.accepts(connection(), plan, name)

    override suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject {
        val plan = run.plan
        val source = extractHostAuthContext(plan.funding) ?: return denied()
        if (!authorized(source.funding) || !accepts(plan, name) ||
            isExplicitlyForbidden(name)
        ) {
            return denied()
        }
        when (val validation = CodexDynamicTools.validate(name, args, plan.enabledTools)) {
            is CodexDynamicTools.ValidationResult.Valid -> Unit
            is CodexDynamicTools.ValidationResult.ToolNotAllowed -> return denied()
            is CodexDynamicTools.ValidationResult.InvalidArgument ->
                return CodexDynamicTools.result(false, validation.toJsonString())
        }
        // Character card or policy explicit tool denial check.
        if (name.lowercase() in plan.characterForbiddenTools) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_CHARACTER_POLICY")
        }

        // Per-call in-flight & completed idempotency keyed by (runId, callId):
        // - Identical (runId, callId, argsDigest) awaits the single in-flight deferred (no concurrent double side-effects).
        // - Identical (runId, callId) with a DIFFERENT argsDigest is rejected immediately as conflict.
        val dedupKey = "${run.runId.value}:$callId"
        val argsDigest = sha256Short("$name|${canonicalizeJson(args)}")
        val ownDeferred: CompletableDeferred<JSONObject>?
        val existingEntry: CallDedupEntry?
        synchronized(callDedupLock) {
            val found = callEntries[dedupKey]
            if (found != null) {
                if (found.argsDigest != argsDigest) {
                    return CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "TOOL_CALL_ARGS_CONFLICT")
                            .put("message", "相同调用标识收到不同参数摘要，已拒绝重复执行")
                            .put("retryable", false)
                            .toString(),
                    )
                }
                existingEntry = found
                ownDeferred = null
            } else {
                val created = CompletableDeferred<JSONObject>()
                callEntries[dedupKey] = CallDedupEntry(
                    runId = run.runId.value,
                    argsDigest = argsDigest,
                    deferred = created,
                    createdAtMillis = System.currentTimeMillis(),
                )
                pruneCompletedCallEntriesLocked(activeRunId = run.runId.value)
                existingEntry = null
                ownDeferred = created
            }
        }
        if (existingEntry != null) {
            return existingEntry.deferred.await()
        }
        val activeDeferred = requireNotNull(ownDeferred)

        val outcome = try {
            // Hard READ_ONLY guard BEFORE all dispatches (covering legacy broker, fs, terminal, memory, plan, image, extensions).
            if (plan.permissionPreset == CodexPermissionPreset.READ_ONLY && name in MUTATING_OR_EXEC_TOOLS) {
                CodexDynamicTools.result(false, "READ_ONLY_MODE_FORBIDS_MUTATION")
            } else if (name in EngineToolBroker.ALLOWED_TOOLS) {
                // Legacy selection-scoped broker tools (backward compatibility).
                val grant = plan.hostGrantId?.let(grants::getValidGrant)
                when {
                    grant == null -> CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "SELECTION_GRANT_REQUIRED")
                            .put("message", "当前对话未绑定选区文件授权，请先选择文件或改用工作区文件工具 kiyori_fs_*。")
                            .put("retryable", false)
                            .toString(),
                    )
                    grant.chatId != run.chatId || grant.grantEpoch != source.grantEpoch -> CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "SELECTION_GRANT_EXPIRED")
                            .put("message", "选区授权已过期或不属于当前对话，请重新选择文件。")
                            .put("retryable", false)
                            .toString(),
                    )
                    else -> {
                        val result = broker.invoke(run.chatId, run.runId, grant.grantId, callId, name, args)
                        CodexDynamicTools.result(
                            result.ok,
                            if (result.ok) result.payload.toString()
                            else result.errorCode?.takeIf { it.matches(Regex("[A-Z_]+")) } ?: "WORKSPACE_DENIED",
                        )
                    }
                }
            } else {
                when (name) {
                    "kiyori_fs_list" -> handleFsList(run, args)
                    "kiyori_fs_read" -> handleFsRead(run, args)
                    "kiyori_fs_search" -> handleFsSearch(run, args)
                    "kiyori_fs_view_image" -> handleFsViewImage(run, source, args)
                    "kiyori_fs_edit" -> handleFsEdit(run, source, callId, args)
                    "kiyori_fs_write" -> handleFsWrite(run, source, callId, args)
                    "kiyori_fs_write_begin" -> handleFsWriteBegin(run, source, args)
                    "kiyori_fs_write_chunk" -> handleFsWriteChunk(run, args)
                    "kiyori_fs_write_status" -> handleFsWriteStatus(run, args)
                    "kiyori_fs_write_commit" -> handleFsWriteCommit(run, source, callId, args)
                    "kiyori_fs_write_abort" -> handleFsWriteAbort(run, args)
                    "kiyori_fs_delete" -> handleFsDelete(run, source, callId, args)
                    "kiyori_artifact_list" -> handleArtifactList(run, args)
                    "kiyori_artifact_stat" -> handleArtifactStat(run, args)
                    "kiyori_artifact_view" -> handleArtifactView(run, source, args)
                    "kiyori_artifact_export" -> handleArtifactExport(run, source, callId, args)
                    "kiyori_terminal_exec" -> handleTerminalExec(run, source, args)
                    "kiyori_web_search" -> handleWebSearch(run, source, args)
                    "kiyori_visit_web" -> handleVisitWeb(run, source, args)
                    "kiyori_memory" -> handleMemorySearch(run, source, args)
                    "kiyori_memory_save" -> handleMemorySave(run, source, args)
                    "kiyori_plan_update" -> handlePlanUpdate(run, args)
                    "kiyori_image" -> handleImageGenerate(run, source, args)
                    "kiyori_list_extensions" -> handleListExtensions(run, args)
                    "kiyori_read_skill" -> handleReadSkill(run, args)
                    "kiyori_call_extension" -> handleCallExtension(run, source, args)
                    else -> denied()
                }
            }
        } catch (error: Throwable) {
            // A failed MCP response can arrive after the write. Keep this run's idempotency
            // entry so a duplicate request cannot repeat an uncertain action.
            if (plan.engine != com.kiyori.capability.engines.EngineId.ANTIGRAVITY) {
                synchronized(callDedupLock) { callEntries.remove(dedupKey) }
            }
            activeDeferred.completeExceptionally(error)
            throw error
        }
        activeDeferred.complete(outcome)
        return outcome
    }

    private fun pruneCompletedCallEntriesLocked(activeRunId: String) {
        if (callEntries.size <= 512) return
        val removable = callEntries.entries
            .filter { it.value.runId != activeRunId && it.value.deferred.isCompleted }
            .sortedBy { it.value.createdAtMillis }
            .take((callEntries.size - 384).coerceAtLeast(1))
            .map { it.key }
        removable.forEach { callEntries.remove(it) }
    }

    private fun canonicalizeJson(obj: JSONObject): String {
        val keys = obj.keys().asSequence().toList().sorted()
        val sb = StringBuilder("{")
        keys.forEachIndexed { idx, k ->
            if (idx > 0) sb.append(',')
            sb.append(JSONObject.quote(k)).append(':')
            val v = obj.opt(k)
            when (v) {
                is JSONObject -> sb.append(canonicalizeJson(v))
                else -> sb.append(v?.toString() ?: "null")
            }
        }
        sb.append('}')
        return sb.toString()
    }

    private fun sha256Short(raw: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)

    // region Workspace & File Operations

    private suspend fun handleFsList(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val rawPath = args.optString("path").trim()
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val maxDepth = args.optInt("maxDepth", 2).coerceIn(1, 6)
        val cursor = args.optInt("cursor", 0).coerceAtLeast(0)
        val limit = args.optInt("limit", 150).coerceIn(1, 200)
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) {
            return@withContext CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND: 请先在工作台或项目中绑定文件夹")
        }
        val target = resolveTargetFile(rawPath, roots, rootId)
            ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (!target.exists() || !target.isDirectory || java.nio.file.Files.isSymbolicLink(target.toPath())) {
            return@withContext CodexDynamicTools.result(false, "DIRECTORY_NOT_FOUND")
        }
        val collected = mutableListOf<JSONObject>()
        var skippedSymlinks = 0
        var scanCapped = false
        val maxScan = (cursor + limit + 1).coerceAtMost(2000)
        fun walk(dir: File, depth: Int) {
            if (collected.size >= maxScan || depth > maxDepth) {
                if (collected.size >= maxScan) scanCapped = true
                return
            }
            val children = dir.listFiles()?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })) ?: return
            for (child in children) {
                if (collected.size >= maxScan) {
                    scanCapped = true
                    break
                }
                if (java.nio.file.Files.isSymbolicLink(child.toPath())) {
                    skippedSymlinks++
                    continue
                }
                if (isSensitivePath(child)) continue
                val (entryRootId, entryRel, entryDisplay) = describeRelativePath(child, roots)
                collected += JSONObject()
                    .put("rootId", entryRootId)
                    .put("relativePath", entryRel)
                    .put("path", entryDisplay)
                    .put("type", if (child.isDirectory) "dir" else "file")
                    .put("size", if (child.isFile) child.length() else 0L)
                if (child.isDirectory && depth < maxDepth && child.name !in IGNORED_DIRS) {
                    walk(child, depth + 1)
                }
            }
        }
        walk(target, 1)
        val entries = JSONArray()
        var approxChars = 0
        var idx = cursor
        while (idx < collected.size && entries.length() < limit) {
            val item = collected[idx]
            val itemLen = item.toString().length + 2
            if (entries.length() > 0 && approxChars + itemLen > MAX_SERIALIZED_RESULT_CHARS) break
            entries.put(item)
            approxChars += itemLen
            idx++
        }
        val hasMore = idx < collected.size || scanCapped
        val rootsArr = JSONArray().apply {
            roots.forEach { r ->
                put(
                    JSONObject()
                        .put("rootId", r.rootId)
                        .put("displayPath", r.binding.displayPath)
                        .put("environment", r.binding.environment),
                )
            }
        }
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("roots", rootsArr)
                .put("entries", entries)
                .put("returned", entries.length())
                .put("skippedSymlinks", skippedSymlinks)
                .put("truncated", hasMore)
                .apply { if (hasMore) put("nextCursor", idx) }
                .toString(),
        )
    }

    private suspend fun handleFsRead(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return@withContext CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val target = resolveTargetFile(args.optString("path").trim(), roots, rootId)
            ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return@withContext CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")
        if (!target.isFile || !target.canRead()) return@withContext CodexDynamicTools.result(false, "FILE_NOT_FOUND")
        val fileSize = target.length()
        if (fileSize > MAX_READ_FILE_BYTES) {
            return@withContext CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "FILE_TOO_LARGE")
                    .put("sizeBytes", fileSize)
                    .put("maxBytes", MAX_READ_FILE_BYTES)
                    .put("retryable", false)
                    .toString(),
            )
        }

        val bytes = runCatching { WorkspaceGrantStore.readRegular(target.canonicalFile) }.getOrElse {
            return@withContext CodexDynamicTools.result(false, "FILE_READ_FAILED")
        }
        if (WorkspaceGrantStore.looksBinary(bytes)) {
            return@withContext CodexDynamicTools.result(false, "BINARY_FILE_BLOCKED")
        }
        val hasUtf8Bom = WorkspaceGrantStore.hasUtf8Bom(bytes)
        val decoded = WorkspaceGrantStore.decodeUtf8Strict(bytes, stripBom = true).getOrElse {
            return@withContext CodexDynamicTools.result(false, "INVALID_UTF8_FILE")
        }
        val digest = WorkspaceGrantStore.sha256Hex(bytes)
        val detectedEol = WorkspaceTextLineEndings.detect(decoded)
        val endsWithNewline = WorkspaceTextLineEndings.endsWithNewline(decoded)
        val preserveLineEndings = args.optString("lineEndings").trim().equals("raw", ignoreCase = true)
        val startLine = args.optInt("startLine", 1).coerceAtLeast(1)
        val lineCount = args.optInt("lineCount", 200).coerceIn(1, 500)
        // Bound content BEFORE JSON serialization so the serialized JSON is NEVER chopped mid-string!
        val slice = WorkspaceTextLineEndings.sliceLines(
            text = decoded,
            startLine = startLine,
            lineCount = lineCount,
            maxContentChars = MAX_READ_CONTENT_CHARS,
            preserveLineEndings = preserveLineEndings,
        )
        val (entryRootId, entryRel, entryDisplay) = describeRelativePath(target, roots)
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("rootId", entryRootId)
                .put("relativePath", entryRel)
                .put("path", entryDisplay)
                .put("sizeBytes", bytes.size)
                .put("digest", digest)
                .put("lineEnding", detectedEol)
                .put("hasUtf8Bom", hasUtf8Bom)
                .put("endsWithNewline", endsWithNewline)
                .put("lineEndingsReturned", if (preserveLineEndings) "raw" else "normalized")
                .put("startLine", slice.startLine)
                .put("endLine", slice.endLine)
                .put("totalLines", slice.totalLines)
                .put("truncated", slice.hasMore)
                .put("clippedLongLine", slice.clippedLongLine)
                .apply { slice.nextLine?.let { put("nextLine", it) } }
                .put("content", slice.content)
                .toString(),
        )
    }

    private suspend fun handleFsSearch(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val query = args.optString("query").trim()
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return@withContext CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rawPath = args.optString("path").trim()
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val baseDir = if (rawPath.isBlank() && rootId == null) {
            roots.first().hostDir
        } else {
            resolveTargetFile(rawPath, roots, rootId)
                ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        }
        val hits = JSONArray()
        var skippedLargeFiles = 0
        val skippedLargeFileSamples = mutableListOf<String>()
        var skippedBinaryOrUnreadable = 0
        var scannedFiles = 0
        var scannedBytes = 0L
        var budgetReached = false
        val startMs = System.currentTimeMillis()
        var approxChars = 0

        suspend fun scan(file: File, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (budgetReached || hits.length() >= 80 || depth > 12) return
            if (System.currentTimeMillis() - startMs > MAX_SEARCH_TIME_MS ||
                scannedFiles >= MAX_SEARCH_FILES ||
                scannedBytes >= MAX_SEARCH_TOTAL_BYTES
            ) {
                budgetReached = true
                return
            }
            if (java.nio.file.Files.isSymbolicLink(file.toPath()) || isSensitivePath(file)) return
            if (file.isDirectory) {
                if (file.name in IGNORED_DIRS) return
                file.listFiles()?.forEach { scan(it, depth + 1) }
                return
            }
            if (!file.isFile) return
            val len = file.length()
            if (len > MAX_SEARCH_SINGLE_FILE_BYTES) {
                skippedLargeFiles++
                if (skippedLargeFileSamples.size < 5) {
                    skippedLargeFileSamples += describeRelativePath(file, roots).third
                }
                return
            }
            scannedFiles++
            scannedBytes += len
            val bytes = runCatching { WorkspaceGrantStore.readRegular(file.canonicalFile) }.getOrNull() ?: run {
                skippedBinaryOrUnreadable++
                return
            }
            if (WorkspaceGrantStore.looksBinary(bytes)) {
                skippedBinaryOrUnreadable++
                return
            }
            val text = WorkspaceGrantStore.decodeUtf8Strict(bytes, stripBom = true).getOrNull() ?: run {
                skippedBinaryOrUnreadable++
                return
            }
            val (entryRootId, entryRel, entryDisplay) = describeRelativePath(file, roots)
            text.lineSequence().forEachIndexed { idx, line ->
                if (hits.length() < 80 && !budgetReached && line.contains(query, ignoreCase = true)) {
                    val obj = JSONObject()
                        .put("rootId", entryRootId)
                        .put("relativePath", entryRel)
                        .put("path", entryDisplay)
                        .put("line", idx + 1)
                        .put("text", line.trim().take(240))
                    val sz = obj.toString().length + 2
                    if (approxChars + sz > MAX_SERIALIZED_RESULT_CHARS) {
                        budgetReached = true
                    } else {
                        hits.put(obj)
                        approxChars += sz
                    }
                }
            }
        }
        scan(baseDir, 0)
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("matches", hits)
                .put("scannedFiles", scannedFiles)
                .put("maxFileBytes", MAX_SEARCH_SINGLE_FILE_BYTES)
                .put("skippedLargeFiles", skippedLargeFiles)
                .apply {
                    if (skippedLargeFileSamples.isNotEmpty()) {
                        put("skippedLargeFileSamples", JSONArray(skippedLargeFileSamples))
                    }
                }
                .put("skippedBinaryOrUnreadable", skippedBinaryOrUnreadable)
                .put("truncated", budgetReached || hits.length() >= 80)
                .toString(),
        )
    }

    private suspend fun handleFsViewImage(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        if (!run.plan.modelSupportsVision) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "MODEL_VISION_UNSUPPORTED")
                    .put("message", "当前模型不支持图片输入。")
                    .put("retryable", false)
                    .toString(),
            )
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val target = resolveTargetFile(args.optString("path").trim(), roots, rootId)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")
        if (!target.isFile || !target.canRead()) return CodexDynamicTools.result(false, "FILE_NOT_FOUND")
        val (entryRootId, entryRel, entryDisplay) = describeRelativePath(target, roots)
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_fs_view_image",
            category = "files_view_image",
            title = "向模型发送工作区图片 · ${target.name}",
            preview = "只读查看并发送至当前模型：$entryDisplay (${target.length()} B)",
            targetPath = entryDisplay,
            autoApproveInAutoReview = true,
            autoApproveInAsk = false,
        )
        if (!approved) return denied()
        val requestedDetail = args.optString("detail").trim().takeIf { it.isNotEmpty() }
        val prepared = withContext(Dispatchers.IO) {
            com.kiyori.platform.engines.CodexImageInput.prepareWorkspaceImage(
                file = target.canonicalFile,
                detail = requestedDetail,
            )
        }.getOrElse { err ->
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", err.message ?: "IMAGE_READ_FAILED")
                    .put("path", entryDisplay)
                    .put("retryable", false)
                    .toString(),
            )
        }
        val metadata = JSONObject()
            .put("viewed", true)
            .put("rootId", entryRootId)
            .put("relativePath", entryRel)
            .put("path", entryDisplay)
            .put("detail", prepared.detail)
            .put("width", prepared.width)
            .put("height", prepared.height)
            .put("mimeType", prepared.mimeType)
            .put("encodedBytes", prepared.encodedBytes)
            .apply {
                prepared.originalMimeType?.let { put("originalMimeType", it) }
                prepared.degradationNotice?.let { put("degradationNotice", it) }
            }
            .toString()
        return CodexDynamicTools.resultWithInputImage(metadata, prepared.dataUrl)
    }

    // region Unified Managed Artifacts (kiyori_artifact_list / stat / view / export — Chapter 06 / F09)

    private suspend fun handleArtifactList(run: AdmittedRun, args: JSONObject): JSONObject {
        val index = artifactIndex ?: return CodexDynamicTools.result(
            false, JSONObject().put("code", "ARTIFACT_SERVICE_UNAVAILABLE").put("retryable", false).toString(),
        )
        val scope = args.optString("scope").trim().lowercase()
        val turnKey = if (scope == "turn" || scope == "current_turn") "hosted:${run.runId.value}" else null
        val cursor = args.optString("cursor").trim().takeIf { it.isNotEmpty() }
        val limit = args.optInt("limit", 10).coerceIn(1, 50)
        val (items, nextCursor) = index.listForTurn(
            chatId = run.chatId,
            turnKey = turnKey,
            cursor = cursor,
            limit = limit,
        )
        val arr = JSONArray()
        for (h in items) {
            arr.put(
                JSONObject()
                    .put("artifactId", h.artifactId)
                    .put("kind", h.kind.name.lowercase())
                    .put("mimeType", h.mime)
                    .put("byteCount", h.byteCount)
                    .put("sha256", h.sha256)
                    .put("createdAtMillis", h.createdAtMillis)
                    .put("canExport", true)
                    .put("canView", h.mime.startsWith("image/"))
                    .apply {
                        h.width?.let { put("width", it) }
                        h.height?.let { put("height", it) }
                    },
            )
        }
        return CodexDynamicTools.result(
            true,
            JSONObject()
                .put("artifacts", arr)
                .put("count", items.size)
                .put("hasMore", nextCursor != null)
                .apply { nextCursor?.let { put("nextCursor", it) } }
                .toString(),
        )
    }

    private suspend fun handleArtifactStat(run: AdmittedRun, args: JSONObject): JSONObject {
        val index = artifactIndex ?: return CodexDynamicTools.result(
            false,
            JSONObject().put("code", "ARTIFACT_NOT_FOUND").put("retryable", false).toString(),
        )
        val artifactId = args.optString("artifactId").trim()
        if (artifactId.isEmpty()) {
            return CodexDynamicTools.result(
                false,
                JSONObject().put("code", "INVALID_ARGUMENT").put("field", "artifactId").put("retryable", false).toString(),
            )
        }
        val pair = index.getReadableFileForChat(run.chatId, artifactId)
            ?: return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "ARTIFACT_NOT_FOUND")
                    .put("message", "当前对话中未找到该产物。")
                    .put("retryable", false)
                    .toString(),
            )
        val (h, file) = pair
        return CodexDynamicTools.result(
            true,
            JSONObject()
                .put("artifactId", h.artifactId)
                .put("kind", h.kind.name.lowercase())
                .put("mimeType", h.mime)
                .put("byteCount", h.byteCount)
                .put("sha256", h.sha256)
                .put("originalExists", file.isFile && file.canRead())
                .put("createdAtMillis", h.createdAtMillis)
                .put("canExport", true)
                .put("canView", h.mime.startsWith("image/"))
                .apply {
                    h.width?.let { put("width", it) }
                    h.height?.let { put("height", it) }
                }
                .toString(),
        )
    }

    private suspend fun handleArtifactView(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        if (!run.plan.modelSupportsVision) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "MODEL_DOES_NOT_SUPPORT_VISION")
                    .put("message", "当前模型不支持图片输入。")
                    .put("retryable", false)
                    .toString(),
            )
        }
        val index = artifactIndex ?: return CodexDynamicTools.result(false, "ARTIFACT_NOT_FOUND")
        val artifactId = args.optString("artifactId").trim()
        if (artifactId.isEmpty()) return CodexDynamicTools.result(false, "INVALID_ARGUMENT")
        val (handle, file) = index.getReadableFileForChat(run.chatId, artifactId)
            ?: return CodexDynamicTools.result(
                false,
                JSONObject().put("code", "ARTIFACT_NOT_FOUND").put("retryable", false).toString(),
            )
        if (!handle.mime.startsWith("image/")) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "ARTIFACT_NOT_IMAGE")
                    .put("mimeType", handle.mime)
                    .put("retryable", false)
                    .toString(),
            )
        }
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_artifact_view",
            category = "files_view_image",
            title = "向模型发送会话产物图片 · ${handle.artifactId}",
            preview = "只读查看产物 ${handle.artifactId} (${handle.mime}, ${handle.byteCount} B)",
            autoApproveInAutoReview = true,
            autoApproveInAsk = false,
        )
        if (!approved) return denied()
        val requestedDetail = args.optString("detail").trim().takeIf { it.isNotEmpty() }
        val prepared = withContext(Dispatchers.IO) {
            com.kiyori.platform.engines.CodexImageInput.prepareWorkspaceImage(
                file = file.canonicalFile,
                detail = requestedDetail,
            )
        }.getOrElse { err ->
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", err.message ?: "IMAGE_READ_FAILED")
                    .put("artifactId", artifactId)
                    .put("retryable", false)
                    .toString(),
            )
        }
        val metadata = JSONObject()
            .put("viewed", true)
            .put("artifactId", handle.artifactId)
            .put("detail", prepared.detail)
            .put("originalMimeType", handle.mime)
            .put("width", prepared.width)
            .put("height", prepared.height)
            .put("mimeType", prepared.mimeType)
            .put("encodedBytes", prepared.encodedBytes)
            .apply {
                prepared.degradationNotice?.let { put("degradationNotice", it) }
            }
            .toString()
        return CodexDynamicTools.resultWithInputImage(metadata, prepared.dataUrl)
    }

    private suspend fun handleArtifactExport(
        run: AdmittedRun,
        source: HostAuthContext,
        callId: String,
        args: JSONObject,
    ): JSONObject {
        val transfer = artifactTransferService
            ?: return CodexDynamicTools.result(
                false,
                JSONObject().put("code", "ARTIFACT_SERVICE_UNAVAILABLE").put("retryable", false).toString(),
            )
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")

        val artifactId = args.optString("artifactId").trim()
        val rawPath = args.optString("path").trim()
        val requestedRootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val modeStr = args.optString("mode").trim().lowercase()
        val expectedSha = args.optString("expectedDigest").trim()
            .ifEmpty { args.optString("expectedTargetSha256").trim() }
            .takeIf { it.isNotEmpty() }
        val opId = args.optString("operationId").trim().ifEmpty { "op_${run.runId.value}_$callId" }

        if (artifactId.isEmpty() || rawPath.isEmpty()) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "INVALID_ARGUMENT")
                    .put("message", "artifactId 和 path 均为必填项。")
                    .put("retryable", false)
                    .toString(),
            )
        }

        val parsedUri = com.kiyori.capability.engines.WorkspaceFileId.parseLogicalUri(rawPath)
        val parsedPrefix = com.kiyori.capability.engines.WorkspaceFileId.parseRootPrefixedPath(
            rawPath,
            roots.map { it.rootId }.toSet(),
        )
        val effectiveRootId = parsedUri?.rootKey ?: parsedPrefix?.rootKey ?: requestedRootId ?: roots.first().rootId
        val effectiveRelPath = parsedUri?.relativePath ?: parsedPrefix?.relativePath ?: rawPath
        val matchedRoot = roots.firstOrNull { it.rootId == effectiveRootId }
            ?: return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "WORKSPACE_ROOT_NOT_FOUND")
                    .put("rootId", effectiveRootId)
                    .put("retryable", false)
                    .toString(),
            )

        val exportMode = when (modeStr) {
            "auto_rename" -> com.kiyori.capability.engines.ArtifactExportMode.AUTO_RENAME
            "replace_if_match" -> com.kiyori.capability.engines.ArtifactExportMode.REPLACE_IF_MATCH
            else -> com.kiyori.capability.engines.ArtifactExportMode.CREATE_ONLY
        }

        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_artifact_export",
            category = "files_write",
            title = "导出产物到工作区 · ${effectiveRelPath.substringAfterLast('/')}",
            preview = "将原件产物 $artifactId 按原始字节导出至 ${matchedRoot.rootId}:$effectiveRelPath（mode=${exportMode.name.lowercase()}）",
            targetPath = "${matchedRoot.rootId}:$effectiveRelPath",
            autoApproveInAutoReview = false,
            autoApproveInAsk = false,
        )
        if (!approved) return denied()

        val subjectRef = "engine:${run.plan.engine.value}:${run.plan.bindingId.value}"
        val nowMs = System.currentTimeMillis()
        val grant = com.kiyori.capability.engines.WorkspaceAccessGrant(
            grantId = "turn_${run.runId.value}",
            subjectRef = subjectRef,
            chatId = run.chatId,
            bindingId = run.plan.bindingId.value,
            runId = run.runId.value,
            rootKey = matchedRoot.rootId,
            allowedActions = setOf(
                com.kiyori.capability.engines.WorkspacePermissionAction.READ,
                com.kiyori.capability.engines.WorkspacePermissionAction.CREATE,
                com.kiyori.capability.engines.WorkspacePermissionAction.REPLACE,
            ),
            epoch = run.plan.revision,
            expiresAtMillis = nowMs + 600_000L,
        )
        val outcome = withContext(Dispatchers.IO) {
            transfer.exportToWorkspace(
                subjectRef = subjectRef,
                chatId = run.chatId,
                turnKey = "hosted:${run.runId.value}",
                environmentKey = matchedRoot.binding.environment,
                request = com.kiyori.capability.engines.ArtifactExportRequest(
                    artifactId = artifactId,
                    rootId = matchedRoot.rootId,
                    path = effectiveRelPath,
                    mode = exportMode,
                    operationId = opId,
                    expectedTargetDigest = expectedSha,
                ),
                grant = grant,
            )
        }

        return when (outcome) {
            is com.kiyori.capability.engines.ArtifactExportOutcome.Exported -> {
                val receipt = WorkspaceArtifactReceipt(
                    receiptId = outcome.receiptId,
                    chatId = run.chatId,
                    runId = run.runId,
                    callId = callId,
                    rootKey = outcome.rootKey,
                    rootAlias = matchedRoot.binding.displayPath.substringAfterLast('/').ifBlank { matchedRoot.rootId },
                    environmentKey = matchedRoot.binding.environment,
                    relativePath = outcome.relativePath,
                    fileName = outcome.relativePath.substringAfterLast('/'),
                    action = if (exportMode == com.kiyori.capability.engines.ArtifactExportMode.REPLACE_IF_MATCH) {
                        WorkspaceArtifactAction.UPDATED
                    } else {
                        WorkspaceArtifactAction.CREATED
                    },
                    digest = outcome.sha256,
                    sizeBytes = outcome.sizeBytes,
                    timestampMillis = System.currentTimeMillis(),
                    fileGeneration = System.currentTimeMillis(),
                    isCreate = exportMode != com.kiyori.capability.engines.ArtifactExportMode.REPLACE_IF_MATCH,
                    verifiedReadback = outcome.verifiedReadback,
                )
                recordArtifactReceipt(receipt)
                val logicalUri = com.kiyori.capability.engines.WorkspaceFileId(
                    rootKey = outcome.rootKey,
                    relativePath = outcome.relativePath,
                ).toLogicalUri()
                CodexDynamicTools.result(
                    true,
                    JSONObject()
                        .put("exported", true)
                        .put("receiptId", outcome.receiptId)
                        .put("artifactId", artifactId)
                        .put("rootId", outcome.rootKey)
                        .put("relativePath", outcome.relativePath)
                        .put("logicalUri", logicalUri)
                        .put("environment", matchedRoot.binding.environment)
                        .put("byteCount", outcome.sizeBytes)
                        .put("sha256", outcome.sha256)
                        .put("verifiedReadback", outcome.verifiedReadback)
                        .put("wasAutoRenamed", outcome.wasAutoRenamed)
                        .put("operationId", opId)
                        .toString(),
                )
            }
            is com.kiyori.capability.engines.ArtifactExportOutcome.TargetExists -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "TARGET_EXISTS_CONFLICT")
                    .put("existingPath", outcome.relativePath)
                    .put("suggestedRelativePath", outcome.suggestedAlternativePath)
                    .put("message", "目标文件已存在，未覆盖原文件。可改用建议文件名或指定 auto_rename / replace_if_match。")
                    .put("retryable", true)
                    .toString(),
            )
            is com.kiyori.capability.engines.ArtifactExportOutcome.TargetChanged -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "TARGET_DIGEST_MISMATCH")
                    .put("message", outcome.safeMessage)
                    .put("retryable", true)
                    .toString(),
            )
            is com.kiyori.capability.engines.ArtifactExportOutcome.SourceChanged -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "SOURCE_CHANGED")
                    .put("message", outcome.safeMessage)
                    .put("retryable", false)
                    .toString(),
            )
            is com.kiyori.capability.engines.ArtifactExportOutcome.IdempotencyConflict -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "IDEMPOTENCY_CONFLICT")
                    .put("operationId", outcome.operationId)
                    .put("retryable", false)
                    .toString(),
            )
            is com.kiyori.capability.engines.ArtifactExportOutcome.AccessDenied -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", outcome.code)
                    .put("message", outcome.safeMessage)
                    .put("retryable", false)
                    .toString(),
            )
            is com.kiyori.capability.engines.ArtifactExportOutcome.Failed -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", outcome.code)
                    .put("message", outcome.safeMessage)
                    .put("retryable", false)
                    .toString(),
            )
        }
    }

    // endregion

    private suspend fun handleFsEdit(run: AdmittedRun, source: HostAuthContext, callId: String, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("edit_file") || isExplicitlyForbidden("apply_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val target = resolveTargetFile(args.optString("path").trim(), roots, rootId)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")
        if (!target.isFile) return CodexDynamicTools.result(false, "FILE_NOT_FOUND")
        val existingSize = target.length()
        if (existingSize > MAX_READ_FILE_BYTES) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "FILE_TOO_LARGE")
                    .put("sizeBytes", existingSize)
                    .put("maxBytes", MAX_READ_FILE_BYTES)
                    .put("retryable", false)
                    .toString(),
            )
        }

        val explanation = args.optString("explanation").ifBlank { "Codex 文件编辑" }
        val expectedDigest = args.optString("expectedDigest").trim().takeIf { it.isNotEmpty() }
        val requestedEolRaw = args.optString("lineEnding").trim().takeIf { it.isNotEmpty() }
        val requestedEolPolicy = LineEndingPolicy.fromWireOrDefault(requestedEolRaw, LineEndingPolicy.PRESERVE_EXISTING)
        val requestedBomRaw = args.optString("utf8Bom").trim().takeIf { it.isNotEmpty() }
        val requestedBomPolicy = BomPolicy.fromWireOrDefault(
            requestedBomRaw,
            BomPolicy.PRESERVE_EXISTING,
        )
        val baseBytes = withContext(Dispatchers.IO) {
            runCatching { WorkspaceGrantStore.readRegular(target.canonicalFile) }.getOrNull()
        } ?: return CodexDynamicTools.result(false, "FILE_READ_FAILED")
        if (WorkspaceGrantStore.looksBinary(baseBytes)) {
            return CodexDynamicTools.result(false, "BINARY_FILE_BLOCKED")
        }
        val existingHasBom = WorkspaceGrantStore.hasUtf8Bom(baseBytes)
        val original = WorkspaceGrantStore.decodeUtf8Strict(baseBytes, stripBom = true).getOrElse {
            return CodexDynamicTools.result(false, "INVALID_UTF8_FILE")
        }
        val baseDigest = WorkspaceGrantStore.sha256Hex(baseBytes)
        if (expectedDigest != null && !expectedDigest.equals(baseDigest, ignoreCase = true)) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "FILE_CONFLICT")
                    .put("reason", "BASELINE_DIGEST_MISMATCH")
                    .put("expectedDigest", expectedDigest)
                    .put("actualDigest", baseDigest)
                    .put("retryable", true)
                    .toString(),
            )
        }
        return withWorkspaceEditMatch(original, args, requestedEolPolicy == LineEndingPolicy.PRESERVE_EXISTING) { matchResult ->
            val finalPolicy = when (requestedEolPolicy) {
                LineEndingPolicy.LF -> LineEndingPolicy.LF
                LineEndingPolicy.CRLF -> LineEndingPolicy.CRLF
                // replaceSnippet already preserved the span's EOL when requestedEolPolicy == PRESERVE_EXISTING;
                // commit with AS_INPUT so PatchProposalRepository never silently mangles CRLF/LF or trailing newlines!
                LineEndingPolicy.PRESERVE_EXISTING, LineEndingPolicy.AS_INPUT -> LineEndingPolicy.AS_INPUT
            }
            val relPath = relativeToRoots(target, roots)
            commitWorkspaceFileWrite(
                run = run,
                source = source,
                callId = callId,
                roots = roots,
                target = target,
                relPath = relPath,
                calledToolName = "kiyori_fs_edit",
                frozenBaseDigest = baseDigest,
                original = original,
                updated = matchResult.updatedText,
                explanation = explanation,
                isCreate = false,
                lineEndingPolicy = finalPolicy,
                bomPolicy = requestedBomPolicy,
                existingHasBom = existingHasBom,
                extraReceiptFields = mapOf(
                    // The replacement already applied preserve. Expose the caller's
                    // policy separately from the byte writer's internal commit mode.
                    "lineEndingPolicy" to requestedEolPolicy.wireValue,
                    "commitLineEndingPolicy" to finalPolicy.wireValue,
                    "eolNormalizedMatch" to matchResult.matchedNormalizedEol,
                    "matchStartLine" to matchResult.matchStartLine,
                    "matchEndLine" to matchResult.matchEndLine,
                    "matchCount" to matchResult.matchCount,
                ),
            )
        }
    }

    private suspend fun handleFsWrite(run: AdmittedRun, source: HostAuthContext, callId: String, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("write_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val target = resolveTargetFile(args.optString("path").trim(), roots, rootId)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")

        val content = args.optString("content")
        val requestedEolPolicy = LineEndingPolicy.fromWireOrDefault(
            args.optString("lineEnding").trim().takeIf { it.isNotEmpty() },
            LineEndingPolicy.AS_INPUT,
        )
        val requestedBomPolicy = BomPolicy.fromWireOrDefault(
            args.optString("utf8Bom").trim().takeIf { it.isNotEmpty() },
            BomPolicy.AS_INPUT,
        )
        val proposedByteCount = content.toByteArray(Charsets.UTF_8).size.toLong()
        if (proposedByteCount > MAX_READ_FILE_BYTES) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "FILE_TOO_LARGE")
                    .put("sizeBytes", proposedByteCount)
                    .put("maxBytes", MAX_READ_FILE_BYTES)
                    .put("retryable", false)
                    .toString(),
            )
        }
        val explanation = args.optString("explanation").ifBlank { "Codex 写入文件" }
        val existsOnDisk = java.nio.file.Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        val baseDigest: String
        val original: String
        val existingHasBom: Boolean
        if (existsOnDisk) {
            if (!target.isFile) return CodexDynamicTools.result(false, "TARGET_NOT_REGULAR_FILE")
            val existingSize = target.length()
            if (existingSize > MAX_READ_FILE_BYTES) {
                return CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "FILE_TOO_LARGE")
                        .put("sizeBytes", existingSize)
                        .put("maxBytes", MAX_READ_FILE_BYTES)
                        .put("retryable", false)
                        .toString(),
                )
            }
            val baseBytes = withContext(Dispatchers.IO) {
                runCatching { WorkspaceGrantStore.readRegular(target.canonicalFile) }.getOrNull()
            } ?: return CodexDynamicTools.result(false, "FILE_READ_FAILED")
            if (WorkspaceGrantStore.looksBinary(baseBytes)) {
                return CodexDynamicTools.result(false, "BINARY_FILE_BLOCKED")
            }
            existingHasBom = WorkspaceGrantStore.hasUtf8Bom(baseBytes)
            original = WorkspaceGrantStore.decodeUtf8Strict(baseBytes, stripBom = true).getOrElse {
                return CodexDynamicTools.result(false, "INVALID_UTF8_FILE")
            }
            baseDigest = WorkspaceGrantStore.sha256Hex(baseBytes)
        } else {
            existingHasBom = false
            original = ""
            baseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST
        }
        val relPath = relativeToRoots(target, roots)
        return commitWorkspaceFileWrite(
            run = run,
            source = source,
            callId = callId,
            roots = roots,
            target = target,
            relPath = relPath,
            calledToolName = "kiyori_fs_write",
            frozenBaseDigest = baseDigest,
            original = original,
            updated = content,
            explanation = explanation,
            isCreate = !existsOnDisk,
            lineEndingPolicy = requestedEolPolicy,
            bomPolicy = requestedBomPolicy,
            existingHasBom = existingHasBom,
        )
    }

    internal suspend fun commitWorkspaceFileWrite(
        run: AdmittedRun,
        source: HostAuthContext,
        callId: String = "",
        roots: List<ResolvedRoot>,
        target: File,
        relPath: String,
        calledToolName: String,
        frozenBaseDigest: String,
        original: String,
        updated: String,
        explanation: String,
        isCreate: Boolean,
        lineEndingPolicy: LineEndingPolicy = LineEndingPolicy.AS_INPUT,
        bomPolicy: BomPolicy = BomPolicy.AS_INPUT,
        existingHasBom: Boolean = false,
        extraReceiptFields: Map<String, Any?> = emptyMap(),
    ): JSONObject {
        val targetHasBom = WorkspaceTextLineEndings.resolveUtf8Bom(
            content = updated,
            policy = bomPolicy,
            isCreate = isCreate,
            existingHasBom = existingHasBom,
        )
        val effectiveUpdated = WorkspaceTextLineEndings.applyPolicy(
            content = updated,
            policy = lineEndingPolicy,
            isCreate = isCreate,
            existingLineEnding = if (original.contains("\r\n")) "\r\n" else "\n",
            existingEndsWithNewline = original.endsWith("\n"),
        )
        val originalBytes = original.toByteArray(Charsets.UTF_8).size + if (existingHasBom) 3 else 0
        val updatedBytes = effectiveUpdated.toByteArray(Charsets.UTF_8).size + if (targetHasBom) 3 else 0
        val operationLabel = when {
            isCreate -> "新建文件"
            calledToolName == "kiyori_fs_edit" -> "编辑文件"
            else -> "覆盖文件"
        }
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = calledToolName,
            category = "files_write",
            title = "$operationLabel · ${target.name}",
            preview = "$explanation\n目标: $relPath ($originalBytes B → $updatedBytes B)",
            targetPath = relPath,
            autoApproveInAutoReview = true,
        )
        if (!approved) return denied()

        val resultLineEnding = WorkspaceTextLineEndings.detect(effectiveUpdated)
        // No-op write on existing file produces no mutation and no bogus undo entry (never report written=true).
        if (!isCreate && original == effectiveUpdated && existingHasBom == targetHasBom) {
            return CodexDynamicTools.result(
                true,
                JSONObject()
                    .put("written", false)
                    .put("noOp", true)
                    .put("path", relPath)
                    .put("absolutePath", runCatching { target.canonicalPath }.getOrDefault(target.absolutePath))
                    .put("sizeBytes", originalBytes)
                    .put("sha256", frozenBaseDigest)
                    .put("lineEnding", resultLineEnding)
                    .put("lineEndingPolicy", lineEndingPolicy.wireValue)
                    .put("hasUtf8Bom", targetHasBom)
                    .put("undoAvailable", false)
                    .apply { extraReceiptFields.forEach { (k, v) -> if (v != null) put(k, v) } }
                    .toString(),
            )
        }

        // All workspace writes go strictly through WorkspaceGrantStore + PatchProposalRepository.
        // Never silently fall back to renameTo / writeText on conflict, expiration, or failure!
        return withContext(Dispatchers.IO) {
            val canonicalTargetPath = runCatching { target.canonicalFile }.getOrDefault(target)
            val matchedEntry = roots.firstOrNull { root ->
                canonicalTargetPath.path == root.hostDir.path ||
                    canonicalTargetPath.path.startsWith(root.hostDir.path + File.separator)
            } ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
            val matchedRoot = matchedEntry.hostDir
            val relativeForGrant = canonicalTargetPath.relativeTo(matchedRoot).path.replace('\\', '/')
            val displayPath = if (roots.size > 1) "${matchedEntry.rootId}:$relativeForGrant" else relativeForGrant

            val grant = grants.createWriteGrant(
                chatId = run.chatId,
                rootDirectory = matchedRoot,
                rootAlias = matchedRoot.name,
                relativePath = relativeForGrant,
                grantEpoch = source.grantEpoch,
                workspaceRevision = run.plan.policyRevision,
                allowCreate = isCreate,
                expectedBaseDigest = frozenBaseDigest,
            ).getOrElse { err ->
                val reason = err.message ?: "WORKSPACE_GRANT_FAILED"
                val code = if (reason in setOf("BASELINE_DIGEST_MISMATCH", "FILE_ALREADY_EXISTS")) {
                    "FILE_CONFLICT"
                } else {
                    "WRITE_REJECTED"
                }
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", code)
                        .put("reason", reason)
                        .put("path", relPath)
                        .put("retryable", false)
                        .toString(),
                )
            }
            val entry = grant.files.firstOrNull()
                ?: return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "WRITE_REJECTED")
                        .put("reason", "GRANT_ENTRY_MISSING")
                        .put("path", relPath)
                        .put("retryable", false)
                        .toString(),
                )

            val proposal = patchProposals.createProposal(
                chatId = run.chatId,
                runId = run.runId,
                grantId = grant.grantId,
                fileRef = entry.fileRef,
                expectedBaseDigest = frozenBaseDigest,
                proposedContent = updated,
                explanation = explanation,
                lineEndingPolicy = lineEndingPolicy,
                bomPolicy = bomPolicy,
            ).getOrElse { err ->
                val reason = err.message ?: "PROPOSAL_FAILED"
                val code = if (reason in setOf("BASELINE_DIGEST_MISMATCH", "FILE_ALREADY_EXISTS")) {
                    "FILE_CONFLICT"
                } else {
                    "WRITE_REJECTED"
                }
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", code)
                        .put("reason", reason)
                        .put("path", relPath)
                        .put("retryable", false)
                        .toString(),
                )
            }

            when (
                val writeback = patchProposals.approveAndApply(
                    proposalId = proposal.proposalId,
                    expectedBaseDigest = proposal.baseDigest,
                    expectedTargetDigest = proposal.targetDigest,
                    expectedGrantEpoch = source.grantEpoch,
                )
            ) {
                is WritebackResult.Applied -> {
                    recordArtifactReceipt(
                        WorkspaceArtifactReceipt(
                            receiptId = "rcpt_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                            chatId = run.chatId,
                            runId = run.runId,
                            callId = callId,
                            rootKey = matchedEntry.rootId,
                            rootAlias = matchedRoot.name,
                            environmentKey = matchedEntry.binding.environment,
                            relativePath = relativeForGrant,
                            fileName = proposal.targetFile.name,
                            action = if (isCreate) WorkspaceArtifactAction.CREATED else WorkspaceArtifactAction.UPDATED,
                            digest = writeback.verifiedDigest,
                            sizeBytes = proposal.targetBytes.size.toLong(),
                            timestampMillis = System.currentTimeMillis(),
                            proposalId = proposal.proposalId,
                            fileGeneration = proposal.targetFile.lastModified(),
                            isCreate = isCreate,
                            verifiedReadback = true,
                        ),
                    )
                    CodexDynamicTools.result(
                        true,
                        JSONObject()
                            .put("written", true)
                            .put("operation", if (isCreate) "create" else "overwrite")
                            .put("rootId", matchedEntry.rootId)
                            .put("relativePath", relativeForGrant)
                            .put("path", displayPath)
                            .put("absolutePath", proposal.targetFile.canonicalPath)
                            .put("sizeBytes", proposal.targetBytes.size)
                            .put("sha256", writeback.verifiedDigest)
                            .put("lineEnding", resultLineEnding)
                            .put("lineEndingPolicy", lineEndingPolicy.wireValue)
                            .put("hasUtf8Bom", targetHasBom)
                            .put("proposalId", proposal.proposalId)
                            .put("addedLines", proposal.addedLines)
                            .put("removedLines", proposal.removedLines)
                            .put("undoAvailable", true)
                            .apply { extraReceiptFields.forEach { (k, v) -> if (v != null) put(k, v) } }
                            .toString(),
                    )
                }

                is WritebackResult.AlreadyApplied -> {
                    val isNoChange = !isCreate && proposal.baseDigest == proposal.targetDigest
                    CodexDynamicTools.result(
                        true,
                        JSONObject()
                            .put("written", !isNoChange)
                            .apply {
                                if (isNoChange) put("noOp", true) else put("alreadyApplied", true)
                            }
                            .put("rootId", matchedEntry.rootId)
                            .put("relativePath", relativeForGrant)
                            .put("path", displayPath)
                            .put("absolutePath", proposal.targetFile.canonicalPath)
                            .put("sizeBytes", proposal.targetBytes.size)
                            .put("sha256", proposal.targetDigest)
                            .put("lineEnding", resultLineEnding)
                            .put("lineEndingPolicy", lineEndingPolicy.wireValue)
                            .put("hasUtf8Bom", targetHasBom)
                            .put("proposalId", proposal.proposalId)
                            .put("undoAvailable", proposal.baseDigest != proposal.targetDigest)
                            .apply { extraReceiptFields.forEach { (k, v) -> if (v != null) put(k, v) } }
                            .toString(),
                    )
                }

                is WritebackResult.Conflict -> CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "FILE_CONFLICT")
                        .put("reason", writeback.reason)
                        .put("path", relPath)
                        .put("proposalId", proposal.proposalId)
                        .put("retryable", false)
                        .toString(),
                )

                is WritebackResult.Rejected -> CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "WRITE_REJECTED")
                        .put("reason", writeback.reason)
                        .put("path", relPath)
                        .put("proposalId", proposal.proposalId)
                        .put("retryable", false)
                        .toString(),
                )

                is WritebackResult.Uncertain -> CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "WRITE_RESULT_UNCERTAIN")
                        .put("reason", writeback.reason)
                        .put("path", relPath)
                        .put("proposalId", proposal.proposalId)
                        .put("retryable", false)
                        .toString(),
                )
            }
        }
    }

    private suspend fun handleFsWriteBegin(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("write_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rootIdArg = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val rawPath = args.optString("path").trim()
        val target = resolveTargetFile(rawPath, roots, rootIdArg)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")
        val mode = args.optString("mode").trim().ifBlank { "create_or_overwrite" }
        val explanation = args.optString("explanation").ifBlank { "Codex 分段写入文件" }
        val expectedBaseArg = args.optString("expectedBaseDigest").trim().takeIf { it.isNotEmpty() }
        val requestedEolPolicy = LineEndingPolicy.fromWireOrDefault(
            args.optString("lineEnding").trim().takeIf { it.isNotEmpty() },
            LineEndingPolicy.AS_INPUT,
        )
        val requestedBomPolicy = BomPolicy.fromWireOrDefault(
            args.optString("utf8Bom").trim().takeIf { it.isNotEmpty() },
            BomPolicy.AS_INPUT,
        )

        val existsOnDisk = java.nio.file.Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        if (mode == "create" && existsOnDisk) {
            return CodexDynamicTools.result(
                false,
                JSONObject().put("code", "FILE_CONFLICT").put("reason", "FILE_ALREADY_EXISTS").put("retryable", false).toString(),
            )
        }
        if (mode == "overwrite" && !existsOnDisk) {
            return CodexDynamicTools.result(
                false,
                JSONObject().put("code", "FILE_NOT_FOUND").put("reason", "TARGET_DOES_NOT_EXIST").put("retryable", false).toString(),
            )
        }
        val frozenBaseDigest: String
        if (existsOnDisk) {
            if (!target.isFile) return CodexDynamicTools.result(false, "TARGET_NOT_REGULAR_FILE")
            if (target.length() > MAX_READ_FILE_BYTES) {
                return CodexDynamicTools.result(
                    false,
                    JSONObject().put("code", "FILE_TOO_LARGE").put("sizeBytes", target.length()).put("maxBytes", MAX_READ_FILE_BYTES).toString(),
                )
            }
            val baseBytes = withContext(Dispatchers.IO) {
                runCatching { WorkspaceGrantStore.readRegular(target.canonicalFile) }.getOrNull()
            } ?: return CodexDynamicTools.result(false, "FILE_READ_FAILED")
            if (WorkspaceGrantStore.looksBinary(baseBytes)) {
                return CodexDynamicTools.result(false, "BINARY_FILE_BLOCKED")
            }
            frozenBaseDigest = WorkspaceGrantStore.sha256Hex(baseBytes)
            if (expectedBaseArg != null && expectedBaseArg != frozenBaseDigest) {
                return CodexDynamicTools.result(
                    false,
                    JSONObject().put("code", "FILE_CONFLICT").put("reason", "BASELINE_DIGEST_MISMATCH").put("retryable", false).toString(),
                )
            }
        } else {
            frozenBaseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST
        }

        val (entryRootId, entryRel, entryDisplay) = describeRelativePath(target, roots)
        val matchedRoot = roots.first { it.rootId == entryRootId }
        return when (
            val begun = withContext(Dispatchers.IO) {
                stagedWrites.begin(
                    chatId = run.chatId,
                    runId = run.runId,
                    rootId = entryRootId,
                    rootDirectory = matchedRoot.hostDir,
                    relativePath = entryRel,
                    targetFile = target,
                    mode = mode,
                    isCreate = !existsOnDisk,
                    frozenBaseDigest = frozenBaseDigest,
                    explanation = explanation,
                    grantEpoch = source.grantEpoch,
                    workspaceRevision = run.plan.policyRevision,
                    lineEndingPolicy = requestedEolPolicy,
                    bomPolicy = requestedBomPolicy,
                )
            }
        ) {
            is StagedBeginResult.Created -> CodexDynamicTools.result(
                true,
                JSONObject()
                    .put("writeId", begun.draft.writeId)
                    .put("rootId", entryRootId)
                    .put("relativePath", entryRel)
                    .put("path", entryDisplay)
                    .put("operation", if (begun.draft.isCreate) "create" else "overwrite")
                    .put("lineEndingPolicy", begun.draft.lineEndingPolicy.wireValue)
                    .put("bomPolicy", begun.draft.bomPolicy.wireValue)
                    .put("nextSeq", 0)
                    .put("maxFileBytes", StagedWorkspaceWriteStore.MAX_FILE_BYTES)
                    .put("maxChunkUtf16", StagedWorkspaceWriteStore.MAX_CHUNK_UTF16)
                    .put("maxChunkBytes", StagedWorkspaceWriteStore.MAX_CHUNK_UTF8_BYTES)
                    .put("reservedCommitCalls", StagedWorkspaceWriteStore.RESERVED_COMMIT_CALLS)
                    .put("expiresAtMillis", begun.draft.expiresAtMillis)
                    .toString(),
            )
            is StagedBeginResult.Rejected -> CodexDynamicTools.result(
                false,
                JSONObject().put("code", begun.code).put("message", begun.message).put("retryable", false).toString(),
            )
        }
    }

    private suspend fun handleFsWriteChunk(run: AdmittedRun, args: JSONObject): JSONObject {
        val writeId = args.optString("writeId").trim()
        val seq = args.optInt("seq", -1)
        val content = args.optString("content")
        return when (
            val res = withContext(Dispatchers.IO) {
                stagedWrites.appendChunk(writeId, run.chatId, run.runId, seq, content)
            }
        ) {
            is StagedChunkResult.Accepted -> CodexDynamicTools.result(
                true,
                JSONObject()
                    .put("writeId", res.writeId)
                    .put("acceptedSeq", res.acceptedSeq)
                    .put("nextSeq", res.nextSeq)
                    .put("totalBytes", res.totalBytes)
                    .put("remainingBytes", res.remainingBytes)
                    .put("chunkSha256", res.chunkSha256)
                    .put("replayed", res.replayed)
                    .toString(),
            )
            is StagedChunkResult.Rejected -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", res.code)
                    .put("message", res.message)
                    .apply {
                        res.expectedSeq?.let { put("expectedSeq", it) }
                        res.maxChunkUtf16?.let { put("maxChunkUtf16", it) }
                        res.maxChunkBytes?.let { put("maxChunkBytes", it) }
                        res.maxFileBytes?.let { put("maxFileBytes", it) }
                    }
                    .put("retryable", res.code in setOf("CHUNK_OUT_OF_ORDER", "CHUNK_UTF16_EXCEEDED", "CHUNK_BYTES_EXCEEDED"))
                    .toString(),
            )
        }
    }

    private suspend fun handleFsWriteStatus(run: AdmittedRun, args: JSONObject): JSONObject {
        val writeId = args.optString("writeId").trim()
        val statusObj = withContext(Dispatchers.IO) {
            stagedWrites.status(writeId, run.chatId, run.runId)
        } ?: return CodexDynamicTools.result(
            false,
            JSONObject().put("code", "STAGED_WRITE_NOT_FOUND").put("retryable", false).toString(),
        )
        return CodexDynamicTools.result(true, statusObj.toString())
    }

    private suspend fun handleFsWriteCommit(run: AdmittedRun, source: HostAuthContext, callId: String, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("write_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val writeId = args.optString("writeId").trim()
        val expectedChunks = args.optInt("expectedChunks", -1)
        val expectedTotalBytes = args.optLong("expectedTotalBytes", -1L)
        return when (
            val frozen = withContext(Dispatchers.IO) {
                stagedWrites.freezeForCommit(writeId, run.chatId, run.runId, expectedChunks, expectedTotalBytes)
            }
        ) {
            is StagedCommitFreezeResult.AlreadyCommitted -> CodexDynamicTools.result(true, frozen.receiptJson)
            is StagedCommitFreezeResult.Rejected -> CodexDynamicTools.result(
                false,
                JSONObject().put("code", frozen.code).put("message", frozen.message).put("retryable", false).toString(),
            )
            is StagedCommitFreezeResult.Ready -> {
                val draft = frozen.draft
                var settled = false
                try {
                    val roots = resolveBoundRoots(run.plan)
                    // The digest, BOM and text must describe one snapshot, even on the no-op path.
                    val base = if (draft.isCreate) null else WorkspaceMutationCoordinator.readLocalFileTyped(
                        draft.targetFile, MAX_READ_FILE_BYTES, expectAbsent = false,
                    ) as? FileRead.Text
                    if (!draft.isCreate && base?.digest != draft.frozenBaseDigest) {
                        settled = true
                        stagedWrites.releaseCommitLock(writeId, abortDraft = false)
                        return CodexDynamicTools.result(
                            false,
                            JSONObject()
                                .put("code", "FILE_CONFLICT")
                                .put("reason", if (base == null) "BASE_FILE_UNREADABLE_BEFORE_COMMIT" else "BASELINE_DIGEST_MISMATCH")
                                .put("path", draft.relativePath)
                                .put("retryable", false)
                                .toString(),
                        )
                    }
                    val commitOutcome = commitWorkspaceFileWrite(
                        run = run,
                        source = source,
                        callId = callId,
                        roots = roots,
                        target = draft.targetFile,
                        relPath = draft.relativePath,
                        calledToolName = "kiyori_fs_write_commit",
                        frozenBaseDigest = draft.frozenBaseDigest,
                        original = base?.value.orEmpty(),
                        updated = frozen.fullText,
                        explanation = draft.explanation,
                        isCreate = draft.isCreate,
                        lineEndingPolicy = draft.lineEndingPolicy,
                        bomPolicy = draft.bomPolicy,
                        existingHasBom = base?.hasUtf8Bom == true,
                    )
                    val receiptText = commitOutcome.optJSONArray("contentItems")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        .orEmpty()
                    if (commitOutcome.optBoolean("success", false)) {
                        settled = true
                        stagedWrites.completeCommit(writeId, receiptText)
                    } else {
                        val errCode = runCatching { JSONObject(receiptText).optString("code") }.getOrNull().orEmpty()
                        if (errCode == "WRITE_RESULT_UNCERTAIN") {
                            // Never revert back to STAGING once disk replacement may have occurred.
                            settled = true
                            stagedWrites.markUncertain(writeId, errCode)
                        } else {
                            settled = true
                            stagedWrites.releaseCommitLock(writeId, abortDraft = false)
                        }
                    }
                    commitOutcome
                } finally {
                    if (!settled) {
                        stagedWrites.releaseCommitLock(writeId, abortDraft = false)
                    }
                }
            }
        }
    }

    private suspend fun handleFsWriteAbort(run: AdmittedRun, args: JSONObject): JSONObject {
        val writeId = args.optString("writeId").trim()
        return when (val res = withContext(Dispatchers.IO) { stagedWrites.abort(writeId, run.chatId, run.runId) }) {
            is StagedAbortResult.Discarded -> CodexDynamicTools.result(
                true,
                JSONObject().put("writeId", res.writeId).put("status", "discarded").toString(),
            )
            is StagedAbortResult.AlreadyCommitted -> CodexDynamicTools.result(
                true,
                JSONObject()
                    .put("writeId", res.writeId)
                    .put("status", "alreadyCommitted")
                    .put("receipt", runCatching { JSONObject(res.receiptJson) }.getOrNull() ?: res.receiptJson)
                    .toString(),
            )
            is StagedAbortResult.Rejected -> CodexDynamicTools.result(
                false,
                JSONObject().put("code", res.code).put("message", res.message).put("retryable", false).toString(),
            )
        }
    }

    private suspend fun handleFsDelete(run: AdmittedRun, source: HostAuthContext, callId: String, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("delete_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rootId = args.optString("rootId").trim().takeIf { it.isNotEmpty() }
        val target = resolveTargetFile(args.optString("path").trim(), roots, rootId)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target) || !target.isFile) return CodexDynamicTools.result(false, "FILE_NOT_DELETABLE")
        val canonicalTarget = runCatching { target.canonicalFile }.getOrDefault(target)
        val matchedEntry = roots.firstOrNull { root ->
            canonicalTarget.path == root.hostDir.path ||
                canonicalTarget.path.startsWith(root.hostDir.path + File.separator)
        } ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        val relativeForRoot = canonicalTarget.relativeTo(matchedEntry.hostDir).path.replace('\\', '/')
        val displayPath = if (roots.size > 1) "${matchedEntry.rootId}:$relativeForRoot" else relativeForRoot

        // Freeze pre-approval baseline digest so post-approval deletion never removes a modified file.
        val frozenBytes = withContext(Dispatchers.IO) {
            runCatching { WorkspaceGrantStore.readRegular(canonicalTarget) }.getOrNull()
        } ?: return CodexDynamicTools.result(false, "FILE_UNREADABLE")
        val frozenBaseDigest = WorkspaceGrantStore.sha256Hex(frozenBytes)

        // Deleting files always asks in ASK & AUTO_REVIEW; only FULL_ACCESS auto-runs.
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_fs_delete",
            category = "files_delete",
            title = "删除工作区文件",
            preview = "${args.optString("explanation").ifBlank { "删除文件" }}\n目标: $displayPath",
            targetPath = displayPath,
            autoApproveInAutoReview = false,
        )
        if (!approved) return denied()
        if (!authorized(source.funding)) return denied()

        return when (
            val outcome = WorkspaceMutationCoordinator.deleteVerifiedLocalFile(
                rootDirectory = matchedEntry.hostDir,
                targetFile = canonicalTarget,
                expectedBaseDigest = frozenBaseDigest,
            )
        ) {
            is WorkspaceMutationOutcome.Applied -> {
                // Permanently disable quick undo on earlier applied proposals targeting this deleted file.
                patchProposals.invalidateUndoForDeletedTarget(run.chatId, canonicalTarget)
                recordArtifactReceipt(
                    WorkspaceArtifactReceipt(
                        receiptId = "rcpt_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                        chatId = run.chatId,
                        runId = run.runId,
                        callId = callId,
                        rootKey = matchedEntry.rootId,
                        rootAlias = matchedEntry.hostDir.name,
                        environmentKey = matchedEntry.binding.environment,
                        relativePath = relativeForRoot,
                        fileName = canonicalTarget.name,
                        action = WorkspaceArtifactAction.DELETED,
                        digest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
                        sizeBytes = 0L,
                        timestampMillis = System.currentTimeMillis(),
                        fileGeneration = outcome.fileGeneration,
                        isCreate = false,
                        verifiedReadback = true,
                    ),
                )
                CodexDynamicTools.result(
                    true,
                    JSONObject()
                        .put("deleted", true)
                        .put("rootId", matchedEntry.rootId)
                        .put("relativePath", relativeForRoot)
                        .put("path", displayPath)
                        .toString(),
                )
            }
            is WorkspaceMutationOutcome.Conflict -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "FILE_CONFLICT")
                    .put("reason", outcome.reasonCode)
                    .put("path", displayPath)
                    .put("retryable", false)
                    .toString(),
            )
            is WorkspaceMutationOutcome.Rejected -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "DELETE_REJECTED")
                    .put("reason", outcome.reasonCode)
                    .put("path", displayPath)
                    .put("retryable", false)
                    .toString(),
            )
            is WorkspaceMutationOutcome.Uncertain -> CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "DELETE_RESULT_UNCERTAIN")
                    .put("reason", outcome.reasonCode)
                    .put("path", displayPath)
                    .put("retryable", false)
                    .toString(),
            )
        }
    }

    // endregion

    // region Terminal, Web, Memory, Plan, Image, Extensions

    private suspend fun handleTerminalExec(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("execute_in_terminal_session")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val command = args.optString("command").trim()
        val timeoutMs = args.optInt("timeoutMs", DEFAULT_TERMINAL_TIMEOUT_MS).coerceIn(1_000, MAX_TERMINAL_TIMEOUT_MS)
        val roots = resolveBoundRoots(run.plan)
        val primaryRoot = roots.firstOrNull()
        val isSafeReadOnlyCmd = isBenignReadOnlyCommand(command)
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_terminal_exec",
            category = "terminal",
            title = "在 Kiyori Ubuntu 终端执行命令",
            preview = "$ $command",
            autoApproveInAutoReview = isSafeReadOnlyCmd,
        )
        if (!approved) return denied()

        val session = args.optString("sessionName").trim()
        return terminalCommands.run(run.chatId, run.plan.bindingId.value, session) {
            currentCoroutineContext().ensureActive()
            if (!authorized(source.funding) || !accepts(run.plan, "kiyori_terminal_exec") ||
                isExplicitlyForbidden("kiyori_terminal_exec") || isExplicitlyForbidden("execute_in_terminal_session")
            ) return@run denied()
            executeTerminalCommand(run, command, timeoutMs, primaryRoot, session)
        }
    }

    private suspend fun executeTerminalCommand(
        run: AdmittedRun, command: String, timeoutMs: Int, primaryRoot: ResolvedRoot?, session: String,
    ): JSONObject {
        val primaryTerminalDir = primaryRoot?.binding?.terminalPath
        return withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
            val broker = terminalSessionBroker
            val sessionId: String
            var acquiredPartKey: TerminalSessionPartitionKey? = null
            if (broker != null && primaryRoot != null && !primaryTerminalDir.isNullOrBlank()) {
                val partKey = TerminalSessionPartitionKey(
                    chatId = run.chatId,
                    bindingId = run.plan.bindingId.value,
                    environmentInstanceKey = primaryRoot.binding.environment,
                    rootKey = primaryRoot.rootId,
                    mountRevision = 1L,
                    subjectRef = "engine:${run.plan.engine.value}",
                    permissionEpoch = run.plan.revision,
                    sessionName = session,
                )
                val outcome = broker.acquireSession(
                    key = partKey,
                    approvedRootPath = primaryTerminalDir,
                    isReadOnlyOrLowTrust = run.plan.permissionPreset == CodexPermissionPreset.READ_ONLY,
                    hasProvenFilesystemSandbox = false,
                )
                when (outcome) {
                    is TerminalSessionOutcome.Failed -> {
                        return@withContext CodexDynamicTools.result(
                            false,
                            JSONObject()
                                .put("code", outcome.code.name)
                                .put("message", outcome.safeMessage)
                                .apply { outcome.fallbackHint?.let { put("fallbackHint", it) } }
                                .put("retryable", outcome.code == TerminalBrokerErrorCode.SESSION_CONTAMINATED)
                                .toString(),
                        )
                    }
                    is TerminalSessionOutcome.Ready -> {
                        sessionId = outcome.handle.backendHandleId
                        acquiredPartKey = partKey
                    }
                }
            } else {
                // Full non-truncated hash suffix avoids cross-chat prefix collisions (F07)
                val digestSuffix = runCatching {
                    java.security.MessageDigest.getInstance("SHA-256")
                        .digest("${run.chatId}|${run.plan.bindingId.value}".toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }.take(12)
                }.getOrDefault("main")
                val chatScopedDefault = "kiyori_$digestSuffix"
                val sessionName = if (session.isBlank()) chatScopedDefault else chatScopedDefault + "_" + sha256Short(session)
                val createParams = buildList {
                    add(ToolParameter("session_name", sessionName))
                    if (!primaryTerminalDir.isNullOrBlank()) {
                        add(ToolParameter("working_directory", primaryTerminalDir))
                    }
                }
                val createRes = toolHandler.executeTool(
                    AITool(
                        name = "create_terminal_session",
                        parameters = createParams,
                    ),
                )
                if (!createRes.success) {
                    // F07: NEVER blindly execute commands when session creation failed!
                    return@withContext CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "TERMINAL_SESSION_CREATE_FAILED")
                            .put("message", createRes.error ?: createRes.result.toString().ifBlank { "无法创建终端会话" })
                            .put("retryable", true)
                            .toString(),
                    )
                }
                sessionId = extractSessionId(createRes.result.toString())
                    ?: return@withContext CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "TERMINAL_SESSION_ID_MISSING")
                            .put("message", "终端未返回有效会话句柄，已中止执行。")
                            .put("retryable", true)
                            .toString(),
                    )
            }
            val execStartedMs = System.currentTimeMillis()
            val execRes = toolHandler.executeTool(
                AITool(
                    name = "execute_in_terminal_session",
                    parameters = listOf(
                        ToolParameter("session_id", sessionId),
                        ToolParameter("command", command),
                        ToolParameter("timeout_ms", timeoutMs.toString()),
                    ),
                ),
            )
            val durationMs = (System.currentTimeMillis() - execStartedMs).coerceAtLeast(0L)
            val termData = execRes.result as? com.ai.assistance.operit.core.tools.TerminalCommandResultData
            if (termData != null && (termData.timedOut || !termData.sessionHealthy)) {
                if (broker != null && acquiredPartKey != null) {
                    runCatching { broker.markContaminated(acquiredPartKey) }
                }
            }
            val resultStr = execRes.result.toString().trim()
            val errorStr = execRes.error?.trim().orEmpty()
            var output = when {
                execRes.success -> resultStr
                errorStr.isNotEmpty() && resultStr.isNotEmpty() && resultStr != errorStr -> "$errorStr\n$resultStr"
                errorStr.isNotEmpty() -> errorStr
                else -> resultStr.ifEmpty { "Command execution failed (session=$sessionId, durationMs=$durationMs)" }
            }
            if (termData?.timedOut == true) {
                output = "$output\n[KIYORI_TERMINAL_TIMEOUT] 命令在 ${timeoutMs}ms 后超时（实际耗时 ${durationMs}ms，sessionHealthy=${termData.sessionHealthy}）。重试前请先核对已有副作用，必要时调大 timeoutMs（上限 ${MAX_TERMINAL_TIMEOUT_MS}ms）。"
            } else if (!execRes.success) {
                output = "$output\n[Duration: ${durationMs}ms]"
            }
            // F07: Explicit guidance when `rg` is missing in Ubuntu environment (never auto-apt!)
            val invokedRg = Regex("""(^|[;&|\s])rg(\s|$)""").containsMatchIn(command)
            if (invokedRg && !execRes.success && reportsMissingRipgrep(output)) {
                output = "$output\n[KIYORI_ENV_HINT] 当前终端环境未安装 ripgrep (rg)。请改用宿主受控工具 kiyori_fs_search 或标准 grep，如需 rg，请前往终端环境管理 → 常用工具 → ripgrep，禁止自动执行 apt 安装。"
            }
            CodexDynamicTools.result(execRes.success, output)
        }
    }

    suspend fun diagnoseSearchProviders(): List<HostProviderDiagnostic> = withContext(Dispatchers.IO) {
        ensureDefaultToolsRegistered()
        val pm = runCatching { toolHandler.getOrCreatePackageManager() }.getOrNull()
        val available = runCatching { pm?.getAvailablePackages(false).orEmpty() }.getOrDefault(emptyMap())
        val fallbackKnown = linkedMapOf(
            "tavily_search" to ("tavily_search:search" to "Tavily 研究搜索"),
            "zhipu_search" to ("zhipu_search:search" to "智谱联网搜索"),
            "serpapi_search" to ("serpapi_search:search" to "SerpApi 聚合搜索"),
            "brave_search" to ("brave_search:web_search" to "Brave 搜索"),
            "duckduckgo_search" to ("duckduckgo_search:search" to "DuckDuckGo 搜索"),
            "various_search" to ("various_search:search_web" to "多引擎聚合搜索（various_search）"),
            "openai_web_search" to ("openai_web_search:openai_search" to "OpenAI 搜索扩展"),
            "deepseek_web_search" to ("deepseek_web_search:deepseek_search" to "DeepSeek 搜索扩展"),
        )
        val discovered = linkedMapOf<String, Pair<String, String>>()
        for ((pkgName, pkg) in available.entries.sortedBy { it.key.lowercase() }) {
            if (pm?.isToolPkgContainer(pkgName) == true) continue
            val isSearchPkg = pkg.category.equals("Search", ignoreCase = true) ||
                pkgName.endsWith("_search", ignoreCase = true) ||
                pkgName.equals("deepsearching", ignoreCase = true) ||
                pkgName in fallbackKnown
            if (!isSearchPkg || pkg.tools.isEmpty()) continue
            val primaryTool = pkg.tools.firstOrNull { it.name in setOf("search", "search_web", "openai_search", "deepseek_search", "web_search") }
                ?: pkg.tools.firstOrNull { it.name.contains("search", ignoreCase = true) }
                ?: pkg.tools.first()
            val display = runCatching { pkg.displayName.resolve(appContext).trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: fallbackKnown[pkgName]?.second
                ?: pkgName
            discovered[pkgName] = "$pkgName:${primaryTool.name}" to display
        }
        // Keep well-known defaults visible for diagnostics even if not yet scanned.
        for ((pkgName, pair) in fallbackKnown) {
            discovered.putIfAbsent(pkgName, pair)
        }
        discovered.entries
            .map { (pkg, pair) -> diagnosePackageTool(pkg, pair.first, pair.second) }
            .sortedWith(
                compareByDescending<HostProviderDiagnostic> { it.callable }
                    .thenByDescending { it.userEnabled }
                    .thenBy { it.providerId.lowercase() },
            )
    }

    suspend fun diagnoseImageProviders(): List<HostProviderDiagnostic> = withContext(Dispatchers.IO) {
        ensureDefaultToolsRegistered()
        val pm = runCatching { toolHandler.getOrCreatePackageManager() }.getOrNull()
        val available = runCatching { pm?.getAvailablePackages(false).orEmpty() }.getOrDefault(emptyMap())
        val drawPackages = available.entries
            .filter { (_, pkg) ->
                pkg.tools.any { it.name == "draw_image" }
            }
            .sortedBy { it.key }
        drawPackages.map { (pkgName, pkg) ->
            val toolName = "$pkgName:draw_image"
            val title = runCatching { pkg.description.resolve(appContext).takeIf { it.isNotBlank() } }.getOrNull()
                ?.let { "$pkgName · ${it.take(28)}" } ?: pkgName
            diagnosePackageTool(pkgName, toolName, title)
        }
    }

    suspend fun diagnosePackageTool(
        packageName: String,
        toolName: String,
        displayName: String = packageName,
    ): HostProviderDiagnostic = withContext(Dispatchers.IO) {
        ensureDefaultToolsRegistered()
        val pm = runCatching { toolHandler.getOrCreatePackageManager() }.getOrNull()
        val available = runCatching { pm?.getAvailablePackages(false).orEmpty() }.getOrDefault(emptyMap())
        val runtime = pm?.resolveToolPkgSubpackageRuntimeInternal(packageName)
        val resolvedPackage = runtime?.packageName ?: packageName
        val container = runtime?.containerPackageName ?: packageName
        val resolvedTool = "$resolvedPackage:${toolName.substringAfter(':')}"
        val pkg = available[resolvedPackage]
        val packaged = pkg != null
        val enabled = runCatching { pm?.isPackageEnabled(resolvedPackage) == true }.getOrDefault(false)
        val missingEnv = if (pkg != null) {
            pkg.env.filter { it.required }.mapNotNull { envVar ->
                val name = envVar.name.trim()
                if (name.isEmpty()) return@mapNotNull null
                val raw = runCatching {
                    when (envVar.scope) {
                        com.ai.assistance.operit.core.tools.EnvVarScope.GLOBAL -> envPreferences.getEnv(name)
                        else -> toolPkgEnvRepo.getValue(containerPackageName = container, variableName = name)
                    }
                }.getOrNull()
                if (raw.isNullOrBlank()) name else null
            }
        } else {
            emptyList()
        }
        val envOk = missingEnv.isEmpty()
        val forbidden = listOf(toolName, resolvedTool, packageName, resolvedPackage, container).distinct().any { isExplicitlyForbidden(it) }
        // Read-only metadata diagnosis: never activate disabled or misconfigured packages during discovery.
        val callable = packaged && enabled && envOk && !forbidden &&
            pkg?.tools?.any { it.name == toolName.substringAfter(':') } == true
        val (code, message) = when {
            !packaged -> "PACKAGE_NOT_INSTALLED" to "未安装扩展包 $packageName"
            !enabled -> "PACKAGE_DISABLED" to "扩展包 $packageName 尚未启用"
            !envOk -> "PACKAGE_ENV_MISSING" to "缺少必要配置：${missingEnv.joinToString(", ")}"
            forbidden -> "TOOL_FORBIDDEN_BY_POLICY" to "工具 $toolName 已被权限策略禁用"
            !callable -> "TOOL_NOT_CALLABLE" to "工具 $toolName 当前不可调用"
            else -> "AVAILABLE" to "已就绪"
        }
        HostProviderDiagnostic(
            providerId = packageName,
            toolName = resolvedTool,
            displayName = displayName,
            packagedInAssets = packaged,
            userEnabled = enabled,
            envConfigured = envOk,
            missingEnvVars = missingEnv,
            forbiddenByPolicy = forbidden,
            callable = callable,
            diagnosticCode = code,
            diagnosticMessage = message,
        )
    }

    private suspend fun handleWebSearch(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        val query = args.optString("query").trim()
        val selectedProviderId = run.plan.webSearchProviderId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return CodexDynamicTools.result(
                false,
                "KIYORI_WEB_SEARCH_NOT_CONFIGURED: 未在「扩展 → 插件 → Codex引擎连接」中指定 Kiyori 搜索提供方（本次未发起网络请求）。",
            )
        val diag = diagnoseSearchProviders().firstOrNull {
            it.providerId == selectedProviderId || it.toolName == selectedProviderId
        } ?: diagnosePackageTool(selectedProviderId.substringBefore(':'), selectedProviderId)
        if (!diag.callable) {
            return CodexDynamicTools.result(
                false,
                "KIYORI_WEB_SEARCH_UNAVAILABLE [${diag.diagnosticCode}]: ${diag.diagnosticMessage}（本次未发起网络请求）",
            )
        }
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_web_search",
            category = "web_search",
            title = "使用 Kiyori 联网搜索（${diag.displayName}）",
            preview = "关键词：$query\n提供方：${diag.toolName}",
            autoApproveInAutoReview = true,
            autoApproveInAsk = false,
        )
        if (!approved) return denied()

        return withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
            if (isExplicitlyForbidden(diag.toolName)) {
                return@withContext CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
            }
            if (toolHandler.getToolExecutorOrActivate(diag.toolName) == null) {
                return@withContext CodexDynamicTools.result(
                    false,
                    "KIYORI_WEB_SEARCH_UNAVAILABLE [ACTIVATION_FAILED]: 无法激活 ${diag.toolName}（请检查扩展状态与环境变量）",
                )
            }
            val params = when (diag.providerId.lowercase()) {
                "various_search" -> listOf(ToolParameter("query", query), ToolParameter("includeLinks", "true"))
                "zhipu_search" -> listOf(ToolParameter("search_query", query))
                "brave_search" -> listOf(ToolParameter("q", query))
                "serpapi_search" -> listOf(
                    ToolParameter("engine", "google"),
                    ToolParameter("params", JSONObject().put("q", query).toString()),
                )
                else -> listOf(ToolParameter("query", query))
            }
            val res = toolHandler.executeTool(AITool(name = diag.toolName, parameters = params))
            val text = if (res.success) res.result.toString() else (res.error ?: res.result.toString())
            CodexDynamicTools.result(res.success, text)
        }
    }

    private suspend fun handleVisitWeb(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("visit_web")) return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        val url = args.optString("url").trim()
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return CodexDynamicTools.result(false, "INVALID_URL")
        }
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_visit_web",
            category = "web_open",
            title = "读取指定网页（经 Kiyori 共享浏览器）",
            preview = "目标 URL：$url\n仅读取此页面，不开启关键词搜索外发",
            autoApproveInAutoReview = true,
            autoApproveInAsk = true,
        )
        if (!approved) return denied()

        return withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
            val res = toolHandler.executeTool(
                AITool(name = "visit_web", parameters = listOf(ToolParameter("url", url))),
            )
            val text = if (res.success) res.result.toString() else (res.error ?: res.result.toString())
            CodexDynamicTools.result(res.success, text)
        }
    }

    private suspend fun handleMemorySearch(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        val query = args.optString("query").trim()
        val profile = preferencesManager.activeMemorySpaceIdFlow.first()
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_memory",
            category = "memory",
            title = "检索 Kiyori 记忆库",
            preview = query,
            autoApproveInAutoReview = true,
        )
        if (!approved) return denied()
        if (preferencesManager.activeMemorySpaceIdFlow.first() != profile) return denied()

        return withContext(Dispatchers.IO) {
            val repo = MemoryRepository(appContext, profile)
            val exactResult = runCatching { repo.findMemoriesByTitle(query) }
            val semanticResult = runCatching { repo.runSearchMemoriesWithDebug(query = query) }
            if (exactResult.isFailure && semanticResult.isFailure) {
                val err = exactResult.exceptionOrNull() ?: semanticResult.exceptionOrNull()
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "MEMORY_SEARCH_FAILED")
                        .put("spaceId", profile)
                        .put("message", err?.javaClass?.simpleName ?: "UNKNOWN_ERROR")
                        .put("retryable", true)
                        .toString(),
                )
            }
            val exact = exactResult.getOrDefault(emptyList())
                .filter { MemoryCognitivePolicy.isAiEnabled(it) && it.contentType == "text/plain" }
                .take(5)
            val exactIds = exact.map { it.uuid }.toSet()
            val searchComputation = semanticResult.getOrNull()
            val candidateById = searchComputation?.debug?.candidates?.associateBy { it.memoryId }.orEmpty()
            val semantic = searchComputation?.memories.orEmpty()
                .filter { it.uuid !in exactIds && MemoryCognitivePolicy.isAiEnabled(it) && it.contentType == "text/plain" }
                .take(5)
            val exactArr = JSONArray()
            exact.forEach { m ->
                exactArr.put(
                    JSONObject()
                        .put("matchKind", "exact_title")
                        .put("title", m.title)
                        .put("content", m.content.take(2000)),
                )
            }
            val semanticArr = JSONArray()
            semantic.forEach { m ->
                val cand = candidateById[m.id]
                semanticArr.put(
                    JSONObject()
                        .put("matchKind", "semantic")
                        .put("title", m.title)
                        .put("content", m.content.take(2000))
                        .apply {
                            if (cand != null) {
                                put("score", kotlin.math.round(cand.totalScore * 1000.0) / 1000.0)
                                put("keywordScore", kotlin.math.round(cand.keywordScore * 1000.0) / 1000.0)
                                put("semanticScore", kotlin.math.round(cand.semanticScore * 1000.0) / 1000.0)
                                put("isPinned", cand.isPinned)
                            }
                        },
                )
            }
            CodexDynamicTools.result(
                true,
                JSONObject()
                    .put("spaceId", profile)
                    .put("exactMatches", exactArr)
                    .put("semanticMatches", semanticArr)
                    .put("exactCount", exactArr.length())
                    .put("semanticCount", semanticArr.length())
                    .apply {
                        searchComputation?.debug?.let { dbg ->
                            put("relevanceThreshold", dbg.relevanceThreshold)
                            put("passedThresholdCount", dbg.passedThresholdCount)
                        }
                    }
                    .toString(),
            )
        }
    }

    private suspend fun handleMemorySave(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        val title = args.optString("title").trim()
        val content = args.optString("content").trim()
        val profile = preferencesManager.activeMemorySpaceIdFlow.first()
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_memory_save",
            category = "memory_write",
            title = "写入 Kiyori 记忆库",
            preview = "$title\n\n${content.take(300)}",
            autoApproveInAutoReview = true,
        )
        if (!approved) return denied()
        if (preferencesManager.activeMemorySpaceIdFlow.first() != profile) return denied()

        return withContext(Dispatchers.IO) {
            val created = runCatching {
                MemoryRepository(appContext, profile).createMemory(
                    title = title,
                    content = content,
                    contentType = "text/plain",
                )
            }.getOrElse { err ->
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "MEMORY_SAVE_FAILED")
                        .put("spaceId", profile)
                        .put("message", err.javaClass.simpleName)
                        .put("retryable", false)
                        .toString(),
                )
            }
            if (created == null) {
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "MEMORY_SAVE_FAILED")
                        .put("spaceId", profile)
                        .put("message", "MEMORY_NOT_PERSISTED")
                        .put("retryable", false)
                        .toString(),
                )
            }
            CodexDynamicTools.result(
                true,
                JSONObject()
                    .put("saved", true)
                    .put("spaceId", profile)
                    .put("memoryId", created.uuid)
                    .put("title", created.title)
                    .toString(),
            )
        }
    }

    private suspend fun handlePlanUpdate(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val hasGoal = args.has("goal") && !args.isNull("goal")
        val hasTasks = args.has("tasksJson") && !args.isNull("tasksJson")
        val rawGoal = if (hasGoal) args.optString("goal").trim() else null
        val rawTasksJson = if (hasTasks) args.optString("tasksJson").trim() else null
        if ((rawGoal == null || rawGoal.isEmpty()) && (rawTasksJson == null || rawTasksJson.isEmpty())) {
            return@withContext CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "INVALID_ARGUMENT")
                    .put("field", "goal/tasksJson")
                    .put("reason", "EMPTY_PLAN_UPDATE")
                    .put("retryable", true)
                    .toString(),
            )
        }
        val taskMutation: PlanTaskMutation = if (!rawTasksJson.isNullOrEmpty()) {
            val arr = runCatching { JSONArray(rawTasksJson) }.getOrElse {
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "INVALID_ARGUMENT")
                        .put("field", "tasksJson")
                        .put("reason", "INVALID_JSON_ARRAY")
                        .put("retryable", true)
                        .toString(),
                )
            }
            if (arr.length() == 0) {
                PlanTaskMutation.Clear
            } else {
                val drafts = mutableListOf<ChatTaskDraft>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: return@withContext CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "INVALID_ARGUMENT")
                            .put("field", "tasksJson[$i]")
                            .put("reason", "EXPECTED_TASK_OBJECT")
                            .put("retryable", true)
                            .toString(),
                    )
                    val title = obj.optString("title").ifBlank { obj.optString("step") }.trim()
                    if (title.isEmpty()) {
                        return@withContext CodexDynamicTools.result(
                            false,
                            JSONObject()
                                .put("code", "INVALID_ARGUMENT")
                                .put("field", "tasksJson[$i].title")
                                .put("reason", "EMPTY_TASK_TITLE")
                                .put("retryable", true)
                                .toString(),
                        )
                    }
                    val statusStr = obj.optString("status", "pending").lowercase()
                    val status = when (statusStr) {
                        "completed", "done" -> ChatTaskStatus.DONE
                        "in_progress", "inprogress", "running" -> ChatTaskStatus.IN_PROGRESS
                        "blocked" -> ChatTaskStatus.BLOCKED
                        "cancelled", "canceled", "skipped" -> ChatTaskStatus.SKIPPED
                        "pending", "" -> ChatTaskStatus.PENDING
                        else -> return@withContext CodexDynamicTools.result(
                            false,
                            JSONObject()
                                .put("code", "INVALID_ARGUMENT")
                                .put("field", "tasksJson[$i].status")
                                .put("reason", "INVALID_TASK_STATUS")
                                .put("retryable", true)
                                .toString(),
                        )
                    }
                    drafts += ChatTaskDraft(title = title, status = status)
                }
                PlanTaskMutation.Replace(drafts)
            }
        } else {
            PlanTaskMutation.None
        }

        val snapshot = runCatching {
            workspaceRepo.applyPlanUpdate(
                chatId = run.chatId,
                goalTitle = rawGoal?.takeIf { it.isNotEmpty() },
                taskMutation = taskMutation,
                author = PlanAuthor.AI,
            )
        }.getOrElse { err ->
            return@withContext CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "PLAN_UPDATE_FAILED")
                    .put("reason", err.message?.take(200) ?: err.javaClass.simpleName)
                    .put("retryable", false)
                    .toString(),
            )
        }
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("synced", true)
                .put("goal", snapshot.goal?.title ?: JSONObject.NULL)
                .put("taskCount", snapshot.tasks.size)
                .put("updatedAt", snapshot.goal?.updatedAt ?: snapshot.tasks.maxOfOrNull { it.updatedAt } ?: 0L)
                .toString(),
        )
    }

    private suspend fun handleImageGenerate(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        val prompt = args.optString("prompt").trim()
        val requestedSize = args.optString("size").trim().takeIf { it.isNotEmpty() }
        val requestedRatio = args.optString("aspect_ratio").trim().takeIf { it.isNotEmpty() }
        val requestedQuality = args.optString("quality").trim().takeIf { it.isNotEmpty() }
        val mode = run.plan.imageSourceMode
        when (mode) {
            CodexImageSourceMode.DISABLED ->
                return CodexDynamicTools.result(false, "IMAGE_GENERATION_DISABLED: 当前未启用绘图服务。")
            CodexImageSourceMode.CODEX_OFFICIAL ->
                return CodexDynamicTools.result(
                    false,
                    "CHATGPT_PLAN_NO_NATIVE_IMAGE: 当前 ChatGPT 套餐通道不含原生绘图。请前往「扩展 → 插件 → Codex引擎连接 → 图片生成」明确选择绘图扩展或独立 API。",
                )
            CodexImageSourceMode.LOCAL_NIGHTMARE ->
                return CodexDynamicTools.result(
                    false,
                    "IMAGE_PROVIDER_UNSPECIFIED: 旧绘图配置未指定具体绘图扩展，请前往「扩展 → 插件 → Codex引擎连接 → 图片生成」明确选择提供方。",
                )
            CodexImageSourceMode.OPENAI_API -> {
                val configId = run.plan.imageConfigId?.takeIf { it.isNotBlank() }
                    ?: return CodexDynamicTools.result(false, "IMAGE_API_CONFIGURATION_REQUIRED: 未选择官方 OpenAI 单密钥配置。")
                val config = configs.getModelConfig(configId)?.takeIf { images.accepts(it.credentials()) }
                    ?: return CodexDynamicTools.result(false, "IMAGE_API_CREDENTIALS_INVALID: 所选 OpenAI 生图配置不可用或缺少单密钥。")
                val effectiveSize = CodexImageGeneration.resolveApiSize(requestedSize ?: requestedRatio) ?: "auto（服务端默认）"
                val sizeNote = if (requestedRatio == "16:9" && effectiveSize == "1536x1024") {
                    "实际输出为近似横屏 1536×1024（单张 PNG）"
                } else {
                    "输出尺寸：$effectiveSize（单张 PNG）"
                }
                // Paid API ALWAYS confirms every single invocation; never reuses session approval.
                val approved = requireApprovalIfNeeded(
                    run = run,
                    source = source,
                    toolName = "kiyori_image",
                    category = "image_paid_${UUID.randomUUID()}",
                    title = "使用 OpenAI 独立生图 API（另计费）",
                    preview = "提供方：${config.name} (${CodexImageGeneration.MODEL})\n$sizeNote\n内容：$prompt",
                    billing = config.name,
                    autoApproveInAutoReview = false,
                    alwaysAskEvenFullAccess = true,
                    forcePerCallConfirmation = true,
                )
                if (!approved) return denied()
                if (configs.getModelConfig(config.id) != config) {
                    return CodexDynamicTools.result(false, "IMAGE_API_CONFIG_CHANGED")
                }
                return try {
                    val artifact = withContext(Dispatchers.IO) {
                        images.generateArtifact(
                            chatId = run.chatId,
                            config = config.credentials(),
                            prompt = prompt,
                            size = requestedSize ?: requestedRatio,
                            quality = requestedQuality,
                        )
                    }
                    CodexDynamicTools.result(
                        success = true,
                        text = JSONObject()
                            .put("status", "generated")
                            .put("provider", config.name)
                            .put("width", artifact.width)
                            .put("height", artifact.height)
                            .put("mimeType", artifact.mimeType)
                            .put("bytes", artifact.sizeBytes)
                            .toString(),
                        imagePath = artifact.file.absolutePath,
                        imageWidth = artifact.width,
                        imageHeight = artifact.height,
                        imageMimeType = artifact.mimeType,
                    )
                } catch (timeout: java.net.SocketTimeoutException) {
                    CodexDynamicTools.result(
                        false,
                        "IMAGE_RESULT_UNCERTAIN_TIMEOUT: 请求超时，服务端可能已完成计费；已禁止自动重试，请核对结果后再操作。",
                    )
                } catch (error: Exception) {
                    CodexDynamicTools.result(false, "IMAGE_GENERATION_FAILED: ${error.message ?: error.javaClass.simpleName}")
                }
            }
            CodexImageSourceMode.KIYORI_EXTENSION -> {
                val providerId = run.plan.imageProviderId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return CodexDynamicTools.result(
                        false,
                        "IMAGE_PROVIDER_UNSPECIFIED: 请在「扩展 → 插件 → Codex引擎连接 → 图片生成」明确选择一个已启用的绘图扩展。",
                    )
                val diag = diagnoseImageProviders().firstOrNull {
                    it.providerId == providerId || it.toolName == providerId
                } ?: diagnosePackageTool(providerId.substringBefore(':'), if (':' in providerId) providerId else "$providerId:draw_image")
                if (!diag.callable) {
                    return CodexDynamicTools.result(
                        false,
                        "IMAGE_PROVIDER_UNAVAILABLE [${diag.diagnosticCode}]: ${diag.diagnosticMessage}",
                    )
                }
                val sizeSummary = listOfNotNull(requestedSize, requestedRatio).joinToString(" / ").ifBlank { "默认尺寸" }
                val approved = requireApprovalIfNeeded(
                    run = run,
                    source = source,
                    toolName = "kiyori_image",
                    category = "image_ext_${diag.providerId}",
                    title = "使用绘图扩展 · ${diag.displayName}",
                    preview = "提供方：${diag.toolName}\n尺寸/比例：$sizeSummary（1 张）\n提示词：$prompt",
                    autoApproveInAutoReview = false,
                    alwaysAskEvenFullAccess = false,
                    forcePerCallConfirmation = true,
                )
                if (!approved) return denied()
                val res = withContext(Dispatchers.IO) {
                    ensureDefaultToolsRegistered()
                    if (toolHandler.getToolExecutorOrActivate(diag.toolName) == null) {
                        return@withContext null
                    }
                    val params = buildList {
                        add(ToolParameter("prompt", prompt))
                        requestedSize?.let { add(ToolParameter("size", it)) }
                        requestedRatio?.let { add(ToolParameter("aspect_ratio", it)) }
                    }
                    toolHandler.executeTool(AITool(name = diag.toolName, parameters = params))
                } ?: return CodexDynamicTools.result(false, "IMAGE_EXTENSION_ACTIVATION_FAILED: 无法激活 ${diag.toolName}")
                val rawText = if (res.success) res.result.toString() else (res.error ?: res.result.toString())
                if (!res.success) {
                    return CodexDynamicTools.result(false, "IMAGE_EXTENSION_FAILED: ${rawText.take(500)}")
                }
                // Strict structured/verified image validation: never report success without a readable verified image file.
                val candidateFile = extractVerifiedImageFile(rawText)
                    ?: return CodexDynamicTools.result(
                        false,
                        "IMAGE_OUTPUT_UNVERIFIED: 绘图扩展未返回可读的本地图片文件，无法确认生成成功。",
                    )
                val artifact = withContext(Dispatchers.IO) { images.importVerifiedImage(run.chatId, candidateFile) }
                    ?: return CodexDynamicTools.result(
                        false,
                        "IMAGE_OUTPUT_INVALID: 返回的图片文件校验失败（MIME/尺寸/字节数不可读）。",
                    )
                return CodexDynamicTools.result(
                    success = true,
                    text = JSONObject()
                        .put("status", "generated")
                        .put("provider", diag.providerId)
                        .put("width", artifact.width)
                        .put("height", artifact.height)
                        .put("mimeType", artifact.mimeType)
                        .put("bytes", artifact.sizeBytes)
                        .toString(),
                    imagePath = artifact.file.absolutePath,
                    imageWidth = artifact.width,
                    imageHeight = artifact.height,
                    imageMimeType = artifact.mimeType,
                )
            }
        }
    }

    private val builtinToolPromptIndex: Map<String, com.ai.assistance.operit.data.model.ToolPrompt> by lazy {
        val map = LinkedHashMap<String, com.ai.assistance.operit.data.model.ToolPrompt>()
        runCatching {
            SystemToolPrompts.getAllCategoriesCn().forEach { cat ->
                cat.tools.forEach { t -> map.putIfAbsent(t.name, t) }
            }
            SystemToolPrompts.getAllCategoriesEn().forEach { cat ->
                cat.tools.forEach { t -> map.putIfAbsent(t.name, t) }
            }
        }
        for (fallback in supplementalBuiltinToolPrompts()) {
            map.putIfAbsent(fallback.name, fallback)
        }
        map
    }

    private data class ExtensionCatalogEntry(
        val id: String,
        val category: String,
        val source: String,
        val displayName: String,
        val packageCategory: String,
        val summary: String,
        val callable: Boolean,
        val notCallableReason: String? = null,
        val missingEnvVars: List<String> = emptyList(),
        val packageTool: com.ai.assistance.operit.core.tools.PackageTool? = null,
        val builtinPrompt: com.ai.assistance.operit.data.model.ToolPrompt? = null,
    )

    private fun sanitizeRuntimeToolDescription(raw: String?, fallbackName: String): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return fallbackName
        val cleaned = trimmed
            .replace(Regex("\\s*\\(missing [^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace("「」", "")
            .replace(Regex("[:：]\\s*(->\\s*)?$"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return cleaned.ifEmpty { fallbackName }
    }

    private suspend fun missingRequiredEnvVars(
        pm: com.kiyori.runtime.extensions.toolpkg.PackageManager?,
        packageName: String,
        pkg: com.ai.assistance.operit.core.tools.ToolPackage,
    ): List<String> {
        if (pkg.env.isEmpty()) return emptyList()
        val runtime = pm?.resolveToolPkgSubpackageRuntimeInternal(packageName)
        val container = runtime?.containerPackageName ?: packageName
        return pkg.env.filter { it.required }.mapNotNull { envVar ->
            val envName = envVar.name.trim()
            if (envName.isEmpty()) return@mapNotNull null
            val raw = runCatching {
                when (envVar.scope) {
                    com.ai.assistance.operit.core.tools.EnvVarScope.GLOBAL -> envPreferences.getEnv(envName)
                    else -> toolPkgEnvRepo.getValue(containerPackageName = container, variableName = envName)
                }
            }.getOrNull()
            if (raw.isNullOrBlank()) envName else null
        }
    }

    private suspend fun collectExecutableExtensions(
        run: AdmittedRun,
    ): List<ExtensionCatalogEntry> {
        ensureDefaultToolsRegistered()
        val pm = runCatching { toolHandler.getOrCreatePackageManager() }.getOrNull()
        val isReadOnly = run.plan.permissionPreset == CodexPermissionPreset.READ_ONLY

        // 1. Collect candidate tool descriptors across builtin, enabled scripts, enabled toolpkg, and MCP servers.
        data class RawCandidate(
            val id: String,
            val category: String,
            val source: String,
            val displayName: String,
            val packageCategory: String,
            val summary: String,
            val missingEnvVars: List<String>,
            val packageTool: com.ai.assistance.operit.core.tools.PackageTool?,
            val builtinPrompt: com.ai.assistance.operit.data.model.ToolPrompt?,
        )

        val candidatesById = LinkedHashMap<String, RawCandidate>()

        // 1a. Enabled JS script packages & enabled ToolPkg subpackages (read-only metadata; never auto-activates!)
        if (pm != null) {
            val enabledPkgs = runCatching { pm.getEnabledPackageNames() }.getOrDefault(emptyList())
            for (pkgName in enabledPkgs.sorted()) {
                if (runCatching { pm.isToolPkgContainer(pkgName) }.getOrDefault(false)) continue
                val pkg = runCatching { pm.getEffectivePackageTools(pkgName) ?: pm.getPackageTools(pkgName) }.getOrNull()
                    ?: continue
                val isToolPkg = runCatching { pm.resolveToolPkgSubpackageRuntimeInternal(pkgName) != null }.getOrDefault(false)
                val cat = if (isToolPkg) "toolpkg" else "scripts"
                val displayName = runCatching { pkg.displayName.resolve(appContext).trim() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() } ?: pkgName
                val missingEnv = missingRequiredEnvVars(pm, pkgName, pkg)
                for (tool in pkg.tools) {
                    // S12 / §6.1: Documentation-only advice entries are NEVER registered as executable
                    // tools in PackageManager.registerPackageTools; exclude them during discovery so
                    // models never see a phantom callable tool that fails activation.
                    if (EngineToolCatalog.isDocumentationOnlyAdvice(tool.advice)) continue
                    val fullId = "$pkgName:${tool.name}"
                    val desc = runCatching { tool.description.resolve(appContext).trim() }.getOrNull()
                        ?.takeIf { it.isNotEmpty() } ?: fullId
                    candidatesById[fullId] = RawCandidate(
                        id = fullId,
                        category = cat,
                        source = pkgName,
                        displayName = displayName,
                        packageCategory = pkg.category,
                        summary = desc.take(180),
                        missingEnvVars = missingEnv,
                        packageTool = tool,
                        builtinPrompt = null,
                    )
                }
            }

            // 1b. Configured MCP server packages
            val mcpServers = runCatching { pm.getAvailableServerPackages() }.getOrDefault(emptyMap())
            for ((serverName, serverCfg) in mcpServers.entries.sortedBy { it.key.lowercase() }) {
                val pkg = runCatching { pm.getPackageTools(serverName) }.getOrNull() ?: continue
                for (tool in pkg.tools) {
                    val fullId = "$serverName:${tool.name}"
                    val desc = runCatching { tool.description.resolve(appContext).trim() }.getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?: serverCfg.description.takeIf { it.isNotBlank() }
                        ?: fullId
                    candidatesById[fullId] = RawCandidate(
                        id = fullId,
                        category = "mcp",
                        source = serverName,
                        displayName = serverName,
                        packageCategory = "MCP",
                        summary = desc.take(180),
                        missingEnvVars = emptyList(),
                        packageTool = tool,
                        builtinPrompt = null,
                    )
                }
            }
        }

        // 1c. Registered built-in & already-activated tools
        val registeredNames = toolHandler.getAllToolNames()
        for (name in registeredNames) {
            if (name in candidatesById) continue
            val hasPrefix = ':' in name
            val prefix = if (hasPrefix) name.substringBefore(':') else "kiyori_builtin"
            val cat = when {
                prefix.startsWith("mcp") || name.startsWith("mcp_") -> "mcp"
                hasPrefix && pm?.resolveToolPkgSubpackageRuntimeInternal(prefix) != null -> "toolpkg"
                hasPrefix -> "scripts"
                else -> "builtin"
            }
            val prompt = if (!hasPrefix) builtinToolPromptIndex[name] else null
            val summary = prompt?.description?.trim()?.takeIf { it.isNotEmpty() }
                ?: sanitizeRuntimeToolDescription(runCatching { toolHandler.getToolDescription(name) }.getOrNull(), name)
            candidatesById[name] = RawCandidate(
                id = name,
                category = cat,
                source = prefix,
                displayName = prefix,
                packageCategory = cat,
                summary = summary.take(180),
                missingEnvVars = emptyList(),
                packageTool = null,
                builtinPrompt = prompt,
            )
        }

        // 2. Apply single authoritative EngineToolCatalog visibility & policy filter
        val allCandidateNames = candidatesById.keys.toList()
        val forbidden = allCandidateNames.filter { id ->
            isExplicitlyForbidden(id) || (':' in id && isExplicitlyForbidden(id.substringBefore(':')))
        }.toSet() + run.plan.characterForbiddenTools
        val visibleIds = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = allCandidateNames,
            permissionPreset = run.plan.permissionPreset,
            forbiddenTools = forbidden,
            characterAllowedTools = run.plan.characterAllowedTools,
            enabledGroups = run.plan.enabledTools,
        )

        return visibleIds.mapNotNull { id ->
            val raw = candidatesById[id] ?: return@mapNotNull null
            val callableNow = !isReadOnly && raw.missingEnvVars.isEmpty()
            val reason = when {
                isReadOnly -> "READ_ONLY_MODE"
                raw.missingEnvVars.isNotEmpty() -> "MISSING_REQUIRED_ENV:${raw.missingEnvVars.joinToString(",")}"
                else -> null
            }
            ExtensionCatalogEntry(
                id = raw.id,
                category = raw.category,
                source = raw.source,
                displayName = raw.displayName,
                packageCategory = raw.packageCategory,
                summary = raw.summary,
                callable = callableNow,
                notCallableReason = reason,
                missingEnvVars = raw.missingEnvVars,
                packageTool = raw.packageTool,
                builtinPrompt = raw.builtinPrompt,
            )
        }
    }

    private fun buildSchemaResponse(
        entry: ExtensionCatalogEntry,
        isReadOnly: Boolean,
    ): JSONObject {
        val props = JSONObject()
        val required = JSONArray()
        var description = entry.summary
        var hint: String? = null

        val pkgTool = entry.packageTool
        val prompt = entry.builtinPrompt
        when {
            pkgTool != null -> {
                description = runCatching { pkgTool.description.resolve(appContext).trim() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() } ?: entry.summary
                for (param in pkgTool.parameters) {
                    val pObj = JSONObject()
                        .put("type", param.type.ifBlank { "string" })
                        .put("required", param.required)
                    val pDesc = runCatching { param.description.resolve(appContext).trim() }.getOrNull()
                    if (!pDesc.isNullOrEmpty()) pObj.put("description", pDesc.take(400))
                    props.put(param.name, pObj)
                    if (param.required) required.put(param.name)
                }
            }
            prompt != null -> {
                description = prompt.description.trim().ifEmpty { entry.summary }
                for (param in prompt.parametersStructured.orEmpty()) {
                    val pObj = JSONObject()
                        .put("type", param.type.ifBlank { "string" })
                        .put("required", param.required)
                    if (param.description.isNotBlank()) pObj.put("description", param.description.trim().take(400))
                    props.put(param.name, pObj)
                    if (param.required) required.put(param.name)
                }
            }
        }

        if (entry.id == "browser_tabs") {
            if (required.length() == 0) required.put("action")
            props.put("action", JSONObject().put("type", "string").put("enum", JSONArray().put("list").put("create").put("select").put("close")))
            props.put("profile", JSONObject().put("type", "string").put("enum", JSONArray().put("normal").put("incognito")))
            props.put("index", JSONObject().put("type", "integer").put("minimum", 0))
            hint = "create 仅新建标签。打开网址请使用 browser_navigate。"
        }

        return JSONObject()
            .put("toolId", entry.id)
            .put("category", entry.category)
            .put("source", entry.source)
            .put("displayName", entry.displayName)
            .put("detail", "schema")
            .put("callable", entry.callable)
            .put("description", description.take(2_000))
            .put("usage", description.take(2_000))
            .put("required", required)
            .put("properties", props)
            .apply {
                if (isReadOnly) {
                    put("notCallableReason", "READ_ONLY_MODE_FORBIDS_EXTENSION_EXECUTION")
                } else if (entry.missingEnvVars.isNotEmpty()) {
                    put("notCallableReason", "MISSING_REQUIRED_ENV")
                    put("missingEnvVars", JSONArray(entry.missingEnvVars))
                    put("hint", "该扩展已启用但缺少必填环境变量：${entry.missingEnvVars.joinToString(", ")}，请在 Kiyori 扩展设置中配置后重试。")
                }
                hint?.let { put("hint", it) }
            }
    }

    private suspend fun handleListExtensions(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val filter = args.optString("filter").trim().lowercase()
        val category = args.optString("category").trim().lowercase().ifBlank { "all" }
        val requestedToolId = args.optString("toolId").trim().takeIf { it.isNotEmpty() }
        val detail = args.optString("detail").trim().lowercase().ifBlank { "summary" }
        val cursor = args.optInt("cursor", 0).coerceAtLeast(0)
        val limit = args.optInt("limit", 25).coerceIn(1, 50)
        val isReadOnly = run.plan.permissionPreset == CodexPermissionPreset.READ_ONLY

        val executableCatalog = collectExecutableExtensions(run)

        // Section 6.2 #4: Schema lookup for a single explicitly visible tool (builtin, scripts, toolpkg, or mcp).
        if (requestedToolId != null && detail == "schema") {
            val matched = executableCatalog.firstOrNull { it.id == requestedToolId }
            if (matched == null) {
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "TOOL_NOT_VISIBLE_OR_FORBIDDEN")
                        .put("toolId", requestedToolId)
                        .put("retryable", false)
                        .toString(),
                )
            }
            return@withContext CodexDynamicTools.result(true, buildSchemaResponse(matched, isReadOnly).toString())
        }

        val entries = mutableListOf<ExtensionCatalogEntry>()
        if (category in setOf("all", "builtin", "scripts", "toolpkg", "mcp")) {
            for (entry in executableCatalog) {
                if (category != "all" && entry.category != category) continue
                if (requestedToolId != null && entry.id != requestedToolId) continue
                if (filter.isNotEmpty()) {
                    val hit = entry.id.lowercase().contains(filter) ||
                        entry.source.lowercase().contains(filter) ||
                        entry.displayName.lowercase().contains(filter) ||
                        entry.packageCategory.lowercase().contains(filter) ||
                        entry.summary.lowercase().contains(filter)
                    if (!hit) continue
                }
                entries += entry
            }
        }
        if (category in setOf("all", "skills") && requestedToolId == null) {
            val skills = runCatching { skillRepository.getAiVisibleSkillPackages() }.getOrDefault(emptyMap())
            for ((skillId, skill) in skills.entries.sortedBy { it.key.lowercase() }) {
                val desc = skill.description.take(180)
                if (filter.isNotEmpty() && !skillId.lowercase().contains(filter) && !desc.lowercase().contains(filter)) continue
                entries += ExtensionCatalogEntry(
                    id = "skill:$skillId",
                    category = "skills",
                    source = "kiyori_skill",
                    displayName = skillId,
                    packageCategory = "skills",
                    summary = desc.ifBlank { skillId },
                    callable = false,
                    notCallableReason = "READ_ONLY_SKILL_USE_KIYORI_READ_SKILL",
                )
            }
        }

        val page = entries.drop(cursor).take(limit)
        val arr = JSONArray()
        var approxUtf8Bytes = 0
        var included = 0
        for (entry in page) {
            val obj = JSONObject()
                .put("toolId", entry.id)
                .put("category", entry.category)
                .put("source", entry.source)
                .apply {
                    if (entry.displayName.isNotBlank() && entry.displayName != entry.source) {
                        put("displayName", entry.displayName)
                    }
                    if (entry.missingEnvVars.isNotEmpty()) {
                        put("missingEnvVars", JSONArray(entry.missingEnvVars))
                    }
                }
                .put("summary", entry.summary)
                .put("callable", entry.callable)
                .apply { entry.notCallableReason?.let { put("notCallableReason", it) } }
            // §6.1 #3 / T05: Measure real serialized UTF-8 byte length so CJK & large schemas never
            // stall cursors or emit half-truncated JSON.
            val szBytes = obj.toString().toByteArray(Charsets.UTF_8).size + 2
            if (included > 0 && approxUtf8Bytes + szBytes > MAX_SERIALIZED_RESULT_CHARS) break
            arr.put(obj)
            approxUtf8Bytes += szBytes
            included++
        }
        val nextCursor = cursor + included
        val hasMore = nextCursor < entries.size

        // When filtering for a specific extension and no enabled tool matched (or few matched),
        // surface installed-but-disabled Kiyori packages as read-only diagnostic hints so the
        // assistant can tell the user accurately which package needs to be enabled in Extensions.
        val disabledMatches = JSONArray()
        if (filter.isNotEmpty() && cursor == 0 && category in setOf("all", "scripts", "toolpkg")) {
            val pm = runCatching { toolHandler.getOrCreatePackageManager() }.getOrNull()
            if (pm != null) {
                val available = runCatching { pm.getAvailablePackages(false) }.getOrDefault(emptyMap())
                for ((pkgName, pkg) in available.entries.sortedBy { it.key.lowercase() }) {
                    if (disabledMatches.length() >= 8) break
                    if (runCatching { pm.isToolPkgContainer(pkgName) }.getOrDefault(false)) continue
                    if (runCatching { pm.isPackageEnabled(pkgName) }.getOrDefault(false)) continue
                    val isToolPkg = runCatching { pm.resolveToolPkgSubpackageRuntimeInternal(pkgName) != null }.getOrDefault(false)
                    val pkgCat = if (isToolPkg) "toolpkg" else "scripts"
                    if (category != "all" && pkgCat != category) continue
                    val display = runCatching { pkg.displayName.resolve(appContext).trim() }.getOrNull().orEmpty()
                    val desc = runCatching { pkg.description.resolve(appContext).trim() }.getOrNull().orEmpty()
                    val matched = pkgName.lowercase().contains(filter) ||
                        display.lowercase().contains(filter) ||
                        desc.lowercase().contains(filter) ||
                        pkg.category.lowercase().contains(filter) ||
                        pkg.tools.any { it.name.lowercase().contains(filter) }
                    if (!matched) continue
                    val missingEnv = missingRequiredEnvVars(pm, pkgName, pkg)
                    disabledMatches.put(
                        JSONObject()
                            .put("packageName", pkgName)
                            .put("displayName", display.ifBlank { pkgName })
                            .put("category", pkgCat)
                            .put("enabled", false)
                            .put("callable", false)
                            .put("notCallableReason", "PACKAGE_DISABLED_IN_KIYORI_EXTENSIONS")
                            .put("tools", JSONArray(pkg.tools.take(6).map { "$pkgName:${it.name}" }))
                            .apply {
                                if (missingEnv.isNotEmpty()) put("missingEnvVars", JSONArray(missingEnv))
                            },
                    )
                }
            }
        }

        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("category", category)
                .put("tools", arr)
                .put("returned", included)
                .put("totalVisible", entries.size)
                .put("hasMore", hasMore)
                .apply {
                    if (category == "skills") {
                        put("scope", "kiyori_host_skills")
                        if (entries.isEmpty()) {
                            put("note", "当前 Kiyori 本地 AI 可见技能目录为空。此目录仅包含用户在 Kiyori 中安装并向 AI 开放的本地技能，与 Codex 内置或会话级技能相互独立。")
                        }
                    }
                    if (hasMore) put("nextCursor", nextCursor)
                    if (disabledMatches.length() > 0) {
                        put("disabledMatches", disabledMatches)
                        put("disabledHint", "以上扩展已安装在 Kiyori 中但当前未启用，需用户在「扩展」中开启（并按需配置环境变量）后方可调用。")
                    }
                }
                .toString(),
        )
    }

    private suspend fun handleReadSkill(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val rawSkillId = args.optString("skillId").trim().removePrefix("skill:")
        val cursor = args.optInt("cursor", 0).coerceAtLeast(0)
        val visible = runCatching { skillRepository.getAiVisibleSkillPackages() }.getOrElse {
            return@withContext CodexDynamicTools.result(
                false,
                JSONObject().put("code", "SKILL_CATALOG_UNAVAILABLE").put("retryable", true).toString(),
            )
        }
        if (rawSkillId !in visible) {
            return@withContext CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "SKILL_NOT_FOUND_OR_HIDDEN")
                    .put("skillId", rawSkillId)
                    .put("scope", "kiyori_host_skills")
                    .put("availableSkillCount", visible.size)
                    .put("message", "技能 '$rawSkillId' 不在 Kiyori 本地 AI 可见技能目录中（当前可见数：${visible.size}）。kiyori_read_skill 仅读取 Kiyori 宿主技能，不包含 Codex 内置或会话级技能。")
                    .put("retryable", false)
                    .toString(),
            )
        }
        val fullContent = runCatching { skillRepository.readSkillContent(rawSkillId) }.getOrNull()
            ?: return@withContext CodexDynamicTools.result(
                false,
                JSONObject().put("code", "SKILL_READ_FAILED").put("skillId", rawSkillId).put("retryable", false).toString(),
            )
        val safeCursor = cursor.coerceAtMost(fullContent.length)
        val end = (safeCursor + MAX_SKILL_PAGE_CHARS).coerceAtMost(fullContent.length)
        val slice = fullContent.substring(safeCursor, end)
        val hasMore = end < fullContent.length
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("skillId", rawSkillId)
                .put("cursor", safeCursor)
                .put("totalChars", fullContent.length)
                .put("truncated", hasMore)
                .apply { if (hasMore) put("nextCursor", end) }
                .put("note", "Skill documentation is reference text only and grants no extra tool permissions.")
                .put("content", slice)
                .toString(),
        )
    }

    private suspend fun isAdviceDocumentationTool(toolName: String): Boolean {
        if (':' !in toolName) return false
        val pkgName = toolName.substringBefore(':')
        val subName = toolName.substringAfter(':')
        val pm = runCatching { toolHandler.getOrCreatePackageManager() }.getOrNull() ?: return false
        val pkg = runCatching { pm.getEffectivePackageTools(pkgName) ?: pm.getPackageTools(pkgName) }.getOrNull()
            ?: return false
        val matched = pkg.tools.firstOrNull { it.name == subName } ?: return false
        return EngineToolCatalog.isDocumentationOnlyAdvice(matched.advice)
    }

    private suspend fun handleCallExtension(run: AdmittedRun, source: HostAuthContext, args: JSONObject): JSONObject {
        val targetTool = args.optString("toolName").trim()
        if (targetTool.isEmpty()) return CodexDynamicTools.result(false, "MISSING_TOOL_NAME")
        // S12 / T02: Short-circuit advice/documentation-only entries BEFORE approval or activation!
        if (withContext(Dispatchers.IO) { isAdviceDocumentationTool(targetTool) }) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "DOCUMENTATION_ONLY")
                    .put("toolName", targetTool)
                    .put("retryable", false)
                    .put("hint", "该条目仅提供使用说明（advice），不可直接调用，无需激活或重试。")
                    .toString(),
            )
        }
        if (isExplicitlyForbidden(targetTool) ||
            (':' in targetTool && isExplicitlyForbidden(targetTool.substringBefore(':'))) ||
            targetTool.lowercase() in run.plan.characterForbiddenTools
        ) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        // Listing and execution share the exact same catalog visibility rule across builtin, scripts, toolpkg, and mcp.
        val entry = withContext(Dispatchers.IO) {
            collectExecutableExtensions(run).firstOrNull { it.id == targetTool }
        }
        if (entry == null) {
            return CodexDynamicTools.result(
                false,
                "EXTENSION_NOT_IN_VISIBLE_CATALOG: 工具 $targetTool 未在当前会话可见目录中（请确认扩展已在 Kiyori 中启用且未被权限策略禁用）。",
            )
        }
        if (entry.missingEnvVars.isNotEmpty()) {
            return CodexDynamicTools.result(
                false,
                JSONObject()
                    .put("code", "MISSING_REQUIRED_ENV")
                    .put("toolName", targetTool)
                    .put("missingEnvVars", JSONArray(entry.missingEnvVars))
                    .put("hint", "扩展 ${entry.displayName} 缺少必填环境变量：${entry.missingEnvVars.joinToString(", ")}，请先在 Kiyori 扩展设置中配置。")
                    .toString(),
            )
        }
        val paramsJson = args.optString("paramsJson").trim()
        val params = buildList {
            if (paramsJson.isNotEmpty()) {
                val obj = runCatching { JSONObject(paramsJson) }.getOrNull()
                    ?: return CodexDynamicTools.result(false, "INVALID_PARAMS_JSON")
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val rawVal = obj.opt(k)
                    // §6.1 #5: Never silently coerce JSON null into an empty string "".
                    if (rawVal == null || rawVal === JSONObject.NULL) continue
                    val encoded = when (rawVal) {
                        is JSONArray -> rawVal.toString()
                        is JSONObject -> rawVal.toString()
                        else -> rawVal.toString()
                    }
                    add(ToolParameter(k, encoded))
                }
            }
        }
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_call_extension",
            category = "ext:$targetTool",
            title = "调用 Kiyori 工具 · ${entry.displayName.takeIf { it != entry.source }?.let { "$it ($targetTool)" } ?: targetTool}",
            preview = paramsJson.ifBlank { "(无参数)" }.take(600),
            autoApproveInAutoReview = targetTool in AUTO_REVIEW_SAFE_EXTENSIONS,
        )
        if (!approved) return denied()

        return withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
            if (isExplicitlyForbidden(targetTool) ||
                (':' in targetTool && isExplicitlyForbidden(targetTool.substringBefore(':')))
            ) {
                return@withContext CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
            }
            if (':' in targetTool && toolHandler.getToolExecutorOrActivate(targetTool) == null) {
                return@withContext CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "EXTENSION_ACTIVATION_FAILED")
                        .put("toolName", targetTool)
                        .put("hint", "无法激活扩展工具 $targetTool，请确认扩展包已启用且环境变量配置有效。")
                        .toString(),
                )
            }
            val res = toolHandler.executeTool(AITool(name = targetTool, parameters = params))
            val text = if (res.success) {
                res.result.toString()
            } else {
                // F12 / B08-08: Preserve structured statusCode/attempts/field/range when both error and result exist
                HostToolDispatcher.projectExtensionFailure(res.error, res.result.toString())
            }
            CodexDynamicTools.result(res.success, text)
        }
    }

    // endregion

    // region Permission & Security Guards

    // Fail-closed: a policy-store lookup failure must never be treated as an explicit allow.
    private suspend fun isExplicitlyForbidden(toolName: String): Boolean =
        runCatching { permissionSystem.getToolPermissionOverride(toolName) == PermissionLevel.FORBID }.getOrDefault(true)

    private suspend fun requireApprovalIfNeeded(
        run: AdmittedRun,
        source: HostAuthContext,
        toolName: String,
        category: String,
        title: String,
        preview: String,
        targetPath: String? = null,
        billing: String? = null,
        autoApproveInAutoReview: Boolean = false,
        autoApproveInAsk: Boolean = false,
        alwaysAskEvenFullAccess: Boolean = false,
        forcePerCallConfirmation: Boolean = false,
    ): Boolean {
        val preset = run.plan.permissionPreset
        val isBilled = billing != null || forcePerCallConfirmation
        val approvedSet = sessionApprovals[run.chatId]
        val sessionAlreadyApproved = !isBilled && approvedSet != null && category in approvedSet

        val needsPrompt = when {
            isBilled -> true
            alwaysAskEvenFullAccess && !sessionAlreadyApproved -> true
            preset == CodexPermissionPreset.FULL_ACCESS -> false
            sessionAlreadyApproved -> false
            preset == CodexPermissionPreset.AUTO_REVIEW && autoApproveInAutoReview -> false
            preset == CodexPermissionPreset.ASK && autoApproveInAsk -> false
            else -> true
        }
        if (!needsPrompt) return authorized(source.funding) && accepts(run.plan, toolName)

        val epochBefore = sessionPolicyEpoch[run.chatId] ?: 0L
        return approvalMutex.withLock {
            if ((sessionPolicyEpoch[run.chatId] ?: 0L) != epochBefore) return@withLock false
            val prompt = ToolConfirmation(
                id = UUID.randomUUID().toString(),
                chatId = run.chatId,
                name = toolName,
                title = title,
                category = category,
                preview = preview,
                targetPath = targetPath,
                billing = billing,
                allowSessionApprove = !isBilled,
            )
            val wait = Pending(prompt, CompletableDeferred())
            pending = wait
            outstanding.value = prompt
            val decision = try {
                withTimeoutOrNull(120_000L) { wait.decision.await() } ?: ToolDecisionChoice.DENY
            } finally {
                outstanding.value = null
                pending = null
            }
            currentCoroutineContext().ensureActive()
            if (!authorized(source.funding) || isExplicitlyForbidden(toolName) ||
                !accepts(run.plan, toolName)
            ) return@withLock false
            if ((sessionPolicyEpoch[run.chatId] ?: 0L) != epochBefore) return@withLock false
            when (decision) {
                ToolDecisionChoice.ALLOW_ONCE -> true
                ToolDecisionChoice.ALLOW_SESSION -> {
                    if (isBilled) return@withLock false
                    sessionApprovals.getOrPut(run.chatId) { ConcurrentHashMap.newKeySet() }.add(category)
                    true
                }
                ToolDecisionChoice.DENY -> false
            }
        }
    }

    internal data class ResolvedRoot(
        val rootId: String,
        val binding: CodexWorkspaceRoot,
        val hostDir: File,
    )

    private fun resolveBoundRoots(plan: com.kiyori.capability.engines.TurnPlan): List<ResolvedRoot> {
        if (workspaceRootRepository?.isExplicitlyEmpty(plan.chatId) == true) {
            return emptyList()
        }
        val rawBindings = if (plan.workspaceBindings.isNotEmpty()) {
            plan.workspaceBindings
        } else {
            plan.workspaceRoots.map {
                CodexWorkspaceRoot(displayPath = it, hostPath = it, terminalPath = it, environment = "android")
            }
        }
        val unique = rawBindings.mapNotNull { b ->
            val f = File(b.hostPath)
            if (f.isAbsolute && f.isDirectory) {
                runCatching { b to f.canonicalFile }.getOrNull()
            } else {
                null
            }
        }.distinctBy { it.second.path }
        return unique.mapIndexed { idx, (b, dir) ->
            val stableId = workspaceRootRepository?.getOrRegisterLocalRootSync(
                ownerScopeRef = "chat:${plan.chatId}",
                alias = b.displayPath.substringAfterLast('/').ifBlank { "workspace_$idx" },
                backendKind = if (b.environment.equals("linux", ignoreCase = true)) {
                    com.kiyori.capability.engines.WorkspaceBackendKind.UBUNTU_PROOT
                } else {
                    com.kiyori.capability.engines.WorkspaceBackendKind.ANDROID_DIRECT
                },
                environmentKey = b.environment,
                verifiedDisplayPath = b.displayPath,
                hostPhysicalPath = dir.path,
            )?.rootKey ?: "root_$idx"
            ResolvedRoot(rootId = stableId, binding = b, hostDir = dir)
        }
    }

    private fun resolveTargetFile(rawPath: String, roots: List<ResolvedRoot>, rootId: String? = null): File? {
        if (roots.isEmpty()) return null
        val trimmedRaw = rawPath.trim()
        val knownRootIds = roots.map { it.rootId }.toSet()
        // Decode `kiyori://workspace/<rootKey>/<relPath>` and `<rootKey>:<relPath>` consistently!
        val parsedFileId = com.kiyori.capability.engines.WorkspaceFileId.parseLogicalUri(trimmedRaw)
            ?: com.kiyori.capability.engines.WorkspaceFileId.parseRootPrefixedPath(trimmedRaw, knownRootIds)
        val effectiveRootId = parsedFileId?.rootKey ?: rootId
        val effectivePathStr = parsedFileId?.relativePath ?: trimmedRaw

        val preferredRoot = if (!effectiveRootId.isNullOrBlank()) {
            roots.firstOrNull { it.rootId == effectiveRootId } ?: return null
        } else {
            roots.first()
        }
        val cleaned = effectivePathStr.trim().replace('\\', '/')
        val emulatedRoot = PRootMountMapping.currentEmulatedStoragePath()
        val normalizedInput = when {
            cleaned == "/sdcard" -> emulatedRoot
            cleaned.startsWith("/sdcard/") -> emulatedRoot + cleaned.removePrefix("/sdcard")
            else -> cleaned
        }

        val candidate = when {
            normalizedInput.isEmpty() || normalizedInput == "." -> preferredRoot.hostDir
            normalizedInput.startsWith("/") -> {
                val matchedByDisplay = roots.firstOrNull { root ->
                    val disp = root.binding.displayPath.trimEnd('/')
                    normalizedInput == disp || normalizedInput.startsWith("$disp/")
                }
                if (matchedByDisplay != null) {
                    val suffix = normalizedInput.removePrefix(matchedByDisplay.binding.displayPath.trimEnd('/')).trimStart('/')
                    if (suffix.isEmpty()) matchedByDisplay.hostDir else File(matchedByDisplay.hostDir, suffix)
                } else {
                    File(normalizedInput)
                }
            }
            else -> File(preferredRoot.hostDir, normalizedInput)
        }
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val allowedRoots = if (effectiveRootId != null) listOf(preferredRoot) else roots
        val inside = allowedRoots.any { root ->
            canonical.path == root.hostDir.path || canonical.path.startsWith(root.hostDir.path + File.separator)
        }
        return if (inside) canonical else null
    }

    private fun describeRelativePath(file: File, roots: List<ResolvedRoot>): Triple<String, String, String> {
        val canonical = runCatching { file.canonicalFile }.getOrDefault(file)
        for (root in roots) {
            if (canonical.path == root.hostDir.path) {
                return Triple(root.rootId, "", root.hostDir.name)
            }
            if (canonical.path.startsWith(root.hostDir.path + File.separator)) {
                val rel = canonical.relativeTo(root.hostDir).path.replace('\\', '/')
                val display = if (roots.size == 1) rel else "${root.rootId}:$rel"
                return Triple(root.rootId, rel, display)
            }
        }
        return Triple(roots.firstOrNull()?.rootId ?: "root_0", canonical.name, canonical.name)
    }

    private fun relativeToRoots(file: File, roots: List<ResolvedRoot>): String =
        describeRelativePath(file, roots).third

    private fun isSensitivePath(file: File): Boolean {
        val path = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath).replace('\\', '/').lowercase()
        val name = file.name.lowercase()
        if ("/connected_services/" in path || "/engine_links/" in path || "/codex_partitions/" in path) return true
        if (path == "/proc" || path.startsWith("/proc/") || path == "/sys" || path.startsWith("/sys/") || path == "/dev" || path.startsWith("/dev/")) return true
        if (name == ".env" || name.startsWith(".env.") || name.endsWith(".pem") || name.endsWith(".key") ||
            name.endsWith(".jks") || name.endsWith(".keystore") || name == "local.properties"
        ) return true
        return false
    }

    private fun isBenignReadOnlyCommand(command: String): Boolean {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it in setOf(';', '&', '|', '>', '<', '`', '$', '\n', '\r') }) return false
        val tokens = trimmed.split(Regex("\\s+"))
        val first = tokens.firstOrNull()?.lowercase() ?: return false
        return when (first) {
            "ls", "pwd", "cat", "head", "tail", "wc", "rg", "grep", "uname", "which", "echo" -> true
            "find" -> tokens.none { it.equals("-exec", true) || it.equals("-execdir", true) || it.equals("-delete", true) || it.equals("-ok", true) }
            "git" -> {
                val sub = tokens.getOrNull(1)?.lowercase()
                sub in setOf("status", "log", "diff", "show", "branch", "rev-parse", "ls-files") &&
                    tokens.none { it == "-D" || it == "-d" || it == "-f" || it == "--force" }
            }
            else -> false
        }
    }

    private fun ensureDefaultToolsRegistered() {
        if (toolHandler.getAllToolNames().isEmpty()) {
            runCatching { toolHandler.registerDefaultTools() }
        }
    }

    private fun extractSessionId(output: String): String? =
        Regex("""session[_\s-]*id["':=\s]+([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)
            .find(output)?.groupValues?.getOrNull(1)

    private fun extractVerifiedImageFile(output: String): File? {
        // 1. Prefer structured JSON output contract (`filePath` / `file_path` / `localPath` / `path`).
        runCatching {
            val trimmed = output.trim()
            if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                val candidates = listOf("filePath", "file_path", "localPath", "local_path", "imagePath", "path")
                for (key in candidates) {
                    val path = obj.optString(key).trim()
                    if (path.isNotEmpty()) {
                        val file = File(path.removePrefix("file://"))
                        if (file.isFile && !isSensitivePath(file)) return file
                    }
                }
            }
        }
        // 2. Fallback for legacy extensions that return markdown `![...](file:///...)` or absolute path inside safe storage.
        val mdMatch = Regex("""!\[[^\]]*]\((?:file://)?(/[^)\s]+)\)""", RegexOption.IGNORE_CASE).find(output)
            ?.groupValues?.getOrNull(1)
        if (mdMatch != null) {
            val file = File(mdMatch)
            if (file.isFile && !isSensitivePath(file)) return file
        }
        val pathMatch = Regex("""(/[^\s"'<>]+\.(?:png|jpg|jpeg|webp))""", RegexOption.IGNORE_CASE)
            .find(output)?.groupValues?.getOrNull(1)
        return pathMatch?.let(::File)?.takeIf { it.isFile && !isSensitivePath(it) }
    }

    private fun com.ai.assistance.operit.data.model.ModelConfigData.credentials() =
        CodexImageGeneration.Credentials(apiProviderType.name, apiEndpoint, apiKey, useMultipleApiKeys)

    private fun denied() = CodexDynamicTools.result(false, "KIYORI_PERMISSION_DENIED")

    companion object {
        // Older resumed threads may not expose line anchors. Never infer intent from a previous read.
        internal inline fun withWorkspaceEditMatch(
            original: String,
            args: JSONObject,
            preserveSpanLineEnding: Boolean,
            onMatch: (WorkspaceTextLineEndings.EditMatchResult) -> JSONObject,
        ): JSONObject {
            val startLine = when {
                args.has("startLine") && !args.isNull("startLine") -> args.optInt("startLine")
                args.has("expectedStartLine") && !args.isNull("expectedStartLine") -> args.optInt("expectedStartLine")
                else -> null
            }
            val endLine = when {
                args.has("endLine") && !args.isNull("endLine") -> args.optInt("endLine")
                args.has("expectedEndLine") && !args.isNull("expectedEndLine") -> args.optInt("expectedEndLine")
                else -> null
            }
            val requireUniqueMatch = args.optBoolean("requireUniqueMatch", true)
            if (startLine != null && endLine != null && endLine < startLine) {
                return CodexDynamicTools.result(
                    false,
                    JSONObject()
                        .put("code", "INVALID_ARGUMENT")
                        .put("field", "endLine")
                        .put("reason", "END_LINE_BEFORE_START_LINE")
                        .put("retryable", true)
                        .toString(),
                )
            }
            return when (
                val outcome = WorkspaceTextLineEndings.replaceSnippetDetailed(
                    original = original,
                    oldText = args.getString("oldText"),
                    newText = args.getString("newText"),
                    startLine = startLine,
                    endLine = endLine,
                    preserveSpanLineEnding = preserveSpanLineEnding,
                    requireUniqueMatch = requireUniqueMatch,
                )
            ) {
                is WorkspaceTextLineEndings.EditOutcome.Matched -> onMatch(outcome.result)
                is WorkspaceTextLineEndings.EditOutcome.NotFound ->
                    CodexDynamicTools.result(false, "OLD_TEXT_NOT_FOUND")
                is WorkspaceTextLineEndings.EditOutcome.Ambiguous ->
                    CodexDynamicTools.result(
                        false,
                        JSONObject()
                            .put("code", "AMBIGUOUS_MATCH")
                            .put("written", false)
                            .put("matchLinesTruncated", outcome.matchCount > outcome.matchLines.size)
                            .put("matchCount", outcome.matchCount)
                            .put("matchLines", org.json.JSONArray(outcome.matchLines))
                            .put("message", "oldText 在搜索范围内匹配到 ${outcome.matchCount} 处（起始行：${outcome.matchLines.joinToString(", ")}），未写入。请传入读取范围 startLine/endLine，或在 oldText 和 newText 中加入相同的唯一上下文。")
                            .put("retryable", true)
                            .toString(),
                    )
            }
        }

        private const val MAX_RETAINED_RECEIPTS = 128
        private const val MAX_READ_FILE_BYTES = WorkspaceGrantStore.MAX_FILE_BYTES
        private const val MAX_READ_CONTENT_CHARS = 48_000
        private const val MAX_SERIALIZED_RESULT_CHARS = 52_000
        private const val MAX_SEARCH_SINGLE_FILE_BYTES = 512 * 1024L
        private const val MAX_SEARCH_FILES = 1500
        private const val MAX_SEARCH_TOTAL_BYTES = 24L * 1024 * 1024
        private const val MAX_SEARCH_TIME_MS = 8_000L
        private const val MAX_SKILL_PAGE_CHARS = 24_000
        private const val DEFAULT_TERMINAL_TIMEOUT_MS = 120_000
        private const val MAX_TERMINAL_TIMEOUT_MS = 600_000

        /**
         * Authoritative parameter schemas for callable builtin tools not listed in SystemToolPrompts
         * so `kiyori_list_extensions(toolId=..., detail='schema')` never returns empty `{}` placeholders.
         */
        internal fun supplementalBuiltinToolPrompts(): List<com.ai.assistance.operit.data.model.ToolPrompt> {
            fun p(name: String, type: String, desc: String, required: Boolean = false) =
                com.ai.assistance.operit.data.model.ToolParameterSchema(
                    name = name,
                    type = type,
                    description = desc,
                    required = required,
                )
            fun t(name: String, desc: String, vararg params: com.ai.assistance.operit.data.model.ToolParameterSchema) =
                com.ai.assistance.operit.data.model.ToolPrompt(
                    name = name,
                    description = desc,
                    parametersStructured = params.toList(),
                )
            return listOf(
                t("environment_list", "枚举终端环境目录与组件 ID，不安装。", p("category", "string", "可选分类 ID")),
                t("environment_check", "检测实际终端目标。办公限定本地 Ubuntu。",
                    p("components", "string", "逗号分隔的组件 ID"), p("category", "string", "可选分类 ID")),
                t("environment_plan", "计算缺件与安装计划，不执行变更。",
                    p("components", "string", "逗号分隔的组件 ID", true)),
                t("environment_status", "检查最近一次环境管理操作的进度及复检结果。"),
                t("environment_open", "请求用户打开环境管理核准计划。仅导航，不能作为执行成功的证据。",
                    p("components", "string", "逗号分隔的组件 ID"), p("category", "string", "可选分类 ID")),
                t(
                    "convert_timezone",
                    "使用 Android 原生 java.time.ZoneId / ZoneRules 精确换算 IANA 时区与夏令时。",
                    p("target_timezone", "string", "目标时区（推荐 IANA 标识如 Asia/Shanghai、America/New_York、UTC，或常见城市/偏移如 +08:00）。", required = true),
                    p("time", "string", "可选待转换时间（ISO-8601 或 Unix 时间戳）；省略时使用当前时间。", required = false),
                ),
                t(
                    "control_flashlight",
                    "查询或开关设备手电筒并按硬件支持调节亮度档位。",
                    p("action", "string", "操作：status（默认）、on、off、toggle。", required = false),
                    p("strength", "integer", "可选手电筒亮度档位（仅 action=on 时有效，与 strength_percent 互斥）。", required = false),
                    p("strength_percent", "number", "可选手电筒亮度百分比 1..100（仅 action=on 时有效）。", required = false),
                ),
                t(
                    "control_volume",
                    "查询或调节设备音量（媒体、铃声、闹钟、通知、通话等流）。",
                    p("action", "string", "操作：get（默认）、up、down、set、mute、unmute、toggle_mute。", required = false),
                    p("stream", "string", "音频流类型：music/media（默认）、ring、notification、alarm、voice_call、system。", required = false),
                    p("percent", "number", "目标音量百分比 0..100（action=set 时与 level 二选一）。", required = false),
                    p("level", "integer", "目标绝对音量档位（action=set 时与 percent 二选一）。", required = false),
                    p("count", "integer", "步进次数 1..20（action=up/down 时有效）。", required = false),
                ),
                t(
                    "control_brightness",
                    "查询或调节屏幕亮度与自动亮度模式（修改需授予 WRITE_SETTINGS 权限）。",
                    p("action", "string", "操作：get（默认）、set、auto、manual。", required = false),
                    p("percent", "number", "目标亮度百分比 0..100（action=set 时与 level 二选一）。", required = false),
                    p("level", "integer", "目标绝对亮度 0..255（action=set 时与 percent 二选一）。", required = false),
                ),
                t(
                    "sleep",
                    "暂停指定毫秒数，用于等待异步界面或外部状态变化。",
                    p("duration_ms", "integer", "等待时长（毫秒，非负整数，默认 1000）。", required = false),
                ),
                t(
                    "toast",
                    "在屏幕上弹出简短系统提示消息。",
                    p("message", "string", "要显示的提示文本。", required = true),
                ),
                t(
                    "send_notification",
                    "发送本地系统通知。",
                    p("title", "string", "通知标题。", required = true),
                    p("message", "string", "通知正文内容。", required = true),
                ),
                t(
                    "weather_service",
                    "查询 Kiyori 统一天气引擎（支持和风天气与 Open-Meteo / MET Norway 免费多源及缓存）。",
                    p("action", "string", "操作类型（如 current、forecast、air_quality、alerts、search_city）。", required = true),
                    p("location", "string", "城市名或经纬度（可选，默认当前定位/保存城市）。", required = false),
                ),
                t(
                    "music_library",
                    "查询或控制 Kiyori 内置音乐库与播放器（歌单、收藏、队列、歌词、播放状态）。",
                    p("action", "string", "具体操作名（如 status、search、library、queue、lyrics、play、pause）。", required = true),
                ),
                t(
                    "question_bank",
                    "查询、浏览、组卷或管理 Kiyori 内置题库。",
                    p("action", "string", "具体操作名（如 browse_library、search、create_collection、add_questions）。", required = true),
                ),
                t(
                    "media_studio",
                    "协作操作 Kiyori 音视频剪辑工作台时间轴工程。",
                    p("action", "string", "具体操作名（如 get_project、inspect_timeline、export）。", required = true),
                ),
                t(
                    "web_packager",
                    "管理应用打包工坊项目、预检并构建签名 APK 或 Windows 应用。",
                    p("action", "string", "具体操作名（如 diagnose、list_projects、create_html_project、build_apk）。", required = true),
                ),
            )
        }
        private val IGNORED_DIRS = setOf(".git", ".gradle", "build", "node_modules", ".cxx", ".venv", "__pycache__")
        private val MUTATING_OR_EXEC_TOOLS = setOf(
            "kiyori_propose_patch",
            "kiyori_fs_edit",
            "kiyori_fs_write",
            "kiyori_fs_write_begin",
            "kiyori_fs_write_chunk",
            "kiyori_fs_write_commit",
            "kiyori_fs_write_abort",
            "kiyori_fs_delete",
            "kiyori_artifact_export",
            "kiyori_terminal_exec",
            "kiyori_memory_save",
            "kiyori_plan_update",
            "kiyori_image",
            "kiyori_call_extension",
        )
        private val AUTO_REVIEW_SAFE_EXTENSIONS = setOf(
            "list_subagent_models",
            "check_subagent",
            "weather_service",
        )
    }
}
