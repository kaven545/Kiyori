package io.legado.app.embedded

import android.app.Application
import android.content.Intent
import androidx.navigation3.runtime.NavKey
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import io.legado.app.ui.config.ConfigTag
import io.legado.app.ui.main.MainIntent
import io.legado.app.ui.main.MainNavigator
import io.legado.app.ui.main.MainRouteCloudTtsEngines
import io.legado.app.ui.main.MainRouteConst
import io.legado.app.ui.main.MainRouteHome
import io.legado.app.ui.main.MainRouteMultiRoleRule
import io.legado.app.ui.main.MainRouteReadBook
import io.legado.app.ui.main.MainRouteSettings
import io.legado.app.ui.main.MainRouteSettingsBackup
import io.legado.app.ui.main.MainRouteSettingsCover
import io.legado.app.ui.main.MainRouteSettingsDownloadCache
import io.legado.app.ui.main.MainRouteSettingsOther
import io.legado.app.ui.main.MainRouteSettingsRead
import io.legado.app.ui.main.MainRouteSettingsTheme
import io.legado.app.ui.main.MainRouteVoicePool
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderDeepLinkAndChromeTest {

    @After
    fun tearDown() {
        ReaderDesignOwner.resetForTest()
    }

    @Test
    fun `read aloud config tag maps to dedicated route and resolves to MultiRoleRule`() {
        val context = RuntimeEnvironment.getApplication()

        val route = MainIntent.routeForConfigTag(ConfigTag.READ_ALOUD_CONFIG)
        assertEquals(MainRouteConst.ROUTE_READ_ALOUD, route)
        assertNotEquals(MainRouteConst.ROUTE_SETTINGS, route)

        val intent = MainIntent.createIntent(context, ConfigTag.READ_ALOUD_CONFIG)
        assertEquals(
            MainRouteConst.ROUTE_READ_ALOUD,
            intent.getStringExtra(MainIntent.EXTRA_START_ROUTE),
        )
        assertTrue(
            "Settings deep link should use FLAG_ACTIVITY_SINGLE_TOP to reuse active MainActivity",
            (intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0,
        )
        assertFalse(
            "Cold-start read-aloud deep link must not inject Reader Home as parent",
            MainIntent.shouldOpenRouteWithHomeParent(intent),
        )
        assertEquals(MainRouteMultiRoleRule, MainNavigator.resolveStartRoute(intent))
    }

    @Test
    fun `existing six config tags and fallback keep identical route mappings`() {
        val context = RuntimeEnvironment.getApplication()
        val expectedMappings = listOf(
            ConfigTag.OTHER_CONFIG to (MainRouteConst.ROUTE_SETTINGS_OTHER to MainRouteSettingsOther),
            ConfigTag.READ_CONFIG to (MainRouteConst.ROUTE_SETTINGS_READ to MainRouteSettingsRead),
            ConfigTag.COVER_CONFIG to (MainRouteConst.ROUTE_SETTINGS_COVER to MainRouteSettingsCover),
            ConfigTag.THEME_CONFIG to (MainRouteConst.ROUTE_SETTINGS_THEME to MainRouteSettingsTheme),
            ConfigTag.BACKUP_CONFIG to (MainRouteConst.ROUTE_SETTINGS_BACKUP to MainRouteSettingsBackup),
            ConfigTag.DOWNLOAD_CACHE_CONFIG to (MainRouteConst.ROUTE_SETTINGS_DOWNLOAD_CACHE to MainRouteSettingsDownloadCache),
            null to (MainRouteConst.ROUTE_SETTINGS to MainRouteSettings),
            "unknownTag" to (MainRouteConst.ROUTE_SETTINGS to MainRouteSettings),
        )

        for ((tag, expected) in expectedMappings) {
            val (expectedRouteConst, expectedNavRoute) = expected
            assertEquals("ConfigTag=$tag route const", expectedRouteConst, MainIntent.routeForConfigTag(tag))
            val intent = MainIntent.createIntent(context, tag)
            assertEquals("ConfigTag=$tag resolved NavKey", expectedNavRoute, MainNavigator.resolveStartRoute(intent))
            assertFalse(
                "ConfigTag=$tag should return cleanly to caller on cold-start Back",
                MainIntent.shouldOpenRouteWithHomeParent(intent),
            )
        }
    }

    @Test
    fun `navigating to MultiRoleRule via onNewIntent preserves active reading stack and avoids duplicates`() {
        val reader = MainRouteReadBook(bookUrl = "book://active-reading")
        val stack = mutableListOf<NavKey>(MainRouteHome, reader)

        MainNavigator.navigateToRoute(stack, MainRouteMultiRoleRule)
        assertEquals(listOf(MainRouteHome, reader, MainRouteMultiRoleRule), stack)

        // Sub-pages pushed on top of MultiRoleRule should pop back cleanly if re-targeted.
        MainNavigator.navigateToRoute(stack, MainRouteVoicePool)
        assertEquals(listOf(MainRouteHome, reader, MainRouteMultiRoleRule, MainRouteVoicePool), stack)

        MainNavigator.navigateToRoute(stack, MainRouteMultiRoleRule)
        assertEquals(listOf(MainRouteHome, reader, MainRouteMultiRoleRule), stack)
    }

    @Test
    fun `cloud TTS engines opened from MultiRoleRule preserves cold-start voice center back stack`() {
        val stack = mutableListOf<NavKey>(MainRouteMultiRoleRule)
        val engines = MainRouteCloudTtsEngines()

        MainNavigator.navigateToRoute(stack, engines)

        assertEquals(listOf(MainRouteMultiRoleRule, engines), stack)
    }

    @Test
    fun `ReaderDesignOwner enforces monotonic revision and applies same-revision content updates`() {
        assertTrue(ReaderDesignOwner.shouldAcceptRevision(null, 0L))
        assertTrue(ReaderDesignOwner.shouldAcceptRevision(0L, 0L))
        assertTrue(ReaderDesignOwner.shouldAcceptRevision(5L, 5L))
        assertTrue(ReaderDesignOwner.shouldAcceptRevision(5L, 6L))
        assertFalse(ReaderDesignOwner.shouldAcceptRevision(5L, 4L))
        assertFalse(ReaderDesignOwner.shouldAcceptRevision(5L, 0L))
        assertFalse(ReaderDesignOwner.shouldAcceptRevision(null, -1L))

        val initial = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 10L)
            putExtra("kiyori.appearance.dark", false)
            putExtra("kiyori.appearance.accentPreset", "mist")
            putExtra("kiyori.appearance.themePackId", "pack-alpha")
            putExtra("kiyori.appearance.themePackFingerprint", "fp-v1")
            putExtra("kiyori.appearance.customFontFingerprint", "font-v1")
        }
        ReaderDesignOwner.accept(initial)
        val first = ReaderDesignOwner.appearance
        assertNotNull(first)
        assertEquals(10L, first!!.revision)
        assertEquals("fp-v1", first.themePackFingerprint)
        assertEquals("font-v1", first.customFontFingerprint)

        // Same revision with changed content (e.g. same theme pack ID replaced in place) must apply.
        val sameRevisionUpdated = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 10L)
            putExtra("kiyori.appearance.dark", false)
            putExtra("kiyori.appearance.accentPreset", "forest")
            putExtra("kiyori.appearance.themePackId", "pack-alpha")
            putExtra("kiyori.appearance.themePackFingerprint", "fp-v2")
            putExtra("kiyori.appearance.customFontFingerprint", "font-v2")
        }
        ReaderDesignOwner.accept(sameRevisionUpdated)
        val afterSameRev = ReaderDesignOwner.appearance!!
        assertEquals(10L, afterSameRev.revision)
        assertEquals("forest", afterSameRev.accentPresetId)
        assertEquals("fp-v2", afterSameRev.themePackFingerprint)
        assertEquals("font-v2", afterSameRev.customFontFingerprint)

        // Stale lower revision must be rejected without rolling back updated content.
        val staleLowerRev = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 9L)
            putExtra("kiyori.appearance.dark", true)
            putExtra("kiyori.appearance.accentPreset", "sakura")
            putExtra("kiyori.appearance.themePackFingerprint", "fp-stale")
        }
        ReaderDesignOwner.accept(staleLowerRev)
        val afterStale = ReaderDesignOwner.appearance!!
        assertEquals(10L, afterStale.revision)
        assertFalse(afterStale.darkTheme)
        assertEquals("forest", afterStale.accentPresetId)
        assertEquals("fp-v2", afterStale.themePackFingerprint)

        // Higher revision advances monotonically.
        val nextRev = Intent("com.kiyori.action.APPEARANCE_CHANGED").apply {
            putExtra("kiyori.appearance.revision", 11L)
            putExtra("kiyori.appearance.dark", true)
            putExtra("kiyori.appearance.accentPreset", "sakura")
            putExtra("kiyori.appearance.themePackFingerprint", "fp-v3")
        }
        ReaderDesignOwner.accept(nextRev)
        val afterNext = ReaderDesignOwner.appearance!!
        assertEquals(11L, afterNext.revision)
        assertTrue(afterNext.darkTheme)
        assertEquals("sakura", afterNext.accentPresetId)
        assertEquals("fp-v3", afterNext.themePackFingerprint)
    }

    @Test
    fun `ReaderHost logCenterIntent targets unified log host with explicit source`() {
        val context = RuntimeEnvironment.getApplication()

        val readerLogIntent = ReaderHost.logCenterIntent(context)
        assertEquals(
            "com.kiyori.feature.reading.ReaderHostLogCenterActivity",
            readerLogIntent.component?.className,
        )
        assertEquals(ReaderHost.LOG_SOURCE_READER, readerLogIntent.getStringExtra("log_source"))

        val crashLogIntent = ReaderHost.logCenterIntent(context, ReaderHost.LOG_SOURCE_READER_CRASH)
        assertEquals(ReaderHost.LOG_SOURCE_READER_CRASH, crashLogIntent.getStringExtra("log_source"))
    }
}
