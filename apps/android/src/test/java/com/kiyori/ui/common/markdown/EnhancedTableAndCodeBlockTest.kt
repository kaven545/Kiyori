package com.kiyori.ui.common.markdown

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriTableTintMode
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.resolveKiyoriAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w400dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnhancedTableAndCodeBlockTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `resolveTableTintColors distinguishes NONE FOLLOW and FILL modes accurately`() {
        for (scheme in listOf(lightColorScheme(), darkColorScheme())) {
            val none = resolveTableTintColors(KiyoriTableTintMode.NONE, scheme)
            assertEquals(Color.Transparent, none.headerBackground)
            assertEquals(Color.Transparent, none.evenDataRowBackground)
            assertEquals(Color.Transparent, none.oddDataRowBackground)
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(0, hasHeader = true, none))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(1, hasHeader = true, none))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(2, hasHeader = true, none))

            val follow = resolveTableTintColors(KiyoriTableTintMode.FOLLOW, scheme)
            assertEquals(scheme.primaryContainer.copy(alpha = 0.55f), follow.headerBackground)
            assertEquals(Color.Transparent, follow.evenDataRowBackground)
            assertEquals(Color.Transparent, follow.oddDataRowBackground)
            assertEquals(follow.headerBackground, resolveTableRowBackgroundColor(0, hasHeader = true, follow))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(1, hasHeader = true, follow))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(2, hasHeader = true, follow))

            val fill = resolveTableTintColors(KiyoriTableTintMode.FILL, scheme)
            assertEquals(scheme.primaryContainer.copy(alpha = 0.55f), fill.headerBackground)
            assertEquals(Color.Transparent, fill.evenDataRowBackground)
            assertEquals(scheme.onSurface.copy(alpha = 0.055f), fill.oddDataRowBackground)
            assertEquals(fill.headerBackground, resolveTableRowBackgroundColor(0, hasHeader = true, fill))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(1, hasHeader = true, fill))
            assertEquals(fill.oddDataRowBackground, resolveTableRowBackgroundColor(2, hasHeader = true, fill))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(3, hasHeader = true, fill))

            // Headerless table alternates starting on row 1 (second data row).
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(0, hasHeader = false, fill))
            assertEquals(fill.oddDataRowBackground, resolveTableRowBackgroundColor(1, hasHeader = false, fill))
            assertEquals(Color.Transparent, resolveTableRowBackgroundColor(2, hasHeader = false, fill))
        }
    }

    @Test
    fun `EnhancedTableBlock renders all three KiyoriTableTintMode values with 48dp action targets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val copyDesc = context.getString(R.string.copy)
        val fullscreenDesc = context.getString(R.string.visual_fullscreen)
        val sampleTable =
            """
            | Metric | Value |
            | --- | --- |
            | Latency | 1.2ms |
            | Throughput | 980ops |
            | Errors | 0 |
            """.trimIndent()

        var currentMode = KiyoriTableTintMode.NONE
        val modeState = androidx.compose.runtime.mutableStateOf(currentMode)

        compose.setContent {
            val resolved = resolveKiyoriAppearance(
                config = KiyoriGlobalAppearanceConfig(tableTintMode = modeState.value),
                isDark = false,
            )
            CompositionLocalProvider(LocalKiyoriResolvedAppearance provides resolved) {
                MaterialTheme(colorScheme = resolved.colorScheme) {
                    Box(modifier = Modifier.width(360.dp)) {
                        EnhancedTableBlock(tableContent = sampleTable)
                    }
                }
            }
        }

        for (mode in listOf(KiyoriTableTintMode.NONE, KiyoriTableTintMode.FOLLOW, KiyoriTableTintMode.FILL)) {
            currentMode = mode
            compose.runOnIdle { modeState.value = currentMode }
            compose.waitForIdle()

            val copyBounds = compose.onNodeWithContentDescription(copyDesc).getUnclippedBoundsInRoot()
            val fullscreenBounds = compose.onNodeWithContentDescription(fullscreenDesc).getUnclippedBoundsInRoot()

            assertTrue(
                "Expected Copy button width >= 48dp in mode=$mode, was ${copyBounds.width}",
                copyBounds.width >= 47.5.dp,
            )
            assertTrue(
                "Expected Copy button height >= 48dp in mode=$mode, was ${copyBounds.height}",
                copyBounds.height >= 47.5.dp,
            )
            assertTrue(
                "Expected Fullscreen button width >= 48dp in mode=$mode, was ${fullscreenBounds.width}",
                fullscreenBounds.width >= 47.5.dp,
            )
            assertTrue(
                "Expected Fullscreen button height >= 48dp in mode=$mode, was ${fullscreenBounds.height}",
                fullscreenBounds.height >= 47.5.dp,
            )
        }
    }

    @Test
    fun `EnhancedCodeBlock keeps toolbar right-aligned with 48dp targets when language is empty`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val copyDesc = context.getString(R.string.common_copy_code)
        val wrapDesc = context.getString(R.string.common_disable_autowrap)

        compose.setContent {
            MaterialTheme {
                Box(modifier = Modifier.width(360.dp).testTag("code_host")) {
                    EnhancedCodeBlock(
                        code = "val answer = 42\nprintln(answer)",
                        language = "",
                    )
                }
            }
        }

        compose.waitForIdle()

        val hostBounds = compose.onNodeWithTag("code_host").getUnclippedBoundsInRoot()
        val copyBounds = compose.onNodeWithContentDescription(copyDesc).getUnclippedBoundsInRoot()
        val wrapBounds = compose.onNodeWithContentDescription(wrapDesc).getUnclippedBoundsInRoot()

        val hostMidX = hostBounds.left + hostBounds.width / 2f
        assertTrue(
            "Copy button must remain right-aligned when language is empty (copy.left=${copyBounds.left}, hostMid=$hostMidX)",
            copyBounds.left > hostMidX,
        )
        assertTrue(
            "Wrap button must remain right-aligned when language is empty (wrap.left=${wrapBounds.left}, hostMid=$hostMidX)",
            wrapBounds.left > hostMidX,
        )
        assertTrue(
            "Copy button must stay to the right of Wrap button",
            copyBounds.left >= wrapBounds.right - 1.dp,
        )
        assertTrue("Copy button width >= 48dp, was ${copyBounds.width}", copyBounds.width >= 47.5.dp)
        assertTrue("Copy button height >= 48dp, was ${copyBounds.height}", copyBounds.height >= 47.5.dp)
        assertTrue("Wrap button width >= 48dp, was ${wrapBounds.width}", wrapBounds.width >= 47.5.dp)
        assertTrue("Wrap button height >= 48dp, was ${wrapBounds.height}", wrapBounds.height >= 47.5.dp)
    }
}
