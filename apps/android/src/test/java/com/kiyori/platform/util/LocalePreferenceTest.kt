package com.kiyori.platform.util

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalePreferenceTest {
    @Test
    fun `preferred language preserves follow-system distinctly from explicit codes`() {
        assertEquals(LocaleUtils.LanguageCodes.AUTO, LocaleUtils.normalizePreferredLanguageCode(null))
        assertEquals(LocaleUtils.LanguageCodes.AUTO, LocaleUtils.normalizePreferredLanguageCode(""))
        assertEquals(LocaleUtils.LanguageCodes.AUTO, LocaleUtils.normalizePreferredLanguageCode("   "))
        assertEquals(LocaleUtils.LanguageCodes.AUTO, LocaleUtils.normalizePreferredLanguageCode("system"))
        assertEquals(LocaleUtils.LanguageCodes.AUTO, LocaleUtils.normalizePreferredLanguageCode("SYSTEM"))
    }

    @Test
    fun `explicit language codes normalize legacy aliases and regional variants`() {
        assertEquals(LocaleUtils.LanguageCodes.CHINESE, LocaleUtils.normalizePreferredLanguageCode("zh"))
        assertEquals(LocaleUtils.LanguageCodes.CHINESE, LocaleUtils.normalizePreferredLanguageCode("zh_CN"))
        assertEquals(LocaleUtils.LanguageCodes.ENGLISH, LocaleUtils.normalizePreferredLanguageCode("en-US"))
        assertEquals(LocaleUtils.LanguageCodes.PORTUGUESE_BRAZIL, LocaleUtils.normalizePreferredLanguageCode("pt"))
        assertEquals(LocaleUtils.LanguageCodes.INDONESIAN, LocaleUtils.normalizePreferredLanguageCode("in"))
        assertEquals(LocaleUtils.LanguageCodes.KOREAN, LocaleUtils.normalizePreferredLanguageCode("ko"))
    }
}
