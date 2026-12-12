package com.kiyori.runtime.api.chat.llmprovider

import java.io.IOException
import java.util.concurrent.CancellationException
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmLogPrivacyTest {
    private class CountingBody(
        private val oneShot: Boolean = false,
        private val duplex: Boolean = false,
        private val failure: Exception? = null,
    ) : RequestBody() {
        var writes = 0
        override fun contentType() = null
        override fun contentLength() = 2L
        override fun isOneShot() = oneShot
        override fun isDuplex() = duplex
        override fun writeTo(sink: BufferedSink) {
            writes++
            if (failure != null) throw failure
            sink.writeUtf8("{}")
        }
    }

    @Test
    fun durableFingerprintAndSummaryReadTheSameBytesOnce() {
        val body = CountingBody()
        val fingerprint = LlmLogPrivacy.fingerprintRequestBody(body)
        assertEquals(1, body.writes)
        assertEquals("44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a", fingerprint.sha256)
        assertEquals(2L, fingerprint.summary.bodyBytes)
        assertEquals("44136fa355b3678a", fingerprint.summary.requestDigest)
        assertFalse(fingerprint.summary.format().contains(fingerprint.sha256))
        val text = """{"input":[{"role":"user","content":"${"中文🙂".repeat(4096)}"}]}"""
        val bytes = text.toByteArray(Charsets.UTF_8)
        val unicode = LlmLogPrivacy.fingerprintRequestBody(bytes.toRequestBody())
        val independent = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(independent, unicode.sha256)
        assertEquals(independent.take(16), unicode.summary.requestDigest)
        assertEquals(bytes.size.toLong(), unicode.summary.bodyBytes)
        assertEquals(mapOf("user" to 1), unicode.summary.roleCounts)
    }

    @Test
    fun requiredFingerprintCannotBeFabricatedFromUnavailableDiagnostics() {
        for (body in listOf(CountingBody(oneShot = true), CountingBody(duplex = true))) {
            assertThrows(IllegalArgumentException::class.java) { LlmLogPrivacy.fingerprintRequestBody(body) }
            assertEquals(0, body.writes)
        }
        val failure = IOException("fixture")
        assertSame(failure, assertThrows(IOException::class.java) {
            LlmLogPrivacy.fingerprintRequestBody(CountingBody(failure = failure))
        })
    }

    @Test
    fun loggingNeverConsumesOneShotOrDuplexBodies() {
        for (body in listOf(CountingBody(oneShot = true), CountingBody(duplex = true))) {
            val summary = LlmLogPrivacy.summarizeRequestBody(body)
            assertEquals(0, body.writes)
            assertEquals(2L, summary.bodyBytes)
            assertNull(summary.requestDigest)
            assertEquals(LlmRequestSummaryStatus.UNAVAILABLE, summary.status)
            assertTrue(summary.roleCounts.isEmpty())
            assertNull(summary.toolCount)
        }
    }

    @Test
    fun diagnosticIoFailureIsUnavailableButCancellationRetainsItsOwner() {
        val failed = LlmLogPrivacy.summarizeRequestBody(CountingBody(failure = IOException("private-marker")))
        assertEquals(LlmRequestSummaryStatus.UNAVAILABLE, failed.status)
        assertFalse(failed.format().contains("private-marker"))
        val cancellation = CancellationException("fixture")
        assertSame(cancellation, assertThrows(CancellationException::class.java) {
            LlmLogPrivacy.summarizeRequestBody(CountingBody(failure = cancellation))
        })
    }

    @Test
    fun diagnosticsNeverEchoCustomOrStructuredRoles() {
        val body =
            """
            {
              "messages": [{"role":"private-marker\nforged"}, {"role":{"key":"private-object"}}],
              "input": [{"role":" User "}, {"role":""}, {"role":null}, {"type":"function_call"}],
              "contents": [{"role":"MODEL"}, {"role":"function"}, {"role":["private-array"]}]
            }
            """.trimIndent()
        val summary = LlmLogPrivacy.summarizeRequestBody(body.toRequestBody())
        assertEquals(LlmRequestSummaryStatus.PARSED_JSON, summary.status)
        assertFalse(summary.format().contains("private-"))
        assertFalse(summary.format().contains('\n'))
        assertEquals(mapOf("other" to 3, "user" to 1, "model" to 1, "function" to 1), summary.roleCounts)
    }

    @Test
    fun customRoleCardinalityCannotGrowTheDiagnosticMap() {
        val messages = (1..2048).joinToString(",") { """{"role":"custom-$it"}""" }
        val summary = LlmLogPrivacy.summarizeRequestBody("""{"messages":[$messages]}""".toRequestBody())
        assertEquals(1, summary.roleCounts.size)
        assertEquals(2048, summary.roleCounts["other"])
    }

    @Test
    fun chatCompletionsSummaryCountsRolesAndToolsWithoutContent() {
        val sensitivePrompt = "private-user-message"
        val sensitiveSystem = "private-system-instruction"
        val sensitiveTool = "private-tool-description"
        val body =
            """
            {
              "model": "test-model",
              "messages": [
                {"role": "system", "content": "$sensitiveSystem"},
                {"role": "user", "content": "$sensitivePrompt"},
                {"role": "assistant", "content": "answer"},
                {"role": "tool", "content": "tool result"}
              ],
              "tools": [
                {"type": "function", "function": {"name": "tool_a", "description": "$sensitiveTool"}},
                {"type": "function", "function": {"name": "tool_b"}}
              ]
            }
            """.trimIndent()

        val summary = LlmLogPrivacy.summarizeRequestBody(body.toRequestBody())
        val formatted = summary.format()

        assertEquals(body.toByteArray().size.toLong(), summary.bodyBytes)
        assertEquals(16, summary.requestDigest?.length)
        assertEquals(LlmRequestSummaryStatus.PARSED_JSON, summary.status)
        assertEquals(
            mapOf("system" to 1, "user" to 1, "assistant" to 1, "tool" to 1),
            summary.roleCounts,
        )
        assertEquals(2, summary.toolCount)
        assertFalse(formatted.contains(sensitivePrompt))
        assertFalse(formatted.contains(sensitiveSystem))
        assertFalse(formatted.contains(sensitiveTool))
    }

    @Test
    fun responsesSummaryUsesFinalInputStructureAndStableDigest() {
        val body =
            """
            {
              "model": "gpt-test",
              "input": [
                {"type": "message", "role": "developer", "content": "secret"},
                {"type": "message", "role": "user", "content": "question"}
              ],
              "tools": [{"type": "web_search"}]
            }
            """.trimIndent()

        val first = LlmLogPrivacy.summarizeRequestBody(body.toRequestBody())
        val second = LlmLogPrivacy.summarizeRequestBody(body.toRequestBody())
        val changed =
            LlmLogPrivacy.summarizeRequestBody(
                body.replace("question", "different").toRequestBody()
            )

        assertEquals(mapOf("developer" to 1, "user" to 1), first.roleCounts)
        assertEquals(1, first.toolCount)
        assertEquals(first.requestDigest, second.requestDigest)
        assertNotEquals(first.requestDigest, changed.requestDigest)
        assertFalse(first.format().contains("question"))
    }

    @Test
    fun invalidJsonRetainsOnlySizeAndDigest() {
        val body = "Authorization: Token hidden-credential"

        val summary = LlmLogPrivacy.summarizeRequestBody(body.toRequestBody())

        assertEquals(LlmRequestSummaryStatus.INVALID_JSON, summary.status)
        assertTrue(summary.roleCounts.isEmpty())
        assertNull(summary.toolCount)
        assertFalse(summary.format().contains("secret-token"))
    }

    @Test
    fun providerErrorSummaryRedactsSecretsAndQueryParameters() {
        val sensitiveField = "api" + "_key"
        val authorizationScheme = "Be" + "arer"
        val responseBody =
            """
            {
              "error": {
                "type": "upstream_error",
                "code": "request_failed",
                  "message": "Authorization: $authorizationScheme hidden-credential; $sensitiveField=credential-placeholder; url=https://example.test/path?token=private"
              }
            }
            """.trimIndent()

        val summary = LlmLogPrivacy.summarizeProviderError(responseBody)
        val formatted = summary.format(502)
        val exceptionDetail = summary.exceptionDetail()

        assertEquals("upstream_error", summary.providerErrorType)
        assertEquals("request_failed", summary.providerErrorCode)
        assertFalse(formatted.contains("hidden-credential"))
        assertFalse(formatted.contains("credential-placeholder"))
        assertFalse(formatted.contains("token=private"))
        assertFalse(exceptionDetail.contains("hidden-credential"))
        assertTrue(exceptionDetail.contains("<redacted>"))
        assertTrue(formatted.contains("bodyDigest="))
    }

    @Test
    fun textSummaryNeverIncludesContent() {
        val content = "private assistant output"

        val summary = LlmLogPrivacy.summarizeText(content)

        assertEquals(content.length, summary.characters)
        assertEquals(content.toByteArray().size, summary.bytes)
        assertEquals(16, summary.digest.length)
        assertFalse(summary.format().contains(content))
        assertFalse(summary.empty)
    }
}
