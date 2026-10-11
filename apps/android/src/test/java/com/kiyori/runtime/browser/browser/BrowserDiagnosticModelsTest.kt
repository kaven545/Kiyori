package com.kiyori.runtime.browser.browser

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDiagnosticModelsTest {
    @Test
    fun `thousands of source urls retain complete stacks and redact query values on repeated formatting`() {
        val stack = (1..2_000).joinToString("\n") { line ->
            "at https://cdn.example.com/chunk-$line.js?token=private-$line:$line:7"
        }
        val sanitized = sanitizeBrowserDiagnosticEntry(entry(message = stack))
        assertEquals(2_000, sanitized.message.lineSequence().count())
        assertTrue(sanitized.message.endsWith("chunk-2000.js?token=<redacted>:2000:7"))
        assertFalse(sanitized.message.contains("private-"))
        assertFalse(sanitized.message.contains("KIYORI_DIAGNOSTIC_URL"))
        assertEquals(sanitized, sanitizeBrowserDiagnosticEntry(sanitized))
        assertTrue(formatBrowserDiagnosticReport(listOf(sanitized)).contains(sanitized.message.lineSequence().last()))
    }
    @Test
    fun `diagnostic log retains one thousand newest entries with stable sequence ids`() {
        val log = BrowserDiagnosticLog()

        repeat(1_001) { index -> log.append(entry(timestamp = 10L, event = "EVENT_$index")) }

        val snapshot = log.snapshot()
        assertEquals(1_000, snapshot.size)
        assertEquals("EVENT_1", snapshot.first().event)
        assertEquals("EVENT_1000", snapshot.last().event)
        assertEquals(2L, snapshot.first().sequence)
        assertEquals(1_001L, snapshot.last().sequence)
        assertEquals(snapshot.size, snapshot.map(BrowserDiagnosticEntry::sequence).toSet().size)
    }

    @Test
    fun `diagnostic log serializes concurrent append without loss or duplicate sequence`() {
        val log = BrowserDiagnosticLog(maxEntries = 2_000)
        val executor = Executors.newFixedThreadPool(8)

        repeat(8) { worker ->
            executor.execute {
                repeat(200) { index ->
                    log.append(entry(event = "WORKER_${worker}_$index"))
                }
            }
        }
        executor.shutdown()

        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
        val snapshot = log.snapshot()
        assertEquals(1_600, snapshot.size)
        assertEquals(1_600, snapshot.map(BrowserDiagnosticEntry::sequence).toSet().size)
        assertEquals((1L..1_600L).toList(), snapshot.map(BrowserDiagnosticEntry::sequence).sorted())
    }

    @Test
    fun `identical console diagnostics within one second retain a repeat count`() {
        val log = BrowserDiagnosticLog()
        log.append(
            entry(
                timestamp = 100L,
                level = BrowserDiagnosticLevel.WARNING,
                category = BrowserDiagnosticCategory.WEBVIEW,
                event = "CONSOLE_WARNING",
                message = "WebView console reported a warning",
            ),
        )
        log.append(
            entry(
                timestamp = 200L,
                level = BrowserDiagnosticLevel.WARNING,
                category = BrowserDiagnosticCategory.WEBVIEW,
                event = "CONSOLE_WARNING",
                message = "WebView console reported a warning",
            ),
        )

        val snapshot = log.snapshot()
        assertEquals(1, snapshot.size)
        assertEquals(2, snapshot.single().repeatCount)
        assertEquals(1L, snapshot.single().sequence)
        assertTrue(formatBrowserDiagnosticReport(snapshot).contains("repeatCount=2"))
    }

    @Test
    fun `different console diagnostics and older repeats remain separate`() {
        val log = BrowserDiagnosticLog()
        log.append(entry(timestamp = 100L, event = "CONSOLE_WARNING"))
        log.append(entry(timestamp = 1_101L, event = "CONSOLE_WARNING"))
        log.append(entry(timestamp = 1_102L, event = "CONSOLE_ERROR"))

        assertEquals(3, log.snapshot().size)
        assertTrue(log.snapshot().all { it.repeatCount == 1 })
    }

    @Test
    fun `identical console diagnostics coalesce across interleaved sessions`() {
        val log = BrowserDiagnosticLog()
        log.append(entry(timestamp = 100L, event = "CONSOLE_WARNING", sessionId = "session-a"))
        log.append(entry(timestamp = 150L, event = "CONSOLE_WARNING", sessionId = "session-b"))
        log.append(entry(timestamp = 200L, event = "CONSOLE_WARNING", sessionId = "session-a"))

        val snapshot = log.snapshot()
        assertEquals(2, snapshot.size)
        assertEquals(2, snapshot.first { it.sessionId == "session-a" }.repeatCount)
        assertEquals(1, snapshot.first { it.sessionId == "session-b" }.repeatCount)
    }

    @Test
    fun `repeat count is bounded when input or aggregation is excessive`() {
        val log = BrowserDiagnosticLog()
        log.append(
            entry(
                timestamp = 100L,
                event = "CONSOLE_WARNING",
                repeatCount = Int.MAX_VALUE,
            ),
        )
        log.append(entry(timestamp = 200L, event = "CONSOLE_WARNING"))

        assertEquals(1_000_000, log.snapshot().single().repeatCount)
    }

    @Test
    fun `coalesced diagnostics remain recent for bounded eviction`() {
        val log = BrowserDiagnosticLog(maxEntries = 2)
        log.append(entry(timestamp = 100L, event = "CONSOLE_WARNING", sessionId = "session-a"))
        log.append(entry(timestamp = 200L, event = "CONSOLE_WARNING", sessionId = "session-b"))
        log.append(entry(timestamp = 300L, event = "CONSOLE_WARNING", sessionId = "session-a"))
        log.append(entry(timestamp = 400L, event = "CONSOLE_ERROR", sessionId = "session-c"))

        assertEquals(listOf("session-a", "session-c"), log.snapshot().map(BrowserDiagnosticEntry::sessionId))
    }

    @Test
    fun `diagnostic log clears only the requested session or all sessions`() {
        val log = BrowserDiagnosticLog(maxEntries = 10)
        log.append(entry(sessionId = "session-a", event = "A1"))
        log.append(entry(sessionId = "session-b", event = "B1"))
        log.append(entry(sessionId = "session-a", event = "A2"))

        log.clear(BrowserDiagnosticScope.CURRENT_SESSION, "session-a")
        assertEquals(listOf("B1"), log.snapshot().map(BrowserDiagnosticEntry::event))

        log.clear(BrowserDiagnosticScope.CURRENT_SESSION, null)
        assertEquals(1, log.snapshot().size)

        log.clear(BrowserDiagnosticScope.ALL_SESSIONS, null)
        assertTrue(log.snapshot().isEmpty())
    }

    @Test
    fun `URL projection strips identity fragment query values and sensitive path segments`() {
        assertEquals(
            "https://example.com/account/token/<redacted>?token=<redacted>&mode=<redacted>",
            sanitizeBrowserDiagnosticUrl(
                "https://user:password@Example.COM:443/account/token/secret-value?token=secret&mode=full#private",
            ),
        )
        assertEquals(
            "example.com/path?token=<redacted>&mode=<redacted>",
            sanitizeBrowserDiagnosticUrl("example.com/path?token=secret&mode=full#private"),
        )
        assertEquals("data:<redacted>", sanitizeBrowserDiagnosticUrl("data:text/plain,private-body"))
        assertEquals("file:<redacted>", sanitizeBrowserDiagnosticUrl("file:///private/account.txt"))
    }

    @Test
    fun `entry projection redacts sensitive fields while preserving complete messages`() {
        val sanitized =
            sanitizeBrowserDiagnosticEntry(
                entry(
                    event = "MAIN_DOCUMENT_ERROR",
                    message =
                        "Authorization=\"Bearer auth secret\" token=token-secret " +
                            "password=\"password secret\" https://example.com/path?q=private " +
                            "x".repeat(500),
                    details =
                        linkedMapOf(
                            "Authorization" to "Bearer auth-secret",
                            "Cookie" to "session=cookie-secret",
                            "accessToken" to "token-secret",
                            "password" to "password-secret",
                            "signature" to "signature-secret",
                            "requestHeaders" to "Authorization=header-secret",
                            "privatePath" to "/private/account.txt",
                            "pageTitle" to "private page title",
                            "body" to "private page body",
                            "requestUrl" to "https://example.com/path?token=url-secret",
                            "result" to "ordinary-value",
                        ),
                ),
            )

        assertEquals("<redacted>", sanitized.details.getValue("Authorization"))
        assertEquals("<redacted>", sanitized.details.getValue("Cookie"))
        assertEquals("<redacted>", sanitized.details.getValue("accessToken"))
        assertEquals("<redacted>", sanitized.details.getValue("password"))
        assertEquals("<redacted>", sanitized.details.getValue("signature"))
        assertEquals("<redacted>", sanitized.details.getValue("requestHeaders"))
        assertEquals("<redacted>", sanitized.details.getValue("privatePath"))
        assertEquals("<redacted>", sanitized.details.getValue("pageTitle"))
        assertEquals("<redacted>", sanitized.details.getValue("body"))
        assertEquals(
            "https://example.com/path?token=<redacted>",
            sanitized.details.getValue("requestUrl"),
        )
        assertEquals("ordinary-value", sanitized.details.getValue("result"))
        assertTrue(sanitized.message.endsWith("x".repeat(500)))
        listOf(
            "auth-secret",
            "auth secret",
            "token-secret",
            "password secret",
            "private",
        ).forEach { secret -> assertFalse(sanitized.message.contains(secret)) }
    }

    @Test
    fun `long multiline error and stack survive capture and report without merging different errors`() {
        val log = BrowserDiagnosticLog()
        val stack = "ChunkLoadError: Loading chunk failed\n" + "  at router.js:6\n".repeat(500) + "END_OF_STACK"
        log.append(entry(event = "CONSOLE_ERROR", timestamp = 10, message = stack))
        log.append(entry(event = "CONSOLE_ERROR", timestamp = 20, message = stack + " OTHER"))
        assertEquals(2, log.snapshot().size)
        assertEquals(stack, log.snapshot().first().message)
        val report = formatBrowserDiagnosticReport(log.snapshot(), log.retention())
        assertTrue(report.contains("END_OF_STACK"))
        assertTrue(report.contains("\n      at router.js:6"))
        assertTrue(report.contains("evictedEntries=0"))
    }

    @Test
    fun `character budget evicts whole events and reports loss with explicit clear reset`() {
        val log = BrowserDiagnosticLog(maxEntries = 10, maxCharacters = 400)
        log.append(entry(event = "FIRST", message = "x".repeat(200)))
        log.append(entry(event = "SECOND", message = "y".repeat(200)))
        assertEquals(listOf("SECOND"), log.snapshot().map { it.event })
        assertEquals(1L, log.retention().evictedEntries)
        assertEquals(1L, log.retention().evictedOccurrences)
        assertEquals("y".repeat(200), log.snapshot().single().message)
        log.clear(BrowserDiagnosticScope.ALL_SESSIONS, null)
        assertEquals(BrowserDiagnosticRetention(), log.retention())
    }

    @Test
    fun `source URLs in error stack retain host port and file while redacting credentials`() {
        val sanitized = sanitizeBrowserDiagnosticEntry(entry(message =
            "Error\n at https://name:pass@cdn.example:8443/js/chunk.js?token=secret:6:10\nEND"))
        assertTrue(sanitized.message.contains("https://cdn.example:8443/js/chunk.js?token=<redacted>"))
        assertTrue(sanitized.message.contains(":6:10"))
        assertTrue(sanitized.message.endsWith("\nEND"))
        assertEquals(sanitized, sanitizeBrowserDiagnosticEntry(sanitized))
        assertFalse(sanitized.message.contains("secret"))
        assertFalse(sanitized.message.contains("pass@"))
    }

    @Test
    fun `JSON credentials are redacted while error fields survive`() {
        val sanitized = sanitizeBrowserDiagnosticEntry(entry(message =
            "{\"password\":\"private pass\",\"token\":\"private-token\",\"error\":\"ChunkLoadError\"}"))
        assertTrue(sanitized.message.contains("ChunkLoadError"))
        assertFalse(sanitized.message.contains("private"))
    }

    @Test
    fun `SPA route survives URL projection and its query stays redacted`() {
        assertEquals("https://m.agedm.io/#/play/20180038/1/1",
            sanitizeBrowserDiagnosticUrl("https://m.agedm.io/#/play/20180038/1/1"))
        assertEquals("https://example.com/#/login?<redacted>",
            sanitizeBrowserDiagnosticUrl("https://example.com/#/login?token=private"))
    }

    @Test
    fun `message projection redacts complete cookie and authorization header values`() {
        val sanitized =
            sanitizeBrowserDiagnosticEntry(
                entry(
                    message =
                        "Cookie: session=cookie-secret; preference=private value\n" +
                            "Authorization: Bearer auth-secret with-spaces\n" +
                            "standalone Bearer standalone-secret\n" +
                            "status=failed",
                ),
            ).message

        assertTrue(sanitized.contains("Cookie=<redacted>"))
        assertTrue(sanitized.contains("Authorization=<redacted>"))
        assertTrue(sanitized.contains("status=failed"))
        listOf(
            "cookie-secret",
            "preference",
            "private value",
            "auth-secret",
            "with-spaces",
            "standalone-secret",
        )
            .forEach { secret -> assertFalse(sanitized.contains(secret)) }
    }

    @Test
    fun `filter applies scope level category query and stable newest first ordering`() {
        val entries =
            listOf(
                entry(
                    timestamp = 20L,
                    sequence = 2L,
                    sessionId = "session-a",
                    level = BrowserDiagnosticLevel.WARNING,
                    category = BrowserDiagnosticCategory.NAVIGATION,
                    event = "NAVIGATION_COMMITTED",
                    host = "example.com",
                ),
                entry(
                    timestamp = 20L,
                    sequence = 3L,
                    sessionId = "session-a",
                    level = BrowserDiagnosticLevel.ERROR,
                    category = BrowserDiagnosticCategory.WEBVIEW,
                    event = "RENDERER_GONE",
                    details = mapOf("didCrash" to "true"),
                ),
                entry(
                    timestamp = 30L,
                    sequence = 4L,
                    sessionId = "session-b",
                    level = BrowserDiagnosticLevel.ERROR,
                    category = BrowserDiagnosticCategory.WEBVIEW,
                    event = "MAIN_DOCUMENT_ERROR",
                ),
            )

        assertEquals(
            listOf("RENDERER_GONE", "NAVIGATION_COMMITTED"),
            filterBrowserDiagnosticEntries(
                entries = entries,
                scope = BrowserDiagnosticScope.CURRENT_SESSION,
                activeSessionId = "session-a",
                level = null,
                category = null,
                query = "",
            ).map(BrowserDiagnosticEntry::event),
        )
        assertEquals(
            listOf("MAIN_DOCUMENT_ERROR", "RENDERER_GONE"),
            filterBrowserDiagnosticEntries(
                entries = entries,
                scope = BrowserDiagnosticScope.ALL_SESSIONS,
                activeSessionId = "session-a",
                level = BrowserDiagnosticLevel.ERROR,
                category = BrowserDiagnosticCategory.WEBVIEW,
                query = "",
            ).map(BrowserDiagnosticEntry::event),
        )
        assertEquals(
            listOf("RENDERER_GONE"),
            filterBrowserDiagnosticEntries(
                entries = entries,
                scope = BrowserDiagnosticScope.ALL_SESSIONS,
                activeSessionId = null,
                level = null,
                category = null,
                query = "didCrash",
            ).map(BrowserDiagnosticEntry::event),
        )
    }

    @Test
    fun `diagnostic report is chronological and reapplies redaction`() {
        val report =
            formatBrowserDiagnosticReport(
                listOf(
                    entry(
                        timestamp = 20L,
                        sequence = 2L,
                        event = "SECOND",
                        details = mapOf("Authorization" to "Bearer auth-secret"),
                    ),
                    entry(
                        timestamp = 10L,
                        sequence = 1L,
                        event = "FIRST",
                        details = mapOf("requestUrl" to "https://example.com/?token=url-secret"),
                    ),
                ),
            )

        assertTrue(report.indexOf("FIRST") < report.indexOf("SECOND"))
        assertTrue(report.contains("Authorization:\n    <redacted>"))
        assertTrue(report.contains("token=<redacted>"))
        assertFalse(report.contains("auth-secret"))
        assertFalse(report.contains("url-secret"))
    }

    private fun entry(
        timestamp: Long = 1L,
        sequence: Long = 0L,
        level: BrowserDiagnosticLevel = BrowserDiagnosticLevel.INFO,
        category: BrowserDiagnosticCategory = BrowserDiagnosticCategory.SESSION,
        event: String = "SESSION_CREATED",
        sessionId: String? = "session-a",
        repeatCount: Int = 1,
        host: String = "",
        message: String = "",
        details: Map<String, String> = emptyMap(),
    ): BrowserDiagnosticEntry =
        BrowserDiagnosticEntry(
            timestamp = timestamp,
            sequence = sequence,
            repeatCount = repeatCount,
            level = level,
            category = category,
            event = event,
            sessionId = sessionId,
            profile = WebSessionProfile.NORMAL,
            documentToken = "document-a",
            host = host,
            message = message,
            details = details,
        )
}
