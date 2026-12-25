package io.legado.app.embedded

import android.app.Application
import android.content.Intent
import android.content.res.Resources
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderAppearanceAndLocaleSyncTest {

    @After
    fun tearDown() {
        ReaderDesignOwner.resetForTest()
    }

    @Test
    fun acceptEnforcesMonotonicRevisionGuardAndParsesGlobalAppearanceFields() {
        val rev5 = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 5L)
            putExtra("kiyori.appearance.system", false)
            putExtra("kiyori.appearance.dark", true)
            putExtra("kiyori.appearance.language", "en")
            putExtra("kiyori.appearance.accentSource", "custom")
            putExtra("kiyori.appearance.accentPreset", "sakura")
            putExtra("kiyori.appearance.customAccentArgb", 0xFFCC4488.toInt())
            putExtra("kiyori.appearance.themePackId", "sakura-mist")
            putExtra("kiyori.appearance.surfacePreset", "matte")
            putExtra("kiyori.appearance.cornerScale", 1.25f)
            putExtra("kiyori.appearance.reduceTransparency", true)
            putExtra("kiyori.appearance.reduceMotion", true)
            putExtra("kiyori.appearance.scale", 1.15f)
        }

        ReaderDesignOwner.accept(rev5)
        val first = assertNotNullAndReturn(ReaderDesignOwner.appearance)
        assertEquals(5L, first.revision)
        assertFalse(first.useSystemTheme)
        assertTrue(first.darkTheme)
        assertEquals("en", first.languageCode)
        assertEquals("custom", first.accentSource)
        assertEquals("sakura", first.accentPresetId)
        assertEquals(0xFFCC4488.toInt(), first.customAccentArgb)
        assertEquals("sakura-mist", first.activeThemePackId)
        assertEquals("matte", first.surfacePreset)
        assertEquals(1.25f, first.cornerScale, 0.001f)
        assertTrue(first.reduceTransparency)
        assertTrue(first.reduceMotion)
        assertEquals(1.15f, first.fontScale, 0.001f)

        // Stale lower revision must be rejected to prevent out-of-order Intent rollback.
        val staleRev3 = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 3L)
            putExtra("kiyori.appearance.dark", false)
            putExtra("kiyori.appearance.language", "zh-TW")
            putExtra("kiyori.appearance.accentPreset", "forest")
            putExtra("kiyori.appearance.themePackId", "forest-glass")
        }
        ReaderDesignOwner.accept(staleRev3)
        val afterStale = assertNotNullAndReturn(ReaderDesignOwner.appearance)
        assertEquals(5L, afterStale.revision)
        assertTrue(afterStale.darkTheme)
        assertEquals("en", afterStale.languageCode)
        assertEquals("sakura", afterStale.accentPresetId)
        assertEquals("sakura-mist", afterStale.activeThemePackId)

        // Newer revision must update live.
        val newerRev6 = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 6L)
            putExtra("kiyori.appearance.system", true)
            putExtra("kiyori.appearance.dark", false)
            putExtra("kiyori.appearance.language", "ko")
            putExtra("kiyori.appearance.accentPreset", "forest")
            putExtra("kiyori.appearance.themePackId", "forest-glass")
            putExtra("kiyori.appearance.surfacePreset", "glass")
            putExtra("kiyori.appearance.cornerScale", 0.6f)
        }
        ReaderDesignOwner.accept(newerRev6)
        val afterNewer = assertNotNullAndReturn(ReaderDesignOwner.appearance)
        assertEquals(6L, afterNewer.revision)
        assertTrue(afterNewer.useSystemTheme)
        assertFalse(afterNewer.darkTheme)
        assertEquals("ko", afterNewer.languageCode)
        assertEquals("forest", afterNewer.accentPresetId)
        assertEquals("forest-glass", afterNewer.activeThemePackId)
        assertEquals("glass", afterNewer.surfacePreset)
        assertEquals(0.6f, afterNewer.cornerScale, 0.001f)
    }

    @Test
    fun acceptIgnoresUnrelatedIntentAndClampsScaleBounds() {
        ReaderDesignOwner.accept(Intent("com.kiyori.action.OTHER").putExtra("foo", "bar"))
        assertNull(ReaderDesignOwner.appearance)

        val extreme = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 1L)
            putExtra("kiyori.appearance.scale", 9.0f)
            putExtra("kiyori.appearance.cornerScale", 5.0f)
        }
        ReaderDesignOwner.accept(extreme)
        val clampedHigh = assertNotNullAndReturn(ReaderDesignOwner.appearance)
        assertEquals(2.0f, clampedHigh.fontScale, 0.001f)
        assertEquals(1.6f, clampedHigh.cornerScale, 0.001f)

        val low = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 2L)
            putExtra("kiyori.appearance.scale", 0.1f)
            putExtra("kiyori.appearance.cornerScale", -1.0f)
        }
        ReaderDesignOwner.accept(low)
        val clampedLow = assertNotNullAndReturn(ReaderDesignOwner.appearance)
        assertEquals(0.75f, clampedLow.fontScale, 0.001f)
        assertEquals(0f, clampedLow.cornerScale, 0.001f)
    }

    @Test
    fun resolveLocalesForTagMapsAllSupportedLanguageTagsCleanly() {
        val systemLocales = Resources.getSystem().configuration.locales
        assertEquals(systemLocales, ReaderLocale.resolveLocalesForTag("auto"))
        assertEquals(systemLocales, ReaderLocale.resolveLocalesForTag("system"))
        assertEquals(systemLocales, ReaderLocale.resolveLocalesForTag(""))
        assertEquals(systemLocales, ReaderLocale.resolveLocalesForTag(null))

        assertEquals(Locale.SIMPLIFIED_CHINESE, ReaderLocale.resolveLocalesForTag("zh")[0])
        assertEquals(Locale.SIMPLIFIED_CHINESE, ReaderLocale.resolveLocalesForTag("zh-CN")[0])
        assertEquals(Locale.SIMPLIFIED_CHINESE, ReaderLocale.resolveLocalesForTag("zh-Hans")[0])

        assertEquals(Locale.TRADITIONAL_CHINESE, ReaderLocale.resolveLocalesForTag("tw")[0])
        assertEquals(Locale.TRADITIONAL_CHINESE, ReaderLocale.resolveLocalesForTag("zh-TW")[0])
        assertEquals(Locale.TRADITIONAL_CHINESE, ReaderLocale.resolveLocalesForTag("zh-Hant")[0])

        assertEquals(Locale.ENGLISH, ReaderLocale.resolveLocalesForTag("en")[0])
        assertEquals(Locale.ENGLISH, ReaderLocale.resolveLocalesForTag("en-US")[0])

        val ko = ReaderLocale.resolveLocalesForTag("ko")[0]
        assertEquals("ko", ko.language)

        val es = ReaderLocale.resolveLocalesForTag("es")[0]
        assertEquals("es", es.language)

        val ptBr = ReaderLocale.resolveLocalesForTag("pt-BR")[0]
        assertEquals("pt", ptBr.language)
        assertEquals("BR", ptBr.country)
    }

    private fun <T> assertNotNullAndReturn(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
