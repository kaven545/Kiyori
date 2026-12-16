package com.kiyori.feature.chat.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "es-w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubagentSettingsInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun customLimitValidatesAndClosesOnApplyImeAndPreset() {
        val context = RuntimeEnvironment.getApplication()
        val selected = mutableIntStateOf(120)
        compose.setContent {
            MaterialTheme {
                SegmentedIntSelector("Tokens", "K", listOf(60, 120, 200, 300), selected.intValue, "K", 10..2000) {
                    selected.intValue = it
                }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        val apply = compose.onNodeWithText(context.getString(R.string.subagent_custom_apply))
        compose.onNodeWithText(context.getString(R.string.subagent_custom)).assertIsDisplayed().performClick()
        for (bad in listOf("9", "2001", "-12", "1.5")) {
            field.performTextReplacement(bad)
            apply.assertIsNotEnabled()
            compose.onNodeWithText(context.getString(R.string.subagent_custom_range_error, 10, 2000)).assertExists()
        }
        field.performTextReplacement("2000")
        apply.assertIsEnabled().performClick()
        field.assertDoesNotExist()
        compose.onNodeWithText("2000K").assertIsDisplayed().performClick()
        field.performTextReplacement("10")
        field.performImeAction()
        compose.onNodeWithText("10K").performClick()
        compose.onNodeWithText("120K").performClick()
        field.assertDoesNotExist()
        compose.runOnIdle { assertEquals(120, selected.intValue) }
    }
}
