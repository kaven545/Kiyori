package com.kiyori.platform.util

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsSegmenterTest {
    @Test
    fun decimalNumber_isNotSplitByDot() {
        assertEquals(listOf("价格是 12.25 元。"), TtsSegmenter.split("价格是 12.25 元。"))
    }

    @Test
    fun versionNumber_isNotSplitByDot() {
        assertEquals(listOf("当前版本 v1.2 已发布。"), TtsSegmenter.split("当前版本 v1.2 已发布。"))
    }

    @Test
    fun sentenceEndingDot_stillSplitsNormally() {
        assertEquals(listOf("第一句.", "第二句"), TtsSegmenter.split("第一句.第二句"))
    }

    @Test
    fun adaptiveSplit_fastFirstSentenceAndMergesShortFollowingSentences() {
        val text = "好的，我马上帮你查一下，今天北京晴转多云。最高气温二十五度。适合出门散步。"
        val segments = TtsSegmenter.splitAdaptive(text)
        // 首句在达到 8 字后的第一个逗号处极速切出，降低首音延迟
        assertEquals("好的，我马上帮你查一下，", segments.first())
        // 后续多个短句自动合并为连贯语段，减少高频请求和句间停顿
        assertEquals(2, segments.size)
        assertEquals("今天北京晴转多云。最高气温二十五度。适合出门散步。", segments[1])
    }
}
