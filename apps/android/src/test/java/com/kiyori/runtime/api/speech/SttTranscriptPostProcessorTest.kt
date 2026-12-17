package com.kiyori.runtime.api.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class SttTranscriptPostProcessorTest {
    @Test
    fun replacesHotwordsIgnoringInterstitialSpacesAndCase() {
        val options = SttTranscriptPostProcessor.Options(
            enabled = true,
            trimShortTrailingPeriod = true,
            normalizeCjkLatinSpacing = false,
            hotwordsRaw = "基优里=Kiyori\nkiyori=Kiyori\n豆 包=豆包",
        )
        assertEquals(
            "请打开 Kiyori 设置",
            SttTranscriptPostProcessor.process("请打开 基 优 里 设置。", options),
        )
        assertEquals(
            "使用豆包语音",
            SttTranscriptPostProcessor.process("使用豆 包语音。", options),
        )
    }

    @Test
    fun trimsTrailingPeriodOnlyForSingleShortUtterance() {
        val options = SttTranscriptPostProcessor.Options(enabled = true, trimShortTrailingPeriod = true)
        assertEquals("打开设置", SttTranscriptPostProcessor.process("打开设置。", options))
        // 含内部逗号或多句较长回复保留完整标点
        assertEquals(
            "好的，今天天气不错。",
            SttTranscriptPostProcessor.process("好的，今天天气不错。", options),
        )
        // 小数/省略号不误删
        assertEquals("版本 v1.2", SttTranscriptPostProcessor.process("版本 v1.2", options))
        assertEquals("嗯...", SttTranscriptPostProcessor.process("嗯...", options))
    }

    @Test
    fun normalizesCjkLatinSpacingWhenEnabled() {
        val options = SttTranscriptPostProcessor.Options(
            enabled = true,
            trimShortTrailingPeriod = false,
            normalizeCjkLatinSpacing = true,
        )
        assertEquals(
            "使用 Android16 和 Kotlin 开发。",
            SttTranscriptPostProcessor.process("使用Android16和Kotlin开发。", options),
        )
    }
}
