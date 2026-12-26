package com.kiyori.feature.chat.details

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
class WorkspaceTabsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun narrowViewportFollowsPageChangesAndKeepsBadgeTabClickable() {
        val tabs = listOf("工作台", "变更", "编队", "消息", "审计")
        val selected = mutableStateOf(tabs.last())
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                Box(Modifier.width(248.dp)) {
                    WorkspaceTabs(tabs, selected.value, label = { it }, badge = { it == "审计" }) {
                        selected.value = it
                    }
                }
            }
        }
        rule.onNodeWithText("审计").assertIsSelected().assertIsDisplayed()
        rule.onNodeWithText("消息").performClick()
        rule.runOnIdle {
            assertEquals("消息", selected.value)
            selected.value = tabs.first()
        }
        rule.onNodeWithText("工作台").assertIsSelected().assertIsDisplayed()
    }
}
