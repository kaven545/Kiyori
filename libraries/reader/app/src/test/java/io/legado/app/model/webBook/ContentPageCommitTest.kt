package io.legado.app.model.webBook

import android.app.Application
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.exception.ContentEmptyException
import io.legado.app.support.InMemoryAppDatabaseFixture
import io.legado.app.support.ReaderRobolectricTestRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import splitties.init.injectAsAppCtx

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ContentPageCommitTest {
    private lateinit var fixture: InMemoryAppDatabaseFixture
    private val dao get() = fixture.database.bookChapterDao
    private val chapter = BookChapter(
        bookUrl = "fixture-book", url = "chapter-1", title = "原章", reviewImg = "old",
    ).apply { titleMD5 = "cached" }
    private val writes = mutableListOf<String>()
    private val titleErrors = mutableListOf<Exception>()

    @Before
    fun setUp() {
        val application = RuntimeEnvironment.getApplication()
        application.injectAsAppCtx()
        fixture = InMemoryAppDatabaseFixture(application)
        fixture.database.bookDao.insert(Book(bookUrl = chapter.bookUrl, name = "示例"))
        dao.insert(chapter)
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun stored() = checkNotNull(dao.getChapter(chapter.bookUrl, chapter.index))

    private suspend fun finish(
        needSave: Boolean = true,
        titleRule: String? = "fixture",
        readTitle: () -> String = { "新章https://example.invalid/review" },
        replace: (BookChapter) -> String = { "正文" },
    ) = BookContent.finishChapterContent(
        chapter = chapter,
        needSave = needSave,
        titleRule = titleRule,
        readTitle = { _, _ -> readTitle() },
        onTitleError = { titleErrors.add(it) },
        buildContent = replace,
        updateTitle = {
            writes.add("title")
            dao.update(it)
        },
        // BookHelp 可另写字数，单独记录交付正文的次数。
        saveContent = { writes.add("content:${chapter.title}:$it") },
    )

    private fun assertUnchanged() {
        assertEquals("fixture-book", chapter.bookUrl)
        assertEquals("chapter-1", chapter.url)
        assertEquals("原章", stored().title)
        assertEquals("old", stored().reviewImg)
        assertEquals("原章", chapter.title)
        assertEquals("old", chapter.reviewImg)
        assertEquals("cached", chapter.titleMD5)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun titlePreviewPreservesMemoryResultWithoutUpdatingExistingRow() = runBlocking {
        val result = finish(needSave = false) { draft ->
            assertUnchanged()
            assertNull(draft.titleMD5)
            "预览${draft.title}"
        }
        assertEquals("预览新章", result)
        assertEquals("新章", chapter.title)
        assertEquals("https://example.invalid/review", chapter.reviewImg)
        assertNull(chapter.titleMD5)
        assertEquals("原章", stored().title)
        assertEquals("old", stored().reviewImg)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun titleDiscardedWhenFinalReplacementIsBlank() = runBlocking {
        val error = runCatching { finish { "　　\n" } }.exceptionOrNull()
        assertTrue(error is ContentEmptyException)
        assertUnchanged()
    }

    @Test
    fun titleIsNotPublishedOnReplacementErrorOrChapterKeyChange() = runBlocking {
        val failure = IllegalStateException("fixture")
        assertSame(failure, runCatching { finish { throw failure } }.exceptionOrNull())
        assertUnchanged()
        val redirected = runCatching {
            finish { draft ->
                draft.url = "chapter-2"
                "正文"
            }
        }
        assertTrue(redirected.exceptionOrNull() is IllegalStateException)
        assertUnchanged()
    }

    @Test
    fun titleIsolationAlsoAppliesToReplacementScriptsWithoutATitleRule() = runBlocking {
        val originalMap = chapter.variableMap
        fun edit(draft: BookChapter) {
            draft.title = "替换章"
            draft.reviewImg = "new"
            draft.variable = """{"sample":"value"}"""
        }
        val blank = runCatching {
            finish(titleRule = null) { draft ->
                edit(draft)
                ""
            }
        }
        assertTrue(blank.exceptionOrNull() is ContentEmptyException)
        assertUnchanged()
        val child = launch {
            finish(titleRule = null) { draft ->
                edit(draft)
                cancel()
                "正文"
            }
        }
        child.join()
        assertTrue(child.isCancelled)
        assertUnchanged()
        val wrongBook = runCatching {
            finish(titleRule = null) { draft ->
                edit(draft)
                draft.bookUrl = "other-book"
                "正文"
            }
        }
        assertTrue(wrongBook.exceptionOrNull() is IllegalStateException)
        assertUnchanged()
        assertTrue(originalMap.isEmpty())
        assertNull(chapter.variable)

        finish(needSave = false, titleRule = null) { draft ->
            edit(draft)
            "正文"
        }
        assertEquals("替换章", chapter.title)
        assertNull(chapter.titleMD5)
        assertEquals("new", chapter.reviewImg)
        assertEquals("value", originalMap["sample"])
        assertEquals("原章", stored().title)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun titleCancellationPropagatesAndPreventsPublishing() = runBlocking {
        val cancellation = CancellationException("fixture")
        val error = runCatching { finish(readTitle = { throw cancellation }) }.exceptionOrNull()
        assertSame(cancellation, error)
        assertTrue(titleErrors.isEmpty())
        assertUnchanged()
        val child = launch {
            finish {
                cancel()
                "正文"
            }
        }
        child.join()
        assertTrue(child.isCancelled)
        assertUnchanged()
    }

    @Test
    fun titleAndContentCommitOnceAfterReplacement() = runBlocking {
        val result = finish { draft ->
            assertUnchanged()
            assertEquals("新章", draft.title)
            assertEquals("https://example.invalid/review", draft.reviewImg)
            "正文"
        }
        assertEquals("正文", result)
        assertEquals(listOf("title", "content:新章:正文"), writes)
        assertEquals("新章", stored().title)
        assertEquals("https://example.invalid/review", stored().reviewImg)
        assertNull(chapter.titleMD5)
    }

    @Test
    fun titleRuleFailureIsOptionalAndDoesNotForceAnUpdate() = runBlocking {
        val error = IllegalArgumentException("fixture")
        finish(readTitle = { throw error })
        assertSame(error, titleErrors.single())
        assertEquals("原章", stored().title)
        assertEquals("cached", chapter.titleMD5)
        assertEquals(listOf("content:原章:正文"), writes)
    }
}
