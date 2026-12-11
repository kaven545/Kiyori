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
