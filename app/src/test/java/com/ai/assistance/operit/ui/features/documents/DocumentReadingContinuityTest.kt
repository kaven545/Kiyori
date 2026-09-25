package com.ai.assistance.operit.ui.features.documents

import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class DocumentReadingContinuityTest {
    @Test fun `first backward page ends before original first line even with unused height`() {
        val lines = listOf(DocumentNovelPageLine(0f, 90f), DocumentNovelPageLine(90f, 180f),
            DocumentNovelPageLine(180f, 200f), DocumentNovelPageLine(200f, 220f))
        val distance = documentNovelPageBackwardOffset(180f, 330f, lines, -150f)
        assertEquals(-90f, distance, .001f)
        val top = 180f + distance
        val end = minOf(top + 150f, 180f)
        val bounds = documentNovelPageVisibleBounds(top, end, lines)
        assertEquals(listOf(1), lines.indices.filter { lines[it].top >= bounds.first && lines[it].bottom <= bounds.second })
    }
    @Test fun `quick flick commits but short slow or reversed drag cancels`() {
        assertTrue(documentReadingCompletesDrag(-100f, 400, 20, -100f, 800f, 8f))
        assertTrue(documentReadingCompletesDrag(-35f, 400, 20, -1200f, 800f, 8f))
        assertFalse(documentReadingCompletesDrag(-35f, 400, 20, -300f, 800f, 8f))
        assertFalse(documentReadingCompletesDrag(-35f, 400, 20, 1200f, 800f, 8f))
        assertFalse(documentReadingCompletesDrag(-3f, 400, 20, -1200f, 800f, 8f))
    }
    @Test fun `image boundary cannot be skipped while looking for the next text line`() {
        val lines = listOf(DocumentNovelPageLine(0f, 30f), DocumentNovelPageLine(50f, 650f, image = true),
            DocumentNovelPageLine(670f, 700f))
        assertEquals(50f, documentNovelPageForwardOffset(0f, 300f, lines, Float.NaN), .001f)
        assertEquals(300f, documentNovelPageForwardOffset(50f, 350f, lines, Float.NaN), .001f)
        assertEquals(0f, documentNovelPageAlignmentOffset(350f, lines)!!, .001f)
        assertEquals(0f, documentNovelPreviousPageAlignmentOffset(350f, lines)!!, .001f)
        assertEquals(320f, documentNovelPageForwardOffset(350f, 650f, lines, Float.NaN), .001f)
        assertEquals(50f to 350f, documentNovelPageVisibleBounds(50f, 350f, lines))
    }
    @Test fun `subpixel page start never hides the first complete line`() {
        for (error in listOf(-.5f, -.25f, 0f, .25f, .5f)) {
            val lines = listOf(DocumentNovelPageLine(40f + error, 70f + error),
                DocumentNovelPageLine(70f + error, 100f + error), DocumentNovelPageLine(100f + error, 130f + error))
            val bounds = documentNovelPageVisibleBounds(40f, 100f, lines)
            assertTrue("first line error=$error", bounds.first <= lines.first().top)
            assertTrue("last line error=$error", bounds.second >= lines[1].bottom)
            assertEquals(60f + error, documentNovelPageForwardOffset(40f, 100f, lines, Float.NaN), .001f)
        }
    }

    @Test fun `landing in paragraph or section spacing aligns the next text line`() {
        val lines = listOf(DocumentNovelPageLine(0f, 24f), DocumentNovelPageLine(68f, 104f))
        assertEquals(38f, documentNovelPageAlignmentOffset(30f, lines)!!, .001f)
        assertEquals(38f, documentNovelPreviousPageAlignmentOffset(30f, lines)!!, .001f)
    }

    @Test fun `thousands of variable height lines occur once across integer scroll pages`() {
        for (height in listOf(127.25f, 303.7f, 721.1f)) {
            var y = 0f
            val lines = (0 until 3000).map { index ->
                if (index % 7 == 0) y += 17.35f
                val top = y
                y += if (index % 29 == 0) 53.75f else 24.3f
                DocumentNovelPageLine(top, y)
            }
            assertContinuousPages(lines, height)
        }
    }

    companion object {
        /** 模拟 LazyList 的整数锚点；以实际绘制区间核对行归属，而非只断言位移函数。 */
        internal fun assertContinuousPages(lines: List<DocumentNovelPageLine>, height: Float) {
            var scroll = lines.first().top.roundToInt()
            val seen = ArrayList<Int>()
            val anchors = ArrayList<Int>()
            repeat(lines.size + 1) {
                anchors += scroll
                val local = lines.map { DocumentNovelPageLine(it.top - scroll, it.bottom - scroll) }
                val (top, bottom) = documentNovelPageVisibleBounds(0f, height, local)
                val visible = local.indices.filter { local[it].top >= top && local[it].bottom <= bottom }
                assertTrue("page $scroll must have complete text", visible.isNotEmpty())
                seen.addAll(visible)
                if (visible.last() == lines.lastIndex) {
                    assertEquals("every source line exactly once", lines.indices.toList(), seen)
                    // 回翻到记录的同一整数锚点，不能因重新取整改变行归属。
                    val reverse = anchors.asReversed().flatMap { anchor ->
                        val page = lines.map { DocumentNovelPageLine(it.top - anchor, it.bottom - anchor) }
                        val bounds = documentNovelPageVisibleBounds(0f, height, page)
                        page.indices.filter { page[it].top >= bounds.first && page[it].bottom <= bounds.second }.asReversed()
                    }
                    assertEquals(lines.indices.reversed().toList(), reverse)
                    return
                }
                val distance = documentNovelPageForwardOffset(0f, height, local, Float.NaN)
                assertTrue("next unread line must be measured", distance.isFinite())
                scroll += distance.roundToInt()
            }
            fail("pagination did not terminate")
        }
    }
}
