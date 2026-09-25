package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentNarrationTest {
    @Test fun `stopped narration uses reader anchor while active narration uses its own sentence`() {
        assertEquals(12 to 350, documentNarrationAnchor(DocumentNarrationState(), 12, 350))
        assertEquals(8 to 70, documentNarrationAnchor(DocumentNarrationState(active = true, section = 8, range = 70..90), 12, 350))
        assertEquals(8 to 0, documentNarrationAnchor(DocumentNarrationState(active = true, section = 8, loading = true), 12, 350))
        assertEquals(12 to 350, documentNarrationAnchor(DocumentNarrationState(active = true, section = 12, loading = true), 12, 350))
    }
    private fun spoken(text: String, limit: Int = DOCUMENT_NARRATION_SENTENCE_LIMIT) =
        documentNarrationSentences(text, limit).map { it.text }

    @Test fun `chinese terminators end a sentence and keep their punctuation`() {
        assertEquals(listOf("今天下雨了。", "你带伞了吗？", "带了！"),
            spoken("今天下雨了。你带伞了吗？带了！"))
    }

    @Test fun `newlines and semicolons split lines that carry no sentence punctuation`() {
        assertEquals(listOf("第一行\n", "第二行\n", "甲；", "乙"), spoken("第一行\n第二行\n甲；乙"))
    }

    @Test fun `repeated punctuation and closing quotes stay with the sentence they end`() {
        assertEquals(listOf("他喊道：“快走！”", "然后就跑了……"),
            spoken("他喊道：“快走！”然后就跑了……"))
    }

    /** 英文句点两侧都是数字时不是句末；否则版本号与小数会被念成两句。 */
    @Test fun `english period splits prose but not decimals`() {
        assertEquals(listOf("It rained.", " We stayed in."), spoken("It rained. We stayed in."))
        assertEquals(listOf("圆周率约等于 3.14 这个值。"), spoken("圆周率约等于 3.14 这个值。"))
    }

    @Test fun `oversized sentences split at commas before the limit`() {
        val text = "甲".repeat(30) + "，" + "乙".repeat(30) + "，" + "丙".repeat(30) + "。"
        val parts = documentNarrationSentences(text, limit = 40)
        assertTrue(parts.all { it.text.length <= 40 })
        assertTrue(parts.all { it.text.endsWith("，") || it.text.endsWith("。") })
    }

    /** 没有逗号可断的超长行必须硬切，但不能切开代理对。 */
    @Test fun `oversized sentences without soft breaks are cut without splitting surrogate pairs`() {
        val emoji = "😀"
        val parts = documentNarrationSentences(emoji.repeat(40), limit = 17)
        assertTrue(parts.all { it.text.length <= 17 })
        parts.forEach {
            assertFalse(it.text.first().isLowSurrogate())
            assertFalse(it.text.last().isHighSurrogate())
        }
    }

    @Test fun `blank runs are merged instead of becoming silent sentences`() {
        val sentences = documentNarrationSentences("\n\n开头。\n\n\n结尾。\n\n")
        assertEquals(listOf("\n\n开头。\n\n\n", "结尾。\n\n"), sentences.map { it.text })
        assertEquals(listOf("开头。", "结尾。"), sentences.map { it.speechText })
        assertTrue(sentences.all { it.text.isNotBlank() })
    }

    @Test fun `blank text produces no sentences at all`() {
        assertEquals(emptyList<DocumentNarrationSentence>(), documentNarrationSentences("   \n\t\n "))
        assertEquals(emptyList<DocumentNarrationSentence>(), documentNarrationSentences(""))
    }

    /** 区间要完整覆盖原文且互不重叠：高亮按原文坐标定位，漏字会表现成朗读位置前跳。 */
    @Test fun `ranges cover the source exactly once`() {
        val text = "序章\n\n第一句。第二句！" + "长".repeat(600) + "，收尾。\n\n"
        listOf(DOCUMENT_NARRATION_SENTENCE_LIMIT, 40, 16).forEach { limit ->
            val sentences = documentNarrationSentences(text, limit)
            assertEquals(limit.toString(), 0, sentences.first().start)
            assertEquals(limit.toString(), text.length, sentences.last().end)
            sentences.zipWithNext().forEach { (left, right) -> assertEquals(limit.toString(), left.end, right.start) }
            assertEquals(limit.toString(), text, sentences.joinToString("") { it.text })
            sentences.forEach { assertEquals(text.substring(it.start, it.end), it.text) }
        }
    }

    /** 空白不产生音频，因此上限约束落在非空白字符数上。 */
    @Test fun `no sentence exceeds the limit in audible characters`() {
        val text = ("句子内容".repeat(80) + "。\n\n\n").repeat(3)
        listOf(200, 64, 16).forEach { limit ->
            documentNarrationSentences(text, limit).forEach {
                assertTrue("$limit/${it.text.length}", it.text.count { char -> !char.isWhitespace() } <= limit)
            }
        }
    }

    @Test fun `limit must leave room for punctuation`() {
        assertThrows(IllegalArgumentException::class.java) { documentNarrationSentences("甲。", limit = 15) }
    }

    @Test fun `sentence rejects an inverted range`() {
        assertThrows(IllegalArgumentException::class.java) { DocumentNarrationSentence(5, 4, "x") }
    }
}
