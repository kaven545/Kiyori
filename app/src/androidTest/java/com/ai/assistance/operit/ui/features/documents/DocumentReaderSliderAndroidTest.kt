package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentReaderSliderAndroidTest {
    @get:Rule val rule = createComposeRule()

    @Test fun pressLocksImmediatelyAndDiagonalDragCommitsOnceWithoutScrollingParent() {
        var locked = false
        var commits = 0
        var cancels = 0
        var finalValue = 0f
        lateinit var parent: ScrollState
        rule.setContent {
            MaterialTheme {
                var value by remember { mutableFloatStateOf(.2f) }
                parent = rememberScrollState()
                Column(Modifier.height(260.dp).verticalScroll(parent)) {
                    DocumentReaderSlider(value, { value = it }, { commits++; finalValue = value; locked = false },
                        { cancels++; locked = false }, Modifier.width(300.dp).testTag("seek"), onStart = { locked = true })
                    Spacer(Modifier.height(2000.dp))
                }
            }
        }
        val slider = rule.onNodeWithTag("seek")
        slider.performTouchInput { down(Offset(width * .2f, centerY)) }
        rule.runOnIdle { assertTrue(locked); assertEquals(0, commits) }
        slider.performTouchInput { moveTo(Offset(width * .8f, centerY + 70f)); up() }
        rule.runOnIdle {
            assertFalse(locked)
            assertEquals(1, commits)
            assertEquals(0, cancels)
            assertTrue(finalValue > .7f)
            assertEquals(0, parent.value)
        }
    }

    @Test fun cancelledTouchRestoresPreviewAndReleasesLock() {
        var locked = false
        var commits = 0
        var value by mutableFloatStateOf(.3f)
        rule.setContent {
            MaterialTheme {
                DocumentReaderSlider(value, { value = it }, { commits++; locked = false }, { value = .3f; locked = false },
                    Modifier.width(300.dp).testTag("seek"), onStart = { locked = true })
            }
        }
        rule.onNodeWithTag("seek").performTouchInput {
            down(center); moveTo(Offset(width * .9f, centerY)); cancel()
        }
        rule.runOnIdle { assertFalse(locked); assertEquals(0, commits); assertEquals(.3f, value, .001f) }
    }

    @Test fun leavingCompositionDuringPressReleasesLockWithoutCommitting() {
        var shown by mutableStateOf(true)
        var locked = false
        var commits = 0
        rule.setContent {
            MaterialTheme {
                if (shown) DocumentReaderSlider(.5f, {}, { commits++; locked = false }, { locked = false },
                    Modifier.width(300.dp).testTag("seek"), onStart = { locked = true })
            }
        }
        rule.onNodeWithTag("seek").performTouchInput { down(center) }
        rule.runOnIdle { assertTrue(locked); shown = false }
        rule.runOnIdle { assertFalse(locked); assertEquals(0, commits) }
    }
}
