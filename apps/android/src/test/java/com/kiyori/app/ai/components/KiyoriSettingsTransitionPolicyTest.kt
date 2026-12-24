package com.kiyori.app.ai.components

import com.kiyori.app.ai.navigation.RouteEntry
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.screens.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSettingsTransitionPolicyTest {
    @Test fun `all toolbox targets replace the retained AI on first frame and on return`() {
        val ai = RouteEntry(routeId = "native.ai_chat")
        for (screen in listOf(Screen.MemoryBase, Screen.SpeechToText, Screen.Settings, Screen.ModelConfig)) {
            val tool = RouteEntry(routeId = screen.toString(), source = RouteEntrySource.KIYORI_TOOLBOX)
            assertFalse(shouldCrossfadeKiyoriRouteTransition(ai, tool, Screen.AiChat, screen))
            assertFalse(shouldCrossfadeKiyoriRouteTransition(tool, ai, screen, Screen.AiChat))
            assertFalse(shouldCrossfadeKiyoriRouteTransition(tool, tool, screen, screen))
            assertEquals(1f, resolveKiyoriCachedScreenAlpha(true, 0f, false))
            assertEquals(0f, resolveKiyoriCachedScreenAlpha(false, 1f, false))
        }
    }
    @Test
    fun `shell settings own the window while the AI route remains retained`() {
        val pan = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        val nothing = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        val resize = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        assertEquals(resize, resolveKiyoriRouteSoftInputMode(Screen.AiChat, nothing, pan, settingsSurfaceActive = true))
        assertEquals(nothing, resolveKiyoriRouteSoftInputMode(Screen.AiChat, nothing, pan, settingsSurfaceActive = false))
        assertEquals(pan, resolveKiyoriRouteSoftInputMode(Screen.AiChat, null, pan, settingsSurfaceActive = false))
    }
    @Test
    fun `settings choose resize before a field can publish its input policy`() {
        val pan = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        val resize = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        for (screen in listOf(Screen.ModelConfig, Screen.TextToSpeechSettings, Screen.SpeechToTextSettings,
            Screen.UserPreferencesSettings, Screen.AgentInteractionSettings, Screen.ChatStyleSettings())) {
            assertEquals(resize, resolveKiyoriRouteSoftInputMode(screen, null, pan))
            assertEquals(resize, resolveKiyoriRouteSoftInputMode(screen, pan, pan))
        }
        assertEquals(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
            resolveKiyoriRouteSoftInputMode(Screen.AiChat, android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING, pan))
        // 嵌入式 AI 助手（如题库内全屏 AI 助手）显式请求 ADJUST_NOTHING 时不得被 usesEmbeddedSettingsTopBar 覆盖为 RESIZE
        assertEquals(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
            resolveKiyoriRouteSoftInputMode(
                Screen.QuestionBank,
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
                pan,
                settingsSurfaceActive = false,
            ),
        )
        assertEquals(
            resize,
            resolveKiyoriRouteSoftInputMode(Screen.QuestionBank, null, pan, settingsSurfaceActive = false),
        )
        assertEquals(pan, resolveKiyoriRouteSoftInputMode(Screen.AiChat, null, pan))
        assertEquals(pan, resolveKiyoriRouteSoftInputMode(Screen.AiChat, null, null))
    }
    @Test
    fun `entering Settings disables retained AI crossfade`() {
        assertFalse(
            shouldCrossfadeKiyoriRouteTransition(
                previousRouteEntry = RouteEntry(routeId = "native.ai_chat"),
                currentRouteEntry =
                    RouteEntry(
                        routeId = "native.settings",
                        source = RouteEntrySource.KIYORI_SETTINGS,
                    ),
                previousScreen = Screen.AiChat,
                currentScreen = Screen.Settings,
            ),
        )
    }

    @Test
    fun `moving between Settings-owned roots stays opaque`() {
        assertFalse(
            shouldCrossfadeKiyoriRouteTransition(
                previousRouteEntry =
                    RouteEntry(
                        routeId = "native.settings",
                        source = RouteEntrySource.KIYORI_SETTINGS,
                    ),
                currentRouteEntry =
                    RouteEntry(
                        routeId = "native.data_management_settings",
                        source = RouteEntrySource.KIYORI_SETTINGS,
                    ),
                previousScreen = Screen.Settings,
                currentScreen = Screen.DataManagementSettings,
            ),
        )
    }

    @Test
    fun `leaving Settings does not expose the retained AI page during replacement`() {
        assertFalse(
            shouldCrossfadeKiyoriRouteTransition(
                previousRouteEntry =
                    RouteEntry(
                        routeId = "native.data_management_settings",
                        source = RouteEntrySource.KIYORI_SETTINGS,
                    ),
                currentRouteEntry = RouteEntry(routeId = "native.ai_chat"),
                previousScreen = Screen.DataManagementSettings,
                currentScreen = Screen.AiChat,
            ),
        )
    }

    @Test
    fun `ordinary compatible native routes keep their existing crossfade contract`() {
        assertTrue(
            shouldCrossfadeKiyoriRouteTransition(
                previousRouteEntry = RouteEntry(routeId = "native.ai_chat"),
                currentRouteEntry = RouteEntry(routeId = "native.memory"),
                previousScreen = Screen.AiChat,
                currentScreen = Screen.MemoryBase,
            ),
        )
    }

    @Test
    fun `a screen that opts out still disables crossfade`() {
        assertFalse(
            shouldCrossfadeKiyoriRouteTransition(
                previousRouteEntry = RouteEntry(routeId = "native.ai_chat"),
                currentRouteEntry = RouteEntry(routeId = "native.avatar_settings"),
                previousScreen = Screen.AiChat,
                currentScreen = Screen.AvatarSettings,
            ),
        )
    }

    @Test
    fun `direct replacement policy remains locked after the route key settles`() {
        assertFalse(
            resolveKiyoriActiveTransitionCrossfade(
                pendingRouteChangeAllowsCrossfade = null,
                lastTransitionAllowsCrossfade = false,
            ),
        )
        assertTrue(
            resolveKiyoriActiveTransitionCrossfade(
                pendingRouteChangeAllowsCrossfade = true,
                lastTransitionAllowsCrossfade = false,
            ),
        )
    }

    @Test
    fun `direct replacement bypasses tween alpha for every retained screen`() {
        assertEquals(
            1f,
            resolveKiyoriCachedScreenAlpha(
                isCurrentScreen = true,
                crossfadeAlpha = 0f,
                allowCrossfade = false,
            ),
            0f,
        )
        assertEquals(
            0f,
            resolveKiyoriCachedScreenAlpha(
                isCurrentScreen = false,
                crossfadeAlpha = 1f,
                allowCrossfade = false,
            ),
            0f,
        )
    }

    @Test
    fun `crossfade keeps following each screen visibility state`() {
        assertEquals(
            0.35f,
            resolveKiyoriCachedScreenAlpha(
                isCurrentScreen = true,
                crossfadeAlpha = 0.35f,
                allowCrossfade = true,
            ),
            0f,
        )
        assertEquals(
            0.65f,
            resolveKiyoriCachedScreenAlpha(
                isCurrentScreen = false,
                crossfadeAlpha = 0.65f,
                allowCrossfade = true,
            ),
            0f,
        )
    }

    @Test
    fun `top bar content is resolved only from the active cached screen`() {
        val values =
            mapOf(
                "kiyori.ai_home" to "ai-actions",
                "permissions-route" to "permission-actions",
            )

        assertEquals(
            "permission-actions",
            resolveKiyoriRouteScopedTopBarValue(
                currentScreenKey = "permissions-route",
                valuesByScreenKey = values,
            ),
        )
        assertEquals(
            "ai-actions",
            resolveKiyoriRouteScopedTopBarValue(
                currentScreenKey = "kiyori.ai_home",
                valuesByScreenKey = values,
            ),
        )
        assertEquals(
            null,
            resolveKiyoriRouteScopedTopBarValue(
                currentScreenKey = "new-route-without-actions",
                valuesByScreenKey = values,
            ),
        )
    }
}
