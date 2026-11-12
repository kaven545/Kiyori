package com.abrah.nightmare.embedded

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightmareLocaleTest {
    @Test fun moduleLanguageChangesStringsWithoutChangingHostLanguageAndCanReturnToSystem() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val raw = (app.baseContext as NightmareContext).baseContext
        val host = raw.createConfigurationContext(Configuration(raw.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags("en"))
        })
        val system = host.getSystemService(LocaleManager::class.java)
        val originalTags = system.applicationLocales.toLanguageTags()
        val own = NightmareContext.wrap(host)
        val controller = NightmareLocales(own)
        controller.applicationLocales = LocaleList.forLanguageTags("ru")
        assertEquals("ru", controller.applicationLocales.toLanguageTags())
        assertEquals("ru", own.resources.configuration.locales[0].language)
        assertEquals("en", host.resources.configuration.locales[0].language)
        assertNotEquals(host.getString(R.string.nightmare_language_title), own.getString(R.string.nightmare_language_title))
        assertEquals(originalTags, system.applicationLocales.toLanguageTags())
        assertFalse(host.getSharedPreferences(NightmareLocales.PREFS, Context.MODE_PRIVATE).contains(NightmareLocales.TAGS))
        val cached = own.resources
        assertSame(cached, own.resources)
        controller.applicationLocales = LocaleList.getEmptyLocaleList()
        assertSame(host.resources, own.resources)
        assertEquals(originalTags, system.applicationLocales.toLanguageTags())
    }
}
