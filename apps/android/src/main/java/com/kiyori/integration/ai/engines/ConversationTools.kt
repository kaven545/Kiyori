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
import com.kiyori.capability.engines.FundingRef
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.data.engines.PatchProposalRepository
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.data.engines.WritebackResult
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.engines.CodexImageGeneration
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
    private val authorized: (FundingRef.ChatGptPlan) -> Boolean,
) : CodexToolHandler {
    private class Pending(val prompt: ToolConfirmation, val decision: CompletableDeferred<ToolDecisionChoice>)

    private val appContext = context.applicationContext
    private val approvalMutex = Mutex()
    private val fileLocks = ConcurrentHashMap<String, Mutex>()
    private val executedCalls = ConcurrentHashMap<String, JSONObject>()
    private val outstanding = MutableStateFlow<ToolConfirmation?>(null)
    val confirmation = outstanding.asStateFlow()
    @Volatile private var pending: Pending? = null
    private val sessionApprovals = ConcurrentHashMap<String, MutableSet<String>>()
    private val sessionPolicyEpoch = ConcurrentHashMap<String, Long>()

    val images = CodexImageGeneration(appContext)
    private val configs by lazy { ModelConfigManager(appContext) }
    private val toolHandler by lazy { AIToolHandler.getInstance(appContext) }
    private val permissionSystem by lazy { ToolPermissionSystem.getInstance(appContext) }
    private val workspaceRepo by lazy { ConversationWorkspaceRepository(AppDatabase.getDatabase(appContext)) }
    private val envPreferences by lazy { com.kiyori.data.preferences.EnvPreferences.getInstance(appContext) }
    private val toolPkgEnvRepo by lazy { com.kiyori.data.preferences.ToolPkgHostEnvironmentRepository.getInstance(appContext) }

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

    override suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject {
        val plan = run.plan
        val source = plan.funding as? FundingRef.ChatGptPlan ?: return denied()
        if (!authorized(source) || !CodexConnectionPlugin.accepts(connection(), plan, name) ||
            isExplicitlyForbidden(name) || !CodexDynamicTools.allowed(name, args, plan.enabledTools)
        ) {
            return denied()
        }
        // Character card or policy explicit tool denial check.
        if (name.lowercase() in plan.characterForbiddenTools) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_CHARACTER_POLICY")
        }

        // Per-call idempotency key: repeated callbacks for the same (runId, callId, argsDigest)
        // return the original terminal result instead of executing side effects twice.
        val callKey = "${run.runId.value}:$callId:${sha256Short("$name|${args}")}"
        executedCalls[callKey]?.let { return it }

        // Hard READ_ONLY guard BEFORE all dispatches (covering legacy broker, fs, terminal, memory, plan, image, extensions).
        if (plan.permissionPreset == CodexPermissionPreset.READ_ONLY && name in MUTATING_OR_EXEC_TOOLS) {
            return CodexDynamicTools.result(false, "READ_ONLY_MODE_FORBIDS_MUTATION").also {
                rememberCallOutcome(callKey, it)
            }
        }

        // Legacy selection-scoped broker tools (backward compatibility).
        if (name in EngineToolBroker.ALLOWED_TOOLS) {
            val grant = plan.hostGrantId?.let(grants::getValidGrant) ?: return denied()
            if (grant.chatId != run.chatId || grant.grantEpoch != source.grantEpoch) return denied()
            val result = broker.invoke(run.chatId, run.runId, grant.grantId, callId, name, args)
            return CodexDynamicTools.result(
                result.ok,
                if (result.ok) result.payload.toString()
                else result.errorCode?.takeIf { it.matches(Regex("[A-Z_]+")) } ?: "WORKSPACE_DENIED",
            ).also { rememberCallOutcome(callKey, it) }
        }

        val outcome = when (name) {
            "kiyori_fs_list" -> handleFsList(run, args)
            "kiyori_fs_read" -> handleFsRead(run, args)
            "kiyori_fs_search" -> handleFsSearch(run, args)
            "kiyori_fs_edit" -> handleFsEdit(run, source, args)
            "kiyori_fs_write" -> handleFsWrite(run, source, args)
            "kiyori_fs_delete" -> handleFsDelete(run, source, args)
            "kiyori_terminal_exec" -> handleTerminalExec(run, source, args)
            "kiyori_web_search" -> handleWebSearch(run, source, args)
            "kiyori_visit_web" -> handleVisitWeb(run, source, args)
            "kiyori_memory" -> handleMemorySearch(run, source, args)
            "kiyori_memory_save" -> handleMemorySave(run, source, args)
            "kiyori_plan_update" -> handlePlanUpdate(run, args)
            "kiyori_image" -> handleImageGenerate(run, source, args)
            "kiyori_list_extensions" -> handleListExtensions(run, args)
            "kiyori_call_extension" -> handleCallExtension(run, source, args)
            else -> denied()
        }
        rememberCallOutcome(callKey, outcome)
        return outcome
    }

    private fun rememberCallOutcome(key: String, outcome: JSONObject) {
        if (executedCalls.size > 512) {
            executedCalls.clear()
        }
        executedCalls.putIfAbsent(key, outcome)
    }

    private fun fileMutexFor(canonicalPath: String): Mutex =
        fileLocks.computeIfAbsent(canonicalPath) { Mutex() }

    private fun sha256Short(raw: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)

    // region Workspace & File Operations

    private suspend fun handleFsList(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val rawPath = args.optString("path").trim()
        val maxDepth = args.optInt("maxDepth", 2).coerceIn(1, 6)
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) {
            return@withContext CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND: 请先在工作台或项目中绑定文件夹")
        }
        val target = resolveTargetFile(rawPath, roots)
            ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (!target.exists() || !target.isDirectory) {
            return@withContext CodexDynamicTools.result(false, "DIRECTORY_NOT_FOUND")
        }
        val entries = JSONArray()
        fun walk(dir: File, depth: Int) {
            if (entries.length() >= 300 || depth > maxDepth) return
            val children = dir.listFiles()?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })) ?: return
            for (child in children) {
                if (entries.length() >= 300) break
                if (isSensitivePath(child)) continue
                val rel = relativeToRoots(child, roots)
                entries.put(
                    JSONObject()
                        .put("path", rel)
                        .put("type", if (child.isDirectory) "dir" else "file")
                        .put("size", if (child.isFile) child.length() else 0L),
                )
                if (child.isDirectory && depth < maxDepth && child.name !in IGNORED_DIRS) {
                    walk(child, depth + 1)
                }
            }
        }
        walk(target, 1)
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("roots", JSONArray(roots.map { it.binding.displayPath }))
                .put("entries", entries)
                .put("truncated", entries.length() >= 300)
                .toString(),
        )
    }

    private suspend fun handleFsRead(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return@withContext CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val target = resolveTargetFile(args.optString("path").trim(), roots)
            ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return@withContext CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")
        if (!target.isFile || !target.canRead()) return@withContext CodexDynamicTools.result(false, "FILE_NOT_FOUND")
        if (target.length() > MAX_READ_FILE_BYTES) return@withContext CodexDynamicTools.result(false, "FILE_TOO_LARGE")

        val bytes = runCatching { WorkspaceGrantStore.readRegular(target.canonicalFile) }.getOrElse {
            return@withContext CodexDynamicTools.result(false, "FILE_READ_FAILED")
        }
        val digest = WorkspaceGrantStore.sha256Hex(bytes)
        val lines = String(bytes, Charsets.UTF_8).replace("\r\n", "\n").lines()
        val startLine = args.optInt("startLine", 1).coerceAtLeast(1)
        val lineCount = args.optInt("lineCount", 200).coerceIn(1, 500)
        val from = (startLine - 1).coerceAtMost(lines.size)
        val to = (from + lineCount).coerceAtMost(lines.size)
        val content = lines.subList(from, to).joinToString("\n")
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("path", relativeToRoots(target, roots))
                .put("digest", digest)
                .put("startLine", startLine)
                .put("totalLines", lines.size)
                .put("truncated", to < lines.size)
                .put("content", content)
                .toString(),
        )
    }

    private suspend fun handleFsSearch(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val query = args.optString("query").trim()
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return@withContext CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val rawPath = args.optString("path").trim()
        val baseDir = if (rawPath.isBlank()) roots.first().hostDir else (resolveTargetFile(rawPath, roots) ?: return@withContext CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE"))
        val hits = JSONArray()
        fun scan(file: File) {
            if (hits.length() >= 80 || isSensitivePath(file)) return
            if (file.isDirectory) {
                if (file.name in IGNORED_DIRS) return
                file.listFiles()?.forEach(::scan)
                return
            }
            if (!file.isFile || file.length() > 512 * 1024) return
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return
            if ('\u0000' in text) return
            text.lineSequence().forEachIndexed { idx, line ->
                if (hits.length() < 80 && line.contains(query, ignoreCase = true)) {
                    hits.put(
                        JSONObject()
                            .put("path", relativeToRoots(file, roots))
                            .put("line", idx + 1)
                            .put("text", line.trim().take(240)),
                    )
                }
            }
        }
        scan(baseDir)
        CodexDynamicTools.result(true, JSONObject().put("matches", hits).toString())
    }

    private suspend fun handleFsEdit(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("edit_file") || isExplicitlyForbidden("apply_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val target = resolveTargetFile(args.optString("path").trim(), roots)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")
        if (!target.isFile) return CodexDynamicTools.result(false, "FILE_NOT_FOUND")

        val oldText = args.optString("oldText")
        val newText = args.optString("newText")
        val explanation = args.optString("explanation").ifBlank { "Codex 文件编辑" }
        val original = withContext(Dispatchers.IO) { target.readText(Charsets.UTF_8) }
        val updated = if (oldText.isEmpty()) {
            newText
        } else {
            val idx = original.indexOf(oldText)
            if (idx < 0) return CodexDynamicTools.result(false, "OLD_TEXT_NOT_FOUND")
            original.replaceFirst(oldText, newText)
        }
        val relPath = relativeToRoots(target, roots)
        return commitWorkspaceFileWrite(run, source, roots, target, relPath, original, updated, explanation, isCreate = false)
    }

    private suspend fun handleFsWrite(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("write_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val target = resolveTargetFile(args.optString("path").trim(), roots)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target)) return CodexDynamicTools.result(false, "SENSITIVE_FILE_BLOCKED")

        val content = args.optString("content")
        val explanation = args.optString("explanation").ifBlank { "Codex 写入文件" }
        val existed = target.isFile
        val original = if (existed) withContext(Dispatchers.IO) { target.readText(Charsets.UTF_8) } else ""
        val relPath = relativeToRoots(target, roots)
        return commitWorkspaceFileWrite(run, source, roots, target, relPath, original, content, explanation, isCreate = !existed)
    }

    private suspend fun commitWorkspaceFileWrite(
        run: AdmittedRun,
        source: FundingRef.ChatGptPlan,
        roots: List<ResolvedRoot>,
        target: File,
        relPath: String,
        original: String,
        updated: String,
        explanation: String,
        isCreate: Boolean,
    ): JSONObject {
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = if (isCreate) "kiyori_fs_write" else "kiyori_fs_edit",
            category = "files_write",
            title = if (isCreate) "创建/覆盖工作区文件" else "编辑工作区文件",
            preview = "$explanation\n目标: $relPath (${original.lines().size} → ${updated.lines().size} 行)",
            targetPath = relPath,
            autoApproveInAutoReview = true,
        )
        if (!approved) return denied()

        val canonicalTargetPath = runCatching { target.canonicalPath }.getOrDefault(target.absolutePath)
        return fileMutexFor(canonicalTargetPath).withLock {
            withContext(Dispatchers.IO) {
                target.parentFile?.mkdirs()
                val canonicalRoot = roots.firstOrNull { root ->
                    target.canonicalFile.path == root.hostDir.path ||
                        target.canonicalFile.path.startsWith(root.hostDir.path + File.separator)
                }?.hostDir ?: roots.first().hostDir
                val relativeForGrant = target.canonicalFile.relativeTo(canonicalRoot).path.replace('\\', '/')
                var createdPlaceholder = false
                if (isCreate && !target.exists()) {
                    createdPlaceholder = runCatching { target.writeText("", Charsets.UTF_8); true }.getOrDefault(false)
                }
                val grant = runCatching {
                    grants.createGrant(
                        chatId = run.chatId,
                        rootDirectory = canonicalRoot,
                        rootAlias = canonicalRoot.name,
                        selectedRelativePaths = listOf(relativeForGrant),
                        grantEpoch = source.grantEpoch,
                        workspaceRevision = run.plan.policyRevision,
                    )
                }.getOrNull()
                val entry = grant?.files?.firstOrNull()
                if (grant != null && entry != null) {
                    val proposal = patchProposals.createProposal(
                        chatId = run.chatId,
                        runId = run.runId,
                        grantId = grant.grantId,
                        fileRef = entry.fileRef,
                        expectedBaseDigest = entry.sha256,
                        proposedContent = updated,
                        explanation = explanation,
                    ).getOrNull()
                    if (proposal != null) {
                        val writeback = patchProposals.approveAndApply(
                            proposalId = proposal.proposalId,
                            expectedBaseDigest = proposal.baseDigest,
                            expectedTargetDigest = proposal.targetDigest,
                            expectedGrantEpoch = source.grantEpoch,
                        )
                        if (writeback is WritebackResult.Applied) {
                            return@withContext CodexDynamicTools.result(
                                true,
                                JSONObject()
                                    .put("written", true)
                                    .put("path", relPath)
                                    .put("absolutePath", target.canonicalPath)
                                    .put("proposalId", proposal.proposalId)
                                    .put("addedLines", proposal.addedLines)
                                    .put("removedLines", proposal.removedLines)
                                    .put("undoAvailable", true)
                                    .toString(),
                            )
                        }
                    }
                }
                val tmp = File(target.parentFile, ".kiyori_codex_${UUID.randomUUID()}.tmp")
                try {
                    tmp.writeText(updated, Charsets.UTF_8)
                    if (!tmp.renameTo(target)) {
                        target.writeText(updated, Charsets.UTF_8)
                    }
                    CodexDynamicTools.result(
                        true,
                        JSONObject()
                            .put("written", true)
                            .put("path", relPath)
                            .put("absolutePath", target.canonicalPath)
                            .toString(),
                    )
                } catch (error: Exception) {
                    if (createdPlaceholder) runCatching { target.delete() }
                    CodexDynamicTools.result(false, "FILE_WRITE_FAILED: ${error.message ?: error.javaClass.simpleName}")
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    private suspend fun handleFsDelete(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("delete_file")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val roots = resolveBoundRoots(run.plan)
        if (roots.isEmpty()) return CodexDynamicTools.result(false, "NO_WORKSPACE_BOUND")
        val target = resolveTargetFile(args.optString("path").trim(), roots)
            ?: return CodexDynamicTools.result(false, "PATH_OUTSIDE_WORKSPACE")
        if (isSensitivePath(target) || !target.isFile) return CodexDynamicTools.result(false, "FILE_NOT_DELETABLE")
        val relPath = relativeToRoots(target, roots)
        // Deleting files always asks in ASK & AUTO_REVIEW; only FULL_ACCESS auto-runs.
        val approved = requireApprovalIfNeeded(
            run = run,
            source = source,
            toolName = "kiyori_fs_delete",
            category = "files_delete",
            title = "删除工作区文件",
            preview = "${args.optString("explanation").ifBlank { "删除文件" }}\n目标: $relPath",
            targetPath = relPath,
            autoApproveInAutoReview = false,
        )
        if (!approved) return denied()
        val deleted = withContext(Dispatchers.IO) { target.delete() }
        return CodexDynamicTools.result(deleted, JSONObject().put("deleted", deleted).put("path", relPath).toString())
    }

    // endregion

    // region Terminal, Web, Memory, Plan, Image, Extensions

    private suspend fun handleTerminalExec(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
        if (isExplicitlyForbidden("execute_in_terminal_session")) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        val command = args.optString("command").trim()
        val chatScopedDefault = "codex_${run.chatId.replace(Regex("[^A-Za-z0-9]"), "").take(8).ifBlank { "main" }}"
        val sessionName = args.optString("sessionName").trim().ifBlank { chatScopedDefault }
        val primaryTerminalDir = resolveBoundRoots(run.plan).firstOrNull()?.binding?.terminalPath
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

        return withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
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
            val sessionId = extractSessionId(createRes.result.toString()) ?: sessionName
            val execRes = toolHandler.executeTool(
                AITool(
                    name = "execute_in_terminal_session",
                    parameters = listOf(
                        ToolParameter("session_id", sessionId),
                        ToolParameter("command", command),
                    ),
                ),
            )
            val resultStr = execRes.result.toString().trim()
            val errorStr = execRes.error?.trim().orEmpty()
            val output = when {
                execRes.success -> resultStr
                errorStr.isNotEmpty() && resultStr.isNotEmpty() && resultStr != errorStr -> "$errorStr\n$resultStr"
                errorStr.isNotEmpty() -> errorStr
                else -> resultStr.ifEmpty { "Command execution failed" }
            }
            CodexDynamicTools.result(execRes.success, output)
        }
    }

    suspend fun diagnoseSearchProviders(): List<HostProviderDiagnostic> = withContext(Dispatchers.IO) {
        ensureDefaultToolsRegistered()
        val candidates = listOf(
            Triple("openai_web_search", "openai_web_search:openai_search", "OpenAI 搜索扩展"),
            Triple("deepseek_web_search", "deepseek_web_search:deepseek_search", "DeepSeek 搜索扩展"),
            Triple("various_search", "various_search:search_web", "多引擎聚合搜索（various_search）"),
        )
        candidates.map { (pkg, tool, title) -> diagnosePackageTool(pkg, tool, title) }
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

    private suspend fun handleWebSearch(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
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
            val params = if (diag.providerId == "various_search") {
                listOf(ToolParameter("query", query), ToolParameter("includeLinks", "true"))
            } else {
                listOf(ToolParameter("query", query))
            }
            val res = toolHandler.executeTool(AITool(name = diag.toolName, parameters = params))
            val text = if (res.success) res.result.toString() else (res.error ?: res.result.toString())
            CodexDynamicTools.result(res.success, text)
        }
    }

    private suspend fun handleVisitWeb(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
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

    private suspend fun handleMemorySearch(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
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
            val semantic = runCatching { repo.searchMemories(query = query) }.getOrDefault(emptyList())
            val exact = runCatching { repo.findMemoriesByTitle(query) }.getOrDefault(emptyList())
            val merged = (exact + semantic)
                .distinctBy { it.uuid }
                .filter { MemoryCognitivePolicy.isAiEnabled(it) && it.contentType == "text/plain" }
                .take(5)
            val arr = JSONArray()
            merged.forEach { m ->
                arr.put(
                    JSONObject()
                        .put("title", m.title)
                        .put("content", m.content.take(2000)),
                )
            }
            CodexDynamicTools.result(true, arr.toString())
        }
    }

    private suspend fun handleMemorySave(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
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
            val created = MemoryRepository(appContext, profile).createMemory(
                title = title,
                content = content,
                contentType = "text/plain",
            )
            CodexDynamicTools.result(true, JSONObject().put("saved", true).put("title", created?.title ?: title).toString())
        }
    }

    private suspend fun handlePlanUpdate(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val goal = args.optString("goal").trim()
        val tasksJson = args.optString("tasksJson").trim()
        if (goal.isNotEmpty()) {
            runCatching { workspaceRepo.setGoal(run.chatId, goal) }
        }
        if (tasksJson.isNotEmpty()) {
            val drafts = runCatching {
                val arr = JSONArray(tasksJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("title").ifBlank { obj.optString("step") }.trim()
                        if (title.isEmpty()) continue
                        val statusStr = obj.optString("status", "pending").lowercase()
                        val status = when (statusStr) {
                            "completed", "done" -> ChatTaskStatus.DONE
                            "in_progress", "inprogress", "running" -> ChatTaskStatus.IN_PROGRESS
                            "blocked" -> ChatTaskStatus.BLOCKED
                            "cancelled", "canceled", "skipped" -> ChatTaskStatus.SKIPPED
                            else -> ChatTaskStatus.PENDING
                        }
                        add(ChatTaskDraft(title = title, status = status))
                    }
                }
            }.getOrDefault(emptyList())
            if (drafts.isNotEmpty()) {
                runCatching { workspaceRepo.replaceTasks(run.chatId, drafts, author = PlanAuthor.AI) }
            }
        }
        CodexDynamicTools.result(true, """{"synced":true}""")
    }

    private suspend fun handleImageGenerate(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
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

    private suspend fun handleListExtensions(run: AdmittedRun, args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        ensureDefaultToolsRegistered()
        val filter = args.optString("filter").trim().lowercase()
        val cursor = args.optInt("cursor", 0).coerceAtLeast(0)
        val limit = args.optInt("limit", 25).coerceIn(1, 50)
        val allNames = toolHandler.getAllToolNames()
        val forbidden = allNames.filter { isExplicitlyForbidden(it) }.toSet() + run.plan.characterForbiddenTools
        val visible = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = allNames,
            permissionPreset = run.plan.permissionPreset,
            forbiddenTools = forbidden,
            enabledGroups = run.plan.enabledTools,
        ).filter { name ->
            filter.isEmpty() || name.lowercase().contains(filter)
        }
        val page = visible.drop(cursor).take(limit)
        val arr = JSONArray()
        for (name in page) {
            arr.put(
                JSONObject()
                    .put("toolId", name)
                    .put("source", if (':' in name) name.substringBefore(':') else "kiyori_builtin")
                    .put("summary", runCatching { toolHandler.getToolDescription(name) }.getOrDefault(name).take(120)),
            )
        }
        val nextCursor = cursor + page.size
        val hasMore = nextCursor < visible.size
        CodexDynamicTools.result(
            true,
            JSONObject()
                .put("tools", arr)
                .put("returned", page.size)
                .put("totalVisible", visible.size)
                .put("hasMore", hasMore)
                .apply { if (hasMore) put("nextCursor", nextCursor) }
                .toString(),
        )
    }

    private suspend fun handleCallExtension(run: AdmittedRun, source: FundingRef.ChatGptPlan, args: JSONObject): JSONObject {
        val targetTool = args.optString("toolName").trim()
        if (targetTool.isEmpty()) return CodexDynamicTools.result(false, "MISSING_TOOL_NAME")
        if (isExplicitlyForbidden(targetTool) || targetTool.lowercase() in run.plan.characterForbiddenTools) {
            return CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
        }
        // Listing and execution share the exact same catalog visibility rule: never bypass disabled groups.
        val visibleNow = withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
            val allNames = toolHandler.getAllToolNames()
            val forbidden = allNames.filter { isExplicitlyForbidden(it) }.toSet() + run.plan.characterForbiddenTools
            EngineToolCatalog.filterVisibleExtensionNames(
                allToolNames = allNames,
                permissionPreset = run.plan.permissionPreset,
                forbiddenTools = forbidden,
                enabledGroups = run.plan.enabledTools,
            )
        }
        if (targetTool !in visibleNow) {
            return CodexDynamicTools.result(
                false,
                "EXTENSION_NOT_IN_VISIBLE_CATALOG: 工具 $targetTool 未在当前会话可见目录中，不能经通用入口绕过权限调用。",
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
                    val encoded = when (rawVal) {
                        null, JSONObject.NULL -> ""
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
            title = "调用 Kiyori 工具 · $targetTool",
            preview = paramsJson.ifBlank { "(无参数)" }.take(600),
            autoApproveInAutoReview = targetTool in AUTO_REVIEW_SAFE_EXTENSIONS,
        )
        if (!approved) return denied()

        return withContext(Dispatchers.IO) {
            ensureDefaultToolsRegistered()
            if (isExplicitlyForbidden(targetTool)) {
                return@withContext CodexDynamicTools.result(false, "TOOL_FORBIDDEN_BY_POLICY")
            }
            val res = toolHandler.executeTool(AITool(name = targetTool, parameters = params))
            val text = if (res.success) res.result.toString() else (res.error ?: res.result.toString())
            CodexDynamicTools.result(res.success, text)
        }
    }

    // endregion

    // region Permission & Security Guards

    private suspend fun isExplicitlyForbidden(toolName: String): Boolean =
        runCatching { permissionSystem.getToolPermissionOverride(toolName) == PermissionLevel.FORBID }.getOrDefault(false)

    private suspend fun requireApprovalIfNeeded(
        run: AdmittedRun,
        source: FundingRef.ChatGptPlan,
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
        if (!needsPrompt) return authorized(source) && CodexConnectionPlugin.accepts(connection(), run.plan, toolName)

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
            if (!authorized(source) || isExplicitlyForbidden(toolName) ||
                !CodexConnectionPlugin.accepts(connection(), run.plan, toolName)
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

    private data class ResolvedRoot(
        val binding: CodexWorkspaceRoot,
        val hostDir: File,
    )

    private fun resolveBoundRoots(plan: com.kiyori.capability.engines.TurnPlan): List<ResolvedRoot> {
        val rawBindings = if (plan.workspaceBindings.isNotEmpty()) {
            plan.workspaceBindings
        } else {
            plan.workspaceRoots.map {
                CodexWorkspaceRoot(displayPath = it, hostPath = it, terminalPath = it, environment = "android")
            }
        }
        return rawBindings.mapNotNull { b ->
            val f = File(b.hostPath)
            if (f.isAbsolute && f.isDirectory) {
                runCatching { ResolvedRoot(b, f.canonicalFile) }.getOrNull()
            } else {
                null
            }
        }.distinctBy { it.hostDir.path }
    }

    private fun resolveTargetFile(rawPath: String, roots: List<ResolvedRoot>): File? {
        if (roots.isEmpty()) return null
        val cleaned = rawPath.trim().replace('\\', '/')
        val emulatedRoot = PRootMountMapping.currentEmulatedStoragePath()
        val normalizedInput = when {
            cleaned == "/sdcard" -> emulatedRoot
            cleaned.startsWith("/sdcard/") -> emulatedRoot + cleaned.removePrefix("/sdcard")
            else -> cleaned
        }

        val candidate = when {
            normalizedInput.isEmpty() || normalizedInput == "." -> roots.first().hostDir
            normalizedInput.startsWith("/") -> {
                // Support both Linux/display absolute paths (e.g. /root/myproject/foo.txt) and
                // direct Android host absolute paths inside any bound root.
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
            else -> File(roots.first().hostDir, normalizedInput)
        }
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val inside = roots.any { root ->
            canonical.path == root.hostDir.path || canonical.path.startsWith(root.hostDir.path + File.separator)
        }
        return if (inside) canonical else null
    }

    private fun relativeToRoots(file: File, roots: List<ResolvedRoot>): String {
        val canonical = runCatching { file.canonicalFile }.getOrDefault(file)
        for (root in roots) {
            if (canonical.path == root.hostDir.path) return root.hostDir.name
            if (canonical.path.startsWith(root.hostDir.path + File.separator)) {
                val rel = canonical.relativeTo(root.hostDir).path.replace('\\', '/')
                return if (roots.size == 1) rel else "${root.hostDir.name}/$rel"
            }
        }
        return canonical.name
    }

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
        private const val MAX_READ_FILE_BYTES = 2 * 1024 * 1024L
        private val IGNORED_DIRS = setOf(".git", ".gradle", "build", "node_modules", ".cxx", ".venv", "__pycache__")
        private val MUTATING_OR_EXEC_TOOLS = setOf(
            "kiyori_propose_patch",
            "kiyori_fs_edit",
            "kiyori_fs_write",
            "kiyori_fs_delete",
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
