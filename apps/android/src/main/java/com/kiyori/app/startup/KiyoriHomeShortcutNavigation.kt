package com.kiyori.app.startup

import com.kiyori.app.shell.KiyoriBrowserReturnTarget
import com.kiyori.app.shell.KiyoriSettingsOrigin
import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.app.shell.PrimaryDestination
import com.kiyori.app.shell.SoftwareHomePage

internal fun openKiyoriHomeShortcut(state: KiyoriShellState, home: String): KiyoriShellState? {
    if (home !in kiyoriHomeShortcutIds) return null
    // 只重置呈现；保留原文件、浏览器与工具运行时，不创建新的 owner。
    val base = state.copy(musicVisible = false, child = null, settingsNavigation = null,
        fileHomePage = null, fileManagerCategory = null, fileManagerShortcutId = null,
        toolboxSearching = false, toolboxReturnToAi = false,
        isAiDrawerOpen = false, isBookmarkDrawerOpen = false, isHistoryDrawerOpen = false, isDownloadDrawerOpen = false)
    return when (home) {
        "ai" -> base.showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        "browser" -> base.openBrowser(returnTarget = KiyoriBrowserReturnTarget.SOFTWARE_HOME)
        "toolbox" -> base.openToolbox(false)
        "files" -> base.selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME)
        "settings" -> base.openSettings(KiyoriSettingsOrigin.BOTTOM_NAVIGATION)
        else -> null
    }
}
