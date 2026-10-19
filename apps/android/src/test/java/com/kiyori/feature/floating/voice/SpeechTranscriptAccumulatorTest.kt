package com.kiyori.feature.floating.voice

import org.junit.Assert.*
import org.junit.Test

class SpeechTranscriptAccumulatorTest {
    @Test fun partialRevisionsReplaceTheCurrentSentence() {
        val transcript = SpeechTranscriptAccumulator()
        transcript.accept("今天下午", false)
        transcript.accept("明天下午", false)
        assertEquals("明天下午", transcript.text)
        assertEquals("", transcript.finalText)
        transcript.accept("明天下午三点。", true)
        transcript.accept("见面", false)
        transcript.accept("见面讨论", false)
        transcript.accept("见面讨论方案", true)
        assertEquals("明天下午三点。见面讨论方案", transcript.finalText)
    }

    @Test fun emptyFinalCannotPromoteAnUnconfirmedPartialAndKeepsCommittedSentences() {
        val transcript = SpeechTranscriptAccumulator()
        transcript.accept("第一句", true)
        transcript.accept("可能错误的草稿", false)
        transcript.accept("", true)
        assertEquals("第一句", transcript.text)
        transcript.clear()
        assertEquals("", transcript.text)
        assertEquals("", transcript.finalText)
    }
}
