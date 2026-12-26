package com.kiyori.app.ai.shell

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriMenuItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuickThemeMenuTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun followsPreferenceAndClosesWhenSelected() {
        val open = mutableStateOf(true)
        var selection = KiyoriSettingsQuickTheme.FOLLOW_SYSTEM
        rule.setContent {
            KiyoriQuickThemeMenu(
                top = 56.dp, expanded = open.value, selected = selection,
                onDismiss = { open.value = false },
                onSelect = { selection = it; open.value = false },
            )
        }
        rule.onNodeWithText("跟随系统").assertIsSelected()
        rule.onNodeWithText("浅色模式").assertIsNotSelected()
        rule.onNodeWithText("深色模式").assertIsNotSelected().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("跟随系统").assertDoesNotExist()
        assertEquals(KiyoriSettingsQuickTheme.DARK, selection)
    }

    @Test
    fun menuItemSupportsCheckboxToggleAndTrailingStatus() {
        val wrap = mutableStateOf(false)
        rule.setContent {
            Column {
                KiyoriMenuItem(
                    text = { Text("自动换行") },
                    checked = wrap.value,
                    onClick = { wrap.value = !wrap.value },
                )
                KiyoriMenuItem(
                    text = { Text("音乐播放器") },
                    trailingContent = { Text("播放中") },
                    onClick = {},
                )
            }
        }
        rule.onNodeWithText("自动换行").assertIsOff().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("自动换行").assertIsOn()
        rule.onNodeWithText("播放中").assertIsDisplayed()
    }
}
