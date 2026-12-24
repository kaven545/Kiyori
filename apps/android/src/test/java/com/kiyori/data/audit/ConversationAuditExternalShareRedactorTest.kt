package com.kiyori.data.audit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationAuditExternalShareRedactorTest {
    @Test
    fun `external review pseudonymizes private paths accounts and device identifiers`() {
        val result =
            ConversationAuditExternalShareRedactor.redact(
                """
                {
                  "username": "alice",
                  "deviceId": "phone-123",
                  "email": "alice@example.test",
                  "windows": "C:\\Users\\alice\\secret\\trace.txt",
                  "android": "/data/user/0/com.kiyori/files/private.txt"
                }
                """.trimIndent(),
                mediaType = "application/json",
            )

        assertTrue(result.replacementCount >= 5)
        assertTrue(result.value.contains("[IDENTITY:"))
        assertTrue(result.value.contains("[ACCOUNT:"))
        assertTrue(result.value.contains("[PRIVATE_PATH:"))
        assertFalse(result.value.contains("alice@example.test"))
        assertFalse(result.value.contains("phone-123"))
        assertFalse(result.value.contains("C:\\\\Users\\\\alice"))
        assertFalse(result.value.contains("/data/user/0/com.kiyori"))
    }

    @Test
    fun `markdown image link closing parenthesis and bracket are preserved during path redaction`() {
        val input = "![Generated Image](file:///data/user/0/com.kiyori/no_backup/codex_images/a/b.jpg) [/data/user/0/com.kiyori/cache/bin/bash]"
        val result = ConversationAuditExternalShareRedactor.redact(input)
        assertFalse(result.value.contains("/data/user/0/com.kiyori"))
        assertTrue(result.value.contains("](file://[PRIVATE_PATH:"))
        assertTrue(result.value.contains("]) "))
        assertTrue(result.value.endsWith("]]"))
    }
}
