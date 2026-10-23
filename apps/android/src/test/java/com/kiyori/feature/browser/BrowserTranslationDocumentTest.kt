package com.kiyori.feature.browser

import java.io.File
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BrowserTranslationDocumentTest {
    @Test fun `production scripts preserve document identity originals and website changes`() {
        val fixture = sequenceOf(File("tools/browser/translation_document.fixture.mjs"), File("../../tools/browser/translation_document.fixture.mjs")).first { it.isFile }
        val scripts = JSONObject().put("capture", browserTranslationCaptureScript("fixture"))
            .put("apply", browserTranslationApplyScript("fixture", listOf("1" to "<img src=x onerror=alert(1)>", "2" to "世界")))
            .put("staleApply", browserTranslationApplyScript("old-document", listOf("1" to "wrong")))
            .put("restore", browserTranslationRestoreScript("fixture"))
            .put("discard", browserTranslationDiscardPendingScript("fixture"))
            .put("partialApply", browserTranslationApplyScript("fixture", listOf("1" to "first"), discardUnapplied = false))
            .put("secondApply", browserTranslationApplyScript("fixture", listOf("2" to "second"), discardUnapplied = false))
            .put("observe", browserTranslationObserveScript("fixture"))
            .put("poll", browserTranslationPollScript("fixture"))
            .put("pause", browserTranslationSetEnabledScript("fixture", false))
            .put("resume", browserTranslationSetEnabledScript("fixture", true))
            .put("applyNew", browserTranslationApplyScript("fixture", listOf("3" to "新段落"), discardUnapplied = false))
        val process = ProcessBuilder("node", fixture.canonicalPath).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(scripts.toString()) }
        val ended = process.waitFor(20, TimeUnit.SECONDS)
        if (!ended) process.destroyForcibly()
        assertTrue("Translation DOM lifecycle timed out", ended)
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.exitValue())
        assertTrue(output, output.contains("translation DOM lifecycle passed"))
        assertTrue(browserTranslationCaptureScript("fixture").contains("form,textarea,input"))
    }
}
