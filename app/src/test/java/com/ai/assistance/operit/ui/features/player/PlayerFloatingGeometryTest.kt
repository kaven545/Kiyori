package com.ai.assistance.operit.ui.features.player

import org.junit.Assert.*
import org.junit.Test

class PlayerFloatingGeometryTest {
    @Test fun everyOrientationAndAspectFitsSafeArea() {
        for ((w, h) in listOf(344f to 744f, 744f to 344f, 784f to 1200f, 1200f to 784f, 150f to 96f)) {
            val bounds = PlayerFloatingBounds(8f, 32f, w, h)
            for (ratio in listOf(0.1, 9.0 / 16, 1.0, 16.0 / 9, 20.0, Double.NaN)) {
                for (requested in listOf<Float?>(null, 1f, 99999f)) {
                    val rect = resolvePlayerFloatingRect(bounds, 1f, playerFloatingAspect(ratio), requested)
                    assertInside(rect, bounds)
                    assertEquals(playerFloatingAspect(ratio), rect.width / rect.height, 0.001f)
                    assertInside(movePlayerFloatingRect(rect, bounds, -9999f, -9999f), bounds)
                    assertInside(movePlayerFloatingRect(rect, bounds, 9999f, 9999f), bounds)
                }
            }
        }
    }

    @Test fun dragPreservesBothAxesWithoutDocking() {
        val area = PlayerFloatingBounds(8f, 28f, 1000f, 800f)
        val rect = resolvePlayerFloatingRect(area, 1f, 16f / 9f, 280f, 0.4f, 0.4f)
        val moved = movePlayerFloatingRect(rect, area, 37f, -21f)
        assertEquals(rect.x + 37f, moved.x, 0.01f)
        assertEquals(rect.y - 21f, moved.y, 0.01f)
    }

    @Test fun rotationKeepsRelativePositionAndTabletHasLargerWindow() {
        val phone = resolvePlayerFloatingRect(PlayerFloatingBounds(8f, 32f, 344f, 744f), 1f, 16f / 9f)
        val tablet = resolvePlayerFloatingRect(PlayerFloatingBounds(8f, 32f, 1000f, 744f), 1f, 16f / 9f)
        assertTrue(tablet.width > phone.width)
        val landscape = PlayerFloatingBounds(24f, 8f, 744f, 344f)
        val rotated = resolvePlayerFloatingRect(landscape, 1f, 16f / 9f, phone.width, 1f, 0.6f)
        assertEquals(landscape.left + landscape.width, rotated.x + rotated.width, 0.01f)
        assertEquals(0.6f, (rotated.y - landscape.top) / (landscape.height - rotated.height), 0.001f)
    }

    @Test fun invalidMetadataNeverProducesInvalidGeometry() {
        for (aspect in listOf(Double.NaN, Double.NEGATIVE_INFINITY, 0.0, -1.0)) assertEquals(16f / 9f, playerFloatingAspect(aspect), 0f)
        val area = PlayerFloatingBounds(8f, 32f, 344f, 744f)
        assertInside(resolvePlayerFloatingRect(area, 1f, 16f / 9f, Float.NaN), area)
    }

    private fun assertInside(rect: PlayerFloatingRect, area: PlayerFloatingBounds) {
        assertTrue(rect.width > 0 && rect.height > 0)
        assertTrue(rect.x >= area.left - 0.01f && rect.y >= area.top - 0.01f)
        assertTrue(rect.x + rect.width <= area.left + area.width + 0.01f)
        assertTrue(rect.y + rect.height <= area.top + area.height + 0.01f)
    }
}
