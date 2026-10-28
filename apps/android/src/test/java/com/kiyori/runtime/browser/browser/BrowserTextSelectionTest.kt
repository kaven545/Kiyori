package com.kiyori.runtime.browser.browser

import java.io.File
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BrowserTextSelectionTest {
    @Test fun `hidden toolbar keeps selection ahead of history navigation on Back`() {
        assertEquals(com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserBackAction.DISMISS_TEXT_SELECTION,
            com.ai.assistance.operit.core.tools.defaultTool.websession.browser.resolveWebSessionBrowserBackAction(
                com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserHostState(textSelectionActive = true)))
    }
    @Test fun `production script scrolls while extending selection and stops on lifecycle boundaries`() {
        val fixture = sequenceOf(File("tools/browser/text_selection.fixture.mjs"), File("../../tools/browser/text_selection.fixture.mjs")).first { it.isFile }
        val process = ProcessBuilder("node", fixture.canonicalPath).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter(Charsets.UTF_8).use {
            it.write(JSONObject().put("script", browserTextSelectionScript("fixture-document"))
                .put("renewedScript", browserTextSelectionScript("fixture-next")).toString())
        }
        val ended = process.waitFor(20, TimeUnit.SECONDS)
        if (!ended) process.destroyForcibly()
        assertTrue("Text selection fixture timed out", ended)
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.exitValue())
        assertTrue(output, output.contains("text selection lifecycle passed"))
    }
}
