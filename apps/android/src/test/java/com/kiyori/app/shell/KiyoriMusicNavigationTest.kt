package com.kiyori.app.shell

import org.junit.Assert.*
import org.junit.Test

class KiyoriMusicNavigationTest {
    @Test fun `listening back reveals exact browser file downloads and settings sources`() {
        val sources = listOf(
            KiyoriShellState(softwareHomePage = SoftwareHomePage.AI_HOME),
            KiyoriShellState(primaryDestination = PrimaryDestination.BROWSER_HOME, browserReturnTarget = KiyoriBrowserReturnTarget.AI_HOME),
            KiyoriShellState(child = KiyoriShellChild.FILE_MANAGER, fileManagerSessionOpen = true,
                fileManagerPendingPath = "/storage/emulated/0/Movies", fileManagerShortcutId = "videos"),
            KiyoriShellState(primaryDestination = PrimaryDestination.BROWSER_HOME,
                browserReturnTarget = KiyoriBrowserReturnTarget.SOFTWARE_HOME, isDownloadDrawerOpen = true),
            KiyoriShellState(primaryDestination = PrimaryDestination.SETTINGS_HOME,
                settingsNavigation = KiyoriSettingsNavigationState.start(KiyoriSettingsOrigin.BOTTOM_NAVIGATION, sessionId = "source")),
        )
        for (source in sources) {
            val listening = source.openExternalDestination(KiyoriShellExternalDestination.MUSIC)
            assertEquals(source.copy(musicSessionOpen = true), listening.handleBack().state)
            val restored = restoreKiyoriShellState(listening.toKiyoriShellSaveableValues())
            val returned = restored.handleBack().state
            // 收起页面不停止音频，唯一新增状态是可恢复的音乐指示器。
            // 文件 pendingPath/shortcutId 是待消费命令，不持久化重放；目录由文件会话持有。
            val restoredSource = restoreKiyoriShellState(source.toKiyoriShellSaveableValues())
            assertEquals(restoredSource.copy(musicSessionOpen = true), returned)
            assertFalse(returned.musicVisible)
            assertEquals(restored, returned.openExternalDestination(KiyoriShellExternalDestination.MUSIC))
        }
    }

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
