package com.kiyori.app.shell

import org.junit.Assert.*
import org.junit.Test

class KiyoriMusicNavigationTest {
    @Test fun `music settings pop only their route and retain the settings origin`() {
        val source = KiyoriSettingsNavigationState.start(KiyoriSettingsOrigin.BOTTOM_NAVIGATION, sessionId = "music-settings")
        val music = source.push(com.kiyori.capability.settings.navigation.KiyoriSettingsRoute.MUSIC)
        assertEquals(com.kiyori.capability.settings.navigation.KiyoriSettingsRoute.MUSIC, music.currentRoute)
        assertEquals(source, music.popRoute())
        val shell = KiyoriShellState(musicSessionOpen = true, settingsNavigation = music)
        assertEquals(shell, restoreKiyoriShellState(shell.toKiyoriShellSaveableValues()))
    }

    @Test fun `minimized music session survives navigation restoration`() {
        val source = KiyoriShellState(musicVisible = true, musicSessionOpen = true, toolboxSearching = true)
        val minimized = source.handleBack().state
        assertFalse(minimized.musicVisible)
        assertTrue(minimized.musicSessionOpen)
        assertTrue(minimized.toolboxSearching)
        assertEquals(minimized, restoreKiyoriShellState(minimized.toKiyoriShellSaveableValues()))
    }
    @Test fun `music preserves source state including toolbox search and file session`() {
        val source = KiyoriShellState(primaryDestination = PrimaryDestination.MINI_APP_HOME,
            toolboxSearching = true, toolboxReturnToAi = true, fileManagerSessionOpen = true)
        val opened = source.copy(musicVisible = true)
        assertEquals(source, opened.handleBack().state)
        val restored = restoreKiyoriShellState(opened.toKiyoriShellSaveableValues())
        assertEquals(opened, restored)
        assertEquals(source, restored.handleBack().state)
    }

    @Test fun `old saveable state does not unexpectedly open music`() {
        val source = KiyoriShellState()
        assertFalse(restoreKiyoriShellState(source.toKiyoriShellSaveableValues().take(23)).musicVisible)
    }
}
