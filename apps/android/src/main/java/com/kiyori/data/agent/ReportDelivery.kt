package com.kiyori.data.agent

import com.kiyori.data.audit.ConversationAuditRedactor
import com.kiyori.runtime.tools.builtin.standard.managedSha256
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable

internal const val MAX_REPORTS = 8

/** 归属于该任务的已验收报告。未核实记录先落库，写后中断时只能核对明确的目标。 */
@Serializable
data class ReportDelivery(
    val name: String, val reportRun: String, val planVersion: Int, val rootId: String,
    val sha: String, val startedAt: Long, val verifiedAt: Long? = null, val fileId: String? = null,
) {
    init {
        require(validReportName(name) && reportRun.isNotBlank() && planVersion > 0)
        require(sha.length == 64 && rootId.length == 64 && (fileId == null || fileId.length == 64))
    }
}

internal val AgentTask.hasDelivery get() =
    phase == TaskPhase.COMPLETED && (plan.artifactDigest != null || !plan.comparison?.deliveries.isNullOrEmpty())

internal fun validReportName(name: String) = name.length in 4..100 && name.endsWith(".md", true) &&
    name == name.trim() && name.first().isLetterOrDigit() &&
    name.all { it.isLetterOrDigit() || it in " _-." } &&
    name.toByteArray().size <= 240 && ConversationAuditRedactor.redactText(name).replacementCount == 0

internal data class ReportLabels(
    val title: String, val question: String, val sources: String, val kinds: List<String>,
    val missing: String, val reviewed: String, val edited: String,
)

internal class ReportPreview private constructor(
    val window: ComparisonWindow, val name: String, val markdown: String,
) {
    companion object {
        fun create(window: ComparisonWindow, name: String, labels: ReportLabels): ReportPreview {
            val task = window.task
            val plan = task.plan
            val comparison = checkNotNull(plan.comparison)
            require(task.phase == TaskPhase.COMPLETED && plan.next == null && validReportName(name))
            require(plan.environment.isNullOrBlank() || plan.environment.equals("android", true))
            requireNotNull(plan.workspace)
            EvidenceProtocol.validate(window.quotes, window.findings)
            val markdown = buildString {
                // 所有外来文本都进入独立的缩进代码块，围栏、HTML、图片和链接没有 Markdown 语义。
                fun literal(input: String) {
                    sourceCheck(ConversationAuditRedactor.redactText(input).replacementCount == 0 &&
                        !Regex("""(?:(?<![A-Za-z])[A-Za-z]:[\\/]|\\\\|(?:^|[^\w/:])/(?:[^/\s]+/)|/(?:storage|sdcard|data|mnt)/)""").containsMatchIn(input) &&
                        input.none { it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }, SourceIssue.SENSITIVE)
                    input.lineSequence().forEach { appendLine("    $it") }
                    appendLine()
                }
                appendLine("# " + labels.title + " · v" + plan.planVersion)
                appendLine()
                appendLine("## " + labels.question)
                appendLine()
                literal(plan.goal)
                appendLine("## " + labels.sources)
                appendLine()
                comparison.sources.forEachIndexed { index, ref ->
                    literal("AB"[index] + " · " + ref.relativePath + " · L" + ref.first + "–" + ref.last +
                        "\n" + java.time.Instant.ofEpochMilli(ref.observedAt) + "\nSHA-256 " + ref.rawSha)
                }
                for (kind in FindingKind.entries) {
                    val items = window.findings.filter { it.kind == kind }
                    if (items.isEmpty()) continue
                    appendLine("## " + labels.kinds[kind.ordinal])
                    appendLine()
                    for (item in items) {
                        literal(item.conclusion)
                        listOf(item.a, item.b).forEachIndexed { side, id ->
                            if (id.isEmpty()) {
                                appendLine("AB"[side] + " · " + labels.missing)
                                appendLine()
                            } else {
                                val quote = window.quotes.single { it.id == id }
                                appendLine(quote.id + " · L" + quote.first + "–" + quote.last)
                                appendLine()
                                literal(quote.text)
                            }
                        }
                        appendLine("---")
                        appendLine()
                    }
                }
                appendLine(labels.reviewed)
                if (comparison.edits != null) appendLine(labels.edited)
            }
            require(markdown.toByteArray().size <= SOURCE_BYTES)
            return ReportPreview(window, name, markdown)
        }
    }
}

internal class ReportTarget(workspace: String, name: String) {
    val path = sourcePath(workspace, name)
    val root: Path = path.parent

    init { require(validReportName(name) && root == java.io.File(workspace).toPath()) }

    fun identity(): String {
        val attrs = verifiedAttributes(root)
        sourceCheck(attrs.isDirectory)
        return sha256Of(entryIdentity(root, attrs).toByteArray())
    }

    fun requireNew() {
        if (!Files.notExists(path, NOFOLLOW_LINKS)) throw FileAlreadyExistsException(path.fileName.toString())
    }

    // 独占创建只保证不覆盖。写入、摘要复核、Room 登记之间均可能中断，绝不自动清理或重写。
    suspend fun write(bytes: ByteArray, rootId: String, allowed: suspend () -> Boolean): String {
        sourceCheck(bytes.size in 1..SOURCE_BYTES, SourceIssue.SIZE)
        sourceCheck(allowed(), SourceIssue.ACCESS)
        currentCoroutineContext().ensureActive()
        sourceCheck(identity() == rootId)
        val fileId = FileChannel.open(path, WRITE, CREATE_NEW, NOFOLLOW_LINKS).use { channel ->
            val opened = verifiedAttributes(path)
            sourceCheck(opened.isRegularFile && identity() == rootId)
            val data = ByteBuffer.wrap(bytes)
            while (data.hasRemaining()) {
                currentCoroutineContext().ensureActive()
                check(channel.write(data) > 0)
            }
            channel.force(true)
            sourceCheck(identity() == rootId && entryIdentity(path, opened) == entryIdentity(path, verifiedAttributes(path)))
            sha256Of(entryIdentity(path, opened).toByteArray())
        }
        sourceCheck(allowed(), SourceIssue.ACCESS)
        return fileId
    }

    suspend fun matches(record: ReportDelivery, allowed: suspend () -> Boolean): Boolean {
        sourceCheck(allowed(), SourceIssue.ACCESS)
        sourceCheck(record.name == path.fileName.toString() && identity() == record.rootId)
        val before = verifiedAttributes(path)
        sourceCheck(before.isRegularFile && before.size() in 1L..SOURCE_BYTES.toLong())
        if (record.fileId != null) sourceCheck(sha256Of(entryIdentity(path, before).toByteArray()) == record.fileId)
        val context = currentCoroutineContext()
        val sha = managedSha256(path, { context.ensureActive() }, SOURCE_BYTES.toLong())
        sourceCheck(identity() == record.rootId &&
            com.kiyori.runtime.tools.builtin.standard.sameEntry(before, verifiedAttributes(path)))
        sourceCheck(allowed(), SourceIssue.ACCESS)
        return sha == record.sha
    }
}
