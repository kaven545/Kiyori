package com.kiyori.app.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriFeedbackContour
import com.kiyori.design.theme.KiyoriPressableMotion
import com.kiyori.design.theme.resolveKiyoriGroupedRowContour
import com.kiyori.design.theme.resolveKiyoriPressableTargetScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriShellLayerAndPressableTest {

    @Test
    fun aiHostHiddenAndNonInteractiveWhenSettingsHomeOrOtherPrimaryTabIsActive() {
        val settingsTabState = KiyoriShellState().selectPrimary(PrimaryDestination.SETTINGS_HOME)
        assertFalse(
            "AI host must not render pixels behind SETTINGS_HOME bottom bar",
            shouldRenderKiyoriAiHostLayer(
                state = settingsTabState,
                elevateAiHostAboveShellSurfaces = false,
                aiPageOffset = 0f,
            ),
        )
        assertFalse(
            "AI host must not accept focus/touch/TalkBack behind SETTINGS_HOME",
            shouldAllowKiyoriAiHostInteraction(
                state = settingsTabState,
                elevateAiHostAboveShellSurfaces = false,
                aiPageOffset = 0f,
                documentWorkbenchVisible = false,
            ),
        )

        val toolboxTabState = KiyoriShellState().selectPrimary(PrimaryDestination.MINI_APP_HOME)
        assertFalse(shouldRenderKiyoriAiHostLayer(toolboxTabState, false, 0f))
        assertFalse(shouldAllowKiyoriAiHostInteraction(toolboxTabState, false, 0f, false))

        val filesTabState = KiyoriShellState().selectPrimary(PrimaryDestination.FILE_MANAGEMENT_HOME)
        assertFalse(shouldRenderKiyoriAiHostLayer(filesTabState, false, 0f))
        assertFalse(shouldAllowKiyoriAiHostInteraction(filesTabState, false, 0f, false))
    }

    @Test
    fun aiHostNonInteractiveWhenSourceOverlaySettingsCoversAiHome() {
        val aiHome = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        assertTrue(shouldRenderKiyoriAiHostLayer(aiHome, false, 0f))
        assertTrue(shouldAllowKiyoriAiHostInteraction(aiHome, false, 0f, false))

        val overlaySettings = aiHome.openSettings(
            origin = KiyoriSettingsOrigin.AI_HOST,
            initialRoute = KiyoriSettingsRoute.HOME,
        )
        assertFalse(
            "Overlay settings opened from AI must block background AI interaction & TalkBack",
            shouldAllowKiyoriAiHostInteraction(
                state = overlaySettings,
                elevateAiHostAboveShellSurfaces = false,
                aiPageOffset = 0f,
                documentWorkbenchVisible = false,
            ),
        )

        val elevatedDetail = overlaySettings.copy(
            settingsNavigation = overlaySettings.settingsNavigation?.copy(
                presentation = KiyoriSettingsPresentation.OPERIT_ROUTE_DETAIL,
            ),
        )
        assertTrue(shouldRenderKiyoriAiHostLayer(elevatedDetail, true, 0f))
        assertTrue(shouldAllowKiyoriAiHostInteraction(elevatedDetail, true, 0f, false))
    }

    @Test
    fun aiHostBlocksInteractionWhenDocumentMusicOrWeatherOverlayVisible() {
        val aiHome = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.AI_HOME)
        assertFalse(shouldAllowKiyoriAiHostInteraction(aiHome, false, 0f, documentWorkbenchVisible = true))
        assertFalse(shouldAllowKiyoriAiHostInteraction(aiHome.copy(musicVisible = true), false, 0f, false))
        assertFalse(shouldAllowKiyoriAiHostInteraction(aiHome.openWeather(), false, 0f, false))
    }

    @Test
    fun groupedRowContourAndPressableScaleObeyReducedMotionAndDisabledGuards() {
        assertEquals(KiyoriFeedbackContour.GROUP_SINGLE, resolveKiyoriGroupedRowContour(0, 1))
        assertEquals(KiyoriFeedbackContour.GROUP_TOP, resolveKiyoriGroupedRowContour(0, 3))
        assertEquals(KiyoriFeedbackContour.GROUP_MIDDLE, resolveKiyoriGroupedRowContour(1, 3))
        assertEquals(KiyoriFeedbackContour.GROUP_BOTTOM, resolveKiyoriGroupedRowContour(2, 3))

        assertEquals(
            KiyoriPressableMotion.PRESS_SCALE,
            resolveKiyoriPressableTargetScale(pressed = true, enabled = true, reducedMotion = false),
            0.0001f,
        )
        assertEquals(
            1f,
            resolveKiyoriPressableTargetScale(pressed = true, enabled = true, reducedMotion = true),
            0.0001f,
        )
        assertEquals(
            1f,
            resolveKiyoriPressableTargetScale(pressed = true, enabled = false, reducedMotion = false),
            0.0001f,
        )
        assertEquals(
            1f,
            resolveKiyoriPressableTargetScale(pressed = false, enabled = true, reducedMotion = false),
            0.0001f,
        )
    }
}
