package com.kiyori.data.audit

import com.ai.assistance.operit.data.model.*
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventPayloadEntity
import com.ai.assistance.operit.data.model.ConversationAuditPayloadEntity
import com.ai.assistance.operit.data.model.ConversationMessageProjectionEntity
import com.ai.assistance.operit.data.model.ConversationMessageRevisionEntity
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import com.ai.assistance.operit.data.model.OperitArchivedChat
import com.kiyori.data.model.*
import java.io.ByteArrayOutputStream
import java.io.StringWriter
import java.util.Base64
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ConversationAuditMarkdownRendererTest {
    @Test fun failuresAreBoundedAndListedBeforeModelDiagnosisWithoutRewritingEvents() {
        val base = snapshotWithPayload("original failure evidence", 30)
        val events = base.events.map { it.copy(eventType = "PROVIDER_ATTEMPT_FAILED", terminalState = "FAILED") }
        val text = render(base.copy(events = events))
        val index = text.substringAfter("## 失败与中断索引").substringBefore("## 当前对话")
        assertEquals(16, Regex("- 事件 ").findAll(index).count())
        assertFalse(index.contains("事件 14："))
        assertTrue(index.contains("事件 15："))
        assertTrue(index.contains("事件 30："))
        assertTrue(text.indexOf("## 失败与中断索引") < text.indexOf("## 当前对话"))
        assertTrue(text.contains("### 1. HOOK / PROVIDER_ATTEMPT_FAILED"))
        assertTrue(text.contains("original failure evidence"))
        assertEquals("PROMPT_HOOK_COMPLETED", base.events.first().eventType)
    }

    @Test fun oversizedUnicodePayloadIsOmittedByBytesBeforeDecodingAndSmallErrorsRemain() {
        val original = snapshotWithPayload("中".repeat(30000), 2)
        val text = render(original)
        assertTrue(text.contains("大型正文未展开"))
        assertFalse(text.contains("中".repeat(100)))
        assertTrue(text.contains("90000"))
        val metadataOnly = original.copy(payloads = original.payloads.mapValues { (_, p) -> p.copy(bytes = null) })
        assertTrue(render(metadataOnly).contains("大型正文未展开"))
        assertTrue(render(snapshotWithPayload("TOOL_RESULT_WITHOUT_PAYLOAD", 1)).contains("TOOL_RESULT_WITHOUT_PAYLOAD"))
        try {
            metadataOnly.toOperitArchivedConversationAudit()
            org.junit.Assert.fail("A diagnostic-only snapshot must never be serialized as a complete archive")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun longMessageKeepsTailFailureAndRedactsBeforeBounding() {
        val base = snapshot()
        val current = base.copy(messages = listOf(base.messages.single().copy(
            content = "HEAD\n" + "中".repeat(100000) + "\npassword=never-leak\nTAIL_FAILURE")))
        val text = render(current)
        assertTrue(text.contains("HEAD"))
        assertTrue(text.contains("TAIL_FAILURE"))
        assertTrue(text.contains("诊断省略中间"))
        assertFalse(text.contains("never-leak"))
        assertTrue(text.length < 70000)
    }

    private val hash = "a".repeat(64)
    private fun snapshot() = ConversationAuditExportSnapshot(
        chat = ChatEntity(id = "chat", title = "diagnostics"),
        messages = listOf(MessageEntity(chatId = "chat", sender = "ai", content = "original", timestamp = 1L, orderIndex = 0)),
        variants = emptyList(),
        audit = ConversationAuditEntity(chatId = "chat", schemaVersion = 1, completenessStatus = "PARTIAL",
            eventCount = 0, lastSequenceNumber = 0, chainHeadSha256 = "", latestSealSequenceNumber = 0, createdAt = 1, updatedAt = 2,
            lastFailureCode = "STREAM_INTERRUPTED"),
        cutoffEventId = null, events = emptyList(), eventPayloads = emptyMap(), revisions = emptyList(),
        projections = emptyList(), seals = emptyList(), payloads = emptyMap(), exportedAt = 1000,
    )
    private fun render(snapshot: ConversationAuditExportSnapshot): String = StringWriter().also {
        ConversationAuditMarkdownRenderer.write(snapshot, it, inlinePayloads = true, externalShare = true)
    }.toString()

    @Test fun repeatedLargeHookPayloadIsExpandedOnceAndEveryEventKeepsItsReference() {
        val body = "unique large hook body\n" + "history content ".repeat(800)
        val base = snapshotWithPayload(body, 100)
        val before = requireNotNull(base.payloads.getValue(hash).bytes).copyOf()
        val text = render(base)
        assertEquals(1, Regex("unique large hook body").findAll(text).count())
        assertEquals(99, Regex(Regex.escape("[查看首次正文](#payload-$hash)")).findAll(text).count())
        assertEquals(1, Regex("##### payload-$hash").findAll(text).count())
        assertTrue("Repeated hook bodies must not dominate the export", text.length < 200_000)
        assertTrue(text.contains("### 100. HOOK / PROMPT_HOOK_COMPLETED"))
        assertTrue(text.contains("\"sequenceNumber\":100"))
        assertArrayEquals(before, base.payloads.getValue(hash).bytes)
        assertEquals(text, render(base))
    }

    @Test fun revisionAndEventShareOneBodyButChangedPayloadIsNotOmitted() {
        val original = snapshotWithPayload("first unique body", 2)
        val secondHash = "b".repeat(64)
        val changedBytes = "changed unique body".toByteArray()
        val first = original.payloads.getValue(hash)
        val changed = ConversationAuditSnapshotPayload(first.entity.copy(
            payloadSha256 = secondHash, plainByteCount = changedBytes.size.toLong()), changedBytes)
        val current = original.copy(
            revisions = listOf(ConversationMessageRevisionEntity(revisionId = "rev", chatId = "chat", messageTimestamp = 1,
                variantIndex = 0, revisionNumber = 0, sender = "ai", contentPayloadSha256 = hash,
                auditEventId = "event1", source = "TEST", createdAt = 1)),
            payloads = original.payloads + (secondHash to changed),
            eventPayloads = original.eventPayloads + ("event2" to listOf(
                ConversationAuditEventPayloadEntity("event2", secondHash, "hook_output", 0, "context"))),
        )
        val text = render(current)
        assertEquals(1, Regex("first unique body").findAll(text).count())
        assertEquals(1, Regex("changed unique body").findAll(text).count())
        assertTrue(text.contains("[查看首次正文](#payload-$hash)"))
        assertTrue(text.contains("##### payload-$secondHash"))
    }

    @Test fun repeatedPayloadIsRedactedBeforeItsSingleExpansionAndPackageKeepsPaths() {
        val current = snapshotWithPayload("password=never-export-this", 2)
        val text = render(current)
        assertFalse(text.contains("never-export-this"))
        assertTrue(text.contains("REDACTED"))
        assertTrue(text.contains("[查看首次正文](#payload-$hash)"))
        val packaged = StringWriter().also {
            ConversationAuditMarkdownRenderer.write(current, it, inlinePayloads = false, externalShare = false)
        }.toString()
        assertEquals(2, Regex(Regex.escape("payloads/$hash.txt")).findAll(packaged).count())
        assertFalse(packaged.contains("##### payload-"))
        assertFalse(packaged.contains("never-export-this"))
    }

    @Test fun smokeIndexSeparatesAssertionsFromExecutionAndExcludesPageText() {
        val result = """{"success":true,"data":{"mode":"canvas-simulation","framesRun":6,"ok":false,"missing":["page-title"],"crashes":[]}}"""
        val payload = org.json.JSONObject().put("success", true).put("toolName", "code_runner:webapp_smoke").put("result", result)
        val base = snapshotWithPayload(payload.toString(), 20)
        val snapshot = base.copy(
            events = base.events.map { it.copy(eventType = "TOOL_CALL_COMPLETED", terminalState = "COMPLETED") },
            eventPayloads = base.eventPayloads.mapValues { (_, refs) -> refs.map { it.copy(label = "tool_result") } },
        )
        val index = render(snapshot).substringBefore("## 当前对话")
        assertEquals(16, Regex("ASSERTION_FAILED").findAll(index).count())
        assertFalse(index.contains("page-title"))
        assertFalse(index.contains("## 失败与中断索引"))
        assertTrue(index.contains("[20](#payload-$hash)"))
        val repeated = snapshot.copy(
            events = snapshot.events.map { it.copy(messageTimestamp = 1L, providerCallId = "same") },
        )
        assertEquals(1, Regex("ASSERTION_FAILED").findAll(render(repeated).substringBefore("## 当前对话")).count())
    }

    @Test fun diagnosticSelectionReservesTheLastFailureAndCountsSharedBodiesOnce() {
        val original = snapshotWithPayload("x", 131)
        val body = original.payloads.getValue(hash)
        val events = original.events.mapIndexed { index, event ->
            if (index == 130) event.copy(terminalState = "FAILED") else event
        }
        val hashes = events.indices.map { it.toString().padStart(64, '0') }
        val snapshot = original.copy(
            events = events,
            payloads = hashes.associateWith { id ->
                body.copy(entity = body.entity.copy(payloadSha256 = id, plainByteCount = 65_536), bytes = null)
            },
            eventPayloads = events.mapIndexed { i, event ->
                val ref = original.eventPayloads.getValue(event.eventId).single()
                event.eventId to listOf(ref.copy(payloadSha256 = hashes[if (i == 1) 0 else i]))
            }.toMap(),
        )
        val selected = snapshot.diagnosticPayloadSelection()
        assertEquals(128, selected.size)
        assertTrue(hashes.last() in selected)
        assertTrue(hashes[0] in selected)
        assertFalse(hashes[129] in selected)
        assertFalse(hashes[1] in selected)
    }

    @Test fun longConversationCanStreamToAWriterAndStopsAtTheNextCheckpoint() {
        val snapshot = snapshotWithPayload("password=private-test-credential", 3_157)
        val text = render(snapshot)
        assertTrue(text.contains("\"sequenceNumber\":3157"))
        assertFalse(text.contains("private-test-credential"))
        assertEquals(3_156, text.split("[查看首次正文](#payload-$hash)").size - 1)
        var checks = 0
        assertThrows(CancellationException::class.java) {
            ConversationAuditMarkdownRenderer.write(snapshot, StringWriter(), true, true) {
                if (++checks == 12) throw CancellationException("cancel export")
            }
        }
        assertEquals(12, checks)
    }

    @Test fun streamingPackageKeepsValidBoundariesRecordsAndPayloadBytes() {
        val current = snapshotWithPayload("原始内容\n<script>🙂".repeat(8_000), 12)
        val json = Json { encodeDefaults = true; prettyPrint = true }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { it.writeAuditRecords(current, json) {} }
        val decoded = linkedMapOf<String, String>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                decoded[entry.name] = zip.readBytes().decodeToString()
                zip.closeEntry()
            }
        }
        assertEquals(
            listOf("audit.json", "timeline.md", "events.jsonl", "revisions.jsonl", "projections.jsonl"),
            decoded.keys.toList(),
        )
        val archive = json.decodeFromString<OperitArchivedConversationAudit>(decoded.getValue("audit.json"))
        assertEquals(current.toOperitArchivedConversationAudit(), archive)
        assertArrayEquals(
            current.payloads.getValue(hash).bytes, Base64.getDecoder().decode(archive.payloads.single().bytesBase64),
        )
        val lines = decoded.getValue("events.jsonl").trimEnd().lines()
        assertEquals(current.events.map { it.sequenceNumber }, lines.map { org.json.JSONObject(it).getLong("sequenceNumber") })
        assertTrue(decoded.getValue("timeline.md").contains("\"sequenceNumber\":12"))
        assertEquals("", decoded.getValue("projections.jsonl"))
    }

    private fun snapshotWithPayload(text: String, eventCount: Int): ConversationAuditExportSnapshot {
        val bytes = text.toByteArray()
        val payload = ConversationAuditPayloadEntity(hash, "payload", bytes.size.toLong(), 100,
            "text/plain", "utf-8", "none", "AES/GCM/NoPadding", "key", "nonce", 1)
        val events = (1..eventCount).map { number ->
            ConversationAuditEventEntity(eventId = "event$number", chatId = "chat", sequenceNumber = number.toLong(),
                occurredAt = 1, recordedAt = 1, category = "HOOK", eventType = "PROMPT_HOOK_COMPLETED", actor = "hook",
                summary = "hook completed", previousEventSha256 = hash, eventSha256 = hash, visibility = "VISIBLE")
        }
        return snapshot().copy(events = events,
            payloads = mapOf(hash to ConversationAuditSnapshotPayload(payload, bytes)),
            eventPayloads = events.associate { event -> event.eventId to listOf(
                ConversationAuditEventPayloadEntity(event.eventId, hash, "hook_output", 0, "context")) })
    }

    @Test fun selectedVariantAndItsUsageAreTheCurrentConversation() {
        val base = snapshot()
        val current = base.copy(messages = listOf(base.messages.single().copy(selectedVariantIndex = 1)),
            variants = listOf(MessageVariantEntity(chatId = "chat", messageTimestamp = 1, variantIndex = 1,
                content = "selected answer", providerRequestCount = 2, providerUsageRequestCount = 1,
                providerCacheMetricRequestCount = 1, providerCacheReadTokens = 500, providerCacheMetricPromptTokens = 1000)))
        val text = render(current)
        val conversation = text.substringBefore("### 历史 AI variant")
        assertTrue(conversation.contains("selected answer"))
        assertFalse(conversation.contains("original"))
        assertTrue(conversation.contains("usage coverage: 1/2"))
        assertTrue(conversation.contains("read=500"))
        val history = text.substringAfter("### 历史 AI variant")
        assertTrue(history.contains("variant=0"))
        assertTrue(history.contains("original"))
    }

    @Test fun missingUsageIsNotReportedAsZeroCacheHits() {
        val text = render(snapshot())
        assertTrue(text.contains("provider cache: not_reported"))
        assertTrue(text.contains("1970-01-01T00:00:01Z"))
        assertTrue(text.contains("STREAM_INTERRUPTED"))
    }

    @Test fun revisionOnlyPayloadAndProjectionAreIncludedWithSafeFences() {
        val bytes = "original with ```` fence".toByteArray()
        val payload = ConversationAuditPayloadEntity(hash, "payload", bytes.size.toLong(), 100,
            "text/plain", "utf-8", "none", "AES/GCM/NoPadding", "key", "nonce", 1)
        val base = snapshot().copy(
            revisions = listOf(ConversationMessageRevisionEntity(revisionId = "rev", chatId = "chat", messageTimestamp = 1,
                variantIndex = 0, revisionNumber = 0, sender = "ai", contentPayloadSha256 = hash,
                auditEventId = "event", source = "TEST", createdAt = 1)),
            projections = listOf(ConversationMessageProjectionEntity("chat", 1, 0, "rev", 3, 1)),
            payloads = mapOf(hash to ConversationAuditSnapshotPayload(payload, bytes)),
        )
        val text = render(base)
        assertTrue(text.contains("`````text\noriginal with ```` fence\n`````"))
        assertTrue(text.contains("current projection: timestamp=1, variant=0, revision=rev"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingSelectedVariantDoesNotSilentlyExportAnotherAnswer() {
        val base = snapshot()
        render(base.copy(messages = listOf(base.messages.single().copy(selectedVariantIndex = 9))))
    }

    @Test fun packageProjectionAndTimelineRedactCredentialsWithoutMutatingSnapshot() {
        val base = snapshot()
        val current = base.copy(
            chat = base.chat.copy(title = "password=title-secret"),
            messages = listOf(base.messages.single().copy(content = "api_key=base-secret")),
            variants = listOf(MessageVariantEntity(chatId = "chat", messageTimestamp = 1,
                variantIndex = 1, content = "Bearer variant-secret")),
        )
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val before = current.toOperitArchivedConversationAudit()
        val archiveText = current.toCredentialRedactedChatJson(json)
        val restored = json.decodeFromString<OperitArchivedChat>(archiveText)
        val timeline = StringWriter().also {
            ConversationAuditMarkdownRenderer.write(current, it, inlinePayloads = false, externalShare = false)
        }.toString()
        for (secret in listOf("title-secret", "base-secret", "variant-secret")) {
            assertFalse(archiveText.contains(secret))
            assertFalse(timeline.contains(secret))
        }
        assertTrue(archiveText.contains("REDACTED:credential"))
        assertEquals("chat", restored.id)
        assertEquals("api_key=base-secret", current.messages.single().content)
        assertEquals(before, current.toOperitArchivedConversationAudit())
    }
}
