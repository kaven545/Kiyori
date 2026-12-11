package com.kiyori.platform.ai

import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** 真实宿主 JNI。回执由夹具按已存原文独立生成，不以 prepare 结果证明事务。 */
class KiyoriCommittedResponsesStreamTest {
    private fun receipt(execution: String, raw: String): JSONObject {
        val event = JSONObject(raw)
        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("localExecutionId", execution)
            .put("responseId", "response")
            .put("sequenceNumber", event.getLong("sequence_number"))
            .put("eventType", event.getString("type"))
            .put("payloadSha256", hash.joinToString("") { "%02x".format(it) })
    }

    private val created = """{"sequence_number":0,"type":"response.created","response":{"id":"response"}}"""
    private fun delta(sequence: Int, text: String) = JSONObject()
        .put("type", "response.output_text.delta").put("sequence_number", sequence)
        .put("item_id", "m").put("output_index", 0).put("content_index", 0).put("delta", text)
        .toString()

    @Test
    fun concurrentRestoresKeepIdentitiesAndOnlyPublishTheNextDelta() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..8).map { index ->
                pool.submit {
                    val execution = "exec-$index"
                    val fragment = "中😀$index"
                    KiyoriCommittedResponsesStream(execution).use { stream ->
                        stream.replayEvent(created, receipt(execution, created))
                        for (sequence in 1..128) {
                            val raw = delta(sequence, fragment)
                            stream.replayEvent(raw, receipt(execution, raw))
                        }
                        val snapshot = stream.snapshot()
                        assertEquals(128L, snapshot.getLong("lastAppliedSequence"))
                        val parts = snapshot.getJSONArray("outputItems").getJSONObject(0).getJSONArray("content")
                        assertEquals(fragment.repeat(128), parts.getJSONObject(0).getString("text"))
                        val next = delta(129, "next")
                        assertFalse(stream.prepare(next).has("update"))
                        val confirmed = stream.confirm(receipt(execution, next).put("duplicate", false))
                        assertEquals("next", confirmed.getJSONObject("update").getString("textDelta"))
                    }
                }
            }
            tasks.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun partialUsageSurvivesCommitFailureAndReadonlyReplay() {
        val first = """{"sequence_number":0,"type":"response.created","response":{"id":"response","usage":{"input_tokens":100,"input_tokens_details":{"cached_tokens":72,"old":1},"old":1}}}"""
        val failed = """{"sequence_number":1,"type":"response.failed","response":{"id":"response","usage":{"input_tokens":null,"input_tokens_details":{"cached_tokens":null,"cache_write_tokens":0,"new":2},"output_tokens":7,"new":2}}}"""
        val execution = "partial"
        fun checkUsage(snapshot: JSONObject) {
            val usage = snapshot.getJSONObject("usage")
            val detail = usage.getJSONObject("input_tokens_details")
            assertEquals(100, usage.getInt("input_tokens"))
            assertEquals(7, usage.getInt("output_tokens"))
            assertEquals(72, detail.getInt("cached_tokens"))
            assertEquals(0, detail.getInt("cache_write_tokens"))
            for (bucket in listOf(usage, detail)) {
                assertFalse(bucket.has("old"))
                assertEquals(2, bucket.getInt("new"))
            }
        }
        KiyoriCommittedResponsesStream(execution).use { stream ->
            stream.prepare(first)
            stream.confirm(receipt(execution, first).put("duplicate", false))
            checkUsage(stream.prepare(failed).getJSONObject("messageState"))
            assertFalse(stream.snapshot().getJSONObject("usage").has("output_tokens"))
            val result = stream.confirm(receipt(execution, failed).put("duplicate", false))
            assertEquals(true, result.getBoolean("generationFailed"))
            checkUsage(stream.snapshot())
        }
        KiyoriCommittedResponsesStream(execution).use { stream ->
            for (raw in listOf(first, failed)) stream.replayEvent(raw, receipt(execution, raw))
            checkUsage(stream.snapshot())
        }
    }

    @Test
    fun corruptReceiptStopsRecoveryWithoutAdvancingTheLastConfirmedCursor() {
        for (badField in listOf("payloadSha256", "localExecutionId", "responseId", "eventType")) {
            KiyoriCommittedResponsesStream("exec").use { stream ->
                stream.replayEvent(created, receipt("exec", created))
                val raw = delta(1, "hidden")
                val invalid = receipt("exec", raw).put(badField, "wrong")
                assertThrows(IllegalStateException::class.java) { stream.replayEvent(raw, invalid) }
                assertEquals(0L, stream.snapshot().getLong("lastAppliedSequence"))
                assertThrows(IllegalStateException::class.java) { stream.prepare(raw) }
            }
        }
    }
}
