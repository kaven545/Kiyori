package io.legado.app.data.repository

import android.app.Application
import androidx.room.Room
import io.legado.app.data.AppDatabase
import io.legado.app.data.entities.RssArticle
import io.legado.app.embedded.appCtx
import io.legado.app.help.config.AppConfigStore
import io.legado.app.support.ReaderRobolectricTestRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class RssPageCommitTest {
    private fun article(link: String, sort: String = "新闻", title: String = link) =
        RssArticle(origin = "source", link = link, sort = sort, title = title)

    @Test
    fun overlap() {
        val cursor = RssPageCursor(numbered = false)
        val first = cursor.prepare("1", listOf(article("甲"), article("丙"), article("甲", title = "更新")), "2")
        assertEquals(listOf("更新", "丙"), first.rows.map { it.title })
        cursor.accept(first)
        val incoming = listOf(article("丙"), article("乙"), article("乙", title = "重复"), article("甲"))
        val second = cursor.prepare("2", incoming, "3")
        assertEquals(listOf("丙", "乙", "甲"), second.rows.map { it.title })
        assertTrue(second.rows.zipWithNext().all { (a, b) -> a.order > b.order })
        assertTrue(first.rows.last().order > second.rows.first().order)
        assertEquals("2", cursor.next)
        assertEquals(1, cursor.page)
        cursor.accept(second)
        val overlap = cursor.prepare("3", incoming, "4")
        assertEquals("4", overlap.next)
        cursor.accept(overlap)
        assertThrows(IllegalStateException::class.java) { cursor.prepare("4", incoming, "5") }
        assertEquals("4", cursor.next)
        assertNull(cursor.prepare("4", incoming, "1").next)
        assertNull(cursor.prepare("4", incoming, "  ").next)

        AppConfigStore.init(appCtx)
        val db = Room.inMemoryDatabaseBuilder(appCtx, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.rssArticleDao
            val repository = RssArticleRepository(dao)
            dao.insert(article("乙", sort = "体育", title = "其他分类"))
            runBlocking {
                repository.commitPage(first, paginated = true)
                repository.commitPage(second, paginated = true)
                repository.commitPage(overlap, paginated = true)
            }
            assertEquals("更新", dao.get("source", "甲", "新闻")?.title)
            assertEquals("乙", dao.get("source", "乙", "新闻")?.title)
            assertEquals("其他分类", dao.get("source", "乙", "体育")?.title)
            assertEquals(second.rows[1].order, dao.get("source", "乙", "新闻")?.order)
        } finally {
            db.close()
        }
    }

    @Test
    fun numberedPagesUseTheWholeOutputSequenceInsteadOfTheTemplate() {
        val cursor = RssPageCursor(numbered = true)
        val rows = listOf(article("甲"), article("丙"))
        cursor.accept(cursor.prepare("template", rows, "template"))
        val next = cursor.prepare("template", rows.reversed(), "template")
        assertEquals("template", next.next)
        cursor.accept(next)
        val repeated = cursor.prepare("template", rows, "template")
        assertNull(repeated.next)
        assertTrue(repeated.rows.isEmpty())
    }

    @Test
    fun sameLinkInAnotherCategoryOrSourceIsDistinctAndMissingCursorEndsTheList() {
        val cursor = RssPageCursor(numbered = false)
        val item = article("甲")
        val rows = listOf(item, item.copy(sort = "体育"), item.copy(origin = "other"))
        val first = cursor.prepare("1", rows, null)
        assertEquals(3, first.keys.size)
        assertEquals(3, first.rows.size)
        assertNull(first.next)
        assertNull(cursor.prepare("1", emptyList(), "2").next)
        assertNull(cursor.prepare("1", rows, "1").next)
    }
}
