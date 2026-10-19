package com.kiyori.feature.toolbox.screens.htmlpackager

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HtmlProjectEntryTest {
    @get:Rule val directory = TemporaryFolder()
    @Test fun selectedEntryIsCopiedAndOriginalLinksRemainAvailable() {
        val root = directory.newFolder("staging")
        val html = "<a href='start.htm'>Start</a><script src='js/app.js'></script>"
        File(root, "start.htm").writeText(html)
        File(root, "index.html").writeText("old entry")
        prepareHtmlProjectEntry(root, "start.htm")
        assertEquals(html, File(root, "index.html").readText())
        assertEquals(html, File(root, "start.htm").readText())
        prepareHtmlProjectEntry(root, "index.html")
        assertEquals(html, File(root, "index.html").readText())
    }
    @Test fun traversalMissingAndNonHtmlEntriesAreRejected() {
        val root = directory.newFolder("staging")
        File(root, "script.js").writeText("alert(1)")
        listOf("../index.html", "nested/index.html", "nested\\index.html", "absent.html", "script.js", "..")
            .forEach { assertThrows(it, IllegalArgumentException::class.java) { prepareHtmlProjectEntry(root, it) } }
    }
}
