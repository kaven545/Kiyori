package com.kiyori.design.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriFolderColorsTest {
    @Test
    fun `folder ink remains readable on browsing and badge backgrounds`() {
        for (dark in listOf(false, true)) {
            val colors = resolveKiyoriFolderColors(dark)
            val page = if (dark) Color(0xFF121212) else Color.White
            for (background in listOf(page, colors.container)) {
                val first = colors.icon.luminance()
                val second = background.luminance()
                val contrast = (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
                assertTrue("Folder icons require 3:1 non-text contrast, dark=$dark: $contrast", contrast >= 3f)
            }
        }
    }
}
