package com.kiyori.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriDshControlsTest {
    @Test
    fun `contrast ratio distinguishes black on white and identical colors`() {
        assertEquals(21f, kiyoriContrastRatio(Color.Black, Color.White), 0.05f)
        assertEquals(1f, kiyoriContrastRatio(Color.White, Color.White), 0.001f)
        assertTrue(kiyoriContrastRatio(Color.White, Color(0xFF2B6CB0)) > 4.5f)
        assertTrue(kiyoriContrastRatio(Color.White, Color(0xFFE5ECFF)) < 1.6f)
    }
}
