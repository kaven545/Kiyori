package com.kiyori.design.theme

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriMotionTest {
    @Test
    fun standardSpecsSwitchToSnapWhenReducedMotionIsActive() {
        assertTrue(KiyoriMotion.fastEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.fastEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.pressEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.pressEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.standardEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.standardEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.collapseEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.collapseEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.emphasizedEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.emphasizedEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.sheetEnterSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.sheetEnterSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.sheetExitSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.sheetExitSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.tactileSpringSpec<Float>(reducedMotion = false) is SpringSpec)
        assertTrue(KiyoriMotion.tactileSpringSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.spatialSpringSpec<Float>(reducedMotion = false) is SpringSpec)
        assertTrue(KiyoriMotion.spatialSpringSpec<Float>(reducedMotion = true) is SnapSpec)
    }

    @Test
    fun durationsFollowStrictHierarchy() {
        assertEquals(90, KiyoriMotion.DURATION_PRESS_MS)
        assertEquals(160, KiyoriMotion.DURATION_QUICK_MS)
        assertEquals(240, KiyoriMotion.DURATION_STANDARD_MS)
        assertEquals(280, KiyoriMotion.DURATION_COLLAPSE_MS)
        assertEquals(300, KiyoriMotion.DURATION_PAGE_MS)
        assertEquals(340, KiyoriMotion.DURATION_EMPHASIZED_MS)
        assertEquals(380, KiyoriMotion.DURATION_SHEET_IN_MS)
        assertEquals(260, KiyoriMotion.DURATION_SHEET_OUT_MS)
        assertEquals(2400, KiyoriMotion.DURATION_BREATH_MS)
        assertTrue(KiyoriMotion.DURATION_SHORT_MS < KiyoriMotion.DURATION_MEDIUM_MS)
        assertTrue(KiyoriMotion.DURATION_MEDIUM_MS < KiyoriMotion.DURATION_LONG_MS)
    }
}
