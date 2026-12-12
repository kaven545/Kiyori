package com.kiyori.data.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ConversationAuditHasherTest {
    @Test
    fun `byte and text hashes retain all digits and UTF-8 boundaries`() {
        assertEquals(
            "40aff2e9d2d8922e47afd4648e6967497158785fbd1da870e7110266bf944880",
            ConversationAuditHasher.sha256(ByteArray(256) { it.toByte() }),
        )
        assertEquals(
            "0f5211ac5400539b63d50e13bbc2e6a04e37e6fc22ddc3858d1acbd5d372343c",
            ConversationAuditHasher.sha256("中😀\u0000\n"),
        )
    }

    @Test
    fun `event hash is deterministic and binds payload order`() {
        val input =
            ConversationAuditHashInput(
                previousEventSha256 = ConversationAuditHasher.EMPTY_CHAIN_SHA256,
                eventId = "event-1",
                chatId = "chat-1",
                sequenceNumber = 1L,
                occurredAt = 100L,
                recordedAt = 101L,
                category = "USER",
                eventType = "USER_INPUT_SUBMITTED",
                actor = "USER",
                summary = "submitted",
                messageTimestamp = 100L,
                variantIndex = 0,
                localExecutionId = null,
                providerCallId = null,
                parentEventId = null,
                sourceChatId = null,
                sourceEventId = null,
                visibility = "TIMELINE",
                terminalState = null,
                payloadRefs =
                    listOf(
                        ConversationAuditHashPayloadRef(
                            label = "input",
                            ordinal = 0,
                            role = "user",
                            payloadSha256 = "1".repeat(64),
                            mediaType = "text/plain",
                            encoding = "utf-8",
                            plainByteCount = 5L,
                        )
                    ),
            )

        // 独立按 UTF-8 字节长度和字段顺序编码，不能靠新旧两次同一实现自证兼容。
        assertEquals(
            "3161788d9b12bbcaddeb616d4b110b2eb0b4b8d33f4f3b9255bbe6dce387ec5f",
            ConversationAuditHasher.eventHash(input),
        )
        assertEquals(
            "fea9d84aa7d2af014f80c8f42528df3a30408c8bdff536dba68e4934b3abd6ed",
            ConversationAuditHasher.eventHash(input.copy(summary = "中文😀:\n\u0000")),
        )
        val first = input.payloadRefs.single()
        val second = first.copy(ordinal = 1, label = "second")
        val pair = input.copy(payloadRefs = listOf(first, second))
        assertEquals(
            ConversationAuditHasher.eventHash(pair),
            ConversationAuditHasher.eventHash(pair.copy(payloadRefs = listOf(second, first))),
        )
        assertNotEquals(
            ConversationAuditHasher.eventHash(pair),
            ConversationAuditHasher.eventHash(pair.copy(payloadRefs = listOf(first.copy(ordinal = 1), second.copy(ordinal = 0)))),
        )
        assertNotEquals(
            ConversationAuditHasher.eventHash(input),
            ConversationAuditHasher.eventHash(
                input.copy(
                    payloadRefs =
                        input.payloadRefs.map { ref ->
                            ref.copy(payloadSha256 = "2".repeat(64))
                        }
                )
            ),
        )
        assertNotEquals(
            ConversationAuditHasher.eventHash(input),
            ConversationAuditHasher.eventHash(input.copy(eventId = "event-2")),
        )
        assertNotEquals(
            ConversationAuditHasher.eventHash(input),
            ConversationAuditHasher.eventHash(input.copy(recordedAt = 102L)),
        )
        assertNotEquals(
            ConversationAuditHasher.eventHash(input),
            ConversationAuditHasher.eventHash(
                input.copy(
                    payloadRefs =
                        input.payloadRefs.map { ref ->
                            ref.copy(mediaType = "application/json")
                        }
                )
            ),
        )
    }
}
