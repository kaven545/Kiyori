package com.kiyori.runtime.browser.browser

import org.junit.Assert.*
import org.junit.Test

class BrowserConsoleProjectionTest {
    @Test fun `console projection isolates documents and retains identity without mutating evidence`() {
        val current = BrowserConsoleEntry("log", "a".repeat(30_000), sourceId = "b".repeat(3000), documentToken = "new")
        val entries = listOf(BrowserConsoleEntry("error", "old page", documentToken = "old"),
            BrowserConsoleEntry("log", "unknown document"), current)
        val result = projectBrowserConsoleEntries(entries, "new").single()
        assertEquals(current.id, result.id)
        assertTrue(result.message.endsWith("日志已截断"))
        assertTrue(result.message.length < 12_032)
        assertEquals(2000, result.sourceId!!.length)
        assertEquals(30_000, current.message.length)
        assertTrue(projectBrowserConsoleEntries(entries, null).isEmpty())
        assertTrue(projectBrowserConsoleEntries(entries, "absent").isEmpty())
    }
}
