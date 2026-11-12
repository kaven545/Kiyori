package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ImageGenerationOverlayTest {
    @get:Rule val rule = createComposeRule()

    @Test fun dialogBackClosesNavigationBeforeDismissingItsUnderlyingSheet() {
        var drawer by mutableStateOf(true)
        var sheet by mutableStateOf(true)
        rule.setContent {
            KiyoriImageGenerationChrome.Theme {
                if (sheet) KiyoriImageGenerationChrome.Sheet(
                    onDismiss = { sheet = false },
                    overlay = {
                        KiyoriImageGenerationChrome.Drawer(drawer, { drawer = false }, {}, {}, {},
                            "测试工作流", false, {}, null, {}, {})
                    }, onMenu = { drawer = true },
                ) { Text("底部面板内容") }
            }
        }
        rule.onNodeWithText("测试工作流").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertFalse(drawer); assertTrue(sheet) }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("测试工作流").assertDoesNotExist()
        rule.onNodeWithText("底部面板内容").assertIsDisplayed()
        rule.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnIdle { assertFalse(sheet) }
    }

    @Test fun newLaunchAppearanceUpdatesThemeWithoutReplacingWorkbenchState() {
        var launch by mutableStateOf(Intent().putExtra("kiyori.appearance.dark", false))
        var background: Color? = null
        var creations = 0
        rule.setContent {
            KiyoriImageGenerationChrome.Theme(intent = launch) {
                androidx.compose.runtime.remember { creations++ }
                val color = MaterialTheme.colorScheme.background
                androidx.compose.runtime.SideEffect { background = color }
                Text("工作台")
            }
        }
        rule.runOnIdle { assertEquals(resolveKiyoriColorScheme(false).background, background) }
        rule.runOnIdle { launch = Intent().putExtra("kiyori.appearance.dark", true) }
        rule.runOnIdle { assertEquals(resolveKiyoriColorScheme(true).background, background); assertEquals(1, creations) }
    }
}
