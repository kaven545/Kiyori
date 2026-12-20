package com.kiyori.feature.toolbox

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.kiyori.data.preferences.*
import com.kiyori.design.theme.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN", application = Application::class)
class ToolboxInitialLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test fun delayedPreferencesNeverExposeDefaultListAndReadFailureNeverResetsLayout() {
        val state = ToolboxPreferenceState(ToolboxPreferences(org.robolectric.RuntimeEnvironment.getApplication()))
        rule.setContent {
            KiyoriTheme(colorScheme = KiyoriLightColorScheme) {
                ToolboxPage({}, {}, {}, {}, null, true, false, {}, preferences = state)
            }
        }
        rule.onNodeWithText("文档").assertDoesNotExist()
        rule.runOnIdle { state.value = ToolboxDisplayPreferences(viewMode = ToolboxViewMode.CAPSULES) }
        rule.onAllNodesWithText("文档").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Office 办公文档阅读、编辑与文本工作台").assertDoesNotExist()
        rule.runOnIdle { state.value = null }
        rule.onNodeWithText("文档").assertDoesNotExist()
        rule.runOnIdle { state.value = ToolboxDisplayPreferences(viewMode = ToolboxViewMode.LIST) }
        rule.onAllNodesWithText("Office 办公文档阅读、编辑与文本工作台").onFirst().assertIsDisplayed()
    }
}
