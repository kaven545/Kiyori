package io.legado.app.model.localBook

import android.app.Application
import io.legado.app.data.entities.BookChapter
import io.legado.app.support.ReaderRobolectricTestRunner
import io.legado.embedded.jsoup.Jsoup
import io.legado.embedded.jsoup.select.Elements
import me.ag2s.epublib.domain.Resource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EpubCrossResourceTest {
    private val first = Resource(
        """<p>M0</p><p id="start">M1</p><p id="end">M2</p><p>M3</p>""".toByteArray(),
        "Text/A.xhtml",
    )
    private val middle = Resource("""<p id="end">M4</p>""".toByteArray(), "Text/middle.xhtml")
    private val last = Resource(
        """<p>M5</p><p id="end">M6</p><p>M7</p>""".toByteArray(),
        "Text/B.xhtml",
    )
    private val chapter = BookChapter(url = "Text/A.xhtml#start", startFragmentId = "start", endFragmentId = "end")

    private fun bodies(contents: List<Resource>, current: BookChapter, nextUrl: String): Elements? =
        epubChapterBodies(contents, current, nextUrl) { resource, start, end ->
            val body = Jsoup.parse(String(resource.data, Charsets.UTF_8)).body()
            LocalBookSemanticHtml.cutChapterBody(body, start, end)
            body
        }

    private fun assertMarkers(expected: String, elements: Elements?) {
        val bodies = requireNotNull(elements)
        val markers = Regex("M[0-9]")
        for (channel in listOf(bodies.text(), LocalBookSemanticHtml.plainText(bodies.outerHtml()))) {
            assertEquals(expected, markers.findAll(channel).joinToString(" ") { it.value })
        }
    }

    @Test
    fun crossResourceEndOnlyCutsTheResourceThatOwnsIt() {
        val resources = listOf(first, middle, last)
        val next = BookChapter(url = "Text/B.xhtml#end", startFragmentId = "end")
        assertMarkers("M6 M7", bodies(resources, next, ""))
        assertMarkers("M1 M2 M3 M4 M5", bodies(resources, chapter, next.url))
        assertMarkers("M6 M7", bodies(resources, next, ""))
    }

    @Test
    fun sameResourceKeepsItsExclusiveEndAndSpinePagesStopBeforeTheNextFile() {
        val resources = listOf(first, last)
        assertMarkers("M1", bodies(resources, chapter, "Text/A.xhtml#end"))
        val page = BookChapter(url = "Text/A.xhtml")
        assertMarkers("M0 M1 M2 M3", bodies(resources, page, "Text/B.xhtml"))
        assertMarkers("M5 M6 M7", bodies(resources, BookChapter(url = "Text/B.xhtml"), ""))
    }

    @Test
    fun aContainerIsTitleOnlyButAnAbsentChapterResourceIsNotABlankPage() {
        val container = BookChapter(url = "epub-toc://0", isVolume = true)
        assertTrue(requireNotNull(bodies(listOf(first), container, "")).isEmpty())
        assertNull(bodies(emptyList(), chapter, ""))
        assertNull(bodies(listOf(last), chapter, "Text/B.xhtml#end"))
    }
}
