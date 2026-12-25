package com.kiyori.feature.documents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentRefactorTest {

    private val sampleRecords = listOf(
        RecentDocument("Q4报告.docx", "/storage/emulated/0/Docs/Q4报告.docx", "android", section = 2, favorite = true),
        RecentDocument("预算表.xlsx", "/storage/emulated/0/Docs/预算表.xlsx", "android", section = 1, favorite = false),
        RecentDocument("架构设计.pdf", "/home/user/架构设计.pdf", "linux", section = 4, favorite = true),
        RecentDocument("隐藏笔记.md", "/storage/emulated/0/Docs/隐藏笔记.md", "android", section = 0, favorite = true, historyRemoved = true),
        RecentDocument("旧草稿.txt", "/storage/emulated/0/Docs/旧草稿.txt", "android", section = 0, offset = 120, favorite = false, historyRemoved = true),
        RecentDocument("三体.epub", "content://com.android.providers/doc/42", "android", section = 3, favorite = false),
        RecentDocument("Main.kt", "/home/user/src/Main.kt", "linux", section = 0, favorite = false),
    )

    @Test
    fun `countDocumentRecords matches projectDocumentRecords size across all filter combinations`() {
        val queries = listOf("", "报告", "Q4", "不存在", "  .pdf ")
        for (favorites in listOf(false, true)) {
            for (query in queries) {
                for (filter in DocumentListFilter.entries) {
                    for (source in DocumentListSource.entries) {
                        val expected = projectDocumentRecords(
                            records = sampleRecords,
                            query = query,
                            favorites = favorites,
                            filter = filter,
                            sort = DocumentListSort.RECENT,
                            source = source,
                        ).size
                        val actual = countDocumentRecords(
                            records = sampleRecords,
                            query = query,
                            favorites = favorites,
                            filter = filter,
                            source = source,
                        )
                        assertEquals(
                            "Mismatch for favorites=$favorites query='$query' filter=$filter source=$source",
                            expected,
                            actual,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `visibleDocumentSelection synchronously excludes hidden records after tab or filter change`() {
        val recentVisible = projectDocumentRecords(
            sampleRecords, "", favorites = false, DocumentListFilter.ALL, DocumentListSort.RECENT,
        )
        val hiddenDoc = sampleRecords.first { it.name == "隐藏笔记.md" }
        val visibleDoc = sampleRecords.first { it.name == "Q4报告.docx" }

        // 即使选中集合残留历史隐藏记录，同步交集必须立即排除
        val selected = setOf(hiddenDoc.recordKey(), visibleDoc.recordKey())
        val effectiveRecent = visibleDocumentSelection(selected, recentVisible)
        assertEquals(setOf(visibleDoc.recordKey()), effectiveRecent)

        // 切至收藏标签后，收藏的隐藏笔记重新可见，同步交集保留之
        val favoriteVisible = projectDocumentRecords(
            sampleRecords, "", favorites = true, DocumentListFilter.ALL, DocumentListSort.RECENT,
        )
        val effectiveFavorites = visibleDocumentSelection(selected, favoriteVisible)
        assertEquals(setOf(hiddenDoc.recordKey(), visibleDoc.recordKey()), effectiveFavorites)
    }

    @Test
    fun `display item projection computes progress badges and kind labels once`() {
        val items = projectDocumentDisplayItems(sampleRecords)
        val byName = items.associateBy { it.row.name }

        assertEquals("第 5 页", byName.getValue("架构设计.pdf").progressBadge)
        assertEquals("工作表 2", byName.getValue("预算表.xlsx").progressBadge)
        assertEquals("第 4 章", byName.getValue("三体.epub").progressBadge)
        assertEquals("第 3 节", byName.getValue("Q4报告.docx").progressBadge)
        assertEquals("已阅读", byName.getValue("旧草稿.txt").progressBadge)
        assertNull(byName.getValue("Main.kt").progressBadge)
        assertEquals(DocumentKind.PDF, byName.getValue("架构设计.pdf").kind)
    }

    @Test
    fun `DocumentLocalFileIdentityCache hits on same metadata invalidates on edit and bounds capacity`() {
        val cache = DocumentLocalFileIdentityCache(maxEntries = 2)
        cache.put("doc1", length = 1024L, lastModified = 100L, identity = "hash-1")
        assertEquals("hash-1", cache.get("doc1", length = 1024L, lastModified = 100L))

        // 文件修改时间变化 -> 自动失效
        assertNull(cache.get("doc1", length = 1024L, lastModified = 200L))
        assertEquals(0, cache.size())

        // 长度变化 -> 自动失效
        cache.put("doc1", length = 1024L, lastModified = 200L, identity = "hash-1b")
        assertNull(cache.get("doc1", length = 2048L, lastModified = 200L))

        // LRU 淘汰
        cache.put("a", 10L, 1L, "ha")
        cache.put("b", 20L, 2L, "hb")
        // 访问 a 使其刷新为最近使用
        assertEquals("ha", cache.get("a", 10L, 1L))
        cache.put("c", 30L, 3L, "hc")
        assertEquals(2, cache.size())
        assertEquals("ha", cache.get("a", 10L, 1L))
        assertNull(cache.get("b", 20L, 2L))
        assertEquals("hc", cache.get("c", 30L, 3L))
    }

    @Test
    fun `DocumentInkStrokeDraftBuffer deduplicates adjacent points caps at 4096 and commits immutable copy`() {
        val buffer = DocumentInkStrokeDraftBuffer()
        val p0 = DocumentInkPoint(0.1f, 0.2f)
        val p1 = DocumentInkPoint(0.2f, 0.3f)

        buffer.begin(page = 2, color = 0xFF112233.toInt(), width = 0.004f, highlighter = true, firstPoint = p0)
        assertTrue(buffer.isActive)
        assertFalse("Duplicate adjacent point should be ignored", buffer.append(p0))
        assertTrue(buffer.append(p1))
        assertEquals(2, buffer.pointCount)

        val live = buffer.liveStrokeForDraw()!!
        assertEquals(2, live.points.size)
        assertTrue(live.highlighter)

        val committed = buffer.commitAndClear()!!
        assertFalse(buffer.isActive)
        assertEquals(0, buffer.pointCount)
        assertEquals(listOf(p0, p1), committed.points)

        // 再次复用缓冲不得污染之前已提交的不可变副本
        buffer.begin(page = 2, color = 0, width = 0.002f, highlighter = false, firstPoint = DocumentInkPoint(0.9f, 0.9f))
        assertEquals(listOf(p0, p1), committed.points)

        // 上限保护
        buffer.clear()
        buffer.begin(page = 0, color = 0, width = 0.006f, highlighter = false, firstPoint = DocumentInkPoint(0f, 0f))
        repeat(DOCUMENT_INK_MAX_POINTS_PER_STROKE + 50) { i ->
            buffer.append(DocumentInkPoint((i + 1) / 10000f, 0.5f))
        }
        assertEquals(DOCUMENT_INK_MAX_POINTS_PER_STROKE, buffer.pointCount)
    }
}
