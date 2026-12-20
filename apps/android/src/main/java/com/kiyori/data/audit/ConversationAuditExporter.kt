package com.kiyori.data.audit

import android.content.Context
import com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

sealed interface ConversationAuditExportProgress {
    data object Preparing : ConversationAuditExportProgress
    data class Verifying(val completed: Int, val total: Int) : ConversationAuditExportProgress
    data object Writing : ConversationAuditExportProgress
    data object Publishing : ConversationAuditExportProgress
}

data class ConversationAuditExportResult(
    val file: File,
    val format: ConversationAuditExportFormat,
    val cutoffEventId: String?,
    val eventCount: Int,
)

class ConversationAuditExportRecordingException(val exportedFile: File, cause: Exception) :
    IllegalStateException("Export file was created but its audit completion could not be recorded", cause)

enum class ConversationAuditExportFormat {
    AI_DIAGNOSTICS_MARKDOWN,
    COMPLETE_AUDIT_PACKAGE,
}

/** 明文 AI 诊断 Markdown 与完整 `.kiyori-audit` 的唯一导出实现。 */
class ConversationAuditExporter(context: Context) {
    private val applicationContext = context.applicationContext
    private val repository = ConversationAuditRepository.from(applicationContext)
    private val archiveJson =
        Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = false
        }

    suspend fun export(
        chatId: String,
        format: ConversationAuditExportFormat =
            ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN,
        onProgress: (ConversationAuditExportProgress) -> Unit = {},
    ): ConversationAuditExportResult =
        exportMutex.withLock {
            withContext(Dispatchers.IO) {
                onProgress(ConversationAuditExportProgress.Preparing)
                val snapshot =
                    repository.createExportSnapshot(
                        chatId = chatId,
                        sealReason = "EXPORT_SNAPSHOT",
                        diagnosticsOnly = format == ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN,
                        onVerification = { checked, total ->
                            onProgress(ConversationAuditExportProgress.Verifying(checked, total))
                        },
                    )
                val exportDir = com.kiyori.platform.storage.KiyoriExportPreferences.directory(applicationContext, "conversation-audit")
                val timestamp =
                    SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT)
                        .format(Date(snapshot.exportedAt))
                val safeTitle =
                    ConversationAuditRedactor.redactText(snapshot.chat.title).value
                        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                        .trim()
                        .take(48)
                        .ifBlank { "conversation" }
                // 导入的聊天 ID 不一定是 UUID，不能把其中的路径分隔符拼入导出目标。
                val chatSuffix = ConversationAuditHasher.sha256(snapshot.chat.id.toByteArray(Charsets.UTF_8)).take(8)
                val baseName = "$timestamp-$safeTitle-$chatSuffix"
                val target =
                    when (format) {
                        ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN ->
                            File(exportDir, "$baseName-ai-diagnostics.md")
                        ConversationAuditExportFormat.COMPLETE_AUDIT_PACKAGE ->
                            File(exportDir, "$baseName-complete-audit.kiyori-audit")
                    }
                val context = currentCoroutineContext()
                context.ensureActive()
                onProgress(ConversationAuditExportProgress.Writing)
                val checkpoint = { context.ensureActive() }
                val beforePublish = {
                    context.ensureActive()
                    onProgress(ConversationAuditExportProgress.Publishing)
                }
                when (format) {
                    ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN ->
                        writeMarkdown(snapshot, target, checkpoint, beforePublish)
                    ConversationAuditExportFormat.COMPLETE_AUDIT_PACKAGE ->
                        writePackage(snapshot, target, checkpoint, beforePublish)
                }
                // The file is now visible. Cancellation may clean up a temporary, but must not
                // leave a published archive without its completion event and seal.
                withContext(NonCancellable) {
                    try {
                        repository.appendEvent(
                            ConversationAuditEventRequest(
                                chatId = chatId,
                                category = "IMPORT_EXPORT",
                                eventType = "AUDIT_EXPORTED",
                                preserveCompleteness = true,
                                actor = "USER",
                                summary =
                                    when (format) {
                                        ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN ->
                                            "已导出明文 AI 诊断 Markdown"
                                        ConversationAuditExportFormat.COMPLETE_AUDIT_PACKAGE ->
                                            "已导出完整签名审计包"
                                    },
                                completeness =
                                    ConversationAuditCompletenessStatus.valueOf(
                                        snapshot.audit.completenessStatus
                                    ),
                                payloads =
                                    listOf(
                                        ConversationAuditPayloadInput.text(
                                            label = "export_manifest",
                                            role = "metadata",
                                            value =
                                                JSONObject()
                                                    .put("file", target.name)
                                                    .put("format", format.name)
                                                    .put(
                                                        "cutoffEventId",
                                                        snapshot.cutoffEventId ?: JSONObject.NULL,
                                                    )
                                                    .put("eventCount", snapshot.events.size)
                                                    .toString(),
                                            mediaType = "application/json",
                                        )
                                    ),
                            )
                        )
                        repository.seal(chatId, reason = "AUDIT_EXPORTED")
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        throw ConversationAuditExportRecordingException(target, error)
                    }
                }
                ConversationAuditExportResult(
                    file = target,
                    format = format,
                    cutoffEventId = snapshot.cutoffEventId,
                    eventCount = snapshot.events.size,
                )
            }
        }

    private fun writePackage(
        snapshot: ConversationAuditExportSnapshot,
        target: File,
        checkpoint: () -> Unit,
        beforePublish: () -> Unit,
    ) {
        writeConversationAuditExportFile(target) { temporary ->
            FileOutputStream(temporary).use { output ->
                val zip = ZipOutputStream(output.buffered(64 * 1024)).apply { setLevel(Deflater.BEST_SPEED) }
                try {
                    zip.writeEntry("manifest.json", manifest(snapshot).toString(2))
                    zip.writeEntry(
                        "chat.json",
                        snapshot.toCredentialRedactedChatJson(archiveJson),
                    )
                    zip.writeAuditRecords(snapshot, archiveJson, checkpoint)
                    zip.writeEntry("integrity.json", integrity(snapshot).toString(2))
                    zip.writeEntry("redaction-report.json", redactionReport().toString(2))
                    snapshot.payloads
                        .toSortedMap()
                        .forEach { (payloadSha256, payload) ->
                            checkpoint()
                            zip.writeEntry(
                                ConversationAuditMarkdownRenderer.payloadPath(payloadSha256, payload),
                                requireNotNull(payload.bytes) { "Complete audit payload was omitted" },
                            )
                        }
                    checkpoint()
                    zip.finish()
                    zip.flush()
                    output.fd.sync()
                } finally {
                    zip.close()
                }
            }
            beforePublish()
        }
    }

    private fun writeMarkdown(
        snapshot: ConversationAuditExportSnapshot,
        target: File,
        checkpoint: () -> Unit,
        beforePublish: () -> Unit,
    ) {
        writeConversationAuditExportFile(target) { temporary ->
            FileOutputStream(temporary).use { output ->
                val writer = output.bufferedWriter(Charsets.UTF_8)
                ConversationAuditMarkdownRenderer.write(
                    snapshot, writer, inlinePayloads = true, externalShare = true, checkpoint = checkpoint,
                )
                checkpoint()
                writer.flush()
                output.fd.sync()
            }
            beforePublish()
        }
    }

    private fun manifest(snapshot: ConversationAuditExportSnapshot): JSONObject {
        val payloadIndex = JSONArray()
        snapshot.payloads.toSortedMap().forEach { (payloadSha256, payload) ->
            payloadIndex.put(
                JSONObject()
                    .put("payloadSha256", payloadSha256)
                    .put("path", ConversationAuditMarkdownRenderer.payloadPath(payloadSha256, payload))
                    .put("mediaType", payload.entity.mediaType)
                    .put("encoding", payload.entity.encoding)
                    .put("plainByteCount", payload.entity.plainByteCount)
            )
        }
        return JSONObject()
            .put("archiveType", "kiyori_conversation_audit")
            .put("formatVersion", 1)
            .put("chatId", snapshot.chat.id)
            .put("title", snapshot.chat.title)
            .put("exportedAt", snapshot.exportedAt)
            .put("cutoffEventId", snapshot.cutoffEventId ?: JSONObject.NULL)
            .put("cutoffSequenceNumber", snapshot.audit.lastSequenceNumber)
            .put("completenessStatus", snapshot.audit.completenessStatus)
            .put(
                "executionState",
                when (snapshot.audit.completenessStatus) {
                    ConversationAuditCompletenessStatus.IN_PROGRESS.name -> "IN_PROGRESS"
                    ConversationAuditCompletenessStatus.COMPLETE.name -> "TERMINAL"
                    else -> "TERMINAL_UNKNOWN"
                },
            )
            .put("eventCount", snapshot.events.size)
            .put("revisionCount", snapshot.revisions.size)
            .put("sealCount", snapshot.seals.size)
            .put("payloads", payloadIndex)
    }

    private fun integrity(snapshot: ConversationAuditExportSnapshot): JSONObject {
        val seals = JSONArray()
        snapshot.seals.forEach { seal ->
            seals.put(
                JSONObject()
                    .put("sealId", seal.sealId)
                    .put("sequenceNumber", seal.sequenceNumber)
                    .put("rootSha256", seal.rootSha256)
                    .put("signatureAlgorithm", seal.signatureAlgorithm)
                    .put("signatureBase64", seal.signatureBase64)
                    .put("publicKeyBase64", seal.publicKeyBase64)
                    .put("reason", seal.reason)
                    .put("createdAt", seal.createdAt)
            )
        }
        return JSONObject()
            .put("chainHeadSha256", snapshot.audit.chainHeadSha256)
            .put("lastSequenceNumber", snapshot.audit.lastSequenceNumber)
            .put("latestSealSequenceNumber", snapshot.audit.latestSealSequenceNumber)
            .put("seals", seals)
    }

    private fun redactionReport(): JSONObject =
        JSONObject()
            .put("policyVersion", 1)
            .put("credentialsPersisted", false)
            .put(
                "alwaysRedacted",
                JSONArray(
                    listOf(
                        "API Key",
                        "Authorization",
                        "Cookie",
                        "password",
                        "private key",
                        "access token",
                        "request signature",
                        "credential URL parameter",
                    )
                ),
            )
            .put(
                "note",
                "Signed payloads retain their original redacted bytes. Unsigned chat projections and readable timeline text are credential-redacted again at export; recognized patterns are covered, not arbitrary secrets.",
            )
            .put(
                "aiReviewMarkdown",
                "The AI diagnostics Markdown is UTF-8 plaintext, additionally pseudonymizes private paths and identity fields, and is not encrypted.",
            )

    private fun ZipOutputStream.writeEntry(
        path: String,
        content: String,
    ) {
        writeEntry(path, content.toByteArray(Charsets.UTF_8))
    }

    private fun ZipOutputStream.writeEntry(
        path: String,
        content: ByteArray,
    ) {
        require(!path.startsWith('/') && !path.contains("..")) {
            "Unsafe conversation audit ZIP entry: $path"
        }
        putNextEntry(ZipEntry(path))
        write(content)
        closeEntry()
    }

    private companion object {
        val exportMutex = Mutex()
    }
}

/** Each entry is streamed into the same ZIP. Closing the writer would close the entire archive. */
@OptIn(ExperimentalSerializationApi::class)
internal fun ZipOutputStream.writeAuditRecords(
    snapshot: ConversationAuditExportSnapshot,
    json: Json,
    checkpoint: () -> Unit,
) {
    checkpoint()
    putNextEntry(ZipEntry("audit.json"))
    val output = object : BufferedOutputStream(this, 32 * 1024) {
        override fun write(bytes: ByteArray, off: Int, len: Int) {
            checkpoint()
            super.write(bytes, off, len)
        }
    }
    json.encodeToStream(snapshot.toOperitArchivedConversationAudit(), output)
    output.flush()
    closeEntry()
    writeAuditText("timeline.md") { writer ->
        ConversationAuditMarkdownRenderer.write(
            snapshot, writer, inlinePayloads = false, externalShare = false, checkpoint = checkpoint,
        )
    }
    writeAuditText("events.jsonl") { writer ->
        for (event in snapshot.events) {
            checkpoint()
            val row = ConversationAuditMarkdownRenderer.eventJson(
                event = event,
                refs = snapshot.eventPayloads[event.eventId].orEmpty(),
            )
            writer.append(row.toString()).append('\n')
        }
    }
    writeAuditText("revisions.jsonl") { writer ->
        for (revision in snapshot.revisions) {
            checkpoint()
            val row = JSONObject()
                .put("revisionId", revision.revisionId)
                .put("chatId", revision.chatId)
                .put("messageTimestamp", revision.messageTimestamp)
                .put("variantIndex", revision.variantIndex)
                .put("revisionNumber", revision.revisionNumber)
                .put("sender", revision.sender)
                .put("contentPayloadSha256", revision.contentPayloadSha256)
                .put(
                    "previousRevisionId",
                    revision.previousRevisionId ?: JSONObject.NULL,
                )
                .put("auditEventId", revision.auditEventId)
                .put("source", revision.source)
                .put("createdAt", revision.createdAt)
            writer.append(row.toString()).append('\n')
        }
    }
    writeAuditText("projections.jsonl") { writer ->
        for (projection in snapshot.projections) {
            checkpoint()
            val row = JSONObject()
                .put("chatId", projection.chatId)
                .put("messageTimestamp", projection.messageTimestamp)
                .put("variantIndex", projection.variantIndex)
                .put("currentRevisionId", projection.currentRevisionId)
                .put("estimatedTokenCount", projection.estimatedTokenCount)
                .put("updatedAt", projection.updatedAt)
            writer.append(row.toString()).append('\n')
        }
    }
}

private inline fun ZipOutputStream.writeAuditText(path: String, write: (BufferedWriter) -> Unit) {
    putNextEntry(ZipEntry(path))
    val writer = bufferedWriter(Charsets.UTF_8)
    write(writer)
    writer.flush()
    closeEntry()
}
