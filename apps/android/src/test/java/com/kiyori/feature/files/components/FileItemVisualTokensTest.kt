package com.kiyori.feature.files.components

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.design.theme.resolveKiyoriMistBackdropColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileItemVisualTokensTest {

    private val testSchemes: List<Pair<String, ColorScheme>> = listOf(
        "default_light" to lightColorScheme(),
        "default_dark" to darkColorScheme(),
        "low_saturation_light" to lightColorScheme(
            primary = Color(0xFF90A4AE),
            onPrimary = Color(0xFF102027),
            primaryContainer = Color(0xFFECEFF1),
            onPrimaryContainer = Color(0xFF37474F),
            surface = Color(0xFFF5F6F8),
            onSurface = Color(0xFF263238),
            onSurfaceVariant = Color(0xFF607D8B),
        ),
        "low_saturation_dark" to darkColorScheme(
            primary = Color(0xFF546E7A),
            onPrimary = Color(0xFFECEFF1),
            primaryContainer = Color(0xFF263238),
            onPrimaryContainer = Color(0xFF90A4AE),
            surface = Color(0xFF1A1D22),
            onSurface = Color(0xFFCFD8DC),
            onSurfaceVariant = Color(0xFF78909C),
        ),
        "high_saturation_light" to lightColorScheme(
            primary = Color(0xFFFF1744),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFFF8A80),
            onPrimaryContainer = Color(0xFF4A000E),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF111111),
            onSurfaceVariant = Color(0xFF555555),
        ),
        "high_saturation_dark" to darkColorScheme(
            primary = Color(0xFF00E5FF),
            onPrimary = Color(0xFF002026),
            primaryContainer = Color(0xFF006064),
            onPrimaryContainer = Color(0xFFE0F7FA),
            surface = Color(0xFF10131A),
            onSurface = Color(0xFFF4F8FF),
            onSurfaceVariant = Color(0xFF98A8C2),
        ),
    )

    @Test
    fun `resolveFileItemVisualState enforces deterministic 8-state priority`() {
        assertEquals(FileItemVisualState.NORMAL, resolveFileItemVisualState())
        assertEquals(FileItemVisualState.FOCUSED, resolveFileItemVisualState(isFocused = true))
        assertEquals(FileItemVisualState.PRESSED, resolveFileItemVisualState(isPressed = true, isFocused = true))
        assertEquals(FileItemVisualState.SELECTED, resolveFileItemVisualState(isSelected = true, isFocused = true))
        assertEquals(
            FileItemVisualState.SELECTED_PRESSED,
            resolveFileItemVisualState(isSelected = true, isPressed = true, isFocused = true),
        )
        assertEquals(
            FileItemVisualState.DROP_TARGET,
            resolveFileItemVisualState(isDropTarget = true, isSelected = true, isPressed = true),
        )
        assertEquals(
            FileItemVisualState.DRAG_SOURCE,
            resolveFileItemVisualState(isDragging = true, isDropTarget = true, isSelected = true),
        )
        assertEquals(
            FileItemVisualState.DISABLED_READ_ONLY,
            resolveFileItemVisualState(enabled = false, isDragging = true, isSelected = true, isPressed = true),
        )
    }

    @Test
    fun `WCAG luminance and contrast helpers compute expected bounds and lift failing colors`() {
        assertEquals(0.0, Color.Black.wcagRelativeLuminance(), 1e-6)
        assertEquals(1.0, Color.White.wcagRelativeLuminance(), 1e-6)
        assertEquals(21.0, wcagContrastRatio(Color.Black, Color.White), 1e-3)
        assertEquals(1.0, wcagContrastRatio(Color.Gray, Color.Gray), 1e-3)

        val composited = compositeColorOver(Color.Black.copy(alpha = 0.5f), Color.White)
        assertEquals(1f, composited.alpha, 1e-4f)
        // Compose Color packs 8-bit sRGB alpha (128/255 ≈ 0.502), so allow 1/255 quantization margin.
        assertEquals(0.5f, composited.red, 0.005f)

        val lifted = ensureWcagContrast(
            foreground = Color(0xFFB0BEC5),
            background = Color(0xFFF6F7FC),
            minRatio = 4.5,
        )
        assertTrue(
            "Expected lifted color contrast >= 4.5, got ${wcagContrastRatio(lifted, Color(0xFFF6F7FC))}",
            wcagContrastRatio(lifted, Color(0xFFF6F7FC)) >= 4.5 - 1e-3,
        )
    }

    @Test
    fun `all 8 states satisfy WCAG contrast and structural invariants across light dark low-sat and high-sat schemes`() {
        for ((name, scheme) in testSchemes) {
            val isDark = resolveKiyoriIsDarkSurface(scheme)
            val mist = resolveKiyoriMistBackdropColors(isDark)
            val adjacentSurface = compositeColorOver(mist.backdropBottom, scheme.surface)

            val byState = FileItemVisualState.entries.associateWith { state ->
                resolveFileItemVisualTokens(state, scheme, mist, isFocused = state == FileItemVisualState.FOCUSED)
            }

            // 1. Filename text >= 4.5:1 across all interactive states
            for ((state, tokens) in byState) {
                val effectiveBg = compositeColorOver(tokens.containerColor, adjacentSurface)
                val titleContrast = wcagContrastRatio(tokens.titleColor, effectiveBg)
                assertTrue(
                    "$name/$state title contrast must be >= 4.5, got $titleContrast",
                    titleContrast >= FILE_ITEM_MIN_TEXT_CONTRAST - 1e-3,
                )
                val metaContrast = wcagContrastRatio(tokens.metaColor, effectiveBg)
                assertTrue(
                    "$name/$state meta contrast must be >= 4.5, got $metaContrast",
                    metaContrast >= FILE_ITEM_MIN_TEXT_CONTRAST - 1e-3,
                )
                val onIndicatorContrast = wcagContrastRatio(tokens.onIndicatorColor, tokens.indicatorColor)
                assertTrue(
                    "$name/$state onIndicator contrast must be >= 4.5, got $onIndicatorContrast",
                    onIndicatorContrast >= FILE_ITEM_MIN_TEXT_CONTRAST - 1e-3,
                )
                assertEquals(12.dp, tokens.cornerRadius)
            }

            // 2. Selection indicator & borders >= 3.0:1 against adjacent backdrop and scheme surface
            for (accentState in listOf(
                FileItemVisualState.FOCUSED,
                FileItemVisualState.SELECTED,
                FileItemVisualState.SELECTED_PRESSED,
                FileItemVisualState.DRAG_SOURCE,
                FileItemVisualState.DROP_TARGET,
            )) {
                val tokens = byState.getValue(accentState)
                val borderVsMist = wcagContrastRatio(tokens.borderColor, adjacentSurface)
                val borderVsScheme = wcagContrastRatio(tokens.borderColor, scheme.surface)
                assertTrue(
                    "$name/$accentState border vs mist must be >= 3.0, got $borderVsMist",
                    borderVsMist >= FILE_ITEM_MIN_INDICATOR_CONTRAST - 1e-3,
                )
                assertTrue(
                    "$name/$accentState border vs surface must be >= 3.0, got $borderVsScheme",
                    borderVsScheme >= FILE_ITEM_MIN_INDICATOR_CONTRAST - 1e-3,
                )
                val indicatorVsMist = wcagContrastRatio(tokens.indicatorColor, adjacentSurface)
                val indicatorVsScheme = wcagContrastRatio(tokens.indicatorColor, scheme.surface)
                assertTrue(
                    "$name/$accentState indicator vs mist must be >= 3.0, got $indicatorVsMist",
                    indicatorVsMist >= FILE_ITEM_MIN_INDICATOR_CONTRAST - 1e-3,
                )
                assertTrue(
                    "$name/$accentState indicator vs surface must be >= 3.0, got $indicatorVsScheme",
                    indicatorVsScheme >= FILE_ITEM_MIN_INDICATOR_CONTRAST - 1e-3,
                )
            }

            // 3. Selected fill is opaque composited (never faint translucent 0.72 alpha) and distinct from Selected+Pressed
            val normal = byState.getValue(FileItemVisualState.NORMAL)
            val focused = byState.getValue(FileItemVisualState.FOCUSED)
            val selected = byState.getValue(FileItemVisualState.SELECTED)
            val selectedPressed = byState.getValue(FileItemVisualState.SELECTED_PRESSED)
            val dragSource = byState.getValue(FileItemVisualState.DRAG_SOURCE)
            val dropTarget = byState.getValue(FileItemVisualState.DROP_TARGET)
            val disabled = byState.getValue(FileItemVisualState.DISABLED_READ_ONLY)

            assertEquals(Color.Transparent, normal.containerColor)
            assertEquals(1.5.dp, focused.borderWidth)
            assertEquals(1f, selected.containerColor.alpha, 1e-4f)
            assertEquals(1.dp, selected.borderWidth)
            assertFalse(selected.borderDashed)

            assertEquals(1f, selectedPressed.containerColor.alpha, 1e-4f)
            assertEquals(1.5.dp, selectedPressed.borderWidth)
            assertNotEquals(
                "$name SELECTED_PRESSED fill must differ from SELECTED fill",
                selected.containerColor,
                selectedPressed.containerColor,
            )

            // 4. Drag source reduces alpha; Drop target draws dashed border; Disabled uses 0.45f alpha
            assertEquals(FILE_ITEM_DRAG_SOURCE_ALPHA, dragSource.contentAlpha, 1e-4f)
            assertTrue("$name DROP_TARGET must use dashed border", dropTarget.borderDashed)
            assertEquals(1.5.dp, dropTarget.borderWidth)
            assertEquals(FILE_ITEM_DISABLED_ALPHA, disabled.contentAlpha, 1e-4f)

            // 5. Focused Selected row upgrades border width to 1.5.dp so focus ring remains unmistakable
            val selectedFocused = resolveFileItemVisualTokens(
                state = FileItemVisualState.SELECTED,
                scheme = scheme,
                mist = mist,
                isFocused = true,
            )
            assertEquals(1.5.dp, selectedFocused.borderWidth)
        }
    }
}
