package com.kiyori.feature.chat.details

import android.content.Context
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.github.difflib.DiffUtils
import com.github.difflib.patch.DeltaType
import com.kiyori.capability.engines.FileRead
import com.kiyori.capability.engines.WorkspaceMutationOutcome
import com.kiyori.capability.engines.canEditFileRead
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.data.engines.WorkspaceMutationCoordinator
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.system.Terminal
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val previousRelativePath: String? = null,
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
    val unverifiedCount: Int = 0,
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
    val beforeRead: FileRead = FileRead.ExpectedAbsent,
    val afterRead: FileRead = FileRead.ExpectedAbsent,
    val canRevertBaseline: Boolean = false,
    val diffSkippedReason: String? = null,
) {
    val baseDigestForEdit: String?
        get() = (afterRead as? FileRead.Text)?.digest

    val preserveBomForEdit: Boolean
        get() = (afterRead as? FileRead.Text)?.hasUtf8Bom ?: false

    val lineEndingForEdit: String
        get() = (afterRead as? FileRead.Text)?.lineEnding ?: "\n"
}

internal data class GitCommandOutcome(
    val success: Boolean,
    val summary: String,
    val output: String,
    val preStagedOutsideSelection: List<String> = emptyList(),
)

private const val TAG = "WorkspaceChangesEngine"
private const val MAX_INLINE_DIFF_BYTES = 256 * 1024
private const val MAX_DIFF_TOTAL_LINES = 4_000
private const val MAX_DIFF_LINE_LENGTH = 8_192
private const val MAX_GIT_OUTPUT_BYTES = 2 * 1024 * 1024
private const val GIT_TIMEOUT_MS = 25_000L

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
        val isSaf = com.kiyori.platform.storage.WorkspaceEnvironment.isSafBookmark(normalizedEnv, workspacePath)
        val canProbeGit = !isSaf && (isLinux || File(workspacePath, ".git").exists())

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
            canInitGit = isLinux,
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
        val branchRes = runGit(workspacePath, workspaceEnv, "git rev-parse --abbrev-ref HEAD")
        val branch = if (branchRes.exitCode == 0) branchRes.output.trim().ifBlank { "HEAD" } else "HEAD"

        val aheadBehindRaw = runGit(workspacePath, workspaceEnv, "git rev-list --left-right --count @{u}...HEAD")
        val (behind, ahead) = if (aheadBehindRaw.exitCode == 0) {
            val parts = aheadBehindRaw.output.trim().split(Regex("\\s+"))
            (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
        } else {
            0 to 0
        }

        // Safely quote %(refname:short) so sh never misparses parentheses.
        val branchesRaw = runGit(workspacePath, workspaceEnv, "git branch --format='%(refname:short)'")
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

        // Use lossless NUL-delimited (-z) machine-readable Git output so spaces, quotes,
        // arrows (" -> "), tabs, and newlines in paths are never corrupted.
        val statusZ = runGitBinarySafe(workspacePath, workspaceEnv, "git status --porcelain=v1 -z -uall")
        if (statusZ.exitCode != 0) {
            return WorkspaceChangesSnapshot(
                mode = ChangesEngineMode.GIT,
                workspacePath = workspacePath,
                workspaceEnv = workspaceEnv,
                canInitGit = false,
                gitInfo = GitRepositoryInfo(branch, ahead, behind, branches, worktrees),
                files = emptyList(),
                auditTouchedPaths = auditPaths,
                diagnosticMessage = "Git 状态读取失败（退出码 ${statusZ.exitCode}），未将结果视作无变更。",
            )
        }
        val unstagedStatZ = runGitBinarySafe(workspacePath, workspaceEnv, "git diff --numstat -z")
        val stagedStatZ = runGitBinarySafe(workspacePath, workspaceEnv, "git diff --cached --numstat -z")

        val stats = mergeGitNumstats(
            if (unstagedStatZ.exitCode == 0) parseGitNumstatZ(unstagedStatZ.bytes) else emptyMap(),
            if (stagedStatZ.exitCode == 0) parseGitNumstatZ(stagedStatZ.bytes) else emptyMap(),
        )
        val parsedItems = parseGitPorcelainStatusZ(statusZ.bytes, workspacePath, stats)

        // Avoid eagerly reading full contents of every untracked file during directory scan;
        // only count bounded small local untracked files (<= 128 KiB, max 40 files) to keep UI responsive.
        var counted = 0
        val files = parsedItems.map { item ->
            if (item.untracked && item.addedLines == 0 && item.deletedLines == 0 && counted < 40) {
                counted++
                val read = readWorkspaceTyped(item.absolutePath, workspaceEnv, maxBytes = 128 * 1024, expectAbsent = false)
                if (read is FileRead.Text) {
                    val lineCount = if (read.value.isEmpty()) 0 else read.value.replace("\r\n", "\n").split('\n').size
                    item.copy(addedLines = lineCount)
                } else {
                    item
                }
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
        val afterRead: FileRead = if (file.kind == ChangedFileKind.DELETED) {
            FileRead.ExpectedAbsent
        } else {
            readWorkspaceTyped(
                path = file.absolutePath,
                workspaceEnv = workspaceEnv,
                maxBytes = WorkspaceGrantStore.MAX_FILE_BYTES,
                expectAbsent = false,
            )
        }

        val beforeRead: FileRead = when (mode) {
            ChangesEngineMode.GIT -> {
                if (file.untracked || file.kind == ChangedFileKind.ADDED && file.previousRelativePath == null) {
                    FileRead.ExpectedAbsent
                } else {
                    val refPath = file.previousRelativePath ?: file.relativePath
                    val escaped = shellSingleQuote("HEAD:$refPath")
                    val res = runGitBinarySafe(workspacePath, workspaceEnv, "git show $escaped")
                    if (res.exitCode != 0) {
                        FileRead.Unavailable("GIT_SHOW_FAILED_${res.exitCode}")
                    } else if (res.bytes.size > WorkspaceGrantStore.MAX_FILE_BYTES) {
                        FileRead.TooLarge
                    } else if (WorkspaceGrantStore.looksBinary(res.bytes)) {
                        FileRead.Binary
                    } else {
                        val decoded = WorkspaceGrantStore.decodeUtf8Strict(res.bytes, stripBom = true)
                        decoded.fold(
                            onSuccess = { text ->
                                FileRead.Text(
                                    value = text,
                                    digest = WorkspaceGrantStore.sha256Hex(res.bytes),
                                    complete = true,
                                    byteLength = res.bytes.size.toLong(),
                                    hasUtf8Bom = WorkspaceGrantStore.hasUtf8Bom(res.bytes),
                                    lineEnding = if (text.contains("\r\n")) "\r\n" else "\n",
                                    endsWithNewline = text.endsWith("\n"),
                                )
                            },
                            onFailure = { FileRead.Unavailable("GIT_SHOW_INVALID_UTF8") },
                        )
                    }
                }
            }
            ChangesEngineMode.SNAPSHOT -> {
                val base = runCatching {
                    backupManager.readSessionBaselineText(workspacePath, workspaceEnv, chatId, file.relativePath)
                }.getOrNull()
                when {
                    base != null -> FileRead.Text(
                        value = base,
                        digest = WorkspaceGrantStore.sha256Hex(base.toByteArray(Charsets.UTF_8)),
                        complete = true,
                    )
                    file.kind == ChangedFileKind.ADDED -> FileRead.ExpectedAbsent
                    else -> FileRead.Unavailable("SNAPSHOT_BASELINE_UNAVAILABLE")
                }
            }
            ChangesEngineMode.UNBOUND -> FileRead.Unavailable("WORKSPACE_UNBOUND")
        }

        val beforeText = (beforeRead as? FileRead.Text)?.value.orEmpty()
        val afterText = (afterRead as? FileRead.Text)?.value.orEmpty()

        val canComputeDiff = (beforeRead is FileRead.Text || beforeRead is FileRead.ExpectedAbsent) &&
            (afterRead is FileRead.Text || afterRead is FileRead.ExpectedAbsent) &&
            beforeText.length + afterText.length <= MAX_INLINE_DIFF_BYTES

        val diffSkipReason: String? = when {
            beforeRead is FileRead.Binary || afterRead is FileRead.Binary -> "二进制文件无法按文本对比"
            beforeRead is FileRead.TooLarge || afterRead is FileRead.TooLarge -> "文件超出内联对比上限"
            beforeRead is FileRead.Unavailable -> "旧版本读取失败（${beforeRead.reasonCode}），已禁止基线还原"
            afterRead is FileRead.Unavailable -> "当前文件读取失败（${afterRead.reasonCode}），已禁止编辑覆盖"
            !canComputeDiff -> "差异内容过大，请直接打开文件查看"
            else -> null
        }

        val diffResult = if (diffSkipReason == null) {
            buildBoundedUnifiedDiffRows(beforeText, afterText)
        } else {
            BoundedDiffRows(emptyList(), skippedReason = diffSkipReason)
        }

        val isSaf = com.kiyori.platform.storage.WorkspaceEnvironment.isSafBookmark(workspaceEnv, workspacePath)
        val editable = canEditFileRead(
            now = afterRead,
            writable = !isSaf,
            deleted = file.kind == ChangedFileKind.DELETED,
        )
        val canRevertBaseline = when {
            mode == ChangesEngineMode.UNBOUND -> false
            file.untracked -> false // Untracked delete is a separate destructive action, not baseline revert!
            else -> beforeRead is FileRead.Text
        }

        LoadedFileDiff(
            file = file,
            beforeText = beforeText,
            afterText = afterText,
            diffRows = diffResult.rows,
            isBinaryOrLarge = diffSkipReason != null || diffResult.skippedReason != null,
            editable = editable,
            beforeRead = beforeRead,
            afterRead = afterRead,
            canRevertBaseline = canRevertBaseline,
            diffSkippedReason = diffSkipReason ?: diffResult.skippedReason,
        )
    }

    /**
     * Baseline-verified manual file save. Refuses to overwrite if the file changed externally
     * since the editor loaded it, preserving BOM and CRLF/LF convention.
     */
    suspend fun saveEditedFileVerified(
        workspaceEnv: String?,
        file: ChangedFileItem,
        newContent: String,
        expectedBaseDigest: String?,
        preserveBom: Boolean = false,
        lineEnding: String = "\n",
    ): WorkspaceMutationOutcome = withContext(Dispatchers.IO) {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        val isLinux = com.kiyori.platform.storage.WorkspaceEnvironment.isLinux(normalizedEnv)
        val isSaf = com.kiyori.platform.storage.WorkspaceEnvironment.isSafBookmark(normalizedEnv, file.absolutePath)
        if (expectedBaseDigest.isNullOrBlank()) {
            return@withContext WorkspaceMutationOutcome.Rejected("MISSING_VERIFIED_BASELINE")
        }
        if (!isLinux && !isSaf) {
            return@withContext WorkspaceMutationCoordinator.writeVerifiedManualEdit(
                targetFile = File(file.absolutePath),
                expectedBaseDigest = expectedBaseDigest,
                newText = newContent,
                preserveBom = preserveBom,
                lineEnding = lineEnding,
            )
        }
        // Linux/SAF path: verify current digest before writing via AIToolHandler and read back after.
        val currentRead = readWorkspaceTyped(file.absolutePath, normalizedEnv, WorkspaceGrantStore.MAX_FILE_BYTES, false)
        val currentText = currentRead as? FileRead.Text
            ?: return@withContext WorkspaceMutationOutcome.Conflict("DISK_UNREADABLE")
        if (currentText.digest != expectedBaseDigest) {
            return@withContext WorkspaceMutationOutcome.Conflict("FILE_MODIFIED_EXTERNALLY")
        }
        val params = buildList {
            add(ToolParameter("path", file.absolutePath))
            add(ToolParameter("content", newContent))
            if (!normalizedEnv.isNullOrBlank()) add(ToolParameter("environment", normalizedEnv))
        }
        val result = toolHandler.executeTool(AITool("write_file", params))
        if (!result.success) {
            return@withContext WorkspaceMutationOutcome.Conflict("WRITEBACK_FAILED")
        }
        val verifyRead = readWorkspaceTyped(file.absolutePath, normalizedEnv, WorkspaceGrantStore.MAX_FILE_BYTES, false)
        val verified = verifyRead as? FileRead.Text
            ?: return@withContext WorkspaceMutationOutcome.Uncertain("POST_WRITE_READBACK_UNAVAILABLE")
        WorkspaceMutationOutcome.Applied(
            verifiedDigest = verified.digest,
            sizeBytes = verified.byteLength,
            fileGeneration = System.currentTimeMillis(),
        )
    }

    suspend fun saveEditedFile(
        workspaceEnv: String?,
        file: ChangedFileItem,
        newContent: String,
        expectedBaseDigest: String? = null,
        preserveBom: Boolean = false,
        lineEnding: String = "\n",
    ): Boolean {
        val digest = expectedBaseDigest ?: return false
        return saveEditedFileVerified(workspaceEnv, file, newContent, digest, preserveBom, lineEnding) is WorkspaceMutationOutcome.Applied
    }

    /**
     * Separates working-tree restore (`git checkout --`) from unstaging (`git reset HEAD --`)
     * and untracked deletion so staged content is never silently destroyed.
     */
    suspend fun unstageFile(
        workspacePath: String,
        workspaceEnv: String?,
        file: ChangedFileItem,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val qPath = shellSingleQuote(file.relativePath)
        val res = runGit(workspacePath, workspaceEnv, "git reset HEAD -- $qPath")
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "已取消暂存 ${file.relativePath}" else "取消暂存失败",
            output = res.output,
        )
    }

    suspend fun revertFile(
        mode: ChangesEngineMode,
        chatId: String?,
        workspacePath: String,
        workspaceEnv: String?,
        file: ChangedFileItem,
        allowDeleteUntracked: Boolean = false,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        when (mode) {
            ChangesEngineMode.GIT -> {
                if (file.untracked) {
                    if (!allowDeleteUntracked) {
                        return@withContext GitCommandOutcome(
                            success = false,
                            summary = "未跟踪文件需使用明确的删除确认操作，已阻止静默删除。",
                            output = "",
                        )
                    }
                    val params = buildList {
                        add(ToolParameter("path", file.absolutePath))
                        if (!normalizedEnv.isNullOrBlank()) add(ToolParameter("environment", normalizedEnv))
                    }
                    val res = toolHandler.executeTool(AITool("delete_file", params))
                    GitCommandOutcome(
                        success = res.success,
                        summary = if (res.success) "已删除未跟踪文件 ${file.relativePath}" else "删除未跟踪文件失败",
                        output = res.error.orEmpty(),
                    )
                } else {
                    val qPath = shellSingleQuote(file.relativePath)
                    // Restore working tree from index instead of wiping staged changes with `checkout HEAD`.
                    val cmd = if (file.staged) "git restore --worktree -- $qPath" else "git checkout -- $qPath"
                    val res = runGit(workspacePath, workspaceEnv, cmd)
                    GitCommandOutcome(
                        success = res.exitCode == 0,
                        summary = if (res.exitCode == 0) "已还原工作区 ${file.relativePath}" else "还原工作区失败",
                        output = res.output,
                    )
                }
            }
            ChangesEngineMode.SNAPSHOT -> {
                val ok = backupManager.revertFileToSessionBaseline(workspacePath, workspaceEnv, chatId, file.relativePath)
                GitCommandOutcome(
                    success = ok,
                    summary = if (ok) "已恢复 ${file.relativePath}" else "快照基线不可用，未修改文件",
                    output = "",
                )
            }
            ChangesEngineMode.UNBOUND -> GitCommandOutcome(false, "工作区未绑定", "")
        }
    }

    suspend fun listStagedPaths(workspacePath: String, workspaceEnv: String?): List<String> = withContext(Dispatchers.IO) {
        val res = runGitBinarySafe(workspacePath, workspaceEnv, "git diff --cached --name-only -z")
        if (res.exitCode != 0) return@withContext emptyList()
        splitNulStrings(res.bytes).filter { it.isNotEmpty() }
    }

    suspend fun initGitRepository(workspacePath: String, workspaceEnv: String?): GitCommandOutcome =
        withContext(Dispatchers.IO) {
            val res = runGit(workspacePath, workspaceEnv, "git init")
            GitCommandOutcome(
                success = res.exitCode == 0,
                summary = if (res.exitCode == 0) "Git 仓库初始化成功" else "Git 仓库初始化失败",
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
            return@withContext GitCommandOutcome(false, "分支名无效", "")
        }
        val cmd = if (createNew) {
            "git checkout -b ${shellSingleQuote(trimmed)}"
        } else {
            "git checkout ${shellSingleQuote(trimmed)}"
        }
        val res = runGit(workspacePath, workspaceEnv, cmd)
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "已切换到 $trimmed" else "切换分支失败",
            output = res.output,
        )
    }

    /**
     * Checks existing staged index entries before committing so unrelated pre-staged files
     * are never silently bundled into the commit unless explicitly confirmed (`includePreStaged = true`).
     */
    suspend fun commitFiles(
        workspacePath: String,
        workspaceEnv: String?,
        relativePaths: List<String>,
        message: String,
        includePreStaged: Boolean = false,
    ): GitCommandOutcome = withContext(Dispatchers.IO) {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) {
            return@withContext GitCommandOutcome(false, "提交说明不能为空", "")
        }
        if (relativePaths.isEmpty()) {
            return@withContext GitCommandOutcome(false, "请至少选择一个文件", "")
        }
        val selectedSet = relativePaths.toSet()
        val alreadyStaged = listStagedPaths(workspacePath, workspaceEnv)
        val outside = alreadyStaged.filter { it !in selectedSet }
        if (outside.isNotEmpty() && !includePreStaged) {
            return@withContext GitCommandOutcome(
                success = false,
                summary = "暂存区已有 ${outside.size} 个未选中的文件，为防止夹带提交已暂停，请确认提交范围。",
                output = "",
                preStagedOutsideSelection = outside,
            )
        }
        val pathArgs = relativePaths.joinToString(" ") { shellSingleQuote(it) }
        val stageRes = runGit(workspacePath, workspaceEnv, "git add -- $pathArgs")
        if (stageRes.exitCode != 0) {
            return@withContext GitCommandOutcome(false, "暂存文件失败", stageRes.output)
        }
        val commitRes = runGit(workspacePath, workspaceEnv, "git commit -m ${shellSingleQuote(cleanMsg)}")
        GitCommandOutcome(
            success = commitRes.exitCode == 0,
            summary = if (commitRes.exitCode == 0) "已提交 ${relativePaths.size} 个文件" else "Git 提交失败",
            output = commitRes.output,
        )
    }

    suspend fun push(workspacePath: String, workspaceEnv: String?): GitCommandOutcome = withContext(Dispatchers.IO) {
        val res = runGit(workspacePath, workspaceEnv, "git push")
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "推送成功" else "推送失败",
            output = res.output,
        )
    }

    suspend fun pull(workspacePath: String, workspaceEnv: String?): GitCommandOutcome = withContext(Dispatchers.IO) {
        val res = runGit(workspacePath, workspaceEnv, "git pull --ff-only")
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "拉取成功" else "拉取失败",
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
            return@withContext GitCommandOutcome(false, "Worktree 路径必须是合法的绝对路径", "")
        }
        if (cleanBranch.isEmpty() || cleanBranch.any { it.isWhitespace() || it.isISOControl() }) {
            return@withContext GitCommandOutcome(false, "分支名无效", "")
        }
        val cmd = "git worktree add -b ${shellSingleQuote(cleanBranch)} ${shellSingleQuote(cleanPath)}"
        val res = runGit(workspacePath, workspaceEnv, cmd)
        GitCommandOutcome(
            success = res.exitCode == 0,
            summary = if (res.exitCode == 0) "已创建 Worktree：$cleanPath" else "创建 Worktree 失败",
            output = res.output,
        )
    }

    private suspend fun readWorkspaceTyped(
        path: String,
        workspaceEnv: String?,
        maxBytes: Long,
        expectAbsent: Boolean,
    ): FileRead {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        val isLinux = com.kiyori.platform.storage.WorkspaceEnvironment.isLinux(normalizedEnv)
        val isSaf = com.kiyori.platform.storage.WorkspaceEnvironment.isSafBookmark(normalizedEnv, path)
        if (!isLinux && !isSaf) {
            return WorkspaceMutationCoordinator.readLocalFileTyped(
                file = File(path),
                maxBytes = maxBytes,
                expectAbsent = expectAbsent,
            )
        }
        val params = buildList {
            add(ToolParameter("path", path))
            if (!normalizedEnv.isNullOrBlank()) add(ToolParameter("environment", normalizedEnv))
        }
        val result = runCatching { toolHandler.executeTool(AITool("read_file_full", params)) }.getOrNull()
            ?: return FileRead.Unavailable("TOOL_EXEC_FAILED")
        if (!result.success) {
            val err = result.error.orEmpty()
            return if (expectAbsent && (err.contains("not found", ignoreCase = true) || err.contains("does not exist", ignoreCase = true))) {
                FileRead.ExpectedAbsent
            } else {
                FileRead.Unavailable("READ_TOOL_FAILED")
            }
        }
        val data = result.result as? FileContentData ?: return FileRead.Unavailable("UNEXPECTED_CONTENT_TYPE")
        val content = data.content
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.size > maxBytes) return FileRead.TooLarge
        if (WorkspaceGrantStore.looksBinary(bytes)) return FileRead.Binary
        return FileRead.Text(
            value = content,
            digest = WorkspaceGrantStore.sha256Hex(bytes),
            complete = true,
            byteLength = bytes.size.toLong(),
            hasUtf8Bom = false,
            lineEnding = if (content.contains("\r\n")) "\r\n" else "\n",
            endsWithNewline = content.endsWith("\n"),
        )
    }

    private data class ShellExecResult(val exitCode: Int, val output: String)
    private data class BinaryExecResult(val exitCode: Int, val bytes: ByteArray)

    private suspend fun runGit(workspacePath: String, workspaceEnv: String?, command: String): ShellExecResult {
        val isLinux = workspaceEnv.equals("linux", ignoreCase = true)
        return if (isLinux) {
            runGitInLinuxTerminal(workspacePath, command)
        } else {
            runGitLocally(workspacePath, command)
        }
    }

    private suspend fun runGitBinarySafe(workspacePath: String, workspaceEnv: String?, command: String): BinaryExecResult {
        val isLinux = workspaceEnv.equals("linux", ignoreCase = true)
        return if (!isLinux) {
            runGitLocallyBytes(workspacePath, command)
        } else {
            // Wrap stdout in base64 inside Linux PTY so NUL bytes, tabs, spaces, and UTF-8
            // survive PTY line disciplines losslessly, while capturing git's true exit status.
            val b64Cmd = "out=\$($command 2>/dev/null | base64 | tr -d '\\r\\n'); rc=\$?; printf '__KIYORI_B64__%s__END__' \"\$out\"; exit \$rc"
            val res = runGitInLinuxTerminal(workspacePath, b64Cmd)
            if (res.exitCode != 0) {
                return BinaryExecResult(res.exitCode, ByteArray(0))
            }
            val start = res.output.indexOf("__KIYORI_B64__")
            val end = res.output.indexOf("__END__", startIndex = (start + 14).coerceAtLeast(0))
            if (start < 0 || end < 0) {
                return BinaryExecResult(-1, ByteArray(0))
            }
            val payload = res.output.substring(start + 14, end).replace(Regex("\\s+"), "")
            val decoded = runCatching { Base64.getDecoder().decode(payload) }.getOrNull()
                ?: return BinaryExecResult(-1, ByteArray(0))
            BinaryExecResult(0, decoded)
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
                val fullCmd = "cd -- ${shellSingleQuote(workspacePath)} && $command"
                withTimeout(GIT_TIMEOUT_MS) {
                    val buffer = StringBuilder()
                    var completed = false
                    var observedExitCode: Int? = null
                    terminal.executeCommandFlow(sessionId, fullCmd).collect { ev ->
                        if (ev.outputChunk.isNotEmpty() && buffer.length < MAX_GIT_OUTPUT_BYTES) {
                            val remain = (MAX_GIT_OUTPUT_BYTES - buffer.length).coerceAtLeast(0)
                            buffer.append(ev.outputChunk.take(remain))
                        }
                        if (ev.isCompleted) {
                            completed = true
                            observedExitCode = ev.exitCode
                        }
                    }
                    if (!completed || observedExitCode == null) {
                        ShellExecResult(-1, "TERMINAL_NO_EXIT_CODE")
                    } else {
                        ShellExecResult(observedExitCode!!, buffer.toString())
                    }
                }
            } finally {
                runCatching { terminal.closeSession(sessionId) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never log raw git commands containing commit messages or paths.
            KiyoriLogger.e(TAG, "Linux git command failed (${e.javaClass.simpleName})")
            ShellExecResult(-1, e.javaClass.simpleName)
        }
    }

    private fun runGitLocally(workspacePath: String, command: String): ShellExecResult {
        val res = runGitLocallyBytes(workspacePath, "$command 2>&1")
        return ShellExecResult(res.exitCode, String(res.bytes, Charsets.UTF_8))
    }

    private fun runGitLocallyBytes(workspacePath: String, command: String): BinaryExecResult {
        var process: Process? = null
        return try {
            process = ProcessBuilder("sh", "-c", "cd -- ${shellSingleQuote(workspacePath)} && $command")
                .redirectErrorStream(false)
                .start()
            val stdoutOut = ByteArrayOutputStream()
            val stderrOut = ByteArrayOutputStream()
            val p = process
            val outThread = Thread {
                runCatching {
                    val buf = ByteArray(8192)
                    p.inputStream.use { inp ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            if (stdoutOut.size() < MAX_GIT_OUTPUT_BYTES) {
                                val allow = minOf(n, MAX_GIT_OUTPUT_BYTES - stdoutOut.size())
                                stdoutOut.write(buf, 0, allow)
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                runCatching {
                    val buf = ByteArray(4096)
                    p.errorStream.use { err ->
                        while (true) {
                            val n = err.read(buf)
                            if (n <= 0) break
                            if (stderrOut.size() < 64 * 1024) {
                                stderrOut.write(buf, 0, minOf(n, 64 * 1024 - stderrOut.size()))
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }

            val exited = p.waitFor(GIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!exited) {
                runCatching { p.inputStream.close() }
                runCatching { p.errorStream.close() }
                runCatching { p.destroyForcibly() }
                outThread.join(1_000L)
                errThread.join(1_000L)
                return BinaryExecResult(-1, "GIT_COMMAND_TIMEOUT".toByteArray(Charsets.UTF_8))
            }
            outThread.join(2_000L)
            errThread.join(2_000L)
            BinaryExecResult(p.exitValue(), stdoutOut.toByteArray())
        } catch (e: Exception) {
            runCatching { process?.destroyForcibly() }
            BinaryExecResult(-1, e.javaClass.simpleName.toByteArray(Charsets.UTF_8))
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

internal fun splitNulStrings(bytes: ByteArray): List<String> {
    if (bytes.isEmpty()) return emptyList()
    val result = mutableListOf<String>()
    var start = 0
    for (i in bytes.indices) {
        if (bytes[i].toInt() == 0) {
            result += String(bytes, start, i - start, Charsets.UTF_8)
            start = i + 1
        }
    }
    if (start < bytes.size) {
        result += String(bytes, start, bytes.size - start, Charsets.UTF_8)
    }
    return result
}

/**
 * Parses `git diff --numstat -z` output, including NUL-delimited rename entries
 * (`added\tdeleted\t\0oldPath\0newPath\0`) and paths containing spaces, tabs, arrows, or newlines.
 */
internal fun parseGitNumstatZ(bytes: ByteArray): Map<String, Pair<Int, Int>> {
    val tokens = splitNulStrings(bytes)
    val map = LinkedHashMap<String, Pair<Int, Int>>()
    var i = 0
    while (i < tokens.size) {
        val tok = tokens[i]
        if (tok.isEmpty()) {
            i++
            continue
        }
        val firstTab = tok.indexOf('\t')
        val secondTab = if (firstTab >= 0) tok.indexOf('\t', firstTab + 1) else -1
        if (firstTab < 0 || secondTab < 0) {
            i++
            continue
        }
        val added = tok.substring(0, firstTab).trim().toIntOrNull() ?: 0
        val deleted = tok.substring(firstTab + 1, secondTab).trim().toIntOrNull() ?: 0
        val inlinePath = tok.substring(secondTab + 1)
        val resolvedPath = if (inlinePath.isEmpty()) {
            // Rename/copy entry in -z mode: next two NUL tokens are oldPath, then newPath.
            val newPath = tokens.getOrNull(i + 2).orEmpty()
            i += 3
            newPath
        } else {
            i += 1
            inlinePath
        }
        if (resolvedPath.isNotEmpty()) {
            val prev = map[resolvedPath] ?: (0 to 0)
            map[resolvedPath] = (prev.first + added) to (prev.second + deleted)
        }
    }
    return map
}

/**
 * Parses `git status --porcelain=v1 -z -uall` output losslessly.
 * In `-z` mode, rename (`R`) and copy (`C`) entries emit `XY newPath\0oldPath\0`
 * (destination FIRST, source SECOND).
 */
internal fun parseGitPorcelainStatusZ(
    bytes: ByteArray,
    workspacePath: String,
    numstats: Map<String, Pair<Int, Int>>,
): List<ChangedFileItem> {
    val tokens = splitNulStrings(bytes)
    val items = mutableListOf<ChangedFileItem>()
    var i = 0
    while (i < tokens.size) {
        val rec = tokens[i]
        i++
        if (rec.length < 4 || rec[2] != ' ') continue
        val x = rec[0]
        val y = rec[1]
        val path = rec.substring(3)
        if (path.isEmpty()) continue
        val isRenameOrCopy = x == 'R' || y == 'R' || x == 'C' || y == 'C'
        val prevPath = if (isRenameOrCopy && i < tokens.size) {
            tokens[i].also { i++ }
        } else {
            null
        }
        val untracked = x == '?' && y == '?'
        val kind = when {
            untracked || x == 'A' || y == 'A' -> ChangedFileKind.ADDED
            x == 'D' || y == 'D' -> ChangedFileKind.DELETED
            x == 'R' || y == 'R' -> ChangedFileKind.RENAMED
            else -> ChangedFileKind.MODIFIED
        }
        val (added, deleted) = numstats[path] ?: (0 to 0)
        items += ChangedFileItem(
            relativePath = path,
            absolutePath = joinWorkspacePath(workspacePath, path),
            kind = kind,
            addedLines = added,
            deletedLines = deleted,
            staged = x != ' ' && x != '?',
            untracked = untracked,
            previousRelativePath = prevPath,
        )
    }
    return items.sortedBy { it.relativePath }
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

internal data class BoundedDiffRows(
    val rows: List<DiffLineRow>,
    val skippedReason: String? = null,
)

internal fun buildBoundedUnifiedDiffRows(
    beforeText: String,
    afterText: String,
    contextLines: Int = 3,
): BoundedDiffRows {
    val oldLines = if (beforeText.isEmpty()) emptyList() else beforeText.replace("\r\n", "\n").split('\n')
    val newLines = if (afterText.isEmpty()) emptyList() else afterText.replace("\r\n", "\n").split('\n')
    if (oldLines.size + newLines.size > MAX_DIFF_TOTAL_LINES) {
        return BoundedDiffRows(emptyList(), "行数过多（${oldLines.size} → ${newLines.size} 行），已跳过内联差异计算")
    }
    if (oldLines.any { it.length > MAX_DIFF_LINE_LENGTH } || newLines.any { it.length > MAX_DIFF_LINE_LENGTH }) {
        return BoundedDiffRows(emptyList(), "存在超长单行，已跳过内联差异计算")
    }
    return BoundedDiffRows(buildUnifiedDiffRows(beforeText, afterText, contextLines))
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
