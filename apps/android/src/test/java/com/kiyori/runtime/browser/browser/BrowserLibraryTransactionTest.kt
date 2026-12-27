package com.kiyori.runtime.browser.browser

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkAddressConflict
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BookmarkRemoval
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmark
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkCollection
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkFolder
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryDeleteRange
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.applyWebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.buildBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.entryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.filterWebSessionHistoryEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.folderRemoval
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.historyDeletionKeys
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.isValidWebSessionBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.removeWebSessionHistoryEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.updateWebSessionHistoryTitle
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryFilter
import com.kiyori.feature.browser.decodeBookmarkArchive
import com.kiyori.feature.browser.encodeBookmarkArchive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class BrowserLibraryTransactionTest {
    private val parent = WebSessionBookmarkFolder(1L, "资料", createdAt = 1L)
    private val child = WebSessionBookmarkFolder(2L, "子目录", parentId = 1L, createdAt = 2L)
    private val other = WebSessionBookmarkFolder(3L, "其他", createdAt = 3L)
    private val first = WebSessionBookmark("https://example.org/one", "甲", 11L, 11L, folderId = 1L)
    private val second = WebSessionBookmark("https://example.org/two", "乙", 12L, 12L, folderId = 2L)
    private val third = WebSessionBookmark("https://example.org/three", "丙", 13L, 13L, folderId = 3L)
    private val original = WebSessionBookmarkCollection(listOf(parent, child, other), listOf(first, second, third))
    private val empty = WebSessionBookmarkCollection(emptyList(), emptyList())

    private fun WebSessionBookmarkCollection.applyChange(change: WebSessionBookmarkMutation, now: Long = 100L) =
        applyWebSessionBookmarkMutation(this, change, now)

    @Test
    fun `missing preference is empty but every malformed stored value aborts decoding`() {
        assertEquals(empty, decodeBookmarkCollection(null, null))
        for (invalid in listOf("", " ", "null", "{", "{}", "[{}]")) {
            assertThrows(IllegalArgumentException::class.java) { decodeBookmarkCollection(invalid, null) }
            assertThrows(IllegalArgumentException::class.java) { decodeBookmarkCollection(null, invalid) }
            assertThrows(IllegalArgumentException::class.java) {
                decodeStoredBrowserRows<WebSessionHistoryEntry>(Json, invalid)
            }
        }
    }

    @Test
    fun `legacy records keep identity while unknown fields remain readable`() {
        val json = """[{"url":"https://e.test/","title":"旧","createdAt":12,"updatedAt":23,"future":1}]"""
        val item = decodeBookmarkCollection(null, json).bookmarks.single()
        assertEquals(12L, item.id)
        assertEquals(12L, item.order)
        assertFalse(item.secret)
        assertNull(item.folderId)
    }

    @Test
    fun `invalid cross references never become writable snapshots`() {
        val folderJson = """[{"id":1,"title":"目录","createdAt":1}]"""
        val item = """{"url":"https://e.test/","title":"旧","createdAt":12,"updatedAt":23,"folderId":1}"""
        assertThrows(IllegalArgumentException::class.java) { decodeBookmarkCollection(null, "[$item]") }
        assertThrows(IllegalArgumentException::class.java) { decodeBookmarkCollection(folderJson, "[$item,$item]") }
        assertThrows(IllegalArgumentException::class.java) {
            decodeBookmarkCollection(folderJson, "[${item.replace("12", "1")}]")
        }
        assertTrue(decodeBookmarkCollection(folderJson, "[$item]").validStructure())
    }

    @Test
    fun `confirmed folder deletion excludes unrelated concurrent edits`() {
        val selection = original.folderRemoval(parent, keepFolders = false)
        val newer = third.copy(title = "名称已变更")
        val current = original.copy(bookmarks = listOf(first, second, newer))
        val after = current.applyChange(WebSessionBookmarkMutation.RemoveConfirmed(selection))
        assertEquals(listOf(other), after.folders)
        assertEquals(listOf(newer), after.bookmarks)
    }

    @Test
    fun `folder clear keeps all directories and fails on changed membership`() {
        val action = WebSessionBookmarkMutation.RemoveConfirmed(original.folderRemoval(parent, keepFolders = true))
        val after = original.applyChange(action)
        assertEquals(original.folders, after.folders)
        assertEquals(listOf(third), after.bookmarks)
        val movedIn = original.copy(bookmarks = listOf(first, second, third.copy(folderId = 2L)))
        val movedOut = original.copy(bookmarks = listOf(first, second.copy(folderId = 3L), third))
        val edited = original.copy(bookmarks = listOf(first.copy(title = "新"), second, third))
        val newChild = original.copy(folders = original.folders + child.copy(id = 4L))
        val renamed = original.copy(folders = listOf(parent, child.copy(title = "改名"), other))
        for (changed in listOf(movedIn, movedOut, edited, newChild, renamed)) {
            assertThrows(IllegalStateException::class.java) { changed.applyChange(action) }
        }
    }

    @Test
    fun `single deletion checks the whole frozen record`() {
        val action = WebSessionBookmarkMutation.RemoveConfirmed(BookmarkRemoval(emptyMap(), mapOf(first.id to first), true))
        val changed = original.copy(bookmarks = listOf(first.copy(folderId = 2L), second, third))
        assertThrows(IllegalStateException::class.java) { changed.applyChange(action) }
        assertEquals(listOf(second, third), original.applyChange(action).bookmarks)
    }

    @Test
    fun `edit collision does not silently consume an existing bookmark`() {
        val draft = WebSessionBookmarkDraft("另一个标题", first.url, "", first.folderId)
        assertThrows(BookmarkAddressConflict::class.java) {
            original.applyChange(WebSessionBookmarkMutation.UpdateBookmark(second.id, draft))
        }
        assertEquals(3, original.bookmarks.size)
    }

    @Test
    fun `move collision and secret space collision both leave source intact`() {
        val copy = second.copy(url = first.url)
        val source = original.copy(bookmarks = listOf(first, copy))
        assertThrows(BookmarkAddressConflict::class.java) {
            source.applyChange(WebSessionBookmarkMutation.MoveBookmark(copy.id, first.folderId))
        }
        val hidden = copy.copy(folderId = null, secret = true)
        assertThrows(BookmarkAddressConflict::class.java) {
            original.copy(bookmarks = listOf(first, hidden)).applyChange(
                WebSessionBookmarkMutation.SetBookmarkSecret(first.id, true),
            )
        }
    }

    @Test
    fun `changing folder in editor appends to the new siblings`() {
        val draft = WebSessionBookmarkDraft(first.title, first.url, "", child.id)
        val changed = original.applyChange(WebSessionBookmarkMutation.UpdateBookmark(first.id, draft))
        val moved = changed.bookmarks.single { it.id == first.id }
        assertEquals(second.order + 1, moved.order)
        assertEquals(child.id, moved.folderId)
        assertEquals(100L, moved.updatedAt)
    }

    @Test
    fun `dragging a stale list cannot reorder another scope`() {
        assertThrows(IllegalStateException::class.java) {
            original.applyChange(WebSessionBookmarkMutation.SetFolderOrder(null, false, listOf(1L, 2L)))
        }
        assertThrows(IllegalStateException::class.java) {
            original.applyChange(WebSessionBookmarkMutation.SetBookmarkOrder(1L, false, listOf(11L, 12L)))
        }
    }

    @Test
    fun `same title sibling folders and same address rows both round trip`() {
        val twin = other.copy(title = parent.title)
        val duplicate = first.copy(id = 20L, title = "相同地址的另一份", order = 20L)
        val source = original.copy(
            folders = listOf(twin, child, parent),
            bookmarks = listOf(first, second, third, duplicate),
        )
        val archive = source.buildBookmarkArchive(null, false)
        val importAction = WebSessionBookmarkMutation.ImportArchive(archive, false)
        val restored = empty.applyChange(importAction)
        assertEquals(2, restored.folders.count { it.title == parent.title })
        assertEquals(2, restored.bookmarks.count { it.url == first.url })
        assertEquals(source.bookmarks.map { it.title }.toSet(), restored.bookmarks.map { it.title }.toSet())
        assertEquals(restored, restored.applyChange(importAction, 500L))
    }

    @Test
    fun `reimport after storage round trip preserves the identity of tied bookmark occurrences`() {
        fun reload(collection: WebSessionBookmarkCollection, sorted: Boolean = true) = decodeBookmarkCollection(
            Json.encodeToString(collection.folders), Json.encodeToString(collection.bookmarks), sorted = sorted,
        )
        val earlier = first.copy(id = 22L, folderId = null, order = 7L, updatedAt = 90L)
        val later = earlier.copy(id = 11L, createdAt = 4L, updatedAt = 80L)
        val hidden = earlier.copy(id = 33L, secret = true)
        val initial = reload(original.copy(bookmarks = listOf(later, second, hidden, earlier)), sorted = false)
        val archive = WebSessionBookmarkArchive(
            folders = emptyList(),
            bookmarks = listOf(
                earlier.copy(title = "X", iconUrl = "https://example.org/x", order = 1L),
                later.copy(title = "Y", iconUrl = "https://example.org/y", order = 2L),
                third.copy(folderId = null, order = 3L),
            ),
        )
        val action = WebSessionBookmarkMutation.ImportArchive(archive, false)
        val written = initial.applyStoredBookmarkMutation(action, 100L)
        val once = reload(written)
        val root = once.bookmarks.filter { it.folderId == null && !it.secret }
        assertEquals(listOf(22L, 11L, 100L), root.map { it.id })
        assertEquals(listOf("X", "Y", third.title), root.map { it.title })
        assertEquals(archive.bookmarks.map { it.iconUrl }, root.map { it.iconUrl })
        assertEquals(listOf(earlier.createdAt, later.createdAt, 100L), root.map { it.createdAt })
        assertTrue(root.all { it.updatedAt == 100L })
        assertTrue(once.bookmarks.containsAll(listOf(hidden, second)))
        val repeated = reload(written, sorted = false).applyStoredBookmarkMutation(action, 120L)
        assertEquals(written, repeated)
        assertEquals(once, reload(repeated))
    }

    @Test
    fun `import does not renumber siblings when their relative order remains stable`() {
        val a = first.copy(folderId = null, order = 7L, updatedAt = 90L)
        val b = a.copy(id = 22L, order = 7L, updatedAt = 80L)
        val archive = WebSessionBookmarkArchive(folders = emptyList(), bookmarks = listOf(a.copy(title = "X")))
        val merged = empty.copy(bookmarks = listOf(b, a)).applyStoredBookmarkMutation(
            WebSessionBookmarkMutation.ImportArchive(archive, false), 100L,
        )
        assertEquals(listOf(b, a.copy(title = "X", updatedAt = 100L)), merged.bookmarks)
    }

    @Test
    fun `import remaps only to selected secret space`() {
        val archive = original.buildBookmarkArchive(1L, false)
        val result = original.applyChange(WebSessionBookmarkMutation.ImportArchive(archive, true))
        assertEquals(original.folders, result.folders.filterNot { it.secret })
        assertEquals(original.bookmarks, result.bookmarks.filterNot { it.secret })
        assertEquals(2, result.bookmarks.count { it.secret })
        assertTrue(result.validStructure())
    }

    @Test
    fun `mixed space archive and links across spaces are rejected`() {
        val hidden = second.copy(secret = true)
        assertFalse(isValidWebSessionBookmarkArchive(WebSessionBookmarkArchive(
            folders = listOf(parent, child), bookmarks = listOf(first, hidden),
        )))
        assertFalse(isValidWebSessionBookmarkArchive(WebSessionBookmarkArchive(
            folders = listOf(parent, child.copy(secret = true)), bookmarks = emptyList(),
        )))
        assertFalse(isValidWebSessionBookmarkArchive(WebSessionBookmarkArchive(
            folders = emptyList(), bookmarks = listOf(first.copy(folderId = null), hidden.copy(folderId = null)),
        )))
    }

    @Test
    fun `file and text encoders use a common versioned format`() {
        val archive = original.buildBookmarkArchive(null, false)
        val file = encodeBookmarkArchive(archive, clipboard = false).text()
        val text = encodeBookmarkArchive(archive, clipboard = true).clipboardText()
        assertEquals(file, text)
        assertEquals(archive, decodeBookmarkArchive("\uFEFF$file"))
        assertThrows(IllegalArgumentException::class.java) {
            decodeBookmarkArchive("""{"version": 2, "folders": [], "bookmarks": []}""")
        }
    }

    @Test
    fun `different hash routes on one page remain separate bookmarks`() {
        fun add(route: String) = WebSessionBookmarkMutation.SaveBookmark(
            WebSessionBookmarkDraft("", "https://example.org/#/$route", "", null), false,
        )
        val result = empty.applyChange(add("one")).applyChange(add("two"))
        assertEquals(listOf("https://example.org/#/one", "https://example.org/#/two"), result.bookmarks.map { it.url })
        assertEquals(2, result.bookmarks.map { it.id }.distinct().size)
    }

    @Test
    fun `time range deletion freezes search results and preserves revisits`() {
        val target = WebSessionHistoryEntry("https://a.test/", "搜索词", 4_000_000L)
        val old = target.copy(url = "https://old.test/", visitedAt = 1L)
        val hidden = target.copy(title = "另一个标题", url = "https://b.test/")
        val media = target.copy(category = WebSessionHistoryCategory.VIDEO)
        val rows = listOf(target, old, hidden, media)
        val shown = filterWebSessionHistoryEntries(rows, WebSessionHistoryFilter.WEB, "搜索词")
        val keys = historyDeletionKeys(shown, WebSessionHistoryCategory.WEB, WebSessionHistoryDeleteRange.PAST_HOUR, 5_000_000L)
        assertEquals(setOf(target.entryKey()), keys)
        val next = target.copy(visitedAt = target.visitedAt + 1)
        val newer = listOf(next, old, hidden, media)
        assertEquals(newer, removeWebSessionHistoryEntries(newer, keys))
        assertEquals(setOf(target.entryKey(), old.entryKey()), historyDeletionKeys(
            shown, WebSessionHistoryCategory.WEB, WebSessionHistoryDeleteRange.ALL_TIME, 5_000_000L,
        ))
    }

    @Test
    fun `title callback cannot overwrite useful titles with blank or affect a video`() {
        val target = WebSessionHistoryEntry("https://a.test/", "正确标题", 10)
        val video = target.copy(category = WebSessionHistoryCategory.VIDEO)
        val current = listOf(video, target)
        for (title in listOf("  ", target.url, target.title)) {
            assertSame(current, updateWebSessionHistoryTitle(current, target.url, title))
        }
        val changed = updateWebSessionHistoryTitle(current, target.url, " 新标题 ")
        assertEquals(video, changed.first())
        assertEquals(target.copy(title = "新标题"), changed.last())
    }
}
