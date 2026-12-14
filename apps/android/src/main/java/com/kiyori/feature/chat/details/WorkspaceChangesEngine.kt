package com.kiyori.feature.chat.details

import android.content.Context
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.github.difflib.DiffUtils
import com.github.difflib.patch.DeltaType
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.system.Terminal
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal enum class ChangedFileKind {
    ADDED,
    MODIFIED,
    DELETED,
    RENAMED,
}

internal enum class ChangesEngineMode {
    UNBOUND,
    GIT,
    SNAPSHOT,
}

internal data class ChangedFileItem(
    val relativePath: String,
    val absolutePath: String,
    val kind: ChangedFileKind,
    val addedLines: Int,
    val deletedLines: Int,
    val staged: Boolean = false,
    val untracked: Boolean = false,
)

internal data class GitWorktreeEntry(
    val path: String,
    val branch: String,
    val headShort: String,
    val isCurrent: Boolean,
)

internal data class GitRepositoryInfo(
    val branch: String,
    val ahead: Int,
    val behind: Int,
    val branches: List<String>,
    val worktrees: List<GitWorktreeEntry>,
)

internal data class WorkspaceChangesSnapshot(
    val mode: ChangesEngineMode,
    val workspacePath: String?,
    val workspaceEnv: String?,
    val canInitGit: Boolean,
    val gitInfo: GitRepositoryInfo?,
    val files: List<ChangedFileItem>,
    val auditTouchedPaths: List<String> = emptyList(),
    val diagnosticMessage: String? = null,
) {
    val totalAdded: Int get() = files.sumOf { it.addedLines }
    val totalDeleted: Int get() = files.sumOf { it.deletedLines }
}

internal enum class DiffLineKind {
    CONTEXT,
    ADDED,
    DELETED,
    HUNK_HEADER,
}

internal data class DiffLineRow(
    val kind: DiffLineKind,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val text: String,
)

internal data class LoadedFileDiff(
    val file: ChangedFileItem,
    val beforeText: String,
    val afterText: String,
    val diffRows: List<DiffLineRow>,
    val isBinaryOrLarge: Boolean,
    val editable: Boolean,
)

internal data class GitCommandOutcome(
    val success: Boolean,
    val summary: String,
    val output: String,
)

private const val TAG = "WorkspaceChangesEngine"
private const val MAX_INLINE_DIFF_BYTES = 256 * 1024

internal class WorkspaceChangesEngine(private val context: Context) {
    private val appContext = context.applicationContext
    private val toolHandler by lazy { AIToolHandler.getInstance(appContext) }
    private val backupManager by lazy { WorkspaceBackupManager.getInstance(appContext) }

    suspend fun loadSnapshot(
        chatId: String?,
        workspacePath: String?,
        workspaceEnv: String?,
        auditEvents: List<ConversationAuditEventEntity>,
    ): WorkspaceChangesSnapshot = withContext(Dispatchers.IO) {
        val auditPaths = extractAuditTouchedPaths(auditEvents)
        if (workspacePath.isNullOrBlank()) {
            return@withContext WorkspaceChangesSnapshot(
                mode = ChangesEngineMode.UNBOUND,
                workspacePath = null,
                workspaceEnv = null,
                canInitGit = false,
                gitInfo = null,
                files = emptyList(),
                auditTouchedPaths = auditPaths,
            )
        }

        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        val isLinux = com.kiyori.platform.storage.WorkspaceEnvironment.isLinux(normalizedEnv)
        val isRemoteSsh = com.kiyori.platform.storage.WorkspaceEnvironment.isRemoteSsh(normalizedEnv)
        val isSaf = com.kiyori.platform.storage.WorkspaceEnvironment.isSafBookmark(normalizedEnv, workspacePath)
        val canProbeGit = !isSaf && (isLinux || isRemoteSsh || File(workspacePath, ".git").exists())

        if (canProbeGit) {
            val gitProbe = runGit(workspacePath, normalizedEnv, "git rev-parse --is-inside-work-tree")
            if (gitProbe.exitCode == 0 && gitProbe.output.trim().equals("true", ignoreCase = true)) {
                return@withContext loadGitSnapshot(workspacePath, normalizedEnv, auditPaths)
            }
        }

        // 非 Git 工作区：自动降级为 WorkspaceBackupManager 快照追踪模式（Android/Linux/SAF 全覆盖）
        val sessionChanges = runCatching {
            backupManager.previewSessionChanges(workspacePath, normalizedEnv, chatId)
        }.onFailure { err ->
            KiyoriLogger.e(TAG, "Failed to load session snapshot changes", err)
        }.getOrDefault(emptyList())

        val files = sessionChanges.map { change ->
            ChangedFileItem(
                relativePath = change.path,
                absolutePath = joinWorkspacePath(workspacePath, change.path),
                kind = when (change.changeType) {
                    WorkspaceBackupManager.ChangeType.ADDED -> ChangedFileKind.ADDED
                    WorkspaceBackupManager.ChangeType.DELETED -> ChangedFileKind.DELETED
                    WorkspaceBackupManager.ChangeType.MODIFIED -> ChangedFileKind.MODIFIED
                },
                addedLines = change.addedLines,
                deletedLines = change.deletedLines,
            )
        }

        WorkspaceChangesSnapshot(
            mode = ChangesEngineMode.SNAPSHOT,
            workspacePath = workspacePath,
            workspaceEnv = normalizedEnv,
            canInitGit = isLinux || isRemoteSsh,
            gitInfo = null,
            files = files,
            auditTouchedPaths = auditPaths,
        )
    }

    private suspend fun loadGitSnapshot(
        workspacePath: String,
        workspaceEnv: String?,
        auditPaths: List<String>,
    ): WorkspaceChangesSnapshot {
        val branch = runGit(workspacePath, workspaceEnv, "git rev-parse --abbrev-ref HEAD")
            .output.trim().ifBlank { "HEAD" }

        val aheadBehindRaw = runGit(workspacePath, workspaceEnv, "git rev-list --left-right --count @{u}...HEAD")
        val (behind, ahead) = if (aheadBehindRaw.exitCode == 0) {
            val parts = aheadBehindRaw.output.trim().split(Regex("\\s+"))
            (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
        } else {
            0 to 0
        }

        val branchesRaw = runGit(workspacePath, workspaceEnv, "git branch --format=%(refname:short)")
        val branches = if (branchesRaw.exitCode == 0) {
            branchesRaw.output.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()
        } else {
            listOf(branch)
        }

        val worktreesRaw = runGit(workspacePath, workspaceEnv, "git worktree list --porcelain")
        val worktrees = if (worktreesRaw.exitCode == 0) {
            parseGitWorktrees(worktreesRaw.output, currentWorkspacePath = workspacePath)
        } else {
            emptyList()
        }

        val statusRaw = runGit(workspacePath, workspaceEnv, "git status --porcelain=v1 -uall")
        val unstagedStatRaw = runGit(workspacePath, workspaceEnv, "git diff --numstat")
        val stagedStatRaw = runGit(workspacePath, workspaceEnv, "git diff --cached --numstat")

        val stats = mergeGitNumstats(
            parseGitNumstat(unstagedStatRaw.output),
            parseGitNumstat(stagedStatRaw.output),
        )
        val parsedItems = parseGitPorcelainStatus(statusRaw.output, workspacePath, stats)

        // 未跟踪新文件补充真实行数统计
        val files = parsedItems.map { item ->
            if (item.untracked && item.addedLines == 0 && item.deletedLines == 0) {
                val text = readWorkspaceText(item.absolutePath, workspaceEnv)
                val lineCount = if (text.isNullOrEmpty()) 0 else text.replace("\r\n", "\n").split('\n').size
                item.copy(addedLines = lineCount)
            } else {
                item
            }
        }

        return WorkspaceChangesSnapshot(
            mode = ChangesEngineMode.GIT,
            workspacePath = workspacePath,
            workspaceEnv = workspaceEnv,
            canInitGit = false,
            gitInfo = GitRepositoryInfo(
                branch = branch,
                ahead = ahead,
                behind = behind,
                branches = branches,
                worktrees = worktrees,
            ),
            files = files,
            auditTouchedPaths = auditPaths,
        )
    }

    suspend fun loadFileDiff(
        mode: ChangesEngineMode,
        chatId: String?,
        workspacePath: String,
        workspaceEnv: String?,
        file: ChangedFileItem,
    ): LoadedFileDiff = withContext(Dispatchers.IO) {
        val afterText = if (file.kind == ChangedFileKind.DELETED) {
            ""
        } else {
            readWorkspaceText(file.absolutePath, workspaceEnv).orEmpty()
        }

        val beforeText = when (mode) {
            ChangesEngineMode.GIT -> {
                if (file.untracked) {
                    ""
                } else {
                    val escaped = shellSingleQuote("HEAD:${file.relativePath}")
                    val res = runGit(workspacePath, workspaceEnv, "git show $escaped")
                    if (res.exitCode == 0) res.output else ""
                }
            }
            ChangesEngineMode.SNAPSHOT -> {
                backupManager.readSessionBaselineText(workspacePath, workspaceEnv, chatId, file.relativePath).orEmpty()
            }
            ChangesEngineMode.UNBOUND -> ""
        }

        val isBinaryOrLarge =
            beforeText.length + afterText.length > MAX_INLINE_DIFF_BYTES ||
                beforeText.indexOf('\u0000') >= 0 ||
                afterText.indexOf('\u0000') >= 0

        val diffRows = if (isBinaryOrLarge) emptyList() else buildUnifiedDiffRows(beforeText, afterText)
        LoadedFileDiff(
            file = file,
            beforeText = beforeText,
            afterText = afterText,
            diffRows = diffRows,
            isBinaryOrLarge = isBinaryOrLarge,
            editable = !isBinaryOrLarge && file.kind != ChangedFileKind.DELETED,
        )
    }

    suspend fun saveEditedFile(
        workspaceEnv: String?,
        file: ChangedFileItem,
        newContent: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        val params = buildList {
            add(ToolParameter("path", file.absolutePath))
            add(ToolParameter("content", newContent))
            if (!normalizedEnv.isNullOrBlank()) add(ToolParameter("environment", normalizedEnv))
        }
        val result = toolHandler.executeTool(AITool("write_file", params))
        result.success
    }

    suspend fun revertFile(
        mode: ChangesEngineMode,
        chatId: String?,
        workspacePath: String,
        workspaceEnv: String?,
        file: ChangedFileItem,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        when (mode) {
            ChangesEngineMode.GIT -> {
                if (file.untracked) {
                    val params = buildList {
                        add(ToolParameter("path", file.absolutePath))
                        if (!normalizedEnv.isNullOrBlank()) add(ToolParameter("environment", normalizedEnv))
                    }
                    val res = toolHandler.executeTool(AITool("delete_file", params))
                    GitCommandOutcome(
                        success = res.success,
                        summary = if (res.success) "Removed untracked file" else "Failed to remove file",
                        output = res.error.orEmpty(),
                    )
                } else {
                    val qPath = shellSingleQuote(file.relativePath)
                    val res = runGit(workspacePath, workspaceEnv, "git checkout HEAD -- $qPath")
                    GitCommandOutcome(
                        success = res.exitCode == 0,
                        summary = if (res.exitCode == 0) "Reverted ${file.relativePath}" else "git checkout failed",
                        output = res.output,
                    )
                }
            }
            ChangesEngineMode.SNAPSHOT -> {
                val ok = backupManager.revertFileToSessionBaseline(workspacePath, workspaceEnv, chatId, file.relativePath)
                GitCommandOutcome(
                    success = ok,
                    summary = if (ok) "Restored ${file.relativePath}" else "Snapshot baseline unavailable",
                    output = "",
                )
            }
            ChangesEngineMode.UNBOUND -> GitCommandOutcome(false, "Workspace not bound", "")
        }
    }

    suspend fun initGitRepository(workspacePath: String, workspaceEnv: String?): GitCommandOutcome =
        withContext(Dispatchers.IO) {
            val res = runGit(workspacePath, workspaceEnv, "git init")
            GitCommandOutcome(
                success = res.exitCode == 0,
                summary = if (res.exitCode == 0) "git init succeeded" else "git init failed",
                output = res.output,
            )
        }

    suspend fun checkoutBranch(
        workspacePath: String,
        workspaceEnv: String?,
        branchName: String,
        createNew: Boolean,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val trimmed = branchName.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            return@withContext GitCommandOutcome(false, "Invalid branch name", "")
        }
        val cmd = if (createNew) {
            "git checkout -b ${shellSingleQuote(trimmed)}"
        } else {
            "git checkout ${shellSingleQuote(trimmed)}"
        }
        val res = runGit(workspacePath, workspaceEnv, cmd)
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "Switched to $trimmed" else "Branch switch failed",
            output = res.output,
        )
    }

    suspend fun commitFiles(
        workspacePath: String,
        workspaceEnv: String?,
        relativePaths: List<String>,
        message: String,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) {
            return@withContext GitCommandOutcome(false, "Commit message cannot be empty", "")
        }
        if (relativePaths.isEmpty()) {
            return@withContext GitCommandOutcome(false, "Select at least one file to commit", "")
        }
        val pathArgs = relativePaths.joinToString(" ") { shellSingleQuote(it) }
        val stageRes = runGit(workspacePath, workspaceEnv, "git add -- $pathArgs")
        if (stageRes.exitCode != 0) {
            return@withContext GitCommandOutcome(false, "git add failed", stageRes.output)
        }
        val commitRes = runGit(workspacePath, workspaceEnv, "git commit -m ${shellSingleQuote(cleanMsg)}")
        GitCommandOutcome(
            success = commitRes.exitCode == 0,
            summary = if (commitRes.exitCode == 0) "Committed ${relativePaths.size} file(s)" else "git commit failed",
            output = commitRes.output,
        )
    }

    suspend fun push(workspacePath: String, workspaceEnv: String?): GitCommandOutcome = withContext(Dispatchers.IO) {
        val res = runGit(workspacePath, workspaceEnv, "git push")
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "git push succeeded" else "git push failed",
            output = res.output,
        )
    }

    suspend fun pull(workspacePath: String, workspaceEnv: String?): GitCommandOutcome = withContext(Dispatchers.IO) {
        val res = runGit(workspacePath, workspaceEnv, "git pull --ff-only")
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "git pull succeeded" else "git pull failed",
            output = res.output,
        )
    }

    suspend fun createWorktree(
        workspacePath: String,
        workspaceEnv: String?,
        targetPath: String,
        branchName: String,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val cleanPath = targetPath.trim()
        val cleanBranch = branchName.trim()
        if (!cleanPath.startsWith("/") || cleanPath.contains("..")) {
            return@withContext GitCommandOutcome(false, "Worktree path must be a valid absolute path", "")
        }
        if (cleanBranch.isEmpty() || cleanBranch.any { it.isWhitespace() || it.isISOControl() }) {
            return@withContext GitCommandOutcome(false, "Invalid worktree branch name", "")
        }
        val cmd = "git worktree add -b ${shellSingleQuote(cleanBranch)} ${shellSingleQuote(cleanPath)}"
        val res = runGit(workspacePath, workspaceEnv, cmd)
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "Created worktree at $cleanPath" else "git worktree add failed",
            output = res.output,
        )
    }

    private suspend fun readWorkspaceText(path: String, workspaceEnv: String?): String? {
        val params = buildList {
            add(ToolParameter("path", path))
            if (!workspaceEnv.isNullOrBlank()) add(ToolParameter("environment", workspaceEnv))
        }
        val result = runCatching { toolHandler.executeTool(AITool("read_file_full", params)) }.getOrNull()
        val data = result?.takeIf { it.success }?.result as? FileContentData
        return data?.content
    }

    private data class ShellExecResult(val exitCode: Int, val output: String)

    private suspend fun runGit(workspacePath: String, workspaceEnv: String?, command: String): ShellExecResult {
        val isLinux = workspaceEnv.equals("linux", ignoreCase = true)
        return if (isLinux) {
            runGitInLinuxTerminal(workspacePath, command)
        } else {
            runGitLocally(workspacePath, command)
        }
    }

    private suspend fun runGitInLinuxTerminal(workspacePath: String, command: String): ShellExecResult {
        return try {
            val terminal = Terminal.getInstance(appContext)
            if (!terminal.initialize()) {
                return ShellExecResult(-1, "Linux terminal environment is not initialized.")
            }
            val sessionId = terminal.createSession(title = "kiyori-git", workingDirectory = workspacePath)
            try {
                val fullCmd = "cd -- ${shellSingleQuote(workspacePath)} && $command 2>&1"
                val finalEvent = withTimeout(25_000L) {
                    val buffer = StringBuilder()
                    var lastCode = 0
                    terminal.executeCommandFlow(sessionId, fullCmd).collect { ev ->
                        if (ev.outputChunk.isNotEmpty()) buffer.append(ev.outputChunk)
                        if (ev.isCompleted) lastCode = ev.exitCode ?: 0
                    }
                    ShellExecResult(lastCode, buffer.toString())
                }
                finalEvent
            } finally {
                runCatching { terminal.closeSession(sessionId) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "Linux git command failed: $command", e)
            ShellExecResult(-1, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun runGitLocally(workspacePath: String, command: String): ShellExecResult {
        return try {
            val process = ProcessBuilder("sh", "-c", "cd -- ${shellSingleQuote(workspacePath)} && $command 2>&1")
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            ShellExecResult(code, output)
        } catch (e: Exception) {
            ShellExecResult(-1, e.message ?: "Local git unavailable")
        }
    }
}

internal fun shellSingleQuote(raw: String): String =
    "'${raw.replace("'", "'\"'\"'")}'"

internal fun joinWorkspacePath(root: String, relative: String): String {
    val cleanRoot = root.trimEnd('/')
    val cleanRel = relative.trimStart('/')
    return "$cleanRoot/$cleanRel"
}

internal fun parseGitNumstat(output: String): Map<String, Pair<Int, Int>> {
    val map = LinkedHashMap<String, Pair<Int, Int>>()
    output.lineSequence().forEach { line ->
        val parts = line.split('\t')
        if (parts.size >= 3) {
            val added = parts[0].trim().toIntOrNull() ?: 0
            val deleted = parts[1].trim().toIntOrNull() ?: 0
            val path = parts.drop(2).joinToString("\t").trim()
            if (path.isNotEmpty()) {
                val prev = map[path] ?: (0 to 0)
                map[path] = (prev.first + added) to (prev.second + deleted)
            }
        }
    }
    return map
}

internal fun mergeGitNumstats(
    a: Map<String, Pair<Int, Int>>,
    b: Map<String, Pair<Int, Int>>,
): Map<String, Pair<Int, Int>> {
    val merged = LinkedHashMap<String, Pair<Int, Int>>(a)
    for ((k, v) in b) {
        val prev = merged[k] ?: (0 to 0)
        merged[k] = (prev.first + v.first) to (prev.second + v.second)
    }
    return merged
}

internal fun parseGitPorcelainStatus(
    output: String,
    workspacePath: String,
    numstats: Map<String, Pair<Int, Int>>,
): List<ChangedFileItem> {
    val items = mutableListOf<ChangedFileItem>()
    output.lineSequence().forEach { rawLine ->
        if (rawLine.length < 4) return@forEach
        val x = rawLine[0]
        val y = rawLine[1]
        val pathSegment = rawLine.substring(3).trim()
        if (pathSegment.isEmpty()) return@forEach
        val resolvedPath = if (pathSegment.contains(" -> ")) {
            pathSegment.substringAfter(" -> ").trim().removeSurrounding("\"")
        } else {
            pathSegment.removeSurrounding("\"")
        }
        val untracked = x == '?' && y == '?'
        val kind = when {
            untracked || x == 'A' || y == 'A' -> ChangedFileKind.ADDED
            x == 'D' || y == 'D' -> ChangedFileKind.DELETED
            x == 'R' || y == 'R' -> ChangedFileKind.RENAMED
            else -> ChangedFileKind.MODIFIED
        }
        val (added, deleted) = numstats[resolvedPath] ?: (0 to 0)
        items += ChangedFileItem(
            relativePath = resolvedPath,
            absolutePath = joinWorkspacePath(workspacePath, resolvedPath),
            kind = kind,
            addedLines = added,
            deletedLines = deleted,
            staged = x != ' ' && x != '?',
            untracked = untracked,
        )
    }
    return items.sortedBy { it.relativePath }
}

internal fun parseGitWorktrees(output: String, currentWorkspacePath: String): List<GitWorktreeEntry> {
    val normalizedCurrent = currentWorkspacePath.trimEnd('/')
    val entries = mutableListOf<GitWorktreeEntry>()
    var path: String? = null
    var head = ""
    var branch = ""

    fun flush() {
        val p = path?.takeIf { it.isNotBlank() } ?: return
        entries += GitWorktreeEntry(
            path = p,
            branch = branch.ifBlank { "(detached)" },
            headShort = head.take(7),
            isCurrent = p.trimEnd('/') == normalizedCurrent,
        )
        path = null
        head = ""
        branch = ""
    }

    output.lineSequence().forEach { line ->
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> flush()
            trimmed.startsWith("worktree ") -> {
                flush()
                path = trimmed.removePrefix("worktree ").trim()
            }
            trimmed.startsWith("HEAD ") -> head = trimmed.removePrefix("HEAD ").trim()
            trimmed.startsWith("branch ") -> {
                branch = trimmed.removePrefix("branch ").trim().removePrefix("refs/heads/")
            }
            trimmed == "detached" -> branch = "(detached)"
        }
    }
    flush()
    return entries
}

internal fun buildUnifiedDiffRows(
    beforeText: String,
    afterText: String,
    contextLines: Int = 3,
): List<DiffLineRow> {
    val oldLines = if (beforeText.isEmpty()) emptyList() else beforeText.replace("\r\n", "\n").split('\n')
    val newLines = if (afterText.isEmpty()) emptyList() else afterText.replace("\r\n", "\n").split('\n')
    val patch = DiffUtils.diff(oldLines, newLines)
    if (patch.deltas.isEmpty()) return emptyList()

    val rows = mutableListOf<DiffLineRow>()
    val deltas = patch.deltas
    var deltaIdx = 0
    while (deltaIdx < deltas.size) {
        // 合并距离较近的变更块为同一个 hunk
        val first = deltas[deltaIdx]
        var endIdx = deltaIdx
        while (endIdx + 1 < deltas.size) {
            val cur = deltas[endIdx]
            val next = deltas[endIdx + 1]
            val curEnd = cur.source.position + cur.source.lines.size
            if (next.source.position - curEnd <= contextLines * 2) {
                endIdx++
            } else {
                break
            }
        }
        val last = deltas[endIdx]
        val hunkOldStart = (first.source.position - contextLines).coerceAtLeast(0)
        val hunkOldEnd = (last.source.position + last.source.lines.size + contextLines).coerceAtMost(oldLines.size)
        val hunkNewStart = (first.target.position - contextLines).coerceAtLeast(0)
        val hunkNewEnd = (last.target.position + last.target.lines.size + contextLines).coerceAtMost(newLines.size)

        rows += DiffLineRow(
            kind = DiffLineKind.HUNK_HEADER,
            oldLineNumber = null,
            newLineNumber = null,
            text = "@@ -${hunkOldStart + 1},${(hunkOldEnd - hunkOldStart).coerceAtLeast(0)} +${hunkNewStart + 1},${(hunkNewEnd - hunkNewStart).coerceAtLeast(0)} @@",
        )

        var oldPos = hunkOldStart
        var newPos = hunkNewStart
        for (i in deltaIdx..endIdx) {
            val d = deltas[i]
            while (oldPos < d.source.position) {
                rows += DiffLineRow(DiffLineKind.CONTEXT, oldPos + 1, newPos + 1, oldLines[oldPos])
                oldPos++
                newPos++
            }
            when (d.type) {
                DeltaType.DELETE -> {
                    d.source.lines.forEach { line ->
                        rows += DiffLineRow(DiffLineKind.DELETED, oldPos + 1, null, line)
                        oldPos++
                    }
                }
                DeltaType.INSERT -> {
                    d.target.lines.forEach { line ->
                        rows += DiffLineRow(DiffLineKind.ADDED, null, newPos + 1, line)
                        newPos++
                    }
                }
                DeltaType.CHANGE -> {
                    d.source.lines.forEach { line ->
                        rows += DiffLineRow(DiffLineKind.DELETED, oldPos + 1, null, line)
                        oldPos++
                    }
                    d.target.lines.forEach { line ->
                        rows += DiffLineRow(DiffLineKind.ADDED, null, newPos + 1, line)
                        newPos++
                    }
                }
                else -> Unit
            }
        }
        while (oldPos < hunkOldEnd && newPos < hunkNewEnd) {
            rows += DiffLineRow(DiffLineKind.CONTEXT, oldPos + 1, newPos + 1, oldLines[oldPos])
            oldPos++
            newPos++
        }
        deltaIdx = endIdx + 1
    }
    return rows
}

internal fun extractAuditTouchedPaths(events: List<ConversationAuditEventEntity>): List<String> {
    val pathRegex = Regex("""(/[A-Za-z0-9._\-/]+)""")
    val out = LinkedHashSet<String>()
    events.asSequence()
        .filter { it.category == "TOOL" }
        .forEach { event ->
            pathRegex.findAll(event.summary).forEach { match ->
                val candidate = match.groupValues[1]
                if (candidate.length >= 4 && candidate.count { it == '/' } >= 2) {
                    out += candidate
                }
            }
        }
    return out.take(20)
}
