package com.kiyori.app.shell

import org.junit.Assert.*
import org.junit.Test

class KiyoriMusicNavigationTest {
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
