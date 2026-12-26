package com.kiyori.app.ai.navigation

import android.app.Application
import com.kiyori.ui.components.accounts.AccountSite
import com.kiyori.ui.components.accounts.LoginBrowser
import com.kiyori.ui.components.accounts.loginBrowsers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class AccountWebTest {
    @Test fun minimizedBrowserResumesOnlyItsOwnTabAndNeverReplaysAuthorization() {
        val web = AccountWeb()
        val site = AccountSite.GITHUB
        web.open(site)
        web.attached(site, "tab")
        web.minimize("tab")
        assertNull(web.page)
        assertFalse(web.resume("other"))
        assertTrue(web.resume("tab"))
        assertTrue(web.resuming)
        assertEquals(site, web.page)
        web.minimize("redirect")
        assertTrue(web.resume("redirect"))
        web.close()
        assertFalse(web.resume("redirect"))
        web.open(site)
        assertFalse(web.resuming)
        assertNull(web.tab(site))
    }

    @Test fun normalTabsOnlyAcceptExactPublicEntryPoints() {
        assertEquals(AccountSite.BGM_TOKEN, AccountSite.forUrl("https://next.bgm.tv/demo/access-token"))
        com.kiyori.feature.anime.animeBangumiBrowserSites.forEach { assertEquals(it, AccountSite.forUrl(it).url) }
        AccountSite.entries.forEach {
            assertEquals(it, AccountSite.forUrl(it.url))
            assertThrows(IllegalArgumentException::class.java) { AccountSite.forUrl(it.url + "?state=test") }
        }
    }

    @Test fun noExternalBrowserProvidesAnEmptyListWithoutStartingAnActivity() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        assertTrue(app.loginBrowsers().isEmpty())
        assertNull(org.robolectric.Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test fun externalLaunchTargetsSelectedBrowserOnly() {
        val browser = LoginBrowser("org.example.browser", "Browser", true)
        val url = "https://accounts.google.com/"
        val intent = browser.intent(url)
        assertEquals(browser.pkg, intent.`package`)
        assertEquals(url, intent.dataString)
        assertTrue(intent.hasExtra("android.support.customtabs.extra.SESSION"))
        listOf("com.kiyori", "com.kiyori.clone", "").forEach { pkg ->
            assertThrows(IllegalArgumentException::class.java) { browser.copy(pkg = pkg).intent(url) }
        }
        listOf("http://example.org", "https://a@example.org/", "file:///data").forEach {
            assertThrows(IllegalArgumentException::class.java) { browser.intent(it) }
        }
    }
}
