package com.kiyori.feature.toolbox.screens.logcat

import com.kiyori.platform.logging.KiyoriDiagnosticRedactor
import org.junit.Assert.*
import org.junit.Test

class LogConsoleRecordsTest {
    @Test fun stackTraceStaysWithItsModuleAndMultiwordFilter() {
        val records = parseLogConsoleRecords(listOf(
            "2026-10-20 03:00:00.001 E/Player: Playback failed",
            "java.lang.IllegalStateException: decoder", "    at Player.open(Player.kt:2)",
            "2026-10-20 03:00:00.002 I/Network: Connected",
            "2026-10-20 03:00:00.003 W/ToolPkg [PKG:sample] timeout"))
        assertEquals(3, records.size)
        assertEquals("Player", records.first().module)
        assertTrue(records.first().text.contains("at Player.open"))
        assertEquals("sample", records.last().module)
        assertEquals(listOf(records.first()), filterLogConsoleRecords(records, "FAILED decoder", "Player", "W"))
        assertTrue(filterLogConsoleRecords(records, "Connected", null, "W").isEmpty())
        assertEquals(records, filterLogConsoleRecords(records, "", null, "全部"))
    }

    @Test fun readerLogLinesParseModuleAndInferSeverity() {
        val records = parseLogConsoleRecords(listOf(
            "2026-11-29 20:10:00.123 BookSource: 请求章节失败 java.net.SocketTimeoutException",
            "    at io.legado.app.model.WebBook.getContent(WebBook.kt:42)",
            "2026-11-29 20:10:01.000 [I] Reader: 章节加载完成",
        ))
        assertEquals(2, records.size)
        assertEquals("E", records[0].level)
        assertEquals("BookSource", records[0].module)
        assertTrue(records[0].text.contains("WebBook.kt:42"))
        assertEquals("I", records[1].level)
        assertEquals("Reader", records[1].module)
    }

    @Test fun commonCredentialsAreRedactedWithoutRemovingOrdinaryDiagnostics() {
        val raw = "Authorization: Bearer fake.header.value\nCookie: session=fixture\n" +
            "{\"api_key\":\"fixture-key\",\"password\":\"fixture-password\"}\n" +
            "GET https://example.org/?q=android&token=fixture-token&sig=fixture-sign\n" +
            "Bearer fixture-bearer sk-abcdefghijklmnop\nPlayer: failed at frame 42"
        val redacted = KiyoriDiagnosticRedactor.redact(raw)
        listOf("fake.header", "session=fixture", "fixture-key", "fixture-password", "fixture-token", "fixture-sign", "fixture-bearer", "sk-abcdefghijklmnop")
            .forEach { assertFalse(it, redacted.contains(it)) }
        assertTrue(redacted.contains("?q=android"))
        assertTrue(redacted.contains("Player: failed at frame 42"))
        assertEquals(redacted, KiyoriDiagnosticRedactor.redact(redacted))
    }

    @Test fun logConsoleLevelFullNamesAreCompleteEnglishLabels() {
        assertEquals("Verbose", logConsoleLevelFullName("V"))
        assertEquals("Debug", logConsoleLevelFullName("D"))
        assertEquals("Info", logConsoleLevelFullName("I"))
        assertEquals("Warning", logConsoleLevelFullName("W"))
        assertEquals("Error", logConsoleLevelFullName("E"))
        assertEquals("Fatal", logConsoleLevelFullName("F"))
        assertEquals("Fatal", logConsoleLevelFullName("A"))
        assertEquals("Unknown", logConsoleLevelFullName("?"))
    }
}
