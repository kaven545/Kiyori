package com.kiyori.ui.components

import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.app.shell.PrimaryDestination
import com.kiyori.app.shell.shouldAllowKiyoriPrimaryRootPagerSwipe
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.feature.toolbox.resolveToolboxGridColumns
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSwipeableTabSegmentsTest {

    @Test
    fun `primary destinations form one swipeable segment excluding home and browser`() {
        val segments = buildKiyoriSwipeableTabSegments(
            tabs = PrimaryDestination.entries,
            isStandalone = {
                it == PrimaryDestination.SOFTWARE_HOME || it == PrimaryDestination.BROWSER_HOME
            },
        )
        assertEquals(1, segments.size)
        assertEquals(
            listOf(
                PrimaryDestination.MINI_APP_HOME,
                PrimaryDestination.FILE_MANAGEMENT_HOME,
                PrimaryDestination.SETTINGS_HOME,
            ),
            segments.single().tabs,
        )
        assertNull(
            findKiyoriSwipeableSegmentFor(
                tabs = PrimaryDestination.entries,
                selected = PrimaryDestination.SOFTWARE_HOME,
                isStandalone = {
                    it == PrimaryDestination.SOFTWARE_HOME || it == PrimaryDestination.BROWSER_HOME
                },
            ),
        )
        assertNull(
            findKiyoriSwipeableSegmentFor(
                tabs = PrimaryDestination.entries,
                selected = PrimaryDestination.BROWSER_HOME,
                isStandalone = {
                    it == PrimaryDestination.SOFTWARE_HOME || it == PrimaryDestination.BROWSER_HOME
                },
            ),
        )
    }

    @Test
    fun `question bank splits swipe segments at standalone AI tab`() {
        val segments = buildKiyoriSwipeableTabSegments(
            tabs = QuestionBankTab.entries,
            isStandalone = { it == QuestionBankTab.AI },
        )
        assertEquals(
            listOf(
                listOf(QuestionBankTab.LIBRARY, QuestionBankTab.SEARCH),
                listOf(QuestionBankTab.SETTINGS),
            ),
            segments.map { it.tabs },
        )
        assertEquals(
            listOf(QuestionBankTab.LIBRARY, QuestionBankTab.SEARCH),
            findKiyoriSwipeableSegmentFor(
                tabs = QuestionBankTab.entries,
                selected = QuestionBankTab.LIBRARY,
                isStandalone = { it == QuestionBankTab.AI },
            )?.tabs,
        )
        assertNull(
            findKiyoriSwipeableSegmentFor(
                tabs = QuestionBankTab.entries,
                selected = QuestionBankTab.AI,
                isStandalone = { it == QuestionBankTab.AI },
            ),
        )
        assertNull(
            findKiyoriSwipeableSegmentFor(
                tabs = QuestionBankTab.entries,
                selected = QuestionBankTab.SETTINGS,
                isStandalone = { it == QuestionBankTab.AI },
            ),
        )
    }

    @Test
    fun `primary root pager allows swiping back from settings home and locks inside settings subpages`() {
        val toolboxState = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
        val filesState = KiyoriShellState().selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME)
        val settingsHomeState = KiyoriShellState().selectPrimary(PrimaryDestination.SETTINGS_HOME)
        val settingsSubPageState = settingsHomeState.openSettingsRoute(KiyoriSettingsRoute.BROWSER)
        val settingsOperitDetailState = settingsHomeState.showSettingsOperitRoute()
        val toolboxSearchingState = toolboxState.setToolboxSearching(true)

        assertTrue(shouldAllowKiyoriPrimaryRootPagerSwipe(toolboxState))
        assertTrue(shouldAllowKiyoriPrimaryRootPagerSwipe(filesState))
        assertTrue(
            "Settings home reached via primary navigation must still allow swiping back to file management",
            shouldAllowKiyoriPrimaryRootPagerSwipe(settingsHomeState),
        )
        assertFalse(shouldAllowKiyoriPrimaryRootPagerSwipe(settingsSubPageState))
        assertFalse(shouldAllowKiyoriPrimaryRootPagerSwipe(settingsOperitDetailState))
        assertFalse(shouldAllowKiyoriPrimaryRootPagerSwipe(toolboxSearchingState))
        assertFalse(shouldAllowKiyoriPrimaryRootPagerSwipe(filesState, documentWorkspaceVisible = true))
    }

    @Test
    fun `theme-tinted top bar icon inks adapt to global accent hue and light-dark polarity`() {
        val mistLight = com.kiyori.design.theme.resolveKiyoriAppearance(
            config = com.kiyori.design.theme.KiyoriGlobalAppearanceConfig(
                accentPresetId = com.kiyori.design.theme.KiyoriAppAccent.ID_MIST,
                topBarIconTintMode = com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED,
            ),
            isDark = false,
        )
        val mistDark = com.kiyori.design.theme.resolveKiyoriAppearance(
            config = com.kiyori.design.theme.KiyoriGlobalAppearanceConfig(
                accentPresetId = com.kiyori.design.theme.KiyoriAppAccent.ID_MIST,
                topBarIconTintMode = com.kiyori.design.theme.KiyoriTopBarIconTintMode.THEME_TINTED,
            ),
            isDark = true,
        )
        val monoLight = com.kiyori.design.theme.resolveKiyoriAppearance(
            config = com.kiyori.design.theme.KiyoriGlobalAppearanceConfig(
                accentPresetId = com.kiyori.design.theme.KiyoriAppAccent.ID_MIST,
                topBarIconTintMode = com.kiyori.design.theme.KiyoriTopBarIconTintMode.MONOCHROME,
            ),
            isDark = false,
        )
        // 浅色蓝雾主题：主行图标深蓝灰且蓝通道高于红通道，次行更柔和；深色模式切高明度雾白。
        assertTrue(mistLight.topBarIconPrimary.blue > mistLight.topBarIconPrimary.red)
        assertTrue(mistLight.topBarIconSecondary.blue > mistLight.topBarIconSecondary.red)
        assertTrue(mistDark.topBarIconPrimary.red > 0.7f && mistDark.topBarIconPrimary.blue > 0.7f)
        assertEquals(monoLight.colorScheme.onSurface, monoLight.topBarIconPrimary)
    }

    @Test
    fun `toolbox icon grid defaults to 4 columns and adapts for narrow widths and large fonts`() {
        assertEquals(4, resolveToolboxGridColumns(maxWidthDp = 360f, fontScale = 1.0f))
        assertEquals(4, resolveToolboxGridColumns(maxWidthDp = 412f, fontScale = 1.3f))
        assertEquals(3, resolveToolboxGridColumns(maxWidthDp = 360f, fontScale = 1.5f))
        assertEquals(2, resolveToolboxGridColumns(maxWidthDp = 360f, fontScale = 1.85f))
        assertEquals(2, resolveToolboxGridColumns(maxWidthDp = 240f, fontScale = 1.0f))
    }
}
