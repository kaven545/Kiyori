package com.kiyori.design.theme

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriMotionTest {
    @Test
    fun standardSpecsSwitchToSnapWhenReducedMotionIsActive() {
        assertTrue(KiyoriMotion.fastEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.fastEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.standardEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.standardEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.emphasizedEffectsSpec<Float>(reducedMotion = false) is TweenSpec)
        assertTrue(KiyoriMotion.emphasizedEffectsSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.tactileSpringSpec<Float>(reducedMotion = false) is SpringSpec)
        assertTrue(KiyoriMotion.tactileSpringSpec<Float>(reducedMotion = true) is SnapSpec)
        assertTrue(KiyoriMotion.spatialSpringSpec<Float>(reducedMotion = false) is SpringSpec)
        assertTrue(KiyoriMotion.spatialSpringSpec<Float>(reducedMotion = true) is SnapSpec)
    }

    @Test
    fun durationsFollowStrictHierarchy() {
        assertTrue(KiyoriMotion.DURATION_SHORT_MS < KiyoriMotion.DURATION_MEDIUM_MS)
        assertTrue(KiyoriMotion.DURATION_MEDIUM_MS < KiyoriMotion.DURATION_LONG_MS)
    }
}
