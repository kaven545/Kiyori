package com.kiyori.ui.engines

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import com.kiyori.capability.engines.CodexPermissionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w320dp-h700dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AntigravitySettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fullAccessNeedsConfirmationAndDoesNotCommitOnFirstTap() {
        var chosen: CodexPermissionPreset? = null
        compose.setContent {
            MaterialTheme {
                PermissionPolicyDrawer(true, true, true, CodexPermissionPreset.ASK, true, null, {}) { value, _ ->
                    chosen = value
                }
            }
        }
        compose.onNodeWithText("人工审查").assertIsSelected()
        compose.onNodeWithText("自动审查").assertIsEnabled()
        compose.onNodeWithText("无限制").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("将无限制设为默认权限？").assertIsDisplayed()
        compose.runOnIdle { assertNull(chosen) }
        compose.onNodeWithText("确认启用").performClick()
        compose.runOnIdle { assertEquals(CodexPermissionPreset.FULL_ACCESS, chosen) }
    }

    @Test fun defaultCanBeSavedBeforeAutomaticModeIsNegotiated() {
        var chosen: CodexPermissionPreset? = null
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                PermissionPolicyDrawer(true, true, false, CodexPermissionPreset.ASK, true, null, {}) { value, _ ->
                    chosen = value
                }
            }
        }
        compose.onNodeWithText("自动审查").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(CodexPermissionPreset.AUTO_REVIEW, chosen) }
    }

    @Test fun modelListScrollsToLastOptionOnNarrowLargeTextScreen() {
        var selected: String? = null
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                MaterialTheme {
                    AntigravityPreferencePicker("默认模型", "1", (1..12).map { "$it" to "模型 $it" }, true) { selected = it }
                }
            }
        }
        compose.onNodeWithText("默认模型").performClick()
        compose.onNodeWithText("模型 12").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("12", selected) }
    }
}
